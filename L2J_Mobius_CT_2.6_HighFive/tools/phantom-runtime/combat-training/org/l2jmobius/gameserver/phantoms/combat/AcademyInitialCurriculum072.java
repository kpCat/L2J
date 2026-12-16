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
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/**
 * A prospective initial curriculum. Native orders sample a stock operation, its composition
 * boundary, or a policy. Catalogue members remain inputs and retain their original provenance.
 */
public final class AcademyInitialCurriculum072
{
	static final String SCHEMA = "ACADEMY_INITIAL_CURRICULUM/1";
	static final String ORDERS = "stage\texecution\tdriver\tfixture\treplicate\tseed\tarms\trecipeSeconds\tunits";
	static final String[] UNIT_COLUMNS = { "unit", "work", "contract", "members", "minimumPerPhase", "arms", "stage",
		"distinctReservedFixtures", "reservedJobsPerArm", "missingMinimum", "unsampledStrata", "status", "admission" };
	static final String ADMISSION_RESERVE = "initial-admission-reserves.tsv";
	static final String[] RESERVE_COLUMNS = { "unit", "stage", "primaryFixture", "driver", "fixture", "seed", "recipeSeconds" };
	static final String DISPATCH_ORDERS = "initial-dispatch-orders.tsv";
	static final String[] DISPATCH_ORDER_COLUMNS = { "stage", "seed", "dispatchProofUnit" };
	static final String ROLL_CANDIDATES = "initial-roll-candidates.tsv";
	static final String[] ROLL_CANDIDATE_COLUMNS = { "unit", "stage", "driver", "fixture", "seed", "recipeSeconds", "strata" };
	private static final String CONSOLIDATION = "initial-shared-law-orders.tsv";
	private static final String INITIAL_PREPARATION = "ACADEMY_INITIAL_PREPARATION_CONDITIONS/1";
	static final String EFFECT_PROGRAMS = "stock-effect-programs.tsv";
	static final String LIFECYCLE_PROGRAMS = "stock-lifecycle-programs.tsv";
	static final String ATTACK_PROGRAMS = "stock-attack-source-programs.tsv";
	static final String PREPARED_RANKS = "initial-prepared-ranks.tsv";
	static final String[] PREPARED_RANK_COLUMNS = { "driver", "fixture", "acquisitionInputs", "orderedLaws", "leastRankSuccessPerOriginalStart" };
	private static final String PHASE_DEFICITS = "initial-phase-deficits.tsv";
	private static final String EXECUTOR_DEPENDENCIES = "initial-executor-dependencies.tsv";
	private static final String PVP_FIT_RESERVES = "initial-pvp-fit-reserves.tsv";
	static final String POLICY_RECOVERY = "initial-policy-recovery.tsv";
	static final String POLICY_WITNESS_RETRIES = "initial-policy-witness-retries.tsv";
	private static final String STOCK_SHARED_POLICY_RECOVERY = "ACADEMY_POLICY_RECOVERY/2";
	private static final String POLICY_SHARED_RECOVERY = "ACADEMY_POLICY_RECOVERY/3";
	static final String POLICY_FRAME_SCREEN = "ACADEMY_POLICY_FRAME_SCREEN/1";
	private static final String POLICY_FRAME_SCREEN_ROW = "policyFrameScreen\t" + POLICY_FRAME_SCREEN + "\tBEFORE_NATIVE_OPENING_NO_NATIVE_CREDIT";
	private static final String POLICY_ROSTER_STRATA = "ACADEMY_POLICY_ROSTER_STRATA/1";
	static final String PROJECTED_POLICY_DIRECTION = "ACADEMY_PROJECTED_POLICY_DIRECTION/1";
	private static final String PROJECTED_POLICY_DIRECTION_ROW = "projectedPolicyDirection\t" + PROJECTED_POLICY_DIRECTION;
	static final String POLICY_EQUIVALENCE_ROW = "nativePolicyEquivalence\tACADEMY_NATIVE_POLICY_EQUIVALENCE/1";
	static final String CONTEXTUAL_STOCK_POLICY = "ACADEMY_STOCK_ROLE_POLICY/2";
	static final String STOCK_POLICY_FIELD = "stockRoleChallenger";
	private static final String POLICY_AGENDA_FIELD = "policyAgenda";
	private static final String LEGACY_POLICY_AGENDA = "ACADEMY_POLICY_WITNESSES_FIRST/1";
	static final String PROJECTED_ABSTENTION_AGENDA = "ACADEMY_POLICY_WITNESSES_FIRST/2";
	static final String POLICY_AGENDA = "ACADEMY_POLICY_WITNESSES_FIRST/3";
	static final String[] POLICY_RECOVERY_COLUMNS = { "unit", "stage", "execution", "driver", "fixture", "replicate", "seed",
		"recipeSeconds", "witnesses" };
	private static final String[] DRIVER_COLUMNS = { "driver", "fixture", "levelMin", "levelMax", "distance", "source",
		"firstRank", "secondRank", "definitionObligation", "contextObligation", "candidateRules", "nativeObligation",
		"diagnosticFamily", "geometryWitness" };
	private static final List<String> FILES = List.of("initial-members.tsv.gz", "initial-units.tsv", "initial-orders.tsv",
		"initial-strata.tsv", "original-blind.tsv", "pvp-frames.tsv", "retained-feedback.tsv", "stock-programs.tsv",
		"phase-assignments.tsv", "retained-native-fit.tsv", "issued-fixtures.tsv", ADMISSION_RESERVE, PREPARED_RANKS, PHASE_DEFICITS,
		PVP_FIT_RESERVES, DISPATCH_ORDERS, EFFECT_PROGRAMS, LIFECYCLE_PROGRAMS, ATTACK_PROGRAMS,
		AcademyInitialRepresentative072.FILE, AcademyInitialPolicyFixtures072.FILE,
		POLICY_RECOVERY, POLICY_WITNESS_RETRIES, AcademyInitialCurriculumFit072.RECIPES, CONSOLIDATION, ROLL_CANDIDATES, EXECUTOR_DEPENDENCIES,
		AcademyInitialObservedLaw072.DOMAINS);
	private static final int JOBS_PER_HOUR = 206, UTILIZATION_PERCENT = 80;
	static final int PARITY_FIXTURES = 2;
	private static final int OPPONENT_TEMPLATE_LIMIT = 8;
	private static final int OPPONENT_FIXTURES_PER_TEMPLATE = Math.ceilDiv(AcademyInitialRoll072.PANEL, OPPONENT_TEMPLATE_LIMIT);

	enum Stage { FIT, QUALIFICATION, BLIND }
	enum Work
	{
		MECHANICAL_LAW, COMPOSITION, APPLICABILITY, POLICY, STOCK_COMPOSITION, STOCK_EFFECT_PROGRAM, STOCK_ROLL,
		PRIVATE_EXECUTOR, STOCK_GUARD, STOCK_SETUP_INPUT, STOCK_NUMERIC_STATE, UNAVAILABLE_EXECUTOR, DEFERRED_BY_EXECUTOR;

		boolean needsNativeOrders()
		{
			return switch (this)
			{
				case STOCK_COMPOSITION, STOCK_EFFECT_PROGRAM, STOCK_GUARD, STOCK_SETUP_INPUT, STOCK_NUMERIC_STATE,
					UNAVAILABLE_EXECUTOR, DEFERRED_BY_EXECUTOR -> false;
				default -> true;
			};
		}

		boolean awaitsExecutor()
		{
			return this == UNAVAILABLE_EXECUTOR || this == DEFERRED_BY_EXECUTOR;
		}
	}
	enum Execution
	{
		PRIMITIVE, EFFECT_OBSERVATION, COMPARISON, PVP_COMPARISON, POLICY_EPISODE;

		int arms() { return this == PRIMITIVE || this == EFFECT_OBSERVATION ? 1 : 2; }

		boolean hasIndependentPolicyRoute(Objective objective, Stage stage)
		{
			return this == POLICY_EPISODE || (this == COMPARISON || this == PVP_COMPARISON)
				&& AcademyNativeEpisode.independentProjectionAvailable(objective, stage == Stage.BLIND);
		}
	}

	private record Lane(String fixture, String work) { }
	private record ExecutorDependency(Probe probe, Work work, String contract, int minimum, String deferredUnit) { }
	record Probe(String id, String fixture, Stage stage, Execution execution, List<String> strata)
	{
		int arms() { return execution.arms(); }

		Probe within(List<String> features) { return new Probe(id, fixture, stage, execution, features); }
	}
	private record OrderKey(Stage stage, Execution execution, String fixture, String driver, int replicate) implements Comparable<OrderKey>
	{
		@Override
		public int compareTo(OrderKey other)
		{
			int order = stage.compareTo(other.stage);
			if (order == 0) { order = execution.compareTo(other.execution); }
			if (order == 0) { order = fixture.compareTo(other.fixture); }
			if (order == 0) { order = driver.compareTo(other.driver); }
			return order == 0 ? Integer.compare(replicate, other.replicate) : order;
		}
	}
	private record Order(Probe probe, Set<String> units) { }
	private record PanelKey(String unit, Stage stage) { }
	private record LawBatch(Stage stage, String dispatch, boolean prepared) { }

	private static final class LawPanel
	{
		final Unit unit;
		final Map<String, String> witnesses;
		final Set<OrderKey> orders = new HashSet<>();
		final Map<String, Integer> fixtures = new HashMap<>();

		LawPanel(Unit unit, Map<String, String> witnesses)
		{
			this.unit = unit;
			this.witnesses = new TreeMap<>(witnesses);
		}

		void add(OrderKey key)
		{
			orders.add(key);
			fixtures.merge(key.fixture(), 1, Integer::sum);
		}

		List<String> requiredFeatures(OrderKey key)
		{
			return fixtures.get(key.fixture()) > 1 ? List.of() : witnesses.entrySet().stream()
				.filter(entry -> entry.getValue().equals(key.fixture())).map(Map.Entry::getKey).toList();
		}

		void replace(OrderKey original, OrderKey substitute, List<String> required)
		{
			orders.remove(original);
			fixtures.computeIfPresent(original.fixture(), (fixture, count) -> count == 1 ? null : count - 1);
			add(substitute);
			for (String feature : required) { witnesses.put(feature, substitute.fixture()); }
		}
	}
	record Need(Unit unit, Stage stage, String stratum)
	{
		int required() { return stratum.isEmpty() ? unit.distinctMinimum() : 1; }

		boolean open() { return unit.count(stage, stratum) < required(); }

		boolean admits(Probe probe) { return probe != null && (stratum.isEmpty() || probe.strata().contains(stratum)); }
	}
	private record Membership(Unit unit, Probe probe) { }
	record PhaseRepair(int before, int afterSingleMoves, int exchanges, List<Need> residual) { }
	private record NativeFit(String source, String driver, String fixture, String first, String second) { }
	private record PvpPanel(int original, int retiredFit, int additionalFit, int conditionalRecovery) { }
	private record Budget(long separate, long joint, long repeats, long missing, long strata, long originalBlind, long historyReserve,
		Map<Execution, Long> scheduledByRoute, Map<Execution, Long> recipeSecondsByRoute,
		Map<Stage, Long> executablePolicy, Map<Stage, Long> openPolicy, Map<Stage, Long> executableEffect, Map<Stage, Long> policyInputDeferred,
		Map<Stage, Long> reservedPrimitive,
		Map<Stage, Long> reservedMechanicalAdmission, Map<Stage, Long> reservedComposition, Map<Stage, Long> reservedPrivateExecutor,
		Map<Stage, Long> executableMechanical, Map<Stage, Long> contingentDispatch, int mechanicalAdmissionPanels, int compositionPanels,
		int privateExecutorPanels, long additionalReserveJobs,
		long additionalReserveSeconds, long reserveLinks, long preparationExposedJobs, long statusCasts, RollBudget rollBudget,
		PolicyRecoveryBudget policyRecovery, PolicyRecoveryBudget successfulPolicySavings) { }
	private record RollBudget(int panels, int fullyReserved, int sharedOrders, int addedOrders, long missingSamples, long missingStrata) { }
	private record PolicyPanel(Unit unit, Stage stage, List<Probe> primary, List<Probe> candidates, Map<String, String> witnesses) { }
	private record PolicyOption(Probe probe, List<String> witnesses) { }
	private record PolicyRecoveryBudget(long arms, long seconds) { }

	static final class Unit
	{
		final Work work;
		final String contract;
		final String id;
		final int minimum;
		final int arms;
		final Set<String> scope = new TreeSet<>();
		final Map<String, Set<String>> statDomains = new TreeMap<>();
		final Map<String, Probe> pool = new TreeMap<>();
		int members;
		final int[] phaseInputs = new int[Stage.values().length];
		final Map<String, int[]> phaseFeatures = new HashMap<>();

		Unit(Work work, String contract, int minimum, int arms)
		{
			this.work = work;
			this.contract = contract;
			this.minimum = minimum;
			this.arms = arms;
			id = PhantomCombatScenarioGenerator.digest(work + "\n" + contract);
		}

		void include(Probe probe, boolean protectedFixture)
		{
			members++;
			scope.addAll(probe.strata());
			if (protectedFixture) { return; }
			pool.putIfAbsent(probe.fixture(), probe);
		}

		int distinctMinimum()
		{
			if (basicDistribution()) { return minimum; }
			return switch (work)
			{
				case APPLICABILITY, COMPOSITION, PRIVATE_EXECUTOR -> PARITY_FIXTURES;
				case MECHANICAL_LAW -> AcademyInitialObservedLaw072.supports(contract) ? PARITY_FIXTURES : 1;
				case STOCK_ROLL -> minimum;
				default -> 1;
			};
		}

		boolean basicDistribution() { return contract.equals(AcademyInitialEffectOutcome072.DIRECT_CONTRACT); }

		void count(Probe probe, Stage stage, int delta)
		{
			final int phase = stage.ordinal();
			phaseInputs[phase] += delta;
			for (String feature : probe.strata())
			{ phaseFeatures.computeIfAbsent(feature, unused -> new int[Stage.values().length])[phase] += delta; }
		}

		int count(Stage stage, String stratum)
		{
			if (stratum.isEmpty()) { return phaseInputs[stage.ordinal()]; }
			final var counts = phaseFeatures.get(stratum);
			return counts == null ? 0 : counts[stage.ordinal()];
		}

		boolean canReplace(Probe probe, Probe incoming, Stage stage)
		{
			if (incoming == null && count(stage, "") <= distinctMinimum()) { return false; }
			for (String feature : probe.strata())
			{
				if (count(stage, feature) <= 1 && (incoming == null || !incoming.strata().contains(feature))) { return false; }
			}
			return true;
		}
	}

	private final Map<String, Unit> units = new TreeMap<>();
	private final Set<String> protectedFixtures = new HashSet<>();
	private final Set<String> fixedPhaseFixtures = new HashSet<>();
	private final Set<String> policyCombatStates = new HashSet<>();
	private final Map<Unit, List<Probe>> withheldOpponentTemplates = new HashMap<>();
	private final Map<String, Set<String>> unavailableNativeDrivers = new TreeMap<>();
	private final List<ExecutorDependency> executorDependencies = new ArrayList<>();
	private final Map<String, String> rollByDriver = new HashMap<>();
	private final Map<String, String> dispatchByDriver = new HashMap<>();
	private final String dispatchControl;
	private final Set<String> factoredDispatchCandidates;
	private final Set<String> recipientStatusFixtures = new HashSet<>();
	private final Set<String> traceableCompositionDrivers = new HashSet<>();
	private final Map<String, AcademyBasicAttackModel.Route> stockBasic = new HashMap<>();
	private final Set<String> stockBasicWithNativeSecondary = new HashSet<>();
	private final Map<String, AcademyStockLocalTransition072.Kind> stockLocal = new HashMap<>();
	private final Map<String, AttackProgram> stockAttackPrograms = new TreeMap<>();
	private final Map<StockWearer, AcademyEquipment066.OpeningGearAdmission> openingGear = new HashMap<>();
	private final Map<String, String> openingZoneRefusals = new HashMap<>();
	private final Map<Integer, Boolean> stockThreatTemplates = new HashMap<>();
	private final Map<String, AcademyInitialPrivateDispatch072.Boundary> privateBoundaries = new HashMap<>();
	private final Map<String, Stage> repairedPhases = new HashMap<>();
	private final Map<Execution, Map<String, Integer>> reservationShares = new java.util.EnumMap<>(Execution.class);
	private final Map<String, Lane> lanes;
	private final Map<String, RankProgram> programs = new TreeMap<>();
	private final Map<String, Scene> scenes = new HashMap<>();
	private final Map<String, Probe> pvpRecoveryByWitness = new HashMap<>();
	private final Map<String, Short> secondsByFixture = new HashMap<>();
	private final List<String[]> feedback = new ArrayList<>();
	private final List<NativeFit> nativeFit = new ArrayList<>();
	private final Map<String, Integer> counts = new TreeMap<>();
	private final List<String[]> originalBlind = new ArrayList<>();
	private final Map<String, String> blindPins = new TreeMap<>();
	private final Set<String> historicalDrivers = new HashSet<>();
	private final String index;
	private final String fitScope;
	private final String policyFitRuntime;
	private final String policyFitScope;
	private final String rankSource;
	private final AcademyInitialExecution072 execution;
	private final NumericStateProof numericStateProof;
	private final NumericStateProof traitStateProof;
	private final NumericStateProof traitCalculatorProof;
	private final NumericStateProof calculatorPayloadProof;
	private final NumericStateProof resourceCalculatorProof;
	private final String threatProof;
	private final String threatSourceProof;
	private final String linkedThreatProof;
	private final ZoneAdmission zoneAdmission;
	private final String toggleProof;
	private final String localTransitionPin;
	private final Set<AcademyStockLocalTransition072.Kind> localTransitionKinds;
	private final Map<String, AcademyNativeWorkWave072.RankOrder> qualifiedRanks;
	private final Path out;
	private final Map<String, AcademyInitialEvidence072.Issue> issuedFixtures;
	private long discoveries, comparisons, modelOnly, accepted, nativeHistoryCandidates, stockCompositionDrivers;
	private long stockProgramDrivers;
	private final Map<String, Map<String, Map<Integer, AcademyInitialObservedLaw072.Slot>>> observedShapes = new HashMap<>();

	private record Scene(List<String> strata, String encounter, String policyContext, boolean equivalentStockRole, boolean ordinaryCast,
		boolean ordinaryCallbackTrace, String executor, int statusCasts, String initialRefusal, boolean unresolvedOpeningGear, boolean admittedThreatDomain,
		Skill npcThreatRank, AcademyInitialSceneOutcome072 opening) { }
	private record ZoneAdmission(AcademyInitialZoneAdmission072 guard, String evidence) { }
	private record StockWearer(int profession, AcademyScenarioSpec.Gear gear) { }
	private record AttackProgram(String fixture, AcademyInitialEffectOutcome072.AttackSource source) { }
	private record NumericStateProof(String pin, Set<String> handlers) { }
	private record RankProgram(String route, List<String> operators, List<AcademyMechanics.Binding> bindings,
		List<AcademyMechanisticModel.Rule> rules, String directComposition, Skill rollRank, boolean nativeComposition,
		AcademyInitialComposition072.StockProgram effectProgram, String declaredOrder, String numericFirstImpact) { }

