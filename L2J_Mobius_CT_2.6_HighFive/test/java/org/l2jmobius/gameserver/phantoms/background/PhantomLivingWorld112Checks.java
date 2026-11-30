/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.background;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.*;
import org.l2jmobius.gameserver.phantoms.decision.*;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomLivingWorld112Knowledge;
import org.l2jmobius.gameserver.phantoms.topology.*;

/** Production planner regressions without a database, native actors or rewards. */
public final class PhantomLivingWorld112Checks
{
	private static void check(boolean value, String reason) { if (!value) { throw new AssertionError("TASK112_" + reason); } }
	private static PhantomBackgroundState state()
	{
		return new PhantomBackgroundState(State.READY, new Identity(5, 50, 0, 44, 1), new Progress(3, 367, 14, 0),
			new Vitals(101, 186, 53, 53, 0, 0), new Position(0, 1, 2, 3, 0, "anchor"),
			new CombatFacts(ModelKind.MELEE, 10, 10, 10, 10, 300, 300, 1, 1, 1, 1, 0, 1, 1, 1, 1), Loadout.none(),
			new InventoryFacts(List.of(57), List.of(), "unchanged", 0, 1_000_000, 0, 100), List.of(), new Clock(123, 0, 0), Receipt.empty(), new Hashes("k", "t", "p", "c"));
	}
	private record Fixture(PhantomHistoricalBackgroundPlanner planner, java.util.concurrent.atomic.AtomicBoolean valid, java.util.concurrent.atomic.AtomicInteger probes) {}
	private static Fixture fixture()
	{
		final var knowledge = PhantomLivingWorld112Knowledge.query();
		final var valid = new java.util.concurrent.atomic.AtomicBoolean();
		final var probes = new java.util.concurrent.atomic.AtomicInteger();
		final var backend = new PhantomTopologyValidationBackend()
		{
			@Override public int mapRegionLocId(int x, int y) { return 0; }
			@Override public Optional<NpcFact> npc(int id) { return Optional.of(new NpcFact(id, "Monster", true)); }
			@Override public List<SpawnFact> spawns(int id, int limit) { return List.of(new SpawnFact(id, new PhantomTopologyPoint(1, 2, 3, 0))); }
			@Override public Optional<DoorFact> door(int id) { return Optional.empty(); }
			@Override public DoorState doorState(int id) { return DoorState.MISSING; }
			@Override public boolean sourceExists(String path) { return path.equals("fixture"); }
		};
		final var point = new PhantomTopologyPoint(1, 2, 3, 0);
		final var node = new PhantomTopologyNode("field", PhantomTopologyNodeKind.FARMING_AREA, 0, PhantomTopologyArea.pointRadius(point, 100), null, List.of(), List.of("fixture"));
		final var anchor = new PhantomTopologyAnchor("anchor", PhantomTopologyAnchorRole.FARMING, node.id(), point, 20001, null, 0, List.of(), List.of("fixture"));
		final var topology = new PhantomTopologyQuery(PhantomTopologySnapshot.create(1, "living112", 1, 1, List.of(node), List.of(anchor), List.of(), backend, PhantomTopologyPolicy.productionDefaults()), backend, new PhantomTopologyMetrics());
		final var authority = new PhantomBackgroundAuthority()
		{
			@Override public Hashes hashes() { return state().hashes(); }
			@Override public boolean viableTarget(PlanningCombat combat, int npcId) { probes.incrementAndGet(); return valid.get(); }
			@Override public PhantomBackgroundState capture(long id, Player player, PhantomGoal goal, PhantomBackgroundState previous) { throw new AssertionError("No capture"); }
			@Override public boolean matchesRuntime(Player player, PhantomBackgroundState value) { throw new AssertionError("No actor"); }
			@Override public FarmInput farmInput(PhantomBackgroundState value, PhantomBackgroundGoalSpec goal) { throw new AssertionError("No rewards"); }
			@Override public TravelAdvance advanceTravel(PhantomBackgroundState value, PhantomBackgroundGoalSpec goal, long budget) { throw new AssertionError("No travel"); }
			@Override public Optional<Position> canonicalRecoveryPosition(int x, int y, int z, int instance, int heading) { throw new AssertionError("No recovery"); }
			@Override public List<AutoGetSkill> autoGetSkills(Identity identity, int level) { throw new AssertionError("No grants"); }
		};
		return new Fixture(new PhantomHistoricalBackgroundPlanner(knowledge, topology, authority), valid, probes);
	}
	private static PhantomGoal idle()
	{
		return idle(5);
	}
	private static PhantomGoal idle(long profileId)
	{
		final var owner = new PhantomDomainRef("profile", Long.toString(profileId));
		return new PhantomGoal(55, PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE, PhantomGoalStatus.ACTIVE, owner, owner, 1, 0,
			"background.idle", List.of(), new PhantomDomainRef("topology.anchor", "anchor"), "background.history", 500, 0, 0, 0, Map.of(), "planner.target_or_route.absent", 7);
	}
	private static PhantomBackgroundCatchupState catchup(Fixture f, long from, long to)
	{
		final var generation = f.planner().generation();
		return new PhantomBackgroundCatchupState(PhantomBackgroundCatchupState.Status.RUNNING, "request112", 11211201, from, to, from, 4, 0, 7,
			generation.knowledgeGeneration(), generation.topologyGeneration(), 55, 7, "stable", 1, state().hashes(), "");
	}
	private static PhantomHistoricalBackgroundPlanner.Result reconsider(Fixture f, PhantomBackgroundCatchupState cursor, boolean accepted)
	{
		return PhantomHistoricalBackgroundService.reconsiderHistorical(f.planner(), 5, state(), idle(), cursor, () -> accepted);
	}
	private static void stableAndWake()
	{
		final var f = fixture();
		check(f.planner().remainsSuitable(state(), idle()), "CANONICAL_IDLE_REJECTED_AS_FARM");
		var cursor = catchup(f, 0, 1100);
		final var codec = new PhantomBackgroundCatchupStateCodec();
		for (int minute = 0; minute < 1000; minute++)
		{
			if (minute == 500) { cursor = codec.decode(codec.encode(cursor)); }
			final var result = reconsider(f, cursor, false);
			check(result.ready() && result.goal().equals(idle()) && result.planIdentity().equals("stable"), "IDLE_REVISION_OR_PLAN_CHURN");
			cursor = cursor.advanceTo(cursor.cursorEpochMinute() + 1);
		}
		check(cursor.cursorEpochMinute() == 1000 && cursor.planOrdinal() == 4 && cursor.goalRevision() == 7, "CURSOR_OR_ORDINAL_RESET");
		check(f.probes().get() > 0 && f.probes().get() <= 17, "UNBOUNDED_OR_PERMANENT_IDLE");
		final int probes = f.probes().get();
		f.valid().set(true);
		PhantomHistoricalBackgroundPlanner.Result wake = null;
		for (int minute = 0; minute < 60; minute++)
		{
			cursor = codec.decode(codec.encode(cursor));
			wake = reconsider(f, cursor, false);
			if (PhantomBackgroundGoalSpec.GOAL_TYPE.equals(wake.goal().goalType())) { break; }
			cursor = cursor.advanceTo(cursor.cursorEpochMinute() + 1);
		}
		check(wake != null && PhantomBackgroundGoalSpec.GOAL_TYPE.equals(wake.goal().goalType()) && wake.goal().goalId() == 55 && wake.goal().revision() == 8, "IDLE_NEVER_WOKE");
		check(f.probes().get() == probes + 1 && cursor.cursorEpochMinute() <= 1060, "WAKE_SEARCH_BUDGET");
		System.out.println("PASS IDLE_1000_MIN_NO_TARGET cursor=0->1000 revision=7->7 ordinal=4->4 goalWrites=0 searches=" + probes + "; codecRestart=500; WAKE cursor=" + cursor.cursorEpochMinute() + " revision=8");
	}
	private static void fences()
	{
		final var f = fixture(); final var due = catchup(f, 5, 65);
		check(!reconsider(f, due, true).ready() && f.probes().get() == 0, "ACCEPTED_OWNER_REPLANNED");
		check(!PhantomHistoricalBackgroundService.reconsiderHistorical(f.planner(), 6, state(), idle(), due, () -> false).ready(), "FOREIGN_PROFILE_HELD");
		check(!PhantomHistoricalBackgroundService.reconsiderHistorical(f.planner(), 5, state(), idle(6), due, () -> false).ready(), "FOREIGN_IDLE_ROOT_ADOPTED");
		check(!PhantomHistoricalBackgroundService.reconsiderHistorical(f.planner(), 5, state(), idle().withStatus(PhantomGoalStatus.COMPLETED), due, () -> false).ready(), "TERMINAL_GOAL_HELD");
		check(!reconsider(f, due.failed("STOP"), false).ready(), "STOP_OR_FAILED_CURSOR_HELD");
		check(!reconsider(f, due.withPlan(55, 8, 5, "new", 1, 1), false).ready(), "STALE_GOAL_REVISION_HELD");
		check(!reconsider(f, due.withPlan(55, 7, 4, "stable", 2, 1), false).ready(), "STALE_KNOWLEDGE_HELD");
		check(!PhantomHistoricalBackgroundService.canResumeGeneration(due, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(1, 2, state().hashes())), "TOPOLOGY_ONLY_RECOVERY_FALSE_SUCCESS");
		check(!PhantomHistoricalBackgroundService.canResumeGeneration(due, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(2, 1, state().hashes())), "KNOWLEDGE_ONLY_RECOVERY_FALSE_SUCCESS");
		check(!f.planner().remainsVisibleSuitable(state(), idle(), new PhantomTopologyPoint(1, 2, 3, 0)), "IDLE_BECAME_VISIBLE_FARM");
		for (String reason : List.of("catchup.replan.prerequisite_changed", "catchup.replan.generation_changed"))
		{
			check(PhantomHistoricalBackgroundService.historicalPlanningFailureStatus(reason) == PhantomHistoricalBackgroundService.ResultStatusCode.RETRY, "TRANSIENT_RELOAD_BECOMES_TERMINAL");
		}
		System.out.println("PASS stale goal/generation, foreign profile, terminal/STOP, accepted intent and visible farm fences; no interval is committed by planning");
	}
	private static void loadBound(int profiles, int minutes)
	{
		final var f = fixture(); final var base = state();
		final var states = new PhantomBackgroundState[profiles]; final var goals = new PhantomGoal[profiles]; final var cursors = new PhantomBackgroundCatchupState[profiles];
		for (int index = 0; index < states.length; index++)
		{
			final long id = index + 1;
			states[index] = new PhantomBackgroundState(base.state(), new Identity(id, 1000000 + index, 0, 44, 1), base.progress(), base.vitals(), base.position(), base.combat(), base.loadout(), base.inventory(), base.autoGetSkills(), base.clock(), base.receipt(), base.hashes());
			goals[index] = idle(id); cursors[index] = catchup(f, 0, minutes);
		}
		final long start = System.nanoTime(); final int threads = java.lang.management.ManagementFactory.getThreadMXBean().getThreadCount();
		for (int minute = 0; minute < minutes; minute++)
		{
			for (int index = 0; index < states.length; index++)
			{
				final var result = PhantomHistoricalBackgroundService.reconsiderHistorical(f.planner(), index + 1, states[index], goals[index], cursors[index], () -> false);
				check(result.ready() && result.goal().equals(goals[index]), "LOAD_IDLE_CHURN");
				cursors[index] = cursors[index].advanceTo(minute + 1);
				if (minute == minutes / 2) { final var codec = new PhantomBackgroundCatchupStateCodec(); cursors[index] = codec.decode(codec.encode(cursors[index])); }
			}
		}
		check(f.probes().get() >= profiles * (minutes / 60) && f.probes().get() <= profiles * ((minutes / 60) + 1), "LOAD_SEARCH_BOUND");
		System.out.println("PASS LOAD_BOUND identities=" + profiles + " virtualMinutes=" + minutes + " planningCalls=" + profiles * minutes + " goalChanges=0 authorityProbes=" + f.probes().get() + " elapsedMs=" + (System.nanoTime() - start) / 1000000 + " threadDelta=" + (java.lang.management.ManagementFactory.getThreadMXBean().getThreadCount() - threads) + "; planner-stage-only; no Player/DB");
	}
	public static void main(String[] args)
	{
		if (args.length == 1 && args[0].equals("--paid-travel121")) { paidTravel121(); return; }
		if (args.length == 1 && args[0].equals("--recovery121")) { recoveryAdmission121(); return; }
		if (args.length == 1 && args[0].equals("--idle-handoff121")) { idleHandoff121(); return; }
		if (args.length == 1 && args[0].equals("--idle-transaction018")) { idleTransaction018(); return; }
		if (args.length == 1 && args[0].equals("--farm-limit028")) { historicalFarmLimits028(); return; }
		stableAndWake(); fences(); loadBound(5000, 121); loadBound(32, 1441);
		System.out.println("TASK112_IDLE_PLANNING_PASS DB=0 ACTORS=0; transaction/native cursor persistence not simulated");
	}

