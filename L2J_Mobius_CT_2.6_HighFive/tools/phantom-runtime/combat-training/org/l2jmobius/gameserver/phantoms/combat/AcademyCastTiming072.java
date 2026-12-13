package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The requested delay is a stock value. Elapsed time and arrival at impact are separate observations. */
final class AcademyCastTiming072
{
	static final String SCHEMA = "ACADEMY_CAST_TIMING/1";
	static final String PROGRAMMED = "primitiveModelCastImpactMs", ADVERTISED = "primitiveModelCastAdvertisedMs";
	static final String LAUNCH = "primitiveNativeCastLaunchDelayMs", IMPACT = "primitiveNativeCastImpactDelayMs";
	static final String WALL = "primitiveNativeCastWallMs", MODE = "primitiveNativeCastScheduleMode";
	enum Mode { INLINE, QUEUED_ZERO_LAUNCH, QUEUED_TIMED_LAUNCH }
	record Forecast(int advertisedMillis, int requestedMillis) { }

	// The historical native executor can still use this trainer without an engine replacement.
	private static final boolean AVAILABLE = availableInLoadedEngine();

	static boolean available() { return AVAILABLE; }

	private static boolean availableInLoadedEngine()
	{
		try { return Creature.scheduledCastImpactMillis(0) == 0; }
		catch (NoSuchMethodError historicalEngine) { return false; }
	}

	static boolean stockDefinition(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isPassive() && !skill.isToggle() && !skill.isChanneling()
			&& !skill.isTriggeredSkill() && !skill.isSimultaneousCast() && !skill.isGMSkill();
	}

	static Optional<Forecast> forecast(Player actor, Skill skill)
	{
		if (!AVAILABLE || !stockDefinition(skill) || AcademyTactics.trainingSkill(actor, skill.getId()) != skill) { return Optional.empty(); }
		return calculate(actor, skill);
	}

	/** Evaluates a stock definition passed by the caller's exact rank preparation contract. */
	static Optional<Forecast> forecastProjectedRank(Player actor, Skill skill)
	{
		if (!AVAILABLE || !stockDefinition(skill)) { return Optional.empty(); }
		return calculate(actor, skill);
	}

	private static Optional<Forecast> calculate(Player actor, Skill skill)
	{
		final int advertised = actor.calculateSkillCastTime(skill);
		return advertised >= 0 ? Optional.of(new Forecast(advertised, Creature.scheduledCastImpactMillis(advertised))) : Optional.empty();
	}

	static OptionalInt fixed(Skill skill)
	{
		final long declared = (long) skill.getHitTime() + skill.getCoolTime();
		// A static magical cast can still consume the caster's shot-speed bonus.
		return AVAILABLE && declared >= 0 && declared <= Integer.MAX_VALUE && (declared == 0 || skill.isStatic() && !skill.isMagic())
			? OptionalInt.of(Creature.scheduledCastImpactMillis((int) declared)) : OptionalInt.empty();
	}

	static boolean matchesRequestedDelay(Map<String, Double> metrics)
	{
		final Double programmed = metrics.get(PROGRAMMED), launch = metrics.get(LAUNCH), impact = metrics.get(IMPACT);
		return programmed != null && launch != null && impact != null && programmed == launch + impact;
	}

	static Mode mode(int launchMillis)
	{
		return launchMillis < 0 ? Mode.INLINE : launchMillis == 0 ? Mode.QUEUED_ZERO_LAUNCH : Mode.QUEUED_TIMED_LAUNCH;
	}

	static Map<String, Double> capture(Optional<Forecast> forecast, AcademyEffectTrace trace, Player owner, Skill skill,
		List<AcademyEffectTrace.Atom> atoms)
	{
		return forecast.isPresent() ? Observed.capture(forecast.get(), trace, owner, skill, atoms) : Map.of();
	}

	private static final class Observed
	{
		private static Map<String, Double> capture(Forecast forecast, AcademyEffectTrace trace, Player owner, Skill skill,
			List<AcademyEffectTrace.Atom> atoms)
		{
			final var schedule = trace.completedCastSchedule();
			final var identity = owner.getNativeWorkOwner();
			if (schedule == null || identity == null) { return Map.of(); }
			final var clocks = atoms.stream().filter(a -> a.ownerId() == owner.getObjectId() && a.sourceId() == a.ownerId()
				&& a.ownerEpoch() == identity.epoch() && a.instanceId() == owner.getInstanceId()
				&& a.targetId() == a.ownerId() && a.skillId() == skill.getId() && a.rank() == skill.getLevel() && a.ordinal() == -1
				&& a.scope().equals("INTRINSIC") && a.handler().equals("Cast") && a.phase().equals("CLOCK")
				&& a.operation().equals("CAST_TO_IMPACT_MS") && a.before() == 0 && a.after() > 0).toList();
			if (clocks.size() != 1) { return Map.of(); }
			return Map.of(ADVERTISED, (double) forecast.advertisedMillis(), PROGRAMMED, (double) forecast.requestedMillis(),
				LAUNCH, (double) Math.max(0, schedule.launchMillis()), IMPACT, (double) Math.max(0, schedule.impactMillis()),
				WALL, clocks.getFirst().after(), MODE, (double) mode(schedule.launchMillis()).ordinal());
		}
	}

	private AcademyCastTiming072() { }
}
