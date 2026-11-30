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
package org.l2jmobius.gameserver.phantoms;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.Outcome;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.SoftReclaimSelection;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.TransitionOutcome;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityOverloadLevel;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityResultCategory;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivitySnapshot;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityTransitionStatus;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityWorkItem;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityWorkSink;
import org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal;
import org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerPolicy;
import org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort;
import org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationManager;

/**
 * Single shared, bounded activity scheduler. Slots contain no Player, task,
 * thread, executor or future.
 */
public final class PhantomScheduler
{
	private static final int BOOTSTRAP_PRIORITY_LIMIT = 4;

	public enum SchedulerState
	{
		NEW,
		RUNNING,
		STOPPING,
		STOPPED
	}

	public enum RegistrationStatus
	{
		REGISTERED,
		ALREADY_REGISTERED,
		CAPACITY_REACHED,
		NOT_RUNNING,
		INVALID_PROFILE_ID
	}

	public enum UnregisterStatus
	{
		UNREGISTERED,
		PENDING,
		NOT_REGISTERED,
		NOT_RUNNING,
		BACKPRESSURE,
		INVALID_PROFILE_ID
	}

	public enum SignalStatus
	{
		ACCEPTED,
		COALESCED,
		STALE,
		REJECTED,
		BACKPRESSURE,
		NOT_REGISTERED,
		NOT_RUNNING
	}

	public enum RetryStatus
	{
		SCHEDULED,
		NOT_REQUIRED,
		BACKPRESSURE,
		NOT_REGISTERED,
		NOT_RUNNING
	}

	public enum BeginStopResult
	{
		STARTED,
		ALREADY_STOPPING,
		ALREADY_STOPPED
	}

	private enum BoundaryAction
	{
		NONE,
		MATERIALIZE,
		DEMATERIALIZE,
		RECLAIM_SOFT,
		RETIRE_IDLE,
		OBSERVE_LIFECYCLE_RELEASE,
		RETRY_MATERIALIZATION_CLEANUP,
		RETRY_DEMATERIALIZATION_CLEANUP
	}

	private enum RetainedFailureKind
	{
		NONE,
		MATERIALIZATION,
		DEMATERIALIZATION
	}

	@FunctionalInterface
	interface MonotonicClock
	{
		long nanoTime();
	}

	@FunctionalInterface
	interface PulseDriver
	{
		ScheduledFuture<?> scheduleAtFixedRate(Runnable pulse, long pulseMillis);
	}

	private final Object _monitor = new Object();
	private final int _maximumProfiles;
	private final int _profilesPerPulse;
	private final int _pulseMillis;
	private final PhantomSchedulerPolicy _policy;
	private final MonotonicClock _clock;
	private final PulseDriver _pulseDriver;
	private final PulseDriver _localPulseDriver;
	private final boolean _scheduledPulseRequired;
	private final PhantomActivityMaterializationPort _materializationPort;
	private final PhantomActivityWorkSink _workSink;
	private final PhantomMetrics _metrics;
	private final PhantomDiagnosticTrace _trace;
	private final ConcurrentHashMap<Long, Slot> _slots = new ConcurrentHashMap<>();
	private final ArrayBlockingQueue<Long> _readyQueue;
	private final LinkedHashSet<Long> _bootstrapReady = new LinkedHashSet<>();
	private final TreeSet<DueEntry> _dueEntries = new TreeSet<>();
	private SchedulerState _state = SchedulerState.NEW;
	private ScheduledFuture<?> _pulseFuture;
	private ScheduledFuture<?> _localPulseFuture;
	private long _fairnessSequence;
	private long _pulseSequence;
	private boolean _pulseInFlight;
	private boolean _localPulseInFlight;
	private PhantomActivityOverloadLevel _overloadLevel = PhantomActivityOverloadLevel.NORMAL;
	private PhantomActivityOverloadLevel _peakOverloadLevel = PhantomActivityOverloadLevel.NORMAL;
	private PhantomSchedulerControlPort _controlPort = PhantomSchedulerControlPort.noop();
	private volatile java.util.function.BooleanSupplier _startupRecovery;
	private PhantomSchedulerControlPort _localControlPort;

	public PhantomScheduler(int maximumProfiles, int pulseMillis, int profilesPerPulse, PhantomMetrics metrics, PhantomDiagnosticTrace trace, PhantomActivityMaterializationPort materializationPort, PhantomActivityWorkSink workSink)
	{
		this(maximumProfiles, pulseMillis, profilesPerPulse, PhantomSchedulerPolicy.productionDefaults(pulseMillis), System::nanoTime, (pulse, period) -> ThreadPool.scheduleAtFixedRate(pulse, period, period), true, metrics, trace, materializationPort, workSink);
	}

	PhantomScheduler(int maximumProfiles, int pulseMillis, int profilesPerPulse, PhantomSchedulerPolicy policy, MonotonicClock clock, PulseDriver pulseDriver, boolean scheduledPulseRequired, PhantomMetrics metrics, PhantomDiagnosticTrace trace, PhantomActivityMaterializationPort materializationPort, PhantomActivityWorkSink workSink)
	{
		if ((maximumProfiles < 1) || (maximumProfiles > 1_000_000))
		{
			throw new IllegalArgumentException("maximumProfiles must be between 1 and 1000000.");
		}
		if ((pulseMillis < 10) || (pulseMillis > 1000))
		{
			throw new IllegalArgumentException("pulseMillis must be between 10 and 1000.");
		}
		if ((profilesPerPulse < 1) || (profilesPerPulse > 10000))
		{
			throw new IllegalArgumentException("profilesPerPulse must be between 1 and 10000.");
		}
		_maximumProfiles = maximumProfiles;
		_pulseMillis = pulseMillis;
		_profilesPerPulse = profilesPerPulse;
		_policy = Objects.requireNonNull(policy, "policy");
		_clock = Objects.requireNonNull(clock, "clock");
		_pulseDriver = Objects.requireNonNull(pulseDriver, "pulseDriver");
		_localPulseDriver = scheduledPulseRequired ? (pulse, period) -> ThreadPool.schedulePriorityTaskAtFixedRate(pulse, period, period) : pulseDriver;
		_scheduledPulseRequired = scheduledPulseRequired;
		_metrics = Objects.requireNonNull(metrics, "metrics");
		_trace = Objects.requireNonNull(trace, "trace");
		_materializationPort = Objects.requireNonNull(materializationPort, "materializationPort");
		_workSink = Objects.requireNonNull(workSink, "workSink");
		_readyQueue = new ArrayBlockingQueue<>(maximumProfiles);
	}

	public boolean start()
	{
		synchronized (_monitor)
		{
			if (_state != SchedulerState.NEW)
			{
				return false;
			}
			_state = SchedulerState.RUNNING;
			try
			{
				_pulseFuture = _pulseDriver.scheduleAtFixedRate(this::pulseSafely, _pulseMillis);
				if (_scheduledPulseRequired && (_pulseFuture == null))
				{
					_state = SchedulerState.STOPPED;
					return false;
				}
				if (_localControlPort != null)
				{
					_localPulseFuture = _localPulseDriver.scheduleAtFixedRate(this::localPulseSafely, _pulseMillis);
					if (_scheduledPulseRequired && (_localPulseFuture == null))
					{
						_pulseFuture.cancel(false);
						_pulseFuture = null;
						_state = SchedulerState.STOPPED;
						return false;
					}
				}
			}
			catch (RuntimeException e)
			{
				if (_pulseFuture != null)
				{
					_pulseFuture.cancel(false);
					_pulseFuture = null;
				}
				_state = SchedulerState.STOPPED;
				throw e;
			}
			return true;
		}
	}

	public boolean installControlPort(PhantomSchedulerControlPort controlPort)
	{
		Objects.requireNonNull(controlPort, "controlPort");
		synchronized (_monitor)
		{
			if (_state != SchedulerState.NEW)
			{
				return false;
			}
			_controlPort = controlPort;
			return true;
		}
	}

	/** The existing scheduler runs only the installed owner recovery until commissioning is proved. */
	public boolean installStartupRecovery(java.util.function.BooleanSupplier recovery)
	{
		Objects.requireNonNull(recovery, "recovery");
		synchronized (_monitor)
		{
			if (_state != SchedulerState.NEW || _startupRecovery != null) { return false; }
			_startupRecovery = recovery;
			return true;
		}
	}

