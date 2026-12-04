package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.zip.CRC32C;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Stats;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Receipt;

/** Sorted immutable run. The exact ledger and the long-count aggregate table have independent pages. */
final class PhantomCombatKnowledgeRun
{
	static final int ROW = Key.BYTES + 48;
	private static final int MAGIC = 0x50434b52; // PCKR
	private static final int VERSION = 1;
	private static final int HEADER = 2 * Integer.BYTES + 7 * Long.BYTES + 32 + 2 * Integer.BYTES;
	private static final int PAGE_RECORDS = 64;
	private static final int CRC = Integer.BYTES;

	record Descriptor(long id, long first, long last, long receipts, long rows, int dataCrc)
	{
		long bytes() { return HEADER + sectionBytes(receipts, Receipt.BYTES) + sectionBytes(rows, ROW); }
	}

	record Aggregate(Key key, Stats stats) { }
	record Position(ByteBuffer bytes, int offset) { }

	interface Input
	{
		long count();
		Position at(long index) throws IOException;
	}

	@FunctionalInterface
	interface Decode<T> { T read(ByteBuffer bytes, int offset); }

	private record Page(Path path, long offset) { }

	static final class Cache
	{
		private static final int LIMIT = 8 * 1024 * 1024;
		private final LinkedHashMap<Page, ByteBuffer> _pages = new LinkedHashMap<>(16, .75f, true);
		private int _bytes;
		private long _reads;

		int bytes() { return _bytes; }
		long reads() { return _reads; }

		void clear()
		{
			_pages.clear();
			_bytes = 0;
		}

		ByteBuffer get(Path path, long offset, int size, long id, int section, long page, boolean remember) throws IOException
		{
			final var key = new Page(path, offset);
			final var cached = _pages.get(key);
			if (cached != null) { return cached; }
			final var bytes = read(path, offset, size);
			_reads++;
			if (id != 0 && bytes.getInt(size - CRC) != pageChecksum(bytes, id, section, page))
			{ throw new IOException("V2 run page checksum mismatch: " + path.getFileName()); }
			if (remember)
			{
				while (_bytes + size > LIMIT) { _bytes -= _pages.pollFirstEntry().getValue().capacity(); }
				_pages.put(key, bytes);
				_bytes += size;
			}
			return bytes;
		}
	}

	private final Path _path;
	private final Descriptor _descriptor;
	private final PhantomCombatKnowledgeStore.Filter _receipts;
	private final PhantomCombatKnowledgeStore.Filter _rows;

	private PhantomCombatKnowledgeRun(Path path, Descriptor descriptor)
	{
		_path = path;
		_descriptor = descriptor;
		_receipts = new PhantomCombatKnowledgeStore.Filter(descriptor.receipts());
		_rows = new PhantomCombatKnowledgeStore.Filter(descriptor.rows());
	}

	Descriptor descriptor() { return _descriptor; }
	Path path() { return _path; }

	static Path path(Path directory, long id)
	{
		return directory.resolve("packed-v2-" + id + ".run");
	}

	static long sectionBytes(long records, int width)
	{
		return Math.addExact(Math.multiplyExact(records, width), Math.multiplyExact(Math.ceilDiv(records, PAGE_RECORDS), CRC));
	}

	private static ByteBuffer header(UUID lineage, byte[] content, Descriptor d)
	{
		final var header = ByteBuffer.allocate(HEADER);
		header.putInt(MAGIC).putInt(VERSION).putLong(lineage.getMostSignificantBits()).putLong(lineage.getLeastSignificantBits());
		header.putLong(d.id()).putLong(d.first()).putLong(d.last()).putLong(d.receipts()).putLong(d.rows()).put(content).putInt(d.dataCrc());
		return header.putInt(checksum(header, HEADER - CRC)).rewind();
	}

	// The header must identify this store before an unreferenced run can be considered for retirement.
	static Descriptor ownedHeader(Path path, UUID lineage, byte[] content, long maximumBytes) throws IOException
	{
		final var bytes = read(path, 0, HEADER);
		final var d = new Descriptor(bytes.getLong(24), bytes.getLong(32), bytes.getLong(40), bytes.getLong(48), bytes.getLong(56), bytes.getInt(96));
		if (d.id() <= 0 || d.first() <= 0 || d.last() < d.first() || d.receipts() < d.last() - d.first() + 1
			|| d.receipts() > maximumBytes / Receipt.BYTES || d.rows() <= 0 || d.rows() > maximumBytes / ROW
			|| d.rows() > d.receipts() * PhantomCombatKnowledge.MAX_ROWS_PER_RECEIPT || d.bytes() > maximumBytes
			|| !bytes.equals(header(lineage, content, d)))
		{ throw new IOException("Invalid V2 compacted run header: " + path.getFileName()); }
		return d;
	}

