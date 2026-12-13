package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Collections;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** Model of the integer damage offered by the ordinary MagicalDamage handler at an admitted impact. */
final class AcademyMagicDamageLaw
{
	static final String SCHEMA = "ACADEMY_MAGIC_DAMAGE_LAW/1";

	record Forecast(NavigableMap<Integer, Double> mass, double expectedDamage)
	{
		Forecast { mass = Collections.unmodifiableNavigableMap(mass); }
		int minimum() { return mass.firstKey(); }
		int maximum() { return mass.lastKey(); }
	}

	private record Admission(boolean sps, boolean bss, int spread, double critical, double success, double partial) { }

	static boolean supports(Skill skill)
	{
		return supports(skill, false);
	}

	static boolean supportsFirstImpact(Skill skill)
	{
		return supports(skill, true);
	}

	private static boolean supports(Skill skill, boolean followedByDebuff)
	{
		if (skill == null || !skill.isActive() || skill.isToggle() || skill.isChanneling()
			|| skill.isSuicideAttack() || skill.getId() == 4049 || skill.getTrapCounter() != null) { return false; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.isEmpty() || !followedByDebuff && effects.size() != 1) { return false; }
		final var effect = effects.getFirst();
		if (!effect.isInstant() || effect.hasAttachCondition() || !effect.getClass().getName().equals("handlers.skill.effects.MagicalDamage"))
		{ return false; }
		if (effects.stream().skip(1).anyMatch(later -> later.isInstant() || !later.getClass().getName().equals("handlers.skill.effects.Debuff")))
		{ return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.GENERAL && skill.hasEffects(scope)) { return false; }
		}
		return true;
	}

	static Optional<Forecast> forecast(Creature caster, Creature target, Skill skill)
	{
		return forecast(caster, target, skill, false);
	}

	static Optional<Forecast> firstImpact(Creature caster, Creature target, Skill skill)
	{
		return forecast(caster, target, skill, true);
	}

	private static Optional<Forecast> forecast(Creature caster, Creature target, Skill skill, boolean followedByDebuff)
	{
		if (!supports(skill, followedByDebuff) || caster == target || caster.isAlikeDead() || target.isAlikeDead()
			|| caster.getInstanceId() != target.getInstanceId()
			|| !(caster.isPlayer() || caster instanceof Monster) || !(target.isPlayer() || target instanceof Monster))
		{ return Optional.empty(); }
		final int spread = PlayerConfig.RANDOMIZE_MAGICAL_SKILL_DAMAGE ? caster.getRandomDamageSpread() : 0;
		final double crit = caster.getMCriticalHit(target, skill);
		final double shield = skill.ignoreShield() ? 0 : Formulas.trainingShieldRate(caster, target);
		if (spread < 0 || spread >= 100 || !Double.isFinite(crit) || !Double.isFinite(shield)) { return Optional.empty(); }
		final double critical = Math.clamp(Math.ceil(crit), 0, 1000) / 1000;
		final double success = PlayerConfig.ALT_GAME_MAGICFAILURES ? Math.clamp(Formulas.magicSuccessRate(caster, target, skill), 0, 100) / 100d : 1;
		final double partial = caster.isPlayer() && target.getLevel() - caster.getLevel() <= 9 ? (1 - success) * success : 0;
		final double perfect = shield > 0 ? Math.clamp(PlayerConfig.ALT_PERFECT_SHLD_BLOCK - 1d, 0, 100) / 100 : 0;
		final double block = (1 - perfect) * Math.clamp(Math.ceil(shield), 0, 100) / 100;
		final var admission = new Admission(skill.useSpiritShot() && caster.isChargedShot(ShotType.SPIRITSHOTS),
			skill.useSpiritShot() && caster.isChargedShot(ShotType.BLESSED_SPIRITSHOTS), spread, critical, success, partial);
		final var mass = new TreeMap<Integer, Double>();
		if (perfect > 0) { mass.put(1, perfect); }
		if (!underShield(mass, caster, target, skill, admission, Formulas.SHIELD_DEFENSE_FAILED, Math.max(0, 1 - perfect - block))
			|| !underShield(mass, caster, target, skill, admission, Formulas.SHIELD_DEFENSE_SUCCEED, block)) { return Optional.empty(); }
		final double expected = mass.entrySet().stream().mapToDouble(e -> e.getKey() * e.getValue()).sum();
		return mass.isEmpty() || !Double.isFinite(expected) ? Optional.empty() : Optional.of(new Forecast(mass, expected));
	}

	private static boolean underShield(TreeMap<Integer, Double> mass, Creature caster, Creature target, Skill skill,
		Admission input, byte shield, double probability)
	{
		final double critical = input.critical() * input.success();
		// A failed NPC check skips the critical multiplier but preserves the ordinary base.
		final double normal = (caster.isPlayer() ? input.success() : 1) - critical;
		return deposit(mass, caster, target, skill, input, shield, false, 0, probability * normal)
			&& deposit(mass, caster, target, skill, input, shield, true, 0, probability * critical)
			&& (!caster.isPlayer() || deposit(mass, caster, target, skill, input, shield, false, 1, probability * input.partial())
				&& deposit(mass, caster, target, skill, input, shield, false, 2, probability * (1 - input.success() - input.partial())));
	}

	private static boolean deposit(TreeMap<Integer, Double> mass, Creature caster, Creature target, Skill skill,
		Admission input, byte shield, boolean critical, int failures, double probability)
	{
		if (probability <= 0) { return true; }
		final var branch = Formulas.captureTrainingMagicBranch(caster, target, skill, shield, input.sps(), input.bss(), critical, failures);
		final double share = probability / (2 * input.spread() + 1);
		for (int roll = -input.spread(); roll <= input.spread(); roll++)
		{
			final double offered = branch.damage(1 + roll / 100d, 1);
			if (!Double.isFinite(offered)) { return false; }
			mass.merge(Math.max(0, (int) offered), share, Double::sum);
		}
		return true;
	}

	private AcademyMagicDamageLaw() { }
}
