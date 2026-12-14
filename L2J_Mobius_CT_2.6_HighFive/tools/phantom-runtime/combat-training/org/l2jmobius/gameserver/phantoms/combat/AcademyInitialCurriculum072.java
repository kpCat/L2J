package org.l2jmobius.gameserver.phantoms.combat;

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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/**
 * A prospective initial curriculum. Native orders sample a stock operation, its composition
 * boundary, or a policy. Catalogue members remain inputs and retain their original provenance.
 */
public final class AcademyInitialCurriculum072
{
	static final String SCHEMA = "ACADEMY_INITIAL_CURRICULUM/1";
	static final String ORDERS = "stage\texecution\tdriver\tfixture\treplicate\tseed\tarms\trecipeSeconds\tunits";
	private static final String[] DRIVER_COLUMNS = { "driver", "fixture", "levelMin", "levelMax", "distance", "source",
		"firstRank", "secondRank", "definitionObligation", "contextObligation", "candidateRules", "nativeObligation",
		"diagnosticFamily", "geometryWitness" };
	private static final List<String> FILES = List.of("initial-members.tsv.gz", "initial-units.tsv", "initial-orders.tsv",
		"initial-strata.tsv", "original-blind.tsv", "pvp-frames.tsv", "retained-feedback.tsv", "stock-programs.tsv");
	private static final int JOBS_PER_HOUR = 206, UTILIZATION_PERCENT = 80;
	private static final int PARITY_FIXTURES = 2;

	enum Stage { FIT, QUALIFICATION, BLIND }
	enum Work { MECHANICAL_LAW, COMPOSITION, APPLICABILITY, POLICY }
	enum Execution
	{
		PRIMITIVE, EFFECT_OBSERVATION, COMPARISON, PVP_COMPARISON, POLICY_EPISODE;

		int arms() { return this == PRIMITIVE || this == EFFECT_OBSERVATION ? 1 : 2; }
	}

	private record Lane(String fixture, String work) { }
	private record Probe(String id, String fixture, Stage stage, Execution execution, List<String> strata)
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
	private record Budget(long separate, long joint, long repeats, long missing, long strata, long originalBlind, long historyReserve,
		Map<Execution, Long> scheduledByRoute, Map<Execution, Long> recipeSecondsByRoute) { }

