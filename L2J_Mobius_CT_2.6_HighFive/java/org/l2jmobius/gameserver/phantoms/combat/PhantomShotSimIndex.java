package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;

/** Bounded, content-addressed projections backed by the approved 053 publication. */
final class PhantomShotSimIndex
{
	static final String SOURCE = "65e1635ee4ebb71ef683c72557f5c73c7af41361";
	static final String STOCK = "1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae";
	static final String ARTIFACTS = "e94e07e199dee0fa6daff0d3349a57dc92978f0429934e36e05c80577598088d";
	static final String INPUTS = "464ae7fb32cf4f054c0f628481efa9bf1cbaaddd3c3322669702c54e002be58b";
	static final String PLAN = "d71f6dac6cfcc37111e48fd46d68c3f81b2fffd41b264eacc051b2872bd349c2";
	static final String COVERAGE = "62d7caa57c212a25e4f653b40b66a70adab4a5487199dfa90c90afb81f9cef15";
	static final String LAUNCH = "ba2110b1f29959210da77847bd52dcd17dc4394538393145e34b50ee96236758";
	static final String MODEL = "solo-scalar-paid/053/1";
	static final String POLICY = "fixed-solo-paid-4-stock-charges/053/1";
	static final Instant START = Instant.parse("2026-12-05T19:25:24.676Z");
	static final int SLOTS = 7769;
	static final int MAX_BYTES = 32 * 1024 * 1024;
	static final String NAME_SUFFIX = ".shot-sim";
	private static final String SCHEMA = "combat-sim-shot-index/054/1";
	private static final String RESERVE_SCHEMA = "combat-sim-shot-index/055/1";
	private static final String COURSE_SCHEMA = "combat-sim-shot-index/056/1";
	private static final String DIRECT_SCHEMA = "combat-sim-shot-index/057/1";
	private static final String RESERVE_PROOF_SCHEMA = "combat-sim-reserve-proof/055/1";
	private static final String RESERVE_SOURCE_SCHEMA = "combat-sim-reserve-source/055/1";
	private static final int RESERVE_MAX_PROOF = 256 * 1024;
	private static final int RESERVE_MAX_BLOCKS = 8192;
	static final String RESERVE_POLICY = "stock-auto-reserve/055/1";
	static final int RESERVE_MAX_CELLS = 128;
	private static final int MAX_ROWS = 100_000;
	private static final int MAX_ACTIONS = 64;
	static final int MAX_TOTAL_ACTIONS = 500_000;
	private static final Pattern SHA = Pattern.compile("[a-f0-9]{64}");
	private static final HexFormat HEX = HexFormat.of();

	record Header(String source, String stock, String artifacts, String inputs, String plan, String coverage, String launch,
		String terminalProof, String terminal, Instant started, Instant published, String sourcePublicationSha, int slots, int closed, boolean reserveModel)
	{
		Header(String source, String stock, String artifacts, String inputs, String plan, String coverage, String launch,
			String terminalProof, String terminal, Instant started, Instant published, String sourcePublicationSha, int slots, int closed)
		{
			this(source, stock, artifacts, inputs, plan, coverage, launch, terminalProof, terminal, started, published, sourcePublicationSha, slots, closed, false);
		}
	}
	record Bands(int hp, int mp) { }
	record Key(int classId, int level, int weaponId, int npcId, String mechanics, DirectShot physical, DirectShot magic,
		int physicalItem, int physicalCost, long physicalCount, int magicItem, int magicCost, long magicCount, Bands bands)
	{
		private Prefix prefix() { return new Prefix(classId, level, weaponId, npcId, bands); }
	}
	record Row(Key key, List<Skill> actions, Skill preferred, int ordinal, int cell, int rounds, int paid, String frame, String witness)
	{
		Row { actions = List.copyOf(actions); }
	}
	private record Prefix(int classId, int level, int weaponId, int npcId, Bands bands) { }
	private enum ReserveResult { PREFERRED, EQUIVALENT, BUDGET_INCONCLUSIVE, UNSUPPORTED, RUNNING }
	enum State { HIT, ESSENTIAL_MISS, CONTEXT_MISS, POLICY_MISMATCH, CONFLICT }
	record Lookup(State state, Row row) { }
	private static final Lookup ESSENTIAL_MISS = new Lookup(State.ESSENTIAL_MISS, null);
	private static final Lookup CONTEXT_MISS = new Lookup(State.CONTEXT_MISS, null);
	private static final Lookup POLICY_MISMATCH = new Lookup(State.POLICY_MISMATCH, null);
	private static final Lookup CONFLICT = new Lookup(State.CONFLICT, null);

