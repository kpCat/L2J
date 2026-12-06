package org.l2jmobius.gameserver.phantoms.combat;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;
import java.util.jar.JarFile;

import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.ResourceBands;

/** Startup proof for one sealed stock/model/policy and one completed immutable 049 generation. */
public final class PhantomSimCompatibility052
{
	static final String PLAN = "aae279f39345879ab79b235ae9d3bfaffe590a8d39b4554fb8aad7dbbdeea914";
	static final String INPUT = "46e6d54f2d5c7597e93c3ee152e2e491afd61b84a920d832a41c073957ad491b";
	static final String ARTIFACT = "0983057ecbc40f3d750d7d14c87242f4b0d36f82dae0393adbc6244c67971bfe";
	static final String STOCK = "1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae";
	static final String GENERATION = "c22fe167d789d3487327562f6fc7d0886aa5a22c670e8a8becb6260c984b1676";
	static final String CUTOFF = "caffc9910146aac3035bf5f29a23666fb64f955f0b6d8bb9f688b4612b055d85";
	static final String TERMINAL = "46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd";
	static final Instant START = Instant.parse("2026-12-04T21:22:51.992Z");
	static final String REVIEW_PROPERTY = "phantom.combat.sim.reviewedCompatibility";
	// Exact witness of the fixed no-shot replays against the sealed 049 core. See PhantomSimCompatibility054Checks.
	static final String LEGACY_PARITY = "a3338c5b17ba53c8f3807ee8cf251f6cb03198bedf1e0bd4eb76a2ea7917f15f";
	static final String SHOT_PLAN = "d71f6dac6cfcc37111e48fd46d68c3f81b2fffd41b264eacc051b2872bd349c2";
	private static final String SHOT_SOURCE = "65e1635ee4ebb71ef683c72557f5c73c7af41361";
	private static final String SHOT_COVERAGE = "62d7caa57c212a25e4f653b40b66a70adab4a5487199dfa90c90afb81f9cef15";
	private static final String SHOT_INPUT = "464ae7fb32cf4f054c0f628481efa9bf1cbaaddd3c3322669702c54e002be58b";
	private static final String SHOT_ARTIFACT = "e94e07e199dee0fa6daff0d3349a57dc92978f0429934e36e05c80577598088d";
	private static final String SHOT_MODEL = "solo-scalar-paid/053/1";
	private static final String SHOT_POLICY = "fixed-solo-paid-4-stock-charges/053/1";
	private static final String SHOT_LAUNCH = "ba2110b1f29959210da77847bd52dcd17dc4394538393145e34b50ee96236758";
	private static final Instant SHOT_START = Instant.parse("2026-12-05T19:25:24.676Z");
	private static final String REVIEW_SCHEMA = "combat-sim-reviewed/054/1";
	private static final String LEGACY_REVIEW_PREFIX = String.join("\t", "049", GENERATION, PLAN, INPUT, ARTIFACT, STOCK,
		CUTOFF, TERMINAL, START.toString()) + '\t';
	static final String SHOT_REVIEW_PREFIX = String.join("\t", "053", SHOT_SOURCE, SHOT_PLAN, SHOT_COVERAGE,
		SHOT_INPUT, SHOT_ARTIFACT, STOCK, SHOT_MODEL, SHOT_POLICY, SHOT_LAUNCH) + '\t';
	private static final String REVIEWED_RUNTIME = "611eaec74473f9d2166c11663506227128ce6b3ed5cca4f11720bfd2a9d5618e";
	private static final String REVIEWED_GAME_CODE = "cb0bd1f8ea969c1af68c7e06d871d92709906c71093235a6de4b9e9be8e5cb4d";
	private static final String COURSE_CORE = "4301d4bbfb8ccc27567db17904471eda21dd4f1234be28799a10fd1f48707a63";
	private static final String COURSE_CAPTURE = "990c3baca33eb15a83f3e4b2b74056a6d65dade0cb60e1835a5c6e096566d030";
	private static final String COMBAT = "org.l2jmobius.gameserver.phantoms.combat.";
	private static final String BACKGROUND = "org.l2jmobius.gameserver.phantoms.background.";
	private static final List<String> IDENTICAL_MODELS = List.of(COMBAT + "PhantomCombatScalarTraining",
		COMBAT + "PhantomCombatScenarioGenerator", COMBAT + "PhantomNativeCombatCapability", COMBAT + "PhantomCombatContextCatalog",
		COMBAT + "PhantomCombatStockLoadout", COMBAT + "PhantomTacticalCombat", BACKGROUND + "PhantomBackgroundModel",
		BACKGROUND + "L2jPhantomBackgroundAuthority", "org.l2jmobius.gameserver.model.stats.Formulas");
	private static final List<String> REVIEWED_MODELS = List.of(COMBAT + "PhantomSimTactics", COMBAT + "PhantomCombatMatchedProjection",
		COMBAT + "PhantomTacticalDecision", COMBAT + "PhantomCombatExperience", "org.l2jmobius.gameserver.model.actor.Player",
		"org.l2jmobius.gameserver.model.actor.Creature", "org.l2jmobius.gameserver.model.skill.Skill");
	// These two families need the reviewed no-shot replay. The other historical families must still match byte for byte.
	private static final List<String> UNCHANGED_MODELS = IDENTICAL_MODELS.stream()
		.filter(name -> !name.equals(COMBAT + "PhantomCombatScalarTraining") && !name.equals("org.l2jmobius.gameserver.model.stats.Formulas"))
		.toList();
	// Versioned reviews also attest the stock-loadout extension through the historical no-shot replay.
	private static final List<String> PUBLISHED_UNCHANGED_MODELS = UNCHANGED_MODELS.stream()
		.filter(name -> !name.equals(COMBAT + "PhantomCombatStockLoadout"))
		.toList();
	private static final List<String> SHOT_RUNTIME = List.of(COMBAT + "PhantomPaidCombatProjection", COMBAT + "PhantomShotSimIndex",
		COMBAT + "PhantomNativeShotContext");
	private static final List<String> STOCK_TREES = List.of("data/stats", "data/xsd", "data/scripts", "data/zones", "data/instances",
		"data/phantoms/progression");
	private static final ReentrantReadWriteLock RELOAD = new ReentrantReadWriteLock();
	private static final Object REVIEW_CLOSURE = new Object();
	private static volatile boolean _reloaded;
	private static VerifiedStock _verifiedStock;
	private static VerifiedReview _verifiedReview;

