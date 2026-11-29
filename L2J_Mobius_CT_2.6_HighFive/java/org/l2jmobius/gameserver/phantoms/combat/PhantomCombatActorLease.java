/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionSkillKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionActorPosition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionUse;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpConsequenceSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpLinkedServitorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpLocalSupportSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ManorInventorySnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ExternalOwnedAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PlayableSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RespawnOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.QuestStateSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ShotOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.SiegeTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.TargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RaidTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ThreatObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.learning.LearningPolicy;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPvpSelection;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPvpSkill;

public interface PhantomCombatActorLease extends AutoCloseable
{
	default boolean executionValid() { return true; }

	record TacticalPotion(int objectId, int itemId, Skill effectSkill, long stock, double firstTickHp, double firstTickDelay) { }

	record TacticalWalk(PhantomNavigationPoint origin, PhantomNavigationPoint targetPosition, PhantomNavigationPoint destination,
		int targetObjectId, boolean pvp, boolean retreat, double seconds, double gapSeconds, double destinationRange)
	{
		public int settlementMillis(long combatPulseMillis)
		{
			// Execution tolerates a 25% duration drift and starts on the next combat pulse.
			return Double.isFinite(seconds) && seconds > 0 && seconds <= 5
				? (int) Math.ceil(seconds * 1250) + (int) combatPulseMillis : Integer.MAX_VALUE;
		}
	}

	record PartyControlEnemy(int objectId, long spawnGeneration, int protectedObjectId) { }

	record PartyDefensiveControl(SelectedSkill skill, List<Integer> roster, List<PartyControlEnemy> enemies, int settlementMillis)
	{
		public PartyDefensiveControl
		{
			final List<Integer> approvedRoster = List.copyOf(roster);
			final List<PartyControlEnemy> approvedEnemies = List.copyOf(enemies);
			if (skill == null || approvedRoster.size() < 2 || approvedRoster.size() > 9 || approvedEnemies.size() < 2 || approvedEnemies.size() > 8 || settlementMillis <= 0
				|| approvedRoster.stream().anyMatch(id -> id <= 0) || approvedRoster.stream().distinct().count() != approvedRoster.size()
				|| approvedEnemies.stream().map(PartyControlEnemy::objectId).distinct().count() != approvedEnemies.size()
				|| approvedEnemies.stream().anyMatch(enemy -> enemy.objectId() <= 0 || enemy.spawnGeneration() <= 0 || !approvedRoster.contains(enemy.protectedObjectId())))
			{
				throw new IllegalArgumentException("Invalid bounded Party control.");
			}
			roster = approvedRoster;
			enemies = approvedEnemies;
		}
	}

