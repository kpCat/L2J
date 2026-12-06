package org.l2jmobius.gameserver.phantoms.combat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.phantoms.combat.PhantomDirectCombat057.ImpactRolls;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Roll;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Shot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Swing;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Bounded, read-only observation of the ordinary caller before any publication prefix gate. */
final class PhantomCombatDemand059
{
	static final long WINDOW_NANOS = TimeUnit.MINUTES.toNanos(20);
	static final int MAX_BYTES = 8 * 1024 * 1024;
	private static final long CAPTURE_NANOS = 600_000;
	private static final int MAX_ROWS = 4096, MAX_REPLAYABLE = 1024, QUEUE = 32, SAMPLE_RATE = 8;
	private static final int MAX_SKILLS = 256, MAX_ROW_BYTES = 64 * 1024;
	private static final String VERSION = "combat-demand/059/1";
	private static final Pattern TAG = Pattern.compile("[A-Z0-9_]{1,72}");
	private static final Pattern KEY = Pattern.compile("[a-f0-9]{64}");
	private static final Pattern RANK = Pattern.compile("[0-9]{1,10}/[0-9]{1,10}");

	record Resources(double hp, double maximumHp, double recoverableHp, double mp, double maximumMp, double recoverableMp) { }
	record Rank(int id, int rank) { }
	// Scene flags are in state(), reaches include both native collision radii, and 0 LOS means unobserved.
	record Facts(String caller, int profession, int level, int weapon, int npc, int npcLevel,
		Resources actor, Resources enemy, double distance, int outgoingReach, int incomingReach, int state, int los,
		List<Integer> gear, List<Rank> ranks, List<Integer> autoShots, int shotFlags, int ammoItem, long ammoCount)
	{
		Facts
		{
			gear = List.copyOf(gear);
			ranks = List.copyOf(ranks);
			autoShots = List.copyOf(autoShots);
		}
	}
	record Row(Facts facts, String refusal, String key, Fixture fixture, String mechanicalKey, long count) { }
	record Snapshot(boolean sealed, long elapsedNanos, long seen, long sampled, long observedRecords,
		long deduplicated, long busy, long overflow, long unavailable, long captureNanos, long maximumCaptureNanos, List<Row> rows)
	{
		Snapshot { rows = List.copyOf(rows); }
	}

	// Encounter IDs are transient and never become part of Facts or leave this object.
	private record Encounter(int actor, long epoch, PlayerNativeEvidence.Target target, String caller) { }
	private record State(Facts facts, String admission, boolean normalAttack) { }
	private record Pending(Facts facts, String refusal, Fixture fixture, String mechanicalKey) { }
	private record Stored(String key, String payload, long count) { }

	private final long _started;
	private final AtomicLong _seen = new AtomicLong();
	private final LongAdder _duplicates = new LongAdder(), _busy = new LongAdder(), _overflow = new LongAdder();
	private final LongAdder _unavailable = new LongAdder();
	private final LongAdder _captureNanos = new LongAdder();
	private final AtomicLong _maximumCaptureNanos = new AtomicLong();
	private final ReentrantLock _handoff = new ReentrantLock();
	private final HashMap<Encounter, State> _encounters = new HashMap<>();
	private final ArrayDeque<Pending> _pending = new ArrayDeque<>(QUEUE);
	private final LinkedHashMap<String, Stored> _rows = new LinkedHashMap<>();
	private long _observed;
	private int _replayable;
	private int _length;
	private volatile boolean _sealed;
	private byte[] _final;

	PhantomCombatDemand059(long startedNanos) { _started = startedNanos; }

	boolean sample(long nowNanos)
	{
		return !_sealed && nowNanos - _started < WINDOW_NANOS && _seen.incrementAndGet() % SAMPLE_RATE == 0;
	}

	boolean sealed() { return _sealed; }

	void observe(PhantomCombatScenarioGenerator generator, Player actor, Monster npc, String caller, String admission, long deadline)
	{ observe(generator, actor, npc, caller, admission, deadline, true, skill -> true); }