	private static void historicalFarmLimits028()
	{
		final var base = state();
		final var target = new PhantomBackgroundModel.Target(20001, 3, true, 100, 0, 1, 1, 10, 10, 300, 300, 10, 5, List.of(), 0);
		final var reward = new PhantomBackgroundModel.RewardPolicy(9, 1, 1);
		final var death = new PhantomBackgroundModel.DeathPolicy()
		{
			@Override public double lossPercent(int level) { return 0; }
			@Override public double normalMonsterReductionMultiplier() { return 1; }
		};
		final var experience = new PhantomBackgroundModel.ExperienceTable()
		{
			@Override public long experienceForLevel(int level) { return 0; }
			@Override public int maximumLevel() { return 85; }
		};
		final var depleted = new PhantomBackgroundState(base.state(), base.identity(), base.progress(),
			new Vitals(101, 186, 0, 53, 0, 0), base.position(), base.combat(), new Loadout(1, 1, 0, 5, 0, 0, 0, 0),
			base.inventory(), base.autoGetSkills(), base.clock(), base.receipt(), base.hashes());
		final var timeLimited = base.after(base.progress(), base.vitals(), base.position(), base.inventory(), base.autoGetSkills(),
			new Clock(base.clock().rngState(), 0, PhantomBackgroundModel.MAX_ELAPSED_MILLIS - 1), base.receipt());
		final var model = new PhantomBackgroundModel();
		for (var input : Map.of("model.resource_reserve", depleted, "model.time_budget", timeLimited).entrySet())
		{
			final var request = new PhantomBackgroundModel.BatchRequest(input.getValue(), target, reward, death, experience, _ -> 3, false);
			final var blocked = model.evaluate(request);
			check(blocked.equals(model.evaluate(request)) && !blocked.mutated() && blocked.inventoryDelta().itemDeltas().isEmpty(),
				"028_ZERO_PROGRESS_WAS_NOT_REPRODUCIBLE");
			check(input.getKey().equals("model." + blocked.reason().name().toLowerCase(java.util.Locale.ROOT)), "028_WRONG_MODEL_REASON");
			check(PhantomHistoricalBackgroundService.isRecoverableFailure(input.getKey()), "028_NO_REPLAN:" + input.getKey());
		}
		check(!PhantomHistoricalBackgroundService.isRecoverableFailure("transaction.canonical_mismatch"), "028_UNKNOWN_WRITER_RELAXED");
		System.out.println("HISTORICAL_FARM_LIMITS_028_PASS; model and reason classification; DB=0; ACTORS=0");
	}