	private static final class Unit
	{
		final Work work;
		final String contract;
		final String id;
		final int minimum;
		final int arms;
		final Set<String> scope = new TreeSet<>();
		final Map<String, Probe> pool = new TreeMap<>();
		final Set<String> members = new HashSet<>();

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
			members.add(probe.id());
			scope.addAll(probe.strata());
			if (protectedFixture) { return; }
			pool.putIfAbsent(probe.fixture(), probe);
		}
	}

	private final Map<String, Unit> units = new TreeMap<>();
	private final Set<String> protectedFixtures = new HashSet<>();
	private final Map<String, Lane> lanes;
	private final Map<String, RankProgram> programs = new TreeMap<>();
	private final Map<String, Scene> scenes = new HashMap<>();
	private final Map<String, Short> secondsByFixture = new HashMap<>();
	private final List<String[]> feedback = new ArrayList<>();
	private final Map<String, Integer> counts = new TreeMap<>();
	private final List<String[]> originalBlind = new ArrayList<>();
	private final Map<String, String> blindPins = new TreeMap<>();
	private final Set<String> historicalDrivers = new HashSet<>();
	private final String index;
	private final Path out;
	private long discoveries, comparisons, modelOnly, accepted, nativeHistoryCandidates;

	private record Scene(List<String> strata, String encounter, String policyContext) { }
	private record RankProgram(String route, List<String> operators, List<AcademyMechanics.Binding> bindings,
		List<AcademyMechanisticModel.Rule> rules) { }

	public static void main(String[] args) throws Exception
	{
		require(args.length == 9, "<owned run> <catalogue> <catalogue SHA> <source wave> <wave SHA> <programme> <new output name>"
			+ " <applicability feedback plan> <feedback plan SHA>");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var catalogue = AcademyCampaign.plain(Path.of(args[1]));
		final var wave = AcademyCampaign.plain(Path.of(args[3]));
		require(args[6].matches("[a-z][a-z0-9-]{0,39}"), "new curriculum name");
		final var original = manifest(catalogue, args[2], "ACADEMY_FACTORIZED_PLAN/25");
		final var source = manifest(wave, args[4], "ACADEMY_NATIVE_WORK_WAVE/1");
		final var compiler = new AcademyInitialCurriculum072(catalogue, original, wave, source, root.resolve(args[6]));
		compiler.bindFeedback(AcademyCampaign.plain(Path.of(args[7])), args[8], source, args[4]);
		final var game = AcademyCampaign.plain(Path.of("."));
		final var environment = field(source, "environment").split("\t", -1);
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& game.startsWith(root) && !game.equals(root) && environment.length == 3 && environment[0].equals(AcademyKnowledge.enginePin())
			&& environment[1].equals(AcademyKnowledge.stockPin(game, true)), "exact isolated stock definition reader");
		AcademyCampaign.loadCatalogueStock(game, true);
		try
		{
			compiler.bindScenes(AcademyCampaign.plain(Path.of(args[5])));
			compiler.compile(catalogue, original, source, args[2], args[4], args[8]);
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		finally { ThreadPool.shutdown(); }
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
		final var baseline = AcademyProgram070.visitDriverRecipes(program, objective ->
		{
			final var lane = lanes.get(objective.id());
			return lane != null && !Set.of("STOCK_COMPLETE", "ACCEPTED_BOUNDARY", "INDEPENDENT_BLIND").contains(lane.work());
		}, (objective, recipe) ->
		{
			if (recipe == null) { return; }
			final var fixture = objective.fixturePin();
			secondsByFixture.putIfAbsent(fixture, (short) recipe.durationSeconds());
			scenes.computeIfAbsent(fixture, unused -> scene(recipe));
		});
		require(baseline.index().equals(index), "original recipes from the accepted index");
		accepted = baseline.closed();
	}

	private static Scene scene(Recipe recipe)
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
		return new Scene(List.copyOf(features), setup.encounter(), AcademyNativeEpisode.stockPolicyContext(setup));
	}

	private AcademyInitialCurriculum072(Path catalogue, List<String> original, Path wave, List<String> source, Path out) throws IOException
	{
		this.out = out;
		index = field(source, "index");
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

	private void compile(Path catalogue, List<String> original, List<String> source, String cataloguePin, String wavePin, String feedbackPin)
		throws IOException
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
		final var pvpFrames = pvp(table(catalogue, original, "pvp-decision-plan.tsv"));
		final var budget = schedule();
		try (var findings = writer(out.resolve("retained-feedback.tsv")))
		{
			row(findings, "driver", "fixture", "outcome", "observedMilestone", "previousObligation", "nativeObservation");
			for (var item : feedback) { row(findings, (Object[]) item); }
		}
		try (var ranks = writer(out.resolve("stock-programs.tsv")))
		{
			row(ranks, "exactRank", "targetRoute", "candidateFunctions", "ordinal", "operator", "statDependencies");
			for (var entry : programs.entrySet())
			{
				final var program = entry.getValue();
				if (program.bindings().isEmpty()) { row(ranks, entry.getKey(), program.route(), program.rules(), "-", "-", "[]"); }
				for (int i = 0; i < program.bindings().size(); i++)
				{
					final var binding = program.bindings().get(i);
					row(ranks, entry.getKey(), program.route(), program.rules(), binding.ordinal(), program.operators().get(i), binding.statDependencies());
				}
			}
		}
		final var pending = out.resolve("summary.pending.tsv");
		try (var summary = writer(pending))
		{
			row(summary, SCHEMA);
			row(summary, "index", index);
			row(summary, "environment", field(source, "environment"));
			row(summary, "compiler", AcademyCampaign.trainerPin());
			row(summary, "catalogue", cataloguePin);
			row(summary, "sourceWave", wavePin);
			row(summary, "applicabilityFeedback", feedbackPin, feedback.size());
			row(summary, "scope", discoveries + comparisons, discoveries, comparisons);
			row(summary, "acceptedActualClosures", accepted);
			row(summary, "existingStockOnly", modelOnly);
			row(summary, "modelInputsToEvaluate", discoveries);
			row(summary, "distinctReadOnlyStockRankPrograms", programs.size());
			row(summary, "mechanicalContract", "EXACT_SOURCE_AND_TARGET_BEFORE_FUNCTION,GUARDED_COMPOSITION_BEFORE_SETTLEMENT");
			row(summary, "applicabilityContract", "EACH_ADMISSION_DEPENDENCY_REQUIRED_AT_ACTUAL_VALUES");
			row(summary, "policyContract", "NATIVE_PAIRED_UTILITY_AND_INDEPENDENT_FROZEN_POLICY_REQUIRED");
			row(summary, "independentOriginalBlind", originalBlind.size());
			row(summary, "historicalDriverStatesRetained", historicalDrivers.size());
			row(summary, "historicalCandidatesExcludedFromResampling", nativeHistoryCandidates);
			row(summary, "pvpDecisionFrames", pvpFrames);
			row(summary, "hypothesizedProofUnits", units.size());
			row(summary, "plannedEligibleUnitsIfEachOrderSucceeds", budget.joint());
			row(summary, "plannedEligibleWithSeparateOrders", budget.separate());
			row(summary, "independentSeedReplicateJobsWithinSinglePhase", budget.repeats());
			row(summary, "missingPhaseMinimumJobs", budget.missing());
			row(summary, "missingNamedStratumWitnessSlots", budget.strata());
			row(summary, "originalBlindFullCycleReserve", budget.originalBlind());
			row(summary, "historyFullCycleReserveExcludingOriginalBlind", budget.historyReserve());
			final long planned = budget.joint() + budget.originalBlind();
			row(summary, "conditionalInitialJobsBeforeOpenTerms", planned);
			row(summary, "conditionalInitialDaysAtHistoricalRate", planned * 100d / (24L * JOBS_PER_HOUR * UTILIZATION_PERCENT));
			row(summary, "conditionalWithMinimumFixtureDeficitAndFullHistoryReserve", planned + budget.missing() + budget.historyReserve());
			row(summary, "conditionalIfEveryMissingStratumNeedsANewJob", planned + budget.missing() + budget.historyReserve() + budget.strata());
			row(summary, "capacity14Days", 14L * 24 * JOBS_PER_HOUR * UTILIZATION_PERCENT / 100);
			row(summary, "rateAssumption", JOBS_PER_HOUR, UTILIZATION_PERCENT, "HISTORICAL_MIX_ONLY");
			row(summary, "requiredFurtherWork", "MISSING_FIXTURES,GUARD_PARITY,MECHANICAL_AND_POLICY_QUALIFICATION,REFUSALS,RETRIES,UNSUPPORTED_MODEL_INPUTS");
			row(summary, "resolvedNativeJobsRemoved", 0);
			row(summary, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(summary, "verifiedRows", 0);
			for (var mode : Execution.values())
			{
				row(summary, "nativeJobsAndConfiguredSceneSeconds", mode, budget.scheduledByRoute().getOrDefault(mode, 0L),
					budget.recipeSecondsByRoute().getOrDefault(mode, 0L));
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
			route = discovery ? "MECHANICAL_PROGRAM" : "TACTICAL_POLICY";
			require(scenes.containsKey(fields[1]), "exact scene for prospective work");
			if (historicalDrivers.contains(objective.id())) { nativeHistoryCandidates++; }
			if (discovery)
			{
				mechanical(objective, fields, primary, proof);
			}
			else { policy(objective, fields[12], proof); }
			policyEpisode(objective, scenes.get(fields[1]), proof);
		}
		counts.merge(objective.domain() + "/" + route, 1, Integer::sum);
		row(out, objective.id(), fields[1], lane.work(), route, primary.rules(), fields[6] + "," + fields[7], String.join(",", proof), "NONE");
	}

	private static RankProgram program(String key)
	{
		final int separator = key.indexOf(':');
		final int id = Integer.parseInt(key.substring(0, separator)), rank = Integer.parseInt(key.substring(separator + 1));
		final var skill = AcademyMechanisticModel.rank(id, rank);
		if (skill == null)
		{
			return new RankProgram(id == 0 ? "BASIC_OR_SCENE" : "EXACT_STOCK_RANK_UNAVAILABLE", List.of(), List.of(), List.of());
		}
		final var bindings = AcademyMechanics.bindings(skill);
		final var operators = bindings.stream().map(b -> String.join("/", String.valueOf(b.scope()), b.handler(), b.type().name(),
			b.mechanism().name(), b.execution().name())).toList();
		final var target = String.join("/", skill.getTargetType().name(), Boolean.toString(skill.isActive()),
			Boolean.toString(skill.hasCastPreconditions()), Boolean.toString(skill.hasItemCastPreconditions()));
		return new RankProgram(target, operators, bindings, AcademyMechanisticModel.candidates(skill, bindings));
	}

	private void mechanical(Objective objective, String[] fields, RankProgram program, List<String> proof)
	{
		final var bindings = program.operators();
		final var scene = scenes.get(fields[1]);
		final var actualInputs = strata(objective);
		final var probe = new Probe(objective.id(), fields[1], stage(fields[1]), Execution.PRIMITIVE, actualInputs);
		final int minimum = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT);
		final var operations = new TreeSet<String>();
		operations.addAll(bindings);
		if (operations.isEmpty()) { operations.add(program.route() + "/" + fields[5] + "/" + scene.encounter()); }
		final var lawFeatures = new ArrayList<>(actualInputs);
		scene.strata().stream().filter(feature -> feature.startsWith("opponentLevel=") || feature.startsWith("paperdoll=")
			|| feature.startsWith("status=") || feature.startsWith("shot=")).forEach(lawFeatures::add);
		final var lawProbe = probe.within(List.copyOf(lawFeatures));
		for (String operation : operations) { add(Work.MECHANICAL_LAW, operation, lawProbe, minimum, proof); }
		// The admitted dispatch composes ordered handlers. Setup, targeting and legality are separate proof inputs.
		final String target = program.route();
		final var topology = actualInputs.stream().filter(f -> f.startsWith("participation=") || f.startsWith("opponents=")).toList();
		final var guardProbe = probe.within(topology);
		add(Work.COMPOSITION, target + "/" + String.join(">", operationsInOrder(bindings, operations)),
			guardProbe, PARITY_FIXTURES, proof);
		add(Work.APPLICABILITY, "dispatch/" + objective.domain() + "/" + fields[5] + "/" + target,
			guardProbe, PARITY_FIXTURES, proof);
		final var setup = scene.strata().stream().filter(f -> !f.startsWith("opponentLevel=")).toList();
		for (String condition : setup)
		{
			add(Work.APPLICABILITY, "setup/" + objective.domain() + "/" + condition, guardProbe, PARITY_FIXTURES, proof);
		}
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

	private void policyEpisode(Objective objective, Scene scene, List<String> proof)
	{
		if (scene.policyContext().isEmpty() || !AcademyNativeEpisode.stockPolicyContextSource(objective)) { return; }
		final var features = new ArrayList<>(strata(objective));
		features.addAll(scene.strata());
		features.add("layout=" + objective.leftSize() + "x" + objective.rightSize());
		final String contract = "STOCK_POLICY/" + scene.policyContext() + "/" + (objective.leftSize() == 1 ? "SOLO" : "PARTY");
		final var probe = new Probe(objective.id(), objective.fixturePin(), stage(objective.fixturePin()), Execution.POLICY_EPISODE, List.copyOf(features));
		add(Work.POLICY, contract, probe, AcademyAdaptivePlanner.eligibleJobsPerStage(Product.GROUP) / probe.arms(), proof);
	}

	private void policy(Objective objective, String diagnostic, List<String> proof) throws IOException
	{
		final var parts = diagnostic.split("/", 3);
		require(parts.length == 3 && parts[0].equals(Character.toString(objective.domain())), "tactical scope descriptor");
		final var strata = new ArrayList<>(strata(objective));
		strata.addAll(scenes.get(objective.fixturePin()).strata());
		strata.add("layout=" + parts[1]);
		final boolean paired = objective.product() != Product.EFFECT;
		final var probe = new Probe(objective.id(), objective.fixturePin(), stage(objective.fixturePin()),
			paired ? Execution.COMPARISON : Execution.EFFECT_OBSERVATION, List.copyOf(strata));
		add(Work.POLICY, parts[0] + "/" + parts[2], probe,
			AcademyAdaptivePlanner.eligibleJobsPerStage(objective.product()) / probe.arms(), proof);
	}

	private void add(Work work, String contract, Probe probe, int minimum, List<String> proof)
	{
		final var unit = units.computeIfAbsent(work + "\n" + contract, unused -> new Unit(work, contract, minimum, probe.arms()));
		unit.include(probe, protectedFixtures.contains(probe.fixture()) || historicalDrivers.contains(probe.id()));
		proof.add(unit.id);
	}

	private int pvp(Path source) throws IOException
	{
		int frames = 0;
		final var layouts = new HashSet<String>();
		final var compositions = new HashMap<String, Stage>();
		try (var in = reader(source); var out = writer(this.out.resolve("pvp-frames.tsv")))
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
				final var recipe = Job.decode(fields[9]).recipe();
				require(Job.fixturePin(recipe).equals(objective.fixturePin()) && objective.domain() == 'p' && !recipe.holdout()
					&& layouts.add(stage + "/" + fields[1]) && !protectedFixtures.contains(objective.fixturePin()), "unique independent PvP frame");
				final var previous = compositions.putIfAbsent(fields[5], stage);
				require(previous == null || previous == stage, "opponent roster never reused across phases");
				final var features = new ArrayList<>(strata(objective));
				features.addAll(scene(recipe).strata());
				features.add("layout=" + fields[1]);
				final var probe = new Probe(objective.id(), objective.fixturePin(), stage, Execution.PVP_COMPARISON, List.copyOf(features));
				secondsByFixture.putIfAbsent(probe.fixture(), (short) recipe.durationSeconds());
				final int minimum = AcademyAdaptivePlanner.eligibleJobsPerStage(objective.product()) / probe.arms();
				add(Work.POLICY, "p/" + objective.product() + "/DIRECT_OPENING", probe, minimum, new ArrayList<>());
				row(out, objective.id(), probe.fixture(), stage, fields[3], fields[4], fields[5], fields[9]);
				frames++;
			}
		}
		require(frames == 81 * Stage.values().length, "all directed PvP layouts");
		return frames;
	}

	private Budget schedule() throws IOException
	{
		final var orders = new TreeMap<OrderKey, Order>();
		long separate = 0, shortage = 0, uncoveredSlots = 0, original = 0, history = 0, repeats = 0;
		try (var work = writer(out.resolve("initial-units.tsv")); var strata = writer(out.resolve("initial-strata.tsv"));
			var holdouts = writer(out.resolve("original-blind.tsv")))
		{
			row(work, "unit", "work", "contract", "members", "minimumPerPhase", "arms", "stage", "distinctReservedFixtures", "reservedJobsPerArm",
				"missingMinimum", "unsampledStrata",
				"status", "admission");
			row(strata, "unit", "stage", "stratum", "witness");
			row(holdouts, "driver", "fitFixture", "blindFixture", "jobsPerStage");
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
			for (var unit : units.values())
			{
				for (Stage stage : Stage.values())
				{
					final var chosen = reserve(unit, stage, orders.keySet());
					final var witnesses = new HashMap<String, String>();
					for (var p : chosen.values())
					{
						for (String feature : p.strata()) { witnesses.putIfAbsent(feature, p.fixture()); }
					}
					for (String feature : unit.scope)
					{
						row(strata, unit.id, stage, feature, witnesses.getOrDefault(feature, "-"));
					}
					final int uncovered = unit.scope.size() - witnesses.size();
					final boolean statistical = unit.work == Work.MECHANICAL_LAW || unit.work == Work.POLICY;
					final var repeatsForUnit = statistical && !chosen.isEmpty() ? Math.max(0, unit.minimum - chosen.size()) : 0;
					final int reserved = chosen.size() + repeatsForUnit;
					final int missing = Math.max(0, unit.minimum - reserved);
					separate += (long) reserved * unit.arms;
					shortage += (long) missing * unit.arms;
					uncoveredSlots += (long) uncovered * unit.arms;
					row(work, unit.id, unit.work, unit.contract, unit.members.size(), unit.minimum,
						unit.arms, stage, chosen.size(), reserved, missing, uncovered, "UNQUALIFIED", admission(unit.work));
					for (var p : chosen.values())
					{
						final var order = orders.computeIfAbsent(key(p), unused -> new Order(p, new TreeSet<>()));
						order.units().add(unit.id);
					}
					if (repeatsForUnit == 0) { continue; }
					final var fixtures = List.copyOf(chosen.values());
					for (int i = 0; i < repeatsForUnit; i++)
					{
						final var p = fixtures.get(i % fixtures.size());
						final var key = new OrderKey(p.stage(), p.execution(), p.fixture(), p.id(), 1 + i / fixtures.size());
						if (!orders.containsKey(key)) { repeats += p.arms(); }
						orders.computeIfAbsent(key, unused -> new Order(p, new TreeSet<>())).units().add(unit.id);
					}
				}
			}
		}
		final var jobs = new java.util.EnumMap<Execution, Long>(Execution.class);
		final var seconds = new java.util.EnumMap<Execution, Long>(Execution.class);
		try (var work = writer(out.resolve("initial-orders.tsv")))
		{
			work.write(ORDERS);
			work.newLine();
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
			}
		}
		return new Budget(separate, jobs.values().stream().mapToLong(Long::longValue).sum(), repeats, shortage, uncoveredSlots, original, history, jobs, seconds);
	}

	private static Map<String, Probe> reserve(Unit unit, Stage stage, Set<OrderKey> alreadyOrdered)
	{
		final var chosen = new TreeMap<String, Probe>();
		final var remaining = unit.pool.values().stream().filter(p -> p.stage() == stage).toList();
		final var uncovered = new HashSet<>(unit.scope);
		while (!uncovered.isEmpty())
		{
			Probe next = null;
			int best = 0;
			boolean reused = false;
			for (var candidate : remaining)
			{
				int gain = 0;
				for (String feature : candidate.strata()) { if (uncovered.contains(feature)) { gain++; } }
				if (gain == 0 || gain < best) { continue; }
				final boolean shared = alreadyOrdered.contains(key(candidate));
				if (gain > best || shared && !reused)
				{
					next = candidate;
					best = gain;
					reused = shared;
				}
			}
			if (next == null) { break; }
			chosen.put(next.fixture(), next);
			uncovered.removeAll(next.strata());
		}
		final var candidates = remaining.stream().filter(p -> !chosen.containsKey(p.fixture()))
			.sorted(Comparator.<Probe, Boolean>comparing(p -> !alreadyOrdered.contains(key(p))).thenComparing(Probe::fixture)).iterator();
		while (chosen.size() < unit.minimum && candidates.hasNext())
		{
			final var p = candidates.next();
			chosen.put(p.fixture(), p);
		}
		return chosen;
	}

	private static String admission(Work work)
	{
		return switch (work)
		{
			case APPLICABILITY -> "STOCK_GUARD_AND_NATIVE_ADMISSION";
			case COMPOSITION -> "ORDERED_STOCK_OPERATOR_PARITY";
			case MECHANICAL_LAW -> "CONDITIONAL_NATIVE_DISTRIBUTION";
			case POLICY -> "NATIVE_UTILITY_AND_INDEPENDENT_FROZEN_POLICY";
		};
	}

	private static Stage stage(String fixture)
	{
		return Stage.values()[Integer.parseInt(fixture.substring(0, 4), 16) % Stage.values().length];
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

	private AcademyInitialCurriculum072() { throw new UnsupportedOperationException(); }
}