	static PhantomCombatKnowledgeRun verify(Path path, Descriptor descriptor, UUID lineage, byte[] content, long budget, Cache cache) throws IOException
	{
		return verify(path, descriptor, lineage, content, budget, cache, false);
	}

	static PhantomCombatKnowledgeRun verify(Path path, Descriptor descriptor, UUID lineage, byte[] content, long budget, Cache cache,
		boolean nativeOnly) throws IOException
	{
		if (!descriptor.equals(ownedHeader(path, lineage, content, budget)) || java.nio.file.Files.size(path) != descriptor.bytes())
		{ throw new IOException("V2 run differs from generation manifest: " + path.getFileName()); }
		final var run = new PhantomCombatKnowledgeRun(path, descriptor);
		final var ledger = run.ledger(cache, false);
		final var rows = run.rows(cache, false);
		final long[] sources = new long[Source.values().length];
		final var digest = new CRC32C();
		Receipt previousReceipt = null;
		for (long i = 0; i < ledger.count(); i++)
		{
			final var entry = ledger.at(i);
			updatePageDigest(digest, entry);
			final var receipt = Receipt.read(entry.bytes(), entry.offset());
			final int source = receipt.source();
			if ((previousReceipt != null && previousReceipt.compareTo(receipt) >= 0) || !receipt.valid())
			{ throw new IOException("Invalid V2 compacted receipt ordering or identity"); }
			if (nativeOnly && source != Source.NATIVE.ordinal()) { throw new IOException("Native V2 store contains foreign receipts"); }
			sources[source]++;
			run._receipts.add(receipt.hashCode());
			previousReceipt = receipt;
		}
		final long[] priors = new long[sources.length];
		Key previousKey = null;
		for (long i = 0; i < rows.count(); i++)
		{
			final var entry = rows.at(i);
			updatePageDigest(digest, entry);
			final var aggregate = aggregate(entry.bytes(), entry.offset());
			final var key = aggregate.key();
			final int source = (int) ((key.scope() >>> 8) & 0xff);
			final int layer = (int) ((key.scope() >>> 16) & 0xff);
			if (source >= sources.length || source == Source.LEGACY_V1.ordinal() || layer >= PhantomCombatKnowledge.LAYERS
				|| (previousKey != null && previousKey.compareTo(key) >= 0) || !valid(aggregate.stats(), sources[source]))
			{ throw new IOException("Invalid V2 compacted aggregate ordering, source or moments"); }
			if (layer == PhantomCombatKnowledge.PRIOR)
			{
				priors[source] += aggregate.stats().count();
				if (priors[source] > sources[source]) { throw new IOException("V2 aggregate credited too many receipts"); }
			}
			run._rows.add(key.hashCode());
			previousKey = key;
		}
		if (!java.util.Arrays.equals(priors, sources) || (int) digest.getValue() != descriptor.dataCrc())
		{ throw new IOException("V2 aggregate/receipt provenance or run checksum mismatch"); }
		return run;
	}

	private static void updatePageDigest(CRC32C digest, Position entry)
	{
		if (entry.offset() == 0) { digest.update(entry.bytes().array(), 0, entry.bytes().capacity()); }
	}

	private static boolean valid(Stats stats, long receipts)
	{
		// Re-anchoring and a different association of additions can round a few ulps at the bounds.
		final double tolerance = 1 + 1e-12;
		return stats.count() > 0 && stats.count() <= receipts && stats.weight() > 0 && stats.weight() <= stats.count() * tolerance
			&& Math.abs(stats.sum()) <= stats.weight() * .5 * tolerance && stats.squares() >= 0 && stats.squares() <= stats.weight() * .25 * tolerance
			&& stats.observed() > 0 && Double.isFinite(stats.observed()) && stats.latest() > 0;
	}

	boolean contains(Receipt receipt, Cache cache) throws IOException
	{
		return _receipts.maybe(receipt.hashCode()) && find(ledger(cache, true), receipt, Receipt::read, Function.identity()) != null;
	}

