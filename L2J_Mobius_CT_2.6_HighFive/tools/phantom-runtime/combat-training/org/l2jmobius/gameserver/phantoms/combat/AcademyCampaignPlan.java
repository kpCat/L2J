package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Frozen recipes and paired native policies. Allocation revisits only unresolved strata. */
final class AcademyCampaignPlan
{
	record Limits(int episodes, int workers, int seconds, int deadlineSeconds, int storageMiB, int heapMiB, int strata, long seed,
		List<String> arenas, List<String> loadouts, List<String> objectives, boolean curriculum, boolean adaptive, boolean coverage)
	{
		Limits(int episodes, int workers, int seconds, int deadlineSeconds, int storageMiB, int heapMiB, int strata, long seed,
			List<String> arenas, List<String> loadouts, List<String> objectives, boolean curriculum, boolean adaptive)
		{
			this(episodes, workers, seconds, deadlineSeconds, storageMiB, heapMiB, strata, seed, arenas, loadouts, objectives, curriculum, adaptive, false);
		}

		Limits(int episodes, int workers, int seconds, int deadlineSeconds, int storageMiB, int heapMiB, int strata, long seed,
			List<String> arenas, List<String> loadouts, List<String> objectives, boolean curriculum)
		{
			this(episodes, workers, seconds, deadlineSeconds, storageMiB, heapMiB, strata, seed, arenas, loadouts, objectives, curriculum, false);
		}

		Limits(int episodes, int workers, int seconds, int deadlineSeconds, int storageMiB, int heapMiB, int strata, long seed,
			List<String> arenas, List<String> loadouts)
		{
			this(episodes, workers, seconds, deadlineSeconds, storageMiB, heapMiB, strata, seed, arenas, loadouts, List.of(), false);
		}

		Limits(int episodes, int workers, int seconds, int deadlineSeconds, int storageMiB, int heapMiB, int strata, long seed,
			List<String> arenas, List<String> loadouts, List<String> objectives)
		{
			this(episodes, workers, seconds, deadlineSeconds, storageMiB, heapMiB, strata, seed, arenas, loadouts, objectives, false);
		}

		Limits
		{
			arenas = List.copyOf(arenas);
			loadouts = List.copyOf(loadouts);
			objectives = List.copyOf(objectives);
			if (objectives.stream().distinct().count() != objectives.size()
				|| objectives.stream().anyMatch(id -> !AcademyObjectivePlan.supported(id, curriculum))
				|| curriculum && objectives.stream().anyMatch(id -> AcademyObjectivePlan.decode(id).adaptive() != adaptive)
				|| (curriculum || !objectives.isEmpty()) && (arenas.stream().distinct().count() < 2 || seconds < 6 || episodes < 2 * objectives.size())
				|| adaptive && !curriculum || coverage && !adaptive || !coverage && objectives.stream().anyMatch(id -> id.indexOf('^') >= 0)
				|| curriculum && (!adaptive && deadlineSeconds > 86400 || strata > 96 || objectives.size() > strata))
			{ throw new IllegalArgumentException("ACADEMY_OBJECTIVE_BUDGET"); }
			if (episodes < 2 || episodes > 32768 || workers < 1 || workers > 8 || seconds < 1 || seconds > 600
				|| deadlineSeconds < 1 || deadlineSeconds > 172800 || storageMiB < 8 || storageMiB > 8192 || heapMiB < 256 || heapMiB > 4096
				|| strata < 1 || strata > 512 || arenas.isEmpty() || arenas.size() > 32 || loadouts.isEmpty() || loadouts.size() > 16
				|| arenas.stream().anyMatch(s -> !s.matches("[a-z0-9_-]{1,48}"))
				|| loadouts.stream().anyMatch(s -> !s.matches("[a-z0-9_-]{1,48}"))) { throw new IllegalArgumentException("ACADEMY_BUDGET"); }
		}

		String encode() { return String.join("\t", "" + episodes, "" + workers, "" + seconds, "" + deadlineSeconds, "" + storageMiB,
			"" + heapMiB, "" + strata, "" + seed, String.join(",", arenas), String.join(",", loadouts))
			+ (curriculum ? (coverage ? "\tcoverage\t" : adaptive ? "\tadaptive\t" : "\tcurriculum\t") + (objectives.isEmpty() ? "auto" : String.join(",", objectives))
				: objectives.isEmpty() ? "" : "\tobjectives\t" + String.join(",", objectives)); }
		Limits freeze(List<String> selected)
		{
			if (!curriculum || !objectives.isEmpty() || !adaptive && selected.isEmpty()) { throw new IllegalArgumentException("ACADEMY_CURRICULUM_SELECTION"); }
			return new Limits(episodes, workers, seconds, deadlineSeconds, storageMiB, heapMiB, strata, seed, arenas, loadouts, selected, true, adaptive, coverage);
		}
		Limits forCourse(String course)
		{
			final String hash = PhantomCombatScenarioGenerator.digest("ACADEMY_SEEDS/066/1\n" + course + "\n" + seed);
			return new Limits(episodes, workers, seconds, deadlineSeconds, storageMiB, heapMiB, strata,
				Long.parseUnsignedLong(hash.substring(0, 16), 16), arenas, loadouts, objectives, curriculum, adaptive, coverage);
		}
		static Limits parse(String[] args, int offset)
		{
			final String[] values = { "16", "1", "12", "1800", "128", "1536", "2", "620062", "coliseum,giran", "ordinary,budget",
				"broad", "heal,melee,magic,ranged" };
			if (args.length - offset > values.length) { throw new IllegalArgumentException("ACADEMY_LIMIT_ARGUMENTS"); }
			System.arraycopy(args, offset, values, 0, args.length - offset);
			if (!List.of("broad", "objectives", "curriculum", "adaptive", "coverage").contains(values[10])) { throw new IllegalArgumentException("ACADEMY_MODE"); }
			final boolean coverage = values[10].equals("coverage");
			final boolean adaptive = coverage || values[10].equals("adaptive");
			final boolean curriculum = adaptive || values[10].equals("curriculum");
			return new Limits(Integer.parseInt(values[0]), Integer.parseInt(values[1]), Integer.parseInt(values[2]),
				Integer.parseInt(values[3]), Integer.parseInt(values[4]), Integer.parseInt(values[5]), Integer.parseInt(values[6]),
				Long.parseLong(values[7]), List.of(values[8].split(",")), List.of(values[9].split(",")),
				values[10].equals("objectives") || curriculum && !values[11].equals("auto") ? List.of(values[11].split(",", -1)) : List.of(),
				curriculum, adaptive, coverage);
		}
	}

