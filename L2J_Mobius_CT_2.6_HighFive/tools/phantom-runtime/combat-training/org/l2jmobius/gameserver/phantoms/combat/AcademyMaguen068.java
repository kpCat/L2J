package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.MaguenPlasma;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066;

/** A legal Maguen appearance after an elite kill, followed by native collector use and a plasma response. */
final class AcademyMaguen068
{
	static final int SECONDS = 26;

	private AcademyMaguen068() { }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var setup = recipe.setup().maguenPlasma();
		final var family = MaguenPlasma.Family.values()[setup.signal() - 1];
		final var expected = setup.bonusRank() == 0 ? family.plasma(setup.previous() + 1) : family.bonus(setup.bonusRank());
		final var party = scene.left();
		final var collector = party.getFirst();
		final var elite = scene.monsters().getFirst();
		final var enemies = List.copyOf(scene.monsters().subList(1, scene.monsters().size()));
		final var template = NpcData.getInstance().getTemplate(MaguenPlasma.NPC);
		final var machine = AcademyConsumables066.maguenCollector();
		if (!DatabaseFactory.isDisabledForProcess() || !AcademyEffectTrace.privateOwner(collector) || rank == null || rank != expected
			|| party.size() < 2 || collector.getParty() == null || !scene.contains(elite) || !MaguenPlasma.elite(elite.getId())
			|| elite.isRaid() || elite.isChampion() || machine == null || template == null || !template.isType("Folk"))
		{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_PROVIDER"); }
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var actions = new ArrayList<AcademyCampaign.Action>();
		final var receipts = party.stream().map(player -> player.getNativeWorkOwner().evidence()).toList();
		final var kills = receipts.stream().map(evidence -> evidence.targetReceipts().killSequence()).toList();
		final var target = elite.getNativeEvidenceTarget();
		AcademyRaidReinforcement068.respond(party, List.of(elite), actions, Set.of(), start,
			Math.min(deadline, start + TimeUnit.SECONDS.toNanos(7)), knowledge, cancelled);
		final int openingActions = actions.size();
		double damage = 0;
		for (int i = 0; i < receipts.size(); i++)
		{
			final var evidence = receipts.get(i);
			final var kill = evidence.targetReceipts();
			final var hit = evidence.lastDamage();
			if (kill.killSequence() > kills.get(i) && target.equals(kill.killTarget()) && hit != null && target.equals(hit.target()))
			{ damage = Math.max(damage, hit.hp()); }
		}
		if (!elite.isAlikeDead() || collector.isAlikeDead() || damage <= 0)
		{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_ELITE_KILL"); }
		final var maguen = new Folk(template);
		try
		{
			final var spawn = new Spawn(template);
			spawn.stopRespawn();
			spawn.setXYZ(collector.getLocation());
			spawn.setInstanceId(scene.instanceId());
			maguen.setSpawn(spawn);
			maguen.setInstanceId(scene.instanceId());
			maguen.setCurrentHpMp(maguen.getMaxHp(), maguen.getMaxMp());
			maguen.spawnMe(collector.getX(), collector.getY(), collector.getZ());
			if (World.getInstance().findObject(maguen.getObjectId()) != maguen || maguen.getInstanceId() != collector.getInstanceId())
			{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_SPAWN"); }
			maguen.setDisplayEffect(setup.signal());
			final var roster = new HashSet<Creature>(party);
			roster.add(maguen);
			roster.addAll(enemies);
			if (setup.previous() > 0)
			{
				final var preparation = family.plasma(setup.previous());
				cast(maguen, collector, preparation, roster, deadline, cancelled);
				if (MaguenPlasma.read(collector).count(family) != setup.previous())
				{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_PREVIOUS_PLASMA"); }
			}
			final var item = AcademyConsumables066.prepare(collector, MaguenPlasma.COLLECTOR, machine);
			final var itemCount = item.getCount();
			try (var trace = AcademyEffectTrace.open(collector.getNativeWorkOwner(), collector, collector, machine, roster, AcademyActions::arenaPath))
			{
				if (!AcademyConsumables066.use(collector, item)) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_COLLECTOR_USE"); }
				await(trace, collector, deadline, cancelled);
			}
			if (item.getCount() != itemCount || collector.getInventory().getItemByObjectId(item.getObjectId()) != item
				|| collector.calculateDistance3D(maguen) > machine.getAffectRange() || maguen.getDisplayEffect() != setup.signal())
			{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_SIGNAL_OR_COLLECTOR"); }
			final var state = MaguenPlasma.read(collector);
			final var collected = state.next(setup.signal());
			MaguenPlasma.clear(collector);
			if (collected != family.plasma(setup.previous() + 1)) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_PROGRESS"); }
			final String snapshot = AcademyNativeEpisode.initialDigest(party, enemies, recipe.setup());
			if (setup.bonusRank() > 0)
			{
				cast(maguen, collector, collected, roster, deadline, cancelled);
				if (MaguenPlasma.read(collector).pure() != family) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_REWARD_CONDITION"); }
				MaguenPlasma.clear(collector);
			}
			final double before = stat(collector, family);
			final String context = AcademyTactics.maguenComponentKey(collector, maguen, rank);
			if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_CONTEXT"); }
			final var atoms = cast(maguen, collector, rank, roster, deadline, cancelled);
			final var metrics = AcademyNpcScenario068.identity(maguen, collector, collector);
			metrics.put("nativeMaguenKillingHit", damage);
			metrics.put("nativeMaguenSignal", (double) setup.signal());
			metrics.put("nativeMaguenPlasmaRank", (double) collected.getLevel());
			metrics.put("nativeMaguenCollectorCount", (double) itemCount);
			metrics.put("nativeMaguenStatBefore", before);
			metrics.put("nativeMaguenStatAfter", stat(collector, family));
			final Map<Integer, AcademyCampaign.Recipient> recipients = new TreeMap<>();
			int affected = 0;
			for (var actor : party)
			{
				if (!AcademyScenario066.statusActive(actor.getEffectList().getBuffInfoBySkillId(rank.getId()), maguen, rank.getId(), rank.getLevel())) { continue; }
				affected++;
				if (actor != collector) { recipients.put(actor.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ALLY); }
			}
			metrics.put("nativeMaguenRecipients", (double) affected);
			AcademyRaidReinforcement068.respond(party, enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
			metrics.put("nativeMaguenFollowupActions", (double) (actions.size() - openingActions));
			return new AcademyCampaign.Result("MEASURED", actions, (int) party.stream().filter(player -> !player.isAlikeDead()).count(),
				(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, new AcademyCampaign.Opening(context, snapshot, rank.getId(), -1, false, false), atoms, recipients);
		}
		catch (ReflectiveOperationException failure) { throw new IllegalStateException("PRIVATE_MAGUEN_SPAWN", failure); }
		finally
		{
			maguen.abortCast();
			maguen.setTarget(null);
			maguen.setSpawn(null);
			if (maguen.isSpawned()) { maguen.setInstanceId(0); maguen.deleteMe(); }
			IdManager.getInstance().releaseId(maguen.getObjectId());
		}
	}

	private static List<AcademyEffectTrace.Atom> cast(Folk maguen, Player collector, Skill rank, Set<Creature> roster, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		if (!MaguenPlasma.supplies(maguen, rank)) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_RANK"); }
		PlayerNativeWork.run(maguen, List.of(collector), "ACADEMY_MAGUEN_TARGET", () -> maguen.setTarget(collector));
		final var recipients = rank.getTargetList(maguen, false, collector);
		if (!recipients.contains(collector) || recipients.stream().anyMatch(target -> !roster.contains(target)))
		{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_RECIPIENTS"); }
		try (var trace = AcademyEffectTrace.openOpponent(collector.getNativeWorkOwner(), maguen, collector, rank, roster, AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(maguen, recipients, "ACADEMY_MAGUEN_PLASMA", () ->
			{
				maguen.setTarget(collector);
				maguen.doCast(rank);
			});
			await(trace, collector, deadline, cancelled);
			final var status = collector.getEffectList().getBuffInfoBySkillId(rank.getId());
			if (!AcademyScenario066.statusActive(status, maguen, rank.getId(), rank.getLevel()))
			{ throw new AcademyActors.Unsupported("EXACT_MAGUEN_STATUS_" + rank.getId()); }
			return trace.atoms();
		}
	}

	private static void await(AcademyEffectTrace trace, Player collector, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(7));
		while (!trace.primaryCastFinished() && !collector.isAlikeDead() && System.nanoTime() < until) { AcademyNpcScenario068.pause(cancelled); }
		if (!trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_CAST_FINISH"); }
	}

	private static double stat(Player collector, MaguenPlasma.Family family)
	{
		return switch (family)
		{
			case BISTAKON -> collector.getPAtk(null);
			case COKRAKON -> collector.getPAtkSpd();
			case REPTILIKON -> collector.getStat().getCriticalHit(null, null);
		};
	}
}
