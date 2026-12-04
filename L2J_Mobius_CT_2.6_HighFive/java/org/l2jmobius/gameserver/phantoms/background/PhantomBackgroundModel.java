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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Evidence;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Outcome;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Step;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Tier;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Tiers;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ChampionFight;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.CombatFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.InventoryFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemObject;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Loadout;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ModelKind;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Progress;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Vitals;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.DamageKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics;

/**
 * BACKGROUND_MODEL_V1 is a deterministic bounded approximation. Reward and drop
 * policy inputs preserve the current server formulas, while combat duration and
 * attrition intentionally do not claim retail combat equivalence.
 */
public final class PhantomBackgroundModel
{
	public static RandomStep randomStep(long state)
	{
		final DeterministicRandom random = new DeterministicRandom(state);
		return new RandomStep(random.nextDouble(), random.state());
	}
	public static final int MAX_ENCOUNTERS = 32;
	public static final long MAX_ELAPSED_MILLIS = 60_000;
	public static final int MAX_CHANGED_ITEM_OBJECTS = 16;
	public static final int MAX_NEW_NON_STACKABLE_OBJECTS = 8;
	public static final int MAX_GROUND_LOSS_ITEM_IDS = 96;
	private static final long MIN_ENCOUNTER_MILLIS = 500;
	private static final long MAX_ENCOUNTER_MILLIS = 20_000;
	// Same-area stock proves multiplicity, but has no point-to-point route for virtual slots.
	private static final long SAME_AREA_SEARCH_MILLIS = PhantomBackgroundChampionFarm.DISENGAGE_MILLIS;

	public BatchResult evaluate(BatchRequest request) { return evaluate(request, null); }

	public BatchResult evaluate(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary)
	{
		return evaluate(request, ordinary, null, 0, 0);
	}

	public BatchResult evaluate(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary, Tiers tiers, long goalId, long goalRevision)
	{
		return evaluate(request, ordinary, tiers, goalId, goalRevision, false);
	}

	public BatchResult evaluate(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary, Tiers tiers, long goalId, long goalRevision,
		boolean hasFreshAlternative)
	{
		return evaluate(request, ordinary, tiers, goalId, goalRevision, hasFreshAlternative, _ -> 0, Long.MAX_VALUE, true);
	}

	BatchResult evaluate(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary, Tiers tiers, long goalId, long goalRevision,
		boolean hasFreshAlternative, IntUnaryOperator itemWeight, long maximumAdena, boolean limitExistingStacks)
	{
		return evaluate(request, ordinary, tiers, goalId, goalRevision, hasFreshAlternative, itemWeight, maximumAdena, limitExistingStacks, null);
	}

