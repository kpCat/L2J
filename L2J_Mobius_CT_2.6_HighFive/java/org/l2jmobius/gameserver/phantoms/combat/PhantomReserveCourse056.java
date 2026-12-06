package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Header;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Row;

/** Immutable 056 plan, contiguous closed-cell proofs, and a separately versioned reserve index. */
final class PhantomReserveCourse056
{
	static final String DIRECTORY = "combat-training-056", DIRECT_DIRECTORY = "combat-training-057";
	static final String PLAN = "plan.tsv", LAUNCH = "launch.tsv", TERMINAL = "terminal.tsv", PUBLICATION = "publication.tsv";
	static final String PLAN_VERSION = "combat-reserve-plan/056/1";
	static final String LAUNCH_VERSION = "combat-reserve-launch/056/1";
	static final String PUBLICATION_VERSION = "combat-reserve-publication/056/1";
	static final String DIRECT_LAUNCH_VERSION = "combat-direct-launch/057/1";
	static final String DIRECT_MODEL = "solo-direct-ranged-magic-reserve/057/1";
	static final String DIRECT_POLICY = "stock-direct-native-reserve/057/1";
	private static final String DIRECT_PLAN_VERSION = "combat-direct-plan/057/1";
	private static final String DIRECT_PUBLICATION_VERSION = "combat-direct-publication/057/1";
	static final String LEGACY_PUBLICATION = "03d0d5b5e9f75fadaa13d2876b45aa16a83859c6833b941fdb4033b150e6496d";
	static final String LEGACY_TERMINAL = "b5870f9f9970bd231b56937554ad86025c11d43ce481d0b728709622a2c9185b";
	static final String RESERVE_PROOF = "127e0dd59bafc8aad0aeadc9c07f6d858bbd2f7015f3666e5cd05615e86620dc";
	static final String RESERVE_INDEX = "3d58e1cc3e7fe50dec0eac4e2679a6923be31c01c44dfd8ffe084868a085d967";
	static final int MIB = 1024 * 1024;
	static final int MAX_CELLS = 120_000, BLOCK_LIMIT = 8_000_000, DISK_LIMIT = 256 * MIB;
	static final int DIRECT_MAX_CELLS = 65_536, DIRECT_BLOCK_LIMIT = 4_194_304, DIRECT_DISK_LIMIT = 128 * MIB;
	static final int MAX_PLAN = 32 * MIB, MAX_PROOF = 64 * MIB, MAX_SEGMENT = 32 * 1024;
	static final int SEGMENT_CELLS = 16, PUBLICATION_RESERVE = 33 * MIB;
	static final Duration DURATION = Duration.ofHours(36), START_WINDOW = Duration.ofHours(2);
	static final Duration DIRECT_DURATION = Duration.ofHours(24);
	private static final List<String> RESERVE_PHASES = List.of("DEMAND", "BREADTH", "VARIATION");
	private static final List<String> DIRECT_PHASES = List.of("GAP_DEMAND", "GAP_BREADTH", "DEMAND", "BREADTH", "VARIATION");
	private static final List<String> DIRECT_JARS = List.of("HikariCP-7.0.2.jar", "PhantomCombatTrainer.jar", "TrainerCore.jar",
		"slf4j-api-2.0.17.jar", "slf4j-simple-2.0.17.jar");
	private static final String LEDGER = "combat-trainer/course-ledger/049/1";
	private static final Pattern SHA = Pattern.compile("[a-f0-9]{64}");
	private static final Pattern LOOK = Pattern.compile("(8|16|32|64):[a-f0-9]{64}:\\{([0-9, ]*)},");

	record Cell(String phase, int legacyOrdinal, String capture, String frame, boolean prepares, String physical,
		String magic, Key key, List<Skill> actions, String context)
	{
		Cell { actions = List.copyOf(actions); }

		Cell(String phase, int legacyOrdinal, String capture, String frame, boolean prepares, String physical,
			String magic, Key key, List<Skill> actions)
		{
			this(phase, legacyOrdinal, capture, frame, prepares, physical, magic, key, actions, null);
		}
	}

