package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.managers.ItemManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.BeastFarmSpice;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.FeedableBeast;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066;
import org.l2jmobius.gameserver.scripting.ScriptEngine;

/** Feed a spawned Beast Farm animal through the paid item and native skill-see callback. */
public final class AcademyBeastFeeding068
{
	public static final String ENCOUNTER = "beast-farm:feed";
	static final String GROWN = ENCOUNTER + ":grown";
	static final String OTHER_FEEDER = ENCOUNTER + ":other-feeder";
	static final String TERMINAL = ENCOUNTER + ":terminal";
	static final int SECONDS = 12;
	private static boolean listenerLoaded;

	private AcademyBeastFeeding068() { }

	public static boolean isEncounter(String encounter)
	{
		return ENCOUNTER.equals(encounter) || GROWN.equals(encounter) || OTHER_FEEDER.equals(encounter) || TERMINAL.equals(encounter);
	}

	static boolean admits(String encounter, int allies, List<AcademyScenarioSpec.Npc> beasts)
	{
		if (beasts.isEmpty() || beasts.getFirst().hpPermille() != 1000) { return false; }
		final int stage = BeastFarmSpice.stage(beasts.getFirst().id());
		if (ENCOUNTER.equals(encounter)) { return stage == 0; }
		if (TERMINAL.equals(encounter)) { return stage == 3; }
		return (stage == 1 || stage == 2) && (GROWN.equals(encounter) || OTHER_FEEDER.equals(encounter) && allies >= 2);
	}