	Stats stats(Key key, Cache cache) throws IOException
	{
		if (!_rows.maybe(key.hashCode())) { return Stats.EMPTY; }
		final var found = find(rows(cache, true), key, PhantomCombatKnowledgeRun::aggregate, Aggregate::key);
		return found != null ? found.stats() : Stats.EMPTY;
	}

	/** Looks up the sole metadata row identified by scope and the two receipt namespace words. */
	static Key provenance(Input input, long scope, long high, long low) throws IOException
	{
		final var start = new Key(scope, high, low, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE);
		long first = 0, end = input.count();
		while (first < end)
		{
			final long middle = first + (end - first) / 2;
			final var position = input.at(middle);
			if (Key.read(position.bytes(), position.offset()).compareTo(start) < 0) { first = middle + 1; }
			else { end = middle; }
		}
		if (first >= input.count()) { return null; }
		final var position = input.at(first);
		final var found = Key.read(position.bytes(), position.offset());
		if (found.scope() != scope || found.action() != high || found.definition() != low) { return null; }
		if (first + 1 < input.count())
		{
			final var next = input.at(first + 1);
			final var key = Key.read(next.bytes(), next.offset());
			if (key.scope() == scope && key.action() == high && key.definition() == low) { throw new IOException("Conflicting V2 linked provenance"); }
		}
		return found;
	}

	private static <T, K extends Comparable<K>> T find(Input input, K target, Decode<T> decode, Function<T, K> key) throws IOException
	{
		for (long low = 0, high = input.count() - 1; low <= high;)
		{
			final long mid = low + (high - low) / 2;
			final var position = input.at(mid);
			final var value = decode.read(position.bytes(), position.offset());
			final int comparison = key.apply(value).compareTo(target);
			if (comparison == 0) { return value; }
			if (comparison < 0) { low = mid + 1; }
			else { high = mid - 1; }
		}
		return null;
	}

	Input ledger(Cache cache, boolean remember)
	{
		return input(_path, HEADER, _descriptor.receipts(), Receipt.BYTES, _descriptor.id(), 1, cache, remember, null);
	}

	Input rows(Cache cache, boolean remember)
	{
		return input(_path, HEADER + sectionBytes(_descriptor.receipts(), Receipt.BYTES), _descriptor.rows(), ROW, _descriptor.id(), 2, cache, remember, null);
	}

	static Input oldInput(Path path, int start, int count, int width, Cache cache, ByteBuffer verified)
	{
		final int[] checksums = new int[Math.ceilDiv(count, PAGE_RECORDS)];
		for (int page = 0; page < checksums.length; page++)
		{
			final var crc = new CRC32C();
			final int offset = page * PAGE_RECORDS;
			crc.update(verified.array(), start + offset * width, Math.min(PAGE_RECORDS, count - offset) * width);
			checksums[page] = (int) crc.getValue();
		}
		return input(path, start, count, width, 0, 0, cache, false, checksums);
	}

	private static Input input(Path path, long start, long count, int width, long id, int section, Cache cache, boolean remember, int[] oldChecksums)
	{
		final int trailer = id == 0 ? 0 : CRC;
		return new Input()
		{
			private long _index = -1;
			private ByteBuffer _page;

			@Override
			public long count() { return count; }

			@Override
			public Position at(long index) throws IOException
			{
				final long page = index / PAGE_RECORDS;
				if (page != _index)
				{
					final int records = (int) Math.min(PAGE_RECORDS, count - page * PAGE_RECORDS);
					_page = cache.get(path, start + page * (PAGE_RECORDS * width + trailer), records * width + trailer, id, section, page, remember);
					if (oldChecksums != null && checksum(_page, _page.capacity()) != oldChecksums[(int) page])
					{ throw new IOException("V2 legacy segment changed during migration: " + path.getFileName()); }
					_index = page;
				}
				return new Position(_page, (int) (index % PAGE_RECORDS) * width);
			}
		};
	}

	static Aggregate aggregate(ByteBuffer bytes, int offset)
	{
		final int s = offset + Key.BYTES;
		return new Aggregate(Key.read(bytes, offset), new Stats(bytes.getLong(s), bytes.getDouble(s + 8), bytes.getDouble(s + 16),
			bytes.getDouble(s + 24), bytes.getDouble(s + 32), bytes.getLong(s + 40)));
	}