	public boolean installLocalControlPort(PhantomSchedulerControlPort controlPort)
	{
		Objects.requireNonNull(controlPort, "controlPort");
		synchronized (_monitor)
		{
			if (_state != SchedulerState.NEW)
			{
				return false;
			}
			_localControlPort = controlPort;
			return true;
		}
	}

	public RegistrationResult register(long profileId)
	{
		synchronized (_monitor)
		{
			if (_state != SchedulerState.RUNNING)
			{
				return new RegistrationResult(RegistrationStatus.NOT_RUNNING, null);
			}
			if (profileId <= 0)
			{
				_metrics.recordActivityRegistrationRejected();
				return new RegistrationResult(RegistrationStatus.INVALID_PROFILE_ID, null);
			}
			final Slot existing = _slots.get(profileId);
			if (existing != null)
			{
				return new RegistrationResult(RegistrationStatus.ALREADY_REGISTERED, snapshotLocked(existing));
			}
			if (_slots.size() >= _maximumProfiles)
			{
				_metrics.recordActivityRegistrationRejected();
				return new RegistrationResult(RegistrationStatus.CAPACITY_REACHED, null);
			}
			final Slot slot = new Slot(profileId);
			_slots.put(profileId, slot);
			_metrics.recordActivityRegistered(PhantomActivityState.SLEEPING);
			return new RegistrationResult(RegistrationStatus.REGISTERED, snapshotLocked(slot));
		}
	}

	public UnregisterResult unregister(long profileId)
	{
		synchronized (_monitor)
		{
			if (_state != SchedulerState.RUNNING)
			{
				return new UnregisterResult(UnregisterStatus.NOT_RUNNING, null);
			}
			if (profileId <= 0)
			{
				return new UnregisterResult(UnregisterStatus.INVALID_PROFILE_ID, null);
			}
			final Slot slot = _slots.get(profileId);
			if (slot == null)
			{
				return new UnregisterResult(UnregisterStatus.NOT_REGISTERED, null);
			}
			if (isTerminalNonMaterializedLocked(slot))
			{
				removeSlotLocked(slot);
				return new UnregisterResult(UnregisterStatus.UNREGISTERED, null);
			}
			if (!reserveReadyLocked(slot))
			{
				return new UnregisterResult(UnregisterStatus.BACKPRESSURE, snapshotLocked(slot));
			}
			slot._unregisterRequested = true;
			slot._generation++;
			for (SourceEntry source : slot._sources.values())
			{
				source._signal = null;
			}
			slot._requestedState = PhantomActivityState.SLEEPING;
			slot._transitionStatus = PhantomActivityTransitionStatus.UNREGISTER_PENDING;
			return new UnregisterResult(UnregisterStatus.PENDING, snapshotLocked(slot));
		}
	}

