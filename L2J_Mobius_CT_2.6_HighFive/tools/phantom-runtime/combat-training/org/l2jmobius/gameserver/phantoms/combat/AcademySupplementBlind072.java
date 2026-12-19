package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.nio.file.Files;
import java.nio.file.Path;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Paired regression from an already closed loss. One process per arm, no planner, course receipt or promotion. */
public final class AcademySupplementBlind072
{
	public static void main(String[] args) throws Exception
	{
		try
		{
			final boolean stock = args[0].equals("stock");
			require(stock || args[0].equals("frozen"), "diagnostic arm");
			final Path output = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path course = AcademyCampaign.plain(Path.of(args[2]));
			final Path old = AcademyCampaign.plain(course.resolve("receipts/" + (stock ? "00352" : "00353") + ".tsv"));
			require(digest(old).equals(stock ? "65f4abf7ec88dbdac1a3c4ae01dbb4dd1ab730951af2e90d320654575b32de4f"
				: "99853a2f5b5b27ac6de5efc01459ec109ee192be7ef00edf7c584e0d029571c9"), "original arm");
			final var lines = Files.readAllLines(old);
			final var job = Job.decode(lines.get(1));
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(job.baseline() == stock && job.phase() == AcademyObjectivePlan.Phase.BLIND_CHOICE, "paired blind choice");
			AcademyActors.bootstrap(Path.of(".").toRealPath(), Path.of(System.getProperty("phantom.academy.geo")));
			AcademyKnowledge knowledge = null;
			if (!stock)
			{
				final var source = AcademyCampaign.plain(course.resolve("blind-evidence/00353.academy"));
				final String pin = digest(source);
				require(pin.equals("157691e0148c0b3456982ad745b2b823cef1f156464312f41df1bb6242ab9635"), "unaltered frozen row");
				final var copy = output.resolve(pin + ".academy");
				AcademyCourseStorage.seal(copy, Files.readString(source), AcademyKnowledge.CURRICULUM_MAX_BYTES);
				knowledge = AcademyCampaignWorker.loadWorkerGeneration(copy, AcademyKnowledge.stockPin(Path.of("."), true), true);
			}
			final var result = AcademyNativeEpisode.runBootstrapped(job.recipe(), stock, knowledge, () -> false, objective, null);
			StockCombatTrainingCapture.requireDatabaseFree();
			final var opening = result.opening();
			System.out.println("DIAGNOSTIC_ONLY " + args[0] + " " + result.outcome() + " " + opening
				+ " trajectory=" + AcademyAdaptivePlanner.trajectory(objective, result) + " applied=" + result.metrics().get("trajectoryApplied"));
			final String body = AcademyCampaignWorker.encode(lines.getFirst(), job, result);
			AcademyCourseStorage.seal(output.resolve("diagnostic-" + args[0] + "-" + PhantomCombatScenarioGenerator.digest(body) + ".tsv"),
				body, 1024 * 1024);
			final var original = lines.get(3).split("\t");
			require(opening != null && opening.relation().equals(original[1]) && opening.initial().equals(original[2])
				&& opening.compared() != stock && opening.skillId() == (stock ? objective.first() : objective.second())
				&& (stock || result.metrics().getOrDefault("trajectoryApplied", 0d) == 1
				&& AcademyAdaptivePlanner.trajectory(objective, result)), "actual policy use and independent response");
		}
		finally { ThreadPool.shutdown(); }
	}
}
