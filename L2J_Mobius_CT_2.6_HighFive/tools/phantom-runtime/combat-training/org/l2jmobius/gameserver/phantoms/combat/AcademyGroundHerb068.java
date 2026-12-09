package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.ItemManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** One lawful herb is selected from a defeated NPC's configured drops and consumed through native pickup. */
final class AcademyGroundHerb068
{
	static final int SECONDS = 16;

	private AcademyGroundHerb068() { }

	static boolean groundItem(int item)
	{
		return item > 0 && ItemData.getInstance().getTemplate(item) instanceof EtcItem etc && etc.hasExImmediateEffect();
	}

	static List<Skill> ranks(int id)
	{
		if (!(ItemData.getInstance().getTemplate(id) instanceof EtcItem item) || !item.hasImmediateEffect() || !item.hasExImmediateEffect()
			|| item.isPetItem() || item.isQuestItem()
			|| !"ItemSkills".equals(item.getHandlerName()) && !"ItemSkillsTemplate".equals(item.getHandlerName())
			|| !item.hasSkills()) { return List.of(); }
		final var ranks = new ArrayList<Skill>();
		for (var reference : item.getSkills())
		{
			final var skill = reference == null ? null
				: SkillData.getInstance().getExactSkill(reference.getSkillId(), reference.getSkillLevel());
			if (skill == null || skill.getTargetType() != TargetType.SELF || !skill.isStatic() || skill.isPvPOnly()
				|| !skill.isActive() || !AcademyMechanics.safeForPrivateDispatch(skill)) { return List.of(); }
			ranks.add(skill);
		}
		return ranks.stream().filter(skill -> AcademyMechanics.bindings(skill).stream().anyMatch(binding -> switch (binding.mechanism())
		{
			case HEAL, MP_HEAL, CP_HEAL, PERIODIC_HEAL, MP_PERIODIC_HEAL, CP_PERIODIC_HEAL, BUFF, PROTECTION, STAT, ATTACK_ABSORB -> true;
			default -> false;
		})).distinct().toList();
	}