	record ShotReview(String terminal, String publication, String index) { }
	record Review(String jar, String code, String oldModel, String newModel, String parity, ShotReview shot,
		PhantomReserveCompatibility057.Review reserve, Map<String, PhantomPublishedModelCompatibility.Entry> models)
	{
		Review { models = Map.copyOf(models); }
	}
	private record VerifiedStock(Path game, Path tools) { }
	private record VerifiedReview(Path game, String pin, Review review) { }

	private final Path _game;
	private final Path _tools;
	private final Path _course;
	private final Path _loadedGame;
	private final Path _workingGame;
	private String _state = "WAITING";

	PhantomSimCompatibility052(Path game, Path tools, Path course, Path loadedGame, Path workingGame)
	{
		_game = game;
		_tools = tools;
		_course = course;
		_loadedGame = loadedGame;
		_workingGame = workingGame;
	}

	/** An authorized in-process reload requires a new verified boot before SIM can be reused. */
	public static void invalidateForReload()
	{
		final var lock = RELOAD.writeLock();
		lock.lock();
		try { _reloaded = true; }
		finally { lock.unlock(); }
	}

	static boolean current() { return !_reloaded; }
	String state() { return _reloaded ? "RELOAD_REQUIRES_VERIFIED_BOOT" : _state; }

