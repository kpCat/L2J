package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.data.xml.HitConditionBonusData;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData.Side;
import org.l2jmobius.gameserver.model.actor.AcademyImpact.Outcome;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** Diagnostic fields on a native FIT result. The learner never consumes these as products. */
final class AcademyBasicAudit072
{
	private static final String PREFIX = "basicAudit";

	record Part(int order, int accuracy, int evasion, int height, boolean night, Side side, double bonus,
		int hitThreshold, int hitRoll, int criticalSuccesses, int criticalRoll, int raw, int shield, boolean shot,
		int outcome, double hpBefore, double cpBefore, double hpAfter, double cpAfter, double hpWritten,
		double cpWritten, double submitted)
	{
		boolean admitted() { return raw >= 0; }
		boolean hit() { return hitRoll <= hitThreshold; }
		boolean critical() { return criticalRoll >= 0 && criticalRoll < criticalSuccesses; }
	}

	record Trace(double hp, double cp, List<Part> parts) { }

	enum Difference
	{
		ROUTE, STOCK_CONDITION, DICE, CHARGE, DAMAGE_SUPPORT, COMPLETION_ORDER, INCOMPLETE_CALLBACK,
		POOL_DRIFT, SUBMISSION, POOL_WRITE
	}

	/** Conditional comparison only. An empty set does not qualify a product or a future launch. */
	static Set<Difference> compare(Trace trace, AcademyBasicAttackModel.Forecast forecast, boolean shot, boolean cpEligible)
	{
		return compare(trace, forecast, shot, cpEligible, false, 1);
	}

	/** Equipment reactions may change subsequent impacts. Only the primary write is an opening proof. */
	static Set<Difference> compareFirst(Trace trace, AcademyBasicAttackModel.Forecast forecast, boolean shot, boolean cpEligible)
	{
		return compare(trace, forecast, shot, cpEligible, true, 1);
	}

	static Set<Difference> compare(Trace trace, AcademyBasicAttackModel.Forecast forecast, boolean shot, boolean cpEligible,
		boolean firstOnly, double hpDivisor)
	{
		final var differences = EnumSet.noneOf(Difference.class);
		if (forecast.route() == AcademyBasicAttackModel.Route.NATIVE_ONLY
			|| trace.parts().isEmpty() || !firstOnly && trace.parts().size() != (forecast.route() == AcademyBasicAttackModel.Route.DUAL ? 2 : 1))
		{ differences.add(Difference.ROUTE); }
		final var parts = firstOnly && !trace.parts().isEmpty() ? List.of(trace.parts().getFirst()) : trace.parts();
		for (int i = 0; i < parts.size(); i++)
		{
			final var part = parts.get(i);
			if (part.order() != i + 1) { differences.add(Difference.COMPLETION_ORDER); }
			if (!stockConditionMatches(part)) { differences.add(Difference.STOCK_CONDITION); }
			if (!same((part.hitThreshold() + 1) / 1000d, forecast.hitChance())
				|| part.hit() && !same(part.criticalSuccesses() / 1000d, forecast.criticalChance()))
			{ differences.add(Difference.DICE); }
			if (!part.admitted() || part.outcome() == 0 || part.hpBefore() <= 0)
			{ differences.add(Difference.INCOMPLETE_CALLBACK); continue; }
			if (part.shot() != shot) { differences.add(Difference.CHARGE); }
			if (part.hit() && forecast.hitBranches().stream().noneMatch(branch -> branch.critical() == part.critical()
				&& branch.shield() == part.shield() && branch.law() != null && branch.law().mass().containsKey(part.raw())))
			{ differences.add(Difference.DAMAGE_SUPPORT); }
			final int amount = part.hit() ? part.raw() : 0;
			if (part.raw() != amount || !same(amount, part.submitted())) { differences.add(Difference.SUBMISSION); }
			// Creature.reduceCurrentHpNative applies the champion profile after the
			// submitted attack. It must never alter the roll or its support.
			final var predicted = AcademyMechanisticModel.damagePools(part.hpBefore(), part.cpBefore(), amount / hpDivisor, cpEligible).orElseThrow();
			final double hpWritten = part.hpBefore() - predicted.remainingHp(), cpWritten = part.cpBefore() - predicted.remainingCp();
			final Outcome outcome = !part.hit() ? Outcome.MISS : hpWritten + cpWritten > 0 ? Outcome.EFFECT : Outcome.CONTACT;
			final var difference = poolDifference(predicted, part.hpBefore(), part.cpBefore(), part.hpAfter(), part.cpAfter(),
				part.hpWritten(), part.cpWritten(), part.outcome() == outcome.ordinal() + 1);
			if (difference != null) { differences.add(difference); }
		}
		double hp = trace.hp(), cp = trace.cp();
		for (var part : parts.stream().sorted(Comparator.comparingInt(Part::order)).toList())
		{
			if (!same(hp, part.hpBefore()) || !same(cp, part.cpBefore())) { differences.add(Difference.POOL_DRIFT); }
			hp = part.hpAfter();
			cp = part.cpAfter();
		}
		return Set.copyOf(differences);
	}

	// The reduction frame attributes only this swing. The outer HP snapshot
	// also sees nested native effects. Reject that frame without learning its total.
	static Difference poolDifference(AcademyMechanisticModel.DamagePools predicted, double hp, double cp, double afterHp, double afterCp,
		double writtenHp, double writtenCp, boolean outcomeMatches)
	{
		if (!outcomeMatches || !same(hp - predicted.remainingHp(), writtenHp)
			|| !same(cp - predicted.remainingCp(), writtenCp) || !same(predicted.remainingCp(), afterCp))
		{ return Difference.POOL_WRITE; }
		if (same(predicted.remainingHp(), afterHp)) { return null; }
		return writtenHp > 0 && afterHp >= 0 && afterHp < predicted.remainingHp() ? Difference.POOL_DRIFT : Difference.POOL_WRITE;
	}

