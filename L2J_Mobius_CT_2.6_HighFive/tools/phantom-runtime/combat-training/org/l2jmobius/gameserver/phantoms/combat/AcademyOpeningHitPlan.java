package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
import org.l2jmobius.gameserver.model.actor.enums.creature.Position;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Computes stock hit and critical rolls on fixed ordinary opening states. */
public final class AcademyOpeningHitPlan
{
	private static final String SCHEMA = "ACADEMY_OPENING_HIT_WORK/2";
	private static final String DYE_SCHEMA = "ACADEMY_OPENING_HENNA_WORK/1";
	private static final String DRIVERS = "opening-hit-drivers.tsv.gz";
	private static final String THRESHOLDS = "opening-hit-thresholds.tsv";
	private static final String CRITICAL = "opening-critical-profiles.tsv";
	private static final List<Integer> HEIGHTS = List.of(-51, 0, 51);
	private static final List<Integer> HEADING_OFFSETS = List.of(0, 0x4000, 0x8000);
	private static final int CRITICAL_CHECK_DRAWS = 4096;
	private record FixtureOwner(int clazz, int level, AcademyScenarioSpec.Gear gear, WeaponType weapon, int npc, int separation) { }
	private record DyeBase(int clazz, int level, List<AcademyScenarioSpec.Piece> pieces, WeaponType weapon) { }
	private record DyeTarget(int npc, int separation) { }
	private record DyeDriver(String id, String fixture, DyeTarget target) { }
	private record DyeGroup(Recipe base, Map<List<Integer>, List<DyeDriver>> variants)
	{
		DyeGroup(Recipe base) { this(base, new LinkedHashMap<>()); }
	}
	private record DyeBenchmark(int variants, long independentNanos, long sharedNanos) { }
	record Inputs(int accuracy, int evasion)
	{
		int difference() { return accuracy - evasion; }
	}
	record CriticalProfile(List<Integer> day, List<Integer> night)
	{
		CriticalProfile
		{
			day = List.copyOf(day);
			night = List.copyOf(night);
		}

		String key()
		{
			return java.util.stream.Stream.concat(day.stream(), night.stream()).map(Object::toString)
				.collect(java.util.stream.Collectors.joining(","));
		}