	static boolean dispatch(BooleanSupplier use, boolean skipped)
	{
		final var lock = RELOAD.readLock();
		if (!lock.tryLock()) { return skipped; }
		try { return current() ? use.getAsBoolean() : skipped; }
		finally { lock.unlock(); }
	}

	MatchedSnapshot attest(String sha, MatchedSnapshot snapshot) throws IOException
	{
		try
		{
			_state = "GENERATION_MISMATCH";
			require(current() && GENERATION.equals(sha) && snapshot.version() == 3 && PLAN.equals(snapshot.plan())
				&& INPUT.equals(snapshot.input()) && ARTIFACT.equals(snapshot.artifact()) && STOCK.equals(snapshot.stock())
				&& CUTOFF.equals(snapshot.legacyCutoff()) && TERMINAL.equals(snapshot.checkpoint()) && START.equals(snapshot.started())
				&& snapshot.committedBlocks() == 527_504 && snapshot.rows().size() == 423);
			_state = "STOCK_MISMATCH";
			verifyStockForReview();
			_state = "MODEL_OR_POLICY_MISMATCH";
			verifyModel();
			_state = "COURSE_LEDGER_MISMATCH";
			final var refused = verifyCourse(snapshot);
			require(current());
			_state = "VERIFIED_STOCK_MODEL_POLICY_052";
			return snapshot.attested(refused);
		}
		catch (RuntimeException error) { throw new IOException(state(), error); }
	}

	/** Startup attestation for the separately approved, closed 053 generation. No course scan or disk reads in dispatch. */
	static void attest053(Path game, Path loadedGame, Path workingGame, String indexSha, String terminalProof,
		String sourcePublicationSha, String launchSha) throws IOException
	{
		String stage = "SHOT_GENERATION_MISMATCH";
		try
		{
			final Path dist = game.getParent();
			require(current() && dist != null && SHOT_LAUNCH.equals(launchSha) && !Instant.now().isBefore(SHOT_START));
			final Path learned = dist.resolve("learned");
			final var verification = new PhantomSimCompatibility052(game, dist.resolve("tools/combat-training"),
				learned.resolve("combat-training/adaptive-049-course"), loadedGame, workingGame);
			stage = "SHOT_MODEL_OR_POLICY_MISMATCH";
			final var shot = verification.verifyReviewed(System.getProperty(REVIEW_PROPERTY)).shot();
			stage = "SHOT_GENERATION_MISMATCH";
			require(shot != null && shot.index().equals(indexSha) && shot.terminal().equals(terminalProof)
				&& shot.publication().equals(sourcePublicationSha));
			stage = "SHOT_STOCK_MISMATCH";
			verification.verifyStockForReview();
			stage = "SHOT_SOURCE_MISMATCH";
			verifyShotSource(dist.resolve("tools/combat-training-053"), learned.resolve("combat-training-053"), shot);
			stage = "RELOAD_REQUIRES_VERIFIED_BOOT";
			require(current());
		}
		catch (IOException | RuntimeException invalid) { throw new IOException(stage, invalid); }
	}

	static Review reviewForPublishedModels(Path dist) throws IOException
	{
		final var verification = forPublishedModels(dist);
		try
		{
			final var review = verification.verifyReviewed(System.getProperty(REVIEW_PROPERTY));
			verification.verifyStockForReview();
			return review;
		}
		catch (IOException | RuntimeException refused) { throw new IOException("RESERVE_COURSE_REVIEW", refused); }
	}

	static void verifyStockForPublishedModel(Path dist) throws IOException
	{
		forPublishedModels(dist).verifyStockForReview();
	}

	private static PhantomSimCompatibility052 forPublishedModels(Path dist)
	{
		return new PhantomSimCompatibility052(dist.resolve("game"), dist.resolve("tools/combat-training"),
			dist.resolve("learned/combat-training/adaptive-049-course"), ServerConfig.DATAPACK_ROOT.toPath(), Path.of("."));
	}

