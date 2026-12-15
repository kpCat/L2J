package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Conditional estimates for attributed native outputs in a reserved operator panel. */
final class AcademyInitialObservedLaw072
{
	static final String SCHEMA = "ACADEMY_INITIAL_OBSERVED_LAW/4";
	private static final String SHAPE_CONTRACT = "ACADEMY_OBSERVED_STOCK_SHAPE/1/";
	private static final String NATIVE_DAMAGE = "ACADEMY_OBSERVED_DAMAGE_TRANSITION/1/";
	private static final String INTRINSIC_CONTRACT = "ACADEMY_OBSERVED_INTRINSIC_TRACE/1/";
	private static final String CALCULATOR_RESIDUAL = "ACADEMY_OBSERVED_AFTER_STOCK_CALCULATOR/1/";
	private static final String RESOURCE_CALCULATOR_RESIDUAL = "ACADEMY_OBSERVED_AFTER_STOCK_RESOURCE_CALCULATOR/1/";
	static final String DOMAINS = "initial-observed-law-domains.tsv";
	static final String AGENDA_FIELD = "observedLawAgenda";
	static final String WITNESSES_FIRST = "ACADEMY_OBSERVED_LAW_WITNESSES_FIRST/1";
	static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);

	record Slot(String shape, EffectScope scope, String handler, int inScope, Set<String> stats, String selfTransition,
		AcademyConditionalEffects072.CalculatorCallback stockCalculator, boolean nativeDamage)
	{
		boolean admitsStat(String stat) { return stats.contains("*") || stats.contains(stat); }
		String traceScope() { return scope == null ? "INTRINSIC" : scope.name(); }
	}

	/** These outputs are taken from the native trace, with its existing owner and recipient attribution. */
	private enum Intrinsic
	{
		EffectPoint, AbnormalState, SkillFly, ChannelUpkeep, ChannelSkill;

		static Intrinsic forHandler(String handler)
		{
			return switch (handler)
			{
				case "EffectPoint" -> EffectPoint;
				case "AbnormalState" -> AbnormalState;
				case "SkillFly" -> SkillFly;
				case "ChannelUpkeep" -> ChannelUpkeep;
				case "ChannelSkill" -> ChannelSkill;
				default -> null;
			};
		}

		boolean records(String phase, String operation)
		{
			return switch (this)
			{
				case EffectPoint -> (phase.equals("CAST_TARGET") || phase.equals("SKILL_SEEN")) && operation.equals("HATE");
				case AbnormalState -> Set.of("STATUS_INSTALLED", "STATUS_EXPIRED", "DURATION_SECONDS", "SLOT_BLOCKED", "STACK_BLOCKED").contains(operation)
					|| phase.equals("TRIAL") && operation.equals("RESIST");
				case SkillFly -> phase.equals("FLIGHT") && operation.equals("DISTANCE");
				case ChannelUpkeep -> phase.equals("DEBIT") && operation.equals("MP_CHANNEL_COST");
				case ChannelSkill -> !phase.equals("TRIAL") && operation.contains("_CHILD_");
			};
		}
	}

	record DeclaredDomain(String shape, Set<String> strata, Map<String, Set<String>> statStrata)
	{
		boolean singleWitnessDomain() { return statStrata.isEmpty() || statStrata.keySet().equals(Set.of("*")); }

		Set<String> statConditions(String stat)
		{
			final var result = new HashSet<>(statStrata.getOrDefault("*", Set.of()));
			result.addAll(statStrata.getOrDefault(stat, Set.of()));
			return result;
		}
	}

	static Map<String, DeclaredDomain> readDomains(Path path) throws IOException
	{
		final var domains = new TreeMap<String, DeclaredDomain>();
		try (var in = reader(path))
		{
			header(in, "unit", "shape", "channel", "strata", "fitReservations", "qualificationReservations", "blindReservations");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 7 && fields[0].matches("[a-f0-9]{64}") && fields[1].matches("[a-f0-9]{64}")
					&& !fields[3].isBlank(), "sealed native observation domain");
				final var strata = Set.of(fields[3].split(",", -1));
				if (fields[2].equals("ALL"))
				{
					require(domains.putIfAbsent(fields[0], new DeclaredDomain(fields[1], strata, new TreeMap<>())) == null,
						"one native observation domain per proof unit");
				}
				else
				{
					final var domain = domains.get(fields[0]);
					require(fields[2].matches("STAT:(?:[A-Z][A-Z0-9_]*|\\*)") && domain != null && domain.shape().equals(fields[1])
						&& domain.strata().containsAll(strata) && domain.statStrata().putIfAbsent(fields[2].substring(5), strata) == null,
						"stat eligibility in the same stock domain");
				}
			}
		}
		return domains;
	}

	static boolean witnessesFirst(List<String> manifest) throws IOException
	{
		final var rows = manifest.stream().filter(line -> line.startsWith(AGENDA_FIELD + "\t")).toList();
		if (rows.isEmpty()) { return false; }
		require(rows.equals(List.of(AGENDA_FIELD + "\t" + WITNESSES_FIRST)), "known observed law order contract");
		return true;
	}

	record Domain(Set<String> strata, Map<String, Set<String>> witnesses, int orders, int distinctFixtures)
	{
		boolean canSample()
		{
			return orders >= SAMPLE && distinctFixtures >= AcademyInitialCurriculum072.PARITY_FIXTURES
				&& witnesses.keySet().containsAll(strata);
		}

		Set<String> unwitnessed(Set<String> seen)
		{
			final var pending = new HashSet<>(strata);
			for (var witness : witnesses.entrySet())
			{
				if (!java.util.Collections.disjoint(witness.getValue(), seen)) { pending.remove(witness.getKey()); }
			}
			return pending;
		}

		Capacity remainingCapacity(int samples, Set<String> seen, List<String> remaining)
		{
			final var possible = new HashSet<>(seen);
			possible.addAll(remaining);
			return new Capacity(samples + remaining.size(), possible.size(), unwitnessed(possible));
		}
	}

	record Capacity(int samples, int distinctFixtures, Set<String> unwitnessableConditions)
	{
		boolean canSample()
		{
			return samples >= SAMPLE && distinctFixtures >= AcademyInitialCurriculum072.PARITY_FIXTURES && unwitnessableConditions.isEmpty();
		}
	}

	record ReservationOrder<T>(List<T> orders, int successfulPrefix) { }

	/** Decide the entire order from the sealed inputs, before any value in this phase is read. */
	static <T> ReservationOrder<T> order(List<T> input, Function<T, String> fixture, Domain domain, boolean witnessesFirst)
	{
		if (!domain.canSample()) { return new ReservationOrder<>(input, input.size()); }
		final var ordered = new ArrayList<T>(input.size());
		final var remaining = new ArrayList<>(input);
		final var pending = new HashSet<>(domain.strata());
		final var conditionsByFixture = new TreeMap<String, Set<String>>();
		for (var witness : domain.witnesses().entrySet())
		{
			for (String pin : witness.getValue())
			{ conditionsByFixture.computeIfAbsent(pin, unused -> new HashSet<>()).add(witness.getKey()); }
		}
		while (witnessesFirst && !pending.isEmpty())
		{
			int best = -1, covered = 0;
			for (int i = 0; i < remaining.size(); i++)
			{
				final int matches = (int) conditionsByFixture.getOrDefault(fixture.apply(remaining.get(i)), Set.of()).stream()
					.filter(pending::contains).count();
				if (matches > covered) { best = i; covered = matches; }
			}
			if (best < 0) { break; }
			final var representative = remaining.remove(best);
			ordered.add(representative);
			pending.removeAll(conditionsByFixture.get(fixture.apply(representative)));
		}
		ordered.addAll(remaining);
		pending.addAll(domain.strata());
		final var seen = new HashSet<String>();
		int prefix = 0;
		for (var order : ordered)
		{
			final String pin = fixture.apply(order);
			seen.add(pin);
			pending.removeAll(conditionsByFixture.getOrDefault(pin, Set.of()));
			prefix++;
			if (prefix >= SAMPLE && seen.size() >= AcademyInitialCurriculum072.PARITY_FIXTURES && pending.isEmpty()) { break; }
		}
		return new ReservationOrder<>(List.copyOf(ordered), prefix);
	}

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
		if (AcademyInitialEventLaw072.nativeOutcome(contract) != null) { return true; }
		final var fields = contract.split("/", -1);
		if (fields.length < 5 || AcademyNumericImpactGate072.supports(contract)) { return false; }
		if (fields[fields.length - 1].equals("EXCLUDED") && privateBoundary(fields).isEmpty()) { return false; }
		final String scope = fields[fields.length - 5], handler = fields[fields.length - 4];
		if (!handler.matches("[A-Za-z0-9]+")) { return false; }
		if (scope.equals("null"))
		{
			// The Academy slot's -1 ordinal is distinct from every XML effect.
			return fields[fields.length - 3].equals("NONE") && Intrinsic.forHandler(handler) != null;
		}
		for (EffectScope value : EffectScope.values())
		{
			if (value.name().equals(scope)) { return true; }
		}
		return false;
	}

	static String privateBoundary(String contract)
	{
		return privateBoundary(unbound(contract).split("/", -1));
	}

	/** A sealed private executor supplies the scene boundary for its otherwise excluded callback. */
	private static String privateBoundary(String[] fields)
	{
		final int index = fields.length - 6;
		if (index < 2 || !fields[index - 1].equals("1") || !fields[index - 2].equals("ACADEMY_PRIVATE_DISPATCH")
			|| !fields[index + 1].equals("GENERAL") || !fields[index + 5].equals("EXCLUDED")) { return ""; }
		final String handler = switch (fields[index])
		{
			case "STOCK_WEAPON_CONVERSION" -> "ConvertItem";
			case "STOCK_CORPSE_CLAIM" -> "Sweeper";
			case "LOCKPICK", "INSTANCE_KEY" -> "OpenDoor";
			case "CHEST" -> "OpenChest";
			case "STOCK_SPOIL" -> "Spoil";
			case "CALL_FRIEND_REQUEST" -> "CallPc";
			case "FIXED_PET_RECALL" -> "Teleport";
			default -> "";
		};
		return !handler.isEmpty() && handler.equals(fields[index + 2])
			? AcademyInitialPrivateDispatch072.VERSION + "/" + fields[index] : "";
	}

	private static String operator(String contract)
	{
		final var fields = contract.split("/", -1);
		return String.join("/", java.util.Arrays.copyOfRange(fields, fields.length - 5, fields.length));
	}

	static String bind(String contract, String shape) { return SHAPE_CONTRACT + shape + "/" + contract; }
	static String nativeDamage(String contract) { return NATIVE_DAMAGE + contract; }

	static String bindIntrinsic(String contract, String shape) { return INTRINSIC_CONTRACT + shape + "/" + contract; }

	static String bindCalculatorResidual(String contract, String shape) { return CALCULATOR_RESIDUAL + shape + "/" + contract; }

	static String bindResourceCalculatorResidual(String contract, String shape)
	{
		return RESOURCE_CALCULATOR_RESIDUAL + shape + "/" + contract;
	}

	static String boundShape(String contract)
	{
		final var event = AcademyInitialEventLaw072.nativeOutcome(contract);
		if (event != null) { return event.shape(); }
		final int binding = bindingLength(contract);
		return binding == 0 ? "" : contract.substring(binding, contract.indexOf('/', binding));
	}

	static String unbound(String contract)
	{
		final int binding = bindingLength(contract);
		return binding == 0 ? contract : contract.substring(contract.indexOf('/', binding) + 1);
	}

	private static int bindingLength(String contract)
	{
		if (contract.startsWith(INTRINSIC_CONTRACT)) { return INTRINSIC_CONTRACT.length(); }
		if (contract.startsWith(SHAPE_CONTRACT)) { return SHAPE_CONTRACT.length(); }
		if (contract.startsWith(RESOURCE_CALCULATOR_RESIDUAL)) { return RESOURCE_CALCULATOR_RESIDUAL.length(); }
		return contract.startsWith(CALCULATOR_RESIDUAL) ? CALCULATOR_RESIDUAL.length() : 0;
	}

	/**
	 * Rebind the native global ordinal to this operator's structural support.
	 * Unrelated slots before it do not change the channel. Numeric parameters
	 * still have to pass the independent calibration in this domain.
	 */
	static Map<Integer, Slot> slots(String contract, Skill rank, List<AcademyMechanics.Binding> bindings)
	{
		final var resources = contract.startsWith(RESOURCE_CALCULATOR_RESIDUAL)
			? Set.of(AcademyPassiveStats.Resource.values()) : Set.<AcademyPassiveStats.Resource>of();
		return slots(contract, rank, bindings, contract.startsWith(CALCULATOR_RESIDUAL), resources);
	}

	static Map<Integer, Slot> slots(String contract, Skill rank, List<AcademyMechanics.Binding> bindings, boolean useStockCalculator,
		Set<AcademyPassiveStats.Resource> provenResources)
	{
		if (rank == null || AcademyInitialEventLaw072.nativeOutcome(contract) != null || !supports(contract)) { return Map.of(); }
		final String key = operator(contract);
		final var matches = bindings.stream().filter(b -> AcademyInitialCurriculum072.bindingKey(b).equals(key)).toList();
		if (matches.isEmpty()) { return Map.of(); }
		final var scope = matches.getFirst().scope();
		final String reservedShape = boundShape(contract);
		final boolean nativeDamage = unbound(contract).startsWith(NATIVE_DAMAGE);
		if (scope == null)
		{
			final var binding = matches.getFirst();
			if (matches.size() != 1 || binding.ordinal() != -1 || Intrinsic.forHandler(binding.handler()) == null) { return Map.of(); }
			final String shape = PhantomCombatScenarioGenerator.digest(INTRINSIC_CONTRACT + "\n" + key);
			return reservedShape.isEmpty() || reservedShape.equals(shape)
				? Map.of(-1, new Slot(shape, null, binding.handler(), -1, Set.of(), "", null, false)) : Map.of();
		}
		final var effects = rank.getEffects(scope);
		final var slots = new TreeMap<Integer, Slot>();
		int position = 0;
		for (int i = 0; i < effects.size(); i++)
		{
			final var effect = effects.get(i);
			final int ordinal = AcademyMechanics.ordinalOf(rank, scope, effect);
			final var binding = matches.stream().filter(candidate -> candidate.ordinal() == ordinal).findFirst().orElse(null);
			if (binding == null) { continue; }
			// Stat functions, flags, and child ranks are stock inputs. They are
			// not separate physical sampling panels for the same callback.
			final String structure = String.join("\n", key, position++ + "/" + matches.size(), effect.getClass().getName(),
				Boolean.toString(effect.isInstant()), Boolean.toString(effect.getTicks() > 0), Boolean.toString(effect.hasAttachCondition()));
			final String shape = PhantomCombatScenarioGenerator.digest(structure);
			if (reservedShape.isEmpty() || reservedShape.equals(shape))
			{
				// These base handlers write only their loaded stat functions. Other
				// handlers can write stats inside a callback and stay unrestricted.
				final var stats = switch (effect.getClass().getName())
				{
					case "handlers.skill.effects.Buff", "handlers.skill.effects.Debuff" -> Set.copyOf(binding.statDependencies());
					default -> Set.of("*");
				};
				final String selfTransition = binding.execution() == AcademyMechanics.Execution.CAST
					? AcademyConditionalEffects072.deterministicSelfCallback(rank, scope, i)
						.map(AcademyConditionalEffects072::selfContract).orElse("")
					: "";
			final var resource = !provenResources.isEmpty()
					? AcademyConditionalEffects072.calculatorCallback(rank, scope, i, true)
					.filter(callback -> callback.resources().size() == 1 && provenResources.containsAll(callback.resources())
						&& (AcademyConditionalEffects072.ownerResourceScope(rank, scope)
							|| AcademyConditionalEffects072.linkedFacingScope(rank, scope)
								&& callback.resources().contains(AcademyPassiveStats.Resource.FACING))).orElse(null)
					: null;
				final var calculator = resource != null ? resource : useStockCalculator
					? AcademyConditionalEffects072.calculatorCallback(rank, scope, i).orElse(null) : null;
				if (contract.startsWith(RESOURCE_CALCULATOR_RESIDUAL) && resource == null) { continue; }
				slots.put(ordinal, new Slot(shape, scope, binding.handler(), i,
					calculator == null && !nativeDamage ? stats : Set.of(), selfTransition, calculator, nativeDamage));
			}
		}
		return Map.copyOf(slots);
	}

	static Map<Integer, Slot> slots(String contract, Objective objective)
	{
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		return rank == null ? Map.of() : slots(contract, rank, AcademyMechanics.bindings(rank));
	}

	static Map<String, Double> measure(Map<Integer, Slot> slots, Objective objective, Result result)
	{
		if (slots.isEmpty() || !result.outcome().equals("MEASURED") || result.opening() == null
			|| !objective.component() || result.opening().compared() || result.opening().skillId() != objective.first())
		{ return Map.of(); }
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (rank == null) { return Map.of(); }
		final var outputs = new TreeMap<String, Double>();
		for (var entry : AcademyAdaptivePlanner.componentValues(objective, result).entrySet())
		{
			final String output = entry.getKey().substring(entry.getKey().indexOf('!') + 1);
			final var fields = output.split(":", -1);
			if (fields.length != 6 || !fields[0].matches("-1|[0-9]{1,3}")) { continue; }
			final var slot = slots.get(Integer.parseInt(fields[0]));
			if (slot == null || !slot.traceScope().equals(fields[1]) || !slot.handler().equals(fields[2])
				|| !observedOutput(rank, slot, fields)
				|| fields[3].equals("STAT") && slot.stockCalculator() != null) { continue; }
			if (fields[3].equals("STAT") && !AcademyActiveStat072.proof(objective, result, entry.getKey(), entry.getValue()).isEmpty()) { continue; }
			final String channel = slot.shape() + output.substring(output.indexOf(':'), output.lastIndexOf(':') + 1)
				+ effectRecipient(fields[5], result.metrics());
			if (!Double.isFinite(entry.getValue()) || outputs.putIfAbsent(channel, entry.getValue()) != null)
			{
				// Two scopes cannot be silently averaged into one sample for this output.
				return Map.of();
			}
		}
		return Map.copyOf(outputs);
	}

	static Map<String, Double> measure(Map<Integer, Slot> slots, Objective objective, Recipe recipe, Result result, String boundary)
	{
		if (!boundary.isEmpty() && !AcademyInitialPrivateDispatch072.MATCHED.equals(
			AcademyInitialPrivateDispatch072.assess(objective, recipe, boundary, result))) { return Map.of(); }
		if (boundary.equals(AcademyInitialPrivateDispatch072.VERSION + "/CALL_FRIEND_REQUEST"))
		{
			final double target = result.metrics().getOrDefault("primitiveTargetId", -1d);
			final double owner = result.metrics().getOrDefault("primitiveOwnerId", -1d);
			final double epoch = result.metrics().getOrDefault("primitiveOwnerEpoch", -1d);
			final double instance = result.metrics().getOrDefault("primitiveInstanceId", -1d);
			final var matches = result.atoms().stream().filter(atom -> atom.targetId() == target && atom.ownerId() == owner
				&& atom.sourceId() == owner && atom.ownerEpoch() == epoch && atom.instanceId() == instance
				&& atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
				&& atom.scope().equals("GENERAL") && AcademyInitialPrivateDispatch072.Route.CALL_FRIEND_REQUEST.witnesses(atom)).toList();
			if (matches.size() != 1) { return Map.of(); }
			final var outcome = matches.getFirst();
			final var slot = slots.get(outcome.ordinal());
			return slot == null || !slot.handler().equals("CallPc") ? Map.of()
				: Map.of(slot.shape() + ":GENERAL:CallPc:TRIAL:CALL_REQUEST:SELECTED_TARGET", outcome.after());
		}
		return measure(slots, objective, result);
	}

	private static boolean observedOutput(Skill rank, Slot slot, String[] output)
	{
		if (slot.nativeDamage())
		{
			return output[3].equals("INSTANT") && (output[4].equals("HP") || output[4].equals("CP"))
				|| output[3].equals("TRIAL") && output[4].equals("INSTANT_RESIST");
		}
		if (slot.scope() != null) { return !stockOutput(rank, slot.scope(), slot.inScope(), output); }
		final var intrinsic = Intrinsic.forHandler(slot.handler());
		return intrinsic != null && intrinsic.records(output[3], output[4])
			&& !(intrinsic == Intrinsic.AbnormalState && output[4].equals("RESIST") && AcademyInitialRoll072.supports(rank))
			&& !(intrinsic == Intrinsic.AbnormalState && output[4].equals("DURATION_SECONDS")
				&& AcademyMechanisticModel.durationScope(rank) != AcademyMechanisticModel.DurationScope.UNSUPPORTED);
	}

	/** Scope a value to its native participant instead of the observing player's perspective. */
	static String effectRecipient(String attributed, Map<String, Double> metrics)
	{
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d);
		final double source = metrics.getOrDefault("primitiveSourceId", -1d);
		final double target = metrics.getOrDefault("primitiveTargetId", -1d);
		if (attributed.equals("SOURCE") || attributed.equals("OWNER") && owner > 0 && owner == source)
		{ return "EFFECT_SOURCE"; }
		if (attributed.equals("TARGET") || attributed.equals("OWNER") && owner > 0 && owner == target)
		{ return "SELECTED_TARGET"; }
		return attributed;
	}

	private static boolean stockOutput(Skill rank, EffectScope scope, int inScope, String[] output)
	{
		final String operation = output[4];
		if (output[2].equals("Heal") && AcademyMechanisticModel.plainHeal(rank)) { return true; }
		if (operation.equals("DURATION_SECONDS")
			&& AcademyMechanisticModel.durationScope(rank) != AcademyMechanisticModel.DurationScope.UNSUPPORTED) { return true; }
		if (output[3].equals("TRIAL") && AcademyInitialRoll072.supports(rank)
			&& (operation.equals("RESIST") || operation.equals("INSTANT_RESIST"))) { return true; }
		final var callback = AcademyConditionalEffects072.callback(rank, scope, inScope);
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