	void observe(PhantomCombatScenarioGenerator generator, Player actor, Monster npc, String caller, String admission, long deadline,
		boolean normalAttack, Predicate<Skill> admitted)
	{
		final long start = System.nanoTime();
		if (!sample(start)) { return; }
		try
		{
			final long stop = start + Math.max(0, Math.min(CAPTURE_NANOS, deadline - start));
			final var owner = actor.getNativeWorkOwner();
			final var target = npc.getNativeEvidenceTarget();
			final var weapon = actor.getActiveWeaponInstance();
			final var facts = basic(caller, actor, npc);
			final var encounter = new Encounter(actor.getObjectId(), owner == null ? 0 : owner.epoch(), target, caller);
			if (!begin(encounter, new State(facts, admission, normalAttack))) { return; }
			if (admission != null) { offer(facts, tag(admission), null); return; }
			if (generator == null || target.spawnGeneration() <= 0)
			{ offer(facts, "UNAVAILABLE", null); return; }
			if (owner == null || !owner.isCurrent() || owner.sealed() || !owner.nativeObservationHealthy() || owner.evidence() == null)
			{ offer(facts, "OWNER_EVIDENCE", null); return; }
			if (System.nanoTime() - stop >= 0) { offer(facts, "DEADLINE", null); return; }
			try
			{
				final var capture = PhantomUtilityProjection058.capture059(generator, actor, npc, stop);
				final Fixture fixture = capture.fixture();
				if (System.nanoTime() - stop >= 0) { offer(facts, "DEADLINE", null); return; }
				if (!callerPolicy(fixture, actor, normalAttack, admitted, stop))
				{
					offer(facts, System.nanoTime() - stop >= 0 ? "DEADLINE" : "CALLER_ACTION_POLICY", null);
					return;
				}
				final Facts detailed = detailed(facts, actor, npc, stop);
				if (System.nanoTime() - stop >= 0) { offer(facts, "DEADLINE", null); return; }
				if (owner != actor.getNativeWorkOwner() || !owner.isCurrent() || weapon != actor.getActiveWeaponInstance()
					|| !target.equals(npc.getNativeEvidenceTarget()) || !facts.equals(basic(caller, actor, npc)) || !matches(detailed, fixture))
				{ offer(facts, "CHANGED", null); return; }
				offer(detailed, null, fixture, capture.mechanicalKey());
			}
			catch (IllegalArgumentException | ArithmeticException refused)
			{
				final String message = refused.getMessage();
				final String reason = message != null && message.startsWith("Unsupported captured effect ") ? "ACTOR_EFFECTS" : tag(message);
				offer(facts, System.nanoTime() - stop >= 0 ? "DEADLINE" : reason, null);
			}
		}
		catch (RuntimeException changed) { _unavailable.increment(); }
		finally
		{
			final long took = System.nanoTime() - start;
			_captureNanos.add(took);
			_maximumCaptureNanos.accumulateAndGet(took, Math::max);
		}
	}

	private static boolean callerPolicy(Fixture fixture, Player actor, boolean normalAttack, Predicate<Skill> admitted, long deadline)
	{
		for (var action : fixture.actions())
		{
			if (System.nanoTime() - deadline >= 0) { return false; }
			if (action.id() == 0)
			{
				if (!normalAttack) { return false; }
			}
			else
			{
				final var known = actor.getKnownSkill(action.id());
				if (known == null || known.getLevel() != action.rank() || !admitted.test(known)) { return false; }
			}
		}
		return true;
	}

	private boolean begin(Encounter encounter, State state)
	{
		if (!_handoff.tryLock()) { _busy.increment(); return false; }
		try
		{
			if (_sealed) { return false; }
			if (state.equals(_encounters.get(encounter))) { _duplicates.increment(); return false; }
			if (_pending.size() >= QUEUE || _encounters.size() >= MAX_ROWS && !_encounters.containsKey(encounter))
			{ _overflow.increment(); return false; }
			_encounters.put(encounter, state);
			return true;
		}
		finally { _handoff.unlock(); }
	}

	void offer(Facts facts, String refusal, Fixture fixture)
	{ offer(facts, refusal, fixture, null); }

	void offer(Facts facts, String refusal, Fixture fixture, String mechanicalKey)
	{
		if (!_handoff.tryLock()) { _busy.increment(); return; }
		try
		{
			if (_sealed) { return; }
			if (_pending.size() >= QUEUE) { _overflow.increment(); return; }
			_pending.addLast(new Pending(facts, refusal, fixture, mechanicalKey));
		}
		finally { _handoff.unlock(); }
	}

