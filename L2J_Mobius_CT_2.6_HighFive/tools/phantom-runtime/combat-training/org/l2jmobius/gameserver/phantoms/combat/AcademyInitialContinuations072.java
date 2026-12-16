package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** Price exact continuations from accepted trial heads, independently of new family evidence. */
public final class AcademyInitialContinuations072
{
	static final String FILE = "initial-retained-continuations.tsv";
	static final String SCENES = "initial-retained-scenes.tsv";
	static final String ROUTING = "initial-retained-routing.tsv";
	static final String VERSION = "ACADEMY_INITIAL_RETAINED_CONTINUATIONS/1";
	private static final String ROUTING_VERSION = "ACADEMY_RETAINED_INITIAL_ROUTING/1";
	private static final String[] ROUTING_COLUMNS = { "driver", "trial", "acceptedProof", "phase", "initialRoute",
		"pairedPolicyObligations", "exactSuccessfulJobs", "exactAttemptCap" };
	private static final String POLICY_FIRST = "PAIRED_POLICY_FIRST_EXACT_FALLBACK";

	record PolicyTrial(String driver, String trial, String proof, List<String> families, long successfulJobs, long attemptCap) { }

	static List<PolicyTrial> readPolicyFirst(Path directory, String pin, String plan, List<String> initial,
		String fitScope, Set<String> pairedPolicies) throws IOException
	{
		final var source = manifest(directory, pin, VERSION);
		final var index = field(initial, "index");
		require(field(source, "nativePlan").equals(String.join("\t", plan, field(initial, "compiler"), fitScope))
			&& field(source, "index").equals(index) && field(source, "sourceWave").equals(field(initial, "sourceWave"))
			&& field(source, "verifiedRows").equals("0"), "exact continuation provenance for this initial work");
		final var result = new ArrayList<PolicyTrial>();
		final var trials = new HashSet<String>();
		long successful = 0, cap = 0;
		try (var in = reader(table(directory, source, ROUTING)))
		{
			header(in, ROUTING_VERSION, index, "NO_COURSE_CREDIT");
			header(in, ROUTING_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == ROUTING_COLUMNS.length && trials.add(fields[1]), "unique retained trial route");
				if (!POLICY_FIRST.equals(fields[4])) { continue; }
				final var objective = AcademyObjectivePlan.decode(fields[1]);
				final var families = List.of(fields[5].split(",", -1));
				final long lower = Long.parseLong(fields[6]), upper = Long.parseLong(fields[7]);
				require(fields[0].equals(AcademyProgram070.driver(fields[1])) && fields[2].matches("[a-f0-9]{64}")
					&& fields[3].equals(Phase.FIT.name()) && !objective.component() && objective.blindFixturePin().isEmpty()
					&& pairedPolicies.containsAll(families) && Set.copyOf(families).size() == families.size()
					&& lower > 0 && upper >= lower, "retained FIT comparison with a complete independent family route");
				result.add(new PolicyTrial(fields[0], fields[1], fields[2], families, lower, upper));
				successful += lower;
				cap += upper;
			}
		}
		require(field(source, "historyPolicyFirstFallback").equals(String.join("\t", Integer.toString(result.size()),
			Long.toString(successful), Long.toString(cap), "ORIGINAL_FIT_RETAINED_UNDER_OLD_EVALUATOR")), "complete policy fallback reserve");
		return List.copyOf(result);
	}

	record Work(int historicalTrials, int active, int openWithoutState, int firstOrders, long successfulJobs,
		long cappedJobsToTerminal, int impossibleCurrentMinima, int terminal, long sharedAttemptCapReduction,
		int policyFirstTrials, long policyFirstSuccess, long policyFirstCap)
	{
		void summarize(BufferedWriter out) throws IOException
		{
			row(out, "historyWorkContract", VERSION);
			row(out, "historicalTrialHeads", historicalTrials, active, openWithoutState, terminal);
			row(out, "historyNativeFirstOrdersInSourceWave", firstOrders);
			row(out, "historyContinuationJobs", successfulJobs, cappedJobsToTerminal, impossibleCurrentMinima);
			row(out, "historyContinuationAssumption", "UNSHARED_FROZEN_TRIAL_BLOCKS", "SUCCESSFUL_PATH_EXCLUDES_OPTIONAL_INCUMBENT",
				"TERMINAL_CAP_EXCLUDES_NEW_COMPONENTS_AND_REOPENS");
			row(out, "historySharedSceneContract", "ACADEMY_RETAINED_CURRENT_PHASE_SCENES/1",
				"ALL_SEALED_COHORT_HEADS_RESTORED", "SAME_EXACT_COMPONENT_FIXTURE_AND_PHASE", "LATER_PHASES_PRICED_SEPARATELY");
			row(out, "historyCurrentPhaseAttemptCapReduction", sharedAttemptCapReduction);
			row(out, "historyPolicyFirstFallback", policyFirstTrials, policyFirstSuccess, policyFirstCap,
				"ORIGINAL_FIT_RETAINED_UNDER_OLD_EVALUATOR");
		}
	}

	record Demand(Phase phase, int attempts, int eligibleForCurrentFeature, int successfulJobs, int cappedJobsToTerminal,
		boolean currentMinimumReachable) { }

	private record Retained(String id, String scene, AcademyContinuation.State state, int attempts) { }

	private record Cohort(String scene, Phase phase, String baseline, String binding) { }

	private record DeferredPanel(String work, String contract, int minimum, int arms, Set<String> strata) { }

	private record HoldoutWork(long successful, long capped, long previousSuccessful, long previousCapped) { }

	private record DeferredCost(long panels, long phaseMinimum, long withExtraWitnesses)
	{
		DeferredCost plus(DeferredCost other)
		{
			return new DeferredCost(panels + other.panels, phaseMinimum + other.phaseMinimum, withExtraWitnesses + other.withExtraWitnesses);
		}
	}

	public static void main(String[] args) throws Exception
	{
		require(args.length == 7 && args[1].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <new report> <immutable initial plan> <plan SHA> <wave> <wave SHA> <programme>");
		DatabaseFactory.disableForProcess();
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var plan = AcademyCampaign.plain(Path.of(args[2]));
		final var wave = AcademyCampaign.plain(Path.of(args[4]));
		final var programme = AcademyCampaign.plain(Path.of(args[6]));
		final var initial = manifest(plan, args[3], AcademyInitialCurriculum072.SCHEMA);
		final var source = manifest(wave, args[5], "ACADEMY_NATIVE_WORK_WAVE/1");
		final String index = field(initial, "index");
		final String sourceEnvironment = initial.stream().anyMatch(line -> line.startsWith("sourceWaveEnvironment\t"))
			? field(initial, "sourceWaveEnvironment") : field(initial, "environment");
		require(field(initial, "sourceWave").equals(args[5]) && field(source, "index").equals(index)
			&& sourceEnvironment.equals(field(source, "environment"))
			&& field(initial, "verifiedRows").equals("0"), "same accepted curriculum, native orders and release inputs");
		final var lawDomains = AcademyInitialObservedLaw072.witnessesFirst(initial)
			? AcademyInitialObservedLaw072.readDomains(table(plan, initial, AcademyInitialObservedLaw072.DOMAINS))
			: Map.<String, AcademyInitialObservedLaw072.DeclaredDomain>of();
		final var agenda = AcademyInitialFamilyAgenda072.read(table(plan, initial, "initial-units.tsv"),
			table(plan, initial, "initial-orders.tsv"), table(plan, initial, "initial-strata.tsv"), lawDomains);
		final var drivers = historyDrivers(table(plan, initial, "initial-members.tsv.gz"), agenda.pairedPolicyUnits());
		require(drivers.size() == number(initial, "historicalDriverStatesRetained"), "same protected history as the initial plan");
		final var rate = pair(initial, "rateAssumption", 3);
		require(rate[0] > 0 && rate[1] > 0 && rate[1] <= 100, "valid rate and utilisation declared by the native plan");
		final var rollShortage = pair(initial, "stockRollDeficits", 2);
		final long oldHistoryComparator = number(initial, "historyFullCycleReserveExcludingOriginalBlind");
		final long cohortWorks = number(initial, "plannedEligibleUnitsIfEachOrderSucceeds");
		final var holdouts = originalHoldoutWork(table(plan, initial, "original-blind.tsv"));
		require(holdouts.successful() == number(initial, "originalBlindFullCycleReserve"),
			"same fixed sample for every original holdout");
		final long legacyFixtureDeficits = number(initial, "missingPhaseMinimumJobs") + number(initial, "missingNamedStratumWitnessSlots");
		final long reserve = pair(initial, "additionalAdmissionReserveJobsAndSceneSeconds", 2)[0];
		final long[] policyRecovery = policyRecovery(plan, initial);
		final var factorFit = AcademyStockRoleIntervention072.declared(initial)
			? AcademyStockRoleIntervention072.budget(table(plan, initial, "initial-units.tsv"), table(plan, initial, AcademyInitialCurriculum072.POLICY_RECOVERY))
			: new AcademyStockRoleIntervention072.Budget(0, 0);
		if (AcademyStockRoleIntervention072.declared(initial))
		{
			require(field(initial, "stockRoleAdditionalFitArms").equals(factorFit.main() + "\t" + factorFit.recovery() + "\tSAME_NATIVE_CONTROL_PER_MATCHED_BLOCK"),
				"reproduce the reserved intervention work");
		}
		final long[] pvpPreparations = pvpPreparations(plan, initial);
		final var deferred = deferredCost(plan, initial);
		final boolean witnessesFirst = AcademyInitialCurriculum072.witnessesFirst(initial);
		final boolean priceFullPolicyPanels = initial.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW);
		final long[] policySavings = witnessesFirst ? pair(initial, "successfulPolicyArmsAndSceneSecondsAvoided", 2) : new long[2];
		final long lawSavings = agenda.lawSchedule().values().stream().mapToLong(cost -> cost.reserved() - cost.newPrefix()).sum();
		require(policySavings[0] >= 0 && policySavings[0] + lawSavings <= cohortWorks && policySavings[1] >= 0,
			"successful paths only omit existing reservations");
		require(cohortWorks + holdouts.successful() + legacyFixtureDeficits + reserve + oldHistoryComparator
			== number(initial, "conditionalIncludingAllAdditionalAdmissionReserves"), "reproduce the original conditional scenario");
		final long outsideHistory = cohortWorks + legacyFixtureDeficits + reserve + rollShortage[0] + rollShortage[1] + factorFit.main();
		final Path output = root.resolve(args[1]);
		require(Files.notExists(output, NOFOLLOW_LINKS), "new continuation budget");
		Files.createDirectory(output);
		final var history = write(programme, index, wave, source, drivers, output);
		final long successful = outsideHistory + pvpPreparations[0] + history.successfulJobs()
			+ holdouts.successful() + holdouts.previousSuccessful() - (priceFullPolicyPanels ? 0 : policySavings[0]) - lawSavings;
		final long terminal = outsideHistory + pvpPreparations[1] + history.cappedJobsToTerminal() + policyRecovery[0] + factorFit.recovery()
			+ holdouts.capped() + holdouts.previousCapped();
		final Path pending = output.resolve("summary.pending.tsv");
		try (var out = writer(pending))
		{
			row(out, VERSION);
			row(out, "nativePlan", args[3], field(initial, "compiler"), AcademyInitialEvidence072.fitScope(initial, args[3]));
			row(out, "costEvaluator", AcademyCampaign.trainerPin());
			row(out, "sourceWave", args[5]);
			row(out, "index", index);
			row(out, "scope", field(initial, "scope"));
			row(out, "acceptedActualClosures", field(initial, "acceptedActualClosures"));
			row(out, "independentOriginalBlind", field(initial, "independentOriginalBlind"));
			row(out, "modelInputsToEvaluate", field(initial, "modelInputsToEvaluate"));
			row(out, "nativeOrders", cohortWorks, holdouts.successful(), legacyFixtureDeficits, reserve, rollShortage[0], rollShortage[1]);
			row(out, "originalHoldoutOrdinaryStages", holdouts.successful(), holdouts.capped(), "FIT_QUALIFICATION_BLIND");
			row(out, "originalHoldoutPreviousComparison", holdouts.previousSuccessful(), holdouts.previousCapped(), "RESERVED_FOR_CUMULATIVE_BASELINE");
			row(out, "policyRecoveryArmsAndSceneSeconds", policyRecovery[0], policyRecovery[1]);
			if (factorFit.main() > 0 || factorFit.recovery() > 0)
			{ row(out, "stockRoleAdditionalFitArms", factorFit.main(), factorFit.recovery(), "SAME_NATIVE_CONTROL_PER_MATCHED_BLOCK"); }
			row(out, "pvpFitPreparations", pvpPreparations[0], pvpPreparations[1], "ONE_SCENE_PER_DISTINCT_PROSPECTIVE_FRAME");
			if (witnessesFirst)
			{
				row(out, "successfulPolicyArmsAndSceneSecondsAvoided", priceFullPolicyPanels ? 0 : policySavings[0],
					priceFullPolicyPanels ? 0 : policySavings[1],
					priceFullPolicyPanels ? "FULL_PANELS_PRICED_FOR_EQUIVALENCE" : "FIXED_GATE_REACHED_AND_NAMED_WITNESSES_MATCH");
				if (priceFullPolicyPanels)
				{ row(out, "possibleDirectionalPrefixSavings", policySavings[0], policySavings[1]); }
			}
			for (var stage : AcademyInitialCurriculum072.Stage.values())
			{
				final var cost = agenda.lawSchedule().get(stage);
				if (cost == null) { continue; }
				row(out, "observedLawSuccessfulMainArms", stage, cost.reserved(), cost.oldPrefix(), cost.newPrefix(),
					"JOINT_IF_RESERVED_OBSERVATIONS_AND_WITNESSES_SUCCEED");
				row(out, "observedLawSuccessfulMainSceneSeconds", stage, cost.reservedSceneSeconds(), cost.oldSceneSeconds(), cost.newSceneSeconds());
			}
			if (!lawDomains.isEmpty())
			{
				row(out, "successfulObservedLawArmsAvoided", lawSavings,
					"EXCLUDES_ORDERS_STILL_NEEDED_BY_OTHER_OBLIGATIONS;ALL_PHASE_RESERVES_REMAIN_AVAILABLE");
			}
			history.summarize(out);
			row(out, "historicalFullReplayComparator", oldHistoryComparator);
			row(out, "phaseAwareConditionalInitialJobs", successful, terminal);
			final double jobsPerDay = 24d * rate[0] * rate[1] / 100d;
			row(out, "phaseAwareConditionalDaysAtHistoricalRate", successful / jobsPerDay, terminal / jobsPerDay);
			final long sharedTerminal = terminal - history.sharedAttemptCapReduction();
			require(sharedTerminal >= successful, "shared current phase cap does not consume successful-path or later phase reservations");
			row(out, "sharedCurrentPhaseConditionalInitialJobs", successful, sharedTerminal);
			row(out, "sharedCurrentPhaseConditionalDaysAtHistoricalRate", successful / jobsPerDay, sharedTerminal / jobsPerDay);
			final long familyFirstSuccess = successful - history.policyFirstSuccess();
			final long familyFirstTerminal = sharedTerminal - history.policyFirstCap();
			require(familyFirstSuccess >= 0 && familyFirstTerminal >= familyFirstSuccess, "exact FIT fallback is included once");
			row(out, "policyFirstConditionalInitialJobs", familyFirstSuccess, familyFirstTerminal);
			row(out, "policyFirstConditionalDaysAtHistoricalRate", familyFirstSuccess / jobsPerDay, familyFirstTerminal / jobsPerDay);
			if (!deferred.isEmpty())
			{
				var separate = new DeferredCost(0, 0, 0);
				for (var entry : deferred.entrySet())
				{
					final var cost = entry.getValue();
					row(out, "deferredExecutorConditionalArms", entry.getKey(), cost.panels(), cost.phaseMinimum(),
						cost.withExtraWitnesses(), 2 * cost.withExtraWitnesses());
					separate = separate.plus(cost);
				}
				row(out, "deferredExecutorAssumption", "IF_ALL_EXECUTORS_AND_PHASE_FIXTURES_BECOME_AVAILABLE",
					"NO_SHARED_OBSERVATIONS", "ONE_EXTRA_ATTEMPT_PER_NAMED_CONDITION_IN_EACH_PHASE", "SECOND_ATTEMPT_SCENARIO_NOT_A_CAP");
				row(out, "conditionalIncludingDeferredExecutorScenario", successful + separate.phaseMinimum(),
					sharedTerminal + 2 * separate.withExtraWitnesses());
			}
			row(out, "phaseAwareTerms", "NEW_RESERVATIONS_PLUS_KNOWN_GAP_SLOTS_PLUS_RETAINED_HISTORY",
				"TERMINAL_SCENARIO_INCLUDES_ALL_DECLARED_POLICY_RECOVERY_AND_ORIGINAL_HOLDOUT_ATTEMPT_CAPS",
				"UNPRICED:REFUSALS_OUTSIDE_DECLARED_RESERVES,NEW_COMPONENTS,REOPENS,OPEN_WITHOUT_CHECKPOINT,UNAVAILABLE_ROUTES");
			row(out, "rateAssumption", field(initial, "rateAssumption"));
			row(out, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(out, "verifiedRows", 0);
			row(out, "fileSha256", FILE, digest(output.resolve(FILE)));
			row(out, "fileSha256", SCENES, digest(output.resolve(SCENES)));
			row(out, "fileSha256", ROUTING, digest(output.resolve(ROUTING)));
		}
		require(digest(programme.resolve("index.tsv")).equals(index) && digest(plan.resolve("summary.tsv")).equals(args[3]),
			"same accepted boundary and native plan when publishing the workload estimate");
		Files.move(pending, output.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
	}

	private static HoldoutWork originalHoldoutWork(Path table) throws IOException
	{
		final var drivers = new HashSet<String>();
		final var fit = new HashSet<String>();
		final var blind = new HashSet<String>();
		long minimum = 0, maximum = 0;
		try (var in = reader(table))
		{
			header(in, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 4, "original holdout reservation columns");
				final var objective = AcademyObjectivePlan.decode(fields[0]);
				final int jobs = AcademyAdaptivePlanner.eligibleJobsPerStage(objective.product());
				require(drivers.add(fields[0]) && fields[1].equals(objective.fixturePin())
					&& !objective.blindFixturePin().isEmpty() && fields[2].equals(objective.blindFixturePin())
					&& blind.add(fields[2]) && fields[3].equals(Integer.toString(jobs)), "exact original holdout identity and sample size");
				fit.add(fields[1]);
				minimum += jobs;
				maximum += AcademyAdaptivePlanner.maximumJobsPerStage(objective.product());
			}
		}
		require(drivers.size() == AcademyProgram070.HOLDOUT_COUNT && java.util.Collections.disjoint(fit, blind),
			"all original holdouts remain distinct from fitting fixtures");
		final int ordinaryStages = Stage.values().length;
		return new HoldoutWork(ordinaryStages * minimum, ordinaryStages * maximum, minimum, maximum);
	}

	private static long[] pvpPreparations(Path plan, List<String> initial) throws IOException
	{
		final var frames = new HashSet<String>();
		try (var in = reader(table(plan, initial, "initial-orders.tsv")))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed physical agenda columns");
			for (String line; (line = in.readLine()) != null;)
			{
				if (!line.startsWith("FIT\tPVP_COMPARISON\t")) { continue; }
				final var f = line.split("\t", -1);
				require(f.length == 9, "sealed PvP opening reservation");
				frames.add(f[2] + "\n" + f[3]);
			}
		}
		final long primary = frames.size();
		final String recovery = AcademyInitialCurriculum072.POLICY_RECOVERY;
		if (initial.stream().anyMatch(line -> line.startsWith("fileSha256\t" + recovery + "\t")))
		{
			addPvpPreparationFrames(table(plan, initial, recovery), frames);
		}
		if (AcademyInitialCurriculum072.projectedPolicyRecovery(initial))
		{
			addPvpPreparationFrames(table(plan, initial, AcademyInitialCurriculum072.POLICY_WITNESS_RETRIES), frames);
		}
		return new long[] { primary, frames.size() };
	}

	private static void addPvpPreparationFrames(Path file, Set<String> frames) throws IOException
	{
		try (var in = reader(file))
		{
			header(in, AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS.length, "sealed policy reserve");
				if (f[1].equals("FIT") && f[2].equals("PVP_COMPARISON")) { frames.add(f[3] + "\n" + f[4]); }
			}
		}
	}

	private static Map<String, DeferredCost> deferredCost(Path plan, List<String> manifest) throws IOException
	{
		final String file = "initial-executor-dependencies.tsv";
		if (manifest.stream().noneMatch(line -> line.startsWith("fileSha256\t" + file + "\t"))) { return Map.of(); }
		final var totals = pair(manifest, "nativeDependenciesAwaitingExecutor", 3);
		final var panels = new HashMap<String, DeferredPanel>();
		final var drivers = new HashSet<String>();
		final var edges = new HashSet<String>();
		try (var in = reader(table(plan, manifest, file)))
		{
			header(in, "driver", "fixture", "originalStage", "deferredUnit", "work", "contract", "minimumPerPhase", "armsPerScene",
				"strata", "requiresExecutorUnits");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 10 && f[3].matches("[a-f0-9]{64}") && !f[9].isEmpty() && edges.add(f[0] + "\n" + f[3]),
					"unique dependency preserved for the original driver");
				final int minimum = Integer.parseInt(f[6]), arms = Integer.parseInt(f[7]);
				require(minimum > 0 && arms > 0, "a deferred panel retains its sample and actual arm count");
				final var panel = panels.computeIfAbsent(f[3], unused -> new DeferredPanel(f[4], f[5], minimum, arms, new HashSet<>()));
				require(panel.work().equals(f[4]) && panel.contract().equals(f[5]) && panel.minimum() == minimum && panel.arms() == arms,
					"one fixed cost basis per deferred proof panel");
				if (!f[8].isEmpty()) { panel.strata().addAll(List.of(f[8].split(",", -1))); }
				drivers.add(f[0]);
			}
		}
		require(edges.size() == totals[0] && panels.size() == totals[1] && drivers.size() == number(manifest, "driversWithUnavailableExecutors"),
			"full sealed executor backlog");
		final var costs = new TreeMap<String, DeferredCost>();
		for (var panel : panels.values())
		{
			final long phaseArms = (long) AcademyInitialCurriculum072.Stage.values().length * panel.arms();
			costs.merge(panel.work(), new DeferredCost(1, phaseArms * panel.minimum(),
				phaseArms * (panel.minimum() + panel.strata().size())), DeferredCost::plus);
		}
		return costs;
	}

	private static long[] policyRecovery(Path plan, List<String> manifest) throws IOException
	{
		final String file = AcademyInitialCurriculum072.POLICY_RECOVERY;
		if (manifest.stream().noneMatch(line -> line.startsWith("fileSha256\t" + file + "\t"))) { return new long[2]; }
		final var totals = pair(manifest, "policyRecoveryArmsAndSceneSeconds", 2);
		final var durations = new HashMap<String, List<Integer>>();
		readPolicyReserveDurations(table(plan, manifest, file), durations, false, false);
		final var caps = new HashMap<String, Integer>();
		durations.forEach((panel, values) -> caps.put(panel, values.size()));
		if (AcademyInitialCurriculum072.sharedPolicyRecovery(manifest))
		{
			readPolicyReserveDurations(table(plan, manifest, AcademyInitialCurriculum072.POLICY_WITNESS_RETRIES), durations, true,
				AcademyInitialCurriculum072.projectedPolicyRecovery(manifest));
		}
		final long arms = 2L * caps.values().stream().mapToLong(Integer::intValue).sum();
		final long seconds = caps.entrySet().stream().mapToLong(panel ->
			AcademyInitialCurriculum072.policyReserveSeconds(panel.getValue(), durations.get(panel.getKey()))).sum();
		require(arms == totals[0] && seconds == totals[1], "policy recovery cost reproduces the sealed work");
		return totals;
	}

	private static void readPolicyReserveDurations(Path file, Map<String, List<Integer>> durations, boolean retry, boolean projected) throws IOException
	{
		try (var in = reader(file))
		{
			header(in, AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS);
			for (String row; (row = in.readLine()) != null;)
			{
				final var fields = row.split("\t", -1);
				require(fields.length == AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS.length, "costed policy recovery reservation");
				final int duration = Integer.parseInt(fields[7]);
				require(duration > 0 && duration <= 600, "bounded recovery scene duration");
				final var key = fields[0] + "\t" + fields[1];
				require(!retry || durations.containsKey(key) && (fields[2].equals("POLICY_EPISODE") && fields[4].equals(fields[8])
					|| projected && (fields[2].equals("COMPARISON") || fields[2].equals("PVP_COMPARISON")) && fields[8].matches("[a-f0-9]{64}")),
					"a witness recovery draws on an existing phase budget");
				durations.computeIfAbsent(key, unused -> new ArrayList<>()).add(duration);
			}
		}
	}

	static Map<String, List<String>> historyDrivers(Path members, Set<String> pairedPolicies) throws IOException
	{
		final var drivers = new HashMap<String, List<String>>();
		try (var in = reader(members))
		{
			header(in, "driver", "fixture", "legacyWork", "initialWork", "modelRules", "stockRanks", "proofUnits", "courseCredit");
			int count = 0;
			for (String line; (line = in.readLine()) != null;)
			{
				final var entry = line.split("\t", -1);
				require(entry.length == 8 && entry[7].equals("NONE"), "initial work is not verified evidence");
				count++;
				if (!entry[2].equals("PRESERVE_NATIVE_HISTORY")) { continue; }
				final var units = List.of(entry[6].split(",", -1));
				final boolean policy = entry[3].equals("TACTICAL_POLICY") && pairedPolicies.containsAll(units);
				require(drivers.putIfAbsent(entry[0], policy ? units : List.of()) == null, "one protected history entry per original driver");
			}
			require(count == AcademyProgram070.DRIVER_COUNT, "whole initial curriculum");
		}
		return drivers;
	}

	private static long number(List<String> manifest, String key) throws IOException
	{
		final long value = Long.parseLong(field(manifest, key));
		require(value >= 0, "nonnegative " + key);
		return value;
	}

	private static long[] pair(List<String> manifest, String key, int columns) throws IOException
	{
		final var fields = field(manifest, key).split("\t", -1);
		require(fields.length == columns, "exact budget columns for " + key);
		final var parsed = new long[] { Long.parseLong(fields[0]), Long.parseLong(fields[1]) };
		require(parsed[0] >= 0 && parsed[1] >= 0, "nonnegative " + key);
		return parsed;
	}

	static Demand demand(Objective objective, AcademyContinuation.State state) throws IOException
	{
		final var lines = state.data().lines().iterator();
		final var fields = lines.next().split("\t", -1);
		require(fields.length == 12 && !state.terminal(), "unfinished accepted trial state");
		final var phase = state.phase();
		final int attempts = Integer.parseInt(fields[6]);
		final int attemptLimit = AcademyAdaptivePlanner.discoveryAttemptLimit();
		final int eligibleJobsPerStage = AcademyAdaptivePlanner.eligibleJobsPerStage(objective.product());
		final int arms = objective.product() == AcademyKnowledge.Product.EFFECT ? 1 : 2;
		final int sample = eligibleJobsPerStage / arms;
		require(attempts >= 0 && attempts <= attemptLimit && (fields[11].equals("false") || fields[11].equals("true")),
			"exact accepted attempt count");

		final boolean discovery = objective.component() && objective.selector().isEmpty();
		require(!discovery || phase == Phase.FIT, "discovery does not start a qualification cycle");
		final var samples = new HashMap<String, Integer>();
		while (lines.hasNext())
		{
			final var item = lines.next().split("\t", -1);
			if (!item[0].equals("sample")) { continue; }
			require(item.length == 3 && !item[1].isEmpty() && samples.merge(item[1], 1, Integer::sum) < sample, "incomplete accepted sample");
		}
		final int eligible = phase == Phase.FIT ? samples.values().stream().mapToInt(Integer::intValue).max().orElse(0)
			: samples.getOrDefault(fields[2], 0);
		final int needed = discovery ? 1 : sample - eligible;
		final int remaining = attemptLimit - attempts;
		final boolean reachable = needed <= remaining;
		final int later = discovery ? 0 : switch (phase)
		{
			case FIT -> 2;
			case QUALIFICATION -> 1;
			default -> 0;
		};
		// The previous-model comparison is conditional on an incumbent. Reserve it when the stored baseline can supply one.
		final int optional = !state.baseline().equals(AcademyContinuation.EMPTY) && !discovery
			&& phase != Phase.PREVIOUS_EFFECT && phase != Phase.PREVIOUS_CHOICE ? 1 : 0;
		return new Demand(phase, attempts, eligible, reachable ? arms * needed + later * eligibleJobsPerStage : 0,
			arms * (remaining + (reachable ? (later + optional) * attemptLimit : 0)), reachable);
	}

	static Work write(Path program, String index, Path wave, List<String> source, Map<String, List<String>> drivers, Path output) throws IOException
	{
		return write(program, index, wave, source, drivers, output, false);
	}

	static Work successor(Path program, String index, Map<String, List<String>> drivers, Path output) throws IOException
	{
		// Every head comes from the successor. No first order from the previous wave may advance it.
		return write(program, index, null, List.of(), drivers, output, true);
	}

	private static Work write(Path program, String index, Path wave, List<String> source, Map<String, List<String>> drivers, Path output,
		boolean successor) throws IOException
	{
		final var trials = new TreeMap<>(AcademyProgram070.historicalTrialsAt(program, index, drivers.keySet()));
		final var enrolled = new HashSet<String>();
		for (String trial : trials.keySet()) { enrolled.add(AcademyProgram070.driver(trial)); }
		require(enrolled.equals(drivers.keySet()), "every protected historical driver still has accepted provenance");
		final var enqueued = successor ? Map.<String, Integer>of() : firstOrders(wave, source, trials);
		final var componentHeads = new TreeMap<String, List<Retained>>();
		int active = 0, missing = 0, terminal = 0, impossible = 0, policyFirst = 0;
		long successful = 0, capped = 0, policySuccess = 0, policyCap = 0;
		try (var out = writer(output.resolve(FILE)); var routing = writer(output.resolve(ROUTING)))
		{
			row(out, "driver", "trial", "legacyState", "acceptedProof", "phase", "baseline", "binding", "attemptsInPhase",
				"eligibleForCurrentFeature", "minimumReachableByCount", "unsharedSuccessfulJobs", "unsharedJobCapToTerminal",
				"sourceWaveFirstOrders", "originalEvaluatorRoute");
			row(routing, ROUTING_VERSION, index, "NO_COURSE_CREDIT");
			row(routing, (Object[]) ROUTING_COLUMNS);
			for (var entry : trials.entrySet())
			{
				final String id = entry.getKey(), driver = AcademyProgram070.driver(id);
				final var trial = entry.getValue();
				final var state = trial.active();
				if (state == null)
				{
					if (trial.open()) { missing++; }
					else { terminal++; }
					row(out, driver, id, trial.state(), trial.proof(), "-", "-", "-", "-", "-", "-", "-", "-", "-",
						trial.open() ? "LEGACY_OPEN_WITHOUT_CHECKPOINT" : "RETAIN_TERMINAL_EVIDENCE");
					row(routing, driver, id, trial.proof(), "-", trial.open() ? "LEGACY_OPEN_WITHOUT_CHECKPOINT" : "RETAIN_TERMINAL_EVIDENCE",
						"-", 0, 0);
					continue;
				}
				active++;
				final var objective = AcademyObjectivePlan.decode(id);
				require(objective.blindFixturePin().isEmpty(), "protected original BLIND is priced separately");
				final var demand = demand(objective, state);
				final int first = enqueued.getOrDefault(id, 0);
				final var policies = drivers.get(driver);
				final boolean familyFirst = !objective.component() && demand.phase() == Phase.FIT && first == 0 && !policies.isEmpty();
				if (familyFirst)
				{
					policyFirst++;
					policySuccess += demand.successfulJobs();
					policyCap += demand.cappedJobsToTerminal();
				}
				if (!demand.currentMinimumReachable()) { impossible++; }
				successful += demand.successfulJobs();
				capped += demand.cappedJobsToTerminal();
				if (objective.component() && !objective.fixturePin().isEmpty() && !objective.transfersMp() && state.hasBaseline())
				{
					componentHeads.computeIfAbsent(driver, unused -> new ArrayList<>())
						.add(new Retained(id, AcademySemantic071.componentScene(objective), state, demand.attempts()));
				}
				row(out, driver, id, trial.state(), trial.proof(), demand.phase(), state.baseline(), state.binding(), demand.attempts(),
					demand.eligibleForCurrentFeature(), demand.currentMinimumReachable(), demand.successfulJobs(), demand.cappedJobsToTerminal(),
					first, "EXACT_ACCEPTED_CONTINUATION");
				row(routing, driver, id, trial.proof(), demand.phase(), familyFirst ? POLICY_FIRST : "EXACT_CONTINUATION",
					familyFirst ? String.join(",", policies) : "-", demand.successfulJobs(), demand.cappedJobsToTerminal());
			}
		}
		// Original independent holdouts own their records and cannot be absorbed by this work inventory.
		if (!successor) { require(active <= Integer.parseInt(field(source, "retainedPartial")), "accepted continuation count within the source wave"); }
		return new Work(trials.size(), active, missing, enqueued.values().stream().mapToInt(Integer::intValue).sum(),
			successful, capped, impossible, terminal, sharedAttemptCap(program, index, componentHeads, output.resolve(SCENES)),
			policyFirst, policySuccess, policyCap);
	}

	private static long sharedAttemptCap(Path program, String index, Map<String, List<Retained>> components, Path output)
		throws IOException
	{
		final var candidates = new TreeMap<String, Map<Cohort, List<Retained>>>();
		final var boundary = AcademyProgram070.visitDriverRecipes(program,
			parent -> components.getOrDefault(parent.id(), List.of()).size() > 1, (parent, recipe) ->
			{
				if (recipe == null || recipe.holdout() || !parent.matchesFixture(recipe)
					|| !Job.fixturePin(recipe).equals(parent.fixturePin())) { return; }
				final var groups = new java.util.LinkedHashMap<Cohort, List<Retained>>();
				for (var head : components.get(parent.id()))
				{
					final var state = head.state();
					final var fields = state.data().lines().findFirst().orElseThrow().split("\t", -1);
					final int level = Integer.parseInt(fields[9]);
					if (fields[11].equals("true") || level > 0 && (level != recipe.level() || !fields[10].equals(recipe.loadout())))
					{ continue; }
					groups.computeIfAbsent(new Cohort(head.scene(), state.phase(), state.baseline(), state.binding()),
						unused -> new ArrayList<>()).add(head);
				}
				candidates.put(parent.id(), groups);
			});
		require(boundary.index().equals(index), "cohort cap uses the original accepted fixture and checkpoint");
		long reduction = 0;
		try (var out = writer(output))
		{
			row(out, "driver", "fixture", "phase", "baseline", "binding", "exactTrialHeads", "unsharedCurrentAttemptCap",
				"sharedCurrentAttemptCap", "nativeCourseCredit");
			for (var entry : candidates.entrySet())
			{
				for (var group : entry.getValue().entrySet())
				{
					final var key = group.getKey();
					final var cohort = group.getValue();
					if (cohort.size() < 2 || conflictingFrozenRows(cohort)) { continue; }
					final int limit = AcademyAdaptivePlanner.discoveryAttemptLimit();
					final int individual = cohort.stream().mapToInt(head -> limit - head.attempts()).sum();
					final int shared = cohort.stream().mapToInt(head -> limit - head.attempts()).max().orElseThrow();
					// The planner advances every same-phase cohort member on every attempt, including refusals.
					// When a member advances, later work remains individually budgeted.
					reduction += individual - shared;
					row(out, entry.getKey(), AcademyObjectivePlan.decode(entry.getKey()).fixturePin(), key.phase(), key.baseline(),
						key.binding(), String.join(",", cohort.stream().map(Retained::id).toList()), individual, shared, "NONE");
				}
			}
		}
		return reduction;
	}

	private static boolean conflictingFrozenRows(List<Retained> cohort)
	{
		final var fixed = new HashMap<String, String>();
		for (var head : cohort)
		{
			final var fields = head.state().data().lines().findFirst().orElseThrow().split("\t", -1);
			if (fields[3].isEmpty()) { continue; }
			final String previous = fixed.putIfAbsent(fields[2], fields[3]);
			if (previous != null && !previous.equals(fields[3])) { return true; }
		}
		return false;
	}

	private static Map<String, Integer> firstOrders(Path wave, List<String> source, Map<String, AcademyProgram070.Trial> trials) throws IOException
	{
		final var counts = new HashMap<String, Integer>();
		int total = 0;
		try (var in = reader(table(wave, source, "native-orders.tsv")))
		{
			header(in, "shard", "job", "driver", "phase", "initialState", "rankInputs", "rankLaws", "nativeCourseCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "exact native wave order schema");
				if (!f[4].equals("CONTINUATION")) { continue; }
				total++;
				final var trial = trials.get(f[2]);
				if (trial == null) { continue; }
				final var job = Job.decode(AcademyContinuation.unfield(f[1]));
				require(trial.active() != null && job.objectiveId().equals(f[2]) && job.phase() == trial.active().phase()
					&& f[3].equals(job.phase().name()) && f[5].equals("-") && f[6].equals("-") && f[7].equals("NONE"),
					"same accepted state and phase as the first scheduled legacy work");
				counts.merge(f[2], 1, Integer::sum);
			}
		}
		require(total == Integer.parseInt(field(source, "scheduledPartial")), "complete first orders for the exact pinned source wave");
		return counts;
	}

	private AcademyInitialContinuations072() { }
}
