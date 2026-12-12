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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
	private static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT);

	private record Source(String course, String manifest, String boundary, int jobs, boolean terminal) { }
	private record Request(Source source, Job job, String request, String receipt)
	{
		String driver() { return "n-1" + AcademySemantic071.componentScene(AcademyObjectivePlan.decode(job.objectiveId())); }
		String provenance() { return source.manifest() + "/" + job.index() + "/" + receipt; }
	}
	private record Observation(double value, String legacy, String candidate) { }
	private record Block(Request request, Map<String, Observation> values) { }
	private record Bounds(int lower, BitSet selected)
	{
		int upper() { return selected.cardinality(); }
	}
	private static final class Forcing
	{
		int receipts, exclusive;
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
		require(args.length == 8 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <programme> <index SHA> <engine SHA> <stock SHA> <source filename> <source SHA> <output name>");
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path programme = AcademyCampaign.plain(Path.of(args[1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(owner) && !stock.equals(owner) && args[5].matches("[a-z0-9-]{1,32}\\.tsv")
			&& args[7].matches("[a-z0-9-]{1,32}") && AcademyKnowledge.enginePin().equals(args[3])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[4]), "pinned isolated stock");
		final Path index = AcademyCampaign.plain(programme.resolve("index.tsv"));
		require(PhantomSimCompatibility052.fileFingerprint(index).equals(args[2]), "pinned accepted index");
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
		int boundFit = 0;
		for (var request : fit)
		{
			if (!original.contains(request.driver())) { continue; }
			final var values = observations(courses, request, legacy, candidate);
			cohorts.computeIfAbsent(request.driver(), unused -> new ArrayList<>()).add(new Block(request, values));
			boundFit++;
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		require(PhantomSimCompatibility052.fileFingerprint(index).equals(args[2]), "accepted index changed during replay");
		write(Files.createDirectory(owner.resolve(args[7])), args, totalFit, boundFit, cohorts, System.nanoTime() - started);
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

	private static Map<String, Observation> observations(Path courses, Request request, AcademyStockDebit071.Rules legacy,
		AcademyStockDebit071.Rules candidate) throws IOException
	{
		final String jobFile = String.format(Locale.ROOT, "%05d", request.job().index());
		final Path receipts = AcademyCampaign.plain(courses.resolve(request.source().course()).resolve("receipts"));
		final String raw = read(AcademyCampaign.plain(receipts.resolve(jobFile + ".tsv")), AcademyCampaign.RESULT_LIMIT);
		final String expectedRequest = request.source().manifest() + "\n" + request.request() + "\n";
		require(digest(raw).equals(request.receipt()) && read(AcademyCampaign.plain(receipts.resolve(jobFile + ".request")),
			Job.REQUEST_LIMIT).equals(expectedRequest), "receipt/request links");
		final var result = AcademyCampaignWorker.decode(raw, request.source().manifest(), request.job());
		if (!result.outcome().equals("MEASURED") || result.opening() == null) { return Map.of(); }
		final var objective = AcademyObjectivePlan.decode(request.job().objectiveId());
		final var resultValues = new TreeMap<String, Observation>();
		for (var entry : AcademyAdaptivePlanner.componentValues(objective, result).entrySet())
		{
			final String component = entry.getKey();
			if (!AcademyObjectivePlan.supported(AcademyAdaptivePlanner.discoveredComponent(objective, component), true)) { continue; }
			final double value = entry.getValue();
			resultValues.put(component, new Observation(value, legacy.proof(objective, result, component, value),
				candidate.proof(objective, result, component, value)));
		}
		return Map.copyOf(resultValues);
	}

	private static void write(Path out, String[] args, int totalFit, int boundFit, Map<String, List<Block>> cohorts, long buildNs) throws IOException
	{
		final String workload = "cohorts.tsv", obligationMap = "observed-fit.tsv", selected = "selected-receipts.tsv";
		final String membership = "fit-membership.tsv", blockers = "blocking-families.tsv";
		final Map<String, Forcing> blocking = new TreeMap<>();
		long legacyLower = 0, legacyUpper = 0, candidateLower = 0, candidateUpper = 0, savings = 0, regressions = 0;
		int exactLegacy = 0, exactCandidate = 0, duplicatedSeeds = 0, noObservation = 0, components = 0, shortage = 0;
		int minAdditional = 0, cohortsWithDeficits = 0, noUsableProduct = 0, forcedInCandidate = 0;
		final long started = System.nanoTime();
		try (var rows = Files.newBufferedWriter(out.resolve(workload), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var fits = Files.newBufferedWriter(out.resolve(obligationMap), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var receipts = Files.newBufferedWriter(out.resolve(selected), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			var members = Files.newBufferedWriter(out.resolve(membership), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(rows, "driver", "archiveJobs", "distinctNonConflictingSeeds", "products", "controlLower", "controlUpper", "candidateLower",
				"candidateUpper", "provenWindowBoundOmissions", "controlExact", "candidateExact",
				"candidateForced", "withoutUsableProduct", "minAdditionalEligibleFit");
			row(fits, "driver", "componentContext", "observed", "controlDemand", "candidateDemand", "controlProof", "candidateProof");
			row(receipts, "driver", "sourceManifestJobReceipt", "usedInControl", "usedInCandidate");
			row(members, "driver", "componentContext", "sourceManifestJobReceipt");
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
			row(summary, SCHEMA);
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
			row(summary, "buildNanos", buildNs);
			row(summary, "solveNanos", solveNs);
			for (String filename : List.of(workload, obligationMap, selected, membership, blockers))
			{ row(summary, "fileSha256", filename, PhantomSimCompatibility052.fileFingerprint(out.resolve(filename))); }
		}
		System.out.printf("ACADEMY_FIT_WORKLOAD archiveFit=%d bound=%d cohorts=%d products=%d exact=%d/%d control=%d..%d candidate=%d..%d omissions=%d%n",
			totalFit, boundFit, cohorts.size(), components, exactLegacy, exactCandidate, legacyLower, legacyUpper, candidateLower, candidateUpper, savings);
	}

	private static String operation(String component)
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
				if (gain > best)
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
