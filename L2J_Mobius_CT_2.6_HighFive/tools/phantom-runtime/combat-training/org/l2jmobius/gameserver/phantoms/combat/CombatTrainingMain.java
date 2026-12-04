package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.BATCH;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.plainDirectory;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import com.sun.management.OperatingSystemMXBean;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingCurriculum.Attempt;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingCurriculum.Domain;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingCurriculum.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSharedTraining.ObservedAction;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture.Captured;

/** Single DB-free worker. Durable progress is the shared registry plus immutable campaign recipes. */
public final class CombatTrainingMain
{
	private static final String VERSION = "combat-trainer/045/1";
	private static final long MIB = 1024 * 1024L;
	private static final long MAX_BYTES = 256 * MIB;
	private static final int MAX_PAIRS = 65_536;
	private static final int MAX_SECONDS = 7200;
	private static final int RECIPES_PER_CAMPAIGN = 20;
	private static final int MAX_LINKED_PROPOSALS = 775;
	private static final int MAX_PLANS = PhantomCombatTrainingRegistry.MAX_CAMPAIGNS + MAX_LINKED_PROPOSALS;
	// A 32-pair proof exceeds 1 KiB even without receipts. Reserve additional entries for
	// empty plans, campaign directories, manifests and store/export files under the disk limit.
	private static final long MAX_STORAGE_ENTRIES = MAX_BYTES / 1024 + 4L * MAX_PLANS;
	private static final int MAX_STORAGE_DEPTH = 8;
	// Three bodies across the two linked arms, at most two unique observed moves per body.
	// 192 receipts and their rows, the bounded batch proof, and control file framing fit in this reserve.
	private static final long BATCH_RESERVE = 512 * 1024L;
	private static final OperatingSystemMXBean OS = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
	private static final ProcessHandle SELF = ProcessHandle.current();
	private static final Instant CREATED = SELF.info().startInstant().orElseThrow();

	private record Limits(int seconds, int pairs, long bytes, int campaignPairs, int pace, int workers)
	{
		Limits
		{
			if (seconds < 1 || seconds > MAX_SECONDS || pairs < BATCH || pairs > MAX_PAIRS || pairs % BATCH != 0
				|| bytes < 8 * MIB || bytes > MAX_BYTES || campaignPairs < BATCH
				|| campaignPairs > PhantomCombatTrainingCampaign.MAX_TRIALS || campaignPairs % BATCH != 0 || pace < 0 || pace > 1000
				|| workers < 1 || workers > PhantomCombatTrainingWorkers.MAX_WORKERS)
			{ throw new IllegalArgumentException("TRAINER_LIMITS"); }
		}
	}

	private record Plan(int ordinal, Domain domain, int from, int to, int target, long evidence, UUID boot,
		String manifestHash, int previouslyKnownCells, List<Recipe> recipes, Map<String, Integer> refusals)
	{
		String encode()
		{
			final var text = new StringBuilder(String.join("\t", VERSION, Integer.toString(ordinal), domain.name(),
				Integer.toString(from), Integer.toString(to), Integer.toString(target), Long.toString(evidence),
				boot == null ? "-" : boot.toString(), manifestHash, Integer.toString(previouslyKnownCells))).append('\n');
			recipes.forEach(recipe -> text.append("C\t").append(recipe.encode()).append('\n'));
			refusals.forEach((reason, count) -> text.append("R\t").append(reason).append('\t').append(count).append('\n'));
			final String body = text.toString();
			return body + "sha256\t" + digest(body) + "\n";
		}
	}

	private record Work(Plan plan, PhantomCombatTrainingCampaign campaign) { }
	private record Execution(String key, String band, int classId, int grade, String family, boolean buffed, String role, String action)
	{
		String encode()
		{
			return String.join("\t", key, band, Integer.toString(classId), Integer.toString(grade), family, Boolean.toString(buffed), role, action);
		}
	}
	private record Done(String planHash, int pairs, long receipts, long reusedCells, List<Execution> executions)
	{
		String encode()
		{
			final var text = new StringBuilder(String.join("\t", planHash, Integer.toString(pairs), Long.toString(receipts),
				Long.toString(reusedCells))).append('\n');
			executions.forEach(execution -> text.append(execution.encode()).append('\n'));
			final String body = text.toString();
			return body + "sha256\t" + digest(body) + "\n";
		}
	}

	private final Path _tool, _corpus, _stock, _plans, _status;
	private final String _run, _inputPin, _artifactPin, _fault;
	private final Limits _limits;
	private final boolean _test, _adaptiveRequested, _fullRequested;
	private final int _maximumWorkers;
	private final long _started = System.nanoTime();
	private final List<Plan> _history = new ArrayList<>();
	private final List<Done> _done = new ArrayList<>();
	private final EnumMap<Domain, PhantomCombatSharedTraining> _domains = new EnumMap<>(Domain.class);
	private CombatTrainingCurriculum _curriculum;
	private CombatTrainingAdaptive _adaptive;
	private CombatTrainingFullCourse _fullCourse;
	private Map<String, Object> _frozenCoverage;
	private long _fullBaseBytes, _spaceChecked, _freeBytes, _segmentAt, _segmentPairs;
	private int _segmentsClosed;
	private Map<String, Object> _adaptivePublication;
	private Plan _active;
	private PhantomCombatSharedTraining.Progress _progress;
	private List<Execution> _activeExecutions = List.of();
	private long _runBase = -1, _size, _sizeAt = -1, _captureNanos, _statusAt, _heapPeak, _replayed, _healthAt;
	private long _gsPid, _gsStarted;
	private int _pressure;
	private boolean _lastHealth;
	private int _computeWorkers = 1;
	private String _stop, _lastResumed = "";

