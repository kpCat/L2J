/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.background;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.config.custom.AutoPlayConfig;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.actions.PhantomEngagementController;
import org.l2jmobius.gameserver.phantoms.actions.PhantomEngagementPlanner;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeShotControl;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.PveRecoveryAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager.TargetDirective;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.ActionLease;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager.PhantomPolicy;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager.TickLease;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager.TickAdmission;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager.TickStatus;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;

/** Runs the existing AutoPlay and AutoUse pools only while an ordinary visible goal owns the materialized Player. */
public final class PhantomVisibleAutoPlay implements PhantomMaterializationLifecyclePort
{
	private java.util.function.LongUnaryOperator _assemblyDeadline = _ -> 0;

	/** Bind the existing Party owner's finite pre-party wait; no Party authority is created here. */
	public void bindAssemblyWait(java.util.function.LongUnaryOperator assemblyDeadline)
	{
		_assemblyDeadline = Objects.requireNonNull(assemblyDeadline);
	}
	private static final Logger LOGGER = Logger.getLogger(PhantomVisibleAutoPlay.class.getName());
	private static final long RECOVERY_DELAY_NANOS = 30_000_000_000L;
	private static final long STALL_DELAY_NANOS = 90_000_000_000L;
	private static final long RESOURCE_RECOVERY_NANOS = 45_000_000_000L;
	private static final long TACTICAL_SIT_NANOS = 3_000_000_000L;
	private static final long TACTICAL_REST_RETRY_NANOS = 20_000_000_000L;
	private static final int RECOVERY_TARGET_PROBES = 16;
	private final PhantomMaterializationService _materialization;
	private final L2jCombatBackend _recoveryBackend;
	private final Supplier<PhantomDecisionEngine> _decision;
	private final LongPredicate _permitsOrdinary;
	private final LongPredicate _permitsNewRoots;
	private final LongPredicate _permitsHistoricalIdleRest;
	private final java.util.function.BiPredicate<Player, Creature> _targetScope;
	private final SoloOffense _soloOffense;

	/** Optional TEST131 policy over stock-ready candidates in the current visible Solo lifetime. */
	public interface SoloOffense
	{
		boolean archived();
		boolean active(long profileId, Player player);
		boolean permitsSkill(long profileId, Skill skill);
		AutoPlayTaskManager.ScopedOffenseChoice choose(long profileId, long epoch, long goalId, long goalRevision, Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			java.util.List<Skill> ready, Skill baseline, java.util.function.BooleanSupplier current,
			java.util.function.BooleanSupplier lifetime, org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockSoloSelection archived);
	}
	private final Map<Long, Session> _sessions = new ConcurrentHashMap<>();
	private final LongSupplier _clock;
	private volatile PhantomNavigationService _navigation;
	public void bindNavigation(PhantomNavigationService navigation) { _navigation = Objects.requireNonNull(navigation); }
	private final Object[] _sessionOwners = java.util.stream.IntStream.range(0, 64).mapToObj(_ -> new Object()).toArray();

	public PhantomVisibleAutoPlay(PhantomMaterializationService materialization, Supplier<PhantomDecisionEngine> decision, LongPredicate permitsOrdinary)
	{
		this(materialization, decision, permitsOrdinary, System::nanoTime);
	}

	public PhantomVisibleAutoPlay(PhantomMaterializationService materialization, Supplier<PhantomDecisionEngine> decision, LongPredicate permitsOrdinary, LongSupplier clock)
	{
		this(materialization, decision, permitsOrdinary, _ -> true, clock);
	}

	public PhantomVisibleAutoPlay(PhantomMaterializationService materialization, Supplier<PhantomDecisionEngine> decision, LongPredicate permitsOrdinary, LongPredicate permitsNewRoots, LongSupplier clock)
	{
		this(materialization, decision, permitsOrdinary, permitsNewRoots, clock, (actor, target) -> true);
	}

	public PhantomVisibleAutoPlay(PhantomMaterializationService materialization, Supplier<PhantomDecisionEngine> decision, LongPredicate permitsOrdinary, LongPredicate permitsNewRoots,
		LongSupplier clock, java.util.function.BiPredicate<Player, Creature> targetScope)
	{
		this(materialization, decision, permitsOrdinary, permitsNewRoots, clock, targetScope, null);
	}

	public PhantomVisibleAutoPlay(PhantomMaterializationService materialization, Supplier<PhantomDecisionEngine> decision, LongPredicate permitsOrdinary, LongPredicate permitsNewRoots,
		LongSupplier clock, java.util.function.BiPredicate<Player, Creature> targetScope, SoloOffense soloOffense)
	{
		this(materialization, decision, permitsOrdinary, permitsNewRoots, permitsNewRoots, clock, targetScope, soloOffense);
	}

	public PhantomVisibleAutoPlay(PhantomMaterializationService materialization, Supplier<PhantomDecisionEngine> decision, LongPredicate permitsOrdinary, LongPredicate permitsNewRoots,
		LongPredicate permitsHistoricalIdleRest, LongSupplier clock, java.util.function.BiPredicate<Player, Creature> targetScope, SoloOffense soloOffense)
	{
		_materialization = Objects.requireNonNull(materialization, "materialization");
		// This native retreat path needs no knowledge/catalog query and shares the existing actor lease.
		_recoveryBackend = new L2jCombatBackend(_materialization, () -> null);
		_decision = Objects.requireNonNull(decision, "decision");
		_permitsOrdinary = Objects.requireNonNull(permitsOrdinary, "permitsOrdinary");
		_permitsNewRoots = Objects.requireNonNull(permitsNewRoots, "permitsNewRoots");
		_permitsHistoricalIdleRest = Objects.requireNonNull(permitsHistoricalIdleRest, "permitsHistoricalIdleRest");
		_clock = Objects.requireNonNull(clock);
		_targetScope = Objects.requireNonNull(targetScope);
		_soloOffense = soloOffense;
	}

