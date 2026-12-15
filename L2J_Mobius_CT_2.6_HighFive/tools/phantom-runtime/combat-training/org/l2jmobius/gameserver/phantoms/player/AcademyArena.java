package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition;
import org.l2jmobius.gameserver.model.zone.form.ZoneNPoly;
import org.l2jmobius.gameserver.model.zone.type.ArenaZone;
import org.l2jmobius.gameserver.model.zone.type.OlympiadStadiumZone;
import org.l2jmobius.gameserver.model.zone.type.PeaceZone;

/** Uses the native zone polygon and geodata in the worker, including the stock peace overlays. */
public final class AcademyArena
{
	private static Map<String, String> catalog()
	{
		final var zones = new LinkedHashMap<String, String>();
		zones.put("coliseum", "colosseum_battle1");
		zones.put("giran", "giran_pvp_battle");
		zones.put("gludin", "gludin_pvp");
		zones.put("dion", "dion_monster_pvp");
		for (String entry : System.getProperty("phantom.academy.arenas", "").split(","))
		{
			if (entry.isBlank()) { continue; }
			final var pair = entry.split("=", -1);
			if (pair.length != 2 || !pair[0].matches("[a-z0-9_-]{1,40}") || !pair[1].matches("[a-zA-Z0-9_-]{1,80}")
				|| pair[0].equals("prison") || zones.putIfAbsent(pair[0], pair[1]) != null)
			{ throw new IllegalArgumentException("Invalid additional stock arena: " + entry); }
		}
		return zones;
	}

	public static List<String> ids() { return List.copyOf(catalog().keySet()); }

	/** The same stock arena boundary used by the isolated formation solver. */
	public static ArenaZone stockZone(String id)
	{
		return stockZoneName(catalog().get(id));
	}

	private static ArenaZone stockZoneName(String name)
	{ return name == null ? null : ZoneManager.getInstance().getZoneByName(name, ArenaZone.class); }

	/** The seed enters the stock arena solver only through this separation. */
	public static int formationGap(long seed, int openingDistance)
	{
		return openingDistance == 0 ? 40 + Math.floorMod(seed, 4) * 48 : openingDistance / 2 + Math.floorMod(seed, 3) * 3;
	}

	static List<Location> formation(String id, int instance, int left, int right, long seed)
	{
		return formation(id, instance, left, right, seed, 0, false);
	}

	static List<Location> formation(String id, int instance, int left, int right, long seed, int openingDistance, boolean alignOpposingLead)
	{
		return formation(id, instance, left, right, seed, openingDistance, alignOpposingLead, false);
	}

	static List<Location> formation(String id, int instance, int left, int right, long seed, int openingDistance,
		boolean alignOpposingLead, boolean separatedPair)
	{
		final var manager = ZoneManager.getInstance();
		if ("prison".equals(id))
		{
			final var peace = manager.getZoneByName("gm_prison", PeaceZone.class);
			throw new AcademyActors.Unsupported(peace != null ? "PRISON_PEACE_ZONE" : "PRISON_RULES_UNAVAILABLE");
		}
		final String name = catalog().get(id);
		final var zone = stockZoneName(name);
		if (zone == null || !(zone.getZone() instanceof ZoneNPoly polygon))
		{ throw new AcademyActors.Unsupported("TRAINING_ARENA_UNAVAILABLE:" + id); }
		final int centerX = (int) Arrays.stream(polygon.getX()).average().orElseThrow();
		final int centerY = (int) Arrays.stream(polygon.getY()).average().orElseThrow();
		final int zHint = polygon.getLowZ() + Math.min(120, (polygon.getHighZ() - polygon.getLowZ()) / 2);
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(centerX, centerY)) { throw new AcademyActors.Unsupported("MISSING_GEO:" + name); }
		final int z = geo.getHeight(centerX, centerY, zHint);
		if (!zone.isInsideZone(centerX, centerY, z)) { throw new AcademyActors.Unsupported("CENTER_OUTSIDE_STOCK_ZONE:" + name); }
		final int gap = formationGap(seed, openingDistance);
		for (int orientation = 0; orientation < 4; orientation++)
		{
			final var points = new ArrayList<Location>();
			for (int index = 0; index < left + right; index++)
			{
				final boolean away = index >= left;
				final int row = away ? index - left : index;
				final int sideWidth = away && !alignOpposingLead ? right : left;
				final int column = (row % 3) - (Math.min(3, sideWidth) - 1) / 2;
				final int longitudinal = (gap + row / 3 * 36) * (away ? 1 : -1);
				final int lateral = away && separatedPair ? (row == 0 ? -1 : 1) * (RaidPairPosition.RANGE / 2 + 70) : column * 48;
				final int x = centerX + switch (orientation) { case 0 -> longitudinal; case 1 -> lateral; case 2 -> -longitudinal; default -> -lateral; };
				final int y = centerY + switch (orientation) { case 0 -> lateral; case 1 -> longitudinal; case 2 -> -lateral; default -> -longitudinal; };
				final int floor = geo.getHeight(x, y, z);
				if (!geo.hasGeo(x, y) || !zone.isInsideZone(x, y, floor) || manager.getZone(x, y, floor, PeaceZone.class) != null
					|| manager.getZone(x, y, floor, OlympiadStadiumZone.class) != null
					|| !geo.canMoveToTarget(x, y, floor, centerX, centerY, z, instance)
					|| !geo.canSeeTarget(x, y, floor + 32, centerX, centerY, z + 32, instance)) { break; }
				points.add(new Location(x, y, floor));
			}
			if (points.size() != left + right) { continue; }
			if (openingDistance > 0 && (!visible(geo, points.getFirst(), points.get(left), instance)
				|| left > 1 && !visible(geo, points.getFirst(), points.get(1), instance))) { continue; }
			return List.copyOf(points);
		}
		throw new AcademyActors.Unsupported("NO_LEGAL_FORMATION:" + name);
	}

	private static boolean visible(GeoEngine geo, Location from, Location to, int instance)
	{
		return geo.canSeeTarget(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ(), instance);
	}

	private AcademyArena() { }
}
