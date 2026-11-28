/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeModel.NativeSide;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeModel.TargetKind;

public interface PhantomCombatBackend
{
	PhantomCombatActorLease tryAcquireActor(long profileId);

	enum ActionOutcome
	{
		ISSUED,
		ALREADY_OWNED,
		UNAVAILABLE,
		REJECTED
	}

	enum ShotOutcome
	{
		ACTIVATED,
		UNAVAILABLE,
		FAILED
	}

	enum CpPotionOutcome
	{
		OBSERVED_SUCCESS,
		UNAVAILABLE,
		REUSE,
		REJECTED
	}


	enum RespawnOutcome
	{
		COMPLETED,
		RETRY,
		REJECTED,
		CANCELLED
	}

	enum LootObservation
	{
		PENDING,
		ACQUIRED_BY_ACTOR,
		ACQUIRED_BY_PARTY,
		CONSUMED_NATIVE,
		LOST_WITHOUT_ACQUISITION,
		INELIGIBLE
	}

	enum AcquisitionSkillKind
	{
		SPOIL,
		SWEEP
	}

	record ActorSnapshot(int objectId, int classId, int instanceId, double currentHp, double maximumHp, double currentMp, double maximumMp, double currentCp, double maximumCp, boolean dead, boolean alikeDead, boolean attacking, boolean casting, boolean moving, int currentTargetObjectId, String intention, int currentSkillId, int currentSkillLevel)
	{
		public ActorSnapshot
		{
			if ((objectId <= 0) || (classId < 0) || (instanceId < 0) || !finite(currentHp, maximumHp, currentMp, maximumMp, currentCp, maximumCp) || (maximumHp <= 0) || (maximumMp < 0) || (maximumCp < 0) || (currentCp < 0) || (currentTargetObjectId < 0) || (currentSkillId < 0) || (currentSkillLevel < 0) || (intention == null))
			{
				throw new IllegalArgumentException("Invalid combat actor snapshot.");
			}
		}
	}

	record TargetSnapshot(int objectId, int npcId, int instanceId, double currentHp, double maximumHp, boolean dead, boolean alikeDead, boolean targetable, boolean attackable, boolean invulnerable, boolean normalMonster, boolean knowledgeMonster, double distance, boolean peaceRestricted, boolean surroundingRegion)
	{
		public TargetSnapshot
		{
			if ((objectId <= 0) || (npcId <= 0) || (instanceId < 0) || !finite(currentHp, maximumHp, distance) || (maximumHp <= 0) || (distance < 0))
			{
				throw new IllegalArgumentException("Invalid combat target snapshot.");
			}
		}

		public boolean validFor(ActorSnapshot actor, int maximumDistance)
		{
			return normalMonster && knowledgeMonster && targetable && attackable && !invulnerable && surroundingRegion && !peaceRestricted && !dead && !alikeDead && (instanceId == actor.instanceId()) && (distance <= maximumDistance);
		}
	}

	record RaidTargetSnapshot(int objectId, int npcId, int instanceId, double currentHp, double maximumHp, boolean dead, boolean alikeDead, boolean targetable, boolean attackable, boolean invulnerable, boolean canonicalRaidMonster, NpcKind knowledgeKind, double distance, boolean peaceRestricted, boolean surroundingRegion, int minionParentObjectId, int minionParentNpcId, int minionMaximumActorLevel, NpcKind minionParentKind)
	{
		public RaidTargetSnapshot(int objectId, int npcId, int instanceId, double currentHp, double maximumHp, boolean dead, boolean alikeDead, boolean targetable, boolean attackable, boolean invulnerable, boolean canonicalRaidMonster, NpcKind knowledgeKind, double distance, boolean peaceRestricted, boolean surroundingRegion)
		{
			this(objectId, npcId, instanceId, currentHp, maximumHp, dead, alikeDead, targetable, attackable, invulnerable, canonicalRaidMonster, knowledgeKind, distance, peaceRestricted, surroundingRegion, 0, 0, 0, NpcKind.MONSTER);
		}

		public RaidTargetSnapshot
		{
			if ((objectId <= 0) || (npcId <= 0) || (instanceId < 0) || !finite(currentHp, maximumHp, distance) || (maximumHp <= 0) || (distance < 0) || (knowledgeKind == null) || minionParentObjectId < 0 || minionParentNpcId < 0 || minionMaximumActorLevel < 0 || minionParentKind == null)
			{
				throw new IllegalArgumentException("Invalid exact raid combat target snapshot.");
			}
		}

