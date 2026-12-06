package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningProjection060.Snapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.TimingWindow;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Prefix;

/** One shared off-tick lane for exact and proved pending matches from a verified 060 terminal. */
final class PhantomOpeningAdvice060
{
	private static final int LIMIT = 128;
	private static final long CAPTURE_NANOS = 600_000;
	private record Identity(int actor, long epoch, Target target) { }
	private record Publication(PhantomCombatScenarioGenerator generator, Generation generation, PendingAliases pending) { }
	private record Request(Identity identity, Snapshot facts, Publication publication, boolean normalAttack) { }
	record PendingRow(TimingWindow window, String key) { }
	record PendingAliases(Map<String, List<PendingRow>> rows)
	{
		static final PendingAliases EMPTY = new PendingAliases(Map.of());

		PendingRow match(Context context)
		{
			if (context.pending() == null || rows.isEmpty()) { return null; }
			final var family = rows.get(context.pendingMechanics());
			if (family == null) { return null; }
			final long time = context.pending().settlementMillis();
			int lo = 0, hi = family.size() - 1;
			while (lo <= hi)
			{
				final int mid = (lo + hi) >>> 1;
				final var row = family.get(mid);
				if (time < row.window().firstMillis()) { hi = mid - 1; }
				else if (time > row.window().lastMillis()) { lo = mid + 1; }
				else { return row; }
			}
			return null;
		}
	}

	static PendingAliases pendingAliases(Plan plan, Map<String, Context> replay, Generation generation)
	{
		if (generation.rows().isEmpty()) { return PendingAliases.EMPTY; }
		final var families = new HashMap<String, TreeMap<Integer, PendingRow>>();
		for (var cell : plan.cells())
		{
			final var context = replay.get(cell.key());
			if (context == null || context.pending() == null) { continue; }
			final var windows = families.computeIfAbsent(context.pendingMechanics(), _ -> new TreeMap<>());
			final var floor = windows.floorEntry(Math.toIntExact(context.pending().settlementMillis()));
			final var earlier = floor != null && floor.getValue().window().contains(context.pending()) ? floor.getValue() : null;
			final var window = earlier == null ? context.pendingWindow() : earlier.window();
			if (window == null) { continue; }
			final var opening = generation.rows().get(cell.key());
			if (earlier == null)
			{
				windows.put(window.firstMillis(), new PendingRow(window, opening == null ? null : cell.key()));
			}
			else if (earlier.key() != null && !generation.rows().get(earlier.key()).equals(opening))
			{
				// Leave the interval unresolved when a planned sibling lacks qualification or points to another action.
				windows.put(window.firstMillis(), new PendingRow(window, null));
			}
		}
		final var admitted = new HashMap<String, List<PendingRow>>();
		families.forEach((key, windows) ->
		{
			final var proved = windows.values().stream().filter(row -> row.key() != null).toList();
			if (!proved.isEmpty()) { admitted.put(key, proved); }
		});
		return admitted.isEmpty() ? PendingAliases.EMPTY : new PendingAliases(Map.copyOf(admitted));
	}

	record Verified(Request request, String key, Opening opening, Context context, TimingWindow timing, boolean compatible)
	{
		Generation generation() { return request.publication().generation(); }
		boolean current(Player actor, Monster npc, Predicate<Skill> admitted, boolean normalAttack, long deadline)
		{
			if (normalAttack != request.normalAttack() || !request.identity().equals(identity(actor, npc))) { return false; }
			final var captured = capture(actor, npc, admitted, normalAttack, deadline);
			if (!sameFacts(request.facts(), captured, timing) || !request.identity().equals(identity(actor, npc))) { return false; }
			final var pending = request.facts().pending();
			if (pending == null) { return System.nanoTime() - deadline < 0; }
			final var currentHit = npc.observePendingNpcHit060(actor, System.nanoTime());
			return currentHit != null && currentHit.attackEndNanos() == request.facts().pendingAttackEndNanos()
				&& pending.reserved().equals(currentHit.reserved()) && currentHit.remainingNanos() <= captured.pending().remainingNanos()
				&& timing.contains(currentHit.remainingNanos())
				&& timing.contains(currentHit.settlesByNanos() - deadline)
				&& System.nanoTime() - deadline < 0;
		}
	}