	private static void idleTransaction018()
	{
		final var fixture = fixture();
		final var canonical = state();
		final var first = catchup(fixture, 1, 15);
		final var last = first.advanceTo(2).advanceTo(3).advanceTo(4);
		final var end = last.advanceTo(5);
		final String hash = "a".repeat(64);
		final var start = new PhantomBackgroundCatchupState(first.status(), hash, first.deterministicSeed(), first.fromEpochMinute(),
			first.targetEpochMinute(), first.cursorEpochMinute(), first.planOrdinal(), first.intervalOrdinal(), first.generation(),
			first.knowledgeGeneration(), first.topologyGeneration(), first.goalId(), first.goalRevision(), hash, first.modelVersion(), first.authorityHashes(), "");
		final var equivalent = start.advanceTo(2).advanceTo(3).advanceTo(4).advanceTo(5);
		final var mutation = new PhantomBackgroundTransaction.CatchupMutation(start, 9, equivalent);
		final var identity = new PhantomBackgroundOperationKey.HistoricalIdentity(hash, start.generation(), last.intervalOrdinal(), last.cursorEpochMinute(), end.cursorEpochMinute(), hash);
		final var key = new PhantomBackgroundOperationKey(5, 50, 55, 7, 0, 0, PhantomBackgroundOperationKey.ActionKind.HISTORICAL_IDLE,
			0, canonical.position().committedAnchorId(), 1, canonical.hashes(), null, identity);
		final var command = new PhantomBackgroundTransaction.Command(canonical, idle(), key, canonical.progress(), canonical.vitals(),
			canonical.position(), canonical.clock(), Map.of(), canonical.autoGetSkills(), List.of(), null, mutation);
		check(command.catchup().nextState().equals(equivalent) && equivalent.intervalOrdinal() == end.intervalOrdinal()
			&& command.operationKey().digest().equals(key.digest()), "018_IDLE_RANGE_LOST_SEQUENTIAL_CURSOR_OR_FINAL_RECEIPT");
		check(start.advanceIdleTo(5).equals(equivalent), "018_IDLE_RANGE_DID_NOT_KEEP_ORDINAL");
		check(PhantomHistoricalBackgroundService.idleSpan(5, canonical, idle(), start, 16) == 4
			&& PhantomHistoricalBackgroundService.idleSpan(5, canonical, idle(), start, 2) == 2
			&& PhantomHistoricalBackgroundService.idleSpan(5, canonical, idle(), equivalent, 16) == 1
			&& PhantomHistoricalBackgroundService.idleSpan(5, canonical, idle(), catchup(fixture, 6, 8), 16) == 2
			&& PhantomHistoricalBackgroundService.idleSpan(5, canonical, idle(6), start, 16) == 1,
			"018_IDLE_RANGE_RECHECK_OR_BUDGET_BYPASSED");
		requireIdleRangeRejection(() -> new PhantomBackgroundTransaction.Command(canonical, idle(), key, canonical.progress(), canonical.vitals(),
			canonical.position(), canonical.clock(), Map.of(57, 1L), canonical.autoGetSkills(), List.of(), null, mutation));
		final var extended = new PhantomBackgroundTransaction.CatchupMutation(start, 9, start.advanceIdleTo(6));
		requireIdleRangeRejection(() -> new PhantomBackgroundTransaction.Command(canonical, idle(), key, canonical.progress(), canonical.vitals(),
			canonical.position(), canonical.clock(), Map.of(), canonical.autoGetSkills(), List.of(), null, extended));
		final var farmKey = new PhantomBackgroundOperationKey(5, 50, 55, 7, 0, 0, PhantomBackgroundOperationKey.ActionKind.HISTORICAL_FARM,
			20001, canonical.position().committedAnchorId(), 1, canonical.hashes(), null, identity);
		requireIdleRangeRejection(() -> new PhantomBackgroundTransaction.Command(canonical, idle(), farmKey, canonical.progress(), canonical.vitals(),
			canonical.position(), canonical.clock(), Map.of(), canonical.autoGetSkills(), List.of(), null, mutation));
		final var dead = canonical.after(canonical.progress(), new PhantomBackgroundState.Vitals(0, 100, 100, 100, 100, 100),
			canonical.position(), canonical.inventory(), canonical.autoGetSkills(), canonical.clock(), PhantomBackgroundState.Receipt.empty());
		final var deadKey = new PhantomBackgroundOperationKey(5, 50, 55, 7, 0, 0, PhantomBackgroundOperationKey.ActionKind.HISTORICAL_DEAD_IDLE,
			0, dead.position().committedAnchorId(), 1, dead.hashes(), null, identity);
		final var deadCommand = new PhantomBackgroundTransaction.Command(dead, idle(), deadKey, dead.progress(), dead.vitals(),
			dead.position(), dead.clock(), Map.of(), dead.autoGetSkills(), List.of(), null, mutation);
		check(deadCommand.catchup().span() == 4 && deadCommand.catchup().nextState().equals(equivalent)
			&& PhantomHistoricalBackgroundService.idleSpan(5, dead, idle(), start, 2) == 2
			&& PhantomHistoricalBackgroundService.idleSpan(5, dead, idle(), catchup(fixture, 6, 8), 16) == 2,
			"DEAD_IDLE_027 lost sequential receipt, worker budget or exact window end");
		requireIdleRangeRejection(() -> new PhantomBackgroundTransaction.Command(dead, idle(), deadKey, dead.progress(), dead.vitals(),
			dead.position(), dead.clock(), Map.of(57, 1L), dead.autoGetSkills(), List.of(), null, mutation));
		requireIdleRangeRejection(() -> new PhantomBackgroundTransaction.Command(dead, idle(), deadKey, dead.progress(), canonical.vitals(),
			dead.position(), dead.clock(), Map.of(), dead.autoGetSkills(), List.of(), null, mutation));
		System.out.println("TASK018_IDLE_TRANSACTION_RANGE_PASS exactOrdinal=true recheck=true budget=true effectsRejected=true DB0");
	}

