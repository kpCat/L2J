package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.jar.JarFile;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;

/** The immutable catalogue and receipts are the authority. The index switches one
 * shard head at a time, after the contribution, continuation and predecessor are sealed. */
final class AcademyProgram070
{
	static final String TASK = "PHANTOM-ACADEMY-AUTONOMOUS-FULL-CURRICULUM-070";
	private static final String NAME = "070-full-curriculum";
	private static final String OLD_MANIFEST = "f75a1c96ad067f46f11d073d607067472c6c13562446ee46d9693ba191268a3b";
	private static final String OLD_TRAINER = "0df01abee61d7be3bdfb73ef6f982d40905f1d4b37bd9bb61704a84f973f6ebf";
	private static final String PREDECESSOR_070_TRAINER = "54e0d39ff8e6b14dbc9e7992108d61ccc586f3355c6e811291a523ea6ac72711";
	private static final String ENGINE = "98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce";
	private static final String STOCK = "66294ef8d080699275f711690fc240abede06affbb04a8f97868342372d1f9d5";
	private static final String BASELINE_SCOPE = digest("ACADEMY_PROTOCOL/069/1\n" + ENGINE + "\n" + STOCK + "\n");
	private static final String INDEX = "ACADEMY_070_INDEX/1";
	private static final String INDEX_EXACT = "ACADEMY_070_INDEX/2";
	private static final String SHARD = "ACADEMY_070_SHARD/1";
	static final int DRIVER_COUNT = 319108, HOLDOUT_COUNT = 26;
	private static final int WIDTH = 256;
	private static final int INDEX_BYTES = 1024 * 1024, CATALOGUE_BYTES = 8 * INDEX_BYTES, HEAD_BYTES = 32 * INDEX_BYTES;
	private static final String TIMING = "fixture-timing.tsv", SELECTION = "selection.tsv", PREDECESSOR = "predecessor.tsv";
	private static final String[] METRICS = { "baseTotal", "holdouts", "attempted", "measured", "direct", "transfer", "neutral",
		"driverGaps", "products", "fit", "qual", "blind", "verified", "rejected", "productGaps", "open",
		"holdoutsVerified", "jobs", "actions", "nativeComponents", "useful", "fitJobs", "qualJobs", "blindJobs", "exactStock", "exactStockProducts" };
	private static final int DIRECT = 4, TRANSFER = 5, NEUTRAL = 6, QUALIFICATION = 10, BLIND = 11, OPEN = 15, JOBS = 17, USEFUL = 20;
	private static final int DRIVER_GAP = 7;
	private static final int LEGACY_METRICS = 24, EXACT_STOCK = 24, EXACT_PRODUCTS = 25;
	private static final int EXPLORATION_INTERVAL = 4;
	private static final Set<String> ROTATE = Set.of("COURSE_DEADLINE", "COURSE_WORK_BUDGET", "COURSE_CONVERGED");
	private static final Set<String> DELTA_CLASSES = Set.of("AcademyCampaign", "AcademyCourseStorage", "AcademyRepository",
		"AcademyProgram070", "AcademyProgram070Checks", "AcademyBaseline070", "AcademyBaseline070Checks");
	private static final Set<String> SUCCESSOR_CLASSES = Set.of("AcademyCampaign", "AcademyCampaignWorker", "AcademyAdaptivePlanner", "AcademyAdaptiveChecks",
		"AcademyObjectivePlan", "AcademyProgram070", "AcademyProgram070Checks", "AcademyFamilyTransfer071", "AcademyFamilyTransfer071Checks",
		"AcademyStockDebit071", "AcademyStockExact071Checks", "AcademyWarmWorker", "AcademyProfile071", "AcademySemantic071", "AcademySemantic071Checks",
		"AcademyBenchmark071", "AcademyBaseline070");
	private static final Set<String> SUCCESSOR_ACTOR_CLASSES = Set.of("AcademyActors");
	private static final String COMBAT_PACKAGE = "org/l2jmobius/gameserver/phantoms/combat/";
	private static final String PLAYER_PACKAGE = "org/l2jmobius/gameserver/phantoms/player/";
	private static final String SUCCESSOR_PREPARATION = "prepared071.tsv";
	private static final String SUCCESSOR_PREPARATION_SCHEMA = "ACADEMY_071_PREPARATION/1";
	private static final String PARTIAL_ACCEPTANCE_SCHEMA = "ACADEMY_071_PARTIAL_ACCEPTANCE/1";
	private static final String PARTIAL_PREDECESSOR_INDEX = "predecessor-index.tsv";
	static final String RELEASE_PENDING = "executor-pending.tsv";

	record Prepared(Limits limits, Path baseline, String catalogue) { }

