package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPassivePaperdoll072.Mode;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Plans deterministic passive discovery from the full stock observation and two independent native anchors. */
final class AcademyPassiveDiscovery072
{
	private static final String SCHEMA = "ACADEMY_COMPLETE_PASSIVE_DISCOVERY/1";
	private static final String COMPOSED_SCHEMA = "ACADEMY_COMPLETE_PASSIVE_DISCOVERY/2";
	private static final String DISCOVERY = "NATIVE_DISCOVER_AND_QUALIFY";
	private static final String DRIVER_FILE = "driver-agenda.tsv.gz";
	private static final String FACT_FILE = "stock-passive-obligations.tsv.gz";
	private static final String STOCK = "STOCK_COMPLETE_PASSIVE_DISCOVERY";
	private static final String CONDITIONED_STOCK = "STOCK_COMPLETE_PASSIVE_AT_ACQUIRED_RANK";
	private static final String BASE_COLUMNS = "driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\tacceptedNativeMeasurement";
	private static final String KEEP = "KEEP_ORIGINAL";
	private static final String BOOK = "MODEL_ON_PREPARED_BOOK_AND_PAPERDOLL", GEAR = "MODEL_ON_EQUIPPED_STOCK_RANK";
	private static final String ENCHANTED = "MODEL_ON_PREPARED_ENCHANTED_RANK";
	private static final Set<String> ROLES = Set.of("REPRESENTATIVE", "INDEPENDENT_BOUNDARY");

	private record Projection(String driver, String fixture, String opening, String family, String paperdoll, String values,
		String providers, int products, String proof, String acquisitionLaw)
	{
		boolean conditioned() { return !acquisitionLaw.equals("-"); }
	}
	private record Anchor(String family, String role, String driver, String fixture) { }
	private record Certificate(Map<String, Projection> members, Set<String> completeFamilies, int usedAnchors) { }
	private record QueueInputs(String index, String catalogue, String environment, String closed) { }

