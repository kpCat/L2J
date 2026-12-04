package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.HotStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.HotView;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;

/** Native decision read side. Only the existing checkpoint owner may build or replace a view. */
final class PhantomNativeCombatAdvisor
{
	static final String MODE_PROPERTY = "phantom.combat.knowledgeV2.decisionMode";
	private static final int REQUEST_LIMIT = 128;
	private static final long REQUEST_TTL = TimeUnit.MINUTES.toNanos(3);
	private static final long VIEW_TTL = TimeUnit.MINUTES.toNanos(2);

	private enum Mode { OFF, SHADOW, NATIVE }
	private record Published(HotView view, Set<Query> queries, long time) { }

	private final PhantomCombatKnowledgeStore _store;
	private final Mode _mode;
	private final boolean _invalidMode;
	private final ReentrantLock _requestLock = new ReentrantLock();
	private final LinkedHashMap<Query, Long> _requests = new LinkedHashMap<>(16, 0.75f, true);
	private final LongAdder _requested = new LongAdder();
	private final LongAdder _deduplicated = new LongAdder();
	private final LongAdder _dropped = new LongAdder();
	private final LongAdder _unavailable = new LongAdder();
	private final LongAdder _stale = new LongAdder();
	private final LongAdder _miss = new LongAdder();
	private final LongAdder _hit = new LongAdder();
	private final LongAdder _insufficient = new LongAdder();
	private final LongAdder _unsupported = new LongAdder();
	private final LongAdder _risk = new LongAdder();
	private final LongAdder _deadline = new LongAdder();
	private final LongAdder _qualified = new LongAdder();
	private final LongAdder _applied = new LongAdder();
	private final LongAdder _selected = new LongAdder();
	private final LongAdder _submitted = new LongAdder();
	private volatile Published _published;
	private long _refreshes;
	private long _refreshErrors;
	private long _refreshNanos;

	PhantomNativeCombatAdvisor(PhantomCombatKnowledgeStore store, String configured)
	{
		_store = store;
		_mode = switch (configured)
		{
			case "NATIVE" -> Mode.NATIVE;
			case "SHADOW" -> Mode.SHADOW;
			default -> Mode.OFF;
		};
		_invalidMode = _mode == Mode.OFF && !"OFF".equals(configured);
	}

	boolean enabled() { return _mode != Mode.OFF; }
	void risk() { _risk.increment(); }
	void deadline() { _deadline.increment(); }
	void unsupported() { _unsupported.increment(); }
	void selected() { _selected.increment(); }
	void submitted() { _submitted.increment(); }
	Generation generation() { return _store.generation(); }

	boolean current(Generation generation, long now)
	{
		final var snapshot = _published;
		return generation != null && snapshot != null && generation.equals(snapshot.view().generation())
			&& generation.equals(_store.generation()) && now - snapshot.time() >= 0 && now - snapshot.time() < VIEW_TTL;
	}

	double multiplier(Query query, double stock, double legacy, long millis, long now)
	{
		if (!enabled()) { return legacy; }
		final var context = query.context();
		if (query.source() != Source.NATIVE || query.profile() != 0 || query.skill().id() <= 0
			|| query.decisionShots() < 0 || query.decisionShots() > 7
			|| !PhantomTacticalDecision.exactCastDefinition(query.skill().definition()) || context.route() != 1
			|| context.classId() < 0 || context.levelBand() <= 0 || context.observedLevel() < context.levelBand()
			|| context.gear() < 0 || context.equipmentTraits() < 0 || context.target() <= 0 || context.targetGear() != 0
			|| context.acquisition() == Acquisition.UNKNOWN || context.group() != null
			|| context.effects().traits() == 0 || context.effects().control() != 0
			|| !(stock > 0) || !Double.isFinite(stock) || millis <= 0)
		{
			unsupported();
			return legacy;
		}
		final var generation = _store.generation();
		if (generation == null)
		{
			_unavailable.increment();
			return legacy;
		}
		request(query, now);
		final var snapshot = _published;
		if (snapshot == null)
		{
			_miss.increment();
			return legacy;
		}
		if (now - snapshot.time() < 0 || now - snapshot.time() >= VIEW_TTL)
		{
			_stale.increment();
			return legacy;
		}
		final var answer = snapshot.view().nativeDecision(query, generation, stock, millis);
		if (answer.status() != HotStatus.HIT)
		{
			switch (answer.status())
			{
				case STALE -> _stale.increment();
				case UNKNOWN -> _miss.increment();
				case INSUFFICIENT -> _insufficient.increment();
				default -> _unavailable.increment();
			}
			return legacy;
		}
		if (!generation.equals(_store.generation()))
		{
			_stale.increment();
			return legacy;
		}
		_hit.increment();
		final double proposed = Math.clamp(answer.forecast().predicted() / stock, 0.90, 1.10);
		if (!Double.isFinite(proposed)) { return legacy; }
		_qualified.increment();
		if (_mode != Mode.NATIVE || Math.abs(proposed - legacy) < 0.005) { return legacy; }
		_applied.increment();
		return proposed;
	}

