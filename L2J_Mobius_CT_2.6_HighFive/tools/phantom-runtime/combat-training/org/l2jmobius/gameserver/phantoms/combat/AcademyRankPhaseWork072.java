package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeWorkWave072.RankOrder;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** A qualified stock prerequisite shared by independent combat phases on the same exact fixture. */
public final class AcademyRankPhaseWork072
{
	private static final String SCHEMA = "ACADEMY_RANK_PHASE_WORK/1";
	private static final String ROUTES = "rank-phase-work.tsv.gz";
	private static final String[] COLUMNS = { "driver", "fixture", "originalWork", "rankInputs", "rankLaws", "successUpperBound", "nativeCredit" };
	private static final Set<String> READY = Set.of("COHORT_CANDIDATE", "EXACT_NATIVE");
	private static final Set<String> UNCHANGED = Set.of("STOCK_COMPLETE", "PRESERVE_NATIVE_HISTORY", "INDEPENDENT_BLIND", "ACCEPTED_BOUNDARY");

	private record Inputs(Path root, Path stock, Path index, Path geo, String environment) { }
	private static final class Work
	{
		int drivers, rankOnlyOverBudget;
		double failuresBeforeCap, probabilityNoRank;

		void include(double success, int attempts)
		{
			drivers++;
			// A fresh book can reach all required ranks no more often than its least probable rank.
			final double fail = attempts * Math.log1p(-success);
			failuresBeforeCap += (1 - success) * -Math.expm1(fail) / success;
			probabilityNoRank += Math.exp(fail);
			if (success < 1d / AcademyEnchantWork072.NATIVE_BUDGET_14D) { rankOnlyOverBudget++; }
		}
	}

	public static void main(String[] args) throws Exception
	{
		require(args.length > 0 && Boolean.getBoolean("phantom.academy.standalone"), "isolated rank phase work");
		switch (args[0])
		{
			case "--plan" -> plan(args);
			case "--probe" ->
			{
				try { probe(args); }
				finally { ThreadPool.shutdown(); }
			}
			default -> throw new IOException("Expected --plan or --probe");
		}
	}

