package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.model.zone.type.ShyeedVictoryZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A genuine ordinary raid settlement unlocks its native effect zone inside the private scene. */
final class AcademyRaidVictoryZone068
{
	static final int SECONDS = 23;

	private AcademyRaidVictoryZone068() { }

	static boolean admits(AcademyScenarioSpec setup, Skill rank)
	{
		return setup != null && rank != null && rank.getId() == ShyeedVictoryZone.SKILL && rank.getLevel() == ShyeedVictoryZone.RANK
			&& setup.encounter().equals("raid:stock") && setup.left().size() >= AcademyScenarioSpec.MIN_RAID_PARTY
			&& !setup.npcs().isEmpty() && setup.npcs().getFirst().id() == ShyeedVictoryZone.BOSS
			&& setup.npcCast() != null && setup.npcCast().source() == 0 && setup.npcCast().recipient() == 0
			&& setup.npcCast().id() == rank.getId() && setup.npcCast().rank() == rank.getLevel();
	}

	static EffectZone stock()
	{
		final var zone = ZoneManager.getInstance().getZoneById(ShyeedVictoryZone.ZONE, EffectZone.class);
		return ShyeedVictoryZone.supplies(zone) ? zone : null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final var boss = enemies.getFirst();
		final var stock = stock();
		if (stock == null || !(boss instanceof RaidBoss) || boss.isAlikeDead() || !scene.contains(boss) || recipe.durationSeconds() < 10)
		{ throw new AcademyActors.Unsupported("EXACT_RAID_VICTORY_ZONE_SOURCE"); }
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var openingHit = AcademyRaidReinforcement068.hitThatDamages(owner, boss, start + TimeUnit.SECONDS.toNanos(4), cancelled);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		// Settle the finishing phase on the raid body while its guards remain live in the same scene.
		AcademyRaidReinforcement068.respond(allies, List.of(boss), actions, Set.of(), start,
			deadline - TimeUnit.SECONDS.toNanos(5), knowledge, cancelled);
		if (!boss.isDead()) { throw new AcademyActors.Unsupported("EXACT_RAID_VICTORY_BOSS_SURVIVED:" + Math.round(boss.getCurrentHp())); }
		final String context = AcademyTactics.raidVictoryZoneComponentKey(owner, boss, rank, stock);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_RAID_VICTORY_ZONE_CONTEXT"); }
		final var living = allies.stream().filter(ally -> !ally.isAlikeDead()).toList();
		final var zone = stock.academyVictoryCopy(owner, boss, rank, AcademyZoneEfficacy068.footprint(living));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies.stream().filter(scene::contains).toList());
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var ally : living)
					{ PlayerNativeWork.run(ally, "ACADEMY_VICTORY_ZONE_ENTER", () -> zone.revalidateInZone(ally)); }
				}
				while ((!trace.primaryCastFinished() || living.stream().anyMatch(ally -> !ally.isAffectedBySkill(rank.getId())))
					&& System.nanoTime() < deadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!trace.primaryCastFinished() || living.stream().anyMatch(ally -> !ally.isAffectedBySkill(rank.getId())))
				{ throw new AcademyActors.Unsupported("EXACT_RAID_VICTORY_ZONE_RECIPIENTS"); }
				atoms = trace.atoms();
			}
			final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
			metrics.put("nativeVictoryZone", (double) stock.getId());
			metrics.put("nativeVictoryDefeated", (double) boss.getId());
			metrics.put("nativeVictoryGuardCount", (double) (enemies.size() - 1));
			metrics.put("nativeVictoryZoneRecipients", (double) living.size());
			metrics.put("nativeVictoryRaidDamage", (openingHit == null ? 0 : openingHit.hp()) + actions.stream().filter(action -> action.targetId() == boss.getObjectId())
				.mapToDouble(AcademyCampaign.Action::hp).sum());
			return new AcademyCampaign.Result("MEASURED", actions, living.size(),
				(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var ally : living)
				{ PlayerNativeWork.run(ally, "ACADEMY_VICTORY_ZONE_EXIT", () -> zone.removeCharacter(ally)); }
			}
		}
	}
}
