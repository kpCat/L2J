/*
 * Copyright (c) 2013 L2jMobius
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR
 * IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.phantoms.PhantomDiagnosticTrace;
import org.l2jmobius.gameserver.phantoms.PhantomMetrics;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerSnapshot;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerState;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.ActionLease;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.FailureInjector;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.MaterializationException;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfile;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;

/**
 * Explicit, bounded production owner of profile-to-canonical-Player
 * materialization.
 */
public final class PhantomMaterializationService
{
	public enum ServiceState
	{
		NEW,
		RUNNING,
		STOPPING,
		STOPPED,
		FAILED
	}

	public enum MaterializationPurpose
	{
		NORMAL,
		HISTORICAL_BASELINE,
		NATIVE_CONTEXT_HANDOFF,
		DEDICATED_SCOUT
	}

	public enum ResultStatus
	{
		SUCCESS,
		SERVICE_NOT_RUNNING,
		PROFILE_NOT_FOUND,
		PROFILE_UNLINKED,
		PROFILE_READ_FAILED,
		ALREADY_ACTIVE,
		CHARACTER_ALREADY_ACTIVE,
		CAPACITY_REACHED,
		IDENTITY_BUSY,
		WORLD_PLAYER_IDENTITY_BUSY,
		WORLD_OBJECT_IDENTITY_BUSY,
		AUTOSAVE_IDENTITY_BUSY,
		WORLD_REGISTRATION_MISMATCH,
		RETAINED_IDENTITY_NOT_RECOVERABLE,
		MATERIALIZATION_FAILED_CLEAN,
		MATERIALIZATION_FAILED_RETAINED,
		CLEANUP_FAILED_RETAINED,
		CLEANUP_PENDING,
		SOFT_RECLAIM_DEFERRED,
		BACKGROUND_RECONCILIATION_BLOCKED,
		CATCHUP_FENCED,
		POPULATION_ADMISSION_FENCED,
		DEDICATED_SCOUT_FENCED,
		NATIVE_STATS_BUSY,
		NATIVE_STATS_UNSUPPORTED,
		NATIVE_STATS_STALE,
		NOT_ACTIVE
	}

	private static final long MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS = 10000;
	private static final long DEDICATED_KEY_BASE = 1L << 62;
	private static final int MAXIMUM_HISTORICAL_WAITERS = 64;
	private static final long HISTORICAL_RETRY_LEASE_NANOS = TimeUnit.MINUTES.toNanos(2);
	private static final long HISTORICAL_HEAD_START_NANOS = TimeUnit.MILLISECONDS.toNanos(500);
	private static final long HISTORICAL_OFFER_NANOS = TimeUnit.SECONDS.toNanos(2);
	private static final long HISTORICAL_RECENT_REQUEST_NANOS = TimeUnit.SECONDS.toNanos(4);
	private static final long ORDINARY_TURN_NANOS = TimeUnit.SECONDS.toNanos(2);

	private final Object _stateMonitor = new Object();
	// Only lifecycle-validated requests can queue. All permit arbitration uses the same monitor.
	private final LinkedHashMap<Long, HistoricalWaiter> _historicalWaiters = new LinkedHashMap<>();
	private boolean _ordinaryDeferredForHistory;
	private long _ordinaryTurnUntilNanos;
	private long _historicalOfferOpenedNanos;
	private long _nextHistoricalCapacityReportNanos;
	private long _historicalGrants;
	private long _historicalHandoverGrants;
	private long _historicalDormantReplaced;
	private long _historicalExpired;
	private long _historicalQueueFull;
	private long _ordinaryDeferred;
	private long _historicalReclaimQueued;
	private long _historicalReclaimDeferred;
	private long _lastReportedHistoricalGrants;
	private final PhantomProfileRepository _profileRepository;
	private final PhantomIdentityLeaseRegistry _identityRegistry;
	private final PhantomRetainedIdentityRecovery _retainedIdentityRecovery;
	private final PhantomMetrics _metrics;
	private final PhantomDiagnosticTrace _trace;
	private final int _maximumMaterialized;
	private final int _physicalCeiling;
	private volatile java.util.function.LongPredicate _softCleanupAdmission = _ -> true;
	private volatile PopulationAdmission _populationAdmission;
	private volatile int _dedicatedReservation;
	private volatile java.util.function.BiConsumer<MaterializationSnapshot, String> _beforeDematerialize = (_, _) -> { };

	public void installDematerializationTrace(java.util.function.BiConsumer<MaterializationSnapshot, String> trace)
	{ _beforeDematerialize = Objects.requireNonNull(trace); }
	public void installPopulationAdmission(PopulationAdmission admission) { _populationAdmission = Objects.requireNonNull(admission); }

	/** Reserve the configured continuous scout slots before scheduler admissions open. */
	public void installDedicatedReservation(int requested, int ordinaryTarget)
	{
		if ((requested <= 0) || (ordinaryTarget < 0) || (ordinaryTarget > _maximumMaterialized))
		{
			throw new IllegalArgumentException("Invalid dedicated reservation.");
		}
		synchronized (_stateMonitor)
		{
			if (!_activeByProfile.isEmpty() || _dedicatedReservation != 0)
			{
				throw new IllegalStateException("Dedicated reservation must precede materialization.");
			}
			_dedicatedReservation = Math.min(requested, Math.max(0, _maximumMaterialized - ordinaryTarget));
		}
	}

	@FunctionalInterface
	public interface PopulationAdmission
	{
		Runnable begin(long profileId, long scoutVersion, boolean historicalPreparation);
	}
	private org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission _execution;
	private final org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission _dedicatedExecution =
		new org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission(32);
	private volatile long _ordinaryCapacityPressureUntil;
	public void installExecutionAdmission(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission execution)
	{
		synchronized (_stateMonitor)
		{
			if (_state != ServiceState.NEW || _execution != null) { throw new IllegalStateException("Execution admission must bind before materialization starts."); }
			_execution = Objects.requireNonNull(execution);
		}
	}
	private final Semaphore _permits;
	private final Semaphore _nativeStatPermits = new Semaphore(2, true);
	private final ConcurrentHashMap<Long, Entry> _activeByProfile = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Integer, Entry> _activeByCharacter = new ConcurrentHashMap<>();
	private final Object _incidentMonitor = new Object();
	private final java.util.LinkedHashMap<String, CleanupIncidentArchiveEntry> _cleanupIncidents = new java.util.LinkedHashMap<>();
	private long _cleanupIncidentEvictions;
	private boolean _cleanupEvidenceIncomplete;
	private final FailureInjector _failureInjector;
	private final PhantomMaterializationLifecyclePort _lifecyclePort;
	private final long _actionDrainTimeoutMillis;
	private final long _shutdownTimeoutMillis;
	private volatile ServiceState _state = ServiceState.NEW;
	private boolean _requiresOffensiveShots;
	private DrainAttempt _drainAttempt;
	private boolean _cleanupDispatchInFlight;
	private long _controlStopDeadlineNanos;
	private boolean _controlStopClosingAdmissions;

	public PhantomMaterializationService(PhantomProfileRepository profileRepository, PhantomIdentityLeaseRegistry identityRegistry, PhantomMetrics metrics, PhantomDiagnosticTrace trace, int maximumMaterialized)
	{
		this(profileRepository, identityRegistry, metrics, trace, maximumMaterialized, FailureInjector.none(), PhantomMaterializationLifecyclePort.none(), PhantomMaterializedPlayer.DEFAULT_ACTION_DRAIN_TIMEOUT_MILLIS, MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS);
	}

	public PhantomMaterializationService(PhantomProfileRepository profileRepository, PhantomIdentityLeaseRegistry identityRegistry, PhantomMetrics metrics, PhantomDiagnosticTrace trace, int maximumMaterialized, PhantomMaterializationLifecyclePort lifecyclePort)
	{
		this(profileRepository, identityRegistry, metrics, trace, maximumMaterialized, FailureInjector.none(), lifecyclePort, PhantomMaterializedPlayer.DEFAULT_ACTION_DRAIN_TIMEOUT_MILLIS, MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS);
	}

	public PhantomMaterializationService(PhantomProfileRepository profileRepository, PhantomIdentityLeaseRegistry identityRegistry, PhantomMetrics metrics, PhantomDiagnosticTrace trace, int maximumMaterialized, int burstSlots, PhantomMaterializationLifecyclePort lifecyclePort)
	{
		this(profileRepository, identityRegistry, metrics, trace, maximumMaterialized, burstSlots, FailureInjector.none(), lifecyclePort, PhantomMaterializedPlayer.DEFAULT_ACTION_DRAIN_TIMEOUT_MILLIS, MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS);
	}

	public PhantomMaterializationService(PhantomProfileRepository profileRepository, PhantomIdentityLeaseRegistry identityRegistry, PhantomMetrics metrics, PhantomDiagnosticTrace trace, int maximumMaterialized, FailureInjector failureInjector, long actionDrainTimeoutMillis, long shutdownTimeoutMillis)
	{
		this(profileRepository, identityRegistry, metrics, trace, maximumMaterialized, failureInjector, PhantomMaterializationLifecyclePort.none(), actionDrainTimeoutMillis, shutdownTimeoutMillis);
	}

