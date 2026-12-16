/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.progression;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.LongPredicate;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Trainer;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCandidateRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomConsideration;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionCandidate;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlan;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlanStep;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult.Type;
import org.l2jmobius.gameserver.phantoms.decision.PhantomWeightedConsideration;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnPointKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationProgressTracker.BeginStatus;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationProgressTracker.ProgressStatus;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRequest;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationResult;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRoute;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomWalkCorridorPlanner.Edge;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.AcquireKind;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.LearnSkillRequest;

/**
 * Explicit class-bound learning intent, using the existing Decision, Navigation
 * and paid Progression owners. Learned native ranks determine the restart phase;
 * this adapter never grants skills, directly writes positions or owns a second AI pulse.
 */
public final class L2jPhantomLearningJourney implements org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort, org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort, org.l2jmobius.gameserver.phantoms.activity.PhantomNativeJourneyDemand
{
	public static final String GOAL_TYPE = "skill.learn";
	public static final String CANDIDATE = "candidate.learning.journey";
	public static final String ACTION = "learning.journey";
	private static final Set<String> CONSTRAINTS = Set.of("class.id", "class.index", "field.x", "field.y", "field.z", "field.instance");
	private static final int LIMIT = 128;
	private final Object _monitor = new Object();
	private final PhantomGoalStore _goals;
	private final PhantomMaterializationService _materialization;
	private final PhantomProgressionService _progression;
	private final PhantomNavigationService _navigation;
	private final Supplier<PhantomGameKnowledgeQuery> _knowledge;
	private final LongPredicate _actionAllowed;
	private LongPredicate _executionOwned = _ -> true;
	private final Set<Long> _active = new HashSet<>();
	private final Map<Long, Travel> _travels = new HashMap<>();
	private List<SpawnFact> _trainers = List.of();
	private String _knowledgeHash;
	private volatile State _state = State.NEW;
	private PhantomAutonomousLearning _automatic;
	private BiPredicate<Long, Long> _releaseFarm = (_, _) -> true;
	private PhantomOrdinaryCraftRecipes _craftRecipes;
	private org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort _signals;
	private final Map<Long, Demand> _demands = new HashMap<>();
	private static final String SIGNAL_SOURCE = "learning.journey";
	private static final long SIGNAL_TTL = TimeUnit.MINUTES.toMillis(5);

	public L2jPhantomLearningJourney(PhantomGoalStore goals, PhantomMaterializationService materialization, PhantomProgressionService progression, PhantomNavigationService navigation, Supplier<PhantomGameKnowledgeQuery> knowledge, LongPredicate actionAllowed)
	{
		_goals = java.util.Objects.requireNonNull(goals);
		_materialization = java.util.Objects.requireNonNull(materialization);
		_progression = java.util.Objects.requireNonNull(progression);
		_navigation = java.util.Objects.requireNonNull(navigation);
		_knowledge = java.util.Objects.requireNonNull(knowledge);
		_actionAllowed = java.util.Objects.requireNonNull(actionAllowed);
	}

	/** Install the ordinary farm producer before start; explicit learning remains compatible. */
	public void enableAutonomous(PhantomProfileRepository profiles, BiPredicate<Long, Long> pauseFarm, PhantomAutonomousLearningPolicy policy)
	{
		enableAutonomous(profiles, pauseFarm, (_, _) -> true, policy);
	}

	public void enableAutonomous(PhantomProfileRepository profiles, BiPredicate<Long, Long> pauseFarm, BiPredicate<Long, Long> releaseFarm, PhantomAutonomousLearningPolicy policy)
	{
		synchronized (_monitor)
		{
			if (_state != State.NEW || _automatic != null) { throw new IllegalStateException("Autonomous learning must be installed once before start."); }
			_releaseFarm = java.util.Objects.requireNonNull(releaseFarm);
			_automatic = new PhantomAutonomousLearning(profiles, _materialization, _progression, this, pauseFarm, id -> _executionOwned.test(id) && _actionAllowed.test(id), policy);
		}
	}

