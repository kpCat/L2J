package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.interfaces.ILocational;
import org.l2jmobius.gameserver.model.zone.ZoneType;
import org.l2jmobius.gameserver.model.zone.type.ArenaZone;
import org.l2jmobius.gameserver.model.zone.type.ConditionZone;
import org.l2jmobius.gameserver.model.zone.type.FishingZone;
import org.l2jmobius.gameserver.model.zone.type.RespawnZone;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFactorizedPlan.NativeWork;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;
import org.l2jmobius.gameserver.util.LocationUtil;

/** One stock formation check for each distinct ordinary PvE or PvP geometry input. */
final class AcademyOrdinaryGeometry
{
	static final String FILE = "ordinary-geometry.tsv";
	static final String SCHEMA = "ACADEMY_ORDINARY_GEOMETRY/1";
	static final String EXACT = "GEOMETRY_AND_KNOWN_OVERLAYS";
	static final String COLUMNS = "group\tdrivers\tgeometry\tleftPoints\trightPoints\tleftZones\trightZones";
	private record Frame(int left, List<Location> points, List<List<ZoneType>> overlays, String disposition) { }
	record MeleeContact(String orientation, int requiredReach, Location owner, Location target, List<Location> positions) { }
	private final Map<String, Frame> groups = new TreeMap<>();
	private final Map<String, Integer> references = new TreeMap<>();
	private final Map<NativeWork, Integer> confirmedByWork = new EnumMap<>(NativeWork.class);
	private final String geoPin;
	private long formationNanos;

	AcademyOrdinaryGeometry(String pin) { geoPin = pin; }

	static boolean candidate(Objective objective)
	{
		return (objective.domain() == 'o' || objective.domain() == 'p') && objective.distance() > 0
			&& !objective.fixturePin().isEmpty() && objective.blindFixturePin().isEmpty();
	}