	private static Inputs inputs(String run, String program, String geo) throws IOException
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(run)), stock = AcademyCampaign.plain(Path.of("."));
		final Path geometry = AcademyCampaign.plain(Path.of(geo));
		final Path index = AcademyCampaign.plain(Path.of(program).resolve("index.tsv"));
		require(stock.startsWith(root) && geometry.startsWith(root) && !root.equals(stock) && !root.equals(geometry), "owned stock and Geo");
		return new Inputs(root, stock, index, geometry, String.join("\t", AcademyKnowledge.enginePin(),
			AcademyKnowledge.stockPin(stock, true), AcademyOrdinaryGeometry.fingerprint(geometry)));
	}

	private static void plan(String[] args) throws IOException
	{
		require(args.length == 9 && args[2].matches("[a-z][a-z0-9-]{0,39}"),
			"--plan <owned run> <output> <wave> <SHA> <qualified rank plan> <SHA> <programme> <owned Geo>");
		final var in = inputs(args[1], args[7], args[8]);
		final Path wave = AcademyCampaign.plain(Path.of(args[3])), bank = AcademyCampaign.plain(Path.of(args[5]));
		final var waveFields = manifest(wave, args[4], "ACADEMY_NATIVE_WORK_WAVE/1");
		final var bankFields = manifest(bank, args[6], "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1");
		final String index = digest(in.index());
		require(field(waveFields, "index").equals(index) && field(bankFields, "index").equals(index)
			&& field(waveFields, "environment").equals(in.environment()) && field(bankFields, "environment").equals(in.environment())
			&& field(waveFields, "conditioned").equals(args[6]) && field(waveFields, "nativeReceipts").equals("0")
			&& field(bankFields, "verifiedRows").equals("0"), "same sealed queue, rank bank and evidence boundary");
		final var ranks = AcademyNativeWorkWave072.readRanks(bank, bankFields);
		final var cohortFile = AcademyCampaign.plain(wave.resolve(AcademyDiscoveryCohorts072.SUMMARY));
		final var cohort = Files.readAllLines(cohortFile);
		require(digest(cohortFile).equals(field(waveFields, "discoveryCohorts")) && cohort.getFirst().equals("ACADEMY_DISCOVERY_COHORTS/1")
			&& field(cohort, "index").equals(index), "same unreduced driver universe");
		final int attempts = AcademyAdaptivePlanner.discoveryAttemptLimit();
		final var totals = new TreeMap<String, Work>();
		final var original = new HashSet<String>();
		final Path out = Files.createDirectory(in.root().resolve(args[2]));
		int blind = 0, routed = 0;
		try (var rows = reader(table(wave, cohort, "discovery-members.tsv.gz")); var routes = AcademyFactorizedQueue072.compressed(out.resolve(ROUTES)))
		{
			header(rows, "driver", "fixture", "existingWork", "hypothesis", "family", "route", "nativeOnModelRefusal");
			row(routes, (Object[]) COLUMNS);
			for (String line; (line = rows.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && original.add(f[0]), "one driver from the sealed catalogue");
				final var objective = AcademyObjectivePlan.decode(f[0]);
				if (f[2].equals("INDEPENDENT_BLIND"))
				{
					require(!objective.blindFixturePin().isEmpty(), "the original holdout route");
					blind++;
				}
				if (UNCHANGED.contains(f[2])) { continue; }
				final boolean independent = READY.contains(f[2]);
				require(independent || f[2].equals("SHARED_DISCOVERY"), "declared combat work lane");
				final var rank = ranks.get(f[0]);
				if (rank == null) { continue; }
				require(rank.fixture().equals(f[1]) && objective.blindFixturePin().isEmpty() && objective.component()
					&& objective.selector().isEmpty(), "rank belongs to an ordinary combat driver");
				row(routes, f[0], f[1], f[2], rank.inputs(), String.join(",", rank.laws()), rank.successUpperBound(), "NONE");
				totals.computeIfAbsent(independent ? "READY" : "SHARED_DISCOVERY_RESIDUAL", unused -> new Work())
					.include(rank.successUpperBound(), attempts);
				routed++;
			}
		}
		require(original.size() == AcademyProgram070.DRIVER_COUNT && blind == AcademyProgram070.HOLDOUT_COUNT
			&& digest(in.index()).equals(index), "same catalogue and protected holdouts");
		final Path pending = out.resolve("summary.pending.tsv");
		try (var log = writer(pending))
		{
			row(log, SCHEMA);
			row(log, "index", index);
			row(log, "environment", in.environment());
			row(log, "wave", args[4]);
			row(log, "conditioned", args[6]);
			row(log, "rankEvidence", field(bankFields, "qualifiedAcquisitionReceipt"));
			row(log, "originalDrivers", original.size());
			row(log, "readyNativeStarts", field(waveFields, "readyNativeStarts"));
			row(log, "independentBlind", blind);
			row(log, "retainedPartial", field(waveFields, "retainedPartial"));
			row(log, "discoveryAttemptCap", attempts);
			row(log, "preparedFirstWaveOrders", field(waveFields, "preparedRankOrders"));
			row(log, "routedCombatDrivers", routed);
			row(log, "workColumns", "lane", "drivers", "rankOnlyOverBudget", "expectedRankFailuresLower", "expectedNoRankByCapLower");
			for (var entry : totals.entrySet())
			{
				final var work = entry.getValue();
				row(log, "work", entry.getKey(), work.drivers, work.rankOnlyOverBudget, work.failuresBeforeCap, work.probabilityNoRank);
			}
			row(log, "estimate", "FRESH_STOCK_BOOK_PER_START_AND_STOP_AT_FIRST_RANK_SUCCESS_OR_ORIGINAL_CAP");
			row(log, "preservedCombatGates", "FIT,QUALIFICATION,BLIND_EFFECT");
			row(log, "phaseCredit", "NONE");
			row(log, "verifiedRows", 0);
			row(log, "nativeCombatJobsRemoved", 0);
			row(log, "fileSha256", ROUTES, digest(out.resolve(ROUTES)));
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		final var direct = totals.getOrDefault("READY", new Work());
		System.out.printf("ACADEMY_RANK_PHASE_WORK routed=%d ready=%d lowerRankFailures=%.2f noRankByCap=%.2f%n",
			routed, direct.drivers, direct.failuresBeforeCap, direct.probabilityNoRank);
	}

	private static void probe(String[] args) throws Exception
	{
		require(args.length >= 8 && args.length <= 9 && args[6].matches("[a-z][a-z0-9-]{0,39}"),
			"--probe <owned run> <work> <SHA> <programme> <owned Geo> <output> <driver> [driver]");
		final var in = inputs(args[1], args[4], args[5]);
		final Path work = AcademyCampaign.plain(Path.of(args[2]));
		final var fields = manifest(work, args[3], SCHEMA);
		final String index = digest(in.index());
		require(field(fields, "index").equals(index) && field(fields, "environment").equals(in.environment())
			&& field(fields, "phaseCredit").equals("NONE") && field(fields, "verifiedRows").equals("0"), "exact phase work");
		final var wanted = Set.of(java.util.Arrays.copyOfRange(args, 7, args.length));
		final var selected = new TreeMap<String, RankOrder>();
		try (var rows = reader(table(work, fields, ROUTES)))
		{
			header(rows, COLUMNS);
			for (String line; (line = rows.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && f[6].equals("NONE"), "rank work row");
				if (!wanted.contains(f[0])) { continue; }
				require(READY.contains(f[2]) && selected.putIfAbsent(f[0], new RankOrder(f[1], f[3],
					List.of(f[4].split(",")), Double.parseDouble(f[5]))) == null, "probe only ready original drivers");
			}
		}
		require(selected.keySet().equals(wanted), "all probe routes pinned");
		System.setProperty("phantom.academy.root", in.root().toString());
		AcademyActors.bootstrap(in.stock(), in.geo());
		final var recipes = new HashMap<String, Recipe>();
		final var snapshot = AcademyProgram070.visitDriverRecipes(Path.of(args[4]), objective -> wanted.contains(objective.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(snapshot.index().equals(index) && recipes.keySet().equals(wanted), "pinned probe fixtures and accepted index");
		final var idle = AcademyActors.idleBaseline();
		try (var log = writer(in.root().resolve(args[6] + ".tsv")))
		{
			row(log, "ACADEMY_RANK_PHASE_OBSERVATIONS/1", args[3], index);
			row(log, "driver", "phase", "fixture", "seed", "holdoutFlag", "preparedRanks", "opening", "componentObserved",
				"outcome", "wallNanos", "nativeCredit");
			for (var entry : selected.entrySet())
			{
				final var objective = AcademyObjectivePlan.decode(entry.getKey());
				final var recipe = recipes.get(entry.getKey());
				final var rank = entry.getValue();
				require(objective.blindFixturePin().isEmpty() && !recipe.holdout() && rank.fixture().equals(Job.fixturePin(recipe)), "authentic phase fixture");
				final var first = perform(log, index, objective, objective, recipe, Phase.FIT, rank, "", 0);
				AcademyActors.requireIdle(idle);
				final var feature = AcademyAdaptivePlanner.componentValues(objective, first.nativeResult()).keySet().stream()
					.filter(key -> !key.endsWith("!" + AcademyKnowledge.MP_RESIDUAL)).sorted().findFirst().orElseThrow();
				final var component = AcademyObjectivePlan.decode(AcademyAdaptivePlanner.discoveredComponent(objective, feature));
				perform(log, index, objective, component, recipe, Phase.QUALIFICATION, rank, feature, 1);
				AcademyActors.requireIdle(idle);
				perform(log, index, objective, component, recipe, Phase.BLIND_EFFECT, rank, feature, 2);
				AcademyActors.requireIdle(idle);
				final var invalid = new ArrayList<>(rank.laws());
				invalid.set(0, "0".repeat(64));
				final var held = sample(index, component, recipe, Phase.BLIND_EFFECT, 3);
				final var wrong = new RankOrder(rank.fixture(), rank.inputs(), List.copyOf(invalid), rank.successUpperBound());
				final var refusal = AcademyScenario066.observePhaseWithSealedRanks(held, component, wrong, AcademyKnowledge.empty(), () -> false);
				require(refusal.initializedRanks() == 0 && !refusal.opening() && refusal.outcome().equals("UNSUPPORTED_CONDITIONED_ENCHANT_SEALED_LAW_CHANGED"),
					"changed rank law rejected before native dispatch");
				row(log, "counterexample", objective.id(), Phase.BLIND_EFFECT, "WRONG_LAW_REFUSED_BEFORE_COMBAT", "NONE");
				AcademyActors.requireIdle(idle);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static Job sample(String index, Objective objective, Recipe template, Phase phase, int order)
	{
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + index + "\n" + objective.id() + "\n"
			+ phase + "\n" + order).substring(0, 16), 16);
		return new Job(order, 0, 0, false, Job.schedule(template, seed, template.durationSeconds(), phase != Phase.FIT, false), phase, objective.id());
	}

	private static AcademyScenario066.ConditionedObservation perform(BufferedWriter log, String index, Objective driver, Objective component,
		Recipe recipe, Phase phase, RankOrder rank, String feature, int order) throws Exception
	{
		final var job = sample(index, component, recipe, phase, order);
		final long start = System.nanoTime();
		// The probe tests dispatch only. The real worker still needs its frozen estimate for blind credit.
		final var received = AcademyScenario066.observePhaseWithSealedRanks(job, component, rank, AcademyKnowledge.empty(), () -> false);
		final boolean present = received.opening() && (feature.isEmpty()
			|| AcademyAdaptivePlanner.componentValues(component, received.nativeResult()).containsKey(feature));
		row(log, driver.id(), phase, Job.fixturePin(job.recipe()), job.recipe().seed(), job.recipe().holdout(),
			received.initializedRanks(), received.opening(), present, received.outcome(), System.nanoTime() - start, "NONE");
		require(received.initializedRanks() == rank.laws().size() && received.opening() && received.outcome().equals("MEASURED"), "same native combat execution");
		return received;
	}

	private AcademyRankPhaseWork072() { }
}