	static Aggregate oldAggregate(ByteBuffer bytes, int offset)
	{
		final int s = offset + Key.BYTES;
		return new Aggregate(Key.read(bytes, offset), new Stats(bytes.getInt(s), bytes.getDouble(s + 4), bytes.getDouble(s + 12),
			bytes.getDouble(s + 20), bytes.getDouble(s + 28), bytes.getLong(s + 36)));
	}

	static Descriptor append(Path path, Path temp, UUID lineage, byte[] content, long id, long sequence, long budget,
		SortedSet<Receipt> receipts, SortedMap<Key, Stats> rows) throws IOException
	{
		return write(path, temp, lineage, content, id, sequence, sequence, budget, (ledger, aggregates) ->
		{
			for (Receipt receipt : receipts) { ledger.receipt(receipt); }
			ledger.flush();
			for (var row : rows.entrySet()) { aggregates.aggregate(row.getKey(), row.getValue()); }
		});
	}

	@FunctionalInterface
	interface ReceiptVisitor { void accept(Receipt receipt) throws IOException; }

	static void visitReceipts(List<Input> inputs, Receipt first, Receipt end, ReceiptVisitor visitor) throws IOException
	{
		final var ranges = new ArrayList<Input>();
		for (Input input : inputs)
		{
			final long from = lowerBound(input, first);
			final long to = lowerBound(input, end);
			if (from == to) { continue; }
			ranges.add(new Input()
			{
				@Override
				public long count() { return to - from; }

				@Override
				public Position at(long index) throws IOException { return input.at(from + index); }
			});
		}
		final var receipts = new Merge<>(ranges, Receipt::read, Comparator.<Receipt>naturalOrder());
		Receipt previous = null;
		for (Receipt receipt; (receipt = receipts.next()) != null;)
		{
			if (receipt.equals(previous)) { throw new IOException("A campaign receipt occurs in multiple V2 runs"); }
			visitor.accept(receipt);
			previous = receipt;
		}
	}

	private static long lowerBound(Input input, Receipt key) throws IOException
	{
		long low = 0, high = input.count();
		while (low < high)
		{
			final long mid = low + (high - low) / 2;
			final Position position = input.at(mid);
			if (Receipt.read(position.bytes(), position.offset()).compareTo(key) < 0) { low = mid + 1; }
			else { high = mid; }
		}
		return low;
	}

	static Descriptor merge(Path path, Path temp, UUID lineage, byte[] content, long id, long first, long last, long budget,
		List<Input> ledgers, List<Input> rows, Decode<Aggregate> decode) throws IOException
	{
		return write(path, temp, lineage, content, id, first, last, budget, (ledger, aggregates) ->
		{
			final var receipts = new Merge<>(ledgers, Receipt::read, Comparator.<Receipt>naturalOrder());
			Receipt previous = null;
			for (Receipt receipt; (receipt = receipts.next()) != null;)
			{
				if (receipt.equals(previous)) { throw new IOException("A V2 receipt occurs in multiple input runs"); }
				ledger.receipt(receipt);
				previous = receipt;
			}
			ledger.flush();
			final var values = new Merge<>(rows, decode, Comparator.comparing(Aggregate::key));
			Key key = null;
			Stats total = Stats.EMPTY;
			for (Aggregate row; (row = values.next()) != null;)
			{
				if (!row.key().equals(key))
				{
					if (key != null) { aggregates.aggregate(key, total); }
					key = row.key();
					total = Stats.EMPTY;
				}
				total = total.plus(row.stats());
			}
			if (key != null) { aggregates.aggregate(key, total); }
		});
	}

	private static final class Merge<T>
	{
		private final PriorityQueue<Cursor<T>> _queue;
		private final Decode<T> _decode;

		Merge(List<Input> inputs, Decode<T> decode, Comparator<T> order) throws IOException
		{
			_decode = decode;
			_queue = new PriorityQueue<>(Comparator.comparing((Cursor<T> cursor) -> cursor.value, order).thenComparingInt(cursor -> cursor.order));
			for (int i = 0; i < inputs.size(); i++)
			{
				final var cursor = new Cursor<T>(inputs.get(i), i);
				if (cursor.advance(decode)) { _queue.add(cursor); }
			}
		}