	public PhantomMaterializationService(PhantomProfileRepository profileRepository, PhantomIdentityLeaseRegistry identityRegistry, PhantomMetrics metrics, PhantomDiagnosticTrace trace, int maximumMaterialized, FailureInjector failureInjector, PhantomMaterializationLifecyclePort lifecyclePort, long actionDrainTimeoutMillis, long shutdownTimeoutMillis)
	{
		this(profileRepository, identityRegistry, metrics, trace, maximumMaterialized, 0, failureInjector, lifecyclePort, actionDrainTimeoutMillis, shutdownTimeoutMillis);
	}

	public PhantomMaterializationService(PhantomProfileRepository profileRepository, PhantomIdentityLeaseRegistry identityRegistry, PhantomMetrics metrics, PhantomDiagnosticTrace trace, int maximumMaterialized, int burstSlots, FailureInjector failureInjector, PhantomMaterializationLifecyclePort lifecyclePort, long actionDrainTimeoutMillis, long shutdownTimeoutMillis)
	{
		if ((maximumMaterialized < 1) || (maximumMaterialized > 10000))
		{
			throw new IllegalArgumentException("maximumMaterialized must be between 1 and 10000");
		}
		if (burstSlots < 0 || burstSlots > 9999 || maximumMaterialized + burstSlots > 10000)
		{
			throw new IllegalArgumentException("Soft target plus burst must fit10000 physical admissions.");
		}
		if (actionDrainTimeoutMillis <= 0)
		{
			throw new IllegalArgumentException("actionDrainTimeoutMillis must be positive");
		}
		if ((shutdownTimeoutMillis <= 0) || (shutdownTimeoutMillis > MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS))
		{
			throw new IllegalArgumentException("shutdownTimeoutMillis must be between 1 and 10000");
		}
		_profileRepository = Objects.requireNonNull(profileRepository, "profileRepository");
		_identityRegistry = Objects.requireNonNull(identityRegistry, "identityRegistry");
		_retainedIdentityRecovery = new PhantomRetainedIdentityRecovery(identityRegistry);
		_metrics = Objects.requireNonNull(metrics, "metrics");
		_trace = Objects.requireNonNull(trace, "trace");
		_maximumMaterialized = maximumMaterialized;
		_physicalCeiling = maximumMaterialized + burstSlots;
		_permits = new Semaphore(_physicalCeiling, true);
		_failureInjector = Objects.requireNonNull(failureInjector, "failureInjector");
		_lifecyclePort = Objects.requireNonNull(lifecyclePort, "lifecyclePort");
		_actionDrainTimeoutMillis = actionDrainTimeoutMillis;
		_shutdownTimeoutMillis = shutdownTimeoutMillis;
	}

	/** Composition-time native-only recheck, run at the admission seal without durable reads. */
	public void installSoftCleanupAdmission(java.util.function.LongPredicate admission)
	{
		synchronized (_stateMonitor)
		{
			if (!_activeByProfile.isEmpty() || _state == ServiceState.STOPPING || _state == ServiceState.STOPPED) { throw new IllegalStateException("Soft cleanup admission must precede materialization."); }
			_softCleanupAdmission = Objects.requireNonNull(admission);
		}
	}

	public void requireOffensiveShots()
	{
		synchronized (_stateMonitor)
		{
			if (_state != ServiceState.NEW) { throw new IllegalStateException("Shot policy must be bound before materialization starts."); }
			_requiresOffensiveShots = true;
		}
	}

	public boolean start()
	{
		synchronized (_stateMonitor)
		{
			if (_state == ServiceState.RUNNING)
			{
				return true;
			}
			if (_state != ServiceState.NEW)
			{
				return false;
			}
			_state = ServiceState.RUNNING;
			return true;
		}
	}

	public MaterializeResult materialize(long profileId)
	{
		return materialize(profileId, MaterializationPurpose.NORMAL, "");
	}

	public MaterializeResult materialize(long profileId, MaterializationPurpose purpose, String ownerClaim)
	{
		return materialize(profileId, purpose, ownerClaim, 0);
	}

	public MaterializeResult materialize(long profileId, MaterializationPurpose purpose, String ownerClaim, long scoutVersion)
	{
		if (profileId >= DEDICATED_KEY_BASE || purpose == MaterializationPurpose.DEDICATED_SCOUT) { return rejectMaterialization(ResultStatus.DEDICATED_SCOUT_FENCED); }
		if (scoutVersion < 0 || scoutVersion > 0 && purpose != MaterializationPurpose.NORMAL) { throw new IllegalArgumentException("Invalid scout admission version"); }
		final var admission = _populationAdmission;
		if (admission == null)
		{
			return scoutVersion == 0 ? materializeOwned(profileId, purpose, ownerClaim, 0, null) : rejectMaterialization(ResultStatus.POPULATION_ADMISSION_FENCED);
		}
		final var release = admission.begin(profileId, scoutVersion, purpose == MaterializationPurpose.HISTORICAL_BASELINE);
		if (release == null) { return rejectMaterialization(ResultStatus.POPULATION_ADMISSION_FENCED); }
		try { return materializeOwned(profileId, purpose, ownerClaim, scoutVersion, null); }
		finally { release.run(); }
	}

	public static long dedicatedScoutKey(int slot)
	{
		if (slot < 1 || slot > 32) { throw new IllegalArgumentException("Dedicated scout slot must be in 1..32."); }
		return DEDICATED_KEY_BASE + slot;
	}

	public org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Permit tryAcquireDedicatedScoutExecution(long key)
	{
		final var entry = _activeByProfile.get(key);
		return entry == null || !entry._dedicated || _state != ServiceState.RUNNING ? null : _dedicatedExecution.tryAcquireExclusiveIdle(key, dedicatedOwner(key));
	}

	private static org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef dedicatedOwner(long key)
	{
		return new org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef("execution.dedicated_scout", Long.toString(key));
	}

	private record DedicatedAdmission(PhantomDedicatedScoutRoster.Identity identity, org.l2jmobius.gameserver.model.Location seed,
		java.util.function.BooleanSupplier safeToSpawn, int ordinaryTarget) { }

	private record HistoricalWaiter(MaterializationPurpose purpose, String ownerClaim, long queuedAtNanos, long expiresAtNanos) { }
	private record NativeStatsAdmission(java.util.function.Function<Player, ResultStatus> refresh, java.util.function.BooleanSupplier beforeLoad, Runnable admitted) { }

	private int availableOrdinaryPermits()
	{
		final int available = _permits.availablePermits();
		return _dedicatedReservation == 0 ? available : Math.min(available, available + occupiedDedicatedSlots() - _dedicatedReservation);
	}

	private void expireHistoricalWaiters(long now)
	{
		final int count = _historicalWaiters.size();
		_historicalWaiters.values().removeIf(waiter -> now - waiter.expiresAtNanos() >= 0);
		_historicalExpired += count - _historicalWaiters.size();
	}

	private boolean recentlyAttempted(HistoricalWaiter waiter, long now)
	{
		return waiter.expiresAtNanos() - now > HISTORICAL_RETRY_LEASE_NANOS - HISTORICAL_RECENT_REQUEST_NANOS;
	}

	private long observeHistoricalOffer(long now, int available)
	{
		if (available <= 0 || _historicalWaiters.isEmpty() || ordinaryTurn(now))
		{
			_historicalOfferOpenedNanos = 0;
			return 0;
		}
		if (_historicalOfferOpenedNanos == 0) { _historicalOfferOpenedNanos = now; }
		return now - _historicalOfferOpenedNanos;
	}

	/** Used by the existing soft STORE scheduler only when the next ordinary permit is still needed. */
	public long historicalCapacityWaiter()
	{
		return historicalCapacityWaiter(_ -> true);
	}

	public long historicalCapacityWaiter(java.util.function.LongPredicate eligible)
	{
		final List<Long> candidates;
		synchronized (_stateMonitor)
		{
			final long now = System.nanoTime();
			if (!historicalNeedsOrdinaryPermit(now)) { return 0; }
			candidates = _historicalWaiters.entrySet().stream().filter(entry -> recentlyAttempted(entry.getValue(), now)).map(Map.Entry::getKey).toList();
		}
		// Population eligibility has its own monitor. Read it outside materialization admission.
		return candidates.stream().mapToLong(Long::longValue).filter(eligible).filter(this::hasHistoricalCapacityDemand).findFirst().orElse(0);
	}

	/** STORE can proceed for its original requester even if another eligible waiter now has first refusal. */
	public boolean hasHistoricalCapacityDemand(long profileId)
	{
		synchronized (_stateMonitor)
		{
			final long now = System.nanoTime();
			if (!historicalNeedsOrdinaryPermit(now)) { return false; }
			final HistoricalWaiter waiter = _historicalWaiters.get(profileId);
			return waiter != null && recentlyAttempted(waiter, now);
		}
	}

	private boolean historicalNeedsOrdinaryPermit(long now)
	{
		if (_state != ServiceState.RUNNING || _historicalWaiters.isEmpty()) { return false; }
		expireHistoricalWaiters(now);
		final int available = availableOrdinaryPermits();
		observeHistoricalOffer(now, available);
		return !_historicalWaiters.isEmpty() && available <= 0 && !ordinaryTurn(now);
	}

	private boolean ordinaryTurn(long now)
	{
		return _ordinaryTurnUntilNanos != 0 && _ordinaryTurnUntilNanos - now > 0;
	}