	public void useExecutionOwnership(LongPredicate owned)
	{
		synchronized (_monitor) { if (_state != State.NEW) { throw new IllegalStateException("Learning execution ownership must bind before start."); } _executionOwned = java.util.Objects.requireNonNull(owned); }
	}
	public boolean ownsAutomaticIntent(long profileId, PhantomGoal root) { return _state == State.RUNNING && _executionOwned.test(profileId) && _automatic != null && _automatic.owns(profileId, root); }
	public void useCraftRecipeRewards(PhantomOrdinaryCraftRecipes rewards)
	{
		if (_state != State.NEW) { throw new IllegalStateException("Recipe rewards must be installed before learning starts."); }
		_craftRecipes = rewards;
	}
	public boolean protectsAutomaticRoot(long profileId, PhantomGoal root) { return _state == State.RUNNING && _executionOwned.test(profileId) && _automatic != null && _automatic.protectsRoot(profileId, root); }
	public boolean needsOrOwnsAutomaticIntent(long profileId, PhantomGoal root) { return _state == State.RUNNING && _executionOwned.test(profileId) && _automatic != null && _automatic.needsOrOwns(profileId, root); }
	public void requireField(java.util.function.BiPredicate<PhantomGoal, Player> predicate)
	{
		if (_state != State.NEW || _automatic == null) { throw new IllegalStateException("Learning field must bind before start."); } _automatic.requireField(predicate);
	}
	/** A fresh affordable proposal must reach Decision before its accepted child can exist. */
	public boolean permitsAutomaticVisibleDecision(long profileId, PhantomGoal root)
	{
		return _state == State.RUNNING && _executionOwned.test(profileId) && _automatic != null && _goals.load(profileId).map(stored -> stored.goal().equals(root)).orElse(false)
			&& (_automatic.owns(profileId, root) || _automatic.permitsSettlement(profileId, root) || _automatic.needsOrOwns(profileId, root));
	}
	public void useRelevanceSignals(org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort signals)
	{
		synchronized (_monitor) { if (_state != State.NEW || _signals != null) { throw new IllegalStateException("Learning relevance must be bound once before start."); } _signals = java.util.Objects.requireNonNull(signals); }
	}
	@Override public void onPulse() { if (_state == State.RUNNING && _automatic != null) { _automatic.resumeAccepted(System.currentTimeMillis()); } }
	PhantomGoal root(long profileId) { return _goals.load(profileId).map(PhantomGoalStore.StoredGoal::goal).orElse(null); }
	void accepted(long profileId, PhantomGoal root, PhantomGoal intent)
	{
		final long now = System.currentTimeMillis();
		if (_state != State.RUNNING || !_executionOwned.test(profileId) || !PhantomJourneyLifetime.alive(intent, now) || !_actionAllowed.test(profileId)) { return; }
		synchronized (_monitor)
		{
			final var previous = _demands.get(profileId);
			if (previous != null && previous.rootId == root.goalId() && previous.rootRevision == root.revision() && previous.intent.equals(intent) && previous.until - now > SIGNAL_TTL - 30_000) { return; }
			if (_demands.size() >= LIMIT && previous == null) { return; }
			final long sequence = Math.max(Math.max(1, System.nanoTime()), previous == null ? 1 : previous.sequence + 1);
			_demands.put(profileId, new Demand(root.goalId(), root.revision(), intent, now + SIGNAL_TTL, sequence));
			if (_signals != null) { _signals.submit(profileId, new org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal(SIGNAL_SOURCE, sequence, PhantomActivityState.ACTIVE, SIGNAL_TTL)); }
		}
	}
	/** Only an accepted finite child requests native context; the scheduler still applies its capacity and admission policy. */
	public boolean requiresNativeContext(long profileId, long rootId, long rootRevision)
	{
		synchronized (_monitor)
		{
			final var demand = _demands.get(profileId); final long now = System.currentTimeMillis();
			return _state == State.RUNNING && _executionOwned.test(profileId) && demand != null && demand.until > now && _actionAllowed.test(profileId) && PhantomJourneyLifetime.alive(demand.intent, now)
				&& (rootId == 0 || demand.rootId == rootId && demand.rootRevision == rootRevision);
		}
	}
	@Override public Set<Long> acceptedProfiles() { synchronized (_monitor) { return Set.copyOf(_demands.keySet()); } }
	private void releaseDemand(long profileId)
	{
		synchronized (_monitor) { final var demand = _demands.remove(profileId); if (demand != null && _signals != null) { _signals.withdraw(profileId, SIGNAL_SOURCE, demand.sequence); } }
	}
	void finished(long profileId) { cleanup(profileId); releaseDemand(profileId); }
	void releaseFarm(long profileId, PhantomGoal intent) { _releaseFarm.test(profileId, intent.deadlineEpochMillis()); }
	void interrupted(long profileId, PhantomGoal root)
	{
		final Demand demand;
		final Travel travel;
		synchronized (_monitor)
		{
			demand = _demands.get(profileId);
			if (demand == null || demand.rootId != root.goalId() || demand.rootRevision != root.revision() || _active.contains(profileId)) { return; }
			travel = _travels.get(profileId);
			if (travel != null && (travel.request().returnOnly() || travel.goalId() != root.goalId() || travel.goalRevision() != root.revision())) { return; }
			_travels.remove(profileId);
			releaseDemand(profileId);
		}
		releaseTravel(profileId, travel);
		releaseFarm(profileId, demand.intent);
	}
	public void deferAutomaticWhen(BiPredicate<Long, PhantomGoal> predicate)
	{
		synchronized (_monitor) { if (_state != State.NEW || _automatic == null) { throw new IllegalStateException("Life priority must be bound before start."); } _automatic.deferWhen(predicate); }
	}
	public Optional<PhantomGoal> automaticIntent(long profileId) { return _automatic == null ? Optional.empty() : _automatic.intent(profileId); }
	public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionCheckpoint executionCheckpoint(long profileId, boolean recovery, long now)
	{
		if (_automatic == null) { throw new IllegalStateException("Learning checkpoint requires its installed autonomous owner."); }
		return _automatic.executionCheckpoint(profileId, root(profileId), recovery, now);
	}
	public void executionCheckpointCommitted(long profileId) { if (_automatic != null) { _automatic.executionCheckpointCommitted(profileId); } }
	public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness prepareExecutionYield(long profileId, long now)
	{
		synchronized (_monitor)
		{
			if (_active.contains(profileId)) { return executionWait("learning.execution.wait_handler", now); }
		}
		final Player player;
		try (var observation = _materialization.tryAcquireObservation(profileId).orElse(null))
		{
			player = observation == null ? null : observation.player();
			if (player != null && player.hasPendingOwnedStore()) { return executionWait("learning.execution.wait_owned_store", now); }
		}
		if (player != null) { beforeStore(profileId, player); }
		else
		{
			synchronized (_monitor) { if (_travels.containsKey(profileId)) { return executionWait("learning.execution.wait_native_cleanup", now); } }
			releaseDemand(profileId);
		}
		return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness(true, "learning.execution.checkpoint_ready", now);
	}
	private static org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness executionWait(String reason, long now)
	{ return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness(false, reason, Math.addExact(now, 1000)); }

	public boolean start()
	{
		synchronized (_monitor)
		{
			if (_state != State.NEW) { return false; }
			final var snapshot = _knowledge.get().snapshot();
			_trainers = snapshot.spawnFactsByNpc().entrySet().stream().filter(entry -> { final var npc = NpcData.getInstance().getTemplate(entry.getKey()); return npc != null && "Trainer".equals(npc.getType()); }).flatMap(entry -> entry.getValue().stream()).filter(spawn -> spawn.pointKind() == SpawnPointKind.EXACT && spawn.instanceId() == 0 && spawn.amount() > 0).toList();
			if (_trainers.isEmpty() || _trainers.size() > 4096) { throw new IllegalStateException("Learning requires bounded authoritative Trainer spawns."); }
			_knowledgeHash = snapshot.combinedHash();
			_state = State.RUNNING;
			return true;
		}
	}