	private static Facts basic(String caller, Player actor, Monster npc)
	{
		final var held = actor.getActiveWeaponInstance();
		final int collision = actor.getTemplate().getCollisionRadius() + npc.getTemplate().getCollisionRadius();
		return new Facts(tag(caller), actor.getActiveClass(), actor.getLevel(), held == null ? 0 : held.getId(), npc.getId(), npc.getLevel(),
			new Resources(actor.getCurrentHp(), actor.getMaxHp(), actor.getMaxRecoverableHp(), actor.getCurrentMp(), actor.getMaxMp(), actor.getMaxRecoverableMp()),
			new Resources(npc.getCurrentHp(), npc.getMaxHp(), npc.getMaxRecoverableHp(), npc.getCurrentMp(), npc.getMaxMp(), npc.getMaxRecoverableMp()),
			actor.calculateDistance3D(npc), actor.getPhysicalAttackRange() + collision, npc.getPhysicalAttackRange() + collision,
			state(actor, npc), 0, List.of(), List.of(), List.of(), held == null ? 0 : PlayerNativeEvidence.directShotFlags(held), 0, 0);
	}

	private static int state(Player actor, Monster npc)
	{
		int mask = 0;
		if (GameTimeTaskManager.getInstance().isNight()) { mask |= 1; }
		if (actor.isMoving()) { mask |= 2; }
		if (npc.isMoving()) { mask |= 4; }
		if (actor.isAttackingNow()) { mask |= 8; }
		if (npc.isAttackingNow()) { mask |= 16; }
		if (actor.isCastingNow()) { mask |= 32; }
		if (npc.isCastingNow()) { mask |= 64; }
		if (actor.getEffectList().getEffects().stream().anyMatch(info -> info.isInUse())) { mask |= 128; }
		if (npc.getEffectList().getEffects().stream().anyMatch(info -> info.isInUse())) { mask |= 256; }
		if (PhantomDirectCombat057.attackRange(actor, npc)) { mask |= 512; }
		if (actor.isMovementDisabled()) { mask |= 1024; }
		if (npc.isMovementDisabled()) { mask |= 2048; }
		return mask;
	}

	private static Facts detailed(Facts facts, Player actor, Monster npc, long deadline)
	{
		final var known = actor.getSkills();
		final var auto = actor.getAutoSoulShot();
		if (known.size() > MAX_SKILLS || auto.size() > MAX_SKILLS) { throw new IllegalArgumentException("INVENTORY_CAP"); }
		final var gear = new ArrayList<Integer>(Inventory.PAPERDOLL_TOTALSLOTS);
		for (int i = 0; i < Inventory.PAPERDOLL_TOTALSLOTS; i++) { gear.add(actor.getInventory().getPaperdollItemId(i)); }
		final var ranks = known.values().stream().map(skill -> new Rank(skill.getId(), skill.getLevel()))
			.sorted(java.util.Comparator.comparingInt(Rank::id).thenComparingInt(Rank::rank)).toList();
		if (System.nanoTime() - deadline >= 0) { throw new IllegalArgumentException("DEADLINE"); }
		final var modes = auto.stream().sorted().toList();
		final var geo = GeoEngine.getInstance();
		final int los = !geo.hasGeo(actor.getX(), actor.getY()) || !geo.hasGeo(npc.getX(), npc.getY()) ? 3 : geo.canSeeTarget(actor, npc) ? 1 : 2;
		final var weapon = actor.getActiveWeaponItem();
		final var ammo = weapon == null ? null : PhantomDirectCombat057.ammo(actor, weapon);
		return new Facts(facts.caller(), facts.profession(), facts.level(), facts.weapon(), facts.npc(), facts.npcLevel(),
			facts.actor(), facts.enemy(), facts.distance(), facts.outgoingReach(), facts.incomingReach(), facts.state(), los,
			gear, ranks, modes, facts.shotFlags(), ammo == null ? 0 : ammo.item(), ammo == null ? 0 : ammo.count());
	}

	private static String tag(String value) { return value != null && TAG.matcher(value).matches() ? value : "UNSUPPORTED"; }

