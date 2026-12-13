package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.custom.SkillEquipmentFreedomConfig;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Reads an independent stock arena contrast. The output is a diagnostic against a sealed model plan. */
public final class AcademyPassiveArenaChecks
{
	private record PassiveValues(String status, String gear, int weapon, String values) { }
	private record Planned(String fixture, String geometry, PassiveValues day, PassiveValues night)
	{
		PassiveValues at(boolean afterDark) { return afterDark ? night : day; }
	}
	private record Formation(List<String> left, List<String> right, List<String> leftZones, List<String> rightZones) { }
	private record GeometryRef(String fixture, String group) { }
	private record Witness(String status, String reason, String gear, int weapon, String values, boolean night) { }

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
		require(args.length >= 10 && args.length <= 26 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <plan run> <summary SHA> <programme> <index SHA> <stock SHA> <geo SHA> <probe ID> "
				+ "[--geometry-only | --passive-plan=<name>] <driver IDs...>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path planRoot = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final boolean alternate = args[8].startsWith("--passive-plan=");
		final String planName = alternate ? args[8].substring("--passive-plan=".length()) : "plan-evaluated";
		require(planName.matches("[a-z][a-z0-9-]{0,31}"), "plan directory name");
		final Path plan = AcademyCampaign.plain(planRoot.resolve(planName));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(root.resolve("geo"));
		require(stock.startsWith(root) && !stock.equals(root) && !root.equals(planRoot) && args[7].matches("[a-z0-9-]{1,24}")
			&& AcademyKnowledge.stockPin(stock, true).equals(args[5]) && AcademyOrdinaryGeometry.fingerprint(geo).equals(args[6]), "isolated stock and geo pins");
		final String summary = read(AcademyCampaign.plain(plan.resolve("summary.tsv")), 64 * 1024);
		final var contract = AcademyReleaseModelPlan.inspect(plan, summary, args[2], args[5], args[4]);
		contract.verifyBinaries(root.resolve("GameServer.jar"), planRoot.resolve("PhantomCombatTrainer.jar"));
		final boolean geometryOnly = args[8].equals("--geometry-only");
		require(contract.engine().equals(AcademyKnowledge.enginePin())
			&& (geometryOnly || summary.lines().anyMatch(line -> line.equals("passiveStatModel\t" + AcademyPassiveStats.SCHEMA))),
			"exact model engine and passive schema");
		final var wanted = Set.of(Arrays.copyOfRange(args, geometryOnly || alternate ? 9 : 8, args.length));
		final var formations = formations(plan, summary, contract, args[6]);
		final var recipes = new TreeMap<String, Recipe>();
		final var baseline = AcademyProgram070.visitDriverRecipes(Path.of(args[3]), o -> wanted.contains(o.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(baseline.index().equals(args[4]) && recipes.keySet().equals(wanted), "exact accepted index and recipes");
		if (geometryOnly)
		{
			final var references = geometryReferences(plan, summary, wanted);
			require(references.keySet().equals(wanted), "complete pinned geometry sample");
			checkFormations(root, stock, geo, contract, args[6], args[7], recipes, references, formations);
			return;
		}
		final var selected = planned(plan, summary, wanted);
		require(selected.keySet().equals(wanted), "complete pinned passive sample");
		final Path output = root.resolve("passive-arena-" + args[7] + ".tsv");
		require(!Files.exists(output), "exclusive output");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		require(!SkillEquipmentFreedomConfig.isEnabled(), "stock equipment conditions");
		final var world = AcademyActors.idleBaseline();
		final var rows = new ArrayList<String>();
		rows.add(String.join("\t", "ACADEMY_PASSIVE_ARENA_PARITY/1", contract.plan(), contract.index(), contract.stock(),
			contract.engine(), contract.trainer(), AcademyCampaign.trainerPin(), args[6], args[7]));
		rows.add("driver\tfixture\tmodelStatus\tnativeStatus\tnativeReason\tarena\tmodelWeapon\tnativeWeapon\tmodelGear\tnativeGear\tmodelStats\tnativeStats\tnativeWallNanos\tlight");
		final var counts = new TreeMap<String, Integer>();
		for (var entry : recipes.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			final var recipe = entry.getValue();
			final var expected = selected.get(entry.getKey());
			require(AcademyFactorizedPlan.passiveFixture(objective, recipe) && Job.fixturePin(recipe).equals(expected.fixture()), "pinned passive fixture");
			final long started = System.nanoTime();
			final var formation = formations.get(expected.geometry());
			require(expected.geometry().equals("-") || formation != null
				&& expected.geometry().replace("/solo-pve/", "/1x1/").equals(AcademyOrdinaryGeometry.key(recipe, objective.distance())), "exact planned geometry reference");
			final var actual = witness(objective, recipe, expected, formation);
			final long elapsed = System.nanoTime() - started;
			AcademyActors.requireIdle(world);
			counts.merge(actual.status(), 1, Integer::sum);
			final var model = expected.at(actual.night());
			rows.add(String.join("\t", entry.getKey(), expected.fixture(), model.status(), actual.status(), actual.reason(), recipe.arena(),
				Integer.toString(model.weapon()), Integer.toString(actual.weapon()), model.gear(), actual.gear(), model.values(),
				actual.values(), Long.toString(elapsed), actual.night() ? "NIGHT" : "DAY"));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		Files.writeString(output, String.join("\n", rows) + "\n", StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		System.out.printf("ACADEMY_072_PASSIVE_ARENA cases=%d statuses=%s nativeCombatJobs=0 verifiedRows=0 sha=%s%n",
			recipes.size(), counts, PhantomSimCompatibility052.fileFingerprint(output));
	}

	private static Map<String, Planned> planned(Path plan, String summary, Set<String> wanted) throws IOException
	{
		final Path path = AcademyCampaign.plain(plan.resolve("passive-work.tsv.gz"));
		final String pin = PhantomSimCompatibility052.fileFingerprint(path);
		require(summary.lines().anyMatch(line -> line.equals("fileSha256\tpassive-work.tsv.gz\t" + pin)), "pinned passive values");
		final var found = new TreeMap<String, Planned>();
		try (var in = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)), StandardCharsets.UTF_8)))
		{
			require(("driver\tprimaryFixture\trank\tplayerClass\tlevel\tgear\tstockRule\tmodelUnits\tmodelResult\tequipmentFingerprint"
				+ "\tweaponId\tstatPairs\tremaining\tgeometryWitness\tnightResult\tnightEquipmentFingerprint\tnightWeaponId\tnightStatPairs")
				.equals(in.readLine()), "passive work schema");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				if (!wanted.contains(fields[0])) { continue; }
				require(fields.length == 18 && fields[6].equals("PASSIVE_STATS") && fields[7].equals("2")
					&& !fields[8].equals("MODEL_PENDING") && !fields[14].equals("MODEL_PENDING"), "materialized passive result");
				final var day = new PassiveValues(fields[8], fields[9], Integer.parseInt(fields[10]), fields[11]);
				final var night = new PassiveValues(fields[14], fields[15], Integer.parseInt(fields[16]), fields[17]);
				final var previous = found.putIfAbsent(fields[0], new Planned(fields[1], fields[13], day, night));
				require(previous == null, "duplicate passive result");
			}
		}
		require(PhantomSimCompatibility052.fileFingerprint(path).equals(pin), "stable passive values");
		return found;
	}

	private static Map<String, GeometryRef> geometryReferences(Path plan, String summary, Set<String> wanted) throws IOException
	{
		final Path path = AcademyCampaign.plain(plan.resolve("drivers.tsv.gz"));
		final String pin = PhantomSimCompatibility052.fileFingerprint(path);
		require(summary.lines().anyMatch(line -> line.equals("fileSha256\tdrivers.tsv.gz\t" + pin)), "pinned driver table");
		final var found = new TreeMap<String, GeometryRef>();
		try (var in = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)), StandardCharsets.UTF_8)))
		{
			require(("driver\tfixture\tlevelMin\tlevelMax\tdistance\tsource\tfirstRank\tsecondRank\tdefinitionObligation\tcontextObligation"
				+ "\tcandidateRules\tnativeObligation\tdiagnosticFamily\tgeometryWitness").equals(in.readLine()), "driver geometry columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final int end = line.indexOf('\t');
				if (end < 0 || !wanted.contains(line.substring(0, end))) { continue; }
				final var row = line.split("\t", -1);
				require(row.length == 14 && found.putIfAbsent(row[0], new GeometryRef(row[1], row[13])) == null, "unique driver geometry");
			}
		}
		require(PhantomSimCompatibility052.fileFingerprint(path).equals(pin), "stable driver geometry");
		return found;
	}

	private static void checkFormations(Path root, Path stock, Path geo, AcademyReleaseModelPlan contract, String geoPin, String probe,
		Map<String, Recipe> recipes, Map<String, GeometryRef> references, Map<String, Formation> formations) throws Exception
	{
		final Path output = root.resolve("ordinary-geometry-" + probe + ".tsv");
		require(!Files.exists(output), "exclusive geometry output");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final var rows = new ArrayList<String>();
		rows.add(String.join("\t", "ACADEMY_ORDINARY_GEOMETRY_NATIVE/1", contract.plan(), contract.index(), contract.stock(),
			contract.engine(), contract.trainer(), AcademyCampaign.trainerPin(), geoPin, probe));
		rows.add("driver\tfixture\tgroup\tleftSeats\trightSeats\tstatus");
		for (var entry : recipes.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			final var recipe = entry.getValue();
			final var ref = references.get(entry.getKey());
			final var formation = formations.get(ref.group());
			require(formation != null && AcademyOrdinaryGeometry.candidate(objective) && !recipe.holdout() && objective.matchesFixture(recipe)
				&& Job.fixturePin(recipe).equals(ref.fixture()) && AcademyOrdinaryGeometry.key(recipe, objective.distance()).equals(ref.group()),
				"exact ordinary geometry reference");
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), "ordinary"))
			{
				verifyFormation(scene, formation);
			}
			AcademyActors.requireIdle(world);
			rows.add(String.join("\t", entry.getKey(), ref.fixture(), ref.group(), Integer.toString(formation.left().size()),
				Integer.toString(formation.right().size()), "EXACT_GEOMETRY"));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		Files.writeString(output, String.join("\n", rows) + "\n", StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		System.out.printf("ACADEMY_072_ORDINARY_GEOMETRY_NATIVE cases=%d nativeCombatJobs=0 verifiedRows=0 sha=%s%n",
			recipes.size(), PhantomSimCompatibility052.fileFingerprint(output));
	}

	private static Witness witness(Objective objective, Recipe recipe, Planned expected, Formation formation) throws Exception
	{
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		require(AcademyPassiveStats.stockDefinition(rank), "stock numerical passive");
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), "ordinary", true, rank, false, null))
		{
			final var actor = scene.left().getFirst();
			require(scene.contains(actor) && actor.isSpawned() && World.getInstance().findObject(actor.getObjectId()) == actor
				&& actor.isInsideZone(ZoneId.PVP) && !actor.isInCombat(), "admitted native arena actor");
			if (formation != null)
			{
				verifyFormation(scene, formation);
				System.out.printf("ACADEMY_072_PASSIVE_GEOMETRY_NATIVE group=%s driver=%s%n", expected.geometry(), objective.id());
			}
			final boolean night = GameTimeTaskManager.getInstance().isNight();
			final var model = expected.at(night);
			final String refusal = actor.getKnownSkill(rank.getId()) == rank ? "" : AcademyAcquisition066.prepare(actor, rank);
			final var held = actor.getActiveWeaponItem();
			final int weapon = held == null ? 0 : held.getId();
			final String gear = AcademyMechanics.equipmentFingerprint(actor);
			if (!refusal.isEmpty() || actor.getKnownSkill(rank.getId()) != rank)
			{
				return new Witness("NATIVE_RANK_REFUSED", refusal.isEmpty() ? "EXACT_RANK_NOT_ACQUIRED" : refusal, gear, weapon, "-", night);
			}
			final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
			final var stats = AcademyPassiveStatsChecks.directStock(actor, rank);
			final String values = new AcademyPassiveStats.FixtureResult("NATIVE", gear, weapon, stats).values();
			final var restored = AcademyScenario066.optionStats(actor);
			if (GameTimeTaskManager.getInstance().isNight() != night)
			{ return new Witness("NATIVE_STATE_DRIFT", "DAY_NIGHT_TRANSITION", gear, weapon, values, night); }
			if (actor.getKnownSkill(rank.getId()) != rank || !gear.equals(AcademyMechanics.equipmentFingerprint(actor)))
			{ return new Witness("NATIVE_STATE_DRIFT", "RANK_OR_GEAR", gear, weapon, values, night); }
			if (actor.getCurrentHp() != hp || actor.getCurrentMp() != mp || actor.getCurrentCp() != cp || !stats.with().equals(restored))
			{
				final String statDrift = stats.with().entrySet().stream().filter(e -> !e.getValue().equals(restored.get(e.getKey())))
					.map(Map.Entry::getKey).collect(Collectors.joining(","));
				final String reason = "HP=" + hp + ">" + actor.getCurrentHp() + ",MP=" + mp + ">" + actor.getCurrentMp()
					+ ",CP=" + cp + ">" + actor.getCurrentCp() + ",stats=" + statDrift;
				return new Witness("NATIVE_STATE_DRIFT", reason, gear, weapon, values, night);
			}
			final String status;
			if (!model.status().equals("COMPUTED_PRE_SPAWN")) { status = "MODEL_REFUSED_NATIVE_ACQUIRED"; }
			else if (weapon != model.weapon() || !gear.equals(model.gear())) { status = "NATIVE_GEAR_DIFFERS"; }
			else { status = values.equals(model.values()) ? "EXACT_STAT_PARITY" : "NATIVE_STATS_DIFFER"; }
			return new Witness(status, "-", gear, weapon, values, night);
		}
		catch (AcademyActors.Unsupported refusal)
		{
			if (refusal.getSuppressed().length != 0) { throw refusal; }
			return new Witness("NATIVE_SCENE_REFUSED", refusal.getMessage(), "-", 0, "-", GameTimeTaskManager.getInstance().isNight());
		}
	}

	private static Map<String, Formation> formations(Path plan, String summary, AcademyReleaseModelPlan contract, String geoPin) throws IOException
	{
		final String newPrefix = "fileSha256\t" + AcademyOrdinaryGeometry.FILE + "\t";
		final boolean legacy = summary.lines().noneMatch(line -> line.startsWith(newPrefix));
		final String filename = legacy ? "passive-geometry.tsv" : AcademyOrdinaryGeometry.FILE;
		final String prefix = "fileSha256\t" + filename + "\t";
		final var pin = summary.lines().filter(line -> line.startsWith(prefix)).findFirst();
		if (pin.isEmpty()) { return Map.of(); }
		final Path file = AcademyCampaign.plain(plan.resolve(filename));
		final String text = read(file, 1024 * 1024);
		final var lines = text.lines().toList();
		final String schema = legacy ? "ACADEMY_PASSIVE_GEOMETRY/1" : AcademyOrdinaryGeometry.SCHEMA;
		final String columns = legacy ? "group\tdrivers\tgeometry\townerPoint\topponentPoint\townerZones\topponentZones" : AcademyOrdinaryGeometry.COLUMNS;
		require(pin.get().equals(prefix + PhantomCombatScenarioGenerator.digest(text)) && lines.size() >= 2
			&& lines.getFirst().equals(String.join("\t", schema, contract.engine(), contract.stock(), geoPin, contract.index()))
			&& lines.get(1).equals(columns), "sealed formation table");
		final var result = new TreeMap<String, Formation>();
		for (String line : lines.subList(2, lines.size()))
		{
			final var row = line.split("\t", -1);
			require(row.length == 7, "formation schema");
			if (row[2].equals(AcademyOrdinaryGeometry.EXACT))
			{
				require(result.putIfAbsent(row[0], new Formation(seats(row[3]), seats(row[4]), seats(row[5]), seats(row[6]))) == null,
					"duplicate formation");
			}
		}
		return result;
	}

	private static List<String> seats(String values) { return List.of(values.split("\\|", -1)); }

	private static void verifyFormation(AcademyActors scene, Formation formation) throws IOException
	{
		verifyPlacement(scene.left(), formation.left(), formation.leftZones());
		verifyPlacement(scene.right().isEmpty() ? scene.monsters() : scene.right(), formation.right(), formation.rightZones());
	}

	private static void verifyPlacement(List<? extends Creature> roster, List<String> points, List<String> overlays) throws IOException
	{
		require(points.size() == roster.size() && overlays.size() == roster.size(), "native formation roster");
		for (int i = 0; i < roster.size(); i++)
		{
			final var actor = roster.get(i);
			final var zones = ZoneManager.getInstance().getLoadedZones(actor.getX(), actor.getY(), actor.getZ()).orElseThrow();
			require(points.get(i).equals(AcademyOrdinaryGeometry.coordinates(actor)) && overlays.get(i).equals(AcademyOrdinaryGeometry.overlayIds(zones))
				&& zones.stream().allMatch(zone -> zone.isCharacterInZone(actor)), "native formation positions and zone registration");
		}
	}

	private static void require(boolean condition, String message) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_PASSIVE_ARENA " + message); }
	}

	private AcademyPassiveArenaChecks() { }
}
