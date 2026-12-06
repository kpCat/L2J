package org.l2jmobius.gameserver.phantoms.combat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningObservation060.Facts;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Pending;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Phase;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.OrdinaryBoundary;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;

/** One bounded GS observation. Only the checkpoint thread projects or serializes the immutable handoff. */
final class PhantomCombatDemand060
{
	static final long WINDOW_NANOS = Duration.ofMinutes(20).toNanos();
	private static final long CAPTURE_NANOS = 600_000;
	private static final int QUEUE_LIMIT = 256, ROW_LIMIT = 4096, REPLAY_LIMIT = 1024, BYTE_LIMIT = 8 * 1024 * 1024;
	private static final String ARCHIVE_SCHEMA = "combat-demand/060/1";
	static final String RETRY_SCHEMA = "combat-demand/060/2";
	private static final java.util.regex.Pattern HASH = java.util.regex.Pattern.compile("[a-f0-9]{64}");
	private static final java.util.regex.Pattern REASON = java.util.regex.Pattern.compile("[A-Z][A-Z0-9_]{0,71}");

	record Row(String key, String group, long count, String refusal, Context context, Facts observed)
	{
		Row(String key, String group, long count, String refusal, Context context)
		{
			this(key, group, count, refusal, context, null);
		}
	}
	record DocumentStats(long captures, long projected, long replayable, long fullHp, long fullMp, long duplicate, long dropped,
		long captureP50, long captureP95, long captureMax, long projectionP50, long projectionP95, long projectionMax) { }
	record Snapshot(boolean sealed, long elapsedNanos, long seen, long observedRecords, List<Row> rows, DocumentStats metrics)
	{
		Snapshot { rows = List.copyOf(rows); }
	}

	private record Encounter(int actor, long epoch, Target target) { }
	private record Stamp(double hp, double mp, double npcHp, long npcAttack, long ownAttack, int weapon,
		boolean moving, boolean npcMoving, OrdinaryBoundary boundary) { }
	private record Sample(Facts observed, String refusal, PhantomOpeningProjection060.Snapshot facts) { }
	private record Stored(Row row, String encoded, String observed) { }

	private final long _started;
	private final ReentrantLock _handoff = new ReentrantLock();
	private final HashMap<Encounter, Stamp> _last = new HashMap<>();
	private final ArrayDeque<Sample> _queue = new ArrayDeque<>();
	private final LinkedHashMap<String, Stored> _rows = new LinkedHashMap<>();
	private final LongAdder _seen = new LongAdder(), _captured = new LongAdder(), _dropped = new LongAdder(), _duplicates = new LongAdder();
	private final LongAdder _fullHp = new LongAdder(), _fullMp = new LongAdder();
	private final Timing _captureTime = new Timing(), _projectionTime = new Timing();
	private volatile PhantomCombatScenarioGenerator _generator;
	private volatile boolean _sealed;
	private long _projected;
	private int _replayable, _bytes;
	private byte[] _final;

	PhantomCombatDemand060(long startedNanos) { _started = startedNanos; }

	void prepare(PhantomCombatScenarioGenerator generator) { _generator = generator; }
	boolean sealed() { return _sealed; }

