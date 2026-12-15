package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Work;

/** Select batches from sealed proof reservations without reading or promoting native results. */
final class AcademyInitialFamilyAgenda072
{
	static final String SCHEMA = "ACADEMY_INITIAL_FAMILY_AGENDA/6";
	static final int MAX_FAMILIES = 16;

	enum Selection { ALL, OBSERVED_LAW, PRIMITIVE, NON_PRIMITIVE }

	enum Route
	{
		ADMISSION, COMPOSITION, PRIVATE_EXECUTOR, PAIRED_POLICY, EFFECT_OUTCOME, OBSERVED_LAW, BASIC_DISTRIBUTION,
		NUMERICAL_PANEL, STOCK_ROLL_PANEL, STOCK_CONDITIONAL,
		INDEPENDENT_INPUTS_MISSING, EXECUTOR_REQUIRED, COLLECTOR_REQUIRED;

		boolean batched()
		{
			return switch (this)
			{
				case ADMISSION, COMPOSITION, PRIVATE_EXECUTOR, PAIRED_POLICY, EFFECT_OUTCOME, OBSERVED_LAW, BASIC_DISTRIBUTION, NUMERICAL_PANEL -> true;
				default -> false;
			};
		}

		boolean primitiveCohort()
		{
			return this == ADMISSION || this == COMPOSITION || this == PRIVATE_EXECUTOR;
		}

		boolean sharesPrimitivePhase()
		{
			return primitiveCohort() || this == OBSERVED_LAW;
		}
	}

	private static final class Panel
	{
		final Set<String> fixtures = new HashSet<>();
		final EnumSet<Execution> executions = EnumSet.noneOf(Execution.class);
		final Map<String, Set<String>> witnesses = new TreeMap<>();
		final List<PhysicalOrder> orders = new ArrayList<>();
		int arms;
		int conditions;
		boolean repeat;
		boolean reserved;
		boolean missingWitness;
		boolean unsupportedOrder;
	}

	private static final class Family
	{
		final String id;
		final Work work;
		final String contract;
		final int members;
		final Map<Stage, Panel> panels = new EnumMap<>(Stage.class);
		final Set<String> fixtures = new HashSet<>();
		boolean repeatedWithinOrAcrossPhases;

		Family(String[] f)
		{
			id = f[0];
			work = Work.valueOf(f[1]);
			contract = f[2];
			members = Integer.parseInt(f[3]);
		}

