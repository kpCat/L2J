package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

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
	private record StockFact(String fixture, String proof, String acquisitionLaw)
	{
		boolean conditioned() { return !acquisitionLaw.equals("-"); }
	}
	private record Coverage(Map<String, StockFact> unconditional, Map<String, StockFact> qualifiedRank, Set<String> conditioned,
		AcademyEnchantKernel072.Qualified kernel, String bookProof, int bookCount, String inactiveProof, int inactiveCount)
	{
		int excluded() { return unconditional.size() + qualifiedRank.size(); }
	}
	private record Selection(AcademyCurriculumObjectives.Plan control, AcademyCurriculumObjectives.Plan candidate,
		Map<String, AcademyContinuation.State> pending, Map<String, StockFact> stock, int preservedRanks, int blind) { }

	public static void main(String[] args) throws Exception
	{
		final boolean whole = args.length >= 6 && args[5].equals("--all");
		final boolean ranked = whole && (args.length == 15 || args.length == 18 || args.length == 21);
		final boolean book = whole && (args.length == 18 || args.length == 21);
		final boolean inactive = whole && args.length == 21;
		require(Boolean.getBoolean("phantom.academy.standalone") && args.length >= 6
			&& args[1].matches("[a-z][a-z0-9-]{0,39}") && (!whole || args.length == 10 || ranked)
			&& (!ranked || args[10].equals("--qualified-acquisition")) && (!book || args[15].equals("--class-book"))
			&& (!inactive || args[18].equals("--inactive-prepared")),
			"<owned run> <output> <composed work> <SHA> <programme> <shard> [<shard>...]"
				+ " or --all <catalogue> <SHA> <cast law> <SHA> [--qualified-acquisition <kernel> <SHA> <receipt> <SHA>"
				+ " [--class-book <work> <SHA> [--inactive-prepared <work> <SHA>]]]");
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
		final var kernel = ranked ? AcademyEnchantKernel072.read(Path.of(args[11]), args[12], Path.of(args[13]), args[14], index, environment)
			: AcademyEnchantKernel072.Qualified.NONE;
		require(!ranked || !kernel.subclass() && kernel.enchant().equals(field(summary, "rankAcquisitionWork")), "same composed acquisition law source");
		final var base = coverage(model, summary, kernel);
		final var classBook = book ? classBook(base, Path.of(args[16]), args[17], index, args[7], environment) : base;
		final var coverage = inactive ? inactivePrepared(classBook, Path.of(args[19]), args[20], index, args[7], environment) : classBook;
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		require(java.util.Collections.disjoint(observed, coverage.unconditional().keySet())
			&& java.util.Collections.disjoint(observed, coverage.qualifiedRank().keySet())
			&& java.util.Collections.disjoint(observed, coverage.conditioned()), "previously observed drivers stay in the accepted native lane");
		try
		{
			AcademyCampaign.loadCatalogueStock(stock, true);
			if (whole)
			{
				final var cast = AcademyCastDiscovery072.read(model, summary, Path.of(args[6]), args[7], Path.of(args[8]), args[9]);
				compileWhole(output, program, index, environment, args[3], field(summary, "acceptedDriverClosures"), coverage, cast, start);
			}
			else
			{
				final int[] shards = Arrays.stream(args, 5, args.length).mapToInt(Integer::parseInt).distinct().sorted().toArray();
				require(shards.length == args.length - 5, "distinct source shards");
				compile(output, program, index, environment, args[3], field(summary, "acceptedDriverClosures"), coverage, shards, start);
			}
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void compileWhole(Path output, Path program, String index, String environment, String authority, String closures,
		Coverage coverage, AcademyCastDiscovery072 cast, long start) throws IOException
	{
		final var catalogue = AcademyProgram070.candidateCatalogue(program, index);
		Files.createDirectory(output);
		final var original = new HashSet<String>();
		int controlOpen = 0, candidateOpen = 0, blind = 0, conditioned = 0, pending = 0, acceptedClosed = 0;
		final String nativeFile = "native-work.tsv.gz", modelFile = "model-exclusions.tsv.gz", castFile = "cast-work.tsv.gz", shardsFile = "shards.tsv";
		try (var nativeRows = compressed(output.resolve(nativeFile)); var modelRows = compressed(output.resolve(modelFile));
			var castRows = compressed(output.resolve(castFile)); var shards = writer(output.resolve(shardsFile)))
		{
			row(nativeRows, "shard", "objective", "phase", "openingWork");
			final boolean qualifiedRanks = coverage.kernel() != AcademyEnchantKernel072.Qualified.NONE;
			if (qualifiedRanks) { row(modelRows, "shard", "driver", "fixture", "proof", "acquisitionLaw", "acquisitionProof"); }
			else { row(modelRows, "shard", "driver", "fixture", "proof"); }
			cast.writeHeader(castRows);
			row(shards, "shard", "catalogue", "originalDrivers", "controlOpen", "candidateOpen", "pending", "conditioned", "blind", "acceptedClosed");
			for (int shard = 0; shard < catalogue.size(); shard++)
			{
				final var slice = catalogue.slice(shard);
				final var selection = select(slice, coverage);
				for (String id : slice.target().drivers())
				{
					require(original.add(id), "unique original driver across the whole programme");
					cast.write(id, slice.trials().containsKey(id), castRows);
				}
				for (String id : selection.candidate().eligible())
				{
					final var state = selection.pending().get(id);
					row(nativeRows, shard, id, state == null ? "NATIVE" : state.phase(), cast.openingWork(id));
				}
				for (var entry : selection.stock().entrySet())
				{
					final var fact = entry.getValue();
					if (qualifiedRanks)
					{
						row(modelRows, shard, entry.getKey(), fact.fixture(), fact.proof(), fact.acquisitionLaw(),
							fact.conditioned() ? coverage.kernel().proof() : "-");
					}
					else { row(modelRows, shard, entry.getKey(), fact.fixture(), fact.proof()); }
				}
				final int closed = (int) slice.target().drivers().stream()
					.filter(id -> slice.trials().containsKey(id) && !slice.trials().get(id).open()).count();
				row(shards, shard, slice.catalogue(), slice.target().drivers().size(), selection.control().eligible().size(),
					selection.candidate().eligible().size(), selection.pending().size(), selection.preservedRanks(), selection.blind(), closed);
				controlOpen += selection.control().eligible().size();
				candidateOpen += selection.candidate().eligible().size();
				pending += selection.pending().size();
				conditioned += selection.preservedRanks();
				blind += selection.blind();
				acceptedClosed += closed;
			}
		}
		cast.verifyConsumed();
		require(original.equals(cast.originalDrivers()) && original.size() == AcademyProgram070.DRIVER_COUNT
			&& blind == AcademyProgram070.HOLDOUT_COUNT && conditioned == coverage.conditioned().size()
			&& controlOpen - candidateOpen == coverage.excluded()
			&& digest(AcademyCampaign.plain(program.resolve("index.tsv"))).equals(index), "full catalogue and unchanged accepted boundary");
		StockCombatTrainingCapture.requireDatabaseFree();
		final Path report = output.resolve("summary.pending.tsv");
		try (var out = writer(report))
		{
			row(out, coverage.kernel() == AcademyEnchantKernel072.Qualified.NONE
				? "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/1" : "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
			row(out, "candidateAuthority", authority);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "shards", catalogue.size());
			row(out, "originalDrivers", original.size());
			row(out, "independentBlind", blind);
			row(out, "acceptedDriverClosures", closures);
			row(out, "baselineRetiredOriginalDriversIncludingNonClosure", acceptedClosed);
			row(out, "retainedPendingStates", pending);
			row(out, "controlEligibleNativeObjectives", controlOpen);
			row(out, "candidateEligibleNativeObjectives", candidateOpen);
			row(out, "nativeStartsRemovedByUnconditionalStockModel", coverage.unconditional().size());
			if (!coverage.bookProof().equals("-"))
			{
				row(out, "classBookProof", coverage.bookProof());
				row(out, "nativeStartsRemovedByClassBookProgram", coverage.bookCount());
			}
			if (coverage.kernel() != AcademyEnchantKernel072.Qualified.NONE)
			{
				row(out, "nativeStartsRemovedByQualifiedAcquisition", coverage.qualifiedRank().size());
				row(out, "acquisitionNativePacketAttempts", coverage.kernel().attempts());
				row(out, "acquisitionNativeProof", coverage.kernel().proof());
			}
			if (!coverage.inactiveProof().equals("-"))
			{
				row(out, "inactivePreparedProof", coverage.inactiveProof());
				row(out, "nativeStartsRemovedByInactivePreparedProgram", coverage.inactiveCount());
			}
			row(out, "conditionedRetainingNativeRankAcquisition", conditioned);
			cast.summarize(out);
			row(out, "acceptedNativeRowsWritten", 0);
			row(out, "candidateEligibleNativeObjectivesAreNotFullCourseJobCount", true);
			row(out, "qualifiedFullCourseEta", "UNAVAILABLE");
			for (String file : List.of(nativeFile, modelFile, castFile, shardsFile))
			{ row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		Files.move(report, output.resolve("summary.tsv"), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_FULL_NATIVE_FRONTIER drivers=%d eligible=%d->%d retainedPending=%d elapsedNs=%d%n",
			original.size(), controlOpen, candidateOpen, pending, System.nanoTime() - start);
	}

	private static BufferedWriter compressed(Path path) throws IOException
	{
		return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(path,
			java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)), StandardCharsets.UTF_8));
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

	private static Coverage coverage(Path root, List<String> summary, AcademyEnchantKernel072.Qualified kernel) throws IOException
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
					&& facts.putIfAbsent(f[0], new StockFact(f[1], f[8], f[9])) == null, "exact owner passive fact with its acquisition stage");
			}
		}
		require(facts.size() == Integer.parseInt(field(summary, "deterministicDiscoverySatisfiedSeparately")), "complete stock facts");
		final var unconditional = new HashMap<String, StockFact>();
		final var qualifiedRank = new HashMap<String, StockFact>();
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
						"the original rank acquisition lane remains traceable");
					if (kernel.laws().contains(fact.acquisitionLaw())) { qualifiedRank.put(f[0], fact); }
					else { conditioned.add(f[0]); }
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
			&& conditioned.size() + qualifiedRank.size() == Integer.parseInt(field(summary, "completeOnlyAtAlreadyAcquiredRank")),
			"complete original scope and proof partition");
		return new Coverage(Map.copyOf(unconditional), Map.copyOf(qualifiedRank), Set.copyOf(conditioned), kernel, "-", 0, "-", 0);
	}

	private static Coverage classBook(Coverage base, Path work, String pin, String index, String catalogue, String environment) throws IOException
	{
		final var openings = AcademyPassivePaperdoll072.read(work, pin, index, catalogue, environment, AcademyPassivePaperdoll072.Mode.BOOK);
		final var merged = new HashMap<>(base.unconditional());
		for (var entry : openings.entrySet())
		{
			final String id = entry.getKey();
			final var opening = entry.getValue();
			final var objective = AcademyObjectivePlan.decode(id);
			require(opening.fixture().equals(objective.fixturePin()) && hash(opening.paperdoll())
				&& opening.family().startsWith(objective.domain() + "/PRESET/CLASS_BOOK/")
				&& !base.qualifiedRank().containsKey(id) && !base.conditioned().contains(id)
				&& merged.putIfAbsent(id, new StockFact(opening.fixture(), pin, "-")) == null,
				"new class-book fact with disjoint existing evidence");
		}
		return new Coverage(Map.copyOf(merged), base.qualifiedRank(), base.conditioned(), base.kernel(), pin, openings.size(), "-", 0);
	}

	private static Coverage inactivePrepared(Coverage base, Path work, String pin, String index, String catalogue, String environment) throws IOException
	{
		final var mode = AcademyPassivePaperdoll072.Mode.INACTIVE;
		final var proof = manifest(work, pin, mode.schema);
		require(field(proof, "enchantWork").equals(base.kernel().enchant()), "same source of reachable ranks");
		final var openings = AcademyPassivePaperdoll072.read(work, pin, index, catalogue, environment, mode);
		final var merged = new HashMap<>(base.qualifiedRank());
		for (var entry : openings.entrySet())
		{
			final String id = entry.getKey();
			final var opening = entry.getValue();
			final var objective = AcademyObjectivePlan.decode(id);
			require(opening.fixture().equals(objective.fixturePin()) && hash(opening.paperdoll()) && objective.firstRank() >= 100
				&& opening.family().startsWith(objective.domain() + "/PRESET/PREPARED_CLASS_BOOK/")
				&& !base.unconditional().containsKey(id) && !base.conditioned().contains(id), "exact inactive prepared rank");
			if (!base.kernel().laws().contains(opening.acquisitionLaw())) { continue; }
			require(merged.putIfAbsent(id, new StockFact(opening.fixture(), pin, opening.acquisitionLaw())) == null, "disjoint passive evidence");
		}
		return new Coverage(base.unconditional(), Map.copyOf(merged), base.conditioned(), base.kernel(), base.bookProof(), base.bookCount(),
			pin, merged.size() - base.qualifiedRank().size());
	}

	private static Selection select(AcademyProgram070.CandidateSlice slice, Coverage coverage) throws IOException
	{
		final var pending = new TreeMap<String, AcademyContinuation.State>();
		slice.trials().forEach((id, trial) -> { if (trial.active() != null) { pending.put(id, trial.active()); } });
		final var stockSatisfied = new TreeMap<String, StockFact>();
		int preservedRanks = 0, blind = 0;
		for (String id : slice.target().drivers())
		{
			final var fact = coverage.unconditional().getOrDefault(id, coverage.qualifiedRank().get(id));
			final var objective = AcademyObjectivePlan.decode(id);
			if (!objective.blindFixturePin().isEmpty()) { blind++; }
			if (coverage.conditioned().contains(id)) { preservedRanks++; }
			if (fact == null) { continue; }
			final var recipe = slice.target().fixtures().get(fact.fixture());
			require(recipe != null && objective.matchesFixture(recipe) && !recipe.holdout()
				&& AcademyFactorizedPlan.passiveFixture(objective, recipe)
				&& (!fact.proof().equals(coverage.bookProof()) || AcademyPassivePaperdoll072.bookFixture(objective, recipe))
				&& (!fact.proof().equals(coverage.inactiveProof()) || objective.selector().isEmpty() && objective.rightSize() == 1
					&& recipe.loadout().equals("ordinary") && recipe.setup().left().getFirst().gear() == null),
				"exact original model-applicable recipe");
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
		return new Selection(control, candidate, pending, stockSatisfied, preservedRanks, blind);
	}

	private static int materialize(Path destination, int shard, AcademyProgram070.CandidateSlice slice, Coverage coverage,
		java.io.BufferedWriter report) throws IOException
	{
		final var selection = select(slice, coverage);
		final var control = selection.control();
		final var candidate = selection.candidate();
		final var stockSatisfied = selection.stock();
		final var pending = selection.pending();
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
			candidate.eligible().size(), pending.size(), selection.preservedRanks(), selection.blind(), stockSatisfied.size(), scheduled);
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