	private boolean tryAcquireOrdinaryPermit(long profileId, MaterializationPurpose purpose, String ownerClaim)
	{
		final long now = System.nanoTime();
		final int available = availableOrdinaryPermits();
		expireHistoricalWaiters(now);
		final long offerAge = observeHistoricalOffer(now, available);
		if (purpose == MaterializationPurpose.NORMAL)
		{
			if (available == 1 && !_historicalWaiters.isEmpty() && !ordinaryTurn(now) && offerAge < HISTORICAL_OFFER_NANOS)
			{
				_ordinaryDeferredForHistory = true;
				_ordinaryDeferred++;
				return false;
			}
			if (available <= 0 || !_permits.tryAcquire()) { return false; }
			if (available == 1) { _historicalOfferOpenedNanos = 0; }
			_ordinaryDeferredForHistory = false;
			_ordinaryTurnUntilNanos = 0;
			return true;
		}

		HistoricalWaiter previous = _historicalWaiters.get(profileId);
		if (previous != null && (previous.purpose() != purpose || !previous.ownerClaim().equals(ownerClaim)))
		{
			_historicalWaiters.remove(profileId);
			previous = null;
		}
		final boolean waited = !_historicalWaiters.isEmpty() && _historicalWaiters.firstEntry().getKey() == profileId;
		final boolean hasWaiters = !_historicalWaiters.isEmpty();
		// The oldest gets first refusal. A live contender may use the slot if the head is between worker turns.
		if (available > 0 && (available > 1 || !ordinaryTurn(now) && (!hasWaiters || waited || offerAge >= HISTORICAL_HEAD_START_NANOS))
			&& _permits.tryAcquire())
		{
			if (available == 1) { _historicalOfferOpenedNanos = 0; }
			_historicalWaiters.remove(profileId);
			if (hasWaiters)
			{
				_historicalGrants++;
				if (!waited) { _historicalHandoverGrants++; }
				if (_ordinaryDeferredForHistory)
				{
					_ordinaryTurnUntilNanos = now + ORDINARY_TURN_NANOS;
					_ordinaryDeferredForHistory = false;
				}
			}
			return true;
		}
		if (previous == null && _historicalWaiters.size() >= MAXIMUM_HISTORICAL_WAITERS)
		{
			final var entries = _historicalWaiters.values().iterator();
			while (entries.hasNext())
			{
				if (!recentlyAttempted(entries.next(), now))
				{
					entries.remove();
					_historicalDormantReplaced++;
					break;
				}
			}
		}
		if (_historicalWaiters.size() < MAXIMUM_HISTORICAL_WAITERS || previous != null)
		{
			_historicalWaiters.put(profileId, new HistoricalWaiter(purpose, ownerClaim, previous == null ? now : previous.queuedAtNanos(),
				now + HISTORICAL_RETRY_LEASE_NANOS));
		}
		else { _historicalQueueFull++; }
		return false;
	}

	/** Summarize actual admissions and scheduler observations without requesting an observer or querying SQL. */
	public void reportHistoricalCapacity(long waiter, boolean reclamationQueued)
	{
		final String report;
		synchronized (_stateMonitor)
		{
			if (waiter > 0)
			{
				if (reclamationQueued) { _historicalReclaimQueued++; }
				else { _historicalReclaimDeferred++; }
			}
			final long now = System.nanoTime();
			if ((_historicalWaiters.isEmpty() && _historicalGrants == _lastReportedHistoricalGrants)
				|| (_nextHistoricalCapacityReportNanos != 0 && now - _nextHistoricalCapacityReportNanos < 0)) { return; }
			_nextHistoricalCapacityReportNanos = now + TimeUnit.SECONDS.toNanos(30);
			_lastReportedHistoricalGrants = _historicalGrants;
			final var oldest = _historicalWaiters.firstEntry();
			final long ageMillis = oldest == null ? 0 : TimeUnit.NANOSECONDS.toMillis(now - oldest.getValue().queuedAtNanos());
			final long offerMillis = _historicalOfferOpenedNanos == 0 ? 0 : TimeUnit.NANOSECONDS.toMillis(now - _historicalOfferOpenedNanos);
			report = "phantom.historical.capacity waiting=" + _historicalWaiters.size() + " oldestProfile=" + (oldest == null ? 0 : oldest.getKey())
				+ " oldestWaitMillis=" + ageMillis + " needsOrdinaryPermit=" + (waiter > 0) + " offerMillis=" + offerMillis + " ordinaryTurn=" + ordinaryTurn(now)
				+ " queuedStore=" + _historicalReclaimQueued + " noEligibleOrReadyStore=" + _historicalReclaimDeferred
				+ " ordinaryDeferred=" + _ordinaryDeferred + " granted=" + _historicalGrants + " handoverGranted=" + _historicalHandoverGrants
				+ " expired=" + _historicalExpired + " dormantReplaced=" + _historicalDormantReplaced + " queueFull=" + _historicalQueueFull;
		}
		System.getLogger(PhantomMaterializationService.class.getName()).log(System.Logger.Level.INFO, report);
	}

	public MaterializeResult materializeDedicatedScout(PhantomDedicatedScoutRoster roster, PhantomDedicatedScoutRoster.Identity identity,
		org.l2jmobius.gameserver.model.Location seed, java.util.function.BooleanSupplier safeToSpawn, int ordinaryTarget, long assignmentVersion)
	{
		if (assignmentVersion <= 0 || ordinaryTarget < 0 || seed.getInstanceId() != 0 || !safeToSpawn.getAsBoolean())
		{
			return rejectMaterialization(ResultStatus.DEDICATED_SCOUT_FENCED);
		}
		try { roster.verify(identity); }
		catch (java.sql.SQLException | RuntimeException failure) { return rejectMaterialization(ResultStatus.DEDICATED_SCOUT_FENCED); }
		return materializeOwned(dedicatedScoutKey(identity.slot()), MaterializationPurpose.DEDICATED_SCOUT, "dedicated_scout",
			assignmentVersion, new DedicatedAdmission(identity, seed, safeToSpawn, ordinaryTarget));
	}

	private MaterializeResult materializeOwned(long profileId, MaterializationPurpose purpose, String ownerClaim, long scoutVersion, DedicatedAdmission dedicated)
	{
		return materializeOwned(profileId, purpose, ownerClaim, scoutVersion, dedicated, null);
	}

	/** Take the same profile and character ownership as a native lifetime, with separate capacity. */
	public ResultStatus refreshNativeStats(long profileId, String ownerClaim, java.util.function.Function<Player, ResultStatus> terminalRefresh,
		java.util.function.BooleanSupplier beforeLoad, Runnable admitted)
	{
		if (profileId >= DEDICATED_KEY_BASE) { return ResultStatus.NATIVE_STATS_UNSUPPORTED; }
		return materializeOwned(profileId, MaterializationPurpose.HISTORICAL_BASELINE, ownerClaim, 0, null,
			new NativeStatsAdmission(Objects.requireNonNull(terminalRefresh), Objects.requireNonNull(beforeLoad), Objects.requireNonNull(admitted))).status();
	}

	public ResultStatus resumeNativeStats(long profileId)
	{
		final Entry entry = _activeByProfile.get(profileId);
		if (entry == null || !entry._nativeStatPermitHeld) { return ResultStatus.NOT_ACTIVE; }
		if (_state != ServiceState.RUNNING || entry._materializationCompletion.getCount() != 0) { return ResultStatus.CLEANUP_PENDING; }
		return cleanupEntry(entry, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(_actionDrainTimeoutMillis), false).status();
	}