	private final Header _header;
	private final int _rowCount;
	private final Set<Prefix> _prefixes;
	private final Map<Key, Lookup> _entries;
	private final List<Row> _reserveRows;

	private PhantomShotSimIndex(Header header, Map<Key, Lookup> entries, Set<Prefix> prefixes, int rowCount, List<Row> reserveRows)
	{
		_header = header;
		_rowCount = rowCount;
		_entries = Map.copyOf(entries);
		_prefixes = Set.copyOf(prefixes);
		_reserveRows = List.copyOf(reserveRows);
	}

	Header header() { return _header; }
	int rowCount() { return _rowCount; }
	List<Row> reserveRows() { return _reserveRows; }

	boolean prefix(int classId, int level, int weaponId, int npcId, Bands bands)
	{
		return _prefixes.contains(new Prefix(classId, level, weaponId, npcId, bands));
	}

	Lookup lookup(Key key, List<Skill> actualActions)
	{
		final Lookup result = _entries.get(key);
		if (result == null) { return _prefixes.contains(key.prefix()) ? CONTEXT_MISS : ESSENTIAL_MISS; }
		if (result == CONFLICT) { return result; }
		return result.row().actions().equals(actualActions) ? result : POLICY_MISMATCH;
	}

	/** Binds an already SHA-256 verified reserve proof to the exact decoded rows before use. */
	void verifyReserveProof(String proof) throws IOException
	{
		if (!_header.reserveModel() || proof == null || proof.length() > RESERVE_MAX_PROOF || !proof.endsWith("\n") || proof.indexOf('\r') >= 0)
		{ throw new IOException("SHOT_SIM_RESERVE_PROOF_FORMAT"); }
		final List<String> lines = proof.lines().toList();
		if (lines.size() < 5 || !RESERVE_PROOF_SCHEMA.equals(lines.getFirst()) || !RESERVE_SOURCE_SCHEMA.equals(lines.get(2)))
		{ throw new IOException("SHOT_SIM_RESERVE_PROOF_FORMAT"); }
		final String[] terminal = reserveFields(lines, 1, "T", 18);
		final String cutoff = terminal[2];
		if (!_header.terminal().equals(terminal[1]) || !_header.started().toString().equals(terminal[3]) || !_header.published().toString().equals(terminal[4])
			|| !_header.started().plusSeconds(1800).toString().equals(terminal[5]) || !"4".equals(terminal[6])
			|| !decimal(terminal[7], _header.slots()) || !decimal(terminal[8], _header.closed())
			|| !decimal(terminal[9], RESERVE_MAX_BLOCKS) || !decimal(terminal[12], _rowCount)
			|| !PhantomReserveShots055.MODEL.equals(terminal[15]) || !RESERVE_POLICY.equals(terminal[16])
			|| !(_header.closed() == _header.slots() ? "-".equals(cutoff) : "DEADLINE".equals(cutoff) || "BLOCK_LIMIT".equals(cutoff)))
		{ throw new IOException("SHOT_SIM_RESERVE_PROOF_TERMINAL"); }

		try
		{
			final String[] source = reserveFields(lines, 3, "H", 18);
			final Header original = new Header(source[1], source[2], source[3], source[4], source[5], source[6], source[7], source[8], source[9],
				Instant.parse(source[10]), Instant.parse(source[11]), source[12], Integer.parseInt(source[13]), Integer.parseInt(source[14]));
			validateHeader(original);
			if (!_header.sourcePublicationSha().equals(original.sourcePublicationSha()) || _header.started().isBefore(original.published()))
			{ throw new IOException("SHOT_SIM_RESERVE_PROOF_SOURCE"); }
			final Map<String, String[]> scenes = new HashMap<>();
			int cursor = 4;
			while (cursor < lines.size() && lines.get(cursor).startsWith("S\t"))
			{
				final String[] scene = reserveFields(lines, cursor++, "S", 11);
				final int ordinal = Integer.parseInt(scene[5]);
				if (scenes.size() >= 4 || ordinal < 0 || ordinal >= original.closed() || !decimal(scene[5], ordinal)
					|| !isHash(scene[6]) || !isHash(scene[7]) || scenes.putIfAbsent(scene[5], scene) != null)
				{ throw new IOException("SHOT_SIM_RESERVE_PROOF_SOURCE_SCENE"); }
			}
			if (scenes.isEmpty() || !digest(String.join("\n", lines.subList(2, cursor)) + '\n').equals(terminal[17]))
			{ throw new IOException("SHOT_SIM_RESERVE_PROOF_SOURCE"); }

			final var plans = new ArrayList<String[]>(_header.slots());
			for (int ordinal = 0; ordinal < _header.slots(); ordinal++)
			{
				final String[] plan = reserveFields(lines, cursor++, "P", 9);
				final String[] scene = scenes.get(plan[2]);
				if (!decimal(plan[1], ordinal) || scene == null || !scene[7].equals(plan[3]) || !band(plan[4]) || !band(plan[5])
					|| !("true".equals(plan[6]) || "false".equals(plan[6])))
				{ throw new IOException("SHOT_SIM_RESERVE_PROOF_PLAN"); }
				plans.add(plan);
			}
			verifyReserveResults(lines.subList(cursor, lines.size()), terminal, scenes, plans);
		}
		catch (IllegalArgumentException | java.time.DateTimeException invalid)
		{ throw new IOException("SHOT_SIM_RESERVE_PROOF_FORMAT", invalid); }
	}

