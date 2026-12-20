package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.concurrent.atomic.LongAdder;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.ComponentEstimate;

/** Observation only. The engine pair is intentionally NOT eligible for production ingestion. */
final class AcademyShadowModel072
{
	static final String GENERATION = "a51b86f45d503eb480c7236e75bb9ea5916868c9bc3869ec067949e8debfd7fc";
	static final String ENGINE = "6584c0767615df85626b6f940ea8285e943ebec68b1ed88e718ab994b03a948c";
	static final String LIVE = "b1f458a9d777f2fe43bed7623dc59c38f688468f5b5a8fc62fef9b699a4fad11";
	static final String SOURCE = "66294ef8d080699275f711690fc240abede06affbb04a8f97868342372d1f9d5";
	static final String BASIC = "PVE/READY/W:SWORD:NONE:NONE:FRONT:NPC:T0";
	static final String TRIAL = "!-1:INTRINSIC:BasicAttack:TRIAL:";
	private final Map<String, ComponentEstimate> trials = new HashMap<>();
	private final Set<String> candidates = new HashSet<>();
	final double factor;

	static AcademyShadowModel072 read(Path root) throws IOException
	{
		final Path file = root.resolve(GENERATION + ".academy");
		if (!file.equals(file.toRealPath())) { throw new IOException("Snapshot alias"); }
		return new AcademyShadowModel072(PhantomCombatTrainingCampaign.read(file, 1 << 20));
	}

	AcademyShadowModel072(String body) throws IOException
	{
		// Only the audited, unmodified segment 42 snapshot. No interpolated features.
		if (!PhantomCombatScenarioGenerator.digest(body).equals(GENERATION)) { throw new IOException("Unexpected shadow generation"); }
		double basic = Double.NaN;
		for (String line : body.lines().skip(1).toList())
		{
			final String[] fields = line.split("\t", -1);
			if (fields[0].equals("BASIC") && fields[1].equals(BASIC)) { basic = Double.parseDouble(fields[2]); }
			if (!fields[0].equals("COMPONENT") || !fields[1].startsWith("K@0:0@")
				|| !(fields[1].endsWith(TRIAL + "HIT:TARGET") || fields[1].endsWith(TRIAL + "CRIT_GIVEN_HIT:TARGET"))) { continue; }
			final String key = fields[1];
			final String[] parts = key.split("@");
			final String recipient = parts[parts.length - 1];
			if (!recipient.startsWith("NPC:")) { continue; }
			candidates.add(parts[2] + ":" + parts[3].split(":")[0] + ":" + recipient.split(":")[1]);
			trials.put(key, new ComponentEstimate(key, Double.parseDouble(fields[2]), Integer.parseInt(fields[3]), Integer.parseInt(fields[4])));
		}
		if (!(basic >= .9 && basic <= 1.1)) { throw new IOException("Missing qualified BASIC"); }
		factor = basic;
	}

	int trialCount() { return trials.size(); }
	boolean candidate(int profession, int level, int weapon, int npc)
	{
		return candidates.contains(profession + ":" + level + ":" + weapon + ":" + npc);
	}

	record Pair(double stock, double shadow) { }

	Pair probability(String context, String operation, double stock)
	{
		final var estimate = trials.get(context + TRIAL + operation + ":TARGET");
		return estimate == null ? null : new Pair(stock, AcademyTactics.boundedProbability(estimate, stock, stock));
	}

	/** Paired errors on the same outcomes. No unmatched fallback is counted as a prediction. */
	static final class Score
	{
		private final LongAdder observations = new LongAdder(), changed = new LongAdder(), improved = new LongAdder(), worse = new LongAdder();
		private final DoubleAdder stock = new DoubleAdder(), shadow = new DoubleAdder();

		void accept(Pair pair, double observed, boolean brier)
		{
			if (pair == null || !Double.isFinite(observed) || !Double.isFinite(pair.stock) || !Double.isFinite(pair.shadow)) { return; }
			final double a = Math.abs(pair.stock - observed), b = Math.abs(pair.shadow - observed);
			stock.add(brier ? a * a : a);
			shadow.add(brier ? b * b : b);
			if (pair.stock != pair.shadow) { changed.increment(); }
			if (b < a) { improved.increment(); }
			if (b > a) { worse.increment(); }
			observations.increment();
		}

		long size() { return observations.sum(); }
		double baseline() { return stock.sum() / size(); }
		double learned() { return shadow.sum() / size(); }

		@Override public String toString()
		{
			return size() + "\t" + changed + "\t" + improved + "\t" + worse + "\t" + (size() == 0 ? "-\t-" : baseline() + "\t" + learned());
		}
	}
}