	private void verifyStockForReview() throws IOException
	{
		if (System.getProperty(REVIEW_PROPERTY) == null)
		{
			verifyStock();
			return;
		}
		verifyStockPaths();
		final var stock = new VerifiedStock(_game, _tools);
		synchronized (REVIEW_CLOSURE)
		{
			if (stock.equals(_verifiedStock)) { return; }
			verifyStock();
			_verifiedStock = stock;
		}
	}

	private void verifyStockPaths() throws IOException
	{
		// XML loaders use the configured datapack, while stock configuration loads relative to the GS working directory.
		require(_game.equals(_game.toRealPath()) && _game.equals(_loadedGame.toRealPath()) && _game.equals(_workingGame.toRealPath()));
	}

	void verifyStock() throws IOException
	{
		verifyStockPaths();
		final byte[] bytes = read(_tools.resolve("inputs.tsv"), 2_097_152);
		require(INPUT.equals(digest(bytes)));
		final var expected = new HashSet<String>();
		final var aggregate = new StringBuilder();
		for (String line : new String(bytes, StandardCharsets.UTF_8).lines().toList())
		{
			final String[] row = line.split("\t", -1);
			require(row.length == 3 && row[2].matches("[a-f0-9]{64}"));
			if (!row[0].equals("stock")) { continue; }
			final Path file = _game.resolve(row[1]).normalize();
			require(file.startsWith(_game) && expected.add(row[1]) && row[2].equals(digest(file, 32 * 1024 * 1024)));
			aggregate.append(line).append('\n');
		}
		require(expected.size() == 2694 && STOCK.equals(digest(aggregate.toString().getBytes(StandardCharsets.UTF_8))));
		for (String tree : STOCK_TREES)
		{
			final Path root = _game.resolve(tree);
			require(root.equals(root.toRealPath()));
			try (var stream = Files.walk(root))
			{
				int entries = 0;
				for (var iterator = stream.iterator(); iterator.hasNext();)
				{
					final Path path = iterator.next();
					final var kind = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
					// The sealed scripts tree already has 19k directories and files, including HTML outside the hash list.
					require(++entries <= 32_768 && (kind.isRegularFile() || kind.isDirectory())
						&& (!kind.isDirectory() || path.equals(path.toRealPath())));
					final String name = path.getFileName().toString();
					if (kind.isRegularFile()
						&& (name.endsWith(".xml") || name.endsWith(".xsd") || name.endsWith(".java")))
					{ require(expected.contains(_game.relativize(path).toString().replace('\\', '/'))); }
				}
			}
		}
	}

	private void verifyModel() throws IOException
	{
		final String pin = System.getProperty(REVIEW_PROPERTY);
		if (pin != null)
		{
			verifyReviewed(pin);
			return;
		}
		final Path historical = historicalCore();
		final Path loaded = loadedJar(PhantomSimCompatibility052.class);
		verifyLoadedModels(loaded, IDENTICAL_MODELS);
		verifyLoadedModels(loaded, REVIEWED_MODELS);
		require(courseModelFingerprint(historical).equals(courseModelFingerprint(loaded))
			&& REVIEWED_RUNTIME.equals(classFingerprint(loaded, REVIEWED_MODELS))
			&& REVIEWED_GAME_CODE.equals(gameCodeFingerprint(loaded)));
	}

	private Path historicalCore() throws IOException
	{
		final Path generation = _tools.resolve("generations").resolve(ARTIFACT);
		require(ARTIFACT.equals(digest(generation.resolve("artifacts.tsv"), 16_384)));
		final Path historical = generation.resolve("TrainerCore.jar");
		require(COURSE_CORE.equals(digest(historical, 32 * 1024 * 1024))
			&& COURSE_CAPTURE.equals(digest(generation.resolve("PhantomCombatTrainer.jar"), 32 * 1024 * 1024)));
		return historical;
	}

