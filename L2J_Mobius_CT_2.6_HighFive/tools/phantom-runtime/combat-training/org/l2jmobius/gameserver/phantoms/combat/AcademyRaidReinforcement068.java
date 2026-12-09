package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Observe the first stock reinforcement response and the party's real contact with the adds. */
final class AcademyRaidReinforcement068
{
	private AcademyRaidReinforcement068() { }

	static boolean designated(AcademyCampaign.Recipe recipe, Skill marker, Monster source)
	{
		final var cast = recipe.setup().npcCast();
		return marker != null && marker.getLevel() == 1 && marker.isPassive() && source instanceof RaidBoss
			&& recipe.setup().encounter().equals("raid:stock") && cast.source() == 0 && cast.recipient() == 0
			&& cast.id() == marker.getId() && cast.rank() == 1 && cast.reflectWeapon() == null && !cast.absorbProbe()
			&& RaidReinforcements.describes(source.getId(), marker.getId());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster boss, Skill marker,
		BooleanSupplier cancelled) throws Exception
	{
		final var observer = scene.left().getFirst();
		final var key = AcademyTactics.opponentComponentKey(observer, boss, boss, marker);
		if (key.isEmpty() || !scene.contains(boss) || scene.left().size() < AcademyScenarioSpec.MIN_RAID_PARTY
			|| scene.left().size() > 9 || scene.monsters().getFirst() != boss)
		{ throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			marker.getId(), -1, false, false);
		final int before = scene.monsters().size();
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var primary = hitThatDamages(observer, boss, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(4)), cancelled);
		if (primary == null || boss.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_TRIGGER_HIT"); }
		final long triggered = System.nanoTime();
		final var phases = Arrays.stream(RaidReinforcements.values()).filter(phase -> phase.marker() == marker.getId() && phase.ready(boss)).toList();
		final var metrics = AcademyNpcScenario068.identity(boss, observer, boss);
		metrics.put("nativeRaidReinforcementTriggerHp", primary.hp());
		metrics.put("nativeRaidReinforcementBossHpPermille", 1000.0 * boss.getCurrentHp() / boss.getMaxHp());
		metrics.put("nativeRaidReinforcementPhases", (double) phases.size());
		final var random = new SplittableRandom(recipe.seed());
		for (var phase : phases)
		{
			final long arrival = triggered + TimeUnit.MILLISECONDS.toNanos(phase.arrival());
			if (arrival >= deadline) { throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_BUDGET"); }
			while (System.nanoTime() < arrival) { AcademyNpcScenario068.pause(cancelled); }
			for (var member : phase.members(random::nextInt))
			{
				final var added = scene.addRaidReinforcement(boss, phase, member);
				metrics.put("nativeRaidReinforcementTemplate" + (scene.monsters().size() - before), (double) added.getId());
			}
		}
		final var roster = scene.monsters();
		final boolean pursuesTank = phases.contains(RaidReinforcements.SHADOW_QUARTER);
		if (pursuesTank && before < roster.size())
		{
			final var attack = AcademyNpcScenario068.basicAttack(observer, roster.get(before), true, deadline, cancelled);
			if (attack != null) { metrics.put("nativeRaidReinforcementIncoming", 1d); }
		}
		int contacts = 0;
		for (int i = before; i < roster.size() && System.nanoTime() < deadline; i++)
		{
			final var responder = scene.left().get((i - before) % 2 == 0 ? 5 : 3);
			if (AcademyNpcScenario068.basicAttack(responder, roster.get(i), false, deadline, cancelled) != null) { contacts++; }
		}
		metrics.put("nativeRaidReinforcementContacts", (double) contacts);
		metrics.put("nativeRaidReinforcementMembers", (double) (roster.size() - before));
		final var atom = new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), boss.getObjectId(), boss.getObjectId(),
			boss.getInstanceId(), marker.getId(), marker.getLevel(), -1, "INTRINSIC", "RaidReinforcement", "OBSERVE", "ADDS",
			before, roster.size());
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) roster.stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, List.of(atom), Map.of());
	}

	private static AcademyImpact.Settlement hitThatDamages(Player observer, Monster boss, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		while (System.nanoTime() < deadline)
		{
			if (!observer.isAttackDisabled())
			{
				final var attack = AcademyNpcScenario068.basicAttack(observer, boss, false, deadline, cancelled);
				if (attack != null && attack.hp() > 0) { return attack; }
			}
			AcademyNpcScenario068.pause(cancelled);
		}
		return null;
	}
}
