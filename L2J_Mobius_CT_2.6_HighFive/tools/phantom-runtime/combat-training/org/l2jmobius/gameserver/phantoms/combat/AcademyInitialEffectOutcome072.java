package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Independent single-arm outcome evidence from the actual opening and the stock swing law. */
final class AcademyInitialEffectOutcome072
{
	static final String SCHEMA = "ACADEMY_INITIAL_EFFECT_OUTCOME/1";
	static final String BASIC_CONTRACT = "o/OFFENSE/BASIC_OR_SCENE/NATIVE_EFFECT/NO_BINDING";
	private static final String PREFIX = "stockSwing072_";
	private static final List<Double> QUANTILES = List.of(.25, .50, .75);

	static boolean supports(Objective objective)
	{
		return objective.product() == AcademyKnowledge.Product.EFFECT && objective.effect().equals("BASIC") && objective.domain() == 'o'
			&& objective.first() == 0 && objective.second() == 0 && objective.blindFixturePin().isEmpty();
	}

	static Result observe(Recipe recipe, Objective objective) throws Exception
	{
		AcademyDiscoveryPlan072.require(supports(objective) && objective.matchesFixture(recipe)
			&& AcademyInitialComposition072.ordinaryScene(recipe.setup()) && !recipe.setup().npcs().isEmpty(),
			"same isolated stock basic outcome");
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(),
			false, null, false, null); var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final boolean shot = actor.isChargedShot(ShotType.SOULSHOTS);
			final boolean weaponMatches = objective.weaponFamily() == WeaponType.NONE ? actor.getActiveWeaponInstance() == null
				: actor.getAttackType() == objective.weaponFamily();
			if (!weaponMatches || !actor.isInsideRadius2D(target, actor.getPhysicalAttackRange()))
			{
				return new Result("UNSUPPORTED_STOCK_SWING_CONTACT", List.of(), 0, 0, 0);
			}
			final var day = AcademyBasicAttackModel.launch(actor, target, shot, false, true);
			final var night = AcademyBasicAttackModel.launch(actor, target, shot, true, true);
			if (day.isEmpty() || night.isEmpty())
			{
				return new Result("UNSUPPORTED_STOCK_SWING_FORECAST", List.of(), 0, 0, 0);
			}
			final var initial = new Location(actor);
			final var targetPosition = new Location(target);
			final double targetHp = target.getCurrentHp(), targetCp = target.getCurrentCp();
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			final var metrics = new TreeMap<String, Double>();
			for (String key : List.of("primitiveOwnerId", "primitiveOwnerEpoch", "primitiveSourceId", "primitiveTargetId", "primitiveInstanceId"))
			{
				if (result.metrics().containsKey(key)) { metrics.put(key, result.metrics().get(key)); }
			}
			if (result.outcome().equals("MEASURED") && result.metrics().containsKey("basicAuditVersion")
				&& initial.getX() == actor.getX() && initial.getY() == actor.getY() && initial.getZ() == actor.getZ()
				&& targetPosition.getX() == target.getX() && targetPosition.getY() == target.getY() && targetPosition.getZ() == target.getZ())
			{
				final var trace = AcademyBasicAudit072.read(result.metrics());
				final boolean actualNight = trace.parts().getFirst().night();
				final var choice = actualNight ? night : day;
				if (trace.hp() == targetHp && trace.cp() == targetCp && trace.parts().stream().allMatch(part -> part.night() == actualNight))
				{
					project(metrics, trace, choice.get(), shot);
				}
			}
			return new Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(), result.elapsedMillis(),
				metrics, result.opening(), result.atoms(), result.recipients());
		}
		catch (AcademyActors.Unsupported refusal)
		{
			if (refusal.getSuppressed().length != 0) { throw refusal; }
			return new Result("UNSUPPORTED_" + refusal.getMessage().split(":", 2)[0], List.of(), 0, 0, 0);
		}
	}

	private static void project(Map<String, Double> metrics, AcademyBasicAudit072.Trace trace, AcademyBasicAttackModel.Forecast model,
		boolean shot)
	{
		final var differences = AcademyBasicAudit072.compare(trace, model, shot, false);
		if (!differences.isEmpty())
		{
			if (java.util.Set.of(AcademyBasicAudit072.Difference.DAMAGE_SUPPORT, AcademyBasicAudit072.Difference.SUBMISSION,
				AcademyBasicAudit072.Difference.POOL_WRITE).containsAll(differences))
			{
				metrics.put(PREFIX + "different", 1d);
			}
			return;
		}
		final var distribution = exactRawPart(model);
		if (distribution.isEmpty()) { return; }
		final boolean dual = model.route() == AcademyBasicAttackModel.Route.DUAL;
		if (dual && distribution.lastKey() > Integer.MAX_VALUE / 2) { return; }
		final var mass = new Mass(distribution);
		if (Math.abs(mass.total() - 1) > 1e-8
			|| trace.parts().stream().anyMatch(part -> !distribution.containsKey(part.raw())))
		{
			metrics.put(PREFIX + "different", 1d);
			return;
		}
		metrics.put(PREFIX + "observed", trace.parts().stream().mapToDouble(AcademyBasicAudit072.Part::raw).sum());
		int lower = distribution.firstKey() * (dual ? 2 : 1);
		final int upper = distribution.lastKey() * (dual ? 2 : 1);
		for (int i = 0; i < QUANTILES.size(); i++)
		{
			int hi = upper;
			while (lower < hi)
			{
				final int middle = lower + (hi - lower) / 2;
				if (mass.cdf(middle, dual) >= QUANTILES.get(i)) { hi = middle; }
				else { lower = middle + 1; }
			}
			metrics.put(PREFIX + "limit" + i, (double) lower);
			metrics.put(PREFIX + "cdf" + i, mass.cdf(lower, dual));
		}
	}

	private static NavigableMap<Integer, Double> exactRawPart(AcademyBasicAttackModel.Forecast model)
	{
		final var part = new TreeMap<Integer, Double>();
		final double hit = model.hitChance();
		if (hit < 1) { part.put(0, 1 - hit); }
		for (var branch : model.hitBranches())
		{
			final var law = branch.law();
			if (law == null || law.rolls() < 1) { return java.util.Collections.emptyNavigableMap(); }
			final double weight = hit * branch.probability() / law.rolls();
			law.mass().forEach((amount, count) -> part.merge(amount, weight * count, Double::sum));
		}
		return part;
	}

	/** Two native parts draw independently from the same launch law. Sum their CDF without building a quadratic table. */
	static final class Mass
	{
		private final int[] amounts;
		private final double[] probabilities;
		private final double[] cumulative;

		Mass(NavigableMap<Integer, Double> distribution)
		{
			amounts = distribution.navigableKeySet().stream().mapToInt(Integer::intValue).toArray();
			probabilities = distribution.values().stream().mapToDouble(Double::doubleValue).toArray();
			cumulative = Arrays.copyOf(probabilities, probabilities.length);
			for (int i = 1; i < cumulative.length; i++) { cumulative[i] += cumulative[i - 1]; }
		}

		double total() { return cumulative[cumulative.length - 1]; }

		double cdf(int limit, boolean dual)
		{
			if (!dual)
			{
				final int found = Arrays.binarySearch(amounts, limit);
				final int last = found >= 0 ? found : -found - 2;
				return last < 0 ? 0 : cumulative[last] / total();
			}
			double result = 0;
			int last = amounts.length - 1;
			for (int first = 0; first < amounts.length; first++)
			{
				while (last >= 0 && (long) amounts[first] + amounts[last] > limit) { last--; }
				if (last < 0) { break; }
				result += probabilities[first] * cumulative[last];
			}
			return Math.min(1, result / (total() * total()));
		}
	}

	static AcademyNumericImpactGate072.Observation read(Objective objective, Result result)
	{
		final var metrics = result.metrics();
		if (metrics.containsKey(PREFIX + "different")) { return status("OUTSIDE_STOCK_SUPPORT"); }
		if (!metrics.containsKey(PREFIX + "observed")) { return status("NO_ADMITTED_NUMERIC_FRAME"); }
		final var opening = result.opening();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = metrics.getOrDefault("primitiveInstanceId", -1d), target = metrics.getOrDefault("primitiveTargetId", -1d);
		if (!supports(objective) || !result.outcome().equals("MEASURED") || opening == null || opening.compared() || opening.skillId() != 0
			|| !AcademyKnowledge.validComponentContext(opening.relation()) || owner <= 0 || epoch <= 0 || target <= 0 || instance <= 0
			|| metrics.getOrDefault("primitiveSourceId", -1d) != owner || result.atoms().stream().noneMatch(atom ->
				atom.ownerId() == owner && atom.ownerEpoch() == epoch && atom.sourceId() == owner && atom.targetId() == target
					&& atom.instanceId() == instance && atom.skillId() == 0 && atom.handler().equals("BasicAttack") && atom.phase().equals("HIT")))
		{
			return status("INVALID_MODEL_FRAME");
		}
		final int observed = integer(metrics, "observed");
		final var draws = new ArrayList<AcademyNumericImpactGate072.Draw>(QUANTILES.size());
		int previous = 0;
		double previousProbability = 0;
		for (int i = 0; i < QUANTILES.size(); i++)
		{
			final int limit = integer(metrics, "limit" + i);
			final double probability = metrics.getOrDefault(PREFIX + "cdf" + i, -1d);
			if (observed < 0 || limit < previous || !Double.isFinite(probability) || probability < QUANTILES.get(i)
				|| probability < previousProbability || probability > 1)
			{
				return status("INVALID_MODEL_FRAME");
			}
			draws.add(new AcademyNumericImpactGate072.Draw(probability, observed <= limit));
			previous = limit;
			previousProbability = probability;
		}
		return new AcademyNumericImpactGate072.Observation("MODEL_SAMPLE", observed, List.copyOf(draws));
	}

	private static int integer(Map<String, Double> metrics, String field)
	{
		final double value = metrics.getOrDefault(PREFIX + field, -1d);
		return value >= 0 && value <= Integer.MAX_VALUE && value == Math.rint(value) ? (int) value : -1;
	}

	private static AcademyNumericImpactGate072.Observation status(String reason)
	{
		return new AcademyNumericImpactGate072.Observation(reason, -1, List.of());
	}

	private AcademyInitialEffectOutcome072() { }
}
