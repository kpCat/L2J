package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32C;

/** Read-only V1 compatibility. All IEEE-754 fields and original sample identities are preserved. */
public final class PhantomCombatLegacyKnowledge
{
	private static final int MAX_BYTES = 16 * 1024 * 1024;
	private static final int CONTEXT_LIMIT = 16000, PROFILE_LIMIT = 32, SAMPLE_LIMIT = 8192;

	public record Key(int route, int classId, int gear, int target, int targetGear, int resources, int situation,
		int skill, int rank, long definition, int previous) { }

	public record Stats(double count, double mean, double squares, long updated) { }

	public record Sample(UUID boot, int actor, long epoch, int target, int instance, long spawn, int skill, int rank,
		int previous) { }

	public record Snapshot(int bytes, long crc, String sha256, long revision, long experiments, Map<Key, Stats> shared,
		Map<Long, Map<Key, Stats>> personal, Set<Sample> samples)
	{
		public PhantomCombatKnowledge.Source source() { return PhantomCombatKnowledge.Source.LEGACY_V1; }
		public int levelBand() { return PhantomCombatKnowledge.UNKNOWN; }
		public PhantomCombatKnowledge.Effects effects() { return PhantomCombatKnowledge.Effects.UNKNOWN_EFFECTS; }

		/** Exact raw legacy values; keep shared, personal, base and sequence as separate lookup coordinates. */
		public Stats exact(long profile, Key key)
		{
			return profile == 0 ? shared.get(key) : personal.getOrDefault(profile, Map.of()).get(key);
		}

		/** Reproduce the old prediction for an exact legacy base key and optional preceding skill. */
		public double multiplier(long profile, Key base, int precedingSkill, long now)
		{
			if (base.previous() != 0) { throw new IllegalArgumentException("Expected a V1 base key"); }
			final var sequence = new Key(base.route(), base.classId(), base.gear(), base.target(), base.targetGear(),
				base.resources(), base.situation(), base.skill(), base.rank(), base.definition(), precedingSkill);
			return PhantomCombatExperience.combineResiduals(residual(exact(0, base), now),
				profile <= 0 ? 0 : residual(exact(profile, base), now),
				profile <= 0 || precedingSkill == 0 || !PhantomCombatExperience.usesSequence(base.route())
					? 0 : residual(exact(profile, sequence), now));
		}

		private static double residual(Stats value, long now)
		{
			return value == null ? 0 : PhantomCombatExperience.checkpointResidual(value.count(), value.mean(),
				value.squares(), value.updated(), now);
		}
	}

	record Archive(byte[] data, Snapshot snapshot) { }

	public static Snapshot read(Path source) throws IOException { return archive(source).snapshot(); }

	static Archive archive(Path source) throws IOException
	{
		final byte[] data;
		try (var input = FileChannel.open(source, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final long size = input.size();
			if (size < 40 || size > MAX_BYTES) { throw new IOException("Invalid V1 checkpoint length"); }
			final var bytes = ByteBuffer.allocate((int) size);
			while (bytes.hasRemaining())
			{
				if (input.read(bytes) < 0) { throw new IOException("Truncated V1 checkpoint"); }
			}
			if (input.size() != size) { throw new IOException("V1 checkpoint changed while reading"); }
			data = bytes.array();
		}
		return archive(data);
	}

	static Archive archive(byte[] data) throws IOException
	{
		if (data.length < 40 || data.length > MAX_BYTES) { throw new IOException("Invalid V1 checkpoint length"); }
		final var body = ByteBuffer.wrap(data);
		final int length = data.length - Long.BYTES;
		final var crc = new CRC32C();
		crc.update(data, 0, length);
		if (body.getLong(length) != crc.getValue() || body.getInt() != 1)
		{ throw new IOException("Invalid V1 format or CRC32C"); }
		body.limit(length);
		final long revision = body.getLong();
		final long experiments = body.getLong();
		if (revision < 0 || experiments < 0) { throw new IOException("Invalid V1 revision"); }
		final var shared = stats(body, CONTEXT_LIMIT);
		final var personal = new HashMap<Long, Map<Key, Stats>>();
		int total = 0;
		for (int i = count(body, CONTEXT_LIMIT, 12); i > 0; i--)
		{
			final long profile = body.getLong();
			final var values = stats(body, PROFILE_LIMIT);
			total += values.size();
			if (profile <= 0 || total > CONTEXT_LIMIT || personal.put(profile, values) != null)
			{ throw new IOException("Invalid V1 personal identity or total"); }
		}
		final var samples = new HashSet<Sample>();
		for (int i = count(body, SAMPLE_LIMIT, 56); i > 0; i--)
		{
			final var sample = new Sample(new UUID(body.getLong(), body.getLong()), body.getInt(), body.getLong(),
				body.getInt(), body.getInt(), body.getLong(), body.getInt(), body.getInt(), body.getInt());
			if (!samples.add(sample)) { throw new IOException("Duplicate V1 sample"); }
		}
		if (body.hasRemaining()) { throw new IOException("Trailing data in V1 checkpoint"); }
		return new Archive(data, new Snapshot(data.length, crc.getValue(), sha256(data), revision, experiments, shared,
			Map.copyOf(personal), Set.copyOf(samples)));
	}

	private static Map<Key, Stats> stats(ByteBuffer body, int limit) throws IOException
	{
		final var values = new HashMap<Key, Stats>();
		for (int i = count(body, limit, 80); i > 0; i--)
		{
			final var key = new Key(body.getInt(), body.getInt(), body.getInt(), body.getInt(), body.getInt(),
				body.getInt(), body.getInt(), body.getInt(), body.getInt(), body.getLong(), body.getInt());
			final var stats = new Stats(body.getDouble(), body.getDouble(), body.getDouble(), body.getLong());
			if (!(stats.count() > 0 && stats.count() <= 256 && Math.abs(stats.mean()) <= 0.5 && stats.squares() >= 0
				&& stats.squares() <= 0.25 && stats.updated() > 0) || values.put(key, stats) != null)
			{ throw new IOException("Invalid V1 statistics"); }
		}
		return Map.copyOf(values);
	}

	private static int count(ByteBuffer body, int cap, int bytes) throws IOException
	{
		if (body.remaining() < Integer.BYTES) { throw new IOException("Truncated V1 count"); }
		final int count = body.getInt();
		if (count < 0 || count > cap || count > body.remaining() / bytes) { throw new IOException("Invalid V1 count"); }
		return count;
	}

	static String sha256(byte[] data)
	{
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	private PhantomCombatLegacyKnowledge() { }
}
