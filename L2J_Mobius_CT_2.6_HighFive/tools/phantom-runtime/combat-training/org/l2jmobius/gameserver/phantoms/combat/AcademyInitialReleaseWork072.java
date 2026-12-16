package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Reprice one replayed successor without reissuing frozen family experiments or projecting old closures forward. */
final class AcademyInitialReleaseWork072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_SUCCESSOR_WORK/1";

	static void project(String[] args) throws Exception
	{
		require(args.length == 15 && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& args[11].matches("[a-z][a-z0-9-]{0,39}"),
			"--project-successor <owner> <worker> <preview owner> <successor SHA> <initial> <SHA> <cost> <SHA> <agenda> <SHA> <output> <wave> <frontier> <passives>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path projection = AcademyCampaign.plain(AcademyFactorizedPlan.ownedRun(Path.of(args[3])).resolve("release-partial/projection"));
		final Path plan = AcademyCampaign.plain(Path.of(args[5]));
		final Path cost = AcademyCampaign.plain(Path.of(args[7]));
		final Path reduced = AcademyCampaign.plain(Path.of(args[9]));
		require(plan.startsWith(root) && cost.startsWith(root) && reduced.startsWith(root), "owned frozen curriculum");
		final var initial = manifest(plan, args[6], AcademyInitialCurriculum072.SCHEMA);
		final var prior = manifest(cost, args[8], AcademyInitialContinuations072.VERSION);
		final var reduction = manifest(reduced, args[10], AcademyInitialNativeReduction072.SCHEMA);
		final String source = field(initial, "index");
		final String index = args[4];
		final String environment = field(initial, "environment");
		require(field(reduction, "base").equals(String.join("\t", args[6], args[8], source, environment))
			&& field(prior, "index").equals(source) && field(prior, "nativePlan").equals(String.join("\t", args[6],
				field(initial, "compiler"), AcademyInitialEvidence072.fitScope(initial, args[6])))
			&& field(reduction, "independentOriginalBlind").equals("26\t" + digest(table(plan, initial, "original-blind.tsv")))
			&& field(prior, "verifiedRows").equals("0") && field(reduction, "newCourseReceipts").equals("0"),
			"same exact model, holdouts, price and reduced physical schedule");
		AcademyProgram070.requireCurriculumSuccessor(Path.of(args[2]), projection, source, index);
		final var lane = AcademyInitialNativeLane072.read(plan, args[6], source);
		final var observed = AcademyProgram070.observedDriversAt(projection, index);
		final var actual = AcademyProgram070.acceptedDriversAt(projection, index);
		final Path orders = table(reduced, reduction, "initial-orders.tsv");
		final var agenda = AcademyInitialFamilyAgenda072.read(table(plan, initial, "initial-units.tsv"),
			orders, table(plan, initial, "initial-strata.tsv"), AcademyInitialObservedLaw072.readDomains(
				table(plan, initial, AcademyInitialObservedLaw072.DOMAINS)));
		final var drivers = AcademyInitialContinuations072.historyDrivers(table(plan, initial, "initial-members.tsv.gz"), agenda.pairedPolicyUnits());
		require(drivers.size() == value(initial, "historicalDriverStatesRetained", 0) && observed.containsAll(drivers.keySet()),
			"all historical drivers preserved");
		final var extra = new TreeSet<>(observed);
		extra.removeAll(drivers.keySet());
		final var recipes = AcademyInitialCurriculumFit072.readRecipeBook(table(plan, initial, "initial-recipes.tsv.gz"));
		final var reserved = new TreeSet<String>();
		for (String id : recipes.keySet()) { reserved.add(AcademyObjectivePlan.decode(id).fixturePin()); }
		for (String id : extra)
		{
			final var objective = AcademyObjectivePlan.decode(id);
			require(objective.blindFixturePin().isEmpty() && !reserved.contains(objective.fixturePin()) && !recipes.containsKey(id),
				"newly observed fixture intersects frozen family work or independent holdout, recompile required: " + id);
			drivers.put(id, List.of());
		}
		final Path out = Files.createDirectory(root.resolve(args[11]));
		final Path work = Files.createDirectory(out.resolve("initial-work"));
		final Path coverage = work.resolve("family-agenda.tsv");
		agenda.write(coverage, args[6], source, digest(orders));
		final var panels = Files.readAllLines(coverage);
		require(value(panels, "stockApplicationArms", 2) == 0 && value(panels, "physicalMainArms", 0)
			== value(reduction, "wholeNativeJobsBeforeDisplacedAfter", 2), "every physical order has a route");
		try (var report = writer(work.resolve("additional-history.tsv")))
		{
			row(report, "driver", "fixture", "inFrozenRecipes", "courseCredit");
			for (String id : extra) { row(report, id, AcademyObjectivePlan.decode(id).fixturePin(), false, "NONE"); }
		}
		final var history = AcademyInitialContinuations072.successor(projection, index, drivers, work);
		require(history.openWithoutState() == 0, "unpriced historical heads without checkpoint");
		final long previousLow = value(reduction, "conditionalRemainingIncludingRetainedHistory", 0);
		final long previousHigh = value(reduction, "conditionalRemainingIncludingRetainedHistory", 1);
		final long low = previousLow - value(prior, "historyContinuationJobs", 0) + history.successfulJobs();
		final long high = previousHigh - value(prior, "historyContinuationJobs", 1)
			+ value(prior, "historyCurrentPhaseAttemptCapReduction", 0) + history.cappedJobsToTerminal();
		final long independent = value(panels, "additionalBasicDistributionArmsForSeparateScopes", 0)
			+ value(panels, "additionalNumericPanelArmsForSeparateScopes", 0);
		final long phase = independent + value(panels, "additionalPostFitArmsWithPrimitivePhaseSweeps", 0);
		final long separate = independent + value(panels, "additionalPostFitArmsForSeparateObservedLawScopes", 0);
		final long sharedHigh = high - history.sharedAttemptCapReduction();
		require(low > 0 && sharedHigh >= low && high >= sharedHigh && separate >= phase, "consistent successor attempt budgets");
		final Path summary = work.resolve("summary.tsv");
		try (var report = writer(summary))
		{
			row(report, SCHEMA);
			row(report, "inputs", args[6], args[8], args[10], digest(orders));
			row(report, "recipeIndex", source);
			row(report, "projectedIndex", index);
			row(report, "scope", field(initial, "scope"));
			row(report, "projectedActualClosures", actual.closed().size());
			row(report, "modelInputsToEvaluate", field(initial, "modelInputsToEvaluate"));
			row(report, "independentOriginalBlind", field(reduction, "independentOriginalBlind"));
			row(report, "originalHoldoutOrdinaryStages", field(prior, "originalHoldoutOrdinaryStages"));
			row(report, "originalHoldoutPreviousComparison", field(prior, "originalHoldoutPreviousComparison"));
			row(report, "historicalDrivers", observed.size(), extra.size(), "NO_REUSE_OF_SUPERSEDED_FIRST_ORDERS");
			row(report, "physicalPrimaryArms", value(panels, "physicalMainArms", 0) + value(prior, "stockRoleAdditionalFitArms", 0));
			history.summarize(report);
			row(report, "predecessorPhaseScenario", previousLow + phase, previousHigh + phase);
			row(report, "successorPhaseScenario", low + phase, sharedHigh + phase);
			row(report, "successorSeparateScenario", low + separate, high + separate, "NO_HISTORY_SHARING");
			row(report, "rateAssumption", field(reduction, "rateAssumption"));
			row(report, "conditions", field(prior, "phaseAwareTerms"));
			row(report, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(report, "newCourseReceipts", 0);
			row(report, "newVerifiedRows", 0);
			for (String file : List.of("additional-history.tsv", "family-agenda.tsv", AcademyInitialContinuations072.FILE,
				AcademyInitialContinuations072.ROUTING, AcademyInitialContinuations072.SCENES))
			{ row(report, "fileSha256", file, digest(work.resolve(file))); }
		}
		final Path nativeLane = out.resolve("initial-native-lane");
		lane.exportSuccessor(root, projection, index, nativeLane, digest(summary), initial, Arrays.copyOfRange(args, 12, 15));
		StockCombatTrainingCapture.requireDatabaseFree();
		require(index.equals(digest(projection.resolve("index.tsv"))) && digest(orders).equals(digest(table(reduced, reduction, "initial-orders.tsv"))),
			"successor and family orders unchanged");
		final String schedule = String.join("\t", "ACADEMY_RELEASE_FAMILY_EXECUTION/2", index, args[6], args[10], digest(orders),
			environment.split("\t")[0], field(initial, "compiler"), root.getFileName().toString(), plan.getFileName().toString(),
			reduced.getFileName().toString(), "16", "256", source) + "\n";
		AcademyCourseStorage.seal(out.resolve("initial-family-schedule.tsv"), schedule, 1024);
		Files.copy(nativeLane.resolve(AcademyInitialNativeLane072.ATTACHMENT), out.resolve(AcademyInitialNativeLane072.ATTACHMENT));
		System.out.printf("ACADEMY_SUCCESSOR_WORK history=%d active=%d phase=%d..%d separate=%d..%d projectedOnly=true%n",
			observed.size(), history.active(), low + phase, sharedHigh + phase, low + separate, high + separate);
	}

	static final String PLAN = "ACADEMY_FACTORIZED_PLAN/26";

	/** Package a cold, finite FIT batch as a cost observation only. Never issue or promote observations here. */
	static void price(String[] args) throws Exception
	{
		require(args.length == 7 && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& args[2].matches("[a-f0-9]{64}") && args[6].matches("[a-z][a-z0-9-]{0,39}"),
			"--price-successor <stage> <plan SHA> <stock SHA> <index SHA> <family owner> <native batch>");
		final Path stage = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path bank = AcademyCampaign.plain(stage.resolve("admissions"));
		final Path directory = AcademyCampaign.plain(bank.resolve(args[2]));
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[5]));
		final Path batch = AcademyCampaign.plain(owner.resolve(args[6]));
		final String summary = Files.readString(AcademyCampaign.plain(bank.resolve(args[2] + ".plan.tsv")));
		final var model = AcademyReleaseModelPlan.inspect(directory, summary, args[2], args[3], args[4]);
		final var lane = AcademyInitialNativeLane072.approved(stage, model.plan(), model.index());
		final String family = AcademyReleaseAdmission.family(directory, summary, lane, stage.resolve("versions"));
		require(owner.getParent().equals(stage.getParent()) && family.split("\t")[7].equals(owner.getFileName().toString()),
			"the measured batch belongs to the scheduled worker");
		final String raw = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(batch.resolve("summary.tsv")), 65536);
		final String priced = priceBatch(directory, model, family, raw, batch);
		final String artifact = priced + raw;
		verifyPrice(directory, model, family, artifact);
		final String pin = PhantomCombatScenarioGenerator.digest(artifact);
		AcademyCourseStorage.seal(bank.resolve(pin + ".benchmark.tsv"), artifact, 131072);
		System.out.print(priced);
		System.out.println(new AcademyReleaseAdmission.Admitted(model, family, priced.strip()).display());
		System.out.println("ACADEMY_SUCCESSOR_BENCHMARK sha=" + pin + " approval=NONE");
	}

	static void verifyPrice(Path directory, AcademyReleaseModelPlan model, String family, String artifact) throws IOException
	{
		final int offset = artifact.indexOf("\nACADEMY_INITIAL_BATCH/2\t");
		require(offset > 0, "the measured initial batch is missing");
		final String raw = artifact.substring(offset + 1);
		require(artifact.equals(priceBatch(directory, model, family, raw, null) + raw), "initial benchmark boundary changed");
	}

	private static String priceBatch(Path directory, AcademyReleaseModelPlan model, String family, String raw, Path batch) throws IOException
	{
		require(family != null && model.reservations() != null && model.bounds() == null, "initial schedule and cost only");
		final var schedule = family.split("\t", -1);
		final var lines = raw.lines().toList();
		require(schedule.length == 13 && schedule[1].equals(model.index()) && lines.size() >= 8 && lines.size() <= 19
			&& lines.getFirst().equals(String.join("\t", "ACADEMY_INITIAL_BATCH/2", schedule[2], schedule[12], schedule[6], "NO_COURSE_CREDIT"))
			&& lines.get(1).equals("unit\twork\tfreshNativeWork\tresult\tresultSha256"), "mixed FIT batch on frozen orders");
		final var counts = new HashMap<String, Integer>();
		for (String row : lines.subList(2, lines.size() - 1))
		{
			final var f = row.split("\t", -1);
			require(f.length == 5 && f[0].matches("[a-f0-9]{64}") && f[2].matches("[0-9]{1,2}")
				&& f[3].equals(f[0] + ".tsv") && f[4].matches("[a-f0-9]{64}") && counts.put(f[0], Integer.valueOf(f[2])) == null,
				"unique measured family");
			if (batch != null)
			{
				final Path result = AcademyCampaign.plain(batch.resolve(f[3]));
				require(digest(result).equals(f[4]) && Files.readAllLines(result).getLast().startsWith("FIT\t"), "unchanged FIT evidence");
			}
		}
		final var routes = new HashSet<String>();
		final var orders = AcademyCampaign.plain(directory.resolve("reduction/initial-orders.tsv"));
		require(digest(orders).equals(schedule[4]), "approved benchmark order book");
		try (var in = Files.newBufferedReader(orders))
		{
			for (String line; (line = in.readLine()) != null;)
			{
				if (!line.startsWith("FIT\t")) { continue; }
				final var f = line.split("\t", -1);
				for (String unit : f[8].split(",")) { if (counts.getOrDefault(unit, 0) > 0) { routes.add(f[1]); } }
			}
		}
		require(routes.equals(Set.of("PRIMITIVE", "EFFECT_OBSERVATION", "COMPARISON", "PVP_COMPARISON", "POLICY_EPISODE")),
			"the cold batch needs fresh work on all five routes");
		final String[] totals = lines.getLast().split("\t", -1);
		final long attempts = counts.values().stream().mapToLong(Integer::longValue).sum();
		require(totals.length == 6 && totals[0].equals("totals") && totals[1].equals(Long.toString(attempts))
			&& totals[2].matches("[1-9][0-9]?") && attempts <= Integer.parseInt(totals[2]) && Integer.parseInt(totals[2]) <= 24
			&& totals[3].equals(Integer.toString(counts.size())) && totals[4].matches("[1-9][0-9]{0,8}") && totals[5].matches("[1-9][0-9]{0,8}"),
			"observed attempts, cold wall and CPU");
		final long wall = Long.parseLong(totals[4]);
		final long capacity = Math.min(model.jobsPerHour(), attempts * 3600000L / wall);
		require(capacity > 0, "nonzero measured budget");
		final long hours = Math.ceilDiv(model.reservations().separateAttempts() * 100, capacity * model.utilizationPercent());
		return String.join("\t", "ACADEMY_INITIAL_BENCHMARK/1", model.plan(), model.index(), schedule[4], schedule[6],
			Long.toString(attempts), totals[4], totals[5], Long.toString(capacity), Long.toString(hours),
			"COLD_FIT_SENSITIVITY_ONLY", "NO_COURSE_CREDIT", "QUALIFIED_ETA_UNAVAILABLE") + "\n";
	}

	/** Stage a read-only plan. No authority, release decision or executor pointer is created here. */
	static void stage(String[] args) throws IOException
	{
		require(args.length == 11 && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"--stage-successor <family owner> <stage owner> <successor> <work SHA> <initial> <catalogue> <stock SHA> <index SHA> <cost> <agenda>");
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path stage = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
		final Path source = AcademyCampaign.plain(Path.of(args[3]));
		final Path plan = AcademyCampaign.plain(Path.of(args[5]));
		final Path catalogue = AcademyCampaign.plain(Path.of(args[6]));
		final Path cost = AcademyCampaign.plain(Path.of(args[9]));
		final Path agenda = AcademyCampaign.plain(Path.of(args[10]));
		require(!stage.equals(owner) && AcademyFactorizedPlan.ownedRun(catalogue.getParent()).getParent().equals(owner.getParent())
			&& source.startsWith(owner) && plan.startsWith(owner) && cost.startsWith(owner) && agenda.startsWith(owner),
			"independent staging and owned inputs");
		final Path work = source.resolve("initial-work");
		final var report = manifest(work, args[4], SCHEMA);
		final String[] inputs = field(report, "inputs").split("\t", -1);
		final var initial = manifest(plan, inputs[0], AcademyInitialCurriculum072.SCHEMA);
		final String cataloguePin = field(initial, "catalogue");
		final var original = manifest(catalogue, cataloguePin, "ACADEMY_FACTORIZED_PLAN/25");
		final var schedule = Files.readString(AcademyCampaign.plain(source.resolve("initial-family-schedule.tsv"))).strip().split("\t", -1);
		require(schedule.length == 13 && schedule[7].equals(owner.getFileName().toString()) && schedule[8].equals(plan.getFileName().toString())
			&& schedule[9].equals(agenda.getFileName().toString()), "same runtime locations for frozen inputs");
		final String summary = String.join("\n", PLAN, "sourceCatalogue\t" + cataloguePin, "successorWork\t" + args[4],
			"initialCurriculum\t" + inputs[0], "index\t" + args[8], "recipeIndex\t" + field(report, "recipeIndex"),
			"fileSha256\tinitial-family-schedule.tsv\t" + digest(source.resolve("initial-family-schedule.tsv")),
			"fileSha256\tinitial-native-lane.tsv\t" + digest(source.resolve("initial-native-lane.tsv"))) + "\n";
		final String pin = PhantomCombatScenarioGenerator.digest(summary);
		final Path bank = Files.createDirectory(stage.resolve("admissions"));
		final Path out = Files.createDirectory(bank.resolve(pin));
		copyTables(catalogue, out.resolve("origin"), original);
		copyTables(work, out.resolve("initial-work"), report);
		copyTables(plan, out.resolve("initial-curriculum"), initial);
		copyTables(agenda, out.resolve("reduction"), manifest(agenda, inputs[2], AcademyInitialNativeReduction072.SCHEMA));
		copyTables(cost, out.resolve("cost"), manifest(cost, inputs[1], AcademyInitialContinuations072.VERSION));
		final Path nativeSource = AcademyCampaign.plain(source.resolve("initial-native-lane"));
		final Path lane = out.resolve("initial-native-lane");
		final var metadata = Files.readAllLines(AcademyCampaign.plain(nativeSource.resolve("summary.tsv")));
		copyTables(nativeSource, lane, metadata);
		Files.copy(AcademyCampaign.plain(nativeSource.resolve("family-origin/index.tsv")),
			Files.createDirectory(lane.resolve("family-origin")).resolve("index.tsv"));
		for (String line : Files.readAllLines(lane.resolve("shards.tsv")).subList(1, 1 + Math.toIntExact(value(metadata, "nativeShards", 0))))
		{
			final String file = line.split("\t", -1)[2];
			require(file.matches("shard-[0-9]{1,4}\\.tsv\\.gz"), "sealed shard filename");
			Files.copy(AcademyCampaign.plain(nativeSource.resolve(file)), lane.resolve(file));
		}
		for (String file : List.of("initial-family-schedule.tsv", "initial-native-lane.tsv"))
		{ Files.copy(AcademyCampaign.plain(source.resolve(file)), out.resolve(file)); }
		final var model = AcademyReleaseModelPlan.inspect(out, summary, pin, args[7], args[8]);
		final Path versions = stage.resolve("versions");
		model.verifyBinaries(versions.resolve(model.engine()).resolve("GameServer.jar"), AcademyProgram070.pinnedTrainer(versions, model.trainer()));
		AcademyCourseStorage.seal(bank.resolve(pin + ".plan.tsv"), summary, 4096);
		final var prepared = AcademyInitialNativeLane072.approved(stage, pin, args[8]);
		final String family = AcademyReleaseAdmission.family(out, summary, prepared, versions);
		require(family != null && prepared != null && prepared.shards().equals(AcademyInitialNativeLane072.historical(stage, prepared.segment()).shards()),
			"one exact native and family release, historical lane reopens");
		System.out.println(model.record());
		System.out.println(family);
		System.out.println("ACADEMY_SUCCESSOR_PLAN_STAGED pin=" + pin + " decision=NONE liveWrites=0");
	}

	private static void copyTables(Path source, Path out, List<String> metadata) throws IOException
	{
		Files.createDirectory(out);
		Files.copy(AcademyCampaign.plain(source.resolve("summary.tsv")), out.resolve("summary.tsv"));
		for (String line : metadata)
		{
			if (!line.startsWith("fileSha256\t")) { continue; }
			final String[] f = line.split("\t", -1);
			require(f.length == 3 && f[1].matches("[a-z][a-z0-9-]{0,63}\\.tsv(?:\\.gz)?"), "immutable table path");
			Files.copy(table(source, metadata, f[1]), out.resolve(f[1]));
		}
	}

	static AcademyReleaseModelPlan inspect(Path directory, List<String> lines, String pin, String stock, String index) throws IOException
	{
		require(lines.size() == 8 && field(lines, "index").equals(index), "one exact projected index");
		final String recipeIndex = field(lines, "recipeIndex");
		final String original = field(lines, "sourceCatalogue");
		final Path origin = AcademyCampaign.plain(directory.resolve("origin"));
		final String source = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(origin.resolve("summary.tsv")), 64 * 1024);
		require(source.startsWith("ACADEMY_FACTORIZED_PLAN/25\n"), "frozen complete model export before the native continuation");
		final var base = AcademyReleaseModelPlan.inspect(origin, source, original, stock, recipeIndex);
		final var work = manifest(directory.resolve("initial-work"), field(lines, "successorWork"), SCHEMA);
		final var inputs = field(work, "inputs").split("\t", -1);
		final Path plan = directory.resolve("initial-curriculum");
		final var initial = manifest(plan, field(lines, "initialCurriculum"), AcademyInitialCurriculum072.SCHEMA);
		final var schedule = Files.readString(table(directory, lines, "initial-family-schedule.tsv")).strip().split("\t", -1);
		require(inputs.length == 4 && inputs[0].equals(field(lines, "initialCurriculum")) && schedule.length == 13
			&& schedule[0].equals("ACADEMY_RELEASE_FAMILY_EXECUTION/2") && index.equals(schedule[1]) && recipeIndex.equals(schedule[12])
			&& schedule[2].equals(inputs[0]) && schedule[3].equals(inputs[2]) && schedule[4].equals(inputs[3])
			&& schedule[6].equals(field(initial, "compiler")) && initial.contains("index\t" + recipeIndex)
			&& field(initial, "catalogue").equals(original) && field(work, "recipeIndex").equals(recipeIndex)
			&& field(work, "projectedIndex").equals(index) && !index.equals(recipeIndex) && field(work, "scope").equals("319108\t310397\t8711")
			&& field(work, "independentOriginalBlind").equals("26\t" + digest(table(plan, initial, "original-blind.tsv")))
			&& field(work, "qualifiedFullCourseEta").equals("UNAVAILABLE") && value(work, "newVerifiedRows", 0) == 0
			&& value(work, "newCourseReceipts", 0) == 0, "initial estimate has no authority to promote family observations");
		final Path reduction = directory.resolve("reduction");
		final var reduced = manifest(reduction, inputs[2], AcademyInitialNativeReduction072.SCHEMA);
		final var cost = manifest(directory.resolve("cost"), inputs[1], AcademyInitialContinuations072.VERSION);
		require(field(reduced, "base").equals(String.join("\t", inputs[0], inputs[1], recipeIndex, field(initial, "environment")))
			&& digest(table(reduction, reduced, "initial-orders.tsv")).equals(inputs[3])
			&& field(cost, "index").equals(recipeIndex) && field(work, "rateAssumption").equals(field(reduced, "rateAssumption"))
			&& value(work, "rateAssumption", 0) == base.jobsPerHour() && value(work, "rateAssumption", 1) == base.utilizationPercent(),
			"unchanged reduced orders, preparation and historical rate");
		final Path inventory = directory.resolve("initial-work");
		for (String name : List.of("additional-history.tsv", AcademyInitialContinuations072.FILE,
			AcademyInitialContinuations072.ROUTING, AcademyInitialContinuations072.SCENES)) { table(inventory, work, name); }
		final var panels = Files.readAllLines(table(inventory, work, "family-agenda.tsv"));
		final long primary = value(work, "physicalPrimaryArms", 0);
		final long closures = value(work, "projectedActualClosures", 0);
		final long expected = value(panels, "physicalMainArms", 0) + value(cost, "stockRoleAdditionalFitArms", 0);
		final long overhead = value(panels, "additionalPostFitArmsForSeparateObservedLawScopes", 0)
			+ value(panels, "additionalBasicDistributionArmsForSeparateScopes", 0) + value(panels, "additionalNumericPanelArmsForSeparateScopes", 0);
		final long separate = primary + overhead + value(work, "historyContinuationJobs", 1) + value(cost, "pvpFitPreparations", 1)
			+ value(cost, "policyRecoveryArmsAndSceneSeconds", 0) + value(cost, "stockRoleAdditionalFitArms", 1)
			+ value(cost, "originalHoldoutOrdinaryStages", 1) + value(cost, "originalHoldoutPreviousComparison", 1);
		final long low = value(work, "successorPhaseScenario", 0);
		final long phased = value(work, "successorPhaseScenario", 1);
		final long modelInputs = value(work, "modelInputsToEvaluate", 0);
		require(value(panels, "stockApplicationArms", 2) == 0 && primary == expected && primary > 0
			&& value(work, "historicalTrialHeads", 2) == 0 && value(work, "successorSeparateScenario", 1) == separate
			&& primary <= low && low <= phased && phased <= separate && separate < AcademyProgram070.DRIVER_COUNT - closures
			&& closures >= base.acceptedDrivers() && modelInputs == 310397, "all scheduled reservations and conservative separate cost");
		final var estimate = new AcademyReleaseModelPlan.Reservations(low, phased, separate, modelInputs);
		return new AcademyReleaseModelPlan(pin, base.engine(), base.trainer(), stock, index, base.model(), base.diagnosticCandidates(),
			closures, base.modelDrivers(), base.jobsPerHour(), base.utilizationPercent(), null, estimate);
	}

	private static long value(List<String> source, String key, int position) throws IOException
	{
		final String[] fields = field(source, key).split("\t", -1);
		require(fields.length > position && fields[position].matches("0|[1-9][0-9]{0,8}"), "workload value " + key);
		return Long.parseLong(fields[position]);
	}

	private AcademyInitialReleaseWork072() { }
}
