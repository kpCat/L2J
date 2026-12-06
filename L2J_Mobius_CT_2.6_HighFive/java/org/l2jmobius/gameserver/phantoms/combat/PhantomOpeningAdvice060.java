package org.l2jmobius.gameserver.phantoms.combat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningProjection060.Snapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Prefix;

/** One shared off-tick lane for exact queries after a verified 060 terminal is installed. */
final class PhantomOpeningAdvice060
{
	private static final int LIMIT = 128;
	private static final long CAPTURE_NANOS = 600_000;
	private record Identity(int actor, long epoch, Target target) { }
	private record Request(Identity identity, Snapshot facts, Generation generation, boolean normalAttack) { }
	record Verified(Request request, String key, Opening opening, PhantomSoloOpening060.Context context)
	{
		Generation generation() { return request.generation(); }
		boolean current(Player actor, Monster npc, Predicate<Skill> admitted, boolean normalAttack, long deadline)
		{
			if (normalAttack != request.normalAttack() || !request.identity().equals(identity(actor, npc))) { return false; }
			final var captured = capture(actor, npc, admitted, normalAttack, deadline);
			return captured != null && captured.equals(request.facts());
		}
	}

	private final ReentrantLock _handoff = new ReentrantLock();
	private final AtomicBoolean _scheduled = new AtomicBoolean();
	private final LinkedHashMap<Identity, Request> _pending = new LinkedHashMap<>();
	private final LinkedHashMap<Identity, Verified> _results = new LinkedHashMap<>();
	private volatile Map<Identity, Verified> _ready = Map.of();
	private volatile PhantomCombatScenarioGenerator _generator;

	void prepare(PhantomCombatScenarioGenerator generator) { _generator = generator; }

	Verified ready(Player player, Monster npc, Generation generation)
	{
		final var identity = identity(player, npc);
		final var result = identity == null ? null : _ready.get(identity);
		return result != null && result.generation() == generation ? result : null;
	}

	void offer(Player player, Monster npc, Generation generation, Predicate<Skill> admitted, boolean normalAttack)
	{
		final var weapon = player.getActiveWeaponItem();
		if (_generator == null || weapon == null || !generation.prefixes().contains(new Prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), npc.getId()))) { return; }
		final Identity identity = identity(player, npc);
		if (identity == null) { return; }
		final var snapshot = capture(player, npc, admitted, normalAttack, System.nanoTime() + CAPTURE_NANOS);
		if (snapshot == null || !identity.equals(identity(player, npc)) || !_handoff.tryLock()) { return; }
		try
		{
			final var known = _ready.get(identity);
			if (known != null && known.generation() == generation && known.request().facts().equals(snapshot)) { return; }
			if (_pending.size() >= LIMIT && !_pending.containsKey(identity)) { return; }
			_pending.put(identity, new Request(identity, snapshot, generation, normalAttack));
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
				final var context = PhantomOpeningProjection060.project(_generator, request.facts());
				final String key = context.key();
				final var opening = request.generation().rows().get(key);
				_results.put(request.identity(), new Verified(request, key, opening, context));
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