	private MaterializeResult materializeOwned(long profileId, MaterializationPurpose purpose, String ownerClaim, long scoutVersion, DedicatedAdmission dedicated,
		NativeStatsAdmission nativeStats)
	{
		Objects.requireNonNull(purpose, "purpose");
		ownerClaim = Objects.requireNonNullElse(ownerClaim, "");
		if (((purpose == MaterializationPurpose.NORMAL) && !ownerClaim.isEmpty()) || ((purpose != MaterializationPurpose.NORMAL) && ownerClaim.isBlank()))
		{
			throw new IllegalArgumentException("Invalid materialization purpose claim.");
		}
		if (profileId <= 0)
		{
			throw new IllegalArgumentException("profileId must be positive");
		}
		if (nativeStats == null)
		{
			_metrics.recordMaterializationRequested();
			_trace.record("mat.request." + profileId);
		}
		if (_state != ServiceState.RUNNING)
		{
			return rejectMaterialization(ResultStatus.SERVICE_NOT_RUNNING);
		}

		final int characterObjectId;
		if (dedicated != null)
		{
			characterObjectId = dedicated.identity().objectId();
		}
		else
		{
			final PhantomProfile profile;
			try
			{
				final Optional<PhantomProfile> found = _profileRepository.find(profileId);
				if (found.isEmpty())
				{
					return rejectMaterialization(ResultStatus.PROFILE_NOT_FOUND);
				}
				profile = found.get();
			}
			catch (RuntimeException e)
			{
				return rejectMaterialization(ResultStatus.PROFILE_READ_FAILED);
			}
			if (profile.characterObjectId() == null)
			{
				return rejectMaterialization(ResultStatus.PROFILE_UNLINKED);
			}

			characterObjectId = profile.characterObjectId();
		}
		final var port = dedicated == null && nativeStats == null ? _lifecyclePort : PhantomMaterializationLifecyclePort.none();
		final MaterializationLifecycleAttempt lifecycleAttempt = new MaterializationLifecycleAttempt(port, profileId, characterObjectId);
		try
		{
			port.beforeMaterialize(profileId, characterObjectId, purpose, ownerClaim);
		}
		catch (PhantomMaterializationLifecyclePort.AdmissionRejectedException exception)
		{
			final String reason = Objects.requireNonNullElse(exception.getMessage(), "admission.rejected");
			org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder.getInstance().record(profileId, "MATERIALIZE_ADMISSION_REJECT", purpose.name(), "CATCHUP_FENCED", reason.substring(0, Math.min(reason.length(), 192)), characterObjectId, 0, 0);
			abortPreserving(lifecycleAttempt, exception);
			return rejectMaterialization(ResultStatus.CATCHUP_FENCED);
		}
		catch (RuntimeException exception)
		{
			abortPreserving(lifecycleAttempt, exception);
			return rejectMaterialization(ResultStatus.BACKGROUND_RECONCILIATION_BLOCKED);
		}
		catch (Error error)
		{
			abortPreserving(lifecycleAttempt, error);
			throw error;
		}
		Entry ownedEntry = null;
		Throwable primaryFailure = null;
		try
		{
		final PhantomMaterializedPlayer.LifecycleSupport lifecycleSupport = new PhantomMaterializedPlayer.LifecycleSupport()
		{
			@Override
			public void afterPlayerLoad(Player player)
			{
				if (dedicated != null)
				{
					if (!dedicated.identity().accountName().equals(player.getAccountName()) || !dedicated.identity().characterName().equals(player.getName())
						|| player.getAccessLevel().isGm() || !player.isDedicatedGeoScout() || player.getClan() != null || player.isInParty() || player.isInStoreMode())
					{
						throw new IllegalStateException("Dedicated scout native identity changed.");
					}
				}
				else if (_requiresOffensiveShots && player.getNativeWorkOwner() instanceof PhantomNativeWorkScope scope) { scope.requireOffensiveShots(true); }
				port.afterPlayerLoad(profileId, player);
			}

			@Override
			public void beforeWorldSpawn(Player player)
			{
				if (dedicated != null && (!dedicated.safeToSpawn().getAsBoolean() || !dedicatedWorldCapacity(dedicated.ordinaryTarget())))
				{
					throw new PhantomMaterializationLifecyclePort.AdmissionRejectedException("Dedicated scout seed or World capacity changed.");
				}
				port.beforeWorldSpawn(profileId, player);
			}

			@Override
			public void beforeStore(Player player)
			{
				port.beforeStore(profileId, player);
			}

			@Override
			public void afterStore(Player player)
			{
				port.afterStore(profileId, player);
			}
		};
		final Entry entry = new Entry(profileId, characterObjectId, scoutVersion, dedicated != null, new PhantomMaterializedPlayer(
			characterObjectId,
			_identityRegistry,
			new HeadlessPlayerOutboundSession(16, 128),
			_failureInjector,
			lifecycleSupport,
			_actionDrainTimeoutMillis, dedicated == null ? null : dedicated.seed(), dedicated == null ? null : dedicated.identity()));
		ownedEntry = entry;
		final var execution = dedicated == null ? _execution : _dedicatedExecution;
		if (execution != null) { entry._materializedPlayer.installExecutionAdmission(profileId, execution); }
		if (nativeStats != null) { entry._materializedPlayer.installNativeStatsRefresh(nativeStats.refresh(), nativeStats.beforeLoad()); }

		synchronized (_stateMonitor)
		{
			if (_state != ServiceState.RUNNING)
			{
				return rejectMaterialization(ResultStatus.SERVICE_NOT_RUNNING);
			}
			if (dedicated != null && (dedicatedCapacity(dedicated.ordinaryTarget()) <= occupiedDedicatedSlots()
				|| !dedicatedWorldCapacity(dedicated.ordinaryTarget()) || ordinaryCapacityPressure()))
			{
				return rejectMaterialization(ResultStatus.CAPACITY_REACHED);
			}
			if (_activeByProfile.putIfAbsent(profileId, entry) != null)
			{
				return rejectMaterialization(ResultStatus.ALREADY_ACTIVE);
			}
			if (_activeByCharacter.putIfAbsent(characterObjectId, entry) != null)
			{
				_activeByProfile.remove(profileId, entry);
				return rejectMaterialization(ResultStatus.CHARACTER_ALREADY_ACTIVE);
			}
			final boolean admitted = nativeStats != null ? _nativeStatPermits.tryAcquire()
				: dedicated == null ? tryAcquireOrdinaryPermit(profileId, purpose, ownerClaim) : _permits.tryAcquire();
			if (!admitted)
			{
				if (purpose == MaterializationPurpose.NORMAL && _dedicatedReservation == 0 && _permits.availablePermits() == 0
					&& occupiedDedicatedSlots() > 0) { _ordinaryCapacityPressureUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(15); }
				_activeByCharacter.remove(characterObjectId, entry);
				_activeByProfile.remove(profileId, entry);
				return rejectMaterialization(nativeStats == null ? ResultStatus.CAPACITY_REACHED : ResultStatus.NATIVE_STATS_BUSY);
			}
			entry._permitHeld = nativeStats == null;
			entry._nativeStatPermitHeld = nativeStats != null;
		}
		if (dedicated != null)
		{
			_dedicatedExecution.publish(profileId, dedicated.identity().version(),
				org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.initial(dedicatedOwner(profileId)));
		}

		final boolean shutdownRequested;
		synchronized (entry) { shutdownRequested = (_state != ServiceState.RUNNING) || entry._shutdownRequested; }
		if (shutdownRequested)
		{
			releaseStoredEntry(entry);
			return rejectMaterialization(ResultStatus.SERVICE_NOT_RUNNING);
		}

		final OwnerSnapshot owner = _identityRegistry.getOwnerSnapshot(characterObjectId);
		if (dedicated == null && nativeStats == null && (owner != null) && (owner.ownerKind() == OwnerKind.REAL_LOGIN) && (owner.state() == OwnerState.RETAINED))
		{
			final PhantomRetainedIdentityRecovery.Result recovery = recoverRetainedIdentityInternal(characterObjectId);
			if (!recovery.recovered())
			{
				releaseStoredEntry(entry);
				return rejectMaterialization(ResultStatus.RETAINED_IDENTITY_NOT_RECOVERABLE);
			}
		}
		else if (owner != null)
		{
			releaseStoredEntry(entry);
			return rejectMaterialization(ResultStatus.IDENTITY_BUSY);
		}

		try
		{
			if (nativeStats != null) { nativeStats.admitted().run(); }
			entry._materializedPlayer.materialize();
			if (nativeStats != null)
			{
				entry._materializedPlayer.cleanup();
				return new MaterializeResult(entry._materializedPlayer.nativeStatsResult(), null);
			}
			synchronized (entry) { entry._countedActive = true; }
			_metrics.recordMaterializationSucceeded();
			_trace.record("mat.success." + profileId);
			lifecycleAttempt.succeed();
			final var materialized = snapshot(entry);
			org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder.getInstance().record(profileId, "MATERIALIZE_SUCCESS", purpose.name(), materialized.worldPresent() ? "WORLD" : "PRE_WORLD", "", characterObjectId, materialized.materializedAtNanos(), 0);
			return new MaterializeResult(ResultStatus.SUCCESS, materialized);
		}
		catch (RuntimeException | Error e)
		{
			primaryFailure = e;
			archiveCleanupIncident(entry);
			final boolean retained = entry._materializedPlayer.snapshot().state() != State.STORED;
			if (!retained) { releaseStoredEntry(entry); }
			else { _metrics.recordMaterializationFailureRetained(); }
			if (!retained && nativeStats != null && e instanceof Player.NativeStatsUnsupported)
			{
				return new MaterializeResult(ResultStatus.NATIVE_STATS_UNSUPPORTED, null);
			}
			if (!retained && e instanceof PhantomMaterializationLifecyclePort.AdmissionRejectedException)
			{
				return rejectMaterialization(dedicated == null ? ResultStatus.CATCHUP_FENCED : ResultStatus.DEDICATED_SCOUT_FENCED);
			}
			if (e instanceof MaterializationException materializationFailure)
			{
				final ResultStatus status = switch (materializationFailure.failure())
				{
					case IDENTITY_BUSY -> ResultStatus.IDENTITY_BUSY;
					case WORLD_PLAYER_IDENTITY_BUSY -> ResultStatus.WORLD_PLAYER_IDENTITY_BUSY;
					case WORLD_OBJECT_IDENTITY_BUSY -> ResultStatus.WORLD_OBJECT_IDENTITY_BUSY;
					case AUTOSAVE_IDENTITY_BUSY -> ResultStatus.AUTOSAVE_IDENTITY_BUSY;
					case WORLD_REGISTRATION_MISMATCH -> ResultStatus.WORLD_REGISTRATION_MISMATCH;
					default -> null;
				};
				if (status != null) { return rejectMaterialization(status, retained ? snapshot(entry) : null); }
			}
			_metrics.recordMaterializationRejected();
			if (e instanceof Error error) { throw error; }
			return new MaterializeResult(retained ? ResultStatus.MATERIALIZATION_FAILED_RETAINED : ResultStatus.MATERIALIZATION_FAILED_CLEAN, retained ? snapshot(entry) : null);
		}
		}
		catch (RuntimeException | Error failure)
		{
			primaryFailure = failure;
			throw failure;
		}
		finally
		{
			Throwable terminalFailure = primaryFailure;
			try
			{
				if (primaryFailure == null) { lifecycleAttempt.abortUnlessCompleted(); }
				else { abortPreserving(lifecycleAttempt, primaryFailure); }
			}
			catch (RuntimeException | Error failure)
			{
				terminalFailure = failure;
				throw failure;
			}
			finally
			{
				if (ownedEntry != null)
				{
					// Terminal native abort and lifecycle hooks precede cleanup admission and permit reuse.
					synchronized (ownedEntry) { ownedEntry._materializationThread = null; }
					ownedEntry._materializationCompletion.countDown();
					try { releaseStoredEntry(ownedEntry); }
					catch (RuntimeException | Error failure)
					{
						if (terminalFailure == null) { throw failure; }
						if (terminalFailure != failure) { terminalFailure.addSuppressed(failure); }
					}
				}
			}
		}
	}

