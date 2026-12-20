package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.CRC32C;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Forecast;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.NativeLink;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Stats;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeManifest.State;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeRun.Descriptor;

/**
 * Off-tick store. Reads the original immutable V2 segment chain and migrates it under the same
 * writer lock to checked runs with an independent logical commit ordinal.
 */
public final class PhantomCombatKnowledgeStore implements AutoCloseable
{
	public static final int BATCH_LIMIT = 4096;
	public static final int HOT_VIEW_LIMIT = 1024;
	static final String SHARED_CONTENT = "shared-simulation-v2.sha256";
	private static final String CONTENT = "content-v2.sha256";
	private static final String NATIVE_LINEAGE = "native-runtime-v2.lineage";
	private static final Pattern NATIVE_ENTRY = Pattern.compile("writer\\.lock|content-v2\\.sha256|native-runtime-v2\\.lineage"
		+ "|legacy-v1\\.archive|pending-v2\\.writing|[0-9]{6}\\.segment|packed-v2\\.control|packed-v2\\.manifest\\.[01]|sim049-last-good-[0-9a-f]{64}\\.tsv"
		+ "|packed-v2-[0-9]+\\.run|packed-v2-[-0-9a-f]{36}\\.(?:run|meta)\\.writing|runtime-status\\.json|runtime-status-[0-9]+\\.writing");
	// Normal projection scopes occupy only the low 32 bits. This row is never visible to a forecast.
	private static final long SHARED_PROOF_SCOPE = (1L << 32) | ((long) PhantomCombatKnowledge.SITUATION << 16)
		| ((long) Source.SIMULATED.ordinal() << 8);
	private static final long LINK_PROOF_SCOPE = 2L << 32 | (long) PhantomCombatKnowledge.SITUATION << 16;
	private static final int SEGMENT_LIMIT = 2048;
	private static final int MIGRATE_AT = 32;
	private static final int MERGE_FAN_IN = 8;
	private static final int CACHE_LIMIT = 24 * 1024 * 1024;
	private static final int MAGIC = 0x50434b32;
	private static final int HEADER = 24, TRAILER = 4;
	private static final int LEGACY_DIGEST = 32;
	private static final int NATIVE_MAGIC = 0x50434e01;
	private static final int NATIVE_LINEAGE_BYTES = Integer.BYTES + 2 * Long.BYTES + LEGACY_DIGEST + TRAILER;
	private static final int WATERMARK_SLOT = 16, WATERMARK_BYTES = WATERMARK_SLOT * 2;
	private static final int CONTROL_BYTES = WATERMARK_BYTES + LEGACY_DIGEST + TRAILER;
	private static final int STAT_BYTES = 44, ROW = Key.BYTES + STAT_BYTES;
	private static final int MAX_FILE = HEADER + TRAILER + BATCH_LIMIT * (Receipt.BYTES + PhantomCombatKnowledge.MAX_ROWS_PER_RECEIPT * ROW);

	public record Commit(int accepted, int duplicate) { }
	record NativeCommit(Commit commit, List<Sample> newSamples, boolean reconciled) { }
	public record Size(long segments, long ledgerBytes, long aggregateBytes, long framingBytes, long legacyBytes, long cacheBytes) { }
	public record Metrics(long logicalCommits, long revision, long receipts, long activeRuns, long activeBytes,
		long retainedBytes, long pageReads, long compactions, long compactionNanos) { }
	public record Generation(String contentFingerprint, UUID lineage, long revision, long logicalCommits) { }
	public record Query(Source source, long profile, Skill skill, Context context, int decisionShots)
	{
		public Query(Source source, long profile, Skill skill, Context context)
		{
			this(source, profile, skill, context, -1);
		}

		public Query
		{
			Objects.requireNonNull(source);
			Objects.requireNonNull(skill);
			Objects.requireNonNull(context);
			if (source == Source.LEGACY_V1) { throw new IllegalArgumentException("Use exact V1 lookup"); }
		}
	}
	public enum HotStatus { HIT, UNKNOWN, STALE, UNAVAILABLE, INSUFFICIENT }
	public record HotAnswer(HotStatus status, Forecast forecast, long knownMisses) { }

	/** Materialized off-tick. Hot lookup touches only the immutable view and a caller-supplied generation. */
	public static final class HotView
	{
		private final Generation _generation;
		private final Map<Query, Stats[]> _stats;

		private HotView(Generation generation, Map<Query, Stats[]> stats)
		{
			_generation = generation;
			_stats = Map.copyOf(stats);
		}

		public Generation generation() { return _generation; }
		public int entries() { return _stats.size(); }

		public HotAnswer lookup(Query query, Generation current, double stock, long now)
		{
			return lookup(query, current, stock, now, false);
		}

		HotAnswer nativeDecision(Query query, Generation current, double stock, long now)
		{
			return lookup(query, current, stock, now, true);
		}

		private HotAnswer lookup(Query query, Generation current, double stock, long now, boolean decision)
		{
			validateForecast(stock, now);
			if (current == null) { return fallback(HotStatus.UNAVAILABLE, stock, now); }
			if (!_generation.equals(current)) { return fallback(HotStatus.STALE, stock, now); }
			final var stats = _stats.get(query);
			if (stats == null) { return fallback(HotStatus.UNKNOWN, stock, now); }
			final long misses = stats.length > PhantomCombatKnowledge.LAYERS
				&& stats[PhantomCombatKnowledge.LAYERS].latest() <= now ? stats[PhantomCombatKnowledge.LAYERS].count() : 0;
			if (stats[PhantomCombatKnowledge.PRIOR].count() == 0)
			{ return new HotAnswer(HotStatus.UNKNOWN, PhantomCombatKnowledge.forecast(EMPTY_STATS, stock, now), misses); }
			if (stats[PhantomCombatKnowledge.PRIOR].latest() > now) { return fallback(HotStatus.UNAVAILABLE, stock, now); }
			if (decision && !PhantomCombatKnowledge.supportsNativeDecision(stats[PhantomCombatKnowledge.PRIOR], now))
			{ return new HotAnswer(HotStatus.INSUFFICIENT, PhantomCombatKnowledge.forecast(stats, stock, now), misses); }
			return new HotAnswer(HotStatus.HIT, PhantomCombatKnowledge.forecast(stats, stock, now), misses);
		}

		private static HotAnswer fallback(HotStatus status, double stock, long now)
		{
			return new HotAnswer(status, PhantomCombatKnowledge.forecast(EMPTY_STATS, stock, now), 0);
		}
	}

	private static final Stats[] EMPTY_STATS = new Stats[PhantomCombatKnowledge.LAYERS];
	static { Arrays.fill(EMPTY_STATS, Stats.EMPTY); }
	enum PublishPoint { BEFORE_MOVE, AFTER_RENAME, AFTER_MOVE, COMPACT_BEFORE_WRITE, COMPACT_AFTER_FILES,
		COMPACT_BEFORE_PUBLISH, COMPACT_AFTER_PUBLISH, COMPACT_BEFORE_RETIRE, COMPACT_AFTER_RETIRE }
	@FunctionalInterface interface PublishHook { void reach(PublishPoint point) throws IOException; }

	private record Segment(Path path, int receipts, int rows, int contentBytes, int crc,
		Filter receiptFilter, Filter rowFilter) { }
	private record Watermark(long generation, int segmentCrc) { }
	private record NativeLineage(UUID id, String legacyHash) { }

	record Receipt(long bootHigh, long bootLow, long owner, long epoch, long target, long spawn, long skill)
		implements Comparable<Receipt>
	{
		static final int BYTES = 56;

		static Receipt of(Sample sample)
		{
			return of(sample.source, sample.episode, sample.skill);
		}

		static Receipt of(Source source, Episode episode, Skill skill)
		{
			return new Receipt(episode.boot().getMostSignificantBits(), episode.boot().getLeastSignificantBits(),
				PhantomCombatKnowledge.pair(source.ordinal(), episode.actor()), episode.epoch(),
				PhantomCombatKnowledge.pair(episode.target(), episode.instance()), episode.spawn(),
				skill.kind() == PhantomCombatKnowledge.ActionKind.BASIC_ATTACK
					? Long.MIN_VALUE | skill.definition() : PhantomCombatKnowledge.pair(skill.id(), skill.rank()));
		}

		void write(ByteBuffer bytes)
		{
			bytes.putLong(bootHigh).putLong(bootLow).putLong(owner).putLong(epoch).putLong(target).putLong(spawn).putLong(skill);
		}

		static Receipt read(ByteBuffer bytes, int offset)
		{
			return new Receipt(bytes.getLong(offset), bytes.getLong(offset + 8), bytes.getLong(offset + 16),
				bytes.getLong(offset + 24), bytes.getLong(offset + 32), bytes.getLong(offset + 40), bytes.getLong(offset + 48));
		}

		int source() { return (int) (owner >>> 32); }

		boolean valid()
		{
			return (source() == Source.NATIVE.ordinal() || source() == Source.SIMULATED.ordinal())
				&& (int) owner > 0 && epoch > 0 && (int) (target >>> 32) > 0 && spawn > 0
				&& (skill < 0 ? skill != Long.MIN_VALUE : (int) (skill >>> 32) > 0 && (int) skill > 0);
		}

		@Override
		public int compareTo(Receipt other)
		{
			int c = Long.compare(bootHigh, other.bootHigh);
			if (c == 0) { c = Long.compare(bootLow, other.bootLow); }
			if (c == 0) { c = Long.compare(owner, other.owner); }
			if (c == 0) { c = Long.compare(epoch, other.epoch); }
			if (c == 0) { c = Long.compare(target, other.target); }
			if (c == 0) { c = Long.compare(spawn, other.spawn); }
			return c != 0 ? c : Long.compare(skill, other.skill);
		}
	}