	private static boolean matches(Facts facts, Fixture fixture)
	{
		return facts.profession() == fixture.profession() && facts.level() == fixture.level() && facts.weapon() == fixture.weapon()
			&& facts.npc() == fixture.npc() && facts.actor().hp() == fixture.hp() && facts.actor().maximumHp() == fixture.maximumHp()
			&& facts.actor().recoverableHp() == fixture.recoverableHp() && facts.actor().mp() == fixture.mp()
			&& facts.actor().recoverableMp() == fixture.recoverableMp() && facts.enemy().hp() == fixture.enemyHp()
			&& facts.los() == 1;
	}

	/** Only the checkpoint calls this. It owns the serialized records and publishes the frozen final bytes. */
	synchronized byte[] snapshot(long nowNanos) throws IOException
	{
		if (_final != null) { return _final.clone(); }
		final long elapsed = Math.max(0, Math.min(WINDOW_NANOS, nowNanos - _started));
		final List<Pending> pending;
		_handoff.lock();
		try
		{
			if (elapsed == WINDOW_NANOS) { _sealed = true; }
			pending = new ArrayList<>(_pending);
			_pending.clear();
		}
		finally { _handoff.unlock(); }
		for (var record : pending)
		{
			try { retain(record); }
			catch (IOException unavailable) { _unavailable.increment(); }
		}
		if (_sealed)
		{
			_handoff.lock();
			try
			{
				_overflow.add(_pending.size());
				_pending.clear();
				_encounters.clear();
			}
			finally { _handoff.unlock(); }
		}
		final long seen = _seen.get();
		final var out = new StringBuilder(_length + 256).append(VERSION).append('\t').append(_sealed).append('\t')
			.append(elapsed).append('\t').append(seen).append('\t').append(seen / SAMPLE_RATE).append('\t').append(_observed)
			.append('\t').append(_duplicates.sum()).append('\t').append(_busy.sum()).append('\t').append(_overflow.sum())
			.append('\t').append(_unavailable.sum()).append('\t').append(_captureNanos.sum()).append('\t').append(_maximumCaptureNanos.get()).append('\n');
		for (var record : _rows.values())
		{ out.append(record.key()).append('\t').append(record.count()).append('\t').append(record.payload()).append('\n'); }
		final byte[] bytes = out.toString().getBytes(StandardCharsets.UTF_8);
		if (_sealed) { _final = bytes.clone(); }
		return bytes;
	}

	private void retain(Pending record) throws IOException
	{
		final String key = record.fixture() == null ? "-" : record.fixture().key();
		final String payload = encode(record);
		final var previous = _rows.get(payload);
		if (previous != null)
		{
			_rows.put(payload, new Stored(key, payload, previous.count() + 1));
			_observed++;
			return;
		}
		final var roundTrip = decodePayload(payload);
		if (roundTrip.fixture() != null && !key.equals(roundTrip.fixture().key())) { throw invalid(); }
		final int length = payload.length() + key.length() + 24; // Reserve the full decimal count and column framing.
		if (_rows.size() >= MAX_ROWS || _length + length > MAX_BYTES - 256 || record.fixture() != null && _replayable >= MAX_REPLAYABLE)
		{
			_overflow.increment();
			_sealed = true;
			return;
		}
		_length += length;
		_rows.put(payload, new Stored(key, payload, 1));
		_observed++;
		if (record.fixture() != null && ++_replayable >= MAX_REPLAYABLE || _rows.size() >= MAX_ROWS) { _sealed = true; }
	}