	private static void abortPreserving(MaterializationLifecycleAttempt attempt, Throwable primary)
	{
		try { attempt.abortUnlessCompleted(); }
		catch (RuntimeException | Error secondary)
		{
			if (primary != secondary) { primary.addSuppressed(secondary); }
		}
	}

	public DematerializeResult dematerialize(long profileId)
	{
		return cleanup(profileId, false);
	}

	/** Exact selection only; a busy lifetime remains healthy and keeps its occupied permit. */
	public DematerializeResult dematerializeIfCurrent(long profileId, long expectedEpoch)
	{
		if (profileId <= 0) { throw new IllegalArgumentException("profileId must be positive"); }
		if (_state != ServiceState.RUNNING) { return new DematerializeResult(ResultStatus.SERVICE_NOT_RUNNING, null); }
		final Entry entry = _activeByProfile.get(profileId);
		if (entry == null) { return new DematerializeResult(ResultStatus.NOT_ACTIVE, null); }
		synchronized (entry)
		{
			if (expectedEpoch == 0 || _activeByProfile.get(profileId) != entry || entry._released || entry._cleanupInProgress
				|| entry._controlCleanupQueued || entry._materializationCompletion.getCount() != 0)
			{
				return new DematerializeResult(ResultStatus.SOFT_RECLAIM_DEFERRED, snapshot(entry));
			}
			entry._cleanupInProgress = true;
		}
		final DematerializeResult result;
		try
		{
			traceDematerialization(entry, "soft_reclamation");
			if (!entry._materializedPlayer.tryPrepareSoftCleanup(expectedEpoch, () -> _softCleanupAdmission.test(profileId)))
			{
				return new DematerializeResult(ResultStatus.SOFT_RECLAIM_DEFERRED, snapshot(entry));
			}
			// Ordinary terminal drain/store/delete runs after the Entry and native admission locks are released.
			result = performCleanupEntry(entry, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(_actionDrainTimeoutMillis));
		}
		finally { synchronized (entry) { entry._cleanupInProgress = false; } }
		if (result.status() == ResultStatus.CLEANUP_FAILED_RETAINED) { registerDrainRetry(entry); }
		return result;
	}

	/** One exact Entry control continuation; polling never waits for native work. */
	public DematerializeResult requestDematerialize(long profileId)
	{
		return requestDematerialize(profileId, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(_actionDrainTimeoutMillis));
	}

	public DematerializeResult requestDematerialize(long profileId, long deadlineNanos)
	{
		final Entry entry = _activeByProfile.get(profileId);
		if (entry == null) { return new DematerializeResult(ResultStatus.NOT_ACTIVE, null); }
		return requestCleanup(entry, deadlineNanos, false);
	}

	/** An accepted recovery may request STORE only for the lifetime that returned. */
	public DematerializeResult requestDematerialize(long profileId, int objectId, long epoch, long deadlineNanos)
	{
		final Entry entry = _activeByProfile.get(profileId);
		if (entry == null || entry._characterObjectId != objectId || entry._materializedPlayer.snapshot().materializedAtNanos() != epoch)
		{
			return new DematerializeResult(ResultStatus.NOT_ACTIVE, null);
		}
		return requestCleanup(entry, deadlineNanos, false);
	}

	private DematerializeResult requestCleanup(Entry entry, long deadlineNanos, boolean shutdown)
	{
		synchronized (entry)
		{
			if (entry._released) { return new DematerializeResult(ResultStatus.NOT_ACTIVE, null); }
			if (shutdown) { entry._shutdownRequested = true; }
			if (entry._controlCleanupResult != null) { return entry._controlCleanupResult; }
			if (entry._controlCleanupQueued || entry._cleanupInProgress || (entry._materializationCompletion.getCount() != 0)) { return new DematerializeResult(ResultStatus.CLEANUP_PENDING, snapshot(entry)); }
		}
		try
		{
			traceDematerialization(entry, shutdown ? "shutdown_control_cleanup" : "control_cleanup");
			if (!entry._materializedPlayer.prepareCleanupDrain()) { return new DematerializeResult(ResultStatus.CLEANUP_PENDING, snapshot(entry)); }
		}
		catch (RuntimeException failure)
		{
			synchronized (entry)
			{
				if (entry._released || _activeByProfile.get(entry._profileId) != entry) { return new DematerializeResult(ResultStatus.NOT_ACTIVE, null); }
				if (entry._controlCleanupQueued || entry._cleanupInProgress) { return new DematerializeResult(ResultStatus.CLEANUP_PENDING, snapshot(entry)); }
			}
			archiveCleanupIncident(entry);
			return new DematerializeResult(ResultStatus.CLEANUP_FAILED_RETAINED, snapshot(entry));
		}
		synchronized (_stateMonitor)
		{
			synchronized (entry)
			{
				if (entry._released) { return new DematerializeResult(ResultStatus.NOT_ACTIVE, null); }
				if (_state == ServiceState.FAILED || System.nanoTime() >= deadlineNanos) { return new DematerializeResult(ResultStatus.CLEANUP_FAILED_RETAINED, snapshot(entry)); }
				// Cleanup waits for earned callbacks on this same instant executor. Leave workers for those callbacks.
				if (_cleanupDispatchInFlight || entry._controlCleanupQueued || entry._cleanupInProgress || (!shutdown && _state == ServiceState.STOPPING)) { return new DematerializeResult(ResultStatus.CLEANUP_PENDING, snapshot(entry)); }
				_cleanupDispatchInFlight = true;
				entry._controlCleanupQueued = true;
			}
		}
		try
		{
			ThreadPool.executeOrThrow(() ->
			{
				DematerializeResult result = null;
				try
				{
					if (_activeByProfile.get(entry._profileId) == entry) { result = cleanupEntry(entry, deadlineNanos, entry._shutdownRequested); }
				}
				finally
				{
					final long continueDeadline;
					synchronized (_stateMonitor)
					{
						synchronized (entry) { entry._controlCleanupResult = result; entry._controlCleanupQueued = false; }
						if (_state == ServiceState.STOPPING && (result == null || result.status() == ResultStatus.CLEANUP_FAILED_RETAINED)) { _state = ServiceState.FAILED; }
						_cleanupDispatchInFlight = false;
						continueDeadline = _state == ServiceState.STOPPING ? _controlStopDeadlineNanos : 0;
					}
					// Publish the next body outside all monitors, retaining the first STOP deadline.
					if (continueDeadline != 0) { requestShutdown(continueDeadline); }
				}
			});
		}
		catch (RuntimeException | Error failure)
		{
			synchronized (_stateMonitor)
			{
				synchronized (entry) { entry._controlCleanupQueued = false; }
				_cleanupDispatchInFlight = false;
				if (_state == ServiceState.STOPPING) { _state = ServiceState.FAILED; }
			}
			if (failure instanceof Error error) { throw error; }
			return new DematerializeResult(ResultStatus.CLEANUP_FAILED_RETAINED, snapshot(entry));
		}
		return new DematerializeResult(ResultStatus.CLEANUP_PENDING, snapshot(entry));
	}

	/** Uses the caller's single monotonic lifecycle deadline; no executor wait here. */
	public String cleanupBlockers()
	{
		return "count=" + _activeByProfile.size() + ":owners=" + sortedEntries().stream().limit(8).map(entry ->
		{
			final var value = snapshot(entry);
			return value.profileId() + "/" + value.characterObjectId() + "/" + value.materializedAtNanos() + "/" + value.state()
				+ "/" + value.cleanupPhase() + "/actions=" + value.admittedActionCount() + "/failure=" + value.cleanupFailureClass();
		}).toList();
	}

	public boolean failedCleanupReady()
	{
		return sortedEntries().stream().allMatch(entry -> entry._materializationCompletion.getCount() == 0 && !entry._cleanupInProgress && !entry._controlCleanupQueued && entry._materializedPlayer.terminalCleanupReady());
	}

	public void retainFailedShutdown()
	{
		synchronized (_stateMonitor) { if (_state != ServiceState.STOPPED) { _state = ServiceState.FAILED; } }
	}

