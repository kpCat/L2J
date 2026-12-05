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
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;
import java.util.jar.JarFile;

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
	private static final List<String> STOCK_TREES = List.of("data/stats", "data/xsd", "data/scripts", "data/zones", "data/instances",
		"data/phantoms/progression");
	private static final ReentrantReadWriteLock RELOAD = new ReentrantReadWriteLock();
	private static volatile boolean _reloaded;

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
			verifyStock();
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

	void verifyStock() throws IOException
	{
		// XML loaders use the configured datapack, while stock configuration loads relative to the GS working directory.
		require(_game.equals(_game.toRealPath()) && _game.equals(_loadedGame.toRealPath()) && _game.equals(_workingGame.toRealPath()));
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
		final Path generation = _tools.resolve("generations").resolve(ARTIFACT);
		require(ARTIFACT.equals(digest(generation.resolve("artifacts.tsv"), 16_384)));
		final Path historical = generation.resolve("TrainerCore.jar");
		require(COURSE_CORE.equals(digest(historical, 32 * 1024 * 1024))
			&& COURSE_CAPTURE.equals(digest(generation.resolve("PhantomCombatTrainer.jar"), 32 * 1024 * 1024)));
		final Path loaded = loadedJar(PhantomSimCompatibility052.class);
		for (String name : java.util.stream.Stream.concat(IDENTICAL_MODELS.stream(), REVIEWED_MODELS.stream()).toList())
		{
			try { require(loaded.equals(loadedJar(Class.forName(name, false, getClass().getClassLoader())))); }
			catch (ClassNotFoundException missing) { throw new IOException("Missing SIM runtime class", missing); }
		}
		require(classFingerprint(historical, IDENTICAL_MODELS).equals(classFingerprint(loaded, IDENTICAL_MODELS))
			&& REVIEWED_RUNTIME.equals(classFingerprint(loaded, REVIEWED_MODELS))
			&& REVIEWED_GAME_CODE.equals(gameCodeFingerprint(loaded)));
	}

	static String reviewedFingerprint(Path jar) throws IOException { return classFingerprint(jar, REVIEWED_MODELS); }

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

	private static Path loadedJar(Class<?> type) throws IOException
	{
		try { return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath(); }
		catch (java.net.URISyntaxException error) { throw new IOException("Invalid SIM code source", error); }
	}

	private static String classFingerprint(Path path, List<String> names) throws IOException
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