		public boolean validFor(ActorSnapshot actor, PhantomRaidCombatRequest request, int maximumDistance)
		{
			return matchesIdentity(request) && canonicalRaidMonster && targetable && attackable && !invulnerable && surroundingRegion && !peaceRestricted && !dead && !alikeDead && (instanceId == actor.instanceId()) && (distance <= maximumDistance);
		}

		public boolean matchesIdentity(PhantomRaidCombatRequest request)
		{
			if (request.minionParentObjectId() > 0)
			{
				final NpcKind parentKind = request.contentKind() == ContentKind.RAID ? NpcKind.RAID_BOSS : NpcKind.GRAND_BOSS;
				return objectId == request.targetObjectId() && instanceId == request.targetInstanceId() && knowledgeKind == NpcKind.MONSTER && request.expectedNpcKind() == NpcKind.MONSTER && minionParentObjectId == request.minionParentObjectId() && minionParentNpcId == request.minionParentNpcId() && minionMaximumActorLevel > 0 && minionParentKind == parentKind;
			}
			final NpcKind requiredKind = request.contentKind() == ContentKind.RAID ? NpcKind.RAID_BOSS : request.contentKind() == ContentKind.EPIC ? NpcKind.GRAND_BOSS : null;
			return (requiredKind != null) && (objectId == request.targetObjectId()) && (npcId == request.targetNpcId()) && (instanceId == request.targetInstanceId()) && (knowledgeKind == requiredKind) && (request.expectedNpcKind() == requiredKind);
		}

		public int maximumActorLevel(PhantomRaidCombatRequest request)
		{
			return request.minionParentObjectId() > 0 ? Math.min(request.maximumActorLevel(), minionMaximumActorLevel) : request.maximumActorLevel();
		}

		/** Reuses exact target admission for each member of an already admitted raid family. */
		public boolean validAggroRecipientFor(ActorSnapshot actor, PhantomRaidCombatRequest authority, int maximumDistance, int actorLevel)
		{
			if (authority == null || authority.planOwnershipToken().isCancelled() || actorLevel < 1) { return false; }
			final int parentObjectId = authority.minionParentObjectId() > 0 ? authority.minionParentObjectId() : authority.targetObjectId();
			final int parentNpcId = authority.minionParentNpcId() > 0 ? authority.minionParentNpcId() : authority.targetNpcId();
			final NpcKind parentKind = authority.contentKind() == ContentKind.RAID ? NpcKind.RAID_BOSS : NpcKind.GRAND_BOSS;
			final boolean parent = objectId == parentObjectId && npcId == parentNpcId && knowledgeKind == parentKind && minionParentObjectId == 0;
			if (!parent && (minionParentObjectId != parentObjectId || minionParentNpcId != parentNpcId || knowledgeKind != NpcKind.MONSTER)) { return false; }
			final var recipient = new PhantomRaidCombatRequest(authority.profileId(), objectId, parent ? parentNpcId : 0, authority.targetInstanceId(), authority.contentKind(), parent ? parentKind : NpcKind.MONSTER, authority.attemptAuthorityHash(), authority.mode(), authority.useShotsIfAvailable(), false, authority.maximumActorLevel(), authority.timeoutMillis(), authority.planOwnershipToken(), parent ? 0 : parentObjectId, parent ? 0 : parentNpcId);
			return actorLevel <= maximumActorLevel(recipient) && validFor(actor, recipient, maximumDistance);
		}
	}

	record PvpTargetSnapshot(int objectId, int classId, int instanceId, int level, int hpBand, int effectivePoolBand, double distance, boolean player, boolean exactKnowledge, boolean targetable, boolean invisible, boolean dead, boolean alikeDead, boolean surroundingRegion, boolean peaceRestricted, boolean sameParty, boolean self, boolean unmanagedEvent, boolean olympiad, boolean duel, boolean siege, boolean jailed, boolean festival, boolean boatOrAirship, boolean autoAttackable, boolean invulnerable, boolean reachable, PhantomOpponentObservation observation)
	{
		public PvpTargetSnapshot(int objectId, int classId, int instanceId, int level, int hpBand, int effectivePoolBand, double distance, boolean player, boolean exactKnowledge, boolean targetable, boolean invisible, boolean dead, boolean alikeDead, boolean surroundingRegion, boolean peaceRestricted, boolean sameParty, boolean self, boolean unmanagedEvent, boolean olympiad, boolean duel, boolean siege, boolean jailed, boolean festival, boolean boatOrAirship, boolean autoAttackable)
		{
			this(objectId, classId, instanceId, level, hpBand, effectivePoolBand, distance, player, exactKnowledge, targetable, invisible, dead, alikeDead, surroundingRegion, peaceRestricted, sameParty, self, unmanagedEvent, olympiad, duel, siege, jailed, festival, boatOrAirship, autoAttackable, false, true);
		}

