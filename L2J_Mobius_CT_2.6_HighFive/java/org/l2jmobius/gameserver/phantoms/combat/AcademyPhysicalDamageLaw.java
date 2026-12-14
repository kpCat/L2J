package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Collections;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** Discrete offered damage at the ordinary PhysicalDamage effect, including its own evasion roll. */
final class AcademyPhysicalDamageLaw
{
	static final String SCHEMA = "ACADEMY_PHYSICAL_DAMAGE_LAW/1";
	private static final int THREAT_ROLL_BUDGET = 8192;

	record Forecast(NavigableMap<Integer, Double> mass, double expectedDamage, double evasion)
	{
		Forecast { mass = Collections.unmodifiableNavigableMap(mass); }
		int minimum() { return mass.firstKey(); }
		int maximum() { return mass.lastKey(); }
	}

	private record Rolls(int spread, boolean twoDraws, boolean soulshot, double critical, double evasion, double perfect, double block)
	{
		int width() { return 2 * spread + 1; }
		int drawsPerBranch() { return twoDraws ? width() * width() : width(); }
		double exposed() { return Math.max(0, 1 - perfect - block); }
	}

	static boolean supports(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isToggle() || skill.isChanneling() || skill.isSuicideAttack()
			|| skill.getTrapCounter() != null) { return false; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.isEmpty()) { return false; }
		final var damage = effects.getFirst();
		if (!damage.isInstant() || damage.hasAttachCondition() || !damage.getClass().getName().equals("handlers.skill.effects.PhysicalDamage"))
		{ return false; }
		// A later native Debuff retains its own outcome. Other impact handlers need a separate model.
		if (effects.stream().skip(1).anyMatch(effect -> effect.isInstant() || !effect.getClass().getName().equals("handlers.skill.effects.Debuff")))
		{ return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.GENERAL && skill.hasEffects(scope)) { return false; }
		}
		return true;
	}

	static Optional<Forecast> forecast(Creature caster, Creature target, Skill skill)
	{
		return forecast(caster, target, skill, Integer.MAX_VALUE, false);
	}

	static Optional<Forecast> admittedImpact(Creature caster, Creature target, Skill skill)
	{
		return forecast(caster, target, skill, THREAT_ROLL_BUDGET, true);
	}

	static OptionalInt maximumThreat(Creature caster, Creature target, Skill skill)
	{
		final var forecast = forecast(caster, target, skill, THREAT_ROLL_BUDGET, false);
		return forecast.isPresent() ? OptionalInt.of(forecast.get().maximum()) : OptionalInt.empty();
	}

	private static Optional<Forecast> forecast(Creature caster, Creature target, Skill skill, int budget, boolean admitted)
	{
		if (!supports(skill) || caster == target || caster.isAlikeDead() || target.isAlikeDead()
			|| caster.getInstanceId() != target.getInstanceId()
			|| !(caster.isPlayer() || caster instanceof Monster) || !(target.isPlayer() || target instanceof Monster)
			|| caster.isMovementDisabled() && (skill.getFlyRadius() > 0 || skill.getFlyType() != null))
		{ return Optional.empty(); }
		final int spread = caster.getRandomDamageSpread();
		final double critical = skill.getBaseCritRate() > 0 ? Formulas.physicalCriticalRate(caster, target, skill) : 0;
		final double evasion = admitted ? 0 : Formulas.physicalSkillEvasionRate(target, skill);
		final double shield = skill.ignoreShield() ? 0 : Formulas.trainingShieldRate(caster, target);
		if (spread < 0 || spread >= 100 || !Double.isFinite(critical) || !Double.isFinite(evasion) || !Double.isFinite(shield))
		{ return Optional.empty(); }
		final double perfect = shield > 0 ? Math.clamp(PlayerConfig.ALT_PERFECT_SHLD_BLOCK - 1d, 0, 100) / 100 : 0;
		final double block = (1 - perfect) * percentage(shield);
		final var rolls = new Rolls(spread, PlayerConfig.RANDOMIZE_PHYSICAL_SKILL_DAMAGE,
			skill.isPhysical() && caster.isChargedShot(ShotType.SOULSHOTS), Math.clamp(Math.ceil(critical), 0, 1000) / 1000,
			percentage(evasion), perfect, block);
		final int shieldBranches = (rolls.exposed() > 0 ? 1 : 0) + (block > 0 ? 1 : 0);
		final int criticalBranches = rolls.critical() > 0 && rolls.critical() < 1 ? 2 : 1;
		if (rolls.evasion() < 1 && rolls.drawsPerBranch() * shieldBranches * criticalBranches > budget) { return Optional.empty(); }
		final var mass = new TreeMap<Integer, Double>();
		if (rolls.evasion() > 0) { mass.put(0, rolls.evasion()); }
		final double contact = 1 - rolls.evasion();
		if (contact * rolls.perfect() > 0) { mass.put(1, contact * rolls.perfect()); }
		if (!underShield(mass, caster, target, skill, rolls, Formulas.SHIELD_DEFENSE_FAILED, contact * rolls.exposed())
			|| !underShield(mass, caster, target, skill, rolls, Formulas.SHIELD_DEFENSE_SUCCEED, contact * rolls.block()))
		{ return Optional.empty(); }
		final double expected = mass.entrySet().stream().mapToDouble(e -> e.getKey() * e.getValue()).sum();
		return mass.isEmpty() || !Double.isFinite(expected) ? Optional.empty() : Optional.of(new Forecast(mass, expected, rolls.evasion()));
	}

	private static boolean underShield(TreeMap<Integer, Double> mass, Creature caster, Creature target, Skill skill,
		Rolls rolls, byte shield, double probability)
	{
		return deposit(mass, caster, target, skill, rolls, shield, false, probability * (1 - rolls.critical()))
			&& deposit(mass, caster, target, skill, rolls, shield, true, probability * rolls.critical());
	}

	private static boolean deposit(TreeMap<Integer, Double> mass, Creature caster, Creature target, Skill skill,
		Rolls rolls, byte shield, boolean critical, double probability)
	{
		if (probability <= 0) { return true; }
		final var branch = Formulas.captureTrainingPhysicalSkillBranch(caster, target, skill, shield, critical, rolls.soulshot());
		final double share = probability / rolls.drawsPerBranch();
		final int secondSpread = rolls.twoDraws() ? rolls.spread() : 0;
		for (int first = -rolls.spread(); first <= rolls.spread(); first++)
		{
			for (int second = -secondSpread; second <= secondSpread; second++)
			{
				final double offered = branch.applyAsDouble(1 + first / 100d, 1 + second / 100d);
				if (!Double.isFinite(offered)) { return false; }
				mass.merge(Math.max(0, (int) offered), share, Double::sum);
			}
		}
		return true;
	}

	private static double percentage(double threshold) { return Math.clamp(Math.ceil(threshold), 0, 100) / 100; }

	private AcademyPhysicalDamageLaw() { }
}
