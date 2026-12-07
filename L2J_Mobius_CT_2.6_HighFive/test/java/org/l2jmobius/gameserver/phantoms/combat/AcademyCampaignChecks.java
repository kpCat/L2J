package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Deterministic learner and cold publication checks in the caller's owned academy scratch. */
public final class AcademyCampaignChecks
{
	public static void main(String[] args) throws Exception
	{
		final Path root = AcademyCampaign.owned(Path.of(args[0]));
		if (args.length == 2 && args[1].equals("curriculum"))
		{
			checkCurriculum();
			return;
		}
		final Path stage = Files.createDirectory(root.resolve("reader-negative"));
		try { AcademyCampaign.owned(stage); throw new AssertionError("unmarked foreign campaign root admitted"); }
		catch (IOException expected) { /* The worker must remain inside the precisely identified owner run. */ }
		interruptedEpisode(stage);
		final String context = "PVE/READY/W:SWORD:NONE:NONE:FRONT:NPC:T0";
		final var lesson = new AcademyCampaign.Action("BASIC", context, 75, 100);
		final var result = new AcademyCampaign.Result("WIN", List.of(lesson), 1, 0, 500);
		final var job = new AcademyCampaignPlan(AcademyCampaignPlan.Limits.parse(new String[0], 0)).next(0, 1).getFirst();
		final String candidatePin = "a".repeat(64);
		final String duplicate = AcademyCampaignWorker.encode(candidatePin, job,
			new AcademyCampaign.Result("WIN", List.of(lesson, lesson), 1, 0, 500));
		try { AcademyCampaignWorker.decode(duplicate, candidatePin, job); throw new AssertionError("duplicate action accepted"); }
		catch (IOException expected) { if (!"ACADEMY_DUPLICATE_ACTION".equals(expected.getMessage())) { throw expected; } }
		final var evidence = new AcademyCampaignLearning();
		evidence.observe(0, false, false, result);
		evidence.observe(0, false, true, result);
		if (!evidence.rows().isEmpty()) { throw new AssertionError("same recipe cannot masquerade as an independent holdout"); }
		for (int i = 1; i <= 4; i++) { evidence.observe(i, i >= 3, false, result); }
		final String stockPin = "c".repeat(64);
		final Path file = evidence.publish(stage, "a".repeat(64), "b".repeat(64), stockPin);
		final var model = AcademyKnowledge.load(file, stockPin);
		if (!(model.factor("BASIC", context) < 1) || model.factor("BASIC", context.replace(":SWORD:", ":BOW:")) != 1)
		{ throw new AssertionError("supported residual must respect the native weapon family"); }
		try { AcademyKnowledge.load(file, "d".repeat(64)); throw new AssertionError("foreign stock accepted"); }
		catch (IOException expected) { /* Stock changed independently of the server JAR. */ }
		Files.writeString(file, Files.readString(file).replace("BASIC", "AGGRO"));
		try { AcademyKnowledge.load(file, stockPin); }
		catch (IOException expected) { System.out.println("ACADEMY_LEARNER_COLD_REJECTION_OK"); return; }
		throw new AssertionError("corrupt generation passed its content pin");
	}

	private static void checkCurriculum()
	{
		final var limits = new AcademyCampaignPlan.Limits(1620, 4, 12, 1800, 128, 1024, 162, 630063,
			List.of("coliseum", "giran"), List.of("ordinary", "budget", "good", "partial", "depleted", "form"));
		final var plan = new AcademyCampaignPlan(limits);
		final var result = new AcademyCampaign.Result("TIMEOUT", List.of(), 1, 1, 0);
		final var sizes = new java.util.HashSet<String>();
		final var contrasts = new java.util.HashSet<String>();
		final var classes = new java.util.HashSet<Integer>();
		final var classLevels = new java.util.HashSet<String>();
		final var levels = new java.util.HashSet<Integer>();
		final var trainingLevels = new java.util.HashSet<Integer>();
		final var qualificationLevels = new java.util.HashSet<Integer>();
		for (int selected = 0; selected < limits.episodes();)
		{
			final var jobs = plan.next(selected, 4);
			if (jobs.isEmpty()) { throw new AssertionError("Curriculum exhausted before the audit budget"); }
			for (var job : jobs)
			{
				final var r = job.recipe();
				final boolean pvp = r.npcCount() == 0;
				if (pvp) { sizes.add(r.leftClasses().length + "x" + r.rightClasses().length); }
				contrasts.add(pvp + "/" + r.arena() + "/" + r.loadout());
				levels.add(r.level());
				(r.holdout() ? qualificationLevels : trainingLevels).add(r.level());
				for (int id : java.util.stream.IntStream.concat(java.util.Arrays.stream(r.leftClasses()),
					java.util.Arrays.stream(r.rightClasses())).toArray())
				{
					final var clazz = org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.getPlayerClass(id);
					if (clazz == null || r.level() < org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService.minimumProfessionLevel(clazz.level()))
					{ throw new AssertionError("Illegal class and level: " + id + "/" + r.level()); }
					classes.add(id);
					classLevels.add(id + "/" + r.level());
				}
				plan.accept(job, result);
				selected++;
			}
		}
		System.out.printf("ACADEMY_CURRICULUM_PLAN pvpSizes=%d modeArenaLoadouts=%d classes=%d classLevels=%d levels=%d%n",
			sizes.size(), contrasts.size(), classes.size(), classLevels.size(), levels.size());
		if (sizes.size() != 81 || contrasts.size() != 24 || classes.size() != 103
			|| trainingLevels.isEmpty() || qualificationLevels.isEmpty() || !java.util.Collections.disjoint(trainingLevels, qualificationLevels))
		{ throw new AssertionError("Missing coverage or overlap between fit and qualification levels"); }
	}

	private static void interruptedEpisode(Path stage) throws Exception
	{
		final String pin = "a".repeat(64);
		final var limits = AcademyCampaignPlan.Limits.parse(new String[0], 0);
		final var plan = new AcademyCampaignPlan(limits);
		final var job = plan.next(0, 1).getFirst();
		Files.createDirectory(stage.resolve("jobs"));
		final Path lane = Files.createDirectory(AcademyCampaignWorker.jobDir(stage, job.index()));
		Files.writeString(lane.resolve("request.tsv"), pin + "\n" + job.encode() + "\n");
		Files.writeString(lane.resolve("claim.tsv"), java.util.UUID.randomUUID() + "\t1\t1000\n");
		final String outcome = AcademyCampaignWorker.obtain(stage, null, pin, "", job);
		if (!AcademyCampaignWorker.decode(outcome, pin, job).outcome().equals("ABORTED_OWNER_LOST")
			|| !outcome.equals(AcademyCampaignWorker.obtain(stage, null, pin, "", job))) { throw new AssertionError("abandoned claim was replayed"); }
		final var ledger = new CombatTrainingCourseLedger(stage, pin, limits.episodes(), true);
		final String frame = job.encode() + "\n" + PhantomCombatScenarioGenerator.digest(outcome) + "\n";
		ledger.save(frame);
		final var reopened = new CombatTrainingCourseLedger(stage, pin, limits.episodes(), false);
		AcademyCampaignWorker.verifyFrontier(stage, pin, reopened.active());
		reopened.commit();
		final var closed = new CombatTrainingCourseLedger(stage, pin, limits.episodes(), false);
		if (closed.cursor() != 1 || closed.active() != null || !closed.closed().equals(List.of(frame))) { throw new AssertionError("checkpoint dedup"); }
	}
}
