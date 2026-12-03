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

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.DeathPolicy;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.ExperienceTable;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.LevelForExperience;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.RewardPolicy;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Target;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.AutoGetSkill;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Hashes;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Position;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.Source;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery;

/**
 * Read-only authority boundary for canonical runtime facts and immutable loader
 * generations. Tests may replace it, but production mutations remain owned by
 * {@link PhantomBackgroundTransaction}.
 */
public interface PhantomBackgroundAuthority
{
	Hashes hashes();

	PhantomBackgroundState capture(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous);

	/** Native persistence is separate from simulation admission. Defaults never attest an unknown policy. */
	default NativeCapture captureOwnedNative(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous)
	{
		return new NativeCapture(capture(profileId, player, goal, previous), new PhantomNativeContext.Capture(player.getVitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN));
	}

	/** Optional only for legacy test authorities; production supplies native current-loadout facts. */
	default Optional<PlanningCombat> planningCombat(Player player) { return Optional.empty(); }

	default Optional<Target> planningTarget(int npcId) { return Optional.empty(); }
	default boolean viableTarget(PlanningCombat combat, int npcId) { return true; }
	/** Bounded durable role evidence; absence never attests native readiness. */
	default List<Integer> partyRoleSkillIds(PhantomBackgroundState state) { return List.of(); }
	default String potentialPartyRole(PhantomBackgroundState state, Map<Integer, Integer> learnedSkills) { return "pending.native_role"; }

	record PlanningCombat(PhantomBackgroundState.CombatFacts combat, PhantomBackgroundState.Vitals vitals, double requiredMp, int skillId, int skillLevel, org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics mechanics, int classId, int actorLevel)
	{
		public PlanningCombat(PhantomBackgroundState.CombatFacts combat, PhantomBackgroundState.Vitals vitals, double requiredMp) { this(combat, vitals, requiredMp, 0, 0, null, -1, 0); }
		public PlanningCombat(PhantomBackgroundState.CombatFacts combat, PhantomBackgroundState.Vitals vitals, double requiredMp, int skillId, int skillLevel, org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics mechanics) { this(combat, vitals, requiredMp, skillId, skillLevel, mechanics, -1, 0); }
		public PlanningCombat
		{
			Objects.requireNonNull(combat, "combat"); Objects.requireNonNull(vitals, "vitals");
			if (!Double.isFinite(requiredMp) || requiredMp < 0) { throw new IllegalArgumentException("Invalid native planning MP cost."); }
		}
		public org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics forTarget(Target target) { return org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.targetBound(mechanics, actorLevel, target.level()); }
		public boolean viable(Target target) { return mechanics == null ? skillId == 0 && PhantomBackgroundModel.viableEncounter(combat, vitals, requiredMp, target) : forTarget(target) != null && PhantomBackgroundModel.castEncounter(combat, vitals, requiredMp, target, forTarget(target), List.of()).viable(); }
		public static PlanningCombat from(PhantomBackgroundState state) { return new PlanningCombat(state.combat(), state.vitals(), state.loadout().skillMpPerEncounter(), state.loadout().selectedSkillId(), state.loadout().selectedSkillLevel(), null, state.identity().activeClassId(), state.progress().level()); }
	}

	default NativeCapture captureOwnedNativeAcquisition(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous, int targetItemId)
	{
		return new NativeCapture(captureAcquisition(profileId, player, goal, previous, targetItemId), new PhantomNativeContext.Capture(player.getVitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN));
	}

	record NativeCapture(PhantomBackgroundState state, PhantomNativeContext.Capture context)
	{
		public NativeCapture { Objects.requireNonNull(state, "state"); Objects.requireNonNull(context, "context"); }
	}

	default PhantomNativeContext.Capture captureNativeContext(Player player)
	{
		return new PhantomNativeContext.Capture(player.getVitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN);
	}

	/** Reattestation of an immutable native snapshot must include its positional binding. */
	default PhantomNativeContext.Capture captureNativeContext(Player player, PhantomBackgroundState captured)
	{
		return captureNativeContext(player);
	}

	default PhantomBackgroundState captureAcquisition(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous, int targetItemId)
	{
		throw new UnsupportedOperationException("Acquisition background capture is unavailable.");
	}

	default PlanningSnapshot planningSnapshot(Player player)
	{
		throw new UnsupportedOperationException("Background planning snapshot is unavailable.");
	}

	boolean matchesRuntime(Player player, PhantomBackgroundState state);