	private static boolean same(double expected, double actual)
	{
		return Math.abs(expected - actual) <= Math.max(1e-9, 8 * Math.ulp(Math.max(Math.abs(expected), Math.abs(actual))));
	}

	static boolean eligible(Job job, Objective objective)
	{
		return job.phase() == Phase.FIT && !job.baseline() && !job.recipe().holdout() && objective != null
			&& AcademyBasicAttackModel.directDriver(objective) && objective.blindFixturePin().isEmpty();
	}

	static void validate(Job job, AcademyCampaign.Result result) throws IOException
	{
		final var metrics = result.metrics();
		if (metrics.keySet().stream().noneMatch(key -> key.startsWith(PREFIX))) { return; }
		require(result.outcome().equals("MEASURED") && result.opening() != null && result.opening().skillId() == 0
			&& eligible(job, AcademyObjectivePlan.decode(job.objectiveId())), "ordinary non-holdout FIT only");
		read(metrics);
	}

	/** Validates the versioned numerical frame without consulting or altering the ledger. */
	static Trace read(Map<String, Double> metrics) throws IOException
	{
		final var fields = new TreeMap<String, Double>();
		metrics.forEach((key, value) -> { if (key.startsWith(PREFIX)) { fields.put(key, value); } });
		require(integer(fields, PREFIX + "Version", 1, 1) == 1, "version");
		final int count = integer(fields, PREFIX + "Parts", 1, 2);
		final double hp = number(fields, PREFIX + "LaunchHp"), cp = number(fields, PREFIX + "LaunchCp");
		final var parts = new ArrayList<Part>(count);
		int orderMask = 0;
		for (int index = 1; index <= count; index++)
		{
			final String key = PREFIX + "P" + index;
			final int order = integer(fields, key + "FinishOrder", 1, count);
			require((orderMask & 1 << order) == 0, "unique completion order");
			orderMask |= 1 << order;
			final int accuracy = integer(fields, key + "Accuracy", 0, Integer.MAX_VALUE);
			final int evasion = integer(fields, key + "Evasion", 0, Integer.MAX_VALUE);
			final double height = number(fields, key + "Height");
			final boolean below = flag(fields, key + "Below");
			require(height == Math.rint(height) && height <= Integer.MAX_VALUE + (below ? 1L : 0L)
				&& (height != 0 || !below), "signed height");
			final int signedHeight = (int) (below ? -height : height);
			final boolean night = flag(fields, key + "Night");
			final Side side = Side.values()[integer(fields, key + "Side", 0, Side.values().length - 1)];
			final double bonus = number(fields, key + "Bonus");
			final int threshold = integer(fields, key + "HitThreshold", 0, 999);
			final int roll = integer(fields, key + "HitRoll", 0, 999);
			require(threshold == Formulas.physicalHitChance(accuracy - evasion, bonus), "native threshold inputs");
			final int successes = roll <= threshold ? integer(fields, key + "CritSuccesses", 0, 1000) : -1;
			final int critical = roll <= threshold ? integer(fields, key + "CritRoll", 0, 999) : -1;
			final double hpBefore = number(fields, key + "HpBefore"), cpBefore = number(fields, key + "CpBefore");
			final double hpAfter = number(fields, key + "HpAfter"), cpAfter = number(fields, key + "CpAfter");
			final int raw = fields.containsKey(key + "Raw") ? integer(fields, key + "Raw", 0, Integer.MAX_VALUE) : -1;
			final int shield = raw >= 0 ? integer(fields, key + "Shield", 0, 2) : -1;
			final boolean shot = raw >= 0 && flag(fields, key + "Shot");
			final int outcome = fields.containsKey(key + "Outcome") ? integer(fields, key + "Outcome", 1, 3) : 0;
			require(outcome == 0 || raw >= 0 && (outcome == 2) == (roll > threshold), "settlement has native admission");
			final double hpWritten = outcome > 0 ? number(fields, key + "HpWritten") : 0;
			final double cpWritten = outcome > 0 ? number(fields, key + "CpWritten") : 0;
			final double submitted = outcome > 0 ? number(fields, key + "Submitted") : 0;
			parts.add(new Part(order, accuracy, evasion, signedHeight, night, side, bonus, threshold, roll, successes, critical,
				raw, shield, shot, outcome, hpBefore, cpBefore, hpAfter, cpAfter, hpWritten, cpWritten, submitted));
		}
		require(fields.isEmpty(), "unknown or inapplicable diagnostic fields");
		return new Trace(hp, cp, List.copyOf(parts));
	}

	static boolean stockConditionMatches(Part part)
	{
		return part.bonus() == HitConditionBonusData.getInstance().getConditionBonus(part.height(), part.night(), part.side());
	}

	private static boolean flag(Map<String, Double> fields, String key) throws IOException
	{
		return integer(fields, key, 0, 1) != 0;
	}

	private static int integer(Map<String, Double> fields, String key, int minimum, int maximum) throws IOException
	{
		final double value = number(fields, key);
		require(value == Math.rint(value) && value >= minimum && value <= maximum, key);
		return (int) value;
	}

	private static double number(Map<String, Double> fields, String key) throws IOException
	{
		final var value = fields.remove(key);
		require(value != null && Double.isFinite(value) && value >= 0, key);
		return value;
	}

	private static void require(boolean condition, String scope) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_BASIC_NATIVE_AUDIT " + scope); }
	}

	private AcademyBasicAudit072() { }
}