	record Plan(String sha, String source, String artifact, String demand, String coverage, Instant approvedFrom,
		boolean live, List<Cell> cells, boolean direct, String historicalPublication)
	{
		Plan(String sha, String source, String artifact, String demand, String coverage, Instant approvedFrom,
			boolean live, List<Cell> cells)
		{
			this(sha, source, artifact, demand, coverage, approvedFrom, live, cells, false, LEGACY_PUBLICATION);
		}
	}

	record Launch(String sha, Instant started, Instant deadline, long pid, long epoch) { }
	record Terminal(String sha, String state, int closed, int blocks, int charged, List<Row> rows) { }
	record Result(int rounds, int charged, Row row) { }
	record Publication(Plan plan, String declaration, PhantomShotSimIndex index) { }

	@FunctionalInterface
	interface PlanCheck { void check(Plan plan) throws IOException; }

	@FunctionalInterface
	interface PublicationCheck { void check(Plan plan, String declaration) throws IOException; }

	/** Off-tick only. A bad immutable publication is refused for this boot. */
	static final class Follow
	{
		private final Path _root;
		private final String _approved;
		private final boolean _direct;
		private boolean _attempted;
		private Publication _accepted;

		Follow(Path root, String approved)
		{
			this(root, approved, false);
		}

		Follow(Path root, String approved, boolean direct)
		{
			_root = root;
			_approved = approved;
			_direct = direct;
		}

		Publication poll(PlanCheck check) throws IOException
		{
			return poll((plan, declaration) -> check.check(plan));
		}

		Publication poll(PublicationCheck check) throws IOException
		{
			final Path path = _root.resolve(PUBLICATION);
			if (_attempted || Files.notExists(path, NOFOLLOW_LINKS)) { return _accepted; }
			_attempted = true;
			final Plan plan = readPlan(_root, _approved, _direct);
			final String declaration = read(path, 2048);
			check.check(plan, declaration);
			_accepted = new Publication(plan, declaration, verify(_root, plan, declaration));
			return _accepted;
		}
	}

	private PhantomReserveCourse056() { }

	/** Off-tick binding after the historical 056 generation has been verified by the runtime. */
	static void verifyDirectSource(Path dist, Plan plan, String declaration) throws IOException
	{
		require(plan.direct() && plan.live() && PhantomSimCompatibility052.current(), "DIRECT_FIXTURE_OR_RELOAD");
		final var historical = directHistorical(dist.resolve("tools/" + DIRECT_DIRECTORY), plan);
		require(plan.historicalPublication().equals(digest(read(dist.resolve("learned/" + DIRECTORY + "/" + PUBLICATION), 2048))),
			"DIRECT_HISTORICAL_PUBLICATION");
		require(dist.resolve("libs/GameServer.jar").equals(PhantomSimCompatibility052.strictLoadedJar(PhantomReserveCourse056.class)),
			"DIRECT_LOADED_CORE");
		PhantomPublishedModelCompatibility.check(dist, PhantomReserveCompatibility057.DIRECT, historical.core(),
			reviewSource(plan, declaration, historical.sha()));
	}

	static PhantomReserveCompatibility057.Historical directHistorical(Path tool, Plan plan) throws IOException
	{
		final String artifact = read(tool.resolve("artifacts.tsv"), 4096);
		require(plan.artifact().equals(digest(artifact)), "DIRECT_ARTIFACT_PIN");
		final var lines = artifact.lines().toList();
		require(lines.size() == DIRECT_JARS.size() + 1 && "combat-training-artifacts/057/1".equals(lines.getFirst()), "DIRECT_ARTIFACTS");
		String core = null;
		for (int i = 0; i < DIRECT_JARS.size(); i++)
		{
			final String name = DIRECT_JARS.get(i);
			final var fields = fields(lines.get(i + 1), 2);
			require(name.equals(fields[0]) && fields[1].equals(PhantomSimCompatibility052.fileFingerprint(tool.resolve("runner").resolve(name))),
				"DIRECT_ARTIFACT_JAR");
			if ("TrainerCore.jar".equals(name)) { core = fields[1]; }
		}
		return new PhantomReserveCompatibility057.Historical(tool.resolve("runner/TrainerCore.jar"), core);
	}

