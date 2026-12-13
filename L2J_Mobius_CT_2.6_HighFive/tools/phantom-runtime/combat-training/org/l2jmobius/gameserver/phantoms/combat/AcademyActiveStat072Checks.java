package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Compares both FIT planners on the same first native results and counts the original work boundary. */
public final class AcademyActiveStat072Checks
{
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
		require(args.length >= 9 && args.length <= 12 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <geo> <programme> <catalogue> <catalogue SHA> <engine SHA> <stock SHA> <geo SHA> <driver>...");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[1]));
		require(stock.startsWith(root) && geo.startsWith(root) && !stock.equals(root) && !geo.equals(root)
			&& AcademyKnowledge.enginePin().equals(args[5]) && AcademyKnowledge.stockPin(stock, true).equals(args[6])
			&& AcademyOrdinaryGeometry.fingerprint(geo).equals(args[7]), "isolated exact native stock, engine and geo");
		final Path catalogue = AcademyCampaign.plain(Path.of(args[3]));
		final Path summary = AcademyCampaign.plain(catalogue.resolve("summary.tsv"));
		require(digest(summary).equals(args[4]), "factorized catalogue pin");
		final var manifest = Files.readAllLines(summary);
		require(manifest.getFirst().equals("ACADEMY_FACTORIZED_PLAN/25"), "factorized catalogue schema");
		final var index = Files.readAllLines(table(catalogue, manifest, "workload.tsv")).stream()
			.filter(line -> line.startsWith("acceptedIndexSha256\t")).toList();
		final Path programme = AcademyCampaign.plain(Path.of(args[2]));
		require(index.size() == 1 && index.getFirst().equals("acceptedIndexSha256\t" + digest(programme.resolve("index.tsv"))),
			"exact original programme");
		final var wanted = List.of(args).subList(8, args.length);
		final var recipes = new HashMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, objective -> wanted.contains(objective.id()), (objective, recipe) ->
		{
			if (!wanted.contains(objective.id())) { return; }
			require(recipe != null && !recipe.holdout() && objective.matchesFixture(recipe), "exact original FIT recipe");
			recipes.put(objective.id(), recipe);
		});
		require(recipes.size() == wanted.size() && index.getFirst().endsWith(accepted.index()), "all requested FIT fixtures");
		DatabaseFactory.disableForProcess();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		try (var out = writer(root.resolve("numeric-buff-work.tsv")))
		{
			row(out, "ACADEMY_NUMERIC_BUFF_WORK/1");
			row(out, "inputs", accepted.index(), args[4], args[5], args[6], args[7], AcademyCampaign.trainerPin());
			inventory(out, catalogue, manifest);
			for (String id : wanted)
			{
				compare(out, id, recipes.get(id), accepted.index());
				out.flush();
				AcademyActors.requireIdle(world);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void inventory(BufferedWriter out, Path catalogue, List<String> manifest) throws IOException
	{
		final var holdouts = new HashSet<String>();
		try (var input = reader(table(catalogue, manifest, "holdout-references.tsv")))
		{
			header(input, "driver", "immutableFixturePin");
			for (String line; (line = input.readLine()) != null;) { require(holdouts.add(line.split("\t", 2)[0]), "unique holdout"); }
		}
		final var counts = new TreeMap<Character, Integer>();
		final var ranks = new HashSet<String>();
		final var rankSupport = new HashMap<String, Boolean>();
		int all = 0, discovery = 0;
		try (var input = reader(table(catalogue, manifest, "drivers.tsv.gz")))
		{
			header(input, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = input.readLine()) != null;)
			{
				final String[] columns = line.split("\t", -1);
				require(columns.length == 14, "driver dimensions");
				all++;
				if (!columns[11].equals("NATIVE_DISCOVER_AND_QUALIFY") || holdouts.contains(columns[0])) { continue; }
				discovery++;
				final var objective = AcademyObjectivePlan.decode(columns[0]);
				if (!AcademyActiveStat072.ownerCast(objective)) { continue; }
				if (rankSupport.computeIfAbsent(columns[6], unused -> AcademyEffectTrace.numericBuff(
					AcademyMechanisticModel.rank(objective.first(), objective.firstRank()))))
				{
					ranks.add(columns[6]);
					counts.merge(objective.domain(), 1, Integer::sum);
				}
			}
		}
		require(all == 319108 && discovery == 310397 && holdouts.size() == 26 && !counts.isEmpty(), "whole catalogue boundaries");
		row(out, "catalogue", all, discovery, holdouts.size());
		row(out, "conditionalDrivers", counts.values().stream().mapToInt(Integer::intValue).sum());
		row(out, "conditionalRanks", ranks.size());
		for (var scope : counts.entrySet()) { row(out, "conditionalDomain", scope.getKey(), scope.getValue()); }
	}

	private static void compare(BufferedWriter out, String id, Recipe recipe, String index) throws Exception
	{
		final var objective = AcademyObjectivePlan.decode(id);
		require(AcademyEffectTrace.numericBuff(AcademyMechanisticModel.rank(objective.first(), objective.firstRank())),
			"supported native buff rank " + id);
		final var limits = new Limits(64, 1, Math.max(6, recipe.durationSeconds()), 600, 32, 512, 8, 729453L,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(id), true, true, true);
		final String pin = PhantomCombatScenarioGenerator.digest(AcademyActiveStat072.VERSION + "\n" + index + "\n" + limits.encode());
		final var control = arm(limits, recipe, pin, AcademyStockDebit071.Rules.NONE);
		final var model = arm(limits, recipe, pin, AcademyStockDebit071.Rules.NONE.withActiveStatWitnesses());
		final var job = control.nextFitProbe(0, 1).getFirst();
		final var matching = model.nextFitProbe(0, 1).getFirst();
		require(job.encode().equals(matching.encode()) && job.phase() == Phase.FIT && !job.recipe().holdout(), "same first native job");
		final var process = ProcessHandle.current();
		final long cpu = process.info().totalCpuDuration().orElse(Duration.ZERO).toNanos(), start = System.nanoTime();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, AcademyKnowledge.empty(), () -> false);
		final long elapsed = System.nanoTime() - start, used = process.info().totalCpuDuration().orElse(Duration.ZERO).toNanos() - cpu;
		final String receipt = PhantomCombatScenarioGenerator.digest(AcademyCampaignWorker.encode(pin, job, result));
		row(out, "firstScene", id, job.recipe().seed(), result.outcome(), result.metrics().size(), elapsed, used, receipt);
		out.flush();
		require(result.outcome().equals("MEASURED"), "admitted native buff " + id + " " + result.outcome());
		control.accept(job, result, receipt);
		model.accept(matching, result, receipt);
		final var controlState = control.checkpoint();
		final var modelState = model.checkpoint();
		require(controlState.keySet().equals(modelState.keySet()), "same original and discovered IDs");
		final var changedMetrics = new HashMap<>(result.metrics());
		changedMetrics.replaceAll((key, value) -> key.startsWith("stockBuff072_") ? value + 1 : value);
		final var counterexample = new Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(), result.elapsedMillis(),
			changedMetrics, result.opening(), result.atoms(), result.recipients());
		int exact = 0, empirical = 0;
		for (var component : AcademyAdaptivePlanner.componentValues(objective, result).entrySet())
		{
			final String child = AcademyAdaptivePlanner.discoveredComponent(objective, component.getKey());
			final var before = controlState.get(child);
			final var after = modelState.get(child);
			if (before == null) { continue; }
			final String proof = AcademyActiveStat072.proof(objective, result, component.getKey(), component.getValue());
			if (proof.isEmpty())
			{
				require(before.equals(after), "native neighbor kept " + child);
				if (!before.terminal()) { empirical++; }
				continue;
			}
			require(!before.terminal() && after.terminal() && after.phase() == Phase.FIT
				&& AcademyProgram070.mergeTrial(null, child, after, Map.of(), Set.of()).exact()
				&& AcademyActiveStat072.proof(objective, counterexample, component.getKey(), component.getValue()).isEmpty(),
				"deterministic payload and forecast counterexample " + child);
			row(out, "modelPayload", child, component.getKey(), component.getValue(), proof);
			exact++;
		}
		require(exact > 0 && empirical > 0 && control.witnesses().isEmpty() && model.witnesses().isEmpty(),
			"exact numeric children, native neighbors, zero verified rows " + id);
		final int controlNext = control.nextFitProbe(1, 1).size(), modelNext = model.nextFitProbe(1, 1).size();
		row(out, "next", id, exact + empirical, empirical, controlNext, modelNext, 0);
	}

	private static AcademyAdaptivePlanner arm(Limits limits, Recipe recipe, String pin, AcademyStockDebit071.Rules rules) throws IOException
	{
		final String id = limits.objectives().getFirst();
		final var planner = new AcademyAdaptivePlanner(limits, List.of(id), null, Set.of(),
			Map.of(AcademyObjectivePlan.decode(id).fixturePin(), recipe));
		planner.bindExactDebit(rules);
		planner.enableFitDiscovery();
		planner.restore(Map.of(), pin, AcademyContinuation.EMPTY);
		return planner;
	}

	private AcademyActiveStat072Checks() { }
}
