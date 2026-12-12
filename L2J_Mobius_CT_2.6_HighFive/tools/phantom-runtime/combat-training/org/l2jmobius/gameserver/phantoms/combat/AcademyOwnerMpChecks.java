package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Native side-by-side FIT cost for one exact owner debit and a separate contrasting fixture. */
public final class AcademyOwnerMpChecks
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
			"<run> <geo> <engine SHA> <stock SHA> <source069> <programme> <index SHA> <timed fixture> <contrasting fixture>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[1]));
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo)
			&& AcademyKnowledge.enginePin().equals(args[2]) && AcademyKnowledge.stockPin(stock, true).equals(args[3]), "input pins");
		final var wanted = Set.of(args[7], args[8]);
		final var recipes = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[5]), o -> wanted.contains(o.id()), (o, recipe) ->
		{
			if (recipe != null) { recipes.put(o.id(), recipe); }
		});
		require(accepted.index().equals(args[6]) && recipes.keySet().equals(wanted), "pinned non-holdout curriculum recipes");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final Path archive = AcademyCampaign.plain(Path.of(args[4]));
		final var candidate = AcademyStockDebit071.auditedRules072(stock, archive);
		final var legacy = AcademyStockDebit071.auditedRules(stock, archive);
		checkIncompleteArchive(archive, candidate);
		AcademyBasicAttackChecks.checkProjectileReplay(stock, archive);
		probe(AcademyObjectivePlan.decode(args[7]), recipes.get(args[7]), legacy, candidate, 24);
		probe(AcademyObjectivePlan.decode(args[8]), recipes.get(args[8]), legacy, candidate, 2);
		AcademyActors.requireIdle(world);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkIncompleteArchive(Path archive, AcademyStockDebit071.Rules candidate) throws Exception
	{
		final String text = PhantomCombatTrainingCampaign.read(archive.resolve("receipts/00062.tsv"), AcademyCampaign.RESULT_LIMIT);
		final var lines = text.lines().limit(2).toList();
		final Job job = Job.decode(lines.get(1));
		require(lines.getFirst().equals(AcademyStockDebit071.MANIFEST_069) && job.phase() == Phase.FIT && !job.recipe().holdout(), "archive FIT only");
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var receipt = AcademyCampaignWorker.decode(text, lines.getFirst(), job);
		final String feature = receipt.opening().relation() + "!" + AcademyKnowledge.MP_DEBIT;
		final Double actual = AcademyAdaptivePlanner.componentValues(objective, receipt).get(feature);
		require(actual != null && actual < 0 && !AcademyOwnerMp072.archivedParity(objective, receipt)
			&& candidate.proof(objective, receipt, feature, actual).isEmpty(), "partial or divergent historic debit kept open");
		System.out.printf(Locale.ROOT, "ACADEMY_072_OWNER_MP_REFUSAL rank=%d:%d projected=%.0f paid=%.0f%n",
			objective.first(), objective.firstRank(), receipt.metrics().get("primitiveStockCastMp"), -actual);
	}

	private static void probe(Objective driver, Recipe fixture, AcademyStockDebit071.Rules legacy, AcademyStockDebit071.Rules candidate,
		int attempts) throws Exception
	{
		final var discovery = planner(driver, fixture, candidate);
		final Job first = discovery.next(0, 1).getFirst();
		final var initial = AcademyScenario066.runBootstrapped(first.recipe(), driver, 0, AcademyKnowledge.empty(), () -> false);
		final String feature = AcademyOwnerMp072.component(driver, initial);
		require(!feature.isEmpty(), "first real owner cast has two-phase proof " + initial.outcome() + " " + driver.id());
		discovery.accept(first, initial, pin(first, initial));
		final var subject = AcademyObjectivePlan.decode(AcademyAdaptivePlanner.discoveredComponent(driver, feature));
		final var discovered = AcademyProgram070.mergeTrial(null, subject.id(), discovery.checkpoint().get(subject.id()), Map.of(), Set.of());
		require(discovered.state().equals("STOCK_EXACT") && discovery.witnesses().isEmpty(),
			"discovery closes only the mechanic with real attestation");
		final var control = planner(subject, fixture, legacy);
		final var modeled = planner(subject, fixture, candidate);
		long baseWall = 0, candidateWall = 0;
		int modelJobs = 0;
		for (int i = 0; i < attempts; i++)
		{
			final Job job = control.next(i, 1).getFirst();
			require(job.phase() == Phase.FIT && !job.recipe().holdout(), "independent later gates remain outside the benchmark");
			final long start = System.nanoTime();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), subject, 0, AcademyKnowledge.empty(), () -> false);
			final long elapsed = System.nanoTime() - start;
			baseWall += elapsed;
			final Double paid = AcademyAdaptivePlanner.componentValues(subject, result).get(feature);
			require(paid != null && !candidate.proof(subject, result, feature, paid).isEmpty()
				&& candidate.proof(subject, result, feature, paid - 1).isEmpty(), "matching native writes admit only the actual amount");
			final String receiptPin = pin(job, result);
			if (modeled.hasOpen())
			{
				require(modeled.next(i, 1).getFirst().encode().equals(job.encode()), "common first native request");
				modeled.accept(job, result, receiptPin);
				modelJobs++;
				candidateWall += elapsed;
			}
			control.accept(job, result, receiptPin);
		}
		final var state = AcademyProgram070.mergeTrial(null, subject.id(), modeled.checkpoint().get(subject.id()), Map.of(), Set.of());
		final Phase following = control.checkpoint().get(subject.id()).phase();
		require(modelJobs == 1 && !modeled.hasOpen() && state.state().equals("STOCK_EXACT") && modeled.witnesses().isEmpty()
			&& following == (attempts == 24 ? Phase.QUALIFICATION : Phase.FIT)
			&& !control.checkpoint().get(subject.id()).terminal(), "closed exact component and unweakened native controls");
		System.out.printf(Locale.ROOT, "ACADEMY_072_OWNER_MP_BENCH driver=%s start=%.0f impact=%.0f nativeFIT=%d modelFIT=%d "
			+ "nativeMs=%.2f modelMs=%.2f nativeNext=%s verifiedRows=0%n", driver.id(),
			initial.metrics().get(AcademyOwnerMp072.START), initial.metrics().get(AcademyOwnerMp072.IMPACT),
			attempts, modelJobs, baseWall / 1e6, candidateWall / 1e6, following);
	}

	private static AcademyAdaptivePlanner planner(Objective objective, Recipe fixture, AcademyStockDebit071.Rules rules) throws java.io.IOException
	{
		final var subjects = java.util.List.of(objective.id());
		final var limits = new Limits(100, 1, Math.max(12, fixture.durationSeconds()), 300, 32, 512, 4, 7, java.util.List.of("coliseum", "giran"),
			java.util.List.of(fixture.setup().encounter()), subjects, true, true, true);
		final var planner = new AcademyAdaptivePlanner(limits, subjects, null, Set.of(), Map.of(objective.fixturePin(), fixture));
		planner.bindExactDebit(rules);
		planner.restore(Map.of(), PhantomCombatScenarioGenerator.digest(AcademyOwnerMp072.SCHEMA), "-");
		return planner;
	}

	private static String pin(Job job, AcademyCampaign.Result result)
	{
		return PhantomCombatScenarioGenerator.digest(AcademyCampaignWorker.encode(PhantomCombatScenarioGenerator.digest(AcademyOwnerMp072.SCHEMA), job, result));
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }

	private AcademyOwnerMpChecks() { }
}