	static void verifyLoadedModels(Path loaded, List<String> names) throws IOException
	{
		for (String name : names)
		{
			try { require(loaded.equals(loadedJar(Class.forName(name, false, PhantomSimCompatibility052.class.getClassLoader())))); }
			catch (ClassNotFoundException missing) { throw new IOException("Missing SIM runtime class", missing); }
		}
	}

	static void verifyLoadedFamilies(Path loaded, List<String> names) throws IOException
	{
		final var closure = new ArrayList<String>();
		try (var jar = new JarFile(loaded.toFile()))
		{
			require(jar.size() <= 12_000);
			for (String name : names)
			{
				final String stem = name.replace('.', '/');
				require(jar.getJarEntry(stem + ".class") != null);
				jar.stream().map(java.util.jar.JarEntry::getName)
					.filter(key -> key.equals(stem + ".class") || key.startsWith(stem + "$") && key.endsWith(".class"))
					.map(key -> key.substring(0, key.length() - ".class".length()).replace('/', '.')).forEach(closure::add);
			}
		}
		try { verifyLoadedModels(loaded, closure); }
		catch (LinkageError invalid) { throw new IOException("Invalid SIM runtime class", invalid); }
	}

	private Review verifyReviewed(String pin) throws IOException
	{
		require(current() && hash(pin) && _tools.equals(_game.getParent().resolve("tools/combat-training")));
		verifyStockPaths();
		synchronized (REVIEW_CLOSURE)
		{
			if (_verifiedReview != null && _game.equals(_verifiedReview.game()) && pin.equals(_verifiedReview.pin()))
			{ return _verifiedReview.review(); }
			final Path reviewPath = _game.getParent().resolve("learned/combat-training-054/reviewed-" + pin + ".tsv");
			final var review = verifyReviewFile(reviewPath, pin);
			_verifiedReview = new VerifiedReview(_game, pin, review);
			return review;
		}
	}

	/** The same review validation is used for a staged preflight and for a pinned live boot. */
	Review verifyReviewFile(Path reviewPath, String pin) throws IOException
	{
		require(current() && hash(pin));
		verifyStockPaths();
		final byte[] bytes = read(reviewPath, 32 * 1024);
		require(pin.equals(digest(bytes)));
		final String text = new String(bytes, StandardCharsets.UTF_8);
		require(bytes.length <= 4096 || text.startsWith(PhantomPublishedModelCompatibility.SCHEMA + '\n'));
		final var review = parseReview(text);
		final Path historical = historicalCore();
		final Path loaded = loadedJar(PhantomSimCompatibility052.class);
		verifyLoadedModels(loaded, IDENTICAL_MODELS);
		verifyLoadedModels(loaded, REVIEWED_MODELS);
		if (review.shot() != null) { verifyLoadedModels(loaded, SHOT_RUNTIME); }
		final var unchanged = review.models().isEmpty() ? UNCHANGED_MODELS : PUBLISHED_UNCHANGED_MODELS;
		require(review.jar().equals(fileFingerprint(loaded)) && review.code().equals(gameCodeFingerprint(loaded))
			&& review.oldModel().equals(courseModelFingerprint(historical)) && review.newModel().equals(courseModelFingerprint(loaded))
			&& classFingerprint(historical, unchanged).equals(classFingerprint(loaded, unchanged)) && current());
		return review;
	}