	static Snapshot decode(byte[] data) throws IOException
	{
		if (data.length == 0 || data.length > MAX_BYTES || data[data.length - 1] != '\n') { throw invalid(); }
		final String[] lines = new String(data, StandardCharsets.UTF_8).split("\n", MAX_ROWS + 3);
		if (lines.length > MAX_ROWS + 2 || !lines[lines.length - 1].isEmpty()) { throw invalid(); }
		final String[] header = lines[0].split("\t", -1);
		if (header.length != 12 || !VERSION.equals(header[0]) || !List.of("true", "false").contains(header[1])) { throw invalid(); }
		final long[] count = new long[10];
		for (int i = 0; i < count.length; i++) { count[i] = decimal(header[i + 2]); }
		if (count[0] > WINDOW_NANOS || count[2] != count[1] / SAMPLE_RATE || count[3] > count[2]) { throw invalid(); }
		final var rows = new ArrayList<Row>(lines.length - 2);
		final var known = new java.util.HashSet<String>();
		long observations = 0;
		int replayable = 0;
		for (int i = 1; i < lines.length - 1; i++)
		{
			final String[] parts = lines[i].split("\t", -1);
			if (parts.length != 3 || !known.add(parts[2])) { throw invalid(); }
			final long frequency = decimal(parts[1]);
			if (frequency < 1 || count[3] - observations < frequency) { throw invalid(); }
			observations += frequency;
			final var row = decodePayload(parts[2]);
			if (row.fixture() != null && ++replayable > MAX_REPLAYABLE) { throw invalid(); }
			final String key = row.fixture() == null ? "-" : row.fixture().key();
			if (!parts[0].equals(key)) { throw invalid(); }
			rows.add(new Row(row.facts(), row.refusal(), row.fixture() == null ? null : key, row.fixture(), row.mechanicalKey(), frequency));
		}
		if (observations != count[3]) { throw invalid(); }
		return new Snapshot(Boolean.parseBoolean(header[1]), count[0], count[1], count[2], count[3], count[4], count[5], count[6], count[7], count[8], count[9], rows);
	}

	private static long decimal(String text) throws IOException
	{
		try
		{
			final long value = Long.parseLong(text);
			if (value < 0 || !text.equals(Long.toString(value))) { throw invalid(); }
			return value;
		}
		catch (NumberFormatException refused) { throw invalid(); }
	}

