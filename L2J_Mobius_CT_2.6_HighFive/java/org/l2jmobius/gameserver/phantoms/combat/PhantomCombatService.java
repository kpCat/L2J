/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.LongSupplier;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ExternalOwnedAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionSkillKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionActorPosition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PlayableSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RespawnOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ShotOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.TargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpConsequenceSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpLinkedServitorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpLocalSupportSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RaidTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.learning.LearningPolicy;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPveSelection;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3.StockAuditAuthority;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.SiegeTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ThreatObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken;

public final class PhantomCombatService
{
	public enum ServiceState
	{
		NEW,
		RUNNING,
		STOPPING,
		STOPPED,
		FAILED
	}

	public enum StartStatus
	{
		ACCEPTED,
		IDEMPOTENT,
		REJECTED_STATE,
		REJECTED_CAPACITY,
		REJECTED_EXISTING,
		REJECTED_ACTOR,
		REJECTED_TARGET,
		SUPPLY_REQUIRED,
		UNSUPPORTED_LOADOUT,
		CANCELLED,
		BACKEND_FAILURE
	}

	public enum CancelStatus
	{
		CANCELLED_CLEAN,
		CLEANUP_PENDING,
		CLEANUP_FAILED,
		NOT_FOUND,
		ALREADY_TERMINAL,
		NOT_RUNNING
	}

	public enum CleanupState
	{
		NONE,
		PENDING,
		IN_PROGRESS,
		FAILED_RETRYABLE,
		COMPLETE
	}

	public enum DispatchState
	{
		SCHEDULED,
		RUNNING,
		FINISHED,
		CANCELLED
	}

	public enum ExternalActionKind
	{
		ACQUISITION,
		PARTY_TACTIC,
		PARTY_SUPPORT,
		PARTY_ROUTE,
		PARTY_REJOIN,
		PARTY_RETREAT,
		PVP_RETREAT,
		SIEGE_ROUTE
	}

	public enum ExternalActionStatus
	{
		ACQUIRED,
		REJECTED_STATE,
		REJECTED_EXISTING,
		REJECTED_ACTOR,
		CANCELLED,
		BACKEND_FAILURE
	}

	public record StartResult(StartStatus status, PhantomCombatSessionSnapshot session)
	{
		public boolean accepted()
		{
			return (status == StartStatus.ACCEPTED) || (status == StartStatus.IDEMPOTENT);
		}
	}

	public record ServiceSnapshot(ServiceState state, int activeSessions, int terminalSessions, int queuedSessions, int currentWorkers, int actorLeases, int externalActions, int maximumSessions)
	{
		public static ServiceSnapshot inactive()
		{
			return new ServiceSnapshot(ServiceState.STOPPED, 0, 0, 0, 0, 0, 0, 0);
		}
	}

	public record PvpObservedTarget(PvpTargetSnapshot target, PvpConsequenceSnapshot consequences, PvpLocalSupportSnapshot localSupport, PvpLinkedServitorSnapshot linkedServitor, boolean canonicalContextAllowed, boolean actualAttacker, boolean selectedTarget, boolean declaredClanWar)
	{
		public PvpObservedTarget(PvpTargetSnapshot target, PvpConsequenceSnapshot consequences, PvpLocalSupportSnapshot localSupport, PvpLinkedServitorSnapshot linkedServitor, boolean canonicalContextAllowed, boolean actualAttacker, boolean selectedTarget)
		{
			this(target, consequences, localSupport, linkedServitor, canonicalContextAllowed, actualAttacker, selectedTarget, false);
		}
		public PvpObservedTarget(PvpTargetSnapshot target, PvpConsequenceSnapshot consequences, PvpLocalSupportSnapshot localSupport, boolean canonicalContextAllowed, boolean actualAttacker, boolean selectedTarget)
		{
			this(target, consequences, localSupport, null, canonicalContextAllowed, actualAttacker, selectedTarget);
		}

		public PvpObservedTarget
		{
			Objects.requireNonNull(target, "target");
			Objects.requireNonNull(consequences, "consequences");
			Objects.requireNonNull(localSupport, "localSupport");
		}
	}

	public record PvpObservation(ActorSnapshot actor, int actorLevel, List<PhantomCombatMode> supportedModes, List<PvpObservedTarget> targets)
	{
		public PvpObservation
		{
			Objects.requireNonNull(actor, "actor");
			if ((actorLevel < 1) || (supportedModes == null) || (supportedModes.size() > PhantomCombatMode.values().length) || (targets == null) || (targets.size() > 32))
			{
				throw new IllegalArgumentException("Invalid bounded PvP observation.");
			}
			supportedModes = List.copyOf(supportedModes);
			targets = List.copyOf(targets);
		}
	}

	public record ExternalActionRequest(long profileId, ExternalActionKind kind, String operationKey, long deadlineLogicalNanos, PhantomCancellationToken ownershipToken)
	{
		public ExternalActionRequest
		{
			if ((profileId <= 0) || (kind == null) || (operationKey == null) || operationKey.isBlank() || (operationKey.length() > 128) || (deadlineLogicalNanos <= 0) || (ownershipToken == null))
			{
				throw new IllegalArgumentException("Invalid external combat action request.");
			}
		}
	}

	public record ExternalActionResult(ExternalActionStatus status, ExternalActionLease lease)
	{
		public ExternalActionResult
		{
			if ((status == ExternalActionStatus.ACQUIRED) != (lease != null))
			{
				throw new IllegalArgumentException("External action status and lease disagree.");
			}
		}
	}

	@FunctionalInterface
	public interface Dispatcher
	{
		DispatchResult dispatch(Runnable runnable, long delayMillis);
	}

	public interface DispatchHandle
	{
		boolean cancelIfNotStarted();

		DispatchState state();
	}

	public record DispatchResult(boolean accepted, DispatchHandle handle)
	{
		public DispatchResult
		{
			if (accepted && (handle == null))
			{
				throw new IllegalArgumentException("Accepted dispatch requires a handle.");
			}
		}

		public static DispatchResult accepted(DispatchHandle handle)
		{
			return new DispatchResult(true, handle);
		}

		public static DispatchResult rejected()
		{
			return new DispatchResult(false, null);
		}
	}

	private static final int MAXIMUM_AUTOMATIC_CLEANUP_ATTEMPTS = 3;
	private static final long CLEANUP_WAIT_MILLIS = 5000;
	private final Object _dispatchGate = new Object();
	private final Object _monitor = new Object();
	private final PhantomCombatBackend _backend;
	private final PhantomCombatCapabilityResolver _capabilityResolver;
	private final PhantomCombatPolicy _policy;
	private final PhantomCombatMetrics _metrics;
	private final LongSupplier _clock;
	private final Dispatcher _dispatcher;
	private final Map<Long, PhantomCombatSession> _sessions = new HashMap<>();
	private final Map<Long, String> _sessionOperationOwners = new HashMap<>();
	private final ArrayDeque<Long> _queue = new ArrayDeque<>();
	private final Set<Long> _queued = new HashSet<>();
	private ServiceState _state = ServiceState.NEW;
	private long _nextGeneration;
	private long _nextWorkerGeneration;
	private long _nextRespawnGeneration;
	private long _nextExternalGeneration;
	private WorkerClaim _workerClaim;
	private final Map<Long, RespawnOperation> _respawnOperations = new HashMap<>();
	private final Map<Long, ExternalOperation> _externalOperations = new HashMap<>();
	private int _actorLeases;
	private int _startOperations;
	private boolean _stopFailureRecorded;
	private boolean _stopRequested;
	private LearningPolicy _learning = LearningPolicy.OFF;
	private Map<Long, LearningPolicy> _pvpLearning131 = Map.of();

	public boolean learningActive(PhantomCombatRequest.LearningScope scope)
	{
		return _learning.active(scope);
	}

	/** Load once before start so an admitted action never changes policy mid-cast. */
	public void installLearning(LearningPolicy learning)
	{
		synchronized (_monitor)
		{
			if (_state == ServiceState.RUNNING || _stopRequested)
			{
				throw new IllegalStateException("Learning policy can only be installed before combat starts");
			}
			_learning = Objects.requireNonNull(learning);
		}
	}

	/** TEST-only routing of one or two fixed policies across the exact PvP cohort. */
	public void installPvpLearning131(String manifestSha, Map<Long, LearningPolicy> policies)
	{
		synchronized (_monitor)
		{
			if (_state == ServiceState.RUNNING || _stopRequested || !_pvpLearning131.isEmpty())
			{
				throw new IllegalStateException("PvP policy scope can only be installed once before combat starts");
			}
			final var pinned = Map.copyOf(policies);
			final String bootNonce = System.getProperty("phantom.learning131.nonce", "");
			if (!Boolean.getBoolean("phantom.learning.train") || !bootNonce.matches("[a-f0-9]{32}")
				|| manifestSha == null || !manifestSha.matches("[a-f0-9]{64}") || pinned.isEmpty() || pinned.size() > 18
				|| pinned.keySet().stream().anyMatch(profile -> profile <= 0) || pinned.values().stream().distinct().count() > 2
				|| pinned.values().stream().anyMatch(policy -> !policy.ownsPvpCampaign131(manifestSha, bootNonce)))
			{
				throw new IllegalArgumentException("TASK131 PvP learning requires a fixed owned campaign and participant policies");
			}
			_pvpLearning131 = pinned;
		}
	}

	private LearningPolicy pvpLearning(PhantomPvpCombatRequest request)
	{
		if (_pvpLearning131.isEmpty()) { return _learning; }
		return request.source().proactive() || request.forceUse() ? LearningPolicy.OFF
			: _pvpLearning131.getOrDefault(request.profileId(), LearningPolicy.OFF);
	}

	public PhantomCombatService(PhantomCombatBackend backend, PhantomCombatCapabilityResolver capabilityResolver, PhantomCombatPolicy policy)
	{
		this(backend, capabilityResolver, policy, new PhantomCombatMetrics(), System::nanoTime, scheduledDispatcher(ThreadPool::schedule));
	}

	public PhantomCombatService(PhantomCombatBackend backend, PhantomCombatCapabilityResolver capabilityResolver, PhantomCombatPolicy policy, PhantomCombatMetrics metrics, LongSupplier clock, Dispatcher dispatcher)
	{
		_backend = Objects.requireNonNull(backend, "backend");
		_capabilityResolver = Objects.requireNonNull(capabilityResolver, "capabilityResolver");
		_policy = Objects.requireNonNull(policy, "policy");
		_metrics = Objects.requireNonNull(metrics, "metrics");
		_clock = Objects.requireNonNull(clock, "clock");
		_dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
	}

	public static Dispatcher scheduledDispatcher(BiFunction<Runnable, Long, ScheduledFuture<?>> scheduler)
	{
		Objects.requireNonNull(scheduler, "scheduler");
		return (runnable, delayMillis) ->
		{
			final ScheduledDispatchHandle handle = new ScheduledDispatchHandle();
			final ScheduledFuture<?> future = scheduler.apply(() ->
			{
				if (!handle.start())
				{
					return;
				}
				try
				{
					runnable.run();
				}
				finally
				{
					handle.finish();
				}
			}, delayMillis);
			if (future == null)
			{
				return DispatchResult.rejected();
			}
			handle.publish(future);
			return DispatchResult.accepted(handle);
		};
	}

	public void start()
	{
		synchronized (_monitor)
		{
			if (_state != ServiceState.NEW)
			{
				throw new IllegalStateException("Combat service is not new.");
			}
			_state = ServiceState.RUNNING;
		}
	}

	public StartResult startSession(PhantomCombatRequest request)
	{
		return startSession(request, "");
	}

	public StartResult startAcquisitionSession(PhantomCombatRequest request, String operationOwner)
	{
		return startOwnedSession(request, operationOwner, "acquisition");
	}

	/** Shared bounded combat ownership seam for native content coordinators. */
	public StartResult startContentSession(PhantomCombatRequest request, String operationOwner)
	{
		return startOwnedSession(request, operationOwner, "content");
	}

	/** Recovery shares combat admission, ownership, cancellation and the pulse deadline. */
	public StartResult startContentRetreatSession(PhantomCombatRequest request, String operationOwner)
	{
		if ((operationOwner == null) || operationOwner.isBlank() || (operationOwner.length() > 128))
		{
			throw new IllegalArgumentException("Invalid content combat operation owner.");
		}
		return startSession(request, operationOwner, null, null, null, true, true);
	}

	public long pulseIntervalMillis()
	{
		return _policy.pulseIntervalMillis();
	}

	public StartResult startPvpSession(PhantomPvpCombatRequest request)
	{
		Objects.requireNonNull(request, "request");
		return startSession(request.leaseRequest(), "", request, null, null, false);
	}

	public StartResult startRaidSession(PhantomRaidCombatRequest request)
	{
		Objects.requireNonNull(request, "request");
		return startSession(request.leaseRequest(), "", null, request, null, true);
	}

	public StartResult startSiegeSession(PhantomSiegeCombatRequest request)
	{
		Objects.requireNonNull(request, "request");
		return startSession(request.leaseRequest(), "", null, null, request, false);
	}

	private StartResult startSession(PhantomCombatRequest request, String operationOwner)
	{
		return startSession(request, operationOwner, null, null, null, false);
	}

	private StartResult startOwnedSession(PhantomCombatRequest request, String operationOwner, String kind)
	{
		if ((operationOwner == null) || operationOwner.isBlank() || (operationOwner.length() > 128))
		{
			throw new IllegalArgumentException("Invalid " + kind + " combat operation owner.");
		}
		return startSession(request, operationOwner, null, null, null, "content".equals(kind));
	}

	private StartResult startSession(PhantomCombatRequest request, String operationOwner, PhantomPvpCombatRequest pvpRequest, PhantomRaidCombatRequest raidRequest, PhantomSiegeCombatRequest siegeRequest, boolean contentBasicMelee)
	{
		return startSession(request, operationOwner, pvpRequest, raidRequest, siegeRequest, contentBasicMelee, false);
	}

