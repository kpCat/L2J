package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Frozen recipes and paired native policies. Allocation revisits only unresolved strata. */
final class AcademyCampaignPlan
{
	record Limits(int episodes, int workers, int seconds, int deadlineSeconds, int storageMiB, int heapMiB, int strata, long seed,
		List<String> arenas, List<String> loadouts)
	{
		Limits
		{
			arenas = List.copyOf(arenas);
			loadouts = List.copyOf(loadouts);
			if (episodes < 2 || episodes > 32768 || workers < 1 || workers > 8 || seconds < 1 || seconds > 600
				|| deadlineSeconds < 1 || deadlineSeconds > 172800 || storageMiB < 8 || storageMiB > 8192 || heapMiB < 256 || heapMiB > 4096
				|| strata < 1 || strata > 512 || arenas.isEmpty() || arenas.size() > 32 || loadouts.isEmpty() || loadouts.size() > 16
				|| arenas.stream().anyMatch(s -> !s.matches("[a-z0-9_-]{1,48}"))
				|| loadouts.stream().anyMatch(s -> !s.matches("[a-z0-9_-]{1,48}"))) { throw new IllegalArgumentException("ACADEMY_BUDGET"); }
		}

		String encode() { return String.join("\t", "" + episodes, "" + workers, "" + seconds, "" + deadlineSeconds, "" + storageMiB,
			"" + heapMiB, "" + strata, "" + seed, String.join(",", arenas), String.join(",", loadouts)); }
		static Limits parse(String[] args, int offset)
		{
			final String[] values = { "16", "1", "12", "1800", "128", "1536", "2", "620062", "coliseum,giran", "ordinary,budget" };
			if (args.length - offset > values.length) { throw new IllegalArgumentException("ACADEMY_LIMIT_ARGUMENTS"); }
			System.arraycopy(args, offset, values, 0, args.length - offset);
			return new Limits(Integer.parseInt(values[0]), Integer.parseInt(values[1]), Integer.parseInt(values[2]),
				Integer.parseInt(values[3]), Integer.parseInt(values[4]), Integer.parseInt(values[5]), Integer.parseInt(values[6]),
				Long.parseLong(values[7]), List.of(values[8].split(",")), List.of(values[9].split(",")));
		}
	}

