package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Measures whole scene reservations when an exact component shares FIT with another native product. */
public final class AcademyMixedFitChecks
{
	private static final String SCHEMA = "ACADEMY_MIXED_FIT_BENCHMARK/1";
	private static final int EPISODE_LIMIT = 100;
	private static final String RAW_CLOCK = "-1:INTRINSIC:Cast:CLOCK:CAST_TO_IMPACT_MS:OWNER";
	private static final String HIT = "-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET";

	private record Subject(String id, String fixture, boolean exact) { }
	private record Measurement(Result result, String pin, long wall, long cpu) { }

	private static final class Arm
	{
		private final AcademyAdaptivePlanner planner;
		private final Map<String, Integer> scenes = new TreeMap<>();
		private int jobs;
		private long wall;
		private long cpu;

		private Arm(AcademyAdaptivePlanner planner) { this.planner = planner; }

		private Job next()
		{
			return planner.nextFitProbe(jobs, 1).stream().findFirst().orElse(null);
		}

		private void accept(Job job, Measurement measured)
		{
			planner.accept(job, measured.result(), measured.pin());
			scenes.merge(AcademyObjectivePlan.decode(job.objectiveId()).fixturePin(), 1, Integer::sum);
			jobs++;
			wall += measured.wall();
			cpu += measured.cpu();
		}
	}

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
		require(args.length == 10 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <geo> <engine SHA> <stock SHA> <source069> <programme> <index SHA> <cast ID> <bow ID> <output name>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[1]));
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo)
			&& AcademyKnowledge.enginePin().equals(args[2]) && AcademyKnowledge.stockPin(stock, true).equals(args[3])
			&& args[9].matches("[a-z0-9-]{1,32}"), "owned paths and input pins");
		final var wanted = Set.of(args[7], args[8]);
		final var fixtures = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[5]), o -> wanted.contains(o.id()), (o, recipe) ->
		{
			if (recipe != null) { fixtures.put(o.id(), recipe); }
		});
		require(accepted.index().equals(args[6]) && fixtures.keySet().equals(wanted), "pinned non-holdout fixtures");
		final String trainer = AcademyCampaign.trainerPin();
		final Path archive = AcademyCampaign.plain(Path.of(args[4]));
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final var legacy = AcademyStockDebit071.auditedRules(stock, archive);
		final var candidate = AcademyStockDebit071.auditedRules072(stock, archive);
		final var probes = new ArrayList<Subject>();
		final var recipes = new HashMap<String, Recipe>();
		long seed = 729451L;
		for (String id : List.of(args[7], args[8]))
		{
			final var driver = AcademyObjectivePlan.decode(id);
			final var base = fixtures.get(id);
			require(driver.component() && driver.single() && driver.matchesFixture(base), "exact stock acquisition context");
			recipes.put(driver.fixturePin(), base);
			final Recipe recipe = Job.schedule(base, seed++, base.durationSeconds(), false, false);
			final var scout = AcademyScenario066.runBootstrapped(recipe, driver, 0, AcademyKnowledge.empty(), () -> false);
			require(scout.outcome().equals("MEASURED"), "native discovery for benchmark " + id + " " + scout.outcome());
			final boolean cast = id.equals(args[7]);
			final String known = cast ? AcademyOwnerMp072.component(driver, scout) : AcademyStockDebit071.projectileComponent(driver, scout);
			final String empirical = scout.opening().relation() + "!" + (cast ? RAW_CLOCK : HIT);
			final Map<String, Double> values = AcademyAdaptivePlanner.componentValues(driver, scout);
			require(values.containsKey(known) && values.containsKey(empirical)
				&& legacy.proof(driver, scout, known, values.get(known)).isEmpty()
				&& !candidate.proof(driver, scout, known, values.get(known)).isEmpty()
				&& candidate.proof(driver, scout, empirical, values.get(empirical)).isEmpty(), "genuine exact and native-only obligations");
			probes.add(new Subject(AcademyAdaptivePlanner.discoveredComponent(driver, known), driver.fixturePin(), true));
			probes.add(new Subject(AcademyAdaptivePlanner.discoveredComponent(driver, empirical), driver.fixturePin(), false));
		}
		final var ids = probes.stream().map(Subject::id).toList();
		final int seconds = recipes.values().stream().mapToInt(Recipe::durationSeconds).max().orElseThrow();
		final var limits = new Limits(EPISODE_LIMIT, 1, Math.max(6, seconds), 600, 32, 512, 8, 729453L,
			List.of("coliseum", "giran"), List.of("ordinary"), ids, true, true, true);
		final String pin = PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + trainer + "\n" + accepted.index() + "\n" + limits.encode());
		final var control = arm(limits, ids, recipes, pin, legacy);
		final var modeled = arm(limits, ids, recipes, pin, candidate);
		int shared = 0;
		while (true)
		{
			final Job a = control.next(), b = modeled.next();
			if (a == null && b == null) { break; }
			if (a != null && b != null && a.encode().equals(b.encode()))
			{
				final var measured = measure(a, pin);
				control.accept(a, measured);
				modeled.accept(b, measured);
				shared++;
			}
			else
			{
				if (a != null) { control.accept(a, measure(a, pin)); }
				if (b != null) { modeled.accept(b, measure(b, pin)); }
			}
		}
		AcademyActors.requireIdle(world);
		StockCombatTrainingCapture.requireDatabaseFree();
		final var out = new StringBuilder(SCHEMA + "\n");
		row(out, "engine", args[2]);
		row(out, "trainer", trainer);
		row(out, "stock", args[3]);
		row(out, "acceptedIndex", accepted.index());
		row(out, "course069", AcademyStockDebit071.TERMINAL_069);
		row(out, "setupJobsExcluded", fixtures.size());
		row(out, "sharedMeasuredJobs", shared);
		row(out, "actualMeasuredJobs", control.jobs + modeled.jobs - shared);
		row(out, "jobsDeltaControlMinusCandidate", control.jobs - modeled.jobs);
		for (var subject : probes)
		{
			final var oldState = control.planner.checkpoint().get(subject.id());
			final var newState = modeled.planner.checkpoint().get(subject.id());
			require(oldState != null && newState != null && !oldState.terminal() && oldState.phase() == Phase.QUALIFICATION,
				"control completes original FIT");
			if (subject.exact())
			{
				final var merged = AcademyProgram070.mergeTrial(null, subject.id(), newState, Map.of(), Set.of());
				require(merged.exact() && newState.phase() == Phase.FIT, "real first evidence accepted by the continuation reader");
			}
			else { require(!newState.terminal() && newState.phase() == Phase.QUALIFICATION, "neighbor still completes native FIT"); }
			row(out, "subject", subject.id(), oldState.phase(), subject.exact() ? "STOCK_EXACT" : newState.phase());
		}
		require(control.planner.witnesses().isEmpty() && modeled.planner.witnesses().isEmpty() && shared >= 2, "no published evidence or unstaged phases");
		row(out, "arm", "control", control.jobs, control.wall, control.cpu);
		row(out, "arm", "candidate", modeled.jobs, modeled.wall, modeled.cpu);
		control.scenes.forEach((fixture, jobs) -> row(out, "cohort", fixture, jobs, modeled.scenes.get(fixture)));
		row(out, "parallelWorkers", 1);
		row(out, "qualificationJobs", 0);
		row(out, "blindJobs", 0);
		row(out, "verifiedRows", 0);
		Files.writeString(root.resolve(args[9] + ".tsv"), out, StandardOpenOption.CREATE_NEW);
		System.out.printf(Locale.ROOT, "ACADEMY_072_MIXED_FIT control=%d candidate=%d shared=%d native=%d "
			+ "controlMs=%.2f candidateMs=%.2f controlCpuMs=%.2f candidateCpuMs=%.2f verifiedRows=0%n",
			control.jobs, modeled.jobs, shared, control.jobs + modeled.jobs - shared,
			control.wall / 1e6, modeled.wall / 1e6, control.cpu / 1e6, modeled.cpu / 1e6);
	}

	private static Arm arm(Limits limits, List<String> ids, Map<String, Recipe> recipes, String pin,
		AcademyStockDebit071.Rules rules) throws IOException
	{
		final var planner = new AcademyAdaptivePlanner(limits, ids, null, Set.of(), recipes);
		planner.bindExactDebit(rules);
		planner.restore(Map.of(), pin, AcademyContinuation.EMPTY);
		return new Arm(planner);
	}

	private static Measurement measure(Job job, String pin) throws Exception
	{
		require(job.phase() == Phase.FIT && !job.recipe().holdout(), "FIT-only benchmark");
		final var process = ProcessHandle.current();
		final long cpu = process.info().totalCpuDuration().orElse(Duration.ZERO).toNanos();
		final long start = System.nanoTime();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()),
			0, AcademyKnowledge.empty(), () -> false);
		final long elapsed = System.nanoTime() - start;
		final long used = process.info().totalCpuDuration().orElse(Duration.ZERO).toNanos() - cpu;
		return new Measurement(result, PhantomCombatScenarioGenerator.digest(AcademyCampaignWorker.encode(pin, job, result)), elapsed, used);
	}

	private static void row(StringBuilder out, Object... fields)
	{
		out.append(String.join("\t", Arrays.stream(fields).map(Object::toString).toList())).append('\n');
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }

	private AcademyMixedFitChecks() { }
}