	static boolean sameFacts(Snapshot source, Snapshot current, TimingWindow timing)
	{
		if (current == null) { return false; }
		if (source.pending() == null) { return source.equals(current); }
		return timing != null && timing.contains(current.pending()) && source.pendingAttackEndNanos() != 0
			&& current.pending().remainingNanos() <= source.pending().remainingNanos()
			&& source.pending().reserved().equals(current.pending().reserved()) && source.equals(current.withPending(source.pending()));
	}

	private final ReentrantLock _handoff = new ReentrantLock();
	private final AtomicBoolean _scheduled = new AtomicBoolean();
	private final LinkedHashMap<Identity, Request> _pending = new LinkedHashMap<>();
	private final LinkedHashMap<Identity, Verified> _results = new LinkedHashMap<>();
	private volatile Map<Identity, Verified> _ready = Map.of();
	private volatile Publication _publication;

	void prepare(PhantomCombatScenarioGenerator generator, Generation generation, PendingAliases pending)
	{
		final var current = _publication;
		if (current == null || current.generation() != generation || current.generator() != generator || current.pending() != pending)
		{
			_publication = new Publication(generator, generation, pending);
		}
	}

	Verified ready(Player player, Monster npc, Generation generation)
	{
		final var identity = identity(player, npc);
		final var result = identity == null ? null : _ready.get(identity);
		return result != null && result.generation() == generation && result.request().publication() == _publication ? result : null;
	}

	void offer(Player player, Monster npc, Generation generation, Predicate<Skill> admitted, boolean normalAttack)
	{
		final var publication = _publication;
		final var weapon = player.getActiveWeaponItem();
		if (publication == null || publication.generation() != generation || weapon == null
			|| !generation.prefixes().contains(new Prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), npc.getId()))) { return; }
		final Identity identity = identity(player, npc);
		if (identity == null) { return; }
		final var snapshot = capture(player, npc, admitted, normalAttack, System.nanoTime() + CAPTURE_NANOS);
		if (snapshot == null || !identity.equals(identity(player, npc)) || !_handoff.tryLock()) { return; }
		try
		{
			final var known = _ready.get(identity);
			if (known != null && known.generation() == generation && sameFacts(known.request().facts(), snapshot, known.timing())) { return; }
			if (_pending.size() >= LIMIT && !_pending.containsKey(identity)) { return; }
			_pending.put(identity, new Request(identity, snapshot, publication, normalAttack));
		}
		finally { _handoff.unlock(); }
		if (_scheduled.compareAndSet(false, true)) { dispatch(); }
	}

	private void dispatch()
	{
		try { ThreadPool.executeOrThrow(this::process); }
		catch (RuntimeException stopped) { _scheduled.set(false); }
	}

	private void process()
	{
		for (int item = 0; item < 8; item++)
		{
			final Request request;
			_handoff.lock();
			try
			{
				if (_pending.isEmpty()) { _scheduled.set(false); return; }
				request = _pending.pollFirstEntry().getValue();
			}
			finally { _handoff.unlock(); }
			try
			{
				if (request.publication() != _publication) { continue; }
				final var context = PhantomOpeningProjection060.project(request.publication().generator(), request.facts());
				final String exact = context.key();
				final var rows = request.publication().generation().rows();
				final var direct = rows.get(exact);
				final var match = request.publication().pending().match(context);
				final boolean compatible = direct == null && match != null;
				final var opening = compatible ? rows.get(match.key()) : direct;
				final var timing = match != null ? match.window() : null;
				_results.put(request.identity(), new Verified(request, compatible ? match.key() : exact, opening, context, timing, compatible));
				if (_results.size() > LIMIT) { _results.pollFirstEntry(); }
				_ready = Map.copyOf(_results);
			}
			catch (RuntimeException unsupported) { /* Normal gameplay proceeds when a projection cannot prove the context. */ }
		}
		dispatch();
	}

	private static Identity identity(Player player, Monster npc)
	{
		final var owner = player.getNativeWorkOwner();
		return owner == null || owner.sealed() || !owner.isCurrent() || owner.player() != player || player.getTarget() != npc ? null
			: new Identity(player.getObjectId(), owner.epoch(), npc.getNativeEvidenceTarget());
	}

	private static Snapshot capture(Player actor, Monster npc, Predicate<Skill> admitted, boolean normalAttack, long deadline)
	{
		if (System.nanoTime() - deadline >= 0) { return null; }
		try { return PhantomOpeningProjection060.capture(actor, npc, normalAttack, admitted, deadline); }
		catch (RuntimeException refused) { return null; }
	}
}
