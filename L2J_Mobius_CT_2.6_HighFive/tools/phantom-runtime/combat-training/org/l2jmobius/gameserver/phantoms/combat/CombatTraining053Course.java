package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import com.sun.management.OperatingSystemMXBean;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Profile;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** The only writer of the explicitly selected 053 corpus. */
public final class CombatTraining053Course
{
	static final String POLICY = "fixed-solo-paid-4-stock-charges/053/1";
	static final int BLOCK_LIMIT = 8_000_000;
	static final long MIB = 1024L * 1024;
	static final long DISK_LIMIT = 256 * MIB;
	private static final long RESERVED_BYTES = 2L * CombatTraining053Publication.MAX_BYTES + 2 * MIB;
	private static final Duration DURATION = Duration.ofHours(36);
	private static final List<String> JARS = List.of("HikariCP-7.0.2.jar", "PhantomCombatTrainer.jar", "TrainerCore.jar",
		"slf4j-api-2.0.17.jar", "slf4j-simple-2.0.17.jar");
	private static final String OLD_PLAN = "aae279f39345879ab79b235ae9d3bfaffe590a8d39b4554fb8aad7dbbdeea914";
	private static final String OLD_TERMINAL = "46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd";
	private static final String OLD_STOCK = "1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae";
	private static final OperatingSystemMXBean OS = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);

	private record Metrics(int blocks, int charged, int cells) { }
	private record Round(List<Arm> arms, boolean charged) { }
	private record Cell(Profile profile, int hp, int mp) { }
	private record CaptureHeader(int cells, String fingerprint) { }
	record Health(String state, double cpu, double gsCpu, long heap, int queue, long availableMemory) { }
	record VerifiedExport(Path stock, CombatTraining053Plan plan, CombatTrainingCourseLedger ledger,
		PhantomShotSimIndex.Header header, long availableIndexBytes) { }

	private final Path dist, tool, corpus, legacy, stock;
	private final int maximum, cap;
	private final long gsPid, gsStart, pid = ProcessHandle.current().pid();
	private final boolean live;
	private final HashSet<String> usedFixtures = new HashSet<>();
	private final Map<Status, Integer> counts = new EnumMap<>(Status.class);
	private int lanes, charged, blocks, cells, captures, aliases, refusals, breadth;
	private long reserved, oldBytes, healthAt;
	private Health health = new Health("STARTING", 0, 0, 0, 0, 0);
	private Instant started, deadline;
	private CombatTraining053Plan plan;
	private CombatTrainingCourseLedger ledger;
	private CombatTraining053Publication.Identity identity;

	private CombatTraining053Course(String[] args) throws IOException
	{
		dist = plain(Path.of(args[1]));
		tool = plain(Path.of(args[2]));
		corpus = plain(Path.of(args[3]));
		legacy = plain(dist.resolve("tools/combat-training"));
		stock = plain(legacy.resolve("stock"));
		live = tool.equals(dist.resolve("tools/combat-training-053")) && corpus.equals(dist.resolve("learned/combat-training-053"));
		gsPid = Long.parseLong(args[4]);
		gsStart = Long.parseLong(args[5]);
		lanes = Integer.parseInt(args[6]);
		maximum = Integer.parseInt(args[7]);
		cap = Integer.parseInt(args[8]);
		if (tool.equals(corpus) || tool.startsWith(legacy) || corpus.startsWith(dist.resolve("learned/combat-training"))
			|| !live && (tool.startsWith(dist) || corpus.startsWith(dist) || !tool.getParent().equals(corpus.getParent())
				|| !Files.isRegularFile(tool.getParent().resolve(".codex-owned.json"), LinkOption.NOFOLLOW_LINKS))
			|| !Path.of("").toRealPath().equals(stock) || Runtime.version().feature() != 25 || Runtime.getRuntime().maxMemory() > 2048 * MIB
			|| cap < 8 || cap > BLOCK_LIMIT || lanes < 1 || maximum < lanes || maximum > 6
			|| live && (lanes < 4 || cap != BLOCK_LIMIT || args[0].equals("run") && (gsPid <= 0 || gsStart <= 0))
			|| !live && (gsPid != 0 || gsStart != 0))
		{ throw new IOException("COURSE_ENTRYPOINT_SCOPE_OR_LIMITS"); }
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length != 9 || !List.of("run", "verify").contains(args[0])) { throw new IOException("COURSE_ENTRYPOINT_ARGUMENTS"); }
			new CombatTraining053Course(args).execute(args[0].equals("run"));
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError error) { error.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private void execute(boolean run) throws Exception
	{
		final Path oldCorpus = plain(dist.resolve("learned/combat-training"));
		try (var oldChannel = FileChannel.open(legacy.resolve("trainer.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
			var oldLock = oldChannel.tryLock(0, Long.MAX_VALUE, true);
			var channel = FileChannel.open(tool.resolve("course.lock"), run ? java.util.Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
				: java.util.Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
			var lock = channel.tryLock(0, Long.MAX_VALUE, !run))
		{
			if (oldLock == null || lock == null) { throw new IOException("COURSE_WRITER_ALREADY_ACTIVE"); }
			final var logger = Logger.getLogger("");
			final FileHandler log = run ? runLog() : null;
			if (log != null)
			{
				log.setEncoding("UTF-8");
				log.setFormatter(new SimpleFormatter());
				for (var handler : logger.getHandlers()) { logger.removeHandler(handler); }
				logger.addHandler(log);
			}
			try
			{
				initialize(run, oldCorpus);
				if (run)
				{
					if (ledger.terminal() == null && !train()) { return; }
					final Path publication = CombatTraining053Publication.publish(corpus, identity, plan, ledger);
					status(ledger.terminal(), publication.getFileName().toString());
				}
				else
				{
					if (ledger.terminal() != null)
					{ CombatTraining053Publication.verify(corpus.resolve("publication-" + ledger.proof() + ".tsv"), identity, plan, ledger); }
					System.out.printf("VERIFIED plan=%s cursor=%d/%d blocks=%d charged=%d proof=%s terminal=%s%n", plan.hash(), ledger.cursor(),
						plan.slots().size(), blocks, charged, ledger.proof(), ledger.terminal());
				}
			}
			catch (Exception | LinkageError | AssertionError error)
			{
				if (run)
				{
					try { status("FAULT", CombatTrainingCurriculum.reason(error.getMessage())); }
					catch (IOException statusFailure) { error.addSuppressed(statusFailure); }
				}
				throw error;
			}
			finally
			{
				if (log != null) { logger.removeHandler(log); log.close(); }
			}
		}
	}

	private FileHandler runLog() throws IOException
	{
		final Path launch = plain(Path.of(System.getProperty("phantom.course053.runLogs", "")));
		if (!tool.equals(launch.getParent()) || !launch.getFileName().toString().matches("run-[a-f0-9]{32}"))
		{ throw new IOException("COURSE_LOG_DIRECTORY_SCOPE"); }
		final Path directory = Files.createDirectory(launch.resolve("java"));
		return new FileHandler(directory.resolve("course-%g.log").toString(), (int) MIB, 2, true);
	}

	private void initialize(boolean run, Path oldCorpus) throws Exception
	{
		initialize(run, oldCorpus, false);
	}

	static VerifiedExport verifyForExport(Path location) throws Exception
	{
		final Path dist = plain(location);
		final Path tool = plain(dist.resolve("tools/combat-training-053"));
		final Path corpus = plain(dist.resolve("learned/combat-training-053"));
		if (!read(tool.resolve("owner.txt"), 256).strip().equals("PHANTOM-SHOT-AWARE-FULL-LEVEL-SIM-COURSE-053"))
		{ throw new IOException("COURSE_EXPORT_OWNER"); }
		final var source = new CombatTraining053Course(new String[] { "verify", dist.toString(), tool.toString(), corpus.toString(),
			"0", "0", "4", "6", Integer.toString(BLOCK_LIMIT) });
		final Path old = plain(dist.resolve("learned/combat-training"));
		// The live operator already owns these lock files. A reader must never create them.
		try (var operator = FileChannel.open(tool.resolve("operator.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
			var operatorLock = operator.tryLock(0, Long.MAX_VALUE, true);
			var oldChannel = FileChannel.open(source.legacy.resolve("trainer.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
			var oldLock = oldChannel.tryLock(0, Long.MAX_VALUE, true);
			var channel = FileChannel.open(tool.resolve("course.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
			var lock = channel.tryLock(0, Long.MAX_VALUE, true))
		{
			if (operatorLock == null || oldLock == null || lock == null) { throw new IOException("COURSE_WRITER_ALREADY_ACTIVE"); }
			final long workerPid = source.requireAbsentWorker();
			if (!Files.isRegularFile(corpus.resolve("terminal.tsv"), LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("COURSE_EXPORT_REQUIRES_TERMINAL"); }
			source.initialize(false, old, true);
			return source.verifiedExport(workerPid);
		}
	}

	private long requireAbsentWorker() throws IOException
	{
		final String worker = read(tool.resolve("worker.json"), 8192);
		final long workerPid = Long.parseLong(field(worker, "\"pid\"\\s*:\\s*(\\d+)"));
		if (workerPid <= 0 || ProcessHandle.of(workerPid).filter(ProcessHandle::isAlive).isPresent())
		{ throw new IOException("COURSE_WRITER_ALREADY_ACTIVE"); }
		return workerPid;
	}

	private VerifiedExport verifiedExport(long workerPid) throws Exception
	{
		final String terminal = ledger.terminal();
		if (terminal == null) { throw new IOException("COURSE_EXPORT_REQUIRES_TERMINAL"); }
		final String proof = ledger.proof();
		final String name = "publication-" + proof + ".tsv";
		final Path publication = corpus.resolve(name);
		final var status = new TreeMap<String, String>();
		for (String line : read(tool.resolve("course-status.properties"), 16_384).lines().toList())
		{
			final var field = line.split("=", 2);
			if (field.length != 2 || status.putIfAbsent(field[0], field[1]) != null) { throw new IOException("COURSE_EXPORT_STATUS_FIELD"); }
		}
		if (!terminal.equals(status.get("state")) || !proof.equals(status.get("proof")) || !name.equals(status.get("detail"))
			|| !started.toString().equals(status.get("startedUtc")) || !Long.toString(workerPid).equals(status.get("pid"))
			|| !Integer.toString(ledger.cursor()).equals(status.get("cursor")) || !Integer.toString(plan.slots().size()).equals(status.get("slots"))
			|| !PhantomShotAwareCombatTraining.MODEL.equals(status.get("model")) || !POLICY.equals(status.get("policy")))
		{ throw new IOException("COURSE_EXPORT_TERMINAL_STATUS_MISMATCH"); }
		CombatTraining053Publication.verify(publication, identity, plan, ledger);
		final String head = CombatTrainingCourseLedger.checked(read(publication, CombatTraining053Publication.MAX_BYTES)).lines().findFirst().orElseThrow();
		final Instant published = Instant.parse(head.split("\t", -1)[13]);
		final var frontier = ledger.active() == null ? new Metrics(0, 0, 0) : validate(ledger.cursor(), ledger.active(), false);
		final int total = Math.addExact(blocks, frontier.blocks());
		if (total > cap || !Integer.toString(total).equals(status.get("matchedBlocks"))
			|| !Integer.toString(charged + frontier.charged()).equals(status.get("chargedBlocks")) || terminal.equals("COURSE_BLOCK_CAP") && total < cap - 64
			|| terminal.equals("COURSE_COMPLETE") && ledger.active() != null || terminal.equals("COURSE_DEADLINE") && published.isBefore(deadline))
		{ throw new IOException("COURSE_EXPORT_TERMINAL_BOUND"); }
		final var header = new PhantomShotSimIndex.Header(identity.source(), identity.stock(), identity.artifacts(), identity.inputs(), identity.plan(),
			identity.coverage(), identity.launch(), proof, terminal, started, published, sha(publication), plan.slots().size(), ledger.cursor());
		PhantomShotSimIndex.validateHeader(header);
		final Path priorIndex = dist.resolve("learned/combat-training-054");
		final long publishedIndexBytes = Files.notExists(priorIndex, LinkOption.NOFOLLOW_LINKS) ? 0 : bytes(plain(priorIndex));
		final long available = DISK_LIMIT - oldBytes - bytes(corpus) - publishedIndexBytes - 2 * MIB;
		if (available <= 0) { throw new IOException("COURSE_EXPORT_DISK_CAP"); }
		System.out.printf("VERIFIED_053 terminal=%s cursor=%d/%d blocks=%d charged=%d proof=%s publication=%s counts=%s%n",
			terminal, ledger.cursor(), plan.slots().size(), total, charged + frontier.charged(), proof, header.sourcePublicationSha(), counts);
		return new VerifiedExport(stock, plan, ledger, header, available);
	}

	private void initialize(boolean run, Path oldCorpus, boolean export) throws Exception
	{
		if (!OLD_TERMINAL.equals(sha(oldCorpus.resolve("adaptive-049-course/terminal.tsv")))) { throw new IOException("COURSE_LEGACY_TERMINAL_PIN"); }
		final String manifest = read(tool.resolve("artifacts.tsv"), 16_384);
		final String source = manifest.lines().findFirst().orElseThrow();
		if (!source.matches("combat-training-artifacts/053/1\t[a-f0-9]{40}")) { throw new IOException("COURSE_ARTIFACT_SOURCE"); }
		final StringBuilder checked = new StringBuilder(source).append('\n');
		final Path runner = plain(tool.resolve("runner"));
		for (String name : JARS) { checked.append(name).append('\t').append(sha(runner.resolve(name))).append('\n'); }
		final Path helper = runner.resolve("PhantomCombatTrainer.jar");
		final Path core = runner.resolve("TrainerCore.jar");
		if (!checked.toString().equals(manifest) || !fromJar(PhantomCombatScalarTraining.class, core)
			|| (export ? !PhantomShotSimIndex.ARTIFACTS.equals(digest(manifest)) || !fromJar(CombatTraining053Plan.class, helper)
				|| !fromJar(CombatTraining053Publication.class, helper) || !fromJar(CombatTrainingCourseLedger.class, helper)
				|| !fromJar(PhantomShotAwareCombatTraining.class, helper) || !fromJar(StockCombatTrainingCapture.class, helper)
				|| !fromJar(PhantomCombatScenarioGenerator.class, core) || !fromJar(PhantomCombatContextCatalog.class, core)
				: !fromJar(CombatTraining053Course.class, helper)))
		{ throw new IOException("COURSE_ARTIFACT_PIN"); }
		final String stockHash = stockIdentity(legacy, stock);
		final Path demand = tool.resolve("demand.tsv");
		final String input = digest(POLICY + "\n" + stockHash + "\n" + sha(demand) + "\n" + OLD_PLAN + "\n" + OLD_TERMINAL + "\n" + cap);
		final Path launchPath = corpus.resolve("launch.tsv");
		if (run && Files.notExists(launchPath, LinkOption.NOFOLLOW_LINKS))
		{
			if (Files.getFileStore(corpus).getUsableSpace() < 2L * CombatTraining053Plan.MAX_DOCUMENT + RESERVED_BYTES)
			{ throw new IOException("COURSE_NO_INITIAL_PROPERTIES_ROOM"); }
			final Instant firstProcessStart = ProcessHandle.current().info().startInstant().orElseThrow();
			atomicWrite(launchPath, CombatTrainingCourseLedger.seal("course-launch/053/1\t" + firstProcessStart + "\t" + firstProcessStart.plus(DURATION) + "\t" + input + "\n"));
		}
		final String launch = read(launchPath, 4096);
		final var fields = CombatTrainingCourseLedger.checked(launch).strip().split("\t", -1);
		if (fields.length != 4 || !fields[0].equals("course-launch/053/1") || !fields[3].equals(input)) { throw new IOException("COURSE_LAUNCH_PIN"); }
		started = Instant.parse(fields[1]);
		deadline = Instant.parse(fields[2]);
		if (!deadline.equals(started.plus(DURATION)) || started.isAfter(Instant.now())) { throw new IOException("COURSE_DEADLINE_PIN"); }
		if (run) { status("SEALING_PLAN", "-"); }
		StockCombatTrainingCapture.start(stock);
		plan = new CombatTraining053Plan(stock, digest(manifest + input), CombatTraining053Plan.readDemand(demand));
		oldBytes = bytes(oldCorpus);
		reserved = plan.proposal().getBytes(java.nio.charset.StandardCharsets.UTF_8).length
			+ plan.coverage().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + RESERVED_BYTES;
		if (run && Files.notExists(corpus.resolve("segments"), LinkOption.NOFOLLOW_LINKS)
			&& (oldBytes + reserved > DISK_LIMIT || Files.getFileStore(corpus).getUsableSpace() < reserved))
		{ throw new IOException("COURSE_NO_METADATA_RESERVE"); }
		bind(corpus.resolve("plan.tsv"), plan.proposal(), run);
		bind(corpus.resolve("coverage-catalog.tsv"), plan.coverage(), run);
		identity = new CombatTraining053Publication.Identity(source.split("\t")[1], stockHash, digest(manifest), input, plan.hash(), digest(plan.coverage()), digest(launch));
		ledger = new CombatTrainingCourseLedger(corpus, plan.hash(), plan.slots().size(), run);
		final var closed = ledger.closed();
		for (int ordinal = 0; ordinal < closed.size(); ordinal++) { accept(ordinal, closed.get(ordinal)); }
		if (ledger.terminal() != null && ledger.terminal().equals("COURSE_COMPLETE") && ledger.cursor() != plan.slots().size())
		{ throw new IOException("COURSE_FALSE_COMPLETION"); }
		if (ledger.active() != null) { validate(ledger.cursor(), ledger.active(), false); }
	}

	private static boolean fromJar(Class<?> type, Path jar) throws Exception
	{
		return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).equals(jar);
	}

	static String stockIdentity(Path legacy, Path stock) throws Exception
	{
		final String manifest = read(legacy.resolve("inputs.tsv"), 4 * (int) MIB);
		final var expected = new TreeMap<String, String>();
		final var stockRows = new StringBuilder();
		for (String line : manifest.lines().filter(row -> row.startsWith("stock\t")).toList())
		{
			final var fields = line.split("\t", -1);
			if (fields.length != 3 || !fields[2].matches("[a-f0-9]{64}") || expected.putIfAbsent(fields[1], fields[2]) != null)
			{ throw new IOException("COURSE_STOCK_MANIFEST"); }
			stockRows.append(line).append('\n');
		}
		if (!OLD_STOCK.equals(digest(stockRows.toString()))) { throw new IOException("COURSE_STOCK_POLICY_PIN"); }
		try (var paths = Files.walk(stock))
		{
			for (Path path : paths.toList())
			{
				if (!path.equals(path.toRealPath()) || Files.isSymbolicLink(path)) { throw new IOException("COURSE_STOCK_REPARSE"); }
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) { continue; }
				if (!sha(path).equals(expected.remove(stock.relativize(path).toString().replace('\\', '/'))))
				{ throw new IOException("COURSE_STOCK_FILE_PIN " + stock.relativize(path)); }
			}
		}
		if (!expected.isEmpty()) { throw new IOException("COURSE_STOCK_INCOMPLETE"); }
		return OLD_STOCK;
	}

	private static Path plain(Path path) throws IOException
	{
		final Path expected = path.toAbsolutePath().normalize();
		if (!expected.equals(expected.toRealPath()) || !Files.isDirectory(expected, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("COURSE_DIRECTORY_SCOPE"); }
		return expected;
	}

	private static void bind(Path file, String exact, boolean create) throws IOException
	{
		if (create && Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) { atomicWrite(file, exact, CombatTraining053Plan.MAX_DOCUMENT, false); }
		if (!exact.equals(read(file, CombatTraining053Plan.MAX_DOCUMENT))) { throw new IOException("COURSE_PLAN_OR_COVERAGE_PIN " + file.getFileName()); }
	}

	static String sha(Path file) throws Exception
	{
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !file.equals(file.toRealPath())) { throw new IOException("COURSE_PINNED_FILE_SCOPE"); }
		final var hash = MessageDigest.getInstance("SHA-256");
		try (var in = new java.security.DigestInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), hash))
		{ in.transferTo(java.io.OutputStream.nullOutputStream()); }
		return HexFormat.of().formatHex(hash.digest());
	}

	private static long bytes(Path root) throws IOException
	{
		long total = 0;
		try (var paths = Files.walk(root))
		{
			for (Path path : paths.toList())
			{
				if (!path.equals(path.toRealPath())) { throw new IOException("COURSE_BUDGET_REPARSE"); }
				if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { total = Math.addExact(total, Files.size(path)); }
			}
		}
		return total;
	}

	private boolean train() throws Exception
	{
		if (ledger.active() != null && completeFrontier(ledger.active())) { commitFrontier(); }
		try (var workers = new PhantomCombatTrainingWorkers(maximum))
		{
			while (ledger.cursor() < plan.slots().size())
			{
				if (!boundary(0)) { return ledger.terminal() != null; }
				if (!trainSlot(workers)) { return ledger.terminal() != null; }
				commitFrontier();
			}
		}
		ledger.finish("COURSE_COMPLETE");
		return true;
	}

	private void commitFrontier() throws IOException
	{
		final int ordinal = ledger.cursor();
		final String frame = ledger.active();
		validate(ordinal, frame, true);
		ledger.commit();
		accept(ordinal, frame);
		status("RUNNING", "-");
	}

	private static boolean completeFrontier(String frame) throws IOException
	{
		if (!frame.startsWith("CAPTURED\t")) { return true; }
		final var rows = frame.lines().toList();
		return rows.size() - 1 == captureHeader(rows.getFirst().split("\t", -1)).cells();
	}

	private boolean trainSlot(PhantomCombatTrainingWorkers workers) throws Exception
	{
		final int ordinal = ledger.cursor();
		final var slot = plan.slots().get(ordinal);
		final var captured = plan.capture(slot);
		final var fixture = captured.fixture();
		final var key = ordinal + "\t" + slot.phase() + "\t" + slot.actor().classId() + "\t" + slot.actor().level();
		if (fixture == null)
		{
			prepareFinalFrame("REFUSED\t" + key + "\t" + String.join(";", captured.refusals()) + "\n");
			return true;
		}
		if (usedFixtures.contains(fixture.fingerprint()))
		{
			prepareFinalFrame("ALIAS\t" + key + "\t" + fixture.fingerprint() + "\n");
			return true;
		}
		final var scenarios = new ArrayList<Cell>();
		for (Profile profile : fixture.profiles())
		{
			for (int hp = fixture.scalar().hp() > 2 ? 0 : 1; hp <= 1; hp++)
			{
				for (int mp = 0; mp <= (fixture.scalar().mp() > 0 ? 1 : 0); mp++) { scenarios.add(new Cell(profile, hp, mp)); }
			}
		}
		final var moves = new TreeMap<>(fixture.actions()).values().stream().map(PhantomShotAwareCombatTraining.Action::move).toList();
		if (moves.isEmpty() || moves.size() > 64 || moves.getFirst().id() != 0) { throw new IOException("COURSE_ACTION_BOUND"); }
		final String header = header(key, captured, scenarios.size(), moves);
		if (ledger.active() != null && !ledger.active().startsWith(header)) { throw new IOException("COURSE_FRONTIER_MODEL_CHANGED"); }
		if (ledger.active() == null) { ledger.save(header); }
		final var output = new StringBuilder(ledger.active());
		final var activeRows = output.toString().lines().skip(1).toList();
		for (int index = 0; index < activeRows.size(); index++)
		{
			if (!activeRows.get(index).startsWith(cellKey(index, scenarios.get(index)))) { throw new IOException("COURSE_FRONTIER_CELL_CHANGED"); }
		}
		for (int index = activeRows.size(); index < scenarios.size(); index++)
		{
			final Cell cell = scenarios.get(index);
			final String result = compareCell(workers, fixture, moves, index, cell);
			if (result == null) { return false; }
			output.append(result);
			ledger.save(output.toString());
		}
		return true;
	}

	private void prepareFinalFrame(String exact) throws IOException
	{
		if (ledger.active() == null) { ledger.save(exact); }
		else if (!exact.equals(ledger.active())) { throw new IOException("COURSE_FRONTIER_CAPTURE_CHANGED"); }
	}

	static String header(String key, CombatTraining053Plan.Captured captured, int cells, List<Move> moves)
	{
		final var fixture = captured.fixture();
		final var scalar = fixture.scalar();
		final var basic = scalar.basic();
		final var facts = moves.stream().map(move -> move.id() + "/" + move.skill().rank() + "/" + Long.toUnsignedString(move.skill().definition(), 16)).toList();
		return String.join("\t", "CAPTURED", key, fixture.fingerprint(), Integer.toString(cells), Integer.toString(captured.recipe().weapon()),
			Integer.toString(captured.recipe().npc()), scalar.actor().role().name(), Integer.toString(basic.grade()), basic.family().name(),
			basic.equipment(), Integer.toString(basic.distance()), Integer.toString(basic.ammunitionItem()), Long.toString(basic.ammunition()),
			Double.toString(scalar.hp()), Double.toString(scalar.mp()), Double.toString(scalar.target().maximumHp()),
			String.join(",", facts), new TreeMap<>(fixture.stock()).toString(), new TreeMap<>(fixture.gaps()).toString(),
			scalar.refusals() + "/" + new TreeMap<>(fixture.actionGaps()), String.join(";", captured.refusals())) + "\n";
	}

	private static String cellKey(int index, Cell cell)
	{
		return "C\t" + index + "\t" + cell.profile().physical() + "\t" + cell.profile().magic() + "\t" + cell.hp() + "/" + cell.mp() + "\t";
	}

	private String compareCell(PhantomCombatTrainingWorkers workers, PhantomShotAwareCombatTraining.Fixture fixture, List<Move> moves,
		int index, Cell cell) throws Exception
	{
		final String key = cellKey(index, cell);
		if (moves.size() < 2) { return key + "UNSUPPORTED\t-1\t0\t0\tNO_MODELED_ALTERNATIVE\n"; }
		final int[] actions = moves.stream().mapToInt(Move::id).toArray();
		final var evidence = new ArrayList<List<Arm>>();
		final var looks = new StringBuilder();
		var survivors = CombatTrainingRace.all(actions.length);
		final long seed = PhantomCombatScalarTraining.definition(POLICY + "/" + fixture.fingerprint() + "/" + cell);
		int paid = 0;
		while (true)
		{
			final int look = CombatTrainingRace.nextLook(evidence.size());
			if (!boundary(look)) { return null; }
			final var contenders = survivors;
			final var requests = IntStream.range(evidence.size(), look).boxed().toList();
			final var matched = workers.compute(requests, lanes, round -> round(fixture, cell, moves, contenders, seed, round));
			if (!Instant.now().isBefore(deadline)) { ledger.finish("COURSE_DEADLINE"); return null; }
			for (Round round : matched)
			{
				evidence.add(round.arms());
				if (round.charged()) { paid++; }
			}
			final var result = CombatTrainingRace.evaluate(evidence, actions, survivors);
			survivors = result.survivors();
			looks.append(look).append(':').append(digest(matched.toString())).append(',');
			if (result.verdict().status() != Status.RUNNING)
			{
				return key + result.verdict().status() + "\t" + result.verdict().preferred() + "\t" + look + "\t" + paid + "\t" + looks + "\n";
			}
		}
	}

	private static Round round(PhantomShotAwareCombatTraining.Fixture fixture, Cell cell, List<Move> moves, java.util.BitSet active, long seed, int round)
	{
		final var random = new SplittableRandom(seed + 0x9E3779B97F4A7C15L * round);
		final double hp = Math.max(1, fixture.scalar().hp() * (cell.hp() == 0 ? random.nextDouble(.18, .5) : random.nextDouble(.5, 1)));
		final double mp = fixture.scalar().mp() * (cell.mp() == 0 ? random.nextDouble(.02, .5) : random.nextDouble(.5, 1));
		final long common = random.nextLong();
		final var arms = new ArrayList<Arm>(Collections.nCopies(moves.size(), null));
		boolean paid = false;
		for (int arm = active.nextSetBit(0); arm >= 0; arm = active.nextSetBit(arm + 1))
		{
			final var trial = PhantomShotAwareCombatTraining.trial(fixture, cell.profile(), moves, moves.get(arm), hp, mp, common);
			paid |= trial.chargedLanded() > 0;
			final var result = trial.result();
			arms.set(arm, new Arm(result.outcome(), result.actions().isEmpty() ? -1 : result.actions().getFirst(), result.millis(), result.hp(),
				result.mp(), result.enemyHp(), Math.addExact(result.itemCost(), Math.addExact(trial.soulSpent(), trial.spiritSpent())), digest(trial.toString())));
		}
		return new Round(Collections.unmodifiableList(arms), paid);
	}

	private void accept(int ordinal, String frame) throws IOException
	{
		final Metrics metrics = validate(ordinal, frame, true);
		blocks = Math.addExact(blocks, metrics.blocks());
		charged = Math.addExact(charged, metrics.charged());
		cells += metrics.cells();
		if (plan.slots().get(ordinal).phase() == CombatTraining053Plan.Phase.BREADTH) { breadth++; }
		if (frame.startsWith("CAPTURED\t"))
		{
			final var header = captureHeader(frame.lines().findFirst().orElseThrow().split("\t", -1));
			if (!usedFixtures.add(header.fingerprint())) { throw new IOException("COURSE_DUPLICATE_CAPTURE"); }
			captures++;
		}
		else if (frame.startsWith("ALIAS\t")) { aliases++; }
		else { refusals++; }
		CombatTraining053Publication.counts(frame).forEach((status, count) -> counts.merge(status, count, Integer::sum));
	}

	private static CaptureHeader captureHeader(String[] fields) throws IOException
	{
		if (fields.length != 24 || !fields[5].matches("[a-f0-9]{64}")) { throw new IOException("COURSE_CAPTURE_HEADER"); }
		final int expected = Integer.parseInt(fields[6]);
		if (expected < 1 || expected > 24) { throw new IOException("COURSE_CAPTURE_CELL_BOUND"); }
		return new CaptureHeader(expected, fields[5]);
	}

	private Metrics validate(int ordinal, String frame, boolean complete) throws IOException
	{
		final var slot = plan.slots().get(ordinal);
		final var rows = frame.lines().toList();
		final var header = rows.getFirst().split("\t", -1);
		if (header.length < 6 || !header[1].equals(Integer.toString(ordinal)) || !header[2].equals(slot.phase().name())
			|| !header[3].equals(Integer.toString(slot.actor().classId())) || !header[4].equals(Integer.toString(slot.actor().level())))
		{ throw new IOException("COURSE_FRAME_PLAN_MISMATCH"); }
		if (!header[0].equals("CAPTURED"))
		{
			if (rows.size() != 1 || header.length != 6 || !header[0].equals("REFUSED") && !(header[0].equals("ALIAS") && usedFixtures.contains(header[5])))
			{ throw new IOException("COURSE_NON_CAPTURE_FRAME"); }
			return new Metrics(0, 0, 0);
		}
		final var capture = captureHeader(header);
		final int finished = rows.size() - 1;
		if (finished > capture.cells() || complete && finished != capture.cells()) { throw new IOException("COURSE_UNFINISHED_FRAME"); }
		final int actionCount = header[19].split(",", -1).length;
		int matched = 0, paid = 0;
		for (int index = 0; index < finished; index++)
		{
			final var row = rows.get(index + 1).split("\t", -1);
			if (row.length != 10 || !row[0].equals("C") || !row[1].equals(Integer.toString(index)) || !row[4].matches("[01]/[01]"))
			{ throw new IOException("COURSE_CELL_ROW"); }
			new Profile(Mode.valueOf(row[2]), Mode.valueOf(row[3]));
			final Status status = Status.valueOf(row[5]);
			final int preferred = Integer.parseInt(row[6]), rounds = Integer.parseInt(row[7]), chargedRounds = Integer.parseInt(row[8]);
			final boolean supported = status == Status.PREFERRED || status == Status.EQUIVALENT || status == Status.BUDGET_INCONCLUSIVE;
			if (chargedRounds < 0 || chargedRounds > rounds || chargedRounds > 0 && row[2].equals("NONE") && row[3].equals("NONE")
				|| (status == Status.PREFERRED ? preferred < 0 || preferred >= actionCount : preferred != -1)
				|| (supported ? actionCount < 2 || !validLooks(rounds, row[9]) : status != Status.UNSUPPORTED || rounds != 0 || !row[9].equals("NO_MODELED_ALTERNATIVE")))
			{ throw new IOException("COURSE_CELL_WITNESS"); }
			matched += rounds;
			paid += chargedRounds;
		}
		return new Metrics(matched, paid, finished);
	}

	private static boolean validLooks(int rounds, String text)
	{
		int prior = 0;
		if (!text.endsWith(",")) { return false; }
		for (String token : text.split(","))
		{
			if (prior == 64) { return false; }
			prior = CombatTrainingRace.nextLook(prior);
			if (!token.matches(prior + ":[a-f0-9]{64}")) { return false; }
		}
		return prior > 0 && prior == rounds;
	}

	private boolean boundary(int nextLook) throws Exception
	{
		while (true)
		{
			if (!Instant.now().isBefore(deadline)) { ledger.finish("COURSE_DEADLINE"); return false; }
			if (Files.isRegularFile(tool.resolve("stop.request"), LinkOption.NOFOLLOW_LINKS)) { status("PAUSED_STOP", "-"); return false; }
			if (oldBytes + reserved + ledger.bytes() + 2L * CombatTrainingCourseLedger.MAX_FRAME_BYTES > DISK_LIMIT
				|| Files.getFileStore(corpus).getUsableSpace() < RESERVED_BYTES + 2L * CombatTrainingCourseLedger.MAX_FRAME_BYTES)
			{ ledger.finish("COURSE_DISK_CAP"); return false; }
			final Metrics frontier = ledger.active() == null ? new Metrics(0, 0, 0) : validate(ledger.cursor(), ledger.active(), false);
			if (blocks + frontier.blocks() + nextLook > cap || blocks + frontier.blocks() == cap)
			{ ledger.finish("COURSE_BLOCK_CAP"); return false; }
			if (!live) { health = new Health("OFFLINE_FIXTURE", 0, 0, 0, 0, 0); return true; }
			if (System.nanoTime() - healthAt >= Duration.ofSeconds(15).toNanos() || healthAt == 0) { measureHealth(); }
			if (health.state().equals("HEALTHY")) { return true; }
			status("WAITING_HEALTH", health.state());
			Thread.sleep(5000);
		}
	}

	private void measureHealth()
	{
		healthAt = System.nanoTime();
		health = health(dist, gsPid, gsStart);
		if (health.state().equals("BARTZ_PRESSURE") || health.cpu() > .82 || health.gsCpu() > .78 || health.heap() > 12_288 * MIB * .85
			|| health.queue() > 8) { lanes = 4; }
		else if (health.cpu() < .72 && health.gsCpu() < .65 && health.heap() < 12_288 * MIB * .80 && health.queue() <= 4
			&& health.availableMemory() >= 1536 * MIB) { lanes = Math.min(maximum, lanes + 1); }
	}

	static Health health(Path dist, long gsPid, long gsStart)
	{
		try
		{
			final boolean same = ProcessHandle.of(gsPid).filter(ProcessHandle::isAlive).flatMap(p -> p.info().startInstant())
				.map(time -> time.toEpochMilli() == gsStart).orElse(false);
			if (!same) { throw new IOException("BARTZ_GAME_IDENTITY_CHANGED"); }
			final var nativeStatus = read(dist.resolve("learned/combat-v2/runtime-status.json"), 256 * 1024);
			final var scoutPath = dist.resolve("game/data/phantoms/travel/learned/physical-scout-status.txt");
			final var scout = read(scoutPath, 64 * 1024);
			if (!nativeStatus.contains("\"state\":\"ACTIVE\"") || !nativeStatus.contains("\"shotAware\":true")
				|| Long.parseLong(field(nativeStatus, "\"pid\":(\\d+)")) != gsPid
				|| !fresh(Instant.parse(field(nativeStatus, "\"updatedUtc\":\"([^\"]+)\"")))
				|| !fresh(Files.getLastModifiedTime(scoutPath, LinkOption.NOFOLLOW_LINKS).toInstant())
				|| !scout.startsWith("state=PHYSICAL_SCOUTS_RUNNING"))
			{ throw new IOException("BARTZ_STATUS_NOT_FRESH"); }
			final long used = Long.parseLong(field(scout, "(?m)^heap_used_bytes=(\\d+)"));
			final long max = Long.parseLong(field(scout, "(?m)^heap_max_bytes=(\\d+)"));
			final int queue = Integer.parseInt(field(scout, "(?m)^path_queue=(\\d+)"));
			final double gsCpu = Double.parseDouble(field(scout, "(?m)^process_cpu=([0-9.eE+-]+)"));
			final double cpu = OS.getCpuLoad();
			final long memory = OS.getFreeMemorySize();
			if (max != 12_288 * MIB || !scout.lines().anyMatch("ordinary_target=128"::equals) || !scout.lines().anyMatch("physical_ceiling=160"::equals)
				|| !Double.isFinite(cpu) || cpu < 0 || !Double.isFinite(gsCpu) || gsCpu < 0)
			{ throw new IOException("BARTZ_HEALTH_CONTRACT_CHANGED"); }
			final boolean pressure = cpu > .94 || gsCpu > .90 || used > max * .93 || queue > 16 || memory < 768 * MIB;
			return new Health(pressure ? "BARTZ_PRESSURE" : "HEALTHY", cpu, gsCpu, used, queue, memory);
		}
		catch (IOException | RuntimeException refused)
		{ return new Health(CombatTrainingCurriculum.reason(refused.getMessage()), 0, 0, 0, 0, 0); }
	}

	private static String field(String text, String regex) throws IOException
	{
		final var match = Pattern.compile(regex).matcher(text);
		if (!match.find()) { throw new IOException("BARTZ_STATUS_FIELD_MISSING"); }
		return match.group(1);
	}

	private static boolean fresh(Instant instant)
	{
		final long age = Duration.between(instant, Instant.now()).toSeconds();
		return age >= -5 && age <= 150;
	}

	private void status(String state, String detail) throws IOException
	{
		final var properties = new TreeMap<String, Object>();
		properties.put("state", state);
		properties.put("detail", detail);
		properties.put("model", PhantomShotAwareCombatTraining.MODEL);
		properties.put("policy", POLICY);
		properties.put("pid", pid);
		properties.put("pidStartEpochMs", ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli());
		properties.put("updatedUtc", Instant.now());
		properties.put("startedUtc", started);
		properties.put("deadlineUtc", deadline);
		properties.put("gsPid", gsPid);
		properties.put("lanes", lanes);
		properties.put("maxLanes", maximum);
		properties.put("blockLimit", cap);
		properties.put("diskLimitBytes", DISK_LIMIT);
		properties.put("health", health.state());
		properties.put("hostCpu", health.cpu());
		properties.put("gsCpu", health.gsCpu());
		properties.put("gsHeap", health.heap());
		properties.put("gsPathQueue", health.queue());
		properties.put("hostFreeMemory", health.availableMemory());
		if (ledger != null)
		{
			final Metrics frontier = ledger.active() == null ? new Metrics(0, 0, 0) : validate(ledger.cursor(), ledger.active(), false);
			final long seconds = Math.max(1, Duration.between(started, Instant.now()).toSeconds());
			final int remaining = plan.slots().size() - ledger.cursor();
			properties.put("sourceCommit", identity.source());
			properties.put("stock", identity.stock());
			properties.put("artifacts", identity.artifacts());
			properties.put("inputs", identity.inputs());
			properties.put("coverage", identity.coverage());
			properties.put("plan", plan.hash());
			properties.put("proof", ledger.proof());
			properties.put("cursor", ledger.cursor());
			properties.put("slots", plan.slots().size());
			properties.put("remainingSlots", remaining);
			properties.put("professions", plan.professions());
			properties.put("legalLevels", plan.levels());
			properties.put("rankUnlockRows", plan.ranks());
			properties.put("breadthClosed", breadth);
			properties.put("captured", captures);
			properties.put("aliases", aliases);
			properties.put("refused", refusals);
			properties.put("closedBlocks", blocks);
			properties.put("closedChargedBlocks", charged);
			properties.put("matchedBlocks", blocks + frontier.blocks());
			properties.put("chargedBlocks", charged + frontier.charged());
			properties.put("closedCells", cells);
			properties.put("frontierCells", frontier.cells());
			properties.put("legacyLearnedBytes", oldBytes);
			properties.put("trackedNewBytes", reserved - RESERVED_BYTES + ledger.bytes());
			properties.put("reservedBytes", RESERVED_BYTES);
			properties.put("blocksPerSecond", (blocks + frontier.blocks()) / (double) seconds);
			properties.put("slotEtaSeconds", ledger.cursor() == 0 ? -1 : remaining * seconds / ledger.cursor());
			counts.forEach((outcome, count) -> properties.put(outcome.name(), count));
		}
		final var text = new StringBuilder();
		properties.forEach((key, value) -> text.append(key).append('=').append(value).append('\n'));
		atomicWrite(tool.resolve("course-status.properties"), text.toString(), 16_384, true);
	}
}
