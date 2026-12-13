package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Diagnostic FIT multicover over accepted observations. This route never writes a receipt or a checkpoint. */
public final class AcademyFitWorkload072
{
	private static final String SCHEMA = "ACADEMY_FIT_WORKLOAD/1";
	private static final String COST_SCHEMA = "ACADEMY_FIT_WORKLOAD/2";
	private static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT);

	private record Source(String course, String manifest, String boundary, int jobs, boolean terminal) { }
	private record Request(Source source, Job job, String request, String receipt)
	{
		String driver() { return "n-1" + AcademySemantic071.componentScene(AcademyObjectivePlan.decode(job.objectiveId())); }
		String provenance() { return source.manifest() + "/" + job.index() + "/" + receipt; }
	}
	private record Observation(double value, String legacy, String candidate) { }
	private record Block(Request request, Map<String, Observation> values, long sceneMillis, String openingContext) { }
	private record Projection(String plan, AcademyOpeningWork.Loaded opening) { }
	record Bounds(int lower, BitSet selected)
	{
		int upper() { return selected.cardinality(); }
	}
	private static final class Forcing
	{
		int receipts, exclusive;
	}

	record Price(long lower, long upper, BitSet selected) { }

	private static final class CostTotals
	{
		final Projection projection;
		long archivedMillis, originalCandidateMillis, cheaperCandidateMillis;
		long controlFloor, controlCeiling, candidateFloor, candidateCeiling, hypotheticalFloor, hypotheticalCeiling;
		long pricedFit, originalFit, hypotheticalFit, projectedMillis;
		int projectedCohorts, projectedBlocks, projectedDice, exactCosts, certifiedSlotCounts;

		CostTotals(Projection projection) { this.projection = projection; }

		void headers(BufferedWriter cohorts, BufferedWriter receipts) throws IOException
		{
			row(cohorts, "driver", "archiveSceneMillis", "openingMatchedFit", "openingDiceProducts", "controlJobs", "candidateJobs",
				"hypotheticalJobs", "controlMillisLower", "controlMillisUpper", "candidateMillisLower", "candidateMillisUpper",
				"hypotheticalMillisLower", "hypotheticalMillisUpper", "unweightedCandidateMillis");
			row(receipts, "driver", "sourceManifestJobReceipt", "sceneMillis", "countedSeed", "controlSelected", "candidateSelected",
				"hypotheticalSelected", "openingContextMatched");
		}

		boolean openingDice(String driver, String component, BitSet receiptSet, List<Block> blocks)
		{
			final String op = operation(component);
			if (!op.equals("BasicAttack:TRIAL:HIT") && !op.equals("BasicAttack:TRIAL:CRIT_GIVEN_HIT")) { return false; }
			for (int i = receiptSet.nextSetBit(0); i >= 0; i = receiptSet.nextSetBit(i + 1))
			{
				if (!projection.opening().matchesArchivedBasicContext(driver, blocks.get(i).openingContext())) { return false; }
			}
			return true;
		}

		void record(BufferedWriter rows, BufferedWriter receipts, String driver, List<Block> all, List<Block> valid,
			List<BitSet> evidence, List<Integer> control, List<Integer> candidate, List<Integer> hypothetical,
			Bounds controlSlots, Bounds candidateSlots, int dice) throws IOException
		{
			final long[] costs = valid.stream().mapToLong(Block::sceneMillis).toArray();
			final Bounds hypotheticalSlots = plan(evidence, hypothetical, valid.size());
			final var old = price(evidence, control, costs, controlSlots);
			final var next = price(evidence, candidate, costs, candidateSlots);
			final var whatIf = price(evidence, hypothetical, costs, hypotheticalSlots);
			final long archived = all.stream().mapToLong(Block::sceneMillis).sum();
			final long original = sum(candidateSlots.selected(), costs);
			final Map<String, Integer> validIndex = new TreeMap<>();
			for (int i = 0; i < valid.size(); i++) { validIndex.put(valid.get(i).request().provenance(), i); }
			int openings = 0;
			for (Block block : all)
			{
				final var id = block.request().provenance();
				final var pos = validIndex.get(id);
				final boolean matched = projection.opening().matchesArchivedBasicContext(driver, block.openingContext());
				if (matched) { openings++; projectedMillis += block.sceneMillis(); }
				row(receipts, driver, id, block.sceneMillis(), pos != null, pos != null && old.selected().get(pos),
					pos != null && next.selected().get(pos), pos != null && whatIf.selected().get(pos), matched);
			}
			archivedMillis += archived;
			pricedFit += all.size();
			originalFit += candidateSlots.upper();
			hypotheticalFit += hypotheticalSlots.upper();
			originalCandidateMillis += original;
			cheaperCandidateMillis += next.upper();
			controlFloor += old.lower();
			controlCeiling += old.upper();
			candidateFloor += next.lower();
			candidateCeiling += next.upper();
			hypotheticalFloor += whatIf.lower();
			hypotheticalCeiling += whatIf.upper();
			projectedBlocks += openings;
			projectedDice += dice;
			if (openings > 0) { projectedCohorts++; }
			if (old.lower() == old.upper() && next.lower() == next.upper() && whatIf.lower() == whatIf.upper()) { exactCosts++; }
			if (controlSlots.lower() == controlSlots.upper() && candidateSlots.lower() == candidateSlots.upper()
				&& hypotheticalSlots.lower() == hypotheticalSlots.upper()) { certifiedSlotCounts++; }
			row(rows, driver, archived, openings, dice, controlSlots.upper(), candidateSlots.upper(), hypotheticalSlots.upper(),
				old.lower(), old.upper(), next.lower(), next.upper(), whatIf.lower(), whatIf.upper(), original);
		}

		void summary(Path root, BufferedWriter out) throws IOException
		{
			row(out, "openingModelPlan", projection.plan());
			row(out, "costScope", "NATIVE_SCENE_ELAPSED_ONLY_EXCLUDES_PREPARATION_AND_SCHEDULING");
			row(out, "costedExactComponentFit", pricedFit);
			row(out, "archiveSceneMillis", archivedMillis);
			row(out, "openingMatchedFitCohorts", projectedCohorts);
			row(out, "openingMatchedFitReceipts", projectedBlocks);
			row(out, "openingMatchedFitSceneMillis", projectedMillis);
			row(out, "openingDiceProductsWhatIf", projectedDice);
			row(out, "openingWhatIfScope", "CONDITIONAL_LAUNCH_LAW_NOT_QUALIFIED_NO_GATE_CHANGE");
			row(out, "candidateFitJobsAtPrice", originalFit);
			row(out, "hypotheticalFitJobsAtPrice", hypotheticalFit);
			row(out, "controlSceneMillisBounds", controlFloor, controlCeiling);
			row(out, "candidateSceneMillisBounds", candidateFloor, candidateCeiling);
			row(out, "hypotheticalSceneMillisBounds", hypotheticalFloor, hypotheticalCeiling);
			row(out, "unweightedCandidateSceneMillis", originalCandidateMillis);
			row(out, "reselectedCandidateSceneMillis", cheaperCandidateMillis);
			row(out, "exactSceneCostCohorts", exactCosts);
			row(out, "certifiedJobCountCohorts", certifiedSlotCounts);
			for (String file : List.of("fit-scene-cost.tsv", "fit-scene-receipts.tsv"))
			{ row(out, "fileSha256", file, PhantomSimCompatibility052.fileFingerprint(root.resolve(file))); }
		}
	}

	/** Cost bounds at the same feasible number of native observations. */
	static Price price(List<BitSet> evidence, List<Integer> demand, long[] costs, Bounds fallback) throws IOException
	{
		final var forced = new BitSet(costs.length);
		for (int i = 0; i < evidence.size(); i++)
		{ if (demand.get(i) == evidence.get(i).cardinality()) { forced.or(evidence.get(i)); } }
		final var ordered = new ArrayList<Integer>();
		for (int i = forced.nextClearBit(0); i < costs.length; i = forced.nextClearBit(i + 1)) { ordered.add(i); }
		ordered.sort(Comparator.comparingLong(i -> costs[i]));
		final int slots = fallback.upper() - forced.cardinality();
		long lower = fillCost(ordered, new BitSet(), slots, costs);
		for (int i = 0; i < evidence.size(); i++)
		{
			final var supplied = (BitSet) evidence.get(i).clone();
			supplied.and(forced);
			int need = demand.get(i) - supplied.cardinality();
			if (need <= 0) { continue; }
			final var required = new BitSet(costs.length);
			for (int block : ordered)
			{
				if (!evidence.get(i).get(block)) { continue; }
				required.set(block);
				if (--need == 0) { break; }
			}
			require(need == 0, "known scene-cost supply");
			// For a single residual quota, its cheapest required observations can replace any more expensive eligible ones.
			lower = Math.max(lower, fillCost(ordered, required, slots, costs));
		}
		lower += sum(forced, costs);
		final var weighted = plan(evidence, demand, costs.length, costs);
		final long original = sum(fallback.selected(), costs);
		final long alternative = sum(weighted.selected(), costs);
		final boolean cheaper = weighted.upper() == fallback.upper() && alternative < original;
		final long upper = cheaper ? alternative : original;
		require(lower <= upper, "scene-cost bounds");
		return new Price(lower, upper, cheaper ? weighted.selected() : fallback.selected());
	}

	private static long fillCost(List<Integer> ordered, BitSet selected, int slots, long[] costs) throws IOException
	{
		int count = selected.cardinality();
		for (int block : ordered)
		{
			if (count == slots) { break; }
			if (!selected.get(block)) { selected.set(block); count++; }
		}
		require(count == slots, "fixed scene-cost slots");
		return sum(selected, costs);
	}

	private static long sum(BitSet selected, long[] costs)
	{
		long result = 0;
		for (int i = selected.nextSetBit(0); i >= 0; i = selected.nextSetBit(i + 1)) { result += costs[i]; }
		return result;
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final boolean withCost = args.length == 13 && args[8].equals("--opening-cost");
		final boolean settlementOnly = args.length == 9 && args[8].equals("--settlement-fit");
		require((args.length == 8 || withCost || settlementOnly) && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <programme> <index SHA> <engine SHA> <stock SHA> <source filename> <source SHA> <output name>"
				+ " [--opening-cost <plan owner> <plan name> <plan SHA> <model engine owner> | --settlement-fit]");
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path programme = AcademyCampaign.plain(Path.of(args[1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(owner) && !stock.equals(owner) && args[5].matches("[a-z0-9-]{1,32}\\.tsv")
			&& args[7].matches("[a-z0-9-]{1,32}") && AcademyKnowledge.enginePin().equals(args[3])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[4]), "pinned isolated stock");
		final Path index = AcademyCampaign.plain(programme.resolve("index.tsv"));
		require(PhantomSimCompatibility052.fileFingerprint(index).equals(args[2]), "pinned accepted index");
		final var projection = withCost ? projection(args) : null;
		final var sources = sources(owner.resolve(args[5]), args[6], args[2]);
		final Path courses = AcademyCampaign.plain(programme.getParent().getParent().resolve("courses"));
		final var fit = new ArrayList<Request>();
		int totalFit = 0;
		for (var source : sources) { totalFit += fitRequests(courses, source, args[3], args[4], fit); }
		final var wanted = new HashSet<String>();
		for (var request : fit) { wanted.add(request.driver()); }
		final var original = new HashSet<String>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, unused -> false, (driver, recipe) ->
		{
			if (wanted.contains(driver.id()) && driver.blindFixturePin().isEmpty()) { original.add(driver.id()); }
		});
		require(accepted.index().equals(args[2]) && accepted.jobs() == sources.stream().mapToInt(Source::jobs).sum()
			&& accepted.fit() == totalFit, "accepted index totals");
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var course069 = courses.resolve(sources.getFirst().course());
		final var legacy = AcademyStockDebit071.auditedRules(stock, course069);
		final var candidate = AcademyStockDebit071.auditedRules072(stock, course069);
		final long started = System.nanoTime();
		final Map<String, List<Block>> cohorts = new TreeMap<>();
		final Set<String> replayedMarkers = settlementOnly ? new HashSet<>() : null;
		int boundFit = 0;
		for (var request : fit)
		{
			if (!original.contains(request.driver())) { continue; }
			final var block = observations(courses, request, legacy, candidate, replayedMarkers);
			cohorts.computeIfAbsent(request.driver(), unused -> new ArrayList<>()).add(block);
			boundFit++;
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		require(replayedMarkers == null || replayedMarkers.equals(Set.of("BasicAttack:HIT:MISS", "BasicAttack:HIT:CONTACT")),
			"both settlement markers replayed from an authentic first FIT");
		require(PhantomSimCompatibility052.fileFingerprint(index).equals(args[2]), "accepted index changed during replay");
		write(Files.createDirectory(owner.resolve(args[7])), args, totalFit, boundFit, cohorts, System.nanoTime() - started, projection, settlementOnly);
	}

	private static Projection projection(String[] args) throws IOException
	{
		require(args[10].matches("[a-z0-9-]{1,32}") && args[11].matches("[a-f0-9]{64}"), "opening model plan address");
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[9]));
		final Path engine = AcademyFactorizedPlan.ownedRun(Path.of(args[12]));
		final Path plan = AcademyCampaign.plain(owner.resolve(args[10]));
		final String summary = read(AcademyCampaign.plain(plan.resolve("summary.tsv")), 64 * 1024);
		final var loaded = AcademyReleaseModelPlan.inspect(plan, summary, args[11], args[4], args[2]);
		loaded.verifyBinaries(engine.resolve("GameServer.jar"), owner.resolve("PhantomCombatTrainer.jar"));
		return new Projection(args[11], AcademyOpeningWork.openSealed(plan, args[2]));
	}

	private static List<Source> sources(Path path, String pin, String index) throws IOException
	{
		final String text = read(AcademyCampaign.plain(path), 64 * 1024);
		require(digest(text).equals(pin), "pinned source roster");
		final var lines = text.lines().toList();
		require(lines.size() >= 3 && lines.getFirst().equals(SCHEMA + "\t" + index), "source schema");
		final var names = new HashSet<String>();
		final var sources = new ArrayList<Source>();
		for (String line : lines.subList(1, lines.size()))
		{
			final String[] f = line.split("\t", -1);
			require(f.length == 5 && f[0].matches("(?:069-[a-zA-Z0-9-]{1,32}|070-seg[0-9]{6})") && names.add(f[0])
				&& f[1].matches("[a-f0-9]{64}") && f[2].matches("[a-f0-9]{64}") && f[3].matches("[1-9][0-9]{0,6}")
				&& List.of("TERMINAL", "PARTIAL").contains(f[4]), "source tuple");
			sources.add(new Source(f[0], f[1], f[2], Integer.parseInt(f[3]), f[4].equals("TERMINAL")));
		}
		final Source seed = sources.getFirst();
		require(seed.manifest().equals(AcademyStockDebit071.MANIFEST_069)
			&& seed.boundary().equals(AcademyStockDebit071.TERMINAL_069) && seed.terminal(), "historical stock witness source");
		return List.copyOf(sources);
	}

	private static int fitRequests(Path courses, Source source, String engine, String stock, List<Request> requests) throws IOException
	{
		final Path course = AcademyCampaign.plain(courses.resolve(source.course()));
		final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		require(digest(raw).equals(source.manifest()), "source manifest changed");
		final var manifest = AcademyCampaign.Manifest.parse(raw);
		require(manifest.engine().equals(engine) && manifest.stockPin().equals(stock) && source.jobs() <= manifest.limits().episodes(),
			"historical engine or stock differs");
		final var ledger = new CombatTrainingCourseLedger(course, source.manifest(), manifest.limits().episodes(), false);
		require(ledger.active() == null && ledger.cursor() == source.jobs() && ledger.proof().equals(source.boundary())
			&& source.terminal() == (ledger.terminal() != null), "source boundary changed");
		int fit = 0;
		for (int index = 0; index < ledger.cursor(); index++)
		{
			final String[] frame = ledger.closed().get(index).split("\n", -1);
			require(frame.length == 3 && frame[1].matches("[a-f0-9]{64}"), "ledger frame");
			final String[] fields = frame[0].split("\t", -1);
			// The sealed phase is checked before opening any result or worker request.
			if (fields.length < 15 || !fields[13].equals("FIT") || !fields[12].equals("false")) { continue; }
			fit++;
			final var job = Job.decode(frame[0]);
			require(job.index() == index && job.phase() == Phase.FIT && !job.recipe().holdout(), "FIT request");
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (objective.component() && job.recipe().setup() != null && !objective.fixturePin().isEmpty() && objective.blindFixturePin().isEmpty()
				&& objective.matchesFixture(job.recipe()) && Job.fixturePin(job.recipe()).equals(objective.fixturePin()))
			{ requests.add(new Request(source, job, frame[0], frame[1])); }
		}
		return fit;
	}

	private static Block observations(Path courses, Request request, AcademyStockDebit071.Rules legacy,
		AcademyStockDebit071.Rules candidate, Set<String> replayedMarkers) throws IOException
	{
		final String jobFile = String.format(Locale.ROOT, "%05d", request.job().index());
		final Path receipts = AcademyCampaign.plain(courses.resolve(request.source().course()).resolve("receipts"));
		final String raw = read(AcademyCampaign.plain(receipts.resolve(jobFile + ".tsv")), AcademyCampaign.RESULT_LIMIT);
		final String expectedRequest = request.source().manifest() + "\n" + request.request() + "\n";
		require(digest(raw).equals(request.receipt()) && read(AcademyCampaign.plain(receipts.resolve(jobFile + ".request")),
			Job.REQUEST_LIMIT).equals(expectedRequest), "receipt/request links");
		final var result = AcademyCampaignWorker.decode(raw, request.source().manifest(), request.job());
		if (!result.outcome().equals("MEASURED") || result.opening() == null)
		{ return new Block(request, Map.of(), result.elapsedMillis(), ""); }
		final var objective = AcademyObjectivePlan.decode(request.job().objectiveId());
		final var resultValues = new TreeMap<String, Observation>();
		final var amounts = AcademyAdaptivePlanner.componentValues(objective, result);
		for (var entry : amounts.entrySet())
		{
			final String component = entry.getKey();
			if (!AcademyObjectivePlan.supported(AcademyAdaptivePlanner.discoveredComponent(objective, component), true)) { continue; }
			final double value = entry.getValue();
			final String proof = candidate.proof(objective, result, component, value);
			final boolean marker = !proof.isEmpty() && AcademyStockDebit071.settlementState(objective, component, value);
			final String previous = replayedMarkers == null ? legacy.proof(objective, result, component, value) : marker ? "" : proof;
			resultValues.put(component, new Observation(value, previous, proof));
			if (replayedMarkers != null && marker && request.job().round() == 0 && objective.id().equals(request.driver())
				&& amounts.keySet().stream().anyMatch(key -> key.endsWith("!" + AcademyHitFamilyFit072.COMPONENT))
				&& replayedMarkers.add(operation(component)))
			{
				checkSettlementReplay(courses, request, result, candidate, component, proof, amounts);
			}
		}
		return new Block(request, Map.copyOf(resultValues), result.elapsedMillis(), result.opening().relation());
	}

	private static void checkSettlementReplay(Path courses, Request request, AcademyCampaign.Result result, AcademyStockDebit071.Rules rules,
		String component, String proof, Map<String, Double> amounts) throws IOException
	{
		final var original = request.job();
		final var objective = AcademyObjectivePlan.decode(original.objectiveId());
		final Path course = AcademyCampaign.plain(courses.resolve(request.source().course()));
		final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		require(digest(raw).equals(request.source().manifest()), "same sealed source for first FIT replay");
		final var manifest = AcademyCampaign.Manifest.parse(raw);
		final var subjects = List.of(objective.id());
		final var fixtures = Map.of(objective.fixturePin(), original.recipe());
		final var historical = manifest.limits();
		final var limits = new AcademyCampaignPlan.Limits(historical.episodes(), historical.workers(), historical.seconds(),
			historical.deadlineSeconds(), historical.storageMiB(), historical.heapMiB(), historical.strata(), historical.seed(),
			historical.arenas(), historical.loadouts(), subjects, historical.curriculum(), historical.adaptive(), historical.coverage());
		final var candidate = new AcademyCampaignPlan(limits, subjects, null, Set.of(), fixtures).objectives();
		final var control = new AcademyCampaignPlan(limits, subjects, null, Set.of(), fixtures).objectives();
		candidate.bindExactDebit(rules);
		final String baseline = manifest.generation() == null ? "-" : manifest.generation().getFileName().toString();
		for (var planner : List.of(candidate, control))
		{
			planner.enableFitDiscovery();
			planner.restoreContinuation(Map.of(), request.source().manifest(), baseline);
			final var replay = planner.next(original.index(), 1).getFirst();
			final var bound = new Job(replay.index(), original.stratum(), replay.round(), replay.baseline(), replay.recipe(),
				replay.phase(), replay.objectiveId());
			require(bound.encode().equals(original.encode()), "exact archived FIT scene, seed and original job address");
			planner.accept(replay, result, request.receipt());
		}
		final String id = AcademyAdaptivePlanner.discoveredComponent(objective, component);
		final var accepted = candidate.checkpoint().get(id);
		final var retained = control.checkpoint().get(id);
		require(accepted != null && retained != null && accepted.terminal() && !retained.terminal(), "only stock payload is terminal");
		final var trial = AcademyProgram070.mergeTrial(null, id, accepted, Map.of(), Set.of());
		require(trial.settlementValue() && !trial.resolved() && accepted.data().lines().anyMatch(row -> row.equals("stock-exact\t" + proof)),
			"durable model value uses the real FIT witness without claiming a verified product");
		for (String key : amounts.keySet())
		{
			if (!AcademyKnowledge.probabilityFeature(key)) { continue; }
			final String stochastic = AcademyAdaptivePlanner.discoveredComponent(objective, key);
			require(candidate.checkpoint().get(stochastic).equals(control.checkpoint().get(stochastic))
				&& !candidate.checkpoint().get(stochastic).terminal(), "stock payload never changes a stochastic FIT state");
		}
		final var changed = new ArrayList<>(accepted.data().lines().toList());
		final String[] header = changed.getFirst().split("\t", -1);
		header[5] = Double.toHexString(0);
		changed.set(0, String.join("\t", header));
		try
		{
			AcademyProgram070.mergeTrial(null, id, new AcademyContinuation.State(accepted.parent(), accepted.binding(),
				String.join("\n", changed) + "\n", accepted.baseline()), Map.of(), Set.of());
			throw new AssertionError("ACADEMY_SETTLEMENT_VALUE_MUST_BE_ONE");
		}
		catch (IOException unavailable)
		{
			require(unavailable.getMessage().startsWith("ACADEMY_071_STOCK_EXACT_STATE"), "wrong settlement payload rejected by state validation");
		}
		require(candidate.witnesses().isEmpty(), "archived replay does not yield verified rows");
		System.out.printf("ACADEMY_SETTLEMENT_REPLAY operation=%s source=%s terminal=%s stochastic=ORIGINAL verifiedRows=0%n",
			operation(component), request.provenance(), trial.state());
	}

	private static void write(Path out, String[] args, int totalFit, int boundFit, Map<String, List<Block>> cohorts, long buildNs,
		Projection projection, boolean settlementOnly) throws IOException
	{
		final String workload = "cohorts.tsv", obligationMap = "observed-fit.tsv", selected = "selected-receipts.tsv";
		final String membership = "fit-membership.tsv", blockers = "blocking-families.tsv";
		final Map<String, Forcing> blocking = new TreeMap<>();
		long legacyLower = 0, legacyUpper = 0, candidateLower = 0, candidateUpper = 0, savings = 0, regressions = 0;
		long legacyMillisLower = 0, legacyMillisUpper = 0, candidateMillisLower = 0, candidateMillisUpper = 0;
		int exactLegacy = 0, exactCandidate = 0, duplicatedSeeds = 0, noObservation = 0, components = 0, shortage = 0;
		int minAdditional = 0, cohortsWithDeficits = 0, noUsableProduct = 0, forcedInCandidate = 0;
		final long started = System.nanoTime();
		final var costs = projection == null ? null : new CostTotals(projection);
		try (var rows = Files.newBufferedWriter(out.resolve(workload), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var fits = Files.newBufferedWriter(out.resolve(obligationMap), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var receipts = Files.newBufferedWriter(out.resolve(selected), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var members = Files.newBufferedWriter(out.resolve(membership), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var costsByCohort = costs == null ? null : Files.newBufferedWriter(out.resolve("fit-scene-cost.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var costsByReceipt = costs == null ? null : Files.newBufferedWriter(out.resolve("fit-scene-receipts.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(rows, "driver", "archiveJobs", "distinctNonConflictingSeeds", "products", "controlLower", "controlUpper", "candidateLower",
				"candidateUpper", "provenWindowBoundOmissions", "controlExact", "candidateExact",
				"candidateForced", "withoutUsableProduct", "minAdditionalEligibleFit");
			row(fits, "driver", "componentContext", "observed", "controlDemand", "candidateDemand", "controlProof", "candidateProof");
			row(receipts, "driver", "sourceManifestJobReceipt", "usedInControl", "usedInCandidate");
			row(members, "driver", "componentContext", "sourceManifestJobReceipt");
			if (costs != null) { costs.headers(costsByCohort, costsByReceipt); }
			for (var entry : cohorts.entrySet())
			{
				final var used = new HashSet<Long>();
				final var duplicate = new HashSet<Long>();
				for (Block block : entry.getValue())
				{
					final long seed = block.request().job().recipe().seed();
					if (!used.add(seed)) { duplicate.add(seed); }
				}
				final var valid = entry.getValue().stream().filter(b -> !duplicate.contains(b.request().job().recipe().seed())).toList();
				duplicatedSeeds += duplicate.size();
				final int unusedBlocks = (int) valid.stream().filter(b -> b.values().isEmpty()).count();
				noUsableProduct += unusedBlocks;
				final Map<String, BitSet> evidence = new TreeMap<>();
				for (int i = 0; i < valid.size(); i++)
				{
					for (String component : valid.get(i).values().keySet())
					{ evidence.computeIfAbsent(component, unused -> new BitSet()).set(i); }
				}
				if (evidence.isEmpty()) { noObservation++; }
				final var observed = new ArrayList<BitSet>();
				final var legacy = new ArrayList<Integer>();
				final var candidate = new ArrayList<Integer>();
				final var hypothetical = new ArrayList<Integer>();
				int projectedDice = 0;
				final Map<Integer, HashSet<String>> forcing = new TreeMap<>();
				int oldExact = 0, newExact = 0, requiredAdditional = 0;
				for (var component : evidence.entrySet())
				{
					final var bits = component.getValue();
					final int available = bits.cardinality();
					final String old = stableProof(valid, component.getKey(), bits, false);
					final String newer = stableProof(valid, component.getKey(), bits, true);
					observed.add(bits);
					legacy.add(old.isEmpty() ? Math.min(SAMPLE, available) : 1);
					candidate.add(newer.isEmpty() ? Math.min(SAMPLE, available) : 1);
					if (costs != null)
					{
						final boolean dice = costs.openingDice(entry.getKey(), component.getKey(), bits, valid);
						hypothetical.add(dice ? 1 : candidate.getLast());
						if (dice) { projectedDice++; }
					}
					if (!old.isEmpty()) { oldExact++; }
					if (!newer.isEmpty()) { newExact++; }
					components++;
					if (newer.isEmpty())
					{
						final int deficit = Math.max(0, SAMPLE - available);
						shortage += deficit;
						requiredAdditional = Math.max(requiredAdditional, deficit);
					}
					row(fits, entry.getKey(), component.getKey(), available, legacy.getLast(), candidate.getLast(),
						old.isEmpty() ? "-" : old, newer.isEmpty() ? "-" : newer);
					for (int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1))
					{
						row(members, entry.getKey(), component.getKey(), valid.get(i).request().provenance());
						if (candidate.getLast() == available)
						{ forcing.computeIfAbsent(i, unused -> new HashSet<>()).add(operation(component.getKey())); }
					}
				}
				final Bounds control = plan(observed, legacy, valid.size());
				final Bounds next = plan(observed, candidate, valid.size());
				if (costs != null)
				{
					costs.record(costsByCohort, costsByReceipt, entry.getKey(), entry.getValue(), valid, observed, legacy, candidate, hypothetical,
						control, next, projectedDice);
				}
				if (settlementOnly)
				{
					final long[] elapsed = valid.stream().mapToLong(Block::sceneMillis).toArray();
					final var earlier = price(observed, legacy, elapsed, control);
					final var updated = price(observed, candidate, elapsed, next);
					legacyMillisLower += earlier.lower();
					legacyMillisUpper += earlier.upper();
					candidateMillisLower += updated.lower();
					candidateMillisUpper += updated.upper();
				}
				final int saved = Math.max(0, control.lower() - next.upper());
				legacyLower += control.lower();
				legacyUpper += control.upper();
				candidateLower += next.lower();
				candidateUpper += next.upper();
				savings += saved;
				regressions += Math.max(0, next.lower() - control.upper());
				exactLegacy += oldExact;
				exactCandidate += newExact;
				minAdditional += requiredAdditional;
				if (requiredAdditional > 0) { cohortsWithDeficits++; }
				forcedInCandidate += forcing.size();
				for (var operations : forcing.values())
				{
					for (String operation : operations)
					{
						final var source = blocking.computeIfAbsent(operation, unused -> new Forcing());
						source.receipts++;
						if (operations.size() == 1) { source.exclusive++; }
					}
				}
				row(rows, entry.getKey(), entry.getValue().size(), valid.size(), evidence.size(),
					control.lower(), control.upper(), next.lower(), next.upper(), saved, oldExact, newExact,
					forcing.size(), unusedBlocks, requiredAdditional);
				for (int i = 0; i < valid.size(); i++)
				{
					if (control.selected().get(i) || next.selected().get(i))
					{ row(receipts, entry.getKey(), valid.get(i).request().provenance(), control.selected().get(i), next.selected().get(i)); }
				}
			}
		}
		try (var outFamilies = Files.newBufferedWriter(out.resolve(blockers), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(outFamilies, "operation", "receiptsForced", "receiptsForcedExclusivelyByThisOperation");
			for (var entry : blocking.entrySet())
			{ row(outFamilies, entry.getKey(), entry.getValue().receipts, entry.getValue().exclusive); }
		}
		final long solveNs = System.nanoTime() - started;
		try (var summary = Files.newBufferedWriter(out.resolve("summary.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(summary, costs == null ? SCHEMA : COST_SCHEMA);
			row(summary, "index", args[2]);
			row(summary, "engine", args[3]);
			row(summary, "stock", args[4]);
			row(summary, "trainer", AcademyCampaign.trainerPin());
			row(summary, "archiveRoster", args[6]);
			row(summary, "archiveFit", totalFit);
			row(summary, "exactComponentFitJoined", boundFit);
			row(summary, "observedCohorts", cohorts.size());
			row(summary, "cohortsWithoutObservation", noObservation);
			row(summary, "ambiguousSeedsExcluded", duplicatedSeeds);
			row(summary, "observedComponents", components);
			row(summary, "controlExactComponents", exactLegacy);
			row(summary, "candidateExactComponents", exactCandidate);
			row(summary, "controlFitSubsetBounds", legacyLower, legacyUpper);
			row(summary, "candidateFitSubsetBounds", candidateLower, candidateUpper);
			row(summary, "selectivelyOmittableArchivedFitLowerBound", savings);
			row(summary, "selectiveArchivedFitIncreaseLowerBound", regressions);
			row(summary, "unobservedEligibleComponentsToSample24", shortage);
			row(summary, "cohortsWithSample24Deficits", cohortsWithDeficits);
			row(summary, "minimumAdditionalEligibleFitForObservedProducts", minAdditional);
			row(summary, "archivedFitWithoutUsableProducts", noUsableProduct);
			row(summary, "candidateFitForcedByIndividualDemand", forcedInCandidate);
			row(summary, "projectionScope", "RETROSPECTIVE_EXACT_FIT_ONLY");
			row(summary, "nativeCourseSavings", "UNPROVEN");
			row(summary, "qualificationAndBlindCredit", 0);
			if (settlementOnly)
			{
				row(summary, "difference", "SETTLEMENT_PAYLOAD_ONLY_SAME_OTHER_STOCK_RULES");
				row(summary, "validatedFirstFitMarkers", "MISS", "CONTACT");
				row(summary, "controlSceneMillisBounds", legacyMillisLower, legacyMillisUpper);
				row(summary, "candidateSceneMillisBounds", candidateMillisLower, candidateMillisUpper);
			}
			if (costs != null) { costs.summary(out, summary); }
			row(summary, "buildNanos", buildNs);
			row(summary, "solveNanos", solveNs);
			for (String filename : List.of(workload, obligationMap, selected, membership, blockers))
			{ row(summary, "fileSha256", filename, PhantomSimCompatibility052.fileFingerprint(out.resolve(filename))); }
		}
		System.out.printf("ACADEMY_FIT_WORKLOAD archiveFit=%d bound=%d cohorts=%d products=%d exact=%d/%d control=%d..%d candidate=%d..%d omissions=%d%n",
			totalFit, boundFit, cohorts.size(), components, exactLegacy, exactCandidate, legacyLower, legacyUpper, candidateLower, candidateUpper, savings);
	}

	static String operation(String component)
	{
		final String[] fields = component.substring(component.indexOf('!') + 1).split(":", 6);
		return String.join(":", fields[2], fields[3], fields[4]);
	}

	private static String stableProof(List<Block> blocks, String component, BitSet observed, boolean candidate)
	{
		final Observation first = blocks.get(observed.nextSetBit(0)).values().get(component);
		final String proof = candidate ? first.candidate() : first.legacy();
		if (proof.isEmpty()) { return ""; }
		for (int i = observed.nextSetBit(0); i >= 0; i = observed.nextSetBit(i + 1))
		{
			final var value = blocks.get(i).values().get(component);
			if (Double.compare(value.value(), first.value()) != 0 || !(candidate ? value.candidate() : value.legacy()).equals(proof))
			{ return ""; }
		}
		return proof;
	}

	private static Bounds plan(List<BitSet> evidence, List<Integer> demands, int blocks) throws IOException
	{
		return plan(evidence, demands, blocks, null);
	}

	static Bounds plan(List<BitSet> evidence, List<Integer> demands, int blocks, long[] costs) throws IOException
	{
		final var selected = new BitSet(blocks);
		final int[] left = demands.stream().mapToInt(Integer::intValue).toArray();
		for (int i = 0; i < left.length; i++)
		{
			final var available = evidence.get(i);
			require(left[i] > 0 && left[i] <= available.cardinality() && available.length() <= blocks, "feasible observation demand");
			if (left[i] == available.cardinality()) { selected.or(available); }
		}
		final int mandatory = selected.cardinality();
		int units = 0, largest = 0, capacity = 0;
		for (int i = 0; i < left.length; i++)
		{
			final var supplied = (BitSet) evidence.get(i).clone();
			supplied.and(selected);
			left[i] = Math.max(0, left[i] - supplied.cardinality());
			units += left[i];
			largest = Math.max(largest, left[i]);
		}
		for (int block = selected.nextClearBit(0); block < blocks; block = selected.nextClearBit(block + 1))
		{ capacity = Math.max(capacity, gain(evidence, left, block)); }
		final int lower = mandatory + Math.max(largest, units == 0 ? 0 : (units + capacity - 1) / capacity);
		while (units > 0)
		{
			int next = -1, best = 0;
			for (int block = selected.nextClearBit(0); block < blocks; block = selected.nextClearBit(block + 1))
			{
				final int gain = gain(evidence, left, block);
				if (gain > best || costs != null && gain == best && gain > 0 && costs[block] < costs[next])
				{
					best = gain;
					next = block;
				}
			}
			require(next >= 0, "incomplete observation cover");
			selected.set(next);
			for (int i = 0; i < left.length; i++)
			{ if (left[i] > 0 && evidence.get(i).get(next)) { left[i]--; } }
			units -= best;
		}
		require(lower <= selected.cardinality(), "invalid lower bound");
		for (int i = 0; i < evidence.size(); i++)
		{
			final var kept = (BitSet) evidence.get(i).clone();
			kept.and(selected);
			require(kept.cardinality() >= demands.get(i), "verified selected cover");
		}
		return new Bounds(lower, selected);
	}

	private static int gain(List<BitSet> evidence, int[] left, int block)
	{
		int result = 0;
		for (int i = 0; i < left.length; i++) { if (left[i] > 0 && evidence.get(i).get(block)) { result++; } }
		return result;
	}

	private static void row(BufferedWriter out, Object... fields) throws IOException
	{
		for (int i = 0; i < fields.length; i++)
		{
			if (i > 0) { out.write('\t'); }
			out.write(fields[i].toString());
		}
		out.write('\n');
	}

	private static void require(boolean ok, String reason) throws IOException
	{
		if (!ok) { throw new IOException("ACADEMY_FIT_WORKLOAD " + reason); }
	}

	private AcademyFitWorkload072() { }
}