	public ShutdownResult requestShutdown(long deadlineNanos)
	{
		final boolean closeAdmissions;
		synchronized (_stateMonitor)
		{
			if ((_state == ServiceState.STOPPED) || (_state == ServiceState.NEW)) { _state = ServiceState.STOPPED; return new ShutdownResult(_state, List.of()); }
			if (_state == ServiceState.FAILED) { return new ShutdownResult(_state, failedProfileIds()); }
			if (_controlStopClosingAdmissions) { return new ShutdownResult(ServiceState.STOPPING, List.of()); }
			closeAdmissions = _controlStopDeadlineNanos == 0;
			if (closeAdmissions)
			{
				_controlStopDeadlineNanos = _drainAttempt == null ? deadlineNanos : Math.min(deadlineNanos, _drainAttempt._deadlineNanos);
				_controlStopClosingAdmissions = true;
			}
			_state = ServiceState.STOPPING;
		}
		final List<Entry> entries = sortedEntries();
		boolean failed = System.nanoTime() >= _controlStopDeadlineNanos;
		// Close every admission before serial dispatch; a pending actor must not keep producing work.
		try
		{
			if (closeAdmissions) for (Entry entry : entries)
			{
				synchronized (entry)
				{
					entry._shutdownRequested = true;
					if (entry._released || entry._controlCleanupQueued || entry._cleanupInProgress || entry._retryRegistered) { continue; }
				}
				try { if (entry._materializationCompletion.getCount() == 0) { entry._materializedPlayer.prepareCleanupDrain(); } }
				catch (RuntimeException failure)
				{
					synchronized (entry) { if (entry._released || _activeByProfile.get(entry._profileId) != entry) { continue; } }
					archiveCleanupIncident(entry); failed = true;
				}
			}
		}
		finally { if (closeAdmissions) { synchronized (_stateMonitor) { if (failed) { _state = ServiceState.FAILED; } _controlStopClosingAdmissions = false; } } }
		if (!failed)
		{
			for (Entry entry : entries)
			{
				final var result = requestCleanup(entry, _controlStopDeadlineNanos, true);
				if (result.status() == ResultStatus.CLEANUP_FAILED_RETAINED) { failed = true; break; }
				if (result.status() == ResultStatus.CLEANUP_PENDING) { break; }
			}
		}
		synchronized (_stateMonitor)
		{
			_state = failed || _state == ServiceState.FAILED ? ServiceState.FAILED : _activeByProfile.isEmpty() ? ServiceState.STOPPED : ServiceState.STOPPING;
			return new ShutdownResult(_state, failedProfileIds());
		}
	}

	public DematerializeResult retryCleanup(long profileId)
	{
		return cleanup(profileId, false);
	}

	private DematerializeResult cleanup(long profileId, boolean shutdown)
	{
		if (profileId <= 0)
		{
			throw new IllegalArgumentException("profileId must be positive");
		}
		if (!shutdown && (_state != ServiceState.RUNNING))
		{
			return new DematerializeResult(ResultStatus.SERVICE_NOT_RUNNING, null);
		}
		final Entry entry = _activeByProfile.get(profileId);
		if (entry == null)
		{
			return new DematerializeResult(ResultStatus.NOT_ACTIVE, null);
		}
		return cleanupEntry(entry, System.nanoTime() + (_actionDrainTimeoutMillis * 1_000_000L), shutdown);
	}

	private DematerializeResult cleanupEntry(Entry entry, long deadlineNanos, boolean shutdown)
	{
		synchronized (entry)
		{
			if (shutdown) { entry._shutdownRequested = true; }
			if (entry._released) { return new DematerializeResult(ResultStatus.NOT_ACTIVE, null); }
			if (entry._cleanupInProgress) { return new DematerializeResult(ResultStatus.CLEANUP_FAILED_RETAINED, snapshot(entry)); }
			entry._cleanupInProgress = true;
		}
		final DematerializeResult result;
		try
		{
			if (awaitMaterialization(entry, deadlineNanos))
			{
				traceDematerialization(entry, shutdown ? "shutdown_cleanup" : "synchronous_dematerialize");
				result = performCleanupEntry(entry, deadlineNanos);
			}
			else { result = new DematerializeResult(ResultStatus.CLEANUP_FAILED_RETAINED, snapshot(entry)); }
		}
		finally { synchronized (entry) { entry._cleanupInProgress = false; } }
		if (result.status() == ResultStatus.CLEANUP_FAILED_RETAINED) { registerDrainRetry(entry); }
		return result;
	}

	private void traceDematerialization(Entry entry, String reason)
	{
		if (entry._dedicated) { return; }
		try
		{
			final var current = snapshot(entry);
			if (current.worldPresent() && current.actionAdmissionOpen()) { _beforeDematerialize.accept(current, reason); }
		}
		catch (RuntimeException ignored) { /* Observation cannot veto the lifecycle boundary. */ }
	}

	private static boolean awaitMaterialization(Entry entry, long deadlineNanos)
	{
		if (entry._materializationCompletion.getCount() == 0) { return true; }
		if (entry._materializationThread == Thread.currentThread()) { return false; }
		final long remainingNanos = deadlineNanos - System.nanoTime();
		if (remainingNanos <= 0) { return false; }
		try { return entry._materializationCompletion.await(remainingNanos, TimeUnit.NANOSECONDS); }
		catch (InterruptedException failure) { Thread.currentThread().interrupt(); return false; }
	}

	private DematerializeResult performCleanupEntry(Entry entry, long deadlineNanos)
	{
			if (entry._cleanupStartedAtNanos == 0) { entry._cleanupStartedAtNanos = System.nanoTime(); }
			try
			{
				entry._materializedPlayer.cleanup(deadlineNanos);
			}
			catch (RuntimeException | Error e)
			{
				archiveCleanupIncident(entry);
				if (entry._materializedPlayer.snapshot().state() == State.STORED)
				{
					releaseStoredEntry(entry);
					if (e instanceof Error error) { throw error; }
					return new DematerializeResult(ResultStatus.SUCCESS, null);
				}
				_metrics.recordCleanupFailureRetained();
				_trace.record("cleanup.failed." + entry._profileId);
				if (e instanceof Error error) { throw error; }
				return new DematerializeResult(ResultStatus.CLEANUP_FAILED_RETAINED, snapshot(entry));
			}

			releaseStoredEntry(entry);
			_trace.record("cleanup.success." + entry._profileId);
			return new DematerializeResult(ResultStatus.SUCCESS, null);
	}

	private void registerDrainRetry(Entry entry)
	{
		final PhantomNativeWorkScope scope = entry._materializedPlayer.retryableDrainScope();
		if (scope == null) { return; }
		synchronized (entry)
		{
			if (entry._released || entry._retryRegistered || (entry._automaticCleanupAttempts >= 2) || (_activeByProfile.get(entry._profileId) != entry)) { return; }
			entry._retryRegistered = true;
		}
		scope.onQuiescent(() ->
		{
			synchronized (entry)
			{
				if (entry._released || (entry._automaticCleanupAttempts >= 2)) { entry._retryRegistered = false; return; }
				entry._automaticCleanupAttempts++;
			}
			// The ordinary scheduler publishes the control body. Never use strict inline fallback here.
			final var future = ThreadPool.schedule(() ->
			{
				synchronized (entry) { entry._retryRegistered = false; }
				if ((_activeByProfile.get(entry._profileId) != entry) || (entry._materializedPlayer.retryableDrainScope() != scope) || (scope.outstanding() != 0)) { return; }
				cleanupEntry(entry, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(_actionDrainTimeoutMillis), entry._shutdownRequested);
			}, 0);
			if (future == null)
			{
				synchronized (entry) { entry._retryRegistered = false; }
				_trace.record("cleanup.retry.submit.failed." + entry._profileId);
			}
		});
	}

	private void releaseStoredEntry(Entry entry)
	{
		archiveCleanupIncident(entry);
		synchronized (entry)
		{
			if (entry._released || (entry._materializationCompletion.getCount() != 0) || (entry._materializedPlayer.snapshot().state() != State.STORED))
			{
				return;
			}
			_activeByProfile.remove(entry._profileId, entry);
			_activeByCharacter.remove(entry._characterObjectId, entry);
			if (entry._permitHeld)
			{
				entry._permitHeld = false;
				_permits.release();
			}
			if (entry._nativeStatPermitHeld)
			{
				entry._nativeStatPermitHeld = false;
				_nativeStatPermits.release();
			}
			if (entry._countedActive)
			{
				entry._countedActive = false;
				_metrics.recordDematerializationSucceeded();
			}
			entry._released = true;
		}
	}

	public Optional<ActionLease> tryAcquireAction(long profileId)
	{ return tryAcquireAction(profileId, null, false, false); }
	public Optional<ActionLease> tryAcquireAction(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Stamp captured)
	{ return tryAcquireAction(profileId, captured, false, false); }
	public Optional<ActionLease> tryAcquireCompletionAction(long profileId)
	{ return tryAcquireAction(profileId, null, true, false); }
	public Optional<ActionLease> tryAcquireCompletionAction(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Stamp captured)
	{ return tryAcquireAction(profileId, captured, true, false); }
	/** Observation reserves native lifetime but cannot issue transitive gameplay work. */
	public Optional<ActionLease> tryAcquireObservation(long profileId)
	{ return tryAcquireAction(profileId, null, false, true); }
	/** Holds execution, not ACTION, while the existing native checkpoint drains earned work. */
	public <T> T withExecutionGuard(long profileId, boolean completion, java.util.function.Supplier<T> action, T rejected)
	{ return withExecutionGuard(profileId, null, completion, action, rejected); }
	public <T> T withExecutionGuard(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef expectedOwner, boolean completion, java.util.function.Supplier<T> action, T rejected)
	{
		if (_execution == null) { return action.get(); }
		final var entry = _activeByProfile.get(profileId);
		if (entry == null || _state != ServiceState.RUNNING && (!completion || _state != ServiceState.STOPPING)) { return rejected; }
		try (var permit = completion && expectedOwner != null ? _execution.tryAcquireOwnedCompletion(profileId, expectedOwner) : entry._materializedPlayer.tryAcquireExecution(completion))
		{
			if (permit == null || expectedOwner != null && !permit.stamp().owner().equals(expectedOwner)) { return rejected; }
			try (var context = permit.enterScope()) { return action.get(); }
		}
	}
	private Optional<ActionLease> tryAcquireAction(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Stamp captured, boolean completion, boolean observation)
	{
		final Entry entry;
		synchronized (_stateMonitor)
		{
			if (_state != ServiceState.RUNNING)
			{
				return Optional.empty();
			}
			entry = _activeByProfile.get(profileId);
		}
		if (entry == null) { return Optional.empty(); }
		final var lease = observation ? entry._materializedPlayer.tryAcquireObservation() : entry._materializedPlayer.tryAcquireAction(captured, completion);
		if (lease == null) { return Optional.empty(); }
		final boolean current;
		synchronized (_stateMonitor) { current = _state == ServiceState.RUNNING && _activeByProfile.get(profileId) == entry; }
		if (!current) { lease.close(); return Optional.empty(); }
		return Optional.of(lease);
	}

