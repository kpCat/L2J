package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairRecovery;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidThreatFocus;

/** Ordinary raid party response to a boss that can revive its fallen partner. */
final class AcademyRaidPairRecovery068
{
	static final int LOW_HP = 1;
	static final int SURVIVOR_HP = 250;
	static final int SECONDS = 35;
	static final String DELAY = "-1:INTRINSIC:RaidPairRecovery:INSTANT:RECOVERY_DELAY:SOURCE";

	private AcademyRaidPairRecovery068() { }

	static Skill rank() { return RaidPairRecovery.rank(); }
	static boolean rank(Skill skill) { return skill != null && skill == rank(); }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var party = scene.left();
		final var bosses = scene.monsters();
		if (!recipe.setup().pairedRaidRecovery() || !rank(rank) || party.size() < AcademyScenarioSpec.MIN_RAID_PARTY
			|| !scene.right().isEmpty() || bosses.size() != 2 || !(bosses.getFirst() instanceof RaidBoss first)
			|| !(bosses.getLast() instanceof RaidBoss second) || !RaidPairPosition.pair(first.getId(), second.getId())
			|| first.isAlikeDead() || second.isAlikeDead() || first.isInvul() || second.isInvul())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_RECOVERY_ROSTER"); }

		final var lead = party.getFirst();
		final var striker = party.get(1);
		final String context = AcademyTactics.opponentComponentKey(lead, first, first, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_RECOVERY_CONTEXT"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String snapshot = AcademyNativeEpisode.initialDigest(party, bosses, recipe.setup());
		bosses.forEach(boss ->
		{
			boss.disableCoreAI(true);
			boss.setMortal(false);
		});
		if (RaidPairPosition.refresh(first, second))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_RECOVERY_SPACING"); }
		final double firstContact = defeat(lead, first, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(9)), cancelled);
		if (!first.isDead())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_FIRST_FALL_" + combatState(lead, first)); }
		final long fallenAt = System.nanoTime();
		final long recoveryAt = fallenAt + TimeUnit.MILLISECONDS.toNanos(RaidPairRecovery.RECOVERY_MILLIS);
		if (recoveryAt >= deadline) { throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_RECOVERY_BUDGET"); }

		final var estimate = estimate(context, knowledge);
		final long forecast = estimate == null ? RaidPairRecovery.RECOVERY_MILLIS : Math.round(estimate.change());
		final double soloDamagePerSecond = firstContact * 1000 / Math.max(1, lead.calculateTimeBetweenAttacks());
		final double strikerRate = firstContact * striker.getPAtk(second) * 1000
			/ (Math.max(1, lead.getPAtk(first)) * Math.max(1, striker.calculateTimeBetweenAttacks()));
		final double predictedRate = soloDamagePerSecond + strikerRate;
		final boolean switchFocus = PhantomRaidThreatFocus.finishBeforeRecovery(second.getCurrentHp(), predictedRate, forecast);
		final double secondContact;
		if (switchFocus)
		{
			secondContact = defeat(striker, second, Math.min(recoveryAt, fallenAt + TimeUnit.SECONDS.toNanos(6)), cancelled);
		}
		else
		{
			// A short native contact gives the survivor a real threat target before the scheduled recovery.
			final var hit = AcademyRaidReinforcement068.hitThatDamages(striker, second,
				Math.min(recoveryAt, fallenAt + TimeUnit.SECONDS.toNanos(9)), cancelled);
			if (hit == null)
			{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_SURVIVOR_CONTACT_" + combatState(striker, second)); }
			secondContact = hit.hp();
		}

		final var metrics = AcademyNpcScenario068.identity(first, lead, first);
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		metrics.put("nativeRaidPairFirstContact", firstContact);
		metrics.put("nativeRaidPairSecondContact", secondContact);
		metrics.put("nativeRaidPairPredictedRate", predictedRate);
		metrics.put("nativeRaidPairForecastDelay", (double) forecast);
		metrics.put("nativeRaidPairSwitchedFocus", switchFocus ? 1d : 0d);
		if (estimate != null) { metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
		final long measuredDelay;
		if (second.isDead())
		{
			if (RaidPairRecovery.revive(first, second) || !first.isDead())
			{ throw new IllegalStateException("ACADEMY_RAID_PAIR_RECOVERY_WITHOUT_SURVIVOR"); }
			measuredDelay = 0;
		}
		else
		{
			while (System.nanoTime() < recoveryAt) { AcademyNpcScenario068.pause(cancelled); }
			if (System.nanoTime() >= deadline || !first.isDead())
			{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_RECOVERY_PRECONDITION"); }
			final double before = first.getCurrentHp();
			final double survivingHp = second.getCurrentHp();
			final var threat = second.getMostHated();
			PlayerNativeWork.run(first, List.of(second, striker), "ACADEMY_RAID_PAIR_RECOVERY", () ->
			{
				if (!RaidPairRecovery.revive(first, second))
				{ throw new IllegalStateException("ACADEMY_RAID_PAIR_RECOVERY_REFUSED"); }
			});
			measuredDelay = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - fallenAt);
			if (first.isDead() || first.getCurrentHp() != survivingHp || !second.isInvul())
			{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_MIRROR_HP"); }
			atoms.add(atom(lead, first, rank, "HP", before, first.getCurrentHp()));
			atoms.add(atom(lead, first, rank, "RECOVERY_DELAY", 0, measuredDelay));
			metrics.put("nativeRaidPairSurvivorHp", survivingHp);
			metrics.put("nativeRaidPairRestoredHp", first.getCurrentHp());
			metrics.put("nativeRaidPairInheritedThreat", threat != null && first.getMostHated() == threat ? 1d : 0d);
			metrics.put("nativeRaidPairSurvivorGuard", second.isInvul() ? 1d : 0d);
		}
		atoms.add(atom(lead, first, rank, "DEAD", 1, first.isDead() ? 1 : 0));
		metrics.put("nativeRaidPairRecoveryMillis", (double) measuredDelay);
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) party.stream().filter(member -> !member.isAlikeDead()).count(),
			(int) bosses.stream().filter(boss -> !boss.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
			new AcademyCampaign.Opening(context, snapshot, rank.getId(), -1, false, estimate != null), atoms, Map.of());
	}

	private static AcademyKnowledge.ComponentEstimate estimate(String context, AcademyKnowledge knowledge)
	{
		final int stock = RaidPairRecovery.RECOVERY_MILLIS;
		if (knowledge == null || !knowledge.products() || !knowledge.hasComponentRank(RaidPairRecovery.ARISING, 1)) { return null; }
		return knowledge.components(context).stream().filter(row -> row.feature().equals(context + "!" + DELAY)
			&& row.change() >= stock * 3L / 4 && row.change() <= stock * 5L / 4).findFirst().orElse(null);
	}

	private static double defeat(Player striker, RaidBoss boss, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		while (System.nanoTime() < deadline)
		{
			final var hit = AcademyRaidReinforcement068.hitThatDamages(striker, boss, deadline, cancelled);
			if (hit == null) { break; }
			final var fallen = new boolean[1];
			PlayerNativeWork.run(boss, List.of(striker), "ACADEMY_RAID_PAIR_FALL",
				() -> fallen[0] = RaidPairRecovery.fall(boss, hit.hp()));
			if (fallen[0]) { return hit.hp(); }
		}
		return 0;
	}

	private static String combatState(Player striker, RaidBoss boss)
	{
		return "DIST_" + Math.round(striker.calculateDistance3D(boss)) + "_HP_" + Math.round(boss.getCurrentHp())
			+ "_LOS_" + org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance().canSeeTarget(striker, boss)
			+ "_ATTACKABLE_" + boss.isAutoAttackable(striker);
	}

	private static AcademyEffectTrace.Atom atom(Player owner, RaidBoss source, Skill rank, String operation, double before, double after)
	{
		return new AcademyEffectTrace.Atom(owner.getObjectId(), owner.getNativeWorkOwner().epoch(), source.getObjectId(),
			source.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "RaidPairRecovery",
			"INSTANT", operation, before, after);
	}
}