	BatchResult evaluate(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary, Tiers tiers, long goalId, long goalRevision,
		boolean hasFreshAlternative, IntUnaryOperator itemWeight, long maximumAdena, boolean limitExistingStacks, PhantomBackgroundRest.Facts restFacts)
	{
		Objects.requireNonNull(request, "request");
		final PhantomBackgroundState state = request.state();
        if (ordinary != null && (!ordinary.ordinaryRewards() || !ordinary.farmPosition() || ordinary.level() != state.progress().level()))
        { return BatchResult.retry(ResultReason.UNSUPPORTED_CONTEXT, state.clock().rngState()); }
        float points = ordinary == null ? 1 : ordinary.points();
		if (!state.acceptsBackgroundWork())
		{
			return BatchResult.retry(ResultReason.STATE_NOT_READY, state.clock().rngState());
		}
		if ((state.position().instanceId() != 0) || request.unsupportedContext())
		{
			return BatchResult.retry(ResultReason.UNSUPPORTED_CONTEXT, state.clock().rngState());
		}
		if ((request.mode() != BatchMode.ORDINARY_DEATH_DROP) && !request.acquisitionEligible())
		{
			return BatchResult.retry(ResultReason.ACQUISITION_INELIGIBLE, state.clock().rngState());
		}
		if (!request.target().normalMonster())
		{
			return BatchResult.retry(ResultReason.UNSUPPORTED_TARGET, state.clock().rngState());
		}

		final DeterministicRandom random = new DeterministicRandom(state.clock().rngState());
		final Map<Integer, Long> counts = itemCounts(state.inventory());
		if (request.manorFormula() != null)
		{
			counts.put(request.manorFormula().seedItemId(), request.manorFormula().expectedSeedCount());
		}
		final Map<Integer, Long> deltas = new LinkedHashMap<>();
		final Map<Integer, Long> groundLosses = new LinkedHashMap<>();
		final Map<Integer, Long> creditedLoot = new LinkedHashMap<>();
		final Map<Integer, Drop> ordinaryItemFacts = new HashMap<>();
		final boolean ordinaryRewards = request.mode() == BatchMode.ORDINARY_DEATH_DROP;
		double hp = state.vitals().currentHp();
		double mp = state.vitals().currentMp();
		long experience = state.progress().experience();
		long skillPoints = state.progress().skillPoints();
		long experienceBeforeDeath = state.progress().experienceBeforeDeath();
		long addedWeight = 0;
		int addedSlots = 0;
		int newNonStackable = 0;
		int encounters = 0;
		int manorSowAttempts = 0;
		int manorHarvestAttempts = 0;
		long acquisitionTargetDelta = 0;
		boolean dead = false;
		ResultReason reason = ResultReason.TIME_BUDGET;
		final boolean championFarm = (goalId > 0) && (request.mode() == BatchMode.ORDINARY_DEATH_DROP);
		final ChampionFight previousFight = championFarm ? state.clock().champion() : null;
		ChampionFight nextFight = null;
		Evidence evidence = null;
		Evidence firstAvoided = null;
		ChampionType alternative = null;
		boolean alternativeSettled = false;
		FarmStop farmStop = null;
		int opportunities = 0;
		long disengageMillis = 0;
		long searchMillis = 0;
		int normalVictories = 0;
		int continuationNormalWins = 0;
		long normalAlternativeEnd = -1;
		long earnedExperience = 0;
		long earnedSkillPoints = 0;
		RewardTotals championAward = null;
		FarmRecovery recovery = null;
		ReserveCause reserveCause = null;
		int winsBeforeRecovery = 0;
		long recoveryStart = -1;
		final boolean mayRecover = championFarm && ordinary != null && ordinary.unsupportedFacts() == 0
			&& restFacts != null && restFacts.currentRates() && restFacts.matches(state.vitals()) && PhantomBackgroundRest.quiet(state);
		final long batchBudget = championFarm && ordinary != null ? ordinary.maximumBatchMillis() : MAX_ELAPSED_MILLIS;
		final long carriedMillis = Math.min(state.clock().residualEncounterMillis(), batchBudget);
		long elapsed = carriedMillis;

		while ((opportunities < request.maximumEncounters()) && (elapsed < batchBudget))
		{
			opportunities++;
			final Loadout loadout = state.loadout();
			final ChampionType type = previousFight != null ? previousFight.type()
				: championFarm && tiers != null ? tiers.select(random) : ChampionType.NORMAL;
			final boolean foundAlternative = searchMillis != 0 && alternative == null;
			if (foundAlternative) { alternative = type; }
			final Tier tier = type == ChampionType.NORMAL || tiers == null ? null : tiers.get(type);
			final boolean champion = type != ChampionType.NORMAL;
			final Target target = tier == null ? request.target() : tier.target();
			final Step step;
			if (champion)
			{
				step = PhantomBackgroundChampionFarm.advance(request, ordinary, tiers, type, previousFight, goalId, goalRevision, batchBudget - elapsed, hp, mp, counts.getOrDefault(loadout.shotItemId(), 0L));
				hp = step.hp();
				mp = step.mp();
				elapsed += step.millis();
				disengageMillis += step.disengageMillis();
				consume(counts, deltas, loadout.shotItemId(), step.shots());
				nextFight = step.next();
				// Terminal victory evidence is published only after canonical settlement is built.
				evidence = new Evidence(type, step.outcome() == Outcome.VICTORY ? Outcome.INTERRUPTED : step.outcome(), step.millis());
				if (step.outcome() == Outcome.DEFEAT)
				{
					experienceBeforeDeath = experience;
					experience = Math.max(0, experience - calculateDeathExperienceLoss(request.deathPolicy(), request.experienceTable(), request.levelForExperience().levelFor(experience), experience));
					dead = true;
					reason = ResultReason.DEAD;
					break;
				}
				if (step.outcome() == Outcome.AVOIDED)
				{
					reason = ResultReason.COMPLETED;
					if (searchMillis != 0) { farmStop = FarmStop.ALTERNATIVE_LIMIT; break; }
					if (!hasFreshAlternative) { farmStop = FarmStop.NO_FRESH_OPPORTUNITY; break; }
					if (opportunities == request.maximumEncounters()) { farmStop = FarmStop.ENCOUNTER_LIMIT; break; }
					if (batchBudget - elapsed <= SAME_AREA_SEARCH_MILLIS) { farmStop = FarmStop.TIME_BUDGET; break; }
					firstAvoided = evidence;
					searchMillis = SAME_AREA_SEARCH_MILLIS;
					elapsed += searchMillis;
					continue;
				}
				if (step.outcome() != Outcome.VICTORY)
				{
					reason = ResultReason.COMPLETED;
					farmStop = FarmStop.CHAMPION_TERMINAL;
					break;
				}
			}
			else { step = null; }
			long consumedSeeds = 0;
			if (request.mode() == BatchMode.ACQUISITION_MANOR_CROP)
			{
				final ManorFormula manor = request.manorFormula();
				boolean sown = false;
				while ((manorSowAttempts < manor.maximumSowAttempts()) && (counts.getOrDefault(manor.seedItemId(), 0L) > consumedSeeds))
				{
					consumedSeeds++;
					manorSowAttempts++;
					if (random.nextInt(99) < manor.sowChance())
					{
						sown = true;
						break;
					}
				}
				if (!sown)
				{
					if (consumedSeeds > 0)
					{
						consume(counts, deltas, manor.seedItemId(), consumedSeeds);
						elapsed = Math.min(MAX_ELAPSED_MILLIS, elapsed + (consumedSeeds * MIN_ENCOUNTER_MILLIS));
						reason = ResultReason.COMPLETED;
					}
					else
					{
						reason = ResultReason.RESOURCE_RESERVE;
					}
					break;
				}
			}
			final boolean recoveryGap = mayRecover && !champion && normalVictories > 0 && (recovery != null || !foundAlternative);
			final Vitals current = recoveryGap || !champion && request.mechanics() != null ? encounterVitals(state, hp, mp) : null;
			CastEncounter cast = champion || request.mechanics() == null ? null : ordinaryCast(request, current);
			long encounterMillis = champion ? 0 : cast == null ? encounterMillis(state.combat(), target, random) : cast.durationMillis();
			final boolean hasUpkeep = has(counts, loadout.summonResourceItemId(), loadout.summonResourcesPerEncounter());
			if (recoveryGap && hasUpkeep && !(cast == null ? ordinaryReady(request, current) : cast.viable()))
			{
				if (recovery == null)
				{
					recovery = paidRecovery(request, current, restFacts, batchBudget, batchBudget - elapsed, encounterMillis);
					if (recovery != null)
					{
						recoveryStart = elapsed;
						winsBeforeRecovery = normalVictories;
						hp = recovery.after().currentHp();
						mp = recovery.after().currentMp();
						elapsed += recovery.millis();
						if (cast != null)
						{
							cast = ordinaryCast(request, recovery.after());
							encounterMillis = cast.durationMillis();
						}
					}
				}
				// Once recovery has been paid, do not start a continuation that still fails stock survival admission.
				if (recovery != null)
				{
					if (batchBudget - elapsed < encounterMillis) { reason = ResultReason.TIME_BUDGET; break; }
					final Vitals recovered = encounterVitals(state, hp, mp);
					if (!(cast == null ? ordinaryReady(request, recovered) : cast.viable()))
					{
						reserveCause = reserveCause(request, recovered, true, batchBudget);
						reason = ResultReason.RESOURCE_RESERVE;
						break;
					}
				}
			}
			if (cast != null && !cast.viable())
			{
				if (championFarm) { reserveCause = reserveCause(request, current, hasUpkeep, batchBudget); }
				reason = ResultReason.RESOURCE_RESERVE;
				break;
			}
			if ((elapsed + encounterMillis) > batchBudget)
			{
				reason = ResultReason.TIME_BUDGET;
				break;
			}
			// An amplifier is optional in every supported encounter mode; skill/upkeep/seed costs remain mandatory.
			final int desiredShots = champion ? 0 : Math.multiplyExact(loadout.shotsPerEncounter(), cast == null ? 1 : cast.casts());
			final int shots = !has(counts, loadout.shotItemId(), desiredShots) ? 0 : desiredShots;
			final double mpCost = champion ? 0 : cast == null ? loadout.skillMpPerEncounter() : cast.requiredMp();
			if ((mp < mpCost) || !has(counts, loadout.shotItemId(), shots) || !hasUpkeep)
			{
				if (championFarm)
				{
					reserveCause = !hasUpkeep ? ReserveCause.MANDATORY_ITEMS
						: champion ? ReserveCause.OTHER : reserveCause(request, encounterVitals(state, hp, mp), true, batchBudget);
				}
				reason = ResultReason.RESOURCE_RESERVE;
				break;
			}

			final DropRoll roll;
			if (champion)
			{
				roll = rollChampionLoot(tier, state.progress().level(), random);
			}
			else if (request.mode() == BatchMode.ACQUISITION_SPOIL_SWEEP)
			{
				final List<Drop> deathDrops = target.drops().stream().filter(drop -> drop.origin() != DropOrigin.ACQUISITION_TARGET).toList();
				final Target deathTarget = new Target(target.npcId(), target.level(), target.normalMonster(), target.maximumHp(), target.maximumMp(), target.physicalOffense(), target.magicOffense(), target.physicalDefense(), target.magicDefense(), target.attackSpeed(), target.castSpeed(), target.baseExperience(), target.baseSkillPoints(), deathDrops, target.maximumRandomDropOccurrences());
				roll = mergeRolls(rollDrops(deathTarget, random), rollSpoil(target.drops().stream().filter(drop -> drop.origin() == DropOrigin.ACQUISITION_TARGET).toList(), random));
			}
			else
			{
				final List<Drop> spoil = target.drops().stream().filter(drop -> drop.origin() == DropOrigin.ORDINARY_SPOIL).toList();
				if (spoil.isEmpty())
				{
					roll = rollDrops(target, random);
				}
				else
				{
					final List<Drop> deathDrops = target.drops().stream().filter(drop -> drop.origin() != DropOrigin.ORDINARY_SPOIL).toList();
					final Target deathTarget = new Target(target.npcId(), target.level(), target.normalMonster(), target.maximumHp(), target.maximumMp(), target.physicalOffense(), target.magicOffense(), target.physicalDefense(), target.magicDefense(), target.attackSpeed(), target.castSpeed(), target.baseExperience(), target.baseSkillPoints(), deathDrops, target.maximumRandomDropOccurrences());
					roll = mergeRolls(rollDrops(deathTarget, random), rollSpoil(spoil, random));
				}
			}
			long methodTargetDelta = 0;
			if (request.mode() == BatchMode.ACQUISITION_MANOR_CROP)
			{
				final ManorFormula manor = request.manorFormula();
				while (manorHarvestAttempts < manor.maximumHarvestAttempts())
				{
					manorHarvestAttempts++;
					if (random.nextInt(99) < manor.harvestChance())
					{
						methodTargetDelta = manor.harvestPayload();
						break;
					}
				}
			}
			else if (request.mode() == BatchMode.ACQUISITION_QUEST_COLLECTION)
			{
				final QuestFormula quest = request.questFormula();
				final boolean granted = (quest.rollBound() == 0) || (random.nextInt(quest.rollBound()) < quest.rollThreshold());
				methodTargetDelta = granted ? Math.min(quest.maximumGrant(), quest.itemCap() - quest.expectedItemCount()) : 0;
			}
			DropRoll effectiveRoll = methodTargetDelta > 0 ? addAcquisitionAward(roll, request.targetItemId(), methodTargetDelta, request.itemStackable(), request.itemWeight()) : roll;
			final Map<Integer, Long> prospectiveDeltas = new LinkedHashMap<>(deltas);
			if (consumedSeeds > 0)
			{
				mergeDelta(prospectiveDeltas, request.manorFormula().seedItemId(), -consumedSeeds);
			}
			mergeDelta(prospectiveDeltas, loadout.shotItemId(), -shots);
			mergeDelta(prospectiveDeltas, loadout.summonResourceItemId(), -loadout.summonResourcesPerEncounter());
			if (ordinaryRewards)
			{
				ordinaryItemFacts.putAll(effectiveRoll.facts());
				effectiveRoll = ordinaryPickup(state.inventory(), effectiveRoll, prospectiveDeltas, ordinaryItemFacts, itemWeight, maximumAdena, limitExistingStacks);
			}
			else
			{
				effectiveRoll.acquiredItemCounts().forEach((id, count) -> mergeDelta(prospectiveDeltas, id, count));
			}
			final InventoryCheck inventoryCheck = ordinaryRewards
				? ordinaryFootprint(state.inventory(), prospectiveDeltas, ordinaryItemFacts, itemWeight)
				: inventoryCheck(state.inventory(), counts, effectiveRoll, prospectiveDeltas, addedWeight, addedSlots, newNonStackable);
			if (!inventoryCheck.accepted())
			{
				reason = inventoryCheck.reason();
				break;
			}
			if (ordinaryRewards && !farmSettlementFits(creditedLoot, groundLosses, effectiveRoll))
			{
				reason = ResultReason.OBJECT_CAP;
				break;
			}
			consume(counts, deltas, request.manorFormula() == null ? 0 : request.manorFormula().seedItemId(), consumedSeeds);
			consume(counts, deltas, loadout.shotItemId(), shots);
			consume(counts, deltas, loadout.summonResourceItemId(), loadout.summonResourcesPerEncounter());
			mp -= mpCost;
			final double seconds = encounterMillis / 1000d;
			mp = Math.min(state.vitals().maximumMp(), mp + (state.combat().mpRegenPerSecond() * seconds));
			acquisitionTargetDelta = Math.addExact(acquisitionTargetDelta, effectiveRoll.acquisitionCounts().getOrDefault(request.targetItemId(), 0L));

			for (Map.Entry<Integer, Long> drop : effectiveRoll.acquiredItemCounts().entrySet())
			{
				counts.merge(drop.getKey(), drop.getValue(), Math::addExact);
				deltas.merge(drop.getKey(), drop.getValue(), Math::addExact);
				if (ordinaryRewards) { creditedLoot.merge(drop.getKey(), drop.getValue(), Math::addExact); }
			}
			for (Map.Entry<Integer, Long> loss : effectiveRoll.groundLosses().entrySet())
			{
				groundLosses.merge(loss.getKey(), loss.getValue(), Math::addExact);
			}
			if (inventoryCheck.accepted())
			{
				addedWeight = inventoryCheck.addedWeight();
				addedSlots = inventoryCheck.addedSlots();
				newNonStackable = inventoryCheck.newNonStackableObjects();
			}

			final Rewards rewards = calculateRewards(state.progress().level(), target, request.rewardPolicy(), state.combat(),
				ordinary == null ? null : ordinary.withPoints(points, state.progress().level()), tier);
			experience = Math.addExact(experience, rewards.experience());
			skillPoints = Math.addExact(skillPoints, rewards.skillPoints());
			earnedExperience = Math.addExact(earnedExperience, rewards.experience());
			earnedSkillPoints = Math.addExact(earnedSkillPoints, rewards.skillPoints());
			if (step != null)
			{
				championAward = RewardTotals.of(rewards.experience(), rewards.skillPoints(), effectiveRoll.acquiredItemCounts(), effectiveRoll.groundLosses());
				evidence = new Evidence(type, Outcome.VICTORY, step.millis());
			}
            final int awardedLevel = request.levelForExperience().levelFor(experience);
            if (ordinary != null && rewards.experience() > 0 && (!champion || tier.vitality()))
            {
                final long targetExp = (long) (target.baseExperience() * request.rewardPolicy().experienceRate());
                final float baseHp = champion ? tier.nativeBaseHp() : (float) target.maximumHp();
                final float delta = PhantomBackgroundRewardKernel.targetDelta((long) Math.ceil(target.vitalityMaximumHp()), target.level(), targetExp, baseHp, target.vitalityMaximumHp());
                points = PhantomBackgroundRewardKernel.update(points, delta, ordinary);
            }
			if (!champion)
			{
				// The ordinary scalar encounter pays for the kill before its post-encounter attrition.
				hp = remainingHp(state, target, cast, encounterMillis, hp, random);
				normalVictories++;
				if (normalAlternativeEnd >= 0) { continuationNormalWins++; }
			}
			elapsed += encounterMillis;
			encounters++;
			if (foundAlternative)
			{
				alternativeSettled = true;
				if (!champion) { normalAlternativeEnd = elapsed; }
			}
			if (hp == 0)
			{
				experienceBeforeDeath = experience;
				experience = Math.max(0, experience - calculateDeathExperienceLoss(request.deathPolicy(), request.experienceTable(), request.levelForExperience().levelFor(experience), experience));
				dead = true;
				reason = ResultReason.DEAD;
				break;
			}
			reason = ResultReason.COMPLETED;
			if (ordinary != null && awardedLevel != state.progress().level()) { farmStop = FarmStop.LEVEL_UP; break; }
			if (champion) { farmStop = FarmStop.CHAMPION_TERMINAL; break; }
			if ((request.targetItemId() > 0) && (acquisitionTargetDelta >= request.maximumTargetAmount()))
			{
				break;
			}
		}

		final int nextLevel = request.levelForExperience().levelFor(experience);
		final Progress progress = new Progress(nextLevel, experience, skillPoints, experienceBeforeDeath);
		final Vitals vitals = new Vitals(hp, state.vitals().maximumHp(), mp, state.vitals().maximumMp(), dead ? 0 : state.vitals().currentCp(), state.vitals().maximumCp());
		deltas.values().removeIf(value -> value == 0);
		if (ordinaryRewards)
		{
			final var footprint = ordinaryFootprint(state.inventory(), deltas, ordinaryItemFacts, itemWeight);
			addedWeight = footprint.addedWeight();
			addedSlots = footprint.addedSlots();
			newNonStackable = footprint.newNonStackableObjects();
		}
		final InventoryDelta inventoryDelta = new InventoryDelta(Map.copyOf(deltas), addedWeight, addedSlots, newNonStackable);
		final var settlement = ordinaryRewards && (normalVictories > 0 || championAward != null)
			? new FarmSettlement(earnedExperience, earnedSkillPoints, creditedLoot, championAward) : null;
		final FarmWindow farmWindow;
		if (championFarm)
		{
			final List<Evidence> outcomes = evidence == null ? List.of()
				: firstAvoided == null || firstAvoided == evidence ? List.of(evidence) : List.of(firstAvoided, evidence);
			final FarmStop stop = farmStop != null ? farmStop : switch (reason)
			{
				case DEAD -> FarmStop.DEAD;
				case RESOURCE_RESERVE -> FarmStop.RESOURCE_RESERVE;
				case COMPLETED -> elapsed == batchBudget ? FarmStop.TIME_BUDGET : FarmStop.ENCOUNTER_LIMIT;
				case TIME_BUDGET -> FarmStop.TIME_BUDGET;
				default -> FarmStop.STATE_OR_CAPACITY;
			};
			final long recoveryMillis = recovery == null ? 0 : recovery.millis();
			if (recovery != null)
			{
				recovery = new FarmRecovery(recovery.ticks(), recovery.millis(), recovery.before(), recovery.after(), normalVictories - winsBeforeRecovery);
			}
			final long continuationMillis = normalAlternativeEnd < 0 ? 0
				: elapsed - normalAlternativeEnd - (recoveryStart >= normalAlternativeEnd ? recoveryMillis : 0);
			farmWindow = new FarmWindow(outcomes, batchBudget, carriedMillis, elapsed - carriedMillis - disengageMillis - searchMillis - recoveryMillis,
				disengageMillis, searchMillis, batchBudget - elapsed, alternative, alternativeSettled, stop, continuationNormalWins,
				continuationMillis, recovery, reserveCause);
		}
		else { farmWindow = null; }
		return new BatchResult(reason, encounters, elapsed, progress, vitals, inventoryDelta, Map.copyOf(groundLosses), random.state(), dead,
			acquisitionTargetDelta, manorSowAttempts, manorHarvestAttempts, ordinary == null ? null : ordinary.withPoints(points, nextLevel), nextFight, evidence, normalVictories, settlement, farmWindow);
	}