		public PvpTargetSnapshot(int objectId, int classId, int instanceId, int level, int hpBand, int effectivePoolBand, double distance, boolean player, boolean exactKnowledge, boolean targetable, boolean invisible, boolean dead, boolean alikeDead, boolean surroundingRegion, boolean peaceRestricted, boolean sameParty, boolean self, boolean unmanagedEvent, boolean olympiad, boolean duel, boolean siege, boolean jailed, boolean festival, boolean boatOrAirship, boolean autoAttackable, boolean invulnerable, boolean reachable)
		{
			this(objectId, classId, instanceId, level, hpBand, effectivePoolBand, distance, player, exactKnowledge,
				targetable, invisible, dead, alikeDead, surroundingRegion, peaceRestricted, sameParty, self, unmanagedEvent,
				olympiad, duel, siege, jailed, festival, boatOrAirship, autoAttackable, invulnerable, reachable, null);
		}

		public PvpTargetSnapshot
		{
			if ((objectId <= 0) || (classId < -1) || (instanceId < 0) || (level < 1) || (hpBand < 0) || (hpBand > 4) || (effectivePoolBand < 0) || (effectivePoolBand > 4) || !Double.isFinite(distance) || (distance < 0))
			{
				throw new IllegalArgumentException("Invalid PvP target snapshot.");
			}
		}

		public boolean validFor(ActorSnapshot actor, int maximumDistance)
		{
			return player && exactKnowledge && targetable && !invisible && !dead && !alikeDead && surroundingRegion && !peaceRestricted && !sameParty && !self && !unmanagedEvent && !olympiad && !duel && !siege && !jailed && !festival && !boatOrAirship && (instanceId == actor.instanceId()) && (distance <= maximumDistance);
		}
	}

	record PvpLinkedServitorSnapshot(int objectId, int ownerObjectId, int instanceId, int level, int hpBand, double distance, boolean trueServitor, boolean targetable, boolean invisible, boolean dead, boolean alikeDead, boolean invulnerable, boolean spawned, boolean surroundingRegion, boolean peaceRestricted, boolean sameParty, boolean selfOwned, boolean incompatibleContext, boolean attackable, boolean directThreat, boolean highImpact)
	{
		public PvpLinkedServitorSnapshot
		{
			if ((objectId <= 0) || (ownerObjectId <= 0) || (instanceId < 0) || (level < 1) || (hpBand < 0) || (hpBand > 4) || !Double.isFinite(distance) || (distance < 0))
			{
				throw new IllegalArgumentException("Invalid linked PvP Servitor snapshot.");
			}
		}

		public boolean validFor(ActorSnapshot actor, PvpTargetSnapshot owner, int maximumDistance)
		{
			return (owner != null) && (owner.objectId() == ownerObjectId) && trueServitor && targetable && !invisible && !dead && !alikeDead && !invulnerable && spawned && surroundingRegion && !peaceRestricted && !sameParty && !selfOwned && !incompatibleContext && attackable && (instanceId == actor.instanceId()) && (instanceId == owner.instanceId()) && (distance <= maximumDistance);
		}

		public int preferredTargetObjectId(ActorSnapshot actor, PvpTargetSnapshot owner, int maximumDistance)
		{
			if (!validFor(actor, owner, maximumDistance))
			{
				return owner == null ? 0 : owner.objectId();
			}
			return directThreat || owner.invulnerable() || !owner.reachable() || (highImpact && (hpBand <= 1)) ? objectId : owner.objectId();
		}
	}

	record SiegeTargetSnapshot(int objectId, int nativeId, int castleId, int instanceId, TargetKind kind, NativeSide actorSide, NativeSide targetSide, double currentHp, double maximumHp, double distance, boolean targetable, boolean invisible, boolean dead, boolean alikeDead, boolean invulnerable, boolean surroundingRegion, boolean peaceRestricted, boolean incompatibleContext, boolean siegeInProgress, boolean zoneActive, boolean autoAttackable)
	{
		public SiegeTargetSnapshot
		{
			if ((objectId <= 0) || (nativeId <= 0) || (castleId != 3) || (instanceId < 0) || (kind == null) || (actorSide == null) || (targetSide == null) || !finite(currentHp, maximumHp, distance) || (maximumHp <= 0) || (distance < 0))
			{
				throw new IllegalArgumentException("Invalid native siege target snapshot.");
			}
		}

