package org.l2jmobius.gameserver.phantoms.combat;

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

/** The bounded, content-addressed 054 projection of one approved 053 publication. */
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
	private static final int MAX_ROWS = 100_000;
	private static final int MAX_ACTIONS = 64;
	private static final int MAX_TOTAL_ACTIONS = 500_000;
	private static final Pattern SHA = Pattern.compile("[a-f0-9]{64}");
	private static final HexFormat HEX = HexFormat.of();

	record Header(String source, String stock, String artifacts, String inputs, String plan, String coverage, String launch,
		String terminalProof, String terminal, Instant started, Instant published, String sourcePublicationSha, int slots, int closed) { }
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

	private PhantomShotSimIndex(Header header, Map<Key, Lookup> entries, Set<Prefix> prefixes, int rowCount)
	{
		_header = header;
		_rowCount = rowCount;
		_entries = Map.copyOf(entries);
		_prefixes = Set.copyOf(prefixes);
	}

	Header header() { return _header; }
	int rowCount() { return _rowCount; }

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
			final Header header = readHeader(in);
			validateHeader(header);
			final int count = in.readInt();
			validateCount(header, count);
			int previous = -1, actionCount = 0;
			for (int i = 0; i < count; i++)
			{
				final Row row = readRow(in);
				previous = validateRow(header, row, previous);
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
			return new PhantomShotSimIndex(header, entries, prefixes, count);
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
		if (!root.isAbsolute() || !root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("SHOT_SIM_INDEX_OUTPUT_SCOPE"); }
		validateHeader(header);
		validateCount(header, rows.size());
		int previous = -1, actionCount = 0;
		for (Row row : rows)
		{
			previous = validateRow(header, row, previous);
			actionCount += row.actions().size();
			if (actionCount > MAX_TOTAL_ACTIONS) { throw new IOException("SHOT_SIM_INDEX_POLICY_BOUND"); }
		}
		final Path temp = Files.createTempFile(root, "shot-sim-", ".new");
		try
		{
			final var hash = sha256();
			try (var out = new DataOutputStream(new BufferedOutputStream(new DigestOutputStream(Files.newOutputStream(temp, LinkOption.NOFOLLOW_LINKS), hash))))
			{
				writeHeader(out, header);
				out.writeInt(rows.size());
				for (Row row : rows) { writeRow(out, row); }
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
			|| !LAUNCH.equals(header.launch()) || !START.equals(header.started()) || !isHash(header.terminalProof())
			|| !isHash(header.sourcePublicationSha()) || header.published().isBefore(header.started()) || header.published().isAfter(Instant.now())
			|| header.slots() != SLOTS || header.closed() < 0 || header.closed() > header.slots()
			|| !(switch (header.terminal())
			{
				case "COURSE_COMPLETE" -> header.closed() == header.slots();
			case "COURSE_BLOCK_CAP", "COURSE_DEADLINE", "COURSE_DISK_CAP" -> header.closed() < header.slots();
				default -> false;
			})) { throw new IOException("SHOT_SIM_INDEX_SOURCE_OR_TERMINAL_PIN"); }
	}

	private static void validateCount(Header header, int count) throws IOException
	{
		if (count < 0 || count > MAX_ROWS || count > header.closed() * 24) { throw new IOException("SHOT_SIM_INDEX_ROW_COUNT"); }
	}

	private static int validateRow(Header header, Row row, int previous) throws IOException
	{
		final Key key = row.key();
		if (row.ordinal() < 0 || row.ordinal() >= header.closed() || row.cell() < 0 || row.cell() >= 24
			|| row.rounds() != 8 && row.rounds() != 16 && row.rounds() != 32 && row.rounds() != 64
			|| row.paid() < 0 || row.paid() > row.rounds() || !isHash(row.frame()) || !isHash(row.witness())
			|| key.classId() < 0 || key.classId() > 65535 || key.level() < 1 || key.level() > 85 || key.weaponId() <= 0 || key.npcId() <= 0
			|| !isHash(key.mechanics()) || key.bands().hp() < 0 || key.bands().hp() > 1 || key.bands().mp() < 0 || key.bands().mp() > 1
			|| key.physical() != DirectShot.NONE && key.physical() != DirectShot.SS || key.magic() == DirectShot.SS
			|| !reserve(key.physical(), key.physicalItem(), key.physicalCost(), key.physicalCount())
			|| !reserve(key.magic(), key.magicItem(), key.magicCost(), key.magicCount())
			|| (row.paid() == 0) != (key.physical() == DirectShot.NONE && key.magic() == DirectShot.NONE)
			|| row.actions().size() < 2 || row.actions().size() > MAX_ACTIONS || row.actions().getFirst().id() != 0
			|| !row.actions().contains(row.preferred())) { throw new IOException("SHOT_SIM_INDEX_ROW"); }
		final int order = row.ordinal() * 24 + row.cell();
		if (order <= previous) { throw new IOException("SHOT_SIM_INDEX_ROW_ORDER"); }
		int previousAction = -1;
		for (Skill skill : row.actions())
		{
			if (skill.id() <= previousAction) { throw new IOException("SHOT_SIM_INDEX_ACTION_ORDER"); }
			previousAction = skill.id();
		}
		return order;
	}

	private static boolean reserve(DirectShot mode, int item, int cost, long count)
	{
		return mode == DirectShot.NONE ? item == 0 && cost == 0 && count == 0 : mode != null && item > 0 && cost > 0 && count == 4L * cost;
	}

	private static Header readHeader(DataInputStream in) throws IOException
	{
		if (!SCHEMA.equals(in.readUTF()) || !MODEL.equals(in.readUTF()) || !POLICY.equals(in.readUTF()))
		{ throw new IOException("SHOT_SIM_INDEX_SCHEMA"); }
		return new Header(HEX.formatHex(exact(in, 20)), readHash(in), readHash(in), readHash(in), readHash(in), readHash(in), readHash(in),
			readHash(in), in.readUTF(), Instant.ofEpochMilli(in.readLong()), Instant.ofEpochSecond(in.readLong(), in.readInt()), readHash(in),
			in.readInt(), in.readInt());
	}

	private static void writeHeader(DataOutputStream out, Header header) throws IOException
	{
		out.writeUTF(SCHEMA);
		out.writeUTF(MODEL);
		out.writeUTF(POLICY);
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

	private static Row readRow(DataInputStream in) throws IOException
	{
		final int classId = in.readUnsignedShort(), level = in.readUnsignedByte(), weapon = in.readInt(), npc = in.readInt();
		final String mechanics = readHash(in);
		final var physical = readMode(in.readUnsignedByte());
		final var magic = readMode(in.readUnsignedByte());
		final var key = new Key(classId, level, weapon, npc, mechanics, physical, magic, in.readInt(), in.readInt(), in.readLong(),
			in.readInt(), in.readInt(), in.readLong(), new Bands(in.readUnsignedByte(), in.readUnsignedByte()));
		final int ordinal = in.readUnsignedShort(), cell = in.readUnsignedByte(), rounds = in.readUnsignedByte(), paid = in.readUnsignedByte();
		final String frame = readHash(in), witness = readHash(in);
		final int count = in.readUnsignedByte(), preferred = in.readUnsignedByte();
		if (count < 2 || count > MAX_ACTIONS || preferred >= count) { throw new IOException("SHOT_SIM_INDEX_ACTION_COUNT"); }
		final var actions = new ArrayList<Skill>(count);
		for (int index = 0; index < count; index++) { actions.add(new Skill(in.readInt(), in.readInt(), in.readLong())); }
		return new Row(key, actions, actions.get(preferred), ordinal, cell, rounds, paid, frame, witness);
	}

	private static void writeRow(DataOutputStream out, Row row) throws IOException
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
		out.writeShort(row.ordinal());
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