		T next() throws IOException
		{
			final var source = _queue.poll();
			if (source == null) { return null; }
			final T value = source.value;
			if (source.advance(_decode)) { _queue.add(source); }
			return value;
		}
	}

	private static final class Cursor<T>
	{
		final Input input;
		final int order;
		long next;
		T value;

		Cursor(Input input, int order)
		{
			this.input = input;
			this.order = order;
		}

		boolean advance(Decode<T> decode) throws IOException
		{
			if (next == input.count()) { return false; }
			final var position = input.at(next++);
			value = decode.read(position.bytes(), position.offset());
			return true;
		}
	}

	@FunctionalInterface
	private interface WriteRecords { void write(Pages ledger, Pages aggregates) throws IOException; }

	private static Descriptor write(Path path, Path temp, UUID lineage, byte[] content, long id, long first, long last, long budget,
		WriteRecords records) throws IOException
	{
		if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Unretired V2 run occupies the next generation"); }
		final Descriptor descriptor;
		try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS))
		{
			channel.position(HEADER);
			final var digest = new CRC32C();
			final var ledger = new Pages(channel, id, 1, Receipt.BYTES, budget, digest);
			final var rows = new Pages(channel, id, 2, ROW, budget, digest);
			records.write(ledger, rows);
			rows.flush();
			descriptor = new Descriptor(id, first, last, ledger.count, rows.count, (int) digest.getValue());
			channel.position(0);
			writeFully(channel, header(lineage, content, descriptor));
			channel.force(true);
		}
		catch (IOException | RuntimeException e)
		{
			if (!(e instanceof java.nio.file.FileAlreadyExistsException)) { Files.deleteIfExists(temp); }
			throw e;
		}
		try { Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE); }
		finally { Files.deleteIfExists(temp); }
		return descriptor;
	}

	private static final class Pages
	{
		private final FileChannel _channel;
		private final long _id, _budget;
		private final int _section;
		private final ByteBuffer _bytes;
		private final CRC32C _digest;
		private long _page;
		private long count;

		Pages(FileChannel channel, long id, int section, int width, long budget, CRC32C digest)
		{
			_channel = channel;
			_id = id;
			_section = section;
			_budget = budget;
			_digest = digest;
			_bytes = ByteBuffer.allocate(PAGE_RECORDS * width + CRC);
		}

		void receipt(Receipt value) throws IOException
		{
			value.write(_bytes);
			added();
		}

		void aggregate(Key key, Stats stats) throws IOException
		{
			key.write(_bytes);
			_bytes.putLong(stats.count()).putDouble(stats.weight()).putDouble(stats.sum()).putDouble(stats.squares())
				.putDouble(stats.observed()).putLong(stats.latest());
			added();
		}

		private void added() throws IOException
		{
			count++;
			if (_bytes.remaining() == CRC) { flush(); }
		}

		void flush() throws IOException
		{
			if (_bytes.position() == 0) { return; }
			_bytes.limit(_bytes.position() + CRC);
			_bytes.putInt(pageChecksum(_bytes, _id, _section, _page++)).flip();
			if (_channel.position() + _bytes.remaining() > _budget) { throw new IOException("V2 store disk budget exhausted"); }
			_digest.update(_bytes.array(), 0, _bytes.limit());
			writeFully(_channel, _bytes);
			_bytes.clear();
		}
	}

	static void writeFully(FileChannel channel, ByteBuffer bytes) throws IOException
	{
		while (bytes.hasRemaining()) { channel.write(bytes); }
	}

	private static ByteBuffer read(Path path, long offset, int size) throws IOException
	{
		final var bytes = ByteBuffer.allocate(size);
		try (var input = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			input.position(offset);
			while (bytes.hasRemaining())
			{
				if (input.read(bytes) < 0) { throw new IOException("Truncated V2 run: " + path.getFileName()); }
			}
		}
		return bytes.rewind();
	}

	private static int checksum(ByteBuffer bytes, int length)
	{
		final var crc = new CRC32C();
		crc.update(bytes.array(), 0, length);
		return (int) crc.getValue();
	}

	private static int pageChecksum(ByteBuffer bytes, long id, int section, long page)
	{
		final var crc = new CRC32C();
		crc.update(ByteBuffer.allocate(20).putLong(id).putInt(section).putLong(page).flip());
		crc.update(bytes.array(), 0, bytes.limit() - CRC);
		return (int) crc.getValue();
	}
}
