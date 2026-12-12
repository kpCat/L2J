package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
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
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;

/** One stock formation check for each distinct ordinary solo-PvE geometry input. */
final class AcademyPassiveGeometry
{
	static final String FILE = "passive-geometry.tsv";
	static final String SCHEMA = "ACADEMY_PASSIVE_GEOMETRY/1";
	static final String EXACT = "GEOMETRY_AND_KNOWN_OVERLAYS";
	private record Frame(List<Location> points, List<ZoneType> ownerZones, List<ZoneType> opponentZones, String disposition) { }
	private final Map<String, Frame> groups = new TreeMap<>();
	private final Map<String, Integer> references = new TreeMap<>();
	private final String geoPin;

	AcademyPassiveGeometry(String pin) { geoPin = pin; }

	String inspect(Recipe recipe, Objective objective)
	{
		if (!AcademyFactorizedPlan.passiveFixture(objective, recipe) || objective.distance() < 1
			|| recipe.rightClasses().length != 0 || recipe.npcCount() != 1) { return "-"; }
		final var setup = recipe.setup();
		if (!setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))) { return "-"; }
		final String key = key(recipe, objective.distance());
		groups.computeIfAbsent(key, unused -> formation(recipe, objective.distance()));
		references.merge(key, 1, Integer::sum);
		return key;
	}

	static String key(Recipe recipe, int distance)
	{
		return recipe.arena() + "/solo-pve/" + AcademyArena.formationGap(recipe.fixtureSeed(), distance);
	}

	private static Frame formation(Recipe recipe, int distance)
	{
		try
		{
			final var points = AcademyActors.inspectOrdinaryFormation(recipe, distance);
			final var manager = ZoneManager.getInstance();
			final long generation = manager.loadedGeneration();
			final var owner = zones(manager, points.getFirst());
			final var opponent = zones(manager, points.getLast());
			if (generation < 0 || generation != manager.loadedGeneration() || owner == null || opponent == null)
			{ return new Frame(points, List.of(), List.of(), "ZONE_INDEX_UNAVAILABLE"); }
			final String status = plainOverlays(owner) && plainOverlays(opponent) ? EXACT : "ZONE_EFFECT_REVIEW";
			return new Frame(points, owner, opponent, status);
		}
		catch (AcademyActors.Unsupported unsupported)
		{
			if (unsupported.getSuppressed().length != 0) { throw unsupported; }
			return new Frame(List.of(), List.of(), List.of(), unsupported.getMessage());
		}
	}

	private static List<ZoneType> zones(ZoneManager manager, Location point)
	{
		return manager.getLoadedZones(point.getX(), point.getY(), point.getZ()).orElse(null);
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
		rows.add("group\tdrivers\tgeometry\townerPoint\topponentPoint\townerZones\topponentZones");
		for (var group : groups.entrySet())
		{
			final var frame = group.getValue();
			rows.add(String.join("\t", group.getKey(), Integer.toString(references.get(group.getKey())), frame.disposition(),
				frame.points().isEmpty() ? "-" : coordinates(frame.points().getFirst()),
				frame.points().isEmpty() ? "-" : coordinates(frame.points().getLast()),
				overlayIds(frame.ownerZones()), overlayIds(frame.opponentZones())));
		}
		Files.writeString(directory.resolve(FILE), String.join("\n", rows) + "\n", StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
	}

	int groups() { return groups.size(); }

	int confirmed() { return (int) groups.values().stream().filter(row -> row.disposition().equals(EXACT)).count(); }

	int confirmedReferences()
	{
		return groups.entrySet().stream().filter(entry -> entry.getValue().disposition().equals(EXACT))
			.mapToInt(entry -> references.get(entry.getKey())).sum();
	}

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