	public Optional<MaterializationSnapshot> find(long profileId)
	{
		final Entry entry = _activeByProfile.get(profileId);
		return entry == null ? Optional.empty() : Optional.of(snapshot(entry));
	}

	/** Historical work can reconcile its own private STORE while all native admission remains fenced. */
	public boolean hasPhysicalLifetime(long profileId)
	{
		final Entry entry = _activeByProfile.get(profileId);
		return entry != null && !entry._nativeStatPermitHeld;
	}

	/** Direct immutable lookup used by actual-delivery observers; never scans profiles. */
	public Optional<MaterializationSnapshot> findByCharacterObjectId(int characterObjectId)
	{
		final Entry entry = _activeByCharacter.get(characterObjectId);
		return entry == null || entry._dedicated || entry._nativeStatPermitHeld ? Optional.empty() : Optional.of(snapshot(entry));
	}

	public boolean ownsCharacterObjectId(int objectId)
	{
		return _activeByCharacter.containsKey(objectId);
	}

	public boolean ownsProfile(long profileId) { return _activeByProfile.containsKey(profileId); }

	public boolean ownsScoutMaterialization(long profileId, long version)
	{
		final var entry = _activeByProfile.get(profileId);
		return version > 0 && entry != null && entry._scoutVersion == version;
	}

	public List<MaterializationSnapshot> list()
	{
		final List<MaterializationSnapshot> snapshots = new ArrayList<>();
		for (Entry entry : _activeByProfile.values())
		{
			if (!entry._dedicated && !entry._nativeStatPermitHeld) { snapshots.add(snapshot(entry)); }
		}
		snapshots.sort(Comparator.comparingLong(MaterializationSnapshot::profileId));
		return List.copyOf(snapshots);
	}

	public RecoveryResult recoverRetainedIdentity(int characterObjectId)
	{
		if (_state != ServiceState.RUNNING)
		{
			return new RecoveryResult(ResultStatus.SERVICE_NOT_RUNNING, null);
		}
		final PhantomRetainedIdentityRecovery.Result recovery = recoverRetainedIdentityInternal(characterObjectId);
		return new RecoveryResult(recovery.recovered() ? ResultStatus.SUCCESS : ResultStatus.RETAINED_IDENTITY_NOT_RECOVERABLE, recovery);
	}

	private PhantomRetainedIdentityRecovery.Result recoverRetainedIdentityInternal(int characterObjectId)
	{
		final PhantomRetainedIdentityRecovery.Result recovery = _retainedIdentityRecovery.recover(characterObjectId);
		if (recovery.recovered())
		{
			_metrics.recordRetainedRecoverySucceeded();
			_trace.record("recovery.success." + characterObjectId);
		}
		else
		{
			_metrics.recordRetainedRecoveryRejected();
			_trace.record("recovery.reject." + characterObjectId);
		}
		return recovery;
	}

	public ShutdownResult shutdown()
	{
		final long callerDeadlineNanos = System.nanoTime() + (Math.min(_shutdownTimeoutMillis, MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS) * 1_000_000L);
		final DrainAttempt attempt;
		synchronized (_stateMonitor)
		{
			if (_state == ServiceState.STOPPED)
			{
				return new ShutdownResult(ServiceState.STOPPED, List.of());
			}
			if (_state == ServiceState.NEW)
			{
				_state = ServiceState.STOPPED;
				return new ShutdownResult(ServiceState.STOPPED, List.of());
			}
			if ((_drainAttempt != null) && !_drainAttempt.isCompleted())
			{
				attempt = _drainAttempt;
			}
			else if ((_state == ServiceState.RUNNING) || (_state == ServiceState.FAILED))
			{
				if (_activeByProfile.isEmpty())
				{
					_state = ServiceState.STOPPED;
					return new ShutdownResult(ServiceState.STOPPED, List.of());
				}
				_state = ServiceState.STOPPING;
				attempt = new DrainAttempt(System.nanoTime() + (Math.min(_shutdownTimeoutMillis, MAXIMUM_SHUTDOWN_TIMEOUT_MILLIS) * 1_000_000L));
				_drainAttempt = attempt;
				attempt._future = ThreadPool.schedule(() -> runDrainAttempt(attempt), 0);
				if (attempt._future == null)
				{
					completeDrainAttemptLocked(attempt, ServiceState.FAILED, failedProfileIds());
				}
			}
			else
			{
				return new ShutdownResult(_state, failedProfileIds());
			}
		}

		boolean completed = attempt.isCompleted();
		if (!completed)
		{
			final long remainingNanos = callerDeadlineNanos - System.nanoTime();
			if (remainingNanos > 0)
			{
				try
				{
					completed = attempt._completion.await(remainingNanos, TimeUnit.NANOSECONDS);
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
				}
			}
		}

		synchronized (_stateMonitor)
		{
			if (completed || attempt.isCompleted())
			{
				return new ShutdownResult(attempt._completedState, attempt._failedProfileIds);
			}
			_state = ServiceState.FAILED;
			recordShutdownFailureLocked(attempt);
			return new ShutdownResult(ServiceState.FAILED, failedProfileIds());
		}
	}

	private void runDrainAttempt(DrainAttempt attempt)
	{
		List<Long> failed;
		try
		{
			failed = shutdownPass(sortedEntries(), attempt._deadlineNanos);
			if (!failed.isEmpty() && (System.nanoTime() < attempt._deadlineNanos))
			{
				final List<Entry> retryEntries = new ArrayList<>();
				for (long profileId : failed)
				{
					final Entry entry = _activeByProfile.get(profileId);
					if (entry != null)
					{
						retryEntries.add(entry);
					}
				}
				failed = shutdownPass(retryEntries, attempt._deadlineNanos);
			}
		}
		catch (Throwable throwable)
		{
			failed = failedProfileIds();
		}

		synchronized (_stateMonitor)
		{
			final List<Long> retainedProfileIds = failedProfileIds();
			completeDrainAttemptLocked(attempt, retainedProfileIds.isEmpty() ? ServiceState.STOPPED : ServiceState.FAILED, retainedProfileIds);
		}
	}

	private void completeDrainAttemptLocked(DrainAttempt attempt, ServiceState completedState, List<Long> failedProfileIds)
	{
		attempt._completedState = completedState;
		attempt._failedProfileIds = List.copyOf(failedProfileIds);
		attempt._future = null;
		_state = completedState;
		if (completedState == ServiceState.FAILED)
		{
			recordShutdownFailureLocked(attempt);
		}
		if (_drainAttempt == attempt)
		{
			_drainAttempt = null;
		}
		attempt._completion.countDown();
	}

	private void recordShutdownFailureLocked(DrainAttempt attempt)
	{
		if (!attempt._failureRecorded)
		{
			attempt._failureRecorded = true;
			_metrics.recordShutdownFailure();
		}
	}

	private List<Long> shutdownPass(List<Entry> entries, long deadlineNanos)
	{
		final List<Long> failed = new ArrayList<>();
		for (Entry entry : entries)
		{
			if (System.nanoTime() >= deadlineNanos)
			{
				failed.add(entry._profileId);
				continue;
			}
			final DematerializeResult result = cleanupEntry(entry, deadlineNanos, true);
			if (result.status() != ResultStatus.SUCCESS)
			{
				failed.add(entry._profileId);
			}
		}
		failed.sort(Long::compareTo);
		return List.copyOf(failed);
	}

	private List<Entry> sortedEntries()
	{
		final List<Entry> entries = new ArrayList<>(_activeByProfile.values());
		entries.sort(Comparator.comparingLong(entry -> entry._profileId));
		return entries;
	}

	private List<Long> failedProfileIds()
	{
		return _activeByProfile.keySet().stream().sorted().toList();
	}

	/** Capacity fact safe inside an individual actor callback: never acquires other Player monitors. */
	public int occupiedPhysicalSlots() { return _physicalCeiling - _permits.availablePermits(); }
	public int physicalCeiling() { return _physicalCeiling; }

	public int occupiedDedicatedSlots()
	{
		return (int) _activeByProfile.values().stream().filter(entry -> entry._dedicated && entry._permitHeld).count();
	}

	public int dedicatedCapacity(int ordinaryTarget)
	{
		final int ordinaryOccupied = occupiedPhysicalSlots() - occupiedDedicatedSlots();
		final int reserved = Math.min(_dedicatedReservation, Math.max(0, _physicalCeiling - ordinaryOccupied));
		return Math.max(reserved, _maximumMaterialized - Math.max(ordinaryTarget, ordinaryOccupied));
	}

	public boolean ordinaryCapacityPressure()
	{
		final long deadline = _ordinaryCapacityPressureUntil;
		return deadline != 0 && deadline - System.nanoTime() > 0;
	}

