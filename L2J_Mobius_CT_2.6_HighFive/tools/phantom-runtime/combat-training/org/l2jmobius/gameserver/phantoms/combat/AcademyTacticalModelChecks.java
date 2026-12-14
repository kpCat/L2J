package org.l2jmobius.gameserver.phantoms.combat;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyTacticalProjection.Input;
import org.l2jmobius.gameserver.phantoms.combat.AcademyTacticalProjection.Status;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Compact paired probes with fresh seeds. Only the private harness sees the results. */
public final class AcademyTacticalModelChecks
{
	private record Probe(Objective objective, Input input, AcademyTacticalProjection.Comparison expected) { }
	record Arm(AcademyCampaign.Result nativeResult, Input input, long wallNanos) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			final boolean independent = args.length > 0 && args[0].equals("--independent-opening");
			final boolean group = args.length > 0 && args[0].equals("--independent-group");
			run(independent || group ? Arrays.copyOfRange(args, 1, args.length) : args, independent || group, group);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args, boolean independent, boolean group) throws Exception
	{
		require((independent ? args.length == 10 : args.length == 9 || args.length == 10) && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <engine SHA> <stock SHA> <programme> <index SHA> <geo> <fixture IDs> [<curriculum> <SHA>]");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(Path.of(args[5]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& AcademyKnowledge.enginePin().equals(args[1]) && AcademyKnowledge.stockPin(stock, true).equals(args[2]), "native input pins");
		final var wanted = Set.of(Arrays.copyOfRange(args, 6, independent ? 8 : args.length));
		final var fixtures = new TreeMap<String, AcademyCampaign.Recipe>();
		if (independent)
		{
			final var plan = AcademyCampaign.plain(Path.of(args[8]));
			require(plan.startsWith(root) && !plan.equals(root), "owned fixture exclusions");
			final var manifest = AcademyPassiveFamily072.manifest(plan, args[9], AcademyInitialCurriculum072.SCHEMA);
			require(AcademyPassiveFamily072.field(manifest, "index").equals(args[4]), "same accepted holdout boundary");
			final var original = Files.readAllLines(AcademyDiscoveryPlan072.table(plan, manifest, "original-blind.tsv"));
			require(original.size() == 1 + AcademyProgram070.HOLDOUT_COUNT, "original holdout coverage");
			final var originalFixtures = original.stream().skip(1).map(line -> line.split("\t")).flatMap(f -> java.util.stream.Stream.of(f[1], f[2]))
				.collect(java.util.stream.Collectors.toSet());
			require(wanted.stream().map(AcademyObjectivePlan::decode).noneMatch(o -> originalFixtures.contains(o.fixturePin())), "original holdouts sealed");
			if (group)
			{
				readGroupProbeFixtures(plan, manifest, wanted, fixtures);
			}
		}
		final var index = AcademyProgram070.visitDriverRecipes(Path.of(args[3]), o -> wanted.contains(o.id()) && !fixtures.containsKey(o.id()), (objective, recipe) ->
		{
			if (recipe != null) { fixtures.put(objective.id(), recipe); }
		});
		require(index.index().equals(args[4]) && fixtures.keySet().equals(wanted), "catalogue-bound recipes");
		if (group)
		{
			final var initial = AcademyCampaign.plain(Path.of(args[8]));
			final var manifest = AcademyPassiveFamily072.manifest(initial, args[9], AcademyInitialCurriculum072.SCHEMA);
			final var smoke = new TreeMap<String, AcademyCampaign.Recipe>();
			long seed = 7_204_730L;
			for (var item : fixtures.entrySet())
			{
				final String source = item.getKey();
				final var input = AcademyObjectivePlan.decode(source);
				require(!item.getValue().holdout() && input.matchesFixture(item.getValue()) && input.fixturePin().equals(Job.fixturePin(item.getValue())),
					"exact native input of the synthetic group probe");
				final var recipe = Job.schedule(item.getValue(), ++seed, item.getValue().durationSeconds(), true, true);
				final String fixture = Job.fixturePin(recipe);
				require(!fixture.equals(input.fixturePin()), "distinct synthetic group probe");
				smoke.put(source.substring(0, source.lastIndexOf('^') + 1) + fixture, recipe);
			}
			requireUnreservedGroupProbes(initial, manifest, smoke.keySet());
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(stock, geo);
			final var world = AcademyActors.idleBaseline();
			int matched = 0;
			for (var item : smoke.entrySet())
			{
				if (verifyIndependentGroup(AcademyObjectivePlan.decode(item.getKey()), item.getValue(), world)) { matched++; }
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			require(matched > 0, "one matched group probe with a genuine candidate continuation");
			return;
		}
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		if (independent)
		{
			verifyIndependentOpening(AcademyObjectivePlan.decode(args[6]), fixtures.get(args[6]),
				AcademyObjectivePlan.decode(args[7]), fixtures.get(args[7]), world);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		final var probes = new ArrayList<Probe>();
		int choiceContrasts = 0;
		int rosterContrasts = 0;
		long seed = 729111L;
		for (var entry : fixtures.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			require(AcademyTacticalProjection.scope(objective) == AcademyTacticalProjection.Scope.HOSTILE_OPENING
				&& entry.getValue().durationSeconds() <= 15, "bounded non-holdout hostile pair");
			final var recipe = Job.schedule(entry.getValue(), seed++, entry.getValue().durationSeconds(), false, false);
			final var first = arm(objective, recipe, true);
			final var second = arm(objective, recipe, false);
			final var prediction = AcademyTacticalProjection.evaluate(objective, first.input());
			final var other = AcademyTacticalProjection.evaluate(objective, second.input());
			final var firstRefusal = AcademyAdaptivePlanner.firstArmRefusal(objective, true, first.nativeResult());
			final var secondRefusal = AcademyAdaptivePlanner.firstArmRefusal(objective, false, second.nativeResult());
			final var a = first.nativeResult().opening();
			final var b = second.nativeResult().opening();
			final boolean exactPair = firstRefusal.isEmpty() && secondRefusal.isEmpty() && a.initial().equals(b.initial())
				&& a.relation().equals(b.relation());
			final boolean matched = prediction.status() == Status.PROJECTED && other.status() == Status.PROJECTED
				&& a != null && b != null && a.initial().equals(b.initial()) && a.relation().equals(first.input().relation())
				&& b.relation().equals(second.input().relation());
			final double nativeDelta = objective.product() == AcademyKnowledge.Product.CHOICE && exactPair
				? AcademyObjectivePlan.score(second.nativeResult(), false) - AcademyObjectivePlan.score(first.nativeResult(), false) : Double.NaN;
			if (matched)
			{
				require(prediction.first().decision().first().id() == objective.first() && prediction.second().decision().first().id() == objective.second(),
					"model keeps both forced interventions");
				probes.add(new Probe(objective, first.input(), prediction));
				verifyWrongDriver(objective, first.input());
				if (Double.isFinite(nativeDelta)) { choiceContrasts++; }
				final var pressure = prediction.pressure();
				if (AcademyTacticalProjection.rosterReaction(objective))
				{
					verifyPressure(objective, first.input(), prediction);
					rosterContrasts++;
				}
				else
				{
					require(pressure.status() == AcademyTacticalProjection.PressureStatus.SINGLE_OPPONENT,
						"single opponent requires no roster pressure");
				}
				final var threat = prediction.stock().threat();
				System.out.printf(Locale.ROOT, "ACADEMY_072_TACTICAL_MODEL driver=%s stock=%d delta=%.5f secondFrameDelta=%.5f "
					+ "firstHp=%.3f secondHp=%.3f firstMp=%.3f secondMp=%.3f threat=%.4f..%.4f confidence=%.3f%n",
					entry.getKey(), prediction.stock().first().id(), prediction.difference(), other.difference(),
					prediction.first().hp(), prediction.second().hp(), prediction.first().mp(), prediction.second().mp(),
					threat.lowDps(), threat.highDps(), threat.confidence());
				System.out.printf(Locale.ROOT, "ACADEMY_072_TACTICAL_PRESSURE roster=%d nominalDelta=%.5f engagedDelta=%.5f reaction=%s%n",
					first.input().rosterSources().size(), prediction.difference(), pressure.difference(), pressure.status());
			}
			System.out.printf(Locale.ROOT, "ACADEMY_072_TACTICAL_NATIVE product=%s statuses=%s/%s model=%s/%s sameOpening=%s "
				+ "nativeDelta=%.5f initialPair=%s firstRefusal=%s secondRefusal=%s nativeWallMs=%.2f%n",
				objective.product(), first.nativeResult().outcome(), second.nativeResult().outcome(), prediction.status(), other.status(), matched,
				nativeDelta, exactPair, firstRefusal, secondRefusal, (first.wallNanos() + second.wallNanos()) / 1_000_000d);
		}
		require(choiceContrasts > 0 && rosterContrasts > 0, "measured paired tactical and roster contrasts");
		benchmark(probes);
		AcademyActors.requireIdle(world);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void readGroupProbeFixtures(Path plan, List<String> manifest, Set<String> wanted,
		TreeMap<String, AcademyCampaign.Recipe> fixtures) throws Exception
	{
		final var eligible = new java.util.HashSet<String>();
		try (var in = AcademyDiscoveryPlan072.reader(AcademyDiscoveryPlan072.table(plan, manifest, "initial-orders.tsv")))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "exact group source order schema");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (f[0].equals("FIT") && (f[1].equals("COMPARISON") || f[1].equals("PVP_COMPARISON")) && wanted.contains(f[2]))
				{ eligible.add(f[2]); }
			}
		}
		require(eligible.equals(wanted) && wanted.stream().map(AcademyObjectivePlan::decode)
			.allMatch(o -> o.product() == AcademyKnowledge.Product.GROUP && AcademyNativeEpisode.independentProjectionAvailable(o, true)),
			"group QA derives exclusively from non-holdout FIT inputs");
		try (var in = AcademyDiscoveryPlan072.reader(AcademyDiscoveryPlan072.table(plan, manifest, "pvp-frames.tsv")))
		{
			require(in.readLine().startsWith("driver\tfixture\tstage\t"), "exact additional frame schema");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", 7);
				if (f[2].equals("FIT") && wanted.contains(f[0])) { fixtures.put(f[0], Job.decode(f[6]).recipe()); }
			}
		}
	}

	private static void requireUnreservedGroupProbes(Path plan, List<String> manifest, Set<String> probes) throws Exception
	{
		final var pins = probes.stream().map(AcademyObjectivePlan::decode).map(Objective::fixturePin).collect(java.util.stream.Collectors.toSet());
		for (String file : List.of("initial-members.tsv.gz", "pvp-frames.tsv", "original-blind.tsv", "issued-fixtures.tsv"))
		{
			try (var in = AcademyDiscoveryPlan072.reader(AcademyDiscoveryPlan072.table(plan, manifest, file)))
			{
				final var header = in.readLine();
				require(header != null, "pinned QA exclusions");
				final int column = file.equals("issued-fixtures.tsv") ? 0 : 1;
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", 4);
					require(!pins.contains(f[column]) && (!file.equals("original-blind.tsv") || !pins.contains(f[2])),
						"group QA fixture is outside the catalogue and all reserved or issued work");
				}
			}
		}
	}

	private static boolean verifyIndependentGroup(Objective objective, AcademyCampaign.Recipe recipe, AcademyActors.WorldBaseline world) throws Exception
	{
		require(recipe.durationSeconds() <= 15 && objective.matchesFixture(recipe), "bounded exact group probe");
		final var stockArm = AcademyNativeEpisode.runIndependentProjection(recipe, objective, true, true);
		AcademyActors.requireIdle(world);
		final var projectedArm = AcademyNativeEpisode.runIndependentProjection(recipe, objective, false, true);
		AcademyActors.requireIdle(world);
		final var stock = stockArm.result();
		final var candidate = projectedArm.result();
		final var projection = AcademyTacticalProjection.evaluate(objective, projectedArm.input());
		final int choice = AcademyTacticalProjection.preferredOpening(objective, projection);
		final int baseline = stock.opening() == null ? -1 : stock.opening().skillId();
		final String gate = AcademyInitialCurriculumFit072.projectedBlindArmRefusal(objective, false, choice, candidate);
		final String controlGate = AcademyInitialCurriculumFit072.projectedBlindArmRefusal(objective, true, baseline, stock);
		final boolean matched = gate.isEmpty() && controlGate.isEmpty()
			&& stock.opening().initial().equals(candidate.opening().initial()) && stock.opening().relation().equals(candidate.opening().relation())
			&& stock.metrics().getOrDefault(AcademyNativeEpisode.PROJECTED_OPENING_ENACTED, 0d) == 0d
			&& candidate.metrics().getOrDefault(AcademyNativeEpisode.PROJECTED_OPENING_ENACTED, 0d) == 1d;
		System.out.printf(Locale.ROOT, "ACADEMY_PROJECTED_GROUP_PROBE driver=%s choice=%d stock=%d outcomes=%s/%s projection=%s "
			+ "delta=%s pressure=%s followup=%s ineffectiveOpening=%s refusedFollowup=%s matched=%s candidateGate=%s controlGate=%s nativeCourseCredit=NONE%n",
			objective.id(), choice, baseline, stock.outcome(), candidate.outcome(), projection.status(), projection.difference(),
			projection.pressure() == null ? "-" : projection.pressure().status(), candidate.metrics().getOrDefault("trajectoryReceipt", -1d),
			candidate.metrics().getOrDefault("trajectoryOpeningWithoutEffect", 0d), candidate.metrics().getOrDefault("trajectoryFollowupRefused", 0d),
			matched, gate, controlGate);
		if (matched)
		{
			require("FROZEN_CONTINUATION_NOT_ENACTED".equals(AcademyInitialCurriculumFit072.projectedBlindArmRefusal(objective, false, baseline, stock)),
				"a settled stock opening cannot stand in for the candidate group continuation");
		}
		return matched;
	}

	private static void verifyIndependentOpening(Objective qual, AcademyCampaign.Recipe qualRecipe, Objective blind,
		AcademyCampaign.Recipe blindRecipe, AcademyActors.WorldBaseline world) throws Exception
	{
		require(!qual.fixturePin().equals(blind.fixturePin()) && !qualRecipe.holdout() && !blindRecipe.holdout()
			&& qualRecipe.durationSeconds() <= 15 && blindRecipe.durationSeconds() <= 15, "distinct compact unsealed smoke fixtures");
		require(AcademyAdaptivePlanner.policyBlindReachable(java.util.Collections.nCopies(6, -1d))
			&& !AcademyAdaptivePlanner.policyBlindReachable(java.util.Collections.nCopies(7, -1d)),
			"stop only when the existing independent holdout gate cannot pass");
		final var qualification = Job.schedule(qualRecipe, 7_202_601L, qualRecipe.durationSeconds(), true, false);
		final var observed = AcademyNativeEpisode.runIndependentProjection(qualification, qual, false, false);
		AcademyActors.requireIdle(world);
		require(AcademyTacticalProjection.preferredOpening(qual, AcademyTacticalProjection.evaluate(qual, observed.input())) >= 0
			&& AcademyAdaptivePlanner.firstArmRefusal(qual, false, observed.result()).isEmpty(),
			"QUAL compares the declared intervention with an independently captured stock forecast");

		final var holdout = Job.schedule(blindRecipe, 7_202_602L, blindRecipe.durationSeconds(), true, false);
		final var control = AcademyNativeEpisode.runIndependentProjection(holdout, blind, true, true);
		AcademyActors.requireIdle(world);
		final var candidate = AcademyNativeEpisode.runIndependentProjection(holdout, blind, false, true);
		AcademyActors.requireIdle(world);
		final var input = AcademyTacticalProjection.evaluate(blind, candidate.input());
		final var stock = AcademyTacticalProjection.evaluate(blind, control.input());
		final int chosen = AcademyTacticalProjection.preferredOpening(blind, input);
		final var controlOpening = control.result().opening();
		final var candidateOpening = candidate.result().opening();
		require(chosen >= 0 && chosen == AcademyTacticalProjection.preferredOpening(blind, stock)
			&& controlOpening != null && candidateOpening != null
			&& controlOpening.initial().equals(candidateOpening.initial()) && controlOpening.relation().equals(candidateOpening.relation())
			&& control.result().metrics().getOrDefault(AcademyNativeEpisode.PROJECTED_OPENING_ENACTED, 0d) == 0d
			&& candidate.result().metrics().getOrDefault(AcademyNativeEpisode.PROJECTED_OPENING_ENACTED, 0d) == 1d
			&& AcademyAdaptivePlanner.openingArmRefusal(blind.product(), chosen, candidate.result().outcome(), candidateOpening).isEmpty()
			&& AcademyAdaptivePlanner.openingArmRefusal(blind.product(), controlOpening.skillId(), control.result().outcome(), controlOpening).isEmpty(),
			"BLIND candidate actually enacts its prediction and the matched control uses the stock AI");
		System.out.printf(Locale.ROOT, "ACADEMY_INDEPENDENT_OPENING qual=%d forced=%d blind=%d action=%d stock=%d utilityDelta=%.9f nativeCourseCredit=NONE%n",
			qualification.seed(), observed.result().opening().skillId(), holdout.seed(), chosen, controlOpening.skillId(),
			AcademyAdaptivePlanner.utility(blind, candidate.result()) - AcademyAdaptivePlanner.utility(blind, control.result()));
	}

	static Arm arm(Objective objective, AcademyCampaign.Recipe recipe, boolean baseline) throws Exception
	{
		final Input[] input = new Input[1];
		final long start = System.nanoTime();
		final var result = AcademyNativeEpisode.runBootstrapped(recipe, baseline, AcademyKnowledge.empty(), () -> false, objective,
			objective.arm(baseline), frame -> input[0] = frame);
		return new Arm(result, input[0], System.nanoTime() - start);
	}

	private static void verifyWrongDriver(Objective objective, Input input)
	{
		final var different = new Input(input.driver() + "x", input.relation(), input.frame(), input.rosterSources());
		require(AcademyTacticalProjection.evaluate(objective, different).status() == Status.UNAVAILABLE_FRAME, "refuse cross-fixture reuse");
	}

	private static void verifyPressure(Objective objective, Input input, AcademyTacticalProjection.Comparison prediction)
	{
		final var roster = input.rosterSources();
		final var pressure = prediction.pressure();
		require(roster.size() == objective.rightSize() && roster.stream().allMatch(PhantomTacticalCombat.Source::incoming)
			&& roster.stream().filter(PhantomTacticalCombat.Source::primary).count() == 1
			&& Double.isFinite(pressure.difference()) && pressure.first().decision().first().id() == objective.first()
			&& pressure.second().decision().first().id() == objective.second(), "both model arms use the actual opponent roster");
		final var missing = new Input(input.driver(), input.relation(), input.frame(), List.of(roster.getFirst()));
		final var incomplete = AcademyTacticalProjection.evaluate(objective, missing);
		require(incomplete.difference() == prediction.difference()
			&& incomplete.pressure().status() == AcademyTacticalProjection.PressureStatus.ROSTER_UNAVAILABLE,
			"an incomplete roster preserves the nominal probe and stays unknown");
	}

	private static void benchmark(List<Probe> probes)
	{
		final var bean = ManagementFactory.getThreadMXBean();
		final int repetitions = 1000;
		final long wall = System.nanoTime(), cpu = bean.getCurrentThreadCpuTime();
		for (int i = 0; i < repetitions; i++)
		{
			for (var probe : probes)
			{
				require(AcademyTacticalProjection.evaluate(probe.objective(), probe.input()).equals(probe.expected()), "repeatable DB-free model");
			}
		}
		System.out.printf(Locale.ROOT, "ACADEMY_072_TACTICAL_BENCH evaluations=%d wallNs=%d cpuNs=%d nativeRowsAdded=0%n",
			repetitions * probes.size(), System.nanoTime() - wall, bean.getCurrentThreadCpuTime() - cpu);
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }

	private AcademyTacticalModelChecks() { }
}