	static Review parseReview(String text) throws IOException
	{
		final String[] lines = text.split("\n", -1);
		final boolean versioned = PhantomPublishedModelCompatibility.SCHEMA.equals(lines[0]);
		require(lines[lines.length - 1].isEmpty() && (versioned ? lines.length >= 9 && lines.length <= 40
			: lines.length >= 7 && lines.length <= 9 && REVIEW_SCHEMA.equals(lines[0])));
		final String jar = pin(lines[1], "jar\t"), code = pin(lines[2], "code\t");
		final String historic = pin(lines[3], "oldModel\t"), current = pin(lines[4], "newModel\t");
		final String parity = pin(lines[5], LEGACY_REVIEW_PREFIX);
		require(LEGACY_PARITY.equals(parity));
		ShotReview shot = null;
		if (lines.length >= 8)
		{
			require(lines[6].startsWith(SHOT_REVIEW_PREFIX));
			final var pins = lines[6].substring(SHOT_REVIEW_PREFIX.length()).split("\t", -1);
			require(pins.length == 3 && hash(pins[0]) && hash(pins[1]) && hash(pins[2]));
			shot = new ShotReview(pins[0], pins[1], pins[2]);
		}
		final var reserve = !versioned && lines.length == 9 ? PhantomReserveCompatibility057.parseReview(lines[7]) : null;
		final var models = new TreeMap<String, PhantomPublishedModelCompatibility.Entry>();
		if (versioned)
		{
			for (int i = 7; i < lines.length - 1; i++)
			{
				final var entry = PhantomPublishedModelCompatibility.parse(lines[i]);
				require(models.isEmpty() || models.lastKey().compareTo(entry.id()) < 0);
				models.put(entry.id(), entry);
			}
		}
		return new Review(jar, code, historic, current, parity, shot, reserve, models);
	}

	private static String pin(String line, String prefix) throws IOException
	{
		require(line.startsWith(prefix));
		final String pin = line.substring(prefix.length());
		require(hash(pin));
		return pin;
	}

	private static boolean hash(String value) { return value != null && value.matches("[a-f0-9]{64}"); }

	private static void verifyShotSource(Path tools, Path corpus, ShotReview shot) throws IOException
	{
		final byte[] artifacts = read(tools.resolve("artifacts.tsv"), 16_384);
		require(SHOT_ARTIFACT.equals(digest(artifacts)));
		final var jarPins = new String(artifacts, StandardCharsets.UTF_8).lines().toList();
		require(jarPins.getFirst().equals("combat-training-artifacts/053/1\t" + SHOT_SOURCE));
		for (String row : jarPins.subList(1, jarPins.size()))
		{
			final String[] fields = row.split("\t", -1);
			require(fields.length == 2 && fields[0].matches("[a-zA-Z0-9_.-]+\\.jar")
				&& fields[1].equals(fileFingerprint(tools.resolve("runner").resolve(fields[0]))));
		}
		require(SHOT_LAUNCH.equals(digest(corpus.resolve("launch.tsv"), 4096))
			&& SHOT_PLAN.equals(digest(corpus.resolve("plan.tsv"), 12 * 1024 * 1024))
			&& SHOT_COVERAGE.equals(digest(corpus.resolve("coverage-catalog.tsv"), 12 * 1024 * 1024))
			&& shot.terminal().equals(digest(corpus.resolve("terminal.tsv"), 1024)));
		final byte[] publication = read(corpus.resolve("publication-" + shot.terminal() + ".tsv"), 4 * 1024 * 1024);
		require(shot.publication().equals(digest(publication)));
		final String[] header = new String(publication, StandardCharsets.UTF_8).lines().findFirst().orElseThrow().split("\t", -1);
		require(header.length == 14 && List.of(header).subList(0, 12).equals(List.of("combat-sim-shot-publication/053/1", "SIMULATED",
			SHOT_MODEL, SHOT_POLICY, SHOT_SOURCE, STOCK, SHOT_ARTIFACT, SHOT_INPUT, SHOT_PLAN, SHOT_COVERAGE, SHOT_LAUNCH, shot.terminal()))
			&& Set.of("COURSE_COMPLETE", "COURSE_DEADLINE", "COURSE_DISK_CAP", "COURSE_BLOCK_CAP").contains(header[12]));
		final Instant published = Instant.parse(header[13]);
		require(!published.isBefore(SHOT_START) && !published.isAfter(Instant.now()));
	}

