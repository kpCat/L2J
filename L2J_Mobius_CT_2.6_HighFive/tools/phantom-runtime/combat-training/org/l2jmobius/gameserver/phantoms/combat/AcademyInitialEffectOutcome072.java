package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Summon;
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
	static final String DIRECT_CONTRACT = "ACADEMY_INITIAL_STOCK_BASIC/1";
	static final String LAUNCH_COMPOSITION = "ACADEMY_STOCK_BASIC_LAUNCH_COMPOSITION/1";
	static final String SOURCE_ORDER = "ACADEMY_STOCK_ATTACK_SOURCE_ORDER/1";
	private static final String PREFIX = "stockSwing072_";
	private static final String RESIDUAL = "ACADEMY_NATIVE_BASIC_RESIDUAL/1/";
	private static final List<Double> QUANTILES = List.of(.25, .50, .75);

	enum AttackSource
	{
		PLAYER, LINKED;

		String contract() { return SOURCE_ORDER + "/" + name() + "/ACADEMY_BASIC_PRIMARY_LAUNCH"; }

		AcademyBasicAttackModel.Route launchShape(Creature source, WeaponType family)
		{
			return (this == PLAYER ? source instanceof Player : source instanceof Summon)
				? AcademyBasicAttackModel.launchShape(family, source.isPlayer())
				: AcademyBasicAttackModel.Route.NATIVE_ONLY;
		}
	}

	/** Stock launch forecasts and native residuals cover different outputs of the same opening. */
	enum Residual implements AcademyInitialEventLaw072.NativeOutcome
	{
		PLAYER_OPENING, LINKED_OPENING, POLE_SECONDARY;

		final String shape = PhantomCombatScenarioGenerator.digest(RESIDUAL + name());
		final String contract = RESIDUAL + shape + "/" + name();

		static Residual fromContract(String contract)
		{
			if (!contract.startsWith(RESIDUAL)) { return null; }
			for (var residual : values()) { if (residual.contract.equals(contract)) { return residual; } }
			return null;
		}

		static Residual select(AttackSource source, boolean secondary)
		{
			if (secondary) { return POLE_SECONDARY; }
			return source == null ? null : source == AttackSource.PLAYER ? PLAYER_OPENING : LINKED_OPENING;
		}

		@Override
		public String shape() { return shape; }

		@Override
		public boolean matches(Objective objective, Recipe recipe)
		{
			final var setup = recipe.setup();
			if (!openingAttack(objective) || recipe.holdout() || setup == null || !objective.matchesFixture(recipe)) { return false; }
			final var route = route(objective, recipe);
			if (this == POLE_SECONDARY) { return route == AcademyBasicAttackModel.Route.POLE_PRIMARY && secondaryTargetsStillNative(setup); }
			if (route != AcademyBasicAttackModel.Route.NATIVE_ONLY) { return false; }
			final var executor = AcademyInitialCurriculum072.receiptExecutor(setup, AcademyInitialComposition072.ordinaryScene(setup));
			return select(attackSource(objective, recipe, executor), false) == this;
		}

		@Override
		public Map<String, Double> measure(Objective objective, Recipe recipe, Result result)
		{
			final var opening = result.opening();
			if (!matches(objective, recipe) || !result.outcome().equals("MEASURED") || opening == null
				|| opening.skillId() != 0 || opening.compared()) { return Map.of(); }
			final var measured = new TreeMap<String, Double>();
			for (var entry : AcademyAdaptivePlanner.componentValues(objective, result).entrySet())
			{
				final String suffix = entry.getKey().substring(entry.getKey().indexOf('!') + 1);
				if (!suffix.startsWith("-1:INTRINSIC:BasicAttack:") || !Double.isFinite(entry.getValue())) { continue; }
				final var fields = suffix.split(":", -1);
				final String role = AcademyInitialObservedLaw072.effectRecipient(fields[5], result.metrics());
				final boolean secondary = role.equals("SECONDARY_ENEMY");
				if (!secondary && (this == POLE_SECONDARY || !role.equals("SELECTED_TARGET"))) { continue; }
				final String output = shape + ":INTRINSIC:BasicAttack:" + fields[3] + ":" + fields[4] + ":" + role;
				if (measured.putIfAbsent(output, entry.getValue()) != null) { return Map.of(); }
			}
			return Map.copyOf(measured);
		}
	}

	static boolean openingAttack(Objective objective)
	{
		return objective.component() && objective.first() == 0 && objective.second() == 0 && objective.itemId() == 0
			&& objective.selector().isEmpty() && objective.blindFixturePin().isEmpty();
	}

	/** These executors enter the same primitive after their own native setup has settled. */
	static AttackSource attackSource(Objective objective, Recipe recipe, String executor)
	{
		if (!openingAttack(objective) || recipe.holdout() || recipe.setup() == null) { return null; }
		return switch (executor)
		{
			case "ACTOR" -> objective.linkedSource().isEmpty() ? AttackSource.PLAYER : AttackSource.LINKED;
			case "SUPPORT_GRANT" -> recipe.setup().supportGrant().servitor() == null ? AttackSource.PLAYER : AttackSource.LINKED;
			case "PET_MEAL", "PET_CALL/ordinary" -> AttackSource.LINKED;
			default -> null;
		};
	}

	static boolean supports(Objective objective)
	{
		return objective.product() == AcademyKnowledge.Product.EFFECT && objective.effect().equals("BASIC") && objective.domain() == 'o'
			&& objective.first() == 0 && objective.second() == 0 && objective.blindFixturePin().isEmpty();
	}

	static boolean supports(Objective objective, Recipe recipe)
	{
		return supports(objective) && objective.matchesFixture(recipe) && recipe.setup() != null
			&& AcademyInitialComposition072.ordinaryScene(recipe.setup()) && !recipe.setup().npcs().isEmpty();
	}

	static AcademyBasicAttackModel.Route route(Objective objective, Recipe recipe)
	{
		if (!directObjective(objective) || recipe.holdout() || !playerOpening(recipe.setup()))
		{ return AcademyBasicAttackModel.Route.NATIVE_ONLY; }
		final var work = AcademyBasicAttackModel.openingEquipment(objective, recipe);
		if (work.equipment().equals("EXACT_UNARMED")) { return work.route(); }
		return work.family() == objective.weaponFamily() ? AcademyBasicAttackModel.launchShape(work.family(), true)
			: AcademyBasicAttackModel.Route.NATIVE_ONLY;
	}

	static boolean playerOpening(AcademyScenarioSpec setup)
	{
		if (setup == null) { return false; }
		if (AcademyInitialComposition072.ordinaryScene(setup)) { return true; }
		final var support = setup.supportGrant();
		return support != null && support.servitor() == null
			&& setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses(),
				null, null, null, null, support))
			&& AcademyInitialComposition072.ordinaryScene(
				new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses()));
	}

	static boolean secondaryTargetsStillNative(AcademyScenarioSpec setup)
	{
		// The primary model never prices additional targets. Only a sealed ordinary
		// 1x1 with no linked actors or extra provider body has a complete two-actor roster.
		return setup.left().size() != 1 || setup.right().size() + setup.npcs().size() != 1
			|| !setup.linkedActors().isEmpty() || setup.supportGrant() != null;
	}

	static boolean directObjective(Objective objective)
	{
		return AcademyBasicAttackModel.directDriver(objective) && objective.selector().isEmpty() && objective.blindFixturePin().isEmpty();
	}

	/** Parent swing after admission. The launch-law panel still checks the actual parts and effects. */
	static String launchComposition(AcademyBasicAttackModel.Route route)
	{
		return LAUNCH_COMPOSITION + "/" + switch (route)
		{
			case SINGLE, RANGED -> AcademyBasicAttackModel.SCHEMA + "/" + route;
			case DUAL -> AcademyBasicAttackModel.FIXED_SWING_SCHEMA + "/" + route;
			case POLE_PRIMARY -> AcademyBasicAttackModel.PRIMARY_SCHEMA + "/" + route;
			default -> throw new IllegalArgumentException("Unmodeled ordinary launch: " + route);
		};
	}

	/** The same launch law is evaluated on the actual native actors just before the stock attack. */
	record Swing(Location from, Location to, double hp, double cp, AcademyBasicAttackModel.Forecast day,
		AcademyBasicAttackModel.Forecast night, boolean shot, double divisor)
	{
		void record(Map<String, Double> metrics, Map<String, Double> audit, Player actor, Creature target)
		{
			if (!audit.containsKey("basicAuditVersion") || !samePosition(from, actor) || !samePosition(to, target)) { return; }
			final AcademyBasicAudit072.Trace trace;
			try { trace = AcademyBasicAudit072.read(audit); }
			catch (java.io.IOException invalid)
			{
				metrics.put(PREFIX + "invalid", 1d);
				return;
			}
			final boolean actualNight = trace.parts().getFirst().night();
			if (trace.hp() == hp && trace.cp() == cp && poolDivisor(target) == divisor && trace.parts().stream().allMatch(part -> part.night() == actualNight))
			{ project(metrics, trace, actualNight ? night : day, shot, target.isPlayer(), divisor); }
		}
	}

	interface AuditScope extends AutoCloseable
	{
		@Override
		void close();
	}

	static AuditScope requestAudit()
	{
		final var scope = AcademyImpact.requestBasicAudit();
		return () ->
		{
			try { scope.close(); }
			catch (Exception failure) { throw new IllegalStateException("ACADEMY_BASIC_AUDIT_SCOPE_CLOSE", failure); }
		};
	}

	private static double poolDivisor(Creature target)
	{
		final double hp = target.isChampion() ? ChampionMonstersConfig.profile(target).hp() : 1;
		return hp == 0 ? 1 : hp;
	}

	static Swing prepare(Player actor, Creature target)
	{
		final boolean shot = actor.isChargedShot(ShotType.SOULSHOTS);
		final boolean primary = actor.getAttackType() == WeaponType.POLE || actor.getAttackType() == WeaponType.ETC;
		final var day = primary ? AcademyBasicAttackModel.primaryLaunch(actor, target, shot, false)
			: AcademyBasicAttackModel.launch(actor, target, shot, false, true);
		final var night = primary ? AcademyBasicAttackModel.primaryLaunch(actor, target, shot, true)
			: AcademyBasicAttackModel.launch(actor, target, shot, true, true);
		final double divisor = poolDivisor(target);
		return day.isEmpty() || night.isEmpty() || !Double.isFinite(divisor) || divisor <= 0 ? null : new Swing(new Location(actor), new Location(target),
			target.getCurrentHp(), target.getCurrentCp(), day.get(), night.get(), shot, divisor);
	}

	private static boolean samePosition(Location start, Creature actor)
	{
		return start.getX() == actor.getX() && start.getY() == actor.getY() && start.getZ() == actor.getZ();
	}

	static Result observe(Recipe recipe, Objective objective) throws Exception
	{
		AcademyDiscoveryPlan072.require(supports(objective, recipe), "same isolated stock basic outcome");
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(),
			false, null, false, null); var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final boolean weaponMatches = objective.weaponFamily() == WeaponType.NONE ? actor.getActiveWeaponInstance() == null
				: actor.getAttackType() == objective.weaponFamily();
			if (!weaponMatches || !actor.isInsideRadius2D(target, actor.getPhysicalAttackRange()))
			{
				return new Result("UNSUPPORTED_STOCK_SWING_CONTACT", List.of(), 0, 0, 0);
			}
			final var swing = prepare(actor, target);
			if (swing == null)
			{
				return new Result("UNSUPPORTED_STOCK_SWING_FORECAST", List.of(), 0, 0, 0);
			}
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			final var metrics = new TreeMap<String, Double>();
			for (String key : List.of("primitiveOwnerId", "primitiveOwnerEpoch", "primitiveSourceId", "primitiveTargetId", "primitiveInstanceId"))
			{
				if (result.metrics().containsKey(key)) { metrics.put(key, result.metrics().get(key)); }
			}
			if (result.outcome().equals("MEASURED")) { swing.record(metrics, result.metrics(), actor, target); }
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
		boolean shot, boolean cpEligible, double divisor)
	{
		final var differences = AcademyBasicAudit072.compare(trace, model, shot, cpEligible, false, divisor);
		if (divisor != 1) { metrics.put(PREFIX + "hpDivisor", divisor); }
		if (!differences.isEmpty())
		{
			for (var difference : differences) { metrics.put(PREFIX + "mismatch_" + difference.name(), 1d); }
			if (differences.contains(AcademyBasicAudit072.Difference.POOL_WRITE)
				|| differences.contains(AcademyBasicAudit072.Difference.SUBMISSION)
				|| differences.contains(AcademyBasicAudit072.Difference.DAMAGE_SUPPORT))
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
		metrics.put(PREFIX + "route", (double) model.route().ordinal());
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
		return read(objective, result, null);
	}

	static AcademyNumericImpactGate072.Observation read(Objective objective, Result result, AcademyBasicAttackModel.Route route)
	{
		final var metrics = result.metrics();
		if (metrics.containsKey(PREFIX + "invalid")) { return status("INVALID_MODEL_FRAME"); }
		if (metrics.containsKey(PREFIX + "different")) { return status("OUTSIDE_STOCK_SUPPORT"); }
		if (metrics.containsKey(PREFIX + "mismatch_POOL_DRIFT")) { return status("NATIVE_POOL_DRIFT"); }
		if (!metrics.containsKey(PREFIX + "observed")) { return status("NO_ADMITTED_NUMERIC_FRAME"); }
		final var opening = result.opening();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = metrics.getOrDefault("primitiveInstanceId", -1d), target = metrics.getOrDefault("primitiveTargetId", -1d);
		final boolean supported = route == null ? supports(objective) : directObjective(objective)
			&& route != AcademyBasicAttackModel.Route.NATIVE_ONLY && metrics.getOrDefault(PREFIX + "route", -1d) == route.ordinal();
		if (!supported || !result.outcome().equals("MEASURED") || opening == null || opening.compared() || opening.skillId() != 0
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