	FarmInput farmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal);

	default FarmInputAttempt tryFarmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, Map<Integer, Integer> learnedSkills)
	{
		try
		{
			return FarmInputAttempt.ready(farmInput(state, goal, learnedSkills));
		}
		catch (RuntimeException exception)
		{
			return FarmInputAttempt.failed(FarmInputFailure.UNKNOWN, exception.getClass().getSimpleName());
		}
	}

	default List<Integer> ordinarySpoilSkillIds(int activeClassId)
	{
		return List.of();
	}

	default FarmInput farmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, Map<Integer, Integer> learnedSkills)
	{
		return farmInput(state, goal);
	}

	/** Complete producer catalog, never a rolled delta allowlist. */
	default OrdinaryInventoryProjection ordinaryInventoryProjection(PhantomBackgroundState state, PhantomGoal goal, FarmInput input, Map<Integer, Integer> learnedSkills)
	{
		final var spec = PhantomBackgroundGoalSpec.parse(goal);
		if (input.target().npcId() != spec.npcId() || !state.hashes().equals(hashes()))
		{
			throw new IllegalArgumentException("Ordinary inventory projection source changed.");
		}
		final var ids = new java.util.TreeSet<Integer>();
		input.target().drops().stream().filter(drop -> drop.disposition() == PhantomBackgroundModel.DropDisposition.ACQUIRE).forEach(drop -> ids.add(drop.itemId()));
		if (input.champions() != null)
		{
			input.champions().bonusDrops().filter(drop -> drop.disposition() == PhantomBackgroundModel.DropDisposition.ACQUIRE).forEach(drop -> ids.add(drop.itemId()));
		}
		if (state.loadout().shotItemId() > 0) { ids.add(state.loadout().shotItemId()); }
		if (state.loadout().summonResourceItemId() > 0) { ids.add(state.loadout().summonResourceItemId()); }
		if (!travelLegIds().isEmpty()) { ids.add(57); }
		return new OrdinaryInventoryProjection(this, state.identity(), goal, state.hashes(), topologyGeneration(), state.loadout(), learnedSkills, state.inventory().canonicalHash(), List.copyOf(ids));
	}

	record OrdinaryInventoryProjection(PhantomBackgroundAuthority authority, PhantomBackgroundState.Identity identity, PhantomGoal goal,
		Hashes hashes, long topologyGeneration, PhantomBackgroundState.Loadout loadout, Map<Integer, Integer> learnedSkills,
		String inventoryHash, List<Integer> requiredItemIds)
	{
		public OrdinaryInventoryProjection
		{
			Objects.requireNonNull(authority); Objects.requireNonNull(identity); Objects.requireNonNull(goal);
			Objects.requireNonNull(hashes); Objects.requireNonNull(loadout); Objects.requireNonNull(inventoryHash);
			learnedSkills = Map.copyOf(learnedSkills); requiredItemIds = List.copyOf(requiredItemIds);
			if (requiredItemIds.size() > PhantomBackgroundState.MAX_MUTABLE_ITEM_IDS
				|| !requiredItemIds.equals(requiredItemIds.stream().distinct().sorted().toList())
				|| requiredItemIds.stream().anyMatch(id -> id <= 0) || learnedSkills.size() > 8)
			{ throw new IllegalArgumentException("Invalid bounded ordinary inventory projection."); }
		}
	}
	default FarmInput acquisitionInput(PhantomBackgroundState state, Source source)
	{
		throw new UnsupportedOperationException("Acquisition background authority is unavailable.");
	}

	default FarmInput acquisitionInput(PhantomBackgroundState state, Source source, Map<Integer, Integer> learnedSkills)
	{
		return acquisitionInput(state, source);
	}

	TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis);

	/** Separate native proof. Legacy/test authorities never acquire an implicit offscreen permission. */
	default boolean offscreenOutdoorCandidate(PhantomTopologyQuery topology, String sourceAnchorId,
		org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.TargetFact target, String destinationAnchorId) { return false; }
	default String offscreenOutdoorRejection(PhantomTopologyQuery topology, String sourceAnchorId,
		org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.TargetFact target, String destinationAnchorId)
	{
		return offscreenOutdoorCandidate(topology, sourceAnchorId, target, destinationAnchorId) ? "" : "offscreen.unverified";
	}
	default long offscreenAdmissionGeneration() { return -1; }

	default TravelAdvance advanceOffscreenTravel(PhantomBackgroundState state, PhantomGoal goal, PhantomBackgroundOperationKey key,
		long elapsedBudgetMillis, PhantomBackgroundSimulationPolicy policy)
	{
		return new TravelAdvance(TravelAdvance.Status.NO_ROUTE, state.position(), state.clock(), "offscreen-outdoor");
	}

	default Optional<Position> offscreenDestination(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal) { return Optional.empty(); }

    /** Compatibility default: a policy alone does not manufacture an actual-origin route. */
    default TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis, long logicalEpochMinute, PhantomBackgroundSimulationPolicy policy)
    { return advanceTravel(state, goal, elapsedBudgetMillis, logicalEpochMinute); }
    default long topologyGeneration() { return -1; }
    default boolean canFarmAt(Position position, PhantomBackgroundGoalSpec goal) { return false; }
    default boolean canRestAt(Position position, PhantomBackgroundGoalSpec goal) { return false; }

	default TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis, long logicalEpochMinute)
	{
		return advanceTravel(state, goal, elapsedBudgetMillis);
	}

	/** Read-only floor evidence for a native ingress proposal; never movement or arrival authority. */
	default boolean nativeIngressPositionKnown(org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchor anchor, int heading) { return false; }

	default PhantomNormalGatekeeperTravel travelQuery(PhantomTopologyQuery topology)
	{
		return PhantomNormalGatekeeperTravel.empty(topology);
	}

	default List<String> travelLegIds()
	{
		return List.of();
	}

	Optional<Position> canonicalRecoveryPosition(int x, int y, int z, int instanceId, int heading);

	default TravelAdvance advanceAcquisitionTravel(PhantomBackgroundState state, Source source, long elapsedBudgetMillis)
	{
		throw new UnsupportedOperationException("Acquisition background travel is unavailable.");
	}

	List<AutoGetSkill> autoGetSkills(PhantomBackgroundState.Identity identity, int level);

	record PlanningSnapshot(int level, int activeClassId, String currentAnchorId, int shotItemId, int shotsPerEncounter, int summonNpcId, int summonResourceItemId, int summonResourcesPerEncounter)
	{
		public PlanningSnapshot
		{
			if ((level < 1) || (activeClassId < 0) || (currentAnchorId == null) || currentAnchorId.isBlank() || (shotItemId < 0) || (shotsPerEncounter < 0) || (summonNpcId < 0) || (summonResourceItemId < 0) || (summonResourcesPerEncounter < 0) || ((shotItemId == 0) != (shotsPerEncounter == 0)) || ((summonResourceItemId == 0) != (summonResourcesPerEncounter == 0)))
			{
				throw new IllegalArgumentException("Invalid Background planning snapshot.");
			}
		}
	}

	enum FarmInputFailure
	{
		NONE, AUTHORITY_STALE, POSITION_STALE, TARGET_STALE, RESOURCE_STALE, UNSUPPORTED_LOOT, UNKNOWN
	}

	record FarmInputAttempt(FarmInput input, FarmInputFailure failure, String reason)
	{
		public FarmInputAttempt
		{
			Objects.requireNonNull(failure, "failure");
			reason = Objects.requireNonNull(reason, "reason");
			if ((input != null) != (failure == FarmInputFailure.NONE)) { throw new IllegalArgumentException("Partially populated farm authority attempt."); }
		}

		public static FarmInputAttempt ready(FarmInput input) { return new FarmInputAttempt(Objects.requireNonNull(input), FarmInputFailure.NONE, "farm.ready"); }
		public static FarmInputAttempt failed(FarmInputFailure failure, String reason) { return new FarmInputAttempt(null, failure, reason); }
		public boolean successful() { return failure == FarmInputFailure.NONE; }
	}

	record FarmInput(Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, String topologyNodeId, int spawnCapacity, org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics mechanics, PhantomBackgroundChampionFarm.Tiers champions)
	{
		public FarmInput(Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, String topologyNodeId, int spawnCapacity, org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics mechanics)
		{ this(target, rewardPolicy, deathPolicy, experienceTable, levelForExperience, topologyNodeId, spawnCapacity, mechanics, null); }
		public FarmInput(Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, String topologyNodeId, int spawnCapacity)
		{ this(target, rewardPolicy, deathPolicy, experienceTable, levelForExperience, topologyNodeId, spawnCapacity, null); }
		public FarmInput
		{
			Objects.requireNonNull(target, "target");
			Objects.requireNonNull(rewardPolicy, "rewardPolicy");
			Objects.requireNonNull(deathPolicy, "deathPolicy");
			Objects.requireNonNull(experienceTable, "experienceTable");
			Objects.requireNonNull(levelForExperience, "levelForExperience");
			if ((topologyNodeId == null) || topologyNodeId.isBlank() || (spawnCapacity < 1))
			{
				throw new IllegalArgumentException("Invalid background farm authority input.");
			}
		}
	}

	record TravelAdvance(Status status, Position position, Clock clock, String edgeId, long feeAdena)
	{
		public TravelAdvance(Status status, Position position, Clock clock, String edgeId)
		{
			this(status, position, clock, edgeId, 0);
		}

		public TravelAdvance
		{
			Objects.requireNonNull(status, "status");
			Objects.requireNonNull(position, "position");
			Objects.requireNonNull(clock, "clock");
			edgeId = Objects.requireNonNullElse(edgeId, "");
			if (feeAdena < 0)
			{
				throw new IllegalArgumentException("Negative NORMAL GK fee.");
			}
		}

		public boolean mutated()
		{
			return status == Status.PARTIAL || status == Status.ARRIVED;
		}

		public enum Status
		{
			AT_DESTINATION,
			PARTIAL,
			ARRIVED,
			NO_ROUTE,
			EDGE_NOT_ELIGIBLE,
			EDGE_CLOSED,
			ANCHOR_MISMATCH,
			INSUFFICIENT_ADENA,
			UNSUPPORTED_CONDITION
		}
	}
}