		Route route()
		{
			switch (work)
			{
				case UNAVAILABLE_EXECUTOR, DEFERRED_BY_EXECUTOR: return Route.EXECUTOR_REQUIRED;
				case STOCK_COMPOSITION, STOCK_EFFECT_PROGRAM, STOCK_GUARD, STOCK_SETUP_INPUT, STOCK_NUMERIC_STATE: return Route.STOCK_CONDITIONAL;
				default: break;
			}
			if (panels.size() != Stage.values().length || panels.values().stream().anyMatch(p -> !p.reserved || p.missingWitness || p.conditions == 0))
			{ return Route.INDEPENDENT_INPUTS_MISSING; }
			if (work == Work.STOCK_ROLL) { return Route.STOCK_ROLL_PANEL; }
			if (work == Work.MECHANICAL_LAW)
			{
				if (contract.equals(AcademyInitialEffectOutcome072.DIRECT_CONTRACT))
				{
					return !repeatedWithinOrAcrossPhases && panels.values().stream().allMatch(panel -> !panel.repeat
						&& panel.arms >= AcademyNumericImpactGate072.SAMPLE && panel.executions.equals(EnumSet.of(Execution.PRIMITIVE)))
						? Route.BASIC_DISTRIBUTION : Route.INDEPENDENT_INPUTS_MISSING;
				}
				if (AcademyNumericImpactGate072.supports(contract))
				{
					return panels.values().stream().allMatch(panel -> panel.fixtures.size() >= AcademyInitialCurriculum072.PARITY_FIXTURES
						&& panel.arms >= AcademyNumericImpactGate072.SAMPLE && panel.executions.equals(EnumSet.of(Execution.PRIMITIVE)))
						? Route.NUMERICAL_PANEL : Route.INDEPENDENT_INPUTS_MISSING;
				}
				if (!AcademyInitialObservedLaw072.supports(contract)) { return Route.COLLECTOR_REQUIRED; }
				return panels.values().stream().allMatch(panel -> panel.fixtures.size() >= AcademyInitialCurriculum072.PARITY_FIXTURES
					&& panel.arms >= AcademyInitialObservedLaw072.SAMPLE && panel.executions.equals(EnumSet.of(Execution.PRIMITIVE)))
					? Route.OBSERVED_LAW : Route.INDEPENDENT_INPUTS_MISSING;
			}
			if (work == Work.POLICY)
			{
				if (panels.values().stream().anyMatch(p -> p.unsupportedOrder)) { return Route.COLLECTOR_REQUIRED; }
				final var executions = EnumSet.noneOf(Execution.class);
				panels.values().forEach(p -> executions.addAll(p.executions));
				if (executions.equals(EnumSet.of(Execution.EFFECT_OBSERVATION)) && !repeatedWithinOrAcrossPhases
					&& contract.equals(AcademyInitialEffectOutcome072.BASIC_CONTRACT)) { return Route.EFFECT_OUTCOME; }
				if (!executions.isEmpty() && (executions.equals(EnumSet.of(Execution.POLICY_EPISODE))
					|| executions.stream().allMatch(e -> e == Execution.COMPARISON || e == Execution.PVP_COMPARISON)))
				{ return Route.PAIRED_POLICY; }
				return Route.COLLECTOR_REQUIRED;
			}
			if (repeatedWithinOrAcrossPhases || panels.values().stream().anyMatch(p -> p.repeat
				|| !p.executions.equals(EnumSet.of(Execution.PRIMITIVE)))) { return Route.COLLECTOR_REQUIRED; }
			return switch (work)
			{
				case APPLICABILITY -> Route.ADMISSION;
				case COMPOSITION -> Route.COMPOSITION;
				case PRIVATE_EXECUTOR -> Route.PRIVATE_EXECUTOR;
				default -> Route.COLLECTOR_REQUIRED;
			};
		}
	}

	private record Entry(Family family, Route route) { }
	record Page(List<String> units, int cursor, int next, int executable) { }

	private final List<Entry> entries;
	private final List<String> executable;
	private final long physicalArms;
	private final long batchReachableArms;
	private final long stockApplicationArms;
	private final long extraObservedLawArms;
	private final long observedLawShareableArms;
	private final long guardAndLawShareableArms;
	private final long extraBasicArms;
	private final long extraNumericArms;
	private final Map<Stage, LawSchedule> lawSchedule;

	record LawSchedule(long reserved, long oldPrefix, long newPrefix, long reservedSceneSeconds, long oldSceneSeconds, long newSceneSeconds) { }

	private AcademyInitialFamilyAgenda072(List<Entry> entries, long physicalArms, long batchReachableArms, long stockApplicationArms, long extraObservedLawArms,
		long observedLawShareableArms, long guardAndLawShareableArms, long extraBasicArms, long extraNumericArms,
		Map<Stage, LawSchedule> lawSchedule)
	{
		this.entries = entries;
		this.physicalArms = physicalArms;
		this.batchReachableArms = batchReachableArms;
		this.stockApplicationArms = stockApplicationArms;
		this.extraObservedLawArms = extraObservedLawArms;
		this.observedLawShareableArms = observedLawShareableArms;
		this.guardAndLawShareableArms = guardAndLawShareableArms;
		this.extraBasicArms = extraBasicArms;
		this.extraNumericArms = extraNumericArms;
		this.lawSchedule = lawSchedule;
		executable = entries.stream().filter(e -> e.route().batched()).map(e -> e.family().id).toList();
	}

	static AcademyInitialFamilyAgenda072 read(Path units, Path orders, Path strata) throws IOException
	{
		return read(units, orders, strata, Map.of());
	}

