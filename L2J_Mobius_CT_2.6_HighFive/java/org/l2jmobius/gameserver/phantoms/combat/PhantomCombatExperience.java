/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.function.DoubleSupplier;
import java.util.zip.CRC32C;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;

/** Capped empirical correction for witnessed native damage. No dependency on the archived TRAIN modes. */
public final class PhantomCombatExperience
{
	private static final System.Logger LOGGER = System.getLogger(PhantomCombatExperience.class.getName());
	private static final int FORMAT = 1;
	private static final int CONTEXT_LIMIT = 16000;
	private static final int RECEIPT_LIMIT = 8192;
	private static final int PROFILE_LIMIT = 32;
	private static final int ACTIVE_LIMIT = 256;
	private static final long HALF_LIFE = 7 * 24 * 60 * 60 * 1000L;
	private static final int MAX_BYTES = 16 * 1024 * 1024;
	private static final long MAX_ACTION_NANOS = 8_000_000_000L;
	private static volatile PhantomCombatExperience _active;

	record Context(int route, int clazz, int gear, int targetArchetype, int targetGear, int ownResources, int situation)
	{
	}

	private record Key(Context context, int skill, int rank, long definition, int previous)
	{
	}

	private record Episode(UUID boot, int actor, long epoch, Target target)
	{
	}

	private record Sample(Episode episode, int skill, int rank, int precedingSkill)
	{
	}

	private record Accepted(long profile, Episode episode, Key key, int classIndex, int weapon, double estimate,
		long priorReceipt, long submittedNanos)
	{
	}

	private record Previous(Episode episode, int skill, long time)
	{
	}

	private record Stats(double count, double mean, double squares, long updatedAt)
	{
		double weight(long now)
		{
			return count * Math.pow(0.5, Math.max(0, now - updatedAt) / (double) HALF_LIFE);
		}

		Stats add(double value, long now)
		{
			final double weight = weight(now);
			return new Stats(Math.min(256, weight + 1), mean + (value - mean) / (weight + 1),
				squares + (value * value - squares) / (weight + 1), Math.max(updatedAt, now));
		}

		double residual(long now)
		{
			final double weight = weight(now);
			if (weight < 8) { return 0; }
			final double variance = Math.max(0, squares - mean * mean);
			return Math.clamp(mean * weight / (weight + 12) / (1 + variance), -0.15, 0.15);
		}
	}

	private final Path _directory;
	private final UUID _boot = UUID.randomUUID();
	private final java.util.SplittableRandom _random = new java.util.SplittableRandom(_boot.getLeastSignificantBits());
	private final Map<Key, Stats> _shared = new LinkedHashMap<>();
	private final Map<Long, Map<Key, Stats>> _personal = new LinkedHashMap<>();
	private final Map<Sample, Boolean> _samples = new LinkedHashMap<>();
	private final Map<Integer, Accepted> _accepted = new LinkedHashMap<>();
	private final Map<Integer, Previous> _previous = new LinkedHashMap<>();
	private final Map<Long, Long> _explored = new LinkedHashMap<>();
	private int _personalCount;
	private long _revision;
	private long _savedRevision;
	private long _experiments;
	private ScheduledFuture<?> _checkpoint;
	private boolean _currentValid;

	public PhantomCombatExperience(Path directory)
	{
		_directory = directory.toAbsolutePath().normalize();
	}

	public static void start(Path datapack)
	{
		if (!Boolean.parseBoolean(System.getProperty("phantom.combat.adaptive", "true"))) { return; }
		final var memory = new PhantomCombatExperience(datapack.resolve("data/phantoms/combat/learned"));
		memory.load();
		memory._checkpoint = ThreadPool.scheduleAtFixedRate(memory::checkpoint, 60_000, 60_000);
		_active = memory;
	}

	public static void stop()
	{
		final var memory = _active;
		if (memory == null) { return; }
		_active = null;
		if (memory._checkpoint != null) { memory._checkpoint.cancel(false); }
		memory.checkpoint();
	}