		public boolean validFor(ActorSnapshot actor, PhantomSiegeCombatRequest request, int maximumDistance)
		{
			if (!matchesIdentity(request) || (instanceId != actor.instanceId()) || !siegeInProgress || !zoneActive || !targetable || invisible || dead || alikeDead || invulnerable || !surroundingRegion || peaceRestricted || incompatibleContext || !autoAttackable || (distance > maximumDistance))
			{
				return false;
			}
			return kind == TargetKind.PLAYER ? (actorSide != NativeSide.NONE) && (targetSide != NativeSide.NONE) && (actorSide != targetSide) : (actorSide == NativeSide.ATTACKER) && (targetSide == NativeSide.NONE);
		}

		public boolean matchesIdentity(PhantomSiegeCombatRequest request)
		{
			return (objectId == request.targetObjectId()) && (nativeId == request.targetNativeId()) && (castleId == request.castleId()) && (kind == request.targetKind());
		}
	}

	record PvpConsequenceSnapshot(int pvpFlag, int karma, int pvpKills, int pkKills, int normalPvpDurationMillis, int pvpFlagDurationMillis, int minimumPkForDrop, int karmaDropLimit, double weaponDropChance, double equipmentDropChance, double inventoryDropChance)
	{
		public PvpConsequenceSnapshot
		{
			if ((pvpFlag < 0) || (karma < 0) || (pvpKills < 0) || (pkKills < 0) || (normalPvpDurationMillis < 0) || (pvpFlagDurationMillis < 0) || (minimumPkForDrop < 0) || (karmaDropLimit < 0) || !chance(weaponDropChance) || !chance(equipmentDropChance) || !chance(inventoryDropChance))
			{
				throw new IllegalArgumentException("Invalid canonical PvP consequence snapshot.");
			}
		}
	}


	record PvpLocalSupportSnapshot(int observedPlayers, int actorSupport, int targetSupport, int limit)
	{
		public PvpLocalSupportSnapshot
		{
			if ((limit < 1) || (limit > 32) || (observedPlayers < 0) || (observedPlayers > limit) || (actorSupport < 0) || (actorSupport > observedPlayers) || (targetSupport < 0) || (targetSupport > observedPlayers))
			{
				throw new IllegalArgumentException("Invalid bounded PvP local support snapshot.");
			}
		}

		public static PvpLocalSupportSnapshot empty(int limit)
		{
			return new PvpLocalSupportSnapshot(0, 0, 0, limit);
		}
	}
	record CpPotionSnapshot(int itemObjectId, int itemId, long count, int skillId, int skillLevel, long itemReuseMillis, long skillReuseMillis)
	{
		public CpPotionSnapshot
		{
			if ((itemObjectId <= 0) || ((itemId != 5591) && (itemId != 5592)) || (count <= 0) || (skillId != 2166) || (((itemId == 5591) && (skillLevel != 1)) || ((itemId == 5592) && (skillLevel != 2))) || (itemReuseMillis < 0) || (skillReuseMillis < 0))
			{
				throw new IllegalArgumentException("Invalid canonical CP potion snapshot.");
			}
		}

		public boolean ready()
		{
			return (itemReuseMillis == 0) && (skillReuseMillis == 0);
		}
	}

	record CpPotionUse(CpPotionOutcome outcome, int itemId, long countBefore, long countAfter, double cpBefore, double cpAfter, long observedReuseMillis)
	{
		public CpPotionUse
		{
			if ((outcome == null) || ((itemId != 5591) && (itemId != 5592)) || (countBefore < 0) || (countAfter < 0) || !Double.isFinite(cpBefore) || !Double.isFinite(cpAfter) || (cpBefore < 0) || (cpAfter < 0) || (observedReuseMillis < 0))
			{
				throw new IllegalArgumentException("Invalid observed CP potion result.");
			}
			if ((outcome == CpPotionOutcome.OBSERVED_SUCCESS) && !((countAfter < countBefore) && ((cpAfter > cpBefore) || (observedReuseMillis > 0))))
			{
				throw new IllegalArgumentException("CP potion success lacks observed canonical truth.");
			}
		}
	}