	private static Vitals encounterVitals(PhantomBackgroundState state, double hp, double mp)
	{
		final var original = state.vitals();
		return new Vitals(hp, original.maximumHp(), mp, original.maximumMp(), original.currentCp(), original.maximumCp());
	}

	private static CastEncounter ordinaryCast(BatchRequest request, Vitals vitals)
	{
		final var state = request.state();
		return castEncounter(state.combat(), vitals, state.loadout().skillMpPerEncounter(), request.target(), request.mechanics(), List.of());
	}

	private static boolean ordinaryReady(BatchRequest request, Vitals vitals)
	{
		return request.mechanics() != null ? ordinaryCast(request, vitals).viable()
			: viableEncounter(request.state().combat(), vitals, request.state().loadout().skillMpPerEncounter(), request.target());
	}

	private static PhantomBackgroundRest.Need ordinaryNeed(BatchRequest request, Vitals vitals, PhantomBackgroundRest.Facts facts, long budget)
	{
		return PhantomBackgroundRest.encounterNeed(request.state(), vitals, request.target(), request.rewardPolicy(), request.mechanics(), facts, budget);
	}

	private static ReserveCause reserveCause(BatchRequest request, Vitals vitals, boolean hasUpkeep, long budget)
	{
		if (!hasUpkeep) { return ReserveCause.MANDATORY_ITEMS; }
		return switch (ordinaryNeed(request, vitals, null, budget))
		{
			case HP -> ReserveCause.HP;
			case MP -> ReserveCause.MP;
			case HP_AND_MP -> ReserveCause.HP_AND_MP;
			case UNSUPPORTED_ENCOUNTER -> ReserveCause.UNSUPPORTED_ENCOUNTER;
			default -> ReserveCause.OTHER;
		};
	}

	private static FarmRecovery paidRecovery(BatchRequest request, Vitals before, PhantomBackgroundRest.Facts facts,
		long budget, long left, long encounterMillis)
	{
		final int period = facts.periodMillis();
		final long availableTicks = left / period;
		if (availableTicks == 0) { return null; }
		final var need = ordinaryNeed(request, before, facts, budget);
		if (!PhantomBackgroundRest.recoveryNeeded(need)) { return null; }
		final var maximum = facts.recover(before, availableTicks);
		if (!PhantomBackgroundRest.useful(need, before, maximum)) { return null; }
		final long ticksBeforeFight = Math.max(0, left - encounterMillis) / period;
		final boolean canFight = ticksBeforeFight > 0 && ordinaryReady(request, facts.recover(before, ticksBeforeFight));
		// Readiness is monotone for this fixed target and loadout. For a tail, skip any surplus ticks once the same gain is reached.
		long minimum = 1;
		long maximumTicks = canFight ? ticksBeforeFight : availableTicks;
		while (minimum < maximumTicks)
		{
			final long middle = (minimum + maximumTicks) / 2;
			final var result = facts.recover(before, middle);
			if (canFight ? ordinaryReady(request, result) : maximum.equals(result)) { maximumTicks = middle; }
			else { minimum = middle + 1; }
		}
		return new FarmRecovery(minimum, minimum * period, before, facts.recover(before, minimum), 0);
	}

	private static boolean farmSettlementFits(Map<Integer, Long> credited, Map<Integer, Long> lost, DropRoll roll)
	{
		final int limit = 2 * MAX_GROUND_LOSS_ITEM_IDS;
		if (credited.size() + lost.size() + roll.acquiredItemCounts().size() + roll.groundLosses().size() <= limit)
		{
			return true;
		}
		final var items = new HashSet<>(credited.keySet());
		items.addAll(lost.keySet());
		items.addAll(roll.acquiredItemCounts().keySet());
		items.addAll(roll.groundLosses().keySet());
		return items.size() <= limit;
	}

	private static double remainingHp(PhantomBackgroundState state, Target target, CastEncounter cast, long millis, double hp, DeterministicRandom random)
	{
		if (cast != null) { return cast.remainingHp(); }
		final double incoming = incomingDamage(state.combat(), target, millis, random);
		return Math.max(0, Math.min(state.vitals().maximumHp(), hp + state.combat().hpRegenPerSecond() * (millis / 1000d)) - incoming);
	}

	/** Partition only ordinary awards. The prospective deltas are the net writes the transaction will perform. */
	private static DropRoll ordinaryPickup(InventoryFacts inventory, DropRoll roll, Map<Integer, Long> prospective,
		Map<Integer, Drop> itemFacts, IntUnaryOperator itemWeight, long maximumAdena, boolean limitExistingStacks)
	{
		final Map<Integer, Long> accepted = new LinkedHashMap<>();
		final Map<Integer, Long> losses = new LinkedHashMap<>(roll.groundLosses());
		final long occupiedSlots = inventory.usedSlots() + inventory.objects().stream().filter(object -> object.location() == PhantomBackgroundState.ItemLocation.PAPERDOLL).count();
		var footprint = ordinaryFootprint(inventory, prospective, itemFacts, itemWeight);
		final Comparator<Drop> order = Comparator.comparingInt(Drop::groupOrdinal).thenComparingInt(Drop::itemOrdinal).thenComparingInt(Drop::itemId);
		for (Drop drop : roll.facts().values().stream().sorted(order).toList())
		{
			final int itemId = drop.itemId();
			final long awarded = roll.acquiredItemCounts().getOrDefault(itemId, 0L);
			final long previousDelta = prospective.getOrDefault(itemId, 0L);
			long pickup = drop.stackable() ? awarded : Math.min(awarded, MAX_NEW_NON_STACKABLE_OBJECTS);
			if (drop.itemWeight() > 0)
			{
				final long load = Math.addExact(inventory.currentLoad(), footprint.addedWeight());
				pickup = Math.min(pickup, Math.max(0, inventory.maximumLoad() - load) / drop.itemWeight());
			}
			if (drop.stackable())
			{
				final long currentCount = inventory.objects().stream().filter(object -> object.itemId() == itemId && object.location() == PhantomBackgroundState.ItemLocation.INVENTORY).mapToLong(ItemObject::count).sum();
				final long limit = itemId == 57 ? maximumAdena : Long.MAX_VALUE;
				pickup = Math.min(pickup, Math.max(0, limit - Math.addExact(currentCount, previousDelta)));
			}
			while (pickup > 0)
			{
				prospective.put(itemId, Math.addExact(previousDelta, pickup));
				final var trial = ordinaryFootprint(inventory, prospective, itemFacts, itemWeight);
				final boolean growsSlots = trial.addedSlots() > footprint.addedSlots();
				if (trial.accepted() && ((!growsSlots && !limitExistingStacks) || occupiedSlots + trial.addedSlots() <= inventory.maximumSlots()))
				{
					footprint = trial;
					break;
				}
				pickup = drop.stackable() ? 0 : pickup - 1;
			}
			if (pickup == 0) { prospective.put(itemId, previousDelta); }
			if (pickup < awarded)
			{
				losses.merge(itemId, awarded - pickup, Math::addExact);
			}
			if (pickup > 0) { accepted.put(itemId, pickup); }
		}
		return new DropRoll(accepted, roll.acquisitionCounts(), losses, roll.facts());
	}