	private void verifyReserveResults(List<String> cells, String[] terminal, Map<String, String[]> scenes, List<String[]> plans) throws IOException
	{
		final int closed = _header.closed();
		if (cells.size() != closed && !(cells.size() == closed + 1 && "DEADLINE".equals(terminal[2])))
		{ throw new IOException("SHOT_SIM_RESERVE_PROOF_FRONTIER"); }
		final Row[] indexed = new Row[closed];
		for (Row row : _reserveRows) { indexed[row.ordinal()] = row; }
		final var counts = new EnumMap<ReserveResult, Integer>(ReserveResult.class);
		final var modes = new EnumMap<DirectShot, Integer>(DirectShot.class);
		int blocks = 0, charged = 0;
		for (int ordinal = 0; ordinal < cells.size(); ordinal++)
		{
			final String witness = cells.get(ordinal);
			final String[] cell = witness.split("\t", -1);
			if ((cell.length != 8 && cell.length != 12) || !"C".equals(cell[0]) || !decimal(cell[1], ordinal))
			{ throw new IOException("SHOT_SIM_RESERVE_PROOF_CELL"); }
			final ReserveResult result = ReserveResult.valueOf(cell[2]);
			final int arm = Integer.parseInt(cell[3]), rounds = Integer.parseInt(cell[4]);
			final int cellCharged = Integer.parseInt(cell[5]), winnerCharged = Integer.parseInt(cell[6]);
			if ((ordinal == closed) != (result == ReserveResult.RUNNING) || (cell.length == 8) != (result == ReserveResult.UNSUPPORTED)
				|| cellCharged < 0 || cellCharged > rounds || winnerCharged < 0 || winnerCharged > cellCharged
				|| (result == ReserveResult.PREFERRED ? arm < 0 : arm != -1 || winnerCharged != 0)
				|| !(rounds == 8 || rounds == 16 || rounds == 32 || rounds == 64
					|| rounds == 0 && (result == ReserveResult.RUNNING || result == ReserveResult.UNSUPPORTED))
				|| result == ReserveResult.UNSUPPORTED && rounds != 0)
			{ throw new IOException("SHOT_SIM_RESERVE_PROOF_CELL"); }
			blocks += rounds;
			charged += cellCharged;
			if (ordinal == closed) { continue; }
			counts.merge(result, 1, Integer::sum);
			final Row row = indexed[ordinal];
			if ((row != null) != (result == ReserveResult.PREFERRED && winnerCharged > 0))
			{ throw new IOException("SHOT_SIM_RESERVE_PROOF_QUALIFICATION"); }
			if (row == null) { continue; }
			final String[] plan = plans.get(ordinal);
			final String[] scene = scenes.get(plan[2]);
			final Key key = row.key();
			if (!row.witness().equals(digest(witness + '\n')) || !row.frame().equals(plan[3]) || row.rounds() != rounds || row.paid() != winnerCharged
				|| row.actions().indexOf(row.preferred()) != arm || !row.actions().toString().equals(cell[10]) || !key.mechanics().equals(cell[7])
				|| !decimal(scene[1], key.classId()) || !decimal(scene[2], key.level()) || !decimal(scene[3], key.weaponId()) || !decimal(scene[4], key.npcId())
				|| !decimal(plan[4], key.bands().hp()) || !decimal(plan[5], key.bands().mp())
				|| !reserveStock(plan[7], cell[8], key.physical(), key.physicalItem(), key.physicalCost(), key.physicalCount())
				|| !reserveStock(plan[8], cell[9], key.magic(), key.magicItem(), key.magicCost(), key.magicCount()))
			{ throw new IOException("SHOT_SIM_RESERVE_PROOF_ROW"); }
			if (key.physical() != DirectShot.NONE) { modes.merge(key.physical(), 1, Integer::sum); }
			if (key.magic() != DirectShot.NONE) { modes.merge(key.magic(), 1, Integer::sum); }
		}
		if (blocks > RESERVE_MAX_BLOCKS || !decimal(terminal[10], blocks) || !decimal(terminal[11], charged)
			|| !counts.toString().equals(terminal[13]) || !modes.toString().equals(terminal[14]))
		{ throw new IOException("SHOT_SIM_RESERVE_PROOF_COUNTS"); }
	}