	void observe(Player actor, Monster npc, OrdinaryBoundary boundary, boolean normalAttack, Predicate<Skill> admitted)
	{
		final long now = System.nanoTime();
		if (_sealed || now - _started >= WINDOW_NANOS) { return; }
		_seen.increment();
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.player() != actor || !owner.isCurrent() || owner.sealed()
			|| !owner.nativeObservationHealthy() || actor.getTarget() != npc) { return; }
		final var target = npc.getNativeEvidenceTarget();
		final var weapon = actor.getActiveWeaponItem();
		final int weaponId = weapon == null ? 0 : weapon.getId();
		if (!admit(new Encounter(actor.getObjectId(), owner.epoch(), target),
			new Stamp(actor.getCurrentHp(), actor.getCurrentMp(), npc.getCurrentHp(), npc.getAttackEndTime(),
				actor.getAttackEndTime(), weaponId, actor.isMoving(), npc.isMoving(), boundary))) { return; }
		_captured.increment();
		try
		{
			final long deadline = now + CAPTURE_NANOS;
			PhantomOpeningProjection060.Snapshot facts = null;
			String refusal = null;
			try { facts = PhantomOpeningProjection060.capture(actor, npc, normalAttack, admitted, deadline); }
			catch (RuntimeException rejected) { refusal = tag(rejected); }
			final var observed = PhantomOpeningObservation060.observe(actor, npc, boundary, normalAttack, admitted, deadline);
			if (actor.getNativeWorkOwner() != owner || !owner.isCurrent() || owner.sealed() || !owner.nativeObservationHealthy()
				|| actor.getTarget() != npc || !target.equals(npc.getNativeEvidenceTarget()))
			{ _dropped.increment(); return; }
			if (observed.hp() == observed.maxHp()) { _fullHp.increment(); }
			if (observed.mp() == observed.maxMp()) { _fullMp.increment(); }
			if (facts != null && (observed.profession() != facts.profession() || observed.level() != facts.level()
				|| observed.npc() != facts.npc() || observed.weapon() != facts.loadout().variant().itemId()
				|| observed.hp() != facts.actor().hp() || observed.mp() != facts.actor().mp() || observed.enemyHp() != facts.enemyHp()))
			{
				facts = null;
				refusal = "CHANGED_DURING_OBSERVATION";
			}
			// A scene may change between the two reads even when the owned target stays selected.
			if (!observed.consistentSceneRefusal(refusal)) { refusal = "CHANGED_DURING_OBSERVATION"; }
			offer(new Sample(observed, refusal, facts));
		}
		catch (RuntimeException unreadable) { _dropped.increment(); }
		finally { _captureTime.record(System.nanoTime() - now); }
	}

	private boolean admit(Encounter encounter, Stamp stamp)
	{
		if (!_handoff.tryLock()) { _dropped.increment(); return false; }
		try
		{
			if (_sealed) { return false; }
			if (stamp.equals(_last.get(encounter))) { _duplicates.increment(); return false; }
			if (_queue.size() >= QUEUE_LIMIT || _last.size() >= ROW_LIMIT && !_last.containsKey(encounter))
			{ _dropped.increment(); return false; }
			_last.put(encounter, stamp);
			return true;
		}
		finally { _handoff.unlock(); }
	}

	private void offer(Sample row)
	{
		if (!_handoff.tryLock()) { _dropped.increment(); return; }
		try
		{
			if (_sealed || _queue.size() >= QUEUE_LIMIT) { _dropped.increment(); }
			else { _queue.addLast(row); }
		}
		finally { _handoff.unlock(); }
	}

	synchronized byte[] snapshot(long nowNanos) throws IOException
	{
		if (_final != null) { return _final.clone(); }
		final List<Sample> drain;
		final long elapsed = Math.clamp(nowNanos - _started, 0, WINDOW_NANOS);
		_handoff.lock();
		try
		{
			if (elapsed == WINDOW_NANOS) { _sealed = true; }
			drain = new ArrayList<>(_queue);
			_queue.clear();
		}
		finally { _handoff.unlock(); }
		for (Sample sample : drain) { retain(sample); }
		final long observed = _rows.values().stream().mapToLong(stored -> stored.row().count()).sum();
		final var out = new StringBuilder().append(RETRY_SCHEMA).append('\t').append(_sealed).append('\t').append(elapsed)
			.append('\t').append(_seen.sum()).append('\t').append(observed).append('\t').append(_captured.sum())
			.append('\t').append(_projected).append('\t').append(_replayable).append('\t').append(_fullHp.sum())
			.append('\t').append(_fullMp.sum()).append('\t').append(_duplicates.sum()).append('\t').append(_dropped.sum());
		_captureTime.append(out);
		_projectionTime.append(out);
		out.append('\n');
		for (Stored stored : _rows.values())
		{
			final Row row = stored.row();
			out.append(row.key()).append('\t').append(row.group()).append('\t').append(row.count()).append('\t')
				.append(row.refusal() == null ? "OBSERVED_REPLAY" : row.refusal()).append('\t').append(stored.encoded())
				.append('\t').append(stored.observed()).append('\n');
		}
		final byte[] result = out.toString().getBytes(StandardCharsets.UTF_8);
		if (_sealed) { _final = result; }
		return result.clone();
	}

	private void retain(Sample sample) throws IOException
	{
		Context context = null;
		String refusal = sample.refusal();
		if (sample.facts() != null)
		{
			final long start = System.nanoTime();
			try
			{
				final var generator = _generator;
				if (generator == null) { refusal = "CATALOG_UNAVAILABLE"; }
				else { _projected++; context = PhantomOpeningProjection060.project(generator, sample.facts()); }
			}
			catch (RuntimeException refused) { refusal = tag(refused); }
			finally { _projectionTime.record(System.nanoTime() - start); }
		}
		final String key = context == null ? "-" : context.key();
		// A related recipe (including all phases and resource states) belongs to exactly one split.
		final String group = sample.observed().group();
		final String observed = PhantomOpeningObservation060.encode(sample.observed());
		final String entity = group + '/' + key + '/' + refusal + (context == null ? '/' + observed : "");
		final var previous = _rows.get(entity);
		if (previous != null)
		{
			_rows.put(entity, new Stored(new Row(key, group, previous.row().count() + 1, refusal, previous.row().context(),
				previous.row().observed()), previous.encoded(), previous.observed()));
			return;
		}
		final String encoded = context == null ? "-" : encode(context);
		final int bytes = encoded.length() + observed.length() + 230;
		if (_rows.size() >= ROW_LIMIT || _bytes + bytes > BYTE_LIMIT - 1024 || context != null && _replayable >= REPLAY_LIMIT)
		{ _dropped.increment(); _sealed = true; return; }
		_rows.put(entity, new Stored(new Row(key, group, 1, refusal, context, sample.observed()), encoded, observed));
		_bytes += bytes;
		if (context != null) { _replayable++; }
	}

	static Snapshot decode(byte[] data) throws IOException
	{
		if (data.length == 0 || data.length > BYTE_LIMIT) { throw invalid(); }
		final String content = new String(data, StandardCharsets.US_ASCII);
		if (!content.endsWith("\n") || content.indexOf('\r') >= 0) { throw invalid(); }
		final var lines = content.substring(0, content.length() - 1).split("\n", ROW_LIMIT + 2);
		final var header = lines[0].split("\t", -1);
		final boolean hasFacts = RETRY_SCHEMA.equals(header[0]);
		if (header.length != 18 || !hasFacts && !ARCHIVE_SCHEMA.equals(header[0]) || !"true".equals(header[1]) && !"false".equals(header[1])
			|| lines.length > ROW_LIMIT + 1) { throw invalid(); }
		final var metrics = new long[16];
		for (int i = 0; i < metrics.length; i++) { metrics[i] = count(header[i + 2]); }
		if (metrics[0] > WINDOW_NANOS || metrics[2] > metrics[1] || metrics[4] > metrics[3] || metrics[5] > REPLAY_LIMIT) { throw invalid(); }
		final var rows = new ArrayList<Row>();
		final var identities = new java.util.HashSet<String>();
		long observed = 0;
		int replayable = 0;
		for (int i = 1; i < lines.length; i++)
		{
			final var fields = lines[i].split("\t", -1);
			if (fields.length != (hasFacts ? 6 : 5) || !HASH.matcher(fields[1]).matches() || !REASON.matcher(fields[3]).matches()
				|| !identities.add(fields[0] + '/' + fields[1] + '/' + fields[3] + (hasFacts && "-".equals(fields[0]) ? '/' + fields[5] : "")))
			{ throw invalid(); }
			final var facts = hasFacts ? PhantomOpeningObservation060.decode(fields[5]) : null;
			if (facts != null && !facts.group().equals(fields[1])) { throw invalid(); }
			final long count = count(fields[2]);
			if (count == 0 || count > metrics[2] - observed) { throw invalid(); }
			final Context context;
			if ("OBSERVED_REPLAY".equals(fields[3]))
			{
				context = decodeContext(fields[4]);
				if (!context.key().equals(fields[0]) || ++replayable > REPLAY_LIMIT || facts != null
					&& (facts.profession() != context.fixture().profession() || facts.level() != context.fixture().level()
					|| facts.weapon() != context.fixture().weapon() || facts.npc() != context.fixture().npc()
					|| facts.hp() != context.fixture().hp() || facts.mp() != context.fixture().mp() || facts.enemyHp() != context.fixture().enemyHp()))
				{ throw invalid(); }
			}
			else
			{
				if (!"-".equals(fields[0]) || !"-".equals(fields[4])) { throw invalid(); }
				context = null;
			}
			rows.add(new Row(fields[0], fields[1], count, context == null ? fields[3] : null, context, facts));
			observed += count;
		}
		if (observed != metrics[2] || replayable != metrics[5]) { throw invalid(); }
		return new Snapshot(Boolean.parseBoolean(header[1]), metrics[0], metrics[1], observed, rows,
			new DocumentStats(metrics[3], metrics[4], metrics[5], metrics[6], metrics[7], metrics[8], metrics[9],
				metrics[10], metrics[11], metrics[12], metrics[13], metrics[14], metrics[15]));
	}

	private static String encode(Context context) throws IOException
	{
		final var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes))
		{
			final var f = context.fixture();
			out.writeInt(f.profession()); out.writeInt(f.level()); out.writeInt(f.weapon()); out.writeInt(f.npc());
			out.writeUTF(f.stock()); out.writeUTF(f.scene());
			out.writeDouble(f.hp()); out.writeDouble(f.maximumHp()); out.writeDouble(f.recoverableHp());
			out.writeDouble(f.mp()); out.writeDouble(context.maximumMp()); out.writeDouble(f.recoverableMp()); out.writeDouble(f.enemyHp());
			PhantomCombatDemand059.writeShot(out, f.channels().physical());
			PhantomCombatDemand059.writeShot(out, f.channels().magic());
			out.writeBoolean(f.channels().prepare()); out.writeLong(f.ammunition()); out.writeBoolean(f.consumesAmmo());
			out.writeByte(context.phase().ordinal());
			PhantomCombatDemand059.writeIncoming(out, f.incoming());
			if (context.pending() != null)
			{
				out.writeLong(context.pending().remainingNanos());
				PhantomCombatDemand059.writeIncoming(out, context.pending().reserved());
			}
			out.writeByte(f.actions().size());
			for (var action : f.actions()) { PhantomCombatDemand059.writeAction(out, action); }
		}
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
	}

	private static Context decodeContext(String encoded) throws IOException
	{
		if (encoded.length() > 64 * 1024) { throw invalid(); }
		try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getUrlDecoder().decode(encoded))))
		{
			final int profession = in.readInt(), level = in.readInt(), weapon = in.readInt(), npc = in.readInt();
			final String stock = in.readUTF(), scene = in.readUTF();
			final double hp = in.readDouble(), maxHp = in.readDouble(), recoverableHp = in.readDouble(), mp = in.readDouble();
			final double maxMp = in.readDouble(), recoverableMp = in.readDouble(), enemyHp = in.readDouble();
			final var channels = new Channels(PhantomCombatDemand059.readShot(in), PhantomCombatDemand059.readShot(in), in.readBoolean());
			final long ammo = in.readLong();
			final boolean ranged = in.readBoolean();
			final int phaseId = in.readUnsignedByte();
			if (phaseId >= Phase.values().length || !HASH.matcher(stock).matches() || !HASH.matcher(scene).matches()
				|| !Double.isFinite(enemyHp) || enemyHp <= 0 || ammo < 0 || profession < 0 || level < 1 || weapon < 1 || npc < 1) { throw invalid(); }
			final var phase = Phase.values()[phaseId];
			final var incoming = PhantomCombatDemand059.readIncoming(in);
			final var pending = phase == Phase.PENDING_NPC_HIT ? new Pending(in.readLong(), PhantomCombatDemand059.readIncoming(in)) : null;
			final int actions = in.readUnsignedByte();
			if (actions < 2 || actions > 16 || incoming.interval() < 1 || incoming.approach() < 0 || incoming.windup() < 0) { throw invalid(); }
			final var moves = new ArrayList<Action>(actions);
			for (int i = 0; i < actions; i++) { moves.add(PhantomCombatDemand059.readAction(in)); }
			if (in.read() != -1) { throw invalid(); }
			return new Context(new Fixture(profession, level, weapon, npc, stock, scene, hp, maxHp, recoverableHp, mp, recoverableMp,
				enemyHp, channels, ammo, ranged, incoming, moves), maxMp, phase, pending);
		}
		catch (RuntimeException malformed) { throw invalid(); }
	}

	private static long count(String value) throws IOException
	{
		try { final long parsed = Long.parseLong(value); if (parsed >= 0) { return parsed; } }
		catch (NumberFormatException invalid) { /* Format refusal below. */ }
		throw invalid();
	}

	private static String tag(RuntimeException refused)
	{
		final String reason = refused.getMessage();
		return reason != null && REASON.matcher(reason).matches() ? reason : "PROJECTION_REFUSED";
	}

	private static IOException invalid() { return new IOException("DEMAND_060_FORMAT"); }

	private static final class Timing
	{
		private final AtomicLongArray _buckets = new AtomicLongArray(64);
		private final AtomicLong _maximum = new AtomicLong();

		void record(long elapsed)
		{
			_buckets.incrementAndGet(63 - Long.numberOfLeadingZeros(Math.max(1, elapsed)));
			_maximum.accumulateAndGet(elapsed, Math::max);
		}

		void append(StringBuilder out)
		{
			long count = 0;
			for (int i = 0; i < _buckets.length(); i++) { count += _buckets.get(i); }
			out.append('\t').append(percentile(count, 0.50)).append('\t').append(percentile(count, 0.95)).append('\t').append(_maximum.get());
		}

		private long percentile(long count, double percentile)
		{
			if (count == 0) { return 0; }
			long remaining = (long) Math.ceil(count * percentile);
			for (int i = 0; i < _buckets.length(); i++)
			{
				remaining -= _buckets.get(i);
				if (remaining <= 0) { return Math.min(_maximum.get(), (2L << i) - 1); }
			}
			return _maximum.get();
		}
	}
}