	private static InventoryCheck ordinaryFootprint(InventoryFacts inventory, Map<Integer, Long> deltas, Map<Integer, Drop> facts, IntUnaryOperator itemWeight)
	{
		long weight = 0;
		int slots = 0;
		int newObjects = 0;
		for (var change : deltas.entrySet())
		{
			final long delta = change.getValue();
			if (delta == 0) { continue; }
			final int itemId = change.getKey();
			final Drop drop = facts.get(itemId);
			weight = Math.addExact(weight, Math.multiplyExact(delta, drop == null ? itemWeight.applyAsInt(itemId) : drop.itemWeight()));
			final var existing = inventory.objects().stream().filter(object -> object.itemId() == itemId && object.location() == PhantomBackgroundState.ItemLocation.INVENTORY);
			if (delta > 0)
			{
				if (drop != null && !drop.stackable())
				{
					if (delta > MAX_NEW_NON_STACKABLE_OBJECTS - newObjects) { return InventoryCheck.rejected(ResultReason.OBJECT_CAP); }
					newObjects += (int) delta;
					slots += (int) delta;
				}
				else if (existing.findAny().isEmpty()) { slots++; }
			}
			else
			{
				long remaining = -delta;
				for (var object : existing.toList())
				{
					if (remaining < object.count()) { break; }
					remaining -= object.count();
					slots--;
				}
			}
		}
		return changedObjectCount(inventory, deltas, facts) <= MAX_CHANGED_ITEM_OBJECTS
			? new InventoryCheck(true, ResultReason.COMPLETED, weight, slots, newObjects) : InventoryCheck.rejected(ResultReason.OBJECT_CAP);
	}

	private static DropRoll addAcquisitionAward(DropRoll roll, int itemId, long count, boolean stackable, int weight)
	{
		final Map<Integer, Long> items = new LinkedHashMap<>(roll.acquiredItemCounts());
		items.merge(itemId, count, Math::addExact);
		final Map<Integer, Long> acquisition = new LinkedHashMap<>(roll.acquisitionCounts());
		acquisition.merge(itemId, count, Math::addExact);
		final Map<Integer, Drop> facts = new LinkedHashMap<>(roll.facts());
		facts.put(itemId, new Drop(itemId, -1, Integer.MAX_VALUE, 100, 100, count, count, 1, null, 1, 100, stackable, weight, DropDisposition.ACQUIRE, DropOrigin.ACQUISITION_TARGET));
		return new DropRoll(Map.copyOf(items), Map.copyOf(acquisition), roll.groundLosses(), Map.copyOf(facts));
	}

	public static Rewards calculateRewards(int actorLevel, Target target, RewardPolicy policy, CombatFacts combat) { return calculateRewards(actorLevel, target, policy, combat, null); }

    public static Rewards calculateRewards(int actorLevel, Target target, RewardPolicy policy, CombatFacts combat, PhantomBackgroundSimulationPolicy ordinary)
	{
		return calculateRewards(actorLevel, target, policy, combat, ordinary, null);
	}

	private static Rewards calculateRewards(int actorLevel, Target target, RewardPolicy policy, CombatFacts combat, PhantomBackgroundSimulationPolicy ordinary, Tier champion)
	{
		final int levelDifference = actorLevel - target.level();
		double experience = 0;
		double skillPoints = 0;
		if ((levelDifference < policy.maximumLevelDifference()) && (levelDifference > -policy.maximumLevelDifference()))
		{
			experience = Math.max(0, (long) (target.baseExperience() * policy.experienceRate()));
			skillPoints = Math.max(0, (int) (target.baseSkillPoints() * policy.skillPointRate()));
			if ((actorLevel > 84) && (levelDifference <= -3))
			{
				final double multiplier = switch (levelDifference)
				{
					case -3 -> 0.97;
					case -4 -> 0.67;
					case -5 -> 0.42;
					case -6 -> 0.25;
					case -7 -> 0.15;
					case -8 -> 0.09;
					case -9 -> 0.05;
					case -10 -> 0.03;
					default -> 1;
				};
				experience *= multiplier;
				skillPoints *= multiplier;
			}
		}
		if (champion != null)
		{
			experience *= champion.expSp();
			skillPoints *= champion.expSp();
		}
		if (ordinary != null)
        {
            final var award = PhantomBackgroundRewardKernel.award(Math.round(experience), (int) skillPoints, ordinary.points(), 0, ordinary, champion == null || champion.vitality());
            return new Rewards(award.experience(), award.skillPoints());
        }
        experience *= combat.experienceMultiplier() * (1 - combat.servitorExperienceMultiplier());
		skillPoints *= combat.skillPointMultiplier();
		return new Rewards(Math.max(0, Math.round(experience)), Math.max(0, (long) skillPoints));
	}

	public static long calculateDeathExperienceLoss(DeathPolicy policy, ExperienceTable experienceTable, int level, long currentExperience)
	{
		if ((level < 1) || (level > experienceTable.maximumLevel()))
		{
			return 0;
		}
		final boolean maximumLevel = level == experienceTable.maximumLevel();
		final long levelStart = experienceTable.experienceForLevel(maximumLevel ? level - 1 : level);
		final long nextLevel = experienceTable.experienceForLevel(maximumLevel ? level : level + 1);
		final double lossPercent = policy.lossPercent(level) * policy.normalMonsterReductionMultiplier();
		final long calculated = Math.round((nextLevel - levelStart) * lossPercent / 100d);
		return Math.min(Math.min(calculated, currentExperience), Math.round((nextLevel - levelStart) * 0.10d));
	}

	private static long encounterMillis(CombatFacts combat, Target target, DeterministicRandom random)
	{
		return Math.clamp(Math.round(baseEncounterMillis(combat, target) * random.variance()), MIN_ENCOUNTER_MILLIS, MAX_ENCOUNTER_MILLIS);
	}

	private static long baseEncounterMillis(CombatFacts combat, Target target)
	{
		final boolean magic = combat.modelKind() == ModelKind.MAGIC;
		final double offense = magic ? combat.magicOffense() : combat.physicalOffense();
		final double targetDefense = magic ? target.magicDefense() : target.physicalDefense();
		final double speed = magic ? combat.castSpeed() : combat.attackSpeed();
		final double effectiveDamage = Math.max(1, offense * 100d / (targetDefense + 100d));
		final double cyclesPerSecond = Math.max(0.1, speed / 500d);
		return Math.round((target.maximumHp() / (effectiveDamage * cyclesPerSecond)) * 1000d);
	}

	public static CastCycle plainPhysicalCycle(CombatFacts combat, Target target)
	{
		final double damage = Math.max(1, combat.physicalOffense() * 100d / (target.physicalDefense() + 100d));
		final long millis = Math.max(1, (long) Math.ceil(1000d / Math.max(0.1, combat.attackSpeed() / 500d)));
		return new CastCycle(damage, millis, millis);
	}

	private static double incomingDamage(CombatFacts combat, Target target, long encounterMillis, DeterministicRandom random)
	{
		return incomingDamage(combat, target, encounterMillis) * random.variance();
	}

	/** The same incoming-damage estimate for an independently chosen exposure window. */
	public static double incomingDamage(CombatFacts combat, Target target, double encounterMillis)
	{
		final boolean targetMagic = target.magicOffense() > target.physicalOffense();
		final double offense = targetMagic ? target.magicOffense() : target.physicalOffense();
		final double defense = targetMagic ? combat.magicDefense() : combat.physicalDefense();
		final double speed = targetMagic ? target.castSpeed() : target.attackSpeed();
		final double perCycle = Math.max(1, offense * 100d / (defense + 100d));
		final double cycles = (encounterMillis / 1000d) * Math.max(0.1, speed / 500d);
		return perCycle * cycles;
	}

	/** Planning hint from the same approximation, without RNG or the simulation's time compression. */
	public static EncounterEstimate estimateEncounter(CombatFacts combat, Target target)
	{
		Objects.requireNonNull(combat, "combat"); Objects.requireNonNull(target, "target");
		final long millis = Math.max(MIN_ENCOUNTER_MILLIS, baseEncounterMillis(combat, target));
		return new EncounterEstimate(millis, incomingDamage(combat, target, millis));
	}

	/** No predicted regeneration, consumables or free shots are credited before a native action. */
	public static boolean viableEncounter(CombatFacts combat, Vitals vitals, double requiredMp, Target target)
	{
		return viableEncounter(combat, vitals, requiredMp, target, List.of());
	}

	public static boolean viableEncounter(CombatFacts combat, Vitals vitals, double requiredMp, Target target, List<Target> additionalThreats)
	{
		if (!Double.isFinite(requiredMp) || requiredMp < 0 || vitals.currentMp() < requiredMp || vitals.currentHp() <= 0 || !target.normalMonster()) { return false; }
		final EncounterEstimate estimate = estimateEncounter(combat, target);
		double incoming = estimate.incomingDamage();
		for (Target threat : additionalThreats) { incoming += incomingDamage(combat, threat, estimate.durationMillis()); }
		return estimate.durationMillis() <= org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.MAXIMUM_TIMEOUT_MILLIS && Double.isFinite(incoming) && incoming < vitals.currentHp();
	}