	private static boolean reserveStock(String plan, String evidence, DirectShot mode, int item, int cost, long count)
	{
		if (mode == DirectShot.NONE)
		{ return "NONE".equals(evidence) && "Shots[mode=NONE, uses=0, auto=false, charged=false]".equals(plan); }
		final String[] stock = evidence.split("/", -1);
		if (stock.length != 5 || !mode.name().equals(stock[0]) || !decimal(stock[1], item) || !decimal(stock[2], cost)
			|| !stock[4].matches("[a-][c-]")) { return false; }
		final long raw = Long.parseLong(stock[3]);
		final boolean auto = stock[4].charAt(0) == 'a', charged = stock[4].charAt(1) == 'c';
		return raw >= 0 && raw % cost == 0 && decimal(stock[3], raw)
			&& new PhantomReserveShots055.Channel(raw, cost, auto, charged).keyCount() == count
			&& plan.equals("Shots[mode=" + mode + ", uses=" + raw / cost + ", auto=" + auto + ", charged=" + charged + "]");
	}

	private static String[] reserveFields(List<String> lines, int index, String tag, int count) throws IOException
	{
		if (index >= lines.size()) { throw new IOException("SHOT_SIM_RESERVE_PROOF_FORMAT"); }
		final String[] fields = lines.get(index).split("\t", -1);
		if (fields.length != count || !tag.equals(fields[0])) { throw new IOException("SHOT_SIM_RESERVE_PROOF_FORMAT"); }
		return fields;
	}

	private static boolean decimal(String value, long expected) { return Long.toString(expected).equals(value); }
	private static boolean band(String value) { return "0".equals(value) || "1".equals(value); }

	/** These are the sampler's support bounds, including its explicit minimum-HP clamp. */
	static Bands bands(double hp, double maximumHp, double mp, double maximumMp)
	{
		if (!Double.isFinite(hp) || !Double.isFinite(mp) || !Double.isFinite(maximumHp) || !Double.isFinite(maximumMp)
			|| maximumHp <= 1 || maximumMp < 0 || hp < Math.max(1, .18 * maximumHp) || hp >= maximumHp
			|| (maximumMp == 0 ? mp != 0 : mp < .02 * maximumMp || mp >= maximumMp))
		{ return null; }
		return new Bands(maximumHp > 2 && hp < .5 * maximumHp ? 0 : 1,
			maximumMp == 0 || mp < .5 * maximumMp ? 0 : 1);
	}

	static PhantomShotSimIndex open(Path file, String expectedSha) throws IOException
	{
		return open(file, expectedSha, false);
	}

	static PhantomShotSimIndex open(Path file, String expectedSha, boolean reserveModel) throws IOException
	{
		return open(file, expectedSha, reserveModel, null, false);
	}

	static PhantomShotSimIndex openCourse(Path file, String expectedSha, Header expected) throws IOException
	{
		return openCourse(file, expectedSha, expected, false);
	}

