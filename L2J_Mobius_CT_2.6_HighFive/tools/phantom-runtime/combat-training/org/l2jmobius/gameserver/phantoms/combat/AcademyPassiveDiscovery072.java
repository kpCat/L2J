package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Plans deterministic passive discovery from the full stock observation and two independent native anchors. */
final class AcademyPassiveDiscovery072
{
	private static final String SCHEMA = "ACADEMY_COMPLETE_PASSIVE_DISCOVERY/1";
	private static final String DISCOVERY = "NATIVE_DISCOVER_AND_QUALIFY";
	private static final String DRIVER_FILE = "driver-agenda.tsv.gz";
	private static final String FACT_FILE = "stock-passive-obligations.tsv.gz";
	private static final String STOCK = "STOCK_COMPLETE_PASSIVE_DISCOVERY";
	private static final String BASE_COLUMNS = "driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\tacceptedNativeMeasurement";
	private static final String KEEP = "KEEP_ORIGINAL";
	private static final String BOOK = "MODEL_ON_PREPARED_BOOK_AND_PAPERDOLL", GEAR = "MODEL_ON_EQUIPPED_STOCK_RANK";
	private static final Set<String> ROLES = Set.of("REPRESENTATIVE", "INDEPENDENT_BOUNDARY");

	private record Projection(String driver, String fixture, String opening, String family, String paperdoll, String values,
		String providers, int products, String proof) { }
	private record Anchor(String family, String role, String driver, String fixture) { }
	private record Certificate(Map<String, Projection> members, Set<String> completeFamilies, int usedAnchors) { }