	public record EncounterEstimate(long durationMillis, double incomingDamage) { }

	/** Shared plain-hit estimate for one cast and its repeat interval. */
	public static Optional<CastCycle> estimateCastCycle(CombatFacts combat, Target target, Mechanics mechanics)
	{
		final boolean magic = mechanics.kind() == DamageKind.MAGIC;
		// A deterministic reduction envelope must never be presented as guaranteed full-power drain.
		if (magic && (mechanics.magicLevel() > 0 && target.level() > mechanics.magicLevel() || target.castDefense().magicSuccessResistance() > 1))
		{ return Optional.empty(); }
		final int elementDiff = mechanics.element() < 0 ? 0 : mechanics.elementPower() - target.castDefense().elements().get(mechanics.element());
		final double attribute = elementDiff >= 0 ? 1 : Math.max(0.975 - Math.sqrt(Math.pow(-elementDiff, 3) / 2) * 0.0001, 0.75);
		final double damage = Math.max(1, Math.floor((magic ? 91d * Math.sqrt(combat.magicOffense()) * mechanics.power() / Math.max(1, target.magicDefense())
			: 76d * (combat.physicalOffense() + mechanics.power()) / Math.max(1, target.physicalDefense())) * attribute * mechanics.damageMultiplier()));
		final double speed = Math.max(1, magic ? combat.castSpeed() : combat.attackSpeed());
		long castMillis = mechanics.staticCast() ? mechanics.castMillis() : (long) (mechanics.castMillis() * (magic ? 333d : 300d) / speed);
		if (magic && mechanics.castMillis() > 550) { castMillis = Math.max(550, castMillis); }
		if (!magic && mechanics.castMillis() >= 500) { castMillis = Math.max(500, castMillis); }
		castMillis = Math.max(1, castMillis);
		return Optional.of(new CastCycle(damage, castMillis, Math.max(castMillis, mechanics.reuseMillis())));
	}

	public record CastCycle(double damagePerCast, long castMillis, long intervalMillis) { }

	/** Baseline native plain-hit formulas, without criticals, shots, buffs or a promise of retail equivalence. */
	public static CastEncounter castEncounter(CombatFacts combat, Vitals vitals, double mpPerCast, Target target, Mechanics mechanics, List<Target> threats)
	{
		final var estimate = threats.size() > 64 ? Optional.<CastCycle>empty() : estimateCastCycle(combat, target, mechanics);
		if (estimate.isEmpty())
		{ return new CastEncounter(false, "unsupported_magic_success_or_threat_envelope", 0, 0, 0, 0, 0, 0, vitals.currentHp()); }
		final var action = estimate.get();
		final double damage = action.damagePerCast();
		final long castMillis = action.castMillis();
		final long cycle = action.intervalMillis();
		final double needed = Math.ceil(target.maximumHp() / damage);
		if (!Double.isFinite(needed) || needed > 256 || needed < 1) { return new CastEncounter(false, "cast_limit", 0, 0, 0, damage, 0, 0, vitals.currentHp()); }
		final int casts = (int) needed;
		final long duration = castMillis + (casts - 1L) * cycle;
		final double mp = mpPerCast * casts;
		if (!target.normalMonster() || vitals.currentHp() <= 0 || !Double.isFinite(mpPerCast) || mpPerCast < 0 || !Double.isFinite(mp) || mp > vitals.currentMp())
		{ return new CastEncounter(false, "resource_or_target", duration, casts, mp, damage, 0, 0, vitals.currentHp()); }
		if (duration > org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.MAXIMUM_TIMEOUT_MILLIS)
		{ return new CastEncounter(false, "encounter_timeout", duration, casts, mp, damage, 0, 0, vitals.currentHp()); }
		double hp = vitals.currentHp();
		double remaining = target.maximumHp();
		double incomingTotal = 0;
		double restored = 0;
		for (int index = 0; index < casts; index++)
		{
			final long interval = index == 0 ? castMillis : cycle;
			double incoming = incomingDamage(combat, target, interval);
			for (Target threat : threats) { incoming += incomingDamage(combat, threat, interval); }
			incomingTotal += incoming;
			hp -= incoming;
			if (!Double.isFinite(hp) || hp <= 0) { return new CastEncounter(false, "predicted_death_before_hit", duration, casts, mp, damage, incomingTotal, restored, 0); }
			final double dealt = Math.min(remaining, damage);
			remaining -= dealt;
			final double heal = Math.min(vitals.maximumHp() - hp, dealt * mechanics.drainRatio());
			hp += heal;
			restored += heal;
		}
		return new CastEncounter(true, "ready", duration, casts, mp, damage, incomingTotal, restored, hp);
	}

	public record CastEncounter(boolean viable, String reason, long durationMillis, int casts, double requiredMp, double damagePerCast, double incomingDamage, double restoredHp, double remainingHp) { }

	private static DropRoll rollDrops(Target target, DeterministicRandom random)
	{
		return rollDrops(target, random, null, 0);
	}

	private static DropRoll rollChampionLoot(Tier tier, int actorLevel, DeterministicRandom random)
	{
		final Target source = tier.target();
		final List<Drop> spoil = source.drops().stream().filter(drop -> drop.origin() == DropOrigin.ORDINARY_SPOIL).toList();
		final Target death = new Target(source.npcId(), source.level(), true, source.maximumHp(), source.maximumMp(), source.physicalOffense(),
			source.magicOffense(), source.physicalDefense(), source.magicDefense(), source.attackSpeed(), source.castSpeed(), source.baseExperience(),
			source.baseSkillPoints(), source.drops().stream().filter(drop -> drop.origin() != DropOrigin.ORDINARY_SPOIL).toList(), source.maximumRandomDropOccurrences());
		final DropRoll deathLoot = rollDrops(death, random, tier, actorLevel);
		if (!tier.spoilRewards()) { return deathLoot; }
		final DropRoll spoilLoot = rollDrops(new Target(source.npcId(), source.level(), true, source.maximumHp(), source.maximumMp(), source.physicalOffense(),
			source.magicOffense(), source.physicalDefense(), source.magicDefense(), source.attackSpeed(), source.castSpeed(), source.baseExperience(),
			source.baseSkillPoints(), spoil, source.maximumRandomDropOccurrences()), random);
		final List<Award> extra = new ArrayList<>();
		addChampionExtra(extra, tier, actorLevel, random);
		final Map<Integer, Long> items = new LinkedHashMap<>(spoilLoot.acquiredItemCounts());
		final Map<Integer, Long> losses = new LinkedHashMap<>(spoilLoot.groundLosses());
		final Map<Integer, Drop> facts = new LinkedHashMap<>(spoilLoot.facts());
		addAwards(items, new LinkedHashMap<>(), losses, facts, extra);
		return mergeRolls(deathLoot, new DropRoll(items, Map.of(), losses, facts));
	}

	private static void addChampionExtra(List<Award> awards, Tier tier, int actorLevel, DeterministicRandom random)
	{
		final int chance = tier.target().level() < actorLevel ? tier.lowerRewardChance() : tier.higherRewardChance();
		if (random.nextInt(100) < chance)
		{
			for (Drop drop : tier.bonusDrops()) { awards.add(new Award(drop, drop.minimumCount())); }
		}
	}

	private static DropRoll rollDrops(Target target, DeterministicRandom random, Tier tier, int actorLevel)
	{
		final Map<Integer, Long> items = new LinkedHashMap<>();
		final Map<Integer, Long> acquisitionCounts = new LinkedHashMap<>();
		final Map<Integer, Long> groundLosses = new LinkedHashMap<>();
		final Map<Integer, Drop> facts = new HashMap<>();
		final List<Drop> sorted = target.drops().stream().sorted(Comparator.comparingInt(Drop::groupOrdinal).thenComparingInt(Drop::itemOrdinal).thenComparingInt(Drop::itemId)).toList();
		final Map<Integer, List<Drop>> groups = new LinkedHashMap<>();
		for (Drop drop : sorted)
		{
			if (drop.groupOrdinal() >= 0)
			{
				groups.computeIfAbsent(drop.groupOrdinal(), _ -> new ArrayList<>()).add(drop);
			}
		}
		if (target.maximumRandomDropOccurrences() > 0)
		{
			int remainingOccurrences = target.maximumRandomDropOccurrences();
			final List<Award> calculated = new ArrayList<>();
			final List<Award> randomAwards = new ArrayList<>();
			Award cached = null;
			for (List<Drop> group : groups.values())
			{
				double cumulative = 0;
				for (Drop drop : group)
				{
					cumulative = drop.chanceMultiplier() == 1 ? cumulative + drop.rawItemChance() : drop.rawItemChance();
					final double chance = cumulative * (drop.rawGroupChance() / 100d) * drop.chanceMultiplier();
					if ((remainingOccurrences == 0) && (chance < 100) && !calculated.isEmpty())
					{
						if ((drop.chanceMultiplier() == 1) && !randomAwards.isEmpty())
						{
							cached = randomAwards.removeFirst();
							calculated.remove(cached);
						}
						remainingOccurrences = 1;
					}
					if (!passesLevelGap(drop, random) || ((random.nextDouble() * 100) >= chance))
					{
						continue;
					}
					final long amount = scaledAmount(drop, random);
					if (amount > 0)
					{
						final Award award = new Award(drop, amount);
						calculated.add(award);
						if (isRandomOccurrence(drop, chance))
						{
							remainingOccurrences--;
							if (drop.chanceMultiplier() == 1)
							{
								randomAwards.add(award);
							}
						}
					}
					if (drop.chanceMultiplier() == 1)
					{
						break;
					}
				}
			}
			if ((remainingOccurrences > 0) && (cached != null))
			{
				calculated.add(cached);
			}
			if (tier != null && tier.groupRewards()) { addChampionExtra(calculated, tier, actorLevel, random); }
			addAwards(items, acquisitionCounts, groundLosses, facts, calculated);
		}

		if (target.maximumRandomDropOccurrences() > 0)
		{
			int remainingOccurrences = target.maximumRandomDropOccurrences();
			final List<Award> calculated = new ArrayList<>();
			final List<Award> randomAwards = new ArrayList<>();
			Award cached = null;
			for (Drop drop : sorted)
			{
				if (drop.groupOrdinal() >= 0)
				{
					continue;
				}
				if ((remainingOccurrences == 0) && (drop.rawItemChance() < 100) && !calculated.isEmpty())
				{
					cached = randomAwards.removeFirst();
					calculated.remove(cached);
					remainingOccurrences = 1;
				}
				if (!passesLevelGap(drop, random))
				{
					continue;
				}
				final double chance = drop.rawItemChance() * drop.chanceMultiplier();
				if ((random.nextDouble() * 100) >= chance)
				{
					continue;
				}
				final long amount = scaledAmount(drop, random);
				if (amount > 0)
				{
					final Award award = new Award(drop, amount);
					calculated.add(award);
					if (isRandomOccurrence(drop, drop.rawItemChance()))
					{
						remainingOccurrences--;
						randomAwards.add(award);
					}
				}
			}
			if ((remainingOccurrences > 0) && (cached != null))
			{
				calculated.add(cached);
			}
			if (tier != null && tier.ungroupedRewards()) { addChampionExtra(calculated, tier, actorLevel, random); }
			addAwards(items, acquisitionCounts, groundLosses, facts, calculated);
		}
		else if (tier != null && tier.ungroupedRewards())
		{
			final List<Award> extra = new ArrayList<>();
			addChampionExtra(extra, tier, actorLevel, random);
			addAwards(items, acquisitionCounts, groundLosses, facts, extra);
		}
		return new DropRoll(Map.copyOf(items), Map.copyOf(acquisitionCounts), Map.copyOf(groundLosses), Map.copyOf(facts));
	}