	static AcademyInitialFamilyAgenda072 read(Path units, Path orders, Path strata, Map<String, AcademyInitialObservedLaw072.DeclaredDomain> domains)
		throws IOException
	{
		final var families = new TreeMap<String, Family>();
		try (var in = reader(units))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "sealed family phase columns");
				final var family = families.computeIfAbsent(f[0], unused -> new Family(f));
				final var panel = new Panel();
				panel.reserved = f[9].equals("0") && f[10].equals("0")
					&& (family.work != Work.COMPOSITION || f[12].equals(AcademyInitialComposition072.VERSION));
				require(family.work.name().equals(f[1]) && family.contract.equals(f[2])
					&& family.members == Integer.parseInt(f[3]) && family.panels.putIfAbsent(Stage.valueOf(f[6]), panel) == null,
					"one sealed reservation per family phase");
			}
		}
		final var physicalOrders = new ArrayList<PhysicalOrder>();
		long physical = 0;
		try (var in = reader(orders))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed physical agenda columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 9, "sealed physical reservation");
				final Stage stage = Stage.valueOf(f[0]);
				final Execution execution = Execution.valueOf(f[1]);
				final int arms = Integer.parseInt(f[6]);
				require(arms == execution.arms(), "exact physical arm count");
				final List<String> ids = List.of(f[8].split(",", -1));
				final var order = new PhysicalOrder(ids, stage, arms, f[3], Long.parseLong(f[5]), Integer.parseInt(f[7]));
				final boolean supported = switch (execution)
				{
					case EFFECT_OBSERVATION -> f[4].equals("0") && AcademyInitialEffectOutcome072.supports(AcademyObjectivePlan.decode(f[2]));
					case COMPARISON, PVP_COMPARISON, POLICY_EPISODE ->
						stage == Stage.FIT || execution.hasIndependentPolicyRoute(AcademyObjectivePlan.decode(f[2]), stage);
					case PRIMITIVE -> true;
				};
				for (String id : ids)
				{
					final var family = families.get(id);
					require(family != null && family.panels.containsKey(stage), "physical reservation has a declared family phase");
					final var panel = family.panels.get(stage);
					panel.arms += arms;
					panel.executions.add(execution);
					panel.repeat |= !f[4].equals("0");
					panel.unsupportedOrder |= !supported;
					family.repeatedWithinOrAcrossPhases |= !family.fixtures.add(f[3]);
					panel.fixtures.add(f[3]);
					if (domains.containsKey(id)) { panel.orders.add(order); }
				}
				physicalOrders.add(order);
				physical += arms;
			}
		}
		try (var in = reader(strata))
		{
			header(in, "unit", "stage", "stratum", "witness");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 4 && families.containsKey(f[0]), "sealed condition witness");
				final var panel = families.get(f[0]).panels.get(Stage.valueOf(f[1]));
				require(panel != null, "condition has a declared phase");
				panel.conditions++;
				panel.missingWitness |= f[3].equals("-") || !panel.fixtures.containsAll(List.of(f[3].split(",", -1)));
				if (domains.containsKey(f[0]))
				{
					require(panel.witnesses.putIfAbsent(f[2], f[3].equals("-") ? Set.of() : Set.of(f[3].split(",", -1))) == null,
						"one named condition per observed law phase");
				}
			}
		}
		final var entries = families.values().stream().map(f -> new Entry(f, f.route())).toList();
		final var batchIds = new HashSet<String>();
		final var observedIds = new HashSet<String>();
		final var guardIds = new HashSet<String>();
		final var basicIds = new HashSet<String>();
		final var numericIds = new HashSet<String>();
		for (var entry : entries)
		{
			if (entry.route().batched()) { batchIds.add(entry.family().id); }
			if (entry.route() == Route.OBSERVED_LAW) { observedIds.add(entry.family().id); }
			if (entry.route().primitiveCohort()) { guardIds.add(entry.family().id); }
			if (entry.route() == Route.BASIC_DISTRIBUTION) { basicIds.add(entry.family().id); }
			if (entry.route() == Route.NUMERICAL_PANEL) { numericIds.add(entry.family().id); }
		}
		final long batchArms = physicalOrders.stream().filter(order -> order.units().stream().anyMatch(batchIds::contains))
			.mapToLong(PhysicalOrder::arms).sum();
		final long stockApplicationArms = physicalOrders.stream()
			.filter(order -> order.units().stream().allMatch(unit -> families.get(unit).work == Work.STOCK_ROLL))
			.mapToLong(PhysicalOrder::arms).sum();
		long extraObservedArms = 0;
		long shareableArms = 0;
		long guardAndLaw = 0;
		long extraBasicArms = 0;
		long extraNumericArms = 0;
		for (var order : physicalOrders)
		{
			if (order.units().stream().anyMatch(basicIds::contains) && order.units().stream().anyMatch(id -> !basicIds.contains(id)))
			{ extraBasicArms += order.arms(); }
			final long numeric = order.units().stream().filter(numericIds::contains).count();
			if (numeric > 0) { extraNumericArms += (numeric - (numeric == order.units().size() ? 1 : 0)) * order.arms(); }
			if (order.stage() == Stage.FIT) { continue; }
			final long observed = order.units().stream().filter(observedIds::contains).count();
			if (observed != 0)
			{
				extraObservedArms += (observed - (observed == order.units().size() ? 1 : 0)) * order.arms();
				shareableArms += (observed - 1) * order.arms();
				if (order.units().stream().anyMatch(guardIds::contains)) { guardAndLaw += order.arms(); }
			}
		}
		return new AcademyInitialFamilyAgenda072(entries, physical, batchArms, stockApplicationArms, extraObservedArms, shareableArms, guardAndLaw, extraBasicArms, extraNumericArms,
			domains.isEmpty() ? Map.of() : lawSchedule(entries, domains, physicalOrders));
	}

	private record PhysicalOrder(List<String> units, Stage stage, int arms, String fixture, long seed, int seconds)
	{
		long sceneSeconds() { return (long) arms * seconds; }
	}

	private static Map<Stage, LawSchedule> lawSchedule(List<Entry> entries, Map<String, AcademyInitialObservedLaw072.DeclaredDomain> domains,
		List<PhysicalOrder> physical) throws IOException
	{
		final var eligible = entries.stream().filter(entry -> entry.route() == Route.OBSERVED_LAW)
			.map(Entry::family).filter(family -> domains.get(family.id) != null && domains.get(family.id).singleWitnessDomain()).toList();
		final var ids = eligible.stream().map(family -> family.id).collect(java.util.stream.Collectors.toUnmodifiableSet());
		final var oldPrefix = new HashSet<PhysicalOrder>();
		for (var order : physical)
		{
			if (!ids.containsAll(order.units())) { oldPrefix.add(order); }
		}
		final var newPrefix = new HashSet<>(oldPrefix);
		for (var family : eligible)
		{
			for (var panel : family.panels.values())
			{
				require(domains.get(family.id).strata().equals(panel.witnesses.keySet()), "same named conditions for agenda and evidence reader");
				final var domain = new AcademyInitialObservedLaw072.Domain(panel.witnesses.keySet(), panel.witnesses,
					panel.orders.size(), panel.fixtures.size());
				final var before = AcademyInitialObservedLaw072.order(panel.orders, PhysicalOrder::fixture, domain, false);
				final var after = AcademyInitialObservedLaw072.order(panel.orders, PhysicalOrder::fixture, domain, true);
				oldPrefix.addAll(before.orders().subList(0, before.successfulPrefix()));
				newPrefix.addAll(after.orders().subList(0, after.successfulPrefix()));
			}
		}
		final var result = new EnumMap<Stage, LawSchedule>(Stage.class);
		for (Stage stage : Stage.values())
		{
			final var all = physical.stream().filter(order -> order.stage() == stage).toList();
			final var before = all.stream().filter(oldPrefix::contains).toList();
			final var after = all.stream().filter(newPrefix::contains).toList();
			result.put(stage, new LawSchedule(all.stream().mapToLong(PhysicalOrder::arms).sum(),
				before.stream().mapToLong(PhysicalOrder::arms).sum(), after.stream().mapToLong(PhysicalOrder::arms).sum(),
				all.stream().mapToLong(PhysicalOrder::sceneSeconds).sum(), before.stream().mapToLong(PhysicalOrder::sceneSeconds).sum(),
				after.stream().mapToLong(PhysicalOrder::sceneSeconds).sum()));
		}
		return Map.copyOf(result);
	}

	Map<Stage, LawSchedule> lawSchedule() { return lawSchedule; }

	Set<String> pairedPolicyUnits()
	{
		return entries.stream().filter(entry -> entry.route() == Route.PAIRED_POLICY).map(entry -> entry.family().id)
			.collect(java.util.stream.Collectors.toUnmodifiableSet());
	}

	Page page(int cursor, int limit, boolean observedOnly) throws IOException
	{
		return page(cursor, limit, observedOnly ? Selection.OBSERVED_LAW : Selection.ALL);
	}

	Page page(int cursor, int limit, Selection selection) throws IOException
	{
		final var scheduled = selection == Selection.ALL ? executable : entries.stream().filter(entry -> switch (selection)
		{
			case OBSERVED_LAW -> entry.route() == Route.OBSERVED_LAW;
			case PRIMITIVE -> entry.route().sharesPrimitivePhase();
			case NON_PRIMITIVE -> entry.route().batched() && !entry.route().sharesPrimitivePhase();
			case ALL -> throw new AssertionError(selection);
		}).map(entry -> entry.family().id).toList();
		require(cursor >= 0 && (scheduled.isEmpty() ? cursor == 0 : cursor < scheduled.size()), "cursor in exact family agenda");
		final int count = limit == 0 ? MAX_FAMILIES : Math.min(MAX_FAMILIES, limit / 2);
		final int end = Math.min(scheduled.size(), cursor + count);
		return new Page(scheduled.subList(cursor, end), cursor, end == scheduled.size() ? 0 : end, scheduled.size());
	}

	void write(Path output, String plan, String index, String agenda) throws IOException
	{
		try (var out = writer(output))
		{
			row(out, SCHEMA, plan, index, agenda, "RESERVATIONS_ONLY", "NO_COURSE_CREDIT");
			row(out, "physicalMainArms", physicalArms, "batchReachableMainArms", batchReachableArms, "autoFamilies", executable.size());
			row(out, "stockApplicationArms", stockApplicationArms, "unroutedPhysicalMainArms", physicalArms - batchReachableArms - stockApplicationArms);
			row(out, "additionalPostFitArmsForSeparateObservedLawScopes", extraObservedLawArms, "ALL_DECLARED_ORDERS_WORST_CASE");
			row(out, "shareablePostFitLawArms", observedLawShareableArms, "ONLY_IF_ALL_PREDECESSORS_FREEZE_BEFORE_NATIVE_ISSUE");
			row(out, "additionalPostFitArmsWithObservedLawPhaseSweeps", extraObservedLawArms - observedLawShareableArms,
				"--observed-law-phase", "FIT,QUALIFICATION,BLIND", "ALL_ORDER_COHORTS_ADMITTED");
			row(out, "shareableGuardAndLawArms", guardAndLawShareableArms, "ONLY_IF_BOTH_PREDECESSORS_FREEZE_BEFORE_NATIVE_ISSUE");
			row(out, "additionalPostFitArmsWithPrimitivePhaseSweeps", extraObservedLawArms - observedLawShareableArms - guardAndLawShareableArms,
				"--primitive-phase", "FIT,QUALIFICATION,BLIND", "ALL_ORDER_COHORTS_ADMITTED");
			row(out, "additionalBasicDistributionArmsForSeparateScopes", extraBasicArms, "ALL_DECLARED_ORDERS_WORST_CASE");
			row(out, "additionalNumericPanelArmsForSeparateScopes", extraNumericArms, "ALL_DECLARED_ORDERS_WORST_CASE");
			for (var stage : Stage.values())
			{
				final var cost = lawSchedule.get(stage);
				if (cost != null)
				{
					row(out, "observedLawSuccessfulMainArms", stage, cost.reserved(), cost.oldPrefix(), cost.newPrefix(),
						"JOINT_IF_RESERVED_OBSERVATIONS_AND_WITNESSES_SUCCEED");
					row(out, "observedLawSuccessfulMainSceneSeconds", stage, cost.reservedSceneSeconds(), cost.oldSceneSeconds(), cost.newSceneSeconds());
				}
			}
			row(out, "unit", "work", "route", "overlappingMemberLinks", "fitArms", "qualificationArms", "blindArms");
			for (var entry : entries)
			{
				final var f = entry.family();
				require(f.panels.size() == Stage.values().length, "all stages declared for the family");
				row(out, f.id, f.work, entry.route(), f.members, f.panels.get(Stage.FIT).arms,
					f.panels.get(Stage.QUALIFICATION).arms, f.panels.get(Stage.BLIND).arms);
			}
		}
	}
}