	static PhantomPublishedModelCompatibility.Source reviewSource(Plan plan, String declaration, String core) throws IOException
	{
		final var proof = fields(declaration.stripTrailing(), 11);
		require(proof[0].equals(plan.direct() ? DIRECT_PUBLICATION_VERSION : PUBLICATION_VERSION) && proof[1].equals(plan.sha()),
			"PUBLICATION_BINDING");
		return new PhantomPublishedModelCompatibility.Source(plan.sha(), plan.source(), plan.artifact(), PhantomShotSimIndex.STOCK,
			proof[2], proof[3], digest(declaration), proof[10], core);
	}

	static boolean isHash(String text) { return text != null && SHA.matcher(text).matches(); }

	static String line(Object... fields)
	{
		return Arrays.stream(fields).map(String::valueOf).collect(Collectors.joining("\t", "", "\n"));
	}

	static String planHeader(String source, String artifact, String demand, String coverage, Instant ready, boolean live, int cells)
	{
		return line(PLAN_VERSION, PhantomReserveShots055.MODEL, PhantomShotSimIndex.RESERVE_POLICY, PhantomShotSimIndex.STOCK,
			PhantomShotSimIndex.INPUTS, LEGACY_PUBLICATION, LEGACY_TERMINAL, RESERVE_PROOF, source, artifact, demand, coverage, ready, live, cells);
	}

	static String planHeader057(String source, String artifact, String demand, String coverage, String historicalPublication,
		Instant ready, boolean live, int cells)
	{
		return line(DIRECT_PLAN_VERSION, DIRECT_MODEL, DIRECT_POLICY, PhantomShotSimIndex.STOCK,
			PhantomShotSimIndex.INPUTS, historicalPublication, LEGACY_TERMINAL, RESERVE_PROOF, source, artifact, demand, coverage, ready, live, cells);
	}

	static String cellLine(Cell cell)
	{
		final var key = cell.key();
		final String base = line(cell.phase(), cell.legacyOrdinal(), cell.capture(), cell.frame(), cell.prepares(), cell.physical(), cell.magic(),
			key.classId(), key.level(), key.weaponId(), key.npcId(), key.mechanics(), key.physical(), key.physicalItem(), key.physicalCost(),
			key.physicalCount(), key.magic(), key.magicItem(), key.magicCost(), key.magicCount(), key.bands().hp(), key.bands().mp(),
			cell.actions().stream().map(a -> a.id() + "/" + a.rank() + "/" + a.definition()).collect(Collectors.joining(",")));
		return cell.context() == null ? base : base.substring(0, base.length() - 1) + "\t" + cell.context() + "\n";
	}

	static Plan readPlan(Path root, String pin) throws IOException
	{
		return readPlan(root, pin, false);
	}