	private static DropRoll rollSpoil(List<Drop> drops, DeterministicRandom random)
	{
		final Map<Integer, Long> items = new LinkedHashMap<>();
		final Map<Integer, Long> acquisition = new LinkedHashMap<>();
		final Map<Integer, Drop> facts = new LinkedHashMap<>();
		for (Drop drop : drops)
		{
			if (passesLevelGap(drop, random) && ((random.nextDouble() * 100) < (drop.rawItemChance() * drop.chanceMultiplier())))
			{
				final long amount = scaledAmount(drop, random);
				if (amount > 0)
				{
					items.merge(drop.itemId(), amount, Math::addExact);
					acquisition.merge(drop.itemId(), amount, Math::addExact);
					facts.put(drop.itemId(), drop);
				}
			}
		}
		return new DropRoll(Map.copyOf(items), Map.copyOf(acquisition), Map.of(), Map.copyOf(facts));
	}

	private static DropRoll mergeRolls(DropRoll left, DropRoll right)
	{
		final Map<Integer, Long> items = mergeCounts(left.acquiredItemCounts(), right.acquiredItemCounts());
		final Map<Integer, Long> acquisition = mergeCounts(left.acquisitionCounts(), right.acquisitionCounts());
		final Map<Integer, Long> losses = mergeCounts(left.groundLosses(), right.groundLosses());
		final Map<Integer, Drop> facts = new LinkedHashMap<>(left.facts());
		facts.putAll(right.facts());
		return new DropRoll(Map.copyOf(items), Map.copyOf(acquisition), Map.copyOf(losses), Map.copyOf(facts));
	}

	private static Map<Integer, Long> mergeCounts(Map<Integer, Long> left, Map<Integer, Long> right)
	{
		final Map<Integer, Long> result = new LinkedHashMap<>(left);
		right.forEach((itemId, count) -> result.merge(itemId, count, Math::addExact));
		return result;
	}

	private static boolean isRandomOccurrence(Drop drop, double effectiveChance)
	{
		return drop.configuredChanceMultiplier() == null ? effectiveChance < 100 : (effectiveChance * drop.configuredChanceMultiplier()) < 100;
	}

	private static void addAwards(Map<Integer, Long> items, Map<Integer, Long> acquisitionCounts, Map<Integer, Long> groundLosses, Map<Integer, Drop> facts, List<Award> awards)
	{
		for (Award award : awards)
		{
			if (award.drop().disposition() == DropDisposition.ACQUIRE)
			{
				items.merge(award.drop().itemId(), award.amount(), Math::addExact);
				if (award.drop().origin() == DropOrigin.ACQUISITION_TARGET)
				{
					acquisitionCounts.merge(award.drop().itemId(), award.amount(), Math::addExact);
				}
				facts.merge(award.drop().itemId(), award.drop(), (first, next) -> Comparator.comparingInt(Drop::groupOrdinal).thenComparingInt(Drop::itemOrdinal).thenComparingInt(Drop::itemId).compare(first, next) <= 0 ? first : next);
			}
			else
			{
				groundLosses.merge(award.drop().itemId(), award.amount(), Math::addExact);
			}
		}
	}

	private static boolean passesLevelGap(Drop drop, DeterministicRandom random)
	{
		return (random.nextDouble() * 100) <= drop.levelGapChance();
	}

	private static long scaledAmount(Drop drop, DeterministicRandom random)
	{
		final long raw = random.nextLong(drop.minimumCount(), drop.maximumCount());
		return (long) (raw * drop.amountMultiplier());
	}

	private static InventoryCheck inventoryCheck(InventoryFacts inventory, Map<Integer, Long> currentCounts, DropRoll roll, Map<Integer, Long> prospectiveDeltas, long priorWeight, int priorSlots, int priorNewNonStackable)
	{
		long addedWeight = priorWeight;
		int addedSlots = priorSlots;
		int newNonStackable = priorNewNonStackable;
		for (Map.Entry<Integer, Long> entry : roll.acquiredItemCounts().entrySet())
		{
			final Drop drop = roll.facts().get(entry.getKey());
			addedWeight = Math.addExact(addedWeight, Math.multiplyExact(entry.getValue(), drop.itemWeight()));
			if (!drop.stackable())
			{
				if (entry.getValue() > (MAX_NEW_NON_STACKABLE_OBJECTS - newNonStackable))
				{
					return InventoryCheck.rejected(ResultReason.OBJECT_CAP);
				}
				newNonStackable += (int) entry.getValue().longValue();
				addedSlots += (int) entry.getValue().longValue();
			}
			else if (!currentCounts.containsKey(entry.getKey()))
			{
				addedSlots++;
			}
		}
		if (changedObjectCount(inventory, prospectiveDeltas, roll.facts()) > MAX_CHANGED_ITEM_OBJECTS)
		{
			return InventoryCheck.rejected(ResultReason.OBJECT_CAP);
		}
		if ((inventory.currentLoad() + addedWeight) > inventory.maximumLoad())
		{
			return InventoryCheck.rejected(ResultReason.WEIGHT_CAPACITY);
		}
		// Durable v2/SQL usedSlots counts INVENTORY rows; PAPERDOLL also occupies stock slots.
		// Keep that byte contract and count equipment here so inherited overfull data cannot grow.
		final long occupiedSlots = inventory.usedSlots() + inventory.objects().stream().filter(object -> object.location() == PhantomBackgroundState.ItemLocation.PAPERDOLL).count();
		if ((occupiedSlots + addedSlots) > inventory.maximumSlots())
		{
			return InventoryCheck.rejected(ResultReason.SLOT_CAPACITY);
		}
		return new InventoryCheck(true, ResultReason.COMPLETED, addedWeight, addedSlots, newNonStackable);
	}

	private static int changedObjectCount(InventoryFacts inventory, Map<Integer, Long> deltas, Map<Integer, Drop> dropFacts)
	{
		int changed = 0;
		for (Map.Entry<Integer, Long> mutation : deltas.entrySet())
		{
			final long delta = mutation.getValue();
			if (delta == 0)
			{
				continue;
			}
			final List<ItemObject> existing = inventory.objects().stream().filter(object -> (object.itemId() == mutation.getKey()) && (object.location() == PhantomBackgroundState.ItemLocation.INVENTORY)).sorted(Comparator.comparingInt(ItemObject::objectId)).toList();
			if (delta < 0)
			{
				long remaining = -delta;
				for (ItemObject object : existing)
				{
					if (remaining == 0)
					{
						break;
					}
					remaining -= Math.min(remaining, object.count());
					changed++;
				}
			}
			else
			{
				final boolean stackable = !existing.isEmpty() ? existing.getFirst().stackable() : dropFacts.containsKey(mutation.getKey()) && dropFacts.get(mutation.getKey()).stackable();
				changed = Math.addExact(changed, stackable ? 1 : Math.toIntExact(delta));
			}
		}
		return changed;
	}

	private static Map<Integer, Long> itemCounts(InventoryFacts inventory)
	{
		final Map<Integer, Long> result = new HashMap<>();
		for (PhantomBackgroundState.ItemObject object : inventory.objects())
		{
			if (object.location() == PhantomBackgroundState.ItemLocation.INVENTORY)
			{
				result.merge(object.itemId(), object.count(), Math::addExact);
			}
		}
		return result;
	}

	private static boolean has(Map<Integer, Long> counts, int itemId, long amount)
	{
		return (itemId == 0) || (counts.getOrDefault(itemId, 0L) >= amount);
	}

	private static void consume(Map<Integer, Long> counts, Map<Integer, Long> deltas, int itemId, long amount)
	{
		if ((itemId == 0) || (amount == 0))
		{
			return;
		}
		counts.compute(itemId, (_, count) -> count - amount);
		deltas.merge(itemId, -amount, Math::addExact);
	}

	private static void mergeDelta(Map<Integer, Long> deltas, int itemId, long amount)
	{
		if ((itemId != 0) && (amount != 0))
		{
			deltas.merge(itemId, amount, Math::addExact);
		}
	}

	public enum ResultReason
	{
		COMPLETED,
		TIME_BUDGET,
		RESOURCE_RESERVE,
		WEIGHT_CAPACITY,
		SLOT_CAPACITY,
		OBJECT_CAP,
		DEAD,
		STATE_NOT_READY,
		ACQUISITION_INELIGIBLE,
		UNSUPPORTED_CONTEXT,
		UNSUPPORTED_TARGET
	}

