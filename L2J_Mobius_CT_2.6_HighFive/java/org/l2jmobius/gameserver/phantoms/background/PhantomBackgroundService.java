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
package org.l2jmobius.gameserver.phantoms.background;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import java.util.function.LongFunction;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.data.xml.MapRegionData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission;
import org.l2jmobius.gameserver.model.actor.enums.player.TeleportWhereType;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.FarmInput;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.FarmInputAttempt;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.FarmInputFailure;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.TravelAdvance;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchRequest;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchMode;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchResult;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.DropDisposition;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.ManorFormula;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.QuestFormula;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundOperationKey.ActionKind;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundOperationKey.AcquisitionIdentity;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundOperationKey.HistoricalIdentity;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction.AcquisitionEligibilitySnapshot;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Limits;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionGoalSpec;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.ManorBinding;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.QuestBinding;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.ReceiptKind;
import org.l2jmobius.gameserver.phantoms.acquisition.manor.PhantomAcquisitionManorAuthority;
import org.l2jmobius.gameserver.phantoms.acquisition.quest.PhantomAcquisitionQuestCatalog;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope.CheckpointOutcome;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope.CheckpointKey;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope.CheckpointResult;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.MaterializationPurpose;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyParticipationPort;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.ResultStatus;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.ActionLease;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfile;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort;
import org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager;

/**
 * Synchronous coordinator for bounded background operations. It owns no thread,
 * timer, executor or per-profile scheduled task.
 */
public final class PhantomBackgroundService implements PhantomMaterializationLifecyclePort
{
	public static final long FARM_TRAVEL_BUDGET_MILLIS = 60_000;
	public static final long DEATH_SIGNAL_TTL_MILLIS = 60_000;
	public static final String DEATH_SIGNAL_SOURCE = "background.death";
	public static final String NATIVE_CONTEXT_SIGNAL_SOURCE = "background.native_context";
	public static final long NATIVE_CONTEXT_SIGNAL_TTL_MILLIS = 60_000;
	static final String HISTORICAL_OFFSCREEN_REFUSED = "catchup.offscreen.proof_or_residual_stale";
	// Optional exact-argument test observer. Transactions have returned; absent-Player ownership still fences admission.
	private static volatile BiConsumer<Long, PhantomBackgroundState> _recoveryObserver;
    private static volatile BiConsumer<PhantomBackgroundTransaction.Command, PhantomBackgroundTransaction.Result> _commitObserver;
    private static volatile BiConsumer<OrdinaryProjectionCommit, PhantomBackgroundTransaction.Result> _projectionObserver;
    public record OrdinaryProjectionCommit(PhantomBackgroundState before, PhantomNativeContext context,
        PhantomBackgroundAuthority.OrdinaryInventoryProjection projection, org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease) { }
    private static volatile BiConsumer<Long, Player> _nativeLifetimeObserver;

	private final PhantomProfileRepository _profiles;
	private final PhantomGoalStateStore _goals;
	private final PhantomIdentityLeaseRegistry _identities;
	private final PhantomBackgroundTransaction _transactions;
	private final PhantomBackgroundAuthority _authority;
	private final PhantomBackgroundModel _model;
	private final PhantomBackgroundCompetitionRegistry _competition;
	private final PhantomRelevanceSignalPort _signals;
	private final Supplier<PhantomMaterializationService> _materialization;
	private final PhantomPartyParticipationPort _partyParticipation;
	private volatile PhantomAcquisitionManorAuthority _manor;
	private volatile PhantomAcquisitionQuestCatalog _quests;
	private volatile Limits _acquisitionLimits;
	private volatile LongPredicate _ordinaryPresence = profileId -> true;
	private volatile LongPredicate _nativeContextDemand = profileId -> true;
	private volatile java.util.function.BiPredicate<Long, PhantomGoal> _recoveryReadmission = (profileId, goal) -> true;
	private volatile BiConsumer<Long, PhantomBackgroundState.Position> _committedPosition = (profileId, position) -> {};
	private volatile BiConsumer<PhantomGoal, PhantomBackgroundState> _committedFarm;

	public synchronized void installCommittedFarmObserver(BiConsumer<PhantomGoal, PhantomBackgroundState> observer)
	{
		if (_committedFarm != null || _state == ServiceState.STOPPING || _state == ServiceState.STOPPED)
		{
			throw new IllegalStateException("Committed farm observer can only be installed once before work starts.");
		}
		_committedFarm = Objects.requireNonNull(observer);
	}
	private volatile PhantomOffscreenOutdoorTravel.ObserverAdmission _offscreenAdmission = (id, from, to) ->
		org.l2jmobius.gameserver.phantoms.PhantomSystem.offscreenObserverAdmission(id,
			new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(from.x(), from.y(), from.z(), from.instanceId()),
			new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(to.x(), to.y(), to.z(), to.instanceId()), 0);
	private volatile java.util.function.BiPredicate<Long, PhantomGoal> _historicalRestAllowed = (_, _) -> false;
	private final java.util.LinkedHashMap<Long, String> _restedRequests = new java.util.LinkedHashMap<>();

	void bindHistoricalRest(java.util.function.BiPredicate<Long, PhantomGoal> allowed)
	{
		_historicalRestAllowed = Objects.requireNonNull(allowed);
	}

	/** Native composition boundary: implementations must use the full 092A census and recent-human facts. */
	public void installOffscreenObserverAdmission(PhantomOffscreenOutdoorTravel.ObserverAdmission admission)
	{
		if (!_operations.isEmpty() || !_transitions.isEmpty()) { throw new IllegalStateException("Background owner is busy."); }
		_offscreenAdmission = Objects.requireNonNull(admission);
	}
	private boolean _positionPublisherInstalled;
	private boolean _presenceInstalled;
	private boolean _nativeContextDemandInstalled;
	private boolean _recoveryReadmissionInstalled;
	private volatile LongFunction<OperationResult> _periodicFarm;
	private volatile PhantomHistoricalBackgroundService _nativeRecoveryHistory;
	private final ConcurrentHashMap<Long, Boolean> _operations = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, PhantomBackgroundState> _arrivalCaptures = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, VisibleCheckpoint> _visibleCheckpoints = new ConcurrentHashMap<>();
	private static final class VisibleCheckpoint
	{
		final Player player;
		final PhantomNativeWorkScope scope;
		final PhantomGoal goal;
		final String anchor;
		final CheckpointKey key;
		final AtomicBoolean executing = new AtomicBoolean();
		final AtomicBoolean queued = new AtomicBoolean();
		volatile CheckpointResult result;
		volatile PhantomBackgroundState runtimeWitness;
		volatile long retryAfter;
		int recoveryAttempts;
		VisibleCheckpoint(long id, Player player, PhantomNativeWorkScope scope, PhantomGoal goal, String anchor)
		{
			this.player = player; this.scope = scope; this.goal = goal; this.anchor = anchor;
			key = new CheckpointKey(id, player.getObjectId(), scope.epoch(), goal.goalId(), goal.revision(), id + ":" + scope.epoch() + ":" + goal.goalId() + ":" + goal.revision() + ":" + anchor);
		}
	}
	private final ConcurrentHashMap<Long, Boolean> _cleanupStores = new ConcurrentHashMap<>();
	record NativeTownReturn(int objectId, long epoch, PhantomExecutionAdmission.Stamp execution, long storedAt)
	{
		boolean matches(int expectedObject, long expectedEpoch) { return objectId == expectedObject && epoch == expectedEpoch; }
	}
	private final ConcurrentHashMap<Long, NativeTownReturn> _nativeTownReturns = new ConcurrentHashMap<>();
	private record OrdinaryRecoveryOwner(long profileId, int objectId, long epoch, PhantomExecutionAdmission.Stamp execution) { }
	private final Set<OrdinaryRecoveryOwner> _ordinaryRecoveryObligations = ConcurrentHashMap.newKeySet();
	private PhantomExecutionAdmission _recoveryExecution;
	private final ConcurrentHashMap<Long, Boolean> _recoveries = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, RecoveryControl> _recoveryControls = new ConcurrentHashMap<>();
	private static final class RecoveryControl
	{
		final long profileId, deadline;
		final PhantomGoal goal; final PhantomActivityState activity; final BooleanSupplier cancelled;
		final PhantomExecutionAdmission.Stamp execution;
		final boolean acceptedTownReturn;
		final AtomicBoolean queued = new AtomicBoolean(), finished = new AtomicBoolean();
		volatile OperationResult result;
		volatile boolean acceptedPollExpired;
		volatile NativeTownReturn storedReturn;
		int objectId; long epoch; boolean storeRequested, restoreExisting, resumedFromResurrection, baselinePending;
		PhantomHistoricalBackgroundService.NativeRecoveryHandoff handoff;
		RecoveryControl(long profileId, PhantomGoal goal, PhantomActivityState activity, BooleanSupplier cancelled, PhantomMaterializationService.MaterializationSnapshot entry, long acceptedDeadline, PhantomExecutionAdmission.Stamp execution, boolean acceptedTownReturn)
		{
			this.profileId = profileId; this.goal = goal; this.activity = activity; this.cancelled = cancelled;
			this.execution = execution; this.acceptedTownReturn = acceptedTownReturn;
			deadline = recoveryControlDeadline(System.nanoTime(), acceptedDeadline);
			objectId = entry == null ? 0 : entry.characterObjectId(); epoch = entry == null ? 0 : entry.materializedAtNanos();
		}
	}
	private final ConcurrentHashMap<Long, TransitionKind> _transitions = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, HistoricalAdmission> _historicalAdmissions = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Long, NativeContextSignal> _nativeContextSignals = new ConcurrentHashMap<>();
	private java.util.Iterator<Map.Entry<Long, NativeContextSignal>> _nativeContextRequestScan;
	private int _currentContextSignals;
	private final ConcurrentHashMap<Integer, Lease> _retainedIdentityLeases = new ConcurrentHashMap<>();
	private final AtomicInteger _currentOperations = new AtomicInteger();
	private final AtomicInteger _currentIdentityLeases = new AtomicInteger();
	private final AtomicInteger _currentTransactions = new AtomicInteger();
	private final AtomicInteger _currentTransitionClaims = new AtomicInteger();
	private final AtomicInteger _peakOperations = new AtomicInteger();
	private final AtomicInteger _peakIdentityLeases = new AtomicInteger();
	private final AtomicInteger _peakTransactions = new AtomicInteger();
	private final AtomicInteger _peakTransitionClaims = new AtomicInteger();
	private final AtomicLong _completedOperations = new AtomicLong();
	private final Map<String, AtomicLong> _virtualFarmOutcomes = new ConcurrentHashMap<>();
	private final AtomicLong _nextVirtualFarmReportNanos = new AtomicLong();
	// Operator rollback lane: keep the current reader and canonical writer while
	// pending encounters are cancelled. Never change the native tier configuration.
	private final boolean _drainVirtualChampions = Boolean.getBoolean("phantom.background.champion.drain");
	private final AtomicLong _idempotentOperations = new AtomicLong();
	private final AtomicLong _retryOperations = new AtomicLong();
	private final AtomicLong _failedOperations = new AtomicLong();
	private volatile ServiceState _state = ServiceState.NEW;

	public PhantomBackgroundService(PhantomProfileRepository profiles, PhantomGoalStateStore goals, PhantomIdentityLeaseRegistry identities, PhantomBackgroundTransaction transactions, PhantomBackgroundAuthority authority, PhantomBackgroundCompetitionRegistry competition, PhantomRelevanceSignalPort signals, Supplier<PhantomMaterializationService> materialization)
	{
		this(profiles, goals, identities, transactions, authority, new PhantomBackgroundModel(), competition, signals, materialization, PhantomPartyParticipationPort.noop());
	}

	public PhantomBackgroundService(PhantomProfileRepository profiles, PhantomGoalStateStore goals, PhantomIdentityLeaseRegistry identities, PhantomBackgroundTransaction transactions, PhantomBackgroundAuthority authority, PhantomBackgroundCompetitionRegistry competition, PhantomRelevanceSignalPort signals, Supplier<PhantomMaterializationService> materialization, PhantomPartyParticipationPort partyParticipation)
	{
		this(profiles, goals, identities, transactions, authority, new PhantomBackgroundModel(), competition, signals, materialization, partyParticipation);
	}

	public PhantomBackgroundService(PhantomProfileRepository profiles, PhantomGoalStateStore goals, PhantomIdentityLeaseRegistry identities, PhantomBackgroundTransaction transactions, PhantomBackgroundAuthority authority, PhantomBackgroundModel model, PhantomBackgroundCompetitionRegistry competition, PhantomRelevanceSignalPort signals, Supplier<PhantomMaterializationService> materialization)
	{
		this(profiles, goals, identities, transactions, authority, model, competition, signals, materialization, PhantomPartyParticipationPort.noop());
	}

	public PhantomBackgroundService(PhantomProfileRepository profiles, PhantomGoalStateStore goals, PhantomIdentityLeaseRegistry identities, PhantomBackgroundTransaction transactions, PhantomBackgroundAuthority authority, PhantomBackgroundModel model, PhantomBackgroundCompetitionRegistry competition, PhantomRelevanceSignalPort signals, Supplier<PhantomMaterializationService> materialization, PhantomPartyParticipationPort partyParticipation)
	{
		this(profiles, goals, identities, transactions, authority, model, competition, signals, materialization, partyParticipation, null, null);
	}

	public PhantomBackgroundService(PhantomProfileRepository profiles, PhantomGoalStateStore goals, PhantomIdentityLeaseRegistry identities, PhantomBackgroundTransaction transactions, PhantomBackgroundAuthority authority, PhantomBackgroundModel model, PhantomBackgroundCompetitionRegistry competition, PhantomRelevanceSignalPort signals, Supplier<PhantomMaterializationService> materialization, PhantomPartyParticipationPort partyParticipation, PhantomAcquisitionManorAuthority manor, PhantomAcquisitionQuestCatalog quests)
	{
		_profiles = Objects.requireNonNull(profiles, "profiles");
		_goals = Objects.requireNonNull(goals, "goals");
		_identities = Objects.requireNonNull(identities, "identities");
		_transactions = Objects.requireNonNull(transactions, "transactions");
		_authority = Objects.requireNonNull(authority, "authority");
		_model = Objects.requireNonNull(model, "model");
		_competition = Objects.requireNonNull(competition, "competition");
		_signals = Objects.requireNonNull(signals, "signals");
		_materialization = Objects.requireNonNull(materialization, "materialization");
		_partyParticipation = Objects.requireNonNull(partyParticipation, "partyParticipation");
		_manor = manor;
		_quests = quests;
	}

	public synchronized boolean start()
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

	public synchronized boolean beginStop()
	{
		if (_state == ServiceState.STOPPED)
		{
			return false;
		}
		if (_state == ServiceState.NEW)
		{
			_state = ServiceState.STOPPED;
			return true;
		}
		if (_state == ServiceState.RUNNING)
		{
			_state = ServiceState.STOPPING;
		}
		return true;
	}

	public synchronized boolean installAcquisitionAuthorities(PhantomAcquisitionManorAuthority manor, PhantomAcquisitionQuestCatalog quests, Limits acquisitionLimits)
	{
		Objects.requireNonNull(manor, "manor");
		Objects.requireNonNull(quests, "quests");
		Objects.requireNonNull(acquisitionLimits, "acquisitionLimits");
		if ((_state != ServiceState.RUNNING) || (_manor != null) || (_quests != null) || (_acquisitionLimits != null))
		{
			return false;
		}
		_manor = manor;
		_quests = quests;
		_acquisitionLimits = acquisitionLimits;
		return true;
	}

	public synchronized void installPresencePolicy(LongPredicate ordinaryPresence)
	{
		if (_presenceInstalled || (_state == ServiceState.STOPPING) || (_state == ServiceState.STOPPED))
		{
			throw new IllegalStateException("Ordinary presence policy can only be installed once before work starts.");
		}
		_ordinaryPresence = Objects.requireNonNull(ordinaryPresence, "Ordinary presence policy must not be null.");
		_presenceInstalled = true;
	}

	/** Relevance demand is independent of the scalar gate that prohibits unsupported simulation. */
	public synchronized void installNativeContextDemand(LongPredicate demand)
	{
		if (_nativeContextDemandInstalled || (_state == ServiceState.STOPPING) || (_state == ServiceState.STOPPED))
		{
			throw new IllegalStateException("Native context demand can only be installed once before work starts.");
		}
		_nativeContextDemand = Objects.requireNonNull(demand, "Native context demand must not be null.");
		_nativeContextDemandInstalled = true;
	}

	public synchronized void installRecoveryReadmission(java.util.function.BiPredicate<Long, PhantomGoal> admission)
	{
		if (_recoveryReadmissionInstalled || (_state == ServiceState.STOPPING) || (_state == ServiceState.STOPPED))
		{
			throw new IllegalStateException("Recovery readmission can only be installed once before work starts.");
		}
		_recoveryReadmission = Objects.requireNonNull(admission);
		_recoveryReadmissionInstalled = true;
	}

	public synchronized void installCommittedPositionPublisher(BiConsumer<Long, PhantomBackgroundState.Position> publisher)
	{
		if (_positionPublisherInstalled || (_state == ServiceState.STOPPING) || (_state == ServiceState.STOPPED))
		{
			throw new IllegalStateException("Committed position publisher can only be installed once before work starts.");
		}
		_committedPosition = Objects.requireNonNull(publisher, "publisher");
		_positionPublisherInstalled = true;
	}

	public synchronized void installPeriodicFarm(LongFunction<OperationResult> periodicFarm)
	{
		if ((_periodicFarm != null) || (_state == ServiceState.STOPPING) || (_state == ServiceState.STOPPED))
		{
			throw new IllegalStateException("Periodic farm can only be installed once before work starts.");
		}
		_periodicFarm = Objects.requireNonNull(periodicFarm, "Periodic farm must not be null.");
	}

	synchronized void bindNativeRecoveryHistory(PhantomHistoricalBackgroundService history)
	{
		if ((_nativeRecoveryHistory != null) || (_state == ServiceState.STOPPING) || (_state == ServiceState.STOPPED)) { throw new IllegalStateException("Native recovery history is already bound or stopping."); }
		_nativeRecoveryHistory = Objects.requireNonNull(history);
	}

	public synchronized void bindRecoveryExecution(PhantomExecutionAdmission execution)
	{
		if (_state != ServiceState.NEW || _recoveryExecution != null) { throw new IllegalStateException("Recovery execution must bind once before start."); }
		_recoveryExecution = Objects.requireNonNull(execution);
	}

	public synchronized boolean finishStop()
	{
		if (_state == ServiceState.STOPPED)
		{
			return true;
		}
		if ((_state != ServiceState.STOPPING) && (_state != ServiceState.FAILED))
		{
			return false;
		}
		if ((_currentOperations.get() != 0) || (_currentIdentityLeases.get() != 0) || (_currentTransactions.get() != 0) || (_currentTransitionClaims.get() != 0) || (_currentContextSignals != 0) || !_retainedIdentityLeases.isEmpty())
		{
			return false;
		}
		// This runs after materialization drain on both the normal and legacy STOP routes.
		if (!firstRecoveryFailure().isEmpty()) { return false; }
		_nativeTownReturns.clear();
		_nativeContextSignals.clear();
		_nativeContextRequestScan = null;
		_visibleCheckpoints.clear();
		_state = ServiceState.STOPPED;
		return true;
	}

	public Directive directive(long profileId, PhantomGoal goal, PhantomActivityState activityState)
	{
		if (_state != ServiceState.RUNNING)
		{
			return new Directive(DirectiveKind.RETRY, "service.not_running", "");
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return new Directive(DirectiveKind.RETRY, "party.materialized_only", "");
		}
		if ((activityState == PhantomActivityState.BACKGROUND) && !_ordinaryPresence.test(profileId))
		{
			return new Directive(DirectiveKind.RETRY, "presence.not_available", "");
		}
		final PhantomBackgroundGoalSpec spec;
		try
		{
			spec = PhantomBackgroundGoalSpec.parse(goal);
		}
		catch (IllegalArgumentException exception)
		{
			return new Directive(DirectiveKind.REPLAN, "goal.invalid", "");
		}
		final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
		if (loaded.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT)
		{
			return new Directive(DirectiveKind.RETRY, "state.absent", "");
		}
		if (!loaded.successful() || (loaded.state() == null))
		{
			return new Directive(loaded.status() == PhantomBackgroundTransaction.Status.INCONSISTENT ? DirectiveKind.INCONSISTENT : DirectiveKind.RETRY, "state." + loaded.status().name().toLowerCase(), "");
		}
		final PhantomBackgroundState state = loaded.state();
		final var context = transaction(() -> _transactions.nativeContext(profileId, state.identity().characterObjectId()));
		if ((context.status() != PhantomBackgroundTransaction.Status.SUCCESS) && (context.status() != PhantomBackgroundTransaction.Status.NATIVE_CONTEXT_REQUIRED))
		{
			final var failure = mapTransactionFailure(context.status());
			return new Directive(failure.status() == OperationStatus.INCONSISTENT ? DirectiveKind.INCONSISTENT : DirectiveKind.RETRY, "native_context." + context.status().name().toLowerCase(java.util.Locale.ROOT), state.position().committedAnchorId());
		}
		if (!state.equals(context.state())) { return new Directive(DirectiveKind.RETRY, "native_context.state_changed", state.position().committedAnchorId()); }
		if ((state.state() == State.VERIFY_PENDING) || (context.context().phase() == PhantomNativeContext.Phase.PENDING))
		{
			final boolean visiblePending = ((activityState == PhantomActivityState.WARM) || activityState.requiresMaterialization()) && hasVisibleOwnedStorePending(profileId, goal);
			return new Directive(visiblePending ? DirectiveKind.REPLAN : DirectiveKind.RETRY, visiblePending ? "visible.owned_store_pending" : "native_context.pending", state.position().committedAnchorId());
		}
		final boolean farmPosition = context.context().afterPolicy() == null || context.context().afterPolicy().farmPosition();
        final var operation = state.position().committedAnchorId().equals(spec.anchorId()) && farmPosition
            ? PhantomBackgroundSimulationPolicy.Operation.FARM : PhantomBackgroundSimulationPolicy.Operation.TRAVEL;
        final boolean nativeRequired = !context.context().permits(operation, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint());
		final var delivery = updateNativeContextSignal(profileId, context, nativeRequired);
		if (nativeRequired && (activityState == PhantomActivityState.BACKGROUND))
		{
			return new Directive(DirectiveKind.NATIVE_REQUIRED, nativeContextReason(delivery), state.position().committedAnchorId());
		}
		if ((activityState == PhantomActivityState.WARM) || activityState.requiresMaterialization())
		{
			final var lifetime = _materialization.get();
			final long epoch = lifetime == null ? 0 : lifetime.find(profileId).map(PhantomMaterializationService.MaterializationSnapshot::materializedAtNanos).orElse(0L);
			final boolean recoverable = (state.state() == State.DEAD) || ((state.state() == State.MATERIALIZED) && ((state.vitals().currentHp() == 0) || nativeDead(profileId) || nativeTownReturned(profileId, state.identity().characterObjectId(), epoch)));
			if (recoverable)
			{
				return new Directive(DirectiveKind.RECOVER, "state.dead", spec.anchorId());
			}
			return new Directive(DirectiveKind.REPLAN, state.position().committedAnchorId().equals(spec.anchorId()) ? "recovery.not_dead" : "visible.travel_pending", state.position().committedAnchorId());
		}
		if (activityState != PhantomActivityState.BACKGROUND)
		{
			return new Directive(DirectiveKind.REPLAN, "activity.unsupported", state.position().committedAnchorId());
		}
		if (state.state() == State.DEAD)
		{
			return new Directive(DirectiveKind.RETRY, "state.dead", state.position().committedAnchorId());
		}
		if (state.state() != State.READY)
		{
			return new Directive(state.state() == State.INCONSISTENT ? DirectiveKind.INCONSISTENT : DirectiveKind.RETRY, "state." + state.state().name().toLowerCase(), state.position().committedAnchorId());
		}
		return state.position().committedAnchorId().equals(spec.anchorId()) && farmPosition ? new Directive(DirectiveKind.FARM, "farm.ready", spec.anchorId()) : new Directive(DirectiveKind.TRAVEL, "travel.required", spec.anchorId());
	}