	default ActionOutcome castPartyDefensiveControl(PartyDefensiveControl action, int remainingMillis, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	record TacticalOffense(SelectedSkill skill, boolean waiting, boolean self, java.util.function.BooleanSupplier current, Runnable submitted,
		TacticalPotion potion, TacticalWalk walk,
		java.util.function.Function<java.util.function.Supplier<ActionOutcome>, ActionOutcome> observeCast)
	{
		public TacticalOffense(SelectedSkill skill, boolean waiting, boolean self, java.util.function.BooleanSupplier current, Runnable submitted)
		{
			this(skill, waiting, self, current, submitted, null, null, java.util.function.Supplier::get);
		}

		public TacticalOffense(SelectedSkill skill, boolean waiting, boolean self, java.util.function.BooleanSupplier current, Runnable submitted,
			TacticalPotion potion)
		{
			this(skill, waiting, self, current, submitted, potion, null, java.util.function.Supplier::get);
		}

		public TacticalOffense(SelectedSkill skill, boolean waiting, boolean self, java.util.function.BooleanSupplier current, Runnable submitted,
			TacticalPotion potion, TacticalWalk walk)
		{
			this(skill, waiting, self, current, submitted, potion, walk, java.util.function.Supplier::get);
		}
	}

	/** Advisory exact-rank choice; an admitted turn with no skill can attack or wait for reuse. */
	default TacticalOffense tacticalOffense(int opponentId, int targetObjectId, boolean pvp, PhantomCombatMode mode, boolean canSpendMp, boolean normalAttack)
	{
		return null;
	}

	default TacticalOffense tacticalRaidOffense(PhantomRaidCombatRequest request, boolean canSpendMp, boolean normalAttack)
	{
		return null;
	}

	default boolean raidSkillReady(PhantomRaidCombatRequest request, SelectedSkill skill)
	{
		return supportsSkill(skill, request.mode());
	}

	default ActionOutcome useRaidTacticalPotion(PhantomRaidCombatRequest request, TacticalPotion potion, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default ActionOutcome castRaidTacticalSelf(PhantomRaidCombatRequest request, SelectedSkill skill, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default void observeRaidAction() { }

	default boolean raidNativeEffectsPending()
	{
		return nativeCastPending();
	}

	default ShotOutcome activateRaidShot(PhantomRaidCombatRequest request)
	{
		return activateShot(request.mode());
	}

	default ActionOutcome maintainRaidSpacing(PhantomRaidCombatRequest request, SelectedSkill skill)
	{
		return maintainRangedSpacing(request.targetObjectId(), skill, request.mode());
	}

	default ActionOutcome castTacticalSelf(int targetObjectId, SelectedSkill skill, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default ActionOutcome useTacticalPotion(TacticalPotion potion, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default ActionOutcome useTacticalWalk(TacticalWalk walk, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}
	default boolean ownsTacticalWalk() { return false; }
	default org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Scope enterExecutionScope() { return null; }
	int MAX_ACQUISITION_INVENTORY_ITEM_IDS = 128;
	ActorSnapshot actorSnapshot();
	default boolean regroupReady() { return false; }
	default boolean partyWalkSafe(int x, int y, int z, int instanceId) { return false; }
	default org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.GatekeeperResult partyGatekeeper(
		org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg leg, int leaderObjectId,
		java.util.Set<Integer> roster, java.util.function.BooleanSupplier current) { return null; }

	default ActionOutcome regroupParty(org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef actor, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef leader,
		List<org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef> roster, List<org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef> majority, java.util.function.BooleanSupplier authority)
	{
		return ActionOutcome.REJECTED;
	}

	TargetSnapshot targetSnapshot(int targetObjectId);

	default RaidTargetSnapshot raidTargetSnapshot(int targetObjectId)
	{
		return null;
	}

	default int raidActorLevel()
	{
		return 0;
	}

	default PvpTargetSnapshot pvpTargetSnapshot(int targetObjectId)
	{
		return null;
	}

	/** 0 while native death handling is pending, -1 for a death without a player killer. */
	default int pvpDeathKillerObjectId(int targetObjectId)
	{
		return -1;
	}

	default PvpLinkedServitorSnapshot pvpLinkedServitorSnapshot(int ownerObjectId)
	{
		return null;
	}

	default int pvpTacticalTargetObjectId(int ownerObjectId, int maximumDistance)
	{
		final PvpTargetSnapshot owner = pvpTargetSnapshot(ownerObjectId);
		final PvpLinkedServitorSnapshot servitor = pvpLinkedServitorSnapshot(ownerObjectId);
		return servitor == null ? ownerObjectId : servitor.preferredTargetObjectId(actorSnapshot(), owner, maximumDistance);
	}

	default SiegeTargetSnapshot siegeTargetSnapshot(int targetObjectId, PhantomSiegeCombatRequest request)
	{
		return null;
	}


	default PvpLocalSupportSnapshot pvpLocalSupport(int targetObjectId, int limit)
	{
		return PvpLocalSupportSnapshot.empty(limit);
	}
	default int pvpLevel()
	{
		return 1;
	}

	default List<ThreatObservation> observedPlayerAttackers(int protectedObjectId, int limit)
	{
		return List.of();
	}

	default PvpConsequenceSnapshot pvpConsequences(int targetObjectId)
	{
		return null;
	}

	default List<CpPotionSnapshot> cpPotions()
	{
		return List.of();
	}

	default CpPotionUse useCpPotion(int itemObjectId, int itemId)
	{
		return null;
	}

	default boolean useHealingPotion() { return false; }

	/** Continue an owned native escape; ALREADY_OWNED means no pursuer remains. */
	default ActionOutcome retreatFrom(int targetObjectId)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome retreatFrom(int targetObjectId, java.util.function.BooleanSupplier learnedReturnAuthority)
	{
		return retreatFrom(targetObjectId);
	}

	default ActionOutcome retreatFrom(int targetObjectId, java.util.function.BooleanSupplier learnedReturnAuthority,
		TacticalWalk plannedWalk, java.util.function.BooleanSupplier directionCurrent)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default ActionOutcome startPvpReturn(long remainingNanos, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default PhantomLearnedEscape.Status pvpReturnStatus()
	{
		return PhantomLearnedEscape.Status.INTERRUPTED;
	}

	default AcquisitionTargetSnapshot acquisitionTargetSnapshot(int targetObjectId)
	{
		return null;
	}

	default List<AcquisitionTargetSnapshot> acquisitionTargets(int npcId, int limit, int maximumDistance)
	{
		return List.of();
	}

	default long acquisitionInventoryCount(int itemId)
	{
		return -1;
	}

	default Map<Integer, Long> acquisitionInventoryCounts(List<Integer> exactItemIds)
	{
		validateAcquisitionInventoryItemIds(exactItemIds);
		final Map<Integer, Long> result = new LinkedHashMap<>();
		for (int itemId : exactItemIds)
		{
			final long count = acquisitionInventoryCount(itemId);
			if (count < 0)
			{
				throw new IllegalStateException("Acquisition inventory count is unavailable.");
			}
			result.put(itemId, count);
		}
		return Map.copyOf(result);
	}

	static void validateAcquisitionInventoryItemIds(List<Integer> exactItemIds)
	{
		if ((exactItemIds == null) || exactItemIds.isEmpty() || (exactItemIds.size() > MAX_ACQUISITION_INVENTORY_ITEM_IDS) || exactItemIds.stream().anyMatch(itemId -> itemId == null || itemId <= 0) || !exactItemIds.equals(exactItemIds.stream().distinct().sorted().toList()))
		{
			throw new IllegalArgumentException("Acquisition inventory item IDs must be positive, unique, sorted and bounded.");
		}
	}

	default int acquisitionLevel()
	{
		return 0;
	}

	default AcquisitionActorPosition acquisitionPosition()
	{
		return null;
	}

	default int knownSkillLevel(int skillId)
	{
		return 0;
	}

	default ManorInventorySnapshot manorInventory(int seedItemId, int cropItemId, int harvesterItemId)
	{
		return null;
	}

	default ActionOutcome useExactSeed(int seedObjectId, int seedItemId, int targetObjectId)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome useExactHarvester(int harvesterObjectId, int harvesterItemId, int targetObjectId)
	{
		return ActionOutcome.REJECTED;
	}

	default QuestStateSnapshot questState(String questName, List<String> expectedVariables)
	{
		return null;
	}

	default PlayableSnapshot playableSnapshot(int objectId)
	{
		return null;
	}

	boolean supportsSkill(SelectedSkill skill, PhantomCombatMode mode);

	/** Capabilities proved by the actor's actual learned inventory. */
	default List<SelectedSkill> learnedPveSkills(PhantomCombatMode mode)
	{
		return List.of();
	}

	/** Detect casts queued after the actor snapshot and simultaneous native casts. */
	default boolean nativeCastPending()
	{
		return false;
	}

	/** Current PvE resources/reuse only; native spacing still owns the approach to cast range. */
	default boolean skillReady(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
	{
		return supportsSkill(skill, mode);
	}

	default boolean supportsNormalAttack(PhantomCombatMode mode)
	{
		return mode != PhantomCombatMode.RANGED_MAGIC;
	}

	default List<org.l2jmobius.gameserver.phantoms.learning.LearningPolicy.Candidate> learningCandidates(PhantomCombatRequest request, ActorSnapshot actor, TargetSnapshot target, List<SelectedSkill> skills)
	{
		return List.of();
	}

	default ActionOutcome castLearning(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode, org.l2jmobius.gameserver.phantoms.learning.LearningPolicy.Attempt attempt)
	{
		return cast(targetObjectId, skill, mode);
	}

	/** Uses this same actor owner for a bounded legal NPC spacing move, only between actions. */
	default ActionOutcome maintainRangedSpacing(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	/** Current learned single-target NPC aggression only; this observation never writes hate. */
	default Optional<SelectedSkill> npcAggroSkill(int targetObjectId)
	{
		return Optional.empty();
	}

	default ActionOutcome castNpcAggro(int targetObjectId, SelectedSkill skill)
	{
		return ActionOutcome.REJECTED;
	}

	/** The admitted raid owner supplies its exact encounter authority to NPC tactics. */
	default Optional<SelectedSkill> npcRaidAggroSkill(PhantomRaidCombatRequest request)
	{
		return npcAggroSkill(request.targetObjectId());
	}

	default ActionOutcome castNpcRaidAggro(PhantomRaidCombatRequest request, SelectedSkill skill)
	{
		return castNpcAggro(request.targetObjectId(), skill);
	}

	/** Current learned SELF defense under this exact admitted raid authority. */
	default Optional<SelectedSkill> npcRaidDefenseSkill(PhantomRaidCombatRequest request)
	{
		return Optional.empty();
	}

	default ActionOutcome castNpcRaidDefense(PhantomRaidCombatRequest request, SelectedSkill skill)
	{
		return ActionOutcome.REJECTED;
	}


	default boolean supportsPvpSkill(SelectedSkill skill, PhantomCombatMode mode)
	{
		return false;
	}

	/** Learned native actions in tactical order; observations never grant a skill. */
	default List<SelectedSkill> learnedPvpSkills(PhantomCombatMode mode, int limit) { return List.of(); }
	default List<StockPvpSkill> stockPvpSkills(
		PhantomCombatMode mode, int ownerObjectId, int tacticalTargetObjectId) { return List.of(); }
	/** Contextual preference only. Readiness and native dispatch validate the action independently. */
	default List<SelectedSkill> rankOffensiveSkills(int targetObjectId, boolean pvp, List<SelectedSkill> candidates) { return candidates; }

	default List<SelectedSkill> rankOffensiveSkills(int targetObjectId, boolean pvp, List<SelectedSkill> candidates, Map<SelectedSkill, Integer> areaCounts)
	{
		return rankOffensiveSkills(targetObjectId, pvp, candidates);
	}

	record PartyAreaChoice(SelectedSkill skill, int recipients, boolean damage, java.util.function.Function<Runnable, ActionOutcome> dispatch)
	{
	}

	default List<PartyAreaChoice> partyAreaChoices(PhantomCombatRequest request, java.util.function.BooleanSupplier current)
	{
		return List.of();
	}

	default boolean preservePartyControl(int targetObjectId)
	{
		return false;
	}

	default boolean pvpSkillReady(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode) { return false; }
	default boolean pvpSkillReady(int playerObjectId, int tacticalTargetObjectId, SelectedSkill skill, PhantomCombatMode mode)
	{
		return pvpSkillReady(playerObjectId, skill, mode);
	}
	default ActionOutcome maintainPvpPosition(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode) { return maintainRangedSpacing(targetObjectId, skill, mode); }

	/** Existing paid stock, including the current charge, sufficient for this many actions. */
	default boolean hasPvpShotReserve(PhantomCombatMode mode, int hits) { return false; }

	/** Exact visible enemies admitted by reciprocal native clan-war data. */
	default List<Integer> declaredWarEnemies(int limit) { return List.of(); }

	List<ThreatObservation> observedAttackers(int limit);

	default List<ThreatObservation> observedAttackers(int protectedObjectId, int limit)
	{
		return List.of();
	}

	List<LootCandidate> lootCandidates(int limit, int maximumDistance);

	LootObservation observeLoot(LootCandidate candidate);

	ShotOutcome activateShot(PhantomCombatMode mode);

	ActionOutcome attack(int targetObjectId);


	default ActionOutcome attackRaid(int targetObjectId, PhantomRaidCombatRequest request)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome attackPvp(int targetObjectId, String authorityHash)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome attackPvp(int ownerObjectId, int tacticalTargetObjectId, String authorityHash)
	{
		return attackPvp(tacticalTargetObjectId, authorityHash);
	}

	default ActionOutcome attackPvp(int ownerObjectId, int tacticalTargetObjectId, boolean forceUse, String authorityHash)
	{
		return attackPvp(ownerObjectId, tacticalTargetObjectId, authorityHash);
	}

	default ActionOutcome castPvp(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode, boolean forceUse, String authorityHash)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome castPvp(int ownerObjectId, int tacticalTargetObjectId, SelectedSkill skill, PhantomCombatMode mode, boolean forceUse, String authorityHash)
	{
		return castPvp(tacticalTargetObjectId, skill, mode, forceUse, authorityHash);
	}

	default LearningPolicy.Attempt preparePvpLearning(LearningPolicy learning, PhantomPvpCombatRequest request, int tacticalTargetObjectId,
		List<SelectedSkill> ready, long generation, StockPvpSelection archived)
	{
		return null;
	}

	default ActionOutcome castPvp(int ownerObjectId, int tacticalTargetObjectId, SelectedSkill skill, PhantomCombatMode mode, boolean forceUse, String authorityHash,
		LearningPolicy.Attempt learned)
	{
		return learned == null ? castPvp(ownerObjectId, tacticalTargetObjectId, skill, mode, forceUse, authorityHash) : ActionOutcome.REJECTED;
	}

	default ActionOutcome attackSiege(int targetObjectId, PhantomSiegeCombatRequest request)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome castSiege(int targetObjectId, SelectedSkill skill, PhantomSiegeCombatRequest request)
	{
		return ActionOutcome.REJECTED;
	}

	ActionOutcome cast(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode);

	default ActionOutcome castAcquisition(int targetObjectId, SelectedSkill skill, AcquisitionSkillKind kind)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome castRaid(int targetObjectId, SelectedSkill skill, PhantomRaidCombatRequest request)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome castSupport(PhantomPartySupportAction action)
	{
		return ActionOutcome.REJECTED;
	}

	default ActionOutcome castSupport(PhantomPartySupportAction action, java.util.function.BooleanSupplier current)
	{
		return current.getAsBoolean() ? castSupport(action) : ActionOutcome.REJECTED;
	}

	default ActionOutcome castPartyDefenseSupport(PhantomPartySupportAction action, java.util.function.BooleanSupplier current)
	{
		return ActionOutcome.UNAVAILABLE;
	}

	default boolean coversPendingPartyHeal(PhantomPartySupportAction action, int recipientObjectId)
	{
		return action.targetObjectId() == recipientObjectId;
	}

	default ActionOutcome moveTo(int x, int y, int z, int instanceId)
	{
		return ActionOutcome.REJECTED;
	}

	ActionOutcome pickUp(int objectId);

	void cancelOwnedAction(PhantomOwnedAction action);

	default void cancelExternalAction(ExternalOwnedAction action)
	{
	}

	RespawnOutcome respawnTown();

	@Override
	void close();
}
