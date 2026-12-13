package org.l2jmobius.gameserver.phantoms.combat;

import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** One native gate may supply several effect bindings on the same recipient. */
final class AcademyContinuousGate072
{
	static final String VERSION = "ACADEMY_FIXED_CONTINUOUS_GATE/1";
	static final String MARKER = "primitiveFixedContinuousGate";

	static boolean fixedRank(Skill skill)
	{
		if (skill == null || !AcademyMechanisticModel.ordinaryContinuous(skill) || skill.hasEffects(EffectScope.SELF)
			|| skill.hasEffects(EffectScope.CHANNELING)) { return false; }
		try { return Formulas.hasFixedContinuousGate(skill); }
		catch (NoSuchMethodError historicalEngine) { return false; }
	}

	static boolean state(Objective objective, String suffix, double resistance)
	{
		return AcademyActiveStat072.ownerCast(objective) && resistance == 0
			&& suffix.matches("(?:-1:INTRINSIC:AbnormalState|[0-9]+:(?:GENERAL|PVP|PVE):[A-Za-z][A-Za-z0-9_]{0,79}):TRIAL:RESIST:(?:OWNER|TARGET)")
			&& fixedRank(AcademyMechanisticModel.rank(objective.first(), objective.firstRank()));
	}

	static String proof(Objective objective, Result result, String component, double resistance)
	{
		if (!result.outcome().equals("MEASURED") || result.opening() == null || result.opening().skillId() != objective.first()
			|| !AcademyKnowledge.validComponent(component) || result.metrics().getOrDefault(MARKER, -1d) != resistance)
		{ return ""; }
		final int separator = component.indexOf('!');
		final String suffix = component.substring(separator + 1);
		if (!state(objective, suffix, resistance) || !component.substring(0, separator).equals(result.opening().relation())) { return ""; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), source = metrics.getOrDefault("primitiveSourceId", -1d);
		final double target = metrics.getOrDefault("primitiveTargetId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || source != owner || target <= 0 || epoch <= 0 || instance <= 0
			|| !suffix.endsWith(target == owner ? ":OWNER" : ":TARGET")) { return ""; }
		final String binding = suffix.substring(0, suffix.lastIndexOf(':'));
		final long observations = result.atoms().stream().filter(atom -> atom.ownerId() == owner && atom.sourceId() == source
			&& atom.targetId() == target && atom.ownerEpoch() == epoch && atom.instanceId() == instance
			&& atom.skillId() == objective.first() && atom.rank() == objective.firstRank() && atom.before() == 0 && atom.after() == resistance
			&& binding.equals(atom.ordinal() + ":" + atom.scope() + ":" + atom.handler() + ":" + atom.phase() + ":" + atom.operation())).count();
		if (observations != 1) { return ""; }
		return PhantomCombatScenarioGenerator.digest(VERSION + "\n" + objective.fixturePin() + "\n" + result.opening().initial()
			+ "\n" + component + "\n" + source + "\n" + target + "\n" + epoch + "\n" + instance + "\n" + resistance);
	}

	private AcademyContinuousGate072() { }
}
