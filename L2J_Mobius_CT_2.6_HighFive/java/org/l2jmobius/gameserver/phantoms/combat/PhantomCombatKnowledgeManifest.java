package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeRun.Descriptor;

/** Two immutable manifest slots and a forced watermark. Access is serialized by the existing V2 writer.lock. */
final class PhantomCombatKnowledgeManifest
{
	static final long DISK_BUDGET = 32L * 1024 * 1024 * 1024;
	private static final int MAX_RUNS = 192;
	private static final int CONTROL_MAGIC = 0x50434b43; // PCKC
	private static final int MANIFEST_MAGIC = 0x50434b4d; // PCKM
	private static final int VERSION = 1;
	private static final int CRC = Integer.BYTES;
	private static final int ID_BYTES = 2 * Integer.BYTES + 2 * Long.BYTES + 32;
	private static final int DIGEST = 32;
	private static final int MAX_LEGACY_SEGMENTS = 2048;
	private static final int CONTROL_HEADER = ID_BYTES + Integer.BYTES + CRC;
	private static final int PIN_BYTES = Long.BYTES + 2 * CRC;
	private static final int CONTROL_BYTES = CONTROL_HEADER + 2 * PIN_BYTES;
	private static final int MANIFEST_HEADER = ID_BYTES + 2 * Long.BYTES + Integer.BYTES;
	private static final int ENTRY_BYTES = 5 * Long.BYTES + CRC;

	record State(long revision, long commits, List<Descriptor> runs, int crc) { }
	private record Pin(long revision, int crc) { }
	record Candidates(State newest, State previous, boolean uncertain) { }

	private final Path _directory;
	private final UUID _lineage;
	private final byte[] _content;
	private final List<byte[]> _legacyProof;
	private final Path _control;
	private Pin _pin;
	private Pin _previousPin;
	private boolean _badPin;

	private PhantomCombatKnowledgeManifest(Path directory, UUID lineage, byte[] content, List<byte[]> legacyProof)
	{
		_directory = directory;
		_lineage = lineage;
		_content = content;
		_legacyProof = legacyProof;
		_control = directory.resolve("packed-v2.control");
	}

	UUID lineage() { return _lineage; }
	Path temporaryRun() { return _directory.resolve("packed-v2-" + _lineage + ".run.writing"); }
	private Path temporaryMetadata() { return _directory.resolve("packed-v2-" + _lineage + ".meta.writing"); }
	private Path slot(int slot) { return _directory.resolve("packed-v2.manifest." + slot); }
	private int controlHeader() { return CONTROL_HEADER + _legacyProof.size() * DIGEST; }

	boolean ownsLegacy(int ordinal, byte[] digest)
	{
		return ordinal > 0 && ordinal <= _legacyProof.size() && Arrays.equals(digest, _legacyProof.get(ordinal - 1));
	}

