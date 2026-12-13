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
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Schedule combat from a sealed reachable rank, retaining acquisition as a separate stock-law dependency. */
public final class AcademyConditionedDiscovery072
{
	private static final String SCHEMA = "ACADEMY_CONDITIONED_DISCOVERY/1";
	private static final String QUALIFIED = "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1";
	private static final String ORDERS = "conditioned-discovery.tsv.gz";
	private static final String DISCOVERY = "NATIVE_DISCOVER_AND_QUALIFY";
	private static final String EXACT = "EXACT_NATIVE_DISCOVERY";
	private static final int MAX_PROBES = 4;
	private static final String[] COLUMNS = { "driver", "fixture", "priorOpeningWork", "acquisitionInputs", "orderedLaws",
		"leastRankSuccessPerOriginalStart", "probeSeed", "courseCredit" };

	private record Original(String fixture, String obligation, boolean independentBlind, String work) { }
	private record InputLaw(String pin, double success) { }
	private record Probe(String fixture, String inputs, List<String> laws, long seed) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			require(args.length > 0 && Boolean.getBoolean("phantom.academy.standalone"), "standalone conditioned discovery");
			switch (args[0])
			{
				case "--plan" -> plan(args);
				case "--bind" -> bind(args);
				case "--probe" -> probe(args, false, false);
				case "--dispatch", "--dispatch-wave" -> probe(args, true, false);
				case "--compare" -> probe(args, true, true);
				default -> throw new IOException("Expected --plan, --bind, --probe, --dispatch, --dispatch-wave or --compare");
			}
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			if (args.length > 0 && Set.of("--probe", "--dispatch", "--dispatch-wave", "--compare").contains(args[0])) { ThreadPool.shutdown(); }
			System.exit(exit);
		}
	}

	private static void plan(String[] args) throws IOException
	{
		require(args.length == 7, "--plan <owned run> <output name> <queue> <queue SHA> <enchant work> <enchant SHA>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1])), out = named(root, args[2]);
		final Path queue = AcademyCampaign.plain(Path.of(args[3])), enchant = AcademyCampaign.plain(Path.of(args[5]));
		final var current = manifest(queue, args[4], "ACADEMY_FACTORIZED_QUEUE/1");
		final var ranks = manifest(enchant, args[6], AcademyEnchantWork072.SCHEMA);
		final String index = field(current, "index"), environment = field(current, "environment");
		require(field(ranks, "index").equals(index) && environment.startsWith(field(ranks, "engine") + "\t" + field(ranks, "stock") + "\t"),
			"same accepted index and native stock for rank and combat work");
		final var original = originals(table(queue, current, "driver-agenda.tsv.gz"));
		final var inputs = inputLaws(enchant, ranks);
		final var work = new TreeMap<String, Integer>();
		final var usedLaws = new HashSet<String>();
		int conditioned = 0, refused = 0, tooRare = 0, exactRare = 0;
		Files.createDirectory(out);
		try (var in = reader(table(enchant, ranks, AcademyEnchantWork072.FRONTIER));
			var orders = compressed(out.resolve(ORDERS)))
		{
			require(in.readLine().endsWith("\tacquisitionInputs\tacquisitionWork\tcombatAfterRank"), "original frontier columns");
			row(orders, (Object[]) COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				final var before = original.remove(f[0]);
				require(f.length == 15 && before != null && before.fixture().equals(f[1]) && before.obligation().equals(f[2])
					&& f[3].equals(Boolean.toString(before.independentBlind())), "exact original scope for rank work");
				if (f[12].equals("-")) { continue; }
				require(!before.independentBlind() && before.obligation().equals(DISCOVERY), "rank work on original discovery only");
				if (!f[14].equals(AcademyEnchantWork072.CONDITIONED)) { refused++; continue; }
				require(f[13].equals("STOCK_DISTRIBUTION"), "condition with reachable stock acquisition");
				final var pins = new ArrayList<String>();
				double least = 1;
				for (String seat : f[12].split(","))
				{
					require(seat.matches("[0-9]+(?::[0-9]+){4}"), "exact seat, class, level, skill and rank");
					final var law = inputs.get(seat.substring(seat.indexOf(':') + 1));
					require(law != null && law.success() > 0, "reachable acquisition input");
					pins.add(law.pin());
					usedLaws.add(law.pin());
					least = Math.min(least, law.success());
				}
				conditioned++;
				work.merge(before.work(), 1, Integer::sum);
				// The chance of having obtained all ranks is at most the least individual chance.
				if (least < 1d / AcademyEnchantWork072.NATIVE_BUDGET_14D)
				{
					tooRare++;
					if (before.work().equals(EXACT)) { exactRare++; }
				}
				row(orders, f[0], f[1], before.work(), f[12], String.join(",", pins), least, probeSeed(index, args[6], f[0]), "NONE");
			}
		}
		require(original.isEmpty(), "preserve every original driver and holdout");
		try (var report = writer(out.resolve("summary.tsv")))
		{
			row(report, SCHEMA);
			row(report, "sourceQueue", args[4]);
			row(report, "sourceEnchant", args[6]);
			row(report, "catalogue", field(current, "catalogue"));
			row(report, "index", index);
			row(report, "environment", environment);
			row(report, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(report, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(report, "acceptedDriverClosures", field(current, "acceptedDriverClosures"));
			row(report, "reachableConditionedWorkOrders", conditioned);
			row(report, "acquisitionWorkRetained", refused);
			row(report, "distinctStockLaws", usedLaws.size());
			row(report, "oneRankExceeds14DayExpectedOriginalStarts", tooRare);
			row(report, "exactDiscoveryStartsWithConditionedRoute", work.getOrDefault(EXACT, 0));
			row(report, "rareAmongExactDiscoveryStarts", exactRare);
			row(report, "originalExactStarts", field(current, "exactDiscoveryFirstNativeAttempts"));
			row(report, "scheduledRankAcquisitionReplaysPerConditionedProbe", 0);
			row(report, "qualifiedReplacementJobs", 0);
			row(report, "verifiedRows", 0);
			row(report, "qualifiedFullCourseEta", "UNAVAILABLE");
			for (var entry : work.entrySet()) { row(report, "candidateByOriginalOpeningWork", entry.getKey(), entry.getValue()); }
			row(report, "fileSha256", ORDERS, digest(out.resolve(ORDERS)));
		}
		System.out.printf("ACADEMY_CONDITIONED_DISCOVERY orders=%d laws=%d rare=%d freshExact=%d%n",
			conditioned, usedLaws.size(), tooRare, work.getOrDefault(EXACT, 0));
	}

	private static void bind(String[] args) throws IOException
	{
		final boolean withSubclass = args.length == 16;
		require(args.length == 12 || withSubclass,
			"--bind <owned run> <output> <native frontier> <SHA> <conditioned plan> <SHA> <kernel> <SHA> <kernel receipt> <SHA> <programme>"
				+ " [<subclass kernel> <SHA> <subclass receipt> <SHA>]");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1])), out = named(root, args[2]);
		final Path frontier = AcademyCampaign.plain(Path.of(args[3])), source = AcademyCampaign.plain(Path.of(args[5]));
		final Path programme = AcademyCampaign.plain(Path.of(args[11]));
		final var nativePlan = manifest(frontier, args[4], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final var conditionedPlan = manifest(source, args[6], SCHEMA);
		final String index = field(nativePlan, "index"), environment = field(nativePlan, "environment");
		require(digest(programme.resolve("index.tsv")).equals(index) && field(conditionedPlan, "index").equals(index)
			&& field(conditionedPlan, "environment").equals(environment) && field(nativePlan, "acquisitionNativeProof").equals(args[10]),
			"same accepted index, acquisition evidence and native environment");
		final var kernel = AcademyEnchantKernel072.read(Path.of(args[7]), args[8], Path.of(args[9]), args[10], index, environment);
		final var subclass = withSubclass ? AcademyEnchantKernel072.read(Path.of(args[12]), args[13], Path.of(args[14]), args[15], index, environment)
			: AcademyEnchantKernel072.Qualified.NONE;
		final String stockPaths = field(conditionedPlan, "sourceEnchant");
		require(!kernel.subclass() && (withSubclass ? subclass.subclass() && subclass.enchant().equals(stockPaths) : kernel.enchant().equals(stockPaths)),
			"qualified stock definitions for each recipe's book");
		final var observed = AcademyProgram070.observedDriversAt(programme, index);
		final var orders = new HashMap<String, String[]>();
		try (var in = reader(table(source, conditionedPlan, ORDERS)))
		{
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == COLUMNS.length && f[7].equals("NONE") && orders.putIfAbsent(f[0], f) == null,
					"one source order per original driver without course credit");
			}
		}
		require(orders.size() == Integer.parseInt(field(conditionedPlan, "reachableConditionedWorkOrders")), "all prior conditioned candidates");
		int total = 0, pending = 0, blind = 0, dispatched = 0, exact = 0, rare = 0, retained = 0, subclassOrders = 0;
		double acquisitionStartsLower = 0;
		final var usedLaws = new HashSet<String>();
		final var domains = new TreeMap<Character, Integer>();
		Files.createDirectory(out);
		try (var in = reader(table(frontier, nativePlan, "native-work.tsv.gz")); var ordersOut = compressed(out.resolve(ORDERS)))
		{
			header(in, "shard", "objective", "phase", "openingWork");
			row(ordersOut, (Object[]) COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "physical candidate work row");
				total++;
				final boolean fresh = f[2].equals("NATIVE");
				if (!fresh) { pending++; }
				final var objective = AcademyObjectivePlan.decode(f[1]);
				final boolean holdout = !objective.blindFixturePin().isEmpty();
				if (holdout) { blind++; }
				final var order = orders.remove(f[1]);
				if (order == null) { continue; }
				require(!holdout && objective.fixturePin().equals(order[1]) && objective.component(), "same independent original discovery address");
				final var laws = List.of(order[4].split(",", -1));
				final String[] uses = order[3].split(",", -1);
				final double chance = Double.parseDouble(order[5]);
				require(laws.size() == uses.length && chance > 0 && chance <= 1, "positive reachable stock path");
				boolean covered = true, hasSubclass = false;
				for (int i = 0; i < uses.length; i++)
				{
					final boolean subBook = subclassProvider(uses[i]);
					covered &= (subBook ? subclass : kernel).laws().contains(laws.get(i));
					hasSubclass |= subBook;
				}
				if (!fresh || observed.contains(f[1]) || !covered) { retained++; continue; }
				final long seed = probeSeed(index, stockPaths, f[1]);
				require(Long.toString(seed).equals(order[6]), "original sealed work seed");
				if (hasSubclass) { subclassOrders++; }
				// Keep the already reserved diagnostic seed for ordinary inputs with the same canonical laws.
				else if (withSubclass) { order[6] = Long.toString(probeSeed(index, kernel.enchant(), f[1])); }
				row(ordersOut, (Object[]) order);
				dispatched++;
				if (f[3].equals(EXACT)) { exact++; }
				if (chance < 1d / AcademyEnchantWork072.NATIVE_BUDGET_14D) { rare++; }
				acquisitionStartsLower += 1d / chance;
				domains.merge(objective.domain(), 1, Integer::sum);
				usedLaws.addAll(laws);
			}
		}
		require(total == Integer.parseInt(field(nativePlan, "candidateEligibleNativeObjectives"))
			&& blind == AcademyProgram070.HOLDOUT_COUNT && pending == Integer.parseInt(field(nativePlan, "retainedPendingStates"))
			&& digest(programme.resolve("index.tsv")).equals(index), "same complete physical frontier and pending boundary");
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, QUALIFIED);
			row(summary, "index", index);
			row(summary, "environment", environment);
			row(summary, "sourceEnchant", stockPaths);
			row(summary, "sourceConditioned", args[6]);
			row(summary, "sourceNativeFrontier", args[4]);
			row(summary, "qualifiedAcquisitionPlan", args[8]);
			row(summary, "qualifiedAcquisitionReceipt", kernel.proof());
			if (withSubclass)
			{
				row(summary, "qualifiedSubclassPlan", args[13]);
				row(summary, "qualifiedSubclassReceipt", subclass.proof());
				row(summary, "ordinarySeedSource", kernel.enchant());
				row(summary, "sameCombatRowsWithPreparedSubclassRank", subclassOrders);
			}
			row(summary, "physicalFrontierRows", total);
			row(summary, "sameCombatRowsWithPreparedRank", dispatched);
			row(summary, "nativeRowsRetainingOriginalRoute", total - dispatched);
			row(summary, "nativeCombatJobsRemoved", 0);
			row(summary, "exactStartsWithPreparedRank", exact);
			row(summary, "rankExpectedStartsExceed14DayCapacity", rare);
			row(summary, "retainedCandidatesWithHistoryOrUnqualifiedLaw", retained);
			row(summary, "priorConditionedCasesOutsideNativeFrontier", orders.size());
			row(summary, "acceptedHistoryKept", pending);
			row(summary, "originalBlindKept", blind);
			row(summary, "distinctQualifiedStockLawsUsed", usedLaws.size());
			row(summary, "originalRankStartsExpectedLowerForOneSuccessPerDispatchedDriver", acquisitionStartsLower);
			row(summary, "rankAcquisitionStartsInPreparedCombatOrders", 0);
			row(summary, "costAssumption", "PER_FIXTURE_FRESH_BOOK_AND_STOP_AT_FIRST_FAILURE_FOR_RANK_ONLY_LOWER_BOUND");
			row(summary, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(summary, "verifiedRows", 0);
			for (var domain : domains.entrySet()) { row(summary, "conditionedDomain", domain.getKey(), domain.getValue()); }
			row(summary, "fileSha256", ORDERS, digest(out.resolve(ORDERS)));
		}
		System.out.printf("ACADEMY_QUALIFIED_CONDITIONED_FRONTIER native=%d prepared=%d exact=%d pending=%d blind=%d%n",
			total, dispatched, exact, pending, blind);
	}

	private static boolean subclassProvider(String use) throws IOException
	{
		final var columns = use.split(":", -1);
		require(columns.length == 5, "exact rank provider");
		return AcademyEnchantKernel072.subclassBook(Integer.parseInt(columns[1]));
	}

	private static String seedSource(List<String> manifest, String providers) throws IOException
	{
		final String current = field(manifest, "sourceEnchant");
		if (manifest.stream().noneMatch(line -> line.startsWith("ordinarySeedSource\t"))) { return current; }
		for (String use : providers.split(",", -1))
		{
			if (subclassProvider(use)) { return current; }
		}
		return field(manifest, "ordinarySeedSource");
	}

	private static BufferedWriter compressed(Path file) throws IOException
	{
		return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8));
	}

	private static void probe(String[] args, boolean qualified, boolean compare) throws Exception
	{
		final boolean wave = args[0].equals("--dispatch-wave");
		final boolean kernel = wave && args.length > 10 && args[10].equals("--first-roll-kernel");
		final boolean roll = kernel || wave && args.length > 10 && args[10].equals("--roll-proof");
		final int firstDriver = kernel ? 21 : roll ? 15 : wave ? 10 : 8;
		require(args.length > firstDriver && args.length < firstDriver + MAX_PROBES,
			"--probe|--dispatch|--dispatch-wave|--compare <owned run> <plan> <plan SHA> <programme> <owned geo> <trainer SHA> <output name>"
				+ " [<wave> <wave SHA> [--roll-proof <roll plan> <SHA> <result> <SHA> | "
				+ "--first-roll-kernel <queue> <SHA> <controls> <SHA> <proof> <SHA> <launch> <SHA> <prepared source> <SHA>]] <driver> [<driver>...]");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1])), out = named(root, args[7] + "-result.tsv");
		final Path plan = AcademyCampaign.plain(Path.of(args[2])), geo = AcademyCampaign.plain(Path.of(args[5])),
			game = AcademyCampaign.plain(Path.of("."));
		final var report = manifest(plan, args[3], qualified ? QUALIFIED : SCHEMA);
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& !Files.exists(out), "isolated stock, owned Geo and new output");
		final String environment = String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
			AcademyOrdinaryGeometry.fingerprint(geo));
		require(environment.equals(field(report, "environment")) && AcademyCampaign.trainerPin().equals(args[6]),
			"same isolated stock, engine, Geo and trainer");
		final var wanted = Set.of(java.util.Arrays.copyOfRange(args, firstDriver, args.length));
		final var probes = new TreeMap<String, Probe>();
		try (var in = reader(table(plan, report, ORDERS)))
		{
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (!wanted.contains(f[0])) { continue; }
				require(f.length == COLUMNS.length, "sealed native work envelope");
				final long seed = probeSeed(field(report, "index"), seedSource(report, f[3]), f[0]);
				require(f[6].equals(Long.toString(seed)) && f[7].equals("NONE")
					&& probes.putIfAbsent(f[0], new Probe(f[1], f[3], List.of(f[4].split(",")), seed)) == null, "sealed native work order");
			}
		}
		require(probes.keySet().equals(wanted), "selected orders are available");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var reserved = wave ? AcademyNativeWorkWave072.preparedJobs(AcademyCampaign.plain(Path.of(args[8])), args[9], args[3],
			field(report, "index"), environment, wanted) : Map.<String, AcademyNativeWorkWave072.PreparedJob>of();
		final AcademyHitFamilyFit072 rollRules;
		if (kernel)
		{
			require(Boolean.getBoolean("phantom.academy.basicAudit"), "actual native launch audit is required for the stock kernel");
			final String index = field(report, "index");
			final var stockKernel = AcademyFirstRollKernel072.read(Path.of(args[13]), args[14], Path.of(args[15]), args[16],
				Path.of(args[17]), args[18], index, environment);
			final var source = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[19])), args[20]);
			require(source.prepared(), "the original prepared membership source");
			rollRules = AcademyHitFamilyFit072.readKernel(AcademyCampaign.plain(Path.of(args[11])), args[12], source, stockKernel,
				index, environment, wanted);
		}
		else if (roll)
		{
			require(Boolean.getBoolean("phantom.academy.basicAudit"), "native launch audit is required for family reuse");
			final Path rollPlan = AcademyCampaign.plain(Path.of(args[11]));
			require(AcademyBasicCalibration072.readPlan(rollPlan, args[12]).prepared(), "use a law qualified on prepared fixtures");
			rollRules = AcademyHitFamilyFit072.read(rollPlan, args[12], field(report, "index"), game, geo,
				List.of(new AcademyHitFamilyFit072.Source(Path.of(args[13]), args[14])), wanted);
		}
		else { rollRules = AcademyHitFamilyFit072.NONE; }
		final var recipes = new HashMap<String, Recipe>();
		final var baseline = AcademyProgram070.visitDriverRecipes(Path.of(args[4]), objective -> wanted.contains(objective.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(recipes.keySet().equals(wanted) && baseline.index().equals(field(report, "index")), "original recipes and accepted index");
		final var idle = AcademyActors.idleBaseline();
		int measured = 0, modeled = 0, nativeResidual = 0;
		try (var log = writer(out))
		{
			if (kernel)
			{
				row(log, "ACADEMY_CONDITIONED_WAVE_OBSERVATION/3", args[9], args[3], args[6], baseline.index(),
					field(report, "qualifiedAcquisitionReceipt"), args[12], args[14], args[16]);
			}
			else if (roll)
			{
				row(log, "ACADEMY_CONDITIONED_WAVE_OBSERVATION/2", args[9], args[3], args[6], baseline.index(),
					field(report, "qualifiedAcquisitionReceipt"), args[12], args[14]);
			}
			else if (wave)
			{
				row(log, "ACADEMY_CONDITIONED_WAVE_OBSERVATION/1", args[9], args[3], args[6], baseline.index(),
					field(report, "qualifiedAcquisitionReceipt"));
			}
			else if (qualified)
			{
				row(log, "ACADEMY_QUALIFIED_CONDITIONED_OBSERVATION/1", args[3], args[6], baseline.index(),
					field(report, "qualifiedAcquisitionReceipt"));
			}
			else { row(log, "ACADEMY_CONDITIONED_DISCOVERY_PROBE/1", args[3], args[6], baseline.index()); }
			row(log, "driver", "fixture", "seed", "initializedRanks", "opening", "outcome", "nativeWallMs", "courseCredit");
			for (var entry : probes.entrySet())
			{
				final var objective = AcademyObjectivePlan.decode(entry.getKey());
				final var order = entry.getValue();
				final var original = recipes.get(entry.getKey());
				require(objective.component() && objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(order.fixture())
					&& objective.matchesFixture(original), "non-holdout combat at its original fixture");
				final var ranks = AcademyEnchantWork072.initialRanks(objective, original, order.inputs());
				final var worker = reserved.get(objective.id());
				require(worker == null || worker.inputs().equals(order.inputs()) && worker.laws().equals(order.laws())
					&& Job.fixturePin(worker.job().recipe()).equals(order.fixture()) && worker.job().recipe().durationSeconds() == original.durationSeconds(),
					"frozen worker order from the same qualified recipe and rank laws");
				final var recipe = worker == null ? Job.schedule(original, order.seed(), original.durationSeconds(), false, false) : worker.job().recipe();
				if ((!qualified || compare) && entry.getKey().equals(probes.firstKey()))
				{
					final var wrong = new ArrayList<>(order.laws());
					wrong.set(0, "0".repeat(64));
					final var refused = AcademyScenario066.observeWithSealedRanks(recipe, objective, ranks, wrong);
					require(refused.initializedRanks() == 0 && !refused.opening()
						&& refused.outcome().equals("UNSUPPORTED_CONDITIONED_ENCHANT_SEALED_LAW_CHANGED"),
						"wrong law refused before conditioning: " + refused.outcome());
					row(log, "counterexample", objective.id(), "WRONG_LAW_REFUSED_BEFORE_COMBAT");
					AcademyActors.requireIdle(idle);
				}
				final long start = System.nanoTime();
				final boolean audited = roll && rollRules.eligible(worker.job(), objective);
				final AcademyScenario066.ConditionedObservation observation;
				try (var audit = audited ? AcademyImpact.requestBasicAudit() : null)
				{ observation = AcademyScenario066.observeWithSealedRanks(recipe, objective, ranks, order.laws()); }
				final boolean settled = observation.initializedRanks() == ranks.size() && observation.opening() && observation.outcome().equals("MEASURED");
				if (settled) { measured++; }
				row(log, objective.id(), order.fixture(), recipe.seed(), observation.initializedRanks(), observation.opening(),
					observation.outcome(), (System.nanoTime() - start) / 1_000_000d, "NONE");
				if (roll && settled)
				{
					final var counts = recordRollWork(log, rollRules, worker.job(), objective, observation.nativeResult());
					modeled += counts.modeled();
					nativeResidual += counts.nativeResidual();
				}
				AcademyActors.requireIdle(idle);
				if (compare)
				{
					final long controlStart = System.nanoTime();
					final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false);
					row(log, "nativeAcquisitionControl", objective.id(), order.fixture(), order.seed(), control.outcome(),
						control.opening() != null, (System.nanoTime() - controlStart) / 1_000_000d);
					AcademyActors.requireIdle(idle);
				}
			}
			row(log, "summary", "nativeProbes", probes.size(), "measuredAtConditionedRank", measured, "verifiedRows", 0);
			if (roll) { row(log, "rollSummary", "stockComponents", modeled, "observedComponentsStillNative", nativeResidual, "courseCredit", "NONE"); }
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf("ACADEMY_CONDITIONED_DISCOVERY_PROBE requested=%d measured=%d verified=0%n", probes.size(), measured);
	}

	private record RollWork(int modeled, int nativeResidual) { }

	private static RollWork recordRollWork(BufferedWriter log, AcademyHitFamilyFit072 rules, Job job, Objective objective,
		AcademyCampaign.Result result) throws IOException
	{
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		int modeled = 0;
		for (var entry : values.entrySet())
		{
			final var match = rules.match(job, objective, result, entry.getKey(), entry.getValue());
			if (match == null) { continue; }
			row(log, "stockComponent", job.objectiveId(), entry.getKey(), match.probability(), AcademyContinuation.field(match.proof()));
			modeled++;
		}
		return new RollWork(modeled, values.size() - modeled);
	}

	private static Map<String, Original> originals(Path table) throws IOException
	{
		final var result = new HashMap<String, Original>();
		int holdouts = 0;
		try (var in = reader(table))
		{
			require(in.readLine().startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\t"), "source queue columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", 6);
				require(f.length == 6 && Set.of("true", "false").contains(f[3]), "source queue row");
				final boolean blind = f[3].equals("true");
				if (blind) { holdouts++; }
				require(result.putIfAbsent(f[0], new Original(f[1], f[2], blind, f[4])) == null, "unique original driver");
			}
		}
		require(result.size() == AcademyProgram070.DRIVER_COUNT && holdouts == AcademyProgram070.HOLDOUT_COUNT, "all original work");
		return result;
	}

	private static Map<String, InputLaw> inputLaws(Path work, List<String> evidence) throws IOException
	{
		final var laws = new HashMap<String, InputLaw>();
		try (var in = reader(table(work, evidence, AcademyEnchantWork072.LAWS)))
		{
			header(in, "law", "initialRank", "failureRank", "successPerStart", "chain");
			for (String line; (line = in.readLine()) != null;)
			{
				final var law = AcademyEnchantWork072.passiveEntry(line.split("\t", -1));
				require(laws.putIfAbsent(law.law(), new InputLaw(law.law(), law.success())) == null, "unique numerical acquisition law");
			}
		}
		final var inputs = new HashMap<String, InputLaw>();
		try (var in = reader(table(work, evidence, AcademyEnchantWork072.INPUTS)))
		{
			header(in, "actorSkillRank", "availability", "law");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				if (!fields[1].equals("STOCK_CONDITIONAL")) { continue; }
				final var law = laws.get(fields[2]);
				require(law != null && inputs.putIfAbsent(fields[0], law) == null, "one acquisition law per actual rank input");
			}
		}
		return inputs;
	}

	private static long probeSeed(String index, String enchant, String driver)
	{
		final String hash = PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, index, enchant, driver));
		return Long.parseUnsignedLong(hash.substring(0, 16), 16);
	}

	private static Path named(Path root, String name) throws IOException
	{
		require(name.matches("[a-z0-9][a-z0-9.-]{0,63}") && !name.contains(".."), "local output name");
		return root.resolve(name);
	}

	private AcademyConditionedDiscovery072() { }
}