	public enum DropDisposition
	{
		ACQUIRE,
		LEAVE_ON_GROUND
	}

	public enum DropOrigin
	{
		ORDINARY,
		ORDINARY_SPOIL,
		INCIDENTAL_DEATH_DROP,
		ACQUISITION_TARGET
	}

	public enum BatchMode
	{
		ORDINARY_DEATH_DROP,
		ACQUISITION_DEATH_DROP,
		ACQUISITION_SPOIL_SWEEP,
		ACQUISITION_MANOR_CROP,
		ACQUISITION_QUEST_COLLECTION
	}

	public record BatchRequest(PhantomBackgroundState state, Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, boolean unsupportedContext, BatchMode mode, int targetItemId, long maximumTargetAmount, boolean acquisitionEligible, ManorFormula manorFormula, QuestFormula questFormula, int maximumEncounters, boolean itemStackable, int itemWeight, Mechanics mechanics)
	{
		public BatchRequest(PhantomBackgroundState state, Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, boolean unsupportedContext, BatchMode mode, int targetItemId, long maximumTargetAmount, boolean acquisitionEligible, ManorFormula manorFormula, QuestFormula questFormula, int maximumEncounters, boolean itemStackable, int itemWeight)
		{ this(state, target, rewardPolicy, deathPolicy, experienceTable, levelForExperience, unsupportedContext, mode, targetItemId, maximumTargetAmount, acquisitionEligible, manorFormula, questFormula, maximumEncounters, itemStackable, itemWeight, null); }

		public BatchRequest(PhantomBackgroundState state, Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, boolean unsupportedContext, Mechanics mechanics)
		{ this(state, target, rewardPolicy, deathPolicy, experienceTable, levelForExperience, unsupportedContext, BatchMode.ORDINARY_DEATH_DROP, 0, 0, true, null, null, MAX_ENCOUNTERS, true, 0, mechanics); }
		public BatchRequest(PhantomBackgroundState state, Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, boolean unsupportedContext)
		{
			this(state, target, rewardPolicy, deathPolicy, experienceTable, levelForExperience, unsupportedContext, BatchMode.ORDINARY_DEATH_DROP, 0, 0, true, null, null, MAX_ENCOUNTERS, true, 0);
		}

		public BatchRequest(PhantomBackgroundState state, Target target, RewardPolicy rewardPolicy, DeathPolicy deathPolicy, ExperienceTable experienceTable, LevelForExperience levelForExperience, boolean unsupportedContext, BatchMode mode, int targetItemId, long maximumTargetAmount, boolean acquisitionEligible)
		{
			this(state, target, rewardPolicy, deathPolicy, experienceTable, levelForExperience, unsupportedContext, mode, targetItemId, maximumTargetAmount, acquisitionEligible, null, null, MAX_ENCOUNTERS, true, 0);
		}

		public BatchRequest
		{
			Objects.requireNonNull(state, "state");
			Objects.requireNonNull(target, "target");
			Objects.requireNonNull(rewardPolicy, "rewardPolicy");
			Objects.requireNonNull(deathPolicy, "deathPolicy");
			Objects.requireNonNull(experienceTable, "experienceTable");
			Objects.requireNonNull(levelForExperience, "levelForExperience");
			Objects.requireNonNull(mode, "mode");
			final boolean manor = mode == BatchMode.ACQUISITION_MANOR_CROP;
			final boolean quest = mode == BatchMode.ACQUISITION_QUEST_COLLECTION;
			if ((mode == BatchMode.ORDINARY_DEATH_DROP) != (targetItemId == 0) || (targetItemId < 0) || (maximumTargetAmount < 0) || ((targetItemId > 0) && (maximumTargetAmount == 0)) || (manor != (manorFormula != null)) || (quest != (questFormula != null)) || (manor && (questFormula != null)) || (quest && (manorFormula != null)) || (maximumEncounters < 1) || (maximumEncounters > MAX_ENCOUNTERS) || (itemWeight < 0))
			{
				throw new IllegalArgumentException("Invalid background acquisition batch contract.");
			}
		}
	}

	public record ManorFormula(int seedItemId, int cropItemId, long expectedSeedCount, int sowChance, int harvestChance, long harvestPayload, int maximumSowAttempts, int maximumHarvestAttempts)
	{
		public ManorFormula
		{
			if ((seedItemId <= 0) || (cropItemId <= 0) || (expectedSeedCount <= 0) || (sowChance <= 0) || (harvestChance < 1) || (harvestPayload < 0) || (maximumSowAttempts < 1) || (maximumSowAttempts > 3) || (maximumHarvestAttempts < 1) || (maximumHarvestAttempts > 3))
			{
				throw new IllegalArgumentException("Invalid background manor formula.");
			}
		}
	}

	public record QuestFormula(int rollBound, int rollThreshold, long maximumGrant, long expectedItemCount, long itemCap)
	{
		public QuestFormula
		{
			if ((rollBound < 0) || (rollThreshold < 0) || (rollThreshold > rollBound) || ((rollBound == 0) != (rollThreshold == 0)) || (maximumGrant <= 0) || (expectedItemCount < 0) || (itemCap <= expectedItemCount))
			{
				throw new IllegalArgumentException("Invalid background quest formula.");
			}
		}
	}

	public record CastDefense(List<Integer> elements, double magicSuccessResistance)
	{
		public CastDefense { elements = List.copyOf(elements); if (elements.size() != 6 || !Double.isFinite(magicSuccessResistance) || magicSuccessResistance < 0) { throw new IllegalArgumentException("Invalid native cast defenses."); } }
		public static CastDefense neutral() { return new CastDefense(List.of(0, 0, 0, 0, 0, 0), 1); }
	}

	public record Target(int npcId, int level, boolean normalMonster, double maximumHp, double maximumMp, double physicalOffense, double magicOffense, double physicalDefense, double magicDefense, double attackSpeed, double castSpeed, double baseExperience, double baseSkillPoints, List<Drop> drops, int maximumRandomDropOccurrences, float vitalityMaximumHp, CastDefense castDefense)
	{
		public Target(int npcId, int level, boolean normalMonster, double maximumHp, double maximumMp, double physicalOffense, double magicOffense, double physicalDefense, double magicDefense, double attackSpeed, double castSpeed, double baseExperience, double baseSkillPoints, List<Drop> drops, int maximumRandomDropOccurrences, float vitalityMaximumHp)
		{ this(npcId, level, normalMonster, maximumHp, maximumMp, physicalOffense, magicOffense, physicalDefense, magicDefense, attackSpeed, castSpeed, baseExperience, baseSkillPoints, drops, maximumRandomDropOccurrences, vitalityMaximumHp, CastDefense.neutral()); }
        public Target(int npcId, int level, boolean normalMonster, double maximumHp, double maximumMp, double physicalOffense, double magicOffense, double physicalDefense, double magicDefense, double attackSpeed, double castSpeed, double baseExperience, double baseSkillPoints, List<Drop> drops, int maximumRandomDropOccurrences)
        {
            this(npcId, level, normalMonster, maximumHp, maximumMp, physicalOffense, magicOffense, physicalDefense, magicDefense, attackSpeed, castSpeed, baseExperience, baseSkillPoints, drops, maximumRandomDropOccurrences, (float) maximumHp);
        }
		public Target
		{
			Objects.requireNonNull(castDefense, "castDefense");
			if ((npcId <= 0) || (level < 1) || !Double.isFinite(maximumHp) || (maximumHp <= 0) || !Double.isFinite(maximumMp) || (maximumMp < 0) || !Double.isFinite(baseExperience) || (baseExperience < 0) || !Double.isFinite(baseSkillPoints) || (baseSkillPoints < 0) || (maximumRandomDropOccurrences < 0) || !Float.isFinite(vitalityMaximumHp) || vitalityMaximumHp <= 0)
			{
				throw new IllegalArgumentException("Invalid background target.");
			}
			drops = List.copyOf(drops);
			if (drops.stream().filter(drop -> drop.disposition() == DropDisposition.LEAVE_ON_GROUND).map(Drop::itemId).distinct().count() > MAX_GROUND_LOSS_ITEM_IDS)
			{
				throw new IllegalArgumentException("Background target exceeds the ground-loss evidence bound.");
			}
		}
	}

	public record Drop(int itemId, int groupOrdinal, int itemOrdinal, double rawGroupChance, double rawItemChance, long minimumCount, long maximumCount, double chanceMultiplier, Double configuredChanceMultiplier, double amountMultiplier, double levelGapChance, boolean stackable, int itemWeight, DropDisposition disposition, DropOrigin origin)
	{
		public Drop(int itemId, int groupOrdinal, int itemOrdinal, double rawGroupChance, double rawItemChance, long minimumCount, long maximumCount, double chanceMultiplier, Double configuredChanceMultiplier, double amountMultiplier, double levelGapChance, boolean stackable, int itemWeight)
		{
			this(itemId, groupOrdinal, itemOrdinal, rawGroupChance, rawItemChance, minimumCount, maximumCount, chanceMultiplier, configuredChanceMultiplier, amountMultiplier, levelGapChance, stackable, itemWeight, DropDisposition.ACQUIRE, DropOrigin.ORDINARY);
		}

		public Drop(int itemId, int groupOrdinal, int itemOrdinal, double rawGroupChance, double rawItemChance, long minimumCount, long maximumCount, double chanceMultiplier, Double configuredChanceMultiplier, double amountMultiplier, double levelGapChance, boolean stackable, int itemWeight, DropDisposition disposition)
		{
			this(itemId, groupOrdinal, itemOrdinal, rawGroupChance, rawItemChance, minimumCount, maximumCount, chanceMultiplier, configuredChanceMultiplier, amountMultiplier, levelGapChance, stackable, itemWeight, disposition, DropOrigin.ORDINARY);
		}

		public Drop
		{
			if ((itemId <= 0) || (groupOrdinal < -1) || (itemOrdinal < 0) || !finiteNonNegative(rawGroupChance) || !finiteNonNegative(rawItemChance) || (minimumCount < 0) || (maximumCount < minimumCount) || !finiteNonNegative(chanceMultiplier) || ((configuredChanceMultiplier != null) && !finiteNonNegative(configuredChanceMultiplier)) || !finiteNonNegative(amountMultiplier) || !Double.isFinite(levelGapChance) || (levelGapChance < 0) || (levelGapChance > 100) || (itemWeight < 0) || (disposition == null) || (origin == null))
			{
				throw new IllegalArgumentException("Invalid background drop fact.");
			}
		}

