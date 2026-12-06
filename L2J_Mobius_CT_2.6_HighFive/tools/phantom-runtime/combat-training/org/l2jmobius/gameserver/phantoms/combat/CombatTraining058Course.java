package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining058Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Cell;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Prefix;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Proof;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Finite 058 DB-free course with one durable writer and deterministic computation lanes. */
public final class CombatTraining058Course
{
	private static final int INDEX_RESERVE = 12 * 1024 * 1024;
	private static final long PID = ProcessHandle.current().pid();
	private final Path dist, tool, corpus, stock;
	private final long gamePid, gameEpoch;
	private final int initial, maximum;
	private final boolean live;
	private final String artifact;
	private Instant nextSample = Instant.EPOCH;
	private long observedStorage;
	private long addedBytes;
	private int lanes;
	private String health = "HEALTHY";

	private CombatTraining058Course(String[] args) throws IOException
	{
		require(args.length == 9 && Runtime.version().feature() == 25, "UTILITY_ARGUMENTS");
		dist = plain(Path.of(args[1]));
		tool = plain(Path.of(args[2]));
		corpus = plain(Path.of(args[3]));
		stock = plain(dist.resolve("tools/combat-training/stock"));
		require(Path.of("").toRealPath().equals(stock), "UTILITY_STOCK_CWD");
		gamePid = Long.parseLong(args[5]);
		gameEpoch = Long.parseLong(args[6]);
		initial = Integer.parseInt(args[7]);
		maximum = Integer.parseInt(args[8]);
		lanes = initial;
		live = tool.equals(dist.resolve("tools").resolve(PhantomUtilityCourse058.DIRECTORY));
		require(live == corpus.equals(dist.resolve("learned").resolve(PhantomUtilityCourse058.DIRECTORY))
			&& (live || !tool.startsWith(dist) && !corpus.startsWith(dist) && tool.getParent().equals(corpus.getParent()))
			&& initial >= (live ? 4 : 1) && maximum >= initial && maximum <= 6, "UTILITY_ROOT_OR_WORKERS");
		final var manifest = new StringBuilder(PhantomUtilityCourse058.ARTIFACTS + "\n");
		for (String name : PhantomUtilityCourse058.JARS)
		{
			manifest.append(line(name, PhantomSimCompatibility052.fileFingerprint(tool.resolve("runner").resolve(name))));
		}
		final String exact = read(tool.resolve("artifacts.tsv"), 4096);
		require(exact.contentEquals(manifest), "UTILITY_ARTIFACTS");
		require(PhantomSimCompatibility052.strictLoadedJar(PhantomUtilityCourse058.class).equals(tool.resolve("runner/TrainerCore.jar"))
			&& PhantomSimCompatibility052.strictLoadedJar(CombatTraining058Course.class).equals(tool.resolve("runner/PhantomCombatTrainer.jar")),
			"UTILITY_LOADED_RUNNER");
		artifact = digest(exact);
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			final var course = new CombatTraining058Course(args);
			course.execute(args[0], args[4]);
			StockCombatTrainingCapture.requireDatabaseFree();
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError error) { error.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private void execute(String operation, String pin) throws Exception
	{
		final Path lock = corpus.resolve("writer.lock");
		try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = channel.tryLock())
		{
			require(lease != null, "UTILITY_WRITER_ACTIVE");
			switch (operation)
			{
				case "prepare" -> prepare(pin);
				case "start" -> start(plan(pin));
				case "verify" -> verify(plan(pin));
				default -> throw new IOException("UTILITY_OPERATION");
			}
		}
	}

	private Plan plan(String pin) throws IOException
	{
		final var plan = PhantomUtilityCourse058.readPlan(corpus, pin);
		require(plan.artifact().equals(artifact)
			&& plan.coverage().equals(PhantomSimCompatibility052.fileFingerprint(corpus.resolve("coverage.tsv"))), "UTILITY_PLAN_ARTIFACT");
		return plan;
	}