	static Plan readPlan(Path root, String pin, boolean direct) throws IOException
	{
		final String body = read(root.resolve(PLAN), MAX_PLAN);
		require(isHash(pin) && digest(body).equals(pin), "PLAN_PIN");
		final var lines = body.lines().iterator();
		try
		{
			final var head = fields(lines.next(), 15);
			final Instant ready = Instant.parse(head[12]);
			final boolean live = bool(head[13]);
			final int count = Integer.parseInt(head[14]);
			final String canonical = direct ? planHeader057(head[8], head[9], head[10], head[11], head[5], ready, live, count)
				: planHeader(head[8], head[9], head[10], head[11], ready, live, count);
			require(head[8].matches("[a-f0-9]{40}") && isHash(head[9]) && isHash(head[10]) && isHash(head[11])
				&& isHash(head[5]) && count > 0 && count <= (direct ? DIRECT_MAX_CELLS : MAX_CELLS)
				&& (long) count * 64 <= (direct ? DIRECT_BLOCK_LIMIT : BLOCK_LIMIT) && !ready.isAfter(Instant.now())
				&& canonical.equals(String.join("\t", head) + "\n"), "PLAN_HEADER");
			require(head[11].equals(digest(read(root.resolve("coverage.tsv"), direct ? 16 * MIB : MIB))), "COVERAGE_PIN");
			final var cells = new ArrayList<Cell>(count);
			final var keys = new HashSet<Key>();
			int previousPhase = 0, totalActions = 0;
			while (lines.hasNext())
			{
				final var row = fields(lines.next(), direct ? 24 : 23);
				final int phase = (direct ? DIRECT_PHASES : RESERVE_PHASES).indexOf(row[0]);
				final int legacy = Integer.parseInt(row[1]);
				final String context = direct ? row[23] : null;
				require(phase >= previousPhase && isHash(row[2]) && isHash(row[3]) && cells.size() < count
					&& (direct ? legacy == -1 && directContext(context) : legacy >= -1 && legacy < PhantomShotSimIndex.SLOTS
						&& (legacy >= 0 || phase != 1)), "PLAN_SOURCE");
				previousPhase = phase;
				final var key = new Key(Integer.parseInt(row[7]), Integer.parseInt(row[8]), Integer.parseInt(row[9]), Integer.parseInt(row[10]),
					row[11], DirectShot.valueOf(row[12]), DirectShot.valueOf(row[16]), Integer.parseInt(row[13]), Integer.parseInt(row[14]),
					Long.parseLong(row[15]), Integer.parseInt(row[17]), Integer.parseInt(row[18]), Long.parseLong(row[19]),
					new Bands(Integer.parseInt(row[20]), Integer.parseInt(row[21])));
				require(key.bands().hp() == 1 && validSetup(row[5], key.physical(), key.physicalCost(), key.physicalCount())
					&& validSetup(row[6], key.magic(), key.magicCost(), key.magicCount()) && keys.add(key), "PLAN_KEY");
				final var sourceKey = List.of(key.classId(), key.level(), key.weaponId(), key.npcId());
				require(legacy >= 0 || row[3].equals(digest(direct ? line("CURRENT_STOCK_CAPTURE_057", sourceKey, row[2], context)
					: line("CURRENT_STOCK_CAPTURE", sourceKey, row[2]))), "NEW_SOURCE_PROOF");
				final var actions = new ArrayList<Skill>();
				for (String action : row[22].split(",", -1))
				{
					final var tuple = action.split("/", -1);
					require(tuple.length == 3 && actions.size() < 64, "PLAN_ACTION");
					actions.add(new Skill(Integer.parseInt(tuple[0]), Integer.parseInt(tuple[1]), Long.parseLong(tuple[2])));
				}
				totalActions += actions.size();
				require(totalActions <= PhantomShotSimIndex.MAX_TOTAL_ACTIONS
					&& PhantomShotSimIndex.courseBytes(count, totalActions) <= PhantomShotSimIndex.MAX_BYTES, "PLAN_INDEX_CAP");
				final var h = new Header(head[8], head[3], head[9], head[4], pin, head[11], pin, pin, "COURSE_COMPLETE",
					ready, ready, head[5], count, count, true);
				PhantomShotSimIndex.validateRow(h, new Row(key, actions, actions.getFirst(), cells.size(), 0, 8, 1, row[3], pin), -1, direct);
				cells.add(new Cell(row[0], legacy, row[2], row[3], bool(row[4]), row[5], row[6], key, actions, context));
			}
			require(cells.size() == count, "PLAN_COUNT");
			return new Plan(pin, head[8], head[9], head[10], head[11], ready, live, List.copyOf(cells), direct, head[5]);
		}
		catch (IllegalArgumentException | java.time.DateTimeException | java.util.NoSuchElementException invalid)
		{ throw new IOException("RESERVE_COURSE_PLAN_ENCODING", invalid); }
	}

	private static boolean directContext(String context)
	{
		final String[] fields = context.split("/", -1);
		if (fields.length != 3) { return false; }
		final int distance = Integer.parseInt(fields[0]), ammo = Integer.parseInt(fields[1]), count = Integer.parseInt(fields[2]);
		return distance >= 1 && distance <= 2000 && ammo >= 0 && count >= 0 && count <= 64 && (ammo == 0) == (count == 0)
			&& context.equals(distance + "/" + ammo + "/" + count);
	}