	public SignalResult submitSignal(long profileId, PhantomRelevanceSignal signal)
	{
		Objects.requireNonNull(signal, "signal");
		synchronized (_monitor)
		{
			if (_state != SchedulerState.RUNNING)
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_REJECTED", _state.name(), "NOT_RUNNING", signal.sourceKey(), signal.sequence(), 0, 0);
				return new SignalResult(SignalStatus.NOT_RUNNING, null);
			}
			final Slot slot = _slots.get(profileId);
			if (slot == null)
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_REJECTED", "", "NOT_REGISTERED", signal.sourceKey(), signal.sequence(), 0, 0);
				return new SignalResult(SignalStatus.NOT_REGISTERED, null);
			}
			if (slot._unregisterRequested || (signal.ttlMillis() > _policy.maximumSignalTtlMillis()))
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_REJECTED", slot._effectiveState.name(), "REJECTED", "unregister.or.ttl", signal.sequence(), slot._generation, 0);
				_metrics.recordActivitySignalRejected();
				return new SignalResult(SignalStatus.REJECTED, snapshotLocked(slot));
			}
			final SourceEntry existing = slot._sources.get(signal.sourceKey());
			if ((existing != null) && (signal.sequence() <= existing._sequence))
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_REJECTED", slot._effectiveState.name(), "STALE", signal.sourceKey(), signal.sequence(), existing._sequence, 0);
				_metrics.recordActivitySignalStale();
				return new SignalResult(SignalStatus.STALE, snapshotLocked(slot));
			}
			if ((existing == null) && (slot._sources.size() >= _policy.maximumSignalSources()))
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_REJECTED", slot._effectiveState.name(), "REJECTED", "source.cap", signal.sequence(), slot._generation, 0);
				_metrics.recordActivitySignalRejected();
				return new SignalResult(SignalStatus.REJECTED, snapshotLocked(slot));
			}
			final boolean coalesced = slot._enqueued;
			if (!reserveReadyLocked(slot))
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_BACKPRESSURE", slot._effectiveState.name(), signal.requiredState().name(), signal.sourceKey(), signal.sequence(), slot._generation, 0);
				_metrics.recordActivityReadyBackpressure();
				return new SignalResult(SignalStatus.BACKPRESSURE, snapshotLocked(slot));
			}
			final long now = _clock.nanoTime();
			final long expiresAt = saturatingAdd(now, millisToNanos(signal.ttlMillis()));
			if (existing == null)
			{
				slot._sources.put(signal.sourceKey(), new SourceEntry(signal.sequence(), signal, expiresAt));
			}
			else
			{
				existing._sequence = signal.sequence();
				existing._signal = signal;
				existing._expiresAtNanos = expiresAt;
			}
			slot._generation++;
			slot._lastResult = PhantomActivityResultCategory.SIGNAL_ACCEPTED;
			if (signal.requiredState() == PhantomActivityState.WARM && PhantomPopulationManager.BOOTSTRAP_SIGNAL_SOURCE.equals(signal.sourceKey())
				&& _bootstrapReady.size() < BOOTSTRAP_PRIORITY_LIMIT)
			{
				_bootstrapReady.add(profileId);
			}
			if (signal.requiredState().requiresMaterialization() && signal.requiredState().isHigherDetailThan(slot._effectiveState) && (slot._transitionStatus == PhantomActivityTransitionStatus.DEFERRED))
			{
				slot._retryDueNanos = 0;
			}
			if (coalesced)
			{
				PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_COALESCED", slot._effectiveState.name(), signal.requiredState().name(), signal.sourceKey(), signal.sequence(), slot._generation, 0);
				_metrics.recordActivitySignalCoalesced();
				return new SignalResult(SignalStatus.COALESCED, snapshotLocked(slot));
			}
			_metrics.recordActivitySignalAccepted();
			PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_SIGNAL_ACCEPTED", slot._effectiveState.name(), signal.requiredState().name(), signal.sourceKey(), signal.sequence(), slot._generation, 0);
			return new SignalResult(SignalStatus.ACCEPTED, snapshotLocked(slot));
		}
	}

	public SignalResult withdrawSignal(long profileId, String sourceKey, long sequence)
	{
		synchronized (_monitor)
		{
			if (_state != SchedulerState.RUNNING)
			{
				return new SignalResult(SignalStatus.NOT_RUNNING, null);
			}
			final Slot slot = _slots.get(profileId);
			if (slot == null)
			{
				return new SignalResult(SignalStatus.NOT_REGISTERED, null);
			}
			if (!PhantomRelevanceSignal.isValidSourceKey(sourceKey) || (sequence < 0) || slot._unregisterRequested)
			{
				_metrics.recordActivitySignalRejected();
				return new SignalResult(SignalStatus.REJECTED, snapshotLocked(slot));
			}
			final SourceEntry source = slot._sources.get(sourceKey);
			if ((source == null) || (sequence <= source._sequence))
			{
				_metrics.recordActivitySignalStale();
				return new SignalResult(SignalStatus.STALE, snapshotLocked(slot));
			}
			final boolean coalesced = slot._enqueued;
			if (!reserveReadyLocked(slot))
			{
				_metrics.recordActivityReadyBackpressure();
				return new SignalResult(SignalStatus.BACKPRESSURE, snapshotLocked(slot));
			}
			source._sequence = sequence;
			source._signal = null;
			source._expiresAtNanos = 0;
			slot._generation++;
			slot._lastResult = PhantomActivityResultCategory.SIGNAL_ACCEPTED;
			if (coalesced)
			{
				_metrics.recordActivitySignalCoalesced();
				return new SignalResult(SignalStatus.COALESCED, snapshotLocked(slot));
			}
			_metrics.recordActivitySignalAccepted();
			return new SignalResult(SignalStatus.ACCEPTED, snapshotLocked(slot));
		}
	}

	public RetryResult retryTransition(long profileId)
	{
		synchronized (_monitor)
		{
			if (_state != SchedulerState.RUNNING)
			{
				return new RetryResult(RetryStatus.NOT_RUNNING, null);
			}
			final Slot slot = _slots.get(profileId);
			if (slot == null)
			{
				return new RetryResult(RetryStatus.NOT_REGISTERED, null);
			}
			if (slot._transitionStatus != PhantomActivityTransitionStatus.RETAINED_FAILURE_REQUIRES_EXPLICIT_RETRY)
			{
				return new RetryResult(RetryStatus.NOT_REQUIRED, snapshotLocked(slot));
			}
			if (!reserveReadyLocked(slot))
			{
				_metrics.recordActivityReadyBackpressure();
				return new RetryResult(RetryStatus.BACKPRESSURE, snapshotLocked(slot));
			}
			slot._explicitRetry = true;
			slot._generation++;
			_metrics.recordActivityExplicitRetry();
			return new RetryResult(RetryStatus.SCHEDULED, snapshotLocked(slot));
		}
	}

	public Optional<PhantomActivitySnapshot> find(long profileId)
	{
		synchronized (_monitor)
		{
			final Slot slot = _slots.get(profileId);
			return slot == null ? Optional.empty() : Optional.of(snapshotLocked(slot));
		}
	}

	/** Passive one-profile view; overdue entries remain visible until the ordinary pulse expires them. */
	public List<SignalSourceSnapshot> signalSources(long profileId)
	{
		synchronized (_monitor)
		{
			final Slot slot = _slots.get(profileId);
			if (slot == null) { return List.of(); }
			final long now = _clock.nanoTime();
			final List<SignalSourceSnapshot> sources = new ArrayList<>(slot._sources.size());
			for (SourceEntry source : slot._sources.values())
			{
				if (source._signal != null)
				{
					final long remaining = source._expiresAtNanos - now;
					sources.add(new SignalSourceSnapshot(source._signal.sourceKey(), source._sequence, source._signal.requiredState(), source._signal.ttlMillis(), now, source._expiresAtNanos, Math.floorDiv(remaining, 1_000_000L), source._expiresAtNanos <= now));
				}
			}
			sources.sort(Comparator.comparing(SignalSourceSnapshot::sourceKey));
			return List.copyOf(sources);
		}
	}

	public record SignalSourceSnapshot(String sourceKey, long sequence, PhantomActivityState requiredState, long originalTtlMillis, long sampleNanos, long expiresAtNanos, long remainingTtlMillis, boolean expiredAtRead) { }

	public List<PhantomActivitySnapshot> list()
	{
		synchronized (_monitor)
		{
			final List<PhantomActivitySnapshot> snapshots = new ArrayList<>(_slots.size());
			for (Slot slot : _slots.values())
			{
				snapshots.add(snapshotLocked(slot));
			}
			snapshots.sort(Comparator.comparingLong(PhantomActivitySnapshot::profileId));
			return List.copyOf(snapshots);
		}
	}

	public BeginStopResult beginStop()
	{
		final ScheduledFuture<?> pulseFuture;
		final ScheduledFuture<?> localPulseFuture;
		synchronized (_monitor)
		{
			if (_state == SchedulerState.STOPPED)
			{
				return BeginStopResult.ALREADY_STOPPED;
			}
			if (_state == SchedulerState.STOPPING)
			{
				return BeginStopResult.ALREADY_STOPPING;
			}
			_state = SchedulerState.STOPPING;
			pulseFuture = _pulseFuture;
			_pulseFuture = null;
			localPulseFuture = _localPulseFuture;
			_localPulseFuture = null;
			_metrics.recordActivityBeginStop();
		}
		if (pulseFuture != null)
		{
			pulseFuture.cancel(false);
		}
		if (localPulseFuture != null)
		{
			localPulseFuture.cancel(false);
		}
		return BeginStopResult.STARTED;
	}

	public boolean finishStop()
	{
		synchronized (_monitor)
		{
			if (_state == SchedulerState.STOPPED)
			{
				return false;
			}
			if ((_state != SchedulerState.STOPPING) && (_state != SchedulerState.NEW))
			{
				return false;
			}
			if (_pulseInFlight || _localPulseInFlight || hasInFlightSlotLocked())
			{
				return false;
			}
			_readyQueue.clear();
			_bootstrapReady.clear();
			_dueEntries.clear();
			for (Slot slot : _slots.values())
			{
				_metrics.recordActivityUnregistered(slot._effectiveState);
			}
			_slots.clear();
			_state = SchedulerState.STOPPED;
			_metrics.recordActivityFinishStop();
			return true;
		}
	}

	public SchedulerSnapshot snapshot()
	{
		synchronized (_monitor)
		{
			return new SchedulerSnapshot(_state, _slots.size(), _readyQueue.size(), _dueEntries.size(), _maximumProfiles, (_pulseFuture != null ? 1 : 0) + (_localPulseFuture != null ? 1 : 0), _pulseSequence, _pulseInFlight || _localPulseInFlight, _overloadLevel, _peakOverloadLevel);
		}
	}

	public record CapacityWaitSnapshot(int waiting, long oldestWaitMillis, java.util.Map<String, Long> blockers) { }

	public CapacityWaitSnapshot capacityWaitSnapshot()
	{
		synchronized (_monitor)
		{
			final long now = _clock.nanoTime();
			final var blockers = new java.util.TreeMap<String, Long>();
			long oldest = 0; int waiting = 0;
			for (var slot : _slots.values())
			{
				if (slot._transitionWaitStartedNanos == 0 || slot._requestedState == slot._effectiveState) { continue; }
				waiting++; oldest = Math.max(oldest, Math.max(0, now - slot._transitionWaitStartedNanos) / 1_000_000L);
				blockers.merge(slot._lastTransitionReason.isEmpty() ? slot._transitionStatus.name() : slot._lastTransitionReason, 1L, Long::sum);
			}
			return new CapacityWaitSnapshot(waiting, oldest, java.util.Map.copyOf(blockers));
		}
	}

	void pulse()
	{
		pulseSafely();
	}

	void localPulse()
	{
		localPulseSafely();
	}

	private void localPulseSafely()
	{
		if (_localControlPort == null)
		{
			return;
		}
		synchronized (_monitor)
		{
			if ((_state != SchedulerState.RUNNING) || _localPulseInFlight || _startupRecovery != null)
			{
				return;
			}
			_localPulseInFlight = true;
		}
		try
		{
			try
			{
				_localControlPort.onPulse();
			}
			catch (Throwable throwable)
			{
				_metrics.recordActivityWorkFailure();
			}
			final long logicalNow = _clock.nanoTime();
			int processed = 0;
			PhantomRuntimeFlightRecorder.getInstance().record(0, "SCHED_LOCAL_SCAN", _state.name(), "", "ready.queue", _readyQueue.size(), _profilesPerPulse, logicalNow);
			for (Long profileId : _readyQueue)
			{
				if (processed >= _profilesPerPulse)
				{
					break;
				}
				final Slot slot;
				synchronized (_monitor)
				{
					slot = _slots.get(profileId);
					if (slot != null)
					{
						PhantomRuntimeFlightRecorder.getInstance().recordScan(profileId, slot._effectiveState.name(), slot._requestedState.name(), slot._transitionStatus.name(), slot._generation,
							(slot._enqueued ? 1 : 0) | (slot._localProcessing ? 2 : 0) | (slot._processing ? 4 : 0) | (slot._workInFlight ? 8 : 0) | (slot._boundaryInFlight ? 16 : 0) | (slot._unregisterRequested ? 32 : 0) | (slot._retainedFailureKind != RetainedFailureKind.NONE ? 64 : 0), slot._retryDueNanos);
					}
					if ((_state != SchedulerState.RUNNING) || (slot == null) || !slot._enqueued || slot._localProcessing || (slot._processing && !slot._workInFlight) || slot._boundaryInFlight || slot._unregisterRequested || slot._effectiveState.requiresMaterialization() || !requestedStateLocked(slot).requiresMaterialization() || (slot._retainedFailureKind != RetainedFailureKind.NONE) || ((slot._transitionStatus == PhantomActivityTransitionStatus.TRANSIENTLY_BLOCKED) && (logicalNow < slot._retryDueNanos)))
					{
						continue;
					}
					slot._localProcessing = true;
					PhantomRuntimeFlightRecorder.getInstance().record(profileId, "SCHED_LOCAL_PROMOTION_SELECTED", slot._effectiveState.name(), slot._requestedState.name(), slot._transitionStatus.name(), slot._generation, logicalNow, 0);
				}
				try
				{
					processLocalPromotion(slot, logicalNow);
				}
				catch (Throwable throwable)
				{
					synchronized (_monitor)
					{
						slot._boundaryInFlight = false;
						slot._boundaryGeneration = 0;
						slot._localProcessing = false;
					}
					_metrics.recordActivityWorkFailure();
				}
				processed++;
			}
		}
		finally
		{
			synchronized (_monitor)
			{
				_localPulseInFlight = false;
			}
		}
	}

	private void processLocalPromotion(Slot slot, long logicalNow)
	{
		final TransitionPlan plan;
		synchronized (_monitor)
		{
			if ((_state != SchedulerState.RUNNING) || (_slots.get(slot._profileId) != slot))
			{
				slot._localProcessing = false;
				return;
			}
			expireSignalsLocked(slot, logicalNow);
			final PhantomActivityState requested = slot._unregisterRequested ? PhantomActivityState.SLEEPING : requestedStateLocked(slot);
			slot._requestedState = requested;
			plan = requested.requiresMaterialization() ? transitionPlanLocked(slot, requested, logicalNow) : null;
			if (plan == null) { PhantomRuntimeFlightRecorder.getInstance().record(slot._profileId, "SCHED_BOUNDARY_PLAN", "NO_PLAN", requested.name(), slot._transitionStatus.name(), slot._generation, slot._retryDueNanos, logicalNow); }
			if ((plan != null) && (plan._action != BoundaryAction.NONE))
			{
				slot._boundaryInFlight = true;
				slot._boundaryGeneration = plan._generation;
			}
		}
		if (plan != null)
		{
			final TransitionOutcome outcome = executeBoundary(plan);
			synchronized (_monitor)
			{
				slot._boundaryInFlight = false;
				slot._boundaryGeneration = 0;
				if (_slots.get(slot._profileId) == slot)
				{
					applyTransitionOutcomeLocked(slot, plan, outcome, logicalNow);
				}
			}
		}
		synchronized (_monitor)
		{
			slot._localProcessing = false;
			if ((_slots.get(slot._profileId) == slot) && (_state == SchedulerState.RUNNING))
			{
				scheduleNextDueLocked(slot, logicalNow, _overloadLevel);
			}
		}
	}

	private void pulseSafely()
	{
		final long logicalNow = _clock.nanoTime();
		final long wallDeadline = saturatingAdd(logicalNow, millisToNanos(_policy.pulseWallBudgetMillis()));
		boolean pulseClaimed = false;
		try
		{
			final PhantomActivityOverloadLevel pulseOverload;
			synchronized (_monitor)
			{
				if ((_state != SchedulerState.RUNNING) || _pulseInFlight)
				{
					return;
				}
				_pulseInFlight = true;
				pulseClaimed = true;
				_pulseSequence++;
				_metrics.recordActivityPulseStarted();
				moveDueProfilesLocked(logicalNow);
				pulseOverload = updateOverloadLocked();
			}

			final var recovery = _startupRecovery;
			if (recovery != null)
			{
				try
				{
					if (recovery.getAsBoolean()) { _startupRecovery = null; }
				}
				catch (Throwable throwable)
				{
					_metrics.recordActivityWorkFailure();
				}
				return;
			}
			try
			{
				_controlPort.onPulse();
			}
			catch (Throwable throwable)
			{
				_metrics.recordActivityWorkFailure();
			}

			int processed = 0;
			final Set<Long> processedProfiles = new HashSet<>();
			while (processed < _profilesPerPulse)
			{
				if ((processed > 0) && (_clock.nanoTime() >= wallDeadline))
				{
					_metrics.recordActivityPulseOverrun();
					break;
				}
				final Slot slot;
				synchronized (_monitor)
				{
					if (_state != SchedulerState.RUNNING)
					{
						break;
					}
					slot = pollReadySlotLocked(processedProfiles, logicalNow);
					if (slot == null)
					{
						break;
					}
					slot._processing = true;
				}
				processedProfiles.add(slot._profileId);
				try
				{
					processSlot(slot, logicalNow, pulseOverload);
				}
				catch (Throwable throwable)
				{
					synchronized (_monitor)
					{
						slot._boundaryInFlight = false;
						slot._boundaryGeneration = 0;
						if (_slots.get(slot._profileId) == slot)
						{
							slot._lastResult = PhantomActivityResultCategory.WORK_FAILED;
							slot._processing = false;
							if (_state == SchedulerState.RUNNING)
							{
								scheduleNextDueLocked(slot, logicalNow, pulseOverload);
							}
						}
					}
					_metrics.recordActivityWorkFailure();
				}
				processed++;
			}
		}
		finally
		{
			if (pulseClaimed)
			{
				synchronized (_monitor)
				{
					_pulseInFlight = false;
				}
				_metrics.recordActivityPulseCompleted();
			}
		}
	}

	private Slot pollReadySlotLocked(Set<Long> processedProfiles, long now)
	{
		// Only the first slice may service a live bootstrap hint. It uses the normal ready slot and work path.
		if (processedProfiles.isEmpty() && !_bootstrapReady.isEmpty())
		{
			final long id = _bootstrapReady.removeFirst();
			final Slot slot = _slots.get(id);
			if (slot != null && slot._enqueued && !slot._processing && !slot._localProcessing && !slot._unregisterRequested)
			{
				final SourceEntry source = slot._sources.get(PhantomPopulationManager.BOOTSTRAP_SIGNAL_SOURCE);
				if (source != null && source._signal != null && source._expiresAtNanos > now
					&& source._signal.requiredState() == PhantomActivityState.WARM && _readyQueue.remove(id))
				{
					slot._enqueued = false;
					return slot;
				}
			}
		}
		int rotations = _readyQueue.size();
		while (rotations-- > 0)
		{
			final Long profileId = _readyQueue.poll();
			if (profileId == null)
			{
				return null;
			}
			final Slot slot = _slots.get(profileId);
			if (slot == null)
			{
				continue;
			}
			if (processedProfiles.contains(profileId) || slot._processing || slot._localProcessing)
			{
				_readyQueue.offer(profileId);
				continue;
			}
			slot._enqueued = false;
			return slot;
		}
		return null;
	}

	private void moveDueProfilesLocked(long logicalNow)
	{
		while (!_dueEntries.isEmpty())
		{
			final DueEntry due = _dueEntries.first();
			if (due._dueNanos > logicalNow)
			{
				break;
			}
			final Slot slot = _slots.get(due._profileId);
			if ((slot == null) || (slot._dueEntry != due))
			{
				_dueEntries.pollFirst();
				continue;
			}
			if (slot._enqueued || slot._processing)
			{
				_dueEntries.pollFirst();
				slot._dueEntry = null;
				continue;
			}
			if (!_readyQueue.offer(slot._profileId))
			{
				_metrics.recordActivityDueDeferred();
				break;
			}
			_dueEntries.pollFirst();
			slot._dueEntry = null;
			slot._enqueued = true;
			_metrics.recordActivityDueMoved();
			_metrics.recordActivityReadyEnqueued();
		}
	}

	private PhantomActivityOverloadLevel updateOverloadLocked()
	{
		final long occupied = _readyQueue.size();
		final PhantomActivityOverloadLevel next;
		if ((occupied * 100L) >= (_maximumProfiles * 90L))
		{
			next = PhantomActivityOverloadLevel.CRITICAL;
		}
		else if ((occupied * 100L) >= (_maximumProfiles * 75L))
		{
			next = PhantomActivityOverloadLevel.HIGH;
		}
		else if ((occupied * 100L) >= (_maximumProfiles * 50L))
		{
			next = PhantomActivityOverloadLevel.ELEVATED;
		}
		else
		{
			next = PhantomActivityOverloadLevel.NORMAL;
		}
		if (next != _overloadLevel)
		{
			_overloadLevel = next;
			if (next.ordinal() > _peakOverloadLevel.ordinal())
			{
				_peakOverloadLevel = next;
			}
			_metrics.recordActivityOverloadTransition(next);
		}
		return next;
	}

	private void processSlot(Slot slot, long logicalNow, PhantomActivityOverloadLevel overload)
	{
		final TransitionPlan plan;
		synchronized (_monitor)
		{
			if ((_state != SchedulerState.RUNNING) || (_slots.get(slot._profileId) != slot))
			{
				slot._processing = false;
				return;
			}
			expireSignalsLocked(slot, logicalNow);
			final PhantomActivityState requested = slot._unregisterRequested ? PhantomActivityState.SLEEPING : requestedStateLocked(slot);
			slot._requestedState = requested;
			plan = transitionPlanLocked(slot, requested, logicalNow);
			if ((plan != null) && (plan._action != BoundaryAction.NONE))
			{
				slot._boundaryInFlight = true;
				slot._boundaryGeneration = plan._generation;
			}
		}

		if (plan != null)
		{
			final TransitionOutcome outcome = executeBoundary(plan);
			synchronized (_monitor)
			{
				slot._boundaryInFlight = false;
				slot._boundaryGeneration = 0;
				if (_slots.get(slot._profileId) != slot)
				{
					return;
				}
				applyTransitionOutcomeLocked(slot, plan, outcome, logicalNow);
			}
		}

		final PhantomActivityWorkItem workItem;
		synchronized (_monitor)
		{
			if (_slots.get(slot._profileId) != slot)
			{
				return;
			}
			workItem = prepareWorkLocked(slot, logicalNow, overload);
			if (workItem != null)
			{
				slot._workInFlight = true;
			}
		}
		if (workItem != null)
		{
			boolean succeeded = true;
			try
			{
				_workSink.accept(workItem);
			}
			catch (Throwable throwable)
			{
				succeeded = false;
				_metrics.recordActivityWorkFailure();
			}
			synchronized (_monitor)
			{
				if (_slots.get(slot._profileId) == slot)
				{
					slot._workInFlight = false;
					slot._lastResult = succeeded ? PhantomActivityResultCategory.WORK_DELIVERED : PhantomActivityResultCategory.WORK_FAILED;
				}
			}
			if (succeeded)
			{
				_metrics.recordActivityWorkDelivered();
			}
		}

		synchronized (_monitor)
		{
			if (_slots.get(slot._profileId) != slot)
			{
				return;
			}
			slot._processing = false;
			if (slot._unregisterRequested && isTerminalNonMaterializedLocked(slot))
			{
				removeSlotLocked(slot);
				return;
			}
			if (_state == SchedulerState.RUNNING)
			{
				scheduleNextDueLocked(slot, logicalNow, overload);
			}
		}
	}

	private TransitionPlan transitionPlanLocked(Slot slot, PhantomActivityState requested, long logicalNow)
	{
		if (slot._softReclaimSelection != null)
		{
			final var selection = slot._softReclaimSelection;
			slot._softReclaimSelection = null;
			final boolean idleRetirement = slot._idleRetirement;
			slot._idleRetirement = false;
			if ((idleRetirement || selection.materializedAtNanos() != 0 || slot._effectiveState.requiresMaterialization()) && (slot._retainedFailureKind == RetainedFailureKind.NONE))
			{
				return new TransitionPlan(slot._profileId, slot._generation, requested.requiresMaterialization() ? PhantomActivityState.WARM : requested, idleRetirement ? BoundaryAction.RETIRE_IDLE : BoundaryAction.RECLAIM_SOFT, selection.materializedAtNanos(), selection.requestingProfileId());
			}
		}
		if (slot._retainedFailureKind != RetainedFailureKind.NONE)
		{
			if (!slot._explicitRetry)
			{
				slot._transitionStatus = PhantomActivityTransitionStatus.RETAINED_FAILURE_REQUIRES_EXPLICIT_RETRY;
				// Native ownership may finish its own accepted cleanup after this boundary failed.
				// Observe release on the existing bounded retry cadence; never request cleanup automatically.
				return logicalNow >= slot._retryDueNanos ? new TransitionPlan(slot._profileId, slot._generation, requested, BoundaryAction.OBSERVE_LIFECYCLE_RELEASE) : null;
			}
			final BoundaryAction retryAction = slot._retainedFailureKind == RetainedFailureKind.MATERIALIZATION ? BoundaryAction.RETRY_MATERIALIZATION_CLEANUP : BoundaryAction.RETRY_DEMATERIALIZATION_CLEANUP;
			slot._explicitRetry = false;
			return new TransitionPlan(slot._profileId, slot._generation, requested, retryAction);
		}

		if (requested == slot._effectiveState)
		{
			slot._transitionWaitStartedNanos = 0;
			slot._demotionEligibleAtNanos = 0;
			slot._retryDueNanos = 0;
			slot._retryAttempt = 0;
			slot._blockedTarget = null;
			slot._explicitRetry = false;
			slot._transitionStatus = slot._unregisterRequested ? PhantomActivityTransitionStatus.UNREGISTER_PENDING : PhantomActivityTransitionStatus.STABLE;
			return null;
		}
		if (!slot._effectiveState.requiresMaterialization() && requested.requiresMaterialization() && logicalNow < slot._softReclaimCooldownUntilNanos)
		{
			// Fresh signals cannot immediately readmit the owner whose soft release supplied this slot.
			slot._transitionStatus = PhantomActivityTransitionStatus.DEFERRED;
			slot._blockedTarget = requested;
			slot._retryDueNanos = slot._softReclaimCooldownUntilNanos;
			return null;
		}

		if (((slot._transitionStatus == PhantomActivityTransitionStatus.TRANSIENTLY_BLOCKED) || (slot._transitionStatus == PhantomActivityTransitionStatus.DEFERRED)) && (slot._blockedTarget == requested) && (logicalNow < slot._retryDueNanos))
		{
			return null;
		}
		if (slot._blockedTarget != requested)
		{
			slot._retryDueNanos = 0;
			slot._retryAttempt = 0;
			slot._blockedTarget = null;
		}

		final boolean promotion = requested.isHigherDetailThan(slot._effectiveState);
		if (!promotion)
		{
			if (slot._demotionEligibleAtNanos == 0)
			{
				slot._demotionEligibleAtNanos = saturatingAdd(logicalNow, millisToNanos(_policy.demotionGraceMillis()));
			}
			if (logicalNow < slot._demotionEligibleAtNanos)
			{
				slot._transitionStatus = slot._unregisterRequested ? PhantomActivityTransitionStatus.UNREGISTER_PENDING : PhantomActivityTransitionStatus.DEMOTION_GRACE;
				return null;
			}
		}
		else
		{
			slot._demotionEligibleAtNanos = 0;
		}

		slot._transitionStatus = slot._unregisterRequested ? PhantomActivityTransitionStatus.UNREGISTER_PENDING : (promotion ? PhantomActivityTransitionStatus.PROMOTION_PENDING : PhantomActivityTransitionStatus.DEMOTION_PENDING);
		final BoundaryAction action;
		if (!slot._effectiveState.requiresMaterialization() && requested.requiresMaterialization())
		{
			action = BoundaryAction.MATERIALIZE;
		}
		else if (slot._effectiveState.requiresMaterialization() && !requested.requiresMaterialization())
		{
			action = BoundaryAction.DEMATERIALIZE;
		}
		else
		{
			action = BoundaryAction.NONE;
		}
		return new TransitionPlan(slot._profileId, slot._generation, requested, action);
	}

	private TransitionOutcome executeBoundary(TransitionPlan plan)
	{
		PhantomRuntimeFlightRecorder.getInstance().record(plan._profileTargetId, "SCHED_BOUNDARY_PLAN", plan._action.name(), plan._targetState.name(), "execute", plan._generation, 0, 0);
		try
		{
			return switch (plan._action)
			{
				case NONE -> TransitionOutcome.success();
				case MATERIALIZE ->
				{
					final TransitionOutcome outcome = _materializationPort.materialize(plan._profileTargetId);
					if ((outcome != null) && (outcome.outcome() == Outcome.DEFERRED))
					{
						requestSoftReclamation(plan._profileTargetId);
					}
					yield outcome;
				}
				case DEMATERIALIZE -> _materializationPort.dematerialize(plan._profileTargetId);
				case RECLAIM_SOFT -> _materializationPort.reclaimSoft(plan._profileTargetId, plan._materializedEpoch, plan._requestingProfileId);
				case RETIRE_IDLE -> _materializationPort.reclaimSoft(plan._profileTargetId, plan._materializedEpoch);
				case OBSERVE_LIFECYCLE_RELEASE -> !_materializationPort.hasLifecycleOwnership(plan._profileTargetId) && !_materializationPort.isMaterialized(plan._profileTargetId)
					? TransitionOutcome.success() : TransitionOutcome.deferred("lifecycle.still_owned");
				case RETRY_MATERIALIZATION_CLEANUP, RETRY_DEMATERIALIZATION_CLEANUP ->
				{
					final TransitionOutcome outcome = _materializationPort.retryCleanup(plan._profileTargetId);
					yield ((outcome != null) && (outcome.outcome() == Outcome.SUCCESS) && _materializationPort.hasLifecycleOwnership(plan._profileTargetId)) ? TransitionOutcome.retainedFailure() : outcome;
				}
			};
		}
		catch (Throwable throwable)
		{
			return TransitionOutcome.transientBlock();
		}
	}

	boolean requestSoftReclamation(long requestingProfileId)
	{
		final SoftReclaimSelection selection = _materializationPort.softReclaimSelection(requestingProfileId);
		if (selection == null || selection.profileId() <= 0 || selection.profileId() == requestingProfileId) { return false; }
		final long logicalNow = _clock.nanoTime();
		synchronized (_monitor)
		{
			final Slot candidate = _slots.get(selection.profileId());
			if (softReclamationReadyLocked(candidate, logicalNow)
				&& (selection.materializedAtNanos() != 0 || candidate._effectiveState.requiresMaterialization()) && reserveReadyLocked(candidate))
			{
				candidate._softReclaimSelection = selection;
				return true;
			}
			return false;
		}
	}

	boolean softReclamationReady(long profileId)
	{
		synchronized (_monitor) { return softReclamationReadyLocked(_slots.get(profileId), _clock.nanoTime()); }
	}

	private boolean softReclamationReadyLocked(Slot candidate, long now)
	{
		return _state == SchedulerState.RUNNING && candidate != null && !candidate._processing && !candidate._localProcessing
			&& !candidate._workInFlight && !candidate._boundaryInFlight && candidate._softReclaimSelection == null
			&& now >= candidate._softReclaimCooldownUntilNanos && candidate._retainedFailureKind == RetainedFailureKind.NONE;
	}

	/** Enqueue an exact expired lifetime on the existing bounded ready queue; the port rechecks all holds. */
	public boolean requestIdleRetirement(long profileId, long materializedAtNanos)
	{
		// Background recovery can reopen a physical lifetime while this slot is WARM.
		// Read the native port outside the scheduler monitor; the boundary rechecks the epoch.
		if (profileId <= 0 || materializedAtNanos == 0 || !_materializationPort.isMaterialized(profileId)) { return false; }
		final long now = _clock.nanoTime();
		synchronized (_monitor)
		{
			final Slot candidate = _slots.get(profileId);
			if ((_state != SchedulerState.RUNNING) || candidate == null
				|| candidate._processing || candidate._localProcessing || candidate._workInFlight || candidate._boundaryInFlight
				|| candidate._softReclaimSelection != null || now < candidate._softReclaimCooldownUntilNanos
				|| now < candidate._retryDueNanos || candidate._retainedFailureKind != RetainedFailureKind.NONE || !reserveReadyLocked(candidate)) { return false; }
			candidate._softReclaimSelection = new SoftReclaimSelection(profileId, materializedAtNanos);
			candidate._idleRetirement = true;
			return true;
		}
	}

	/** Observe the completed STORE while the scout's population reservation still fences every fresh admission. */
	public boolean acknowledgeScoutStore(long profileId)
	{
		if (_materializationPort.hasLifecycleOwnership(profileId)) { return false; }
		synchronized (_monitor)
		{
			final Slot slot = _slots.get(profileId);
			if (slot == null) { return true; }
			if (_state != SchedulerState.RUNNING || slot._processing || slot._localProcessing || slot._workInFlight || slot._boundaryInFlight) { return false; }
			if (slot._effectiveState.requiresMaterialization() || slot._retainedFailureKind != RetainedFailureKind.NONE)
			{
				final long now = _clock.nanoTime();
				final var plan = new TransitionPlan(profileId, slot._generation, requestedStateLocked(slot), BoundaryAction.OBSERVE_LIFECYCLE_RELEASE);
				applyTransitionOutcomeLocked(slot, plan, TransitionOutcome.success(), now);
				ensureNextOpportunityLocked(slot, now);
			}
			return true;
		}
	}

	private void applyTransitionOutcomeLocked(Slot slot, TransitionPlan plan, TransitionOutcome outcome, long logicalNow)
	{
		PhantomRuntimeFlightRecorder.getInstance().record(slot._profileId, "SCHED_BOUNDARY_RESULT", plan._action.name(), outcome == null ? "NULL" : outcome.outcome().name(), outcome == null ? "" : outcome.reason(), plan._generation, logicalNow, 0);
		if (outcome == null)
		{
			outcome = TransitionOutcome.transientBlock();
		}
		if (plan._action == BoundaryAction.OBSERVE_LIFECYCLE_RELEASE && outcome.outcome() != Outcome.SUCCESS)
		{
			slot._transitionStatus = PhantomActivityTransitionStatus.RETAINED_FAILURE_REQUIRES_EXPLICIT_RETRY;
			slot._retryDueNanos = saturatingAdd(logicalNow, millisToNanos(_policy.transitionRetryMaximumMillis()));
			return;
		}
		slot._lastTransitionReason = outcome.reason();
		if (outcome.outcome() == Outcome.SUCCESS) { slot._transitionWaitStartedNanos = 0; }
		else if (slot._transitionWaitStartedNanos == 0) { slot._transitionWaitStartedNanos = logicalNow; }
		if (outcome.outcome() == Outcome.SUCCESS)
		{
			if ((plan._action == BoundaryAction.RETRY_MATERIALIZATION_CLEANUP) || (plan._action == BoundaryAction.RETRY_DEMATERIALIZATION_CLEANUP) || (plan._action == BoundaryAction.OBSERVE_LIFECYCLE_RELEASE))
			{
				final PhantomActivityState previous = slot._effectiveState;
				final PhantomActivityState currentRequestedState = slot._unregisterRequested ? PhantomActivityState.SLEEPING : requestedStateLocked(slot);
				slot._requestedState = currentRequestedState;
				final boolean freshMaterializationRequired = currentRequestedState.requiresMaterialization();
				setEffectiveStateLocked(slot, freshMaterializationRequired ? PhantomActivityState.SLEEPING : currentRequestedState);
				slot._activityGeneration++;
				slot._retainedFailureKind = RetainedFailureKind.NONE;
				slot._transitionStatus = slot._unregisterRequested ? PhantomActivityTransitionStatus.UNREGISTER_PENDING : (freshMaterializationRequired ? PhantomActivityTransitionStatus.PROMOTION_PENDING : PhantomActivityTransitionStatus.STABLE);
				slot._lastResult = PhantomActivityResultCategory.TRANSITION_SUCCEEDED;
				slot._retryAttempt = 0;
				slot._blockedTarget = null;
				slot._retryDueNanos = 0;
				slot._demotionEligibleAtNanos = 0;
				slot._lastTransitionNanos = logicalNow;
				slot._nextWorkDueNanos = firstWorkDueLocked(slot, logicalNow);
				_metrics.recordActivityTransition(previous, slot._effectiveState);
				if (freshMaterializationRequired || (slot._generation != plan._generation))
				{
					ensureNextOpportunityLocked(slot, logicalNow);
				}
				return;
			}
			final PhantomActivityState previous = slot._effectiveState;
			setEffectiveStateLocked(slot, plan._targetState);
			if (plan._action == BoundaryAction.RECLAIM_SOFT || plan._action == BoundaryAction.RETIRE_IDLE)
			{
				slot._softReclaimCooldownUntilNanos = saturatingAdd(Math.max(logicalNow, _clock.nanoTime()), millisToNanos(_policy.demotionGraceMillis()));
			}
			slot._retainedFailureKind = RetainedFailureKind.NONE;
			slot._retryAttempt = 0;
			slot._retryDueNanos = 0;
			slot._blockedTarget = null;
			slot._demotionEligibleAtNanos = 0;
			slot._transitionStatus = slot._unregisterRequested ? PhantomActivityTransitionStatus.UNREGISTER_PENDING : PhantomActivityTransitionStatus.STABLE;
			slot._lastResult = PhantomActivityResultCategory.TRANSITION_SUCCEEDED;
			slot._lastTransitionNanos = logicalNow;
			slot._nextWorkDueNanos = firstWorkDueLocked(slot, logicalNow);
			_metrics.recordActivityTransition(previous, slot._effectiveState);
			if (slot._generation != plan._generation)
			{
				slot._transitionStatus = PhantomActivityTransitionStatus.TRANSIENTLY_BLOCKED;
				slot._blockedTarget = null;
				slot._retryDueNanos = logicalNow;
			}
			return;
		}
		if (outcome.outcome() == Outcome.RETAINED_FAILURE)
		{
			if (slot._retainedFailureKind == RetainedFailureKind.NONE)
			{
				slot._activityGeneration++;
			}
			slot._retainedFailureKind = ((plan._action == BoundaryAction.MATERIALIZE) || (plan._action == BoundaryAction.RETRY_MATERIALIZATION_CLEANUP)) ? RetainedFailureKind.MATERIALIZATION : RetainedFailureKind.DEMATERIALIZATION;
			slot._transitionStatus = PhantomActivityTransitionStatus.RETAINED_FAILURE_REQUIRES_EXPLICIT_RETRY;
			slot._lastResult = PhantomActivityResultCategory.TRANSITION_RETAINED_FAILURE;
			slot._retryDueNanos = saturatingAdd(logicalNow, millisToNanos(_policy.transitionRetryMaximumMillis()));
			_metrics.recordActivityTransitionRetainedFailure();
			return;
		}
		if (outcome.outcome() == Outcome.DEFERRED)
		{
			slot._transitionStatus = PhantomActivityTransitionStatus.DEFERRED;
			slot._blockedTarget = plan._targetState;
			slot._retryAttempt = 0;
			slot._retryDueNanos = slot._generation == plan._generation ? saturatingAdd(logicalNow, millisToNanos(_policy.transitionRetryBaseMillis())) : logicalNow;
			return;
		}
		slot._transitionStatus = PhantomActivityTransitionStatus.TRANSIENTLY_BLOCKED;
		slot._lastResult = PhantomActivityResultCategory.TRANSITION_TRANSIENTLY_BLOCKED;
		slot._blockedTarget = plan._targetState;
		slot._retryAttempt = Math.min(31, slot._retryAttempt + 1);
		final long retryMillis = boundedExponentialBackoff(slot._retryAttempt);
		slot._retryDueNanos = saturatingAdd(logicalNow, millisToNanos(retryMillis));
		_metrics.recordActivityTransitionTransientBlock();
	}

	private PhantomActivityWorkItem prepareWorkLocked(Slot slot, long logicalNow, PhantomActivityOverloadLevel overload)
	{
		if ((_state != SchedulerState.RUNNING) || slot._unregisterRequested || (slot._effectiveState == PhantomActivityState.SLEEPING))
		{
			return null;
		}
		if ((slot._nextWorkDueNanos != 0) && (logicalNow < slot._nextWorkDueNanos))
		{
			return null;
		}
		final long tickSequence = ++slot._tickSequence;
		final long cadenceMillis = workCadenceMillis(slot, overload);
		slot._nextWorkDueNanos = saturatingAdd(logicalNow, millisToNanos(cadenceMillis));
		return new PhantomActivityWorkItem(slot._profileId, slot._effectiveState, slot._activityGeneration, tickSequence, logicalNow, overload);
	}

	private long firstWorkDueLocked(Slot slot, long logicalNow)
	{
		if (slot._effectiveState == PhantomActivityState.SLEEPING)
		{
			return 0;
		}
		if ((slot._effectiveState == PhantomActivityState.BACKGROUND) && (_policy.backgroundCadenceMillis() == 300000))
		{
			return saturatingAdd(logicalNow, millisToNanos(_policy.cadenceMillis(PhantomActivityState.BACKGROUND, slot._profileId, slot._tickSequence + 1)));
		}
		return logicalNow;
	}

	private long workCadenceMillis(Slot slot, PhantomActivityOverloadLevel overload)
	{
		final long cadence = _policy.cadenceMillis(slot._effectiveState, slot._profileId, slot._tickSequence + 1);
		return (slot._effectiveState == PhantomActivityState.BACKGROUND) && (_policy.backgroundCadenceMillis() == 300000) ? cadence : saturatingMultiply(cadence, overload.cadenceMultiplier(slot._effectiveState));
	}

	private void scheduleNextDueLocked(Slot slot, long logicalNow, PhantomActivityOverloadLevel overload)
	{
		if (slot._enqueued || slot._processing || slot._localProcessing || (_slots.get(slot._profileId) != slot))
		{
			return;
		}
		long nextDue = Long.MAX_VALUE;
		if (((slot._transitionStatus == PhantomActivityTransitionStatus.TRANSIENTLY_BLOCKED) || (slot._transitionStatus == PhantomActivityTransitionStatus.DEFERRED) || (slot._retainedFailureKind != RetainedFailureKind.NONE)) && (slot._retryDueNanos > 0))
		{
			nextDue = Math.min(nextDue, slot._retryDueNanos);
		}
		if ((slot._transitionStatus == PhantomActivityTransitionStatus.DEMOTION_GRACE) || ((slot._transitionStatus == PhantomActivityTransitionStatus.UNREGISTER_PENDING) && (slot._demotionEligibleAtNanos > 0)))
		{
			nextDue = Math.min(nextDue, slot._demotionEligibleAtNanos);
		}
		if (!slot._unregisterRequested && (slot._effectiveState != PhantomActivityState.SLEEPING) && (slot._nextWorkDueNanos > 0))
		{
			nextDue = Math.min(nextDue, slot._nextWorkDueNanos);
		}
		for (SourceEntry source : slot._sources.values())
		{
			if (source._signal != null)
			{
				nextDue = Math.min(nextDue, source._expiresAtNanos);
			}
		}
		if (nextDue != Long.MAX_VALUE)
		{
			scheduleDueLocked(slot, Math.max(logicalNow, nextDue));
		}
		else
		{
			removeDueLocked(slot);
		}
	}

	private void scheduleDueLocked(Slot slot, long dueNanos)
	{
		removeDueLocked(slot);
		final DueEntry due = new DueEntry(dueNanos, ++_fairnessSequence, slot._profileId);
		slot._dueEntry = due;
		_dueEntries.add(due);
	}

	private void removeDueLocked(Slot slot)
	{
		if (slot._dueEntry != null)
		{
			_dueEntries.remove(slot._dueEntry);
			slot._dueEntry = null;
		}
	}

	private void ensureNextOpportunityLocked(Slot slot, long logicalNow)
	{
		if (!reserveReadyLocked(slot))
		{
			scheduleDueLocked(slot, logicalNow);
		}
	}

	private boolean reserveReadyLocked(Slot slot)
	{
		if (slot._enqueued)
		{
			return true;
		}
		if (!_readyQueue.offer(slot._profileId))
		{
			return false;
		}
		slot._enqueued = true;
		removeDueLocked(slot);
		_metrics.recordActivityReadyEnqueued();
		return true;
	}

	private void expireSignalsLocked(Slot slot, long logicalNow)
	{
		boolean expired = false;
		for (SourceEntry source : slot._sources.values())
		{
			if ((source._signal != null) && (source._expiresAtNanos <= logicalNow))
			{
				source._signal = null;
				source._expiresAtNanos = 0;
				expired = true;
				_metrics.recordActivitySignalExpired();
			}
		}
		if (expired)
		{
			slot._generation++;
			slot._lastResult = PhantomActivityResultCategory.SIGNAL_EXPIRED;
		}
	}

	private static PhantomActivityState requestedStateLocked(Slot slot)
	{
		PhantomActivityState requested = PhantomActivityState.SLEEPING;
		for (SourceEntry source : slot._sources.values())
		{
			if ((source._signal != null) && source._signal.requiredState().isHigherDetailThan(requested))
			{
				requested = source._signal.requiredState();
			}
		}
		return requested;
	}

	private static void setEffectiveStateLocked(Slot slot, PhantomActivityState state)
	{
		if (slot._effectiveState != state)
		{
			slot._effectiveState = state;
			slot._activityGeneration++;
		}
	}

	private boolean isTerminalNonMaterializedLocked(Slot slot)
	{
		return !slot._effectiveState.requiresMaterialization() && (slot._retainedFailureKind == RetainedFailureKind.NONE) && !slot._processing && !slot._localProcessing && !slot._boundaryInFlight;
	}

	private boolean hasInFlightSlotLocked()
	{
		for (Slot slot : _slots.values())
		{
			if (slot._processing || slot._localProcessing || slot._boundaryInFlight)
			{
				return true;
			}
		}
		return false;
	}

	private void removeSlotLocked(Slot slot)
	{
		if (slot._processing || slot._localProcessing || slot._boundaryInFlight)
		{
			return;
		}
		if (!_slots.remove(slot._profileId, slot))
		{
			return;
		}
		_bootstrapReady.remove(slot._profileId);
		removeDueLocked(slot);
		if (slot._enqueued)
		{
			_readyQueue.remove(slot._profileId);
			slot._enqueued = false;
		}
		slot._lastResult = PhantomActivityResultCategory.UNREGISTERED;
		_metrics.recordActivityUnregistered(slot._effectiveState);
	}

	private PhantomActivitySnapshot snapshotLocked(Slot slot)
	{
		int activeSources = 0;
		for (SourceEntry source : slot._sources.values())
		{
			if (source._signal != null)
			{
				activeSources++;
			}
		}
		return new PhantomActivitySnapshot(slot._profileId, slot._effectiveState, slot._requestedState, slot._transitionStatus, activeSources, slot._enqueued, slot._dueEntry != null, slot._processing, slot._boundaryInFlight, slot._boundaryGeneration, slot._activityGeneration, slot._dueEntry != null ? slot._dueEntry._dueNanos : 0, slot._tickSequence, slot._lastResult, slot._lastTransitionNanos, slot._lastTransitionReason);
	}

	private long boundedExponentialBackoff(int attempt)
	{
		long delay = _policy.transitionRetryBaseMillis();
		for (int i = 1; (i < attempt) && (delay < _policy.transitionRetryMaximumMillis()); i++)
		{
			delay = Math.min(_policy.transitionRetryMaximumMillis(), saturatingMultiply(delay, 2));
		}
		return delay;
	}

	private static long millisToNanos(long millis)
	{
		return saturatingMultiply(millis, 1_000_000L);
	}

	private static long saturatingMultiply(long left, long right)
	{
		if ((left == 0) || (right == 0))
		{
			return 0;
		}
		if (left > (Long.MAX_VALUE / right))
		{
			return Long.MAX_VALUE;
		}
		return left * right;
	}

	private static long saturatingAdd(long left, long right)
	{
		if ((right > 0) && (left > (Long.MAX_VALUE - right)))
		{
			return Long.MAX_VALUE;
		}
		if ((right < 0) && (left < (Long.MIN_VALUE - right)))
		{
			return Long.MIN_VALUE;
		}
		return left + right;
	}

	public record RegistrationResult(RegistrationStatus status, PhantomActivitySnapshot snapshot)
	{
	}

	public record UnregisterResult(UnregisterStatus status, PhantomActivitySnapshot snapshot)
	{
	}

	public record SignalResult(SignalStatus status, PhantomActivitySnapshot snapshot)
	{
	}

	public record RetryResult(RetryStatus status, PhantomActivitySnapshot snapshot)
	{
	}

	public record SchedulerSnapshot(SchedulerState state, int registered, int ready, int due, int capacity, int scheduledTaskCount, long pulseSequence, boolean pulseInFlight, PhantomActivityOverloadLevel overloadLevel, PhantomActivityOverloadLevel peakOverloadLevel)
	{
		public static SchedulerSnapshot inactive()
		{
			return new SchedulerSnapshot(SchedulerState.STOPPED, 0, 0, 0, 0, 0, 0, false, PhantomActivityOverloadLevel.NORMAL, PhantomActivityOverloadLevel.NORMAL);
		}

		public boolean running()
		{
			return state == SchedulerState.RUNNING;
		}

		public int queued()
		{
			return ready;
		}
	}

	private static final class Slot
	{
		private final long _profileId;
		private final Map<String, SourceEntry> _sources = new HashMap<>();
		private PhantomActivityState _effectiveState = PhantomActivityState.SLEEPING;
		private PhantomActivityState _requestedState = PhantomActivityState.SLEEPING;
		private PhantomActivityTransitionStatus _transitionStatus = PhantomActivityTransitionStatus.STABLE;
		private PhantomActivityResultCategory _lastResult = PhantomActivityResultCategory.REGISTERED;
		private RetainedFailureKind _retainedFailureKind = RetainedFailureKind.NONE;
		private PhantomActivityState _blockedTarget;
		private boolean _enqueued;
		private boolean _processing;
		private boolean _localProcessing;
		private boolean _workInFlight;
		private boolean _boundaryInFlight;
		private boolean _unregisterRequested;
		private boolean _explicitRetry;
		private SoftReclaimSelection _softReclaimSelection;
		private boolean _idleRetirement;
		private long _transitionWaitStartedNanos;
		private long _softReclaimCooldownUntilNanos;
		private long _generation;
		private long _boundaryGeneration;
		private long _activityGeneration = 1;
		private long _demotionEligibleAtNanos;
		private long _retryDueNanos;
		private int _retryAttempt;
		private long _nextWorkDueNanos;
		private long _tickSequence;
		private long _lastTransitionNanos;
		private String _lastTransitionReason = "";
		private DueEntry _dueEntry;

		private Slot(long profileId)
		{
			_profileId = profileId;
		}
	}

	private static final class SourceEntry
	{
		private long _sequence;
		private PhantomRelevanceSignal _signal;
		private long _expiresAtNanos;

		private SourceEntry(long sequence, PhantomRelevanceSignal signal, long expiresAtNanos)
		{
			_sequence = sequence;
			_signal = signal;
			_expiresAtNanos = expiresAtNanos;
		}
	}

	private static final class DueEntry implements Comparable<DueEntry>
	{
		private final long _dueNanos;
		private final long _fairnessSequence;
		private final long _profileId;

		private DueEntry(long dueNanos, long fairnessSequence, long profileId)
		{
			_dueNanos = dueNanos;
			_fairnessSequence = fairnessSequence;
			_profileId = profileId;
		}

		@Override
		public int compareTo(DueEntry other)
		{
			int result = Long.compare(_dueNanos, other._dueNanos);
			if (result == 0)
			{
				result = Long.compare(_fairnessSequence, other._fairnessSequence);
			}
			if (result == 0)
			{
				result = Long.compare(_profileId, other._profileId);
			}
			return result;
		}
	}

	private static final class TransitionPlan
	{
		private final long _profileTargetId;
		private final long _generation;
		private final PhantomActivityState _targetState;
		private final BoundaryAction _action;
		private final long _materializedEpoch;
		private final long _requestingProfileId;

		private TransitionPlan(long profileTargetId, long generation, PhantomActivityState targetState, BoundaryAction action)
		{
			this(profileTargetId, generation, targetState, action, 0, 0);
		}

		private TransitionPlan(long profileTargetId, long generation, PhantomActivityState targetState, BoundaryAction action, long materializedEpoch, long requestingProfileId)
		{
			_profileTargetId = profileTargetId;
			_generation = generation;
			_targetState = targetState;
			_action = action;
			_materializedEpoch = materializedEpoch;
			_requestingProfileId = requestingProfileId;
		}
	}
}
