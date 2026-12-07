package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Each independent native episode contributes at most one observation per mechanical capability. */
final class AcademyCampaignLearning
{
	private record Samples(Moments training, Moments holdout) { }
	private static final class Moments
	{
		int count;
		double sum, squares;
		void add(double value) { count++; sum += value; squares += value * value; }
		double mean() { return sum / count; }
		double error() { return Math.sqrt(Math.max(0, squares - sum * mean()) / ((count - 1d) * count)); }
		boolean stockEquivalent()
		{
			// Fixed-publication empirical Bernstein bound. The independent ratio observations lie in [0,2].
			final double log = Math.log(4d / .05);
			final double radius = Math.sqrt(2 * log) * error() + 14 * log / (3 * (count - 1));
			return Math.abs(mean() - 1) + radius < .10;
		}
	}

	private final Map<String, Samples> samples = new TreeMap<>();
	private final HashSet<Integer> episodes = new HashSet<>();

	void observeEffect(int block, boolean holdout, AcademyCampaign.Action action)
	{
		if (action.opportunity() <= 0 || !AcademyKnowledge.publishable(action.mechanic(), action.context())) { return; }
		observe(block, holdout, false, new AcademyCampaign.Result("TIMEOUT", List.of(action), 0, 0, 0));
	}

	static boolean unresolvedStockEquivalence(List<AcademyCampaign.Action> observations)
	{
		if (observations.size() < 2) { return false; }
		final var moments = new Moments();
		for (var observation : observations)
		{
			moments.add(Math.clamp(observation.effective() / observation.opportunity(), 0d, 2d));
		}
		return Math.abs(moments.mean() - 1) < .10 && !moments.stockEquivalent()
			&& (Math.abs(moments.mean() - 1) <= 2 * moments.error() || moments.mean() == 1);
	}

	void observe(int episode, boolean holdout, boolean baseline, AcademyCampaign.Result result)
	{
		if (baseline || !episodes.add(episode) || result.outcome().startsWith("UNSUPPORTED_") || result.outcome().startsWith("ABORTED_")) { return; }
		final Map<String, double[]> totals = new HashMap<>();
		for (var action : result.actions())
		{
			if (!action.learningSide() || action.opportunity() <= 0 || !AcademyKnowledge.publishable(action.mechanic(), action.context())) { continue; }
			final String key = action.mechanic() + "\t" + action.context();
			final double[] total = totals.computeIfAbsent(key, ignored -> new double[2]);
			total[0] += action.effective();
			total[1] += action.opportunity();
		}
		for (var e : totals.entrySet())
		{
			if (samples.size() >= AcademyKnowledge.MAX_ROWS && !samples.containsKey(e.getKey())) { continue; }
			final Samples value = samples.computeIfAbsent(e.getKey(), ignored -> new Samples(new Moments(), new Moments()));
			(holdout ? value.holdout : value.training).add(Math.clamp(e.getValue()[0] / e.getValue()[1], 0d, 2d));
		}
	}

	List<String> rows()
	{
		final var rows = new ArrayList<String>();
		for (var entry : samples.entrySet())
		{
			final Moments train = entry.getValue().training(), holdout = entry.getValue().holdout();
			if (train.count < 2 || holdout.count < 2) { continue; }
			if (train.stockEquivalent() && holdout.stockEquivalent())
			{
				rows.add(entry.getKey() + "\t1.0\t" + train.count + "\t" + holdout.count);
				continue;
			}
			final double factor = Math.clamp(train.mean(), .9d, 1.1d);
			// A factor closer to the held-out mean reduces mean squared error against the per-episode observed ratios.
			if (Math.abs(train.mean() - 1) <= 2 * train.error() || Math.abs(holdout.mean() - 1) <= 2 * holdout.error()
				|| Math.abs(holdout.mean() - factor) + .005 >= Math.abs(holdout.mean() - 1)) { continue; }
			rows.add(entry.getKey() + "\t" + factor + "\t" + train.count + "\t" + holdout.count);
		}
		return List.copyOf(rows);
	}

	String render(String campaignPin, String evidenceHead, String stockPin) throws IOException
	{
		return render(campaignPin, evidenceHead, stockPin, rows(), false);
	}

	static String render(String campaignPin, String evidenceHead, String stockPin, List<String> rows, boolean objectives) throws IOException
	{
		return render(campaignPin, evidenceHead, stockPin, rows, objectives ? AcademyKnowledge.OBJECTIVE_SCHEMA : AcademyKnowledge.SCHEMA);
	}

	static String render(String campaignPin, String evidenceHead, String stockPin, List<String> rows, String schema) throws IOException
	{
		final var body = new StringBuilder(schema)
			.append('\t').append(AcademyKnowledge.enginePin())
			.append('\t').append(campaignPin).append('\t').append(evidenceHead).append('\t').append(stockPin).append('\n');
		rows.forEach(row -> body.append(row).append('\n'));
		return body.toString();
	}

	Path publish(Path stage, String campaignPin, String evidenceHead, String stockPin) throws IOException
	{
		return publish(stage, render(campaignPin, evidenceHead, stockPin), stockPin);
	}

	static Path publish(Path stage, String content, String stockPin) throws IOException
	{
		return publish(stage, content, stockPin, false);
	}

	static Path publish(Path stage, String content, String stockPin, boolean blind) throws IOException
	{
		final Path generation = stage.resolve(PhantomCombatScenarioGenerator.digest(content) + ".academy");
		final int limit = content.startsWith("ACADEMY_NATIVE/065/") || content.startsWith("ACADEMY_NATIVE/066/") ? AcademyKnowledge.CURRICULUM_MAX_BYTES : AcademyKnowledge.MAX_BYTES;
		if (Files.notExists(generation, LinkOption.NOFOLLOW_LINKS))
		{ AcademyCourseStorage.atomicWrite(generation, content, limit, false); }
		if (blind) { AcademyKnowledge.loadBlind(generation, stockPin); }
		else { AcademyKnowledge.load(generation, stockPin); }
		return generation;
	}
}