	record AcquisitionTargetSnapshot(int objectId, int npcId, int instanceId, double distance, boolean dead, boolean alikeDead, boolean targetable, boolean attackable, boolean invulnerable, boolean normalMonster, boolean knowledgeMonster, boolean peaceRestricted, boolean surroundingRegion, boolean spoiled, int spoilerObjectId, boolean sweepActive, boolean sweepOwnerEligible, int level, boolean canBeSown, boolean raid, boolean chest, boolean seeded, int seederObjectId, int seedItemId, int onKillDelayMillis, int x, int y, int z, boolean spawnPresent, boolean spawnTerritoryPresent, boolean exactPointSpawn, String territoryName, String territorySourcePath, String territoryGeometryHash)
	{
		public AcquisitionTargetSnapshot(int objectId, int npcId, int instanceId, double distance, boolean dead, boolean alikeDead, boolean targetable, boolean attackable, boolean invulnerable, boolean normalMonster, boolean knowledgeMonster, boolean peaceRestricted, boolean surroundingRegion, boolean spoiled, int spoilerObjectId, boolean sweepActive, boolean sweepOwnerEligible)
		{
			this(objectId, npcId, instanceId, distance, dead, alikeDead, targetable, attackable, invulnerable, normalMonster, knowledgeMonster, peaceRestricted, surroundingRegion, spoiled, spoilerObjectId, sweepActive, sweepOwnerEligible, 1, false, false, false, false, 0, 0, 5000);
		}

		public AcquisitionTargetSnapshot(int objectId, int npcId, int instanceId, double distance, boolean dead, boolean alikeDead, boolean targetable, boolean attackable, boolean invulnerable, boolean normalMonster, boolean knowledgeMonster, boolean peaceRestricted, boolean surroundingRegion, boolean spoiled, int spoilerObjectId, boolean sweepActive, boolean sweepOwnerEligible, int level, boolean canBeSown, boolean raid, boolean chest, boolean seeded, int seederObjectId, int seedItemId, int onKillDelayMillis)
		{
			this(objectId, npcId, instanceId, distance, dead, alikeDead, targetable, attackable, invulnerable, normalMonster, knowledgeMonster, peaceRestricted, surroundingRegion, spoiled, spoilerObjectId, sweepActive, sweepOwnerEligible, level, canBeSown, raid, chest, seeded, seederObjectId, seedItemId, onKillDelayMillis, 0, 0, 0, false, false, false, "", "", "");
		}

		public AcquisitionTargetSnapshot
		{
			if ((objectId <= 0) || (npcId <= 0) || (instanceId < 0) || !Double.isFinite(distance) || (distance < 0) || (spoilerObjectId < 0) || (level < 0) || (seederObjectId < 0) || (seedItemId < 0) || (onKillDelayMillis < 0) || (onKillDelayMillis > 60000) || (seeded && ((seederObjectId <= 0) || (seedItemId <= 0))))
			{
				throw new IllegalArgumentException("Invalid acquisition target snapshot.");
			}
			territoryName = java.util.Objects.requireNonNull(territoryName, "territoryName");
			territorySourcePath = java.util.Objects.requireNonNull(territorySourcePath, "territorySourcePath");
			territoryGeometryHash = java.util.Objects.requireNonNull(territoryGeometryHash, "territoryGeometryHash");
			final boolean exactTerritoryIdentity = !territoryGeometryHash.isEmpty() && territoryGeometryHash.matches("[0-9a-f]{64}") && !territoryName.isBlank() && !territorySourcePath.isBlank();
			if ((spawnTerritoryPresent != exactTerritoryIdentity) || (spawnTerritoryPresent && (!spawnPresent || exactPointSpawn)) || (exactPointSpawn && (!spawnPresent || spawnTerritoryPresent)))
			{
				throw new IllegalArgumentException("Invalid acquisition target spawn identity.");
			}
		}

		public boolean liveValidFor(ActorSnapshot actor, int expectedNpcId, int maximumDistance)
		{
			return (npcId == expectedNpcId) && (instanceId == actor.instanceId()) && !dead && !alikeDead && targetable && attackable && !invulnerable && normalMonster && knowledgeMonster && !peaceRestricted && surroundingRegion && (distance <= maximumDistance);
		}

		public boolean sweepValidFor(ActorSnapshot actor, int expectedNpcId, int maximumDistance)
		{
			return (npcId == expectedNpcId) && (instanceId == actor.instanceId()) && (dead || alikeDead) && targetable && normalMonster && knowledgeMonster && !peaceRestricted && surroundingRegion && spoiled && sweepActive && sweepOwnerEligible && (distance <= maximumDistance);
		}

