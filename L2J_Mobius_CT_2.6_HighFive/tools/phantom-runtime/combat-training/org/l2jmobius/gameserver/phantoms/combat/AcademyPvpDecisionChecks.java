package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Isolated FIT-only PvP admission checks. Reservations remain unopened even after a good FIT result. */
public final class AcademyPvpDecisionChecks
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
		require(args.length >= 8 && args.length <= 11 && Boolean.getBoolean("phantom.academy.standalone"),
			"<run> <engine SHA> <stock SHA> <programme> <accepted index SHA> <geo> <PvP plan SHA> <one to four layouts>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(Path.of(args[5]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& AcademyKnowledge.enginePin().equals(args[1]) && AcademyKnowledge.stockPin(stock, true).equals(args[2]), "input pins");
		final var requested = Set.of(Arrays.copyOfRange(args, 7, args.length));
		require(requested.stream().allMatch(s -> s.matches("[1-9]x[1-9]")), "directed layout");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final var plan = AcademyPvpDecisionPlan.compile(Path.of(args[3]), args[1], args[2]);
		require(plan.index().equals(args[4]) && AcademyPvpDecisionPlan.pin(plan).equals(args[6]), "frozen plan");
		final var fit = plan.layouts().values().stream().flatMap(java.util.List::stream)
			.filter(t -> t.stage() == AcademyPvpDecisionPlan.Stage.FIT && requested.contains(t.layout())).toList();
		require(fit.size() == requested.size(), "scheduled FIT fixtures");
		int settled = 0;
		for (var trial : fit)
		{
			final var objective = trial.objective();
			final var fixture = Job.schedule(trial.fixture(), trial.seed(0), AcademyPvpDecisionPlan.SECONDS, false, false);
			final var first = AcademyTacticalModelChecks.arm(objective, fixture, true);
			final var second = AcademyTacticalModelChecks.arm(objective, fixture, false);
			final var predicted = AcademyTacticalProjection.evaluate(objective, first.input());
			final var a = first.nativeResult().opening();
			final var b = second.nativeResult().opening();
			final String refusalA = AcademyAdaptivePlanner.firstArmRefusal(objective, true, first.nativeResult());
			final String refusalB = AcademyAdaptivePlanner.firstArmRefusal(objective, false, second.nativeResult());
			final boolean matched = refusalA.isEmpty() && refusalB.isEmpty() && a.initial().equals(b.initial()) && a.relation().equals(b.relation());
			final double nativeDelta = matched ? AcademyAdaptivePlanner.utility(objective, second.nativeResult())
				- AcademyAdaptivePlanner.utility(objective, first.nativeResult()) : Double.NaN;
			if (matched) { settled++; }
			System.out.printf(Locale.ROOT,
				"ACADEMY_072_PVP_FIT layout=%s product=%s outcomes=%s/%s admitted=%s/%s matched=%s refusals=%s/%s "
					+ "model=%s nominalDelta=%.5f nativeDelta=%.5f pressure=%s wallMs=%.2f objective=%s%n",
				trial.layout(), objective.product(), first.nativeResult().outcome(), second.nativeResult().outcome(),
				a != null && a.receiptIndex() >= 0, b != null && b.receiptIndex() >= 0, matched, refusalA, refusalB,
				predicted.status(), predicted.difference(), nativeDelta, predicted.pressure() == null ? "-" : predicted.pressure().status().name(),
				(first.wallNanos() + second.wallNanos()) / 1_000_000d, objective.id());
		}
		AcademyActors.requireIdle(world);
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf("ACADEMY_072_PVP_PROBE requestedPairs=%d settledPairs=%d qualificationEpisodes=0 blindEpisodes=0 verifiedRows=0%n",
			requested.size(), settled);
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }

	private AcademyPvpDecisionChecks() { }
}