	/** Only a read accelerator. Positives always use the sorted authoritative records. */
	static final class Filter
	{
		private final BitSet _bits;
		private final int _mask;

		Filter(long count)
		{
			final int bits = (int) Math.clamp(count * 24, 64, 2L * 1024 * 1024);
			final int capacity = Integer.highestOneBit(bits - 1) << 1;
			_bits = new BitSet(capacity);
			_mask = capacity - 1;
		}

		private static long mix(long h)
		{
			h = (h ^ (h >>> 33)) * 0xff51afd7ed558ccdL;
			return (h ^ (h >>> 33)) * 0xc4ceb9fe1a85ec53L;
		}

		void add(long hash)
		{
			final long h = mix(hash);
			_bits.set((int) h & _mask);
			_bits.set((int) (h >>> 21) & _mask);
			_bits.set((int) (h >>> 42) & _mask);
		}

		boolean maybe(long hash)
		{
			final long h = mix(hash);
			return _bits.get((int) h & _mask) && _bits.get((int) (h >>> 21) & _mask) && _bits.get((int) (h >>> 42) & _mask);
		}
	}

	private final Path _directory;
	private final FileChannel _lockChannel;
	private final FileLock _lock;
	private final List<Segment> _segments = new ArrayList<>();
	private final LinkedHashMap<Path, ByteBuffer> _cache = new LinkedHashMap<>(16, .75f, true);
	private final PublishHook _hook;
	private final String _content;
	private final byte[] _contentBytes;
	private final boolean _readOnly, _sharedSimulation, _nativeRuntime;
	private final UUID _unpackedLineage = UUID.randomUUID();
	private volatile Generation _generation;
	private final PhantomCombatKnowledgeRun.Cache _pages = new PhantomCombatKnowledgeRun.Cache();
	private PhantomCombatKnowledgeManifest _manifest;
	private State _state, _previous;
	private List<PhantomCombatKnowledgeRun> _runs = List.of();
	private Watermark _oldWatermark;
	private boolean _oldRetired;
	private long _compactions, _compactionNanos, _manifestBytes;
	private int _cachedBytes;
	private volatile String _fault;
	private volatile boolean _closed;
	private PhantomCombatLegacyKnowledge.Snapshot _legacy;
	private NativeLineage _nativeLineage;

	public PhantomCombatKnowledgeStore(Path directory, String content) throws IOException
	{
		this(directory, content, _ -> { });
	}

	PhantomCombatKnowledgeStore(Path directory, String content, PublishHook hook) throws IOException
	{
		this(directory, content, hook, false, false, false);
	}

	static PhantomCombatKnowledgeStore readOnly(Path directory, String content) throws IOException
	{
		return new PhantomCombatKnowledgeStore(directory, content, _ -> { }, true, false, false);
	}

	static PhantomCombatKnowledgeStore sharedSimulation(Path directory, String content) throws IOException
	{
		return sharedSimulation(directory, content, _ -> { });
	}

	static PhantomCombatKnowledgeStore sharedSimulation(Path directory, String content, PublishHook hook) throws IOException
	{
		return new PhantomCombatKnowledgeStore(directory, content, hook, false, true, false);
	}

	static PhantomCombatKnowledgeStore readOnlySharedSimulation(Path directory, String content) throws IOException
	{
		return new PhantomCombatKnowledgeStore(directory, content, _ -> { }, true, true, false);
	}

	static PhantomCombatKnowledgeStore openNative(Path directory, String content) throws IOException
	{
		return openNative(directory, content, _ -> { });
	}

	static PhantomCombatKnowledgeStore openNative(Path directory, String content, PublishHook hook) throws IOException
	{
		return new PhantomCombatKnowledgeStore(directory, content, hook, false, false, true);
	}

	private PhantomCombatKnowledgeStore(Path directory, String content, PublishHook hook, boolean readOnly, boolean sharedSimulation,
		boolean nativeRuntime) throws IOException
	{
		if (content == null || !content.matches("[0-9a-f]{64}")) { throw new IllegalArgumentException("Invalid content fingerprint"); }
		_content = content;
		_contentBytes = HexFormat.of().parseHex(content);
		_hook = hook;
		_readOnly = readOnly;
		_sharedSimulation = sharedSimulation;
		_nativeRuntime = nativeRuntime;
		if (_nativeRuntime) { validateNativeDirectory(directory, _contentBytes); }
		_directory = readOnly ? directory.toRealPath() : Files.createDirectories(directory.toAbsolutePath().normalize()).toRealPath();
		if (_nativeRuntime && !_directory.equals(directory.toAbsolutePath().normalize()))
		{ throw new IOException("The native V2 destination changed while opening it"); }
		_lockChannel = FileChannel.open(_directory.resolve("writer.lock"), readOnly
			? Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
			: Set.of(StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS));
		FileLock lock = null;
		try
		{
			lock = _lockChannel.tryLock(0, Long.MAX_VALUE, readOnly);
			if (lock == null) { throw new IOException("Combat knowledge store already has a writer"); }
			_nativeLineage = readNativeLineage();
			final var watermark = openWatermark();
			_oldWatermark = watermark;
			final var legacyHash = readLegacyPin();
			if (_nativeLineage != null && !Objects.equals(_nativeLineage.legacyHash(), legacyHash))
			{ throw new IOException("Native V2 lineage differs from the durable V1 pin"); }
			if (_nativeLineage != null && legacyHash == null && Files.exists(_directory.resolve("legacy-v1.archive"), LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("Native V2 empty lineage unexpectedly has a V1 archive"); }
			openContent(readOnly || watermark.generation() != 0 || legacyHash != null || _nativeLineage != null);
			if ((readOnly || sharedSimulation) && (_nativeLineage != null || legacyHash != null
				|| Files.exists(_directory.resolve("legacy-v1.archive"), LinkOption.NOFOLLOW_LINKS)))
			{ throw new IOException("Scalar training cannot open a native store or V1 archive"); }
			if (!readOnly && !sharedSimulation) { loadLegacy(legacyHash, !_nativeRuntime); }
			load(watermark);
			if (_nativeRuntime && _fault == null && _legacy != null && legacyHash == null)
			{ pinLegacy(HexFormat.of().parseHex(_legacy.sha256())); }
			refreshGeneration();
		}
		catch (IOException | RuntimeException e)
		{
			try { _lockChannel.close(); }
			catch (IOException closeError) { e.addSuppressed(closeError); }
			if (_nativeRuntime && e instanceof OverlappingFileLockException)
			{ throw new IOException("Combat knowledge store already has a writer", e); }
			throw e;
		}
		_lock = lock;
	}

	private static void checkCatalogue(Path file, byte[] requested) throws IOException
	{
		final byte[] stored = boundedRead(file, requested.length, requested.length).array();
		if (!Arrays.equals(requested, stored))
		{
			throw new IOException("Incompatible V2 catalogue generation stored=" + HexFormat.of().formatHex(stored)
				+ " requested=" + HexFormat.of().formatHex(requested));
		}
	}

	private static void validateNativeDirectory(Path directory, byte[] content) throws IOException
	{
		if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) { return; }
		final boolean hasContent = Files.isRegularFile(directory.resolve(CONTENT), LinkOption.NOFOLLOW_LINKS);
		if (hasContent && !Files.isRegularFile(directory.resolve("writer.lock"), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("Native V2 writer control is missing"); }
		if (hasContent) { checkCatalogue(directory.resolve(CONTENT), content); }
		if (Files.exists(directory.resolve("runtime-status.json"), LinkOption.NOFOLLOW_LINKS)
			&& !Files.isRegularFile(directory.resolve(NATIVE_LINEAGE), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("Native V2 lineage marker is missing"); }
		try (var entries = Files.newDirectoryStream(directory))
		{
			for (Path entry : entries)
			{
				final String name = entry.getFileName().toString();
				if (!NATIVE_ENTRY.matcher(name).matches() || !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)
					|| (!hasContent && !name.equals("writer.lock") && !name.equals("pending-v2.writing")))
				{ throw new IOException("Unrelated or incomplete native V2 directory entry: " + name); }
			}
		}
	}

	private NativeLineage readNativeLineage() throws IOException
	{
		final var path = _directory.resolve(NATIVE_LINEAGE);
		if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) { return null; }
		final var bytes = boundedRead(path, NATIVE_LINEAGE_BYTES, NATIVE_LINEAGE_BYTES);
		if (bytes.getInt() != NATIVE_MAGIC || bytes.getInt(NATIVE_LINEAGE_BYTES - TRAILER) != checksum(bytes))
		{ throw new IOException("Invalid native V2 lineage marker"); }
		final var id = new UUID(bytes.getLong(), bytes.getLong());
		final var sha256 = new byte[LEGACY_DIGEST];
		bytes.get(sha256);
		return new NativeLineage(id, Arrays.equals(sha256, new byte[LEGACY_DIGEST]) ? null : HexFormat.of().formatHex(sha256));
	}