		private static boolean finiteNonNegative(double value)
		{
			return Double.isFinite(value) && (value >= 0);
		}
	}

	public record RewardPolicy(int maximumLevelDifference, double experienceRate, double skillPointRate)
	{
		public RewardPolicy
		{
			if ((maximumLevelDifference < 1) || !Double.isFinite(experienceRate) || (experienceRate < 0) || !Double.isFinite(skillPointRate) || (skillPointRate < 0))
			{
				throw new IllegalArgumentException("Invalid background reward policy.");
			}
		}
	}

	public interface DeathPolicy
	{
		double lossPercent(int level);

		double normalMonsterReductionMultiplier();
	}

	public interface ExperienceTable
	{
		long experienceForLevel(int level);

		int maximumLevel();
	}

	@FunctionalInterface
	public interface LevelForExperience
	{
		int levelFor(long experience);
	}

	public record Rewards(long experience, long skillPoints)
	{
	}

	public record InventoryDelta(Map<Integer, Long> itemDeltas, long addedWeight, int addedSlots, int newNonStackableObjects)
	{
		public InventoryDelta
		{
			itemDeltas = Map.copyOf(itemDeltas);
		}
	}

	public record FarmSettlement(long experience, long skillPoints, Map<Integer, Long> creditedLoot, RewardTotals championAward)
	{
		public FarmSettlement { creditedLoot = Map.copyOf(creditedLoot); }
	}

	public record RewardTotals(long experience, long skillPoints, long credited, long lost, long adena, long lostAdena)
	{
		public static RewardTotals of(long experience, long skillPoints, Map<Integer, Long> credited, Map<Integer, Long> lost)
		{
			return new RewardTotals(experience, skillPoints, credited.values().stream().mapToLong(Long::longValue).sum(),
				lost.values().stream().mapToLong(Long::longValue).sum(), credited.getOrDefault(57, 0L), lost.getOrDefault(57, 0L));
		}

		RewardTotals excluding(RewardTotals other)
		{
			return new RewardTotals(experience - other.experience, skillPoints - other.skillPoints, credited - other.credited,
				lost - other.lost, adena - other.adena, lostAdena - other.lostAdena);
		}
	}

	public enum FarmStop
	{
		TIME_BUDGET, ENCOUNTER_LIMIT, NO_FRESH_OPPORTUNITY, ALTERNATIVE_LIMIT, LEVEL_UP, DEAD, CHAMPION_TERMINAL, RESOURCE_RESERVE, STATE_OR_CAPACITY
	}

	public enum ReserveCause
	{
		HP, MP, HP_AND_MP, MANDATORY_ITEMS, UNSUPPORTED_ENCOUNTER, OTHER
	}

	public record FarmRecovery(long ticks, long millis, Vitals before, Vitals after, int normalWinsAfter)
	{
		public FarmRecovery
		{
			if (ticks <= 0 || millis < ticks || millis > MAX_ELAPSED_MILLIS || millis % ticks != 0
				|| before.currentHp() <= 0 || after.currentHp() < before.currentHp() || after.currentMp() < before.currentMp()
				|| before.equals(after) || before.currentCp() != after.currentCp() || before.maximumCp() != after.maximumCp()
				|| before.maximumHp() != after.maximumHp() || before.maximumMp() != after.maximumMp()
				|| normalWinsAfter < 0 || normalWinsAfter >= MAX_ENCOUNTERS)
			{
				throw new IllegalArgumentException("Invalid paid farm recovery.");
			}
		}
	}

	public record FarmWindow(List<Evidence> championOutcomes, long budgetMillis, long carriedMillis, long combatMillis,
		long disengageMillis, long searchMillis, long unusedMillis, ChampionType alternative, boolean alternativeSettled, FarmStop stop,
		int continuationNormalWins, long continuationMillis, FarmRecovery recovery, ReserveCause reserveCause)
	{
		public FarmWindow
		{
			championOutcomes = List.copyOf(championOutcomes);
			if (championOutcomes.size() > 2 || combatMillis < 0 || unusedMillis < 0
				|| continuationNormalWins < 0 || continuationNormalWins >= MAX_ENCOUNTERS
				|| continuationMillis < 0 || continuationMillis > combatMillis + disengageMillis
				|| budgetMillis != carriedMillis + combatMillis + disengageMillis + searchMillis + unusedMillis + (recovery == null ? 0 : recovery.millis())
				|| (stop == FarmStop.RESOURCE_RESERVE) != (reserveCause != null))
			{
				throw new IllegalArgumentException("Invalid virtual farm window accounting.");
			}
		}
	}

	public record BatchResult(ResultReason reason, int encounters, long elapsedMillis, Progress progress, Vitals vitals, InventoryDelta inventoryDelta, Map<Integer, Long> groundLosses, long nextRngState, boolean dead, long acquisitionTargetDelta, int manorSowAttempts, int manorHarvestAttempts, PhantomBackgroundSimulationPolicy policy, ChampionFight champion, Evidence championEvidence, int normalVictories, FarmSettlement settlement, FarmWindow farmWindow)
	{
		public BatchResult(ResultReason reason, int encounters, long elapsedMillis, Progress progress, Vitals vitals,
			InventoryDelta inventoryDelta, Map<Integer, Long> groundLosses, long nextRngState, boolean dead,
			long acquisitionTargetDelta, int manorSowAttempts, int manorHarvestAttempts, PhantomBackgroundSimulationPolicy policy)
		{
			this(reason, encounters, elapsedMillis, progress, vitals, inventoryDelta, groundLosses, nextRngState,
				dead, acquisitionTargetDelta, manorSowAttempts, manorHarvestAttempts, policy, null, null, 0, null, null);
		}
        public BatchResult(ResultReason reason, int encounters, long elapsedMillis, Progress progress, Vitals vitals,
            InventoryDelta inventoryDelta, Map<Integer, Long> groundLosses, long nextRngState, boolean dead,
            long acquisitionTargetDelta, int manorSowAttempts, int manorHarvestAttempts)
        {
            this(reason, encounters, elapsedMillis, progress, vitals, inventoryDelta, groundLosses, nextRngState,
                dead, acquisitionTargetDelta, manorSowAttempts, manorHarvestAttempts, null);
        }
		public BatchResult(ResultReason reason, int encounters, long elapsedMillis, Progress progress, Vitals vitals, InventoryDelta inventoryDelta, Map<Integer, Long> groundLosses, long nextRngState, boolean dead)
		{
			this(reason, encounters, elapsedMillis, progress, vitals, inventoryDelta, groundLosses, nextRngState, dead, 0, 0, 0);
		}

		public BatchResult(ResultReason reason, int encounters, long elapsedMillis, Progress progress, Vitals vitals, InventoryDelta inventoryDelta, Map<Integer, Long> groundLosses, long nextRngState, boolean dead, long acquisitionTargetDelta)
		{
			this(reason, encounters, elapsedMillis, progress, vitals, inventoryDelta, groundLosses, nextRngState, dead, acquisitionTargetDelta, 0, 0);
		}

		public BatchResult
		{
			groundLosses = Map.copyOf(groundLosses);
			// One batch can contain ordinary wins followed by one terminal champion.
			if ((groundLosses.size() > 2 * MAX_GROUND_LOSS_ITEM_IDS) || groundLosses.entrySet().stream().anyMatch(entry -> (entry.getKey() <= 0) || (entry.getValue() <= 0)) || (acquisitionTargetDelta < 0) || (manorSowAttempts < 0) || (manorSowAttempts > 3) || (manorHarvestAttempts < 0) || (manorHarvestAttempts > 3))
			{
				throw new IllegalArgumentException("Invalid bounded ground-loss evidence.");
			}
		}

		public static BatchResult retry(ResultReason reason, long rngState)
		{
			return new BatchResult(reason, 0, 0, null, null, new InventoryDelta(Map.of(), 0, 0, 0), Map.of(), rngState, false, 0, 0, 0);
		}

		public boolean mutated()
		{
			return (encounters > 0) || (manorSowAttempts > 0) || (championEvidence != null);
		}

		public Clock nextClock()
		{
			return new Clock(nextRngState, 0, 0, champion);
		}

		public boolean indivisibleObjectCap()
		{
			return (reason == ResultReason.OBJECT_CAP) && !mutated();
		}
	}

	public record RandomStep(double value, long nextState)
	{
		public RandomStep
		{
			if (!Double.isFinite(value) || (value < 0) || (value >= 1))
			{
				throw new IllegalArgumentException("Invalid deterministic random step.");
			}
		}
	}

	private record DropRoll(Map<Integer, Long> acquiredItemCounts, Map<Integer, Long> acquisitionCounts, Map<Integer, Long> groundLosses, Map<Integer, Drop> facts)
	{
	}

	private record Award(Drop drop, long amount)
	{
	}

	private record InventoryCheck(boolean accepted, ResultReason reason, long addedWeight, int addedSlots, int newNonStackableObjects)
	{
		private static InventoryCheck rejected(ResultReason reason)
		{
			return new InventoryCheck(false, reason, 0, 0, 0);
		}
	}

	static final class DeterministicRandom
	{
		private long _state;

		DeterministicRandom(long seed)
		{
			_state = seed;
		}

		long state()
		{
			return _state;
		}

		double nextDouble()
		{
			return (nextLong() >>> 11) * 0x1.0p-53;
		}

		int nextInt(int bound)
		{
			if (bound <= 0)
			{
				throw new IllegalArgumentException("Random bound must be positive.");
			}
			return Math.floorMod(nextLong(), bound);
		}

		double variance()
		{
			return 0.9d + (nextDouble() * 0.2d);
		}

		long nextLong(long minimum, long maximum)
		{
			if (maximum <= minimum)
			{
				return minimum;
			}
			final long bound = Math.addExact(Math.subtractExact(maximum, minimum), 1);
			return minimum + Math.floorMod(nextLong(), bound);
		}

		private long nextLong()
		{
			long value = (_state += 0x9E3779B97F4A7C15L);
			value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
			value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
			return value ^ (value >>> 31);
		}
	}
}
