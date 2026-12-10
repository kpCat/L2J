package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.HotSpringsDisease;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Representative field exposures with unmodified stock timing, effects and conditions. */
public final class AcademyFixedZone068
{
	private static final String PREFIX = "effect-hazard:";
	static final int SECONDS = 13;
	static final int DESERT_HEAT = 5399, CARAVAN_REMEDY = 9702, HEAT_PROTECTION = 2341;
	private static final Source HEAT = new Source("area_dehydration", DESERT_HEAT, 1, 80, Effect.HP_TICK);
	enum Effect { STAT, HP_TICK, CURE, RECHARGE, TRAVEL_SPEED }
	record Source(String name, int skill, int rank, int level, Effect effect)
	{
		String encounter(boolean full) { return PREFIX + name.replace(' ', '_') + (full ? ":full" : ":lead"); }
		Skill skillDefinition() { return SkillData.getInstance().getExactSkill(skill, rank); }
		int diseaseNpc()
		{
			return switch (skill)
			{
				case 4556 -> 21314;
				case 4557 -> 21316;
				case 4558 -> 21317;
				default -> 0;
			};
		}
		EffectZone zone()
		{
			final var zone = ZoneManager.getInstance().getZoneByName(name, EffectZone.class);
			return zone != null && zone.isEnabled() && zone.getInstanceTemplateId() <= 0 && zone.getInstanceId() <= 0
				&& InstanceType.Player.isType(zone.getTargetType()) && zone.configuredRanks().equals(Map.of(skill, rank)) ? zone : null;
		}
	}

	static final List<Source> SOURCES = List.of(
		new Source("spore_boss_poison_zone", 4070, 1, 48, Effect.STAT),
		new Source("devil_poison_001", 4148, 4, 45, Effect.HP_TICK),
		new Source("fireswamp_1", 4150, 1, 64, Effect.HP_TICK),
		new Source("godad_fire_zone1", 4150, 5, 76, Effect.HP_TICK),
		new Source("18_25_naia_pillar_red", 4625, 8, 82, Effect.STAT),
		HEAT,
		new Source("godard11_2614_area_01", 5596, 1, 78, Effect.HP_TICK),
		new Source("oren21_2220_a01_3", 6435, 1, 80, Effect.HP_TICK),
		new Source("oren21_2220_a01_2", 6435, 2, 82, Effect.HP_TICK),
		new Source("oren21_2220_a01_1", 6435, 3, 84, Effect.HP_TICK),
		new Source("oren21_mb2220_ugoz01", 6436, 1, 84, Effect.HP_TICK));
	static final List<Source> SUPPORT = List.of(
		new Source("spa_22", 4556, 1, 74, Effect.CURE),
		new Source("spa_12", 4557, 1, 74, Effect.CURE),
		new Source("spa_32", 4558, 1, 75, Effect.CURE),
		new Source("20_17_ancient_tree_1", 5621, 9, 77, Effect.RECHARGE),
		new Source("Fantasy Isle Magic Zone", 22300, 1, 68, Effect.TRAVEL_SPEED));

	private AcademyFixedZone068() { }

	public static boolean isEncounter(String encounter) { return source(encounter) != null; }

	static Source source(String encounter)
	{
		if (AcademyZoneOverlap068.ENCOUNTER.equals(encounter)) { return AcademyZoneOverlap068.primary(); }
		if (encounter == null || !encounter.startsWith(PREFIX)) { return null; }
		if (heatNight(encounter) != null) { return HEAT; }
		for (var source : SOURCES)
		{
			if (encounter.equals(source.encounter(true)) || encounter.equals(source.encounter(false))) { return source; }
		}
		for (var source : SUPPORT)
		{
			if (encounter.equals(source.encounter(true)) || encounter.equals(source.encounter(false))) { return source; }
		}
		return null;
	}

	static String heatEncounter(boolean full, boolean night) { return HEAT.encounter(full) + (night ? ":night" : ":day"); }

