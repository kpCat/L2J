package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;

/** Conditional changes in native FIT demand, over a previously verified archive matrix. */
public final class AcademyFitJointWork072
{
	private static final String VERSION = "ACADEMY_FIT_JOINT_WORK/1";
	private static final int SAMPLE = 24;

	private enum Scenario
	{
		OBSERVED, NPC_BURST_PROXY, MATCHED_OPENING_ROLLS, JOINT_DAMAGE, JOINT_WITH_OWNER_CAST_COSTS,
		SETTLEMENT_VALUES, JOINT_WITH_SETTLEMENT_VALUES;

		boolean needsSettlementProof() { return this == SETTLEMENT_VALUES || this == JOINT_WITH_SETTLEMENT_VALUES; }
	}

	private record Product(int observed, int demand, boolean alreadyExact, BitSet receipts) { }
	private record Block(String provenance, long millis, boolean openingMatched) { }
	private record Cohort(List<Block> blocks, Map<String, Integer> byReceipt, Map<String, Product> products)
	{
		Cohort() { this(new ArrayList<>(), new HashMap<>(), new TreeMap<>()); }
	}

	private static final class Totals
	{
		long lower, upper, costLower, costUpper, extraFloor, relaxed, exact;
	}

	private static final class ResidualOperation
	{
		int products, independentDeficit, mandatoryReceipts, exclusiveReceipts;
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 10 && args.length != 12)
		{ throw new IllegalArgumentException("AcademyFitJointWork072 <owned run> <output name> <FIT directory> <FIT SHA> "
			+ "<catalogue directory> <catalogue SHA> <magic rank file> <magic SHA> <physical rank file> <physical SHA> [<marker proof> <marker SHA>]"); }
		DatabaseFactory.disableForProcess();
		final long start = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		require(args[1].matches("[a-z][a-z0-9-]{0,39}"), "output name");
		final Path archive = AcademyCampaign.plain(Path.of(args[2]));
		final Path plan = AcademyCampaign.plain(Path.of(args[4]));
		final var archiveSummary = manifest(archive, args[3], "ACADEMY_FIT_WORKLOAD/2");
		final var planSummary = manifest(plan, args[5], "ACADEMY_FACTORIZED_PLAN/25");
		final var workload = Files.readAllLines(checked(plan, planSummary, "workload.tsv"));
		final String index = field(archiveSummary, "index");
		require(index.equals(field(workload, "acceptedIndexSha256")) && field(planSummary, "drivers").equals("319108")
			&& field(archiveSummary, "projectionScope").equals("RETROSPECTIVE_EXACT_FIT_ONLY")
			&& field(archiveSummary, "qualificationAndBlindCredit").equals("0"), "sealed catalogue, index and FIT scope");
		final Set<String> independent = new HashSet<>();
		for (String[] fields : rows(checked(plan, planSummary, "holdout-references.tsv"), "driver\timmutableFixturePin"))
		{
			require(fields.length == 2 && isPin(fields[1]) && independent.add(fields[0]), "independent BLIND reference");
		}
		require(independent.size() == 26, "independent BLIND denominator");
		final var modeledRanks = new HashSet<String>();
		final String magicStock = ranks(Path.of(args[6]), args[7], "ACADEMY_MAGIC_DAMAGE_LAW/1", modeledRanks);
		require(magicStock.equals(ranks(Path.of(args[8]), args[9], "ACADEMY_PHYSICAL_DAMAGE_LAW/1", modeledRanks)), "stock for model rank inventory");
		final var settlementKinds = args.length == 12 ? settlementKinds(Path.of(args[10]), args[11], archiveSummary) : Set.<String>of();
		final Scenario residualScenario = settlementKinds.isEmpty() ? Scenario.JOINT_WITH_OWNER_CAST_COSTS : Scenario.JOINT_WITH_SETTLEMENT_VALUES;
		final var cohorts = readCohorts(archive, archiveSummary, independent);
		require(cohorts.size() == number(archiveSummary, "observedCohorts")
			&& cohorts.values().stream().mapToInt(c -> c.products().size()).sum() == number(archiveSummary, "observedComponents"),
			"archived cohort and product denominator");