	private static boolean validSetup(String value, DirectShot mode, int cost, long count)
	{
		final var parts = value.split("/", -1);
		if (parts.length != 4 || !mode.name().equals(parts[0])) { return false; }
		final int uses = Integer.parseInt(parts[1]);
		final boolean auto = bool(parts[2]), charged = bool(parts[3]);
		return mode == DirectShot.NONE ? uses == 0 && !auto && !charged
			: uses >= 1 && uses <= PhantomReserveShots055.ABUNDANT_USES && (auto || charged)
				&& count == (uses == PhantomReserveShots055.ABUNDANT_USES ? PhantomReserveShots055.ABUNDANT_KEY : (long) uses * cost);
	}

	static Launch readLaunch(Path root, Plan plan) throws IOException
	{
		final String body = read(root.resolve(LAUNCH), 1024);
		final var row = fields(body.stripTrailing(), 6);
		final Instant started = Instant.ofEpochMilli(Long.parseLong(row[2])), deadline = Instant.ofEpochMilli(Long.parseLong(row[3]));
		final long pid = Long.parseLong(row[4]), epoch = Long.parseLong(row[5]);
		require((plan.direct() ? DIRECT_LAUNCH_VERSION : LAUNCH_VERSION).equals(row[0]) && plan.sha().equals(row[1]) && !started.isBefore(plan.approvedFrom())
			&& !started.isAfter(plan.approvedFrom().plus(START_WINDOW)) && !started.isAfter(Instant.now())
			&& started.plus(plan.direct() ? DIRECT_DURATION : DURATION).equals(deadline)
			&& (plan.live() ? pid > 0 && epoch > 0 : pid == 0 && epoch == 0), "LAUNCH");
		return new Launch(digest(body), started, deadline, pid, epoch);
	}

	static String checkpointSeed(Plan plan, Launch launch)
	{
		return digest(line(plan.direct() ? "combat-direct-ledger/057/1" : "combat-reserve-ledger/056/1", plan.sha(), launch.sha()));
	}

	static Result result(Plan plan, int ordinal, String text) throws IOException
	{
		final var row = fields(text, 9);
		require("R".equals(row[0]) && Integer.toString(ordinal).equals(row[1]) && ordinal < plan.cells().size(), "RESULT_ORDINAL");
		final var cell = plan.cells().get(ordinal);
		final int winner = Integer.parseInt(row[3]), rounds = Integer.parseInt(row[4]), charged = Integer.parseInt(row[5]),
			winnerCharged = Integer.parseInt(row[6]);
		require(charged >= 0 && charged <= rounds && winnerCharged >= 0 && winnerCharged <= charged, "RESULT_CHARGES");
		final boolean preferred = "PREFERRED".equals(row[2]);
		if ("UNSUPPORTED".equals(row[2]))
		{
			require(winner == -1 && rounds == 0 && charged == 0 && row[7].matches("[A-Z0-9_]{1,96}") && "-".equals(row[8]), "RESULT_REFUSAL");
			return new Result(0, 0, null);
		}
		require(preferred ? winner >= 0 && winner < cell.actions().size()
			: List.of("EQUIVALENT", "BUDGET_INCONCLUSIVE").contains(row[2]) && winner == -1 && winnerCharged == 0, "RESULT_STATUS");
		final var look = LOOK.matcher(row[7]);
		int offset = 0, prior = 0;
		var survivors = java.util.BitSet.valueOf(new long[] { -1L });
		survivors.clear(cell.actions().size(), 64);
		final var observed = new int[cell.actions().size()];
		while (look.find())
		{
			final int next = Integer.parseInt(look.group(1));
			require(look.start() == offset && next == (prior == 0 ? 8 : 2 * prior), "RESULT_LOOK");
			for (int action = survivors.nextSetBit(0); action >= 0; action = survivors.nextSetBit(action + 1)) { observed[action] = next; }
			final var current = new java.util.BitSet();
			if (!look.group(2).isEmpty())
			{
				for (String arm : look.group(2).split(", "))
				{
					final int id = Integer.parseInt(arm);
					require(id >= 0 && id < cell.actions().size() && survivors.get(id) && !current.get(id), "RESULT_ARMS");
					current.set(id);
				}
			}
			survivors = current;
			offset = look.end();
			prior = next;
		}
		require(offset == row[7].length() && rounds > 0 && prior == rounds
			&& (!preferred || survivors.cardinality() == 1 && survivors.get(winner))
			&& (!"BUDGET_INCONCLUSIVE".equals(row[2]) || rounds == 64 || survivors.cardinality() < 2), "RESULT_FINAL_LOOK");
		if (preferred)
		{
			final var proof = row[8].split("/", -1);
			require(proof.length == 2 && proof[0].matches("[0-9a-f]{1,16}") && proof[1].length() <= 840, "RESULT_QUALIFICATION");
			final long hits = Long.parseUnsignedLong(proof[0], 16);
			final var pairs = java.util.Base64.getUrlDecoder().decode(proof[1]);
			require(Long.bitCount(hits) == winnerCharged && (rounds == 64 || (hits >>> rounds) == 0)
				&& pairs.length == (observed.length - 1) * PhantomCombatPairedEvidence.BYTES, "RESULT_QUALIFICATION");
			for (int action = 0, at = 0; action < observed.length; action++)
			{
				if (action == winner) { continue; }
				final var pair = PhantomCombatPairedEvidence.Pair.decode(pairs, at);
				require(pair.samples() == observed[action] && pair.direction(PhantomCombatPairedEvidence.alpha(observed.length)) == 1,
					"RESULT_PAIR");
				at += PhantomCombatPairedEvidence.BYTES;
			}
		}
		else { require("-".equals(row[8]), "RESULT_NONPREFERENCE"); }
		final Row accepted = preferred && winnerCharged > 0 ? new Row(cell.key(), cell.actions(), cell.actions().get(winner),
			ordinal, 0, rounds, winnerCharged, cell.frame(), digest(text + "\n")) : null;
		return new Result(rounds, charged, accepted);
	}