	record Job(int index, int stratum, int round, boolean baseline, AcademyCampaign.Recipe recipe)
	{
		String encode()
		{
			return String.join("\t", "" + index, "" + stratum, "" + round, "" + baseline, recipe.arena(),
				ids(recipe.leftClasses()), ids(recipe.rightClasses()), "" + recipe.level(), "" + recipe.npcCount(),
				"" + recipe.seed(), recipe.loadout(), "" + recipe.durationSeconds(), "" + recipe.holdout());
		}
		static Job decode(String line)
		{
			final String[] f = line.split("\t", -1);
			if (f.length != 13) { throw new IllegalArgumentException("ACADEMY_JOB_FIELDS"); }
			final Job job = new Job(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), Boolean.parseBoolean(f[3]),
				new AcademyCampaign.Recipe(f[4], parseIds(f[5]), parseIds(f[6]), Integer.parseInt(f[7]), Integer.parseInt(f[8]),
					Long.parseLong(f[9]), f[10], Integer.parseInt(f[11]), Boolean.parseBoolean(f[12])));
			if (!job.encode().equals(line)) { throw new IllegalArgumentException("ACADEMY_NONCANONICAL_JOB"); }
			return job;
		}
		private static int[] parseIds(String value) { return value.isEmpty() ? new int[0] : Arrays.stream(value.split(",")).mapToInt(Integer::parseInt).toArray(); }
		private static String ids(int[] ids) { return Arrays.stream(ids).mapToObj(Integer::toString).collect(Collectors.joining(",")); }
	}

	private static final int MAX_ROUNDS = 64;
	private final Limits limits;
	private final int[] count, compared, ties;
	private final boolean[] unsupported, baselineObserved;
	private final double[] priorScore, differenceSum, differenceSquares;
	private final List<PlayerClass> classes = Arrays.stream(PlayerClass.values()).sorted(java.util.Comparator.comparingInt(PlayerClass::getId)).toList();

	AcademyCampaignPlan(Limits limits)
	{
		this.limits = limits;
		count = new int[limits.strata()];
		compared = new int[count.length]; ties = new int[count.length];
		unsupported = new boolean[count.length];
		baselineObserved = new boolean[count.length];
		priorScore = new double[count.length]; differenceSum = new double[count.length]; differenceSquares = new double[count.length];
	}

	String state(int stratum)
	{
		final int pairs = compared[stratum];
		if (count[stratum] % 2 != 0) { return "RUNNING"; }
		if (unsupported[stratum]) { return "UNSUPPORTED"; }
		if (pairs == 4 || pairs == 8 || pairs == 16 || pairs == 32)
		{
			final double mean = differenceSum[stratum] / pairs;
			final double se = Math.sqrt(Math.max(0, differenceSquares[stratum] - pairs * mean * mean) / ((pairs - 1d) * pairs));
			// Conservative finite-look bound on independent paired scores in [-1,1]. Few samples remain inconclusive.
			final double half = Math.max(2.58 * se, Math.sqrt(2 * Math.log(8d / .05) / pairs));
			if (Math.abs(mean) - half > .05) { return mean > 0 ? "PREFERRED_CANDIDATE" : "PREFERRED_BASELINE"; }
			// If every independent pair was within the objective margin, bound the rate of materially different pairs.
			if (ties[stratum] == pairs && 1 - Math.pow(.05 / 8, 1d / pairs) < .15) { return "EQUIVALENT"; }
		}
		return count[stratum] / 2 >= MAX_ROUNDS ? "INCONCLUSIVE" : "RUNNING";
	}

	private static double score(AcademyCampaign.Result result, AcademyCampaign.Recipe recipe)
	{
		final double objective = switch (result.outcome()) { case "WIN" -> 1d; case "LOSS" -> 0d; default -> .5d; };
		final int right = recipe.npcCount() > 0 ? recipe.npcCount() : recipe.rightClasses().length;
		final double leftAlive = (double) result.leftSurvivors() / recipe.leftClasses().length;
		final double rightAlive = (double) result.rightSurvivors() / right;
		final double leftVitality = Math.clamp(result.metrics().getOrDefault("leftVitalityFraction", leftAlive), 0d, 1d);
		final double rightVitality = Math.clamp(result.metrics().getOrDefault("rightVitalityFraction", rightAlive), 0d, 1d);
		return .6 * objective + .1 * (1 + leftAlive - rightAlive) + .1 * (1 + leftVitality - rightVitality);
	}

	void accept(Job job, AcademyCampaign.Result result)
	{
		final int s = job.stratum();
		if (s < 0 || s >= count.length || job.round() != count[s] / 2 || job.baseline() != (count[s] % 2 == 0))
		{ throw new IllegalStateException("ACADEMY_PAIR_ORDER"); }
		if (!new Job(job.index(), s, job.round(), job.baseline(), recipe(s, job.round())).encode().equals(job.encode()))
		{ throw new IllegalStateException("ACADEMY_PLAN_RECIPE_DRIFT"); }
		count[s]++;
		if (result.outcome().startsWith("UNSUPPORTED_")) { unsupported[s] = true; }
		final boolean observed = !unsupported[s] && !result.outcome().startsWith("ABORTED_") && !job.recipe().holdout();
		final double score = score(result, job.recipe());
		if (job.baseline()) { priorScore[s] = score; baselineObserved[s] = observed; }
		else if (baselineObserved[s] && observed)
		{
			final double difference = score - priorScore[s];
			compared[s]++;
			differenceSum[s] += difference; differenceSquares[s] += difference * difference;
			if (Math.abs(difference) <= .05) { ties[s]++; }
		}
	}

	/** Reserve a deterministic contiguous wave without counting jobs until their native outputs are durable. */
	List<Job> next(int cursor, int slots)
	{
		final int[] scheduled = count.clone();
		final var jobs = new ArrayList<Job>();
		for (int i = 0; i < slots && cursor + i < limits.episodes(); i++)
		{
			int next = -1;
			for (int s = 0; s < count.length; s++)
			{
				if (!state(s).equals("RUNNING") || scheduled[s] >= MAX_ROUNDS * 2 || scheduled[s] / 2 > count[s] / 2) { continue; }
				if (next == -1 || scheduled[s] / 2 < scheduled[next] / 2) { next = s; }
			}
			if (next < 0) { break; }
			final int n = scheduled[next]++;
			jobs.add(new Job(cursor + i, next, n / 2, n % 2 == 0, recipe(next, n / 2)));
		}
		return jobs;
	}

	private AcademyCampaign.Recipe recipe(int s, int round)
	{
		final boolean holdout = round % 4 >= 2;
		final int[] representative = { 1, 85, 20, 40, 76, 19, 39, 75 };
		final int anchor = s < representative.length ? representative[s] : 1 + Math.floorMod(s * 37, 85);
		// The partition varies the actual actor level (including when the operator selects one arena and one loadout).
		final int level = !holdout ? anchor : (anchor == 85 ? 84 : anchor + 1);
		final List<PlayerClass> lawful = classes.stream().filter(c -> PhantomProgressionService.minimumProfessionLevel(c.level()) <= level).toList();
		final int leftSize = s == 1 ? 9 : 1 + Math.floorMod(s / 2, 9);
		final int rightSize = s == 1 ? 9 : 1 + Math.floorMod(s / 18 + s / 2 * 5, 9);
		final boolean pve = s % 2 == 0;
		final long seed = new SplittableRandom(limits.seed() ^ (((long) s) << 32) ^ round).nextLong();
		final int[] left = team(lawful, leftSize, s * 17);
		final int[] right = pve ? new int[0] : team(lawful, rightSize, s * 11 + 2);
		return new AcademyCampaign.Recipe(limits.arenas().get(s % limits.arenas().size()), left, right, level, pve ? rightSize : 0,
			seed, limits.loadouts().get(s % limits.loadouts().size()), limits.seconds(), holdout);
	}

	private static int[] team(List<PlayerClass> lawful, int size, int offset)
	{
		final int[] team = new int[size];
		for (int i = 0; i < size; i++) { team[i] = lawful.get(Math.floorMod(offset + i * 7, lawful.size())).getId(); }
		return team;
	}
}
