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
		if (args.length == 1 && args[0].equals("adaptive066"))
		{
			AcademyAdaptiveChecks.main(new String[0]);
			return;
		}
		if (args.length == 1 && args[0].equals("objectives"))
		{
			checkObjectiveAllocation();
			checkFrozenObjective();
			checkStockEquivalence();
			checkExplicitRankAndSingleAllocation();
			checkChoiceCanQualifyWhenScalarUnsupported();
			checkQuarantinedWorkerCarriesNoEvidence();
			return;
		}
		final Path root = AcademyCampaign.owned(Path.of(args[0]));
		if (args.length == 2 && args[1].equals("curriculum"))
		{
			checkCurriculum();
			return;
		}
		if (args.length == 2 && args[1].equals("durable"))
		{
			checkDurableStorage(root);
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

	private static void checkObjectiveAllocation()
	{
		final String[] inputs = { "128", "4", "12", "2700", "128", "1024", "2", "640064",
			"coliseum,giran", "good", "objectives", "heal" };
		final var limits = AcademyCampaignPlan.Limits.parse(inputs, 0);
		final var plan = new AcademyCampaignPlan(limits);
		final var replay = new AcademyCampaignPlan(limits);
		final var refusal = new AcademyCampaign.Result("UNSUPPORTED_OBJECTIVE_LEGALITY", List.of(), 0, 0, 0);
		final var seeds = new java.util.HashSet<Long>();
		int cursor = 0;
		while (true)
		{
			final var wave = plan.next(cursor, 4);
			final var replayed = replay.next(cursor, 2);
			if (!wave.stream().map(AcademyCampaignPlan.Job::encode).toList().equals(
				replayed.stream().map(AcademyCampaignPlan.Job::encode).toList()))
			{ throw new AssertionError("the same evidence must produce the same independent matched block"); }
			if (wave.isEmpty()) { break; }
			if (wave.size() != 2 || !wave.getFirst().baseline() || wave.getLast().baseline()
				|| wave.getFirst().recipe().seed() != wave.getLast().recipe().seed()
				|| !seeds.add(wave.getFirst().recipe().seed()) || wave.getFirst().recipe().holdout())
			{ throw new AssertionError("failed fit must stay in fit and use a new seed for each matched block"); }
			for (var job : wave)
			{
				final var decoded = AcademyCampaignPlan.Job.decode(job.encode());
				plan.accept(job, refusal);
				replay.accept(decoded, refusal);
				cursor++;
			}
			if (cursor > 64) { throw new AssertionError("terminal refusal must stop within the per-objective budget"); }
		}
		if (cursor < 4 || plan.state(0).equals("RUNNING"))
		{ throw new AssertionError("refusal must reselect before terminating and stay terminal"); }
		System.out.println("ACADEMY_OBJECTIVE_ALLOCATION_OK attempts=" + seeds.size());
	}

	private static void checkFrozenObjective()
	{
		final String relation = "H|1011:6:NONE|1015:3:NONE|BLUNT:NONE|ALLY|0:3|T0";
		final var limits = new AcademyCampaignPlan.Limits(64, 2, 12, 2700, 128, 1024, 2, 640064,
			List.of("coliseum", "giran"), List.of("good"), List.of("heal"));
		final var plan = new AcademyCampaignPlan(limits);
		final var seeds = new java.util.HashSet<Long>();
		int cursor = 0;
		List<String> frozen = null;
		while (true)
		{
			final var jobs = plan.next(cursor, 2);
			if (jobs.isEmpty()) { break; }
			final var phase = jobs.getFirst().phase();
			if (!seeds.add(jobs.getFirst().recipe().seed())) { throw new AssertionError("partition reused an episode family"); }
			if (phase.blind() && frozen == null)
			{
				if (cursor != 32) { throw new AssertionError("fit and qualification each require eight matched blocks"); }
				frozen = plan.objectives().rows(0).stream().sorted().toList();
				if (frozen.size() != 2 || frozen.stream().noneMatch(row -> row.equals("CHOICE\t" + relation + "\t1\t8\t8")))
				{ throw new AssertionError("independent evidence did not qualify both products: " + frozen); }
				if (!plan.objectives().rows().isEmpty())
				{ throw new AssertionError("qualification alone leaked a provisional row into publication"); }
			}
			for (var job : jobs)
			{
				final boolean blind = phase.blind();
				final boolean first = job.baseline() && phase != AcademyObjectivePlan.Phase.BLIND_CHOICE;
				final int skill = first ? 1011 : 1015;
				final String context = "PVE/READY/H:" + skill + (first ? ":6" : ":3") + ":ONE:BLUNT:NONE:NONE:MAGE:ALLY:T0";
				final var action = new AcademyCampaign.Action("HEAL", context, blind ? 10 : 120, 100, 1, 2, skill, 12, 500,
					false, "exact-native-heal-write", true, 1, 1, 0, 0, 0);
				final boolean interrupted = !blind && !job.baseline() && job.round() == 0;
				final var result = new AcademyCampaign.Result("TIMEOUT", interrupted ? List.of() : List.of(action), 2, 1, 6000,
					java.util.Map.of("lessonPatientVitality", job.baseline() ? .2 : .7, "lessonOpeningNeed", 1000d),
					new AcademyCampaign.Opening(relation, "a".repeat(64), skill, interrupted ? -1 : 0,
						phase == AcademyObjectivePlan.Phase.BLIND_CHOICE, phase == AcademyObjectivePlan.Phase.BLIND_EFFECT));
				plan.accept(job, result);
				cursor++;
			}
		}
		if (frozen == null || !frozen.equals(plan.objectives().rows()) || cursor != 38 || !plan.state(0).equals("BLIND_VERIFIED"))
		{ throw new AssertionError("blind fed back into a qualified product or repeated a terminal objective"); }
		System.out.println("ACADEMY_OBJECTIVE_BLIND_ISOLATION_OK");
	}

	private static void checkStockEquivalence()
	{
		final var action = new AcademyCampaign.Action("BASIC", "PVE/READY/W:SWORD:NONE:NONE:FRONT:NPC:T0", 100, 100);
		final var learner = new AcademyCampaignLearning();
		for (int i = 0; i < 205; i++)
		{
			learner.observeEffect(i, false, action);
			learner.observeEffect(i + 256, true, action);
		}
		if (!learner.rows().isEmpty()) { throw new AssertionError("underpowered stock equivalence"); }
		learner.observeEffect(205, false, action);
		learner.observeEffect(461, true, action);
		if (learner.rows().size() != 1 || !learner.rows().getFirst().endsWith("\t1.0\t206\t206"))
		{ throw new AssertionError("independently supported stock equivalence was withheld"); }
		System.out.println("ACADEMY_OBJECTIVE_STOCK_BOUND_OK");
	}

	private static void checkExplicitRankAndSingleAllocation()
	{
		final String[] args = { "40", "4", "12", "2700", "128", "1024", "2", "650065", "coliseum,giran", "good",
			"curriculum", "b_0_1_3_0_0_0_0_22_sword,p_92_85_85_19_37_0_0_220_bow" };
		final var limits = AcademyCampaignPlan.Limits.parse(args, 0);
		final var plan = new AcademyCampaignPlan(limits);
		final var objective = AcademyObjectivePlan.objective(limits, 1);
		final var jobs = plan.next(0, 4);
		if (!limits.encode().equals(AcademyCampaignPlan.Limits.parse(limits.encode().split("\t"), 0).encode())
			|| objective.first() != 0 || objective.second() != 19 || objective.secondRank() != 37
			|| jobs.stream().filter(job -> job.stratum() == 0).count() != 1
			|| jobs.stream().filter(job -> job.stratum() == 1 && job.recipe().level() == 85).count() != 2)
		{ throw new AssertionError("the frozen rank and paired/single job budget must survive manifest parsing"); }
		System.out.println("ACADEMY_CURRICULUM_RANK_SINGLE_OK");
	}

	private static void checkDurableStorage(Path root) throws IOException
	{
		final Path fixture = Files.createDirectory(root.resolve("durable-storage-check"));
		final Path worker = Files.createDirectories(fixture.resolve(AcademyCourseStorage.TASK).resolve("worker"));
		final Path repo = Files.createDirectory(fixture.resolve("repo"));
		Files.createFile(repo.resolve(".git"));
		final Path course = Files.createDirectories(repo.resolve("L2J_Mobius_CT_2.6_HighFive/dist/learned/combat-academy/courses/065-worker"));
		final Path marker = course.resolve(".codex-owned.json");
		final String binding = "{\"project\":\"PhantomWorld\",\"task\":\"" + AcademyCourseStorage.TASK
			+ "\",\"run\":\"065-worker\",\"absolute_root\":\"" + course.toString().replace("\\", "\\\\")
			+ "\",\"worker_root\":\"" + worker.toString().replace("\\", "\\\\") + "\"}";
		Files.writeString(marker, binding.replace("065-worker", "065-foreign"));
		try { AcademyCourseStorage.validate(worker, course); throw new AssertionError("foreign durable owner accepted"); }
		catch (IOException expected) { if (!expected.getMessage().equals("ACADEMY_DURABLE_OWNER_run")) { throw expected; } }
		Files.writeString(marker, binding);
		final var durable = new AcademyCourseStorage(AcademyCourseStorage.validate(worker, course), true);
		final Path sentinel = Files.writeString(fixture.resolve("synthetic-protected.tsv"), "unchanged\n");
		Files.createLink(course.resolve("status.tsv.new"), sentinel);
		AcademyCourseStorage.atomicWrite(course.resolve("status.tsv"), "committed\n", 64, true);
		if (!Files.readString(sentinel).equals("unchanged\n")) { throw new AssertionError("stable staging name overwrote a foreign inode"); }
		AcademyCourseStorage.seal(durable.result(0), "synthetic receipt\n", 64);
		try { AcademyCourseStorage.seal(durable.result(0), "conflicting receipt\n", 64); throw new AssertionError("conflicting durable receipt accepted"); }
		catch (IOException expected) { if (!expected.getMessage().startsWith("ACADEMY_DURABLE_CONFLICT")) { throw expected; } }
		final String pin = "a".repeat(64);
		final var ledger = new CombatTrainingCourseLedger(course, pin, 1, true, true);
		ledger.save("synthetic committed fixture\n");
		ledger.commit();
		ledger.finish("COURSE_CONVERGED");
		final var restored = new CombatTrainingCourseLedger(course, pin, 1, false, true);
		if (restored.cursor() != 1 || !restored.proof().equals(ledger.proof()) || Files.exists(worker.resolve("result.tsv")))
		{ throw new AssertionError("durable checkpoint should reopen independently of worker files"); }
		System.out.println("ACADEMY_DURABLE_OWNER_AND_REOPEN_OK");
	}

	private static void checkChoiceCanQualifyWhenScalarUnsupported()
	{
		final String[] args = { "68", "2", "12", "2700", "128", "1024", "1", "650065", "coliseum,giran", "good",
			"curriculum", "p_4_20_39_56_9_0_0_220_bow" };
		final var plan = new AcademyCampaignPlan(AcademyCampaignPlan.Limits.parse(args, 0));
		final String key = "O|0:0:NONE|56:9:SS|BOW:D|FRONT|3:3|T0";
		for (int start = 0; start < 16; start += 2)
		{
			for (var job : plan.next(start, 2))
			{
				final int skill = job.baseline() ? 0 : 56;
				final String mechanic = job.baseline() ? "BASIC" : "P_DAMAGE";
				final var action = new AcademyCampaign.Action(mechanic, "PVE/UNMODELED:T0", 30, 0, 1, 2, skill, 0, 500,
					false, job.baseline() ? "native-attack" : "native-cast-pool-write", true, 1, 1, 30, 0, 30);
				plan.accept(job, new AcademyCampaign.Result("TIMEOUT", List.of(action), 1, 1, 1700,
					java.util.Map.of("leftVitalityFraction", job.baseline() ? .2 : .9),
					new AcademyCampaign.Opening(key, "a".repeat(64), skill, 0, false, false)));
			}
		}
		if (plan.next(16, 2).getFirst().phase() != AcademyObjectivePlan.Phase.QUALIFICATION || !plan.objectives().rows().isEmpty())
		{ throw new AssertionError("eight settled choices should advance without a scalar forecast for the same opening"); }
		System.out.println("ACADEMY_CURRICULUM_INDEPENDENT_CHOICE_OK");
	}

	private static void checkQuarantinedWorkerCarriesNoEvidence() throws IOException
	{
		final var job = new AcademyCampaignPlan(AcademyCampaignPlan.Limits.parse(new String[0], 0)).next(0, 1).getFirst();
		final String pin = "a".repeat(64);
		final String outcome = "ABORTED_NATIVE_CLEANUP";
		final var isolated = new AcademyCampaign.Result(outcome, List.of(), 0, 0, 0);
		if (!AcademyCampaignWorker.decode(AcademyCampaignWorker.encode(pin, job, isolated), pin, job).equals(isolated))
		{ throw new AssertionError("cleanup disposition did not survive the receipt codec"); }
		final var action = new AcademyCampaign.Action("BASIC", "PVE/UNMODELED:T0", 1, 0);
		try { new AcademyCampaign.Result(outcome, List.of(action), 0, 0, 0); }
		catch (IllegalArgumentException expected) { System.out.println("ACADEMY_QUARANTINE_WITHOUT_EVIDENCE_OK"); return; }
		throw new AssertionError("quarantined worker evidence was admitted");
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