	static Terminal readTerminal(Path root, Plan plan, Launch launch, Instant published) throws IOException
	{
		final String terminal = read(root.resolve(TERMINAL), 1024);
		final var end = fields(checked(terminal).stripTrailing(), 6);
		final int segments = Integer.parseInt(end[2]);
		final Path directory = root.resolve("segments");
		final String seed = checkpointSeed(plan, launch);
		require(LEDGER.equals(end[0]) && seed.equals(end[1]) && "-".equals(end[4])
			&& segments >= 0 && segments <= plan.cells().size() && directory.equals(directory.toRealPath())
			&& Files.notExists(root.resolve("frontier.tsv"), NOFOLLOW_LINKS), "TERMINAL_BINDING");
		try (var paths = Files.list(directory))
		{
			require(paths.limit(segments + 1L).count() == segments, "TERMINAL_SEGMENT_COUNT");
		}
		String head = seed;
		int ordinal = 0, blocks = 0, charged = 0;
		long bytes = 0;
		final var rows = new ArrayList<Row>();
		for (int segment = 0; segment < segments; segment++)
		{
			final var raw = read(directory.resolve(String.format(Locale.ROOT, "%05d.tsv", segment)), MAX_SEGMENT);
			bytes += raw.length();
			require(bytes <= MAX_PROOF, "PROOF_BOUND");
			final var payload = checked(raw);
			final String prefix = line(LEDGER, seed, segment, head);
			require(payload.startsWith(prefix), "SEGMENT_CHAIN");
			final var entries = payload.substring(prefix.length()).lines().toList();
			require(!entries.isEmpty() && entries.size() <= SEGMENT_CELLS, "SEGMENT_ENTRIES");
			for (String entry : entries)
			{
				final Result validated = result(plan, ordinal++, entry);
				blocks += validated.rounds();
				charged += validated.charged();
				if (validated.row() != null) { rows.add(validated.row()); }
			}
			head = digest(raw);
		}
		final int blockLimit = plan.direct() ? DIRECT_BLOCK_LIMIT : BLOCK_LIMIT;
		require(head.equals(end[3]) && blocks <= blockLimit && !published.isBefore(launch.started()) && !published.isAfter(Instant.now())
			&& (switch (end[5])
			{
				case "COURSE_COMPLETE" -> ordinal == plan.cells().size();
				case "COURSE_DEADLINE" -> ordinal < plan.cells().size() && !published.isBefore(launch.deadline());
				case "COURSE_DISK_CAP" -> ordinal < plan.cells().size();
				case "COURSE_BLOCK_CAP" -> ordinal < plan.cells().size() && blocks > blockLimit - 64;
				default -> false;
			}), "TERMINAL_CUTOFF");
		return new Terminal(digest(terminal), end[5], ordinal, blocks, charged, List.copyOf(rows));
	}