	private boolean dedicatedWorldCapacity(int ordinaryTarget)
	{
		final int ordinaryReserved = Math.max(0, ordinaryTarget - occupiedPhysicalSlots() + occupiedDedicatedSlots());
		return World.getInstance().getPlayers().size() + ordinaryReserved < dedicatedWorldLimit();
	}

	public boolean dedicatedWorldPressure() { return World.getInstance().getPlayers().size() > dedicatedWorldLimit(); }

	private static int dedicatedWorldLimit()
	{
		final int maximum = org.l2jmobius.gameserver.config.ServerConfig.MAXIMUM_ONLINE_USERS;
		return maximum - Math.min(8, Math.max(1, maximum / 10));
	}

	public ServiceSnapshot snapshot()
	{
		final var materializations = list();
		synchronized (_incidentMonitor)
		{
			return new ServiceSnapshot(_state, _maximumMaterialized, _permits.availablePermits(), _activeByProfile.size(), materializations,
				List.copyOf(_cleanupIncidents.values()), _cleanupIncidentEvictions, _cleanupEvidenceIncomplete, _physicalCeiling,
				(int) _activeByProfile.values().stream().filter(entry -> entry._materializationCompletion.getCount() != 0).count(),
				_activeByProfile.values().stream().filter(entry -> entry._cleanupStartedAtNanos != 0).mapToLong(entry -> Math.max(0, System.nanoTime() - entry._cleanupStartedAtNanos) / 1_000_000L).max().orElse(0));
		}
	}

	private void archiveCleanupIncident(Entry entry)
	{
		final var actor = entry._materializedPlayer.snapshot();
		if (actor.firstCleanupIncident() == null) { return; }
		final String key = actor.firstCleanupIncident().id(entry._profileId);
		final var record = new CleanupIncidentArchiveEntry(entry._profileId, key, actor.firstCleanupIncident(), actor.latestCleanupIncident(), actor.state() == State.STORED);
		synchronized (_incidentMonitor)
		{
			if (!_cleanupIncidents.containsKey(key) && (_cleanupIncidents.size() >= 256))
			{
				final String finished = _cleanupIncidents.entrySet().stream().filter(value -> value.getValue().finished()).map(java.util.Map.Entry::getKey).findFirst().orElse(null);
				final String evicted = finished == null ? _cleanupIncidents.keySet().iterator().next() : finished;
				_cleanupIncidents.remove(evicted);
				_cleanupIncidentEvictions++;
				if (finished == null) { _cleanupEvidenceIncomplete = true; }
			}
			_cleanupIncidents.put(key, record);
		}
	}

	public ShutdownSnapshot shutdownSnapshot()
	{
		return new ShutdownSnapshot(_state, _activeByProfile.size());
	}

	private MaterializeResult rejectMaterialization(ResultStatus status)
	{
		return rejectMaterialization(status, null);
	}

	private MaterializeResult rejectMaterialization(ResultStatus status, MaterializationSnapshot snapshot)
	{
		_metrics.recordMaterializationRejected();
		return new MaterializeResult(status, snapshot);
	}

	private static MaterializationSnapshot snapshot(Entry entry)
	{
		final PhantomMaterializedPlayer.Snapshot actor = entry._materializedPlayer.snapshot();
		return new MaterializationSnapshot(
			entry._profileId,
			entry._characterObjectId,
			actor.state(),
			actor.playerRetained(),
			actor.identityLeaseRetained(),
			actor.outboundAttached(),
			actor.actionAdmissionOpen(),
			actor.admittedActionCount(),
			actor.worldPresent(),
			actor.materializedAtNanos(),
			actor.dematerializedAtNanos(),
			actor.cleanupPhase(),
			actor.cleanupFailurePhase(),
			actor.cleanupFailureClass(),
			actor.cleanupFailureMessage(),
			actor.cleanupFailureSequence(),
			actor.cleanupFailureAdmittedActionCount(),
			actor.cleanupFailureCause(), actor.firstCleanupIncident(), actor.latestCleanupIncident());
	}

	public record MaterializeResult(ResultStatus status, MaterializationSnapshot snapshot)
	{
	}

	public record DematerializeResult(ResultStatus status, MaterializationSnapshot snapshot)
	{
	}

	public record RecoveryResult(ResultStatus status, PhantomRetainedIdentityRecovery.Result evidence)
	{
	}

	public record MaterializationSnapshot(long profileId, int characterObjectId, State state, boolean playerRetained, boolean identityLeaseRetained, boolean outboundAttached, boolean actionAdmissionOpen, int admittedActionCount, boolean worldPresent, long materializedAtNanos, long dematerializedAtNanos,
		PhantomMaterializedPlayer.CleanupPhase cleanupPhase, PhantomMaterializedPlayer.CleanupPhase cleanupFailurePhase, String cleanupFailureClass, String cleanupFailureMessage, long cleanupFailureSequence, int cleanupFailureAdmittedActionCount, String cleanupFailureCause, PhantomCleanupIncident firstCleanupIncident, PhantomCleanupIncident latestCleanupIncident)
	{
	}

	public record ShutdownResult(ServiceState state, List<Long> failedProfileIds)
	{
		public ShutdownResult
		{
			failedProfileIds = List.copyOf(failedProfileIds);
		}
	}

	public record CleanupIncidentArchiveEntry(long profileId, String incidentId, PhantomCleanupIncident first, PhantomCleanupIncident latest, boolean finished) { }

	public record ServiceSnapshot(ServiceState state, int maximumMaterialized, int availablePermits, int retainedEntries, List<MaterializationSnapshot> materializations, List<CleanupIncidentArchiveEntry> cleanupIncidents, long cleanupIncidentEvictions, boolean cleanupEvidenceIncomplete, int physicalCeiling, int reservedEntries, long oldestCleanupMillis)
	{
		public int occupiedSlots() { return physicalCeiling - availablePermits; }
		public int excessSlots() { return Math.max(0, occupiedSlots() - maximumMaterialized); }
		public ServiceSnapshot(ServiceState state, int maximumMaterialized, int availablePermits, int retainedEntries, List<MaterializationSnapshot> materializations, List<CleanupIncidentArchiveEntry> cleanupIncidents, long cleanupIncidentEvictions, boolean cleanupEvidenceIncomplete)
		{
			this(state, maximumMaterialized, availablePermits, retainedEntries, materializations, cleanupIncidents, cleanupIncidentEvictions, cleanupEvidenceIncomplete, maximumMaterialized, 0, 0);
		}
		public ServiceSnapshot(ServiceState state, int maximumMaterialized, int availablePermits, int retainedEntries, List<MaterializationSnapshot> materializations)
		{
			this(state, maximumMaterialized, availablePermits, retainedEntries, materializations, List.of(), 0, false);
		}

		public ServiceSnapshot
		{
			materializations = List.copyOf(materializations);
			cleanupIncidents = List.copyOf(cleanupIncidents);
		}
	}

	public record ShutdownSnapshot(ServiceState state, int retainedEntries)
	{
	}

	private static final class MaterializationLifecycleAttempt
	{
		private final PhantomMaterializationLifecyclePort _port;
		private final long _profileId;
		private final int _characterObjectId;
		private boolean _terminal;

		private MaterializationLifecycleAttempt(PhantomMaterializationLifecyclePort port, long profileId, int characterObjectId)
		{
			_port = port;
			_profileId = profileId;
			_characterObjectId = characterObjectId;
		}

		private void succeed()
		{
			if (_terminal)
			{
				throw new IllegalStateException("Materialization lifecycle attempt already completed.");
			}
			_terminal = true;
			_port.materializeSucceeded(_profileId, _characterObjectId);
		}

		private void abortUnlessCompleted()
		{
			if (!_terminal)
			{
				_terminal = true;
				_port.materializeAborted(_profileId, _characterObjectId);
			}
		}
	}

	private static final class Entry
	{
		private final long _profileId;
		private final int _characterObjectId;
		private final long _scoutVersion;
		private final boolean _dedicated;
		private final PhantomMaterializedPlayer _materializedPlayer;
		private final CountDownLatch _materializationCompletion = new CountDownLatch(1);
		private volatile Thread _materializationThread = Thread.currentThread();
		private volatile boolean _permitHeld;
		private volatile boolean _nativeStatPermitHeld;
		private volatile long _cleanupStartedAtNanos;
		private boolean _countedActive;
		private boolean _released;
		private volatile boolean _shutdownRequested;
		private boolean _cleanupInProgress;
		private boolean _controlCleanupQueued;
		private DematerializeResult _controlCleanupResult;
		private boolean _retryRegistered;
		private int _automaticCleanupAttempts;

		private Entry(long profileId, int characterObjectId, long scoutVersion, boolean dedicated, PhantomMaterializedPlayer materializedPlayer)
		{
			_profileId = profileId;
			_characterObjectId = characterObjectId;
			_scoutVersion = scoutVersion;
			_dedicated = dedicated;
			_materializedPlayer = materializedPlayer;
		}
	}

	private static final class DrainAttempt
	{
		private final CountDownLatch _completion = new CountDownLatch(1);
		private final long _deadlineNanos;
		private ScheduledFuture<?> _future;
		private volatile ServiceState _completedState;
		private volatile List<Long> _failedProfileIds = List.of();
		private boolean _failureRecorded;

		private DrainAttempt(long deadlineNanos)
		{
			_deadlineNanos = deadlineNanos;
		}

		private boolean isCompleted()
		{
			return _completion.getCount() == 0;
		}
	}
}