	public OperationResult farm(long profileId, PhantomGoal goal, long activityGeneration, long tickSequence, PhantomActivityState activityState, long logicalNowNanos)
	{
		if (activityState != PhantomActivityState.BACKGROUND)
		{
			return OperationResult.replan("activity.not_background");
		}
		if (!_ordinaryPresence.test(profileId))
		{
			return retry("presence.not_available");
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return retry("party.materialized_only");
		}
		final LongFunction<OperationResult> periodicFarm = _periodicFarm;
		if (periodicFarm != null)
		{
			final Directive current = directive(profileId, goal, activityState);
			if (current.kind() != DirectiveKind.FARM)
			{
				return switch (current.kind())
				{
					case RETRY -> retry(current.reason());
					case INCONSISTENT -> OperationResult.inconsistent(current.reason());
					default -> OperationResult.replan(current.reason());
				};
			}
			return periodicFarm.apply(profileId);
		}
		final OperationClaim claim = acquire(profileId, goal, activityGeneration, tickSequence);
		if (!claim.acquired())
		{
			return claim.failure();
		}
		try (claim)
		{
			final PhantomBackgroundState state = claim.state();
			final PhantomBackgroundGoalSpec spec = claim.spec();
			final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), activityGeneration, tickSequence, ActionKind.FARM, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes());
			if (state.receipt().operationKey().equals(key.digest()))
			{
				// An exact retry observes the canonical settlement, rather than evaluating a fresh encounter from its after-state.
				final var verified = transaction(() -> _transactions.reconcileVerifyPending(profileId, claim.characterObjectId()));
				if (!verified.successful()) { return mapTransactionFailure(verified.status()); }
				if (!state.equals(verified.state()))
				{
					claim.retainIdentity();
					failStop();
					_failedOperations.incrementAndGet();
					return OperationResult.inconsistent("transaction.idempotent_unverified");
				}
				publishPosition(profileId, verified);
				_idempotentOperations.incrementAndGet();
				return OperationResult.idempotent("transaction.idempotent");
			}
			if (!state.acceptsBackgroundWork())
			{
				return retry("state.not_ready");
			}
			final var nativeGate = ordinaryContextGate(claim, PhantomBackgroundSimulationPolicy.Operation.FARM);
			if (nativeGate != null) { return nativeGate; }
			if (!state.position().committedAnchorId().equals(spec.anchorId()))
			{
				return OperationResult.replan("travel.required");
			}
			final FarmInputAttempt attempt = ordinaryFarmAttempt(profileId, claim.characterObjectId(), state, spec);
			if (!attempt.successful()) { return OperationResult.replan(farmFailureReason(attempt)); }
			final FarmInput input = attempt.input();
			final var projectionGate = ordinaryProjectionGate(claim, goal, input, null);
			if (projectionGate != null) { return projectionGate; }
			try (PhantomBackgroundCompetitionRegistry.Reservation reservation = _competition.tryReserve(input.topologyNodeId(), spec.npcId(), input.spawnCapacity()))
			{
				if (reservation == null)
				{
					return retry("competition.capacity");
				}
				final BatchResult batch = evaluateOrdinaryFarm(state, goal, input, claim);
				if (!batch.mutated())
				{
					return switch (batch.reason())
					{
						case STATE_NOT_READY, TIME_BUDGET -> retry("model." + batch.reason().name().toLowerCase());
						default -> OperationResult.replan("model." + batch.reason().name().toLowerCase());
					};
				}
				final List<PhantomBackgroundState.AutoGetSkill> autoSkills = state.retainAutoGetRanks(_authority.autoGetSkills(state.identity(), batch.progress().level()));
				final Clock clock = batch.nextClock();
				final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(state, goal, key, batch.progress(), batch.vitals(), state.position(), clock, batch.inventoryDelta().itemDeltas(), autoSkills);
				final OperationResult result = commitOrdinaryFarm(claim, input, command, batch);
				if (result.successful() && batch.dead())
				{
					_signals.submit(profileId, new PhantomRelevanceSignal(DEATH_SIGNAL_SOURCE, tickSequence, PhantomActivityState.WARM, DEATH_SIGNAL_TTL_MILLIS));
				}
				return result.withModel(batch.encounters(), batch.elapsedMillis(), batch.dead());
			}
		}
	}

	public OperationResult advanceHistorical(long profileId, PhantomGoal goal, PhantomBackgroundCatchupStore.Snapshot catchup, PhantomBackgroundCatchupState nextCatchup)
	{
		Objects.requireNonNull(catchup, "catchup");
		Objects.requireNonNull(nextCatchup, "nextCatchup");
		final PhantomBackgroundCatchupState expectedCatchup = catchup.state();
		final long span = nextCatchup.cursorEpochMinute() - expectedCatchup.cursorEpochMinute();
		if ((expectedCatchup.status() != PhantomBackgroundCatchupState.Status.RUNNING) || !expectedCatchup.authorityHashes().equals(_authority.hashes())
			|| span < 1 || span > PhantomHistoricalBackgroundService.MAXIMUM_INTERVALS_PER_CALL)
		{
			return OperationResult.replan("catchup.state_or_hash_stale");
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return retry("party.materialized_only");
		}
		final OperationClaim claim = acquire(profileId, goal, expectedCatchup.generation(), Math.addExact(expectedCatchup.intervalOrdinal(), 1), true);
		if (!claim.acquired())
		{
			return claim.failure();
		}
		try (claim)
		{
			final PhantomBackgroundState state = claim.state();
			if ((state.state() != State.READY) && (state.state() != State.DEAD))
			{
				return retry("state.not_ready");
			}
			final boolean combined = span > 1;
			final boolean deadIdle = canAdvanceDeadIdle(state);
			if (combined && !deadIdle && (!PhantomBackgroundGoalSpec.canCombineIdle(profileId, state, goal)
				|| span > PhantomBackgroundGoalSpec.idleMinutesUntilRecheck(profileId, expectedCatchup.cursorEpochMinute())))
			{
				return retry("catchup.idle_range_state_changed");
			}
			final PhantomBackgroundGoalSpec spec = claim.spec();
			// Store the same last-minute receipt as sequential idle commits.
			final HistoricalIdentity historical = new HistoricalIdentity(expectedCatchup.requestId(), expectedCatchup.generation(),
				Math.addExact(expectedCatchup.intervalOrdinal(), span - 1), nextCatchup.cursorEpochMinute() - 1, nextCatchup.cursorEpochMinute(), expectedCatchup.planIdentity());
			final PhantomBackgroundTransaction.CatchupMutation mutation = new PhantomBackgroundTransaction.CatchupMutation(expectedCatchup, catchup.rowVersion(), nextCatchup);
			final OperationResult replay = reconcileHistoricalReplay(claim, goal, spec, historical, mutation);
			if (replay != null)
			{
				return replay;
			}
			final var nativeGate = ordinaryContextGate(claim,
				PhantomOffscreenOutdoorTravel.pendingDebt(state) ? PhantomBackgroundSimulationPolicy.Operation.TRAVEL : null, deadIdle);
			if (nativeGate != null) { return nativeGate; }
			if (PhantomOffscreenOutdoorTravel.pendingDebt(state))
			{
				final var continuation = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), 0,
					PhantomOffscreenOutdoorTravel.RECEIPT_TICK, ActionKind.HISTORICAL_OFFSCREEN_TRAVEL, spec.npcId(), spec.anchorId(),
					PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical);
				if (!PhantomOffscreenOutdoorTravel.pending(goal) || !PhantomOffscreenOutdoorTravel.ownsResidual(state, continuation))
				{
					// A new request/goal may abandon old virtual debt, never inherit it as a
					// WALK/GK duration. Cancellation consumes this minute at the same XYZ.
					final var key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), 0,
						PhantomOffscreenOutdoorTravel.RECEIPT_TICK, ActionKind.HISTORICAL_OFFSCREEN_CANCEL, spec.npcId(), spec.anchorId(),
						PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical);
					final var proof = new PhantomBackgroundTransaction.OffscreenProof(_offscreenAdmission, _authority, _authority.topologyGeneration(), FARM_TRAVEL_BUDGET_MILLIS, state.position());
					return commit(claim, new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(), state.position(),
						new Clock(state.clock().rngState(), 0, state.clock().residualEncounterMillis()), Map.of(), state.autoGetSkills(), List.of(), null, mutation,
						new PhantomBackgroundTransaction.PolicyMutation(claim._nativeContext, PhantomBackgroundSimulationPolicy.Operation.TRAVEL,
							claim._nativeContext.afterPolicy(), claim._lease, null, proof)));
				}
			}
			if (state.state() == State.DEAD)
			{
				return commitHistoricalDead(claim, goal, historical, mutation);
			}
			if (PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE.equals(goal.goalType()))
			{
				if (PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, goal) && PhantomBackgroundRest.idleCandidate(state))
				{
					if (combined && historicalIdleRestPossible(state, goal, claim._nativeContext)) { return retry("catchup.rest.requires_one_minute"); }
					final var rest = combined ? null : tryHistoricalRest(claim, goal, historical, mutation, null);
					if (rest != null) { return rest; }
				}
				final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), 0, 0, ActionKind.HISTORICAL_IDLE, 0, state.position().committedAnchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical);
				return commit(claim, new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(), state.position(), state.clock(), Map.of(), state.autoGetSkills(), List.of(), null, mutation));
			}
			if (!state.position().committedAnchorId().equals(spec.anchorId()) || claim._nativeContext.afterPolicy() != null && !claim._nativeContext.afterPolicy().farmPosition())
			{
				if (PhantomOffscreenOutdoorTravel.pending(goal))
				{
					// The operation claim excludes beforeMaterialize; the BACKGROUND lease excludes
					// native load/save. An absent World Player alone is insufficient admission.
					final var materialization = _materialization.get();
					if (materialization == null || materialization.find(profileId).isPresent() || state.state() != State.READY
						|| claim._nativeContext.afterPolicy() == null) { return retry("catchup.offscreen.materialization_busy"); }
					if (offscreenDepartureNeedsNative(state)) { return requestNativeTravel(claim); }
					final var key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), 0,
						PhantomOffscreenOutdoorTravel.RECEIPT_TICK, ActionKind.HISTORICAL_OFFSCREEN_TRAVEL, spec.npcId(), spec.anchorId(),
						PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical);
					final var advance = _authority.advanceOffscreenTravel(state, goal, key, FARM_TRAVEL_BUDGET_MILLIS, claim._nativeContext.afterPolicy());
					if (!advance.mutated()) { return OperationResult.replan(HISTORICAL_OFFSCREEN_REFUSED); }
					final var admission = _offscreenAdmission;
					// A partial step still checks the final destination, not the unchanged source.
					final var destination = _authority.offscreenDestination(state, spec).orElse(null);
					if (destination == null) { return OperationResult.replan(HISTORICAL_OFFSCREEN_REFUSED); }
					final var proof = new PhantomBackgroundTransaction.OffscreenProof(admission, _authority, _authority.topologyGeneration(), FARM_TRAVEL_BUDGET_MILLIS, destination);
					final var policy = claim._nativeContext.afterPolicy().withPosition(_authority.canFarmAt(advance.position(), spec), claim._nativeContext.afterPolicy().travelPosition());
					final var command = new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(), advance.position(), advance.clock(),
						Map.of(), state.autoGetSkills(), List.of(), null, mutation, new PhantomBackgroundTransaction.PolicyMutation(claim._nativeContext,
							PhantomBackgroundSimulationPolicy.Operation.TRAVEL, policy, claim._lease, null, proof));
					return commit(claim, command);
				}
				final TravelAdvance advance;
				try
				{
					advance = _authority.advanceTravel(state, spec, FARM_TRAVEL_BUDGET_MILLIS, expectedCatchup.cursorEpochMinute(), claim._nativeContext.afterPolicy());
				}
				catch (RuntimeException exception)
				{
					return OperationResult.replan("catchup.travel.unsupported");
				}
				// Paid GK and unsupported dry returns belong to the existing native owner.
				// No historical fee, position or cursor is committed by this handoff.
				if (travelRequiresNative(advance, claim._nativeContext.afterPolicy())) { return requestNativeTravel(claim); }
				if (!advance.mutated())
				{
					final String reason = "catchup.travel." + advance.status().name().toLowerCase();
					return historicalTravelFailureStatus(advance.status()) == OperationStatus.RETRY ? retry(reason) : OperationResult.replan(reason);
				}
				final String travelLegId = advance.edgeId().startsWith("leg.") ? advance.edgeId() : "";
				final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), 0, 0, ActionKind.HISTORICAL_TRAVEL, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical, travelLegId);
				final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(), advance.position(), advance.clock(), advance.feeAdena() == 0 ? Map.of() : Map.of(57, -advance.feeAdena()), state.autoGetSkills(), List.of(), null, mutation);
				return commit(claim, travelCommand(claim, command, FARM_TRAVEL_BUDGET_MILLIS, expectedCatchup.cursorEpochMinute()));
			}
			final FarmInputAttempt attempt = ordinaryFarmAttempt(profileId, claim.characterObjectId(), state, spec);
			if (!attempt.successful()) { return OperationResult.replan(farmFailureReason(attempt)); }
			final FarmInput input = attempt.input();
			final var projectionGate = ordinaryProjectionGate(claim, goal, input, mutation);
			if (projectionGate != null) { return projectionGate; }
			final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), 0, 0, ActionKind.HISTORICAL_FARM, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical);
			try (PhantomBackgroundCompetitionRegistry.Reservation reservation = _competition.tryReserve(input.topologyNodeId(), spec.npcId(), input.spawnCapacity()))
			{
				if (reservation == null)
				{
					return retry("competition.capacity");
				}
				final var rest = tryHistoricalRest(claim, goal, historical, mutation, input);
				if (rest != null) { return rest; }
				final var nativeContext = claim._nativeContext;
				final var recoveryFacts = !_drainVirtualChampions && PhantomBackgroundRest.quiet(state)
					&& !PhantomOffscreenOutdoorTravel.pending(goal) && restAttestationRefusal(claim) == null
					&& _authority.topologyGeneration() == expectedCatchup.topologyGeneration()
					&& historicalRestCurrent(claim, goal)
					&& PhantomBackgroundTransaction.offscreenAllowed(_offscreenAdmission, profileId, state.position(), state.position())
					? nativeContext.afterRest() : null;
				final BatchResult batch = evaluateOrdinaryFarm(_model, state, goal, input, nativeContext.afterPolicy(),
					!_drainVirtualChampions, recoveryFacts);
				if (!batch.mutated())
				{
					countReserveCause(ActionKind.HISTORICAL_FARM, batch.farmWindow());
					if (batch.indivisibleObjectCap())
					{
						return OperationResult.replan("model.object_cap_indivisible");
					}
					return OperationResult.replan("model." + batch.reason().name().toLowerCase(java.util.Locale.ROOT));
				}
				final List<PhantomBackgroundState.AutoGetSkill> autoSkills = state.retainAutoGetRanks(_authority.autoGetSkills(state.identity(), batch.progress().level()));
				final Clock clock = batch.nextClock();
				final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(state, goal, key, batch.progress(), batch.vitals(), state.position(), clock, batch.inventoryDelta().itemDeltas(), autoSkills, List.of(), null, mutation);
				return commitOrdinaryFarm(claim, input, command, batch).withModel(batch.encounters(), batch.elapsedMillis(), batch.dead());
			}
		}
	}

	boolean historicalIdleRestPossible(PhantomBackgroundState state, PhantomGoal goal)
	{
		if (!PhantomBackgroundRest.idleCandidate(state) || !PhantomBackgroundGoalSpec.canonicalHistoricalIdle(state.identity().profileId(), goal)) { return false; }
		final var proof = transaction(() -> _transactions.nativeContext(state.identity().profileId(), state.identity().characterObjectId()));
		return proof.status() == PhantomBackgroundTransaction.Status.SUCCESS && state.equals(proof.state())
			&& historicalIdleRestPossible(state, goal, proof.context());
	}

	boolean canKeepFarmForRest(PhantomBackgroundState state, PhantomGoal goal)
	{
		if (!PhantomBackgroundRest.quiet(state) || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType())
			|| PhantomOffscreenOutdoorTravel.pending(goal)) { return false; }
		final var spec = PhantomBackgroundGoalSpec.parse(goal);
		if (!_authority.canRestAt(state.position(), spec)) { return false; }
		final var proof = transaction(() -> _transactions.nativeContext(state.identity().profileId(), state.identity().characterObjectId()));
		if (proof.status() != PhantomBackgroundTransaction.Status.SUCCESS || !state.equals(proof.state())
			|| !proof.context().permits(PhantomBackgroundSimulationPolicy.Operation.REST, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())) { return false; }
		final var input = _authority.tryFarmInput(state, spec, Map.of());
		final var facts = proof.context().afterRest();
		return input.successful() && PhantomBackgroundRest.useful(
			PhantomBackgroundRest.need(state, input.input(), facts, proof.context().afterPolicy().maximumBatchMillis()),
			state.vitals(), facts.recover(state.vitals()));
	}

	boolean canProjectRestedFarm(PhantomBackgroundState state, PhantomGoal goal)
	{
		if (!PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType()) || PhantomOffscreenOutdoorTravel.pending(goal)) { return false; }
		final var spec = PhantomBackgroundGoalSpec.parse(goal);
		return _authority.canFarmAt(state.position(), spec) && _authority.tryFarmInput(state, spec, Map.of()).successful();
	}

	boolean historicalRestRefreshEligible(PhantomBackgroundState state, PhantomGoal goal, PhantomNativeContext context)
	{
		final var policy = context.afterPolicy();
		final var facts = context.afterRest();
		return PhantomBackgroundRest.quiet(state) && !PhantomOffscreenOutdoorTravel.pending(goal)
			&& context.phase() == PhantomNativeContext.Phase.COMPLETED && policy != null
			&& policy.permits(PhantomBackgroundSimulationPolicy.Operation.REST, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
			&& (facts == null || !facts.currentRates() || !facts.matches(state.vitals()))
			&& _historicalRestAllowed.test(state.identity().profileId(), goal)
			&& canRefreshRestHere(state, goal);
	}

	private boolean canRefreshRestHere(PhantomBackgroundState state, PhantomGoal goal)
	{
		final long profileId = state.identity().profileId();
		return !_partyParticipation.blocksBackground(profileId)
			&& _authority.canRestAt(state.position(), PhantomBackgroundGoalSpec.parse(goal))
			&& PhantomBackgroundTransaction.offscreenAllowed(_offscreenAdmission, profileId, state.position(), state.position());
	}

	boolean historicalRestRefreshNeeded(PhantomBackgroundState state, PhantomGoal goal, PhantomNativeContext context)
	{
		final var attempt = ordinaryFarmAttempt(state.identity().profileId(), state.identity().characterObjectId(), state, PhantomBackgroundGoalSpec.parse(goal));
		return attempt.successful() && PhantomBackgroundRest.recoveryNeeded(
			PhantomBackgroundRest.need(state, attempt.input(), null, context.afterPolicy().maximumBatchMillis()));
	}

	private boolean historicalIdleRestPossible(PhantomBackgroundState state, PhantomGoal goal, PhantomNativeContext context)
	{
		return context.permits(PhantomBackgroundSimulationPolicy.Operation.REST, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
			&& _authority.canRestAt(state.position(), PhantomBackgroundGoalSpec.parseLifecycle(goal))
			&& PhantomBackgroundRest.useful(PhantomBackgroundRest.need(state, null, context.afterRest(), PhantomBackgroundRest.MINUTE_MILLIS),
				state.vitals(), context.afterRest().recover(state.vitals()));
	}

	private OperationResult tryHistoricalRest(OperationClaim claim, PhantomGoal goal, HistoricalIdentity historical,
		PhantomBackgroundTransaction.CatchupMutation mutation, FarmInput input)
	{
		final var state = claim.state();
		if (!PhantomBackgroundRest.quiet(state) || PhantomOffscreenOutdoorTravel.pending(goal)) { return null; }
		final var context = claim._nativeContext;
		final var facts = context.afterRest();
		final long budget = context.afterPolicy() == null ? PhantomBackgroundRest.MINUTE_MILLIS : context.afterPolicy().maximumBatchMillis();
		final var needFacts = facts != null && facts.currentRates() && facts.matches(state.vitals()) ? facts : null;
		final var need = PhantomBackgroundRest.need(state, input, needFacts, budget);
		if (!PhantomBackgroundRest.recoveryNeeded(need))
		{
			if (need != PhantomBackgroundRest.Need.READY) { addVirtualFarmCount("HISTORICAL_REST.REFUSED." + need.name(), 1); }
			return null;
		}
		addVirtualFarmCount("HISTORICAL_REST.ATTEMPTS", 1);
		final String refusal = restAttestationRefusal(claim);
		if (refusal != null)
		{
			addVirtualFarmCount("HISTORICAL_REST.REFUSED.UNATTESTED", 1);
			addVirtualFarmCount("HISTORICAL_REST.REFUSED." + refusal, 1);
			return null;
		}
		final var after = facts.recover(state.vitals());
		if (!PhantomBackgroundRest.useful(need, state.vitals(), after))
		{
			addVirtualFarmCount("HISTORICAL_REST.REFUSED.NO_GAIN", 1);
			return null;
		}
		final var key = historicalRestKey(state, goal, historical);
		final var proof = new PhantomBackgroundTransaction.OffscreenProof(_offscreenAdmission, _authority, _authority.topologyGeneration(),
			PhantomBackgroundRest.MINUTE_MILLIS, state.position());
		final var policy = new PhantomBackgroundTransaction.PolicyMutation(context, PhantomBackgroundSimulationPolicy.Operation.REST,
			context.afterPolicy(), claim._lease, null, proof, () -> historicalRestCurrent(claim, goal));
		return commit(claim, new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), after, state.position(),
			state.clock(), Map.of(), state.autoGetSkills(), List.of(), null, mutation, policy));
	}

	private String restAttestationRefusal(OperationClaim claim)
	{
		final var context = claim._nativeContext;
		final var policy = context.afterPolicy();
		final var facts = context.afterRest();
		if (context.phase() != PhantomNativeContext.Phase.COMPLETED) { return "PHASE"; }
		if (facts == null || policy == null) { return "MISSING_FACTS"; }
		if (!facts.matches(claim.state().vitals())) { return "FACTS_MISMATCH"; }
		if (!facts.currentRates()) { return "STALE_RATES"; }
		if (!policy.rulesFingerprint().equals(L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
			|| policy.algorithmVersion() != PhantomBackgroundSimulationPolicy.ALGORITHM_VERSION) { return "STALE_RULES"; }
		if (!policy.farmPosition() || !_authority.canRestAt(claim.state().position(), claim.spec())) { return "POSITION_OR_ZONE"; }
		if (!context.permits(PhantomBackgroundSimulationPolicy.Operation.REST,
			L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())) { return "NATIVE_OBLIGATION"; }
		return null;
	}

	private boolean historicalRestCurrent(OperationClaim claim, PhantomGoal goal)
	{
		return _state == ServiceState.RUNNING && !_partyParticipation.blocksBackground(claim.profileId())
			&& _historicalRestAllowed.test(claim.profileId(), goal);
	}

	private static PhantomBackgroundOperationKey historicalRestKey(PhantomBackgroundState state, PhantomGoal goal, HistoricalIdentity historical)
	{
		final var spec = PhantomBackgroundGoalSpec.parseLifecycle(goal);
		return new PhantomBackgroundOperationKey(state.identity().profileId(), state.identity().characterObjectId(), goal.goalId(), goal.revision(), 0, 0,
			ActionKind.HISTORICAL_REST, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, state.hashes(), null, historical);
	}

	static boolean followsHistoricalRest(PhantomBackgroundState state, PhantomGoal goal, PhantomBackgroundCatchupState cursor)
	{
		if (cursor.intervalOrdinal() == 0 || cursor.cursorEpochMinute() == 0) { return false; }
		final var historical = new HistoricalIdentity(cursor.requestId(), cursor.generation(), cursor.intervalOrdinal() - 1,
			cursor.cursorEpochMinute() - 1, cursor.cursorEpochMinute(), cursor.planIdentity());
		return state.receipt().operationKey().equals(historicalRestKey(state, goal, historical).digest());
	}

	OperationResult advanceKnowledgeOnlyDead(long profileId, PhantomGoal goal, PhantomBackgroundCatchupStore.Snapshot catchup,
		PhantomBackgroundCatchupState next, PhantomBackgroundState.Hashes current, java.util.function.BooleanSupplier generationCurrent)
	{
		final var previous = catchup.state();
		final var oldHashes = previous.authorityHashes();
		if (previous.status() != PhantomBackgroundCatchupState.Status.RUNNING || oldHashes.equals(current)
			|| !paidTravelKnowledgeCompatible(oldHashes, current) || !current.equals(_authority.hashes()) || !generationCurrent.getAsBoolean())
		{ return retry("catchup.dead_clock.authority_changed"); }
		// Pending writes are reconciled by recoverColdLifecycle, before this read of the old baseline.
		final var claim = acquire(profileId, goal, previous.generation(), Math.addExact(previous.intervalOrdinal(), 1), true, false, oldHashes);
		if (!claim.acquired()) { return claim.failure(); }
		try (claim)
		{
			if (!claim.state().hashes().equals(oldHashes) || !canAdvanceDeadIdle(claim.state()))
			{ return OperationResult.replan("catchup.dead_clock.state_changed"); }
			final var gate = ordinaryContextGate(claim, null, true);
			if (gate != null) { return gate; }
			if (claim._nativeContext.afterPolicy() == null) { return OperationResult.replan("catchup.dead_clock.policy_missing"); }
			final var historical = new HistoricalIdentity(previous.requestId(), previous.generation(), next.intervalOrdinal() - 1,
				next.cursorEpochMinute() - 1, next.cursorEpochMinute(), previous.planIdentity());
			final var proof = new PhantomBackgroundTransaction.DeadClockAuthority(current, generationCurrent);
			return commitHistoricalDead(claim, goal, historical, new PhantomBackgroundTransaction.CatchupMutation(previous, catchup.rowVersion(), next, proof));
		}
	}

	private OperationResult commitHistoricalDead(OperationClaim claim, PhantomGoal goal, HistoricalIdentity historical, PhantomBackgroundTransaction.CatchupMutation mutation)
	{
		final var state = claim.state();
		final var spec = claim.spec();
		final var hashes = mutation.deadClockAuthority() == null ? _authority.hashes() : state.hashes();
		final var key = new PhantomBackgroundOperationKey(claim.profileId(), claim.characterObjectId(), goal.goalId(), goal.revision(), 0, 0,
			ActionKind.HISTORICAL_DEAD_IDLE, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, hashes, null, historical);
		return commit(claim, new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(),
			state.position(), state.clock(), Map.of(), state.autoGetSkills(), List.of(), null, mutation));
	}

	private OperationResult reconcileHistoricalReplay(OperationClaim claim, PhantomGoal goal, PhantomBackgroundGoalSpec spec, HistoricalIdentity historical, PhantomBackgroundTransaction.CatchupMutation catchup)
	{
		final var actions = catchup.span() > 1 ? List.of(ActionKind.HISTORICAL_IDLE, ActionKind.HISTORICAL_DEAD_IDLE)
			: List.of(ActionKind.HISTORICAL_TRAVEL, ActionKind.HISTORICAL_FARM, ActionKind.HISTORICAL_DEAD_IDLE, ActionKind.HISTORICAL_IDLE,
				ActionKind.HISTORICAL_OFFSCREEN_TRAVEL, ActionKind.HISTORICAL_OFFSCREEN_CANCEL, ActionKind.HISTORICAL_REST);
		for (ActionKind actionKind : actions)
		{
			for (String legId : actionKind == ActionKind.HISTORICAL_TRAVEL ? java.util.stream.Stream.concat(java.util.stream.Stream.of(""), _authority.travelLegIds().stream()).toList() : List.of(""))
			{
				final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(claim.profileId(), claim.characterObjectId(), goal.goalId(), goal.revision(), 0, actionKind == ActionKind.HISTORICAL_OFFSCREEN_TRAVEL || actionKind == ActionKind.HISTORICAL_OFFSCREEN_CANCEL ? PhantomOffscreenOutdoorTravel.RECEIPT_TICK : 0, actionKind, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, historical, legId);
				if (!claim.state().receipt().operationKey().equals(key.digest()))
				{
					continue;
				}
				final PhantomBackgroundTransaction.Result result = transaction(() -> _transactions.verifyCommittedHistoricalReplay(claim.profileId(), claim.characterObjectId(), goal, key, catchup));
				if (result.status() == PhantomBackgroundTransaction.Status.IDEMPOTENT)
				{
					publishPosition(claim.profileId(), result);
					_idempotentOperations.incrementAndGet();
					return OperationResult.idempotent("transaction.idempotent");
				}
				final OperationResult failure = mapTransactionFailure(result.status());
				if (failure.status() == OperationStatus.INCONSISTENT)
				{
					claim.retainIdentity();
					failStop();
					_failedOperations.incrementAndGet();
				}
				return failure;
			}
		}
		return null;
	}
	public OperationResult acquireItem(long profileId, PhantomGoal goal, long goalRowVersion, PhantomAcquisitionState acquisitionState, long acquisitionRowVersion, long activityGeneration, long tickSequence, PhantomActivityState activityState, long logicalNowNanos, long logicalMinute)
	{
		if ((activityState != PhantomActivityState.BACKGROUND) || (acquisitionState == null) || (acquisitionState.selectedSource() == null))
		{
			return OperationResult.replan("acquisition.background.invalid");
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return retry("party.materialized_only");
		}
		final OperationClaim claim = acquireAcquisition(profileId, goal, goalRowVersion, acquisitionState, activityGeneration, tickSequence);
		if (!claim.acquired())
		{
			return claim.failure();
		}
		try (claim)
		{
			final PhantomBackgroundState background = claim.state();
			final var nativeGate = nativeContextGate(profileId, background);
			if (nativeGate != null) { return nativeGate; }
			if (!background.acceptsBackgroundWork() || !background.position().committedAnchorId().equals(acquisitionState.selectedSource().anchorId()))
			{
				return OperationResult.replan("acquisition.travel.required");
			}
			final FarmInput input;
			Map<Integer, Integer> eligibilitySkills = Map.of();
			Map<String, String> expectedQuestRows = Map.of();
			ManorFormula manorFormula = null;
			QuestFormula questFormula = null;
			try
			{
				if (acquisitionState.selectedSource().method() == Method.SPOIL_SWEEP)
				{
					final var eligibility = transaction(() -> _transactions.readAcquisitionEligibility(profileId, claim.characterObjectId(), background.identity().classIndex(), background.identity().activeClassId(), List.of(acquisitionState.selectedSource().spoilSkillId(), acquisitionState.selectedSource().sweepSkillId()), acquisitionState.hashes().progression(), _authority.hashes()));
					if (!eligibility.successful())
					{
						return OperationResult.replan("acquisition.eligibility.stale");
					}
					eligibilitySkills = eligibility.snapshot().skillLevels();
				}
				input = _authority.acquisitionInput(background, acquisitionState.selectedSource(), eligibilitySkills);
				if (acquisitionState.methodBinding() instanceof ManorBinding manor)
				{
					if ((_manor == null) || (_acquisitionLimits == null) || !manor.authorityHash().equals(_manor.authorityHash()))
					{
						return OperationResult.replan("acquisition.manor.authority_stale");
					}
					final var inventory = transaction(() -> _transactions.readAcquisitionInventoryCounts(profileId, claim.characterObjectId(), background.identity().classIndex(), background.identity().activeClassId(), List.of(manor.seedItemId(), manor.cropItemId()).stream().distinct().sorted().toList(), _authority.hashes()));
					if (!inventory.successful() || (inventory.snapshot().counts().getOrDefault(manor.seedItemId(), 0L) != manor.seedCountBeforeDispatch()) || (inventory.snapshot().counts().getOrDefault(manor.cropItemId(), 0L) != manor.cropCountBeforeDispatch()))
					{
						return OperationResult.replan("acquisition.manor.inventory_stale");
					}
					final var projection = _manor.projection(manor, acquisitionState.selectedSource().npcId(), background.progress().level(), input.target().level());
					manorFormula = new ManorFormula(manor.seedItemId(), manor.cropItemId(), manor.seedCountBeforeDispatch(), projection.sowChance(), projection.harvestChance(), projection.harvestPayload(), _acquisitionLimits.manorAttemptsPerTarget(), _acquisitionLimits.harvestAttemptsPerCorpse());
				}
				else if (acquisitionState.methodBinding() instanceof QuestBinding quest)
				{
					if ((_quests == null) || !_quests.current() || !quest.authorityHash().equals(_quests.authorityHash()))
					{
						return OperationResult.replan("quest.script_stale");
					}
					final var rule = _quests.rule(quest.ruleId()).filter(value -> value.ruleHash().equals(quest.ruleHash()) && value.scriptHash().equals(quest.scriptHash()) && value.questId() == quest.questId() && value.questName().equals(quest.questName()) && value.questItemId() == quest.questItemId() && value.supports(quest.expectedCond(), quest.itemCountBeforeKill(), quest.targetNpcId(), false)).orElse(null);
					if (rule == null || (background.inventory().itemCount(quest.questItemId()) != quest.itemCountBeforeKill()))
					{
						return OperationResult.replan("quest.rule_unsupported");
					}
					final var questRowsResult = transaction(() -> _transactions.readAcquisitionQuestRows(profileId, claim.characterObjectId(), background.identity().classIndex(), background.identity().activeClassId(), List.of(quest.questName()), _authority.hashes()));
					expectedQuestRows = questRowsResult.successful() ? questRowsResult.snapshot().rows().getOrDefault(quest.questName(), Map.of()) : Map.of();
					if ((expectedQuestRows.size() != (2 + rule.expectedVars().size())) || !"Started".equals(expectedQuestRows.get("<state>")) || !Integer.toString(quest.expectedCond()).equals(expectedQuestRows.get("cond")) || !expectedQuestRows.keySet().equals(java.util.stream.Stream.concat(java.util.stream.Stream.of("<state>", "cond"), rule.expectedVars().stream()).collect(java.util.stream.Collectors.toSet())))
					{
						return OperationResult.replan("quest.cond_ineligible");
					}
					questFormula = new QuestFormula(rule.chanceKind() == PhantomAcquisitionQuestCatalog.ChanceKind.NONE ? 0 : rule.rollBound(), rule.chanceKind() == PhantomAcquisitionQuestCatalog.ChanceKind.NONE ? 0 : rule.rollThreshold(), (long) (rule.maximumCount() * RatesConfig.QUEST_ITEM_DROP_AMOUNT_MULTIPLIER), quest.itemCountBeforeKill(), quest.itemCap());
				}
			}
			catch (RuntimeException exception)
			{
				return OperationResult.replan("acquisition.authority.unsupported");
			}
			final Method method = acquisitionState.selectedSource().method();
			final BatchMode mode = switch (method)
			{
				case DEATH_DROP -> BatchMode.ACQUISITION_DEATH_DROP;
				case SPOIL_SWEEP -> BatchMode.ACQUISITION_SPOIL_SWEEP;
				case MANOR_CROP -> BatchMode.ACQUISITION_MANOR_CROP;
				case QUEST_COLLECTION -> BatchMode.ACQUISITION_QUEST_COLLECTION;
				default -> throw new IllegalArgumentException("Planning-only acquisition method cannot execute in background.");
			};
			final ActionKind actionKind = switch (method)
			{
				case DEATH_DROP -> ActionKind.ACQUISITION_DEATH_DROP;
				case SPOIL_SWEEP -> ActionKind.ACQUISITION_SPOIL_SWEEP;
				case MANOR_CROP -> ActionKind.ACQUISITION_MANOR_CROP;
				case QUEST_COLLECTION -> ActionKind.ACQUISITION_QUEST_COLLECTION;
				default -> throw new IllegalArgumentException("Planning-only acquisition method cannot execute in background.");
			};
			final ReceiptKind receiptKind = switch (method)
			{
				case DEATH_DROP -> ReceiptKind.BACKGROUND_DEATH_DROP;
				case SPOIL_SWEEP -> ReceiptKind.BACKGROUND_SPOIL_SWEEP;
				case MANOR_CROP -> ReceiptKind.BACKGROUND_MANOR_CROP;
				case QUEST_COLLECTION -> ReceiptKind.BACKGROUND_QUEST_COLLECTION;
				default -> throw new IllegalArgumentException("Planning-only acquisition method cannot execute in background.");
			};
			final long resourceCount = acquisitionState.methodBinding() instanceof ManorBinding manor ? manor.seedCountBeforeDispatch() : acquisitionState.methodBinding() instanceof QuestBinding quest ? quest.itemCountBeforeKill() : 0;
			final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), activityGeneration, tickSequence, actionKind, acquisitionState.selectedSource().npcId(), acquisitionState.selectedSource().anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), new AcquisitionIdentity(acquisitionState.selectedSource().sourceId(), acquisitionRowVersion, acquisitionState.targetItemId(), acquisitionState.hashes().catalog(), acquisitionState.hashes().background(), bindingHash(acquisitionState.methodBinding()), resourceCount));
			try (PhantomBackgroundCompetitionRegistry.Reservation reservation = _competition.tryReserve(input.topologyNodeId(), acquisitionState.selectedSource().npcId(), input.spawnCapacity()))
			{
				if (reservation == null)
				{
					return retry("competition.capacity");
				}
				final long remaining = acquisitionState.requiredAmount() - acquisitionState.progress();
				final var item = ItemData.getInstance().getTemplate(acquisitionState.targetItemId());
				if (item == null)
				{
					return OperationResult.replan("acquisition.item_stale");
				}
				final BatchResult batch = _model.evaluate(new BatchRequest(background, input.target(), input.rewardPolicy(), input.deathPolicy(), input.experienceTable(), input.levelForExperience(), false, mode, acquisitionState.targetItemId(), remaining, true, manorFormula, questFormula, (method == Method.MANOR_CROP) || (method == Method.QUEST_COLLECTION) ? 1 : PhantomBackgroundModel.MAX_ENCOUNTERS, item.isStackable(), item.getWeight(), input.mechanics()));
				if (!batch.mutated())
				{
					return switch (batch.reason())
					{
						case STATE_NOT_READY, TIME_BUDGET -> retry("model." + batch.reason().name().toLowerCase());
						default -> OperationResult.replan("model." + batch.reason().name().toLowerCase());
					};
				}
				final List<PhantomBackgroundState.AutoGetSkill> autoSkills = background.retainAutoGetRanks(_authority.autoGetSkills(background.identity(), batch.progress().level()));
				final Clock clock = new Clock(batch.nextRngState(), 0, 0);
				final List<Integer> mutableItems = java.util.stream.Stream.concat(input.target().drops().stream().filter(drop -> drop.disposition() == DropDisposition.ACQUIRE).map(drop -> drop.itemId()), java.util.stream.Stream.of(acquisitionState.targetItemId(), acquisitionState.methodBinding() instanceof ManorBinding manor ? manor.seedItemId() : acquisitionState.targetItemId())).distinct().sorted().toList();
				final PhantomBackgroundTransaction.AcquisitionMutation acquisition = new PhantomBackgroundTransaction.AcquisitionMutation(acquisitionState, acquisitionRowVersion, goalRowVersion, receiptKind, logicalMinute, eligibilitySkills, expectedQuestRows);
				final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(background, goal, key, batch.progress(), batch.vitals(), background.position(), clock, batch.inventoryDelta().itemDeltas(), autoSkills, mutableItems, acquisition);
				return commit(claim, command).withModel(batch.encounters(), batch.elapsedMillis(), batch.dead());
			}
		}
	}

	public OperationResult travelAcquisition(long profileId, PhantomGoal goal, long goalRowVersion, PhantomAcquisitionState acquisitionState, long acquisitionRowVersion, long activityGeneration, long tickSequence, PhantomActivityState activityState, long logicalNowNanos)
	{
		if ((activityState != PhantomActivityState.BACKGROUND) || (acquisitionState == null) || (acquisitionState.selectedSource() == null))
		{
			return OperationResult.replan("acquisition.background.invalid");
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return retry("party.materialized_only");
		}
		final OperationClaim claim = acquireAcquisition(profileId, goal, goalRowVersion, acquisitionState, activityGeneration, tickSequence);
		if (!claim.acquired())
		{
			return claim.failure();
		}
		try (claim)
		{
			final PhantomBackgroundState state = claim.state();
			if (!state.acceptsBackgroundWork())
			{
				return retry("state.not_ready");
			}
			final TravelAdvance advance;
			try
			{
				final var nativeGate = nativeContextGate(profileId, state);
				if (nativeGate != null) { return nativeGate; }
				advance = _authority.advanceAcquisitionTravel(state, acquisitionState.selectedSource(), FARM_TRAVEL_BUDGET_MILLIS);
			}
			catch (RuntimeException exception)
			{
				return OperationResult.replan("acquisition.travel.unsupported");
			}
			if (!advance.mutated())
			{
				return switch (advance.status())
				{
					case AT_DESTINATION -> OperationResult.success("acquisition.travel.at_destination");
					case EDGE_CLOSED, NO_ROUTE -> retry("acquisition.travel." + advance.status().name().toLowerCase());
					default -> OperationResult.replan("acquisition.travel." + advance.status().name().toLowerCase());
				};
			}
			final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), activityGeneration, tickSequence, ActionKind.ACQUISITION_TRAVEL, acquisitionState.selectedSource().npcId(), acquisitionState.selectedSource().anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), new AcquisitionIdentity(acquisitionState.selectedSource().sourceId(), acquisitionRowVersion, acquisitionState.targetItemId(), acquisitionState.hashes().catalog(), acquisitionState.hashes().background()));
			final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(), advance.position(), advance.clock(), Map.of(), state.autoGetSkills());
			return commit(claim, command);
		}
	}

	public Optional<PhantomBackgroundState> acquisitionSnapshot(long profileId)
	{
		final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
		return loaded.successful() ? Optional.ofNullable(loaded.state()) : Optional.empty();
	}

	/** Exact historical prerequisite; signal delivery follows the completed scalar read outside DB locks. */
	PhantomBackgroundTransaction.NativeContextResult historicalNativeContext(long profileId, PhantomBackgroundState expected)
	{
		return historicalNativeContext(profileId, expected, false);
	}

	PhantomBackgroundTransaction.NativeContextResult historicalNativeContext(long profileId, PhantomBackgroundState expected, boolean logicalPreparation)
	{
		return historicalNativeContext(profileId, expected, logicalPreparation, true);
	}

	PhantomBackgroundTransaction.NativeContextResult historicalNativeContext(long profileId, PhantomBackgroundState expected, boolean logicalPreparation, boolean publishDemand)
	{
		Objects.requireNonNull(expected, "expected");
		if (_state != ServiceState.RUNNING) { return PhantomBackgroundTransaction.NativeContextResult.rejected(PhantomBackgroundTransaction.Status.BACKEND_FAILURE); }
		final var proof = transaction(() -> _transactions.nativeContext(profileId, expected.identity().characterObjectId()));
		if ((proof.status() != PhantomBackgroundTransaction.Status.SUCCESS) && (proof.status() != PhantomBackgroundTransaction.Status.NATIVE_CONTEXT_REQUIRED)) { return proof; }
		if (!expected.equals(proof.state())) { return PhantomBackgroundTransaction.NativeContextResult.rejected(PhantomBackgroundTransaction.Status.STATE_CONFLICT); }
		if ((_state != ServiceState.RUNNING) || (proof.context() == null)) { return PhantomBackgroundTransaction.NativeContextResult.rejected(PhantomBackgroundTransaction.Status.BACKEND_FAILURE); }
		if (publishDemand) { publishHistoricalNativeContext(profileId, expected, proof, logicalPreparation); }
		return _state == ServiceState.RUNNING ? proof : PhantomBackgroundTransaction.NativeContextResult.rejected(PhantomBackgroundTransaction.Status.BACKEND_FAILURE);
	}

	void publishHistoricalNativeContext(long profileId, PhantomBackgroundState expected, PhantomBackgroundTransaction.NativeContextResult proof, boolean logicalPreparation)
	{
		if (_state == ServiceState.RUNNING && expected.equals(proof.state()) && proof.context() != null
			&& expected.state() != State.VERIFY_PENDING && proof.context().phase() != PhantomNativeContext.Phase.PENDING)
		{
			updateNativeContextSignal(profileId, proof, logicalPreparation || historicalNativeContextRequired(profileId, expected, proof.context()));
		}
	}

	PhantomMaterializationService.ResultStatus refreshHistoricalNativeStats(long profileId, PhantomBackgroundTransaction.NativeContextResult source,
		PhantomBackgroundState.Hashes targetHashes, PhantomGoal goal, PhantomProfileComponent goalRow, PhantomProfileComponent claim,
		Map<String, Optional<PhantomProfileComponent>> guards, java.util.function.Predicate<PhantomBackgroundState> sourceCurrent,
		java.util.function.BooleanSupplier current, java.util.function.BooleanSupplier exactClaim, Runnable admitted, Runnable committed, boolean restOnly)
	{
		final var before = source.state();
		return _materialization.get().refreshNativeStats(profileId, new PhantomBackgroundCatchupStateCodec().decode(claim.payload()).requestId(), new java.util.function.Function<>()
		{
			private PhantomBackgroundTransaction.NativeStatRefresh _refresh;
			private PhantomBackgroundState _captured;
			private PhantomNativeContext.Capture _scalar;
			private boolean _unknown;

			@Override
			public PhantomMaterializationService.ResultStatus apply(Player player)
			{
				if (!claimTransition(profileId, TransitionKind.NATIVE_STAT_REFRESH))
				{
					if (_unknown) { throw new IllegalStateException("Native stat STORE owner still awaits reconciliation"); }
					return PhantomMaterializationService.ResultStatus.NATIVE_STATS_STALE;
				}
				try
				{
					return captureAndStore(player);
				}
				finally { releaseTransition(profileId, TransitionKind.NATIVE_STAT_REFRESH); }
			}

			private PhantomMaterializationService.ResultStatus captureAndStore(Player player)
			{
				if (_refresh == null)
				{
					if (!canWrite(player)) { return PhantomMaterializationService.ResultStatus.NATIVE_STATS_STALE; }
					final var proof = transaction(() -> _transactions.nativeContext(profileId, player.getObjectId()));
					if (!source.sameNativeSource(proof) || proof.canonicalPoints() != player.getVitalityPoints())
					{
						return PhantomMaterializationService.ResultStatus.NATIVE_STATS_STALE;
					}
					try
					{
						final var previous = new PhantomBackgroundTransaction.Result(PhantomBackgroundTransaction.Status.SUCCESS, before);
						_captured = refreshNativeVitalsLocked(profileId, player, previous, new StringBuilder(), targetHashes, true, goal);
						if (_captured == null || !sourceCurrent.test(_captured.withState(State.READY))
							|| restOnly && !before.equals(_captured.withState(State.READY)))
						{
							return PhantomMaterializationService.ResultStatus.NATIVE_STATS_UNSUPPORTED;
						}
						_scalar = _authority.captureNativeContext(player, _captured);
						if (_scalar.eligibility() != PhantomNativeContext.Eligibility.SUPPORTED || _scalar.policy() == null
							|| !_scalar.policy().permits(PhantomBackgroundSimulationPolicy.Operation.FARM, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint()))
						{
							return PhantomMaterializationService.ResultStatus.NATIVE_STATS_UNSUPPORTED;
						}
						if (restOnly && (!source.context().afterPolicy().equals(_scalar.policy()) || _scalar.rest() == null
							|| !_scalar.rest().matches(before.vitals()) || !_scalar.rest().currentRates()
							|| _scalar.rest().recover(before.vitals()).equals(before.vitals())))
						{
							return PhantomMaterializationService.ResultStatus.NATIVE_STATS_UNSUPPORTED;
						}
					}
					catch (IllegalArgumentException unsupported) { return PhantomMaterializationService.ResultStatus.NATIVE_STATS_UNSUPPORTED; }
					_refresh = new PhantomBackgroundTransaction.NativeStatRefresh(source, claim, goalRow, guards,
						player.nativeStatLearnedSkills(), () -> canWrite(player), restOnly);
				}
				var result = transaction(() -> _transactions.refreshNativeStats(_captured, goal, _scalar, _refresh, _unknown));
				if (result.status() == PhantomBackgroundTransaction.Status.COMMIT_OUTCOME_UNKNOWN)
				{
					_unknown = true;
					result = transaction(() -> _transactions.refreshNativeStats(_captured, goal, _scalar, _refresh, true));
				}
				if (result.status() == PhantomBackgroundTransaction.Status.SUCCESS || result.status() == PhantomBackgroundTransaction.Status.IDEMPOTENT)
				{
					committed.run();
					return PhantomMaterializationService.ResultStatus.SUCCESS;
				}
				if (_unknown && result.status() != PhantomBackgroundTransaction.Status.NATIVE_STATS_BEFORE_VERIFIED)
				{
					throw new IllegalStateException("Native stat STORE outcome unverified: " + result.status());
				}
				return PhantomMaterializationService.ResultStatus.NATIVE_STATS_STALE;
			}

			private boolean canWrite(Player player)
			{
				final var owner = player.getNativeWorkOwner();
				return _state == ServiceState.RUNNING && _transitions.get(profileId) == TransitionKind.NATIVE_STAT_REFRESH
					&& player.isNativeStatProjection() && player.isOnlineInt() == 0 && player.getObjectId() == before.identity().characterObjectId()
					&& owner != null && owner.player() == player && owner.isCurrent() && owner.sealed()
					&& World.getInstance().getPlayer(player.getObjectId()) == null && World.getInstance().findObject(player.getObjectId()) == null
					&& targetHashes.equals(_authority.hashes()) && current.getAsBoolean()
					&& (!restOnly || _historicalRestAllowed.test(profileId, goal) && canRefreshRestHere(before, goal));
			}
		}, () -> _state == ServiceState.RUNNING && targetHashes.equals(_authority.hashes()) && exactClaim.getAsBoolean()
			&& current.getAsBoolean(), admitted);
	}

	void countNativeStats(String outcome, long value) { addVirtualFarmCount("NATIVE_STATS." + outcome, value); }

	/** Shared historical handoff admission; callers retain their exact state/context/claim guards. */
	static boolean historicalNativeContextRequired(PhantomBackgroundState state, PhantomNativeContext context)
	{
		return historicalNativeContextRequired(state, context, false);
	}

	/** The existing Party owner forbids simulation; it may request only the already fenced typed native handoff. */
	boolean historicalNativeContextRequired(long profileId, PhantomBackgroundState state, PhantomNativeContext context)
	{
		return historicalNativeContextRequired(state, context, _partyParticipation.blocksBackground(profileId));
	}

	static boolean historicalNativeContextRequired(PhantomBackgroundState state, PhantomNativeContext context, boolean partyNativeOnly)
	{
		final var operation = context.afterPolicy() != null && !context.afterPolicy().farmPosition()
			? PhantomBackgroundSimulationPolicy.Operation.TRAVEL : PhantomBackgroundSimulationPolicy.Operation.FARM;
		// Completed arrival retains its typed fence until canonical capture of the exact World Player.
		final boolean completedOffscreen = state != null && state.state() == State.READY
			&& PhantomOffscreenOutdoorTravel.taggedReceipt(state) && !PhantomOffscreenOutdoorTravel.pendingDebt(state);
		final String rules = L2jPhantomBackgroundAuthority.configuredSimulationFingerprint();
		if (canAdvanceDeadIdle(state)) { return partyNativeOnly || !permitsDeadIdle(state, context, rules); }
		final boolean deadNeedsRecovery = state != null && state.state() == State.DEAD && !context.simulationEligible();
		return partyNativeOnly || completedOffscreen || deadNeedsRecovery || !context.permits(operation, rules);
	}

	static boolean canAdvanceDeadIdle(PhantomBackgroundState state)
	{
		return state != null && state.state() == State.DEAD && state.clock().residualTravelMillis() == 0
			&& !PhantomOffscreenOutdoorTravel.taggedReceipt(state);
	}

	static boolean permitsDeadIdle(PhantomBackgroundState state, PhantomNativeContext context, String currentRules)
	{
		// DEAD spends owned historical time without changing the Player or consuming vitality.
		// Callers supply the context bound to the durable state.
		if (context == null || !context.identity().equals(state.identity())) { return false; }
		if (!canAdvanceDeadIdle(state) || context.afterPolicy() == null) { return context.simulationEligible(); }
		return context.phase() == PhantomNativeContext.Phase.COMPLETED && !context.requiresCanonicalRefresh()
			&& context.afterPolicy().rulesFingerprint().equals(currentRules);
	}

	/** Uses the ordinary historical identity lease and transaction receipt to finish a pending commit. */
	public OperationResult reconcileHistoricalPending(long profileId, PhantomGoal goal, long generation, long nextOrdinal)
	{
		final OperationClaim claim = acquire(profileId, goal, generation, nextOrdinal, true);
		if (!claim.acquired()) { return claim.failure(); }
		try (claim)
		{
			return ((claim.state().state() == State.READY) || (claim.state().state() == State.DEAD)) ? OperationResult.success("background.verify_pending_reconciled") : OperationResult.replan("background.state_invalid");
		}
	}

	/** Durable recovery precedes historical eligibility, under the same exclusive absent-Player lease. */
	public OperationResult recoverAbandonedMaterialization(long profileId)
	{
		if (!claimTransition(profileId, TransitionKind.MATERIALIZING))
		{
			return retry("recovery.transition_busy");
		}
		Lease lease = null;
		try
		{
			final PhantomProfile profile = _profiles.find(profileId).orElse(null);
			if ((profile == null) || (profile.characterObjectId() == null))
			{
				return OperationResult.replan("recovery.profile_unlinked");
			}
			final int characterObjectId = profile.characterObjectId();
			lease = _identities.tryAcquire(characterObjectId, OwnerKind.BACKGROUND);
			if (lease == null)
			{
				return retry("recovery.identity_busy");
			}
			increment(_currentIdentityLeases, _peakIdentityLeases);
			if ((_materialization.get().find(profileId).isPresent()) || (World.getInstance().getPlayer(characterObjectId) != null) || (World.getInstance().findObject(characterObjectId) != null) || PlayerAutoSaveTaskManager.getInstance().containsObjectId(characterObjectId))
			{
				return retry("recovery.runtime_busy");
			}
			final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
			if (!loaded.successful() || (loaded.state() == null) || ((loaded.state().state() != State.MATERIALIZED) && (loaded.state().state() != State.VERIFY_PENDING)) || (loaded.state().identity().profileId() != profileId) || (loaded.state().identity().characterObjectId() != characterObjectId))
			{
				return OperationResult.replan("recovery.background_state_invalid");
			}
			final Lease recoveryLease = lease;
			PhantomBackgroundTransaction.Result recovered = loaded.state().state() == State.VERIFY_PENDING
				? transaction(() -> _transactions.reconcileVerifyPending(profileId, characterObjectId, recoveryLease))
				: transaction(() -> _transactions.abortMaterialization(profileId, characterObjectId));
			if (recovered.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT) { return OperationResult.success("recovery.abandoned_absent_restored"); }
			if (recovered.successful() && (recovered.state() != null) && (recovered.state().state() == State.MATERIALIZED))
			{
				// Keep the lease/transition through a bounded abandoned transition; no actor may enter between steps.
				recovered = transaction(() -> _transactions.abortMaterialization(profileId, characterObjectId));
			}
			if (recovered.successful() && (recovered.state() != null) && ((recovered.state().state() == State.READY) || (recovered.state().state() == State.DEAD)))
			{
				final var observer = _recoveryObserver;
				if (observer != null)
				{
					try { observer.accept(profileId, recovered.state()); }
					catch (Throwable ignored) { /* An observational failure cannot change a confirmed durable recovery. */ }
				}
				return OperationResult.success("recovery.abandoned_materialization_reconciled");
			}
			return mapTransactionFailure(recovered.status());
		}
		finally
		{
			closeLease(lease);
			releaseTransition(profileId, TransitionKind.MATERIALIZING);
		}
	}

	/** Apply one externally attested legacy repair only when the runtime no longer owns the Player. */
	public OperationResult recoverAttestedLegacyHeadlessDrift(PhantomBackgroundTransaction.LegacyHeadlessWitness witness)
	{
		Objects.requireNonNull(witness, "witness");
		return recoverAttestedLegacy(witness.profileId(), witness.characterObjectId(), () -> _transactions.recoverAttestedLegacyHeadlessDrift(witness));
	}

	public OperationResult recoverAttestedLegacyMaterializedDrift(PhantomBackgroundTransaction.LegacyMaterializedWitness witness)
	{
		Objects.requireNonNull(witness, "witness");
		return recoverAttestedLegacy(witness.profileId(), witness.characterObjectId(), () -> _transactions.recoverAttestedLegacyMaterializedDrift(witness));
	}

	private OperationResult recoverAttestedLegacy(long profileId, int characterObjectId, Supplier<PhantomBackgroundTransaction.Result> repair)
	{
		if (!claimTransition(profileId, TransitionKind.MATERIALIZING))
		{
			return retry("recovery.legacy.transition_busy");
		}
		Lease lease = null;
		try
		{
			final PhantomProfile profile = _profiles.find(profileId).orElse(null);
			if ((profile == null) || (profile.characterObjectId() == null) || (profile.characterObjectId() != characterObjectId))
			{
				return OperationResult.replan("recovery.legacy.profile_unlinked");
			}
			lease = _identities.tryAcquire(characterObjectId, OwnerKind.BACKGROUND);
			if (lease == null)
			{
				return retry("recovery.legacy.identity_busy");
			}
			increment(_currentIdentityLeases, _peakIdentityLeases);
			if ((_materialization.get().find(profileId).isPresent()) || (World.getInstance().getPlayer(characterObjectId) != null) || (World.getInstance().findObject(characterObjectId) != null) || PlayerAutoSaveTaskManager.getInstance().containsObjectId(characterObjectId))
			{
				return retry("recovery.legacy.runtime_busy");
			}
			final PhantomBackgroundTransaction.Result recovered = transaction(repair);
			if (recovered.successful() && (recovered.state() != null) && ((recovered.state().state() == State.READY) || (recovered.state().state() == State.DEAD)))
			{
				return OperationResult.success("recovery.legacy.attested_reconciled");
			}
			return OperationResult.inconsistent("recovery.legacy." + recovered.status().name().toLowerCase());
		}
		finally
		{
			closeLease(lease);
			releaseTransition(profileId, TransitionKind.MATERIALIZING);
		}
	}

	public Optional<PhantomGoal> ordinaryGoal(long profileId)
	{
		return _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).filter(goal -> PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType()));
	}
	/** Physical travel only; accepting an idle root here never admits solo farming or AutoPlay. */
	Optional<PhantomGoal> ordinaryTravelGoal(long profileId)
	{
		return _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).filter(goal -> PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType()) || PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, goal));
	}
	/** Recovery control only; ordinary gameplay and arrival remain farm-only. */
	public boolean isCurrentRecoveryGoal(long profileId, PhantomGoal expected)
	{
		return recoveryGoalCurrent(profileId, expected, _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null));
	}
	static boolean recoveryGoalCurrent(long profileId, PhantomGoal expected, PhantomGoal actual)
	{
		if (expected == null || !Objects.equals(expected, actual)) { return false; }
		if (PhantomBackgroundGoalSpec.GOAL_TYPE.equals(actual.goalType())) { return true; }
		if (!PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE.equals(actual.goalType())) { return false; }
		try { PhantomHistoricalBackgroundPlanner.visiblePredecessor(profileId, actual); return true; }
		catch (IllegalArgumentException malformed) { return false; }
	}

	/** Called under the canonical Player action lease after native route arrival. */
	public enum VisibleStoreStatus { SUCCESS, RETRY, PROFILE_FENCED }
	public record VisibleStoreResult(VisibleStoreStatus status, String reason) { }

	/** Pending native store is a control operation, never ordinary gameplay admission. */
	public boolean hasVisibleOwnedStorePending(long profileId, PhantomGoal goal)
	{
		final var entry = _materialization.get().find(profileId).orElse(null);
		if ((entry == null) || !entry.worldPresent() || !entry.actionAdmissionOpen() || (entry.cleanupPhase() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.CleanupPhase.NONE)) { return false; }
		final Player player = World.getInstance().getPlayer(entry.characterObjectId());
		return (player != null) && (player.getClient() == null) && !player.isDead() && !player.isInParty() && pendingStoreOwnerCurrent(profileId, player, goal);
	}

	public VisibleStoreResult resumeVisibleOwnedStore(long profileId, Player player, PhantomGoal goal)
	{
		final var checkpoint = _visibleCheckpoints.get(profileId);
		if (checkpoint != null && checkpoint.player == player && checkpoint.goal.equals(goal))
		{
			final var result = runVisibleCheckpoint(checkpoint);
			return new VisibleStoreResult(result.outcome() == CheckpointOutcome.RESUME ? VisibleStoreStatus.SUCCESS : VisibleStoreStatus.RETRY, result.outcome() + ":" + result.reason());
		}
		if ((_state != ServiceState.RUNNING) || _transitions.containsKey(profileId)) { return new VisibleStoreResult(VisibleStoreStatus.RETRY, "owned_store.service_or_transition"); }
		// A failed checkpoint has no ordinary ActionLease. Validate its exact control lifetime.
		if (!pendingStoreOwnerCurrent(profileId, player, goal)) { return new VisibleStoreResult(VisibleStoreStatus.PROFILE_FENCED, "owned_store.live_owner_or_intent_missing"); }
		try
		{
			return org.l2jmobius.gameserver.model.actor.PlayerNativeWork.pendingStoreCheckpoint(player, this, () ->
			{
				if (!pendingStoreOwnerCurrent(profileId, player, goal)) { return new VisibleStoreResult(VisibleStoreStatus.PROFILE_FENCED, "owned_store.checkpoint_owner_changed"); }
				return new VisibleStoreResult(player.resumePendingOwnedStore(this, goal == null ? 0 : goal.goalId(), goal == null ? 0 : goal.revision()) ? VisibleStoreStatus.SUCCESS : VisibleStoreStatus.RETRY, "owned_store.live_resume");
			});
		}
		catch (RuntimeException failure)
		{
			return new VisibleStoreResult(VisibleStoreStatus.PROFILE_FENCED, "owned_store.live_resume:" + failure.getMessage());
		}
	}

	private boolean pendingStoreOwnerCurrent(long profileId, Player player, PhantomGoal goal)
	{
		final var entry = _materialization.get().find(profileId).orElse(null);
		final var owner = player.getNativeWorkOwner();
		return (_state == ServiceState.RUNNING) && !_transitions.containsKey(profileId) && (entry != null)
			&& (entry.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE)
			&& (entry.characterObjectId() == player.getObjectId()) && entry.identityLeaseRetained() && entry.outboundAttached()
			&& (owner != null) && (owner.player() == player) && owner.isCurrent() && (owner.epoch() == entry.materializedAtNanos())
			&& (World.getInstance().getPlayer(player.getObjectId()) == player) && (World.getInstance().findObject(player.getObjectId()) == player)
			&& player.hasHeadlessOutboundSession() && player.hasOwnedStoreBoundary(this) && player.hasPendingOwnedStore()
			&& Objects.equals(_goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null), goal);
	}

	public boolean captureVisibleArrival(long profileId, Player player, PhantomGoal goal, String anchorId)
	{
		final var owner = player.getNativeWorkOwner();
		if (owner instanceof PhantomNativeWorkScope scope)
		{
			final var candidate = new VisibleCheckpoint(profileId, player, scope, goal, anchorId);
			if (!visibleCheckpointOwnerCurrent(candidate)) { return false; }
			final var existing = _visibleCheckpoints.putIfAbsent(profileId, candidate);
			final var request = existing == null ? candidate : existing;
			if (request.player != player || request.scope != scope || !request.key.equals(candidate.key))
			{
				arrivalCaptureRefused(request, "capture.existing_request");
				return arrivalCaptureRefused(candidate, "capture.request_identity_mismatch");
			}
			final var result = runVisibleCheckpoint(request);
			if (result.outcome() == CheckpointOutcome.RESUME) { _visibleCheckpoints.remove(profileId, request); return true; }
			return false;
		}
		try
		{
			return org.l2jmobius.gameserver.model.actor.PlayerNativeWork.checkpoint(player, () ->
			{
				checkpointStage(player, "CAPTURE");
				return captureVisibleArrivalQuiescent(profileId, player, goal, anchorId);
			});
		}
		catch (RuntimeException failure) { if (owner instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope) { scope.recordCheckpointFailure(failure); } return false; }
	}

	/** Scheduler preflight finishes the admitted store before ordinary admission; no ActionLease is required. */
	public Optional<CheckpointResult> continueVisibleCheckpoint(long profileId, PhantomGoal goal)
	{
		final var request = _visibleCheckpoints.get(profileId);
		if (request == null) { return Optional.empty(); }
		if (!request.scope.isCurrent()) { _visibleCheckpoints.remove(profileId, request); return Optional.empty(); }
		if (!request.goal.equals(goal))
		{
			if (request.executing.compareAndSet(false, true))
			{
				try
				{
					final var result = request.result;
					if (result != null && (result.outcome() == CheckpointOutcome.RETRY_BEFORE_WRITE || result.outcome() == CheckpointOutcome.RESUME)
						&& request.scope.open() && !request.player.hasPendingOwnedStore() && visibleCheckpointOwnerCurrent(request, false)
						&& _visibleCheckpoints.remove(profileId, request)) { return Optional.empty(); }
				}
				finally { request.executing.set(false); }
			}
			return Optional.of(new CheckpointResult(CheckpointOutcome.TERMINAL_RETAIN, "", "owned_checkpoint.goal_changed"));
		}
		return Optional.of(runVisibleCheckpoint(request));
	}

	boolean discardUnwrittenVisibleCheckpoint(long profileId, Player player, PhantomGoal goal)
	{
		if (player.hasPendingOwnedStore()) { return false; }
		final var request = _visibleCheckpoints.get(profileId);
		if (request == null) { return true; }
		if (request.player != player || !request.goal.equals(goal) || !request.executing.compareAndSet(false, true)) { return false; }
		try
		{
			final var result = request.result;
			return (result == null || result.outcome() == CheckpointOutcome.RETRY_BEFORE_WRITE) && request.scope.open()
				&& !player.hasPendingOwnedStore() && visibleCheckpointOwnerCurrent(request) && _visibleCheckpoints.remove(profileId, request);
		}
		finally { request.executing.set(false); }
	}

	private boolean visibleCheckpointOwnerCurrent(VisibleCheckpoint request)
	{
		return visibleCheckpointOwnerCurrent(request, true);
	}

	private boolean visibleCheckpointOwnerCurrent(VisibleCheckpoint request, boolean requireGoal)
	{
		final long id = request.key.profileId();
		final var entry = _materialization.get().find(id).orElse(null);
		if (_state != ServiceState.RUNNING) { return arrivalCaptureRefused(request, "capture.owner.service"); }
		if (_transitions.containsKey(id)) { return arrivalCaptureRefused(request, "capture.owner.transition"); }
		if (entry == null) { return arrivalCaptureRefused(request, "capture.owner.entry_absent"); }
		if (entry.state() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE) { return arrivalCaptureRefused(request, "capture.owner.entry_state"); }
		if (entry.cleanupPhase() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.CleanupPhase.NONE) { return arrivalCaptureRefused(request, "capture.owner.cleanup"); }
		if (entry.characterObjectId() != request.key.objectId()) { return arrivalCaptureRefused(request, "capture.owner.object"); }
		if (entry.materializedAtNanos() != request.key.epoch()) { return arrivalCaptureRefused(request, "capture.owner.epoch"); }
		if (!entry.identityLeaseRetained()) { return arrivalCaptureRefused(request, "capture.owner.identity"); }
		if (!entry.outboundAttached()) { return arrivalCaptureRefused(request, "capture.owner.outbound"); }
		if (!request.scope.isCurrent()) { return arrivalCaptureRefused(request, "capture.owner.scope"); }
		if (request.player.getNativeWorkOwner() != request.scope) { return arrivalCaptureRefused(request, "capture.owner.native_owner"); }
		if (request.player.getClient() != null) { return arrivalCaptureRefused(request, "capture.owner.client"); }
		if (World.getInstance().getPlayer(request.key.objectId()) != request.player) { return arrivalCaptureRefused(request, "capture.owner.world_player"); }
		if (World.getInstance().findObject(request.key.objectId()) != request.player) { return arrivalCaptureRefused(request, "capture.owner.world_object"); }
		if (!request.player.hasHeadlessOutboundSession()) { return arrivalCaptureRefused(request, "capture.owner.headless"); }
		if (!request.player.hasOwnedStoreBoundary(this)) { return arrivalCaptureRefused(request, "capture.owner.store_boundary"); }
		if (requireGoal && !Objects.equals(_goals.load(id).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null), request.goal)) { return arrivalCaptureRefused(request, "capture.owner.current_goal"); }
		return true;
	}

	private static boolean arrivalCaptureRefused(VisibleCheckpoint request, String gate)
	{
		try
		{
			final var recorder = org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder.getInstance();
			if (recorder.isRecording())
			{
				recorder.record(request.key.profileId(), "VISIBLE_ARRIVAL_REFUSED", gate, Integer.toString(request.key.objectId()),
					request.anchor, request.key.epoch(), request.goal.goalId(), request.goal.revision());
			}
		}
		catch (Throwable ignored) { }
		return false;
	}

	private CheckpointResult runVisibleCheckpoint(VisibleCheckpoint request)
	{
		if (!visibleCheckpointOwnerCurrent(request)) { return new CheckpointResult(CheckpointOutcome.TERMINAL_RETAIN, "", "owned_checkpoint.owner_changed"); }
		final var last = request.result;
		if (last != null && (last.outcome() == CheckpointOutcome.RESUME || last.outcome() == CheckpointOutcome.VERIFY_WRITE_OUTCOME || last.outcome() == CheckpointOutcome.TERMINAL_RETAIN)) { return last; }
		if (last != null && last.outcome() == CheckpointOutcome.RETRY_BEFORE_WRITE && (System.nanoTime() < request.retryAfter || request.player.isInCombat())) { return last; }
		if (!request.executing.compareAndSet(false, true)) { return new CheckpointResult(CheckpointOutcome.WAIT_EARNED, "", "owned_checkpoint.executing"); }
		try
		{
			request.result = request.scope.ownedCheckpoint(request.key, () ->
			{
				if (!visibleCheckpointOwnerCurrent(request)) { throw new IllegalStateException("OWNED_CHECKPOINT_OWNER_CHANGED"); }
				if (last != null && (last.outcome() == CheckpointOutcome.RESOLVE_RECEIPT || last.outcome() == CheckpointOutcome.PUBLISH_COMMITTED) && ++request.recoveryAttempts > 3)
				{
					request.scope.retainOwnedCheckpoint(request.key, "owned_checkpoint.recovery_attempts_exhausted:" + last.reason());
					return false;
				}
				if (request.scope.ownedCheckpointNeedsPublication(request.key)) { return publishVisibleCheckpoint(request); }
				if (request.player.hasPendingOwnedStore())
				{
					if (!pendingStoreOwnerCurrent(request.key.profileId(), request.player, request.goal) || !request.player.resumePendingOwnedStore(this, request.goal.goalId(), request.goal.revision())) { return false; }
					return publishVisibleCheckpoint(request);
				}
				checkpointStage(request.player, "CAPTURE");
				return captureVisibleArrivalQuiescent(request.key.profileId(), request.player, request.goal, request.anchor);
			}, () -> enqueueVisibleCheckpoint(request));
			if (request.result.outcome() == CheckpointOutcome.RETRY_BEFORE_WRITE) { request.retryAfter = System.nanoTime() + 500_000_000L; }
			return request.result;
		}
		finally { request.executing.set(false); }
	}

	private void enqueueVisibleCheckpoint(VisibleCheckpoint request)
	{
		if (!request.queued.compareAndSet(false, true)) { return; }
		try
		{
			org.l2jmobius.commons.threads.ThreadPool.executeOrThrow(() ->
			{
				request.queued.set(false);
				if (_visibleCheckpoints.get(request.key.profileId()) == request) { runVisibleCheckpoint(request); }
			});
		}
		catch (RuntimeException failure)
		{
			request.queued.set(false);
			request.scope.recordCheckpointFailure(failure);
			request.result = new CheckpointResult(CheckpointOutcome.TERMINAL_RETAIN, "WAIT_EARNED", "owned_checkpoint.control_rejected:" + failure.getClass().getName());
		}
	}

	private boolean publishVisibleCheckpoint(VisibleCheckpoint request)
	{
		if (!visibleCheckpointOwnerCurrent(request) || request.player.hasPendingOwnedStore()) { return false; }
		final var stored = transaction(() -> _transactions.load(request.key.profileId()));
		if (!stored.successful() || stored.state() == null || stored.state().state() != State.MATERIALIZED) { request.scope.retainOwnedCheckpoint(request.key, "owned_checkpoint.finalized_state_not_exact:" + stored.status()); return false; }
		final var context = transaction(() -> _transactions.nativeContext(request.key.profileId(), request.key.objectId()));
		final var witness = request.runtimeWitness;
		if (context.status() != PhantomBackgroundTransaction.Status.SUCCESS || context.context() == null || context.context().phase() != PhantomNativeContext.Phase.COMPLETED
			|| !stored.state().equals(context.state()) || !context.matchesNativeLoad(request.player.getVitalityPoints())
			|| witness == null || !_authority.matchesRuntime(request.player, witness) || !ownedProjectionMatches(witness, stored.state())
			|| !captureOwnedInventory(request.player, stored.state()).inventory().equals(stored.state().inventory()))
		{
			request.scope.retainOwnedCheckpoint(request.key, "owned_checkpoint.finalized_runtime_not_exact");
			return false;
		}
		checkpointStage(request.player, "INDEX_PENDING");
		_committedPosition.accept(request.key.profileId(), stored.state().position());
		checkpointStage(request.player, "COMPLETED");
		return true;
	}

	/** Same MEDIUMINT projection as the existing transaction; raw witness remains separate and unchanged. */
	private static boolean ownedProjectionMatches(PhantomBackgroundState raw, PhantomBackgroundState durable)
	{
		final var v = raw.vitals();
		final var canonical = new PhantomBackgroundState.Vitals(Math.min(v.maximumHp(), Math.round(v.currentHp())), v.maximumHp(), Math.min(v.maximumMp(), Math.round(v.currentMp())), v.maximumMp(), Math.min(v.maximumCp(), Math.round(v.currentCp())), v.maximumCp());
		return raw.identity().equals(durable.identity()) && raw.progress().equals(durable.progress()) && raw.position().equals(durable.position()) && canonical.equals(durable.vitals());
	}

	private static void checkpointStage(Player player, String stage)
	{
		if (player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope) { scope.checkpointStage(stage); }
	}

	private boolean captureVisibleArrivalQuiescent(long profileId, Player player, PhantomGoal goal, String anchorId)
	{
		if ((_state != ServiceState.RUNNING) || player.isDead() || player.isInParty() || !player.hasHeadlessOutboundSession() || _transitions.containsKey(profileId) || (_operations.putIfAbsent(profileId, Boolean.TRUE) != null))
		{
			return false;
		}
		try
		{
			if (player.isInCombat() || player.getKarma() != 0) { throw new IllegalArgumentException("Canonical Player is in an unsupported background context. firstPredicate=" + (player.isInCombat() ? "combat" : "karma")); }
			final PhantomBackgroundState previous = acquisitionSnapshot(profileId).orElse(null);
			if ((previous == null) || (previous.state() != State.MATERIALIZED) || (previous.identity().characterObjectId() != player.getObjectId()))
			{
				return false;
			}
			final var position = new PhantomBackgroundState.Position(player.getInstanceId(), player.getX(), player.getY(), player.getZ(), player.getHeading(), anchorId);
			final var hint = new PhantomBackgroundState(previous.state(), previous.identity(), previous.progress(), previous.vitals(), position, previous.combat(), previous.loadout(), previous.inventory(), previous.autoGetSkills(), previous.clock(), previous.receipt(), previous.hashes());
			final PhantomBackgroundState captured = (PhantomAcquisitionGoalSpec.GOAL_TYPE.equals(goal.goalType())
				? _authority.captureOwnedNativeAcquisition(profileId, player, goal, hint, PhantomAcquisitionGoalSpec.parse(goal).itemId())
				: _authority.captureOwnedNative(profileId, player, goal, hint)).state();
			final var checkpoint = _visibleCheckpoints.get(profileId);
			if (checkpoint != null && checkpoint.player == player && checkpoint.goal.equals(goal)) { checkpoint.runtimeWitness = captured; }
			_transactions.lifecycleCheckpoint(PhantomBackgroundTransaction.FaultPoint.ARRIVAL_AFTER_CAPTURE);
			_arrivalCaptures.put(profileId, captured);
			checkpointStage(player, "INVENTORY_FLUSH");
			player.storeMe();
			_transactions.lifecycleCheckpoint(PhantomBackgroundTransaction.FaultPoint.ARRIVAL_AFTER_STORE);
			final var stored = transaction(() -> _transactions.load(profileId));
			if (!stored.successful() || (stored.state() == null) || (stored.state().state() != State.MATERIALIZED))
			{
				return false;
			}
			_transactions.lifecycleCheckpoint(PhantomBackgroundTransaction.FaultPoint.ARRIVAL_AFTER_BASELINE);
			checkpointStage(player, "INDEX_PENDING");
			_committedPosition.accept(profileId, stored.state().position());
			checkpointStage(player, "COMPLETED");
			return true;
		}
		finally
		{
			_arrivalCaptures.remove(profileId);
			_operations.remove(profileId);
		}
	}

	/** Owned store integration explicitly authorized after the guarded protocol matrix passed. */
	private void installOwnedStoreBoundary(long profileId, Player player)
	{
		final var owner = _identities.getOwnerSnapshot(player.getObjectId());
		if ((owner == null) || (owner.ownerKind() != OwnerKind.PHANTOM)) { throw new IllegalStateException("OWNED_STORE_IDENTITY_MISSING"); }
		if (player.hasOwnedStoreBoundary(this)) { return; }
		// First native farm work can move before the first durable background row.
		// Retain the factual admission capture under this exact Player/owner lifetime;
		// intent is never substituted for its initial, strictly validated source.
		final PhantomBackgroundState admittedSource = initialOwnedStoreSource(profileId, player);
		player.attachOwnedStoreBoundary(new Player.OwnedStoreBoundary()
		{
			@Override public Object ownerKey() { return PhantomBackgroundService.this; }
			private volatile PhantomOwnedStoreIntent _intent;
			private PhantomNativeContext.Capture _nativeCapture;
			private PhantomGoal _intentGoal;
			private long _sequence;
			private String _before;
			private String _kind;
			private boolean _recaptureAfterResume;
			private Player.OwnedStoreSnapshot _nativeOnlySnapshot;
			private long _nativeOnlyEpoch;
			private PlayerNativeWork.Owner _nativeOnlyOwner;
			private String _nativeOnlyInventory;
			private boolean _optionalRefusalLogged;

			@Override public boolean hasPending() { return _intent != null; }

			@Override
			public Player.OwnedStoreSnapshot beforePendingStore(long goalId, long revision)
			{
				if (_intent == null) { return null; }
				if ((_intentGoal == null ? goalId != 0 || revision != 0 : _intentGoal.goalId() != goalId || _intentGoal.revision() != revision)
					|| !Objects.equals(_goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null), _intentGoal)) { throw new IllegalStateException("OWNED_STORE_PENDING_GOAL_CHANGED"); }
				checkOwner();
				return resumeIntent();
			}

			@Override
			public Player.OwnedStoreSnapshot beforeStore()
			{
				try { return prepareStore(); }
				catch (RuntimeException failure) { org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.rejected(profileId, player, _intent, failure.getClass().getSimpleName() + ":" + failure.getMessage()); throw failure; }
			}

			private void checkOwner()
			{
				if (player.isNativeWorkManaged() && ((player.getNativeWorkOwner() == null) || !player.getNativeWorkOwner().sealed())) { throw new IllegalStateException("OWNED_STORE_NATIVE_NOT_SEALED"); }
				final int objectId = player.getObjectId();
				final var entry = _materialization.get().find(profileId).orElse(null);
				if (!owner.equals(_identities.getOwnerSnapshot(objectId)) || (entry == null) || (entry.characterObjectId() != objectId) || (player.getClient() != null) || ((World.getInstance().findObject(objectId) != null) && (World.getInstance().findObject(objectId) != player)) || PlayerAutoSaveTaskManager.getInstance().containsOtherObjectId(objectId, player)) { throw new IllegalStateException("OWNED_STORE_RUNTIME_OWNER_REJECTED"); }
				if ((_intent != null) && (_intent.materializedAtNanos() != entry.materializedAtNanos())) { throw new IllegalStateException("OWNED_STORE_PENDING_EPOCH_CHANGED"); }
			}

			private Player.OwnedStoreSnapshot resumeIntent()
			{
				if (_intent != null)
				{
					final var resumed = transaction(() -> _transactions.resumeOwnedStore(_intent));
					if (resumed.status() == PhantomBackgroundTransaction.Status.POST_COMMIT_VERIFICATION_FAILED)
					{
						_recaptureAfterResume = _cleanupStores.containsKey(profileId);
						if ((!_recaptureAfterResume && (!ownedProgressMatches(player, _intent.after()) || ((_nativeCapture != null) && (player.getVitalityPoints() != _nativeCapture.vitalityPoints())))) || !captureOwnedInventory(player, _intent.after()).inventory().equals(_intent.after().inventory())) { throw new IllegalStateException("OWNED_STORE_RETRY_RUNTIME_CHANGED"); }
						_before = org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.enabledFor(profileId, _intent.materializedAtNanos()) ? org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.snapshot(player) : null;
						_sequence = org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.begin(profileId, player, _kind, _intent);
						checkpointStage(player, "NATIVE_ATTEMPTED");
						return ownedSnapshot(player, _intent.after(), _nativeCapture == null ? -1 : _nativeCapture.vitalityPoints());
					}
					if (!resumed.successful()) { throw new IllegalStateException("OWNED_STORE_RESUME:" + resumed.status()); }
					checkpointStage(player, "FINALIZED");
					_intent = null;
					_nativeCapture = null;
				}
				return null;
			}

			private Player.OwnedStoreSnapshot prepareStore()
			{
				checkOwner();
				_nativeOnlySnapshot = null;
				final var resumed = resumeIntent();
				if (resumed != null) { return resumed; }
				final var entry = _materialization.get().find(profileId).orElseThrow();
				final var loaded = transaction(() -> _transactions.load(profileId));
				final var previous = loaded.successful() ? loaded.state() : null;
				if (!loaded.successful() && (loaded.status() != PhantomBackgroundTransaction.Status.STATE_ABSENT)) { throw new IllegalStateException("OWNED_STORE_BACKGROUND_READ:" + loaded.status()); }
				final var intentGoal = _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null);
				if ((intentGoal == null) && (previous == null)) { return nativeOnlyStore("GOAL_ABSENT"); }
				final var retained = previous != null && !PhantomGoalStateStore.nativeRootType(intentGoal) ? _goals.retainedNativeGoal(profileId, intentGoal) : null;
				final var goal = retained == null ? intentGoal : retained.goal();
				if (!PhantomAcquisitionGoalSpec.GOAL_TYPE.equals(goal.goalType()))
				{
					try { PhantomBackgroundGoalSpec.parseLifecycle(goal); }
					catch (IllegalArgumentException unsupported) { if (previous == null) { return nativeOnlyStore("UNSUPPORTED_LINEAGE"); } throw new IllegalStateException("OWNED_STORE_UNSUPPORTED_GOAL", unsupported); }
				}
				// Partial delivery retains the supported-goal karma refusal before optional fallback.
				if (player.getKarma() != 0) { throw new IllegalArgumentException("Canonical Player is in an unsupported background context. firstPredicate=karma"); }
				final boolean cleanup = _cleanupStores.containsKey(profileId);
				final var arrival = _arrivalCaptures.get(profileId);
				checkpointStage(player, "INVENTORY_FLUSH");
				player.getInventory().updateDatabase();
				final PhantomBackgroundState captured;
				final PhantomNativeContext.Capture nativeCapture;
				synchronized (player.getStatus())
				{
					if (arrival != null)
					{
						if (!_authority.matchesRuntime(player, arrival)) { throw new IllegalStateException("OWNED_STORE_CAPTURE_STALE"); }
						captured = arrival;
						nativeCapture = _authority.captureNativeContext(player, captured);
					}
					else
					{
						final var lineage = ownedStoreLineage(profileId, player.getObjectId(), _authority.hashes(), previous, admittedSource);
						final var capture = optionalFirstStoreCapture(lineage, () -> PhantomAcquisitionGoalSpec.GOAL_TYPE.equals(goal.goalType())
							? _authority.captureOwnedNativeAcquisition(profileId, player, goal, lineage, PhantomAcquisitionGoalSpec.parse(goal).itemId())
							: _authority.captureOwnedNative(profileId, player, goal, lineage));
						if (capture == null) { return nativeOnlyStore("STRICT_FIRST_LINEAGE_REFUSED", false); }
						captured = capture.state(); nativeCapture = capture.context();
					}
				}
				final State target = cleanup || (previous == null) || (previous.state() != State.MATERIALIZED) ? (captured.vitals().currentHp() == 0 ? State.DEAD : State.READY) : State.MATERIALIZED;
				final var witnessed = captureOwnedInventory(player, captured);
				final Runnable revalidateCleanupOwner = cleanup && arrival == null ? () ->
				{
					checkOwner();
					requireStoreTransition(profileId);
					if (_materialization.get().find(profileId).map(value -> value.materializedAtNanos() != entry.materializedAtNanos()).orElse(true)
						|| !Objects.equals(_goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null), intentGoal))
					{
						throw new IllegalStateException("OWNED_STORE_PREPARE_RETRY_AUTHORITY_CHANGED");
					}
				} : null;
				checkpointStage(player, "PREPARE_ATTEMPTED");
				final var prepared = transaction(() -> retained == null ? _transactions.prepareOwnedStore(witnessed, goal, entry.materializedAtNanos(), target, nativeCapture, revalidateCleanupOwner)
					: _transactions.prepareRetainedNativeStore(witnessed, retained, entry.materializedAtNanos(), target, nativeCapture, revalidateCleanupOwner));
				_intentGoal = intentGoal;
				_intent = prepared.intent();
				_nativeCapture = _intent == null ? null : nativeCapture;
				_kind = arrival != null ? "ARRIVAL_CAPTURE" : cleanup ? "CLEANUP_STORE" : "OTHER_OWNED_STORE";
				if (!prepared.successful()) { throw new IllegalStateException("OWNED_STORE_PREPARE:" + prepared.status()); }
				checkpointStage(player, "PREPARED");
				_before = org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.enabledFor(profileId, _intent.materializedAtNanos()) ? org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.snapshot(player) : null;
				_sequence = org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.begin(profileId, player, _kind, _intent);
				_transactions.lifecycleCheckpoint(PhantomBackgroundTransaction.FaultPoint.AFTER_OWNED_PREPARE);
				checkpointStage(player, "NATIVE_ATTEMPTED");
				return ownedSnapshot(player, _intent.after(), _nativeCapture.vitalityPoints());
			}

			private Player.OwnedStoreSnapshot nativeOnlyStore(String reason) { return nativeOnlyStore(reason, true); }
			private Player.OwnedStoreSnapshot nativeOnlyStore(String reason, boolean flushInventory)
			{
				checkOwner();
				if (flushInventory) { player.getInventory().updateDatabase(); }
				_nativeOnlyEpoch = _materialization.get().find(profileId).orElseThrow().materializedAtNanos();
				_nativeOnlyOwner = player.getNativeWorkOwner();
				synchronized (player.getStatus()) { _nativeOnlySnapshot = factualOwnedSnapshot(player); }
				_nativeOnlyInventory = factualInventoryHash(player);
				if (!_optionalRefusalLogged)
				{
					System.getLogger(PhantomBackgroundService.class.getName()).log(System.Logger.Level.WARNING, "OWNED_STORE_OPTIONAL_LINEAGE_REFUSED profile=" + profileId + " epoch=" + _nativeOnlyEpoch + " reason=" + reason + " lineageSaved=false nativeStorePending=true");
					_optionalRefusalLogged = true;
				}
				return _nativeOnlySnapshot;
			}

			@Override
			public void afterStore(boolean nativeStoreCompleted)
			{
				if (_nativeOnlySnapshot != null)
				{
					checkOwner();
					if ((_materialization.get().find(profileId).orElseThrow().materializedAtNanos() != _nativeOnlyEpoch) || player.getNativeWorkOwner() != _nativeOnlyOwner) { throw new IllegalStateException("OWNED_STORE_NATIVE_ONLY_EPOCH_CHANGED"); }
					if (!nativeStoreCompleted) { return; }
					final var current = transaction(() -> _transactions.load(profileId));
					if (current.status() != PhantomBackgroundTransaction.Status.STATE_ABSENT) { throw new IllegalStateException("OWNED_STORE_NATIVE_ONLY_LINEAGE_CHANGED:" + current.status()); }
					synchronized (player.getStatus()) { if (!_nativeOnlySnapshot.equals(factualOwnedSnapshot(player))) { throw new IllegalStateException("OWNED_STORE_NATIVE_ONLY_FACTS_CHANGED"); } }
					if (!_nativeOnlyInventory.equals(factualInventoryHash(player))) { throw new IllegalStateException("OWNED_STORE_NATIVE_ONLY_INVENTORY_CHANGED"); }
					_transactions.verifyNativeOnlyStore(profileId, player.getObjectId(), _nativeOnlySnapshot, _nativeOnlyInventory);
					_nativeOnlySnapshot = null;
					return;
				}
				if (_intent == null) { return; }
				String status = nativeStoreCompleted ? "FINALIZE_NOT_REACHED" : "NATIVE_STORE_THROW";
				boolean finalizedSuccessfully = false;
				final boolean recaptureCleanup = _recaptureAfterResume;
				_recaptureAfterResume = false;
				PhantomBackgroundState completedState = null;
				final String after = org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.enabledFor(profileId, _intent.materializedAtNanos()) ? org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.snapshot(player) : null;
				try
				{
					if (!nativeStoreCompleted) { return; }
					_transactions.lifecycleCheckpoint(PhantomBackgroundTransaction.FaultPoint.AFTER_OWNED_NATIVE_STORE);
					final var finalized = transaction(() -> _transactions.finalizeOwnedStore(profileId, player.getObjectId(), _intent.materializedAtNanos()));
					status = finalized.status().name();
					completedState = finalized.state();
					if (!finalized.successful()) { throw new IllegalStateException("OWNED_STORE_FINALIZE:" + status); }
					finalizedSuccessfully = true;
					checkpointStage(player, "FINALIZED");
					if ((!recaptureCleanup && (!ownedProgressMatches(player, _intent.after()) || ((_nativeCapture != null) && (player.getVitalityPoints() != _nativeCapture.vitalityPoints())))) || !captureOwnedInventory(player, _intent.after()).inventory().equals(_intent.after().inventory())) { status = "RUNTIME_CHANGED_AFTER_FINALIZE"; throw new IllegalStateException("OWNED_STORE_RUNTIME_CHANGED_AFTER_FINALIZE"); }
					if (!recaptureCleanup && "CLEANUP_STORE".equals(_kind) && completedState.state() == State.READY)
					{
						recordNativeTownReturnStore(profileId, player.getObjectId(), _intent.materializedAtNanos());
					}
				}
				finally
				{
					org.l2jmobius.gameserver.localplay.LocalPlayPhantomStoreJournal.end(profileId, player, _kind, _intent, _sequence, _before, after, status, completedState);
					if (finalizedSuccessfully) { _intent = null; _nativeCapture = null; }
				}
				// Finish the old receipt first, then take one fresh cleanup snapshot. The second call cannot recursively resume this completed receipt.
				if (recaptureCleanup && finalizedSuccessfully) { player.storeMe(); }
			}
		});
	}

	private static PhantomBackgroundAuthority.NativeCapture optionalFirstStoreCapture(PhantomBackgroundState lineage, Supplier<PhantomBackgroundAuthority.NativeCapture> capture)
	{
		try { return capture.get(); }
		catch (IllegalArgumentException strictRefusal) { if (lineage != null) { throw strictRefusal; } return null; }
	}

	private static Player.OwnedStoreSnapshot factualOwnedSnapshot(Player player)
	{
		return new Player.OwnedStoreSnapshot(player.getCurrentHp(), player.getMaxHp(), player.getCurrentMp(), player.getMaxMp(), player.getCurrentCp(), player.getMaxCp(), player.getX(), player.getY(), player.getZ(), player.getHeading(), player.getLevel(), player.getExp(), player.getSp(), player.getExpBeforeDeath(), player.getActiveClass(), player.getRace().ordinal(), player.getClassIndex(), player.getStat().getBaseLevel(), player.getStat().getBaseExp(), player.getStat().getBaseSp(), player.getVitalityPoints());
	}

	private static String factualInventoryHash(Player player)
	{
		return PhantomBackgroundInventoryHash.compute(player.getInventory().getItems().stream().filter(item -> item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.INVENTORY || item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.PAPERDOLL).map(item -> new PhantomBackgroundInventoryHash.CanonicalItem(item.getObjectId(), item.getId(), item.getCount(), PhantomBackgroundState.ItemLocation.valueOf(item.getItemLocation().name()))).toList());
	}

	private PhantomBackgroundState initialOwnedStoreSource(long profileId, Player player)
	{
		final var loaded = transaction(() -> _transactions.load(profileId));
		if (loaded.status() != PhantomBackgroundTransaction.Status.STATE_ABSENT)
		{
			if (!loaded.successful()) { throw new IllegalStateException("OWNED_STORE_ADMITTED_SOURCE_READ:" + loaded.status()); }
			return null;
		}
		final var goal = _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null);
		if (goal == null) { return null; }
		final boolean acquisition = PhantomAcquisitionGoalSpec.GOAL_TYPE.equals(goal.goalType());
		final int acquisitionItem;
		if (acquisition) { acquisitionItem = PhantomAcquisitionGoalSpec.parse(goal).itemId(); }
		else
		{
			try { PhantomBackgroundGoalSpec.parseLifecycle(goal); }
			catch (IllegalArgumentException unsupported) { return null; }
			acquisitionItem = 0;
		}
		synchronized (player.getStatus())
		{
			try
			{
				return acquisition ? _authority.captureOwnedNativeAcquisition(profileId, player, goal, null, acquisitionItem).state()
					: _authority.captureOwnedNative(profileId, player, goal, null).state();
			}
			catch (IllegalArgumentException unprovenSource)
			{
				// Optional admission lineage must not turn a strict capture refusal into
				// a new load gate. A later first STORE still requires its strict source.
				return null;
			}
		}
	}

	private static PhantomBackgroundState ownedStoreLineage(long profileId, int objectId, PhantomBackgroundState.Hashes hashes, PhantomBackgroundState durable, PhantomBackgroundState admitted)
	{
		if (durable != null) { return durable; }
		if (admitted != null && (admitted.identity().profileId() != profileId || admitted.identity().characterObjectId() != objectId || admitted.state() != State.MATERIALIZED || !admitted.hashes().equals(hashes)))
		{
			throw new IllegalStateException("OWNED_STORE_ADMITTED_SOURCE_CHANGED");
		}
		return admitted;
	}

	private static boolean ownedProgressMatches(Player player, PhantomBackgroundState state)
	{
		return (player.getClassIndex() == state.identity().classIndex()) && (player.getActiveClass() == state.identity().activeClassId()) && (player.getRace().ordinal() == state.identity().raceOrdinal()) && (player.getLevel() == state.progress().level()) && (player.getExp() == state.progress().experience()) && (player.getSp() == state.progress().skillPoints()) && (player.getExpBeforeDeath() == state.progress().experienceBeforeDeath());
	}

	private static Player.OwnedStoreSnapshot ownedSnapshot(Player player, PhantomBackgroundState state, int vitalityPoints)
	{
		final var v = state.vitals(); final var p = state.position(); final var progress = state.progress(); final var identity = state.identity();
		return new Player.OwnedStoreSnapshot(v.currentHp(), (int) v.maximumHp(), v.currentMp(), (int) v.maximumMp(), v.currentCp(), (int) v.maximumCp(), p.x(), p.y(), p.z(), p.heading(), progress.level(), progress.experience(), progress.skillPoints(), progress.experienceBeforeDeath(), identity.activeClassId(), identity.raceOrdinal(), identity.classIndex(), identity.classIndex() == 0 ? progress.level() : player.getStat().getBaseLevel(), identity.classIndex() == 0 ? progress.experience() : player.getStat().getBaseExp(), identity.classIndex() == 0 ? progress.skillPoints() : player.getStat().getBaseSp(), vitalityPoints);
	}

	/** One immutable enumeration; compare the same INVENTORY/PAPERDOLL facts as the durable transaction. */
	private static PhantomBackgroundState captureOwnedInventory(Player player, PhantomBackgroundState state)
	{
		final var items = player.getInventory().getItems().stream().filter(item -> (item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.INVENTORY) || (item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.PAPERDOLL)).map(item -> new PhantomBackgroundState.ItemObject(item.getObjectId(), item.getId(), item.getCount(), item.isStackable(), PhantomBackgroundState.ItemLocation.valueOf(item.getItemLocation().name()))).sorted(java.util.Comparator.comparingInt(PhantomBackgroundState.ItemObject::objectId)).toList();
		final var mutable = java.util.Set.copyOf(state.inventory().mutableItemIds());
		final var equipped = state.inventory().objects().stream().filter(item -> item.location() == PhantomBackgroundState.ItemLocation.PAPERDOLL).map(PhantomBackgroundState.ItemObject::objectId).collect(java.util.stream.Collectors.toSet());
		final var tracked = items.stream().filter(item -> (item.location() == PhantomBackgroundState.ItemLocation.INVENTORY) ? mutable.contains(item.itemId()) : equipped.contains(item.objectId())).toList();
		if (!tracked.equals(state.inventory().objects())) { throw new IllegalStateException("OWNED_STORE_INVENTORY_CAPTURE_STALE"); }
		long load = 0; int slots = 0;
		for (var item : items) { load = Math.addExact(load, Math.multiplyExact(item.count(), org.l2jmobius.gameserver.data.xml.ItemData.getInstance().getTemplate(item.itemId()).getWeight())); if (item.location() == PhantomBackgroundState.ItemLocation.INVENTORY) { slots++; } }
		final String hash = PhantomBackgroundInventoryHash.compute(items.stream().map(item -> new PhantomBackgroundInventoryHash.CanonicalItem(item.objectId(), item.itemId(), item.count(), item.location())).toList());
		final var inventory = new PhantomBackgroundState.InventoryFacts(state.inventory().mutableItemIds(), tracked, hash, load, state.inventory().maximumLoad(), slots, state.inventory().maximumSlots());
		return new PhantomBackgroundState(state.state(), state.identity(), state.progress(), state.vitals(), state.position(), state.combat(), state.loadout(), inventory, state.autoGetSkills(), state.clock(), state.receipt(), state.hashes());
	}

	public Optional<AcquisitionEligibilitySnapshot> acquisitionEligibility(long profileId, PhantomBackgroundState state, List<Integer> requestedSkillIds, String progressionHash)
	{
		if ((state == null) || (state.identity().profileId() != profileId))
		{
			return Optional.empty();
		}
		final var result = transaction(() -> _transactions.readAcquisitionEligibility(profileId, state.identity().characterObjectId(), state.identity().classIndex(), state.identity().activeClassId(), requestedSkillIds, progressionHash, _authority.hashes()));
		return result.successful() ? Optional.of(result.snapshot()) : Optional.empty();
	}

	public Optional<Map<Integer, Long>> acquisitionInventoryCounts(long profileId, PhantomBackgroundState state, List<Integer> exactItemIds)
	{
		if ((state == null) || (state.identity().profileId() != profileId))
		{
			return Optional.empty();
		}
		final PhantomBackgroundState.Hashes authorityHashes = _authority.hashes();
		if (!state.hashes().equals(authorityHashes))
		{
			return Optional.empty();
		}
		final var result = transaction(() -> _transactions.readAcquisitionInventoryCounts(profileId, state.identity().characterObjectId(), state.identity().classIndex(), state.identity().activeClassId(), exactItemIds, authorityHashes));
		return result.successful() && result.snapshot().backgroundHashes().equals(authorityHashes) ? Optional.of(result.snapshot().counts()) : Optional.empty();
	}

	public Optional<Map<String, Map<String, String>>> acquisitionQuestRows(long profileId, PhantomBackgroundState state, List<String> exactQuestNames)
	{
		if ((state == null) || (state.identity().profileId() != profileId) || !state.hashes().equals(_authority.hashes()))
		{
			return Optional.empty();
		}
		final var result = transaction(() -> _transactions.readAcquisitionQuestRows(profileId, state.identity().characterObjectId(), state.identity().classIndex(), state.identity().activeClassId(), exactQuestNames, _authority.hashes()));
		return result.successful() && result.snapshot().backgroundHashes().equals(_authority.hashes()) ? Optional.of(result.snapshot().rows()) : Optional.empty();
	}

	public PhantomBackgroundState.Hashes authorityHashes()
	{
		return _authority.hashes();
	}

	public OperationResult travel(long profileId, PhantomGoal goal, long activityGeneration, long tickSequence, PhantomActivityState activityState, long logicalNowNanos)
	{
		return travel(profileId, goal, activityGeneration, tickSequence, activityState, logicalNowNanos, 0);
	}

	public OperationResult travel(long profileId, PhantomGoal goal, long activityGeneration, long tickSequence, PhantomActivityState activityState, long logicalNowNanos, long logicalEpochMinute)
	{
		if (activityState != PhantomActivityState.BACKGROUND)
		{
			return OperationResult.replan("activity.not_background");
		}
		if (!_ordinaryPresence.test(profileId))
		{
			return retry("presence.not_available");
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return retry("party.materialized_only");
		}
		final OperationClaim claim = acquire(profileId, goal, activityGeneration, tickSequence);
		if (!claim.acquired())
		{
			return claim.failure();
		}
		try (claim)
		{
			final PhantomBackgroundState state = claim.state();
			if (!state.acceptsBackgroundWork())
			{
				return retry("state.not_ready");
			}
			final var nativeGate = ordinaryContextGate(claim, PhantomBackgroundSimulationPolicy.Operation.TRAVEL);
			if (nativeGate != null) { return nativeGate; }
			final TravelAdvance advance = _authority.advanceTravel(state, claim.spec(), FARM_TRAVEL_BUDGET_MILLIS, logicalEpochMinute, claim._nativeContext.afterPolicy());
			if (advance.mutated() && travelRequiresNative(advance, claim._nativeContext.afterPolicy())) { return requestNativeTravel(claim); }
			if (!advance.mutated())
			{
				return switch (advance.status())
				{
					case AT_DESTINATION -> OperationResult.success("travel.at_destination");
					case EDGE_CLOSED, NO_ROUTE, INSUFFICIENT_ADENA -> retry("travel." + advance.status().name().toLowerCase());
					default -> OperationResult.replan("travel." + advance.status().name().toLowerCase());
				};
			}
			final String travelLegId = advance.edgeId().startsWith("leg.") ? advance.edgeId() : "";
			final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, claim.characterObjectId(), goal.goalId(), goal.revision(), activityGeneration, tickSequence, ActionKind.TRAVEL, claim.spec().npcId(), claim.spec().anchorId(), PhantomBackgroundState.MODEL_VERSION, _authority.hashes(), null, null, travelLegId);
			final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(state, goal, key, state.progress(), state.vitals(), advance.position(), advance.clock(), advance.feeAdena() == 0 ? Map.of() : Map.of(57, -advance.feeAdena()), state.autoGetSkills());
			return commit(claim, travelCommand(claim, command, FARM_TRAVEL_BUDGET_MILLIS, logicalEpochMinute));
		}
	}

	public OperationResult recover(long profileId, PhantomGoal goal, PhantomActivityState activityState)
	{
		return recover(profileId, goal, activityState, () -> false);
	}

	public boolean normalResurrectionPending(long profileId)
	{
		final PhantomMaterializationService materialization = _materialization.get();
		if (materialization == null)
		{
			return false;
		}
		try (ActionLease action = materialization.tryAcquireAction(profileId).orElse(null))
		{
			return (action != null) && !action.player().isDead();
		}
	}

	private boolean nativeDead(long profileId)
	{
		final PhantomMaterializationService materialization = _materialization.get();
		if (materialization == null)
		{
			return false;
		}
		try (ActionLease action = materialization.tryAcquireAction(profileId).orElse(null))
		{
			return (action != null) && action.player().isDead();
		}
	}

	/** Starts the native corpse fallback without waiting for JDBC or background work. */
	public OperationResult recoverOrdinaryNativeCorpse(long profileId, int characterObjectId)
	{
		final var materialization = _materialization.get();
		final var entry = materialization == null ? null : materialization.find(profileId).orElse(null);
		return entry == null ? retry("recovery.action_lease") : recoverOrdinaryNativeCorpse(profileId, characterObjectId, entry.materializedAtNanos());
	}

	OperationResult recoverOrdinaryNativeCorpse(long profileId, int characterObjectId, long epoch)
	{
		final PhantomMaterializationService materialization = _materialization.get();
		if ((materialization == null) || !_ordinaryPresence.test(profileId))
		{
			return retry("recovery.ordinary_presence");
		}
		try (ActionLease action = materialization.tryAcquireAction(profileId).orElse(null))
		{
			if ((action == null) || (action.player().getObjectId() != characterObjectId) || (action.player().getNativeWorkOwner().epoch() != epoch) || (action.player().getParty() != null))
			{
				return retry("recovery.action_lease");
			}
			if (!action.player().isDead())
			{
				return OperationResult.replan("death.resurrected");
			}
			final var returned = new NativeTownReturn(characterObjectId, epoch, action.executionStamp(), 0);
			synchronized (action.player())
			{
				final OperationResult result = recoverNativeTownLocked(action.player(), () -> false, () -> beginOrdinaryTownReturn(profileId, returned));
				if ("death.resurrected".equals(result.reason())) { return OperationResult.replan(result.reason()); }
				if (result.successful()) { _nativeTownReturns.put(profileId, returned); }
				return result;
			}
		}
	}

	private void beginOrdinaryTownReturn(long profileId, NativeTownReturn returned)
	{
		_ordinaryRecoveryObligations.add(new OrdinaryRecoveryOwner(profileId, returned.objectId(), returned.epoch(), returned.execution()));
		// An earlier return of the same native lifetime cannot attest a newly attempted effect.
		consumeNativeTownReturn(profileId, returned.objectId(), returned.epoch());
	}

	public OperationResult recover(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled)
	{
		if ((PlayerNativeWork.inheritedPlayer() != null) || Thread.currentThread().getName().startsWith("L2jMobius "))
		{
			return requestRecovery(profileId, goal, activityState, cancelled);
		}
		return recoverClaimed(profileId, goal, activityState, cancelled, false);
	}

	/** A scheduler/native caller publishes control, never waits for its accepted callback. */
	public OperationResult requestRecovery(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled)
	{
		return requestRecovery(profileId, goal, activityState, cancelled, false);
	}

	/** Continue only the original returned corpse, within its accepted reconciliation horizon. */
	public OperationResult requestRecovery(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled, long acceptedDeadline, int expectedObject, long expectedEpoch)
	{
		return requestRecovery(profileId, goal, activityState, cancelled, false, acceptedDeadline, expectedObject, expectedEpoch);
	}

	private OperationResult requestRecovery(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled, boolean acceptedForStop)
	{
		return requestRecovery(profileId, goal, activityState, cancelled, acceptedForStop, 0, 0, 0);
	}

	private OperationResult requestRecovery(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled, boolean acceptedForStop, long acceptedDeadline, int expectedObject, long expectedEpoch)
	{
		final PhantomExecutionAdmission.Stamp requested;
		try (var permit = _recoveryExecution == null || expectedEpoch > 0 ? null : _recoveryExecution.tryAcquireScoped(profileId, null))
		{
			requested = permit == null ? null : permit.stamp();
		}
		RecoveryControl control;
		synchronized (this)
		{
			control = _recoveryControls.get(profileId);
			if (control != null && control.result == null) { return retry("recovery.control_pending"); }
			final var materialization = _materialization.get();
			final var entry = materialization == null ? null : materialization.find(profileId).orElse(null);
			if (control != null) { reconcileStoreDeadline(control, entry); }
			final var returned = _nativeTownReturns.get(profileId);
			final boolean acceptedTownReturn = expectedEpoch > 0 && sameRecoveryOwner(entry, expectedObject, expectedEpoch)
				&& returned != null && returned.matches(expectedObject, expectedEpoch);
			final boolean storedSuccessor = expectedEpoch > 0 && storedTownReturn(returned, entry, expectedObject, expectedEpoch, acceptedDeadline);
			final boolean canStartSuccessor = acceptedTownReturn && returned.storedAt() == 0 && !_recoveries.containsKey(profileId)
				&& (acceptedDeadline == 0 || System.nanoTime() < acceptedDeadline)
				&& (_state == ServiceState.RUNNING || acceptedForStop && _state == ServiceState.STOPPING);
			if ((storedSuccessor || canStartSuccessor) && control != null && control.finished.get() && control.acceptedTownReturn
				&& control.storeRequested && !control.baselinePending && control.result.status() == OperationStatus.INCONSISTENT
				&& recoveryStoreDeadline(control.result)
				&& exactLateStorePredecessor(recoveryStoreReceipt(control), returned, control.objectId, control.epoch, control.execution, control.deadline))
			{
				// Preserve the successor's accepted native return while retiring the positively stored predecessor.
				if (_recoveryControls.remove(profileId, control)) { control = null; }
			}
			if (expectedEpoch > 0)
			{
				if (control != null && control.acceptedTownReturn)
				{
					if (control.objectId != expectedObject || control.epoch != expectedEpoch || !control.goal.equals(goal)) { return retry("recovery.accepted_control_conflict"); }
					if (control.result.status() == OperationStatus.INCONSISTENT) { return control.result; }
					if (control.acceptedPollExpired && !control.result.successful()) { return OperationResult.inconsistent("recovery.accepted_control_unverified:" + control.result.reason()); }
					_recoveryControls.remove(profileId, control);
					if (control.result.successful()) { consumeNativeTownReturn(profileId, expectedObject, expectedEpoch); }
					if (control.result.status() != OperationStatus.REPLAN) { return control.result; }
					if (!storedTownReturn(returned, entry, expectedObject, expectedEpoch, acceptedDeadline)) { return control.result; }
				}
				if (storedSuccessor && _nativeTownReturns.remove(profileId, returned))
				{
					return OperationResult.success("death.recovered_at_town");
				}
			}
			else if (control != null && control.acceptedTownReturn) { return retry("recovery.accepted_control_pending"); }
			if (acceptedDeadline != 0 && (System.nanoTime() >= acceptedDeadline || !acceptedTownReturn)) { return retry("recovery.accepted_owner_or_deadline"); }
			if (control != null)
			{
				if (control.result.status() == OperationStatus.INCONSISTENT) { return control.result; }
				_recoveryControls.remove(profileId, control);
				if (expectedEpoch == 0 && control.goal.equals(goal)) { return control.result; }
			}
			final var execution = acceptedTownReturn ? returned.execution() : requested;
			if (_recoveryExecution != null && execution == null) { return retry("recovery.execution_grant_unavailable"); }
			if (((_state != ServiceState.RUNNING) && !(acceptedForStop && (_state == ServiceState.STOPPING))) || (_recoveries.putIfAbsent(profileId, Boolean.TRUE) != null)) { return retry("recovery.busy_or_stopping"); }
			control = new RecoveryControl(profileId, goal, activityState, cancelled, entry, acceptedDeadline, execution, acceptedTownReturn);
			_recoveryControls.put(profileId, control); increment(_currentOperations, _peakOperations);
		}
		queueRecovery(control);
		return retry("recovery.control_pending");
	}

	static long recoveryControlDeadline(long now, long acceptedDeadline)
	{
		final long ownDeadline = now + 10_000_000_000L;
		return acceptedDeadline == 0 ? ownDeadline : Math.min(ownDeadline, acceptedDeadline);
	}

	/** Keep an expired observer on its accepted control until that control proves STORE. */
	synchronized boolean retainExpiredAcceptedPoll(long profileId, PhantomGoal goal, int objectId, long epoch, long deadline)
	{
		final var control = _recoveryControls.get(profileId);
		if (control == null || !control.acceptedTownReturn || control.objectId != objectId || control.epoch != epoch
			|| !control.goal.equals(goal) || control.deadline != deadline || System.nanoTime() < deadline)
		{
			return false;
		}
		control.acceptedPollExpired = true;
		return true;
	}

	private void queueRecovery(RecoveryControl control)
	{
		if (!control.queued.compareAndSet(false, true) || control.finished.get()) { return; }
		final var future = org.l2jmobius.commons.threads.ThreadPool.schedule(() ->
		{
			try { org.l2jmobius.commons.threads.ThreadPool.executeOrThrow(() -> advanceRecovery(control)); }
			catch (RuntimeException failure) { finishRecovery(control, OperationResult.inconsistent("recovery.control_submission:" + failure.getClass().getName() + ":" + failure.getMessage())); }
		}, 10);
		if (future == null) { finishRecovery(control, OperationResult.inconsistent("recovery.control_scheduler_rejected")); }
	}

	private void advanceRecovery(RecoveryControl control)
	{
		if (_recoveryControls.get(control.profileId) != control) { finishRecovery(control, OperationResult.inconsistent("recovery.control_replaced")); return; }
		final var materialization = _materialization.get();
		final var entry = materialization == null ? null : materialization.find(control.profileId).orElse(null);
		final var returned = recoveryStoreReceipt(control);
		final boolean storedReturn = control.acceptedTownReturn && !control.baselinePending
			&& storedTownReturn(returned, entry, control.objectId, control.epoch, control.deadline);
		if (storedReturn && (!control.storeRequested || entry != null || System.nanoTime() >= control.deadline))
		{
			finishRecovery(control, OperationResult.success("death.recovered_at_town"));
			return;
		}
		if (control.acceptedTownReturn && !control.storeRequested && sameRecoveryOwner(entry, control.objectId, control.epoch) && !entry.actionAdmissionOpen())
		{
			control.queued.set(false);
			if (System.nanoTime() < control.deadline) { queueRecovery(control); }
			else { finishRecovery(control, OperationResult.inconsistent("recovery.accepted_store_deadline")); }
			return;
		}
		try (var execution = control.execution == null ? null : control.acceptedTownReturn || control.storeRequested
			? _recoveryExecution.tryAcquireCompletionScoped(control.profileId, control.execution)
			: _recoveryExecution.tryAcquireScoped(control.profileId, control.execution);
			var scope = execution == null ? null : execution.enterScope())
		{
			if (control.execution != null && execution == null)
			{
				final var current = materialization == null ? null : materialization.find(control.profileId).orElse(null);
				final boolean completed = storedReturn || (control.acceptedTownReturn && !control.baselinePending
					&& storedTownReturn(recoveryStoreReceipt(control), current, control.objectId, control.epoch, control.deadline));
				if (!completed && control.acceptedTownReturn && sameRecoveryOwner(current, control.objectId, control.epoch)
					&& !current.actionAdmissionOpen() && System.nanoTime() < control.deadline) { return; }
				finishRecovery(control, completed ? OperationResult.success("death.recovered_at_town") : OperationResult.replan("recovery.control_execution_changed"));
				return;
			}
			if (_recoveryControls.get(control.profileId) != control) { finishRecovery(control, OperationResult.inconsistent("recovery.control_replaced")); return; }
			if (control.acceptedTownReturn && !control.storeRequested && !sameRecoveryOwner(entry, control.objectId, control.epoch))
			{ finishRecovery(control, OperationResult.inconsistent("recovery.accepted_owner_without_store")); return; }
			if ((entry != null) && (control.epoch != 0) && !sameRecoveryOwner(entry, control.objectId, control.epoch))
			{ finishRecovery(control, recoveryOwnerChangeResult(control.objectId, control.epoch, entry.characterObjectId(), entry.materializedAtNanos(), control.storeRequested, control.baselinePending)); return; }
			if (System.nanoTime() >= control.deadline) { finishRecovery(control, OperationResult.inconsistent("recovery.control_deadline:object=" + control.objectId + ":epoch=" + control.epoch)); return; }
			final OperationResult result;
			if (control.storeRequested)
			{
				final var stored = control.acceptedTownReturn
					? materialization.requestDematerialize(control.profileId, control.objectId, control.epoch, control.deadline)
					: materialization.requestDematerialize(control.profileId, control.deadline);
				result = stored.status() == ResultStatus.CLEANUP_PENDING ? retry("recovery.cleanup_pending")
					: ((stored.status() == ResultStatus.SUCCESS) || (stored.status() == ResultStatus.NOT_ACTIVE))
						? finishControlledRecoveryStore(control, materialization)
						: OperationResult.inconsistent("recovery.store_" + stored.status());
			}
			else
			{
				final var goal = _goals.load(control.profileId).orElse(null);
				if (control.cancelled.getAsBoolean()) { finishRecovery(control, OperationResult.replan("recovery.control_cancelled")); return; }
				if ((goal == null) || !goal.goal().equals(control.goal)) { finishRecovery(control, OperationResult.replan("recovery.control_goal_changed")); return; }
				if (control.acceptedTownReturn && _nativeRecoveryHistory != null && !PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(control.profileId, control.goal, goal.goal()))
				{
					finishRecovery(control, OperationResult.replan("recovery.control_baseline:catchup.native_recovery.goal_mismatch"));
					return;
				}
				if (_nativeRecoveryHistory != null && !control.acceptedTownReturn)
				{
					final var prepared = _nativeRecoveryHistory.prepareNativeRecoveryControl(control.profileId, control.goal, control.deadline);
					control.baselinePending = _nativeRecoveryHistory.nativeRecoveryControlPending(control.profileId);
					if (!prepared.successful())
					{
						if (!control.baselinePending) { finishRecovery(control, prepared.status() == PhantomHistoricalBackgroundService.ResultStatusCode.RETRY ? retry("recovery.control_baseline:" + prepared.reason()) : OperationResult.replan("recovery.control_baseline:" + prepared.reason())); }
						return;
					}
				}
				result = recoverOwned(control.profileId, control.goal, control.activity, control.cancelled, _state != ServiceState.RUNNING, control);
			}
			if ((result.status() != OperationStatus.RETRY) || !control.storeRequested) { finishRecovery(control, result); }
		}
		catch (RuntimeException failure) { finishRecovery(control, OperationResult.inconsistent("recovery.control_failure:" + failure.getClass().getName() + ":" + failure.getMessage())); }
		finally { control.queued.set(false); if (!control.finished.get()) { queueRecovery(control); } }
	}

	static OperationResult recoveryOwnerChangeResult(int expectedObject, long expectedEpoch, int currentObject, long currentEpoch, boolean storeRequested, boolean baselinePending)
	{
		// Retire only the stale worker. Native effects and receipts stay with their original lifetime.
		return expectedObject == currentObject && expectedEpoch > 0 && currentEpoch > expectedEpoch && !storeRequested && !baselinePending
			? OperationResult.replan("recovery.control_superseded") : OperationResult.inconsistent("recovery.control_owner_changed");
	}

	private void finishRecovery(RecoveryControl control, OperationResult result)
	{
		if (control.finished.compareAndSet(false, true))
		{
			control.result = result; _recoveries.remove(control.profileId); _currentOperations.decrementAndGet();
		}
	}

	private void reconcileStoreDeadline(RecoveryControl control, PhantomMaterializationService.MaterializationSnapshot entry)
	{
		final var result = control.result;
		if (result == null || result.status() != OperationStatus.INCONSISTENT || !control.acceptedTownReturn || control.baselinePending) { return; }
		if (!recoveryStoreDeadline(result)) { return; }
		// A known-success STORE may be followed by delayed release of the same native owner.
		// Expiry never turns missing, late or foreign evidence into a verified STORE.
		if (storedTownReturn(recoveryStoreReceipt(control), entry, control.objectId, control.epoch, control.deadline))
		{
			control.result = OperationResult.success("death.recovered_at_town");
		}
	}

	private static boolean recoveryStoreDeadline(OperationResult result)
	{
		return result.reason().equals("recovery.accepted_store_deadline") || result.reason().startsWith("recovery.control_deadline:");
	}

	static boolean releasedLateTownStore(NativeTownReturn receipt, boolean ownerReleased, int objectId, long epoch, PhantomExecutionAdmission.Stamp execution, long deadline)
	{
		return deadline > 0 && releasedTownStore(receipt, ownerReleased, objectId, epoch, execution) && receipt.storedAt() >= deadline;
	}

	private static boolean releasedTownStore(NativeTownReturn receipt, boolean ownerReleased, int objectId, long epoch, PhantomExecutionAdmission.Stamp execution)
	{
		return ownerReleased && objectId > 0 && epoch > 0 && execution != null && receipt != null
			&& receipt.matches(objectId, epoch) && execution.equals(receipt.execution()) && receipt.storedAt() != 0;
	}

	static boolean exactLateStorePredecessor(NativeTownReturn receipt, NativeTownReturn successor, int objectId, long epoch,
		PhantomExecutionAdmission.Stamp execution, long deadline)
	{
		return successor != null && successor.objectId() == objectId && successor.epoch() > epoch
			&& releasedLateTownStore(receipt, true, objectId, epoch, execution, deadline) && execution.equals(successor.execution());
	}

	public String firstRecoveryFailure()
	{
		final var materialization = _materialization.get();
		for (var control : _recoveryControls.values())
		{
			final var result = control.result;
			if (result == null)
			{
				if (control.acceptedPollExpired) { return "profile=" + control.profileId + ":object=" + control.objectId + ":epoch=" + control.epoch + ":recovery.control_pending"; }
				continue;
			}
			if (result.successful() || (result.status() != OperationStatus.INCONSISTENT && !control.acceptedPollExpired)) { continue; }
			final var entry = materialization == null ? null : materialization.find(control.profileId).orElse(null);
			// A finalized STORE resolves this exact control even if its earlier result reported an error.
			// The original result remains available for diagnostics and the gameplay deadline stays in force.
			final boolean settledForStop = (_state == ServiceState.STOPPING || _state == ServiceState.FAILED) && materialization != null && control.finished.get()
				&& control.acceptedTownReturn && !control.baselinePending
				&& releasedTownStore(recoveryStoreReceipt(control), entry == null, control.objectId, control.epoch, control.execution);
			if (settledForStop) { continue; }
			reconcileStoreDeadline(control, entry);
			if (!control.result.successful())
			{
				return "profile=" + control.profileId + ":object=" + control.objectId + ":epoch=" + control.epoch + ":" + result;
			}
		}
		for (var owner : _ordinaryRecoveryObligations)
		{
			return "profile=" + owner.profileId() + ":object=" + owner.objectId() + ":epoch=" + owner.epoch() + ":recovery.ordinary_store_unverified";
		}
		return "";
	}

	public Optional<OperationResult> recoveryControlOutcome(long profileId)
	{
		final var control = _recoveryControls.get(profileId);
		return Optional.ofNullable(control == null ? null : control.result);
	}

	/** The already returned exact corpse may finish persistence after producer closure. */
	public OperationResult recoverAcceptedForStop(long profileId, PhantomGoal goal, int objectId, long epoch)
	{
		return recoverAcceptedForStop(profileId, goal, objectId, epoch, 0);
	}

	public OperationResult recoverAcceptedForStop(long profileId, PhantomGoal goal, int objectId, long epoch, long acceptedDeadline)
	{
		if (objectId <= 0 || epoch <= 0) { return retry("recovery.stop_owner_changed"); }
		return requestRecovery(profileId, goal, PhantomActivityState.ACTIVE, () -> false, true, acceptedDeadline, objectId, epoch);
	}

	private OperationResult recoverClaimed(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled, boolean stopping)
	{
		synchronized (this)
		{
			if (((_state != ServiceState.RUNNING) && !(stopping && (_state == ServiceState.STOPPING))) || (_recoveries.putIfAbsent(profileId, Boolean.TRUE) != null))
			{
				return retry("recovery.busy_or_stopping");
			}
			increment(_currentOperations, _peakOperations);
		}
		try
		{
			return recoverOwned(profileId, goal, activityState, cancelled, stopping, null);
		}
		finally
		{
			_recoveries.remove(profileId);
			_currentOperations.decrementAndGet();
		}
	}

	private OperationResult recoverOwned(long profileId, PhantomGoal goal, PhantomActivityState activityState, BooleanSupplier cancelled, boolean stopping, RecoveryControl control)
	{
		Objects.requireNonNull(cancelled, "cancelled");
		if ((activityState != PhantomActivityState.WARM) && !activityState.requiresMaterialization())
		{
			return OperationResult.replan("recovery.activity");
		}
		try
		{
			if (PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, goal)) { PhantomBackgroundGoalSpec.parseLifecycle(goal); }
			else { PhantomBackgroundGoalSpec.parse(goal); }
		}
		catch (IllegalArgumentException exception)
		{
			return OperationResult.replan("recovery.goal");
		}
		final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
		final boolean acceptedTownReturn = control != null && control.acceptedTownReturn;
		if (loaded.status() == PhantomBackgroundTransaction.Status.BACKEND_FAILURE) { return retry("recovery.background_read:" + loaded.status()); }
		if (loaded.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT)
		{
			return acceptedTownReturn ? OperationResult.inconsistent("recovery.accepted_store_unverified") : OperationResult.replan("recovery.background_absent");
		}
		if (!loaded.successful() || loaded.state() == null) { return OperationResult.inconsistent("recovery.background_unconfirmed:" + loaded.status()); }
		if (loaded.state().state() == State.VERIFY_PENDING || loaded.state().state() == State.INCONSISTENT
			|| loaded.state().identity().profileId() != profileId
			|| (acceptedTownReturn && loaded.state().identity().characterObjectId() != control.objectId))
		{
			return OperationResult.inconsistent("recovery.background_unconfirmed");
		}
		final PhantomMaterializationService materialization = _materialization.get();
		final var existingMaterialization = materialization == null ? Optional.<PhantomMaterializationService.MaterializationSnapshot>empty() : materialization.find(profileId);
		final long originalEpoch = existingMaterialization.map(value -> value.materializedAtNanos()).orElse(0L);
		if (control != null && control.acceptedTownReturn && !sameRecoveryOwner(existingMaterialization.orElse(null), control.objectId, control.epoch))
		{
			return retry("recovery.accepted_owner_transition");
		}
		if ((loaded.state().state() != State.DEAD) && !((loaded.state().state() == State.MATERIALIZED) && ((loaded.state().vitals().currentHp() == 0) || nativeDead(profileId) || nativeTownReturned(profileId, loaded.state().identity().characterObjectId(), originalEpoch))))
		{
			return acceptedTownReturn ? OperationResult.inconsistent("recovery.accepted_store_unverified") : OperationResult.replan("recovery.not_dead");
		}
		if (cancelled.getAsBoolean())
		{
			return retry("recovery.teleport_cancelled");
		}
		if (materialization == null)
		{
			return retry("recovery.materialization_absent");
		}
		boolean restoreExistingMaterialization = existingMaterialization.isPresent() && (existingMaterialization.get().state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE);
		final var handoff = restoreExistingMaterialization && (_nativeRecoveryHistory != null)
			? _nativeRecoveryHistory.captureNativeRecoveryHandoff(profileId, goal, loaded.state().identity().characterObjectId(), originalEpoch) : null;
		if (!restoreExistingMaterialization)
		{
			if (control != null && control.acceptedTownReturn) { return retry("recovery.accepted_owner_transition"); }
			if (stopping) { return retry("recovery.stop_no_new_materialization"); }
			final PhantomMaterializationService.MaterializeResult materialized = _nativeRecoveryHistory == null ? materialization.materialize(profileId)
				: _nativeRecoveryHistory.materializeColdNativeRecovery(profileId, goal);
			if ((materialized.status() != ResultStatus.SUCCESS) && (materialized.status() != ResultStatus.ALREADY_ACTIVE))
			{
				return retry("recovery.materialization_" + materialized.status().name().toLowerCase());
			}
			restoreExistingMaterialization = materialized.status() == ResultStatus.ALREADY_ACTIVE;
		}
		final Optional<ActionLease> action = control != null && control.acceptedTownReturn
			? materialization.tryAcquireCompletionAction(profileId, control.execution) : materialization.tryAcquireAction(profileId);
		if (action.isEmpty())
		{
			return retry("recovery.action_lease");
		}
		boolean resumedFromResurrection = false;
		try (ActionLease lease = action.get())
		{
			final Player player = lease.player();
			if (control != null && control.acceptedTownReturn && (player.getObjectId() != control.objectId || player.getNativeWorkOwner().epoch() != control.epoch))
			{
				return player.getObjectId() == control.objectId && player.getNativeWorkOwner().epoch() > control.epoch
					? retry("recovery.accepted_owner_transition") : OperationResult.inconsistent("recovery.accepted_action_owner_changed");
			}
			if (control != null && control.acceptedTownReturn && player.isDead()) { return OperationResult.inconsistent("recovery.accepted_return_changed"); }
			final boolean resumeBoundary = !player.isDead() && (loaded.state().state() == State.MATERIALIZED);
			resumedFromResurrection = resumeBoundary;
			if (!player.isDead() && !resumeBoundary)
			{
				return OperationResult.inconsistent("recovery.runtime_not_dead");
			}
			if (!resumeBoundary)
			{
				if (stopping && (control == null)) { return retry("recovery.stop_no_new_return"); }
				final OperationResult nativeRecovery = recoverNativeTown(player, cancelled);
				if (!nativeRecovery.successful())
				{
					return nativeRecovery;
				}
			}
		}
		if (control != null)
		{
			if (!control.acceptedTownReturn)
			{
				final var owned = materialization.find(profileId).orElseThrow();
				control.objectId = owned.characterObjectId(); control.epoch = owned.materializedAtNanos();
			}
			control.storeRequested = true; control.restoreExisting = restoreExistingMaterialization; control.resumedFromResurrection = resumedFromResurrection;
			control.handoff = handoff;
		}
		final PhantomMaterializationService.DematerializeResult dematerialized = control == null ? materialization.dematerialize(profileId)
			: control.acceptedTownReturn ? materialization.requestDematerialize(profileId, control.objectId, control.epoch, control.deadline) : materialization.requestDematerialize(profileId, control.deadline);
		if ((control != null) && (dematerialized.status() == ResultStatus.CLEANUP_PENDING)) { return retry("recovery.cleanup_pending"); }
		if (control != null && control.acceptedTownReturn && ((dematerialized.status() == ResultStatus.SUCCESS) || (dematerialized.status() == ResultStatus.NOT_ACTIVE)))
		{
			return finishControlledRecoveryStore(control, materialization);
		}
		if (dematerialized.status() != ResultStatus.SUCCESS)
		{
			return OperationResult.inconsistent("recovery.store_failed");
		}
		return finishRecoveryStore(profileId, goal, loaded.state().identity().characterObjectId(), restoreExistingMaterialization, resumedFromResurrection, stopping, handoff, originalEpoch);
	}

	private OperationResult finishControlledRecoveryStore(RecoveryControl control, PhantomMaterializationService materialization)
	{
		final boolean stopping = _state != ServiceState.RUNNING;
		if (!control.acceptedTownReturn)
		{
			return finishRecoveryStore(control.profileId, control.goal, control.objectId, control.restoreExisting, control.resumedFromResurrection, stopping, control.handoff, control.epoch);
		}
		final var entry = materialization.find(control.profileId).orElse(null);
		final var returned = recoveryStoreReceipt(control);
		if (!storedTownReturn(returned, entry, control.objectId, control.epoch, control.deadline))
		{
			return OperationResult.inconsistent("recovery.accepted_store_unverified");
		}
		final var complete = OperationResult.success("death.recovered_at_town");
		if (entry != null || stopping || !control.restoreExisting || !recoveryGoalStillCurrent(control)) { return complete; }
		// The original STORE is already canonical. A fresh admission runs its own Goal, claim and native checks.
		final var restored = restoreRecoveryAfterStore(control.profileId, control.goal, control.objectId, false, control.handoff, control.epoch, complete);
		if (restored.status() != OperationStatus.INCONSISTENT) { return restored; }
		final var successor = materialization.find(control.profileId).orElse(null);
		if (successor != null && storedTownReturn(returned, successor, control.objectId, control.epoch, control.deadline)) { return complete; }
		return restored;
	}

	private boolean recoveryGoalStillCurrent(RecoveryControl control)
	{
		return _goals.load(control.profileId).map(value -> value.goal().equals(control.goal)).orElse(false);
	}

	private OperationResult finishRecoveryStore(long profileId, PhantomGoal goal, int characterObjectId, boolean restoreExistingMaterialization, boolean resumedFromResurrection, boolean stopping, PhantomHistoricalBackgroundService.NativeRecoveryHandoff handoff, long originalEpoch)
	{
		final PhantomBackgroundTransaction.Result verified = transaction(() -> _transactions.reconcileVerifyPending(profileId, characterObjectId));
		if (!verified.successful() || (verified.state() == null) || (verified.state().state() != State.READY))
		{
			return OperationResult.inconsistent("recovery.verification_failed");
		}
		final boolean nativeTownReturn = nativeTownReturned(profileId, characterObjectId, originalEpoch);
		final var complete = OperationResult.success(resumedFromResurrection && !nativeTownReturn ? "death.resurrected" : "death.recovered_at_town");
		return restoreExistingMaterialization ? restoreRecoveryAfterStore(profileId, goal, characterObjectId, stopping, handoff, originalEpoch, complete) : complete;
	}

	private OperationResult restoreRecoveryAfterStore(long profileId, PhantomGoal goal, int characterObjectId, boolean stopping, PhantomHistoricalBackgroundService.NativeRecoveryHandoff handoff, long originalEpoch, OperationResult complete)
	{
		if (!stopping && (_state == ServiceState.RUNNING) && _recoveryReadmission.test(profileId, goal))
		{
			final PhantomMaterializationService.MaterializeResult restored = handoff == null ? _materialization.get().materialize(profileId)
				: _nativeRecoveryHistory.resumeNativeRecoveryHandoff(handoff, characterObjectId, originalEpoch);
			// The released native slot may temporarily have another owner.
			if (restored.status() == ResultStatus.CAPACITY_REACHED) { return retry("recovery.rematerialization_capacity_reached"); }
			return recoveryAfterVerifiedStore(restored.status(), complete);
		}
		return complete;
	}

	static OperationResult recoveryAfterVerifiedStore(ResultStatus readmission, OperationResult complete)
	{
		return switch (readmission)
		{
			// Catch-up still owns future admission. The preceding STORE is already verified.
			case SUCCESS, ALREADY_ACTIVE, CATCHUP_FENCED -> complete;
			default -> OperationResult.inconsistent("recovery.rematerialization_" + readmission.name().toLowerCase(java.util.Locale.ROOT));
		};
	}

	private static boolean sameRecoveryOwner(PhantomMaterializationService.MaterializationSnapshot entry, int objectId, long epoch)
	{
		return entry != null && entry.characterObjectId() == objectId && entry.materializedAtNanos() == epoch;
	}

	private void recordNativeTownReturnStore(long profileId, int objectId, long epoch)
	{
		_nativeTownReturns.computeIfPresent(profileId, (id, returned) ->
		{
			if (!returned.matches(objectId, epoch) || returned.storedAt() != 0) { return returned; }
			final var stored = new NativeTownReturn(objectId, epoch, returned.execution(), System.nanoTime());
			if (stored.execution() != null && stored.execution().profileId() == profileId)
			{
				_ordinaryRecoveryObligations.remove(new OrdinaryRecoveryOwner(profileId, objectId, epoch, stored.execution()));
			}
			final var control = _recoveryControls.get(profileId);
			// Keep the exact STORE with its control before the native owner releases its slot.
			if (control != null && control.acceptedTownReturn && control.objectId == objectId && control.epoch == epoch
				&& Objects.equals(control.execution, stored.execution()))
			{
				control.storedReturn = stored;
			}
			return stored;
		});
	}

	private NativeTownReturn recoveryStoreReceipt(RecoveryControl control)
	{
		final var stored = control.storedReturn;
		if (stored != null) { return stored; }
		final var returned = _nativeTownReturns.get(control.profileId);
		return returned != null && Objects.equals(control.execution, returned.execution()) ? returned : null;
	}

	private static boolean storedTownReturn(NativeTownReturn returned, PhantomMaterializationService.MaterializationSnapshot entry, int objectId, long epoch, long deadline)
	{
		// The original Entry keeps its epoch until release. Epoch zero is a successor that has not loaded yet.
		return returned != null && returned.matches(objectId, epoch) && returned.storedAt() != 0 && (deadline == 0 || returned.storedAt() < deadline)
			&& (entry == null || (entry.characterObjectId() == objectId && (entry.materializedAtNanos() == 0 || entry.materializedAtNanos() > epoch)));
	}

	private boolean nativeTownReturned(long profileId, int objectId, long epoch)
	{
		final var returned = _nativeTownReturns.get(profileId);
		return returned != null && returned.matches(objectId, epoch);
	}

	private void consumeNativeTownReturn(long profileId, int objectId, long epoch)
	{
		final var returned = _nativeTownReturns.get(profileId);
		if (returned != null && returned.matches(objectId, epoch)) { _nativeTownReturns.remove(profileId, returned); }
	}

	private OperationResult recoverNativeTown(Player player, BooleanSupplier cancelled)
	{
		synchronized (player)
		{
			return recoverNativeTownLocked(player, cancelled, null);
		}
	}

	private OperationResult recoverNativeTownLocked(Player player, BooleanSupplier cancelled, Runnable beforeNativeEffect)
	{
		if (!player.isDead())
		{
			return OperationResult.success("death.resurrected");
		}
		final Location town = MapRegionData.getInstance().getTeleToLocation(player, TeleportWhereType.TOWN);
		if (town == null)
		{
			return retry("recovery.town_absent");
		}
		final var canonical = _authority.canonicalRecoveryPosition(town.getX(), town.getY(), town.getZ(), town.getInstanceId(), player.getHeading()).orElse(null);
		final Location destination = nativeRecoveryDestination(town, canonical);
		if (destination == null)
		{
			return retry("recovery.canonical_town_absent");
		}
		if (beforeNativeEffect != null) { beforeNativeEffect.run(); }
		player.doRevive();
		player.teleToLocation(destination, false);
		final int expectedZ = GeoEngine.getInstance().getHeight(destination.getX(), destination.getY(), destination.getZ());
		if (player.hasHeadlessOutboundSession() && player.isTeleporting())
		{
			player.onTeleported();
		}
		// Existing headless completion is synchronous; never await its callback under Player.
		if (player.isTeleporting()) { return retry("recovery.teleport_pending"); }
		if ((player.getInstanceId() != destination.getInstanceId()) || (player.getX() != destination.getX()) || (player.getY() != destination.getY()) || ((player.getZ() != expectedZ + 5) && (player.getZ() != expectedZ)))
		{
			return OperationResult.inconsistent("recovery.teleport_destination_mismatch");
		}
		if (player.getZ() != expectedZ)
		{
			player.setXYZInvisible(destination.getX(), destination.getY(), expectedZ);
		}
		return OperationResult.success("death.native_town_return");
	}

	static Location nativeRecoveryDestination(Location town, PhantomBackgroundState.Position canonical)
	{
		if (town == null) { return null; }
		// Stock TOWN is already authoritative; a missing optional topology projection cannot strand a native corpse.
		if (canonical == null) { return town; }
		return new Location(canonical.x(), canonical.y(), canonical.z(), canonical.heading(), canonical.instanceId());
	}

	@Override
	public void beforeMaterialize(long profileId, int characterObjectId)
	{
		beforeMaterialize(profileId, characterObjectId, MaterializationPurpose.NORMAL, "");
	}

	@Override
	public void beforeMaterialize(long profileId, int characterObjectId, MaterializationPurpose purpose, String ownerClaim)
	{
		Objects.requireNonNull(purpose, "purpose");
		if (!claimTransition(profileId, TransitionKind.MATERIALIZING))
		{
			throw new IllegalStateException("Background transition is already owned.");
		}
		boolean retained = false;
		try
		{
			if (_operations.containsKey(profileId))
			{
				throw new IllegalStateException("Background operation has not drained.");
			}
			if (purpose != MaterializationPurpose.NORMAL)
			{
				final var component = _profiles.findComponent(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE).orElse(null);
				if ((component == null) || (component.profileId() != profileId) || (component.componentSchemaVersion() != PhantomBackgroundCatchupState.SCHEMA_VERSION) || (ownerClaim == null) || ownerClaim.isBlank()) { throw new AdmissionRejectedException("background.historical_claim_invalid"); }
				final var catchup = new PhantomBackgroundCatchupStateCodec().decode(component.payload());
				if (!catchup.owns(ownerClaim) || (catchup.modelVersion() != PhantomBackgroundState.MODEL_VERSION) || ((purpose == MaterializationPurpose.NATIVE_CONTEXT_HANDOFF) && (catchup.status() == PhantomBackgroundCatchupState.Status.COMPLETE))) { throw new AdmissionRejectedException("background.historical_claim_invalid"); }
				final var admission = new HistoricalAdmission(characterObjectId, ownerClaim, component.rowVersion(), PhantomBackgroundTransaction.payloadDigest(component.payload()), _profiles.findComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE).orElse(null));
				if (_historicalAdmissions.putIfAbsent(profileId, admission) != null) { throw new AdmissionRejectedException("background.historical_claim_busy"); }
			}
			final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
			if (loaded.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT)
			{
				if ((purpose == MaterializationPurpose.NATIVE_CONTEXT_HANDOFF) && !currentHistoricalComponents(profileId, _historicalAdmissions.get(profileId))) { throw new AdmissionRejectedException("background.historical_claim_or_goal_changed"); }
				retained = true;
				return;
			}
			if (!loaded.successful() || (loaded.state() == null) || (loaded.state().identity().characterObjectId() != characterObjectId) || (loaded.state().state() == State.MATERIALIZED) || (loaded.state().state() == State.INCONSISTENT))
			{
				throw new IllegalStateException("Background state cannot enter materialization.");
			}
			final PhantomBackgroundTransaction.Result reconciled = reconcileNativeAdmission(profileId, characterObjectId);
			if (reconciled.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT)
			{
				if ((purpose == MaterializationPurpose.NATIVE_CONTEXT_HANDOFF) && !currentHistoricalComponents(profileId, _historicalAdmissions.get(profileId))) { throw new AdmissionRejectedException("background.historical_claim_or_goal_changed"); }
				retained = true;
				return;
			}
			if (!reconciled.successful() || (reconciled.state() == null) || ((reconciled.state().state() != State.READY) && (reconciled.state().state() != State.DEAD)))
			{
				throw new IllegalStateException("Background state reconciliation failed.");
			}
			if (reconciled.state().receipt().activityGeneration() == 0 && reconciled.state().receipt().tickSequence() == PhantomOffscreenOutdoorTravel.RECEIPT_TICK)
			{
				final var position = reconciled.state().position();
				if (!PhantomBackgroundTransaction.offscreenAllowed(_offscreenAdmission, profileId, position, position))
				{ throw new AdmissionRejectedException("background.offscreen.observer_or_travel_pending"); }
			}
			if ((purpose != MaterializationPurpose.NORMAL) && !currentHistoricalComponents(profileId, _historicalAdmissions.get(profileId))) { throw new AdmissionRejectedException("background.historical_claim_or_goal_changed"); }
			retained = true;
		}
		finally
		{
			if (!retained)
			{
				releaseTransition(profileId, TransitionKind.MATERIALIZING);
			}
		}
	}

	@Override
	public void beforeWorldSpawn(long profileId, Player player)
	{
		final var loaded = transaction(() -> _transactions.load(profileId));
		if (!loaded.successful() && loaded.status() != PhantomBackgroundTransaction.Status.STATE_ABSENT)
		{ throw new AdmissionRejectedException("background.offscreen.pre_spawn_state_unavailable"); }
		if (loaded.state() == null) { return; }
		final var receipt = loaded.state().receipt();
		if (receipt.activityGeneration() == 0 && receipt.tickSequence() == PhantomOffscreenOutdoorTravel.RECEIPT_TICK)
		{
			final var position = loaded.state().position();
			if (!PhantomBackgroundTransaction.offscreenAllowed(_offscreenAdmission, profileId, position, position))
			{ throw new AdmissionRejectedException("background.offscreen.observer_before_spawn"); }
		}
	}

	private PhantomBackgroundTransaction.Result reconcileNativeAdmission(long profileId, int objectId)
	{
		final var receipt = _profiles.findComponent(profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE).orElse(null);
		if (receipt == null || receipt.componentSchemaVersion() != PhantomOwnedStoreIntent.SCHEMA_VERSION || PhantomOwnedStoreIntent.decode(receipt.payload()).rawBeforeVitals() == null)
		{
			return transaction(() -> _transactions.reconcileVerifyPending(profileId, objectId));
		}
		// beforeMaterialize precedes native PHANTOM acquisition. Reuse the existing
		// absent-Player BACKGROUND lease, and release it before native admission.
		try (Lease lease = _identities.tryAcquire(objectId, OwnerKind.BACKGROUND))
		{
			if (lease == null) { throw new AdmissionRejectedException("background.raw_store.identity_busy"); }
			increment(_currentIdentityLeases, _peakIdentityLeases);
			try
			{
				if (_materialization.get() == null || _materialization.get().find(profileId).isPresent() || World.getInstance().getPlayer(objectId) != null || World.getInstance().findObject(objectId) != null || PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId)) { throw new AdmissionRejectedException("background.raw_store.runtime_busy"); }
				return transaction(() -> _transactions.reconcileVerifyPending(profileId, objectId, lease));
			}
			finally { _currentIdentityLeases.decrementAndGet(); }
		}
	}

	@Override
	public void afterPlayerLoad(long profileId, Player player)
	{
		requireTransition(profileId, TransitionKind.MATERIALIZING);
        final var lifetimeObserver = _nativeLifetimeObserver;
        if (lifetimeObserver != null)
        {
            try { lifetimeObserver.accept(profileId, player); }
            catch (Throwable ignored) { /* A passive observer cannot change native admission. */ }
        }
		installOwnedStoreBoundary(profileId, player);
		final var historicalAdmission = _historicalAdmissions.get(profileId);
		if ((historicalAdmission != null) && !currentHistoricalAdmission(profileId, player, player.getNativeWorkOwner(), historicalAdmission)) { throw new AdmissionRejectedException("background.historical_native_claim_or_epoch_changed"); }
		PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
		if (loaded.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT)
		{
			return;
		}
		final var nativeContext = transaction(() -> _transactions.nativeContext(profileId, player.getObjectId()));
		if (!nativeContext.matchesNativeLoad(player.getVitalityPoints())) { throw new IllegalStateException("Loaded Player differs from canonical native context: " + nativeContext.status()); }
		restoreCommittedNativeElevation(profileId, player, loaded.state(), nativeContext.state());
		// The original unplanned/goal-less native baseline first creates its plan, then attests in cleanup STORE.
		final boolean attestHistoricalContext = (historicalAdmission != null) && (historicalAdmission.goal() != null) && (nativeContext.context() != null) && (nativeContext.context().phase() == PhantomNativeContext.Phase.UNKNOWN);
		if ((historicalAdmission != null) && !Objects.equals(loaded.state(), nativeContext.state())) { throw new IllegalStateException("Historical background state changed before native attestation."); }
		final StringBuilder refreshReason = new StringBuilder();
		if (loaded.successful() && (loaded.state() != null) && (!_authority.matchesRuntime(player, loaded.state()) || attestHistoricalContext))
		{
			loaded = refreshNativeVitals(profileId, player, loaded, refreshReason);
		}
		if (!loaded.successful() || (loaded.state() == null) || !_authority.matchesRuntime(player, loaded.state()))
		{
			throw new IllegalStateException("Loaded Player differs from committed background state. " + runtimeMismatch(player, loaded.state()) + ";refresh=" + refreshReason + ";status=" + loaded.status() + ";nonAtomic");
		}
		if (attestHistoricalContext)
		{
			final var attested = transaction(() -> _transactions.nativeContext(profileId, player.getObjectId()));
			if ((attested.status() != PhantomBackgroundTransaction.Status.SUCCESS) || (attested.context() == null) || (attested.context().phase() != PhantomNativeContext.Phase.COMPLETED)
				|| !loaded.state().equals(attested.state()) || !attested.matchesNativeLoad(player.getVitalityPoints()) || !currentHistoricalAdmission(profileId, player, player.getNativeWorkOwner(), historicalAdmission))
			{
				throw new IllegalStateException("Historical native context attestation did not complete under the exact claim: " + attested.status() + ";refresh=" + refreshReason);
			}
		}
		final PhantomBackgroundTransaction.Result marked = transaction(() -> _transactions.markMaterialized(profileId, player.getObjectId()));
		if (!marked.successful())
		{
			throw new IllegalStateException("Background state could not be marked MATERIALIZED.");
		}
		final PhantomBackgroundTransaction.Result verified = transaction(() -> _transactions.reconcileVerifyPending(profileId, player.getObjectId()));
		if (!verified.successful() || (verified.state() == null) || (verified.state().state() != State.MATERIALIZED))
		{
			throw new IllegalStateException("MATERIALIZED state verification failed.");
		}
		if ((historicalAdmission != null) && !currentHistoricalAdmission(profileId, player, player.getNativeWorkOwner(), historicalAdmission)) { throw new AdmissionRejectedException("background.historical_native_claim_or_epoch_changed"); }
	}

	/** Stock Player.load grounds Z; restore only that known pre-World transform of verified native SQL. */
	private void restoreCommittedNativeElevation(long profileId, Player player, PhantomBackgroundState state, PhantomBackgroundState canonical)
	{
		if ((state == null) || !state.equals(canonical) || ((state.state() != State.READY) && (state.state() != State.DEAD))) { return; }
		final var position = state.position();
		if (player.getZ() == position.z()) { return; }
		PlayerNativeWork.checkpoint(player, () ->
		{
			synchronized (player)
			{
				final var owner = player.getNativeWorkOwner();
				final var entry = _materialization.get().find(profileId).orElse(null);
				if ((_transitions.get(profileId) != TransitionKind.MATERIALIZING) || (owner == null) || !owner.isCurrent() || (owner.player() != player)
					|| (entry == null) || entry.worldPresent() || entry.actionAdmissionOpen() || (entry.characterObjectId() != player.getObjectId()) || (entry.materializedAtNanos() != owner.epoch())
					|| (World.getInstance().findObject(player.getObjectId()) != null) || (World.getInstance().getPlayer(player.getObjectId()) != null)
					|| (player.getObjectId() != state.identity().characterObjectId()) || (player.getClassIndex() != state.identity().classIndex()) || (player.getActiveClass() != state.identity().activeClassId()) || (player.getRace().ordinal() != state.identity().raceOrdinal())
					|| (player.getLevel() != state.progress().level()) || (player.getExp() != state.progress().experience()) || (player.getSp() != state.progress().skillPoints()) || (player.getExpBeforeDeath() != state.progress().experienceBeforeDeath())
					|| (player.getInstanceId() != position.instanceId()) || (player.getX() != position.x()) || (player.getY() != position.y()) || (player.getHeading() != position.heading())
					|| (player.getZ() != GeoEngine.getInstance().getHeight(position.x(), position.y(), position.z()))) { return null; }
				player.setXYZInvisible(position.x(), position.y(), position.z());
				player.setLastServerPosition(position.x(), position.y(), position.z());
				return null;
			}
		});
	}

	private static String runtimeMismatch(Player player, PhantomBackgroundState state)
	{
		if (state == null) { return "ABSENT"; }
		final StringBuilder result = new StringBuilder();
		final String[] labels = { "object", "classIndex", "class", "race", "level", "exp", "sp", "expBeforeDeath", "instance", "x", "y", "z", "heading" };
		final long[] runtime = { player.getObjectId(), player.getClassIndex(), player.getActiveClass(), player.getRace().ordinal(), player.getLevel(), player.getExp(), player.getSp(), player.getExpBeforeDeath(), player.getInstanceId(), player.getX(), player.getY(), player.getZ(), player.getHeading() };
		final long[] committed = { state.identity().characterObjectId(), state.identity().classIndex(), state.identity().activeClassId(), state.identity().raceOrdinal(), state.progress().level(), state.progress().experience(), state.progress().skillPoints(), state.progress().experienceBeforeDeath(), state.position().instanceId(), state.position().x(), state.position().y(), state.position().z(), state.position().heading() };
		for (int index = 0; index < labels.length; index++) { if (runtime[index] != committed[index]) { result.append(labels[index]).append('=').append(runtime[index]).append('/').append(committed[index]).append(';'); } }
		final String[] vitalLabels = { "hp", "maxHp", "mp", "maxMp", "cp", "maxCp" };
		final double[] runtimeVitals = { player.getCurrentHp(), player.getMaxHp(), player.getCurrentMp(), player.getMaxMp(), player.getCurrentCp(), player.getMaxCp() };
		final double[] committedVitals = { state.vitals().currentHp(), state.vitals().maximumHp(), state.vitals().currentMp(), state.vitals().maximumMp(), state.vitals().currentCp(), state.vitals().maximumCp() };
		for (int index = 0; index < vitalLabels.length; index++) { if (Math.abs(runtimeVitals[index] - committedVitals[index]) > 0.000001d) { result.append(vitalLabels[index]).append('=').append(runtimeVitals[index]).append('/').append(committedVitals[index]).append(';'); } }
		return result.toString();
	}

	/** Native maxima are derived on Player load after background level changes; preserve durable facts. */
	private PhantomBackgroundTransaction.Result refreshNativeVitals(long profileId, Player player, PhantomBackgroundTransaction.Result loaded, StringBuilder reason)
	{
		return PlayerNativeWork.checkpoint(player, () ->
		{
			final var admission = _historicalAdmissions.get(profileId);
			final var owner = player.getNativeWorkOwner();
			final var hashes = _authority.hashes();
			final boolean historical = currentHistoricalAdmission(profileId, player, owner, admission);
			if ((admission != null) && !historical) { reason.append("HISTORICAL_ADMISSION_STALE"); return loaded; }
			final PhantomBackgroundState captured;
			// Match the native player's original player -> status order after exclusive admission/drain.
			synchronized (player)
			{
				synchronized (player.getStatus())
				{
					captured = refreshNativeVitalsLocked(profileId, player, loaded, reason, hashes, historical, null);
				}
			}
			if (captured == null) { return loaded; }
			if (!hashes.equals(_authority.hashes()) || (historical && !currentHistoricalAdmission(profileId, player, owner, admission))) { reason.append("REFRESH_AUTHORITY_OR_CLAIM_CHANGED"); return loaded; }
			if (_arrivalCaptures.putIfAbsent(profileId, captured) != null) { throw new IllegalStateException("NATIVE_VITALS_CAPTURE_ALREADY_OWNED"); }
			try
			{
				// Reuse this exact validated capture; native STORE runs after both monitors have been released.
				player.storeMe();
				return transaction(() -> _transactions.load(profileId));
			}
			finally { _arrivalCaptures.remove(profileId, captured); }
		});
	}

	private boolean currentHistoricalAdmission(long profileId, Player player, PlayerNativeWork.Owner owner, HistoricalAdmission admission)
	{
		if ((admission == null) || (_historicalAdmissions.get(profileId) != admission) || (_transitions.get(profileId) != TransitionKind.MATERIALIZING) || (admission.characterObjectId() != player.getObjectId()) || (owner == null) || (player.getNativeWorkOwner() != owner) || (owner.player() != player) || !owner.isCurrent()) { return false; }
		final var entry = _materialization.get().find(profileId).orElse(null);
		if ((entry == null) || (entry.characterObjectId() != player.getObjectId()) || (entry.materializedAtNanos() != owner.epoch())) { return false; }
		return currentHistoricalComponents(profileId, admission);
	}

	private boolean currentHistoricalComponents(long profileId, HistoricalAdmission admission)
	{
		if ((admission == null) || (_historicalAdmissions.get(profileId) != admission)) { return false; }
		final var component = _profiles.findComponent(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE).orElse(null);
		if ((component == null) || (component.profileId() != profileId) || (component.componentSchemaVersion() != PhantomBackgroundCatchupState.SCHEMA_VERSION) || (component.rowVersion() != admission.rowVersion()) || !PhantomBackgroundTransaction.payloadDigest(component.payload()).equals(admission.payloadDigest())) { return false; }
		final var catchup = new PhantomBackgroundCatchupStateCodec().decode(component.payload());
		return !admission.requestId().isBlank() && catchup.owns(admission.requestId()) && (catchup.modelVersion() == PhantomBackgroundState.MODEL_VERSION)
			&& Objects.equals(admission.goal(), _profiles.findComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE).orElse(null));
	}

	private PhantomBackgroundState refreshNativeVitalsLocked(long profileId, Player player, PhantomBackgroundTransaction.Result loaded, StringBuilder reason, PhantomBackgroundState.Hashes hashes, boolean historical, PhantomGoal exactGoal)
	{
		final PhantomBackgroundState state = loaded.state();
		final var progress = state.progress();
		if (((state.state() != State.DEAD) && (state.state() != State.READY)) || (!state.hashes().equals(hashes) && !historical)) { reason.append("state=").append(state.state()).append(",hashMatch=").append(state.hashes().equals(hashes)); return null; }
		if (state.vitals().currentCp() > player.getMaxCp()) { reason.append("CP_ABOVE_MAX"); return null; }
		if ((state.state() == State.READY) && ((state.vitals().currentHp() > player.getMaxHp()) || (state.vitals().currentMp() > player.getMaxMp()))) { reason.append("HP_MP_ABOVE_MAX"); return null; }
		final var vitals = new PhantomBackgroundState.Vitals(state.vitals().currentHp(), player.getMaxHp(), state.state() == State.DEAD ? Math.min(state.vitals().currentMp(), player.getMaxMp()) : state.vitals().currentMp(), player.getMaxMp(), state.vitals().currentCp(), player.getMaxCp());
		final var normalized = new PhantomBackgroundState(state.state(), state.identity(), progress, vitals, state.position(), state.combat(), state.loadout(), state.inventory(), state.autoGetSkills(), state.clock(), state.receipt(), state.hashes());
		if (!_authority.matchesRuntime(player, normalized)) { reason.append("OTHER_RUNTIME_FIELDS"); return null; }
		final var intentGoal = exactGoal == null ? _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null) : exactGoal;
		final var goal = PhantomGoalStateStore.nativeRootType(intentGoal) ? intentGoal : _goals.retainedNativeGoal(profileId, intentGoal).goal();
		if ((!PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType()) && !(historical && PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE.equals(goal.goalType())) && !PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, goal)) || goal.status() != PhantomGoalStatus.ACTIVE) { reason.append("GOAL:").append(goal.goalType()).append("/").append(goal.status()); return null; }
		final var captured = _authority.captureOwnedNative(profileId, player, goal, normalized).state();
		if (!captured.vitals().equals(vitals)) { reason.append("CAPTURE_VITALS"); return null; }
		if (!captured.progress().equals(progress) || !captured.identity().equals(state.identity()) || !captured.position().equals(state.position()) || !captured.receipt().equals(state.receipt()) || !captured.clock().equals(state.clock()) || !captured.hashes().equals(hashes)) { reason.append("CAPTURE_DURABLE_FIELDS"); return null; }
		if (!captured.inventory().objects().equals(state.inventory().objects()) || !captured.autoGetSkills().equals(state.autoGetSkills())) { reason.append("CAPTURE_INVENTORY_OR_AUTOGET"); return null; }
		final var witnessed = captureOwnedInventory(player, captured);
		if (!witnessed.inventory().canonicalHash().equals(state.inventory().canonicalHash())) { reason.append("CAPTURE_FULL_INVENTORY_HASH"); return null; }
		return witnessed;
	}

	@Override
	public void materializeSucceeded(long profileId, int characterObjectId)
	{
		requireTransition(profileId, TransitionKind.MATERIALIZING);
		releaseTransition(profileId, TransitionKind.MATERIALIZING);
	}

	@Override
	public void materializeAborted(long profileId, int characterObjectId)
	{
		if (_transitions.get(profileId) != TransitionKind.MATERIALIZING)
		{
			return;
		}
		try
		{
			final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
			if (loaded.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT)
			{
				return;
			}
			final PhantomBackgroundTransaction.Result recovered = transaction(() -> _transactions.abortMaterialization(profileId, characterObjectId));
			if (!recovered.successful() || (recovered.state() == null) || ((recovered.state().state() != State.READY) && (recovered.state().state() != State.DEAD)))
			{
				final boolean localFence = (recovered.state() != null) && (recovered.state().identity().profileId() == profileId) && (recovered.state().identity().characterObjectId() == characterObjectId) && (recovered.state().state() == State.INCONSISTENT) && ((recovered.status() == PhantomBackgroundTransaction.Status.INCONSISTENT) || (recovered.status() == PhantomBackgroundTransaction.Status.OWNED_STORE_CANONICAL_NEITHER));
				if (!localFence) { failStop(); }
			}
		}
		finally
		{
			releaseTransition(profileId, TransitionKind.MATERIALIZING);
		}
	}

	@Override
	public void beforeStore(long profileId, Player player)
	{
		if (!claimStoreTransition(profileId))
		{
			throw new IllegalStateException("Background transition is already owned.");
		}
		_cleanupStores.put(profileId, Boolean.TRUE);
		_visibleCheckpoints.remove(profileId);
	}

	@Override
	public void afterStore(long profileId, Player player)
	{
		try
		{
			afterStoreInternal(profileId, player);
		}
		finally
		{
			_cleanupStores.remove(profileId);
			releaseStoreTransition(profileId);
		}
	}

	private void afterStoreInternal(long profileId, Player player)
	{
		requireStoreTransition(profileId);
		if (player.hasOwnedStoreBoundary())
		{
			var completed = transaction(() -> _transactions.load(profileId));
			if (completed.status() == PhantomBackgroundTransaction.Status.STATE_ABSENT) { return; }
			if (completed.successful() && (completed.state() != null) && (completed.state().state() == State.MATERIALIZED)) { completed = transaction(() -> _transactions.abortMaterialization(profileId, player.getObjectId())); }
			if (!completed.successful() || (completed.state() == null) || ((completed.state().state() != State.READY) && (completed.state().state() != State.DEAD))) { throw new IllegalStateException("OWNED_STORE_CLEANUP_NOT_FINALIZED"); }
			return;
		}
		final PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
		final PhantomBackgroundState previous = loaded.successful() ? loaded.state() : null;
		if ((loaded.status() != PhantomBackgroundTransaction.Status.STATE_ABSENT) && !loaded.successful())
		{
			throw new IllegalStateException("Existing background state could not be read after Player.storeMe().");
		}
		final PhantomGoal goal = _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null);
		if (goal == null)
		{
			if (previous != null)
			{
				throw new IllegalStateException("Existing background state lost its explicit goal.");
			}
			releaseStoreTransition(profileId);
			return;
		}
		if (PhantomAcquisitionGoalSpec.GOAL_TYPE.equals(goal.goalType()))
		{
			final PhantomAcquisitionGoalSpec acquisition = PhantomAcquisitionGoalSpec.parse(goal);
			final var capture = _authority.captureOwnedNativeAcquisition(profileId, player, goal, previous, acquisition.itemId());
			final PhantomBackgroundTransaction.Result stored = transaction(() -> _transactions.captureBaseline(capture.state(), goal, capture.context()));
			if (!stored.successful())
			{
				throw new IllegalStateException("Canonical acquisition background baseline capture failed.");
			}
			final PhantomBackgroundTransaction.Result verified = transaction(() -> _transactions.reconcileVerifyPending(profileId, player.getObjectId()));
			if (!verified.successful() || (verified.state() == null) || ((verified.state().state() != State.READY) && (verified.state().state() != State.DEAD)))
			{
				throw new IllegalStateException("Canonical acquisition background baseline verification failed.");
			}
			releaseStoreTransition(profileId);
			return;
		}
		try
		{
			PhantomBackgroundGoalSpec.parseLifecycle(goal);
		}
		catch (IllegalArgumentException exception)
		{
			if (previous != null)
			{
				throw new IllegalStateException("Existing background state no longer has an exact farm.background goal.", exception);
			}
			releaseStoreTransition(profileId);
			return;
		}
		final var capture = _authority.captureOwnedNative(profileId, player, goal, previous);
		final PhantomBackgroundTransaction.Result stored = transaction(() -> goal.status() == PhantomGoalStatus.ACTIVE ? _transactions.captureBaseline(capture.state(), goal, capture.context()) : _transactions.captureLifecycleBaseline(capture.state(), goal, capture.context()));
		if (!stored.successful())
		{
			throw new IllegalStateException("Canonical background baseline capture failed: " + stored.status());
		}
		final PhantomBackgroundTransaction.Result verified = transaction(() -> _transactions.reconcileVerifyPending(profileId, player.getObjectId()));
		if (!verified.successful() || (verified.state() == null) || ((verified.state().state() != State.READY) && (verified.state().state() != State.DEAD)))
		{
			throw new IllegalStateException("Canonical background baseline verification failed.");
		}
		releaseStoreTransition(profileId);
	}

	public Snapshot snapshot()
	{
		final Map<String, Long> outcomes = new java.util.TreeMap<>();
		_virtualFarmOutcomes.forEach((key, value) -> outcomes.put(key, value.get()));
		return new Snapshot(_state, _currentOperations.get(), _peakOperations.get(), _currentIdentityLeases.get(), _peakIdentityLeases.get(), _currentTransactions.get(), _peakTransactions.get(), _currentTransitionClaims.get(), _peakTransitionClaims.get(), _completedOperations.get(), _idempotentOperations.get(), _retryOperations.get(), _failedOperations.get(), _retainedIdentityLeases.size(), Map.copyOf(outcomes));
	}

	public QuiescenceSnapshot materializationQuiescence()
	{
		final int materializing = transitionClaimCount(TransitionKind.MATERIALIZING);
		return new QuiescenceSnapshot(_currentOperations.get(), _currentIdentityLeases.get(), _currentTransactions.get(), _retainedIdentityLeases.size(), materializing);
	}

	private OperationClaim acquire(long profileId, PhantomGoal goal, long activityGeneration, long tickSequence)
	{
		return acquire(profileId, goal, activityGeneration, tickSequence, false);
	}

	private OperationClaim acquire(long profileId, PhantomGoal goal, long activityGeneration, long tickSequence, boolean historical)
	{
		return acquire(profileId, goal, activityGeneration, tickSequence, historical, true, null);
	}

	private OperationClaim acquire(long profileId, PhantomGoal goal, long activityGeneration, long tickSequence, boolean historical, boolean reconcilePending, PhantomBackgroundState.Hashes observedHashes)
	{
		if (observedHashes != null && reconcilePending) { throw new IllegalArgumentException("Observation cannot reconcile pending writes."); }
		if ((activityGeneration <= 0) || (tickSequence <= 0))
		{
			return OperationClaim.failed(OperationResult.replan("activity.identity_invalid"));
		}
		synchronized (this)
		{
			if (_state != ServiceState.RUNNING)
			{
				return OperationClaim.failed(retry("service.not_running"));
			}
			if (_transitions.containsKey(profileId) || (_operations.putIfAbsent(profileId, Boolean.TRUE) != null))
			{
				return OperationClaim.failed(retry("ownership.transition_or_operation"));
			}
			increment(_currentOperations, _peakOperations);
		}
		if (_partyParticipation.blocksBackground(profileId))
		{
			return releaseFailedOperation(profileId, retry("party.materialized_only"));
		}
		Lease lease = null;
		boolean leaseCounted = false;
		try
		{
			final PhantomProfile profile = _profiles.find(profileId).orElse(null);
			if ((profile == null) || (profile.characterObjectId() == null))
			{
				return releaseFailedOperation(profileId, OperationResult.replan("profile.unlinked"));
			}
			final int characterObjectId = profile.characterObjectId();
			lease = _identities.tryAcquire(characterObjectId, OwnerKind.BACKGROUND);
			if (lease == null)
			{
				return releaseFailedOperation(profileId, retry("identity.busy"));
			}
			increment(_currentIdentityLeases, _peakIdentityLeases);
			leaseCounted = true;
			if ((World.getInstance().getPlayer(characterObjectId) != null) || (World.getInstance().findObject(characterObjectId) != null) || PlayerAutoSaveTaskManager.getInstance().containsObjectId(characterObjectId))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, retry("identity.runtime_busy"));
			}
			final PhantomGoal actual = _goals.load(profileId).map(PhantomGoalStateStore.StoredGoal::goal).orElse(null);
			final PhantomBackgroundGoalSpec spec;
			try
			{
				spec = historical && (actual != null) && (actual.status() == PhantomGoalStatus.ACTIVE) && PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE.equals(actual.goalType()) ? PhantomBackgroundGoalSpec.parseLifecycle(actual) : PhantomBackgroundGoalSpec.parse(actual);
			}
			catch (IllegalArgumentException exception)
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, OperationResult.replan("goal.not_current"));
			}
			if (!Objects.equals(actual, goal))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, OperationResult.replan("goal.stale"));
			}
			PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
			if ((loaded.state() != null) && (loaded.state().state() == State.VERIFY_PENDING))
			{
				if (!reconcilePending)
				{
					closeLease(lease);
					return releaseFailedOperation(profileId, retry("state.verify_pending"));
				}
				loaded = transaction(() -> _transactions.reconcileVerifyPending(profileId, characterObjectId));
			}
			if (!loaded.successful() || (loaded.state() == null))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, mapTransactionFailure(loaded.status()));
			}
			if (!loaded.state().hashes().equals(_authority.hashes()) && !loaded.state().hashes().equals(observedHashes))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, OperationResult.replan("authority.hash_stale"));
			}
			if (!historical && PhantomOffscreenOutdoorTravel.taggedReceipt(loaded.state()))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, retry("offscreen.debt_requires_historical_or_native"));
			}
			return OperationClaim.acquired(this, profileId, characterObjectId, lease, loaded.state(), spec);
		}
		catch (RuntimeException exception)
		{
			if ((lease != null) && leaseCounted)
			{
				closeLease(lease);
			}
			return releaseFailedOperation(profileId, retry("background.acquire_failed"));
		}
	}

	private OperationClaim acquireAcquisition(long profileId, PhantomGoal goal, long goalRowVersion, PhantomAcquisitionState acquisitionState, long activityGeneration, long tickSequence)
	{
		if (_state != ServiceState.RUNNING)
		{
			return OperationClaim.failed(retry("service.not_running"));
		}
		if (_operations.putIfAbsent(profileId, Boolean.TRUE) != null)
		{
			return OperationClaim.failed(retry("background.busy"));
		}
		increment(_currentOperations, _peakOperations);
		if (_partyParticipation.blocksBackground(profileId))
		{
			return releaseFailedOperation(profileId, retry("party.materialized_only"));
		}
		Lease lease = null;
		boolean leaseCounted = false;
		try
		{
			final PhantomProfile profile = _profiles.find(profileId).orElse(null);
			if ((profile == null) || (profile.characterObjectId() == null))
			{
				return releaseFailedOperation(profileId, OperationResult.replan("profile.unlinked"));
			}
			final int characterObjectId = profile.characterObjectId();
			lease = _identities.tryAcquire(characterObjectId, OwnerKind.BACKGROUND);
			if (lease == null)
			{
				return releaseFailedOperation(profileId, retry("identity.busy"));
			}
			increment(_currentIdentityLeases, _peakIdentityLeases);
			leaseCounted = true;
			if ((World.getInstance().getPlayer(characterObjectId) != null) || (World.getInstance().findObject(characterObjectId) != null) || PlayerAutoSaveTaskManager.getInstance().containsObjectId(characterObjectId))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, retry("identity.runtime_busy"));
			}
			final PhantomGoalStateStore.StoredGoal storedGoal = _goals.load(profileId).orElse(null);
			if ((storedGoal == null) || (storedGoal.rowVersion() != goalRowVersion) || !storedGoal.goal().equals(goal))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, OperationResult.replan("goal.stale"));
			}
			final PhantomAcquisitionGoalSpec spec = PhantomAcquisitionGoalSpec.parse(storedGoal.goal());
			if ((acquisitionState.goalId() != goal.goalId()) || (acquisitionState.goalRevision() != goal.revision()) || (acquisitionState.targetItemId() != spec.itemId()))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, OperationResult.replan("acquisition.state.stale"));
			}
			PhantomBackgroundTransaction.Result loaded = transaction(() -> _transactions.load(profileId));
			if ((loaded.state() != null) && (loaded.state().state() == State.VERIFY_PENDING))
			{
				loaded = transaction(() -> _transactions.reconcileVerifyPending(profileId, characterObjectId));
			}
			if (!loaded.successful() || (loaded.state() == null))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, mapTransactionFailure(loaded.status()));
			}
			if (!loaded.state().hashes().equals(_authority.hashes()))
			{
				closeLease(lease);
				return releaseFailedOperation(profileId, OperationResult.replan("authority.hash_stale"));
			}
			return OperationClaim.acquired(this, profileId, characterObjectId, lease, loaded.state(), null);
		}
		catch (RuntimeException exception)
		{
			if ((lease != null) && leaseCounted)
			{
				closeLease(lease);
			}
			return releaseFailedOperation(profileId, retry("background.acquire_failed"));
		}
	}

	public FarmInputAttempt historicalFarmAttempt(long profileId, PhantomGoal goal)
	{
		final PhantomBackgroundState state = acquisitionSnapshot(profileId).orElseThrow();
		return ordinaryFarmAttempt(profileId, state.identity().characterObjectId(), state, PhantomBackgroundGoalSpec.parse(goal));
	}

	private FarmInputAttempt ordinaryFarmAttempt(long profileId, int characterObjectId, PhantomBackgroundState state, PhantomBackgroundGoalSpec spec)
	{
		try
		{
			if (!state.hashes().equals(_authority.hashes())) { return FarmInputAttempt.failed(FarmInputFailure.AUTHORITY_STALE, "farm.generation_changed"); }
			final List<Integer> skillIds = java.util.stream.Stream.concat(_authority.ordinarySpoilSkillIds(state.identity().activeClassId()).stream(), java.util.stream.Stream.of(state.loadout().selectedSkillId())).filter(id -> id > 0).distinct().sorted().toList();
			Map<Integer, Integer> skills = Map.of();
			if (!skillIds.isEmpty())
			{
				final var eligibility = transaction(() -> _transactions.readAcquisitionEligibility(profileId, characterObjectId, state.identity().classIndex(), state.identity().activeClassId(), skillIds, state.hashes().progression(), _authority.hashes()));
				if (!eligibility.successful()) { return FarmInputAttempt.failed(FarmInputFailure.RESOURCE_STALE, "farm.durable_skill_evidence_unavailable:" + eligibility.status()); }
				skills = eligibility.snapshot().skillLevels();
				if ((state.loadout().selectedSkillId() > 0) && (skills.getOrDefault(state.loadout().selectedSkillId(), 0) < state.loadout().selectedSkillLevel())) { return FarmInputAttempt.failed(FarmInputFailure.RESOURCE_STALE, "farm.durable_skill_changed"); }
			}
			return _authority.tryFarmInput(state, spec, skills);
		}
		catch (RuntimeException exception)
		{
			return FarmInputAttempt.failed(FarmInputFailure.UNKNOWN, exception.getClass().getSimpleName());
		}
	}

	private OperationResult ordinaryProjectionGate(OperationClaim claim, PhantomGoal goal, FarmInput input, PhantomBackgroundTransaction.CatchupMutation catchup)
	{
		try
		{
			final var state = claim.state();
			final var skillIds = java.util.stream.Stream.concat(_authority.ordinarySpoilSkillIds(state.identity().activeClassId()).stream(), java.util.stream.Stream.of(state.loadout().selectedSkillId())).filter(id -> id > 0).distinct().sorted().toList();
			Map<Integer, Integer> skills = Map.of();
			if (!skillIds.isEmpty())
			{
				final var eligibility = transaction(() -> _transactions.readAcquisitionEligibility(claim.profileId(), claim.characterObjectId(), state.identity().classIndex(), state.identity().activeClassId(), skillIds, state.hashes().progression(), _authority.hashes()));
				if (!eligibility.successful()) { return mapTransactionFailure(eligibility.status()); }
				skills = eligibility.snapshot().skillLevels();
			}
			final var currentInput = _authority.tryFarmInput(state, PhantomBackgroundGoalSpec.parse(goal), skills);
			if (!currentInput.successful()) { return OperationResult.replan(farmFailureReason(currentInput)); }
			if (!currentInput.input().target().equals(input.target()) || !Objects.equals(currentInput.input().champions(), input.champions())) { return retry("farm.authority_input_changed"); }
			final var projection = _authority.ordinaryInventoryProjection(state, goal, input, skills);
			if (state.inventory().mutableItemIds().equals(projection.requiredItemIds())) { return null; }
			final var refreshed = transaction(() -> _transactions.refreshOrdinaryInventoryProjection(state, goal, catchup, claim._nativeContext, projection, claim._lease));
			if (refreshed.status() == PhantomBackgroundTransaction.Status.COMMIT_OUTCOME_UNKNOWN)
			{
				claim.retainIdentity(); failStop();
				return OperationResult.inconsistent("farm.inventory_projection_outcome_unverified");
			}
			final var observer = _projectionObserver;
			if (refreshed.successful() && observer != null)
			{
				try { observer.accept(new OrdinaryProjectionCommit(state, claim._nativeContext, projection, claim._lease), refreshed); }
				catch (Throwable ignored) { /* Passive proof cannot change an already committed projection. */ }
			}
			return refreshed.successful() ? retry("farm.inventory_projection_refreshed") : mapTransactionFailure(refreshed.status());
		}
		catch (RuntimeException failure) { return OperationResult.replan("farm.inventory_projection_unavailable:" + failure.getClass().getSimpleName()); }
	}
	public static String farmFailureReason(FarmInputAttempt attempt)
	{
		return "catchup.authority." + attempt.failure().name().toLowerCase(java.util.Locale.ROOT) + (attempt.failure() == FarmInputFailure.UNKNOWN ? ":" + attempt.reason() : "");
	}

	private BatchResult evaluateOrdinaryFarm(PhantomBackgroundState state, PhantomGoal goal, FarmInput input, OperationClaim claim)
	{
		return evaluateOrdinaryFarm(_model, state, goal, input, claim._nativeContext.afterPolicy(), !_drainVirtualChampions, null);
	}

	static BatchResult evaluateOrdinaryFarm(PhantomBackgroundModel model, PhantomBackgroundState state, PhantomGoal goal, FarmInput input,
		PhantomBackgroundSimulationPolicy policy, boolean useChampions, PhantomBackgroundRest.Facts recoveryFacts)
	{
		final var request = new BatchRequest(state, input.target(), input.rewardPolicy(), input.deathPolicy(), input.experienceTable(), input.levelForExperience(), false, input.mechanics());
		// Both callers hold the existing area reservation. Capacity comes from matching stock rows;
		// the follow-up is another virtual opportunity within that area, without a World target.
		return model.evaluate(request, policy, useChampions ? input.champions() : null, goal.goalId(), goal.revision(),
			input.spawnCapacity() > 1, id -> ItemData.getInstance().getTemplate(id).getWeight(), PlayerConfig.MAX_ADENA, PlayerConfig.AUTO_LOOT_SLOT_LIMIT, recoveryFacts);
	}

	private OperationResult commitOrdinaryFarm(OperationClaim claim, FarmInput input, PhantomBackgroundTransaction.Command command, BatchResult batch)
	{
		if (input.champions() != null && !input.champions().current())
		{
			return retry("farm.champion_config_changed");
		}
		final var window = batch.farmWindow();
		final PhantomBackgroundTransaction.Command farmCommand;
		if (window != null && window.recovery() != null)
		{
			final var context = claim._nativeContext;
			final var offscreen = new PhantomBackgroundTransaction.OffscreenProof(_offscreenAdmission, _authority, _authority.topologyGeneration(),
				context.afterPolicy().maximumBatchMillis(), command.expectedState().position());
			final var recovery = new PhantomBackgroundTransaction.FarmRecoveryProof(input.topologyNodeId(), input.spawnCapacity(), input.champions());
			final var policy = new PhantomBackgroundTransaction.PolicyMutation(context, PhantomBackgroundSimulationPolicy.Operation.FARM,
				batch.policy(), claim._lease, null, offscreen, () -> historicalRestCurrent(claim, command.goal()), recovery);
			farmCommand = command.withFarmSettlement(batch, policy);
		}
		else
		{
			farmCommand = ordinaryCommand(claim, command, batch.policy()).withFarmSettlement(batch);
		}
		final OperationResult result = commit(claim, farmCommand, batch);
		if (result.status() != OperationStatus.SUCCESS && result.status() != OperationStatus.IDEMPOTENT && batch.settlement() != null)
		{
			if (batch.normalVictories() > 0) { addVirtualFarmCount("NORMAL.SETTLEMENT_FAILED", 1); }
			if (batch.settlement().championAward() != null) { addVirtualFarmCount(batch.championEvidence().type().name() + ".SETTLEMENT_FAILED", 1); }
		}
		final long now = System.nanoTime();
		final long next = _nextVirtualFarmReportNanos.get();
		if (!_virtualFarmOutcomes.isEmpty() && (next == 0 || now - next >= 0)
			&& _nextVirtualFarmReportNanos.compareAndSet(next, now + java.util.concurrent.TimeUnit.SECONDS.toNanos(30)))
		{
			final var totals = new java.util.TreeMap<String, Long>();
			_virtualFarmOutcomes.forEach((key, count) -> totals.put(key, count.get()));
			java.util.logging.Logger.getLogger(PhantomBackgroundService.class.getName()).info("Phantom virtual farm JVM totals " + totals);
		}
		return result;
	}

	private void countCommittedVirtualFarm(ActionKind action, BatchResult batch)
	{
		final var recovery = batch.farmWindow().recovery();
		if (batch.normalVictories() > 0)
		{
			observeVirtualFarm("NORMAL.VICTORY", batch.normalVictories(), batch.elapsedMillis() - (recovery == null ? 0 : recovery.millis()));
		}
		countVirtualFarmWindow(action, batch.farmWindow());
		final var settlement = batch.settlement();
		if (settlement != null)
		{
			final var total = PhantomBackgroundModel.RewardTotals.of(settlement.experience(), settlement.skillPoints(), settlement.creditedLoot(), batch.groundLosses());
			final var champion = settlement.championAward();
			if (champion != null) { countVirtualFarmRewards(batch.championEvidence().type().name(), champion); }
			if (batch.normalVictories() > 0) { countVirtualFarmRewards("NORMAL", champion == null ? total : total.excluding(champion)); }
		}
	}

	private void countVirtualFarmWindow(ActionKind action, PhantomBackgroundModel.FarmWindow window)
	{
		final String prefix = action.name() + ".";
		long avoidanceMillis = 0;
		for (var evidence : window.championOutcomes())
		{
			observeVirtualFarm(evidence.type().name() + "." + evidence.outcome().name(), 1, evidence.elapsedMillis());
			if (evidence.outcome() == PhantomBackgroundChampionFarm.Outcome.AVOIDED) { avoidanceMillis += evidence.elapsedMillis(); }
		}
		addVirtualFarmCount(prefix + "BATCHES", 1);
		addVirtualFarmCount(prefix + "BUDGET_MS", window.budgetMillis());
		final var recovery = window.recovery();
		addVirtualFarmCount(prefix + "MODEL_MS", window.combatMillis() + window.disengageMillis() + window.searchMillis()
			+ (recovery == null ? 0 : recovery.millis()));
		addVirtualFarmCount(prefix + "COMBAT_MS", window.combatMillis());
		addVirtualFarmCount(prefix + "AVOIDANCE_MS", avoidanceMillis);
		addVirtualFarmCount(prefix + "INTERRUPT_DISENGAGE_MS", window.disengageMillis() - avoidanceMillis);
		addVirtualFarmCount(prefix + "SEARCH_MS", window.searchMillis());
		addVirtualFarmCount(prefix + "CARRIED_MS", window.carriedMillis());
		addVirtualFarmCount(prefix + "UNUSED_MS", window.unusedMillis());
		addVirtualFarmCount(prefix + "UNUSED." + window.stop().name() + "_MS", window.unusedMillis());
		addVirtualFarmCount(prefix + "STOP." + window.stop().name(), 1);
		countReserveCause(action, window);
		if (recovery != null)
		{
			final String rest = prefix + "REST_IN_WINDOW.";
			addVirtualFarmCount(rest + "WINDOWS", 1);
			addVirtualFarmCount(rest + "PHASES", 1);
			addVirtualFarmCount(rest + "TICKS", recovery.ticks());
			addVirtualFarmCount(rest + "MS", recovery.millis());
			addVirtualFarmCount(rest + "HP", (long) recovery.after().currentHp() - (long) recovery.before().currentHp());
			addVirtualFarmCount(rest + "MP", (long) recovery.after().currentMp() - (long) recovery.before().currentMp());
			addVirtualFarmCount(rest + "NEXT_NORMAL_WINS", recovery.normalWinsAfter());
			if (recovery.normalWinsAfter() == 0) { addVirtualFarmCount(rest + "TERMINAL_TAILS", 1); }
		}
		if (action == ActionKind.HISTORICAL_FARM) { addVirtualFarmCount(prefix + "CALENDAR_MS", 60_000); }
		if (window.alternative() != null)
		{
			addVirtualFarmCount(prefix + "ALTERNATIVE.SELECTED", 1);
			addVirtualFarmCount(prefix + "ALTERNATIVE." + window.alternative().name(), 1);
			if (window.alternativeSettled()) { addVirtualFarmCount(prefix + "ALTERNATIVE.SETTLED", 1); }
		}
		if (window.continuationNormalWins() > 0)
		{
			addVirtualFarmCount(prefix + "CONTINUATION.BATCHES", 1);
			addVirtualFarmCount(prefix + "CONTINUATION.NORMAL_WINS", window.continuationNormalWins());
		}
		addVirtualFarmCount(prefix + "CONTINUATION.MODEL_MS", window.continuationMillis());
	}

	private void countReserveCause(ActionKind action, PhantomBackgroundModel.FarmWindow window)
	{
		if (window != null && window.reserveCause() != null)
		{
			addVirtualFarmCount(action.name() + ".RESERVE." + window.reserveCause().name(), 1);
		}
	}

	private void countVirtualFarmRewards(String tier, PhantomBackgroundModel.RewardTotals totals)
	{
		addVirtualFarmCount(tier + ".EXP", totals.experience());
		addVirtualFarmCount(tier + ".SP", totals.skillPoints());
		addVirtualFarmCount(tier + ".CREDITED_UNITS", totals.credited());
		addVirtualFarmCount(tier + ".LOST_UNITS", totals.lost());
		addVirtualFarmCount(tier + ".ADENA", totals.adena());
		addVirtualFarmCount(tier + ".LOST_ADENA", totals.lostAdena());
	}

	private void addVirtualFarmCount(String key, long amount)
	{
		if (amount > 0) { _virtualFarmOutcomes.computeIfAbsent(key, _ -> new AtomicLong()).addAndGet(amount); }
	}

	private void countHistoricalRestProgress(PhantomBackgroundTransaction.Command command)
	{
		final var key = command.operationKey();
		if (key.actionKind() == ActionKind.HISTORICAL_REST)
		{
			final var before = command.expectedState().vitals();
			addVirtualFarmCount("HISTORICAL_REST.COMMITTED", 1);
			addVirtualFarmCount("HISTORICAL_REST.MINUTES", 1);
			addVirtualFarmCount("HISTORICAL_REST.HP", (long) (command.vitals().currentHp() - before.currentHp()));
			addVirtualFarmCount("HISTORICAL_REST.MP", (long) (command.vitals().currentMp() - before.currentMp()));
			synchronized (_restedRequests)
			{
				_restedRequests.remove(key.profileId());
				_restedRequests.put(key.profileId(), key.historical().requestId());
				if (_restedRequests.size() > 4096) { _restedRequests.pollFirstEntry(); }
			}
		}
		else if (key.actionKind() == ActionKind.HISTORICAL_FARM && command.farmSettlement() != null)
		{
			final String request;
			synchronized (_restedRequests) { request = _restedRequests.remove(key.profileId()); }
			if (key.historical().requestId().equals(request)) { addVirtualFarmCount("HISTORICAL_REST.SAME_REQUEST_FARM_MINUTES", 1); }
		}
	}

	private void observeVirtualFarm(String outcome, int count, long elapsedMillis)
	{
		if (_virtualFarmOutcomes.computeIfAbsent(outcome, _ -> new AtomicLong()).getAndAdd(count) == 0)
		{
			java.util.logging.Logger.getLogger(PhantomBackgroundService.class.getName()).info("Phantom virtual farm first committed " + outcome + " elapsedMillis=" + elapsedMillis + " count=" + count);
		}
	}

	private OperationResult commit(OperationClaim claim, PhantomBackgroundTransaction.Command command)
	{
		return commit(claim, command, null);
	}

	private OperationResult commit(OperationClaim claim, PhantomBackgroundTransaction.Command command, BatchResult ordinaryFarm)
	{
		if (_partyParticipation.blocksBackground(claim.profileId()))
		{
			return retry("party.materialized_only");
		}
		final var action = command.operationKey().actionKind();
		final boolean rest = action == ActionKind.HISTORICAL_REST;
		final boolean mixedFarm = command.policy() != null && command.policy().farmRecovery() != null;
		final String restPrefix = rest ? "HISTORICAL_REST." : "HISTORICAL_FARM.REST_IN_WINDOW.";
		if (mixedFarm) { addVirtualFarmCount(restPrefix + "ATTEMPTS", 1); }
		if ((rest || mixedFarm) && !PhantomBackgroundTransaction.restAdmission(command))
		{
			addVirtualFarmCount(restPrefix + "REFUSED.ADMISSION", 1);
			return retry("catchup.rest.admission_denied");
		}
		if (!rest && !mixedFarm && command.policy() != null && command.policy().offscreen() != null && !PhantomBackgroundTransaction.offscreenAdmission(command))
		{
			return retry("catchup.offscreen.observer_denied");
		}
		PhantomBackgroundTransaction.Result result = transaction(() -> _transactions.execute(command));
		boolean recoveredCommit = false;
		if ((result.status() == PhantomBackgroundTransaction.Status.COMMIT_OUTCOME_UNKNOWN) || (result.status() == PhantomBackgroundTransaction.Status.POST_COMMIT_VERIFICATION_FAILED))
		{
			final PhantomBackgroundTransaction.Result retryVerification = transaction(() -> _transactions.reconcileVerifyPending(claim.profileId(), claim.characterObjectId()));
			if (exactOperationVerified(command, retryVerification))
			{
				recoveredCommit = true;
				result = new PhantomBackgroundTransaction.Result(PhantomBackgroundTransaction.Status.IDEMPOTENT, retryVerification.state());
			}
			else if (retryVerification.successful() && command.expectedState().equals(retryVerification.state()))
			{
				return retry("transaction.outcome_uncommitted");
			}
			else
			{
				claim.retainIdentity();
				failStop();
				_failedOperations.incrementAndGet();
				return OperationResult.inconsistent("transaction.outcome_unverified");
			}
		}
		if (result.status() == PhantomBackgroundTransaction.Status.IDEMPOTENT)
		{
			final PhantomBackgroundTransaction.Result verified = transaction(() -> _transactions.reconcileVerifyPending(claim.profileId(), claim.characterObjectId()));
			if (!exactOperationVerified(command, verified))
			{
				claim.retainIdentity();
				failStop();
				_failedOperations.incrementAndGet();
				return OperationResult.inconsistent("transaction.idempotent_unverified");
			}
			observeCommittedOperation(command, verified);
			publishPosition(claim.profileId(), verified);
			// The writer entered its commit path during this invocation, and the exact receipt is verified.
			if (recoveredCommit && ordinaryFarm != null)
			{
				countCommittedVirtualFarm(action, ordinaryFarm);
				addVirtualFarmCount(action.name() + ".COMMIT_RECOVERED", 1);
			}
			if (recoveredCommit) { countHistoricalRestProgress(command); }
			_idempotentOperations.incrementAndGet();
			return OperationResult.idempotent("transaction.idempotent");
		}
		if (result.status() == PhantomBackgroundTransaction.Status.SUCCESS)
		{
			observeCommittedOperation(command, result);
			publishPosition(claim.profileId(), result);
			if (ordinaryFarm != null) { countCommittedVirtualFarm(command.operationKey().actionKind(), ordinaryFarm); }
			countHistoricalRestProgress(command);
			_completedOperations.incrementAndGet();
			final var observer = _committedFarm;
			if (observer != null && command.farmSettlement() != null && result.state().acceptsBackgroundWork() && result.state().clock().champion() == null)
			{
				try { observer.accept(command.goal(), result.state()); }
				catch (RuntimeException unavailable) { /* The completed award remains authoritative. */ }
			}
			return OperationResult.success("transaction.committed");
		}
		final OperationResult failure = mapTransactionFailure(result.status());
		if (rest || mixedFarm) { addVirtualFarmCount(restPrefix + "REFUSED.TRANSACTION", 1); }
		if (failure.status() == OperationStatus.INCONSISTENT)
		{
			_failedOperations.incrementAndGet();
		}
		return failure;
	}

	/** Re-prove only the unchanged failed next step; this scalar query cannot commit travel. */
	String historicalFailedTravelStep(PhantomBackgroundState state, PhantomGoal goal, long cursorMinute)
	{
		if (_state != ServiceState.RUNNING || state == null || state.state() != State.READY || goal == null
			|| goal.status() != PhantomGoalStatus.ACTIVE || !state.hashes().equals(_authority.hashes())) { return ""; }
		try
		{
			return historicalFailedTravelStep(state.position(), state.clock(),
				_authority.advanceTravel(state, PhantomBackgroundGoalSpec.parse(goal), FARM_TRAVEL_BUDGET_MILLIS, cursorMinute));
		}
		catch (RuntimeException unavailable) { return ""; }
	}

	static String historicalFailedTravelStep(PhantomBackgroundState.Position before, PhantomBackgroundState.Clock clock, TravelAdvance advance)
	{
		return advance != null && advance.status() == TravelAdvance.Status.ANCHOR_MISMATCH
			&& before.equals(advance.position()) && clock.equals(advance.clock()) && advance.feeAdena() == 0 && !advance.edgeId().isBlank()
			? advance.edgeId() : "";
	}

	static boolean travelRequiresNative(TravelAdvance advance, PhantomBackgroundSimulationPolicy policy)
	{
		return (advance.mutated() && advance.feeAdena() > 0)
			|| (advance.status() == TravelAdvance.Status.NO_ROUTE) && "local-return".equals(advance.edgeId())
			&& (policy != null) && !policy.farmPosition();
	}

	/** A fresh outdoor trip cannot reuse a historical receipt after a later native STORE. */
	static boolean offscreenDepartureNeedsNative(PhantomBackgroundState state)
	{
		return !PhantomOffscreenOutdoorTravel.taggedReceipt(state)
			&& !PhantomBackgroundTransaction.offscreenReceiptHashCurrent(state, PhantomBackgroundTransaction.expectedAfterHash(state));
	}

	private OperationResult requestNativeTravel(OperationClaim claim)
	{
		final var proof = transaction(() -> _transactions.nativeContext(claim.profileId(), claim.characterObjectId()));
		if (proof.status() != PhantomBackgroundTransaction.Status.SUCCESS) { return mapTransactionFailure(proof.status()); }
		if (!claim.state().equals(proof.state()) || !claim._nativeContext.equals(proof.context())) { return OperationResult.replan("native_context.state_changed"); }
		return OperationResult.replan(nativeContextReason(updateNativeContextSignal(claim.profileId(), proof, true)));
	}

	static boolean paidTravelConflictCandidate(PhantomBackgroundCatchupState state)
	{
		return state.status() == PhantomBackgroundCatchupState.Status.FAILED_REPLAN_REQUIRED
			&& state.failureReason().equals("transaction.state_conflict") && state.goalId() > 0
			&& state.cursorEpochMinute() < state.targetEpochMinute();
	}

	/** Re-prove a currently payable native leg; the old failed claim and its debt stay unchanged. */
	OperationResult handoffPaidHistoricalConflict(long profileId, PhantomGoal goal, PhantomBackgroundCatchupStore.Snapshot expected, BooleanSupplier current)
	{
		final var history = expected.state();
		if (!paidTravelConflictCandidate(history) || !current.getAsBoolean()) { return OperationResult.replan("transaction.state_conflict"); }
		final var currentHashes = _authority.hashes();
		if (!paidTravelKnowledgeCompatible(history.authorityHashes(), currentHashes)) { return OperationResult.replan("transaction.state_conflict"); }
		final var claim = acquire(profileId, goal, history.generation(), Math.addExact(history.intervalOrdinal(), 1), true, false, history.authorityHashes());
		if (!claim.acquired()) { return claim.failure(); }
		try (claim)
		{
			final var state = claim.state();
			if (state.state() != State.READY || PhantomOffscreenOutdoorTravel.taggedReceipt(state) || PhantomOffscreenOutdoorTravel.pending(goal)
				|| _profiles.findComponent(profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE).isPresent()) { return OperationResult.replan("transaction.state_conflict"); }
			final var proof = transaction(() -> _transactions.nativeContext(profileId, claim.characterObjectId()));
			if (proof.status() != PhantomBackgroundTransaction.Status.SUCCESS || !state.equals(proof.state()) || proof.context() == null
				|| proof.context().phase() != PhantomNativeContext.Phase.COMPLETED || proof.context().afterPolicy() == null
				|| !proof.context().permits(PhantomBackgroundSimulationPolicy.Operation.TRAVEL, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint()))
			{ return OperationResult.replan("transaction.state_conflict"); }
			claim._nativeContext = proof.context();
			// Only the pure route query sees current knowledge; native proof remains bound to original bytes.
			final var planning = paidTravelPlanningState(state, currentHashes);
			final var advance = _authority.advanceTravel(planning, claim.spec(), FARM_TRAVEL_BUDGET_MILLIS, history.cursorEpochMinute(), proof.context().afterPolicy());
			if (!advance.mutated() || advance.feeAdena() <= 0 || !advance.edgeId().startsWith("leg.") || !current.getAsBoolean())
			{ return OperationResult.replan("transaction.state_conflict"); }
			if (!history.authorityHashes().equals(currentHashes))
			{
				final var repeated = transaction(() -> _transactions.nativeContext(profileId, claim.characterObjectId()));
				if (repeated.status() != PhantomBackgroundTransaction.Status.SUCCESS || !state.equals(repeated.state())
					|| !proof.context().equals(repeated.context()) || !currentHashes.equals(_authority.hashes()) || !current.getAsBoolean())
				{ return OperationResult.replan("transaction.state_conflict"); }
				return OperationResult.replan("catchup.paid_travel.authority_refresh_required");
			}
			return requestNativeTravel(claim);
		}
		catch (RuntimeException failure) { return retry("catchup.paid_travel.proof_unavailable"); }
	}

	static boolean paidTravelKnowledgeCompatible(PhantomBackgroundState.Hashes original, PhantomBackgroundState.Hashes current)
	{
		return original.topology().equals(current.topology()) && original.progression().equals(current.progression())
			&& original.commerce().equals(current.commerce());
	}

	static PhantomBackgroundState paidTravelPlanningState(PhantomBackgroundState original, PhantomBackgroundState.Hashes current)
	{
		if (!paidTravelKnowledgeCompatible(original.hashes(), current)) { throw new IllegalArgumentException("Paid route authority changed beyond knowledge."); }
		return original.hashes().equals(current) ? original : new PhantomBackgroundState(original.state(), original.identity(), original.progress(),
			original.vitals(), original.position(), original.combat(), original.loadout(), original.inventory(), original.autoGetSkills(), original.clock(), original.receipt(), current);
	}

    private static void observeCommittedOperation(PhantomBackgroundTransaction.Command command, PhantomBackgroundTransaction.Result result)
    {
        final var observer = _commitObserver;
        if (observer != null && command.policy() != null && exactOperationVerified(command, result))
        {
            try { observer.accept(command, result); }
            catch (Throwable ignored) { /* Observation cannot alter an already verified durable operation. */ }
        }
    }

	private static boolean exactOperationVerified(PhantomBackgroundTransaction.Command command, PhantomBackgroundTransaction.Result result)
	{
		return result.successful() && (result.state() != null)
			&& result.state().identity().equals(command.expectedState().identity())
			&& result.state().receipt().operationKey().equals(command.operationKey().digest())
			&& !result.state().receipt().expectedAfterHash().isEmpty();
	}

	private void publishPosition(long profileId, PhantomBackgroundTransaction.Result result)
	{
		if (result.state() != null)
		{
			_committedPosition.accept(profileId, result.state().position());
		}
	}

	private static String bindingHash(PhantomAcquisitionState.MethodBinding binding)
	{
		try
		{
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Objects.toString(binding, "none").getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception exception)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	public OperationResult mapTransactionFailure(PhantomBackgroundTransaction.Status status)
	{
		return switch (status)
		{
			case STALE_OPERATION, GOAL_STALE, HASH_STALE, STATE_CONFLICT, STATE_ABSENT, PROFILE_LINK_STALE, CATCHUP_CONFLICT, NATIVE_CONTEXT_REQUIRED -> OperationResult.replan("transaction." + status.name().toLowerCase());
			case ITEM_CONFLICT -> OperationResult.inconsistent("transaction.item_conflict_canonical");
			case INCONSISTENT, OWNED_STORE_CANONICAL_NEITHER, CANONICAL_MISMATCH, ITEM_LIMIT, UNSUPPORTED_ITEM, UNSUPPORTED_INSTANCE, OBJECT_ID_EXHAUSTED, PROGRESSION_CONFLICT, ACQUISITION_CONFLICT -> OperationResult.inconsistent("transaction." + status.name().toLowerCase());
			case ITEM_BUSY, ITEM_EXPECTED_COUNT_STALE -> retry("transaction." + status.name().toLowerCase());
			default -> retry("transaction." + status.name().toLowerCase());
		};
	}

	static OperationStatus historicalTravelFailureStatus(TravelAdvance.Status status)
	{
		return switch (status)
		{
			case EDGE_CLOSED, NO_ROUTE -> OperationStatus.RETRY;
			default -> OperationStatus.REPLAN;
		};
	}

	private OperationResult retry(String reason)
	{
		_retryOperations.incrementAndGet();
		return OperationResult.retry(reason);
	}

	private OperationClaim releaseFailedOperation(long profileId, OperationResult result)
	{
		_operations.remove(profileId);
		_currentOperations.decrementAndGet();
		return OperationClaim.failed(result);
	}

	private <T> T transaction(Supplier<T> operation)
	{
		increment(_currentTransactions, _peakTransactions);
		try
		{
			return operation.get();
		}
		finally
		{
			_currentTransactions.decrementAndGet();
		}
	}

	private boolean claimTransition(long profileId, TransitionKind kind)
	{
		synchronized (this)
		{
			final boolean lifecycleAllowed = (_state == ServiceState.RUNNING) || ((kind != TransitionKind.MATERIALIZING) && (_state == ServiceState.STOPPING));
			if (!lifecycleAllowed || _operations.containsKey(profileId) || (_transitions.putIfAbsent(profileId, kind) != null))
			{
				return false;
			}
			increment(_currentTransitionClaims, _peakTransitionClaims);
			return true;
		}
	}

	private boolean claimStoreTransition(long profileId)
	{
		synchronized (this)
		{
			final TransitionKind existing = _transitions.get(profileId);
			if ((existing == TransitionKind.MATERIALIZING) || (existing == TransitionKind.DEMATERIALIZING))
			{
				return true;
			}
			final boolean lifecycleAllowed = (_state == ServiceState.RUNNING) || (_state == ServiceState.STOPPING);
			if (!lifecycleAllowed || (existing != null) || _operations.containsKey(profileId))
			{
				return false;
			}
			_transitions.put(profileId, TransitionKind.DEMATERIALIZING);
			increment(_currentTransitionClaims, _peakTransitionClaims);
			return true;
		}
	}

	private void requireTransition(long profileId, TransitionKind kind)
	{
		if (_transitions.get(profileId) != kind)
		{
			throw new IllegalStateException("Background lifecycle transition identity mismatch.");
		}
	}

	private void requireStoreTransition(long profileId)
	{
		final TransitionKind kind = _transitions.get(profileId);
		if ((kind != TransitionKind.MATERIALIZING) && (kind != TransitionKind.DEMATERIALIZING))
		{
			throw new IllegalStateException("Background store transition identity mismatch.");
		}
	}

	private synchronized void releaseTransition(long profileId, TransitionKind kind)
	{
		if (_transitions.remove(profileId, kind))
		{
			if (kind == TransitionKind.MATERIALIZING)
			{
				final var admission = _historicalAdmissions.get(profileId);
				if (admission != null) { _historicalAdmissions.remove(profileId, admission); }
			}
			_currentTransitionClaims.decrementAndGet();
		}
	}

	private void releaseStoreTransition(long profileId)
	{
		if (_transitions.get(profileId) == TransitionKind.DEMATERIALIZING)
		{
			releaseTransition(profileId, TransitionKind.DEMATERIALIZING);
		}
	}

	private int transitionClaimCount(TransitionKind kind)
	{
		return (int) _transitions.values().stream().filter(kind::equals).count();
	}

	private void closeLease(Lease lease)
	{
		if ((lease != null) && !lease.isClosed())
		{
			lease.close();
			_currentIdentityLeases.decrementAndGet();
		}
	}

	private synchronized void failStop()
	{
		_state = ServiceState.FAILED;
	}

	private static void increment(AtomicInteger current, AtomicInteger peak)
	{
		final int value = current.incrementAndGet();
		peak.accumulateAndGet(value, Math::max);
	}

	public enum ServiceState
	{
		NEW,
		RUNNING,
		STOPPING,
		STOPPED,
		FAILED
	}

	public enum DirectiveKind
	{
		FARM,
		TRAVEL,
		RECOVER,
		RETRY,
		REPLAN,
		INCONSISTENT,
		NATIVE_REQUIRED
	}

	    private OperationResult ordinaryContextGate(OperationClaim claim, PhantomBackgroundSimulationPolicy.Operation operation)
	    {
	        return ordinaryContextGate(claim, operation, false);
	    }

	    private OperationResult ordinaryContextGate(OperationClaim claim, PhantomBackgroundSimulationPolicy.Operation operation, boolean deadIdle)
    {
        final var proof = transaction(() -> _transactions.nativeContext(claim.profileId(), claim.characterObjectId()));
        if (proof.status() != PhantomBackgroundTransaction.Status.SUCCESS && proof.status() != PhantomBackgroundTransaction.Status.NATIVE_CONTEXT_REQUIRED) { return mapTransactionFailure(proof.status()); }
        if (!claim.state().equals(proof.state())) { return OperationResult.replan("native_context.state_changed"); }
        if (proof.context().phase() == PhantomNativeContext.Phase.PENDING) { return retry("native_context.pending"); }
        final var effective = operation != null ? operation : claim.state().position().committedAnchorId().equals(claim.spec().anchorId())
            && (proof.context().afterPolicy() == null || proof.context().afterPolicy().farmPosition())
            ? PhantomBackgroundSimulationPolicy.Operation.FARM : PhantomBackgroundSimulationPolicy.Operation.TRAVEL;
        final String rules = L2jPhantomBackgroundAuthority.configuredSimulationFingerprint();
        final boolean required = deadIdle ? !permitsDeadIdle(claim.state(), proof.context(), rules)
            : !proof.context().permits(effective, rules);
        final var delivery = updateNativeContextSignal(claim.profileId(), proof, required);
        if (required) { return OperationResult.replan(nativeContextReason(delivery)); }
        claim._nativeContext = proof.context();
        return null;
    }
        private PhantomBackgroundTransaction.Command travelCommand(OperationClaim claim, PhantomBackgroundTransaction.Command command, long budgetMillis, long epochMinute)
    {
        if (claim._nativeContext.afterPolicy() == null) { return command; }
        final var policy = claim._nativeContext.afterPolicy().withPosition(_authority.canFarmAt(command.position(), claim.spec()), claim._nativeContext.afterPolicy().travelPosition());
        return command.withPolicy(new PhantomBackgroundTransaction.PolicyMutation(claim._nativeContext, PhantomBackgroundSimulationPolicy.Operation.TRAVEL, policy, claim._lease,
            new PhantomBackgroundTransaction.TravelProof(_authority, _authority.topologyGeneration(), budgetMillis, epochMinute)));
    }
    private static PhantomBackgroundTransaction.Command ordinaryCommand(OperationClaim claim, PhantomBackgroundTransaction.Command command, PhantomBackgroundSimulationPolicy proposed)
    {
        if (proposed == null) { return command; }
        return command.withPolicy(new PhantomBackgroundTransaction.PolicyMutation(claim._nativeContext, PhantomBackgroundSimulationPolicy.Operation.FARM, proposed, claim._lease));
    }
	private OperationResult nativeContextGate(long profileId, PhantomBackgroundState state)
	{
		final var proof = transaction(() -> _transactions.nativeContext(profileId, state.identity().characterObjectId()));
		if ((proof.status() != PhantomBackgroundTransaction.Status.SUCCESS) && (proof.status() != PhantomBackgroundTransaction.Status.NATIVE_CONTEXT_REQUIRED)) { return mapTransactionFailure(proof.status()); }
		if (!state.equals(proof.state())) { return OperationResult.replan("native_context.state_changed"); }
		if ((state.state() == State.VERIFY_PENDING) || (proof.context().phase() == PhantomNativeContext.Phase.PENDING)) { return retry("native_context.pending"); }
		final boolean required = !proof.context().simulationEligible();
		final var delivery = updateNativeContextSignal(profileId, proof, required);
		return required ? OperationResult.replan(nativeContextReason(delivery)) : null;
	}

	private static String nativeContextReason(PhantomRelevanceSignalPort.SignalDelivery delivery)
	{
		return "native_context.required:" + (delivery == null ? "not_delivered" : delivery.name().toLowerCase(java.util.Locale.ROOT));
	}

	/** Claim only sequence/binding under a short monitor; deliver outside all native and DB monitors. */
	private PhantomRelevanceSignalPort.SignalDelivery updateNativeContextSignal(long profileId, PhantomBackgroundTransaction.NativeContextResult proof, boolean required)
	{
		// Evaluate existing native/locality facts outside service, native and DB monitors.
		final boolean requested = required && _nativeContextDemand.test(profileId);
		final boolean retiring = required && !requested;
		final long sequence;
		final long issuedAtNanos;
		final long version = proof.context().stateRowVersion();
		synchronized (this)
		{
			if (_state != ServiceState.RUNNING) { return PhantomRelevanceSignalPort.SignalDelivery.NOT_RUNNING; }
			final var previous = _nativeContextSignals.get(profileId);
			if ((previous != null) && (previous.stateRowVersion() > version)) { return PhantomRelevanceSignalPort.SignalDelivery.STALE; }
			if (!requested && ((previous == null) || !previous.requested()))
			{
				if ((previous != null) && (previous.retiring() != retiring))
				{
					_nativeContextSignals.put(profileId, new NativeContextSignal(previous.sequence(), version, false, retiring, previous.delivery(), previous.issuedAtNanos()));
				}
				return null;
			}
			if ((previous != null) && (previous.sequence() == Long.MAX_VALUE)) { return PhantomRelevanceSignalPort.SignalDelivery.SEQUENCE_EXHAUSTED; }
			issuedAtNanos = System.nanoTime();
			sequence = Math.max(Math.max(1, issuedAtNanos), previous == null ? 1 : previous.sequence() + 1);
			_nativeContextSignals.put(profileId, new NativeContextSignal(sequence, version, requested, retiring, null, issuedAtNanos));
			_currentContextSignals++;
		}
		try
		{
			final var delivery = requested
				? _signals.submit(profileId, new PhantomRelevanceSignal(NATIVE_CONTEXT_SIGNAL_SOURCE, sequence, PhantomActivityState.ACTIVE, NATIVE_CONTEXT_SIGNAL_TTL_MILLIS))
				: _signals.withdraw(profileId, NATIVE_CONTEXT_SIGNAL_SOURCE, sequence);
			_nativeContextSignals.computeIfPresent(profileId, (id, current) -> current.sequence() == sequence
				? current.delivered(requested || ((delivery != PhantomRelevanceSignalPort.SignalDelivery.ACCEPTED) && (delivery != PhantomRelevanceSignalPort.SignalDelivery.COALESCED)), retiring, delivery) : current);
			return delivery;
		}
		finally { synchronized (this) { _currentContextSignals--; } }
	}

	/** Passive delivery fact for bounded native acceptance; it is not a liveness assertion. */
	public Optional<PhantomRelevanceSignalPort.SignalDelivery> nativeContextSignalDelivery(long profileId)
	{
		final var signal = _nativeContextSignals.get(profileId);
		return signal == null ? Optional.empty() : Optional.ofNullable(signal.delivery());
	}

	/** Existing signal binding keeps retire intent after the native entry is removed; no ownership is changed. */
	public boolean nativeContextRetiring(long profileId)
	{
		final var signal = _nativeContextSignals.get(profileId);
		return (signal != null) && signal.retiring();
	}

	/** Current accepted request only; no durable/World lookup belongs to this scheduler gate. */
	public boolean currentNativeContextRequest(long profileId)
	{
		final var captured = _nativeContextSignals.get(profileId);
		return nativeContextRequestCurrent(_state, captured, _nativeContextSignals.get(profileId), System.nanoTime()) && _state == ServiceState.RUNNING;
	}

	static boolean nativeContextRequestCurrent(ServiceState state, NativeContextSignal captured, NativeContextSignal current, long nowNanos)
	{
		if (state != ServiceState.RUNNING || captured == null || captured != current || !captured.requested() || captured.retiring()
			|| captured.delivery() != PhantomRelevanceSignalPort.SignalDelivery.ACCEPTED && captured.delivery() != PhantomRelevanceSignalPort.SignalDelivery.COALESCED) { return false; }
		final long age = nowNanos - captured.issuedAtNanos();
		return age >= 0 && age < java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(NATIVE_CONTEXT_SIGNAL_TTL_MILLIS);
	}

	/** One cache page per control refresh; stale entries cannot turn this into a full population scan. */
	public synchronized List<Long> currentNativeContextRequestProfiles(int maximumExamined)
	{
		if (maximumExamined < 1 || maximumExamined > 256) { throw new IllegalArgumentException("Native context request page must be 1..256."); }
		if (_state != ServiceState.RUNNING) { _nativeContextRequestScan = null; return List.of(); }
		if (_nativeContextRequestScan == null || !_nativeContextRequestScan.hasNext()) { _nativeContextRequestScan = _nativeContextSignals.entrySet().iterator(); }
		return nativeContextRequestPage(_state, _nativeContextRequestScan, _nativeContextSignals, System.nanoTime(), maximumExamined);
	}

	static List<Long> nativeContextRequestPage(ServiceState state, java.util.Iterator<Map.Entry<Long, NativeContextSignal>> scan,
		Map<Long, NativeContextSignal> current, long nowNanos, int maximumExamined)
	{
		if (maximumExamined < 1 || maximumExamined > 256) { throw new IllegalArgumentException("Native context request page must be 1..256."); }
		if (state != ServiceState.RUNNING) { return List.of(); }
		final var result = new java.util.ArrayList<Long>();
		for (int examined = 0; examined < maximumExamined && scan.hasNext(); examined++)
		{
			final var entry = scan.next();
			if (nativeContextRequestCurrent(state, entry.getValue(), current.get(entry.getKey()), nowNanos)) { result.add(entry.getKey()); }
		}
		return List.copyOf(result);
	}

	/** Composition seam: Background signals previously conferred no independent local demand. */
	public static boolean nativeContextMaterializationDemand(boolean calendarOnline, boolean currentRequest)
	{
		return calendarOnline && currentRequest;
	}

	record NativeContextSignal(long sequence, long stateRowVersion, boolean requested, boolean retiring, PhantomRelevanceSignalPort.SignalDelivery delivery, long issuedAtNanos)
	{
		NativeContextSignal delivered(boolean nextRequested, boolean nextRetiring, PhantomRelevanceSignalPort.SignalDelivery nextDelivery)
		{
			return new NativeContextSignal(sequence, stateRowVersion, nextRequested, nextRetiring, nextDelivery, issuedAtNanos);
		}
	}

	public enum OperationStatus
	{
		SUCCESS,
		IDEMPOTENT,
		RETRY,
		REPLAN,
		INCONSISTENT,
		FAIL_GOAL
	}

	private record HistoricalAdmission(int characterObjectId, String requestId, long rowVersion, String payloadDigest, PhantomProfileComponent goal) { }

	private enum TransitionKind
	{
		MATERIALIZING,
		DEMATERIALIZING,
		NATIVE_STAT_REFRESH
	}

	public record Directive(DirectiveKind kind, String reason, String anchorId)
	{
		public Directive
		{
			Objects.requireNonNull(kind, "kind");
			reason = Objects.requireNonNullElse(reason, "");
			anchorId = Objects.requireNonNullElse(anchorId, "");
		}
	}

	public record OperationResult(OperationStatus status, String reason, int encounters, long elapsedMillis, boolean dead)
	{
		public OperationResult
		{
			Objects.requireNonNull(status, "status");
			reason = Objects.requireNonNullElse(reason, "");
		}

		public static OperationResult success(String reason)
		{
			return new OperationResult(OperationStatus.SUCCESS, reason, 0, 0, false);
		}

		public static OperationResult idempotent(String reason)
		{
			return new OperationResult(OperationStatus.IDEMPOTENT, reason, 0, 0, false);
		}

		public static OperationResult retry(String reason)
		{
			return new OperationResult(OperationStatus.RETRY, reason, 0, 0, false);
		}

		public static OperationResult replan(String reason)
		{
			return new OperationResult(OperationStatus.REPLAN, reason, 0, 0, false);
		}

		public static OperationResult inconsistent(String reason)
		{
			return new OperationResult(OperationStatus.INCONSISTENT, reason, 0, 0, false);
		}

		public static OperationResult failGoal(String reason)
		{
			return new OperationResult(OperationStatus.FAIL_GOAL, reason, 0, 0, false);
		}

		public boolean successful()
		{
			return (status == OperationStatus.SUCCESS) || (status == OperationStatus.IDEMPOTENT);
		}

		private OperationResult withModel(int nextEncounters, long nextElapsedMillis, boolean nextDead)
		{
			return new OperationResult(status, reason, nextEncounters, nextElapsedMillis, nextDead);
		}
	}

	public record Snapshot(ServiceState state, int currentOperations, int peakOperations, int currentIdentityLeases, int peakIdentityLeases, int currentTransactions, int peakTransactions, int currentTransitionClaims, int peakTransitionClaims, long completedOperations, long idempotentOperations, long retryOperations, long failedOperations, int retainedIdentityLeases, Map<String, Long> virtualFarmOutcomes)
	{
	}

	public record QuiescenceSnapshot(int operations, int identityLeases, int transactions, int retainedIdentityLeases, int materializingTransitionClaims)
	{
		public boolean ready()
		{
			return (operations == 0) && (identityLeases == 0) && (transactions == 0) && (retainedIdentityLeases == 0) && (materializingTransitionClaims == 0);
		}
	}

	private static final class OperationClaim implements AutoCloseable
	{
		private final PhantomBackgroundService _owner;
		private final long _profileId;
		private final int _characterObjectId;
		private final Lease _lease;
        private PhantomNativeContext _nativeContext;
		private final PhantomBackgroundState _state;
		private final PhantomBackgroundGoalSpec _spec;
		private final OperationResult _failure;
		private boolean _identityRetained;
		private boolean _closed;

		private OperationClaim(PhantomBackgroundService owner, long profileId, int characterObjectId, Lease lease, PhantomBackgroundState state, PhantomBackgroundGoalSpec spec, OperationResult failure)
		{
			_owner = owner;
			_profileId = profileId;
			_characterObjectId = characterObjectId;
			_lease = lease;
			_state = state;
			_spec = spec;
			_failure = failure;
		}

		private static OperationClaim acquired(PhantomBackgroundService owner, long profileId, int characterObjectId, Lease lease, PhantomBackgroundState state, PhantomBackgroundGoalSpec spec)
		{
			return new OperationClaim(owner, profileId, characterObjectId, lease, state, spec, null);
		}

		private static OperationClaim failed(OperationResult failure)
		{
			return new OperationClaim(null, 0, 0, null, null, null, failure);
		}

		private boolean acquired()
		{
			return _owner != null;
		}

		private OperationResult failure()
		{
			return _failure;
		}

		private long profileId()
		{
			return _profileId;
		}

		private int characterObjectId()
		{
			return _characterObjectId;
		}

		private PhantomBackgroundState state()
		{
			return _state;
		}

		private PhantomBackgroundGoalSpec spec()
		{
			return _spec;
		}

		private void retainIdentity()
		{
			if (!_identityRetained)
			{
				_identityRetained = true;
				_owner._retainedIdentityLeases.put(_characterObjectId, _lease);
			}
		}

		@Override
		public void close()
		{
			if (_closed || (_owner == null))
			{
				return;
			}
			_closed = true;
			if (!_identityRetained)
			{
				_owner.closeLease(_lease);
			}
			_owner._operations.remove(_profileId);
			_owner._currentOperations.decrementAndGet();
		}
	}
}