	static Header header(Plan plan, Launch launch, Terminal terminal, Instant published)
	{
		return new Header(plan.source(), PhantomShotSimIndex.STOCK, plan.artifact(), PhantomShotSimIndex.INPUTS, plan.sha(), plan.coverage(),
			launch.sha(), terminal.sha(), terminal.state(), launch.started(), published, plan.historicalPublication(), plan.cells().size(), terminal.closed(), true);
	}

	static String publication(Plan plan, Launch launch, Terminal terminal, Instant published, String index)
	{
		return line(plan.direct() ? DIRECT_PUBLICATION_VERSION : PUBLICATION_VERSION, plan.sha(), launch.sha(), terminal.sha(), terminal.state(), terminal.closed(), terminal.blocks(),
			terminal.charged(), terminal.rows().size(), published, index);
	}

	static PhantomShotSimIndex verify(Path root, Plan plan) throws IOException
	{
		return verify(root, plan, read(root.resolve(PUBLICATION), 2048));
	}

	static PhantomShotSimIndex verify(Path root, Plan plan, String body) throws IOException
	{
		final var manifest = fields(body.stripTrailing(), 11);
		require(isHash(manifest[10]), "PUBLICATION_PIN");
		final Launch launch = readLaunch(root, plan);
		final Instant published = Instant.parse(manifest[9]);
		final Terminal terminal = readTerminal(root, plan, launch, published);
		require(publication(plan, launch, terminal, published, manifest[10]).equals(body), "PUBLICATION_BINDING");
		final var index = PhantomShotSimIndex.openCourse(root.resolve(manifest[10] + PhantomShotSimIndex.NAME_SUFFIX), manifest[10],
			header(plan, launch, terminal, published), plan.direct());
		require(index.reserveRows().equals(terminal.rows()), "PUBLICATION_ROWS");
		return index;
	}

	static String read(Path path, int maximum) throws IOException
	{
		require(path.isAbsolute() && Files.isRegularFile(path, NOFOLLOW_LINKS) && path.equals(path.toRealPath()), "PATH");
		try (var stream = Files.newInputStream(path, NOFOLLOW_LINKS))
		{
			final var bytes = stream.readNBytes(maximum + 1);
			final var text = new String(bytes, StandardCharsets.UTF_8);
			require(bytes.length <= maximum && text.endsWith("\n") && text.indexOf('\r') < 0
				&& Arrays.equals(bytes, text.getBytes(StandardCharsets.UTF_8)), "TEXT");
			return text;
		}
	}

	private static String checked(String text) throws IOException
	{
		final int end = text.lastIndexOf("\nsha256\t");
		require(end >= 0, "PROOF_CHECKSUM");
		final String body = text.substring(0, end + 1);
		require((body + line("sha256", digest(body))).equals(text), "PROOF_CHECKSUM");
		return body;
	}

	private static String[] fields(String row, int count) throws IOException
	{
		final var fields = row.split("\t", -1);
		require(fields.length == count, "FIELDS");
		return fields;
	}

	private static boolean bool(String text)
	{
		if ("true".equals(text)) { return true; }
		if ("false".equals(text)) { return false; }
		throw new IllegalArgumentException("Invalid reserve course boolean");
	}

	static void require(boolean condition, String code) throws IOException
	{
		if (!condition) { throw new IOException("RESERVE_COURSE_" + code); }
	}
}
