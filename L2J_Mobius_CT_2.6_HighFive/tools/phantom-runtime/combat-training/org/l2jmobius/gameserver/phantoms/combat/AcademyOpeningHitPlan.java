package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData.Side;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Computes stock hit-roll thresholds for exact, unpublished solo PvE opening states. */
public final class AcademyOpeningHitPlan
{
	private static final String SCHEMA = "ACADEMY_OPENING_HIT_WORK/1";
	private static final String DRIVERS = "opening-hit-drivers.tsv.gz";
	private static final String THRESHOLDS = "opening-hit-thresholds.tsv";
	private static final List<Integer> HEIGHTS = List.of(-51, 0, 51);
	private record FixtureOwner(int clazz, int level, AcademyScenarioSpec.Gear gear, WeaponType weapon, int npc) { }
	private record Inputs(int accuracy, int evasion)
	{
		int difference() { return accuracy - evasion; }
	}
	private record Opening(String equipment, Inputs day, Inputs night, String status) { }
	private record Interval(int low, int high)
	{
		String encode() { return low + ":" + high; }
		boolean fixed() { return low == high; }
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
		final boolean parity = args.length >= 9 && args.length <= 17 && args[5].equals("--parity");
		require((args.length == 6 || parity) && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <programme> <index SHA> <engine SHA> <stock SHA> <output name | --parity <geo SHA> <driver IDs...>>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path programme = AcademyCampaign.plain(Path.of(args[1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && AcademyKnowledge.enginePin().equals(args[3])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[4])
			&& PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(args[2]), "pinned isolated inputs");
		if (parity)
		{
			final Path geo = AcademyCampaign.plain(root.resolve("geo"));
			require(AcademyOrdinaryGeometry.fingerprint(geo).equals(args[6]), "pinned geo");
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(stock, geo);
			check(programme, args[2], Set.of(Arrays.copyOfRange(args, 7, args.length)));
		}
		else
		{
			require(args[5].matches("[a-z0-9-]{1,32}"), "exclusive output name");
			AcademyCampaign.loadCatalogueStock(stock, true);
			export(programme, Files.createDirectory(root.resolve(args[5])), args[2], args[3], args[4]);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static boolean candidate(Objective driver)
	{
		return driver.domain() == 'o' && driver.leftSize() == 1 && driver.rightSize() == 1 && driver.distance() > 0
			&& !driver.fixturePin().isEmpty() && driver.blindFixturePin().isEmpty() && AcademyBasicAttackModel.directDriver(driver);
	}

	private static void export(Path programme, Path output, String index, String engine, String stock) throws Exception
	{
		final var openings = new HashMap<FixtureOwner, Opening>();
		final var targets = new HashMap<Integer, Monster>();
		final Map<Integer, int[]> thresholds = new TreeMap<>();
		final Map<String, Integer> byStatus = new TreeMap<>();
		final int[] total = { 0 };
		final int[] terrainInvariants = new int[2];
		final long started = System.nanoTime();
		final AcademyProgram070.PlanBaseline baseline;
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(output.resolve(DRIVERS),
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, "driver", "fixture", "status", "npc", "equipment", "dayAccuracy", "dayEvasion",
				"nightAccuracy", "nightEvasion", "dayKey", "nightKey", "dayThresholdRange", "nightThresholdRange", "nativeQualification");
			baseline = AcademyProgram070.visitDriverRecipes(programme, AcademyOpeningHitPlan::candidate, (driver, recipe) ->
			{
				total[0]++;
				if (!candidate(driver)) { return; }
				if (!AcademyActors.detachedBasicFixture(recipe) || !driver.matchesFixture(recipe))
				{
					byStatus.merge("UNRESOLVED_PREPARATION", 1, Integer::sum);
					return;
				}
				final var spec = recipe.setup().npcs().getFirst();
				final var key = new FixtureOwner(recipe.leftClasses()[0], recipe.level(), recipe.setup().left().getFirst().gear(),
					driver.weaponFamily(), spec.id());
				var opening = openings.get(key);
				if (opening == null)
				{
					final var target = targets.computeIfAbsent(spec.id(), id -> new Monster(NpcData.getInstance().getTemplate(id)));
					opening = prepare(recipe, driver, target);
					openings.put(key, opening);
				}
				byStatus.merge(opening.status(), 1, Integer::sum);
				if (opening.day() == null)
				{
					row(out, driver.id(), driver.fixturePin(), opening.status(), spec.id(), "-", "-", "-", "-", "-", "-", "-", "-", "-", "REQUIRED");
					return;
				}
				final int day = opening.day().difference(), night = opening.night().difference();
				final var dayRange = interval(thresholds.computeIfAbsent(day, AcademyOpeningHitPlan::thresholds), false);
				final var nightRange = interval(thresholds.computeIfAbsent(night, AcademyOpeningHitPlan::thresholds), true);
				if (dayRange.fixed() && nightRange.fixed())
				{
					terrainInvariants[0]++;
					if (dayRange.equals(nightRange)) { terrainInvariants[1]++; }
				}
				row(out, driver.id(), driver.fixturePin(), opening.status(), spec.id(), opening.equipment(), opening.day().accuracy(),
					opening.day().evasion(), opening.night().accuracy(), opening.night().evasion(), day, night,
					dayRange.encode(), nightRange.encode(), "REQUIRED");
			});
			require(baseline.index().equals(index) && total[0] == AcademyProgram070.DRIVER_COUNT, "complete pinned denominator");
		}
		finally { targets.values().forEach(Monster::deleteMe); }
		final int computed = byStatus.getOrDefault("PRE_SPAWN", 0);
		final var condition = HitConditionBonusData.getInstance();
		try (var out = Files.newBufferedWriter(output.resolve(THRESHOLDS), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(out, "accuracyDifference", "light", "height", "side", "stockBonus", "inclusiveThreshold");
			for (var entry : thresholds.entrySet())
			{
				int i = 0;
				for (boolean night : List.of(false, true))
				{
					for (int height : HEIGHTS)
					{
						for (Side side : Side.values())
						{
							row(out, entry.getKey(), night ? "NIGHT" : "DAY", height, side,
								condition.getConditionBonus(height, night, side), entry.getValue()[i++]);
						}
					}
				}
			}
		}
		final long elapsed = System.nanoTime() - started;
		try (var out = Files.newBufferedWriter(output.resolve("summary.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "engine", engine);
			row(out, "stock", stock);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "denominator", total[0]);
			row(out, "baselineClosures", baseline.closed());
			row(out, "unclosedAfterPlan", total[0] - baseline.closed());
			row(out, "frozenInputs", computed);
			row(out, "nativeActorPreparations", openings.size());
			row(out, "distinctStockAccuracyDifferences", thresholds.size());
			row(out, "stockThresholdFunctionCalls", thresholds.size() * 18);
			row(out, "unfoldedStockThresholdCalls", computed * 18);
			row(out, "fixedAcrossHeightAndHeadingBothPhases", terrainInvariants[0]);
			row(out, "fixedAcrossHeightHeadingAndLight", terrainInvariants[1]);
			row(out, "verifiedClosures", 0);
			row(out, "provenNativeJobsSaved", 0);
			row(out, "elapsedNanos", elapsed);
			for (var entry : byStatus.entrySet()) { row(out, "status", entry.getKey(), entry.getValue()); }
			for (String name : List.of(DRIVERS, THRESHOLDS))
			{ row(out, "fileSha256", name, PhantomSimCompatibility052.fileFingerprint(output.resolve(name))); }
		}
		System.out.printf("ACADEMY_OPENING_HIT_PLAN drivers=%d preparations=%d computed=%d thresholdKeys=%d statuses=%s wallNs=%d%n",
			total[0], openings.size(), computed, thresholds.size(), byStatus, elapsed);
	}

	private static Opening prepare(Recipe recipe, Objective objective, Creature target) throws IOException
	{
		try
		{
			return AcademyActors.readDetachedBasicOwner(recipe, objective.weaponFamily(), actor -> new Opening(
				AcademyMechanics.equipmentFingerprint(actor), capture(actor, target, false), capture(actor, target, true), "PRE_SPAWN"));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length != 0) { throw new IOException("ACADEMY_OPENING_CLEANUP", unavailable); }
			return new Opening("-", null, null, unavailable.getMessage().split(":", 2)[0]);
		}
		catch (Exception failure) { throw new IOException("ACADEMY_OPENING_INPUTS " + objective.id(), failure); }
	}

	private static Inputs capture(Player owner, Creature target, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () -> new Inputs(owner.getAccuracy(), target.getEvasionRate(owner)));
	}

	private static int[] thresholds(int difference)
	{
		final var result = new int[18];
		final var stock = HitConditionBonusData.getInstance();
		int offset = 0;
		for (boolean night : List.of(false, true))
		{
			for (int height : HEIGHTS)
			{
				for (Side side : Side.values())
				{ result[offset++] = Formulas.physicalHitChance(difference, stock.getConditionBonus(height, night, side)); }
			}
		}
		return result;
	}

	private static Interval interval(int[] thresholds, boolean night)
	{
		final int half = thresholds.length / 2;
		final var range = Arrays.stream(thresholds, night ? half : 0, night ? thresholds.length : half).summaryStatistics();
		return new Interval(range.getMin(), range.getMax());
	}

	private static void check(Path programme, String index, Set<String> ids) throws Exception
	{
		final var fixtures = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, o -> ids.contains(o.id()),
			(driver, recipe) -> { if (recipe != null) { fixtures.put(driver.id(), recipe); } });
		require(accepted.index().equals(index) && fixtures.keySet().equals(ids), "exact non-holdout parity recipes");
		final var idle = AcademyActors.idleBaseline();
		for (var entry : fixtures.entrySet())
		{
			final Objective driver = AcademyObjectivePlan.decode(entry.getKey());
			final Recipe recipe = entry.getValue();
			require(candidate(driver) && driver.matchesFixture(recipe) && AcademyActors.detachedBasicFixture(recipe), "admitted parity recipe");
			final var npc = recipe.setup().npcs().getFirst();
			final var preview = new Monster(NpcData.getInstance().getTemplate(npc.id()));
			final Opening opening;
			try { opening = prepare(recipe, driver, preview); }
			finally { preview.deleteMe(); }
			require(opening.day() != null, "unpublished fixture prepared");
			try (var scene = AcademyActors.open(recipe, 0, driver.distance(), driver.weaponFamily(), driver.encounter(), false, null, false, null))
			{
				final var owner = scene.left().getFirst();
				final var target = scene.monsters().getFirst();
				require(owner.isInsideZone(ZoneId.PVP) && World.getInstance().findObject(owner.getObjectId()) == owner
					&& !owner.isInCombat() && AcademyMechanics.equipmentFingerprint(owner).equals(opening.equipment()), "placed stock paperdoll");
				checkPlacement(owner, target, opening, false);
				checkPlacement(owner, target, opening, true);
			}
			AcademyActors.requireIdle(idle);
			System.out.printf("ACADEMY_OPENING_HIT_NATIVE driver=%s day=%d night=%d%n",
				driver.id(), opening.day().difference(), opening.night().difference());
		}
		System.out.printf("ACADEMY_OPENING_HIT_PARITY cases=%d nativeCombatJobs=0 verifiedClosures=0%n", fixtures.size());
	}

	private static void checkPlacement(Player owner, Creature target, Opening opening, boolean night) throws Exception
	{
		ConditionGameTime.withStockCaptureNight(night, () ->
		{
			final var expected = night ? opening.night() : opening.day();
			require(expected.equals(new Inputs(owner.getAccuracy(), target.getEvasionRate(owner))), "independent placed accuracy and evasion");
			final int height = owner.getZ() - target.getZ();
			final Side side = owner.isBehind(target) ? Side.BACK : owner.isInFrontOf(target) ? Side.FRONT : Side.FLANK;
			final double bonus = HitConditionBonusData.getInstance().getConditionBonus(height, night, side);
			require(Formulas.physicalHitChance(expected.difference(), bonus) == Formulas.physicalHitChance(owner, target, night),
				"native inclusive hit roll");
			return null;
		});
	}

	private static void row(BufferedWriter out, Object... fields) throws IOException
	{
		for (int i = 0; i < fields.length; i++)
		{
			if (i != 0) { out.write('\t'); }
			out.write(fields[i].toString());
		}
		out.write('\n');
	}

	private static void require(boolean condition, String reason) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_OPENING_HIT " + reason); }
	}

	private AcademyOpeningHitPlan() { }
}
