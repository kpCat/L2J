package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Replays two status refusals and one admitted FIT control, without generating calibration evidence. */
public final class AcademyStatusAdmission072Checks
{
	private record Trial(int attempt, Objective objective, long seed, String prior) { }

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
		require(args.length == 7 && Boolean.getBoolean("phantom.academy.standalone") && Boolean.getBoolean("phantom.academy.basicAudit"),
			"<owned run> <geo> <programme> <plan> <plan SHA> <FIT transcript> <transcript SHA>");
		DatabaseFactory.disableForProcess();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path geo = AcademyCampaign.plain(Path.of(args[1])), stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root), "isolated stock and geo");
		final var plan = AcademyBasicCalibration072.readPlan(Path.of(args[3]), args[4]);
		require(plan.joint() && !plan.prepared() && plan.fields().contains(String.join("\t", "nativeEnvironment",
			AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true), AcademyOrdinaryGeometry.fingerprint(geo))),
			"same stock and exact native environment");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final Path transcript = AcademyCampaign.plain(Path.of(args[5]));
		final var prior = AcademyBasicCalibration072.readEvidence(plan, transcript, args[6]);
		require(prior.phasesPassed() == 0 && prior.attempts() == 64, "archived unsuccessful FIT only");
		final String sealedRows = PhantomCombatTrainingCampaign.read(transcript, 256 * 1024);
		require(PhantomCombatScenarioGenerator.digest(sealedRows).equals(args[6]), "same archived rows as the validated receipt");
		final var attempts = Set.of("4", "7", "64");
		final var trials = new LinkedHashMap<String, Trial>();
		for (String line : sealedRows.lines().toList())
		{
			final String[] row = line.split("\t", -1);
			if (!line.startsWith("native\tFIT\t") || !attempts.contains(row[2])) { continue; }
			final int attempt = Integer.parseInt(row[2]);
			final String outcome = attempt == 64 ? "MEASURED" : "UNSUPPORTED_EXACT_STATUS_NOT_APPLIED";
			require(attempt == 64 ? row.length == 18 : row[6].equals(outcome), "archived counterexample and control");
			trials.put(row[3], new Trial(attempt, AcademyObjectivePlan.decode(row[3]), Long.parseLong(row[5]), outcome));
		}
		final Map<String, Recipe> recipes = new LinkedHashMap<>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[2]), objective -> trials.containsKey(objective.id()),
			(objective, recipe) ->
			{
				if (!trials.containsKey(objective.id())) { return; }
				require(recipe != null && !recipe.holdout() && objective.matchesFixture(recipe), "exact original FIT fixture");
				recipes.put(objective.id(), recipe);
			});
		require(trials.size() == 3 && recipes.keySet().equals(trials.keySet()) && accepted.index().equals(plan.index()), "exact FIT inputs");
		final var world = AcademyActors.idleBaseline();
		for (var trial : trials.values())
		{
			final var base = recipes.get(trial.objective().id());
			final var recipe = Job.schedule(base, trial.seed(), base.durationSeconds(), false, false);
			final AcademyCampaign.Result result;
			try (var audit = AcademyImpact.requestBasicAudit())
			{ result = AcademyScenario066.runBootstrapped(recipe, trial.objective(), 0, null, () -> false); }
			final boolean nativeFrame = result.metrics().containsKey("basicAuditVersion");
			System.out.printf("ACADEMY_STATUS_ADMISSION attempt=%d prior=%s observed=%s nativeFrame=%s elapsedMs=%d%n",
				trial.attempt(), trial.prior(), result.outcome(), nativeFrame, result.elapsedMillis());
			if (trial.attempt() == 64) { require(result.outcome().equals("MEASURED") && nativeFrame, "admitted native control"); }
			AcademyActors.requireIdle(world);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }
	private AcademyStatusAdmission072Checks() { }
}
