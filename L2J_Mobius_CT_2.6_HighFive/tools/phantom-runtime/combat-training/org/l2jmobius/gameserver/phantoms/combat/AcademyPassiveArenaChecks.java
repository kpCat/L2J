package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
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
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.custom.SkillEquipmentFreedomConfig;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Reads an independent stock arena contrast. The output is a diagnostic against a sealed model plan. */
public final class AcademyPassiveArenaChecks
{
	private record Planned(String fixture, String status, String gear, int weapon, String values) { }
	private record Witness(String status, String reason, String gear, int weapon, String values) { }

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
		require(args.length >= 10 && args.length <= 25 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <plan run> <summary SHA> <programme> <index SHA> <stock SHA> <geo SHA> <probe ID> <driver IDs...>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path planRoot = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path plan = AcademyCampaign.plain(planRoot.resolve("plan-evaluated"));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(root.resolve("geo"));
		require(stock.startsWith(root) && !stock.equals(root) && !root.equals(planRoot) && args[7].matches("[a-z0-9-]{1,24}")
			&& AcademyKnowledge.stockPin(stock, true).equals(args[5]) && geometry(geo).equals(args[6]), "isolated stock and geo pins");
		final String summary = read(AcademyCampaign.plain(plan.resolve("summary.tsv")), 64 * 1024);
		final var contract = AcademyReleaseModelPlan.inspect(plan, summary, args[2], args[5], args[4]);
		contract.verifyBinaries(root.resolve("GameServer.jar"), planRoot.resolve("PhantomCombatTrainer.jar"));
		require(contract.engine().equals(AcademyKnowledge.enginePin())
			&& summary.lines().anyMatch(line -> line.equals("passiveStatModel\t" + AcademyPassiveStats.SCHEMA)), "exact model engine and passive schema");
		final var wanted = Set.of(Arrays.copyOfRange(args, 8, args.length));
		final var selected = planned(plan, summary, wanted);
		require(selected.keySet().equals(wanted), "complete pinned passive sample");
		final var recipes = new TreeMap<String, Recipe>();
		final var baseline = AcademyProgram070.visitDriverRecipes(Path.of(args[3]), o -> wanted.contains(o.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(baseline.index().equals(args[4]) && recipes.keySet().equals(wanted), "exact accepted index and recipes");
		final Path output = root.resolve("passive-arena-" + args[7] + ".tsv");
		require(!Files.exists(output), "exclusive output");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		require(!SkillEquipmentFreedomConfig.isEnabled(), "stock equipment conditions");
		final var world = AcademyActors.idleBaseline();
		final var rows = new ArrayList<String>();
		rows.add(String.join("\t", "ACADEMY_PASSIVE_ARENA_PARITY/1", contract.plan(), contract.index(), contract.stock(),
			contract.engine(), contract.trainer(), AcademyCampaign.trainerPin(), args[6], args[7]));
		rows.add("driver\tfixture\tmodelStatus\tnativeStatus\tnativeReason\tarena\tmodelWeapon\tnativeWeapon\tmodelGear\tnativeGear\tmodelStats\tnativeStats\tnativeWallNanos");
		final var counts = new TreeMap<String, Integer>();
		for (var entry : recipes.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			final var recipe = entry.getValue();
			final var expected = selected.get(entry.getKey());
			require(AcademyFactorizedPlan.passiveFixture(objective, recipe) && Job.fixturePin(recipe).equals(expected.fixture()), "pinned passive fixture");
			final long started = System.nanoTime();
			final var actual = witness(objective, recipe, expected);
			final long elapsed = System.nanoTime() - started;
			AcademyActors.requireIdle(world);
			counts.merge(actual.status(), 1, Integer::sum);
			rows.add(String.join("\t", entry.getKey(), expected.fixture(), expected.status(), actual.status(), actual.reason(), recipe.arena(),
				Integer.toString(expected.weapon()), Integer.toString(actual.weapon()), expected.gear(), actual.gear(), expected.values(),
				actual.values(), Long.toString(elapsed)));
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
				+ "\tweaponId\tstatPairs\tremaining").equals(in.readLine()), "passive work schema");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				if (!wanted.contains(fields[0])) { continue; }
				require(fields.length == 13 && fields[6].equals("PASSIVE_STATS") && fields[7].equals("1")
					&& (fields[8].equals("COMPUTED_PRE_SPAWN") || fields[8].equals("UNACQUIRED_OR_UNSTABLE_RANK")), "materialized passive result");
				final var previous = found.putIfAbsent(fields[0], new Planned(fields[1], fields[8], fields[9], Integer.parseInt(fields[10]), fields[11]));
				require(previous == null, "duplicate passive result");
			}
		}
		require(PhantomSimCompatibility052.fileFingerprint(path).equals(pin), "stable passive values");
		return found;
	}

	private static Witness witness(Objective objective, Recipe recipe, Planned expected) throws Exception
	{
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		require(AcademyPassiveStats.stockDefinition(rank), "stock numerical passive");
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), "ordinary", true, rank, false, null))
		{
			final var actor = scene.left().getFirst();
			require(scene.contains(actor) && actor.isSpawned() && World.getInstance().findObject(actor.getObjectId()) == actor
				&& actor.isInsideZone(ZoneId.PVP) && !actor.isInCombat(), "admitted native arena actor");
			final String refusal = actor.getKnownSkill(rank.getId()) == rank ? "" : AcademyAcquisition066.prepare(actor, rank);
			final var held = actor.getActiveWeaponItem();
			final int weapon = held == null ? 0 : held.getId();
			final String gear = AcademyMechanics.equipmentFingerprint(actor);
			if (!refusal.isEmpty() || actor.getKnownSkill(rank.getId()) != rank)
			{
				return new Witness("NATIVE_RANK_REFUSED", refusal.isEmpty() ? "EXACT_RANK_NOT_ACQUIRED" : refusal, gear, weapon, "-");
			}
			final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
			final var stats = AcademyPassiveStatsChecks.directStock(actor, rank);
			final String values = new AcademyPassiveStats.FixtureResult("NATIVE", gear, weapon, stats).values();
			final var restored = AcademyScenario066.optionStats(actor);
			if (actor.getKnownSkill(rank.getId()) != rank || !gear.equals(AcademyMechanics.equipmentFingerprint(actor)))
			{ return new Witness("NATIVE_STATE_DRIFT", "RANK_OR_GEAR", gear, weapon, values); }
			if (actor.getCurrentHp() != hp || actor.getCurrentMp() != mp || actor.getCurrentCp() != cp || !stats.with().equals(restored))
			{
				final String statDrift = stats.with().entrySet().stream().filter(e -> !e.getValue().equals(restored.get(e.getKey())))
					.map(Map.Entry::getKey).collect(Collectors.joining(","));
				final String reason = "HP=" + hp + ">" + actor.getCurrentHp() + ",MP=" + mp + ">" + actor.getCurrentMp()
					+ ",CP=" + cp + ">" + actor.getCurrentCp() + ",stats=" + statDrift;
				return new Witness("NATIVE_STATE_DRIFT", reason, gear, weapon, values);
			}
			final String status;
			if (!expected.status().equals("COMPUTED_PRE_SPAWN")) { status = "MODEL_REFUSED_NATIVE_ACQUIRED"; }
			else if (weapon != expected.weapon() || !gear.equals(expected.gear())) { status = "NATIVE_GEAR_DIFFERS"; }
			else { status = values.equals(expected.values()) ? "EXACT_STAT_PARITY" : "NATIVE_STATS_DIFFER"; }
			return new Witness(status, "-", gear, weapon, values);
		}
		catch (AcademyActors.Unsupported refusal)
		{
			if (refusal.getSuppressed().length != 0) { throw refusal; }
			return new Witness("NATIVE_SCENE_REFUSED", refusal.getMessage(), "-", 0, "-");
		}
	}

	private static String geometry(Path geo) throws IOException
	{
		try (var entries = Files.list(geo))
		{
			final var tiles = entries.sorted().toList();
			require(!tiles.isEmpty(), "owned stock geo");
			final var pins = new StringBuilder();
			for (Path tile : tiles)
			{
				require(tile.getFileName().toString().matches("[0-9]{2}_[0-9]{2}\\.l2j")
					&& Files.isRegularFile(AcademyCampaign.plain(tile)), "exact geo tile");
				pins.append(tile.getFileName()).append('\t').append(PhantomSimCompatibility052.fileFingerprint(tile)).append('\n');
			}
			return digest(pins.toString());
		}
	}

	private static void require(boolean condition, String message) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_PASSIVE_ARENA " + message); }
	}

	private AcademyPassiveArenaChecks() { }
}
