package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072.Step;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Shares one normal-enchant transition qualification across stock paths composed of those transitions. */
public final class AcademyEnchantKernel072
{
	private static final String SCHEMA = "ACADEMY_ENCHANT_KERNEL/1";
	private static final String NATIVE = "ACADEMY_ENCHANT_KERNEL_NATIVE/1";
	private static final String REQUESTS = "enchant-requests.tsv", LAWS = "enchant-kernel-laws.tsv";
	private static final int TRIALS = 16;
	private static final int STRATA = 6;
	private static final String[] COLUMNS = { "stage", "stratum", "driver", "fixture", "input", "law", "step", "trials" };
	private static final String[] ROWS = { "stage", "stratum", "fixture", "ordinal", "before", "after", "spentSp", "spentAdena", "spentBook" };

	private record Law(int failure, List<Step> steps, String encoded) { }
	private record Input(int profession, int level, int skill, int finish)
	{
		static Input read(String value) throws IOException
		{
			require(value.matches("0:[0-9]+:[0-9]+:[0-9]+:[0-9]+"), "a single opening-owner rank");
			final String[] f = value.split(":");
			return new Input(Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]));
		}

		String profile(boolean subclass) { return subclass ? skill + ":" + level : Integer.toString(profession); }
	}
	private record Probe(int stratum, String driver, String fixture, String input, String law, int failure, Step step) { }
	private record Reservation(String pin, String index, String environment, String enchant, Set<String> laws,
		Map<Stage, List<Probe>> stages, boolean subclass)
	{
	}
	record Qualified(String enchant, Set<String> laws, String proof, int attempts, boolean subclass)
	{
		static final Qualified NONE = new Qualified("-", Set.of(), "-", 0, false);
	}
	private record Draw(double probability, boolean succeeded) implements AcademyBasicCalibration072.Roll { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			require(Boolean.getBoolean("phantom.academy.standalone"), "standalone enchant kernel");
			DatabaseFactory.disableForProcess();
			if (args.length == 7 && (args[0].equals("--plan") || args[0].equals("--plan-subclass"))) { plan(args, args[0].equals("--plan-subclass")); }
			else if (args.length == 7 && args[0].equals("--native")) { probe(args); }
			else if (args.length == 5 && args[0].equals("--inspect"))
			{
				final var plan = reservation(Path.of(args[1]), args[2]);
				final var result = qualified(plan, Path.of(args[3]), args[4]);
				System.out.printf("ACADEMY_ENCHANT_KERNEL laws=%d attempts=%d%n", result.laws().size(), result.attempts());
			}
			else
			{
				throw new IOException("--plan|--plan-subclass <run> <output> <enchant work> <SHA> <conditioned work> <SHA>"
					+ " | --native <run> <plan> <SHA> <programme> <geo> <output>"
					+ " | --inspect <plan> <SHA> <receipt> <SHA>");
			}
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			if (args.length > 0 && args[0].equals("--native")) { ThreadPool.shutdown(); }
			System.exit(exit);
		}
	}

	static boolean subclassBook(int profession)
	{
		final var clazz = PlayerClass.getPlayerClass(profession);
		return clazz != null && clazz.equalsOrChildOf(PlayerClass.INSPECTOR);
	}

	private static void plan(String[] args, boolean subclass) throws IOException
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path enchant = AcademyCampaign.plain(Path.of(args[3])), conditioned = AcademyCampaign.plain(Path.of(args[5]));
		require(args[2].matches("[a-z][a-z0-9-]{0,39}"), "new kernel plan");
		final var source = manifest(enchant, args[4], AcademyEnchantWork072.SCHEMA);
		final var ranked = manifest(conditioned, args[6], "ACADEMY_CONDITIONED_DISCOVERY/1");
		final String index = field(source, "index");
		final String environment = field(ranked, "environment");
		require(field(ranked, "index").equals(index) && field(ranked, "sourceEnchant").equals(args[4])
			&& environment.startsWith(field(source, "engine") + "\t" + field(source, "stock") + "\t"), "same stock path and index");
		final var laws = laws(table(enchant, source, AcademyEnchantWork072.LAWS));
		final var scopedLaws = new HashSet<String>();
		final var sample = new ArrayList<Map<String, Probe>>(STRATA);
		for (int i = 0; i < STRATA; i++) { sample.add(new HashMap<>()); }
		int drivers = 0, members = 0, stepsCovered = 0;
		try (var in = reader(table(conditioned, ranked, "conditioned-discovery.tsv.gz")))
		{
			header(in, "driver", "fixture", "priorOpeningWork", "acquisitionInputs", "orderedLaws",
				"leastRankSuccessPerOriginalStart", "probeSeed", "courseCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && f[7].equals("NONE"), "original conditioned work without course credit");
				drivers++;
				{
					final String[] inputs = f[3].split(",", -1), paths = f[4].split(",", -1);
					require(inputs.length == paths.length, "one stock path per rank provider");
					boolean relevant = false;
					for (int i = 0; i < paths.length; i++)
					{
						final String[] values = inputs[i].split(":", -1);
						require(values.length == 5 && laws.containsKey(paths[i]), "complete subclass dependency source");
						if (subclassBook(Integer.parseInt(values[1])) == subclass) { scopedLaws.add(paths[i]); relevant = true; }
					}
					if (relevant) { members++; }
				}
				if (!f[3].matches("0:[0-9]+:[0-9]+:[0-9]+:[0-9]+")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				if (objective.domain() != 'o' || objective.leftSize() != 1 || objective.rightSize() != 1
					|| objective.itemId() != 0 || !objective.linkedSource().isEmpty()) { continue; }
				final var input = Input.read(f[3]);
				if (subclassBook(input.profession()) != subclass) { continue; }
				final var law = laws.get(f[4]);
				require(law != null && input.finish() == law.steps().getLast().rank() && objective.blindFixturePin().isEmpty()
					&& objective.fixturePin().equals(f[1]), "original non-holdout rank context");
				for (var step : law.steps())
				{
					final int stratum = stratum(step);
					sample.get(stratum).merge(f[3], new Probe(stratum, f[0], f[1], f[3], f[4], law.failure(), step), (left, right) ->
						left.step().winningRolls() <= right.step().winningRolls() ? left : right);
				}
			}
		}
		require(drivers == Integer.parseInt(field(ranked, "reachableConditionedWorkOrders")), "all conditioned combat dependencies");
		laws.keySet().retainAll(scopedLaws);
		final var strata = strata(laws, subclass);
		// Keep the original phase sample threshold even for a book with only one occupied band.
		require(strata.size() * TRIALS >= AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT),
			"complete phase sample from occupied stock bands");
		final Path out = Files.createDirectory(root.resolve(args[2]));
		final var used = new HashSet<String>();
		final var profiles = new ArrayList<Set<String>>(STRATA);
		for (int i = 0; i < STRATA; i++) { profiles.add(new HashSet<>()); }
		try (var requests = writer(out.resolve(REQUESTS)); var lawRows = writer(out.resolve(LAWS)))
		{
			row(requests, (Object[]) COLUMNS);
			for (var stage : Stage.values())
			{
				for (int group : strata)
				{
					final var pool = sample.get(group);
					final var usedProfiles = profiles.get(group);
					final var byRate = Comparator.comparingInt((Probe p) -> p.step().winningRolls());
					final var order = stage == Stage.FIT ? byRate : byRate.reversed();
					final var selected = pool.values().stream()
						.filter(p -> !used.contains(p.fixture()) && !usedProfiles.contains(probeProfile(p, subclass)))
						.min(order.thenComparing(Probe::fixture).thenComparing(Probe::input)).orElseThrow();
					used.add(selected.fixture());
					usedProfiles.add(probeProfile(selected, subclass));
					row(requests, stage, group, selected.driver(), selected.fixture(), selected.input(), selected.law(), encode(selected.step()), TRIALS);
				}
			}
			row(lawRows, "law", "initialRank", "failureRank", "successPerStart", "chain");
			for (var law : laws.values())
			{
				stepsCovered += law.steps().size();
				row(lawRows, law.encoded());
			}
		}
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, SCHEMA);
			row(summary, "index", index);
			row(summary, "environment", environment);
			row(summary, "sourceEnchant", args[4]);
			row(summary, "sourceConditioned", args[6]);
			row(summary, "conditionedConsumers", subclass ? members : drivers);
			if (subclass) { row(summary, "subclassOnly", true); }
			row(summary, "stockPaths", laws.size());
			row(summary, "composedStepObligations", stepsCovered);
			row(summary, "independentFixtureReservations", used.size());
			row(summary, "trialsPerStratum", TRIALS);
			row(summary, "physicalPacketAttemptCap", used.size() * TRIALS);
			row(summary, "originalBlindCredit", 0);
			for (String name : List.of(REQUESTS, LAWS)) { row(summary, "fileSha256", name, digest(out.resolve(name))); }
		}
	}

	private static String probeProfile(Probe probe, boolean subclass)
	{
		final String[] f = probe.input().split(":");
		return new Input(Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4])).profile(subclass);
	}

	private static List<Integer> strata(Map<String, Law> laws, boolean subclass)
	{
		return subclass ? laws.values().stream().flatMap(law -> law.steps().stream()).map(AcademyEnchantKernel072::stratum).distinct().sorted().toList()
			: java.util.stream.IntStream.range(0, STRATA).boxed().toList();
	}

	private static Map<String, Law> laws(Path file) throws IOException
	{
		final var result = new TreeMap<String, Law>();
		try (var in = reader(file))
		{
			header(in, "law", "initialRank", "failureRank", "successPerStart", "chain");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				final var pinned = AcademyEnchantWork072.passiveEntry(f);
				final var steps = new ArrayList<Step>();
				int previous = pinned.initialRank();
				double probability = 1;
				for (String value : f[4].split(","))
				{
					final var step = step(value);
					require(step.previous() == previous, "continuous stock path");
					steps.add(step);
					previous = step.rank();
					probability *= step.chance();
				}
				final int failure = Integer.parseInt(f[2]);
				require(probability == pinned.success() && failure == pinned.initialRank() && failure < 100
					&& result.putIfAbsent(f[0], new Law(failure, List.copyOf(steps), line)) == null,
					"exact normal base rollback and path probability");
			}
		}
		return result;
	}

	private static int stratum(Step step)
	{
		final int band = step.winningRolls() <= 25 ? 0 : step.winningRolls() < 75 ? 1 : 2;
		return step.book() == 0 ? 3 + band : band;
	}

	private static Step step(String value) throws IOException
	{
		final String[] f = value.split(":", -1);
		require(f.length == 6, "stock enchant transition");
		final var s = new Step(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]),
			Integer.parseInt(f[4]), Integer.parseInt(f[5]));
		require(s.previous() > 0 && s.rank() >= 101 && s.rank() > s.previous() && s.winningRolls() >= 1 && s.winningRolls() <= 100
			&& s.sp() >= 0 && s.adena() >= 0 && s.book() >= 0
			&& (s.book() > 0 ? s.rank() % 100 == 1 && s.previous() < 100
				: s.previous() >= 100 && s.previous() + 1 == s.rank()), "known normal stock path");
		return s;
	}

	private static String encode(Step s)
	{
		return s.previous() + ":" + s.rank() + ":" + s.winningRolls() + ":" + s.sp() + ":" + s.adena() + ":" + s.book();
	}

	private static Reservation reservation(Path source, String pin) throws IOException
	{
		final Path root = AcademyCampaign.plain(source);
		final var rows = manifest(root, pin, SCHEMA);
		final var laws = laws(table(root, rows, LAWS));
		final boolean subclass = rows.contains("subclassOnly\ttrue");
		final var strata = strata(laws, subclass);
		require(laws.size() == Integer.parseInt(field(rows, "stockPaths")), "complete kernel scope");
		require(strata.size() * TRIALS >= AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT),
			"complete occupied phase sample");
		final var stages = new EnumMap<Stage, List<Probe>>(Stage.class);
		final var fixtures = new HashSet<String>();
		final var usedProfiles = new HashSet<String>();
		try (var in = reader(table(root, rows, REQUESTS)))
		{
			header(in, COLUMNS);
			for (Stage stage : Stage.values())
			{
				final var order = new ArrayList<Probe>(STRATA);
				for (int s : strata)
				{
					final var line = in.readLine();
					require(line != null, "complete reserved strata");
					final var f = line.split("\t", -1);
					require(f.length == 8 && f[0].equals(stage.name()) && Integer.parseInt(f[1]) == s && Integer.parseInt(f[7]) == TRIALS
						&& laws.containsKey(f[5]) && fixtures.add(f[3]), "independent fixture for each phase and stratum");
					final var objective = AcademyObjectivePlan.decode(f[2]);
					final var transition = step(f[6]);
					final var law = laws.get(f[5]);
					final var input = Input.read(f[4]);
					require(objective.fixturePin().equals(f[3]) && objective.blindFixturePin().isEmpty()
						&& subclassBook(input.profession()) == subclass && (!subclass || usedProfiles.add(s + ":" + input.profile(true)))
						&& stratum(transition) == s && law.steps().contains(transition) && law.steps().getLast().rank() == input.finish(),
						"pinned phase boundary");
					order.add(new Probe(s, f[2], f[3], f[4], f[5], law.failure(), transition));
				}
				stages.put(stage, List.copyOf(order));
			}
			require(in.readLine() == null, "exact fixed reservation");
		}
		return new Reservation(pin, field(rows, "index"), field(rows, "environment"), field(rows, "sourceEnchant"), Set.copyOf(laws.keySet()),
			Map.copyOf(stages), subclass);
	}

	private static void probe(String[] args) throws Exception
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path game = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[5]));
		final var plan = reservation(Path.of(args[2]), args[3]);
		require(game.startsWith(root) && geo.startsWith(root) && !game.equals(root) && !geo.equals(root)
			&& plan.environment().equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
				AcademyOrdinaryGeometry.fingerprint(geo))) && args[6].matches("[a-z][a-z0-9-]{0,39}"), "owned exact execution authority");
		System.setProperty("phantom.academy.root", root.toString());
		// Resolving the recipe ranks initializes the enchant table. Its stock cost multipliers must already be loaded.
		AcademyActors.bootstrap(game, geo);
		final var requested = new HashMap<String, Probe>();
		plan.stages().values().forEach(probes -> probes.forEach(p -> requested.put(p.driver(), p)));
		final var recipes = new HashMap<String, Recipe>();
		final var catalogue = AcademyProgram070.visitDriverRecipes(Path.of(args[4]), o -> requested.containsKey(o.id()), (objective, recipe) ->
		{
			final var order = requested.get(objective.id());
			if (order == null) { return; }
			final var input = Input.read(order.input());
			require(recipe != null && !recipe.holdout() && objective.matchesFixture(recipe) && recipe.leftClasses()[0] == input.profession()
				&& recipe.level() == input.level(), "same original scene actor");
			AcademyEnchantWork072.initialRanks(objective, recipe, order.input());
			recipes.put(objective.id(), recipe);
		});
		require(catalogue.index().equals(plan.index()) && recipes.keySet().equals(requested.keySet()), "frozen programme scope");
		final var idle = AcademyActors.idleBaseline();
		final Path receipt = root.resolve(args[6] + ".tsv");
		try (var out = writer(receipt))
		{
			row(out, NATIVE, plan.pin(), plan.environment());
			row(out, (Object[]) ROWS);
			for (Stage stage : Stage.values())
			{
				final var draws = new ArrayList<Draw>();
				for (var request : plan.stages().get(stage))
				{
					observe(out, stage, request, recipes.get(request.driver()), draws);
					out.flush();
					AcademyActors.requireIdle(idle);
				}
				final Gate gate = AcademyBasicCalibration072.independentRollGate(draws);
				row(out, "gate", stage, gate);
				out.flush();
				require(gate == Gate.MATCHED_RESERVED_SAMPLE, "independent native phase " + stage + " " + gate);
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			row(out, "verifiedRows", 0);
		}
		final var result = qualified(plan, receipt, digest(receipt));
		System.out.printf("ACADEMY_ENCHANT_KERNEL laws=%d nativeAttempts=%d nativeScenes=%d%n", result.laws().size(), result.attempts(), requested.size());
	}

	private static void observe(BufferedWriter out, Stage stage, Probe request, Recipe recipe, List<Draw> draws) throws Exception
	{
		final var objective = AcademyObjectivePlan.decode(request.driver());
		final var input = Input.read(request.input());
		final Step step = request.step();
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), recipe.setup().encounter()))
		{
			final Player owner = scene.left().getFirst();
			final var requested = AcademyMechanisticModel.rank(input.skill(), input.finish());
			final var forecast = AcademyPreparedEnchant072.forecast(owner, requested);
			require(AcademyEnchantWork072.availableLawPin(forecast).equals(request.law()) && forecast.steps().contains(step)
				&& forecast.failureRank() == request.failure(), "exact current book and stock transition " + request.driver()
					+ " rank=" + owner.getSkillLevel(input.skill()) + " refusal=" + forecast.rejection()
					+ " law=" + AcademyEnchantWork072.availableLawPin(forecast));
			final var base = AcademyMechanisticModel.rank(input.skill(), forecast.initialRank());
			final var previous = AcademyMechanisticModel.rank(input.skill(), step.previous());
			final var target = AcademyMechanisticModel.rank(input.skill(), step.rank());
			for (int i = 0; i < TRIALS; i++)
			{
				PlayerNativeWork.run(owner, "ACADEMY_ENCHANT_RESTORE_BOOK", () -> owner.addSkill(base, false));
				if (previous != base) { require(AcademyPreparedEnchant072.condition(owner, previous).available(), "reachable prior rank"); }
				require(owner.getKnownSkill(input.skill()) == previous, "one native transition from the stock state");
				final var nativeStep = AcademyPreparedEnchant072.observeOne(owner, target, step);
				final boolean success = owner.getKnownSkill(input.skill()) == target;
				require((success || owner.getKnownSkill(input.skill()) == base) && nativeStep.paidSp() == step.sp()
					&& nativeStep.paidAdena() == step.adena() && nativeStep.paidBooks() == (step.book() == 0 ? 0 : 1),
					"actual rank transition and payment");
				row(out, stage, request.stratum(), request.fixture(), i, step.previous(), nativeStep.resultingRank(),
					nativeStep.paidSp(), nativeStep.paidAdena(), nativeStep.paidBooks());
				draws.add(new Draw(step.chance(), success));
			}
		}
	}

	static Qualified read(Path source, String planPin, Path receipts, String receiptPin, String index, String environment) throws IOException
	{
		final var plan = reservation(source, planPin);
		require(plan.index().equals(index) && plan.environment().equals(environment), "same candidate index and native environment");
		return qualified(plan, receipts, receiptPin);
	}

	private static Qualified qualified(Reservation plan, Path receipts, String pin) throws IOException
	{
		final Path path = AcademyCampaign.plain(receipts);
		require(digest(path).equals(pin), "native enchant receipt pin");
		int total = 0;
		try (var in = reader(path))
		{
			require(String.join("\t", NATIVE, plan.pin(), plan.environment()).equals(in.readLine()), "reserved native enchant kernel");
			header(in, ROWS);
			for (Stage stage : Stage.values())
			{
				final var draws = new ArrayList<Draw>();
				for (var probe : plan.stages().get(stage))
				{
					final Step step = probe.step();
					for (int i = 0; i < TRIALS; i++)
					{
						final String line = in.readLine();
						require(line != null, "native result contains every reserved attempt");
						final String[] f = line.split("\t", -1);
						require(f.length == 9 && f[0].equals(stage.name()) && Integer.parseInt(f[1]) == probe.stratum()
							&& f[2].equals(probe.fixture()) && Integer.parseInt(f[3]) == i && Integer.parseInt(f[4]) == step.previous()
							&& Long.parseLong(f[6]) == step.sp() && Long.parseLong(f[7]) == step.adena()
							&& Integer.parseInt(f[8]) == (step.book() == 0 ? 0 : 1), "native reserved input and payment");
						final int rank = Integer.parseInt(f[5]);
						require(rank == step.rank() || rank == probe.failure(),
							"native success or base-level rollback");
						draws.add(new Draw(step.chance(), rank == step.rank()));
					}
				}
				require(AcademyBasicCalibration072.independentRollGate(draws) == Gate.MATCHED_RESERVED_SAMPLE
					&& ("gate\t" + stage + "\t" + Gate.MATCHED_RESERVED_SAMPLE).equals(in.readLine()), "full independent probability gate");
				total += draws.size();
			}
			require("verifiedRows\t0".equals(in.readLine()) && in.readLine() == null, "evidence carries no course rows");
		}
		return new Qualified(plan.enchant(), plan.laws(), pin, total, plan.subclass());
	}

	private AcademyEnchantKernel072() { }
}
