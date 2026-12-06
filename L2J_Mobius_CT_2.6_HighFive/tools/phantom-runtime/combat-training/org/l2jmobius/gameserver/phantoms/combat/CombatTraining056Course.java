package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.Launch;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** One DB-free owner of a finite 056 reserve course. */
public final class CombatTraining056Course
{
	private static final String TASK = "PHANTOM-FULL-AUTO-RESERVE-COURSE-056";
	private static final String DIRECT_TASK = "PHANTOM-SOLO-RANGED-MAGIC-COVERAGE-057";
	private static final List<String> JARS = List.of("HikariCP-7.0.2.jar", "PhantomCombatTrainer.jar", "TrainerCore.jar",
		"slf4j-api-2.0.17.jar", "slf4j-simple-2.0.17.jar");
	private static final String OLD_TERMINAL = "46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd";
	private final Path dist, tool, corpus, stock, legacy;
	private final boolean live, direct, staging;
	private final String version;
	private final int diskLimit, blockLimit;
	private final long gsPid, gsEpoch;
	private final int maximum;
	private int lanes, cursor, blocks, charged, qualified;
	private long checkedAt, storage, proofAtStorageCheck, allLearnedBytes;
	private String health;
	private Plan plan;
	private Launch launch;
	private CombatTrainingCourseLedger ledger;
	private final TreeMap<String, Integer> verdicts = new TreeMap<>();

	private CombatTraining056Course(String[] args, boolean direct) throws IOException
	{
		this.direct = direct;
		version = direct ? "057" : "056";
		diskLimit = direct ? PhantomReserveCourse056.DIRECT_DISK_LIMIT : PhantomReserveCourse056.DISK_LIMIT;
		blockLimit = direct ? PhantomReserveCourse056.DIRECT_BLOCK_LIMIT : PhantomReserveCourse056.BLOCK_LIMIT;
		dist = plain(Path.of(args[1]));
		tool = plain(Path.of(args[2]));
		corpus = plain(Path.of(args[3]));
		legacy = plain(dist.resolve("tools/combat-training"));
		stock = plain(legacy.resolve("stock"));
		final String directory = direct ? PhantomReserveCourse056.DIRECT_DIRECTORY : PhantomReserveCourse056.DIRECTORY;
		live = corpus.equals(dist.resolve("learned/" + directory)) && tool.equals(dist.resolve("tools/" + directory));
		staging = direct && Boolean.getBoolean("phantom.course057.stageProduction");
		require(!staging || !live && ("prepare".equals(args[0]) || "verify".equals(args[0])), "STAGING_SCOPE");
		gsPid = Long.parseLong(args[5]);
		gsEpoch = Long.parseLong(args[6]);
		lanes = Integer.parseInt(args[7]);
		maximum = Integer.parseInt(args[8]);
		require(!tool.equals(corpus) && Path.of("").toRealPath().equals(stock) && Runtime.version().feature() == 25
			&& Runtime.getRuntime().maxMemory() <= 2L * 1024 * PhantomReserveCourse056.MIB
			&& lanes >= (live ? 4 : 1) && maximum >= lanes && maximum <= 6, "WORKER_SCOPE");
		if (!live)
		{
			final Path parent = tool.getParent();
			require(!tool.startsWith(dist) && !corpus.startsWith(dist) && parent.equals(corpus.getParent())
				&& parent.getParent().getFileName().toString().equals(direct ? DIRECT_TASK : TASK)
				&& Files.isRegularFile(parent.resolve(".codex-owned.json"), NOFOLLOW_LINKS)
				&& gsPid == 0 && gsEpoch == 0, "FIXTURE_SCOPE");
		}
	}

	public static void main(String[] args)
	{
		main(args, false);
	}