		int threshold(boolean afterDark, Position position) { return (afterDark ? night : day).get(position.ordinal()); }
		boolean variesByHeading() { return day.stream().distinct().count() > 1 || night.stream().distinct().count() > 1; }
	}
	record Opening(String equipment, Inputs day, Inputs night, CriticalProfile critical, String status) { }
	private record NativeCritical(double threshold, int acceptedRolls, int sampledSuccesses) { }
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
		final boolean critical = args.length >= 9 && args.length <= 22 && args[5].equals("--critical-probes");
		final boolean dyes = args.length == 7 && args[5].equals("--dye-work");
		final boolean augments = args.length == 7 && args[5].equals("--augment-work");
		require((args.length == 6 || parity || critical || dyes || augments) && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <programme> <index SHA> <engine SHA> <stock SHA> "
				+ "<output name | --dye-work <output name> | --augment-work <output name> | --parity <geo SHA> <IDs...>"
				+ " | --critical-probes <geo SHA> <output name> <IDs...>>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path programme = AcademyCampaign.plain(Path.of(args[1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && AcademyKnowledge.enginePin().equals(args[3])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[4])
			&& PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(args[2]), "pinned isolated inputs");
		if (parity || critical)
		{
			final Path geo = AcademyCampaign.plain(root.resolve("geo"));
			require(AcademyOrdinaryGeometry.fingerprint(geo).equals(args[6]), "pinned geo");
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(stock, geo);
			if (critical)
			{
				require(args[7].matches("[a-z0-9-]{1,32}"), "exclusive critical probe name");
				checkCritical(programme, args[2], Set.of(Arrays.copyOfRange(args, 8, args.length)), root.resolve(args[7] + ".tsv"), args);
			}
			else { check(programme, args[2], Set.of(Arrays.copyOfRange(args, 7, args.length))); }
		}
		else
		{
			final String name = args[dyes || augments ? 6 : 5];
			require(name.matches("[a-z0-9-]{1,32}"), "exclusive output name");
			AcademyCampaign.loadCatalogueStock(stock, true);
			final Path output = Files.createDirectory(root.resolve(name));
			if (dyes) { exportDyes(programme, output, args[2], args[3], args[4]); }
			else if (augments) { AcademyAugmentOpeningPlan.export(programme, output, args[2], args[3], args[4]); }
			else { export(programme, output, args[2], args[3], args[4]); }
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	static boolean candidate(Objective driver)
	{
		return driver.domain() == 'o' && driver.leftSize() == 1 && driver.rightSize() == 1 && driver.distance() > 0
			&& !driver.fixturePin().isEmpty() && driver.blindFixturePin().isEmpty() && AcademyBasicAttackModel.directDriver(driver);
	}

	private static void export(Path programme, Path output, String index, String engine, String stock) throws Exception
	{
		final var openings = new HashMap<FixtureOwner, Opening>();
		final var targets = new HashMap<Integer, Monster>();
		final Map<Integer, int[]> thresholds = new TreeMap<>();
		final Map<String, CriticalProfile> criticalProfiles = new TreeMap<>();
		final Map<String, Integer> byStatus = new TreeMap<>();
		final int[] total = { 0 };
		final int[] terrainInvariants = new int[2];
		final int[] criticalInvariants = { 0 };
		final long started = System.nanoTime();
		final AcademyProgram070.PlanBaseline baseline;
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(output.resolve(DRIVERS),
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, "driver", "fixture", "status", "npc", "equipment", "dayAccuracy", "dayEvasion",
				"nightAccuracy", "nightEvasion", "dayKey", "nightKey", "dayThresholdRange", "nightThresholdRange",
				"criticalProfile", "nativeQualification");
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
					driver.weaponFamily(), spec.id(), separation(recipe, driver));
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
					row(out, driver.id(), driver.fixturePin(), opening.status(), spec.id(), "-", "-", "-", "-", "-", "-", "-", "-", "-", "-", "REQUIRED");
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
				final var critical = opening.critical();
				final String criticalKey = critical.key();
				criticalProfiles.putIfAbsent(criticalKey, critical);
				if (critical.day().equals(critical.night()) && !critical.variesByHeading()) { criticalInvariants[0]++; }
				row(out, driver.id(), driver.fixturePin(), opening.status(), spec.id(), opening.equipment(), opening.day().accuracy(),
					opening.day().evasion(), opening.night().accuracy(), opening.night().evasion(), day, night,
					dayRange.encode(), nightRange.encode(), criticalKey, "REQUIRED");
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
		try (var out = Files.newBufferedWriter(output.resolve(CRITICAL), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(out, "profile", "light", "position", "critGivenHitSuccessRolls", "totalRolls");
			for (var entry : criticalProfiles.entrySet())
			{
				for (boolean night : List.of(false, true))
				{
					for (Position position : Position.values())
					{ row(out, entry.getKey(), night ? "NIGHT" : "DAY", position, entry.getValue().threshold(night, position), 1000); }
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
			row(out, "criticalProfiles", criticalProfiles.size());
			row(out, "criticalSharesAcrossSampledHeadingAndLight", criticalInvariants[0]);
			row(out, "criticalScope", "FIRST_HIT_DICE_FIXED_UNPUBLISHED_STATE_ONLY");
			row(out, "verifiedClosures", 0);
			row(out, "provenNativeJobsSaved", 0);
			row(out, "elapsedNanos", elapsed);
			for (var entry : byStatus.entrySet()) { row(out, "status", entry.getKey(), entry.getValue()); }
			for (String name : List.of(DRIVERS, THRESHOLDS, CRITICAL))
			{ row(out, "fileSha256", name, PhantomSimCompatibility052.fileFingerprint(output.resolve(name))); }
		}
		System.out.printf("ACADEMY_OPENING_HIT_PLAN drivers=%d preparations=%d computed=%d thresholdKeys=%d statuses=%s wallNs=%d%n",
			total[0], openings.size(), computed, thresholds.size(), byStatus, elapsed);
	}

	private static Opening prepare(Recipe recipe, Objective objective, Creature target) throws IOException
	{
		try
		{
			return AcademyActors.readDetachedBasicOwner(recipe, objective.weaponFamily(),
				actor -> captureOpening(actor, target, separation(recipe, objective)));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			return refusedOpening(unavailable);
		}
		catch (Exception failure) { throw new IOException("ACADEMY_OPENING_INPUTS " + objective.id(), failure); }
	}

	static Opening refusedOpening(AcademyActors.Unsupported unavailable) throws IOException
	{
		if (unavailable.getSuppressed().length != 0) { throw new IOException("ACADEMY_OPENING_CLEANUP", unavailable); }
		return new Opening("-", null, null, null, unavailable.getMessage().split(":", 2)[0]);
	}

	static Opening captureOpening(Player actor, Creature target, int separation) throws Exception
	{
		return new Opening(AcademyMechanics.equipmentFingerprint(actor), capture(actor, target, false), capture(actor, target, true),
			criticalProfile(actor, target, separation), "PRE_SPAWN");
	}

	private static void exportDyes(Path programme, Path output, String index, String engine, String stock) throws Exception
	{
		final long started = System.nanoTime();
		final Map<DyeBase, DyeGroup> groups = new LinkedHashMap<>();
		final int[] candidates = { 0 };
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, AcademyOpeningHitPlan::candidate, (driver, recipe) ->
		{
			if (recipe == null || recipe.setup().left().getFirst().gear() == null || recipe.setup().left().getFirst().gear().dyes().isEmpty())
			{ return; }
			candidates[0]++;
			if (!AcademyActors.detachedDyeFixture(recipe) || !driver.matchesFixture(recipe)) { return; }
			final var gear = recipe.setup().left().getFirst().gear();
			final var base = new DyeBase(recipe.leftClasses()[0], recipe.level(), gear.pieces(), driver.weaponFamily());
			final var target = new DyeTarget(recipe.setup().npcs().getFirst().id(), separation(recipe, driver));
			groups.computeIfAbsent(base, key -> new DyeGroup(recipe)).variants().computeIfAbsent(gear.dyes(), key -> new ArrayList<>())
				.add(new DyeDriver(driver.id(), driver.fixturePin(), target));
		});
		require(baseline.index().equals(index), "pinned Henna catalogue");
		final Path drivers = output.resolve("opening-dye-drivers.tsv.gz");
		final var targets = new HashMap<Integer, Monster>();
		final var statuses = new TreeMap<String, Integer>();
		final var profiles = new TreeMap<String, Integer>();
		final int[] captures = { 0 };
		final var benchmark = benchmarkDyes(groups);
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(drivers,
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, "driver", "fixture", "base", "dyes", "npc", "separation", "status", "equipment",
				"dayAccuracy", "dayEvasion", "nightAccuracy", "nightEvasion", "criticalProfile", "nativeQualification");
			int base = 0;
			for (var group : groups.entrySet())
			{
				final int baseId = ++base;
				try
				{
					AcademyActors.readDetachedDyeBase(group.getValue().base(), group.getKey().weapon(), actor ->
					{
						final String initial = AcademyMechanics.equipmentFingerprint(actor);
						for (var variant : group.getValue().variants().entrySet())
						{
							writeDyeVariant(out, baseId, variant.getKey(), variant.getValue(), actor, targets, statuses, profiles, captures);
							require(initial.equals(AcademyMechanics.equipmentFingerprint(actor)), "exact restored paperdoll");
						}
						return null;
					});
				}
				catch (AcademyActors.Unsupported unavailable)
				{
					final var refusal = refusedOpening(unavailable);
					for (var variant : group.getValue().variants().entrySet())
					{
						for (var driver : variant.getValue()) { writeDyeDriver(out, baseId, variant.getKey(), driver, refusal, statuses, profiles); }
					}
				}
			}
		}
		finally { targets.values().forEach(Monster::deleteMe); }
		final int rows = statuses.values().stream().mapToInt(Integer::intValue).sum();
		final int variants = groups.values().stream().mapToInt(group -> group.variants().size()).sum();
		StockCombatTrainingCapture.requireDatabaseFree();
		try (var out = Files.newBufferedWriter(output.resolve("summary.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(out, DYE_SCHEMA);
			row(out, "index", index);
			row(out, "engine", engine);
			row(out, "stock", stock);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "denominator", AcademyProgram070.DRIVER_COUNT);
			row(out, "baselineClosures", baseline.closed());
			row(out, "soloBasicDyeCandidates", candidates[0]);
			row(out, "unresolvedPreparation", candidates[0] - rows);
			row(out, "mappedDyeRecipes", rows);
			row(out, "distinctExactBasePreparations", groups.size());
			row(out, "distinctBaseAndDyePrograms", variants);
			row(out, "basePreparationsAvoidedVsOnePerDyeProgram", variants - groups.size());
			row(out, "benchmarkVariants", benchmark.variants());
			row(out, "benchmarkIndependentBaseWallNanos", benchmark.independentNanos());
			row(out, "benchmarkSharedBaseWallNanos", benchmark.sharedNanos());
			row(out, "distinctPreparedOpeningCalculations", captures[0]);
			row(out, "frozenInputs", statuses.getOrDefault("PRE_SPAWN", 0));
			row(out, "criticalProfiles", profiles.size());
			row(out, "provenNativeJobsSaved", 0);
			row(out, "verifiedClosures", 0);
			row(out, "elapsedNanos", System.nanoTime() - started);
			for (var status : statuses.entrySet()) { row(out, "status", status.getKey(), status.getValue()); }
			row(out, "fileSha256", drivers.getFileName(), PhantomSimCompatibility052.fileFingerprint(drivers));
		}
		System.out.printf("ACADEMY_OPENING_DYE_WORK candidates=%d mapped=%d bases=%d variants=%d calculations=%d statuses=%s%n",
			candidates[0], rows, groups.size(), variants, captures[0], statuses);
	}

	/** Compare the same real dye programs using a fresh base and a shared base. */
	private static DyeBenchmark benchmarkDyes(Map<DyeBase, DyeGroup> groups) throws Exception
	{
		for (var entry : groups.entrySet())
		{
			final var group = entry.getValue();
			final var first = group.variants().values().iterator().next().getFirst();
			final var key = first.target();
			final var variants = group.variants().entrySet().stream()
				.filter(v -> v.getValue().stream().anyMatch(driver -> driver.target().equals(key)))
				.map(Map.Entry::getKey).limit(16).toList();
			if (variants.size() < 16) { continue; }
			final var target = new Monster(NpcData.getInstance().getTemplate(key.npc()));
			try
			{
				final var recipe = group.base();
				final var weapon = entry.getKey().weapon();
				final List<Opening> independent = new ArrayList<>(variants.size());
				final List<Opening> shared = new ArrayList<>(variants.size());
				long start = System.nanoTime();
				for (var ids : variants)
				{
					independent.add(AcademyActors.readDetachedDyeBase(recipe, weapon, actor ->
						AcademyEquipment066.readDetachedDyes(actor, ids, dyed -> captureOpening(dyed, target, key.separation()))));
				}
				final long independentNanos = System.nanoTime() - start;
				start = System.nanoTime();
				AcademyActors.readDetachedDyeBase(recipe, weapon, actor ->
				{
					for (var ids : variants)
					{
						shared.add(AcademyEquipment066.readDetachedDyes(actor, ids, dyed -> captureOpening(dyed, target, key.separation())));
					}
					return null;
				});
				final long sharedNanos = System.nanoTime() - start;
				require(independent.equals(shared), "shared Henna benchmark reproduced the independent preparations");
				return new DyeBenchmark(variants.size(), independentNanos, sharedNanos);
			}
			finally { target.deleteMe(); }
		}
		return new DyeBenchmark(0, 0, 0);
	}

	private static void writeDyeVariant(BufferedWriter out, int base, List<Integer> ids, List<DyeDriver> drivers, Player actor,
		Map<Integer, Monster> targets, Map<String, Integer> statuses, Map<String, Integer> profiles, int[] captures) throws Exception
	{
		final var values = new HashMap<DyeTarget, Opening>();
		try
		{
			AcademyEquipment066.readDetachedDyes(actor, ids, dyed ->
			{
				for (var driver : drivers)
				{
					final var target = driver.target();
					if (values.containsKey(target)) { continue; }
					final var npc = targets.computeIfAbsent(target.npc(), id -> new Monster(NpcData.getInstance().getTemplate(id)));
					values.put(target, captureOpening(dyed, npc, target.separation()));
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			final var refusal = refusedOpening(unavailable);
			for (var driver : drivers) { writeDyeDriver(out, base, ids, driver, refusal, statuses, profiles); }
			return;
		}
		captures[0] += values.size();
		for (var driver : drivers) { writeDyeDriver(out, base, ids, driver, values.get(driver.target()), statuses, profiles); }
	}

	private static void writeDyeDriver(BufferedWriter out, int base, List<Integer> dyes, DyeDriver driver, Opening opening,
		Map<String, Integer> statuses, Map<String, Integer> profiles) throws IOException
	{
		statuses.merge(opening.status(), 1, Integer::sum);
		final String ids = dyes.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(","));
		final boolean computed = opening.day() != null;
		final String profile = computed ? opening.critical().key() : "-";
		if (computed) { profiles.merge(profile, 1, Integer::sum); }
		row(out, driver.id(), driver.fixture(), base, ids, driver.target().npc(), driver.target().separation(),
			opening.status(), opening.equipment(), computed ? opening.day().accuracy() : "-", computed ? opening.day().evasion() : "-",
			computed ? opening.night().accuracy() : "-", computed ? opening.night().evasion() : "-", profile, "REQUIRED");
	}

	private static Inputs capture(Player owner, Creature target, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () -> new Inputs(owner.getAccuracy(), target.getEvasionRate(owner)));
	}

	static int separation(Recipe recipe, Objective objective)
	{
		return 2 * AcademyArena.formationGap(recipe.fixtureSeed(), objective.distance());
	}

	/** Export samples the stock heading predicates without placing either actor. */
	private static CriticalProfile criticalProfile(Player owner, Creature target, int separation) throws Exception
	{
		require(!owner.isSpawned() && !target.isSpawned() && World.getInstance().findObject(owner.getObjectId()) == null
			&& World.getInstance().findObject(target.getObjectId()) == null && separation > 0, "unpublished critical frame");
		final var position = new org.l2jmobius.gameserver.model.Location(target.getX(), target.getY(), target.getZ(), target.getHeading());
		final int heading = owner.getHeading();
		try
		{
			target.setXYZ(owner.getX() + separation, owner.getY(), owner.getZ());
			owner.setHeading(owner.calculateHeadingTo(target));
			return new CriticalProfile(criticalProfile(owner, target, false), criticalProfile(owner, target, true));
		}
		finally
		{
			target.setXYZ(position);
			target.setHeading(position.getHeading());
			owner.setHeading(heading);
		}
	}

	private static List<Integer> criticalProfile(Player owner, Creature target, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () ->
		{
			final var rolls = new EnumMap<Position, Integer>(Position.class);
			for (int offset : HEADING_OFFSETS)
			{
				target.setHeading((owner.getHeading() + offset) & 0xffff);
				final Position side = Position.getPosition(owner, target);
				require(rolls.putIfAbsent(side, AcademyBasicAttackModel.criticalRolls(Formulas.physicalCriticalRate(owner, target))) == null,
					"unique stock heading samples");
			}
			require(rolls.size() == Position.values().length, "all stock heading samples");
			return List.copyOf(rolls.values());
		});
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
			require(opening.critical().threshold(night, Position.getPosition(owner, target))
				== AcademyBasicAttackModel.criticalRolls(Formulas.physicalCriticalRate(owner, target)), "native conditional critical roll");
			return null;
		});
	}