	record PartialAcceptance(long segment, int jobs, String predecessor, String manifest, String checkpoint, String contribution, String fit,
		String projection)
	{
		String encode()
		{
			return CombatTrainingCourseLedger.seal(String.join("\t", PARTIAL_ACCEPTANCE_SCHEMA, Long.toString(segment), Integer.toString(jobs),
				predecessor, manifest, checkpoint, contribution, fit, projection) + "\n");
		}

		static PartialAcceptance parse(String text) throws IOException
		{
			final String[] fields = CombatTrainingCourseLedger.checked(text).stripTrailing().split("\t", -1);
			if (fields.length != 9 || !fields[0].equals(PARTIAL_ACCEPTANCE_SCHEMA) || !fields[1].matches("[1-9][0-9]{0,17}")
				|| !fields[2].matches("[1-9][0-9]{0,4}") || Arrays.stream(fields, 3, fields.length).anyMatch(value -> !hash(value)))
			{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_SCHEMA"); }
			final var result = new PartialAcceptance(Long.parseLong(fields[1]), Integer.parseInt(fields[2]),
				fields[3], fields[4], fields[5], fields[6], fields[7], fields[8]);
			if (!text.equals(result.encode())) { throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_ENCODING"); }
			return result;
		}
	}

	record SuccessorPreparation(String predecessor, String previousPreparation, String trainer, String engine, String stock, String delta)
	{
		String encode()
		{
			return CombatTrainingCourseLedger.seal(String.join("\t", SUCCESSOR_PREPARATION_SCHEMA, predecessor, previousPreparation,
				trainer, engine, stock, delta) + "\n");
		}

		static SuccessorPreparation parse(String text) throws IOException
		{
			final var columns = CombatTrainingCourseLedger.checked(text).split("\t", -1);
			if (columns.length != 7 || !columns[0].equals(SUCCESSOR_PREPARATION_SCHEMA) || !columns[6].endsWith("\n"))
			{ throw new IOException("ACADEMY_071_PREPARATION_SCHEMA"); }
			columns[6] = columns[6].substring(0, columns[6].length() - 1);
			for (int i = 1; i < columns.length; i++)
			{ if (!hash(columns[i])) { throw new IOException("ACADEMY_071_PREPARATION_PIN"); } }
			return new SuccessorPreparation(columns[1], columns[2], columns[3], columns[4], columns[5], columns[6]);
		}
	}
	record Trial(String state, boolean attempted, boolean measured, String proof, AcademyContinuation.State active)
	{
		boolean exact() { return state.equals(AcademyStockDebit071.EXACT); }
		boolean mpReused() { return state.equals(AcademyAdaptivePlanner.MP_REUSED); }
		boolean calibratedHit() { return state.equals(AcademyHitFamilyFit072.STATE); }
		boolean settlementValue() { return state.equals(AcademyStockDebit071.SETTLEMENT_VALUE); }
		boolean resolved() { return state.equals("DIRECT") || state.equals("TRANSFER") || state.equals("NEUTRAL") || exact() || mpReused(); }
		boolean open() { return state.equals("OPEN"); }
		boolean negative() { return state.equals("BLIND_REJECTED") || state.equals("PREVIOUS_REJECTED"); }
	}
	record Target(List<String> drivers, Map<String, Recipe> fixtures) { }
	record CandidateSlice(Target target, Map<String, Trial> trials, String catalogue) { }
	record Slot(String catalogue, String head, long[] counts)
	{
		String encode(int width) { return catalogue + "\t" + head + "\t" + metrics(counts.length == width ? counts : Arrays.copyOf(counts, width)); }
	}
	record Index(long last, String terminal, String baseline, String source, List<Slot> slots)
	{
		Index withProof(String proof) { return new Index(last, proof, baseline, source, slots); }

		String encode()
		{
			final boolean extended = slots.stream().anyMatch(slot -> slot.counts().length > LEGACY_METRICS);
			final int width = extended ? METRICS.length : LEGACY_METRICS;
			final var text = new StringBuilder(extended ? INDEX_EXACT : INDEX).append('\t').append(last).append('\t').append(terminal)
				.append('\t').append(baseline).append('\t').append(source).append('\n');
			for (Slot slot : slots) { text.append(slot.encode(width)).append('\n'); }
			return text.toString();
		}

		int next()
		{
			return next(shard -> true);
		}

		int next(IntPredicate admits)
		{
			if (slots.isEmpty()) { return -1; }
			final int start = Math.floorMod(last, slots.size());
			int explore = -1, validate = -1;
			double leastWork = Double.POSITIVE_INFINITY;
			long mostBlind = 0, mostQualification = 0;
			for (int offset = 0; offset < slots.size(); offset++)
			{
				final int i = (start + offset) % slots.size();
				final long[] counts = slots.get(i).counts();
				if (counts[OPEN] == 0 || !admits.test(i)) { continue; }
				final double work = (double) counts[JOBS] / counts[0];
				if (work < leastWork)
				{
					leastWork = work;
					explore = i;
				}
				if (counts[BLIND] > mostBlind || counts[BLIND] == mostBlind && counts[QUALIFICATION] > mostQualification)
				{
					mostBlind = counts[BLIND];
					mostQualification = counts[QUALIFICATION];
					validate = i;
				}
			}
			// A periodic exploration segment keeps other curriculum areas reachable while pending validations finish.
			return last % EXPLORATION_INTERVAL == 0 || validate < 0 ? explore : validate;
		}

		int legacyNext()
		{
			for (int i = 0; i < slots.size(); i++)
			{
				if (slots.get(i).counts()[OPEN] > 0) { return i; }
			}
			return -1;
		}
	}

	static boolean authorizedRoot(Path root)
	{
		return root.equals(Path.of("D:\\Temp", "Codex", "PhantomWorld", TASK, "run070"));
	}

	static boolean segmentName(String name) { return name.matches("seg(?:[0-9]{6}|[1-9][0-9]{6,17})") && !name.equals("seg000000"); }

	private static long number(String name) { return Long.parseLong(name.substring(3)); }

	private static String pin(Path file) throws IOException
	{
		return org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(file));
	}

	private static boolean hash(String value) { return value.matches("[0-9a-f]{64}"); }

	static Path pinnedTrainer(Path versions, String trainer) throws IOException
	{
		if (!hash(trainer)) { throw new IOException("ACADEMY_RELEASE_BINARY_PIN"); }
		final Path jar = AcademyCampaign.plain(versions.resolve(trainer).resolve("PhantomCombatTrainer.jar"));
		if (!pin(jar).equals(trainer)) { throw new IOException("ACADEMY_RELEASE_BINARY_PIN"); }
		return jar;
	}

	static Path course(Path root) throws IOException
	{
		final String segment = System.getProperty("phantom.academy.campaign", "");
		if (!segmentName(segment)) { throw new IOException("ACADEMY_070_SEGMENT_NAME"); }
		return academy(root).resolve("courses").resolve("070-" + segment);
	}

	private static Path academy(Path root) throws IOException
	{
		if (!authorizedRoot(root)) { throw new IOException("ACADEMY_070_ROOT"); }
		final var marker = read(root.resolve(".codex-owned.json"), 4096);
		final var module = AcademyCampaign.plain(Path.of(AcademyCourseStorage.markerValue(marker, "module_root").replace("\\\\", "\\")));
		if (!module.equals(Path.of("D:\\Codex", "repos", "L2J-phantom-world", "L2J_Mobius_CT_2.6_HighFive"))
			|| !Files.isDirectory(AcademyCampaign.plain(module.getParent().resolve(".git")), NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_070_MODULE"); }
		return AcademyCampaign.plain(module.resolve(Path.of("dist", "learned", "combat-academy")));
	}

	static Path programme(Path root) throws IOException
	{
		final Path program = AcademyCampaign.plain(academy(root).resolve(Path.of("programs", NAME)));
		final String owner = read(program.resolve(".codex-owned.json"), 4096);
		AcademyCourseStorage.checkMarker(owner, "project", "PhantomWorld");
		AcademyCourseStorage.checkMarker(owner, "task", TASK);
		AcademyCourseStorage.checkMarker(owner, "run", NAME);
		AcademyCourseStorage.checkMarker(owner, "absolute_root", program.toString().replace("\\", "\\\\"));
		AcademyCourseStorage.checkMarker(owner, "worker_root", root.toString().replace("\\", "\\\\"));
		return program;
	}

	private static Path directory(Path root, String name) throws IOException
	{
		final Path dir = root.resolve(name);
		if (Files.notExists(dir, NOFOLLOW_LINKS)) { Files.createDirectory(dir); }
		return AcademyCampaign.plain(dir);
	}

	private static void seal(Path file, String body, int max) throws IOException
	{ AcademyCourseStorage.seal(file, CombatTrainingCourseLedger.seal(body), max); }

	private static String checked(Path file, int max) throws IOException
	{ return CombatTrainingCourseLedger.checked(read(AcademyCampaign.plain(file), max)); }

	private static Index index(Path program) throws IOException
	{
		return decodeIndex(checked(program.resolve("index.tsv"), INDEX_BYTES));
	}

	static Index decodeIndex(String text) throws IOException
	{
		final var lines = text.lines().toList();
		if (lines.isEmpty()) { throw new IOException("ACADEMY_070_INDEX"); }
		final var header = lines.getFirst().split("\t", -1);
		if (header.length != 5 || !header[0].equals(INDEX) && !header[0].equals(INDEX_EXACT) || !hash(header[2]) || !hash(header[4])
			|| !header[3].matches("-|[a-f0-9]{64}\\.academy") || lines.size() != 1 + (DRIVER_COUNT + WIDTH - 1) / WIDTH)
		{ throw new IOException("ACADEMY_070_INDEX"); }
		final int width = header[0].equals(INDEX) ? LEGACY_METRICS : METRICS.length;
		final List<Slot> slots = new ArrayList<>();
		for (String line : lines.subList(1, lines.size()))
		{
			final var fields = line.split("\t", 3);
			if (fields.length != 3) { throw new IOException("ACADEMY_070_INDEX_SLOT"); }
			final long[] stats = Arrays.stream(fields[2].split(",")).mapToLong(Long::parseLong).toArray();
			if (!hash(fields[0]) || !fields[1].matches("-|[a-f0-9]{64}") || stats.length != width
				|| Arrays.stream(stats).anyMatch(value -> value < 0)) { throw new IOException("ACADEMY_070_INDEX_SLOT"); }
			slots.add(new Slot(fields[0], fields[1], stats));
		}
		final var index = new Index(Long.parseLong(header[1]), header[2], header[3], header[4], slots);
		final long[] totals = totals(index);
		if (totals[0] != DRIVER_COUNT || totals[1] != HOLDOUT_COUNT || !index.encode().equals(text))
		{ throw new IOException("ACADEMY_070_INDEX_TOTAL"); }
		return index;
	}

	private static String metrics(long[] values)
	{ return Arrays.stream(values).mapToObj(Long::toString).collect(java.util.stream.Collectors.joining(",")); }

	private static long[] totals(Index index)
	{
		final long[] totals = new long[METRICS.length];
		for (Slot slot : index.slots())
		{
			for (int i = 0; i < slot.counts().length; i++) { totals[i] = Math.addExact(totals[i], slot.counts()[i]); }
		}
		return totals;
	}

	private static String targetBody(List<String> drivers, Map<String, Recipe> recipes)
	{
		final var fixtures = new TreeMap<String, Recipe>();
		final var text = new StringBuilder(SHARD).append('\n');
		for (String driver : drivers)
		{
			text.append("driver\t").append(driver).append('\n');
			final var objective = AcademyObjectivePlan.decode(driver);
			fixtures.put(objective.fixturePin(), recipes.get(objective.fixturePin()));
			if (!objective.blindFixturePin().isEmpty()) { fixtures.put(objective.blindFixturePin(), recipes.get(objective.blindFixturePin())); }
		}
		fixtures.forEach((key, recipe) -> text.append("fixture\t").append(key).append('\t').append(new Job(0, 0, 0, false, recipe).encode()).append('\n'));
		return text.toString();
	}

	private static Target target(Path program, Slot slot) throws IOException
	{
		final String body = shardBody(program, slot);
		final List<String> drivers = new ArrayList<>();
		final Map<String, Recipe> recipes = new TreeMap<>();
		for (String line : body.lines().skip(1).toList())
		{
			final String[] fields = line.split("\t", 3);
			if (fields[0].equals("driver")) { drivers.add(fields[1]); }
			else if (fields[0].equals("fixture"))
			{
				final var recipe = Job.decode(fields[2]).recipe();
				if (!Job.fixturePin(recipe).equals(fields[1]) || recipes.putIfAbsent(fields[1], recipe) != null)
				{ throw new IOException("ACADEMY_070_FIXTURE"); }
			}
			else { throw new IOException("ACADEMY_070_CATALOGUE_ROW"); }
		}
		return new Target(List.copyOf(drivers), recipes);
	}

	private static List<String> drivers(Path program, Slot slot) throws IOException
	{
		return driverRows(shardBody(program, slot));
	}

	private static String shardBody(Path program, Slot slot) throws IOException
	{
		final String body = checked(program.resolve("catalogue").resolve(slot.catalogue() + ".tsv"), CATALOGUE_BYTES);
		if (!digest(body).equals(slot.catalogue()) || !body.startsWith(SHARD + "\n")) { throw new IOException("ACADEMY_070_CATALOGUE"); }
		return body;
	}

	private static List<String> driverRows(String body)
	{
		return body.lines().filter(line -> line.startsWith("driver\t")).map(line -> line.substring(7)).toList();
	}

	@FunctionalInterface
	interface DriverVisitor { void visit(String id) throws IOException; }

	static void visitDrivers(Path directory, DriverVisitor visitor) throws IOException
	{
		final Path program = AcademyCampaign.plain(directory);
		for (Slot slot : index(program).slots())
		{
			final var ids = drivers(program, slot);
			if (ids.size() != slot.counts()[0]) { throw new IOException("ACADEMY_071_SHARD_COUNT"); }
			for (String id : ids) { visitor.visit(id); }
		}
	}

	@FunctionalInterface
	interface DriverRecipeVisitor { void visit(AcademyObjectivePlan.Objective objective, Recipe recipe) throws IOException; }

	record PlanBaseline(String index, long segment, long direct, long transfer, long neutral, long exact,
		long holdoutsVerified, long jobs, long fit, long qualification, long blind)
	{
		long closed() { return direct + transfer + neutral + exact; }
	}

	/** Original drivers with accepted native state, including unfinished descendants. */
	static Set<String> observedDriversAt(Path directory, String indexPin) throws IOException
	{
		return driversWithStateAt(directory, indexPin, trial -> true);
	}

	/** Exact accepted trial heads used for the continuation work inventory. */
	static Map<String, Trial> historicalTrialsAt(Path directory, String indexPin, Set<String> drivers) throws IOException
	{
		final Path program = AcademyCampaign.plain(directory);
		final var trials = new TreeMap<String, Trial>();
		for (var slot : pinnedIndex(program, indexPin).slots())
		{
			for (var entry : head(program, slot).entrySet())
			{
				if (drivers.contains(driver(entry.getKey())) && trials.putIfAbsent(entry.getKey(), entry.getValue()) != null)
				{ throw new IOException("ACADEMY_DUPLICATE_HISTORICAL_TRIAL"); }
			}
		}
		return Map.copyOf(trials);
	}

	record AcceptedDrivers(Set<String> measured, Set<String> closed) { }

	/** A refusal alone is no substitute for a discovered component or an accepted closure. */
	static AcceptedDrivers acceptedDriversAt(Path directory, String indexPin) throws IOException
	{
		final Path program = AcademyCampaign.plain(directory);
		final var snapshot = pinnedIndex(program, indexPin);
		final var measured = new HashSet<String>();
		final var closed = new HashSet<String>();
		for (var slot : snapshot.slots())
		{
			final var trials = head(program, slot);
			if (trials.isEmpty()) { continue; }
			final var children = childTrials(trials);
			trials.forEach((id, trial) -> { if (trial.measured()) { measured.add(driver(id)); } });
			for (String id : drivers(program, slot))
			{
				final int state = driverDisposition(trials.get(id), children.getOrDefault(id, List.of()));
				if (state != OPEN && state != DRIVER_GAP && !closed.add(id)) { throw new IOException("ACADEMY_072_DUPLICATE_CLOSURE"); }
			}
		}
		final var counts = totals(snapshot);
		if (closed.size() != counts[DIRECT] + counts[TRANSFER] + counts[NEUTRAL] + counts[EXACT_STOCK])
		{ throw new IOException("ACADEMY_072_ACCEPTED_DRIVER_CLOSURES"); }
		return new AcceptedDrivers(Set.copyOf(measured), Set.copyOf(closed));
	}

	private static Set<String> driversWithStateAt(Path directory, String indexPin, Predicate<Trial> included) throws IOException
	{
		final Path program = AcademyCampaign.plain(directory);
		final var observed = new HashSet<String>();
		for (var slot : pinnedIndex(program, indexPin).slots())
		{
			head(program, slot).forEach((id, trial) -> { if (included.test(trial)) { observed.add(driver(id)); } });
		}
		return Set.copyOf(observed);
	}

	private static Index pinnedIndex(Path program, String indexPin) throws IOException
	{
		final String raw = read(AcademyCampaign.plain(program.resolve("index.tsv")), INDEX_BYTES);
		if (!digest(raw).equals(indexPin)) { throw new IOException("ACADEMY_DISCOVERY_BASELINE_CHANGED"); }
		return decodeIndex(CombatTrainingCourseLedger.checked(raw));
	}

	/** Read only the requested primary fixtures. Independent holdouts never become diagnostic inputs. */
	static PlanBaseline visitDriverRecipes(Path directory, Predicate<AcademyObjectivePlan.Objective> needsRecipe, DriverRecipeVisitor visitor) throws IOException
	{
		final Path program = AcademyCampaign.plain(directory);
		final String raw = read(AcademyCampaign.plain(program.resolve("index.tsv")), INDEX_BYTES);
		final Index snapshot = decodeIndex(CombatTrainingCourseLedger.checked(raw));
		for (Slot slot : snapshot.slots())
		{
			final String body = shardBody(program, slot);
			final var objectives = driverRows(body).stream().map(AcademyObjectivePlan::decode).toList();
			if (objectives.size() != slot.counts()[0]) { throw new IOException("ACADEMY_071_SHARD_COUNT"); }
			final var wanted = new HashSet<String>();
			final var blind = new HashSet<String>();
			for (var objective : objectives)
			{
				if (!objective.blindFixturePin().isEmpty()) { blind.add(objective.blindFixturePin()); }
				else if (needsRecipe.test(objective)) { wanted.add(objective.fixturePin()); }
			}
			wanted.removeAll(blind);
			final var fixtures = new HashMap<String, Recipe>();
			if (!wanted.isEmpty())
			{
				for (String line : body.lines().skip(1).toList())
				{
					if (!line.startsWith("fixture\t")) { continue; }
					final var columns = line.split("\t", 3);
					if (columns.length != 3) { throw new IOException("ACADEMY_070_FIXTURE"); }
					if (!wanted.contains(columns[1])) { continue; }
					final Recipe recipe = Job.decode(columns[2]).recipe();
					if (!Job.fixturePin(recipe).equals(columns[1]) || recipe.holdout() || fixtures.putIfAbsent(columns[1], recipe) != null)
					{ throw new IOException("ACADEMY_070_FIXTURE"); }
				}
				if (fixtures.size() != wanted.size()) { throw new IOException("ACADEMY_070_FIXTURE_MISSING"); }
			}
			for (var objective : objectives)
			{
				final Recipe recipe = objective.blindFixturePin().isEmpty() && needsRecipe.test(objective) ? fixtures.get(objective.fixturePin()) : null;
				visitor.visit(objective, recipe);
			}
		}
		final long[] counts = totals(snapshot);
		return new PlanBaseline(digest(raw), snapshot.last(), counts[DIRECT], counts[TRANSFER], counts[NEUTRAL], counts[EXACT_STOCK],
			counts[16], counts[JOBS], counts[21], counts[22], counts[23]);
	}

	private record WarmRank(int skill, int rank) { }

	private static void inspectWarmScope(Path program) throws IOException
	{
		final var ranks = new HashMap<WarmRank, String>();
		final var candidates = new TreeMap<String, Integer>();
		final var candidateRanks = new HashSet<WarmRank>();
		final var holdouts = new HashSet<String>();
		final var skills = org.l2jmobius.gameserver.data.xml.SkillData.getInstance();
		int drivers = 0, plain = 0, current = 0, currentInCandidates = 0;
		for (Slot slot : index(program).slots())
		{
			final var catalogue = target(program, slot);
			if (catalogue.drivers().size() != slot.counts()[0]) { throw new IOException("ACADEMY_071_SHARD_COUNT"); }
			for (String id : catalogue.drivers())
			{
				drivers++;
				final var objective = AcademyObjectivePlan.decode(id);
				if (!objective.blindFixturePin().isEmpty()) { holdouts.add(objective.blindFixturePin()); continue; }
				if (!AcademyWarmWorker.localObjective(objective)) { continue; }
				final var recipe = catalogue.fixtures().get(objective.fixturePin());
				if (recipe == null || !objective.matchesFixture(recipe) || !AcademyWarmWorker.plainRecipe(recipe)) { continue; }
				plain++;
				final boolean existing = AcademyWarmWorker.eligibleObjective(objective);
				if (existing) { current++; }
				final var rank = new WarmRank(objective.first(), objective.firstRank());
				final String handler = ranks.computeIfAbsent(rank, key -> AcademyWarmWorker.localHandler(skills.getExactSkill(key.skill(), key.rank())));
				if (handler.isEmpty()) { continue; }
				if (existing) { currentInCandidates++; }
				candidateRanks.add(rank);
				candidates.merge(handler, 1, Integer::sum);
			}
		}
		if (drivers != DRIVER_COUNT || holdouts.size() != HOLDOUT_COUNT) { throw new IOException("ACADEMY_071_WARM_SCOPE_COUNTS"); }
		final int candidateDrivers = candidates.values().stream().mapToInt(Integer::intValue).sum();
		System.out.printf("ACADEMY_071_WARM_SCOPE drivers=%d holdoutsExcluded=%d plainSingleRank=%d current=%d candidates=%d candidateRanks=%d overlap=%d runtimeAdmission=UNCHANGED%n",
			drivers, holdouts.size(), plain, current, candidateDrivers, candidateRanks.size(), currentInCandidates);
		candidates.forEach((handler, count) -> System.out.printf("ACADEMY_071_WARM_SCOPE_HANDLER handler=%s drivers=%d%n", handler, count));
	}

	static String driver(String id)
	{
		final int selector = id.indexOf('~');
		return selector < 0 ? id : "n-1" + id.substring(id.indexOf('_'), selector);
	}

	private static String headBody(Map<String, Trial> trials)
	{
		final var out = new StringBuilder("ACADEMY_070_HEAD/1\n");
		new TreeMap<>(trials).forEach((id, trial) ->
		{
			out.append(id).append('\t').append(trial.state()).append('\t').append(trial.attempted()).append('\t')
				.append(trial.measured()).append('\t').append(trial.proof());
			if (trial.active() != null)
			{
				final var s = trial.active();
				out.append('\t').append(s.parent()).append('\t').append(s.binding()).append('\t').append(s.baseline())
					.append('\t').append(AcademyContinuation.field(s.data()));
			}
			out.append('\n');
		});
		return out.toString();
	}

	private static Map<String, Trial> head(Path program, Slot slot) throws IOException
	{
		final Map<String, Trial> trials = new TreeMap<>();
		if (slot.head().equals("-")) { return trials; }
		final String text = checked(program.resolve("heads").resolve(slot.head() + ".tsv"), HEAD_BYTES);
		if (!digest(text).equals(slot.head()) || !text.startsWith("ACADEMY_070_HEAD/1\n")) { throw new IOException("ACADEMY_070_HEAD"); }
		for (String row : text.lines().skip(1).toList())
		{
			final var f = row.split("\t", -1);
			if (f.length != 5 && f.length != 9 || !f[4].matches("-|[a-f0-9]{64}")) { throw new IOException("ACADEMY_070_HEAD_ROW"); }
			final var active = f.length == 5 ? null : new AcademyContinuation.State(f[5], f[6], AcademyContinuation.unfield(f[8]), f[7]);
			if (active != null && (active.terminal() || !active.pin().equals(f[4]) || !f[1].equals("OPEN")))
			{ throw new IOException("ACADEMY_070_ACTIVE_STATE"); }
			if (trials.put(f[0], new Trial(f[1], Boolean.parseBoolean(f[2]), Boolean.parseBoolean(f[3]), f[4], active)) != null)
			{ throw new IOException("ACADEMY_070_DUPLICATE_TRIAL"); }
		}
		if (!headBody(trials).equals(text)) { throw new IOException("ACADEMY_070_HEAD_ENCODING"); }
		return trials;
	}

	private static boolean discovery(String id) { return id.startsWith("n-1_") && id.indexOf('~') < 0; }

	private static Set<String> touched(Map<String, AcademyContinuation.State> states, Map<String, Integer> coverage)
	{
		final Set<String> ids = new TreeSet<>(states.keySet());
		coverage.keySet().forEach(key ->
		{
			if (key.startsWith("hypothesis/") || key.startsWith("discovered/")) { ids.add(key.substring(11)); }
		});
		return ids;
	}

	static Trial mergeTrial(Trial prior, String id, AcademyContinuation.State state, Map<String, Integer> coverage,
		Set<String> accepted) throws IOException
	{
		boolean attempted = (prior != null && prior.attempted()) || coverage.containsKey("hypothesis/" + id);
		boolean measured = (prior != null && prior.measured()) || coverage.containsKey("measured/" + id);
		if (state == null)
		{
			return prior == null ? new Trial("OPEN", attempted, measured, "-", null)
				: new Trial(prior.state(), attempted, measured, prior.proof(), prior.active());
		}
		if (!state.parent().equals(prior == null ? "-" : prior.proof()) || prior != null && prior.active() != null
			&& !prior.active().binding().equals(state.binding()) || prior != null && !prior.open())
		{ throw new IOException("ACADEMY_070_CONTINUATION_PARENT " + id); }
		final var header = state.data().lines().findFirst().orElseThrow().split("\t", -1);
		if (header.length != 12 || !state.hasBaseline()) { throw new IOException("ACADEMY_070_CONTINUATION_STATE"); }
		measured |= Integer.parseInt(header[8]) > 0 || header[1].equals("DISCOVERY_SAMPLED");
		attempted |= Integer.parseInt(header[7]) > 0;
		if (!state.terminal()) { return new Trial("OPEN", attempted, measured, state.pin(), state); }
		String verdict = header[1];
		if (verdict.equals(AcademyStockDebit071.EXACT) || verdict.equals(AcademyAdaptivePlanner.MP_REUSED)
			|| verdict.equals(AcademyHitFamilyFit072.STATE) || verdict.equals(AcademyStockDebit071.SETTLEMENT_VALUE))
		{ requireStockState(id, state, header, accepted); }
		if (verdict.equals("BLIND_VERIFIED"))
		{
			if (!accepted.contains(id)) { verdict = "CONFLICT"; }
			else if (!header[4].isEmpty() || !AcademyObjectivePlan.decode(id).blindFixturePin().isEmpty()) { verdict = "TRANSFER"; }
			else if (state.phase() == AcademyObjectivePlan.Phase.BLIND_EFFECT && !AcademyObjectivePlan.decode(id).component()
				&& Double.valueOf(header[5]) == 1d && !AcademyKnowledge.probabilityFeature(AcademyContinuation.unfield(header[2])))
			{ verdict = "NEUTRAL"; }
			else { verdict = "DIRECT"; }
		}
		return new Trial(verdict, attempted, measured, state.pin(), null);
	}

	private static void requireStockState(String id, AcademyContinuation.State state, String[] header, Set<String> accepted) throws IOException
	{
		final var objective = AcademyObjectivePlan.decode(id);
		final String feature = AcademyContinuation.unfield(header[2]);
		final String suffix = feature.substring(feature.indexOf('!') + 1);
		final List<String> proof = state.data().lines().toList();
		final double amount = Double.parseDouble(header[5]);
		final boolean debit = suffix.matches("-1:INTRINSIC:Cast:DEBIT:ITEM_COST_[1-9][0-9]*:OWNER") && amount < 0;
		final boolean clock = suffix.equals(AcademyStockDebit071.CLOCK_COMPONENT)
			&& objective.itemId() == 0 && objective.first() > 0 && amount > 10 && amount <= Integer.MAX_VALUE;
		final boolean souls = suffix.equals(AcademyStockDebit071.SOUL_COMPONENT) && objective.itemId() == 0
			&& objective.first() > 0 && amount < 0 && amount >= -Integer.MAX_VALUE;
		final boolean projectile = AcademyStockDebit071.projectileState(objective, suffix, amount);
		final boolean passive = AcademyPassiveExact072.state(objective, suffix, amount);
		final boolean equipment = AcademyStockEquipment072.state(objective, suffix, amount);
		final boolean buff = AcademyActiveStat072.state(objective, suffix, amount);
		final boolean continuousGate = AcademyContinuousGate072.state(objective, suffix, amount);
		final boolean reused = header[1].equals(AcademyAdaptivePlanner.MP_REUSED);
		final boolean calibratedHit = header[1].equals(AcademyHitFamilyFit072.STATE);
		final boolean settlementValue = header[1].equals(AcademyStockDebit071.SETTLEMENT_VALUE);
		final String componentPrefix = "COMPONENT\t";
		final boolean mp = suffix.equals(AcademyKnowledge.MP_DEBIT) && objective.itemId() == 0 && objective.first() > 0
			&& amount < 0
			&& !feature.contains("@PVP:") && !feature.contains("@ITEM:") && !feature.contains("@LINK:");
		final boolean ownerMp = mp && !objective.fixturePin().isEmpty() && !feature.contains("@NPC_CAST:")
			&& amount >= -Integer.MAX_VALUE;
		final boolean ownerMpResidual = feature.startsWith(componentPrefix)
			&& AcademyOwnerMp072.residualState(objective, feature.substring(componentPrefix.length()), amount);
		if (!state.parent().equals(AcademyContinuation.EMPTY) || state.phase() != AcademyObjectivePlan.Phase.FIT || accepted.contains(id)
			|| !objective.component() || !objective.single() || !objective.linkedSource().isEmpty() || !objective.blindFixturePin().isEmpty()
			|| !Double.isFinite(amount) || (reused ? !mp || state.baseline().equals(AcademyContinuation.EMPTY)
				: calibratedHit ? !AcademyHitFamilyFit072.state(objective, suffix, amount)
				: settlementValue ? !feature.startsWith(componentPrefix)
					|| !AcademyStockDebit071.settlementState(objective, feature.substring(componentPrefix.length()), amount)
				: !(passive || equipment || buff || continuousGate || ownerMpResidual
					|| Math.floor(amount) == amount && (debit || clock || souls || projectile || ownerMp)))
			|| !header[3].isEmpty() || !header[4].isEmpty() || !header[6].equals("1") || !header[7].equals("1") || !header[8].equals("1")
			|| !feature.startsWith("COMPONENT\t") || !AcademyKnowledge.validComponent(feature.substring("COMPONENT\t".length()))
			|| !objective.selector().equals(AcademyObjectivePlan.componentSelector(suffix)) || proof.size() != 3
			|| !proof.get(1).matches("block\t-?[0-9]{1,19}\tFIT/[a-f0-9]{64}/[0-9]{1,5}/[a-f0-9]{64}/" + digest(feature))
			|| !(reused ? proof.get(2).startsWith("stock-mp-reused\t")
				&& AcademyAdaptivePlanner.validMpReuseProof(proof.get(2).substring("stock-mp-reused\t".length()))
				: calibratedHit ? proof.get(2).startsWith("stock-hit-family\t")
					&& AcademyHitFamilyFit072.validProof(proof.get(2).substring("stock-hit-family\t".length()), feature)
				: proof.get(2).matches("stock-exact\t[a-f0-9]{64}")))
		{ throw new IOException(reused ? "ACADEMY_072_STOCK_MP_STATE " + id : "ACADEMY_071_STOCK_EXACT_STATE " + id); }
	}

	static void verifyQualifiedMpReuse(String id, AcademyContinuation.State state, AcademyKnowledge knowledge) throws IOException
	{
		final var lines = state.data().lines().toList();
		final var header = lines.getFirst().split("\t", -1);
		final String proof = lines.get(2).substring("stock-mp-reused\t".length());
		final String component = AcademyContinuation.unfield(header[2]).substring("COMPONENT\t".length());
		final double stock = Double.parseDouble(proof.substring(0, proof.indexOf('\t')));
		if (!proof.equals(AcademyAdaptivePlanner.qualifiedMpProof(knowledge, state.baseline(), AcademyObjectivePlan.decode(id),
			component, Double.parseDouble(header[5]), stock)))
		{ throw new IOException("ACADEMY_072_STOCK_MP_BASELINE_PROOF " + id); }
	}

	private static Map<String, List<Trial>> childTrials(Map<String, Trial> trials)
	{
		final var children = new HashMap<String, List<Trial>>();
		trials.forEach((id, trial) ->
		{
			final String driver = driver(id);
			if (!id.equals(driver)) { children.computeIfAbsent(driver, unused -> new ArrayList<>()).add(trial); }
		});
		return children;
	}

	private static int driverDisposition(Trial parent, List<Trial> products)
	{
		if (parent == null || parent.open() || products.stream().anyMatch(Trial::open)) { return OPEN; }
		if (parent.state().equals("DISCOVERY_SAMPLED") && !products.isEmpty() && products.stream().allMatch(Trial::resolved))
		{
			return products.stream().allMatch(Trial::exact) ? EXACT_STOCK
				: products.stream().anyMatch(t -> t.state().equals("TRANSFER") || t.mpReused()) ? TRANSFER : DIRECT;
		}
		if (parent.resolved())
		{ return parent.state().equals("TRANSFER") || parent.mpReused() ? TRANSFER : parent.state().equals("NEUTRAL") ? NEUTRAL : DIRECT; }
		return DRIVER_GAP;
	}

	static long[] counts(List<String> drivers, Map<String, Trial> trials, long[] previous)
	{
		final long[] values = new long[METRICS.length];
		System.arraycopy(previous, JOBS, values, JOBS, LEGACY_METRICS - JOBS);
		values[0] = drivers.size();
		final var children = childTrials(trials);
		trials.forEach((id, trial) ->
		{
			if (discovery(id)) { return; }
			values[8]++;
			if (trial.exact()) { values[EXACT_PRODUCTS]++; }
			else if (trial.mpReused() || trial.calibratedHit() || trial.settlementValue()) { return; }
			else if (trial.resolved()) { values[12]++; }
			else if (trial.negative()) { values[13]++; }
			if (trial.open())
			{
				final var phase = trial.active() == null ? AcademyObjectivePlan.Phase.FIT : trial.active().phase();
				values[phase.blind() ? BLIND : phase == AcademyObjectivePlan.Phase.QUALIFICATION ? QUALIFICATION : 9]++;
			}
			else if (!trial.resolved()) { values[14]++; }
		});
		for (String id : drivers)
		{
			final var parent = trials.get(id);
			final var products = children.getOrDefault(id, List.of());
			final boolean holdout = !AcademyObjectivePlan.decode(id).blindFixturePin().isEmpty();
			if (holdout) { values[1]++; }
			if (parent == null)
			{
				values[OPEN]++;
				continue;
			}
			if (parent.attempted() || products.stream().anyMatch(Trial::attempted)) { values[2]++; }
			if (parent.measured() || products.stream().anyMatch(Trial::measured)) { values[3]++; }
			final int disposition = driverDisposition(parent, products);
			values[disposition]++;
			if (holdout && disposition != OPEN && parent.resolved()) { values[16]++; }
		}
		return values;
	}

	private static String saveHead(Path program, Map<String, Trial> trials) throws IOException
	{
		if (trials.isEmpty()) { return "-"; }
		final String body = headBody(trials);
		final String hash = digest(body);
		seal(directory(program, "heads").resolve(hash + ".tsv"), body, HEAD_BYTES);
		return hash;
	}

	private static void displayIndex(Path program, Index index) throws IOException
	{
		displayIndex(program, index, null);
	}

	private static void displayIndex(Path program, Index index, AcademyInitialNativeLane072.Prepared initial) throws IOException
	{
		final int next = initial == null ? index.next() : nextNativeLane(program, index, initial);
		final long[] counts = totals(index);
		final var baseline = AcademyBaseline070.summary(program.resolve("baselines"), index.baseline(), BASELINE_SCOPE, STOCK);
		final var display = new StringBuilder("lastSegment\t").append(index.last()).append("\nverifiedProof\t")
			.append(index.terminal()).append("\nnextShard\t").append(next).append('\n');
		final boolean group = initial != null && initial.group() != null;
		display.append("disposition\t").append(next >= 0 ? "READY_SEGMENT" : group ? "GROUP_PASS_EXHAUSTED" : initial != null ? "INITIAL_RESERVATIONS_EXHAUSTED"
			: counts[DIRECT] + counts[TRANSFER] + counts[NEUTRAL] + counts[EXACT_STOCK] == DRIVER_COUNT && counts[16] == HOLDOUT_COUNT
				&& counts[14] == 0 && baseline.conflicts() == 0 ? "FULL" : "BLOCKED_REQUIRED_GAP").append('\n');
		if (group)
		{
			long done = 0, jobs = 0;
			for (int shard : initial.shards().keySet())
			{
				final long[] stats = index.slots().get(shard).counts();
				done += stats[0] - stats[OPEN];
				jobs += stats[JOBS];
			}
			display.append("groupTotal\t").append(initial.group().targets().size()).append("\ngroupDone\t").append(done)
				.append("\ngroupJobs\t").append(jobs).append('\n');
		}
		display.append("baselineRows\t").append(baseline.rows()).append("\nbaselineConflicts\t").append(baseline.conflicts()).append('\n');
		for (int i = 0; i < counts.length; i++) { display.append(METRICS[i]).append('\t').append(counts[i]).append('\n'); }
		AcademyCourseStorage.atomicWrite(program.resolve("progress.tsv"), display.toString(), 8192, true);
	}

	static boolean switchIndex(Path path, Index before, Index after) throws IOException
	{
		final Path lock = path.resolveSibling("index-write.lock");
		try (var channel = java.nio.channels.FileChannel.open(lock, java.nio.file.StandardOpenOption.CREATE,
			java.nio.file.StandardOpenOption.WRITE, NOFOLLOW_LINKS); var lease = channel.tryLock())
		{
			if (lease == null) { throw new IOException("ACADEMY_070_INDEX_BUSY"); }
			final String current = checked(path, INDEX_BYTES);
			final Path program = path.getParent();
			final boolean track = AcademyIndexLineage.enabled(program) || !Files.notExists(program.resolve(RELEASE_PENDING), NOFOLLOW_LINKS);
			if (current.equals(after.encode()))
			{
				if (track) { AcademyIndexLineage.requireExisting(program, before, after); }
				return false;
			}
			if (!current.equals(before.encode()) || after.last() != before.last() + 1 || !before.source().equals(after.source()))
			{ throw new IOException("ACADEMY_070_INDEX_PREDECESSOR"); }
			if (track) { AcademyIndexLineage.retain(program, before, after); }
			AcademyCourseStorage.atomicWrite(path, CombatTrainingCourseLedger.seal(after.encode()), INDEX_BYTES, true);
			return true;
		}
	}

	private static void metrics(long[] stats, Map<String, Integer> coverage, int jobs, long actions, long useful)
	{
		stats[JOBS] += jobs;
		stats[JOBS + 1] += actions;
		stats[JOBS + 2] += coverage.getOrDefault("components/settled", 0);
		stats[USEFUL] += useful;
		stats[21] += coverage.getOrDefault("partition/FIT", 0);
		stats[22] += coverage.getOrDefault("partition/QUALIFICATION", 0);
		coverage.forEach((key, value) ->
		{
			if (key.startsWith("partition/BLIND_") || key.startsWith("partition/PREVIOUS_")) { stats[23] += value; }
		});
	}

	static void compareTrainers(Path original, Path current) throws IOException
	{
		compareArchives(original, current, entry -> classIn(entry, COMBAT_PACKAGE, DELTA_CLASSES), false);
	}

	static List<String> compareSuccessor(Path original, Path current) throws IOException
	{
		return compareArchives(original, current, entry -> classIn(entry, COMBAT_PACKAGE, SUCCESSOR_CLASSES)
			|| classIn(entry, PLAYER_PACKAGE, SUCCESSOR_ACTOR_CLASSES), true);
	}

	static List<String> compareApprovedEntries(Path original, Path current, Set<String> approved) throws IOException
	{
		final List<String> changes = compareArchives(original, current,
			entry -> entry.endsWith(".class") && (entry.startsWith(COMBAT_PACKAGE) || entry.startsWith(PLAYER_PACKAGE)) && approved.contains(entry), true);
		if (changes.isEmpty() || !Set.copyOf(changes).equals(approved)) { throw new IOException("ACADEMY_SUCCESSOR_DELTA_MISMATCH"); }
		return changes;
	}

	/** Inventory for review only. Never feed this result into the approval reader. */
	static List<String> releaseInventory(Path original, Path current) throws IOException
	{
		return compareArchives(original, current,
			entry -> entry.endsWith(".class") && (entry.startsWith(COMBAT_PACKAGE) || entry.startsWith(PLAYER_PACKAGE)), true);
	}

	private static boolean classIn(String entry, String prefix, Set<String> classes)
	{
		if (!entry.startsWith(prefix) || !entry.endsWith(".class")) { return false; }
		final String simple = entry.substring(prefix.length(), entry.length() - 6);
		return simple.indexOf('/') < 0 && classes.contains(simple.split("\\$", 2)[0]);
	}

	private static List<String> compareArchives(Path original, Path current, Predicate<String> allowed, boolean fixedManifest) throws IOException
	{
		final List<String> changed = new ArrayList<>();
		try (var before = new JarFile(original.toFile()); var after = new JarFile(current.toFile()))
		{
			final var entries = new TreeSet<String>();
			for (var jar : List.of(before, after))
			{
				final var unique = new HashSet<String>();
				for (var item : java.util.Collections.list(jar.entries()))
				{
					if (!unique.add(item.getName())) { throw new IOException("ACADEMY_070_DUPLICATE_CLASS " + item.getName()); }
					if (!item.isDirectory()) { entries.add(item.getName()); }
				}
			}
			for (String entry : entries)
			{
				if (!fixedManifest && entry.equals("META-INF/MANIFEST.MF")) { continue; }
				final var oldEntry = before.getJarEntry(entry);
				final var newEntry = after.getJarEntry(entry);
				if (newEntry == null) { throw new IOException("ACADEMY_070_MEASUREMENT_CLASS " + entry); }
				if (oldEntry != null)
				{
					try (var left = before.getInputStream(oldEntry); var right = after.getInputStream(newEntry))
					{
						if (Arrays.equals(left.readAllBytes(), right.readAllBytes())) { continue; }
					}
				}
				if (!allowed.test(entry)) { throw new IOException("ACADEMY_070_MEASUREMENT_CHANGED " + entry); }
				changed.add(entry);
			}
		}
		return List.copyOf(changed);
	}

	private static SuccessorPreparation inspectSuccessor(Path original, Path program, Path stage) throws IOException
	{
		final Path candidate = PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class);
		final Path previous = AcademyCampaign.plain(original.resolve(Path.of("versions", PREDECESSOR_070_TRAINER, "PhantomCombatTrainer.jar")));
		final String prepared = read(original.resolve("academy-prepared.json"), 65536);
		final String preparation = AcademyCourseStorage.preparedPin(original);
		final Path stock = AcademyCampaign.plain(original.resolve(Path.of("L2J_Mobius_CT_2.6_HighFive", "dist", "game")));
		if (!stage.getParent().endsWith(AcademyWarmWorker.TASK) || !candidate.equals(stage.resolve("PhantomCombatTrainer.jar"))
			|| !AcademyCourseStorage.markerValue(prepared, "trainer").equals(PREDECESSOR_070_TRAINER) || !pin(previous).equals(PREDECESSOR_070_TRAINER)
			|| !read(original.resolve("prepare.ok"), 128).strip().equals(preparation)
			|| !AcademyKnowledge.enginePin().equals(ENGINE) || !AcademyKnowledge.stockPin(stock, true).equals(STOCK))
		{ throw new IOException("ACADEMY_071_SUCCESSOR_INPUTS"); }
		final String candidatePin = pin(candidate);
		final List<String> delta = compareSuccessor(previous, candidate);
		if (delta.isEmpty()) { throw new IOException("ACADEMY_071_SUCCESSOR_EMPTY_DELTA"); }
		final Index index = index(program);
		final var source = AcademyRepository.verifiedMember(academy(original), "069-course069a");
		if (!source.pin().equals(index.source()) || !source.contribution().manifest().equals(OLD_MANIFEST)
			|| !source.contribution().compatibility().equals(AcademyRepository.compatibility(ENGINE, STOCK, OLD_TRAINER))
			|| !source.raw().equals(read(program.resolve("source069/member.tsv"), HEAD_BYTES))
			|| !source.fit().equals(read(program.resolve("source069/member.fit"), AcademyFitHistory.LIMIT)))
		{ throw new IOException("ACADEMY_071_SUCCESSOR_SOURCE"); }
		final Path bank = program.resolve("baselines");
		final var cumulative = AcademyBaseline070.summary(bank, index.baseline(), BASELINE_SCOPE, STOCK);
		final var expected = new TreeMap<>(acceptedContinuation(original, program, index, source));
		final int retained = expected.size();
		final var stages = new int[3];
		final var generations = new TreeSet<String>();
		for (Slot slot : index.slots())
		{
			for (var entry : head(program, slot).entrySet())
			{
				final Trial trial = entry.getValue();
				final var previousState = expected.remove(entry.getKey());
				if (previousState != null && (!trial.proof().equals(previousState.pin())
					|| !previousState.terminal() && !previousState.equals(trial.active())))
				{ throw new IOException("ACADEMY_071_SUCCESSOR_STATE_CHANGED " + entry.getKey()); }
				final var active = trial.active();
				if (active == null) { continue; }
				if (!active.hasBaseline()) { throw new IOException("ACADEMY_071_SUCCESSOR_UNKNOWN_BASELINE"); }
				if (!active.baseline().equals(AcademyContinuation.EMPTY)) { generations.add(active.baseline()); }
				final var phase = active.phase();
				stages[phase.blind() ? 2 : phase == AcademyObjectivePlan.Phase.QUALIFICATION ? 1 : 0]++;
			}
		}
		if (!expected.isEmpty()) { throw new IOException("ACADEMY_071_SUCCESSOR_STATE_MISSING " + expected.firstKey()); }
		for (String generation : generations)
		{
			final Path frozen = AcademyCampaign.plain(bank.resolve(generation));
			if (!generation.equals(pin(frozen) + ".academy")) { throw new IOException("ACADEMY_071_SUCCESSOR_FROZEN_PIN"); }
			AcademyKnowledge.load(frozen, STOCK);
		}
		if (!index.encode().equals(index(program).encode()) || !preparation.equals(AcademyCourseStorage.preparedPin(original))
			|| !candidatePin.equals(pin(candidate)) || !PREDECESSOR_070_TRAINER.equals(pin(previous)))
		{ throw new IOException("ACADEMY_071_SUCCESSOR_SNAPSHOT_CHANGED"); }
		final String deltaPin = digest(String.join("\n", delta) + "\n");
		System.out.printf("ACADEMY_071_SUCCESSOR_COMPATIBLE predecessor=%s candidate=%s engine=%s stock=%s segment=%d index=%s terminal=%s source069=%s baseline=%s rows=%d jobs=%d retained=%d fit=%d qual=%d blind=%d generations=%d changes=%d delta=%s%n",
			PREDECESSOR_070_TRAINER, candidatePin, ENGINE, STOCK, index.last(), digest(index.encode()), index.terminal(), index.source(), index.baseline(),
			cumulative.rows(), totals(index)[JOBS], retained, stages[0], stages[1], stages[2], generations.size(), delta.size(), deltaPin);
		return new SuccessorPreparation(PREDECESSOR_070_TRAINER, preparation, candidatePin, ENGINE, STOCK, deltaPin);
	}

	private static Map<String, AcademyContinuation.State> acceptedContinuation(Path original, Path program, Index index,
		AcademyRepository.VerifiedMember source) throws IOException
	{
		if (index.last() == 0)
		{
			if (!index.terminal().equals(source.contribution().terminal())) { throw new IOException("ACADEMY_071_SUCCESSOR_SOURCE_TERMINAL"); }
			return source.archive().states();
		}
		final String name = String.format(java.util.Locale.ROOT, "070-seg%06d", index.last());
		final Path course = AcademyCampaign.plain(academy(original).resolve("courses").resolve(name));
		final String text = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final Manifest manifest = Manifest.parse(text);
		final Path partial = partialPath(program, index.terminal(), ".tsv");
		if (Files.exists(partial, NOFOLLOW_LINKS))
		{
			return verifyAcceptedPartial(program, index, manifest, course, digest(text), partial, PREDECESSOR_070_TRAINER).states();
		}
		return verifyAcceptedTerminal(index, manifest, course, text, PREDECESSOR_070_TRAINER);
	}

	private static Map<String, AcademyContinuation.State> verifyAcceptedTerminal(Index index, Manifest manifest,
		Path course, String text, String expectedTrainer) throws IOException
	{
		final var member = AcademyRepository.Contribution.parse(read(course.resolve("programme-contribution.tsv"), HEAD_BYTES));
		final String fit = read(course.resolve("programme-contribution.fit"), AcademyFitHistory.LIMIT);
		final String terminal = read(course.resolve("terminal.tsv"), 1024);
		final String[] frame = CombatTrainingCourseLedger.checked(terminal).stripTrailing().split("\t", -1);
		if (frame.length != 6 || !frame[0].equals("combat-trainer/course-ledger/049/1") || !frame[4].equals("-") || !normalTerminal(frame[5])
			|| !course.equals(manifest.course()) || !manifest.engine().equals(ENGINE) || !manifest.stockPin().equals(STOCK)
			|| !manifest.trainer().equals(expectedTrainer) || !member.course().equals(course.getFileName().toString()) || !member.manifest().equals(digest(text))
			|| !frame[1].equals(member.manifest()) || !member.fit().equals(digest(fit)) || !member.terminal().equals(digest(terminal))
			|| !index.terminal().equals(member.terminal()) || !member.compatibility().equals(AcademyRepository.compatibility(ENGINE, STOCK, manifest.trainer())))
		{ throw new IOException("ACADEMY_071_SUCCESSOR_PREDECESSOR_CONTRIBUTION"); }
		return AcademyContinuation.Archive.parse(fit).states();
	}

	private static AcademyContinuation.Archive verifyAcceptedPartial(Path program, Index index, Manifest manifest, Path course,
		String manifestPin, Path partial, String expectedTrainer) throws IOException
	{
		final String raw = read(AcademyCampaign.plain(partial), 4096);
		final var acceptance = PartialAcceptance.parse(raw);
		if (!index.terminal().equals(digest(raw)) || index.last() != acceptance.segment() || !course.equals(manifest.course())
			|| !acceptance.projection().equals(digest(index.withProof(acceptance.checkpoint()).encode()))
			|| !manifestPin.equals(acceptance.manifest()) || !manifest.engine().equals(ENGINE) || !manifest.stockPin().equals(STOCK)
			|| !manifest.trainer().equals(expectedTrainer))
		{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_SOURCE"); }
		final Path catalogue = AcademyCampaign.plain(course.resolve(manifest.catalogue()));
		final String[] selection = checked(catalogue.resolve(SELECTION), 1024).stripTrailing().split("\t", -1);
		if (!cataloguePin(catalogue).equals(manifest.catalogue()) || selection.length != 3 || !acceptance.predecessor().equals(selection[1]))
		{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_SELECTION"); }
		final var ledger = new CombatTrainingCourseLedger(course, manifestPin, manifest.limits().episodes(), false, true);
		if (ledger.terminal() != null)
		{
			final String status = read(AcademyCampaign.plain(course.resolve("status.tsv")), AcademyCampaign.STATUS_LIMIT);
			if (!AcademyHistoricalPartial.retiredQuarantine(expectedTrainer, ledger.terminal(), status)
				|| !ledger.terminal().equals(AcademyHistoricalPartial.field(status, "state"))
				|| !ledger.proof().equals(AcademyHistoricalPartial.field(status, "checkpoint")))
			{ throw new IOException("ACADEMY_RELEASE_QUARANTINE_TERMINAL"); }
		}
		if (ledger.active() != null || ledger.cursor() != acceptance.jobs() || !ledger.proof().equals(acceptance.checkpoint()))
		{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_FRONTIER"); }
		return readPartialPayload(acceptance,
			read(AcademyCampaign.plain(partialPath(program, index.terminal(), ".contribution")), HEAD_BYTES),
			read(AcademyCampaign.plain(partialPath(program, index.terminal(), ".fit")), AcademyFitHistory.LIMIT), expectedTrainer);
	}

	/** Inspect an accepted, immutable boundary while a later segment is running. */
	static void auditReleaseBoundary(Path worker, String expectedIndex, String expectedSelectedTrainer, String expectedActiveManifest) throws IOException
	{
		final Path root = AcademyCampaign.owned(worker);
		final Path program = programme(root);
		final Path indexPath = program.resolve("index.tsv");
		final Path courses = academy(root).resolve("courses");
		final Path versions = AcademyCampaign.plain(root.resolve("versions"));
		if (!hash(expectedIndex) || !hash(expectedSelectedTrainer) || !hash(expectedActiveManifest) || !pin(indexPath).equals(expectedIndex))
		{ throw new IOException("ACADEMY_RELEASE_EXPECTED_BOUNDARY"); }
		final Index retained = index(program);
		if (retained.last() <= 0) { throw new IOException("ACADEMY_RELEASE_NO_ACCEPTED_SEGMENT"); }
		final String name = String.format(java.util.Locale.ROOT, "070-seg%06d", retained.last());
		final Path course = AcademyCampaign.plain(courses.resolve(name));
		final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final Manifest manifest = Manifest.parse(raw);
		pinnedTrainer(versions, manifest.trainer());
		final Path next = AcademyCampaign.plain(courses.resolve(String.format(java.util.Locale.ROOT, "070-seg%06d", retained.last() + 1)));
		final String nextRaw = read(AcademyCampaign.plain(next.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final Manifest active = Manifest.parse(nextRaw);
		if (!digest(nextRaw).equals(expectedActiveManifest) || !active.trainer().equals(expectedSelectedTrainer)
			|| !active.engine().equals(ENGINE) || !active.stockPin().equals(STOCK) || !active.prepared().equals(manifest.prepared())
			|| !active.stock().equals(manifest.stock()) || !active.geo().equals(manifest.geo()) || !next.equals(active.course()))
		{ throw new IOException("ACADEMY_RELEASE_ACTIVE_MANIFEST"); }
		pinnedTrainer(versions, active.trainer());
		final var boundary = acceptedReleaseBoundary(root, expectedIndex);
		System.out.println("ACADEMY_RELEASE_BOUNDARY/1\t" + boundary.fields());
		System.out.printf("ACADEMY_RELEASE_ACTIVE_BOUNDARY activeTrainer=%s activeManifest=%s%n", active.trainer(), expectedActiveManifest);
	}

	private static AcademyReleaseLineage.Boundary acceptedReleaseBoundary(Path root, String expectedIndex) throws IOException
	{
		return acceptedReleaseBoundary(root, programme(root), expectedIndex);
	}

	private static AcademyReleaseLineage.Boundary acceptedReleaseBoundary(Path root, Path projection, String expectedIndex) throws IOException
	{
		final Path program = programme(root), indexPath = projection.resolve("index.tsv");
		if (!hash(expectedIndex) || !pin(indexPath).equals(expectedIndex)) { throw new IOException("ACADEMY_RELEASE_EXPECTED_BOUNDARY"); }
		final Index retained = index(projection);
		if (retained.last() <= 0) { throw new IOException("ACADEMY_RELEASE_NO_ACCEPTED_SEGMENT"); }
		final String name = "070-" + releaseSegment(retained.last());
		final Path course = AcademyCampaign.plain(academy(root).resolve("courses").resolve(name));
		final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final Manifest manifest = Manifest.parse(raw);
		pinnedTrainer(AcademyCampaign.plain(root.resolve("versions")), manifest.trainer());
		final var source = AcademyRepository.verifiedMember(academy(root), "069-course069a");
		if (!source.pin().equals(retained.source()) || !source.contribution().manifest().equals(OLD_MANIFEST)
			|| !source.contribution().compatibility().equals(AcademyRepository.compatibility(ENGINE, STOCK, OLD_TRAINER))
			|| !source.raw().equals(read(program.resolve("source069/member.tsv"), HEAD_BYTES))
			|| !source.fit().equals(read(program.resolve("source069/member.fit"), AcademyFitHistory.LIMIT)))
		{ throw new IOException("ACADEMY_RELEASE_ORIGINAL_SOURCE"); }
		final Path partial = partialPath(projection, retained.terminal(), ".tsv");
		final Map<String, AcademyContinuation.State> last;
		final String checkpoint;
		if (Files.exists(partial, NOFOLLOW_LINKS))
		{
			last = verifyAcceptedPartial(projection, retained, manifest, course, digest(raw), partial, manifest.trainer()).states();
			final String acceptance = read(AcademyCampaign.plain(partial), 4096);
			if (!digest(acceptance).equals(retained.terminal())) { throw new IOException("ACADEMY_RELEASE_PARTIAL_MOVED"); }
			checkpoint = PartialAcceptance.parse(acceptance).checkpoint();
		}
		else
		{
			last = verifyAcceptedTerminal(retained, manifest, course, raw, manifest.trainer());
			checkpoint = retained.terminal();
		}
		final var expected = new TreeMap<>(last);
		final var frozen = new TreeSet<String>();
		final var phases = new java.util.EnumMap<AcademyObjectivePlan.Phase, Integer>(AcademyObjectivePlan.Phase.class);
		final var continuation = new StringBuilder("ACADEMY_RELEASE_CONTINUATION/1\n");
		for (Slot slot : retained.slots())
		{
			final Path heads = Files.notExists(projection.resolve("heads").resolve(slot.head() + ".tsv"), NOFOLLOW_LINKS) ? program : projection;
			for (var entry : new TreeMap<>(head(heads, slot)).entrySet())
			{
				final Trial trial = entry.getValue();
				continuation.append(entry.getKey()).append('\t').append(trial.state()).append('\t').append(trial.proof()).append('\n');
				final AcademyContinuation.State prior = expected.remove(entry.getKey());
				if (prior != null && (!prior.pin().equals(trial.proof()) || !prior.terminal() && !prior.equals(trial.active())))
				{ throw new IOException("ACADEMY_RELEASE_CONTINUATION_DRIFT"); }
				final AcademyContinuation.State state = trial.active();
				if (state == null) { continue; }
				if (!state.hasBaseline()) { throw new IOException("ACADEMY_RELEASE_UNKNOWN_BASELINE"); }
				if (!state.baseline().equals(AcademyContinuation.EMPTY)) { frozen.add(state.baseline()); }
				phases.merge(state.phase(), 1, Integer::sum);
			}
		}
		if (!expected.isEmpty()) { throw new IOException("ACADEMY_RELEASE_CONTINUATION_MISSING"); }
		final Path bank = AcademyCampaign.plain(program.resolve("baselines"));
		for (String generation : frozen)
		{
			final Path staged = projection.resolve("baselines").resolve(generation);
			final Path historical = AcademyCampaign.plain(Files.notExists(staged, NOFOLLOW_LINKS) ? bank.resolve(generation) : staged);
			if (!generation.equals(pin(historical) + ".academy")) { throw new IOException("ACADEMY_RELEASE_FROZEN_PIN"); }
			AcademyKnowledge.load(historical, STOCK);
		}
		final Path staged = projection.resolve("baselines");
		final Path selectedBank = Files.notExists(staged.resolve(retained.baseline()), NOFOLLOW_LINKS) ? bank : staged;
		final var baseline = AcademyBaseline070.audit(selectedBank, bank, retained.baseline(), BASELINE_SCOPE, STOCK);
		if (!pin(indexPath).equals(expectedIndex)) { throw new IOException("ACADEMY_RELEASE_INDEX_MOVED"); }
		final String cumulative = retained.baseline().equals("-") ? AcademyContinuation.EMPTY : retained.baseline().substring(0, 64);
		System.out.printf("ACADEMY_RELEASE_BOUNDARY index=%s accepted=%s acceptedTrainer=%s "
			+ "sourceStates=%d lastStates=%d phases=%s frozen=%d jobs=%d rows=%d conflicts=%d%n", expectedIndex, retained.terminal(),
			manifest.trainer(), source.archive().states().size(), last.size(), phases, frozen.size(),
			totals(retained)[JOBS], baseline.rows(), baseline.conflicts());
		return new AcademyReleaseLineage.Boundary(expectedIndex, digest(raw), checkpoint, retained.terminal(), cumulative, digest(continuation.toString()));
	}

	/** Reuse only the immutable catalogue across a fully replayed one-step projection. */
	static AcademyHistoricalPartial.Prefix requireCurriculumSuccessor(Path worker, Path projection, String source, String successor) throws IOException
	{
		final Path root = AcademyCampaign.owned(worker);
		final var before = pinnedIndex(programme(root), source);
		final var after = pinnedIndex(projection, successor);
		final var proof = PartialAcceptance.parse(read(AcademyCampaign.plain(partialPath(projection, after.terminal(), ".tsv")), 4096));
		if (!pin(projection.resolve(PARTIAL_PREDECESSOR_INDEX)).equals(source) || !proof.predecessor().equals(digest(before.encode()))
			|| before.last() + 1 != after.last() || !before.source().equals(after.source())
			|| !before.slots().stream().map(Slot::catalogue).toList().equals(after.slots().stream().map(Slot::catalogue).toList())
			|| totals(before)[JOBS] + proof.jobs() != totals(after)[JOBS])
		{ throw new IOException("ACADEMY_RELEASE_CURRICULUM_ANCESTRY"); }
		// The family VM has a different engine pin. Verify the historical evaluator's sealed output here.
		// Full generation reconstruction belongs to acceptedReleaseBoundary in the original course VM.
		final Path stage = projection.getParent();
		final Path prefix = stage.resolve("historical-prefix-" + proof.checkpoint()).resolve("prefix.tsv");
		final var replay = AcademyHistoricalPartial.readResult(stage, proof.checkpoint(), pin(prefix));
		final Path course = academy(root).resolve("courses/070-" + releaseSegment(after.last()));
		final String manifest = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		if (!replay.segment().equals(releaseSegment(after.last())) || !replay.manifest().equals(digest(manifest))
			|| !Manifest.parse(manifest).stockPin().equals(STOCK) || !Manifest.parse(manifest).engine().equals(ENGINE)
			|| !replay.evaluator().equals(Manifest.parse(manifest).trainer()) || !replay.status().equals(pin(course.resolve("status.tsv")))
			|| !proof.manifest().equals(replay.manifest()) || proof.jobs() != replay.jobs()
			|| !proof.fit().equals(digest(replay.fit().encode())) || !proof.contribution().equals(digest(replay.contribution().encode()))
			|| !proof.projection().equals(digest(after.withProof(proof.checkpoint()).encode()))
			|| !after.terminal().equals(digest(proof.encode())))
		{ throw new IOException("ACADEMY_RELEASE_CURRICULUM_REPLAY"); }
		return replay;
	}

	static void inspectAcceptedRelease(Path worker, String verifier, String expectedIndex) throws IOException
	{
		final Path root = AcademyCampaign.owned(worker);
		requireReleaseVerifier(root, verifier);
		System.out.println("ACADEMY_RELEASE_BOUNDARY/1\t" + acceptedReleaseBoundary(root, expectedIndex).fields());
	}

	record ReleaseStop(String stop, String launch, String runtime, String active)
	{
		String encode() { return CombatTrainingCourseLedger.seal(String.join("\t", "ACADEMY_RELEASE_STOP/1", stop, launch, runtime, active) + "\n"); }

		String segment(Path program) throws IOException
		{
			return segment(program, false);
		}

		String segment(Path program, boolean retiredPreview) throws IOException
		{
			if (!(retiredPreview ? stop.equals("-") : hash(stop)) || !hash(launch) || !hash(runtime) || !snapshotMatches(program.resolve("STOP.flag"), stop)
				|| !snapshotMatches(program.resolve("launch.json"), launch) || !snapshotMatches(program.resolve("supervisor.json"), runtime)
				|| !snapshotMatches(program.resolve("active.json"), active)
				|| !AcademyCourseStorage.markerValue(read(program.resolve("handoff.json"), 65536), "phase").equals("done"))
			{ throw new IOException("ACADEMY_RELEASE_APPLY_STOP"); }
			final String supervisor = read(program.resolve("supervisor.json"), 65536);
			final String state = AcademyCourseStorage.markerValue(supervisor, "state");
			if (!digest(supervisor).equals(runtime)) { throw new IOException("ACADEMY_RELEASE_SUPERVISOR_MOVED"); }
			if (state.equals("BLOCKED_ERROR") && hash(active))
			{
				final String name = AcademyCourseStorage.markerValue(supervisor, "segment");
				if (!segmentName(name) || !name.equals(AcademyCourseStorage.markerValue(read(program.resolve("active.json"), 65536), "segment")))
				{ throw new IOException("ACADEMY_RELEASE_QUARANTINE_SEGMENT"); }
				final Path course = AcademyCampaign.plain(program.getParent().getParent().resolve("courses/070-" + name));
				final String status = read(AcademyCampaign.plain(course.resolve("status.tsv")), AcademyCampaign.STATUS_LIMIT);
				final var manifest = Manifest.parse(read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT));
				if (!AcademyHistoricalPartial.retiredQuarantine(manifest.trainer(), AcademyHistoricalPartial.field(status, "state"), status)
					|| !pin(course.resolve("terminal.tsv")).equals(AcademyHistoricalPartial.field(status, "checkpoint")))
				{ throw new IOException("ACADEMY_RELEASE_QUARANTINE_TERMINAL"); }
				return name;
			}
			final boolean component = state.equals("GROUP_PASS_EXHAUSTED");
			final String boundary = pin(program.resolve("index.tsv"));
			final boolean joint = component && AcademyPreFit085.JOINT_INDEX.equals(boundary);
			final boolean field = component && AcademyPreFit085.FIELD_INDEX.equals(boundary);
			final boolean action = component && AcademyGroupPass072.ACTION_INDEX.equals(boundary);
			final boolean ss = component && AcademySoulshot089.INDEX.equals(boundary);
			final boolean early = component && (ss || action || field || joint || AcademyPreFit085.INDEX.equals(boundary));
			final boolean completed = (component || state.equals("INITIAL_RESERVATIONS_EXHAUSTED")) && hash(active)
				&& (early || boundary.equals(component ? AcademySupplementTransfer072.BOUNDARY : AcademyGroupPass072.INDEX));
			if (retiredPreview || !completed && !state.equals("STOPPED")) { throw new IOException("ACADEMY_RELEASE_APPLY_STOP"); }
			if (active.equals("-")) { return "-"; }
			final String segment = AcademyCourseStorage.markerValue(read(program.resolve("active.json"), 65536), "segment");
			if (completed && (!segment.equals(ss ? "seg000046" : action ? "seg000044" : field ? "seg000042" : joint ? "seg000036" : early ? "seg000034" : component ? "seg000031" : "seg000019") || !index(program).terminal().equals(
				AcademyCourseStorage.markerValue(read(program.resolve("active.json"), 65536), "verified"))))
			{ throw new IOException("ACADEMY_GROUP_PASS_BOUNDARY"); }
			if (!segmentName(segment)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_SEGMENT"); }
			return segment;
		}
	}

	private record PausedSegment(String name, Path course, Path control, Manifest manifest, String manifestPin, String statusPin,
		String checkpoint, int jobs, int actions, boolean quarantine)
	{
		static PausedSegment readSource(Path worker, Path courses, String segment) throws IOException
		{
			if (!segmentName(segment)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_SEGMENT"); }
			final Path course = AcademyCampaign.plain(courses.resolve("070-" + segment));
			final Path control = AcademyCampaign.plain(worker.resolve("academy-campaign-" + segment));
			final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
			final var manifest = Manifest.parse(raw);
			final String status = read(AcademyCampaign.plain(course.resolve("status.tsv")), AcademyCampaign.STATUS_LIMIT);
			final String state = AcademyHistoricalPartial.field(status, "state");
			final String proof = AcademyHistoricalPartial.field(status, "checkpoint");
			final String count = AcademyHistoricalPartial.field(status, "completed");
			final String actions = AcademyHistoricalPartial.field(status, "nativeActions");
			final boolean quarantine = AcademyHistoricalPartial.retiredQuarantine(manifest.trainer(), state, status);
			if (!manifest.course().equals(course) || !manifest.engine().equals(ENGINE) || !manifest.stockPin().equals(STOCK)
				|| !quarantine && !Set.of("PAUSED_STOP", "PAUSED_DRAIN").contains(state) || !AcademyHistoricalPartial.field(status, "inFlight").equals("0")
				|| !hash(proof) || !count.matches("[1-9][0-9]{0,4}") || !actions.matches("0|[1-9][0-9]{0,8}")
				|| !snapshotMatches(course.resolve("terminal.tsv"), quarantine ? proof : "-") || Files.exists(course.resolve("frontier.tsv"), NOFOLLOW_LINKS))
			{ throw new IOException("ACADEMY_RELEASE_PARTIAL_STATE"); }
			return new PausedSegment(segment, course, control, manifest, digest(raw), digest(status), proof, Integer.parseInt(count), Integer.parseInt(actions), quarantine);
		}

		void confirmSettled() throws IOException
		{
			if (!snapshotMatches(course.resolve("status.tsv"), statusPin) || !snapshotMatches(course.resolve("manifest.tsv"), manifestPin)
				|| !snapshotMatches(control.resolve("manifest.tsv"), manifestPin)
				|| AcademyCampaignWorker.alive(read(AcademyCampaign.plain(control.resolve("lease.tsv")), 256).strip().split("\t", -1)))
			{ throw new IOException("ACADEMY_RELEASE_PARTIAL_SOURCE_MOVED"); }
			AcademyCampaign.requireSettledPartial(course, control, manifestPin, jobs, manifest.limits().episodes(), checkpoint, manifest.limits().workers(), quarantine);
		}
	}

	private record ReplayEvaluator(String pin, String authority, String selection) { }

	private static ReplayEvaluator replayEvaluator(Path root, Path program, Path versions, Path courses, Index before,
		PausedSegment source, String authorityPin, String geo, String dependencies) throws IOException
	{
		if (!source.manifest().prepared().equals(AcademyCourseStorage.preparedPin(root)))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_PREPARATION"); }
		if (!AcademyIndexLineage.enabled(program))
		{
			final String trainer = legacyReleaseTrainer(root, program, before);
			if (!source.manifest().trainer().equals(trainer)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_LEGACY_ROLE"); }
			pinnedTrainer(versions, trainer);
			return new ReplayEvaluator(trainer, "-", "-");
		}
		final var authority = AcademyReleaseAuthority.pinned(program.resolve("authorities"), authorityPin);
		final var history = authority.inspect(program, versions);
		final var inputs = new AcademyReleaseLineage.NativeInputs(ENGINE, STOCK, geo, dependencies, before.source());
		if (!history.release().programme().equals(NAME) || !history.release().preparation().equals(source.manifest().prepared())
			|| !history.release().inputs().equals(inputs)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_INPUTS"); }
		AcademyIndexLineage.verify(program, history.selection().index(), before, edge -> verifyReleaseRollover(program, courses, edge));
		return new ReplayEvaluator(pin(AcademyReleaseAuthority.historicalEvaluator(history, source.course(), versions)), authorityPin,
			digest(history.selection().encode()));
	}

	static void inspectPartialRelease(Path worker, String verifier, String authority, ReleaseStop stop, String geo, String dependencies,
		Path scratch) throws IOException
	{
		final Path root = AcademyCampaign.owned(worker), program = programme(root);
		final boolean preview = stop.stop().equals("-");
		final Path versions = preview ? AcademyCampaign.plain(root.resolve("versions")) : requireReleaseVerifier(root, verifier);
		if (preview && (!verifier.equals(AcademyCampaign.trainerPin())
			|| !PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class).startsWith(AcademyFactorizedPlan.ownedRun(scratch))))
		{ throw new IOException("ACADEMY_RELEASE_OFFLINE_PREVIEW_PIN"); }
		final String prior = pin(program.resolve("index.tsv"));
		final Path output = preparePartialRelease(root, program, versions, authority, stop, geo, dependencies, scratch, prior, false);
		final var boundary = acceptedReleaseBoundary(root, output, pin(output.resolve("index.tsv")));
		System.out.printf("ACADEMY_RELEASE_PARTIAL_PREVIEW/1\t%s\t%s%n", prior, boundary.fields());
	}

	private static Path preparePartialRelease(Path root, Path program, Path versions, String authority, ReleaseStop stop,
		String geo, String dependencies, Path scratch, String prior, boolean recheck) throws IOException
	{
		final Path stage = AcademyFactorizedPlan.ownedRun(scratch), indexPath = program.resolve("index.tsv");
		try (var commands = AcademyReleaseLineage.lockChannel(program, "commands.lock"); var commandLease = AcademyReleaseLineage.exclusive(commands);
			var supervisor = AcademyReleaseLineage.lockChannel(program, "supervisor.lock"); var supervisorLease = AcademyReleaseLineage.exclusive(supervisor))
		{
			requireReadyRelease(program);
			final boolean retiredPreview = !recheck && stop.stop().equals("-");
			final String segment = stop.segment(program, retiredPreview);
			if (!pin(indexPath).equals(prior)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_PREDECESSOR"); }
			final Index before = index(program);
			if (!segment.equals(releaseSegment(before.last() + 1))) { throw new IOException("ACADEMY_RELEASE_PARTIAL_PREDECESSOR"); }
			final Path courses = AcademyCampaign.plain(academy(root).resolve("courses"));
			final var source = PausedSegment.readSource(root, courses, segment);
			if (retiredPreview && !source.quarantine()) { throw new IOException("ACADEMY_RELEASE_OFFLINE_PREVIEW_TERMINAL"); }
			source.confirmSettled();
			final var evaluator = replayEvaluator(root, program, versions, courses, before, source, authority, geo, dependencies);
			final Path output = recheck ? Files.createTempDirectory(stage, "release-recheck-") : Files.createDirectory(stage.resolve("release-partial"));
			startPartialEvaluator(root, versions, stage, output, source, evaluator, dependencies);
			source.confirmSettled();
			if (!segment.equals(stop.segment(program, retiredPreview))) { throw new IOException("ACADEMY_RELEASE_PARTIAL_SOURCE_MOVED"); }
			final Path report = output.resolve("historical-prefix-" + source.checkpoint()).resolve("prefix.tsv");
			final var prefix = AcademyHistoricalPartial.readResult(output, source.checkpoint(), pin(report));
			if (!prefix.segment().equals(segment) || !prefix.evaluator().equals(evaluator.pin()) || !prefix.manifest().equals(source.manifestPin())
				|| !prefix.status().equals(source.statusPin()) || prefix.jobs() != source.jobs() || prefix.actions() != source.actions())
			{ throw new IOException("ACADEMY_RELEASE_PARTIAL_REPLAY_BINDING"); }
			final Path projection = Files.createDirectory(output.resolve("projection"));
			final var contribution = prefix.contribution();
			final var after = stagePartialMerge(program, projection, before, prior, segment, source.manifest(), source.manifestPin(), source.checkpoint(),
				prefix.fit(), contribution.coverage(), contribution.witnesses(), contribution.rows(), source.jobs(), source.actions());
			if (!pin(partialPath(projection, after.terminal(), ".contribution")).equals(digest(contribution.encode())))
			{ throw new IOException("ACADEMY_RELEASE_PARTIAL_CONTRIBUTION_DRIFT"); }
			AcademyCourseStorage.seal(output.resolve("stop.tsv"), stop.encode(), 1024);
			return projection;
		}
		catch (java.nio.channels.OverlappingFileLockException busy) { throw new IOException("ACADEMY_RELEASE_LEASE_BUSY", busy); }
	}

	private static void startPartialEvaluator(Path root, Path versions, Path stage, Path output, PausedSegment source,
		ReplayEvaluator evaluator, String dependencies) throws IOException
	{
		final Path engine = AcademyCampaign.plain(root.resolve("GameServer.jar"));
		if (!pin(engine).equals(source.manifest().engine())) { throw new IOException("ACADEMY_RELEASE_PARTIAL_ENGINE"); }
		final var jars = new ArrayList<>(List.of(engine.toString(), pinnedTrainer(versions, evaluator.pin()).toString(),
			PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class).toString()));
		final var dependencyPins = new StringBuilder();
		try (var files = Files.list(AcademyCampaign.plain(root.resolve("academy-deps"))))
		{
			for (Path dependency : files.sorted(Comparator.comparing(file -> file.getFileName().toString())).toList())
			{
				final String name = dependency.getFileName().toString();
				if (!name.matches("[A-Za-z0-9_.-]+\\.jar")) { throw new IOException("ACADEMY_RELEASE_PARTIAL_DEPENDENCY"); }
				dependencyPins.append(name).append('\t').append(pin(dependency)).append('\n');
				jars.add(dependency.toString());
			}
		}
		if (!digest(dependencyPins.toString()).equals(dependencies)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_DEPENDENCIES"); }
		final boolean windows = System.getProperty("os.name").startsWith("Windows");
		final String javaBin = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
		final var command = new ArrayList<>(List.of(javaBin, "-Xmx2048m", "-XX:-UsePerfData", "-XX:ActiveProcessorCount=1",
			"-Djava.io.tmpdir=" + Files.createDirectory(output.resolve("tmp")), "-Dphantom.academy.standalone=true"));
		if (!evaluator.authority().equals("-"))
		{
			command.add("-Dphantom.academy.releaseAuthority=" + evaluator.authority());
			command.add("-Dphantom.academy.releaseSelection=" + evaluator.selection());
		}
		final Class<?> reader = source.quarantine() && (evaluator.pin().equals(AcademyPrefixReader074.ORIGINAL_072)
			|| evaluator.pin().equals(AcademyPrefixReader074.ORIGINAL_074)) ? AcademyPrefixReader074.class : AcademyHistoricalPartial.class;
		command.addAll(List.of("-cp", String.join(java.io.File.pathSeparator, jars), reader.getName(), stage.toString(),
			root.toString(), source.name(), evaluator.pin(), source.manifestPin(), source.statusPin(), output.getFileName().toString()));
		final Process process = new ProcessBuilder(command).directory(source.manifest().stock().toFile()).inheritIO().start();
		try
		{
			if (process.waitFor() != 0) { throw new IOException("ACADEMY_RELEASE_PARTIAL_EVALUATOR"); }
		}
		catch (InterruptedException interrupted)
		{
			Thread.currentThread().interrupt();
			throw new IOException("ACADEMY_RELEASE_PARTIAL_INTERRUPTED", interrupted);
		}
	}

	static void applyRelease(Path worker, String verifier, String authorityPin, String requestPin, ReleaseStop stop,
		String geo, String dependencies, Path scratch) throws IOException
	{
		final Path root = AcademyCampaign.owned(worker), program = programme(root), versions = requireReleaseVerifier(root, verifier);
		if (!hash(requestPin)) { throw new IOException("ACADEMY_RELEASE_APPLY_PINS"); }
		final var authority = AcademyReleaseAuthority.pinned(program.resolve("authorities"), authorityPin);
		if (!authority.programme().equals(NAME)) { throw new IOException("ACADEMY_RELEASE_APPLY_PROGRAMME"); }
		final Path request = AcademyCampaign.plain(program.resolve("release-requests").resolve(requestPin + ".tsv"));
		final String intent = read(request, 4096);
		if (!requestPin.equals(digest(intent))) { throw new IOException("ACADEMY_RELEASE_APPLY_REQUEST"); }
		final var handoff = AcademyReleaseLineage.Handoff.decode(intent);
		final boolean partial = !handoff.priorIndex().equals(handoff.accepted().index());
		if (partial != (scratch != null)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_STAGE"); }
		final String initialIndex = pin(program.resolve("index.tsv"));
		if (!initialIndex.equals(handoff.priorIndex()) && !initialIndex.equals(handoff.accepted().index()))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_PREDECESSOR"); }
		final String activeSegment = stop.segment(program);
		final String segment = partial ? activeSegment : releaseSegment(index(program).last());
		final Path courses = AcademyCampaign.plain(academy(root).resolve("courses"));
		final Path records = AcademyCampaign.plain(program.resolve("records"));
		final var before = AcademyReleaseLineage.readRelease(records, handoff.from().release());
		final var target = AcademyReleaseLineage.readRelease(records, handoff.target());
		final Path control = AcademyCampaign.plain(root.resolve("academy-campaign-" + segment));
		final PausedSegment paused = partial ? PausedSegment.readSource(root, courses, segment) : null;
		final Path preview = partial ? partialPreview(scratch, stop, paused) : null;
		final Path projection;
		if (partial && initialIndex.equals(handoff.priorIndex()))
		{
			AcademyReleaseAdmission.require(program, target, versions);
			requirePartialProjection(root, preview, handoff);
			if (Files.notExists(program.resolve(RELEASE_PENDING), NOFOLLOW_LINKS))
			{
				projection = preparePartialRelease(root, program, versions, authorityPin, stop, geo, dependencies, scratch, initialIndex, true);
			}
			else
			{
				if (!handoff.equals(AcademyReleaseLineage.pending(program))) { throw new IOException("ACADEMY_RELEASE_STALE_SELECTION"); }
				projection = preview;
			}
			requirePartialProjection(root, projection, handoff);
		}
		else { projection = null; }
		final AcademyReleaseLineage.AcceptanceUpdate guard = () ->
		{
			final String live = stop.segment(program);
			final Index index = index(program);
			final String observed = pin(program.resolve("index.tsv"));
			final boolean accepted = observed.equals(handoff.accepted().index());
			final String expected = releaseSegment(partial && !accepted ? index.last() + 1 : index.last());
			if (!segment.equals(expected) || !live.equals("-") && !live.equals(segment))
			{ throw new IOException("ACADEMY_RELEASE_APPLY_UNACCEPTED_ACTIVE"); }
			final String preparation = AcademyCourseStorage.preparedPin(root);
			if (!before.preparation().equals(preparation) || !target.preparation().equals(preparation)
				|| !before.inputs().equals(new AcademyReleaseLineage.NativeInputs(ENGINE, STOCK, geo, dependencies, index.source())))
			{ throw new IOException("ACADEMY_RELEASE_APPLY_INPUTS"); }
			if (handoff.from().revision() == 0 && (!before.trainer().equals(legacyReleaseTrainer(root, program, index))
				|| !handoff.from().index().equals(handoff.priorIndex())
				|| partial && !before.evaluator().equals(before.trainer())))
			{ throw new IOException("ACADEMY_RELEASE_APPLY_LEGACY"); }
			AcademyIndexLineage.verify(program, handoff.from().index(), index, edge -> verifyReleaseRollover(program, courses, edge));
			final Path course = AcademyCampaign.plain(courses.resolve("070-" + segment));
			final String status = read(AcademyCampaign.plain(course.resolve("status.tsv")), AcademyCampaign.STATUS_LIMIT);
			if (!status.lines().anyMatch("inFlight\t0"::equals)) { throw new IOException("ACADEMY_RELEASE_APPLY_WRITERS"); }
			AcademyWarmWorker.requireRetired(control, 8);
			if (partial)
			{
				if (!paused.manifestPin().equals(handoff.accepted().manifest()) || !paused.checkpoint().equals(handoff.accepted().checkpoint()))
				{ throw new IOException("ACADEMY_RELEASE_PARTIAL_REPLAY_BINDING"); }
				paused.confirmSettled();
			}
			if (accepted) { requireAcceptedBoundary(root, handoff); }
			else { requirePartialProjection(root, projection, handoff); }
		};
		final boolean changed = !partial
			? AcademyReleaseLineage.applyAccepted(program, versions, control.resolve("writer.lock"), handoff, authority, guard, () ->
			{
				if (AcademyReleaseAdmission.groupRelease(target)) { displayGroupBoundary(program, target); }
			})
			: AcademyReleaseLineage.applyPartial(program, versions, control.resolve("writer.lock"), handoff, authority, guard, () ->
			{
				paused.confirmSettled();
				stop.segment(program);
				if (pin(program.resolve("index.tsv")).equals(handoff.priorIndex()))
				{
					installPartialProjection(program, program, projection, paused.manifest(), paused.manifestPin(), paused.checkpoint(),
						paused.jobs(), paused.actions(), handoff.accepted().acceptance());
				}
				requireAcceptedBoundary(root, handoff);
				if (AcademyReleaseAdmission.groupRelease(target)) { displayGroupBoundary(program, target); }
				else { displayIndex(program, index(program)); }
				stop.segment(program);
			});
		System.out.printf("ACADEMY_RELEASE_APPLIED selection=%s release=%s index=%s changed=%s%n",
			digest(handoff.selection().encode()), handoff.target(), handoff.accepted().index(), changed);
	}

	private static void displayGroupBoundary(Path program, AcademyReleaseLineage.Release target) throws IOException
	{
		final var origin = AcademyReleaseAdmission.planOrigin(program, target);
		final var lane = AcademyInitialNativeLane072.approved(program, origin.plan(), origin.boundary().index());
		displayIndex(program, pinnedIndex(program, target.boundary().index()),
			lane.groupPass(AcademyGroupPass072.read(program, AcademyGroupPass072.selection(target.ordinal()))));
	}

	private static Path partialPreview(Path scratch, ReleaseStop stop, PausedSegment paused) throws IOException
	{
		final Path prepared = AcademyCampaign.plain(AcademyFactorizedPlan.ownedRun(scratch).resolve("release-partial"));
		if (!read(AcademyCampaign.plain(prepared.resolve("stop.tsv")), 1024).equals(stop.encode()))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_STOP_BINDING"); }
		final Path certificate = prepared.resolve("historical-prefix-" + paused.checkpoint()).resolve("prefix.tsv");
		final var prefix = AcademyHistoricalPartial.readResult(prepared, paused.checkpoint(), pin(certificate));
		if (!prefix.status().equals(paused.statusPin()) || !prefix.manifest().equals(paused.manifestPin())
			|| !prefix.segment().equals(paused.name()) || prefix.jobs() != paused.jobs() || prefix.actions() != paused.actions())
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_SOURCE_MOVED"); }
		return AcademyCampaign.plain(prepared.resolve("projection"));
	}

	private static void requirePartialProjection(Path root, Path projection, AcademyReleaseLineage.Handoff handoff) throws IOException
	{
		if (projection == null || !pin(projection.resolve(PARTIAL_PREDECESSOR_INDEX)).equals(handoff.priorIndex())
			|| !acceptedReleaseBoundary(root, projection, handoff.accepted().index()).equals(handoff.accepted()))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_PROJECTION"); }
	}

	private static void requireAcceptedBoundary(Path root, AcademyReleaseLineage.Handoff handoff) throws IOException
	{
		if (!acceptedReleaseBoundary(root, handoff.accepted().index()).equals(handoff.accepted()))
		{ throw new IOException("ACADEMY_RELEASE_APPLY_BOUNDARY"); }
	}

	private static String releaseSegment(long number) throws IOException
	{
		if (number <= 0) { throw new IOException("ACADEMY_RELEASE_NO_ACCEPTED_SEGMENT"); }
		return String.format(java.util.Locale.ROOT, "seg%06d", number);
	}

	private static boolean snapshotMatches(Path file, String expected) throws IOException
	{
		return expected.equals("-") ? Files.notExists(file, NOFOLLOW_LINKS) : hash(expected) && pin(file).equals(expected);
	}

	private static Path requireReleaseVerifier(Path root, String verifier) throws IOException
	{
		final Path versions = AcademyCampaign.plain(root.resolve("versions"));
		pinnedTrainer(versions, verifier);
		if (!verifier.equals(AcademyCampaign.trainerPin())) { throw new IOException("ACADEMY_RELEASE_INSPECTION_PIN"); }
		return versions;
	}

	private static String legacyReleaseTrainer(Path root, Path program, Index retained) throws IOException
	{
		final Path legacy = program.resolve("executor071.tsv");
		if (Files.notExists(legacy, NOFOLLOW_LINKS))
		{
			return AcademyCourseStorage.markerValue(read(AcademyCampaign.plain(root.resolve("academy-prepared.json")), 65536), "trainer");
		}
		final String[] fields = checked(legacy, 4096).stripTrailing().split("\t", -1);
		if (fields.length != 12 || !fields[0].equals("ACADEMY_071_EXECUTOR/1") || !fields[1].equals(AcademyCourseStorage.preparedPin(root))
			|| !hash(fields[2]) || !fields[3].matches("[1-9][0-9]{0,17}") || Long.parseLong(fields[3]) > retained.last()
			|| !fields[8].equals(retained.source()))
		{ throw new IOException("ACADEMY_RELEASE_APPLY_LEGACY"); }
		return fields[2];
	}

	static void requireIndexedPredecessor(Path program, Path courses, Index index) throws IOException
	{
		requireIndexedPredecessor(program, courses, index, null);
	}

	static void inspectReleaseExecution(Path worker, String verifier, String authorization, String geo, String dependencies,
		String segment, String expectedIndex, boolean training) throws IOException
	{
		final Path root = AcademyCampaign.owned(worker);
		final Path program = programme(root);
		final Path versions = requireReleaseVerifier(root, verifier);
		final Path selectedFile = program.resolve("executor-selection.tsv");
		final Path indexFile = program.resolve("index.tsv");
		if (!hash(expectedIndex) || !pin(indexFile).equals(expectedIndex))
		{ throw new IOException("ACADEMY_RELEASE_INSPECTION_PIN"); }
		final var authority = AcademyReleaseAuthority.pinned(program.resolve("authorities"), authorization);
		final var history = authority.inspect(program, versions);
		final var release = history.release();
		final Index retained = index(program);
		if (!release.programme().equals(NAME) || !release.preparation().equals(AcademyCourseStorage.preparedPin(root))
			|| !release.inputs().equals(new AcademyReleaseLineage.NativeInputs(ENGINE, STOCK, geo, dependencies, retained.source())))
		{ throw new IOException("ACADEMY_RELEASE_INSPECTION_INPUTS"); }
		final AcademyReleaseAdmission.Admitted admitted;
		if (training)
		{
			if (!segment.equals("-")) { throw new IOException("ACADEMY_RELEASE_TRAINING_SELECTION"); }
			admitted = AcademyReleaseAdmission.inspect(program, release, versions);
		}
		else { admitted = null; }
		final Path courses = AcademyCampaign.plain(academy(root).resolve("courses"));
		final long rotations = AcademyIndexLineage.verify(program, history.selection().index(), retained,
			edge -> verifyReleaseRollover(program, courses, edge));
		requireIndexedPredecessor(program, courses, retained, versions);
		final String evaluator;
		if (segment.equals("-")) { evaluator = release.evaluator(); }
		else
		{
			if (!segmentName(segment)) { throw new IOException("ACADEMY_070_SEGMENT_NAME"); }
			final Path course = AcademyCampaign.plain(courses.resolve("070-" + segment));
			AcademyCourseStorage.validate(root, course);
			evaluator = pin(AcademyReleaseAuthority.historicalEvaluator(history, course, versions));
		}
		if (!AcademyReleaseLineage.selection(selectedFile).equals(history.selection()) || !pin(indexFile).equals(expectedIndex))
		{ throw new IOException("ACADEMY_RELEASE_INSPECTION_MOVED"); }
		System.out.println(String.join("\t", "ACADEMY_RELEASE_EXECUTION/3", Long.toString(history.selection().revision()),
			release.pin(), release.trainer(), evaluator, history.selection().index(), expectedIndex, segment, Long.toString(rotations),
			digest(history.selection().encode()), Long.toString(release.ordinal())));
		if (admitted != null && admitted.model() != null) { System.out.println(admitted.display()); }
		if (admitted != null && admitted.family() != null)
		{
			System.out.println(admitted.family());
			final var origin = AcademyReleaseAdmission.planOrigin(program, release);
			if (!origin.equals(release))
			{
				final String selection = AcademyReleaseAdmission.completedSelection(origin);
				AcademyReleaseAdmission.requireFamilyComplete(root, program, selection, admitted.family());
				System.out.println(String.join("\t", "ACADEMY_COMPLETED_FAMILY/1", selection, origin.trainer()));
			}
		}
	}

	record ReleaseExecution(AcademyReleaseLineage.History history, Path versions, String family)
	{
		void requireSelectedTrainer() throws IOException
		{
			if (!history.release().trainer().equals(AcademyCampaign.trainerPin()))
			{ throw new IOException("ACADEMY_RELEASE_LOADED_ROLE"); }
		}

		String authorize(Manifest manifest, String raw, boolean verifying) throws IOException
		{
			return AcademyReleaseAuthority.authorizeOperation(history, manifest.course(), raw, versions, verifying, AcademyCampaign.trainerPin());
		}
	}

	static ReleaseExecution releaseExecution(Path root, boolean training) throws IOException
	{
		final Path program = programme(root);
		final String authority = System.getProperty("phantom.academy.releaseAuthority", "");
		final String selection = System.getProperty("phantom.academy.releaseSelection", "");
		requireReadyRelease(program);
		if (!AcademyIndexLineage.enabled(program) && authority.isEmpty() && selection.isEmpty()) { return null; }
		if (!hash(authority) || !hash(selection)) { throw new IOException("ACADEMY_RELEASE_EXECUTION_PINS"); }
		final Path versions = AcademyCampaign.plain(root.resolve("versions"));
		final var history = AcademyReleaseAuthority.pinned(program.resolve("authorities"), authority).inspect(program, versions);
		if (!history.release().programme().equals(NAME) || !digest(history.selection().encode()).equals(selection))
		{ throw new IOException("ACADEMY_RELEASE_EXECUTION_SELECTION"); }
		final String family = training ? AcademyReleaseAdmission.inspect(program, history.release(), versions).family() : null;
		return new ReleaseExecution(history, versions, family);
	}

	static void verifyReleaseRollover(Path program, Path courses, AcademyIndexLineage.Edge edge) throws IOException
	{
		final String name = String.format(java.util.Locale.ROOT, "070-seg%06d", edge.segment());
		final Path course = AcademyCampaign.plain(courses.resolve(name));
		final String manifest = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final Path partial = partialPath(program, edge.afterProof(), ".tsv");
		if (Files.exists(partial, NOFOLLOW_LINKS))
		{
			final String raw = read(AcademyCampaign.plain(partial), 4096);
			final var accepted = PartialAcceptance.parse(raw);
			if (!digest(raw).equals(edge.afterProof()) || !accepted.manifest().equals(digest(manifest))
				|| accepted.segment() != edge.segment() || !accepted.predecessor().equals(edge.beforeBody()))
			{ throw new IOException("ACADEMY_RELEASE_ROLLOVER_PARTIAL"); }
			return;
		}
		final String terminal = read(AcademyCampaign.plain(course.resolve("terminal.tsv")), 1024);
		final String[] receipt = CombatTrainingCourseLedger.checked(terminal).stripTrailing().split("\t", -1);
		final var ancestry = checked(course.resolve(PREDECESSOR), 1024).lines().toList();
		final String[] selection = ancestry.isEmpty() ? new String[0] : ancestry.getFirst().split("\t", -1);
		if (!digest(terminal).equals(edge.afterProof()) || receipt.length != 6 || !receipt[0].equals("combat-trainer/course-ledger/049/1")
			|| !receipt[1].equals(digest(manifest)) || !receipt[4].equals("-") || !normalTerminal(receipt[5])
			|| ancestry.size() != 3 || selection.length != 3 || !selection[1].equals(edge.beforeBody())
			|| !ancestry.get(1).equals(edge.beforeProof()) || !ancestry.get(2).equals(receipt[5]))
		{ throw new IOException("ACADEMY_RELEASE_ROLLOVER_TERMINAL"); }
	}

	private static void requireIndexedPredecessor(Path program, Path courses, Index index, Path versions) throws IOException
	{
		if (index.last() == 0) { return; }
		final String name = String.format(java.util.Locale.ROOT, "070-seg%06d", index.last());
		final Path course = AcademyCampaign.plain(courses.resolve(name));
		final String manifest = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final String manifestPin = digest(manifest);
		final Path partial = partialPath(program, index.terminal(), ".tsv");
		if (Files.exists(partial, NOFOLLOW_LINKS))
		{
			final Manifest historical = Manifest.parse(manifest);
			final String trainer = versions == null ? PREDECESSOR_070_TRAINER : historical.trainer();
			if (versions != null) { pinnedTrainer(versions, trainer); }
			verifyAcceptedPartial(program, index, historical, course, manifestPin, partial, trainer);
			return;
		}
		final Path terminal = course.resolve("terminal.tsv");
		if (!Files.isRegularFile(terminal, NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_071_INDEX_PREDECESSOR_MISSING"); }
		final String raw = read(AcademyCampaign.plain(terminal), 1024);
		final String[] frame = CombatTrainingCourseLedger.checked(raw).stripTrailing().split("\t", -1);
		if (!index.terminal().equals(digest(raw)) || frame.length != 6 || !frame[0].equals("combat-trainer/course-ledger/049/1")
			|| !frame[1].equals(manifestPin) || !frame[4].equals("-") || !normalTerminal(frame[5]))
		{ throw new IOException("ACADEMY_071_INDEX_PREDECESSOR_TERMINAL"); }
		if (versions != null)
		{
			final Manifest historical = Manifest.parse(manifest);
			pinnedTrainer(versions, historical.trainer());
			verifyAcceptedTerminal(index, historical, course, manifest, historical.trainer());
		}
	}

	private static Manifest source(Path root, Path program) throws IOException
	{
		final Path original = AcademyCampaign.owned(root.getParent().getParent().resolve(AcademyCourseStorage.FULL_COURSE).resolve("course069a"));
		final Path store = academy(root).resolve("courses").resolve("069-course069a");
		final String text = read(AcademyCampaign.plain(store.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final Manifest manifest = Manifest.parse(text);
		final Path oldTrainer = original.resolve(Path.of("build", "combat-trainer", "PhantomCombatTrainer.jar"));
		final Path newTrainer = PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class);
		final String trainer = AcademyCampaign.trainerPin();
		if (!digest(text).equals(OLD_MANIFEST) || !manifest.course().equals(store) || !manifest.trainer().equals(OLD_TRAINER)
			|| !pin(oldTrainer).equals(OLD_TRAINER) || !manifest.stockPin().equals(STOCK) || !manifest.engine().equals(ENGINE)
			|| !AcademyKnowledge.enginePin().equals(ENGINE) || !newTrainer.equals(root.resolve("PhantomCombatTrainer.jar"))
				&& !newTrainer.equals(root.resolve(Path.of("versions", trainer, "PhantomCombatTrainer.jar"))))
		{ throw new IOException("ACADEMY_070_SOURCE_PINS"); }
		compareTrainers(oldTrainer, newTrainer);
		final String compatibility = "ACADEMY_070_ADOPTION/1\n" + OLD_MANIFEST + "\n" + OLD_TRAINER + "\n"
			+ trainer + "\n" + ENGINE + "\n" + STOCK + "\n" + manifest.catalogue() + "\n"
			+ AcademyCourseStorage.preparedPin(root) + "\nACADEMY_PROTOCOL/069/1\n";
		final String evidence = newTrainer.getParent().equals(root) ? "compatibility.tsv" : "compatibility-" + trainer + ".tsv";
		seal(program.resolve(evidence), compatibility, 4096);
		return manifest;
	}

	private static Map<String, String> status(Path file) throws IOException
	{
		final Map<String, String> values = new HashMap<>();
		for (String line : read(AcademyCampaign.plain(file), INDEX_BYTES).lines().toList())
		{
			final String[] row = line.split("\t", 2);
			if (row.length == 2) { values.put(row[0], row[1]); }
		}
		return values;
	}

	private static List<Slot> frozenCatalogue(Path root, Path program, Manifest original) throws Exception
	{
		final Path pointer = program.resolve("catalogue.tsv");
		final String header = "ACADEMY_070_CATALOGUE/1\t" + original.catalogue() + "\n";
		if (Files.exists(pointer, NOFOLLOW_LINKS))
		{
			final String body = checked(pointer, INDEX_BYTES);
			if (!body.startsWith(header)) { throw new IOException("ACADEMY_070_CATALOGUE_SOURCE"); }
			final List<Slot> slots = new ArrayList<>();
			long drivers = 0, holdouts = 0;
			for (String line : body.substring(header.length()).lines().toList())
			{
				final String[] row = line.split("\t", -1);
				final long[] stats = new long[METRICS.length];
				if (row.length != 3 || !hash(row[0])) { throw new IOException("ACADEMY_070_CATALOGUE_INDEX"); }
				stats[0] = Long.parseLong(row[1]);
				stats[1] = Long.parseLong(row[2]);
				drivers += stats[0];
				holdouts += stats[1];
				stats[OPEN] = stats[0];
				slots.add(new Slot(row[0], "-", stats));
			}
			if (drivers != DRIVER_COUNT || holdouts != HOLDOUT_COUNT || slots.size() != (DRIVER_COUNT + WIDTH - 1) / WIDTH)
			{ throw new IOException("ACADEMY_070_SOURCE_DENOMINATOR"); }
			return slots;
		}
		final Path stock = AcademyCampaign.plain(root.resolve(Path.of("L2J_Mobius_CT_2.6_HighFive", "dist", "game")));
		if (!AcademyKnowledge.stockPin(stock, true).equals(STOCK)) { throw new IOException("ACADEMY_070_STOCK"); }
		final Path retained = original.course().resolve(original.catalogue());
		if (!AcademyCourseStorage.coverageCataloguePin(retained).equals(original.catalogue())) { throw new IOException("ACADEMY_070_SOURCE_FRONTIER"); }
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var frontier = AcademyCurriculumObjectives.readFrontier(retained.resolve(AcademyCourseStorage.PLAN));
		final var recipes = AcademyCourseStorage.timedFixtures(retained, frontier.fixtures(), 600);
		final var drivers = new ArrayList<>(frontier.open());
		drivers.addAll(new TreeSet<>(frontier.closed()));
		if (drivers.size() != DRIVER_COUNT || new HashSet<>(drivers).size() != DRIVER_COUNT
			|| drivers.stream().anyMatch(id -> !driver(id).equals(id))
			|| drivers.stream().filter(id -> !AcademyObjectivePlan.decode(id).blindFixturePin().isEmpty()).count() != HOLDOUT_COUNT)
		{ throw new IOException("ACADEMY_070_SOURCE_DENOMINATOR"); }
		final Path bank = directory(program, "catalogue");
		final List<Slot> slots = new ArrayList<>();
		final var references = new StringBuilder(header);
		for (int start = 0; start < drivers.size(); start += WIDTH)
		{
			final List<String> slice = drivers.subList(start, Math.min(start + WIDTH, drivers.size()));
			final String body = targetBody(slice, recipes);
			final String hash = digest(body);
			seal(bank.resolve(hash + ".tsv"), body, CATALOGUE_BYTES);
			final var counts = counts(slice, Map.of(), new long[METRICS.length]);
			references.append(hash).append('\t').append(counts[0]).append('\t').append(counts[1]).append('\n');
			slots.add(new Slot(hash, "-", counts));
		}
		seal(pointer, references.toString(), INDEX_BYTES);
		System.out.printf("ACADEMY_070_CATALOGUE drivers=%d holdouts=%d shards=%d pin=%s%n", DRIVER_COUNT, HOLDOUT_COUNT, slots.size(),
			digest(references.toString()));
		return slots;
	}

	static boolean normalTerminal(String state) { return ROTATE.contains(state); }

	static void requireReadyRelease(Path program) throws IOException
	{
		if (!Files.notExists(program.resolve(RELEASE_PENDING), NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_RELEASE_HANDOFF_PENDING"); }
	}

	private static Path retainBaseline(Path directory, Path file, String name) throws IOException
	{
		if (!name.matches("[a-f0-9]{64}\\.academy") || !pin(file).equals(name.substring(0, 64)))
		{ throw new IOException("ACADEMY_070_BASELINE_DIGEST"); }
		final Path target = directory.resolve(name);
		AcademyCourseStorage.seal(target, read(file, AcademyKnowledge.CURRICULUM_MAX_BYTES), AcademyKnowledge.CURRICULUM_MAX_BYTES);
		AcademyKnowledge.load(target, STOCK);
		return target;
	}

	static void restoreFrozen(Path root, Path destination) throws IOException
	{
		final String name = destination.getFileName().toString();
		if (!name.matches("[a-f0-9]{64}\\.academy") || !destination.equals(root.resolve("accepted").resolve(name)))
		{ throw new IOException("ACADEMY_070_FROZEN_BASELINE_PATH"); }
		retainBaseline(directory(root, "accepted"), programme(root).resolve("baselines").resolve(name), name);
	}

	private static void adopt(Path root, Path program) throws Exception
	{
		final Manifest original = source(root, program);
		final Path store = original.course();
		final var old = AcademyRepository.verifiedMember(academy(root), "069-course069a");
		final var member = old.contribution();
		final var sourceStatus = status(store.resolve("status.tsv"));
		if (!normalTerminal(sourceStatus.get("state")) || !member.manifest().equals(OLD_MANIFEST)
			|| !member.compatibility().equals(AcademyRepository.compatibility(ENGINE, STOCK, OLD_TRAINER))
			|| !member.terminal().equals(sourceStatus.get("checkpoint")) || !Files.isRegularFile(store.resolve("terminal.tsv"), NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_070_SOURCE_TERMINAL"); }
		final Path path = program.resolve("index.tsv");
		if (Files.exists(path, NOFOLLOW_LINKS))
		{
			final Index index = index(program);
			if (!index.source().equals(old.pin())) { throw new IOException("ACADEMY_070_SOURCE_ALREADY_ADOPTED"); }
			displayIndex(program, index);
			return;
		}
		final var catalogue = frozenCatalogue(root, program, original);
		final Path evidence = directory(program, "source069");
		AcademyCourseStorage.seal(evidence.resolve("member.tsv"), old.raw(), HEAD_BYTES);
		AcademyCourseStorage.seal(evidence.resolve("member.fit"), old.fit(), AcademyFitHistory.LIMIT);
		final Path bank = directory(program, "baselines");
		final String generation = member.generation() + ".academy";
		AcademyKnowledge.load(store.resolve("generations").resolve(generation), STOCK);
		if (original.generation() != null)
		{
			retainBaseline(bank, original.generation(), original.generation().getFileName().toString());
		}
		final var byDriver = new HashMap<String, List<String>>();
		for (String id : touched(old.archive().states(), member.coverage()))
		{ byDriver.computeIfAbsent(driver(id), ignored -> new ArrayList<>()).add(id); }
		final List<Slot> slots = new ArrayList<>();
		for (Slot slot : catalogue)
		{
			if (byDriver.isEmpty() && !slots.isEmpty()) { slots.add(slot); continue; }
			final List<String> slice = drivers(program, slot);
			final Map<String, Trial> trials = new TreeMap<>();
			for (String driver : slice)
			{
				final List<String> products = byDriver.remove(driver);
				if (products == null) { continue; }
				for (String id : products)
				{
					final var state = old.archive().states().get(id);
					if (state != null && !state.binding().equals(AcademyContinuation.binding(original.limits(), state.baseline())))
					{ throw new IOException("ACADEMY_070_SOURCE_BINDING " + id); }
					trials.put(id, mergeTrial(null, id, state, member.coverage(), member.closed()));
				}
			}
			final long[] totals = counts(slice, trials, new long[METRICS.length]);
			if (slots.isEmpty())
			{
				metrics(totals, member.coverage(), Integer.parseInt(sourceStatus.get("completed")),
					Long.parseLong(sourceStatus.get("nativeActions")), Long.parseLong(sourceStatus.getOrDefault("components/usefulScenes", "0")));
			}
			slots.add(new Slot(slot.catalogue(), saveHead(program, trials), totals));
		}
		if (!byDriver.isEmpty()) { throw new IOException("ACADEMY_070_UNMAPPED_SOURCE " + byDriver.keySet().iterator().next()); }
		final String baseline = AcademyBaseline070.append(bank, "-", BASELINE_SCOPE, STOCK, member);
		final var result = new Index(0, member.terminal(), baseline, old.pin(), slots);
		seal(path, result.encode(), INDEX_BYTES);
		displayIndex(program, result);
		System.out.printf("ACADEMY_070_ADOPTED source=%s verifiedRows=%d states=%d%n", old.pin(), member.rows().size(), old.archive().states().size());
	}

	static String cataloguePin(Path directory) throws IOException
	{
		return catalogueInputs(directory).pin();
	}

	record CatalogueInputs(String pin, String rollFit, boolean groupPass) { }

	static CatalogueInputs catalogueInputs(Path directory) throws IOException
	{
		final String rollFit = AcademyRollFitBinding072.snapshot(directory);
		final String initialLane = AcademyInitialNativeLane072.snapshot(directory);
		final var hashes = new StringBuilder(initialLane != null ? "ACADEMY_070_SEGMENT_CATALOGUE/3\n"
			: rollFit == null ? "ACADEMY_070_SEGMENT_CATALOGUE/1\n" : "ACADEMY_070_SEGMENT_CATALOGUE/2\n");
		for (String name : List.of(AcademyCourseStorage.PLAN, AcademyFitHistory.FILE, TIMING, SELECTION))
		{
			final Path input = AcademyCampaign.plain(directory.resolve(name));
			if (Files.size(input) > HEAD_BYTES) { throw new IOException("ACADEMY_070_SEGMENT_CATALOGUE_SIZE"); }
			hashes.append(pin(input)).append('\n');
		}
		if (initialLane != null) { hashes.append(digest(initialLane)).append('\n'); }
		if (rollFit != null) { hashes.append(digest(rollFit)).append('\n'); }
		final boolean group = initialLane != null && initialLane.startsWith("ACADEMY_GROUP_PASS_SEGMENT/1\t")
			&& (initialLane.endsWith("\t" + AcademyGroupPass072.PIN + "\n") || initialLane.endsWith("\t" + AcademyGroupPass072.COMPONENT + "\n")
				|| initialLane.endsWith("\t" + AcademyGroupPass072.ACTION_PIN + "\n")
				|| initialLane.endsWith("\t" + AcademyGroupPass072.SS_PIN + "\n") || AcademyPreFit085.selected(initialLane));
		return new CatalogueInputs(digest(hashes.toString()), rollFit, group);
	}

	static Path rollFitAdmissions(Path worker) throws IOException { return programme(worker).resolve("admissions"); }

	static Map<String, Recipe> fixtures(Path dir, Map<String, Recipe> normalized) throws IOException
	{
		final Map<String, Recipe> recipes = new TreeMap<>();
		final var lines = checked(dir.resolve(TIMING), CATALOGUE_BYTES).lines().toList();
		for (String line : lines)
		{
			final String[] f = line.split("\t", 2);
			final Recipe recipe = normalized.get(f[0]);
			final int seconds = Integer.parseInt(f[1]);
			if (recipe == null || seconds < 1 || seconds > 600 || recipes.put(f[0], Job.schedule(recipe, 0, seconds, false, false)) != null)
			{ throw new IOException("ACADEMY_070_DURATION"); }
		}
		if (recipes.size() != normalized.size()) { throw new IOException("ACADEMY_070_DURATION_MISSING"); }
		return recipes;
	}

	static CandidateSlice candidateSlice(Path directory, String acceptedIndex, int shard) throws IOException
	{
		return candidateCatalogue(directory, acceptedIndex).slice(shard);
	}

	static CandidateCatalogue candidateCatalogue(Path directory, String acceptedIndex) throws IOException
	{
		final Path program = AcademyCampaign.plain(directory);
		return new CandidateCatalogue(program, pinnedIndex(program, acceptedIndex).slots());
	}

	static final class CandidateCatalogue
	{
		private final Path program;
		private final List<Slot> slots;

		private CandidateCatalogue(Path program, List<Slot> slots)
		{
			this.program = program;
			this.slots = slots;
		}

		int size() { return slots.size(); }

		CandidateSlice slice(int shard) throws IOException
		{
			if (shard < 0 || shard >= size()) { throw new IOException("ACADEMY_072_CANDIDATE_SHARD"); }
			final var slot = slots.get(shard);
			return new CandidateSlice(target(program, slot), head(program, slot), slot.catalogue());
		}
	}

	static AcademyCurriculumObjectives.Plan nativeFrontier(Target target, Map<String, Trial> trials,
		Map<String, AcademyContinuation.State> pending, Set<String> deferredFresh, int window)
	{
		final Set<String> withHistory = deferredFresh.isEmpty() ? Set.of()
			: trials.keySet().stream().map(AcademyProgram070::driver).collect(java.util.stream.Collectors.toUnmodifiableSet());
		final var eligible = new ArrayList<>(pending.keySet());
		eligible.sort(Comparator.<String>comparingInt(id -> pending.get(id).phase().ordinal()).reversed().thenComparing(Comparator.naturalOrder()));
		final Set<String> excluded = new TreeSet<>();
		for (String id : target.drivers())
		{
			if (deferredFresh.contains(id) && !withHistory.contains(id) && !pending.containsKey(id)
				&& AcademyObjectivePlan.decode(id).blindFixturePin().isEmpty()
				|| trials.containsKey(id) && !trials.get(id).open()) { excluded.add(id); }
			else if (!pending.containsKey(id) && (trials.get(id) == null || trials.get(id).active() == null)) { eligible.add(id); }
			else if (!pending.containsKey(id)) { excluded.add(id); }
		}
		for (var entry : trials.entrySet())
		{
			if (entry.getKey().equals(driver(entry.getKey())) || pending.containsKey(entry.getKey())) { continue; }
			if (entry.getValue().open() && entry.getValue().active() == null) { eligible.add(entry.getKey()); }
			else { excluded.add(entry.getKey()); }
		}
		return new AcademyCurriculumObjectives.Plan(eligible, eligible.stream().limit(window).toList(), true, excluded, target.fixtures());
	}

	private static Map<String, AcademyContinuation.State> pending(Map<String, Trial> trials)
	{
		final var pending = new TreeMap<String, AcademyContinuation.State>();
		trials.forEach((id, trial) -> { if (trial.active() != null) { pending.put(id, trial.active()); } });
		return pending;
	}

	static void verifyGroupPass(Path program, AcademyGroupPass072 group) throws IOException
	{
		final var snapshot = index(program);
		final boolean component = group.pin().equals(AcademyGroupPass072.COMPONENT);
		final boolean early = AcademyPreFit085.known(group.pin());
		final boolean action = group.pin().equals(AcademyGroupPass072.ACTION_PIN);
		final boolean ss = group.pin().equals(AcademyGroupPass072.SS_PIN);
		final int start = ss ? 46 : action ? 44 : group.pin().equals(AcademyPreFit085.FIELD_PIN) ? 42 : group.pin().equals(AcademyPreFit085.JOINT_PIN) ? 36 : early ? 34 : component ? 31 : 19;
		if (snapshot.last() < start || snapshot.last() == start && !pin(program.resolve("index.tsv")).equals(
			ss ? AcademySoulshot089.INDEX : action ? AcademyGroupPass072.ACTION_INDEX : early ? AcademyPreFit085.boundary(group.pin()) : component ? AcademySupplementTransfer072.BOUNDARY : AcademyGroupPass072.INDEX))
		{ throw new IOException("ACADEMY_GROUP_PASS_BOUNDARY"); }
		if (ss && snapshot.last() == start)
		{
			final Path base = program.resolve("baselines").resolve(snapshot.baseline());
			if (!AcademySoulshot089.BASE.equals(pin(base)) || Files.readAllLines(base).stream()
				.anyMatch(row -> row.startsWith("BASIC\t" + AcademySoulshot089.KEY + "\t")))
			{ throw new IOException("ACADEMY_SS_BASELINE_OR_DUPLICATE"); }
		}
		for (var entry : group.shards().entrySet())
		{
			final int shard = entry.getKey();
			if (shard >= snapshot.slots().size()) { throw new IOException("ACADEMY_GROUP_PASS_SHARD"); }
			final Slot slot = snapshot.slots().get(shard);
			final var ids = drivers(program, slot);
			if (!slot.catalogue().equals(entry.getValue()) || snapshot.last() == start && !slot.head().equals("-")
				|| group.targets().entrySet().stream().anyMatch(e -> e.getValue() == shard && !ids.contains(e.getKey()))
				|| head(program, slot).keySet().stream().anyMatch(id -> !group.permits(shard, id)))
			{ throw new IOException("ACADEMY_GROUP_PASS_SCOPE"); }
		}
	}

	private static int nextNativeLane(Path program, Index index, AcademyInitialNativeLane072.Prepared initial) throws IOException
	{
		final var ready = new HashSet<Integer>();
		for (var entry : initial.shards().entrySet())
		{
			final int shard = entry.getKey();
			if (shard >= index.slots().size() || !index.slots().get(shard).catalogue().equals(entry.getValue()))
			{ throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_SHARD_DRIFT"); }
			final var slot = index.slots().get(shard);
			final var catalogue = initial.group() == null ? target(program, slot) : new Target(drivers(program, slot), Map.of());
			final var slice = new CandidateSlice(catalogue, head(program, slot), slot.catalogue());
			final var plan = initial.schedule(shard, slice, pending(slice.trials()), 1);
			if (!plan.eligible().isEmpty()) { ready.add(shard); }
		}
		return index.next(ready::contains);
	}

	static void writeFrontier(Path staging, AcademyCurriculumObjectives.Plan plan) throws IOException
	{
		final var durations = new StringBuilder();
		plan.fixtures().forEach((pin, recipe) -> durations.append(pin).append('\t').append(recipe.durationSeconds()).append('\n'));
		seal(staging.resolve(TIMING), durations.toString(), CATALOGUE_BYTES);
		plan.write(staging.resolve(AcademyCourseStorage.PLAN));
	}

	static Prepared prepareSegment(Path root, Path course, Limits limits, ReleaseExecution release) throws Exception
	{
		final Path program = programme(root);
		requireReadyRelease(program);
		final Index index = index(program);
		final var selectedRelease = release == null ? null : AcademyReleaseAdmission.planOrigin(program, release.history().release());
		final var original = selectedRelease == null ? null
			: AcademyInitialNativeLane072.approved(program, selectedRelease.plan(), selectedRelease.boundary().index());
		final var initial = release != null && AcademyReleaseAdmission.groupRelease(release.history().release())
			? original.groupPass(AcademyGroupPass072.read(program, AcademyGroupPass072.selection(release.history().release().ordinal()))) : original;
		if (initial != null)
		{
			final String selection = selectedRelease.equals(release.history().release()) ? digest(release.history().selection().encode())
				: AcademyReleaseAdmission.completedSelection(selectedRelease);
			AcademyReleaseAdmission.requireFamilyComplete(root, program, selection, release.family());
		}
		if (number(course.getFileName().toString().substring(4)) != index.last() + 1 || initial == null && index.next() < 0)
		{ throw new IOException("ACADEMY_070_SEGMENT_LINEAGE"); }
		requireIndexedPredecessor(program, course.getParent(), index, root.resolve("versions"));
		try { AcademyCampaign.loadCatalogueStock(root.resolve(Path.of("L2J_Mobius_CT_2.6_HighFive", "dist", "game")), true); }
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
		final int shard = initial == null ? index.next() : nextNativeLane(program, index, initial);
		if (shard < 0)
		{ throw new IOException(initial == null ? "ACADEMY_070_SEGMENT_LINEAGE" : "ACADEMY_INITIAL_NATIVE_LANE_EXHAUSTED"); }
		final Slot slot = index.slots().get(shard);
		final Target target = target(program, slot);
		final Map<String, Trial> trials = head(program, slot);
		final var pending = pending(trials);
		final String prior = AcademyContinuation.baseline(pending, limits);
		if (prior == null && !pending.isEmpty()) { throw new IOException("ACADEMY_070_BASELINE_INCOMPATIBLE"); }
		final Path bank = program.resolve("baselines");
		final String baseline = prior != null ? prior
			: AcademyBaseline070.summary(bank, index.baseline(), BASELINE_SCOPE, STOCK).rows() == 0 ? "-" : index.baseline();
		final String binding = AcademyContinuation.binding(limits, baseline);
		pending.values().removeIf(state -> !state.binding().equals(binding));
		final int window = Math.min(limits.strata(), limits.episodes() / 2);
		final var plan = initial == null ? nativeFrontier(target, trials, pending, Set.of(), window)
			: initial.schedule(shard, new CandidateSlice(target, trials, slot.catalogue()), pending, window);
		if (plan.eligible().isEmpty()) { throw new IOException("ACADEMY_070_NO_OPEN_CANDIDATES"); }
		final Path staging = Files.createTempDirectory(course, ".preparing-");
		try
		{
			writeFrontier(staging, plan);
			if (initial != null && initial.group() != null)
			{
				final var frozen = AcademyCurriculumObjectives.readFrontier(staging.resolve(AcademyCourseStorage.PLAN));
				if (!frozen.open().equals(plan.eligible()) || fixtures(staging, frozen.fixtures()).size() != plan.fixtures().size())
				{ throw new IOException("ACADEMY_GROUP_PASS_FRONTIER"); }
			}
			final String history = new AcademyContinuation.Archive(new AcademyFitHistory(), pending).encode();
			AcademyCourseStorage.seal(staging.resolve(AcademyFitHistory.FILE), history, AcademyFitHistory.LIMIT);
			seal(staging.resolve(SELECTION), shard + "\t" + digest(index.encode()) + "\t" + slot.catalogue() + "\n", 1024);
			if (selectedRelease != null)
			{
				AcademyRollFitBinding072.freeze(program.resolve("admissions"), staging, selectedRelease.plan(), selectedRelease.boundary().index());
			}
			if (initial != null) { seal(staging.resolve(AcademyInitialNativeLane072.ATTACHMENT), initial.segment(), 1024); }
			final String sha = cataloguePin(staging);
			final Path destination = course.resolve(sha);
			if (Files.notExists(destination, NOFOLLOW_LINKS))
			{ Files.move(staging, destination, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
			else if (!cataloguePin(destination).equals(sha)) { throw new IOException("ACADEMY_070_CATALOGUE_CONFLICT"); }
			final Path generation = baseline.equals("-") ? null : retainBaseline(directory(root, "accepted"), bank.resolve(baseline), baseline);
			System.out.printf("ACADEMY_070_OPEN shard=%d drivers=%d pending=%d baseline=%s%n", shard, target.drivers().size(), pending.size(), baseline);
			return new Prepared(limits.freeze(plan.selected()), generation, sha);
		}
		finally
		{
			if (Files.exists(staging, NOFOLLOW_LINKS))
			{
				AcademyCampaign.plain(staging);
				for (String name : List.of(AcademyCourseStorage.PLAN, AcademyFitHistory.FILE, TIMING, SELECTION,
					AcademyRollFitBinding072.FILE, AcademyInitialNativeLane072.ATTACHMENT))
				{ Files.deleteIfExists(staging.resolve(name)); }
				Files.delete(staging);
			}
		}
	}

	static void checkResume(Path root, Path course) throws IOException
	{
		final Path program = programme(root);
		requireReadyRelease(program);
		final Index index = index(program);
		if (number(course.getFileName().toString().substring(4)) != index.last() + 1 || index.next() < 0
			|| Files.exists(course.resolve("terminal.tsv"), NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_070_RESUME_LINEAGE"); }
		requireIndexedPredecessor(program, course.getParent(), index, root.resolve("versions"));
	}

	static void record(Path root, Manifest manifest, String manifestPin, String terminal, String generation, String reason,
		AcademyContinuation.Archive archive, Map<String, Integer> coverage, List<AcademyRepository.Witness> witnesses,
		int jobs, long actions) throws IOException
	{
		final Path program = programme(root);
		final Path course = manifest.course();
		final String courseName = course.getFileName().toString();
		final long segment = number(courseName.substring(4));
		final Index index = index(program);
		final String fit = archive.encode();
		final var contribution = contribution(manifest, manifestPin, terminal, generation, fit, coverage, witnesses);
		final Path raw = course.resolve("programme-contribution.tsv");
		final String encoded = contribution.encode();
		final String attachment = AcademyInitialNativeLane072.snapshot(course.resolve(manifest.catalogue()));
		final var initial = AcademyInitialNativeLane072.historical(program, attachment);
		if (segment == index.last())
		{
			if (!index.terminal().equals(terminal) || !read(raw, HEAD_BYTES).equals(encoded))
			{ throw new IOException("ACADEMY_070_REPLAY_CONFLICT"); }
			displayIndex(program, index, initial);
			return;
		}
		final var projection = projection(program, index, manifest, segment, archive, contribution, jobs, actions);
		AcademyCourseStorage.seal(raw, encoded, HEAD_BYTES);
		AcademyCourseStorage.seal(course.resolve("programme-contribution.fit"), fit, AcademyFitHistory.LIMIT);
		seal(course.resolve(PREDECESSOR), projection.selection() + index.terminal() + "\n" + reason + "\n", 1024);
		if (!normalTerminal(reason)) { throw new IOException("ACADEMY_070_SEGMENT_BLOCKED " + reason); }
		if (jobs <= 0) { throw new IOException("ACADEMY_070_NONPRODUCTIVE"); }
		final Index next = projectedIndex(program, program, index, contribution, segment, terminal, projection);
		switchIndex(program.resolve("index.tsv"), index, next);
		displayIndex(program, next, initial);
		System.out.printf("ACADEMY_070_EVALUATED segment=%d shard=%d jobs=%d rows=%d terminal=%s%n", segment, projection.shard(), jobs, contribution.rows().size(), reason);
	}

	private static AcademyRepository.Contribution contribution(Manifest manifest, String manifestPin, String proof, String generation,
		String fit, Map<String, Integer> coverage, List<AcademyRepository.Witness> witnesses) throws IOException
	{
		if (!manifest.engine().equals(ENGINE) || !manifest.stockPin().equals(STOCK) || !generation.matches("[a-f0-9]{64}\\.academy"))
		{ throw new IOException("ACADEMY_070_SEMANTICS"); }
		final List<String> rows = AcademyRepository.localRows(witnesses);
		final var accepted = witnesses.stream().filter(w -> w.verified() && rows.contains(w.row()))
			.map(AcademyRepository.Witness::objective).collect(java.util.stream.Collectors.toUnmodifiableSet());
		return new AcademyRepository.Contribution(manifest.course().getFileName().toString(), AcademyRepository.compatibility(ENGINE, STOCK, manifest.trainer()),
			manifestPin, proof, generation.substring(0, 64), accepted, rows, coverage, digest(fit), witnesses);
	}

	private record Projection(int shard, String selection, Map<String, Trial> trials, long[] counts) { }

	private static Projection projection(Path program, Index index, Manifest manifest, long segment, AcademyContinuation.Archive archive,
		AcademyRepository.Contribution contribution, int jobs, long actions) throws IOException
	{
		final Path catalogue = manifest.course().resolve(manifest.catalogue());
		final String attachment = AcademyInitialNativeLane072.snapshot(catalogue);
		final var initial = AcademyInitialNativeLane072.historical(program, attachment);
		if (initial != null && !cataloguePin(catalogue).equals(manifest.catalogue()))
		{ throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_CATALOGUE"); }
		final String frozenSelection = checked(catalogue.resolve(SELECTION), 1024);
		final int shard = initial == null ? (manifest.trainer().equals(PREDECESSOR_070_TRAINER) ? index.legacyNext() : index.next())
			: frozenNativeLaneShard(index, initial, frozenSelection);
		if (segment != index.last() + 1 || shard < 0) { throw new IOException("ACADEMY_070_EVAL_LINEAGE"); }
		final var slot = index.slots().get(shard);
		final String selection = shard + "\t" + digest(index.encode()) + "\t" + slot.catalogue() + "\n";
		if (!frozenSelection.equals(selection)) { throw new IOException("ACADEMY_070_EVAL_PREDECESSOR"); }
		// The release verifier has no native handlers. Count the pinned drivers
		// without constructing unrelated pet or skill scenes from this shard.
		final var slice = drivers(program, slot);
		final var drivers = Set.copyOf(slice);
		if (slice.size() != slot.counts()[0] || drivers.size() != slice.size()) { throw new IOException("ACADEMY_071_SHARD_COUNT"); }
		final var trials = head(program, slot);
		final var priorDrivers = initial == null ? Set.<String>of()
			: trials.keySet().stream().map(AcademyProgram070::driver).collect(java.util.stream.Collectors.toUnmodifiableSet());
		final var coverage = contribution.coverage();
		AcademyKnowledge mpRows = null;
		for (String id : touched(archive.states(), coverage))
		{
			final String base = driver(id);
			if (!drivers.contains(base) || initial != null && (initial.group() != null
				? !initial.group().permits(shard, id) : !priorDrivers.contains(base) && !initial.lane().originalHoldout(base)))
			{ throw new IOException("ACADEMY_070_CONTRIBUTION_SCOPE " + id); }
			final var state = archive.states().get(id);
			final var merged = mergeTrial(trials.get(id), id, state, coverage, contribution.closed());
			if (state != null && merged.mpReused())
			{
				final Path frozen = manifest.generation();
				if (frozen == null || !frozen.getFileName().toString().equals(state.baseline()))
				{ throw new IOException("ACADEMY_072_STOCK_MP_BASELINE_BINDING " + id); }
				if (mpRows == null) { mpRows = AcademyKnowledge.load(frozen, manifest.stockPin()); }
				verifyQualifiedMpReuse(id, state, mpRows);
			}
			trials.put(id, merged);
		}
		final long[] stats = counts(slice, trials, slot.counts());
		metrics(stats, coverage, jobs, actions, coverage.getOrDefault("components/usefulScenes", 0));
		return new Projection(shard, selection, trials, stats);
	}

	private static int frozenNativeLaneShard(Index index, AcademyInitialNativeLane072.Prepared initial, String selection) throws IOException
	{
		final String[] fields = selection.stripTrailing().split("\t", -1);
		if (fields.length != 3 || !fields[0].matches("0|[1-9][0-9]{0,3}"))
		{ throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_SELECTION"); }
		final int shard = Integer.parseInt(fields[0]);
		if (shard >= index.slots().size() || !fields[2].equals(initial.shards().get(shard))
			|| !fields[2].equals(index.slots().get(shard).catalogue()))
		{ throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_SELECTION"); }
		return shard;
	}

	static int inspectInitialNativeSelection(Path program, String expectedIndex, AcademyInitialNativeLane072.Prepared initial) throws IOException
	{
		final var index = pinnedIndex(program, expectedIndex);
		final int shard = nextNativeLane(program, index, initial);
		if (shard < 0) { throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_EXHAUSTED"); }
		final String selection = shard + "\t" + digest(index.encode()) + "\t" + index.slots().get(shard).catalogue() + "\n";
		if (frozenNativeLaneShard(index, initial, selection) != shard || !pin(program.resolve("index.tsv")).equals(expectedIndex))
		{ throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_SELECTION_MOVED"); }
		return shard;
	}

	private static Index projectedIndex(Path program, Path output, Index index, AcademyRepository.Contribution contribution,
		long segment, String proof, Projection projection) throws IOException
	{
		final int shard = projection.shard();
		final List<Slot> slots = new ArrayList<>(index.slots());
		slots.set(shard, new Slot(slots.get(shard).catalogue(), saveHead(output, projection.trials()), projection.counts()));
		final String baseline = AcademyBaseline070.append(AcademyCampaign.plain(program.resolve("baselines")), directory(output, "baselines"),
			index.baseline(), BASELINE_SCOPE, STOCK, contribution);
		return new Index(segment, proof, baseline, index.source(), slots);
	}

	private static Path partialPath(Path program, String proof, String extension)
	{
		return program.resolve("partial-acceptances").resolve(proof + extension);
	}

	static boolean commitPartialIndex(Path program, Index before, Index after, PartialAcceptance acceptance,
		String contribution, String fit) throws IOException
	{
		return commitPartialIndex(program, before, after, acceptance, contribution, fit, PREDECESSOR_070_TRAINER);
	}

	static boolean commitPartialIndex(Path program, Index before, Index after, PartialAcceptance acceptance,
		String contribution, String fit, String trainer) throws IOException
	{
		final String encoded = acceptance.encode();
		final String proof = digest(encoded);
		if (!acceptance.equals(PartialAcceptance.parse(encoded)) || !after.terminal().equals(proof)
			|| acceptance.segment() != before.last() + 1 || acceptance.segment() != after.last()
			|| !acceptance.predecessor().equals(digest(before.encode())) || !after.source().equals(before.source())
			|| !acceptance.projection().equals(digest(after.withProof(acceptance.checkpoint()).encode()))
			|| totals(after)[JOBS] != totals(before)[JOBS] + acceptance.jobs())
		{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_LINEAGE"); }
		readPartialPayload(acceptance, contribution, fit, trainer);
		final Path indexPath = program.resolve("index.tsv");
		final String current = checked(indexPath, INDEX_BYTES);
		if (current.equals(after.encode()))
		{
			if (!read(AcademyCampaign.plain(partialPath(program, proof, ".tsv")), 4096).equals(encoded)
				|| !read(AcademyCampaign.plain(partialPath(program, proof, ".contribution")), HEAD_BYTES).equals(contribution)
				|| !read(AcademyCampaign.plain(partialPath(program, proof, ".fit")), AcademyFitHistory.LIMIT).equals(fit))
			{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_REPLAY"); }
			return switchIndex(indexPath, before, after);
		}
		if (!current.equals(before.encode())) { throw new IOException("ACADEMY_070_INDEX_PREDECESSOR"); }
		directory(program, "partial-acceptances");
		AcademyCourseStorage.seal(partialPath(program, proof, ".fit"), fit, AcademyFitHistory.LIMIT);
		AcademyCourseStorage.seal(partialPath(program, proof, ".contribution"), contribution, HEAD_BYTES);
		AcademyCourseStorage.seal(partialPath(program, proof, ".tsv"), encoded, 4096);
		return switchIndex(indexPath, before, after);
	}

	private static AcademyContinuation.Archive readPartialPayload(PartialAcceptance acceptance, String contribution, String fit, String trainer) throws IOException
	{
		if (!acceptance.contribution().equals(digest(contribution)) || !acceptance.fit().equals(digest(fit)))
		{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_PAYLOAD"); }
		final var member = AcademyRepository.Contribution.parse(contribution);
		if (!member.course().equals(String.format(java.util.Locale.ROOT, "070-seg%06d", acceptance.segment()))
			|| !member.manifest().equals(acceptance.manifest()) || !member.terminal().equals(acceptance.checkpoint())
			|| !member.fit().equals(acceptance.fit())
			|| !hash(trainer) || !member.compatibility().equals(AcademyRepository.compatibility(ENGINE, STOCK, trainer)))
		{ throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_MEMBER"); }
		final String generation = AcademyCampaignLearning.render(member.manifest(), member.terminal(), STOCK, member.rows(), AcademyKnowledge.PRODUCT_SCHEMA);
		if (!member.generation().equals(digest(generation))) { throw new IOException("ACADEMY_071_PARTIAL_ACCEPTANCE_GENERATION"); }
		return AcademyContinuation.Archive.parse(fit);
	}

	private static boolean installPartialProjection(Path reference, Path destination, Path staged, Manifest manifest,
		String manifestPin, String checkpoint, int jobs, long actions, String proof) throws IOException
	{
		if (!hash(proof)) { throw new IOException("ACADEMY_071_PARTIAL_PROJECTION_PIN"); }
		final Index before = decodeIndex(checked(staged.resolve(PARTIAL_PREDECESSOR_INDEX), INDEX_BYTES));
		final Index after = index(staged);
		final String encoded = read(AcademyCampaign.plain(partialPath(staged, proof, ".tsv")), 4096);
		final var acceptance = PartialAcceptance.parse(encoded);
		if (!digest(encoded).equals(proof) || !after.terminal().equals(proof) || !acceptance.predecessor().equals(digest(before.encode()))
			|| !acceptance.manifest().equals(manifestPin) || !acceptance.checkpoint().equals(checkpoint) || acceptance.jobs() != jobs)
		{ throw new IOException("ACADEMY_071_PARTIAL_PROJECTION_PIN"); }
		final String current = checked(destination.resolve("index.tsv"), INDEX_BYTES);
		if (!current.equals(before.encode()) && !current.equals(after.encode()))
		{ throw new IOException("ACADEMY_070_INDEX_PREDECESSOR"); }
		final String contribution = read(AcademyCampaign.plain(partialPath(staged, proof, ".contribution")), HEAD_BYTES);
		final String fit = read(AcademyCampaign.plain(partialPath(staged, proof, ".fit")), AcademyFitHistory.LIMIT);
		final var archive = readPartialPayload(acceptance, contribution, fit, manifest.trainer());
		final var member = AcademyRepository.Contribution.parse(contribution);
		final var projection = projection(reference, before, manifest, acceptance.segment(), archive, member, jobs, actions);
		final var rebuilt = projectedIndex(reference, destination, before, member, acceptance.segment(), checkpoint, projection);
		if (!rebuilt.withProof(proof).encode().equals(after.encode()))
		{ throw new IOException("ACADEMY_071_PARTIAL_PROJECTION_DRIFT"); }
		final boolean switched = commitPartialIndex(destination, before, after, acceptance, contribution, fit, manifest.trainer());
		displayIndex(destination, after);
		return switched;
	}

	private static void rehearsePartialInstall(Path program, Path staged, Index before, Index after, Manifest manifest,
		String manifestPin, String checkpoint, int jobs, long actions, String fit) throws IOException
	{
		final Path destination = directory(staged, "install-rehearsal");
		final String proof = after.terminal();
		final Path index = destination.resolve("index.tsv");
		seal(index, before.withProof(proof).encode(), INDEX_BYTES);
		try
		{
			installPartialProjection(program, destination, staged, manifest, manifestPin, checkpoint, jobs, actions, proof);
			throw new IOException("ACADEMY_071_PARTIAL_STALE_INDEX_ACCEPTED");
		}
		catch (IOException expected)
		{
			if (!"ACADEMY_070_INDEX_PREDECESSOR".equals(expected.getMessage())) { throw expected; }
		}
		if (Files.exists(destination.resolve("partial-acceptances"), NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_071_PARTIAL_STALE_INDEX_WRITE"); }
		AcademyCourseStorage.atomicWrite(index, CombatTrainingCourseLedger.seal(before.encode()), INDEX_BYTES, true);
		if (after.baseline().equals(before.baseline()) && !before.baseline().equals("-"))
		{
			final Path bank = directory(destination, "baselines"), original = AcademyCampaign.plain(program.resolve("baselines"));
			final String name = before.baseline();
			AcademyCourseStorage.seal(bank.resolve(name),
				read(AcademyCampaign.plain(original.resolve(name)), AcademyKnowledge.CURRICULUM_MAX_BYTES), AcademyKnowledge.CURRICULUM_MAX_BYTES);
			AcademyCourseStorage.seal(bank.resolve(name + ".index"), read(AcademyCampaign.plain(original.resolve(name + ".index")), HEAD_BYTES), HEAD_BYTES);
		}
		directory(destination, "partial-acceptances");
		AcademyCourseStorage.seal(partialPath(destination, proof, ".fit"), fit, AcademyFitHistory.LIMIT);
		if (!installPartialProjection(program, destination, staged, manifest, manifestPin, checkpoint, jobs, actions, proof))
		{ throw new IOException("ACADEMY_071_PARTIAL_PROJECTION_NOT_INSTALLED"); }
		final Path progress = destination.resolve("progress.tsv");
		final String display = read(progress, 8192);
		Files.delete(progress);
		if (installPartialProjection(program, destination, staged, manifest, manifestPin, checkpoint, jobs, actions, proof)
			|| !after.encode().equals(index(destination).encode()) || !display.equals(read(progress, 8192)))
		{ throw new IOException("ACADEMY_071_PARTIAL_PROJECTION_REOPEN"); }
		System.out.printf("ACADEMY_071_PARTIAL_INSTALL_REHEARSED proof=%s oneCommit=true reopened=true staleRejected=true%n", proof);
	}

	static void inspectPartialMerge(Path root, Path output, String segment, Manifest manifest, String manifestPin, String checkpoint,
		AcademyContinuation.Archive archive, Map<String, Integer> coverage, List<AcademyRepository.Witness> witnesses,
		List<String> rows, int jobs, long actions) throws IOException
	{
		final Path program = programme(root);
		final Index before = index(program);
		stagePartialMerge(program, output, before, digest(CombatTrainingCourseLedger.seal(before.encode())), segment, manifest, manifestPin,
			checkpoint, archive, coverage, witnesses, rows, jobs, actions);
	}

	/** Rebuild an accepted archival boundary in isolated scratch with the original index as reference. */
	static void checkReplayedPartial(Path root, Path stage, String checkpoint, String certificate, String predecessor, String expected) throws IOException
	{
		final Path worker = AcademyCampaign.owned(root);
		final Path program = programme(worker);
		final Path indexPath = program.resolve("index.tsv");
		final String livePin = pin(indexPath);
		final var prefix = AcademyHistoricalPartial.readResult(stage, checkpoint, certificate);
		final Path prior = AcademyCampaign.plain(stage.resolve(PARTIAL_PREDECESSOR_INDEX));
		final String priorRaw = read(prior, INDEX_BYTES);
		if (!digest(priorRaw).equals(predecessor) || !hash(expected)) { throw new IOException("ACADEMY_RELEASE_PARTIAL_INDEX_PIN"); }
		final Index before = decodeIndex(CombatTrainingCourseLedger.checked(priorRaw));
		final Path course = AcademyCampaign.plain(academy(worker).resolve("courses").resolve("070-" + prefix.segment()));
		final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final var manifest = Manifest.parse(raw);
		final var oldContribution = prefix.contribution();
		if (!prefix.manifest().equals(digest(raw)) || !prefix.status().equals(pin(course.resolve("status.tsv")))
			|| !manifest.trainer().equals(prefix.evaluator()) || !manifest.course().equals(course)
			|| !oldContribution.compatibility().equals(AcademyRepository.compatibility(manifest.engine(), manifest.stockPin(), manifest.trainer())))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_MANIFEST"); }
		final Path output = Files.createDirectory(stage.resolve("replayed-projection-" + checkpoint));
		final Index after = stagePartialMerge(program, output, before, livePin, prefix.segment(), manifest, prefix.manifest(), checkpoint,
			prefix.fit(), oldContribution.coverage(), oldContribution.witnesses(), oldContribution.rows(), prefix.jobs(), prefix.actions());
		if (!pin(output.resolve("index.tsv")).equals(expected)
			|| !readPartialPayload(PartialAcceptance.parse(read(partialPath(output, after.terminal(), ".tsv"), 4096)),
				oldContribution.encode(), prefix.fit().encode(), manifest.trainer()).encode().equals(prefix.fit().encode())
			|| !prefix.status().equals(pin(course.resolve("status.tsv"))) || !livePin.equals(pin(indexPath)))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_REPROJECTION"); }
		if (!acceptedReleaseBoundary(worker, output, expected).equals(acceptedReleaseBoundary(worker, expected)))
		{ throw new IOException("ACADEMY_RELEASE_PARTIAL_BOUNDARY_DRIFT"); }
		final String dependencies = System.getProperty("phantom.academy.checkReplayDependencies", "");
		if (!dependencies.isEmpty())
		{
			final Path run = Files.createDirectory(stage.resolve("release-partial"));
			final Path nativeCourses = AcademyCampaign.plain(academy(worker).resolve("courses"));
			final var source = PausedSegment.readSource(worker, nativeCourses, prefix.segment());
			startPartialEvaluator(worker, AcademyCampaign.plain(worker.resolve("versions")), stage, run, source,
				new ReplayEvaluator(prefix.evaluator(), "-", "-"), dependencies);
			final var replay = AcademyHistoricalPartial.readResult(run, checkpoint, certificate);
			if (!replay.fit().encode().equals(prefix.fit().encode()) || !replay.contribution().equals(prefix.contribution()))
			{ throw new IOException("ACADEMY_RELEASE_PARTIAL_CHILD_REPLAY"); }
			System.out.println("ACADEMY_RELEASE_PARTIAL_CHILD_OK exactEvaluator=true certificateUnchanged=true");
		}
		System.out.printf("ACADEMY_RELEASE_PARTIAL_REPRODUCED evaluator=%s index=%s proof=%s jobs=%d states=%d%n", prefix.evaluator(),
			expected, after.terminal(), prefix.jobs(), prefix.fit().states().size());
	}

	private static Index stagePartialMerge(Path program, Path output, Index before, String sourceIndexPin, String segment, Manifest manifest,
		String manifestPin, String checkpoint, AcademyContinuation.Archive archive, Map<String, Integer> coverage,
		List<AcademyRepository.Witness> witnesses, List<String> rows, int jobs, long actions) throws IOException
	{
		final Path sourceIndex = program.resolve("index.tsv");
		final long nextNumber = number(segment);
		final String body = AcademyCampaignLearning.render(manifestPin, checkpoint, STOCK, rows.stream().sorted().toList(), AcademyKnowledge.PRODUCT_SCHEMA);
		final String fit = archive.encode();
		final var contribution = contribution(manifest, manifestPin, checkpoint, digest(body) + ".academy", fit, coverage, witnesses);
		if (!Set.copyOf(rows).equals(Set.copyOf(contribution.rows()))) { throw new IOException("ACADEMY_071_PARTIAL_WITNESSES"); }
		final var projection = projection(program, before, manifest, nextNumber, archive, contribution, jobs, actions);
		final String encoded = contribution.encode();
		final var draft = projectedIndex(program, output, before, contribution, nextNumber, checkpoint, projection);
		final var acceptance = new PartialAcceptance(nextNumber, jobs, digest(before.encode()), manifestPin, checkpoint, digest(encoded), digest(fit),
			digest(draft.encode()));
		final var preview = draft.withProof(digest(acceptance.encode()));
		final Path previewBank = (preview.baseline().equals(before.baseline()) ? program : output).resolve("baselines");
		final var baseline = AcademyBaseline070.summary(previewBank, preview.baseline(), BASELINE_SCOPE, STOCK);
		final long cumulativeJobs = totals(preview)[JOBS];
		if (cumulativeJobs != totals(before)[JOBS] + jobs || !sourceIndexPin.equals(pin(sourceIndex)))
		{ throw new IOException("ACADEMY_071_PARTIAL_INDEX_CHANGED"); }
		AcademyCampaignLearning.publish(directory(output, "partial-generations"), body, STOCK);
		seal(output.resolve(PARTIAL_PREDECESSOR_INDEX), before.encode(), INDEX_BYTES);
		seal(output.resolve("index.tsv"), before.encode(), INDEX_BYTES);
		if (!commitPartialIndex(output, before, preview, acceptance, encoded, fit, manifest.trainer())
			|| commitPartialIndex(output, before, preview, acceptance, encoded, fit, manifest.trainer())
			|| !preview.encode().equals(index(output).encode()) || !sourceIndexPin.equals(pin(sourceIndex)))
		{ throw new IOException("ACADEMY_071_PARTIAL_INDEX_REHEARSAL"); }
		rehearsePartialInstall(program, output, before, preview, manifest, manifestPin, checkpoint, jobs, actions, fit);
		if (!sourceIndexPin.equals(pin(sourceIndex))) { throw new IOException("ACADEMY_071_PARTIAL_INDEX_CHANGED"); }
		System.out.printf("ACADEMY_071_PARTIAL_PROJECTED jobs=%d cumulativeJobs=%d baseline=%s rows=%d conflicts=%d previewOnly=true%n",
			jobs, cumulativeJobs, preview.baseline(), baseline.rows(), baseline.conflicts());
		System.out.printf("ACADEMY_071_PARTIAL_INDEX_REHEARSED proof=%s once=true sourceUnchanged=true%n", preview.terminal());
		return preview;
	}

	public static void main(String[] args) throws Exception
	{
		final boolean successor = args.length == 3 && Set.of("inspect-successor", "prepare-successor", "verify-preparation", "benchmark-plan",
			"inspect-warm-scope", "inspect-fit-discovery").contains(args[0]);
		final boolean benchmark = args.length == 4 && Set.of("benchmark-run", "benchmark-prepare", "benchmark-verify").contains(args[0]);
		final boolean partial = args.length == 4 && Set.of("inspect-partial", "inspect-paused-partial").contains(args[0]);
		if ((!successor && !benchmark && !partial && args.length != 2) || Runtime.version().feature() != 25 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("ACADEMY_070_ARGUMENTS"); }
		final Path root = AcademyCampaign.owned(Path.of(args[1]));
		final Path program = programme(root);
		if (benchmark)
		{
			final Path stage = AcademyCampaign.owned(Path.of(args[2]));
			if (args[0].equals("benchmark-prepare"))
			{
				inspectSuccessor(root, program, stage);
				AcademyBenchmark071.prepare(stage, args[3]);
			}
			else if (args[0].equals("benchmark-verify")) { AcademyBenchmark071.verify(stage, args[3]); }
			else { AcademyBenchmark071.run(program, stage, args[3]); }
			return;
		}
		if (partial)
		{
			final Path stage = AcademyCampaign.owned(Path.of(args[2]));
			final String segment = args[3];
			if (!segmentName(segment)) { throw new IOException("ACADEMY_071_PARTIAL_SEGMENT"); }
			final var preparation = inspectSuccessor(root, program, stage);
			System.setProperty("phantom.academy.campaign", segment);
			final Path selected = course(root);
			checkResume(root, selected);
			AcademyCampaign.inspectLegacyPrefix(root, selected, stage, segment, preparation.predecessor(), args[0].equals("inspect-paused-partial"));
			return;
		}
		if (successor)
		{
			final Path stage = AcademyCampaign.owned(Path.of(args[2]));
			if (args[0].equals("benchmark-plan"))
			{
				AcademyBenchmark071.plan(program, academy(root).resolve("courses/069-course069a"), stage);
				return;
			}
			final var preparation = inspectSuccessor(root, program, stage);
			if (args[0].equals("inspect-successor")) { return; }
			if (args[0].equals("inspect-fit-discovery"))
			{
				AcademyBenchmark071.inspectFitDiscovery(academy(root).resolve("courses/069-course069a"));
				return;
			}
			if (args[0].equals("inspect-warm-scope"))
			{
				try
				{
					AcademyCampaign.loadCatalogueStock(AcademyCampaign.plain(root.resolve(Path.of("L2J_Mobius_CT_2.6_HighFive", "dist", "game"))), true);
					inspectWarmScope(program);
					AcademyBenchmark071.inspectArchivedScope(academy(root).resolve("courses/069-course069a"));
				}
				finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
				return;
			}
			final Path receipt = stage.resolve(SUCCESSOR_PREPARATION);
			if (args[0].equals("prepare-successor")) { AcademyCourseStorage.seal(receipt, preparation.encode(), 2048); }
			if (!preparation.equals(SuccessorPreparation.parse(read(AcademyCampaign.plain(receipt), 2048))))
			{ throw new IOException("ACADEMY_071_PREPARATION_DRIFT"); }
			System.out.printf("ACADEMY_071_PREPARATION_VERIFIED trainer=%s receipt=%s%n", preparation.trainer(), pin(receipt));
			return;
		}
		switch (args[0])
		{
			case "source" -> source(root, program);
			case "catalogue" ->
			{
				try { frozenCatalogue(root, program, source(root, program)); }
				finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
			}
			case "adopt" ->
			{
				try { adopt(root, program); }
				finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
			}
			case "index" -> displayIndex(program, index(program));
			default -> throw new IllegalArgumentException("ACADEMY_070_OPERATION");
		}
	}
}