	private StartResult startSession(PhantomCombatRequest request, String operationOwner, PhantomPvpCombatRequest pvpRequest, PhantomRaidCombatRequest raidRequest, PhantomSiegeCombatRequest siegeRequest, boolean contentBasicMelee, boolean retreatOnly)
	{
		Objects.requireNonNull(request, "request");
		if (request.retreatWalk() != null && !retreatOnly)
		{
			throw new IllegalArgumentException("A planned retreat walk requires retreat-only combat ownership.");
		}
		_metrics.sessionRequested();
		final long now = now();
		final PhantomCombatSession reserved;
		synchronized (_monitor)
		{
			if (_state != ServiceState.RUNNING)
			{
				_metrics.sessionRejected();
				return new StartResult(StartStatus.REJECTED_STATE, null);
			}
			if (_respawnOperations.containsKey(request.profileId()) || _externalOperations.containsKey(request.profileId()))
			{
				_metrics.sessionRejected();
				return new StartResult(StartStatus.REJECTED_EXISTING, null);
			}
			final PhantomCombatSession existing = _sessions.get(request.profileId());
			if (existing != null)
			{
				final boolean sameOperation = siegeRequest != null ? (existing._siegeRequest != null) && existing._siegeRequest.sameOperation(siegeRequest) : raidRequest != null ? (existing._raidRequest != null) && existing._raidRequest.sameOperation(raidRequest) : pvpRequest != null ? (existing._pvpRequest != null) && existing._pvpRequest.sameOperation(pvpRequest) : (existing._pvpRequest == null) && (existing._raidRequest == null) && (existing._siegeRequest == null) && existing._request.sameOperation(request);
				if (!existing._result.terminal() && sameOperation && (existing._retreatOnly == retreatOnly) && operationOwner.equals(_sessionOperationOwners.getOrDefault(request.profileId(), "")))
				{
					return new StartResult(StartStatus.IDEMPOTENT, existing.snapshot());
				}
				_metrics.sessionRejected();
				return new StartResult(StartStatus.REJECTED_EXISTING, existing.snapshot());
			}
			if (_sessions.size() >= _policy.maximumSessions())
			{
				_metrics.sessionRejected();
				return new StartResult(StartStatus.REJECTED_CAPACITY, null);
			}
			reserved = siegeRequest != null ? new PhantomCombatSession(siegeRequest, ++_nextGeneration, now, _policy.maximumThreatEntries()) : raidRequest != null ? new PhantomCombatSession(raidRequest, ++_nextGeneration, now, _policy.maximumThreatEntries()) : pvpRequest != null ? new PhantomCombatSession(pvpRequest, ++_nextGeneration, now, _policy.maximumThreatEntries()) : new PhantomCombatSession(request, ++_nextGeneration, now, _policy.maximumThreatEntries());
			_sessions.put(request.profileId(), reserved);
			if (operationOwner.isEmpty())
			{
				_sessionOperationOwners.remove(request.profileId());
			}
			else
			{
				_sessionOperationOwners.put(request.profileId(), operationOwner);
			}
			_startOperations++;
		}

		PhantomCombatActorLease lease = null;
		PhantomCombatLoadout resolvedLoadout = null;
		StockAuditAuthority stockAudit = null;
		StartStatus failure = null;
		try
		{
			if (request.planOwnershipToken().isCancelled())
			{
				failure = StartStatus.CANCELLED;
			}
			else
			{
				lease = _backend.tryAcquireActor(request.profileId());
				if (lease == null)
				{
					_metrics.leaseRejected();
					failure = StartStatus.REJECTED_ACTOR;
				}
				else
				{
					_metrics.leaseAcquired();
					final ActorSnapshot actor = lease.actorSnapshot();
					final boolean playerCombat = (pvpRequest != null) || ((siegeRequest != null) && (siegeRequest.targetKind() == org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeModel.TargetKind.PLAYER));
					if (pvpRequest != null)
					{
						stockAudit = pvpLearning(pvpRequest).bindStockPvpAudit131(pvpRequest, actor.objectId());
					}
					else if (raidRequest == null && siegeRequest == null && !retreatOnly)
					{
						stockAudit = _learning.bindStockPveAudit131(request, actor.objectId());
					}
					Optional<PhantomCombatLoadout> loadout;
					if (pvpRequest != null && stockAudit != null)
					{
						synchronized (stockAudit.episodeFence())
						{
							final int opponentId = request.targetObjectId();
							final int tacticalId = lease.pvpTacticalTargetObjectId(opponentId, _policy.maximumAcquisitionDistance());
							loadout = stockAudit.current().getAsBoolean() ? _capabilityResolver.resolveStockPvp(actor, request.mode(), lease,
								opponentId, tacticalId, false, _policy.maximumSelectedSkills()).map(PhantomCombatCapabilityResolver.SkillSelection::loadout)
								: Optional.empty();
						}
					}
					else if (playerCombat)
					{
						loadout = _capabilityResolver.resolvePvp(actor, request.mode(), lease, _policy.maximumSelectedSkills());
					}
					else if (raidRequest != null || siegeRequest != null || retreatOnly || stockAudit != null)
					{
						loadout = _capabilityResolver.resolve(actor, request.mode(), lease, _policy.maximumSelectedSkills());
					}
					else
					{
						loadout = _capabilityResolver.resolveOrdinaryPve(actor, request.mode(), lease, _policy.maximumSelectedSkills());
					}
					if (loadout.isEmpty() && contentBasicMelee && (request.mode() == PhantomCombatMode.MELEE_PHYSICAL))
					{
						loadout = Optional.of(new PhantomCombatLoadout(request.mode(), request.mode().capabilityKey(), 1, List.of(), true));
					}
					if (loadout.isEmpty())
					{
						failure = StartStatus.UNSUPPORTED_LOADOUT;
					}
					else
					{
						final boolean validTarget;
						if (siegeRequest != null)
						{
							final SiegeTargetSnapshot target = lease.siegeTargetSnapshot(request.targetObjectId(), siegeRequest);
							validTarget = (target != null) && target.validFor(actor, siegeRequest, _policy.maximumAcquisitionDistance());
						}
						else if (raidRequest != null)
						{
							final RaidTargetSnapshot target = lease.raidTargetSnapshot(request.targetObjectId());
							final int actorLevel = lease.raidActorLevel();
							validTarget = (actorLevel > 0) && (target != null) && (actorLevel <= target.maximumActorLevel(raidRequest)) && target.validFor(actor, raidRequest, _policy.maximumAcquisitionDistance());
						}
						else if (pvpRequest != null)
						{
							final PvpTargetSnapshot target = lease.pvpTargetSnapshot(request.targetObjectId());
							validTarget = (target != null) && target.validFor(actor, _policy.maximumAcquisitionDistance()) && (pvpRequest.forceUse() || target.autoAttackable());
						}
						else
						{
							final TargetSnapshot target = lease.targetSnapshot(request.targetObjectId());
							validTarget = (target != null) && target.validFor(actor, _policy.maximumAcquisitionDistance());
						}
						_metrics.target(validTarget);
						failure = validTarget ? pvpRequest != null && !lease.hasPvpShotReserve(request.mode(), 3) ? StartStatus.SUPPLY_REQUIRED : null : StartStatus.REJECTED_TARGET;
						resolvedLoadout = validTarget ? loadout.orElseThrow() : null;
					}
				}
			}
		}
		catch (Throwable throwable)
		{
			failure = StartStatus.BACKEND_FAILURE;
		}

		if (failure != null)
		{
			synchronized (_monitor)
			{
				_sessions.remove(request.profileId(), reserved);
				_sessionOperationOwners.remove(request.profileId());
			}
			try
			{
				closeUnowned(lease);
			}
			finally
			{
				finishStartOperation(reserved);
			}
			_metrics.sessionRejected();
			return new StartResult(failure, null);
		}

		boolean published = false;
		synchronized (_monitor)
		{
			if ((_state == ServiceState.RUNNING) && (_sessions.get(request.profileId()) == reserved) && !reserved._result.terminal() && !request.planOwnershipToken().isCancelled())
			{
				reserved._actorLease = lease;
				reserved._stockAudit = stockAudit;
				reserved._loadout = resolvedLoadout;
				reserved._contentBasicMelee = contentBasicMelee;
				reserved._retreatOnly = retreatOnly;
				reserved._retreatStartedNanos = now;
				reserved._phase = retreatOnly ? PhantomCombatPhase.RETREATING : PhantomCombatPhase.ENGAGING;
				final long evictions = reserved._threatTable.evictions();
				reserved._threatTable.observe(request.targetObjectId(), PhantomCombatThreatTable.EXPLICIT_TARGET_BASE_THREAT, now, true);
				_metrics.threatObserved(reserved._threatTable.evictions() - evictions);
				_actorLeases++;
				reserved._metricsCounted = true;
				_metrics.sessionAccepted();
				enqueue(reserved);
				published = true;
			}
			else
			{
				_sessions.remove(request.profileId(), reserved);
				_sessionOperationOwners.remove(request.profileId());
			}
		}
		if (!published)
		{
			reserved._actorLease = null;
			try
			{
				closeUnowned(lease);
			}
			finally
			{
				finishStartOperation(reserved);
			}
			_metrics.sessionRejected();
			return new StartResult(StartStatus.CANCELLED, null);
		}
		finishStartOperation(reserved);
		ensureWorker();
		return new StartResult(StartStatus.ACCEPTED, reserved.snapshot());
	}