	private static void requireIdleRangeRejection(Runnable command)
	{
		try { command.run(); }
		catch (IllegalArgumentException expected) { return; }
		throw new AssertionError("TASK112_018_UNSAFE_IDLE_RANGE_ADMITTED");
	}
	private static void paidTravel121()
	{
		final var base = state();
		final var paid = new PhantomBackgroundAuthority.TravelAdvance(PhantomBackgroundAuthority.TravelAdvance.Status.ARRIVED,
			base.position(), base.clock(), "leg.508c6f61d235328d874037cf", 29000);
		check(PhantomBackgroundService.travelRequiresNative(paid, null), "121_PAID_TRAVEL_SUBMITTED_TO_ZERO_DELTA_POLICY");
		check(!PhantomBackgroundService.travelRequiresNative(new PhantomBackgroundAuthority.TravelAdvance(
			PhantomBackgroundAuthority.TravelAdvance.Status.ARRIVED, base.position(), base.clock(), "walk", 0), null), "121_FREE_WALK_REQUIRES_NATIVE");
		for (var status : PhantomBackgroundAuthority.TravelAdvance.Status.values())
		{
			if (status == PhantomBackgroundAuthority.TravelAdvance.Status.ARRIVED || status == PhantomBackgroundAuthority.TravelAdvance.Status.PARTIAL) { continue; }
			check(!PhantomBackgroundService.travelRequiresNative(new PhantomBackgroundAuthority.TravelAdvance(status, base.position(), base.clock(), "leg.closed", 29000), null), "121_REFUSED_TRAVEL_REQUIRES_NATIVE");
		}
		final var running = catchup(fixture(), 500, 515);
		final var failed = running.failed("transaction.state_conflict");
		final var codec = new PhantomBackgroundCatchupStateCodec();
		final var before = codec.encode(failed);
		check(PhantomBackgroundService.paidTravelConflictCandidate(failed), "121_PAID_CONFLICT_NOT_PROBED");
		final var generation = fixture().planner().generation();
		check(PhantomHistoricalBackgroundService.paidTravelConflictGenerationCurrent(failed, generation), "121_FAILED_PAID_CONFLICT_BLOCKED_BY_RUNNING_GENERATION_GATE");
		check(!PhantomHistoricalBackgroundService.paidTravelConflictGenerationCurrent(running, generation)
			&& !PhantomHistoricalBackgroundService.paidTravelConflictGenerationCurrent(failed, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(2, 1, base.hashes()))
			&& !PhantomHistoricalBackgroundService.paidTravelConflictGenerationCurrent(failed, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(1, 2, base.hashes()))
			&& !PhantomHistoricalBackgroundService.paidTravelConflictGenerationCurrent(failed, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(1, 1, new Hashes("changed", "t", "p", "c"))), "121_LEGACY_RUNNING_OR_STALE_GENERATION_ADMITTED");
		check(!PhantomBackgroundService.paidTravelConflictCandidate(running), "121_RUNNING_CLASSIFIED_LEGACY_FAILURE");
		for (String reason : List.of("transaction.item_conflict", "transaction.canonical_mismatch", "STOP", "catchup.authority.unsupported"))
		{
			check(!PhantomBackgroundService.paidTravelConflictCandidate(running.failed(reason)), "121_FOREIGN_FAILURE_PROBED");
		}
		check(!PhantomHistoricalBackgroundService.isRecoverableFailure(failed.failureReason())
			&& !PhantomHistoricalBackgroundService.requiresNativeMaterialization(failed.failureReason()), "121_GENERIC_STATE_CONFLICT_RELAXED");
		check(java.util.Arrays.equals(before, codec.encode(failed)), "121_FAILED_PAYLOAD_OR_DEBT_CHANGED");
		final var freshHashes = new Hashes("native12.knowledge", "t", "p", "c");
		final var freshGeneration = new PhantomHistoricalBackgroundPlanner.PlanningGeneration(1, 1, freshHashes);
		check(PhantomHistoricalBackgroundService.paidTravelKnowledgeRefreshEligible(failed, freshGeneration), "121_KNOWLEDGE_ONLY_PAID_PROOF_FENCED");
		check(!PhantomHistoricalBackgroundService.paidTravelKnowledgeRefreshEligible(failed, generation)
			&& !PhantomHistoricalBackgroundService.paidTravelKnowledgeRefreshEligible(running, freshGeneration), "121_NONSTALE_OR_RUNNING_REFRESHED");
		for (var unsafeHashes : List.of(new Hashes("k", "changed", "p", "c"), new Hashes("k", "t", "changed", "c"), new Hashes("k", "t", "p", "changed")))
		{
			check(!PhantomHistoricalBackgroundService.paidTravelKnowledgeRefreshEligible(failed, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(1, 1, unsafeHashes)), "121_NONKNOWLEDGE_DRIFT_ADMITTED");
		}
		check(!PhantomHistoricalBackgroundService.paidTravelKnowledgeRefreshEligible(failed, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(2, 1, freshHashes))
			&& !PhantomHistoricalBackgroundService.paidTravelKnowledgeRefreshEligible(failed, new PhantomHistoricalBackgroundPlanner.PlanningGeneration(1, 2, freshHashes)), "121_UNOWNED_GENERATION_REFRESHED");
		final var stateCodec = new PhantomBackgroundStateCodec(); final var originalBytes = stateCodec.encode(base);
		final var planning = PhantomBackgroundService.paidTravelPlanningState(base, freshHashes);
		check(planning != base && planning.hashes().equals(freshHashes) && java.util.Arrays.equals(originalBytes, stateCodec.encode(base)), "121_ROUTE_PREVIEW_MUTATED_ORIGINAL_PROOF");
		final var reconstructed = new PhantomBackgroundState(planning.state(), planning.identity(), planning.progress(), planning.vitals(), planning.position(),
			planning.combat(), planning.loadout(), planning.inventory(), planning.autoGetSkills(), planning.clock(), planning.receipt(), base.hashes());
		check(base.equals(reconstructed), "121_ROUTE_PREVIEW_CHANGED_GAMEPLAY_FACTS");
		final var renewed = failed.withPlan(failed.goalId(), failed.goalRevision() + 1, failed.planOrdinal() + 1, "paid.revalidated", 1, 1, freshHashes);
		check(renewed.status() == PhantomBackgroundCatchupState.Status.RUNNING && renewed.requestId().equals(failed.requestId())
			&& renewed.deterministicSeed() == failed.deterministicSeed() && renewed.fromEpochMinute() == failed.fromEpochMinute()
			&& renewed.targetEpochMinute() == failed.targetEpochMinute() && renewed.cursorEpochMinute() == failed.cursorEpochMinute()
			&& renewed.intervalOrdinal() == failed.intervalOrdinal() && renewed.generation() == failed.generation(), "121_PAID_CAS_REPLAN_ERASED_DEBT_OR_RNG");
		System.out.println("TASK121_PAID_TRAVEL_GATE_PASS native paid leg requires existing handoff; free/refused paths unchanged; DB0 World0");
	}