	private void prepare(String source) throws Exception
	{
		require(!live && source.matches("[a-f0-9]{40}") && Files.notExists(corpus.resolve("plan.tsv"), NOFOLLOW_LINKS), "UTILITY_PREPARE");
		final boolean operational = Boolean.getBoolean("phantom.course058.stageProduction");
		final int limit = Integer.getInteger("phantom.course058.fixtureCells", 96);
		require(limit >= 1 && limit <= 256, "UTILITY_FIXTURE_LIMIT");
		final var generator = generator();
		final Path coverage = corpus.resolve("coverage.tsv");
		final var raw = CombatTraining058Plan.build(dist, stock, operational, limit, coverage, tool.resolve("demand.tsv"));
		final List<Cell> cells = raw.stream().map(record ->
		{
			final var recipe = record.recipe();
			final List<Opening> actions = IntStream.range(0, record.actionIds().size()).mapToObj(i ->
				new Opening(record.actionIds().get(i), record.ranks().get(i), record.kinds().get(i))).toList();
			return new Cell(new Prefix(recipe.classId(), recipe.level(), recipe.weapon(), recipe.npc()),
				record.key(), encode(recipe), actions);
		}).toList();
		require(!cells.isEmpty() && cells.size() <= PhantomUtilityCourse058.MAX_CELLS, "UTILITY_EMPTY_OR_OVERSIZED_PLAN");
		final var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final var encoding = Base64.getUrlEncoder().withoutPadding();
		atomicWrite(tool.resolve("publication-signing.key"), encoding.encodeToString(pair.getPrivate().getEncoded()) + "\n", 256, false);
		final var plan = new Plan(null, source, artifact, generator.gradedFingerprint(),
			PhantomSimCompatibility052.fileFingerprint(coverage), encoding.encodeToString(pair.getPublic().getEncoded()), operational, cells);
		final String exact = plan.encode(), pin = digest(exact);
		atomicWrite(corpus.resolve("plan.tsv"), exact, PhantomUtilityCourse058.MAX_PLAN, false);
		plan(pin);
		System.out.printf("SEALED_058 plan=%s cells=%d worstBlocks=%d operational=%s%n", pin, cells.size(), cells.size() * 64, operational);
	}

	private PhantomCombatScenarioGenerator generator() throws Exception
	{
		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		return new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
	}

	private static String encode(Recipe value)
	{
		return value.classId() + "/" + value.level() + "/" + value.weapon() + "/" + value.offhand() + "/" + value.npc() + "/"
			+ value.distance() + "/" + value.ammoId() + "/" + value.count() + "/" + value.hpFraction() + "/" + value.mpFraction()
			+ "/" + value.shotItem() + "/" + value.shotCount() + "/" + value.shotFlags();
	}

