/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.l2jmobius.gameserver.config.PvpConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.NpcConfig;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.MapRegionData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.geoengine.pathfinding.PathFinding;
import org.l2jmobius.gameserver.handler.IItemHandler;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.managers.CastleManager;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.WorldRegion;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.instance.Chest;
import org.l2jmobius.gameserver.model.actor.instance.Door;
import org.l2jmobius.gameserver.model.actor.instance.EventMonster;
import org.l2jmobius.gameserver.model.actor.instance.GrandBoss;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.actor.enums.player.TeleportWhereType;
import org.l2jmobius.gameserver.model.conditions.ConditionPlayerCanSummon;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.ItemLocation;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.zone.type.PeaceZone;
import org.l2jmobius.gameserver.model.zone.type.NoPvPZone;
import org.l2jmobius.gameserver.model.zone.type.WaterZone;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.holders.SkillUseHolder;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.script.QuestState;
import org.l2jmobius.gameserver.model.siege.Castle;
import org.l2jmobius.gameserver.model.siege.Siege;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.model.zone.ZoneType;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.TacticalPotion;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.TacticalWalk;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionSkillKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionActorPosition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.AcquisitionTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionUse;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpConsequenceSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpLinkedServitorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpLocalSupportSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RaidTargetSnapshot;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ExternalOwnedAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ManorInventorySnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PlayableSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RespawnOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.QuestStateSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ShotOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.SiegeTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.TargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ThreatObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.learning.LearningFeatures;
import org.l2jmobius.gameserver.phantoms.learning.LearningPolicy;
import org.l2jmobius.gameserver.phantoms.learning.LearningCastEvidence;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPvpSelection;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPvpSkill;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberKind;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.phantoms.navigation.L2jNavigationBackend;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.ActionLease;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalog;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.ActorKind;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.CapabilityRule;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SummonActorFact;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeModel.NativeSide;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeModel.TargetKind;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

public final class L2jCombatBackend implements PhantomCombatBackend
{
	/** The same native ItemSkills boundary as manual potion use; no direct vitality mutation. */
	public static boolean useOwnedHealingPotion(Player player)
	{
		if (player == null || player.isAlikeDead() || player.isTeleporting() || player.getEffectList().getBuffs().stream().anyMatch(info -> info.getSkill().isHealingPotionSkill())) { return false; }
		for (var item : ownedHealingPotions(player))
		{
			final var skill = java.util.Arrays.stream(item.getTemplate().getSkills()).map(SkillHolder::getSkill).filter(Objects::nonNull).filter(Skill::isHealingPotionSkill).findFirst().orElseThrow();
			if (player.getItemRemainingReuseTime(item.getObjectId()) > 0 || player.getReuseDelayOnGroup(item.getSharedReuseGroup()) > 0 || player.getSkillRemainingReuseTime(skill.getReuseHashCode()) > 0
				|| !player.getInventory().canManipulateWithItemId(item.getId()) || !item.getTemplate().checkCondition(player, player, false)) { continue; }
			final long before = player.getInventory().getInventoryItemCount(item.getId(), -1);
			final boolean used = activateHealingItem(player, item);
			if (used && player.getInventory().getInventoryItemCount(item.getId(), -1) < before && player.isAffectedBySkill(skill.getId())) { return true; }
			if (used) { return false; }
		}
		return false;
	}

	private static boolean activateHealingItem(Player player, Item item)
	{
		final var handler = ItemHandler.getInstance().getHandler(item.getEtcItem());
		if (handler == null || !"ItemSkills".equals(handler.getClass().getSimpleName())) { return false; }
		final boolean used = handler.onItemUse(player, item, false);
		if (used && item.getReuseDelay() > 0) { player.addTimeStampItem(item, item.getReuseDelay()); }
		return used;
	}

	public record HealingTick(double hp, double delay) { }

