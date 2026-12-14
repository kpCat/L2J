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
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicFixtureFamily072.OpeningBoundary;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeWorkWave072.RankOrder;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Reuses admitted stock opening states to qualify the conditional raw damage distribution. */
public final class AcademyStockDamageCalibration072
{
	private static final String SCHEMA = "ACADEMY_STOCK_OPENING_DAMAGE_CALIBRATION/1";
	private static final String PVP_SCHEMA = "ACADEMY_STOCK_PVP_OPENING_DAMAGE_CALIBRATION/1";
	private static final String CHARGED_PVP_SCHEMA = "ACADEMY_STOCK_PVP_CHARGED_OPENING_DAMAGE_CALIBRATION/1";
	private static final String[] PLAN_COLUMNS = { "stage", "shape", "driver", "fixture" };
	private static final String[] DRAW_COLUMNS = { "driver", "light", "critical", "modelHistogram", "nativeHistogram" };
	private static final String[] POOL_COLUMNS = { "driver", "phase", "amount", "beforeHp", "beforeCp", "afterHp", "afterCp" };
	private static final String[] CHARGE_COLUMNS = { "shape", "driver", "fixture", "nativeChargedOpening" };
	private static final int FIXTURES_PER_STAGE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);
	private static final int DRAWS = 2048, PROJECTIONS = 4;
	private static final double MARGIN = .125, ERROR = .05;
	private static final double RADIUS = Math.sqrt(Math.log(2d * FIXTURES_PER_STAGE * Stage.values().length * PROJECTIONS / ERROR) / (2 * DRAWS));

	enum Shape { UNARMED_DUAL, ARMED_DUAL, ARMED_SINGLE, PVP_SINGLE_SOLO, PVP_SINGLE_PARTY }
	private static final Set<Shape> PVE = EnumSet.of(Shape.UNARMED_DUAL, Shape.ARMED_DUAL, Shape.ARMED_SINGLE);
	private static final Set<Shape> PVP = EnumSet.of(Shape.PVP_SINGLE_SOLO, Shape.PVP_SINGLE_PARTY);
	private record Control(Stage stage, Shape shape, String id, String fixture) { }
	private record PoolWrite(String phase, double amount, double hp, double cp, double afterHp, double afterCp) { }

	public static void main(String[] args) throws Exception
	{
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		final boolean charged = args.length == 15 && args[9].equals("--charged-pvp");
		final boolean pvp = charged || args.length == 12 && args[9].equals("--pvp");
		require((args.length == 9 || pvp) && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <output> <programme> <owned geo> <frontier> <SHA> <basic families> <SHA> <historical basic trainer SHA>"
				+ " [--pvp <qualified ranks> <SHA> | --charged-pvp <qualified ranks> <SHA> <pool proof> <SHA> <pool trainer SHA>]");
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
		final var candidates = pvp ? AcademyBasicFixtureFamily072.pvpStockOpenings(family, proof, aliases, charged)
			: AcademyBasicFixtureFamily072.stockOpenings(family, proof, aliases, true);
		final Map<String, RankOrder> ranks;
		if (pvp)
		{
			final Path input = AcademyCampaign.plain(Path.of(args[10]));
			final var pinned = manifest(input, args[11], "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1");
			require(field(pinned, "index").equals(index) && field(pinned, "environment").equals(environment)
				&& field(proof, "conditioned").equals(args[11]), "same conditioned rank input used by the opening model");
			ranks = AcademyNativeWorkWave072.readRanks(input, pinned);
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(game, geo);
		}
		else { ranks = Map.of(); }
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
			if (boundary == null || !boundary.dealsDamage() || forbidden.contains(boundary.fixture())
				|| !(pvp ? pvpApplicable(objective, recipe, ranks.get(objective.id()), charged) : ordinary(objective, recipe))) { return; }
			require(boundary.fixture().equals(AcademyCampaignPlan.Job.fixturePin(recipe))
				&& eligible.putIfAbsent(objective.id(), boundary) == null && recipes.putIfAbsent(objective.id(), recipe) == null,
				"same original ordinary damage candidate");
		});
		require(accepted.index().equals(index), "same model candidates outside original BLIND");
		final var shapes = pvp ? PVP : PVE;
		final Path poolProof = charged ? AcademyCampaign.plain(Path.of(args[12])) : null;
		final List<String> prior;
		final List<Control> controls;
		if (charged)
		{
			prior = manifest(poolProof, args[13], PVP_SCHEMA);
			require(field(prior, "index").equals(index) && field(prior, "environment").equals(environment)
				&& field(prior, "trainer").equals(args[14]) && field(prior, "openingFamily").equals(args[7])
				&& field(prior, "conditioned").equals(args[11]), "same independent PvP pool inputs");
			controls = readControls(table(poolProof, prior, "controls.tsv"), eligible, PVP);
			require(controls.stream().noneMatch(control -> forbidden.contains(control.fixture())), "independent historical PvP controls");
		}
		else
		{
			prior = List.of();
			controls = reserve(eligible, index, forbidden, shapes);
		}
		Files.createDirectory(out);
		try (var plan = writer(out.resolve("controls.tsv")))
		{
			row(plan, (Object[]) PLAN_COLUMNS);
			for (var c : controls) { row(plan, c.stage(), c.shape(), c.id(), c.fixture()); }
		}
		final String planPin = digest(out.resolve("controls.tsv"));
		if (!pvp)
		{
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(game, geo);
		}
		final var idle = AcademyActors.idleBaseline();
		try (var draws = writer(out.resolve("draws.tsv")); var pools = pvp && !charged ? writer(out.resolve("pools.tsv")) : null)
		{
			row(draws, (Object[]) DRAW_COLUMNS);
			if (pools != null) { row(pools, (Object[]) POOL_COLUMNS); }
			for (var c : controls)
			{
				final var o = AcademyObjectivePlan.decode(c.id());
				final var recipe = recipes.get(c.id());
				final var rank = ranks.get(c.id());
				final boolean available = charged ? observeChargedDamage(c, o, recipe, rank, draws) : observe(c, o, recipe, rank, draws, pools);
				if (!available)
				{ row(draws, c.id(), "-", "-", "-", "-"); }
				AcademyActors.requireIdle(idle);
			}
		}
		if (charged)
		{
			Files.copy(table(poolProof, prior, "pools.tsv"), out.resolve("pools.tsv"));
			Files.copy(AcademyCampaign.plain(poolProof.resolve("summary.tsv")), out.resolve("pool-source.tsv"));
			try (var log = writer(out.resolve("charge.tsv")))
			{
				row(log, (Object[]) CHARGE_COLUMNS);
				for (var shape : PVP)
				{
					final var control = controls.stream().filter(c -> c.shape() == shape)
						.min(Comparator.comparingInt(c -> recipes.get(c.id()).setup().statuses().size())).orElseThrow();
					final var objective = AcademyObjectivePlan.decode(control.id());
					row(log, shape, control.id(), control.fixture(),
						observeNativeCharge(objective, recipes.get(control.id()), ranks.get(control.id())));
					AcademyActors.requireIdle(idle);
				}
			}
		}
		require(digest(indexFile).equals(index) && digest(out.resolve("controls.tsv")).equals(planPin), "protected programme and fixed panel");
		StockCombatTrainingCapture.requireDatabaseFree();
		final var qualified = evaluate(out.resolve("draws.tsv"), controls, shapes);
		if (pvp) { qualifyPools(out.resolve("pools.tsv"), controls, qualified); }
		if (charged) { qualifyCharge(out.resolve("charge.tsv"), controls, qualified); }
		final Path pending = out.resolve("summary.pending.tsv");
		try (var summary = writer(pending))
		{
			row(summary, charged ? CHARGED_PVP_SCHEMA : pvp ? PVP_SCHEMA : SCHEMA);
			row(summary, "index", index);
			row(summary, "environment", environment);
			row(summary, "trainer", AcademyCampaign.trainerPin());
			row(summary, "openingFamily", args[7]);
			if (pvp)
			{
				row(summary, "conditioned", args[11]);
				row(summary, "fileSha256", "pools.tsv", digest(out.resolve("pools.tsv")));
			}
			if (charged)
			{
				row(summary, "nativePoolSource", args[13], args[14]);
				row(summary, "fileSha256", "pool-source.tsv", digest(out.resolve("pool-source.tsv")));
				row(summary, "fileSha256", "charge.tsv", digest(out.resolve("charge.tsv")));
			}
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

	private static void qualifyCharge(Path observations, List<Control> controls, Set<Shape> qualified) throws IOException
	{
		final var byId = new HashMap<String, Control>();
		controls.forEach(control -> byId.put(control.id(), control));
		final var seen = EnumSet.noneOf(Shape.class);
		try (var in = reader(observations))
		{
			header(in, CHARGE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == CHARGE_COLUMNS.length, "sealed stock charge result");
				final var control = byId.get(f[1]);
				require(control != null && f[0].equals(control.shape().name()) && f[2].equals(control.fixture()) && seen.add(control.shape())
					&& f[3].matches("true|false"), "one observed charge route per layout");
				if (!Boolean.parseBoolean(f[3])) { qualified.remove(control.shape()); }
			}
		}
		require(seen.equals(PVP), "native charge outcomes on all reserved layouts");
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
		if (o.domain() == 'p')
		{ return !bare && route == Route.SINGLE ? o.leftSize() == 1 && o.rightSize() == 1 ? Shape.PVP_SINGLE_SOLO : Shape.PVP_SINGLE_PARTY : null; }
		return switch (route)
		{
			case DUAL -> bare ? Shape.UNARMED_DUAL : Shape.ARMED_DUAL;
			case SINGLE -> bare ? null : Shape.ARMED_SINGLE;
			default -> null;
		};
	}

	static boolean pvpApplicable(Objective objective, Recipe recipe, RankOrder ranks, boolean charged) throws IOException
	{
		if (recipe == null || recipe.holdout() || recipe.setup() == null || objective.domain() != 'p' || recipe.npcCount() != 0
			|| !objective.blindFixturePin().isEmpty() || !objective.selector().isEmpty() || !AcademyBasicAttackModel.directDriver(objective)
			|| !objective.matchesFixture(recipe) || AcademyBasicAttackModel.route(objective.weaponFamily()) != Route.SINGLE)
		{ return false; }
		final var setup = recipe.setup();
		if (!setup.encounter().equals("ordinary") || !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(),
			"ordinary", setup.statuses()))) { return false; }
		final var gear = setup.left().getFirst().gear();
		return (charged ? gear == null && !setup.left().getFirst().loadout().equals("depleted")
			: gear == null || gear.shot() == AcademyScenarioSpec.Shot.NONE && gear.supplies().isEmpty())
			&& (setup.statuses().isEmpty() || AcademyStatusChain072.compile(objective, recipe, ranks) != null);
	}

	static boolean pvpShotReserve(Objective objective, Recipe recipe) throws IOException
	{
		final var setup = recipe.setup();
		final var lead = setup.left().getFirst();
		// The lead consumes the first paperdoll draw. Inventory eligibility has no other seat input.
		final var owner = new Recipe(recipe.arena(), new int[] { recipe.leftClasses()[0] }, recipe.rightClasses(), lead.level(),
			recipe.npcCount(), recipe.seed(), recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(),
			new AcademyScenarioSpec(List.of(lead), setup.right(), setup.npcs()));
		try
		{
			return AcademyActors.readDetachedEquippedPassiveOwner(owner, objective.distance(), objective.weaponFamily(), null,
				actor -> PhantomNativeShotControl.hasOffensiveReserve(actor, false, 1));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			return false;
		}
		catch (Exception failure)
		{
			throw new IOException("ACADEMY_STOCK_PVP_CHARGE_INPUT", failure);
		}
	}

	private static Recipe withoutStatuses(Recipe recipe)
	{
		final var setup = recipe.setup();
		return new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed(), recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(),
			new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()));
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

	private static List<Control> reserve(Map<String, OpeningBoundary> candidates, String index, Set<String> forbidden, Set<Shape> shapes) throws IOException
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
		for (var shape : shapes)
		{
			final var group = groups.getOrDefault(shape, List.of());
			final var choices = group.stream().sorted(Comparator.comparingInt(Candidate::level).thenComparing(Candidate::band)
				.thenComparing(Candidate::priority)).filter(c -> pins.add(c.fixture())).toList();
			final int strata = FIXTURES_PER_STAGE / shapes.size();
			require(choices.size() >= strata * Stage.values().length && strata * shapes.size() == FIXTURES_PER_STAGE,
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

	private static boolean observe(Control control, Objective objective, AcademyCampaign.Recipe recipe, RankOrder ranks,
		java.io.BufferedWriter log, java.io.BufferedWriter pools) throws Exception
	{
		final boolean pvp = pools != null;
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), pvp, null, false, null))
		{
			final var actor = scene.left().getFirst();
			final Creature target = pvp ? scene.right().getFirst() : scene.monsters().getFirst();
			if (pvp)
			{
				if (!preparePvp(objective, recipe, ranks, scene)) { return false; }
				actor.setHeading(actor.calculateHeadingTo(target));
			}
			if (actor.isChargedShot(ShotType.SOULSHOTS)) { return false; }
			final var draws = new ArrayList<Draw>();
			for (boolean night : List.of(false, true))
			{
				if (!ConditionGameTime.withStockCaptureNight(night, () -> sample(control, objective, actor, target, night, false, draws)))
				{ return false; }
			}
			final var writes = pvp ? poolWrites(actor, target.asPlayer()) : List.<PoolWrite>of();
			if (pvp && writes.size() != 3) { return false; }
			for (var d : draws)
			{
				row(log, control.id(), d.night(), d.critical(), encode(d.model()), encode(d.nativeDraws()));
			}
			if (pools != null)
			{
				for (var write : writes)
				{ row(pools, control.id(), write.phase(), write.amount(), write.hp(), write.cp(), write.afterHp(), write.afterCp()); }
			}
			return true;
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length != 0) { throw unavailable; }
			return false;
		}
	}

	private static boolean preparePvp(Objective objective, Recipe recipe, RankOrder ranks, AcademyActors scene) throws Exception
	{
		if (!recipe.setup().statuses().isEmpty())
		{
			final var program = AcademyStatusChain072.compile(objective, recipe, ranks);
			if (program == null || !AcademyStatusChain072.books(program, scene.left(), true)) { return false; }
			AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
		}
		final var target = scene.right().getFirst();
		return !target.isInvul() && !target.isInDuel() && !target.hasSummon() && target.getTransferingDamageTo() == null;
	}

	private static boolean observeNativeCharge(Objective objective, Recipe recipe, RankOrder ranks) throws Exception
	{
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), true, null, false, null);
			var audit = AcademyImpact.requestBasicAudit())
		{
			if (!preparePvp(objective, recipe, ranks, scene)) { return false; }
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			return result.outcome().equals("MEASURED") && result.metrics().containsKey("basicAuditVersion")
				&& AcademyBasicAudit072.read(result.metrics()).parts().stream().allMatch(AcademyBasicAudit072.Part::shot);
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			return false;
		}
	}

	private static boolean observeChargedDamage(Control control, Objective objective, Recipe recipe, RankOrder ranks,
		java.io.BufferedWriter log) throws Exception
	{
		final var base = withoutStatuses(recipe);
		final var geometry = AcademyOrdinaryGeometry.leadContact(base, objective.distance());
		if (geometry == null) { return false; }
		final boolean statuses = !recipe.setup().statuses().isEmpty();
		final var program = statuses ? AcademyStatusChain072.compile(objective, recipe, ranks) : null;
		if (statuses && program == null) { return false; }
		final var draws = new ArrayList<Draw>();
		try
		{
			final boolean available = AcademyActors.readDetachedStockParties(base, objective.distance(), objective.weaponFamily(), (left, right) ->
			{
				final var actor = left.getFirst();
				final var target = right.getFirst();
				if (!PhantomNativeShotControl.hasOffensiveReserve(actor, false, 1)) { return false; }
				final var roster = new ArrayList<>(left);
				roster.addAll(right);
				for (int seat = 0; seat < roster.size(); seat++)
				{
					final var position = geometry.positions().get(seat);
					roster.get(seat).setXYZ(position);
					roster.get(seat).setHeading(position.getHeading());
				}
				actor.setHeading(actor.calculateHeadingTo(target));
				for (boolean night : List.of(false, true))
				{
					final java.util.function.Supplier<Boolean> capture = () -> sample(control, objective, actor, target, night, true, draws);
					if (program == null)
					{
						if (!ConditionGameTime.withStockCaptureNight(night, capture::get)) { return false; }
					}
					else
					{
						final var projected = AcademyStatusChain072.evaluate(program, left, night, recipe.durationSeconds(), capture);
						if (projected == null || !projected.value()) { return false; }
					}
				}
				return true;
			});
			if (!available) { return false; }
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			return false;
		}
		for (var d : draws) { row(log, control.id(), d.night(), d.critical(), encode(d.model()), encode(d.nativeDraws())); }
		return true;
	}

	private static List<PoolWrite> poolWrites(Player attacker, Player defender)
	{
		final double hp = defender.getCurrentHp(), originalCp = defender.getCurrentCp();
		final double cp = Math.min(10, Math.floor(originalCp));
		if (cp < 2 || hp <= 4) { return List.of(); }
		final var amounts = Map.of("WITHIN_CP", cp / 2, "EXACT_CP", cp, "AFTER_CP", cp + 2);
		final var observed = new ArrayList<PoolWrite>();
		try
		{
			for (String phase : List.of("WITHIN_CP", "EXACT_CP", "AFTER_CP"))
			{
				defender.setCurrentHp(hp);
				defender.setCurrentCp(cp);
				final double amount = amounts.get(phase);
				defender.reduceCurrentHp(amount, attacker, null);
				observed.add(new PoolWrite(phase, amount, hp, cp, defender.getCurrentHp(), defender.getCurrentCp()));
			}
		}
		finally
		{
			defender.setCurrentHp(hp);
			defender.setCurrentCp(originalCp);
		}
		return observed;
	}

	private static boolean sample(Control control, Objective objective, Player actor, Creature target, boolean night, boolean charged, List<Draw> output)
	{
		final var launch = AcademyBasicAttackModel.launch(actor, target, charged, night, true).orElse(null);
		if (launch == null || shape(objective, launch.route()) != control.shape()
			|| launch.hitBranches().stream().anyMatch(b -> b.shield() != Formulas.SHIELD_DEFENSE_FAILED || b.law() == null))
		{ return false; }
		for (var branch : launch.hitBranches())
		{
			final var nativeDraws = new TreeMap<Integer, Integer>();
			for (int i = 0; i < DRAWS; i++)
			{
				final double amount = Formulas.calcPhysDam(actor, target, null, branch.shield(), branch.critical(), charged);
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

	private static Set<Shape> evaluate(Path observations, List<Control> controls, Set<Shape> shapes) throws IOException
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
		final var qualified = EnumSet.copyOf(shapes);
		qualified.removeAll(refused);
		return qualified;
	}

	private static void qualifyPools(Path observations, List<Control> controls, Set<Shape> qualified) throws IOException
	{
		final var byId = new HashMap<String, Shape>();
		controls.forEach(control -> byId.put(control.id(), control.shape()));
		final var distinct = new HashMap<String, Set<String>>();
		try (var in = reader(observations))
		{
			header(in, POOL_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == POOL_COLUMNS.length && byId.containsKey(f[0])
					&& distinct.computeIfAbsent(f[0], unused -> new HashSet<>()).add(f[1]), "one native write per sealed pool boundary");
				final double amount = Double.parseDouble(f[2]), hp = Double.parseDouble(f[3]), cp = Double.parseDouble(f[4]);
				require(cp > 0 && hp > 0 && (switch (f[1])
				{
					case "WITHIN_CP" -> amount > 0 && amount < cp;
					case "EXACT_CP" -> amount == cp;
					case "AFTER_CP" -> amount > cp && amount < cp + hp;
					default -> false;
				}), "bounded positive write below, at or above current CP");
				final var expected = AcademyMechanisticModel.damagePools(hp, cp, amount, true).orElseThrow();
				if (expected.remainingHp() != Double.parseDouble(f[5]) || expected.remainingCp() != Double.parseDouble(f[6]))
				{ qualified.remove(byId.get(f[0])); }
			}
		}
		for (var control : controls)
		{
			if (distinct.getOrDefault(control.id(), Set.of()).size() != 3) { qualified.remove(control.shape()); }
		}
	}

	static Set<Shape> read(Path path, String pin, String index, String environment, String family, Map<String, OpeningBoundary> candidates,
		String trainer) throws IOException
	{
		return read(path, pin, index, environment, family, candidates, trainer, "");
	}

	static Set<Shape> read(Path path, String pin, String index, String environment, String family, Map<String, OpeningBoundary> candidates,
		String trainer, String conditioned) throws IOException
	{
		final boolean pvp = !conditioned.isEmpty();
		final var shapes = pvp ? PVP : PVE;
		final var proof = manifest(path, pin, pvp ? CHARGED_PVP_SCHEMA : SCHEMA);
		require(field(proof, "index").equals(index) && field(proof, "environment").equals(environment)
			&& field(proof, "trainer").equals(trainer) && field(proof, "openingFamily").equals(family)
			&& (!pvp || field(proof, "conditioned").equals(conditioned))
			&& field(proof, "drawsPerCondition").equals(Integer.toString(DRAWS))
			&& field(proof, "margin").equals(MARGIN + "\t" + RADIUS), "same calibrated formula, source scope and fixed sample gate");
		final Path plan = table(path, proof, "controls.tsv");
		final var controls = readControls(plan, candidates, shapes);
		final var qualified = evaluate(table(path, proof, "draws.tsv"), controls, shapes);
		if (pvp)
		{
			final Path pools = table(path, proof, "pools.tsv");
			final Path source = table(path, proof, "pool-source.tsv");
			final var original = Files.readAllLines(source);
			require(!original.isEmpty() && original.getFirst().equals(PVP_SCHEMA)
				&& field(proof, "nativePoolSource").equals(digest(source) + "\t" + field(original, "trainer"))
				&& field(original, "index").equals(index) && field(original, "environment").equals(environment)
				&& field(original, "openingFamily").equals(family) && field(original, "conditioned").equals(conditioned)
				&& original.contains("fileSha256\tcontrols.tsv\t" + digest(plan))
				&& original.contains("fileSha256\tpools.tsv\t" + digest(pools)), "reused native pool writes on the identical frozen panel");
			qualifyPools(pools, controls, qualified);
			qualifyCharge(table(path, proof, "charge.tsv"), controls, qualified);
		}
		require(qualified.stream().sorted().map(Enum::name).collect(java.util.stream.Collectors.joining(",")).equals(field(proof, "qualifiedShapes")),
			"recomputed independent damage qualification");
		return qualified;
	}

	private static List<Control> readControls(Path file, Map<String, OpeningBoundary> candidates, Set<Shape> shapes) throws IOException
	{
		final var controls = new ArrayList<Control>();
		final var fixtures = new HashSet<String>();
		final var strata = new HashMap<String, Integer>();
		try (var in = reader(file))
		{
			header(in, PLAN_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == PLAN_COLUMNS.length && fixtures.add(f[3]), "disjoint native calibration controls");
				final var c = new Control(Stage.valueOf(f[0]), Shape.valueOf(f[1]), f[2], f[3]);
				final var boundary = candidates.get(c.id());
				require(boundary != null && boundary.dealsDamage() && boundary.fixture().equals(c.fixture())
					&& shapes.contains(c.shape()) && shape(AcademyObjectivePlan.decode(c.id()), boundary) == c.shape(),
					"unchanged original mechanical domain");
				strata.merge(c.stage() + "/" + c.shape(), 1, Integer::sum);
				controls.add(c);
			}
		}
		require(strata.size() == shapes.size() * Stage.values().length
			&& strata.values().stream().allMatch(n -> n == FIXTURES_PER_STAGE / shapes.size()), "every independent stage covers each stock shape");
		return List.copyOf(controls);
	}

	private AcademyStockDamageCalibration072() { }
}
