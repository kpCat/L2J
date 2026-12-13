package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Prepares a consumable native frontier for the demonstrated model scope at an accepted boundary. */
public final class AcademyNativeFrontier072
{
	private static final String SCHEMA = "ACADEMY_CANDIDATE_NATIVE_FRONTIER/1";
	private static final String COMPLETE = "STOCK_COMPLETE_PASSIVE_DISCOVERY", CONDITIONAL = "STOCK_COMPLETE_PASSIVE_AT_ACQUIRED_RANK";
	private static final String FRONTIER = "candidate-frontier.tsv.gz", MODEL = "model-exclusions.tsv", REMAINING = "native-work.tsv";
	private static final int WINDOW = 32;
	private record StockFact(String fixture, String proof, boolean conditioned) { }
	private record Coverage(Map<String, StockFact> unconditional, Set<String> conditioned) { }

	public static void main(String[] args) throws Exception
	{
		require(Boolean.getBoolean("phantom.academy.standalone") && args.length >= 6
			&& args[1].matches("[a-z][a-z0-9-]{0,39}"), "<owned run> <output> <composed work> <SHA> <programme> <shard> [<shard>...]");
		DatabaseFactory.disableForProcess();
		final long start = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), output = root.resolve(args[1]);
		final Path model = AcademyCampaign.plain(Path.of(args[2])), program = AcademyCampaign.plain(Path.of(args[4]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final var summary = manifest(model, args[3], "ACADEMY_COMPLETE_PASSIVE_DISCOVERY/2");
		final String index = field(summary, "index"), environment = field(summary, "environment");
		final Path indexFile = AcademyCampaign.plain(program.resolve("index.tsv"));
		require(stock.startsWith(root) && !stock.equals(root) && digest(indexFile).equals(index)
			&& environment.startsWith(AcademyKnowledge.enginePin() + "\t" + AcademyKnowledge.stockPin(stock, true) + "\t")
			&& field(summary, "verifiedRows").equals("0") && field(summary, "fitQualBlindGateCredit").equals("0"), "active index and exact model inputs");
		final var coverage = coverage(model, summary);
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		require(java.util.Collections.disjoint(observed, coverage.unconditional().keySet())
			&& java.util.Collections.disjoint(observed, coverage.conditioned()), "previously observed drivers stay in the accepted native lane");
		final int[] shards = Arrays.stream(args, 5, args.length).mapToInt(Integer::parseInt).distinct().sorted().toArray();
		require(shards.length == args.length - 5, "distinct source shards");
		try
		{
			AcademyCampaign.loadCatalogueStock(stock, true);
			compile(output, program, index, environment, args[3], field(summary, "acceptedDriverClosures"), coverage, shards, start);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void compile(Path output, Path program, String index, String environment, String authority, String closures,
		Coverage coverage, int[] shards, long start) throws IOException
	{
		Files.createDirectory(output);
		int removed = 0;
		final Path report = output.resolve("summary.pending.tsv");
		try (var out = writer(report))
		{
			row(out, SCHEMA);
			row(out, "candidateAuthority", authority);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(out, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(out, "acceptedDriverClosures", closures);
			row(out, "individuallyScheduledBeforeModelInCandidateScope", coverage.unconditional().size());
			row(out, "modelSatisfiedUnconditionalInOriginalScope", coverage.unconditional().size());
			row(out, "conditionedRetainingNativeRankAcquisition", coverage.conditioned().size());
			row(out, "shardColumns", "shard", "catalogue", "originalDrivers", "controlOpen", "candidateOpen", "pendingStates",
				"conditionedRetained", "originalBlind", "newModelExclusions", "candidateFirstJobsRead");
			for (int shard : shards)
			{
				final var slice = AcademyProgram070.candidateSlice(program, index, shard);
				final Path destination = Files.createDirectory(output.resolve("shard-" + shard));
				removed += materialize(destination, shard, slice, coverage, out);
			}
			require(digest(AcademyCampaign.plain(program.resolve("index.tsv"))).equals(index), "accepted boundary remained fixed during candidate preparation");
			StockCombatTrainingCapture.requireDatabaseFree();
			row(out, "candidateShardNativeStartsRemoved", removed);
			row(out, "acceptedNativeRowsWritten", 0);
			row(out, "qualifiedFullCourseEta", "UNAVAILABLE");
		}
		Files.move(report, output.resolve("summary.tsv"), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_CANDIDATE_NATIVE_FRONTIER originalScope=%d modelOnly=%d conditionalRetained=%d "
			+ "shards=%d removedStarts=%d elapsedNs=%d%n", AcademyProgram070.DRIVER_COUNT, coverage.unconditional().size(),
			coverage.conditioned().size(), shards.length, removed, System.nanoTime() - start);
	}

	private static Coverage coverage(Path root, List<String> summary) throws IOException
	{
		final var facts = new HashMap<String, StockFact>();
		final var sourcePins = new HashSet<String>();
		for (String source : List.of("book", "equipped", "enchanted", "paperdoll", "program", "preparedProgram"))
		{ sourcePins.add(field(summary, source)); }
		try (var in = reader(table(root, summary, "stock-passive-obligations.tsv.gz")))
		{
			header(in, "driver", "fixture", "family", "rank", "paperdoll", "stockStatPairs", "stockProviders", "deterministicObligations", "proof", "acquisitionLaw");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 10 && sourcePins.contains(f[8]), "known model evidence source");
				final var objective = AcademyObjectivePlan.decode(f[0]);
				final boolean conditioned = !f[9].equals("-");
				require(objective.component() && objective.single() && objective.selector().isEmpty() && objective.blindFixturePin().isEmpty()
					&& objective.itemId() == 0 && objective.linkedSource().isEmpty() && objective.first() > 0
					&& f[1].equals(objective.fixturePin()) && f[3].equals(objective.first() + ":" + objective.firstRank())
					&& conditioned == (objective.firstRank() >= 100) && (!conditioned || hash(f[9]))
					&& Integer.parseInt(f[7]) > 0 && hash(f[4]) && !f[5].isEmpty()
					&& facts.putIfAbsent(f[0], new StockFact(f[1], f[8], conditioned)) == null, "exact owner passive fact with its acquisition stage");
			}
		}
		require(facts.size() == Integer.parseInt(field(summary, "deterministicDiscoverySatisfiedSeparately")), "complete stock facts");
		final var unconditional = new HashMap<String, StockFact>();
		final var conditioned = new HashSet<String>();
		final var original = new HashSet<String>();
		int blind = 0, measured = 0;
		try (var in = reader(table(root, summary, "driver-agenda.tsv.gz")))
		{
			final String columns = in.readLine();
			require(columns.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\tacceptedNativeMeasurement\t")
				&& columns.endsWith("\tpreviousOpeningWork\tcompletePassiveProof"), "versioned source agenda");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 30 && original.add(f[0]), "unique original agenda member");
				if (f[3].equals("true")) { blind++; }
				if (f[4].equals("ACCEPTED_DRIVER_CLOSED")) { measured++; }
				final var fact = facts.remove(f[0]);
				if (fact == null)
				{
					require(!f[4].equals(COMPLETE) && !f[4].equals(CONDITIONAL), "missing model fact");
					continue;
				}
				require(f[1].equals(fact.fixture()) && f[29].equals(fact.proof()) && f[2].equals("NATIVE_DISCOVER_AND_QUALIFY")
					&& f[3].equals("false") && f[5].equals("false"), "model eligibility cannot replace a holdout or accepted history");
				if (fact.conditioned())
				{
					require(f[4].equals(CONDITIONAL) && f[10].equals("STOCK_DISTRIBUTION") && f[11].equals(AcademyEnchantWork072.CONDITIONED),
						"the incomplete acquisition lane stays native");
					conditioned.add(f[0]);
				}
				else
				{
					require(f[4].equals(COMPLETE) && f[10].equals("-") && f[11].equals("KEEP_ORIGINAL"), "no pending rank acquisition");
					unconditional.put(f[0], fact);
				}
			}
		}
		require(facts.isEmpty() && original.size() == AcademyProgram070.DRIVER_COUNT && blind == AcademyProgram070.HOLDOUT_COUNT
			&& measured == Integer.parseInt(field(summary, "acceptedDriverClosures"))
			&& unconditional.size() == Integer.parseInt(field(summary, "unconditionalOnRankAcquisition"))
			&& conditioned.size() == Integer.parseInt(field(summary, "completeOnlyAtAlreadyAcquiredRank")), "complete original scope and proof partition");
		return new Coverage(Map.copyOf(unconditional), Set.copyOf(conditioned));
	}