	static PhantomCombatKnowledgeManifest open(Path directory, byte[] content) throws IOException
	{
		final var path = directory.resolve("packed-v2.control");
		try
		{
			if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS))
			{
				if (!Files.exists(directory.resolve("packed-v2.manifest.0"), LinkOption.NOFOLLOW_LINKS)
					&& !Files.exists(directory.resolve("packed-v2.manifest.1"), LinkOption.NOFOLLOW_LINKS))
				{
					try (var runs = Files.newDirectoryStream(directory, "packed-v2-*.run"))
					{
						if (!runs.iterator().hasNext()) { return null; }
					}
				}
				throw new IOException("V2 packed lineage watermark is missing");
			}
			final var bytes = read(path, CONTROL_BYTES + DIGEST, CONTROL_BYTES + MAX_LEGACY_SEGMENTS * DIGEST);
			final int count = bytes.getInt(ID_BYTES);
			if (count < 1 || count > MAX_LEGACY_SEGMENTS || bytes.capacity() != CONTROL_BYTES + count * DIGEST
				|| bytes.getInt(CONTROL_HEADER + count * DIGEST - CRC) != checksum(bytes, 0, CONTROL_HEADER + count * DIGEST - CRC))
			{ throw new IOException("Invalid packed V2 control length or checksum"); }
			final var proof = new ArrayList<byte[]>(count);
			final var entries = bytes.duplicate().position(ID_BYTES + Integer.BYTES);
			for (int i = 0; i < count; i++)
			{
				final var digest = new byte[DIGEST];
				entries.get(digest);
				proof.add(digest);
			}
			final var manifest = new PhantomCombatKnowledgeManifest(directory, lineage(bytes), content, List.copyOf(proof));
			if (!manifest.identity(CONTROL_MAGIC, ID_BYTES).rewind().equals(bytes.duplicate().limit(ID_BYTES)))
			{ throw new IOException("Invalid packed V2 control lineage"); }
			manifest.readPins(bytes);
			return manifest;
		}
		catch (IOException controlFault)
		{
			// Recover a checked published snapshot for reading. A suspect pin never authorizes append or retirement.
			PhantomCombatKnowledgeManifest fallback = null;
			for (int slot = 0; slot < 2; slot++)
			{
				final var file = directory.resolve("packed-v2.manifest." + slot);
				final PhantomCombatKnowledgeManifest candidate;
				try
				{
					final var bytes = read(file, MANIFEST_HEADER + ENTRY_BYTES + CRC, MANIFEST_HEADER + MAX_RUNS * ENTRY_BYTES + CRC);
					candidate = new PhantomCombatKnowledgeManifest(directory, lineage(bytes), content, List.of());
					if ((candidate.parse(bytes).revision() & 1) != slot) { continue; }
				}
				catch (IOException e) { continue; }
				if (fallback != null && !fallback.lineage().equals(candidate.lineage())) { throw controlFault; }
				fallback = candidate;
			}
			if (fallback == null) { throw controlFault; }
			return fallback;
		}
	}

	private static UUID lineage(ByteBuffer bytes) { return new UUID(bytes.getLong(8), bytes.getLong(16)); }

	static PhantomCombatKnowledgeManifest create(Path directory, byte[] content, List<byte[]> legacyProof, UUID lineage) throws IOException
	{
		final var manifest = new PhantomCombatKnowledgeManifest(directory, lineage, content, List.copyOf(legacyProof));
		final var buffer = manifest.identity(CONTROL_MAGIC, manifest.controlHeader() + 2 * PIN_BYTES);
		buffer.putInt(legacyProof.size());
		legacyProof.forEach(buffer::put);
		buffer.putInt(checksum(buffer, 0, buffer.position())).put(pinBytes(0, 0)).rewind();
		manifest.atomicWrite(manifest._control, buffer, false);
		manifest._pin = new Pin(0, 0);
		return manifest;
	}

	private void readPins(ByteBuffer bytes) throws IOException
	{
		for (int slot = 0; slot < 2; slot++)
		{
			final int offset = controlHeader() + slot * PIN_BYTES;
			final long revision = bytes.getLong(offset);
			final int crc = bytes.getInt(offset + Long.BYTES);
			final int check = bytes.getInt(offset + PIN_BYTES - CRC);
			if (slot == 1 && revision == 0 && crc == 0 && check == 0) { continue; }
			if (revision < 0 || (revision & 1) != slot || check != checksum(bytes, offset, PIN_BYTES - CRC))
			{
				_badPin = true;
				continue;
			}
			if (_pin != null && Math.abs(revision - _pin.revision()) != 1) { _badPin = true; }
			final var candidate = new Pin(revision, crc);
			if (_pin == null || revision > _pin.revision())
			{
				_previousPin = _pin;
				_pin = candidate;
			}
			else { _previousPin = candidate; }
		}
		if (_pin == null) { throw new IOException("Invalid packed V2 commit watermark"); }
	}

	Candidates candidates()
	{
		State latest = null;
		State prior = null;
		boolean invalid = false;
		for (int slot = 0; slot < 2; slot++)
		{
			if (!Files.exists(slot(slot), LinkOption.NOFOLLOW_LINKS)) { continue; }
			try
			{
				final var state = parse(read(slot(slot), MANIFEST_HEADER + ENTRY_BYTES + CRC, MANIFEST_HEADER + MAX_RUNS * ENTRY_BYTES + CRC));
				if ((state.revision() & 1) != slot || !matchesPins(state))
				{ throw new IOException("Packed V2 manifest differs from its watermark"); }
				if (latest == null || state.revision() > latest.revision())
				{
					prior = latest;
					latest = state;
				}
				else { prior = state; }
			}
			catch (IOException e) { invalid = true; }
		}
		if (latest == null) { return new Candidates(null, null, _pin == null || invalid || _badPin || _pin.revision() != 0); }
		if (prior != null && (latest.revision() - prior.revision() != 1 || latest.commits() < prior.commits()
			|| latest.commits() - prior.commits() > 1))
		{ return new Candidates(prior, null, true); }
		if (_pin == null) { return new Candidates(latest, prior, true); }
		final boolean acknowledged = latest.revision() == _pin.revision();
		final boolean pinnedPrevious = prior != null && prior.revision() == _pin.revision();
		final boolean first = latest.revision() == 1 && _pin.revision() == 0;
		final boolean recoverable = latest.revision() > _pin.revision() && (pinnedPrevious || first);
		return new Candidates(latest, prior, (!acknowledged && !recoverable) || (_badPin && !recoverable) || invalid
			|| (latest.revision() > 1 && prior == null));
	}

	private boolean matchesPins(State state)
	{
		if (_pin == null) { return true; }
		if (state.revision() > _pin.revision()) { return state.revision() - _pin.revision() == 1; }
		if (state.revision() == _pin.revision()) { return state.crc() == _pin.crc(); }
		return _previousPin == null || state.revision() != _previousPin.revision() || state.crc() == _previousPin.crc();
	}

	void confirm(State state) throws IOException
	{
		if (_pin == null) { throw new IOException("V2 revision has no readable commit watermark"); }
		if (state.revision() <= _pin.revision()) { return; }
		// POSIX permits a directory channel. Windows Java NIO exposes no directory metadata force; the
		// forced watermark detects a lost rename there and prevents reopening the store for writes.
		if ("/".equals(_directory.getFileSystem().getSeparator()))
		{
			try (var directory = FileChannel.open(_directory, StandardOpenOption.READ)) { directory.force(true); }
		}
		try (var channel = FileChannel.open(_control, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
		{
			channel.position(controlHeader() + (state.revision() & 1) * PIN_BYTES);
			PhantomCombatKnowledgeRun.writeFully(channel, pinBytes(state.revision(), state.crc()));
			channel.force(true);
		}
		_previousPin = _pin;
		_pin = new Pin(state.revision(), state.crc());
	}

	State publish(long revision, long commits, List<Descriptor> runs) throws IOException
	{
		final var bytes = identity(MANIFEST_MAGIC, MANIFEST_HEADER + runs.size() * ENTRY_BYTES + CRC);
		bytes.putLong(revision).putLong(commits).putInt(runs.size());
		for (Descriptor run : runs)
		{
			bytes.putLong(run.id()).putLong(run.first()).putLong(run.last()).putLong(run.receipts()).putLong(run.rows()).putInt(run.dataCrc());
		}
		bytes.putInt(checksum(bytes, 0, bytes.position())).rewind();
		final var state = parse(bytes);
		atomicWrite(slot((int) (revision & 1)), bytes, true);
		return state;
	}

	private State parse(ByteBuffer bytes) throws IOException
	{
		if (!identity(MANIFEST_MAGIC, ID_BYTES).rewind().equals(bytes.duplicate().limit(ID_BYTES)))
		{ throw new IOException("Invalid V2 manifest lineage"); }
		final long revision = bytes.getLong(ID_BYTES), commits = bytes.getLong(ID_BYTES + Long.BYTES);
		final int count = bytes.getInt(MANIFEST_HEADER - Integer.BYTES);
		final int crc = checksum(bytes, 0, bytes.capacity() - CRC);
		if (revision <= 0 || commits <= 0 || count <= 0 || count > MAX_RUNS
			|| bytes.capacity() != MANIFEST_HEADER + count * ENTRY_BYTES + CRC || bytes.getInt(bytes.capacity() - CRC) != crc)
		{ throw new IOException("Invalid V2 generation manifest"); }
		final var records = bytes.duplicate().position(MANIFEST_HEADER);
		final var runs = new ArrayList<Descriptor>(count);
		final var ids = new HashSet<Long>();
		long last = 0, used = 0;
		for (int i = 0; i < count; i++)
		{
			final var run = new Descriptor(records.getLong(), records.getLong(), records.getLong(), records.getLong(), records.getLong(), records.getInt());
			if (run.id() <= 0 || run.id() > revision || !ids.add(run.id()) || run.first() <= 0 || run.first() - 1 != last
				|| run.last() < run.first() || run.receipts() < run.last() - run.first() + 1
				|| run.receipts() > DISK_BUDGET / PhantomCombatKnowledgeStore.Receipt.BYTES || run.rows() <= 0
				|| run.rows() > DISK_BUDGET / PhantomCombatKnowledgeRun.ROW || run.rows() > run.receipts() * PhantomCombatKnowledge.MAX_ROWS_PER_RECEIPT)
			{ throw new IOException("Invalid V2 run membership"); }
			used += run.bytes();
			if (used > DISK_BUDGET) { throw new IOException("V2 run inventory exceeds disk budget"); }
			last = run.last();
			runs.add(run);
		}
		if (last != commits || !ids.contains(revision)) { throw new IOException("V2 manifest commit ordinal or publication is missing"); }
		return new State(revision, commits, List.copyOf(runs), crc);
	}

	void discardStaging() throws IOException
	{
		discardTemporary(temporaryRun());
		discardTemporary(temporaryMetadata());
	}

	private static void discardTemporary(Path path) throws IOException
	{
		if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) { return; }
		if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Invalid V2 staging path"); }
		Files.delete(path);
	}

	private void atomicWrite(Path destination, ByteBuffer bytes, boolean replace) throws IOException
	{
		final var temporary = temporaryMetadata();
		// The reserved staging filename is only used under writer.lock. It is never a committed file.
		discardTemporary(temporary);
		try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS))
		{
			PhantomCombatKnowledgeRun.writeFully(channel, bytes);
			channel.force(true);
		}
		if (replace) { Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
		else { Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE); }
	}

	private ByteBuffer identity(int magic, int size)
	{
		return ByteBuffer.allocate(size).putInt(magic).putInt(VERSION).putLong(_lineage.getMostSignificantBits())
			.putLong(_lineage.getLeastSignificantBits()).put(_content);
	}

	private static ByteBuffer pinBytes(long revision, int crc)
	{
		final var bytes = ByteBuffer.allocate(PIN_BYTES).putLong(revision).putInt(crc);
		return bytes.putInt(checksum(bytes, 0, bytes.position())).rewind();
	}

	private static ByteBuffer read(Path path, int minimum, int maximum) throws IOException
	{
		try (var channel = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final long size = channel.size();
			if (size < minimum || size > maximum) { throw new IOException("Invalid V2 manifest or control length"); }
			final var bytes = ByteBuffer.allocate((int) size);
			while (bytes.hasRemaining())
			{
				if (channel.read(bytes) < 0) { throw new IOException("Truncated V2 manifest or control"); }
			}
			return bytes.rewind();
		}
	}

	private static int checksum(ByteBuffer bytes, int offset, int length)
	{
		final var crc = new CRC32C();
		crc.update(bytes.array(), offset, length);
		return (int) crc.getValue();
	}
}
