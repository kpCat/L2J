package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCastTiming072.Mode;

/** Applicability of the existing stock scheduler calculation, conditional on an admitted owner cast. */
final class AcademyCastWork072
{
	private static final String SCHEMA = "ACADEMY_CAST_WORK/1";
	static final String SCOPE = "REQUESTED_CAST_DELAY";

	record Sample(Mode mode, String source, long seed, int advertised, int launch, int impact, int requested, double wall)
	{
		static Sample observed(Mode mode, String source, long seed, Map<String, Double> metrics) throws IOException
		{
			require(AcademyCastTiming072.matchesRequestedDelay(metrics), "requested delay equals both scheduled phases");
			return new Sample(mode, source, seed, millis(metrics, AcademyCastTiming072.ADVERTISED), millis(metrics, AcademyCastTiming072.LAUNCH),
				millis(metrics, AcademyCastTiming072.IMPACT), millis(metrics, AcademyCastTiming072.PROGRAMMED), metrics.get(AcademyCastTiming072.WALL));
		}

		private static int millis(Map<String, Double> metrics, String key) throws IOException
		{
			final Double value = metrics.get(key);
			require(value != null && value >= 0 && value <= Integer.MAX_VALUE && value == Math.rint(value), "integer native millis " + key);
			return value.intValue();
		}
	}

	record Work(String pin, int nativeSamples)
	{
		static final Work NONE = new Work("-", 0);
	}

	static void write(Path path, String index, String engine, String stock, String geo, List<Sample> samples) throws IOException
	{
		validate(samples);
		try (var out = writer(path))
		{
			row(out, SCHEMA, AcademyCastTiming072.SCHEMA, index, engine, stock, geo, AcademyCampaign.trainerPin());
			row(out, "scope", SCOPE, "ACTUAL_ACQUIRED_RANK_AND_CASTER_STATE_AT_ORDINARY_CAST");
			row(out, "verifiedRows", 0);
			row(out, "fitQualBlindGateCredit", 0);
			row(out, "mode", "source", "seed", "advertised", "launch", "impact", "requested", "wall");
			for (var sample : samples)
			{
				row(out, sample.mode(), sample.source(), sample.seed(), sample.advertised(), sample.launch(),
					sample.impact(), sample.requested(), sample.wall());
			}
		}
	}

	static Work read(Path path, String pin, String index, String stockLaws, String geo, Set<String> holdouts) throws IOException
	{
		final Path proof = AcademyCampaign.plain(path);
		require(digest(proof).equals(pin), "stock cast work pin");
		try (var in = reader(proof))
		{
			final var manifest = in.readLine().split("\t", -1);
			require(manifest.length == 7 && manifest[0].equals(SCHEMA) && manifest[1].equals(AcademyCastTiming072.SCHEMA)
				&& manifest[2].equals(index) && manifest[3].equals(AcademyKnowledge.enginePin()) && stockLaws.endsWith("\t" + manifest[4])
				&& manifest[5].equals(geo) && manifest[6].matches("[a-f0-9]{64}"), "same cast engine, mechanics, index, stock and Geo");
			require("scope\tREQUESTED_CAST_DELAY\tACTUAL_ACQUIRED_RANK_AND_CASTER_STATE_AT_ORDINARY_CAST".equals(in.readLine())
				&& "verifiedRows\t0".equals(in.readLine()) && "fitQualBlindGateCredit\t0".equals(in.readLine()), "cast applicability only");
			header(in, "mode", "source", "seed", "advertised", "launch", "impact", "requested", "wall");
			final var samples = new java.util.ArrayList<Sample>();
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && !holdouts.contains(f[1]) && samples.size() < 12, "bounded non-holdout cast evidence");
				samples.add(new Sample(Mode.valueOf(f[0]), f[1], Long.parseLong(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]),
					Integer.parseInt(f[5]), Integer.parseInt(f[6]), Double.parseDouble(f[7])));
			}
			validate(samples);
			return new Work(pin, samples.size());
		}
	}

	private static void validate(List<Sample> samples) throws IOException
	{
		final var modes = new EnumMap<Mode, Integer>(Mode.class);
		final var seeds = new HashSet<Long>();
		for (var s : samples)
		{
			require(seeds.add(s.seed()) && s.advertised() >= 0 && s.launch() >= 0 && s.impact() >= 0 && s.wall() > 0 && Double.isFinite(s.wall())
				&& s.requested() == (long) s.launch() + s.impact() && s.requested() == Creature.scheduledCastImpactMillis(s.advertised()),
				"independent stock cast schedule");
			require(switch (s.mode())
			{
				case INLINE -> s.advertised() == 0 && s.launch() == 0 && s.impact() == 0;
				case QUEUED_ZERO_LAUNCH -> s.advertised() > 0 && s.launch() == 0 && s.impact() >= s.advertised();
				case QUEUED_TIMED_LAUNCH -> s.launch() > 0 && s.impact() > 0 && s.requested() == s.advertised();
			}, "stock cast phase witness");
			modes.merge(s.mode(), 1, Integer::sum);
		}
		require(modes.size() == Mode.values().length && modes.values().stream().allMatch(n -> n >= 2), "independent samples of every stock cast path");
	}

	private AcademyCastWork072() { }
}
