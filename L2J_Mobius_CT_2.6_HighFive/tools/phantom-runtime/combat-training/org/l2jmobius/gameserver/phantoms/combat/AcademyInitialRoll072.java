package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.OptionalDouble;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.BaseStat;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Calibration of a shared stock roll, measured once per admitted cast and recipient. */
final class AcademyInitialRoll072
{
	static final String VERSION = "STOCK_CONTINUOUS_ROLL/1";
	static final String INSTANT_VERSION = "STOCK_MAGIC_SUCCESS/1";
	static final String PROBABILITY = "initialStockContinuousProbability";
	static final double PLANNED_BALANCED_POWER = .90;
	static final int PANEL = AcademyBasicCalibration072.poweredRollPanel(PLANNED_BALANCED_POWER);

	record Draw(double probability, boolean succeeded) implements AcademyBasicCalibration072.Roll
	{
		boolean stochastic() { return probability > 0 && probability < 1; }
	}
	record KernelObservation(Draw draw, String status) { }

	static boolean supports(Skill skill)
	{
		if (stockSpoil(skill)) { return skill.getPower() != -1 && !skill.hasEffects(EffectScope.START); }
		return skill != null && skill.getTargetType() == TargetType.ONE && skill.hasNegativeEffect()
			// Screen the explicit XML inputs even on engines predating hasFixedContinuousGate.
			&& skill.getBasicProperty() != BaseStat.NONE && skill.getActivateRate() >= 0 && skill.getActivateRate() < 100
			&& !AcademyContinuousGate072.fixedRank(skill) && AcademyContinuousStatusProgram072.supports(skill);
	}

	static boolean stockSpoil(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isGMSkill() || skill.isToggle() || skill.isChanneling()
			|| skill.isTriggeredSkill() || skill.isSimultaneousCast() || skill.isSuicideAttack()
			|| !skill.hasEffects(EffectScope.GENERAL)) { return false; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		return effects.stream().filter(effect -> effect.isInstant() && effect.getClass().getName().equals("handlers.skill.effects.Spoil")).count() == 1
			&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.researchable()
				|| binding.scope() == EffectScope.GENERAL && binding.handler().equals("Spoil"))
			&& Arrays.stream(EffectScope.values()).filter(skill::hasEffects).flatMap(scope -> skill.getEffects(scope).stream())
				.allMatch(effect -> effect.getReferencedSkills().isEmpty());
	}

	static String family(Objective objective, Skill skill)
	{
		if (stockSpoil(skill)) { return INSTANT_VERSION + "/" + objective.domain(); }
		return VERSION + "/" + objective.domain() + "/" + (skill.isMagic() ? "MAGIC" : "PHYSICAL") + "/" + skill.getBasicProperty().name();
	}

	static OptionalDouble forecast(Player actor, Creature recipient, Skill skill)
	{
		return probability(actor, recipient, skill, true);
	}

	private static OptionalDouble probability(Player actor, Creature recipient, Skill skill, boolean beforeCast)
	{
		if (!supports(skill) || !AcademyActors.current(actor) || !AcademyActors.opponents(actor, recipient))
		{ return OptionalDouble.empty(); }
		if (stockSpoil(skill))
		{
			if (!recipient.isMonster() || recipient.isAlikeDead()) { return OptionalDouble.empty(); }
			final double rate = Math.clamp(Formulas.magicSuccessRate(actor, recipient, skill) / 100d, 0d, 1d);
			return !beforeCast || rate > 0 && rate < 1 ? OptionalDouble.of(rate) : OptionalDouble.empty();
		}
		if (!beforeCast)
		{
			return OptionalDouble.of(AcademyTactics.stockEffectChance(actor, recipient, skill, actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS)));
		}
		final double ordinary = AcademyTactics.stockEffectChance(actor, recipient, skill, false);
		final double blessed = AcademyTactics.stockEffectChance(actor, recipient, skill, true);
		// The actual charge can change between preparation and the gate. Admit only a common prediction.
		return ordinary > 0 && ordinary < 1 && ordinary == blessed ? OptionalDouble.of(ordinary) : OptionalDouble.empty();
	}

	/** Run the same stock comparison without dispatching the action or applying an effect. */
	static KernelObservation kernel(Player actor, Creature recipient, Skill skill)
	{
		final var chance = probability(actor, recipient, skill, false);
		if (chance.isEmpty() || !Double.isFinite(chance.getAsDouble())) { return new KernelObservation(null, "OUTSIDE_STOCK_ROLL_INPUT"); }
		final boolean landed = stockSpoil(skill) ? Formulas.calcMagicSuccess(actor, recipient, skill)
			: Formulas.calcEffectSuccess(actor, recipient, skill);
		if (!chance.equals(probability(actor, recipient, skill, false))) { return new KernelObservation(null, "STOCK_KERNEL_INPUT_DRIFT"); }
		final var draw = new Draw(chance.getAsDouble(), landed);
		if (draw.stochastic()) { return new KernelObservation(draw, "STOCK_KERNEL_DRAW"); }
		if (landed == (draw.probability() == 1d)) { return new KernelObservation(draw, "STOCK_KERNEL_DETERMINISTIC"); }
		return new KernelObservation(null, "STOCK_KERNEL_BOUNDARY_MISMATCH");
	}

	static Draw read(Objective objective, Result result, String contract)
	{
		final double probability = result.metrics().getOrDefault(PROBABILITY, -1d);
		if (!(probability > 0 && probability < 1)) { return null; }
		final var landed = attributedOutcome(objective, result, contract);
		return landed == null ? null : new Draw(probability, landed);
	}

	static Boolean attributedOutcome(Objective objective, Result result, String contract)
	{
		final boolean spoil = contract.equals(INSTANT_VERSION + "/" + objective.domain());
		if (!spoil && !contract.startsWith(VERSION + "/" + objective.domain() + "/")) { return null; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), target = metrics.getOrDefault("primitiveTargetId", -1d);
		final double epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d), instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (!result.outcome().equals("MEASURED") || result.opening() == null || result.opening().compared()
			|| result.opening().skillId() != objective.first() || !AcademyKnowledge.validComponentContext(result.opening().relation())
			|| owner <= 0 || owner != metrics.getOrDefault("primitiveSourceId", -1d) || target <= 0 || target == owner
			|| epoch <= 0 || instance <= 0) { return null; }
		double resisted = -1;
		final var bindings = new HashSet<Integer>();
		for (var atom : result.atoms())
		{
			final boolean relevant = spoil ? atom.scope().equals("GENERAL") && atom.handler().equals("Spoil") && atom.operation().equals("INSTANT_RESIST")
				: atom.operation().equals("RESIST");
			if (!atom.phase().equals("TRIAL") || !relevant || atom.skillId() != objective.first()
				|| atom.rank() != objective.firstRank()) { continue; }
			if (spoil && atom.targetId() != target) { continue; }
			if (atom.ownerId() != owner || atom.sourceId() != owner || atom.targetId() != target
				|| atom.ownerEpoch() != epoch || atom.instanceId() != instance || atom.before() != 0
				|| atom.after() != 0 && atom.after() != 1 || resisted >= 0 && resisted != atom.after()
				|| !bindings.add(atom.ordinal())) { return null; }
			resisted = atom.after();
		}
		return resisted < 0 ? null : resisted == 0;
	}

	private AcademyInitialRoll072() { }
}