	private static void idleHandoff121()
	{
		final var before = catchup(fixture(), 500, 515);
		check(PhantomHistoricalBackgroundService.visibleIdleClaimAccepted(before.status(), () -> true), "121_RUNNING_IDLE_HANDOFF_REJECTED");
		check(!PhantomHistoricalBackgroundService.visibleIdleClaimAccepted(before.status(), () -> false), "121_RUNNING_IDLE_WITHOUT_OWNER_ADMITTED");
		for (var status : PhantomBackgroundCatchupState.Status.values())
		{
			if (status == PhantomBackgroundCatchupState.Status.RUNNING) { continue; }
			check(PhantomHistoricalBackgroundService.visibleIdleClaimAccepted(status, () -> { throw new AssertionError("Unneeded owner/SQL read"); }) == (status == PhantomBackgroundCatchupState.Status.COMPLETE), "121_PENDING_OR_FAILED_IDLE_ADMITTED");
		}
		final var replacement = before.withPlan(before.goalId(), before.goalRevision() + 1, before.planOrdinal() + 1, "visible.replan", before.knowledgeGeneration(), before.topologyGeneration());
		check(replacement.status() == before.status() && replacement.requestId().equals(before.requestId())
			&& replacement.fromEpochMinute() == before.fromEpochMinute() && replacement.targetEpochMinute() == before.targetEpochMinute()
			&& replacement.cursorEpochMinute() == before.cursorEpochMinute() && replacement.intervalOrdinal() == before.intervalOrdinal()
			&& replacement.deterministicSeed() == before.deterministicSeed() && replacement.generation() == before.generation(), "121_VISIBLE_REPLAN_ERASED_HISTORICAL_DEBT");
		System.out.println("TASK121_IDLE_HANDOFF_GATE_PASS running requires exact handoff; pending/failed rejected; COMPLETE skips owner query; real withPlan preserves debt; DB0 World0 NATIVE_NOT_PROVEN");
	}