	private boolean nativeOnly() { return _nativeRuntime || _nativeLineage != null; }

	private Watermark openWatermark() throws IOException
	{
		if (!_readOnly && _lockChannel.size() == 0 && !Files.exists(_directory.resolve(CONTENT), LinkOption.NOFOLLOW_LINKS)
			&& !Files.exists(_directory.resolve(SHARED_CONTENT), LinkOption.NOFOLLOW_LINKS))
		{
			// Create both slots before publishing any segments. Later forces update existing file data.
			final var record = ByteBuffer.allocate(CONTROL_BYTES);
			putWatermark(record, new Watermark(0, 0));
			record.rewind();
			while (record.hasRemaining()) { _lockChannel.write(record); }
			_lockChannel.force(true);
		}
		if (_lockChannel.size() != CONTROL_BYTES) { throw new IOException("Invalid V2 commit watermark length"); }
		final var record = readControl(0, WATERMARK_BYTES);
		Watermark newest = null;
		for (int slot = 0; slot < 2; slot++)
		{
			final int offset = slot * WATERMARK_SLOT;
			final long generation = record.getLong(offset);
			final int segmentCrc = record.getInt(offset + 8);
			final var crc = new CRC32C();
			crc.update(record.array(), offset, WATERMARK_SLOT - TRAILER);
			if (record.getInt(offset + 12) != (int) crc.getValue() || generation < 0 || generation > SEGMENT_LIMIT
				|| (generation != 0 && (generation & 1) != slot)) { continue; }
			if (newest != null && Math.abs(newest.generation() - generation) != 1)
			{ throw new IOException("Discontinuous V2 commit watermark"); }
			if (newest == null || newest.generation() < generation) { newest = new Watermark(generation, segmentCrc); }
		}
		if (newest == null) { throw new IOException("Invalid V2 commit watermark checksum"); }
		return newest;
	}

	private static void putWatermark(ByteBuffer record, Watermark watermark)
	{
		record.putLong(watermark.generation()).putInt(watermark.segmentCrc());
		final var crc = new CRC32C();
		crc.update(record.array(), 0, WATERMARK_SLOT - TRAILER);
		record.putInt((int) crc.getValue());
	}

	private void recordCommit(long generation, int segmentCrc) throws IOException
	{
		final var record = ByteBuffer.allocate(WATERMARK_SLOT);
		putWatermark(record, new Watermark(generation, segmentCrc));
		_lockChannel.position((generation & 1) * WATERMARK_SLOT);
		record.rewind();
		while (record.hasRemaining()) { _lockChannel.write(record); }
		_lockChannel.force(true);
	}

	private ByteBuffer readControl(int offset, int length) throws IOException
	{
		_lockChannel.position(offset);
		final var bytes = ByteBuffer.allocate(length);
		while (bytes.hasRemaining())
		{
			if (_lockChannel.read(bytes) < 0) { throw new IOException("Truncated V2 control file"); }
		}
		return bytes.rewind();
	}

	private String readLegacyPin() throws IOException
	{
		final var record = readControl(WATERMARK_BYTES, LEGACY_DIGEST + TRAILER);
		if (Arrays.equals(record.array(), new byte[LEGACY_DIGEST + TRAILER])) { return null; }
		final var crc = new CRC32C();
		crc.update(record.array(), 0, LEGACY_DIGEST);
		if (record.getInt(LEGACY_DIGEST) != (int) crc.getValue()) { throw new IOException("Invalid V1 lineage pin"); }
		return HexFormat.of().formatHex(record.array(), 0, LEGACY_DIGEST);
	}

	private void pinLegacy(byte[] sha256) throws IOException
	{
		final var crc = new CRC32C();
		crc.update(sha256);
		final var record = ByteBuffer.allocate(LEGACY_DIGEST + TRAILER);
		record.put(sha256).putInt((int) crc.getValue()).rewind();
		_lockChannel.position(WATERMARK_BYTES);
		while (record.hasRemaining()) { _lockChannel.write(record); }
		_lockChannel.force(true);
	}