	private static String encode(Pending row) throws IOException
	{
		final var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes))
		{
			writeFacts(out, row.facts());
			out.writeUTF(row.refusal() == null ? "" : row.refusal());
			if (row.fixture() != null)
			{
				out.writeUTF(row.mechanicalKey() == null ? "" : row.mechanicalKey());
				writeFixture(out, row.fixture());
			}
		}
		if (bytes.size() > MAX_ROW_BYTES) { throw invalid(); }
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
	}

	private static Pending decodePayload(String payload) throws IOException
	{
		if (payload.length() > 4 * MAX_ROW_BYTES / 3 + 4) { throw invalid(); }
		try
		{
			final byte[] bytes = Base64.getUrlDecoder().decode(payload);
			if (bytes.length > MAX_ROW_BYTES) { throw invalid(); }
			try (var in = new DataInputStream(new ByteArrayInputStream(bytes)))
			{
				final var facts = readFacts(in);
				final String refusal = in.readUTF();
				if (!refusal.isEmpty() && !TAG.matcher(refusal).matches()) { throw invalid(); }
				final String mechanical = refusal.isEmpty() ? in.readUTF() : "";
				if (!mechanical.isEmpty() && !KEY.matcher(mechanical).matches()) { throw invalid(); }
				final var fixture = refusal.isEmpty() ? readFixture(in, facts) : null;
				if (in.read() != -1) { throw invalid(); }
				final var row = new Pending(facts, refusal.isEmpty() ? null : refusal, fixture, mechanical.isEmpty() ? null : mechanical);
				if (!payload.equals(encode(row))) { throw invalid(); }
				return row;
			}
		}
		catch (IOException | IllegalArgumentException refused) { throw invalid(); }
	}

	private static void writeFacts(DataOutputStream out, Facts facts) throws IOException
	{
		out.writeUTF(facts.caller());
		out.writeInt(facts.profession());
		out.writeInt(facts.level());
		out.writeInt(facts.weapon());
		out.writeInt(facts.npc());
		out.writeInt(facts.npcLevel());
		writeResources(out, facts.actor());
		writeResources(out, facts.enemy());
		out.writeDouble(facts.distance());
		out.writeInt(facts.outgoingReach());
		out.writeInt(facts.incomingReach());
		out.writeInt(facts.state());
		out.writeByte(facts.los());
		writeInts(out, facts.gear());
		out.writeShort(facts.ranks().size());
		for (var rank : facts.ranks()) { out.writeInt(rank.id()); out.writeInt(rank.rank()); }
		writeInts(out, facts.autoShots());
		out.writeInt(facts.shotFlags());
		out.writeInt(facts.ammoItem());
		out.writeLong(facts.ammoCount());
	}

	private static Facts readFacts(DataInputStream in) throws IOException
	{
		final String caller = in.readUTF();
		if (!TAG.matcher(caller).matches()) { throw invalid(); }
		final int profession = in.readInt(), level = in.readInt(), weapon = in.readInt(), npc = in.readInt(), npcLevel = in.readInt();
		if (profession < 0 || level <= 0 || weapon < 0 || npc <= 0 || npcLevel < 0) { throw invalid(); }
		final var actor = readResources(in);
		final var enemy = readResources(in);
		final double distance = real(in);
		final int outgoing = in.readInt(), incoming = in.readInt(), state = in.readInt(), los = in.readUnsignedByte();
		if (distance < 0 || los > 3 || state < 0 || state > 4095) { throw invalid(); }
		final var gear = readInts(in, Inventory.PAPERDOLL_TOTALSLOTS);
		final int length = bound(in.readUnsignedShort(), MAX_SKILLS);
		final var ranks = new ArrayList<Rank>(length);
		for (int i = 0; i < length; i++) { ranks.add(new Rank(in.readInt(), in.readInt())); }
		return new Facts(caller, profession, level, weapon, npc, npcLevel, actor, enemy, distance, outgoing, incoming, state, los,
			gear, ranks, readInts(in, MAX_SKILLS), in.readInt(), in.readInt(), in.readLong());
	}

	private static void writeResources(DataOutputStream out, Resources state) throws IOException
	{
		out.writeDouble(state.hp());
		out.writeDouble(state.maximumHp());
		out.writeDouble(state.recoverableHp());
		out.writeDouble(state.mp());
		out.writeDouble(state.maximumMp());
		out.writeDouble(state.recoverableMp());
	}

	private static Resources readResources(DataInputStream in) throws IOException
	{ return new Resources(real(in), real(in), real(in), real(in), real(in), real(in)); }

	private static void writeInts(DataOutputStream out, List<Integer> values) throws IOException
	{
		out.writeShort(values.size());
		for (int value : values) { out.writeInt(value); }
	}

	private static List<Integer> readInts(DataInputStream in, int maximum) throws IOException
	{
		final int length = bound(in.readUnsignedShort(), maximum);
		final var values = new ArrayList<Integer>(length);
		for (int i = 0; i < length; i++) { values.add(in.readInt()); }
		return values;
	}

	private static void writeFixture(DataOutputStream out, Fixture fixture) throws IOException
	{
		out.writeUTF(fixture.stock());
		out.writeUTF(fixture.scene());
		writeShot(out, fixture.channels().physical());
		writeShot(out, fixture.channels().magic());
		out.writeBoolean(fixture.channels().prepare());
		out.writeLong(fixture.ammunition());
		out.writeBoolean(fixture.consumesAmmo());
		writeIncoming(out, fixture.incoming());
		out.writeByte(fixture.actions().size());
		for (var action : fixture.actions()) { writeAction(out, action); }
	}

	static void writeIncoming(DataOutputStream out, Incoming enemy) throws IOException
	{
		out.writeInt(enemy.approach());
		out.writeInt(enemy.windup());
		out.writeInt(enemy.interval());
		out.writeInt(enemy.hitChance());
		out.writeDouble(enemy.critChance());
		writeSwing(out, enemy.swing());
		out.writeInt(enemy.spread());
		out.writeBoolean(enemy.doubleSpread());
		out.writeDouble(enemy.shieldRate());
		out.writeInt(enemy.perfectShield());
		out.writeBoolean(enemy.ranged());
	}

	static Incoming readIncoming(DataInputStream in) throws IOException
	{
		return new Incoming(in.readInt(), in.readInt(), in.readInt(), in.readInt(), real(in), readSwing(in),
			in.readInt(), in.readBoolean(), real(in), in.readInt(), in.readBoolean());
	}

	private static Fixture readFixture(DataInputStream in, Facts facts) throws IOException
	{
		final String stock = in.readUTF(), scene = in.readUTF();
		if (!KEY.matcher(stock).matches() || !sceneMatches(scene, facts)) { throw invalid(); }
		final var channels = new Channels(readShot(in), readShot(in), in.readBoolean());
		final long ammo = in.readLong();
		final boolean ranged = in.readBoolean();
		final var incoming = readIncoming(in);
		final int length = bound(in.readUnsignedByte(), 16);
		if (length < 2 || ammo < 0 || incoming.approach() < 0 || incoming.windup() < 0 || incoming.interval() < 1
			|| incoming.spread() < 0 || incoming.spread() >= 100) { throw invalid(); }
		final var actions = new ArrayList<Action>(length);
		for (int i = 0; i < length; i++) { actions.add(readAction(in)); }
		if (actions.stream().noneMatch(action -> action.kind().supported())) { throw invalid(); }
		final var actor = facts.actor();
		final var fixture = new Fixture(facts.profession(), facts.level(), facts.weapon(), facts.npc(), stock, scene,
			actor.hp(), actor.maximumHp(), actor.recoverableHp(), actor.mp(), actor.recoverableMp(), facts.enemy().hp(),
			channels, ammo, ranged, incoming, actions);
		if (!matches(facts, fixture)) { throw invalid(); }
		return fixture;
	}

	private static boolean sceneMatches(String scene, Facts facts) throws IOException
	{
		if (scene.length() > 8192 || scene.length() <= 64 || scene.charAt(64) != '/'
			|| !KEY.matcher(scene.substring(0, 64)).matches()) { return false; }
		final int mp = scene.lastIndexOf('/');
		final int offhand = scene.lastIndexOf('/', mp - 1);
		final int distance = scene.lastIndexOf('/', offhand - 1);
		final int classIndex = scene.lastIndexOf('/', distance - 1);
		if (classIndex < 65 || !Double.toString(facts.enemy().mp()).equals(scene.substring(mp + 1))
			|| !Double.toHexString(facts.distance()).equals(scene.substring(distance + 1, offhand))) { return false; }
		decimal(scene.substring(classIndex + 1, distance));
		decimal(scene.substring(offhand + 1, mp));
		final String book = scene.substring(65, classIndex);
		if (book.isEmpty()) { return true; }
		final String[] ranks = book.split(",", MAX_SKILLS + 1);
		if (ranks.length > MAX_SKILLS) { return false; }
		for (String rank : ranks) { if (!RANK.matcher(rank).matches()) { return false; } }
		return true;
	}

	static void writeShot(DataOutputStream out, Shot shot) throws IOException
	{
		out.writeByte(shot.mode().ordinal());
		out.writeInt(shot.item());
		out.writeInt(shot.cost());
		out.writeLong(shot.count());
		out.writeBoolean(shot.auto());
		out.writeBoolean(shot.charged());
	}

	static Shot readShot(DataInputStream in) throws IOException
	{
		final var shot = new Shot(member(in, DirectShot.values()), in.readInt(), in.readInt(), in.readLong(), in.readBoolean(), in.readBoolean());
		if (shot.mode() == DirectShot.NONE ? !shot.equals(Shot.NONE) : shot.item() < 1 || shot.cost() < 1 || shot.count() < 0) { throw invalid(); }
		return shot;
	}

	private static void writeSwing(DataOutputStream out, Swing swing) throws IOException
	{
		writeDamage(out, swing.normal());
		writeDamage(out, swing.critical());
		writeDamage(out, swing.shielded());
		writeDamage(out, swing.shieldedCritical());
	}

	private static Swing readSwing(DataInputStream in) throws IOException
	{ return new Swing(readDamage(in), readDamage(in), readDamage(in), readDamage(in)); }

	private static void writeDamage(DataOutputStream out, DirectDamage damage) throws IOException
	{
		out.writeDouble(damage.beforeSpread());
		out.writeBoolean(damage.physical());
		out.writeByte(damage.afterSpread().size());
		for (double factor : damage.afterSpread()) { out.writeDouble(factor); }
	}

	private static DirectDamage readDamage(DataInputStream in) throws IOException
	{
		final double amount = real(in);
		final boolean physical = in.readBoolean();
		final int length = bound(in.readUnsignedByte(), 16);
		final var factors = new ArrayList<Double>(length);
		for (int i = 0; i < length; i++) { factors.add(real(in)); }
		return new DirectDamage(amount, physical, factors);
	}

	static void writeAction(DataOutputStream out, Action action) throws IOException
	{
		out.writeInt(action.id());
		out.writeInt(action.rank());
		out.writeByte(action.kind().ordinal());
		out.writeInt(action.group());
		out.writeInt(action.reuse());
		out.writeDouble(action.initialMp());
		out.writeDouble(action.castMp());
		out.writeInt(action.hpCost());
		out.writeInt(action.hitChance());
		out.writeDouble(action.critChance());
		out.writeInt(action.magicSuccess());
		out.writeBoolean(action.magic());
		out.writeBoolean(action.partial());
		out.writeDouble(action.physicalAvoid());
		out.writeByte(action.shot().ordinal());
		out.writeInt(action.duration());
		out.writeDouble(action.drain());
		out.writeDouble(action.incomingFactor());
		out.writeBoolean(action.adjusted() != null);
		if (action.adjusted() != null) { writeSwing(out, action.adjusted()); }
		for (var roll : action.modes()) { writeRoll(out, roll); }
	}

	static Action readAction(DataInputStream in) throws IOException
	{
		final int id = in.readInt(), rank = in.readInt();
		final var kind = member(in, Support.values());
		final int group = in.readInt(), reuse = in.readInt();
		final double initial = real(in), cast = real(in);
		final int hp = in.readInt(), hit = in.readInt();
		final double critical = real(in);
		final int magicSuccess = in.readInt();
		final boolean magic = in.readBoolean(), partial = in.readBoolean();
		final double avoid = real(in);
		final var shot = member(in, DirectShot.values());
		final int duration = in.readInt();
		final double drain = real(in), factor = real(in);
		final var adjusted = in.readBoolean() ? readSwing(in) : null;
		if (id < 0 || rank < 0 || (id == 0) != (rank == 0) || !kind.supported() && kind != Support.DIRECT_DAMAGE
			|| reuse < 0 || initial < 0 || cast < 0 || hp < 0 || duration < 0) { throw invalid(); }
		final var rolls = new ArrayList<Roll>(DirectShot.values().length);
		for (int i = 0; i < DirectShot.values().length; i++) { rolls.add(readRoll(in)); }
		return new Action(id, rank, kind, group, reuse, initial, cast, hp, hit, critical, magicSuccess,
			magic, partial, avoid, shot, duration, drain, factor, adjusted, rolls);
	}

	private static void writeRoll(DataOutputStream out, Roll roll) throws IOException
	{
		out.writeInt(roll.normal());
		out.writeInt(roll.critical());
		out.writeInt(roll.partial());
		out.writeInt(roll.failed());
		out.writeInt(roll.cast());
		out.writeDouble(roll.offer());
		out.writeDouble(roll.chance());
		final var spread = roll.spread();
		out.writeBoolean(spread != null);
		if (spread != null)
		{
			out.writeInt(spread.spread());
			out.writeByte(spread.draws());
			out.writeByte(spread.family().ordinal());
			out.writeBoolean(spread.bowDistance());
			out.writeDouble(spread.distance());
			out.writeByte(spread.outcomes().size());
			for (var damage : spread.outcomes()) { writeDamage(out, damage); }
		}
	}

	private static Roll readRoll(DataInputStream in) throws IOException
	{
		final int normal = in.readInt(), critical = in.readInt(), partial = in.readInt(), failed = in.readInt(), cast = in.readInt();
		final double offer = real(in), chance = real(in);
		final ImpactRolls spread;
		if (in.readBoolean())
		{
			final int radius = in.readInt(), draws = bound(in.readUnsignedByte(), 2);
			final var family = member(in, WeaponType.values());
			final boolean bow = in.readBoolean();
			final double distance = real(in);
			final int length = bound(in.readUnsignedByte(), 4);
			if (radius < 0 || radius >= 100 || distance < 0 || length != 2 && length != 4) { throw invalid(); }
			final var outcomes = new ArrayList<DirectDamage>(length);
			for (int i = 0; i < length; i++) { outcomes.add(readDamage(in)); }
			spread = new ImpactRolls(List.copyOf(outcomes), radius, draws, family, bow, distance);
		}
		else { spread = null; }
		return new Roll(normal, critical, partial, failed, cast, offer, chance, spread);
	}

	private static <T> T member(DataInputStream in, T[] values) throws IOException
	{ return values[bound(in.readUnsignedByte(), values.length - 1)]; }

	private static double real(DataInputStream in) throws IOException
	{
		final double value = in.readDouble();
		if (!Double.isFinite(value)) { throw invalid(); }
		return value;
	}

	private static int bound(int value, int maximum) throws IOException
	{
		if (value > maximum) { throw invalid(); }
		return value;
	}

	private static IOException invalid() { return new IOException("DEMAND_059_FORMAT"); }
}
