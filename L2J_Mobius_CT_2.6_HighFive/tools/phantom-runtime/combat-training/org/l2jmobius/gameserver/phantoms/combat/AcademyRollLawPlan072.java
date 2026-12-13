package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.entry;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.SealedPlan;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicHitWork072.Branch;

/** Stratifies independent observations for the same conditional native roll law. */
public final class AcademyRollLawPlan072
{
	static final String SCOPES = "launchLawCondition";
	static final String PREFIX = "law-prefix";
	static final String PREFIX_RESULT = "native.tsv";
	static final String STRATIFIED_POLICY = "samplingPolicy\tFIXED_STAGE_TOTAL_WITH_RESERVED_CONDITION_SAMPLES/1";
	static final String STOP_POLICY = "physicalStopPolicy\tFIXED_CARDINALITY_UPPER_BOUND/1";
	static final int LEGACY_WIDTH = 4, WIDE_WIDTH = 8;
	private static final int MINIMUM_WIDE_STRATUM = 6;
	static final String KERNEL_QUALIFICATION = "STOCK_FIRST_OWNER_ROLL_KERNEL/1";
	private static final String BRANCH_QUALIFICATION = "STOCK_ROLL_LAW_ONLY";
	static final String[] REQUEST_COLUMNS = { "scope", "phase", "attempt", "driver", "fixture", "condition" };
	private static final String[] MEMBER_COLUMNS = { "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations" };
	private static final String PENDING = "PENDING_INDEPENDENT_PHASES";
	static final String PREPARED = "prepared-ranks.tsv.gz";
	private static final String FRESH_PHASE = "ACADEMY_FRESH_ROLL_PHASE/1";
	private record Preparation(int statuses, int casters, int left, int right, int level, int grade) { }
	private record Exclusion(String plan, String receipt, Set<String> fixtures)
	{
		static final Exclusion NONE = new Exclusion("-", "-", Set.of());
	}
	record PreparationWork(long separate, long original, long selected, long originalPrefix, long selectedPrefix, boolean fresh) { }
	record LawRequest(SealedPlan source, Set<String> conditions, boolean kernel) { }