	static void compile(String[] args) throws Exception
	{
		final long start = System.nanoTime();
		final boolean composed = args.length == 22 && args[10].equals("--compose");
		require((args.length == 10 || composed) && args[2].matches("[a-z][a-z0-9-]{0,39}"),
			"--complete-passive <owned run> <output> <queue> <queue SHA> <programme> <book work> <SHA> <equipped work> <SHA>"
				+ " [--compose <enchanted work> <SHA> <enchant law work> <SHA> <paperdoll work> <SHA> <program work> <SHA>"
				+ " <prepared program work> <SHA> <owned geo>]");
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
		final var inputs = new QueueInputs(index, catalogue, environment, closed);
		final var certificates = new ArrayList<Certificate>();
		certificates.add(readCertificate(Path.of(args[6]), args[7], BOOK, inputs, "-", "-"));
		certificates.add(readCertificate(Path.of(args[8]), args[9], GEAR, inputs, args[7], "-"));
		if (composed) { certificates.addAll(composedCertificates(args, root, program, inputs)); }
		final var candidates = new HashMap<String, Projection>();
		final var complete = new HashSet<String>();
		int anchors = 0;
		for (var certificate : certificates)
		{
			for (var entry : certificate.members().entrySet())
			{ require(candidates.putIfAbsent(entry.getKey(), entry.getValue()) == null, "disjoint passive certificates"); }
			for (String family : certificate.completeFamilies())
			{ require(complete.add(family), "unique passive family"); }
			anchors += certificate.usedAnchors();
		}
		final int initialCandidates = candidates.size();
		final var distribution = new TreeMap<String, Integer>();
		final var originals = new HashSet<String>();
		final var acquisitionLaws = new HashSet<String>();
		final var agenda = table(queue, fields, DRIVER_FILE);
		final int actualClosed = Integer.parseInt(closed);
		Files.createDirectory(output);
		int stock = 0, conditioned = 0, products = 0, originalBlind = 0, refused = 0, closedRows = 0;
		try (var in = reader(agenda);
			var out = AcademyFactorizedQueue072.compressed(output.resolve(DRIVER_FILE));
			var facts = AcademyFactorizedQueue072.compressed(output.resolve(FACT_FILE)))
		{
			final String columns = in.readLine();
			require(columns.startsWith(BASE_COLUMNS + "\t") && columns.endsWith("\trejectedRollLawGate"), "versioned original agenda schema");
			row(out, columns, "previousOpeningWork", "completePassiveProof");
			final String factColumns = "driver\tfixture\tfamily\trank\tpaperdoll\tstockStatPairs\tstockProviders\tdeterministicObligations\tproof";
			if (composed) { row(facts, factColumns, "acquisitionLaw"); }
			else { row(facts, factColumns); }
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
				if (!complete.contains(p.family()) || !mayReplace(f, p, observed))
				{
					refused++;
					row(out, line, f[4], "-");
					continue;
				}
				final String previous = f[4];
				if (p.conditioned())
				{
					conditioned++;
					acquisitionLaws.add(p.acquisitionLaw());
				}
				f[4] = p.conditioned() ? CONDITIONED_STOCK : STOCK;
				row(out, String.join("\t", f), previous, p.proof());
				final var objective = AcademyObjectivePlan.decode(p.driver());
				final String fact = String.join("\t", p.driver(), p.fixture(), p.family(), objective.first() + ":" + objective.firstRank(),
					p.paperdoll(), p.values(), p.providers(), Integer.toString(p.products()), p.proof());
				if (composed) { row(facts, fact, p.acquisitionLaw()); }
				else { row(facts, fact); }
				stock++;
				products += p.products();
				distribution.merge(p.family(), 1, Integer::sum);
			}
		}
		require(digest(indexFile).equals(index) && candidates.isEmpty() && stock + refused == initialCandidates && originals.size() == AcademyProgram070.DRIVER_COUNT
			&& originalBlind == AcademyProgram070.HOLDOUT_COUNT && closedRows == actualClosed, "full original scope and preserved accepted states");
		try (var report = writer(output.resolve("summary.tsv")))
		{
			row(report, composed ? COMPOSED_SCHEMA : SCHEMA);
			row(report, "queue", args[4]);
			row(report, "index", index);
			row(report, "environment", environment);
			row(report, "book", args[7]);
			row(report, "equipped", args[9]);
			if (composed)
			{
				row(report, "enchanted", args[12]);
				row(report, "rankAcquisitionWork", args[14]);
				row(report, "paperdoll", args[16]);
				row(report, "program", args[18]);
				row(report, "preparedProgram", args[20]);
				row(report, "completeOnlyAtAlreadyAcquiredRank", conditioned);
				row(report, "unconditionalOnRankAcquisition", stock - conditioned);
				row(report, "distinctAcquisitionLawsStillSeparate", acquisitionLaws.size());
			}
			row(report, "originalDrivers", originals.size());
			row(report, "originalIndependentHoldouts", originalBlind);
			row(report, "acceptedDriverClosures", actualClosed);
			row(report, "deterministicDiscoverySatisfiedSeparately", stock);
			row(report, "deterministicObligations", products);
			row(report, "unchangedOriginalDrivers", originals.size() - stock);
			row(report, "restoredOriginalWorkFromCandidateScope", refused);
			row(report, "completePassiveFamilies", complete.size());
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
		final boolean acquisition = projection.conditioned()
			? row[10].equals("STOCK_DISTRIBUTION") && row[11].equals(AcademyEnchantWork072.CONDITIONED)
			: row[10].equals("-") && row[11].equals(KEEP);
		return row[2].equals(DISCOVERY) && row[3].equals("false") && row[4].equals(projection.opening()) && row[5].equals("false")
			&& acquisition && row[14].equals("-") && row[18].equals(projection.opening())
			&& row[19].equals(projection.family()) && row[20].equals(projection.paperdoll()) && !observed.contains(projection.driver());
	}

