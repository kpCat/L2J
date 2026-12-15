package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Conditional estimates for attributed native outputs in a reserved operator panel. */
final class AcademyInitialObservedLaw072
{
	static final String SCHEMA = "ACADEMY_INITIAL_OBSERVED_LAW/2";
	static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);

	private record Binding(EffectScope scope, String handler) { }

	record Estimate(String output, double centre, double lower, double upper)
	{
		String boundKind() { return AcademyKnowledge.probabilityFeature(output) ? "WILSON_FIT_INTERVAL" : "OBSERVED_FIT_RANGE"; }

		boolean accepts(List<Double> samples)
		{
			return AcademyKnowledge.probabilityFeature(output)
				? AcademyAdaptivePlanner.probabilityHoldout(centre, null, samples)
				: AcademyAdaptivePlanner.calibrated(true, centre, samples);
		}
	}

	static boolean supports(String contract)
	{
		return !AcademyNumericImpactGate072.supports(contract) && binding(contract) != null;
	}

	private static Binding binding(String contract)
	{
		final var fields = contract.split("/", -1);
		if (fields.length < 5 || fields[fields.length - 1].equals("EXCLUDED")) { return null; }
		final String scope = fields[fields.length - 5], handler = fields[fields.length - 4];
		if (!handler.matches("[A-Za-z0-9]+")) { return null; }
		for (EffectScope value : EffectScope.values())
		{
			if (value.name().equals(scope)) { return new Binding(value, handler); }
		}
		return null;
	}

	static Map<String, Double> measure(String contract, Objective objective, Result result)
	{
		final var binding = binding(contract);
		if (binding == null || !result.outcome().equals("MEASURED") || result.opening() == null
			|| !objective.component() || result.opening().compared() || result.opening().skillId() != objective.first())
		{ return Map.of(); }
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (rank == null) { return Map.of(); }
		final var outputs = new TreeMap<String, Double>();
		for (var entry : AcademyAdaptivePlanner.componentValues(objective, result).entrySet())
		{
			final String output = entry.getKey().substring(entry.getKey().indexOf('!') + 1);
			final var fields = output.split(":", -1);
			if (fields.length == 6 && fields[1].equals(binding.scope().name()) && fields[2].equals(binding.handler()) && !stockOutput(rank, binding.scope(), fields)
				&& Double.isFinite(entry.getValue()) && outputs.putIfAbsent(output, entry.getValue()) != null)
			{
				// Two scopes cannot be silently averaged into one sample for this output.
				return Map.of();
			}
		}
		return Map.copyOf(outputs);
	}

	private static boolean stockOutput(Skill rank, EffectScope scope, String[] output)
	{
		final String operation = output[4];
		if (output[2].equals("Heal") && AcademyMechanisticModel.plainHeal(rank)) { return true; }
		if (operation.equals("DURATION_SECONDS")
			&& AcademyMechanisticModel.durationScope(rank) != AcademyMechanisticModel.DurationScope.UNSUPPORTED) { return true; }
		if (output[3].equals("TRIAL") && AcademyInitialRoll072.supports(rank)
			&& (operation.equals("RESIST") || operation.equals("INSTANT_RESIST"))) { return true; }
		final var callback = AcademyConditionalEffects072.callback(rank, scope, Integer.parseInt(output[0]));
		return callback.filter(bound -> bound.handler().equals(output[2]) && bound.field().name().equals(operation)).isPresent();
	}

	static List<Estimate> fit(Map<String, List<Double>> samples)
	{
		if (samples.isEmpty() || samples.values().stream().anyMatch(values -> values.size() != SAMPLE)) { return List.of(); }
		final var result = new ArrayList<Estimate>();
		for (var entry : new TreeMap<>(samples).entrySet())
		{
			final var ordered = entry.getValue().stream().sorted().toList();
			final String output = entry.getKey();
			if (ordered.stream().anyMatch(value -> !Double.isFinite(value))) { return List.of(); }
			if (AcademyKnowledge.probabilityFeature(output))
			{
				if (ordered.stream().anyMatch(value -> value != 0d && value != 1d)) { return List.of(); }
				final double estimate = ordered.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
				final var interval = AcademyKnowledge.probabilityInterval(estimate, SAMPLE);
				result.add(new Estimate(output, estimate, interval.lower(), interval.upper()));
			}
			else
			{
				final double median = ordered.get(SAMPLE / 2 - 1) / 2 + ordered.get(SAMPLE / 2) / 2;
				result.add(new Estimate(output, median, ordered.getFirst(), ordered.getLast()));
			}
		}
		return List.copyOf(result);
	}

	private AcademyInitialObservedLaw072() { }
}