	static PhantomShotSimIndex openCourse(Path file, String expectedSha, Header expected, boolean direct) throws IOException
	{
		return open(file, expectedSha, true, Objects.requireNonNull(expected), direct);
	}

	private static PhantomShotSimIndex open(Path file, String expectedSha, boolean reserveModel, Header course, boolean direct) throws IOException
	{
		final Path path = file.toAbsolutePath().normalize();
		if (!safeFile(path) || !isHash(expectedSha) || !path.getFileName().toString().equals(expectedSha + NAME_SUFFIX))
		{ throw new IOException("SHOT_SIM_INDEX_PATH_OR_PIN"); }
		final var before = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		if (before.size() <= 0 || before.size() > MAX_BYTES) { throw new IOException("SHOT_SIM_INDEX_BYTES"); }
		final var hash = sha256();
		final Map<Key, Lookup> entries = new HashMap<>();
		final Set<Prefix> prefixes = new HashSet<>();
		try (var in = new DataInputStream(new BufferedInputStream(new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), hash))))
		{
			final Header header = readHeader(in, reserveModel, course != null, direct);
			if (course == null) { validateHeader(header); }
			else if (!course.equals(header)) { throw new IOException("SHOT_SIM_COURSE_HEADER"); }
			final int count = in.readInt();
			validateCount(header, count);
			final List<Row> reserveRows = reserveModel ? new ArrayList<>(count) : List.of();
			int previous = -1, actionCount = 0;
			for (int i = 0; i < count; i++)
			{
				final Row row = readRow(in, course != null);
				previous = validateRow(header, row, previous, direct);
				if (reserveModel) { reserveRows.add(row); }
				actionCount += row.actions().size();
				if (actionCount > MAX_TOTAL_ACTIONS) { throw new IOException("SHOT_SIM_INDEX_POLICY_BOUND"); }
				prefixes.add(row.key().prefix());
				entries.merge(row.key(), new Lookup(State.HIT, row), (a, b) ->
					a == CONFLICT || !a.row().preferred().equals(b.row().preferred()) || !a.row().actions().equals(b.row().actions()) ? CONFLICT : a);
			}
			if (in.read() != -1 || !expectedSha.equals(HEX.formatHex(hash.digest()))) { throw new IOException("SHOT_SIM_INDEX_HASH_OR_TAIL"); }
			final var after = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			if (!after.isRegularFile() || !Objects.equals(before.fileKey(), after.fileKey()) || before.size() != after.size()
				|| !before.lastModifiedTime().equals(after.lastModifiedTime())) { throw new IOException("SHOT_SIM_INDEX_CHANGED_DURING_READ"); }
			return new PhantomShotSimIndex(header, entries, prefixes, count, reserveRows);
		}
		catch (IllegalArgumentException | java.time.DateTimeException e)
		{ throw new IOException("SHOT_SIM_INDEX_INVALID_ENCODING", e); }
	}

	static Path publish(Path root, Header header, List<Row> rows) throws IOException
	{
		return publish(root, header, rows, MAX_BYTES);
	}

	static Path publish(Path root, Header header, List<Row> rows, long availableBytes) throws IOException
	{
		return publish(root, header, rows, availableBytes, false, false);
	}

	static Path publishCourse(Path root, Header header, List<Row> rows, long availableBytes) throws IOException
	{
		return publishCourse(root, header, rows, availableBytes, false);
	}

	static Path publishCourse(Path root, Header header, List<Row> rows, long availableBytes, boolean direct) throws IOException
	{
		if (!header.reserveModel()) { throw new IOException("SHOT_SIM_COURSE_HEADER"); }
		return publish(root, header, rows, availableBytes, true, direct);
	}

	private static Path publish(Path root, Header header, List<Row> rows, long availableBytes, boolean course, boolean direct) throws IOException
	{
		if (!root.isAbsolute() || !root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("SHOT_SIM_INDEX_OUTPUT_SCOPE"); }
		if (!course) { validateHeader(header); }
		validateCount(header, rows.size());
		int previous = -1, actionCount = 0;
		for (Row row : rows)
		{
			previous = validateRow(header, row, previous, direct);
			actionCount += row.actions().size();
			if (actionCount > MAX_TOTAL_ACTIONS) { throw new IOException("SHOT_SIM_INDEX_POLICY_BOUND"); }
		}
		if (course && courseBytes(rows.size(), actionCount) > Math.min(MAX_BYTES, availableBytes))
		{ throw new IOException("SHOT_SIM_INDEX_BYTES"); }
		final Path temp = Files.createTempFile(root, "shot-sim-", ".new");
		try
		{
			final var hash = sha256();
			try (var out = new DataOutputStream(new BufferedOutputStream(new DigestOutputStream(Files.newOutputStream(temp, LinkOption.NOFOLLOW_LINKS), hash))))
			{
				writeHeader(out, header, course, direct);
				out.writeInt(rows.size());
				for (Row row : rows) { writeRow(out, row, course); }
			}
			if (Files.size(temp) > Math.min(MAX_BYTES, availableBytes)) { throw new IOException("SHOT_SIM_INDEX_BYTES"); }
			try (var channel = java.nio.channels.FileChannel.open(temp, java.nio.file.StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
			{ channel.force(true); }
			final Path destination = root.resolve(HEX.formatHex(hash.digest()) + NAME_SUFFIX);
			// Publishing the link is atomic and fails when the immutable name already exists.
			try { Files.createLink(destination, temp); }
			catch (FileAlreadyExistsException exists)
			{
				if (!safeFile(destination) || Files.size(destination) != Files.size(temp) || Files.mismatch(temp, destination) != -1)
				{ throw new IOException("SHOT_SIM_INDEX_IMMUTABLE_CONFLICT", exists); }
			}
			return destination;
		}
		finally { Files.deleteIfExists(temp); }
	}

	private static boolean safeFile(Path path) throws IOException
	{
		return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && path.equals(path.toRealPath());
	}

	private static boolean isHash(String value) { return value != null && SHA.matcher(value).matches(); }

	private static MessageDigest sha256()
	{
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
	}

	static void validateHeader(Header header) throws IOException
	{
		if (!SOURCE.equals(header.source()) || !STOCK.equals(header.stock()) || !ARTIFACTS.equals(header.artifacts())
			|| !INPUTS.equals(header.inputs()) || !PLAN.equals(header.plan()) || !COVERAGE.equals(header.coverage())
			|| !LAUNCH.equals(header.launch()) || !isHash(header.terminalProof()) || !isHash(header.sourcePublicationSha())
			|| header.started() == null || header.published() == null || header.terminal() == null
			|| header.published().isBefore(header.started()) || header.published().isAfter(Instant.now())
			|| header.closed() < 0 || header.closed() > header.slots() || !validTerminal(header))
		{ throw new IOException("SHOT_SIM_INDEX_SOURCE_OR_TERMINAL_PIN"); }
	}

	private static boolean validTerminal(Header header)
	{
		if (header.reserveModel())
		{
			return !header.started().isBefore(START) && header.started().getNano() % 1_000_000 == 0
				&& header.slots() > 0 && header.slots() <= RESERVE_MAX_CELLS && switch (header.terminal())
				{
					case "SUPPLEMENT_COMPLETE" -> header.closed() == header.slots();
					case "SUPPLEMENT_CUTOFF" -> header.closed() < header.slots();
					default -> false;
				};
		}
		return START.equals(header.started()) && header.slots() == SLOTS && switch (header.terminal())
		{
			case "COURSE_COMPLETE" -> header.closed() == header.slots();
			case "COURSE_BLOCK_CAP", "COURSE_DEADLINE", "COURSE_DISK_CAP" -> header.closed() < header.slots();
			default -> false;
		};
	}

	private static void validateCount(Header header, int count) throws IOException
	{
		final int maximum = header.reserveModel() ? header.closed() : Math.min(MAX_ROWS, header.closed() * 24);
		if (count < 0 || count > maximum) { throw new IOException("SHOT_SIM_INDEX_ROW_COUNT"); }
	}

	static int validateRow(Header header, Row row, int previous) throws IOException
	{
		return validateRow(header, row, previous, false);
	}

	static int validateRow(Header header, Row row, int previous, boolean direct) throws IOException
	{
		final Key key = row.key();
		final boolean reserveModel = header.reserveModel();
		final int cellsPerOrdinal = reserveModel ? 1 : 24;
		final boolean hasShot = key.physical() != DirectShot.NONE || key.magic() != DirectShot.NONE;
		if (row.ordinal() < 0 || row.ordinal() >= header.closed() || row.cell() < 0 || row.cell() >= cellsPerOrdinal
			|| row.rounds() != 8 && row.rounds() != 16 && row.rounds() != 32 && row.rounds() != 64
			|| row.paid() < 0 || row.paid() > row.rounds() || !isHash(row.frame()) || !isHash(row.witness())
			|| key.classId() < 0 || key.classId() > 65535 || key.level() < 1 || key.level() > 85 || key.weaponId() <= 0 || key.npcId() <= 0
			|| !isHash(key.mechanics()) || key.bands().hp() < 0 || key.bands().hp() > 1 || key.bands().mp() < 0 || key.bands().mp() > 1
			|| key.physical() != DirectShot.NONE && key.physical() != DirectShot.SS || key.magic() == DirectShot.SS
			|| !reserve(key.physical(), key.physicalItem(), key.physicalCost(), key.physicalCount(), reserveModel)
			|| !reserve(key.magic(), key.magicItem(), key.magicCost(), key.magicCount(), reserveModel)
			|| (row.paid() > 0) != hasShot || reserveModel && !hasShot
			|| row.actions().size() < 2 || row.actions().size() > MAX_ACTIONS || !direct && row.actions().getFirst().id() != 0
			|| !row.actions().contains(row.preferred())) { throw new IOException("SHOT_SIM_INDEX_ROW"); }
		final int order = row.ordinal() * cellsPerOrdinal + row.cell();
		if (order <= previous) { throw new IOException("SHOT_SIM_INDEX_ROW_ORDER"); }
		int previousAction = -1;
		for (Skill skill : row.actions())
		{
			if (skill.id() <= previousAction) { throw new IOException("SHOT_SIM_INDEX_ACTION_ORDER"); }
			previousAction = skill.id();
		}
		return order;
	}

	private static boolean reserve(DirectShot mode, int item, int cost, long count, boolean reserveModel)
	{
		if (mode == DirectShot.NONE) { return item == 0 && cost == 0 && count == 0; }
		return mode != null && item > 0 && cost > 0 && (reserveModel
			? count == PhantomReserveShots055.ABUNDANT_KEY || count >= 0 && count / cost < PhantomReserveShots055.ABUNDANT_USES
			: count == 4L * cost);
	}

	private static Header readHeader(DataInputStream in, boolean reserveModel, boolean course, boolean direct) throws IOException
	{
		if (!schema(reserveModel, course, direct).equals(in.readUTF()) || !model(reserveModel, direct).equals(in.readUTF())
			|| !policy(reserveModel, direct).equals(in.readUTF()))
		{ throw new IOException("SHOT_SIM_INDEX_SCHEMA"); }
		return new Header(HEX.formatHex(exact(in, 20)), readHash(in), readHash(in), readHash(in), readHash(in), readHash(in), readHash(in), readHash(in),
			in.readUTF(), Instant.ofEpochMilli(in.readLong()), readPublished(in, reserveModel), readHash(in), in.readInt(), in.readInt(), reserveModel);
	}

	private static Instant readPublished(DataInputStream in, boolean reserveModel) throws IOException
	{
		final long seconds = in.readLong();
		final int nanos = in.readInt();
		if (reserveModel && (nanos < 0 || nanos >= 1_000_000_000)) { throw new IOException("SHOT_SIM_INDEX_INVALID_ENCODING"); }
		return Instant.ofEpochSecond(seconds, nanos);
	}

	private static void writeHeader(DataOutputStream out, Header header, boolean course, boolean direct) throws IOException
	{
		final boolean reserveModel = header.reserveModel();
		out.writeUTF(schema(reserveModel, course, direct));
		out.writeUTF(model(reserveModel, direct));
		out.writeUTF(policy(reserveModel, direct));
		out.write(HEX.parseHex(header.source()));
		for (String hash : List.of(header.stock(), header.artifacts(), header.inputs(), header.plan(), header.coverage(), header.launch(), header.terminalProof()))
		{ out.write(HEX.parseHex(hash)); }
		out.writeUTF(header.terminal());
		out.writeLong(header.started().toEpochMilli());
		out.writeLong(header.published().getEpochSecond());
		out.writeInt(header.published().getNano());
		out.write(HEX.parseHex(header.sourcePublicationSha()));
		out.writeInt(header.slots());
		out.writeInt(header.closed());
	}

	private static String schema(boolean reserveModel, boolean course, boolean direct)
	{
		return direct ? DIRECT_SCHEMA : course ? COURSE_SCHEMA : reserveModel ? RESERVE_SCHEMA : SCHEMA;
	}

	private static String model(boolean reserveModel, boolean direct)
	{
		return direct ? PhantomReserveCourse056.DIRECT_MODEL : reserveModel ? PhantomReserveShots055.MODEL : MODEL;
	}

	private static String policy(boolean reserveModel, boolean direct)
	{
		return direct ? PhantomReserveCourse056.DIRECT_POLICY : reserveModel ? RESERVE_POLICY : POLICY;
	}

	static long courseBytes(int rows, long actions) { return 1024L + rows * 152L + actions * 16L; }

	private static Row readRow(DataInputStream in, boolean course) throws IOException
	{
		final int classId = in.readUnsignedShort(), level = in.readUnsignedByte(), weapon = in.readInt(), npc = in.readInt();
		final String mechanics = readHash(in);
		final var physical = readMode(in.readUnsignedByte());
		final var magic = readMode(in.readUnsignedByte());
		final var key = new Key(classId, level, weapon, npc, mechanics, physical, magic, in.readInt(), in.readInt(), in.readLong(),
			in.readInt(), in.readInt(), in.readLong(), new Bands(in.readUnsignedByte(), in.readUnsignedByte()));
		final int ordinal = course ? in.readInt() : in.readUnsignedShort();
		final int cell = in.readUnsignedByte(), rounds = in.readUnsignedByte(), paid = in.readUnsignedByte();
		final String frame = readHash(in), witness = readHash(in);
		final int count = in.readUnsignedByte(), preferred = in.readUnsignedByte();
		if (count < 2 || count > MAX_ACTIONS || preferred >= count) { throw new IOException("SHOT_SIM_INDEX_ACTION_COUNT"); }
		final var actions = new ArrayList<Skill>(count);
		for (int index = 0; index < count; index++) { actions.add(new Skill(in.readInt(), in.readInt(), in.readLong())); }
		return new Row(key, actions, actions.get(preferred), ordinal, cell, rounds, paid, frame, witness);
	}

	private static void writeRow(DataOutputStream out, Row row, boolean course) throws IOException
	{
		final Key key = row.key();
		out.writeShort(key.classId());
		out.writeByte(key.level());
		out.writeInt(key.weaponId());
		out.writeInt(key.npcId());
		out.write(HEX.parseHex(key.mechanics()));
		out.writeByte(writeMode(key.physical()));
		out.writeByte(writeMode(key.magic()));
		out.writeInt(key.physicalItem());
		out.writeInt(key.physicalCost());
		out.writeLong(key.physicalCount());
		out.writeInt(key.magicItem());
		out.writeInt(key.magicCost());
		out.writeLong(key.magicCount());
		out.writeByte(key.bands().hp());
		out.writeByte(key.bands().mp());
		if (course) { out.writeInt(row.ordinal()); }
		else { out.writeShort(row.ordinal()); }
		out.writeByte(row.cell());
		out.writeByte(row.rounds());
		out.writeByte(row.paid());
		out.write(HEX.parseHex(row.frame()));
		out.write(HEX.parseHex(row.witness()));
		out.writeByte(row.actions().size());
		out.writeByte(row.actions().indexOf(row.preferred()));
		for (Skill skill : row.actions())
		{
			out.writeInt(skill.id());
			out.writeInt(skill.rank());
			out.writeLong(skill.definition());
		}
	}

	private static DirectShot readMode(int mode) throws IOException
	{
		return switch (mode)
		{
			case 0 -> DirectShot.NONE;
			case 1 -> DirectShot.SS;
			case 2 -> DirectShot.SPS;
			case 3 -> DirectShot.BSS;
			default -> throw new IOException("SHOT_SIM_INDEX_MODE");
		};
	}

	private static int writeMode(DirectShot mode)
	{
		return switch (mode)
		{
			case NONE -> 0;
			case SS -> 1;
			case SPS -> 2;
			case BSS -> 3;
		};
	}

	private static String readHash(DataInputStream in) throws IOException { return HEX.formatHex(exact(in, 32)); }

	private static byte[] exact(DataInputStream in, int bytes) throws IOException
	{
		final byte[] value = new byte[bytes];
		in.readFully(value);
		return value;
	}
}