	private static List<Certificate> composedCertificates(String[] args, Path root, Path program, QueueInputs inputs) throws Exception
	{
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[21]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& inputs.environment().equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true),
				AcademyOrdinaryGeometry.fingerprint(geo))), "same isolated stock and Geo as the original family projections");
		final Path enchant = Path.of(args[13]);
		final var manifest = manifest(enchant, args[14], AcademyEnchantWork072.SCHEMA);
		require(field(manifest, "index").equals(inputs.index()) && inputs.environment().startsWith(field(manifest, "engine") + "\t"
			+ field(manifest, "stock") + "\t"), "same sealed stochastic acquisition source");
		final var rankInputs = AcademyPassiveFamily072.enchantInputs(table(enchant, manifest, AcademyEnchantWork072.INPUTS));
		final var laws = AcademyPassiveFamily072.enchantLaws(table(enchant, manifest, AcademyEnchantWork072.LAWS));
		final var enchanted = readCertificate(Path.of(args[11]), args[12], ENCHANTED, inputs, args[9], args[14]);
		for (var p : enchanted.members().values()) { requireAcquisition(p, rankInputs, laws); }
		final var prepared = readProgram(Path.of(args[19]), args[20], Mode.PREPARED, inputs, Map.of(), args[14]);
		for (var p : prepared.members().values()) { requireAcquisition(p, rankInputs, laws); }
		try
		{
			AcademyCampaign.loadCatalogueStock(stock, true);
			final var paperdoll = readEquippedProgram(Path.of(args[15]), args[16], Mode.EQUIPMENT, inputs, program);
			final var programRules = readEquippedProgram(Path.of(args[17]), args[18], Mode.PROGRAM, inputs, program);
			StockCombatTrainingCapture.requireDatabaseFree();
			return List.of(enchanted, paperdoll, programRules, prepared);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void requireAcquisition(Projection projection, Map<String, String> inputs,
		Map<String, AcademyEnchantWork072.PassiveEntry> laws) throws IOException
	{
		final String expected = inputs.get(rankInput(AcademyObjectivePlan.decode(projection.driver())));
		require(projection.acquisitionLaw().equals(expected) && laws.containsKey(expected) && laws.get(expected).success() > 0,
			"same positive stock acquisition law for the exact owner, level, skill and rank");
	}

	private static String rankInput(Objective objective)
	{
		return objective.professions().getFirst() + ":" + objective.level() + ":" + objective.first() + ":" + objective.firstRank();
	}

	private static Certificate readEquippedProgram(Path source, String pin, Mode mode, QueueInputs inputs, Path program) throws Exception
	{
		final var old = AcademyPassivePaperdoll072.read(source, pin, inputs.index(), inputs.catalogue(), inputs.environment(), mode);
		final var providers = new HashMap<String, List<AcademyPassiveCalculatorWork072.Provider>>();
		final var sourceIndex = AcademyProgram070.visitDriverRecipes(program, o -> old.containsKey(o.id()), (objective, recipe) ->
		{
			final var opening = old.get(objective.id());
			if (opening == null) { return; }
			require(recipe != null && objective.matchesFixture(recipe) && AcademyFactorizedPlan.passiveFixture(objective, recipe)
				&& opening.fixture().equals(objective.fixturePin()), "same original passive provider recipe " + objective.id());
			final var gear = recipe.setup().left().getFirst().gear();
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			require(gear != null && rank != null && (mode == Mode.PROGRAM ? !AcademyPassiveStats.program(rank).isEmpty()
				: AcademyPassiveStats.calculatorDefinition(rank) || AcademyPassiveStats.traitDefinition(rank)), "exact stock equipment passive rank");
			final var sourceProviders = AcademyPassiveCalculatorWork072.providers(AcademyEquipment066.optionGrant(gear, rank),
				AcademyEquipment066.setGrant(gear, rank), AcademyEquipment066.itemGrant(gear, rank));
			final String kinds = sourceProviders.stream().map(p -> p.kind() + "-" + p.operation()).sorted()
				.collect(java.util.stream.Collectors.joining("+"));
			require(!sourceProviders.isEmpty() && opening.family().startsWith(objective.domain() + "/" + gear.shot() + "/" + kinds + "/")
				&& providers.putIfAbsent(objective.id(), sourceProviders) == null, "same exact providers as the witnessed paperdoll family");
		});
		require(sourceIndex.index().equals(inputs.index()) && providers.keySet().equals(old.keySet()), "all projected owners and providers reconstructed");
		return programCertificate(source, pin, mode, old, providers);
	}

	private static Certificate readProgram(Path source, String pin, Mode mode, QueueInputs inputs,
		Map<String, List<AcademyPassiveCalculatorWork072.Provider>> providers, String enchantPin) throws IOException
	{
		final var summary = manifest(source, pin, mode.schema);
		require(field(summary, "enchantWork").equals(enchantPin), "prepared calculator uses the same acquisition catalogue");
		return programCertificate(source, pin, mode,
			AcademyPassivePaperdoll072.read(source, pin, inputs.index(), inputs.catalogue(), inputs.environment(), mode), providers);
	}

	private static Certificate programCertificate(Path source, String pin, Mode mode, Map<String, AcademyPassivePaperdoll072.Opening> openings,
		Map<String, List<AcademyPassiveCalculatorWork072.Provider>> providers) throws IOException
	{
		final var rows = manifest(source, pin, mode.schema);
		final var members = new HashMap<String, Projection>();
		final var families = new HashSet<String>();
		for (var entry : openings.entrySet())
		{
			final String driver = entry.getKey();
			final var p = entry.getValue();
			final var objective = AcademyObjectivePlan.decode(driver);
			final var sources = providers.getOrDefault(driver, List.of()).stream().map(AcademyPassiveCalculatorWork072.Provider::suffix).toList();
			final int changes = changed(p.values());
			require(objective.component() && objective.selector().isEmpty() && objective.single() && objective.leftSize() == 1 && objective.rightSize() == 1
				&& objective.itemId() == 0 && objective.linkedSource().isEmpty() && objective.blindFixturePin().isEmpty()
				&& objective.fixturePin().equals(p.fixture()) && objective.first() > 0 && objective.firstRank() > 0
				&& hash(p.paperdoll()) && changes > 0 && (mode == Mode.PREPARED
					? sources.isEmpty() && hash(p.acquisitionLaw()) && p.family().startsWith(objective.domain() + "/PRESET/PREPARED_CLASS_BOOK/")
					: !sources.isEmpty() && p.acquisitionLaw().equals("-")
						&& sources.stream().allMatch(s -> AcademyStockEquipment072.state(objective, s, 1d))), "complete registered passive domain");
			members.put(driver, new Projection(driver, p.fixture(), p.work(), p.family(), p.paperdoll(), p.values(),
				sources.isEmpty() ? "-" : String.join(";", sources), changes + sources.size(), pin, p.acquisitionLaw()));
			families.add(p.family());
		}
		require(families.size() == Integer.parseInt(field(rows, "matchedFamilies")) && families.size() * 2 <= Integer.parseInt(field(rows, "nativeChecks")),
			"every used calculator family has independent native borders");
		return new Certificate(members, Set.copyOf(families), families.size() * 2);
	}

	private static Certificate readCertificate(Path path, String pin, String mode, QueueInputs inputs,
		String parentPin, String enchantPin) throws IOException
	{
		final var root = AcademyCampaign.plain(path);
		final boolean enchanted = mode.equals(ENCHANTED), equipped = mode.equals(GEAR);
		final String schema = "ACADEMY_PASSIVE_FAMILY_WORK/" + (enchanted ? "3" : equipped ? "2" : "1");
		final var rows = manifest(root, pin, schema);
		require(field(rows, "index").equals(inputs.index()) && field(rows, "actuallyClosedAtAcceptedBoundary").equals(inputs.closed())
			&& field(rows, "originalDrivers").equals(Integer.toString(AcademyProgram070.DRIVER_COUNT))
			&& field(rows, "originalIndependentHoldouts").equals(Integer.toString(AcademyProgram070.HOLDOUT_COUNT))
			&& field(rows, "verifiedRows").equals("0") && field(rows, "qualificationAndBlindCredit").equals("0")
			&& (!equipped || field(rows, "inheritedBookWorkSha").equals(parentPin))
			&& (!enchanted || field(rows, "inheritedPassiveWorkSha").equals(parentPin) && field(rows, "acquisitionWorkSha").equals(enchantPin)),
			"matching stock passive certificate");
		final Map<String, Anchor> anchors = new HashMap<>();
		final var fixtures = new HashSet<String>();
		final var roles = new HashSet<String>();
		final Path reservations = table(root, rows, "reserved.tsv");
		try (var in = reader(reservations))
		{
			final String[] f = in.readLine().split("\t", -1);
			final boolean ancestry = enchanted ? f.length == 10 && f[8].equals(parentPin) && f[9].equals(enchantPin)
				: f.length == 9 ? f[8].equals(parentPin) : !equipped && f.length == 8;
			require(ancestry && f[0].equals(schema) && f[1].equals(inputs.index()) && f[2].equals(inputs.catalogue())
				&& hash(f[3]) && String.join("\t", f[4], f[5], f[6]).equals(inputs.environment()) && hash(f[7]),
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
		final var members = readProjections(table(root, rows, "work-by-driver.tsv.gz"), pin, mode);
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
				&& independent(pair.get("REPRESENTATIVE"), pair.get("INDEPENDENT_BOUNDARY"), equipped || enchanted))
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

	private static Map<String, Projection> readProjections(Path path, String pin, String opening) throws IOException
	{
		final var projections = new HashMap<String, Projection>();
		final boolean enchanted = opening.equals(ENCHANTED), equipped = opening.equals(GEAR);
		final String columns = "\tpassiveStockInput\tpassiveValues" + (enchanted
			? "\tpassiveProviders\tpassiveAcquisitionLaw\tpassiveAcquisitionSuccessPerStart" : equipped ? "\tpassiveProviders" : "");
		int total = 0, blind = 0;
		try (var in = reader(path))
		{
			require(in.readLine().endsWith(columns), "passive projection columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (enchanted ? 25 : equipped ? 23 : 22), "passive projection row");
				total++;
				if (f[3].equals("true")) { blind++; }
				if (!f[18].equals(opening)) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(f[2].equals(DISCOVERY) && f[3].equals("false") && objective.component() && objective.selector().isEmpty()
					&& objective.single() && objective.itemId() == 0 && objective.linkedSource().isEmpty()
					&& objective.leftSize() == 1 && objective.rightSize() == 1 && objective.blindFixturePin().isEmpty()
					&& f[1].equals(objective.fixturePin()) && objective.first() > 0 && objective.firstRank() > 0
					&& f[19].startsWith(objective.domain() + "/") && hash(f[20]), "only an acquired owner passive with no runtime progression");
				final boolean acquisition = enchanted ? f[12].equals("0:" + rankInput(objective))
					&& f[13].equals("STOCK_DISTRIBUTION") && f[14].equals(AcademyEnchantWork072.CONDITIONED) && f[22].equals("-")
					&& hash(f[23]) && Double.parseDouble(f[24]) > 0 && Double.parseDouble(f[24]) <= 1
					: f[12].equals("-") && f[13].equals("-") && f[14].equals(KEEP);
				require(acquisition, "retain the original acquisition dependency");
				final int changes = changed(f[21]);
				final Set<String> providers = equipped ? Set.of(f[22].split(";", -1)) : Set.of();
				require(changes > 0 && providers.stream().allMatch(s -> AcademyStockEquipment072.state(objective, s, 1d)),
					"complete passive change and exact granted rank");
				final var p = new Projection(f[0], f[1], opening, f[19], f[20], f[21], equipped ? f[22] : "-", changes + providers.size(), pin,
					enchanted ? f[23] : "-");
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
