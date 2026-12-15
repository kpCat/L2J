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
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Bind qualified stock alternatives to a complete native agenda without changing the course ledger. */
public final class AcademyInitialNativeReduction072
{
	static final String SCHEMA = "ACADEMY_INITIAL_NATIVE_REDUCTION/1";
	private static final String APPLICATION = "ACADEMY_STOCK_ROLL_APPLICATION/1";
	static final String MEMBERS = "initial-members.tsv.gz";
	static final String[] MEMBER_COLUMNS = { "driver", "fixture", "legacyWork", "initialWork", "modelRules",
		"stockRanks", "proofUnits", "courseCredit" };
	private static final int MAX_BRIDGE = 512 * 1024;

	private record Key(String stage, String driver, String fixture, String seed) { }
	private record RollPlan(Path root, List<String> manifest) { }
	private record Programs(Map<String, String> byDriver, Set<String> replacedUnits) { }
	private record Workload(long original, long displaced, long issuedRetained, long qualifiedConditionDisplacements) { }
	record ApplicationEvidence(Stage stage, String scope, String pin, long seed) { }

	static Map<String, ApplicationEvidence> retainedApplications(Path root, String[] args, String plan, String index, String engine,
		Map<String, String> families) throws IOException
	{
		final var result = new HashMap<String, ApplicationEvidence>();
		if (args.length == 11) { return result; }
		final var directory = root.resolve("initial-roll-application");
		final var proofs = proofIndex(directory);
		for (int i = 11; i < args.length; i += 2)
		{
			final var replay = bridge(root, args[i], args[i + 1]);
			require(replay.getFirst().startsWith(APPLICATION + "/BATCH\t"), "retained application uses an independently read legacy bridge");
			retainBridge(root, replay, replay, plan, index, engine, families, new HashMap<>());
			for (Stage stage : Stage.values())
			{
				final var fields = replay.get(2 + stage.ordinal()).split("\t", -1);
				try (var in = reader(proofs.get(fields[7])))
				{
					final String scope = in.readLine().split("\t", -1)[1];
					for (String line; (line = in.readLine()) != null;)
					{
						final var f = line.split("\t", -1);
						require(result.putIfAbsent(f[0], new ApplicationEvidence(stage, scope, f[2], Long.parseLong(f[1]))) == null,
							"one retained application receipt per condition");
					}
				}
			}
		}
		return result;
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length > 0 && args[0].equals("--remaining"))
		{
			AcademyInitialRemainingWork072.export(args);
			return;
		}
		int programOffset = 6;
		while (args.length >= programOffset + 3 && args[programOffset].equals("--exact-prior-roll-plan")) { programOffset += 3; }
		final boolean priorRollPlan = programOffset != 6;
		final boolean stockPrograms = args.length >= programOffset + 3 && args[programOffset].equals("--stock-programs");
		final int firstBridge = programOffset + (stockPrograms ? 3 : 0);
		require(args.length >= (stockPrograms ? firstBridge : 10) && (args.length - firstBridge) % 4 == 0
			&& (!priorRollPlan || args.length > firstBridge)
			&& args[5].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <initial plan> <plan SHA> <initial cost> <cost SHA> <new agenda>"
				+ " [--stock-programs <verified initial plan with stock programs> <SHA>]"
				+ " [--exact-prior-roll-plan <prior initial plan> <SHA>]... before --stock-programs"
				+ " <native application report> <SHA> <independent replay> <SHA> ...");
		DatabaseFactory.disableForProcess();
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var plan = owned(root, args[1]);
		final var initial = manifest(plan, args[2], AcademyInitialCurriculum072.SCHEMA);
		final var cost = manifest(owned(root, args[3]), args[4], "ACADEMY_INITIAL_RETAINED_CONTINUATIONS/1");
		final String index = field(initial, "index");
		final String engine = field(initial, "environment").split("\t", -1)[0];
		require(field(cost, "nativePlan").split("\t", -1)[0].equals(args[2]) && field(cost, "index").equals(index),
			"same priced native agenda");
		final var originalOrders = table(plan, initial, "initial-orders.tsv");
		final var stockUnits = units(plan, initial, "STOCK_ROLL");
		final var sources = new java.util.TreeMap<String, RollPlan>();
		sources.put(args[2], new RollPlan(plan, initial));
		for (int i = 6; i < programOffset; i += 3)
		{
			final var bridgePlan = owned(root, args[i + 1]);
			final var bridgeManifest = manifest(bridgePlan, args[i + 2], AcademyInitialCurriculum072.SCHEMA);
			for (String key : List.of("index", "environment", "scope", "catalogue", "sourceWave", "acceptedActualClosures"))
			{ require(field(initial, key).equals(field(bridgeManifest, key)), "unchanged stock proof boundary " + key); }
			for (String name : List.of("original-blind.tsv", "retained-native-fit.tsv"))
			{ require(digest(table(plan, initial, name)).equals(digest(table(bridgePlan, bridgeManifest, name))), "preserved " + name); }
			require(AcademyInitialEvidence072.rankSource(initial).equals(AcademyInitialEvidence072.rankSource(bridgeManifest))
				&& stockUnits.equals(units(bridgePlan, bridgeManifest, "STOCK_ROLL")), "exact qualified stock roll contracts");
			require(sources.putIfAbsent(args[i + 2], new RollPlan(bridgePlan, bridgeManifest)) == null, "distinct sealed stock roll source");
		}
		final var bindings = new HashMap<Key, String>();
		final var priorBindings = new java.util.TreeMap<String, Map<Key, String>>();
		final var families = new HashSet<String>();
		final var currentExact = new HashSet<String>();
		final var inheritedExact = new HashSet<String>();
		final var issues = AcademyInitialEvidence072.issued(root);
		for (int i = firstBridge; i < args.length; i += 4)
		{
			final var nativeReport = bridge(root, args[i], args[i + 1]);
			final var replay = bridge(root, args[i + 2], args[i + 3]);
			final var boundary = replay.getFirst().split("\t", -1);
			final boolean joint = boundary[0].equals(AcademyInitialThreshold072.APPLICATION + "/BATCH");
			require(boundary.length == 8 && (!joint || boundary[4].matches("[op]")), "pinned stock application domain");
			final boolean inherited = !boundary[1].equals(args[2]);
			final boolean exactSingle = !joint && boundary[6].startsWith(AcademyInitialThreshold072.AUTHORITY);
			final var source = sources.get(boundary[1]);
			require(source != null && (!inherited || joint || exactSingle),
				"only stock authority from a declared source plan can carry exact reservations");
			if (inherited && exactSingle)
			{
				require(sameFamilyConditions(source, sources.get(args[2]), boundary[4]),
					"carry a single stock threshold only with unchanged named conditions in each independent phase");
			}
			final var selected = joint ? AcademyInitialCurriculumFit072.continuousFamilies(
				source.root(), source.manifest(), boundary[4]) : stockUnits;
			final var admitted = retainBridge(root, nativeReport, replay,
				boundary[1], index, engine, selected, inherited ? priorBindings.computeIfAbsent(boundary[1], unused -> new HashMap<>()) : bindings);
			for (String unit : admitted) { require(families.add(unit), "one independently admitted displacement per stock family"); }
			if (exactSingle)
			{
				currentExact.addAll(admitted);
				if (inherited)
				{
					requireIssuedApplication(root, replay, boundary[1], issues);
					inheritedExact.addAll(admitted);
				}
			}
		}
		final long empiricalSlots = applicationCoveredSampleShortage(plan, initial, cost, currentExact);
		final var carryCounts = new java.util.TreeMap<String, List<Integer>>();
		for (var inherited : priorBindings.entrySet())
		{
			final var source = sources.get(inherited.getKey());
			final var reservations = inherited.getValue();
			final int proved = reservations.size();
			keepExactOrders(table(source.root(), source.manifest(), "initial-orders.tsv"), originalOrders, reservations);
			carryCounts.put(inherited.getKey(), List.of(proved, reservations.size()));
			for (var order : reservations.entrySet())
			{ require(bindings.putIfAbsent(order.getKey(), order.getValue()) == null, "one authority per displaced physical order"); }
		}
		final var programs = stockPrograms ? stockPrograms(plan, initial, owned(root, args[programOffset + 1]), args[programOffset + 2])
			: new Programs(Map.of(), Set.of());
		final var destination = root.resolve(args[5]);
		require(Files.notExists(destination, NOFOLLOW_LINKS), "new native agenda");
		Files.createDirectory(destination);
		final var orders = destination.resolve("initial-orders.tsv");
		final var retired = destination.resolve("model-substitutions.tsv");
		final Workload totals;
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			totals = writeOrders(originalOrders, orders, retired, bindings, programs, inheritedExact,
				AcademyInitialEvidence072.issued(root).keySet());
		}
		final long original = totals.original(), count = totals.displaced();
		require(original == Long.parseLong(field(cost, "nativeOrders").split("\t", -1)[0]), "complete original native budget");
		final var summary = new StringWriter();
		try (var out = new BufferedWriter(summary))
		{
			row(out, SCHEMA);
			row(out, "base", args[2], args[4], index, field(initial, "environment"));
			row(out, "scope", field(initial, "scope"));
			row(out, "acceptedActualClosures", field(cost, "acceptedActualClosures"));
			row(out, "modelInputsToEvaluate", field(cost, "modelInputsToEvaluate"));
			row(out, "independentOriginalBlind", field(cost, "independentOriginalBlind"), digest(table(plan, initial, "original-blind.tsv")));
			row(out, "wholeNativeJobsBeforeDisplacedAfter", original, count, original - count);
			if (totals.issuedRetained() != 0)
			{ row(out, "stockSubstitutionsRetainedIssued", totals.issuedRetained()); }
			if (!inheritedExact.isEmpty())
			{ row(out, "inheritedExactThresholds", inheritedExact.size(), totals.qualifiedConditionDisplacements()); }
			row(out, "conditionedStockFamiliesQualified", families.size(), stockUnits.size());
			for (var carry : carryCounts.entrySet())
			{ row(out, "priorRollOrders", carry.getKey(), carry.getValue().get(0), carry.getValue().get(1), "ONLY_BYTE_IDENTICAL_RESERVATIONS"); }
			if (stockPrograms)
			{
				row(out, "stockProgramEvidence", args[programOffset + 2], AcademyInitialComposition072.STOCK_PROGRAM,
					programs.byDriver().size(), programs.replacedUnits().size(), count - bindings.size() - totals.qualifiedConditionDisplacements());
				row(out, "stockLifecycleOrder", AcademyInitialComposition072.LIFECYCLE_ORDER, "NO_ISSUED_FIXTURE_DISPLACEMENT");
				row(out, "reductionReader", AcademyCampaign.trainerPin());
			}
			final var interval = field(cost, "sharedCurrentPhaseConditionalInitialJobs").split("\t", -1);
			if (empiricalSlots > 0) { row(out, "unneededEmpiricalRollSampleSlots", empiricalSlots, "EXACT_THRESHOLD_WITH_NATIVE_APPLICATION_PROOF"); }
			row(out, "conditionalRemainingIncludingRetainedHistory", Long.parseLong(interval[0]) - count - empiricalSlots,
				Long.parseLong(interval[1]) - count - empiricalSlots);
			row(out, "rateAssumption", field(cost, "rateAssumption"));
			row(out, "qualifiedFullCourseEta", field(cost, "qualifiedFullCourseEta"));
			row(out, "newCourseReceipts", 0);
			for (int i = firstBridge; i < args.length; i += 4) { row(out, "applicationEvidence", args[i + 1], args[i + 3]); }
			for (var path : List.of(orders, retired)) { row(out, "fileSha256", path.getFileName(), digest(path)); }
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(destination.resolve("summary.tsv"), summary.toString(), 64 * 1024);
	}

	private static boolean sameFamilyConditions(RollPlan first, RollPlan second, String unit) throws IOException
	{
		require(unit.matches("[a-f0-9]{64}"), "exact proof unit for native condition comparison");
		final var conditions = familyConditions(first, unit);
		return conditions.keySet().equals(java.util.EnumSet.allOf(Stage.class)) && conditions.equals(familyConditions(second, unit));
	}

	private static Map<Stage, Set<String>> familyConditions(RollPlan plan, String unit) throws IOException
	{
		final var result = new java.util.EnumMap<Stage, Set<String>>(Stage.class);
		try (var in = reader(table(plan.root(), plan.manifest(), "initial-strata.tsv")))
		{
			header(in, "unit", "stage", "stratum", "witness");
			for (String line; (line = in.readLine()) != null;)
			{
				if (!line.startsWith(unit + "\t")) { continue; }
				final var fields = line.split("\t", -1);
				require(fields.length == 4 && result.computeIfAbsent(Stage.valueOf(fields[1]), unused -> new HashSet<>()).add(fields[2]),
					"one named stock condition per phase");
			}
		}
		return result;
	}

	private static void requireIssuedApplication(Path root, List<String> replay, String plan,
		Map<String, AcademyInitialEvidence072.Issue> issues) throws IOException
	{
		final var proofs = proofIndex(root.resolve("initial-roll-application"));
		for (Stage stage : Stage.values())
		{
			final var report = replay.get(2 + stage.ordinal()).split("\t", -1);
			try (var in = reader(proofs.get(report[7])))
			{
				final var scope = in.readLine().split("\t", -1)[1];
				for (String line; (line = in.readLine()) != null;)
				{
					final var issue = issues.get(line.split("\t", -1)[0]);
					require(issue != null && issue.stage() == stage && issue.plan().equals(plan) && issue.scope().equals(scope),
						"retained stock application must keep its recorded phase and provenance");
				}
			}
		}
	}

	private static long applicationCoveredSampleShortage(Path plan, List<String> initial, List<String> cost,
		Set<String> currentExact) throws IOException
	{
		if (currentExact.isEmpty()) { return 0; }
		long samples = 0;
		try (var in = reader(table(plan, initial, "initial-units.tsv")))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var row = line.split("\t", -1);
				require(row.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "sealed stock phase sample counts");
				if (!currentExact.contains(row[0])) { continue; }
				require(row[1].equals("STOCK_ROLL") && row[10].equals("0"), "only the exact threshold sample quota can be removed");
				samples += Long.parseLong(row[9]);
			}
		}
		if (samples == 0) { return 0; }
		final var priced = field(cost, "nativeOrders").split("\t", -1);
		final var deficits = field(initial, "stockRollDeficits").split("\t", -1);
		require(priced.length == 6 && deficits.length == 2 && priced[4].equals(deficits[0])
			&& samples <= Long.parseLong(priced[4]), "only previously priced empirical roll sample slots can be removed");
		return samples;
	}

	private static void keepExactOrders(Path prior, Path current, Map<Key, String> bindings) throws IOException
	{
		final var exact = new HashMap<Key, String>();
		try (var in = reader(prior))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed prior native agenda");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "prior native agenda row");
				final var key = new Key(f[0], f[2], f[3], f[5]);
				final var unit = bindings.get(key);
				if (unit == null) { continue; }
				require(f[1].equals("PRIMITIVE") && f[4].equals("0") && f[6].equals("1") && f[8].equals(unit)
					&& exact.putIfAbsent(key, line) == null, "prior proof displaces only a dedicated primitive");
			}
		}
		require(exact.size() == bindings.size(), "every inherited proof names its exact original reservation");
		final var equivalent = new HashSet<Key>();
		try (var in = reader(current))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed next native agenda");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "next native agenda row");
				final var key = new Key(f[0], f[2], f[3], f[5]);
				if (line.equals(exact.get(key))) { require(equivalent.add(key), "unique unchanged prior reservation"); }
			}
		}
		bindings.keySet().retainAll(equivalent);
	}

	static Map<String, String> units(Path plan, List<String> summary, String work) throws IOException
	{
		final var result = new HashMap<String, String>();
		try (var in = reader(table(plan, summary, "initial-units.tsv")))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "sealed unit row");
				if (f[1].equals(work))
				{
					final String prior = result.putIfAbsent(f[0], f[2]);
					require(prior == null || prior.equals(f[2]), "same proof contract across phases");
				}
			}
		}
		return result;
	}

	private static Programs stockPrograms(Path base, List<String> original, Path candidate, String pin) throws IOException
	{
		final var refined = manifest(candidate, pin, AcademyInitialCurriculum072.SCHEMA);
		for (String field : List.of("index", "environment", "catalogue", "sourceWave", "scope", "acceptedActualClosures",
			"independentOriginalBlind"))
		{
			require(field(original, field).equals(field(refined, field)), "same exact stock programme boundary: " + field);
		}
		require(AcademyInitialEvidence072.rankSource(original).equals(AcademyInitialEvidence072.rankSource(refined))
			&& field(refined, "stockEffectProgramContract").equals(AcademyInitialComposition072.STOCK_PROGRAM)
			&& digest(table(base, original, "original-blind.tsv")).equals(digest(table(candidate, refined, "original-blind.tsv"))),
			"native target selection stays mandatory and original holdouts are unchanged");
		final var compositions = units(base, original, "COMPOSITION");
		final var programs = units(candidate, refined, "STOCK_EFFECT_PROGRAM");
		final var byRank = new HashMap<String, String>();
		try (var in = reader(table(candidate, refined, AcademyInitialCurriculum072.EFFECT_PROGRAMS)))
		{
			header(in, "exactRank", "contract", "nativeTargetType", "general", "pve", "pvp", "self");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && f[1].startsWith(AcademyInitialComposition072.STOCK_PROGRAM + "/")
					&& byRank.putIfAbsent(f[0], f[1]) == null, "one conditional stock effect program per exact rank");
			}
		}
		final var lifecycleByRank = lifecyclePrograms(candidate, refined, programs);
		final var attacksByDriver = attackPrograms(candidate, refined, programs);
		final var replaced = new HashSet<String>();
		final var open = new HashSet<String>();
		final var byDriver = new HashMap<String, String>();
		int members = 0;
		try (var before = reader(table(base, original, MEMBERS)); var after = reader(table(candidate, refined, MEMBERS)))
		{
			header(before, MEMBER_COLUMNS);
			header(after, MEMBER_COLUMNS);
			for (String line; (line = before.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				final String revised = after.readLine();
				require(revised != null, "complete refined member map");
				final var g = revised.split("\t", -1);
				require(f.length == 8 && g.length == 8 && Arrays.equals(f, 0, 6, g, 0, 6)
					&& f[7].equals("NONE") && f[7].equals(g[7]), "preserve every exact driver and its course credit");
				members++;
				final var oldIds = List.of(f[6].split(","));
				final var newIds = List.of(g[6].split(","));
				final var oldPrograms = oldIds.stream().filter(compositions::containsKey).toList();
				if (oldPrograms.isEmpty()) { continue; }
				final var match = newIds.stream().filter(programs::containsKey).toList();
				if (match.size() != 1)
				{
					open.addAll(oldPrograms);
					continue;
				}
				final String rank = f[5].split(",", -1)[0], replacement = match.getFirst();
				final String program = programs.get(replacement);
				require(f[3].equals("MECHANICAL_PROGRAM") && (program.equals(byRank.get(rank)) || program.equals(lifecycleByRank.get(rank))
					|| program.equals(attacksByDriver.get(f[0])))
					&& oldIds.stream().filter(id -> !compositions.containsKey(id)).toList()
						.equals(newIds.stream().filter(id -> !programs.containsKey(id)).toList()),
					"replace only composition for the same rank with every other obligation retained");
				replaced.addAll(oldPrograms);
				require(byDriver.putIfAbsent(f[0], replacement) == null, "unique stock composition replacement");
			}
			require(after.readLine() == null && members == AcademyProgram070.DRIVER_COUNT, "all original drivers present");
		}
		replaced.removeAll(open);
		return new Programs(byDriver, replaced);
	}

	private static Map<String, String> attackPrograms(Path candidate, List<String> manifest, Map<String, String> programs) throws IOException
	{
		if (manifest.stream().noneMatch(line -> line.startsWith("stockAttackSourceOrderContract\t"))) { return Map.of(); }
		require(field(manifest, "stockAttackSourceOrderContract").split("\t", -1)[0].equals(AcademyInitialEffectOutcome072.SOURCE_ORDER),
			"known stock attack order scope");
		final var known = new HashMap<String, String>();
		units(candidate, manifest, "STOCK_COMPOSITION").forEach((id, contract) ->
		{
			if (contract.startsWith(AcademyInitialEffectOutcome072.SOURCE_ORDER + "/")) { programs.put(id, contract); }
		});
		try (var in = reader(table(candidate, manifest, AcademyInitialCurriculum072.ATTACK_PROGRAMS)))
		{
			header(in, "driver", "fixture", "source", "contract");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "sealed attack source columns");
				final var driver = AcademyObjectivePlan.decode(f[0]);
				require(AcademyInitialEffectOutcome072.openingAttack(driver) && driver.fixturePin().equals(f[1])
					&& f[3].equals(AcademyInitialEffectOutcome072.AttackSource.valueOf(f[2]).contract())
					&& known.putIfAbsent(f[0], f[3]) == null, "one conditional attack program for an exact non-holdout scene");
			}
		}
		return known;
	}

	private static Map<String, String> lifecyclePrograms(Path candidate, List<String> manifest, Map<String, String> programs) throws IOException
	{
		if (manifest.stream().noneMatch(line -> line.startsWith("stockLifecycleOrderContract\t"))) { return Map.of(); }
		require(field(manifest, "stockLifecycleOrderContract").split("\t", -1)[0].equals(AcademyInitialComposition072.LIFECYCLE_ORDER),
			"known scope and native prerequisites for life cycle order");
		final var known = new HashMap<String, String>();
		units(candidate, manifest, "STOCK_COMPOSITION").forEach((id, contract) ->
		{
			if (contract.startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER + "/")) { programs.put(id, contract); }
		});
		try (var in = reader(table(candidate, manifest, AcademyInitialCurriculum072.LIFECYCLE_PROGRAMS)))
		{
			header(in, "exactRank", "contract");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 2 && fields[0].matches("[0-9]+:[0-9]+")
					&& fields[1].startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER + "/")
					&& known.putIfAbsent(fields[0], fields[1]) == null, "one life cycle order per stock rank");
			}
		}
		return known;
	}

	static Path owned(Path root, String value) throws IOException
	{
		final var path = AcademyCampaign.plain(Path.of(value));
		require(path.startsWith(root) && !path.equals(root), "owned reduction evidence");
		return path;
	}

	private static List<String> bridge(Path root, String value, String pin) throws IOException
	{
		final var input = owned(root, value);
		require(Files.isRegularFile(input, NOFOLLOW_LINKS) && Files.size(input) <= MAX_BRIDGE && digest(input).equals(pin),
			"exact bounded stock application report");
		final var lines = Files.readAllLines(input);
		require(lines.size() > 7, "complete stock application report");
		return lines;
	}

	private static Set<String> retainBridge(Path root, List<String> nativeReport, List<String> replay, String plan, String index, String engine,
		Map<String, String> stockUnits, Map<Key, String> bindings) throws IOException
	{
		require(nativeReport.size() == replay.size() && nativeReport.getFirst().equals(replay.getFirst()), "same bridge and replay");
		final var info = replay.getFirst().split("\t", -1);
		final String schema = info[0].equals(AcademyInitialThreshold072.APPLICATION + "/BATCH") ? AcademyInitialThreshold072.APPLICATION : APPLICATION;
		final boolean joint = !schema.equals(APPLICATION);
		require(info.length == 8 && info[0].equals(schema + "/BATCH") && info[1].equals(plan) && info[2].equals(index)
			&& info[3].matches("[a-f0-9]{64}") && info[7].equals("NO_COURSE_CREDIT"), "exact stock application and curriculum");
		final var families = new HashMap<String, String>();
		if (joint)
		{
			require(info[5].equals(schema), "registered joint continuous application");
			stockUnits.forEach((unit, contract) ->
			{
				if (AcademyInitialThreshold072.continuous(contract, info[4])) { families.put(unit, contract); }
			});
		}
		else
		{
			require(info[5].equals(stockUnits.get(info[4])), "exact admitted stock family");
			families.put(info[4], info[5]);
		}
		final var proofs = proofIndex(root.resolve("initial-roll-application"));
		final boolean exact = info[6].startsWith(AcademyInitialThreshold072.AUTHORITY);
		final String threshold = joint ? AcademyInitialThreshold072.applicationProof(families, info[4], engine)
			: exact ? AcademyInitialThreshold072.proof(info[5], engine) : "";
		require(joint ? info[6].equals(threshold)
			: exact ? info[6].equals(AcademyInitialThreshold072.AUTHORITY + threshold) : info[6].matches("[a-f0-9]{64}"),
			"exact stock threshold authority or pinned empirical evaluator");
		final var kernels = exact || joint ? Map.<String, Path>of() : proofIndex(root.resolve("initial-roll-kernel"));
		final var witnessed = new HashSet<String>();
		String prior = "-";
		long expected = 0;
		for (Stage stage : Stage.values())
		{
			final int position = 2 + stage.ordinal();
			final var applied = nativeReport.get(position).split("\t", -1);
			final var restored = replay.get(position).split("\t", -1);
			require(restored.length == 8 && applied.length == 8 && restored[0].equals(stage.name())
				&& restored[1].equals("APPLICATION_ATTRIBUTED") && restored[2].equals("0")
				&& (joint ? Integer.parseInt(restored[3]) >= AcademyInitialCurriculum072.PARITY_FIXTURES
					: restored[3].equals(restored[4])), "every application phase independently reproduced");
			applied[2] = "0";
			require(Arrays.equals(applied, restored), "replay preserves native evidence identities and counts");
			final var proof = proofs.get(restored[7]);
			require(proof != null, "application phase references retained evidence");
			try (var in = reader(proof))
			{
				final var f = in.readLine().split("\t", -1);
				require(f.length == 6 && f[0].equals(schema) && f[2].equals(stage.name()) && f[4].equals(prior)
					&& f[5].equals("ATTRIBUTION_ONLY") && (exact || joint ? f[3].equals(threshold) : kernels.containsKey(f[3])),
					"chain of application witnesses");
				final String scope = joint ? AcademyInitialCurriculumFit072.applicationScope(plan, info[3], info[4], stage, f[3], prior)
					: PhantomCombatScenarioGenerator.digest(String.join("\n", APPLICATION, plan, info[3], info[4], stage.name(), f[3], prior));
				require(f[1].equals(scope) && proof.getFileName().toString().equals(scope + ".proof.tsv"), "exact application scope");
				long count = 0;
				for (String line; (line = in.readLine()) != null; count++)
				{
					final var scene = line.split("\t", -1);
					require(scene.length == (joint ? 6 : 5) && scene[0].matches("[a-f0-9]{64}") && scene[2].matches("[a-f0-9]{64}")
						&& scene[3].equals("MEASURED") && scene[4].equals("STOCK_INVOCATION_WITNESSED") && witnessed.add(scene[0]),
						"separate independently attributed native witness per phase");
				}
				require(count == Long.parseLong(restored[3]), "complete native witness receipts");
			}
			prior = restored[7];
			expected += Long.parseLong(restored[6]);
		}
		require(expected > 0 && replay.get(5).equals("admittedDisplacedOrders\t" + expected + "\tCONDITIONAL_STOCK_MODEL_ONLY")
			&& replay.get(6).equals("displacedStage\tdriver\tfixture\tseed" + (joint ? "\tunit" : "")) && replay.size() - 7 == expected,
			"one displacement row for each admitted native substitution");
		for (int i = 7; i < replay.size(); i++)
		{
			require(nativeReport.get(i).equals(replay.get(i)), "replay preserves each displaced physical order");
			final var f = replay.get(i).split("\t", -1);
			final String unit = joint && f.length == 5 ? f[4] : info[4];
			require(f.length == (joint ? 5 : 4) && families.containsKey(unit) && !witnessed.contains(f[2])
				&& bindings.putIfAbsent(new Key(f[0], f[1], f[2], f[3]), unit) == null,
				"unique displaced physical order");
		}
		return families.keySet();
	}

	private static Map<String, Path> proofIndex(Path directory) throws IOException
	{
		final var proofs = new HashMap<String, Path>();
		try (var files = Files.newDirectoryStream(AcademyCampaign.plain(directory), "*.proof.tsv"))
		{
			for (Path candidate : files)
			{
				final var proof = AcademyCampaign.plain(candidate);
				require(Files.isRegularFile(proof, NOFOLLOW_LINKS) && Files.size(proof) <= MAX_BRIDGE, "bounded application proof");
				require(proofs.putIfAbsent(digest(proof), proof) == null, "unique application proof");
			}
		}
		return proofs;
	}

	private static Workload writeOrders(Path input, Path remaining, Path retired, Map<Key, String> bindings, Programs programs,
		Set<String> inheritedExact, Set<String> issuedFixtures) throws IOException
	{
		long original = 0, displaced = 0, issuedRetained = 0, qualifiedConditionDisplacements = 0;
		final var matched = new HashSet<Key>();
		try (var in = reader(input); var out = writer(remaining); var omitted = writer(retired))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "same initial order format");
			out.write(AcademyInitialCurriculum072.ORDERS);
			out.newLine();
			row(omitted, "stage", "driver", "fixture", "seed", "qualifiedStockUnit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "sealed native agenda row");
				original += Integer.parseInt(f[6]);
				final var key = new Key(f[0], f[2], f[3], f[5]);
				final var unit = bindings.get(key);
				final String program = programs.byDriver().get(f[2]);
				final boolean freshPrimitive = !issuedFixtures.contains(f[3]) && f[1].equals("PRIMITIVE") && f[4].equals("0") && f[6].equals("1");
				final boolean replaceComposition = program != null && freshPrimitive && Arrays.stream(f[8].split(",")).allMatch(programs.replacedUnits()::contains);
				final boolean replaceQualifiedCondition = unit == null && freshPrimitive && inheritedExact.contains(f[8]);
				if (unit == null && !replaceComposition && !replaceQualifiedCondition)
				{
					out.write(line);
					out.newLine();
					continue;
				}
				if (unit != null)
				{
					require(!replaceComposition && f[1].equals("PRIMITIVE") && f[4].equals("0") && f[6].equals("1")
						&& f[8].equals(unit) && matched.add(key), "only a dedicated primitive may be discharged by its stock family");
					if (issuedFixtures.contains(f[3]))
					{
						out.write(line);
						out.newLine();
						issuedRetained++;
						continue;
					}
				}
				if (replaceQualifiedCondition) { qualifiedConditionDisplacements++; }
				row(omitted, key.stage(), key.driver(), key.fixture(), key.seed(), replaceQualifiedCondition ? f[8] : unit == null ? program : unit);
				displaced++;
			}
		}
		require(matched.size() == bindings.size(), "every proven substitution resolves to the original physical agenda");
		return new Workload(original, displaced, issuedRetained, qualifiedConditionDisplacements);
	}

	private AcademyInitialNativeReduction072() { }
}