	/** Let a canonical low-HP idle recover before current-resource farm admission, without creating a farm session. */
	void prepareHistoricalIdleRest(long profileId, PhantomGoal goal, int objectId, long epoch, java.util.function.BooleanSupplier claimCurrent)
	{
		if (!PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, goal) || !_permitsHistoricalIdleRest.test(profileId)
			|| !current(profileId, goal, PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE)) { return; }
		final var snapshot = _materialization.find(profileId).orElse(null);
		if (snapshot == null || snapshot.state() != State.ACTIVE || !snapshot.worldPresent() || snapshot.characterObjectId() != objectId || snapshot.materializedAtNanos() != epoch) { return; }
		try (var action = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (action == null) { return; }
			final Player player = action.player();
			// Claim reads may wait on SQL; sample native work only after they have returned.
			if (!claimCurrent.getAsBoolean() || !_permitsHistoricalIdleRest.test(profileId) || !current(profileId, goal, PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE)) { return; }
			final var session = _sessions.get(profileId);
			if (player.getObjectId() != objectId || !player.hasHeadlessOutboundSession() || !player.isOnline() || player.isAlikeDead() || player.isSitting()
				|| session != null && session._current.get() || nativeProgress(player, epoch) == null) { return; }
			final boolean quiet = !nativeBusy(player) && !player.isInCombat() && !player.isMoving() && !player.isTeleporting() && !player.isInParty()
				&& !player.isInStoreMode() && !player.hasPendingOwnedStore() && !player.isProcessingTransaction()
				&& !org.l2jmobius.gameserver.managers.RecipeManager.getInstance().isMakingItem(player) && player.canMakeSocialAction();
			if (!PhantomCombatPolicy.pveIdleRestRequired(true, quiet, org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl.threat(player) != null, player.getCurrentHp(), player.getMaxHp())) { return; }
			player.sitDown();
		}
	}

	public boolean start(long profileId, PhantomGoal goal)
	{
		final long assemblyDeadline = _assemblyDeadline.applyAsLong(profileId);
		if (assemblyDeadline > System.currentTimeMillis())
		{
			yieldAfterCurrentTarget(profileId, assemblyDeadline);
			return false;
		}
		final PhantomBackgroundGoalSpec spec;
		try
		{
			spec = PhantomBackgroundGoalSpec.parse(goal);
		}
		catch (IllegalArgumentException exception)
		{
			return false;
		}
		final var snapshot = _materialization.find(profileId).orElse(null);
		if ((snapshot == null) || (snapshot.state() != State.ACTIVE) || !snapshot.worldPresent())
		{
			return false;
		}
		final ActionLease action = _materialization.tryAcquireAction(profileId).orElse(null);
		if (action == null)
		{
			return false;
		}
		try (action)
		{
			final Player player = action.player();
			if (!player.hasHeadlessOutboundSession() || !player.isOnline() || player.isDead() || player.hasPendingOwnedStore() || (player.getObjectId() != snapshot.characterObjectId()) || !current(profileId, goal))
			{
				return false;
			}
			final Session previous = _sessions.get(profileId);
			if (healthy(profileId, goal, previous, player))
			{
				synchronized (owner(profileId))
				{
					if ((_sessions.get(profileId) == previous) && previous._current.get()) { return true; }
				}
			}
			if (!_permitsNewRoots.test(profileId)) { return false; }
			final AtomicBoolean commandGate = previous != null && previous.player() == player && previous._epoch == snapshot.materializedAtNanos() ? previous._commandGate : new AtomicBoolean();
			if (!commandGate.compareAndSet(false, true)) { return false; }
			try
			{
			if (previous != null && previous.player() == player && previous._epoch == snapshot.materializedAtNanos())
			{
				if (previous._engagement != null) { previous._engagement.stopMovement(player, previous._epoch); }
				stopResourceRetreat(previous, player);
			}
			configure(player);
			final PhantomPolicy policy = new Policy(player, profileId, goal.goalId(), goal.revision(), spec.npcId(), action.executionStamp());
			final Session session = new Session(player, goal.goalId(), goal.revision(), policy, snapshot.materializedAtNanos(), _clock.getAsLong(), previous, commandGate, _navigation, () -> current(profileId, goal) && _permitsNewRoots.test(profileId));
			final Session replaced;
			synchronized (owner(profileId))
			{
				if (!_permitsNewRoots.test(profileId)) { return false; }
				replaced = _sessions.put(profileId, session);
				if (replaced != null) { replaced._current.set(false); }
			}
			try
			{
				stopRegistrations(replaced);
				session._shots.activate(org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.magicShots(player));
				if (session._engagement != null)
				{
					session._engagement.advance(profileId, player, goal, spec.npcId(), policy::targetSelectionLoad, _clock.getAsLong());
				}
				if (!AutoPlayTaskManager.getInstance().startPhantomAutoPlay(player, policy, session._current) || !AutoUseTaskManager.getInstance().startPhantomAutoUse(player, policy, session._current) || !healthy(profileId, goal, session, player))
				{
					stop(profileId, session);
					return false;
				}
			}
			catch (RuntimeException | Error exception)
			{
				try { stop(profileId, session); }
				catch (RuntimeException | Error secondary) { if (secondary != exception) { exception.addSuppressed(secondary); } }
				throw exception;
			}
			synchronized (owner(profileId))
			{
				return (_sessions.get(profileId) == session) && session._current.get();
			}
			}
			finally { commandGate.set(false); }
		}
	}

	public void stop(long profileId)
	{
		final Session session;
		synchronized (owner(profileId))
		{
			// Replan stops registrations, but the same live epoch still owes its original useful progress.
			session = _sessions.get(profileId);
			if (session != null) { session._current.set(false); }
		}
		stopRegistrations(session);
	}

	/** A selected life need finishes the captured target, then blocks new native pulls. */
	public boolean yieldAfterCurrentTarget(long profileId, long deadlineEpochMillis)
	{ return yieldAfterCurrentTarget(profileId, deadlineEpochMillis, false); }

	/** REQUEST finishes its captured target while time permits, then yields at a native attack/cast boundary. */
	public boolean prepareExecutionYield(long profileId, long deadlineEpochMillis)
	{ return yieldAfterCurrentTarget(profileId, deadlineEpochMillis, true); }

	/** Release only the yield requested by the abandoned preparation turn. */
	public boolean releasePreparationYield(long profileId, long deadlineEpochMillis)
	{
		final Session session;
		synchronized (owner(profileId)) { session = _sessions.get(profileId); }
		if (session == null || session._yieldDeadlineEpochMillis != deadlineEpochMillis) { return true; }
		if (!session._commandGate.compareAndSet(false, true)) { return false; }
		try
		{
			if (session._current.get() && session._yieldDeadlineEpochMillis == deadlineEpochMillis)
			{
				session._yieldRequested = false;
				session._yieldTarget = null;
				session._yieldNativeTarget = null;
			}
			return true;
		}
		finally { session._commandGate.set(false); }
	}

	private boolean yieldAfterCurrentTarget(long profileId, long deadlineEpochMillis, boolean executionYield)
	{
		if (!executionYield && deadlineEpochMillis <= System.currentTimeMillis()) { return false; }
		final Session session;
		synchronized (owner(profileId)) { session = _sessions.get(profileId); }
		if (session == null || !session._current.get()) { return true; }
		if (!session._commandGate.compareAndSet(false, true)) { return false; }
		try
		{
			final Player player = session.player();
			if (!session._yieldRequested || session._yieldDeadlineEpochMillis != deadlineEpochMillis)
			{
				try (var observation = _materialization.tryAcquireObservation(profileId).orElse(null))
				{
					if (observation == null || observation.player() != player) { return false; }
					final var target = player.getTarget();
					session._yieldTarget = target instanceof Creature creature && selectableTarget(player, creature, ((Policy) session._policy)._npcId) ? creature : null;
					session._yieldNativeTarget = session._yieldTarget instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster
						? monster.getNativeEvidenceTarget() : null;
					session._tacticalTurn = null;
					session._yieldDeadlineEpochMillis = deadlineEpochMillis;
					session._yieldRequested = true;
				}
			}
			try (var lease = ((Policy) session._policy).acquireOwned(player, true))
			{
				if (lease == null) { return false; }
				final boolean finishingTarget = _soloOffense == null ? capturedYieldTarget(session) != null
					: session._yieldTarget != null && !session._yieldTarget.isAlikeDead();
				if (System.currentTimeMillis() < deadlineEpochMillis && (org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl.threat(player) != null
					|| finishingTarget)) { return false; }
				if (player.isAttackingNow() || player.isCastingNow() || player.isCastingSimultaneouslyNow()
					|| _soloOffense == null && player.getQueuedSkill() != null) { return false; }
				if (session._loot.tick(player, _clock.getAsLong())) { return false; }
				if (session._engagement != null) { session._engagement.stopMovement(player, session._epoch); }
				stopResourceRetreat(session, player);
				if (_soloOffense == null && player.hasAI() && player.getAI().getIntention() == Intention.ATTACK
					&& player.getAI().getAttackTarget() instanceof org.l2jmobius.gameserver.model.actor.instance.Monster attack
					&& !attack.isRaid() && attack.getInstanceId() == player.getInstanceId())
				{
					// Retire the retained intention while this completion lease still owns FARM.
					player.getAI().setIntention(Intention.IDLE);
				}
				stop(profileId, session);
				return true;
			}
		}
		finally { session._commandGate.set(false); }
	}

	public static boolean capturedYieldActive(PlayerNativeEvidence.Target captured, PlayerNativeEvidence.Target current, long now, long deadline)
	{
		return captured != null && now < deadline && captured.equals(current);
	}

	private static Creature capturedYieldTarget(Session session)
	{
		return session._yieldTarget instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster && !monster.isAlikeDead()
			&& capturedYieldActive(session._yieldNativeTarget, monster.getNativeEvidenceTarget(), System.currentTimeMillis(), session._yieldDeadlineEpochMillis)
			? monster : null;
	}

	private void forget(long profileId)
	{
		final Session session;
		synchronized (owner(profileId))
		{
			session = _sessions.remove(profileId);
			if (session != null) { session._current.set(false); }
		}
		stopRegistrations(session);
	}

	private void stop(long profileId, Session expected)
	{
		synchronized (owner(profileId))
		{
			expected._current.set(false);
		}
		stopRegistrations(expected);
	}

	private void stopRegistrations(Session session)
	{
		if (session == null) { return; }
		if (session._engagement != null) { session._engagement.revoke(); }
		if ((session._engagement != null || session._resourceRetreatDestination != null) && session._commandGate.compareAndSet(false, true))
		{
			try (var action = _materialization.tryAcquireCompletionAction(session._profileId).orElse(null))
			{
				if (action != null && action.player() == session.player())
				{
					if (session._engagement != null) { session._engagement.stopMovement(action.player(), session._epoch); }
					stopResourceRetreat(session, action.player());
				}
			}
			finally { session._commandGate.set(false); }
		}
		try { AutoUseTaskManager.getInstance().stopPhantomAutoUse(session.player(), session._policy); }
		finally
		{
			try { AutoPlayTaskManager.getInstance().stopPhantomAutoPlay(session.player(), session._policy); }
			finally { session._shots.close(); }
		}
	}

	private Object owner(long profileId)
	{
		return _sessionOwners[(int) (profileId & 63)];
	}

	private boolean healthy(long profileId, PhantomGoal goal, Session session, Player player)
	{
		return (session != null) && session._current.get() && (_sessions.get(profileId) == session) && (session.player() == player) && (session.goalId() == goal.goalId()) && (session.revision() == goal.revision()) && player.isAutoPlaying() && player.hasHeadlessOutboundSession() && player.isOnline() && !player.isDead() && !player.hasPendingOwnedStore() && current(profileId, goal)
			&& AutoPlayTaskManager.getInstance().hasPhantomRegistration(player, session._policy) && AutoUseTaskManager.getInstance().hasPhantomRegistration(player, session._policy);
	}

	public boolean running(long profileId, PhantomGoal goal)
	{
		final Session session = _sessions.get(profileId);
		if (session == null) { return false; }
		try (var action = _materialization.tryAcquireObservation(profileId).orElse(null))
		{
			return (action != null) && healthy(profileId, goal, session, action.player()) && (_sessions.get(profileId) == session) && session._current.get();
		}
	}

	/** Target availability and flags cannot erase independently witnessed useful farm debt. */
	public boolean noTargetExpired(long profileId, PhantomGoal goal)
	{
		// Retirement waits for earned native completion; it must not launch another repair or local replan.
		if (!_permitsNewRoots.test(profileId)) { return false; }
		final Session session = _sessions.get(profileId);
		if ((session == null) || (session.goalId() != goal.goalId()) || (session.revision() != goal.revision()))
		{
			return false;
		}
		if (!session._commandGate.compareAndSet(false, true)) { return false; }
		try
		{
		try (var action = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if ((action == null) || !healthy(profileId, goal, session, action.player())) { return false; }
			final Player player = action.player();
			final int npcId = PhantomBackgroundGoalSpec.parse(goal).npcId();
			final boolean inFlight = player.isCastingNow() || player.isAttackingNow();
			final var progress = nativeProgress(player, session._epoch);
			synchronized (session)
			{
				if (!session._current.get() || (_sessions.get(profileId) != session)) { return false; }
				// Earned progress belongs to this lifetime even when the next root must pause for native rest.
				observeProgress(session, progress, _clock.getAsLong());
			}
			if (!session._loot.pending(player, _clock.getAsLong()) && resourcePause(session, player))
			{
				final boolean resourceExpired;
				synchronized (session) { resourceExpired = session._resourceExpired || stalled(session, _clock.getAsLong()); }
				return stopExpiredCombat(session, player, resourceExpired);
			}
			if (session._engagement != null)
			{
				final var outcome = session._engagement.advance(profileId, player, goal, npcId, session._policy::targetSelectionLoad, _clock.getAsLong());
				if (outcome == PhantomEngagementController.Outcome.EXHAUSTED) { return stopExpiredCombat(session, player, true); }
			}
			if (session._readinessSince != 0 && _clock.getAsLong() - session._readinessSince >= RESOURCE_RECOVERY_NANOS
				&& !session._loot.pending(player, _clock.getAsLong()))
			{ return stopExpiredCombat(session, player, true); }
			final boolean checkDue, expiredBeforeCheck;
			synchronized (session)
			{
				if (!session._current.get() || (_sessions.get(profileId) != session)) { return false; }
				final long now = _clock.getAsLong();
				checkDue = now >= session.nextTargetCheck;
				expiredBeforeCheck = !checkDue && stalled(session, now);
				if (checkDue) { session.nextTargetCheck = now + 1_000_000_000L; }
			}
			if (!checkDue) { return stopExpiredCombat(session, player, expiredBeforeCheck); }
			final boolean repair;
			final boolean expired;
			final boolean reportStall;
			final String reason;
			synchronized (session)
			{
				if (!session._current.get() || (_sessions.get(profileId) != session)) { return false; }
				final long now = _clock.getAsLong();
				final var selected = player.getTarget();
				final boolean offensive = (player.isMoving() || player.isAttackingNow() || player.isCastingNow()) && (selected instanceof Creature creature)
					&& selectableTarget(player, creature, npcId) && _targetScope.test(player, creature);
				final boolean target = offensive || World.getInstance().getVisibleObjectsInRange(player, Creature.class, player.getAutoPlaySettings().isShortRange() ? AutoPlayConfig.AUTO_PLAY_SHORT_RANGE : AutoPlayConfig.AUTO_PLAY_LONG_RANGE)
					.stream().anyMatch(creature -> selectableTarget(player, creature, npcId) && _targetScope.test(player, creature));
				if (target) { session.noTargetSince = -1; }
				else if (session.noTargetSince < 0) { session.noTargetSince = now; }
				// A depleted local target set needs time for the existing alternate-goal route
				// before useful debt expires. This requests replan without renewing earned progress.
				expired = stalled(session, now) || (!target && !inFlight && (session.noTargetSince >= 0) && org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.pveNoTargetExpired(session._rewardedFarm, now - session.noTargetSince, RECOVERY_DELAY_NANOS, STALL_DELAY_NANOS));
				repair = !expired && !inFlight && (session._engagement == null || !session._engagement.holdsMovement()) && !session._repairAttempted && (((now - session._usefulSince) >= RECOVERY_DELAY_NANOS) || ((session.noTargetSince >= 0) && ((now - session.noTargetSince) >= RECOVERY_DELAY_NANOS)));
				if (repair) { session._repairAttempted = true; }
				reportStall = expired && !session._stallReported;
				if (reportStall) { session._stallReported = true; }
				reason = target ? "NO_USEFUL_NATIVE_FARM_PROGRESS" : "NO_SELECTABLE_NATIVE_FARM_TARGET";
			}
			if (repair && healthy(profileId, goal, session, player))
			{
				// One native repair, outside the Session monitor, never a registration restart or debt reset.
				player.abortAttack(); player.abortCast(); player.stopMove(null);
				player.getAI().setIntention(Intention.IDLE);
				if (!(player.getTarget() instanceof Creature selected) || !selectableTarget(player, selected, npcId) || !_targetScope.test(player, selected)) { player.setTarget(null); }
				LOGGER.info("Phantom visible farm repair profile=" + profileId + " object=" + player.getObjectId() + " epoch=" + session._epoch + " reason=" + reason);
			}
			if (reportStall)
			{
				final String rejected = "NO_SELECTABLE_NATIVE_FARM_TARGET".equals(reason) ? targetRejectionSummary(player, npcId) : "";
				LOGGER.warning("Phantom visible farm stalled profile=" + profileId + " object=" + player.getObjectId()
					+ " epoch=" + session._epoch + " goal=" + goal.revision() + " npc=" + npcId + " reason=" + reason + rejected);
			}
			return stopExpiredCombat(session, player, expired);
		}
		}
		finally { session._commandGate.set(false); }
	}

	/** Existing caller action lease owns this expiration; ordinary pauses do not stop native work. */
	private boolean stopExpiredCombat(Session session, Player player, boolean expired)
	{
		if (!expired || org.l2jmobius.gameserver.managers.RecipeManager.getInstance().isMakingItem(player)) { return false; }
		final var nativeOwner = player.getNativeWorkOwner();
		if (!session._current.get() || _sessions.get(session._profileId) != session || session.player() != player || nativeOwner == null || !nativeOwner.isCurrent() || nativeOwner.epoch() != session._epoch) { return false; }
		if (nativeBusy(player)) { pauseOffensiveRoots(session, player); return false; }
		// A captured stock Sweep may finish before the existing replan quiet-boundary proceeds.
		if (player.getTarget() instanceof Creature corpse && corpse.isAlikeDead()) { return true; }
		if (session._engagement != null) { session._engagement.revoke(); }
		player.abortAttack(); player.abortCast(); player.setQueuedSkill(null, false, false);
		if (player.hasAI()) { player.getAI().setIntention(Intention.IDLE); }
		player.stopMove(null);
		return true;
	}

	/** Exact session policy uses stock sit/stand and existing regeneration; useful farm debt is never renewed by rest. */
	private boolean resourcePause(Session session, Player player)
	{
		final long now = _clock.getAsLong();
		double cost = Double.POSITIVE_INFINITY;
		for (Integer skillId : player.getAutoUseSettings().getAutoSkills())
		{
			final Skill skill = player.getKnownSkill(skillId);
			if (skill == null || !skill.hasNegativeEffect() || !skill.isActive() || skill.isPassive() || skill.isToggle()) { continue; }
			if (skill.getItemConsumeCount() > 0 && player.getInventory().getInventoryItemCount(skill.getItemConsumeId(), -1) < skill.getItemConsumeCount()) { continue; }
			if (player.getCharges() < skill.getChargeConsumeCount()) { continue; }
			final double nativeCost = Math.max(skill.getMpInitialConsume() + skill.getMpConsume(), player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill));
			if (nativeCost > 0) { cost = Math.min(cost, nativeCost); }
		}
		if (!Double.isFinite(cost)) { cost = 0; }
		final double mp = player.getCurrentMp();
		final double maximumMp = player.getMaxMp();
		final boolean sitting = player.isSitting();
		final Creature threat = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl.threat(player);
		if (session._tacticalWalkUntil != 0)
		{
			if (now < session._tacticalWalkUntil && ownsResourceRetreat(session, player)
				&& !session._yieldRequested && player.recentPlayerAttackers(1).isEmpty()) { return true; }
			session._tacticalWalkUntil = 0;
		}
		final var tacticalRest = session._tacticalRest;
		if (tacticalRest != null)
		{
			if (sitting && !session._yieldRequested && threat == null && now < tacticalRest.until()
				&& player.getTarget() instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster
				&& !monster.isAlikeDead()
				&& tacticalRest.target().equals(monster.getNativeEvidenceTarget())
				&& org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.quietForRest(player, monster))
			{
				return true;
			}
			session._tacticalRest = null;
		}
		session._preparation = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.pvePreparation(player);
		session._preparationThreat = threat != null;
		final Creature selected = player.getTarget() instanceof Creature creature ? creature : null;
		final boolean viable = !PhantomCombatPolicy.pveResourceTargetRequiresViability(selected != null, selected != null && selected.isMonster(), selected != null && !selected.isAlikeDead()) || PhantomEngagementPlanner.viable(player, selected);
		final boolean busy = nativeBusy(player);
		final PveRecoveryAction recovery;
		final boolean due;
		synchronized (session)
		{
			if (!session._current.get() || _sessions.get(session._profileId) != session) { return true; }
			session._resourceCost = cost;
			final double reserve = PhantomCombatPolicy.pveRecoveryMpCost(cost, maximumMp, session._recovering);
			final boolean ready = PhantomCombatPolicy.pveResourcesReady(player.getCurrentHp(), player.getMaxHp(), mp, reserve, session._recovering);
			if (session._resourceSince == 0 && !ready)
			{
				session._resourceBudgetNanos = PhantomCombatPolicy.pveRecoveryBudgetNanos(
					Math.max(0, player.getMaxHp() * PhantomCombatPolicy.PVE_RECOVERY_HP_PERCENT / 100d - player.getCurrentHp()), org.l2jmobius.gameserver.model.stats.Formulas.calcHpRegen(player) / 3d,
					Math.max(0, PhantomCombatPolicy.pveRecoveryMpCost(cost, maximumMp, true) - mp), org.l2jmobius.gameserver.model.stats.Formulas.calcMpRegen(player) / 3d,
					RESOURCE_RECOVERY_NANOS, STALL_DELAY_NANOS);
			}
			final boolean expired = cost > maximumMp || session._resourceSince != 0 && now - session._resourceSince >= session._resourceBudgetNanos
				|| session._resourceRetreatAttempts >= 6 && !ownsResourceRetreat(session, player);
			recovery = PhantomCombatPolicy.pveRecoveryAction(ready, viable, threat != null, busy, expired);
			if (recovery == PveRecoveryAction.ALLOW)
			{
				session._recovering = false; session._resourceExpired = false; session._resourceSince = 0;
				session._resourceRetreatAttempts = 0; session._resourceReason = "resource.affordable";
			}
			else
			{
				if (session._resourceSince == 0) { session._resourceSince = now; }
				session._recovering = true; session._resourceExpired = expired || recovery == PveRecoveryAction.EXPIRED;
				session._resourceReason = "resource." + recovery.name().toLowerCase(java.util.Locale.ROOT);
			}
			due = now >= session._resourceCheckDue;
			if (due) { session._resourceCheckDue = now + 500_000_000L; }
		}
		if (recovery == PveRecoveryAction.ALLOW)
		{
			if (sitting) { player.standUp(); return true; }
			return false;
		}
		if (PhantomCombatPolicy.pveEarnedContinuation(session._loot.pending(player, now), threat != null, busy)
			&& (session._loot.tick(player, now) || nativeBusy(player))) { return true; }
		pauseOffensiveRoots(session, player);
		if (recovery == PveRecoveryAction.WAIT_NATIVE) { return true; }
		if (recovery == PveRecoveryAction.REST)
		{
			if (due && !sitting) { player.stopMove(null); player.sitDown(); }
		}
		else if (recovery == PveRecoveryAction.RETREAT && due)
		{
			if (sitting) { player.standUp(); }
			if (!ownsResourceRetreat(session, player))
			{
				try (var actor = _recoveryBackend.tryAcquireActor(session._profileId))
				{
					final var outcome = actor == null ? ActionOutcome.REJECTED : actor.retreatFrom(threat.getObjectId());
					if (outcome == ActionOutcome.ISSUED)
					{
						session._resourceRetreatAttempts++;
						session._resourceRetreatDestination = new Location(player.getXdestination(), player.getYdestination(), player.getZdestination());
					}
					session._resourceReason = "resource.native_retreat." + outcome.name().toLowerCase(java.util.Locale.ROOT);
				}
			}
		}
		return true;
	}

	private static boolean nativeBusy(Player player)
	{
		return player.isAttackingNow() || player.isCastingNow() || player.isCastingSimultaneouslyNow() || player.getQueuedSkill() != null;
	}

	private static boolean ownsResourceRetreat(Session session, Player player)
	{
		final var point = session._resourceRetreatDestination;
		return point != null && player.isMoving() && player.hasAI() && player.getAI().getIntention() == Intention.MOVE_TO
			&& player.getXdestination() == point.getX() && player.getYdestination() == point.getY() && player.getZdestination() == point.getZ();
	}

	private static void pauseOffensiveRoots(Session session, Player player)
	{
		// Retire the next AI attack without canceling an accepted cast/queued action or the owned escape.
		if (player.hasAI() && !player.isCastingNow() && !player.isCastingSimultaneouslyNow() && player.getQueuedSkill() == null
			&& !ownsResourceRetreat(session, player) && player.getAI().getIntention() != Intention.IDLE)
		{ player.getAI().setIntention(Intention.IDLE); }
	}

	private static void stopResourceRetreat(Session session, Player player)
	{
		final var nativeOwner = player.getNativeWorkOwner();
		if (player != session.player() || nativeOwner == null || !nativeOwner.isCurrent() || nativeOwner.epoch() != session._epoch) { return; }
		if (ownsResourceRetreat(session, player))
		{
			player.stopMove(null);
			if (player.hasAI() && player.getAI().getIntention() == Intention.MOVE_TO) { player.getAI().setIntention(Intention.IDLE); }
		}
		session._resourceRetreatDestination = null;
	}

	private static PlayerNativeEvidence.Snapshot nativeProgress(Player player, long epoch)
	{
		final var owner = player.getNativeWorkOwner();
		if ((owner == null) || (owner.player() != player) || !owner.isCurrent() || (owner.epoch() != epoch)) { return null; }
		final var sensor = owner.evidence();
		if ((sensor == null) || !sensor.matches(player.getObjectId(), epoch)) { return null; }
		final var sample = sensor.snapshot();
		return !sample.overflow() && (sample.objectId() == player.getObjectId()) && (sample.epoch() == epoch) ? sample : null;
	}

	private static void observeProgress(Session session, PlayerNativeEvidence.Snapshot progress, long now)
	{
		if (progress == null) { return; }
		if (!session._nativeBaseline)
		{
			session.baseline(progress);
			return;
		}
		if ((progress.damageSequence() < session._damageSequence) || (progress.killSequence() < session._killSequence) || (progress.rewardSequence() < session._rewardSequence) || (progress.farmCycleSequence() < session._cycleSequence) || (progress.lootSequence() < session._lootSequence)) { return; }
		// A real kill/reward witness survives a concurrent lawful pickup; only timestamp-based debt renewal excludes it.
		if (progress.rewardSequence() > session._rewardSequence && progress.killSequence() > 0 && progress.damageSequence() > 0) { session._rewardedFarm = true; }
		if (earnedProgress(session._killSequence, session._rewardSequence, progress))
		{
			session._usefulSince = now;
			session._repairAttempted = false;
			session._stallReported = false;
			// Earned native progress completes the same rest tuple, including its cached admission.
			session._recovering = false; session._resourceCheckDue = 0; session._resourceReason = "resource.native_progress";
			session._resourceSince = 0; session._resourceExpired = false;
		}
		session.baseline(progress);
	}

	private static boolean earnedProgress(long previousKills, long previousRewards, PlayerNativeEvidence.Snapshot progress)
	{
		return progress.damageSequence() > 0 && (progress.killSequence() > previousKills || progress.rewardSequence() > previousRewards);
	}

	private static boolean stalled(Session session, long now)
	{
		return ((now - session._usefulSince) >= STALL_DELAY_NANOS) || ((session.noTargetSince >= 0) && ((now - session.noTargetSince) >= STALL_DELAY_NANOS));
	}

	static boolean selectableTarget(Player player, Creature creature, int npcId)
	{
		return targetRejection(player, creature, npcId) == TargetRejection.NONE;
	}

	private enum TargetRejection { NONE, WRONG_NPC, UNAVAILABLE, INSTANCE, OCCUPIED, REWARD, VIABILITY, FLOOR, LINE_OF_SIGHT, DIRECT_WALK, SCOPE }

	private static TargetRejection targetRejection(Player player, Creature creature, int npcId)
	{
		if (!creature.isMonster() || creature.asNpc().getId() != npcId) { return TargetRejection.WRONG_NPC; }
		if (creature.isRaid() || creature.isAlikeDead() || !creature.isTargetable() || creature.isInvul() || !creature.asNpc().isShowName() || !creature.isAutoAttackable(player)) { return TargetRejection.UNAVAILABLE; }
		if (creature.getInstanceId() != player.getInstanceId()) { return TargetRejection.INSTANCE; }
		if (player.getAutoPlaySettings().isRespectfulHunting() && (creature.getTarget() != null) && (creature.getTarget() != player) && !(player.hasSummon() && (player.getSummon().getObjectId() == creature.getTarget().getObjectId())))
		{
			return TargetRejection.OCCUPIED;
		}
		if (!PhantomEngagementPlanner.rewardingFarmTarget(player, creature)) { return TargetRejection.REWARD; }
		if (Math.abs((long) player.getZ() - creature.getZ()) >= 800) { return TargetRejection.FLOOR; }
		final var geo = GeoEngine.getInstance();
		if (!geo.canSeeTarget(player, creature)) { return TargetRejection.LINE_OF_SIGHT; }
		if (!geo.canMoveToTarget(player.getX(), player.getY(), player.getZ(), creature.getX(), creature.getY(), creature.getZ(), player.getInstanceId())) { return TargetRejection.DIRECT_WALK; }
		return PhantomEngagementPlanner.viable(player, creature) ? TargetRejection.NONE : TargetRejection.VIABILITY;
	}

	private String targetRejectionSummary(Player player, int npcId)
	{
		final var counts = new java.util.EnumMap<TargetRejection, Integer>(TargetRejection.class);
		final var visible = World.getInstance().getVisibleObjectsInRange(player, Monster.class,
			player.getAutoPlaySettings().isShortRange() ? AutoPlayConfig.AUTO_PLAY_SHORT_RANGE : AutoPlayConfig.AUTO_PLAY_LONG_RANGE);
		final int sampled = Math.min(visible.size(), 64);
		for (int index = 0; index < sampled; index++)
		{
			final var target = visible.get(index);
			var rejection = targetRejection(player, target, npcId);
			if (rejection == TargetRejection.NONE && !_targetScope.test(player, target)) { rejection = TargetRejection.SCOPE; }
			counts.merge(rejection, 1, Integer::sum);
		}
		return " visibleMonsters=" + visible.size() + " sampled=" + sampled + " targetChecks=" + counts;
	}

	/** Snapshot at a quiet replan while the historical owner holds the current action lease. */
	Map<Integer, List<PhantomTopologyPoint>> selectableFarmTargets(Player player)
	{
		final Map<Integer, List<PhantomTopologyPoint>> targets = new java.util.HashMap<>();
		final var nearby = World.getInstance().getVisibleObjectsInRange(player, Monster.class, AutoPlayConfig.AUTO_PLAY_LONG_RANGE).stream()
			.filter(target -> !target.isAlikeDead() && !target.isRaid() && Math.abs(player.getLevel() - target.getLevel()) <= 4 && _targetScope.test(player, target))
			.sorted(java.util.Comparator.<Monster>comparingDouble(player::calculateDistance2D).thenComparingInt(Creature::getObjectId))
			.limit(RECOVERY_TARGET_PROBES).toList();
		for (var target : nearby)
		{
			final int id = target.getId();
			if (selectableTarget(player, target, id))
			{
				targets.computeIfAbsent(id, _ -> new java.util.ArrayList<>()).add(new PhantomTopologyPoint(target.getX(), target.getY(), target.getZ(), target.getInstanceId()));
			}
		}
		targets.replaceAll((_, positions) -> List.copyOf(positions));
		return Map.copyOf(targets);
	}

	private boolean current(long profileId, PhantomGoal goal)
	{
		return current(profileId, goal, PhantomBackgroundGoalSpec.GOAL_TYPE);
	}

	private boolean current(long profileId, PhantomGoal goal, String goalType)
	{
		final PhantomDecisionEngine engine = _decision.get();
		final var runtime = engine == null ? null : engine.find(profileId).orElse(null);
		if (runtime == null || PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE.equals(goalType) && (runtime.inFlight() || runtime.persistenceInFlight())) { return false; }
		return (runtime.goalId() == goal.goalId()) && (runtime.goalRevision() == goal.revision()) && (runtime.goalStatus() == PhantomGoalStatus.ACTIVE) && goalType.equals(runtime.goalType()) && _permitsOrdinary.test(profileId);
	}

	private static void configure(Player player)
	{
		final Skill preferred = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.preparationSkill(player, null);
		player.getAutoUseSettings().getAutoActions().clear();
		player.getAutoUseSettings().getAutoSkills().clear();
		player.getAutoUseSettings().getAutoBuffs().clear();
		player.getAutoUseSettings().getAutoSupplyItems().clear();
		player.getAutoUseSettings().setAutoPotionItem(0);
		player.getAutoPlaySettings().setNextTargetMode(1);
		player.getAutoPlaySettings().setShortRange(false);
		// Shared lawful NPCs remain selectable; targetSelectionLoad only prefers a free target.
		player.getAutoPlaySettings().setRespectfulHunting(false);
		player.getAutoPlaySettings().setPickup(true);
		if (AutoPlayConfig.ENABLE_AUTO_SKILL)
		{
			for (Skill skill : player.getAllSkills())
			{
				if (skill.isPassive() || skill.isToggle() || !skill.isActive() || AutoPlayConfig.DISABLED_AUTO_SKILLS.contains(skill.getId()))
				{
					continue;
				}
				if (!skill.hasNegativeEffect() && autoBuffEligible(skill))
				{
					player.getAutoUseSettings().getAutoBuffs().add(skill.getId());
				}
				else if (org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.ordinaryUtility(skill))
				{ player.getAutoUseSettings().getAutoSkills().add(skill.getId()); }
			}
			// One attested damage action: AutoUse, admission and capture share its actual native rank.
			if (preferred != null) { player.getAutoUseSettings().getAutoSkills().add(preferred.getId()); }
		}
		alignOffensiveSkill(player, null);
		if (AutoPlayConfig.ENABLE_AUTO_ITEM || AutoPlayConfig.ENABLE_AUTO_POTION)
		{
			for (Item item : player.getInventory().getItems())
			{
				if (!item.isEtcItem() || !item.getTemplate().hasSkills() || AutoPlayConfig.DISABLED_AUTO_ITEMS.contains(item.getId()))
				{
					continue;
				}
				for (var holder : item.getTemplate().getSkills())
				{
					final Skill skill = holder.getSkill();
					if ((skill != null) && AutoPlayConfig.ENABLE_AUTO_POTION && (skill.getAbnormalType() == AbnormalType.HP_RECOVER) && (player.getAutoUseSettings().getAutoPotionItem() == 0))
					{
						player.getAutoUseSettings().setAutoPotionItem(item.getId());
					}
					else if ((skill != null) && AutoPlayConfig.ENABLE_AUTO_ITEM && skill.isContinuous() && (skill.getAbnormalType() != AbnormalType.HP_RECOVER))
					{
						player.getAutoUseSettings().getAutoSupplyItems().add(item.getId());
					}
				}
			}
		}
	}

	public static boolean autoBuffEligible(Skill skill)
	{
		return (skill.getTargetType() == TargetType.SELF) && skill.isContinuous();
	}

	/** Called only under this Phantom session's native writer, before stock AutoUse reads its cursor. */
	private static void alignOffensiveSkill(Player player, Creature target)
	{
		final Skill primary = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.preparationSkill(player, target);
		// Retain recovery intent only after ready alternatives; remove stale unsupported damage IDs.
		final var configured = player.getAutoUseSettings().getAutoSkills();
		final var utilities = configured.stream().map(player::getKnownSkill).filter(org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability::ordinaryUtility).map(Skill::getId).toList();
		org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.alignAutoSkills(player.getAutoUseSettings(), utilities, primary == null ? 0 : primary.getId(), primary != null && primary.isMagic());
	}

	public static boolean ordinarySkillAllowed(Player player, Skill skill, boolean utility)
	{
		return !AutoPlayConfig.DISABLED_AUTO_SKILLS.contains(skill.getId())
			&& (org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.selfSkill(skill)
				|| utility && L2jCombatBackend.soloUtilitySelfSkill(skill)
				|| !org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.ordinaryUtility(skill)
				&& L2jCombatBackend.supportsPveSkill(player, skill, skill.isMagic()
					? org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode.RANGED_MAGIC
					: org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode.MELEE_PHYSICAL));
	}

	private final class Policy implements PhantomPolicy
	{
		private final org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Stamp _executionStamp;
		private final Player _player;
		private final long _profileId;
		private final long _goalId;
		private final long _revision;
		private final int _npcId;
		private final java.util.concurrent.atomic.AtomicLong _tickSequence = new java.util.concurrent.atomic.AtomicLong();
		private volatile TickObservation _autoPlayTick;
		private volatile TickObservation _autoUseTick;
		private final java.util.concurrent.atomic.AtomicReference<StopObservation> _firstStop = new java.util.concurrent.atomic.AtomicReference<>();

		private Policy(Player player, long profileId, long goalId, long revision, int npcId, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Stamp execution)
		{
			_executionStamp = execution;
			_player = player;
			_profileId = profileId;
			_goalId = goalId;
			_revision = revision;
			_npcId = npcId;
		}

		@Override
		public TickAdmission acquireTick(Player player, String source)
		{
			final long sequence = _tickSequence.incrementAndGet(); final long started = System.nanoTime();
			publishTick(source, new TickObservation(sequence, started, 0, "acquiring"));
			final var originalOwner = player.getNativeWorkOwner();
			final boolean checkpointBefore = (originalOwner instanceof PhantomNativeWorkScope scope) && scope.temporaryCheckpoint();
			final Session writer = _sessions.get(_profileId);
			if (writer == null || writer._policy != this || !writer._current.get())
			{
				return new TickAdmission(TickStatus.REVOKED, null, "owner_or_goal_revoked");
			}
			if (!writer._commandGate.compareAndSet(false, true))
			{
				publishTick(source, new TickObservation(sequence, started, System.nanoTime(), "command_writer_paused"));
				return new TickAdmission(TickStatus.PAUSED, null, "command_writer");
			}
			final TickLease nativeLease;
			try { nativeLease = acquireOwned(player); }
			catch (RuntimeException | Error failure) { writer._commandGate.set(false); throw failure; }
			final TickLease lease;
			if (nativeLease == null) { writer._commandGate.set(false); lease = null; }
			else { lease = () -> { try { nativeLease.close(); } finally { writer._commandGate.set(false); } }; }
			if (lease != null)
			{
				if (!_permitsNewRoots.test(_profileId))
				{
					// Stop the next native intention while captured earned hit/cast work completes.
					if (player.hasAI() && !player.isCastingNow() && !player.isCastingSimultaneouslyNow() && (player.getAI().getIntention() != Intention.IDLE))
					{
						player.getAI().setIntention(Intention.IDLE);
					}
					lease.close(); publishTick(source, new TickObservation(sequence, started, System.nanoTime(), "locality_retire_paused"));
					return new TickAdmission(TickStatus.PAUSED, null, "locality_retire");
				}
				final Session session = _sessions.get(_profileId);
				final var combat = ((session == null) || (session._policy != this)) ? null : nativeProgress(player, session._epoch);
				if ((combat != null) && (combat.phase() == PlayerNativeEvidence.Phase.COMBAT)
					&& (combat.phaseSinceNanos() > 0) && (_clock.getAsLong() - combat.phaseSinceNanos() >= STALL_DELAY_NANOS))
				{
					// Stop only new pool roots; earned attack/cast work reaches its original passive completion.
					if (player.hasAI() && !player.isCastingNow() && !player.isCastingSimultaneouslyNow() && (player.getAI().getIntention() != Intention.IDLE))
					{
						// Stock IDLE stops the next attack intention; it does not cancel captured earned hit tickets.
						player.getAI().setIntention(Intention.IDLE);
					}
					lease.close();
					publishTick(source, new TickObservation(sequence, started, System.nanoTime(), "native_combat_settlement_paused"));
					return new TickAdmission(TickStatus.PAUSED, null, "native_combat_settlement");
				}
				alignOffensiveSkill(player, player.getTarget() instanceof Creature target ? target : null);
				if (session != null && session._policy == this && !nativeBusy(player) && !session._loot.pending(player, _clock.getAsLong())
					&& !session._yieldRequested && !ownsResourceRetreat(session, player) && _clock.getAsLong() >= session._supportPetCheckDue)
				{
					session._supportPetCheckDue = _clock.getAsLong() + 5_000_000_000L;
					if (_recoveryBackend.prepareNativeSupportPet(_profileId, player, session._epoch))
					{
						lease.close(); publishTick(source, new TickObservation(sequence, started, System.nanoTime(), "native_support_pet_summoning"));
						return new TickAdmission(TickStatus.PAUSED, null, "native_support_pet_summoning");
					}
				}
				if (session != null && session._policy == this && resourcePause(session, player))
				{
					lease.close(); publishTick(source, new TickObservation(sequence, started, System.nanoTime(), "resource_paused"));
					return new TickAdmission(TickStatus.PAUSED, null, "resource_recovery");
				}
				if (session != null && session._policy == this && "AutoPlay".equals(source)) { session._shots.activate(org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.magicShots(player)); }
				publishTick(source, new TickObservation(sequence, started, 0, "acquired"));
				return new TickAdmission(TickStatus.ACQUIRED, () -> { try { lease.close(); } finally { publishTick(source, new TickObservation(sequence, started, System.nanoTime(), "completed")); } }, "acquired");
			}
			final Session session = _sessions.get(_profileId);
			final var engine = _decision.get(); final var runtime = engine == null ? null : engine.find(_profileId).orElse(null);
			final boolean current = (player == _player) && (session != null) && (session._policy == this) && session._current.get() && player.isOnline() && player.hasHeadlessOutboundSession() && !player.isDead() && !player.hasPendingOwnedStore() && (runtime != null) && (runtime.goalId() == _goalId) && (runtime.goalRevision() == _revision) && (runtime.goalStatus() == PhantomGoalStatus.ACTIVE) && _permitsOrdinary.test(_profileId);
			final boolean commandBusy = current && session._commandGate.get();
			final boolean paused = commandBusy || (current && (player.getNativeWorkOwner() == originalOwner) && (originalOwner instanceof PhantomNativeWorkScope scope) && (scope.epoch() == session._epoch) && scope.checkpointPauseAllowed(checkpointBefore));
			final String reason = commandBusy ? "command_writer_paused" : paused ? "checkpoint_paused" : "owner_or_goal_revoked";
			publishTick(source, new TickObservation(sequence, started, System.nanoTime(), reason));
			return new TickAdmission(paused ? TickStatus.PAUSED : TickStatus.REVOKED, null, reason);
		}
		private void publishTick(String source, TickObservation tick) { if ("AutoPlay".equals(source)) { _autoPlayTick = tick; } else { _autoUseTick = tick; } }
		@Override public void stopObserved(String reason) { _firstStop.compareAndSet(null, new StopObservation(System.nanoTime(), reason, Thread.currentThread().getName())); }

		@Override
		public TickLease acquire(Player player)
		{
			final Session session = _sessions.get(_profileId);
			if (session == null || session._policy != this || !session._current.get() || !session._commandGate.compareAndSet(false, true)) { return null; }
			final TickLease lease;
			try { lease = acquireOwned(player); }
			catch (RuntimeException | Error failure) { session._commandGate.set(false); throw failure; }
			if (lease == null) { session._commandGate.set(false); return null; }
			return () -> { try { lease.close(); } finally { session._commandGate.set(false); } };
		}

		private TickLease acquireOwned(Player player)
		{
			final var session = _sessions.get(_profileId);
			return acquireOwned(player, session != null && session._policy == this && session._yieldRequested && System.currentTimeMillis() < session._yieldDeadlineEpochMillis);
		}
		private TickLease acquireOwned(Player player, boolean completion)
		{
			final Session session = _sessions.get(_profileId);
			if (player != _player || session == null || session._policy != this || !session._current.get()) { return null; }
			final PhantomDecisionEngine engine = _decision.get();
			final var runtime = engine == null ? null : engine.find(_profileId).orElse(null);
			if ((runtime == null) || (runtime.goalId() != _goalId) || (runtime.goalRevision() != _revision) || (runtime.goalStatus() != PhantomGoalStatus.ACTIVE) || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(runtime.goalType()) || !completion && !_permitsOrdinary.test(_profileId))
			{
				return null;
			}
			final ActionLease action = (completion ? _materialization.tryAcquireCompletionAction(_profileId, _executionStamp) : _materialization.tryAcquireAction(_profileId, _executionStamp)).orElse(null);
			if (action == null)
			{
				return null;
			}
			if ((action.player() != player) || (_sessions.get(_profileId) != session) || !session._current.get() || (player.getNativeWorkOwner() == null) || (player.getNativeWorkOwner().epoch() != session._epoch) || !player.hasHeadlessOutboundSession() || !player.isOnline() || player.isDead() || player.hasPendingOwnedStore())
			{
				action.close();
				return null;
			}
			return action::close;
		}

		@Override
		public TargetDirective targetDirective(Player player)
		{
			final Session session = _sessions.get(_profileId);
			if (player != _player || session == null || session._policy != this || !session._current.get()) { return new TargetDirective(TargetDirective.Mode.HOLD, null); }
			if (_soloOffense == null && session._yieldRequested)
			{
				final Creature target = session._loot.pending(player, _clock.getAsLong()) ? null : capturedYieldTarget(session);
				return target != null ? new TargetDirective(TargetDirective.Mode.USE_EXACT_TARGET, target) : new TargetDirective(TargetDirective.Mode.HOLD, null);
			}
			final Creature threat = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl.threat(player);
			if (threat != null) { return new TargetDirective(permitsTarget(threat) ? TargetDirective.Mode.USE_EXACT_TARGET : TargetDirective.Mode.HOLD, threat); }
			if (session._loot.pending(player, _clock.getAsLong())) { return new TargetDirective(TargetDirective.Mode.HOLD, null); }
			if (session._yieldRequested && System.currentTimeMillis() < session._yieldDeadlineEpochMillis)
			{
				final Creature target = session._yieldTarget;
				return target != null && !target.isAlikeDead() ? new TargetDirective(TargetDirective.Mode.USE_EXACT_TARGET, target) : new TargetDirective(TargetDirective.Mode.HOLD, null);
			}
			return session._engagement == null ? new TargetDirective(TargetDirective.Mode.STOCK, null) : session._engagement.directive(player);
		}

		@Override
		public int targetSelectionLoad(Creature target)
		{
			int load = 0;
			for (Session peer : _sessions.values())
			{
				final Player actor = peer.player();
				final var owner = actor.getNativeWorkOwner();
				if ((actor != _player) && peer._current.get() && (_sessions.get(peer._profileId) == peer)
					&& actor.isAutoPlaying() && actor.isOnline() && actor.hasHeadlessOutboundSession() && !actor.isDead() && !actor.isSitting()
					&& (actor.getInstanceId() == _player.getInstanceId()) && (actor.getTarget() == target)
					&& (owner != null) && owner.isCurrent() && (owner.player() == actor) && (owner.epoch() == peer._epoch)) { load++; }
			}
			return load;
		}

		@Override public boolean collectBeforeTarget(Player player)
		{
			final Session session = _sessions.get(_profileId);
			return session != null && session._policy == this && session._current.get() && session._loot.tick(player, _clock.getAsLong());
		}
		@Override public boolean allowSummonAttack(Player player, org.l2jmobius.gameserver.model.actor.Summon summon)
		{
			return player == _player && org.l2jmobius.gameserver.phantoms.combat.PhantomNativePetRolePolicy.allowAttack(player, summon);
		}

		@Override public boolean ordinaryTacticsCurrent(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			final Session session = _sessions.get(_profileId);
			return ordinaryUtilitySessionCurrent(session)
				&& ordinaryOwnedTarget(session, player, target);
		}

		@Override public boolean ordinaryUtilityImpactCurrent(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			final Session session = _sessions.get(_profileId);
			// The native cast can temporarily select its scoped self recipient after ordinary readiness passed.
			return ordinaryUtilitySessionCurrent(session) && ordinaryOwnedEncounter(session, player, target, false, false);
		}

		private boolean ordinaryUtilitySessionCurrent(Session session)
		{
			return _soloOffense == null && AutoPlayConfig.ENABLE_AUTO_SKILL && session != null && !session._yieldRequested
				&& _permitsOrdinary.test(_profileId);
		}

		@Override public void observeOrdinaryBoundary(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.OrdinaryBoundary boundary)
		{
			final Session session = _sessions.get(_profileId);
			if (player.getTarget() != target || !ordinaryUtilitySessionCurrent(session)
				|| !ordinaryOwnedEncounter(session, player, target, true, true)) { return; }
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.observeOrdinaryOpening(player, target, boundary,
				player.getAutoUseSettings().getAutoActions().contains(2), skill -> ordinarySkillAllowed(player, skill, true));
		}

		private boolean ordinaryOwnedTarget(Session session, Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			return player.getTarget() == target && !player.isCastingNow() && !player.isCastingSimultaneouslyNow()
				&& player.getQueuedSkill() == null && ordinaryOwnedEncounter(session, player, target, true, false);
		}

		private boolean ordinaryOwnedEncounter(Session session, Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			boolean starting, boolean observing)
		{
			final var owner = player.getNativeWorkOwner();
			if (player != _player || session._policy != this || !session._current.get()
				|| !session._commandGate.get() || player.isInParty()
				|| !player.isOnline() || !player.isAutoPlaying() || player.hasPendingOwnedStore()
				|| !observing && (player.isSitting() || player.isMoving() || player.isAlikeDead() || player.isTeleporting())
				|| owner == null || owner.player() != player || !owner.isCurrent() || owner.sealed() || owner.epoch() != session._epoch
				|| target.isAlikeDead() || target.isInvul() || !target.isTargetable()
				|| target.isQuestMonster() || target.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE)
				|| player.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE)
				|| !target.isAutoAttackable(player) || !(starting ? permitsTarget(target) : _targetScope.test(player, target)))
			{
				return false;
			}
			final var engine = _decision.get();
			final var goal = engine == null ? null : engine.find(_profileId).orElse(null);
			return goal != null && goal.goalId() == _goalId && goal.goalRevision() == _revision && goal.goalStatus() == PhantomGoalStatus.ACTIVE;
		}

		@Override public org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Choice chooseOrdinaryTactics(
			Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			if (!ordinaryTacticsCurrent(player, target)) { return null; }
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.observeOrdinaryOpening(player, target,
				org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.OrdinaryBoundary.DECISION,
				player.getAutoUseSettings().getAutoActions().contains(2), skill -> ordinarySkillAllowed(player, skill, true));
			final Session session = _sessions.get(_profileId);
			if (session == null || session._policy != this) { return null; }
			final long now = _clock.getAsLong();
			if (now < session._tacticalRetryAfter) { return null; }
			final var cached = session._tacticalTurn;
			if (cached != null && cached.current(player, target, now)) { return cached.choice(); }
			final boolean allowRest = now >= session._tacticalRestReadyAfter && !session._loot.pending(player, now)
				&& (player.getCurrentHp() * 100 < player.getMaxHp() * PhantomCombatPolicy.PVE_RECOVERY_HP_PERCENT
					|| session._resourceCost > 0 && player.getCurrentMp() < session._resourceCost * 2);
			final boolean allowWalk = walkAvailable(session, target, now) && !session._loot.pending(player, now) && _permitsNewRoots.test(_profileId);
			final boolean normalAttack = player.getAutoUseSettings().getAutoActions().contains(2);
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.observeOrdinarySoloUtility(player, target,
				normalAttack, skill -> ordinarySkillAllowed(player, skill, true));
			final boolean utility = org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.mayConsiderSoloUtility(player, target);
			final var choice = org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.choose(player, target, false,
				normalAttack, skill -> ordinarySkillAllowed(player, skill, utility),
				deadline ->
				{
					final int itemId = player.getAutoUseSettings().getAutoPotionItem();
					return AutoPlayConfig.ENABLE_AUTO_POTION && itemId > 0 && !AutoPlayConfig.DISABLED_AUTO_ITEMS.contains(itemId)
						&& player.getCurrentHpPercent() >= player.getAutoPlaySettings().getAutoPotionPercent()
						? L2jCombatBackend.tacticalHealingPotion(player, itemId, deadline) : null;
				}, allowRest, allowWalk, _profileId, true);
			session._tacticalTurn = choice == null ? null : new TacticalTurn(choice, now + (choice.waiting()
				? Math.min(400_000_000L, (long) (choice.decision().first().seconds() * 1_000_000_000L)) : 400_000_000L),
				player.getCurrentHp(), player.getCurrentMp(), target.getCurrentHp(), target.isCastingNow());
			return choice;
		}

		@Override public boolean useOrdinaryWalk(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Choice choice)
		{
			final Session session = _sessions.get(_profileId);
			final long now = _clock.getAsLong();
			final var walk = choice.walk();
			if (session == null || session._policy != this || walk == null || walk.pvp() || !walkAvailable(session, target, now)
				|| session._loot.pending(player, now) || !_permitsNewRoots.test(_profileId)
				|| !ordinaryTacticsCurrent(player, target) || !choice.current(player, target)) { return false; }
			final var capture = target.getNativeEvidenceTarget();
			final var previous = session._tacticalWalkUse;
			final int steps = previous != null && capture.equals(previous.target()) ? previous.steps() : 0;
			try (var actor = _recoveryBackend.tryAcquireActor(_profileId))
			{
				final var outcome = actor == null ? ActionOutcome.REJECTED : actor.useTacticalWalk(walk,
					() -> _permitsNewRoots.test(_profileId) && ordinaryTacticsCurrent(player, target) && choice.current(player, target));
				session._tacticalTurn = null;
				if (outcome != ActionOutcome.ISSUED)
				{
					session._tacticalWalkUse = new TacticalWalkUse(capture, steps, now + 700_000_000L);
					return false;
				}
				session._tacticalWalkUse = new TacticalWalkUse(capture, steps + 1, now + 3_000_000_000L);
				session._resourceRetreatDestination = new Location(walk.destination().x(), walk.destination().y(), walk.destination().z());
				session._tacticalWalkUntil = now + 6_000_000_000L;
				org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.submitted(walk.retreat() ? "ordinary.retreat" : "ordinary.move",
					_profileId, player, target, choice);
				return true;
			}
		}

		private boolean walkAvailable(Session session, org.l2jmobius.gameserver.model.actor.instance.Monster target, long now)
		{
			final var use = session._tacticalWalkUse;
			return use == null || now >= use.retryAfter() && (use.steps() < 4 || !use.target().equals(target.getNativeEvidenceTarget()));
		}

		@Override public boolean useOrdinaryRest(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Choice choice)
		{
			final Session session = _sessions.get(_profileId);
			final long now = _clock.getAsLong();
			if (session == null || session._policy != this || now < session._tacticalRestReadyAfter || session._loot.pending(player, now)
				|| !choice.resting() || !ordinaryTacticsCurrent(player, target) || !choice.current(player, target)) { return false; }
			pauseOffensiveRoots(session, player);
			if (!ordinaryTacticsCurrent(player, target) || !choice.current(player, target)) { return false; }
			final var earned = nativeProgress(player, session._epoch);
			if (earned == null || earned.phase() == PlayerNativeEvidence.Phase.COMBAT) { return false; }
			player.sitDown();
			session._tacticalTurn = null;
			session._tacticalRestReadyAfter = now + TACTICAL_REST_RETRY_NANOS;
			if (!player.isSitting()) { return false; }
			session._tacticalRest = new TacticalRest(target.getNativeEvidenceTarget(), now + TACTICAL_SIT_NANOS);
			session._resourceReason = "resource.tactical_rest";
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.submitted("ordinary.rest", _profileId, player, target, choice);
			return true;
		}

		@Override public boolean permitsOrdinaryAttack(Player player, Creature target)
		{
			return ordinaryAttack(player, target, () -> true, null);
		}

		@Override public boolean dispatchOrdinaryAttack(Player player, Creature target, boolean renewal, Runnable attack)
		{
			return renewal ? target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster && ordinaryRenewal(player, monster, attack)
				: ordinaryAttack(player, target, () -> true, attack);
		}

		private boolean ordinaryAttack(Player player, Creature target, BooleanSupplier permitted, Runnable attack)
		{
			final Session session = _sessions.get(_profileId);
			if (_soloOffense == null && session != null && session._policy == this && session._yieldRequested)
			{
				return target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster && capturedOrdinaryAttackCurrent(session, player, monster)
					&& invokeOrdinaryAttack(permitted, attack);
			}
			if (!(target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster) || !ordinaryTacticsCurrent(player, monster))
			{ return invokeOrdinaryAttack(permitted, attack); }
			observeOrdinaryBoundary(player, monster,
				org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.OrdinaryBoundary.COMMAND);
			final var choice = chooseOrdinaryTactics(player, monster);
			if (!ordinaryTacticsCurrent(player, monster)) { return false; }
			if (choice == null) { return invokeOrdinaryAttack(permitted, attack); }
			if (!choice.attack()) { return false; }
			if (attack == null) { return choice.current(player, monster) && permitted.getAsBoolean(); }
			return choice.dispatchMatched(() ->
			{
				if (!choice.current(player, monster) || !invokeOrdinaryAttack(permitted, attack)) { return false; }
				if (choice.matchedAdvised() || choice.openingAdvised())
				{
					org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.submitted("ordinary.attack", _profileId, player, monster, choice);
				}
				return true;
			}, false);
		}

		private static boolean invokeOrdinaryAttack(BooleanSupplier permitted, Runnable attack)
		{
			if (!permitted.getAsBoolean()) { return false; }
			if (attack != null) { attack.run(); }
			return true;
		}

		private boolean capturedOrdinaryAttackCurrent(Session session, Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			return ordinaryOwnedTarget(session, player, target) && _permitsNewRoots.test(_profileId) && capturedYieldTarget(session) == target;
		}

		@Override public boolean handlesOrdinaryRenewal(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			return _soloOffense == null && AutoPlayConfig.ENABLE_AUTO_SKILL && player == _player && !player.isInParty()
				&& player.isAutoPlaying();
		}

		@Override public boolean permitsOrdinaryRenewal(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			return ordinaryRenewal(player, target, null);
		}

		private boolean ordinaryRenewal(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target, Runnable attack)
		{
			if (!handlesOrdinaryRenewal(player, target) || !_permitsNewRoots.test(_profileId)
				|| !player.getAutoUseSettings().getAutoActions().contains(2) || nativeBusy(player) || player.isAttackDisabled()
				|| !player.hasAI() || player.getAI().getAttackTarget() != target || player.getTarget() != target
				|| player.getAI().getIntention() != Intention.ATTACK || !player.recentPlayerAttackers(1).isEmpty()) { return false; }
			final Session session = _sessions.get(_profileId);
			if (session == null || session._policy != this || !session._current.get() || !session._commandGate.get()
				|| session._loot.pending(player, _clock.getAsLong())
				|| !PhantomCombatPolicy.pveResourcesReady(player.getCurrentHp(), player.getMaxHp(), player.getCurrentMp(),
					PhantomCombatPolicy.pveRecoveryMpCost(session._resourceCost, player.getMaxMp(), session._recovering), session._recovering)) { return false; }
			if (session._yieldRequested)
			{
				// The acquired completion lease admits only this already captured spawn.
				return capturedOrdinaryAttackCurrent(session, player, target) && invokeOrdinaryAttack(() -> true, attack);
			}
			if (!ordinaryTacticsCurrent(player, target)) { return false; }
			return ordinaryAttack(player, target, () -> _permitsNewRoots.test(_profileId) && ordinaryTacticsCurrent(player, target), attack);
		}

		@Override public void deferOrdinaryCast(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Choice choice)
		{
			final Session session = _sessions.get(_profileId);
			if (session != null && session._policy == this && ordinaryTacticsCurrent(player, target) && choice.current(player, target)
				&& player.hasAI() && player.getAI().getIntention() == Intention.ATTACK && player.getAI().getAttackTarget() == target)
			{
				// The existing farm recovery boundary retires renewal and preserves any published hit.
				pauseOffensiveRoots(session, player);
			}
		}

		@Override public void ordinaryAttackSubmitted(Player player, Creature target)
		{
			final Session session = _sessions.get(_profileId);
			if (session == null || session._policy != this || session._tacticalTurn == null) { return; }
			final var turn = session._tacticalTurn;
			session._tacticalTurn = null;
			if (!turn.choice().matchedAdvised() && turn.choice().attack() && turn.current(player, target, _clock.getAsLong()))
			{
				org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.submitted("ordinary.attack", _profileId, player, target, turn.choice());
			}
		}

		@Override public void ordinaryCastSubmitted(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Choice choice)
		{
			final Session session = _sessions.get(_profileId);
			if (session != null && session._policy == this) { session._tacticalTurn = null; }
			org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.submitted(choice.potion() == null ? "ordinary.cast" : "ordinary.potion", _profileId, player, target, choice);
		}

		@Override public void ordinaryCastRejected(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target)
		{
			final Session session = _sessions.get(_profileId);
			if (session != null && session._policy == this)
			{
				session._tacticalTurn = null;
				session._tacticalRetryAfter = _clock.getAsLong() + 700_000_000L;
			}
		}

		@Override public boolean usesScopedOffense(Player player)
		{
			return _soloOffense != null && player == _player && !player.isInParty() && _soloOffense.active(_profileId, player);
		}

		@Override public boolean permitsScopedOffenseSkill(Player player, Skill skill)
		{
			return skill != null && usesScopedOffense(player) && _soloOffense.permitsSkill(_profileId, skill);
		}

		@Override public AutoPlayTaskManager.ScopedOffenseChoice chooseScopedOffense(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			java.util.List<Skill> ready, Skill baseline)
		{
			return observeSolo(player, target, ready, baseline, null);
		}

		@Override public boolean archivesSoloOffense(Player player)
		{
			return _soloOffense != null && _soloOffense.archived() && player == _player;
		}

		@Override public AutoPlayTaskManager.ScopedOffenseChoice observeArchivedSolo(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			Skill skill, org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockSoloSelection archived)
		{
			return observeSolo(player, target, java.util.List.of(skill), skill, Objects.requireNonNull(archived));
		}

		private AutoPlayTaskManager.ScopedOffenseChoice observeSolo(Player player, org.l2jmobius.gameserver.model.actor.instance.Monster target,
			java.util.List<Skill> ready, Skill baseline, org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockSoloSelection archived)
		{
			final Session session = _sessions.get(_profileId);
			final var owner = player.getNativeWorkOwner();
			if (!usesScopedOffense(player) || session == null || session._policy != this || !session._commandGate.get() || session._yieldRequested || owner == null
				|| archivesSoloOffense(player) != (archived != null)
				|| archived == null && (ready.size() < 2 || ready.size() > 4 || !permitsScopedOffenseSkill(player, baseline)
					|| ready.stream().anyMatch(skill -> !permitsScopedOffenseSkill(player, skill)))
				|| !preparedTarget(target)) { return null; }
			final var generation = target.getNativeEvidenceTarget();
			final java.util.function.BooleanSupplier lifetime = () ->
			{
				final var engine = _decision.get();
				final var goal = engine == null ? null : engine.find(_profileId).orElse(null);
				return _sessions.get(_profileId) == session && session._current.get() && !player.isInParty()
					&& player.getNativeWorkOwner() == owner && owner.isCurrent() && owner.player() == player && owner.epoch() == session._epoch
					&& goal != null && goal.goalId() == _goalId && goal.goalRevision() == _revision && goal.goalStatus() == PhantomGoalStatus.ACTIVE
					&& target.getInstanceId() == player.getInstanceId() && World.getInstance().findObject(target.getObjectId()) == target && generation.equals(target.getNativeEvidenceTarget());
			};
			final java.util.function.BooleanSupplier current = () -> lifetime.getAsBoolean() && !session._yieldRequested && usesScopedOffense(player)
				&& _permitsOrdinary.test(_profileId) && _permitsNewRoots.test(_profileId) && _targetScope.test(player, target);
			if (!current.getAsBoolean()) { return null; }
			final var choice = _soloOffense.choose(_profileId, session._epoch, _goalId, _revision, player, target, ready, baseline, current, lifetime, archived);
			return choice == null ? null : new AutoPlayTaskManager.ScopedOffenseChoice(choice.skill(), cast ->
			{
				if (current.getAsBoolean() && permitsScopedOffenseSkill(player, choice.skill())) { choice.aroundCast().accept(cast); }
			});
		}

		private boolean preparedTarget(Creature target)
		{
			final Session session = _sessions.get(_profileId);
			if (session == null || session._policy != this || !session._current.get()) { return false; }
			if (target.isAlikeDead()) { return true; } // Existing earned Sweep retains its owner.
			if (nativeBusy(_player)) { return target == _player.getTarget(); }
			final var preparation = session._preparation;
			final boolean risky = session._preparationThreat || target.getLevel() >= _player.getLevel() || target.getMaxHp() > _player.getMaxHp() * 1.5;
			final var verdict = PhantomCombatPolicy.pvePreparation(preparation, PhantomEngagementPlanner.viable(_player, target), risky, false);
			session._readinessReason = verdict.reason();
			if (verdict.action() == PhantomCombatPolicy.PvePreparationAction.ALLOW)
			{ session._readinessSince = 0; return true; }
			if (session._readinessSince == 0) { session._readinessSince = _clock.getAsLong(); }
			return false;
		}
		@Override
		public boolean permitsTarget(Creature target)
		{
			final Session session = _sessions.get(_profileId);
			if (_soloOffense == null && session != null && session._policy == this && session._yieldRequested && capturedYieldTarget(session) != target) { return false; }
			// Corpse eligibility belongs to native Sweep, including retained valuable spoil.
			return _targetScope.test(_player, target) && target.isMonster() && !target.isRaid() && (target.getInstanceId() == _player.getInstanceId()) && (target.asNpc().getId() == _npcId && (target.isAlikeDead() || PhantomEngagementPlanner.rewardingFarmTarget(_player, target)) || org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(target, _player)) && (target.isAlikeDead() || PhantomEngagementPlanner.viable(_player, target)) && preparedTarget(target);
		}
	}

	/** Fresh scalar observation; it acquires no action lease and never starts or repairs AutoPlay. */
	public record ContinuationSnapshot(Map<String, String> scalarMap) { }
	private record TickObservation(long sequence, long started, long finished, String reason) { }
	private record StopObservation(long nanos, String reason, String caller) { }
	private static void tickScalars(Map<String, String> fields, String prefix, TickObservation tick)
	{
		fields.put(prefix + "Sequence", tick == null ? "0" : Long.toString(tick.sequence()));
		fields.put(prefix + "StartedNanos", tick == null ? "0" : Long.toString(tick.started()));
		fields.put(prefix + "FinishedNanos", tick == null ? "0" : Long.toString(tick.finished()));
		fields.put(prefix + "Reason", tick == null ? "not_invoked" : tick.reason());
	}
	public ContinuationSnapshot snapshotContinuation(long profileId)
	{
		final Session session = _sessions.get(profileId);
		final Map<String, String> fields = new java.util.LinkedHashMap<>();
		fields.put("continuationSampleNanos", Long.toString(System.nanoTime()));
		fields.put("continuationSession", Boolean.toString(session != null));
		fields.put("liveYieldRequested", Boolean.toString(session != null && session._yieldRequested));
		fields.put("liveYieldDeadlineEpochMillis", Long.toString(session == null ? 0 : session._yieldDeadlineEpochMillis));
		final Creature yieldTarget = session == null ? null : session._yieldTarget;
		fields.put("liveYieldTargetObjectId", Integer.toString(yieldTarget == null ? 0 : yieldTarget.getObjectId()));
		fields.put("liveAutoPlay", "unknown_without_session"); fields.put("liveAutoPlayRegistered", "false"); fields.put("liveAutoUseRegistered", "false");
		tickScalars(fields, "liveAutoPlayTick", null); tickScalars(fields, "liveAutoUseTick", null);
		if (session != null)
		{
			final Player player = session._player;
			fields.put("liveAutoPlay", Boolean.toString(player.isAutoPlaying()));
			fields.put("liveAutoPlayRegistered", Boolean.toString(AutoPlayTaskManager.getInstance().hasPhantomRegistration(player, session._policy)));
			fields.put("liveAutoUseRegistered", Boolean.toString(AutoUseTaskManager.getInstance().hasPhantomRegistration(player, session._policy)));
			fields.put("livePolicyIdentity", Integer.toHexString(System.identityHashCode(session._policy)));
			fields.put("liveSessionEpoch", Long.toString(session._epoch));
			fields.put("liveSessionCurrent", Boolean.toString(session._current.get()));
			fields.put("liveReadinessReason", session._readinessReason);
			fields.put("liveReadinessSinceNanos", Long.toString(session._readinessSince));
			// Copy the resource/debt tuple under its existing writer monitor, without nested calls.
			synchronized (session)
			{
				fields.put("liveResourceRecovery", Boolean.toString(session._recovering));
				fields.put("liveResourceBudgetNanos", Long.toString(session._resourceBudgetNanos));
				fields.put("liveResourceReason", session._resourceReason);
				fields.put("liveResourceCost", Double.toString(session._resourceCost));
				fields.put("liveResourceSinceNanos", Long.toString(session._resourceSince));
				fields.put("liveUsefulSinceNanos", Long.toString(session._usefulSince));
				fields.put("liveNativeUsefulNanos", Long.toString(session._nativeUsefulNanos));
				fields.put("liveNoTargetSinceNanos", Long.toString(session.noTargetSince));
				fields.put("liveResourceExpired", Boolean.toString(session._resourceExpired));
			}
			fields.put("continuationRead", "SESSION_TUPLE_OTHER_FIELDS_NONATOMIC");
			fields.put("liveCommandGate", Boolean.toString(session._commandGate.get()));
			fields.putAll(session._loot.snapshot());
			if (session._engagement != null) { fields.putAll(session._engagement.snapshot()); }
			if (session._policy instanceof Policy policy)
			{
				tickScalars(fields, "liveAutoPlayTick", policy._autoPlayTick); tickScalars(fields, "liveAutoUseTick", policy._autoUseTick);
				final var stopped = policy._firstStop.get();
				fields.put("liveFirstStopNanos", stopped == null ? "0" : Long.toString(stopped.nanos()));
				fields.put("liveFirstStopReason", stopped == null ? "" : stopped.reason());
				fields.put("liveFirstStopCaller", stopped == null ? "" : stopped.caller());
			}
		}
		return new ContinuationSnapshot(java.util.Collections.unmodifiableMap(fields));
	}

	private record TacticalTurn(org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Choice choice,
		long until, double hp, double mp, double targetHp, boolean targetCasting)
	{
		boolean current(Player player, Creature target, long now)
		{
			return now < until && choice.current(player, target) && hp == player.getCurrentHp() && mp == player.getCurrentMp()
				&& targetHp == target.getCurrentHp() && targetCasting == target.isCastingNow();
		}
	}

	private record TacticalRest(PlayerNativeEvidence.Target target, long until) { }
	private record TacticalWalkUse(PlayerNativeEvidence.Target target, int steps, long retryAfter) { }

	private static final class Session
	{
		private final Player _player;
		private final long _goalId;
		private final long _revision;
		private final PhantomPolicy _policy;
		private final long _epoch;
		private final AtomicBoolean _current = new AtomicBoolean(true);
		private final AtomicBoolean _commandGate;
		private TacticalTurn _tacticalTurn;
		private long _tacticalRetryAfter;
		private TacticalRest _tacticalRest;
		private long _tacticalRestReadyAfter;
		private TacticalWalkUse _tacticalWalkUse;
		private long _tacticalWalkUntil;
		private final PhantomEngagementController _engagement;
		private final PhantomNativeShotControl _shots;
		private final org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl _loot = new org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl();
		private long nextTargetCheck;
		private long noTargetSince = -1;
		private long _usefulSince;
		private boolean _rewardedFarm;
		private long _damageSequence;
		private long _killSequence;
		private long _rewardSequence;
		private long _cycleSequence;
		private long _lootSequence;
		private long _nativeUsefulNanos;
		private boolean _nativeBaseline;
		private boolean _repairAttempted;
		private boolean _stallReported;
		private final long _profileId;
		private volatile boolean _recovering, _resourceExpired;
		private volatile boolean _yieldRequested;
		private volatile Creature _yieldTarget;
		private PlayerNativeEvidence.Target _yieldNativeTarget;
		private volatile long _yieldDeadlineEpochMillis;
		private volatile long _resourceSince, _resourceCheckDue;
		private volatile long _resourceBudgetNanos = RESOURCE_RECOVERY_NANOS;
		private volatile double _resourceCost;
		private volatile String _resourceReason = "resource.not_required";
		private volatile int _resourceRetreatAttempts;
		private volatile Location _resourceRetreatDestination;
		private volatile PhantomCombatPolicy.PvePreparation _preparation;
		private volatile boolean _preparationThreat;
		private volatile long _supportPetCheckDue, _readinessSince;
		private volatile String _readinessReason = "readiness.not_sampled";

		private Session(Player player, long goalId, long revision, PhantomPolicy policy, long epoch, long now, Session previous, AtomicBoolean commandGate, PhantomNavigationService navigation, java.util.function.BooleanSupplier permits)
		{
			_commandGate = commandGate;
			_engagement = navigation == null ? null : new PhantomEngagementController(navigation, () -> _current.get() && permits.getAsBoolean());
			_player = player;
			_shots = new PhantomNativeShotControl(player);
			_profileId = ((Policy) policy)._profileId;
			_goalId = goalId;
			_revision = revision;
			_policy = policy;
			_epoch = epoch;
			_usefulSince = now;
			baseline(nativeProgress(player, epoch));
			if ((previous != null) && (previous.player() == player) && (previous._epoch == epoch))
			{
				synchronized (previous)
				{
					_usefulSince = previous._usefulSince; noTargetSince = previous.noTargetSince; _rewardedFarm = previous._rewardedFarm;
					_damageSequence = previous._damageSequence; _killSequence = previous._killSequence; _rewardSequence = previous._rewardSequence; _cycleSequence = previous._cycleSequence;
					_lootSequence = previous._lootSequence; _nativeUsefulNanos = previous._nativeUsefulNanos; _nativeBaseline = previous._nativeBaseline;
					_repairAttempted = previous._repairAttempted; _stallReported = previous._stallReported;
					_recovering = previous._recovering; _resourceExpired = previous._resourceExpired;
					_resourceSince = previous._resourceSince; _resourceCheckDue = previous._resourceCheckDue;
					_resourceBudgetNanos = previous._resourceBudgetNanos;
					_resourceCost = previous._resourceCost; _resourceReason = previous._resourceReason;
					_resourceRetreatAttempts = previous._resourceRetreatAttempts; _resourceRetreatDestination = previous._resourceRetreatDestination;
					_supportPetCheckDue = previous._supportPetCheckDue;
					if (previous._goalId == goalId && previous._revision == revision)
					{ _readinessSince = previous._readinessSince; _readinessReason = previous._readinessReason; }
				}
			}
		}

		private void baseline(PlayerNativeEvidence.Snapshot progress)
		{
			if (progress == null) { return; }
			_damageSequence = progress.damageSequence(); _killSequence = progress.killSequence(); _rewardSequence = progress.rewardSequence(); _cycleSequence = progress.farmCycleSequence();
			_lootSequence = progress.lootSequence(); _nativeUsefulNanos = progress.usefulProgressNanos(); _nativeBaseline = true;
		}

		private Player player()
		{
			return _player;
		}

		private long goalId()
		{
			return _goalId;
		}

		private long revision()
		{
			return _revision;
		}
	}

	@Override
	public void beforeMaterialize(long profileId, int characterObjectId)
	{
		forget(profileId);
	}

	@Override
	public void afterPlayerLoad(long profileId, Player player)
	{
	}

	@Override
	public void materializeSucceeded(long profileId, int characterObjectId)
	{
	}

	@Override
	public void materializeAborted(long profileId, int characterObjectId)
	{
		forget(profileId);
	}

	@Override
	public void beforeStore(long profileId, Player player)
	{
		forget(profileId);
	}

	@Override
	public void afterStore(long profileId, Player player)
	{
	}
}
