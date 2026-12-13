package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Exercises the first native FIT, its durable terminal state and the original branch on missing parity. */
public final class AcademyPassiveExact072Checks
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
		require(args.length == 9 && Boolean.getBoolean("phantom.academy.standalone"),
			"<run> <geo> <engine SHA> <stock SHA> <programme> <index SHA> <book1> <book2> <equipment>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[1]));
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo)
			&& AcademyKnowledge.enginePin().equals(args[2]) && AcademyKnowledge.stockPin(stock, true).equals(args[3]), "input pins");
		final var wanted = Set.copyOf(Arrays.asList(args).subList(6, 9));
		final var recipes = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[4]), objective -> wanted.contains(objective.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(accepted.index().equals(args[5]) && recipes.keySet().equals(wanted), "pinned non-holdout curriculum recipes");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		for (int i = 6; i < args.length; i++)
		{
			probe(AcademyObjectivePlan.decode(args[i]), recipes.get(args[i]), i == 8);
			AcademyActors.requireIdle(world);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void probe(Objective driver, Recipe recipe, boolean equipment) throws Exception
	{
		final var rules = AcademyStockDebit071.Rules.NONE.withPassiveWitnesses();
		final var candidate = planner(driver, recipe, rules);
		final var control = planner(driver, recipe, AcademyStockDebit071.Rules.NONE);
		final var fallback = planner(driver, recipe, rules);
		final var job = candidate.next(0, 1).getFirst();
		require(job.phase() == Phase.FIT && !job.recipe().holdout() && control.next(0, 1).getFirst().encode().equals(job.encode())
			&& fallback.next(0, 1).getFirst().encode().equals(job.encode()), "common first FIT");
		final long start = System.nanoTime();
		final var observed = AcademyScenario066.runBootstrapped(job.recipe(), driver, 0, AcademyKnowledge.empty(), () -> false, true);
		final long elapsed = System.nanoTime() - start;
		final var seal = PhantomCombatScenarioGenerator.digest("ACADEMY_072_NATIVE_PASSIVE_CALCULATOR_CHECK");
		final String receipt = AcademyCampaignWorker.encode(seal, job, observed);
		final var result = AcademyCampaignWorker.decode(receipt, seal, job);
		final var numbers = AcademyAdaptivePlanner.componentValues(driver, result);
		int exact = 0, provenance = 0;
		for (var entry : numbers.entrySet())
		{
			final String component = entry.getKey();
			if (component.contains(":EQUIPMENT:")) { provenance++; }
			if (!rules.proof(driver, result, component, entry.getValue()).isEmpty())
			{
				exact++;
				require(rules.proof(driver, result, component, Math.nextUp(entry.getValue())).isEmpty(), "changed numerical value refused");
			}
		}
		require(exact != 0 && (equipment ? provenance != 0 : provenance == 0),
			"native calculator contrast " + driver.id() + " " + result.outcome() + " " + result.metrics().keySet() + " " + numbers);

		final var unchecked = new TreeMap<>(result.metrics());
		unchecked.keySet().removeIf(key -> key.startsWith("passiveExact_"));
		final var unapplied = new Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
			result.elapsedMillis(), unchecked, result.opening(), result.atoms(), result.recipients());
		final var pin = PhantomCombatScenarioGenerator.digest(receipt);
		candidate.accept(job, result, pin);
		control.accept(job, result, pin);
		fallback.accept(job, unapplied, PhantomCombatScenarioGenerator.digest(AcademyCampaignWorker.encode(seal, job, unapplied)));
		final var plan = candidate.checkpoint();
		int stock = 0, open = 0;
		for (String component : numbers.keySet())
		{
			final String id = AcademyAdaptivePlanner.discoveredComponent(driver, component);
			final var state = AcademyProgram070.mergeTrial(null, id, plan.get(id), Map.of(), Set.of());
			require(control.checkpoint().get(id).phase() == Phase.FIT && !control.checkpoint().get(id).terminal()
				&& fallback.checkpoint().get(id).phase() == Phase.FIT && !fallback.checkpoint().get(id).terminal(), "native fallbacks stay open");
			if (state.state().equals("STOCK_EXACT"))
			{
				require(component.contains(":PAIRED:") && !component.contains(":EQUIPMENT:"), "only the component calculated from stock");
				stock++;
			}
			else if (state.open()) { open++; }
		}
		require(stock == exact && open == numbers.size() - exact && candidate.witnesses().isEmpty()
			&& control.hasOpen() && fallback.hasOpen() && candidate.hasOpen() == (open != 0), "durable native obligations");
		final int dueAfterFirst = 3 * AcademyAdaptivePlanner.eligibleJobsPerStage(driver.product()) - 1;
		System.out.printf("ACADEMY_PASSIVE_EXACT driver=%s model=%d nativeComponents=%d followupDueIfQualified=%d "
			+ "candidateNext=%d controlNext=%d nativeSceneNs=%d verifiedRows=0%n",
			driver.id(), stock, open, dueAfterFirst, candidate.next(1, 1).size(), control.next(1, 1).size(), elapsed);
	}

	private static AcademyAdaptivePlanner planner(Objective driver, Recipe recipe, AcademyStockDebit071.Rules rules) throws Exception
	{
		final var subjects = List.of(driver.id());
		final var limits = new Limits(100, 1, Math.max(12, recipe.durationSeconds()), 300, 32, 512, 4, 7, List.of("coliseum", "giran"),
			List.of(recipe.setup().encounter()), subjects, true, true, true);
		final var planner = new AcademyAdaptivePlanner(limits, subjects, null, Set.of(), Map.of(driver.fixturePin(), recipe));
		planner.bindExactDebit(rules);
		planner.enableFitDiscovery();
		planner.restore(Map.of(), PhantomCombatScenarioGenerator.digest("ACADEMY_072_NATIVE_PASSIVE_CALCULATOR_CHECK"), "-");
		return planner;
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }

	private AcademyPassiveExact072Checks() { }
}