	private static void recoveryAdmission121()
	{
		final var current = idle();
		final var revised = new PhantomGoal(current.goalId(), current.goalType(), current.status(), current.subject(), current.target(), current.requiredAmount(), current.currentAmount(), current.acquisitionMethod(), current.validSources(), current.selectedAnchor(), current.purposeKey(), current.priority(), current.riskBudget(), current.expenseBudget(), current.deadlineEpochMillis(), current.constraints(), current.reasonKey(), current.revision() + 1);
		check(PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, current, current), "121_CANONICAL_IDLE_DEATH_RECOVERY_REJECTED");
		check(!PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, idle(6), idle(6))
			&& !PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, current, idle(6))
			&& !PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, current, revised)
			&& !PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, current.withStatus(PhantomGoalStatus.COMPLETED), current.withStatus(PhantomGoalStatus.COMPLETED))
			&& !PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, null, null), "121_FOREIGN_STALE_TERMINAL_RECOVERY_ADMITTED");
		final var farm = new PhantomGoal(55, PhantomBackgroundGoalSpec.GOAL_TYPE, PhantomGoalStatus.ACTIVE, new PhantomDomainRef("profile", "5"), new PhantomDomainRef("npc", "20001"), 1, 0,
			"background.farm", List.of(new PhantomDomainRef("background.farm", "20001@anchor")), new PhantomDomainRef("topology.anchor", "anchor"), "background.farm", 500, 0, 0, 0, Map.of(), "farm.ready", 7);
		check(PhantomHistoricalBackgroundService.nativeRecoveryGoalAccepted(5, farm, farm), "121_FARM_RECOVERY_CHANGED");
		System.out.println("TASK121_RECOVERY_GATE_PASS canonical idle/farm; foreign/stale/terminal denied; DB0 ACTORS0 NATIVE_RESTART_NOT_PROVEN");
	}
}