	static void main(String[] args, boolean direct)
	{
		int exit = 1;
		try
		{
			require(args.length == 9, "ARGUMENTS");
			final var course = new CombatTraining056Course(args, direct);
			course.execute(args[0], args[4]);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError invalid) { invalid.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static Path plain(Path path) throws IOException
	{
		final var root = path.toAbsolutePath().normalize();
		require(root.equals(root.toRealPath()) && Files.isDirectory(root, NOFOLLOW_LINKS), "DIRECTORY");
		return root;
	}

	private void execute(String command, String pin) throws Exception
	{
		if (!direct && "sources".equals(command))
		{
			CombatTraining056Plan.sources(dist, tool, stock);
			return;
		}
		final boolean prepare = "prepare".equals(command), run = "run".equals(command);
		require(prepare || run || "verify".equals(command), "COMMAND");
		final Path old = plain(dist.resolve("tools/combat-training-053"));
		try (var oldChannel = shared(legacy.resolve("trainer.lock")); var oldLock = oldChannel.tryLock(0, Long.MAX_VALUE, true);
			var previous = shared(old.resolve("course.lock")); var previousLock = previous.tryLock(0, Long.MAX_VALUE, true);
			var reserve = direct ? shared(dist.resolve("tools/combat-training-056/course.lock")) : null;
			var reserveLock = reserve == null ? null : reserve.tryLock(0, Long.MAX_VALUE, true);
			var current = FileChannel.open(tool.resolve("course.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lock = current.tryLock())
		{
			require(oldLock != null && previousLock != null && lock != null && (!direct || reserveLock != null), "WRITER_ACTIVE");
			legacyPins();
			final String artifact = artifacts();
			require(PhantomShotSimIndex.STOCK.equals(CombatTraining053Course.stockIdentity(legacy, stock)), "STOCK");
			if (prepare)
			{
				require(pin.matches("[a-f0-9]{40}") && Files.notExists(corpus.resolve(PhantomReserveCourse056.PLAN), NOFOLLOW_LINKS), "PREPARE");
				if (direct) { CombatTraining057Plan.prepare(dist, tool, corpus, stock, pin, artifact, live || staging); }
				else { CombatTraining056Plan.prepare(dist, tool, corpus, stock, pin, artifact, live); }
				return;
			}
			plan = PhantomReserveCourse056.readPlan(corpus, pin, direct);
			final String demand = direct ? CombatTraining057Plan.demandIdentity(tool) : CombatTraining056Plan.demandIdentity(tool);
			require(plan.live() == (live || staging) && plan.artifact().equals(artifact)
				&& plan.demand().equals(demand), "TRAINER_INPUT");
			if (staging) { require(Files.notExists(corpus.resolve(PhantomReserveCourse056.LAUNCH), NOFOLLOW_LINKS), "STAGED_LAUNCH"); }
			if (direct)
			{
				final Path publication = dist.resolve("learned/combat-training-056/publication.tsv");
				require(plan.historicalPublication().equals(digest(PhantomReserveCourse056.read(publication, 2048))), "HISTORICAL_PUBLICATION");
			}
			if (Files.exists(corpus.resolve(PhantomReserveCourse056.PUBLICATION), NOFOLLOW_LINKS))
			{
				final var verified = PhantomReserveCourse056.verify(corpus, plan);
				System.out.printf("VERIFIED_%s terminal=%s closed=%d rows=%d%n", version, verified.header().terminalProof(), verified.header().closed(), verified.rowCount());
				return;
			}
			if (!run)
			{
				verifyPaused();
				return;
			}
			if (live)
			{
				require(gsPid > 0 && gsEpoch > 0 && sameGame(), "BARTZ_IDENTITY");
			}
			final var logger = Logger.getLogger("");
			final Path logs = plain(Path.of(System.getProperty("phantom.course" + version + ".runLogs", "")));
			require(tool.equals(logs.getParent()) && logs.getFileName().toString().matches("run-[a-f0-9]{32}"), "LOG_DIRECTORY");
			final var rotation = new FileHandler(logs.resolve("course-%g.log").toString(), PhantomReserveCourse056.MIB, 2, true);
			try
			{
				rotation.setEncoding("UTF-8");
				rotation.setFormatter(new SimpleFormatter());
				for (var handler : logger.getHandlers()) { logger.removeHandler(handler); }
				logger.addHandler(rotation);
				run();
			}
			finally { logger.removeHandler(rotation); rotation.close(); }
		}
	}

	private static FileChannel shared(Path path) throws IOException
	{
		return FileChannel.open(path, StandardOpenOption.READ, NOFOLLOW_LINKS);
	}

	private void legacyPins() throws Exception
	{
		final Path learned = dist.resolve("learned");
		final Path old = learned.resolve("combat-training-053");
		final Path reserve = learned.resolve("combat-training-055");
		require(OLD_TERMINAL.equals(CombatTraining053Course.sha(learned.resolve("combat-training/adaptive-049-course/terminal.tsv")))
			&& PhantomReserveCourse056.LEGACY_TERMINAL.equals(CombatTraining053Course.sha(old.resolve("terminal.tsv")))
			&& PhantomReserveCourse056.LEGACY_PUBLICATION.equals(CombatTraining053Course.sha(
				old.resolve("publication-" + PhantomReserveCourse056.LEGACY_TERMINAL + ".tsv")))
			&& PhantomReserveCourse056.RESERVE_PROOF.equals(CombatTraining053Course.sha(reserve.resolve(PhantomReserveCourse056.RESERVE_PROOF + ".reserve-proof")))
			&& PhantomReserveCourse056.RESERVE_INDEX.equals(CombatTraining053Course.sha(reserve.resolve(PhantomReserveCourse056.RESERVE_INDEX + ".shot-sim"))), "LEGACY_PINS");
	}

	private String artifacts() throws Exception
	{
		final Path runner = plain(tool.resolve("runner"));
		final var checked = new StringBuilder("combat-training-artifacts/" + version + "/1\n");
		for (String jar : JARS) { checked.append(line(jar, CombatTraining053Course.sha(runner.resolve(jar)))); }
		require(checked.toString().equals(PhantomReserveCourse056.read(tool.resolve("artifacts.tsv"), 4096))
			&& fromJar(CombatTraining056Course.class, runner.resolve("PhantomCombatTrainer.jar"))
			&& (!direct || fromJar(CombatTraining057Course.class, runner.resolve("PhantomCombatTrainer.jar"))
				&& fromJar(CombatTraining057Plan.class, runner.resolve("PhantomCombatTrainer.jar")))
			&& fromJar(PhantomReserveCourse056.class, runner.resolve("TrainerCore.jar")), "ARTIFACT");
		return digest(checked.toString());
	}

	private static boolean fromJar(Class<?> type, Path jar) throws Exception
	{
		return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).equals(jar);
	}

	private void verifyPaused() throws Exception
	{
		if (Files.exists(corpus.resolve("segments"), NOFOLLOW_LINKS))
		{
			launch = PhantomReserveCourse056.readLaunch(corpus, plan);
			load(false);
		}
		System.out.printf("VERIFIED_%s_CHECKPOINT plan=%s cells=%d blocks=%d charged=%d qualified=%d%n", version, plan.sha(), cursor, blocks, charged, qualified);
	}

	private void load(boolean run) throws IOException
	{
		ledger = new CombatTrainingCourseLedger(corpus, PhantomReserveCourse056.checkpointSeed(plan, launch), plan.cells().size(), run);
		for (String group : ledger.closed()) { accept(group); }
		if (ledger.active() != null)
		{
			accept(ledger.active());
			if (run) { ledger.commit(); }
		}
		require(ledger.bytes() <= PhantomReserveCourse056.MAX_PROOF, "CHECKPOINT_SIZE");
	}

	private void run() throws Exception
	{
		final Path launchFile = corpus.resolve(PhantomReserveCourse056.LAUNCH);
		if (Files.notExists(launchFile, NOFOLLOW_LINKS))
		{
			for (String name : List.of("segments", "frontier.tsv", PhantomReserveCourse056.TERMINAL))
			{ require(Files.notExists(corpus.resolve(name), NOFOLLOW_LINKS), "MISSING_LAUNCH"); }
			final Instant first = Instant.ofEpochMilli(ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli());
			require(!first.isBefore(plan.approvedFrom()) && !first.isAfter(plan.approvedFrom().plus(PhantomReserveCourse056.START_WINDOW)), "START_WINDOW");
			require(usedStorage() + PhantomReserveCourse056.PUBLICATION_RESERVE + PhantomReserveCourse056.MAX_SEGMENT
				<= diskLimit, "INITIAL_DISK_CAP");
			final var duration = direct ? PhantomReserveCourse056.DIRECT_DURATION : PhantomReserveCourse056.DURATION;
			atomicWrite(launchFile, line(direct ? PhantomReserveCourse056.DIRECT_LAUNCH_VERSION : PhantomReserveCourse056.LAUNCH_VERSION,
				plan.sha(), first.toEpochMilli(), first.plus(duration).toEpochMilli(), gsPid, gsEpoch), 1024, false);
		}
		launch = PhantomReserveCourse056.readLaunch(corpus, plan);
		load(true);
		health = live ? "CHECKING" : "OFFLINE_FIXTURE";
		if (ledger.terminal() == null)
		{
			status("STARTING");
			StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
			final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
			try (var workers = new PhantomCombatTrainingWorkers(maximum))
			{
				train(generator, workers);
			}
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		if (ledger.terminal() != null) { publish(); }
	}

	private void train(PhantomCombatScenarioGenerator generator, PhantomCombatTrainingWorkers workers) throws Exception
	{
		final var batch = new StringBuilder();
		int pending = 0;
		String terminal = null;
		while (cursor + pending < plan.cells().size())
		{
			final String boundary = boundary();
			if (boundary != null)
			{
				commit(batch);
				pending = 0;
				if (boundary.startsWith("COURSE_")) { terminal = boundary; break; }
				status(boundary);
				if (!"WAITING_HEALTH".equals(boundary)) { return; }
				TimeUnit.SECONDS.sleep(5);
				continue;
			}
			final String result = trainCell(generator, workers, cursor + pending);
			if (result == null)
			{
				terminal = "COURSE_DEADLINE";
				break;
			}
			batch.append(result);
			if (++pending == PhantomReserveCourse056.SEGMENT_CELLS)
			{
				commit(batch);
				pending = 0;
				status("RUNNING");
			}
		}
		commit(batch);
		ledger.finish(cursor == plan.cells().size() ? "COURSE_COMPLETE" : terminal);
	}

	private String trainCell(PhantomCombatScenarioGenerator generator, PhantomCombatTrainingWorkers workers, int ordinal) throws Exception
	{
		final var cell = plan.cells().get(ordinal);
		if (direct)
		{
			final long duration = Duration.between(Instant.now(), launch.deadline()).toNanos();
			if (duration <= 0) { return null; }
			try { return resultLine(ordinal, CombatTraining057Plan.train(generator, workers, cell, System.nanoTime() + duration, lanes)); }
			catch (IllegalArgumentException unsupported) { return unsupported(ordinal, unsupported); }
		}
		final var input = new CombatTraining055Supplement.Cell(CombatTraining056Plan.scene(cell), cell.prepares(),
			CombatTraining056Plan.shots(cell.physical()), CombatTraining056Plan.shots(cell.magic()));
		final CombatTraining055Supplement.CapturedCell captured;
		try { captured = CombatTraining055Supplement.capture(generator, input); }
		catch (IllegalArgumentException unsupported) { return unsupported(ordinal, unsupported); }
		final var key = cell.key();
		final var moves = CombatTraining055Supplement.moves(captured.fixture());
		require(key.equals(captured.regime().key(key.classId(), key.level(), key.weaponId(), key.npcId(), captured.portable(), key.bands()))
			&& cell.actions().equals(moves.stream().map(PhantomCombatScalarTraining.Move::skill).toList()), "CAPTURE_KEY");
		final long duration = Duration.between(Instant.now(), launch.deadline()).toNanos();
		if (duration <= 0) { return null; }
		return resultLine(ordinal, CombatTraining055Supplement.compare(workers, captured, key, moves, System.nanoTime() + duration, lanes));
	}

	private static String unsupported(int ordinal, IllegalArgumentException error)
	{
		return line("R", ordinal, "UNSUPPORTED", -1, 0, 0, 0, CombatTrainingCurriculum.reason(error.getMessage()), "-");
	}

	private static String resultLine(int ordinal, CombatTraining055Supplement.Result result)
	{
		return result.status() == CombatTrainingAdaptive.Status.RUNNING ? null
			: line("R", ordinal, result.status(), result.preferred(), result.rounds(), result.charged(), result.winnerCharged(), result.looks(), result.qualification());
	}

	private void commit(StringBuilder batch) throws IOException
	{
		if (batch.isEmpty()) { return; }
		final String pending = batch.toString();
		ledger.save(pending);
		ledger.commit();
		accept(pending);
		batch.setLength(0);
	}

	private void accept(String payload) throws IOException
	{
		final var entries = payload.lines().toList();
		require(!entries.isEmpty() && entries.size() <= PhantomReserveCourse056.SEGMENT_CELLS, "CHECKPOINT_SEGMENT");
		for (String entry : entries)
		{
			final var result = PhantomReserveCourse056.result(plan, cursor++, entry);
			blocks += result.rounds();
			charged += result.charged();
			if (result.row() != null) { qualified++; }
			verdicts.merge(entry.split("\t", 4)[2], 1, Integer::sum);
		}
	}

	private boolean sameGame()
	{
		return ProcessHandle.of(gsPid).filter(ProcessHandle::isAlive).flatMap(p -> p.info().startInstant())
			.map(start -> start.toEpochMilli() == gsEpoch).orElse(false);
	}

	private String boundary() throws IOException
	{
		if (!Instant.now().isBefore(launch.deadline())) { return "COURSE_DEADLINE"; }
		if (Files.isRegularFile(tool.resolve("stop.request"), NOFOLLOW_LINKS)) { return "PAUSED_STOP"; }
		if (live && !sameGame()) { return "PAUSED_GS_IDENTITY"; }
		if (checkedAt == 0 || System.nanoTime() - checkedAt >= TimeUnit.SECONDS.toNanos(15))
		{
			storage = usedStorage();
			if (direct) { allLearnedBytes = treeBytes(dist.resolve("learned")); }
			proofAtStorageCheck = ledger.bytes();
			if (live)
			{
				final var measured = CombatTraining053Course.health(dist, gsPid, gsEpoch);
				health = measured.state();
				if (!"HEALTHY".equals(health) || measured.cpu() > .82 || measured.gsCpu() > .78
					|| measured.heap() > 12_288 * CombatTraining053Course.MIB * .85 || measured.queue() > 8) { lanes = 4; }
				else if (measured.cpu() < .72 && measured.gsCpu() < .65 && measured.heap() < 12_288 * CombatTraining053Course.MIB * .80
					&& measured.queue() <= 4 && measured.availableMemory() >= 1536 * CombatTraining053Course.MIB) { lanes = Math.min(maximum, lanes + 1); }
			}
			checkedAt = System.nanoTime();
		}
		if (storage + Math.max(0, ledger.bytes() - proofAtStorageCheck) + PhantomReserveCourse056.PUBLICATION_RESERVE
			+ 3L * PhantomReserveCourse056.MAX_SEGMENT + 2L * PhantomReserveCourse056.MIB > diskLimit
			|| ledger.bytes() + PhantomReserveCourse056.MAX_SEGMENT > PhantomReserveCourse056.MAX_PROOF
			|| Files.getFileStore(corpus).getUsableSpace() < PhantomReserveCourse056.PUBLICATION_RESERVE)
		{ return "COURSE_DISK_CAP"; }
		return live && !"HEALTHY".equals(health) ? "WAITING_HEALTH" : null;
	}

	private long usedStorage() throws IOException
	{
		if (direct)
		{
			final Path follow = dist.resolve("learned/combat-training-057-follow");
			return treeBytes(tool) + treeBytes(corpus) + (live && Files.exists(follow, NOFOLLOW_LINKS) ? treeBytes(follow) : 0);
		}
		return treeBytes(dist.resolve("learned")) + treeBytes(tool) + (live ? 0 : treeBytes(corpus));
	}

	private static long treeBytes(Path root) throws IOException
	{
		long sum = 0;
		try (var paths = Files.walk(root))
		{
			final var it = paths.iterator();
			while (it.hasNext())
			{
				final var path = it.next();
				try
				{
					require(path.equals(path.toRealPath()), "STORAGE_PATH");
					if (Files.isRegularFile(path, NOFOLLOW_LINKS)) { sum = Math.addExact(sum, Files.size(path)); }
				}
				catch (NoSuchFileException transientStatus) { /* An atomic status writer may retire a temporary name. */ }
			}
		}
		return sum;
	}

	private void publish() throws Exception
	{
		final Instant published = Files.getLastModifiedTime(corpus.resolve(PhantomReserveCourse056.TERMINAL), NOFOLLOW_LINKS).toInstant();
		final var terminal = PhantomReserveCourse056.readTerminal(corpus, plan, launch, published);
		require(terminal.closed() == cursor && terminal.blocks() == blocks && terminal.charged() == charged
			&& terminal.rows().size() == qualified, "TERMINAL_PROGRESS");
		final long available = diskLimit - usedStorage() - PhantomReserveCourse056.MAX_SEGMENT;
		final Path index = PhantomShotSimIndex.publishCourse(corpus, PhantomReserveCourse056.header(plan, launch, terminal, published), terminal.rows(), available, direct);
		final String sha = CombatTraining053Course.sha(index);
		final String declaration = PhantomReserveCourse056.publication(plan, launch, terminal, published, sha);
		PhantomReserveCourse056.verify(corpus, plan, declaration);
		atomicWrite(corpus.resolve(PhantomReserveCourse056.PUBLICATION), declaration, 2048, false);
		if (direct)
		{
			storage = usedStorage();
			allLearnedBytes = treeBytes(dist.resolve("learned"));
		}
		status(terminal.state());
		System.out.printf("PUBLISHED_%s plan=%s terminal=%s index=%s rows=%d%n", version, plan.sha(), terminal.sha(), sha, qualified);
	}

	private void status(String state) throws IOException
	{
		final long elapsed = Math.max(1, Duration.between(launch.started(), Instant.now()).toSeconds());
		final int left = plan.cells().size() - cursor;
		final var body = new StringBuilder();
		final var values = new TreeMap<String, Object>();
		values.put("state", state);
		values.put("health", health);
		values.put("pid", ProcessHandle.current().pid());
		values.put("gsPid", gsPid);
		values.put("lanes", lanes);
		values.put("plan", plan.sha());
		values.put("updatedUtc", Instant.now());
		values.put("startedUtc", launch.started());
		values.put("deadlineUtc", launch.deadline());
		values.put("closedCells", cursor);
		values.put("remainingCells", left);
		values.put("closedBlocks", blocks);
		values.put("chargedBlocks", charged);
		values.put("qualified", qualified);
		values.put("blocksPerSecond", (double) blocks / elapsed);
		values.put("etaSeconds", cursor > 0 ? left * elapsed / cursor : -1);
		values.put("blockLimit", blockLimit);
		values.put("diskLimit", diskLimit);
		values.put(direct ? "owned057Bytes" : "ownedAndLearnedBytes", storage);
		if (direct) { values.put("allLearnedBytes", allLearnedBytes); }
		values.put("publicationReserve", PhantomReserveCourse056.PUBLICATION_RESERVE);
		values.put("proof", ledger.proof());
		values.putAll(verdicts);
		values.forEach((key, value) -> body.append(key).append('=').append(value).append('\n'));
		atomicWrite(tool.resolve("course-status.properties"), body.toString(), 16 * 1024, true);
	}
}
