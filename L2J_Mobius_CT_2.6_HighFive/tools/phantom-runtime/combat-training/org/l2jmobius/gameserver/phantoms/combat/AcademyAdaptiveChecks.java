package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

/** Private fixed-input validation of partitioning and decisions. These checks never publish a generation. */
public final class AcademyAdaptiveChecks
{
	public static void main(String[] args) throws java.io.IOException
	{
		if (args.length == 4 && args[0].equals("group-lineage"))
		{
			final var program = AcademyCampaign.plain(java.nio.file.Path.of(args[1]));
			final var release = AcademyReleaseLineage.readRelease(program.resolve("records"), args[2]);
			final var origin = AcademyReleaseAdmission.planOrigin(program, release);
			final var lane = AcademyInitialNativeLane072.approved(program, origin.plan(), origin.boundary().index()).groupPass(program);
			final var catalogue = AcademyProgram070.catalogueInputs(AcademyCampaign.plain(java.nio.file.Path.of(args[3])));
			if (!AcademyReleaseAdmission.groupRelease(release) || !catalogue.groupPass()
				|| !catalogue.pin().equals(java.nio.file.Path.of(args[3]).getFileName().toString()))
			{ throw new AssertionError("Expected the pinned group catalogue"); }
			final var courses = AcademyCampaign.plain(program.getParent().getParent().resolve("courses"));
			final String raw = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(program.resolve("index.tsv")), 1024 * 1024);
			final var tip = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(raw));
			final long edges = AcademyIndexLineage.verify(program, AcademyGroupPass072.INDEX, tip,
				edge -> AcademyProgram070.verifyReleaseRollover(program, courses, edge));
			AcademyProgram070.verifyGroupPass(program, lane.group());
			if (edges != tip.last() - 19) { throw new AssertionError("Group ancestry"); }
			System.out.println("ACADEMY_GROUP_LINEAGE_OK origin=" + origin.ordinal() + " last=" + tip.last() + " edges=" + edges);
			return;
		}
		if (args.length == 4 && args[0].equals("worker-generation"))
		{
			checkWorkerGeneration(java.nio.file.Path.of(args[1]), java.nio.file.Path.of(args[2]), args[3]);
			return;
		}
		checkAdaptiveProducts();
		checkAdaptiveComponent();
		checkLateFitComponent();
		checkSecondaryRecipients();
		checkResolvedProbability();
		checkAdaptiveFrontier();
		checkContinuation();
		checkQualificationFutility();
		checkStageBounds();
		checkGuaranteedStockPolicyPrefix();
		checkDirectionalStockPolicy();
		checkFirstArmScreen();
		checkGroupWaves();
	}

	private static void checkWorkerGeneration(java.nio.file.Path accepted, java.nio.file.Path frozen, String stock) throws java.io.IOException
	{
		final var model = AcademyCampaignWorker.loadWorkerGeneration(accepted, stock, false);
		final var blind = AcademyCampaignWorker.loadWorkerGeneration(frozen, stock, true);
		final var components = new java.util.ArrayList<AcademyKnowledge.ComponentEstimate>();
		model.forEachComponent(components::add);
		final var rows = java.nio.file.Files.readAllLines(accepted);
		final long count = rows.stream().filter(row -> row.startsWith("COMPONENT\t")).count();
		final String key = java.nio.file.Files.readAllLines(frozen).get(1).split("\t")[1];
		if (count == 0 || count != components.size() || model.relation(key) == null || blind.relation(key) == null)
		{ throw new AssertionError("The worker lost a component or the shared group relation"); }
		for (int i = 0; i < 3; i++)
		{
			try { AcademyCampaignWorker.loadWorkerGeneration(i == 0 ? frozen : accepted, i == 2 ? "0".repeat(64) : stock, i == 1); }
			catch (java.io.IOException expected) { continue; }
			throw new AssertionError("Crossed generation roles or a wrong stock pin were accepted");
		}
		System.out.println("ACADEMY_WORKER_GENERATION_OK components=" + count + " group=true blind=true rejected=3");
	}

	private static void checkDirectionalStockPolicy() throws java.io.IOException
	{
		final int fit = AcademyAdaptivePlanner.STOCK_POLICY_FIT_WITNESSES;
		if (fit != 19 || AcademyAdaptivePlanner.stockPolicyFitReachable(java.util.Collections.nCopies(6, 0d)))
		{ throw new AssertionError("A two-direction FIT must be stricter and count non-supporting pairs"); }
		for (int direction : List.of(-1, 1))
		{
			final var thin = java.util.Collections.nCopies(fit - 1, direction * .1);
			final var frozen = java.util.Collections.nCopies(fit, direction * .1);
			if (AcademyAdaptivePlanner.stockPolicyFitDirection(thin) != 0 || !AcademyAdaptivePlanner.stockPolicyFitReachable(thin)
				|| AcademyAdaptivePlanner.stockPolicyFitDirection(frozen) != direction
				|| !AcademyAdaptivePlanner.stockPolicyGuaranteed(false, frozen.stream().map(value -> value * direction).toList())
				|| AcademyAdaptivePlanner.stockPolicyGuaranteed(true, frozen.stream().map(value -> -value * direction).toList()))
			{ throw new AssertionError("Insufficient FIT or a reversed held-out direction gained authority"); }
		}
		final String agenda = "policyAgenda\t" + AcademyInitialCurriculum072.POLICY_AGENDA;
		final String retain = "referenceArmPreference\t-\tprojectionPreference\t-\tcandidate\tRETAIN_STOCK_CONTROL";
		if (AcademyInitialCurriculumFit072.stockDirection(List.of(agenda, "stockDirection\t-1", retain)) != -1)
		{ throw new AssertionError("The stock control proof was not read as the frozen choice"); }
		try
		{
			AcademyInitialCurriculumFit072.stockDirection(List.of(agenda, "stockDirection\t1", retain));
			throw new AssertionError("A contradictory direction and outcome gained authority");
		}
		catch (java.io.IOException expected)
		{
			if (!expected.getMessage().contains("disposition")) { throw expected; }
		}
		System.out.println("ACADEMY_STOCK_DIRECTIONAL_POLICY_OK fitWitnesses=19 qualificationBlindWitnesses=18 fixtureOnly=true");
	}

	private static void checkGuaranteedStockPolicyPrefix()
	{
		final int sample = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.CHOICE) / 2;
		if (sample != 24 || AcademyAdaptivePlanner.STOCK_POLICY_POSITIVE_WITNESSES != 18)
		{ throw new AssertionError("Unexpected fixed policy gate"); }
		for (boolean blind : List.of(false, true))
		{
			for (int seen = 0; seen <= sample; seen++)
			{
				for (int positives = 0; positives <= seen; positives++)
				{
					final var prefix = new java.util.ArrayList<>(java.util.Collections.nCopies(positives, .1));
					prefix.addAll(java.util.Collections.nCopies(seen - positives, -.1));
					final boolean guarantee = AcademyAdaptivePlanner.stockPolicyGuaranteed(blind, prefix);
					final var worst = new java.util.ArrayList<>(prefix);
					worst.addAll(java.util.Collections.nCopies(sample - seen, -.1));
					if (guarantee != (blind ? AcademyAdaptivePlanner.policyBlindAccepts(worst) : AcademyAdaptivePlanner.preference(worst) == 1d))
					{ throw new AssertionError("Stock policy prefix changed the fixed-panel confidence"); }
				}
			}
		}
		System.out.println("ACADEMY_STOCK_POLICY_PREFIX_OK cases=650 observedWitnessesRequired=18 fixedPanelPairs=24");
	}

	static AcademyCampaign.Recipe sacrificeScene()
	{
		final var setup = AcademyScenarioSpec.decode("51:ordinary,50:partial,51:good,52:ordinary,53:budget,49:partial,50:good,51:ordinary,52:budget;;20237:47,20141:47,20273:47,20562:47;ordinary;");
		return new AcademyCampaign.Recipe("coliseum", new int[] { 18, 30, 14, 5, 16, 12, 9, 52, 2 }, new int[0],
			51, 4, 402998612596821856L, "ordinary", 12, false, 356397, setup);
	}

	private static void checkGroupWaves()
	{
		final var recipe = sacrificeScene();
		final String pin = AcademyCampaignPlan.Job.fixturePin(recipe);
		final String id = "gb_18_51_51_0_0_3_9_22_sword@o94^" + pin;
		final var limits = new AcademyCampaignPlan.Limits(192, 8, 12, 3000, 512, 1536, 1, 66,
			List.of("giran", "coliseum"), List.of("ordinary"), List.of(id), true, true, true);
		for (String scenario : List.of("PASS", "NO_DEBIT", "REVERSE", "BLIND_ABSTAIN"))
		{
			List<String> serial = null;
			for (int slots : List.of(1, 6, 8))
			{
				final var planner = new AcademyAdaptivePlanner(limits, List.of(id), null, java.util.Set.of(), java.util.Map.of(pin, recipe));
				planner.enableStageBounds();
				planner.enableFirstArmScreen();
				planner.enableGroupPairs();
				final var jobs = new java.util.ArrayList<String>();
				int waves = 0;
				while (jobs.size() < limits.episodes())
				{
					final var wave = planner.next(jobs.size(), slots);
					if (wave.isEmpty()) { break; }
					waves++;
					for (var job : wave)
					{
						if (job.phase() != wave.getFirst().phase() || !planner.state(0).equals("RUNNING"))
						{ throw new AssertionError("Group wave crossed a decision"); }
						jobs.add(job.encode());
						final boolean reverse = scenario.equals("REVERSE") && job.phase() == AcademyObjectivePlan.Phase.QUALIFICATION;
						final double utility = job.baseline() == reverse ? .9 : .1;
						final int skill = job.baseline() ? 0 : 3;
						final var opening = new AcademyCampaign.Opening("G@18:51:30:50:14:51:5:52:16:53:12:49:9:50:52:51:2:52:H3:69:3@FNPMGL:18:51:9|0:0:NONE|3:9:SS|SWORD:C|FRONT|3:3|T0",
							"a".repeat(64), skill, 0, job.phase().blind() && !job.baseline() && !scenario.equals("BLIND_ABSTAIN"), false);
						final var heal = new AcademyCampaign.Action("HEAL", "PVE/UNMODELED:T0", 1011.2, 0, 4, 1, 69, 0, 250,
							false, "exact-native-heal-write", true, 4, 4, 0, 0, 0);
						final var metrics = new java.util.HashMap<>(java.util.Map.of("leftVitalityFraction", utility,
							"rightVitalityFraction", 1 - utility, "lessonRemainingMp", utility, "trajectoryReceipt", 1d,
							"trajectoryRank", 3d, "trajectoryRoleTarget", 1d, "trajectoryRoleOwner", 4d, "trajectoryRoleEpoch", 4d,
							"trajectoryApplied", 1d));
						if (!scenario.equals("NO_DEBIT")) { metrics.put("trajectoryHealHpPaid", 1042d); }
						planner.accept(job, new AcademyCampaign.Result("TIMEOUT", List.of(fixtureAction(1, skill, 50), heal), 9, 4, 500, metrics, opening));
					}
				}
				final String expected = switch (scenario)
				{
					case "PASS" -> "BLIND_VERIFIED";
					case "REVERSE" -> "QUALIFICATION_FUTILE";
					case "BLIND_ABSTAIN" -> "NO_ELIGIBLE_BLIND_CHOICE";
					default -> "FIT_UNATTAINABLE";
				};
				if (!expected.equals(planner.state(0)) || serial != null && !serial.equals(jobs)
					|| scenario.equals("PASS") && (jobs.size() != 144 || waves != 144 / slots))
				{ throw new AssertionError(scenario + " " + planner.state(0) + " jobs=" + jobs.size() + " waves=" + waves); }
				serial = jobs;
			}
		}
		System.out.println("ACADEMY_GROUP_WAVES_OK fixtureOnly=true slots=1,6,8 jobs=144 decisions=4");
	}

	private static void checkFirstArmScreen()
	{
		final var setup = new AcademyScenarioSpec(List.of(new AcademyScenarioSpec.Actor(16, "ordinary")), List.of(),
			List.of(new AcademyScenarioSpec.Npc(20008, 14)));
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 11, "ordinary", 12, false, 11, setup);
		final String fixture = AcademyCampaignPlan.Job.fixturePin(recipe);
		final var fixtures = java.util.Map.of(fixture, recipe);
		final String id = "cb_0_16_16_0_0_3_1_22_sword@o11^" + fixture;
		final var limits = new AcademyCampaignPlan.Limits(128, 2, 12, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("ordinary"), List.of(id), true, true, true);
		final var invalid = new AcademyCampaign.Result("UNSUPPORTED_FIXTURE", List.of(), 0, 0, 0);
		List<String> controlPolicy = null;
		for (boolean enabled : List.of(false, true))
		{
			final var planner = new AcademyAdaptivePlanner(limits, List.of(id), null, java.util.Set.of(), fixtures);
			if (enabled) { planner.enableFirstArmScreen(); }
			int jobs = 0;
			final var blocks = new java.util.HashSet<Long>();
			while (jobs < limits.episodes())
			{
				final var wave = planner.next(jobs, 2);
				if (wave.isEmpty()) { throw new AssertionError("Lost a lawful paired comparison"); }
				if (wave.getFirst().phase().blind())
				{
					final var policy = planner.frozenRows(wave.getFirst());
					final var status = new StringBuilder();
					planner.status(status, false);
					if (!status.toString().contains("pairs/credited\t48\npairs/withTimeout\t48\n"))
					{ throw new AssertionError("Only credited pairs may contribute to timeout evidence"); }
					if (wave.size() != 2 || policy.isEmpty() || enabled && !policy.equals(controlPolicy)
						|| jobs != (enabled ? 100 : 104) || blocks.size() != 52
						|| !planner.rows().isEmpty() || !planner.witnesses().isEmpty())
					{ throw new AssertionError("Paired FIT, QUAL or BLIND contract changed: jobs=" + jobs + " blocks=" + blocks.size()); }
					controlPolicy = policy;
					break;
				}
				for (var job : wave)
				{
					final boolean first = blocks.add(job.recipe().seed());
					final int skill = job.baseline() ? 0 : 3;
					final double vitality = job.baseline() ? .1 : .9;
					final var opening = new AcademyCampaign.Opening("O|0:0:NONE|3:1:NONE|SWORD:NONE|FRONT|3:3|T0",
						"a".repeat(64), skill, 0, false, false);
					planner.accept(job, first && job.round() < 2 ? invalid
						: new AcademyCampaign.Result("TIMEOUT", List.of(fixtureAction(1, skill, 50)), 1, 1, 500,
							java.util.Map.of("leftVitalityFraction", vitality, "rightVitalityFraction", 1 - vitality), opening));
					jobs++;
				}
				if (!enabled && jobs == 2)
				{
					final var inherited = new AcademyAdaptivePlanner(limits, List.of(id), null, java.util.Set.of(), fixtures);
					inherited.enableFirstArmScreen();
					try { inherited.restore(planner.checkpoint(), "b".repeat(64), AcademyContinuation.EMPTY); }
					catch (java.io.IOException invalidCheckpoint) { throw new AssertionError("Inherited paired checkpoint", invalidCheckpoint); }
					if (inherited.next(0, 2).size() != 2) { throw new AssertionError("Changed inherited reservations"); }
				}
			}
			if (jobs == limits.episodes() || enabled && !planner.checkpoint().get(id).data().contains("refusal\tFIRST_ARM_UNSETTLED_PAIR\t4\n"))
			{ throw new AssertionError("Missing paired attempt provenance"); }
		}
		final var held = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 12, "ordinary", 12, false, 12, setup);
		final String originalBlind = id + "^" + AcademyCampaignPlan.Job.fixturePin(held);
		final var blindLimits = new AcademyCampaignPlan.Limits(128, 2, 12, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("ordinary"), List.of(originalBlind), true, true, true);
		final var original = new AcademyAdaptivePlanner(blindLimits, List.of(originalBlind), null, java.util.Set.of(), fixtures);
		original.enableFirstArmScreen();
		if (original.next(0, 2).size() != 2) { throw new AssertionError("Changed the FIT of an independent BLIND objective"); }
		final var boundedIds = List.of(id, id.replace("_22_", "_23_"));
		final var boundedLimits = new AcademyCampaignPlan.Limits(128, 2, 12, 3000, 64, 512, 2, 66,
			List.of("giran", "coliseum"), List.of("ordinary"), boundedIds, true, true, true);
		final var bounded = new AcademyAdaptivePlanner(boundedLimits, boundedIds, null, java.util.Set.of(), fixtures);
		bounded.enableFirstArmScreen();
		final var tail = bounded.next(boundedLimits.episodes() - 3, 4);
		if (tail.size() != 1) { throw new AssertionError("Overcommitted the last three reservations across two pairs"); }
		final var first = tail.getFirst();
		final int skill = first.baseline() ? 0 : 3;
		final var opening = new AcademyCampaign.Opening("O|0:0:NONE|3:1:NONE|SWORD:NONE|FRONT|3:3|T0",
			"a".repeat(64), skill, 0, false, false);
		bounded.accept(first, new AcademyCampaign.Result("TIMEOUT", List.of(fixtureAction(1, skill, 50)), 1, 1, 500,
			java.util.Map.of(), opening));
		final var tailMate = bounded.next(boundedLimits.episodes() - 2, 4);
		if (tailMate.size() != 1 || tailMate.getFirst().recipe().seed() != first.recipe().seed()
			|| tailMate.getFirst().baseline() == first.baseline())
		{ throw new AssertionError("Lost the reserved capacity for a valid counterpart"); }
		System.out.println("ACADEMY_072_FIRST_ARM_SCREEN_OK source=FIXTURE_ONLY controlJobs=104 screenedJobs=100 eligiblePairs=48 "
			+ "inheritedAndIndependentBlindUnchanged=true tailReservesCounterparts=true verifiedRowsAdded=0");
	}

	private static void checkLateFitComponent()
	{
		final var setup = new AcademyScenarioSpec(List.of(new AcademyScenarioSpec.Actor(16, "ordinary")), List.of(),
			List.of(new AcademyScenarioSpec.Npc(20008, 14)));
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 11, "ordinary", 12, false, 11, setup);
		final String fixture = AcademyCampaignPlan.Job.fixturePin(recipe);
		final String id = "n-1_0_16_16_3_1_3_1_22_sword@o11^" + fixture;
		final String child = id.replace("n-1_", "n0_") + "~" + AcademyObjectivePlan.componentSelector("0:GENERAL:PhysicalDamage:INSTANT:CP:TARGET");
		final var limits = new AcademyCampaignPlan.Limits(12, 1, 12, 300, 64, 512, 1, 67,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(id), true, true, true);
		final var fixtures = java.util.Map.of(fixture, recipe);
		final var hp = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 3, 7, 3, 1, 0, "GENERAL", "PhysicalDamage", "INSTANT", "HP", 14, 10);
		final var cp = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 3, 7, 3, 1, 0, "GENERAL", "PhysicalDamage", "INSTANT", "CP", 9, 7);
		final var metrics = java.util.Map.of("primitiveTargetId", 3d, "primitiveSourceId", 1d,
			"primitiveOwnerId", 1d, "primitiveOwnerEpoch", 2d, "primitiveInstanceId", 7d);
		final var opening = new AcademyCampaign.Opening("K@3:1@0:16@0:0:0:0:12:5:" + "a".repeat(64) + "@NPC:20008:14:12:5:3:3:0:0",
			"a".repeat(64), 3, -1, false, false);
		final var first = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 100, metrics, opening, List.of(hp));
		final var later = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 100, metrics, opening, List.of(hp, cp));
		for (boolean modern : List.of(false, true))
		{
			final var planner = new AcademyAdaptivePlanner(limits, List.of(id), null, java.util.Set.of(), fixtures);
			if (modern) { planner.enableFitDiscovery(); }
			planner.accept(planner.next(0, 1).getFirst(), first);
			if (planner.checkpoint().containsKey(child)) { throw new AssertionError("Missing native callback created a sample"); }
			planner.accept(planner.next(1, 1).getFirst(), later);
			planner.accept(planner.next(2, 1).getFirst(), later);
			final var states = planner.checkpoint();
			if (states.containsKey(child) != modern || !planner.rows().isEmpty() || !planner.witnesses().isEmpty())
			{ throw new AssertionError("Late FIT discovery changed legacy or verified evidence"); }
			if (modern)
			{
				final String[] head = states.get(child).data().lines().findFirst().orElseThrow().split("\t", -1);
				if (!head[0].equals("FIT") || !head[7].equals("2") || !head[8].equals("2"))
				{ throw new AssertionError("Only the two receipts that observed the component may credit its FIT"); }
			}
		}
		System.out.println("ACADEMY_071_LATE_FIT_CHECK_OK explicitReceipts=2 oldDiscoveryUnchanged=true verified=0");
		checkJointStages(id, child, fixtures, later);
	}

	private static void checkJointStages(String id, String child, java.util.Map<String, AcademyCampaign.Recipe> fixtures,
		AcademyCampaign.Result measured)
	{
		final String context = measured.opening().relation();
		final String cp = context + "!0:GENERAL:PhysicalDamage:INSTANT:CP:TARGET";
		final String hp = context + "!0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET";
		final var donor = new AcademyKnowledge.ComponentEstimate(cp.replace("NPC:20008:", "NPC:20009:"), -2, 24, 24);
		final var limits = new AcademyCampaignPlan.Limits(144, 1, 12, 3600, 256, 512, 1, 67,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(id), true, true, true);
		final var proposal = new AcademyPreFit085.Proposal(cp, donor, "b".repeat(64));
		final var metrics = new java.util.HashMap<>(measured.metrics());
		metrics.put(AcademyAdaptivePlanner.consultedComponent(cp, -2), 1d);
		metrics.put(AcademyAdaptivePlanner.consultedComponent(hp, -4), 1d);
		final var blind = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 100, metrics, measured.opening(), measured.atoms());
		List<String> original = null;
		for (boolean joint : List.of(false, true))
		{
			final var planner = new AcademyAdaptivePlanner(limits, List.of(id), null, java.util.Set.of(), fixtures);
			planner.enableFitDiscovery();
			planner.bindPreFit(java.util.Map.of(child, proposal));
			if (joint) { planner.enableJointPreFit(); }
			final var seeds = new java.util.HashSet<Long>();
			final int count = joint ? 72 : 120;
			for (int i = 0; i < count; i++)
			{
				final var wave = planner.next(i, 8);
				if (wave.size() != 1 || !seeds.add(wave.getFirst().recipe().seed()))
				{ throw new AssertionError("Missing or repeated component job " + i); }
				final var job = wave.getFirst();
				if (joint && (job.phase().ordinal() != i / 24 || job.phase().blind() && planner.frozenRows(job).size() != 2))
				{ throw new AssertionError("Split or reused a joint component panel at job " + i); }
				planner.accept(job, job.phase().blind() ? blind : measured);
			}
			if (!planner.next(count, 8).isEmpty() || planner.rows().size() != 2 || planner.verifiedTransfers().size() != 1
				|| joint && !planner.rows().equals(original))
			{ throw new AssertionError("Joint planning changed verified rows or the legacy job count"); }
			original = planner.rows();
		}
		System.out.println("ACADEMY_JOINT_PREFIT_OK fixtureOnly=true jobs=120/72 rows=2 transfers=1");
	}

	private static void checkQualificationFutility()
	{
		final String id = "eb_0_1_2_0_0_0_0_22_sword";
		final String context = "PVE/READY/W:SWORD:NONE:NONE:FRONT:NPC:T0";
		final var limits = new AcademyCampaignPlan.Limits(100, 1, 8, 120, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
		final var opening = new AcademyCampaign.Opening("", "a".repeat(64), 0, 0, false, true);
		for (var scenario : List.of("old", "futile", "rescued", "imported"))
		{
			var planner = new AcademyAdaptivePlanner(limits, List.of(id), null);
			if (!scenario.equals("old")) { planner.enableQualificationFutility(); }
			int fit = 0, qual = 0;
			for (int cursor = 0; cursor < limits.episodes(); cursor++)
			{
				if (scenario.equals("imported") && cursor == 30)
				{
					final var saved = planner.checkpoint();
					planner = new AcademyAdaptivePlanner(limits, List.of(id), null);
					planner.enableQualificationFutility();
					try { planner.restore(saved, "b".repeat(64), AcademyContinuation.EMPTY); }
					catch (java.io.IOException invalid) { throw new AssertionError("Imported qualification", invalid); }
				}
				final var wave = planner.next(cursor, 1);
				if (wave.isEmpty()) { break; }
				final var job = wave.getFirst();
				if (job.phase().blind())
				{
					if (!scenario.equals("rescued") || qual != 24) { throw new AssertionError("Early QUAL acceptance"); }
					break;
				}
				if (job.phase() == AcademyObjectivePlan.Phase.FIT) { fit++; }
				else { qual++; }
				final boolean miss = qual > 0 && (qual <= 6 || !scenario.equals("rescued"));
				final var action = new AcademyCampaign.Action("BASIC", context, miss ? 5 : 11, 10,
					1, 2, 0, 0, 1, false, "fixture", true, 1, 1, 10, 0, 10);
				planner.accept(job, new AcademyCampaign.Result("TIMEOUT", List.of(action), 1, 1, 1, java.util.Map.of(), opening));
			}
			if (fit != 24 || qual != (scenario.equals("futile") ? 7 : 24) || !planner.rows().isEmpty() || !planner.witnesses().isEmpty())
			{ throw new AssertionError("Futility must be an exact bound on the unchanged QUAL gate: " + scenario); }
			if (scenario.equals("futile"))
			{
				final var state = planner.checkpoint().get(id);
				if (!state.terminal() || !state.data().startsWith("QUALIFICATION\tQUALIFICATION_FUTILE\t")
					|| state.data().lines().filter(line -> line.startsWith("sample\t")).count() != 7)
				{ throw new AssertionError("The cutoff must retain every sampled QUAL block"); }
			}
		}
		System.out.println("ACADEMY_071_QUALIFICATION_FUTILITY_OK control=24 impossible=7 recoverable=24 imported=24 source=FIXTURE_ONLY");
	}

	private static void checkQualificationPriority(String id, AcademyCampaign.Result evidence) throws java.io.IOException
	{
		final String refused = "eb_0_2_2_0_0_0_0_22_sword";
		final var ids = List.of(refused, id);
		final var limits = new AcademyCampaignPlan.Limits(128, 2, 8, 300, 64, 512, 2, 76,
			List.of("giran", "coliseum"), List.of("good"), ids, true, true);
		final var planner = new AcademyAdaptivePlanner(limits, ids, null);
		final var missing = new AcademyCampaign.Result("UNSUPPORTED_FIXTURE", List.of(), 0, 0, 0);
		for (int i = 0; i < 24; i++)
		{
			for (var job : planner.next(2 * i, 2))
			{
				if (job.stratum() == 1) { planner.accept(job, evidence); }
				else if (i < 9) { planner.accept(job, missing); }
			}
		}
		final var states = new java.util.HashMap<>(planner.checkpoint());
		final var fitted = states.get(id);
		final int end = fitted.data().indexOf('\n');
		final String[] head = fitted.data().substring(0, end).split("\t", -1);
		// A 075 continuation has all 24 credited blocks but a zero scheduling counter.
		head[8] = "0";
		states.put(id, new AcademyContinuation.State(fitted.parent(), fitted.binding(),
			String.join("\t", head) + fitted.data().substring(end), fitted.baseline()));
		final var resumed = new AcademyAdaptivePlanner(limits, ids, null);
		resumed.restore(states, "b".repeat(64), "-");
		for (var queue : List.of(planner, resumed))
		{
			final var job = queue.next(48, 1).getFirst();
			if (job.phase() != AcademyObjectivePlan.Phase.QUALIFICATION || job.stratum() != 1 || !queue.rows().isEmpty())
			{ throw new AssertionError("Credited FIT lost priority to refused blocks or published before blind validation"); }
		}
		System.out.println("ACADEMY_QUALIFICATION_PRIORITY_OK credited=24 refused=9 restored=true published=0");
	}

	private static void checkContinuation()
	{
		final String id = "eb_0_1_2_0_0_0_0_22_sword";
		final var arenas = List.of("giran", "coliseum");
		final String context = "PVE/READY/W:SWORD:NONE:NONE:FRONT:NPC:T0";
		final var opening = new AcademyCampaign.Opening("", "a".repeat(64), 0, 0, false, true);
		final var action = new AcademyCampaign.Action("BASIC", context, 10, 10, 1, 2, 0, 0, 1, false, "fixture", true, 1, 1, 10, 0, 10);
		final var evidence = new AcademyCampaign.Result("TIMEOUT", List.of(action), 1, 1, 1,
			java.util.Map.of(), opening);
		final var partitions = List.of(AcademyObjectivePlan.Phase.FIT, AcademyObjectivePlan.Phase.QUALIFICATION, AcademyObjectivePlan.Phase.BLIND_EFFECT);
		final var observed = new java.util.HashSet<Long>();
		AcademyAdaptivePlanner current = null;
		java.util.Map<String, AcademyContinuation.State> previous = java.util.Map.of();
		try
		{
			checkQualificationPriority(id, evidence);
			final int[] budgets = { 3, 24, 24, 21 };
			final var revisions = new java.util.HashMap<String, AcademyContinuation.State>();
			for (int course = 0; course < budgets.length; course++)
			{
				final var resumed = new AcademyAdaptivePlanner(new AcademyCampaignPlan.Limits(budgets[course], 1, 8, 120, 64, 512, 1, course + 1,
					arenas, List.of("good"), List.of(id), true, true), List.of(id), null);
				final var archive = new AcademyContinuation.Archive(new AcademyFitHistory(), previous);
				resumed.restore(AcademyContinuation.Archive.parse(archive.encode()).states(), Integer.toHexString(course + 1).repeat(64), "-");
				if (current != null)
				{
					final var job = resumed.next(0, 1).getFirst();
					final var status = new StringBuilder();
					resumed.status(status, false);
					if (job.phase() != partitions.get(course - 1) || !status.toString().contains("/stageEligible\t3\n")
						|| !current.frozenRows(current.next(0, 1).getFirst()).equals(resumed.frozenRows(job)))
					{ throw new AssertionError("The next course lost a candidate or partial sample in " + partitions.get(course - 1)); }
				}
				for (int i = 0; i < budgets[course]; i++)
				{
					final var job = resumed.next(i, 1).getFirst();
					if (!observed.add(job.recipe().seed())) { throw new AssertionError("A new course reused an independent block"); }
					resumed.accept(job, evidence);
				}
				final var checkpoint = resumed.checkpoint();
				final var state = checkpoint.get(id);
				final String parent = previous.isEmpty() ? AcademyContinuation.EMPTY : previous.get(id).pin();
				if (!state.parent().equals(parent)) { throw new AssertionError("Continuation is not linked to its predecessor"); }
				revisions.put(state.pin(), state);
				previous = checkpoint;
				current = resumed;
			}
			if (current == null || !current.verifiedObjectives().contains(id)
				|| !AcademyContinuation.latest(java.util.Map.of(id, revisions)).equals(previous) || observed.size() != 72)
			{ throw new AssertionError("Resumed chain failed to deliver the same full held-out comparison"); }
		}
		catch (java.io.IOException failure) { throw new AssertionError("continuation fixture", failure); }
		System.out.println("ACADEMY_067_PHASE_CONTINUATION_OK source=FIXTURE_ONLY stages=FIT,QUALIFICATION,BLIND_EFFECT uniqueBlocks=72");
	}

	private static void checkStageBounds()
	{
		for (int positive = 0; positive <= 24; positive++)
		{
			for (int negative = 0; negative <= 24 - positive; negative++)
			{
				for (int neutral = 0; neutral <= 24 - positive - negative; neutral++)
				{
					final var prefix = values(positive, negative, neutral);
					final int remaining = 24 - prefix.size();
					final var possible = new java.util.HashSet<Integer>();
					for (int wins = 0; wins <= remaining; wins++)
					{
						for (int losses = 0; losses <= remaining - wins; losses++)
						{
							final double result = AcademyAdaptivePlanner.preference(values(positive + wins, negative + losses,
								neutral + remaining - wins - losses));
							if (Double.isFinite(result)) { possible.add((int) result); }
						}
					}
					for (int sign : List.of(-1, 0, 1))
					{
						if (AcademyAdaptivePlanner.preferenceReachable(sign, prefix) != possible.contains(sign))
						{ throw new AssertionError("Preference bound disagreed with a complete fixed sample"); }
					}
				}
			}
		}
		for (double estimate : new double[] { 0, .01, .1, .25, .5, .79, .95, 1 })
		{
			for (int size = 0; size <= 24; size++)
			{
				for (int positive = 0; positive <= size; positive++)
				{
					final var prefix = values(positive, 0, size - positive);
					boolean possible = false;
					for (int more = 0; more <= 24 - size; more++)
					{
						possible |= AcademyAdaptivePlanner.probabilityHoldout(estimate, null, values(positive + more, 0, 24 - positive - more));
					}
					if (AcademyAdaptivePlanner.probabilityReachable(estimate, prefix) != possible)
					{ throw new AssertionError("Probability bound disagreed with a complete fixed sample"); }
				}
			}
		}
		for (boolean enabled : new boolean[] { false, true })
		{
			checkPairedBound(enabled, "NO_FIT", enabled ? 50 : 96);
			checkPairedBound(enabled, "FUTILE_QUAL", enabled ? 62 : 96);
			checkPairedBound(enabled, "RECOVERABLE_QUAL", 96);
		}
		System.out.println("ACADEMY_072_STAGE_BOUNDS_OK source=FIXTURE_ONLY noSampleFitJobs=96/50 futileQualJobs=48/14 "
			+ "recoverableQualJobs=48/48 probabilityExact=true qualifiedRowsAdded=0");
	}

	private static List<Double> values(int positive, int negative, int neutral)
	{
		final var values = new java.util.ArrayList<Double>(positive + negative + neutral);
		values.addAll(java.util.Collections.nCopies(positive, 1d));
		values.addAll(java.util.Collections.nCopies(negative, -1d));
		values.addAll(java.util.Collections.nCopies(neutral, 0d));
		return values;
	}

	private static void checkPairedBound(boolean enabled, String scenario, int expected)
	{
		final String id = "gp_0_1_3_3_1_0_0_22_sword";
		final var limits = new AcademyCampaignPlan.Limits(128, 2, 8, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
		final var planner = new AcademyAdaptivePlanner(limits, List.of(id), null);
		if (enabled) { planner.enableStageBounds(); }
		int jobs = 0, qualifiedPairs = 0;
		boolean reachedBlind = false;
		while (jobs < limits.episodes())
		{
			final var wave = planner.next(jobs, 2);
			if (wave.isEmpty()) { break; }
			if (wave.getFirst().phase().blind()) { reachedBlind = true; break; }
			final boolean qual = wave.getFirst().phase() == AcademyObjectivePlan.Phase.QUALIFICATION;
			if (qual) { qualifiedPairs++; }
			for (var job : wave)
			{
				final int skill = job.baseline() ? 0 : 3;
				final boolean reverse = qual && (scenario.equals("FUTILE_QUAL") || qualifiedPairs <= 6);
				final double utility = job.baseline() == reverse ? .9 : .1;
				final var opening = new AcademyCampaign.Opening("G@0:2:0:2@O|0:0:NONE|3:1:NONE|SWORD:NONE|FRONT|3:3|T0",
					"a".repeat(64), skill, 0, false, false);
				final var result = scenario.equals("NO_FIT") ? new AcademyCampaign.Result("UNSUPPORTED_FIXTURE", List.of(), 0, 0, 0)
					: new AcademyCampaign.Result("TIMEOUT", List.of(fixtureAction(1, skill, 50), fixtureAction(2, 3 - skill, 250)),
						1, 1, 500, java.util.Map.of("leftVitalityFraction", utility, "rightVitalityFraction", 1 - utility,
							"lessonRemainingMp", utility, "trajectoryReceipt", 1d), opening);
				planner.accept(job, result);
				jobs++;
			}
		}
		if (jobs != expected || reachedBlind != scenario.equals("RECOVERABLE_QUAL") || !planner.witnesses().isEmpty())
		{ throw new AssertionError("Unexpected stage work: " + scenario + " enabled=" + enabled + " jobs=" + jobs); }
		if (enabled && !reachedBlind)
		{
			final String verdict = scenario.equals("NO_FIT") ? "FIT_UNATTAINABLE" : "QUALIFICATION_FUTILE";
			final var state = planner.checkpoint().get(id);
			if (!state.terminal() || !state.data().lines().findFirst().orElseThrow().split("\t", -1)[1].equals(verdict))
			{ throw new AssertionError("Missing auditable gap disposition"); }
		}
	}

	/** Statistical protocol fixture only. No native generation is published by these checks. */
	private static void checkAdaptiveProducts()
	{
		for (String kind : List.of("cp", "sp", "gp"))
		{
			for (String outcome : List.of("ACCEPT", "NEUTRAL", "REJECT", "INCOMPLETE", "UNUSED", "UNAPPLIED"))
			{
				final String id = kind + "_0_1_3_3_1_0_0_22_sword";
				final var limits = new AcademyCampaignPlan.Limits(400, 2, 8, 3000, 64, 512, 1, 66,
					List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
				final var planner = new AcademyCampaignPlan(limits);
				final var seeds = new java.util.HashSet<Long>();
				final String relation = (kind.equals("sp") ? "S@0:2@" : kind.equals("gp") ? "G@0:2:0:2@" : "")
					+ "O|0:0:NONE|3:1:NONE|SWORD:NONE|FRONT|3:3|T0";
				for (int cursor = 0; cursor < limits.episodes();)
				{
					final var wave = planner.next(cursor, 2);
					if (wave.isEmpty()) { break; }
					if (wave.size() != 2 || wave.getFirst().recipe().seed() != wave.getLast().recipe().seed()
						|| !seeds.add(wave.getFirst().recipe().seed())) { throw new AssertionError("paired or partition seed reuse"); }
					for (var job : wave)
					{
						final boolean blind = job.phase().blind();
						final int skill = job.baseline() || blind && outcome.equals("UNUSED") ? 0 : 3;
						final int owner = kind.equals("gp") ? 2 : 1;
						final var first = fixtureAction(1, skill, 50);
						final var second = fixtureAction(owner, 3 - skill, 250);
						final double utility = blind && outcome.equals("REJECT") ? job.baseline() ? 1 : 0
							: outcome.equals("NEUTRAL") ? .5 : job.baseline() ? .1 : .9;
						final var metrics = new java.util.HashMap<String, Double>();
						metrics.put("leftVitalityFraction", utility);
						metrics.put("rightVitalityFraction", 1 - utility);
						metrics.put("lessonRemainingMp", utility);
						if (!outcome.equals("INCOMPLETE") && (!blind || !job.baseline())) { metrics.put("trajectoryReceipt", 1d); }
						if (blind && !job.baseline() && !outcome.equals("UNAPPLIED")) { metrics.put("trajectoryApplied", 1d); }
						final var opening = new AcademyCampaign.Opening(relation, "a".repeat(64), skill, 0, blind && !job.baseline(), false);
						planner.accept(AcademyCampaignPlan.Job.decode(job.encode()), new AcademyCampaign.Result("TIMEOUT", List.of(first, second), 1, 1, 500, metrics, opening));
						cursor++;
					}
					if (!planner.objectives().rows().isEmpty() && !wave.getFirst().phase().blind()) { throw new AssertionError("pre-blind row published"); }
				}
				final boolean accepted = outcome.equals("ACCEPT") || outcome.equals("NEUTRAL")
					|| kind.equals("cp") && (outcome.equals("INCOMPLETE") || outcome.equals("UNAPPLIED"));
				if (planner.objectives().verifiedObjectives().contains(id) != accepted
					|| planner.objectives().rows().size() != (accepted ? 1 : 0)) { throw new AssertionError(kind + " " + outcome + " " + planner.state(0)); }
				if (outcome.equals("REJECT") && (planner.objectives().witnesses().size() != 1
					|| planner.objectives().witnesses().getFirst().verdict() != AcademyRepository.Verdict.BLIND_REJECTED))
				{ throw new AssertionError("Rejected holdout lost before repository commit"); }
			}
		}
		System.out.println("ACADEMY_066_POLICY_PARTITIONS_OK source=FIXTURE_ONLY");
	}

	private static AcademyCampaign.Action fixtureAction(int owner, int skill, long ms)
	{
		return new AcademyCampaign.Action(skill == 0 ? "BASIC" : "P_DAMAGE", "PVE/UNMODELED:T0", 10, 0, owner, 10, skill, 0, ms,
			false, "fixture", true, owner, 1, 10, 0, 10);
	}

	private static void checkAdaptiveFrontier()
	{
		final String spent = "eb_0_1_2_0_0_0_0_22_sword", fresh = "eb_0_3_3_0_0_0_0_22_sword";
		final var limits = new AcademyCampaignPlan.Limits(128, 2, 8, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(spent), true, true);
		final var plan = new AcademyCampaignPlan(limits, List.of(spent, fresh));
		final var replay = new AcademyCampaignPlan(limits, List.of(spent, fresh));
		final var refusal = new AcademyCampaign.Result("UNSUPPORTED_FIXTURE", List.of(), 0, 0, 0);
		int cursor = 0;
		for (; cursor < 128; cursor++)
		{
			final var work = plan.next(cursor, 1).getFirst();
			if (!work.encode().equals(replay.next(cursor, 1).getFirst().encode())) { throw new AssertionError("frontier replay diverged"); }
			if (work.objectiveId().equals(fresh)) { break; }
			plan.accept(work, refusal);
			replay.accept(work, refusal);
		}
		if (cursor != 48 || plan.objectives().objectiveCount() != 2 || !plan.objectives().verifiedObjectives().isEmpty())
		{ throw new AssertionError("exhausted hypothesis did not release its frontier slot"); }
		System.out.println("ACADEMY_066_FRONTIER_REPLAY_OK source=FIXTURE_ONLY");
	}

	private static void checkAdaptiveComponent()
	{
		final String id = "n0_0_1_1_3_1_3_1_22_sword@o11";
		final var limits = new AcademyCampaignPlan.Limits(240, 1, 8, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
		final String key = "K@3:1@0:1@0:0:0:0:12:5:" + "a".repeat(64) + "@NPC:23:1:12:5:3:3:0:0";
		final var atom = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 3, 7, 3, 1, 0, "GENERAL", "PhysicalDamage", "INSTANT", "HP", 14, 10);
		final var cp = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 3, 7, 3, 1, 0, "GENERAL", "PhysicalDamage", "INSTANT", "CP", 9, 7);
		final var unrelated = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 4, 7, 3, 1, 0, "GENERAL", "PhysicalDamage", "INSTANT", "HP", 100, 0);
		final String hpFeature = key + "!0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET";
		final String cpFeature = key + "!0:GENERAL:PhysicalDamage:INSTANT:CP:TARGET";
		final String hpChild = id + "~" + AcademyObjectivePlan.componentSelector(hpFeature.substring(hpFeature.indexOf('!') + 1));
		final String cpChild = id + "~" + AcademyObjectivePlan.componentSelector(cpFeature.substring(cpFeature.indexOf('!') + 1));
		for (boolean exact : List.of(true, false))
		{
			final var plan = new AcademyCampaignPlan(limits);
			final var replay = new AcademyCampaignPlan(limits);
			for (int i = 0; i < limits.episodes(); i++)
			{
				final var wave = plan.next(i, 1);
				if (wave.isEmpty()) { break; }
				final var job = wave.getFirst();
				if (!job.encode().equals(replay.next(i, 1).getFirst().encode())) { throw new AssertionError("dynamic child replay"); }
				final var metrics = new java.util.HashMap<>(java.util.Map.of("primitiveTargetId", 3d, "primitiveSourceId", 1d,
					"primitiveOwnerId", 1d, "primitiveOwnerEpoch", 2d, "primitiveInstanceId", 7d));
				if (job.phase().blind())
				{
					metrics.put(AcademyAdaptivePlanner.consultedComponent(hpFeature, -4d), 1d);
					if (exact) { metrics.put(AcademyAdaptivePlanner.consultedComponent(cpFeature, -2d), 1d); }
				}
				final var result = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 100, metrics,
					new AcademyCampaign.Opening(key, "a".repeat(64), 3, -1, false, job.phase().blind()), List.of(atom, cp, unrelated));
				plan.accept(job, result);
				replay.accept(job, result);
				if (i == 0)
				{
					final var status = new StringBuilder();
					plan.objectives().status(status, false);
					for (String child : List.of(hpChild, cpChild))
					{
						if (!status.toString().contains("objective/" + child + "/stageEligible\t1\n"))
						{ throw new AssertionError("the first scene must already count once for " + child); }
					}
				}
				if (i < 71 && !plan.objectives().rows().isEmpty()) { throw new AssertionError("component escaped its blind partition"); }
			}
			final var rows = new java.util.TreeSet<String>();
			rows.add("COMPONENT\t" + hpFeature + "\t-4.0\t24\t24");
			if (exact) { rows.add("COMPONENT\t" + cpFeature + "\t-2.0\t24\t24"); }
			if (!plan.objectives().rows().equals(List.copyOf(rows)) || !replay.objectives().rows().equals(List.copyOf(rows))
				|| !plan.objectives().discoveredObjectives().equals(java.util.Set.of(hpChild, cpChild))
				|| !plan.objectives().verifiedObjectives().equals(exact ? java.util.Set.of(hpChild, cpChild) : java.util.Set.of(hpChild)))
			{ throw new AssertionError("separate component lookup, receipt, and holdout"); }
		}
		System.out.println("ACADEMY_066_COMPONENT_PARTITIONS_OK source=FIXTURE_ONLY");
	}

	private static void checkResolvedProbability()
	{
		final String suffix = "-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET";
		final String id = "n-1_0_1_1_0_0_0_0_22_sword@o11~" + AcademyObjectivePlan.componentSelector(suffix);
		final var limits = new AcademyCampaignPlan.Limits(128, 1, 8, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
		final var plan = new AcademyCampaignPlan(limits);
		final String key = "K@0:0@0:1@0:0:0:0:12:5:" + "a".repeat(64) + "@NPC:23:1:12:5:3:3:0:0";
		final String feature = key + "!" + suffix;
		for (int i = 0; i < limits.episodes(); i++)
		{
			final var work = plan.next(i, 1);
			if (work.isEmpty()) { break; }
			final var job = work.getFirst();
			if (job.round() % 5 == 4) { plan.accept(job, new AcademyCampaign.Result("ABORTED_OPERATOR_STOP", List.of(), 0, 0, 0)); continue; }
			final double outcome = job.round() % 5 == 3 ? 0 : 1;
			final var roll = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 3, 7, 0, 0, -1,
				"INTRINSIC", "BasicAttack", "TRIAL", "HIT", 0, outcome);
			final var metrics = new java.util.HashMap<>(java.util.Map.of("primitiveTargetId", 3d, "primitiveSourceId", 1d,
				"primitiveOwnerId", 1d, "primitiveOwnerEpoch", 2d, "primitiveInstanceId", 7d));
			if (job.phase().blind()) { metrics.put(AcademyAdaptivePlanner.consultedComponent(feature, .75), 1d); }
			plan.accept(job, new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 100, metrics,
				new AcademyCampaign.Opening(key, "b".repeat(64), 0, -1, false, job.phase().blind()), List.of(roll)));
		}
		if (!plan.objectives().rows().equals(List.of("COMPONENT\t" + feature + "\t0.75\t24\t24")))
		{ throw new AssertionError("Three hits and a miss per four resolved independent blocks must fit .75"); }
		final var interval = AcademyKnowledge.probabilityInterval(.75, 24);
		if (interval.lower() < .54 || interval.lower() > .56 || interval.upper() < .87 || interval.upper() > .89)
		{ throw new AssertionError("Wilson interval for 18 successes in 24 resolved scenes"); }
		final var row = new AcademyKnowledge.ComponentEstimate(feature, .75, 24, 24);
		if (Math.abs(AcademyTactics.boundedProbability(row, .55, .73) - .65) > 1e-12 || AcademyTactics.boundedProbability(row, .55, .10) != .55)
		{ throw new AssertionError("A current native probability outside the fitted interval must retain stock"); }
	}

	private static void checkSecondaryRecipients()
	{
		final String suffix = "0:GENERAL:PhysicalDamage:INSTANT:HP:SECONDARY_ENEMY";
		final String id = "n0_0_1_1_3_1_3_1_22_sword@o23~" + AcademyObjectivePlan.componentSelector(suffix);
		final var limits = new AcademyCampaignPlan.Limits(96, 1, 8, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
		final var plan = new AcademyCampaignPlan(limits);
		final String key = "K@3:1@0:1@0:0:0:0:12:5:" + "a".repeat(64) + "@NPC:23:1:12:5:3:3:0:0";
		final String feature = key + "@AREA:2x3!" + suffix;
		final var atoms = List.of(areaHit(3, 12), areaHit(4, 8), areaHit(4, 4), areaHit(5, 10), areaHit(6, 17), areaHit(7, 31));
		final var roles = java.util.Map.of(4, AcademyCampaign.Recipient.SECONDARY_ENEMY,
			5, AcademyCampaign.Recipient.SECONDARY_ENEMY, 6, AcademyCampaign.Recipient.SECONDARY_ALLY);
		for (int i = 0; i < limits.episodes(); i++)
		{
			final var work = plan.next(i, 1);
			if (work.isEmpty()) { break; }
			final var job = work.getFirst();
			final var metrics = new java.util.HashMap<>(java.util.Map.of("primitiveTargetId", 3d, "primitiveSourceId", 1d,
				"primitiveOwnerId", 1d, "primitiveOwnerEpoch", 2d, "primitiveInstanceId", 7d));
			if (job.phase().blind()) { metrics.put(AcademyAdaptivePlanner.consultedComponent(feature, -16d), 1d); }
			final var result = new AcademyCampaign.Result("MEASURED", List.of(), 2, 3, 100, metrics,
				new AcademyCampaign.Opening(key, "a".repeat(64), 3, -1, false, job.phase().blind()), atoms, roles);
			try
			{
				final String pin = "b".repeat(64);
				final String body = AcademyCampaignWorker.encode(pin, job, result);
				plan.accept(job, AcademyCampaignWorker.decode(body, pin, job));
			}
			catch (java.io.IOException failure) { throw new AssertionError("secondary recipient replay", failure); }
		}
		if (!plan.objectives().rows().equals(List.of("COMPONENT\t" + feature + "\t-16.0\t24\t24")))
		{ throw new AssertionError("secondary amount must sum distinct admitted enemies and exclude the primary, ally and foreign target"); }
	}

	private static org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom areaHit(int target, int loss)
	{
		return new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, target, 7, 3, 1, 0, "GENERAL",
			"PhysicalDamage", "INSTANT", "HP", 100, 100 - loss);
	}

	private AcademyAdaptiveChecks() { }
}
