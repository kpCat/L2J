package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Use a fixed independent panel to check a numerical distribution at native impact. */
final class AcademyNumericImpactGate072
{
	static final String SCHEMA = "ACADEMY_NUMERIC_IMPACT_PANEL/1";
	static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);
	private static final String METRIC = AcademyImpactNumericForecast072.METRIC;

	record Draw(double probability, boolean succeeded) implements AcademyBasicCalibration072.Roll { }
	record Observation(String status, int observed, List<Draw> cuts)
	{
		boolean comparable() { return status.equals("MODEL_SAMPLE"); }
		boolean conflict() { return status.equals("OUTSIDE_STOCK_SUPPORT") || status.equals("INVALID_MODEL_FRAME"); }
	}

	static boolean supports(String contract) { return !handler(contract).isEmpty(); }

	static boolean forecastable(Skill rank, String contract)
	{
		return switch (handler(contract))
		{
			case "PhysicalDamage" -> AcademyPhysicalDamageLaw.supports(rank);
			case "MagicalDamage" -> AcademyMagicDamageLaw.supportsFirstImpact(rank);
			default -> false;
		};
	}

	private static String handler(String contract)
	{
		if (contract.startsWith(AcademyNumericCurriculum072.CONDITION))
		{ contract = contract.substring(AcademyNumericCurriculum072.CONDITION.length()); }
		if (contract.startsWith("GENERAL/PhysicalDamage/") && contract.endsWith("/PHYSICAL_DAMAGE/CAST"))
		{ return "PhysicalDamage"; }
		if (contract.startsWith("GENERAL/MagicalDamage/") && contract.endsWith("/MAGICAL_DAMAGE/CAST"))
		{ return "MagicalDamage"; }
		return "";
	}

	static Observation read(Objective objective, Result nativeResult, String contract)
	{
		final var m = nativeResult.metrics();
		if (!m.containsKey(METRIC + "model")) { return missing("NO_ADMITTED_NUMERIC_FRAME"); }
		final var opening = nativeResult.opening();
		final double owner = m.getOrDefault("primitiveOwnerId", -1d), epoch = m.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = m.getOrDefault("primitiveInstanceId", -1d), target = m.getOrDefault("primitiveTargetId", -1d);
		final String handler = handler(contract);
		final int model = switch (handler)
		{
			case "PhysicalDamage" -> AcademyImpactNumericForecast072.Model.PHYSICAL.ordinal();
			case "MagicalDamage" -> AcademyImpactNumericForecast072.Model.MAGICAL.ordinal();
			default -> -1;
		};
		if (model < 0 || !nativeResult.outcome().equals("MEASURED") || opening == null || opening.compared()
			|| opening.skillId() != objective.first() || !AcademyKnowledge.validComponentContext(opening.relation())
			|| owner <= 0 || epoch <= 0 || instance <= 0 || target <= 0 || owner == target
			|| m.getOrDefault("primitiveSourceId", -1d) != owner || m.get(METRIC + "model") != model
			|| nativeResult.atoms().stream().noneMatch(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
				&& atom.ownerId() == owner && atom.ownerEpoch() == epoch && atom.instanceId() == instance && atom.sourceId() == owner
				&& atom.targetId() == target && atom.ordinal() == 0 && atom.scope().equals("GENERAL") && atom.handler().equals(handler)
				&& atom.phase().equals("TRIAL") && atom.operation().equals("INSTANT_RESIST") && atom.before() == 0 && atom.after() == 0))
		{ return missing("INVALID_MODEL_FRAME"); }
		final int observed = integer(m, "submitted"), minimum = integer(m, "minimum"), maximum = integer(m, "maximum");
		final int supported = integer(m, "supported");
		if (observed < 0 || minimum < 0 || maximum < minimum || supported != 0 && supported != 1)
		{ return missing("INVALID_MODEL_FRAME"); }
		if (supported == 0 || observed < minimum || observed > maximum)
		{ return new Observation("OUTSIDE_STOCK_SUPPORT", observed, List.of()); }
		final var cuts = new ArrayList<Draw>(3);
		int previous = minimum;
		double previousProbability = 0;
		for (int i = 0; i < 3; i++)
		{
			final int threshold = integer(m, "limit" + i);
			final double probability = m.getOrDefault(METRIC + "probability" + i, -1d);
			if (threshold < previous || threshold > maximum || !Double.isFinite(probability) || probability <= 0
				|| probability < previousProbability || probability > 1 || threshold == maximum && probability < 1 - 1e-12)
			{ return missing("INVALID_MODEL_FRAME"); }
			cuts.add(new Draw(probability, observed <= threshold));
			previous = threshold;
			previousProbability = probability;
		}
		return new Observation("MODEL_SAMPLE", observed, List.copyOf(cuts));
	}

	static boolean calibrated(List<Observation> panel)
	{
		return calibrated(panel, SAMPLE);
	}

	static boolean calibrated(List<Observation> panel, int reserved)
	{
		if (reserved != SAMPLE && reserved != 4 * SAMPLE || panel.size() != reserved
			|| panel.stream().anyMatch(sample -> !sample.comparable())) { return false; }
		for (int i = 0; i < 3; i++)
		{
			final int cut = i;
			if (AcademyBasicCalibration072.independentRollGate(panel.stream().map(sample -> sample.cuts().get(cut)).toList())
				!= AcademyBasicCalibration072.Gate.MATCHED_RESERVED_SAMPLE) { return false; }
		}
		return true;
	}

	private static int integer(Map<String, Double> metrics, String field)
	{
		final double value = metrics.getOrDefault(METRIC + field, -1d);
		return value >= 0 && value <= Integer.MAX_VALUE && value == Math.rint(value) ? (int) value : -1;
	}

	private static Observation missing(String status) { return new Observation(status, -1, List.of()); }

	private AcademyNumericImpactGate072() { }
}
