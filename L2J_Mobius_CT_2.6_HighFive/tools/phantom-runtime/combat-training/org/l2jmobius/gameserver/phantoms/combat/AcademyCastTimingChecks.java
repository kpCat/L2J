package org.l2jmobius.gameserver.phantoms.combat;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Independent native scheduling probes. The raw wall-clock atom still follows the existing gates. */
public final class AcademyCastTimingChecks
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
		final boolean certify = args.length == 11 && args[6].equals("--certify");
		final boolean historical = args.length == 8 && args[6].equals("--historical");
		require((certify || historical || args.length == 9 && args[6].equals("--native")) && Boolean.getBoolean("phantom.academy.standalone"),
			"<run> <geo> <engine SHA> <stock SHA> <programme> <index SHA> --native <inline ID> <timed ID>"
				+ " or --historical <timed ID> or --certify <inline ID> <timed ID> <Geo SHA> <output name>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[1]));
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo)
			&& AcademyKnowledge.enginePin().equals(args[2]) && AcademyKnowledge.stockPin(stock, true).equals(args[3]), "input pins");
		final Path output = certify ? root.resolve(args[10] + ".tsv") : null;
		if (certify)
		{
			require(args[10].matches("[a-z][a-z0-9-]{0,39}") && !Files.exists(output, LinkOption.NOFOLLOW_LINKS)
				&& AcademyOrdinaryGeometry.fingerprint(geo).equals(args[9]), "new owned evidence output and Geo pin");
		}
		final int end = historical ? 8 : 9;
		final var wanted = Set.of(Arrays.copyOfRange(args, 7, end));
		final var recipes = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[4]), o -> wanted.contains(o.id()), (o, recipe) ->
		{
			if (recipe != null && !recipe.holdout() && o.blindFixturePin().isEmpty() && o.matchesFixture(recipe)) { recipes.put(o.id(), recipe); }
		});
		require(accepted.index().equals(args[5]) && recipes.keySet().equals(wanted) && AcademyCastTiming072.available() != historical,
			"pinned non-holdout fixtures and engine capability");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final var samples = new ArrayList<AcademyCastWork072.Sample>();
		for (int i = 7; i < end; i++)
		{
			final var mode = i == 7 ? AcademyCastTiming072.Mode.INLINE : AcademyCastTiming072.Mode.QUEUED_TIMED_LAUNCH;
			probe(args[i], recipes.get(args[i]), historical ? null : mode, 74100L + 16L * i, samples);
		}
		if (!historical)
		{
			shortNative(samples);
			cancelledAndRepeated();
		}
		AcademyActors.requireIdle(world);
		StockCombatTrainingCapture.requireDatabaseFree();
		if (certify) { AcademyCastWork072.write(output, accepted.index(), args[2], args[3], args[9], samples); }
	}

	private static void shortNative(List<AcademyCastWork072.Sample> samples) throws Exception
	{
		double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
		for (int sample = 0; sample < 3; sample++)
		{
			try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.ADVENTURER.getId() }, new int[0], 81, 1,
				74317L + sample, "good", 0, 32, WeaponType.DAGGER))
			{
				final var actor = scene.left().getFirst();
				final var target = scene.monsters().getFirst();
				final var rank = AcademyTactics.trainingSkill(actor, 821);
				final var forecast = AcademyMechanisticModel.castTiming(actor, rank).orElseThrow();
				require(forecast.advertisedMillis() > 0 && forecast.advertisedMillis() < forecast.requestedMillis(),
					"stock Shadow Step lands below the client lead time " + forecast);
				require(rank.checkCondition(actor, target, false, false), "lawful stock short cast");
				try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, target, rank, Set.of(actor, target), AcademyActions::arenaPath))
				{
					PlayerNativeWork.run(actor, "ACADEMY_CAST_CLOCK_SHORT", () ->
					{
						actor.setTarget(target);
						require(actor.useMagic(rank, false, false), "native short cast dispatched");
					});
					final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
					while (!trace.primaryCastFinished() && System.nanoTime() < deadline) { Thread.sleep(10); }
					final var metrics = AcademyCastTiming072.capture(java.util.Optional.of(forecast), trace, actor, rank, trace.atoms());
					require(metrics.containsKey(AcademyCastTiming072.MODE)
						&& metrics.get(AcademyCastTiming072.MODE) == AcademyCastTiming072.Mode.QUEUED_ZERO_LAUNCH.ordinal()
						&& metrics.get(AcademyCastTiming072.LAUNCH) == 0
						&& metrics.get(AcademyCastTiming072.IMPACT) == forecast.requestedMillis(), "actual zero launch delay followed by timed impact");
					samples.add(AcademyCastWork072.Sample.observed(AcademyCastTiming072.Mode.QUEUED_ZERO_LAUNCH,
						"coliseum/adventurer/81/dagger/821:1", 74317L + sample, metrics));
					final double residual = metrics.get(AcademyCastTiming072.WALL) - forecast.requestedMillis();
					min = Math.min(min, residual);
					max = Math.max(max, residual);
				}
			}
		}
		System.out.printf(Locale.ROOT, "ACADEMY_072_CAST_CLOCK mode=QUEUED_ZERO_LAUNCH rank=821:1 requestedMs=%d frames=3 "
			+ "wallResidualMs=%.3f..%.3f verifiedRows=0%n", Creature.scheduledCastImpactMillis(1), min, max);
	}

	private static void probe(String id, Recipe base, AcademyCastTiming072.Mode expected, long seed, List<AcademyCastWork072.Sample> samples) throws Exception
	{
		final var objective = AcademyObjectivePlan.decode(id);
		require(objective.component() && objective.single() && objective.itemId() == 0 && objective.linkedSource().isEmpty(),
			"exact intended primitive");
		final int runs = expected == null ? 1 : 3;
		double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
		int programmed = -1;
		for (int sample = 0; sample < runs; sample++)
		{
			final var recipe = Job.schedule(base, seed + sample, base.durationSeconds(), false, false);
			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false);
			require(result.outcome().equals("MEASURED"), "native cast " + id + " " + result.outcome());
			final var metrics = result.metrics();
			final var clocks = result.atoms().stream().filter(atom -> atom.phase().equals("CLOCK")
				&& atom.operation().equals("CAST_TO_IMPACT_MS") && atom.sourceId() == atom.ownerId()).toList();
			require(clocks.size() == 1 && clocks.getFirst().after() > 0, "existing elapsed clock atom");
			if (expected == null)
			{
				require(!metrics.containsKey(AcademyCastTiming072.PROGRAMMED), "historical engine preserves the raw clock");
				System.out.printf(Locale.ROOT, "ACADEMY_072_CAST_CLOCK_HISTORICAL rawMs=%.3f model=UNAVAILABLE%n", clocks.getFirst().after());
				return;
			}
			require(metrics.containsKey(AcademyCastTiming072.MODE), "native scheduling arguments recorded");
			final double advertised = metrics.get(AcademyCastTiming072.ADVERTISED), launch = metrics.get(AcademyCastTiming072.LAUNCH);
			final double impact = metrics.get(AcademyCastTiming072.IMPACT), model = metrics.get(AcademyCastTiming072.PROGRAMMED);
			final double wall = metrics.get(AcademyCastTiming072.WALL);
			require(AcademyCastTiming072.matchesRequestedDelay(metrics) && wall == clocks.getFirst().after()
				&& metrics.get(AcademyCastTiming072.MODE) == expected.ordinal(),
				"model and native phase parity " + id + " expected " + expected + " advertised " + advertised
					+ " model " + model + " launch " + launch + " impact " + impact + " mode " + metrics.get(AcademyCastTiming072.MODE));
			require(switch (expected)
			{
				case INLINE -> advertised == 0 && launch == 0 && impact == 0;
				case QUEUED_ZERO_LAUNCH -> advertised > 0 && advertised < impact && launch == 0;
				case QUEUED_TIMED_LAUNCH -> launch > 0 && advertised == launch + impact;
			}, "selected phase boundary");
			samples.add(AcademyCastWork072.Sample.observed(expected, id, recipe.seed(), metrics));
			programmed = (int) model;
			min = Math.min(min, wall - model);
			max = Math.max(max, wall - model);
		}
		System.out.printf(Locale.ROOT, "ACADEMY_072_CAST_CLOCK mode=%s rank=%d:%d requestedMs=%d frames=%d "
			+ "wallResidualMs=%.3f..%.3f verifiedRows=0%n", expected, objective.first(), objective.firstRank(), programmed, runs, min, max);
	}

	private static void cancelledAndRepeated() throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.CLERIC.getId() }, new int[0], 39, 1,
			74217L, "ordinary", 0, 32))
		{
			final var actor = scene.left().getFirst();
			final var rank = AcademyTactics.trainingSkill(actor, 1040);
			final var forecast = AcademyMechanisticModel.castTiming(actor, rank).orElseThrow();
			require(forecast.requestedMillis() > 400 && Creature.scheduledCastImpactMillis(0) == 0
				&& Creature.scheduledCastImpactMillis(1) == 400, "stock boundaries");
			final var bean = ManagementFactory.getThreadMXBean();
			final long cpu = bean.getCurrentThreadCpuTime(), wall = System.nanoTime();
			for (int i = 0; i < 4096; i++)
			{
				require(AcademyMechanisticModel.castTiming(actor, rank).orElseThrow().equals(forecast), "pure replay of a fixed caster state");
			}
			System.out.printf(Locale.ROOT, "ACADEMY_072_CAST_CLOCK_BENCH evaluations=4096 wallNs=%d cpuNs=%d%n",
				System.nanoTime() - wall, bean.getCurrentThreadCpuTime() - cpu);
			try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, actor, rank, Set.of(actor), AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(actor, "ACADEMY_CAST_CLOCK_CANCEL", () ->
				{
					actor.setTarget(actor);
					actor.doCast(rank, actor, List.of(actor));
					require(actor.isCastingNow(), "native cast queued");
					actor.abortCast();
				});
				require(trace.completedCastSchedule() == null && trace.atoms().stream().noneMatch(a -> a.operation().equals("CAST_TO_IMPACT_MS")),
					"cancelled cast has no completed scheduler observation");
				System.out.println("ACADEMY_072_CAST_CLOCK_CANCEL completedSchedule=false nativeImpact=false");
			}
		}
	}

	private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }

	private AcademyCastTimingChecks() { }
}
