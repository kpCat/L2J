package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

/** Deterministic sample of exact-context FIT blocks. Prior values never count as an independent current observation. */
final class AcademyFitHistory
{
	static final String FILE = "prior-fit.tsv";
	static final int LIMIT = 24 * 1024 * 1024;
	private static final int BLOCKS = 24;
	private static final String VERSION = "ACADEMY_FIT_PRIOR/066/1\n";
	private final Map<String, TreeMap<String, Double>> features = new TreeMap<>();
	private int entries;

	static String key(String objective, String feature, int level, String loadout)
	{ return digest(objective + "\n" + feature + "\n" + level + "\n" + loadout + "\n"); }

	void observe(String key, long seed, double value)
	{
		if (!Double.isFinite(value)) { throw new IllegalArgumentException("ACADEMY_NONFINITE_FIT"); }
		add(key, java.util.HexFormat.of().toHexDigits(seed), value);
	}

	private void add(String key, String seed, double value)
	{
		final var blocks = features.computeIfAbsent(key, ignored -> new TreeMap<>());
		final boolean additional = !blocks.containsKey(seed) && blocks.size() < BLOCKS;
		if (additional && entries >= LIMIT / 128) { throw new IllegalStateException("ACADEMY_FIT_HISTORY_BUDGET"); }
		// Same exact recipe with divergent native draws remains ambiguous. Never count it as a second independent block.
		blocks.merge(seed, value, (a, b) -> Double.compare(a, b) == 0 ? a : Double.NaN);
		if (blocks.size() > BLOCKS) { blocks.pollLastEntry(); }
		if (additional) { entries++; }
	}

	void merge(AcademyFitHistory other)
	{ other.features.forEach((key, blocks) -> blocks.forEach((seed, value) -> add(key, seed, value))); }

	double regularize(String key, List<Double> ordered, double median)
	{
		final var blocks = features.get(key);
		if (blocks == null || ordered.isEmpty()) { return median; }
		final var prior = blocks.values().stream().mapToDouble(Double::doubleValue).filter(Double::isFinite).summaryStatistics();
		if (prior.getCount() < 2) { return median; }
		// A weak prior clipped to the interquartile interval of the fresh sample.
		final double center = Math.clamp(prior.getAverage(), ordered.get(ordered.size() / 4), ordered.get(3 * ordered.size() / 4));
		return median + (center - median) * (2d / (2 + ordered.size()));
	}

	String encode()
	{
		final var out = new StringBuilder(VERSION);
		features.forEach((key, blocks) -> blocks.forEach((seed, value) -> out.append(key).append('\t').append(seed)
			.append('\t').append(Double.isNaN(value) ? "AMBIGUOUS" : Double.toHexString(value)).append('\n')));
		return CombatTrainingCourseLedger.seal(out.toString());
	}

	static AcademyFitHistory parse(String text) throws IOException
	{
		final String body = CombatTrainingCourseLedger.checked(text);
		if (!body.startsWith(VERSION)) { throw new IOException("ACADEMY_FIT_PRIOR_SCHEMA"); }
		final var result = new AcademyFitHistory();
		final var lines = body.substring(VERSION.length()).lines().iterator();
		while (lines.hasNext())
		{
			final String[] f = lines.next().split("\t", -1);
			if (f.length != 3 || !f[0].matches("[a-f0-9]{64}") || !f[1].matches("[a-f0-9]{16}"))
			{ throw new IOException("ACADEMY_FIT_PRIOR_KEY"); }
			final double value = f[2].equals("AMBIGUOUS") ? Double.NaN : Double.parseDouble(f[2]);
			if (Double.isInfinite(value)) { throw new IOException("ACADEMY_FIT_PRIOR_VALUE"); }
			result.add(f[0], f[1], value);
		}
		if (!result.encode().equals(text)) { throw new IOException("ACADEMY_FIT_PRIOR_CANONICAL"); }
		return result;
	}
}