	private CombatTrainingMain(Path tool, Path corpus, String run, String inputPin, String artifactPin, Limits limits, boolean test,
		String fault, boolean adaptiveRequested, boolean fullRequested, int maximumWorkers) throws IOException
	{
		_tool = tool.toAbsolutePath().normalize();
		_stock = Path.of(".").toRealPath();
		if (!_tool.equals(_tool.toRealPath()) || !_stock.equals(_tool.resolve("stock")))
		{ throw new IOException("UNOWNED_TRAINER_WORKING_DIRECTORY"); }
		final Path expected = test ? _tool.getParent().resolve("trainer-corpus")
			: _tool.getParent().getParent().resolve("learned/combat-training");
		if (!corpus.equals(expected) || (test ? !Files.isRegularFile(_tool.getParent().resolve(".codex-owned.json"), LinkOption.NOFOLLOW_LINKS)
			: !_tool.getFileName().toString().equals("combat-training") || !_tool.getParent().getFileName().toString().equals("tools")
				|| !_tool.getParent().getParent().getFileName().toString().equals("dist")))
		{ throw new IOException("UNOWNED_TRAINING_ROOT"); }
		_corpus = plainDirectory(corpus, _stock, false);
		final String owner = read(_tool.resolve("owner.txt"), 128);
		if (!owner.matches("[0-9a-f-]{36}\n") || !owner.equals(read(_corpus.resolve("owner.txt"), 128)))
		{ throw new IOException("TRAINER_OWNER_MISMATCH"); }
		if (!inputPin.matches("[a-f0-9]{64}") || !inputPin.equals(read(_tool.resolve("input.sha256"), 128).strip()))
		{ throw new IOException("TRAINER_INPUT_PIN_MISMATCH"); }
		_plans = _corpus.resolve("plans");
		_status = _tool.resolve("trainer-status.json");
		_test = test;
		_adaptiveRequested = adaptiveRequested;
		_fullRequested = fullRequested;
		_maximumWorkers = maximumWorkers;
		_run = UUID.fromString(run).toString();
		_inputPin = inputPin;
		_artifactPin = artifactPin;
		_limits = limits;
		_fault = fault;
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if ((args.length < 14 || args.length > 17) || Runtime.version().feature() != 25 || Runtime.getRuntime().maxMemory() > 2048 * MIB)
			{ throw new IllegalArgumentException("TRAINER_ENTRYPOINT_LIMITS"); }
			final String action = args[0];
			if (!List.of("run", "verify", "compact", "export", "replay").contains(action) || !List.of("test", "pilot").contains(args[5])
				|| !List.of("NONE", "PINNED", "RENAMED", "COMMITTED").contains(args[6]) || (!args[5].equals("test") && !args[6].equals("NONE")))
			{ throw new IllegalArgumentException("TRAINER_ACTION"); }
			final var limits = new Limits(Integer.parseInt(args[7]), Integer.parseInt(args[8]), Long.parseLong(args[9]),
				Integer.parseInt(args[10]), Integer.parseInt(args[11]), args.length >= 16 ? Integer.parseInt(args[15]) : 1);
			final int maximum = args.length == 17 ? Integer.parseInt(args[16]) : limits.workers();
			if (maximum < limits.workers() || maximum > PhantomCombatTrainingWorkers.MAX_WORKERS || Runtime.getRuntime().availableProcessors() < maximum)
			{ throw new IllegalArgumentException("TRAINER_ENTRYPOINT_LIMITS"); }
			final var trainer = new CombatTrainingMain(Path.of(args[1]), Path.of(args[2]), args[3], args[4], args.length >= 15 ? args[14] : null, limits,
				args[5].equals("test"), args[6], args.length >= 16, args.length == 17, maximum);
			trainer._gsPid = Long.parseLong(args[12]);
			trainer._gsStarted = Long.parseLong(args[13]);
			exit = trainer.execute(action);
		}
		catch (Exception | LinkageError | AssertionError error) { error.printStackTrace(System.err); }
		finally { System.exit(exit); }
	}

	private int execute(String action) throws Exception
	{
		final boolean run = action.equals("run");
		if (run) { awaitOperator(); }
		final boolean readOnly = action.equals("verify") || action.equals("replay");
		final var options = run ? java.util.Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
			: !readOnly ? java.util.Set.of(StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
				: java.util.Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
		try (var channel = FileChannel.open(_tool.resolve("trainer.lock"), options);
			var lock = channel.tryLock(0, Long.MAX_VALUE, readOnly))
		{
			if (lock == null) { throw new IOException("TRAINER_ALREADY_RUNNING"); }
			checkArtifact(action);
			// Compact and Export hold the same exclusive lock as the trainer worker.
			final var rootLogger = Logger.getLogger("");
			for (var old : rootLogger.getHandlers()) { rootLogger.removeHandler(old); }
			final var log = new FileHandler(_tool.resolve("trainer-%g.log").toString(), (int) MIB, 2, true);
			log.setFormatter(new SimpleFormatter());
			rootLogger.addHandler(log);
			try
			{
				if (run) { status("STARTING", null, true); }
				final long captured = System.nanoTime();
				StockCombatTrainingCapture.start(_stock);
				_curriculum = new CombatTrainingCurriculum(_stock);
				_domains.put(Domain.GRADED, PhantomCombatSharedTraining.graded(_corpus.resolve("graded"), _stock, _curriculum.generator));
				_domains.put(Domain.LINKED, PhantomCombatSharedTraining.linked(_corpus.resolve("linked"), _stock, _curriculum.linked));
				_captureNanos += System.nanoTime() - captured;
				pinInputs(run);
				loadHistory(run);
				final var exact = verifyHistory(run);
				if (!run)
				{
					openAdaptive(exact, false);
					openFullCourse(false);
					if (action.equals("replay"))
					{
						if (_fullCourse == null) { throw new IOException("COURSE_REPLAY_REQUIRES_FULL_PLAN"); }
						final int ordinal = Integer.parseInt(System.getProperty("phantom.course.auditFixture", "-1"));
						System.out.println(json(_fullCourse.replay(ordinal, this::readCourseRecipe)));
					}
					else if (action.equals("export"))
					{
						if (_fullCourse != null) { System.out.println(json(publishFull())); }
						else if (_adaptive == null) { export(exact); }
						else { System.out.println(json(publishAdaptive())); }
					}
					else { verify(action.equals("compact"), exact); }
					return 0;
				}
				train(exact);
				status(_stop.equals("CURRICULUM_COMPLETE") || _stop.equals("COURSE_COMPLETE") ? "COMPLETE" : _stop.equals("REGISTRY_CAPACITY") ? "SATURATED"
					: _stop.startsWith("ADAPTIVE_") || _stop.startsWith("COURSE_") ? "TERMINAL" : "PAUSED", _stop, true);
				return 0;
			}
			catch (Exception | LinkageError | AssertionError error)
			{
				rootLogger.log(Level.SEVERE, "Combat trainer fault", error);
				if (run) { status("FAULT", CombatTrainingCurriculum.reason(error.getMessage()), true); }
				else { System.err.println(error.getMessage()); }
				return 1;
			}
			finally
			{
				ThreadPool.shutdown();
				log.close();
			}
		}
	}

	private void checkArtifact(String action) throws IOException
	{
		final Path active = _tool.resolve("active-generation.tsv");
		if (_artifactPin == null)
		{
			if (action.equals("export") || Files.exists(active, LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("TRAINER_ARTIFACT_GENERATION_REQUIRED"); }
			return;
		}
		if (!_artifactPin.matches("[a-f0-9]{64}")) { throw new IOException("TRAINER_ARTIFACT_PIN_MISMATCH"); }
		final Path generation = plainDirectory(_tool.resolve("generations").resolve(_artifactPin), _stock, false);
		if (!_artifactPin.equals(digest(read(generation.resolve("artifacts.tsv"), 8192))))
		{ throw new IOException("TRAINER_ARTIFACT_PIN_MISMATCH"); }
		if (!action.equals("verify"))
		{
			final String lineage = digest(read(generation.resolve("upgrade.json"), 65536));
			final String marker = read(active, 256);
			final String identity = "\t" + _artifactPin + "\t" + lineage + "\n";
			if (!marker.equals("combat-trainer-active/049/2" + identity)
				&& (_fullRequested || !marker.equals("combat-trainer-active/049/1" + identity))
				&& (_adaptiveRequested || !marker.equals("combat-trainer-active/048/1" + identity)))
			{ throw new IOException("TRAINER_ARTIFACT_GENERATION_MISMATCH"); }
		}
	}

	private void awaitOperator() throws IOException, InterruptedException
	{
		final Path permit = _tool.resolve("ready-" + _run);
		final long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < deadline)
		{
			if (Files.exists(permit, LinkOption.NOFOLLOW_LINKS))
			{
				if (!read(permit, 128).equals(_run + "\n" + SELF.pid() + "\n")) { throw new IOException("TRAINER_OPERATOR_PERMIT"); }
				Files.delete(permit);
				return;
			}
			Thread.sleep(50);
		}
		throw new IOException("TRAINER_OPERATOR_TIMEOUT");
	}

	private void pinInputs(boolean create) throws IOException
	{
		final String policy = VERSION + "\n" + _inputPin + "\n" + CombatTrainingCurriculum.SEED + "\n"
			+ _domains.get(Domain.GRADED).domainFingerprint() + "\n" + _domains.get(Domain.LINKED).domainFingerprint() + "\n";
		final Path pin = _corpus.resolve("inputs.tsv");
		if (create && Files.notExists(pin, LinkOption.NOFOLLOW_LINKS))
		{
			try (var files = Files.list(_corpus))
			{
				if (files.anyMatch(file -> !file.getFileName().toString().equals("owner.txt"))) { throw new IOException("FOREIGN_CORPUS_CONTENT"); }
			}
			atomicWrite(pin, policy);
		}
		if (!policy.equals(read(pin, 1024))) { throw new IOException("PINNED_STOCK_OR_MODEL_CHANGED"); }
		final Path proposals = _corpus.resolve("proposals.tsv");
		final String index = _curriculum.proposalIndex();
		if (create && Files.notExists(proposals, LinkOption.NOFOLLOW_LINKS)) { atomicWrite(proposals, index, 2 * (int) MIB, false); }
		if (!index.equals(read(proposals, 2 * (int) MIB))) { throw new IOException("CURRICULUM_PROPOSAL_MISMATCH"); }
	}

	private static String planName(int ordinal, String suffix)
	{
		return String.format(java.util.Locale.ROOT, "%03d.%s", ordinal, suffix);
	}

	static int planOrdinal(String name) throws IOException
	{
		if (!name.matches("[0-9]{3,4}\\.(plan|done)(\\.new)?")) { throw new IOException("FOREIGN_CAMPAIGN_FILE"); }
		final int dot = name.indexOf('.');
		final int ordinal = Integer.parseInt(name.substring(0, dot));
		if (ordinal >= MAX_PLANS || !planName(ordinal, name.substring(dot + 1)).equals(name))
		{ throw new IOException("NONCANONICAL_CAMPAIGN_ORDINAL"); }
		return ordinal;
	}

	private Path planPath(int ordinal, String extension) { return _plans.resolve(planName(ordinal, extension)); }

	private void loadHistory(boolean create) throws IOException
	{
		plainDirectory(_plans, _stock, create);
		final int graded = _curriculum.candidates(Domain.GRADED).size(), linked = _curriculum.candidates(Domain.LINKED).size();
		if (graded > PhantomCombatTrainingRegistry.MAX_CAMPAIGNS || linked > MAX_LINKED_PROPOSALS)
		{ throw new IOException("CURRICULUM_EXCEEDS_TRAINER_CAPACITY"); }
		final int planLimit = graded + linked;
		final var cursors = new EnumMap<Domain, Integer>(Domain.class);
		for (int i = 0; i < planLimit; i++)
		{
			if (Files.notExists(planPath(i, "plan"), LinkOption.NOFOLLOW_LINKS)) { break; }
			final Plan plan = parsePlan(read(planPath(i, "plan"), 64 * 1024), i);
			if (plan.from() != cursors.getOrDefault(plan.domain(), 0) || _active != null)
			{ throw new IOException("CAMPAIGN_SEQUENCE_MISMATCH"); }
			cursors.put(plan.domain(), plan.to());
			_history.add(plan);
			if (Files.notExists(planPath(i, "done"), LinkOption.NOFOLLOW_LINKS)) { _active = plan; }
			else
			{
				final Done done = parseDone(read(planPath(i, "done"), 64 * 1024));
				if (!digest(plan.encode()).equals(done.planHash()) || done.pairs() != plan.target() || done.receipts() < 0)
				{ throw new IOException("COMPLETE_CAMPAIGN_MISMATCH"); }
				_done.add(done);
			}
		}
		try (var files = Files.list(_plans))
		{
			int count = 0;
			for (var paths = files.iterator(); paths.hasNext();)
			{
				final Path file = paths.next();
				if (++count > 2 * planLimit + 1 || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
				{ throw new IOException("FOREIGN_CAMPAIGN_FILE"); }
				final String name = file.getFileName().toString();
				final int ordinal = planOrdinal(name);
				final boolean admitted = switch (name.substring(name.indexOf('.') + 1))
				{
					case "plan" -> ordinal < _history.size();
					case "done" -> ordinal < _done.size();
					case "plan.new" -> _active == null && ordinal == _history.size() && ordinal < planLimit;
					case "done.new" -> _active != null && ordinal == _active.ordinal();
					default -> false;
				};
				if (!admitted) { throw new IOException("CAMPAIGN_SEQUENCE_GAP"); }
			}
		}
	}

	private Plan parsePlan(String text, int ordinal) throws IOException
	{
		final var lines = text.lines().toList();
		final String[] fields = lines.getFirst().split("\t", -1);
		if (fields.length != 10 || !fields[0].equals(VERSION) || Integer.parseInt(fields[1]) != ordinal) { throw new IOException("BAD_CAMPAIGN_PLAN"); }
		final Domain domain = Domain.valueOf(fields[2]);
		final int from = Integer.parseInt(fields[3]), to = Integer.parseInt(fields[4]), target = Integer.parseInt(fields[5]);
		final long time = Long.parseLong(fields[6]);
		final UUID boot = fields[7].equals("-") ? null : UUID.fromString(fields[7]);
		final int previouslyKnown = Integer.parseInt(fields[9]);
		final var recipes = new ArrayList<Recipe>();
		final Map<String, Integer> refusals = new TreeMap<>();
		for (String line : lines.subList(1, lines.size() - 1))
		{
			final var row = line.split("\t", -1);
			if (row.length == 5 && row[0].equals("C") && row[4].matches("[a-f0-9]{64}"))
			{ recipes.add(new Recipe(Integer.parseInt(row[1]), Integer.parseInt(row[2]), Integer.parseInt(row[3]), row[4])); }
			else if (row.length == 3 && row[0].equals("R") && row[1].matches("[A-Z][A-Z0-9_]{2,72}") && Integer.parseInt(row[2]) > 0)
			{ refusals.put(row[1], Integer.parseInt(row[2])); }
			else { throw new IOException("BAD_CAMPAIGN_RECIPE"); }
		}
		PhantomCombatTrainingCampaign.validateTarget(target);
		if (from < 0 || from >= to || to > _curriculum.candidates(domain).size() || time <= 0 || previouslyKnown < 0 || previouslyKnown > 64
			|| recipes.size() > RECIPES_PER_CAMPAIGN || recipes.stream().anyMatch(r -> r.index() < from || r.index() >= to)
			|| (boot == null ? target != 0 || !recipes.isEmpty() || !fields[8].equals("-")
				: target == 0 || recipes.isEmpty() || !fields[8].matches("[a-f0-9]{64}")))
		{ throw new IOException("BAD_CAMPAIGN_BOUNDS"); }
		final var plan = new Plan(ordinal, domain, from, to, target, time, boot, fields[8], previouslyKnown, List.copyOf(recipes), refusals);
		if (!plan.encode().equals(text)) { throw new IOException("CAMPAIGN_PLAN_CHECKSUM"); }
		return plan;
	}

	private static Done parseDone(String text) throws IOException
	{
		final var lines = text.lines().toList();
		final var fields = lines.getFirst().split("\t", -1);
		final var executions = lines.subList(1, lines.size() - 1).stream().map(line ->
		{
			final var values = line.split("\t", -1);
			return new Execution(values[0], values[1], Integer.parseInt(values[2]), Integer.parseInt(values[3]),
				values[4], Boolean.parseBoolean(values[5]), values[6], values[7]);
		}).toList();
		final var done = new Done(fields[0], Integer.parseInt(fields[1]), Long.parseLong(fields[2]), Long.parseLong(fields[3]), executions);
		if (!done.encode().equals(text)) { throw new IOException("CAMPAIGN_DONE_CHECKSUM"); }
		return done;
	}

	private void train(Map<Domain, PhantomCombatSharedTraining.Verification> exact) throws Exception
	{
		_computeWorkers = _limits.workers();
		try (var workers = new PhantomCombatTrainingWorkers(_maximumWorkers))
		{
			if (_fullRequested) { trainFull(exact, workers); return; }
			if (!_adaptiveRequested) { train(workers); return; }
			openAdaptive(exact, false);
			if (_adaptive == null)
			{
				if (!legacyExhausted())
				{
					train(workers);
					if (!"CURRICULUM_COMPLETE".equals(_stop)) { return; }
					exact = verifyHistory(false);
				}
				_stop = adaptiveBoundary(0);
				if (_stop != null) { return; }
				openAdaptive(exact, true);
			}
			_runBase = pairs() + _adaptive.pairs();
			status("RUNNING", null, true);
			_stop = _adaptive.run(workers, () -> _computeWorkers, this::adaptiveBoundary, () -> status("RUNNING", null, false));
			if ("CURRICULUM_COMPLETE".equals(_stop) || _stop.startsWith("ADAPTIVE_"))
			{
				try { _adaptivePublication = publishAdaptive(); }
				catch (IOException | IllegalArgumentException failure)
				{
					_adaptivePublication = Map.of("state", "FAILED", "reason", CombatTrainingCurriculum.reason(failure.getMessage()));
				}
			}
		}
	}

	private void trainFull(Map<Domain, PhantomCombatSharedTraining.Verification> exact, PhantomCombatTrainingWorkers workers) throws Exception
	{
		openAdaptive(exact, false);
		if (!legacyExhausted() || _adaptive == null) { throw new IOException("COURSE_REQUIRES_EXISTING_049_LINEAGE"); }
		_frozenCoverage = new TreeMap<>();
		coverage(_frozenCoverage);
		_fullBaseBytes = bytes(_corpus);
		openFullCourse(true);
		_fullBaseBytes = bytes(_corpus) - _fullCourse.storage();
		_segmentAt = System.nanoTime();
		_segmentPairs = _fullCourse.pairs();
		_runBase = pairs() + _segmentPairs;
		status("RUNNING", null, true);
		_stop = _fullCourse.run(workers, () -> _computeWorkers, this::readCourseRecipe, this::courseBoundary, () -> status("RUNNING", null, false));
		if (_stop.startsWith("COURSE_"))
		{
			try { _adaptivePublication = publishFull(); }
			catch (IOException | IllegalArgumentException failure)
			{
				_adaptivePublication = Map.of("state", "FAILED", "reason", CombatTrainingCurriculum.reason(failure.getMessage()));
			}
		}
	}

	private void openFullCourse(boolean create) throws IOException
	{
		if (!create && Files.notExists(_corpus.resolve(CombatTrainingFullCourse.DIRECTORY), LinkOption.NOFOLLOW_LINKS)) { return; }
		if (_adaptive == null) { throw new IOException("COURSE_REQUIRES_PREVIOUS_ADAPTIVE_PLAN"); }
		final Path prior = _corpus.resolve("adaptive-049");
		final var binding = new StringBuilder(_inputPin).append('\n');
		for (String name : List.of("plan.tsv", "checkpoint.tsv", "terminal.tsv"))
		{
			binding.append(name).append('\t').append(digest(read(prior.resolve(name), CombatTrainingAdaptive.CHECKPOINT_RESERVE))).append('\n');
		}
		final var refs = new ArrayList<CombatTrainingFullCourse.Ref>();
		final var fingerprints = new HashSet<String>();
		final var refuses = new StringBuilder();
		int missed = 0, repeated = 0;
		for (Plan plan : _history)
		{
			binding.append(digest(plan.encode())).append('\n');
			missed += plan.to() - plan.from() - plan.recipes().size();
			refuses.append(plan.domain()).append('\t').append(plan.ordinal()).append('\t')
				.append(plan.from()).append('\t').append(plan.to()).append('\t').append(new TreeMap<>(plan.refusals())).append('\n');
			for (Recipe recipe : plan.recipes())
			{
				if (fingerprints.add(plan.domain() + "/" + recipe.fingerprint()))
				{ refs.add(new CombatTrainingFullCourse.Ref(plan.domain(), plan.ordinal(), recipe.index(), recipe.fingerprint())); }
				else { repeated++; }
			}
		}
		final var inventory = new CombatTrainingFullCourse.Inventory(refs, _curriculum.candidates(Domain.GRADED).size(),
			_curriculum.candidates(Domain.LINKED).size(), missed, repeated, digest(refuses.toString()));
		_fullCourse = CombatTrainingFullCourse.open(_corpus, _stock, digest(binding.toString()), inventory, _adaptive.terminalCells(),
			_limits.bytes(), Clock.systemUTC(), create);
	}

	private Captured readCourseRecipe(CombatTrainingFullCourse.Ref reference) throws Exception
	{
		final Plan plan = _history.get(reference.plan());
		if (plan.domain() != reference.domain()) { throw new IOException("COURSE_RECIPE_DOMAIN"); }
		for (Recipe recipe : plan.recipes())
		{
			if (recipe.index() == reference.recipe() && recipe.fingerprint().equals(reference.fingerprint()))
			{ return recreateFixture(plan, recipe); }
		}
		throw new IOException("COURSE_RECIPE_MISMATCH");
	}

	private String courseBoundary(int count) throws IOException
	{
		final String before = courseDisk();
		if (before != null) { return before; }
		if (Files.exists(_tool.resolve("stop-" + _run), LinkOption.NOFOLLOW_LINKS)) { return "STOP_REQUESTED"; }
		boolean waited = false;
		while (!_test && !healthy())
		{
			if (!sameGameServer()) { return "BARTZ_OWNER_CHANGED"; }
			if (Files.exists(_tool.resolve("stop-" + _run), LinkOption.NOFOLLOW_LINKS)) { return "STOP_REQUESTED"; }
			if (!_fullCourse.withinDeadline()) { return "COURSE_DEADLINE"; }
			waited = true;
			status("PAUSED", "BARTZ_RESOURCE_PRESSURE_OR_STALE_STATUS", true);
			try { Thread.sleep(2_000); }
			catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return "TRAINER_INTERRUPTED"; }
		}
		if (waited)
		{
			if (!sameGameServer()) { return "BARTZ_OWNER_CHANGED"; }
			if (Files.exists(_tool.resolve("stop-" + _run), LinkOption.NOFOLLOW_LINKS)) { return "STOP_REQUESTED"; }
			final String after = courseDisk();
			if (after != null) { return after; }
		}
		final long now = System.nanoTime();
		if (now - _segmentAt >= Duration.ofSeconds(_limits.seconds()).toNanos() || _fullCourse.pairs() - _segmentPairs + count > _limits.pairs())
		{
			_segmentsClosed++;
			_segmentAt = now;
			_segmentPairs = _fullCourse.pairs();
		}
		if (count > 0) { pace(); }
		return null;
	}

	private String courseDisk() throws IOException
	{
		final long size = _fullBaseBytes + _fullCourse.storage();
		final long now = System.nanoTime();
		if (now - _spaceChecked >= Duration.ofSeconds(5).toNanos() || _spaceChecked == 0)
		{
			_freeBytes = Files.getFileStore(_corpus).getUsableSpace();
			_spaceChecked = now;
		}
		if (_freeBytes < 512 * MIB + size) { return "LOW_DISK"; }
		// The largest v3 stock envelope measured under its wire bounds was below 5 MiB.
		if (size * 2 + 2L * CombatTrainingCourseLedger.MAX_FRAME_BYTES + 16 * MIB >= adaptiveDiskLimit()) { return "DISK_BUDGET"; }
		return null;
	}

	private boolean legacyExhausted()
	{
		return _active == null && java.util.Arrays.stream(Domain.values()).allMatch(domain ->
			_history.stream().filter(plan -> plan.domain() == domain).mapToInt(Plan::to).max().orElse(0) == _curriculum.candidates(domain).size());
	}

	private void openAdaptive(Map<Domain, PhantomCombatSharedTraining.Verification> exact, boolean create) throws Exception
	{
		if (!create && Files.notExists(_corpus.resolve("adaptive-049"), LinkOption.NOFOLLOW_LINKS)) { return; }
		if (!legacyExhausted() || exact.size() != Domain.values().length || exact.values().stream().anyMatch(PhantomCombatSharedTraining.Verification::pending))
		{ throw new IOException("ADAPTIVE_REQUIRES_CLOSED_LEGACY_COURSE"); }
		final var binding = new StringBuilder(_inputPin).append('\n');
		for (Domain domain : Domain.values())
		{
			final var proof = exact.get(domain);
			binding.append(_domains.get(domain).domainFingerprint()).append('\t').append(proof.registryId()).append('\t')
				.append(proof.storeFingerprint()).append('\t').append(proof.storeLineage()).append('\t')
				.append(proof.proofDigest()).append('\t').append(proof.receiptDigest()).append('\t').append(proof.pairs()).append('\n');
		}
		final long before = System.nanoTime();
		_adaptive = CombatTrainingAdaptive.open(_corpus, _stock, digest(binding.toString()), Math.min(_limits.pairs(), CombatTrainingAdaptive.MAX_BLOCKS),
			_limits.bytes(), Clock.systemUTC(), create, this::selectAdaptiveFixtures, this::openAdaptiveFixture);
		_captureNanos += System.nanoTime() - before;
	}

	private List<CombatTrainingAdaptive.Candidate> selectAdaptiveFixtures() throws Exception
	{
		final var selected = new ArrayList<CombatTrainingAdaptive.Candidate>();
		final var seen = new HashSet<String>();
		final var scenes = new HashSet<PhantomSimTactics.Scene>();
		int attempts = 0;
		for (Plan plan : _history)
		{
			if (plan.domain() != Domain.GRADED || plan.ordinal() >= _done.size()) { continue; }
			for (Recipe recipe : plan.recipes())
			{
				final var actor = _curriculum.actor(_curriculum.candidates(Domain.GRADED).get(recipe.index()));
				if (actor.level() > 40 || !seen.add(recipe.fingerprint())) { continue; }
				if (++attempts > 60 || selected.size() == CombatTrainingAdaptive.MAX_FIXTURES) { return List.copyOf(selected); }
				if (_done.get(plan.ordinal()).executions().stream().noneMatch(execution -> execution.key().startsWith(recipe.fingerprint() + "/")
					&& !"BASIC_ATTACK".equals(execution.action()))) { continue; }
				final var fixture = recreateFixture(plan, recipe).solo();
				if (fixture.buff() == null && !fixture.skills().isEmpty() && fixture.skills().size() < CombatTrainingAdaptive.MAX_ACTIONS
					&& fixture.basic().ammunitionItem() == 0 && scenes.add(PhantomSimTactics.capture(fixture, fixture.move(-1))))
				{
					final var id = new CombatTrainingAdaptive.FixtureId(plan.ordinal(), recipe.index(), fixture.fingerprint());
					selected.add(new CombatTrainingAdaptive.Candidate(id, fixture));
				}
			}
		}
		return List.copyOf(selected);
	}

	private CombatTrainingAdaptive.Candidate openAdaptiveFixture(CombatTrainingAdaptive.FixtureId id) throws Exception
	{
		if (id.plan() < 0 || id.plan() >= _done.size()) { throw new IOException("ADAPTIVE_LEGACY_PLAN"); }
		final Plan plan = _history.get(id.plan());
		if (plan.domain() != Domain.GRADED) { throw new IOException("ADAPTIVE_LEGACY_DOMAIN"); }
		for (Recipe recipe : plan.recipes())
		{
			if (recipe.index() == id.recipe() && recipe.fingerprint().equals(id.fingerprint()))
			{ return new CombatTrainingAdaptive.Candidate(id, recreateFixture(plan, recipe).solo()); }
		}
		throw new IOException("ADAPTIVE_LEGACY_RECIPE");
	}

	private String adaptiveBoundary(int count) throws IOException
	{
		final long size = bytes(_corpus);
		if (Files.getFileStore(_corpus).getUsableSpace() < 512 * MIB + size) { return "LOW_DISK"; }
		if (size * 2 + 2 * CombatTrainingAdaptive.CHECKPOINT_RESERVE >= adaptiveDiskLimit()) { return "DISK_BUDGET"; }
		if (Files.exists(_tool.resolve("stop-" + _run), LinkOption.NOFOLLOW_LINKS)) { return "STOP_REQUESTED"; }
		if (System.nanoTime() - _started >= Duration.ofSeconds(_limits.seconds()).toNanos()) { return "TIME_BUDGET"; }
		if (_adaptive != null && _runBase >= 0 && pairs() + _adaptive.pairs() - _runBase + count > _limits.pairs()) { return "PAIR_BUDGET"; }
		if (!_test && !healthy()) { return "BARTZ_RESOURCE_PRESSURE_OR_STALE_STATUS"; }
		pace();
		return null;
	}

	private void train(PhantomCombatTrainingWorkers workers) throws Exception
	{
		if (_active != null && _active.boot() != null) { _lastResumed = _active.boot().toString(); }
		while (true)
		{
			if (_active == null && !budget(false)) { return; }
			final Work work = _active == null ? nextWork() : recreate(_active);
			if (work == null) { return; }
			final var plan = work.plan();
			if (_active == null)
			{
				atomicWrite(planPath(plan.ordinal(), "plan"), plan.encode(), 64 * 1024, false);
				_history.add(plan);
				_active = plan;
			}
			if (work.campaign() == null) { finish(new Done(digest(plan.encode()), 0, 0, 0, List.of())); continue; }
			final var result = _domains.get(plan.domain()).train(work.campaign(), plan.target(), progress ->
			{
				_progress = progress;
				if (_runBase < 0) { _runBase = pairs(); }
				if (System.nanoTime() - _statusAt > 1_000_000_000L || progress.cursor() == plan.target())
				{
					_activeExecutions = executions(work.campaign(), progress.observations());
					status("RUNNING", null, false);
				}
				if (progress.cursor() == plan.target() && !progress.pending()) { return true; }
				if (!budget(progress.pending())) { return false; }
				pace();
				return true;
			}, phase ->
			{
				if (phase.name().equals(_fault)) { throw new IOException("TEST_INTERRUPTED_" + phase); }
			}, workers, () -> _computeWorkers);
			_activeExecutions = executions(work.campaign(), _progress.observations());
			if (result.trials() != plan.target()) { return; }
			_replayed += result.replayedSamples();
			finish(new Done(digest(plan.encode()), result.trials(), result.campaignReceipts(), plan.previouslyKnownCells(), _activeExecutions));
		}
	}

	private void finish(Done done) throws IOException
	{
		atomicWrite(planPath(_active.ordinal(), "done"), done.encode(), 64 * 1024, false);
		_done.add(done);
		_active = null;
		_progress = null;
		_activeExecutions = List.of();
		status("RUNNING", null, true);
	}

	private Work nextWork() throws Exception
	{
		final int ordinal = _history.size();
		final Domain preferred = ordinal % 5 == 1 ? Domain.LINKED : Domain.GRADED;
		Domain domain = preferred;
		for (int pass = 0; pass < 2; pass++, domain = domain == Domain.GRADED ? Domain.LINKED : Domain.GRADED)
		{
			final Domain current = domain;
			final var history = _history.stream().filter(plan -> plan.domain() == current).toList();
			final int from = history.isEmpty() ? 0 : history.getLast().to();
			if (from >= _curriculum.candidates(domain).size()) { continue; }
			return capturePlan(ordinal, domain, from);
		}
		_stop = "CURRICULUM_COMPLETE";
		return null;
	}

	private Work capturePlan(int ordinal, Domain domain, int from) throws Exception
	{
		final long started = System.nanoTime();
		final long evidence = Instant.now().toEpochMilli();
		final var captured = new ArrayList<Captured>();
		final var recipes = new ArrayList<Recipe>();
		final Map<String, Integer> refusals = new TreeMap<>();
		final var fingerprints = new HashSet<String>();
		int cellCount = 0, index = from;
		final int end = Math.min(_curriculum.candidates(domain).size(), from + RECIPES_PER_CAMPAIGN);
		for (; index < end && budget(false); index++)
		{
			final Attempt attempt = _curriculum.attempt(domain, index);
			if (attempt.recipe() == null)
			{
				attempt.refusals().forEach(reason -> refusals.merge(reason, 1, Integer::sum));
				continue;
			}
			final int count = CombatTrainingCurriculum.cells(attempt.fixture());
			if (count > 64) { refusals.merge("FIXTURE_CELL_LIMIT", 1, Integer::sum); continue; }
			if (cellCount + count > 64) { break; }
			attempt.refusals().forEach(reason -> refusals.merge(reason, 1, Integer::sum));
			if (!fingerprints.add(attempt.recipe().fingerprint())) { refusals.merge("REPEATED_FIXTURE", 1, Integer::sum); continue; }
			recipes.add(attempt.recipe());
			captured.add(attempt.fixture());
			cellCount += count;
		}
		_captureNanos += System.nanoTime() - started;
		if (index == from) { return null; }
		final var campaign = captured.isEmpty() ? null : campaign(domain, ordinal, evidence, captured);
		final var prior = campaign == null ? new PhantomCombatSharedTraining.Planning(0, 0) : _domains.get(domain).coverageBeforeAdmission(campaign);
		final int desired = (int) Math.max(BATCH, (prior.missingEpisodes() + BATCH - 1) / BATCH * BATCH);
		final int target = campaign == null ? 0 : Math.min(_limits.campaignPairs(), desired);
		final var plan = new Plan(ordinal, domain, from, index, target, evidence, campaign == null ? null : campaign.boot(),
			campaign == null ? "-" : digest(campaign.manifest()), prior.knownCells(), List.copyOf(recipes), refusals);
		return new Work(plan, campaign);
	}

	private Work recreate(Plan plan) throws Exception
	{
		if (plan.boot() == null) { return new Work(plan, null); }
		final long started = System.nanoTime();
		final var fixtures = new ArrayList<Captured>();
		for (Recipe recipe : plan.recipes()) { fixtures.add(recreateFixture(plan, recipe)); }
		final var campaign = campaign(plan.domain(), plan.ordinal(), plan.evidence(), fixtures);
		if (!plan.boot().equals(campaign.boot()) || !plan.manifestHash().equals(digest(campaign.manifest())))
		{ throw new IOException("PINNED_CAMPAIGN_MISMATCH"); }
		_captureNanos += System.nanoTime() - started;
		return new Work(plan, campaign);
	}

	private Captured recreateFixture(Plan plan, Recipe recipe) throws Exception
	{
		// The 045 recipe predates a day/night field. The old fixture hash selects the exact
		// native context, including time-conditioned passives such as Shadow Sense.
		try { return ConditionGameTime.withStockCaptureNight(false, () -> _curriculum.recreate(plan.domain(), recipe)); }
		catch (IOException day)
		{
			if (!"PINNED_FIXTURE_MISMATCH".equals(day.getMessage())) { throw day; }
		}
		try { return ConditionGameTime.withStockCaptureNight(true, () -> _curriculum.recreate(plan.domain(), recipe)); }
		catch (IOException night)
		{
			if (!"PINNED_FIXTURE_MISMATCH".equals(night.getMessage())) { throw night; }
			throw new IOException("PINNED_FIXTURE_MISMATCH plan=" + plan.ordinal() + " domain=" + plan.domain() + " recipe=" + recipe.index(), night);
		}
	}

	private PhantomCombatTrainingCampaign campaign(Domain domain, int ordinal, long evidence, List<Captured> fixtures)
	{
		final long seed = new java.util.SplittableRandom(CombatTrainingCurriculum.SEED ^ ordinal).nextLong();
		return domain == Domain.GRADED ? new PhantomCombatTrainingCampaign(_curriculum.generator, fixtures.stream().map(Captured::solo).toList(), seed, evidence)
			: new PhantomCombatTrainingCampaign(_curriculum.linked, fixtures.stream().map(Captured::linked).toList(), seed, evidence);
	}

	private static List<Execution> executions(PhantomCombatTrainingCampaign campaign, Set<ObservedAction> observations)
	{
		return observations.stream().sorted(Comparator.comparingInt(ObservedAction::cell).thenComparingInt(ObservedAction::actor)
			.thenComparingLong(ObservedAction::action)).map(observed ->
		{
			final var cell = campaign.cells().get(observed.cell());
			final var solo = cell.fixture();
			final var actor = solo.actor();
			final var weapon = (Weapon) ItemData.getInstance().getTemplate(actor.weapon());
			final String role = cell.linked() == null ? "OWNER" : PhantomCombatKnowledge.Subject.values()[observed.actor() % 8].name();
			final long action = observed.action();
			final String rank = action < 0 ? "BASIC_ATTACK" : (action >>> 32) + ":" + (int) action;
			return new Execution(cell.fingerprint() + "/" + role + "/" + action, actor.classId() + "/" + actor.band(), actor.classId(),
				weapon.getCrystalType().getLevel(), weapon.getItemType().name(), solo.buff() != null, role, rank);
		}).distinct().toList();
	}

	private Map<Domain, PhantomCombatSharedTraining.Verification> verifyHistory(boolean recover) throws IOException
	{
		final var exact = new EnumMap<Domain, PhantomCombatSharedTraining.Verification>(Domain.class);
		for (Domain domain : Domain.values())
		{
			final var remaining = new java.util.HashMap<UUID, PhantomCombatSharedTraining.CampaignProof>();
			if (Files.exists(domainPath(domain), LinkOption.NOFOLLOW_LINKS))
			{
				final var verified = verifyDomain(domain, recover);
				exact.put(domain, verified);
				verified.proofs().forEach(proof -> remaining.put(proof.boot(), proof));
			}
			for (Plan plan : _history)
			{
				if (plan.domain() != domain || plan.boot() == null) { continue; }
				final var proof = remaining.remove(plan.boot());
				final boolean finished = plan.ordinal() < _done.size();
				if (proof == null && !finished) { continue; } // Interrupted after plan pin and before registry admission.
				if (proof == null || !proof.manifestHash().equals(plan.manifestHash()) || proof.cursor() > plan.target()
					|| proof.pending() && proof.cursor() + BATCH > plan.target()
					|| finished && (proof.pending() || proof.cursor() != plan.target() || proof.receipts() != _done.get(plan.ordinal()).receipts()))
				{ throw new IOException("CURRICULUM_REGISTRY_MISMATCH"); }
			}
			if (!remaining.isEmpty()) { throw new IOException("CURRICULUM_ORPHAN_CAMPAIGN"); }
		}
		return exact;
	}

	private PhantomCombatSharedTraining.Verification verifyDomain(Domain domain, boolean recover) throws IOException
	{
		final var corpus = _domains.get(domain);
		try { return corpus.verify(); }
		catch (IOException coldFailure)
		{
			if (!recover || _active == null || _active.domain() != domain || _active.boot() == null
				|| bytes(_corpus) * 2 + 2 * BATCH_RESERVE >= _limits.bytes()
				|| Files.getFileStore(_corpus).getUsableSpace() < 512 * MIB) { throw coldFailure; }
			return corpus.verifyRecovering(_active.boot(), _active.manifestHash(), _active.target());
		}
	}

	private Path domainPath(Domain domain)
	{
		return _corpus.resolve(domain.name().toLowerCase(java.util.Locale.ROOT));
	}

	private void verify(boolean compact, Map<Domain, PhantomCombatSharedTraining.Verification> exact) throws IOException
	{
		final var verified = new TreeMap<String, Object>();
		final var identities = new TreeMap<String, Object>();
		long receipts = 0, pairs = 0;
		boolean pending = false;
		if (compact && (bytes(_corpus) * 2 + MIB > _limits.bytes() || Files.getFileStore(_corpus).getUsableSpace() < 512 * MIB))
		{ throw new IOException("COMPACTION_BUDGET"); }
		for (var entry : exact.entrySet())
		{
			final Path root = domainPath(entry.getKey());
			final var before = entry.getValue();
			PhantomCombatSharedTraining.Verification current = before;
			if (compact)
			{
				if (before.pending()) { throw new IOException("COMPACTION_REQUIRES_CLEAN_BOUNDARY"); }
				final var domain = _domains.get(entry.getKey());
				domain.compact();
				current = domain.verify();
				if (!before.matchesAfterCompaction(current)) { throw new IOException("COMPACTION_CHANGED_EXACT_RECEIPTS"); }
			}
			receipts += before.receipts();
			pairs += before.pairs();
			pending |= before.pending();
			verified.put(entry.getKey().name(), Map.of("pairs", before.pairs(), "receipts", before.receipts(),
				"campaigns", before.campaigns(), "pending", before.pending(), "receiptDigest", before.receiptDigest(), "bytes", bytes(root)));
			identities.put(entry.getKey().name(), Map.of("registryId", current.registryId().toString(), "storeFingerprint", current.storeFingerprint(),
				"storeLineage", java.util.Objects.toString(current.storeLineage(), "unpacked"), "proofDigest", current.proofDigest()));
		}
		final var result = new TreeMap<String, Object>(Map.of("pairs", pairs, "receipts", receipts, "pending", pending, "domains", verified,
			"identities", identities, "plans", _history.size(), "done", _done.size(), "bytes", bytes(_corpus)));
		if (_adaptive != null) { result.put("adaptive", _adaptive.status(true)); }
		if (_fullCourse != null) { result.put("fullCourse", _fullCourse.status(true)); }
		System.out.println(json(result));
	}

	private void export(Map<Domain, PhantomCombatSharedTraining.Verification> exact) throws IOException
	{
		final long start = System.nanoTime();
		if (exact.size() != Domain.values().length || exact.values().stream().anyMatch(PhantomCombatSharedTraining.Verification::pending))
		{ throw new IOException("TRANSFER_REQUIRES_CLOSED_CORPUS"); }
		if (exact.values().stream().anyMatch(cutoff -> cutoff.storeLineage() == null))
		{ throw new IOException("TRANSFER_REQUIRES_DURABLE_STORE_LINEAGE"); }
		final String stockPin = stockPin();
		final var cutoffs = new EnumMap<Domain, PhantomSimTactics.DomainCutoff>(Domain.class);
		final var transfer = new CombatTrainingTransfer();
		for (Domain domain : Domain.values())
		{
			final var verifier = _domains.get(domain);
			final var cutoff = exact.get(domain);
			final Map<UUID, Plan> plans = new java.util.HashMap<>();
			for (Plan plan : _history)
			{
				if (plan.domain() == domain && plan.boot() != null && plans.put(plan.boot(), plan) != null)
				{ throw new IOException("TRANSFER_REPEATED_PLAN_BOOT"); }
			}
			verifier.visitCommitted(cutoff, (boot, manifestHash) ->
			{
				final Plan plan = plans.get(boot);
				if (plan == null || !manifestHash.equals(plan.manifestHash())) { throw new IOException("TRANSFER_PLAN_MISMATCH"); }
				final var campaign = recreate(plan).campaign();
				return (cursor, proof) -> transfer.addBatch(campaign, cursor, proof.outcomes(), proof.count());
			});
			final int coveredCampaigns = (int) cutoff.proofs().stream().filter(proof -> proof.cursor() > 0).count();
			cutoffs.put(domain, new PhantomSimTactics.DomainCutoff(domain.name(), verifier.domainFingerprint(), cutoff.registryId(),
				cutoff.storeFingerprint(), cutoff.storeLineage(), cutoff.proofDigest(), cutoff.receiptDigest(), coveredCampaigns,
				cutoff.pairs() / BATCH, cutoff.pairs(), cutoff.receipts()));
		}
		if (transfer.pairs() != exact.values().stream().mapToLong(PhantomCombatSharedTraining.Verification::pairs).sum()
			|| transfer.receipts() != exact.values().stream().mapToLong(PhantomCombatSharedTraining.Verification::receipts).sum())
		{ throw new IOException("TRANSFER_COVERAGE_MISMATCH"); }
		final var header = new PhantomSimTactics.Header(stockPin, _inputPin, _artifactPin, cutoffs.get(Domain.GRADED), cutoffs.get(Domain.LINKED));
		final long available = Math.min(_limits.bytes() - bytes(_corpus), Files.getFileStore(_corpus).getUsableSpace() - 512 * MIB);
		final Path directory = plainDirectory(_corpus.resolve("export"), _stock, true);
		final Map<String, Object> metrics = new TreeMap<>();
		final var published = transfer.builder().publish(directory, header, available, readback ->
		{
			if (!header.equals(readback.header())) { throw new IOException("TRANSFER_READBACK_CUTOFF_CHANGED"); }
			comparisonMetrics(metrics, transfer.verifyCold(readback));
		});
		metrics.put("source", "SIMULATED");
		metrics.put("sha256", published.sha256());
		metrics.put("bytes", published.bytes());
		metrics.put("reused", published.reused());
		metrics.put("gradedRows", published.gradedRows());
		metrics.put("linkedRows", published.linkedRows());
		metrics.put("pairs", transfer.pairs());
		metrics.put("batches", transfer.batches());
		metrics.put("receipts", transfer.receipts());
		metrics.put("replayedPairs", transfer.replayedPairs());
		metrics.put("stockFingerprint", stockPin);
		metrics.put("elapsedMillis", (System.nanoTime() - start) / 1_000_000L);
		System.out.println(json(metrics));
	}

	private String stockPin() throws IOException
	{
		final String inputs = read(_tool.resolve("inputs.tsv"), 2 * (int) MIB);
		if (!_inputPin.equals(digest(inputs))) { throw new IOException("TRANSFER_ORIGINAL_MANIFEST_CHANGED"); }
		final var stockRows = new StringBuilder();
		inputs.lines().filter(row -> row.startsWith("stock\t")).forEach(row -> stockRows.append(row).append('\n'));
		if (stockRows.isEmpty()) { throw new IOException("TRANSFER_MISSING_STOCK_IDENTITY"); }
		return digest(stockRows.toString());
	}

	private Map<String, Object> publishAdaptive() throws IOException
	{
		final Path directory = plainDirectory(_corpus.resolve("export"), _stock, true);
		final long size = bytes(_corpus);
		final long available = Math.min((adaptiveDiskLimit() - size * 2) / 2, Files.getFileStore(_corpus).getUsableSpace() - 512 * MIB - size);
		return _adaptive.publish(directory, stockPin(), _inputPin, _artifactPin, available);
	}

	private Map<String, Object> publishFull() throws IOException
	{
		final Path directory = plainDirectory(_corpus.resolve("export"), _stock, true);
		final long size = bytes(_corpus);
		final long available = Math.min((adaptiveDiskLimit() - size * 2) / 2, Files.getFileStore(_corpus).getUsableSpace() - 512 * MIB - size);
		return _fullCourse.publish(directory, stockPin(), _inputPin, _artifactPin, available);
	}

	private long adaptiveDiskLimit()
	{
		if (_fullCourse != null) { return Math.min(_limits.bytes(), _fullCourse.disk()); }
		return _adaptive == null ? _limits.bytes() : Math.min(_limits.bytes(), _adaptive.disk());
	}

	private static void comparisonMetrics(Map<String, Object> metrics, CombatTrainingTransfer.Verification comparison)
	{
		metrics.put("gradedQualified", comparison.qualifiedRows());
		metrics.put("gradedInsufficient", comparison.insufficientRows());
		metrics.put("gradedQualifiedScenes", comparison.qualifiedScenes());
		metrics.put("lookupMedianNanos", comparison.medianNanos());
		metrics.put("lookupP95Nanos", comparison.p95Nanos());
		metrics.put("stockComparison", Map.ofEntries(Map.entry("classId", comparison.classId()), Map.entry("level", comparison.level()),
			Map.entry("targetId", comparison.targetId()), Map.entry("skillId", comparison.skillId()), Map.entry("rank", comparison.rank()),
			Map.entry("evidenceScope", comparison.wholeScene() ? "OBSERVED_SCENE_RESOURCES" : "EXACT_RESOURCE_BAND"),
			Map.entry("hpBand", comparison.hpBand()), Map.entry("mpBand", comparison.mpBand()), Map.entry("pairs", comparison.pairs()),
			Map.entry("executions", comparison.executions()), Map.entry("preference", comparison.preference().name()),
			Map.entry("baselineWins", comparison.baselineWins()), Map.entry("candidateWins", comparison.candidateWins()),
			Map.entry("baselineDeaths", comparison.baselineDeaths()), Map.entry("candidateDeaths", comparison.candidateDeaths()),
			Map.entry("meanTimeMillis", comparison.meanTimeMillis()), Map.entry("timeStandardErrorMillis", comparison.timeStandardErrorMillis()),
			Map.entry("meanHp", comparison.meanHp()), Map.entry("meanMp", comparison.meanMp()), Map.entry("meanEnemyHp", comparison.meanEnemyHp()),
			Map.entry("meanAmmunition", comparison.meanAmmunition())));
	}

	private long pairs() { return _done.stream().mapToLong(Done::pairs).sum() + (_progress == null ? 0 : _progress.cursor()); }
	private long receipts() { return _done.stream().mapToLong(Done::receipts).sum() + (_progress == null ? 0 : _progress.receipts()); }

	private boolean budget(boolean pending) throws IOException
	{
		final long pairs = pairs();
		if (_sizeAt < 0 || pairs - _sizeAt >= 8 * BATCH)
		{
			_size = bytes(_corpus);
			_sizeAt = pairs;
		}
		final long estimate = _size + Math.max(0, (pairs - _sizeAt) / BATCH) * BATCH_RESERVE;
		if (2 * estimate + 2 * BATCH_RESERVE >= _limits.bytes()) { _stop = "DISK_BUDGET"; }
		else if (Files.getFileStore(_corpus).getUsableSpace() < 512 * MIB + estimate) { _stop = "LOW_DISK"; }
		else if (Files.exists(_tool.resolve("stop-" + _run), LinkOption.NOFOLLOW_LINKS)) { _stop = "STOP_REQUESTED"; }
		else if (System.nanoTime() - _started >= Duration.ofSeconds(_limits.seconds()).toNanos()) { _stop = "TIME_BUDGET"; }
		else if (!pending && _runBase >= 0 && pairs - _runBase + BATCH > _limits.pairs()) { _stop = "PAIR_BUDGET"; }
		else if (!_test && !healthy()) { _stop = "BARTZ_RESOURCE_PRESSURE_OR_STALE_STATUS"; }
		return _stop == null;
	}

	private boolean healthy()
	{
		final long now = System.nanoTime();
		if (now - _healthAt < Duration.ofSeconds(15).toNanos()) { return _lastHealth; }
		_healthAt = now;
		_lastHealth = false;
		try
		{
			final Path dist = _tool.getParent().getParent();
			if (!sameGameServer()) { return false; }
			final String nativeState = read(dist.resolve("learned/combat-v2/runtime-status.json"), 64 * 1024);
			final String time = field(nativeState, "\"updatedUtc\":\"([^\"]+)\"");
			if (!nativeState.contains("\"state\":\"ACTIVE\"") || Long.parseLong(field(nativeState, "\"pid\":(\\d+)")) != _gsPid
				|| !fresh(Instant.parse(time))) { return false; }
			final Path scoutPath = dist.resolve("game/data/phantoms/travel/learned/physical-scout-status.txt");
			final String scout = read(scoutPath, 64 * 1024);
			if (!fresh(Files.getLastModifiedTime(scoutPath, LinkOption.NOFOLLOW_LINKS).toInstant()) || !scout.startsWith("state=PHYSICAL_SCOUTS_RUNNING"))
			{ return false; }
			final long heap = Long.parseLong(field(scout, "(?m)^heap_used_bytes=(\\d+)"));
			final long max = Long.parseLong(field(scout, "(?m)^heap_max_bytes=(\\d+)"));
			final int queue = Integer.parseInt(field(scout, "(?m)^path_queue=(\\d+)"));
			final double cpu = Double.parseDouble(field(scout, "(?m)^process_cpu=([0-9.eE+-]+)"));
			if (max != 12_288 * MIB || OS.getFreeMemorySize() < MIB * 768 || !scout.lines().anyMatch("ordinary_target=128"::equals)
				|| !scout.lines().anyMatch("physical_ceiling=160"::equals)) { return false; }
			final double hostCpu = OS.getCpuLoad();
			if (hostCpu < 0 || !Double.isFinite(cpu) || cpu < 0) { return false; }
			final boolean pressure = hostCpu > .94 || cpu > .90 || heap > max * .93 || queue > 16;
			_pressure = pressure ? _pressure + 1 : 0;
			if (pressure || hostCpu > .82 || cpu > .78 || heap > max * .85 || queue > 8)
			{ _computeWorkers = Math.max(1, _computeWorkers / 2); }
			else if (hostCpu < .72 && cpu < .65 && heap < max * .80 && queue <= 4)
			{ _computeWorkers = Math.min(_maximumWorkers, _computeWorkers + 1); }
			_lastHealth = _pressure < 3;
			return _lastHealth;
		}
		catch (IOException | RuntimeException failure) { return false; }
	}

	private boolean sameGameServer()
	{
		return ProcessHandle.of(_gsPid).filter(ProcessHandle::isAlive).flatMap(process -> process.info().startInstant())
			.map(start -> start.toEpochMilli() == _gsStarted).orElse(false);
	}

	private static boolean fresh(Instant time)
	{
		final long age = Duration.between(time, Instant.now()).toSeconds();
		return age >= -5 && age <= 150;
	}

	private static String field(String text, String regex) throws IOException
	{
		final var matcher = java.util.regex.Pattern.compile(regex).matcher(text);
		if (!matcher.find()) { throw new IOException("STATUS_FIELD_MISSING"); }
		return matcher.group(1);
	}

	private void pace() throws IOException
	{
		try { Thread.sleep(_limits.pace()); }
		catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IOException("WORKER_INTERRUPTED", error); }
	}

	private void status(String state, String reason, boolean force) throws IOException
	{
		final long now = System.nanoTime();
		if (!force && now - _statusAt < 1_000_000_000L) { return; }
		_statusAt = now;
		final var values = new LinkedHashMap<String, Object>();
		final long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
		_heapPeak = Math.max(_heapPeak, heap);
		values.put("schema", 1);
		values.put("source", "SIMULATED");
		values.put("state", state);
		values.put("reason", reason);
		values.put("runId", _run);
		values.put("pid", SELF.pid());
		values.put("createdUtc", CREATED.toString());
		values.put("updatedUtc", Instant.now().toString());
		values.put("elapsedMillis", (now - _started) / 1_000_000L);
		values.put("cpuMillis", OS.getProcessCpuTime() / 1_000_000L);
		values.put("heapBytes", heap);
		values.put("sampledPeakHeapBytes", _heapPeak);
		values.put("maxHeapBytes", Runtime.getRuntime().maxMemory());
		values.put("captureAndBootstrapMillis", _captureNanos / 1_000_000L);
		values.put("inputFingerprint", _inputPin);
		values.put("artifactFingerprint", _artifactPin);
		values.put("registryCampaignLimit", PhantomCombatTrainingRegistry.MAX_CAMPAIGNS);
		values.put("registryByteLimit", PhantomCombatTrainingRegistry.MAX_REGISTRY_BYTES);
		values.put("planLimit", MAX_PLANS);
		values.put("pairs", pairs());
		final long newPairs = _runBase < 0 ? 0 : pairs() + (_fullCourse != null ? _fullCourse.pairs() : _adaptive == null ? 0 : _adaptive.pairs()) - _runBase;
		values.put("newPairs", newPairs);
		values.put("pairsPerSecond", newPairs * 1_000_000_000.0 / Math.max(1, now - _started));
		values.put("receipts", receipts());
		values.put("replayed", _replayed + (_progress == null ? 0 : _progress.replayed()));
		values.put("campaign", _active == null || _active.boot() == null ? "" : _active.boot().toString());
		values.put("campaignOrdinal", _active == null ? _history.size() : _active.ordinal());
		values.put("lastResumedCampaign", _lastResumed);
		values.put("cursor", _progress == null ? 0 : _progress.cursor());
		values.put("target", _active == null ? 0 : _active.target());
		values.put("pending", _progress != null && _progress.pending() || state.equals("FAULT") && reason.startsWith("TEST_INTERRUPTED_"));
		values.put("limitSeconds", _limits.seconds());
		values.put("limitPairs", _limits.pairs());
		values.put("limitBytes", _limits.bytes());
		values.put("campaignPairCap", _limits.campaignPairs());
		values.put("paceMillis", _limits.pace());
		values.put("workers", _computeWorkers);
		values.put("workerLimit", _maximumWorkers);
		final var storage = new TreeMap<String, Object>();
		for (Domain domain : Domain.values())
		{
			final Path root = _corpus.resolve(domain.name().toLowerCase(java.util.Locale.ROOT));
			final var counts = new TreeMap<String, Long>();
			for (String part : List.of("registry.tsv", "knowledge")) { counts.put(part, bytes(root.resolve(part))); }
			final long size = bytes(root);
			counts.put("proofs", size - counts.get("registry.tsv") - counts.get("knowledge"));
			counts.put("total", size);
			storage.put(domain.name(), counts);
		}
		values.put("storage", storage);
		values.put("persistentBytes", _fullCourse != null && _fullBaseBytes > 0 ? _fullBaseBytes + _fullCourse.storage() : bytes(_corpus));
		if (_adaptive != null) { values.put("adaptive", _adaptive.status(!state.equals("RUNNING"))); }
		if (_adaptivePublication != null) { values.put("adaptiveExport", _adaptivePublication); }
		if (_fullCourse != null)
		{
			values.put("fullCourse", _fullCourse.status(!state.equals("RUNNING")));
			values.put("segmentsClosedThisRun", _segmentsClosed);
			if (newPairs > 0)
			{ values.put("courseUpperEtaSeconds", (long) Math.ceil(_fullCourse.remainingUpper() * Math.max(1, now - _started) / (newPairs * 1e9))); }
		}
		else if (_adaptive != null && newPairs > 0)
		{
			final double speed = newPairs * 1_000_000_000.0 / Math.max(1, now - _started);
			final var remaining = _adaptive.remaining();
			values.put("adaptiveEtaSeconds", List.of((long) Math.ceil(remaining.getFirst() / speed), (long) Math.ceil(remaining.getLast() / speed)));
		}
		if (_frozenCoverage != null) { values.putAll(_frozenCoverage); }
		else if (_curriculum != null) { coverage(values); }
		atomicWrite(_status, json(values) + "\n", 64 * 1024, true);
	}

	private void coverage(Map<String, Object> values)
	{
		final var attemptedClasses = new HashSet<Integer>();
		final var capturedClasses = new HashSet<Integer>();
		final var capturedBands = new HashSet<String>();
		final var refused = new TreeMap<String, Integer>();
		final var cursors = new EnumMap<Domain, Integer>(Domain.class);
		int attempted = 0, captured = 0;
		for (Plan plan : _history)
		{
			final var candidates = _curriculum.candidates(plan.domain());
			cursors.put(plan.domain(), plan.to());
			attempted += plan.to() - plan.from();
			captured += plan.recipes().size();
			for (int i = plan.from(); i < plan.to(); i++) { attemptedClasses.add(_curriculum.actor(candidates.get(i)).classId()); }
			for (Recipe recipe : plan.recipes())
			{
				final var actor = _curriculum.actor(candidates.get(recipe.index()));
				capturedClasses.add(actor.classId());
				capturedBands.add(actor.classId() + "/" + actor.band());
			}
			plan.refusals().forEach((key, count) -> refused.merge(key, count, Integer::sum));
		}
		final var executions = new ArrayList<>(_activeExecutions);
		_done.forEach(done -> executions.addAll(done.executions()));
		values.put("proposedClasses", _curriculum.proposedClasses());
		values.put("proposedBands", _curriculum.proposedBands());
		values.put("attemptedClasses", attemptedClasses.size());
		values.put("capturedClasses", capturedClasses.size());
		values.put("capturedBands", capturedBands.size());
		values.put("attemptedRecipes", attempted);
		values.put("capturedRecipes", captured);
		values.put("refusedRecipes", attempted - captured);
		values.put("refusalReasons", refused);
		values.put("executedClasses", executions.stream().map(Execution::classId).distinct().count());
		values.put("executedBands", executions.stream().map(Execution::band).distinct().count());
		values.put("executedGrades", executions.stream().map(Execution::grade).distinct().sorted().toList());
		values.put("executedWeaponFamilies", executions.stream().map(Execution::family).distinct().sorted().toList());
		values.put("executedActionRanks", executions.stream().map(Execution::action).distinct().count());
		values.put("executedContexts", executions.stream().map(Execution::key).distinct().count());
		values.put("buffedContexts", executions.stream().filter(Execution::buffed).map(Execution::key).distinct().count());
		values.put("unbuffedContexts", executions.stream().filter(e -> !e.buffed()).map(Execution::key).distinct().count());
		values.put("servitorClasses", executions.stream().filter(e -> e.role().equals("SERVITOR")).map(Execution::classId).distinct().sorted().toList());
		values.put("combatPetContexts", executions.stream().filter(e -> e.role().equals("PET")).map(Execution::key).distinct().count());
		values.put("gradedPlans", _history.stream().filter(plan -> plan.domain() == Domain.GRADED).count());
		values.put("linkedPlans", _history.stream().filter(plan -> plan.domain() == Domain.LINKED).count());
		values.put("gradedCampaigns", registered(Domain.GRADED));
		values.put("linkedCampaigns", registered(Domain.LINKED));
		values.put("reusedCells", _done.stream().mapToLong(Done::reusedCells).sum());
		values.put("gradedRemaining", _curriculum.candidates(Domain.GRADED).size() - cursors.getOrDefault(Domain.GRADED, 0));
		values.put("linkedRemaining", _curriculum.candidates(Domain.LINKED).size() - cursors.getOrDefault(Domain.LINKED, 0));
		values.put("phase", _active == null ? "" : _curriculum.candidates(_active.domain()).get(_active.from()).phase().name());
		values.put("gradedFingerprint", _domains.get(Domain.GRADED).domainFingerprint());
		values.put("linkedFingerprint", _domains.get(Domain.LINKED).domainFingerprint());
	}

	private long registered(Domain domain)
	{
		final int progress = _active != null && _active.domain() == domain && _progress != null ? 1 : 0;
		return progress + _history.subList(0, _done.size()).stream().filter(plan -> plan.domain() == domain && plan.boot() != null).count();
	}

	private static long bytes(Path root) throws IOException
	{
		if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) { return 0; }
		try (var paths = Files.walk(root, MAX_STORAGE_DEPTH))
		{
			long total = 0, count = 0;
			for (var path = paths.iterator(); path.hasNext();)
			{
				final Path current = path.next();
				if (++count > MAX_STORAGE_ENTRIES) { throw new IOException("TRAINER_STORAGE_ENTRY_LIMIT"); }
				final var attributes = Files.readAttributes(current, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
				if (attributes.isRegularFile()) { total = Math.addExact(total, attributes.size()); }
				else if (!attributes.isDirectory()) { throw new IOException("TRAINER_STORAGE_REPARSE_OR_FOREIGN_FILE"); }
				else if (current.getNameCount() - root.getNameCount() >= MAX_STORAGE_DEPTH)
				{ throw new IOException("TRAINER_STORAGE_DEPTH_LIMIT"); }
			}
			return total;
		}
	}

	private static String json(Object value)
	{
		if (value == null) { return "null"; }
		if (value instanceof Number || value instanceof Boolean) { return value.toString(); }
		if (value instanceof Map<?, ?> map)
		{
			return map.entrySet().stream().map(e -> json(e.getKey().toString()) + ":" + json(e.getValue()))
				.collect(java.util.stream.Collectors.joining(",", "{", "}"));
		}
		if (value instanceof List<?> list) { return list.stream().map(CombatTrainingMain::json).collect(java.util.stream.Collectors.joining(",", "[", "]")); }
		return "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
	}
}
