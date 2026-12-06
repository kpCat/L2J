package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;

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
	// Opt-in for the stock shot prior and its own decision evidence namespace.
	static final String SHOT_PROPERTY = "phantom.combat.knowledgeV2.shotAware";
	static final String MATCHED_PROPERTY = "phantom.combat.sim049";
	private static final int REQUEST_LIMIT = 128;
	private static final long REQUEST_TTL = TimeUnit.MINUTES.toNanos(3);
	private static final long VIEW_TTL = TimeUnit.MINUTES.toNanos(2);

	private enum Mode { OFF, SHADOW, NATIVE }
	enum ActionSource { STOCK_NATIVE, SIM_MECHANICAL_PRIOR, NATIVE_CALIBRATED }
	record ActionForecast(ActionSource source, double damage, long episodes, double confidence, long knownMisses, Generation generation) { }
	enum ActionEvent { EVALUATED, STOCK, NATIVE, COMPARED, SAME_CHOICE, CHANGED_CHOICE, SELECTED, CALIBRATED_SELECTED,
		DISPATCHED, LAUNCH_CHANGED, NO_BASIC_WITNESS, SHIELD, HIT, MISS, REFUSED, ADMITTED, COMMITTED }
	private record ActionReceipt(PhantomCombatKnowledge.Episode episode, long profile, int skill, int rank,
		ActionSource source, org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot shot,
		double stock, double predicted, double actual, boolean missed, double mp, double seconds, int ammo) { }
	private enum MatchedMode { OFF, SHADOW, ADVISE }
	enum MatchedDecision
	{
		ORDINARY, EXPLORATION, INELIGIBLE_OPENING, UNAVAILABLE, FUTURE_START, AGE_EXPIRED, OUTSIDE_SCENE, PREFILTER_MISS, PREFILTER_MATCH,
		DEADLINE, RISK, CONTEXT_MISMATCH, BAND_MISMATCH, ACTION_POLICY_MISMATCH, STOCK_CHOICE_ABSENT,
		SAME_CHOICE, EXACT_QUERY, QUALIFIED, UTILITY_GAP, NATIVE_LEGALITY, PROPOSED, SELECTED, SUBMITTED, CHANGED, GENERATION_CHANGED, DISPATCH_BUSY,
		COMPATIBILITY_REFUSED, AMBIGUOUS, CLASS_MISS, LEVEL_MISS, GEAR_MISS, TARGET_MISS, PREFIX_BAND_MISS,
		EXACT_HIT, COMPATIBLE_HIT, EXACT_SAME_CHOICE, COMPATIBLE_SAME_CHOICE, EXACT_QUALIFIED, COMPATIBLE_QUALIFIED,
		EXACT_SELECTED, COMPATIBLE_SELECTED, EXACT_SUBMITTED, COMPATIBLE_SUBMITTED, EXACT_APPLIED, COMPATIBLE_APPLIED
	}
	enum Refusal
	{
		NON_MONSTER, TARGET_PROVENANCE, TARGET_KIND, TARGET_STATE, ACTOR_SCOPE, ACTOR_STATE, LOW_HP,
		AUTO_SHOTS, OTHER_ATTACKER, ACTOR_EFFECTS, TARGET_EFFECTS, SCENE_TRUNCATED, TARGET_CASTING,
		DANGER, OWNER_EVIDENCE, DECISION_CHANGED
	}
	enum ShotEvent { AUTO_ENABLED, KNOWN, ELIGIBLE, UNCERTAIN, DEPLETED, CHANGED, SELECTED, SUBMITTED, ACCEPTED, MISMATCH, UNCONFIRMED,
		ACTUAL_NONE, ACTUAL_SS, ACTUAL_SPS, ACTUAL_BSS }
	private record Published(HotView view, Set<Query> queries, long time) { }
	record MatchedPublication(String sha, PhantomSimTactics.MatchedSnapshot snapshot, PhantomCombatScenarioGenerator generator,
		String modelPin, Instant loaded, long revision, MatchedCounters counters) { }

	static final class MatchedCounters
	{
		private static final int DEMAND_CAP = 128;
		private static final int SAMPLE_RATE = 8;
		record Demand(int profession, int level, int item, int npc, PhantomSimTactics.ResourceBands bands,
			PhantomSimTactics.MatchedSnapshot.Prefix missing, String eligibility, String scene) { }
		private record CompatibleSource(int distance, String proof) { }

		private final EnumMap<MatchedDecision, LongAdder> _counts = new EnumMap<>(MatchedDecision.class);
		private final AtomicLong _demandSeen = new AtomicLong();
		private final LongAdder _demandOverflow = new LongAdder();
		private final LongAdder _demandBusy = new LongAdder();
		private final Map<Demand, Long> _demand = new LinkedHashMap<>();
		private final ReentrantLock _demandLock = new ReentrantLock();
		private volatile CompatibleSource _compatibleSource;

		MatchedCounters() { for (var reason : MatchedDecision.values()) { _counts.put(reason, new LongAdder()); } }
		void add(MatchedDecision reason) { _counts.get(reason).increment(); }
		long count(MatchedDecision reason) { return _counts.get(reason).sum(); }
		String json(MatchedDecision... keys)
		{
			final var out = new java.util.StringJoiner(",", "{", "}");
			for (var key : keys) { out.add("\"" + key + "\":" + count(key)); }
			return out.toString();
		}

		boolean sampleDemand() { return _demandSeen.getAndIncrement() % SAMPLE_RATE == 0; }

		void compatibleSource(int distance, String proof) { _compatibleSource = new CompatibleSource(distance, proof); }

		String sourceJson()
		{
			final var source = _compatibleSource;
			return source == null ? "null" : "{\"distance\":" + source.distance() + ",\"rowProof\":" + jsonString(source.proof()) + "}";
		}

		void recordDemand(Demand key)
		{
			if (!_demandLock.tryLock()) { _demandBusy.increment(); return; }
			try
			{
				if (_demand.size() < DEMAND_CAP || _demand.containsKey(key)) { _demand.merge(key, 1L, Long::sum); }
				else { _demandOverflow.increment(); }
			}
			finally { _demandLock.unlock(); }
		}

		String demandJson()
		{
			_demandLock.lock();
			try
			{
				final var rows = new StringJoiner(",", "[", "]");
				_demand.entrySet().stream().sorted(Map.Entry.<Demand, Long>comparingByValue().reversed()).forEach(entry ->
				{
					final var key = entry.getKey();
					rows.add("{\"class\":" + key.profession() + ",\"level\":" + key.level() + ",\"item\":" + key.item()
						+ ",\"npc\":" + key.npc() + ",\"hp\":" + key.bands().hp() + ",\"mp\":" + key.bands().mp()
						+ ",\"prefixMiss\":\"" + key.missing() + "\",\"eligibility\":\"" + key.eligibility()
						+ "\",\"scene\":" + jsonString(key.scene()) + ",\"count\":" + entry.getValue() + "}");
				});
				final long seen = _demandSeen.get();
				return "{\"seen\":" + seen + ",\"sampled\":" + ((seen + SAMPLE_RATE - 1) / SAMPLE_RATE)
					+ ",\"sampleRate\":" + SAMPLE_RATE + ",\"capacity\":" + DEMAND_CAP + ",\"overflow\":" + _demandOverflow.sum()
					+ ",\"busy\":" + _demandBusy.sum() + ",\"rows\":" + rows + "}";
			}
			finally { _demandLock.unlock(); }
		}
	}

	private final PhantomCombatKnowledgeStore _store;
	private final Mode _mode;
	private final boolean _invalidMode;
	private final Path _matchedExport;
	private final String[] _matchedPins;
	private final MatchedMode _matchedMode;
	private final PhantomCombatContextCatalog _matchedCatalog;
	private final PhantomSimPublicationFollow _follow;
	private final boolean _invalidFollow;
	private final PhantomPaidSimAdvisor _paidSim;
	private final PhantomPaidSimAdvisor _reserveSim;
	private final PhantomPaidSimAdvisor _courseSim;
	private final PhantomPaidSimAdvisor _directSim;
	private final PhantomUtilityAdvisor058 _utilitySim;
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
	private final EnumMap<Refusal, LongAdder> _refusals = new EnumMap<>(Refusal.class);
	private final boolean _shotAware = Boolean.getBoolean(SHOT_PROPERTY);
	private final EnumMap<ShotEvent, LongAdder> _shots = new EnumMap<>(ShotEvent.class);
	private final LongAdder _deadline = new LongAdder();
	private final LongAdder _qualified = new LongAdder();
	private final LongAdder _applied = new LongAdder();
	private final LongAdder _selected = new LongAdder();
	private final LongAdder _submitted = new LongAdder();
	private final LongAdder[] _actions = java.util.Arrays.stream(ActionEvent.values()).map(event -> new LongAdder()).toArray(LongAdder[]::new);
	private volatile ActionReceipt _lastAction;
	private final MatchedCounters _matchedBoot = new MatchedCounters();
	private final ReentrantReadWriteLock _matchedDispatch = new ReentrantReadWriteLock();
	private volatile Published _published;
	private volatile MatchedPublication _matched;
	private String _matchedState;
	private long _matchedAttempt;
	private long _refreshes;
	private long _refreshErrors;
	private long _refreshNanos;

	PhantomNativeCombatAdvisor(PhantomCombatKnowledgeStore store, String configured)
	{
		this(store, configured, null, "OFF", null);
	}

	PhantomNativeCombatAdvisor(PhantomCombatKnowledgeStore store, String configured, Path matchedExport, String matchedConfig,
		PhantomCombatContextCatalog matchedCatalog)
	{
		this(store, configured, matchedExport, matchedConfig, matchedCatalog, null, false);
	}

	PhantomNativeCombatAdvisor(PhantomCombatKnowledgeStore store, String configured, Path matchedExport, String matchedConfig,
		PhantomCombatContextCatalog matchedCatalog, PhantomSimPublicationFollow follow)
	{
		this(store, configured, matchedExport, matchedConfig, matchedCatalog, follow, false);
	}

	PhantomNativeCombatAdvisor(PhantomCombatKnowledgeStore store, String configured, Path matchedExport, String matchedConfig,
		PhantomCombatContextCatalog matchedCatalog, PhantomSimPublicationFollow follow, boolean invalidFollow)
	{
		this(store, configured, matchedExport, matchedConfig, matchedCatalog, follow, invalidFollow, null);
	}

	PhantomNativeCombatAdvisor(PhantomCombatKnowledgeStore store, String configured, Path matchedExport, String matchedConfig,
		PhantomCombatContextCatalog matchedCatalog, PhantomSimPublicationFollow follow, boolean invalidFollow, Path paidGame)
	{
		_store = store;
		_matchedExport = matchedExport;
		_matchedCatalog = matchedCatalog;
		_matchedPins = matchedConfig.matches("(SHADOW|ADVISE):[a-f0-9]{64}:[a-f0-9]{64}") ? matchedConfig.split(":") : null;
		_matchedMode = _matchedPins == null || _matchedExport == null || _matchedCatalog == null ? MatchedMode.OFF : MatchedMode.valueOf(_matchedPins[0]);
		_follow = _matchedMode == MatchedMode.OFF ? null : follow;
		_invalidFollow = invalidFollow || follow != null && _follow == null;
		_paidSim = new PhantomPaidSimAdvisor(paidGame, matchedCatalog, System.getProperty(PhantomPaidSimAdvisor.PROPERTY, "OFF"));
		_reserveSim = new PhantomPaidSimAdvisor(paidGame, matchedCatalog, System.getProperty(PhantomPaidSimAdvisor.RESERVE_PROPERTY, "OFF"), true);
		_courseSim = new PhantomPaidSimAdvisor(paidGame, matchedCatalog, System.getProperty(PhantomPaidSimAdvisor.COURSE_PROPERTY, "OFF"), true, true);
		_directSim = new PhantomPaidSimAdvisor(paidGame, matchedCatalog, System.getProperty(PhantomPaidSimAdvisor.DIRECT_PROPERTY, "OFF"), true, true, true);
		_utilitySim = new PhantomUtilityAdvisor058(paidGame, matchedCatalog, System.getProperty(PhantomUtilityCourse058.PROPERTY, "OFF"));
		_matchedState = "OFF".equals(matchedConfig) ? "OFF" : _matchedMode == MatchedMode.OFF ? "INVALID_PIN" : "UNAVAILABLE";
		for (var reason : Refusal.values()) { _refusals.put(reason, new LongAdder()); }
		for (var event : ShotEvent.values()) { _shots.put(event, new LongAdder()); }
		_mode = switch (configured)
		{
			case "NATIVE" -> Mode.NATIVE;
			case "SHADOW" -> Mode.SHADOW;
			default -> Mode.OFF;
		};
		_invalidMode = _mode == Mode.OFF && !"OFF".equals(configured);
	}

	boolean enabled() { return _mode != Mode.OFF; }
	boolean shotAware() { return _shotAware; }
	void shot(ShotEvent event) { _shots.get(event).increment(); }
	boolean matchedEnabled() { return _matchedMode != MatchedMode.OFF; }
	boolean matchedAdvises() { return _matchedMode == MatchedMode.ADVISE; }
	PhantomPaidSimAdvisor paidSim() { return _paidSim; }
	PhantomPaidSimAdvisor reserveSim() { return _reserveSim; }
	PhantomPaidSimAdvisor courseSim() { return _courseSim; }
	PhantomPaidSimAdvisor directSim() { return _directSim; }
	PhantomUtilityAdvisor058 utilitySim() { return _utilitySim; }
	MatchedPublication matched(Instant now)
	{
		final var published = _matched;
		return published != null && published.snapshot().fresh(now) ? published : null;
	}
	MatchedPublication matchedPublication() { return _matched; }
	MatchedDecision matchedFence(MatchedPublication publication, Instant now)
	{
		if (publication == null || publication != _matched) { return MatchedDecision.GENERATION_CHANGED; }
		return freshness(publication, now);
	}

	static MatchedDecision freshness(MatchedPublication publication, Instant now)
	{
		if (publication.snapshot().fresh(now)) { return null; }
		if (publication.snapshot().compatibilityRevoked()) { return MatchedDecision.COMPATIBILITY_REFUSED; }
		return now.isBefore(publication.snapshot().started()) ? MatchedDecision.FUTURE_START : MatchedDecision.AGE_EXPIRED;
	}

	boolean dispatchMatched(MatchedPublication publication, BooleanSupplier dispatch, boolean skipped)
	{
		final var lease = _matchedDispatch.readLock();
		if (!lease.tryLock())
		{
			matchedDecision(publication, MatchedDecision.DISPATCH_BUSY);
			return skipped;
		}
		try
		{
			final var reason = matchedFence(publication, Instant.now());
			if (reason == null)
			{
				return publication.snapshot().attested() ? PhantomSimCompatibility052.dispatch(dispatch, skipped) : dispatch.getAsBoolean();
			}
			matchedDecision(publication, reason);
			return skipped;
		}
		finally { lease.unlock(); }
	}
	void matchedDecision(MatchedPublication publication, MatchedDecision reason)
	{
		_matchedBoot.add(reason);
		if (publication != null) { publication.counters().add(reason); }
	}
	void refuse(Refusal reason) { _refusals.get(reason).increment(); }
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

	void action(ActionEvent event) { _actions[event.ordinal()].increment(); }

	void actionReceipt(PhantomCombatKnowledge.Episode episode, long profile, PhantomOrdinaryActionForecast.Projection action,
		double actual, boolean missed)
	{
		final var skill = action.query().skill();
		_lastAction = new ActionReceipt(episode, profile, skill.id(), skill.rank(), action.forecast().source(), action.shot(),
			action.stock(), action.forecast().damage(), actual, missed, action.mpCost(), action.castSeconds(),
			action.ammunition() == null ? 0 : action.ammunition().item());
	}

	ActionForecast actionForecast(Query query, double stock, long millis, long now)
	{
		action(ActionEvent.EVALUATED);
		final var generation = _store.generation();
		final var answer = enabled() && PhantomCombatKnowledge.actionQuery(query) && stock > 0
			&& Double.isFinite(stock) && millis > 0 ? nativeAnswer(query, stock, millis, now, generation) : null;
		if (_mode == Mode.NATIVE && answer != null && answer.status() == HotStatus.HIT)
		{
			final var forecast = answer.forecast();
			final double correction = Math.clamp(forecast.predicted() / stock, 0.90, 1.10);
			if (Double.isFinite(correction) && Math.abs(correction - 1) >= 0.005)
			{
				action(ActionEvent.NATIVE);
				return new ActionForecast(ActionSource.NATIVE_CALIBRATED, stock * correction, forecast.episodes(), forecast.confidence(), answer.knownMisses(), generation);
			}
		}
		action(ActionEvent.STOCK);
		return new ActionForecast(ActionSource.STOCK_NATIVE, stock, answer == null ? 0 : answer.forecast().episodes(),
			answer == null ? 0 : answer.forecast().confidence(), answer == null ? 0 : answer.knownMisses(), null);
	}

	double multiplier(Query query, double stock, double legacy, long millis, long now)
	{
		if (!enabled()) { return legacy; }
		final var context = query.context();
		if (query.source() != Source.NATIVE || query.profile() != 0 || query.skill().id() <= 0
			|| query.decisionShots() < 0 || query.decisionShots() > 7
				&& (!_shotAware || !PhantomCombatKnowledge.normalizedShotKey(query.decisionShots()))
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
		final var answer = nativeAnswer(query, stock, millis, now, _store.generation());
		if (answer == null || answer.status() != HotStatus.HIT) { return legacy; }
		final double proposed = Math.clamp(answer.forecast().predicted() / stock, 0.90, 1.10);
		if (!Double.isFinite(proposed)) { return legacy; }
		_qualified.increment();
		if (_mode != Mode.NATIVE || Math.abs(proposed - legacy) < 0.005) { return legacy; }
		_applied.increment();
		return proposed;
	}

	private PhantomCombatKnowledgeStore.HotAnswer nativeAnswer(Query query, double stock, long millis, long now, Generation generation)
	{
		if (generation == null)
		{
			_unavailable.increment();
			return null;
		}
		request(query, now);
		final var snapshot = _published;
		if (snapshot == null)
		{
			_miss.increment();
			return null;
		}
		if (now - snapshot.time() < 0 || now - snapshot.time() >= VIEW_TTL)
		{
			_stale.increment();
			return null;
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
			return PhantomCombatKnowledge.actionQuery(query) && (answer.status() == HotStatus.INSUFFICIENT || answer.status() == HotStatus.UNKNOWN)
				&& generation.equals(_store.generation()) ? answer : null;
		}
		if (!generation.equals(_store.generation()))
		{
			_stale.increment();
			return null;
		}
		_hit.increment();
		return answer;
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
		refreshMatched(now);
		_paidSim.refresh();
		_reserveSim.refresh(_paidSim.current());
		_courseSim.refresh(_reserveSim.current());
		if (_courseSim.current() != null) { _directSim.refresh(_reserveSim.current()); }
		_utilitySim.refresh();
		_utilitySim.refresh059(_matched != null && _paidSim.current() != null && _reserveSim.current() != null
			&& _courseSim.current() != null && _directSim.current() != null);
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

	private void refreshMatched(long now)
	{
		if (!matchedEnabled()) { return; }
		final Instant wallClock = Instant.now();
		if (_follow != null)
		{
			final var verified = _follow.refresh(now, wallClock);
			if (verified != null)
			{
				if (_matched == null || !_matched.sha().equals(verified.sha()))
				{
					if (_matchedAttempt != 0 && now - _matchedAttempt < TimeUnit.MINUTES.toNanos(1)) { return; }
					try { publishMatched(verified.sha(), verified.snapshot(), wallClock); }
					catch (IOException | RuntimeException refused)
					{
						_matchedAttempt = now;
						if (_matched == null) { _matchedState = "MODEL_UNAVAILABLE"; }
					}
				}
				return;
			}
			if (_follow.compatibilityRefused())
			{
				final var swap = _matchedDispatch.writeLock();
				if (swap.tryLock())
				{
					try { _matched = null; _matchedState = "COMPATIBILITY_REFUSED"; }
					finally { swap.unlock(); }
				}
				return;
			}
		}
		if (_matched != null || _matchedState.equals("STALE") || _matchedAttempt != 0 && now - _matchedAttempt < TimeUnit.MINUTES.toNanos(1)) { return; }
		_matchedAttempt = now;
		try
		{
			final String hash = _matchedPins[1];
			final var matched = PhantomSimTactics.MatchedSnapshot.open(_matchedExport.resolve(hash + ".matched-sim"), hash, _matchedPins[2]);
			if (!matched.fresh(wallClock)) { _matchedState = "STALE"; return; }
			publishMatched(hash, matched, wallClock);
		}
		catch (IOException | RuntimeException refused) { _matchedState = "UNAVAILABLE"; }
	}

	private void publishMatched(String sha, PhantomSimTactics.MatchedSnapshot snapshot, Instant wallClock) throws IOException
	{
		final var previous = _matched;
		final var generator = previous == null ? new PhantomCombatScenarioGenerator(_matchedCatalog) : previous.generator();
		final var publication = new MatchedPublication(sha, snapshot, generator, generator.gradedFingerprint(), wallClock,
			previous == null ? 1 : previous.revision() + 1, new MatchedCounters());
		// The checkpoint retries on its next pass if an admitted native invocation is still in flight.
		final var swap = _matchedDispatch.writeLock();
		if (!swap.tryLock()) { return; }
		try { _matched = publication; _matchedState = "VERIFIED"; }
		finally { swap.unlock(); }
	}

	void invalidate() { _published = null; }

	String status(long now)
	{
		final var snapshot = _published;
		final var matched = _matched;
		final var refusals = new java.util.StringJoiner(",", "{", "}");
		long risk = 0;
		for (var entry : _refusals.entrySet())
		{
			final long count = entry.getValue().sum();
			risk += count;
			refusals.add("\"" + entry.getKey() + "\":" + count);
		}
		final var shots = new StringJoiner(",", "{", "}");
		_shots.forEach((event, count) -> shots.add("\"" + event + "\":" + count.sum()));
		final var actions = new StringJoiner(",", "{", "}");
		for (var event : ActionEvent.values()) { actions.add("\"" + event + "\":" + _actions[event.ordinal()].sum()); }
		return "{\"mode\":\"" + _mode + "\",\"invalidMode\":" + _invalidMode
			+ ",\"shotAware\":" + _shotAware + ",\"shotFunnel\":" + shots + ",\"ordinaryActions\":" + actions
			+ ",\"lastOrdinaryReceipt\":" + actionStatus(_lastAction)
			+ ",\"matchedSim\":" + matchedStatus(matched) + ",\"paidSim053\":" + _paidSim.status() + ",\"paidSim055\":" + _reserveSim.status()
			+ ",\"paidSim056\":" + _courseSim.status()
			+ ",\"paidSim057\":" + _directSim.status()
			+ ",\"utilitySim058\":" + _utilitySim.status() + ",\"utilitySim059\":" + _utilitySim.status059()
			+ ",\"utilitySim060\":" + _utilitySim.status060()
			+ ",\"hotRevision\":" + (snapshot == null ? "null" : snapshot.view().generation().revision())
			+ ",\"hotAgeMillis\":" + (snapshot == null ? "null" : TimeUnit.NANOSECONDS.toMillis(now - snapshot.time()))
			+ ",\"hotEntries\":" + (snapshot == null ? 0 : snapshot.view().entries())
			+ ",\"refreshes\":" + _refreshes + ",\"refreshErrors\":" + _refreshErrors + ",\"refreshNanos\":" + _refreshNanos
			+ ",\"requested\":" + _requested.sum() + ",\"deduplicated\":" + _deduplicated.sum() + ",\"dropped\":" + _dropped.sum()
			+ ",\"hit\":" + _hit.sum() + ",\"miss\":" + _miss.sum() + ",\"stale\":" + _stale.sum()
			+ ",\"unavailable\":" + _unavailable.sum() + ",\"unsupported\":" + _unsupported.sum()
			+ ",\"insufficient\":" + _insufficient.sum() + ",\"risk\":" + risk + ",\"refusals\":" + refusals + ",\"deadline\":" + _deadline.sum()
			+ ",\"qualified\":" + _qualified.sum() + ",\"applied\":" + _applied.sum() + ",\"selectedWithForecast\":" + _selected.sum()
			+ ",\"submittedWithForecast\":" + _submitted.sum() + "}";
	}

	private static String actionStatus(ActionReceipt receipt)
	{
		if (receipt == null) { return "null"; }
		final var episode = receipt.episode();
		return "{\"actor\":" + episode.actor() + ",\"profile\":" + receipt.profile() + ",\"epoch\":" + episode.epoch()
			+ ",\"target\":" + episode.target() + ",\"spawn\":" + episode.spawn() + ",\"skill\":" + receipt.skill() + ",\"rank\":" + receipt.rank()
			+ ",\"source\":\"" + receipt.source() + "\",\"shot\":\"" + receipt.shot() + "\",\"miss\":" + receipt.missed()
			+ ",\"stock\":" + receipt.stock() + ",\"predicted\":" + receipt.predicted() + ",\"actualHp\":" + receipt.actual()
			+ ",\"mpCost\":" + receipt.mp() + ",\"seconds\":" + receipt.seconds() + ",\"ammo\":" + receipt.ammo() + "}";
	}

	private String matchedStatus(MatchedPublication matched)
	{
		final var freshness = matched == null ? null : freshness(matched, Instant.now());
		final String state = freshness == null ? _matchedState : freshness.name();
		final String follow = _invalidFollow ? "INVALID_PIN" : _follow == null ? "OFF" : _follow.state();
		final var events = MatchedDecision.values();
		return "{\"state\":\"" + state + "\",\"mode\":\"" + _matchedMode + "\",\"source\":\"SIMULATED\""
			+ ",\"bootstrap\":" + jsonString(_matchedPins == null ? null : _matchedPins[1])
			+ ",\"followState\":\"" + follow + "\",\"followExportOpens\":" + (_follow == null ? 0 : _follow.opens())
			+ ",\"compatibility\":\"" + (_follow == null ? "UNATTESTED" : _follow.compatibilityState()) + "\""
			+ ",\"followRecovered\":" + (_follow != null && _follow.recovered())
			+ ",\"generation\":" + jsonString(matched == null ? null : matched.sha())
			+ ",\"plan\":" + jsonString(matched == null ? null : matched.snapshot().plan())
			+ ",\"checkpoint\":" + jsonString(matched == null ? null : matched.snapshot().checkpoint())
			+ ",\"generationRevision\":" + (matched == null ? 0 : matched.revision())
			+ ",\"loadedUtc\":" + jsonString(matched == null ? null : matched.loaded().toString())
			+ ",\"qualifiedExactBands\":" + (matched == null ? 0 : matched.snapshot().rows().size())
			+ ",\"queries\":" + _matchedBoot.count(MatchedDecision.EXACT_QUERY) + ",\"qualified\":" + _matchedBoot.count(MatchedDecision.QUALIFIED)
			+ ",\"selected\":" + _matchedBoot.count(MatchedDecision.SELECTED) + ",\"submitted\":" + _matchedBoot.count(MatchedDecision.SUBMITTED)
			+ ",\"refusals\":" + _matchedBoot.json(MatchedDecision.UNAVAILABLE, MatchedDecision.DEADLINE, MatchedDecision.OUTSIDE_SCENE,
				MatchedDecision.CONTEXT_MISMATCH, MatchedDecision.NATIVE_LEGALITY, MatchedDecision.UTILITY_GAP, MatchedDecision.CHANGED)
			+ ",\"bootFunnel\":" + _matchedBoot.json(events)
			+ ",\"generationFunnel\":" + (matched == null ? "null" : matched.counters().json(events))
			+ ",\"lastCompatibleSource\":" + (matched == null ? "null" : matched.counters().sourceJson())
			+ ",\"demand\":" + (matched == null ? "null" : matched.counters().demandJson()) + "}";
	}

	private static String jsonString(String value) { return value == null ? "null" : "\"" + value + "\""; }
}