	String inspect(Recipe recipe, Objective objective, NativeWork work)
	{
		if (!candidate(objective) || recipe == null || recipe.holdout() || !objective.matchesFixture(recipe)
			|| recipe.rightClasses().length != 0 && recipe.npcCount() != 0) { return "-"; }
		final var setup = recipe.setup();
		if (!setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))) { return "-"; }
		final String key = key(recipe, objective.distance());
		final var frame = groups.computeIfAbsent(key, unused ->
		{
			final long started = System.nanoTime();
			final var result = formation(recipe, objective.distance());
			formationNanos += System.nanoTime() - started;
			return result;
		});
		references.merge(key, 1, Integer::sum);
		if (frame.disposition().equals(EXACT)) { confirmedByWork.merge(work, 1, Integer::sum); }
		return key;
	}

	static String key(Recipe recipe, int distance)
	{
		return recipe.arena() + "/" + recipe.leftClasses().length + "x" + (recipe.rightClasses().length + recipe.npcCount())
			+ "/" + AcademyArena.formationGap(recipe.fixtureSeed(), distance);
	}

	/** A stationary melee opening preserves direction, height and stock zone behavior across separations. */
	static MeleeContact meleeContact(Recipe recipe, int distance)
	{
		return contact(recipe, distance, true);
	}

	static MeleeContact leadContact(Recipe recipe, int distance)
	{
		return contact(recipe, distance, false);
	}

	private static MeleeContact contact(Recipe recipe, int distance, boolean solo)
	{
		final var result = formation(recipe, distance);
		if (!result.disposition().equals(EXACT) || solo && (result.left() != 1 || result.points().size() != 2)) { return null; }
		final Location left = result.points().getFirst(), right = result.points().get(result.left());
		// Do not use the collision extension of the native reach predicate. This is a sufficient
		// contact bound, valid for the native AI without depending on any movement or chase.
		final int required = (int) Math.ceil(Math.hypot(left.getX() - right.getX(), left.getY() - right.getY()));
		if (required == 0 || left.getZ() != right.getZ()) { return null; }
		return new MeleeContact(String.join("\t", Integer.toString(left.getZ()), Integer.toString(LocationUtil.calculateHeadingFrom(left, right)),
			overlayIds(result.overlays().getFirst()), overlayIds(result.overlays().get(result.left()))), required, left, right, result.points());
	}

	private static Frame formation(Recipe recipe, int distance)
	{
		try
		{
			final var points = AcademyActors.inspectOrdinaryFormation(recipe, distance);
			final var manager = ZoneManager.getInstance();
			final long generation = manager.loadedGeneration();
			final int left = recipe.leftClasses().length;
			final var overlays = new ArrayList<List<ZoneType>>();
			for (var point : points)
			{
				final var zones = manager.getLoadedZones(point.getX(), point.getY(), point.getZ());
				if (zones.isEmpty()) { return new Frame(left, points, List.of(), "ZONE_INDEX_UNAVAILABLE"); }
				overlays.add(zones.orElseThrow());
			}
			if (generation < 0 || generation != manager.loadedGeneration()) { return new Frame(left, points, List.of(), "ZONE_INDEX_UNAVAILABLE"); }
			final String status = overlays.stream().allMatch(AcademyOrdinaryGeometry::plainOverlays) ? EXACT : "ZONE_EFFECT_REVIEW";
			return new Frame(left, points, overlays, status);
		}
		catch (AcademyActors.Unsupported unsupported)
		{
			if (unsupported.getSuppressed().length != 0) { throw unsupported; }
			return new Frame(0, List.of(), List.of(), unsupported.getMessage());
		}
	}

	private static boolean plainOverlays(List<ZoneType> zones)
	{
		final var dispatcher = EventDispatcher.getInstance();
		return zones.stream().anyMatch(zone -> zone.getClass() == ArenaZone.class) && zones.stream().allMatch(zone ->
			(zone.getClass() == ArenaZone.class || zone.getClass() == ConditionZone.class
				|| zone.getClass() == FishingZone.class || zone.getClass() == RespawnZone.class)
				&& !dispatcher.hasListener(EventType.ON_CREATURE_ZONE_ENTER, zone)
				&& !dispatcher.hasListener(EventType.ON_CREATURE_ZONE_EXIT, zone));
	}

	void write(Path directory, String engine, String stock, String index) throws IOException
	{
		final var rows = new ArrayList<String>();
		rows.add(String.join("\t", SCHEMA, engine, stock, geoPin, index));
		rows.add(COLUMNS);
		for (var group : groups.entrySet())
		{
			final var frame = group.getValue();
			final var points = frame.points().stream().map(AcademyOrdinaryGeometry::coordinates).toList();
			final var zones = frame.overlays().stream().map(AcademyOrdinaryGeometry::overlayIds).toList();
			rows.add(String.join("\t", group.getKey(), Integer.toString(references.get(group.getKey())), frame.disposition(),
				side(points, frame.left(), true), side(points, frame.left(), false),
				side(zones, frame.left(), true), side(zones, frame.left(), false)));
		}
		Files.writeString(directory.resolve(FILE), String.join("\n", rows) + "\n", StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
	}

	private static String side(List<String> values, int left, boolean first)
	{
		return values.isEmpty() ? "-" : String.join("|", first ? values.subList(0, left) : values.subList(left, values.size()));
	}

	int groups() { return groups.size(); }

	int confirmed() { return (int) groups.values().stream().filter(row -> row.disposition().equals(EXACT)).count(); }

	int confirmedReferences() { return confirmedByWork.values().stream().mapToInt(Integer::intValue).sum(); }

	int references() { return references.values().stream().mapToInt(Integer::intValue).sum(); }

	Map<NativeWork, Integer> confirmedByWork() { return Map.copyOf(confirmedByWork); }

	long formationNanos() { return formationNanos; }

	String geoPin() { return geoPin; }

	static String coordinates(ILocational point) { return point.getX() + "," + point.getY() + "," + point.getZ(); }

	static String overlayIds(List<ZoneType> zones)
	{
		return String.join(",", zones.stream().sorted(Comparator.comparingInt(ZoneType::getId))
			.map(zone -> zone.getId() + "/" + zone.getClass().getSimpleName()).toList());
	}

	static String fingerprint(Path geo) throws IOException
	{
		try (var entries = Files.list(geo))
		{
			final var tiles = entries.sorted().toList();
			if (tiles.isEmpty()) { throw new IOException("ACADEMY_072_GEOMETRY_NO_TILES"); }
			final var pins = new StringBuilder();
			for (Path tile : tiles)
			{
				if (!tile.getFileName().toString().matches("[0-9]{2}_[0-9]{2}\\.l2j")
					|| !Files.isRegularFile(AcademyCampaign.plain(tile))) { throw new IOException("ACADEMY_072_GEOMETRY_TILE"); }
				pins.append(tile.getFileName()).append('\t').append(PhantomSimCompatibility052.fileFingerprint(tile)).append('\n');
			}
			return digest(pins.toString());
		}
	}
}