	public Optional<PhantomCombatSessionSnapshot> find(long profileId)
	{
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			return session == null ? Optional.empty() : Optional.of(session.snapshot());
		}
	}

	public boolean matchesAcquisitionSession(long profileId, int targetObjectId, String operationOwner)
	{
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			return (session != null) && (session._request.targetObjectId() == targetObjectId) && Objects.equals(_sessionOperationOwners.get(profileId), operationOwner);
		}
	}

	public boolean matchesContentSession(long profileId, int targetObjectId, String operationOwner)
	{
		return matchesAcquisitionSession(profileId, targetObjectId, operationOwner);
	}

	public boolean matchesPvpSession(long profileId, int targetObjectId, String authorityHash)
	{
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			return (session != null) && (session._pvpRequest != null) && (session._pvpRequest.targetObjectId() == targetObjectId) && session._pvpRequest.authorityHash().equals(authorityHash);
		}
	}

	public boolean matchesSiegeSession(long profileId, int targetObjectId, int castleId, String authorityHash)
	{
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			return (session != null) && (session._siegeRequest != null) && (session._siegeRequest.targetObjectId() == targetObjectId) && (session._siegeRequest.castleId() == castleId) && session._siegeRequest.authorityHash().equals(authorityHash);
		}
	}

	/**
	 * Bounded Player observation through the same actor lease owner. Exact targets
	 * come only from an upstream causal owner; the selected target is context, not
	 * an aggression candidate by itself.
	 */
	public boolean matchesRaidSession(long profileId, long generation, int targetObjectId, int targetNpcId, int targetInstanceId, String attemptAuthorityHash)
	{
		synchronized (_monitor)
		{
			return exactRaidSession(profileId, generation, targetObjectId, targetNpcId, targetInstanceId, attemptAuthorityHash) != null;
		}
	}

	private PhantomCombatSession exactRaidSession(long profileId, long generation, int targetObjectId, int targetNpcId, int targetInstanceId, String attemptAuthorityHash)
	{
		final PhantomCombatSession session = _sessions.get(profileId);
		return session != null && session._raidRequest != null && session._generation == generation
			&& session._raidRequest.targetObjectId() == targetObjectId && session._raidRequest.targetNpcId() == targetNpcId
			&& session._raidRequest.targetInstanceId() == targetInstanceId && session._raidRequest.attemptAuthorityHash().equals(attemptAuthorityHash)
			? session : null;
	}

	/** Retire this exact raid owner on its own worker after accepted native work settles. */
	public boolean requestRaidSessionRelease(long profileId, long generation, int targetObjectId, int targetNpcId, int targetInstanceId, String attemptAuthorityHash)
	{
		synchronized (_monitor)
		{
			final var session = exactRaidSession(profileId, generation, targetObjectId, targetNpcId, targetInstanceId, attemptAuthorityHash);
			if (session == null) { return false; }
			session._raidReleaseRequested = true;
			return true;
		}
	}

	public Optional<PhantomCombatSessionSnapshot> consumeRaidTerminal(long profileId, long generation, int targetObjectId, int targetNpcId, int targetInstanceId, String attemptAuthorityHash)
	{
		synchronized (_monitor)
		{
			return exactRaidSession(profileId, generation, targetObjectId, targetNpcId, targetInstanceId, attemptAuthorityHash) == null
				? Optional.empty() : consumeTerminal(profileId);
		}
	}

	public boolean matchesOwnedSession(long profileId, long generation, int targetObjectId, PhantomCancellationToken ownershipToken)
	{
		Objects.requireNonNull(ownershipToken, "ownershipToken");
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			return (session != null) && (session._pvpRequest == null) && (session._raidRequest == null) && (session._siegeRequest == null) && (session._generation == generation) && (session._request.targetObjectId() == targetObjectId) && (session._request.planOwnershipToken() == ownershipToken);
		}
	}

	/** Read only the exact admitted PvP session through its existing lease; generic observations remain exclusive. */
	public Optional<PvpObservation> observeOwnedPvp(long profileId, int targetObjectId, String authorityHash, int attackerLimit, int localRiskPlayerLimit)
	{
		if ((profileId <= 0) || (targetObjectId <= 0) || (authorityHash == null) || (attackerLimit < 1) || (attackerLimit > 32) || (localRiskPlayerLimit < 1) || (localRiskPlayerLimit > 32)) { return Optional.empty(); }
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			if ((_state != ServiceState.RUNNING) || (session == null) || (session._pvpRequest == null) || session._result.terminal() || (session._actorLease == null) || (session._pvpRequest.targetObjectId() != targetObjectId) || !session._pvpRequest.authorityHash().equals(authorityHash)) { return Optional.empty(); }
			try
			{
				final PhantomCombatActorLease lease = session._actorLease;
				final ActorSnapshot actor = lease.actorSnapshot();
				final PvpTargetSnapshot target = lease.pvpTargetSnapshot(targetObjectId);
				if ((actor == null) || actor.dead() || actor.alikeDead() || (target == null)) { return Optional.empty(); }
				final PvpConsequenceSnapshot consequences = lease.pvpConsequences(targetObjectId);
				if (consequences == null) { return Optional.empty(); }
				final var servitor = lease.pvpLinkedServitorSnapshot(targetObjectId);
				final boolean actual = lease.observedPlayerAttackers(actor.objectId(), attackerLimit).stream().anyMatch(value -> value.targetObjectId() == targetObjectId);
				final boolean selected = (actor.currentTargetObjectId() == targetObjectId) || ((servitor != null) && (actor.currentTargetObjectId() == servitor.objectId()));
				final var observed = new PvpObservedTarget(target, consequences, lease.pvpLocalSupport(targetObjectId, localRiskPlayerLimit), servitor, target.validFor(actor, _policy.maximumAcquisitionDistance()), actual, selected, lease.declaredWarEnemies(10).contains(targetObjectId));
				return Optional.of(new PvpObservation(actor, lease.pvpLevel(), List.of(session._pvpRequest.mode()), List.of(observed)));
			}
			catch (RuntimeException failure) { return Optional.empty(); }
		}
	}

	public Optional<PvpObservation> observePvp(long profileId, List<Integer> exactTargetObjectIds, int attackerLimit, int localRiskPlayerLimit)
	{
		if ((profileId <= 0) || (attackerLimit < 1) || (attackerLimit > 32) || (localRiskPlayerLimit < 1) || (localRiskPlayerLimit > 32) || (exactTargetObjectIds == null) || (exactTargetObjectIds.size() > 10) || exactTargetObjectIds.stream().anyMatch(id -> id == null || id <= 0) || !exactTargetObjectIds.equals(exactTargetObjectIds.stream().distinct().sorted().toList()))
		{
			return Optional.empty();
		}
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			if ((_state != ServiceState.RUNNING) || ((session != null) && (!session._result.terminal() || (session._cleanupState != CleanupState.COMPLETE))) || _respawnOperations.containsKey(profileId) || _externalOperations.containsKey(profileId))
			{
				return Optional.empty();
			}
			_startOperations++;
		}
		PhantomCombatActorLease lease = null;
		boolean countedLease = false;
		try
		{
			lease = _backend.tryAcquireActor(profileId);
			if (lease == null)
			{
				_metrics.leaseRejected();
				return Optional.empty();
			}
			_metrics.leaseAcquired();
			synchronized (_monitor)
			{
				_actorLeases++;
			}
			countedLease = true;
			final ActorSnapshot actor = lease.actorSnapshot();
			if ((actor == null) || actor.dead() || actor.alikeDead())
			{
				return Optional.empty();
			}
			final List<PhantomCombatMode> modes = new ArrayList<>();
			final var nativeClass = org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.getPlayerClass(actor.classId());
			final List<PhantomCombatMode> preferredModes = nativeClass != null && nativeClass.isMage() ? List.of(PhantomCombatMode.RANGED_MAGIC, PhantomCombatMode.RANGED_PHYSICAL, PhantomCombatMode.MELEE_PHYSICAL) : List.of(PhantomCombatMode.RANGED_PHYSICAL, PhantomCombatMode.MELEE_PHYSICAL, PhantomCombatMode.RANGED_MAGIC);
			for (PhantomCombatMode mode : preferredModes)
			{
				if (_capabilityResolver.resolvePvp(actor, mode, lease, _policy.maximumSelectedSkills()).isPresent())
				{
					modes.add(mode);
				}
			}
			final Set<Integer> attackers = new HashSet<>();
			for (ThreatObservation observation : lease.observedPlayerAttackers(actor.objectId(), attackerLimit))
			{
				attackers.add(observation.targetObjectId());
			}
			final Set<Integer> wars = new HashSet<>(lease.declaredWarEnemies(10));
			// Actual attackers retain the finite observation budget before optional remembered inputs.
			final Set<Integer> identities = new java.util.LinkedHashSet<>(attackers.stream().sorted().toList());
			if (actor.currentTargetObjectId() > 0)
			{
				identities.add(actor.currentTargetObjectId());
			}
			identities.addAll(exactTargetObjectIds);
			identities.addAll(wars.stream().sorted().toList());
			final TreeMap<Integer, PvpObservedTarget> observed = new TreeMap<>();
			for (int targetObjectId : identities.stream().limit(32).toList())
			{
				final PvpTargetSnapshot target = lease.pvpTargetSnapshot(targetObjectId);
				final PvpConsequenceSnapshot consequences = target == null ? null : lease.pvpConsequences(targetObjectId);
				if ((target != null) && (consequences != null))
				{
					final PvpLocalSupportSnapshot localSupport = lease.pvpLocalSupport(targetObjectId, localRiskPlayerLimit);
					final PvpLinkedServitorSnapshot linkedServitor = lease.pvpLinkedServitorSnapshot(targetObjectId);
					final boolean selectedOwnerOrServitor = (actor.currentTargetObjectId() == targetObjectId) || ((linkedServitor != null) && (actor.currentTargetObjectId() == linkedServitor.objectId()));
					observed.put(targetObjectId, new PvpObservedTarget(target, consequences, localSupport, linkedServitor, target.validFor(actor, _policy.maximumAcquisitionDistance()), attackers.contains(targetObjectId), selectedOwnerOrServitor, wars.contains(targetObjectId)));
				}
			}
			return Optional.of(new PvpObservation(actor, lease.pvpLevel(), modes, List.copyOf(observed.values())));
		}
		catch (RuntimeException e)
		{
			return Optional.empty();
		}
		finally
		{
			if (lease != null)
			{
				try
				{
					lease.close();
				}
				finally
				{
					if (countedLease)
					{
						synchronized (_monitor)
						{
							_actorLeases--;
						}
						_metrics.leaseReleased();
					}
				}
			}
			finishStartOperation();
		}
	}

	/** Read-only native legality before a party yields its own route to an offensive intent. */
	public Optional<TargetSnapshot> observeNormalTarget(long profileId, int targetObjectId)
	{
		return observeNormalTarget(profileId, targetObjectId, false);
	}

	/** Same short native observation boundary, using an actually observed PvE pursuer. */
	public Optional<TargetSnapshot> observeNativePursuer(long profileId)
	{
		return observeNormalTarget(profileId, 0, true);
	}

	private Optional<TargetSnapshot> observeNormalTarget(long profileId, int targetObjectId, boolean selectPursuer)
	{
		if ((profileId <= 0) || (!selectPursuer && targetObjectId <= 0))
		{
			return Optional.empty();
		}
		synchronized (_monitor)
		{
			if (_state != ServiceState.RUNNING)
			{
				return Optional.empty();
			}
			_startOperations++;
		}
		PhantomCombatActorLease lease = null;
		boolean counted = false;
		try
		{
			lease = _backend.tryAcquireActor(profileId);
			if (lease == null)
			{
				return Optional.empty();
			}
			synchronized (_monitor)
			{
				_actorLeases++;
			}
			counted = true;
			_metrics.leaseAcquired();
			final ActorSnapshot actor = lease.actorSnapshot();
			final int selected = selectPursuer ? boundedAttackers(lease.observedAttackers(_policy.maximumObservedAttackers())).stream().mapToInt(ThreatObservation::targetObjectId).findFirst().orElse(0) : targetObjectId;
			final TargetSnapshot target = selected > 0 ? lease.targetSnapshot(selected) : null;
			return (actor != null) && !actor.dead() && !actor.alikeDead() && (target != null) && target.validFor(actor, _policy.maximumAcquisitionDistance()) ? Optional.of(target) : Optional.empty();
		}
		catch (RuntimeException exception)
		{
			return Optional.empty();
		}
		finally
		{
			try
			{
				if (lease != null)
				{
					lease.close();
				}
			}
			finally
			{
				if (counted)
				{
					synchronized (_monitor)
					{
						_actorLeases--;
					}
					_metrics.leaseReleased();
				}
				finishStartOperation();
			}
		}
	}

	public boolean hasClaim(long profileId)
	{
		synchronized (_monitor)
		{
			return _sessions.containsKey(profileId) || _respawnOperations.containsKey(profileId) || _externalOperations.containsKey(profileId);
		}
	}

	public Optional<PhantomCombatSessionSnapshot> consumeTerminal(long profileId)
	{
		return consumeTerminal(profileId, 0, 0, null);
	}

	public Optional<PhantomCombatSessionSnapshot> consumePvpTerminal(long profileId, int targetObjectId, String authorityHash)
	{
		synchronized (_monitor)
		{
			return matchesPvpSession(profileId, targetObjectId, authorityHash) ? consumeTerminal(profileId) : Optional.empty();
		}
	}

	public Optional<PhantomCombatSessionSnapshot> consumeContentTerminal(long profileId, long generation, int targetObjectId, String operationOwner)
	{
		if (generation <= 0 || targetObjectId <= 0 || operationOwner == null || operationOwner.isBlank()) { return Optional.empty(); }
		return consumeTerminal(profileId, generation, targetObjectId, operationOwner);
	}

	private Optional<PhantomCombatSessionSnapshot> consumeTerminal(long profileId, long generation, int targetObjectId, String operationOwner)
	{
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			if ((session == null) || generation > 0 && (session._generation != generation || session._request.targetObjectId() != targetObjectId || !Objects.equals(_sessionOperationOwners.get(profileId), operationOwner)) || !session._result.terminal() || (session._cleanupState != CleanupState.COMPLETE) || session._startInProgress)
			{
				return Optional.empty();
			}
			if (pendingPartySupport(session, now()) != null)
			{
				return Optional.empty();
			}
			_sessions.remove(profileId);
			_sessionOperationOwners.remove(profileId);
			removeSessionMetricLocked(session);
			return Optional.of(session.snapshot());
		}
	}

	public CancelStatus cancel(long profileId)
	{
		return cancel(profileId, 0, 0, null);
	}

	/** Let the current native action settle before another party action can own this actor. */
	public boolean requestPartySupportYield(long profileId, long generation, int targetObjectId, String operationOwner,
		ExternalActionRequest support)
	{
		if (operationOwner == null || !operationOwner.startsWith("party.tactic.") || support == null
			|| support.kind() != ExternalActionKind.PARTY_SUPPORT || support.profileId() != profileId || support.deadlineLogicalNanos() <= now())
		{
			return false;
		}
		synchronized (_monitor)
		{
			final PhantomCombatSession session = _sessions.get(profileId);
			if (_state != ServiceState.RUNNING || session == null || session._result.terminal() || session._request.retreatWalk() != null
				|| session._generation != generation || session._request.targetObjectId() != targetObjectId
				|| !operationOwner.equals(_sessionOperationOwners.get(profileId)))
			{
				return false;
			}
			session._partySupportYield = support;
			return true;
		}
	}

	public boolean partySupportHandoffReady(long generation, int targetObjectId, ExternalActionRequest support)
	{
		synchronized (_monitor)
		{
			return _state == ServiceState.RUNNING && matchesPartySupportHandoff(generation, targetObjectId, support);
		}
	}

	public record PartySupportHandoff(long generation, int targetObjectId)
	{
	}

	/** Only a live reactive Party defense may give its actor to the Party support owner. */
	public Optional<PartySupportHandoff> requestPartyDefenseSupportYield(ExternalActionRequest support)
	{
		if (support == null || support.kind() != ExternalActionKind.PARTY_SUPPORT || !support.operationKey().startsWith("party.tactic.")
			|| support.deadlineLogicalNanos() <= now() || support.ownershipToken().isCancelled())
		{
			return Optional.empty();
		}
		synchronized (_monitor)
		{
			final var session = _sessions.get(support.profileId());
			if (_state != ServiceState.RUNNING || session == null || session._result.terminal() || session._pvpRequest == null
				|| session._pvpRequest.source() != Source.PARTY_DEFENSE || session._pvpRequest.forceUse() || pendingPartySupport(session, now()) != null)
			{
				return Optional.empty();
			}
			session._partySupportYield = support;
			return Optional.of(new PartySupportHandoff(session._generation, session._request.targetObjectId()));
		}
	}

	public boolean partyDefenseYieldedToSupport(long profileId, int targetObjectId, String authorityHash)
	{
		synchronized (_monitor)
		{
			final var session = _sessions.get(profileId);
			return session != null && session._pvpRequest != null && session._result == PhantomCombatResult.YIELDED_TO_PARTY_SUPPORT
				&& session._pvpRequest.targetObjectId() == targetObjectId && session._pvpRequest.authorityHash().equals(authorityHash);
		}
	}

	public void abandonPartySupportHandoff(long generation, int targetObjectId, ExternalActionRequest support)
	{
		synchronized (_monitor)
		{
			final var session = _sessions.get(support.profileId());
			if (session != null && session._generation == generation && session._request.targetObjectId() == targetObjectId
				&& session._partySupportYield == support)
			{
				session._partySupportYield = null;
			}
		}
	}

	private boolean matchesPartySupportHandoff(long generation, int targetObjectId, ExternalActionRequest support)
	{
		final var session = _sessions.get(support.profileId());
		return session != null && session._generation == generation && session._request.targetObjectId() == targetObjectId
			&& session._result.terminal() && session._cleanupState == CleanupState.COMPLETE && pendingPartySupport(session, now()) == support;
	}

	private static ExternalActionRequest pendingPartySupport(PhantomCombatSession session, long now)
	{
		final var pending = session._partySupportYield;
		return pending != null && now < pending.deadlineLogicalNanos() ? pending : null;
	}

	public CancelStatus cancelContentSession(long profileId, long generation, int targetObjectId, String operationOwner)
	{
		if (generation <= 0 || targetObjectId <= 0 || operationOwner == null || operationOwner.isBlank()) { return CancelStatus.NOT_FOUND; }
		return cancel(profileId, generation, targetObjectId, operationOwner);
	}

	private CancelStatus cancel(long profileId, long generation, int targetObjectId, String operationOwner)
	{
		final PhantomCombatSession session;
		synchronized (_monitor)
		{
			if ((_state != ServiceState.RUNNING) && (_state != ServiceState.FAILED))
			{
				return CancelStatus.NOT_RUNNING;
			}
			session = _sessions.get(profileId);
			if (session == null || generation > 0 && (session._generation != generation || session._request.targetObjectId() != targetObjectId || !Objects.equals(_sessionOperationOwners.get(profileId), operationOwner)))
			{
				return CancelStatus.NOT_FOUND;
			}
			if (session._result.terminal())
			{
				if (session._cleanupState == CleanupState.COMPLETE)
				{
					return CancelStatus.ALREADY_TERMINAL;
				}
			}
			else
			{
				terminalLocked(session, PhantomCombatResult.CANCELLED);
			}
		}
		attemptCleanup(session, false);
		return awaitCleanup(session);
	}

	public RespawnOutcome respawnTown(PhantomRespawnRequest request)
	{
		Objects.requireNonNull(request, "request");
		_metrics.respawnRequested();
		final RespawnOperation operation;
		synchronized (_monitor)
		{
			if ((_state != ServiceState.RUNNING) || request.planOwnershipToken().isCancelled())
			{
				_metrics.respawnRejected();
				return request.planOwnershipToken().isCancelled() ? RespawnOutcome.CANCELLED : RespawnOutcome.REJECTED;
			}
			final PhantomCombatSession session = _sessions.get(request.profileId());
			if ((session != null) && (!session._result.terminal() || (session._cleanupState != CleanupState.COMPLETE)))
			{
				_metrics.respawnRejected();
				return RespawnOutcome.RETRY;
			}
			if (_respawnOperations.containsKey(request.profileId()) || _externalOperations.containsKey(request.profileId()))
			{
				_metrics.respawnRejected();
				return RespawnOutcome.RETRY;
			}
			operation = new RespawnOperation(request.profileId(), ++_nextRespawnGeneration, request.planOwnershipToken());
			_respawnOperations.put(request.profileId(), operation);
			_startOperations++;
		}
		PhantomCombatActorLease lease = null;
		boolean countedLease = false;
		try
		{
			lease = _backend.tryAcquireActor(request.profileId());
			if (lease == null)
			{
				_metrics.leaseRejected();
				_metrics.respawnRejected();
				return RespawnOutcome.RETRY;
			}
			_metrics.leaseAcquired();
			synchronized (_monitor)
			{
				_actorLeases++;
			}
			countedLease = true;
			synchronized (_monitor)
			{
				operation._actorAcquired = true;
				final PhantomCombatSession session = _sessions.get(request.profileId());
				if ((_respawnOperations.get(request.profileId()) != operation) || !operation.matches(request) || operation.cancelled() || ((_state != ServiceState.RUNNING) && !((_state == ServiceState.STOPPING) && _stopRequested)) || ((session != null) && (!session._result.terminal() || (session._cleanupState != CleanupState.COMPLETE))))
				{
					_metrics.respawnRejected();
					return operation.cancelled() ? RespawnOutcome.CANCELLED : RespawnOutcome.RETRY;
				}
				operation._sideEffectStarted = true;
			}
			_metrics.respawnAccepted();
			final RespawnOutcome outcome = lease.respawnTown();
			if (outcome == RespawnOutcome.COMPLETED)
			{
				_metrics.respawnCompleted();
			}
			else
			{
				_metrics.respawnRejected();
			}
			return outcome;
		}
		catch (Throwable throwable)
		{
			_metrics.respawnRejected();
			return RespawnOutcome.REJECTED;
		}
		finally
		{
			if (lease != null)
			{
				try
				{
					lease.close();
				}
				finally
				{
					if (countedLease)
					{
						synchronized (_monitor)
						{
							_actorLeases--;
						}
						_metrics.leaseReleased();
					}
				}
			}
			synchronized (_monitor)
			{
				_respawnOperations.remove(request.profileId(), operation);
			}
			finishStartOperation();
		}
	}

	public ExternalActionResult acquireExternalAction(ExternalActionRequest request)
	{
		return acquireExternalAction(request, 0, 0);
	}

	public ExternalActionResult acquirePartySupportHandoff(long generation, int targetObjectId, ExternalActionRequest request)
	{
		if (generation <= 0 || targetObjectId <= 0 || request.kind() != ExternalActionKind.PARTY_SUPPORT)
		{
			return new ExternalActionResult(ExternalActionStatus.REJECTED_EXISTING, null);
		}
		return acquireExternalAction(request, generation, targetObjectId);
	}

	private ExternalActionResult acquireExternalAction(ExternalActionRequest request, long supportGeneration, int oldTargetObjectId)
	{
		Objects.requireNonNull(request, "request");
		_metrics.externalRequested();
		final ExternalOperation operation;
		synchronized (_monitor)
		{
			if (_state != ServiceState.RUNNING)
			{
				_metrics.externalRejected();
				return new ExternalActionResult(ExternalActionStatus.REJECTED_STATE, null);
			}
			if (now() >= request.deadlineLogicalNanos() || request.ownershipToken().isCancelled())
			{
				_metrics.externalRejected();
				return new ExternalActionResult(ExternalActionStatus.CANCELLED, null);
			}
			final PhantomCombatSession session = _sessions.get(request.profileId());
			final var pendingSupport = session == null ? null : pendingPartySupport(session, now());
			final boolean reserved = supportGeneration > 0 ? !matchesPartySupportHandoff(supportGeneration, oldTargetObjectId, request) : pendingSupport != null;
			if (session != null && (!session._result.terminal() || session._cleanupState != CleanupState.COMPLETE) || reserved
				|| _respawnOperations.containsKey(request.profileId()) || _externalOperations.containsKey(request.profileId()))
			{
				_metrics.externalRejected();
				return new ExternalActionResult(ExternalActionStatus.REJECTED_EXISTING, null);
			}
			operation = new ExternalOperation(request, ++_nextExternalGeneration);
			_externalOperations.put(request.profileId(), operation);
			_startOperations++;
		}

		PhantomCombatActorLease actorLease = null;
		ExternalActionStatus failure = null;
		try
		{
			actorLease = _backend.tryAcquireActor(request.profileId());
			if (actorLease == null)
			{
				_metrics.leaseRejected();
				failure = ExternalActionStatus.REJECTED_ACTOR;
			}
			else
			{
				_metrics.leaseAcquired();
			}
		}
		catch (Throwable throwable)
		{
			failure = ExternalActionStatus.BACKEND_FAILURE;
		}

		if (failure != null)
		{
			synchronized (_monitor)
			{
				_externalOperations.remove(request.profileId(), operation);
			}
			closeUnowned(actorLease);
			finishStartOperation();
			_metrics.externalRejected();
			return new ExternalActionResult(failure, null);
		}

		final ExternalActionLease publishedLease;
		synchronized (_monitor)
		{
			if (_state == ServiceState.RUNNING && _externalOperations.get(request.profileId()) == operation
				&& now() < request.deadlineLogicalNanos() && !request.ownershipToken().isCancelled()
				&& (supportGeneration == 0 || matchesPartySupportHandoff(supportGeneration, oldTargetObjectId, request)))
			{
				final var previous = supportGeneration > 0 ? _sessions.get(request.profileId()) : null;
				final boolean partyDefenseSupport = previous != null && previous._result == PhantomCombatResult.YIELDED_TO_PARTY_SUPPORT;
				publishedLease = new ExternalActionLease(this, operation, actorLease, partyDefenseSupport);
				operation._lease = publishedLease;
				if (supportGeneration > 0)
				{
					_sessions.get(request.profileId())._partySupportYield = null;
				}
				_actorLeases++;
				_metrics.externalAcquired();
			}
			else
			{
				_externalOperations.remove(request.profileId(), operation);
				publishedLease = null;
			}
		}
		if (publishedLease == null)
		{
			closeUnowned(actorLease);
			finishStartOperation();
			_metrics.externalRejected();
			return new ExternalActionResult(ExternalActionStatus.CANCELLED, null);
		}
		finishStartOperation();
		return new ExternalActionResult(ExternalActionStatus.ACQUIRED, publishedLease);
	}

	public boolean cancelExternalAction(long profileId, String operationKey)
	{
		final ExternalActionLease lease;
		synchronized (_monitor)
		{
			final ExternalOperation operation = _externalOperations.get(profileId);
			if ((operation == null) || !operation._request.operationKey().equals(operationKey))
			{
				return false;
			}
			lease = operation._lease;
		}
		if (lease == null)
		{
			return false;
		}
		lease.close();
		return true;
	}

	public void beginStop()
	{
		final List<PhantomCombatSession> cleanups = new ArrayList<>();
		final List<ExternalActionLease> externalLeases = new ArrayList<>();
		synchronized (_dispatchGate)
		{
			synchronized (_monitor)
			{
				if (_state == ServiceState.STOPPED)
				{
					return;
				}
				_stopRequested = true;
				if (_state != ServiceState.FAILED)
				{
					_state = ServiceState.STOPPING;
				}
				final WorkerClaim claim = _workerClaim;
				if ((claim != null) && !claim._running && (claim._handle != null) && claim._handle.cancelIfNotStarted())
				{
					releaseWorkerClaimLocked(claim);
				}
				_queue.clear();
				_queued.clear();
				for (PhantomCombatSession session : _sessions.values())
				{
					if (!session._result.terminal())
					{
						terminalLocked(session, PhantomCombatResult.CANCELLED);
					}
					if ((session._cleanupState == CleanupState.PENDING) || (session._cleanupState == CleanupState.FAILED_RETRYABLE))
					{
						cleanups.add(session);
					}
				}
				for (ExternalOperation operation : _externalOperations.values())
				{
					if (operation._lease != null)
					{
						externalLeases.add(operation._lease);
					}
				}
				removeCompletedStopSessionsLocked();
			}
		}
		cleanups.forEach(session -> attemptCleanup(session, false));
		externalLeases.forEach(ExternalActionLease::close);
	}

	public boolean finishStop()
	{
		synchronized (_monitor)
		{
			if (_state == ServiceState.STOPPED)
			{
				return true;
			}
			removeCompletedStopSessionsLocked();
			if (!_stopRequested || (_workerClaim != null) || (_actorLeases != 0) || (_startOperations != 0) || !_respawnOperations.isEmpty() || !_externalOperations.isEmpty() || !_sessions.isEmpty() || !_queue.isEmpty())
			{
				if (_stopRequested && !_stopFailureRecorded)
				{
					_stopFailureRecorded = true;
					_metrics.stopFailure();
				}
				return false;
			}
			if (!_learning.stop() || _pvpLearning131.values().stream().distinct().filter(policy -> policy != _learning).anyMatch(policy -> !policy.stop()))
			{
				return false;
			}
			_pvpLearning131 = Map.of();
			_state = ServiceState.STOPPED;
			return true;
		}
	}

	public boolean retryFailedCleanup()
	{
		final List<PhantomCombatSession> retries;
		synchronized (_monitor)
		{
			retries = _sessions.values().stream().filter(session -> session._cleanupState == CleanupState.FAILED_RETRYABLE).toList();
		}
		retries.forEach(session -> attemptCleanup(session, true));
		synchronized (_monitor)
		{
			removeCompletedStopSessionsLocked();
			return retries.stream().allMatch(session -> session._cleanupState == CleanupState.COMPLETE);
		}
	}

	public ServiceSnapshot snapshot()
	{
		synchronized (_monitor)
		{
			int active = 0;
			int terminal = 0;
			for (PhantomCombatSession session : _sessions.values())
			{
				if (session._result.terminal())
				{
					terminal++;
				}
				else
				{
					active++;
				}
			}
			return new ServiceSnapshot(_state, active, terminal, _queue.size(), _workerClaim == null ? 0 : 1, _actorLeases, _externalOperations.size(), _policy.maximumSessions());
		}
	}

	public PhantomCombatMetrics.Snapshot metrics()
	{
		return _metrics.snapshot();
	}

	private void ensureWorker()
	{
		WorkerClaim claim = null;
		boolean rejected = false;
		synchronized (_dispatchGate)
		{
			synchronized (_monitor)
			{
				if ((_state != ServiceState.RUNNING) || (_workerClaim != null) || _queue.isEmpty())
				{
					return;
				}
				claim = new WorkerClaim(++_nextWorkerGeneration);
				_workerClaim = claim;
			}
			DispatchResult result = null;
			try
			{
				final WorkerClaim exactClaim = claim;
				result = _dispatcher.dispatch(() -> pulse(exactClaim), _policy.pulseIntervalMillis());
			}
			catch (Throwable throwable)
			{
				result = null;
			}
			synchronized (_monitor)
			{
				if ((result != null) && result.accepted())
				{
					if (_workerClaim == claim)
					{
						claim._handle = result.handle();
					}
					_metrics.workerDispatched();
				}
				else
				{
					releaseWorkerClaimLocked(claim);
					rejected = true;
					_metrics.dispatchFailed();
				}
			}
		}
		if (rejected)
		{
			failAllActive();
		}
	}

	private void pulse(WorkerClaim claim)
	{
		boolean ownsClaim = false;
		try
		{
			synchronized (_dispatchGate)
			{
				synchronized (_monitor)
				{
					if (_workerClaim != claim)
					{
						return;
					}
					claim._running = true;
					ownsClaim = true;
					if (_state != ServiceState.RUNNING)
					{
						return;
					}
				}
			}

			final List<PhantomCombatSession> due = new ArrayList<>(_policy.maximumSessionsPerPulse());
			synchronized (_monitor)
			{
				if (_state == ServiceState.RUNNING)
				{
					while ((due.size() < _policy.maximumSessionsPerPulse()) && !_queue.isEmpty())
					{
						final long profileId = _queue.removeFirst();
						_queued.remove(profileId);
						final PhantomCombatSession session = _sessions.get(profileId);
						if ((session != null) && (!session._result.terminal() || cleanupRetryDue(session)))
						{
							due.add(session);
						}
					}
				}
			}

			for (PhantomCombatSession session : due)
			{
				_metrics.pulse();
				try
				{
					process(session);
				}
				catch (Throwable throwable)
				{
					handleProcessThrowable(session);
				}
			}
		}
		finally
		{
			if (ownsClaim)
			{
				synchronized (_monitor)
				{
					releaseWorkerClaimLocked(claim);
				}
			}
			ensureWorker();
		}
	}

	private void process(PhantomCombatSession session)
	{
		boolean cleanup = false;
		synchronized (_monitor)
		{
			if ((_state != ServiceState.RUNNING) || (_sessions.get(session._request.profileId()) != session))
			{
				return;
			}
			if (session._result.terminal())
			{
				cleanup = cleanupRetryDue(session);
			}
			else
			{
				session._processing = true;
			}
		}
		if (cleanup)
		{
			attemptCleanup(session, false);
			return;
		}

		try
		{
			if (session._result.terminal())
			{
				return;
			}
			if (session._actorLease == null || !session._actorLease.executionValid()) { finish(session, PhantomCombatResult.CANCELLED); return; }
			try (var execution = session._actorLease.enterExecutionScope())
			{
			final long now = now();
			if (session._raidRequest == null && session._request.planOwnershipToken().isCancelled())
			{
				finish(session, PhantomCombatResult.CANCELLED);
				return;
			}
			ActorSnapshot actor = session._actorLease.actorSnapshot();
			if (session._raidRequest != null)
			{
				if (actor.casting() || session._actorLease.raidNativeEffectsPending())
				{
					requeue(session);
					return;
				}
				session._actorLease.observeRaidAction();
				if (!raidActionCurrent(session))
				{
					if (session._phase == PhantomCombatPhase.LOOTING) { processLoot(session, now); }
					else { finish(session, PhantomCombatResult.CANCELLED); }
					return;
				}
			}
			session._lastPulseLogicalNanos = now;
			if (actor.dead() || actor.alikeDead())
			{
				finish(session, PhantomCombatResult.PLAYER_DEAD);
				return;
			}
			final boolean nativePve = session._pvpRequest == null && session._raidRequest == null && session._siegeRequest == null;
			if (nativePve && percent(actor.currentHp(), actor.maximumHp()) <= PhantomCombatPolicy.PVE_CROWD_RETREAT_HP_PERCENT && session._actorLease.useHealingPotion())
			{
				actor = session._actorLease.actorSnapshot();
			}
			final boolean lowHp = percent(actor.currentHp(), actor.maximumHp()) <= _policy.lowHpPercent();
			final boolean surrounded = nativePve && percent(actor.currentHp(), actor.maximumHp()) <= PhantomCombatPolicy.PVE_CROWD_RETREAT_HP_PERCENT && boundedAttackers(session._actorLease.observedAttackers(_policy.maximumObservedAttackers())).size() > 1;
			if (nativePve && (lowHp || surrounded || session._phase == PhantomCombatPhase.RETREATING))
			{
				if (session._phase != PhantomCombatPhase.RETREATING)
				{
					session._phase = PhantomCombatPhase.RETREATING;
					session._retreatStartedNanos = now;
				}
				// Six native 500-unit legs fit within this local escape budget. The
				// original session deadline remains an independent upper bound.
				final boolean waitingForCast = actor.casting() || session._actorLease.nativeCastPending();
				if (retreatExpired(session, now))
				{
					finish(session, PhantomCombatResult.LOW_HP_STOPPED);
					return;
				}
				if (waitingForCast)
				{
					requeue(session);
					return;
				}
				final var plannedWalk = session._request.retreatWalk();
				final ActionOutcome retreat = plannedWalk == null
					? session._actorLease.retreatFrom(session._request.targetObjectId(), () -> learnedReturnCurrent(session))
					: session._actorLease.retreatFrom(session._request.targetObjectId(), () -> false, plannedWalk,
						() -> plannedWalk.settlementMillis(0) < session._request.timeoutMillis()
							- TimeUnit.NANOSECONDS.toMillis(elapsed(now(), session._startedLogicalNanos))
							&& !session._request.planOwnershipToken().isCancelled());
				if (retreat == ActionOutcome.ISSUED)
				{
					requeue(session);
				}
				else if (plannedWalk != null && retreat == ActionOutcome.ALREADY_OWNED)
				{
					finish(session, session._request.planOwnershipToken().isCancelled() ? PhantomCombatResult.CANCELLED : PhantomCombatResult.RETREATED);
				}
				else
				{
					if (retreat == ActionOutcome.UNAVAILABLE && session._request.walkRetreatUnavailable() != null)
					{
						session._request.walkRetreatUnavailable().run();
					}
					finish(session, PhantomCombatResult.LOW_HP_STOPPED);
				}
				return;
			}
			if (lowHp)
			{
				finish(session, PhantomCombatResult.LOW_HP_STOPPED);
				return;
			}
			if (session._phase == PhantomCombatPhase.LOOTING)
			{
				processLoot(session, now);
				return;
			}
			if (elapsed(now, session._startedLogicalNanos) >= TimeUnit.MILLISECONDS.toNanos(session._request.timeoutMillis()))
			{
				finish(session, PhantomCombatResult.TIMEOUT);
				return;
			}

			if (session._siegeRequest != null)
			{
				processSiege(session, actor);
				return;
			}
			if (session._raidRequest != null)
			{
				processRaid(session, actor, now);
				return;
			}
			if (session._pvpRequest != null)
			{
				processPvp(session, actor);
				return;
			}
			final TargetSnapshot target = session._actorLease.targetSnapshot(session._request.targetObjectId());
			if ((target != null) && (target.dead() || target.alikeDead()))
			{
				if (session._request.lootAfterVictory())
				{
					session._phase = PhantomCombatPhase.LOOTING;
					session._lootStartedLogicalNanos = now;
					requeue(session);
				}
				else
				{
					finish(session, PhantomCombatResult.VICTORY);
				}
				return;
			}
			if ((target == null) || !target.validFor(actor, _policy.maximumAcquisitionDistance()))
			{
				finish(session, PhantomCombatResult.TARGET_LOST);
				return;
			}
			if (yieldToPartySupport(session, actor))
			{
				return;
			}
			if (session._contentBasicMelee)
			{
				if (target.currentHp() < session._contentBestHp - 0.5 || target.distance() < session._contentBestDistance - 64)
				{
					session._contentProgressNanos = now;
					session._contentBestHp = Math.min(session._contentBestHp, target.currentHp());
					session._contentBestDistance = Math.min(session._contentBestDistance, target.distance());
				}
				if (elapsed(now, session._contentProgressNanos) >= TimeUnit.SECONDS.toNanos(20))
				{
					finish(session, PhantomCombatResult.TARGET_LOST);
					return;
				}
			}

			for (ThreatObservation observation : boundedAttackers(session._actorLease.observedAttackers(_policy.maximumObservedAttackers())))
			{
				final long evictions = session._threatTable.evictions();
				session._threatTable.observe(observation.targetObjectId(), observation.threatValue(), now, observation.targetObjectId() == session._request.targetObjectId());
				_metrics.threatObserved(session._threatTable.evictions() - evictions);
			}
			session._phase = PhantomCombatPhase.FIGHTING;
			issueAction(session, actor, target);
			requeue(session);
			}
		}
		catch (Throwable throwable)
		{
			finish(session, PhantomCombatResult.BACKEND_FAILURE);
		}
		finally
		{
			finishProcessing(session);
		}
	}

	private static boolean retreatExpired(PhantomCombatSession session, long now)
	{
		return elapsed(now, session._retreatStartedNanos) >= TimeUnit.SECONDS.toNanos(30)
			|| elapsed(now, session._startedLogicalNanos) >= TimeUnit.MILLISECONDS.toNanos(session._request.timeoutMillis());
	}

	private boolean learnedReturnCurrent(PhantomCombatSession session)
	{
		synchronized (_monitor)
		{
			if (_state != ServiceState.RUNNING || _sessions.get(session._request.profileId()) != session || session._result.terminal() || session._retreatOnly)
			{
				return false;
			}
		}
		return !retreatExpired(session, now()) && !session._request.planOwnershipToken().isCancelled();
	}

	private void processSiege(PhantomCombatSession session, ActorSnapshot actor)
	{
		final SiegeTargetSnapshot target = session._actorLease.siegeTargetSnapshot(session._request.targetObjectId(), session._siegeRequest);
		if ((target != null) && target.matchesIdentity(session._siegeRequest) && (target.dead() || target.alikeDead()))
		{
			finish(session, PhantomCombatResult.VICTORY);
			return;
		}
		if ((target == null) || !target.validFor(actor, session._siegeRequest, _policy.maximumAcquisitionDistance()))
		{
			finish(session, PhantomCombatResult.TARGET_LOST);
			return;
		}
		session._phase = PhantomCombatPhase.FIGHTING;
		issueSiegeAction(session, actor);
		requeue(session);
	}

	private void issueSiegeAction(PhantomCombatSession session, ActorSnapshot actor)
	{
		if (actor.casting() || actor.attacking())
		{
			return;
		}
		SelectedSkill selected = null;
		if (!session._loadout.selectedSkills().isEmpty() && (percent(actor.currentMp(), actor.maximumMp()) > _policy.minimumMpReservePercent()))
		{
			selected = session._loadout.selectedSkills().get(session._nextSkill++ % session._loadout.selectedSkills().size());
		}
		if ((selected == null) && !session._loadout.normalAttackFallback())
		{
			return;
		}
		if (session._request.useShotsIfAvailable())
		{
			_metrics.shot(session._actorLease.activateShot(session._request.mode()));
		}
		if (selected != null)
		{
			final ActionOutcome outcome = session._actorLease.castSiege(session._request.targetObjectId(), selected, session._siegeRequest);
			if (outcome == ActionOutcome.ISSUED)
			{
				session._ownedAction = session._ownedAction.withSelectedSkill(selected);
				_metrics.castIssued();
				return;
			}
			if (outcome != ActionOutcome.ALREADY_OWNED)
			{
				_metrics.castRejected();
			}
			if ((outcome != ActionOutcome.UNAVAILABLE) || !session._loadout.normalAttackFallback())
			{
				return;
			}
		}
		final ActionOutcome outcome = session._actorLease.attackSiege(session._request.targetObjectId(), session._siegeRequest);
		if (outcome == ActionOutcome.ISSUED)
		{
			session._ownedAction = session._ownedAction.withSelectedSkill(null);
			_metrics.attackIssued();
		}
	}


	private void processRaid(PhantomCombatSession session, ActorSnapshot actor, long now)
	{
		final var authority = session._raidRequest.deathAuthority();
		final var death = authority == null ? PhantomRaidCombatRequest.DeathStatus.CONFIRMED : authority.get();
		if (death == null || death == PhantomRaidCombatRequest.DeathStatus.REJECTED)
		{
			finish(session, PhantomCombatResult.TARGET_LOST);
			return;
		}
		final RaidTargetSnapshot target = session._actorLease.raidTargetSnapshot(session._request.targetObjectId());
		if ((target != null) && target.matchesIdentity(session._raidRequest) && (target.dead() || target.alikeDead()))
		{
			if (death == PhantomRaidCombatRequest.DeathStatus.PENDING) { requeue(session); return; }
			if (session._request.lootAfterVictory())
			{
				session._phase = PhantomCombatPhase.LOOTING;
				session._lootStartedLogicalNanos = now;
				requeue(session);
			}
			else
			{
				finish(session, PhantomCombatResult.VICTORY);
			}
			return;
		}
		if ((session._actorLease.raidActorLevel() <= 0) || (target == null) || (session._actorLease.raidActorLevel() > target.maximumActorLevel(session._raidRequest)) || !target.validFor(actor, session._raidRequest, _policy.maximumAcquisitionDistance()))
		{
			finish(session, PhantomCombatResult.TARGET_LOST);
			return;
		}
		session._phase = PhantomCombatPhase.FIGHTING;
		issueRaidAction(session, actor);
		requeue(session);
	}

	private void issueRaidAction(PhantomCombatSession session, ActorSnapshot actor)
	{
		if (!raidActionCurrent(session) || actor.casting() || session._actorLease.nativeCastPending() || (actor.attacking() && !session._raidAttackIssued))
		{
			return;
		}
		final Optional<PhantomCombatLoadout> current = _capabilityResolver.resolve(actor, session._request.mode(), session._actorLease, _policy.maximumSelectedSkills());
		if (current.isPresent())
		{
			session._loadout = current.orElseThrow();
		}
		else if (session._contentBasicMelee && (session._request.mode() == PhantomCombatMode.MELEE_PHYSICAL))
		{
			session._loadout = new PhantomCombatLoadout(session._request.mode(), session._request.mode().capabilityKey(), 1, List.of(), true);
		}
		else
		{
			finish(session, PhantomCombatResult.UNSUPPORTED_LOADOUT);
			return;
		}
		final Optional<SelectedSkill> defense = session._actorLease.npcRaidDefenseSkill(session._raidRequest);
		if (defense.isPresent())
		{
			if (actor.attacking())
			{
				session._actorLease.cancelOwnedAction(session._ownedAction);
				session._raidAttackIssued = false;
				final ActorSnapshot afterCancel = session._actorLease.actorSnapshot();
				if (afterCancel.attacking() || afterCancel.casting()) { return; }
			}
			if (!raidActionCurrent(session)) { return; }
			final ActionOutcome outcome = session._actorLease.castNpcRaidDefense(session._raidRequest, defense.orElseThrow());
			if (outcome == ActionOutcome.ISSUED)
			{
				session._raidAttackIssued = false;
				session._ownedAction = session._ownedAction.withSelectedSkill(defense.orElseThrow());
				_metrics.castIssued();
				return;
			}
			if (outcome == ActionOutcome.ALREADY_OWNED) { return; }
		}
		final Optional<SelectedSkill> aggression = session._actorLease.npcRaidAggroSkill(session._raidRequest);
		if (aggression.isPresent())
		{
			if (actor.attacking())
			{
				session._actorLease.cancelOwnedAction(session._ownedAction);
				session._raidAttackIssued = false;
				final ActorSnapshot afterCancel = session._actorLease.actorSnapshot();
				if (afterCancel.attacking() || afterCancel.casting()) { return; }
			}
			if (!raidActionCurrent(session)) { return; }
			final ActionOutcome outcome = session._actorLease.castNpcRaidAggro(session._raidRequest, aggression.orElseThrow());
			if (outcome == ActionOutcome.ISSUED)
			{
				session._raidAttackIssued = false;
				session._ownedAction = session._ownedAction.withSelectedSkill(aggression.orElseThrow());
				_metrics.castIssued();
				return;
			}
			if (outcome == ActionOutcome.ALREADY_OWNED)
			{
				return;
			}
		}
		if (actor.attacking()) { return; }
		final var request = session._raidRequest;
		final boolean canSpendMp = percent(actor.currentMp(), actor.maximumMp()) > _policy.minimumMpReservePercent();
		final var tactical = session._actorLease.tacticalRaidOffense(request, canSpendMp, session._loadout.normalAttackFallback());
		if (tactical != null)
		{
			if (!raidActionCurrent(session) || !tactical.current().getAsBoolean() || tactical.waiting()) { return; }
			if (tactical.potion() != null)
			{
				if (session._actorLease.useRaidTacticalPotion(request, tactical.potion(),
					() -> raidActionCurrent(session) && tactical.current().getAsBoolean()) == ActionOutcome.ISSUED)
				{
					tactical.submitted().run();
				}
				return;
			}
			if (tactical.self())
			{
				final var outcome = session._actorLease.castRaidTacticalSelf(request, tactical.skill(),
					() -> raidActionCurrent(session) && tactical.current().getAsBoolean());
				if (outcome == ActionOutcome.ISSUED)
				{
					session._ownedAction = session._ownedAction.withSelectedSkill(tactical.skill());
					_metrics.castIssued();
					tactical.submitted().run();
				}
				else if (outcome != ActionOutcome.ALREADY_OWNED) { _metrics.castRejected(); }
				return;
			}
			if (tactical.walk() != null) { return; }
		}
		final SelectedSkill selected = tactical != null ? tactical.skill() : canSpendMp ? session._loadout.selectedSkills().stream()
			.filter(skill -> session._actorLease.raidSkillReady(request, skill)).findFirst().orElse(null) : null;
		if (tactical == null && raidActionCurrent(session) && request.mode() != PhantomCombatMode.MELEE_PHYSICAL)
		{
			final SelectedSkill spacingSkill = selected != null ? selected : session._loadout.selectedSkills().stream().findFirst().orElse(null);
			final ActionOutcome spacing = session._actorLease.maintainRaidSpacing(request, spacingSkill);
			if ((spacing == ActionOutcome.ISSUED) || (spacing == ActionOutcome.ALREADY_OWNED))
			{
				return;
			}
		}
		if (!raidActionCurrent(session) || (selected == null && !session._loadout.normalAttackFallback()))
		{
			return;
		}
		if (session._request.useShotsIfAvailable())
		{
			_metrics.shot(session._actorLease.activateRaidShot(request));
		}
		if (!raidActionCurrent(session) || (tactical != null && !tactical.current().getAsBoolean())) { return; }
		if (selected != null)
		{
			final ActionOutcome outcome = tactical == null ? session._actorLease.castRaid(request.targetObjectId(), selected, request)
				: tactical.observeCast().apply(() -> session._actorLease.castRaid(request.targetObjectId(), selected, request));
			if (outcome == ActionOutcome.ISSUED)
			{
				session._raidAttackIssued = false;
				session._ownedAction = session._ownedAction.withSelectedSkill(selected);
				_metrics.castIssued();
				if (tactical != null) { tactical.submitted().run(); }
				return;
			}
			if (outcome != ActionOutcome.ALREADY_OWNED)
			{
				_metrics.castRejected();
			}
			if (tactical != null || (outcome != ActionOutcome.UNAVAILABLE) || !session._loadout.normalAttackFallback())
			{
				return;
			}
		}
		if (!raidActionCurrent(session)) { return; }
		final ActionOutcome outcome = session._actorLease.attackRaid(request.targetObjectId(), request);
		if (outcome == ActionOutcome.ISSUED)
		{
			session._raidAttackIssued = true;
			session._ownedAction = session._ownedAction.withSelectedSkill(null);
			_metrics.attackIssued();
			if (tactical != null) { tactical.submitted().run(); }
		}
	}

	private static boolean raidActionCurrent(PhantomCombatSession session)
	{
		return !session._raidReleaseRequested && !session._request.planOwnershipToken().isCancelled();
	}

	private void processPvp(PhantomCombatSession session, ActorSnapshot actor)
	{
		final var archived = session._stockAudit;
		if (archived == null) { processPvp(session, actor, false); }
		else if (!archived.submit(() -> processPvp(session, actor, true))) { finish(session, PhantomCombatResult.CANCELLED); }
	}

	private void processPvp(PhantomCombatSession session, ActorSnapshot actor, boolean stockPvp)
	{
		if (cancelRevokedClanWar(session)) { return; }
		final PvpTargetSnapshot target = session._actorLease.pvpTargetSnapshot(session._request.targetObjectId());
		if (target != null && target.dead())
		{
			final int killer = session._actorLease.pvpDeathKillerObjectId(target.objectId());
			if (killer == 0) { requeue(session); }
			else { finish(session, killer == actor.objectId() ? PhantomCombatResult.VICTORY : PhantomCombatResult.TARGET_LOST); }
			return;
		}
		if ((target == null) || !target.validFor(actor, _policy.maximumAcquisitionDistance()) || (!session._pvpRequest.forceUse() && !target.autoAttackable()))
		{
			finish(session, PhantomCombatResult.TARGET_LOST);
			return;
		}
		if (holdPvpForPartySupport(session, actor))
		{
			requeue(session);
			return;
		}
		if ((actor.maximumCp() > 0) && (percent(actor.currentCp(), actor.maximumCp()) <= session._pvpRequest.cpPotionThresholdPercent()))
		{
			if (cancelRevokedClanWar(session)) { return; }
			session._actorLease.cpPotions().stream().filter(PhantomCombatBackend.CpPotionSnapshot::ready).findFirst().ifPresent(potion -> session._actorLease.useCpPotion(potion.itemObjectId(), potion.itemId()));
		}
		session._phase = PhantomCombatPhase.FIGHTING;
		issuePvpAction(session, actor, stockPvp);
		requeue(session);
	}

	private void issuePvpAction(PhantomCombatSession session, ActorSnapshot actor, boolean stockPvp)
	{
		if (actor.casting() || actor.moving())
		{
			return;
		}
		final int ownerObjectId = session._request.targetObjectId();
		final int tacticalTargetObjectId = session._actorLease.pvpTacticalTargetObjectId(ownerObjectId, _policy.maximumAcquisitionDistance());
		final boolean canSpendMp = percent(actor.currentMp(), actor.maximumMp()) > _policy.minimumMpReservePercent();
		final var mode = session._request.mode();
		final var current = stockPvp
			? _capabilityResolver.resolveStockPvp(actor, mode, session._actorLease, ownerObjectId, tacticalTargetObjectId, canSpendMp, _policy.maximumSelectedSkills())
			: _capabilityResolver.resolvePvpAction(actor, mode, session._actorLease, ownerObjectId, tacticalTargetObjectId, canSpendMp, _policy.maximumSelectedSkills());
		if (current.isEmpty())
		{
			finish(session, PhantomCombatResult.UNSUPPORTED_LOADOUT);
			return;
		}
		final var selection = current.orElseThrow();
		session._loadout = selection.loadout();
		final List<SelectedSkill> skills = canSpendMp ? session._loadout.selectedSkills() : List.of();
		final List<SelectedSkill> ready = selection.readySkills();
		if (holdPvpForPartySupport(session, actor)) { return; }
		if (actor.attacking())
		{
			// Stop only this owner's fallback renewal. Native earned hits remain published and finish first.
			if (session._ownedAction.selectedSkill() == null && !ready.isEmpty()) { session._actorLease.cancelOwnedAction(session._ownedAction); }
			return;
		}
		if (!session._actorLease.hasPvpShotReserve(session._request.mode(), 2)) { finish(session, PhantomCombatResult.SUPPLY_REQUIRED); return; }
		if (cancelRevokedClanWar(session)) { return; }
		final var policy = pvpLearning(session._pvpRequest);
		var tactical = stockPvp || policy.ownedPvpEpisodes() ? null : session._actorLease.tacticalOffense(ownerObjectId,
			tacticalTargetObjectId, true, mode, canSpendMp, session._loadout.normalAttackFallback());
		if (handleTacticalRecovery(session, tactical)) { return; }
		if (tactical != null && tactical.waiting())
		{
			if (tactical.current().getAsBoolean()) { return; }
			tactical = null;
		}
		if (tactical == null || mode == PhantomCombatMode.MELEE_PHYSICAL)
		{
			final ActionOutcome spacing = session._actorLease.maintainPvpPosition(ownerObjectId, skills.stream().findFirst().orElse(null), session._request.mode());
			if ((spacing == ActionOutcome.ISSUED) || (spacing == ActionOutcome.ALREADY_OWNED)) { return; }
		}
		if (ready.isEmpty() && tactical == null && !session._loadout.normalAttackFallback()) { return; }
		final var learned = ready.size() >= 2 && policy.ownedPvpEpisodes()
			? session._actorLease.preparePvpLearning(policy, session._pvpRequest, tacticalTargetObjectId, ready, session._generation, selection.stockPvp()) : null;
		if (learned != null && (!ready.contains(learned.candidate().skill()) || !learned.candidate().exact().getAsBoolean())) { return; }
		if (cancelRevokedClanWar(session) || tactical != null && !tactical.current().getAsBoolean()) { return; }
		final var shot = session._actorLease.activateShot(session._request.mode());
		_metrics.shot(shot);
		if (shot != ShotOutcome.ACTIVATED) { finish(session, PhantomCombatResult.SUPPLY_REQUIRED); return; }
		final List<SelectedSkill> casts = learned != null ? List.of(learned.candidate().skill())
			: tactical == null ? ready : tactical.skill() == null ? List.of() : List.of(tactical.skill());
		for (SelectedSkill selected : casts)
		{
			if (cancelRevokedClanWar(session) || tactical != null && !tactical.current().getAsBoolean()) { return; }
			final ActionOutcome outcome = session._actorLease.castPvp(ownerObjectId, tacticalTargetObjectId, selected, session._request.mode(), session._pvpRequest.forceUse(),
				session._pvpRequest.authorityHash(), learned);
			if (outcome == ActionOutcome.ISSUED)
			{
				session._ownedAction = session._ownedAction.withSelectedSkill(selected);
				_metrics.castIssued();
				if (tactical != null) { tactical.submitted().run(); }
				return;
			}
			if (outcome != ActionOutcome.ALREADY_OWNED)
			{
				_metrics.castRejected();
			}
			if (outcome == ActionOutcome.ALREADY_OWNED) { return; }
		}
		if (learned != null || !session._loadout.normalAttackFallback()) { return; }
		if (cancelRevokedClanWar(session) || tactical != null && !tactical.current().getAsBoolean()) { return; }
		final ActionOutcome outcome = session._actorLease.attackPvp(ownerObjectId, tacticalTargetObjectId, session._pvpRequest.forceUse(), session._pvpRequest.authorityHash());
		if (outcome == ActionOutcome.ISSUED)
		{
			session._ownedAction = session._ownedAction.withSelectedSkill(null);
			_metrics.attackIssued();
			if (tactical != null && tactical.skill() == null) { tactical.submitted().run(); }
		}
	}

	private boolean cancelRevokedClanWar(PhantomCombatSession session)
	{
		if (session._pvpRequest.source() != Source.CLAN_WAR && session._pvpRequest.source() != Source.CLAN_AID
			|| !session._request.planOwnershipToken().isCancelled())
		{
			return false;
		}
		finish(session, PhantomCombatResult.CANCELLED);
		return true;
	}

	private boolean yieldToPartySupport(PhantomCombatSession session, ActorSnapshot actor)
	{
		final var supportYield = pendingPartySupport(session, now());
		if (supportYield == null || actor.casting() || actor.attacking()
			|| session._actorLease.nativeCastPending() || supportYield.ownershipToken().isCancelled())
		{
			return false;
		}
		finish(session, session._pvpRequest == null ? PhantomCombatResult.CANCELLED : PhantomCombatResult.YIELDED_TO_PARTY_SUPPORT);
		return true;
	}

	private boolean holdPvpForPartySupport(PhantomCombatSession session, ActorSnapshot actor)
	{
		final var support = pendingPartySupport(session, now());
		if (support == null || support.ownershipToken().isCancelled()) { return false; }
		if (actor.attacking() && !actor.casting() && !session._actorLease.nativeCastPending() && session._ownedAction.selectedSkill() == null)
		{
			// The existing PvP owner stops renewing its own attack. The published native hit still settles.
			session._actorLease.cancelOwnedAction(session._ownedAction);
		}
		yieldToPartySupport(session, actor);
		return true;
	}

	private void issueAction(PhantomCombatSession session, ActorSnapshot actor, TargetSnapshot target)
	{
		final var archived = session._stockAudit;
		if (archived == null)
		{
			issuePveAction(session, actor, target, false);
		}
		else if (!archived.submit(() -> issuePveAction(session, actor, target, true)))
		{
			finish(session, PhantomCombatResult.CANCELLED);
		}
	}

	private void issuePveAction(PhantomCombatSession session, ActorSnapshot actor, TargetSnapshot target, boolean stockPve)
	{
		final int targetId = session._request.targetObjectId();
		final boolean group = session._request.partyRoles() != null;
		if (group && session._actorLease.preservePartyControl(targetId))
		{
			yieldToPartySupport(session, actor);
			return;
		}
		if (actor.casting() || actor.attacking() || session._actorLease.nativeCastPending() || session._actorLease.ownsTacticalWalk())
		{
			return;
		}
		final boolean canSpendMp = percent(actor.currentMp(), actor.maximumMp()) > _policy.minimumMpReservePercent();
		final Map<SelectedSkill, PhantomCombatActorLease.PartyAreaChoice> areaChoices = new java.util.LinkedHashMap<>();
		final Map<SelectedSkill, Integer> areaCounts = new java.util.LinkedHashMap<>();
		if (!stockPve && group && canSpendMp && now() >= session._partyAreaRetryAfter)
		{
			for (var choice : session._actorLease.partyAreaChoices(session._request, () -> partyAreaCurrent(session)))
			{
				areaChoices.put(choice.skill(), choice);
				areaCounts.put(choice.skill(), choice.recipients());
			}
		}
		final var mode = session._request.mode();
		final Optional<PhantomCombatCapabilityResolver.SkillSelection> selection;
		if (stockPve)
		{
			// Pre-TASK131 PvE caps the authored loadout before checking readiness.
			selection = _capabilityResolver.resolve(actor, mode, session._actorLease, _policy.maximumSelectedSkills())
				.map(loadout -> new PhantomCombatCapabilityResolver.SkillSelection(loadout, canSpendMp
					? loadout.selectedSkills().stream().filter(skill -> session._actorLease.skillReady(targetId, skill, mode)).toList() : List.of()));
		}
		else
		{
			selection = _capabilityResolver.resolvePveAction(actor, mode, session._actorLease, targetId, canSpendMp, _policy.maximumSelectedSkills(), areaCounts);
		}
		if (selection.isPresent())
		{
			session._loadout = selection.orElseThrow().loadout();
		}
		else if (session._contentBasicMelee && (session._request.mode() == PhantomCombatMode.MELEE_PHYSICAL))
		{
			session._loadout = new PhantomCombatLoadout(session._request.mode(), session._request.mode().capabilityKey(), 1, List.of(), true);
		}
		else
		{
			finish(session, PhantomCombatResult.UNSUPPORTED_LOADOUT);
			return;
		}
		final Optional<SelectedSkill> aggression = session._actorLease.npcAggroSkill(session._request.targetObjectId());
		if (yieldToPartySupport(session, actor))
		{
			return;
		}
		if (aggression.isPresent())
		{
			final ActionOutcome outcome = session._actorLease.castNpcAggro(session._request.targetObjectId(), aggression.orElseThrow());
			if (outcome == ActionOutcome.ISSUED)
			{
				session._ownedAction = session._ownedAction.withSelectedSkill(aggression.orElseThrow());
				_metrics.castIssued();
				return;
			}
			if (outcome == ActionOutcome.ALREADY_OWNED)
			{
				return;
			}
		}
		SelectedSkill selected = null;
		final List<SelectedSkill> ready = selection.map(PhantomCombatCapabilityResolver.SkillSelection::readySkills).orElseGet(List::of);
		final int cursor = session._nextSkill;
		var tactical = stockPve || !areaChoices.isEmpty() || _learning.active(session._request.learningScope()) ? null
			: session._actorLease.tacticalOffense(targetId, targetId, false, mode, canSpendMp, session._loadout.normalAttackFallback());
		if (handleTacticalRecovery(session, tactical)) { return; }
		if (tactical != null && tactical.waiting())
		{
			if (tactical.current().getAsBoolean()) { return; }
			tactical = null;
		}
		if (tactical != null)
		{
			selected = tactical.skill();
		}
		else if (!ready.isEmpty())
		{
			selected = ready.get(stockPve ? Math.floorMod(cursor, ready.size()) : 0);
			session._nextSkill++;
		}
		final var area = areaChoices.get(selected);
		if (area != null)
		{
			if (yieldToPartySupport(session, actor)) { return; }
			final Runnable prepareShots = area.damage() && session._request.useShotsIfAvailable()
				? () -> _metrics.shot(session._actorLease.activateShot(session._request.mode())) : null;
			final var outcome = area.dispatch().apply(prepareShots);
			if (outcome == ActionOutcome.ISSUED)
			{
				session._ownedAction = session._ownedAction.withSelectedSkill(area.skill());
				_metrics.castIssued();
			}
			else
			{
				// A stock target list can include an unapproved enemy. Give ordinary attacks a new decision before reconsidering.
				session._partyAreaRetryAfter = now() + TimeUnit.SECONDS.toNanos(1);
			}
			return;
		}
		if (tactical == null && session._request.mode() != PhantomCombatMode.MELEE_PHYSICAL)
		{
			final SelectedSkill spacingSkill = selected != null ? selected : session._loadout.selectedSkills().stream().findFirst().orElse(null);
			final ActionOutcome spacing = session._actorLease.maintainRangedSpacing(session._request.targetObjectId(), spacingSkill, session._request.mode());
			if ((spacing == ActionOutcome.ISSUED) || (spacing == ActionOutcome.ALREADY_OWNED))
			{
				return;
			}
		}
		if ((selected == null) && !session._loadout.normalAttackFallback())
		{
			// No admissible ready skill: keep this owner and re-evaluate on the next shared pulse.
			return;
		}
		LearningPolicy.Attempt attempt = null;
		boolean reordered = false;
		if (selected != null && _learning.active(session._request.learningScope()) && ready.size() > 1)
		{
			try
			{
				final SelectedSkill baseline = selected;
				final boolean witnessing = _learning.witnessing();
				final long started = witnessing ? System.nanoTime() : 0;
				final var candidates = session._actorLease.learningCandidates(session._request, actor, target, ready);
				final long sequence = Integer.toUnsignedLong(session._nextSkill);
				final var archived = stockPve ? new StockPveSelection(cursor, session._loadout.selectedSkills(), ready) : null;
				final var decision = _learning.choose(candidates, baseline, session._generation * 131 + sequence, session._request, actor.objectId(), archived);
				final long decisionNanos = witnessing ? System.nanoTime() - started : 0;
				if (witnessing && candidates.size() >= 2 && candidates.size() <= _learning.maximumCandidates())
				{
					_learning.decisionTiming(session._request.learningScope(), decisionNanos);
				}
				if (decision.observed() != null && decision.observed().exact().getAsBoolean() && ready.contains(decision.selected()))
				{
					reordered = !selected.equals(decision.selected());
					selected = decision.selected();
					if (_learning.collecting() && selected.equals(decision.observed().skill()))
					{
						attempt = new LearningPolicy.Attempt(_learning, decision.observed(), session._request, session._generation, sequence, baseline, decisionNanos, candidates, decision.tactical());
					}
				}
			}
			catch (RuntimeException invalidObservation)
			{
				_learning.observationRejected();
			}
		}
		if (yieldToPartySupport(session, actor))
		{
			return;
		}
		if (tactical != null && (!tactical.current().getAsBoolean() || session._request.planOwnershipToken().isCancelled())) { return; }
		if (session._request.useShotsIfAvailable())
		{
			final ShotOutcome shot = session._actorLease.activateShot(session._request.mode());
			_metrics.shot(shot);
		}
		final ActionOutcome outcome;
		if (tactical != null && (!tactical.current().getAsBoolean() || session._request.planOwnershipToken().isCancelled())) { return; }
		if (selected != null)
		{
			final SelectedSkill castSkill = selected;
			if (attempt != null)
			{
				outcome = session._actorLease.castLearning(targetId, castSkill, mode, attempt);
			}
			else if (tactical != null)
			{
				outcome = tactical.observeCast().apply(() -> session._actorLease.cast(targetId, castSkill, mode));
			}
			else
			{
				outcome = session._actorLease.cast(targetId, castSkill, mode);
			}
			if (outcome == ActionOutcome.ISSUED)
			{
				session._ownedAction = session._ownedAction.withSelectedSkill(selected);
				_metrics.castIssued();
				if (tactical != null) { tactical.submitted().run(); }
				if (reordered) { _learning.castIssued(); }
			}
			else
			{
				if (outcome != ActionOutcome.ALREADY_OWNED)
				{
					_metrics.castRejected();
				}
				if (outcome == ActionOutcome.REJECTED) { finish(session, PhantomCombatResult.REJECTED); return; }
				if ((outcome == ActionOutcome.UNAVAILABLE) && session._loadout.normalAttackFallback())
				{
					issueNormalAttack(session);
				}
			}
		}
		else
		{
			issueNormalAttack(session, tactical == null ? null : tactical.submitted());
		}
	}

	private boolean handleTacticalRecovery(PhantomCombatSession session, PhantomCombatActorLease.TacticalOffense tactical)
	{
		if (tactical == null || !tactical.self() && tactical.potion() == null && tactical.walk() == null) { return false; }
		final java.util.function.BooleanSupplier current = () -> !session._request.planOwnershipToken().isCancelled()
			&& session._actorLease.executionValid() && tactical.current().getAsBoolean();
		if (!current.getAsBoolean()) { return true; }
		if (tactical.walk() != null)
		{
			if (session._actorLease.useTacticalWalk(tactical.walk(), current) == ActionOutcome.ISSUED) { tactical.submitted().run(); }
			return true;
		}
		if (tactical.potion() != null)
		{
			if (session._actorLease.useTacticalPotion(tactical.potion(), current) == ActionOutcome.ISSUED) { tactical.submitted().run(); }
			return true;
		}
		final ActionOutcome outcome = session._actorLease.castTacticalSelf(session._request.targetObjectId(), tactical.skill(), current);
		if (outcome == ActionOutcome.ISSUED)
		{
			session._ownedAction = session._ownedAction.withSelectedSkill(tactical.skill());
			_metrics.castIssued();
			tactical.submitted().run();
		}
		else if (outcome != ActionOutcome.ALREADY_OWNED)
		{
			_metrics.castRejected();
		}
		return true;
	}

	private boolean partyAreaCurrent(PhantomCombatSession session)
	{
		synchronized (_monitor)
		{
			if (_state != ServiceState.RUNNING || _sessions.get(session._request.profileId()) != session
				|| session._result.terminal() || session._phase != PhantomCombatPhase.FIGHTING)
			{
				return false;
			}
		}
		return elapsed(now(), session._startedLogicalNanos) < TimeUnit.MILLISECONDS.toNanos(session._request.timeoutMillis())
			&& !session._request.planOwnershipToken().isCancelled();
	}

	private void issueNormalAttack(PhantomCombatSession session)
	{
		issueNormalAttack(session, null);
	}

	private void issueNormalAttack(PhantomCombatSession session, Runnable submitted)
	{
		final ActionOutcome outcome = session._actorLease.attack(session._request.targetObjectId());
		if (outcome == ActionOutcome.ISSUED)
		{
			session._ownedAction = session._ownedAction.withSelectedSkill(null);
			_metrics.attackIssued();
			if (submitted != null) { submitted.run(); }
		}
		else if (outcome == ActionOutcome.REJECTED) { finish(session, PhantomCombatResult.REJECTED); }
	}

	private void processLoot(PhantomCombatSession session, long now)
	{
		if (session._lootAttempt != null)
		{
			final LootObservation observation = session._actorLease.observeLoot(session._lootAttempt);
			if (observation == LootObservation.PENDING)
			{
				if (elapsed(now, session._lootStartedLogicalNanos) >= TimeUnit.MILLISECONDS.toNanos(_policy.lootTimeoutMillis()))
				{
					session._lootLostWithoutAcquisition++;
					session._lootAttempt = null;
					finish(session, lootResult(session, true));
				}
				else
				{
					requeue(session);
				}
				return;
			}
			if (observation == LootObservation.ACQUIRED_BY_ACTOR || observation == LootObservation.CONSUMED_NATIVE)
			{
				session._lootAcquiredByActor++;
			}
			else if (observation == LootObservation.ACQUIRED_BY_PARTY)
			{
				session._lootAcquiredByParty++;
			}
			else
			{
				session._lootLostWithoutAcquisition++;
				session._actorLease.cancelOwnedAction(session._ownedAction);
			}
			session._lootAttempt = null;
			session._ownedAction = session._ownedAction.withPickupObjectId(0);
		}

		if (session._raidRequest != null && !raidActionCurrent(session))
		{
			finish(session, lootResult(session, true));
			return;
		}
		if (elapsed(now, session._lootStartedLogicalNanos) >= TimeUnit.MILLISECONDS.toNanos(_policy.lootTimeoutMillis()))
		{
			finish(session, lootResult(session, true));
			return;
		}
		final List<LootCandidate> candidates = session._actorLease.lootCandidates(_policy.maximumLootCandidates(), _policy.maximumLootDistance());
		if (candidates.size() > _policy.maximumLootCandidates())
		{
			throw new IllegalStateException("Combat backend exceeded the loot candidate bound.");
		}
		_metrics.lootCandidates(candidates.size());
		// Preserve native proximity priority within the same finite collection budget.
		for (LootCandidate candidate : candidates)
		{
			if (session._rememberedLootIds.contains(candidate.worldObjectId()))
			{
				continue;
			}
			if (session._rememberedLootIds.size() >= _policy.maximumRememberedLootIds())
			{
				finish(session, lootResult(session, false));
				return;
			}
			if (session._raidRequest != null && !raidActionCurrent(session))
			{
				finish(session, lootResult(session, true));
				return;
			}
			final ActionOutcome outcome = session._actorLease.pickUp(candidate.worldObjectId());
			if (outcome == ActionOutcome.UNAVAILABLE)
			{
				requeue(session);
				return;
			}
			session._rememberedLootIds.add(candidate.worldObjectId());
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				session._lootAttempt = candidate;
				session._ownedAction = session._ownedAction.withPickupObjectId(candidate.worldObjectId());
				session._lootPickupsIssued++;
				_metrics.lootPickup();
			}
			else
			{
				session._lootLostWithoutAcquisition++;
			}
			requeue(session);
			return;
		}
		finish(session, lootResult(session, false));
	}

	private static PhantomCombatResult lootResult(PhantomCombatSession session, boolean timedOut)
	{
		if (session._lootAcquiredByActor > 0 || session._lootAcquiredByParty > 0)
		{
			return ((session._lootLostWithoutAcquisition > 0) || (timedOut && (session._lootAttempt != null))) ? PhantomCombatResult.VICTORY_LOOT_PARTIAL : PhantomCombatResult.VICTORY_LOOTED;
		}
		return session._rememberedLootIds.isEmpty() ? PhantomCombatResult.VICTORY : PhantomCombatResult.VICTORY_LOOT_BLOCKED;
	}

	private List<ThreatObservation> boundedAttackers(List<ThreatObservation> observations)
	{
		if (observations == null)
		{
			return List.of();
		}
		if (observations.size() > _policy.maximumObservedAttackers())
		{
			throw new IllegalStateException("Combat backend exceeded the attacker observation bound.");
		}
		return observations;
	}

	private void requeue(PhantomCombatSession session)
	{
		synchronized (_monitor)
		{
			if ((_state == ServiceState.RUNNING) && (_sessions.get(session._request.profileId()) == session) && !session._result.terminal())
			{
				enqueue(session);
			}
		}
	}

	private void enqueue(PhantomCombatSession session)
	{
		if (_queued.add(session._request.profileId()))
		{
			_queue.addLast(session._request.profileId());
		}
	}

	private void finish(PhantomCombatSession session, PhantomCombatResult result)
	{
		boolean cleanupNow;
		synchronized (_monitor)
		{
			if ((_sessions.get(session._request.profileId()) != session) || session._result.terminal())
			{
				return;
			}
			terminalLocked(session, result);
			cleanupNow = !session._processing;
		}
		if (cleanupNow)
		{
			attemptCleanup(session, false);
		}
	}

	private void terminalLocked(PhantomCombatSession session, PhantomCombatResult result)
	{
		session._phase = PhantomCombatPhase.TERMINAL;
		session._result = result;
		if (session._pvpRequest != null && result != PhantomCombatResult.YIELDED_TO_PARTY_SUPPORT) { session._partySupportYield = null; }
		_queued.remove(session._request.profileId());
		_queue.remove(session._request.profileId());
		session._cleanupState = session._actorLease == null ? CleanupState.COMPLETE : CleanupState.PENDING;
		_metrics.terminal(result);
	}

	private void attemptCleanup(PhantomCombatSession session, boolean explicitRetry)
	{
		final PhantomCombatActorLease lease;
		final PhantomOwnedAction action;
		synchronized (_monitor)
		{
			if ((_sessions.get(session._request.profileId()) != session) || session._processing || session._startInProgress || (session._cleanupState == CleanupState.NONE) || (session._cleanupState == CleanupState.COMPLETE) || (session._cleanupState == CleanupState.IN_PROGRESS))
			{
				return;
			}
			if (!explicitRetry && (session._cleanupAttempts >= MAXIMUM_AUTOMATIC_CLEANUP_ATTEMPTS))
			{
				_state = ServiceState.FAILED;
				return;
			}
			lease = session._actorLease;
			action = session._ownedAction;
			if (lease == null)
			{
				session._cleanupState = CleanupState.COMPLETE;
				_monitor.notifyAll();
				return;
			}
			session._cleanupState = CleanupState.IN_PROGRESS;
			session._cleanupAttempts++;
		}
		Throwable failure = null;
		try
		{
			lease.cancelOwnedAction(action);
			lease.close();
		}
		catch (Throwable throwable)
		{
			failure = throwable;
		}
		boolean dispatchRetry = false;
		boolean failRemaining = false;
		synchronized (_monitor)
		{
			if ((_sessions.get(session._request.profileId()) != session) || (session._actorLease != lease) || (session._cleanupState != CleanupState.IN_PROGRESS))
			{
				return;
			}
			if (failure == null)
			{
				session._actorLease = null;
				session._stockAudit = null;
				session._cleanupState = CleanupState.COMPLETE;
				_actorLeases--;
				_metrics.leaseReleased();
				if (_stopRequested)
				{
					removeCompletedStopSessionsLocked();
				}
			}
			else
			{
				session._cleanupState = CleanupState.FAILED_RETRYABLE;
				session._cleanupFailures++;
				_metrics.cleanupFailure();
				if (!explicitRetry && (session._cleanupAttempts >= MAXIMUM_AUTOMATIC_CLEANUP_ATTEMPTS))
				{
					_state = ServiceState.FAILED;
					failRemaining = true;
				}
				else if (!explicitRetry && (_state == ServiceState.RUNNING))
				{
					enqueue(session);
					dispatchRetry = true;
				}
			}
			_monitor.notifyAll();
		}
		if (failRemaining)
		{
			failAllActive();
		}
		else if (dispatchRetry)
		{
			ensureWorker();
		}
	}

	private void finishProcessing(PhantomCombatSession session)
	{
		boolean cleanupNow = false;
		boolean dispatchCleanup = false;
		synchronized (_monitor)
		{
			session._processing = false;
			if (session._cleanupState == CleanupState.PENDING)
			{
				cleanupNow = true;
			}
			else if (session._cleanupState == CleanupState.FAILED_RETRYABLE)
			{
				if (_state == ServiceState.RUNNING)
				{
					enqueue(session);
					dispatchCleanup = true;
				}
			}
			_monitor.notifyAll();
		}
		if (cleanupNow)
		{
			attemptCleanup(session, false);
		}
		else if (dispatchCleanup)
		{
			ensureWorker();
		}
	}

	private CancelStatus awaitCleanup(PhantomCombatSession session)
	{
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CLEANUP_WAIT_MILLIS);
		boolean interrupted = false;
		synchronized (_monitor)
		{
			while (session._processing || session._startInProgress || (session._cleanupState == CleanupState.IN_PROGRESS))
			{
				try
				{
					final long remaining = deadline - System.nanoTime();
					if (remaining <= 0)
					{
						break;
					}
					final long millis = TimeUnit.NANOSECONDS.toMillis(remaining);
					final int nanos = (int) (remaining - TimeUnit.MILLISECONDS.toNanos(millis));
					_monitor.wait(millis, nanos);
				}
				catch (InterruptedException e)
				{
					interrupted = true;
					break;
				}
			}
		}
		if (interrupted)
		{
			Thread.currentThread().interrupt();
		}
		synchronized (_monitor)
		{
			if (session._cleanupState == CleanupState.COMPLETE)
			{
				return CancelStatus.CANCELLED_CLEAN;
			}
			if ((session._cleanupAttempts >= MAXIMUM_AUTOMATIC_CLEANUP_ATTEMPTS) && (session._cleanupState == CleanupState.FAILED_RETRYABLE))
			{
				return CancelStatus.CLEANUP_FAILED;
			}
			return CancelStatus.CLEANUP_PENDING;
		}
	}

	private void removeSessionMetricLocked(PhantomCombatSession session)
	{
		if (session._metricsCounted)
		{
			session._metricsCounted = false;
			_metrics.sessionRemoved();
		}
	}

	private void releaseExternal(ExternalOperation operation, PhantomCombatActorLease actorLease, ExternalOwnedAction ownedAction, boolean cancel)
	{
		Throwable failure = null;
		try
		{
			if (cancel)
			{
				actorLease.cancelExternalAction(ownedAction);
			}
		}
		catch (Throwable throwable)
		{
			failure = throwable;
		}
		try
		{
			actorLease.close();
		}
		catch (Throwable throwable)
		{
			if (failure == null)
			{
				failure = throwable;
			}
			else
			{
				failure.addSuppressed(throwable);
			}
		}
		synchronized (_monitor)
		{
			if (_externalOperations.remove(operation._request.profileId(), operation))
			{
				operation._lease = null;
				_actorLeases--;
				_metrics.leaseReleased();
				_metrics.externalReleased(failure == null);
				_monitor.notifyAll();
			}
		}
	}

	private void closeUnowned(PhantomCombatActorLease lease)
	{
		if (lease != null)
		{
			try
			{
				lease.close();
			}
			finally
			{
				_metrics.leaseReleased();
			}
		}
	}

	private void finishStartOperation()
	{
		finishStartOperation(null);
	}

	private void finishStartOperation(PhantomCombatSession session)
	{
		synchronized (_monitor)
		{
			if (session != null)
			{
				session._startInProgress = false;
			}
			_startOperations--;
			_monitor.notifyAll();
		}
	}

	private void failAllActive()
	{
		final List<PhantomCombatSession> cleanups = new ArrayList<>();
		synchronized (_monitor)
		{
			for (PhantomCombatSession session : _sessions.values())
			{
				if (!session._result.terminal())
				{
					terminalLocked(session, PhantomCombatResult.BACKEND_FAILURE);
					if (!session._processing)
					{
						cleanups.add(session);
					}
				}
			}
		}
		cleanups.forEach(session -> attemptCleanup(session, false));
	}

	private void handleProcessThrowable(PhantomCombatSession session)
	{
		try
		{
			finish(session, PhantomCombatResult.BACKEND_FAILURE);
		}
		catch (Throwable ignored)
		{
			synchronized (_monitor)
			{
				if ((_sessions.get(session._request.profileId()) == session) && !session._result.terminal())
				{
					terminalLocked(session, PhantomCombatResult.BACKEND_FAILURE);
				}
			}
		}
	}

	private boolean cleanupRetryDue(PhantomCombatSession session)
	{
		return !session._processing && ((session._cleanupState == CleanupState.PENDING) || ((session._cleanupState == CleanupState.FAILED_RETRYABLE) && (session._cleanupAttempts < MAXIMUM_AUTOMATIC_CLEANUP_ATTEMPTS)));
	}

	private void releaseWorkerClaimLocked(WorkerClaim claim)
	{
		if (_workerClaim == claim)
		{
			_workerClaim = null;
			_monitor.notifyAll();
		}
	}

	private void removeCompletedStopSessionsLocked()
	{
		if (!_stopRequested)
		{
			return;
		}
		for (PhantomCombatSession session : List.copyOf(_sessions.values()))
		{
			if (session._result.terminal() && (session._cleanupState == CleanupState.COMPLETE) && !session._startInProgress && !session._processing)
			{
				_sessions.remove(session._request.profileId(), session);
				removeSessionMetricLocked(session);
			}
		}
	}

	private long now()
	{
		return Math.max(0, _clock.getAsLong());
	}

	private static long elapsed(long now, long start)
	{
		return now >= start ? now - start : Long.MAX_VALUE;
	}

	private static int percent(double current, double maximum)
	{
		if (maximum <= 0)
		{
			return 0;
		}
		return (int) Math.max(0, Math.min(100, Math.floor((current * 100d) / maximum)));
	}

	private static final class WorkerClaim
	{
		private final long _generation;
		private DispatchHandle _handle;
		private boolean _running;

		private WorkerClaim(long generation)
		{
			_generation = generation;
		}
	}

	private static final class ScheduledDispatchHandle implements DispatchHandle
	{
		private ScheduledFuture<?> _future;
		private DispatchState _state = DispatchState.SCHEDULED;

		private synchronized void publish(ScheduledFuture<?> future)
		{
			_future = Objects.requireNonNull(future, "future");
		}

		private synchronized boolean start()
		{
			if (_state != DispatchState.SCHEDULED)
			{
				return false;
			}
			_state = DispatchState.RUNNING;
			return true;
		}

		private synchronized void finish()
		{
			if (_state == DispatchState.RUNNING)
			{
				_state = DispatchState.FINISHED;
			}
		}

		@Override
		public synchronized boolean cancelIfNotStarted()
		{
			if ((_state != DispatchState.SCHEDULED) || (_future == null) || !_future.cancel(false))
			{
				return false;
			}
			_state = DispatchState.CANCELLED;
			return true;
		}

		@Override
		public synchronized DispatchState state()
		{
			return _state;
		}
	}

	private static final class RespawnOperation
	{
		private final long _profileId;
		private final long _generation;
		private final org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken _token;
		private boolean _actorAcquired;
		private boolean _sideEffectStarted;

		private RespawnOperation(long profileId, long generation, org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token)
		{
			_profileId = profileId;
			_generation = generation;
			_token = token;
		}

		private boolean matches(PhantomRespawnRequest request)
		{
			return (_profileId == request.profileId()) && (_token == request.planOwnershipToken());
		}

		private boolean cancelled()
		{
			return _token.isCancelled();
		}
	}

	private static final class ExternalOperation
	{
		private final ExternalActionRequest _request;
		private final long _generation;
		private ExternalActionLease _lease;

		private ExternalOperation(ExternalActionRequest request, long generation)
		{
			_request = request;
			_generation = generation;
		}
	}

	public static final class ExternalActionLease implements AutoCloseable
	{
		private final PhantomCombatService _owner;
		private final ExternalOperation _operation;
		private final PhantomCombatActorLease _actorLease;
		private final boolean _partyDefenseSupport;
		private final AtomicBoolean _released = new AtomicBoolean();
		private volatile ExternalOwnedAction _ownedAction;
		private volatile PhantomPartySupportAction _acceptedSupport;

		private ExternalActionLease(PhantomCombatService owner, ExternalOperation operation, PhantomCombatActorLease actorLease, boolean partyDefenseSupport)
		{
			_owner = owner;
			_operation = operation;
			_actorLease = actorLease;
			_partyDefenseSupport = partyDefenseSupport;
		}

		public long profileId()
		{
			return _operation._request.profileId();
		}

		public ExternalActionKind kind()
		{
			return _operation._request.kind();
		}

		public String operationKey()
		{
			return _operation._request.operationKey();
		}

		public long generation()
		{
			return _operation._generation;
		}

		public boolean expired(long logicalNowNanos)
		{
			return (logicalNowNanos >= _operation._request.deadlineLogicalNanos()) || _operation._request.ownershipToken().isCancelled();
		}

		public boolean partyRetreatCurrent(long logicalNowNanos)
		{
			return kind() == ExternalActionKind.PARTY_RETREAT && !_released.get() && !expired(logicalNowNanos) && _actorLease.executionValid();
		}

		public ActionOutcome castPartyDefensiveControl(PhantomCombatActorLease.PartyDefensiveControl control, int remainingMillis)
		{
			if (kind() != ExternalActionKind.PARTY_TACTIC || !active() || expired(_owner.now()) || _ownedAction != null)
			{
				return ActionOutcome.REJECTED;
			}
			try (var execution = _actorLease.enterExecutionScope())
			{
				final ActionOutcome result = _actorLease.castPartyDefensiveControl(control, remainingMillis,
					() -> active() && !expired(_owner.now()));
				if (result == ActionOutcome.ISSUED)
				{
					_ownedAction = new ExternalOwnedAction(kind(), control.enemies().getFirst().objectId(), control.skill(), 0, 0, 0, 0);
				}
				return result;
			}
		}

		public boolean coversPartyHeal(int recipientObjectId, long logicalNowNanos)
		{
			final var support = _acceptedSupport;
			return support != null && "combat.heal".equals(support.capabilityKey())
				&& !_released.get() && !expired(logicalNowNanos) && _actorLease.coversPendingPartyHeal(support, recipientObjectId);
		}

		public ActorSnapshot actorSnapshot()
		{
			return active() ? _actorLease.actorSnapshot() : null;
		}

		public ActionOutcome regroupParty(org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef actor, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef leader,
			List<org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef> roster, List<org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef> majority, java.util.function.BooleanSupplier authority)
		{
			return active() && kind() == ExternalActionKind.PARTY_REJOIN && actor.profileId() == profileId() && authority.getAsBoolean() ? _actorLease.regroupParty(actor, leader, roster, majority, () -> active() && authority.getAsBoolean()) : ActionOutcome.REJECTED;
		}

		public boolean regroupReady()
		{
			return active() && kind() == ExternalActionKind.PARTY_REJOIN && _actorLease.regroupReady();
		}

		public boolean partyWalkSafe(int x, int y, int z, int instanceId)
		{
			return active() && kind() == ExternalActionKind.PARTY_ROUTE && _actorLease.partyWalkSafe(x, y, z, instanceId);
		}

		public org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.GatekeeperResult partyGatekeeper(
			org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg leg, int leaderObjectId, Set<Integer> roster)
		{
			if (!active() || kind() != ExternalActionKind.PARTY_ROUTE) { return null; }
			try (var scope = _actorLease.enterExecutionScope())
			{
				return _actorLease.partyGatekeeper(leg, leaderObjectId, roster, this::active);
			}
		}

		public PlayableSnapshot playableSnapshot(int objectId)
		{
			return active() ? _actorLease.playableSnapshot(objectId) : null;
		}

		public TargetSnapshot targetSnapshot(int objectId)
		{
			return active() ? _actorLease.targetSnapshot(objectId) : null;
		}

		public AcquisitionTargetSnapshot acquisitionTargetSnapshot(int objectId)
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.acquisitionTargetSnapshot(objectId) : null;
		}

		public List<AcquisitionTargetSnapshot> acquisitionTargets(int npcId, int limit, int maximumDistance)
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.acquisitionTargets(npcId, limit, maximumDistance) : List.of();
		}

		public long acquisitionInventoryCount(int itemId)
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.acquisitionInventoryCount(itemId) : -1;
		}

		public Map<Integer, Long> acquisitionInventoryCounts(List<Integer> exactItemIds)
		{
			if (!active() || (kind() != ExternalActionKind.ACQUISITION))
			{
				return Map.of();
			}
			return _actorLease.acquisitionInventoryCounts(exactItemIds);
		}

		public int acquisitionLevel()
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.acquisitionLevel() : 0;
		}

		public AcquisitionActorPosition acquisitionPosition()
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.acquisitionPosition() : null;
		}

		public int knownSkillLevel(int skillId)
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.knownSkillLevel(skillId) : 0;
		}

		public PhantomCombatBackend.ManorInventorySnapshot manorInventory(int seedItemId, int cropItemId, int harvesterItemId)
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.manorInventory(seedItemId, cropItemId, harvesterItemId) : null;
		}

		public PhantomCombatBackend.QuestStateSnapshot questState(String questName, List<String> expectedVariables)
		{
			return active() && (kind() == ExternalActionKind.ACQUISITION) ? _actorLease.questState(questName, expectedVariables) : null;
		}

		public ActionOutcome useExactSeed(int seedObjectId, int seedItemId, int targetObjectId)
		{
			if (!active() || (kind() != ExternalActionKind.ACQUISITION))
			{
				return ActionOutcome.REJECTED;
			}
			final ActionOutcome outcome = _actorLease.useExactSeed(seedObjectId, seedItemId, targetObjectId);
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				_ownedAction = new ExternalOwnedAction(kind(), targetObjectId, null, 0, 0, 0, 0);
			}
			return outcome;
		}

		public ActionOutcome useExactHarvester(int harvesterObjectId, int harvesterItemId, int targetObjectId)
		{
			if (!active() || (kind() != ExternalActionKind.ACQUISITION))
			{
				return ActionOutcome.REJECTED;
			}
			final ActionOutcome outcome = _actorLease.useExactHarvester(harvesterObjectId, harvesterItemId, targetObjectId);
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				_ownedAction = new ExternalOwnedAction(kind(), targetObjectId, null, 0, 0, 0, 0);
			}
			return outcome;
		}

		public ActionOutcome castAcquisition(int targetObjectId, SelectedSkill skill, AcquisitionSkillKind acquisitionKind)
		{
			if (!active() || (kind() != ExternalActionKind.ACQUISITION) || (skill == null) || (acquisitionKind == null))
			{
				return ActionOutcome.REJECTED;
			}
			final ActorSnapshot actor = _actorLease.actorSnapshot();
			final AcquisitionTargetSnapshot target = _actorLease.acquisitionTargetSnapshot(targetObjectId);
			if ((actor == null) || (target == null))
			{
				return ActionOutcome.REJECTED;
			}
			final ActionOutcome outcome = _actorLease.castAcquisition(targetObjectId, skill, acquisitionKind);
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				_ownedAction = new ExternalOwnedAction(kind(), targetObjectId, skill, 0, 0, 0, actor.instanceId());
			}
			return outcome;
		}

		public List<ThreatObservation> observedAttackers(int protectedObjectId, int limit)
		{
			return active() ? _actorLease.observedAttackers(protectedObjectId, limit) : List.of();
		}

		public ActionOutcome castSupport(PhantomPartySupportAction action)
		{
			if (!active() || (kind() != ExternalActionKind.PARTY_SUPPORT) || (action == null) || expired(_owner.now()))
			{
				return ActionOutcome.REJECTED;
			}
			final java.util.function.BooleanSupplier current = () -> active() && !expired(_owner.now());
			final ActionOutcome outcome = org.l2jmobius.gameserver.phantoms.learning.HealEvidenceV3.withOwnerAuthority(generation(), operationKey(),
				current, () -> _partyDefenseSupport ? _actorLease.castPartyDefenseSupport(action, current) : _actorLease.castSupport(action, current));
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				_ownedAction = new ExternalOwnedAction(kind(), action.targetObjectId(), action.skill(), 0, 0, 0, 0);
				_acceptedSupport = action;
				_owner._metrics.externalSupportIssued();
			}
			return outcome;
		}

		public ActionOutcome attack(int targetObjectId)
		{
			if (!active() || (kind() != ExternalActionKind.PARTY_TACTIC))
			{
				return ActionOutcome.REJECTED;
			}
			final ActorSnapshot actor = _actorLease.actorSnapshot();
			final TargetSnapshot target = _actorLease.targetSnapshot(targetObjectId);
			if ((actor == null) || (target == null) || !target.validFor(actor, 2500))
			{
				return ActionOutcome.REJECTED;
			}
			final ActionOutcome outcome = _actorLease.attack(targetObjectId);
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				_ownedAction = new ExternalOwnedAction(kind(), targetObjectId, null, 0, 0, 0, actor.instanceId());
			}
			return outcome;
		}

		public ActionOutcome moveTo(int x, int y, int z, int instanceId)
		{
			if (!active() || ((kind() != ExternalActionKind.PARTY_ROUTE) && (kind() != ExternalActionKind.ACQUISITION) && (kind() != ExternalActionKind.PVP_RETREAT) && (kind() != ExternalActionKind.SIEGE_ROUTE)))
			{
				return ActionOutcome.REJECTED;
			}
			final ActionOutcome outcome = _actorLease.moveTo(x, y, z, instanceId);
			if ((outcome == ActionOutcome.ISSUED) || (outcome == ActionOutcome.ALREADY_OWNED))
			{
				_ownedAction = new ExternalOwnedAction(kind(), 0, null, x, y, z, instanceId);
				_owner._metrics.externalRouteIssued();
			}
			return outcome;
		}

		public ActionOutcome startPvpReturn(java.util.function.BooleanSupplier current)
		{
			final long now = _owner.now();
			return kind() == ExternalActionKind.PVP_RETREAT && active() && !expired(now)
				? _actorLease.startPvpReturn(_operation._request.deadlineLogicalNanos() - now,
					() -> active() && !expired(_owner.now()) && current.getAsBoolean()) : ActionOutcome.UNAVAILABLE;
		}

		public PhantomLearnedEscape.Status pvpReturnStatus()
		{
			return kind() == ExternalActionKind.PVP_RETREAT && !_released.get()
				? _actorLease.pvpReturnStatus() : PhantomLearnedEscape.Status.INTERRUPTED;
		}

		public void complete()
		{
			release(false);
		}

		@Override
		public void close()
		{
			release(true);
		}

		private boolean active()
		{
			return !_released.get() && !_operation._request.ownershipToken().isCancelled();
		}

		private void release(boolean cancel)
		{
			if (_released.compareAndSet(false, true))
			{
				_owner.releaseExternal(_operation, _actorLease, _ownedAction, cancel);
			}
		}
	}
}