	static Set<Integer> configuredDrops(NpcTemplate npc)
	{
		final var ids = new HashSet<Integer>();
		if (npc.getDropList() != null)
		{
			npc.getDropList().stream().filter(loot -> loot.getChance() > 0 && loot.getMin() <= 1 && loot.getMax() >= 1)
				.forEach(loot -> ids.add(loot.getItemId()));
		}
		if (npc.getDropGroups() != null)
		{
			npc.getDropGroups().stream().filter(group -> group.getChance() > 0).flatMap(group -> group.getDropList().stream())
				.filter(loot -> loot.getChance() > 0 && loot.getMin() <= 1 && loot.getMax() >= 1).forEach(loot -> ids.add(loot.getItemId()));
		}
		return ids;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final int item = recipe.setup().groundHerb();
		final var source = scene.monsters().getFirst();
		final var companion = scene.monsters().getLast();
		final var killer = scene.left().getFirst();
		final var ranks = ranks(item);
		if (!DatabaseFactory.isDisabledForProcess() || GeneralConfig.SAVE_DROPPED_ITEM || PlayerConfig.AUTO_LOOT_HERBS
			|| PlayerConfig.AUTO_LOOT_ITEM_IDS.contains(item) || rank == null || !ranks.contains(rank)
			|| !scene.contains(source) || source == companion || source.isRaid() || source.isChampion()
			|| !configuredDrops(source.getTemplate()).contains(item))
		{ throw new AcademyActors.Unsupported("EXACT_GROUND_HERB_PROVIDER"); }
		final Player picker = rank.isRecoveryHerb() && scene.left().size() > 1 ? scene.left().get(1) : killer;
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var evidence = killer.getNativeWorkOwner().evidence().currentSnapshot();
		final double killingHit = AcademyNpcScenario068.defeat(killer, source, evidence.killSequence(), evidence.damageSequence(),
			Math.min(deadline, start + TimeUnit.SECONDS.toNanos(5)), cancelled);
		final var ground = source.dropItem(killer, item, 1);
		if (ground == null) { throw new AcademyActors.Unsupported("EXACT_GROUND_HERB_DROP"); }
		try
		{
			if (!ground.isSpawned() || ground.getInstanceId() != scene.instanceId() || ground.getId() != item
				|| !AcademyActions.arenaPath(picker, ground.getLocation()) || picker.getInventory().getInventoryItemCount(item, -1) != 0)
			{ throw new AcademyActors.Unsupported("EXACT_GROUND_HERB_PICKUP_PATH"); }
			final boolean absorb = AcademyNpcScenario068.supportsAbsorb(rank);
			if (rank.isRecoveryHerb() || absorb)
			{
				picker.setCurrentHpMp(picker.getMaxRecoverableHp() * .45, picker.getMaxRecoverableMp() * .45);
				picker.setCurrentCp(picker.getMaxCp() * .45);
			}
			final double hp = picker.getCurrentHp(), mp = picker.getCurrentMp();
			final String context = AcademyTactics.groundHerbContext(picker, ground, rank);
			if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_GROUND_HERB_CONTEXT"); }
			final String snapshot = AcademyNativeEpisode.initialDigest(scene.left(), List.of(companion), recipe.setup());
			final var roster = new HashSet<Creature>(scene.left());
			roster.add(companion);
			final var receipts = picker.getNativeWorkOwner().evidence();
			final long before = receipts.pickupSequence();
			final List<AcademyEffectTrace.Atom> atoms;
			try (var trace = AcademyEffectTrace.open(picker.getNativeWorkOwner(), picker, picker, rank, roster, AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(picker, List.of(ground), "ACADEMY_GROUND_HERB_PICKUP",
					() -> picker.getAI().setIntention(Intention.PICK_UP, ground));
				final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
				while ((!trace.primaryCastFinished() || receipts.pickupReceipt(ground.getObjectId()) == null)
					&& System.nanoTime() < until && !picker.isAlikeDead())
				{ AcademyNpcScenario068.pause(cancelled); }
				if (absorb && trace.primaryCastFinished())
				{
					PlayerNativeWork.run(picker, List.of(companion), "ACADEMY_GROUND_HERB_ABSORB_HIT",
						() -> picker.getAI().setIntention(Intention.ATTACK, companion));
					while (System.nanoTime() < deadline && !picker.isAlikeDead() && !companion.isAlikeDead()
						&& trace.atoms().stream().noneMatch(AcademyGroundHerb068::absorbed))
					{ AcademyNpcScenario068.pause(cancelled); }
				}
				atoms = trace.primaryCastFinished() ? trace.atoms() : List.of();
			}
			final var receipt = receipts.pickupReceipt(ground.getObjectId());
			if (receipt == null || receipt.sequence() <= before || receipt.itemId() != item || receipt.count() != 1
				|| receipt.actorCount() != 0 || !receipt.nativeConsumed() || atoms.isEmpty()
				|| absorb && atoms.stream().noneMatch(AcademyGroundHerb068::absorbed)
				|| World.getInstance().findObject(ground.getObjectId()) == ground || picker.getInventory().getInventoryItemCount(item, -1) != 0)
			{ throw new AcademyActors.Unsupported("EXACT_GROUND_HERB_WITHOUT_NATIVE_PICKUP_OR_CAST"); }
			final var metrics = AcademyNpcScenario068.identity(picker, picker, picker);
			metrics.put("nativeHerbItem", (double) item);
			metrics.put("nativeHerbConsumed", (double) receipt.count());
			metrics.put("nativeHerbKillingHit", killingHit);
			metrics.put("nativeHerbSharedKill", picker == killer ? 0d : 1d);
			metrics.put("nativeHerbBuffsInstalled", (double) ranks.stream().filter(child ->
				AcademyScenario066.statusActive(picker.getEffectList().getBuffInfoBySkillId(child.getId()), picker, child.getId(), child.getLevel())).count());
			metrics.put("nativeHerbHpDeltaFraction", (picker.getCurrentHp() - hp) / Math.max(1, picker.getMaxRecoverableHp() - hp));
			metrics.put("nativeHerbMpDeltaFraction", (picker.getCurrentMp() - mp) / Math.max(1, picker.getMaxRecoverableMp() - mp));
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(scene.left(), List.of(companion), actions, Set.of(), start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
				companion.isAlikeDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
				new AcademyCampaign.Opening(context, snapshot, rank.getId(), -1, false, false), atoms);
		}
		finally
		{
			ground.setDropTime(0);
			if (World.getInstance().findObject(ground.getObjectId()) == ground)
			{
				ground.resetOwnerTimer();
				if (ground.isSpawned()) { ground.decayMe(); }
				ItemManager.destroyItem(ItemProcessType.NONE, ground, picker, null);
			}
		}
	}

	private static boolean absorbed(AcademyEffectTrace.Atom atom)
	{
		return atom.phase().equals("ABSORB") && (atom.operation().equals("HP") || atom.operation().equals("MP")) && atom.after() > atom.before();
	}
}