	private static void checkCritical(Path programme, String index, Set<String> ids, Path output, String[] args) throws Exception
	{
		require(!Files.exists(output), "exclusive critical witness file");
		require(AcademyBasicAttackModel.criticalRolls(-1) == 0 && AcademyBasicAttackModel.criticalRolls(0) == 0
			&& AcademyBasicAttackModel.criticalRolls(0.01) == 1 && AcademyBasicAttackModel.criticalRolls(499) == 499
			&& AcademyBasicAttackModel.criticalRolls(499.01) == 500 && AcademyBasicAttackModel.criticalRolls(1001) == 1000,
			"strict critical cutoff and saturation");
		final var fixtures = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, o -> ids.contains(o.id()),
			(o, recipe) -> { if (recipe != null) { fixtures.put(o.id(), recipe); } });
		require(accepted.index().equals(index) && fixtures.keySet().equals(ids), "exact non-holdout critical recipes");
		final var idle = AcademyActors.idleBaseline();
		final var rows = new java.util.ArrayList<List<Object>>();
		for (var entry : fixtures.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			final var recipe = entry.getValue();
			final var setup = recipe.setup();
			require(AcademyBasicAttackModel.directDriver(objective) && objective.blindFixturePin().isEmpty()
				&& !recipe.holdout() && objective.matchesFixture(recipe) && (objective.domain() == 'o' || objective.domain() == 'p')
				&& setup != null && setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), "ordinary", setup.statuses())),
				"ordinary critical recipe " + objective.id());
			final Opening detached;
			if (candidate(objective) && AcademyActors.detachedBasicFixture(recipe))
			{
				final var preview = new Monster(NpcData.getInstance().getTemplate(setup.npcs().getFirst().id()));
				try { detached = prepare(recipe, objective, preview); }
				finally { preview.deleteMe(); }
				require(detached.critical() != null, "admitted detached critical comparison");
			}
			else if (candidate(objective) && AcademyActors.detachedDyeFixture(recipe))
			{
				final var preview = new Monster(NpcData.getInstance().getTemplate(setup.npcs().getFirst().id()));
				try
				{
					detached = AcademyActors.readDetachedDyeBase(recipe, objective.weaponFamily(), base ->
					{
						final var dyes = setup.left().getFirst().gear().dyes();
						final String initial = AcademyMechanics.equipmentFingerprint(base);
						checkDyeRefusal(base, dyes.getFirst(), initial);
						final var projected = AcademyEquipment066.readDetachedDyes(base, dyes,
							actor -> captureOpening(actor, preview, separation(recipe, objective)));
						require(initial.equals(AcademyMechanics.equipmentFingerprint(base)), "successful Henna restoration");
						return projected;
					});
				}
				finally { preview.deleteMe(); }
			}
			else if (candidate(objective) && AcademyActors.detachedAugmentFixture(recipe))
			{
				detached = AcademyAugmentOpeningPlan.checkPrivate(objective, recipe);
			}
			else { detached = null; }
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
			{
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final var owner = scene.left().getFirst();
				final Creature target = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
				require(scene.contains(owner) && scene.contains(target) && owner.isSpawned() && target.isSpawned()
					&& !owner.isAlikeDead() && !target.isAlikeDead() && !owner.isAttackingNow() && !target.isAttackingNow(),
					"stable placed critical actors " + objective.id());
				if (detached != null && (AcademyActors.detachedDyeFixture(recipe) || AcademyActors.detachedAugmentFixture(recipe)))
				{
					checkPlacement(owner, target, detached, false);
					checkPlacement(owner, target, detached, true);
					if (AcademyActors.detachedAugmentFixture(recipe)) { AcademyAugmentOpeningPlan.checkInstalled(owner, recipe); }
				}
				samplePlacedCritical(objective, recipe, owner, target, detached,
					detached == null ? "PLACED_ROLL_ONLY" : "DETACHED_PARITY", rows);
				if (detached != null && detached.critical().variesByHeading())
				{
					// Controlled contrast on the same private roster and paperdoll.
					final int initialHeading = target.getHeading();
					final var seen = EnumSet.of(Position.getPosition(owner, target));
					try
					{
						for (int offset : HEADING_OFFSETS)
						{
							target.setHeading((owner.calculateHeadingTo(target) + offset) & 0xffff);
							if (seen.add(Position.getPosition(owner, target)))
							{ samplePlacedCritical(objective, recipe, owner, target, detached, "DETACHED_POSE_PARITY", rows); }
						}
						require(seen.size() == Position.values().length, "placed heading coverage " + objective.id());
					}
					finally { target.setHeading(initialHeading); }
				}
			}
			AcademyActors.requireIdle(idle);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		try (var out = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(out, "ACADEMY_CRITICAL_PROBE/1", index, args[3], args[4], AcademyCampaign.trainerPin(), args[6]);
			row(out, "driver", "fixture", "domain", "light", "position", "equipment", "nativeThreshold", "acceptedRolls",
				"nativeDraws", "observedSuccesses", "preparedStatuses", "kind");
			for (var line : rows) { row(out, line.toArray()); }
		}
		System.out.printf("ACADEMY_CRITICAL_PROBES scenes=%d fixedStates=%d directNativeRolls=%d attackJobs=0 verifiedClosures=0%n",
			fixtures.size(), rows.size(), rows.size() * CRITICAL_CHECK_DRAWS);
	}

	private static void checkDyeRefusal(Player owner, int valid, String initial) throws Exception
	{
		final var before = AcademyEquipment066.measure(owner);
		try
		{
			AcademyEquipment066.readDetachedDyes(owner, List.of(valid, Integer.MAX_VALUE), actor ->
			{
				throw new AssertionError("missing stock Henna cannot be admitted");
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			require(unavailable.getMessage().equals("NO_NATIVE_CLASS_HENNA"), "expected parsed stock Henna refusal");
		}
		require(initial.equals(AcademyMechanics.equipmentFingerprint(owner)) && !owner.hasHennas()
			&& before.equals(AcademyEquipment066.measure(owner)), "partial Henna restoration");
	}

	private static void samplePlacedCritical(Objective objective, Recipe recipe, Player owner, Creature target,
		Opening detached, String kind, List<List<Object>> rows) throws Exception
	{
		final Position facing = Position.getPosition(owner, target);
		final String paperdoll = AcademyMechanics.equipmentFingerprint(owner);
		for (boolean night : List.of(false, true))
		{
			final var value = sampleNativeCritical(owner, target, night);
			require(AcademyMechanics.equipmentFingerprint(owner).equals(paperdoll)
				&& Position.getPosition(owner, target) == facing, "fixed native critical inputs " + objective.id());
			if (detached != null)
			{
				require(paperdoll.equals(detached.equipment()) && detached.critical().threshold(night, facing) == value.acceptedRolls(),
					"detached and placed critical probability " + objective.id());
			}
			rows.add(List.of(objective.id(), objective.fixturePin(), recipe.rightClasses().length == 0 ? "PVE" : "PVP",
				night ? "NIGHT" : "DAY", facing, paperdoll, Double.toHexString(value.threshold()), value.acceptedRolls(),
				CRITICAL_CHECK_DRAWS, value.sampledSuccesses(), recipe.setup().statuses().size(), kind));
		}
	}

	private static NativeCritical sampleNativeCritical(Player owner, Creature target, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () ->
		{
			final double nativeThreshold = Formulas.physicalCriticalRate(owner, target);
			final int expected = AcademyBasicAttackModel.criticalRolls(nativeThreshold);
			int explicit = 0, nativeSuccess = 0;
			for (int roll = 0; roll < 1000; roll++) { if (nativeThreshold > roll) { explicit++; } }
			require(expected == explicit, "integer support of strict native roll");
			for (int i = 0; i < CRITICAL_CHECK_DRAWS; i++) { if (Formulas.calcCrit(owner, target)) { nativeSuccess++; } }
			final double tolerance = Math.sqrt(Math.log(2d / 1e-6) / (2 * CRITICAL_CHECK_DRAWS));
			require(Double.compare(Formulas.physicalCriticalRate(owner, target), nativeThreshold) == 0
				&& Math.abs(nativeSuccess / (double) CRITICAL_CHECK_DRAWS - expected / 1000d) <= tolerance,
				"direct native dice on a fixed placed snapshot");
			return new NativeCritical(nativeThreshold, expected, nativeSuccess);
		});
	}

	static void row(BufferedWriter out, Object... fields) throws IOException
	{
		for (int i = 0; i < fields.length; i++)
		{
			if (i != 0) { out.write('\t'); }
			out.write(fields[i].toString());
		}
		out.write('\n');
	}

	static void require(boolean condition, String reason) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_OPENING_HIT " + reason); }
	}

	private AcademyOpeningHitPlan() { }
}