	private static synchronized void loadListener() throws Exception
	{
		if (listenerLoaded) { return; }
		ScriptEngine.getInstance().executeScript(Path.of("ai", "areas", "BeastFarm", "BeastFarm.java"));
		listenerLoaded = true;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, int itemId,
		BooleanSupplier cancelled) throws Exception
	{
		final var actor = scene.left().getFirst();
		final var beast = scene.monsters().getFirst();
		if (!BeastFarmSpice.matches(itemId, rank) || !scene.contains(beast) || !BeastFarmSpice.accepts(beast, rank))
		{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_SOURCE"); }
		loadListener();
		final int stage = BeastFarmSpice.stage(beast.getId());
		final boolean other = OTHER_FEEDER.equals(recipe.setup().encounter());
		final var item = AcademyConsumables066.prepare(actor, itemId, rank);
		final long before = item.getCount();
		final long beforeParty = stage == 3 ? partyCount(scene, itemId) : 0;
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(scene.monsters());
		final String context = AcademyTactics.itemComponentKey(actor, beast, rank, itemId);
		if (context.isEmpty())
		{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_TARGET"); }
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, beast, rank, roster, AcademyActions::arenaPath);
		final var metrics = AcademyNpcScenario068.identity(actor, actor, beast);
		try
		{
			final List<AcademyEffectTrace.Atom> atoms;
			try (trace)
			{
				if (stage == 1 || stage == 2)
				{
					final var feeder = other ? scene.left().get(1) : actor;
					final boolean[] admitted = { false };
					PlayerNativeWork.run(feeder, List.of(beast), "ACADEMY_BEAST_GROWTH_STAGE", () ->
						admitted[0] = BeastFarmSpice.admitAcademyGrowthStage(beast, feeder));
					if (!admitted[0]) { throw new AcademyActors.Unsupported("EXACT_BEAST_GROWTH_STAGE"); }
				}
				final boolean[] dispatched = { false };
				PlayerNativeWork.run(actor, List.of(beast), "ACADEMY_BEAST_SPICE", () ->
				{
					actor.setTarget(beast);
					dispatched[0] = rank.checkCondition(actor, beast, false, false) && AcademyConsumables066.use(actor, item);
				});
				if (!dispatched[0]) { throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_DISPATCH"); }
				while ((!trace.primaryCastFinished() || trace.beastFeed() == null) && System.nanoTime() < deadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				final var response = trace.beastFeed();
				if (!trace.primaryCastFinished() || response == null || before - item.getCount() != 1)
				{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_NATIVE_RECEIPT"); }
				final var replacement = response.replacement();
				if (replacement != null && (beast.isSpawned() || !replacement.isSpawned() || replacement.getInstanceId() != scene.instanceId()
					|| other || !(replacement instanceof FeedableBeast) && !(replacement instanceof TamedBeast tame && tame.getOwner() == actor)))
				{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_REPLACEMENT"); }
				metrics.put("nativeBeastSpiceItem", (double) itemId);
				metrics.put("nativeBeastSpiceSpent", (double) (before - item.getCount()));
				metrics.put("nativeBeastGrowthStage", (double) stage);
				metrics.put("nativeBeastOtherFeeder", other ? 1d : 0d);
				metrics.put("nativeBeastReplacement", replacement == null ? 0d : (double) replacement.getId());
				if (stage == 3)
				{
					final var pickup = pickUpSpice(scene, actor, response.returnedSpice(), itemId, deadline, cancelled);
					if (replacement != null || partyCount(scene, itemId) != beforeParty)
					{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_PARTY_RETURN"); }
					metrics.put("nativeBeastReturnedSpice", (double) pickup.count());
					metrics.put("nativeBeastSpiceToPicker", (double) pickup.actorCount());
				}
				atoms = trace.atoms();
			}
			if (stage == 3)
			{
				final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, beast, deadline, cancelled);
				metrics.put("nativeBeastTerminalCombat", hit == null ? 0d : hit.hp());
			}
			return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), scene.monsters().size(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
		}
		finally
		{
			BeastFarmSpice.clearGrowthFeeder(beast);
			final var response = trace.beastFeed();
			if (response != null && response.returnedSpice() != null)
			{
				final var returned = response.returnedSpice();
				if (returned.isSpawned() && returned.getInstanceId() == scene.instanceId()
					&& World.getInstance().findObject(returned.getObjectId()) == returned)
				{
					returned.setDropTime(0);
					returned.resetOwnerTimer();
					returned.decayMe();
					ItemManager.destroyItem(ItemProcessType.NONE, returned, actor, null);
				}
			}
			if (response != null && response.replacement() != null)
			{
				final var replacement = response.replacement();
				BeastFarmSpice.clearGrowthFeeder(replacement);
				PlayerNativeWork.run(actor, List.of(replacement), "ACADEMY_BEAST_SPICE_CLEANUP", () ->
				{
					if (replacement instanceof TamedBeast tame) { tame.deleteMe(); }
					else
					{
						replacement.setSpawn(null);
						replacement.setInstanceId(0);
						replacement.deleteMe();
						IdManager.getInstance().releaseId(replacement.getObjectId());
					}
				});
				if (World.getInstance().findObject(replacement.getObjectId()) != null)
				{ throw new IllegalStateException("PRIVATE_BEAST_SPICE_REPLACEMENT_REMAINS"); }
			}
		}
	}

	private static long partyCount(AcademyActors scene, int item)
	{
		return scene.left().stream().mapToLong(member -> member.getInventory().getInventoryItemCount(item, -1)).sum();
	}

	private static org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.PickupReceipt pickUpSpice(
		AcademyActors scene, Player actor, Item returned, int item, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		if (returned == null || !returned.isSpawned() || returned.getInstanceId() != scene.instanceId() || returned.getId() != item
			|| returned.getCount() != 1 || !AcademyActions.arenaPath(actor, returned.getLocation()))
		{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_RETURN_DROP"); }
		final var evidence = actor.getNativeWorkOwner().evidence();
		final long before = evidence.pickupSequence();
		PlayerNativeWork.run(actor, List.of(returned), "ACADEMY_BEAST_SPICE_PICKUP", () -> actor.getAI().setIntention(Intention.PICK_UP, returned));
		final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
		while (evidence.pickupReceipt(returned.getObjectId()) == null && System.nanoTime() < until && !actor.isAlikeDead())
		{ AcademyNpcScenario068.pause(cancelled); }
		final var receipt = evidence.pickupReceipt(returned.getObjectId());
		if (receipt == null || receipt.sequence() <= before || receipt.count() != 1 || receipt.nativeConsumed() || returned.isSpawned())
		{ throw new AcademyActors.Unsupported("EXACT_BEAST_SPICE_RETURN_PICKUP"); }
		return receipt;
	}
}