	static PhantomCombatExperience active() { return _active; }

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now)
	{
		if (profile <= 0 || epoch <= 0 || target.spawnGeneration() <= 0 || !(estimate > 0) || !Double.isFinite(estimate)) { return; }
		final var episode = new Episode(_boot, actor, epoch, target);
		final int previous = previous(episode, now);
		_accepted.put(actor, new Accepted(profile, episode, new Key(context, skill, rank, definition, previous),
			classIndex, weapon, estimate, priorReceipt, now));
		trim(_accepted, ACTIVE_LIMIT);
	}

	synchronized void observe(DamageReceipt receipt, long now, long millis)
	{
		if (receipt == null || receipt.skill() == null || !(receipt.hp() > 0) || !Double.isFinite(receipt.hp())) { return; }
		final var action = _accepted.get(receipt.actorObjectId());
		if (action == null || receipt.epoch() != action.episode().epoch() || !receipt.target().equals(action.episode().target())
			|| receipt.sequence() <= action.priorReceipt() || receipt.observedNanos() < action.submittedNanos()
			|| receipt.observedNanos() > now || now - action.submittedNanos() > MAX_ACTION_NANOS) { return; }
		final var hit = receipt.skill();
		final var key = action.key();
		if (hit.skillId() != key.skill() || hit.skillLevel() != key.rank() || hit.classId() != key.context().clazz()
			|| hit.classIndex() != action.classIndex() || hit.weaponObjectId() != action.weapon()) { return; }
		_accepted.remove(receipt.actorObjectId());
		_previous.put(receipt.actorObjectId(), new Previous(action.episode(), key.skill(), receipt.observedNanos()));
		trim(_previous, ACTIVE_LIMIT);
		final double outcome = Math.clamp(receipt.hp() / action.estimate() - 1, -0.50, 0.50);
		if (newSample(action.episode(), key.skill(), key.rank(), 0))
		{
			update(action.profile(), new Key(key.context(), key.skill(), key.rank(), key.definition(), 0), outcome, millis);
			_revision++;
		}
		if (key.previous() != 0 && newSample(action.episode(), key.skill(), key.rank(), key.previous()))
		{
			update(action.profile(), key, outcome, millis);
			_revision++;
		}
	}

	private boolean newSample(Episode episode, int skill, int rank, int precedingSkill)
	{
		if (_samples.putIfAbsent(new Sample(episode, skill, rank, precedingSkill), Boolean.TRUE) != null) { return false; }
		trim(_samples, RECEIPT_LIMIT);
		return true;
	}

	private int previous(Episode episode, long now)
	{
		final var previous = _previous.get(episode.actor());
		return previous != null && previous.episode().equals(episode) && now >= previous.time()
			&& now - previous.time() < MAX_ACTION_NANOS ? previous.skill() : 0;
	}

	private void update(long profile, Key key, double value, long now)
	{
		_shared.put(key, _shared.getOrDefault(key, new Stats(0, 0, 0, now)).add(value, now));
		trim(_shared, CONTEXT_LIMIT);
		final var personal = _personal.computeIfAbsent(profile, _ -> new LinkedHashMap<>());
		if (!personal.containsKey(key))
		{
			if (personal.size() >= PROFILE_LIMIT) { personal.remove(personal.keySet().iterator().next()); _personalCount--; }
			_personalCount++;
		}
		personal.put(key, personal.getOrDefault(key, new Stats(0, 0, 0, now)).add(value, now));
		if (_personalCount > CONTEXT_LIMIT)
		{
			final var oldest = _personal.keySet().iterator().next();
			_personalCount -= _personal.remove(oldest).size();
		}
	}

	synchronized double multiplier(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, long now, long millis)
	{
		final int previous = previous(new Episode(_boot, actor, epoch, target), now);
		final var base = new Key(context, skill, rank, definition, 0);
		final var sequence = new Key(context, skill, rank, definition, previous);
		final var local = _personal.getOrDefault(profile, Map.of());
		return 1 + Math.clamp(residual(_shared, base, millis) * 0.55 + residual(local, base, millis) * 0.30
			+ (previous == 0 ? 0 : residual(local, sequence, millis) * 0.15), -0.15, 0.15);
	}

	private static double residual(Map<Key, Stats> values, Key key, long now)
	{
		final Stats stats = values.get(key);
		return stats == null ? 0 : stats.residual(now);
	}

	synchronized boolean explore(long profile, Context context, int skill, int rank, long definition,
		double distanceFromBest, long now, DoubleSupplier random)
	{
		final var key = new Key(context, skill, rank, definition, 0);
		final var observations = _shared.get(key);
		if (distanceFromBest > 0.10 || distanceFromBest < 0 || observations != null && observations.count() >= 8
			|| now - _explored.getOrDefault(profile, now - MAX_ACTION_NANOS) < MAX_ACTION_NANOS || random.getAsDouble() >= 0.05)
		{
			return false;
		}
		_explored.put(profile, now);
		trim(_explored, ACTIVE_LIMIT);
		_experiments++;
		return true;
	}

	boolean explore(long profile, Context context, int skill, int rank, long definition, double distanceFromBest, long now)
	{
		return explore(profile, context, skill, rank, definition, distanceFromBest, now, _random::nextDouble);
	}

	private static void trim(Map<?, ?> entries, int limit)
	{
		if (entries.size() > limit) { entries.remove(entries.keySet().iterator().next()); }
	}

	private record Snapshot(Map<Key, Stats> shared, Map<Long, Map<Key, Stats>> personal, Map<Sample, Boolean> samples,
		long revision, long experiments)
	{
	}

	private synchronized Snapshot snapshot()
	{
		final var personal = new LinkedHashMap<Long, Map<Key, Stats>>();
		_personal.forEach((profile, stats) -> personal.put(profile, new LinkedHashMap<>(stats)));
		return new Snapshot(new LinkedHashMap<>(_shared), personal, new LinkedHashMap<>(_samples), _revision, _experiments);
	}

	private final java.util.concurrent.locks.ReentrantLock _writer = new java.util.concurrent.locks.ReentrantLock();

	public void checkpoint()
	{
		_writer.lock();
		try
		{
			final var snapshot = snapshot();
			if (snapshot.revision() == _savedRevision) { return; }
			final var bytes = new ByteArrayOutputStream();
			try (var stream = new DataOutputStream(bytes))
			{
				stream.writeInt(FORMAT);
				stream.writeLong(snapshot.revision());
				stream.writeLong(snapshot.experiments());
				writeStats(stream, snapshot.shared());
				stream.writeInt(snapshot.personal().size());
				for (var profile : snapshot.personal().entrySet())
				{
					stream.writeLong(profile.getKey());
					writeStats(stream, profile.getValue());
				}
				stream.writeInt(snapshot.samples().size());
				for (Sample sample : snapshot.samples().keySet())
				{
					final var e = sample.episode();
					stream.writeLong(e.boot().getMostSignificantBits());
					stream.writeLong(e.boot().getLeastSignificantBits());
					stream.writeInt(e.actor());
					stream.writeLong(e.epoch());
					stream.writeInt(e.target().objectId());
					stream.writeInt(e.target().instanceId());
					stream.writeLong(e.target().spawnGeneration());
					stream.writeInt(sample.skill());
					stream.writeInt(sample.rank());
					stream.writeInt(sample.precedingSkill());
				}
				final var crc = new CRC32C();
				crc.update(bytes.toByteArray());
				stream.writeLong(crc.getValue());
			}
			final var next = bytes.toByteArray();
			if (next.length > MAX_BYTES) { throw new IOException("Combat checkpoint exceeds its cap"); }
			Files.createDirectories(_directory);
			final Path current = _directory.resolve("experience-v1.bin");
			final Path previous = _directory.resolve("experience-v1.previous");
			final Path writing = Files.createTempFile(_directory, "experience-v1-", ".writing");
			try
			{
				Files.write(writing, next);
				if (_currentValid && Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS))
				{
					Files.move(current, previous, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				}
				Files.move(writing, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				_currentValid = true;
			}
			finally { Files.deleteIfExists(writing); }
			_savedRevision = snapshot.revision();
			LOGGER.log(System.Logger.Level.INFO, "Combat experience checkpoint v1 shared={0} personalProfiles={1} episodes={2} updates={3} experiments={4}",
				snapshot.shared().size(), snapshot.personal().size(), snapshot.samples().size(), snapshot.revision(), snapshot.experiments());
		}
		catch (IOException | RuntimeException e)
		{
			LOGGER.log(System.Logger.Level.WARNING, "Combat experience checkpoint failed", e);
		}
		finally { _writer.unlock(); }
	}

	public void load()
	{
		for (String name : new String[] { "experience-v1.bin", "experience-v1.previous" })
		{
			final Path file = _directory.resolve(name);
			try
			{
				if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { continue; }
				final long size = Files.size(file);
				if (size < 32 || size > MAX_BYTES) { throw new IOException("Invalid checkpoint size " + size); }
				final byte[] data = Files.readAllBytes(file);
				final int body = data.length - Long.BYTES;
				final var crc = new CRC32C();
				crc.update(data, 0, body);
				final var stream = new DataInputStream(new ByteArrayInputStream(data));
				if (stream.readInt() != FORMAT) { throw new IOException("Incompatible checkpoint format"); }
				final long revision = stream.readLong(), experiments = stream.readLong();
				final var shared = readStats(stream, CONTEXT_LIMIT);
				final var personal = new LinkedHashMap<Long, Map<Key, Stats>>();
				int total = 0;
				for (int i = boundedCount(stream, CONTEXT_LIMIT); i > 0; i--)
				{
					final long profile = stream.readLong();
					final var stats = readStats(stream, PROFILE_LIMIT);
					total += stats.size();
					if (profile <= 0 || total > CONTEXT_LIMIT || personal.put(profile, stats) != null)
					{
						throw new IOException("Invalid personal checkpoint identity or count");
					}
				}
				final var samples = new LinkedHashMap<Sample, Boolean>();
				for (int i = boundedCount(stream, RECEIPT_LIMIT); i > 0; i--)
				{
					final var boot = new UUID(stream.readLong(), stream.readLong());
					final int actor = stream.readInt();
					final long epoch = stream.readLong();
					final var target = new Target(stream.readInt(), stream.readInt(), stream.readLong());
					final var sample = new Sample(new Episode(boot, actor, epoch, target), stream.readInt(), stream.readInt(), stream.readInt());
					if (samples.put(sample, Boolean.TRUE) != null)
					{
						throw new IOException("Duplicate combat episode");
					}
				}
				if (revision < 0 || experiments < 0 || stream.available() != Long.BYTES || stream.readLong() != crc.getValue())
				{
					throw new IOException("Invalid combat checkpoint CRC " + HexFormat.of().toHexDigits(crc.getValue()));
				}
				synchronized (this)
				{
					_shared.clear(); _shared.putAll(shared);
					_personal.clear(); _personal.putAll(personal);
					_samples.clear(); _samples.putAll(samples);
					_personalCount = total;
					_experiments = experiments;
					_revision = revision;
					_savedRevision = revision;
					_currentValid = name.endsWith(".bin");
				}
				LOGGER.log(System.Logger.Level.INFO, "Combat experience loaded {0} v1 shared={1} personal={2} episodes={3} updates={4}",
					name, shared.size(), total, samples.size(), revision);
				return;
			}
			catch (IOException | RuntimeException e)
			{
				LOGGER.log(System.Logger.Level.WARNING, "Combat experience checkpoint rejected " + name, e);
			}
		}
	}

	private static int boundedCount(DataInputStream stream, int limit) throws IOException
	{
		final int count = stream.readInt();
		if (count < 0 || count > limit) { throw new IOException("Invalid combat checkpoint count"); }
		return count;
	}

	private static void writeStats(DataOutputStream stream, Map<Key, Stats> values) throws IOException
	{
		stream.writeInt(values.size());
		for (var entry : values.entrySet())
		{
			final var key = entry.getKey();
			final var context = key.context();
			stream.writeInt(context.route());
			stream.writeInt(context.clazz());
			stream.writeInt(context.gear());
			stream.writeInt(context.targetArchetype());
			stream.writeInt(context.targetGear());
			stream.writeInt(context.ownResources());
			stream.writeInt(context.situation());
			stream.writeInt(key.skill());
			stream.writeInt(key.rank());
			stream.writeLong(key.definition());
			stream.writeInt(key.previous());
			final var stats = entry.getValue();
			stream.writeDouble(stats.count());
			stream.writeDouble(stats.mean());
			stream.writeDouble(stats.squares());
			stream.writeLong(stats.updatedAt());
		}
	}

	private static Map<Key, Stats> readStats(DataInputStream stream, int limit) throws IOException
	{
		final var result = new LinkedHashMap<Key, Stats>();
		for (int i = boundedCount(stream, limit); i > 0; i--)
		{
			final var context = new Context(stream.readInt(), stream.readInt(), stream.readInt(), stream.readInt(), stream.readInt(),
				stream.readInt(), stream.readInt());
			final var key = new Key(context, stream.readInt(), stream.readInt(), stream.readLong(), stream.readInt());
			final var stats = new Stats(stream.readDouble(), stream.readDouble(), stream.readDouble(), stream.readLong());
			if (!(stats.count() > 0 && stats.count() <= 256 && Math.abs(stats.mean()) <= 0.5
				&& stats.squares() >= 0 && stats.squares() <= 0.25 && stats.updatedAt() > 0)
				|| result.put(key, stats) != null)
			{
				throw new IOException("Invalid combat checkpoint statistics");
			}
		}
		return result;
	}
}