	public void registerCandidates(PhantomCandidateRegistry registry)
	{
		if (_automatic != null) { _automatic.registerCandidates(registry); }
		registry.register(new PhantomDecisionCandidate(CANDIDATE, Set.of(GOAL_TYPE), Set.of(PhantomActivityState.ACTIVE), List.of(), List.of(new PhantomWeightedConsideration("score.learning.journey", 1, context -> new PhantomConsideration.Evaluation(request(context.goal()).isPresent() ? 1000 : 0, "learning.explicit"))), 1000, context ->
		{
			final var step = new PhantomPlanStep(0, ACTION, context.goal().target(), Map.of(), 60_000, 10, "learning.advance");
			return new PhantomPlan(context.decisionSequence(), context.goal().goalId(), CANDIDATE, List.of(step), 60_000, context.logicalNowNanos());
		}));
	}

	public void registerHandlers(PhantomStepHandlerRegistry registry)
	{
		if (_automatic != null) { _automatic.registerHandlers(registry); }
		registry.register(ACTION, context -> advance(context.profileId(), context.goal(), context.cancellationToken(), context.logicalNowNanos()));
	}

	public PhantomStepResult advance(long profileId, PhantomGoal goal, PhantomCancellationToken token, long now)
	{
		return advanceIntent(profileId, goal, goal, token, now);
	}

	PhantomStepResult advanceIntent(long profileId, PhantomGoal goal, PhantomGoal intent, PhantomCancellationToken token, long now)
	{
		return advanceIntent(profileId, goal, intent, token, now, request(intent).orElse(null));
	}