	private void openContent(boolean hasCommittedData) throws IOException
	{
		if (Files.exists(_directory.resolve(_sharedSimulation ? CONTENT : SHARED_CONTENT), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("Incompatible V2 evidence mode"); }
		final var file = _directory.resolve(_sharedSimulation ? SHARED_CONTENT : CONTENT);
		if (Files.exists(file, LinkOption.NOFOLLOW_LINKS))
		{
			checkCatalogue(file, _contentBytes);
		}
		else
		{
			try (var segments = Files.newDirectoryStream(_directory, "*.segment"))
			{
				if (hasCommittedData || segments.iterator().hasNext() || Files.exists(_directory.resolve("legacy-v1.archive"), LinkOption.NOFOLLOW_LINKS))
				{ throw new IOException("V2 catalogue generation is missing"); }
			}
			publish(file, ByteBuffer.wrap(_contentBytes), false);
		}
	}

	private void loadLegacy(String legacyHash, boolean repairPin) throws IOException
	{
		final var archive = _directory.resolve("legacy-v1.archive");
		if (Files.exists(archive, LinkOption.NOFOLLOW_LINKS))
		{
			final var saved = boundedRead(archive, LEGACY_DIGEST + 40, LEGACY_DIGEST + 16 * 1024 * 1024);
			final byte[] hash = new byte[LEGACY_DIGEST];
			saved.get(hash);
			final byte[] raw = new byte[saved.remaining()];
			saved.get(raw);
			_legacy = PhantomCombatLegacyKnowledge.archive(raw).snapshot();
			if (!HexFormat.of().formatHex(hash).equals(_legacy.sha256())) { throw new IOException("V1 archive provenance mismatch"); }
			if (legacyHash == null)
			{
				if (repairPin) { pinLegacy(hash); }
			}
			else if (!_legacy.sha256().equals(legacyHash)) { throw new IOException("V1 archive differs from durable lineage pin"); }
		}
		else if (legacyHash != null) { throw new IOException("Committed V1 archive is missing"); }
	}

	private void load(Watermark watermark) throws IOException
	{
		String packedFault = null;
		try
		{
			_manifest = PhantomCombatKnowledgeManifest.open(_directory, _contentBytes);
			if (_manifest != null)
			{
				if (_nativeLineage != null && !_nativeLineage.id().equals(_manifest.lineage()))
				{ throw new IOException("Packed V2 generation differs from the native lineage"); }
				final var candidates = _manifest.candidates();
				if (candidates.uncertain()) { packedFault = "Missing or invalid committed V2 generation manifest"; }
				if (candidates.newest() != null)
				{
					final var verified = new HashMap<Long, PhantomCombatKnowledgeRun>();
					try
					{
						_runs = verify(candidates.newest(), verified);
						_state = candidates.newest();
					}
					catch (IOException e) { packedFault = e.getMessage(); }
					if (candidates.previous() != null)
					{
						try
						{
							final var previousRuns = verify(candidates.previous(), verified);
							if (_state == null)
							{
								_state = candidates.previous();
								_runs = previousRuns;
							}
							else { _previous = candidates.previous(); }
						}
						catch (IOException e) { if (packedFault == null) { packedFault = "Invalid retained V2 generation: " + e.getMessage(); } }
					}
				}
			}
		}
		catch (IOException e) { packedFault = e.getMessage(); }
		if (_state == null)
		{
			loadOld(watermark, packedFault == null && !_readOnly);
			if (packedFault != null && _segments.isEmpty()) { throw new IOException("No checked V2 generation is readable: " + packedFault); }
		}
		if (packedFault != null) { _fault = packedFault; }
		if (!_readOnly && _fault == null && _manifest != null)
		{
			if (_state != null) { _manifest.confirm(_state); }
			_manifest.discardStaging();
			retireRuns();
			retireOld();
		}
		_manifestBytes = manifestBytes();
	}

	private List<PhantomCombatKnowledgeRun> verify(State state, HashMap<Long, PhantomCombatKnowledgeRun> verified) throws IOException
	{
		final var runs = new ArrayList<PhantomCombatKnowledgeRun>(state.runs().size());
		for (Descriptor d : state.runs())
		{
			var run = verified.get(d.id());
			if (run == null)
			{
				run = verify(d);
				verified.put(d.id(), run);
			}
			else if (!run.descriptor().equals(d)) { throw new IOException("Conflicting V2 run membership"); }
			runs.add(run);
		}
		return List.copyOf(runs);
	}

	private PhantomCombatKnowledgeRun verify(Descriptor d) throws IOException
	{
		return PhantomCombatKnowledgeRun.verify(PhantomCombatKnowledgeRun.path(_directory, d.id()), d, _manifest.lineage(), _contentBytes,
			PhantomCombatKnowledgeManifest.DISK_BUDGET, _pages, nativeOnly());
	}

	private void loadOld(Watermark watermark, boolean recover) throws IOException
	{
		final var files = new ArrayList<Path>();
		try (var paths = Files.newDirectoryStream(_directory, "*.segment"))
		{
			for (Path path : paths)
			{
				if (files.size() == SEGMENT_LIMIT) { throw new IOException("V2 segment inventory limit exceeded"); }
				files.add(path);
			}
		}
		files.sort(null);
		for (Path file : files)
		{
			try
			{
				final long generation = _segments.size() + 1L;
				if (!file.equals(segmentPath((int) generation)) || generation > watermark.generation() + 1)
				{ throw new IOException("Missing or invalid V2 segment generation"); }
				final var bytes = boundedRead(file, HEADER + TRAILER, MAX_FILE);
				if (!recover && generation > watermark.generation())
				{
					if (_readOnly) { throw new IOException("Unconfirmed isolated V2 segment"); }
					break;
				}
				final var segment = validate(file, bytes, generation);
				if (generation == watermark.generation() && segment.crc() != watermark.segmentCrc())
				{ throw new IOException("V2 segment differs from committed watermark"); }
				_segments.add(segment);
			}
			catch (IOException e)
			{
				_fault = file.getFileName() + ": " + e.getMessage();
				break;
			}
		}
		if (_fault == null && _segments.size() < watermark.generation())
		{
			_fault = "A committed V2 segment is missing";
		}
		if (_fault == null && _segments.size() > watermark.generation())
		{
			recordCommit(_segments.size(), _segments.getLast().crc());
			_oldWatermark = new Watermark(_segments.size(), _segments.getLast().crc());
		}
	}

	private Segment validate(Path path, ByteBuffer bytes, long expectedGeneration) throws IOException
	{
		final long generation = bytes.getLong(8);
		final int receipts = bytes.getInt(16), rows = bytes.getInt(20);
		if (bytes.getInt(0) != MAGIC || bytes.getInt(4) != PhantomCombatKnowledge.SCHEMA || generation != expectedGeneration
			|| receipts < 1 || receipts > BATCH_LIMIT || rows < 1 || rows > receipts * PhantomCombatKnowledge.MAX_ROWS_PER_RECEIPT
			|| bytes.capacity() != HEADER + receipts * Receipt.BYTES + rows * ROW + TRAILER)
		{ throw new IOException("Invalid V2 segment format"); }
		final int crc = checksum(bytes);
		if (crc != bytes.getInt(bytes.capacity() - TRAILER)) { throw new IOException("V2 segment CRC32C mismatch"); }
		final var knownReceipts = new Filter(receipts);
		Receipt previousReceipt = null;
		for (int i = 0; i < receipts; i++)
		{
			final var receipt = Receipt.read(bytes, HEADER + i * Receipt.BYTES);
			if (nativeOnly() && (!receipt.valid() || receipt.source() != Source.NATIVE.ordinal()))
			{ throw new IOException("Native V2 store contains foreign receipts"); }
			if (previousReceipt != null && previousReceipt.compareTo(receipt) >= 0) { throw new IOException("Invalid V2 ledger ordering"); }
			knownReceipts.add(receipt.hashCode());
			previousReceipt = receipt;
		}
		final var knownKeys = new Filter(rows);
		Key previousKey = null;
		for (int i = 0; i < rows; i++)
		{
			final int offset = HEADER + receipts * Receipt.BYTES + i * ROW;
			final var key = Key.read(bytes, offset);
			final var stats = readStats(bytes, offset + Key.BYTES);
			if (nativeOnly() && ((key.scope() >>> 8) & 0xff) != Source.NATIVE.ordinal())
			{ throw new IOException("Native V2 store contains foreign aggregates"); }
			if ((previousKey != null && previousKey.compareTo(key) >= 0) || stats.count() <= 0 || stats.count() > receipts
				|| !(stats.weight() > 0 && stats.weight() <= Math.nextUp((double) stats.count()))
				|| !(Math.abs(stats.sum()) <= Math.nextUp(stats.weight() / 2)) || !(stats.squares() >= 0 && stats.squares() <= Math.nextUp(stats.weight() / 4))
				|| !(stats.observed() > 0 && Double.isFinite(stats.observed())) || stats.latest() <= 0)
			{ throw new IOException("Invalid V2 aggregate"); }
			knownKeys.add(key.hashCode());
			previousKey = key;
		}
		return new Segment(path, receipts, rows, bytes.capacity(), crc, knownReceipts, knownKeys);
	}

	public synchronized String fault() { return _fault; }
	public String contentFingerprint() { return _content; }

	public synchronized boolean importLegacy(Path source) throws IOException
	{
		writable();
		if (_sharedSimulation) { throw new IOException("Shared simulation does not import V1"); }
		return importLegacy(PhantomCombatLegacyKnowledge.archive(source));
	}

	private boolean importLegacy(PhantomCombatLegacyKnowledge.Archive archive) throws IOException
	{
		if (_legacy != null)
		{
			if (!_legacy.sha256().equals(archive.snapshot().sha256())) { throw new IOException("V1 snapshot lineage differs"); }
			return false;
		}
		if (_nativeLineage != null) { throw new IOException("Native V2 lineage was initialized without a V1 archive"); }
		final var packed = ByteBuffer.allocate(LEGACY_DIGEST + archive.data().length);
		final var digest = HexFormat.of().parseHex(archive.snapshot().sha256());
		packed.put(digest).put(archive.data()).rewind();
		publish(_directory.resolve("legacy-v1.archive"), packed, false);
		try { pinLegacy(digest); }
		catch (IOException e)
		{
			_fault = "V1 archive publication uncertain; reopen required";
			throw e;
		}
		_legacy = archive.snapshot();
		return true;
	}

	/** Pins the exact checkpoint already selected by V1, before native admission is made available. */
	synchronized String initializeNativeRuntime(byte[] selectedV1, boolean invalidV1) throws IOException
	{
		writable();
		if (!_nativeRuntime) { throw new IOException("V2 store was not opened for the native runtime"); }
		if (invalidV1) { throw new IOException("Neither V1 checkpoint could be loaded"); }
		if (_nativeLineage != null) { return _legacy == null ? "EMPTY_BOOTSTRAP" : "PINNED"; }
		final boolean imported = _legacy == null && selectedV1 != null && importLegacy(PhantomCombatLegacyKnowledge.archive(selectedV1));
		final UUID id = _manifest == null ? _unpackedLineage : _manifest.lineage();
		final var marker = ByteBuffer.allocate(NATIVE_LINEAGE_BYTES);
		marker.putInt(NATIVE_MAGIC).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
		marker.put(_legacy == null ? new byte[LEGACY_DIGEST] : HexFormat.of().parseHex(_legacy.sha256()));
		marker.putInt(checksum(marker)).rewind();
		publish(_directory.resolve(NATIVE_LINEAGE), marker, false);
		_nativeLineage = new NativeLineage(id, _legacy == null ? null : _legacy.sha256());
		refreshGeneration();
		return imported ? "IMPORTED" : _legacy == null ? "EMPTY_BOOTSTRAP" : "PINNED";
	}

	synchronized UUID nativeLineage() { return _nativeLineage == null ? null : _nativeLineage.id(); }

	public synchronized PhantomCombatLegacyKnowledge.Snapshot legacy() { return _legacy; }

	public synchronized long receiptCount()
	{
		return _state == null ? _segments.stream().mapToLong(Segment::receipts).sum()
			: _state.runs().stream().mapToLong(Descriptor::receipts).sum();
	}

	synchronized boolean hasReceipt(Receipt receipt) throws IOException
	{
		requireOpen();
		if (_fault != null) { throw new IOException("Exact receipt audit requires a healthy V2 store"); }
		return contains(receipt);
	}

	/** Streams this boot/source range, in exact receipt order, under the existing writer lock. */
	synchronized void visitReceipts(UUID boot, Source source, PhantomCombatKnowledgeRun.ReceiptVisitor visitor) throws IOException
	{
		requireOpen();
		if (_fault != null) { throw new IOException("Exact receipt audit requires a healthy V2 store"); }
		final long high = boot.getMostSignificantBits(), low = boot.getLeastSignificantBits();
		final var first = new Receipt(high, low, (long) source.ordinal() << 32, 0, 0, 0, 0);
		final var end = new Receipt(high, low, (long) (source.ordinal() + 1) << 32, 0, 0, 0, 0);
		final var inputs = new ArrayList<PhantomCombatKnowledgeRun.Input>();
		if (_state != null)
		{
			for (PhantomCombatKnowledgeRun run : _runs) { inputs.add(run.ledger(_pages, false)); }
		}
		else
		{
			for (Segment segment : _segments)
			{
				inputs.add(PhantomCombatKnowledgeRun.oldInput(segment.path(), HEADER, segment.receipts(), Receipt.BYTES,
					_pages, contents(segment)));
			}
		}
		PhantomCombatKnowledgeRun.visitReceipts(inputs, first, end, visitor);
	}

	synchronized void verifyIsolatedAggregates(Map<Key, Stats> expected) throws IOException
	{
		requireOpen();
		if (!_readOnly || _fault != null) { throw new IOException("Aggregate proof requires a verified isolated reader"); }
		final var actual = new HashMap<Key, Stats>();
		if (_state != null)
		{
			for (PhantomCombatKnowledgeRun run : _runs)
			{
				final var rows = run.rows(_pages, false);
				for (long index = 0; index < rows.count(); index++)
				{
					final var position = rows.at(index);
					final var row = PhantomCombatKnowledgeRun.aggregate(position.bytes(), position.offset());
					mergeProofRow(expected, actual, row.key(), row.stats());
				}
			}
		}
		else
		{
			for (Segment segment : _segments)
			{
				final var bytes = contents(segment);
				final int offset = HEADER + segment.receipts() * Receipt.BYTES;
				for (int index = 0; index < segment.rows(); index++)
				{
					final int position = offset + index * ROW;
					mergeProofRow(expected, actual, Key.read(bytes, position), readStats(bytes, position + Key.BYTES));
				}
			}
		}
		if (!actual.keySet().equals(expected.keySet())) { throw new IOException("Missing isolated V2 aggregate keys"); }
		for (var row : actual.entrySet())
		{
			final Stats found = row.getValue(), replay = expected.get(row.getKey());
			if (found.count() != replay.count() || found.latest() != replay.latest() || !sameMoment(found.weight(), replay.weight())
				|| !sameMoment(found.sum(), replay.sum()) || !sameMoment(found.squares(), replay.squares())
				|| !sameMoment(found.observed(), replay.observed()))
			{ throw new IOException("Isolated outcomes do not reproduce the V2 aggregate moments"); }
		}
	}

	private static void mergeProofRow(Map<Key, Stats> expected, Map<Key, Stats> actual, Key key, Stats stats) throws IOException
	{
		if (!expected.containsKey(key)) { throw new IOException("Unproven isolated V2 aggregate key"); }
		actual.merge(key, stats, Stats::plus);
	}

	private static boolean sameMoment(double left, double right)
	{
		return Math.abs(left - right) <= 1e-12 * Math.max(1, Math.max(Math.abs(left), Math.abs(right)));
	}

	public synchronized Commit append(List<Sample> batch) throws IOException
	{
		return append(batch, null, null);
	}

	synchronized Commit appendShared(List<Sample> batch, String proof) throws IOException
	{
		if (proof == null || !proof.matches("[0-9a-f]{64}")) { throw new IllegalArgumentException("Missing shared batch pin"); }
		return append(batch, proof, null);
	}

	synchronized NativeCommit appendNative(List<Sample> batch) throws IOException
	{
		final long before = receiptCount();
		final var confirmed = new ArrayList<Sample>();
		final Commit commit;
		try { commit = append(batch, null, confirmed); }
		catch (IOException e)
		{
			// The single writer exposes a new receipt count only after the durable commit pin.
			// Compaction preserves receipts. A renamed but unconfirmed batch cannot reach this path.
			if (confirmed.isEmpty() || receiptCount() - before != confirmed.size()) { throw e; }
			return new NativeCommit(new Commit(confirmed.size(), batch.size() - confirmed.size()), List.copyOf(confirmed), true);
		}
		return new NativeCommit(commit, List.copyOf(confirmed), false);
	}

	private Commit append(List<Sample> batch, String proof, List<Sample> acceptedSamples) throws IOException
	{
		writable();
		if (_sharedSimulation != (proof != null)) { throw new IOException("Incompatible V2 evidence mode"); }
		if (_nativeRuntime && _nativeLineage == null) { throw new IOException("Native V2 lineage is not initialized"); }
		if (batch.size() > BATCH_LIMIT) { throw new IllegalArgumentException("V2 batch exceeds admission limit"); }
		final var receipts = new TreeSet<Receipt>();
		final var rows = new TreeMap<Key, Stats>();
		int duplicates = 0;
		for (Sample sample : batch)
		{
			if ((nativeOnly() || acceptedSamples != null) && sample.source != Source.NATIVE)
			{ throw new IOException("Native V2 store only accepts native evidence"); }
			if (_sharedSimulation ? sample.source != Source.SIMULATED || sample.profile != 0 : sample.profile == 0)
			{ throw new IOException("Evidence does not belong to this training store"); }
			final var receipt = Receipt.of(sample);
			if (receipts.contains(receipt) || contains(receipt)) { duplicates++; continue; }
			receipts.add(receipt);
			accumulate(rows, sample, _sharedSimulation);
			if (sample.nativeLink != null) { writeNativeLink(rows, receipt, sample.nativeLink, sample.time); }
			if (acceptedSamples != null) { acceptedSamples.add(sample); }
		}
		if (_sharedSimulation && duplicates != 0) { throw new IOException("Shared append requires a completely new receipt set"); }
		if (receipts.isEmpty()) { return new Commit(0, duplicates); }
		if (_sharedSimulation)
		{
			final var key = sharedProofKey(proof, payloadHash(batch));
			rows.put(key, new Stats(1, 1, 0, 0, 1, batch.getFirst().time));
		}
		maintain();
		if (_state != null)
		{
			appendPacked(receipts, rows);
			return new Commit(receipts.size(), duplicates);
		}
		final int generation = _segments.size() + 1;
		final var bytes = ByteBuffer.allocate(HEADER + receipts.size() * Receipt.BYTES + rows.size() * ROW + TRAILER);
		bytes.putInt(MAGIC).putInt(PhantomCombatKnowledge.SCHEMA).putLong(generation).putInt(receipts.size()).putInt(rows.size());
		receipts.forEach(receipt -> receipt.write(bytes));
		rows.forEach((key, stats) ->
		{
			key.write(bytes);
			bytes.putInt(Math.toIntExact(stats.count())).putDouble(stats.weight()).putDouble(stats.sum()).putDouble(stats.squares())
				.putDouble(stats.observed()).putLong(stats.latest());
		});
		bytes.putInt(checksum(bytes)).rewind();
		final var path = segmentPath(generation);
		final var segment = validate(path, bytes, generation);
		publish(path, bytes.duplicate(), true);
		try
		{
			_hook.reach(PublishPoint.AFTER_RENAME);
			recordCommit(generation, segment.crc());
		}
		catch (IOException e)
		{
			_fault = "V2 commit response uncertain; reopen required";
			throw e;
		}
		_oldWatermark = new Watermark(generation, segment.crc());
		_segments.add(segment);
		remember(segment, bytes);
		refreshGeneration();
		_hook.reach(PublishPoint.AFTER_MOVE);
		return new Commit(receipts.size(), duplicates);
	}

	private static long linkScope(int index) { return LINK_PROOF_SCOPE + ((long) index << 32); }

	/** Provenance rows share the receipt's atomic commit and are outside every forecasting scope. */
	private static void writeNativeLink(Map<Key, Stats> rows, Receipt receipt, NativeLink link, long time)
	{
		final var marker = new Stats(1, 1, 0, 0, 1, time);
		rows.put(new Key(linkScope(0), receipt.bootHigh(), receipt.bootLow(), PhantomCombatKnowledge.pair(link.owner(), link.linked()),
			link.profile(), link.generation()), marker);
		rows.put(new Key(linkScope(1), receipt.bootHigh(), receipt.bootLow(), PhantomCombatKnowledge.pair(link.template(), link.level()),
			PhantomCombatKnowledge.pair(link.activationId(), link.activationRank()), link.event()), marker);
		rows.put(new Key(linkScope(2), receipt.bootHigh(), receipt.bootLow(), link.serverBoot().getMostSignificantBits(),
			link.serverBoot().getLeastSignificantBits(), link.subject().ordinal()), marker);
	}

	/** Reconstructs the exact linked issuance from a committed receipt, including after compaction. */
	public synchronized Optional<NativeLink> nativeLinkedProvenance(Episode episode, Skill skill) throws IOException
	{
		requireOpen();
		if (_fault != null) { throw new IOException("Native provenance requires a healthy V2 store"); }
		final var receipt = Receipt.of(Source.NATIVE, episode, skill);
		if (_sharedSimulation || !contains(receipt)) { return Optional.empty(); }
		final var inputs = new ArrayList<PhantomCombatKnowledgeRun.Input>();
		if (_state != null)
		{
			for (var run : _runs) { inputs.add(run.rows(_pages, false)); }
		}
		else
		{
			for (var segment : _segments)
			{
				final int start = HEADER + segment.receipts() * Receipt.BYTES;
				inputs.add(PhantomCombatKnowledgeRun.oldInput(segment.path(), start, segment.rows(), ROW, _pages, contents(segment)));
			}
		}
		final var fields = new Key[PhantomCombatKnowledge.NATIVE_LINK_ROWS];
		for (int i = 0; i < fields.length; i++)
		{
			for (var input : inputs)
			{
				final Key key = PhantomCombatKnowledgeRun.provenance(input, linkScope(i), receipt.bootHigh(), receipt.bootLow());
				if (key == null) { continue; }
				if (fields[i] != null) { throw new IOException("Repeated V2 native linked provenance"); }
				fields[i] = key;
			}
		}
		if (Arrays.stream(fields).allMatch(Objects::isNull)) { return Optional.empty(); }
		if (Arrays.stream(fields).anyMatch(Objects::isNull)) { throw new IOException("Incomplete V2 native linked provenance"); }
		final var owner = fields[0];
		final var actor = fields[1];
		final var server = fields[2];
		try
		{
			final var role = Subject.values()[Math.toIntExact(server.third())];
			final var link = new NativeLink(new UUID(server.first(), server.second()), owner.second(), (int) (owner.first() >>> 32), (int) owner.first(),
				owner.third(), (int) (actor.first() >>> 32), (int) actor.first(), (int) (actor.second() >>> 32), (int) actor.second(), actor.third(), role);
			if (!link.episode(episode.actor(), episode.epoch(), episode.target(), episode.instance(), episode.spawn(), skill).equals(episode))
			{ throw new IOException("V2 native linked provenance disagrees with receipt"); }
			return Optional.of(link);
		}
		catch (IllegalArgumentException | IndexOutOfBoundsException | ArithmeticException e) { throw new IOException("Invalid V2 native linked provenance", e); }
	}

	static String payloadHash(List<Sample> batch)
	{
		final var encoded = new StringBuilder("shared-sample/040/1\n");
		for (Sample sample : batch)
		{
			encoded.append(Receipt.of(sample)).append('\t').append(sample.profile).append('\t').append(sample.skill.definition()).append('\t')
				.append(sample.context).append('\t').append(Double.toHexString(sample.expected)).append('\t')
				.append(Double.toHexString(sample.observed)).append('\t').append(sample.time).append('\n');
		}
		return PhantomCombatScenarioGenerator.digest(encoded.toString());
	}

	synchronized boolean hasSharedProof(String proof, String payload) throws IOException
	{
		requireOpen();
		if (!_sharedSimulation || _fault != null) { throw new IOException("Shared commit proof requires a healthy simulation store"); }
		return totals(new Key[] { sharedProofKey(proof, payload) })[0].count() == 1;
	}

	private static Key sharedProofKey(String proof, String payload)
	{
		final var bytes = ByteBuffer.wrap(HexFormat.of().parseHex(PhantomCombatScenarioGenerator.digest(proof + "\n" + payload)));
		return new Key(SHARED_PROOF_SCOPE, bytes.getLong(), bytes.getLong(), bytes.getLong(), bytes.getLong(), 0);
	}

	static void accumulate(Map<Key, Stats> rows, Sample sample, boolean sharedSimulation)
	{
		if (sample.context.route() == PhantomCombatKnowledge.ORDINARY_ACTION_ROUTE && sample.source == Source.NATIVE)
		{
			final var marker = new Stats(1, 1, 0, 0, 1, sample.time);
			final var prior = PhantomCombatKnowledge.keys(sample.source, sample.profile, sample.skill, sample.context)[PhantomCombatKnowledge.PRIOR];
			rows.merge(prior, marker, Stats::plus);
			if (sample.observed == 0)
			{
				rows.merge(PhantomCombatKnowledge.actionMissKey(sample.skill, sample.context, sample.decisionShots),
					marker, Stats::plus);
			}
			else
			{
				addDecisionEvidence(rows, sample);
			}
			return;
		}
		final double residual = Math.clamp(sample.observed / sample.expected - 1, -.5, .5);
		final var stat = new Stats(1, 1, residual, residual * residual, sample.observed, sample.time);
		for (Key key : PhantomCombatKnowledge.keys(sample.source, sample.profile, sample.skill, sample.context, sharedSimulation))
		{
			if (key != null) { rows.merge(key, stat, Stats::plus); }
		}
		if (sample.decisionShots >= 0)
		{
			addDecisionEvidence(rows, sample);
		}
		final var ordinary = sample.ordinaryAction;
		if (ordinary != null)
		{
			final double delta = Math.clamp(sample.observed / sample.ordinaryExpected - 1, -.5, .5);
			rows.merge(PhantomCombatKnowledge.decisionEvidenceKey(ordinary.skill(), ordinary.context(), ordinary.decisionShots()),
				new Stats(1, 1, delta, delta * delta, sample.observed, sample.time), Stats::plus);
		}
	}

	private static void addDecisionEvidence(Map<Key, Stats> rows, Sample sample)
	{
		final double residual = Math.clamp(sample.observed / sample.decisionExpected - 1, -.5, .5);
		final var decision = new Stats(1, 1, residual, residual * residual, sample.observed, sample.time);
		rows.merge(PhantomCombatKnowledge.decisionEvidenceKey(sample.skill, sample.context, sample.decisionShots), decision, Stats::plus);
	}

	private void maintain() throws IOException
	{
		if (_state == null)
		{
			if (_manifest != null || _segments.size() >= MIGRATE_AT) { compact(); }
			return;
		}
		final var runs = _state.runs();
		int start = 0;
		for (int i = 1; i < runs.size(); i++)
		{
			if (tier(runs.get(i)) != tier(runs.get(start))) { start = i; }
			if (i - start + 1 == MERGE_FAN_IN)
			{
				merge(start, i + 1);
				return;
			}
		}
	}

	private static int tier(Descriptor run)
	{
		return (63 - Long.numberOfLeadingZeros(run.last() - run.first() + 1)) / 3;
	}

	/** Explicit off-tick compaction. Automatic maintenance instead merges equal-size runs in bounded fan-in. */
	public synchronized boolean compact() throws IOException
	{
		writable();
		if (_state != null)
		{
			if (_runs.size() < 2) { return false; }
			merge(0, _runs.size());
			return true;
		}
		if (_segments.isEmpty()) { return false; }
		final long started = System.nanoTime();
		try
		{
			_hook.reach(PublishPoint.COMPACT_BEFORE_WRITE);
			final var ledgers = new ArrayList<PhantomCombatKnowledgeRun.Input>(_segments.size());
			final var rows = new ArrayList<PhantomCombatKnowledgeRun.Input>(_segments.size());
			final var proof = new ArrayList<byte[]>(_segments.size());
			for (Segment segment : _segments)
			{
				// Verify the disk bytes independently of the query cache, then pin the pages actually read by the merge.
				final var bytes = readOld(segment);
				final var digest = sha256(bytes);
				proof.add(digest);
				if (_manifest != null && !_manifest.ownsLegacy(proof.size(), digest))
				{ throw new IOException("V2 legacy inputs differ from the previous migration attempt"); }
				ledgers.add(PhantomCombatKnowledgeRun.oldInput(segment.path(), HEADER, segment.receipts(), Receipt.BYTES, _pages, bytes));
				rows.add(PhantomCombatKnowledgeRun.oldInput(segment.path(), HEADER + segment.receipts() * Receipt.BYTES, segment.rows(), ROW, _pages, bytes));
			}
			if (_manifest == null)
			{ _manifest = PhantomCombatKnowledgeManifest.create(_directory, _contentBytes, proof, _nativeLineage == null ? UUID.randomUUID() : _nativeLineage.id()); }
			final long commits = _oldWatermark.generation();
			final var result = PhantomCombatKnowledgeRun.merge(PhantomCombatKnowledgeRun.path(_directory, 1), _manifest.temporaryRun(),
				_manifest.lineage(), _contentBytes, 1, 1, commits, remainingDisk(), ledgers, rows, PhantomCombatKnowledgeRun::oldAggregate);
			if (result.receipts() != receiptCount()) { throw new IOException("V2 migration receipt count changed"); }
			publishPacked(1, commits, List.of(verify(result)), true);
			_segments.clear();
			_cache.clear();
			_cachedBytes = 0;
		}
		catch (IOException e) { throw publicationFault(e); }
		_compactions++;
		_compactionNanos += System.nanoTime() - started;
		return true;
	}

	private void merge(int from, int to) throws IOException
	{
		final long started = System.nanoTime();
		try
		{
			_hook.reach(PublishPoint.COMPACT_BEFORE_WRITE);
			final long revision = Math.incrementExact(_state.revision());
			final var selected = _runs.subList(from, to);
			final var result = PhantomCombatKnowledgeRun.merge(PhantomCombatKnowledgeRun.path(_directory, revision), _manifest.temporaryRun(),
				_manifest.lineage(), _contentBytes, revision, selected.getFirst().descriptor().first(), selected.getLast().descriptor().last(),
				remainingDisk(), selected.stream().map(run -> run.ledger(_pages, false)).toList(),
				selected.stream().map(run -> run.rows(_pages, false)).toList(), PhantomCombatKnowledgeRun::aggregate);
			if (result.receipts() != selected.stream().mapToLong(run -> run.descriptor().receipts()).sum())
			{ throw new IOException("V2 compaction receipt count changed"); }
			final var runs = new ArrayList<>(_runs);
			runs.subList(from, to).clear();
			runs.add(from, verify(result));
			publishPacked(revision, _state.commits(), runs, true);
		}
		catch (IOException e) { throw publicationFault(e); }
		_compactions++;
		_compactionNanos += System.nanoTime() - started;
	}

	private void appendPacked(TreeSet<Receipt> receipts, TreeMap<Key, Stats> rows) throws IOException
	{
		try
		{
			final long revision = Math.incrementExact(_state.revision()), commits = Math.incrementExact(_state.commits());
			final var descriptor = PhantomCombatKnowledgeRun.append(PhantomCombatKnowledgeRun.path(_directory, revision), _manifest.temporaryRun(),
				_manifest.lineage(), _contentBytes, revision, commits, remainingDisk(), receipts, rows);
			final var runs = new ArrayList<>(_runs);
			runs.add(verify(descriptor));
			publishPacked(revision, commits, runs, false);
		}
		catch (IOException e) { throw publicationFault(e); }
	}

	private void publishPacked(long revision, long commits, List<PhantomCombatKnowledgeRun> runs, boolean compacting) throws IOException
	{
		if (compacting) { _hook.reach(PublishPoint.COMPACT_AFTER_FILES); }
		_hook.reach(compacting ? PublishPoint.COMPACT_BEFORE_PUBLISH : PublishPoint.BEFORE_MOVE);
		final var current = _manifest.publish(revision, commits, runs.stream().map(PhantomCombatKnowledgeRun::descriptor).toList());
		_hook.reach(compacting ? PublishPoint.COMPACT_AFTER_PUBLISH : PublishPoint.AFTER_RENAME);
		_manifest.confirm(current);
		_previous = _state;
		_state = current;
		_runs = List.copyOf(runs);
		refreshGeneration();
		if (compacting) { _hook.reach(PublishPoint.COMPACT_BEFORE_RETIRE); }
		retireRuns();
		retireOld();
		_manifestBytes = manifestBytes();
		_hook.reach(compacting ? PublishPoint.COMPACT_AFTER_RETIRE : PublishPoint.AFTER_MOVE);
	}

	private IOException publicationFault(IOException cause)
	{
		_fault = "V2 publication stopped; reopen required: " + cause.getMessage();
		return cause;
	}

	private void retireRuns() throws IOException
	{
		final var retained = new HashSet<Long>();
		if (_state != null) { _state.runs().forEach(run -> retained.add(run.id())); }
		if (_previous != null) { _previous.runs().forEach(run -> retained.add(run.id())); }
		final long newest = _state == null ? 0 : _state.revision();
		try (var paths = Files.newDirectoryStream(_directory, "packed-v2-*.run"))
		{
			for (Path path : paths)
			{
				final String name = path.getFileName().toString();
				final long id;
				try { id = Long.parseLong(name.substring("packed-v2-".length(), name.length() - ".run".length())); }
				catch (NumberFormatException e) { continue; }
				if (id <= 0 || (id > newest && id - newest != 1) || retained.contains(id)
					|| !path.equals(PhantomCombatKnowledgeRun.path(_directory, id))) { continue; }
				final Descriptor owned;
				try
				{
					owned = PhantomCombatKnowledgeRun.ownedHeader(path, _manifest.lineage(), _contentBytes, PhantomCombatKnowledgeManifest.DISK_BUDGET);
				}
				catch (IOException e) { continue; }
				if (owned.id() == id) { Files.delete(path); }
			}
		}
	}

	private void retireOld() throws IOException
	{
		if (_oldRetired || _previous == null || _previous.commits() < _oldWatermark.generation()) { return; }
		try (var paths = Files.newDirectoryStream(_directory, "*.segment"))
		{
			for (Path path : paths)
			{
				final String name = path.getFileName().toString();
				if (name.length() != 14) { continue; }
				final int ordinal;
				try { ordinal = Integer.parseInt(name.substring(0, 6)); }
				catch (NumberFormatException e) { continue; }
				if (ordinal < 1 || ordinal > _oldWatermark.generation() || !path.equals(segmentPath(ordinal))) { continue; }
				final ByteBuffer bytes;
				try { bytes = boundedRead(path, HEADER + TRAILER, MAX_FILE); }
				catch (IOException e) { continue; }
				if (_manifest.ownsLegacy(ordinal, sha256(bytes))) { Files.delete(path); }
			}
		}
		_oldRetired = true;
	}

	private long remainingDisk() throws IOException
	{
		// Reserve room for the forced manifest staging file as well as both retained generations.
		return PhantomCombatKnowledgeManifest.DISK_BUDGET - diskBytes() - 16 * 1024;
	}

	private long diskBytes() throws IOException
	{
		long bytes = 0;
		try (var paths = Files.newDirectoryStream(_directory))
		{
			for (Path path : paths)
			{
				if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { bytes = Math.addExact(bytes, Files.size(path)); }
			}
		}
		return bytes;
	}

	private long manifestBytes() throws IOException
	{
		long bytes = 0;
		for (String name : List.of("packed-v2.control", "packed-v2.manifest.0", "packed-v2.manifest.1"))
		{
			final var path = _directory.resolve(name);
			if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { bytes += Files.size(path); }
		}
		return bytes;
	}

	public synchronized Forecast forecast(Source source, long profile, Skill skill, Context context, double expected, long now) throws IOException
	{
		requireOpen();
		validateForecast(expected, now);
		final var totals = totals(new Query(source, profile, skill, context));
		if (totals[PhantomCombatKnowledge.PRIOR].latest() > now)
		{ throw new IllegalArgumentException("V2 does not serve historical forecasts"); }
		return PhantomCombatKnowledge.forecast(totals, expected, now);
	}

	private static void validateForecast(double expected, long now)
	{
		if (!(expected > 0) || !Double.isFinite(expected) || now <= 0)
		{ throw new IllegalArgumentException("Provide a valid stock forecast and time"); }
	}

	public Generation generation()
	{
		return _closed || _fault != null ? null : _generation;
	}

	private void refreshGeneration()
	{
		_generation = _state == null ? new Generation(_content, _nativeLineage == null ? _unpackedLineage : _nativeLineage.id(), 0, _oldWatermark.generation())
			: new Generation(_content, _manifest.lineage(), _state.revision(), _state.commits());
	}

	public synchronized HotView hotView(List<Query> queries) throws IOException
	{
		writable();
		return loadHotView(queries, true);
	}

	synchronized HotView nativeDecisionView(List<Query> queries) throws IOException
	{
		writable();
		return loadHotView(queries, false);
	}

	synchronized HotView sharedPlanningView(List<Query> queries) throws IOException
	{
		if (!_sharedSimulation || generation() == null) { throw new IOException("SIM planning requires a healthy shared store"); }
		return loadHotView(queries, true);
	}

	private HotView loadHotView(List<Query> queries, boolean faultOnReadError) throws IOException
	{
		if (queries.size() > HOT_VIEW_LIMIT) { throw new IllegalArgumentException("V2 hot view entry budget exceeded"); }
		final var stats = new HashMap<Query, Stats[]>();
		for (Query query : queries)
		{
			Objects.requireNonNull(query);
			if (!stats.containsKey(query))
			{
				final Key[] keys;
				if (faultOnReadError)
				{
					keys = PhantomCombatKnowledge.keys(query.source(), query.profile(), query.skill(), query.context(), _sharedSimulation);
				}
				else
				{
					if (query.source() != Source.NATIVE || query.decisionShots() < 0) { throw new IllegalArgumentException("Native decision query required"); }
					keys = new Key[EMPTY_STATS.length + (PhantomCombatKnowledge.actionQuery(query) ? 1 : 0)];
					keys[PhantomCombatKnowledge.PRIOR] = PhantomCombatKnowledge.decisionEvidenceKey(query.skill(), query.context(), query.decisionShots());
					if (keys.length > EMPTY_STATS.length)
					{ keys[EMPTY_STATS.length] = PhantomCombatKnowledge.actionMissKey(query.skill(), query.context(), query.decisionShots()); }
				}
				stats.put(query, totals(keys, faultOnReadError));
			}
		}
		return new HotView(generation(), stats);
	}

	private Stats[] totals(Query query) throws IOException
	{
		return totals(PhantomCombatKnowledge.keys(query.source(), query.profile(), query.skill(), query.context(), _sharedSimulation));
	}

	private Stats[] totals(Key[] keys) throws IOException
	{
		return totals(keys, true);
	}

	private Stats[] totals(Key[] keys, boolean faultOnReadError) throws IOException
	{
		final var totals = Arrays.copyOf(EMPTY_STATS, Math.max(EMPTY_STATS.length, keys.length));
		Arrays.fill(totals, EMPTY_STATS.length, totals.length, Stats.EMPTY);
		if (_state != null)
		{
			try
			{
				for (PhantomCombatKnowledgeRun run : _runs)
				{
					for (int i = 0; i < keys.length; i++)
					{
						if (keys[i] == null) { continue; }
						final var stats = run.stats(keys[i], _pages);
						if (stats.count() > 0) { totals[i] = totals[i].plus(stats); }
					}
				}
			}
			catch (IOException e)
			{
				if (faultOnReadError) { _fault = e.getMessage(); }
				throw e;
			}
			return totals;
		}
		for (Segment segment : _segments)
		{
			ByteBuffer bytes = null;
			for (int i = 0; i < keys.length; i++)
			{
				final var key = keys[i];
				if (key == null || !segment.rowFilter().maybe(key.hashCode())) { continue; }
				if (bytes == null) { bytes = contents(segment); }
				final int offset = HEADER + segment.receipts() * Receipt.BYTES;
				int high = segment.rows() - 1;
				for (int low = 0; low <= high;)
				{
					final int mid = (low + high) >>> 1;
					final int position = offset + mid * ROW;
					final int order = Key.read(bytes, position).compareTo(key);
					if (order == 0)
					{
						final var stats = readStats(bytes, position + Key.BYTES);
						totals[i] = totals[i].plus(stats);
						break;
					}
					if (order < 0) { low = mid + 1; }
					else { high = mid - 1; }
				}
			}
		}
		return totals;
	}

	private boolean contains(Receipt receipt) throws IOException
	{
		if (_state != null)
		{
			try
			{
				for (PhantomCombatKnowledgeRun run : _runs.reversed())
				{
					if (run.contains(receipt, _pages)) { return true; }
				}
			}
			catch (IOException e)
			{
				_fault = e.getMessage();
				throw e;
			}
			return false;
		}
		for (Segment segment : _segments.reversed())
		{
			if (!segment.receiptFilter().maybe(receipt.hashCode())) { continue; }
			final var bytes = contents(segment);
			int high = segment.receipts() - 1;
			for (int low = 0; low <= high;)
			{
				final int mid = (low + high) >>> 1;
				final int order = Receipt.read(bytes, HEADER + mid * Receipt.BYTES).compareTo(receipt);
				if (order == 0) { return true; }
				if (order < 0) { low = mid + 1; }
				else { high = mid - 1; }
			}
		}
		return false;
	}

	public synchronized Size size()
	{
		final long legacyBytes = _legacy == null ? 0 : LEGACY_DIGEST + _legacy.bytes();
		final long framing = 32L + CONTROL_BYTES + _manifestBytes + (_nativeLineage == null ? 0 : NATIVE_LINEAGE_BYTES);
		if (_state != null)
		{
			final long ledger = receiptCount() * Receipt.BYTES;
			final long rows = _state.runs().stream().mapToLong(d -> d.rows() * PhantomCombatKnowledgeRun.ROW).sum();
			final long disk = _state.runs().stream().mapToLong(Descriptor::bytes).sum();
			return new Size(_runs.size(), ledger, rows, framing + disk - ledger - rows,
				legacyBytes, _pages.bytes());
		}
		return new Size(_segments.size(), _segments.stream().mapToLong(s -> (long) s.receipts() * Receipt.BYTES).sum(),
			_segments.stream().mapToLong(s -> (long) s.rows() * ROW).sum(), framing + _segments.size() * (HEADER + TRAILER),
			legacyBytes, _cachedBytes);
	}

	public synchronized Metrics metrics() throws IOException
	{
		requireOpen();
		final var size = size();
		final long active = size.ledgerBytes() + size.aggregateBytes() + size.framingBytes() + size.legacyBytes();
		return new Metrics(_state == null ? _oldWatermark.generation() : _state.commits(), _state == null ? 0 : _state.revision(),
			receiptCount(), size.segments(), active, Math.max(0, diskBytes() - active), _pages.reads(), _compactions, _compactionNanos);
	}

	private Path segmentPath(int index)
	{
		return _directory.resolve(String.format(Locale.ROOT, "%06d.segment", index));
	}

	private ByteBuffer contents(Segment segment) throws IOException
	{
		var bytes = _cache.get(segment.path());
		if (bytes != null) { return bytes; }
		try
		{
			bytes = readOld(segment);
			remember(segment, bytes);
			return bytes;
		}
		catch (IOException e)
		{
			_fault = e.getMessage();
			throw e;
		}
	}

	private ByteBuffer readOld(Segment segment) throws IOException
	{
		final var bytes = boundedRead(segment.path(), segment.contentBytes(), segment.contentBytes());
		if (checksum(bytes) != segment.crc() || bytes.getInt(bytes.capacity() - TRAILER) != segment.crc())
		{ throw new IOException("V2 segment changed after open: " + segment.path().getFileName()); }
		return bytes;
	}

	private static byte[] sha256(ByteBuffer bytes)
	{
		try { return MessageDigest.getInstance("SHA-256").digest(bytes.array()); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	private void remember(Segment segment, ByteBuffer bytes)
	{
		while (_cachedBytes + bytes.capacity() > CACHE_LIMIT)
		{
			_cachedBytes -= _cache.pollFirstEntry().getValue().capacity();
		}
		_cache.put(segment.path(), bytes);
		_cachedBytes += bytes.capacity();
	}

	private static ByteBuffer boundedRead(Path file, int minimum, int maximum) throws IOException
	{
		try (var channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final long size = channel.size();
			if (size < minimum || size > maximum) { throw new IOException("Invalid V2 file length"); }
			final var bytes = ByteBuffer.allocate((int) size);
			while (bytes.hasRemaining())
			{
				if (channel.read(bytes) < 0) { throw new IOException("Truncated V2 file"); }
			}
			return bytes.rewind();
		}
	}

	private static Stats readStats(ByteBuffer bytes, int offset)
	{
		return new Stats(bytes.getInt(offset), bytes.getDouble(offset + 4), bytes.getDouble(offset + 12),
			bytes.getDouble(offset + 20), bytes.getDouble(offset + 28), bytes.getLong(offset + 36));
	}

	private int checksum(ByteBuffer bytes)
	{
		final var crc = new CRC32C();
		crc.update(_contentBytes);
		crc.update(bytes.array(), 0, bytes.capacity() - TRAILER);
		return (int) crc.getValue();
	}

	private void publish(Path path, ByteBuffer bytes, boolean inject) throws IOException
	{
		final var pending = _directory.resolve("pending-v2.writing");
		if (Files.exists(pending, LinkOption.NOFOLLOW_LINKS))
		{
			if (!Files.isRegularFile(pending, LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("Invalid V2 staging path"); }
			Files.delete(pending);
		}
		try
		{
			try (var file = FileChannel.open(pending, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS))
			{
				while (bytes.hasRemaining()) { file.write(bytes); }
				file.force(true);
			}
			if (inject) { _hook.reach(PublishPoint.BEFORE_MOVE); }
			Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE);
		}
		finally { Files.deleteIfExists(pending); }
	}

	private void requireOpen() throws IOException
	{
		if (_closed) { throw new IOException("Combat knowledge store is closed"); }
	}

	private void writable() throws IOException
	{
		requireOpen();
		if (_readOnly) { throw new IOException("Isolated source store is open for verification only"); }
		if (_fault != null) { throw new IOException("V2 store is read-only after rejecting damaged data: " + _fault); }
	}

	@Override
	public synchronized void close() throws IOException
	{
		if (_closed) { return; }
		_closed = true;
		_cache.clear();
		_pages.clear();
		_cachedBytes = 0;
		try { _lock.release(); }
		finally { _lockChannel.close(); }
	}
}