	public static HealingTick healingPotionTick(Skill skill)
	{
		if (skill == null || !skill.isHealingPotionSkill() || !skill.isStatic() || !skill.isActive() || skill.isToggle()
			|| skill.getTargetType() != TargetType.SELF || skill.getHitTime() != 0 || skill.getCoolTime() != 0
			|| skill.getItemConsumeId() > 0 || skill.getItemConsumeCount() > 0 || skill.getHpConsume() > 0
			|| skill.getMpInitialConsume() > 0 || skill.getMpConsume() > 0 || skill.getChargeConsumeCount() > 0
			|| skill.getMaxSoulConsumeCount() > 0 || skill.hasNegativeEffect()) { return null; }
		for (EffectScope scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (scope != EffectScope.GENERAL && effects != null && !effects.isEmpty()) { return null; }
		}
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.size() != 1) { return null; }
		final var effect = effects.getFirst();
		final double hp = effect.getPeriodicHealTick();
		final double delay = effect.getTicksMultiplier();
		return Double.isFinite(hp) && hp > 0 && delay > 0 && skill.getAbnormalTime() > delay
			&& !effect.hasAttachCondition() && !effect.isInstant() ? new HealingTick(hp, delay) : null;
	}

	public static TacticalPotion tacticalHealingPotion(Player player, int preferredItemId, long deadline)
	{
		if (!tacticalPotionActorReady(player)) { return null; }
		int inspected = 0;
		TacticalPotion best = null;
		for (Item item : player.getInventory().getItems())
		{
			if (++inspected > PhantomCombatActorLease.MAX_ACQUISITION_INVENTORY_ITEM_IDS || System.nanoTime() - deadline >= 0) { break; }
			if (preferredItemId > 0 && item.getId() != preferredItemId) { continue; }
			final var potion = tacticalPotion(player, item);
			if (potion == null) { continue; }
			if (best == null || potion.firstTickHp() > best.firstTickHp()
				|| potion.firstTickHp() == best.firstTickHp() && potion.objectId() < best.objectId()) { best = potion; }
		}
		return best;
	}

	private static boolean tacticalPotionActorReady(Player player)
	{
		return !player.isAlikeDead() && !player.isTeleporting() && !player.isInOlympiadMode() && !player.isOnEvent()
			&& !player.isAttackingOrCastingNow() && !player.isCastingSimultaneouslyNow() && player.getQueuedSkill() == null
			&& player.getCurrentHp() < player.getMaxRecoverableHp() && player.getEffectList().getBuffs().stream().noneMatch(info -> info.getSkill().isHealingPotionSkill());
	}

	private static TacticalPotion tacticalPotion(Player player, Item item)
	{
		if (item == null || item.getCount() <= 0 || item.getOwnerId() != player.getObjectId() || item.getItemLocation() != ItemLocation.INVENTORY
			|| item.isCommittedInventoryRemoval() || !item.isPotion() || item.getEtcItem() == null || !"ItemSkills".equals(item.getEtcItem().getHandlerName())
			|| !item.getTemplate().hasImmediateEffect() || player.getItemRemainingReuseTime(item.getObjectId()) > 0) { return null; }
		final var action = item.getTemplate().getDefaultAction();
		if (action != ActionType.SKILL_REDUCE && action != ActionType.CAPSULE) { return null; }
		final var skills = item.getTemplate().getSkills();
		if (skills == null || skills.length != 1 || skills[0] == null) { return null; }
		final Skill skill = skills[0].getSkill();
		final var tick = healingPotionTick(skill);
		if (tick == null || skill.getId() != skills[0].getSkillId() || skill.getLevel() != skills[0].getSkillLevel()
			|| player.getSkillRemainingReuseTime(skill.getReuseHashCode()) > 0 || player.isAllSkillsDisabled()) { return null; }
		return new TacticalPotion(item.getObjectId(), item.getId(), skill, item.getCount(), tick.hp(), tick.delay());
	}

	public static ActionOutcome useTacticalPotion(Player player, TacticalPotion planned, java.util.function.BooleanSupplier current)
	{
		if (!current.getAsBoolean() || !tacticalPotionActorReady(player)) { return ActionOutcome.UNAVAILABLE; }
		final Item item = player.getInventory().getItemByObjectId(planned.objectId());
		final var exact = tacticalPotion(player, item);
		if (exact == null || exact.itemId() != planned.itemId() || exact.effectSkill() != planned.effectSkill()
			|| player.getReuseDelayOnGroup(item.getSharedReuseGroup()) > 0 || !player.checkDoCastConditions(exact.effectSkill())
			|| !player.getInventory().canManipulateWithItemId(item.getId()) || !item.getTemplate().checkCondition(player, player, false)
			|| !current.getAsBoolean()) { return ActionOutcome.UNAVAILABLE; }
		final boolean accepted = activateHealingItem(player, item);
		if (item.getCount() != exact.stock() - 1) { return ActionOutcome.REJECTED; }
		if (accepted && potionPublished(player, exact.effectSkill())) { return ActionOutcome.ISSUED; }
		PhantomTacticalDecision.unattestedPotionDebit(player, exact);
		return ActionOutcome.REJECTED;
	}

	private static boolean potionPublished(Player player, Skill skill)
	{
		final var buff = player.getEffectList().getBuffInfoBySkillId(skill.getId());
		if (buff != null && buff.getSkill() == skill && buff.isInUse() && buff.getEffected() == player && buff.getEffector() == player) { return true; }
		final var trace = player.observeNativeMagicUse(1);
		final var queued = trace.secondary();
		return queued != null && queued.nativeLifetimeOwned() && queued.skill() == skill
			&& queued.targets().size() == 1 && queued.targets().getFirst() == player && trace.isCurrent();
	}

	public static long ownedHealingStock(Player player)
	{
		return ownedHealingPotions(player).stream().mapToLong(item -> Math.min(31, item.getCount())).sum();
	}

	private static List<Item> ownedHealingPotions(Player player)
	{
		return player.getInventory().getItems().stream().filter(item -> item.getCount() > 0 && item.getOwnerId() == player.getObjectId() && item.getItemLocation() == ItemLocation.INVENTORY
			&& item.getEtcItem() != null && "ItemSkills".equals(item.getEtcItem().getHandlerName()) && item.getTemplate().getSkills() != null
			&& java.util.Arrays.stream(item.getTemplate().getSkills()).allMatch(holder -> holder.getSkillLevel() > 0 && holder.getSkillLevel() <= org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getMaxLevel(holder.getSkillId()))
			&& java.util.Arrays.stream(item.getTemplate().getSkills()).anyMatch(holder -> holder.getSkill() != null && holder.getSkill().isHealingPotionSkill()))
			.sorted(Comparator.comparingInt((Item item) -> java.util.Arrays.stream(item.getTemplate().getSkills()).map(SkillHolder::getSkill).filter(Objects::nonNull).filter(Skill::isHealingPotionSkill).mapToInt(Skill::getAbnormalLevel).max().orElse(0)).reversed().thenComparingInt(Item::getId)).limit(32).toList();
	}

	private static final int MAXIMUM_ACQUISITION_DISTANCE = 2000;

	private record WalkThreats(List<Monster> nearby, List<Monster> pursuers, Set<Integer> engaged) { }
	private record WalkSlow(EffectZone zone, AcademyTactics.ZoneMovement projection) { }
	record WalkTiming(double stockSeconds, double seconds, AcademyTactics.ZoneMovement projection) { }

	/** Read-only proposal. The combat lease will recheck the ground, actors and ownership before issuing MOVE_TO. */
	public static TacticalWalk previewTacticalWalk(Player player, Creature target, boolean pvp, boolean retreat, double rangedReach, long deadline)
	{
		return previewTacticalWalk(player, target, pvp, retreat, rangedReach, deadline, AcademyTactics.live());
	}

	static TacticalWalk previewTacticalWalk(Player player, Creature target, boolean pvp, boolean retreat, double rangedReach,
		long deadline, AcademyKnowledge academy)
	{
		if (!tacticalWalkActorReady(player, false) || !tacticalWalkOpponent(player, target, pvp) || deadlineReached(deadline)) { return null; }
		if (retreat ? pvp : rangedReach < 350 || distance(player, target) >= 200) { return null; }
		return previewTacticalWalk(player, target, pvp, retreat, rangedReach, deadline, walkThreats(player, deadline), academy);
	}

	public static TacticalWalk previewPartyRetreatWalk(Player player, long deadline)
	{
		if (!tacticalWalkActorReady(player, true) || deadlineReached(deadline) || !player.recentPlayerAttackers(1).isEmpty()) { return null; }
		final var local = walkThreats(player, deadline);
		if (local == null) { return null; }
		final var target = local.pursuers().stream().filter(monster -> tacticalWalkOpponent(player, monster, false))
			.min(Comparator.comparingInt(Creature::getObjectId)).orElse(null);
		return target == null ? null : previewTacticalWalk(player, target, false, true, 0, deadline, local, AcademyTactics.live());
	}

	private static TacticalWalk previewTacticalWalk(Player player, Creature target, boolean pvp, boolean retreat, double rangedReach,
		long deadline, WalkThreats local, AcademyKnowledge academy)
	{
		if (local == null || !pvp && !local.pursuers().contains(target)) { return null; }
		if (!pvp && (retreat ? local.pursuers().stream().anyMatch(monster -> !footPursuit(monster)) : !footPursuit(target))) { return null; }
		final var origin = PhantomNativeTravelActions.point(player);
		final var targetPosition = new PhantomNavigationPoint(target.getX(), target.getY(), target.getZ(), target.getInstanceId());
		final var slows = pvp || academy == null || !academy.products() ? List.<WalkSlow>of()
			: walkSlows(player, ZoneManager.getInstance().getZones(player), academy, deadline, true);
		final Predicate<Location> useful = point ->
		{
			final double seconds = slows.isEmpty() ? walkSeconds(player, point) : walkTiming(player, point, slows).seconds();
			return seconds <= 5 && walkGap(player, target, local, point, seconds, pvp, retreat) >= 0.12;
		};
		final Location location = retreat ? findRetreatDestination(player, local, deadline, useful)
			: findRangedDestination(player, target, pvp, deadline, point -> useful.test(point) && safeCombatSegment(player, point, local));
		if (location == null) { return null; }
		final var destination = new PhantomNavigationPoint(location.getX(), location.getY(), location.getZ(), player.getInstanceId());
		final double seconds = slows.isEmpty() ? walkSeconds(player, location) : walkTiming(player, location, slows).seconds();
		final double range = targetPosition.distanceTo(destination);
		final double gap = walkGap(player, target, local, location, seconds, pvp, retreat);
		if (deadlineReached(deadline) || seconds > 5 || gap < 0.12 || !retreat && range > rangedReach) { return null; }
		return new TacticalWalk(origin, targetPosition, destination, target.getObjectId(), pvp, retreat, seconds, gap, range);
	}

	private static double walkSeconds(Player player, Location point)
	{
		return Math.max(0.25, walkLength(player, point) / player.getMoveSpeed());
	}

	static WalkTiming previewZoneWalkTiming(Player player, Location point, Iterable<? extends ZoneType> zones,
		AcademyKnowledge academy, long deadline)
	{
		return walkTiming(player, point, walkSlows(player, zones, academy, deadline, false));
	}

	private static WalkTiming walkTiming(Player player, Location point, List<WalkSlow> slows)
	{
		final double distance = walkLength(player, point);
		final double stock = Math.max(0.25, distance / player.getMoveSpeed());
		double seconds = stock;
		AcademyTactics.ZoneMovement chosen = null;
		for (var slow : slows)
		{
			final double projected = distance * slow.projection().secondsPerUnit();
			if (projected > seconds && slow.zone().isInsideZone(point.getX(), point.getY(), point.getZ())
				&& slow.zone().isInsideZone(player.getX() + (point.getX() - player.getX()) / 2,
					player.getY() + (point.getY() - player.getY()) / 2, player.getZ() + (point.getZ() - player.getZ()) / 2))
			{
				seconds = projected;
				chosen = slow.projection();
			}
		}
		return new WalkTiming(stock, seconds, chosen);
	}

	private static double walkLength(Player player, Location point)
	{
		final double planar = Math.hypot((long) point.getX() - player.getX(), (long) point.getY() - player.getY());
		return Math.hypot(planar, (long) point.getZ() - player.getZ());
	}

	private static List<WalkSlow> walkSlows(Player player, Iterable<? extends ZoneType> zones, AcademyKnowledge academy,
		long deadline, boolean learnedOnly)
	{
		final var slows = new ArrayList<WalkSlow>();
		for (var source : zones)
		{
			if (deadlineReached(deadline)) { break; }
			if (!(source instanceof EffectZone zone) || !zone.isEnabled()) { continue; }
			for (var rank : zone.configuredRanks().entrySet())
			{
				if (deadlineReached(deadline)) { break; }
				if (learnedOnly && !academy.hasComponentRank(rank.getKey(), rank.getValue())) { continue; }
				final var skill = SkillData.getInstance().getExactSkill(rank.getKey(), rank.getValue());
				final var forecast = AcademyTactics.projectedZoneMovement(player, zone, skill, academy);
				if (forecast != null && (!learnedOnly || forecast.estimate() != null)) { slows.add(new WalkSlow(zone, forecast)); }
			}
		}
		return slows;
	}

	private static double walkGap(Player player, Creature target, WalkThreats local, Location point, double seconds, boolean pvp, boolean retreat)
	{
		if (retreat) { return local.pursuers().stream().mapToDouble(monster -> pursuitGap(player, monster, point, seconds)).min().orElse(0); }
		if (!pvp) { return pursuitGap(player, target, point, seconds); }
		final double gain = Math.hypot((long) point.getX() - target.getX(), (long) point.getY() - target.getY()) - distance(player, target);
		return Math.clamp(gain / 650, 0, 0.25);
	}

	private static boolean tacticalWalkActorReady(Player player, boolean partyRetreat)
	{
		return player.isInParty() == partyRetreat && !player.isAlikeDead() && !player.isTeleporting() && !player.hasPendingOwnedStore()
			&& !player.isMoving() && !player.isSitting() && !player.isInStoreMode() && !player.isMovementDisabled()
			&& !player.isOutOfControl() && !player.isAttackingOrCastingNow() && !player.isCastingSimultaneouslyNow() && player.getQueuedSkill() == null
			&& !player.isInsideZone(ZoneId.PEACE) && !player.isInsideZone(ZoneId.WATER) && player.hasAI() && player.getMoveSpeed() > 0;
	}

	private static boolean tacticalWalkOpponent(Player player, Creature target, boolean pvp)
	{
		if (target.getInstanceId() != player.getInstanceId() || target.isAlikeDead() || !target.isTargetable() || target.isInvul()
			|| target.isInsideZone(ZoneId.PEACE) || target.isRaid()
			|| (pvp ? target.announcesMagicCastAt(null) : target.isCastingNow())) { return false; }
		return pvp ? target instanceof Player && target.isAttackingNow() && target.hasAI() && target.getAI().getAttackTarget() == player
			&& observedFootAttack(target) : target instanceof Monster && player.recentPlayerAttackers(1).isEmpty();
	}

	private static boolean footPursuit(Creature target)
	{
		return !target.isCastingNow() && observedFootAttack(target);
	}

	static boolean observedFootAttack(Creature target)
	{
		if (target instanceof Player player)
		{
			return PhantomOpponentObservation.observedFootAttack(player);
		}
		return target instanceof Monster && target.getPhysicalAttackRange() < 180;
	}

	private static double pursuitGap(Player player, Creature target, Location destination, double travelSeconds)
	{
		final double before = Math.max(distance(player, target), target.getPhysicalAttackRange()
			+ player.getCollisionRadius() + target.getTemplate().getCollisionRadius());
		final double after = Math.hypot((long) destination.getX() - target.getX(), (long) destination.getY() - target.getY());
		return Math.clamp((after - before) / Math.max(80, target.getRunSpeed()) - travelSeconds * 0.5, 0, 1.4);
	}

	private static boolean deadlineReached(long deadline)
	{
		return deadline != 0 && System.nanoTime() - deadline >= 0;
	}

	private static WalkThreats walkThreats(Player player, long deadline)
	{
		final WorldRegion region = player.getWorldRegion();
		if (region == null) { return null; }
		final List<Monster> nearby = new ArrayList<>();
		final List<Monster> pursuers = new ArrayList<>();
		final Set<Integer> engaged = new java.util.HashSet<>();
		int visited = 0;
		for (WorldRegion adjacent : region.getSurroundingRegions())
		{
			for (WorldObject object : adjacent.getVisibleObjects())
			{
				if (++visited > 96 || deadlineReached(deadline)) { return null; }
				if (!(object instanceof Monster monster) || monster.getInstanceId() != player.getInstanceId() || monster.isAlikeDead()) { continue; }
				nearby.add(monster);
				if (PhantomNativeTravelActions.targetsForCombat(monster, player) && (monster.getHating(player) > 0 || player.getAttackByList().contains(monster)))
				{
					if (monster.isRaid()) { return null; }
					pursuers.add(monster);
					engaged.add(monster.getObjectId());
				}
			}
		}
		return new WalkThreats(nearby, pursuers, engaged);
	}

	private static boolean safeCombatSegment(Player player, Location destination, WalkThreats scene)
	{
		return PhantomNativeTravelActions.safePveWalkSegment(player, destination.getX(), destination.getY(), destination.getZ(),
			scene.nearby(), scene.engaged());
	}

	private static Location findRangedDestination(Player player, Creature target, boolean pvp, long deadline, Predicate<Location> safe)
	{
		final GeoEngine geo = GeoEngine.getInstance();
		if (!geo.hasGeo(player.getX(), player.getY()) || !geo.hasGeo(target.getX(), target.getY())) { return null; }
		Location best = null;
		double bestStep = Double.POSITIVE_INFINITY;
		for (int radius : new int[] { 300, 250 })
		{
			for (int direction = 0; direction < 8; direction++)
			{
				if (deadlineReached(deadline)) { return null; }
				final double angle = direction * Math.PI / 4;
				final int x = target.getX() + (int) Math.round(radius * Math.cos(angle));
				final int y = target.getY() + (int) Math.round(radius * Math.sin(angle));
				final double step = Math.hypot((long) x - player.getX(), (long) y - player.getY());
				if (step >= bestStep || step > 500 || !geo.hasGeo(x, y)) { continue; }
				final var point = new Location(x, y, geo.getHeight(x, y, player.getZ()));
				if (walkPath(player, target, point, pvp, true) && safe.test(point))
				{
					bestStep = step;
					best = point;
				}
			}
		}
		return best;
	}

	private static Location findRetreatDestination(Player player, WalkThreats scene, long deadline, Predicate<Location> useful)
	{
		final GeoEngine geo = GeoEngine.getInstance();
		Location best = null;
		double bestClearance = Double.NEGATIVE_INFINITY;
		for (int direction = 0; direction < 8; direction++)
		{
			if (deadlineReached(deadline)) { return null; }
			final double angle = direction * Math.PI / 4;
			final int x = player.getX() + (int) Math.round(500 * Math.cos(angle));
			final int y = player.getY() + (int) Math.round(500 * Math.sin(angle));
			if (!geo.hasGeo(x, y)) { continue; }
			final var point = new Location(x, y, geo.getHeight(x, y, player.getZ()));
			if (!useful.test(point) || !walkPath(player, null, point, false, false) || !safeCombatSegment(player, point, scene)) { continue; }
			double clearance = Double.POSITIVE_INFINITY;
			for (Monster pursuer : scene.pursuers())
			{
				final var home = pursuer.getSpawn();
				// Keep the legacy walk away from the native chase boundary.
				clearance = Math.min(clearance, Math.hypot((long) x - (home == null ? pursuer.getX() : home.getX()),
					(long) y - (home == null ? pursuer.getY() : home.getY())));
			}
			if (clearance > bestClearance)
			{
				bestClearance = clearance;
				best = point;
			}
		}
		return best;
	}

	private static boolean walkPath(Player player, Creature target, Location point, boolean pvp, boolean spacing)
	{
		final int x = point.getX(), y = point.getY(), z = point.getZ(), instance = player.getInstanceId();
		final var geo = GeoEngine.getInstance();
		if (Math.abs((long) z - player.getZ()) > 64 || ZoneManager.getInstance().getZone(x, y, z, WaterZone.class) != null
			|| spacing && ZoneManager.getInstance().getZone(x, y, z, PeaceZone.class) != null
			|| pvp && ZoneManager.getInstance().getZone(x, y, z, NoPvPZone.class) != null
			|| !geo.canMoveToTarget(player.getX(), player.getY(), player.getZ(), x, y, z, instance)) { return false; }
		return !spacing || geo.canSeeTarget(x, y, z, instance, target.getX(), target.getY(), target.getZ(), target.getInstanceId());
	}

	public static boolean tacticalWalkAnchored(Player player, Creature target, TacticalWalk walk)
	{
		return walk.targetObjectId() == target.getObjectId() && matchesWalkPoint(player, walk.origin())
			&& matchesWalkPoint(target, walk.targetPosition()) && walk.destination().instanceId() == player.getInstanceId();
	}

	public static boolean partyRetreatWalkSettled(Player player, TacticalWalk walk, long deadline)
	{
		if (!walk.retreat() || walk.pvp() || player.isMoving() || player.isAlikeDead() || player.isTeleporting()
			|| player.isInsideZone(ZoneId.WATER) || !matchesWalkPoint(player, walk.destination())
			|| !player.recentPlayerAttackers(1).isEmpty()) { return false; }
		final var scene = walkThreats(player, deadline);
		return scene != null && scene.pursuers().isEmpty() && !deadlineReached(deadline)
			&& !player.isMoving() && matchesWalkPoint(player, walk.destination());
	}

	private static boolean matchesWalkPoint(Creature creature, PhantomNavigationPoint point)
	{
		return point.x() == creature.getX() && point.y() == creature.getY() && point.z() == creature.getZ() && point.instanceId() == creature.getInstanceId();
	}

	/** Real learned levels and native effect kinds are the fallback when authored coverage is incomplete. */
	public static List<SelectedSkill> nativePvpSkills(Player player, PhantomCombatMode mode, int limit)
	{
		if (player == null || limit < 1 || limit > PhantomNativeCombatCapability.MAXIMUM_SKILLS
			|| player.getSkills().size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS) { return List.of(); }
		final var weapon = player.getActiveWeaponItem();
		final boolean ranged = weapon != null && (weapon.getItemType() == WeaponType.BOW || weapon.getItemType() == WeaponType.CROSSBOW);
		final boolean compatibleWeapon = mode.magic() || ranged == (mode == PhantomCombatMode.RANGED_PHYSICAL);
		return player.getAllSkills().stream()
			.filter(skill -> (compatibleWeapon || skill.ignoresEquipmentPreconditions(player)) && PhantomPvpSkillSafety.supports(skill, mode, player.isTransformed()))
			.sorted(Comparator.comparingInt(PhantomPvpSkillSafety::priority).reversed().thenComparingInt(Skill::getId))
			.limit(limit).map(skill -> new SelectedSkill(skill.getId(), skill.getLevel())).toList();
	}
	private static boolean nativePvpSkillReady(Player player, Creature target, Skill skill)
	{
		return nativeOffensiveResourcesReady(player, target, skill) && (target == null || skill.checkCondition(player,target,false));
	}

	static StockPvpSkill stockPvpSkill(Player player, Creature target, Skill skill, SelectedSkill selected, boolean supported)
	{
		final boolean ready = nativePvpSkillReady(player, target, skill)
			&& (target == null || !PlayerNativeEvidence.observedOwnSleep(player, target, skill));
		return new StockPvpSkill(selected, ready, PhantomPvpSkillSafety.priority(skill), 0, supported);
	}

	public static boolean supportsPveSkill(Player player, Skill skill, PhantomCombatMode mode)
	{
		final var weapon = player.getActiveWeaponItem();
		return skill != null && player.getKnownSkill(skill.getId()) == skill
			&& (mode != PhantomCombatMode.RANGED_PHYSICAL || weapon != null && weapon.isRange() || skill.ignoresEquipmentPreconditions(player))
			&& PhantomCombatSkillSafety.supports(skill, mode, player.isTransformed());
	}

	/** Passive discovery for Party readiness and the same single-target native executor. */
	public static List<SelectedSkill> nativePveSkills(Player player, PhantomCombatMode mode)
	{
		if (player.getSkills().size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS)
		{
			return List.of();
		}
		return selectNativePveSkills(player, mode, indexNativePveSkills(player.getAllSkills()));
	}

	private static List<Skill> indexNativePveSkills(java.util.Collection<Skill> learned)
	{
		return learned.stream().filter(skill ->
		{
			final var mode = skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL;
			return skill.getAffectRange() == 0 && PhantomCombatSkillSafety.supports(skill, mode, false)
				&& PhantomPvpSkillSafety.supports(skill, mode, false) && !skill.hasEffectType(EffectType.AGGRESSION)
				&& (skill.isDamage() || skill.isDebuff() || PhantomPvpSkillSafety.priority(skill) >= 300);
		}).sorted(Comparator.comparingInt((Skill skill) -> skill.isDamage() ? 0 : 1).thenComparingInt(Skill::getId)).toList();
	}

	private static List<SelectedSkill> selectNativePveSkills(Player player, PhantomCombatMode mode, List<Skill> indexed)
	{
		return indexed.stream().filter(skill -> supportsPveSkill(player, skill, mode))
			.map(skill -> new SelectedSkill(skill.getId(), skill.getLevel())).toList();
	}

	public static boolean nativePveSkillReady(Player player, Creature target, Skill skill)
	{
		return nativeOffensiveResourcesReady(player, target, skill) && player.checkDoCastConditions(skill) && skill.checkCondition(player, target, false)
			&& (target == null || skill.isDamage() || !target.isAffectedBySkill(skill.getId()))
			&& (target == null || !PhantomPvpSkillSafety.requiresRear(skill) || !player.isInFrontOf(target));
	}

	public static boolean soloUtilitySelfSkill(Skill skill)
	{
		return skill != null && PhantomSoloUtility058.inspect(skill).self();
	}

	/** The live stock target handler and condition must both admit the acquired rank on its owner. */
	public static boolean nativeSoloSelfSkillReady(Player actor, Skill skill)
	{
		return soloUtilitySelfSkill(skill) && !actor.isAlikeDead() && !actor.isTeleporting()
			&& actor.getParty() == null && actor.getSummon() == null && !actor.hasServitor()
			&& !actor.isTransformed() && actor.getKnownSkill(skill.getId()) == skill
			&& nativePveSkillReady(actor, actor, skill)
			&& skill.getTargetList(actor, false, actor).equals(List.of(actor));
	}

	/** An acquired solo support action borrows the native one-recipient cast owner. */
	public static boolean castSoloSelfUtility(Player actor, Monster target, Skill skill,
		BooleanSupplier launchCurrent, BooleanSupplier impactCurrent)
	{
		return castSoloSelfUtility(actor, target, skill, launchCurrent, impactCurrent, null);
	}

	public static boolean castSoloSelfUtility(Player actor, Monster target, Skill skill,
		BooleanSupplier launchCurrent, BooleanSupplier impactCurrent, Runnable defenseReceipt)
	{
		final var owner = actor.getNativeWorkOwner();
		final var spawn = target.getNativeEvidenceTarget();
		final int actorClass = actor.getActiveClass();
		final int actorClassIndex = actor.getClassIndex();
		final var weapon = actor.getActiveWeaponInstance();
		final BooleanSupplier stable = () -> owner != null && owner.isCurrent() && !owner.sealed()
			&& actor.getNativeWorkOwner() == owner && actor.getParty() == null && !actor.isAlikeDead() && !actor.isTeleporting()
			&& actor.getSummon() == null && !actor.hasServitor() && !actor.hasPendingOwnedStore() && !actor.isTransformed()
			&& actor.getActiveClass() == actorClass && actor.getClassIndex() == actorClassIndex && actor.getActiveWeaponInstance() == weapon
			&& actor.getKnownSkill(skill.getId()) == skill && actor.getInstanceId() == target.getInstanceId()
			&& spawn.spawnGeneration() > 0 && World.getInstance().findObject(target.getObjectId()) == target && target.getNativeEvidenceTarget().equals(spawn)
			&& target.isTargetable() && !target.isAlikeDead() && !target.isInvul() && !target.isInvisible() && soloUtilityTerrain(actor, target);
		if (actor.getTarget() != target || !nativeSoloSelfSkillReady(actor, skill) || !stable.getAsBoolean()) { return false; }
		// PlayerAI borrows the cast target while it enters Creature.doCast, then restores the selected encounter target.
		final BooleanSupplier sameEncounter = () -> stable.getAsBoolean() && (actor.getTarget() == target
			|| actor.getTarget() == actor && PhantomAreaControl131.pendingSingleSelfSupport(actor, skill));
		return PhantomAreaControl131.castSoloUtility(actor, skill, () -> sameEncounter.getAsBoolean() && launchCurrent.getAsBoolean(),
			() -> sameEncounter.getAsBoolean() && impactCurrent.getAsBoolean(), defenseReceipt);
	}

	private static boolean soloUtilityTerrain(Player actor, Monster target)
	{
		final var geo = GeoEngine.getInstance();
		return isNormalMonster(target) && !target.isChampion() && !target.hasMinions() && target.getLeader() == null
			&& !target.isInsidePeaceZone(actor) && !actor.isInsideZone(ZoneId.WATER) && actor.isInSurroundingRegion(target)
			&& distance(actor, target) <= MAXIMUM_ACQUISITION_DISTANCE
			&& geo.hasGeo(actor.getX(), actor.getY()) && geo.hasGeo(target.getX(), target.getY()) && geo.canSeeTarget(actor, target);
	}

	public static Optional<PhantomCombatActorLease.PartyDefensiveControl> previewPartyDefensiveControl(Player caster,
		List<Integer> roster, List<PhantomCombatActorLease.PartyControlEnemy> required, long deadline)
	{
		final Party party = caster.getParty();
		if (!partyControlCasterReady(caster) || !partyControlRoster(caster, party, roster)) { return Optional.empty(); }
		final List<Monster> enemies = partyControlEnemies(caster, required);
		if (enemies.isEmpty()) { return Optional.empty(); }
		final Monster primary = enemies.getFirst();
		final BooleanSupplier current = () -> !deadlineReached(deadline) && partyControlRoster(caster, party, roster);
		PhantomCombatActorLease.PartyDefensiveControl best = null;
		for (Skill skill : caster.getAllSkills())
		{
			if (!current.getAsBoolean()) { break; }
			if (!defensiveAreaSkill(skill) || !nativePveSkillReady(caster, primary, skill)) { continue; }
			final var lawful = partyControlRecipients(caster, party, skill, required);
			final int cast = partyControlSettlementMillis(caster, skill);
			if ((best == null || cast < best.settlementMillis() || cast == best.settlementMillis() && skill.getId() < best.skill().skillId())
				&& PhantomAreaControl131.estimateArea(caster, skill, primary, enemies, PhantomAreaControl131.AreaDomain.PVE, current, lawful) == enemies.size())
			{
				best = new PhantomCombatActorLease.PartyDefensiveControl(new SelectedSkill(skill.getId(), skill.getLevel()), roster, required, cast);
			}
		}
		return deadlineReached(deadline) ? Optional.empty() : Optional.ofNullable(best);
	}

	public static PhantomAreaControl131.Attempt castPartyDefensiveControl(Player caster, PhantomCombatActorLease.PartyDefensiveControl control,
		int remainingMillis, BooleanSupplier current)
	{
		final long survivalDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(remainingMillis);
		final Party party = caster.getParty();
		if (!current.getAsBoolean() || !partyControlCasterReady(caster) || !partyControlRoster(caster, party, control.roster())) { return null; }
		final var skill = caster.getKnownSkill(control.skill().skillId());
		if (skill == null || skill.getLevel() != control.skill().skillLevel() || !defensiveAreaSkill(skill)
			|| partyControlSettlementMillis(caster, skill) >= remainingMillis) { return null; }
		final var enemies = partyControlEnemies(caster, control.enemies());
		if (enemies.isEmpty()) { return null; }
		final var primary = enemies.getFirst();
		final var lawful = partyControlRecipients(caster, party, skill, control.enemies());
		final BooleanSupplier rosterCurrent = () -> current.getAsBoolean() && partyControlRoster(caster, party, control.roster());
		if (!nativePveSkillReady(caster, primary, skill) || !rosterCurrent.getAsBoolean()
			|| PhantomAreaControl131.estimateArea(caster, skill, primary, enemies, PhantomAreaControl131.AreaDomain.PVE, rosterCurrent, lawful) != enemies.size()) { return null; }
		final var result = new PhantomAreaControl131.Attempt[1];
		PlayerNativeWork.run(caster, "party-defensive-control-selection", () ->
		{
			if (!rosterCurrent.getAsBoolean() || !lawful.test(primary)
				|| TimeUnit.MILLISECONDS.toNanos(partyControlSettlementMillis(caster, skill)) >= survivalDeadline - System.nanoTime()) { return; }
			final WorldObject previous = caster.getTarget();
			if (skill.getTargetType() == TargetType.AREA) { caster.setTarget(primary); }
			result[0] = PhantomAreaControl131.castCompleteArea(caster, skill, primary, enemies, rosterCurrent, lawful);
			if (result[0] == null && previous != primary && caster.getTarget() == primary) { caster.setTarget(previous); }
		});
		return result[0];
	}

	private static boolean partyControlCasterReady(Player caster)
	{
		return !caster.isAlikeDead() && !caster.isMoving() && !caster.isAttackingOrCastingNow() && !caster.isTeleporting()
			&& !caster.isInStoreMode() && !caster.hasPendingOwnedStore() && !caster.isCastingSimultaneouslyNow()
			&& caster.getQueuedSkill() == null && caster.getSkills().size() <= PhantomNativeCombatCapability.MAXIMUM_SKILLS;
	}

	private static boolean defensiveAreaSkill(Skill skill)
	{
		return !skill.isDamage() && !skill.isPvPOnly() && skill.getAbnormalTime() >= 2 && PhantomAreaControl131.supportsArea(skill)
			&& (skill.hasEffectType(EffectType.STUN) || skill.hasEffectType(EffectType.PARALYZE)
				|| skill.hasEffectType(EffectType.SLEEP) || skill.hasEffectType(EffectType.FEAR));
	}

	private static int partyControlSettlementMillis(Player caster, Skill skill)
	{
		return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, caster.calculateSkillCastTime(skill)) + 400);
	}

	private static boolean partyControlRoster(Player caster, Party party, List<Integer> roster)
	{
		return party != null && caster.getParty() == party && roster.size() == party.getMembers().size()
			&& party.getMembers().stream().allMatch(member -> roster.contains(member.getObjectId()));
	}

	private static List<Monster> partyControlEnemies(Player caster, List<PhantomCombatActorLease.PartyControlEnemy> required)
	{
		if (required.size() < 2 || required.size() > 8) { return List.of(); }
		final List<Monster> enemies = new ArrayList<>(required.size());
		for (var evidence : required)
		{
			if (!(World.getInstance().findObject(evidence.objectId()) instanceof Monster monster)
				|| !partyControlEnemyCurrent(caster, monster, evidence)) { return List.of(); }
			enemies.add(monster);
		}
		return enemies;
	}

	private static boolean partyControlEnemyCurrent(Player caster, Monster enemy, PhantomCombatActorLease.PartyControlEnemy evidence)
	{
		final var victim = World.getInstance().getPlayer(evidence.protectedObjectId());
		return victim != null && victim.getParty() == caster.getParty() && victim.getInstanceId() == caster.getInstanceId()
			&& victim.recentPlayerAttackers(1).isEmpty() && enemy.getObjectId() == evidence.objectId()
			&& enemy.getNativeEvidenceTarget().spawnGeneration() == evidence.spawnGeneration()
			&& !enemy.isRaid() && !enemy.isAlikeDead() && enemy.getInstanceId() == caster.getInstanceId()
			&& PhantomNativeTravelActions.targetsForCombat(enemy, victim)
			&& (enemy.getHating(victim) > 0 || victim.getAttackByList().contains(enemy));
	}

	private static Predicate<Creature> partyControlRecipients(Player caster, Party party, Skill skill,
		List<PhantomCombatActorLease.PartyControlEnemy> evidence)
	{
		return target -> target instanceof Monster enemy && evidence.stream().anyMatch(item -> partyControlEnemyCurrent(caster, enemy, item))
			&& (!skill.isRemovedOnDamage() || party.getMembers().stream().noneMatch(member -> member != caster
				&& (member.isAttackingNow() || member.isCastingNow()) && PhantomNativeTravelActions.targetsForCombat(member, enemy)));
	}

	private static boolean nativeOffensiveResourcesReady(Player player, Creature target, Skill skill)
	{
		return !player.isSkillDisabled(skill) && player.getCurrentMp() >= player.getStat().getMpConsume(skill)+player.getStat().getMpInitialConsume(skill) && player.getCurrentHp()>skill.getHpConsume() && player.getCharges()>=skill.getChargeConsumeCount() && player.getChargedSouls()>=skill.getMaxSoulConsumeCount()
			&& (skill.getItemConsumeCount()<=0 || player.getInventory().getInventoryItemCount(skill.getItemConsumeId(),-1)>=skill.getItemConsumeCount())
			&& (target==null || !target.isInvul() && !target.isInvulAgainst(skill.getId(),skill.getLevel()));
	}
	private static int maximumLootDistance()
	{
		final int configured = org.l2jmobius.gameserver.config.custom.AutoPlayConfig.PHANTOM_PICKUP_RANGE;
		return configured >= 200 && configured <= 1200 ? configured : 600;
	}
	private static final long MINIMUM_SERVITOR_SKILL_ATTEMPT_NANOS = 3_000_000_000L;
	private static final long RESUMMON_ATTEMPT_NANOS = 5_000_000_000L;
	private static final ConditionPlayerCanSummon CAN_SUMMON_SERVITOR = new ConditionPlayerCanSummon(true);
	private static final Set<String> PARTY_SUPPORT_CAPABILITIES = Set.of("combat.heal", "combat.cleanse", "combat.recharge", "combat.resurrection", "combat.buff", "combat.song", "combat.dance");
	private static final Set<TargetType> PARTY_SUPPORT_TARGET_TYPES = Set.of(TargetType.ONE, TargetType.SELF, TargetType.PARTY, TargetType.PARTY_MEMBER, TargetType.PARTY_NOTME, TargetType.PARTY_OTHER, TargetType.TARGET_PARTY, TargetType.PC_BODY, TargetType.AURA_FRIENDLY, TargetType.AREA_FRIENDLY);
	private final PhantomMaterializationService _materializationService;
	private final Supplier<PhantomGameKnowledgeQuery> _knowledgeSupplier;
	private final Supplier<PhantomProgressionCatalog> _progressionCatalog;

	public L2jCombatBackend(PhantomMaterializationService materializationService, Supplier<PhantomGameKnowledgeQuery> knowledgeSupplier)
	{
		this(materializationService, knowledgeSupplier, () -> null);
	}

	public L2jCombatBackend(PhantomMaterializationService materializationService, Supplier<PhantomGameKnowledgeQuery> knowledgeSupplier, Supplier<PhantomProgressionCatalog> progressionCatalog)
	{
		_materializationService = Objects.requireNonNull(materializationService, "materializationService");
		_knowledgeSupplier = Objects.requireNonNull(knowledgeSupplier, "knowledgeSupplier");
		_progressionCatalog = Objects.requireNonNull(progressionCatalog, "progressionCatalog");
	}

	@Override
	public PhantomCombatActorLease tryAcquireActor(long profileId)
	{
		return _materializationService.tryAcquireAction(profileId).map(lease ->
		{
			final L2jActorLease actor = new L2jActorLease(profileId, lease, _knowledgeSupplier, _progressionCatalog);
			lease.detachContext();
			return actor;
		}).orElse(null);
	}

	/** Visible PvE uses the same native control-item executor, under its existing session command gate. */
	public boolean prepareNativeSupportPet(long profileId, Player expected, long epoch)
	{
		try (var action = _materializationService.tryAcquireAction(profileId).orElse(null))
		{
			if (action == null || action.player() != expected || expected.hasPendingOwnedStore() || expected.isAlikeDead()
				|| expected.isMoving() || expected.isCastingSimultaneouslyNow() || expected.getQueuedSkill() != null) { return false; }
			final var owner = expected.getNativeWorkOwner();
			if (owner == null || !owner.isCurrent() || owner.player() != expected || owner.epoch() != epoch) { return false; }
			return new L2jActorLease(profileId, action, _knowledgeSupplier, _progressionCatalog).tryNativeSupportPet();
		}
	}

	private static final class L2jActorLease implements PhantomCombatActorLease
	{
		private record ScopedSoloSelf(PhantomTacticalDecision.Choice choice, Monster encounter) { }

		private final long _profileId;
		private final ActionLease _materializationLease;
		private final Player _player;
		private final Supplier<PhantomGameKnowledgeQuery> _knowledgeSupplier;
		private final Supplier<PhantomProgressionCatalog> _progressionCatalog;
		private final AtomicBoolean _closed = new AtomicBoolean();
		@Override public boolean executionValid() { return !_closed.get() && _materializationLease.executionValid(); }
		@Override public org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Scope enterExecutionScope() { return _materializationLease.enterExecutionScope(); }
		private final PhantomNativeShotControl _shots;
		private final java.util.LinkedHashMap<Integer, Long> _lootBaselines = new java.util.LinkedHashMap<>();
		private long _nextResummonAttemptNanos;
		private long _nextSupportPetScanNanos;
		private long _nextServitorSkillAttemptNanos;
		private int _controlledServitorObjectId;
		private Map<Integer, Skill> _pveIndexSource = Map.of();
		private List<Skill> _pveIndex = List.of();
		private int _ownedSummonSkillId;
		private SelectedSkill _ownedSelfCast;
		private int _ownedSelfCastTargetObjectId;
		private ScopedSoloSelf _scopedSoloSelf;
		private long _tacticalSelfRetryAfter;
		private long _tacticalPotionRetryAfter;
		private long _tacticalWalkRetryAfter;
		private PlayerNativeEvidence.Target _raidTargetIdentity;
		private Location _ownedSpacing;
		private int _ownedSpacingTargetObjectId;
		private long _spacingStartedNanos;
		private boolean _ownedSpacingTactical;
		private int _spacingAttempts;
		private PhantomLearnedEscape.Attempt _learnedReturn;
		private PhantomAreaControl131.Attempt _partyAreaAttempt;
		private boolean _learnedReturnAttempted;

		private L2jActorLease(long profileId, ActionLease materializationLease, Supplier<PhantomGameKnowledgeQuery> knowledgeSupplier, Supplier<PhantomProgressionCatalog> progressionCatalog)
		{
			_profileId = profileId;
			_materializationLease = materializationLease;
			_player = materializationLease.player();
			_shots = new PhantomNativeShotControl(_player);
			_knowledgeSupplier = knowledgeSupplier;
			_progressionCatalog = progressionCatalog;
		}

		@Override
		public ActorSnapshot actorSnapshot()
		{
			final SkillUseHolder currentSkill = _player.getCurrentSkill();
			final WorldObject target = _player.getTarget();
			return new ActorSnapshot(_player.getObjectId(), _player.getActiveClass(), _player.getInstanceId(), _player.getCurrentHp(), _player.getMaxHp(), _player.getCurrentMp(), _player.getMaxMp(), _player.getCurrentCp(), _player.getMaxCp(), _player.isDead(), _player.isAlikeDead(), _player.isAttackingNow(), _player.isCastingNow(), _player.isMoving(), target == null ? 0 : target.getObjectId(), _player.hasAI() ? _player.getAI().getIntention().name() : Intention.IDLE.name(), currentSkill == null ? 0 : currentSkill.getSkillId(), currentSkill == null ? 0 : currentSkill.getSkillLevel());
		}

		@Override
		public boolean nativeCastPending()
		{
			return _player.isCastingNow() || _player.isCastingSimultaneouslyNow() || _player.getQueuedSkill() != null;
		}

		@Override
		public boolean raidNativeEffectsPending()
		{
			return nativeCastPending() || _player.getSummon() instanceof Servitor servitor
				&& servitor.getObjectId() == _controlledServitorObjectId && servitor.isCastingNow();
		}

		@Override
		public int pvpLevel()
		{
			return _player.getLevel();
		}

		@Override
		public int raidActorLevel()
		{
			return _player.getLevel();
		}

		@Override
		public TargetSnapshot targetSnapshot(int targetObjectId)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster monster))
			{
				return null;
			}
			return targetSnapshot(monster);
		}

		@Override
		public RaidTargetSnapshot raidTargetSnapshot(int targetObjectId)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster monster))
			{
				return null;
			}
			final var identity = monster.getNativeEvidenceTarget();
			if (_raidTargetIdentity == null) { _raidTargetIdentity = identity; }
			return _raidTargetIdentity.equals(identity) ? raidTargetSnapshot(monster) : null;
		}


		@Override
		public PvpTargetSnapshot pvpTargetSnapshot(int targetObjectId)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Player target))
			{
				return null;
			}
			final boolean affiliated = ((_player.getClanId() > 0) && (_player.getClanId() == target.getClanId())) || ((_player.getAllyId() > 0) && (_player.getAllyId() == target.getAllyId()));
			if (affiliated) { return null; }
			final WorldRegion actorRegion = _player.getWorldRegion();
			final boolean surrounding = (actorRegion != null) && actorRegion.isSurroundingRegion(target.getWorldRegion());
			final boolean sameParty = (_player.getParty() != null) && (_player.getParty() == target.getParty());
			final boolean unmanagedEvent = _player.isOnEvent() || target.isOnEvent();
			final boolean olympiad = _player.isInOlympiadMode() || target.isInOlympiadMode();
			final boolean duel = _player.isInDuel() || target.isInDuel();
			final boolean siege = _player.isInSiege() || target.isInSiege() || _player.isInsideZone(ZoneId.SIEGE) || target.isInsideZone(ZoneId.SIEGE);
			final boolean peace = target.isInsidePeaceZone(_player);
			final boolean boatOrAirship = _player.isInBoat() || _player.isInAirShip() || target.isInBoat() || target.isInAirShip();
			final var seen = PhantomOpponentObservation.observe(_player, target);
			return new PvpTargetSnapshot(target.getObjectId(), seen.classId(), target.getInstanceId(), seen.estimatedLevel(), 4, 4, distance(_player, target), true, true, target.isTargetable(), target.isInvisible(), target.isDead(), target.isAlikeDead(), surrounding, peace, sameParty, target == _player, unmanagedEvent, olympiad, duel, siege, _player.isJailed() || target.isJailed(), _player.isFestivalParticipant() || target.isFestivalParticipant(), boatOrAirship, target.isAutoAttackable(_player), target.isInvul(), reachable(_player, target), seen);
		}

		@Override
		public int pvpDeathKillerObjectId(int targetObjectId)
		{
			final Player target = World.getInstance().getPlayer(targetObjectId);
			return target != null && target.isDead() ? target.nativeDeathKillerObjectId() : -1;
		}

		@Override
		public PvpLinkedServitorSnapshot pvpLinkedServitorSnapshot(int ownerObjectId)
		{
			final WorldObject object = World.getInstance().findObject(ownerObjectId);
			if (!(object instanceof Player owner))
			{
				return null;
			}
			final Summon summon = owner.getSummon();
			if (!(summon instanceof Servitor servitor) || (servitor.getOwner() != owner) || (World.getInstance().findObject(servitor.getObjectId()) != servitor))
			{
				return null;
			}
			final WorldRegion actorRegion = _player.getWorldRegion();
			final boolean surrounding = (actorRegion != null) && actorRegion.isSurroundingRegion(servitor.getWorldRegion());
			final boolean sameParty = (_player.getParty() != null) && (_player.getParty() == owner.getParty());
			final boolean incompatible = _player.isOnEvent() || owner.isOnEvent() || _player.isInOlympiadMode() || owner.isInOlympiadMode() || _player.isInDuel() || owner.isInDuel() || _player.isInSiege() || owner.isInSiege() || _player.isJailed() || owner.isJailed() || _player.isFestivalParticipant() || owner.isFestivalParticipant() || _player.isInBoat() || _player.isInAirShip() || owner.isInBoat() || owner.isInAirShip();
			final boolean directThreat = servitor.isAttackingNow() && servitor.getTarget() == _player
				|| servitor.announcesMagicCastAt(_player);
			final var seen = PhantomOpponentObservation.observe(_player, servitor);
			return new PvpLinkedServitorSnapshot(servitor.getObjectId(), owner.getObjectId(), servitor.getInstanceId(), seen.estimatedLevel(), 4, distance(_player, servitor), true, servitor.isTargetable(), servitor.isInvisible(), servitor.isDead(), servitor.isAlikeDead(), servitor.isInvul(), servitor.isSpawned(), surrounding, _player.isInsideZone(ZoneId.PEACE) || servitor.isInsideZone(ZoneId.PEACE), sameParty, owner == _player, incompatible, servitor.canBeAttacked(), directThreat, seen.casting());
		}

		@Override
		public SiegeTargetSnapshot siegeTargetSnapshot(int targetObjectId, PhantomSiegeCombatRequest request)
		{
			if ((request == null) || (request.targetObjectId() != targetObjectId) || (request.castleId() != 3))
			{
				return null;
			}
			final Castle castle = CastleManager.getInstance().getCastleById(request.castleId());
			final Siege siege = castle == null ? null : castle.getSiege();
			if ((castle == null) || (siege == null))
			{
				return null;
			}
			final NativeSide actorSide = side(siege, _player);
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			final WorldRegion actorRegion = _player.getWorldRegion();
			final boolean actorRestricted = _player.isOnEvent() || _player.isInOlympiadMode() || _player.isInDuel() || _player.isJailed() || _player.isFestivalParticipant() || _player.isInBoat() || _player.isInAirShip() || !_player.isInsideZone(ZoneId.SIEGE) || !castle.checkIfInZone(_player.getX(), _player.getY(), _player.getZ());
			if ((request.targetKind() == TargetKind.PLAYER) && (object instanceof Player target))
			{
				final NativeSide targetSide = side(siege, target);
				final boolean surrounding = (actorRegion != null) && actorRegion.isSurroundingRegion(target.getWorldRegion());
				final boolean incompatible = actorRestricted || target.isOnEvent() || target.isInOlympiadMode() || target.isInDuel() || target.isJailed() || target.isFestivalParticipant() || target.isInBoat() || target.isInAirShip() || !target.isInsideZone(ZoneId.SIEGE) || !castle.checkIfInZone(target.getX(), target.getY(), target.getZ()) || (target == _player) || ((_player.getParty() != null) && (_player.getParty() == target.getParty()));
				return new SiegeTargetSnapshot(target.getObjectId(), target.getObjectId(), castle.getResidenceId(), target.getInstanceId(), TargetKind.PLAYER, actorSide, targetSide, target.getCurrentHp(), target.getMaxHp(), distance(_player, target), target.isTargetable(), target.isInvisible(), target.isDead(), target.isAlikeDead(), target.isInvul(), surrounding, _player.isInsideZone(ZoneId.PEACE) || target.isInsideZone(ZoneId.PEACE), incompatible, siege.isInProgress(), castle.getZone().isActive(), target.isAutoAttackable(_player));
			}
			if ((request.targetKind() == TargetKind.DOOR) && (object instanceof Door door) && (door.getCastle() == castle))
			{
				final boolean surrounding = (actorRegion != null) && actorRegion.isSurroundingRegion(door.getWorldRegion());
				final boolean incompatible = actorRestricted || !castle.checkIfInZone(door.getX(), door.getY(), door.getZ());
				return new SiegeTargetSnapshot(door.getObjectId(), door.getId(), castle.getResidenceId(), door.getInstanceId(), TargetKind.DOOR, actorSide, NativeSide.NONE, door.getCurrentHp(), door.getMaxHp(), distance(_player, door), door.isTargetable() && door.isShowHp(), door.isInvisible(), door.isDead(), door.isAlikeDead(), door.isInvul(), surrounding, _player.isInsideZone(ZoneId.PEACE) || door.isInsideZone(ZoneId.PEACE), incompatible, siege.isInProgress(), castle.getZone().isActive(), (actorSide == NativeSide.ATTACKER) && door.isAutoAttackable(_player));
			}
			return null;
		}

		@Override
		public PvpLocalSupportSnapshot pvpLocalSupport(int targetObjectId, int limit)
		{
			if ((limit < 1) || (limit > 32))
			{
				return PvpLocalSupportSnapshot.empty(Math.max(1, Math.min(32, limit)));
			}
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Player target))
			{
				return PvpLocalSupportSnapshot.empty(limit);
			}
			final WorldRegion actorRegion = _player.getWorldRegion();
			if (actorRegion == null)
			{
				return PvpLocalSupportSnapshot.empty(limit);
			}
			final TreeMap<Integer, Player> local = new TreeMap<>();
			for (WorldRegion surrounding : actorRegion.getSurroundingRegions())
			{
				for (WorldObject visible : surrounding.getVisibleObjects())
				{
					if (!(visible instanceof Player player) || (player == _player) || (player == target))
					{
						continue;
					}
					if ((player.getInstanceId() != _player.getInstanceId()) || player.isDead() || player.isAlikeDead() || player.isInvisible() || ((distance(_player, player) > MAXIMUM_ACQUISITION_DISTANCE) && (distance(target, player) > MAXIMUM_ACQUISITION_DISTANCE)))
					{
						continue;
					}
					local.put(player.getObjectId(), player);
					if (local.size() > limit)
					{
						local.pollLastEntry();
					}
				}
			}
			int actorSupport = 0;
			int targetSupport = 0;
			for (Player player : local.values())
			{
				if ((_player.getParty() != null) && (_player.getParty() == player.getParty()))
				{
					actorSupport++;
				}
				if (_player.recentPlayerAttackNanos(player.getObjectId()) > 0)
				{
					targetSupport++;
				}
			}
			return new PvpLocalSupportSnapshot(local.size(), actorSupport, targetSupport, limit);
		}

		@Override
		public PvpConsequenceSnapshot pvpConsequences(int targetObjectId)
		{
			return World.getInstance().getPlayer(targetObjectId) == null ? null : new PvpConsequenceSnapshot(_player.getPvpFlag(), _player.getKarma(), _player.getPvpKills(), _player.getPkKills(), PvpConfig.PVP_NORMAL_TIME, PvpConfig.PVP_PVP_TIME, PvpConfig.KARMA_PK_LIMIT, RatesConfig.KARMA_DROP_LIMIT, RatesConfig.KARMA_RATE_DROP_EQUIP_WEAPON, RatesConfig.KARMA_RATE_DROP_EQUIP, RatesConfig.KARMA_RATE_DROP_ITEM);
		}
		@Override
		public AcquisitionTargetSnapshot acquisitionTargetSnapshot(int targetObjectId)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			return object instanceof Monster monster ? acquisitionSnapshot(monster) : null;
		}

		@Override
		public List<AcquisitionTargetSnapshot> acquisitionTargets(int npcId, int limit, int maximumDistance)
		{
			if ((npcId <= 0) || (limit < 1) || (limit > 8) || (maximumDistance < 1) || (maximumDistance > MAXIMUM_ACQUISITION_DISTANCE))
			{
				return List.of();
			}
			final WorldRegion region = _player.getWorldRegion();
			if (region == null)
			{
				return List.of();
			}
			final ActorSnapshot actor = actorSnapshot();
			final TreeMap<Integer, AcquisitionTargetSnapshot> result = new TreeMap<>();
			for (WorldRegion surrounding : region.getSurroundingRegions())
			{
				for (WorldObject object : surrounding.getVisibleObjects())
				{
					if (object instanceof Monster monster)
					{
						final AcquisitionTargetSnapshot snapshot = acquisitionSnapshot(monster);
						if ((snapshot != null) && snapshot.liveValidFor(actor, npcId, maximumDistance))
						{
							result.put(snapshot.objectId(), snapshot);
							if (result.size() > limit)
							{
								result.pollLastEntry();
							}
						}
					}
				}
			}
			return List.copyOf(result.values());
		}

		@Override
		public long acquisitionInventoryCount(int itemId)
		{
			return itemId > 0 ? _player.getInventory().getInventoryItemCount(itemId, -1) : -1;
		}

		@Override
		public Map<Integer, Long> acquisitionInventoryCounts(List<Integer> exactItemIds)
		{
			PhantomCombatActorLease.validateAcquisitionInventoryItemIds(exactItemIds);
			final Map<Integer, Long> result = new LinkedHashMap<>();
			for (int itemId : exactItemIds)
			{
				result.put(itemId, _player.getInventory().getInventoryItemCount(itemId, -1));
			}
			return Map.copyOf(result);
		}

		@Override
		public int acquisitionLevel()
		{
			return _player.getLevel();
		}

		@Override
		public AcquisitionActorPosition acquisitionPosition()
		{
			return new AcquisitionActorPosition(_player.getX(), _player.getY(), _player.getZ(), _player.getInstanceId());
		}

		@Override
		public int knownSkillLevel(int skillId)
		{
			final Skill skill = skillId > 0 ? _player.getKnownSkill(skillId) : null;
			return skill == null ? 0 : skill.getLevel();
		}

		@Override
		public ManorInventorySnapshot manorInventory(int seedItemId, int cropItemId, int harvesterItemId)
		{
			if ((seedItemId <= 0) || (cropItemId <= 0) || (harvesterItemId <= 0))
			{
				return null;
			}
			final Item seed = exactInventoryItem(seedItemId);
			final Item harvester = exactInventoryItem(harvesterItemId);
			return new ManorInventorySnapshot(seed == null ? 0 : seed.getObjectId(), seed == null ? 0 : seed.getCount(), harvester == null ? 0 : harvester.getObjectId(), harvester == null ? 0 : harvester.getCount(), _player.getInventory().getInventoryItemCount(cropItemId, -1));
		}

		@Override
		public ActionOutcome useExactSeed(int seedObjectId, int seedItemId, int targetObjectId)
		{
			return useExactManorItem(seedObjectId, seedItemId, targetObjectId, "Seed", false);
		}

		@Override
		public ActionOutcome useExactHarvester(int harvesterObjectId, int harvesterItemId, int targetObjectId)
		{
			return useExactManorItem(harvesterObjectId, harvesterItemId, targetObjectId, "Harvester", true);
		}

		@Override
		public QuestStateSnapshot questState(String questName, List<String> expectedVariables)
		{
			if ((questName == null) || questName.isBlank() || (expectedVariables == null) || (expectedVariables.size() > 4) || !expectedVariables.equals(expectedVariables.stream().distinct().sorted().toList()))
			{
				return null;
			}
			final QuestState state = _player.getQuestState(questName);
			if (state == null)
			{
				return null;
			}
			final Map<String, String> variables = new LinkedHashMap<>();
			for (String name : expectedVariables)
			{
				variables.put(name, Objects.toString(state.get(name), ""));
			}
			final String stateName = state.isStarted() ? "STARTED" : state.isCompleted() ? "COMPLETED" : "CREATED";
			return new QuestStateSnapshot(questName, stateName, state.getCond(), variables);
		}

		private Item exactInventoryItem(int itemId)
		{
			return _player.getInventory().getAllItemsByItemId(itemId, false).stream().filter(item -> item.getItemLocation() == ItemLocation.INVENTORY).sorted(Comparator.comparingInt(Item::getObjectId)).findFirst().orElse(null);
		}

		private ActionOutcome useExactManorItem(int objectId, int itemId, int targetObjectId, String expectedHandler, boolean harvest)
		{
			final Item item = _player.getInventory().getItemByObjectId(objectId);
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster target) || (item == null) || (item.getId() != itemId) || (item.getItemLocation() != ItemLocation.INVENTORY) || !(item.getTemplate() instanceof EtcItem etcItem) || !expectedHandler.equals(etcItem.getHandlerName()))
			{
				return ActionOutcome.REJECTED;
			}
			final IItemHandler handler = ItemHandler.getInstance().getHandler(etcItem);
			if ((handler == null) || !expectedHandler.equals(handler.getClass().getSimpleName()))
			{
				return ActionOutcome.REJECTED;
			}
			final AcquisitionTargetSnapshot snapshot = acquisitionSnapshot(target);
			final ActorSnapshot actor = actorSnapshot();
			final boolean valid = harvest ? snapshot.harvestValidFor(actor, target.getId(), snapshot.seedItemId(), MAXIMUM_ACQUISITION_DISTANCE) : snapshot.manorLiveValidFor(actor, target.getId(), MAXIMUM_ACQUISITION_DISTANCE);
			if (!valid)
			{
				return ActionOutcome.REJECTED;
			}
			final var skills = item.getTemplate().getSkills();
			if ((skills == null) || (skills.length != 1))
			{
				return ActionOutcome.REJECTED;
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.isCastingNow() && (current != null) && (current.getSkillId() == skills[0].getSkillId()) && (current.getSkillLevel() == skills[0].getSkillLevel()) && (_player.getAI().getCastTarget() == target))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			_player.setTarget(target);
			return handler.onItemUse(_player, item, false) ? ActionOutcome.ISSUED : ActionOutcome.UNAVAILABLE;
		}

		@Override
		public PlayableSnapshot playableSnapshot(int objectId)
		{
			final WorldObject object = World.getInstance().findObject(objectId);
			if (!(object instanceof Player player))
			{
				return null;
			}
			final WorldObject target = player.getTarget();
			final List<Integer> attackers = player.getAttackByList().stream().filter(Creature::isMonster).map(Creature::getObjectId).distinct().sorted().limit(32).toList();
			return new PlayableSnapshot(player.getObjectId(), player.getActiveClass(), player.getInstanceId(), player.getX(), player.getY(), player.getZ(), player.getCurrentHp(), player.getMaxHp(), player.getCurrentMp(), player.getMaxMp(), player.getCurrentCp(), player.getMaxCp(), player.isDead(), player.isAlikeDead(), player.isCastingNow(), player.isMoving(), target == null ? 0 : target.getObjectId(), attackers);
		}

		private TargetSnapshot targetSnapshot(Monster monster)
		{
			final boolean normalMonster = isNormalMonster(monster) && monster.isMortal() && monster.isSpawned();
			final PhantomGameKnowledgeQuery knowledge = _knowledgeSupplier.get();
			final boolean knowledgeMonster = (knowledge != null) && knowledge.findNpc(monster.getId()).filter(fact -> fact.kind() == NpcKind.MONSTER).isPresent();
			final WorldRegion actorRegion = _player.getWorldRegion();
			final boolean surrounding = (actorRegion != null) && actorRegion.isSurroundingRegion(monster.getWorldRegion());
			final boolean restrictedActor = _player.isOnEvent() || _player.isInOlympiadMode() || _player.isInDuel() || _player.isInSiege() || _player.isInsideZone(ZoneId.SIEGE);
			final boolean peaceRestricted = restrictedActor || _player.isInsideZone(ZoneId.PEACE) || monster.isInsideZone(ZoneId.PEACE);
			return new TargetSnapshot(monster.getObjectId(), monster.getId(), monster.getInstanceId(), monster.getCurrentHp(), monster.getMaxHp(), monster.isDead(), monster.isAlikeDead(), monster.isTargetable(), monster.isAttackable() && monster.isAutoAttackable(_player), monster.isInvul(), normalMonster, knowledgeMonster, distance(_player, monster), peaceRestricted, surrounding);
		}

		private RaidTargetSnapshot raidTargetSnapshot(Monster monster)
		{
			final PhantomGameKnowledgeQuery knowledge = _knowledgeSupplier.get();
			final var fact = knowledge == null ? null : knowledge.findNpc(monster.getId()).orElse(null);
			final Monster master = monster.getLeader();
			final boolean minion = monster.isRaidMinion() && master != null;
			final var masterFact = !minion || knowledge == null ? null : knowledge.findNpc(master.getId()).orElse(null);
			if (minion && fact != null && fact.kind() == NpcKind.MONSTER && masterFact != null && ((masterFact.kind() == NpcKind.RAID_BOSS && master instanceof RaidBoss) || (masterFact.kind() == NpcKind.GRAND_BOSS && master instanceof GrandBoss)))
			{
				final WorldRegion region = _player.getWorldRegion();
				final boolean canonical = monster.isMortal() && monster.isSpawned() && master.isSpawned() && !master.isDead() && master.getInstanceId() == monster.getInstanceId() && master.hasMinions() && master.getMinionList().getSpawnedMinions().contains(monster);
				final boolean restricted = _player.isOnEvent() || _player.isInOlympiadMode() || _player.isInDuel() || _player.isInSiege() || _player.isInsideZone(ZoneId.SIEGE) || _player.isInsideZone(ZoneId.PEACE) || monster.isInsideZone(ZoneId.PEACE);
				return new RaidTargetSnapshot(monster.getObjectId(), monster.getId(), monster.getInstanceId(), monster.getCurrentHp(), monster.getMaxHp(), monster.isDead(), monster.isAlikeDead(), monster.isTargetable(), monster.isAttackable() && monster.isAutoAttackable(_player), monster.isInvul(), canonical, fact.kind(), distance(_player, monster), restricted, region != null && region.isSurroundingRegion(monster.getWorldRegion()), master.getObjectId(), master.getId(), NpcConfig.RAID_DISABLE_CURSE ? 1000 : monster.getLevel() + 8, masterFact.kind());
			}
			if ((fact == null) || ((fact.kind() != NpcKind.RAID_BOSS) && (fact.kind() != NpcKind.GRAND_BOSS)))
			{
				return null;
			}
			final boolean canonicalRaidMonster = monster.isRaid() && monster.isMortal() && monster.isSpawned() && (((fact.kind() == NpcKind.GRAND_BOSS) && (monster instanceof GrandBoss)) || ((fact.kind() == NpcKind.RAID_BOSS) && (monster instanceof RaidBoss) && !(monster instanceof GrandBoss)));
			final WorldRegion actorRegion = _player.getWorldRegion();
			final boolean surrounding = (actorRegion != null) && actorRegion.isSurroundingRegion(monster.getWorldRegion());
			final boolean restrictedActor = _player.isOnEvent() || _player.isInOlympiadMode() || _player.isInDuel() || _player.isInSiege() || _player.isInsideZone(ZoneId.SIEGE);
			final boolean peaceRestricted = restrictedActor || _player.isInsideZone(ZoneId.PEACE) || monster.isInsideZone(ZoneId.PEACE);
			return new RaidTargetSnapshot(monster.getObjectId(), monster.getId(), monster.getInstanceId(), monster.getCurrentHp(), monster.getMaxHp(), monster.isDead(), monster.isAlikeDead(), monster.isTargetable(), monster.isAttackable() && monster.isAutoAttackable(_player), monster.isInvul(), canonicalRaidMonster, fact.kind(), distance(_player, monster), peaceRestricted, surrounding);
		}

		private AcquisitionTargetSnapshot acquisitionSnapshot(Monster monster)
		{
			final TargetSnapshot target = targetSnapshot(monster);
			if (target == null)
			{
				return null;
			}
			final var seed = monster.getSeed();
			final Spawn spawn = monster.getSpawn();
			final var territory = spawn == null ? null : spawn.getSpawnTerritory();
			final var geometry = territory == null ? null : territory.geometrySnapshot().orElse(null);
			final Location loaded = spawn == null ? null : spawn.getSpawnLocation();
			final int loadedX = spawn == null ? 0 : loaded == null ? spawn.getX() : loaded.getX();
			final int loadedY = spawn == null ? 0 : loaded == null ? spawn.getY() : loaded.getY();
			final boolean exactPoint = (spawn != null) && (territory == null) && (spawn.getLocationId() == 0) && ((loadedX != 0) || (loadedY != 0));
			return new AcquisitionTargetSnapshot(target.objectId(), target.npcId(), target.instanceId(), target.distance(), target.dead(), target.alikeDead(), target.targetable(), target.attackable(), target.invulnerable(), target.normalMonster(), target.knowledgeMonster(), target.peaceRestricted(), target.surroundingRegion(), monster.isSpoiled(), monster.getSpoilerObjectId(), monster.isSweepActive(), monster.checkSpoilOwner(_player, false), monster.getLevel(), monster.getTemplate().canBeSown(), monster.isRaid(), monster instanceof Chest, monster.isSeeded(), monster.getSeederId(), seed == null ? 0 : seed.getSeedId(), monster.getOnKillDelay(), monster.getX(), monster.getY(), monster.getZ(), spawn != null, geometry != null, exactPoint, geometry == null ? "" : geometry.territoryName(), geometry == null ? "" : geometry.sourcePath(), geometry == null ? "" : geometry.hash());
		}

		@Override
		public Optional<SelectedSkill> npcAggroSkill(int targetObjectId)
		{
			return npcAggroSkill(targetObjectId, null);
		}

		@Override
		public Optional<SelectedSkill> npcRaidAggroSkill(PhantomRaidCombatRequest request)
		{
			return request == null ? Optional.empty() : npcAggroSkill(request.targetObjectId(), request);
		}

		@Override
		public Optional<SelectedSkill> npcRaidDefenseSkill(PhantomRaidCombatRequest request)
		{
			if (request == null || nativeCastPending() || World.getInstance().getPlayer(_player.getObjectId()) != _player) { return Optional.empty(); }
			final ActorSnapshot actor = actorSnapshot();
			final WorldObject object = World.getInstance().findObject(request.targetObjectId());
			if (actor.dead() || actor.alikeDead() || actor.casting() || actor.moving() || actor.currentHp() > actor.maximumHp() * 0.75 || !(object instanceof Monster target) || !raidTargetCurrent(request, target) || target.getMostHated() != _player || !org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(target, _player)) { return Optional.empty(); }
			if (actor.attacking() && (!_player.hasAI() || _player.getAI().getIntention() != Intention.ATTACK || _player.getAI().getAttackTarget() != target || _player.getTarget() != target)) { return Optional.empty(); }
			return _player.getAllSkills().stream().filter(skill -> PhantomCombatSkillSafety.supportsRaidSelfDefense(skill, _player.isTransformed()))
				.filter(skill -> !_player.isSkillDisabled(skill) && PhantomSupportEffectAuthority.status(_player, skill, 0) == PhantomSupportEffectAuthority.Status.MISSING && _player.getCurrentMp() >= Math.max(skill.getMpInitialConsume() + skill.getMpConsume(), _player.getStat().getMpInitialConsume(skill) + _player.getStat().getMpConsume(skill)) && _player.getCharges() >= skill.getChargeConsumeCount() && (skill.getItemConsumeCount() <= 0 || _player.getInventory().getInventoryItemCount(skill.getItemConsumeId(), -1) >= skill.getItemConsumeCount()) && skill.checkCondition(_player, _player, false))
				.sorted(Comparator.comparingInt(Skill::getLevel).reversed().thenComparingInt(Skill::getId)).findFirst().map(skill -> new SelectedSkill(skill.getId(), skill.getLevel()));
		}

		@Override
		public ActionOutcome castNpcRaidDefense(PhantomRaidCombatRequest request, SelectedSkill selected)
		{
			if (selected == null || _player.isCastingNow() || _player.isAttackingNow() || npcRaidDefenseSkill(request).filter(selected::equals).isEmpty()) { return ActionOutcome.REJECTED; }
			final Skill skill = _player.getKnownSkill(selected.skillId());
			if (skill == null || skill.getLevel() != selected.skillLevel() || !_player.checkDoCastConditions(skill) || !skill.checkCondition(_player, _player, false)) { return ActionOutcome.UNAVAILABLE; }
			if (!(World.getInstance().findObject(request.targetObjectId()) instanceof Monster target)
				|| !raidTargetCurrent(request, target) || nativeCastPending()) { return ActionOutcome.REJECTED; }
			_ownedSelfCast = selected;
			_ownedSelfCastTargetObjectId = request.targetObjectId();
			_player.setTarget(_player);
			_player.setCurrentSkill(skill, false, false);
			_player.getAI().setIntention(Intention.CAST, skill, _player);
			return ActionOutcome.ISSUED;
		}

		private Optional<SelectedSkill> npcAggroSkill(int targetObjectId, PhantomRaidCombatRequest request)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			final ActorSnapshot actor = actorSnapshot();
			if (actor.dead() || actor.alikeDead() || actor.casting() || !(object instanceof Monster target) || !(request == null ? validNpcTacticTarget(target, actor) : !nativeCastPending() && raidTargetCurrent(request, target)))
			{
				return Optional.empty();
			}
			if (actor.attacking() && (request == null || !_player.hasAI() || _player.getAI().getIntention() != Intention.ATTACK || _player.getAI().getAttackTarget() != target || _player.getTarget() != target)) { return Optional.empty(); }
			// GetAgro can recruit a native clan beyond the admitted encounter, even for ONE.
			if (request != null && target.getTemplate().getClans() != null && !target.getTemplate().getClans().isEmpty()) { return Optional.empty(); }
			final Creature victim = target.getMostHated();
			final boolean primaryHeld = victim == _player && org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(target, _player);
			if (request == null && primaryHeld) { return Optional.empty(); }
			if ((victim != null) && (victim != _player) && ((victim.asPlayer() == null) || (_player.getParty() == null) || (victim.asPlayer().getParty() != _player.getParty())))
			{
				return Optional.empty();
			}
			final var available = _player.getAllSkills().stream().filter(skill -> (!primaryHeld && PhantomCombatSkillSafety.supportsNpcAggro(skill, _player.isTransformed())) || !npcAreaAggroTargets(skill, target, actor, request).isEmpty())
				.filter(skill -> !_player.isSkillDisabled(skill) && (_player.getCurrentMp() >= Math.max(skill.getMpInitialConsume() + skill.getMpConsume(), _player.getStat().getMpInitialConsume(skill) + _player.getStat().getMpConsume(skill))) && (_player.getCharges() >= skill.getChargeConsumeCount()) && ((skill.getItemConsumeCount() <= 0) || (_player.getInventory().getInventoryItemCount(skill.getItemConsumeId(), -1) >= skill.getItemConsumeCount())) && skill.checkCondition(_player, target, false))
				.sorted(AcademyTactics.AGGRO_ORDER);
			final var model = AcademyTactics.live();
			if (model == null || !model.products()) { return available.findFirst().map(s -> new SelectedSkill(s.getId(), s.getLevel())); }
			final var candidates = available.limit(33).toList();
			if (candidates.isEmpty()) { return Optional.empty(); }
			final var selected = AcademyTactics.aggroChoice(_player, target, candidates, model).skill();
			return Optional.of(new SelectedSkill(selected.getId(), selected.getLevel()));
		}

		private List<WorldObject> npcAreaAggroTargets(Skill skill, Monster primary, ActorSnapshot actor, PhantomRaidCombatRequest request)
		{
			// The frozen-list native cast must not bypass PlayerAI movement, bow-reuse or REST admission.
			if (!PhantomCombatSkillSafety.supportsNpcAreaAggro(skill, _player.isTransformed()) || _player.isMoving() || (_player.getBowAttackEndTime() > GameTimeTaskManager.getInstance().getGameTicks()) || (skill.isMagic() && _player.hasAI() && (_player.getAI().getIntention() == Intention.REST))) { return List.of(); }
			final List<WorldObject> recipients = skill.getTargetList(_player, false, primary);
			if ((recipients == null) || (recipients.size() < 2) || (recipients.size() > 16) || !recipients.contains(primary)) { return List.of(); }
			boolean needsDefense = false;
			for (WorldObject recipient : recipients)
			{
				if (!(recipient instanceof Monster monster) || !(request == null ? isNormalMonster(monster) && targetSnapshot(monster).validFor(actor, MAXIMUM_ACQUISITION_DISTANCE) : validRaidAggroRecipient(monster, actor, request)) || (World.getInstance().findObject(monster.getObjectId()) != monster)) { return List.of(); }
				// Native GetAgro also calls clan assistance beyond the Aura recipients. Keep that unsupported.
				final var clans = monster.getTemplate().getClans();
				if ((clans != null) && !clans.isEmpty()) { return List.of(); }
				final Creature victim = monster.getMostHated();
				if ((victim == null) || ((victim != _player) && ((victim.asPlayer() == null) || (_player.getParty() == null) || (victim.asPlayer().getParty() != _player.getParty()))) || ((monster.getTarget() != victim) && (!monster.hasAI() || (monster.getAI().getAttackTarget() != victim)))) { return List.of(); }
				needsDefense |= victim != _player;
			}
			return request == null || needsDefense ? recipients : List.of();
		}

		private boolean validRaidAggroRecipient(Monster monster, ActorSnapshot actor, PhantomRaidCombatRequest request)
		{
			final RaidTargetSnapshot snapshot = raidTargetSnapshot(monster);
			return snapshot != null && snapshot.validAggroRecipientFor(actor, request, MAXIMUM_ACQUISITION_DISTANCE, _player.getLevel());
		}

		@Override
		public ActionOutcome castNpcAggro(int targetObjectId, SelectedSkill selected)
		{
			return castNpcAggro(targetObjectId, selected, null);
		}

		@Override
		public ActionOutcome castNpcRaidAggro(PhantomRaidCombatRequest request, SelectedSkill selected)
		{
			return request == null ? ActionOutcome.REJECTED : castNpcAggro(request.targetObjectId(), selected, request);
		}

		private ActionOutcome castNpcAggro(int targetObjectId, SelectedSkill selected, PhantomRaidCombatRequest request)
		{
			if ((selected == null) || _player.isCastingNow() || _player.isAttackingNow() || npcAggroSkill(targetObjectId, request).filter(selected::equals).isEmpty())
			{
				return ActionOutcome.REJECTED;
			}
			final WorldObject target = World.getInstance().findObject(targetObjectId);
			if (!(target instanceof Monster monster) || request != null && (!raidTargetCurrent(request, monster) || nativeCastPending()))
			{
				return ActionOutcome.REJECTED;
			}
			final Skill skill = _player.getKnownSkill(selected.skillId());
			if ((skill == null) || (skill.getLevel() != selected.skillLevel()))
			{
				return ActionOutcome.REJECTED;
			}
			if (PhantomCombatSkillSafety.supportsNpcAreaAggro(skill, _player.isTransformed()))
			{
				final List<WorldObject> recipients = npcAreaAggroTargets(skill, monster, actorSnapshot(), request);
				if (recipients.isEmpty()) { return ActionOutcome.REJECTED; }
				if (!_player.checkDoCastConditions(skill) || !skill.checkCondition(_player, target, false)) { return ActionOutcome.UNAVAILABLE; }
				_player.setTarget(target);
				_player.setCurrentSkill(skill, false, false);
				// Keep the exact unfiltered native recipient list: later entrants cannot acquire forced targets.
				// Native cast launch still owns range/LOS, MP/items, reuse, effects and callback retirement.
				_player.doCast(skill, _player, new ArrayList<>(recipients));
				return ActionOutcome.ISSUED;
			}
			_player.setTarget(target);
			if (!_player.checkDoCastConditions(skill))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			_player.getAI().setIntention(Intention.CAST, skill, target);
			return ActionOutcome.ISSUED;
		}

		@Override
		public boolean supportsSkill(SelectedSkill selected, PhantomCombatMode mode)
		{
			final Skill skill = _player.getKnownSkill(selected.skillId());
			return skill != null && skill.getLevel() == selected.skillLevel() && supportsPveSkill(_player, skill, mode);
		}

		@Override
		public List<SelectedSkill> learnedPveSkills(PhantomCombatMode mode)
		{
			final var learned = _player.getSkills();
			if (learned.size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS)
			{
				return List.of();
			}
			if (!_pveIndexSource.equals(learned))
			{
				final var snapshot = Map.copyOf(learned);
				if (snapshot.size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS)
				{
					return List.of();
				}
				_pveIndex = indexNativePveSkills(snapshot.values());
				_pveIndexSource = snapshot;
			}
			return selectNativePveSkills(_player, mode, _pveIndex);
		}

		@Override
		public boolean skillReady(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode)
		{
			if (!executionValid() || selected == null || !supportsSkill(selected, mode)
				|| !(World.getInstance().findObject(targetObjectId) instanceof Monster target)
				|| !targetSnapshot(target).validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE))
			{
				return false;
			}
			final Skill skill = _player.getKnownSkill(selected.skillId());
			// isSkillDisabled covers both timestamps and short/shared disable-map entries.
			// Cast range/LOS remain with the existing spacing and native dispatch owners.
			return skill != null && skill.getLevel() == selected.skillLevel() && nativePveSkillReady(_player, target, skill);
		}

		@Override
		public boolean supportsPvpSkill(SelectedSkill selected, PhantomCombatMode mode)
		{
			final Skill skill = _player.getKnownSkill(selected.skillId());
			if ((skill == null) || (skill.getLevel() != selected.skillLevel()))
			{
				return false;
			}
			return (mode != PhantomCombatMode.RANGED_PHYSICAL || supportsNormalAttack(mode) || skill.ignoresEquipmentPreconditions(_player))
				&& PhantomPvpSkillSafety.supports(skill, mode, _player.isTransformed());
		}

		@Override public List<SelectedSkill> learnedPvpSkills(PhantomCombatMode mode, int limit) { return nativePvpSkills(_player, mode, limit); }

		@Override
		public List<StockPvpSkill> stockPvpSkills(PhantomCombatMode mode, int ownerObjectId, int tacticalTargetObjectId)
		{
			if (!executionValid() || !(World.getInstance().findObject(ownerObjectId) instanceof Player opponent)) { return List.of(); }
			final var snapshot = pvpTargetSnapshot(ownerObjectId);
			if (snapshot == null || !snapshot.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE)) { return List.of(); }
			final var target = pvpActionTarget(opponent, tacticalTargetObjectId, snapshot);
			final var weapon = _player.getActiveWeaponItem();
			final boolean ranged = weapon != null && (weapon.getItemType() == WeaponType.BOW || weapon.getItemType() == WeaponType.CROSSBOW);
			if (target == null || !mode.magic() && ranged != (mode == PhantomCombatMode.RANGED_PHYSICAL)) { return List.of(); }
			// The historical picker samples the selected target before dispatch retargets the player.
			// Only native cast conditions and our own confirmed Sleep can qualify readiness here.
			final var rankTarget = _player.getTarget() == target ? target : null;
			return _player.getAllSkills().stream()
				.filter(skill -> PhantomPvpSkillSafety.supports(skill, mode, _player.isTransformed()))
				.limit(TacticalObservationV3.STOCK_PVP_SCAN_LIMIT)
				.map(skill ->
				{
					final var selected = new SelectedSkill(skill.getId(), skill.getLevel());
					return stockPvpSkill(_player, rankTarget, skill, selected, supportsPvpSkill(selected, mode));
				})
				.toList();
		}

		@Override
		public List<SelectedSkill> rankOffensiveSkills(int targetObjectId, boolean pvp, List<SelectedSkill> candidates)
		{
			return rankOffensiveSkills(targetObjectId, pvp, candidates, Map.of());
		}

		@Override
		public TacticalOffense tacticalOffense(int opponentId, int targetObjectId, boolean pvp, PhantomCombatMode mode, boolean canSpendMp, boolean normalAttack)
		{
			_scopedSoloSelf = null;
			final var party = _player.getParty();
			if (!executionValid() || pvp && party != null || !(World.getInstance().findObject(targetObjectId) instanceof Creature target)
				|| target.isRaid() || target.isAlikeDead()) { return null; }
			final boolean utility = !pvp && party == null && _player.getSummon() == null && !_player.hasServitor()
				&& target instanceof Monster monster && isNormalMonster(monster) && PhantomTacticalDecision.mayConsiderSoloUtility(_player, monster);
			if (utility && _player.getTarget() != target && target instanceof Monster monster
				&& targetSnapshot(monster).validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE)
				&& soloUtilityTerrain(_player, monster) && !selectNormalCombatTarget(monster)) { return null; }
			final var choice = PhantomTacticalDecision.choose(_player, target, pvp, normalAttack && supportsNormalAttack(mode), skill ->
			{
				if (!canSpendMp && !(utility && PhantomSoloUtility058.inspect(skill) == PhantomSoloUtility058.Support.MANA_RECOVERY
					&& _player.getStat().getMpConsume(skill) == 0 && _player.getStat().getMpInitialConsume(skill) == 0)) { return false; }
				if (utility ? PhantomTacticalDecision.soloSelfSkill(skill) : PhantomTacticalDecision.selfSkill(skill))
				{
					return party == null && (_tacticalSelfRetryAfter == 0 || System.nanoTime() - _tacticalSelfRetryAfter >= 0);
				}
				final var selected = new SelectedSkill(skill.getId(), skill.getLevel());
				return pvp ? supportsPvpSkill(selected, mode) : target instanceof Monster && supportsSkill(selected, mode)
					&& !skill.hasEffectType(EffectType.AGGRESSION);
			}, deadline -> party == null && (_tacticalPotionRetryAfter == 0 || System.nanoTime() - _tacticalPotionRetryAfter >= 0)
				? tacticalHealingPotion(_player, 0, deadline) : null, false,
				party == null && _spacingAttempts < 4 && (_tacticalWalkRetryAfter == 0 || System.nanoTime() - _tacticalWalkRetryAfter >= 0), _profileId, false);
			if (choice == null) { return null; }
			final SelectedSkill selected = choice.skill() == null ? null : new SelectedSkill(choice.skill().getId(), choice.skill().getLevel());
			final boolean legacySelf = PhantomTacticalDecision.selfSkill(choice.skill());
			final boolean scopedSelf = utility && choice.soloUtilityAdvised() && choice.skill() != null
				&& soloUtilitySelfSkill(choice.skill());
			final boolean self = legacySelf || scopedSelf;
			if (selected != null && !(scopedSelf ? nativeSoloSelfSkillReady(_player, choice.skill())
				: self ? nativePveSkillReady(_player, _player, choice.skill())
				: pvp ? pvpSkillReady(opponentId, targetObjectId, selected, mode) : skillReady(targetObjectId, selected, mode))) { return null; }
			if (scopedSelf) { _scopedSoloSelf = new ScopedSoloSelf(choice, (Monster) target); }
			return new TacticalOffense(selected, choice.waiting(), self, () -> executionValid() && _player.getParty() == party && choice.current(_player, target),
				() -> PhantomTacticalDecision.submitted(pvp ? "combat.pvp" : "combat.pve", _profileId, _player, target, choice), choice.potion(), choice.walk(),
				cast -> PhantomTacticalDecision.observeCast(_player, target, choice, cast));
		}

		@Override
		public TacticalOffense tacticalRaidOffense(PhantomRaidCombatRequest request, boolean canSpendMp, boolean normalAttack)
		{
			if (!(World.getInstance().findObject(request.targetObjectId()) instanceof Monster target)
				|| !raidTargetCurrent(request, target) || nativeCastPending()) { return null; }
			final var party = _player.getParty();
			final var choice = PhantomTacticalDecision.chooseRaid(_player, target, request,
				normalAttack && supportsNormalAttack(request.mode()) && !target.isSleeping(),
				skill -> canSpendMp && (PhantomTacticalDecision.selfSkill(skill) ? tacticalSelfAvailable() : raidOffensiveSkill(skill, request.mode()) && !target.isSleeping()),
				deadline -> _tacticalPotionRetryAfter == 0 || System.nanoTime() - _tacticalPotionRetryAfter >= 0
					? tacticalHealingPotion(_player, 0, deadline) : null);
			if (choice == null) { return null; }
			final Skill skill = choice.skill();
			final var selected = skill == null ? null : new SelectedSkill(skill.getId(), skill.getLevel());
			final boolean self = PhantomTacticalDecision.selfSkill(skill);
			if (skill != null && !nativePveSkillReady(_player, self ? _player : target, skill)) { return null; }
			return new TacticalOffense(selected, choice.waiting(), self,
				() -> _player.getParty() == party && raidTargetCurrent(request, target) && choice.current(_player, target),
				() -> PhantomTacticalDecision.submitted("combat.raid", _profileId, _player, target, choice), choice.potion(), null,
				cast -> PhantomTacticalDecision.observeCast(_player, target, choice, cast));
		}

		private boolean tacticalSelfAvailable()
		{
			return _tacticalSelfRetryAfter == 0 || System.nanoTime() - _tacticalSelfRetryAfter >= 0;
		}

		@Override
		public ActionOutcome useRaidTacticalPotion(PhantomRaidCombatRequest request, TacticalPotion potion, BooleanSupplier current)
		{
			final var outcome = L2jCombatBackend.useTacticalPotion(_player, potion,
				() -> !nativeCastPending() && World.getInstance().findObject(request.targetObjectId()) instanceof Monster target
					&& raidTargetCurrent(request, target) && current.getAsBoolean());
			if (outcome != ActionOutcome.ISSUED) { _tacticalPotionRetryAfter = System.nanoTime() + 700_000_000L; }
			return outcome;
		}

		@Override
		public ActionOutcome useTacticalPotion(TacticalPotion potion, java.util.function.BooleanSupplier current)
		{
			final ActionOutcome outcome = L2jCombatBackend.useTacticalPotion(_player, potion,
				() -> executionValid() && !_player.isInParty() && !nativeCastPending() && current.getAsBoolean());
			if (outcome != ActionOutcome.ISSUED) { _tacticalPotionRetryAfter = System.nanoTime() + 700_000_000L; }
			return outcome;
		}

		@Override
		public ActionOutcome castTacticalSelf(int targetObjectId, SelectedSkill selected, java.util.function.BooleanSupplier current)
		{
			final var scoped = _scopedSoloSelf;
			_scopedSoloSelf = null;
			return _player.isInParty() ? ActionOutcome.REJECTED : dispatchSelfCast(targetObjectId, selected, current, scoped);
		}

		@Override
		public ActionOutcome castRaidTacticalSelf(PhantomRaidCombatRequest request, SelectedSkill selected, BooleanSupplier current)
		{
			return dispatchSelfCast(request.targetObjectId(), selected, () -> current.getAsBoolean()
				&& World.getInstance().findObject(request.targetObjectId()) instanceof Monster target && raidTargetCurrent(request, target), null);
		}

		private ActionOutcome dispatchSelfCast(int targetObjectId, SelectedSkill selected, BooleanSupplier current, ScopedSoloSelf scoped)
		{
			if (selected == null || !executionValid() || scoped == null && !current.getAsBoolean() || _player.isTeleporting()
				|| _player.isAlikeDead() || _player.isMoving() || _player.isAttackingOrCastingNow() || _player.isCastingSimultaneouslyNow()
				|| _player.getQueuedSkill() != null || nativeCastPending()) { return ActionOutcome.REJECTED; }
			final Skill skill = _player.getKnownSkill(selected.skillId());
			if (scoped != null)
			{
				final Monster target = scoped.encounter();
				if (skill != scoped.choice().skill() || skill.getLevel() != selected.skillLevel() || target.getObjectId() != targetObjectId)
				{ return ActionOutcome.REJECTED; }
				if (!castSoloSelfUtility(_player, target, skill, () -> executionValid() && current.getAsBoolean(),
					() -> executionValid() && scoped.choice().soloUtilityCurrentAfterLaunch(_player, target), scoped.choice().soloUtilityEffectReceipt()))
				{
					_tacticalSelfRetryAfter = System.nanoTime() + 700_000_000L;
					return ActionOutcome.UNAVAILABLE;
				}
				_ownedSelfCast = selected;
				_ownedSelfCastTargetObjectId = targetObjectId;
				return ActionOutcome.ISSUED;
			}
			if (skill == null || skill.getLevel() != selected.skillLevel() || !PhantomTacticalDecision.selfSkill(skill)
				|| !nativePveSkillReady(_player, _player, skill) || !skill.checkCondition(_player, _player, true))
			{
				_tacticalSelfRetryAfter = System.nanoTime() + 700_000_000L;
				return ActionOutcome.UNAVAILABLE;
			}
			if (!executionValid() || !current.getAsBoolean() || _player.getKnownSkill(skill.getId()) != skill) { return ActionOutcome.REJECTED; }
			if (!_player.useMagic(skill, false, true))
			{
				_tacticalSelfRetryAfter = System.nanoTime() + 700_000_000L;
				return ActionOutcome.UNAVAILABLE;
			}
			_ownedSelfCast = selected;
			_ownedSelfCastTargetObjectId = targetObjectId;
			return ActionOutcome.ISSUED;
		}

		@Override
		public List<SelectedSkill> rankOffensiveSkills(int targetObjectId, boolean pvp, List<SelectedSkill> candidates, Map<SelectedSkill, Integer> areaCounts)
		{
			if (candidates.size() < 2 || !executionValid() || !(World.getInstance().findObject(targetObjectId) instanceof Creature target)
				|| target.isAlikeDead() || target.getInstanceId() != _player.getInstanceId())
			{
				return candidates;
			}
			return PhantomNativeCombatCapability.rankOffense(_player, target, pvp, candidates, areaCounts);
		}

		@Override
		public boolean preservePartyControl(int targetObjectId)
		{
			if (!executionValid() || !(World.getInstance().findObject(targetObjectId) instanceof Monster target)
				|| !target.isSleeping())
			{
				return false;
			}
			final var party = _player.getParty();
			if (party == null || target.getEffectList().getEffects().stream().noneMatch(info -> info.isInUse() && info.getSkill().isRemovedOnDamage()
				&& info.getSkill().hasEffectType(EffectType.SLEEP) && info.getEffector() instanceof Player source && source.getParty() == party))
			{
				return false;
			}
			// Drop only renewal of this actor's attack intention. An earned hit or cast can finish under its own native owner.
			if (_player.hasAI() && _player.getAI().getIntention() == Intention.ATTACK && _player.getAI().getAttackTarget() == target)
			{
				_player.getAI().setIntention(Intention.IDLE);
			}
			return true;
		}

		@Override
		public ActionOutcome castPartyDefensiveControl(PhantomCombatActorLease.PartyDefensiveControl control, int remainingMillis, BooleanSupplier current)
		{
			if (!executionValid() || _partyAreaAttempt != null) { return ActionOutcome.UNAVAILABLE; }
			_partyAreaAttempt = L2jCombatBackend.castPartyDefensiveControl(_player, control, remainingMillis,
				() -> executionValid() && current.getAsBoolean());
			return _partyAreaAttempt == null ? ActionOutcome.UNAVAILABLE : ActionOutcome.ISSUED;
		}

		@Override
		public List<PartyAreaChoice> partyAreaChoices(PhantomCombatRequest request, java.util.function.BooleanSupplier sessionCurrent)
		{
			final var party = _player.getParty();
			if (request.partyRoles() == null || party == null || _player.isMoving() || _player.isTransformed()
				|| _player.getSkills().size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS || !executionValid()
				|| !(World.getInstance().findObject(request.targetObjectId()) instanceof Monster primary))
			{
				return List.of();
			}
			final List<Player> roster = List.copyOf(party.getMembers());
			final Set<Integer> memberIds = request.partyRoles().members();
			if (roster.size() < 2 || roster.size() != memberIds.size() || roster.stream().anyMatch(member -> !memberIds.contains(member.getObjectId())))
			{
				return List.of();
			}
			final java.util.function.BooleanSupplier authority = () -> sessionCurrent.getAsBoolean() && executionValid()
				&& _player.getParty() == party && party.getMembers().size() == roster.size() && party.getMembers().containsAll(roster);
			final ActorSnapshot actor = actorSnapshot();
			if (!authority.getAsBoolean() || !targetSnapshot(primary).validFor(actor, MAXIMUM_ACQUISITION_DISTANCE)) { return List.of(); }
			final var nearby = World.getInstance().getVisibleObjectsInRange(_player, Monster.class, MAXIMUM_ACQUISITION_DISTANCE);
			final List<Monster> approved = java.util.stream.Stream.concat(java.util.stream.Stream.of(primary), nearby.stream()
				.filter(monster -> monster != primary && protectsPartyFrom(monster, roster))
				.filter(monster -> targetSnapshot(monster).validFor(actor, MAXIMUM_ACQUISITION_DISTANCE))
				.sorted(Comparator.comparingInt(Monster::getObjectId)).limit(15)).toList();
			if (approved.size() < 2) { return List.of(); }
			final List<PartyAreaChoice> choices = new ArrayList<>();
			for (Skill skill : _player.getAllSkills())
			{
				if (!PhantomAreaControl131.supportsArea(skill) || skill.isPvPOnly()
					|| !(request.mode().magic() ? skill.isMagic() : skill.isPhysical()) || !nativePveSkillReady(_player, primary, skill))
				{
					continue;
				}
				final java.util.function.Predicate<Creature> lawful = recipient -> recipient instanceof Monster monster
					&& targetSnapshot(monster).validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE)
					&& (monster == primary || protectsPartyFrom(monster, roster))
					&& (skill.isDamage() || !recipient.isAffectedBySkill(skill.getId()))
					&& (!skill.hasEffectType(EffectType.SLEEP) || roster.stream().noneMatch(member -> member != _player
						&& member.getTarget() == monster && (member.isAttackingNow() || member.isCastingNow())));
				final int count = PhantomAreaControl131.estimateArea(_player, skill, primary, approved,
					PhantomAreaControl131.AreaDomain.PVE, authority, lawful);
				if (count >= 2)
				{
					final var selected = new SelectedSkill(skill.getId(), skill.getLevel());
					choices.add(new PartyAreaChoice(selected, count, skill.isDamage(), atPublication ->
					{
						if (!authority.getAsBoolean() || !selectNormalCombatTarget(primary)) { return ActionOutcome.REJECTED; }
						_partyAreaAttempt = PhantomAreaControl131.castArea(_player, skill, primary, approved,
							PhantomAreaControl131.AreaDomain.PVE, false, authority, lawful, atPublication);
						return _partyAreaAttempt == null ? ActionOutcome.UNAVAILABLE : ActionOutcome.ISSUED;
					}));
				}
			}
			return List.copyOf(choices);
		}

		private static boolean protectsPartyFrom(Monster monster, List<Player> roster)
		{
			final Creature victim = monster.getMostHated();
			return victim instanceof Player && roster.contains(victim)
				&& (monster.getTarget() == victim || monster.hasAI() && monster.getAI().getAttackTarget() == victim);
		}

		@Override public boolean pvpSkillReady(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode)
		{
			return pvpSkillReady(targetObjectId, targetObjectId, selected, mode);
		}

		@Override
		public boolean pvpSkillReady(int playerObjectId, int tacticalTargetObjectId, SelectedSkill selected, PhantomCombatMode mode)
		{
			final var owner = World.getInstance().findObject(playerObjectId);
			final var facts = pvpTargetSnapshot(playerObjectId);
			if (!(owner instanceof Player opponent) || facts == null || !facts.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE)
				|| !supportsPvpSkill(selected, mode))
			{
				return false;
			}
			final var target = pvpActionTarget(opponent, tacticalTargetObjectId, facts);
			final var skill = _player.getKnownSkill(selected.skillId());
			return target != null && skill != null && skill.getLevel() == selected.skillLevel() && nativePvpSkillReady(_player, target, skill)
				&& _player.checkDoCastConditions(skill) && (!PhantomPvpSkillSafety.requiresRear(skill) || !_player.isInFrontOf(target));
		}
		@Override public boolean hasPvpShotReserve(PhantomCombatMode mode, int hits) { return !_closed.get() && PhantomNativeShotControl.hasOffensiveReserve(_player, mode.magic(), hits); }

		@Override public List<Integer> declaredWarEnemies(int limit)
		{
			if (limit < 1 || limit > 10 || _player.getClan() == null || _player.isAcademyMember() || _player.getWantsPeace() != 0) { return List.of(); }
			return World.getInstance().getVisibleObjectsInRange(_player, Player.class, MAXIMUM_ACQUISITION_DISTANCE).stream()
				.filter(target -> target.getClan() != null && target.getClanId() != _player.getClanId() && !target.isAcademyMember() && target.getWantsPeace() == 0 && _player.getClan().isAtWarWith(target.getClanId()) && target.getClan().isAtWarWith(_player.getClanId()))
				.filter(target -> { final var facts = pvpTargetSnapshot(target.getObjectId()); return facts != null && facts.autoAttackable() && facts.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE); })
				.map(Player::getObjectId).sorted().limit(limit).toList();
		}

		@Override
		public boolean supportsNormalAttack(PhantomCombatMode mode)
		{
			final Weapon weapon = _player.getActiveWeaponItem();
			return switch (mode)
			{
				case MELEE_PHYSICAL -> weapon == null || ((weapon.getItemType() != WeaponType.BOW) && (weapon.getItemType() != WeaponType.CROSSBOW));
				case RANGED_MAGIC -> false;
				case RANGED_PHYSICAL -> (weapon != null) && ((weapon.getItemType() == WeaponType.BOW) || (weapon.getItemType() == WeaponType.CROSSBOW));
			};
		}

		@Override
		public ActionOutcome maintainRangedSpacing(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode)
		{
			return maintainRangedSpacing(targetObjectId, selected, mode, null);
		}

		@Override
		public ActionOutcome maintainRaidSpacing(PhantomRaidCombatRequest request, SelectedSkill selected)
		{
			return maintainRangedSpacing(request.targetObjectId(), selected, request.mode(), request);
		}

		private ActionOutcome maintainRangedSpacing(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode, PhantomRaidCombatRequest raid)
		{
			final ActorSnapshot actor = actorSnapshot();
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if ((mode == PhantomCombatMode.MELEE_PHYSICAL) || actor.dead() || actor.alikeDead() || actor.casting() || actor.attacking() || !(object instanceof Creature target))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final boolean pvp = target instanceof Player;
			final PvpTargetSnapshot playerTarget = pvp ? pvpTargetSnapshot(targetObjectId) : null;
			if (pvp ? ((playerTarget == null) || !playerTarget.validFor(actor, MAXIMUM_ACQUISITION_DISTANCE))
				: !(target instanceof Monster monster && (raid == null ? validNpcTacticTarget(monster, actor) : raidTargetCurrent(raid, monster) && !nativeCastPending())))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if ((_ownedSpacing != null) && (_ownedSpacingTargetObjectId == targetObjectId) && ownsSpacingDestination())
			{
				if ((System.nanoTime() - _spacingStartedNanos) < 5_000_000_000L)
				{
					return ActionOutcome.ALREADY_OWNED;
				}
				_player.getAI().setIntention(Intention.IDLE);
			}
			_ownedSpacing = null;
			_ownedSpacingTargetObjectId = 0;
			if (actor.moving() || (_spacingAttempts >= 4) || (distance(_player, target) >= 200))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final Skill skill = selected == null ? null : _player.getKnownSkill(selected.skillId());
			if ((selected != null) && ((skill == null) || (skill.getLevel() != selected.skillLevel()) || !(pvp ? supportsPvpSkill(selected, mode) : supportsSkill(selected, mode))))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final int range = skill == null ? _player.getPhysicalAttackRange() : _player.getMagicalAttackRange(skill);
			if ((range < 350) || (skill == null && (mode == PhantomCombatMode.RANGED_PHYSICAL) && !supportsNormalAttack(mode)))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final Location destination = findRangedDestination(_player, target, pvp, 0, _ -> true);
			if (destination == null || (raid != null && (!raidTargetCurrent(raid, (Monster) target) || nativeCastPending())))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			publishCombatWalk(destination, targetObjectId, false);
			return ActionOutcome.ISSUED;
		}

		@Override public ActionOutcome maintainPvpPosition(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode)
		{
			if (mode != PhantomCombatMode.MELEE_PHYSICAL) { return maintainRangedSpacing(targetObjectId, selected, mode); }
			final Skill skill = selected == null ? null : _player.getKnownSkill(selected.skillId());
			final var object = World.getInstance().findObject(targetObjectId);
			final var facts = pvpTargetSnapshot(targetObjectId);
			if (skill == null || !PhantomPvpSkillSafety.requiresRear(skill) || !(object instanceof Player target) || facts == null || !facts.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE) || !_player.isInFrontOf(target) || _player.isMoving() || _player.isCastingNow() || _player.isAttackingNow() || _spacingAttempts >= 4) { return ActionOutcome.UNAVAILABLE; }
			final var geo = GeoEngine.getInstance();
			final double angle = Math.toRadians(org.l2jmobius.gameserver.util.LocationUtil.convertHeadingToDegree(target.getHeading()));
			final int radius = Math.max(40, target.getTemplate().getCollisionRadius() + _player.getTemplate().getCollisionRadius() + 15);
			final int x = target.getX() - (int) Math.round(radius * Math.cos(angle));
			final int y = target.getY() - (int) Math.round(radius * Math.sin(angle));
			if (!geo.hasGeo(x, y) || !geo.hasGeo(_player.getX(), _player.getY())) { return ActionOutcome.UNAVAILABLE; }
			final int z = geo.getHeight(x, y, target.getZ());
			if (Math.hypot((long) x - _player.getX(), (long) y - _player.getY()) > 500 || Math.abs((long) z - _player.getZ()) > 64 || ZoneManager.getInstance().getZone(x, y, z, PeaceZone.class) != null || ZoneManager.getInstance().getZone(x, y, z, NoPvPZone.class) != null || ZoneManager.getInstance().getZone(x, y, z, WaterZone.class) != null || !geo.canMoveToTarget(_player.getX(), _player.getY(), _player.getZ(), x, y, z, _player.getInstanceId())) { return ActionOutcome.UNAVAILABLE; }
			publishCombatWalk(new Location(x, y, z), targetObjectId, false);
			return ActionOutcome.ISSUED;
		}

		@Override
		public ActionOutcome retreatFrom(int targetObjectId)
		{
			return retreatFrom(targetObjectId, () -> false);
		}

		@Override
		public ActionOutcome retreatFrom(int targetObjectId, BooleanSupplier learnedReturnAuthority, TacticalWalk plannedWalk,
			BooleanSupplier directionCurrent)
		{
			if (_spacingAttempts > 0)
			{
			if (!executionValid() || _ownedSpacingTargetObjectId != targetObjectId || !_ownedSpacingTactical) { return ActionOutcome.REJECTED; }
			if (ownsSpacingDestination()) { return ActionOutcome.ISSUED; }
			return partyRetreatWalkSettled(_player, plannedWalk, System.nanoTime() + 2_000_000L)
				? ActionOutcome.ALREADY_OWNED : ActionOutcome.UNAVAILABLE;
			}
			if (plannedWalk.targetObjectId() != targetObjectId || !plannedWalk.retreat() || plannedWalk.pvp())
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final var outcome = useTacticalWalk(plannedWalk, directionCurrent, true);
			return outcome == ActionOutcome.REJECTED ? ActionOutcome.UNAVAILABLE : outcome;
		}

		@Override
		public ActionOutcome retreatFrom(int targetObjectId, java.util.function.BooleanSupplier learnedReturnAuthority)
		{
			if (_learnedReturn != null)
			{
				switch (_learnedReturn.status())
				{
					case ARRIVED: return ActionOutcome.ALREADY_OWNED;
					case PENDING: return ActionOutcome.ISSUED;
					case INTERRUPTED: _learnedReturn = null; break;
				}
			}
			final ActorSnapshot actor = actorSnapshot();
			if (actor.dead() || actor.alikeDead() || actor.casting())
			{
				return ActionOutcome.REJECTED;
			}
			final List<Monster> pursuers = new ArrayList<>();
			final List<Monster> nearby = World.getInstance().getVisibleObjectsInRange(_player, Monster.class, MAXIMUM_ACQUISITION_DISTANCE);
			for (Monster monster : nearby)
			{
				if (!monster.isDead() && !monster.isAlikeDead() && !monster.isRaid() && monster.getInstanceId() == actor.instanceId() && org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(monster, _player) && (monster.getHating(_player) > 0 || _player.getAttackByList().contains(monster)))
				{
					pursuers.add(monster);
				}
			}
			if (pursuers.isEmpty())
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (_ownedSpacingTargetObjectId == targetObjectId && ownsSpacingDestination())
			{
				if (System.nanoTime() - _spacingStartedNanos < 5_000_000_000L)
				{
					return ActionOutcome.ISSUED;
				}
				_player.getAI().setIntention(Intention.IDLE);
			}
			_ownedSpacing = null;
			_ownedSpacingTargetObjectId = 0;
			if (_player.hasAI() && _player.getAI().getIntention() == Intention.ATTACK && ownedCombatTarget(_player.getAI().getAttackTarget(), targetObjectId))
			{
				_player.abortAttack();
				_player.getAI().setIntention(Intention.IDLE);
			}
			if (_player.isMoving() || _player.isAttackingNow())
			{
				return ActionOutcome.REJECTED;
			}
			final GeoEngine geo = GeoEngine.getInstance();
			if (_spacingAttempts >= 6 || !geo.hasGeo(_player.getX(), _player.getY()))
			{
				return tryLearnedSoloReturn(learnedReturnAuthority);
			}
			final Set<Integer> engaged = pursuers.stream().map(Monster::getObjectId).collect(java.util.stream.Collectors.toSet());
			final Location destination = findRetreatDestination(_player, new WalkThreats(nearby, pursuers, engaged), 0, _ -> true);
			if (destination == null)
			{
				return tryLearnedSoloReturn(learnedReturnAuthority);
			}
			publishCombatWalk(destination, targetObjectId, false);
			return ActionOutcome.ISSUED;
		}

		private void publishCombatWalk(Location destination, int targetObjectId, boolean immediate)
		{
			_ownedSpacing = destination;
			_ownedSpacingTargetObjectId = targetObjectId;
			_ownedSpacingTactical = immediate;
			_spacingStartedNanos = System.nanoTime();
			_spacingAttempts++;
			final var ai = _player.getAI();
			if (immediate && ai instanceof org.l2jmobius.gameserver.ai.PlayerAI playerAi) { playerAi.moveImmediately(destination); }
			else { ai.setIntention(Intention.MOVE_TO, destination); }
		}

		@Override public ActionOutcome useTacticalWalk(TacticalWalk walk, BooleanSupplier current)
		{
			return useTacticalWalk(walk, current, false);
		}

		private ActionOutcome useTacticalWalk(TacticalWalk walk, BooleanSupplier current, boolean partyRetreat)
		{
			_tacticalWalkRetryAfter = System.nanoTime() + 700_000_000L;
			if (!executionValid() || !current.getAsBoolean() || !tacticalWalkActorReady(_player, partyRetreat) || nativeCastPending()
				|| _spacingAttempts >= (walk.retreat() ? 6 : 4) || !(World.getInstance().findObject(walk.targetObjectId()) instanceof Creature target)
				|| !tacticalWalkAnchored(_player, target, walk) || !tacticalWalkOpponent(_player, target, walk.pvp())) { return ActionOutcome.UNAVAILABLE; }
			final long deadline = System.nanoTime() + 2_000_000L;
			final var local = walkThreats(_player, deadline);
			final var point = walk.destination();
			final var location = new Location(point.x(), point.y(), point.z());
			final var geo = GeoEngine.getInstance();
			final double seconds = walkSeconds(_player, location);
			if (local == null || walk.origin().distanceTo(point) > 510 || seconds > Math.min(5, walk.seconds() * 1.25)
				|| !walk.pvp() && (!local.pursuers().contains(target) || !footPursuit(target))
				|| walk.retreat() && (walk.pvp() || local.pursuers().stream().anyMatch(monster -> !footPursuit(monster)))
				|| walkGap(_player, target, local, location, seconds, walk.pvp(), walk.retreat()) < 0.12
				|| !geo.hasGeo(_player.getX(), _player.getY()) || !geo.hasGeo(point.x(), point.y())
				|| !walkPath(_player, target, location, walk.pvp(), !walk.retreat()) || !safeCombatSegment(_player, location, local)
				|| deadlineReached(deadline) || !tacticalWalkAnchored(_player, target, walk)
				|| !executionValid() || !current.getAsBoolean() || !tacticalWalkActorReady(_player, partyRetreat)) { return ActionOutcome.UNAVAILABLE; }
			publishCombatWalk(location, walk.targetObjectId(), true);
			if (!ownsSpacingDestination()) { return ActionOutcome.REJECTED; }
			_tacticalWalkRetryAfter = System.nanoTime() + 3_000_000_000L;
			return ActionOutcome.ISSUED;
		}

		@Override public boolean ownsTacticalWalk()
		{
			return _ownedSpacingTactical && System.nanoTime() - _spacingStartedNanos < 6_000_000_000L && ownsSpacingDestination();
		}

		private ActionOutcome tryLearnedSoloReturn(java.util.function.BooleanSupplier authority)
		{
			if (_learnedReturnAttempted || _player.getParty() != null || !authority.getAsBoolean())
			{
				return ActionOutcome.UNAVAILABLE;
			}
			_learnedReturnAttempted = true;
			_learnedReturn = PhantomLearnedEscape.startSolo(_player, () -> executionValid() && _player.getParty() == null && authority.getAsBoolean());
			return _learnedReturn == null ? ActionOutcome.UNAVAILABLE : ActionOutcome.ISSUED;
		}

		@Override
		public ActionOutcome startPvpReturn(long remainingNanos, BooleanSupplier current)
		{
			if (_learnedReturnAttempted || !executionValid()) { return ActionOutcome.UNAVAILABLE; }
			_learnedReturnAttempted = true;
			_learnedReturn = PhantomLearnedEscape.startPvpReturn(_player, remainingNanos, () -> executionValid() && current.getAsBoolean());
			return _learnedReturn == null ? ActionOutcome.UNAVAILABLE : ActionOutcome.ISSUED;
		}

		@Override
		public PhantomLearnedEscape.Status pvpReturnStatus()
		{
			return _learnedReturn == null || !executionValid() ? PhantomLearnedEscape.Status.INTERRUPTED : _learnedReturn.pvpReturnStatus();
		}

		private boolean validNpcTacticTarget(Monster target, ActorSnapshot actor)
		{
			if (!target.isRaid())
			{
				return targetSnapshot(target).validFor(actor, MAXIMUM_ACQUISITION_DISTANCE);
			}
			// Session admission owns exact encounter authority. Tactics retain the same live NPC restrictions.
			final RaidTargetSnapshot raid = raidTargetSnapshot(target);
			return (raid != null) && raid.minionParentObjectId() == 0 && raid.canonicalRaidMonster() && raid.targetable() && raid.attackable() && !raid.invulnerable() && !raid.dead() && !raid.alikeDead() && !raid.peaceRestricted() && raid.surroundingRegion() && (raid.instanceId() == actor.instanceId()) && (raid.distance() <= MAXIMUM_ACQUISITION_DISTANCE);
		}

		private boolean ownsSpacingDestination()
		{
			return (_ownedSpacing != null) && _player.isMoving() && _player.hasAI() && (_player.getAI().getIntention() == Intention.MOVE_TO) && (_player.getXdestination() == _ownedSpacing.getX()) && (_player.getYdestination() == _ownedSpacing.getY()) && (_player.getZdestination() == _ownedSpacing.getZ());
		}

		@Override
		public List<ThreatObservation> observedAttackers(int limit)
		{
			final TreeMap<Integer, ThreatObservation> observations = new TreeMap<>();
			final ActorSnapshot actor = actorSnapshot();
			for (Creature creature : World.getInstance().getVisibleObjectsInRange(_player, Monster.class, MAXIMUM_ACQUISITION_DISTANCE))
			{
				if ((creature instanceof Monster monster) && org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(monster, _player) && (monster.getHating(_player) > 0 || _player.getAttackByList().contains(monster)))
				{
					final TargetSnapshot target = targetSnapshot(monster);
					if ((target != null) && target.validFor(actor, MAXIMUM_ACQUISITION_DISTANCE))
					{
						observations.put(monster.getObjectId(), new ThreatObservation(monster.getObjectId(), 1));
						if (observations.size() > limit)
						{
							observations.pollLastEntry();
						}
					}
				}
			}
			return List.copyOf(observations.values());
		}

		@Override
		public List<ThreatObservation> observedAttackers(int protectedObjectId, int limit)
		{
			if ((limit < 1) || (limit > 32))
			{
				return List.of();
			}
			final WorldObject object = World.getInstance().findObject(protectedObjectId);
			if (!(object instanceof Player protectedPlayer) || (_player.getParty() == null) || (_player.getParty() != protectedPlayer.getParty()))
			{
				return List.of();
			}
			final TreeMap<Integer, ThreatObservation> observations = new TreeMap<>();
			final ActorSnapshot actor = actorSnapshot();
			for (Creature creature : World.getInstance().getVisibleObjectsInRange(protectedPlayer, Monster.class, MAXIMUM_ACQUISITION_DISTANCE))
			{
				if ((creature instanceof Monster monster) && org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(monster, protectedPlayer) && (monster.getHating(protectedPlayer) > 0 || protectedPlayer.getAttackByList().contains(monster)))
				{
					final TargetSnapshot target = targetSnapshot(monster);
					if ((target != null) && target.validFor(actor, MAXIMUM_ACQUISITION_DISTANCE))
					{
						observations.put(monster.getObjectId(), new ThreatObservation(monster.getObjectId(), 1));
						if (observations.size() > limit)
						{
							observations.pollLastEntry();
						}
					}
				}
			}
			return List.copyOf(observations.values());
		}

		@Override
		public List<ThreatObservation> observedPlayerAttackers(int protectedObjectId, int limit)
		{
			if ((limit < 1) || (limit > 32))
			{
				return List.of();
			}
			final WorldObject object = World.getInstance().findObject(protectedObjectId);
			if (!(object instanceof Player protectedPlayer) || ((protectedPlayer != _player) && ((_player.getParty() == null) || (_player.getParty() != protectedPlayer.getParty()))))
			{
				return List.of();
			}
			final TreeMap<Integer, ThreatObservation> observations = new TreeMap<>();
			final ActorSnapshot actor = actorSnapshot();
			for (int attackerObjectId : protectedPlayer.recentPlayerAttackers(limit))
			{
				final Player attacker = World.getInstance().getPlayer(attackerObjectId);
				if (attacker == null)
				{
					continue;
				}
				final boolean currentAttack = org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(attacker, protectedPlayer);
				final PvpTargetSnapshot target = pvpTargetSnapshot(attacker.getObjectId());
				// A solo victim can use recent paid damage after the attacker changes selection.
				// Keep the stricter current-target witness for defense of another Party member.
				if ((currentAttack || protectedPlayer == _player && !_player.isInParty()) && (target != null) && target.validFor(actor, MAXIMUM_ACQUISITION_DISTANCE))
				{
					observations.put(attacker.getObjectId(), new ThreatObservation(attacker.getObjectId(), 1));
					if (observations.size() > limit)
					{
						observations.pollLastEntry();
					}
				}
			}
			return List.copyOf(observations.values());
		}

		@Override
		public List<LootCandidate> lootCandidates(int limit, int maximumDistance)
		{
			record NearbyLoot(LootCandidate candidate, double distance) { }
			final var candidates = new java.util.TreeSet<NearbyLoot>(Comparator.comparingDouble(NearbyLoot::distance).thenComparingInt(value -> value.candidate().worldObjectId()));
			final WorldRegion region = _player.getWorldRegion();
			if (region == null)
			{
				return List.of();
			}
			final int originX = _player.getX(), originY = _player.getY();
			for (WorldRegion surrounding : region.getSurroundingRegions())
			{
				for (WorldObject object : surrounding.getVisibleObjects())
				{
					if (!(object instanceof Item item) || !eligibleLoot(item, maximumDistance))
					{
						continue;
					}
					final var candidate = new LootCandidate(item.getObjectId(), item.getId(), item.getCount(), _player.getInventory().getInventoryItemCount(item.getId(), -1));
					candidates.add(new NearbyLoot(candidate, Math.hypot((long) item.getX() - originX, (long) item.getY() - originY)));
					if (candidates.size() > limit)
					{
						candidates.pollLast();
					}
				}
			}
			final var owner = _player.getNativeWorkOwner();
			final long sequence = owner == null || owner.evidence() == null ? -1 : owner.evidence().pickupSequence();
			final var ordered = candidates.stream().map(NearbyLoot::candidate).toList();
			for (var candidate : ordered) { _lootBaselines.putIfAbsent(candidate.worldObjectId(), sequence); }
			while (_lootBaselines.size() > 64) { final var oldest = _lootBaselines.keySet().iterator(); oldest.next(); oldest.remove(); }
			return ordered;
		}

		@Override
		public LootObservation observeLoot(LootCandidate candidate)
		{
			final var owner = _player.getNativeWorkOwner();
			final var sensor = owner != null && owner.isCurrent() && owner.player() == _player && owner.nativeObservationHealthy() ? owner.evidence() : null;
			final var receipt = sensor == null ? null : sensor.pickupReceipt(candidate.worldObjectId());
			final Long baseline = _lootBaselines.get(candidate.worldObjectId());
			if (receipt != null && baseline != null && receipt.sequence() > baseline && receipt.itemId() == candidate.itemId() && receipt.count() == candidate.groundCount())
			{
				if (receipt.nativeConsumed()) { return LootObservation.CONSUMED_NATIVE; }
				return receipt.actorCount() == receipt.count() ? LootObservation.ACQUIRED_BY_ACTOR : LootObservation.ACQUIRED_BY_PARTY;
			}
			final WorldObject object = World.getInstance().findObject(candidate.worldObjectId());
			if (object instanceof Item item)
			{
				if (item.isSpawned() && (item.getItemLocation() == ItemLocation.VOID))
				{
					return eligibleLoot(item, maximumLootDistance()) ? LootObservation.PENDING : LootObservation.INELIGIBLE;
				}
			}
			return LootObservation.LOST_WITHOUT_ACQUISITION;
		}

		@Override
		public List<CpPotionSnapshot> cpPotions()
		{
			final List<CpPotionSnapshot> result = new ArrayList<>(2);
			for (int itemId : new int[]
			{
				5591,
				5592
			})
			{
				final Item item = _player.getInventory().getItemByItemId(itemId);
				if ((item == null) || (item.getCount() <= 0) || (item.getEtcItem() == null) || !"ItemSkills".equals(item.getEtcItem().getHandlerName()))
				{
					continue;
				}
				final SkillHolder[] skills = item.getEtcItem().getSkills();
				final int expectedLevel = itemId == 5591 ? 1 : 2;
				if ((skills == null) || (skills.length != 1) || (skills[0].getSkillId() != 2166) || (skills[0].getSkillLevel() != expectedLevel))
				{
					continue;
				}
				final Skill skill = skills[0].getSkill();
				final long itemReuse = Math.max(0, Math.max(_player.getItemRemainingReuseTime(item.getObjectId()), _player.getReuseDelayOnGroup(item.getSharedReuseGroup())));
				final long skillReuse = skill == null ? 0 : Math.max(0, _player.getSkillRemainingReuseTime(skill.getReuseHashCode()));
				result.add(new CpPotionSnapshot(item.getObjectId(), itemId, item.getCount(), 2166, expectedLevel, itemReuse, skillReuse));
			}
			return List.copyOf(result);
		}

		@Override
		public CpPotionUse useCpPotion(int itemObjectId, int itemId)
		{
			final Item item = _player.getInventory().getItemByObjectId(itemObjectId);
			final long countBefore = _player.getInventory().getInventoryItemCount(itemId, -1);
			final double cpBefore = _player.getCurrentCp();
			if ((item == null) || (item.getId() != itemId) || ((itemId != 5591) && (itemId != 5592)) || (item.getOwnerId() != _player.getObjectId()) || (item.getItemLocation() != ItemLocation.INVENTORY) || (item.getEtcItem() == null) || !"ItemSkills".equals(item.getEtcItem().getHandlerName()) || !_player.getInventory().canManipulateWithItemId(itemId) || !item.getTemplate().checkCondition(_player, _player, true))
			{
				return new CpPotionUse(CpPotionOutcome.REJECTED, itemId, countBefore, countBefore, cpBefore, cpBefore, 0);
			}
			final SkillHolder[] skills = item.getEtcItem().getSkills();
			final int expectedLevel = itemId == 5591 ? 1 : 2;
			if ((skills == null) || (skills.length != 1) || (skills[0].getSkillId() != 2166) || (skills[0].getSkillLevel() != expectedLevel))
			{
				return new CpPotionUse(CpPotionOutcome.REJECTED, itemId, countBefore, countBefore, cpBefore, cpBefore, 0);
			}
			final Skill skill = skills[0].getSkill();
			final long beforeReuse = Math.max(0, Math.max(Math.max(_player.getItemRemainingReuseTime(itemObjectId), _player.getReuseDelayOnGroup(item.getSharedReuseGroup())), skill == null ? 0 : _player.getSkillRemainingReuseTime(skill.getReuseHashCode())));
			if (beforeReuse > 0)
			{
				return new CpPotionUse(CpPotionOutcome.REUSE, itemId, countBefore, countBefore, cpBefore, cpBefore, beforeReuse);
			}
			final IItemHandler handler = ItemHandler.getInstance().getHandler(item.getEtcItem());
			if ((handler == null) || !"ItemSkills".equals(handler.getClass().getSimpleName()))
			{
				return new CpPotionUse(CpPotionOutcome.UNAVAILABLE, itemId, countBefore, countBefore, cpBefore, cpBefore, 0);
			}
			final boolean used = handler.onItemUse(_player, item, false);
			if (used && (item.getReuseDelay() > 0))
			{
				_player.addTimeStampItem(item, item.getReuseDelay());
			}
			final long countAfter = _player.getInventory().getInventoryItemCount(itemId, -1);
			final double cpAfter = _player.getCurrentCp();
			final long observedReuse = Math.max(0, Math.max(Math.max(_player.getItemRemainingReuseTime(itemObjectId), _player.getReuseDelayOnGroup(item.getSharedReuseGroup())), skill == null ? 0 : _player.getSkillRemainingReuseTime(skill.getReuseHashCode())));
			final CpPotionOutcome outcome = used && (countAfter < countBefore) && ((cpAfter > cpBefore) || (observedReuse > 0)) ? CpPotionOutcome.OBSERVED_SUCCESS : CpPotionOutcome.REJECTED;
			return new CpPotionUse(outcome, itemId, countBefore, countAfter, cpBefore, cpAfter, observedReuse);
		}

		@Override public boolean useHealingPotion() { return useOwnedHealingPotion(_player); }

		@Override
		public ShotOutcome activateShot(PhantomCombatMode mode)
		{
			return _closed.get() ? ShotOutcome.UNAVAILABLE : _shots.activate(mode.magic());
		}

		@Override
		public ActionOutcome attack(int targetObjectId)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster target))
			{
				return ActionOutcome.REJECTED;
			}
			final TargetSnapshot snapshot = targetSnapshot(target);
			if (!snapshot.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE))
			{
				return ActionOutcome.REJECTED;
			}
			if (!selectNormalCombatTarget(target)) { return ActionOutcome.REJECTED; }
			if (coordinateServitor(target, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() == target))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (_player.getNativeWorkOwner() != null && _player.getNativeWorkOwner().requiresOffensiveShots() && activateShot(PhantomCombatMode.MELEE_PHYSICAL) == ShotOutcome.FAILED) { return ActionOutcome.UNAVAILABLE; }
			_player.getAI().setIntention(Intention.ATTACK, target);
			return ActionOutcome.ISSUED;
		}

		@Override
		public List<LearningPolicy.Candidate> learningCandidates(PhantomCombatRequest request, ActorSnapshot actor, TargetSnapshot observed, List<SelectedSkill> skills)
		{
			if (skills.size() > 4 || !executionValid() || actor.objectId() != _player.getObjectId()
				|| PlayerNativeWork.observationEvidence(_player) == null || _player.isAllSkillsDisabled() || _player.isMounted()
				|| _player.inObserverMode() || _player.isInOlympiadMode() || _player.isInAirShip()
				|| !(World.getInstance().findObject(request.targetObjectId()) instanceof Monster target)
				|| !targetSnapshot(target).validFor(actor, MAXIMUM_ACQUISITION_DISTANCE))
			{
				return List.of();
			}
			final var party = _player.getParty();
			final boolean grouped = request.learningScope() == PhantomCombatRequest.LearningScope.PARTY;
			if (grouped != (party != null))
			{
				return List.of();
			}
			final double distance = observed.distance();
			final GeoEngine geo = GeoEngine.getInstance();
			if (!geo.hasGeo(_player.getX(), _player.getY()) || !geo.hasGeo(target.getX(), target.getY()) || !geo.canSeeTarget(_player, target))
			{
				return List.of();
			}
			final double pDef = target.getPDef(_player);
			final double mDef = target.getMDef(_player, null);
			final LearningFeatures common = new LearningFeatures()
				.set(0, _player.getLevel() / 100.0).set(1, actor.currentHp() / actor.maximumHp()).set(2, actor.currentMp() / actor.maximumMp())
				.category(3, 6, actor.classId()).set(9, actor.currentCp() / actor.maximumCp())
				.set(10, _player.getPAtk(target) / 5000).set(11, _player.getMAtk(target, null) / 5000)
				.set(16, PhantomNativeShotControl.hasOffensiveReserve(_player, request.mode().magic(), 1) ? 1 : 0)
				.set(17, _player.getPDef(target) / 3000).set(18, _player.getMDef(target, null) / 3000)
				.set(19, _player.getBuffCount() / 40.0).set(20, _player.getEffectList().getDebuffs().size() / 16.0)
				.set(21, _player.isMovementDisabled() ? 1 : 0).set(22, actor.moving() ? 1 : 0)
				.set(23, actor.casting() ? 1 : 0).set(24, actor.attacking() ? 1 : 0).set(25, _player.isMageClass() ? 1 : 0)
				.set(26, distance / 2000).set(27, ((long) target.getZ() - _player.getZ()) / 512.0).set(28, grouped ? 1 : 0)
				.set(40, observed.currentHp() / observed.maximumHp()).set(41, (target.getLevel() - _player.getLevel()) / 40.0)
				.set(42, (mDef - pDef) / Math.max(1, pDef + mDef)).category(43, 4, observed.npcId())
				.set(47, target.getTarget() == _player ? 1 : 0).set(48, pDef / 3000).set(49, mDef / 3000).set(50, 1);
			final var weapon = _player.getActiveWeaponItem();
			if (weapon != null && weapon.useWeaponSkillsOnly())
			{
				return List.of();
			}
			final var equipped = _player.getActiveWeaponInstance();
			if (weapon != null && equipped != null)
			{
				common.category(12, 1, weapon.getItemType().name().hashCode()).set(14, weapon.getCrystalType().getLevel() / 8.0).set(15, equipped.getEnchantLevel() / 20.0);
			}
			final var armor = _player.getChestArmorInstance();
			if (armor != null)
			{
				common.category(13, 1, armor.getItemType().toString().hashCode());
			}
			if (grouped && !observeLearningParty(common, party.getMembers(), request.partyRoles(), target))
			{
				return List.of();
			}
			final var nativeOwner = _player.getNativeWorkOwner();
			final var targetSpawn = target.getNativeEvidenceTarget();
			final List<LearningPolicy.Candidate> candidates = new ArrayList<>(skills.size());
			for (SelectedSkill selected : skills)
			{
				final Skill skill = _player.getKnownSkill(selected.skillId());
				if (skill == null || !supportsSkill(selected, request.mode()) || !skill.isDamage() || skill.getAffectRange() > 0 || skill.isChanneling()
					|| skill.isSimultaneousCast() || skill.getFlyType() != null || skill.hasCastPreconditions() || !nativeOffensiveResourcesReady(_player, target, skill)
					|| (!skill.isStatic() && (skill.isMagic() ? _player.isMuted() : _player.isPhysicalMuted()))
					|| distance > Math.max(40, _player.getMagicalAttackRange(skill)))
				{
					continue;
				}
				if (skill.getItemConsumeId() > 0)
				{
					final Item item = _player.getInventory().getItemByItemId(skill.getItemConsumeId());
					if (item == null || item.getCount() < skill.getItemConsumeCount()) { continue; }
				}
				final double cost = _player.getStat().getMpConsume(skill) + _player.getStat().getMpInitialConsume(skill);
				final float[] vector = common.fork().set(52, 1).category(53, 1, skill.getId()).set(54, skill.getLevel() / 100.0)
					.set(55, skill.getMagicLevel() / 100.0).set(56, skill.isMagic() ? 1 : 0)
					.set(57, cost / 500).set(58, skill.getHitTime() / 10000.0).set(59, skill.getReuseDelay() / 60000.0)
					.set(60, skill.getCastRange() / 2000.0).category(61, 1, skill.getTargetType().name().hashCode())
					.set(62, skill.getPower() / 5000).category(63, 1, skill.getElement()).copy();
				candidates.add(new LearningPolicy.Candidate(selected, vector, cost, skill.getHitTime(), skill.getItemConsumeCount(),
					() -> executionValid() && _player.getNativeWorkOwner() == nativeOwner && _player.getParty() == party
						&& _player.getKnownSkill(selected.skillId()) == skill && World.getInstance().findObject(target.getObjectId()) == target
						&& targetSpawn.equals(target.getNativeEvidenceTarget())));
			}
			return candidates;
		}

		private boolean observeLearningParty(LearningFeatures common, List<Player> members, PhantomCombatRequest.PartyRoles roles, Monster target)
		{
			if (roles == null || members.size() < 2 || members.size() > 9 || roles.members().size() != members.size())
			{
				return false;
			}
			int min = 100;
			int max = 0;
			int levels = 0;
			double hp = 0;
			double mp = 0;
			int low = 0;
			int focus = 0;
			for (Player member : members)
			{
				if (member.getParty() != _player.getParty() || !roles.members().contains(member.getObjectId()) || PlayerNativeWork.observationEvidence(member) == null)
				{
					return false;
				}
				final int level = member.getLevel();
				min = Math.min(min, level);
				max = Math.max(max, level);
				levels += level;
				final double fraction = member.getCurrentHp() / Math.max(1, member.getMaxHp());
				hp += fraction;
				mp += member.getCurrentMp() / Math.max(1, member.getMaxMp());
				if (fraction < .35) { low++; }
				if (member.getTarget() == target) { focus++; }
			}
			final int count = members.size();
			common.set(29, count / 9.0).set(30, roles.tanks() / 9.0).set(31, roles.healers() / 9.0).set(32, roles.damage() / 9.0)
				.set(33, min / 100.0).set(34, max / 100.0).set(35, levels / (100.0 * count)).set(36, hp / count).set(37, mp / count)
				.set(38, low / 9.0).set(39, focus / (double) count);
			return true;
		}

		@Override
		public ActionOutcome cast(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode)
		{
			return castLearning(targetObjectId, selected, mode, null);
		}

		@Override
		public ActionOutcome castLearning(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode, LearningPolicy.Attempt attempt)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster target))
			{
				return ActionOutcome.REJECTED;
			}
			final TargetSnapshot snapshot = targetSnapshot(target);
			if (!snapshot.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE) || !supportsSkill(selected, mode))
			{
				return ActionOutcome.REJECTED;
			}
			if (!selectNormalCombatTarget(target)) { return ActionOutcome.REJECTED; }
			if (coordinateServitor(target, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final Skill skill = _player.getKnownSkill(selected.skillId());
			if (!executionValid() || World.getInstance().findObject(targetObjectId) != target || skill == null
				|| skill.getLevel() != selected.skillLevel() || !nativePveSkillReady(_player, target, skill))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (current != null) && (current.getSkillId() == selected.skillId()) && (current.getSkillLevel() == selected.skillLevel()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (_player.getNativeWorkOwner() != null && _player.getNativeWorkOwner().requiresOffensiveShots() && _shots.activate(skill.isMagic()) == ShotOutcome.FAILED) { return ActionOutcome.UNAVAILABLE; }
			if (attempt == null)
			{
				_player.getAI().setIntention(Intention.CAST, skill, target);
			}
			else
			{
				LearningCastEvidence.dispatch(attempt, _player, target, skill, this::executionValid, () -> _player.getAI().setIntention(Intention.CAST, skill, target));
			}
			return ActionOutcome.ISSUED;
		}

		/** A transferred combat lease has no caller context; keep actual selection inside its native lifetime. */
		private boolean selectNormalCombatTarget(Monster target)
		{
			final var owner = _player.getNativeWorkOwner();
			if (_closed.get() || owner == null || owner.player() != _player || !owner.isCurrent()) { return false; }
			final boolean[] selected = {false};
			PlayerNativeWork.run(_player, "combat-target-selection", () ->
			{
				if (_closed.get() || _player.getNativeWorkOwner() != owner || !owner.isCurrent() || World.getInstance().getPlayer(_player.getObjectId()) != _player || !target.isSpawned() || target.isAlikeDead()) { return; }
				if (_player.getParty() != null && _player.getParty().getMembers().stream().allMatch(Player::isNativeWorkManaged) && !safePartyApproach(_player, target)) { return; }
				_player.setTarget(target);
				selected[0] = _player.getTarget() == target;
			});
			return selected[0];
		}

		@Override
		public ActionOutcome attackRaid(int targetObjectId, PhantomRaidCombatRequest request)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster target) || !raidTargetCurrent(request, target))
			{
				return ActionOutcome.REJECTED;
			}
			if (target.isSleeping() || nativeCastPending() || !supportsNormalAttack(request.mode()))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			_player.setTarget(target);
			if (coordinateServitor(target, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() == target))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (!raidTargetCurrent(request, target) || nativeCastPending() || target.isSleeping()) { return ActionOutcome.REJECTED; }
			_player.getAI().setIntention(Intention.ATTACK, target);
			return ActionOutcome.ISSUED;
		}

		@Override
		public ActionOutcome castRaid(int targetObjectId, SelectedSkill selected, PhantomRaidCombatRequest request)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (selected == null || !(object instanceof Monster target) || !raidTargetCurrent(request, target))
			{
				return ActionOutcome.REJECTED;
			}
			final Skill skill = _player.getKnownSkill(selected.skillId());
			if (!raidSkillReady(request, target, selected, skill)) { return ActionOutcome.UNAVAILABLE; }
			_player.setTarget(target);
			if (coordinateServitor(target, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (current != null) && (current.getSkillId() == selected.skillId()) && (current.getSkillLevel() == selected.skillLevel()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (!raidTargetCurrent(request, target) || !raidSkillReady(request, target, selected, skill)) { return ActionOutcome.REJECTED; }
			_player.getAI().setIntention(Intention.CAST, skill, target);
			return ActionOutcome.ISSUED;
		}

		private boolean raidTargetCurrent(PhantomRaidCombatRequest request, Monster target)
		{
			if (request == null || request.profileId() != _profileId || !executionValid() || request.planOwnershipToken().isCancelled()
				|| request.targetObjectId() != target.getObjectId() || World.getInstance().findObject(target.getObjectId()) != target
				|| !target.getNativeEvidenceTarget().equals(_raidTargetIdentity) || _player.isTeleporting()
				|| !NpcConfig.RAID_DISABLE_CURSE && _player.getLevel() > target.getLevel() + 8) { return false; }
			if (request.deathAuthority() != null && request.deathAuthority().get() != PhantomRaidCombatRequest.DeathStatus.PENDING) { return false; }
			final var snapshot = raidTargetSnapshot(target);
			return snapshot != null && _player.getLevel() <= snapshot.maximumActorLevel(request)
				&& snapshot.validFor(actorSnapshot(), request, MAXIMUM_ACQUISITION_DISTANCE);
		}

		@Override
		public void observeRaidAction()
		{
			final var memory = PhantomCombatExperience.active();
			final var owner = _player.getNativeWorkOwner();
			if (memory == null || owner == null || !owner.isCurrent() || owner.player() != _player
				|| !owner.nativeObservationHealthy() || owner.evidence() == null) { return; }
			final var receipt = owner.evidence().lastDamage();
			if (receipt != null && receipt.target().equals(_raidTargetIdentity))
			{
				memory.observe(receipt, System.nanoTime(), System.currentTimeMillis());
			}
		}

		@Override
		public ShotOutcome activateRaidShot(PhantomRaidCombatRequest request)
		{
			return World.getInstance().findObject(request.targetObjectId()) instanceof Monster target
				&& raidTargetCurrent(request, target) && !target.isSleeping() && !nativeCastPending()
				? activateShot(request.mode()) : ShotOutcome.UNAVAILABLE;
		}

		@Override
		public boolean raidSkillReady(PhantomRaidCombatRequest request, SelectedSkill selected)
		{
			return World.getInstance().findObject(request.targetObjectId()) instanceof Monster target && raidTargetCurrent(request, target)
				&& raidSkillReady(request, target, selected, _player.getKnownSkill(selected.skillId()));
		}

		private boolean raidSkillReady(PhantomRaidCombatRequest request, Monster target, SelectedSkill selected, Skill skill)
		{
			return skill != null && skill.getLevel() == selected.skillLevel() && raidOffensiveSkill(skill, request.mode())
				&& !nativeCastPending() && !target.isSleeping() && nativePveSkillReady(_player, target, skill);
		}

		private boolean raidOffensiveSkill(Skill skill, PhantomCombatMode mode)
		{
			return supportsPveSkill(_player, skill, mode) && skill.getAffectRange() == 0 && !skill.isAOE()
				&& !skill.isChanneling() && !skill.isSimultaneousCast() && !skill.hasEffectType(EffectType.AGGRESSION);
		}

		@Override
		public ActionOutcome attackPvp(int targetObjectId, String authorityHash)
		{
			return attackPvp(targetObjectId, targetObjectId, authorityHash);
		}

		@Override
		public ActionOutcome attackPvp(int ownerObjectId, int tacticalTargetObjectId, String authorityHash)
		{
			return attackPvp(ownerObjectId, tacticalTargetObjectId, true, authorityHash);
		}

		@Override
		public ActionOutcome attackPvp(int ownerObjectId, int tacticalTargetObjectId, boolean forceUse, String authorityHash)
		{
			if ((authorityHash == null) || !authorityHash.matches("[0-9A-F]{64}"))
			{
				return ActionOutcome.REJECTED;
			}
			final WorldObject object = World.getInstance().findObject(ownerObjectId);
			if (!(object instanceof Player owner))
			{
				return ActionOutcome.REJECTED;
			}
			final PvpTargetSnapshot snapshot = pvpTargetSnapshot(ownerObjectId);
			if ((snapshot == null) || !snapshot.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE))
			{
				return ActionOutcome.REJECTED;
			}
			final Creature target = pvpActionTarget(owner, tacticalTargetObjectId, snapshot);
			if (target == null || target.isInvul() || (!forceUse && !target.isAutoAttackable(_player)))
			{
				return ActionOutcome.REJECTED;
			}
			_player.setTarget(target);
			if (coordinateServitor(target, forceUse))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() == target))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			target.onForcedAttack(_player);
			return _player.hasAI() && (_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() == target) ? ActionOutcome.ISSUED : ActionOutcome.REJECTED;
		}

		@Override
		public ActionOutcome castPvp(int targetObjectId, SelectedSkill selected, PhantomCombatMode mode, boolean forceUse, String authorityHash)
		{
			return castPvp(targetObjectId, targetObjectId, selected, mode, forceUse, authorityHash);
		}

		@Override
		public ActionOutcome castPvp(int ownerObjectId, int tacticalTargetObjectId, SelectedSkill selected, PhantomCombatMode mode, boolean forceUse, String authorityHash)
		{
			return castPvp(ownerObjectId, tacticalTargetObjectId, selected, mode, forceUse, authorityHash, null);
		}

		@Override
		public LearningPolicy.Attempt preparePvpLearning(LearningPolicy learning, PhantomPvpCombatRequest request, int tacticalTargetObjectId,
			List<SelectedSkill> ready, long generation, StockPvpSelection archived)
		{
			if (!learning.ownedPvpEpisodes() || request.profileId() != _profileId || request.source().proactive() || request.forceUse()
				|| tacticalTargetObjectId != request.targetObjectId() || ready.size() < 2 || !(World.getInstance().findObject(tacticalTargetObjectId) instanceof Player target))
			{ return null; }
			final var owner = _player.getNativeWorkOwner();
			final var opponent = target.getNativeWorkOwner();
			if (owner == null || opponent == null || owner.player() != _player || opponent.player() != target || !_player.isNativeWorkManaged() || !target.isNativeWorkManaged())
			{ return null; }
			final java.util.function.BooleanSupplier current = () -> executionValid() && !request.planOwnershipToken().isCancelled()
				&& _player.getNativeWorkOwner() == owner && owner.isCurrent() && PlayerNativeWork.observationEvidence(_player) != null
				&& target.getNativeWorkOwner() == opponent && opponent.isCurrent() && PlayerNativeWork.observationEvidence(target) != null
				&& World.getInstance().findObject(target.getObjectId()) == target && _player.getInstanceId() == target.getInstanceId()
				&& (_player.getParty() == null || _player.getParty() != target.getParty());
			if (!current.getAsBoolean()) { return null; }
			final var candidates = new ArrayList<Skill>(learning.maximumCandidates());
			for (SelectedSkill reference : ready)
			{
				final var skill = _player.getKnownSkill(reference.skillId());
				if (skill == null || skill.getLevel() != reference.skillLevel() || !exactPvpLearningSkill(skill, target))
				{
					if (candidates.isEmpty()) { return null; }
					continue;
				}
				candidates.add(skill);
				if (candidates.size() == learning.maximumCandidates()) { break; }
			}
			final org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken cancellation = () -> !current.getAsBoolean();
			final var descriptor = new PhantomCombatRequest(_profileId, target.getObjectId(), request.mode(), true, false, request.timeoutMillis(),
				cancellation, PhantomCombatRequest.LearningScope.PVP, null, cancellation);
			return learning.chooseOwnedPvp(descriptor, generation, _player, target, candidates, current, archived);
		}

		private boolean exactPvpLearningSkill(Skill skill, Player target)
		{
			final int castRange = _player.getMagicalAttackRange(skill);
			final int collisionRange = castRange + _player.getTemplate().getCollisionRadius() + target.getTemplate().getCollisionRadius();
			return skill.isDamage() && skill.getAffectRange() == 0 && !skill.isChanneling() && !skill.isSimultaneousCast() && skill.getFlyType() == null
				&& skill.getHpConsume() == 0 && skill.getItemConsumeCount() == 0 && skill.getChargeConsumeCount() == 0 && skill.getMaxSoulConsumeCount() == 0
				&& _player.getInstanceId() == target.getInstanceId() && castRange >= 0 && _player.isInsideRadius2D(target, collisionRange)
				&& _player.getStat().getMpInitialConsume(skill) + _player.getStat().getMpConsume(skill) > 0
				&& nativePvpSkillReady(_player, target, skill) && _player.checkDoCastConditions(skill);
		}

		@Override
		public ActionOutcome castPvp(int ownerObjectId, int tacticalTargetObjectId, SelectedSkill selected, PhantomCombatMode mode, boolean forceUse, String authorityHash,
			LearningPolicy.Attempt learned)
		{
			if ((authorityHash == null) || !authorityHash.matches("[0-9A-F]{64}") || (selected == null))
			{
				return ActionOutcome.REJECTED;
			}
			final WorldObject object = World.getInstance().findObject(ownerObjectId);
			if (!(object instanceof Player owner))
			{
				return ActionOutcome.REJECTED;
			}
			final PvpTargetSnapshot snapshot = pvpTargetSnapshot(ownerObjectId);
			if ((snapshot == null) || !snapshot.validFor(actorSnapshot(), MAXIMUM_ACQUISITION_DISTANCE) || !supportsPvpSkill(selected, mode))
			{
				return ActionOutcome.REJECTED;
			}
			final Creature target = pvpActionTarget(owner, tacticalTargetObjectId, snapshot);
			if (target == null || target.isInvul())
			{
				return ActionOutcome.REJECTED;
			}
			_player.setTarget(target);
			if (coordinateServitor(target, forceUse))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final Skill skill = _player.getKnownSkill(selected.skillId());
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (current != null) && (current.getSkillId() == selected.skillId()) && (current.getSkillLevel() == selected.skillLevel()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (_player.isSkillDisabled(skill) || !_player.checkDoCastConditions(skill))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (target.isInvulAgainst(skill.getId(), skill.getLevel()) || !skill.checkCondition(_player, target, false)
				|| (skill.getMaxSoulConsumeCount() > 0 && _player.getChargedSouls() < skill.getMaxSoulConsumeCount())
				|| (PhantomPvpSkillSafety.requiresRear(skill) && _player.isInFrontOf(target))
				|| PlayerNativeEvidence.observedOwnSleep(_player, target, skill))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final boolean accepted;
			if (learned == null) { accepted = _player.useMagic(skill, forceUse, false); }
			else
			{
				if (forceUse || target != owner || learned.request().profileId() != _profileId || learned.request().targetObjectId() != ownerObjectId
					|| learned.request().mode() != mode || !selected.equals(learned.candidate().skill()) || !learned.candidate().exact().getAsBoolean()
					|| !exactPvpLearningSkill(skill, owner)) { return ActionOutcome.REJECTED; }
				accepted = LearningCastEvidence.dispatchPvp(learned, _player, owner, skill, learned.candidate().exact(), () -> _player.useMagic(skill, false, false));
			}
			if (!accepted) { return ActionOutcome.UNAVAILABLE; }
			final SkillUseHolder observed = _player.getCurrentSkill();
			final boolean owned = _player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (observed != null) && (observed.getSkillId() == selected.skillId()) && (observed.getSkillLevel() == selected.skillLevel());
			return owned ? ActionOutcome.ISSUED : ActionOutcome.REJECTED;
		}

		@Override
		public ActionOutcome attackSiege(int targetObjectId, PhantomSiegeCombatRequest request)
		{
			final SiegeTargetSnapshot snapshot = siegeTargetSnapshot(targetObjectId, request);
			final WorldObject target = World.getInstance().findObject(targetObjectId);
			if ((snapshot == null) || (target == null) || !snapshot.validFor(actorSnapshot(), request, MAXIMUM_ACQUISITION_DISTANCE))
			{
				return ActionOutcome.REJECTED;
			}
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() == target))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			_player.setTarget(target);
			if (target instanceof Player playerTarget)
			{
				playerTarget.onForcedAttack(_player);
			}
			else
			{
				_player.getAI().setIntention(Intention.ATTACK, target);
			}
			return _player.hasAI() && (_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() == target) ? ActionOutcome.ISSUED : ActionOutcome.REJECTED;
		}

		@Override
		public ActionOutcome castSiege(int targetObjectId, SelectedSkill selected, PhantomSiegeCombatRequest request)
		{
			if ((selected == null) || (request == null) || (request.targetKind() != TargetKind.PLAYER))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final SiegeTargetSnapshot snapshot = siegeTargetSnapshot(targetObjectId, request);
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Player target) || (snapshot == null) || !snapshot.validFor(actorSnapshot(), request, MAXIMUM_ACQUISITION_DISTANCE) || !supportsPvpSkill(selected, request.mode()))
			{
				return ActionOutcome.REJECTED;
			}
			final Skill skill = _player.getKnownSkill(selected.skillId());
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (current != null) && (current.getSkillId() == selected.skillId()) && (current.getSkillLevel() == selected.skillLevel()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (_player.isSkillDisabled(skill) || !_player.checkDoCastConditions(skill))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			_player.setTarget(target);
			if (!_player.useMagic(skill, true, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final SkillUseHolder observed = _player.getCurrentSkill();
			return _player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (observed != null) && (observed.getSkillId() == selected.skillId()) && (observed.getSkillLevel() == selected.skillLevel()) ? ActionOutcome.ISSUED : ActionOutcome.REJECTED;
		}

		@Override
		public ActionOutcome castAcquisition(int targetObjectId, SelectedSkill selected, AcquisitionSkillKind kind)
		{
			final WorldObject object = World.getInstance().findObject(targetObjectId);
			if (!(object instanceof Monster target) || (selected == null) || (kind == null))
			{
				return ActionOutcome.REJECTED;
			}
			final AcquisitionTargetSnapshot snapshot = acquisitionSnapshot(target);
			final ActorSnapshot actor = actorSnapshot();
			final boolean valid = (snapshot != null) && (kind == AcquisitionSkillKind.SPOIL ? snapshot.liveValidFor(actor, target.getId(), MAXIMUM_ACQUISITION_DISTANCE) && (!snapshot.spoiled() || (snapshot.spoilerObjectId() == actor.objectId())) : snapshot.sweepValidFor(actor, target.getId(), MAXIMUM_ACQUISITION_DISTANCE));
			final Skill skill = _player.getKnownSkill(selected.skillId());
			final String capabilityKey = kind == AcquisitionSkillKind.SPOIL ? "profession.spoil" : "profession.sweep";
			if (!valid || !supportsAcquisitionSkill(selected, capabilityKey) || (skill == null) || (skill.getLevel() < selected.skillLevel()) || skill.isPassive() || skill.isToggle())
			{
				return ActionOutcome.REJECTED;
			}
			if ((kind == AcquisitionSkillKind.SPOIL) && snapshot.spoiled() && (snapshot.spoilerObjectId() == actor.objectId()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			_player.setTarget(target);
			if (_player.isSkillDisabled(skill) || !_player.checkDoCastConditions(skill) || !skill.checkCondition(_player, target, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (current != null) && (current.getSkillId() == selected.skillId()) && (current.getSkillLevel() == selected.skillLevel()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			_player.getAI().setIntention(Intention.CAST, skill, target);
			return ActionOutcome.ISSUED;
		}

		private boolean supportsAcquisitionSkill(SelectedSkill selected, String capabilityKey)
		{
			final PhantomProgressionCatalog catalog = _progressionCatalog.get();
			return (catalog != null) && (knownSkillLevel(selected.skillId()) == selected.skillLevel()) && catalog.capabilities(_player.getActiveClass()).stream().filter(rule -> capabilityKey.equals(rule.capabilityKey()) && (rule.actionSkill().skillId() == selected.skillId()) && (selected.skillLevel() >= rule.actionSkill().skillLevel()) && rule.requiredItems().isEmpty() && rule.requiredEquipmentFamilies().isEmpty()).anyMatch(rule -> rule.evidenceSkills().stream().allMatch(evidence -> knownSkillLevel(evidence.skillId()) >= evidence.skillLevel()));
		}

		@Override
		public ActionOutcome castSupport(PhantomPartySupportAction action)
		{
			return castSupport(action, () -> false);
		}

		@Override
		public ActionOutcome castSupport(PhantomPartySupportAction action, java.util.function.BooleanSupplier authority)
		{
			return castSupport(action, authority, false);
		}

		@Override
		public ActionOutcome castPartyDefenseSupport(PhantomPartySupportAction action, java.util.function.BooleanSupplier authority)
		{
			if (action == null || !Set.of("combat.heal", "combat.recharge", "combat.cleanse").contains(action.capabilityKey()))
			{
				return ActionOutcome.REJECTED;
			}
			return castSupport(action, authority, true);
		}

		@Override
		public boolean coversPendingPartyHeal(PhantomPartySupportAction action, int recipientObjectId)
		{
			final SkillUseHolder holder = _player.getCurrentSkill();
			if (!executionValid() || holder == null || holder.getSkillId() != action.skill().skillId()
				|| holder.getSkillLevel() != action.skill().skillLevel()) { return false; }
			final var attempt = holder.partyHeal();
			return attempt == null ? action.targetObjectId() == recipientObjectId && _player.isCastingNow()
				: attempt.pendingPartyHealCovers(_player, recipientObjectId);
		}

		private ActionOutcome castSupport(PhantomPartySupportAction action, java.util.function.BooleanSupplier authority, boolean partyDefenseSupport)
		{
			if ((action == null) || !PARTY_SUPPORT_CAPABILITIES.contains(action.capabilityKey()))
			{
				return ActionOutcome.REJECTED;
			}
			final PhantomProgressionCatalog catalog = _progressionCatalog.get();
			final CapabilityRule rule = catalog == null ? null : catalog.capabilities(_player.getActiveClass()).stream().filter(candidate -> candidate.capabilityKey().equals(action.capabilityKey()) && candidate.variantKey().equals(action.variantKey()) && candidate.targetScope().name().equals(action.targetScope()) && (candidate.actionSkill().skillId() == action.skill().skillId()) && (candidate.actionSkill().skillLevel() <= action.skill().skillLevel())).findFirst().orElse(null);
			final Skill skill = _player.getKnownSkill(action.skill().skillId());
			final boolean cleanse = "combat.cleanse".equals(action.capabilityKey());
			final boolean nativeSupport = skill != null && action.variantKey().equals(PhantomSupportEffectAuthority.nativeVariant(skill))
				&& (cleanse ? PhantomSupportEffectAuthority.supportsCapability(skill, "combat.cleanse") : action.capabilityKey().equals(PhantomSupportEffectAuthority.nativeCapability(skill)))
				&& action.targetScope().equals(PhantomSupportEffectAuthority.nativeScope(skill));
			if (rule == null && !nativeSupport)
			{
				return ActionOutcome.REJECTED;
			}
			final WorldObject object = World.getInstance().findObject(action.targetObjectId());
			if (!(object instanceof Player target) || (_player.getInstanceId() != target.getInstanceId()))
			{
				return ActionOutcome.REJECTED;
			}
			final boolean self = target == _player;
			final boolean sameParty = self || ((_player.getParty() != null) && (_player.getParty() == target.getParty()));
			final var scope = rule == null ? org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.TargetScope.valueOf(action.targetScope()) : rule.targetScope();
			final boolean targetScopeAllowed = switch (scope)
			{
				case SELF -> self;
				case SINGLE_TARGET, ALLY -> action.audience() == PhantomPartySupportAction.Audience.EXACT_REQUESTER || sameParty;
				case PARTY -> sameParty;
				default -> false;
			};
			if (!targetScopeAllowed || ((action.audience() == PhantomPartySupportAction.Audience.PARTY) && !sameParty))
			{
				return ActionOutcome.REJECTED;
			}
			if ((skill == null) || (skill.getLevel() != action.skill().skillLevel()) || skill.isPassive() || skill.isToggle() || skill.isDebuff() || skill.hasNegativeEffect() || !PARTY_SUPPORT_TARGET_TYPES.contains(skill.getTargetType()) || !PhantomSupportEffectAuthority.supportsCapability(skill, action.capabilityKey()))
			{
				return ActionOutcome.REJECTED;
			}
			final boolean resurrection = "combat.resurrection".equals(action.capabilityKey());
			if (resurrection != target.isDead())
			{
				return ActionOutcome.REJECTED;
			}
			if (!resurrection && target.isAlikeDead())
			{
				return ActionOutcome.REJECTED;
			}
			if (Set.of("combat.buff", "combat.song", "combat.dance").contains(action.capabilityKey()) && (PhantomSupportEffectAuthority.status(target, skill, action.rebuffRemainingSeconds()) == PhantomSupportEffectAuthority.Status.HEALTHY))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (Set.of("combat.buff", "combat.song", "combat.dance").contains(action.capabilityKey()) && !PhantomSupportEffectAuthority.maintenanceAffordable(_player, skill)) { return ActionOutcome.UNAVAILABLE; }
			final boolean partyHeal = action.audience() == PhantomPartySupportAction.Audience.PARTY && "combat.heal".equals(action.capabilityKey());
			final boolean partyRadiusHeal = partyHeal && skill.getTargetType() == TargetType.PARTY;
			final int castRange = Math.max(0, skill.getCastRange());
			if (action.stationary() && (_player.isMoving() || _player.isCastingNow() || _player.isAttackingNow()
				|| !partyRadiusHeal && !self && distance(_player, target) > Math.max(0, Math.min(castRange, _player.getMagicalAttackRange(skill)))))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (partyRadiusHeal ? !PhantomSupportEffectAuthority.partyHealInReach(_player, target, skill)
				: !self && distance(_player, target) > Math.max(200, castRange + 100))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (_player.isSkillDisabled(skill) || !_player.checkDoCastConditions(skill) || !skill.checkCondition(_player, target, false))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			if (cleanse || partyDefenseSupport || resurrection && target.hasHeadlessOutboundSession()
				&& action.audience() == PhantomPartySupportAction.Audience.PARTY && skill.getTargetType() == TargetType.PC_BODY)
			{
				return castScopedPartySupport(action, target, skill, authority, cleanse, resurrection);
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST) && (_player.getAI().getCastTarget() == target) && (current != null) && (current.getSkillId() == action.skill().skillId()) && (current.getSkillLevel() == action.skill().skillLevel()))
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			if (_player.isCastingNow() || _player.isCastingSimultaneouslyNow()) { return ActionOutcome.UNAVAILABLE; }
			_player.setTarget(target);
			// Player.useMagic owns currentSkill and native cast/queue checks; direct AI.CAST
			// can replace a pending native task when an external lease is retried.
			return org.l2jmobius.gameserver.phantoms.learning.HealEvidenceV3.dispatch(_player, target, skill, this::executionValid,
				() -> partyHeal
					? PhantomAreaControl131.castPartyHeal(_player, skill, target, action.stationary(), () -> executionValid() && authority.getAsBoolean(), _profileId)
					: _player.useMagic(skill, false, action.stationary())) ? ActionOutcome.ISSUED : ActionOutcome.UNAVAILABLE;
		}

		private ActionOutcome castScopedPartySupport(PhantomPartySupportAction action, Player target, Skill skill, java.util.function.BooleanSupplier authority,
			boolean cleanse, boolean resurrection)
		{
			final var party = _player.getParty();
			final java.util.function.BooleanSupplier current = () -> authority.getAsBoolean() && executionValid() && _player.getParty() == party
				&& (target == _player || party != null && target.getParty() == party);
			if (action.audience() != PhantomPartySupportAction.Audience.PARTY || !current.getAsBoolean()
				|| cleanse && PhantomSupportEffectAuthority.cleanseUrgency(_player, target, skill) == 0)
			{
				return ActionOutcome.REJECTED;
			}
			if (_player.isCastingNow() || _player.isCastingSimultaneouslyNow() || _player.isAttackingNow()
				|| _player.isMoving() || distance(_player, target) > _player.getMagicalAttackRange(skill))
			{
				return ActionOutcome.UNAVAILABLE;
			}
			_player.setTarget(target);
			if (resurrection)
			{
				return PhantomAreaControl131.castSingleResurrection(_player, skill, target, current) ? ActionOutcome.ISSUED : ActionOutcome.UNAVAILABLE;
			}
			final java.util.function.BooleanSupplier cast = () -> PhantomAreaControl131.castSingleSupport(_player, skill, target, current,
				recipient -> recipient == target && (!cleanse || PhantomSupportEffectAuthority.cleanseUrgency(_player, target, skill) > 0));
			final boolean issued = cleanse ? cast.getAsBoolean()
				: org.l2jmobius.gameserver.phantoms.learning.HealEvidenceV3.dispatch(_player, target, skill, current, cast);
			return issued ? ActionOutcome.ISSUED : ActionOutcome.UNAVAILABLE;
		}

		@Override
		public ActionOutcome moveTo(int x, int y, int z, int instanceId)
		{
			final ActorSnapshot actor = actorSnapshot();
			if ((instanceId != actor.instanceId()) || actor.dead() || actor.casting() || actor.attacking())
			{
				return ActionOutcome.REJECTED;
			}
			final long dx = (long) _player.getX() - x;
			final long dy = (long) _player.getY() - y;
			if (((dx * dx) + (dy * dy)) <= 2500)
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			_player.getAI().setIntention(Intention.MOVE_TO, new Location(x, y, z));
			return ActionOutcome.ISSUED;
		}

		private boolean coordinateServitor(Creature target, boolean forceUse)
		{
			final Summon controlled = _player.getSummon();
			if (controlled == null)
			{
				return tryNativeSupportPet() || tryNativeResummon();
			}
			if (!(controlled instanceof Servitor servitor) || !liveOwnedServitor(servitor))
			{
				return false;
			}
			if ((target == null) || target.isDead() || target.isAlikeDead() || !target.isSpawned() || (target.getInstanceId() != _player.getInstanceId()) || (World.getInstance().findObject(target.getObjectId()) != target))
			{
				returnServitor(servitor);
				return false;
			}
			_controlledServitorObjectId = servitor.getObjectId();
			if (servitor.isCastingNow() && servitor.hasAI() && (servitor.getAI().getCastTarget() == target))
			{
				return false;
			}

			final long now = System.nanoTime();
			if (now >= _nextServitorSkillAttemptNanos)
			{
				final Skill activeSkill = activeCombatSkills(servitor).stream().findFirst().orElse(null);
				if (activeSkill != null)
				{
					_nextServitorSkillAttemptNanos = saturatingAdd(now, Math.max(MINIMUM_SERVITOR_SKILL_ATTEMPT_NANOS, activeSkill.getReuseDelay() * 1_000_000L));
					servitor.setTarget(target);
					if (servitor.useMagic(activeSkill, forceUse, false))
					{
						return false;
					}
				}
			}
			if (servitor.hasAI() && (servitor.getAI().getIntention() == Intention.ATTACK) && (servitor.getAI().getAttackTarget() == target))
			{
				return false;
			}
			_player.setTarget(target);
			if (servitor.canAttack(forceUse))
			{
				servitor.doSummonAttack(target);
			}
			return false;
		}

		/** Owned native BabyPet support stays in its existing native cast/follow/feed lifecycle. */
		private boolean tryNativeSupportPet()
		{
			final long now = System.nanoTime();
			if (now < _nextSupportPetScanNanos || now < _nextResummonAttemptNanos || _player.hasSummon() || _player.isInCombat() || _player.isAttackingNow() || _player.isCastingNow())
			{
				return false;
			}
			_nextSupportPetScanNanos = saturatingAdd(now, RESUMMON_ATTEMPT_NANOS);
			final var inventory = _player.getInventory().getItems().stream().sorted(Comparator.comparingInt(Item::getObjectId)).limit(128).toList();
			for (Item control : inventory)
			{
				final var data = org.l2jmobius.gameserver.data.xml.PetDataTable.getInstance().getPetDataByItemId(control.getId());
				if (data == null || control.getEtcItem() == null || control.getOwnerId() != _player.getObjectId()) { continue; }
				final var template = org.l2jmobius.gameserver.data.xml.NpcData.getInstance().getTemplate(data.getNpcId());
				if (template == null || !template.isType("BabyPet")) { continue; }
				final int level = Math.max(data.getMinLevel(), Math.min(data.getMaxLevel(), control.getEnchantLevel()));
				final boolean support = data.getAvailableSkills().stream().anyMatch(learn ->
				{
					final int rank = data.getAvailableLevel(learn.getSkillId(), level);
					final Skill skill = rank <= 0 ? null : org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getSkill(learn.getSkillId(), rank);
					return skill != null && (skill.hasEffectType(org.l2jmobius.gameserver.model.effects.EffectType.HEAL) || skill.hasEffectType(org.l2jmobius.gameserver.model.effects.EffectType.MANAHEAL_BY_LEVEL));
				});
				if (!support) { continue; }
				final IItemHandler handler = ItemHandler.getInstance().getHandler(control.getEtcItem());
				if (handler == null || !"SummonItems".equals(handler.getClass().getSimpleName())) { continue; }
				_nextResummonAttemptNanos = saturatingAdd(now, RESUMMON_ATTEMPT_NANOS);
				return handler.onItemUse(_player, control, false);
			}
			return false;
		}

		private boolean tryNativeResummon()
		{
			final PhantomProgressionCatalog catalog = _progressionCatalog.get();
			if ((catalog == null) || (catalog.classFact(_player.getActiveClass()) == null) || !catalog.classFact(_player.getActiveClass()).summoner())
			{
				return false;
			}
			final long now = System.nanoTime();
			if (now < _nextResummonAttemptNanos)
			{
				return false;
			}
			final SummonActorFact fact = catalog.summons(_player.getActiveClass()).stream()
				.filter(candidate -> candidate.actorKind() == ActorKind.SERVITOR)
				.filter(candidate -> candidate.ownerClassIds().contains(_player.getActiveClass()))
				.filter(candidate ->
				{
					final Skill known = _player.getKnownSkill(candidate.skillId());
					return (known != null) && (known.getLevel() == candidate.skillLevel());
				})
				.max(Comparator.comparingInt(SummonActorFact::skillLevel).thenComparingInt(SummonActorFact::skillId))
				.orElse(null);
			if ((fact == null) || (_player.getSummon() != null))
			{
				return false;
			}
			final Skill skill = _player.getKnownSkill(fact.skillId());
			if ((skill == null) || (skill.getLevel() != fact.skillLevel()))
			{
				return false;
			}
			if (!CAN_SUMMON_SERVITOR.test(_player, _player, skill))
			{
				return false;
			}
			_nextResummonAttemptNanos = saturatingAdd(now, RESUMMON_ATTEMPT_NANOS);
			final boolean issued = _player.useMagic(skill, false, false);
			if (issued)
			{
				_ownedSummonSkillId = skill.getId();
			}
			return issued;
		}

		private Creature pvpActionTarget(Player owner, int tacticalTargetObjectId, PvpTargetSnapshot ownerSnapshot)
		{
			if (tacticalTargetObjectId == owner.getObjectId())
			{
				return owner;
			}
			final PvpLinkedServitorSnapshot linked = pvpLinkedServitorSnapshot(owner.getObjectId());
			if ((linked == null) || (linked.objectId() != tacticalTargetObjectId) || (linked.preferredTargetObjectId(actorSnapshot(), ownerSnapshot, MAXIMUM_ACQUISITION_DISTANCE) != tacticalTargetObjectId))
			{
				return owner;
			}
			final WorldObject target = World.getInstance().findObject(tacticalTargetObjectId);
			return (target instanceof Servitor servitor) && (servitor.getOwner() == owner) ? servitor : owner;
		}

		private boolean liveOwnedServitor(Servitor servitor)
		{
			return (servitor.getOwner() == _player) && (_player.getSummon() == servitor) && (servitor.getInstanceId() == _player.getInstanceId()) && servitor.isSpawned() && !servitor.isDead() && !servitor.isAlikeDead() && (World.getInstance().findObject(servitor.getObjectId()) == servitor);
		}

		private static List<Skill> activeCombatSkills(Servitor servitor)
		{
			return servitor.getTemplate().getParameters().getSet().values().stream()
				.filter(SkillHolder.class::isInstance)
				.map(SkillHolder.class::cast)
				.map(SkillHolder::getSkill)
				.filter(Objects::nonNull)
				.filter(skill -> !skill.isPassive() && !skill.isToggle() && (skill.isDamage() || skill.isDebuff() || skill.hasNegativeEffect()))
				.distinct()
				.sorted(Comparator.comparingInt((Skill skill) -> skill.getTargetType() == TargetType.ONE ? 0 : 1).thenComparingInt(Skill::getId))
				.toList();
		}

		private static boolean targets(Summon summon, Creature target)
		{
			return (summon.getTarget() == target) || (summon.hasAI() && ((summon.getAI().getAttackTarget() == target) || (summon.getAI().getCastTarget() == target)));
		}

		private void returnServitor(Servitor servitor)
		{
			if (!liveOwnedServitor(servitor) || ((_controlledServitorObjectId != 0) && (_controlledServitorObjectId != servitor.getObjectId())))
			{
				return;
			}
			if (servitor.isAttackingNow())
			{
				servitor.abortAttack();
			}
			if (servitor.isCastingNow())
			{
				servitor.abortCast();
			}
			servitor.setTarget(null);
			servitor.cancelAction();
			servitor.followOwner();
			_controlledServitorObjectId = 0;
		}

		private static boolean reachable(Creature actor, Creature target)
		{
			return GeoEngine.getInstance().canSeeTarget(actor, target) || (GeoEngineConfig.PATHFINDING <= 0) || (PathFinding.getInstance().findPath(actor.getX(), actor.getY(), actor.getZ(), target.getX(), target.getY(), target.getZ(), actor.getInstanceId(), false) != null);
		}

		private static long saturatingAdd(long left, long right)
		{
			return right > (Long.MAX_VALUE - left) ? Long.MAX_VALUE : left + right;
		}

		@Override
		public ActionOutcome pickUp(int objectId)
		{
			final WorldObject object = World.getInstance().findObject(objectId);
			if (!(object instanceof Item item) || !eligibleLoot(item, maximumLootDistance()))
			{
				return ActionOutcome.REJECTED;
			}
			// In particular, a herb's simultaneous cast can suppress the native ARRIVED wake.
			// Leave this untouched candidate available to the same finite collection budget.
			if (_player.isCastingNow() || _player.isCastingSimultaneouslyNow()) { return ActionOutcome.UNAVAILABLE; }
			final var pickupAi = _player.hasAI() ? _player.getAI() : null;
			final boolean ownsPickup = pickupAi != null && pickupAi.isPickingUp(item) && _player.getTarget() == item;
			if (ownsPickup)
			{
				return ActionOutcome.ALREADY_OWNED;
			}
			final var owner = _player.getNativeWorkOwner();
			final var sensor = owner != null && owner.isCurrent() && owner.player() == _player && owner.nativeObservationHealthy() ? owner.evidence() : null;
			final long sequence = sensor == null ? -1 : sensor.pickupSequence();
			final int itemId = item.getId(); final long count = item.getCount();
			_player.setTarget(item);
			_player.getAI().setIntention(Intention.PICK_UP, item);
			// Native AI may refuse REST/casting/disabled admission; that is not an in-flight pickup.
			if (_player.getAI().isPickingUp(item) && _player.getTarget() == item) { return ActionOutcome.ISSUED; }
			final var receipt = sensor == null ? null : sensor.pickupReceipt(objectId);
			if (receipt != null && receipt.sequence() > sequence && receipt.itemId() == itemId && receipt.count() == count) { return ActionOutcome.ISSUED; }
			return ActionOutcome.REJECTED;
		}

		@Override
		public void cancelOwnedAction(PhantomOwnedAction action)
		{
			if (_partyAreaAttempt != null)
			{
				_partyAreaAttempt.cancel();
				_partyAreaAttempt = null;
			}
			if (_learnedReturn != null && _learnedReturn.status() == PhantomLearnedEscape.Status.PENDING)
			{
				_learnedReturn.cancel();
			}
			if (_ownedSpacingTargetObjectId == action.combatTargetObjectId())
			{
				if (ownsSpacingDestination())
				{
					_player.getAI().setIntention(Intention.IDLE);
				}
				_ownedSpacing = null;
				_ownedSpacingTargetObjectId = 0;
			}
			final SkillUseHolder currentPlayerSkill = _player.getCurrentSkill();
			if ((_ownedSummonSkillId > 0) && (currentPlayerSkill != null) && (currentPlayerSkill.getSkillId() == _ownedSummonSkillId))
			{
				_player.abortCast();
				if (_player.hasAI() && (_player.getAI().getIntention() == Intention.CAST))
				{
					_player.getAI().setIntention(Intention.IDLE);
				}
			}
			_ownedSummonSkillId = 0;
			final Summon controlled = _player.getSummon();
			if ((controlled instanceof Servitor servitor) && (_controlledServitorObjectId == servitor.getObjectId()))
			{
				returnServitor(servitor);
			}
			if (!_player.hasAI())
			{
				return;
			}
			boolean cancelledOwnedAction = false;
			final WorldObject selectedTarget = _player.getTarget();
			final int selectedTargetObjectId = selectedTarget == null ? 0 : selectedTarget.getObjectId();
			if ((_player.getAI().getIntention() == Intention.ATTACK) && ownedCombatTarget(_player.getAI().getAttackTarget(), action.combatTargetObjectId()))
			{
				_player.abortAttack();
				_player.getAI().setIntention(Intention.IDLE);
				cancelledOwnedAction = true;
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			final SelectedSkill selectedSkill = action.selectedSkill();
			if (_ownedSelfCast != null && _ownedSelfCast.equals(selectedSkill) && _ownedSelfCastTargetObjectId == action.combatTargetObjectId())
			{
				if (_player.getAI().getIntention() == Intention.CAST && _player.getAI().getCastTarget() == _player && current != null && current.getSkillId() == selectedSkill.skillId() && current.getSkillLevel() == selectedSkill.skillLevel())
				{
					_player.abortCast();
					_player.getAI().setIntention(Intention.IDLE);
					cancelledOwnedAction = true;
				}
				_ownedSelfCast = null;
				_ownedSelfCastTargetObjectId = 0;
			}
			if ((_player.getAI().getIntention() == Intention.CAST) && ownedCombatTarget(_player.getAI().getCastTarget(), action.combatTargetObjectId()) && (selectedSkill != null) && (current != null) && (current.getSkillId() == selectedSkill.skillId()) && (current.getSkillLevel() == selectedSkill.skillLevel()))
			{
				_player.abortCast();
				_player.getAI().setIntention(Intention.IDLE);
				cancelledOwnedAction = true;
			}
			if (action.pickupObjectId() > 0)
			{
				final var pickupAi = _player.getAI();
				final WorldObject pickupTarget = selectedTargetObjectId == action.pickupObjectId() ? selectedTarget : World.getInstance().findObject(action.pickupObjectId());
				synchronized (pickupAi)
				{
					if (_player.getAI() == pickupAi && pickupAi.isPickingUp(pickupTarget))
					{
						pickupAi.setIntention(Intention.IDLE);
						if (_player.getTarget() == pickupTarget) { _player.setTarget(null); }
					}
				}
			}
			if (cancelledOwnedAction || ((_player.getAI().getIntention() == Intention.IDLE) && ownedCombatTarget(selectedTarget, action.combatTargetObjectId())))
			{
				_player.setTarget(null);
			}
		}

		private static boolean ownedCombatTarget(WorldObject target, int canonicalTargetObjectId)
		{
			return (target != null) && ((target.getObjectId() == canonicalTargetObjectId) || ((target instanceof Servitor servitor) && (servitor.getOwner() != null) && (servitor.getOwner().getObjectId() == canonicalTargetObjectId)));
		}

		@Override
		public void cancelExternalAction(ExternalOwnedAction action)
		{
			if ((action == null) || !_player.hasAI())
			{
				return;
			}
			if ((action.kind() == PhantomCombatService.ExternalActionKind.PARTY_ROUTE) || (action.kind() == PhantomCombatService.ExternalActionKind.PVP_RETREAT) || (action.kind() == PhantomCombatService.ExternalActionKind.SIEGE_ROUTE) || ((action.kind() == PhantomCombatService.ExternalActionKind.ACQUISITION) && (action.targetObjectId() == 0)))
			{
				if (_player.getAI().getIntention() == Intention.MOVE_TO)
				{
					_player.getAI().setIntention(Intention.IDLE);
				}
				return;
			}
			if (action.kind() == PhantomCombatService.ExternalActionKind.PARTY_TACTIC)
			{
				if (action.selectedSkill() != null && _partyAreaAttempt != null)
				{
					_partyAreaAttempt.cancel();
					_partyAreaAttempt = null;
				}
				if ((_player.getAI().getIntention() == Intention.ATTACK) && (_player.getAI().getAttackTarget() != null) && (_player.getAI().getAttackTarget().getObjectId() == action.targetObjectId()))
				{
					_player.getAI().setIntention(Intention.IDLE);
				}
				final WorldObject selectedTarget = _player.getTarget();
				if ((selectedTarget != null) && (selectedTarget.getObjectId() == action.targetObjectId()))
				{
					_player.setTarget(null);
				}
				return;
			}
			if (action.kind() == PhantomCombatService.ExternalActionKind.ACQUISITION)
			{
				boolean cancelled = false;
				final SkillUseHolder acquisitionSkill = _player.getCurrentSkill();
				final SelectedSkill selected = action.selectedSkill();
				if ((selected != null) && (acquisitionSkill != null) && (acquisitionSkill.getSkillId() == selected.skillId()) && (acquisitionSkill.getSkillLevel() == selected.skillLevel()) && (_player.getAI().getCastTarget() != null) && (_player.getAI().getCastTarget().getObjectId() == action.targetObjectId()))
				{
					_player.abortCast();
					cancelled = true;
				}
				if ((_player.getAI().getAttackTarget() != null) && (_player.getAI().getAttackTarget().getObjectId() == action.targetObjectId()))
				{
					_player.abortAttack();
					cancelled = true;
				}
				if (cancelled)
				{
					_player.getAI().setIntention(Intention.IDLE);
				}
			}
			final SkillUseHolder current = _player.getCurrentSkill();
			final SelectedSkill selected = action.selectedSkill();
			if ((_player.getAI().getIntention() == Intention.CAST) && (selected != null) && (current != null) && (current.getSkillId() == selected.skillId()) && (current.getSkillLevel() == selected.skillLevel()))
			{
				_player.abortCast();
				_player.getAI().setIntention(Intention.IDLE);
			}
			final WorldObject selectedTarget = _player.getTarget();
			if ((selectedTarget != null) && (selectedTarget.getObjectId() == action.targetObjectId()))
			{
				_player.setTarget(null);
			}
		}

		@Override
		public RespawnOutcome respawnTown()
		{
			if (!_player.isDead() || !_player.canRevive() || _player.isFakeDeath() || _player.isJailed() || _player.isFestivalParticipant() || _player.isOnEvent() || _player.isInOlympiadMode() || _player.isInDuel() || _player.isInSiege() || _player.isInsideZone(ZoneId.SIEGE) || (_player.getInstanceId() != 0) || _player.isPendingRevive())
			{
				return RespawnOutcome.REJECTED;
			}
			final Location location = MapRegionData.getInstance().getTeleToLocation(_player, TeleportWhereType.TOWN);
			if (location == null)
			{
				return RespawnOutcome.RETRY;
			}
			_player.setInstanceId(0);
			_player.setIn7sDungeon(false);
			_player.setIsPendingRevive(true);
			_player.teleToLocation(location, true);
			if (_player.hasHeadlessOutboundSession() && _player.isTeleporting())
			{
				_player.onTeleported();
			}
			return RespawnOutcome.COMPLETED;
		}

		@Override
		public boolean regroupReady() { return executionValid() && regroupIdle(_player); }

		@Override
		public org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.GatekeeperResult partyGatekeeper(
			org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg leg, int leaderObjectId,
			Set<Integer> roster, java.util.function.BooleanSupplier current)
		{
			final var result = new java.util.concurrent.atomic.AtomicReference<org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.GatekeeperResult>();
			org.l2jmobius.gameserver.model.actor.PlayerNativeWork.run(_player, "PartyGatekeeper", () ->
				result.set(org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.partyGatekeeper(_player, leg, leaderObjectId, roster,
					() -> executionValid() && current.getAsBoolean())));
			return result.get();
		}

		@Override
		public boolean partyWalkSafe(int x, int y, int z, int instanceId)
		{
			if (!regroupReady() || instanceId != 0 || Math.hypot((long) _player.getX() - x, (long) _player.getY() - y) > 3000) { return false; }
			if (Math.hypot((long) _player.getX() - x, (long) _player.getY() - y) <= 50 && Math.abs((long) _player.getZ() - z) <= 50) { return true; }
			final var geo = GeoEngine.getInstance();
			return new L2jNavigationBackend().canWalkDirect(new PhantomNavigationPoint(_player.getX(), _player.getY(), geo.getHeight(_player.getX(), _player.getY(), _player.getZ()), 0), new PhantomNavigationPoint(x, y, z, 0))
				&& ZoneManager.getInstance().getZone(x, y, z, org.l2jmobius.gameserver.model.zone.type.SiegeZone.class) == null
				&& org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.safePveWalkSegment(_player, x, y, z, World.getInstance().getVisibleObjectsInRange(_player, Monster.class, 3500), Set.of());
		}

		@Override
		public ActionOutcome regroupParty(MemberRef actor, MemberRef leader, List<MemberRef> roster, List<MemberRef> majority, java.util.function.BooleanSupplier authority)
		{
			if (actor.kind() != MemberKind.PHANTOM || actor.profileId() != _profileId || actor.characterObjectId() != _player.getObjectId() || !executionValid()
				|| roster.size() < 3 || roster.size() > 9 || majority.size() <= roster.size() / 2 || !roster.contains(actor) || !roster.containsAll(majority) || majority.contains(actor) || !authority.getAsBoolean()) { return ActionOutcome.REJECTED; }
			final Player nativeLeader = World.getInstance().getPlayer(leader.characterObjectId());
			final var party = nativeLeader == null ? null : nativeLeader.getParty();
			if (party == null || party.getLeader() != nativeLeader || party.getMembers().stream().anyMatch(member -> !roster.stream().anyMatch(ref -> ref.kind() == MemberKind.PHANTOM && ref.characterObjectId() == member.getObjectId()) || !regroupPresent(member))
				|| _player.getParty() != null && _player.getParty() != party || !regroupIdle(_player)) { return ActionOutcome.REJECTED; }
			final var cohort = majority.stream().map(ref -> World.getInstance().getPlayer(ref.characterObjectId())).toList();
			if (cohort.stream().anyMatch(member -> member == null || member.getParty() != party || !regroupPresent(member))) { return ActionOutcome.REJECTED; }
			final Player anchor = cohort.getFirst();
			if (cohort.stream().anyMatch(member -> member.calculateDistance2D(anchor) > 1200 || Math.abs((long) member.getZ() - anchor.getZ()) > 200)
				|| cohort.stream().anyMatch(member -> member.calculateDistance2D(_player) <= 1200 && Math.abs((long) member.getZ() - _player.getZ()) <= 200)) { return ActionOutcome.REJECTED; }
			final var geo = GeoEngine.getInstance(); final var navigation = new L2jNavigationBackend();
			final var monsters = World.getInstance().getVisibleObjectsInRange(anchor, Monster.class, 1600);
			final var start = new PhantomNavigationPoint(anchor.getX(), anchor.getY(), geo.getHeight(anchor.getX(), anchor.getY(), anchor.getZ()), 0);
			for (int radius : new int[] {128, 192, 256})
			{
				for (int turn = 0; turn < 8; turn++)
				{
					final int x = anchor.getX() + (int) Math.round(radius * Math.cos(turn * Math.PI / 4)), y = anchor.getY() + (int) Math.round(radius * Math.sin(turn * Math.PI / 4));
					if (!geo.hasGeo(x, y)) { continue; }
					final int z = geo.getHeight(x, y, anchor.getZ()); final var landing = new PhantomNavigationPoint(x, y, z, 0);
					if (Math.abs((long) z - anchor.getZ()) > 100 || ZoneManager.getInstance().getZone(x, y, z, org.l2jmobius.gameserver.model.zone.type.SiegeZone.class) != null || !navigation.canWalkDirect(start, landing)
						|| monsters.stream().anyMatch(monster -> !monster.isAlikeDead() && Math.abs((long) monster.getZ() - z) <= 256 && (monster.isAggressive() || monster.getLevel() > _player.getLevel() + 3) && Math.hypot((long) monster.getX() - x, (long) monster.getY() - y) < Math.max(300, monster.getAggroRange() + 100))) { continue; }
					final var owner = _player.getNativeWorkOwner();
					if (!authority.getAsBoolean() || !regroupIdle(_player) || nativeLeader.getParty() != party || cohort.stream().anyMatch(member -> member.getParty() != party || !regroupPresent(member) || Math.hypot((long) member.getX() - x, (long) member.getY() - y) > 1200)) { return ActionOutcome.REJECTED; }
					if (!authority.getAsBoolean() || !regroupIdle(_player) || _player.getNativeWorkOwner() != owner) { return ActionOutcome.REJECTED; }
					if (nativeLeader.getParty() != party || party.getLeader() != nativeLeader || _player.getParty() != null && _player.getParty() != party
						|| party.getMembers().stream().anyMatch(member -> !regroupPresent(member) || roster.stream().noneMatch(ref -> ref.kind() == MemberKind.PHANTOM && ref.characterObjectId() == member.getObjectId()))
						|| cohort.stream().anyMatch(member -> member.getParty() != party || !party.getMembers().contains(member) || !regroupPresent(member) || Math.abs((long) member.getZ() - z) > 200 || Math.hypot((long) member.getX() - x, (long) member.getY() - y) > 1200
							|| member.calculateDistance2D(anchor) > 1200 || Math.abs((long) member.getZ() - anchor.getZ()) > 200 || member.calculateDistance2D(_player) <= 1200 && Math.abs((long) member.getZ() - _player.getZ()) <= 200)
						|| !navigation.canWalkDirect(new PhantomNavigationPoint(anchor.getX(), anchor.getY(), geo.getHeight(anchor.getX(), anchor.getY(), anchor.getZ()), 0), landing)
						|| World.getInstance().getVisibleObjectsInRange(anchor, Monster.class, 1600).stream().anyMatch(monster -> !monster.isAlikeDead() && Math.abs((long) monster.getZ() - z) <= 256 && (monster.isAggressive() || monster.getLevel() > _player.getLevel() + 3) && Math.hypot((long) monster.getX() - x, (long) monster.getY() - y) < Math.max(300, monster.getAggroRange() + 100))) { return ActionOutcome.REJECTED; }
					final String before = _player.getX() + "," + _player.getY() + "," + _player.getZ();
					_player.teleToLocation(x, y, z, _player.getHeading(), 0, 0);
					if (_player.hasHeadlessOutboundSession() && _player.isTeleporting()) { _player.onTeleported(); }
					final boolean arrived = _player.getNativeWorkOwner() == owner && owner.isCurrent() && World.getInstance().getPlayer(_player.getObjectId()) == _player && World.getInstance().findObject(_player.getObjectId()) == _player && _player.getInstanceId() == 0 && _player.getX() == x && _player.getY() == y && _player.getZ() == z + 5;
					java.util.logging.Logger.getLogger(L2jCombatBackend.class.getName()).info("Phantom native party teleport profile=" + _profileId + " from=" + before + " to=" + _player.getX() + "," + _player.getY() + "," + _player.getZ() + " majority=" + majority.size() + "/" + roster.size() + " sameOwnerEpoch=" + arrived + " nativeVisibleTeleport=true");
					return arrived ? ActionOutcome.ISSUED : ActionOutcome.UNAVAILABLE;
				}
			}
			return ActionOutcome.UNAVAILABLE;
		}

		private static boolean regroupPresent(Player player)
		{
			final var owner = player.getNativeWorkOwner();
			return player.isNativeWorkManaged() && player.hasHeadlessOutboundSession() && owner != null && owner.player() == player && owner.isCurrent() && !owner.sealed() && owner.nativeObservationHealthy()
				&& World.getInstance().getPlayer(player.getObjectId()) == player && World.getInstance().findObject(player.getObjectId()) == player && player.getInstanceId() == 0 && !player.isAlikeDead()
				&& !player.isGM() && !player.isJailed() && !player.inObserverMode() && !player.isFestivalParticipant() && !player.isOnEvent() && !player.isInOlympiadMode() && !player.isInDuel() && !player.isInSiege() && !player.isInsideZone(ZoneId.SIEGE)
				&& !player.isTeleporting() && !player.isInBoat() && !player.isInAirShip() && !player.isFlying() && !player.isFlyingMounted() && !player.isInStoreMode() && !player.hasPendingOwnedStore() && !player.isProcessingTransaction();
		}

		private static boolean regroupIdle(Player player)
		{
			return regroupPresent(player) && !player.isMoving() && !player.isAttackingNow() && !player.isCastingNow() && !player.isCastingSimultaneouslyNow() && player.getQueuedSkill() == null && !player.isInCombat()
				&& !player.isMovementDisabled() && !player.isOutOfControl() && !player.isSitting() && !player.isPendingRevive() && !player.isCombatFlagEquipped()
				&& World.getInstance().getVisibleObjectsInRange(player, Creature.class, 2000).stream().noneMatch(creature -> creature.hasAI() && (creature.getAI().getAttackTarget() == player || creature.getAI().getCastTarget() == player));
		}

		@Override
		public void close()
		{
			if (_closed.compareAndSet(false, true))
			{
				try
				{
					if (_learnedReturn != null && _learnedReturn.status() == PhantomLearnedEscape.Status.PENDING)
					{
						_learnedReturn.cancel();
					}
				}
				finally
				{
					_shots.close();
					_materializationLease.close();
				}
			}
		}

		private boolean eligibleLoot(Item item, int maximumDistance)
		{
			return PhantomNativeLootControl.eligible(_player, item, Math.min(maximumDistance, maximumLootDistance()));
		}

	}

	private static boolean isNormalMonster(Monster monster)
	{
		return !(monster instanceof RaidBoss) && !(monster instanceof GrandBoss) && !(monster instanceof EventMonster) && !monster.isRaid() && !monster.isRaidMinion() && !monster.isFakePlayer();
	}

	private static NativeSide side(Siege siege, Player player)
	{
		if ((player.getClan() != null) && siege.checkIsAttacker(player.getClan()))
		{
			return NativeSide.ATTACKER;
		}
		if ((player.getClan() != null) && siege.checkIsDefender(player.getClan()))
		{
			return NativeSide.DEFENDER;
		}
		return NativeSide.NONE;
	}

	/** Fresh long normal-Party approach proof, shared by discovery and the native issue boundary. */
	public static boolean safePartyApproach(Player player, Creature target)
	{
		if (player == null || target == null || player.getInstanceId() != target.getInstanceId() || World.getInstance().getPlayer(player.getObjectId()) != player || World.getInstance().findObject(target.getObjectId()) != target || distance(player, target) > MAXIMUM_ACQUISITION_DISTANCE || Math.abs((long) player.getZ() - target.getZ()) > 200) { return false; }
		if (distance(player, target) <= 1200) { return true; }
		final var navigation = new org.l2jmobius.gameserver.phantoms.navigation.L2jNavigationBackend();
		final var from = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(player.getX(), player.getY(), player.getZ(), player.getInstanceId());
		final var to = navigation.walkSurface(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(target.getX(), target.getY(), target.getZ(), target.getInstanceId()), 200).orElse(null);
		final var visible = World.getInstance().getVisibleObjectsInRange(player, Monster.class, 3500).stream().limit(65).toList();
		return to != null && visible.size() <= 64 && navigation.canWalkDirect(from, to)
			&& org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.safePveWalkSegment(player, to.x(), to.y(), to.z(), visible, java.util.Set.of(target.getObjectId()));
	}

	private static double distance(WorldObject left, WorldObject right)
	{
		return left.calculateDistance2D(right);
	}

}
