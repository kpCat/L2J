package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicFixtureFamily072.OpeningBoundary;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Reuses admitted stock opening states to qualify the conditional raw damage distribution. */
public final class AcademyStockDamageCalibration072
{
	private static final String SCHEMA = "ACADEMY_STOCK_OPENING_DAMAGE_CALIBRATION/1";
	private static final String[] PLAN_COLUMNS = { "stage", "shape", "driver", "fixture" };
	private static final String[] DRAW_COLUMNS = { "driver", "light", "critical", "modelHistogram", "nativeHistogram" };
	private static final int FIXTURES_PER_STAGE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);
	private static final int DRAWS = 2048, PROJECTIONS = 4;
	private static final double MARGIN = .125, ERROR = .05;
	private static final double RADIUS = Math.sqrt(Math.log(2d * FIXTURES_PER_STAGE * Stage.values().length * PROJECTIONS / ERROR) / (2 * DRAWS));

	enum Shape { UNARMED_DUAL, ARMED_DUAL, ARMED_SINGLE }
	private record Control(Stage stage, Shape shape, String id, String fixture) { }

	public static void main(String[] args) throws Exception
	{
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		require(args.length == 9 && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <output> <programme> <owned geo> <frontier> <SHA> <basic families> <SHA> <historical basic trainer SHA>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), out = root.resolve(args[1]);
		final Path programme = AcademyCampaign.plain(Path.of(args[2])), geo = AcademyCampaign.plain(Path.of(args[3]));
		final Path game = AcademyCampaign.plain(Path.of(".")), family = AcademyCampaign.plain(Path.of(args[6]));
		require(game.startsWith(root) && geo.startsWith(root) && !game.equals(root) && !geo.equals(root), "owned stock and geodata");
		final var frontier = manifest(AcademyCampaign.plain(Path.of(args[4])), args[5], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final String index = field(frontier, "index"), environment = field(frontier, "environment");
		final Path indexFile = AcademyCampaign.plain(programme.resolve("index.tsv"));
		require(digest(indexFile).equals(index) && environment.equals(String.join("\t", AcademyKnowledge.enginePin(),
			AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "same programme, engine, stock and Geo");
		final var proof = AcademyBasicFixtureFamily072.summary(family, args[7]);
		final var aliases = AcademyBasicFixtureFamily072.read(family, proof, index, environment, args[5], args[8]);
		final var candidates = AcademyBasicFixtureFamily072.stockOpenings(family, proof, aliases, true);
		final var forbidden = witnessFixtures(family, proof);
		final var eligible = new HashMap<String, OpeningBoundary>();
		final var recipes = new HashMap<String, AcademyCampaign.Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, o ->
		{
			final var boundary = candidates.get(o.id());
			return boundary != null && boundary.dealsDamage() && !forbidden.contains(boundary.fixture());
		}, (objective, recipe) ->
		{
			final var boundary = candidates.get(objective.id());
			if (boundary == null || !boundary.dealsDamage() || !ordinary(objective, recipe) || forbidden.contains(boundary.fixture())) { return; }
			require(boundary.fixture().equals(AcademyCampaignPlan.Job.fixturePin(recipe))
				&& eligible.putIfAbsent(objective.id(), boundary) == null && recipes.putIfAbsent(objective.id(), recipe) == null,
				"same original ordinary damage candidate");
		});
		require(accepted.index().equals(index), "same model candidates outside original BLIND");
		final var controls = reserve(eligible, index, forbidden);
		Files.createDirectory(out);
		try (var plan = writer(out.resolve("controls.tsv")))
		{
			row(plan, (Object[]) PLAN_COLUMNS);
			for (var c : controls) { row(plan, c.stage(), c.shape(), c.id(), c.fixture()); }
		}
		final String planPin = digest(out.resolve("controls.tsv"));
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var idle = AcademyActors.idleBaseline();
		try (var draws = writer(out.resolve("draws.tsv")))
		{
			row(draws, (Object[]) DRAW_COLUMNS);
			for (var c : controls)
			{
				final var o = AcademyObjectivePlan.decode(c.id());
				if (!observe(c, o, recipes.get(c.id()), draws)) { row(draws, c.id(), "-", "-", "-", "-"); }
				AcademyActors.requireIdle(idle);
			}
		}
		require(digest(indexFile).equals(index) && digest(out.resolve("controls.tsv")).equals(planPin), "protected programme and fixed panel");
		StockCombatTrainingCapture.requireDatabaseFree();
		final var qualified = evaluate(out.resolve("draws.tsv"), controls);
		final Path pending = out.resolve("summary.pending.tsv");
		try (var summary = writer(pending))
		{
			row(summary, SCHEMA);
			row(summary, "index", index);
			row(summary, "environment", environment);
			row(summary, "trainer", AcademyCampaign.trainerPin());
			row(summary, "openingFamily", args[7]);
			row(summary, "eligibleFrozenFixtures", eligible.size());
			row(summary, "drawsPerCondition", DRAWS);
			row(summary, "margin", MARGIN, RADIUS);
			row(summary, "qualifiedShapes", qualified.stream().sorted().map(Enum::name).collect(java.util.stream.Collectors.joining(",")));
			row(summary, "fileSha256", "controls.tsv", planPin);
			row(summary, "fileSha256", "draws.tsv", digest(out.resolve("draws.tsv")));
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_STOCK_DAMAGE_CALIBRATION controls=%d qualified=%s nativeCourseCredit=0%n", controls.size(), qualified);
	}

	static boolean ordinary(Objective o, AcademyCampaign.Recipe recipe)
	{
		if (recipe == null || recipe.holdout() || o.domain() != 'o' || o.leftSize() != 1 || o.rightSize() != 1 || !o.blindFixturePin().isEmpty()
			|| !AcademyBasicAttackModel.directDriver(o) || !o.selector().isEmpty() || !o.matchesFixture(recipe) || recipe.npcCount() != 1)
		{ return false; }
		final var setup = recipe.setup();
		final var gear = setup.left().getFirst().gear();
		return setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))
			&& (gear == null || gear.shot() == AcademyScenarioSpec.Shot.NONE && gear.supplies().isEmpty());
	}

	static Shape shape(Objective o, Route route)
	{
		final boolean bare = o.weaponFamily() == WeaponType.NONE;
		return switch (route)
		{
			case DUAL -> bare ? Shape.UNARMED_DUAL : Shape.ARMED_DUAL;
			case SINGLE -> bare ? null : Shape.ARMED_SINGLE;
			default -> null;
		};
	}

	static Shape shape(Objective o, OpeningBoundary boundary)
	{
		final var steps = List.of(boundary.band().split(":"));
		return shape(o, steps.contains("DUAL") ? Route.DUAL : steps.contains("SINGLE") ? Route.SINGLE : Route.NATIVE_ONLY);
	}

	private static Set<String> witnessFixtures(Path family, List<String> proof) throws IOException
	{
		final var pins = new HashSet<String>();
		try (var in = reader(table(family, proof, AcademyBasicFixtureFamily072.WITNESSES)))
		{
			in.readLine();
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				for (int i : List.of(2, 3)) { pins.add(AcademyObjectivePlan.decode(f[i]).fixturePin()); }
			}
		}
		return pins;
	}

	private record Candidate(String id, String fixture, int level, String band, String priority) { }

	private static List<Control> reserve(Map<String, OpeningBoundary> candidates, String index, Set<String> forbidden) throws IOException
	{
		final var groups = new EnumMap<Shape, List<Candidate>>(Shape.class);
		for (var entry : new TreeMap<>(candidates).entrySet())
		{
			final var boundary = entry.getValue();
			if (!boundary.dealsDamage() || forbidden.contains(boundary.fixture())) { continue; }
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			final var shape = shape(objective, boundary);
			if (shape != null)
			{
				final String priority = PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + index + "\n" + boundary.fixture());
				groups.computeIfAbsent(shape, unused -> new ArrayList<>()).add(new Candidate(entry.getKey(), boundary.fixture(),
					objective.level(), boundary.band(), priority));
			}
		}
		final var ordered = new ArrayList<Control>();
		final var pins = new HashSet<String>();
		for (var shape : Shape.values())
		{
			final var group = groups.getOrDefault(shape, List.of());
			final var choices = group.stream().sorted(Comparator.comparingInt(Candidate::level).thenComparing(Candidate::band)
				.thenComparing(Candidate::priority)).filter(c -> pins.add(c.fixture())).toList();
			final int strata = FIXTURES_PER_STAGE / Shape.values().length;
			require(choices.size() >= strata * Stage.values().length && strata * Shape.values().length == FIXTURES_PER_STAGE,
				"complete independent damage reference for " + shape);
			for (int stratum = 0; stratum < strata; stratum++)
			{
				final var block = choices.subList(choices.size() * stratum / strata, choices.size() * (stratum + 1) / strata).stream()
					.sorted(Comparator.comparing(Candidate::priority)).limit(Stage.values().length).toList();
				for (var stage : Stage.values())
				{
					final var c = block.get(stage.ordinal());
					ordered.add(new Control(stage, shape, c.id(), c.fixture()));
				}
			}
		}
		ordered.sort(Comparator.comparing(Control::stage).thenComparing(Control::shape).thenComparing(Control::id));
		return ordered;
	}

	private record Draw(boolean night, boolean critical, Map<Integer, Integer> model, Map<Integer, Integer> nativeDraws) { }

	private static boolean observe(Control control, Objective objective, AcademyCampaign.Recipe recipe, java.io.BufferedWriter log) throws Exception
	{
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final var draws = new ArrayList<Draw>();
			for (boolean night : List.of(false, true))
			{
				if (!ConditionGameTime.withStockCaptureNight(night, () -> sample(control, objective, actor, target, night, draws)))
				{ return false; }
			}
			for (var d : draws)
			{
				row(log, control.id(), d.night(), d.critical(), encode(d.model()), encode(d.nativeDraws()));
			}
			return true;
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length != 0) { throw unavailable; }
			return false;
		}
	}

	private static boolean sample(Control control, Objective objective, Player actor, Monster target, boolean night, List<Draw> output)
	{
		if (actor.isChargedShot(ShotType.SOULSHOTS)) { return false; }
		final var launch = AcademyBasicAttackModel.launch(actor, target, false, night, true).orElse(null);
		if (launch == null || shape(objective, launch.route()) != control.shape()
			|| launch.hitBranches().stream().anyMatch(b -> b.shield() != Formulas.SHIELD_DEFENSE_FAILED || b.law() == null))
		{ return false; }
		for (var branch : launch.hitBranches())
		{
			final var nativeDraws = new TreeMap<Integer, Integer>();
			for (int i = 0; i < DRAWS; i++)
			{
				final double amount = Formulas.calcPhysDam(actor, target, null, branch.shield(), branch.critical(), false);
				if (!Double.isFinite(amount) || amount < 0) { return false; }
				final int stock = AcademyBasicAttackModel.launchAmount(amount, launch.route(), actor.getAttackType(), actor.calculateDistance3D(target), false);
				nativeDraws.merge(stock, 1, Integer::sum);
			}
			output.add(new Draw(night, branch.critical(), branch.law().mass(), nativeDraws));
		}
		return true;
	}

	private static String encode(Map<Integer, Integer> values)
	{
		return values.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue()).collect(java.util.stream.Collectors.joining(","));
	}

	private static TreeMap<Integer, Integer> histogram(String value) throws IOException
	{
		final var result = new TreeMap<Integer, Integer>();
		for (String point : value.split(",", -1))
		{
			final String[] f = point.split(":", -1);
			require(f.length == 2 && f[0].matches("[0-9]{1,10}") && f[1].matches("[1-9][0-9]{0,5}")
				&& result.putIfAbsent(Integer.parseInt(f[0]), Integer.parseInt(f[1])) == null, "unique native damage histogram point");
		}
		return result;
	}

	private static boolean compatible(TreeMap<Integer, Integer> model, TreeMap<Integer, Integer> nativeDraws) throws IOException
	{
		final long rolls = model.values().stream().mapToLong(Integer::longValue).sum();
		require(rolls > 0 && rolls <= 40000 && nativeDraws.values().stream().mapToLong(Integer::longValue).sum() == DRAWS,
			"complete fixed-size stock draws");
		if (!model.keySet().containsAll(nativeDraws.keySet())) { return false; }
		long expected = 0, observed = 0;
		for (var e : model.entrySet())
		{
			expected += e.getValue();
			observed += nativeDraws.getOrDefault(e.getKey(), 0);
			if (Math.abs(expected / (double) rolls - observed / (double) DRAWS) + RADIUS > MARGIN) { return false; }
		}
		return true;
	}

	private static Set<Shape> evaluate(Path observations, List<Control> controls) throws IOException
	{
		final var byId = new HashMap<String, Control>();
		controls.forEach(c -> byId.put(c.id(), c));
		final var distinct = new HashMap<String, Set<String>>();
		final var refused = EnumSet.noneOf(Shape.class);
		try (var in = reader(observations))
		{
			header(in, DRAW_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == DRAW_COLUMNS.length && byId.containsKey(f[0]), "sealed control measurement");
				final var seen = distinct.computeIfAbsent(f[0], unused -> new HashSet<>());
				require(seen.add(f[1] + "/" + f[2]), "independent branch observation");
				if (f[1].equals("-") && f[2].equals("-") && f[3].equals("-") && f[4].equals("-"))
				{ refused.add(byId.get(f[0]).shape()); }
				else
				{
					require(f[1].matches("true|false") && f[2].matches("true|false"), "versioned day/night and critical branch");
					if (!compatible(histogram(f[3]), histogram(f[4]))) { refused.add(byId.get(f[0]).shape()); }
				}
			}
		}
		for (var c : controls)
		{
			final var seen = distinct.get(c.id());
			require(seen != null && (!seen.contains("-/-") || seen.size() == 1), "every reserved fixture has exactly one result per measured branch or a refusal");
			if (seen.size() != PROJECTIONS) { refused.add(c.shape()); }
		}
		return EnumSet.complementOf(refused);
	}

	static Set<Shape> read(Path path, String pin, String index, String environment, String family, Map<String, OpeningBoundary> candidates)
		throws IOException
	{
		final var proof = manifest(path, pin, SCHEMA);
		require(field(proof, "index").equals(index) && field(proof, "environment").equals(environment)
			&& field(proof, "trainer").equals(AcademyCampaign.trainerPin()) && field(proof, "openingFamily").equals(family)
			&& field(proof, "drawsPerCondition").equals(Integer.toString(DRAWS))
			&& field(proof, "margin").equals(MARGIN + "\t" + RADIUS), "same calibrated formula, source scope and fixed sample gate");
		final var controls = new ArrayList<Control>();
		final var fixtures = new HashSet<String>();
		final var strata = new HashMap<String, Integer>();
		try (var in = reader(table(path, proof, "controls.tsv")))
		{
			header(in, PLAN_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == PLAN_COLUMNS.length && fixtures.add(f[3]), "disjoint native calibration controls");
				final var c = new Control(Stage.valueOf(f[0]), Shape.valueOf(f[1]), f[2], f[3]);
				final var boundary = candidates.get(c.id());
				require(boundary != null && boundary.dealsDamage() && boundary.fixture().equals(c.fixture())
					&& shape(AcademyObjectivePlan.decode(c.id()), boundary) == c.shape(), "unchanged original mechanical domain");
				strata.merge(c.stage() + "/" + c.shape(), 1, Integer::sum);
				controls.add(c);
			}
		}
		require(strata.size() == Shape.values().length * Stage.values().length
			&& strata.values().stream().allMatch(n -> n == FIXTURES_PER_STAGE / Shape.values().length), "every independent stage covers each stock shape");
		final var qualified = evaluate(table(path, proof, "draws.tsv"), controls);
		require(qualified.stream().sorted().map(Enum::name).collect(java.util.stream.Collectors.joining(",")).equals(field(proof, "qualifiedShapes")),
			"recomputed independent damage qualification");
		return qualified;
	}

	private AcademyStockDamageCalibration072() { }
}