	private static Boolean heatNight(String encounter)
	{
		if (encounter.equals(heatEncounter(true, false)) || encounter.equals(heatEncounter(false, false))) { return false; }
		if (encounter.equals(heatEncounter(true, true)) || encounter.equals(heatEncounter(false, true))) { return true; }
		return null;
	}

	static boolean fullExposure(Source source, String encounter)
	{
		return encounter.equals(source.encounter(true)) || AcademyZoneOverlap068.ENCOUNTER.equals(encounter) || source == HEAT
			&& (encounter.equals(heatEncounter(true, false)) || encounter.equals(heatEncounter(true, true)));
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, Source source,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final var stock = source.zone();
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String encounter = recipe.setup().encounter();
		final Boolean night = heatNight(encounter);
		final var intended = fullExposure(source, encounter) ? allies : List.of(owner);
		final var diseases = source.effect() == Effect.CURE ? prepareDiseases(enemies.getFirst(), owner, source, deadline, cancelled) : List.<Integer>of();
		if (source.effect() == Effect.RECHARGE)
		{
			for (var ally : intended)
			{
				PlayerNativeWork.run(ally, "ACADEMY_ZONE_MP_DEFICIT", () -> ally.setCurrentMp(ally.getMaxRecoverableMp() * .45));
			}
		}
		final String context = AcademyTactics.fixedZoneComponentKey(owner, rank, stock);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_EFFECT_ZONE_SOURCE"); }
		final var zone = stock.academyFixedCopy(owner, rank, AcademyZoneEfficacy068.footprint(intended), night);
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final long observationDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(7));
		final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
		final boolean plainsRanged = rank.getId() == 6435 || rank.getId() == 6436;
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var ally : allies)
					{ PlayerNativeWork.run(ally, "ACADEMY_HAZARD_ENTER", () -> zone.revalidateInZone(ally)); }
					if (allies.stream().anyMatch(ally -> zone.academyRecipient(ally, rank) != intended.contains(ally)))
					{ throw new AcademyActors.Unsupported("EXACT_EFFECT_ZONE_RECIPIENTS"); }
					if (source.effect() == Effect.HP_TICK) { observeDamageForecast(metrics, owner, zone, rank, knowledge); }
					if (plainsRanged)
					{
						observePlainsRangedForecast(metrics, owner, enemies.getFirst(), zone, knowledge, observationDeadline);
						if (intended.size() > 1)
						{
							final var another = AcademyTactics.plainsRangedForecast(intended.get(1), enemies.getFirst(), List.of(zone),
								knowledge, observationDeadline, false);
							metrics.put("nativePlainsSecondActorForecast", another == null ? 0d : another.hit());
						}
					}
					if (source.effect() == Effect.STAT)
					{
						observeAttackTiming(metrics, owner, zone, knowledge);
						observeWalkTiming(metrics, owner, intended, zone, knowledge);
					}
				}
				while (!observed(trace, source.effect()) && System.nanoTime() < observationDeadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!observed(trace, source.effect())) { throw new AcademyActors.Unsupported("EXACT_EFFECT_ZONE_NO_OBSERVATION"); }
				atoms = trace.atoms();
			}
			metrics.put("nativeHazardZone", (double) stock.getId());
			metrics.put("nativeHazardRecipients", (double) intended.size());
			metrics.put("nativeHazardOutside", (double) (allies.size() - intended.size()));
			metrics.put("nativeHazardHpLoss", atoms.stream().filter(AcademyFixedZone068::damage).mapToDouble(atom -> atom.before() - atom.after()).sum());
			if (plainsRanged && metrics.containsKey("nativePlainsProjectedHit"))
			{
				final var active = AcademyTactics.plainsRangedForecast(owner, enemies.getFirst(), List.of(zone), knowledge, deadline, false);
				if (active != null && active.active())
				{
					metrics.put("nativePlainsActiveHit", active.hit());
					metrics.put("nativePlainsRemainingCriticalGain", active.criticalPowerGain() + active.criticalRateGain());
				}
				final long strikeUntil = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
				final var strike = AcademyNpcScenario068.basicAttack(owner, enemies.getFirst(), false, strikeUntil, cancelled);
				if (strike != null) { metrics.put("nativePlainsShotDamage", strike.hp()); }
			}
			if (night != null)
			{
				metrics.put("nativeZoneNight", night ? 1d : 0d);
				metrics.put("nativeZoneHeatProtection", owner.isAffectedBySkill(HEAT_PROTECTION) ? 1d : 0d);
			}
			if (source.effect() == Effect.CURE)
			{
				metrics.put("nativeZoneDiseasesBefore", (double) diseases.size());
				metrics.put("nativeZoneDiseasesAfter", (double) diseases.stream().filter(owner::isAffectedBySkill).count());
			}
			if (source.effect() == Effect.TRAVEL_SPEED)
			{
				leave(zone, allies);
				metrics.put("nativeZoneBuffAfterExit", owner.isAffectedBySkill(rank.getId()) ? 1d : 0d);
			}
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(allies, enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(a -> !a.isAlikeDead()).count(),
				(int) enemies.stream().filter(npc -> !npc.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			leave(zone, allies);
		}
	}

	private static List<Integer> prepareDiseases(Monster enemy, Player owner, Source source, long deadline, BooleanSupplier cancelled)
		throws InterruptedException
	{
		final var diseases = HotSpringsDisease.diseases(enemy.getId());
		if (enemy.getId() != source.diseaseNpc() || diseases.size() != 2)
		{ throw new AcademyActors.Unsupported("EXACT_HOT_SPRINGS_DISEASE_SOURCE"); }
		for (int id : diseases)
		{
			final var rank = HotSpringsDisease.next(enemy, owner, id);
			final boolean[] issued = { false };
			PlayerNativeWork.run(enemy, List.of(owner), "ACADEMY_HOT_SPRINGS_DISEASE", () -> issued[0] = HotSpringsDisease.infect(enemy, owner, rank));
			while (issued[0] && (enemy.isCastingNow() || enemy.isCastingSimultaneouslyNow()) && System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			if (rank == null || !AcademyScenario066.statusActive(owner.getEffectList().getBuffInfoBySkillId(id), enemy, id, rank.getLevel()))
			{ throw new AcademyActors.Unsupported("EXACT_HOT_SPRINGS_DISEASE_OBSERVATION"); }
		}
		return diseases;
	}

	private static void leave(EffectZone zone, List<Player> allies)
	{
		synchronized (zone)
		{
			for (var ally : allies)
			{ PlayerNativeWork.run(ally, "ACADEMY_HAZARD_EXIT", () -> zone.removeCharacter(ally)); }
		}
	}

	static boolean damage(Atom atom)
	{
		return atom.phase().equals("TICK") && atom.operation().equals("HP") && atom.after() < atom.before();
	}

	private static void observePlainsRangedForecast(Map<String, Double> metrics, Player owner, Monster enemy, EffectZone zone,
		AcademyKnowledge knowledge, long deadline)
	{
		final var forecast = AcademyTactics.plainsRangedForecast(owner, enemy, List.of(zone), knowledge, deadline, false);
		if (forecast == null || forecast.active()) { return; }
		metrics.put("nativePlainsCurrentHit", forecast.currentHit());
		metrics.put("nativePlainsProjectedHit", forecast.hit());
		metrics.put("nativePlainsCriticalRateGain", forecast.criticalRateGain());
		metrics.put("nativePlainsCriticalPowerGain", forecast.criticalPowerGain());
		for (var estimate : forecast.estimates())
		{ metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
	}

	static void observeDamageForecast(Map<String, Double> metrics, Player owner, EffectZone zone, Skill rank, AcademyKnowledge knowledge)
	{
		final var forecast = AcademyTactics.projectedZoneDamage(owner, zone, rank, knowledge);
		if (forecast == null) { return; }
		final long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(100);
		PhantomTacticalDecision.supportZoneDangerMillis(owner, forecast, until).ifPresent(danger ->
		{
			metrics.put("nativeZonePredictedTick", forecast.tick());
			metrics.put("nativeZonePulseChance", forecast.pulseChance());
			metrics.put("nativeZoneLandChance", forecast.landChance());
			metrics.put("nativeZoneSupportDangerMs", (double) danger);
			for (var learned : forecast.estimates())
			{ metrics.put(AcademyAdaptivePlanner.consultedComponent(learned.feature(), learned.change()), 1d); }
		});
	}

	private static void observeAttackTiming(Map<String, Double> metrics, Player owner, EffectZone zone, AcademyKnowledge knowledge)
	{
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(100);
		final var timing = PhantomTacticalDecision.zoneAttackTiming(owner, List.of(zone), knowledge, deadline, false);
		if (timing == null) { return; }
		metrics.put("nativeZoneCurrentAttackSeconds", AcademyTactics.normalAttackSeconds(owner.getPAtkSpd()));
		metrics.put("nativeZoneProjectedAttackSeconds", timing.seconds());
		metrics.put("nativeZoneProjectedSpeedLoss", timing.speedLoss());
		final var learned = timing.estimate();
		if (learned != null) { metrics.put(AcademyAdaptivePlanner.consultedComponent(learned.feature(), learned.change()), 1d); }
	}

	private static void observeWalkTiming(Map<String, Double> metrics, Player owner, List<Player> intended, EffectZone zone,
		AcademyKnowledge knowledge)
	{
		final var foot = intended.stream().filter(member -> member != owner && AcademyActions.arenaPath(owner, member.getLocation()))
			.max(java.util.Comparator.comparingDouble(owner::calculateDistance3D)).orElse(null);
		if (foot == null) { return; }
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(100);
		final var route = L2jCombatBackend.previewZoneWalkTiming(owner, new Location(foot), List.of(zone), knowledge, deadline);
		if (route.projection() == null) { return; }
		metrics.put("nativeZoneWalkDistance", owner.calculateDistance3D(foot));
		metrics.put("nativeZoneWalkStockSeconds", route.stockSeconds());
		metrics.put("nativeZoneWalkProjectedSeconds", route.seconds());
		metrics.put("nativeZoneWalkSpeedLoss", route.projection().speedLoss());
		final var outside = new Location(owner.getX() + 512, owner.getY(), owner.getZ());
		final var exit = L2jCombatBackend.previewZoneWalkTiming(owner, outside, List.of(zone), knowledge, deadline);
		metrics.put("nativeZoneWalkExitDelta", exit.seconds() - exit.stockSeconds());
		final var learned = route.projection().estimate();
		if (learned != null) { metrics.put(AcademyAdaptivePlanner.consultedComponent(learned.feature(), learned.change()), 1d); }
	}

	static boolean observed(AcademyEffectTrace trace, Effect effect)
	{
		final var atoms = trace.atoms();
		if (atoms.stream().anyMatch(atom -> atom.operation().equals("ZONE_CONDITION")
			|| atom.operation().equals("ZONE_PULSE") && atom.after() == 0)) { return true; }
		return trace.primaryCastFinished() && atoms.stream().anyMatch(atom ->
			atom.phase().equals("TRIAL") && (atom.operation().equals("RESIST") || atom.operation().equals("INSTANT_RESIST")) && atom.after() == 1
			|| switch (effect)
			{
				case HP_TICK -> damage(atom);
				case STAT, TRAVEL_SPEED -> atom.phase().equals("STAT") && atom.before() != atom.after();
				case CURE -> atom.operation().equals("STATUS_REMOVAL_COUNT");
				case RECHARGE -> atom.operation().equals("MP") && atom.after() > atom.before();
			});
	}
}