	public static void main(String[] inputArgs) throws Exception
	{
		final String tail = inputArgs.length == 0 ? "" : inputArgs[inputArgs.length - 1];
		final var stockRouter = switch (tail)
		{
			case "--contextual-stock-router" -> AcademyStockRoleRouter072.Profile.ROSTER;
			case "--contextual-stock-capability-router" -> AcademyStockRoleRouter072.Profile.CAPABILITIES;
			default -> AcademyStockRoleRouter072.Profile.NONE;
		};
		final boolean contextualStockPolicy = stockRouter != AcademyStockRoleRouter072.Profile.NONE || tail.equals("--contextual-stock-policy");
		final boolean stockInterventions = tail.equals("--stock-role-intervention-fit");
		final int end = inputArgs.length - (contextualStockPolicy || stockInterventions ? 1 : 0);
		final int factorOffset = end - 3;
		final boolean factorStockDispatch = factorOffset >= 9 && inputArgs[factorOffset].equals("--factor-stock-dispatch");
		final String[] args = Arrays.copyOf(inputArgs, factorStockDispatch ? factorOffset : end);
		final boolean privateServitor = args.length > 9 && args[9].equals("--private-servitor-engine");
		final int projectionOffset = privateServitor ? 12 : 9;
		final boolean preparationEngine = args.length > projectionOffset && args[projectionOffset].equals("--stock-preparation-engine");
		final boolean observationEngine = args.length > 9 && args[9].equals("--stock-observation-engine");
		final int rankOffset = projectionOffset + (preparationEngine ? 3 : observationEngine ? 2 : 0);
		final boolean rankPlan = args.length > rankOffset && args[rankOffset].equals("--rank-plan");
		final int numericOffset = rankOffset + (rankPlan ? 3 : 0);
		final boolean numericProof = args.length > numericOffset && args[numericOffset].equals("--stock-numeric-proof");
		final int traitOffset = numericOffset + (numericProof ? 3 : 0);
		final boolean traitProof = args.length > traitOffset && args[traitOffset].equals("--stock-trait-proof");
		final int traitCalculatorOffset = traitOffset + (traitProof ? 3 : 0);
		final boolean traitCalculator = args.length > traitCalculatorOffset && args[traitCalculatorOffset].equals("--stock-trait-calculator-proof");
		final int calculatorOffset = traitCalculatorOffset + (traitCalculator ? 3 : 0);
		final boolean calculatorPayload = args.length > calculatorOffset && args[calculatorOffset].equals("--stock-calculator-payload-proof");
		final int resourceOffset = calculatorOffset + (calculatorPayload ? 3 : 0);
		final boolean resourceCalculator = args.length > resourceOffset && args[resourceOffset].equals("--stock-resource-calculator-proof");
		final int threatOffset = resourceOffset + (resourceCalculator ? 3 : 0);
		final boolean stockThreat = args.length > threatOffset && args[threatOffset].equals("--stock-threat-proof");
		final int threatSourceOffset = threatOffset + (stockThreat ? 3 : 0);
		final boolean stockThreatSource = args.length > threatSourceOffset && args[threatSourceOffset].equals("--stock-threat-source-proof");
		final int linkedThreatOffset = threatSourceOffset + (stockThreatSource ? 3 : 0);
		final boolean stockLinkedThreat = args.length > linkedThreatOffset && args[linkedThreatOffset].equals("--stock-linked-threat-proof");
		final int zoneOffset = linkedThreatOffset + (stockLinkedThreat ? 3 : 0);
		final boolean stockZone = args.length > zoneOffset && args[zoneOffset].equals("--stock-zone-admission-proof");
		final int toggleOffset = zoneOffset + (stockZone ? 3 : 0);
		final boolean stockToggle = args.length > toggleOffset && args[toggleOffset].equals("--stock-toggle-entry-proof");
		final int localTransitionOffset = toggleOffset + (stockToggle ? 3 : 0);
		final boolean stockLocalTransition = args.length > localTransitionOffset && args[localTransitionOffset].equals("--stock-local-transition-proof");
		final int firstFit = localTransitionOffset + (stockLocalTransition ? 3 : 0);
		require(args.length >= firstFit && (args.length - firstFit) % 2 == 0,
			"<owned run> <catalogue> <catalogue SHA> <source wave> <wave SHA> <programme> <new output name>"
				+ " <applicability feedback plan> <feedback plan SHA> [--private-servitor-engine <source engine JAR> <private exit proof>]"
				+ " [--stock-preparation-engine <tested parent engine> <exact projector engine SHA>]"
				+ " [--stock-observation-engine <exact observation engine SHA>]"
				+ " [--rank-plan <qualified rank plan> <rank plan SHA>]"
				+ " [--stock-numeric-proof <qualified conditional parity> <SHA>]"
				+ " [--stock-trait-proof <qualified stock trait parity> <SHA>]"
				+ " [--stock-trait-calculator-proof <qualified combined stock parity> <SHA>]"
				+ " [--stock-calculator-payload-proof <qualified declarative calculator parity> <SHA>]"
				+ " [--stock-resource-calculator-proof <qualified resource calculator parity> <SHA>]"
				+ " [--stock-threat-proof <qualified native EffectPoint parity> <SHA>]"
				+ " [--stock-threat-source-proof <qualified native EffectPoint source parity> <SHA>]"
				+ " [--stock-linked-threat-proof <qualified native linked EffectPoint parity> <SHA>]"
				+ " [--stock-zone-admission-proof <qualified native stock arena admission parity> <SHA>]"
				+ " [--stock-toggle-entry-proof <qualified native toggle entry parity> <SHA>]"
				+ " [--stock-local-transition-proof <qualified native local state parity> <SHA>]"
				+ " [<sealed initial FIT result> <FIT SHA>]... [--factor-stock-dispatch <control plan> <SHA>]"
				+ " [--contextual-stock-policy | --contextual-stock-router | --contextual-stock-capability-router | --stock-role-intervention-fit]");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var catalogue = AcademyCampaign.plain(Path.of(args[1]));
		final var wave = AcademyCampaign.plain(Path.of(args[3]));
		require(args[6].matches("[a-z][a-z0-9-]{0,39}"), "new curriculum name");
		final var original = manifest(catalogue, args[2], "ACADEMY_FACTORIZED_PLAN/25");
		final var source = manifest(wave, args[4], "ACADEMY_NATIVE_WORK_WAVE/1");
		final String rankSource = rankPlan ? args[rankOffset + 2] : "";
		final Map<String, AcademyNativeWorkWave072.RankOrder> ranks;
		if (rankPlan)
		{
			final var rankRoot = AcademyCampaign.plain(Path.of(args[rankOffset + 1]));
			final var rankManifest = manifest(rankRoot, rankSource, "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1");
			require(field(source, "conditioned").equals(rankSource) && field(rankManifest, "index").equals(field(source, "index"))
				&& field(rankManifest, "environment").equals(field(source, "environment"))
				&& field(rankManifest, "sourceNativeFrontier").equals(field(source, "frontier"))
				&& field(rankManifest, "verifiedRows").equals("0"), "same qualified rank source as the sealed wave");
			ranks = AcademyNativeWorkWave072.readRanks(rankRoot, rankManifest);
		}
		else { ranks = Map.of(); }
		final var game = AcademyCampaign.plain(Path.of("."));
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& game.startsWith(root) && !game.equals(root), "owned isolated stock definition reader");
		final var execution = AcademyInitialExecution072.bind(field(source, "environment"), game,
			privateServitor ? Path.of(args[10]) : null, privateServitor ? Path.of(args[11]) : null,
			preparationEngine ? Path.of(args[projectionOffset + 1]) : null, preparationEngine ? args[projectionOffset + 2] : "",
			observationEngine ? args[10] : "");
		final NumericStateProof numeric;
		if (numericProof)
		{
			final var parity = AcademyCampaign.plain(Path.of(args[numericOffset + 1]));
			final String pin = args[numericOffset + 2];
			require(parity.startsWith(root) && !parity.equals(root), "owned conditional stock parity");
			numeric = new NumericStateProof(pin, AcademyInitialConditionalWork072.qualifiedCallbacks(parity, pin,
				field(source, "index"), execution.environment()));
		}
		else { numeric = new NumericStateProof("", Set.of()); }
		final String originalBlind = traitProof || traitCalculator || calculatorPayload || resourceCalculator
			? AcademyInitialTraitWork072.originalBlind(table(catalogue, original, "holdout-references.tsv")) : "";
		final String index = field(source, "index");
		final var traits = traitProof ? traitProof(root, args, traitOffset, index, execution.environment(), originalBlind, false)
			: new NumericStateProof("", Set.of());
		final var calculators = traitCalculator ? traitProof(root, args, traitCalculatorOffset, index, execution.environment(), originalBlind, true)
			: new NumericStateProof("", Set.of());
		final NumericStateProof payload;
		if (calculatorPayload)
		{
			final var parity = AcademyCampaign.plain(Path.of(args[calculatorOffset + 1]));
			final var pin = args[calculatorOffset + 2];
			require(parity.startsWith(root) && !parity.equals(root), "owned calculator payload parity");
			payload = new NumericStateProof(pin, AcademyInitialCalculatorWork072.read(parity, pin, index, args[2], execution.environment(), originalBlind));
		}
		else { payload = new NumericStateProof("", Set.of()); }
		final NumericStateProof resource;
		if (resourceCalculator)
		{
			final var parity = AcademyCampaign.plain(Path.of(args[resourceOffset + 1]));
			final var pin = args[resourceOffset + 2];
			require(parity.startsWith(root) && !parity.equals(root), "owned resource calculator parity");
			resource = new NumericStateProof(pin, AcademyInitialCalculatorWork072.readResources(parity, pin, index, args[2],
				execution.environment(), originalBlind));
		}
		else { resource = new NumericStateProof("", Set.of()); }
		final String threat;
		if (stockThreat)
		{
			final var parity = AcademyCampaign.plain(Path.of(args[threatOffset + 1]));
			final String pin = args[threatOffset + 2];
			require(parity.startsWith(root) && !parity.equals(root), "owned EffectPoint parity");
			threat = pin + "\t" + AcademyStockThreat072.readParity(parity, pin, execution.environment());
		}
		else { threat = ""; }
		final String threatSource;
		if (stockThreatSource)
		{
			final var parity = AcademyCampaign.plain(Path.of(args[threatSourceOffset + 1]));
			final String pin = args[threatSourceOffset + 2];
			require(parity.startsWith(root) && !parity.equals(root), "owned EffectPoint source parity");
			threatSource = pin + "\t" + AcademyStockThreat072.readSourceParity(parity, pin, execution.environment());
		}
		else { threatSource = ""; }
		final String linkedThreat;
		if (stockLinkedThreat)
		{
			final var parity = AcademyCampaign.plain(Path.of(args[linkedThreatOffset + 1]));
			final String pin = args[linkedThreatOffset + 2];
			require(stockThreat && parity.startsWith(root) && !parity.equals(root), "owned linked parity and base EffectPoint authority");
			linkedThreat = pin + "\t" + AcademyStockThreat072.readLinkedParity(parity, pin, execution.environment());
		}
		else { linkedThreat = ""; }
		final String localTransitionPin = stockLocalTransition ? args[localTransitionOffset + 2] : "";
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			AcademyCampaign.loadCatalogueStock(game, true);
			AcademyInitialPrivateDispatch072.loadStockTargetGuard(game);
			ZoneAdmission zoneAdmission = null;
			if (stockZone)
			{
				final var parity = AcademyCampaign.plain(Path.of(args[zoneOffset + 1]));
				require(parity.startsWith(root) && !parity.equals(root), "owned stock arena admission parity");
				final var guard = AcademyInitialZoneAdmission072.load(game, execution.environment());
				guard.verifyParity(parity, args[zoneOffset + 2], execution.environment());
				zoneAdmission = new ZoneAdmission(guard, args[zoneOffset + 2]);
			}
			final String toggleProof;
			if (stockToggle)
			{
				final var parity = AcademyCampaign.plain(Path.of(args[toggleOffset + 1]));
				require(parity.startsWith(root) && !parity.equals(root), "owned stock toggle entry parity");
				final String pin = args[toggleOffset + 2];
				toggleProof = pin + "\t" + AcademyStockToggle072.readParity(parity, pin, execution.environment());
			}
			else { toggleProof = ""; }
			final Set<AcademyStockLocalTransition072.Kind> localTransitionKinds;
			if (stockLocalTransition)
			{
				final var parity = AcademyCampaign.plain(Path.of(args[localTransitionOffset + 1]));
				require(parity.startsWith(root) && !parity.equals(root), "owned stock local transition parity");
				localTransitionKinds = AcademyStockLocalTransition072.readParity(parity, localTransitionPin, execution.environment());
			}
			else { localTransitionKinds = Set.of(); }
			final String dispatchControl = factorStockDispatch ? inputArgs[factorOffset + 2] : "";
			final Set<String> factoredDispatchCandidates = factorStockDispatch
				? eligibleDispatch(AcademyCampaign.plain(Path.of(inputArgs[factorOffset + 1])), root, dispatchControl, field(source, "index"),
					execution.environment(), args[2], args[4], args[8], rankSource) : Set.of();
			final var compiler = new AcademyInitialCurriculum072(catalogue, original, wave, source, root.resolve(args[6]),
				AcademyInitialEvidence072.issued(root), rankSource, ranks, execution, numeric, traits, calculators, payload, resource, threat,
				threatSource, linkedThreat, zoneAdmission, toggleProof, localTransitionPin, localTransitionKinds, dispatchControl,
				factoredDispatchCandidates);
			compiler.bindFeedback(AcademyCampaign.plain(Path.of(args[7])), args[8], source, args[4]);
			for (int i = firstFit; i < args.length; i += 2)
			{
				final var fit = AcademyCampaign.plain(Path.of(args[i]));
				require(fit.startsWith(root) && !fit.equals(root), "owned initial FIT provenance");
				compiler.protectNativeFit(fit, args[i + 1]);
			}
			final var programme = AcademyCampaign.plain(Path.of(args[5]));
			compiler.bindScenes(programme);
			compiler.compile(catalogue, original, source, args[2], args[4], args[8], programme, contextualStockPolicy, stockRouter, stockInterventions);
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		finally { ThreadPool.shutdown(); }
	}

	private static NumericStateProof traitProof(Path root, String[] args, int offset, String index, String environment, String originalBlind,
		boolean calculator) throws IOException
	{
		final var parity = AcademyCampaign.plain(Path.of(args[offset + 1]));
		final String pin = args[offset + 2];
		require(parity.startsWith(root) && !parity.equals(root), "owned stock trait parity");
		return new NumericStateProof(pin, AcademyInitialTraitWork072.read(parity, pin, index, args[2], environment, originalBlind, calculator));
	}

	private static Set<String> eligibleDispatch(Path path, Path root, String sha, String index, String environment,
		String catalogue, String wave, String feedback, String rankSource) throws IOException
	{
		require(path.startsWith(root) && !path.equals(root), "owned dispatch control plan");
		final var control = manifest(path, sha, SCHEMA);
		require(field(control, "index").equals(index) && field(control, "environment").equals(environment)
			&& field(control, "catalogue").equals(catalogue) && field(control, "sourceWave").equals(wave)
			&& field(control, "applicabilityFeedback").startsWith(feedback + "\t")
			&& AcademyInitialEvidence072.rankSource(control).equals(rankSource)
			&& control.stream().noneMatch(row -> row.startsWith("sharedStockDispatch\t")),
			"same exact stock, source and rank inputs with separate dispatch panels");
		return AcademyStockDispatch072.eligibleControl(table(path, control, "initial-units.tsv"));
	}

	private void protectNativeFit(Path source, String pin) throws IOException
	{
		require(digest(source).equals(pin) && Files.size(source) <= 128 * 1024L, "exact previous FIT artifact");
		try (var in = reader(source))
		{
			final var meta = in.readLine().split("\t", -1);
			final boolean current = meta[0].equals(AcademyInitialCurriculumFit072.SCHEMA);
			require(meta.length >= 5 && (current || meta[0].equals("ACADEMY_INITIAL_CURRICULUM_FIT/1")) && meta[2].equals(index)
				&& (meta[4].equals("NATIVE_FIT_ONLY") || meta[4].equals("NATIVE") && meta.length >= 6 && meta[5].equals("FIT")),
				"native FIT for the same accepted programme");
			final boolean sameExecutor = current && meta.length == 9 && meta[8].equals(fitScope)
				&& meta[3].equals(AcademyCampaign.trainerPin());
			final String columns = "driver\tfixture\tunits\tfirstNative\tsecondNative\tadmission\tpairedUtilityDelta"
				+ "\tmodelProjection\tmodeledDelta\tpressureStatus\tcredit";
			require((current ? columns + "\texecution" : columns).equals(in.readLine()), "native FIT results columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (current ? 12 : 11) && f[10].equals("NONE") && AcademyObjectivePlan.decode(f[0]).fixturePin().equals(f[1])
					&& (f[3].equals("-") || f[3].matches("[a-f0-9]{64}")) && (f[4].equals("-") || f[4].matches("[a-f0-9]{64}")),
					"retain the outcome boundary without granting credit");
				if (f[3].equals("-") && f[4].equals("-")) { continue; }
				final boolean reusable = sameExecutor && Execution.valueOf(f[11]) == Execution.PRIMITIVE;
				if (reusable)
				{
					require(issuedFixtures.get(f[1]) != null && issuedFixtures.get(f[1]).stage() == Stage.FIT,
						"FIT evidence has a phase issue record");
				}
				// A refused draw is replayable evidence of that attempt, without excluding the fixture's other seeds.
				// Policy FIT retains its original sampling plan.
				if (!reusable) { protectedFixtures.add(f[1]); }
				nativeFit.add(new NativeFit(pin, f[0], f[1], f[3], f[4]));
			}
		}
	}

	private void bindFeedback(Path directory, String pin, List<String> source, String wavePin) throws IOException
	{
		final var summary = AcademyCampaign.plain(directory.resolve(AcademyDiscoveryObligations072.SUMMARY));
		require(digest(summary).equals(pin), "exact applicability feedback plan");
		final var plan = Files.readAllLines(summary);
		require(plan.getFirst().equals(AcademyDiscoveryObligations072.SCHEMA) && field(plan, "index").equals(index)
			&& field(plan, "environment").equals(field(source, "environment")) && field(plan, "sourceWave").equals(wavePin),
			"applicability evidence belongs to the same source");
		try (var in = reader(table(directory, plan, AcademyDiscoveryObligations072.FEEDBACK)))
		{
			header(in, "driver", "fixture", "outcome", "observedMilestone", "affectedObligation", "nativeObservation");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 6 && lanes.containsKey(f[0]) && lanes.get(f[0]).fixture().equals(f[1])
					&& f[5].matches("[0-9a-f]{64}"), "original native FIT counterexample identity");
				protectedFixtures.add(f[1]);
				feedback.add(f);
			}
		}
	}

	private void bindScenes(Path program) throws IOException
	{
		final var profiles = new HashMap<Scene, Scene>();
		final var baseline = AcademyProgram070.visitDriverRecipes(program, objective ->
		{
			final var lane = lanes.get(objective.id());
			return lane != null && !Set.of("STOCK_COMPLETE", "ACCEPTED_BOUNDARY", "INDEPENDENT_BLIND").contains(lane.work());
		}, (objective, recipe) ->
		{
			if (recipe == null) { return; }
			if (AcademyInitialEffectOutcome072.directObjective(objective))
			{
				final var route = AcademyInitialEffectOutcome072.route(objective, recipe);
				if (route != AcademyBasicAttackModel.Route.NATIVE_ONLY)
				{
					stockBasic.put(objective.id(), route);
					if (route == AcademyBasicAttackModel.Route.POLE_PRIMARY
						&& AcademyInitialEffectOutcome072.secondaryTargetsStillNative(recipe.setup()))
					{ stockBasicWithNativeSecondary.add(objective.id()); }
				}
			}
			if (objective.component() && objective.first() > 0)
			{
				final var rank = programs.computeIfAbsent(objective.first() + ":" + objective.firstRank(), AcademyInitialCurriculum072::program);
				if (rank.bindings().stream().anyMatch(binding -> !binding.researchable()))
				{
					final var boundary = AcademyInitialPrivateDispatch072.boundary(objective, recipe,
						AcademyMechanisticModel.rank(objective.first(), objective.firstRank()));
					if (boundary != null) { privateBoundaries.put(objective.id(), boundary); }
				}
			}
			final var fixture = objective.fixturePin();
			secondsByFixture.putIfAbsent(fixture, (short) recipe.durationSeconds());
			if (AcademyInitialPolicyFixtures072.supports(recipe) || stockEventSource(objective.id())
				|| AcademyInitialRepresentative072.revival(recipe.setup()))
			{ policyCombatStates.add(AcademyInitialPolicyFixtures072.statePin(recipe)); }
			final var profile = scenes.computeIfAbsent(fixture, unused ->
			{
				final var scenario = scene(recipe);
				return profiles.computeIfAbsent(scenario, key -> key);
			});
			if (zoneAdmission != null && profile.ordinaryCallbackTrace() && recipe.setup().statuses().isEmpty()
				&& !issuedFixtures.containsKey(fixture))
			{
				final var provider = AcademyStockDispatch072.provider(objective);
				if (provider == AcademyStockDispatch072.Provider.OWNER || provider == AcademyStockDispatch072.Provider.CONSUMABLE)
				{
					final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
					final var exclusion = zoneAdmission.guard().exclusion(recipe.arena(), rank);
					if (!exclusion.isEmpty())
					{
						openingZoneRefusals.put(objective.id(), AcademyInitialZoneAdmission072.SCHEMA + "/" + recipe.arena() + "/"
							+ rank.getId() + ":" + rank.getLevel() + "/" + new TreeSet<>(exclusion));
					}
				}
			}
			if (!localTransitionKinds.isEmpty())
			{
				final var local = AcademyStockLocalTransition072.bind(objective, recipe, profile.executor());
				if (local != null && localTransitionKinds.contains(local)) { stockLocal.put(objective.id(), local); }
			}
			if (!stockBasic.containsKey(objective.id()))
			{
				final var source = AcademyInitialEffectOutcome072.attackSource(objective, recipe, profile.executor());
				if (source != null) { stockAttackPrograms.put(objective.id(), new AttackProgram(fixture, source)); }
			}
		});
		require(baseline.index().equals(index), "original recipes from the accepted index");
		accepted = baseline.closed();
	}

	private Scene scene(Recipe recipe)
	{
		final var setup = recipe.setup();
		final String policy = AcademyNativeEpisode.stockPolicyContext(setup);
		final boolean ordinaryCast = (policy.equals("PVE") || policy.equals("PVP") || policy.equals("red") || policy.equals("blue"))
			&& setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses()));
		final boolean ordinaryCallbackTrace = AcademyInitialComposition072.ordinaryScene(setup);
		final var gear = openingGearAdmission(recipe);
		final String preparationRefusal = ordinaryCallbackTrace
			? gear.refusedItem() == 0 ? "" : "ACADEMY_INITIAL_GEAR_ADMISSION/1/EXACT_STOCK_GEAR_CONDITION/" + gear.refusedItem()
			: AcademyInitialSceneOutcome072.preparationRefusal(setup);
		final boolean admittedThreatDomain = !threatProof.isEmpty() && ordinaryCallbackTrace
			&& setup.npcs().stream().allMatch(npc -> stockThreatTemplates.computeIfAbsent(npc.id(), AcademyStockThreat072::stockTemplate));
		return new Scene(recipeInputFacts(recipe), setup.encounter(), policy, AcademyNativeEpisode.equivalentStockRoleVariants(recipe), ordinaryCast, ordinaryCallbackTrace,
			receiptExecutor(setup, ordinaryCallbackTrace), setup.statuses().size(),
			!preparationRefusal.isEmpty() ? preparationRefusal
				: ordinaryCallbackTrace && execution.stockPreparation() ? initialPreparationRefusal(setup) : "", gear.unresolvedConditions(), admittedThreatDomain,
			threatSourceProof.isEmpty() ? null : npcThreatRank(setup), AcademyInitialSceneOutcome072.opening(setup));
	}

	/** The ordinary stock roster supplies the source. Admission of this cast still needs its own proof. */
	static Skill npcThreatRank(AcademyScenarioSpec setup)
	{
		final var cast = setup.npcCast();
		if (cast == null || cast.source() >= setup.npcs().size() || AcademyVenomRaid068.exercise(setup)
			|| !Set.of("ordinary", "red", "blue", "raid:stock").contains(setup.encounter())
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses(), cast)))
		{ return null; }
		final var ordinary = new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses());
		if (!AcademyInitialComposition072.ordinaryScene(ordinary)) { return null; }
		final var plainCast = cast.allyRecipient() < 0 ? new AcademyScenarioSpec.NpcCast(cast.source(), cast.recipient(), cast.id(), cast.rank())
			: AcademyScenarioSpec.NpcCast.healAlly(cast.source(), cast.allyRecipient(), cast.id(), cast.rank());
		if (!cast.equals(plainCast)) { return null; }
		// AcademyActors.createExactMonsters and AcademyRaidRoster.exact construct these stock bodies.
		final var sourceType = setup.encounter().equals("raid:stock") && cast.source() == 0 ? RaidBoss.class : Monster.class;
		if (!AcademyStockThreat072.npcLocalWriteInactive(sourceType)) { return null; }
		final var spec = setup.npcs().get(cast.source());
		final var template = NpcData.getInstance().getTemplate(spec.id());
		final var rank = AcademyMechanisticModel.rank(cast.id(), cast.rank());
		return template != null && spec.level() == template.getLevel() && rank != null && rank.getEffectPoint() != 0
			&& template.getSkills().get(cast.id()) == rank ? rank : null;
	}

	private AcademyEquipment066.OpeningGearAdmission openingGearAdmission(Recipe recipe)
	{
		final var setup = recipe.setup();
		final int[] left = recipe.leftClasses(), right = recipe.rightClasses();
		boolean unresolved = false;
		for (int i = 0; i < left.length + right.length; i++)
		{
			final var actor = i < left.length ? setup.left().get(i) : setup.right().get(i - left.length);
			if (actor.gear() == null) { continue; }
			final int profession = i < left.length ? left[i] : right[i - left.length];
			final var admission = openingGear.computeIfAbsent(new StockWearer(profession, actor.gear()),
				input -> AcademyEquipment066.openingGearAdmission(input.profession(), input.gear()));
			if (admission.refusedItem() > 0) { return admission; }
			unresolved |= admission.unresolvedConditions();
		}
		return new AcademyEquipment066.OpeningGearAdmission(0, unresolved);
	}

	/** Input declarations only. A native dispatch establishes which conditions hold on the actual actors. */
	static List<String> recipeInputFacts(Recipe recipe)
	{
		final var features = new TreeSet<String>();
		final var setup = recipe.setup();
		features.add("encounter=" + setup.encounter());
		features.add("venue=" + recipe.arena());
		features.add("status=" + (setup.statuses().isEmpty() ? "NONE" : setup.statuses().size() == 1 ? "SINGLE" : "CHAIN"));
		if (setup.statuses().stream().anyMatch(status -> status.sourceLink() != null || status.recipientLink() != null))
		{ features.add("statusProvider=LINKED"); }
		if (setup.statuses().stream().anyMatch(status -> status.itemId() != 0)) { features.add("statusProvider=ITEM"); }
		if (setup.statuses().stream().anyMatch(AcademyScenarioSpec.Status::acquire)) { features.add("statusProvider=ACQUIRED"); }
		if (setup.npcCast() != null) { features.add("npcCast=EXACT"); }
		if (setup.reagentCast() != null) { features.add("reagentCast=EXACT"); }
		if (setup.trapCast() != null) { features.add("trapCast=EXACT"); }
		if (setup.cubicMode() != null) { features.add("cubic=" + setup.cubicMode()); }
		if (setup.supportGrant() != null) { features.add("supportGrant=EXACT"); }
		if (setup.petMeal() != null) { features.add("petMeal=EXACT"); }
		if (setup.petCall() != null) { features.add("petCall=EXACT"); }
		if (setup.revival() != null) { features.add("revival=EXACT"); }
		if (setup.raidFocusSlot() >= 0) { features.add("raid=" + (setup.npcs().size() > 1 ? "WITH_GUARDS" : "NO_GUARDS")); }
		if (setup.pairedRaid() || setup.pairedRaidRecovery()) { features.add("raid=PAIRED"); }
		final int coreLevel = setup.left().getFirst().level();
		final var opposingLevels = java.util.stream.Stream.concat(setup.npcs().stream().map(AcademyScenarioSpec.Npc::level),
			setup.right().stream().map(AcademyScenarioSpec.Actor::level)).toList();
		if (opposingLevels.stream().anyMatch(level -> level >= coreLevel + 5)) { features.add("opponentLevel=HIGHER"); }
		if (opposingLevels.stream().anyMatch(level -> level <= coreLevel - 5)) { features.add("opponentLevel=LOWER"); }
		if (opposingLevels.stream().anyMatch(level -> Math.abs(level - coreLevel) < 5)) { features.add("opponentLevel=NEAR"); }
		java.util.stream.Stream.concat(setup.left().stream(), setup.right().stream()).forEach(actor ->
		{
			features.add("loadout=" + actor.loadout());
			if (actor.gear() == null) { features.add("paperdoll=PROFILE"); return; }
			final var gear = actor.gear();
			features.add("paperdoll=" + (gear.pieces().isEmpty() ? "EMPTY" : "EXPLICIT"));
			features.add("shot=" + gear.shot());
			if (!gear.dyes().isEmpty()) { features.add("paperdoll=DYES"); }
			if (!gear.supplies().isEmpty()) { features.add("supply=EXPLICIT"); }
			if (gear.pieces().stream().anyMatch(piece -> piece.enchant() > 0)) { features.add("paperdoll=ENCHANTED"); }
			if (gear.pieces().stream().anyMatch(piece -> piece.augment() != null)) { features.add("paperdoll=AUGMENT"); }
			if (gear.pieces().stream().anyMatch(piece -> !piece.attributes().isEmpty())) { features.add("paperdoll=ATTRIBUTES"); }
		});
		return List.copyOf(features);
	}

	private static String initialPreparationRefusal(AcademyScenarioSpec setup)
	{
		if (setup.statuses().isEmpty()) { return ""; }
		final var first = setup.statuses().getFirst();
		if (first.sourceLink() != null || first.source() >= setup.left().size() + setup.right().size()) { return ""; }
		final var source = first.source() < setup.left().size() ? setup.left().get(first.source())
			: setup.right().get(first.source() - setup.left().size());
		final var skill = AcademyMechanisticModel.rank(first.id(), first.rank());
		if (skill == null || skill.isGMSkill()) { return ""; }
		// The first status has no prior recipe action and ordinary Academy players enter unregistered.
		final String refusal = skill.initialPlayerCastRefusal(source.level(), 0);
		return refusal.isEmpty() ? "" : INITIAL_PREPARATION + "/" + refusal + "/" + first.id() + ":" + first.rank();
	}

	static String receiptExecutor(AcademyScenarioSpec setup, boolean ordinary)
	{
		if (AcademyVenomRaid068.exercise(setup)) { return "VENOM_RAID"; }
		if (ordinary) { return "ACTOR"; }
		final var cast = setup.npcCast();
		if (cast != null)
		{
			final String recipient = cast.allyRecipient() >= 0 ? "NPC_ALLY" : cast.recipient() < 0 ? "SELF" : "PLAYER";
			if (cast.reflectWeapon() != null) { return "NPC_CAST/REFLECT/" + cast.reflectWeapon(); }
			if (cast.absorbProbe()) { return "NPC_CAST/ABSORB"; }
			if (cast.reinforcementDefense()) { return "NPC_CAST/REINFORCEMENT"; }
			if (cast.raidRecovery()) { return "NPC_CAST/RAID_RECOVERY"; }
			if (cast.fieldSupport()) { return "NPC_CAST/SUPPORT/" + (cast.killReward() == null ? "DIRECT" : "KILL_REWARD"); }
			if (cast.wormState() != null) { return "NPC_CAST/WORM_STATE"; }
			if (cast.beastTraining() != null) { return "NPC_CAST/BEAST_TRAINING"; }
			return "NPC_CAST/" + setup.encounter() + "/" + recipient;
		}
		if (setup.reagentCast() != null) { return "REAGENT_CAST"; }
		if (setup.trapCast() != null) { return "TRAP_CAST"; }
		if (setup.cubicMode() != null) { return "CUBIC/" + setup.cubicMode(); }
		if (setup.supportGrant() != null) { return "SUPPORT_GRANT"; }
		if (setup.petMeal() != null) { return "PET_MEAL"; }
		if (setup.petCall() != null) { return "PET_CALL/" + setup.encounter(); }
		if (setup.revival() != null) { return setup.revival().delayed() ? "DELAYED_REVIVAL" : "DIRECT_REVIVAL"; }
		if (setup.fieldPull() != null) { return "FIELD_PULL"; }
		if (setup.groundHerb() != 0) { return "GROUND_HERB"; }
		if (setup.maguenPlasma() != null) { return "MAGUEN"; }
		if (setup.pairedRaidRecovery()) { return "PAIRED_RAID_RECOVERY"; }
		if (setup.pairedRaid()) { return "PAIRED_RAID"; }
		return "PRIVATE/" + setup.encounter();
	}

	private AcademyInitialCurriculum072(Path catalogue, List<String> original, Path wave, List<String> source, Path out,
		Map<String, AcademyInitialEvidence072.Issue> issuedFixtures, String rankSource, Map<String, AcademyNativeWorkWave072.RankOrder> qualifiedRanks,
		AcademyInitialExecution072 execution, NumericStateProof numericStateProof, NumericStateProof traitStateProof,
		NumericStateProof traitCalculatorProof, NumericStateProof calculatorPayloadProof, NumericStateProof resourceCalculatorProof,
		String threatProof, String threatSourceProof, String linkedThreatProof, ZoneAdmission zoneAdmission, String toggleProof, String localTransitionPin,
		Set<AcademyStockLocalTransition072.Kind> localTransitionKinds,
		String dispatchControl,
		Set<String> factoredDispatchCandidates)
		throws IOException
	{
		this.out = out;
		index = field(source, "index");
		this.execution = execution;
		this.numericStateProof = numericStateProof;
		this.traitStateProof = traitStateProof;
		this.traitCalculatorProof = traitCalculatorProof;
		this.calculatorPayloadProof = calculatorPayloadProof;
		this.resourceCalculatorProof = resourceCalculatorProof;
		this.threatProof = threatProof;
		this.threatSourceProof = threatSourceProof;
		this.linkedThreatProof = linkedThreatProof;
		this.zoneAdmission = zoneAdmission;
		this.toggleProof = toggleProof;
		this.localTransitionPin = localTransitionPin;
		this.localTransitionKinds = localTransitionKinds;
		this.dispatchControl = dispatchControl;
		this.factoredDispatchCandidates = factoredDispatchCandidates;
		fitScope = AcademyInitialEvidence072.fitScope(index, execution.environment(), AcademyCampaign.trainerPin(), rankSource);
		policyFitRuntime = AcademyInitialEvidence072.policyFitRuntimeProfile();
		policyFitScope = AcademyInitialEvidence072.policyFitScope(fitScope, policyFitRuntime);
		this.rankSource = rankSource;
		this.qualifiedRanks = qualifiedRanks;
		this.issuedFixtures = issuedFixtures;
		fixedPhaseFixtures.addAll(issuedFixtures.keySet());
		final var workload = Files.readAllLines(table(catalogue, original, "workload.tsv"));
		require(index.equals(field(workload, "acceptedIndexSha256")), "shared accepted programme boundary");
		final var cohort = AcademyCampaign.plain(wave.resolve(AcademyDiscoveryCohorts072.SUMMARY));
		require(digest(cohort).equals(field(source, "discoveryCohorts")), "sealed discovery frontier");
		final var cohortRows = Files.readAllLines(cohort);
		require(cohortRows.getFirst().equals("ACADEMY_DISCOVERY_COHORTS/1") && index.equals(field(cohortRows, "index")), "cohort boundary");
		lanes = readLanes(table(wave, cohortRows, AcademyDiscoveryCohorts072.MEMBERS));
		try (var in = reader(table(catalogue, original, "holdout-references.tsv")))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 2 && blindPins.putIfAbsent(fields[0], fields[1]) == null, "unique independent blind reference");
				protectedFixtures.add(fields[1]);
			}
		}
		require(blindPins.size() == AcademyProgram070.HOLDOUT_COUNT, "independent blind boundary");
		for (String id : blindPins.keySet())
		{
			require(lanes.containsKey(id), "original blind member");
			protectedFixtures.add(lanes.get(id).fixture());
		}
		for (var entry : lanes.entrySet())
		{
			if (entry.getValue().work().equals("PRESERVE_NATIVE_HISTORY"))
			{
				historicalDrivers.add(entry.getKey());
				protectedFixtures.add(entry.getValue().fixture());
			}
		}
	}

	private void compile(Path catalogue, List<String> original, List<String> source, String cataloguePin, String wavePin,
		String feedbackPin, Path programme, boolean contextualStockPolicy, AcademyStockRoleRouter072.Profile stockRouter,
		boolean stockInterventions) throws IOException
	{
		Files.createDirectory(out);
		try (var in = reader(table(catalogue, original, "drivers.tsv.gz"));
			var map = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(
				out.resolve(FILES.getFirst()), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			header(in, DRIVER_COLUMNS);
			row(map, "driver", "fixture", "legacyWork", "initialWork", "modelRules", "stockRanks", "proofUnits", "courseCredit");
			for (String line; (line = in.readLine()) != null;) { member(map, line.split("\t", -1)); }
		}
		require(lanes.isEmpty() && discoveries == 310397 && comparisons == 8711
			&& originalBlind.size() == AcademyProgram070.HOLDOUT_COUNT && modelOnly == Long.parseLong(field(source, "modelStartsRemoved")),
			"original scope and prior stock decisions unchanged");
		final var pvpFrames = pvp(table(catalogue, original, "pvp-decision-plan.tsv"), programme);
		writeExecutorDependencies();
		final var coverage = repairCoverage(units.values(), fixedPhaseFixtures, repairedPhases);
		final var afterMechanical = reserveRepresentatives(programme, coverage.residual());
		final var uncovered = reserveOpponentRepresentatives(programme, afterMechanical);
		final var deficitReasons = writePhaseDeficits(uncovered);
		final var budget = schedule(programme);
		try (var findings = writer(out.resolve("retained-feedback.tsv")))
		{
			row(findings, "driver", "fixture", "outcome", "observedMilestone", "previousObligation", "nativeObservation");
			for (var item : feedback) { row(findings, (Object[]) item); }
		}
		try (var assignments = writer(out.resolve("phase-assignments.tsv")); var prior = writer(out.resolve("retained-native-fit.tsv")))
		{
			row(assignments, "fixture", "originalStage", "reservedStage");
			final var assignmentsByFixture = new TreeMap<>(repairedPhases);
			issuedFixtures.forEach((fixture, issue) ->
			{
				if (issue.stage() != stage(fixture)) { assignmentsByFixture.put(fixture, issue.stage()); }
			});
			for (var item : assignmentsByFixture.entrySet()) { row(assignments, item.getKey(), stage(item.getKey()), item.getValue()); }
			row(prior, "fitSource", "driver", "fixture", "firstNative", "secondNative");
			for (var item : nativeFit) { row(prior, item.source(), item.driver(), item.fixture(), item.first(), item.second()); }
		}
		try (var issued = writer(out.resolve("issued-fixtures.tsv")))
		{
			row(issued, "fixture", "stage", "firstPlan", "firstEvidenceScope");
			for (var item : issuedFixtures.entrySet())
			{
				final var issue = item.getValue();
				row(issued, item.getKey(), issue.stage(), issue.plan(), issue.scope());
			}
		}
		try (var ranks = writer(out.resolve("stock-programs.tsv")); var effects = writer(out.resolve(EFFECT_PROGRAMS));
			var lifecycle = writer(out.resolve(LIFECYCLE_PROGRAMS)))
		{
			row(ranks, "exactRank", "targetRoute", "candidateFunctions", "ordinal", "operator", "statDependencies", "directComposition");
			row(effects, "exactRank", "contract", "nativeTargetType", "general", "pve", "pvp", "self");
			row(lifecycle, "exactRank", "contract");
			for (var entry : programs.entrySet())
			{
				final var program = entry.getValue();
				if (program.declaredOrder().startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER + "/"))
				{ row(lifecycle, entry.getKey(), program.declaredOrder()); }
				if (program.effectProgram() != null)
				{
					final var phases = program.effectProgram().phases();
					row(effects, entry.getKey(), program.effectProgram().contract(), program.effectProgram().targetType(),
						phases.get(0), phases.get(1), phases.get(2), phases.get(3));
				}
				if (program.bindings().isEmpty()) { row(ranks, entry.getKey(), program.route(), program.rules(), "-", "-", "[]", "-"); }
				for (int i = 0; i < program.bindings().size(); i++)
				{
					final var binding = program.bindings().get(i);
					row(ranks, entry.getKey(), program.route(), program.rules(), binding.ordinal(), program.operators().get(i),
						binding.statDependencies(), program.directComposition());
				}
			}
		}
		try (var attacks = writer(out.resolve(ATTACK_PROGRAMS)))
		{
			row(attacks, "driver", "fixture", "source", "contract");
			for (var entry : stockAttackPrograms.entrySet())
			{
				final var program = entry.getValue();
				row(attacks, entry.getKey(), program.fixture(), program.source(), program.source().contract());
			}
		}
		final var pending = out.resolve("summary.pending.tsv");
		try (var summary = writer(pending))
		{
			row(summary, SCHEMA);
			row(summary, "index", index);
			row(summary, "environment", execution.environment());
			if (!execution.sourceEnvironment().equals(execution.environment()))
			{
				row(summary, "sourceWaveEnvironment", execution.sourceEnvironment());
			}
			if (!execution.isolationProof().isEmpty())
			{
				row(summary, "privateServitorIsolationProof", execution.isolationProof(), "NATIVE_EVIDENCE_REMAINS_ON_ISSUED_ENGINE");
			}
			if (!execution.observationEngine().isEmpty())
			{
				row(summary, "stockObservationEngine", AcademyInitialExecution072.OBSERVATION_SCHEMA, execution.observationEngine(),
					"RECIPE_INPUTS_ONLY", "NATIVE_EVIDENCE_REMAINS_ON_ISSUED_ENGINE");
			}
			row(summary, "compiler", AcademyCampaign.trainerPin());
			row(summary, "fitEvidenceScope", fitScope);
			row(summary, "policyFitRuntimeProfile", policyFitRuntime);
			row(summary, "policyFitEvidenceScope", policyFitScope);
			if (!rankSource.isEmpty()) { row(summary, "preparedRankSource", rankSource); }
			row(summary, "catalogue", cataloguePin);
			row(summary, "sourceWave", wavePin);
			row(summary, "applicabilityFeedback", feedbackPin, feedback.size());
			row(summary, "scope", discoveries + comparisons, discoveries, comparisons);
			row(summary, "acceptedActualClosures", accepted);
			row(summary, "existingStockOnly", modelOnly);
			row(summary, "modelInputsToEvaluate", discoveries);
			row(summary, "openingGearInputsEvaluated", openingGear.size());
			row(summary, "distinctReadOnlyStockRankPrograms", programs.size());
			row(summary, "mechanicalContract", "EXACT_SOURCE_AND_TARGET_BEFORE_FUNCTION,GUARDED_COMPOSITION_BEFORE_SETTLEMENT");
			row(summary, "applicabilityContract", "EACH_ADMISSION_DEPENDENCY_REQUIRED_AT_ACTUAL_VALUES");
			if (!dispatchControl.isEmpty())
			{
				row(summary, "sharedStockDispatch", AcademyStockDispatch072.CONTRACT, dispatchControl, "TARGET_SIGNATURE_AND_TOPOLOGY_WITNESS_EACH_PHASE",
					units.values().stream().filter(u -> u.work == Work.APPLICABILITY && AcademyStockDispatch072.covers(u.contract)).count());
			}
			row(summary, "policyContract", "NATIVE_PAIRED_UTILITY_AND_INDEPENDENT_FROZEN_POLICY_REQUIRED");
			if (contextualStockPolicy) { row(summary, STOCK_POLICY_FIELD, CONTEXTUAL_STOCK_POLICY); }
			if (stockRouter != AcademyStockRoleRouter072.Profile.NONE) { row(summary, AcademyStockRoleRouter072.FIELD, stockRouter.schema); }
			if (stockInterventions)
			{
				row(summary, AcademyStockRoleIntervention072.FIELD, AcademyStockRoleIntervention072.SCHEMA);
				final var extra = AcademyStockRoleIntervention072.budget(out.resolve("initial-units.tsv"), out.resolve(POLICY_RECOVERY));
				row(summary, "stockRoleAdditionalFitArms", extra.main(), extra.recovery(), "SAME_NATIVE_CONTROL_PER_MATCHED_BLOCK");
			}
			row(summary, POLICY_AGENDA_FIELD, POLICY_AGENDA);
			row(summary, "projectedPolicyDirection", PROJECTED_POLICY_DIRECTION);
			row(summary, POLICY_EQUIVALENCE_ROW);
			row(summary, "independentOriginalBlind", originalBlind.size());
			row(summary, "historicalDriverStatesRetained", historicalDrivers.size());
			row(summary, "historicalCandidatesExcludedFromResampling", nativeHistoryCandidates);
			row(summary, "previousInitialFitFramesRetained", nativeFit.size());
			row(summary, "issuedFixturesRetained", issuedFixtures.size());
			row(summary, "issuedIndependentFixturesExcludedFromNewOrders", issuedFixtures.values().stream().filter(i -> i.stage() != Stage.FIT).count());
			row(summary, "phaseAssignmentsRepaired", repairedPhases.size());
			row(summary, "uncoveredRequirementsBeforeAndAfterRepair", coverage.before(), uncovered.size());
			row(summary, "mechanicalRepresentativeContract", AcademyInitialRepresentative072.CONTRACT);
			row(summary, "mechanicalRepresentativeDeficitsBeforeAndAfter", coverage.residual().size(), afterMechanical.size());
			row(summary, "stockOpponentRepresentativeDeficitsBeforeAndAfter", afterMechanical.size(),
				counts.get("stockStartingHealthRequirementsBefore"));
			row(summary, "stockStartingHealthRepresentativeDeficitsBeforeAndAfter", counts.get("stockStartingHealthRequirementsBefore"),
				uncovered.size(), "RESERVED_REQUIRES_ACTUAL_NATIVE_OPENING");
			row(summary, "policyRepresentativeContract", AcademyInitialPolicyFixtures072.CONTRACT);
			row(summary, "policyRepresentativeDeficitsBeforeAndAfter", afterMechanical.size(), uncovered.size());
			row(summary, "phaseCoverageAfterSingleMovesAndPairedMoves", coverage.afterSingleMoves(), coverage.residual().size(), coverage.exchanges());
			for (var reason : deficitReasons.entrySet()) { row(summary, "remainingPhaseDeficit", reason.getKey(), reason.getValue()); }
			row(summary, "pvpDecisionFrames", pvpFrames.original());
			row(summary, "pvpRetiredFitFramesAndAdditionalReservations", pvpFrames.retiredFit(), pvpFrames.additionalFit());
			row(summary, "pvpConditionalRecoveryFrames", pvpFrames.conditionalRecovery(), "NO_ADDITIONAL_PRIMARY_ARMS");
			row(summary, "hypothesizedProofUnits", units.size());
			row(summary, "stockCompositionContract", AcademyMechanisticModel.DIRECT_COMPOSITION_SCHEMA);
			row(summary, "stockBasicLaunchCompositionContract", AcademyInitialEffectOutcome072.LAUNCH_COMPOSITION);
			row(summary, "stockAttackSourceOrderContract", AcademyInitialEffectOutcome072.SOURCE_ORDER,
				"ACTUAL_ATTACK_TYPE_AT_NATIVE_ENTRY", "PREPARATION_DISPATCH_TARGETS_AND_OUTCOMES_REMAIN_NATIVE");
			row(summary, "stockNumericStateContract", AcademyConditionalEffects072.SCHEMA);
			row(summary, "stockAcquiredExpertiseContract", AcademyMechanisticModel.ACQUIRED_EXPERTISE,
				"STOCK_CLASS_TREE_AND_PREPARED_OWNER_RANK");
			if (!numericStateProof.pin().isEmpty())
			{
				row(summary, "stockNumericStateProof", numericStateProof.pin(), String.join(",", new TreeSet<>(numericStateProof.handlers())));
			}
			if (!traitStateProof.pin().isEmpty())
			{
				row(summary, "stockPassiveTraitStateProof", AcademyConditionalEffects072.TRAIT_STATE, traitStateProof.pin(),
					String.join(",", new TreeSet<>(traitStateProof.handlers())), "CONDITIONAL_ON_ADMITTED_PASSIVE_CALLBACK");
			}
			if (!traitCalculatorProof.pin().isEmpty())
			{
				row(summary, "stockPassiveTraitCalculatorProof", AcademyConditionalEffects072.TRAIT_CALCULATOR_STATE, traitCalculatorProof.pin(),
					String.join(",", new TreeSet<>(traitCalculatorProof.handlers())), "CONDITIONAL_ON_ADMITTED_PASSIVE_CALLBACK");
			}
			if (!calculatorPayloadProof.pin().isEmpty())
			{
				row(summary, "stockCalculatorPayloadProof", AcademyConditionalEffects072.CALCULATOR_PAYLOAD, calculatorPayloadProof.pin(),
					String.join(",", new TreeSet<>(calculatorPayloadProof.handlers())), "STOCK_STAT_OUTPUT_ONLY_AFTER_NATIVE_ADMISSION");
			}
			if (!resourceCalculatorProof.pin().isEmpty())
			{
				row(summary, "stockResourceCalculatorProof", AcademyConditionalEffects072.RESOURCE_CALCULATOR_PAYLOAD, resourceCalculatorProof.pin(),
					String.join(",", new TreeSet<>(resourceCalculatorProof.handlers())), "STAT_PAYLOAD_AT_ACTUAL_RESOURCE_AFTER_NATIVE_ADMISSION");
				if (activeBuffResourceComposition())
				{
					row(summary, "stockResourceOwnerComposition", "ACADEMY_STOCK_BUFF_OWNER_QUERY_COMPOSITION/1",
						calculatorPayloadProof.pin(), resourceCalculatorProof.pin(), "SAME_NATIVE_FUNCTIONS_ON_THE_ADMITTED_OWNER");
				}
				if (resourceCalculatorProof.handlers().contains(AcademyInitialCalculatorWork072.LINKED_FACING_ATTACHMENT))
				{
					row(summary, "stockResourceLinkedComposition", "ACADEMY_STOCK_BUFF_LINKED_FACING_QUERY_COMPOSITION/1",
						resourceCalculatorProof.pin(), "FACING_QUERY_AND_NATIVE_SERVITOR_ATTACHMENT");
				}
			}
			if (!threatProof.isEmpty())
			{
				row(summary, "stockThreatLocalWriteProof", AcademyStockThreat072.SCHEMA, threatProof, "NATIVE_ADMISSION_AND_AI_DECISIONS_RETAINED");
			}
			if (!linkedThreatProof.isEmpty())
			{
				row(summary, "stockLinkedThreatProof", AcademyStockThreat072.LINKED_SCHEMA, linkedThreatProof,
					"NATIVE_LINKED_SOURCE_TARGET_OBSERVER_ADMISSION_RETAINED");
			}
			if (zoneAdmission != null)
			{
				row(summary, "stockArenaAdmissionProof", AcademyInitialZoneAdmission072.SCHEMA, zoneAdmission.evidence(),
					zoneAdmission.guard().authority(), "ORDINARY_OWNER_OR_ITEM_INITIAL_CAST_REFUSAL_ONLY");
			}
			if (!toggleProof.isEmpty())
			{
				row(summary, "stockToggleEntryProof", AcademyStockToggle072.SCHEMA, toggleProof,
					"ATTACHMENT_TICKS_AND_RESOURCES_REQUIRE_NATIVE_EVIDENCE");
			}
			if (!threatSourceProof.isEmpty())
			{
				row(summary, "stockThreatSourceProof", AcademyStockThreat072.SOURCE_SCHEMA, threatSourceProof,
					"NATIVE_SOURCE_TARGET_ADMISSION_OTHER_HATE_WRITERS_AND_AI_RETAINED");
			}
			if (!localTransitionPin.isEmpty())
			{
				row(summary, "stockLocalTransitionProof", AcademyStockLocalTransition072.SCHEMA, localTransitionPin,
					String.join(",", localTransitionKinds.stream().sorted().map(Enum::name).toList()),
					"NATIVE_PHASE_ADMISSION_AND_DEPENDENT_EFFECTS_RETAINED");
			}
			row(summary, "observedLawSampleAndAttemptLimit", AcademyInitialObservedLaw072.SAMPLE, AcademyAdaptivePlanner.discoveryAttemptLimit(),
				"FIXED_OUTPUT_SAMPLE_WITH_PREDECLARED_ALTERNATIVES");
			row(summary, "nativeEventRecovery", AcademyInitialEventLaw072.RECOVERY, "ONE_EXTRA_SEED_PER_PHASE_FIXTURE_WITHIN_ATTEMPT_LIMIT");
			row(summary, AcademyInitialObservedLaw072.AGENDA_FIELD, AcademyInitialObservedLaw072.WITNESSES_FIRST);
			row(summary, "stockSingleOperatorContract", AcademyMechanisticModel.SINGLE_OPERATOR_SCHEMA);
			row(summary, "driversWithStockComposition", stockCompositionDrivers);
			row(summary, "stockCompositionUnits", units.values().stream().filter(u -> u.work == Work.STOCK_COMPOSITION).count());
			row(summary, "stockEffectProgramContract", AcademyInitialComposition072.STOCK_PROGRAM);
			row(summary, "stockDeclaredOrderContract", AcademyInitialComposition072.DECLARED_ORDER, "PARENT_VISIT_ONLY");
			row(summary, "stockLifecycleOrderContract", AcademyInitialComposition072.LIFECYCLE_ORDER,
				"PARENT_ORDER_AFTER_NATIVE_PHASE_ENTRY", "NATIVE_INVOCATION_CONDITIONS_CHILDREN_AND_OUTCOMES_RETAINED");
			row(summary, "stockEffectProgramScope", "PRIMARY_UNREFLECTED_DECLARATION_AFTER_BOUND_RANK_ENTERS_STOCK_APPLY_EFFECTS",
				"GENERAL_FOR_NONPLAYABLE_SOURCE_ELSE_NATIVE_RECIPIENT_SCOPE", "NATIVE_TARGET_SELECTION_REQUIRED",
				"DISPATCH,ADMISSION,REFLECTION,EVASION,CONDITIONS,VALUES,REACTIONS_AND_TIMERS_REMAIN_SEPARATE");
			row(summary, "driversWithStockEffectProgram", stockProgramDrivers);
			row(summary, "stockEffectProgramUnits", units.values().stream().filter(u -> u.work == Work.STOCK_EFFECT_PROGRAM).count());
			final var stockSetup = units.values().stream().filter(unit -> unit.work == Work.STOCK_SETUP_INPUT).toList();
			row(summary, "stockSetupDeclarations", stockSetup.size(), stockSetup.stream().mapToLong(unit -> unit.members).sum(),
				AcademyInitialSetupInputs072.CONTRACT, "MEMBER_DISPATCH_REMAINS_REQUIRED");
			row(summary, "stockRollContract", AcademyInitialRoll072.VERSION);
			row(summary, "stockInstantRollContract", AcademyInitialRoll072.INSTANT_VERSION);
			row(summary, "stockRollMinimumPerPhase", AcademyInitialRoll072.PANEL);
			row(summary, "stockRollPlanningPowerAtProbabilityOneHalf", AcademyInitialRoll072.PLANNED_BALANCED_POWER,
				AcademyBasicCalibration072.balancedRollPower(AcademyInitialRoll072.PANEL));
			row(summary, "stockRollProspectiveDrivers", rollByDriver.size());
			row(summary, "stockInitialPreparationContract", INITIAL_PREPARATION);
			row(summary, "stockInitialPreparationEngineParent", execution.preparationParent());
			row(summary, "stockRollFamiliesAndFullyReserved", budget.rollBudget().panels(), budget.rollBudget().fullyReserved());
			row(summary, "stockRollSharedAndAddedOrders", budget.rollBudget().sharedOrders(), budget.rollBudget().addedOrders());
			row(summary, "stockRollDeficits", budget.rollBudget().missingSamples(),
				budget.rollBudget().missingStrata());
			row(summary, "mechanicalAdmissionPanelsReservedAcrossAllPhases", budget.mechanicalAdmissionPanels());
			row(summary, "nativeCompositionContract", AcademyInitialComposition072.VERSION);
			row(summary, "nativeCompositionPanelsReservedAcrossAllPhases", budget.compositionPanels());
			row(summary, "privateDispatchContract", AcademyInitialPrivateDispatch072.VERSION, AcademyInitialPrivateDispatch072.STOCK_GUARD);
			if (AcademyInitialInventory072.enabled())
			{
				row(summary, "privateInventorySettlement", AcademyInitialInventory072.SCHEMA, execution.environment(),
					"NO_PERSISTENT_INVENTORY_OR_COURSE_CREDIT");
			}
			row(summary, "privateExecutorPanelsReservedAcrossAllPhases", budget.privateExecutorPanels());
			row(summary, "unitsWithoutAnIsolatedExecutor", units.values().stream().filter(u -> u.work == Work.UNAVAILABLE_EXECUTOR).count());
			row(summary, "unavailableExecutorDriverReferences", units.values().stream().filter(u -> u.work == Work.UNAVAILABLE_EXECUTOR)
				.mapToLong(u -> u.members).sum());
			row(summary, "driversWithUnavailableExecutors", unavailableNativeDrivers.size());
			row(summary, "nativeDependenciesAwaitingExecutor", executorDependencies.size(),
				units.values().stream().filter(unit -> unit.work == Work.DEFERRED_BY_EXECUTOR).count(), "UNPRICED_UNQUALIFIED");
			row(summary, "plannedEligibleUnitsIfEachOrderSucceeds", budget.joint());
			row(summary, "plannedEligibleWithSeparateOrders", budget.separate());
			row(summary, "independentSeedReplicateJobsWithinSinglePhase", budget.repeats());
			row(summary, "missingPhaseMinimumJobs", budget.missing());
			row(summary, "missingNamedStratumWitnessSlots", budget.strata());
			row(summary, "policyRecoveryContract", POLICY_SHARED_RECOVERY, "FAILED_WITNESSES_DRAW_FROM_THE_EXISTING_PHASE_ALLOWANCE",
				"FIXED_SAMPLE_AND_PHASE_GATES");
			row(summary, "policyFrameScreen", POLICY_FRAME_SCREEN, "BEFORE_NATIVE_OPENING_NO_NATIVE_CREDIT");
			row(summary, "policyRosterStrata", POLICY_ROSTER_STRATA, "ORDINARY_PARTY_CONTEXTS",
				"EXACT_COUNTS_WITH_TACTICAL_BRANCHES_AND_BOUNDARIES", "INDEPENDENT_PHASE_GATES_REQUIRED");
			row(summary, "policyRecoveryArmsAndSceneSeconds", budget.policyRecovery().arms(), budget.policyRecovery().seconds());
			row(summary, "successfulPolicyArmsAndSceneSecondsAvoided", budget.successfulPolicySavings().arms(), budget.successfulPolicySavings().seconds());
			row(summary, "originalBlindFullCycleReserve", budget.originalBlind());
			row(summary, "historyFullCycleReserveExcludingOriginalBlind", budget.historyReserve());
			row(summary, "primaryOrdersWithStatusPreparation", budget.preparationExposedJobs());
			row(summary, "statusCastsBeforePrimaryOrders", budget.statusCasts());
			row(summary, "admissionReserveLinks", budget.reserveLinks());
			row(summary, "additionalAdmissionReserveJobsAndSceneSeconds", budget.additionalReserveJobs(), budget.additionalReserveSeconds());
			final long planned = budget.joint() + budget.originalBlind();
			row(summary, "conditionalInitialJobsBeforeOpenTerms", planned);
			row(summary, "conditionalInitialDaysAtHistoricalRate", planned * 100d / (24L * JOBS_PER_HOUR * UTILIZATION_PERCENT));
			row(summary, "conditionalWithMinimumFixtureDeficitAndFullHistoryReserve", planned + budget.missing() + budget.historyReserve());
			row(summary, "conditionalIfEveryMissingStratumNeedsANewJob", planned + budget.missing() + budget.historyReserve() + budget.strata());
			row(summary, "conditionalIncludingAllAdditionalAdmissionReserves",
				planned + budget.missing() + budget.historyReserve() + budget.strata() + budget.additionalReserveJobs());
			row(summary, "capacity14Days", 14L * 24 * JOBS_PER_HOUR * UTILIZATION_PERCENT / 100);
			row(summary, "rateAssumption", JOBS_PER_HOUR, UTILIZATION_PERCENT, "HISTORICAL_MIX_ONLY");
			row(summary, "requiredFurtherWork", "MISSING_FIXTURES,GUARD_PARITY,MECHANICAL_AND_POLICY_QUALIFICATION,REFUSALS,RETRIES,UNSUPPORTED_MODEL_INPUTS,UNAVAILABLE_EXECUTORS");
			row(summary, "resolvedNativeJobsRemoved", 0);
			row(summary, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(summary, "verifiedRows", 0);
			row(summary, "dependentDispatchCollection", Stage.QUALIFICATION, "--observe-admitted-qualification",
				"REPRODUCIBLE_DISPATCH_FIT", "NATIVE_OBSERVATION_ONLY");
			row(summary, "dependentDispatchCollection", Stage.BLIND, "--read-admitted-blind",
				"REPRODUCIBLE_DISPATCH_FIT_AND_QUALIFICATION", "REQUEST_ONLY_PENDING_DEPENDENT_LAW_GATE");
			for (var mode : Execution.values())
			{
				row(summary, "nativeJobsAndConfiguredSceneSeconds", mode, budget.scheduledByRoute().getOrDefault(mode, 0L),
					budget.recipeSecondsByRoute().getOrDefault(mode, 0L));
			}
			for (var stage : Stage.values())
			{
				row(summary, "nativePolicyWorkDeferredUntilCompletePanel", stage, budget.policyInputDeferred().getOrDefault(stage, 0L));
			}
			for (var stage : List.of(Stage.QUALIFICATION, Stage.BLIND))
			{
				row(summary, "nativePolicyPhaseRoute", stage, budget.executablePolicy().getOrDefault(stage, 0L),
					budget.openPolicy().getOrDefault(stage, 0L));
				row(summary, "nativeEffectPhaseRoute", stage, budget.executableEffect().getOrDefault(stage, 0L), AcademyInitialEffectOutcome072.SCHEMA);
				row(summary, "nativeMechanicalAdmissionPhaseRoute", stage, budget.reservedMechanicalAdmission().getOrDefault(stage, 0L),
					budget.reservedPrimitive().getOrDefault(stage, 0L));
				final long executable = budget.executableMechanical().getOrDefault(stage, 0L);
				row(summary, "nativeCompositionPhaseRoute", stage, budget.reservedComposition().getOrDefault(stage, 0L));
				row(summary, "nativePrivateExecutorPhaseRoute", stage, budget.reservedPrivateExecutor().getOrDefault(stage, 0L));
				row(summary, "nativeMechanicalPhaseRoute", stage, executable, budget.reservedPrimitive().getOrDefault(stage, 0L) - executable);
				final long dispatch = budget.contingentDispatch().getOrDefault(stage, 0L);
				row(summary, "nativeMechanicalCollectionRoute", stage, executable, dispatch,
					budget.reservedPrimitive().getOrDefault(stage, 0L) - executable - dispatch);
			}
			for (var entry : counts.entrySet()) { row(summary, "memberWork", entry.getKey(), entry.getValue()); }
			for (String file : FILES) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
	}

	private void member(BufferedWriter out, String[] fields) throws IOException
	{
		require(fields.length == DRIVER_COLUMNS.length, "catalogue driver record");
		final var objective = AcademyObjectivePlan.decode(fields[0]);
		final var lane = lanes.remove(objective.id());
		require(lane != null && objective.fixturePin().equals(fields[1]) && fields[1].equals(lane.fixture()), "unique same original fixture");
		final boolean discovery = fields[11].equals("NATIVE_DISCOVER_AND_QUALIFY");
		final var primary = programs.computeIfAbsent(fields[6], AcademyInitialCurriculum072::program);
		programs.computeIfAbsent(fields[7], AcademyInitialCurriculum072::program);
		if (discovery) { discoveries++; }
		else { comparisons++; }
		final var proof = new ArrayList<String>();
		final String route;
		if (blindPins.containsKey(objective.id()))
		{
			require(lane.work().equals("INDEPENDENT_BLIND") && objective.blindFixturePin().equals(blindPins.remove(objective.id())),
				"original blind kept with both fixtures");
			originalBlind.add(new String[] { objective.id(), fields[1], objective.blindFixturePin() });
			route = "ORIGINAL_BLIND";
		}
		else if (lane.work().equals("STOCK_COMPLETE"))
		{
			require(discovery, "stock opening cannot certify a decision");
			modelOnly++;
			route = "PINNED_STOCK_RULE";
		}
		else if (lane.work().equals("ACCEPTED_BOUNDARY"))
		{
			route = "ACCEPTED_BOUNDARY";
		}
		else
		{
			require(Set.of("EXACT_NATIVE", "SHARED_DISCOVERY", "COHORT_CANDIDATE", "PRESERVE_NATIVE_HISTORY").contains(lane.work()),
				"known frontier route");
			final var scene = scenes.get(fields[1]);
			require(scene != null, "exact scene for prospective work");
			if (historicalDrivers.contains(objective.id())) { nativeHistoryCandidates++; }
			final String refusal = openingZoneRefusals.getOrDefault(objective.id(), scene.initialRefusal());
			if (discovery && !refusal.isEmpty() && !lane.work().equals("PRESERVE_NATIVE_HISTORY")
				&& !historicalDrivers.contains(objective.id()) && !protectedFixtures.contains(fields[1]))
			{
				route = "STOCK_PREPARATION_REFUSAL";
				add(Work.STOCK_GUARD, refusal,
					new Probe(objective.id(), fields[1], stage(fields[1]), Execution.PRIMITIVE, List.of()), 0, proof);
				counts.merge("stockPreparationRefusal/" + refusal, 1, Integer::sum);
			}
			else
			{
				route = discovery ? "MECHANICAL_PROGRAM" : "TACTICAL_POLICY";
				if (discovery) { mechanical(objective, fields, primary, proof); }
				else { policy(objective, fields[12], proof); }
				policyEpisode(objective, scene, proof);
			}
		}
		counts.merge(objective.domain() + "/" + route, 1, Integer::sum);
		final var basic = route.equals("MECHANICAL_PROGRAM") ? stockBasic.get(objective.id()) : null;
		final var rules = basic == null ? primary.rules() : switch (basic)
		{
			case DUAL -> List.of(AcademyMechanisticModel.Rule.BASIC_FIRST_IMPACT, AcademyMechanisticModel.Rule.BASIC_FIXED_SWING);
			case RANGED -> List.of(AcademyMechanisticModel.Rule.BASIC_FIRST_IMPACT, AcademyMechanisticModel.Rule.OWNER_PROJECTILE_DEBIT);
			default -> List.of(AcademyMechanisticModel.Rule.BASIC_FIRST_IMPACT);
		};
		row(out, objective.id(), fields[1], lane.work(), route, rules, fields[6] + "," + fields[7], String.join(",", proof), "NONE");
	}

	private static RankProgram program(String key)
	{
		final int separator = key.indexOf(':');
		final int id = Integer.parseInt(key.substring(0, separator)), rank = Integer.parseInt(key.substring(separator + 1));
		final var skill = AcademyMechanisticModel.rank(id, rank);
		if (skill == null)
		{
			return new RankProgram(id == 0 ? "BASIC_OR_SCENE" : "EXACT_STOCK_RANK_UNAVAILABLE", List.of(), List.of(), List.of(), "-", null, false, null, "", "");
		}
		final var bindings = AcademyMechanics.bindings(skill);
		final var operators = bindings.stream().map(AcademyInitialCurriculum072::bindingKey).toList();
		final var target = dispatchKey(skill);
		final var rules = AcademyMechanisticModel.candidates(skill, bindings);
		final String direct = AcademyMechanisticModel.directComposition(skill, bindings, rules)
			.map(AcademyMechanisticModel.DirectComposition::contract).orElse("-");
		final var effectProgram = AcademyInitialComposition072.stockProgram(skill, bindings).orElse(null);
		final String declared = AcademyInitialComposition072.declaredOrder(skill, bindings);
		final String numeric = bindings.stream().filter(binding -> binding.ordinal() == 0).map(AcademyInitialCurriculum072::bindingKey)
			.filter(contract -> AcademyNumericImpactGate072.forecastable(skill, contract)).findFirst().orElse("");
		return new RankProgram(target, operators, bindings, rules, direct, AcademyInitialRoll072.supports(skill) ? skill : null,
			AcademyInitialComposition072.supports(skill, bindings), effectProgram,
			declared.isEmpty() && effectProgram == null ? AcademyInitialComposition072.lifecycleOrder(skill, bindings) : declared, numeric);
	}

	private static String dispatchKey(Skill skill)
	{
		return String.join("/", skill.getTargetType().name(), Boolean.toString(skill.isActive()),
			Boolean.toString(skill.hasCastPreconditions()), Boolean.toString(skill.hasItemCastPreconditions()));
	}

	static String bindingKey(AcademyMechanics.Binding binding)
	{
		return String.join("/", String.valueOf(binding.scope()), binding.handler(), binding.type().name(),
			binding.mechanism().name(), binding.execution().name());
	}

	static String compositionContract(Skill skill, List<AcademyMechanics.Binding> bindings)
	{
		return dispatchKey(skill) + "/" + String.join(">", bindings.stream().map(AcademyInitialCurriculum072::bindingKey).toList());
	}

	private void mechanical(Objective objective, String[] fields, RankProgram program, List<String> proof)
	{
		final var bindings = program.operators();
		final var scene = scenes.get(fields[1]);
		final var actualInputs = strata(objective);
		final var probe = new Probe(objective.id(), fields[1], issuedStage(fields[1], stage(fields[1])), Execution.PRIMITIVE, actualInputs);
		final var boundary = privateBoundaries.get(objective.id());
		if (boundary != null && !boundary.stockRefusal().isEmpty())
		{
			add(Work.STOCK_GUARD, boundary.stockRefusal(), probe.within(List.of()), 0, proof);
			counts.merge("stockTargetRefusals/" + boundary.stockRefusal(), 1, Integer::sum);
			return;
		}
		final var route = boundary == null ? null : boundary.route();
		final var basic = stockBasic.get(objective.id());
		final boolean privateDispatch = route != null && route.needsDispatchWitness();
		final int minimum = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT);
		final var operations = new TreeSet<String>();
		operations.addAll(bindings);
		if (operations.isEmpty())
		{
			operations.add(basic == null ? program.route() + "/" + fields[5] + "/" + scene.encounter()
				: AcademyInitialEffectOutcome072.DIRECT_CONTRACT);
			if (stockBasicWithNativeSecondary.contains(objective.id()))
			{
				operations.add(program.route() + "/" + fields[5] + "/" + scene.encounter());
				counts.merge("stockBasicNativeSecondary", 1, Integer::sum);
			}
		}
		final var unavailable = new HashSet<String>();
		final var scoped = new HashSet<String>();
		final var inactive = new HashSet<String>();
		for (int i = 0; i < bindings.size(); i++)
		{
			final var binding = program.bindings().get(i);
			if (route != null && route.binding.equals(binding.handler())) { scoped.add(bindings.get(i)); }
			else if (route != null && route.inactiveBinding.equals(binding.handler())) { inactive.add(bindings.get(i)); }
			else if (!binding.researchable()) { unavailable.add(bindings.get(i)); }
		}
		if (program.route().equals("EXACT_STOCK_RANK_UNAVAILABLE")) { unavailable.addAll(operations); }
		if (!unavailable.isEmpty()) { unavailableNativeDrivers.put(objective.id(), new TreeSet<>()); }
		final var lawFeatures = new ArrayList<>(actualInputs);
		scene.strata().stream().filter(feature -> feature.startsWith("opponentLevel=") || feature.startsWith("paperdoll=")
			|| feature.startsWith("status=") || feature.startsWith("shot=")).forEach(lawFeatures::add);
		if (basic != null)
		{
			lawFeatures.add("launchRoute=" + basic.name());
			if (scene.executor().equals("SUPPORT_GRANT")) { lawFeatures.add("launchPreparation=SUPPORT_GRANT"); }
		}
		final var lawProbe = probe.within(List.copyOf(lawFeatures));
		AcademyInitialSceneOutcome072 delegatedScene = null;
		for (String operation : operations)
		{
			if (operation.startsWith("BASIC_OR_SCENE/"))
			{
				final var attack = stockAttackPrograms.get(objective.id());
				final var residual = AcademyInitialEffectOutcome072.Residual.select(attack == null ? null : attack.source(),
					stockBasicWithNativeSecondary.contains(objective.id()));
				if (residual != null)
				{
					add(Work.MECHANICAL_LAW, residual.contract, lawProbe, minimum, proof);
					counts.merge("nativeBasicResidual/" + residual, 1, Integer::sum);
					continue;
				}
			}
			if (inactive.contains(operation))
			{
				add(Work.STOCK_GUARD, AcademyInitialPrivateDispatch072.STOCK_GUARD + "/" + route.name() + "/" + operation,
					probe.within(List.of()), 0, proof);
				continue;
			}
			final boolean blocked = unavailable.contains(operation);
			if (!blocked && route == null && operation.equals("null/Intrinsic/NONE/STAT/ACQUIRED_PASSIVE")
				&& scene.ordinaryCallbackTrace() && fields[5].equals("ACTION") && AcademyInitialComposition072.ordinarySource(objective)
				&& objective.professions().size() == 1 && objective.level() == objective.lastLevel()
				&& AcademyMechanisticModel.preparedExpertise(PlayerClass.getPlayerClass(objective.professions().getFirst()),
					objective.level(), AcademyMechanisticModel.rank(objective.first(), objective.firstRank())).isPresent())
			{
				add(Work.STOCK_NUMERIC_STATE, AcademyMechanisticModel.ACQUIRED_EXPERTISE, probe.within(List.of()), 0, proof);
				counts.merge("stockAcquiredExpertise", 1, Integer::sum);
				continue;
			}
			final var local = stockLocal.get(objective.id());
			if (!blocked && route == null && local != null && local.matches(operation))
			{
				add(Work.STOCK_NUMERIC_STATE, local.contract, probe.within(List.of()), 0, proof);
				counts.merge("stockLocalTransitionObligations/" + local.name(), 1, Integer::sum);
				// Meal speed and hunger observations still need the native panel.
				if (local != AcademyStockLocalTransition072.Kind.PET_FEED) { continue; }
			}
			if (!blocked && !unavailableNativeDrivers.containsKey(objective.id()))
			{
				final var nativeScene = AcademyInitialSceneOutcome072.bind(objective, operation, boundary,
					scene.executor(), scene.opening(), local == AcademyStockLocalTransition072.Kind.PET_FEED);
				if (nativeScene != null)
				{
					add(Work.MECHANICAL_LAW, nativeScene.contract, lawProbe, minimum, proof);
					if (bindings.isEmpty() && operations.size() == 1 && program.route().equals("BASIC_OR_SCENE"))
					{ delegatedScene = nativeScene; }
					if (nativeScene == AcademyInitialSceneOutcome072.RAID_RECOVERY)
					{
						add(Work.STOCK_NUMERIC_STATE, AcademyInitialSceneOutcome072.RECOVERY_STATE, probe.within(List.of()), 0, proof);
					}
					counts.merge("nativeSceneOutcome/" + nativeScene, 1, Integer::sum);
					continue;
				}
			}
			final var npcRank = scene.npcThreatRank();
			if (!blocked && route == null && AcademyStockThreat072.intrinsic(operation) && npcRank != null
				&& npcRank.getId() == objective.first() && npcRank.getLevel() == objective.firstRank()
				&& AcademyInitialComposition072.ordinarySource(objective))
			{
				add(Work.STOCK_NUMERIC_STATE, AcademyStockThreat072.NPC_LOCAL, probe.within(List.of()), 0, proof);
				counts.merge("stockThreatNpcSourceObligations", 1, Integer::sum);
				continue;
			}
			if (!blocked && AcademyStockThreat072.intrinsic(operation) && scene.admittedThreatDomain()
				&& fields[5].equals("ACTION") && AcademyInitialComposition072.ordinarySource(objective))
			{
				add(Work.STOCK_NUMERIC_STATE, AcademyStockThreat072.SCHEMA + "/AFTER_NATIVE_TARGET_OR_OBSERVER_ADMISSION",
					probe.within(List.of()), 0, proof);
				counts.merge("stockThreatLocalWriteObligations", 1, Integer::sum);
				continue;
			}
			if (!blocked && route == null && !toggleProof.isEmpty() && AcademyStockToggle072.intrinsic(operation)
				&& scene.ordinaryCallbackTrace() && fields[5].equals("ACTION") && AcademyInitialComposition072.ordinarySource(objective)
				&& AcademyStockToggle072.supports(AcademyMechanisticModel.rank(objective.first(), objective.firstRank())))
			{
				add(Work.STOCK_NUMERIC_STATE, AcademyStockToggle072.CONDITIONAL_STATE, probe.within(List.of()), 0, proof);
				counts.merge("stockToggleEntryObligations", 1, Integer::sum);
				continue;
			}
			if (!blocked && route == null && !linkedThreatProof.isEmpty() && AcademyStockThreat072.intrinsic(operation)
				&& scene.admittedThreatDomain() && fields[5].equals("LINKED")
				&& AcademyStockDispatch072.provider(objective) == AcademyStockDispatch072.Provider.SUMMON
				&& AcademyStockDispatch072.supports(AcademyMechanisticModel.rank(objective.first(), objective.firstRank())))
			{
				add(Work.STOCK_NUMERIC_STATE, AcademyStockThreat072.LINKED_LOCAL, probe.within(List.of()), 0, proof);
				counts.merge("stockThreatLinkedSourceObligations", 1, Integer::sum);
				continue;
			}
			if (!blocked && scoped.contains(operation))
			{
				if (route == AcademyInitialPrivateDispatch072.Route.STOCK_WEAPON_CONVERSION
					|| route == AcademyInitialPrivateDispatch072.Route.STOCK_EMPTY_CORPSE_CLAIM)
				{
					add(Work.STOCK_NUMERIC_STATE, AcademyInitialInventory072.SCHEMA + "/" + route + "/AFTER_NATIVE_ADMISSION",
						probe.within(List.of()), 0, proof);
					continue;
				}
				final String stock = AcademyInitialEventLaw072.exactState(boundary, operation);
				if (!stock.isEmpty())
				{
					add(Work.STOCK_NUMERIC_STATE, stock, probe.within(List.of()), 0, proof);
					counts.merge("nativeEventStockState/" + stock, 1, Integer::sum);
					continue;
				}
				final var event = AcademyInitialEventLaw072.bind(boundary, operation, scene.encounter());
				if (event != null)
				{
					add(Work.MECHANICAL_LAW, event.contract, lawProbe, minimum, proof);
					counts.merge("nativeEventOutcome/" + event.name(), 1, Integer::sum);
					continue;
				}
			}
			final String raw = scoped.contains(operation) ? boundary.contract() + "/" + operation : operation;
			final boolean numeric = AcademyNumericImpactGate072.supports(raw);
			final boolean admittedForecast = numeric && raw.equals(program.numericFirstImpact()) && scene.ordinaryCallbackTrace()
				&& fields[5].equals("ACTION") && AcademyInitialComposition072.ordinarySource(objective);
			final String contract = numeric && !admittedForecast ? AcademyInitialObservedLaw072.nativeDamage(raw) : raw;
			if (admittedForecast) { counts.merge("stockDamageForecastInputs", 1, Integer::sum); }
			else if (numeric) { counts.merge("nativeDamageTransitionInputs", 1, Integer::sum); }
			if (!blocked && !unavailableNativeDrivers.containsKey(objective.id()) && AcademyInitialObservedLaw072.supports(contract))
			{
				final var operator = contract.split("/", -1);
				final String scope = operator[operator.length - 5];
				final String calculatorFamily = scope.equals("null") ? "" : AcademyConditionalEffects072.calculatorFamily(
					EffectScope.valueOf(scope), operator[operator.length - 4]);
				final boolean useStockCalculator = calculatorPayloadProof.handlers().contains(calculatorFamily);
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				final var shapes = observedShapes.computeIfAbsent(fields[6], unused -> new HashMap<>()).computeIfAbsent(contract, unused ->
				{
					final var resources = java.util.EnumSet.noneOf(AcademyPassiveStats.Resource.class);
					if (scope.equals("PASSIVE"))
					{
						for (var resource : AcademyPassiveStats.Resource.values())
						{
							if (resourceCalculatorProof.handlers().contains(calculatorFamily + "/" + resource)) { resources.add(resource); }
						}
					}
					return AcademyInitialObservedLaw072.slots(contract, rank, program.bindings(), useStockCalculator, resources);
				});
				if (shapes.isEmpty()) { throw new IllegalStateException("stock shape for " + fields[6] + " " + contract); }
				for (var slot : shapes.values().stream().sorted(Comparator.comparing(AcademyInitialObservedLaw072.Slot::shape)).toList())
				{
					if (slot.scope() == EffectScope.PASSIVE && objective.selector().isEmpty()
						&& (traitStateProof.handlers().contains(slot.handler()) || traitCalculatorProof.handlers().contains(slot.handler())))
					{
						final var callback = AcademyConditionalEffects072.passiveTraitCallback(
							AcademyMechanisticModel.rank(objective.first(), objective.firstRank()), slot.scope(), slot.inScope());
						final boolean privatePlayer = scene.ordinaryCallbackTrace() && fields[5].equals("ACTION")
							&& AcademyInitialComposition072.ordinarySource(objective);
						if (callback.isPresent() && (callback.get().calculator() ? privatePlayer && traitCalculatorProof.handlers().contains(slot.handler())
							: traitStateProof.handlers().contains(slot.handler())))
						{
							add(Work.STOCK_NUMERIC_STATE, callback.get().contract(), probe.within(List.of()), 0, proof);
							counts.merge("stockPassiveTraitStateObligations/" + slot.handler()
								+ (callback.get().calculator() ? "/CALCULATOR" : "/TRAIT"), 1, Integer::sum);
							continue;
						}
					}
					if (!slot.selfTransition().isEmpty() && numericStateProof.handlers().contains(slot.handler())
						&& scene.ordinaryCallbackTrace() && fields[5].equals("ACTION")
						&& AcademyInitialComposition072.ordinarySource(objective))
					{
						add(Work.STOCK_NUMERIC_STATE, slot.selfTransition(), probe.within(List.of()), 0, proof);
						counts.merge("stockNumericStateObligations", 1, Integer::sum);
						continue;
					}
					var calculator = slot.stockCalculator();
					if (calculator == null && route == null && slot.scope() != null && slot.scope() != EffectScope.PASSIVE
						&& scene.ordinaryCallbackTrace() && fields[5].equals("ACTION") && AcademyInitialComposition072.ordinarySource(objective))
					{
						calculator = AcademyConditionalEffects072.calculatorCallback(rank, slot.scope(), slot.inScope(), true)
							.filter(callback -> callback.resources().size() == 1 && (AcademyConditionalEffects072.ownerResourceScope(rank, slot.scope())
								? qualifiedOwnerResourceQuery(calculatorFamily, callback.resources().iterator().next())
								: AcademyConditionalEffects072.linkedFacingScope(rank, slot.scope()) && slot.handler().equals("Buff")
									&& callback.resources().contains(AcademyPassiveStats.Resource.FACING)
									&& resourceCalculatorProof.handlers().contains(AcademyInitialCalculatorWork072.LINKED_FACING_ATTACHMENT)))
							.orElse(null);
					}
					if (calculator != null)
					{
						add(Work.STOCK_NUMERIC_STATE, calculator.contract(), probe.within(List.of()), 0, proof);
						counts.merge("stockCalculatorPayloadObligations/" + slot.scope() + "/" + slot.handler(), 1, Integer::sum);
						if (slot.scope() == EffectScope.PASSIVE && rank.getAbnormalTime() <= 0 && objective.selector().isEmpty()
							&& !rank.getEffects(slot.scope()).get(slot.inScope()).hasAttachCondition())
						{
							// No tick, flag or mutable callback state. The acquired rank and native attachment
							// keep their own admission and composition obligations.
							counts.merge("stockPassiveCalculatorWithoutResidual", 1, Integer::sum);
							continue;
						}
					}
					final boolean resource = calculator != null && !calculator.resources().isEmpty();
					final String shaped = slot.scope() == null ? AcademyInitialObservedLaw072.bindIntrinsic(contract, slot.shape())
						: resource ? AcademyInitialObservedLaw072.bindResourceCalculatorResidual(contract, slot.shape())
						: useStockCalculator ? AcademyInitialObservedLaw072.bindCalculatorResidual(contract, slot.shape())
						: AcademyInitialObservedLaw072.bind(contract, slot.shape());
					add(Work.MECHANICAL_LAW, shaped, lawProbe, minimum, proof);
					if (calculator == null)
					{
						final var stats = units.get(Work.MECHANICAL_LAW + "\n" + shaped).statDomains;
						for (String stat : slot.stats()) { stats.computeIfAbsent(stat, unused -> new TreeSet<>()).addAll(lawFeatures); }
					}
				}
			}
			else { add(blocked ? Work.UNAVAILABLE_EXECUTOR : Work.MECHANICAL_LAW, contract, lawProbe, blocked ? 0 : minimum, proof); }
		}
		if (privateDispatch)
		{
			final var routeFeatures = new ArrayList<>(lawFeatures);
			routeFeatures.add("encounter=" + scene.encounter());
			add(Work.PRIVATE_EXECUTOR, boundary.contract(), probe.within(List.copyOf(routeFeatures)), PARITY_FIXTURES, proof);
			counts.merge("privateExecutor/" + boundary.family(), 1, Integer::sum);
		}
		if (program.rollRank() != null && (scene.ordinaryCast() || route == AcademyInitialPrivateDispatch072.Route.STOCK_SPOIL)
			&& route != AcademyInitialPrivateDispatch072.Route.STOCK_SPOIL_NO_MONSTER && fields[5].equals("ACTION")
			&& objective.itemId() == 0 && objective.linkedSource().isEmpty())
		{
			final String family = AcademyInitialRoll072.family(objective, program.rollRank());
			final String roll = add(Work.STOCK_ROLL, family, lawProbe, AcademyInitialRoll072.PANEL, proof);
			if (!unavailableNativeDrivers.containsKey(objective.id())) { rollByDriver.put(objective.id(), roll); }
		}
		// The admitted dispatch composes ordered handlers. Setup, targeting and legality are separate proof inputs.
		final String target = program.route();
		final var topology = actualInputs.stream().filter(f -> f.startsWith("participation=") || f.startsWith("opponents=")).toList();
		final var guardProbe = probe.within(topology);
		final var attackProgram = stockAttackPrograms.get(objective.id());
		if (basic != null)
		{
			counts.merge("stockBasicLaunch/" + objective.domain() + "/" + basic.name(), 1, Integer::sum);
			stockCompositionDrivers++;
			add(Work.STOCK_COMPOSITION, AcademyInitialEffectOutcome072.launchComposition(basic), probe.within(List.of()), 0, proof);
		}
		else if (attackProgram != null)
		{
			stockCompositionDrivers++;
			counts.merge("stockAttackSourceOrder/" + attackProgram.source(), 1, Integer::sum);
			add(Work.STOCK_COMPOSITION, attackProgram.source().contract(), probe.within(List.of()), 0, proof);
		}
		else if (!program.directComposition().equals("-") && scene.ordinaryCast() && fields[5].equals("ACTION")
			&& objective.itemId() == 0 && objective.linkedSource().isEmpty())
		{
			stockCompositionDrivers++;
			add(Work.STOCK_COMPOSITION, program.directComposition(), probe.within(List.of()), 0, proof);
		}
		else if (route == null && program.effectProgram() != null && unavailable.isEmpty() && objective.selector().isEmpty())
		{
			// The source's admission remains native. Once it enters Skill.applyEffects at this rank,
			// the stock scopes determine the conditional declaration and callback order.
			stockProgramDrivers++;
			add(Work.STOCK_EFFECT_PROGRAM, program.effectProgram().contract(), probe.within(List.of()), 0, proof);
		}
		else if (unavailable.isEmpty() && objective.selector().isEmpty() && !program.declaredOrder().isEmpty()
			&& (route == null || program.declaredOrder().startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER + "/")))
		{
			add(Work.STOCK_COMPOSITION, program.declaredOrder(), probe.within(List.of()), 0, proof);
			counts.merge("stockDeclaredParentOrder", 1, Integer::sum);
		}
		else if (delegatedScene != null)
		{
			add(Work.STOCK_COMPOSITION, delegatedScene.parentDelegation(), probe.within(List.of()), 0, proof);
			counts.merge("nativeSceneParentDelegation", 1, Integer::sum);
		}
		else if (route == null || program.bindings().stream().anyMatch(b -> !b.handler().equals(route.binding)
			&& !b.handler().equals(route.inactiveBinding) && !b.handler().equals("EffectPoint")))
		{
			final String composition = basic == null ? String.join(">", operationsInOrder(bindings, operations))
				: program.route() + "/" + fields[5] + "/" + scene.encounter();
			add(Work.COMPOSITION, target + "/" + composition,
				guardProbe, PARITY_FIXTURES, proof);
			if (program.nativeComposition() && scene.ordinaryCallbackTrace() && fields[5].equals("ACTION")
				&& AcademyInitialComposition072.ordinarySource(objective)) { traceableCompositionDrivers.add(objective.id()); }
		}
		final String executor = privateDispatch ? "PRIVATE/" + boundary.family() : scene.executor();
		if (AcademyScenario066.requiresRecipientStatus(program.bindings())) { recipientStatusFixtures.add(probe.fixture()); }
		bindDispatch(objective, fields[5], target, executor, guardProbe, proof);
		final var setup = scene.strata().stream().filter(f -> !f.startsWith("opponentLevel=")).toList();
		// Facts from the exact recipe constrain a model input. The member's dispatch
		// and outcome still have their own proofs on the actual admitted actors.
		for (String condition : setup)
		{
			add(Work.STOCK_SETUP_INPUT, "setup/" + objective.domain() + "/" + condition, probe.within(List.of()), 0, proof);
		}
	}

	private boolean activeBuffResourceComposition()
	{
		return calculatorPayloadProof.handlers().contains("Buff/ACTIVE") && resourceCalculatorProof.handlers().contains("Buff/ACTIVE/FACING");
	}

	/** BuffInfo installs the same stock functions for passive and active Buff. Their query predicates run on the same owner state. */
	private boolean qualifiedOwnerResourceQuery(String family, AcademyPassiveStats.Resource resource)
	{
		return resourceCalculatorProof.handlers().contains(family + "/" + resource)
			|| family.equals("Buff/ACTIVE") && activeBuffResourceComposition()
				&& resourceCalculatorProof.handlers().contains("Buff/PASSIVE/" + resource);
	}

	private void bindDispatch(Objective objective, String source, String target, String executor, Probe probe, List<String> proof)
	{
		final String contract = "dispatch/" + objective.domain() + "/" + source + "/" + target + "/executor/" + executor;
		final var provider = factoredDispatchCandidates.contains(contract) ? AcademyStockDispatch072.provider(objective) : null;
		if (provider != null && source.equals(provider.source)
			&& AcademyStockDispatch072.supports(AcademyMechanisticModel.rank(objective.first(), objective.firstRank())))
		{
			final var witnesses = new ArrayList<>(probe.strata());
			witnesses.add("targetAndConditions=" + target);
			dispatchByDriver.put(objective.id(), add(Work.APPLICABILITY, provider.contract(objective.domain()),
				probe.within(List.copyOf(witnesses)), PARITY_FIXTURES, proof));
			return;
		}
		dispatchByDriver.put(objective.id(), add(Work.APPLICABILITY, contract, probe, PARITY_FIXTURES, proof));
	}

	private static Iterable<String> operationsInOrder(List<String> bindings, Set<String> fallback)
	{
		return bindings.isEmpty() ? fallback : bindings;
	}

	private static List<String> strata(Objective objective)
	{
		final var values = new ArrayList<String>();
		values.add("environment=" + objective.domain());
		values.add("participation=" + (objective.leftSize() == 1 ? "SOLO" : "PARTY"));
		values.add("opponents=" + (objective.rightSize() == 1 ? "SINGLE" : "MULTIPLE"));
		values.add("levelBand=" + objective.level() / 20);
		values.add("distanceBand=" + (objective.distance() <= 50 ? "CONTACT" : objective.distance() <= 400 ? "NEAR" : "FAR"));
		values.add("weapon=" + objective.weaponFamily());
		return values;
	}

	static List<String> policyRosterStrata(char domain, int allies, int opponents, String layout)
	{
		if (allies == 1 || domain != 'o' && domain != 'p') { return List.of("layout=" + layout); }
		// The stock role search uses the actual roster. Cover exact counts on both sides across
		// the single-opponent/pressure and sole-partner/multiple-partners cases.
		final var features = new ArrayList<String>();
		features.add("partySizeByOpposition=" + allies + "/" + (opponents == 1 ? "SINGLE" : "MULTIPLE"));
		features.add("opponentCountByPartners=" + opponents + "/" + (allies == 2 ? "ONE" : "MULTIPLE"));
		if (domain == 'p')
		{
			final int balance = Integer.compare(allies, opponents);
			features.add("pvpNumericalBalance=" + (balance < 0 ? "OUTNUMBERED" : balance == 0 ? "EVEN" : "ADVANTAGE"));
		}
		// Native witnesses at both joint boundaries challenge the parameterized coverage.
		if ((allies == 2 || allies == 9) && (opponents == 1 || opponents == 9))
		{ features.add("rosterBoundary=" + allies + "x" + opponents); }
		return List.copyOf(features);
	}

	private void policyEpisode(Objective objective, Scene scene, List<String> proof)
	{
		if (scene.policyContext().isEmpty() || !AcademyNativeEpisode.stockPolicyContextSource(objective)) { return; }
		if (scene.equivalentStockRole())
		{
			add(Work.STOCK_GUARD, AcademyNativeEpisode.STOCK_ROLE_EQUIVALENCE,
				new Probe(objective.id(), objective.fixturePin(), stage(objective.fixturePin()), Execution.POLICY_EPISODE, List.of()), 0, proof);
			counts.merge("stockRoleEquivalence/" + scene.policyContext(), 1, Integer::sum);
			return;
		}
		final var features = new ArrayList<>(strata(objective));
		features.addAll(scene.strata());
		features.addAll(policyRosterStrata(objective.domain(), objective.leftSize(), objective.rightSize(), objective.leftSize() + "x" + objective.rightSize()));
		final String contract = "STOCK_POLICY/" + scene.policyContext() + "/" + (objective.leftSize() == 1 ? "SOLO" : "PARTY");
		final var probe = new Probe(objective.id(), objective.fixturePin(), issuedStage(objective.fixturePin(), stage(objective.fixturePin())),
			Execution.POLICY_EPISODE, List.copyOf(features));
		add(Work.POLICY, contract, probe, AcademyAdaptivePlanner.eligibleJobsPerStage(Product.GROUP) / probe.arms(), proof);
	}

	private void policy(Objective objective, String diagnostic, List<String> proof) throws IOException
	{
		final var parts = diagnostic.split("/", 3);
		require(parts.length == 3 && parts[0].equals(Character.toString(objective.domain())), "tactical scope descriptor");
		final var strata = new ArrayList<>(strata(objective));
		strata.addAll(scenes.get(objective.fixturePin()).strata());
		if (objective.product() == Product.GROUP && AcademyTacticalProjection.projectableOpening(objective))
		{ strata.addAll(policyRosterStrata(objective.domain(), objective.leftSize(), objective.rightSize(), parts[1])); }
		else { strata.add("layout=" + parts[1]); }
		final boolean paired = objective.product() != Product.EFFECT;
		final var probe = new Probe(objective.id(), objective.fixturePin(), issuedStage(objective.fixturePin(), stage(objective.fixturePin())),
			paired ? Execution.COMPARISON : Execution.EFFECT_OBSERVATION, List.copyOf(strata));
		add(Work.POLICY, parts[0] + "/" + parts[2], probe,
			AcademyAdaptivePlanner.eligibleJobsPerStage(objective.product()) / probe.arms(), proof);
	}

	private String add(Work work, String contract, Probe probe, int minimum, List<String> proof)
	{
		final boolean nativeOrders = work.needsNativeOrders();
		final var unavailable = unavailableNativeDrivers.get(probe.id());
		if (nativeOrders && unavailable != null)
		{
			// A missing executor holds these obligations open without reserving a phase on an impossible input.
			final Work deferred = Work.DEFERRED_BY_EXECUTOR;
			final String requested = work + "/" + contract;
			final var unit = units.computeIfAbsent(deferred + "\n" + requested, unused -> new Unit(deferred, requested, 0, 0));
			unit.include(probe, true);
			executorDependencies.add(new ExecutorDependency(probe, work, contract, minimum, unit.id));
			proof.add(unit.id);
			return unit.id;
		}
		final var unit = units.computeIfAbsent(work + "\n" + contract, unused -> new Unit(work, contract, minimum, nativeOrders ? probe.arms() : 0));
		final boolean withheld = protectedFixtures.contains(probe.fixture()) || historicalDrivers.contains(probe.id())
			|| issuedFixtures.containsKey(probe.fixture()) && !reusableFixture(probe);
		unit.include(probe, !nativeOrders || withheld);
		if (work == Work.UNAVAILABLE_EXECUTOR) { unavailable.add(unit.id); }
		if (opponentRepresentativeWork(work) && withheld)
		{
			withheldOpponentTemplates.computeIfAbsent(unit, unused -> new ArrayList<>()).add(probe);
		}
		proof.add(unit.id);
		return unit.id;
	}

	private void writeExecutorDependencies() throws IOException
	{
		try (var out = writer(this.out.resolve(EXECUTOR_DEPENDENCIES)))
		{
			row(out, "driver", "fixture", "originalStage", "deferredUnit", "work", "contract", "minimumPerPhase", "armsPerScene",
				"strata", "requiresExecutorUnits");
			for (var edge : executorDependencies)
			{
				final var probe = edge.probe();
				final var roots = unavailableNativeDrivers.get(probe.id());
				require(roots != null && !roots.isEmpty(), "a deferred obligation retains its exact unavailable executor");
				row(out, probe.id(), probe.fixture(), probe.stage(), edge.deferredUnit(), edge.work(), edge.contract(), edge.minimum(), probe.arms(),
					String.join(",", probe.strata()), String.join(",", roots));
			}
		}
	}

	private PvpPanel pvp(Path source, Path programme) throws IOException
	{
		int frames = 0;
		final var layouts = new HashSet<String>();
		final var distinctFrames = new HashSet<String>();
		final var compositions = new HashMap<String, Stage>();
		final var retired = new ArrayList<AcademyPvpDecisionPlan.Trial>();
		final var primary = new ArrayList<AcademyPvpDecisionPlan.Trial>();
		try (var in = reader(source); var out = writer(this.out.resolve("pvp-frames.tsv"));
			var reserveLog = writer(this.out.resolve(PVP_FIT_RESERVES)))
		{
			require(AcademyPvpDecisionPlan.SCHEMA.equals(in.readLine()) && ("index\t" + index).equals(in.readLine()), "pinned PvP panel source");
			row(out, "driver", "fixture", "stage", "actorSource", "opponentSource", "opponentComposition", "fixtureJob");
			for (String line; (line = in.readLine()) != null;)
			{
				if (!line.startsWith("trial\t")) { continue; }
				final var fields = line.split("\t", 10);
				require(fields.length == 10, "pvp sealed frame columns");
				final var objective = AcademyObjectivePlan.decode(fields[6]);
				final var stage = fields[2].equals("BLIND_RESERVED") ? Stage.BLIND : Stage.valueOf(fields[2]);
				require(stage == issuedStage(objective.fixturePin(), stage), "preassigned PvP fixture stays in its original stage");
				final var recipe = Job.decode(fields[9]).recipe();
				require(Job.fixturePin(recipe).equals(objective.fixturePin()) && objective.domain() == 'p' && !recipe.holdout()
					&& layouts.add(stage + "/" + fields[1]) && distinctFrames.add(objective.fixturePin()), "unique independent PvP frame");
				final var previous = compositions.putIfAbsent(fields[5], stage);
				require(previous == null || previous == stage, "opponent roster never reused across phases");
				final var probe = bindPvp(fields[1], objective, stage, recipe);
				final var partition = stage == Stage.BLIND ? AcademyPvpDecisionPlan.Stage.BLIND_RESERVED : AcademyPvpDecisionPlan.Stage.valueOf(stage.name());
				final var trial = new AcademyPvpDecisionPlan.Trial(fields[1], partition,
					fields[3], fields[4], fields[5], objective, recipe);
				if (stage == Stage.FIT && !units.get(pvpUnit(objective)).pool.containsKey(probe.fixture()))
				{
					retired.add(trial);
				}
				else { primary.add(trial); }
				row(out, objective.id(), probe.fixture(), stage, fields[3], fields[4], fields[5], fields[9]);
				frames++;
			}
			require(frames == 81 * Stage.values().length, "all directed PvP layouts");
			row(reserveLog, "layout", "retiredDriver", "reservedDriver", "opponentSource", "opponentComposition", "status");
			final var reserves = AcademyPvpDecisionPlan.fitReserves(programme, index, retired, compositions.keySet(), (prior, candidate) ->
			{
				final String fixture = candidate.objective().fixturePin();
				final var scope = units.get(pvpUnit(prior.objective())).scope;
				return !protectedFixtures.contains(fixture) && !fixedPhaseFixtures.contains(fixture)
					&& !scenes.containsKey(fixture) && scope.containsAll(strata(candidate.objective()))
					&& scope.containsAll(scene(candidate.fixture()).strata());
			});
			for (var original : retired)
			{
				final var replacement = reserves.get(original.objective().fixturePin());
				if (replacement == null)
				{
					row(reserveLog, original.layout(), original.objective().id(), "-", "-", "-", "NO_ELIGIBLE_FIT_RESERVE");
					continue;
				}
				final var probe = bindPvp(replacement.layout(), replacement.objective(), Stage.FIT, replacement.fixture());
				require(units.get(pvpUnit(replacement.objective())).pool.containsKey(probe.fixture()), "new FIT fixture is eligible");
				require(compositions.putIfAbsent(replacement.composition(), Stage.FIT) == null, "the replacement uses a new opponent composition");
				primary.add(replacement);
				row(out, probe.id(), probe.fixture(), Stage.FIT, replacement.actorSource(), replacement.opponentSource(), replacement.composition(),
					new Job(0, 0, 0, false, replacement.fixture()).encode());
				row(reserveLog, replacement.layout(), original.objective().id(), probe.id(), replacement.opponentSource(),
					replacement.composition(), "RESERVED_NO_CREDIT");
			}
			final var recovery = AcademyPvpDecisionPlan.phaseReserves(programme, index, primary, compositions.keySet(), this::matchesPvpRecovery);
			for (var original : primary)
			{
				final var replacement = recovery.get(original.objective().fixturePin());
				if (replacement == null) { continue; }
				final Stage stage = pvpStage(replacement.stage());
				final var profile = scene(replacement.fixture());
				final var probe = pvpProbe(replacement.layout(), replacement.objective(), stage, profile);
				require(scenes.putIfAbsent(probe.fixture(), profile) == null && fixedPhaseFixtures.add(probe.fixture())
					&& pvpRecoveryByWitness.putIfAbsent(original.objective().fixturePin(), probe) == null
					&& policyCombatStates.add(AcademyInitialPolicyFixtures072.statePin(replacement.fixture())),
					"conditional recovery preserves the sealed PvP phase");
				secondsByFixture.put(probe.fixture(), (short) replacement.fixture().durationSeconds());
				row(out, probe.id(), probe.fixture(), stage, replacement.actorSource(), replacement.opponentSource(), replacement.composition(),
					new Job(0, 0, 0, false, replacement.fixture()).encode());
			}
			return new PvpPanel(frames, retired.size(), reserves.size(), recovery.size());
		}
	}

	private boolean matchesPvpRecovery(AcademyPvpDecisionPlan.Trial original, AcademyPvpDecisionPlan.Trial candidate)
	{
		final var fixture = candidate.objective().fixturePin();
		final var donor = AcademyObjectivePlan.decode(candidate.opponentSource()).fixturePin();
		final var anchor = units.get(pvpUnit(original.objective())).pool.get(original.objective().fixturePin());
		if (anchor == null || protectedFixtures.contains(fixture) || protectedFixtures.contains(donor)
			|| fixedPhaseFixtures.contains(fixture) || issuedFixtures.containsKey(fixture) || scenes.containsKey(fixture)
			|| policyCombatStates.contains(AcademyInitialPolicyFixtures072.statePin(candidate.fixture())))
		{ return false; }
		final var probe = pvpProbe(candidate.layout(), candidate.objective(), pvpStage(candidate.stage()), scene(candidate.fixture()));
		return probe.strata().containsAll(anchor.strata()) && policySourceForStage(probe, probe.stage());
	}

	private static Stage pvpStage(AcademyPvpDecisionPlan.Stage stage)
	{
		return stage == AcademyPvpDecisionPlan.Stage.BLIND_RESERVED ? Stage.BLIND : Stage.valueOf(stage.name());
	}

	private Probe bindPvp(String layout, Objective objective, Stage stage, Recipe recipe) throws IOException
	{
		final var profile = scene(recipe);
		scenes.putIfAbsent(objective.fixturePin(), profile);
		if (AcademyInitialPolicyFixtures072.supports(recipe))
		{ policyCombatStates.add(AcademyInitialPolicyFixtures072.statePin(recipe)); }
		final var probe = pvpProbe(layout, objective, stage, profile);
		require(fixedPhaseFixtures.add(probe.fixture()) || issuedFixtures.containsKey(probe.fixture()), "distinct PvP fixture");
		secondsByFixture.putIfAbsent(probe.fixture(), (short) recipe.durationSeconds());
		final int minimum = AcademyAdaptivePlanner.eligibleJobsPerStage(objective.product()) / probe.arms();
		add(Work.POLICY, "p/" + objective.product() + "/DIRECT_OPENING", probe, minimum, new ArrayList<>());
		return probe;
	}

	private Probe pvpProbe(String layout, Objective objective, Stage stage, Scene profile)
	{
		final var features = new ArrayList<>(strata(objective));
		features.addAll(profile.strata());
		features.addAll(policyRosterStrata(objective.domain(), objective.leftSize(), objective.rightSize(), layout));
		return new Probe(objective.id(), objective.fixturePin(), stage, Execution.PVP_COMPARISON, List.copyOf(features));
	}

	private static String pvpUnit(Objective objective)
	{
		return Work.POLICY + "\np/" + objective.product() + "/DIRECT_OPENING";
	}

	/** Reassign unissued fixtures while preserving each phase's existing witness capacity. */
	static PhaseRepair repairCoverage(Collection<Unit> units, Set<String> fixed, Map<String, Stage> assignments)
	{
		final var shortages = new ArrayList<Need>();
		for (var unit : units)
		{
			if (!unit.work.needsNativeOrders()) { continue; }
			for (var probe : unit.pool.values()) { unit.count(probe, probe.stage(), 1); }
			for (Stage stage : Stage.values())
			{
				if (unit.count(stage, "") < unit.distinctMinimum()) { shortages.add(new Need(unit, stage, "")); }
				for (String feature : unit.scope)
				{
					if (unit.count(stage, feature) == 0) { shortages.add(new Need(unit, stage, feature)); }
				}
			}
		}
		final var eligible = new HashMap<Need, List<Probe>>();
		final var membership = new HashMap<String, List<Membership>>();
		for (var need : shortages)
		{
			final var candidates = need.unit().pool.values().stream()
				.filter(probe -> !fixed.contains(probe.fixture()) && need.admits(probe)).toList();
			eligible.put(need, candidates);
			for (var probe : candidates) { membership.computeIfAbsent(probe.fixture(), unused -> new ArrayList<>()); }
		}
		for (var unit : units)
		{
			for (var probe : unit.pool.values())
			{
				final var edges = membership.get(probe.fixture());
				if (edges != null) { edges.add(new Membership(unit, probe)); }
			}
		}
		for (var need : shortages)
		{
			for (var candidate : eligible.get(need))
			{
				if (!need.open()) { break; }
				final Stage prior = assignments.getOrDefault(candidate.fixture(), candidate.stage());
				if (prior == need.stage()) { continue; }
				final var affected = membership.get(candidate.fixture());
				if (!permitsMove(affected, prior, null)) { continue; }
				move(candidate, affected, prior, need.stage(), assignments);
			}
		}
		final var remaining = shortages.stream().filter(Need::open).toList();
		int exchanges = 0;
		for (var need : remaining)
		{
			for (var candidate : eligible.get(need))
			{
				if (!need.open()) { break; }
				final Stage prior = assignments.getOrDefault(candidate.fixture(), candidate.stage());
				if (prior == need.stage()) { continue; }
				final var affected = membership.get(candidate.fixture());
				if (permitsMove(affected, prior, null))
				{
					move(candidate, affected, prior, need.stage(), assignments);
					continue;
				}
				final var replacement = replacement(affected, candidate, prior, need, units, fixed, assignments, membership);
				if (replacement == null) { continue; }
				final Stage donor = assignments.getOrDefault(replacement.fixture(), replacement.stage());
				// Both changes were checked against the same counts before either was applied.
				move(candidate, affected, prior, need.stage(), assignments);
				move(replacement, membership.get(replacement.fixture()), donor, prior, assignments);
				exchanges++;
			}
		}
		return new PhaseRepair(shortages.size(), remaining.size(), exchanges, remaining.stream().filter(Need::open).toList());
	}

	private static Probe replacement(List<Membership> outgoing, Probe candidate, Stage prior, Need need, Collection<Unit> units,
		Set<String> fixed, Map<String, Stage> assignments, Map<String, List<Membership>> membership)
	{
		final var pivot = outgoing.stream().filter(edge -> !edge.unit().canReplace(edge.probe(), null, prior))
			.map(Membership::unit).min(Comparator.comparingInt(unit -> unit.pool.size())).orElse(null);
		if (pivot == null) { return null; }
		for (var backup : pivot.pool.values())
		{
			if (fixed.contains(backup.fixture())) { continue; }
			final Stage from = assignments.getOrDefault(backup.fixture(), backup.stage());
			if (from == prior || from == need.stage() && need.admits(need.unit().pool.get(backup.fixture()))) { continue; }
			if (!permitsMove(outgoing, prior, backup)) { continue; }
			final var members = membership.computeIfAbsent(backup.fixture(), fixture ->
			{
				final var list = new ArrayList<Membership>();
				for (var unit : units)
				{
					final var probe = unit.pool.get(fixture);
					if (probe != null) { list.add(new Membership(unit, probe)); }
				}
				return list;
			});
			if (permitsMove(members, from, from == need.stage() ? candidate : null)) { return backup; }
		}
		return null;
	}

	private static boolean permitsMove(List<Membership> affected, Stage from, Probe incoming)
	{
		for (var edge : affected)
		{
			if (!edge.unit().canReplace(edge.probe(), incoming == null ? null : edge.unit().pool.get(incoming.fixture()), from))
			{ return false; }
		}
		return true;
	}

	private static void move(Probe probe, List<Membership> affected, Stage from, Stage to, Map<String, Stage> assignments)
	{
		for (var edge : affected)
		{
			edge.unit().count(edge.probe(), from, -1);
			edge.unit().count(edge.probe(), to, 1);
		}
		if (probe.stage() == to) { assignments.remove(probe.fixture()); }
		else { assignments.put(probe.fixture(), to); }
	}

	private Map<String, Integer> writePhaseDeficits(List<Need> residual) throws IOException
	{
		final var reasons = new TreeMap<String, Integer>();
		try (var out = writer(this.out.resolve(PHASE_DEFICITS)))
		{
			row(out, "unit", "work", "stage", "stratum", "requiredDistinct", "availableInStage", "availableAcrossStages",
				"maximumWithMovableFixtures", "status");
			for (var need : residual)
			{
				final int inPhase = need.unit().count(need.stage(), need.stratum());
				int total = 0, movableElsewhere = 0;
				for (var probe : need.unit().pool.values())
				{
					if (!need.admits(probe)) { continue; }
					total++;
					if (!fixedPhaseFixtures.contains(probe.fixture()) && repairedPhases.getOrDefault(probe.fixture(), probe.stage()) != need.stage())
					{ movableElsewhere++; }
				}
				final String reason = total == 0 ? "NO_ELIGIBLE_FIXTURE" : inPhase + movableElsewhere < need.required() ? "PHASE_INPUT_CAPACITY"
					: total < Stage.values().length * need.required() ? "TOTAL_DISTINCT_INPUT_CAPACITY" : "OPEN_PHASE_ASSIGNMENT";
				reasons.merge(need.unit().work + "/" + reason, 1, Integer::sum);
				row(out, need.unit().id, need.unit().work, need.stage(), need.stratum().isEmpty() ? "-" : need.stratum(),
					need.required(), inPhase, total, inPhase + movableElsewhere, reason);
			}
		}
		return reasons;
	}

	private List<Need> reserveRepresentatives(Path programme, List<Need> residual) throws IOException
	{
		final var wanted = new TreeMap<String, Set<Stage>>();
		for (var need : residual)
		{
			if (!representativeWork(need.unit().work)) { continue; }
			// A distribution can require more distinct conditions than an admission panel.
			final int sources = Math.max(8, need.required());
			java.util.stream.Stream.concat(need.unit().pool.values().stream(), withheldOpponentTemplates.getOrDefault(need.unit(), List.of()).stream())
				.filter(need::admits).filter(probe -> healthRepresentativeSource(probe, need.unit().work)).distinct()
				.limit(sources).forEach(p -> wanted.computeIfAbsent(p.id(), unused -> java.util.EnumSet.noneOf(Stage.class)).add(need.stage()));
		}
		final var members = new HashMap<String, List<Membership>>();
		for (var unit : units.values())
		{
			if (!representativeWork(unit.work)) { continue; }
			final var sources = java.util.stream.Stream.concat(unit.pool.values().stream(), withheldOpponentTemplates.getOrDefault(unit, List.of()).stream())
				.filter(probe -> healthRepresentativeSource(probe, unit.work)).distinct();
			for (var probe : sources.toList())
			{
				if (wanted.containsKey(probe.id()))
				{ members.computeIfAbsent(probe.id(), unused -> new ArrayList<>()).add(new Membership(unit, probe)); }
			}
		}
		final var candidates = new TreeMap<String, Recipe>();
		if (!wanted.isEmpty())
		{
			final var baseline = AcademyProgram070.visitDriverRecipes(programme, objective -> members.containsKey(objective.id()),
				(objective, recipe) ->
				{
					if (recipe != null && AcademyInitialRepresentative072.supportsAdmission(objective, recipe)) { candidates.put(objective.id(), recipe); }
				});
			require(baseline.index().equals(index), "representative inputs use the accepted stock fixture source");
		}
		final var authored = new HashSet<String>();
		int added = 0, eventAdded = 0, boundExecutorAdded = 0, stockRollAdded = 0;
		try (var out = writer(this.out.resolve(AcademyInitialRepresentative072.FILE)))
		{
			row(out, (Object[]) AcademyInitialRepresentative072.COLUMNS);
			for (var entry : candidates.entrySet())
			{
				final String source = entry.getKey();
				final var edges = members.get(source);
				final var parent = AcademyObjectivePlan.decode(source);
				final boolean event = stockEventSource(source);
				final boolean boundExecutor = AcademyInitialRepresentative072.revival(entry.getValue().setup());
				for (Stage stage : wanted.get(source))
				{
					for (int hp : AcademyInitialRepresentative072.hitPools(stage))
					{
						if (edges.stream().noneMatch(edge -> lacksWitness(edge, stage))) { break; }
						final var variant = AcademyInitialRepresentative072.recipe(parent, entry.getValue(), hp);
						if (variant == null || policyCombatStates.contains(AcademyInitialPolicyFixtures072.statePin(variant))) { continue; }
						final String id = AcademyInitialRepresentative072.driver(parent, variant);
						final String fixture = Job.fixturePin(variant);
						final var shell = new Probe(id, fixture, stage, Execution.PRIMITIVE, List.of());
						final String state = AcademyInitialRepresentative072.state(variant);
						if (scenes.containsKey(fixture) || protectedFixtures.contains(fixture)
							|| fixedPhaseFixtures.contains(fixture) && !reusableFixture(shell)
							|| authored.contains(state)) { continue; }
						require(AcademyObjectivePlan.decode(id).matchesFixture(variant)
							&& scene(variant).equals(scenes.get(parent.fixturePin())), "representative preserves the declared family strata");
						if (!bindRepresentative(parent, variant, id)) { continue; }
						policyCombatStates.add(AcademyInitialPolicyFixtures072.statePin(variant));
						if (event) { eventAdded++; }
						if (boundExecutor) { boundExecutorAdded++; }
						if (edges.stream().anyMatch(edge -> edge.unit().work == Work.STOCK_ROLL)) { stockRollAdded++; }
						authored.add(state);
						fixedPhaseFixtures.add(fixture);
						scenes.put(fixture, scenes.get(parent.fixturePin()));
						secondsByFixture.put(fixture, (short) variant.durationSeconds());
						for (var edge : edges)
						{
							final var probe = shell.within(edge.probe().strata());
							edge.unit().pool.put(fixture, probe);
							edge.unit().count(probe, stage, 1);
						}
						row(out, id, source, stage, hp);
						added++;
					}
				}
			}
		}
		counts.put("mechanicalRepresentativesReserved", added);
		counts.put("privateEventHealthRepresentativesReserved", eventAdded);
		counts.put("boundExecutorHealthRepresentativesReserved", boundExecutorAdded);
		counts.put("stockRollHealthRepresentativesReserved", stockRollAdded);
		return residual.stream().filter(Need::open).toList();
	}

	private boolean healthRepresentativeSource(Probe probe, Work work)
	{
		if (probe.execution() != Execution.PRIMITIVE || qualifiedRanks.containsKey(probe.id())
			|| work == Work.STOCK_ROLL && !rollByDriver.containsKey(probe.id())) { return false; }
		if (stockEventSource(probe.id())) { return true; }
		final var scene = scenes.get(probe.fixture());
		if (scene.executor().endsWith("_REVIVAL"))
		{
			return work == Work.APPLICABILITY;
		}
		return scene.policyContext().equals("PVE") && scene.ordinaryCast();
	}

	private boolean stockEventSource(String driver)
	{
		final var boundary = privateBoundaries.get(driver);
		return boundary != null && boundary.route() == AcademyInitialPrivateDispatch072.Route.STOCK_EVENT;
	}

	private boolean bindRepresentative(Objective parent, Recipe variant, String id)
	{
		final String source = parent.id();
		final var basic = stockBasic.get(source);
		if (basic != null && basic != AcademyInitialEffectOutcome072.route(AcademyObjectivePlan.decode(id), variant)) { return false; }
		final var boundary = privateBoundaries.get(source);
		if (boundary != null)
		{
			final var reconstructed = AcademyInitialPrivateDispatch072.boundary(AcademyObjectivePlan.decode(id), variant,
				AcademyMechanisticModel.rank(parent.first(), parent.firstRank()));
			if (!boundary.equals(reconstructed)) { return false; }
			privateBoundaries.put(id, reconstructed);
		}
		dispatchByDriver.put(id, dispatchByDriver.get(source));
		if (recipientStatusFixtures.contains(parent.fixturePin())) { recipientStatusFixtures.add(Job.fixturePin(variant)); }
		if (traceableCompositionDrivers.contains(source)) { traceableCompositionDrivers.add(id); }
		final String roll = rollByDriver.get(source);
		if (roll != null) { rollByDriver.put(id, roll); }
		return true;
	}

	private static boolean lacksWitness(Membership edge, Stage stage)
	{
		return edge.unit().count(stage, "") < edge.unit().distinctMinimum()
			|| edge.probe().strata().stream().anyMatch(feature -> edge.unit().count(stage, feature) == 0);
	}

	private static boolean representativeWork(Work work)
	{
		return work == Work.APPLICABILITY || work == Work.COMPOSITION || work == Work.MECHANICAL_LAW
			|| work == Work.PRIVATE_EXECUTOR || work == Work.STOCK_ROLL;
	}

	private Budget schedule(Path programme) throws IOException
	{
		final var reservations = units.values().stream()
			.sorted(Comparator.comparingDouble((Unit unit) -> unit.pool.size() / (double) Math.max(1, unit.minimum))
				.thenComparing(unit -> unit.work).thenComparing(unit -> unit.contract)).toList();
		for (var unit : reservations)
		{
			for (var probe : unit.pool.values())
			{
				reservationShares.computeIfAbsent(probe.execution(), unused -> new HashMap<>()).merge(probe.id(), 1, Integer::sum);
			}
		}
		final var orders = new TreeMap<OrderKey, Order>();
		final var reservedGuardUnits = new HashSet<String>();
		final var reservedCompositionUnits = new HashSet<String>();
		final var reservedPrivateUnits = new HashSet<String>();
		final var reservedRollUnits = new HashSet<String>();
		final var reservedPolicyUnits = new java.util.EnumMap<Stage, Set<String>>(Stage.class);
		final var policyPanels = new ArrayList<PolicyPanel>();
		final var lawPanels = new HashMap<PanelKey, LawPanel>();
		final var reserveJobs = new TreeSet<OrderKey>();
		final RollBudget rollBudget;
		final PolicyRecoveryBudget policyRecovery;
		final var allReservations = new TreeSet<OrderKey>();
		long reserveLinks = 0;
		long separate = 0, shortage = 0, uncoveredSlots = 0, original = 0, history = 0;
		try (var work = writer(out.resolve("initial-units.tsv")); var strata = writer(out.resolve("initial-strata.tsv"));
			var holdouts = writer(out.resolve("original-blind.tsv")); var reserves = writer(out.resolve(ADMISSION_RESERVE));
			var domains = writer(out.resolve(AcademyInitialObservedLaw072.DOMAINS)))
		{
			row(work, (Object[]) UNIT_COLUMNS);
			row(strata, "unit", "stage", "stratum", "witness");
			row(holdouts, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			row(reserves, (Object[]) RESERVE_COLUMNS);
			row(domains, "unit", "shape", "channel", "strata", "fitReservations", "qualificationReservations", "blindReservations");
			for (var blind : originalBlind)
			{
				final int jobs = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyObjectivePlan.decode(blind[0]).product());
				row(holdouts, blind[0], blind[1], blind[2], jobs);
				original += jobs * Stage.values().length;
			}
			for (String id : historicalDrivers)
			{
				history += (long) AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyObjectivePlan.decode(id).product()) * Stage.values().length;
			}
			for (var unit : reservations)
			{
				if (unit.work == Work.STOCK_ROLL) { continue; }
				int guardPanels = 0, compositionPanels = 0, privatePanels = 0;
				for (Stage stage : Stage.values())
				{
					if (!unit.work.needsNativeOrders())
					{
						final String status = unit.work.awaitsExecutor() ? "UNQUALIFIED" : "STOCK_CONDITIONAL";
						row(work, unit.id, unit.work, unit.contract, unit.members, 0, 0, stage, 0, 0, 0, unit.scope.size(), status,
							unit.contract.startsWith(AcademyInitialComposition072.DECLARED_ORDER + "/")
								? "ORDER_FROM_STOCK_AFTER_ADMISSION" : unit.contract.startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER + "/")
								? "ORDER_FROM_STOCK_AFTER_NATIVE_PHASE_ENTRY" : unit.contract.startsWith(AcademyInitialEffectOutcome072.SOURCE_ORDER + "/")
								? "ATTACK_ORDER_FROM_STOCK_AFTER_NATIVE_DISPATCH"
								: unit.contract.equals(AcademyNativeEpisode.STOCK_ROLE_EQUIVALENCE)
								? "SAME_STOCK_DECISION_WITH_FIXED_ROSTER_AND_NO_PARTY"
								: unit.contract.startsWith(AcademyConditionalEffects072.CALCULATOR_PAYLOAD + "/")
								? "STAT_QUERY_FROM_STOCK_AFTER_NATIVE_ATTACHMENT" : admission(unit.work));
						for (String feature : unit.scope) { row(strata, unit.id, stage, feature, "-"); }
						continue;
					}
					final var candidates = dispatchAdmissionCandidates(unit, stageCandidates(unit, stage));
					final var traceable = unit.work == Work.COMPOSITION ? candidates.stream()
						.filter(p -> traceableCompositionDrivers.contains(p.id())).toList() : List.<Probe>of();
					final boolean canCheckComposition = traceable.size() >= unit.minimum
						&& traceable.stream().flatMap(p -> p.strata().stream()).collect(java.util.stream.Collectors.toSet()).containsAll(unit.scope);
					final var chosen = reserve(unit, orders.keySet(), canCheckComposition ? traceable : candidates);
					if (unit.basicDistribution() || unit.work == Work.MECHANICAL_LAW
						&& (AcademyInitialObservedLaw072.supports(unit.contract) || AcademyNumericImpactGate072.supports(unit.contract)))
					{ reserveConditionAlternatives(chosen, candidates); }
					final var witnesses = new HashMap<String, String>();
					for (var p : chosen.values())
					{
						for (String feature : p.strata()) { witnesses.putIfAbsent(feature, p.fixture()); }
					}
					final int uncovered = unit.scope.size() - witnesses.size();
					final boolean statistical = !unit.basicDistribution() && (unit.work == Work.MECHANICAL_LAW || unit.work == Work.POLICY);
					if (unit.work == Work.MECHANICAL_LAW)
					{ lawPanels.put(new PanelKey(unit.id, stage), new LawPanel(unit, witnesses)); }
					else
					{
						for (String feature : unit.scope) { row(strata, unit.id, stage, feature, witnesses.getOrDefault(feature, "-")); }
					}
					final int neededRepeats = statistical && !chosen.isEmpty() ? Math.max(0, unit.minimum - chosen.size()) : 0;
					final int recovery = uncovered == 0 && chosen.size() >= PARITY_FIXTURES && AcademyInitialEventLaw072.event(unit.contract) != null
						? AcademyInitialEventLaw072.recovery(chosen.size() + neededRepeats, chosen.size()) : 0;
					final int repeatsForUnit = neededRepeats + recovery;
					if (recovery != 0) { counts.merge("nativeEventRecoveryReservations/" + stage, recovery, Integer::sum); }
					final int reserved = chosen.size() + repeatsForUnit;
					final int missing = Math.max(0, unit.minimum - reserved);
					if (unit.work == Work.POLICY && missing == 0 && uncovered == 0)
					{
						reservedPolicyUnits.computeIfAbsent(stage, unused -> new HashSet<>()).add(unit.id);
						if (unit.arms == 2 && chosen.values().stream().allMatch(p -> policySourceForStage(p, stage)))
						{ policyPanels.add(new PolicyPanel(unit, stage, List.copyOf(chosen.values()), candidates, witnesses)); }
					}
					if (unit.work == Work.APPLICABILITY && missing == 0 && uncovered == 0) { guardPanels++; }
					if (unit.work == Work.PRIVATE_EXECUTOR && missing == 0 && uncovered == 0) { privatePanels++; }
					if (canCheckComposition) { compositionPanels++; }
					separate += (long) reserved * unit.arms;
					shortage += (long) missing * unit.arms;
					uncoveredSlots += (long) uncovered * unit.arms;
					row(work, unit.id, unit.work, unit.contract, unit.members, unit.minimum,
						unit.arms, stage, chosen.size(), reserved, missing, uncovered, "UNQUALIFIED",
						canCheckComposition ? AcademyInitialComposition072.VERSION : admission(unit.work));
					for (var p : chosen.values())
					{
						final var order = orders.computeIfAbsent(key(p), unused -> new Order(p, new TreeSet<>()));
						order.units().add(unit.id);
					}
					final boolean eventReserve = unit.work == Work.PRIVATE_EXECUTOR && AcademyInitialPrivateDispatch072.permitsEventReserve(unit.contract);
					if (missing == 0 && uncovered == 0
						&& (eventReserve || unit.work == Work.APPLICABILITY && AcademyInitialEvidence072.permitsPreparationReserve(unit.contract)))
					{
						reserveLinks += reserveAdmission(reserves, unit, chosen, candidates, reserveJobs, eventReserve);
					}
					if (repeatsForUnit == 0) { continue; }
					final var fixtures = List.copyOf(chosen.values());
					for (int i = 0; i < repeatsForUnit; i++)
					{
						final var p = fixtures.get(i % fixtures.size());
						final var key = new OrderKey(p.stage(), p.execution(), p.fixture(), p.id(), 1 + i / fixtures.size());
						orders.computeIfAbsent(key, unused -> new Order(p, new TreeSet<>())).units().add(unit.id);
					}
				}
				if (guardPanels == Stage.values().length) { reservedGuardUnits.add(unit.id); }
				if (compositionPanels == Stage.values().length) { reservedCompositionUnits.add(unit.id); }
				if (privatePanels == Stage.values().length) { reservedPrivateUnits.add(unit.id); }
			}
			require(units.values().stream().filter(unit -> unit.work == Work.APPLICABILITY && AcademyStockDispatch072.covers(unit.contract))
				.allMatch(unit -> reservedGuardUnits.contains(unit.id)),
				"every shared dispatch panel must keep all independent target and topology witnesses");
			rollBudget = shareRollOrders(work, strata, orders, reservedRollUnits);
			consolidateLawOrders(orders, lawPanels, reserveJobs);
			for (var unit : reservations)
			{
				if (unit.work != Work.MECHANICAL_LAW) { continue; }
				final String shape = AcademyInitialObservedLaw072.boundShape(unit.contract);
				for (Stage stage : Stage.values())
				{
					final var panel = lawPanels.get(new PanelKey(unit.id, stage));
					for (String feature : unit.scope)
					{
						final var witnesses = unit.basicDistribution() || !shape.isEmpty() ? panel.fixtures.keySet().stream().sorted()
							.filter(fixture -> unit.pool.get(fixture).strata().contains(feature)).toList() : List.<String>of();
						row(strata, unit.id, stage, feature, witnesses.isEmpty() ? panel.witnesses.getOrDefault(feature, "-")
							: String.join(",", witnesses));
					}
				}
				if (shape.isEmpty()) { continue; }
				final String operator = AcademyInitialObservedLaw072.unbound(unit.contract);
				final var event = AcademyInitialEventLaw072.nativeOutcome(unit.contract);
				final var arms = new long[Stage.values().length];
				final var statArms = new TreeMap<String, long[]>();
				for (String stat : unit.statDomains.keySet()) { statArms.put(stat, new long[Stage.values().length]); }
				for (Stage stage : Stage.values())
				{
					final var panel = lawPanels.get(new PanelKey(unit.id, stage));
					if (event == null)
					{
						for (var order : panel.orders)
						{
							final var objective = AcademyObjectivePlan.decode(order.driver());
							final var shapes = observedShapes.get(objective.first() + ":" + objective.firstRank());
							final var slot = shapes == null ? null : shapes.getOrDefault(operator, Map.of()).values().stream()
								.filter(candidate -> candidate.shape().equals(shape)).findFirst().orElse(null);
							require(slot != null, "reserved observation has the admitted catalogue shape");
							for (String stat : statArms.keySet())
							{
								if (slot.admitsStat(stat)) { statArms.get(stat)[stage.ordinal()]++; }
							}
						}
					}
					arms[stage.ordinal()] = panel.orders.size();
				}
				row(domains, unit.id, shape, "ALL", String.join(",", unit.scope),
					arms[Stage.FIT.ordinal()], arms[Stage.QUALIFICATION.ordinal()], arms[Stage.BLIND.ordinal()]);
				for (var stat : unit.statDomains.entrySet())
				{
					final var counts = statArms.get(stat.getKey());
					row(domains, unit.id, shape, "STAT:" + stat.getKey(), String.join(",", stat.getValue()),
						counts[Stage.FIT.ordinal()], counts[Stage.QUALIFICATION.ordinal()], counts[Stage.BLIND.ordinal()]);
				}
			}
		}
		final long repeats = orders.entrySet().stream().filter(entry -> entry.getKey().replicate() > 0)
			.mapToLong(entry -> entry.getValue().probe().arms()).sum();
		final var jobs = new java.util.EnumMap<Execution, Long>(Execution.class);
		final var seconds = new java.util.EnumMap<Execution, Long>(Execution.class);
		final var executablePolicy = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var openPolicy = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var executableEffect = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var policyInputDeferred = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var primitive = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var mechanicalAdmission = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var composition = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var privateExecutor = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var executableMechanical = new java.util.EnumMap<Stage, Long>(Stage.class);
		final var contingentDispatch = new java.util.EnumMap<Stage, Long>(Stage.class);
		long preparationExposed = 0, statusCasts = 0;
		try (var work = writer(out.resolve("initial-orders.tsv")); var dispatch = writer(out.resolve(DISPATCH_ORDERS)))
		{
			work.write(ORDERS);
			work.newLine();
			row(dispatch, (Object[]) DISPATCH_ORDER_COLUMNS);
			final var seeds = new HashSet<Long>();
			for (var entry : orders.entrySet())
			{
				final var key = entry.getKey();
				final var p = entry.getValue().probe();
				final long seed = orderSeed(index, p.stage(), p.execution(), p.fixture(), p.id(), key.replicate());
				require(seeds.add(seed), "unique statistical episode seed");
				row(work, p.stage(), p.execution(), p.id(), p.fixture(), key.replicate(), seed, p.arms(),
					secondsByFixture.get(p.fixture()), String.join(",", entry.getValue().units()));
				jobs.merge(p.execution(), (long) p.arms(), Long::sum);
				seconds.merge(p.execution(), (long) p.arms() * secondsByFixture.get(p.fixture()), Long::sum);
				final int casts = statusCasts(p);
				if (casts > 0) { preparationExposed += p.arms(); }
				statusCasts += (long) p.arms() * casts;
				if (p.arms() == 2 && java.util.Collections.disjoint(entry.getValue().units(),
					reservedPolicyUnits.getOrDefault(p.stage(), Set.of())))
				{
					policyInputDeferred.merge(p.stage(), (long) p.arms(), Long::sum);
				}
				if (p.stage() == Stage.FIT) { continue; }
				if (p.execution() == Execution.PRIMITIVE)
				{
					primitive.merge(p.stage(), 1L, Long::sum);
					final var linked = entry.getValue().units();
					final boolean primary = key.replicate() == 0;
					final boolean admitted = primary && linked.stream().anyMatch(reservedGuardUnits::contains);
					final boolean composed = primary && linked.stream().anyMatch(reservedCompositionUnits::contains);
					final boolean dispatched = primary && linked.stream().anyMatch(reservedPrivateUnits::contains);
					if (admitted) { mechanicalAdmission.merge(p.stage(), 1L, Long::sum); }
					if (composed) { composition.merge(p.stage(), 1L, Long::sum); }
					if (dispatched) { privateExecutor.merge(p.stage(), 1L, Long::sum); }
					if (admitted || composed || dispatched || primary && linked.stream().anyMatch(reservedRollUnits::contains))
					{ executableMechanical.merge(p.stage(), 1L, Long::sum); }
					else
					{
						final String gate = dispatchGate(p.id(), reservedGuardUnits, reservedPrivateUnits);
						if (gate != null)
						{
							row(dispatch, p.stage(), seed, gate);
							contingentDispatch.merge(p.stage(), 1L, Long::sum);
						}
					}
					continue;
				}
				final var objective = AcademyObjectivePlan.decode(p.id());
				if (p.execution() == Execution.EFFECT_OBSERVATION && AcademyInitialEffectOutcome072.supports(objective))
				{
					executableEffect.merge(p.stage(), 1L, Long::sum);
					continue;
				}
				final var route = p.execution().hasIndependentPolicyRoute(objective, p.stage())
					? executablePolicy : openPolicy;
				route.merge(p.stage(), (long) p.arms(), Long::sum);
			}
			reserveJobs.removeAll(orders.keySet());
			for (var reserve : reserveJobs)
			{
				require(seeds.add(orderSeed(index, reserve.stage(), reserve.execution(), reserve.fixture(), reserve.driver(), 0)),
					"independent admission reserve seed");
			}
			allReservations.addAll(orders.keySet());
			allReservations.addAll(reserveJobs);
			policyRecovery = writePolicyRecovery(policyPanels, allReservations, seeds);
		}
		final var rollCandidates = writeRollCandidates(reservedRollUnits, orders.keySet());
		writePreparedRanks(orders.keySet(), reserveJobs, rollCandidates);
		allReservations.addAll(rollCandidates);
		final var requests = allReservations.stream().map(key -> new AcademyInitialCurriculumFit072.Order(key.stage(), key.execution(),
			AcademyObjectivePlan.decode(key.driver()), key.fixture(), key.replicate(),
			orderSeed(index, key.stage(), key.execution(), key.fixture(), key.driver(), key.replicate()), secondsByFixture.get(key.fixture()), "")).toList();
		AcademyInitialCurriculumFit072.sealRecipes(programme, index, out, requests);
		return new Budget(separate + rollBudget.sharedOrders() + rollBudget.addedOrders(),
			jobs.values().stream().mapToLong(Long::longValue).sum(), repeats, shortage, uncoveredSlots, original, history,
			jobs, seconds, executablePolicy, openPolicy, executableEffect, policyInputDeferred, primitive, mechanicalAdmission, composition, privateExecutor,
			executableMechanical, contingentDispatch,
			reservedGuardUnits.size(), reservedCompositionUnits.size(), reservedPrivateUnits.size(), reserveJobs.size(),
			reserveJobs.stream().mapToLong(key -> secondsByFixture.get(key.fixture())).sum(), reserveLinks, preparationExposed, statusCasts,
			rollBudget, policyRecovery, successfulPolicySavings(orders, policyPanels));
	}

	private void consolidateLawOrders(Map<OrderKey, Order> orders, Map<PanelKey, LawPanel> panels, Set<OrderKey> reserves)
		throws IOException
	{
		final var physical = List.copyOf(orders.keySet());
		final var eligible = new HashMap<LawBatch, List<OrderKey>>();
		for (var key : physical)
		{
			final var order = orders.get(key);
			for (String unit : order.units())
			{
				final var panel = panels.get(new PanelKey(unit, key.stage()));
				if (panel != null) { panel.add(key); }
			}
			if (key.execution() == Execution.PRIMITIVE && !issuedFixtures.containsKey(key.fixture()))
			{ eligible.computeIfAbsent(lawBatch(key), unused -> new ArrayList<>()).add(key); }
		}
		final var anchors = new HashSet<>(reserves);
		try (var changes = writer(out.resolve(CONSOLIDATION)))
		{
			row(changes, "stage", "unit", "fromDriver", "fromFixture", "fromReplicate", "fromSeed",
				"toDriver", "toFixture", "toReplicate", "toSeed", "reassignedWitnesses");
			for (var key : physical)
			{
				if (key.execution() != Execution.PRIMITIVE || anchors.contains(key) || issuedFixtures.containsKey(key.fixture())) { continue; }
				final var current = orders.get(key);
				final var replacements = new java.util.LinkedHashMap<String, OrderKey>();
				for (String unit : current.units())
				{
					final var panel = panels.get(new PanelKey(unit, key.stage()));
					if (panel == null) { break; }
					final var replacement = replacementOrder(key, panel, eligible.get(lawBatch(key)), orders);
					if (replacement == null) { break; }
					replacements.put(unit, replacement);
				}
				if (replacements.size() != current.units().size()) { continue; }
				for (var replacement : replacements.entrySet())
				{
					final var target = replacement.getValue();
					final var panel = panels.get(new PanelKey(replacement.getKey(), key.stage()));
					final int samples = panel.orders.size(), fixtures = panel.fixtures.size();
					final var required = panel.requiredFeatures(key);
					panel.replace(key, target, required);
					require(panel.orders.size() == samples && panel.fixtures.size() >= fixtures
						&& panel.fixtures.keySet().containsAll(panel.witnesses.values()), "same law samples, fixtures and named witnesses");
					if (panel.fixtures.size() > fixtures)
					{ counts.merge("sharedLawAdditionalDistinctInputs/" + key.stage(), 1, Integer::sum); }
					orders.get(target).units().add(replacement.getKey());
					anchors.add(target);
					row(changes, key.stage(), replacement.getKey(), key.driver(), key.fixture(), key.replicate(),
						orderSeed(index, key.stage(), key.execution(), key.fixture(), key.driver(), key.replicate()),
						target.driver(), target.fixture(), target.replicate(),
						orderSeed(index, target.stage(), target.execution(), target.fixture(), target.driver(), target.replicate()),
						String.join(",", required));
				}
				orders.remove(key);
				counts.merge("sharedUnissuedLawOrders/" + key.stage(), 1, Integer::sum);
			}
		}
	}

	private LawBatch lawBatch(OrderKey key)
	{
		return new LawBatch(key.stage(), dispatchByDriver.get(key.driver()), qualifiedRanks.containsKey(key.driver()));
	}

	private OrderKey replacementOrder(OrderKey key, LawPanel panel, List<OrderKey> eligible, Map<OrderKey, Order> orders)
	{
		if (panel.unit.basicDistribution()) { return null; }
		final boolean repeated = key.replicate() != 0;
		final int outgoing = panel.fixtures.get(key.fixture());
		if (repeated ? outgoing < 2 : outgoing != 1) { return null; }
		final var required = panel.requiredFeatures(key);
		final var channels = supportedLawChannels(panel.unit, key.driver());
		final var channelConditions = outgoing == 1 && !channels.isEmpty() ? panel.unit.pool.get(key.fixture()).strata() : List.<String>of();
		final int seconds = secondsByFixture.get(key.fixture());
		final int preparation = scenes.get(key.fixture()).statusCasts();
		OrderKey additionalIndependentFixture = null;
		for (var candidate : eligible)
		{
			final boolean alreadyInPanel = panel.fixtures.containsKey(candidate.fixture());
			if (!orders.containsKey(candidate) || panel.orders.contains(candidate)
				|| !repeated && alreadyInPanel || secondsByFixture.get(candidate.fixture()) < seconds
				|| scenes.get(candidate.fixture()).statusCasts() > preparation) { continue; }
			final var probe = panel.unit.pool.get(candidate.fixture());
			if (probe != null && probe.id().equals(candidate.driver()) && probe.execution() == candidate.execution()
				&& repairedPhases.getOrDefault(probe.fixture(), probe.stage()) == candidate.stage()
				&& probe.strata().containsAll(required) && probe.strata().containsAll(channelConditions)
				&& panel.witnesses.keySet().containsAll(probe.strata())
				&& preservesLawChannels(channels, supportedLawChannels(panel.unit, candidate.driver())))
			{
				if ((candidate.replicate() != 0) == repeated && alreadyInPanel == repeated) { return candidate; }
				// The outgoing input still has another draw and keeps all its witnesses. The shared arm adds
				// a distinct input from the same sealed family and retains the output sample counts.
				if (repeated && !alreadyInPanel && additionalIndependentFixture == null
					&& AcademyInitialObservedLaw072.supports(panel.unit.contract))
				{ additionalIndependentFixture = candidate; }
			}
		}
		return additionalIndependentFixture;
	}

	private Set<String> supportedLawChannels(Unit unit, String driver)
	{
		if (unit.statDomains.isEmpty()) { return Set.of(); }
		final var objective = AcademyObjectivePlan.decode(driver);
		final var shapes = observedShapes.get(objective.first() + ":" + objective.firstRank());
		final var slots = shapes == null ? Map.<Integer, AcademyInitialObservedLaw072.Slot>of()
			: shapes.getOrDefault(AcademyInitialObservedLaw072.unbound(unit.contract), Map.of());
		final String shape = AcademyInitialObservedLaw072.boundShape(unit.contract);
		return slots.values().stream().filter(slot -> slot.shape().equals(shape)).findFirst().orElseThrow().stats();
	}

	static boolean preservesLawChannels(Set<String> outgoing, Set<String> incoming)
	{
		return incoming.contains("*") || incoming.containsAll(outgoing);
	}

	static boolean witnessesFirst(List<String> manifest) throws IOException
	{
		return !policyAgenda(manifest).isEmpty();
	}

	static String policyAgenda(List<String> manifest) throws IOException
	{
		final var rows = manifest.stream().filter(line -> line.startsWith(POLICY_AGENDA_FIELD + "\t")).toList();
		if (rows.isEmpty()) { return ""; }
		require(rows.size() == 1, "one frozen policy agenda");
		final String agenda = rows.getFirst().substring(POLICY_AGENDA_FIELD.length() + 1);
		require(Set.of(LEGACY_POLICY_AGENDA, PROJECTED_ABSTENTION_AGENDA, POLICY_AGENDA).contains(agenda), "known frozen policy agenda");
		return agenda;
	}

	static boolean sharedPolicyRecovery(List<String> manifest)
	{
		return projectedPolicyRecovery(manifest)
			|| manifest.stream().anyMatch(line -> line.startsWith("policyRecoveryContract\t" + STOCK_SHARED_POLICY_RECOVERY + "\t"));
	}

	static boolean projectedPolicyRecovery(List<String> manifest)
	{
		return manifest.stream().anyMatch(line -> line.startsWith("policyRecoveryContract\t" + POLICY_SHARED_RECOVERY + "\t"));
	}

	static boolean policyFrameScreen(List<String> manifest)
	{
		return manifest.contains(POLICY_FRAME_SCREEN_ROW);
	}

	static boolean directionalProjection(List<String> manifest)
	{
		return manifest.contains(PROJECTED_POLICY_DIRECTION_ROW);
	}

	static <T> Comparator<T> policyOrder(ToIntFunction<T> replicate, Function<T, String> fixture, Set<String> witnesses)
	{
		return Comparator.comparingInt(replicate).thenComparing(order -> !witnesses.contains(fixture.apply(order)));
	}

	private PolicyRecoveryBudget successfulPolicySavings(Map<OrderKey, Order> orders, List<PolicyPanel> panels)
	{
		final var phasesByUnit = new HashMap<String, Integer>();
		for (var panel : panels) { phasesByUnit.merge(panel.unit().id, 1, Integer::sum); }
		final var skippedByUnit = new HashMap<OrderKey, Integer>();
		for (var panel : panels)
		{
			final var unit = panel.unit();
			if (phasesByUnit.get(unit.id) != Stage.values().length) { continue; }
			final var pending = new HashSet<>(panel.witnesses().values());
			final var sorted = orders.entrySet().stream().filter(entry -> entry.getKey().stage() == panel.stage()
				&& entry.getValue().units().contains(unit.id)).map(Map.Entry::getKey)
				.sorted(policyOrder(OrderKey::replicate, OrderKey::fixture, pending)).toList();
			final int enough = sorted.stream().allMatch(order -> order.execution() == Execution.POLICY_EPISODE)
				? panel.stage() == Stage.FIT ? AcademyAdaptivePlanner.STOCK_POLICY_FIT_WITNESSES : AcademyAdaptivePlanner.STOCK_POLICY_POSITIVE_WITNESSES
				: unit.minimum;
			int pairs = 0;
			for (var order : sorted)
			{
				if (pairs >= enough && !pending.contains(order.fixture()))
				{ skippedByUnit.merge(order, 1, Integer::sum); }
				else
				{
					pairs++;
					pending.remove(order.fixture());
				}
			}
		}
		long arms = 0, seconds = 0;
		for (var entry : skippedByUnit.entrySet())
		{
			final var order = orders.get(entry.getKey());
			if (entry.getValue() != order.units().size()) { continue; }
			arms += order.probe().arms();
			seconds += (long) order.probe().arms() * secondsByFixture.get(order.probe().fixture());
		}
		return new PolicyRecoveryBudget(arms, seconds);
	}

	private PolicyRecoveryBudget writePolicyRecovery(List<PolicyPanel> panels, Set<OrderKey> used, Set<Long> seeds) throws IOException
	{
		long arms = 0, seconds = 0;
		try (var out = writer(this.out.resolve(POLICY_RECOVERY)); var retries = writer(this.out.resolve(POLICY_WITNESS_RETRIES)))
		{
			row(out, (Object[]) POLICY_RECOVERY_COLUMNS);
			row(retries, (Object[]) POLICY_RECOVERY_COLUMNS);
			for (var panel : panels)
			{
				final int limit = AcademyAdaptivePlanner.discoveryAttemptLimit() - panel.unit().minimum;
				final var witnesses = new TreeMap<String, Set<String>>();
				panel.witnesses().forEach((stratum, primary) ->
					witnesses.computeIfAbsent(primary, unused -> new HashSet<>()).add(stratum));
				final var primaries = panel.primary().stream().map(Probe::fixture).collect(java.util.stream.Collectors.toSet());
				final var candidates = new ArrayList<PolicyOption>();
				for (var probe : panel.candidates())
				{
					if (primaries.contains(probe.fixture()) || !policySourceForStage(probe, panel.stage())) { continue; }
					final var alternatives = witnesses.entrySet().stream().filter(entry -> probe.strata().containsAll(entry.getValue()))
						.map(Map.Entry::getKey).toList();
					candidates.add(new PolicyOption(probe, alternatives));
				}
				final var options = new ArrayList<PolicyOption>();
				final var uncovered = new HashSet<>(witnesses.keySet());
				while (!candidates.isEmpty() && options.size() < limit)
				{
					int selected = 0, best = 0;
					for (int i = 0; i < candidates.size() && !uncovered.isEmpty(); i++)
					{
						final int gain = (int) candidates.get(i).witnesses().stream().filter(uncovered::contains).count();
						if (gain > best) { selected = i; best = gain; }
					}
					final var option = candidates.remove(selected);
					uncovered.removeAll(option.witnesses());
					options.add(option);
				}
				for (int i = options.size(); i < limit; i++)
				{
					// A new seed at an existing fixture can recover an unsettled pair without changing the independent fixture.
					options.add(new PolicyOption(panel.primary().get(i % panel.primary().size()), List.of()));
				}
				final var durations = new ArrayList<Integer>();
				for (var option : options)
				{
					durations.add(writePolicyReserve(out, panel, option, used, seeds));
				}
				if (!options.isEmpty())
				{
					for (var probe : panel.primary())
					{
						if (!witnesses.containsKey(probe.fixture())) { continue; }
						final var pvpReserve = pvpRecoveryByWitness.get(probe.fixture());
						final var spare = pvpReserve != null || probe.execution() == Execution.POLICY_EPISODE ? null : candidates.stream()
							.filter(option -> option.probe().execution() == probe.execution() && option.witnesses().contains(probe.fixture()))
							.findFirst().orElse(null);
						if (spare != null) { candidates.remove(spare); }
						final var recovery = new PolicyOption(pvpReserve != null ? pvpReserve : spare == null ? probe : spare.probe(), List.of(probe.fixture()));
						durations.add(writePolicyReserve(retries, panel, recovery, used, seeds));
					}
				}
				arms += 2L * options.size();
				seconds += policyReserveSeconds(options.size(), durations);
			}
		}
		return new PolicyRecoveryBudget(arms, seconds);
	}

	private int writePolicyReserve(BufferedWriter out, PolicyPanel panel, PolicyOption option, Set<OrderKey> used, Set<Long> seeds)
		throws IOException
	{
		final var probe = option.probe();
		for (int replicate = 0; replicate < AcademyAdaptivePlanner.discoveryAttemptLimit(); replicate++)
		{
			final var key = new OrderKey(panel.stage(), probe.execution(), probe.fixture(), probe.id(), replicate);
			if (!used.add(key)) { continue; }
			final long seed = orderSeed(index, panel.stage(), probe.execution(), probe.fixture(), probe.id(), replicate);
			require(seeds.add(seed), "independent policy recovery seed");
			final int duration = secondsByFixture.get(probe.fixture());
			row(out, panel.unit().id, panel.stage(), probe.execution(), probe.id(), probe.fixture(), replicate,
				seed, duration, String.join(",", option.witnesses()));
			return duration;
		}
		throw new IOException("ACADEMY_DISCOVERY_PLAN policy recovery seed capacity exhausted");
	}

	static long policyReserveSeconds(int pairs, List<Integer> possibleDurations)
	{
		return possibleDurations.stream().sorted(Comparator.reverseOrder()).limit(pairs).mapToLong(seconds -> 2L * seconds).sum();
	}

	private static boolean policySourceForStage(Probe probe, Stage stage)
	{
		return probe.arms() == 2 && (stage == Stage.FIT || probe.execution().hasIndependentPolicyRoute(AcademyObjectivePlan.decode(probe.id()), stage));
	}

	private String dispatchGate(String driver, Set<String> reservedDispatch, Set<String> reservedPrivate)
	{
		final var boundary = privateBoundaries.get(driver);
		if (boundary != null && boundary.route() != null && boundary.route().needsDispatchWitness())
		{
			final var panel = units.get(Work.PRIVATE_EXECUTOR + "\n" + boundary.contract());
			if (panel != null && reservedPrivate.contains(panel.id)) { return panel.id; }
		}
		final String dispatch = dispatchByDriver.get(driver);
		return dispatch != null && reservedDispatch.contains(dispatch) ? dispatch : null;
	}

	private Set<OrderKey> writeRollCandidates(Set<String> ready, Set<OrderKey> ordered) throws IOException
	{
		final var result = new TreeSet<OrderKey>();
		try (var out = writer(this.out.resolve(ROLL_CANDIDATES)))
		{
			row(out, (Object[]) ROLL_CANDIDATE_COLUMNS);
			for (var unit : units.values())
			{
				if (!ready.contains(unit.id)) { continue; }
				for (Stage stage : Stage.values())
				{
					final var candidates = stageCandidates(unit, stage).stream()
						.sorted(Comparator.comparing(p -> !ordered.contains(key(p)))).toList();
					for (var candidate : candidates)
					{
						final var key = key(candidate);
						result.add(key);
						row(out, unit.id, stage, key.driver(), key.fixture(),
							orderSeed(index, stage, key.execution(), key.fixture(), key.driver(), 0),
							secondsByFixture.get(key.fixture()), String.join("|", candidate.strata()));
					}
					counts.merge("stockRollConditionalCandidatePreparations/" + stage, candidates.size(), Integer::sum);
				}
			}
		}
		return result;
	}

	private void writePreparedRanks(Set<OrderKey> primary, Set<OrderKey> reserve, Set<OrderKey> calibration) throws IOException
	{
		final var bound = new TreeMap<String, AcademyNativeWorkWave072.RankOrder>();
		final var jobs = new java.util.EnumMap<Stage, Integer>(Stage.class);
		int lowChance = 0, additionalReserves = 0;
		for (var orders : List.of(primary, reserve, calibration))
		{
			for (var order : orders)
			{
				if (order.execution() != Execution.PRIMITIVE) { continue; }
				final var rank = qualifiedRanks.get(order.driver());
				if (rank == null) { continue; }
				require(rank.fixture().equals(order.fixture()) && !protectedFixtures.contains(order.fixture()), "exact prepared primitive fixture");
				bound.put(order.driver(), rank);
				if (orders == primary)
				{
					jobs.merge(order.stage(), 1, Integer::sum);
					if (rank.successUpperBound() <= .5) { lowChance++; }
				}
				else if (orders == reserve) { additionalReserves++; }
			}
		}
		try (var out = writer(this.out.resolve(PREPARED_RANKS)))
		{
			row(out, (Object[]) PREPARED_RANK_COLUMNS);
			for (var entry : bound.entrySet())
			{
				final var rank = entry.getValue();
				row(out, entry.getKey(), rank.fixture(), rank.inputs(), String.join(",", rank.laws()), rank.successUpperBound());
			}
		}
		for (var stage : Stage.values()) { counts.put("preparedRankPrimary/" + stage, jobs.getOrDefault(stage, 0)); }
		counts.put("preparedRankPrimaryAtMostHalf", lowChance);
		counts.put("preparedRankAdditionalReserves", additionalReserves);
		counts.put("preparedRankBoundDrivers", bound.size());
	}

	private RollBudget shareRollOrders(BufferedWriter work, BufferedWriter strata, Map<OrderKey, Order> orders,
		Set<String> reservedRollUnits) throws IOException
	{
		final var byFamily = new HashMap<String, List<Probe>>();
		final var rollUnits = new HashMap<String, Unit>();
		for (var unit : units.values()) { if (unit.work == Work.STOCK_ROLL) { rollUnits.put(unit.id, unit); } }
		for (var entry : orders.entrySet())
		{
			final var probe = entry.getValue().probe();
			final String family = rollByDriver.get(probe.id());
			if (entry.getKey().replicate() == 0 && probe.execution() == Execution.PRIMITIVE && family != null)
			{
				final var candidate = rollUnits.get(family).pool.get(probe.fixture());
				// A shared physical order must measure the exact rank from this proof unit.
				if (candidate != null && candidate.id().equals(probe.id()))
				{
					byFamily.computeIfAbsent(family, unused -> new ArrayList<>()).add(candidate.stage() == probe.stage()
						? candidate : new Probe(candidate.id(), candidate.fixture(), probe.stage(), candidate.execution(), candidate.strata()));
				}
			}
		}
		int families = 0, fullyReserved = 0, sharedOrders = 0, addedOrders = 0;
		long missingSamples = 0, missingStrata = 0;
		for (var unit : units.values())
		{
			if (unit.work != Work.STOCK_ROLL) { continue; }
			families++;
			boolean complete = true;
			for (var stage : Stage.values())
			{
				final var available = byFamily.getOrDefault(unit.id, List.of()).stream().filter(p -> p.stage() == stage).toList();
				final var chosen = reserve(unit, orders.keySet(), available);
				// Reuse this phase's physical experiments first. Fill the remaining panel
				// with distinct recipes from the same predeclared proof unit.
				fillReservations(unit, orders.keySet(), stageCandidates(unit, stage), chosen);
				final var witnesses = new HashMap<String, String>();
				for (var p : chosen.values())
				{
					final var previous = orders.get(key(p));
					if (previous == null)
					{
						orders.put(key(p), new Order(p, new TreeSet<>(Set.of(unit.id))));
						addedOrders++;
					}
					else
					{
						previous.units().add(unit.id);
						sharedOrders++;
					}
					for (var feature : p.strata()) { witnesses.putIfAbsent(feature, p.fixture()); }
				}
				for (var feature : unit.scope) { row(strata, unit.id, stage, feature, witnesses.getOrDefault(feature, "-")); }
				final int deficit = Math.max(0, unit.minimum - chosen.size());
				final int uncovered = unit.scope.size() - witnesses.size();
				complete &= deficit == 0 && uncovered == 0;
				missingSamples += deficit;
				missingStrata += uncovered;
				row(work, unit.id, unit.work, unit.contract, unit.members, unit.minimum, 1, stage, chosen.size(), chosen.size(),
					deficit, uncovered, "UNQUALIFIED", admission(unit.work));
			}
			if (complete)
			{
				fullyReserved++;
				reservedRollUnits.add(unit.id);
			}
		}
		return new RollBudget(families, fullyReserved, sharedOrders, addedOrders, missingSamples, missingStrata);
	}

	private List<Probe> stageCandidates(Unit unit, Stage stage)
	{
		return unit.pool.values().stream().filter(p -> repairedPhases.getOrDefault(p.fixture(), p.stage()) == stage)
			.map(p -> p.stage() == stage ? p : new Probe(p.id(), p.fixture(), stage, p.execution(), p.strata()))
			.sorted(Comparator.comparingInt(this::statusCasts).thenComparing(Comparator.comparingInt(this::reservationShares).reversed())).toList();
	}

	private int statusCasts(Probe probe) { return scenes.get(probe.fixture()).statusCasts(); }

	private List<Probe> dispatchAdmissionCandidates(Unit unit, List<Probe> candidates)
	{
		if (unit.work != Work.APPLICABILITY || !(unit.contract.startsWith("dispatch/") || AcademyStockDispatch072.covers(unit.contract)))
		{ return candidates; }
		// Test dispatch with independent witnesses that can open without a separate status cast.
		// The exact status program and its outcome retain their own obligations.
		final var ordinary = candidates.stream().filter(p -> statusCasts(p) == 0 && !recipientStatusFixtures.contains(p.fixture())).toList();
		final var pool = coversPanel(unit, ordinary) ? ordinary : candidates;
		final var predictable = pool.stream().filter(p -> !scenes.get(p.fixture()).unresolvedOpeningGear()).toList();
		// An unproved paperdoll must not stand in for an otherwise available witness of dispatch.
		return coversPanel(unit, predictable) ? predictable : pool;
	}

	private static boolean coversPanel(Unit unit, List<Probe> candidates)
	{
		return candidates.size() >= unit.minimum && candidates.stream().flatMap(p -> p.strata().stream())
			.collect(java.util.stream.Collectors.toSet()).containsAll(unit.scope);
	}

	private int reservationShares(Probe probe)
	{
		return reservationShares.get(probe.execution()).get(probe.id());
	}

	private Map<String, Probe> reserve(Unit unit, Set<OrderKey> alreadyOrdered, List<Probe> remaining)
	{
		final var chosen = new TreeMap<String, Probe>();
		fillReservations(unit, alreadyOrdered, remaining, chosen);
		return chosen;
	}

	private static void reserveConditionAlternatives(Map<String, Probe> chosen, List<Probe> candidates)
	{
		final var twice = new HashSet<String>();
		final var once = new HashSet<String>();
		for (var probe : chosen.values())
		{
			for (String feature : probe.strata()) { if (!once.add(feature)) { twice.add(feature); } }
		}
		once.removeAll(twice);
		final int limit = AcademyAdaptivePlanner.discoveryAttemptLimit();
		// A failed preparation may use a predeclared distinct recipe that witnesses the same condition.
		for (var probe : candidates)
		{
			if (chosen.size() >= limit || once.isEmpty()) { break; }
			if (!java.util.Collections.disjoint(once, probe.strata()) && chosen.putIfAbsent(probe.fixture(), probe) == null)
			{ once.removeAll(probe.strata()); }
		}
		for (var probe : candidates)
		{
			if (chosen.size() >= limit) { break; }
			chosen.putIfAbsent(probe.fixture(), probe);
		}
	}


	private void fillReservations(Unit unit, Set<OrderKey> alreadyOrdered, List<Probe> remaining, Map<String, Probe> chosen)
	{
		fillReservations(unit, probe -> alreadyOrdered.contains(key(probe)), this::reusableFixture, remaining, chosen);
	}

	static void fillReservations(Unit unit, Predicate<Probe> alreadyOrdered, Predicate<Probe> retained,
		List<Probe> remaining, Map<String, Probe> chosen)
	{
		final var uncovered = new HashSet<>(unit.scope);
		for (var selected : chosen.values()) { uncovered.removeAll(selected.strata()); }
		while (!uncovered.isEmpty())
		{
			Probe next = null;
			int best = 0;
			int bestReuse = -1;
			for (var candidate : remaining)
			{
				int gain = 0;
				for (String feature : candidate.strata()) { if (uncovered.contains(feature)) { gain++; } }
				if (gain == 0) { continue; }
				final int reuse = alreadyOrdered.test(candidate) ? 2 : retained.test(candidate) ? 1 : 0;
				// Cover named conditions at the lowest incremental physical cost before adding a new job.
				if (reuse > bestReuse || reuse == bestReuse && gain > best)
				{
					next = candidate;
					best = gain;
					bestReuse = reuse;
				}
			}
			if (next == null) { break; }
			chosen.put(next.fixture(), next);
			uncovered.removeAll(next.strata());
		}
		// Reuse evidence and orders first, preferring fewer status casts within each equal-cost option.
		for (var candidate : remaining)
		{
			if (chosen.size() >= unit.minimum) { break; }
			if (alreadyOrdered.test(candidate)) { chosen.putIfAbsent(candidate.fixture(), candidate); }
		}
		for (var candidate : remaining)
		{
			if (chosen.size() >= unit.minimum) { break; }
			if (retained.test(candidate)) { chosen.putIfAbsent(candidate.fixture(), candidate); }
		}
		for (var candidate : remaining)
		{
			if (chosen.size() >= unit.minimum) { break; }
			chosen.putIfAbsent(candidate.fixture(), candidate);
		}
	}

	private int reserveAdmission(BufferedWriter out, Unit unit, Map<String, Probe> chosen, List<Probe> candidates,
		Set<OrderKey> reserveJobs, boolean eventReserve) throws IOException
	{
		final var used = new HashSet<>(chosen.keySet());
		int count = 0;
		for (var primary : chosen.values())
		{
			if (!eventReserve && statusCasts(primary) == 0) { continue; }
			for (var alternate : candidates)
			{
				if (!alternate.strata().containsAll(primary.strata()) || !used.add(alternate.fixture())) { continue; }
				final var order = key(alternate);
				row(out, unit.id, order.stage(), primary.fixture(), order.driver(), order.fixture(),
					orderSeed(index, order.stage(), order.execution(), order.fixture(), order.driver(), 0), secondsByFixture.get(order.fixture()));
				reserveJobs.add(order);
				count++;
				break;
			}
		}
		return count;
	}

	private boolean reusableFixture(Probe probe)
	{
		final var issue = issuedFixtures.get(probe.fixture());
		if (probe.stage() != Stage.FIT || issue == null || issue.stage() != Stage.FIT) { return false; }
		return probe.execution() == Execution.PRIMITIVE ? issue.scope().equals(fitScope)
			: probe.arms() == 2 && issue.scope().equals(policyFitScope);
	}

	private List<Need> reserveOpponentRepresentatives(Path programme, List<Need> residual) throws IOException
	{
		final var wanted = new TreeMap<String, Set<Stage>>();
		final var healthWanted = new TreeMap<String, Set<Stage>>();
		for (var need : residual)
		{
			if (!opponentRepresentativeWork(need.unit().work)) { continue; }
			final var pool = need.unit().pool.values();
			final var issued = withheldOpponentTemplates.getOrDefault(need.unit(), List.of());
			final var sources = java.util.stream.Stream.concat(pool.stream().filter(probe -> !fixedPhaseFixtures.contains(probe.fixture())), issued.stream())
				.filter(need::admits)
				.filter(probe -> opponentSource(probe, need.stage(), need.unit().work)).distinct().limit(OPPONENT_TEMPLATE_LIMIT).toList();
			for (var probe : sources)
			{ wanted.computeIfAbsent(probe.id(), unused -> java.util.EnumSet.noneOf(Stage.class)).add(need.stage()); }
			java.util.stream.Stream.concat(pool.stream(), issued.stream()).filter(need::admits)
				.filter(probe -> startingHealthSource(probe, need.unit().work)).distinct().limit(OPPONENT_TEMPLATE_LIMIT)
				.forEach(probe -> healthWanted.computeIfAbsent(probe.id(), unused -> java.util.EnumSet.noneOf(Stage.class)).add(need.stage()));
		}
		final var candidates = new TreeMap<String, Recipe>();
		final var members = new HashMap<String, List<Membership>>();
		if (!wanted.isEmpty() || !healthWanted.isEmpty())
		{
			for (var unit : units.values())
			{
				if (!opponentRepresentativeWork(unit.work)) { continue; }
				java.util.stream.Stream.concat(unit.pool.values().stream(), withheldOpponentTemplates.getOrDefault(unit, List.of()).stream())
					.filter(probe -> wanted.containsKey(probe.id()) || healthWanted.containsKey(probe.id())).forEach(probe ->
						members.computeIfAbsent(probe.id(), unused -> new ArrayList<>()).add(new Membership(unit, probe)));
			}
			final var baseline = AcademyProgram070.visitDriverRecipes(programme,
				parent -> wanted.containsKey(parent.id()) || healthWanted.containsKey(parent.id()), (parent, recipe) ->
			{
				if (recipe != null) { candidates.put(parent.id(), recipe); }
			});
			require(baseline.index().equals(index), "opponent inputs use the accepted stock fixture source");
		}
		int policyAdded = 0, mechanicalAdded = 0;
		int policyFromWithheld = 0, mechanicalFromWithheld = 0;
		int partyLoadoutAdded = 0;
		int npcCastSourceAdded = 0;
		int npcCastPartyMemberAdded = 0;
		int healthAdded = 0;
		int healthBoundaryAdded = 0;
		int afterOpponent = residual.size();
		try (var writer = writer(out.resolve(AcademyInitialPolicyFixtures072.FILE)))
		{
			row(writer, (Object[]) AcademyInitialPolicyFixtures072.COLUMNS);
			if (!candidates.isEmpty())
			{
				final var stock = new AcademyInitialPolicyFixtures072();
				for (int pass = 0; pass < 3; pass++)
				{
					final boolean startingHealth = pass > 0;
					final boolean healthBoundary = pass == 2;
					final var phaseRequests = startingHealth ? healthWanted : wanted;
					for (var request : phaseRequests.entrySet())
					{
						final var recipe = candidates.get(request.getKey());
						if (recipe == null) { continue; }
						final var parent = AcademyObjectivePlan.decode(request.getKey());
						final var opponents = startingHealth ? List.<AcademyInitialPolicyFixtures072.Choice>of() : stock.choices(recipe);
						final var profile = scenes.get(parent.fixturePin());
						for (Stage stage : request.getValue())
						{
							final var edges = members.get(parent.id()).stream().filter(edge -> startingHealth
								? startingHealthSource(edge.probe(), edge.unit().work) : opponentSource(edge.probe(), stage, edge.unit().work)).toList();
							int contributed = 0;
							final var choices = healthBoundary ? AcademyInitialPolicyFixtures072.additionalStartingHealthChoices(recipe, stage)
								: startingHealth ? AcademyInitialPolicyFixtures072.startingHealthChoices(recipe, stage) : opponents;
							for (var replacement : choices)
							{
								if (contributed == OPPONENT_FIXTURES_PER_TEMPLATE || edges.stream().noneMatch(edge -> lacksWitness(edge, stage))) { break; }
								final var variant = stock.substitute(parent, recipe, replacement, stage);
								if (variant == null || !profile.equals(scene(variant))) { continue; }
								final String fixture = Job.fixturePin(variant);
								final String state = AcademyInitialPolicyFixtures072.statePin(variant);
								if (scenes.containsKey(fixture) || protectedFixtures.contains(fixture) || fixedPhaseFixtures.contains(fixture)
									|| policyCombatStates.contains(state)) { continue; }
								final String id = AcademyInitialRepresentative072.driver(parent, variant);
								if (parent.component() && !bindRepresentative(parent, variant, id)) { continue; }
								policyCombatStates.add(state);
								fixedPhaseFixtures.add(fixture);
								scenes.put(fixture, profile);
								secondsByFixture.put(fixture, (short) variant.durationSeconds());
								final boolean withheld = protectedFixtures.contains(parent.fixturePin()) || historicalDrivers.contains(parent.id())
									|| issuedFixtures.containsKey(parent.fixturePin());
								if (healthBoundary) { healthBoundaryAdded++; }
								else if (startingHealth) { healthAdded++; }
								else if (parent.component())
								{
									mechanicalAdded++;
									if (withheld) { mechanicalFromWithheld++; }
								}
								else
								{
									policyAdded++;
									if (withheld) { policyFromWithheld++; }
								}
								for (var edge : edges)
								{
									final var probe = new Probe(id, fixture, stage, edge.probe().execution(), edge.probe().strata());
									edge.unit().pool.put(fixture, probe);
									edge.unit().count(probe, stage, 1);
								}
								row(writer, id, parent.id(), stage, replacement.variation(), replacement.slot(), replacement.value());
								if (replacement.variation() == AcademyInitialPolicyFixtures072.Variation.PARTY_LOADOUT) { partyLoadoutAdded++; }
								if (replacement.variation() == AcademyInitialPolicyFixtures072.Variation.NPC_CAST_SOURCE) { npcCastSourceAdded++; }
								if (replacement.variation() == AcademyInitialPolicyFixtures072.Variation.NPC_CAST_PARTY_MEMBER) { npcCastPartyMemberAdded++; }
								contributed++;
							}
						}
					}
					if (!startingHealth) { afterOpponent = (int) residual.stream().filter(Need::open).count(); }
				}
			}
		}
		counts.put("mechanicalOpponentRepresentativesReserved", mechanicalAdded);
		counts.put("mechanicalOpponentRepresentativesDerivedFromWithheldPrimary", mechanicalFromWithheld);
		counts.put("policyRepresentativesReserved", policyAdded);
		counts.put("policyRepresentativesDerivedFromWithheldPrimary", policyFromWithheld);
		counts.put("stockPartyLoadoutRepresentativesReserved", partyLoadoutAdded);
		counts.put("stockNpcCastSourceRepresentativesReserved", npcCastSourceAdded);
		counts.put("stockNpcCastPartyMembersReserved", npcCastPartyMemberAdded);
		counts.put("stockStartingHealthRepresentativesReserved", healthAdded);
		counts.put("stockStartingHealthBoundaryReserves", healthBoundaryAdded);
		counts.put("stockStartingHealthRequirementsBefore", afterOpponent);
		return residual.stream().filter(Need::open).toList();
	}

	private boolean startingHealthSource(Probe probe, Work work)
	{
		return probe.execution() == Execution.PRIMITIVE && representativeWork(work)
			&& scenes.containsKey(probe.fixture()) && !qualifiedRanks.containsKey(probe.id());
	}

	private static boolean opponentRepresentativeWork(Work work)
	{
		return work == Work.POLICY || representativeWork(work);
	}

	private boolean opponentSource(Probe probe, Stage stage, Work work)
	{
		if (probe.execution() != Execution.PRIMITIVE) { return policySource(probe, stage); }
		final var profile = scenes.get(probe.fixture());
		if (profile != null && profile.executor().startsWith("NPC_CAST/"))
		{
			return work == Work.APPLICABILITY && AcademyInitialComposition072.ordinarySource(AcademyObjectivePlan.decode(probe.id()))
				&& !qualifiedRanks.containsKey(probe.id());
		}
		return profile != null && profile.ordinaryCallbackTrace() && AcademyInitialComposition072.ordinarySource(AcademyObjectivePlan.decode(probe.id()))
			&& !qualifiedRanks.containsKey(probe.id());
	}

	private boolean policySource(Probe probe, Stage stage)
	{
		final var profile = scenes.get(probe.fixture());
		return profile != null && profile.ordinaryCallbackTrace() && (probe.execution() == Execution.POLICY_EPISODE
			|| probe.execution() == Execution.COMPARISON && (stage == Stage.FIT
				|| probe.execution().hasIndependentPolicyRoute(AcademyObjectivePlan.decode(probe.id()), stage)));
	}

	private static String admission(Work work)
	{
		return switch (work)
		{
			case APPLICABILITY -> "STOCK_GUARD_AND_NATIVE_ADMISSION";
			case COMPOSITION -> "ORDERED_STOCK_OPERATOR_PARITY";
			case MECHANICAL_LAW -> "CONDITIONAL_NATIVE_DISTRIBUTION";
			case POLICY -> "NATIVE_UTILITY_AND_INDEPENDENT_FROZEN_POLICY";
			case STOCK_COMPOSITION -> "ONE_STOCK_CALLBACK_AT_ADMITTED_SINGLETON_TARGET";
			case STOCK_EFFECT_PROGRAM -> AcademyInitialComposition072.STOCK_PROGRAM;
			case STOCK_ROLL -> "NATIVE_FIRST_RECIPIENT_ROLL_CALIBRATION";
			case PRIVATE_EXECUTOR -> AcademyInitialPrivateDispatch072.VERSION;
			case STOCK_GUARD -> AcademyInitialPrivateDispatch072.STOCK_GUARD;
			case STOCK_SETUP_INPUT -> AcademyInitialSetupInputs072.CONTRACT;
			case STOCK_NUMERIC_STATE -> AcademyConditionalEffects072.SCHEMA;
			case UNAVAILABLE_EXECUTOR -> "NO_ISOLATED_NATIVE_EXECUTOR";
			case DEFERRED_BY_EXECUTOR -> "REQUIRES_UNAVAILABLE_NATIVE_EXECUTOR";
		};
	}

	static Stage stage(String fixture)
	{
		return Stage.values()[Integer.parseInt(fixture.substring(0, 4), 16) % Stage.values().length];
	}

	private Stage issuedStage(String fixture, Stage otherwise)
	{
		final var issue = issuedFixtures.get(fixture);
		return issue == null ? otherwise : issue.stage();
	}

	private static OrderKey key(Probe p) { return new OrderKey(p.stage(), p.execution(), p.fixture(), p.id(), 0); }

	static long orderSeed(String index, Stage stage, Execution execution, String fixture, String driver, int replicate)
	{
		final String order = String.join("\n", SCHEMA, index, stage.name(), execution.name(), fixture, driver, Integer.toString(replicate));
		return Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(order).substring(0, 16), 16);
	}

	private static Map<String, Lane> readLanes(Path path) throws IOException
	{
		final var result = new HashMap<String, Lane>();
		try (var in = reader(path))
		{
			header(in, "driver", "fixture", "existingWork", "hypothesis", "family", "route", "nativeOnModelRefusal");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && result.putIfAbsent(f[0], new Lane(f[1], f[2])) == null, "unique discovery frontier member");
			}
		}
		require(result.size() == AcademyProgram070.DRIVER_COUNT, "full frontier");
		return result;
	}

}