	static String reviewedFingerprint(Path jar) throws IOException { return classFingerprint(jar, REVIEWED_MODELS); }
	static String courseModelFingerprint(Path jar) throws IOException { return classFingerprint(jar, IDENTICAL_MODELS); }
	static String fileFingerprint(Path jar) throws IOException { return digest(jar, 32 * 1024 * 1024); }

	/** Include transitive runtime classes even when they fall outside the historic scalar family list. */
	static String gameCodeFingerprint(Path path) throws IOException
	{
		final String verifier = PhantomSimCompatibility052.class.getName().replace('.', '/') + ".class";
		final var classes = new TreeMap<String, String>();
		try (var jar = new JarFile(path.toFile()))
		{
			require(jar.size() <= 12_000);
			final var entries = jar.entries();
			while (entries.hasMoreElements())
			{
				final var entry = entries.nextElement();
				// The verifier contains the expected digest itself. Other class bytes, including nested classes, are bound.
				if (entry.getName().endsWith(".class") && !entry.getName().equals(verifier))
				{ addClass(classes, jar, entry); }
			}
		}
		return digestClasses(classes);
	}

	static Path loadedJar(Class<?> type) throws IOException
	{
		return codeSource(type).toRealPath();
	}

	static Path strictLoadedJar(Class<?> type) throws IOException
	{
		final Path jar = codeSource(type);
		require(jar.equals(jar.toRealPath()));
		return jar;
	}

	private static Path codeSource(Class<?> type) throws IOException
	{
		final var source = type.getProtectionDomain().getCodeSource();
		require(source != null);
		try { return Path.of(source.getLocation().toURI()); }
		catch (java.net.URISyntaxException | IllegalArgumentException error) { throw new IOException("Invalid SIM code source", error); }
	}

	static String classFingerprint(Path path, List<String> names) throws IOException
	{
		final var classes = new TreeMap<String, String>();
		try (var jar = new JarFile(path.toFile()))
		{
			require(jar.size() <= 12_000);
			for (String name : names)
			{
				final String stem = name.replace('.', '/');
				require(jar.getJarEntry(stem + ".class") != null);
				var entries = jar.entries();
				while (entries.hasMoreElements())
				{
					final var entry = entries.nextElement();
					final String key = entry.getName();
					if (!key.equals(stem + ".class") && !(key.startsWith(stem + "$") && key.endsWith(".class"))) { continue; }
					addClass(classes, jar, entry);
				}
			}
		}
		return digestClasses(classes);
	}

	private static void addClass(TreeMap<String, String> classes, JarFile jar, java.util.jar.JarEntry entry) throws IOException
	{
		try (var input = jar.getInputStream(entry))
		{
			final byte[] bytes = input.readNBytes(1_048_577);
			require(bytes.length > 0 && bytes.length <= 1_048_576 && classes.putIfAbsent(entry.getName(), digest(bytes)) == null);
		}
	}

	private static String digestClasses(TreeMap<String, String> classes)
	{
		final var manifest = new StringBuilder();
		classes.forEach((name, sha) -> manifest.append(name).append('\t').append(sha).append('\n'));
		return digest(manifest.toString().getBytes(StandardCharsets.UTF_8));
	}