	static Recipe recipe(Cell cell) throws IOException
	{
		final var f = cell.recipe().split("/", -1);
		require(f.length == 13, "UTILITY_RECIPE");
		final var result = new Recipe(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]),
			Integer.parseInt(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6]), Integer.parseInt(f[7]),
			Double.parseDouble(f[8]), Double.parseDouble(f[9]), Integer.parseInt(f[10]), Integer.parseInt(f[11]), Integer.parseInt(f[12]));
		require(cell.recipe().equals(encode(result)) && cell.prefix().equals(new Prefix(result.classId(), result.level(), result.weapon(), result.npc())),
			"UTILITY_RECIPE_BINDING");
		return result;
	}

	private static final class Cursor
	{
		private final StringBuilder rows = new StringBuilder();
		private int closed, blocks, qualified;
		private int preferred, equivalent, inconclusive;
		private String head;

		private Cursor(String head) { this.head = head; }
	}

	private Cursor recover(Plan plan) throws IOException
	{
		final var cursor = new Cursor(plan.pin());
		final var directory = corpus.resolve("segments");
		if (Files.notExists(directory, NOFOLLOW_LINKS)) { return cursor; }
		plain(directory);
		try (var segments = Files.list(directory))
		{
			final var paths = segments.limit(plan.cells().size() + 1L).sorted().toList();
			require(paths.size() <= plan.cells().size(), "UTILITY_SEGMENT_COUNT");
			for (Path path : paths)
			{
				require(path.equals(PhantomUtilityCourse058.segment(corpus, cursor.closed)), "UTILITY_SEGMENT_GAP");
				accept(plan, cursor, read(path, PhantomUtilityCourse058.MAX_PROOF));
			}
		}
		return cursor;
	}

	private void verify(Plan plan) throws IOException
	{
		if (Files.exists(corpus.resolve("publication.tsv"), NOFOLLOW_LINKS))
		{
			final var generation = PhantomUtilityCourse058.verify(corpus, plan);
			System.out.printf("VERIFIED_058 terminal=%s index=%s rows=%d%n", generation.terminal(), generation.index(), generation.rows().size());
		}
		else
		{
			final var cursor = recover(plan);
			if (cursor.closed > 0) { PhantomUtilityCourse058.readLaunch(corpus, plan); }
			System.out.printf("VERIFIED_058_CHECKPOINT plan=%s closed=%d blocks=%d qualified=%d proof=%s%n",
				plan.pin(), cursor.closed, cursor.blocks, cursor.qualified, cursor.head);
		}
	}

	private void start(Plan plan) throws Exception
	{
		require(live == plan.live() && (!live || gamePid > 0 && sameGame()), "UTILITY_START_SCOPE");
		if (Files.exists(corpus.resolve("publication.tsv"), NOFOLLOW_LINKS)) { verify(plan); return; }
		final var signing = signingKey();
		final Path launchFile = corpus.resolve("launch.tsv");
		final Path segments = corpus.resolve("segments");
		if (Files.notExists(launchFile, NOFOLLOW_LINKS))
		{
			require(Files.notExists(segments, NOFOLLOW_LINKS), "UTILITY_MISSING_LAUNCH");
			final String launch = PhantomUtilityCourse058.launchLine(plan, Instant.now());
			final String signature = signature(signing, launch);
			PhantomUtilityCourse058.verifySignature(plan.signer(), launch, signature);
			atomicWrite(launchFile, launch + "signature\t" + signature, 512, false);
		}
		final var launch = PhantomUtilityCourse058.readLaunch(corpus, plan);
		final var generator = generator();
		require(plan.stock().equals(generator.gradedFingerprint()), "UTILITY_STOCK");
		if (Files.notExists(segments, NOFOLLOW_LINKS)) { Files.createDirectory(segments); }
		final var cursor = recover(plan);
		final Path terminalFile = corpus.resolve("terminal.tsv");
		String state = "COURSE_COMPLETE";
		try (var workers = new PhantomCombatTrainingWorkers(maximum))
		{
			while (cursor.closed < plan.cells().size() && Files.notExists(terminalFile, NOFOLLOW_LINKS))
			{
				final Instant now = Instant.now();
				if (!now.isBefore(launch.deadline())) { state = "COURSE_DEADLINE"; break; }
				if (Files.isRegularFile(tool.resolve("stop.request"), NOFOLLOW_LINKS)
					&& read(tool.resolve("stop.request"), 64).strip().equals(Long.toString(PID)))
				{ status(plan, cursor, launch, "PAUSED_STOP"); return; }
				if (live && !sameGame()) { status(plan, cursor, launch, "PAUSED_GS_IDENTITY"); return; }
				if (!now.isBefore(nextSample))
				{
					sample(now);
					status(plan, cursor, launch, health.equals("HEALTHY") ? "RUNNING" : "WAITING_HEALTH");
				}
				if (observedStorage + addedBytes + INDEX_RESERVE + PhantomUtilityCourse058.MAX_PROOF > PhantomUtilityCourse058.MAX_BYTES
					|| Files.getFileStore(corpus).getUsableSpace() < INDEX_RESERVE)
				{ state = "COURSE_DISK_LIMIT"; break; }
				if (!health.equals("HEALTHY")) { TimeUnit.SECONDS.sleep(1); continue; }
				final Cell cell = plan.cells().get(cursor.closed);
				final var fixture = CombatTraining058Plan.capture(generator, recipe(cell));
				final String recaptured = fixture.key();
				require(recaptured.equals(cell.key()) && fixture.actions().stream().map(move -> new Opening(move.id(), move.rank(), move.kind()))
					.toList().equals(cell.actions()), "UTILITY_RECAPTURE_" + cursor.closed + "_" + cell.key() + "_" + recaptured);
				final Proof proof = train(fixture, workers, lanes, cell.key());
				if (!Instant.now().isBefore(launch.deadline())) { state = "COURSE_DEADLINE"; break; }
				final String body = PhantomUtilityCourse058.frame(plan, cursor.closed, cursor.head, proof.encode());
				final String text = body + "signature\t" + signature(signing, body);
				PhantomUtilityCourse058.readProof(corpus, plan, cursor.closed, cursor.head, text);
				atomicWrite(PhantomUtilityCourse058.segment(corpus, cursor.closed), text, PhantomUtilityCourse058.MAX_PROOF, false);
				addedBytes += text.length();
				accept(plan, cursor, text);
				status(plan, cursor, launch, "RUNNING");
			}
		}
		final String terminal = Files.exists(terminalFile, NOFOLLOW_LINKS) ? read(terminalFile, 1024)
			: PhantomUtilityCourse058.terminalLine(plan, launch, state, cursor.closed, cursor.blocks, cursor.head, Instant.now());
		put(terminalFile, terminal, 1024);
		final String index = line(PhantomUtilityCourse058.SCHEMA, plan.pin(), digest(terminal)) + cursor.rows;
		put(corpus.resolve("index.tsv"), index, PhantomUtilityCourse058.MAX_PLAN);
		final String declaration = PhantomUtilityCourse058.publicationLine(plan, launch, terminal, index, cursor.qualified);
		final String signed = signature(signing, declaration);
		PhantomUtilityCourse058.verifySignature(plan.signer(), declaration, signed);
		put(corpus.resolve("publication.sig"), signed, 128);
		put(corpus.resolve("publication.tsv"), declaration, 1024);
		PhantomUtilityCourse058.verify(corpus, plan);
		status(plan, cursor, launch, terminal.split("\t")[3]);
	}

	private PrivateKey signingKey() throws Exception
	{
		final byte[] bytes = Base64.getUrlDecoder().decode(read(tool.resolve("publication-signing.key"), 256).stripTrailing());
		try
		{
			return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(bytes));
		}
		finally { java.util.Arrays.fill(bytes, (byte) 0); }
	}

	private static String signature(PrivateKey key, String body) throws Exception
	{
		final var signer = Signature.getInstance("Ed25519");
		signer.initSign(key);
		signer.update(body.getBytes(StandardCharsets.UTF_8));
		return Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign()) + "\n";
	}

	private static void put(Path file, String expected, int limit) throws IOException
	{
		if (Files.notExists(file, NOFOLLOW_LINKS)) { atomicWrite(file, expected, limit, false); }
		else { require(expected.equals(read(file, limit)), "UTILITY_STABLE_PUBLISH"); }
	}

	private void accept(Plan plan, Cursor cursor, String text) throws IOException
	{
		final var proof = PhantomUtilityCourse058.readProof(corpus, plan, cursor.closed, cursor.head, text);
		final var cell = plan.cells().get(cursor.closed);
		cursor.head = digest(text);
		cursor.closed++;
		cursor.blocks += proof.blocks();
		require(cursor.blocks <= PhantomUtilityCourse058.MAX_BLOCKS, "UTILITY_BLOCK_LIMIT");
		switch (proof.outcome())
		{
			case "PREFERRED" -> cursor.preferred++;
			case "EQUIVALENT" -> cursor.equivalent++;
			case "BUDGET_INCONCLUSIVE" -> cursor.inconclusive++;
			default -> throw new IOException("UTILITY_OUTCOME");
		}
		final var opening = PhantomUtilityCourse058.qualified(cell, proof);
		if (opening != null)
		{
			cursor.qualified++;
			cursor.rows.append(PhantomUtilityCourse058.indexLine(cell, opening, cursor.head));
		}
	}

	static Proof train(Fixture fixture, PhantomCombatTrainingWorkers workers, int lanes, String key) throws IOException
	{
		final int[] ids = fixture.actions().stream().mapToInt(PhantomUtilityRollout058.Action::id).toArray();
		final long seed = Long.parseUnsignedLong(key.substring(0, 16), 16);
		final var rounds = new ArrayList<List<Arm>>();
		final var witnesses = new ByteArrayOutputStream();
		var decision = CombatTrainingRace.evaluate(rounds, ids, CombatTrainingRace.all(ids.length));
		while (decision.verdict().status() == Status.TODO || decision.verdict().status() == Status.RUNNING)
		{
			final int next = CombatTrainingRace.nextLook(rounds.size());
			for (var row : workers.compute(IntStream.range(rounds.size(), next).boxed().toList(), lanes, ordinal ->
				IntStream.range(0, ids.length).mapToObj(arm -> PhantomUtilityRollout058.simulate(fixture, arm, seed + ordinal)).toList()))
			{
				final var arms = new ArrayList<Arm>();
				for (int i = 0; i < ids.length; i++)
				{
					final var result = row.get(i);
					witnesses.write(result.witness().mask() | (result.first() == ids[i] ? PhantomUtilityRollout058.Witness.EXECUTED : 0));
					arms.add(new Arm(result.outcome(), result.first(), result.millis(), result.hp(), result.mp(), result.enemyHp(),
						result.items(), key));
				}
				rounds.add(arms);
			}
			decision = CombatTrainingRace.evaluate(rounds, ids, CombatTrainingRace.all(ids.length));
		}
		final var comparisons = new ByteArrayOutputStream();
		for (int a = 0; a < ids.length; a++)
		{
			for (int b = a + 1; b < ids.length; b++)
			{
				comparisons.writeBytes(CombatTrainingRace.pairedCounts(rounds, a, b, rounds.size(), ids).encode());
			}
		}
		return new Proof(rounds.size(), decision.verdict().status().name(), decision.verdict().preferred(),
			witnesses.toByteArray(), comparisons.toByteArray());
	}

	private boolean sameGame()
	{
		return ProcessHandle.of(gamePid).filter(ProcessHandle::isAlive).flatMap(process -> process.info().startInstant())
			.map(start -> start.toEpochMilli() == gameEpoch).orElse(false);
	}

	private void sample(Instant now) throws IOException
	{
		observedStorage = bytes(tool) + bytes(corpus);
		final var follow = corpus.resolveSibling(PhantomUtilityCourse058.DIRECTORY + "-follow");
		if (live && Files.exists(follow, NOFOLLOW_LINKS)) { observedStorage += bytes(follow); }
		addedBytes = 0;
		nextSample = now.plusSeconds(15);
		if (!live) { return; }
		final var measured = CombatTraining053Course.health(dist, gamePid, gameEpoch);
		health = measured.state();
		lanes = !health.equals("HEALTHY") || measured.cpu() > .82 || measured.gsCpu() > .78
			|| measured.heap() > 12_288L * 1024 * 1024 * .85 || measured.queue() > 8 ? 4
			: measured.cpu() < .72 && measured.gsCpu() < .65 && measured.heap() < 12_288L * 1024 * 1024 * .80
				&& measured.queue() <= 4 && measured.availableMemory() >= 1536L * 1024 * 1024 ? Math.min(maximum, lanes + 1) : lanes;
	}

	private static long bytes(Path root) throws IOException
	{
		long size = 0;
		try (var paths = Files.walk(plain(root)))
		{
			final var iterator = paths.iterator();
			while (iterator.hasNext())
			{
				final var path = iterator.next();
				require(path.equals(path.toRealPath()), "UTILITY_STORAGE_LINK");
				if (Files.isRegularFile(path, NOFOLLOW_LINKS)) { size = Math.addExact(size, Files.size(path)); }
				if (size >= PhantomUtilityCourse058.MAX_BYTES) { break; }
			}
		}
		return size;
	}

	private void status(Plan plan, Cursor cursor, PhantomUtilityCourse058.Launch launch, String state) throws IOException
	{
		final Instant now = Instant.now();
		final String proof = state.startsWith("COURSE_") ? digest(read(corpus.resolve("terminal.tsv"), 1024)) : cursor.head;
		atomicWrite(tool.resolve("course-status.properties"), "state=" + state + "\nplan=" + plan.pin() + "\npid=" + PID
			+ "\ngsPid=" + gamePid + "\nhealth=" + health + "\nlanes=" + lanes + "\nstartedUtc=" + launch.start()
			+ "\ndeadlineUtc=" + launch.deadline() + "\nupdatedUtc=" + now + "\nclosedCells=" + cursor.closed + "\nclosedBlocks="
			+ cursor.blocks + "\nqualified=" + cursor.qualified + "\nproof=" + proof + "\nPREFERRED=" + cursor.preferred
			+ "\nEQUIVALENT=" + cursor.equivalent + "\nBUDGET_INCONCLUSIVE=" + cursor.inconclusive + "\nremainingCells="
			+ (plan.cells().size() - cursor.closed) + "\nblockLimit=" + PhantomUtilityCourse058.MAX_BLOCKS + "\ndiskLimit="
			+ PhantomUtilityCourse058.MAX_BYTES + "\nsecondsSinceLaunch=" + Math.max(0, Duration.between(launch.start(), now).toSeconds()) + "\n", 8192, true);
	}

	private static Path plain(Path path) throws IOException
	{
		final Path value = path.toAbsolutePath().normalize();
		require(Files.isDirectory(value, NOFOLLOW_LINKS) && value.equals(value.toRealPath()), "UTILITY_PLAIN_DIRECTORY");
		return value;
	}
}