	record Job(int index, int stratum, int round, boolean baseline, AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Phase phase, String objectiveId)
	{
		// Leave room for the ledger header, result hash, request pin and an adaptive component objective.
		static final int REQUEST_LIMIT = CombatTrainingCourseLedger.MAX_FRAME_BYTES - 512;

		Job(int index, int stratum, int round, boolean baseline, AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Phase phase)
		{ this(index, stratum, round, baseline, recipe, phase, ""); }

		Job(int index, int stratum, int round, boolean baseline, AcademyCampaign.Recipe recipe)
		{ this(index, stratum, round, baseline, recipe, null); }

		static String fixture(AcademyCampaign.Recipe recipe)
		{
			if (recipe.setup() == null) { throw new IllegalArgumentException("ACADEMY_EXACT_FIXTURE_REQUIRED"); }
			final String text = new Job(0, 0, 0, false, schedule(recipe, 0, 1, false, false)).encode();
			if (text.length() > REQUEST_LIMIT - 384) { throw new IllegalArgumentException("ACADEMY_EXACT_FIXTURE_SIZE"); }
			return text;
		}

		static String fixturePin(AcademyCampaign.Recipe recipe)
		{
			return PhantomCombatScenarioGenerator.digest("ACADEMY_FIXTURE/068/1\n" + fixture(recipe));
		}

