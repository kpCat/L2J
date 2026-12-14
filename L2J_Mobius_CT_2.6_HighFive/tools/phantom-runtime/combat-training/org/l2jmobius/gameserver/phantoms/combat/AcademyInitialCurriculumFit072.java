package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** A small FIT batch uses the existing native episodes and result codec under the candidate plan. */
public final class AcademyInitialCurriculumFit072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_CURRICULUM_FIT/1";

	private record Order(Execution execution, Objective objective, String fixture, int replicate, long seed, int seconds, String units) { }
	private record Block(Order order, Recipe recipe)
	{
		Job job(boolean first)
		{
			return new Job(0, 0, order.replicate(), order.execution().arms() == 2 && first,
				Job.schedule(recipe, order.seed(), order.seconds(), false, false),
				Phase.FIT, order.objective().id());
		}

		boolean stockFirst() { return (order.seed() & 1) == 0; }
	}

	public static void main(String[] args)
	{
		final boolean nativeRun = args.length > 0 && args[0].equals("--observe-fit");
		int exit = 1;
		try
		{
			run(args, nativeRun);
			ThreadPool.shutdown();
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure)
		{
			failure.printStackTrace(System.err);
		}
		System.exit(exit);
	}

	private static void run(String[] args, boolean nativeRun) throws Exception
	{
		require(args.length == 11 && (nativeRun || args[0].equals("--read-fit"))
			&& args[7].matches("[a-f0-9]{64}") && args[10].matches("[a-z][a-z0-9-]{0,39}"),
			"--read-fit|--observe-fit <owned run> <initial plan> <plan SHA> <programme> <Geo> <exact trainer SHA> <unit> <offset> <limit> <output>");
		final int offset = Integer.parseInt(args[8]), limit = Integer.parseInt(args[9]);
		require(offset >= 0 && limit >= 1 && limit <= AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT),
			"bounded first-stage batch");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var plan = AcademyCampaign.plain(Path.of(args[2]));
		final var program = AcademyCampaign.plain(Path.of(args[4]));
		require(plan.startsWith(root) && !plan.equals(root), "owned plan");
		final var summary = manifest(plan, args[3], AcademyInitialCurriculum072.SCHEMA);
		final String index = field(summary, "index");
		require(field(summary, "compiler").equals(args[6]) && AcademyCampaign.trainerPin().equals(args[6])
			&& digest(program.resolve("index.tsv")).equals(index), "exact trainer and accepted input");
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[5]));
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned FIT environment");
		require(field(summary, "environment").equals(String.join("\t", AcademyKnowledge.enginePin(),
			AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "exact FIT environment");
		final var orders = fitOrders(table(plan, summary, "initial-orders.tsv"), index, args[7], offset, limit);
		final var pvpFrames = table(plan, summary, "pvp-frames.tsv");
		final var output = root.resolve(args[10]);
		require(Files.notExists(output, NOFOLLOW_LINKS), "new initial FIT result");
		if (!nativeRun)
		{
			AcademyCampaign.loadCatalogueStock(game, true);
			final var blocks = boundBlocks(program, index, orders, pvpFrames);
			try (var out = writer(output))
			{
				row(out, SCHEMA, args[3], index, args[6], "REQUEST_ONLY");
				for (var block : blocks)
				{
					row(out, block.order().execution(), block.order().fixture(), block.order().units(), block.job(block.stockFirst()).encode());
					if (block.order().execution().arms() == 2)
					{ row(out, block.order().execution(), block.order().fixture(), block.order().units(), block.job(!block.stockFirst()).encode()); }
				}
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}

		System.setProperty("phantom.academy.root", root.toString());
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			final var bank = root.resolve("initial-fit-observations");
			if (Files.notExists(bank, NOFOLLOW_LINKS)) { Files.createDirectory(bank); }
			AcademyCampaign.plain(bank);
			AcademyActors.bootstrap(game, geo);
			final var blocks = boundBlocks(program, index, orders, pvpFrames);
			final var idle = AcademyActors.idleBaseline();
			final var pending = root.resolve(args[10] + ".pending");
			try (var out = writer(pending))
			{
				row(out, SCHEMA, args[3], index, args[6], "NATIVE_FIT_ONLY");
				row(out, "driver", "fixture", "units", "firstNative", "secondNative", "admission", "pairedUtilityDelta", "modelProjection",
					"modeledDelta", "pressureStatus", "credit");
				for (var block : blocks)
				{
					final var first = observe(bank, args[3], block, block.stockFirst(), idle);
					final var objective = block.order().objective();
					if (block.order().execution().arms() == 1)
					{
						row(out, objective.id(), block.order().fixture(), block.order().units(), first.pin(), "-",
							first.result().outcome(), "-", "-", "-", "-", "NONE");
						continue;
					}
					String gate = AcademyAdaptivePlanner.firstArmRefusal(objective, block.stockFirst(), first.result());
					final var second = gate.isEmpty() ? observe(bank, args[3], block, !block.stockFirst(), idle) : null;
					if (second != null) { gate = AcademyAdaptivePlanner.firstArmRefusal(objective, !block.stockFirst(), second.result()); }
					if (second != null && gate.isEmpty() && (!first.result().opening().initial().equals(second.result().opening().initial())
						|| !first.result().opening().relation().equals(second.result().opening().relation())))
					{ gate = "UNMATCHED_PAIR"; }
					final var stock = block.stockFirst() ? first : second;
					final var alternative = block.stockFirst() ? second : first;
					final Object delta = gate.isEmpty() ? AcademyAdaptivePlanner.utility(objective, alternative.result())
						- AcademyAdaptivePlanner.utility(objective, stock.result()) : "-";
					row(out, objective.id(), block.order().fixture(), block.order().units(), stock == null ? "-" : stock.pin(),
						alternative == null ? "-" : alternative.pin(), gate.isEmpty() ? "MATCHED" : gate, delta,
						first.forecast().status(), first.forecast().delta(), first.forecast().pressure(), "NONE");
				}
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			require(Files.notExists(output, NOFOLLOW_LINKS), "new FIT result was not replaced");
			Files.move(pending, output, StandardCopyOption.ATOMIC_MOVE);
		}
	}

	private static List<Order> fitOrders(Path table, String index, String unit, int offset, int limit) throws IOException
	{
		final var selected = new ArrayList<Order>();
		try (var in = reader(table))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "initial curriculum work columns");
			for (String line; (line = in.readLine()) != null && selected.size() < limit;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "initial curriculum order");
				if (!f[0].equals("FIT")) { break; }
				if (!List.of(f[8].split(",")).contains(unit) || offset-- > 0) { continue; }
				final var execution = Execution.valueOf(f[1]);
				final var objective = AcademyObjectivePlan.decode(f[2]);
				final int replicate = Integer.parseInt(f[4]);
				final long seed = Long.parseLong(f[5]);
				require(objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[3])
					&& Integer.parseInt(f[6]) == execution.arms() && replicate >= 0
					&& seed == AcademyInitialCurriculum072.orderSeed(index, Stage.FIT, execution, f[3], f[2], replicate),
					"phase-local reservation with original holdouts sealed");
				selected.add(new Order(execution, objective, f[3], replicate, seed, Integer.parseInt(f[7]), f[8]));
			}
		}
		require(!selected.isEmpty(), "FIT reservation for this proof unit");
		return List.copyOf(selected);
	}

	private static List<Block> boundBlocks(Path program, String index, List<Order> orders, Path pvpFrames) throws IOException
	{
		final var selected = new HashMap<String, Order>();
		final var recipes = new HashMap<String, Recipe>();
		for (var order : orders)
		{
			final var prior = selected.putIfAbsent(order.objective().id(), order);
			require(prior == null || prior.execution() == order.execution() && prior.fixture().equals(order.fixture()), "replicate of the same FIT input");
		}
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		final var baseline = AcademyProgram070.visitDriverRecipes(program, objective ->
			selected.containsKey(objective.id()) && selected.get(objective.id()).execution() != Execution.PVP_COMPARISON,
			(objective, recipe) ->
			{
				if (recipe == null) { return; }
				require(!observed.contains(objective.id()), "accepted legacy visits are retained and protected");
				recipes.put(objective.id(), recipe);
			});
		require(baseline.index().equals(index), "accepted boundary while assembling requests");
		if (orders.stream().anyMatch(order -> order.execution() == Execution.PVP_COMPARISON))
		{
			try (var in = reader(pvpFrames))
			{
				header(in, "driver", "fixture", "stage", "actorSource", "opponentSource", "opponentComposition", "fixtureJob");
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", 7);
					require(f.length == 7, "PvP frame columns");
					if (!f[2].equals("FIT") || !selected.containsKey(f[0])) { continue; }
					require(selected.get(f[0]).execution() == Execution.PVP_COMPARISON
						&& recipes.putIfAbsent(f[0], Job.decode(f[6]).recipe()) == null, "sealed FIT PvP frame");
				}
			}
		}
		final var result = new ArrayList<Block>();
		for (var order : orders)
		{
			final var recipe = recipes.get(order.objective().id());
			require(recipe != null && !recipe.holdout() && Job.fixturePin(recipe).equals(order.fixture())
				&& recipe.durationSeconds() == order.seconds(), "exact native recipe with the reserved duration");
			result.add(new Block(order, recipe));
		}
		return List.copyOf(result);
	}

	private record Forecast(String status, String delta, String pressure)
	{
		static Forecast of(Objective objective, AcademyTacticalProjection.Input input)
		{
			final var projected = AcademyTacticalProjection.evaluate(objective, input);
			requireFinite(projected);
			return new Forecast(projected.status().name(), Double.isFinite(projected.difference()) ? Double.toHexString(projected.difference()) : "-",
				projected.pressure() == null ? "-" : projected.pressure().status().name());
		}

		private static void requireFinite(AcademyTacticalProjection.Comparison projected)
		{
			if (projected.status() == AcademyTacticalProjection.Status.PROJECTED && !Double.isFinite(projected.difference()))
			{ throw new IllegalStateException("ACADEMY_INITIAL_NONFINITE_PROJECTION"); }
		}

		String encode() { return String.join("\t", "projection", status, delta, pressure) + "\n"; }
	}

	private record Observation(String pin, Result result, Forecast forecast) { }

	private static Observation observe(Path bank, String plan, Block block, boolean first, AcademyActors.WorldBaseline idle) throws Exception
	{
		final var job = block.job(first);
		final String stem = PhantomCombatScenarioGenerator.digest(plan + "\n" + block.order().execution() + "\n" + job.encode());
		final var recorded = bank.resolve(stem + ".tsv");
		if (Files.notExists(recorded, NOFOLLOW_LINKS))
		{
			final var claim = bank.resolve(stem + ".claim");
			require(Files.notExists(claim, NOFOLLOW_LINKS), "prior native claim requires recovery");
			Files.createFile(claim);
			final var recipe = job.recipe();
			final var objective = block.order().objective();
			final Result result;
			final Forecast forecast;
			if (block.order().execution() == Execution.PRIMITIVE)
			{
				result = AcademyScenario066.runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, true);
				forecast = new Forecast("-", "-", "-");
			}
			else
			{
				final var episode = AcademyTacticalModelChecks.arm(objective, recipe, job.baseline());
				result = episode.nativeResult();
				forecast = Forecast.of(objective, episode.input());
			}
			AcademyActors.requireIdle(idle);
			StockCombatTrainingCapture.requireDatabaseFree();
			final String body = AcademyCampaignWorker.encode(plan, job, result);
			AcademyCampaignWorker.decode(body, plan, job);
			AcademyCourseStorage.seal(recorded, CombatTrainingCourseLedger.seal(forecast.encode() + body), AcademyCampaign.RESULT_LIMIT + 256);
		}
		final var sealed = AcademyCampaign.plain(recorded);
		require(Files.size(sealed) <= AcademyCampaign.RESULT_LIMIT + 256, "bounded FIT observation");
		final String raw = CombatTrainingCourseLedger.checked(Files.readString(sealed));
		final int newline = raw.indexOf('\n');
		require(newline > 0, "separate projection and native result");
		final var prediction = raw.substring(0, newline).split("\t", -1);
		require(prediction.length == 4 && prediction[0].equals("projection"), "sealed projection columns");
		final var result = AcademyCampaignWorker.decode(raw.substring(newline + 1), plan, job);
		return new Observation(digest(sealed), result, new Forecast(prediction[1], prediction[2], prediction[3]));
	}

	private AcademyInitialCurriculumFit072() { }
}
