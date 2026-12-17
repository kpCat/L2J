package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/** Sample the read-only scout report between native batches. Never delay a drain or interrupt a battle. */
final class AcademyScoutBudget
{
	private int limit = 6;
	private long since, steps, distance;
	private String session;

	int current() { return limit; }

	int limit(Path course, int available)
	{
		try
		{
			final Path learned = course.getParent().getParent().getParent();
			final Path status = learned.resolveSibling("game").resolve("data/phantoms/travel/learned/physical-scout-status.txt");
			final Map<String, String> values = new HashMap<>();
			for (String line : PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(status), 65536).lines().toList())
			{
				if (line.startsWith("scout=")) { break; }
				final int split = line.indexOf('=');
				if (split > 0) { values.put(line.substring(0, split), line.substring(split + 1)); }
			}
			return sample(values, Instant.now().getEpochSecond(), available);
		}
		catch (IOException | DateTimeException | IllegalArgumentException unavailable)
		{
			return reset(4);
		}
	}

	private int reset(int target)
	{
		session = null;
		return limit = target;
	}

	int sample(Map<String, String> values, long now, int available)
	{
		final String id = values.get("server_session");
		if (available < 6 || id == null || id.isBlank() || !"PHYSICAL_SCOUTS_RUNNING".equals(values.get("state")))
		{ return reset(4); }
		final long age = now - Instant.parse(values.getOrDefault("last_progress", "")).getEpochSecond();
		final int active = Integer.parseInt(values.get("active"));
		if (age < 0 || age > 30 || active <= 0 || Integer.parseInt(values.get("moving")) * 2 < active
			|| Integer.parseInt(values.get("pressure_samples")) >= 4 || Integer.parseInt(values.get("path_queue")) > 2)
		{ return reset(4); }
		final long completed = Long.parseLong(values.get("native_legs_completed"));
		final long walked = Long.parseLong(values.get("walked_units"));
		if (!id.equals(session) || now < since || completed < steps || walked < distance)
		{
			session = id;
			limit = 6;
		}
		else
		{
			final long seconds = now - since;
			if (seconds < 150) { return limit; }
			// Conservative floors for the 32-scout route, scaled to the active roster.
			// At 32 scouts require 1.8 completed legs and 1700 game units per second.
			final boolean progressing = (completed - steps) * 32 >= 1.8 * active * seconds
				&& (walked - distance) * 32 >= 1700L * active * seconds;
			limit = progressing && available >= 8 ? 8 : 6;
		}
		since = now;
		steps = completed;
		distance = walked;
		return limit;
	}
}