	public static void main(String[] args) throws Exception
	{
		require(Boolean.getBoolean("phantom.academy.standalone"), "standalone stock roll law plan");
		if (args.length == 9 && args[0].equals("--continue"))
		{
			continueLaw(args);
			return;
		}
		if (args.length >= 8 && (args[0].equals("--stratified") || args[0].equals("--stock-kernel")))
		{
			final boolean kernel = args[0].equals("--stock-kernel");
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final var source = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[3])), args[4]);
			final boolean excludes = args[6].equals("--exclude-native");
			require(!kernel || !excludes, "a new stock kernel uses independent reservations");
			final int firstCondition = excludes ? 11 : 6;
			final int maximum = kernel || excludes ? LEGACY_WIDTH : maximumWidth(source.sample());
			require(args.length >= firstCondition + 2 && args.length <= firstCondition + maximum, "bounded exact conditions");
			final var conditions = new TreeSet<>(Arrays.asList(args).subList(firstCondition, args.length));
			final Path game = AcademyCampaign.plain(Path.of("."));
			require(conditions.size() == args.length - firstCondition && game.startsWith(root) && !game.equals(root), "owned stock and distinct conditions");
			DatabaseFactory.disableForProcess();
			try
			{
				require(entry(source.fields(), "nativeEnvironment").startsWith(AcademyKnowledge.enginePin() + "\t"
					+ AcademyKnowledge.stockPin(game, true) + "\t"), "same native stock and engine");
				AcademyCampaign.loadCatalogueStock(game, true);
				final var exclude = excludes ? exclusion(source, conditions, args) : Exclusion.NONE;
				reserve(root, args[2], source, conditions, Path.of(args[5]), true, true, exclude, kernel);
			}
			finally { ThreadPool.shutdown(); }
			return;
		}
		require(args.length >= 6 && args.length <= 8
			&& args[1].matches("[a-z][a-z0-9-]{0,39}"), "<owned run> <output> <joint plan> <SHA> <condition> <condition>...");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var source = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[2])), args[3]);
		final var conditions = new TreeSet<>(Arrays.asList(args).subList(4, args.length));
		require(conditions.size() == args.length - 4, "independent source conditions");
		reserve(root, args[1], source, conditions, null, false, false);
	}

	private static Exclusion exclusion(SealedPlan source, Set<String> conditions, String[] args) throws IOException
	{
		final var parent = AcademyBasicCalibration072.readPlan(Path.of(args[7]), args[8]);
		require(!source.prepared() && parent.stratified() && entry(parent.fields(), "inheritedHitPlanSha").equals(source.pin())
			&& parent.index().equals(source.index()) && parent.conditions().containsAll(conditions)
			&& parent.conditions().size() > conditions.size(), "narrower study on the same original reservation and catalogue");
		final Path receipt = AcademyCampaign.plain(Path.of(args[9]));
		final var verified = AcademyBasicCalibration072.readEvidence(parent, receipt, args[10]);
		require(verified.gate() == AcademyBasicCalibration072.Gate.INSUFFICIENT_NATIVE_SAMPLE
			|| verified.gate() == AcademyBasicCalibration072.Gate.INSUFFICIENT_CONDITION_COVERAGE, "prior admission shortage");
		final String transcript = PhantomCombatTrainingCampaign.read(receipt, 256 * 1024);
		require(PhantomCombatScenarioGenerator.digest(transcript).equals(verified.pin()), "same rejected observations");
		final var fixtures = new HashSet<String>();
		for (String line : transcript.lines().toList())
		{
			if (line.startsWith("native\t")) { require(fixtures.add(line.split("\t", 7)[4]), "unique used fixture"); }
		}
		require(!fixtures.isEmpty() && fixtures.size() == verified.attempts(), "exact used fixture set");
		return new Exclusion(parent.pin(), verified.pin(), Set.copyOf(fixtures));
	}

	static void reserve(Path root, String output, SealedPlan source, Set<String> conditions, Path programme, boolean fresh, boolean kernel)
		throws IOException
	{
		reserve(root, output, source, conditions, programme, fresh, stratified(conditions, kernel), Exclusion.NONE, kernel);
	}

	private static void reserve(Path root, String output, SealedPlan source, Set<String> conditions, Path programme, boolean fresh,
		boolean stratified, Exclusion previous, boolean kernel) throws IOException
	{
		require(source.joint() && source.conditions().isEmpty() && output.matches("[a-z][a-z0-9-]{0,39}"), "original joint source and output name");
		require(admissibleWidth(source.sample(), conditions.size(), stratified), "fixed condition sample fits the phase reserve");
		final String qualification = kernel ? KERNEL_QUALIFICATION : BRANCH_QUALIFICATION;
		final String law = law(conditions, qualification);
		final var original = schedules(source, conditions);
		final var candidates = fresh ? freshSchedules(source, conditions, original, stratified, previous.fixtures()) : original;
		final var cost = programme == null ? null : selectPreparations(source, original, candidates,
			preparations(source.index(), candidates == original ? List.of(original) : List.of(original, candidates), programme), stratified);
		final Path out = root.resolve(output);
		Files.createDirectory(out);
		writeRequests(out, candidates, law, source.attempts() * (stratified ? conditions.size() : 1));
		final int members = writeMembers(out, source, conditions);
		final var files = new ArrayList<>(List.of(AcademyBasicCalibration072.REQUESTS, AcademyBasicCalibration072.MEMBERS));
		if (source.prepared())
		{
			Files.copy(table(source.path(), source.fields(), PREPARED), out.resolve(PREPARED));
			files.add(PREPARED);
		}
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, source.fields().getFirst());
			for (String key : List.of("curriculumSha", source.prepared() ? "enchantWorkSha" : "discoverySha", "index",
				"nativeEnvironment", "scope", "rollCalibration", "eligibleNativeJobsPerStage", "reservedNativeJobsPerStage",
				"criticalEligibleNativeJobsPerStage", "jointAttemptCapPerStage"))
			{
				if (!source.prepared() || !key.equals("scope")) { row(summary, key, entry(source.fields(), key)); }
			}
			row(summary, "calibrationTrainer", AcademyCampaign.trainerPin());
			row(summary, "inheritedHitPlanSha", source.pin());
			row(summary, "qualificationUnit", qualification);
			row(summary, "law", law);
			row(summary, "lawMembers", members);
			row(summary, "minimumObservationsPerConditionPerPhase", floor(source.sample(), conditions.size()));
			row(summary, "independentCourseHoldoutsUnchanged", AcademyProgram070.HOLDOUT_COUNT);
			row(summary, "verifiedRows", 0);
			row(summary, "qualifiedDriverClosures", 0);
			if (stratified)
			{
				row(summary, STRATIFIED_POLICY);
				row(summary, STOP_POLICY);
				row(summary, "sealedCandidatePoolPerStage", source.attempts() * conditions.size());
			}
			if (!previous.fixtures().isEmpty())
			{
				row(summary, "excludedNativeStudy", previous.plan(), previous.receipt(), previous.fixtures().size());
			}
			if (cost != null)
			{
				row(summary, "selection", "STATUS_STEPS_WITH_LEVEL_GRADE_AND_ROSTER_BOUNDARIES");
				if (!previous.fixtures().isEmpty()) { row(summary, "candidatePool", "FRESH_OR_UNUSED_SOURCE", "EXCLUDES_ALL_PRIOR_NATIVE_FIXTURES"); }
				else if (cost.fresh()) { row(summary, "candidatePool", FRESH_PHASE, "EXCLUDES_ALL_SOURCE_RESERVATIONS"); }
				else if (fresh)
				{
					row(summary, "candidatePool", "SOURCE_RESERVATIONS",
						source.prepared() ? "PINNED_PREPARED_RANKS" : "INSUFFICIENT_DISJOINT_FRESH_RECIPES");
				}
				row(summary, "reservedStatusStepsInSeparateSourcePlans", cost.separate());
				row(summary, "reservedStatusStepsInUnadjustedSample", cost.original());
				row(summary, "reservedStatusStepsInSelectedSample", cost.selected());
				if (stratified)
				{
					row(summary, "statusStepsInPhysicalCapPrefix", cost.originalPrefix(), cost.selectedPrefix(),
						"INTERLEAVED_WITHOUT_ADMISSION_REORDER");
				}
			}
			for (String condition : conditions) { row(summary, SCOPES, condition); }
			for (String file : files) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_ROLL_LAW_PLAN law=%s conditions=%d members=%d nativeAttemptCap=%d%n",
			law, conditions.size(), members, source.attempts() * Stage.values().length);
	}

	/** Price all proposed cohorts in one read of the accepted programme. */
	static List<PreparationWork> price(List<LawRequest> laws, String index, Path programme, boolean fresh) throws IOException
	{
		final var originals = new ArrayList<Map<String, Map<Stage, List<String[]>>>>(laws.size());
		final var candidates = new ArrayList<Map<String, Map<Stage, List<String[]>>>>(laws.size());
		for (var law : laws)
		{
			require(law.source().index().equals(index), "same programme boundary for every priced law");
			final var original = schedules(law.source(), law.conditions());
			originals.add(original);
			candidates.add(fresh ? freshSchedules(law.source(), law.conditions(), original, stratified(law.conditions(), law.kernel()), Set.of()) : original);
		}
		final var inputs = new ArrayList<>(originals);
		for (int i = 0; i < laws.size(); i++)
		{
			if (candidates.get(i) != originals.get(i)) { inputs.add(candidates.get(i)); }
		}
		final var profiles = preparations(index, inputs, programme);
		final var costs = new ArrayList<PreparationWork>(laws.size());
		for (int i = 0; i < laws.size(); i++)
		{
			final var law = laws.get(i);
			costs.add(selectPreparations(law.source(), originals.get(i), candidates.get(i), profiles, stratified(law.conditions(), law.kernel())));
		}
		return List.copyOf(costs);
	}

	private static Map<String, Map<Stage, List<String[]>>> freshSchedules(SealedPlan source, Set<String> conditions,
		Map<String, Map<Stage, List<String[]>>> original, boolean fullPool, Set<String> excluded) throws IOException
	{
		// The prepared source pins initial ranks only for its original requests.
		if (source.prepared()) { return original; }
		final var unavailable = new HashSet<>(excluded);
		try (var in = reader(table(source.path(), source.fields(), AcademyBasicCalibration072.REQUESTS)))
		{
			header(in, AcademyBasicCalibration072.REQUEST_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var row = line.split("\t", -1);
				require(row.length == AcademyBasicCalibration072.REQUEST_COLUMNS.length, "original reservation fields");
				unavailable.add(row[4]);
			}
		}
		final var phases = Stage.values();
		final var result = new TreeMap<String, Map<Stage, List<String[]>>>();
		try (var in = reader(table(source.path(), source.fields(), AcademyBasicCalibration072.MEMBERS)))
		{
			header(in, MEMBER_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var row = line.split("\t", -1);
				require(row.length == MEMBER_COLUMNS.length && row[4].equals("KEEP_ORIGINAL"), "original eligible membership");
				if (!conditions.contains(row[0]) || !row[3].equals(PENDING) || !unavailable.add(row[2])) { continue; }
				final var objective = AcademyObjectivePlan.decode(row[1]);
				require(!row[2].isEmpty() && objective.fixturePin().equals(row[2]) && objective.blindFixturePin().isEmpty()
					&& AcademyBasicAttackModel.directDriver(objective), "fresh primary recipe outside original holdouts");
				final String digest = PhantomCombatScenarioGenerator.digest(FRESH_PHASE + "\n" + row[2]);
				final var phase = phases[Integer.parseInt(digest.substring(0, 2), 16) % phases.length];
				result.computeIfAbsent(row[0], unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(phase, unused -> new ArrayList<>()).add(new String[] { row[0], phase.name(), "", row[1], row[2] });
			}
		}
		final var ordered = new ArrayList<>(conditions.stream().sorted().toList());
		for (Stage stage : phases)
		{
			final int[] quota = quota(ordered.size(), source.attempts(), stage);
			for (int i = 0; i < ordered.size(); i++)
			{
				final String condition = ordered.get(i);
				final var available = result.computeIfAbsent(condition, unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(stage, unused -> new ArrayList<>());
				final int count = fullPool ? source.attempts() : quota[i];
				if (!excluded.isEmpty() && available.size() < count)
				{
					for (var row : original.get(condition).get(stage))
					{
						if (!excluded.contains(row[4])) { available.add(row); }
					}
					require(available.size() >= count, "enough unused exact fixtures in " + condition + "/" + stage);
				}
				if (available.size() < count) { return original; }
			}
		}
		return result;
	}

	private static Map<String, Preparation> preparations(String index, List<Map<String, Map<Stage, List<String[]>>>> all, Path programme) throws IOException
	{
		final var requested = new HashMap<String, String>();
		for (var schedules : all)
		{
			for (var stages : schedules.values())
			{
				for (var phase : stages.values())
				{
					for (String[] row : phase)
					{
						final String prior = requested.putIfAbsent(row[3], row[4]);
						require(prior == null || prior.equals(row[4]), "one exact recipe per candidate");
					}
				}
			}
		}
		final var profiles = new HashMap<String, Preparation>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, objective -> requested.containsKey(objective.id()), (objective, recipe) ->
		{
			if (!requested.containsKey(objective.id())) { return; }
			require(recipe != null && recipe.setup() != null && !recipe.holdout() && objective.matchesFixture(recipe)
				&& objective.fixturePin().equals(requested.get(objective.id())), "stock preparation for the exact request");
			final var statuses = recipe.setup().statuses();
			final int grade = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(recipe.leftClasses()[0]), recipe.level());
			require(profiles.putIfAbsent(objective.id(), new Preparation(statuses.size(),
				(int) statuses.stream().map(AcademyScenarioSpec.Status::source).distinct().count(), recipe.leftClasses().length,
				recipe.rightClasses().length + recipe.npcCount(), recipe.level(), grade)) == null, "one stock preparation per fixture");
		});
		require(index.equals(baseline.index()) && profiles.keySet().equals(requested.keySet()), "same source fixtures and accepted index");
		return profiles;
	}

	private static PreparationWork selectPreparations(SealedPlan source, Map<String, Map<Stage, List<String[]>>> original,
		Map<String, Map<Stage, List<String[]>>> candidates, Map<String, Preparation> profiles, boolean fullPool) throws IOException
	{
		long separate = 0, before = 0, after = 0, prefixBefore = 0, prefixAfter = 0;
		final var conditions = new ArrayList<>(original.keySet());
		final boolean fresh = original != candidates;
		for (Stage stage : Stage.values())
		{
			final var slots = quota(conditions.size(), source.attempts(), stage);
			for (int i = 0; i < conditions.size(); i++)
			{
				final String condition = conditions.get(i);
				final var stages = original.get(condition);
				final var prior = stages.get(stage);
				final var pool = candidates.get(condition).get(stage);
				final int count = fullPool ? source.attempts() : slots[i];
				require(pool != null && pool.size() >= count, "enough independent candidates for " + condition + " in " + stage);
				final var previous = prior.subList(0, count);
				final var selected = boundarySample(pool, profiles, count);
				separate += statusSteps(prior, profiles);
				final long oldSteps = statusSteps(previous, profiles), newSteps = statusSteps(selected, profiles);
				final int prefix = slots[i];
				final long oldPrefix = statusSteps(previous.subList(0, prefix), profiles);
				final long newPrefix = statusSteps(selected.subList(0, prefix), profiles);
				before += oldSteps;
				// Adaptive phases may use only a prefix of each condition's full candidate pool.
				// Keep the preselected boundaries, but price the order at the actual physical cap.
				final boolean useSelected = fresh || newSteps < oldSteps || fullPool && newPrefix < oldPrefix;
				after += useSelected ? newSteps : oldSteps;
				prefixBefore += oldPrefix;
				prefixAfter += useSelected ? newPrefix : oldPrefix;
				candidates.get(condition).put(stage, List.copyOf(useSelected ? selected : previous));
			}
		}
		return new PreparationWork(separate, before, after, prefixBefore, prefixAfter, fresh);
	}

	private static long statusSteps(List<String[]> rows, Map<String, Preparation> profiles)
	{
		return rows.stream().mapToLong(row -> profiles.get(row[3]).statuses()).sum();
	}

	private static int[] quota(int conditions, int attempts, Stage stage)
	{
		final var slots = new int[conditions];
		for (int i = 0; i < attempts; i++) { slots[(i + stage.ordinal()) % conditions]++; }
		return slots;
	}

	private static List<String[]> boundarySample(List<String[]> pool, Map<String, Preparation> profiles, int quota)
	{
		final Comparator<String[]> status = Comparator.comparingInt(row -> profiles.get(row[3]).statuses());
		final Comparator<String[]> level = Comparator.comparingInt(row -> profiles.get(row[3]).level());
		final Comparator<String[]> casters = Comparator.comparingInt(row -> profiles.get(row[3]).casters());
		final Comparator<String[]> left = Comparator.comparingInt(row -> profiles.get(row[3]).left());
		final Comparator<String[]> right = Comparator.comparingInt(row -> profiles.get(row[3]).right());
		final var chosen = new LinkedHashSet<String[]>();
		pool.stream().max(status.thenComparing(casters)).ifPresent(chosen::add);
		pool.stream().max(casters.thenComparing(status)).ifPresent(chosen::add);
		pool.stream().max(left.thenComparing(right).thenComparing(status)).ifPresent(chosen::add);
		pool.stream().min(left.thenComparing(right).thenComparing(status)).ifPresent(chosen::add);
		pool.stream().min(level.thenComparing(status)).ifPresent(chosen::add);
		pool.stream().max(level.thenComparing(status.reversed())).ifPresent(chosen::add);
		final var affordableGrades = new TreeMap<Integer, String[]>();
		for (String[] row : pool)
		{ affordableGrades.merge(profiles.get(row[3]).grade(), row, (a, b) -> status.compare(a, b) <= 0 ? a : b); }
		chosen.addAll(affordableGrades.values());
		pool.stream().sorted(status).forEach(chosen::add);
		return chosen.stream().limit(quota).toList();
	}

	private static Map<String, Map<Stage, List<String[]>>> schedules(SealedPlan source, Set<String> conditions) throws IOException
	{
		final var schedules = new TreeMap<String, Map<Stage, List<String[]>>>();
		try (var in = reader(table(source.path(), source.fields(), AcademyBasicCalibration072.REQUESTS)))
		{
			header(in, AcademyBasicCalibration072.REQUEST_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5, "source native reservation");
				if (!conditions.contains(f[0])) { continue; }
				final var stage = Stage.valueOf(f[1]);
				schedules.computeIfAbsent(f[0], unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(stage, unused -> new ArrayList<>()).add(f);
			}
		}
		require(schedules.keySet().equals(conditions), "every condition has independent reservations");
		for (var item : schedules.entrySet()) { AcademyBasicCalibration072.requireReservations(source, item.getKey()); }
		return schedules;
	}

	private static void writeRequests(Path out, Map<String, Map<Stage, List<String[]>>> schedules, String law, int attempts) throws IOException
	{
		final var ordered = new ArrayList<>(schedules.values());
		final var fixtures = new HashSet<String>();
		final var drivers = new HashSet<String>();
		try (var rows = writer(out.resolve(AcademyBasicCalibration072.REQUESTS)))
		{
			row(rows, (Object[]) REQUEST_COLUMNS);
			for (Stage stage : Stage.values())
			{
				for (int i = 0; i < attempts; i++)
				{
					final var original = ordered.get((i + stage.ordinal()) % ordered.size()).get(stage).get(i / ordered.size());
					require(fixtures.add(original[4]) && drivers.add(original[3]), "separate recipes for each phase and condition");
					row(rows, law, stage, i + 1, original[3], original[4], original[0]);
				}
			}
		}
	}

	private static void continueLaw(String[] args) throws IOException
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		require(args[2].matches("[a-z][a-z0-9-]{0,39}"), "continuation output name");
		final var previous = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[3])), args[4]);
		final Path result = AcademyCampaign.plain(Path.of(args[5]));
		final var source = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[7])), args[8]);
		require(source.pin().equals(entry(previous.fields(), "inheritedHitPlanSha")) && source.joint() && source.conditions().isEmpty()
			&& previous.extension() == null && !previous.stratified() && !previous.conditions().isEmpty(), "extend the original condition reservations only once");
		final var inherited = AcademyBasicCalibration072.shortPrefix(previous, result, args[6]);
		final var schedules = schedules(source, previous.conditions());
		final Path out = root.resolve(args[2]);
		Files.createDirectory(out);
		final Path prefix = Files.createDirectory(out.resolve(PREFIX));
		final var tables = new ArrayList<>(List.of(AcademyBasicCalibration072.MEMBERS, AcademyBasicCalibration072.REQUESTS));
		if (previous.prepared()) { tables.add(PREPARED); }
		for (String name : tables) { Files.copy(table(previous.path(), previous.fields(), name), prefix.resolve(name)); }
		Files.copy(AcademyCampaign.plain(previous.path().resolve("summary.tsv")), prefix.resolve("summary.tsv"));
		Files.copy(result, prefix.resolve(PREFIX_RESULT));
		for (String name : tables)
		{
			if (!name.equals(AcademyBasicCalibration072.REQUESTS)) { Files.copy(prefix.resolve(name), out.resolve(name)); }
		}
		final int attempts = previous.attempts() + previous.sample() / 3;
		extendRequests(out, previous, schedules, attempts);
		final Set<String> updated = Set.of("calibrationTrainer", "reservedNativeJobsPerStage", "jointAttemptCapPerStage", "fileSha256");
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			for (String line : previous.fields())
			{
				if (!updated.contains(line.split("\t", 2)[0])) { row(summary, line); }
			}
			row(summary, "calibrationTrainer", AcademyCampaign.trainerPin());
			row(summary, "reservedNativeJobsPerStage", attempts);
			row(summary, "jointAttemptCapPerStage", attempts);
			row(summary, "lawPrefix", previous.pin(), args[6]);
			row(summary, "nativeContinuationWork", inherited.attempts(), attempts * Stage.values().length - inherited.attempts());
			for (String file : tables) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		final var resumed = AcademyBasicCalibration072.readPlan(out, digest(out.resolve("summary.tsv")));
		AcademyBasicCalibration072.requireReservations(resumed, resumed.law());
		System.out.printf("ACADEMY_ROLL_LAW_CONTINUATION law=%s prior=%s additionalReserve=%d inheritedAttempts=%d remainingAttemptCap=%d%n",
			resumed.law(), previous.pin(), (attempts - previous.attempts()) * Stage.values().length, inherited.attempts(),
			attempts * Stage.values().length - inherited.attempts());
	}

	private static void extendRequests(Path out, SealedPlan previous, Map<String, Map<Stage, List<String[]>>> schedules, int attempts) throws IOException
	{
		final var prior = new EnumMap<Stage, List<String[]>>(Stage.class);
		final var used = new HashSet<String>();
		try (var in = reader(table(previous.path(), previous.fields(), AcademyBasicCalibration072.REQUESTS)))
		{
			header(in, REQUEST_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] row = line.split("\t", -1);
				require(row.length == REQUEST_COLUMNS.length && used.add(row[4]), "unchanged and unique phase prefix");
				prior.computeIfAbsent(Stage.valueOf(row[1]), unused -> new ArrayList<>()).add(row);
			}
		}
		final var ordered = new ArrayList<>(schedules.keySet());
		try (var writer = writer(out.resolve(AcademyBasicCalibration072.REQUESTS)))
		{
			row(writer, (Object[]) REQUEST_COLUMNS);
			for (Stage stage : Stage.values())
			{
				final var prefix = prior.get(stage);
				require(prefix != null && prefix.size() == previous.attempts(), "same original phase quota");
				for (String[] old : prefix) { row(writer, (Object[]) old); }
				for (int i = prefix.size(); i < attempts; i++)
				{
					final String condition = ordered.get((i + stage.ordinal()) % ordered.size());
					final String[] fresh = schedules.get(condition).get(stage).stream().filter(candidate -> !used.contains(candidate[4]))
						.findFirst().orElseThrow(() -> new IOException("ACADEMY_ROLL_LAW_NO_INDEPENDENT_SUFFIX"));
					used.add(fresh[4]);
					row(writer, previous.law(), stage, i + 1, fresh[3], fresh[4], condition);
				}
			}
		}
	}

	private static int writeMembers(Path out, SealedPlan source, Set<String> conditions) throws IOException
	{
		final var fields = new HashSet<String>();
		int count = 0;
		try (var in = reader(table(source.path(), source.fields(), AcademyBasicCalibration072.MEMBERS));
			var rows = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(out.resolve(
				AcademyBasicCalibration072.MEMBERS), StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8)))
		{
			header(in, MEMBER_COLUMNS);
			row(rows, (Object[]) MEMBER_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5 && f[4].equals("KEEP_ORIGINAL"), "all unmodeled obligations retained");
				if (conditions.contains(f[0]) && f[3].equals(PENDING))
				{
					require(fields.add(f[1]), "disjoint original membership");
					row(rows, line);
					count++;
				}
			}
		}
		require(count > 0, "nonempty model members");
		return count;
	}

	static String law(Set<String> conditions) throws IOException
	{
		return law(conditions, BRANCH_QUALIFICATION);
	}

	static String law(Set<String> conditions, String qualification) throws IOException
	{
		final int maximum = qualification.equals(KERNEL_QUALIFICATION) ? LEGACY_WIDTH : WIDE_WIDTH;
		require(conditions.size() >= 2 && conditions.size() <= maximum, "independent law conditions");
		final var branches = new HashSet<Branch>();
		final var contexts = new HashSet<String>();
		for (String condition : conditions)
		{
			require(candidate(condition), "ordinary launch owner and first roll");
			final var parts = condition.split("/", 2);
			branches.add(Branch.valueOf(parts[0]));
			contexts.add(parts[1]);
		}
		if (qualification.equals(KERNEL_QUALIFICATION))
		{
			// Creature dispatches the first primary-target roll through the same Formulas calls in all these paths.
			require(contexts.size() == 1 && branches.size() == conditions.size(), "distinct launch branches at the same preparation boundary");
			return KERNEL_QUALIFICATION;
		}
		require(qualification.equals(BRANCH_QUALIFICATION) && branches.size() == 1, "same native launch dispatch branch");
		return branches.iterator().next() + "/STOCK_FIRST_OWNER_ROLL";
	}

	static boolean candidate(String condition)
	{
		return condition.matches("(SIMPLE|DUAL|BOW|CROSSBOW)/[op]/(SOLO|PARTY)/ordinary/[A-Z_]+(/[A-Z_]+)?");
	}

	static int floor(int sample, int conditions)
	{
		final int previous = sample / (2 * conditions);
		return conditions <= LEGACY_WIDTH ? previous : Math.max(previous, MINIMUM_WIDE_STRATUM);
	}

	static int maximumWidth(int sample) { return Math.max(LEGACY_WIDTH, Math.min(WIDE_WIDTH, sample / MINIMUM_WIDE_STRATUM)); }

	static boolean admissibleWidth(int sample, int conditions, boolean stratified)
	{
		return conditions <= LEGACY_WIDTH || stratified && conditions <= maximumWidth(sample) && conditions * floor(sample, conditions) <= sample;
	}

	private static boolean stratified(Set<String> conditions, boolean kernel) { return kernel || conditions.size() > LEGACY_WIDTH; }

	private AcademyRollLawPlan072() { }
}