	private static int materialize(Path destination, int shard, AcademyProgram070.CandidateSlice slice, Coverage coverage,
		java.io.BufferedWriter report) throws IOException
	{
		final var pending = new TreeMap<String, AcademyContinuation.State>();
		slice.trials().forEach((id, trial) -> { if (trial.active() != null) { pending.put(id, trial.active()); } });
		final var stockSatisfied = new TreeMap<String, StockFact>();
		int preservedRanks = 0, blind = 0;
		for (String id : slice.target().drivers())
		{
			final var fact = coverage.unconditional().get(id);
			final var objective = AcademyObjectivePlan.decode(id);
			if (!objective.blindFixturePin().isEmpty()) { blind++; }
			if (coverage.conditioned().contains(id)) { preservedRanks++; }
			if (fact == null) { continue; }
			final var recipe = slice.target().fixtures().get(fact.fixture());
			require(recipe != null && objective.matchesFixture(recipe) && !recipe.holdout()
				&& AcademyFactorizedPlan.passiveFixture(objective, recipe), "exact original model-applicable recipe");
			stockSatisfied.put(id, fact);
		}
		final var control = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, Set.of(), WINDOW);
		final var candidate = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, stockSatisfied.keySet(), WINDOW);
		final var expected = control.eligible().stream().filter(id -> !stockSatisfied.containsKey(id)).toList();
		require(candidate.eligible().equals(expected) && candidate.eligible().containsAll(pending.keySet())
			&& control.eligible().size() - candidate.eligible().size() == stockSatisfied.size(), "only fresh deterministic work may leave the native frontier");
		if (!pending.isEmpty())
		{
			final var conflicting = new HashSet<>(stockSatisfied.keySet());
			pending.keySet().stream().map(AcademyProgram070::driver).forEach(conflicting::add);
			final var protectedHistory = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, conflicting, WINDOW);
			require(candidate.equals(protectedHistory), "a proposed proof cannot displace a partial parent or child");
		}
		candidate.write(destination.resolve(FRONTIER));
		final var roundTrip = AcademyCurriculumObjectives.readFrontier(destination.resolve(FRONTIER));
		require(roundTrip.open().equals(candidate.eligible()) && roundTrip.closed().equals(candidate.closed())
			&& roundTrip.fixtures().keySet().equals(slice.target().fixtures().keySet()), "normal Academy frontier reader");
		final int scheduled = pending.isEmpty() ? verifyScheduler(control, candidate, roundTrip) : 0;
		try (var out = writer(destination.resolve(MODEL)))
		{
			row(out, "driver", "fixture", "proof", "nativeDisposition");
			for (var member : stockSatisfied.entrySet())
			{ row(out, member.getKey(), member.getValue().fixture(), member.getValue().proof(), "MODEL_SATISFIED_NO_NATIVE_DISCOVERY"); }
		}
		try (var out = writer(destination.resolve(REMAINING)))
		{
			row(out, "driver", "nextPhase");
			for (String id : candidate.eligible()) { row(out, id, pending.containsKey(id) ? pending.get(id).phase() : "NATIVE"); }
		}
		row(report, "shard", shard, slice.catalogue(), slice.target().drivers().size(), control.eligible().size(),
			candidate.eligible().size(), pending.size(), preservedRanks, blind, stockSatisfied.size(), scheduled);
		for (String file : List.of(FRONTIER, MODEL, REMAINING))
		{ row(report, "fileSha256", "shard-" + shard + "/" + file, digest(destination.resolve(file))); }
		return stockSatisfied.size();
	}

	private static int verifyScheduler(AcademyCurriculumObjectives.Plan control, AcademyCurriculumObjectives.Plan candidate,
		AcademyCurriculumObjectives.Frontier restored) throws IOException
	{
		if (candidate.selected().isEmpty()) { return 0; }
		final var baseline = schedule(control.selected(), control.eligible(), control.closed(), control.fixtures());
		final var actual = schedule(candidate.selected(), restored.open(), restored.closed(), restored.fixtures());
		require(!baseline.isEmpty() && !actual.isEmpty()
			&& actual.stream().allMatch(job -> restored.open().contains(job.objectiveId()) && !restored.closed().contains(job.objectiveId())),
			"real scheduler emits only native work from the candidate frontier");
		return actual.size();
	}

	private static List<Job> schedule(List<String> selected, List<String> open, Set<String> closed,
		Map<String, AcademyCampaign.Recipe> fixtures)
	{
		final var limits = new Limits(128, 4, 60, 600, 32, 512, WINDOW, 7, List.of("coliseum", "giran"),
			List.of("ordinary"), selected, true, true, true);
		final var plan = new AcademyCampaignPlan(limits, open, null, closed, fixtures);
		return plan.next(0, 4);
	}

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private AcademyNativeFrontier072() { }
}