		final Path out = root.resolve(args[1]);
		Files.createDirectory(out);
		final var totals = new EnumMap<Scenario, Totals>(Scenario.class);
		final Map<String, ResidualOperation> residual = new TreeMap<>();
		try (var rows = writer(out.resolve("cohorts.tsv")); var assignments = writer(out.resolve("selected-fit.tsv"));
			var changes = writer(out.resolve("changed-demand.tsv")))
		{
			row(rows, "driver", "scenario", "jobsLower", "jobsUpper", "sceneMsLower", "sceneMsUpper", "additionalEligibleFitLower");
			row(assignments, "driver", "scenario", "sourceManifestJobReceipt");
			row(changes, "driver", "scenario", "component", "originalDemand", "conditionalDemand", "originalTarget", "conditionalTarget", "available");
			for (var entry : cohorts.entrySet())
			{
				final String driver = entry.getKey();
				final Cohort cohort = entry.getValue();
				final long[] costs = cohort.blocks().stream().mapToLong(Block::millis).toArray();
				for (Scenario scenario : Scenario.values())
				{
					if (scenario.needsSettlementProof() && settlementKinds.isEmpty()) { continue; }
					final var total = totals.computeIfAbsent(scenario, unused -> new Totals());
					final var evidence = new ArrayList<BitSet>();
					final var demand = new ArrayList<Integer>();
					final Map<Integer, Set<String>> mandatory = new HashMap<>();
					int extra = 0;
					for (var product : cohort.products().entrySet())
					{
						final String key = product.getKey();
						final Product value = product.getValue();
						final int originalTarget = value.alreadyExact() ? 1 : SAMPLE;
						final int conditionalTarget = conditionalTarget(scenario, key, value, cohort, modeledRanks, settlementKinds);
						final int needed = Math.min(value.observed(), conditionalTarget);
						if (conditionalTarget != originalTarget)
						{
							row(changes, driver, scenario, key, value.demand(), needed, originalTarget, conditionalTarget, value.observed());
							total.relaxed++;
						}
						if (needed > 0)
						{
							evidence.add(value.receipts());
							demand.add(needed);
							extra = Math.max(extra, conditionalTarget - value.observed());
							if (scenario == residualScenario)
							{
								final String operation = AcademyFitWorkload072.operation(key);
								final var remaining = residual.computeIfAbsent(operation, unused -> new ResidualOperation());
								remaining.products++;
								remaining.independentDeficit += Math.max(0, conditionalTarget - value.observed());
								if (needed == value.observed())
								{ value.receipts().stream().forEach(i -> mandatory.computeIfAbsent(i, unused -> new HashSet<>()).add(operation)); }
							}
						}
					}
					for (var operations : mandatory.values())
					{
						for (String operation : operations)
						{
							final var remaining = residual.get(operation);
							remaining.mandatoryReceipts++;
							if (operations.size() == 1) { remaining.exclusiveReceipts++; }
						}
					}
					final var planBounds = AcademyFitWorkload072.plan(evidence, demand, costs.length, null);
					final var costBounds = AcademyFitWorkload072.price(evidence, demand, costs, planBounds);
					total.lower += planBounds.lower();
					total.upper += planBounds.upper();
					total.costLower += costBounds.lower();
					total.costUpper += costBounds.upper();
					total.extraFloor += extra;
					if (planBounds.lower() == planBounds.upper()) { total.exact++; }
					row(rows, driver, scenario, planBounds.lower(), planBounds.upper(), costBounds.lower(), costBounds.upper(), extra);
					for (int i = costBounds.selected().nextSetBit(0); i >= 0; i = costBounds.selected().nextSetBit(i + 1))
					{ row(assignments, driver, scenario, cohort.blocks().get(i).provenance()); }
				}
			}
		}
		try (var operations = writer(out.resolve("residual-operations.tsv")))
		{
			row(operations, "operation", "remainingProducts", "missingObservationsBeforeSharing", "mandatoryFitReceipts", "exclusiveMandatoryFitReceipts");
			for (var entry : residual.entrySet())
			{
				final var value = entry.getValue();
				row(operations, entry.getKey(), value.products, value.independentDeficit, value.mandatoryReceipts, value.exclusiveReceipts);
			}
		}
		final var observed = totals.get(Scenario.OBSERVED);
		require(field(archiveSummary, "candidateFitSubsetBounds").equals(observed.lower + "\t" + observed.upper)
			&& field(archiveSummary, "minimumAdditionalEligibleFitForObservedProducts").equals(Long.toString(observed.extraFloor)),
			"recomputed observed job baseline");
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, VERSION);
			row(summary, "index", index);
			row(summary, "catalogue", args[5], 319108, independent.size());
			row(summary, "archive", args[3], field(archiveSummary, "exactComponentFitJoined"), cohorts.size(), field(archiveSummary, "observedComponents"));
			row(summary, "modelRanks", args[7], args[9], modeledRanks.size(), magicStock);
			if (!settlementKinds.isEmpty()) { row(summary, "settlementProof", args[11], "PAYLOAD_ONLY_KEEPS_TRIALS"); }
			row(summary, "residualOperationScenario", residualScenario);
			row(summary, "provenNativeJobsSaved", 0);
			row(summary, "qualificationAndBlindCredit", 0);
			row(summary, "scope", "OBSERVED_FIT_ONLY_NO_ADMISSION_OR_FUTURE_COURSE_CREDIT");
			row(summary, "scenarioColumns", "scenario", "jobsLower", "jobsUpper", "sceneMsLowerAtChosenSlots", "sceneMsUpperAtChosenSlots",
				"additionalEligibleFitLowerForObservedProducts", "relaxedProducts", "exactCohortJobCounts");
			for (var entry : totals.entrySet())
			{
				final var total = entry.getValue();
				row(summary, "scenario", entry.getKey(), total.lower, total.upper, total.costLower, total.costUpper, total.extraFloor,
					total.relaxed, total.exact);
			}
			for (String file : List.of("cohorts.tsv", "selected-fit.tsv", "changed-demand.tsv", "residual-operations.tsv"))
			{ row(summary, "fileSha256", file, PhantomSimCompatibility052.fileFingerprint(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_FIT_JOINT_WORK cohorts=%d observed=%d..%d joint=%d..%d elapsedNs=%d%n",
			cohorts.size(), observed.lower, observed.upper, totals.get(Scenario.JOINT_DAMAGE).lower, totals.get(Scenario.JOINT_DAMAGE).upper,
			System.nanoTime() - start);
	}

	private static Map<String, Cohort> readCohorts(Path archive, List<String> manifest, Set<String> independent) throws IOException
	{
		final Map<String, Cohort> cohorts = new TreeMap<>();
		int archiveJobs = 0;
		for (String[] f : rows(checked(archive, manifest, "fit-scene-receipts.tsv"),
			"driver\tsourceManifestJobReceipt\tsceneMillis\tcountedSeed\tcontrolSelected\tcandidateSelected\thypotheticalSelected\topeningContextMatched"))
		{
			require(f.length == 8 && !independent.contains(f[0]) && f[0].startsWith("n-1_")
				&& f[1].matches("[a-f0-9]{64}/[0-9]+/[a-f0-9]{64}"), "non-holdout FIT provenance");
			final Cohort cohort = cohorts.computeIfAbsent(f[0], unused -> new Cohort());
			archiveJobs++;
			if (!flag(f[3])) { continue; }
			require(cohort.byReceipt().putIfAbsent(f[1], cohort.blocks().size()) == null, "unique counted FIT receipt");
			final long millis = Long.parseLong(f[2]);
			require(millis >= 0, "nonnegative scene price");
			cohort.blocks().add(new Block(f[1], millis, flag(f[7])));
		}
		require(archiveJobs == number(manifest, "exactComponentFitJoined"), "archive receipt denominator");
		for (String[] f : rows(checked(archive, manifest, "observed-fit.tsv"),
			"driver\tcomponentContext\tobserved\tcontrolDemand\tcandidateDemand\tcontrolProof\tcandidateProof"))
		{
			require(f.length == 7 && AcademyKnowledge.validComponent(f[1]) && cohorts.containsKey(f[0]), "known FIT cohort and component");
			final int seen = Integer.parseInt(f[2]), demand = Integer.parseInt(f[4]);
			final boolean exact = !f[6].equals("-");
			require(seen > 0 && demand == (exact ? 1 : Math.min(seen, SAMPLE)) && (!exact || isPin(f[6])), "archived evidence quota");
			require(cohorts.get(f[0]).products().putIfAbsent(f[1], new Product(seen, demand, exact, new BitSet())) == null, "unique component");
		}
		for (String[] f : rows(checked(archive, manifest, "fit-membership.tsv"), "driver\tcomponentContext\tsourceManifestJobReceipt"))
		{
			require(f.length == 3 && cohorts.containsKey(f[0]), "FIT membership cohort");
			final Cohort cohort = cohorts.get(f[0]);
			final Integer index = cohort.byReceipt().get(f[2]);
			final Product product = cohort.products().get(f[1]);
			require(index != null && product != null && !product.receipts().get(index), "distinct membership on counted receipt");
			product.receipts().set(index);
		}
		require(cohorts.values().stream().flatMap(c -> c.products().values().stream())
			.allMatch(p -> p.observed() == p.receipts().cardinality()), "membership matches observed independent FIT blocks");
		return cohorts;
	}

	private static int conditionalTarget(Scenario scenario, String key, Product p, Cohort cohort, Set<String> ranks, Set<String> settlements)
	{
		if (p.alreadyExact()) { return 1; }
		if (scenario == Scenario.OBSERVED) { return SAMPLE; }
		if (scenario.needsSettlementProof() && key.startsWith("K@0:0@") && !key.contains("@LINK:")
			&& settlements.stream().anyMatch(marker -> key.endsWith(AcademyStockDebit071.SETTLEMENT_COMPONENT + marker + ":TARGET"))) { return 1; }
		if (scenario == Scenario.SETTLEMENT_VALUES) { return SAMPLE; }
		final String operation = AcademyFitWorkload072.operation(key);
		final int first = key.indexOf('@'), second = key.indexOf('@', first + 1);
		final boolean proxy = operation.equals("NpcBurst:INSTANT:HP_FACTOR") && first > 0 && second > first
			&& key.startsWith("@NPC_BURST:", second) && ranks.contains(key.substring(first + 1, second));
		if (scenario != Scenario.MATCHED_OPENING_ROLLS && proxy) { return 0; }
		if (scenario == Scenario.NPC_BURST_PROXY) { return SAMPLE; }
		if ((operation.equals("BasicAttack:TRIAL:HIT") || operation.equals("BasicAttack:TRIAL:CRIT_GIVEN_HIT"))
			&& p.receipts().stream().allMatch(i -> cohort.blocks().get(i).openingMatched())) { return 1; }
		if ((scenario == Scenario.JOINT_WITH_OWNER_CAST_COSTS || scenario == Scenario.JOINT_WITH_SETTLEMENT_VALUES)
			&& key.endsWith(":OWNER") && !key.contains("@LINK:") && !key.contains("@ITEM:")
			&& Set.of("Cast:DEBIT:MP_COST", "Cast:DEBIT:SOUL_COST", "Cast:DEBIT:CHARGE_COST", "Cast:CLOCK:REUSE_MS").contains(operation))
		{ return 1; }
		return SAMPLE;
	}

	private static Set<String> settlementKinds(Path file, String pin, List<String> archive) throws IOException
	{
		final String suffix = " engine=" + field(archive, "engine") + " stock=" + field(archive, "stock")
			+ " terminal=" + AcademyStockDebit071.TERMINAL_069;
		final var kinds = new HashSet<String>();
		for (String line : readPinned(file, pin))
		{
			if (!line.startsWith(AcademyStockDebit071.SETTLEMENT_SCHEMA + " ")) { continue; }
			final var parts = line.split(" ");
			require(parts.length == 7 && parts[1].startsWith("outcome=") && parts[2].startsWith("independentFitSeeds=")
				&& parts[3].startsWith("proof=") && isPin(parts[3].substring(6))
				&& Integer.parseInt(parts[2].substring("independentFitSeeds=".length())) >= 2 && line.endsWith(suffix), "native settlement proof");
			final String kind = parts[1].substring("outcome=".length());
			require(AcademyStockDebit071.settlementOperation(kind) && kinds.add(kind), "unique native settlement outcome");
		}
		require(kinds.size() == 2, "both native settlement payloads attested");
		return Set.copyOf(kinds);
	}

	private static String ranks(Path file, String sha, String schema, Set<String> into) throws IOException
	{
		final var lines = readPinned(file, sha);
		final String[] head = lines.getFirst().split("\t", -1);
		require(lines.size() > 2 && head.length == 4 && head[0].equals(schema) && isPin(head[2]) && isPin(head[3])
			&& lines.get(1).equals("rank\ttarget"), "model inventory header");
		for (int i = 2; i < lines.size(); i++)
		{
			final var f = lines.get(i).split("\t", -1);
			require(f.length == 2 && f[0].matches("[0-9]+:[0-9]+") && into.add(f[0]), "unique model rank");
		}
		return head[3];
	}

	private static Path checked(Path directory, List<String> manifest, String name) throws IOException
	{
		final Path path = AcademyCampaign.plain(directory.resolve(name));
		require(filePin(path).equals(field(manifest, "fileSha256\t" + name)), "table pin " + name);
		return path;
	}

	private static List<String> manifest(Path directory, String sha, String schema) throws IOException
	{
		final var rows = readPinned(directory.resolve("summary.tsv"), sha);
		require(!rows.isEmpty() && rows.getFirst().equals(schema), "manifest schema " + schema);
		return rows;
	}

	private static List<String> readPinned(Path path, String sha) throws IOException
	{
		final Path file = AcademyCampaign.plain(path);
		require(isPin(sha) && filePin(file).equals(sha), "input pin " + file.getFileName());
		return Files.readAllLines(file);
	}

	private static String filePin(Path path) throws IOException
	{ return PhantomSimCompatibility052.fileFingerprint(path); }

	private static List<String[]> rows(Path path, String header) throws IOException
	{
		final var lines = Files.readAllLines(path);
		require(!lines.isEmpty() && lines.getFirst().equals(header), "columns " + path.getFileName());
		return lines.stream().skip(1).map(line -> line.split("\t", -1)).toList();
	}

	private static String field(List<String> manifest, String label) throws IOException
	{
		final String prefix = label + "\t";
		final var lines = manifest.stream().filter(line -> line.startsWith(prefix)).toList();
		require(lines.size() == 1, "unique field " + label);
		return lines.getFirst().substring(prefix.length());
	}

	private static int number(List<String> manifest, String label) throws IOException
	{ return Integer.parseInt(field(manifest, label)); }

	private static boolean flag(String value) throws IOException
	{
		require(value.equals("true") || value.equals("false"), "boolean field");
		return Boolean.parseBoolean(value);
	}

	private static boolean isPin(String hash) { return hash.matches("[a-f0-9]{64}"); }

	private static BufferedWriter writer(Path path) throws IOException
	{ return Files.newBufferedWriter(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE); }

	private static void row(BufferedWriter out, Object... fields) throws IOException
	{
		for (int i = 0; i < fields.length; i++)
		{
			if (i > 0) { out.write('\t'); }
			out.write(fields[i].toString());
		}
		out.write('\n');
	}

	private static void require(boolean valid, String reason) throws IOException
	{ if (!valid) { throw new IOException("ACADEMY_FIT_JOINT_WORK " + reason); } }

	private AcademyFitJointWork072() { }
}
