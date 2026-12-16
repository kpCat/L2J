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
import java.io.OutputStreamWriter;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Work;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** The family curriculum uses the existing native episodes and result codec. */
public final class AcademyInitialCurriculumFit072 extends AcademyFamilyScheduler072
{
	private AcademyInitialCurriculumFit072() { }

	public static void main(String[] args) { AcademyFamilyScheduler072.main(args); }
}

// A separate entry point lets an admitted trainer provide all native classes unchanged.
class AcademyFamilyScheduler072
{
	private static AcademyFamilyPool072 pool;
	static final String SCHEMA = "ACADEMY_INITIAL_CURRICULUM_FIT/2";
	static final String RECIPES = "initial-recipes.tsv.gz";
	private static final String[] RECIPE_COLUMNS = { "driver", "stage", "executions", "originalRecipeJob" };
	private static final String POLICY = "ACADEMY_INITIAL_POLICY_FIT/2";
	private static final String MECHANICAL_ADMISSION = "ACADEMY_INITIAL_MECHANICAL_ADMISSION/2";
	private static final String STOCK_ROLL = "ACADEMY_INITIAL_STOCK_ROLL/1";
	private static final String CALLBACK_ORDER = "ACADEMY_INITIAL_CALLBACK_ORDER/1";
	private static final String PRIVATE_DISPATCH = "ACADEMY_INITIAL_PRIVATE_DISPATCH/1";
	private static final String PREPARED = "ACADEMY_INITIAL_PVP_PREPARED/1";
	private static final String PREPARED_RANK = "PREPARED_RANK";
	private static final int POLICY_BLOCKS = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.CHOICE) / 2;
	private static final String MIX_BENCHMARK = "--observe-fit-mix";
	private static final String ADVANCE_MECHANICAL = "--advance-mechanical";
	private static final String ADVANCE_POLICY_FAMILY = "--advance-policy-family";
	private static final String ADVANCE_INITIAL_BATCH = "--advance-initial-batch";
	private static final String READ_INITIAL_BATCH = "--read-initial-batch";
	private static final String ADVANCE_STOCK_RESIDUAL = "--advance-roll-reservations";
	private static final String ADVANCE_ROLL_KERNEL = "--advance-roll-kernel";
	private static final String READ_ROLL_KERNEL = "--read-roll-kernel";
	private static final String ADVANCE_ROLL_BRIDGE = "--advance-roll-bridge";
	private static final String READ_ROLL_BRIDGE = "--read-roll-bridge";
	private static final String ADVANCE_THRESHOLD_BRIDGE = "--advance-threshold-bridge";
	private static final String READ_THRESHOLD_BRIDGE = "--read-threshold-bridge";
	private static final String ADVANCE_CONTINUOUS_APPLICATION = "--advance-continuous-application";
	private static final String READ_CONTINUOUS_APPLICATION = "--read-continuous-application";
	private static final String ADVANCE_ROLL_FRONTIER = "--advance-roll-frontier";
	private static final String READ_ROLL_FRONTIER = "--read-roll-frontier";
	private static final String READ_THRESHOLD_FRONTIER = "--read-threshold-frontier";
	private static final String READ_REDUCED_FIT = "--read-reduced-fit";
	private static final String OBSERVE_REDUCED_FIT = "--observe-reduced-fit";
	private static final String READ_MECHANICAL_FRONTIER = "--read-mechanical-frontier";
	private static final String ROLL_BRIDGE = "ACADEMY_STOCK_ROLL_APPLICATION/1";
	private static final String LEGACY_ROLL_KERNEL = "ACADEMY_STOCK_ROLL_KERNEL/2";
	private static final String ROLL_KERNEL = "ACADEMY_STOCK_ROLL_KERNEL/3";

	record Order(Stage stage, Execution execution, Objective objective, String fixture, int replicate, long seed, int seconds, String units) { }
	private record Block(Order order, Recipe recipe, String preparedInitial, AcademyNativeWorkWave072.RankOrder preparedRank, RolePolicy stockChallenger)
	{
		Block(Order order, Recipe recipe, String preparedInitial) { this(order, recipe, preparedInitial, null); }
		Block(Order order, Recipe recipe, String preparedInitial, AcademyNativeWorkWave072.RankOrder preparedRank)
		{ this(order, recipe, preparedInitial, preparedRank, RolePolicy.COMBINED); }

		Block withChallenger(RolePolicy role) { return new Block(order, recipe, preparedInitial, preparedRank, role); }

		String stockChallengerSchema()
		{
			return switch (stockChallenger)
			{
				case COMBINED -> "-";
				case CONTEXTUAL -> AcademyInitialCurriculum072.CONTEXTUAL_STOCK_POLICY;
				default -> AcademyStockRoleIntervention072.tag(stockChallenger);
			};
		}

		Job job(boolean first)
		{
			final var stage = switch (order.stage())
			{
				case FIT -> Phase.FIT;
				case QUALIFICATION -> Phase.QUALIFICATION;
				case BLIND -> order.execution().arms() == 1 ? Phase.BLIND_EFFECT : Phase.BLIND_CHOICE;
			};
			return new Job(0, 0, order.replicate(), order.execution().arms() == 2 && first,
				Job.schedule(recipe, order.seed(), order.seconds(), stage != Phase.FIT, false), stage, order.objective().id());
		}

		boolean stockFirst() { return (order.seed() & 1) == 0; }
	}

	private record Prepared(String original, Block block, String outcome, String pin) { }
	private record WorkBlocks(List<Block> primary, Map<String, Block> reserve, int ordinaryCount, Map<String, Set<String>> alternatives,
		Map<Long, String> witnessRecovery, int recoveryLimit)
	{
		WorkBlocks(List<Block> primary, Map<String, Block> reserve) { this(primary, reserve, primary.size(), Map.of(), Map.of(), 0); }

		String requiredWitness(Block block) { return witnessRecovery.get(block.order().seed()); }
		boolean isRecovery(int position) { return position >= ordinaryCount || requiredWitness(primary.get(position)) != null; }
		int reservedPairs() { return ordinaryCount - witnessRecovery.size() + recoveryLimit; }
	}
	private record PolicyRecovery(List<Order> orders, Map<String, Set<String>> alternatives, Map<String, Order> witnessRetries) { }

	public static void main(String[] args)
	{
		final boolean nativeRun = args.length > 0 && List.of("--observe-fit", MIX_BENCHMARK, ADVANCE_MECHANICAL, ADVANCE_POLICY_FAMILY, ADVANCE_INITIAL_BATCH, ADVANCE_STOCK_RESIDUAL,
			ADVANCE_ROLL_KERNEL, ADVANCE_ROLL_BRIDGE, ADVANCE_THRESHOLD_BRIDGE, ADVANCE_ROLL_FRONTIER, ADVANCE_CONTINUOUS_APPLICATION,
			"--prepare-pvp-fit", "--observe-prepared-fit", OBSERVE_REDUCED_FIT,
			"--observe-qualification", "--observe-admitted-qualification", "--observe-policy-blind", "--advance-policy-fit", "--advance-policy-qualification",
			"--advance-policy-blind", "--observe-numeric-impact-fit", "--observe-numeric-impact-qualification", "--observe-numeric-impact-blind",
			"--advance-numeric-impact-fit", "--advance-numeric-impact-qualification", "--advance-numeric-impact-blind").contains(args[0]);
		int exit = 1;
		try
		{
			run(args, nativeRun);
			ThreadPool.shutdown();
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure)
		{
			failure.printStackTrace(System.err);
		}
		System.exit(exit);
	}

	private static void run(String[] inputArgs, boolean nativeRun) throws Exception
	{
		final int curriculumOffset = inputArgs.length - 4;
		final boolean curriculum = curriculumOffset > 0 && inputArgs[curriculumOffset].equals("--warm-family-curriculum");
		final int warmOffset = curriculum ? curriculumOffset : inputArgs.length - 2;
		final boolean sweep = curriculum || warmOffset > 0 && inputArgs[warmOffset].equals("--warm-sweep");
		final boolean warm = sweep || warmOffset > 0 && inputArgs[warmOffset].equals("--warm-pages");
		final int warmPages = sweep ? Integer.MAX_VALUE : warm ? Integer.parseInt(inputArgs[warmOffset + 1]) : 1;
		final int sweepBudget = sweep ? Integer.parseInt(inputArgs[warmOffset + 1]) : 0;
		final int phaseEnd = warm ? warmOffset : inputArgs.length;
		final int phaseOffset = phaseEnd - 2;
		final boolean lawOnlySweep = phaseOffset > 0 && inputArgs[phaseOffset].equals("--observed-law-phase");
		final boolean primitiveSweep = phaseOffset > 0 && inputArgs[phaseOffset].equals("--primitive-phase");
		final boolean observedSweep = lawOnlySweep || primitiveSweep;
		final Stage observedPhase = observedSweep ? Stage.valueOf(inputArgs[phaseOffset + 1]) : null;
		final int argumentEnd = observedSweep ? phaseOffset : phaseEnd;
		final int suffix = argumentEnd - 3;
		final boolean phaseAgenda = suffix > 0 && inputArgs[suffix].equals("--reduced-agenda");
		final boolean retainedFirst = suffix > 0 && inputArgs[suffix].equals("--retained-first");
		final String[] args = phaseAgenda || retainedFirst || observedSweep || warm
			? Arrays.copyOf(inputArgs, phaseAgenda || retainedFirst ? suffix : argumentEnd) : inputArgs;
		final String mode = args.length == 0 ? "" : args[0];
		final boolean benchmark = mode.equals(MIX_BENCHMARK);
		final boolean advanceMechanical = mode.equals(ADVANCE_MECHANICAL);
		final boolean advancePolicy = mode.equals(ADVANCE_POLICY_FAMILY);
		final boolean stockResidual = mode.equals(ADVANCE_STOCK_RESIDUAL);
		final boolean initialBatch = mode.equals(ADVANCE_INITIAL_BATCH) || mode.equals(READ_INITIAL_BATCH) || stockResidual;
		require(!observedSweep || initialBatch, "phase sweep requires the initial family batch");
		final boolean automatic = initialBatch && args.length > 7 && args[7].equals("AUTO");
		require(!retainedFirst || automatic && !observedSweep && !warm, "retained policy work uses the original independent policy panels");
		require(!warm || automatic && nativeRun && mode.equals(ADVANCE_INITIAL_BATCH) && warmPages > 0,
			"warm pages require automatic native advancement with an explicit positive page count");
		require(!sweep || phaseAgenda && sweepBudget > 0,
			"a warm sweep needs a pinned reduced agenda and a positive physical-arm budget");
		require(!curriculum || !observedSweep && Boolean.getBoolean("phantom.academy.basicAudit"),
			"family curriculum controls the phase order and requires native basic observation");
		require(!stockResidual || automatic && phaseAgenda && !observedSweep && !warm,
			"standalone roll reservations require AUTO and the same reduced agenda");
		final boolean rollKernel = mode.equals(ADVANCE_ROLL_KERNEL) || mode.equals(READ_ROLL_KERNEL);
		final boolean thresholdBridge = mode.equals(ADVANCE_THRESHOLD_BRIDGE) || mode.equals(READ_THRESHOLD_BRIDGE);
		final boolean jointApplication = mode.equals(ADVANCE_CONTINUOUS_APPLICATION) || mode.equals(READ_CONTINUOUS_APPLICATION);
		final boolean rollBridge = thresholdBridge || mode.equals(ADVANCE_ROLL_BRIDGE) || mode.equals(READ_ROLL_BRIDGE);
		final boolean thresholdFrontier = mode.equals(READ_THRESHOLD_FRONTIER);
		final boolean rollFrontier = thresholdFrontier || mode.equals(ADVANCE_ROLL_FRONTIER) || mode.equals(READ_ROLL_FRONTIER);
		final boolean stockRoll = rollKernel || rollBridge || rollFrontier || jointApplication;
		final boolean mechanicalFrontier = mode.equals(READ_MECHANICAL_FRONTIER);
		final boolean reducedFit = mode.equals(READ_REDUCED_FIT) || mode.equals(OBSERVE_REDUCED_FIT) || mechanicalFrontier;
		final boolean advanceFamily = advanceMechanical || advancePolicy || stockRoll;
		final long start = benchmark || initialBatch ? System.nanoTime() : 0;
		final long startCpu = benchmark || initialBatch ? cpuMillis() : -1;
		final boolean capabilityProbe = mode.equals("--read-stock-capability-router-fit");
		final boolean routerProbe = capabilityProbe || mode.equals("--read-stock-router-fit");
		final boolean policyFrontier = routerProbe || List.of("--advance-policy-fit", "--advance-policy-qualification", "--advance-policy-blind",
			"--read-policy-frontier-fit", "--read-policy-frontier-qualification", "--read-policy-frontier-blind").contains(mode);
		final boolean rollAssessment = List.of("--fit-stock-roll", "--check-stock-roll-qualification", "--check-stock-roll-blind").contains(mode);
		final boolean compositionAssessment = List.of("--fit-ordered-callbacks", "--check-ordered-callbacks-qualification",
			"--check-ordered-callbacks-blind").contains(mode);
		final boolean privateAssessment = List.of("--fit-private-dispatch", "--check-private-dispatch-qualification",
			"--check-private-dispatch-blind").contains(mode);
		final boolean advanceNumeric = List.of("--advance-numeric-impact-fit", "--advance-numeric-impact-qualification",
			"--advance-numeric-impact-blind").contains(mode);
		final boolean numericImpact = advanceNumeric || List.of("--fit-numeric-impact", "--check-numeric-impact-qualification", "--check-numeric-impact-blind",
			"--observe-numeric-impact-fit", "--observe-numeric-impact-qualification", "--observe-numeric-impact-blind").contains(mode);
		final boolean reuseDispatch = List.of("--read-admitted-qualification", "--read-admitted-blind", "--observe-admitted-qualification").contains(mode);
		final boolean mechanicalAssessment = rollAssessment || compositionAssessment || privateAssessment
			|| List.of("--fit-mechanical-admission", "--check-mechanical-qualification",
			"--check-mechanical-blind").contains(mode);
		final boolean policyAssessment = List.of("--fit-policy", "--check-policy-qualification", "--check-policy-blind").contains(mode);
		final boolean assessment = mechanicalAssessment || policyAssessment || numericImpact && !nativeRun;
		final Stage stage = switch (mode)
		{
			case "--read-qualification", "--observe-qualification", "--check-policy-qualification", "--check-mechanical-qualification",
				"--check-stock-roll-qualification", "--check-ordered-callbacks-qualification", "--check-private-dispatch-qualification",
				"--read-admitted-qualification", "--observe-admitted-qualification", "--advance-policy-qualification", "--read-policy-frontier-qualification",
				"--check-numeric-impact-qualification", "--observe-numeric-impact-qualification", "--advance-numeric-impact-qualification" -> Stage.QUALIFICATION;
			case "--read-policy-blind", "--observe-policy-blind", "--check-policy-blind", "--check-mechanical-blind", "--check-stock-roll-blind",
				"--check-ordered-callbacks-blind", "--check-private-dispatch-blind", "--read-admitted-blind", "--advance-policy-blind",
				"--read-policy-frontier-blind", "--check-numeric-impact-blind", "--observe-numeric-impact-blind",
				"--advance-numeric-impact-blind" -> Stage.BLIND;
			default -> Stage.FIT;
		};
		final boolean postFit = stage != Stage.FIT;
		require(!phaseAgenda || !numericImpact && !stockRoll && !reducedFit
			&& (benchmark || postFit || policyFrontier || mechanicalAssessment || policyAssessment || advanceMechanical || advancePolicy || initialBatch),
			"only frozen phase routes may use a reduced agenda");
		final boolean preparation = args.length > 0 && args[0].equals("--prepare-pvp-fit");
		final boolean preparedRun = args.length > 0 && args[0].equals("--observe-prepared-fit");
		final boolean externalKernelReader = rollBridge && !thresholdBridge || rollFrontier && !thresholdFrontier;
		final int priorOffset = externalKernelReader ? 12 : 11;
		final boolean retainKernelFit = stockRoll && !thresholdBridge && !thresholdFrontier && !jointApplication && args.length == priorOffset + 2;
		require((jointApplication ? args.length >= 11 && args.length <= 33 && (args.length - 11) % 2 == 0
			: args.length == (stage == Stage.BLIND ? 15 : postFit || reducedFit ? 13 : priorOffset + (retainKernelFit ? 2 : 0)))
			&& (nativeRun || assessment || postFit || policyFrontier || stockRoll || reducedFit || mode.equals("--read-fit") || initialBatch)
			&& (initialBatch ? automatic || args[7].matches("[a-f0-9]{64}(?:,[a-f0-9]{64}){0,15}")
				: jointApplication ? args[7].matches("[op]") : args[7].equals("ALL") || args[7].matches("[a-f0-9]{64}"))
			&& args[10].matches("[a-z][a-z0-9-]{0,39}"),
			"<initial work route> <owned run> <initial plan> <plan SHA> <programme> <Geo>"
				+ " <exact reader SHA> <unit or ALL for FIT> <offset> <limit> <output> [<frozen FIT assessment> <FIT SHA>] [<QUAL assessment> <QUAL SHA>]"
				+ " [<exact kernel reader SHA for bridge, comma-separated issued reader SHAs for frontier>]"
				+ " [<previous roll kernel plan> <plan SHA> for conditional kernel FIT]"
				+ " [<legacy application replay> <SHA> ... for joint continuous application]"
				+ " [<reduced agenda> <agenda SHA> for reduced FIT]"
				+ " [--reduced-agenda <agenda> <agenda SHA> for frozen phases]"
				+ " [--observed-law-phase <FIT|QUALIFICATION|BLIND>] [--warm-pages <count> | --warm-sweep <physical arms>]"
				+ " [--warm-family-curriculum <physical arms> <previous boundary or -> <SHA or ->]"
				+ " [--retained-first <continuation cost> <cost SHA> for the retained policy cohort]");
		final String kernelReader = externalKernelReader ? args[11] : "";
		require(!rollBridge || thresholdBridge || kernelReader.matches("[a-f0-9]{64}"), "exact prior kernel evaluator");
		require(!rollFrontier || thresholdFrontier || kernelReader.matches("[a-f0-9]{64}(?:,[a-f0-9]{64}){0,15}"), "exact issued kernel evaluators");
		final int offset = Integer.parseInt(args[8]), limit = Integer.parseInt(args[9]);
		require(!retainedFirst || offset == 0, "retained policy work resumes from sealed observations");
		require(!curriculum || offset == 0, "family curriculum resumes from the sealed boundary instead of a manual cursor");
		require(initialBatch ? (automatic ? offset >= 0 : offset == 0)
			&& (nativeRun ? limit >= (automatic && !stockResidual ? 2 : 1) && limit <= POLICY_BLOCKS : limit == 0)
			: offset >= 0 && limit >= 1 && (assessment
			? offset == 0 && limit == AcademyAdaptivePlanner.discoveryAttemptLimit()
			: limit <= (stockRoll && !thresholdBridge && !jointApplication ? 3 * AcademyInitialRoll072.PANEL : POLICY_BLOCKS)),
			"bounded first-stage batch");
		require(!(policyFrontier || advanceNumeric) || offset == 0, "the adaptive frontier resumes only from sealed observations");
		require(!advanceFamily || args[7].equals("ALL") == rollFrontier && offset == 0, "proof agenda resumes from sealed receipts");
		require(!benchmark || args[7].equals("ALL") && offset == 0 && limit >= Execution.values().length,
			"the mixed benchmark requires a bounded FIT agenda across execution routes");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var plan = AcademyCampaign.plain(Path.of(args[2]));
		final var program = AcademyCampaign.plain(Path.of(args[4]));
		require(plan.startsWith(root) && !plan.equals(root), "owned plan");
		final boolean numericCurriculum = numericImpact && AcademyNumericCurriculum072.matches(plan);
		require(!advanceNumeric || numericCurriculum, "adaptive numerical work requires the independent curriculum and its reserves");
		require(!numericCurriculum || !nativeRun || offset == 0, "native numerical cohorts must observe the fixed sample prefix");
		final var summary = numericCurriculum
			? manifest(plan, args[3], AcademyNumericCurriculum072.SCHEMA) : manifest(plan, args[3], AcademyInitialCurriculum072.SCHEMA);
		final String index = field(summary, "index");
		final String producer = field(summary, "compiler");
		final String fitScope = AcademyInitialEvidence072.fitScope(summary, args[3]);
		final String policyFitScope = AcademyInitialEvidence072.policyFitScope(summary, args[3], fitScope);
		require((assessment || postFit || preparation || preparedRun || stockRoll || reducedFit || policyFrontier && !nativeRun || producer.equals(args[6]))
			&& producer.matches("[a-f0-9]{64}") && AcademyCampaign.trainerPin().equals(args[6])
			&& digest(program.resolve("index.tsv")).equals(index), "exact trainer and accepted input");
		require(!nativeRun || postFit || stockRoll || fitScope.equals(args[3]) || producer.equals(args[6]),
			"reusable FIT observations require the producing trainer");
		require(!mode.equals(OBSERVE_REDUCED_FIT) || producer.equals(args[6]), "reduced native FIT requires the original plan producer");
		require(!phaseAgenda || !nativeRun || producer.equals(args[6]), "reduced native phases require the original plan producer");
		require(!policyFrontier || !nativeRun || producer.equals(args[6]), "adaptive policy execution uses the producing trainer");
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[5]));
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned FIT environment");
		require(field(summary, "environment").equals(String.join("\t", AcademyKnowledge.enginePin(),
			AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "exact FIT environment");
		final var originalOrders = table(plan, summary, "initial-orders.tsv");
		final var orderTable = reducedFit ? reducedOrders(root, args[11], args[12], args[3], summary, originalOrders, args[7])
			: phaseAgenda ? reducedOrders(root, inputArgs[suffix + 1], inputArgs[suffix + 2], args[3], summary, originalOrders,
				initialBatch ? "ALL" : args[7]) : originalOrders;
		if (phaseAgenda)
		{
			System.out.printf("ACADEMY_REDUCED_PHASE_AGENDA/1\t%s\t%s\t%s\t%s%n",
				args[3], inputArgs[suffix + 2], mode, observedPhase == null ? stage : observedPhase);
		}
		final var rollCandidates = stockRoll ? table(plan, summary, AcademyInitialCurriculum072.ROLL_CANDIDATES) : null;
		require(!reducedFit || args[7].equals("ALL"), "read the reduced physical FIT agenda across families");
		require(!args[7].equals("ALL") || mode.equals("--read-fit") || mode.equals("--observe-fit") || reducedFit || benchmark || rollFrontier,
			"only declared agendas may share a batch across proof units");
		final boolean guarded = numericImpact || mechanicalAssessment || advanceFamily && !rollFrontier && !jointApplication || policyFrontier || postFit
			|| mode.equals("--observe-fit") && !args[7].equals("ALL");
		final String reserveTable = AcademyInitialCurriculum072.ADMISSION_RESERVE;
		final var guard = guarded ? mechanicalAdmission(table(plan, summary, "initial-units.tsv"),
			summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + reserveTable + "\t"))
				? table(plan, summary, reserveTable) : null, args[7], index, numericImpact) : null;
		final var expected = rollAssessment ? Work.STOCK_ROLL : compositionAssessment ? Work.COMPOSITION
			: privateAssessment ? Work.PRIVATE_EXECUTOR : Work.APPLICABILITY;
		require((!mechanicalAssessment || guard != null && guard.work() == expected) && (!(policyAssessment || policyFrontier || advancePolicy) || guard == null),
			"use the assessment for the sealed policy or mechanical proof type");
		require(!numericImpact || guard != null && guard.work() == Work.MECHANICAL_LAW
			&& AcademyNumericImpactGate072.supports(guard.contract()), "exact numerical impact family");
		require(!advanceMechanical || guard != null && guard.ready().equals(EnumSet.allOf(Stage.class)),
			"all mechanical phases must have reserved independent inputs");
		require(!stockRoll || rollFrontier || jointApplication
			|| guard != null && guard.work() == Work.STOCK_ROLL && (thresholdBridge || guard.ready().equals(EnumSet.allOf(Stage.class))),
			"the stock kernel requires a sealed roll family with three independent panels");
		// The exact proof concerns the conditional distribution, not an observed result.
		final String exactThreshold = thresholdBridge ? AcademyInitialThreshold072.proof(guard.contract(), AcademyKnowledge.enginePin()) : "";
		require(!reuseDispatch || guard != null && (guard.work() == Work.PRIVATE_EXECUTOR
			|| guard.work() == Work.APPLICABILITY && guard.contract().startsWith("dispatch/")),
			"reuse requires the sealed dispatch proof unit");
		final Set<Long> dispatchSeeds = reuseDispatch
			? dispatchSeeds(table(plan, summary, AcademyInitialCurriculum072.DISPATCH_ORDERS), stage, args[7]) : null;
		final var orders = advanceFamily || initialBatch ? List.<Order>of() : orders(orderTable, index, stage, args[7], offset,
			assessment || policyFrontier || advanceNumeric || benchmark ? Integer.MAX_VALUE : limit, dispatchSeeds);
		if (guard != null)
		{
			require(stockRoll || producer.equals(args[6]), "mechanical admission uses the evaluator frozen by the plan");
			if (!reuseDispatch && !numericImpact) { requireMechanicalOrders(orders); }
			if (numericImpact)
			{
				require(orders.stream().allMatch(order -> order.execution() == Execution.PRIMITIVE) && orders.stream()
					.map(Order::seed).distinct().count() == orders.size(), "independent primitive seeds for numerical impact");
			}
			if (postFit && !assessment) { require(guard.ready().containsAll(EnumSet.allOf(Stage.class)), "reserve all three mechanical panels before issuing independent work"); }
		}
		else if (postFit) { requireIndependentPolicyOrders(orders, stage); }
		final var pvpFrames = table(plan, summary, "pvp-frames.tsv");
		final String representativeTable = AcademyInitialRepresentative072.FILE;
		final var representatives = summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + representativeTable + "\t"))
			? table(plan, summary, representativeTable) : null;
		final String policyRepresentativeTable = AcademyInitialPolicyFixtures072.FILE;
		final var policyRepresentatives = summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + policyRepresentativeTable + "\t"))
			? table(plan, summary, policyRepresentativeTable) : null;
		final String recoveryFile = AcademyInitialCurriculum072.POLICY_RECOVERY;
		final var policyRecovery = summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + recoveryFile + "\t"))
			? table(plan, summary, recoveryFile) : null;
		final var policyWitnessRetries = AcademyInitialCurriculum072.sharedPolicyRecovery(summary)
			? table(plan, summary, AcademyInitialCurriculum072.POLICY_WITNESS_RETRIES) : null;
		final boolean projectedRecovery = AcademyInitialCurriculum072.projectedPolicyRecovery(summary);
		require(policyWitnessRetries == null || policyRecovery != null, "shared witness retries have an existing recovery allowance");
		final var recipeBook = summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + RECIPES + "\t"))
			? readRecipeBook(table(plan, summary, RECIPES)) : Map.<String, RecipeEntry>of();
		final var preparedRanks = AcademyInitialEvidence072.rankSource(summary).isEmpty() ? Map.<String, AcademyNativeWorkWave072.RankOrder>of()
			: readPreparedRanks(table(plan, summary, AcademyInitialCurriculum072.PREPARED_RANKS));
		final var strata = assessment || advanceFamily || initialBatch || policyFrontier || postFit || numericImpact
			? table(plan, summary, "initial-strata.tsv") : null;
		final var lawDomains = initialBatch && summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + AcademyInitialObservedLaw072.DOMAINS + "\t"))
			? AcademyInitialObservedLaw072.readDomains(table(plan, summary, AcademyInitialObservedLaw072.DOMAINS))
			: Map.<String, AcademyInitialObservedLaw072.DeclaredDomain>of();
		final var output = root.resolve(args[10]);
		require(Files.notExists(output, NOFOLLOW_LINKS), "new initial FIT result");
		final var frozen = postFit ? phaseProof(root, args[11], args[12]) : null;
		final var qualified = stage == Stage.BLIND ? phaseProof(root, args[13], args[14]) : null;
		final String fitPin = postFit ? args[12] : "-";
		final String qualPin = qualified == null ? "-" : args[14];
		final var units = initialBatch ? table(plan, summary, "initial-units.tsv") : null;
		final boolean lawWitnessesFirst = AcademyInitialObservedLaw072.witnessesFirst(summary);
		final var agenda = automatic ? AcademyInitialFamilyAgenda072.read(units, orderTable, strata,
			lawWitnessesFirst ? lawDomains : Map.of()) : null;
		final var retainedCost = retainedFirst ? AcademyCampaign.plain(Path.of(inputArgs[suffix + 1])) : null;
		require(!retainedFirst || retainedCost.startsWith(root) && !retainedCost.equals(root), "owned retained continuation cost");
		final var retainedTrials = retainedFirst ? AcademyInitialContinuations072.readPolicyFirst(retainedCost, inputArgs[suffix + 2],
			args[3], summary, fitScope, agenda.pairedPolicyUnits()) : List.<AcademyInitialContinuations072.PolicyTrial>of();
		final var selection = primitiveSweep ? AcademyInitialFamilyAgenda072.Selection.PRIMITIVE
			: lawOnlySweep ? AcademyInitialFamilyAgenda072.Selection.OBSERVED_LAW : AcademyInitialFamilyAgenda072.Selection.ALL;
		final var pages = automatic && !retainedFirst && !stockResidual ? initialPages(agenda, sweep ? 0 : offset, limit, selection, warmPages)
			: List.<AcademyInitialFamilyAgenda072.Page>of();
		final int sweepStart = sweep && !curriculum ? java.util.stream.IntStream.range(0, pages.size())
			.filter(i -> pages.get(i).cursor() == offset).findFirst().orElse(-1) : 0;
		require(sweepStart >= 0, "resume at a page boundary of this exact phase agenda and page size");
		final var page = pages.isEmpty() ? null : pages.getFirst();
		final var selected = retainedFirst ? retainedTrials.stream().flatMap(trial -> trial.families().stream()).distinct().sorted().toList()
			: automatic ? pages.stream().flatMap(item -> item.units().stream()).toList()
			: initialBatch ? List.of(args[7].split(",")) : List.<String>of();
		final var roleRouter = capabilityProbe ? AcademyStockRoleRouter072.Profile.CAPABILITIES : AcademyStockRoleRouter072.declared(summary);
		final var challenger = stockChallenger(summary);
		final boolean stockInterventions = AcademyStockRoleIntervention072.declared(summary);
		require(roleRouter == AcademyStockRoleRouter072.Profile.NONE && !routerProbe || challenger == RolePolicy.CONTEXTUAL
			&& AcademyInitialCurriculum072.policyAgenda(summary).equals(AcademyInitialCurriculum072.POLICY_AGENDA)
			&& (!routerProbe || !nativeRun && offset == 0 && !args[7].equals("ALL")), "stock role router needs the exact contextual challenger and phased agenda");
		require(!stockInterventions || challenger == RolePolicy.COMBINED && roleRouter == AcademyStockRoleRouter072.Profile.NONE
			&& !routerProbe && summary.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW)
			&& AcademyInitialCurriculum072.policyAgenda(summary).equals(AcademyInitialCurriculum072.POLICY_AGENDA),
			"stock role interventions need their exclusive independent policy agenda");
		final var proofInput = new ProofInput(root, args[3], index, producer, args[6], args[7], orderTable, program, pvpFrames, strata, fitScope, policyFitScope,
			preparedRanks, representatives, policyRepresentatives, policyRecovery, policyWitnessRetries, recipeBook, AcademyInitialCurriculum072.policyAgenda(summary),
			initialBatch ? batchOrders(orderTable, index, Set.copyOf(selected)) : Map.of(), lawDomains, lawWitnessesFirst, primitiveSweep || curriculum, frozen,
			projectedRecovery, AcademyInitialCurriculum072.policyFrameScreen(summary), AcademyInitialCurriculum072.directionalProjection(summary),
			summary.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW), challenger, roleRouter, routerProbe,
			roleRouter == AcademyStockRoleRouter072.Profile.CAPABILITIES ? new AcademyStockRoleRouter072.Books() : null, stockInterventions);
		final Path initialReserves = initialBatch && summary.stream().anyMatch(line -> line.startsWith("fileSha256\t" + reserveTable + "\t"))
			? table(plan, summary, reserveTable) : null;
		final var curriculumStart = curriculum ? readCurriculumBoundary(proofInput, limit,
			inputArgs[warmOffset + 2], inputArgs[warmOffset + 3]) : null;
		final var stockUnits = curriculum || stockResidual ? stockResidualUnits(root, plan, summary, inputArgs[suffix + 1], inputArgs[suffix + 2])
			: Map.<String, String>of();
		final var initialFamilies = initialBatch && !sweep && !stockResidual ? initialFamilies(proofInput, units, initialReserves, selected) : List.<InitialFamily>of();
		require(!lawOnlySweep || initialFamilies.stream().allMatch(InitialFamily::observedLaw), "observed-law families only during this phase sweep");
		require(!primitiveSweep || initialFamilies.stream().allMatch(InitialFamily::primitiveCohort), "admission and law families only during a primitive phase sweep");
		final var retainedKernel = retainKernelFit
			? kernelSource(proofInput, plan, summary, Path.of(args[priorOffset]), args[priorOffset + 1]) : null;
		final var frontierUnits = rollFrontier ? table(plan, summary, "initial-units.tsv") : null;
		final var applicationFamilies = jointApplication ? continuousFamilies(plan, summary, args[7]) : Map.<String, String>of();
		final String jointProof = jointApplication
			? AcademyInitialThreshold072.applicationProof(applicationFamilies, args[7], AcademyKnowledge.enginePin()) : "";
		final var retainedApplications = jointApplication
			? AcademyInitialNativeReduction072.retainedApplications(root, args, args[3], index, AcademyKnowledge.enginePin(), applicationFamilies)
			: Map.<String, AcademyInitialNativeReduction072.ApplicationEvidence>of();
		final String evidenceScope = numericImpact ? numericImpactScope(args[3], stage, fitPin, qualPin)
			: guard != null && postFit ? mechanicalScope(args[3], stage) : phaseScope(args[3], stage, fitPin, qualPin);
		if (!nativeRun)
		{
			AcademyCampaign.loadCatalogueStock(game, true);
			if (initialBatch)
			{
				try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
					var lease = AcademyReleaseLineage.exclusive(channel))
				{
					if (retainedFirst) { retainedPolicyBatch(proofInput, initialFamilies, retainedTrials, inputArgs[suffix + 2], output, 0, null); }
					else { initialBatch(proofInput, initialFamilies, output, 0, null, start, startCpu, agenda, page, observedPhase); }
				}
				proofInput.reportRoleBookWork();
				return;
			}
			if (mechanicalFrontier)
			{
				writeMechanicalFrontier(proofInput, args[12], output);
				return;
			}
			if (jointApplication)
			{
				continuousApplication(proofInput, applicationFamilies, jointProof, rollCandidates, retainedApplications, output, 0, null);
				return;
			}
			if (rollKernel)
			{
				rollKernel(proofInput, guard, rollCandidates, retainedKernel, output, 0, null);
				return;
			}
			if (rollBridge)
			{
				rollBridge(proofInput, guard, rollCandidates, retainedKernel, kernelReader, exactThreshold, output, 0, null);
				return;
			}
			if (rollFrontier)
			{
				rollFrontier(proofInput, frontierUnits, rollCandidates, retainedKernel, kernelReader, thresholdFrontier, output, 0, null);
				return;
			}
			if (frozen != null)
			{
				requireFrozen(proofInput, guard, frozen, fitPin, qualified);
				if (!assessment && !policyFrontier) { requireIndependentPanel(strata, args[7], stage); }
			}
			final var blocks = policyFrontier || policyAssessment ? proofInput.policyBlocks(orders, stage)
				: proofInput.blocks(orders, reuseDispatch ? null : guard);
			if (policyFrontier)
			{
				policyBatch(proofInput, stage, fitPin, qualPin, blocks, output, 0, null);
				return;
			}
			if (assessment)
			{
				final var fit = assess(proofInput, guard, stage, fitPin, qualPin, blocks);
				Files.writeString(output, fit.canonical(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
				StockCombatTrainingCapture.requireDatabaseFree();
				return;
			}
			try (var out = writer(output))
			{
				// A dispatch proof fixes applicability. Measuring a dependent numerical claim still needs its own phase gate.
				row(out, SCHEMA, args[3], index, args[6], reuseDispatch ? "DISPATCH_REQUEST_ONLY" : "REQUEST_ONLY", stage, fitPin, qualPin, fitScope);
				for (var block : blocks.primary())
				{
					row(out, block.order().execution(), block.order().fixture(), block.order().units(), block.job(block.stockFirst()).encode());
					if (block.order().execution().arms() == 2)
					{ row(out, block.order().execution(), block.order().fixture(), block.order().units(), block.job(!block.stockFirst()).encode()); }
				}
				for (var block : blocks.primary())
				{
					final var reserve = blocks.reserve().get(block.order().fixture());
					if (reserve != null) { row(out, "STATUS_PREPARATION_RESERVE", block.order().fixture(), reserve.job(reserve.stockFirst()).encode()); }
				}
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}

		require(Boolean.getBoolean("phantom.academy.basicAudit") || initialFamilies.stream().noneMatch(InitialFamily::swingPanel),
			"native single-effect work requires -Dphantom.academy.basicAudit=true before JVM bootstrap");
		require(phaseAgenda || initialFamilies.stream().noneMatch(InitialFamily::observedLaw),
			"native observed laws use the agenda remaining after sealed stock substitutions");
		System.setProperty("phantom.academy.root", root.toString());
		if ((postFit || numericImpact) && !policyFrontier) { requireIndependentPanel(strata, args[7], stage); }
		if (numericImpact) { System.setProperty("phantom.academy.impactNumericForecast", "true"); }
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			final var bank = root.resolve("initial-fit-observations");
			if (Files.notExists(bank, NOFOLLOW_LINKS)) { Files.createDirectory(bank); }
			AcademyCampaign.plain(bank);
			final var preparedBank = root.resolve("initial-pvp-prepared");
			if (preparation && Files.notExists(preparedBank, NOFOLLOW_LINKS)) { Files.createDirectory(preparedBank); }
			if (Files.exists(preparedBank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(preparedBank); }
			AcademyActors.bootstrap(game, geo);
			final String recovery = System.getProperty("phantom.academy.cleanupClaim");
			if (recovery != null)
			{
				final String refusalUnit = System.getProperty("phantom.academy.refusalUnit");
				require(curriculum && curriculumStart.pass() == (refusalUnit == null ? FamilyPass.FIT : FamilyPass.QUALIFICATION),
					"recovery must match the interrupted primitive phase");
				recoverCleanup(proofInput, bank, recovery, refusalUnit);
				return;
			}
			if (initialBatch)
			{
				final var idle = AcademyActors.idleBaseline();
				if (retainedFirst) { retainedPolicyBatch(proofInput, initialFamilies, retainedTrials, inputArgs[suffix + 2], output, limit, idle); }
				else if (stockResidual)
				{
					Files.createDirectory(output);
					advanceRollReservations(proofInput, stockUnits, output, output.resolve("STOP"), offset, limit, idle);
				}
				else if (curriculum)
				{
					final int workers = Integer.getInteger("phantom.academy.familyWorkers", 0);
					try (var lanes = workers == 0 ? null : new AcademyFamilyPool072(root, geo, output, args[6], workers))
					{
						pool = lanes;
						warmFamilyCurriculum(proofInput, units, initialReserves, stockUnits, output, limit, idle, agenda, curriculumStart, sweepBudget);
					}
					finally { pool = null; }
				}
				else if (sweep)
				{
					warmInitialSweep(proofInput, units, initialReserves, output, output.resolve("STOP"), limit, idle, agenda,
						pages, observedPhase, sweepStart, sweepBudget);
				}
				else if (warm) { warmInitialBatch(proofInput, initialFamilies, output, limit, idle, start, startCpu, agenda, pages, observedPhase); }
				else { initialBatch(proofInput, initialFamilies, output, limit, idle, start, startCpu, agenda, page, observedPhase); }
				return;
			}
			if (jointApplication)
			{
				continuousApplication(proofInput, applicationFamilies, jointProof, rollCandidates, retainedApplications, output, limit, AcademyActors.idleBaseline());
				return;
			}
			if (rollKernel)
			{
				rollKernel(proofInput, guard, rollCandidates, retainedKernel, output, limit, AcademyActors.idleBaseline());
				return;
			}
			if (rollBridge)
			{
				rollBridge(proofInput, guard, rollCandidates, retainedKernel, kernelReader, exactThreshold, output, limit, AcademyActors.idleBaseline());
				return;
			}
			if (rollFrontier)
			{
				rollFrontier(proofInput, frontierUnits, rollCandidates, retainedKernel, kernelReader, false, output, limit, AcademyActors.idleBaseline());
				return;
			}
			if (postFit)
			{
				requireFrozen(proofInput, guard, frozen, fitPin, qualified);
			}
			if (advanceMechanical)
			{
				advanceMechanical(proofInput, guard, bank, output, limit, AcademyActors.idleBaseline());
				return;
			}
			if (advancePolicy)
			{
				advancePolicyFamily(proofInput, output, limit, AcademyActors.idleBaseline());
				return;
			}
			final var batchOrders = benchmark ? mixedFitOrders(orders, AcademyInitialEvidence072.issued(root).keySet(), limit) : orders;
			final var blocks = policyFrontier ? proofInput.policyBlocks(batchOrders, stage) : proofInput.blocks(batchOrders, reuseDispatch ? null : guard);
			final var anchors = repeatAnchors(proofInput, stage, batchOrders);
			require(!stockInterventions || policyFrontier || blocks.primary().stream().noneMatch(block -> block.order().execution() == Execution.POLICY_EPISODE),
				"stock role interventions require the phased policy executor");
			require(!preparation && !preparedRun || blocks.primary().stream().allMatch(block -> block.order().execution() == Execution.PVP_COMPARISON),
				"only synthetic PvP policy orders use adaptive admission");
			final boolean sharedPolicyFit = stage == Stage.FIT && !policyFitScope.equals(args[3])
				&& blocks.primary().stream().anyMatch(block -> block.order().execution().arms() == 2);
			if (sharedPolicyFit) { proofInput.requirePolicyFitRuntime(); }
			final var idle = AcademyActors.idleBaseline();
			if (benchmark)
			{
				sealMixedSample(proofInput, batchOrders, root.resolve(args[10] + ".sample.tsv"));
				System.out.printf("ACADEMY_MIX_BOOTSTRAP/1\t%s\t%s\t%d\t%d%n", args[3], args[6],
					elapsedMillis(start), cpuSince(startCpu));
			}
			if (policyFrontier)
			{
				policyBatch(proofInput, stage, fitPin, qualPin, blocks, output, limit, idle);
				return;
			}
			if (advanceNumeric)
			{
				advanceNumericImpact(proofInput, guard, stage, fitPin, qualPin, blocks.primary(), bank, evidenceScope, output, limit, idle);
				return;
			}
			final var pending = root.resolve(args[10] + ".pending");
			if (preparation)
			{
				preparePolicyBlocks(preparedBank, bank, pending, args[3], policyFitScope, index, args[6], blocks.primary(), idle);
				StockCombatTrainingCapture.requireDatabaseFree();
				require(Files.notExists(output, NOFOLLOW_LINKS), "new preparation result was not replaced");
				Files.move(pending, output, StandardCopyOption.ATOMIC_MOVE);
				return;
			}
			try (var out = writer(pending))
			{
				row(out, SCHEMA, args[3], index, args[6], reuseDispatch ? "NATIVE_DISPATCH_OBSERVATION_ONLY" : "NATIVE", stage, fitPin, qualPin, fitScope);
				row(out, "driver", "fixture", "units", "firstNative", "secondNative", "admission", "pairedUtilityDelta", "modelProjection",
					"modeledDelta", "pressureStatus", "credit", "execution");
				for (var original : blocks.primary())
				{
					if (benchmark)
					{
						final long heap = Math.ceilDiv(Runtime.getRuntime().maxMemory(), 1024L * 1024L);
						final String blocked = warmPause(proofInput, root, heap);
						if (!blocked.isEmpty())
						{
							System.out.printf("ACADEMY_MIX_STOP/1\t%s\t%s%n", original.order().fixture(), blocked);
							break;
						}
					}
					final Block block;
					final var route = original.order().execution();
					if (preparedRun || sharedPolicyFit && route == Execution.PVP_COMPARISON)
					{
						final Prepared staged;
						if (preparedRun) { staged = prepared(preparedBank, policyFitScope, args[6], original); }
						else
						{
							if (Files.notExists(preparedBank, NOFOLLOW_LINKS)) { Files.createDirectory(preparedBank); }
							staged = preparePolicyBlock(AcademyCampaign.plain(preparedBank), bank, args[3], policyFitScope, index,
								args[6], original, idle);
						}
						require(staged != null, "policy preparation recorded before the FIT intervention");
						if (staged.block() == null)
						{
							row(out, staged.original(), original.order().fixture(), original.order().units(), "-", "-",
								staged.outcome(), "-", "-", "-", "-", "NONE", original.order().execution());
							continue;
						}
						block = staged.block();
					}
					else { block = original; }
					final var execution = block.order().execution();
					final String scope = sharedPolicyFit && execution.arms() == 2 ? policyFitScope
						: !numericImpact && stage == Stage.FIT && execution == Execution.PRIMITIVE ? fitScope : evidenceScope;
					if (repeat(block.order()))
					{
						final var gate = repeatGate(bank, scope, block, anchors.get(block.order().fixture()));
						if (gate.state() == RepeatState.WAITING_FOR_PRIMARY || gate.state() == RepeatState.PRIMARY_REFUSED)
						{
							final var order = block.order();
							row(out, order.objective().id(), order.fixture(), order.units(), "-", "-", gate.state(), "-", "-", "-", "-",
								"NONE", execution);
							continue;
						}
					}
					AcademyInitialEvidence072.issue(root, block.order().fixture(), stage, args[3], scope);
					final boolean screen = sharedPolicyFit && frameScreen(proofInput, block);
					final var first = observeArm(bank, scope, block, block.stockFirst(), idle, benchmark, screen);
					final var objective = block.order().objective();
					if (first == null)
					{
						row(out, objective.id(), block.order().fixture(), block.order().units(), "-", "-", "FRAME_SCREEN_REFUSAL",
							"-", "-", "-", "-", "NONE", execution);
						continue;
					}
					if (execution.arms() == 1)
					{
						writePrimitive(out, block, first);
						final var reserve = blocks.reserve().get(block.order().fixture());
						if (reserve != null && guard != null && guard.mayUseReserve(first.result()))
						{
							AcademyInitialEvidence072.issue(root, reserve.order().fixture(), stage, args[3], scope);
							writePrimitive(out, reserve, observe(bank, scope, reserve, reserve.stockFirst(), idle));
						}
						continue;
					}
					String gate = armRefusal(block, block.stockFirst(), first);
					if (gate.isEmpty() && !matchesPreparedState(block, first)) { gate = "PREPARED_STATE_DRIFT"; }
					final var second = gate.isEmpty() ? observeArm(bank, scope, block, !block.stockFirst(), idle, benchmark, screen) : null;
					if (second == null && gate.isEmpty()) { gate = "FRAME_SCREEN_REFUSAL"; }
					if (second != null)
					{
						gate = pairGate(block, first, second);
						if (gate.isEmpty() && !matchesPreparedState(block, second)) { gate = "PREPARED_STATE_DRIFT"; }
					}
					final var stock = block.stockFirst() ? first : second;
					final var alternative = block.stockFirst() ? second : first;
					final Object delta = gate.isEmpty() ? pairDelta(block, first, second) : "-";
					row(out, objective.id(), block.order().fixture(), block.order().units(), stock == null ? "-" : stock.pin(),
						alternative == null ? "-" : alternative.pin(), gate.isEmpty() ? "MATCHED" : gate, delta,
						first.forecast().status(), first.forecast().delta(), first.forecast().pressure(), "NONE", execution);
				}
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			require(Files.notExists(output, NOFOLLOW_LINKS), "new FIT result was not replaced");
			Files.move(pending, output, StandardCopyOption.ATOMIC_MOVE);
			if (benchmark)
			{
				System.out.printf("ACADEMY_MIX_TOTAL/1\t%s\t%d\t%d\t%d%n", args[3], blocks.primary().size(),
					elapsedMillis(start), cpuSince(startCpu));
			}
		}
	}

	private static Path reducedOrders(Path root, String name, String pin, String plan, List<String> initial, Path original, String unit)
		throws IOException
	{
		final var agenda = AcademyCampaign.plain(Path.of(name));
		require(agenda.startsWith(root) && !agenda.equals(root), "owned reduced native agenda");
		final var reduction = manifest(agenda, pin, AcademyInitialNativeReduction072.SCHEMA);
		final var base = field(reduction, "base").split("\t", 4);
		require(base.length == 4 && base[0].equals(plan) && base[2].equals(field(initial, "index"))
			&& base[3].equals(field(initial, "environment")) && field(reduction, "newCourseReceipts").equals("0"),
			"reduced native agenda binds the exact accepted programme and stock reader");
		if (reduction.stream().anyMatch(line -> line.startsWith("stockSetupInputMembersAndUnits\t")))
		{
			final var setup = table(agenda, reduction, AcademyInitialSetupInputs072.PROOFS);
			table(agenda, reduction, AcademyInitialSetupInputs072.REDUCTIONS);
			require(unit.equals("ALL") || !AcademyInitialSetupInputs072.declares(setup, unit),
				"computed setup declaration has no independent native request; dispatch keeps its phase proofs");
		}
		final var surviving = table(agenda, reduction, "initial-orders.tsv");
		final var workload = field(reduction, "wholeNativeJobsBeforeDisplacedAfter").split("\t", -1);
		try (var before = reader(original); var after = reader(surviving))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(before.readLine()) && AcademyInitialCurriculum072.ORDERS.equals(after.readLine())
				&& workload.length == 3, "reduced agenda uses the immutable primary queue schema");
			long arms = 0, removed = 0;
			String next = after.readLine();
			for (String line; (line = before.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				final Execution execution = Execution.valueOf(fields[1]);
				arms += execution.arms();
				if (line.equals(next)) { next = after.readLine(); }
				else
				{
					require(execution == Execution.PRIMITIVE, "reduced agenda preserves every independent comparison and observation");
					removed++;
				}
			}
			require(next == null && arms == Long.parseLong(workload[0]) && removed == Long.parseLong(workload[1])
				&& arms - removed == Long.parseLong(workload[2]), "reduced agenda removes only declared native rows and preserves their order");
		}
		return surviving;
	}

	private enum RepeatState { OBSERVED, READY, WAITING_FOR_PRIMARY, PRIMARY_REFUSED }
	private record RepeatGate(RepeatState state, String evidence, String outcome) { }

	private static boolean repeat(Order order) { return order.execution() == Execution.PRIMITIVE && order.replicate() > 0; }

	private static Map<String, Block> repeatAnchors(ProofInput input, Stage stage, List<Order> batch) throws IOException
	{
		final var fixtures = new HashSet<String>();
		batch.stream().filter(AcademyFamilyScheduler072::repeat).map(Order::fixture).forEach(fixtures::add);
		if (fixtures.isEmpty()) { return Map.of(); }
		final var primary = input.orders(stage, "ALL").stream().filter(order -> order.execution() == Execution.PRIMITIVE
			&& order.replicate() == 0 && fixtures.contains(order.fixture())).toList();
		final var anchors = new HashMap<String, Block>();
		for (var block : input.resolve(primary))
		{
			require(anchors.putIfAbsent(block.order().fixture(), block) == null, "one primary primitive per repeated fixture");
		}
		require(anchors.keySet().equals(fixtures), "every mechanical repeat has its exact phase-local primary");
		return Map.copyOf(anchors);
	}

	private static RepeatGate repeatGate(Path bank, String scope, Block block, Block anchor) throws IOException
	{
		final var order = block.order();
		require(anchor != null && anchor.order().stage() == order.stage() && anchor.order().fixture().equals(order.fixture())
			&& anchor.order().objective().equals(order.objective()) && anchor.order().seconds() == order.seconds()
			&& anchor.order().seed() != order.seed(), "same immutable recipe with independent phase-local seeds");
		final var observed = readObservation(bank, scope, block, block.stockFirst());
		if (observed != null) { return new RepeatGate(RepeatState.OBSERVED, observed.pin(), observed.result().outcome()); }
		final var first = readObservation(bank, scope, anchor, anchor.stockFirst());
		if (first == null) { return new RepeatGate(RepeatState.WAITING_FOR_PRIMARY, "-", "-"); }
		final var result = first.result();
		// Only refusal before the requested action is a preparation gate. Misses, resistance,
		// missing numerical components and later failures retain their experimental route.
		final boolean refused = beforeApplication(result);
		return new RepeatGate(refused ? RepeatState.PRIMARY_REFUSED : RepeatState.READY, first.pin(), result.outcome());
	}

	private static void writeMechanicalFrontier(ProofInput input, String agenda, Path output) throws IOException
	{
		final var bank = input.root().resolve("initial-fit-observations");
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_MECHANICAL_REPEAT_FRONTIER/1", input.plan(), input.index(), input.reader(), agenda, "NO_COURSE_CREDIT");
			row(out, "stage", "driver", "fixture", "repeatSeed", "primarySeed", "units", "state", "nativeEvidence", "outcome");
			for (Stage stage : Stage.values())
			{
				final var batch = input.orders(stage).stream().filter(AcademyFamilyScheduler072::repeat).toList();
				final var anchors = repeatAnchors(input, stage, batch);
				final String scope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
				final var counts = new EnumMap<RepeatState, Integer>(RepeatState.class);
				for (var block : input.resolve(batch))
				{
					final var order = block.order();
					final var anchor = anchors.get(order.fixture());
					final var result = repeatGate(bank, scope, block, anchor);
					counts.merge(result.state(), 1, Integer::sum);
					row(out, stage, order.objective().id(), order.fixture(), order.seed(), anchor.order().seed(), order.units(),
						result.state(), result.evidence(), result.outcome());
				}
				System.out.println("Mechanical repeat frontier " + stage + " anchors=" + anchors.size() + " " + counts);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output, report.toString(), 8 * 1024 * 1024);
	}

	private record MixStratum(char domain, boolean party) { }

	private static void sealMixedSample(ProofInput input, List<Order> orders, Path output) throws IOException
	{
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_MIX_SAMPLE/1", input.plan(), input.index(), input.reader(), digest(input.orderTable()), "FIT_ONLY", "NO_COURSE_CREDIT");
			row(out, "execution", "domain", "left", "right", "driver", "fixture", "seed", "plannedArms", "recipeSeconds");
			for (var order : orders)
			{
				final var objective = order.objective();
				row(out, order.execution(), objective.domain(), objective.leftSize(), objective.rightSize(), objective.id(),
					order.fixture(), order.seed(), order.execution().arms(), order.seconds());
			}
		}
		AcademyCourseStorage.seal(output, report.toString(), 32 * 1024);
	}

	private static List<Order> mixedFitOrders(List<Order> orders, Set<String> issued, int limit) throws IOException
	{
		final var byExecution = new EnumMap<Execution, Map<MixStratum, Order>>(Execution.class);
		for (var order : orders)
		{
			if (order.replicate() != 0 || issued.contains(order.fixture())) { continue; }
			final var objective = order.objective();
			byExecution.computeIfAbsent(order.execution(), unused -> new LinkedHashMap<>())
				.putIfAbsent(new MixStratum(objective.domain(), objective.leftSize() > 1), order);
		}
		require(byExecution.size() == Execution.values().length, "fresh FIT reservations for every measured execution route");
		final var rows = byExecution.values().stream().map(strata -> strata.values().iterator()).toList();
		final var selected = new ArrayList<Order>();
		final var fixtures = new HashSet<String>();
		while (selected.size() < limit && rows.stream().anyMatch(java.util.Iterator::hasNext))
		{
			for (var route : rows)
			{
				while (route.hasNext() && selected.size() < limit)
				{
					final var order = route.next();
					if (fixtures.add(order.fixture())) { selected.add(order); break; }
				}
			}
		}
		require(selected.stream().map(Order::execution).distinct().count() == Execution.values().length,
			"benchmark retains every route after distinct-fixture selection");
		return List.copyOf(selected);
	}

	private static Observation observeArm(Path bank, String scope, Block block, boolean stock, AcademyActors.WorldBaseline idle,
		boolean benchmark, boolean screen) throws Exception
	{
		if (!benchmark) { return observe(bank, scope, block, stock, idle, screen); }
		final long start = System.nanoTime(), cpu = cpuMillis();
		final var observed = observe(bank, scope, block, stock, idle, screen);
		if (observed == null) { return null; }
		final var order = block.order();
		final var objective = order.objective();
		System.out.printf("ACADEMY_MIX_ARM/1\t%s\t%s\t%d\t%d\t%s\t%s\t%s\t%s\t%d\t%d\t%d\t%d%n",
			order.execution(), objective.domain(), objective.leftSize(), objective.rightSize(), order.fixture(), stock,
			observed.pin(), observed.result().outcome(), order.seconds(), elapsedMillis(start), cpuSince(cpu), observed.result().elapsedMillis());
		return observed;
	}

	private static long elapsedMillis(long start) { return (System.nanoTime() - start) / 1_000_000L; }
	private static long cpuMillis() { return ProcessHandle.current().info().totalCpuDuration().map(java.time.Duration::toMillis).orElse(-1L); }
	private static long cpuSince(long initial)
	{
		final long current = cpuMillis();
		return initial < 0 || current < 0 ? -1 : current - initial;
	}

	private record InitialFamily(ProofInput input, MechanicalAdmission guard)
	{
		boolean singleEffect() { return guard != null && guard.contract().equals(AcademyInitialEffectOutcome072.BASIC_CONTRACT); }
		boolean swingPanel() { return singleEffect() || guard != null && (guard.basicDistribution() || guard.numericDistribution()); }
		boolean observedLaw() { return guard != null && guard.work() == Work.MECHANICAL_LAW && !swingPanel(); }
		boolean primitiveCohort()
		{ return guard != null && (observedLaw() || guard.work() == Work.APPLICABILITY || guard.work() == Work.COMPOSITION || guard.work() == Work.PRIVATE_EXECUTOR); }
	}

	private static List<InitialFamily> initialFamilies(ProofInput input, Path units, Path reserves, List<String> selected) throws IOException
	{
		final var ids = new HashSet<>(selected);
		require(ids.size() == selected.size(), "each proof family may be visited once per batch");
		final var policy = new HashMap<String, EnumSet<Stage>>();
		final var effect = new HashMap<String, EnumSet<Stage>>();
		final var observedLaws = new HashSet<String>();
		try (var in = reader(units))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "sealed batch proof unit");
				if (ids.contains(fields[0]) && fields[1].equals(Work.MECHANICAL_LAW.name())
					&& (AcademyInitialObservedLaw072.supports(fields[2]) || fields[2].equals(AcademyInitialEffectOutcome072.DIRECT_CONTRACT)
						|| AcademyNumericImpactGate072.supports(fields[2])))
				{ observedLaws.add(fields[0]); }
				if (ids.contains(fields[0]) && fields[1].equals(Work.POLICY.name())
					&& fields[9].equals("0") && fields[10].equals("0"))
				{
					if (fields[5].equals("2"))
					{
						require(policy.computeIfAbsent(fields[0], unused -> EnumSet.noneOf(Stage.class)).add(Stage.valueOf(fields[6])),
							"unique reserved phase per policy family");
					}
					else if (fields[2].equals(AcademyInitialEffectOutcome072.BASIC_CONTRACT))
					{
						require(fields[4].equals(Integer.toString(AcademyNumericImpactGate072.SAMPLE)) && fields[5].equals("1")
							&& PhantomCombatScenarioGenerator.digest(fields[1] + "\n" + fields[2]).equals(fields[0])
							&& effect.computeIfAbsent(fields[0], unused -> EnumSet.noneOf(Stage.class)).add(Stage.valueOf(fields[6])),
							"exact single-arm effect unit with independent phases");
					}
				}
			}
		}
		final var families = new ArrayList<InitialFamily>();
		for (String id : selected)
		{
			final var family = input.withUnit(id, input.reader());
			final boolean single = EnumSet.allOf(Stage.class).equals(effect.get(id));
			final var guard = single ? new MechanicalAdmission(AcademyInitialEffectOutcome072.BASIC_CONTRACT, Work.POLICY,
				effect.get(id), Map.of()) : mechanicalAdmission(units, reserves, id, input.index(), observedLaws.contains(id));
			if (guard == null)
			{
				require(EnumSet.allOf(Stage.class).equals(policy.get(id)), "the paired policy needs reserved independent phases");
			}
			else if (!single)
			{
				require((guard.work() == Work.APPLICABILITY || guard.work() == Work.COMPOSITION || guard.work() == Work.PRIVATE_EXECUTOR
					|| guard.work() == Work.MECHANICAL_LAW && (guard.basicDistribution() || guard.numericDistribution()
						|| AcademyInitialObservedLaw072.supports(guard.contract())))
					&& guard.ready().equals(EnumSet.allOf(Stage.class)), "the mechanical proof needs an independently reserved executor");
			}
			final var agenda = new ArrayList<Order>();
			for (Stage stage : Stage.values())
			{
				requireIndependentPanel(input.strata(), id, stage);
				final var orders = family.orders(stage);
				require(!orders.isEmpty() && orders.stream().allMatch(order -> order.execution().arms() == (guard == null ? 2 : 1)),
					"every selected family needs its surviving phase reservations");
				if (guard == null && stage != Stage.FIT) { requireIndependentPolicyOrders(orders, stage); }
				agenda.addAll(orders);
			}
			if (guard == null)
			{
				final boolean stock = agenda.getFirst().execution() == Execution.POLICY_EPISODE;
				require(agenda.stream().allMatch(order -> (order.execution() == Execution.POLICY_EPISODE) == stock),
					"one paired intervention across every reserved phase");
			}
			else if (single)
			{
				require(agenda.stream().allMatch(order -> order.execution() == Execution.EFFECT_OBSERVATION && order.replicate() == 0
					&& AcademyInitialEffectOutcome072.supports(order.objective()))
					&& agenda.stream().map(Order::fixture).distinct().count() == agenda.size()
					&& agenda.stream().map(Order::seed).distinct().count() == agenda.size(), "disjoint original basic effect panels");
			}
			else if (guard.basicDistribution())
			{
				requireMechanicalOrders(agenda);
				require(agenda.stream().allMatch(order -> AcademyInitialEffectOutcome072.directObjective(order.objective()))
					&& Arrays.stream(Stage.values()).allMatch(stage -> agenda.stream().filter(order -> order.stage() == stage).count()
						>= AcademyNumericImpactGate072.SAMPLE), "native basic distribution needs distinct initial recipes for every phase");
			}
			else if (guard.work() == Work.MECHANICAL_LAW) { requireObservedLawOrders(agenda); }
			else { requireMechanicalOrders(agenda); }
			families.add(new InitialFamily(family, guard));
		}
		return List.copyOf(families);
	}

	private static List<AcademyInitialFamilyAgenda072.Page> initialPages(AcademyInitialFamilyAgenda072 agenda, int cursor,
		int limit, AcademyInitialFamilyAgenda072.Selection selection, int count) throws IOException
	{
		final var pages = new ArrayList<AcademyInitialFamilyAgenda072.Page>();
		for (int i = 0; i < count; i++)
		{
			final var page = agenda.page(cursor, limit, selection);
			pages.add(page);
			cursor = page.next();
			if (cursor == 0) { break; }
		}
		return List.copyOf(pages);
	}

	private static void warmInitialBatch(ProofInput input, List<InitialFamily> families, Path output, int limit,
		AcademyActors.WorldBaseline idle, long start, long startCpu, AcademyInitialFamilyAgenda072 agenda,
		List<AcademyInitialFamilyAgenda072.Page> pages, Stage observedPhase) throws Exception
	{
		final String agendaPin = digest(input.orderTable());
		Files.createDirectory(output);
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_INITIAL_WARM_BATCH/1", input.plan(), input.index(), input.reader(), agendaPin, "NO_COURSE_CREDIT");
			row(out, "startup", elapsedMillis(start), cpuSince(startCpu));
			row(out, "plannedPages", pages.size(), "maximumFreshArms", (long) pages.size() * limit);
			row(out, "cursor", "next", "families", "freshArms", "proof", "proofSha256", "wallMs", "cpuMs");
			int next = pages.getFirst().cursor();
			int familyOffset = 0, executed = 0, consumed = 0;
			for (var page : pages)
			{
				if (Files.exists(output.resolve("STOP"), NOFOLLOW_LINKS)) { break; }
				final long pageStart = System.nanoTime(), pageCpu = cpuMillis();
				final Path result = output.resolve("page-" + page.cursor());
				final int end = familyOffset + page.units().size();
				final int fresh = initialBatch(input, families.subList(familyOffset, end), result, limit,
					idle, pageStart, pageCpu, agenda, page, observedPhase);
				consumed += fresh;
				executed++;
				familyOffset = end;
				next = page.next();
				row(out, page.cursor(), next, page.units().size(), fresh, result.getFileName(), digest(result.resolve("summary.tsv")),
					elapsedMillis(pageStart), cpuSince(pageCpu));
			}
			row(out, "totals", executed, consumed, next, elapsedMillis(start), cpuSince(startCpu));
			row(out, "boundary", executed < pages.size() ? "STOP_AT_PAGE_BOUNDARY" : next == 0 ? "END_OF_AGENDA" : "PAGE_LIMIT");
			if (observedPhase != null) { row(out, input.primitiveSweep() ? "primitivePhaseSweep" : "observedLawSweep", observedPhase, "EARLIER_PHASES_REPLAY_ONLY"); }
		}
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), report.toString(), 512 * 1024);
	}

	enum FamilyPass
	{
		FIT(Stage.FIT), QUALIFICATION(Stage.QUALIFICATION), BLIND(Stage.BLIND), INDEPENDENT(null), STOCK_APPLICATION(null), COMPLETE(null);

		final Stage stage;

		FamilyPass(Stage stage) { this.stage = stage; }
	}

	private static final String FAMILY_BOUNDARY = "ACADEMY_INITIAL_FAMILY_BOUNDARY/2";
	private static final String EXHAUSTED = "NO_ELIGIBLE_ARM_ON_SWEEP";

	record CurriculumProgress(FamilyPass pass, int cursor, long attempts)
	{
		CurriculumProgress next(int nextCursor, int used, String boundary)
		{
			final long total = Math.addExact(attempts, used);
			if (boundary.equals(EXHAUSTED))
			{
				return new CurriculumProgress(FamilyPass.values()[pass.ordinal() + 1], 0, total);
			}
			return new CurriculumProgress(pass, nextCursor, total);
		}
	}

	private record SweepProgress(String boundary, int cursor, int attempts) { }

	private static String curriculumIdentity(ProofInput input, int limit) throws IOException
	{
		return String.join("\t", FAMILY_BOUNDARY, input.plan(), input.index(), input.reader(), digest(input.orderTable()),
			Integer.toString(limit));
	}

	private static CurriculumProgress readCurriculumBoundary(ProofInput input, int limit, String previous, String wanted) throws IOException
	{
		if (previous.equals("-") && wanted.equals("-")) { return new CurriculumProgress(FamilyPass.FIT, 0, 0); }
		final var path = phaseProof(input.root(), previous, wanted);
		final var fields = CombatTrainingCourseLedger.checked(Files.readString(path)).split("\t", -1);
		require(fields.length == 12 && String.join("\t", Arrays.copyOf(fields, 6)).equals(curriculumIdentity(input, limit))
			&& fields[7].matches("0|[1-9][0-9]{0,8}") && fields[8].matches("0|[1-9][0-9]{0,17}")
			&& fields[9].matches("0|[1-9][0-9]{0,8}") && fields[11].equals("NO_COURSE_CREDIT\n"),
			"resume an exact family curriculum boundary with unchanged inputs and page size");
		final var pass = FamilyPass.valueOf(fields[6]);
		require(pass != FamilyPass.COMPLETE, "the family curriculum reservations were already traversed");
		return new CurriculumProgress(pass, Integer.parseInt(fields[7]), Long.parseLong(fields[8]));
	}

	private static void warmFamilyCurriculum(ProofInput input, Path units, Path reserves, Map<String, String> stockUnits, Path output, int limit,
		AcademyActors.WorldBaseline idle, AcademyInitialFamilyAgenda072 agenda, CurriculumProgress start, int budget) throws Exception
	{
		Files.createDirectory(output);
		final Path stop = output.resolve("STOP");
		final String identity = curriculumIdentity(input, limit);
		var progress = start;
		int used = 0;
		String boundary = "STOP_AT_PAGE_BOUNDARY";
		while (progress.pass() != FamilyPass.COMPLETE && used < budget && Files.notExists(stop, NOFOLLOW_LINKS))
		{
			final var pass = progress.pass();
			if (pool != null) { pool.enabled = pass.stage != null; }
			final int cursor = progress.cursor();
			final Path selected = output.resolve(pass.name());
			final SweepProgress result;
			if (pass == FamilyPass.STOCK_APPLICATION)
			{
				Files.createDirectory(selected);
				result = advanceRollReservations(input, stockUnits, selected, stop, cursor, budget - used, idle);
			}
			else
			{
				final var selection = pass.stage == null ? AcademyInitialFamilyAgenda072.Selection.NON_PRIMITIVE
					: AcademyInitialFamilyAgenda072.Selection.PRIMITIVE;
				final var pages = initialPages(agenda, 0, limit, selection, Integer.MAX_VALUE);
				final int startPage = java.util.stream.IntStream.range(0, pages.size())
					.filter(i -> pages.get(i).cursor() == cursor).findFirst().orElse(-1);
				require(startPage >= 0, "saved cursor is on an exact family phase page boundary");
				result = warmInitialSweep(input, units, reserves, selected, stop, limit, idle, agenda,
					pages, pass.stage, startPage, budget - used);
			}
			used += result.attempts();
			boundary = result.boundary();
			progress = progress.next(result.cursor(), result.attempts(), boundary);
			if (!boundary.equals(EXHAUSTED)) { break; }
		}
		if (progress.pass() == FamilyPass.COMPLETE) { boundary = "FAMILY_RESERVATIONS_TRAVERSED_OPEN_GATES_RETAINED"; }
		else if (Files.exists(stop, NOFOLLOW_LINKS)) { boundary = "STOP_AT_PAGE_BOUNDARY"; }
		final var result = String.join("\t", identity, progress.pass().name(), Integer.toString(progress.cursor()),
			Long.toString(progress.attempts()), Integer.toString(used), boundary, "NO_COURSE_CREDIT") + "\n";
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), CombatTrainingCourseLedger.seal(result), 1024);
	}

	private static Map<String, String> stockResidualUnits(Path root, Path plan, List<String> summary, String agenda, String pin) throws IOException
	{
		final var stock = AcademyInitialNativeReduction072.units(plan, summary, "STOCK_ROLL");
		if (stock.isEmpty()) { return stock; }
		final var source = manifest(AcademyCampaign.plain(Path.of(agenda)), pin, AcademyInitialNativeReduction072.SCHEMA);
		final String count = Integer.toString(stock.size());
		require(field(source, "conditionedStockFamiliesQualified").equals(count + "\t" + count)
			&& Path.of(agenda).toRealPath().startsWith(root), "stock reservations require independently admitted threshold families");
		return stock;
	}

	private static SweepProgress advanceRollReservations(ProofInput input, Map<String, String> stock, Path output, Path stop,
		int cursor, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var candidates = batchOrders(input.orderTable(), input.index(), stock.keySet()).values().stream()
			.flatMap(phases -> phases.values().stream()).flatMap(List::stream).distinct()
			.filter(order -> stock.keySet().containsAll(List.of(order.units().split(",", -1))))
			.sorted(java.util.Comparator.comparing(Order::stage).thenComparing(Order::fixture)).toList();
		require(cursor >= 0 && cursor <= candidates.size()
			&& candidates.stream().map(Order::fixture).distinct().count() == candidates.size()
			&& candidates.stream().allMatch(order -> order.execution() == Execution.PRIMITIVE && order.replicate() == 0
				&& stock.containsKey(order.units())), "independent dedicated native stock reservations");
		final var blocks = input.resolve(candidates.subList(cursor, candidates.size()));
		final var issues = AcademyInitialEvidence072.issued(input.root());
		final var bank = input.root().resolve("initial-fit-observations");
		final String agenda = digest(input.orderTable()), engine = AcademyKnowledge.enginePin();
		final var authority = new HashMap<String, String>();
		final long heap = Math.ceilDiv(Runtime.getRuntime().maxMemory(), 1024L * 1024);
		int used = 0, next = cursor;
		String outcome = "";
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_STOCK_APPLICATION_RESERVATIONS/1", input.plan(), input.index(), input.reader(), agenda, "ATTRIBUTION_ONLY", "NO_COURSE_CREDIT");
			row(out, "position", "stage", "driver", "fixture", "seed", "thresholdProof", "status", "nativeReceipt", "nativeOutcome", "attributedDraw");
			for (var block : blocks)
			{
				if (Files.exists(stop, NOFOLLOW_LINKS) || used == limit) { break; }
				outcome = warmPause(input, output, heap);
				if (!outcome.isEmpty()) { break; }
				final var order = block.order();
				final String contract = stock.get(order.units());
				final var rank = AcademyMechanisticModel.rank(order.objective().first(), order.objective().firstRank());
				require(AcademyInitialRoll072.supports(rank) && AcademyInitialRoll072.family(order.objective(), rank).equals(contract),
					"the native reservation applies the exact stock threshold branch at this rank");
				if (!authority.containsKey(contract)) { authority.put(contract, AcademyInitialThreshold072.proof(contract, engine)); }
				final String proof = authority.get(contract);
				final String scope = PhantomCombatScenarioGenerator.digest(String.join("\n", "ACADEMY_STOCK_APPLICATION_RESERVATIONS/1",
					input.plan(), input.reader(), agenda, order.stage().name(), proof, contract));
				final var prior = issues.get(order.fixture());
				require(prior == null || prior.stage() == order.stage(), "never reassign an issued fixture to another independent phase");
				var observation = readObservation(bank, scope, block, block.stockFirst());
				if (observation == null && (prior == null || prior.plan().equals(input.plan()) && prior.scope().equals(scope)))
				{
					AcademyInitialEvidence072.issue(input.root(), order.fixture(), order.stage(), input.plan(), scope);
					observation = observe(bank, scope, block, block.stockFirst(), idle);
					used++;
				}
				final Boolean draw = observation == null ? null : AcademyInitialRoll072.attributedOutcome(order.objective(), observation.result(), contract);
				final String state = observation == null ? "PRIOR_NATIVE_SCOPE_RETAINED"
					: draw == null ? "APPLICATION_UNRESOLVED" : "STOCK_INVOCATION_WITNESSED";
				row(out, next, order.stage(), order.objective().id(), order.fixture(), order.seed(), proof, state,
					observation == null ? "-" : observation.pin(), observation == null ? "-" : observation.result().outcome(), draw == null ? "-" : draw);
				next++;
			}
			final String status = Files.exists(stop, NOFOLLOW_LINKS) ? "STOP_AT_PAGE_BOUNDARY" : !outcome.isEmpty() ? outcome
				: next == candidates.size() ? EXHAUSTED : "PHYSICAL_ARM_BUDGET";
			row(out, "boundary", status, "cursor", next, "totalReservations", candidates.size(), "freshArms", used, "NO_COURSE_CREDIT");
			outcome = status;
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("roll-reservations.tsv"), report.toString(), 512 * 1024);
		return new SweepProgress(outcome, next, used);
	}

	private static String warmPause(ProofInput input, Path output, long heapMiB) throws IOException
	{
		if (!digest(AcademyCampaign.plain(input.program().resolve("index.tsv"))).equals(input.index())) { return "ACCEPTED_INDEX_MOVED"; }
		final int available = AcademyCampaign.availableSlots(1, heapMiB, true, true);
		if (available < 1) { return available == -2 ? "PAUSED_MEMORY" : "PAUSED_RESOURCES"; }
		return Files.getFileStore(output).getUsableSpace() < 20L * 1024 * 1024 * 1024 + 2L * AcademyCampaign.RESULT_LIMIT ? "PAUSED_STORAGE" : "";
	}

	private static SweepProgress warmInitialSweep(ProofInput input, Path units, Path reserves, Path output, Path stop, int limit,
		AcademyActors.WorldBaseline idle, AcademyInitialFamilyAgenda072 agenda, List<AcademyInitialFamilyAgenda072.Page> pages,
		Stage phase, int start, int budget) throws Exception
	{
		final String agendaPin = digest(input.orderTable());
		final String phaseName = phase == null ? "INDEPENDENT_FAMILY_GATES" : phase.name();
		Files.createDirectory(output);
		final var preparedPages = new HashMap<Integer, List<InitialFamily>>();
		final var frame = new StringWriter();
		try (var out = new BufferedWriter(frame))
		{
			row(out, "ACADEMY_INITIAL_WARM_SWEEP/1", input.plan(), input.index(), input.reader(), agendaPin, phaseName,
				limit, pages.get(start).cursor(), budget, "NO_COURSE_CREDIT");
		}
		AcademyCourseStorage.seal(output.resolve("sweep.tsv"), frame.toString(), 1024);
		int current = start, remaining = budget, pagesSinceArm = 0;
		long completed = 0;
		String blocked = "";
		final long heapMiB = Math.ceilDiv(Runtime.getRuntime().maxMemory(), 1024L * 1024L);
		while (remaining > 0 && pagesSinceArm < pages.size() && Files.notExists(stop, NOFOLLOW_LINKS))
		{
			blocked = warmPause(input, output, heapMiB);
			if (!blocked.isEmpty()) { break; }
			// Reserve full page budgets before dispatch. Never cross the end of a sweep,
			// reuse a fixture concurrently, or publish a cursor out of order.
			final var work = new ArrayList<List<InitialFamily>>();
			final var reserved = new HashSet<String>();
			final int window = pool == null || phase == null ? 1 : Math.min(4, Math.max(1, remaining / limit));
			for (int j = 0; j < window && current + j < pages.size() && pagesSinceArm + j < pages.size(); j++)
			{
				final int index = current + j;
				var families = preparedPages.get(index);
				if (families == null)
				{
					families = initialFamilies(input, units, reserves, pages.get(index).units());
					require(phase == null || families.stream().allMatch(family -> input.primitiveSweep() ? family.primitiveCohort() : family.observedLaw()),
						"the sealed page must support the requested independent phase sweep");
					preparedPages.put(index, families);
				}
				if (window > 1)
				{
					final var keys = new HashSet<String>();
					for (var family : families) { keys.addAll(fixtureIds(family, phase)); }
					if (!java.util.Collections.disjoint(keys, reserved)) { break; }
					reserved.addAll(keys);
				}
				work.add(families);
			}
			if (pool != null && phase != null && pool.resize(work.stream().mapToInt(List::size).sum(), phaseName, pages.get(current).cursor()) == 0)
			{
				blocked = "PAUSED_RESOURCES";
				break;
			}
			final int allowance = Math.min(limit, remaining);
			final var results = new ArrayList<java.util.concurrent.FutureTask<Integer>>();
			try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor())
			{
				for (int j = 0; j < work.size(); j++)
				{
					final Path child = output.resolve("page-" + (completed + j));
					final var page = pages.get(current + j);
					final var families = work.get(j);
					final var task = new java.util.concurrent.FutureTask<>(() -> initialBatch(input, families, child,
						allowance, idle, System.nanoTime(), cpuMillis(), agenda, page, phase));
					results.add(task);
					if (work.size() == 1) { task.run(); } else { executor.execute(task); }
				}
				for (var result : results)
				{
					final var page = pages.get(current);
					final Path child = output.resolve("page-" + completed);
					final int used = result.get();
					remaining -= used;
					pagesSinceArm = used == 0 ? pagesSinceArm + 1 : 0;
					current = (current + 1) % pages.size();
					final var position = String.join("\t", "ACADEMY_INITIAL_SWEEP_PAGE/1", input.plan(), agendaPin, phaseName,
						Long.toString(completed), Integer.toString(page.cursor()), Integer.toString(pages.get(current).cursor()), Integer.toString(used),
						Integer.toString(remaining), digest(child.resolve("summary.tsv"))) + "\n";
					AcademyCourseStorage.seal(child.resolve("position.tsv"), position, 1024);
					if (pool != null && phase != null) { pool.pageCommitted(pages.get(current).cursor()); }
					completed++;
				}
			}
		}
		final String boundary = Files.exists(stop, NOFOLLOW_LINKS) ? "STOP_AT_PAGE_BOUNDARY"
			: !blocked.isEmpty() ? blocked : remaining == 0 ? "PHYSICAL_ARM_BUDGET" : EXHAUSTED;
		final var record = String.join("\t", "ACADEMY_INITIAL_SWEEP_BOUNDARY/1", input.plan(), input.index(), input.reader(), agendaPin, phaseName,
			boundary, Long.toString(completed), Integer.toString(budget - remaining), Integer.toString(pages.get(current).cursor()),
			"NO_COURSE_CREDIT") + "\n";
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), record, 1024);
		return new SweepProgress(boundary, pages.get(current).cursor(), budget - remaining);
	}

	static boolean workerEof(String diagnostic)
	{
		final String text = diagnostic.stripTrailing();
		return text.substring(text.lastIndexOf('\n') + 1).equals(
			"java.util.concurrent.ExecutionException: java.util.concurrent.ExecutionException: java.io.EOFException");
	}

	// Explicit operator recovery. A claim is never removed or executed twice. The failed process
	// must have exited and its original diagnostic and exact issued job must both be identified.
	private static void recoverCleanup(ProofInput input, Path bank, String recovery, String refusalUnit) throws Exception
	{
		final String[] pins = recovery.split(",", -1);
		require(pins.length == 3 && Arrays.stream(pins).allMatch(pin -> pin.matches("[a-f0-9]{64}")), "fixture, claim and error pins");
		final var error = AcademyCampaign.plain(Path.of(System.getProperty("phantom.academy.cleanupError")));
		require(Files.size(error) <= 4 * 1024 * 1024 && digest(error).equals(pins[2]), "exact worker diagnostic");
		final String diagnostic = new String(Files.readAllBytes(error), StandardCharsets.ISO_8859_1);
		final boolean eof = Boolean.getBoolean("phantom.academy.cleanupEof");
		final boolean refusal = refusalUnit != null;
		final Stage stage = refusal ? Stage.QUALIFICATION : Stage.FIT;
		final var issue = AcademyInitialEvidence072.issued(input.root()).get(pins[0]);
		require(issue != null && issue.stage() == stage && issue.plan().equals(input.plan()), "original primitive issue");
		String scope = input.fitScope();
		if (refusal)
		{
			require(!eof && refusalUnit.matches("[a-f0-9]{64}") && diagnostic.contains("java.lang.IllegalArgumentException: ACADEMY_NATIVE_RESULT")
				&& diagnostic.contains("AcademyCampaign$Result.<init>(") && diagnostic.contains("AcademyScenario066.refused(")
				&& diagnostic.contains("AcademyScenario066.observeInitialPrimitive(") && diagnostic.contains("AcademyFamilyScheduler072.advanceObservedLaw(")
				&& diagnostic.contains("ACADEMY_DISCOVERY_PLAN worker reported a native failure"), "invalid native refusal diagnostic");
			// The fixture issue may name an earlier shared reader. Rebuild this reader's solo scope from its frozen FIT proof.
			final var family = input.withUnit(refusalUnit, input.reader());
			final String fitPin = frozenObservedLaw(family, input.root().resolve("initial-observed-law-proofs"), Stage.FIT, "-");
			require(!fitPin.isEmpty(), "frozen observed law before qualification");
			scope = observedLawScope(family, stage, fitPin, "-");
		}
		else
		{
			require(issue.scope().equals(scope), "original FIT scope");
			require(eof ? workerEof(diagnostic) : diagnostic.contains("ACADEMY_WORKER_QUARANTINED") && diagnostic.contains("NATIVE_WORK_DRAIN_TIMEOUT")
				&& diagnostic.contains("cast-launch:RESERVED") && diagnostic.contains("observeInitialPrimitive"), "native cleanup incident");
		}
		final var claim = AcademyCampaign.plain(bank.resolve(pins[1] + ".claim"));
		require(Files.isRegularFile(claim, NOFOLLOW_LINKS) && Files.size(claim) == 0
			&& Files.notExists(bank.resolve(pins[1] + ".tsv"), NOFOLLOW_LINKS)
			&& Files.notExists(bank.resolve(pins[1] + ".preflight"), NOFOLLOW_LINKS), "unconsumed native claim");
		try (var in = reader(input.orderTable()))
		{
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (f.length != 9 || !f[0].equals(stage.name()) || !f[1].equals("PRIMITIVE") || !f[3].equals(pins[0])
					|| refusal && !List.of(f[8].split(",")).contains(refusalUnit)) { continue; }
				final var order = decodeOrder(f, input.index(), stage, Long.parseLong(f[5]));
				final var block = input.resolve(List.of(order)).getFirst();
				final var job = block.job(false);
				if (!observationKey(scope, block, job).equals(pins[1])) { continue; }
				require(block.preparedRank() == null, "original plain primitive");
				require(!refusal || job.recipe().setup() != null && job.recipe().setup().pairedRaidRecovery(), "paired raid recovery job");
				final var aborted = refusal ? AcademyFamilyPool072.raidRefusal() : eof ? AcademyFamilyPool072.ownerLost() : AcademyFamilyPool072.cleanupAbort();
				final var body = AcademyCampaignWorker.encode(scope, job, aborted);
				AcademyCampaignWorker.decode(body, scope, job);
				AcademyCourseStorage.seal(bank.resolve(pins[1] + ".tsv"), CombatTrainingCourseLedger.seal(
					new Forecast("-", "-", "-").encode("") + body), AcademyCampaign.RESULT_LIMIT + 256);
				require(readObservation(bank, scope, block, false).result().outcome().equals(aborted.outcome()),
					"aborted observation carries no credit");
				System.out.println("ACADEMY_CLEANUP_RECOVERED claim=" + pins[1] + " credit=NONE");
				return;
			}
		}
		throw new IOException("cleanup claim not in sealed " + stage + " agenda");
	}

	private static int advanceOne(InitialFamily item, Path bank, Path result, int allowance,
		AcademyActors.WorldBaseline idle, Stage observedPhase) throws Exception
	{
		final var family = item.input();
		final var guard = item.guard();
		return item.observedLaw() ? advanceObservedLaw(family, guard, bank, result, allowance, idle, observedPhase)
			: item.swingPanel() ? advanceEffectOutcome(family, guard, bank, result, allowance, idle)
			: guard == null ? advancePolicyFamily(family, result, allowance, idle).attempts()
				: advanceMechanical(family, guard, bank, result, allowance, idle, observedPhase);
	}

	private static Set<String> fixtureIds(InitialFamily family, Stage stage) throws IOException
	{
		require(family.primitiveCohort(), "parallel workers only receive primitive phase orders");
		final var ids = new HashSet<String>();
		for (var order : family.input().orders(stage)) { ids.add(order.fixture()); }
		for (var order : family.guard().reserves().values()) { ids.add(order.fixture()); }
		return ids;
	}

	private static int[] parallelPage(List<InitialFamily> families, Path bank, Path output, int limit,
		AcademyActors.WorldBaseline idle, Stage stage) throws Exception
	{
		final var fixtures = new ArrayList<Set<String>>();
		for (var family : families) { fixtures.add(fixtureIds(family, stage)); }
		final int[] counts = new int[families.size()];
		try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor())
		{
			for (var group : AcademyFamilyPool072.batches(fixtures))
			{
				final var tasks = new ArrayList<java.util.concurrent.Future<Integer>>();
				for (int index : group)
				{
					final var family = families.get(index);
					final int allowance = limit / counts.length + (index < limit % counts.length ? 1 : 0);
					tasks.add(executor.submit(() -> advanceOne(family, bank, output.resolve(family.input().unit() + ".tsv"),
						allowance, idle, stage)));
				}
				for (int i = 0; i < tasks.size(); i++) { counts[group.get(i)] = tasks.get(i).get(); }
			}
		}
		return counts;
	}

	private static int initialBatch(ProofInput input, List<InitialFamily> families, Path output, int limit,
		AcademyActors.WorldBaseline idle, long start, long startCpu, AcademyInitialFamilyAgenda072 agenda,
		AcademyInitialFamilyAgenda072.Page page, Stage observedPhase) throws Exception
	{
		Files.createDirectory(output);
		final var bank = input.root().resolve("initial-fit-observations");
		int consumed = 0;
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_INITIAL_BATCH/2", input.plan(), input.index(), input.reader(), "NO_COURSE_CREDIT");
			row(out, "unit", "work", "freshNativeWork", "result", "resultSha256");
			final int[] counts = pool != null && observedPhase != null && limit >= families.size()
				? parallelPage(families, bank, output, limit, idle, observedPhase) : null;
			for (int i = 0; i < families.size(); i++)
			{
				final var item = families.get(i);
				final var family = item.input();
				final var guard = item.guard();
				final Path result = output.resolve(family.unit() + ".tsv");
				final int allowance = counts == null ? Math.ceilDiv(limit - consumed, families.size() - i)
					: limit / counts.length + (i < limit % counts.length ? 1 : 0);
				final boolean single = item.singleEffect();
				final int fresh = counts == null ? advanceOne(item, bank, result, allowance, idle, observedPhase) : counts[i];
				require(fresh >= 0 && fresh <= allowance, "the batch shares one physical-arm limit");
				consumed += fresh;
				row(out, family.unit(), single ? Execution.EFFECT_OBSERVATION : guard == null ? Work.POLICY : guard.work(),
					fresh, result.getFileName(), digest(result));
			}
			row(out, "totals", consumed, limit, families.size(), elapsedMillis(start), cpuSince(startCpu));
			if (observedPhase != null) { row(out, input.primitiveSweep() ? "primitivePhaseSweep" : "observedLawSweep", observedPhase, "EARLIER_PHASES_REPLAY_ONLY"); }
			if (page != null)
			{
				final var pin = digest(input.orderTable());
				row(out, "autoCursor", page.cursor(), page.next(), page.executable(), pin);
				if (limit == 0) { agenda.write(output.resolve("family-agenda.tsv"), input.plan(), input.index(), pin); }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), report.toString(), 64 * 1024);
		return consumed;
	}

	private static int advanceMechanical(ProofInput input, MechanicalAdmission guard, Path bank, Path output,
		int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		return advanceMechanical(input, guard, bank, output, limit, idle, null);
	}

	private static int advanceMechanical(ProofInput input, MechanicalAdmission guard, Path bank, Path output,
		int limit, AcademyActors.WorldBaseline idle, Stage selectedPhase) throws Exception
	{
		final var agenda = new ArrayList<Order>();
		for (Stage stage : Stage.values())
		{
			requireIndependentPanel(input.strata(), input.unit(), stage);
			agenda.addAll(input.orders(stage));
		}
		requireMechanicalOrders(agenda); // The same fixture must never join two phases.
		final var all = input.blocks(agenda, guard);
		final var proofs = input.root().resolve("initial-mechanical-proofs");
		if (Files.notExists(proofs, NOFOLLOW_LINKS)) { Files.createDirectory(proofs); }
		AcademyCampaign.plain(proofs);
		String fitPin = "-", qualPin = "-";
		int consumed = 0;
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_MECHANICAL_BATCH/1", input.plan(), input.index(), input.reader(), input.unit(), "NO_COURSE_CREDIT");
			row(out, "stage", "boundary", "freshAttempts", "proof", "proofSha256");
			for (Stage stage : Stage.values())
			{
				if (selectedPhase != null && stage.ordinal() > selectedPhase.ordinal()) { break; }
				final String scope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
				final var current = new WorkBlocks(all.primary().stream().filter(block -> block.order().stage() == stage).toList(), all.reserve());
				final int before = consumed;
				boolean pending = false;
				for (var block : current.primary())
				{
					var observation = readMechanicalObservation(input, bank, scope, block, fitPin, qualPin);
					if (observation == null)
					{
						if (consumed == limit || selectedPhase != null && selectedPhase != stage) { pending = true; break; }
						final String authorizedScope = input.primitiveSweep() ? primitiveObservationScope(input, block, scope, fitPin, qualPin) : scope;
						AcademyInitialEvidence072.issue(input.root(), block.order().fixture(), stage, input.plan(), authorizedScope);
						observation = observe(bank, authorizedScope, block, block.stockFirst(), idle);
						consumed++;
					}
					final var reserve = current.reserve().get(block.order().fixture());
					if (reserve == null || !guard.mayUseReserve(observation.result())
						|| readObservation(bank, scope, reserve, reserve.stockFirst()) != null) { continue; }
					if (consumed == limit || selectedPhase != null && selectedPhase != stage) { pending = true; break; }
					AcademyInitialEvidence072.issue(input.root(), reserve.order().fixture(), stage, input.plan(), scope);
					observe(bank, scope, reserve, reserve.stockFirst(), idle);
					consumed++;
				}
				final var assessment = assess(input, guard, stage, fitPin, qualPin, current);
				final var proof = proofPath(input, proofs, stage);
				if (!assessment.accepted())
				{
					require(Files.notExists(proof, NOFOLLOW_LINKS), "published mechanical proof lost its evidence");
					row(out, stage, pending ? "WAITING_FOR_RESERVED_OBSERVATIONS" : "PANEL_NOT_ADMITTED", consumed - before, "-", "-");
					break;
				}
				AcademyCourseStorage.seal(proof, assessment.canonical(), 128 * 1024);
				final String pin = digest(proof);
				row(out, stage, "ACCEPTED", consumed - before, input.root().relativize(proof), pin);
				if (stage == Stage.FIT) { fitPin = pin; }
				if (stage == Stage.QUALIFICATION) { qualPin = pin; }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output, report.toString(), 4096);
		return consumed;
	}

	private static Path proofPath(ProofInput input, Path directory, Stage stage)
	{
		return directory.resolve(PhantomCombatScenarioGenerator.digest(input.plan() + "\n" + input.unit() + "\n" + stage) + ".tsv");
	}

	private record KernelCandidate(Order order, Set<String> strata) { }
	private record KernelSource(Path plan, String pin, List<String> manifest, Path currentMembers, Path issued) { }
	private record KernelReceipt(String sha, String status, AcademyInitialRoll072.Draw draw) { }
	private record RetainedKernel(String fixture, long seed, Set<String> strata, KernelReceipt receipt) { }
	private record KernelRun(Map<Stage, String> proofs, int fresh, int observed) { }
	private record RollFamily(ProofInput input, MechanicalAdmission guard, int dedicated, int bridgeDedicated, int bridgeWitnesses) { }

	private static KernelSource kernelSource(ProofInput input, Path plan, List<String> current, Path prior, String pin) throws IOException
	{
		final var previous = AcademyCampaign.plain(prior);
		require(previous.startsWith(input.root()) && !previous.equals(input.root()) && !previous.equals(plan), "owned previous stock kernel plan");
		final var summary = manifest(previous, pin, AcademyInitialCurriculum072.SCHEMA);
		for (String key : List.of("index", "sourceWave", "catalogue", "preparedRankSource"))
		{ require(field(current, key).equals(field(summary, key)), "retained kernel source " + key); }
		require(digest(table(plan, current, "original-blind.tsv")).equals(digest(table(previous, summary, "original-blind.tsv"))),
			"retained kernel cannot change original blind inputs");
		final String[] old = field(summary, "environment").split("\t", -1);
		final String[] next = field(current, "environment").split("\t", -1);
		require(old.length == 3 && next.length == 3 && old[1].equals(next[1]) && old[2].equals(next[2])
			&& (old[0].equals(next[0]) || old[0].equals(field(current, "stockInitialPreparationEngineParent"))),
			"retained kernel requires identical native roll semantics and stock inputs");
		return new KernelSource(previous, pin, summary, table(plan, current, "initial-members.tsv.gz"),
			table(plan, current, "issued-fixtures.tsv"));
	}

	private static Map<Stage, List<KernelCandidate>> kernelCandidates(String index, String unit, Path table) throws IOException
	{
		final var stages = new java.util.EnumMap<Stage, List<KernelCandidate>>(Stage.class);
		final var fixtures = new HashSet<String>();
		final var seeds = new HashSet<Long>();
		try (var in = reader(table))
		{
			header(in, AcademyInitialCurriculum072.ROLL_CANDIDATE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7, "stock kernel candidate columns");
				if (!f[0].equals(unit)) { continue; }
				final var stage = Stage.valueOf(f[1]);
				final var objective = AcademyObjectivePlan.decode(f[2]);
				final long seed = Long.parseLong(f[4]);
				require(objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[3]) && fixtures.add(f[3])
					&& seeds.add(seed) && seed == AcademyInitialCurriculum072.orderSeed(index, stage, Execution.PRIMITIVE, f[3], f[2], 0),
					"independent phase-local stock kernel input");
				final var order = new Order(stage, Execution.PRIMITIVE, objective, f[3], 0, seed, Integer.parseInt(f[5]), unit);
				final var strata = Set.copyOf(List.of(f[6].split("\\|", -1)));
				require(!strata.contains(""), "stock kernel candidate strata");
				stages.computeIfAbsent(stage, unused -> new ArrayList<>()).add(new KernelCandidate(order, strata));
			}
		}
		return stages;
	}

	private static KernelReceipt kernelReceipt(Path path, String phase, Order order) throws IOException
	{
		final var recorded = AcademyCampaign.plain(path);
		require(Files.size(recorded) <= 1024, "bounded stock kernel receipt");
		final var fields = CombatTrainingCourseLedger.checked(Files.readString(recorded)).stripTrailing().split("\t", -1);
		require(fields.length == 6 && fields[0].equals(phase) && fields[1].equals(order.fixture())
			&& fields[2].equals(Long.toString(order.seed())) && fields[3].matches("[A-Z0-9_]{1,112}"), "sealed stock kernel input");
		AcademyInitialRoll072.Draw draw = null;
		if (fields[3].equals("STOCK_KERNEL_DRAW") || fields[3].equals("STOCK_KERNEL_DETERMINISTIC"))
		{
			final double probability = Double.parseDouble(fields[4]);
			require(probability >= 0 && probability <= 1 && Double.toHexString(probability).equals(fields[4])
				&& (fields[5].equals("true") || fields[5].equals("false")), "one native kernel draw");
			draw = new AcademyInitialRoll072.Draw(probability, Boolean.parseBoolean(fields[5]));
			require(fields[3].equals("STOCK_KERNEL_DRAW") ? draw.stochastic()
				: !draw.stochastic() && draw.succeeded() == (probability == 1d), "deterministic witness is separate from stochastic samples");
		}
		else { require(fields[4].equals("-") && fields[5].equals("-"), "refusal cannot count as a stock draw"); }
		return new KernelReceipt(digest(recorded), fields[3], draw);
	}

	private static List<RetainedKernel> retainKernel(ProofInput input, MechanicalAdmission guard, KernelSource source, Path bank,
		Map<Stage, List<KernelCandidate>> agenda) throws IOException
	{
		if (source == null) { return List.of(); }
		final String reader = field(source.manifest(), "compiler");
		final String binding = PhantomCombatScenarioGenerator.digest(String.join("\n", LEGACY_ROLL_KERNEL,
			source.pin(), reader, input.unit(), guard.contract()));
		final String phase = PhantomCombatScenarioGenerator.digest(binding + "\n" + Stage.FIT + "\n-");
		final var issued = new HashSet<String>();
		try (var in = reader(source.issued()))
		{
			header(in, "fixture", "stage", "firstPlan", "firstEvidenceScope");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "sealed kernel issue rows");
				if (f[1].equals(Stage.FIT.name()) && f[2].equals(source.pin()) && f[3].equals(phase)) { issued.add(f[0]); }
			}
		}
		final var excluded = new HashSet<String>();
		if (issued.isEmpty()) { return List.of(); }
		for (var stage : List.of(Stage.QUALIFICATION, Stage.BLIND))
		{ agenda.get(stage).forEach(candidate -> excluded.add(candidate.order().fixture())); }
		final var candidates = kernelCandidates(input.index(), input.unit(),
			table(source.plan(), source.manifest(), AcademyInitialCurriculum072.ROLL_CANDIDATES)).getOrDefault(Stage.FIT, List.of());
		final var eligible = new HashSet<String>();
		try (var in = reader(source.currentMembers()))
		{
			header(in, "driver", "fixture", "legacyWork", "initialWork", "modelRules", "stockRanks", "proofUnits", "courseCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "current stock kernel memberships");
				if (issued.contains(f[1]) && List.of(f[6].split(",")).contains(input.unit())) { eligible.add(f[0]); }
			}
		}
		final var book = readRecipeBook(table(source.plan(), source.manifest(), RECIPES));
		final var ranks = readPreparedRanks(table(source.plan(), source.manifest(), AcademyInitialCurriculum072.PREPARED_RANKS));
		final var result = new ArrayList<RetainedKernel>();
		for (var candidate : candidates)
		{
			final var order = candidate.order();
			final String id = order.objective().id();
			if (!issued.contains(order.fixture()) || !eligible.contains(id)) { continue; }
			require(!excluded.contains(order.fixture()), "retained stock kernel FIT must remain outside independent phases");
			// The same rank-source manifest covers the old book. The new book lists only current reservations.
			final var currentRank = input.preparedRanks().get(id);
			if (currentRank != null && !currentRank.equals(ranks.get(id))) { continue; }
			final var entry = book.get(id);
			require(entry != null && entry.stage() == Stage.FIT && entry.executions().contains(Execution.PRIMITIVE), "retained kernel exact stock recipe");
			final var current = input.recipeBook().get(id);
			if (current != null && !current.encoded().equals(entry.encoded())) { continue; }
			final var recipe = block(order, entry.originalRecipe(), ranks);
			final var path = bank.resolve(PhantomCombatScenarioGenerator.digest(phase + "\n" + recipe.job(false).encode()) + ".tsv");
			if (Files.notExists(path, NOFOLLOW_LINKS)) { continue; }
			final var observed = kernelReceipt(path, phase, order);
			if (observed.draw() != null && observed.draw().stochastic())
			{ result.add(new RetainedKernel(order.fixture(), order.seed(), candidate.strata(), observed)); }
		}
		return List.copyOf(result);
	}

	private static KernelRun rollKernel(ProofInput input, MechanicalAdmission guard, Path candidates, KernelSource retainedSource,
		Path output, int limit,
		AcademyActors.WorldBaseline idle) throws Exception
	{
		final var agenda = kernelCandidates(input.index(), input.unit(), candidates);
		final var phaseStrata = new java.util.EnumMap<Stage, Set<String>>(Stage.class);
		for (Stage stage : Stage.values())
		{
			final var required = witnesses(input.strata(), input.unit(), stage).strata();
			final var available = agenda.getOrDefault(stage, List.of());
			final var covered = new HashSet<String>();
			for (var candidate : available) { covered.addAll(candidate.strata()); }
			require(!required.isEmpty() && available.size() >= AcademyInitialRoll072.PANEL && required.equals(covered),
				"independent stock kernel candidate coverage");
			phaseStrata.put(stage, required);
		}
		final var root = input.root().resolve("initial-roll-kernel");
		if (idle != null && Files.notExists(root, NOFOLLOW_LINKS)) { Files.createDirectory(root); }
		if (Files.exists(root, NOFOLLOW_LINKS)) { AcademyCampaign.plain(root); }
		final String base = String.join("\n", ROLL_KERNEL, input.plan(), input.reader(), input.unit(), guard.contract());
		final String binding = PhantomCombatScenarioGenerator.digest(retainedSource == null ? base : base + "\n" + retainedSource.pin());
		final var retained = retainKernel(input, guard, retainedSource, root, agenda);
		final var report = new StringWriter();
		final var acceptedPhases = new java.util.EnumMap<Stage, String>(Stage.class);
		int consumed = 0, observations = 0;
		String prior = "-";
		try (var out = new BufferedWriter(report))
		{
			row(out, ROLL_KERNEL + "/BATCH", input.plan(), input.index(), input.reader(), input.unit(), guard.contract(),
				"NO_COURSE_CREDIT", retainedSource == null ? "-" : retainedSource.pin());
			row(out, "stage", "boundary", "freshPreparations", "attempted", "retainedStockRolls", "stockRolls",
				"deterministicWitnesses", "reservations", "missingStrata", "gate", "proofSha256");
			for (Stage stage : Stage.values())
			{
				final String phase = PhantomCombatScenarioGenerator.digest(binding + "\n" + stage + "\n" + prior);
				final var pending = new HashSet<>(phaseStrata.get(stage));
				final var stageCandidates = agenda.get(stage);
				final var work = input.resolve(stageCandidates.stream().map(KernelCandidate::order).toList());
				final var samples = new ArrayList<AcademyInitialRoll072.Draw>();
				final var evidence = new StringWriter();
				final int before = consumed;
				int attempted = 0, deterministicWitnesses = 0;
				boolean contradicted = false;
				try (var detail = new BufferedWriter(evidence))
				{
					row(detail, ROLL_KERNEL, binding, stage, prior, "CONDITIONAL_STOCK_KERNEL_ONLY");
					final var used = new HashSet<String>();
					if (stage == Stage.FIT)
					{
						for (var sample : retained)
						{
							require(used.add(sample.fixture()), "one retained native draw per FIT fixture");
							samples.add(sample.receipt().draw());
							pending.removeAll(sample.strata());
							row(detail, "RETAINED_NATIVE_FIT", retainedSource.pin(), sample.fixture(), sample.seed(), sample.receipt().sha());
						}
					}
					for (int position = 0; position < work.size(); position++)
					{
						final var strata = stageCandidates.get(position).strata();
						// The full panel and its stopping point depend on lawful inputs, never on successes.
						if (samples.size() >= AcademyInitialRoll072.PANEL && java.util.Collections.disjoint(strata, pending)) { continue; }
						final var block = work.get(position);
						final var order = block.order();
						if (used.contains(order.fixture())) { continue; }
						final var skill = AcademyMechanisticModel.rank(order.objective().first(), order.objective().firstRank());
						require(AcademyInitialRoll072.supports(skill)
							&& AcademyInitialRoll072.family(order.objective(), skill).equals(guard.contract()), "same stock roll branch");
						final var path = root.resolve(PhantomCombatScenarioGenerator.digest(phase + "\n" + block.job(false).encode()) + ".tsv");
						if (idle != null && consumed < limit && Files.notExists(path, NOFOLLOW_LINKS))
						{
							AcademyInitialEvidence072.issue(input.root(), order.fixture(), stage, input.plan(), phase);
							Files.createFile(path.resolveSibling(path.getFileName() + ".claim"));
							final var observed = AcademyScenario066.observeStockRollKernel(block.job(false), order.objective(), block.preparedRank());
							AcademyActors.requireIdle(idle);
							StockCombatTrainingCapture.requireDatabaseFree();
							final var draw = observed.draw();
							final String record = String.join("\t", phase, order.fixture(), Long.toString(order.seed()), observed.status(),
								draw == null ? "-" : Double.toHexString(draw.probability()), draw == null ? "-" : Boolean.toString(draw.succeeded()));
							AcademyCourseStorage.seal(path, CombatTrainingCourseLedger.seal(record + "\n"), 1024);
							consumed++;
						}
						if (Files.notExists(path, NOFOLLOW_LINKS)) { break; }
						attempted++;
						final var recorded = kernelReceipt(path, phase, order);
						final var draw = recorded.draw();
						if (draw != null)
						{
							if (draw.stochastic()) { samples.add(draw); }
							else { deterministicWitnesses++; }
							pending.removeAll(strata);
						}
						row(detail, order.fixture(), order.seed(), recorded.sha(), recorded.status(),
							draw == null ? "-" : Double.toHexString(draw.probability()), draw == null ? "-" : draw.succeeded());
						if (recorded.status().equals("STOCK_KERNEL_BOUNDARY_MISMATCH"))
						{
							contradicted = true;
							break;
						}
					}
					row(detail, "samples", samples.size(), "deterministicWitnesses", deterministicWitnesses,
						"attempted", attempted, "reservations", work.size());
				}
				final var gate = AcademyBasicCalibration072.independentRollGate(samples);
				final int inherited = stage == Stage.FIT ? retained.size() : 0;
				observations += attempted;
				final boolean accepted = !contradicted && samples.size() >= AcademyInitialRoll072.PANEL && pending.isEmpty()
					&& gate == AcademyBasicCalibration072.Gate.MATCHED_RESERVED_SAMPLE;
				final var proof = root.resolve(phase + ".proof.tsv");
				if (!accepted)
				{
					require(Files.notExists(proof, NOFOLLOW_LINKS), "sealed stock kernel lost its evidence");
					row(out, stage, contradicted ? "COUNTEREXAMPLE" : "OPEN", consumed - before, attempted, inherited, samples.size(),
						deterministicWitnesses, work.size(), pending.size(), gate, "-");
					break;
				}
				if (idle == null && Files.notExists(proof, NOFOLLOW_LINKS))
				{
					row(out, stage, "PROOF_NOT_SEALED", 0, attempted, inherited, samples.size(), deterministicWitnesses,
						work.size(), pending.size(), gate, "-");
					break;
				}
				if (idle != null) { AcademyCourseStorage.seal(proof, evidence.toString(), 2 * 1024 * 1024); }
				require(Files.readString(AcademyCampaign.plain(proof)).equals(evidence.toString()), "reproducible independent stock kernel proof");
				prior = digest(proof);
				acceptedPhases.put(stage, prior);
				row(out, stage, "CALIBRATED_CONDITIONAL_STOCK_ROLL", consumed - before, attempted, inherited,
					samples.size(), deterministicWitnesses, work.size(), pending.size(), gate, prior);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		if (output != null) { AcademyCourseStorage.seal(output, report.toString(), 4096); }
		return new KernelRun(Map.copyOf(acceptedPhases), consumed, observations);
	}

	private static void rollFrontier(ProofInput input, Path units, Path candidates, KernelSource retained, String issuedReaders,
		boolean exact, Path output, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var ids = new TreeSet<String>();
		try (var in = reader(units))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "stock frontier proof unit");
				if (f[1].equals(Work.STOCK_ROLL.name())) { ids.add(f[0]); }
			}
		}
		final var agenda = new ArrayList<RollFamily>();
		for (String id : ids)
		{
			final var family = input.withUnit(id, input.reader());
			final var guard = mechanicalAdmission(units, null, id, input.index(), false);
			scoreRollFamily(family, guard, candidates, agenda);
		}
		agenda.sort(java.util.Comparator.<RollFamily>comparingInt(c -> c.dedicated() - c.bridgeDedicated()).reversed()
			.thenComparing(c -> c.input().unit()));
		if (exact)
		{
			thresholdFrontier(input, agenda, output);
			return;
		}
		final var evaluators = List.of(issuedReaders.split(",", -1));
		require(Set.copyOf(evaluators).size() == evaluators.size(), "unique issued kernel evaluators");
		Files.createDirectory(output);
		int consumed = 0, ready = 0, bridgeEligible = 0;
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_STOCK_ROLL_FRONTIER/1", input.plan(), input.index(), input.reader(), issuedReaders, "NO_COURSE_CREDIT");
			row(out, "unit", "contract", "kernelEvaluator", "boundary", "completedIndependentPhases", "freshPreparations",
				"dedicatedFullOrders", "dedicatedApplicationOrders", "reductionPendingApplication", "familyResultSha256");
			for (var item : agenda)
			{
				final var family = item.input();
				final Path result = output.resolve(family.unit() + ".tsv");
				final var prior = issuedRollReader(family, item.guard(), candidates, retained, evaluators);
				final String evaluator = prior == null ? family.reader() : prior.reader();
				final KernelRun run;
				final String boundary;
				if (prior != null)
				{
					run = rollKernel(prior, item.guard(), candidates, retained, result, 0, null);
					boundary = run.proofs().size() == Stage.values().length ? "READY_FOR_APPLICATION" : "RESUME_WITH_ISSUED_EVALUATOR";
				}
				else
				{
					run = rollKernel(family, item.guard(), candidates, retained, result, limit - consumed, idle);
					boundary = run.proofs().size() == Stage.values().length ? "READY_FOR_APPLICATION" : "KERNEL_OPEN";
				}
				final int displaced = run.proofs().size() == Stage.values().length ? item.dedicated() - item.bridgeDedicated() : 0;
				if (run.proofs().size() == Stage.values().length) { ready++; }
				consumed += run.fresh();
				bridgeEligible += displaced;
				row(out, family.unit(), item.guard().contract(), evaluator, boundary, run.proofs().size(), run.fresh(), item.dedicated(),
					item.bridgeDedicated(), displaced, digest(result));
			}
			row(out, "totals", agenda.size(), ready, consumed, bridgeEligible, "KERNEL_PROOF_IS_NOT_AN_APPLICATION_PROOF");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), report.toString(), 128 * 1024);
	}

	private static void thresholdFrontier(ProofInput input, List<RollFamily> agenda, Path output) throws IOException
	{
		final String engine = AcademyKnowledge.enginePin();
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_STOCK_THRESHOLD_FRONTIER/1", input.plan(), input.index(), input.reader(), engine, "NO_COURSE_CREDIT");
			row(out, "unit", "contract", "conditionalProbabilityProof", "requiredNativeApplicationWitnesses",
				"dedicatedApplicationOrders", "dedicatedFullOrders", "potentialFullOrdersAvoided");
			for (var item : agenda)
			{
				final var authority = AcademyInitialThreshold072.proof(item.guard().contract(), engine);
				row(out, item.input().unit(), item.guard().contract(), AcademyInitialThreshold072.AUTHORITY + authority,
					item.bridgeWitnesses(), item.bridgeDedicated(), item.dedicated(), item.dedicated() - item.bridgeDedicated());
			}
			final int witnesses = agenda.stream().mapToInt(RollFamily::bridgeWitnesses).sum();
			final int empiricalMinimum = agenda.size() * Stage.values().length * AcademyInitialRoll072.PANEL;
			row(out, "totals", agenda.size(), empiricalMinimum, 0, witnesses,
				agenda.stream().mapToInt(item -> item.dedicated() - item.bridgeDedicated()).sum(),
				"THREE_INDEPENDENT_NATIVE_APPLICATION_PHASES_REQUIRED");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		Files.createDirectory(output);
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), report.toString(), 128 * 1024);
	}

	private static ProofInput issuedRollReader(ProofInput input, MechanicalAdmission guard, Path candidates,
		KernelSource retained, List<String> evaluators) throws Exception
	{
		ProofInput issued = null;
		for (String evaluator : evaluators)
		{
			if (evaluator.equals(input.reader())) { continue; }
			final var prior = input.withReader(evaluator);
			final var run = rollKernel(prior, guard, candidates, retained, null, 0, null);
			if (run.observed() == 0 && run.proofs().isEmpty()) { continue; }
			require(issued == null, "conflicting issued roll batches need explicit evidence resolution");
			issued = prior;
		}
		return issued;
	}

	private static void scoreRollFamily(ProofInput family, MechanicalAdmission guard, Path candidates, List<RollFamily> agenda) throws IOException
	{
		require(guard.work() == Work.STOCK_ROLL && guard.ready().equals(EnumSet.allOf(Stage.class)), "all independent stock phases are reserved");
		final var pool = kernelCandidates(family.index(), family.unit(), candidates);
		int dedicated = 0, bridgeDedicated = 0, bridgeWitnesses = 0;
		for (Stage stage : Stage.values())
		{
			final var orders = family.orders(stage);
			dedicated += (int) orders.stream().filter(order -> !reusedStockRollOrder(order)).count();
			final var application = applicationOrders(orders, pool.get(stage), witnesses(family.strata(), family.unit(), stage).strata());
			bridgeDedicated += (int) application.stream().filter(order -> !reusedStockRollOrder(order)).count();
			bridgeWitnesses += application.size();
		}
		agenda.add(new RollFamily(family, guard, dedicated, bridgeDedicated, bridgeWitnesses));
	}

	private static List<Order> applicationOrders(List<Order> orders, List<KernelCandidate> candidates, Set<String> strata) throws IOException
	{
		final var features = new HashMap<String, Set<String>>();
		for (var candidate : candidates) { features.put(candidate.order().fixture(), candidate.strata()); }
		final var pending = new HashSet<>(strata);
		final var selected = new ArrayList<Order>();
		for (boolean shared : new boolean[] { true, false })
		{
			final var remaining = new ArrayList<>(orders.stream().filter(order -> reusedStockRollOrder(order) == shared).toList());
			while (!remaining.isEmpty() && (!pending.isEmpty() || selected.size() < AcademyInitialCurriculum072.PARITY_FIXTURES))
			{
				final var order = remaining.stream().max(java.util.Comparator.<Order>comparingLong(item ->
					features.getOrDefault(item.fixture(), Set.of()).stream().filter(pending::contains).count())
					.thenComparing(Order::fixture, java.util.Comparator.reverseOrder())).orElseThrow();
				final var covered = features.get(order.fixture());
				require(covered != null, "application fixture remains in the sealed stock roll candidate family");
				if (selected.size() >= AcademyInitialCurriculum072.PARITY_FIXTURES
					&& java.util.Collections.disjoint(pending, covered)) { break; }
				pending.removeAll(covered);
				selected.add(order);
				remaining.remove(order);
			}
		}
		require(pending.isEmpty() && selected.size() >= AcademyInitialCurriculum072.PARITY_FIXTURES,
			"application witness set covers the registered native strata");
		return List.copyOf(selected);
	}

	/** The exact threshold needs application witnesses in every stratum, not a sample to fit its probability. */
	private static Map<Stage, List<KernelCandidate>> plannedApplicationCandidates(ProofInput input) throws IOException
	{
		final var features = new EnumMap<Stage, Map<String, Set<String>>>(Stage.class);
		try (var in = reader(input.strata()))
		{
			header(in, "unit", "stage", "stratum", "witness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 4, "sealed stock application stratum");
				if (!fields[0].equals(input.unit())) { continue; }
				require(fields[3].matches("[a-f0-9]{64}"), "stock application needs an independent input in every named stratum");
				features.computeIfAbsent(Stage.valueOf(fields[1]), unused -> new HashMap<>())
					.computeIfAbsent(fields[3], unused -> new HashSet<>()).add(fields[2]);
			}
		}
		final var assigned = new HashSet<String>();
		final var agenda = new EnumMap<Stage, List<KernelCandidate>>(Stage.class);
		for (Stage stage : Stage.values())
		{
			final var declared = features.get(stage);
			require(declared != null && !declared.isEmpty(), "stock application reserves witnesses before all three phases");
			final var candidates = new ArrayList<KernelCandidate>();
			final var seen = new HashSet<String>();
			for (var order : input.orders(stage))
			{
				require(order.execution() == Execution.PRIMITIVE && order.replicate() == 0 && assigned.add(order.fixture()),
					"stock application uses distinct physical inputs in the original independent phases");
				seen.add(order.fixture());
				candidates.add(new KernelCandidate(order, Set.copyOf(declared.getOrDefault(order.fixture(), Set.of()))));
			}
			require(seen.containsAll(declared.keySet()) && candidates.size() >= AcademyInitialCurriculum072.PARITY_FIXTURES,
				"stock application witnesses belong to the sealed physical agenda");
			agenda.put(stage, List.copyOf(candidates));
		}
		return Map.copyOf(agenda);
	}

	private static boolean reusedStockRollOrder(Order order) { return order.units().contains(","); }

	static Map<String, String> continuousFamilies(Path plan, List<String> summary, String domain) throws IOException
	{
		final var families = new TreeMap<>(AcademyInitialNativeReduction072.units(plan, summary, "STOCK_ROLL"));
		families.values().removeIf(contract -> !AcademyInitialThreshold072.continuous(contract, domain));
		if (AcademyInitialThreshold072.observationEngine(field(summary, "environment")))
		{
			// The sealed candidate table contains only complete phase reservations. Leave an
			// incomplete family on its native frontier without blocking other stock families.
			final var ready = new HashMap<String, EnumSet<Stage>>();
			try (var in = reader(table(plan, summary, "initial-units.tsv")))
			{
				header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
				for (String line; (line = in.readLine()) != null;)
				{
					final var fields = line.split("\t", -1);
					require(fields.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "sealed stock phase row");
					if (families.containsKey(fields[0]) && fields[9].equals("0") && fields[10].equals("0"))
					{
						require(ready.computeIfAbsent(fields[0], unused -> EnumSet.noneOf(Stage.class)).add(Stage.valueOf(fields[6])),
							"one stock reservation per family and phase");
					}
				}
			}
			final var complete = EnumSet.allOf(Stage.class);
			families.keySet().removeIf(unit -> !complete.equals(ready.get(unit)));
		}
		return java.util.Collections.unmodifiableMap(families);
	}

	private record ApplicationScene(Block block, Set<String> strata, boolean preconditions)
	{
		double coveragePerSecond(Set<String> pending)
		{
			final var setup = block.recipe().setup();
			// Status casts run before the measured action. Prefer a cheaper input only when
			// it contributes to the same preregistered coverage; the parity gate is unchanged.
			final int preparation = setup == null ? 0 : 3 * setup.statuses().size();
			return (double) strata.stream().filter(pending::contains).count() / (block.order().seconds() + preparation);
		}
	}
	private record ApplicationObservation(String scope, Observation observation) { }

	private static void continuousApplication(ProofInput input, Map<String, String> families, String authority, Path candidates,
		Map<String, AcademyInitialNativeReduction072.ApplicationEvidence> evidence, Path output, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final String schema = AcademyInitialThreshold072.APPLICATION;
		final var bank = input.root().resolve("initial-roll-application");
		final var sharedBank = input.root().resolve("initial-fit-observations");
		if (idle != null && Files.notExists(bank, NOFOLLOW_LINKS)) { Files.createDirectory(bank); }
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		if (Files.exists(sharedBank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(sharedBank); }
		final var issues = AcademyInitialEvidence072.issued(input.root());
		final var pools = new ArrayList<Map<Stage, List<KernelCandidate>>>();
		for (String unit : families.keySet()) { pools.add(kernelCandidates(input.index(), unit, candidates)); }
		final var retired = new ArrayList<Order>();
		final var report = new StringWriter();
		String prior = "-";
		int issued = 0, complete = 0;
		try (var out = new BufferedWriter(report))
		{
			row(out, schema + "/BATCH", input.plan(), input.index(), input.reader(), input.unit(), schema, authority, "NO_COURSE_CREDIT");
			row(out, "stage", "boundary", "freshPreparations", "applicationWitnesses", "applicationStrata",
				"alreadySharedApplications", "dedicatedOrdersDisplaced", "proofSha256");
			for (Stage stage : Stage.values())
			{
				final var pending = new TreeSet<String>();
				final var orders = new TreeMap<String, Order>();
				for (String unit : families.keySet())
				{
					pending.add("family=" + unit);
					pending.addAll(witnesses(input.strata(), unit, stage).strata());
					for (var order : input.withUnit(unit, input.reader()).orders(stage))
					{
						final var previous = orders.putIfAbsent(order.fixture(), order);
						require(previous == null || previous.equals(order), "one physical application per fixture in its reserved phase");
					}
				}
				final String scope = applicationScope(input.plan(), input.reader(), input.unit(), stage, authority, prior);
				final String gameplayScope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
				final var proof = bank.resolve(scope + ".proof.tsv");
				final var scenes = new TreeMap<String, ApplicationScene>();
				for (var pool : pools)
				{
					for (var candidate : pool.getOrDefault(stage, List.of()))
					{
						final var order = candidate.order();
						final var recipe = input.recipeBook().get(order.objective().id());
						if (recipe == null || recipe.stage() != stage || !recipe.executions().contains(order.execution())) { continue; }
						final var rank = AcademyMechanisticModel.rank(order.objective().first(), order.objective().firstRank());
						require(AcademyInitialRoll072.supports(rank)
							&& AcademyInitialRoll072.family(order.objective(), rank).equals(families.get(order.units())),
							"application candidate stays inside the reviewed stock branch");
						final var features = new TreeSet<>(candidate.strata());
						features.add("family=" + order.units());
						final var scene = new ApplicationScene(input.resolve(List.of(order)).getFirst(), features,
							rank.hasCastPreconditions() || rank.hasItemCastPreconditions());
						require(scenes.putIfAbsent(order.fixture(), scene) == null,
							"one independent native recipe per reserved application");
					}
				}
				final int conditions = pending.size(), before = issued;
				final var retained = new java.util.LinkedHashSet<String>();
				final var witness = new StringWriter();
				final boolean frozen = Files.exists(proof, NOFOLLOW_LINKS);
				try (var detail = new BufferedWriter(witness))
				{
					row(detail, schema, scope, stage, authority, prior, "ATTRIBUTION_ONLY");
					if (frozen)
					{
						require(Files.size(AcademyCampaign.plain(proof)) <= 128 * 1024L, "bounded joint application");
						for (String line : Files.readAllLines(proof).stream().skip(1).toList())
						{
							final var f = line.split("\t", -1);
							require(f.length == 6 && scenes.containsKey(f[0]) && f[5].matches("[a-f0-9]{64}"), "exact retained joint witness");
							final var scene = scenes.get(f[0]);
							final var sample = applicationObservation(input, scene, issues.get(f[0]), evidence.get(f[0]),
								bank, sharedBank, scope, gameplayScope, f[5]);
							require(sample != null, "sealed joint witness has its exact native observation");
							recordApplication(detail, scene, sample, families, retained, pending);
						}
					}
					else
					{
						final var samples = new TreeMap<String, ApplicationObservation>();
						final var attempted = new HashSet<String>();
						for (var entry : scenes.entrySet())
						{
							final var sample = applicationObservation(input, entry.getValue(), issues.get(entry.getKey()), evidence.get(entry.getKey()),
								bank, sharedBank, scope, gameplayScope, "");
							if (sample != null) { samples.put(entry.getKey(), sample); }
						}
						while (!pending.isEmpty())
						{
							final var candidate = scenes.entrySet().stream()
								.filter(entry -> !retained.contains(entry.getKey())
									&& (samples.containsKey(entry.getKey()) || idle != null && !issues.containsKey(entry.getKey())
										&& !attempted.contains(entry.getKey()))
									&& !java.util.Collections.disjoint(entry.getValue().strata(), pending))
								.min(java.util.Comparator.<Map.Entry<String, ApplicationScene>, Boolean>comparing(entry -> !samples.containsKey(entry.getKey()))
									.thenComparingDouble(entry -> -entry.getValue().coveragePerSecond(pending))
									.thenComparing(entry -> entry.getValue().preconditions())
									.thenComparing(entry ->
									{
										final var physical = orders.get(entry.getKey());
										return physical == null || !reusedStockRollOrder(physical);
									})
									.thenComparing(Map.Entry::getKey)).orElse(null);
							if (candidate == null) { break; }
							var sample = samples.get(candidate.getKey());
							if (sample == null)
							{
								if (issued >= limit) { break; }
								final var block = candidate.getValue().block();
								attempted.add(candidate.getKey());
								AcademyInitialEvidence072.issue(input.root(), candidate.getKey(), stage, input.plan(), scope);
								sample = new ApplicationObservation(scope, observe(bank, scope, block, block.stockFirst(), idle));
								issued++;
								if (beforeApplication(sample.observation().result())) { continue; }
							}
							recordApplication(detail, candidate.getValue(), sample, families, retained, pending);
						}
					}
				}
				final long shared = retained.stream().map(orders::get).filter(java.util.Objects::nonNull)
					.filter(AcademyFamilyScheduler072::reusedStockRollOrder).count();
				if (!pending.isEmpty() || retained.size() < AcademyInitialCurriculum072.PARITY_FIXTURES || !frozen && idle == null)
				{
					require(!frozen, "sealed joint application must still cover its exact phase");
					System.out.println("Pending joint application " + stage + ": " + pending + "; witnesses=" + retained.size());
					row(out, stage, "APPLICATION_WITNESSES_PENDING", issued - before, retained.size(), conditions, shared, 0, "-");
					break;
				}
				if (idle != null) { AcademyCourseStorage.seal(proof, witness.toString(), 128 * 1024); }
				require(Files.readString(AcademyCampaign.plain(proof)).equals(witness.toString()), "reproducible joint native application");
				prior = digest(proof);
				final var displaced = orders.values().stream().filter(order -> !reusedStockRollOrder(order) && !retained.contains(order.fixture())).toList();
				retired.addAll(displaced);
				complete++;
				row(out, stage, "APPLICATION_ATTRIBUTED", issued - before, retained.size(), conditions, shared, displaced.size(), prior);
			}
			final boolean accepted = complete == Stage.values().length;
			row(out, "admittedDisplacedOrders", accepted ? retired.size() : 0, "CONDITIONAL_STOCK_MODEL_ONLY");
			if (accepted)
			{
				row(out, "displacedStage", "driver", "fixture", "seed", "unit");
				for (var order : retired) { row(out, order.stage(), order.objective().id(), order.fixture(), order.seed(), order.units()); }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output, report.toString(), 512 * 1024);
	}

	private static boolean beforeApplication(Result result)
	{
		return AcademyInitialEvidence072.mayUseAdmissionReserve(result)
			|| result.opening() == null && result.actions().isEmpty() && result.atoms().isEmpty()
			&& (result.outcome().equals("UNSUPPORTED_PRIMITIVE_CONTEXT_UNAVAILABLE") || result.outcome().equals("UNSUPPORTED_NATIVE_CAST_CONDITION"));
	}

	static String applicationScope(String plan, String trainer, String domain, Stage stage, String authority, String prior)
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\n", AcademyInitialThreshold072.APPLICATION, plan, trainer, domain,
			stage.name(), authority, prior));
	}

	private static ApplicationObservation applicationObservation(ProofInput input, ApplicationScene scene, AcademyInitialEvidence072.Issue issue,
		AcademyInitialNativeReduction072.ApplicationEvidence evidence, Path bank, Path sharedBank,
		String scope, String gameplayScope, String frozenScope) throws IOException
	{
		final var block = scene.block();
		require(issue == null || issue.stage() == block.order().stage(), "application can only reuse the original independent phase");
		final String issuedScope = issue != null && issue.plan().equals(input.plan()) ? issue.scope() : scope;
		if (frozenScope.isEmpty() || frozenScope.equals(gameplayScope))
		{
			final var observation = readObservation(sharedBank, gameplayScope, block, block.stockFirst());
			if (observation != null && (observation.result().opening() != null || !frozenScope.isEmpty()))
			{ return new ApplicationObservation(gameplayScope, observation); }
		}
		if (evidence != null && (frozenScope.isEmpty() || frozenScope.equals(evidence.scope())))
		{
			require(evidence.stage() == block.order().stage() && evidence.seed() == block.order().seed(), "same independent historical application");
			final var observation = readObservation(bank, evidence.scope(), block, block.stockFirst());
			require(observation != null && observation.pin().equals(evidence.pin()), "exact retained native application receipt");
			return new ApplicationObservation(evidence.scope(), observation);
		}
		if (frozenScope.isEmpty() || frozenScope.equals(issuedScope))
		{
			final var observation = readObservation(bank, issuedScope, block, block.stockFirst());
			if (observation != null && (observation.result().opening() != null || !frozenScope.isEmpty()))
			{ return new ApplicationObservation(issuedScope, observation); }
		}
		return null;
	}

	private static void recordApplication(BufferedWriter detail, ApplicationScene scene, ApplicationObservation sample,
		Map<String, String> families, Set<String> retained, Set<String> pending) throws IOException
	{
		final var order = scene.block().order();
		final var observation = sample.observation();
		require(retained.add(order.fixture())
			&& AcademyInitialRoll072.attributedOutcome(order.objective(), observation.result(), families.get(order.units())) != null,
			"joint witness must reach the exact attributed native stock invocation");
		pending.removeAll(scene.strata());
		row(detail, order.fixture(), order.seed(), observation.pin(), observation.result().outcome(), "STOCK_INVOCATION_WITNESSED", sample.scope());
	}

	private static void rollBridge(ProofInput input, MechanicalAdmission guard, Path candidates, KernelSource retained,
		String kernelReader, String exactThreshold, Path output, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var kernels = exactThreshold.isEmpty() ? rollKernel(input.withReader(kernelReader), guard, candidates, retained, null, 0, null).proofs()
			: Map.of(Stage.FIT, exactThreshold, Stage.QUALIFICATION, exactThreshold, Stage.BLIND, exactThreshold);
		require(kernels.size() == Stage.values().length, "conditional stock kernel proof required before application");
		final String authority = exactThreshold.isEmpty() ? kernelReader : AcademyInitialThreshold072.AUTHORITY + exactThreshold;
		final var agenda = !exactThreshold.isEmpty() && !guard.ready().equals(EnumSet.allOf(Stage.class))
			? plannedApplicationCandidates(input) : kernelCandidates(input.index(), input.unit(), candidates);
		final var bank = input.root().resolve("initial-roll-application");
		final var sharedBank = input.root().resolve("initial-fit-observations");
		if (idle != null && Files.notExists(bank, NOFOLLOW_LINKS)) { Files.createDirectory(bank); }
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		if (Files.exists(sharedBank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(sharedBank); }
		final var retired = new ArrayList<Order>();
		final var report = new StringWriter();
		String prior = "-";
		int issued = 0, complete = 0;
		try (var out = new BufferedWriter(report))
		{
			row(out, ROLL_BRIDGE + "/BATCH", input.plan(), input.index(), input.reader(), input.unit(), guard.contract(), authority, "NO_COURSE_CREDIT");
			row(out, "stage", "boundary", "freshPreparations", "applicationWitnesses", "reservedApplications",
				"alreadySharedApplications", "dedicatedOrdersDisplaced", "proofSha256");
			for (Stage stage : Stage.values())
			{
				final String scope = PhantomCombatScenarioGenerator.digest(String.join("\n", ROLL_BRIDGE, input.plan(),
					input.reader(), input.unit(), stage.name(), kernels.get(stage), prior));
				final String gameplayScope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
				final var all = input.orders(stage);
				final var selected = applicationOrders(all, agenda.get(stage), witnesses(input.strata(), input.unit(), stage).strata());
				final var evidence = new StringWriter();
				final int before = issued;
				int witnessed = 0;
				String failure = "";
				try (var detail = new BufferedWriter(evidence))
				{
					row(detail, ROLL_BRIDGE, scope, stage, kernels.get(stage), prior, "ATTRIBUTION_ONLY");
					for (var block : input.resolve(selected))
					{
						final var order = block.order();
						final var rank = AcademyMechanisticModel.rank(order.objective().first(), order.objective().firstRank());
						require(AcademyInitialRoll072.supports(rank) && AcademyInitialRoll072.family(order.objective(), rank).equals(guard.contract()),
							"application bridge uses the calibrated exact stock branch");
						var observation = readObservation(sharedBank, gameplayScope, block, block.stockFirst());
						if (observation == null) { observation = readObservation(bank, scope, block, block.stockFirst()); }
						if (observation == null && idle != null && issued < limit)
						{
							AcademyInitialEvidence072.issue(input.root(), order.fixture(), stage, input.plan(), scope);
							observation = observe(bank, scope, block, block.stockFirst(), idle);
							issued++;
						}
						if (observation == null) { failure = "APPLICATION_WITNESSES_PENDING"; break; }
						final var landed = AcademyInitialRoll072.attributedOutcome(order.objective(), observation.result(), guard.contract());
						row(detail, order.fixture(), order.seed(), observation.pin(), observation.result().outcome(),
							landed == null ? "NOT_ATTRIBUTED" : "STOCK_INVOCATION_WITNESSED");
						if (landed == null) { failure = "APPLICATION_NOT_ATTRIBUTED"; break; }
						witnessed++;
					}
				}
				final var proof = bank.resolve(scope + ".proof.tsv");
				final long shared = selected.stream().filter(AcademyFamilyScheduler072::reusedStockRollOrder).count();
				if (!failure.isEmpty())
				{
					require(Files.notExists(proof, NOFOLLOW_LINKS), "sealed stock application lost its witnesses");
					row(out, stage, failure, issued - before, witnessed, selected.size(), shared, 0, "-");
					break;
				}
				if (idle != null) { AcademyCourseStorage.seal(proof, evidence.toString(), 128 * 1024); }
				require(Files.readString(AcademyCampaign.plain(proof)).equals(evidence.toString()), "reproducible native stock application");
				prior = digest(proof);
				final var displaced = all.stream().filter(order -> !reusedStockRollOrder(order) && !selected.contains(order)).toList();
				retired.addAll(displaced);
				complete++;
				row(out, stage, "APPLICATION_ATTRIBUTED", issued - before, witnessed, selected.size(), shared, displaced.size(), prior);
			}
			final boolean accepted = complete == Stage.values().length;
			row(out, "admittedDisplacedOrders", accepted ? retired.size() : 0, "CONDITIONAL_STOCK_MODEL_ONLY");
			if (accepted)
			{
				row(out, "displacedStage", "driver", "fixture", "seed");
				for (var order : retired) { row(out, order.stage(), order.objective().id(), order.fixture(), order.seed()); }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output, report.toString(), 128 * 1024);
	}

	private static void writePrimitive(BufferedWriter out, Block block, Observation observation) throws IOException
	{
		final var order = block.order();
		row(out, order.objective().id(), order.fixture(), order.units(), observation.pin(), "-",
			observation.result().outcome(), "-", observation.forecast().status(), "-", "-", "NONE", order.execution());
	}

	private static Path phaseProof(Path root, String name, String pin) throws IOException
	{
		final var proof = AcademyCampaign.plain(Path.of(name));
		require(proof.startsWith(root) && !proof.equals(root) && Files.size(proof) <= 128 * 1024L && digest(proof).equals(pin),
			"exact bounded frozen assessment artifact");
		return proof;
	}

	private static String phaseScope(String plan, Stage stage, String fitPin, String qualPin)
	{
		return switch (stage)
		{
			case FIT -> plan;
			case QUALIFICATION -> PhantomCombatScenarioGenerator.digest(plan + "\n" + fitPin);
			case BLIND -> PhantomCombatScenarioGenerator.digest(plan + "\n" + fitPin + "\n" + qualPin);
		};
	}

	private record ProofInput(Path root, String plan, String index, String producer, String reader, String unit,
		Path orderTable, Path program, Path pvpFrames, Path strata, String fitScope, String policyFitScope,
		Map<String, AcademyNativeWorkWave072.RankOrder> preparedRanks,
		Path representatives, Path policyRepresentatives, Path policyRecovery, Path policyWitnessRetries, Map<String, RecipeEntry> recipeBook, String policyAgenda,
		Map<String, Map<Stage, List<Order>>> batchOrders, Map<String, AcademyInitialObservedLaw072.DeclaredDomain> lawDomains,
		boolean lawWitnessesFirst, boolean primitiveSweep, Path suppliedFit, boolean projectedRecovery, boolean frameScreen,
		boolean directionalProjection, boolean policyEquivalence, RolePolicy stockChallenger,
		AcademyStockRoleRouter072.Profile stockRouter, boolean routerProbe, AcademyStockRoleRouter072.Books roleBooks, boolean stockInterventions)
	{
		ProofInput withReader(String pin)
		{
			return withUnit(unit, pin);
		}

		ProofInput withUnit(String id, String pin)
		{
			return new ProofInput(root, plan, index, producer, pin, id, orderTable, program, pvpFrames, strata, fitScope, policyFitScope,
				preparedRanks, representatives, policyRepresentatives, policyRecovery, policyWitnessRetries, recipeBook, policyAgenda, batchOrders, lawDomains, lawWitnessesFirst,
				primitiveSweep, suppliedFit, projectedRecovery, frameScreen, directionalProjection, policyEquivalence, stockChallenger, stockRouter, routerProbe,
				roleBooks, stockInterventions);
		}

		AcademyStockRoleRouter072.Profile routerProfile()
		{ return routerProbe && stockRouter == AcademyStockRoleRouter072.Profile.NONE ? AcademyStockRoleRouter072.Profile.ROSTER : stockRouter; }

		AcademyStockRoleRouter072.Frame roleFrame(Block block) throws IOException
		{ return roleBooks == null ? AcademyStockRoleRouter072.Frame.of(block.recipe().setup()) : roleBooks.frame(block.recipe()); }

		void reportRoleBookWork()
		{
			if (roleBooks != null) { System.out.println("ACADEMY_STOCK_ROLE_ACQUISITION_BOOKS\t" + roleBooks.size()); }
		}

		boolean witnessesFirst() { return !policyAgenda.isEmpty(); }

		String policyScope(Stage stage, String fit, String qual)
		{
			return stage == Stage.FIT ? policyFitScope : phaseScope(plan, stage, fit, qual);
		}

		void requirePolicyFitRuntime() throws IOException
		{
			if (policyFitScope.equals(plan)) { return; }
			require(policyFitScope.equals(AcademyInitialEvidence072.policyFitScope(fitScope, AcademyInitialEvidence072.policyFitRuntimeProfile())),
				"native policy FIT requires its sealed runtime profile");
		}

		List<Order> orders(Stage stage) throws IOException
		{
			return orders(stage, unit);
		}

		List<Order> orders(Stage stage, String selectedUnit) throws IOException
		{
			final var family = batchOrders.get(selectedUnit);
			if (family != null)
			{
				final var phase = family.get(stage);
				require(phase != null && !phase.isEmpty(), "reservation for this phase and proof unit");
				return phase;
			}
			return AcademyFamilyScheduler072.orders(orderTable, index, stage, selectedUnit, 0, Integer.MAX_VALUE, null);
		}

		WorkBlocks policyBlocks(List<Order> orders, Stage stage) throws IOException
		{
			final var primary = policyOrder(orders, stage);
			if (policyRecovery == null) { return blocks(primary, null); }
			final var recovery = recoveryOrders(policyRecovery, policyWitnessRetries, index, unit, stage, primary,
				witnesses(strata, unit, stage).fixtures(), projectedRecovery);
			final var last = new HashMap<String, Integer>();
			for (int i = 0; i < primary.size(); i++) { last.put(primary.get(i).fixture(), i); }
			final var combined = new ArrayList<Order>();
			final var retryWitnesses = new HashMap<Long, String>();
			for (int i = 0; i < primary.size(); i++)
			{
				final var order = primary.get(i);
				combined.add(order);
				final var retry = recovery.witnessRetries().get(order.fixture());
				if (retry != null && last.get(order.fixture()) == i)
				{
					combined.add(retry);
					retryWitnesses.put(retry.seed(), order.fixture());
				}
			}
			final int prefix = combined.size();
			combined.addAll(recovery.orders());
			if (stage != Stage.FIT) { requireIndependentPolicyOrders(combined, stage); }
			return new WorkBlocks(resolve(combined),
				Map.of(), prefix, recovery.alternatives(), Map.copyOf(retryWitnesses), recovery.orders().size());
		}

		List<Order> policyOrder(List<Order> orders, Stage stage) throws IOException
		{
			if (!witnessesFirst()) { return orders; }
			final var fixtures = witnesses(strata, unit, stage).fixtures();
			return orders.stream().sorted(AcademyInitialCurriculum072.policyOrder(Order::replicate, Order::fixture, fixtures)).toList();
		}

		WorkBlocks blocks(List<Order> orders, MechanicalAdmission guard) throws IOException
		{
			if (guard == null || guard.reserves().isEmpty())
			{ return new WorkBlocks(resolve(orders), Map.of()); }
			final var combined = new ArrayList<>(orders);
			final var primary = new ArrayList<String>();
			for (var order : orders)
			{
				final var reserve = guard.reserves().get(order.fixture());
				if (reserve == null) { continue; }
				require(reserve.stage() == order.stage(), "mechanical reserve remains in the primary phase");
				primary.add(order.fixture());
				combined.add(reserve);
			}
			requireMechanicalOrders(combined);
			final var resolved = resolve(combined);
			final var reserves = new HashMap<String, Block>();
			for (int i = 0; i < primary.size(); i++) { reserves.put(primary.get(i), resolved.get(orders.size() + i)); }
			return new WorkBlocks(resolved.subList(0, orders.size()), reserves);
		}

		private List<Block> resolve(List<Order> orders) throws IOException
		{
			final List<Block> result;
			if (recipeBook.isEmpty())
			{
				result = boundBlocks(program, index, orders, pvpFrames, preparedRanks, representatives, policyRepresentatives);
			}
			else
			{
				result = new ArrayList<>(orders.size());
				for (var order : orders)
				{
					final var entry = recipeBook.get(order.objective().id());
					require(entry != null && entry.stage() == order.stage() && entry.executions().contains(order.execution()),
						"order is a member of the sealed native recipe book");
					result.add(block(order, entry.originalRecipe(), preparedRanks));
				}
			}
			if (stockChallenger == RolePolicy.COMBINED) { return List.copyOf(result); }
			return result.stream().map(block -> block.order().execution() != Execution.POLICY_EPISODE ? block
				: new Block(block.order(), block.recipe(), block.preparedInitial(), block.preparedRank(), stockChallenger)).toList();
		}
	}

	static RolePolicy stockChallenger(List<String> manifest) throws IOException
	{
		final String prefix = AcademyInitialCurriculum072.STOCK_POLICY_FIELD + "\t";
		final var rows = manifest.stream().filter(row -> row.startsWith(prefix)).toList();
		if (rows.isEmpty()) { return RolePolicy.COMBINED; }
		require(rows.equals(List.of(prefix + AcademyInitialCurriculum072.CONTEXTUAL_STOCK_POLICY)), "exact contextual stock challenger");
		return RolePolicy.CONTEXTUAL;
	}

	private static void requireFrozen(ProofInput input, MechanicalAdmission guard, Path frozen, String fitPin, Path qualified) throws IOException
	{
		final var fit = input.orders(Stage.FIT);
		final var proposal = assess(input, guard, Stage.FIT, "-", "-", guard == null ? input.policyBlocks(fit, Stage.FIT) : input.blocks(fit, guard));
		require(proposal.canonical().equals(Files.readString(frozen)) && proposal.accepted(),
			guard == null ? "qualification requires a reproducible FIT policy with sufficient independent observations"
				: "qualification requires a reproducible mechanical FIT with every reserved witness admitted");
		if (qualified != null)
		{
			final var qual = input.orders(Stage.QUALIFICATION);
			if (guard == null) { requireIndependentPolicyOrders(qual, Stage.QUALIFICATION); }
			final var confirmed = assess(input, guard, Stage.QUALIFICATION, fitPin, "-",
				guard == null ? input.policyBlocks(qual, Stage.QUALIFICATION) : input.blocks(qual, guard));
			require(confirmed.canonical().equals(Files.readString(qualified)) && confirmed.accepted(),
				guard == null ? "blind evaluation requires reproducible independent qualification of the frozen policy"
					: "blind evaluation requires reproducible independent mechanical qualification");
		}
	}

	private static Assessment assess(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin, String qualPin,
		WorkBlocks blocks) throws IOException
	{
		if (guard == null)
		{
			return policyProgress(input, stage, fitPin, qualPin, blocks, stockRouterRules(input, blocks)).assessment();
		}
		if (guard.work() == Work.MECHANICAL_LAW) { return assessNumericImpact(input, guard, stage, fitPin, qualPin, blocks.primary()); }
		return guard.work() == Work.STOCK_ROLL ? assessStockRoll(input, guard, stage, fitPin, qualPin, blocks.primary())
			: assessMechanicalAdmission(input, guard, stage, fitPin, qualPin, blocks);
	}

	// An admission claim is fixed by the plan before any independent result. The run
	// only executes the native recipe. The same physical result can test several claims.
	private static String mechanicalScope(String plan, Stage stage)
	{
		return PhantomCombatScenarioGenerator.digest(MECHANICAL_ADMISSION + "\n" + plan + "\n" + stage);
	}

	private static String numericImpactScope(String plan, Stage stage, String fitPin, String qualPin)
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\n", AcademyNumericImpactGate072.SCHEMA, plan, stage.name(), fitPin, qualPin));
	}

	private static Assessment assessNumericImpact(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin,
		String qualPin, List<Block> blocks) throws IOException
	{
		return numericProgress(input, guard, stage, fitPin, qualPin, blocks, Set.of()).assessment();
	}

	private record NumericProgress(Assessment assessment, String boundary, Block next, Set<String> nativeStates) { }
	private record NumericAdvance(NumericProgress progress, int attempts) { }

	private static void advanceNumericImpact(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin, String qualPin,
		List<Block> blocks, Path bank, String scope, Path output, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var current = advanceNumericPanel(input, guard, stage, fitPin, qualPin, blocks, bank, scope, limit, idle, Set.of());
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output, current.progress().assessment().canonical(), 128 * 1024);
		System.out.printf("ACADEMY_NUMERIC_ADVANCE/1\t%s\t%s\t%d\t%s%n", input.unit(), stage, current.attempts(), current.progress().boundary());
	}

	private static NumericAdvance advanceNumericPanel(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin, String qualPin,
		List<Block> blocks, Path bank, String scope, int limit, AcademyActors.WorldBaseline idle, Set<String> earlierStates) throws Exception
	{
		int attempts = 0;
		var progress = numericProgress(input, guard, stage, fitPin, qualPin, blocks, earlierStates);
		while (attempts < limit && progress.next() != null)
		{
			require(idle != null, "exclusive native numerical batch");
			final Block next = progress.next();
			AcademyInitialEvidence072.issue(input.root(), next.order().fixture(), stage, input.plan(), scope);
			if (guard.numericDistribution())
			{
				final String key = "phantom.academy.impactNumericForecast";
				final String previous = System.setProperty(key, "true");
				try { observe(bank, scope, next, next.stockFirst(), idle); }
				finally
				{
					if (previous == null) { System.clearProperty(key); }
					else { System.setProperty(key, previous); }
				}
			}
			else { observe(bank, scope, next, next.stockFirst(), idle); }
			attempts++;
			progress = numericProgress(input, guard, stage, fitPin, qualPin, blocks, earlierStates);
		}
		return new NumericAdvance(progress, attempts);
	}

	private static String effectScope(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin, String qualPin)
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\n", guard.swingSchema(), input.plan(),
			input.reader(), input.unit(), stage.name(), fitPin, qualPin));
	}

	private static int advanceEffectOutcome(ProofInput input, MechanicalAdmission guard, Path bank, Path output,
		int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var proofs = input.root().resolve("initial-effect-outcome-proofs");
		if (Files.notExists(proofs, NOFOLLOW_LINKS)) { Files.createDirectory(proofs); }
		AcademyCampaign.plain(proofs);
		String fitPin = "-", qualPin = "-";
		int consumed = 0;
		final var earlierStates = new HashSet<String>();
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, guard.numericDistribution() ? "ACADEMY_INITIAL_NUMERIC_BATCH/1" : guard.swingSchema(),
				input.plan(), input.index(), input.reader(), input.unit(), "NO_COURSE_CREDIT");
			row(out, "stage", "boundary", "freshAttempts", "proof", "proofSha256");
			for (Stage stage : Stage.values())
			{
				final var blocks = input.blocks(input.orders(stage), null).primary();
				final String scope = guard.numericDistribution() ? numericImpactScope(input.plan(), stage, fitPin, qualPin)
					: effectScope(input, guard, stage, fitPin, qualPin);
				final var current = advanceNumericPanel(input, guard, stage, fitPin, qualPin, blocks, bank, scope, limit - consumed, idle, earlierStates);
				consumed += current.attempts();
				final var progress = current.progress();
				final var proof = proofs.resolve(scope + ".tsv");
				if (!progress.assessment().accepted())
				{
					require(Files.notExists(proof, NOFOLLOW_LINKS), "sealed effect outcome lost its observations");
					final var open = output.resolveSibling(input.unit() + ".open.tsv");
					AcademyCourseStorage.seal(open, progress.assessment().canonical(), 128 * 1024);
					row(out, stage, progress.boundary(), current.attempts(), open.getFileName(), digest(open));
					break;
				}
				AcademyCourseStorage.seal(proof, progress.assessment().canonical(), 128 * 1024);
				earlierStates.addAll(progress.nativeStates());
				final String pin = digest(proof);
				row(out, stage, "ACCEPTED", current.attempts(), input.root().relativize(proof), pin);
				if (stage == Stage.FIT) { fitPin = pin; }
				if (stage == Stage.QUALIFICATION) { qualPin = pin; }
			}
		}
		AcademyCourseStorage.seal(output, report.toString(), 4096);
		return consumed;
	}

	private static void requireObservedLawOrders(List<Order> orders) throws IOException
	{
		final var phases = new HashMap<String, Stage>();
		final var seeds = new HashSet<Long>();
		for (var order : orders)
		{
			final Stage previous = phases.putIfAbsent(order.fixture(), order.stage());
			require(order.execution() == Execution.PRIMITIVE && seeds.add(order.seed())
				&& (previous == null || previous == order.stage()), "observed law has independent phases and physical seeds");
		}
		for (Stage stage : Stage.values())
		{
			final var phase = orders.stream().filter(order -> order.stage() == stage).toList();
			require(phase.size() >= AcademyInitialObservedLaw072.SAMPLE && phase.stream().map(Order::fixture).distinct().count()
				>= AcademyInitialCurriculum072.PARITY_FIXTURES, "complete observed law sample with independent starting conditions");
		}
	}

	private record ObservedLawProgress(String boundary, String report, List<AcademyInitialObservedLaw072.Estimate> model, Block next)
	{
		boolean accepted() { return boundary.equals("FIT_FROZEN") || boundary.equals("COHORT_CALIBRATED"); }
	}

	private record ObservedLawPanel(List<Block> blocks, Map<String, Map<Integer, AcademyInitialObservedLaw072.Slot>> slots,
		AcademyInitialObservedLaw072.Domain domain, Map<String, AcademyInitialObservedLaw072.Domain> statDomains,
		AcademyInitialEventLaw072.NativeOutcome event, String privateBoundary)
	{
		AcademyInitialObservedLaw072.Domain domain(String channel)
		{
			final var fields = channel.split(":", -1);
			return fields[3].equals("STAT") ? statDomains.getOrDefault(fields[4], statDomains.get("*")) : domain;
		}

		AcademyInitialObservedLaw072.Capacity remainingCapacity(String channel, int samples, Set<String> seen, int from)
		{
			final var fields = channel.split(":", -1);
			final var remaining = blocks.subList(from, blocks.size()).stream().map(Block::order)
				.filter(order -> !fields[3].equals("STAT")
					|| slots.get(order.objective().id()).values().iterator().next().admitsStat(fields[4]))
				.map(Order::fixture).toList();
			return domain(channel).remainingCapacity(samples, seen, remaining);
		}

		Map<String, Double> measure(Block block, Result result)
		{
			final var objective = block.order().objective();
			return event == null ? AcademyInitialObservedLaw072.measure(slots.get(objective.id()), objective, block.recipe(), result, privateBoundary)
				: event.measure(objective, block.recipe(), result);
		}
	}

	private static ObservedLawPanel observedLawPanel(ProofInput input, MechanicalAdmission guard, Stage stage) throws IOException
	{
		final var required = input.lawDomains().get(input.unit());
		require(required != null && AcademyInitialObservedLaw072.boundShape(guard.contract()).equals(required.shape()),
			"observed law needs its sealed catalogue domain");
		final var event = AcademyInitialEventLaw072.nativeOutcome(guard.contract());
		require(event == null || required.statStrata().isEmpty(), "an intrinsic event has a declared observation channel");
		final var blocks = input.blocks(input.orders(stage), null).primary();
		final var slots = new HashMap<String, Map<Integer, AcademyInitialObservedLaw072.Slot>>();
		final var statOrders = new TreeMap<String, Integer>();
		final var statFixtures = new TreeMap<String, Set<String>>();
		final var reserved = new HashSet<String>();
		for (var block : blocks)
		{
			final var order = block.order();
			reserved.add(order.fixture());
			if (event != null)
			{
				require(event.matches(order.objective(), block.recipe()), "exact private event for every declared reservation");
				continue;
			}
			final var profile = slots.computeIfAbsent(order.objective().id(), unused -> AcademyInitialObservedLaw072.slots(guard.contract(), order.objective()));
			require(profile.size() == 1 && profile.values().iterator().next().shape().equals(required.shape()),
				"reserved order belongs to a declared stock observation domain");
			final var slot = profile.values().iterator().next();
			for (String stat : required.statStrata().keySet())
			{
				if (!slot.admitsStat(stat)) { continue; }
				statOrders.merge(stat, 1, Integer::sum);
				statFixtures.computeIfAbsent(stat, unused -> new HashSet<>()).add(order.fixture());
			}
		}
		final var witnesses = numericWitnesses(input.strata(), input.unit(), stage, reserved);
		require(witnesses.keySet().equals(required.strata()), "sealed working conditions of this observation domain");
		witnesses.values().removeIf(Set::isEmpty);
		final var statDomains = new TreeMap<String, AcademyInitialObservedLaw072.Domain>();
		for (String stat : required.statStrata().keySet())
		{
			final var strata = required.statConditions(stat);
			final var eligible = statFixtures.getOrDefault(stat, Set.of());
			final var applicable = new TreeMap<String, Set<String>>();
			for (String condition : strata)
			{
				final var candidates = new HashSet<>(witnesses.getOrDefault(condition, Set.of()));
				candidates.retainAll(eligible);
				if (!candidates.isEmpty()) { applicable.put(condition, Set.copyOf(candidates)); }
			}
			statDomains.put(stat, new AcademyInitialObservedLaw072.Domain(strata, applicable, statOrders.getOrDefault(stat, 0), eligible.size()));
		}
		final var domain = new AcademyInitialObservedLaw072.Domain(required.strata(), witnesses, blocks.size(), reserved.size());
		final var ordered = input.lawWitnessesFirst() && required.singleWitnessDomain()
			? AcademyInitialObservedLaw072.order(blocks, block -> block.order().fixture(), domain, true).orders() : blocks;
		return new ObservedLawPanel(ordered, slots, domain, statDomains, event,
			AcademyInitialObservedLaw072.privateBoundary(guard.contract()));
	}

	private static String observedLawScope(ProofInput input, Stage stage, String fitPin, String qualPin)
	{
		return stage == Stage.FIT ? input.fitScope() : PhantomCombatScenarioGenerator.digest(String.join("\n",
			AcademyInitialObservedLaw072.SCHEMA, input.plan(), input.reader(), input.unit(), stage.name(), fitPin, qualPin));
	}

	private static int advanceObservedLaw(ProofInput input, MechanicalAdmission guard, Path bank, Path output, int limit,
		AcademyActors.WorldBaseline idle, Stage observedPhase) throws Exception
	{
		final var proofs = input.root().resolve("initial-observed-law-proofs");
		if (Files.notExists(proofs, NOFOLLOW_LINKS)) { Files.createDirectory(proofs); }
		AcademyCampaign.plain(proofs);
		final var panels = new EnumMap<Stage, ObservedLawPanel>(Stage.class);
		for (Stage stage : Stage.values()) { panels.put(stage, observedLawPanel(input, guard, stage)); }
		final boolean canSample = panels.values().stream().allMatch(panel -> panel.domain().canSample());
		String fitPin = "-", qualPin = "-";
		List<AcademyInitialObservedLaw072.Estimate> model = List.of();
		int consumed = 0;
		final var buffer = new StringWriter();
		try (var out = new BufferedWriter(buffer))
		{
			row(out, AcademyInitialObservedLaw072.SCHEMA, input.plan(), input.index(), input.reader(), input.unit(), "NO_COURSE_CREDIT");
			row(out, "stage", "boundary", "freshAttempts", "proof", "proofSha256");
			for (Stage stage : Stage.values())
			{
				if (observedPhase != null && stage.ordinal() > observedPhase.ordinal()) { break; }
				final var proof = proofPath(input, proofs, stage);
				final boolean frozenAtEntry = Files.exists(proof, NOFOLLOW_LINKS);
				final String scope = observedLawScope(input, stage, fitPin, qualPin);
				final int before = consumed;
				final var panel = panels.get(stage);
				var progress = observedLawProgress(input, guard, bank, stage, scope, fitPin, qualPin, panel, panels, canSample, model);
				while (consumed < limit && progress.next() != null && (observedPhase == null || observedPhase == stage))
				{
					require(idle != null, "exclusive native observed law panel");
					final var block = progress.next();
					final String nativeScope = primitiveObservationScope(input, block, scope, fitPin, qualPin);
					AcademyInitialEvidence072.issue(input.root(), block.order().fixture(), stage, input.plan(), nativeScope);
					observe(bank, nativeScope, block, block.stockFirst(), idle);
					consumed++;
					progress = observedLawProgress(input, guard, bank, stage, scope, fitPin, qualPin, panel, panels, canSample, model);
				}
				if (!progress.accepted())
				{
					require(Files.notExists(proof, NOFOLLOW_LINKS), "published observed law proof lost its observations");
					final var open = output.resolveSibling(input.unit() + ".open.tsv");
					AcademyCourseStorage.seal(open, progress.report(), 128 * 1024);
					row(out, stage, progress.boundary(), consumed - before, open.getFileName(), digest(open));
					break;
				}
				AcademyCourseStorage.seal(proof, progress.report(), 128 * 1024);
				final String pin = digest(proof);
				row(out, stage, progress.boundary(), consumed - before, input.root().relativize(proof), pin);
				if (stage == Stage.FIT) { model = progress.model(); fitPin = pin; }
				if (stage == Stage.QUALIFICATION) { qualPin = pin; }
				// Give sibling families a turn to freeze the same phase before requesting the next phase.
				if (idle != null && !frozenAtEntry && observedPhase == null) { break; }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output, buffer.toString(), 4096);
		return consumed;
	}

	private static String primitiveObservationScope(ProofInput input, Block block, String solo, String fitPin, String qualPin)
		throws IOException
	{
		final var order = block.order();
		if (order.stage() == Stage.FIT) { return solo; }
		final String key = observationKey(input.plan(), block, block.job(block.stockFirst()));
		var shared = AcademyInitialEvidence072.sharedLaw(input.root(), key, order.stage());
		final var prior = new AcademyInitialEvidence072.FrozenLaw(fitPin, qualPin);
		if (shared == null)
		{
			final var proofs = input.root().resolve("initial-observed-law-proofs");
			final var admitted = new TreeMap<String, AcademyInitialEvidence072.FrozenLaw>();
			boolean includesLaw = false;
			for (String unit : order.units().split(",", -1))
			{
				final var sibling = input.withUnit(unit, input.reader());
				final String observedFit = frozenObservedLaw(sibling, proofs, Stage.FIT, "-");
				final boolean mechanical = observedFit.isEmpty() && input.primitiveSweep();
				final String siblingFit = mechanical ? frozenMechanicalAdmission(sibling, Stage.FIT, "-") : observedFit;
				if (siblingFit.isEmpty()) { continue; }
				String siblingQual = "-";
				if (order.stage() == Stage.BLIND)
				{
					siblingQual = mechanical ? frozenMechanicalAdmission(sibling, Stage.QUALIFICATION, siblingFit)
						: frozenObservedLaw(sibling, proofs, Stage.QUALIFICATION, siblingFit);
				}
				if (!siblingQual.isEmpty())
				{
					admitted.put(unit, new AcademyInitialEvidence072.FrozenLaw(siblingFit, siblingQual));
					includesLaw |= !mechanical;
				}
			}
			require(prior.equals(admitted.get(input.unit())), "the observing family has a replayed predecessor");
			// Admission readers already share their ordinary mechanical scope.
			if (!includesLaw || admitted.size() < 2) { return solo; }
			shared = AcademyInitialEvidence072.authorizeSharedLaw(input.root(), key, order.stage(), admitted);
		}
		return shared.permits(input.unit(), prior) ? shared.scope() : solo;
	}

	private static String frozenMechanicalAdmission(ProofInput input, Stage stage, String fitPin) throws IOException
	{
		final var directory = input.root().resolve("initial-mechanical-proofs");
		final var path = proofPath(input, directory, stage);
		if (Files.notExists(path, NOFOLLOW_LINKS)) { return ""; }
		final var proof = AcademyCampaign.plain(path);
		require(Files.size(proof) <= 128 * 1024, "bounded mechanical phase proof");
		try (var in = reader(proof))
		{
			final String first = in.readLine();
			require(first != null, "mechanical proof header");
			final var identity = first.split("\t", -1);
			final Work work = switch (identity[0])
			{
				case MECHANICAL_ADMISSION -> Work.APPLICABILITY;
				case PRIVATE_DISPATCH -> Work.PRIVATE_EXECUTOR;
				case CALLBACK_ORDER -> Work.COMPOSITION;
				default -> null;
			};
			if (work == null) { return ""; }
			require(first.equals(String.join("\t", identity[0], input.plan(), input.index(), input.reader(), input.unit(), fitPin, "-")),
				"same mechanical family, plan, reader and predecessor");
			final String phase = in.readLine();
			require(phase != null, "mechanical phase header");
			final var fields = phase.split("\t", -1);
			final String scope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
			require(fields.length == 6 && fields[0].equals("stage") && fields[1].equals(stage.name())
				&& fields[2].equals("contract") && input.unit().equals(PhantomCombatScenarioGenerator.digest(work + "\n" + fields[3]))
				&& fields[4].equals("scope") && fields[5].equals(scope),
				"same independent mechanical evidence scope");
			final String expected = switch (work)
			{
				case APPLICABILITY -> "ADMISSION_WITNESSED";
				case PRIVATE_EXECUTOR -> "PRIVATE_DISPATCH_WITNESSED";
				default -> "CALLBACK_ORDER_WITNESSED";
			};
			require(in.readLine() != null && ("conclusion\t" + expected + "\tnativeCourseCredit\tNONE").equals(in.readLine()),
				"published mechanical predecessor");
		}
		return digest(proof);
	}

	private static Observation readMechanicalObservation(ProofInput input, Path bank, String solo, Block block, String fitPin, String qualPin)
		throws IOException
	{
		final var observation = readObservation(bank, solo, block, block.stockFirst());
		final var stage = block.order().stage();
		if (observation != null || stage == Stage.FIT) { return observation; }
		final String key = observationKey(input.plan(), block, block.job(block.stockFirst()));
		final var shared = AcademyInitialEvidence072.sharedLaw(input.root(), key, stage);
		return shared != null && shared.permits(input.unit(), new AcademyInitialEvidence072.FrozenLaw(fitPin, qualPin))
			? readObservation(bank, shared.scope(), block, block.stockFirst()) : null;
	}

	private static String frozenObservedLaw(ProofInput input, Path directory, Stage stage, String fitPin) throws IOException
	{
		final var path = proofPath(input, directory, stage);
		if (Files.notExists(path, NOFOLLOW_LINKS)) { return ""; }
		final var proof = AcademyCampaign.plain(path);
		require(Files.size(proof) <= 128 * 1024, "bounded observed law phase proof");
		try (var in = reader(proof))
		{
			require(String.join("\t", AcademyInitialObservedLaw072.SCHEMA, input.plan(), input.index(), input.reader(),
				input.unit(), fitPin, "-").equals(in.readLine()), "same law, plan, reader, and predecessor proof");
			final String phase = in.readLine();
			require(phase != null, "observed law phase header");
			final var fields = phase.split("\t", -1);
			require(fields.length == 8 && fields[0].equals("stage") && fields[1].equals(stage.name()) && fields[6].equals("boundary")
				&& fields[7].equals(stage == Stage.FIT ? "FIT_FROZEN" : "COHORT_CALIBRATED"), "published observed law predecessor");
		}
		return digest(proof);
	}

	/** Read a fixed prefix of qualified outputs, using predeclared attempts for missing observations and conditions. */
	private static ObservedLawProgress observedLawProgress(ProofInput input, MechanicalAdmission guard, Path bank, Stage stage, String scope,
		String fitPin, String qualPin, ObservedLawPanel panel, Map<Stage, ObservedLawPanel> panels, boolean canSample,
		List<AcademyInitialObservedLaw072.Estimate> frozen) throws IOException
	{
		final boolean fitting = stage == Stage.FIT;
		final var values = new TreeMap<String, List<Double>>();
		final var seen = new HashMap<String, Set<String>>();
		frozen.forEach(estimate -> values.put(estimate.output(), new ArrayList<>()));
		final var unreachable = new TreeMap<String, AcademyInitialObservedLaw072.Capacity>();
		final var nativeFrames = new StringWriter();
		var model = frozen;
		Block next = null;
		String boundary = canSample ? "PANEL_EXHAUSTED" : "RESERVED_OBSERVATION_DOMAIN_SHORTAGE";
		try (var out = new BufferedWriter(nativeFrames))
		{
			row(out, "fixture", "seed", "nativeEvidence", "evidenceScope", "observedOutputs", "outputPin");
			for (int position = 0; position < panel.blocks().size(); position++)
			{
				final var block = panel.blocks().get(position);
				final var order = block.order();
				String evidenceScope = scope;
				var observation = readObservation(bank, scope, block, block.stockFirst());
				if (observation == null && !fitting)
				{
					final String orderKey = observationKey(input.plan(), block, block.job(block.stockFirst()));
					final var shared = AcademyInitialEvidence072.sharedLaw(input.root(), orderKey, stage);
					if (shared != null && shared.permits(input.unit(), new AcademyInitialEvidence072.FrozenLaw(fitPin, qualPin)))
					{
						evidenceScope = shared.scope();
						observation = readObservation(bank, evidenceScope, block, block.stockFirst());
					}
				}
				if (observation == null)
				{
					if (!canSample) { break; }
					if (fitting && !observedChannelsSupported(panels, values.keySet()))
					{
						boundary = "CONDITIONAL_FIELD_INPUT_SHORTAGE";
						break;
					}
					for (var entry : values.entrySet())
					{
						final var capacity = panel.remainingCapacity(entry.getKey(), entry.getValue().size(),
							seen.getOrDefault(entry.getKey(), Set.of()), position);
						if (!capacity.canSample()) { unreachable.put(entry.getKey(), capacity); }
					}
					if (!unreachable.isEmpty()) { boundary = "FIXED_OBSERVATION_UNATTAINABLE"; }
					else { boundary = "WAITING_FOR_RESERVED_OBSERVATIONS"; next = block; }
					break;
				}
				final var measured = panel.measure(block, observation.result());
				row(out, order.fixture(), order.seed(), observation.pin(), evidenceScope, measured.size(),
					PhantomCombatScenarioGenerator.digest(new TreeMap<>(measured).toString()));
				if (measured.keySet().stream().anyMatch(channel -> panel.domain(channel) == null))
				{ boundary = "UNDECLARED_NATIVE_STAT"; break; }
				if (!fitting && !values.keySet().containsAll(measured.keySet())) { boundary = "UNSEEN_NATIVE_OUTPUT"; break; }
				measured.forEach((key, value) ->
				{
					final var sample = values.computeIfAbsent(key, unused -> new ArrayList<>());
					if (sample.size() < AcademyInitialObservedLaw072.SAMPLE) { sample.add(value); }
					seen.computeIfAbsent(key, unused -> new HashSet<>()).add(order.fixture());
				});
				// Stopping depends on sample size and witnesses, independent of the values used for calibration.
				if (canSample && completeObservedSample(values, seen, panel)) { break; }
			}
		}
		if (boundary.equals("PANEL_EXHAUSTED") && completeObservedSample(values, seen, panel))
		{
			if (fitting)
			{
				if (!observedChannelsSupported(panels, values.keySet()))
				{ boundary = "CONDITIONAL_FIELD_INPUT_SHORTAGE"; }
				else
				{
					model = AcademyInitialObservedLaw072.fit(values);
					boundary = model.isEmpty() ? "INVALID_NATIVE_OUTPUT" : "FIT_FROZEN";
				}
			}
			else
			{
				boundary = model.stream().allMatch(estimate -> estimate.accepts(values.get(estimate.output())))
					? "COHORT_CALIBRATED" : "FIXED_SAMPLE_REJECTED";
			}
		}
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, AcademyInitialObservedLaw072.SCHEMA, input.plan(), input.index(), input.reader(), input.unit(), fitPin, qualPin);
			row(out, "stage", stage, "contract", guard.contract(), "scope", scope, "boundary", boundary);
			row(out, "minimumSample", AcademyInitialObservedLaw072.SAMPLE, "applicability", "STOCK_SHAPE_AND_DECLARED_CONDITIONS", "nativeCourseCredit", "NONE");
			row(out, "domainStage", "reservedOrders", "distinctFixtures", "unreservedConditions");
			for (var phase : panels.entrySet())
			{
				final var domain = phase.getValue().domain();
				row(out, phase.getKey(), domain.orders(), domain.distinctFixtures(), domain.strata().size() - domain.witnesses().size());
			}
			row(out, "output", "frozenCentre", "lower", "upper", "boundKind", "sampleSize", "observedFixtures", "unwitnessedConditions");
			for (var estimate : model)
			{
				final String output = estimate.output();
				row(out, output, estimate.centre(), estimate.lower(), estimate.upper(), estimate.boundKind(), values.get(output).size(),
					seen.getOrDefault(output, Set.of()).size(), panel.domain(output).unwitnessed(seen.getOrDefault(output, Set.of())).size());
			}
			if (model.isEmpty())
			{
				for (var entry : values.entrySet())
				{
					final var seenFixtures = seen.getOrDefault(entry.getKey(), Set.of());
					row(out, entry.getKey(), "-", "-", "-", "PENDING", entry.getValue().size(), seenFixtures.size(),
						panel.domain(entry.getKey()).unwitnessed(seenFixtures).size());
				}
			}
			row(out, "observedOutputKinds", values.size());
			for (var entry : unreachable.entrySet())
			{
				final var capacity = entry.getValue();
				row(out, "unreachableOutput", entry.getKey(), capacity.samples(), capacity.distinctFixtures(),
					String.join(",", new java.util.TreeSet<>(capacity.unwitnessableConditions())));
			}
			out.write(nativeFrames.toString());
		}
		return new ObservedLawProgress(boundary, report.toString(), model, next);
	}

	private static boolean observedChannelsSupported(Map<Stage, ObservedLawPanel> panels, Set<String> channels)
	{
		return panels.values().stream().allMatch(phase -> channels.stream().allMatch(channel ->
			phase.domain(channel) != null && phase.domain(channel).canSample()));
	}

	private static boolean completeObservedSample(Map<String, List<Double>> values, Map<String, Set<String>> seen, ObservedLawPanel panel)
	{
		return !values.isEmpty() && values.entrySet().stream().allMatch(entry ->
			entry.getValue().size() == AcademyInitialObservedLaw072.SAMPLE
				&& seen.getOrDefault(entry.getKey(), Set.of()).size() >= AcademyInitialCurriculum072.PARITY_FIXTURES
				&& panel.domain(entry.getKey()).unwitnessed(seen.get(entry.getKey())).isEmpty());
	}

	private static NumericProgress numericProgress(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin,
		String qualPin, List<Block> blocks, Set<String> earlierStates) throws IOException
	{
		final var fixtures = new HashSet<String>();
		final var seeds = new HashSet<Long>();
		final boolean single = guard.contract().equals(AcademyInitialEffectOutcome072.BASIC_CONTRACT);
		final boolean basic = guard.basicDistribution();
		final boolean cohort = guard.contract().startsWith(AcademyNumericCurriculum072.CONDITION);
		final var execution = single ? Execution.EFFECT_OBSERVATION : Execution.PRIMITIVE;
		for (Block block : blocks)
		{
			final Order order = block.order();
			require(order.stage() == stage && order.execution() == execution && seeds.add(order.seed()),
				"one numeric observation per reserved physical seed");
			require(fixtures.add(order.fixture()) || !cohort && !single && !basic, "one numeric cohort observation per reserved fixture");
		}
		for (Stage other : Stage.values())
		{
			if (other != stage)
			{
				require(input.orders(other).stream().noneMatch(order -> fixtures.contains(order.fixture()) || seeds.contains(order.seed())),
					"numerical impact panels do not reuse fixtures or seeds across phases");
			}
		}
		final var bank = input.root().resolve("initial-fit-observations");
		final var witness = numericWitnesses(input.strata(), input.unit(), stage, fixtures);
		final var pending = new HashSet<>(witness.keySet());
		final var remaining = new ArrayList<Block>();
		final String scope = single || basic ? effectScope(input, guard, stage, fitPin, qualPin) : numericImpactScope(input.plan(), stage, fitPin, qualPin);
		final var panel = new ArrayList<AcademyNumericImpactGate072.Observation>();
		final var nativeStates = new HashSet<String>();
		final var proof = new StringWriter();
		boolean conflict = false;
		try (var out = new BufferedWriter(proof))
		{
			if (basic) { row(out, "driver", "fixture", "seed", "nativePin", "status", "submitted", "conditionedCdf", "nativeInitialState"); }
			else { row(out, "driver", "fixture", "seed", "nativePin", "status", "submitted", "conditionedCdf"); }
			for (Block block : blocks)
			{
				final Order order = block.order();
				final var nativeResult = readObservation(bank, scope, block, block.stockFirst());
				var sample = nativeResult == null ? null : single || basic
					? AcademyInitialEffectOutcome072.read(order.objective(), nativeResult.result(),
						basic ? AcademyInitialEffectOutcome072.route(order.objective(), block.recipe()) : null)
					: AcademyNumericImpactGate072.read(order.objective(), nativeResult.result(), guard.contract());
				final String initial = basic && sample != null && sample.comparable() ? nativeResult.result().opening().initial() : "-";
				if (!initial.equals("-") && (earlierStates.contains(initial) || !nativeStates.add(initial)))
				{ sample = new AcademyNumericImpactGate072.Observation("NATIVE_INITIAL_STATE_ALREADY_OBSERVED", sample.observed(), List.of()); }
				if (sample == null) { remaining.add(block); }
				if (sample != null)
				{
					conflict |= sample.conflict();
					if (sample.comparable())
					{
						pending.removeIf(feature -> witness.get(feature).contains(order.fixture()));
						if (panel.size() < AcademyNumericImpactGate072.SAMPLE) { panel.add(sample); }
					}
				}
				final Object[] row = { order.objective().id(), order.fixture(), order.seed(), nativeResult == null ? "-" : nativeResult.pin(),
					sample == null ? "AWAITING_RESERVED_SCENE" : sample.status(), sample == null ? "-" : sample.observed(),
					sample == null ? "-" : sample.cuts() };
				if (basic)
				{
					final var withInitial = Arrays.copyOf(row, row.length + 1);
					withInitial[row.length] = initial;
					row(out, withInitial);
				}
				else { row(out, row); }
			}
		}
		final boolean calibrated = AcademyNumericImpactGate072.calibrated(panel);
		final Set<String> untried = remaining.stream().map(block -> block.order().fixture()).collect(java.util.stream.Collectors.toSet());
		final String boundary;
		Block next = null;
		if (conflict) { boundary = "CONFLICT"; }
		else if (panel.size() == AcademyNumericImpactGate072.SAMPLE && !calibrated) { boundary = "FIXED_SAMPLE_REJECTED"; }
		else if (!guard.ready().contains(stage) || witness.isEmpty() || pending.stream().anyMatch(f -> java.util.Collections.disjoint(witness.get(f), untried)))
		{ boundary = "REQUIRED_CONDITION_EXHAUSTED"; }
		else if (calibrated && pending.isEmpty()) { boundary = "CALIBRATED"; }
		else if (panel.size() + remaining.size() < AcademyNumericImpactGate072.SAMPLE) { boundary = "INSUFFICIENT_RESERVED_ATTEMPTS"; }
		else
		{
			boundary = "PENDING";
			// Keep the fixed statistical prefix. Further attempts can only witness still missing named conditions.
			next = calibrated ? remaining.stream().filter(block ->
				pending.stream().anyMatch(feature -> witness.get(feature).contains(block.order().fixture()))).findFirst().orElseThrow()
				: remaining.getFirst();
		}
		final boolean accepted = boundary.equals("CALIBRATED");
		final var result = new StringWriter();
		try (var out = new BufferedWriter(result))
		{
			row(out, single || basic ? guard.swingSchema() : AcademyNumericImpactGate072.SCHEMA,
				input.plan(), input.index(), input.producer(), input.reader(), input.unit(), fitPin, qualPin);
			row(out, "stage", stage, "contract", guard.contract(), "scope", scope);
			row(out, "physicalOrders", blocks.size(), "numericSamples", panel.size(), "minimumSample", AcademyNumericImpactGate072.SAMPLE,
				"unwitnessed", pending.size(), "conflict", conflict);
			row(out, "conclusion", accepted ? "CONDITIONAL_NUMERIC_IMPACT_CALIBRATED" : "OPEN", "nativeCourseCredit", "NONE");
			if (cohort || single || basic) { row(out, "boundary", boundary); }
			out.write(proof.toString());
		}
		return new NumericProgress(new Assessment(result.toString(), accepted), boundary, next, Set.copyOf(nativeStates));
	}

	private static Map<String, Set<String>> numericWitnesses(Path table, String unit, Stage stage, Set<String> reserved) throws IOException
	{
		final var witnesses = new TreeMap<String, Set<String>>();
		try (var in = reader(table))
		{
			header(in, "unit", "stage", "stratum", "witness");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 4, "numeric strata and predeclared alternatives");
				if (!f[0].equals(unit) || !f[1].equals(stage.name())) { continue; }
				final var candidates = f[3].equals("-") ? Set.<String>of() : Set.of(f[3].split(",", -1));
				require(reserved.containsAll(candidates) && witnesses.putIfAbsent(f[2], candidates) == null,
					"one condition with predeclared same-phase witnesses");
			}
		}
		return witnesses;
	}

	private record MechanicalAdmission(String contract, Work work, EnumSet<Stage> ready, Map<String, Order> reserves)
	{
		boolean basicDistribution() { return contract.equals(AcademyInitialEffectOutcome072.DIRECT_CONTRACT); }
		boolean numericDistribution() { return AcademyNumericImpactGate072.supports(contract); }
		String swingSchema() { return basicDistribution() ? AcademyInitialEffectOutcome072.DIRECT_CONTRACT : AcademyInitialEffectOutcome072.SCHEMA; }

		boolean mayUseReserve(Result result)
		{
			return switch (work)
			{
				case APPLICABILITY -> AcademyInitialEvidence072.mayUseAdmissionReserve(result);
				case PRIVATE_EXECUTOR -> AcademyInitialEvidence072.mayUseEventReserve(result);
				default -> false;
			};
		}
	}

	private static MechanicalAdmission mechanicalAdmission(Path table, Path reserveTable, String unit, String index, boolean numericImpact) throws IOException
	{
		final var declared = EnumSet.noneOf(Stage.class);
		final var ready = EnumSet.noneOf(Stage.class);
		String contract = "";
		Work work = null;
		try (var in = reader(table))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "initial unit columns");
				if (!f[0].equals(unit)) { continue; }
				final var rowWork = Work.valueOf(f[1]);
				if (numericImpact != (rowWork == Work.MECHANICAL_LAW)) { continue; }
				final String rule = switch (rowWork)
				{
					case APPLICABILITY -> "STOCK_GUARD_AND_NATIVE_ADMISSION";
					case STOCK_ROLL -> "NATIVE_FIRST_RECIPIENT_ROLL_CALIBRATION";
					case COMPOSITION -> AcademyInitialComposition072.VERSION;
					case PRIVATE_EXECUTOR -> AcademyInitialPrivateDispatch072.VERSION;
					case MECHANICAL_LAW -> "CONDITIONAL_NATIVE_DISTRIBUTION";
					default -> "";
				};
				if (rule.isEmpty()) { continue; }
				final int minimum = switch (rowWork)
				{
					case STOCK_ROLL -> AcademyInitialRoll072.PANEL;
					case MECHANICAL_LAW -> AcademyNumericImpactGate072.SAMPLE;
					default -> AcademyInitialCurriculum072.PARITY_FIXTURES;
				};
				final boolean traceable = f[12].equals(rule);
				require((contract.isEmpty() || contract.equals(f[2]) && work == rowWork)
					&& PhantomCombatScenarioGenerator.digest(f[1] + "\n" + f[2]).equals(unit)
					&& f[4].equals(Integer.toString(minimum)) && f[5].equals("1")
					&& (traceable || rowWork == Work.COMPOSITION && f[12].equals("ORDERED_STOCK_OPERATOR_PARITY")), "exact native mechanical contract");
				contract = f[2];
				work = rowWork;
				final var stage = Stage.valueOf(f[6]);
				require(declared.add(stage), "one admission panel per stage");
				if (traceable && f[9].equals("0") && f[10].equals("0")) { ready.add(stage); }
			}
		}
		if (contract.isEmpty()) { return null; }
		require(declared.equals(EnumSet.allOf(Stage.class)), "all three admission phases declared");
		final var reserves = reserveTable == null ? Map.<String, Order>of() : admissionReserves(reserveTable, unit, index);
		require(reserves.isEmpty() || work == Work.APPLICABILITY && AcademyInitialEvidence072.permitsPreparationReserve(contract)
			|| work == Work.PRIVATE_EXECUTOR && AcademyInitialPrivateDispatch072.permitsEventReserve(contract),
			"a reserve needs a named prerequisite and an independent fixture");
		return new MechanicalAdmission(contract, work, ready, reserves);
	}

	private static Map<String, Order> admissionReserves(Path table, String unit, String index) throws IOException
	{
		final var reserves = new HashMap<String, Order>();
		final var fixtures = new HashSet<String>();
		try (var in = reader(table))
		{
			header(in, AcademyInitialCurriculum072.RESERVE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.RESERVE_COLUMNS.length, "mechanical reserve columns");
				if (!f[0].equals(unit)) { continue; }
				final var stage = Stage.valueOf(f[1]);
				final var objective = AcademyObjectivePlan.decode(f[3]);
				final long seed = Long.parseLong(f[5]);
				require(f[2].matches("[a-f0-9]{64}") && !f[2].equals(f[4]) && fixtures.add(f[4])
					&& objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[4])
					&& seed == AcademyInitialCurriculum072.orderSeed(index, stage, Execution.PRIMITIVE, f[4], f[3], 0),
					"unique preregistered reserve without a historical holdout");
				require(reserves.putIfAbsent(f[2], new Order(stage, Execution.PRIMITIVE, objective, f[4], 0, seed,
					Integer.parseInt(f[6]), unit)) == null, "at most one reserve per primary scene");
			}
		}
		return Map.copyOf(reserves);
	}

	private static void requireMechanicalOrders(List<Order> orders) throws IOException
	{
		final var fixtures = new HashSet<String>();
		for (var order : orders)
		{
			require(order.execution() == Execution.PRIMITIVE && order.replicate() == 0 && fixtures.add(order.fixture()),
				"mechanical admission requires distinct reserved primitive scenes");
		}
	}

	private static Assessment assessMechanicalAdmission(ProofInput input, MechanicalAdmission guard, Stage stage, String fitPin,
		String qualPin, WorkBlocks blocks) throws IOException
	{
		requireMechanicalOrders(blocks.primary().stream().map(Block::order).toList());
		final var bank = input.root().resolve("initial-fit-observations");
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		final var witness = witnesses(input.strata(), input.unit(), stage);
		final int required = witness.fixtures().size();
		final String scope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
		final String acceptedStatus = switch (guard.work())
		{
			case COMPOSITION -> AcademyInitialComposition072.MATCHED;
			case PRIVATE_EXECUTOR -> AcademyInitialPrivateDispatch072.MATCHED;
			default -> "NATIVE_ADMITTED";
		};
		int admitted = 0;
		final var evidence = new StringWriter();
		try (var out = new BufferedWriter(evidence))
		{
			row(out, "driver", "fixture", "seed", "nativeEvidence", "admission", "reservation");
			for (var block : blocks.primary())
			{
				final var observation = readMechanicalObservation(input, bank, scope, block, fitPin, qualPin);
				final var order = block.order();
				String status = writeAdmission(out, guard, block, observation, "PRIMARY");
				final var reserve = blocks.reserve().get(order.fixture());
				if (reserve != null && observation != null && guard.mayUseReserve(observation.result()))
				{
					final var replacement = readObservation(bank, scope, reserve, reserve.stockFirst());
					status = writeAdmission(out, guard, reserve, replacement, "RESERVE:" + order.fixture());
				}
				if (status.equals(acceptedStatus))
				{
					admitted++;
					witness.fixtures().remove(order.fixture());
				}
			}
		}
		final boolean accepted = guard.ready().contains(stage) && witness.withoutFixture() == 0 && required > 0
			&& witness.fixtures().isEmpty() && admitted == blocks.primary().size() && admitted >= AcademyInitialCurriculum072.PARITY_FIXTURES;
		final var buffer = new StringWriter();
		try (var out = new BufferedWriter(buffer))
		{
			final String schema = switch (guard.work())
			{
				case COMPOSITION -> CALLBACK_ORDER;
				case PRIVATE_EXECUTOR -> PRIVATE_DISPATCH;
				default -> MECHANICAL_ADMISSION;
			};
			final String witnessed = switch (guard.work())
			{
				case COMPOSITION -> "CALLBACK_ORDER_WITNESSED";
				case PRIVATE_EXECUTOR -> "PRIVATE_DISPATCH_WITNESSED";
				default -> "ADMISSION_WITNESSED";
			};
			row(out, schema, input.plan(), input.index(), input.reader(), input.unit(), fitPin, qualPin);
			row(out, "stage", stage, "contract", guard.contract(), "scope", scope);
			row(out, "reserved", blocks.primary().size(), "nativeAdmitted", admitted, "requiredWitnesses", required,
				"pendingWitnesses", witness.fixtures().size(), "strataWithoutFixture", witness.withoutFixture());
			row(out, "conclusion", accepted ? witnessed : "OPEN", "nativeCourseCredit", "NONE");
			out.write(evidence.toString());
		}
		return new Assessment(buffer.toString(), accepted);
	}

	private static Assessment assessStockRoll(ProofInput input, MechanicalAdmission panel, Stage stage, String fitPin,
		String qualPin, List<Block> blocks) throws IOException
	{
		requireMechanicalOrders(blocks.stream().map(Block::order).toList());
		final var bank = input.root().resolve("initial-fit-observations");
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		final var witness = witnesses(input.strata(), input.unit(), stage);
		final String scope = stage == Stage.FIT ? input.fitScope() : mechanicalScope(input.plan(), stage);
		final var draws = new ArrayList<AcademyInitialRoll072.Draw>();
		final var evidence = new StringWriter();
		try (var out = new BufferedWriter(evidence))
		{
			row(out, "driver", "fixture", "seed", "nativeEvidence", "stockProbability", "nativeLanded", "observation");
			for (var block : blocks)
			{
				final var order = block.order();
				final var skill = AcademyMechanisticModel.rank(order.objective().first(), order.objective().firstRank());
				require(AcademyInitialRoll072.supports(skill) && AcademyInitialRoll072.family(order.objective(), skill).equals(panel.contract()),
					"stock roll reader preserves the exact registered branch");
				final var observed = readObservation(bank, scope, block, block.stockFirst());
				final var draw = observed == null ? null : AcademyInitialRoll072.read(order.objective(), observed.result(), panel.contract());
				if (draw != null)
				{
					draws.add(draw);
					witness.fixtures().remove(order.fixture());
				}
				row(out, order.objective().id(), order.fixture(), order.seed(), observed == null ? "-" : observed.pin(),
					draw == null ? "-" : Double.toHexString(draw.probability()), draw == null ? "-" : draw.succeeded(),
					observed == null ? "AWAITING_RESERVED_SCENE" : draw == null ? "NO_ATTRIBUTED_STOCK_ROLL" : "NATIVE_ROLL");
			}
		}
		final var gate = AcademyBasicCalibration072.independentRollGate(draws);
		final boolean accepted = panel.ready().contains(stage) && witness.withoutFixture() == 0 && witness.fixtures().isEmpty()
			&& draws.size() == blocks.size() && gate == AcademyBasicCalibration072.Gate.MATCHED_RESERVED_SAMPLE;
		final var buffer = new StringWriter();
		try (var out = new BufferedWriter(buffer))
		{
			row(out, STOCK_ROLL, input.plan(), input.index(), input.reader(), input.unit(), fitPin, qualPin);
			row(out, "stage", stage, "contract", panel.contract(), "scope", scope);
			row(out, "reserved", blocks.size(), "nativeRolls", draws.size(), "pendingWitnesses", witness.fixtures().size(),
				"strataWithoutFixture", witness.withoutFixture(), "calibrationGate", gate);
			row(out, "conclusion", accepted ? "STOCK_ROLL_CALIBRATED_IN_PANEL" : "OPEN", "nativeCourseCredit", "NONE");
			out.write(evidence.toString());
		}
		return new Assessment(buffer.toString(), accepted);
	}

	private static String writeAdmission(BufferedWriter out, MechanicalAdmission guard, Block block, Observation nativeResult,
		String reservation) throws IOException
	{
		final var order = block.order();
		final String status;
		if (nativeResult == null) { status = "AWAITING_RESERVED_SCENE"; }
		else
		{
			status = switch (guard.work())
			{
				case COMPOSITION -> AcademyInitialComposition072.assess(order.objective(), block.recipe(), guard.contract(), nativeResult.result());
				case PRIVATE_EXECUTOR -> AcademyInitialPrivateDispatch072.assess(order.objective(), block.recipe(), guard.contract(), nativeResult.result());
				default -> stockDispatchAdmission(guard.contract(), block, nativeResult.result());
			};
		}
		row(out, order.objective().id(), order.fixture(), order.seed(), nativeResult == null ? "-" : nativeResult.pin(), status, reservation);
		return status;
	}

	private static String stockDispatchAdmission(String contract, Block block, Result result)
	{
		final var objective = block.order().objective();
		final String status = mechanicalAdmission(objective, result);
		if (!status.equals("NATIVE_ADMITTED") || !AcademyStockDispatch072.covers(contract)) { return status; }
		return AcademyStockDispatch072.matches(objective, block.recipe().setup(), contract, result)
			? status : "SHARED_DISPATCH_PATH_NOT_ATTRIBUTED";
	}

	private static String mechanicalAdmission(Objective objective, Result result)
	{
		if (!result.outcome().equals("MEASURED")) { return result.outcome(); }
		final var opening = result.opening();
		final var metrics = result.metrics();
		if (opening == null || opening.compared() || opening.skillId() != objective.first()
			|| !AcademyKnowledge.validComponentContext(opening.relation())
			|| result.atoms().stream().noneMatch(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
				&& atom.ownerId() == metrics.getOrDefault("primitiveOwnerId", -1d)
				&& atom.ownerEpoch() == metrics.getOrDefault("primitiveOwnerEpoch", -1d)
				&& atom.instanceId() == metrics.getOrDefault("primitiveInstanceId", -1d)))
		{ return "NATIVE_INTERVENTION_NOT_ATTRIBUTED"; }
		return "NATIVE_ADMITTED";
	}

	private static void requireIndependentPolicyOrders(List<Order> orders, Stage stage) throws IOException
	{
		require(orders.stream().allMatch(order -> order.execution().hasIndependentPolicyRoute(order.objective(), stage)),
			"this phase requires a stock policy or a projection for the decision the native episode can enact");
	}

	private static void requireIndependentPanel(Path strata, String unit, Stage stage) throws IOException
	{
		final var panel = witnesses(strata, unit, stage);
		require(panel.withoutFixture() == 0 && !panel.fixtures().isEmpty(),
			"reserve all independent strata before issuing this phase");
	}

	private record Assessment(String canonical, boolean accepted) { }

	private record PolicyArm(Block block, boolean stock, boolean prepare) { }
	private record PolicyAdvance(PolicyProgress progress, String boundary, int attempts, int recoveryArms, int preparations, int frameAssessments)
	{
		int work() { return attempts + preparations + frameAssessments; }
	}

	private record PolicyProgress(Assessment assessment, String boundary, PolicyArm next, int pairs, Set<String> pendingWitnesses,
		int missingWitnesses, int consumedReservations, int minimumPairs, int recoveryUsed, Set<String> nonRepeatable)
	{
		private int availableRecovery(WorkBlocks work)
		{
			return work.recoveryLimit() - recoveryUsed + (next != null && work.isRecovery(consumedReservations) ? 1 : 0);
		}

		int remainingPairs(WorkBlocks work)
		{
			int ordinary = 0, alternatives = 0;
			for (int position = consumedReservations; position < work.primary().size(); position++)
			{
				final var block = work.primary().get(position);
				if (!work.isRecovery(position)) { ordinary++; }
				else if (canRecover(work, block)) { alternatives++; }
			}
			return ordinary + Math.min(alternatives, availableRecovery(work));
		}

		private boolean canRecover(WorkBlocks work, Block block)
		{
			final String witness = work.requiredWitness(block);
			return !nonRepeatable.contains(block.order().objective().id()) && (witness == null || pendingWitnesses.contains(witness));
		}

		String dispatchBoundary(WorkBlocks work)
		{
			if (next == null) { return boundary; }
			if (missingWitnesses > 0) { return "REQUIRED_STRATUM_HAS_NO_FIXTURE"; }
			if (pairs + remainingPairs(work) < minimumPairs) { return "INSUFFICIENT_RESERVED_PAIRS"; }
			final var remainingFixtures = new HashSet<String>();
			final int available = availableRecovery(work);
			for (int position = consumedReservations; position < work.primary().size(); position++)
			{
				final var block = work.primary().get(position);
				if (work.isRecovery(position) && (available == 0 || !canRecover(work, block))) { continue; }
				final String fixture = block.order().fixture();
				remainingFixtures.add(fixture);
				remainingFixtures.addAll(work.alternatives().getOrDefault(fixture, Set.of()));
				final String witness = work.requiredWitness(block);
				if (witness != null) { remainingFixtures.add(witness); }
			}
			return remainingFixtures.containsAll(pendingWitnesses) ? boundary : "REQUIRED_FIXTURE_EXHAUSTED";
		}
	}

	private static void policyBatch(ProofInput input, Stage stage, String fitPin, String qualPin, WorkBlocks work,
		Path output, int maximumArms, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var advanced = advancePolicyPhase(input, stage, fitPin, qualPin, work, maximumArms, idle);
		final var progress = advanced.progress();
		AcademyCourseStorage.seal(output, progress.assessment().canonical(), 128 * 1024);
		System.out.printf("ACADEMY_POLICY_BATCH/1\t%s\t%s\tnativeArms=%d\trecoveryArms=%d\tpaired=%d\treservedBlocks=%d\tremainingBlocks=%d\tcredit=NONE\tfitPreparations=%d\tframeAssessments=%d%n",
			stage, advanced.boundary(), advanced.attempts(), advanced.recoveryArms(), progress.pairs(), work.reservedPairs(),
			progress.remainingPairs(work), advanced.preparations(), advanced.frameAssessments());
		input.reportRoleBookWork();
	}

	private static PolicyAdvance advancePolicyPhase(ProofInput input, Stage stage, String fitPin, String qualPin, WorkBlocks work,
		int maximumArms, AcademyActors.WorldBaseline idle) throws Exception
	{
		final String scope = input.policyScope(stage, fitPin, qualPin);
		if (idle != null && stage == Stage.FIT) { input.requirePolicyFitRuntime(); }
		final var routerRules = stockRouterRules(input, work);
		final var bank = input.root().resolve("initial-fit-observations");
		int observed = 0;
		int recoveryArms = 0;
		int preparations = 0;
		int frameAssessments = 0;
		PolicyProgress progress;
		String boundary;
		for (;;)
		{
			progress = policyProgress(input, stage, fitPin, qualPin, work, routerRules);
			boundary = progress.dispatchBoundary(work);
			final var next = progress.next();
			if (next == null || !boundary.equals(progress.boundary()) || observed + preparations + frameAssessments == maximumArms) { break; }
			require(idle != null, "exclusive native policy batch");
			if (next.prepare())
			{
				final var prepared = input.root().resolve("initial-pvp-prepared");
				if (Files.notExists(prepared, NOFOLLOW_LINKS)) { Files.createDirectory(prepared); }
				preparePolicyBlock(AcademyCampaign.plain(prepared), bank, input.plan(), scope, input.index(), input.reader(), next.block(), idle);
				preparations++;
				continue;
			}
			AcademyInitialEvidence072.issue(input.root(), next.block().order().fixture(), stage, input.plan(), scope);
			final var result = observe(bank, scope, next.block(), next.stock(), idle, frameScreen(input, next.block()));
			if (result == null) { frameAssessments++; }
			else
			{
				observed++;
				if (work.isRecovery(progress.consumedReservations())) { recoveryArms++; }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		return new PolicyAdvance(progress, boundary, observed, recoveryArms, preparations, frameAssessments);
	}

	private static boolean frameScreen(ProofInput input, Block block)
	{
		final var order = block.order();
		return input.frameScreen() && (order.execution() == Execution.COMPARISON || order.execution() == Execution.PVP_COMPARISON)
			&& AcademyNativeEpisode.independentProjectionAvailable(order.objective(), order.stage() == Stage.BLIND);
	}

	private enum PolicyFamilyState { OBSERVATIONS_PENDING, NATIVE_GATE_FAILED, INDEPENDENT_PHASES_PASSED }

	private record PolicyFamilyRun(int attempts, PolicyFamilyState state, String blindProof) { }

	private static void retainedPolicyBatch(ProofInput input, List<InitialFamily> families,
		List<AcademyInitialContinuations072.PolicyTrial> trials, String cost, Path output, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		require(families.stream().allMatch(family -> family.guard() == null && !family.singleEffect()), "retained comparisons have paired controls");
		Files.createDirectory(output);
		final var completed = new TreeMap<String, PolicyFamilyRun>();
		int issued = 0;
		for (int i = 0; i < families.size(); i++)
		{
			final var family = families.get(i).input();
			final int allowance = Math.ceilDiv(limit - issued, families.size() - i);
			final var result = advancePolicyFamily(family, output.resolve(family.unit() + ".tsv"), allowance, idle);
			require(result.attempts() >= 0 && result.attempts() <= allowance, "one shared arm allowance for the retained cohort");
			issued += result.attempts();
			completed.put(family.unit(), result);
		}
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, "ACADEMY_RETAINED_POLICY_FIRST/1", input.plan(), input.index(), input.reader(), cost, "NO_COURSE_CREDIT");
			row(out, "nativeArmsIssued", issued, "batchAllowance", limit);
			for (var item : completed.entrySet())
			{
				final var result = item.getValue();
				row(out, "family", item.getKey(), result.state(), result.attempts(), result.blindProof(), digest(output.resolve(item.getKey() + ".tsv")));
			}
			row(out, "driver", "trial", "acceptedProof", "initialRoute", "families", "heldExactSuccessfulJobs", "heldExactAttemptCap");
			for (var trial : trials)
			{
				final var states = trial.families().stream().map(id -> completed.get(id).state()).toList();
				final String route = states.contains(PolicyFamilyState.NATIVE_GATE_FAILED) ? "EXACT_FIT_FALLBACK"
					: states.contains(PolicyFamilyState.OBSERVATIONS_PENDING) ? "ADVANCE_INDEPENDENT_PAIRED_POLICIES" : "FAMILY_EVIDENCE_READY_FOR_ADMISSION";
				row(out, trial.driver(), trial.trial(), trial.proof(), route, String.join(",", trial.families()),
					trial.successfulJobs(), trial.attemptCap());
			}
		}
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), report.toString(), 512 * 1024);
	}

	private static PolicyFamilyRun advancePolicyFamily(ProofInput input, Path output, int limit, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var panels = new EnumMap<Stage, WorkBlocks>(Stage.class);
		final var assigned = new HashMap<String, Stage>();
		for (Stage stage : Stage.values())
		{
			requireIndependentPanel(input.strata(), input.unit(), stage);
			final var phase = input.policyBlocks(input.orders(stage), stage);
			final var orders = phase.primary().stream().map(Block::order).toList();
			if (stage != Stage.FIT) { requireIndependentPolicyOrders(orders, stage); }
			for (var order : orders)
			{
				final var previous = assigned.putIfAbsent(order.fixture(), stage);
				require(previous == null || previous == stage, "reserved comparison fixture belongs to one independent phase");
			}
			panels.put(stage, phase);
		}
		final boolean stock = panels.get(Stage.FIT).primary().getFirst().order().execution() == Execution.POLICY_EPISODE;
		require(panels.values().stream().flatMap(panel -> panel.primary().stream()).map(Block::order)
			.allMatch(order -> order.execution().arms() == 2 && (order.execution() == Execution.POLICY_EPISODE) == stock),
			"one paired intervention across all phases");
		final var proofs = input.root().resolve("initial-policy-proofs");
		if (Files.notExists(proofs, NOFOLLOW_LINKS)) { Files.createDirectory(proofs); }
		AcademyCampaign.plain(proofs);
		String fitPin = "-", qualPin = "-", blindPin = "-";
		int attempts = 0;
		PolicyFamilyState state = PolicyFamilyState.INDEPENDENT_PHASES_PASSED;
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, input.frameScreen() ? "ACADEMY_POLICY_FAMILY_BATCH/3" : "ACADEMY_POLICY_FAMILY_BATCH/2",
				input.plan(), input.index(), input.reader(), input.unit(), "NO_COURSE_CREDIT");
			policyFamilyRow(out, input.frameScreen(), "freshFrameAssessments",
				"stage", "boundary", "freshArms", "recoveryArms", "pairedBlocks", "proof", "proofSha256", "freshFitPreparations");
			for (Stage stage : Stage.values())
			{
				final var current = advancePolicyPhase(input, stage, fitPin, qualPin, panels.get(stage), limit - attempts, idle);
				attempts += current.work();
				final var progress = current.progress();
				final var proof = proofPath(input, proofs, stage);
				if (!progress.assessment().accepted())
				{
					require(Files.notExists(proof, NOFOLLOW_LINKS), "published policy proof lost its evidence");
					state = progress.next() != null && progress.boundary().equals(current.boundary())
						? PolicyFamilyState.OBSERVATIONS_PENDING : PolicyFamilyState.NATIVE_GATE_FAILED;
					policyFamilyRow(out, input.frameScreen(), current.frameAssessments(), stage, current.boundary(),
						current.attempts(), current.recoveryArms(), progress.pairs(), "-", "-", current.preparations());
					break;
				}
				AcademyCourseStorage.seal(proof, progress.assessment().canonical(), 128 * 1024);
				final String pin = digest(proof);
				policyFamilyRow(out, input.frameScreen(), current.frameAssessments(), stage, "ACCEPTED", current.attempts(),
					current.recoveryArms(), progress.pairs(), input.root().relativize(proof), pin, current.preparations());
				if (stage == Stage.FIT) { fitPin = pin; }
				if (stage == Stage.QUALIFICATION) { qualPin = pin; }
				if (stage == Stage.BLIND) { blindPin = pin; }
			}
		}
		AcademyCourseStorage.seal(output, report.toString(), 4096);
		return new PolicyFamilyRun(attempts, state, blindPin);
	}

	private static void policyFamilyRow(BufferedWriter out, boolean frameScreen, Object assessments, Object... columns) throws IOException
	{
		if (!frameScreen) { row(out, columns); return; }
		final var fields = java.util.Arrays.copyOf(columns, columns.length + 1);
		fields[columns.length] = assessments;
		row(out, fields);
	}

	private static List<AcademyStockRoleRouter072.Rule> stockRouterRules(ProofInput input, WorkBlocks work) throws IOException
	{
		final boolean stock = work.primary().getFirst().order().execution() == Execution.POLICY_EPISODE;
		require(!input.routerProbe() || stock, "stock role router replay needs a paired stock policy unit");
		if (!stock || input.routerProfile() == AcademyStockRoleRouter072.Profile.NONE) { return List.of(); }
		final var framesByPhase = new ArrayList<Set<AcademyStockRoleRouter072.Frame>>();
		for (Stage stage : Stage.values())
		{
			final var orders = input.orders(stage);
			// Inspect reservations before outcomes. A split must be represented independently in each phase.
			final var blocks = input.policyBlocks(orders, stage).primary();
			final var frames = new HashSet<AcademyStockRoleRouter072.Frame>();
			for (var block : blocks) { frames.add(input.roleFrame(block)); }
			framesByPhase.add(frames);
		}
		return AcademyStockRoleRouter072.supported(input.routerProfile(), framesByPhase);
	}

	private record InterventionBlock(Map<RolePolicy, Observation> observed, PolicyArm next, String admission) { }

	private static InterventionBlock interventionBlock(Path bank, String scope, Block block, List<RolePolicy> roles) throws IOException
	{
		final var observed = new LinkedHashMap<RolePolicy, Observation>();
		String matchedState = "";
		for (var role : AcademyStockRoleIntervention072.issueOrder(roles, block.order().seed()))
		{
			final var arm = block.withChallenger(role);
			final boolean stock = role == RolePolicy.STOCK;
			final var result = readObservation(bank, scope, arm, stock);
			if (result == null) { return new InterventionBlock(observed, new PolicyArm(arm, stock, false), "PENDING"); }
			observed.put(role, result);
			final String refusal = armRefusal(arm, stock, result);
			if (!refusal.isEmpty()) { return new InterventionBlock(observed, null, refusal); }
			if (!matchedState.isEmpty() && !matchedState.equals(result.policyInitial()))
			{ return new InterventionBlock(observed, null, "UNMATCHED_POLICY_STATE"); }
			matchedState = result.policyInitial();
		}
		return new InterventionBlock(observed, null, "MATCHED");
	}

	// Reopen a real matched FIT block for the isolated consumer check. No order, claim or proof can be issued here.
	static Map<RolePolicy, Result> recordedRoleFit(Path root, Path orders, String index, String scope, String unit, String driver,
		RecipeEntry entry) throws IOException
	{
		require(entry.stage() == Stage.FIT && entry.executions().contains(Execution.POLICY_EPISODE), "recorded policy FIT only");
		final var recipe = entry.originalRecipe();
		final var bank = AcademyCampaign.plain(root.resolve("initial-fit-observations"));
		final var roles = AcademyStockRoleIntervention072.portfolio(recipe);
		try (var in = reader(orders))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "exact frozen orders");
			for (String line; (line = in.readLine()) != null;)
			{
				if (!line.startsWith("FIT\tPOLICY_EPISODE\t" + driver + "\t")) { continue; }
				final var f = line.split("\t", -1);
				require(f.length == 9, "original FIT order shape");
				if (!List.of(f[8].split(",")).contains(unit)) { continue; }
				final var order = decodeOrder(f, index, Stage.FIT, Long.parseLong(f[5]));
				require(order.fixture().equals(Job.fixturePin(recipe)) && recipe.durationSeconds() == order.seconds(), "same role fixture");
				final var trial = interventionBlock(bank, scope, new Block(order, recipe, ""), roles);
				if (!trial.admission().equals("MATCHED")) { continue; }
				final var outcomes = new EnumMap<RolePolicy, Result>(RolePolicy.class);
				trial.observed().forEach((role, observed) -> outcomes.put(role, observed.result()));
				return Map.copyOf(outcomes);
			}
		}
		return Map.of();
	}

	private static PolicyProgress interventionFitProgress(ProofInput input, WorkBlocks work) throws IOException
	{
		final var blocks = work.primary();
		final var roles = AcademyStockRoleIntervention072.portfolio(blocks.getFirst().recipe());
		require(!roles.isEmpty() && AcademyStockRoleIntervention072.SAMPLE == POLICY_BLOCKS
			&& blocks.stream().allMatch(block -> block.order().execution() == Execution.POLICY_EPISODE
				&& AcademyStockRoleIntervention072.portfolio(block.recipe()).equals(roles)),
			"one fixed stock role portfolio across the FIT panel");
		final var bank = input.root().resolve("initial-fit-observations");
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		final String scope = input.policyScope(Stage.FIT, "-", "-");
		final var samples = new EnumMap<RolePolicy, List<Double>>(RolePolicy.class);
		for (var role : roles) { samples.put(role, new ArrayList<>()); }
		final var witnessPlan = witnesses(input.strata(), input.unit(), Stage.FIT);
		final var pending = witnessPlan.fixtures();
		final int requiredWitnesses = pending.size();
		final var evidence = new ArrayList<String[]>();
		int paired = 0, consumed = 0, recoveryUsed = 0;
		String boundary = "END_OF_RESERVED_INPUTS";
		PolicyArm next = null;
		for (var block : blocks)
		{
			final String fixture = block.order().fixture();
			final String witness = work.requiredWitness(block);
			final var aliases = work.alternatives().getOrDefault(fixture, Set.of());
			final boolean recovery = work.isRecovery(consumed);
			if (witness != null && (!pending.contains(witness) || recoveryUsed == work.recoveryLimit())
				|| paired == POLICY_BLOCKS && witness == null && !pending.contains(fixture) && java.util.Collections.disjoint(aliases, pending))
			{
				consumed++;
				continue;
			}
			if (recovery)
			{
				if (recoveryUsed == work.recoveryLimit())
				{
					boundary = "RECOVERY_BUDGET_EXHAUSTED";
					break;
				}
				recoveryUsed++;
			}
			final var trial = interventionBlock(bank, scope, block, roles);
			final boolean matched = trial.admission().equals("MATCHED");
			final var physical = trial.observed().values().stream().map(Observation::pin).toList();
			final var arms = new ArrayList<String>();
			final double control = matched ? utility(block, trial.observed().get(RolePolicy.STOCK).result()) : Double.NaN;
			for (var entry : trial.observed().entrySet())
			{
				final var role = entry.getKey();
				final double delta = matched ? utility(block, entry.getValue().result()) - control : Double.NaN;
				arms.add(role.name() + "=" + entry.getValue().pin() + "=" + (matched ? Double.toHexString(delta) : "-"));
				if (matched && role != RolePolicy.STOCK && paired < POLICY_BLOCKS) { samples.get(role).add(delta); }
			}
			if (!physical.isEmpty())
			{
				evidence.add(new String[] { block.order().objective().id(), fixture, Long.toString(block.order().seed()), physical.getFirst(),
					physical.size() > 1 ? physical.get(1) : "-", trial.admission(), String.join(",", arms) });
			}
			if (trial.next() != null)
			{
				next = trial.next();
				boundary = physical.isEmpty() ? "AWAITING_RESERVED_FIRST_ARM" : "AWAITING_RESERVED_SECOND_ARM";
				break;
			}
			consumed++;
			if (!matched) { continue; }
			paired = Math.min(POLICY_BLOCKS, paired + 1);
			pending.remove(fixture);
			pending.removeAll(aliases);
			if (witness != null) { pending.remove(witness); }
			if (!AcademyStockRoleIntervention072.reachable(samples, POLICY_BLOCKS - paired))
			{
				boundary = "FIXED_SAMPLE_CANNOT_PASS";
				break;
			}
			if (paired == POLICY_BLOCKS && pending.isEmpty() && witnessPlan.withoutFixture() == 0)
			{
				boundary = "FIXED_SAMPLE_AND_STRATA_COMPLETE";
				break;
			}
		}
		final var selection = AcademyStockRoleIntervention072.fit(samples);
		final boolean accepted = selection.isPresent() && pending.isEmpty() && witnessPlan.withoutFixture() == 0;
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, POLICY, input.plan(), input.index(), input.producer(), input.reader(), input.unit(), "-", "-");
			row(out, "policyAgenda", input.policyAgenda());
			row(out, "stage", Stage.FIT, "evaluatedBlocks", evidence.size(), "nativePairs", paired, "completeProjectedPairs", paired);
			row(out, "fixedPanelGate", POLICY_BLOCKS, "positiveWitnessesRequired", AcademyStockRoleIntervention072.fitWins(roles.size()),
				"signedHypotheses", 2 * roles.size(), "commonNativeControl", "true");
			row(out, "representativeFixtures", requiredWitnesses, "pending", pending.size(), "strataWithoutFixture", witnessPlan.withoutFixture());
			row(out, "sharedRecovery", "pairsAtCursor", recoveryUsed, "phaseLimit", work.recoveryLimit());
			if (accepted)
			{
				final var chosen = selection.orElseThrow();
				row(out, AcademyStockRoleIntervention072.ARM, AcademyStockRoleIntervention072.tag(chosen.role()));
				row(out, "stockDirection", chosen.direction());
				if (chosen.direction() == 0) { row(out, AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW); }
				final var selected = samples.get(chosen.role());
				row(out, "referenceArmPreference", AcademyAdaptivePlanner.preference(selected), "projectionPreference",
					AcademyAdaptivePlanner.preference(orientedMargins(chosen.direction(), selected)), "candidate", stockCandidate(chosen.direction()));
			}
			else
			{
				row(out, AcademyStockRoleIntervention072.ARM, "OPEN");
				row(out, "referenceArmPreference", "-", "projectionPreference", "-", "candidate", "UNFIT_FALLBACK");
			}
			row(out, "boundary", boundary, "requiredNext", "QUALIFICATION_THEN_FROZEN_POLICY_BLIND", "nativeCourseCredit", "NONE");
			row(out, "driver", "fixture", "seed", "firstPhysical", "secondPhysical", "admission", "nativeRoleObservations");
			for (var sample : evidence) { row(out, (Object[]) sample); }
		}
		return new PolicyProgress(new Assessment(report.toString(), accepted), boundary, next, paired, Set.copyOf(pending),
			witnessPlan.withoutFixture(), consumed, POLICY_BLOCKS, recoveryUsed, Set.of());
	}

	private static PolicyProgress policyProgress(ProofInput input, Stage stage, String fitPin, String qualPin, WorkBlocks work,
		List<AcademyStockRoleRouter072.Rule> routerRules) throws IOException
	{
		final var blocks = work.primary();
		require(blocks.stream().allMatch(block -> block.order().execution().arms() == 2), "policy FIT needs matched comparisons");
		final boolean stockVariant = blocks.getFirst().order().execution() == Execution.POLICY_EPISODE;
		final boolean factored = stockVariant && input.stockInterventions();
		if (factored && stage == Stage.FIT) { return interventionFitProgress(input, work); }
		final var frozenRole = factored ? AcademyStockRoleIntervention072.frozen(frozenPolicyRows(input, fitPin, true)) : null;
		final boolean projectedBlind = stage == Stage.BLIND && !stockVariant;
		final boolean routed = !routerRules.isEmpty();
		final boolean allowGuaranteedPrefix = input.witnessesFirst() && stockVariant && !routed;
		final boolean currentAgenda = input.policyAgenda().equals(AcademyInitialCurriculum072.POLICY_AGENDA);
		final boolean directionalStock = stockVariant && currentAgenda;
		final boolean directionalProjection = !stockVariant && input.directionalProjection();
		final boolean directional = directionalStock || directionalProjection;
		final boolean chooseDirection = directional && stage == Stage.FIT;
		final var profile = input.routerProfile();
		final var frozenRoute = routed && !chooseDirection ? AcademyStockRoleRouter072.frozen(profile, frozenPolicyRows(input, fitPin, true))
			: java.util.Optional.<AcademyStockRoleRouter072.Rule>empty();
		require(frozenRoute.isEmpty() || routerRules.contains(frozenRoute.orElseThrow()), "frozen route belongs to each independent panel");
		final int frozenDirection = routed ? (frozenRoute.isPresent() ? 1 : 0)
			: directional && !chooseDirection ? readFrozenPolicyDirection(input, fitPin, stockVariant) : 1;
		final boolean retentionBlind = directionalProjection && projectedBlind && frozenDirection == -1;
		final boolean equivalence = directional && input.policyEquivalence() && (chooseDirection || frozenDirection == 0);
		final boolean filterAbstentions = !stockVariant && (currentAgenda || input.policyAgenda().equals(AcademyInitialCurriculum072.PROJECTED_ABSTENTION_AGENDA));
		final boolean screenRecovery = !stockVariant && input.projectedRecovery();
		require(blocks.stream().allMatch(block -> (block.order().execution() == Execution.POLICY_EPISODE) == stockVariant),
			"one meaning of the intervention for the entire policy family");
		require(!factored || blocks.stream().allMatch(block -> AcademyStockRoleIntervention072.portfolio(block.recipe()).contains(frozenRole)),
			"the frozen intervention applies to the independent panel");
		final var bank = input.root().resolve("initial-fit-observations");
		if (Files.exists(bank, NOFOLLOW_LINKS)) { AcademyCampaign.plain(bank); }
		final String scope = input.policyScope(stage, fitPin, qualPin);
		final var margins = new ArrayList<Double>();
		final var orientation = new ArrayList<Double>();
		final var routedSample = new ArrayList<AcademyStockRoleRouter072.Pair>();
		final var routedEvidence = new HashMap<String, AcademyStockRoleRouter072.Pair>();
		final var evidence = new ArrayList<String[]>();
		final var frameRefusals = new ArrayList<String[]>();
		final var witnessPlan = witnesses(input.strata(), input.unit(), stage);
		final var pendingWitnesses = witnessPlan.fixtures();
		final var nonRepeatable = new HashSet<String>();
		final int requiredWitnesses = pendingWitnesses.size();
		int differentOpenings = 0;
		int consumedReservations = 0;
		int recoveryUsed = 0;
		String boundary = "END_OF_RESERVED_INPUTS";
		PolicyArm next = null;
		boolean guaranteed = false;
		boolean equivalenceReachable = equivalence;
		for (var original : blocks)
		{
			final String fixture = original.order().fixture();
			final String driver = original.order().objective().id();
			final String witness = work.requiredWitness(original);
			final var alternatives = work.alternatives().getOrDefault(fixture, Set.of());
			final boolean recovery = work.isRecovery(consumedReservations);
			if (witness != null && (!pendingWitnesses.contains(witness) || recoveryUsed == work.recoveryLimit())
				|| recovery && nonRepeatable.contains(driver))
			{
				consumedReservations++;
				continue;
			}
			if ((input.witnessesFirst() || consumedReservations >= work.ordinaryCount()) && (margins.size() == POLICY_BLOCKS || guaranteed)
				&& !pendingWitnesses.contains(fixture) && java.util.Collections.disjoint(alternatives, pendingWitnesses))
			{
				consumedReservations++;
				continue;
			}
			if (recovery)
			{
				if (recoveryUsed == work.recoveryLimit())
				{
					boundary = "RECOVERY_BUDGET_EXHAUSTED";
					break;
				}
				recoveryUsed++;
			}
			final var staged = stage == Stage.FIT ? prepared(input.root().resolve("initial-pvp-prepared"), scope,
				scope.equals(input.plan()) ? null : input.producer(), original) : null;
			if (staged != null && (staged.block() == null || !staged.block().order().objective().id().equals(original.order().objective().id())))
			{
				requireUnusedFrame(bank, scope, input.index(), original);
			}
			if (staged != null && staged.block() == null)
			{
				if (screenRecovery) { nonRepeatable.add(driver); }
				consumedReservations++;
				evidence.add(new String[] { staged.original(), original.order().fixture(), Long.toString(original.order().seed()),
					staged.pin(), "-", "PREPARATION_" + staged.outcome(), "-", "-" });
				continue;
			}
			final var block = factored ? original.withChallenger(frozenRole) : staged == null ? original : staged.block();
			final boolean stockFirst = block.stockFirst();
			final var firstRefusal = frameScreen(input, block) ? readFrameRefusal(bank, scope, block, stockFirst) : null;
			if (firstRefusal != null)
			{
				recordFrameRefusal(block, stockFirst, firstRefusal, "-", screenRecovery, nonRepeatable, frameRefusals, evidence);
				consumedReservations++;
				continue;
			}
			final var first = readObservation(bank, scope, block, stockFirst);
			if (first == null)
			{
				boundary = "AWAITING_RESERVED_FIRST_ARM";
				next = new PolicyArm(block, stockFirst, staged == null && stage == Stage.FIT
					&& block.order().execution() == Execution.PVP_COMPARISON);
				break;
			}
			final var objective = block.order().objective();
			final String firstGate = armRefusal(block, stockFirst, first);
			if (!firstGate.isEmpty() || !matchesPreparedState(block, first))
			{
				if (screenRecovery && first.forecast().rejectsRepeatedFrame()) { nonRepeatable.add(driver); }
				consumedReservations++;
				evidence.add(new String[] { objective.id(), block.order().fixture(), Long.toString(block.order().seed()),
					first.pin(), "-", firstGate.isEmpty() ? "PREPARED_STATE_DRIFT" : firstGate, "-", "-" });
				continue;
			}
			// Eligibility comes from the captured starting frame. An abstention cannot clear a witness or contribute a pair.
			if (filterAbstentions && !first.forecast().admitsDirection())
			{
				if (screenRecovery && first.forecast().rejectsRepeatedFrame()) { nonRepeatable.add(driver); }
				consumedReservations++;
				evidence.add(new String[] { objective.id(), block.order().fixture(), Long.toString(block.order().seed()),
					first.pin(), "-", "MODEL_ABSTAINED_" + first.forecast().status() + "_" + first.forecast().pressure(), "-", "-" });
				continue;
			}
			final var secondRefusal = frameScreen(input, block) ? readFrameRefusal(bank, scope, block, !stockFirst) : null;
			if (secondRefusal != null)
			{
				recordFrameRefusal(block, !stockFirst, secondRefusal, first.pin(), screenRecovery, nonRepeatable, frameRefusals, evidence);
				consumedReservations++;
				continue;
			}
			final var second = readObservation(bank, scope, block, !stockFirst);
			if (second == null)
			{
				boundary = "AWAITING_RESERVED_SECOND_ARM";
				next = new PolicyArm(block, !stockFirst, false);
				break;
			}
			consumedReservations++;
			String gate = pairGate(block, first, second);
			if (gate.isEmpty() && !matchesPreparedState(block, second)) { gate = "PREPARED_STATE_DRIFT"; }
			if (!gate.isEmpty() && screenRecovery && second.forecast().rejectsRepeatedFrame()) { nonRepeatable.add(driver); }
			String raw = "-", oriented = "-";
			if (gate.isEmpty())
			{
				final double delta = pairDelta(block, first, second);
				raw = Double.toHexString(delta);
				final boolean fixedSample = margins.size() < POLICY_BLOCKS;
				if (fixedSample) { margins.add(delta); }
				// Decide eligibility from the pre-dispatch frame. Native reward cannot select the model's applicability domain.
				final var forecast = first.forecast();
				if (stockVariant || forecast.admitsDirection())
				{
					pendingWitnesses.remove(block.order().fixture());
					pendingWitnesses.removeAll(alternatives);
					if (witness != null) { pendingWitnesses.remove(witness); }
					final boolean differentOpening = projectedBlind && first.result().opening().skillId() != second.result().opening().skillId();
					if (fixedSample && differentOpening) { differentOpenings++; }
					final double prediction = stockVariant || projectedBlind ? 1d : Double.parseDouble(forecast.delta());
					double value = retentionBlind ? projectedRetentionMargin(delta, differentOpening) : Math.copySign(1d, prediction) * delta;
					if (routed)
					{
						final var pair = new AcademyStockRoleRouter072.Pair(input.roleFrame(block), delta);
						if (fixedSample) { routedSample.add(pair); }
						routedEvidence.put(block.order().fixture() + ":" + block.order().seed(), pair);
						if (frozenRoute.isPresent()) { value = frozenRoute.orElseThrow().orient(pair); }
					}
					if (fixedSample) { orientation.add(value); }
					if (equivalenceReachable && !policyEquivalenceReachable(List.of(value), projectedBlind, differentOpening ? 1 : 0))
					{ equivalenceReachable = false; }
					oriented = Double.toHexString(value);
				}
			}
			evidence.add(new String[] { objective.id(), block.order().fixture(), Long.toString(block.order().seed()),
				first.pin(), second.pin(), gate.isEmpty() ? "MATCHED" : gate, raw, oriented });
			final boolean reachable = routed && chooseDirection ? equivalenceReachable || AcademyStockRoleRouter072.reachable(profile, routerRules, routedSample)
				: chooseDirection ? equivalenceReachable || AcademyAdaptivePlanner.stockPolicyFitReachable(orientation)
				: equivalence ? equivalenceReachable
				: stage == Stage.BLIND && !retentionBlind ? AcademyAdaptivePlanner.policyBlindReachable(orientedMargins(frozenDirection, orientation))
					: AcademyAdaptivePlanner.preferenceReachable(frozenDirection, orientation);
			if (margins.size() != orientation.size() || !reachable
				|| projectedBlind && margins.size() == POLICY_BLOCKS && differentOpenings == 0)
			{
				boundary = "FIXED_SAMPLE_CANNOT_PASS";
				break;
			}
			guaranteed = chooseDirection && stockVariant && !routed ? AcademyAdaptivePlanner.stockPolicyFitDirection(orientation) != 0
				: allowGuaranteedPrefix && !equivalence
					&& AcademyAdaptivePlanner.stockPolicyGuaranteed(stage == Stage.BLIND, orientedMargins(frozenDirection, orientation));
			if ((margins.size() == POLICY_BLOCKS || guaranteed) && pendingWitnesses.isEmpty() && witnessPlan.withoutFixture() == 0)
			{
				boundary = margins.size() == POLICY_BLOCKS ? "FIXED_SAMPLE_AND_STRATA_COMPLETE" : "FIXED_GATE_GUARANTEED_AND_STRATA_COMPLETE";
				break;
			}
		}
		final var route = routed && chooseDirection ? AcademyStockRoleRouter072.fit(profile, routerRules, routedSample) : frozenRoute;
		final int direction = routed ? (route.isPresent() ? 1 : 0)
			: chooseDirection ? AcademyAdaptivePlanner.stockPolicyFitDirection(orientation) : frozenDirection;
		final var oriented = routed && chooseDirection && route.isPresent()
			? routedSample.stream().map(route.orElseThrow()::orient).toList() : orientedMargins(direction, orientation);
		final double nativePreference = margins.size() == POLICY_BLOCKS ? AcademyAdaptivePlanner.preference(margins) : Double.NaN;
		final double stockPreference = oriented.size() == POLICY_BLOCKS ? AcademyAdaptivePlanner.preference(oriented) : Double.NaN;
		final boolean equivalent = equivalenceReachable && direction == 0 && orientation.size() == POLICY_BLOCKS;
		final boolean statisticalGate = direction == 0 ? equivalent
			: chooseDirection ? stockVariant || orientation.size() == POLICY_BLOCKS : guaranteed
				|| (stage == Stage.BLIND && !retentionBlind ? AcademyAdaptivePlanner.policyBlindAccepts(oriented) : stockPreference == 1d);
		final boolean accepted = statisticalGate && pendingWitnesses.isEmpty() && witnessPlan.withoutFixture() == 0
			&& (route.isEmpty() || AcademyStockRoleRouter072.bothChoicesWitnessed(route.orElseThrow(), routedSample))
			&& (!projectedBlind || differentOpenings > 0);
		final String candidate = !accepted ? "UNFIT_FALLBACK" : routed && route.isPresent() ? "ROUTED_STOCK_ROLE_POLICY"
			: stockVariant ? stockCandidate(direction) : projectedCandidate(direction);
		final int requiredPairs = equivalent || equivalence && !chooseDirection ? POLICY_BLOCKS
			: routed && chooseDirection ? profile.fitWins()
			: routed ? AcademyAdaptivePlanner.STOCK_POLICY_POSITIVE_WITNESSES
			: chooseDirection && stockVariant ? AcademyAdaptivePlanner.STOCK_POLICY_FIT_WITNESSES
			: allowGuaranteedPrefix ? AcademyAdaptivePlanner.STOCK_POLICY_POSITIVE_WITNESSES : POLICY_BLOCKS;
		final var buffer = new StringWriter();
		try (var out = new BufferedWriter(buffer))
		{
			row(out, POLICY, input.plan(), input.index(), input.producer(), input.reader(), input.unit(), fitPin, qualPin);
			if (input.witnessesFirst()) { row(out, "policyAgenda", input.policyAgenda()); }
			if (stockVariant && input.stockChallenger() == RolePolicy.CONTEXTUAL)
			{ row(out, AcademyInitialCurriculum072.STOCK_POLICY_FIELD, AcademyInitialCurriculum072.CONTEXTUAL_STOCK_POLICY); }
			if (routed)
			{
				row(out, AcademyStockRoleRouter072.FIELD, profile.schema,
					accepted ? route.map(Enum::name).orElse("EQUIVALENT") : "OPEN");
				row(out, "stockRoleSupportedRules", routerRules.stream().map(Enum::name).collect(java.util.stream.Collectors.joining(",")));
				if (chooseDirection) { row(out, "stockRoleFitMaximumPossible", AcademyStockRoleRouter072.maximumPossible(routerRules, routedSample)); }
				if (input.routerProbe()) { row(out, AcademyStockRoleRouter072.READ_ONLY, "FIT_HYPOTHESIS_ONLY"); }
			}
			row(out, "stage", stage, "evaluatedBlocks", evidence.size(), "nativePairs", margins.size(), "completeProjectedPairs", orientation.size());
			if (allowGuaranteedPrefix || routed)
			{
				row(out, "fixedPanelGate", POLICY_BLOCKS, "positiveWitnessesRequired", requiredPairs,
					"allUnseenPairsCountAgainstIntervention", "true", "guaranteed", guaranteed);
			}
			if (directionalStock && !routed) { row(out, "stockDirection", direction); }
			if (factored) { row(out, AcademyStockRoleIntervention072.ARM, AcademyStockRoleIntervention072.tag(frozenRole)); }
			if (accepted && equivalent) { row(out, AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW); }
			if (directionalProjection)
			{
				row(out, "projectedPolicyDirection", AcademyInitialCurriculum072.PROJECTED_POLICY_DIRECTION, direction);
				if (retentionBlind) { row(out, "projectedBlindRetentionGate", "NATIVE_STOCK_SUPERIORITY_WITH_CHANGED_OPENINGS"); }
			}
			if (!work.witnessRecovery().isEmpty()) { row(out, "sharedRecovery", "pairsAtCursor", recoveryUsed, "phaseLimit", work.recoveryLimit()); }
			if (screenRecovery) { row(out, "inapplicableRecoveryRecipes", nonRepeatable.size()); }
			row(out, "representativeFixtures", requiredWitnesses, "pending", pendingWitnesses.size(), "strataWithoutFixture", witnessPlan.withoutFixture());
			row(out, "referenceArmPreference", Double.isNaN(nativePreference) ? "-" : nativePreference,
				directionalProjection ? "frozenDirectionPreference" : "projectionPreference",
				Double.isNaN(stockPreference) ? "-" : stockPreference, "candidate", candidate);
			if (projectedBlind) { row(out, "differentOpeningsInFixedSample", differentOpenings); }
			final String requiredNext = switch (stage)
			{
				case FIT -> "QUALIFICATION_THEN_FROZEN_POLICY_BLIND";
				case QUALIFICATION -> "FROZEN_POLICY_BLIND";
				case BLIND -> "SEPARATE_POLICY_ADMISSION";
			};
			row(out, "boundary", boundary, "requiredNext", requiredNext, "nativeCourseCredit", "NONE");
			for (var frame : frameRefusals) { row(out, (Object[]) frame); }
			row(out, "driver", "fixture", "seed", "firstPhysical", "secondPhysical", "admission", "rawNativeDelta", "projectedChoiceNativeDelta");
			for (var sample : evidence)
			{
				if (direction == -1 && !sample[7].equals("-")) { sample[7] = Double.toHexString(-Double.parseDouble(sample[7])); }
				final var pair = routedEvidence.get(sample[1] + ":" + sample[2]);
				if (chooseDirection && route.isPresent() && pair != null)
				{ sample[7] = Double.toHexString(route.orElseThrow().orient(pair)); }
				row(out, (Object[]) sample);
			}
		}
		return new PolicyProgress(new Assessment(buffer.toString(), accepted), boundary, next, margins.size(),
			Set.copyOf(pendingWitnesses), witnessPlan.withoutFixture(), consumedReservations, requiredPairs, recoveryUsed, Set.copyOf(nonRepeatable));
	}

	private static void recordFrameRefusal(Block block, boolean stock, FrameRefusal frame, String precedingNative,
		boolean screenRecovery, Set<String> nonRepeatable, List<String[]> frameRefusals, List<String[]> evidence)
	{
		final var order = block.order();
		final String driver = order.objective().id();
		final String seed = Long.toString(order.seed());
		if (screenRecovery && frame.forecast().rejectsRepeatedFrame()) { nonRepeatable.add(driver); }
		frameRefusals.add(new String[] { "modelPreflight", driver, order.fixture(), seed, stock ? "STOCK" : "ALTERNATE", frame.pin() });
		evidence.add(new String[] { driver, order.fixture(), seed, precedingNative, "-",
			"MODEL_PREFLIGHT_ABSTAINED_" + frame.forecast().status() + "_" + frame.forecast().pressure(), "-", "-" });
	}

	private static List<Double> orientedMargins(int direction, List<Double> margins)
	{
		return direction == -1 ? margins.stream().map(value -> -value).toList() : margins;
	}

	private static String stockCandidate(int direction)
	{
		return switch (direction)
		{
			case -1 -> "RETAIN_STOCK_CONTROL";
			case 0 -> "RETAIN_STOCK_EQUIVALENT";
			default -> "STOCK_ROLE_VARIANT";
		};
	}

	private static String projectedCandidate(int direction)
	{
		return direction == 0 ? stockCandidate(0) : direction == -1 ? "RETAIN_NATIVE_OPENING" : "FOLLOW_CURRENT_STOCK_PROJECTION";
	}

	static boolean policyEquivalenceReachable(List<Double> margins, boolean projectedBlind, int differentOpenings)
	{
		// Unchanged openings cannot establish equivalence between two different decisions in independent validation.
		return (!projectedBlind || differentOpenings == margins.size()) && AcademyAdaptivePlanner.preferenceReachable(0, margins);
	}

	static double projectedRetentionMargin(double delta, boolean differentOpening)
	{
		// A different reward after the same observed intervention cannot warrant retaining stock.
		return differentOpening ? delta : 0d;
	}

	private static int readFrozenPolicyDirection(ProofInput input, String fitPin, boolean stock) throws IOException
	{
		final var rows = frozenPolicyRows(input, fitPin, stock);
		final int direction = stock ? stockDirection(rows) : projectedDirection(rows);
		require(direction != 0 || input.policyEquivalence(), "only opted-in plans freeze policy equivalence");
		return direction;
	}

	private static List<String> frozenPolicyRows(ProofInput input, String fitPin, boolean stock) throws IOException
	{
		final var path = input.suppliedFit() == null ? proofPath(input, input.root().resolve("initial-policy-proofs"), Stage.FIT) : input.suppliedFit();
		final var rows = Files.readAllLines(phaseProof(input.root(), path.toString(), fitPin));
		require(!rows.isEmpty() && rows.getFirst().equals(String.join("\t", POLICY, input.plan(), input.index(), input.producer(), input.reader(),
			input.unit(), "-", "-")) && rows.stream().anyMatch(row -> row.startsWith("stage\tFIT\t")), "same frozen policy FIT");
		require(stockChallenger(rows) == (stock ? input.stockChallenger() : RolePolicy.COMBINED), "same frozen tactical intervention");
		return rows;
	}

	private static int policyDirection(List<String> proof, String prefix) throws IOException
	{
		final String field = prefix.substring(0, prefix.indexOf('\t') + 1);
		final var rows = proof.stream().filter(row -> row.startsWith(field)).toList();
		require(rows.size() == 1 && Set.of(prefix + "1", prefix + "-1", prefix + "0").contains(rows.getFirst()),
			"one frozen policy direction");
		final int sign = Integer.parseInt(rows.getFirst().substring(prefix.length()));
		require(proof.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW) == (sign == 0),
			"only measured equivalence freezes a neutral policy");
		return sign;
	}

	static int stockDirection(List<String> proof) throws IOException
	{
		require(proof.contains("policyAgenda\t" + AcademyInitialCurriculum072.POLICY_AGENDA), "frozen stock policy agenda");
		final int sign = policyDirection(proof, "stockDirection\t");
		if (sign == 0) { requireEquivalentPolicy(proof, false); }
		require(proof.stream().anyMatch(row -> row.startsWith("referenceArmPreference\t") && row.endsWith("\tcandidate\t" + stockCandidate(sign))),
			"stock policy disposition agrees with the frozen direction");
		return sign;
	}

	private static String fixedPolicyPhase(List<String> proof) throws IOException
	{
		final var phases = proof.stream().filter(row -> row.startsWith("stage\t")).toList();
		require(phases.size() == 1 && phases.getFirst().endsWith("\tnativePairs\t" + POLICY_BLOCKS + "\tcompleteProjectedPairs\t" + POLICY_BLOCKS),
			"full fixed sample for the policy disposition");
		return phases.getFirst();
	}

	static int projectedDirection(List<String> proof) throws IOException
	{
		final int sign = policyDirection(proof, "projectedPolicyDirection\t" + AcademyInitialCurriculum072.PROJECTED_POLICY_DIRECTION + "\t");
		final boolean blind = fixedPolicyPhase(proof).startsWith("stage\tBLIND\t");
		require(proof.stream().anyMatch(row -> row.startsWith("referenceArmPreference\t") && row.endsWith("\tcandidate\t" + projectedCandidate(sign))),
			"projected policy disposition agrees with the frozen direction");
		require(sign != -1 || !blind
			|| proof.contains("projectedBlindRetentionGate\tNATIVE_STOCK_SUPERIORITY_WITH_CHANGED_OPENINGS"),
			"native retention requires an independent superiority gate");
		if (sign == 0) { requireEquivalentPolicy(proof, blind); }
		return sign;
	}

	private static void requireEquivalentPolicy(List<String> proof, boolean changedOpenings) throws IOException
	{
		fixedPolicyPhase(proof);
		require(proof.stream().anyMatch(row -> row.startsWith("referenceArmPreference\t0.0\t")
			&& row.endsWith("\t0.0\tcandidate\t" + stockCandidate(0))), "both full panels agree within the existing equivalence margin");
		require(!changedOpenings || proof.contains("differentOpeningsInFixedSample\t" + POLICY_BLOCKS),
			"native equivalence requires distinct observed actions in every BLIND pair");
	}

	private record WitnessPlan(Set<String> fixtures, Set<String> strata, int withoutFixture) { }

	private static WitnessPlan witnesses(Path table, String unit, Stage stage) throws IOException
	{
		final var fixtures = new java.util.HashSet<String>();
		final var strata = new HashSet<String>();
		int absent = 0;
		try (var in = reader(table))
		{
			header(in, "unit", "stage", "stratum", "witness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "planned policy strata");
				if (!f[0].equals(unit) || !f[1].equals(stage.name())) { continue; }
				strata.add(f[2]);
				if (f[3].equals("-")) { absent++; }
				else { fixtures.add(f[3]); }
			}
		}
		return new WitnessPlan(fixtures, strata, absent);
	}

	private static String armRefusal(Block block, boolean baseline, Observation sample)
	{
		final var result = sample.result();
		if (block.order().execution() != Execution.POLICY_EPISODE)
		{
			final var objective = block.order().objective();
			if (block.order().stage() != Stage.BLIND) { return AcademyAdaptivePlanner.firstArmRefusal(objective, baseline, result); }
			if (!sample.forecast().admitsDirection() || result.opening() == null) { return "UNSETTLED_PROJECTED_OPENING"; }
			final boolean enacted = result.metrics().getOrDefault(AcademyNativeEpisode.PROJECTED_OPENING_ENACTED, 0d) == 1d;
			if (enacted == baseline) { return "FROZEN_PROJECTED_OPENING_UNUSED"; }
			final int preferred = Double.parseDouble(sample.forecast().delta()) > 0 ? objective.second() : objective.first();
			final int expected = baseline ? result.opening().skillId() : preferred;
			return projectedBlindArmRefusal(objective, baseline, expected, result);
		}
		return stockArmRefusal(baseline, result, sample.policyInitial());
	}

	static String stockArmRefusal(boolean baseline, Result result, String initial)
	{
		if (!AcademyAdaptivePlanner.eligibleOutcome(result.outcome()) || initial.isEmpty()
			|| result.metrics().getOrDefault("leftDispatches", 0d) <= 0) { return "UNSETTLED_POLICY_EPISODE"; }
		final boolean variantIssued = result.metrics().getOrDefault("initialPolicyCandidateDispatches", 0d) > 0;
		return variantIssued == baseline ? "WRONG_STOCK_POLICY_VARIANT" : "";
	}

	static String projectedBlindArmRefusal(Objective objective, boolean baseline, int expected, Result result)
	{
		final String refusal = AcademyAdaptivePlanner.openingArmRefusal(objective.product(), expected, result.outcome(), result.opening());
		if (!refusal.isEmpty()) { return refusal; }
		return !baseline && objective.trajectory() && (result.metrics().getOrDefault("trajectoryApplied", 0d) != 1d
			|| !AcademyAdaptivePlanner.trajectory(objective, result)) ? "FROZEN_CONTINUATION_NOT_ENACTED" : "";
	}

	private static String pairGate(Block block, Observation first, Observation second)
	{
		final String other = armRefusal(block, !block.stockFirst(), second);
		if (!other.isEmpty()) { return other; }
		if (block.order().execution() == Execution.POLICY_EPISODE)
		{ return first.policyInitial().equals(second.policyInitial()) ? "" : "UNMATCHED_POLICY_STATE"; }
		if (first.forecast().admitsDirection() && !first.forecast().equals(second.forecast())) { return "UNMATCHED_PROJECTION_FRAME"; }
		return first.result().opening().initial().equals(second.result().opening().initial())
			&& first.result().opening().relation().equals(second.result().opening().relation()) ? "" : "UNMATCHED_PAIR";
	}

	private static boolean matchesPreparedState(Block block, Observation observation)
	{
		return block.preparedInitial().isEmpty() || block.preparedInitial().equals(observation.result().opening().initial());
	}

	private static void preparePolicyBlocks(Path bank, Path nativeBank, Path output, String plan, String scope, String index, String trainer,
		List<Block> blocks, AcademyActors.WorldBaseline idle)
		throws Exception
	{
		try (var out = writer(output))
		{
			row(out, PREPARED, plan, trainer, "NO_COMBAT_DISPATCH");
			row(out, "original", "fixture", "candidate", "outcome", "sealedPreparation");
			for (var original : blocks)
			{
				final var staged = preparePolicyBlock(bank, nativeBank, plan, scope, index, trainer, original, idle);
				row(out, staged.original(), original.order().fixture(), staged.block() == null ? "-" : staged.block().order().objective().id(),
					staged.outcome(), staged.pin());
			}
		}
	}

	private static Prepared preparePolicyBlock(Path bank, Path nativeBank, String plan, String scope, String index, String trainer,
		Block original, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var order = original.order();
		require(order.stage() == Stage.FIT && order.execution() == Execution.PVP_COMPARISON,
			"only prospective PvP FIT frames can adapt their opening rank");
		AcademyInitialEvidence072.issue(bank.getParent(), order.fixture(), Stage.FIT, plan, scope);
		var staged = prepared(bank, scope, trainer, original);
		if (staged == null)
		{
			requireUnusedFrame(nativeBank, scope, index, original);
			final var candidate = AcademyNativeEpisode.preparePvpContrast(original.recipe(), order.objective());
			AcademyActors.requireIdle(idle);
			final var choice = candidate.contrast();
			final boolean ready = choice != null && choice.admission().status() == AcademyActions.OpeningReadiness.READY;
			final var id = ready ? candidateObjective(original, choice.skillId(), choice.rank()).id() : "-";
			final var proof = String.join("\t", PREPARED, scope, trainer, order.objective().id(), order.fixture(),
				candidate.initial(), id, candidate.refusal()) + "\n";
			AcademyCourseStorage.seal(preparationFile(bank, scope, original), CombatTrainingCourseLedger.seal(proof), 4096);
			staged = prepared(bank, scope, trainer, original);
		}
		require(staged != null, "prepared frame remains durable");
		return staged;
	}

	private static void requireUnusedFrame(Path bank, String plan, String index, Block original) throws IOException
	{
		final var order = original.order();
		for (int replicate = 0; replicate < AcademyAdaptivePlanner.discoveryAttemptLimit(); replicate++)
		{
			final long seed = AcademyInitialCurriculum072.orderSeed(index, order.stage(), order.execution(), order.fixture(), order.objective().id(), replicate);
			final var attempt = new Block(new Order(order.stage(), order.execution(), order.objective(), order.fixture(), replicate, seed,
				order.seconds(), order.units()), original.recipe(), "");
			for (boolean first : new boolean[] { true, false })
			{
				final String key = observationKey(plan, attempt, attempt.job(first));
				require(Files.notExists(bank.resolve(key + ".claim"), NOFOLLOW_LINKS) && Files.notExists(bank.resolve(key + ".tsv"), NOFOLLOW_LINKS)
					&& Files.notExists(bank.resolve(key + ".preflight"), NOFOLLOW_LINKS),
					"an issued native frame keeps its original intervention");
			}
		}
	}

	private static Path preparationFile(Path bank, String plan, Block original)
	{
		final var order = original.order();
		final String key = PhantomCombatScenarioGenerator.digest(String.join("\n", plan, order.stage().name(), order.objective().id(), order.fixture()));
		return bank.resolve(key + ".tsv");
	}

	private static Prepared prepared(Path bank, String plan, String trainer, Block original) throws IOException
	{
		if (original.order().execution() != Execution.PVP_COMPARISON) { return null; }
		final var file = preparationFile(bank, plan, original);
		if (Files.notExists(file, NOFOLLOW_LINKS)) { return null; }
		final var safe = AcademyCampaign.plain(file);
		require(Files.size(safe) <= 4096, "bounded PvP preparation");
		final var f = CombatTrainingCourseLedger.checked(Files.readString(safe)).stripTrailing().split("\t", -1);
		final var order = original.order();
		require(f.length == 8 && f[0].equals(PREPARED) && f[1].equals(plan) && f[2].matches("[a-f0-9]{64}")
			&& (trainer == null || f[2].equals(trainer)) && f[3].equals(order.objective().id()) && f[4].equals(order.fixture()),
			"exact prospective frame, plan and deterministic preparation");
		if (f[6].equals("-"))
		{
			require(!f[7].equals("READY"), "refused preparation has no alternative");
			return new Prepared(f[3], null, f[7], digest(safe));
		}
		final var selected = AcademyObjectivePlan.decode(f[6]);
		require(f[7].equals("READY") && f[5].matches("[a-f0-9]{64}") && selected.second() > 0 && selected.secondRank() > 0 && selected.id().equals(candidateObjective(original,
			selected.second(), selected.secondRank()).id()), "only the admitted stock action rank may vary");
		final var bound = new Block(new Order(order.stage(), order.execution(), selected, order.fixture(), order.replicate(), order.seed(),
			order.seconds(), order.units()), original.recipe(), f[5]);
		return new Prepared(f[3], bound, f[7], digest(safe));
	}

	private static Objective candidateObjective(Block block, int id, int rank)
	{
		final var base = block.order().objective();
		final var recipe = block.recipe();
		final String productCode = base.product() == AcademyKnowledge.Product.GROUP ? "gb" : "cb";
		return AcademyObjectivePlan.decode(AcademyObjectivePlan.id(productCode, recipe.leftClasses()[0], base.level(), base.lastLevel(),
			0, 0, id, rank, base.distance(), base.weaponFamily()) + "@p" + base.leftSize() + base.rightSize() + "^" + block.order().fixture());
	}

	private static double pairDelta(Block block, Observation first, Observation second)
	{
		final double laterMinusEarlier = utility(block, second.result()) - utility(block, first.result());
		return block.stockFirst() ? laterMinusEarlier : -laterMinusEarlier;
	}

	private static double utility(Block block, Result result)
	{
		return block.order().execution() == Execution.POLICY_EPISODE
			? AcademyAdaptivePlanner.trajectoryUtility(result.outcome(), result.leftSurvivors(), block.order().objective().leftSize(), result.metrics())
			: AcademyAdaptivePlanner.utility(block.order().objective(), result);
	}

	private static Set<Long> dispatchSeeds(Path table, Stage stage, String unit) throws IOException
	{
		final var selected = new HashSet<Long>();
		try (var in = reader(table))
		{
			header(in, AcademyInitialCurriculum072.DISPATCH_ORDER_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.DISPATCH_ORDER_COLUMNS.length && f[2].matches("[a-f0-9]{64}"),
					"sealed dispatch work columns");
				final var reservedStage = Stage.valueOf(f[0]);
				require(reservedStage != Stage.FIT, "dispatch evidence reused only for independent work");
				if (reservedStage == stage && f[2].equals(unit))
				{ require(selected.add(Long.parseLong(f[1])), "unique dispatch-bound reservation"); }
			}
		}
		return selected;
	}

	private static List<Order> orders(Path table, String index, Stage stage, String unit, int offset, int limit, Set<Long> dispatchSeeds) throws IOException
	{
		final boolean entireAgenda = unit.equals("ALL");
		final var selected = new ArrayList<Order>();
		try (var in = reader(table))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "initial curriculum work columns");
			for (String line; (line = in.readLine()) != null && selected.size() < limit;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "initial curriculum order");
				final var sourceStage = Stage.valueOf(f[0]);
				if (sourceStage.ordinal() > stage.ordinal()) { break; }
				if (sourceStage != stage) { continue; }
				final long seed = Long.parseLong(f[5]);
				final boolean reserved = dispatchSeeds == null ? entireAgenda || List.of(f[8].split(",")).contains(unit) : dispatchSeeds.contains(seed);
				if (!reserved) { continue; }
				if (offset > 0) { offset--; continue; }
				final var order = decodeOrder(f, index, stage, seed);
				require(dispatchSeeds == null || order.execution() == Execution.PRIMITIVE, "dispatch uses the sealed primitive");
				selected.add(order);
			}
		}
		require(!selected.isEmpty(), "reservation for this phase and proof unit");
		return List.copyOf(selected);
	}

	private static Map<String, Map<Stage, List<Order>>> batchOrders(Path table, String index, Set<String> units) throws IOException
	{
		final var result = new HashMap<String, Map<Stage, List<Order>>>();
		for (String unit : units) { result.put(unit, new EnumMap<>(Stage.class)); }
		if (result.isEmpty()) { return Map.of(); }
		try (var in = reader(table))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "initial curriculum work columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "initial curriculum order");
				Order order = null;
				for (String unit : f[8].split(",", -1))
				{
					final var phaseOrders = result.get(unit);
					if (phaseOrders == null) { continue; }
					if (order == null) { order = decodeOrder(f, index, Stage.valueOf(f[0]), Long.parseLong(f[5])); }
					phaseOrders.computeIfAbsent(order.stage(), unused -> new ArrayList<>()).add(order);
				}
			}
		}
		return Map.copyOf(result);
	}

	private static Order decodeOrder(String[] f, String index, Stage stage, long seed) throws IOException
	{
		final var execution = Execution.valueOf(f[1]);
		final var objective = AcademyObjectivePlan.decode(f[2]);
		final int replicate = Integer.parseInt(f[4]);
		require(objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[3])
			&& Integer.parseInt(f[6]) == execution.arms() && replicate >= 0
			&& seed == AcademyInitialCurriculum072.orderSeed(index, stage, execution, f[3], f[2], replicate),
			"phase-local reservation with original holdouts sealed");
		return new Order(stage, execution, objective, f[3], replicate, seed, Integer.parseInt(f[7]), f[8]);
	}

	private static PolicyRecovery recoveryOrders(Path table, Path retries, String index, String unit, Stage stage, List<Order> primary,
		Set<String> witnesses, boolean projectedRecovery) throws IOException
	{
		final var candidates = new ArrayList<Order>();
		final var alternatives = new HashMap<String, Set<String>>();
		final var seeds = new HashSet<Long>();
		final var primaryFixtures = new HashSet<String>();
		final var routes = EnumSet.noneOf(Execution.class);
		for (var order : primary)
		{
			seeds.add(order.seed());
			routes.add(order.execution());
			primaryFixtures.add(order.fixture());
		}
		try (var in = reader(table))
		{
			header(in, AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS.length, "declared policy recovery reservation");
				if (!f[0].equals(unit) || !f[1].equals(stage.name())) { continue; }
				final var order = policyReserveOrder(index, unit, stage, f, routes, seeds);
				if (!f[8].isEmpty())
				{
					final var replaced = Set.of(f[8].split(",", -1));
					require(witnesses.containsAll(replaced) && !primaryFixtures.contains(f[4]), "a fresh recovery fixture covers only declared primary witnesses");
					final var previous = alternatives.putIfAbsent(f[4], replaced);
					require(previous == null || previous.equals(replaced), "each recovery fixture has one witness contract");
				}
				candidates.add(order);
			}
		}
		require(candidates.size() <= AcademyAdaptivePlanner.discoveryAttemptLimit() - POLICY_BLOCKS, "bounded policy recovery work");
		final var witnessRetries = new HashMap<String, Order>();
		if (retries != null && (projectedRecovery || routes.equals(EnumSet.of(Execution.POLICY_EPISODE))) && !candidates.isEmpty())
		{
			final var alternateFixtures = new HashSet<>(alternatives.keySet());
			candidates.forEach(order -> alternateFixtures.add(order.fixture()));
			try (var in = reader(retries))
			{
				header(in, AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS);
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", -1);
					require(f.length == AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS.length, "declared witness retry reservation");
					if (!f[0].equals(unit) || !f[1].equals(stage.name())) { continue; }
					final var order = policyReserveOrder(index, unit, stage, f, routes, seeds);
					final String witness = f[8];
					final boolean same = witness.equals(order.fixture());
					require(witnesses.contains(witness) && primary.stream().anyMatch(anchor -> anchor.fixture().equals(witness)
						&& anchor.execution() == order.execution()
						&& (!same || anchor.objective().equals(order.objective()) && anchor.seconds() == order.seconds())),
						"witness recovery retains the independently reserved intervention route");
					require((same || projectedRecovery && order.execution() != Execution.POLICY_EPISODE && !primaryFixtures.contains(order.fixture())
						&& alternateFixtures.add(order.fixture())) && witnessRetries.putIfAbsent(witness, order) == null,
						"one optional recovery per witness, with a fresh seed and a distinct alternative when declared");
				}
			}
			require(witnessRetries.keySet().equals(witnesses), "every mandatory witness of this recovery contract can draw from recovery");
		}
		return new PolicyRecovery(List.copyOf(candidates), Map.copyOf(alternatives), Map.copyOf(witnessRetries));
	}

	private static Order policyReserveOrder(String index, String unit, Stage stage, String[] row, Set<Execution> routes, Set<Long> seeds)
		throws IOException
	{
		final var execution = Execution.valueOf(row[2]);
		final var objective = AcademyObjectivePlan.decode(row[3]);
		final int replicate = Integer.parseInt(row[5]), seconds = Integer.parseInt(row[7]);
		final long seed = Long.parseLong(row[6]);
		require(execution.arms() == 2 && routes.contains(execution) && objective.blindFixturePin().isEmpty()
			&& objective.fixturePin().equals(row[4]) && replicate >= 0 && replicate < AcademyAdaptivePlanner.discoveryAttemptLimit()
			&& seconds > 0 && seconds <= 600 && seeds.add(seed)
			&& seed == AcademyInitialCurriculum072.orderSeed(index, stage, execution, row[4], row[3], replicate), "phase-local independent policy recovery");
		return new Order(stage, execution, objective, row[4], replicate, seed, seconds, unit);
	}

	static Map<String, AcademyNativeWorkWave072.RankOrder> readPreparedRanks(Path path) throws IOException
	{
		final var ranks = new HashMap<String, AcademyNativeWorkWave072.RankOrder>();
		try (var in = reader(path))
		{
			header(in, AcademyInitialCurriculum072.PREPARED_RANK_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == AcademyInitialCurriculum072.PREPARED_RANK_COLUMNS.length, "exact prepared ranks schema");
				final var objective = AcademyObjectivePlan.decode(fields[0]);
				final var laws = List.of(fields[3].split(",", -1));
				final double upper = Double.parseDouble(fields[4]);
				require(objective.component() && objective.selector().isEmpty() && objective.blindFixturePin().isEmpty()
					&& !objective.transfersMp() && objective.fixturePin().equals(fields[1]) && !fields[2].isEmpty()
					&& laws.stream().allMatch(law -> law.matches("[a-f0-9]{64}")) && upper > 0 && upper <= 1
					&& ranks.putIfAbsent(fields[0], new AcademyNativeWorkWave072.RankOrder(fields[1], fields[2], laws, upper)) == null,
					"exact prepared combat ranks without course credit");
			}
		}
		return Map.copyOf(ranks);
	}

	record RecipeEntry(Stage stage, Set<Execution> executions, String encoded)
	{
		Recipe originalRecipe() throws IOException
		{
			// Some private recipe constructors consult stock handlers when decoded.
			final var job = Job.decode(encoded);
			require(job.phase() == null && !job.baseline() && job.index() == 0 && job.round() == 0 && job.stratum() == 0
				&& job.objectiveId().isEmpty() && !job.recipe().holdout(), "sealed original input without a phase receipt");
			return job.recipe();
		}
	}

	static void sealRecipes(Path program, String index, Path plan, List<Order> reservations) throws IOException
	{
		final var selected = new TreeMap<String, Order>();
		final var modes = new HashMap<String, EnumSet<Execution>>();
		for (var order : reservations)
		{
			final var earlier = selected.putIfAbsent(order.objective().id(), order);
			require(earlier == null || earlier.stage() == order.stage()
				&& (earlier.execution() == Execution.PVP_COMPARISON) == (order.execution() == Execution.PVP_COMPARISON)
				&& earlier.fixture().equals(order.fixture()) && earlier.seconds() == order.seconds(),
				"one phase and recipe for every reserved source");
			modes.computeIfAbsent(order.objective().id(), unused -> EnumSet.noneOf(Execution.class)).add(order.execution());
		}
		final var blocks = boundBlocks(program, index, List.copyOf(selected.values()), plan.resolve("pvp-frames.tsv"), Map.of(),
			plan.resolve(AcademyInitialRepresentative072.FILE), plan.resolve(AcademyInitialPolicyFixtures072.FILE));
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(plan.resolve(RECIPES),
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, (Object[]) RECIPE_COLUMNS);
			for (var block : blocks)
			{
				final var order = block.order();
				final var executions = modes.get(order.objective().id()).stream().map(Enum::name).toList();
				row(out, order.objective().id(), order.stage(), String.join(",", executions), new Job(0, 0, 0, false, block.recipe()).encode());
			}
		}
	}

	static Map<String, RecipeEntry> readRecipeBook(Path path) throws IOException
	{
		final var recipes = new HashMap<String, RecipeEntry>();
		try (var in = reader(path))
		{
			header(in, RECIPE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", 4);
				require(fields.length == RECIPE_COLUMNS.length, "sealed native recipe columns");
				final var modes = EnumSet.noneOf(Execution.class);
				for (String mode : fields[2].split(",", -1)) { require(modes.add(Execution.valueOf(mode)), "unique sealed execution"); }
				require(recipes.putIfAbsent(fields[0], new RecipeEntry(Stage.valueOf(fields[1]), Set.copyOf(modes), fields[3])) == null,
					"unique sealed original input");
			}
		}
		require(!recipes.isEmpty(), "sealed recipe book must cover the reserved agenda");
		return Map.copyOf(recipes);
	}

	private static List<Block> boundBlocks(Path program, String index, List<Order> orders, Path pvpFrames,
		Map<String, AcademyNativeWorkWave072.RankOrder> preparedRanks, Path representatives, Path policyRepresentatives) throws IOException
	{
		final var selected = new HashMap<String, Order>();
		final var recipes = new HashMap<String, Recipe>();
		for (var order : orders)
		{
			final var prior = selected.putIfAbsent(order.objective().id(), order);
			require(prior == null || prior.fixture().equals(order.fixture())
				&& (prior.execution() == Execution.PVP_COMPARISON) == (order.execution() == Execution.PVP_COMPARISON),
				"one recipe source for the exact fixture");
		}
		final var derived = representativeSources(representatives, selected);
		final var policySources = policyRepresentativeSources(policyRepresentatives, selected);
		final var stock = policySources.isEmpty() ? null : new AcademyInitialPolicyFixtures072();
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		final var baseline = AcademyProgram070.visitDriverRecipes(program, objective ->
			derived.containsKey(objective.id()) || policySources.containsKey(objective.id()) || selected.containsKey(objective.id())
				&& selected.get(objective.id()).execution() != Execution.PVP_COMPARISON,
			(objective, recipe) ->
			{
				if (recipe == null) { return; }
				require(!observed.contains(objective.id()) || !selected.containsKey(objective.id()),
					"accepted legacy visits are retained and cannot be executed as original fixtures");
				if (selected.containsKey(objective.id())) { recipes.put(objective.id(), recipe); }
				for (var input : policySources.getOrDefault(objective.id(), List.of()))
				{
					final var variant = stock.substitute(objective, recipe, input.choice(), input.stage());
					require(variant != null && input.driver().equals(AcademyInitialRepresentative072.driver(objective, variant))
						&& recipes.putIfAbsent(input.driver(), variant) == null, "exact independent stock opponent recipe");
				}
				final var variants = derived.get(objective.id());
				if (variants == null) { return; }
				require(AcademyInitialRepresentative072.supportsAdmission(objective, recipe), "exact stock representative source");
				for (var variant : variants)
				{
					final var derivedRecipe = AcademyInitialRepresentative072.recipe(objective, recipe, variant.hp());
					require(derivedRecipe != null && (!observed.contains(objective.id()) || !Job.fixturePin(recipe).equals(Job.fixturePin(derivedRecipe)))
						&& variant.driver().equals(AcademyInitialRepresentative072.driver(objective, derivedRecipe))
						&& recipes.putIfAbsent(variant.driver(), derivedRecipe) == null, "exact independent representative recipe");
				}
			});
		require(baseline.index().equals(index), "accepted boundary while assembling requests");
		if (orders.stream().anyMatch(order -> order.execution() == Execution.PVP_COMPARISON))
		{
			try (var in = reader(pvpFrames))
			{
				header(in, "driver", "fixture", "stage", "actorSource", "opponentSource", "opponentComposition", "fixtureJob");
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", 7);
					require(f.length == 7, "PvP frame columns");
					if (!selected.containsKey(f[0]) || !f[2].equals(selected.get(f[0]).stage().name())) { continue; }
					require(selected.get(f[0]).execution() == Execution.PVP_COMPARISON
						&& recipes.putIfAbsent(f[0], Job.decode(f[6]).recipe()) == null, "sealed FIT PvP frame");
				}
			}
		}
		final var result = new ArrayList<Block>();
		for (var order : orders)
		{
			result.add(block(order, recipes.get(order.objective().id()), preparedRanks));
		}
		return List.copyOf(result);
	}

	private static Block block(Order order, Recipe recipe, Map<String, AcademyNativeWorkWave072.RankOrder> preparedRanks) throws IOException
	{
		require(recipe != null && !recipe.holdout() && Job.fixturePin(recipe).equals(order.fixture())
			&& recipe.durationSeconds() == order.seconds(), "exact native recipe with the reserved duration");
		final var ranks = order.execution() == Execution.PRIMITIVE ? preparedRanks.get(order.objective().id()) : null;
		require(ranks == null || ranks.fixture().equals(order.fixture()), "prepared ranks bind the exact scheduled primitive");
		return new Block(order, recipe, "", ranks);
	}

	private static Map<String, List<AcademyInitialRepresentative072.Input>> representativeSources(Path table, Map<String, Order> selected)
		throws IOException
	{
		final var sources = new HashMap<String, List<AcademyInitialRepresentative072.Input>>();
		if (table == null) { return sources; }
		final var unique = new HashSet<String>();
		try (var in = reader(table))
		{
			header(in, AcademyInitialRepresentative072.COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4 && unique.add(f[0]) && !f[0].equals(f[1]), "unique prospective representative");
				final var order = selected.get(f[0]);
				if (order == null) { continue; }
				final var stage = Stage.valueOf(f[2]);
				final int hp = Integer.parseInt(f[3]);
				require(order.stage() == stage && order.execution() == Execution.PRIMITIVE
					&& AcademyInitialRepresentative072.hitPools(stage).contains(hp), "immutable representative phase and combat input");
				sources.computeIfAbsent(f[1], unused -> new ArrayList<>())
					.add(new AcademyInitialRepresentative072.Input(f[0], f[1], stage, hp));
			}
		}
		return sources;
	}

	private static Map<String, List<AcademyInitialPolicyFixtures072.Input>> policyRepresentativeSources(Path table, Map<String, Order> selected)
		throws IOException
	{
		final var sources = new HashMap<String, List<AcademyInitialPolicyFixtures072.Input>>();
		if (table == null) { return sources; }
		final var unique = new HashSet<String>();
		try (var in = reader(table))
		{
			final String columns = in.readLine();
			final boolean legacy = String.join("\t", AcademyInitialPolicyFixtures072.LEGACY_COLUMNS).equals(columns);
			require(legacy || String.join("\t", AcademyInitialPolicyFixtures072.COLUMNS).equals(columns), "stock representative columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (legacy ? 5 : 6) && unique.add(f[0]) && !f[0].equals(f[1]), "unique prospective stock representative");
				final var order = selected.get(f[0]);
				if (order == null) { continue; }
				final var stage = Stage.valueOf(f[2]);
				final var choice = legacy ? new AcademyInitialPolicyFixtures072.Choice(Integer.parseInt(f[3]), Integer.parseInt(f[4]))
					: new AcademyInitialPolicyFixtures072.Choice(AcademyInitialPolicyFixtures072.Variation.valueOf(f[3]),
						Integer.parseInt(f[4]), Integer.parseInt(f[5]));
				final boolean startingHealth = choice.variation().variesStartingHealth();
				require(order.stage() == stage && (startingHealth ? order.execution() == Execution.PRIMITIVE && order.objective().component()
					: order.execution() == Execution.COMPARISON || order.execution() == Execution.POLICY_EPISODE
						|| order.execution() == Execution.PRIMITIVE && AcademyInitialComposition072.ordinarySource(order.objective())),
					"immutable representative phase and native intervention");
				sources.computeIfAbsent(f[1], unused -> new ArrayList<>())
					.add(new AcademyInitialPolicyFixtures072.Input(f[0], f[1], stage, choice));
			}
		}
		return sources;
	}

	private record Forecast(String status, String delta, String pressure)
	{
		Forecast
		{
			if (status.equals("PROJECTED"))
			{
				if (!Double.isFinite(Double.parseDouble(delta))) { throw new IllegalArgumentException("ACADEMY_INITIAL_NONFINITE_PROJECTION"); }
				AcademyTacticalProjection.PressureStatus.valueOf(pressure);
			}
		}

		static Forecast of(Objective objective, AcademyTacticalProjection.Input input)
		{
			return of(AcademyTacticalProjection.evaluate(objective, input));
		}

		static Forecast of(AcademyTacticalProjection.Comparison projected)
		{
			if (projected == null) { return new Forecast("UNAVAILABLE_FRAME", "-", "-"); }
			return new Forecast(projected.status().name(), projected.status() == AcademyTacticalProjection.Status.PROJECTED
				? Double.toHexString(projected.difference()) : "-",
				projected.pressure() == null ? "-" : projected.pressure().status().name());
		}

		String encode(String policyInitial) { return String.join("\t", "projection", status, delta, pressure, policyInitial) + "\n"; }

		boolean admitsDirection()
		{
			return status.equals("PROJECTED") && AcademyTacticalProjection.admitsDirection(Double.parseDouble(delta),
				AcademyTacticalProjection.PressureStatus.valueOf(pressure));
		}

		boolean rejectsRepeatedFrame()
		{
			return switch (status)
			{
				case "NATIVE_ONLY", "TRUNCATED_THREAT", "INCOMPLETE_SEARCH" -> true;
				case "PROJECTED" -> !admitsDirection();
				default -> false;
			};
		}
	}

	private record Observation(String pin, Result result, Forecast forecast, String policyInitial) { }
	private record FrameRefusal(String pin, Forecast forecast) { }

	private static Observation observe(Path bank, String plan, Block block, boolean first, AcademyActors.WorldBaseline idle) throws Exception
	{
		return observe(bank, plan, block, first, idle, false);
	}

	private static Observation observe(Path bank, String plan, Block block, boolean first, AcademyActors.WorldBaseline idle, boolean screen)
		throws Exception
	{
		final var job = block.job(first);
		final String stem = observationKey(plan, block, job);
		final var recorded = bank.resolve(stem + ".tsv");
		if (screen && readFrameRefusal(bank, plan, block, first) != null) { return null; }
		if (Files.notExists(recorded, NOFOLLOW_LINKS))
		{
			final var claim = bank.resolve(stem + ".claim");
			require(Files.notExists(claim, NOFOLLOW_LINKS), "prior native claim requires recovery");
			final boolean remote = pool != null && block.order().execution() == Execution.PRIMITIVE && pool.enabled;
			if (!remote) { Files.createFile(claim); }
			final var recipe = job.recipe();
			final var objective = block.order().objective();
			final Result result;
			final Forecast forecast;
			String policyInitial = "";
			if (block.order().execution() == Execution.PRIMITIVE)
			{
				if (remote)
				{
					result = pool.observe(plan, job, block.preparedRank(), claim);
					forecast = new Forecast(block.preparedRank() == null ? "-" : PREPARED_RANK, "-", "-");
				}
				else if (block.preparedRank() == null)
				{
					result = AcademyScenario066.observeInitialPrimitive(recipe, objective);
					forecast = new Forecast("-", "-", "-");
				}
				else
				{
					final var prepared = AcademyScenario066.observeInitialPreparedPrimitive(job, objective, block.preparedRank());
					result = prepared.nativeResult();
					require(!result.outcome().equals("MEASURED") || prepared.initializedRanks() == block.preparedRank().laws().size(),
						"measured opening requires its sealed prepared ranks");
					forecast = new Forecast(PREPARED_RANK, "-", "-");
				}
			}
			else if (block.order().execution() == Execution.POLICY_EPISODE)
			{
				final var episode = AcademyNativeEpisode.runStockPolicyEpisode(recipe, objective, job.baseline(), block.stockChallenger());
				result = episode.result();
				policyInitial = episode.initial();
				forecast = new Forecast("STOCK_POLICY", "-", block.stockChallengerSchema());
			}
			else if (block.order().execution() == Execution.EFFECT_OBSERVATION && AcademyInitialEffectOutcome072.supports(objective, recipe))
			{
				result = AcademyInitialEffectOutcome072.observe(recipe, objective);
				forecast = new Forecast("STOCK_EFFECT_OUTCOME", "-", "-");
			}
			else if (screen)
			{
				final var episode = AcademyNativeEpisode.runScreenedPolicy(recipe, objective, job.baseline(), block.order().stage() == Stage.BLIND);
				result = episode.nativeResult();
				forecast = Forecast.of(episode.comparison());
			}
			else if (block.order().stage() != Stage.FIT)
			{
				final var episode = AcademyNativeEpisode.runIndependentProjection(recipe, objective, job.baseline(), block.order().stage() == Stage.BLIND);
				result = episode.result();
				forecast = Forecast.of(objective, episode.input());
			}
			else
			{
				final var episode = AcademyTacticalModelChecks.arm(objective, recipe, job.baseline());
				result = episode.nativeResult();
				forecast = Forecast.of(objective, episode.input());
			}
			if (!remote) { AcademyActors.requireIdle(idle); }
			StockCombatTrainingCapture.requireDatabaseFree();
			if (result == null)
			{
				require(screen && !forecast.admitsDirection(), "pre-dispatch abstention without native result");
				final String body = String.join("\t", AcademyInitialCurriculum072.POLICY_FRAME_SCREEN, plan, stem,
					forecast.status(), forecast.delta(), forecast.pressure(), "NO_NATIVE_CREDIT") + "\n";
				AcademyCourseStorage.seal(bank.resolve(stem + ".preflight"), CombatTrainingCourseLedger.seal(body), 4096);
				return null;
			}
			final String body = AcademyCampaignWorker.encode(plan, job, result);
			AcademyCampaignWorker.decode(body, plan, job);
			AcademyCourseStorage.seal(recorded, CombatTrainingCourseLedger.seal(forecast.encode(policyInitial) + body), AcademyCampaign.RESULT_LIMIT + 256);
			if (remote) { pool.published(result); }
		}
		final var observed = readObservation(bank, plan, block, first);
		require(observed != null, "sealed native observation still present");
		return observed;
	}

	private static FrameRefusal readFrameRefusal(Path bank, String plan, Block block, boolean first) throws IOException
	{
		final String stem = observationKey(plan, block, block.job(first));
		final var path = bank.resolve(stem + ".preflight");
		if (Files.notExists(path, NOFOLLOW_LINKS)) { return null; }
		final var sealed = AcademyCampaign.plain(path);
		require(Files.size(sealed) <= 4096 && Files.notExists(bank.resolve(stem + ".tsv"), NOFOLLOW_LINKS)
			&& Files.isRegularFile(bank.resolve(stem + ".claim"), NOFOLLOW_LINKS), "exclusive bounded frame assessment");
		final String body = CombatTrainingCourseLedger.checked(Files.readString(sealed));
		final var f = body.split("\t", -1);
		require(f.length == 7 && f[0].equals(AcademyInitialCurriculum072.POLICY_FRAME_SCREEN)
			&& f[1].equals(plan) && f[2].equals(stem) && f[6].equals("NO_NATIVE_CREDIT\n"), "exact projected frame assessment");
		final var status = AcademyTacticalProjection.Status.valueOf(f[3]);
		require(status == AcademyTacticalProjection.Status.PROJECTED || f[4].equals("-"), "abstention carries no projected difference");
		final var forecast = new Forecast(f[3], f[4], f[5]);
		require(!forecast.admitsDirection(), "frame abstention cannot replace a projected opening");
		return new FrameRefusal(digest(sealed), forecast);
	}

	private static String observationKey(String plan, Block block, Job job)
	{
		final String key = plan + "\n" + block.order().execution() + "\n" + job.encode();
		return PhantomCombatScenarioGenerator.digest(block.order().execution() == Execution.POLICY_EPISODE && block.stockChallenger() != RolePolicy.COMBINED
			? key + "\n" + block.stockChallengerSchema() : key);
	}

	private static Observation readObservation(Path bank, String plan, Block block, boolean first) throws IOException
	{
		final var job = block.job(first);
		final String stem = observationKey(plan, block, job);
		final var recorded = bank.resolve(stem + ".tsv");
		if (Files.notExists(recorded, NOFOLLOW_LINKS)) { return null; }
		require(Files.notExists(bank.resolve(stem + ".preflight"), NOFOLLOW_LINKS), "native result has no model-only assessment");
		final var sealed = AcademyCampaign.plain(recorded);
		require(Files.size(sealed) <= AcademyCampaign.RESULT_LIMIT + 256, "bounded FIT observation");
		final String raw = CombatTrainingCourseLedger.checked(Files.readString(sealed));
		final int newline = raw.indexOf('\n');
		require(newline > 0, "separate projection and native result");
		final var prediction = raw.substring(0, newline).split("\t", -1);
		require((prediction.length == 4 || prediction.length == 5) && prediction[0].equals("projection"), "sealed projection columns");
		final String policyInitial = prediction.length == 5 ? prediction[4] : "";
		require(policyInitial.isEmpty() || prediction[1].equals("STOCK_POLICY") && policyInitial.matches("[a-f0-9]{64}"), "native policy initial frame");
		require(block.order().execution() != Execution.POLICY_EPISODE
			|| prediction[1].equals("STOCK_POLICY") && prediction[3].equals(block.stockChallengerSchema()), "exact observed stock role challenger");
		require(prediction[1].equals(PREPARED_RANK) == (block.preparedRank() != null), "exact native preparation route");
		final var result = AcademyCampaignWorker.decode(raw.substring(newline + 1), plan, job);
		return new Observation(digest(sealed), result, new Forecast(prediction[1], prediction[2], prediction[3]), policyInitial);
	}

	AcademyFamilyScheduler072() { }
}