	private Set<MatchedSnapshot.Key> verifyCourse(MatchedSnapshot snapshot) throws IOException
	{
		require(PLAN.equals(digest(_course.resolve("course.tsv"), 524_288)));
		final Path segments = _course.resolve("segments");
		require(segments.equals(segments.toRealPath()) && Files.notExists(_course.resolve("frontier.tsv"), LinkOption.NOFOLLOW_LINKS));
		try (var paths = Files.list(segments)) { require(paths.limit(4156).count() == 4155); }
		final var candidates = snapshot.distanceCandidates();
		final var refused = new HashSet<MatchedSnapshot.Key>();
		final var witnessed = new HashSet<MatchedSnapshot.Key>();
		String previous = PLAN;
		for (int i = 0; i < 4155; i++)
		{
			final Path segment = segments.resolve(String.format(java.util.Locale.ROOT, "%05d.tsv", i));
			final byte[] bytes = read(segment, 32768);
			final String body = new String(bytes, StandardCharsets.UTF_8);
			final String prefix = coursePrefix(i, previous) + "\n";
			require(body.startsWith(prefix) && body.length() > prefix.length());
			previous = digest(bytes);
			checkSegment(body.substring(prefix.length()), candidates, refused, witnessed);
		}
		final byte[] terminal = read(_course.resolve("terminal.tsv"), 1024);
		require(TERMINAL.equals(digest(terminal))
			&& new String(terminal, StandardCharsets.UTF_8).startsWith(coursePrefix(4155, previous) + "\t-\tCOURSE_COMPLETE\n"));
		for (var key : candidates.keySet()) { if (!witnessed.contains(key)) { refused.add(key); } }
		return Set.copyOf(refused);
	}

	private static String coursePrefix(int index, String previous)
	{
		return "combat-trainer/course-ledger/049/1\t" + PLAN + "\t" + index + "\t" + previous;
	}

	private static void checkSegment(String body, java.util.Map<MatchedSnapshot.Key, PhantomSimTactics.Matched> candidates,
		Set<MatchedSnapshot.Key> refused, Set<MatchedSnapshot.Key> witnessed) throws IOException
	{
		final List<String> lines = body.lines().toList();
		final String[] header = lines.getFirst().split("\t", -1);
		require(header.length == 4);
		if (!header[1].equals("GRADED") || header[2].equals("true")) { return; }
		try (var input = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(header[3]))))
		{
			final var scene = PhantomSimTactics.readScene(input);
			final var normalized = MatchedSnapshot.melee(scene);
			if (normalized == null) { return; }
			final int count = input.readUnsignedByte();
			require(count > 0 && count <= 64);
			final var actions = new ArrayList<Skill>(count);
			for (int i = 0; i < count; i++) { actions.add(PhantomSimTactics.readSkill(input)); }
			require(input.read() == -1);
			MatchedSnapshot.Key key = null;
			String[] verdict = null;
			for (String line : lines.subList(1, lines.size()))
			{
				final String[] fields = line.split("\t", -1);
				if (fields[0].equals("C") || fields[0].equals("sha256"))
				{
					final var preference = key == null ? null : candidates.get(key);
					if (preference != null)
					{
						if (verdict == null || !verdict[3].equals("PREFERRED") || !preference.actions().equals(actions)
							|| preference.preferred() != Integer.parseInt(verdict[4])) { refused.add(key); }
						else if (scene.equals(preference.scene())) { witnessed.add(key); }
					}
					key = fields[0].equals("C") ? new MatchedSnapshot.Key(normalized,
						new ResourceBands(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]))) : null;
					verdict = null;
				}
				else if (fields[0].equals("L")) { verdict = fields; }
			}
		}
	}

	private static byte[] read(Path path, int limit) throws IOException
	{
		require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && path.equals(path.toRealPath()) && Files.size(path) <= limit);
		try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS))
		{
			final byte[] bytes = stream.readNBytes(limit + 1);
			require(bytes.length <= limit);
			return bytes;
		}
	}

	private static String digest(Path path, int limit) throws IOException { return digest(read(path, limit)); }

	private static String digest(byte[] bytes)
	{
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
		catch (NoSuchAlgorithmException missing) { throw new AssertionError(missing); }
	}

	private static void require(boolean verified) throws IOException
	{
		if (!verified) { throw new IOException("SIM 052 evidence mismatch"); }
	}
}
