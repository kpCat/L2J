package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Action;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A separated raid pair follows the regrouping tank before ordinary attacks resume. */
final class AcademyRaidPair068
{
	private static final int ULTIMATE_DEFENSE = 110;

	private AcademyRaidPair068() { }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var party = scene.left();
		final var bosses = scene.monsters();
		if (party.size() < AcademyScenarioSpec.MIN_RAID_PARTY || !scene.right().isEmpty() || bosses.size() != 2
			|| !(bosses.getFirst() instanceof RaidBoss first) || !(bosses.getLast() instanceof RaidBoss second)
			|| !RaidPairPosition.pair(first.getId(), second.getId()) || recipe.setup().npcCast() != null || recipe.setup().raidFocusSlot() >= 0
			|| first.isDead() || second.isDead() || first.isInvul() || second.isInvul())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_ROSTER"); }

		final var tank = party.getFirst();
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long nextCheck = start + TimeUnit.MILLISECONDS.toNanos(RaidPairPosition.POLL_MILLIS);
		final String snapshot = AcademyNativeEpisode.initialDigest(party, bosses, recipe.setup());
		final double startingDistance = first.calculateDistance2D(second);

		// Match the stock twin encounter before either boss reaches its defeat phase.
		bosses.forEach(boss -> boss.setMortal(false));
		if (!RaidPairPosition.refresh(first, second) || !first.isInvul() || !second.isInvul())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_INITIAL_SEPARATION"); }
		try (var refused = AcademyActions.chooseAndDispatch(tank, party, bosses, false, 1, knowledge))
		{
			if (refused != null) { throw new IllegalStateException("ACADEMY_RAID_PAIR_SHIELDED_ACTION"); }
		}

		final int x = (first.getX() + second.getX()) / 2, y = (first.getY() + second.getY()) / 2;
		final var regroup = new Location(x, y, GeoEngine.getInstance().getHeight(x, y, tank.getZ()));
		final var tankOrigin = new Location(tank);
		if (!AcademyActions.arenaPath(tank, regroup) || !AcademyActions.arenaPath(first, regroup)
			|| !AcademyActions.arenaPath(second, regroup))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_REGROUP_PATH"); }
		PlayerNativeWork.run(tank, "ACADEMY_RAID_PAIR_REGROUP", () -> tank.moveToLocation(regroup.getX(), regroup.getY(), regroup.getZ(), 0));
		final long regroupDeadline = Math.min(nextCheck, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
		while (tank.calculateDistance2D(regroup) > 20 && System.nanoTime() < regroupDeadline && !tank.isAlikeDead())
		{ AcademyNpcScenario068.pause(cancelled); }
		final double tankMoved = tank.calculateDistance2D(tankOrigin);
		final double remaining = tank.calculateDistance2D(regroup);
		if (tankMoved < 20 || remaining > 20)
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_TANK_REGROUP_" + Math.round(tankMoved) + "_REMAINING_" + Math.round(remaining)); }

		final var defense = tank.getKnownSkill(ULTIMATE_DEFENSE);
		if (defense == null || !AcademyMechanics.safeForPrivateDispatch(defense) || !tank.checkDoCastConditions(defense)
			|| !defense.checkCondition(tank, tank, false, false))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_DEFENSE_RANK"); }
		final double initialPDef = tank.getPDef(null);
		PlayerNativeWork.run(tank, "ACADEMY_RAID_PAIR_HOLD", () ->
		{
			tank.setTarget(tank);
			tank.useMagic(defense, false, true);
		});
		while (tank.getPDef(null) <= initialPDef && System.nanoTime() < nextCheck && !tank.isAlikeDead())
		{ AcademyNpcScenario068.pause(cancelled); }
		final double defenseGain = tank.getPDef(null) - initialPDef;
		if (defenseGain <= 0 || !AcademyScenario066.statusActive(tank.getEffectList().getBuffInfoBySkillId(defense.getId()),
			tank, defense.getId(), defense.getLevel()))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_DEFENSE_NOT_OBSERVED"); }
		for (var boss : bosses)
		{
			PlayerNativeWork.run(boss, List.of(tank), "ACADEMY_RAID_PAIR_PURSUIT",
				() -> boss.getAI().notifyAction(Action.AGGRESSION, tank, 1000));
		}
		final var actions = new ArrayList<AcademyCampaign.Action>();
		final var healer = party.get(1);
		AcademyActions.Pending healing = null;
		try
		{
			while (System.nanoTime() < nextCheck && System.nanoTime() < deadline && !tank.isAlikeDead())
			{
				if (healing != null)
				{
					final var receipt = healing.poll();
					if (receipt != null)
					{
						if (receipt.verified()) { actions.add(AcademyCampaign.Action.from(receipt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))); }
						healing = null;
					}
				}
				if (healing == null && tank.getCurrentHp() < tank.getMaxRecoverableHp() * 0.9)
				{ healing = AcademyActions.recoverFromThreat(healer, tank, knowledge); }
				AcademyNpcScenario068.pause(cancelled);
			}
		}
		finally { if (healing != null) { healing.close(); } }

		if (tank.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_TANK_DEAD_HEALS_" + actions.size()); }
		if (System.nanoTime() >= deadline || !first.isInvul() || !second.isInvul())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_INTERRUPTED_BARRIER"); }
		if (RaidPairPosition.refresh(first, second) || first.isInvul() || second.isInvul())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_PAIR_STILL_SEPARATED_" + Math.round(first.calculateDistance2D(second))); }
		final double regroupedDistance = first.calculateDistance2D(second);
		final long releasedAt = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		final int shieldedHeals = actions.size();
		final var target = tank.calculateDistance2D(first) <= tank.calculateDistance2D(second) ? first : second;
		final var strike = AcademyRaidReinforcement068.hitThatDamages(tank, target,
			Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
		AcademyRaidReinforcement068.respond(party, bosses, actions, Set.of(), start, deadline, knowledge, cancelled);
		final var metrics = Map.of("nativeRaidPairStartDistance", startingDistance, "nativeRaidPairEndDistance", regroupedDistance,
			"nativeRaidPairTankMoved", tankMoved, "nativeRaidPairShieldMillis", (double) releasedAt,
			"nativeRaidPairAttackBlocked", 1d, "nativeRaidPairShieldedHeals", (double) shieldedHeals, "nativeRaidPairDefenseGain", defenseGain,
			"nativeRaidPairFirstStrikeHp", strike == null ? 0d : strike.hp(),
			"nativeRaidPairResumedHits", (double) actions.stream().filter(action -> action.hp() > 0
				&& (action.targetId() == first.getObjectId() || action.targetId() == second.getObjectId())).count());
		return new AcademyCampaign.Result("TIMEOUT", actions, (int) party.stream().filter(member -> !member.isDead()).count(),
			(int) bosses.stream().filter(boss -> !boss.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, new AcademyCampaign.Opening("", snapshot, 0, -1, false, false));
	}
}