	private void request(Query query, long now)
	{
		_requested.increment();
		if (!_requestLock.tryLock())
		{
			_dropped.increment();
			return;
		}
		try
		{
			if (_requests.replace(query, now) != null) { _deduplicated.increment(); }
			else if (_requests.size() < REQUEST_LIMIT) { _requests.put(query, now); }
			else { _dropped.increment(); }
		}
		finally { _requestLock.unlock(); }
	}

	void refresh(long now)
	{
		if (!enabled()) { return; }
		final long started = System.nanoTime();
		final Set<Query> keys;
		_requestLock.lock();
		try
		{
			_requests.values().removeIf(time -> now - time >= REQUEST_TTL);
			keys = Set.copyOf(_requests.keySet());
		}
		finally { _requestLock.unlock(); }
		final var current = _store.generation();
		if (keys.isEmpty() || current == null)
		{
			invalidate();
			return;
		}
		try
		{
			final var prior = _published;
			final var view = prior != null && current.equals(prior.view().generation()) && keys.equals(prior.queries())
				? prior.view() : _store.nativeDecisionView(List.copyOf(keys));
			_published = new Published(view, keys, now);
			_refreshes++;
		}
		catch (IOException | RuntimeException e)
		{
			invalidate();
			_refreshErrors++;
		}
		finally { _refreshNanos = System.nanoTime() - started; }
	}

	void invalidate() { _published = null; }

	String status(long now)
	{
		final var snapshot = _published;
		return "{\"mode\":\"" + _mode + "\",\"invalidMode\":" + _invalidMode
			+ ",\"hotRevision\":" + (snapshot == null ? "null" : snapshot.view().generation().revision())
			+ ",\"hotAgeMillis\":" + (snapshot == null ? "null" : TimeUnit.NANOSECONDS.toMillis(now - snapshot.time()))
			+ ",\"hotEntries\":" + (snapshot == null ? 0 : snapshot.view().entries())
			+ ",\"refreshes\":" + _refreshes + ",\"refreshErrors\":" + _refreshErrors + ",\"refreshNanos\":" + _refreshNanos
			+ ",\"requested\":" + _requested.sum() + ",\"deduplicated\":" + _deduplicated.sum() + ",\"dropped\":" + _dropped.sum()
			+ ",\"hit\":" + _hit.sum() + ",\"miss\":" + _miss.sum() + ",\"stale\":" + _stale.sum()
			+ ",\"unavailable\":" + _unavailable.sum() + ",\"unsupported\":" + _unsupported.sum()
			+ ",\"insufficient\":" + _insufficient.sum() + ",\"risk\":" + _risk.sum() + ",\"deadline\":" + _deadline.sum()
			+ ",\"qualified\":" + _qualified.sum() + ",\"applied\":" + _applied.sum() + ",\"selectedWithForecast\":" + _selected.sum()
			+ ",\"submittedWithForecast\":" + _submitted.sum() + "}";
	}
}