	static void compile(String[] args) throws IOException
	{
		final long start = System.nanoTime();
		require(args.length == 10 && args[2].matches("[a-z][a-z0-9-]{0,39}"),
			"--complete-passive <owned run> <output> <queue> <queue SHA> <programme> <book work> <SHA> <equipped work> <SHA>");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var output = root.resolve(args[2]);
		final var queue = AcademyCampaign.plain(Path.of(args[3]));
		final var fields = manifest(queue, args[4], "ACADEMY_FACTORIZED_QUEUE/1");
		final String index = field(fields, "index"), environment = field(fields, "environment"), catalogue = field(fields, "catalogue");
		final String closed = field(fields, "acceptedDriverClosures");
		final var program = AcademyCampaign.plain(Path.of(args[5]));
		final var indexFile = AcademyCampaign.plain(program.resolve("index.tsv"));
		require(digest(indexFile).equals(index) && environment.startsWith(AcademyKnowledge.enginePin() + "\t"),
			"current accepted boundary and exact model engine");
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		final var book = readCertificate(Path.of(args[6]), args[7], false, index, catalogue, environment, closed, "-");
		final var equipped = readCertificate(Path.of(args[8]), args[9], true, index, catalogue, environment, closed, args[7]);
		final var candidates = new HashMap<>(book.members());
		for (var entry : equipped.members().entrySet())
		{ require(candidates.putIfAbsent(entry.getKey(), entry.getValue()) == null, "disjoint book and equipment families"); }
		final int initialCandidates = candidates.size();
		final int families = book.completeFamilies().size() + equipped.completeFamilies().size();
		final int anchors = book.usedAnchors() + equipped.usedAnchors();
		final var distribution = new TreeMap<String, Integer>();
		final var originals = new HashSet<String>();
		final var agenda = table(queue, fields, DRIVER_FILE);
		final int actualClosed = Integer.parseInt(closed);
		Files.createDirectory(output);
		int stock = 0, products = 0, originalBlind = 0, refused = 0, closedRows = 0;
		try (var in = reader(agenda);
			var out = AcademyFactorizedQueue072.compressed(output.resolve(DRIVER_FILE));
			var facts = AcademyFactorizedQueue072.compressed(output.resolve(FACT_FILE)))
		{
			final String columns = in.readLine();
			require(columns.startsWith(BASE_COLUMNS + "\t") && columns.endsWith("\trejectedRollLawGate"), "versioned original agenda schema");
			row(out, columns, "previousOpeningWork", "completePassiveProof");
			row(facts, "driver", "fixture", "family", "rank", "paperdoll", "stockStatPairs", "stockProviders",
				"deterministicObligations", "proof");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 28 && originals.add(f[0]), "one occurrence of every source driver");
				if (f[3].equals("true")) { originalBlind++; }
				if (f[4].equals("ACCEPTED_DRIVER_CLOSED")) { closedRows++; }
				final var p = candidates.remove(f[0]);
				if (p == null)
				{
					row(out, line, f[4], "-");
					continue;
				}
				require(f[1].equals(p.fixture()), "same recipe in proof and agenda");
				final var cert = p.opening().equals(GEAR) ? equipped : book;
				if (!cert.completeFamilies().contains(p.family()) || !mayReplace(f, p, observed))
				{
					refused++;
					row(out, line, f[4], "-");
					continue;
				}
				final String previous = f[4];
				f[4] = STOCK;
				row(out, String.join("\t", f), previous, p.proof());
				final var objective = AcademyObjectivePlan.decode(p.driver());
				row(facts, p.driver(), p.fixture(), p.family(), objective.first() + ":" + objective.firstRank(), p.paperdoll(),
					p.values(), p.providers(), p.products(), p.proof());
				stock++;
				products += p.products();
				distribution.merge(p.family(), 1, Integer::sum);
			}
		}
		require(digest(indexFile).equals(index) && candidates.isEmpty() && stock + refused == initialCandidates && originals.size() == AcademyProgram070.DRIVER_COUNT
			&& originalBlind == AcademyProgram070.HOLDOUT_COUNT && closedRows == actualClosed, "full original scope and preserved accepted states");
		try (var report = writer(output.resolve("summary.tsv")))
		{
			row(report, SCHEMA);
			row(report, "queue", args[4]);
			row(report, "index", index);
			row(report, "environment", environment);
			row(report, "book", args[7]);
			row(report, "equipped", args[9]);
			row(report, "originalDrivers", originals.size());
			row(report, "originalIndependentHoldouts", originalBlind);
			row(report, "acceptedDriverClosures", actualClosed);
			row(report, "deterministicDiscoverySatisfiedSeparately", stock);
			row(report, "deterministicObligations", products);
			row(report, "unchangedOriginalDrivers", originals.size() - stock);
			row(report, "restoredOriginalWorkFromCandidateScope", refused);
			row(report, "completePassiveFamilies", families);
			row(report, "independentNativeAnchorsAlreadyExecuted", anchors);
			row(report, "perFixtureFirstWitnessIfRunIndividually", stock);
			row(report, "perFixtureFirstWitnessWithFamilyProof", 0);
			row(report, "newNativeJobsForThisCompile", 0);
			row(report, "untouchedExactNativeFirstRequestsInInheritedQueue", field(fields, "exactDiscoveryFirstNativeAttempts"));
			row(report, "firstWitnessCostPreviouslyExcludedFromDisjointScenario", stock);
			row(report, "fullCourseEta", "UNAVAILABLE");
			row(report, "verifiedRows", 0);
			row(report, "fitQualBlindGateCredit", 0);
			for (var entry : distribution.entrySet()) { row(report, "modelFamily", entry.getKey(), entry.getValue()); }
			for (String name : List.of(DRIVER_FILE, FACT_FILE)) { row(report, "fileSha256", name, digest(output.resolve(name))); }
			for (String name : List.of("native-family-agenda.tsv", "roll-law-candidates.tsv")) { row(report, "retainedSourceSha256", name, digest(table(queue, fields, name))); }
		}
		System.out.printf("ACADEMY_COMPLETE_PASSIVE_DISCOVERY model=%d obligations=%d verifiedRows=0 elapsedNs=%d%n",
			stock, products, System.nanoTime() - start);
	}

	private static boolean mayReplace(String[] row, Projection projection, Set<String> observed)
	{
		return row[2].equals(DISCOVERY) && row[3].equals("false") && row[4].equals(projection.opening()) && row[5].equals("false")
			&& row[10].equals("-") && row[11].equals(KEEP) && row[14].equals("-") && row[18].equals(projection.opening())
			&& row[19].equals(projection.family()) && row[20].equals(projection.paperdoll()) && !observed.contains(projection.driver());
	}

	private static Certificate readCertificate(Path path, String pin, boolean equipped, String index, String catalogue,
		String environment, String closed, String parentPin) throws IOException
	{
		final var root = AcademyCampaign.plain(path);
		final String schema = "ACADEMY_PASSIVE_FAMILY_WORK/" + (equipped ? "2" : "1");
		final var rows = manifest(root, pin, schema);
		require(field(rows, "index").equals(index) && field(rows, "actuallyClosedAtAcceptedBoundary").equals(closed)
			&& field(rows, "originalDrivers").equals(Integer.toString(AcademyProgram070.DRIVER_COUNT))
			&& field(rows, "originalIndependentHoldouts").equals(Integer.toString(AcademyProgram070.HOLDOUT_COUNT))
			&& field(rows, "verifiedRows").equals("0") && field(rows, "qualificationAndBlindCredit").equals("0")
			&& (!equipped || field(rows, "inheritedBookWorkSha").equals(parentPin)), "matching stock passive certificate");
		final Map<String, Anchor> anchors = new HashMap<>();
		final var fixtures = new HashSet<String>();
		final var roles = new HashSet<String>();
		final Path reservations = table(root, rows, "reserved.tsv");
		try (var in = reader(reservations))
		{
			final String[] f = in.readLine().split("\t", -1);
			final boolean ancestry = f.length == 9 ? f[8].equals(parentPin) : !equipped && f.length == 8;
			require(ancestry && f[0].equals(schema) && f[1].equals(index) && f[2].equals(catalogue)
				&& hash(f[3]) && String.join("\t", f[4], f[5], f[6]).equals(environment) && hash(f[7]),
				"same engine, model stock, geodata, index and exact native trainer");
			header(in, "family", "driver", "fixture", "role");
			for (String line; (line = in.readLine()) != null;)
			{
				final var a = line.split("\t", -1);
				require(a.length == 4 && ROLES.contains(a[3]) && fixtures.add(a[2]) && roles.add(a[0] + "\t" + a[3])
					&& anchors.putIfAbsent(a[1], new Anchor(a[0], a[3], a[1], a[2])) == null, "independent passive anchors");
			}
		}
		require(anchors.size() == Integer.parseInt(field(rows, "nativeFamilyChecksExecuted")), "same executed anchor denominator");
		final var members = readProjections(table(root, rows, "work-by-driver.tsv.gz"), pin, equipped);
		require(members.size() == Integer.parseInt(field(rows, "modelOpeningObservations")), "all original projections");
		final Map<String, Map<String, Projection>> paired = new HashMap<>();
		try (var in = reader(table(root, rows, "native.tsv")))
		{
			header(in, schema, digest(reservations));
			header(in, "family", "driver", "fixture", "outcome", "components", "matched", "sceneNanos");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7, "one passive anchor result");
				final var anchor = anchors.remove(f[1]);
				require(anchor != null && anchor.family().equals(f[0]) && anchor.fixture().equals(f[2])
					&& Long.parseLong(f[6]) > 0 && Set.of("true", "false").contains(f[5]), "matching original anchor");
				final var p = members.get(anchor.driver());
				if (p == null || !f[3].equals("MEASURED") || !f[5].equals("true") || !p.fixture().equals(f[2])
					|| !p.family().equals(f[0]) || p.products() != Integer.parseInt(f[4])) { continue; }
				paired.computeIfAbsent(p.family(), unused -> new HashMap<>()).put(anchor.role(), p);
			}
		}
		require(anchors.isEmpty(), "every reserved native anchor has its result");
		final var complete = new HashSet<String>();
		for (var entry : paired.entrySet())
		{
			final var pair = entry.getValue();
			if (pair.keySet().equals(ROLES)
				&& independent(pair.get("REPRESENTATIVE"), pair.get("INDEPENDENT_BOUNDARY"), equipped))
			{ complete.add(entry.getKey()); }
		}
		return new Certificate(members, Set.copyOf(complete), complete.size() * ROLES.size());
	}

	private static boolean independent(Projection representative, Projection boundary, boolean equipped)
	{
		final var first = AcademyObjectivePlan.decode(representative.driver());
		final var second = AcademyObjectivePlan.decode(boundary.driver());
		return !first.professions().getFirst().equals(second.professions().getFirst()) && first.first() != second.first()
			&& (equipped ? !representative.paperdoll().equals(boundary.paperdoll()) : first.level() != second.level());
	}

	private static Map<String, Projection> readProjections(Path path, String pin, boolean equipped) throws IOException
	{
		final var projections = new HashMap<String, Projection>();
		final String opening = equipped ? GEAR : BOOK;
		int total = 0, blind = 0;
		try (var in = reader(path))
		{
			require(in.readLine().endsWith("\tpassiveStockInput\tpassiveValues" + (equipped ? "\tpassiveProviders" : "")), "passive projection columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (equipped ? 23 : 22), "passive projection row");
				total++;
				if (f[3].equals("true")) { blind++; }
				if (!f[18].equals(opening)) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(f[2].equals(DISCOVERY) && f[3].equals("false") && objective.component() && objective.selector().isEmpty()
					&& objective.single() && objective.itemId() == 0 && objective.linkedSource().isEmpty()
					&& objective.leftSize() == 1 && objective.rightSize() == 1 && objective.blindFixturePin().isEmpty()
					&& f[1].equals(objective.fixturePin()) && objective.first() > 0 && objective.firstRank() > 0
					&& f[12].equals("-") && f[13].equals("-") && f[14].equals(KEEP) && f[19].startsWith(objective.domain() + "/") && hash(f[20]),
					"only an acquired owner passive with no runtime progression or stochastic acquisition");
				final int changes = changed(f[21]);
				final Set<String> providers = equipped ? Set.of(f[22].split(";", -1)) : Set.of();
				require(changes > 0 && providers.stream().allMatch(s -> AcademyStockEquipment072.state(objective, s, 1d)),
					"complete passive change and exact granted rank");
				final var p = new Projection(f[0], f[1], opening, f[19], f[20], f[21], equipped ? f[22] : "-", changes + providers.size(), pin);
				require(projections.putIfAbsent(f[0], p) == null, "one stock observation on an original fixture");
			}
		}
		require(total == AcademyProgram070.DRIVER_COUNT && blind == AcademyProgram070.HOLDOUT_COUNT, "complete passive certificate universe");
		return projections;
	}

	private static int changed(String values) throws IOException
	{
		final var seen = new HashSet<String>();
		int result = 0;
		for (String field : values.split(";", -1))
		{
			final var stat = field.split(":", -1);
			require(stat.length == 3 && stat[0].matches("[A-Z][A-Z0-9_]{0,43}") && seen.add(stat[0]), "one value per observed stat");
			final double before = Double.parseDouble(stat[1]), after = Double.parseDouble(stat[2]);
			require(Double.isFinite(before) && Double.isFinite(after) && Double.toHexString(before).equals(stat[1])
				&& Double.toHexString(after).equals(stat[2]), "finite native calculator pair");
			if (before != after) { result++; }
		}
		return result;
	}

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private AcademyPassiveDiscovery072() { }
}