	/** Shared native WALK only: the existing Career child remains its owner; no learning goal or skill operation is created. */
	public PhantomStepResult returnCareerToField(long profileId, PhantomGoal root, PhantomGoal intent, PhantomCancellationToken token, long now)
	{
		if (intent == null || root == null || root.status() != PhantomGoalStatus.ACTIVE || !org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec.GOAL_TYPE.equals(root.goalType()) || !java.util.Objects.equals(root.subject(), intent.subject()) || !"class.transfer".equals(intent.goalType()) || !"career.autonomous".equals(intent.purposeKey()) || !PhantomJourneyLifetime.alive(intent, System.currentTimeMillis())) { return fail("career.return.intent_invalid"); }
		if (PhantomJourneyLifetime.paused(intent)) { return retry("career.return.paused"); }
		final Request request;
		try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null) { return retry("career.return.actor_pending"); }
			final var values = intent.constraints(); final int classId = lease.player().getActiveClass();
			if (!values.keySet().containsAll(Set.of("field.x", "field.y", "field.z", "class.index"))) { return fail("career.return.binding_invalid"); }
			if (values.getOrDefault("class.from", -1L) != classId && values.getOrDefault("class.to", -1L) != classId) { return fail("career.return.class_changed"); }
			final var field = new PhantomNavigationPoint(Math.toIntExact(values.get("field.x")), Math.toIntExact(values.get("field.y")), Math.toIntExact(values.get("field.z")), 0);
			request = new Request(classId, Math.toIntExact(values.get("class.index")), 0, 0, field, true);
		}
		catch (IllegalArgumentException | ArithmeticException invalid) { return fail("career.return.binding_invalid"); }
		return advanceIntent(profileId, root, intent, token, now, request);
	}

	private PhantomStepResult advanceIntent(long profileId, PhantomGoal goal, PhantomGoal intent, PhantomCancellationToken token, long now, Request request)
	{
		if (profileId <= 0 || now < 0) { return fail("learning.request.invalid"); }
		synchronized (_monitor) { if (_state != State.RUNNING || _active.size() >= LIMIT || !_active.add(profileId)) { return retry("learning.busy"); } }
		try
		{
			if (token.isCancelled())
			{
				if (token.yieldRequested()) { return retry("learning.execution.yield_requested"); }
				cleanup(profileId); return PhantomStepResult.of(Type.CANCELLED, "learning.cancelled");
			}
			if (request == null || !current(profileId, goal)) { cleanup(profileId); return fail("learning.goal.stale"); }
			if (!_executionOwned.test(profileId) || !_actionAllowed.test(profileId)) { cleanup(profileId); return retry("learning.owner.busy"); }
			if (!_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { cleanup(profileId); return fail("learning.knowledge.changed"); }
			final var acquired = _materialization.tryAcquireAction(profileId);
			if (acquired.isEmpty()) { return retry("learning.actor.unavailable"); }
			try (var lease = acquired.orElseThrow())
			{
				final Player player = lease.player();
				if (!intent.equals(goal) && (!(request.returnOnly() ? "career.autonomous" : "learning.autonomous").equals(intent.purposeKey()) || intent.goalId() != goal.goalId() || intent.constraints().getOrDefault("owner.revision", -1L) != goal.revision() || intent.constraints().getOrDefault("owner.object", -1L) != player.getObjectId())) { cleanup(profileId); return fail("learning.intent.owner_changed"); }
				if (player.getActiveClass() != request.classId() || player.getClassIndex() != request.classIndex() || player.getLearningClass().getId() != request.classId() || player.getInstanceId() != 0) { cleanup(profileId); return fail("learning.class_or_instance.changed"); }
				if (player.isAlikeDead()) { cleanup(profileId); return retry("learning.actor.recovery_pending"); }
				if (player.isInParty() || player.isInCombat() || player.isAttackingNow() || player.isCastingNow() || player.isCastingSimultaneouslyNow() || player.isChangingClass() || player.isMounted() || player.isTransformed() || player.hasPendingOwnedStore() || player.isTeleporting()) { cleanup(profileId); return retry("learning.actor.busy"); }
				final boolean returning = request.returnOnly() || PhantomJourneyLifetime.returningFailure(intent) || player.getSkillLevel(request.skillId()) >= request.skillLevel();
				if (returning && player.calculateDistance3D(request.field().x(), request.field().y(), request.field().z()) <= _navigation.arrivalRadius())
				{
					cleanup(profileId);
					if (player.isInsideZone(ZoneId.PEACE) && !PhantomNativeTravelActions.safePreparationTown(player)) { return fail("learning.field.peace"); }
					return PhantomStepResult.of(Type.COMPLETE_GOAL, PhantomNativeTravelActions.safePreparationTown(player) ? "learning.base.returned" : "learning.field.returned");
				}
				Travel travel;
				synchronized (_monitor) { travel = _travels.get(profileId); }
				if (travel != null && (travel.actor() != player || travel.goalId() != goal.goalId() || travel.goalRevision() != goal.revision() || !travel.request().equals(request) || travel.returning() != returning)) { cleanup(profileId); travel = null; }
				if (travel == null)
				{
					if (player.isMoving()) { return retry("learning.foreign_movement"); }
					if (!returning && !intent.equals(goal) && (_automatic == null || _automatic.requiredSp(player, request) < 0)) { return fail("learning.lesson.unavailable"); }
					final List<SpawnFact> trainerOptions = returning ? List.of() : _trainers.stream().filter(spawn -> NpcData.getInstance().getTemplate(spawn.npcId()).canTeach(player.getLearningClass())).sorted(Comparator.comparingDouble((SpawnFact spawn) -> player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z())).thenComparingInt(SpawnFact::npcId)).distinct().limit(3).toList();
					if (!returning && trainerOptions.isEmpty()) { return fail("learning.trainer.unsupported"); }
					final var trainerApproach = returning ? null : trainerApproach(trainerOptions, 0, spawn -> approaches(player, spawn));
					if (!returning && trainerApproach == null) { return fail("learning.trainer.no_approach"); }
					final SpawnFact trainer = returning ? null : trainerOptions.get(trainerApproach.index());
					final var field = returning ? returnDestination(request.field()).orElse(null) : null;
					if (returning && field == null) { return fail("learning.field.floor_unavailable"); }
					final var destinations = returning ? List.of(field) : trainerApproach.points();
					if (destinations.isEmpty()) { return fail("learning.trainer.no_approach"); }
					final long remaining = PhantomJourneyLifetime.remaining(intent, System.currentTimeMillis());
					final long budget = Math.min(remaining, walkingBudgetMillis(player.calculateDistance3D(destinations.getFirst().x(), destinations.getFirst().y(), destinations.getFirst().z()), player.getMoveSpeed()));
					travel = new Travel(player, goal.goalId(), goal.revision(), request, returning, trainer == null ? 0 : trainer.npcId(), destinations, 0, now + TimeUnit.MILLISECONDS.toNanos(Math.max(1, budget)), 0, null, 0, trainerOptions, returning ? 0 : trainerApproach.index(), 0, null, Set.of(), false);
					if (!put(profileId, travel)) { return retry("learning.capacity"); }
				}
				if (now >= travel.deadlineNanos()) { cleanup(profileId); return fail("learning.route.deadline"); }
				if (!returning)
				{
					final int npcId = travel.trainerNpcId();
					final Npc trainer = World.getInstance().getVisibleObjects(player, Npc.class).stream().filter(npc -> npc instanceof Trainer && npc.getId() == npcId && npc.getInstanceId() == 0 && npc.isSpawned() && !npc.isAlikeDead() && npc.canInteract(player)).min(Comparator.comparingDouble((Npc value) -> player.calculateDistance3D(value))).orElse(null);
					if (trainer != null)
					{
						cleanup(profileId);
						if (cancelled(intent, request, player, token) || !current(profileId, goal) || !_executionOwned.test(profileId) || !_actionAllowed.test(profileId)) { return PhantomStepResult.of(Type.CANCELLED, "learning.cancelled"); }
						if (!trainer.getTemplate().canTeach(player.getLearningClass())) { return fail("learning.trainer.unsupported"); }
						final long requiredSp = intent.equals(goal) ? 0 : _automatic == null ? -1 : _automatic.requiredSp(player, request);
						if (requiredSp < 0) { return fail("learning.lesson.unavailable"); }
						if (player.getTarget() != trainer) { trainer.onAction(player, false); }
						trainer.onAction(player);
						if (!current(profileId, goal) || !_executionOwned.test(profileId) || !_actionAllowed.test(profileId)) { return PhantomStepResult.of(Type.CANCELLED, "learning.cancelled"); }
						final int nextRank = Math.min(request.skillLevel(), Math.max(1, player.getSkillLevel(request.skillId()) + 1));
						if (!intent.equals(goal) && nextRank != request.skillLevel()) { return fail("learning.lesson.rank_changed"); }
						final var result = _progression.learnClassSkill(new LearnSkillRequest(profileId, trainer.getObjectId(), AcquireKind.CLASS, request.skillId(), nextRank,
							() -> cancelled(intent, request, player, token) || player.getSp() < requiredSp || !trainer.isSpawned() || trainer.isAlikeDead() || !trainer.canInteract(player)));
						if (_state == State.RUNNING && _craftRecipes != null && switch (result.status()) { case SUCCESS, IDEMPOTENT -> true; default -> false; }) { _craftRecipes.catchUp(profileId); }
						return switch (result.status())
						{
							case SUCCESS, IDEMPOTENT -> retry("learning.skill.committed");
							case OPERATION_IN_PROGRESS, ACTOR_NOT_MATERIALIZED, ACTOR_STATE_REJECTED, TRAINER_REQUIRED -> retry("learning.native.busy");
							case CANCELLED -> PhantomStepResult.of(Type.CANCELLED, "learning.cancelled");
							default -> fail("learning.rejected." + result.status().name().toLowerCase(java.util.Locale.ROOT));
						};
					}
				}
				if (travel.requestId() == 0)
				{
					final var origin = new PhantomNavigationPoint(player.getX(), player.getY(), player.getZ(), 0);
					final var destinations = localDestinations(travel);
					if (travel.segmentAttempt() >= destinations.size()) { return alternative(profileId, travel, "learning.route.no_local_approach"); }
					final var leg = new PhantomNavigationRequest(profileId, origin, destinations.get(travel.segmentAttempt()), now, travel.deadlineNanos(), 50_000);
					final var submission = request.returnOnly() ? _navigation.submitWalkCorridor(leg) : _navigation.submitLearningWalk(leg, travel.blocked());
					if (submission.status() == PhantomNavigationService.SubmissionStatus.REJECTED) { return retry("learning.navigation.busy"); }
					final var immediate = submission.immediateResult();
					if (immediate != null) { _navigation.consume(submission.requestId()); }
					if (immediate != null && !verified(immediate)) { return routeFailure(profileId, travel, immediate); }
					final Travel submitted = travel.route(submission.requestId(), immediate == null ? null : immediate.route());
					if (!put(profileId, submitted)) { _navigation.cancel(profileId, submission.requestId()); return PhantomStepResult.of(Type.CANCELLED, "learning.stopping"); }
					return retry("learning.navigation.requested");
				}
				if (travel.route() == null)
				{
					final var route = _navigation.consume(travel.requestId());
					if (route.isEmpty())
					{
						if (_navigation.find(travel.requestId()).filter(value -> value.profileId() == profileId).isPresent()) { return retry("learning.navigation.pending"); }
						cleanup(profileId); return fail("learning.navigation.lost");
					}
					final var result = route.orElseThrow();
					if (result.profileId() != profileId || result.requestId() != travel.requestId()) { cleanup(profileId); return fail("learning.navigation.stale"); }
					if (!verified(result)) { return routeFailure(profileId, travel, result); }
					put(profileId, travel.route(travel.requestId(), result.route()));
					return retry("learning.navigation.ready");
				}
				final var waypoint = travel.route().waypoints().get(travel.waypoint());
				final var position = PhantomNativeTravelActions.point(player);
				if (position.distanceTo(waypoint) <= _navigation.arrivalRadius())
				{
					PhantomNativeTravelActions.cancelWalk(travel.issuedWalk());
					_navigation.progressTracker().cancel(profileId, travel.requestId());
					if (travel.waypoint() + 1 >= travel.route().waypoints().size())
					{
						if (position.distanceTo(travel.destination()) > _navigation.arrivalRadius())
						{
							if (position.distanceTo(travel.destination()) >= travel.route().origin().distanceTo(travel.destination()))
							{ return alternative(profileId, travel, "learning.route.no_progress"); }
							put(profileId, travel.localArrived()); return retry("learning.navigation.local_arrived");
						}
						// Contact and the exact field were checked above. Never reset to the same nearest point.
						return alternative(profileId, travel, returning ? "learning.field.out_of_range" : "learning.trainer.no_contact");
					}
					put(profileId, travel.next()); return retry("learning.navigation.waypoint");
				}
				if (cancelled(intent, request, player, token) || !current(profileId, goal) || !_executionOwned.test(profileId) || !_actionAllowed.test(profileId))
				{
					if (token.yieldRequested() && current(profileId, goal)) { return retry("learning.execution.yield_requested"); }
					cleanup(profileId); return PhantomStepResult.of(Type.CANCELLED, "learning.cancelled");
				}
				if (!travel.tracking())
				{
					final var start = travel.waypoint() == 0 ? travel.route().origin() : travel.route().waypoints().get(travel.waypoint() - 1);
					if (position.distanceTo(start) > _navigation.arrivalRadius()) { cleanup(profileId); return fail("learning.navigation.stale"); }
					final var leg = new PhantomNavigationRoute(travel.route().mode(), start, waypoint, List.of(waypoint), travel.route().geodataCapability(), now, false, 1, _navigation.policy().maximumRouteDistance());
					if (_navigation.progressTracker().begin(profileId, travel.requestId(), leg, now).status() != BeginStatus.TRACKING)
					{ cleanup(profileId); return fail("learning.navigation.progress_busy"); }
					travel = travel.track();
					if (!put(profileId, travel)) { releaseTravel(profileId, travel); return PhantomStepResult.of(Type.CANCELLED, "learning.stopping"); }
				}
				final var progress = _navigation.progressTracker().observe(profileId, travel.requestId(), position, now).status();
				if (progress == ProgressStatus.STALE) { cleanup(profileId); return fail("learning.navigation.stale"); }
				if (progress == ProgressStatus.STUCK || progress == ProgressStatus.TIMEOUT)
				{ return stalled(profileId, travel, new Edge(position, waypoint)); }
				if (!player.isMoving() && !player.isMovementDisabled() && (travel.issuedWalk() == null || progress == ProgressStatus.PROGRESS))
				{
					if (!_navigation.canWalkNow(position, waypoint) || travel.blocked().contains(new Edge(position, waypoint)))
					{ return stalled(profileId, travel, new Edge(position, waypoint)); }
					final PhantomNativeTravelActions.OwnedWalk issued;
					synchronized (_monitor)
					{
						if (_state != State.RUNNING || _travels.get(profileId) != travel || token.isCancelled() || player.isMoving() || !position.equals(PhantomNativeTravelActions.point(player))) { return retry("learning.navigation.interrupted"); }
						player.getAI().setIntention(Intention.MOVE_TO, new Location(waypoint.x(), waypoint.y(), waypoint.z()));
						issued = PhantomNativeTravelActions.captureWalk(player);
						if (issued != null) { _travels.put(profileId, travel.walk(issued)); }
					}
					if (issued == null && !player.isMoving()) { return stalled(profileId, travel, new Edge(position, waypoint)); }
				}
				return retry(returning ? "learning.field.moving" : "learning.trainer.moving");
			}
		}
		finally { synchronized (_monitor) { _active.remove(profileId); } }
	}

	/** No JDBC here: the existing Decision token supplies in-flight goal authority inside the SP transaction. */
	private boolean cancelled(PhantomGoal goal, Request request, Player player, PhantomCancellationToken token)
	{
		return _state != State.RUNNING || token.isCancelled() || !PhantomJourneyLifetime.alive(goal, System.currentTimeMillis()) || PhantomJourneyLifetime.paused(goal) || player.getActiveClass() != request.classId() || player.getClassIndex() != request.classIndex() || player.getLearningClass().getId() != request.classId() || player.getInstanceId() != 0 || player.isInParty() || player.isAlikeDead() || player.hasPendingOwnedStore() || player.isTeleporting();
	}

	private boolean current(long profileId, PhantomGoal goal) { return _goals.load(profileId).map(stored -> stored.goal().equals(goal)).orElse(false); }

	/** Native feet can be interpolated between geo heights; retain XY and the existing arrival tolerance. */
	private Optional<PhantomNavigationPoint> returnDestination(PhantomNavigationPoint field)
	{
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(field.x(), field.y())) { return Optional.empty(); }
		final int z = geo.getHeight(field.x(), field.y(), field.z());
		if (Math.abs((long) z - field.z()) > _navigation.arrivalRadius()) { return Optional.empty(); }
		return Optional.of(new PhantomNavigationPoint(field.x(), field.y(), z, field.instanceId()));
	}

	/** NPC centers can be blocked; every alternative still needs the shared native route verdict. */
	private static List<PhantomNavigationPoint> approaches(Player player, SpawnFact trainer)
	{
		final var geo = GeoEngine.getInstance();
		final List<PhantomNavigationPoint> points = new ArrayList<>();
		for (int radius : new int[] {0,64,112})
		{
			for (int direction = 0; direction < (radius == 0 ? 1 : 8); direction++)
			{
				final double angle = direction * Math.PI / 4;
				final int x = trainer.x() + (int) Math.round(radius * Math.cos(angle)), y = trainer.y() + (int) Math.round(radius * Math.sin(angle));
				if (!geo.hasGeo(x,y)) { continue; }
				final int z = geo.getHeight(x,y,trainer.z());
				final double distance = Math.sqrt(Math.pow(x-trainer.x(),2)+Math.pow(y-trainer.y(),2)+Math.pow(z-trainer.z(),2));
				if (distance >= Npc.INTERACTION_DISTANCE) { continue; }
				final var point = new PhantomNavigationPoint(x,y,z,0);
				if (!points.contains(point)) { points.add(point); }
			}
		}
		points.sort(Comparator.comparingDouble((PhantomNavigationPoint point)->player.calculateDistance3D(point.x(),point.y(),point.z())).thenComparingInt(PhantomNavigationPoint::x).thenComparingInt(PhantomNavigationPoint::y));
		return List.copyOf(points);
	}

	static record TrainerApproach(int index, List<PhantomNavigationPoint> points)
	{
		TrainerApproach { points = List.copyOf(points); }
	}

	/** Select only within the existing three-trainer pool; every point still requires Navigation proof. */
	static TrainerApproach trainerApproach(List<SpawnFact> trainers, int first, java.util.function.Function<SpawnFact, List<PhantomNavigationPoint>> approaches)
	{
		if (first < 0 || first > trainers.size() || trainers.size() > 3) { throw new IllegalArgumentException("Invalid bounded trainer selection."); }
		for (int index = first; index < trainers.size(); index++)
		{
			final var points = approaches.apply(trainers.get(index));
			if (!points.isEmpty()) { return new TrainerApproach(index, points); }
		}
		return null;
	}

	private PhantomStepResult routeFailure(long profileId, Travel travel, PhantomNavigationResult result)
	{
		if (result.status() == PhantomNavigationResult.Status.COOLDOWN)
		{
			return replaceLeg(profileId, travel.route(0, null), "learning.navigation.cooldown");
		}
		final String reason = "learning.route." + result.status().name().toLowerCase(java.util.Locale.ROOT);
		if (result.status() == PhantomNavigationResult.Status.NO_PATH || result.status() == PhantomNavigationResult.Status.ROUTE_OBSTRUCTED || result.status() == PhantomNavigationResult.Status.ROUTE_BUDGET_EXCEEDED)
		{
			if (travel.segmentAttempt() + 1 < localDestinations(travel).size())
			{
				return replaceLeg(profileId, travel.nextSegment(), "learning.navigation.local_replan");
			}
			return alternative(profileId, travel, reason);
		}
		cleanup(profileId);
		return fail(reason);
	}

	private PhantomStepResult stalled(long profileId, Travel travel, Edge edge)
	{
		if (!travel.request().returnOnly() && travel.blocked().size() < 16 && !travel.blocked().contains(edge))
		{
			releaseTravel(profileId, travel);
			return replaceLeg(profileId, travel.exclude(edge), "learning.navigation.detour");
		}
		return alternative(profileId, travel, "learning.route.no_progress");
	}

	private PhantomStepResult alternative(long profileId, Travel travel, String reason)
	{
		releaseTravel(profileId, travel);
		if (!travel.returning())
		{
			if (travel.destinationIndex() + 1 < travel.destinations().size())
			{
				return replaceLeg(profileId, travel.nextDestination(), "learning.trainer.replan");
			}
			final var alternative = trainerApproach(travel.trainerOptions(), travel.trainerIndex() + 1, spawn -> approaches(travel.actor(), spawn));
			if (alternative != null) { return replaceLeg(profileId, travel.nextTrainer(alternative), "learning.trainer.alternative"); }
		}
		synchronized (_monitor) { _travels.remove(profileId, travel); }
		return fail(reason);
	}

	private PhantomStepResult replaceLeg(long profileId, Travel next, String reason)
	{
		return put(profileId, next) ? retry(reason) : PhantomStepResult.of(Type.CANCELLED, "learning.stopping");
	}
	private boolean put(long profileId, Travel travel) { synchronized (_monitor) { if (_state != State.RUNNING || _travels.size() >= LIMIT && !_travels.containsKey(profileId)) { return false; } _travels.put(profileId, travel); return true; } }
	private void cleanup(long profileId)
	{
		final Travel removed; synchronized (_monitor) { removed = _travels.remove(profileId); }
		releaseTravel(profileId, removed);
	}
	private void releaseTravel(long profileId, Travel removed)
	{
		if (removed == null) { return; }
		PhantomNativeTravelActions.cancelWalk(removed.issuedWalk());
		if (removed.requestId() > 0)
		{
			_navigation.progressTracker().cancel(profileId, removed.requestId());
			_navigation.cancel(profileId, removed.requestId());
			_navigation.consume(removed.requestId());
		}
	}
	/** Suspend only the physical return owned by this exact durable career child. */
	public void suspendCareerReturn(long profileId, PhantomGoal intent)
	{
		final Travel removed;
		synchronized (_monitor)
		{
			final var travel = _travels.get(profileId);
			if (travel == null || !travel.request().returnOnly() || travel.goalId() != intent.goalId() || travel.goalRevision() != intent.constraints().getOrDefault("owner.revision", -1L)
				|| travel.actor().getObjectId() != intent.constraints().getOrDefault("owner.object", -1L)) { return; }
			removed = _travels.remove(profileId);
		}
		releaseTravel(profileId, removed);
	}
	private static boolean verified(PhantomNavigationResult result) { return result.route() != null && result.status() != PhantomNavigationResult.Status.DIRECT_UNVERIFIED_NO_GEODATA && !result.route().waypoints().isEmpty(); }
	private static PhantomStepResult retry(String reason) { return PhantomStepResult.retry(500, reason); }
	private static PhantomStepResult fail(String reason) { return PhantomStepResult.of(Type.FAIL_GOAL, reason); }

	public void beginStop()
	{
		final List<Map.Entry<Long, Travel>> owned;
		synchronized (_monitor) { if (_state == State.STOPPED) { return; } _state = State.STOPPING; owned = new ArrayList<>(_travels.entrySet()); _travels.clear(); }
		for (var entry : owned) { releaseTravel(entry.getKey(), entry.getValue()); }
		final List<Long> demands; synchronized (_monitor) { demands = List.copyOf(_demands.keySet()); } demands.forEach(this::releaseDemand);
		if (_automatic != null) { _automatic.clear(); }
	}

	public boolean finishStop() { beginStop(); synchronized (_monitor) { if (!_active.isEmpty()) { return false; } _state = State.STOPPED; return true; } }

	/** Durable intent binds the exact class/index and a normal-world return anchor. */
	public static Optional<Request> request(PhantomGoal goal)
	{
		final long now = System.currentTimeMillis();
		return PhantomJourneyLifetime.alive(goal, now) && goal.deadlineEpochMillis() <= now + TimeUnit.MINUTES.toMillis(30) ? decodeRequest(goal) : Optional.empty();
	}

	static boolean validChild(PhantomGoal goal)
	{
		return "learning.autonomous".equals(goal.purposeKey()) && goal.constraints().containsKey("owner.object")
			&& PhantomJourneyLifetime.valid(goal) && decodeRequest(goal).isPresent();
	}

	private static Optional<Request> decodeRequest(PhantomGoal goal)
	{
		if (!GOAL_TYPE.equals(goal.goalType()) || goal.target() == null || !"skill".equals(goal.target().namespace()) || !validConstraints(goal)) { return Optional.empty(); }
		try
		{
			final String[] skill = goal.target().key().split(":", -1);
			if (skill.length != 2) { return Optional.empty(); }
			final var values = goal.constraints();
			return Optional.of(new Request(Math.toIntExact(values.get("class.id")), Math.toIntExact(values.get("class.index")), Integer.parseInt(skill[0]), Integer.parseInt(skill[1]), new PhantomNavigationPoint(Math.toIntExact(values.get("field.x")), Math.toIntExact(values.get("field.y")), Math.toIntExact(values.get("field.z")), Math.toIntExact(values.get("field.instance")))));
		}
		catch (IllegalArgumentException | ArithmeticException exception) { return Optional.empty(); }
	}

	private static boolean validConstraints(PhantomGoal goal)
	{
		if (goal.constraints().keySet().equals(CONSTRAINTS)) { return true; }
		final var expected = new HashSet<>(CONSTRAINTS);
		expected.addAll(Set.of("owner.revision", "owner.object", "retry.after"));
		if (goal.constraints().keySet().containsAll(PhantomJourneyLifetime.KEYS)) { expected.addAll(PhantomJourneyLifetime.KEYS); }
		if (goal.constraints().containsKey("journey.return")) { if (goal.status() != PhantomGoalStatus.FAILED || goal.constraints().get("journey.return") < 1 || goal.constraints().get("journey.return") > 2) { return false; } expected.add("journey.return"); }
		if (goal.constraints().containsKey("retry.count"))
		{
			final long count = goal.constraints().get("retry.count");
			if (count < 0 || count > 4) { return false; }
			expected.add("retry.count");
		}
		if (goal.constraints().containsKey("route.context")) { expected.add("route.context"); }
		return "learning.autonomous".equals(goal.purposeKey()) && goal.constraints().keySet().equals(expected) && goal.constraints().get("owner.revision") >= 0 && goal.constraints().get("owner.object") > 0 && goal.constraints().get("retry.after") >= 0;
	}

	boolean atField(PhantomGoal intent, Player player)
	{
		final var values = intent.constraints();
		return player.getInstanceId() == 0 && player.calculateDistance3D(values.get("field.x").intValue(), values.get("field.y").intValue(), values.get("field.z").intValue()) <= _navigation.arrivalRadius();
	}

	/** Compensation is a separate bounded return of a FAILED episode, never another paid attempt or a PASS conversion. */
	Optional<PhantomGoal> failedReturnOffer(PhantomGoal failed, Player player)
	{
		if (failed.status() != PhantomGoalStatus.FAILED || failed.constraints().getOrDefault("journey.return", 0L) != 0 || !validChild(failed) || failed.constraints().get("owner.object") != player.getObjectId()
			|| player.isAlikeDead() || player.getInstanceId() != 0 || player.isInParty() || failed.constraints().get("class.id") != player.getActiveClass() || failed.constraints().get("class.index") != player.getClassIndex()) { return Optional.empty(); }
		final double distance = player.calculateDistance3D(failed.constraints().get("field.x").intValue(), failed.constraints().get("field.y").intValue(), failed.constraints().get("field.z").intValue());
		if (distance <= _navigation.arrivalRadius()) { return Optional.empty(); }
		final long now = System.currentTimeMillis(); final var values = new java.util.LinkedHashMap<>(failed.constraints());
		PhantomJourneyLifetime.KEYS.forEach(values::remove); values.put("journey.return", 1L);
		final var recovery = new PhantomGoal(failed.goalId(), failed.goalType(), PhantomGoalStatus.FAILED, failed.subject(), failed.target(), failed.requiredAmount(), failed.currentAmount(), failed.acquisitionMethod(), failed.validSources(), failed.selectedAnchor(), failed.purposeKey(), failed.priority(), failed.riskBudget(), failed.expenseBudget(), now + walkingBudgetMillis(distance, player.getMoveSpeed()), values, failed.reasonKey(), Math.addExact(failed.revision(), 1), failed.payloadText());
		return Optional.of(PhantomJourneyLifetime.start(recovery, now));
	}

	long roundTripBudgetMillis(Player player, long minimum)
	{
		final double distance = _trainers.stream().filter(spawn -> NpcData.getInstance().getTemplate(spawn.npcId()).canTeach(player.getLearningClass())).mapToDouble(spawn -> player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z())).min().orElse(0);
		return Math.min(TimeUnit.MINUTES.toMillis(30), Math.max(minimum, 2 * walkingBudgetMillis(distance, player.getMoveSpeed()) + 60_000));
	}

	/** Stable across restart/root revisions and SP earnings; native route inputs may reopen a failed trip. */
	long routeContext(Player player, PhantomGoal root)
	{
		final String text = "native-walk2:" + _knowledgeHash + ':' + _navigation.policy() + ':' + root.selectedAnchor() + ':' + player.getActiveClass() + ':' + player.getClassIndex() + ':' + player.getMoveSpeed();
		long hash = 0xcbf29ce484222325L;
		for (int i = 0; i < text.length(); i++) { hash = (hash ^ text.charAt(i)) * 0x100000001b3L; }
		return hash;
	}

	/** Failure memory belongs to the existing durable intent, not an in-memory retry timer. */
	public static boolean unchangedRouteFailure(PhantomGoal goal, long context)
	{
		return goal != null && goal.status() == PhantomGoalStatus.FAILED && goal.constraints().containsKey("route.context") && goal.constraints().get("route.context") == context
			&& Set.of("learning.route.no_path", "learning.route.route_budget_exceeded", "learning.route.no_local_approach", "learning.route.deadline", "learning.trainer.unsupported", "learning.trainer.no_approach").contains(goal.reasonKey());
	}

	/** Two traversals of the straight distance allow a bounded detour; each native local leg also costs decision/arrival work. */
	public static long walkingBudgetMillis(double distance, double runSpeed)
	{
		if (!Double.isFinite(distance) || distance < 0 || !Double.isFinite(runSpeed) || runSpeed <= 0) { throw new IllegalArgumentException("Invalid native journey distance or speed."); }
		return Math.min(TimeUnit.MINUTES.toMillis(30), Math.max(30_000, (long) Math.ceil(2000 * distance / runSpeed) + 5000L * (long) Math.ceil(distance / 3000) + 30_000));
	}

	@Override public void beforeMaterialize(long profileId, int objectId) { }
	@Override public void afterPlayerLoad(long profileId, Player player) { }
	@Override public void materializeSucceeded(long profileId, int objectId) { if (_state == State.RUNNING && _craftRecipes != null && _actionAllowed.test(profileId)) { _craftRecipes.catchUp(profileId); } }
	@Override public void materializeAborted(long profileId, int objectId) { }
	@Override public void beforeStore(long profileId, Player player)
	{
		cleanup(profileId); releaseDemand(profileId);
		final var root = root(profileId); if (_automatic != null && root != null) { _automatic.pause(profileId, root, player); }
	}
	@Override public void afterStore(long profileId, Player player) { }
	private record Demand(long rootId, long rootRevision, PhantomGoal intent, long until, long sequence) { }

	public record Request(int classId, int classIndex, int skillId, int skillLevel, PhantomNavigationPoint field, boolean returnOnly)
	{
		public Request(int classId, int classIndex, int skillId, int skillLevel, PhantomNavigationPoint field) { this(classId, classIndex, skillId, skillLevel, field, false); }
		public Request
		{
			if (PlayerClass.getPlayerClass(classId) == null || classIndex < 0 || classIndex > 3 || (returnOnly ? skillId != 0 || skillLevel != 0 : skillId <= 0 || skillLevel <= 0 || skillLevel > 65535) || field == null || field.instanceId() != 0 || field.x() < -1_000_000 || field.x() > 1_000_000 || field.y() < -1_000_000 || field.y() > 1_000_000 || field.z() < -32768 || field.z() > 32767) { throw new IllegalArgumentException("Invalid class-bound learning journey."); }
		}
	}

	/** Same bounded native WALK pattern as class journeys; original trip deadline and fee checks stay intact. */
	private List<PhantomNavigationPoint> localDestinations(Travel travel)
	{
		return PhantomNativeTravelActions.localWalkDestinations(PhantomNativeTravelActions.point(travel.actor()), travel.destination(), _navigation.policy().maximumLocalStraightDistance());
	}

	record Travel(Player actor, long goalId, long goalRevision, Request request, boolean returning, int trainerNpcId,
		List<PhantomNavigationPoint> destinations, int destinationIndex, long deadlineNanos, long requestId, PhantomNavigationRoute route, int waypoint,
		List<SpawnFact> trainerOptions, int trainerIndex, int segmentAttempt, PhantomNativeTravelActions.OwnedWalk issuedWalk, Set<Edge> blocked, boolean tracking)
	{
		private PhantomNavigationPoint destination() { return destinations.get(destinationIndex); }
		private Travel route(long id, PhantomNavigationRoute path) { return leg(id, path, 0, segmentAttempt, null, blocked, false); }
		private Travel next() { return leg(requestId, route, waypoint + 1, segmentAttempt, null, blocked, false); }
		private Travel nextSegment() { return leg(0, null, 0, segmentAttempt + 1, null, blocked, false); }
		private Travel localArrived() { return leg(0, null, 0, 0, null, blocked, false); }
		private Travel track() { return leg(requestId, route, waypoint, segmentAttempt, null, blocked, true); }
		private Travel walk(PhantomNativeTravelActions.OwnedWalk issued) { return leg(requestId, route, waypoint, segmentAttempt, issued, blocked, true); }
		private Travel exclude(Edge edge)
		{
			final var excluded = new HashSet<>(blocked);
			excluded.add(edge);
			return leg(0, null, 0, 0, null, Set.copyOf(excluded), false);
		}
		private Travel leg(long id, PhantomNavigationRoute path, int index, int attempt, PhantomNativeTravelActions.OwnedWalk issued, Set<Edge> exclusions, boolean started)
		{
			return new Travel(actor, goalId, goalRevision, request, returning, trainerNpcId, destinations, destinationIndex, deadlineNanos, id, path, index, trainerOptions, trainerIndex, attempt, issued, exclusions, started);
		}
		private Travel nextDestination() { return approach(trainerIndex, destinations, destinationIndex + 1); }
		Travel nextTrainer(TrainerApproach alternative) { return approach(alternative.index(), alternative.points(), 0); }
		private Travel approach(int trainer, List<PhantomNavigationPoint> points, int index)
		{
			return new Travel(actor, goalId, goalRevision, request, false, trainerOptions.get(trainer).npcId(), points, index, deadlineNanos, 0, null, 0, trainerOptions, trainer, 0, null, blocked, false);
		}
	}

	private enum State { NEW, RUNNING, STOPPING, STOPPED }
}
