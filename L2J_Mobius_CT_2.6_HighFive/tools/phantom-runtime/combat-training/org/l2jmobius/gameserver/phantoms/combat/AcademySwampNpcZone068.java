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
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Observe the actual zone buff bundle on a representative swamp opponent during a native field fight. */
public final class AcademySwampNpcZone068
{
	private static final String PREFIX = "swamp-npc-zone:";
	static final int SECONDS = 16;

	private AcademySwampNpcZone068() { }

	static String encounter(boolean full) { return PREFIX + (full ? "full" : "lead"); }

	public static boolean isEncounter(String encounter)
	{
		return encounter(true).equals(encounter) || encounter(false).equals(encounter);
	}

	static boolean admits(String encounter, List<AcademyScenarioSpec.Npc> opponents)
	{
		return !opponents.isEmpty() && (opponents.size() > 1 || encounter.equals(encounter(true)))
			&& opponents.stream().allMatch(npc -> EffectZone.SWAMP_MONSTERS.contains(npc.id()));
	}

	static EffectZone stock()
	{
		final var zone = ZoneManager.getInstance().getZoneByName(EffectZone.SWAMP_NPC_SOURCE, EffectZone.class);
		return zone != null && zone.isEnabled() && zone.isSwampNpcSource() ? zone : null;
	}

	static boolean supplies(int skill, int rank)
	{
		final var zone = stock();
		return zone != null && rank > 0 && zone.getSkillLevel(skill) == rank;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var observer = allies.getFirst();
		final var source = enemies.getFirst();
		final var stock = stock();
		final String context = AcademyTactics.swampZoneComponentKey(observer, source, rank, stock);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_SWAMP_NPC_ZONE"); }
		final var exposed = recipe.setup().encounter().equals(encounter(true)) ? enemies : List.of(source);
		final var zone = stock.academySwampCopy(observer, source, rank, AcademyZoneEfficacy068.footprint(exposed));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final double attack = source.getPAtk(null);
		final double attackSpeed = source.getPAtkSpd();
		final double critical = source.getCriticalHit(null, null);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long observationDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(9));
		final var metrics = AcademyNpcScenario068.identity(source, observer, source);
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, source, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var enemy : enemies)
					{ PlayerNativeWork.run(observer, List.of(enemy), "ACADEMY_SWAMP_ENTER", () -> zone.revalidateInZone(enemy)); }
					if (enemies.stream().anyMatch(enemy -> zone.academyRecipient(enemy, rank) != exposed.contains(enemy)))
					{ throw new AcademyActors.Unsupported("EXACT_SWAMP_NPC_ZONE_MEMBERS"); }
					final var forecast = AcademyTactics.swampPressure(observer, source, List.of(zone), knowledge, observationDeadline, false);
					if (forecast != null)
					{
						metrics.put("nativeSwampForecast", forecast.multiplier());
						metrics.put("nativeSwampForecastAttack", forecast.attackGain());
						metrics.put("nativeSwampForecastSpeed", forecast.speedGain());
						metrics.put("nativeSwampForecastCritical", forecast.criticalGain());
						for (var estimate : forecast.estimates())
						{ metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
					}
					if (enemies.size() > exposed.size())
					{
						final var outside = AcademyTactics.swampPressure(observer, enemies.getLast(), List.of(zone), knowledge, observationDeadline, false);
						metrics.put("nativeSwampOutsideForecast", outside == null ? 1d : outside.multiplier());
					}
				}
				while ((!trace.primaryCastFinished() || stock.configuredRanks().keySet().stream().anyMatch(id -> !source.isAffectedBySkill(id)))
					&& System.nanoTime() < observationDeadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				atoms = trace.atoms();
				if (atoms.stream().noneMatch(atom -> atom.operation().equals("ZONE_PULSE") || atom.operation().equals("ZONE_CONDITION")))
				{ throw new AcademyActors.Unsupported("EXACT_SWAMP_NPC_ZONE_NO_PULSE"); }
			}
			metrics.put("nativeSwampZone", (double) stock.getId());
			metrics.put("nativeSwampExposed", (double) exposed.size());
			metrics.put("nativeSwampOutside", (double) (enemies.size() - exposed.size()));
			metrics.put("nativeSwampBuffRanks", (double) stock.configuredRanks().keySet().stream().filter(source::isAffectedBySkill).count());
			metrics.put("nativeSwampAttackGain", source.getPAtk(null) - attack);
			metrics.put("nativeSwampSpeedGain", source.getPAtkSpd() - attackSpeed);
			metrics.put("nativeSwampCriticalGain", source.getCriticalHit(null, null) - critical);
			final var remaining = AcademyTactics.swampPressure(observer, source, List.of(zone), knowledge, deadline, false);
			metrics.put("nativeSwampRemainingForecast", remaining == null ? 1d : remaining.multiplier());
			final long strikeDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
			final var strike = AcademyNpcScenario068.basicAttack(observer, source, true, strikeDeadline, cancelled);
			metrics.put("nativeSwampIncomingHp", strike == null ? 0 : strike.hp());
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(allies, enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(actor -> !actor.isAlikeDead()).count(),
				(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var enemy : enemies)
				{ PlayerNativeWork.run(observer, List.of(enemy), "ACADEMY_SWAMP_EXIT", () -> zone.removeCharacter(enemy)); }
			}
		}
	}
}