		public boolean manorLiveValidFor(ActorSnapshot actor, int expectedNpcId, int maximumDistance)
		{
			return liveValidFor(actor, expectedNpcId, maximumDistance) && canBeSown && !raid && !chest && !seeded;
		}

		public boolean harvestValidFor(ActorSnapshot actor, int expectedNpcId, int expectedSeedItemId, int maximumDistance)
		{
			return (npcId == expectedNpcId) && (instanceId == actor.instanceId()) && (dead || alikeDead) && targetable && normalMonster && knowledgeMonster && !peaceRestricted && surroundingRegion && seeded && (seederObjectId == actor.objectId()) && (seedItemId == expectedSeedItemId) && (distance <= maximumDistance);
		}
	}

	record ManorInventorySnapshot(int seedObjectId, long seedCount, int harvesterObjectId, long harvesterCount, long cropCount)
	{
		public ManorInventorySnapshot
		{
			if ((seedObjectId < 0) || (seedCount < 0) || (harvesterObjectId < 0) || (harvesterCount < 0) || (cropCount < 0) || ((seedObjectId == 0) != (seedCount == 0)) || ((harvesterObjectId == 0) != (harvesterCount == 0)))
			{
				throw new IllegalArgumentException("Invalid manor inventory snapshot.");
			}
		}
	}

	record QuestStateSnapshot(String questName, String state, int cond, java.util.Map<String, String> variables)
	{
		public QuestStateSnapshot
		{
			variables = java.util.Map.copyOf(variables);
			if ((questName == null) || questName.isBlank() || (state == null) || state.isBlank() || (cond < 0) || (cond > 255) || (variables.size() > 4))
			{
				throw new IllegalArgumentException("Invalid quest state snapshot.");
			}
		}
	}

	record AcquisitionActorPosition(int x, int y, int z, int instanceId)
	{
		public AcquisitionActorPosition
		{
			if (instanceId < 0)
			{
				throw new IllegalArgumentException("Invalid acquisition actor position.");
			}
		}
	}

	record PlayableSnapshot(int objectId, int classId, int instanceId, int x, int y, int z, double currentHp, double maximumHp, double currentMp, double maximumMp, double currentCp, double maximumCp, boolean dead, boolean alikeDead, boolean casting, boolean moving, int currentTargetObjectId, List<Integer> attackerObjectIds)
	{
		public PlayableSnapshot
		{
			if ((objectId <= 0) || (classId < 0) || (instanceId < 0) || !finite(currentHp, maximumHp, currentMp, maximumMp, currentCp, maximumCp) || (maximumHp <= 0) || (maximumMp < 0) || (maximumCp < 0) || (currentCp < 0) || (currentTargetObjectId < 0) || (attackerObjectIds == null) || (attackerObjectIds.size() > 32) || attackerObjectIds.stream().anyMatch(id -> id == null || id <= 0))
			{
				throw new IllegalArgumentException("Invalid playable combat snapshot.");
			}
			attackerObjectIds = attackerObjectIds.stream().distinct().sorted().toList();
		}
	}

	record ExternalOwnedAction(PhantomCombatService.ExternalActionKind kind, int targetObjectId, SelectedSkill selectedSkill, int x, int y, int z, int instanceId)
	{
		public ExternalOwnedAction
		{
			if ((kind == null) || (targetObjectId < 0) || (instanceId < 0))
			{
				throw new IllegalArgumentException("Invalid external combat action.");
			}
		}
	}

	record ThreatObservation(int targetObjectId, long threatValue)
	{
		public ThreatObservation
		{
			if ((targetObjectId <= 0) || (threatValue <= 0))
			{
				throw new IllegalArgumentException("Invalid threat observation.");
			}
		}
	}

	record LootCandidate(int worldObjectId, int itemId, long groundCount, long actorInventoryCountBefore)
	{
		public LootCandidate
		{
			if ((worldObjectId <= 0) || (itemId <= 0) || (groundCount <= 0) || (actorInventoryCountBefore < 0))
			{
				throw new IllegalArgumentException("Invalid loot candidate.");
			}
		}
	}

	private static boolean finite(double... values)
	{
		for (double value : values)
		{
			if (!Double.isFinite(value))
			{
				return false;
			}
		}
		return true;
	}

	private static boolean chance(double value)
	{
		return Double.isFinite(value) && (value >= 0) && (value <= 100);
	}

	static PhantomCombatBackend inert()
	{
		return _ -> null;
	}
}
