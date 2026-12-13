package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Exercises the actual first-FIT enrollment on a receipt from the normal native primitive. */
public final class AcademyHitFamilyFit072Checks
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
		final boolean joint = args.length == 11 && args[10].equals("--joint");
		final boolean kernel = args.length == 13 && args[10].equals("--frozen-kernel");
		final boolean frozen = kernel || args.length == 13 && args[10].equals("--frozen");
		require((args.length == 10 || joint || frozen) && Boolean.getBoolean("phantom.academy.standalone") && Boolean.getBoolean("phantom.academy.basicAudit"),
			"<run> <geo> <programme> <index SHA> <plan> <plan SHA> <native result> <result SHA> <joint driver> <driver>"
			+ " [--joint | --frozen <admissions> <admission plan SHA> | --frozen-kernel <admissions> <admission plan SHA>]");
		DatabaseFactory.disableForProcess();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[1]));
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo), "isolated exact inputs");
		final Path programme = Path.of(args[2]);
		final var frontier = List.of(args[8], args[9]);
		final var wanted = kernel ? Set.of(args[8]) : Set.copyOf(frontier);
		final var evidence = frozen ? frozen(root, stock, geo, frontier, Path.of(args[11]), args[12], args[3], kernel)
			: AcademyHitFamilyFit072.read(Path.of(args[4]), args[5], args[3], stock, geo,
				List.of(new AcademyHitFamilyFit072.Source(Path.of(args[6]), args[7])));
		final var recipes = new TreeMap<String, Recipe>();
		final var index = AcademyProgram070.visitDriverRecipes(programme, objective -> wanted.contains(objective.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(index.index().equals(args[3]) && recipes.keySet().equals(wanted), "binding to the exact original recipes");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		int qualifiedCritical = 0;
		for (var entry : recipes.entrySet())
		{
			final boolean wantsCritical = joint || frozen && entry.getKey().equals(args[8]);
			qualifiedCritical += probe(AcademyObjectivePlan.decode(entry.getKey()), entry.getValue(), evidence, wantsCritical) ? 1 : 0;
			AcademyActors.requireIdle(world);
		}
		require(!joint && !frozen || qualifiedCritical > 0, "at least one actual native critical-given-hit component consumed the joint law");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static AcademyHitFamilyFit072 frozen(Path root, Path stock, Path geo, List<String> wanted,
		Path admissions, String plan, String index, boolean kernel) throws Exception
	{
		final Path candidate = Files.createTempDirectory(root, "roll-catalogue-check-");
		final var legacy = new StringBuilder("ACADEMY_070_SEGMENT_CATALOGUE/1\n");
		for (String file : List.of(AcademyCourseStorage.PLAN, AcademyFitHistory.FILE, "fixture-timing.tsv", "selection.tsv"))
		{
			final String raw = file + "\n";
			Files.writeString(candidate.resolve(file), raw);
			legacy.append(PhantomCombatScenarioGenerator.digest(raw)).append('\n');
		}
		require(AcademyProgram070.cataloguePin(candidate).equals(PhantomCombatScenarioGenerator.digest(legacy.toString())),
			"legacy catalogue bytes keep their identity");
		AcademyRollFitBinding072.freeze(admissions, candidate, plan, index);
		final var captured = AcademyProgram070.catalogueInputs(candidate);
		require(captured.rollFit() != null && !captured.pin().equals(PhantomCombatScenarioGenerator.digest(legacy.toString())),
			"manifest digest includes the sidecar");
		final Path attachment = candidate.resolve(AcademyRollFitBinding072.FILE);
		Files.writeString(attachment, captured.rollFit() + "\n");
		require(!AcademyProgram070.cataloguePin(candidate).equals(captured.pin()), "changed attachment changes catalogue identity");
		final var rules = AcademyRollFitBinding072.load(admissions, captured.rollFit(), stock, geo, wanted);
		require(rules.members() == (kernel ? 1 : wanted.size()) && rules.membersWithCritical() == 1,
			kernel ? "the held native driver keeps its reservation" : "scoped historic and joint model proofs coexist");
		return rules;
	}

	private static boolean probe(Objective driver, Recipe recipe, AcademyHitFamilyFit072 evidence, boolean joint) throws Exception
	{
		final var candidate = planner(driver, recipe, evidence);
		final var control = planner(driver, recipe, AcademyHitFamilyFit072.NONE);
		final var missing = planner(driver, recipe, evidence);
		final Job job = candidate.next(0, 1).getFirst();
		require(evidence.eligible(job, driver) && control.next(0, 1).getFirst().encode().equals(job.encode())
			&& missing.next(0, 1).getFirst().encode().equals(job.encode()), "same first ordinary FIT reservation");
		require(!evidence.eligible(new Job(1, 0, 0, false, job.recipe(), Phase.QUALIFICATION, driver.id()), driver),
			"only the initial FIT can consume the family evidence");
		final long start = System.nanoTime();
		final Result observed;
		try (var audit = AcademyImpact.requestBasicAudit())
		{ observed = AcademyScenario066.runBootstrapped(job.recipe(), driver, 0, AcademyKnowledge.empty(), () -> false); }
		final long elapsed = System.nanoTime() - start;
		final String seal = PhantomCombatScenarioGenerator.digest("ACADEMY_072_HIT_FAMILY_FIT_CHECK");
		final String receipt = AcademyCampaignWorker.encode(seal, job, observed);
		final Result result = AcademyCampaignWorker.decode(receipt, seal, job);
		require(result.opening() != null, "native fixture started combat: " + result.outcome());
		final String feature = result.opening().relation() + "!" + AcademyHitFamilyFit072.COMPONENT;
		final var amounts = AcademyAdaptivePlanner.componentValues(driver, result);
		require(amounts.containsKey(feature) && amounts.size() > 1, "native hit and remaining native components");
		final var trace = AcademyBasicAudit072.read(result.metrics());
		final double probability = (trace.parts().getFirst().hitThreshold() + 1) / 1000d;
		final String pin = PhantomCombatScenarioGenerator.digest(receipt);
		candidate.accept(job, result, pin);
		control.accept(job, result, pin);
		final var fields = new TreeMap<>(result.metrics());
		fields.keySet().removeIf(key -> key.startsWith("basicAudit"));
		final var noAudit = new Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
			result.elapsedMillis(), fields, result.opening(), result.atoms(), result.recipients());
		missing.accept(job, noAudit, PhantomCombatScenarioGenerator.digest(AcademyCampaignWorker.encode(seal, job, noAudit)));
		final String hitId = AcademyAdaptivePlanner.discoveredComponent(driver, feature);
		final var state = candidate.checkpoint().get(hitId);
		final var terminal = AcademyProgram070.mergeTrial(null, hitId, state, Map.of(), Set.of());
		require(terminal.calibratedHit() && !terminal.resolved()
			&& Double.valueOf(state.data().lines().findFirst().orElseThrow().split("\t", -1)[5]) == probability
			&& !control.checkpoint().get(hitId).terminal() && !missing.checkpoint().get(hitId).terminal(),
			"model probability with audited native receipt, or ordinary native FIT");
		final String criticalFeature = result.opening().relation() + "!" + AcademyHitFamilyFit072.CRITICAL;
		final boolean hasCritical = joint && amounts.containsKey(criticalFeature);
		if (hasCritical)
		{
			final String id = AcademyAdaptivePlanner.discoveredComponent(driver, criticalFeature);
			final var criticalState = candidate.checkpoint().get(id);
			final var critical = AcademyProgram070.mergeTrial(null, id, criticalState, Map.of(), Set.of());
			require(critical.calibratedHit() && !critical.resolved()
				&& Double.valueOf(criticalState.data().lines().findFirst().orElseThrow().split("\t", -1)[5])
					== trace.parts().getFirst().criticalSuccesses() / 1000d
				&& !control.checkpoint().get(id).terminal() && !missing.checkpoint().get(id).terminal()
				&& !AcademyHitFamilyFit072.validProof(
					state.data().lines().filter(line -> line.startsWith("stock-hit-family\t")).findFirst().orElseThrow()
						.substring("stock-hit-family\t".length()), criticalFeature), "critical obligation needs its own proven joint lane");
		}
		for (String component : amounts.keySet())
		{
			if (component.equals(feature) || hasCritical && component.equals(criticalFeature)) { continue; }
			final String id = AcademyAdaptivePlanner.discoveredComponent(driver, component);
			require(candidate.checkpoint().get(id).equals(control.checkpoint().get(id)), "other native products keep their state and membership");
		}
		require(candidate.hasOpenAdaptiveProducts() && candidate.witnesses().isEmpty(), "native work and learned row separation");
		final int models = hasCritical ? 2 : 1;
		System.out.printf("ACADEMY_HIT_FAMILY_FIT driver=%s p=%.3f outcome=%.0f model=%d nativeComponents=%d "
			+ "nativeSceneNs=%d verifiedRows=0%n", driver.id(), probability, amounts.get(feature), models, amounts.size() - models, elapsed);
		return hasCritical;
	}

	private static AcademyObjectivePlan planner(Objective driver, Recipe recipe, AcademyHitFamilyFit072 evidence) throws Exception
	{
		final var subjects = List.of(driver.id());
		final var limits = new Limits(120, 1, Math.max(12, recipe.durationSeconds()), 300, 32, 512, 4, 7, List.of("coliseum", "giran"),
			List.of(recipe.setup().encounter()), subjects, true, true, true);
		final var plan = new AcademyCampaignPlan(limits, subjects, null, Set.of(), Map.of(driver.fixturePin(), recipe));
		final var planner = plan.objectives();
		planner.enableFitDiscovery();
		planner.bindHitFamilies(evidence);
		planner.restoreContinuation(Map.of(), PhantomCombatScenarioGenerator.digest("ACADEMY_072_HIT_FAMILY_FIT_CHECK"), "-");
		return planner;
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }

	private AcademyHitFamilyFit072Checks() { }
}