		static AcademyCampaign.Recipe schedule(AcademyCampaign.Recipe recipe, long seed, int seconds, boolean holdout, boolean reverseFixture)
		{
			return new AcademyCampaign.Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
				seed, recipe.loadout(), seconds, holdout, reverseFixture ? ~recipe.fixtureSeed() : recipe.fixtureSeed(), recipe.setup());
		}

		String encode()
		{
			return String.join("\t", "" + index, "" + stratum, "" + round, "" + baseline, recipe.arena(),
				ids(recipe.leftClasses()), ids(recipe.rightClasses()), "" + recipe.level(), "" + recipe.npcCount(),
				"" + recipe.seed(), recipe.loadout(), "" + recipe.durationSeconds(), "" + recipe.holdout())
				+ (phase == null ? "" : "\t" + phase) + (objectiveId.isEmpty() ? "" : "\t" + objectiveId)
				+ (recipe.setup() != null ? "\t068/" + recipe.fixtureSeed() + "/" + recipe.setup().encode()
					: recipe.fixtureSeed() == recipe.seed() ? "" : "\t" + recipe.fixtureSeed());
		}
		static Job decode(String line)
		{
			final String[] f = line.split("\t", -1);
			final boolean exact = f[f.length - 1].startsWith("068/");
			final int fields = f.length - (exact ? 1 : 0);
			if (fields < 13 || fields > (exact ? 15 : 16)) { throw new IllegalArgumentException("ACADEMY_JOB_FIELDS"); }
			final String[] setup = exact ? f[f.length - 1].split("/", 3) : null;
			if (exact && setup.length != 3) { throw new IllegalArgumentException("ACADEMY_EXACT_JOB_FIELDS"); }
			final long fixtureSeed = Long.parseLong(exact ? setup[1] : f[fields == 16 ? 15 : 9]);
			final Job job = new Job(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), Boolean.parseBoolean(f[3]),
				new AcademyCampaign.Recipe(f[4], parseIds(f[5]), parseIds(f[6]), Integer.parseInt(f[7]), Integer.parseInt(f[8]),
					Long.parseLong(f[9]), f[10], Integer.parseInt(f[11]), Boolean.parseBoolean(f[12]), fixtureSeed,
					exact ? AcademyScenarioSpec.decode(setup[2]) : null),
				fields >= 14 ? AcademyObjectivePlan.Phase.valueOf(f[13]) : null, fields >= 15 ? f[14] : "");
			if (!job.encode().equals(line)) { throw new IllegalArgumentException("ACADEMY_NONCANONICAL_JOB"); }
			return job;
		}
		private static int[] parseIds(String value) { return value.isEmpty() ? new int[0] : Arrays.stream(value.split(",")).mapToInt(Integer::parseInt).toArray(); }
		private static String ids(int[] ids) { return Arrays.stream(ids).mapToObj(Integer::toString).collect(Collectors.joining(",")); }
	}

	private static final int MAX_ROUNDS = 64;
	private final Limits limits;
	private final AcademyObjectivePlan objectives;
	private final int[] count, compared, ties;
	private final boolean[] baselineObserved;
	private final double[] priorScore, differenceSum, differenceSquares;
	private final List<PlayerClass> classes = Arrays.stream(PlayerClass.values()).sorted(java.util.Comparator.comparingInt(PlayerClass::getId)).toList();

	AcademyCampaignPlan(Limits limits)
	{
		this(limits, limits.objectives());
	}

	AcademyCampaignPlan(Limits limits, List<String> frontier)
	{
		this(limits, frontier, null);
	}

	AcademyCampaignPlan(Limits limits, List<String> frontier, AcademyKnowledge previous)
	{
		this(limits, frontier, previous, java.util.Set.of());
	}

	AcademyCampaignPlan(Limits limits, List<String> frontier, AcademyKnowledge previous, java.util.Set<String> closed)
	{
		this(limits, frontier, previous, closed, Map.of());
	}

	AcademyCampaignPlan(Limits limits, List<String> frontier, AcademyKnowledge previous, java.util.Set<String> closed,
		Map<String, AcademyCampaign.Recipe> fixtures)
	{
		this.limits = limits;
		objectives = limits.objectives().isEmpty() && !limits.adaptive() ? null : new AcademyObjectivePlan(limits, frontier, previous, closed, fixtures);
		count = new int[limits.strata()];
		compared = new int[count.length]; ties = new int[count.length];
		baselineObserved = new boolean[count.length];
		priorScore = new double[count.length]; differenceSum = new double[count.length]; differenceSquares = new double[count.length];
	}

	String state(int stratum)
	{
		if (objectives != null) { return objectives.state(stratum); }
		final int pairs = compared[stratum];
		if (count[stratum] % 2 != 0) { return "RUNNING"; }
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
	{ accept(job, result, null); }

	void accept(Job job, AcademyCampaign.Result result, String resultPin)
	{
		if (objectives != null) { objectives.accept(job, result, resultPin); return; }
		final int s = job.stratum();
		if (s < 0 || s >= count.length || job.round() != count[s] / 2 || job.baseline() != (count[s] % 2 == 0))
		{ throw new IllegalStateException("ACADEMY_PAIR_ORDER"); }
		if (!new Job(job.index(), s, job.round(), job.baseline(), recipe(s, job.round())).encode().equals(job.encode()))
		{ throw new IllegalStateException("ACADEMY_PLAN_RECIPE_DRIFT"); }
		count[s]++;
		final boolean observed = !result.outcome().startsWith("UNSUPPORTED_") && !result.outcome().startsWith("ABORTED_")
			&& !job.recipe().holdout();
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
		if (objectives != null) { return objectives.next(cursor, slots); }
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

	AcademyObjectivePlan objectives() { return objectives; }

	private AcademyCampaign.Recipe recipe(int s, int round)
	{
		final boolean holdout = round % 4 >= 2;
		final int[] representative = { 1, 85, 20, 40, 76, 19, 39, 75 };
		final int anchor = s < representative.length ? representative[s] : 1 + Math.floorMod(s * 37, 85);
		// Across all strata the qualification levels are disjoint from the fit, even for a one-arena course.
		final int trainingLevel = anchor | 1;
		final int level = holdout ? Math.min(84, trainingLevel + 1) : trainingLevel;
		final List<PlayerClass> lawful = classes.stream().filter(c -> PhantomProgressionService.minimumProfessionLevel(c.level()) <= level).toList();
		final int pair = (s / 2 * 17) % 81;
		final int leftSize = 1 + pair % 9;
		final int rightSize = 1 + pair / 9;
		final boolean pve = s % 2 == 0;
		final long seed = new SplittableRandom(limits.seed() ^ (((long) s) << 32) ^ round).nextLong();
		final int[] left = team(lawful, leftSize, s * 17 + round / 2);
		final int[] right = pve ? new int[0] : team(lawful, rightSize, s * 11 + 2 + round / 2);
		final int arena = (s / 2 + round / 2) % limits.arenas().size();
		final int loadout = (s / 2 / limits.arenas().size() + round / 4) % limits.loadouts().size();
		return new AcademyCampaign.Recipe(limits.arenas().get(arena), left, right, level, pve ? rightSize : 0,
			seed, limits.loadouts().get(loadout), limits.seconds(), holdout);
	}

	private static int[] team(List<PlayerClass> lawful, int size, int offset)
	{
		final int[] team = new int[size];
		for (int i = 0; i < size; i++) { team[i] = lawful.get(Math.floorMod(offset + i * 7, lawful.size())).getId(); }
		return team;
	}
}
