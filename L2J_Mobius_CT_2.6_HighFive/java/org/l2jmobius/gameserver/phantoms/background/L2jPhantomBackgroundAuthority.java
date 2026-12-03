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
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig.Settings;
import org.l2jmobius.gameserver.config.custom.ChampionSelectionPolicy;
import org.l2jmobius.gameserver.data.SpawnTable;
import org.l2jmobius.gameserver.data.xml.DynamicExpRateData;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.ExperienceLossData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.MapRegionData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.geoengine.geodata.Cell;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.zone.type.WaterZone;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.managers.CastleManager;
import org.l2jmobius.gameserver.managers.TownManager;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.FarmInput;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.PlanningSnapshot;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.TravelAdvance;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.TravelAdvance.Status;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Stock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Tier;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Tiers;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.DeathPolicy;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Drop;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.DropDisposition;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.DropOrigin;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.ExperienceTable;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.LevelForExperience;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.RewardPolicy;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Target;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.AutoGetSkill;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.CombatFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Hashes;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Identity;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.InventoryFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemLocation;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemObject;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Loadout;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ModelKind;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Position;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Progress;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Receipt;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Vitals;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionGoalSpec;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.Source;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceCatalog;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceCatalog.SupplyKind;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.DropFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.DropSourceKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnAreaFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeSnapshot;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalog;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.CapabilityRule;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillFact;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SummonActorFact;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchor;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchorRole;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyEdge;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery;
import org.l2jmobius.gameserver.util.MathUtil;

/**
 * Captures the exact current Player/loader facts admitted by
 * BACKGROUND_MODEL_V1. Unsupported dynamic reward or combat contexts fail
 * closed rather than being approximated silently.
 */
public final class L2jPhantomBackgroundAuthority implements PhantomBackgroundAuthority
{
	public static final long INITIAL_RNG_SEED = 15001501L;
	private static final long MAX_TRAVEL_BUDGET_MILLIS = 60_000;
	private static final int MAX_RECOVERY_ANCHOR_DISTANCE = 100_000;
	private static final String LOOT_POLICY_VERSION = "LOOT_POLICY_V1";

	private final Supplier<PhantomGameKnowledgeQuery> _knowledge;
	private final Supplier<PhantomTopologyQuery> _topology;
	private final Supplier<PhantomProgressionCatalog> _progression;
	private final Supplier<PhantomCommerceCatalog> _commerce;
	private final PhantomNormalGatekeeperTravel _travel;
	private volatile PhantomNormalGatekeeperTravel _topologyTravel;

	public L2jPhantomBackgroundAuthority(Supplier<PhantomGameKnowledgeQuery> knowledge, Supplier<PhantomTopologyQuery> topology, Supplier<PhantomProgressionCatalog> progression, Supplier<PhantomCommerceCatalog> commerce)
	{
		this(knowledge, topology, progression, commerce, null);
	}

	public L2jPhantomBackgroundAuthority(Supplier<PhantomGameKnowledgeQuery> knowledge, Supplier<PhantomTopologyQuery> topology, Supplier<PhantomProgressionCatalog> progression, Supplier<PhantomCommerceCatalog> commerce, PhantomNormalGatekeeperTravel travel)
	{
		_knowledge = Objects.requireNonNull(knowledge, "knowledge");
		_topology = Objects.requireNonNull(topology, "topology");
		_progression = Objects.requireNonNull(progression, "progression");
		_commerce = Objects.requireNonNull(commerce, "commerce");
		_travel = travel;
	}

	@Override
	public PhantomNormalGatekeeperTravel travelQuery(PhantomTopologyQuery topology)
	{
		if (_travel != null)
		{
			return _travel.forTopology(topology);
		}
		PhantomNormalGatekeeperTravel current = _topologyTravel;
		if ((current == null) || (current.topology() != topology))
		{
			current = PhantomNormalGatekeeperTravel.empty(topology);
			_topologyTravel = current;
		}
		return current;
	}

	@Override
	public List<String> travelLegIds()
	{
		return _travel == null ? List.of() : _travel.legs().stream().map(PhantomNormalGatekeeperTravel.Leg::id).toList();
	}

	@Override
	public Hashes hashes()
	{
		final PhantomGameKnowledgeSnapshot knowledge = _knowledge.get().snapshot();
		final PhantomTopologyQuery topology = _topology.get();
		final PhantomProgressionCatalog progression = _progression.get();
		final PhantomCommerceCatalog commerce = _commerce.get();
		final String topologyHash = (_travel == null) || _travel.legs().isEmpty() ? topology.snapshot().canonicalHash() : digest("BACKGROUND_TRAVEL_V1", PhantomNormalGatekeeperTravel.PHANTOM_TRAVEL_TARIFF, topology.snapshot().canonicalHash(), _travel.hash());
		return new Hashes(compositeKnowledgeHash(knowledge.combinedHash()), topologyHash, progression.combinedHash(), commerce.hashes().combined());
	}

	@Override
	public PhantomBackgroundState capture(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous)
	{
		return capture(profileId, player, goal, previous, false);
	}

	@Override
	public NativeCapture captureOwnedNative(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous)
	{
		final var state = capture(profileId, player, goal, previous, true);
		return new NativeCapture(state, captureNativeContext(player, state));
	}

	private PhantomBackgroundState capture(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous, boolean nativePersistence)
	{
		Objects.requireNonNull(player, "player");
		final PhantomBackgroundGoalSpec spec = PhantomBackgroundGoalSpec.parseLifecycle(goal);
		requireSupportedPlayer(player, nativePersistence);
		final PhantomTopologyAnchor anchor = nativePersistence ? nativeAnchor(player, goal, previous) : exactAnchor(player, previous);
		final Capability capability = capability(player, spec, nativePersistence && !player.isInCombat() && !player.isMoving());
		final Tracking currentTracking = tracking(player, spec, capability);
		// Arrival attests the committed projection before a new goal projection can replace it.
		// Read actual native counts/locations; the caller still verifies objects and full inventory hash.
		final Tracking tracking = nativePersistence && (previous != null) && ((previous.state() == State.READY) || (previous.state() == State.DEAD))
			? tracking(player, previous.inventory().mutableItemIds()) : currentTracking;
		final Identity identity = new Identity(profileId, player.getObjectId(), player.getClassIndex(), player.getActiveClass(), player.getRace().ordinal());
		final Progress progress = new Progress(player.getLevel(), player.getExp(), player.getSp(), player.getExpBeforeDeath());
		final Vitals vitals = new Vitals(player.getCurrentHp(), player.getMaxHp(), canonicalNativeMp(player), player.getMaxMp(), canonicalNativeCp(player), player.getMaxCp());
		final Position position = new Position(player.getInstanceId(), player.getX(), player.getY(), player.getZ(), player.getHeading(), anchor.id());
		final CombatFacts combat = combatFacts(player, capability);
		final Loadout loadout = new Loadout(capability.skillId(), capability.skillLevel(), capability.summonNpcId(), capability.mpConsume(), spec.shotItemId(), spec.shotsPerEncounter(), spec.summonResourceItemId(), spec.summonResourcesPerEncounter());
		// Native occupancy excludes quest objects but includes equipped non-quest objects.
		final InventoryFacts inventory = InventoryFacts.sorted(tracking.mutableItemIds(), tracking.objects(), "", player.getCurrentLoad(), player.getMaxLoad(), player.getInventory().getNonQuestSize(), player.getInventoryLimit());
		final List<AutoGetSkill> autoSkills = persistenceAutoGetSkills(identity, player, previous, nativePersistence);
		final Clock clock = PhantomOffscreenOutdoorTravel.nativeClock(previous);
		final Receipt receipt = PhantomOffscreenOutdoorTravel.nativeReceipt(previous,
			World.getInstance().getPlayer(player.getObjectId()) == player && World.getInstance().findObject(player.getObjectId()) == player);
		return new PhantomBackgroundState(State.MATERIALIZED, identity, progress, vitals, position, combat, loadout, inventory, autoSkills, clock, receipt, hashes());
	}

	@Override
	public PhantomBackgroundState captureAcquisition(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous, int targetItemId)
	{
		return captureAcquisition(profileId, player, goal, previous, targetItemId, false);
	}

	@Override
	public NativeCapture captureOwnedNativeAcquisition(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous, int targetItemId)
	{
		final var state = captureAcquisition(profileId, player, goal, previous, targetItemId, true);
		return new NativeCapture(state, captureNativeContext(player, state));
	}

	private PhantomBackgroundState captureAcquisition(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous, int targetItemId, boolean nativePersistence)
	{
		Objects.requireNonNull(player, "player");
		final PhantomAcquisitionGoalSpec spec = PhantomAcquisitionGoalSpec.parse(goal);
		if (spec.itemId() != targetItemId)
		{
			throw new IllegalArgumentException("Acquisition background target item changed.");
		}
		requireSupportedPlayer(player, nativePersistence);
		final PhantomTopologyAnchor anchor = nativePersistence ? nativeAnchor(player, goal, previous) : exactAnchor(player, previous);
		final Capability capability = capability(player, null);
		final Identity identity = new Identity(profileId, player.getObjectId(), player.getClassIndex(), player.getActiveClass(), player.getRace().ordinal());
		final Progress progress = new Progress(player.getLevel(), player.getExp(), player.getSp(), player.getExpBeforeDeath());
		final Vitals vitals = new Vitals(player.getCurrentHp(), player.getMaxHp(), canonicalNativeMp(player), player.getMaxMp(), canonicalNativeCp(player), player.getMaxCp());
		final Position position = new Position(player.getInstanceId(), player.getX(), player.getY(), player.getZ(), player.getHeading(), anchor.id());
		final CombatFacts combat = combatFacts(player, capability);
		final Loadout loadout = new Loadout(capability.skillId(), capability.skillLevel(), 0, capability.mpConsume(), 0, 0, 0, 0);
		final List<ItemObject> objects = player.getInventory().getItems().stream().filter(item -> ((item.getId() == targetItemId) && (item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.INVENTORY)) || (item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.PAPERDOLL)).sorted(Comparator.comparingInt(Item::getObjectId)).map(item -> new ItemObject(item.getObjectId(), item.getId(), item.getCount(), item.isStackable(), ItemLocation.valueOf(item.getItemLocation().name()))).toList();
		// Acquisition capture must report the same stock non-quest occupancy as native store.
		final InventoryFacts inventory = InventoryFacts.sorted(List.of(targetItemId), objects, "", player.getCurrentLoad(), player.getMaxLoad(), player.getInventory().getNonQuestSize(), player.getInventoryLimit());
		final List<AutoGetSkill> autoSkills = persistenceAutoGetSkills(identity, player, previous, nativePersistence);
		final Clock clock = PhantomOffscreenOutdoorTravel.nativeClock(previous);
		final Receipt receipt = PhantomOffscreenOutdoorTravel.nativeReceipt(previous,
			World.getInstance().getPlayer(player.getObjectId()) == player && World.getInstance().findObject(player.getObjectId()) == player);
		return new PhantomBackgroundState(State.MATERIALIZED, identity, progress, vitals, position, combat, loadout, inventory, autoSkills, clock, receipt, hashes());
	}

	/**
	 * Validates only the persisted resource contract against the current
	 * Player/loadout and current production catalogs. This narrow diagnostic is
	 * used by the focused gate without weakening the exact NPC/anchor checks in
	 * {@link #capture(long, Player, PhantomGoal, PhantomBackgroundState)}.
	 */
	public ShotContract validateShotContract(Player player, PhantomGoal goal)
	{
		Objects.requireNonNull(player, "player");
		final PhantomBackgroundGoalSpec spec = PhantomBackgroundGoalSpec.parse(goal);
		requireSupportedPlayer(player);
		final Capability capability = capability(player, spec);
		validateShot(player, spec, capability);
		validateSummonResource(player, spec, capability);
		return new ShotContract(capability.kind(), spec.shotItemId(), spec.shotsPerEncounter(), spec.summonResourceItemId(), spec.summonResourcesPerEncounter());
	}

	@Override
	public PlanningSnapshot planningSnapshot(Player player)
	{
		Objects.requireNonNull(player, "player");
		// Planning selects original native work too; simulation remains fenced separately.
		requireSupportedPlayer(player, true);
		final PhantomTopologyAnchor anchor = exactAnchor(player, null);
		final Capability capability = capability(player, null);
		final PhantomBackgroundGoalSpec zeroResourceContract = new PhantomBackgroundGoalSpec(1, anchor.id(), 0, 0, 0, 0, 0);
		validateShot(player, zeroResourceContract, capability);
		validateSummonResource(player, zeroResourceContract, capability);
		return new PlanningSnapshot(player.getLevel(), player.getActiveClass(), anchor.id(), 0, 0, 0, 0, 0);
	}

	@Override
	public Optional<PlanningCombat> planningCombat(Player player)
	{
		final Skill skill = org.l2jmobius.gameserver.phantoms.actions.PhantomEngagementPlanner.offensiveSkill(player, null);
		return Optional.of(nativePlanningCombat(player, null, skill));
	}

	@Override
	public Optional<Target> planningTarget(int npcId)
	{
		final NpcTemplate template = NpcData.getInstance().getTemplate(npcId);
		if (template == null || !(template.isType("Monster") || template.isType("RiftInvader"))) { return Optional.empty(); }
		// Same detached native stat projection as vitality; no spawn, AI or World admission.
		final var monster = new org.l2jmobius.gameserver.model.actor.instance.Monster(template);
		try
		{
			if (org.l2jmobius.gameserver.model.World.getInstance().findObject(monster.getObjectId()) != null) { return Optional.empty(); }
			return Optional.of(nativePlanningTarget(monster, false));
		}
		finally { monster.deleteMe(); }
	}

	@Override
	public boolean viableTarget(PlanningCombat combat, int npcId)
	{
		final var mechanics = combat.mechanics() != null ? combat.mechanics() : storedMechanics(combat.skillId(), combat.skillLevel(), combat.requiredMp(), combat.combat().modelKind(), combat.classId());
		final var bound = combat.combat().modelKind() == ModelKind.SUMMON_PRIMARY ? new PlanningCombat(combat.combat(), combat.vitals(), combat.requiredMp())
			: new PlanningCombat(combat.combat(), combat.vitals(), combat.requiredMp(), combat.skillId(), combat.skillLevel(), mechanics, combat.classId(), combat.actorLevel());
		return planningTarget(npcId).map(bound::viable).orElse(false);
	}

	@Override
	public List<Integer> partyRoleSkillIds(PhantomBackgroundState state)
	{
		final var catalog = _progression.get();
		final var ids = new TreeSet<Integer>();
		if (state.loadout().selectedSkillId() > 0) { ids.add(state.loadout().selectedSkillId()); }
		for (var rule : catalog.capabilities(state.identity().activeClassId()))
		{
			if (Set.of("combat.heal", "combat.recharge", "combat.buff", "combat.song", "combat.dance", "combat.tank", "combat.melee_damage", "combat.ranged_magic_damage", "combat.ranged_physical_damage", "profession.spoil", "profession.sweep").contains(rule.capabilityKey()))
			{ rule.evidenceSkills().forEach(skill -> ids.add(skill.skillId())); }
		}
		// Complete class trees already include lineage. Inspect each skill identity once, not every rank.
		final var skills = new java.util.TreeMap<Integer, Integer>();
		catalog.classSkillLearns(state.identity().activeClassId()).stream().filter(learn -> learn.minimumCharacterLevel() <= state.progress().level())
			.forEach(learn -> skills.merge(learn.skillId(), learn.skillLevel(), Math::max));
		for (var entry : skills.entrySet())
		{
			final Skill skill = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getSkill(entry.getKey(), entry.getValue());
			if (skill != null && (org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.supportsNpcAggro(skill, false)
				|| org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority.nativeCapability(skill) != null)) { ids.add(skill.getId()); }
		}
		if (ids.size() > 64) { return List.of(); } // Unknown potential, not a silently truncated class.
		return List.copyOf(ids);
	}

	@Override
	public String potentialPartyRole(PhantomBackgroundState state, Map<Integer, Integer> learnedSkills)
	{
		final var catalog = _progression.get(); final var keys = new java.util.HashSet<String>();
		for (var rule : catalog.capabilities(state.identity().activeClassId()))
		{
			if (!rule.capabilityKey().equals("combat.tank") && (!rule.capabilityKey().startsWith("combat.") || !rule.targetScope().name().equals("SELF"))
				&& rule.evidenceSkills().stream().allMatch(skill -> learnedSkills.getOrDefault(skill.skillId(), 0) >= skill.skillLevel())) { keys.add(rule.capabilityKey()); }
		}
		for (var entry : learnedSkills.entrySet())
		{
			if (entry.getValue() <= 0) { continue; }
			final Skill skill = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getSkill(entry.getKey(), entry.getValue());
			if (skill == null) { continue; }
			if (org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.supportsNpcAggro(skill, false)) { keys.add("combat.tank"); }
			final String support = org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority.nativeCapability(skill);
			if (support != null && !"SELF".equals(org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority.nativeScope(skill))) { keys.add(support); }
		}
		final var weapons = state.inventory().objects().stream().filter(item -> item.location() == ItemLocation.PAPERDOLL)
			.map(item -> catalog.equipment(item.itemId())).filter(Objects::nonNull).filter(item -> !item.weaponType().isEmpty()).toList();
		return org.l2jmobius.gameserver.phantoms.party.PhantomPartyFarmEligibility.potentialRole(keys, !weapons.isEmpty(),
			state.combat().modelKind() == ModelKind.RANGED || state.combat().modelKind() == ModelKind.MAGIC);
	}

	private org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics storedMechanics(int skillId, int skillLevel, double mp, ModelKind kind, int classId)
	{
		if (skillId == 0 || kind == ModelKind.SUMMON_PRIMARY) { return null; }
		final SkillFact fact = _progression.get().skill(new org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef(skillId, skillLevel));
		if (fact == null || fact.combatMechanics() == null || mp < fact.mpConsume() || fact.hpConsume() != 0 || fact.itemConsumeCount() != 0 || fact.chargeConsumeCount() != 0 || fact.maximumSoulConsumeCount() != 0) { return null; }
		return (kind == ModelKind.MAGIC) == (fact.combatMechanics().kind() == org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.DamageKind.MAGIC) ? org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.classBound(fact.combatMechanics(), classId) : null;
	}

	private org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics storedMechanics(PhantomBackgroundState state)
	{
		final var mechanics = storedMechanics(state.loadout().selectedSkillId(), state.loadout().selectedSkillLevel(), state.loadout().skillMpPerEncounter(), state.combat().modelKind(), state.identity().activeClassId());
		if (state.loadout().selectedSkillId() > 0 && state.combat().modelKind() != ModelKind.SUMMON_PRIMARY && mechanics == null)
		{ throw new FarmInputRejected(FarmInputFailure.AUTHORITY_STALE, "farm.unsupported_skill_mechanics"); }
		return mechanics;
	}

	private org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics farmMechanics(PhantomBackgroundState state, Target target)
	{
		final var raw = storedMechanics(state);
		final var bound = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.targetBound(raw, state.progress().level(), target.level());
		if (raw != null && bound == null) { throw new FarmInputRejected(FarmInputFailure.TARGET_STALE, "farm.unsupported_native_level_penalty"); }
		return bound;
	}

	/** Native getters already include current equipment, passives, buffs and target-sensitive stats. */
	public static PlanningCombat nativePlanningCombat(Player player, Creature target, Skill skill)
	{
		final double mp = skill == null ? 0 : Math.max(skill.getMpInitialConsume() + skill.getMpConsume(), player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill));
		final ModelKind kind = skill != null && skill.isDamage() && skill.isMagic() ? ModelKind.MAGIC : ModelKind.MELEE;
		final CombatFacts combat = new CombatFacts(kind, player.getPAtk(target), player.getMAtk(target, skill), player.getPDef(target), player.getMDef(target, skill), player.getPAtkSpd(), player.getMAtkSpd(), Formulas.calcHpRegen(player) / 3d, Formulas.calcMpRegen(player) / 3d, 1, 1, 0, 1, 1, 1, 1);
		return new PlanningCombat(combat, new Vitals(player.getCurrentHp(), player.getMaxHp(), Math.min(player.getCurrentMp(), player.getMaxMp()), player.getMaxMp(), Math.min(player.getCurrentCp(), player.getMaxCp()), player.getMaxCp()), mp,
			skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel(), org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.classBound(org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.mechanics(skill), player.getPlayerClass().getId()), player.getPlayerClass().getId(), player.getLevel());
	}

	/** Champion HP is damage mitigation in Creature.reduceCurrentHp; maxHP alone hides it. */
	public static Target nativePlanningTarget(Creature target, boolean remainingHp)
	{
		return nativePlanningTarget(target, remainingHp, null);
	}

	/** Read attack stats in the context of the actual or at-risk recipient. */
	public static Target nativePlanningTarget(Creature target, boolean remainingHp, Creature recipient)
	{
		final double championHp = target.isChampion() ? ChampionMonstersConfig.profile(target).hp() : 1;
		final double hp = Math.max(1, remainingHp ? target.getCurrentHp() : target.getMaxHp()) * Math.max(1, championHp);
		return new Target(target.asNpc().getId(), target.getLevel(), target.isMonster() && !target.isRaid(), hp, target.getMaxMp(), target.getPAtk(recipient), target.getMAtk(recipient, null), target.getPDef(null), target.getMDef(null, null), target.getPAtkSpd(), target.getMAtkSpd(), 0, 0, List.of(), 1, (float) target.getMaxHp(),
			new PhantomBackgroundModel.CastDefense(java.util.stream.IntStream.range(0, 6).mapToObj(element -> target.getDefenseElementValue((byte) element)).toList(), target.calcStat(Stat.MAGIC_SUCCESS_RES, 1, null, null)));
	}

	/** Stock death/level loss can retain MP above the new maximum; use the native-store bound. */
	private static double canonicalNativeMp(Player player)
	{
		final double current = player.getCurrentMp();
		return player.isDead() && Double.isFinite(current) ? Math.min(current, player.getMaxMp()) : current;
	}

	/** The same native death/delevel bound as MP; never grants CP or changes the live actor. */
	private static double canonicalNativeCp(Player player)
	{
		final double current = player.getCurrentCp();
		return player.isDead() && Double.isFinite(current) ? Math.min(current, player.getMaxCp()) : current;
	}

	@Override
	public boolean matchesRuntime(Player player, PhantomBackgroundState state)
	{
		if ((player == null) || (player.getObjectId() != state.identity().characterObjectId()) || (player.getClassIndex() != state.identity().classIndex()) || (player.getActiveClass() != state.identity().activeClassId()) || (player.getRace().ordinal() != state.identity().raceOrdinal()))
		{
			return false;
		}
		return (player.getLevel() == state.progress().level()) && (player.getExp() == state.progress().experience()) && (player.getSp() == state.progress().skillPoints()) && (player.getExpBeforeDeath() == state.progress().experienceBeforeDeath()) && close(player.getCurrentHp(), state.vitals().currentHp()) && close(player.getMaxHp(), state.vitals().maximumHp()) && close(canonicalNativeMp(player), state.vitals().currentMp()) && close(player.getMaxMp(), state.vitals().maximumMp()) && close(canonicalNativeCp(player), state.vitals().currentCp()) && close(player.getMaxCp(), state.vitals().maximumCp()) && (player.getInstanceId() == state.position().instanceId()) && (player.getX() == state.position().x()) && (player.getY() == state.position().y()) && (player.getZ() == state.position().z()) && (player.getHeading() == state.position().heading());
	}

	@Override
	public FarmInput farmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal)
	{
		return farmInput(state, goal, Map.of());
	}

	@Override
	public List<Integer> ordinarySpoilSkillIds(int activeClassId)
	{
		return PhantomOrdinarySpoilEvidence.candidateSkillIds(_progression.get().capabilities(activeClassId));
	}

	@Override
	public FarmInput farmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, Map<Integer, Integer> learnedSkills)
	{
		final FarmInputAttempt attempt = tryFarmInput(state, goal, learnedSkills);
		if (attempt.successful()) { return attempt.input(); }
		if (attempt.failure() == FarmInputFailure.AUTHORITY_STALE) { throw new IllegalStateException(attempt.reason()); }
		throw new IllegalArgumentException(attempt.reason());
	}

	@Override
	public FarmInputAttempt tryFarmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, Map<Integer, Integer> learnedSkills)
	{
		try
		{
			return FarmInputAttempt.ready(currentFarmInput(state, goal, learnedSkills));
		}
		catch (FarmInputRejected exception)
		{
			return FarmInputAttempt.failed(exception._failure, exception.getMessage());
		}
		catch (RuntimeException exception)
		{
			return FarmInputAttempt.failed(FarmInputFailure.UNKNOWN, exception.getClass().getSimpleName());
		}
	}

	private FarmInput currentFarmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, Map<Integer, Integer> learnedSkills)
	{
		learnedSkills = Map.copyOf(learnedSkills);
		if (!state.hashes().equals(hashes()))
		{
			throw new FarmInputRejected(FarmInputFailure.AUTHORITY_STALE, "farm.generation_changed");
		}
		final PhantomGameKnowledgeSnapshot knowledge = _knowledge.get().snapshot();
		final PhantomTopologyAnchor anchor = _topology.get().findAnchor(goal.anchorId()).orElseThrow(() -> new FarmInputRejected(FarmInputFailure.POSITION_STALE, "farm.anchor_absent"));
		if (PhantomSsqFarmAccess.closedAnchor(anchor))
		{
			throw new FarmInputRejected(FarmInputFailure.POSITION_STALE, "farm.ssq_requires_native");
		}
		if ((anchor.point().instanceId() != 0) || !anchor.id().equals(state.position().committedAnchorId()) || !atCanonicalAnchor(state.position(), anchor))
		{
			throw new FarmInputRejected(FarmInputFailure.POSITION_STALE, "farm.position_not_canonical");
		}
		final Loadout loadout = state.loadout();
		if ((goal.shotItemId() != loadout.shotItemId()) || (goal.shotsPerEncounter() != loadout.shotsPerEncounter()) || (goal.summonNpcId() != loadout.summonNpcId()) || (goal.summonResourceItemId() != loadout.summonResourceItemId()) || (goal.summonResourcesPerEncounter() != loadout.summonResourcesPerEncounter()) || (!learnedSkills.isEmpty() && (loadout.selectedSkillId() > 0) && (learnedSkills.getOrDefault(loadout.selectedSkillId(), 0) < loadout.selectedSkillLevel())))
		{
			throw new FarmInputRejected(FarmInputFailure.RESOURCE_STALE, "farm.durable_loadout_changed");
		}
		final var npc = knowledge.npcById().get(goal.npcId());
		final NpcTemplate template = NpcData.getInstance().getTemplate(goal.npcId());
		if ((npc == null) || (template == null) || (npc.kind() != NpcKind.MONSTER) || !npc.attackable() || !npc.targetable() || (npc.level() != template.getLevel()))
		{
			throw new FarmInputRejected(FarmInputFailure.TARGET_STALE, "farm.target_not_authoritative");
		}
		final List<SpawnAreaFact> areas = knowledge.spawnAreasByNpc().getOrDefault(goal.npcId(), List.of()).stream().filter(area -> (area.instanceId() == 0) && anchor.nodeId().equals(area.topologyNodeId())).toList();
		final long configuredAmount = areas.stream().mapToLong(SpawnAreaFact::totalConfiguredAmount).sum();
		if (configuredAmount <= 0)
		{
			throw new FarmInputRejected(FarmInputFailure.TARGET_STALE, "farm.spawn_absent");
		}
		final List<DropFact> deathFacts = knowledge.dropFactsByNpc().getOrDefault(goal.npcId(), List.of());
		final boolean spoiler = PhantomOrdinarySpoilEvidence.eligible(_progression.get().capabilities(state.identity().activeClassId()), learnedSkills);
		final List<DropFact> spoilFacts = spoiler ? knowledge.spoilFactsByNpc().getOrDefault(goal.npcId(), List.of()) : List.of();
		final List<Drop> drops = new ArrayList<>(drops(state, npc.level(), deathFacts));
		for (DropFact fact : spoilFacts)
		{
			drops.add(drop(state, npc.level(), fact, DropOrigin.ORDINARY_SPOIL, true));
		}
		if (drops.stream().map(Drop::itemId).distinct().count() > PhantomBackgroundModel.MAX_GROUND_LOSS_ITEM_IDS)
		{
			throw new FarmInputRejected(FarmInputFailure.UNSUPPORTED_LOOT, "farm.loot_evidence_bound");
		}
		final double expRate = DynamicExpRateData.getInstance().isEnabled() ? DynamicExpRateData.getInstance().getDynamicExpRate(state.progress().level()) : RatesConfig.RATE_XP;
		final double spRate = DynamicExpRateData.getInstance().isEnabled() ? DynamicExpRateData.getInstance().getDynamicSpRate(state.progress().level()) : RatesConfig.RATE_SP;
		final var monster = new Monster(template);
		try
		{
			final Target target = nativeFarmTarget(monster, npc.exp(), npc.sp(), drops);
			final Stock stock = Stock.capture();
			Tiers tiers = null;
			// Loaded standalone SpawnTable rows have no master/raid-minion ownership.
			// The matching farm area above is derived from those rows, never from live NPCs.
			if (ChampionSelectionPolicy.validFrequencies(stock.redFrequency(), stock.blueFrequency())
				&& (stock.redFrequency() > 0 || stock.blueFrequency() > 0) && template.isType("Monster")
				&& SpawnTable.getInstance().getSpawnTable().getOrDefault(goal.npcId(), Set.of()).stream()
					.anyMatch(spawn -> spawn.getInstanceId() == 0 && spawn.getAmount() > 0 && spawn.getTemplate() == template))
			{
				final Tier red = stock.redFrequency() == 0 ? null : championTier(state, monster, target, stock.red(), ChampionType.RED, deathFacts, spoilFacts, spoiler);
				final Tier blue = stock.blueFrequency() == 0 ? null : championTier(state, monster, target, stock.blue(), ChampionType.BLUE, deathFacts, spoilFacts, spoiler);
				if (red != null || blue != null)
				{
					tiers = new Tiers(stock.redFrequency(), stock.blueFrequency(), red, blue, stock);
				}
			}
			return new FarmInput(target, new RewardPolicy(RatesConfig.MONSTER_EXP_MAX_LEVEL_DIFFERENCE, expRate, spRate), deathPolicy(state), experienceTable(), levelForExperience(), anchor.nodeId(), (int) Math.clamp(configuredAmount, 1, 32), farmMechanics(state, target), tiers);
		}
		finally { monster.deleteMe(); }
	}

	private Tier championTier(PhantomBackgroundState state, Monster monster, Target normal, Settings settings, ChampionType type, List<DropFact> deathFacts, List<DropFact> spoilFacts, boolean spoiler)
	{
		final NpcTemplate template = monster.getTemplate();
		if (settings == null || !ChampionSelectionPolicy.eligible(monster.isMonster(), monster.isQuestMonster(), template.isUndying(), monster.isRaid(), monster.isMinion() || monster.isRaidMinion(), normal.level(), 0, true, settings.minimumLevel(), settings.maximumLevel(), settings.instances()))
		{
			return null;
		}
		monster.setChampionType(type);
		try
		{
			final List<Drop> drops = new ArrayList<>();
			for (DropFact fact : deathFacts)
			{
				drops.add(drop(state, normal.level(), fact, DropOrigin.ORDINARY, false, settings, type));
			}
			for (DropFact fact : spoilFacts)
			{
				drops.add(drop(state, normal.level(), fact, DropOrigin.ORDINARY_SPOIL, true, settings, type));
			}
			final List<Drop> bonus = new ArrayList<>();
			final boolean groupRewards = template.getDropGroups() != null;
			final boolean ungroupedRewards = template.getDropList() != null;
			final boolean spoilRewards = spoiler && template.getSpoilList() != null;
			final int bonusChance = normal.level() < state.progress().level() ? settings.lowerRewardChance() : settings.higherRewardChance();
			if (bonusChance > 0 && (groupRewards || ungroupedRewards || spoilRewards))
			{
				for (var reward : settings.rewards())
				{
					final ItemTemplate item = ItemData.getInstance().getTemplate(reward.getId());
					if (item == null || reward.getCount() <= 0)
					{
						return unsupportedTier(normal, type);
					}
					bonus.add(new Drop(item.getId(), -1, bonus.size(), 100, 100, reward.getCount(), reward.getCount(), 1, null,
						1, 100, item.isStackable(), item.getWeight(), dropDisposition(item), DropOrigin.ORDINARY));
				}
			}
			if (java.util.stream.Stream.concat(drops.stream(), bonus.stream()).map(Drop::itemId).distinct().count() > PhantomBackgroundModel.MAX_GROUND_LOSS_ITEM_IDS)
			{
				return unsupportedTier(normal, type);
			}
			final Target scalar = nativeFarmTarget(monster, normal.baseExperience(), normal.baseSkillPoints(), drops);
			// Stock HP is a damage divisor. Regen ticks must be converted to that same effective scale.
			final double hpScale = settings.hp() == 0 ? 1 : settings.hp();
			final Target target = new Target(scalar.npcId(), scalar.level(), scalar.normalMonster(), scalar.vitalityMaximumHp() * hpScale, scalar.maximumMp(),
				scalar.physicalOffense(), scalar.magicOffense(), scalar.physicalDefense(), scalar.magicDefense(), scalar.attackSpeed(), scalar.castSpeed(),
				scalar.baseExperience(), scalar.baseSkillPoints(), scalar.drops(), scalar.maximumRandomDropOccurrences(), scalar.vitalityMaximumHp(), scalar.castDefense());
			return new Tier(type, target, Formulas.calcHpRegen(monster) * hpScale, template.getBaseHpMax(), settings.expSp(),
				settings.vitality(), bonus, settings.lowerRewardChance(), settings.higherRewardChance(),
				groupRewards, ungroupedRewards, spoilRewards);
		}
		catch (IllegalArgumentException failure)
		{
			return unsupportedTier(normal, type);
		}
		finally { monster.setChampionType(ChampionType.NORMAL); }
	}

	private static Tier unsupportedTier(Target normal, ChampionType type)
	{
		// It is still a legal categorical opportunity, but its unsupported rewards
		// make it an avoidance, never a reroll or a normal-monster payout.
		return new Tier(type, null, 0, normal.vitalityMaximumHp(), 0, false, List.of(), 0, 0, false, false, false);
	}

    /** Stock passive NPC stat projection, without spawn or World admission; only scalars reach the model. */
    private static Target nativeFarmTarget(NpcTemplate template, double experience, double sp, List<Drop> drops)
    {
        final var monster = new Monster(template);
        try
        {
			return nativeFarmTarget(monster, experience, sp, drops);
        }
        finally { monster.deleteMe(); }
    }

	private static Target nativeFarmTarget(Monster monster, double experience, double sp, List<Drop> drops)
	{
		if (World.getInstance().findObject(monster.getObjectId()) != null) { throw new FarmInputRejected(FarmInputFailure.TARGET_STALE, "farm.native_scalar_world_admission"); }
		final float hp = (float) monster.getMaxHp();
		if (!Float.isFinite(hp) || hp <= 0) { throw new FarmInputRejected(FarmInputFailure.TARGET_STALE, "farm.native_scalar_hp"); }
		final Target facts = nativePlanningTarget(monster, false);
		return new Target(facts.npcId(), facts.level(), facts.normalMonster(), facts.maximumHp(), facts.maximumMp(), facts.physicalOffense(), facts.magicOffense(), facts.physicalDefense(), facts.magicDefense(), facts.attackSpeed(), facts.castSpeed(), experience, sp, drops, RatesConfig.DROP_MAX_OCCURRENCES_NORMAL, hp, facts.castDefense());
	}

	@Override
	public FarmInput acquisitionInput(PhantomBackgroundState state, Source source)
	{
		return acquisitionInput(state, source, Map.of());
	}

	@Override
	public FarmInput acquisitionInput(PhantomBackgroundState state, Source source, Map<Integer, Integer> learnedSkills)
	{
		learnedSkills = Map.copyOf(learnedSkills);
		final boolean ordinaryAcquisition = (source.method() == Method.DEATH_DROP) || (source.method() == Method.SPOIL_SWEEP);
		final boolean specializedAcquisition = (source.method() == Method.MANOR_CROP) || (source.method() == Method.QUEST_COLLECTION);
		if (!state.hashes().equals(hashes()) || (source.instanceId() != 0) || (source.itemId() <= 0) || (!ordinaryAcquisition && !specializedAcquisition))
		{
			throw new IllegalStateException("Acquisition background authority generation or source is invalid.");
		}
		final PhantomGameKnowledgeSnapshot knowledge = _knowledge.get().snapshot();
		final PhantomTopologyAnchor anchor = _topology.get().findAnchor(source.anchorId()).orElseThrow(() -> new IllegalArgumentException("Acquisition source anchor is absent."));
		if (!anchor.nodeId().equals(source.topologyNodeId()) || !anchor.id().equals(state.position().committedAnchorId()) || !atCanonicalAnchor(state.position(), anchor))
		{
			throw new IllegalArgumentException("Acquisition background source is not at the committed anchor.");
		}
		final var npc = knowledge.npcById().get(source.npcId());
		final NpcTemplate template = NpcData.getInstance().getTemplate(source.npcId());
		if ((npc == null) || (template == null) || (npc.kind() != NpcKind.MONSTER) || !npc.attackable() || !npc.targetable() || (npc.level() != template.getLevel()))
		{
			throw new IllegalArgumentException("Acquisition source is not an authoritative normal monster.");
		}
		final boolean spawned = knowledge.spawnAreasByNpc().getOrDefault(source.npcId(), List.of()).stream().anyMatch(area -> (area.instanceId() == 0) && source.topologyNodeId().equals(area.topologyNodeId()) && (area.totalConfiguredAmount() > 0));
		if (!spawned)
		{
			throw new IllegalArgumentException("Acquisition source has no authoritative spawn at its anchor.");
		}
		final DropSourceKind expectedKind = source.method() == Method.DEATH_DROP ? DropSourceKind.DEATH_DROP : DropSourceKind.SPOIL;
		final List<DropFact> selectedFacts = source.method() == Method.DEATH_DROP ? knowledge.dropFactsByNpc().getOrDefault(source.npcId(), List.of()) : source.method() == Method.SPOIL_SWEEP ? knowledge.spoilFactsByNpc().getOrDefault(source.npcId(), List.of()) : List.of();
		final DropFact selected = ordinaryAcquisition ? selectedFacts.stream().filter(fact -> (fact.itemId() == source.itemId()) && (fact.sourceKind() == expectedKind) && fact.stableKey().equals(source.factKey())).findFirst().orElseThrow(() -> new IllegalArgumentException("Acquisition source fact is stale.")) : null;
		if ((source.method() == Method.SPOIL_SWEEP) && !durableSpoilEligible(state, source, learnedSkills))
		{
			throw new IllegalArgumentException("Durable acquisition spoil capability evidence is absent.");
		}
		final List<Drop> result = new ArrayList<>();
		for (DropFact fact : knowledge.dropFactsByNpc().getOrDefault(source.npcId(), List.of()))
		{
			final DropOrigin origin = (source.method() == Method.DEATH_DROP) && fact.stableKey().equals(selected.stableKey()) ? DropOrigin.ACQUISITION_TARGET : DropOrigin.INCIDENTAL_DEATH_DROP;
			result.add(drop(state, npc.level(), fact, origin, false));
		}
		if (source.method() == Method.SPOIL_SWEEP)
		{
			result.add(drop(state, npc.level(), selected, DropOrigin.ACQUISITION_TARGET, true));
		}
		final Target target = nativeFarmTarget(template, npc.exp(), npc.sp(), result);
		final double expRate = DynamicExpRateData.getInstance().isEnabled() ? DynamicExpRateData.getInstance().getDynamicExpRate(state.progress().level()) : RatesConfig.RATE_XP;
		final double spRate = DynamicExpRateData.getInstance().isEnabled() ? DynamicExpRateData.getInstance().getDynamicSpRate(state.progress().level()) : RatesConfig.RATE_SP;
		final long configuredAmount = knowledge.spawnAreasByNpc().getOrDefault(source.npcId(), List.of()).stream().filter(area -> source.topologyNodeId().equals(area.topologyNodeId())).mapToLong(SpawnAreaFact::totalConfiguredAmount).sum();
		return new FarmInput(target, new RewardPolicy(RatesConfig.MONSTER_EXP_MAX_LEVEL_DIFFERENCE, expRate, spRate), deathPolicy(state), experienceTable(), levelForExperience(), source.topologyNodeId(), (int) Math.clamp(configuredAmount, 1, 32), farmMechanics(state, target));
	}

    @Override public long topologyGeneration() { return _topology.get().snapshot().generation(); }

	@Override
	public boolean offscreenOutdoorCandidate(PhantomTopologyQuery topology, String sourceAnchorId,
		org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.TargetFact target, String destinationAnchorId)
	{
		return offscreenOutdoorRejection(topology, sourceAnchorId, target, destinationAnchorId).isEmpty();
	}

	@Override
	public String offscreenOutdoorRejection(PhantomTopologyQuery topology, String sourceAnchorId,
		org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.TargetFact target, String destinationAnchorId)
	{
		final long zoneGeneration = offscreenAdmissionGeneration();
		if (zoneGeneration < 0) { return "native.zones.unavailable"; }
		if (!PhantomOffscreenOutdoorTravel.sourceBacked(topology, sourceAnchorId, target, destinationAnchorId)) { return "topology.not_public_outdoor"; }
		for (String id : List.of(sourceAnchorId, destinationAnchorId))
		{
			final var anchor = topology.findAnchor(id).orElseThrow();
			final var nativePosition = canonicalCommittedAnchorPosition(anchor, 0).orElse(null);
			if (nativePosition == null) { return "native.anchor.unverified"; }
			final boolean destination = id.equals(destinationAnchorId);
			final String rejected = offscreenNativePointRejection(nativePosition, destination);
			if (!rejected.isEmpty()) { return (destination ? "destination." : "source.") + rejected; }
			if (destination)
			{
				final String stock = PhantomOffscreenOutdoorTravel.stockRejection(topology, id, target.npc().npcId(),
					_knowledge.get().snapshot().spawnFactsByNpc().getOrDefault(target.npc().npcId(), List.of()),
					new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(nativePosition.x(), nativePosition.y(), nativePosition.z(), 0));
				if (!stock.isEmpty()) { return stock; }
			}
		}
		return zoneGeneration == offscreenAdmissionGeneration() ? "" : "native.zones.changed";
	}

	@Override public long offscreenAdmissionGeneration() { return ZoneManager.getInstance().loadedGeneration(); }

	private static String offscreenNativePointRejection(Position point, boolean destination)
	{
		final var geo = GeoEngine.getInstance();
		if (point.instanceId() != 0 || !geo.hasGeo(point.x(), point.y()) || geo.getHeight(point.x(), point.y(), point.z()) != point.z()
			|| geo.getHeight(point.x(), point.y(), 32767) != point.z()) { return "native.geo.not_surface"; }
		if (!geo.checkNearestNswe(GeoEngine.getGeoX(point.x()), GeoEngine.getGeoY(point.y()), point.z(), Cell.NSWE_ALL))
		{ return "native.geo.obstructed"; }
		final var zones = ZoneManager.getInstance().getLoadedZones(point.x(), point.y(), point.z());
		return zones.isEmpty() ? "native.zones.unavailable" : PhantomOffscreenOutdoorTravel.zoneRejection(zones.get(), destination);
	}

	@Override
	public Optional<Position> offscreenDestination(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal)
	{
		return _topology.get().findAnchor(goal.anchorId()).flatMap(anchor -> canonicalCommittedAnchorPosition(anchor, state.position().heading()));
	}

	@Override
	public TravelAdvance advanceOffscreenTravel(PhantomBackgroundState state, PhantomGoal goal, PhantomBackgroundOperationKey key,
		long elapsedBudgetMillis, PhantomBackgroundSimulationPolicy policy)
	{
		final var denied = unchanged(Status.NO_ROUTE, state, "offscreen-outdoor");
		if (!PhantomOffscreenOutdoorTravel.pending(goal) || policy == null || !policy.rulesFingerprint().equals(configuredSimulationFingerprint())
			|| !policy.permits(PhantomBackgroundSimulationPolicy.Operation.TRAVEL, configuredSimulationFingerprint()) || !state.hashes().equals(hashes())
			|| key.goalId() != goal.goalId() || key.goalRevision() != goal.revision()) { return denied; }
		final var spec = PhantomBackgroundGoalSpec.parse(goal);
		final var topology = _topology.get();
		final var source = topology.findAnchor(state.position().committedAnchorId()).orElse(null);
		final var destination = topology.findAnchor(spec.anchorId()).orElse(null);
		final var knowledge = _knowledge.get().snapshot();
		final var npc = knowledge.npcById().get(spec.npcId());
		if (source == null || destination == null || npc == null || key.targetNpcId() != spec.npcId()
			|| spec.shotItemId() > 0 && state.inventory().itemCount(spec.shotItemId()) < spec.shotsPerEncounter()
			|| spec.summonResourceItemId() > 0 && state.inventory().itemCount(spec.summonResourceItemId()) < spec.summonResourcesPerEncounter()
			|| npc.level() < Math.max(1, state.progress().level() - 10) || npc.level() > state.progress().level() + 2
			|| !viableTarget(PlanningCombat.from(state), spec.npcId())
			|| travelQuery(topology).route(source.id(), destination.id()).isPresent()) { return denied; }
		final var areas = knowledge.spawnAreasByNpc().getOrDefault(spec.npcId(), List.of()).stream()
			.filter(area -> destination.nodeId().equals(area.topologyNodeId())).limit(64).toList();
		final var target = new org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.TargetFact(npc, areas.size(),
			areas.stream().map(org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnAreaSummary::from).toList(), false);
		final var position = canonicalCommittedAnchorPosition(destination, state.position().heading()).orElse(null);
		if (!offscreenOutdoorCandidate(topology, source.id(), target, destination.id()) || position == null
			|| !atCanonicalAnchor(state.position(), source) || !uniquelyIdentifiesAnchor(topology, state.position(), source.id())
			|| !uniquelyIdentifiesAnchor(topology, position, destination.id())
			|| !offscreenNativePointRejection(state.position(), false).isEmpty()
			|| !GeoEngine.getInstance().hasGeo(state.position().x(), state.position().y())
			|| GeoEngine.getInstance().getHeight(state.position().x(), state.position().y(), state.position().z()) != state.position().z()) { return denied; }
		return PhantomOffscreenOutdoorTravel.advance(state, position, key, elapsedBudgetMillis, policy);
	}
    @Override public boolean canFarmAt(Position position, PhantomBackgroundGoalSpec goal)
    {
        final var anchor = _topology.get().findAnchor(goal.anchorId()).orElse(null);
        return anchor != null && anchor.role() == PhantomTopologyAnchorRole.FARMING && !PhantomSsqFarmAccess.closedAnchor(anchor) && atCanonicalAnchor(position, anchor);
    }

	@Override
	public boolean canRestAt(Position position, PhantomBackgroundGoalSpec goal)
	{
		return canFarmAt(position, goal) && ZoneManager.getInstance().getLoadedZones(position.x(), position.y(), position.z())
			.filter(zones -> PhantomOffscreenOutdoorTravel.zoneRejection(zones, true).isEmpty()).isPresent();
	}

    @Override
    public TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis, long logicalEpochMinute, PhantomBackgroundSimulationPolicy policy)
    {
        if (policy == null) { return advanceTravel(state, goal, elapsedBudgetMillis, logicalEpochMinute); }
        if (!policy.permits(PhantomBackgroundSimulationPolicy.Operation.TRAVEL, configuredSimulationFingerprint())
            || elapsedBudgetMillis < 1 || elapsedBudgetMillis > policy.maximumBatchMillis() || !state.hashes().equals(hashes()))
        { return unchanged(Status.NO_ROUTE, state, ""); }
        final var topology = _topology.get();
        final var current = topology.findAnchor(state.position().committedAnchorId()).orElse(null);
        final var arrival = topology.findAnchor(goal.anchorId()).orElse(null);
        if (arrival == null || current == null || state.position().instanceId() != 0 || arrival.role() != PhantomTopologyAnchorRole.FARMING)
        { return unchanged(Status.NO_ROUTE, state, ""); }
        if (atCanonicalAnchor(state.position(), arrival)) { return unchanged(Status.AT_DESTINATION, state, ""); }
        if (atCanonicalAnchor(state.position(), current) && !current.id().equals(arrival.id()))
        { return advanceTravel(state, goal, elapsedBudgetMillis, logicalEpochMinute); }
        final var currentTarget = canonicalCommittedAnchorPosition(current, state.position().heading()).orElse(null);
        final var finalTarget = canonicalCommittedAnchorPosition(arrival, state.position().heading()).orElse(null);
        return localReturn(state.position(), state.clock(), currentTarget, finalTarget, elapsedBudgetMillis, policy,
            target -> dryStoredPath(state.position(), target) && atCanonicalAnchor(target, current));
    }
    /** Scalar continuation only; the caller supplies the unchanged native dry-path proof. */
    static TravelAdvance localReturn(Position before, Clock clock, Position currentTarget, Position finalTarget, long elapsedBudgetMillis,
        PhantomBackgroundSimulationPolicy policy, java.util.function.Predicate<Position> lawfulTarget)
    {
        // An off-anchor native departure must first rejoin its committed route.
        // The final farm stays an intent; this return cannot award its position.
        final var target = currentTarget == null || finalTarget == null ? null
            : currentTarget.committedAnchorId().equals(finalTarget.committedAnchorId()) ? finalTarget : currentTarget;
        if (target == null || !lawfulTarget.test(target))
        { return new TravelAdvance(Status.NO_ROUTE, before, clock, "local-return"); }
        final long total = Math.max(1, (long) Math.ceil(Math.hypot((long) target.x() - before.x(), (long) target.y() - before.y()) * 1000 / policy.runSpeed()));
        if (total > policy.maximumBatchMillis() || clock.residualTravelMillis() > total)
        { return new TravelAdvance(Status.NO_ROUTE, before, clock, "local-return"); }
        final long remaining = clock.residualTravelMillis() == 0 ? total : clock.residualTravelMillis();
        if (remaining > elapsedBudgetMillis)
        { return new TravelAdvance(Status.PARTIAL, before, new Clock(clock.rngState(), remaining - elapsedBudgetMillis, clock.residualEncounterMillis()), "local-return"); }
        return new TravelAdvance(Status.ARRIVED, target, new Clock(clock.rngState(), 0, clock.residualEncounterMillis()), "local-return");
    }
    /** The same stock height, water and bidirectional movement guards as native local travel. */
    private static boolean dryStoredPath(Position from, Position to)
    {
        final double distance = Math.hypot((long) to.x() - from.x(), (long) to.y() - from.y());
        if (from.instanceId() != 0 || to.instanceId() != 0 || distance > 4096) { return false; }
        final var geo = GeoEngine.getInstance();
        if (!geo.hasGeo(from.x(), from.y()) || geo.getHeight(from.x(), from.y(), from.z()) != from.z()) { return false; }
        final var cells = new org.l2jmobius.gameserver.geoengine.util.GridLineIterator2D(GeoEngine.getGeoX(from.x()), GeoEngine.getGeoY(from.y()), GeoEngine.getGeoX(to.x()), GeoEngine.getGeoY(to.y()));
        int z = from.z();
        while (cells.next())
        {
            final int x = GeoEngine.getWorldX(cells.x()), y = GeoEngine.getWorldY(cells.y());
            if (!geo.hasGeo(x, y)) { return false; }
            z = geo.getHeight(x, y, z);
            if (z != geo.getHeight(x, y, z) || ZoneManager.getInstance().getZone(x, y, z, WaterZone.class) != null) { return false; }
        }
        final int count = Math.max(1, (int) Math.ceil(distance / 100));
        int px = from.x(), py = from.y(), pz = from.z();
        for (int i = 1; i <= count; i++)
        {
            final int x = from.x() + (int) Math.round(((long) to.x() - from.x()) * (double) i / count);
            final int y = from.y() + (int) Math.round(((long) to.y() - from.y()) * (double) i / count);
            if (!geo.hasGeo(x, y)) { return false; }
            z = geo.getHeight(x, y, pz);
            if (Math.abs((long) z - pz) > 200 || z != geo.getHeight(x, y, z)
                || ZoneManager.getInstance().getZone(x, y, z, WaterZone.class) != null
                || !geo.canMoveToTarget(px, py, pz, x, y, z, 0) || !geo.canMoveToTarget(x, y, z, px, py, pz, 0)) { return false; }
            px = x; py = y; pz = z;
        }
        return pz == to.z() && ZoneManager.getInstance().getZone(from.x(), from.y(), from.z(), WaterZone.class) == null;
    }
	@Override
	public TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis)
	{
		return advanceTravel(state, goal.anchorId(), elapsedBudgetMillis, -1, true);
	}

	@Override
	public TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis, long logicalEpochMinute)
	{
		return advanceTravel(state, goal.anchorId(), elapsedBudgetMillis, logicalEpochMinute, true);
	}

	@Override
	public TravelAdvance advanceAcquisitionTravel(PhantomBackgroundState state, Source source, long elapsedBudgetMillis)
	{
		return advanceTravel(state, source.anchorId(), elapsedBudgetMillis, 0, false);
	}

	private TravelAdvance advanceTravel(PhantomBackgroundState state, String destinationAnchorId, long elapsedBudgetMillis, long logicalEpochMinute, boolean allowGatekeeper)
	{
		if ((elapsedBudgetMillis <= 0) || (elapsedBudgetMillis > MAX_TRAVEL_BUDGET_MILLIS))
		{
			throw new IllegalArgumentException("Invalid background travel budget.");
		}
		final PhantomTopologyQuery topology = _topology.get();
		if (!state.hashes().equals(hashes()))
		{
			return unchanged(Status.NO_ROUTE, state, "");
		}
		if (state.position().committedAnchorId().equals(destinationAnchorId))
		{
			return unchanged(Status.AT_DESTINATION, state, "");
		}
		final List<PhantomNormalGatekeeperTravel.Step> route = (allowGatekeeper ? travelQuery(topology) : PhantomNormalGatekeeperTravel.empty(topology)).route(state.position().committedAnchorId(), destinationAnchorId).orElse(null);
		if ((route == null) || route.isEmpty())
		{
			return unchanged(Status.NO_ROUTE, state, "");
		}
		final PhantomNormalGatekeeperTravel.Step first = route.getFirst();
		final String edgeId = first.id();
		if (first.type() == PhantomNormalGatekeeperTravel.Type.NORMAL_GATEKEEPER)
		{
			return advanceGatekeeper(state, first, topology, elapsedBudgetMillis, logicalEpochMinute);
		}
		final PhantomTopologyEdge edge = topology.snapshot().edgeById().get(edgeId);
		if ((edge == null) || !edge.backgroundEligible())
		{
			return unchanged(Status.EDGE_NOT_ELIGIBLE, state, edgeId);
		}
		if (!topology.isTraversable(edgeId))
		{
			return unchanged(Status.EDGE_CLOSED, state, edgeId);
		}
		final PhantomTopologyAnchor current = topology.findAnchor(state.position().committedAnchorId()).orElse(null);
		if (current == null)
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, edgeId);
		}
		if (!atCanonicalAnchor(state.position(), current))
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, edgeId);
		}
		final String departureAnchor;
		final String arrivalAnchor;
		if (edge.fromNodeId().equals(current.nodeId()))
		{
			departureAnchor = edge.fromAnchorId();
			arrivalAnchor = edge.toAnchorId();
		}
		else if (edge.bidirectional() && edge.toNodeId().equals(current.nodeId()))
		{
			departureAnchor = edge.toAnchorId();
			arrivalAnchor = edge.fromAnchorId();
		}
		else
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, edgeId);
		}
		if (!current.id().equals(departureAnchor) || (arrivalAnchor == null))
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, edgeId);
		}
		final PhantomTopologyAnchor arrival = topology.findAnchor(arrivalAnchor).orElse(null);
		if ((arrival == null) || (arrival.point().instanceId() != 0))
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, edgeId);
		}
		final Optional<Position> canonicalArrival = canonicalCommittedAnchorPosition(arrival, state.position().heading());
		if (canonicalArrival.isEmpty())
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, edgeId);
		}
		final long remaining = state.clock().residualTravelMillis() == 0 ? edge.baseTravelMillis() : state.clock().residualTravelMillis();
		if (remaining > elapsedBudgetMillis)
		{
			return new TravelAdvance(Status.PARTIAL, state.position(), new Clock(state.clock().rngState(), remaining - elapsedBudgetMillis, state.clock().residualEncounterMillis()), edgeId);
		}
		return new TravelAdvance(Status.ARRIVED, canonicalArrival.get(), new Clock(state.clock().rngState(), 0, state.clock().residualEncounterMillis()), edgeId);
	}

	private TravelAdvance advanceGatekeeper(PhantomBackgroundState state, PhantomNormalGatekeeperTravel.Step step, PhantomTopologyQuery topology, long budgetMillis, long logicalEpochMinute)
	{
		final PhantomNormalGatekeeperTravel.Leg leg = step.gatekeeper();
		final PhantomTopologyAnchor current = topology.findAnchor(step.fromAnchorId()).orElse(null);
		final PhantomTopologyAnchor arrival = topology.findAnchor(step.toAnchorId()).orElse(null);
		if ((current == null) || (arrival == null) || !atCanonicalAnchor(state.position(), current) || (state.position().instanceId() != 0))
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, step.id());
		}
		if ((leg == null) || (logicalEpochMinute < 0) || !PhantomNormalGatekeeperTravel.matchesNative(leg) || !gatekeeperConditions(leg))
		{
			return unchanged(Status.UNSUPPORTED_CONDITION, state, step.id());
		}
		final Optional<Position> position = canonicalCommittedAnchorPosition(arrival, state.position().heading());
		if (position.isEmpty())
		{
			return unchanged(Status.ANCHOR_MISMATCH, state, step.id());
		}
		final long remaining = state.clock().residualTravelMillis() == 0 ? leg.travelMillis() : state.clock().residualTravelMillis();
		if (remaining > budgetMillis)
		{
			return new TravelAdvance(Status.PARTIAL, state.position(), new Clock(state.clock().rngState(), remaining - budgetMillis, state.clock().residualEncounterMillis()), step.id());
		}
		final long fee = PhantomNormalGatekeeperTravel.phantomFee(leg, state.identity().classIndex(), state.progress().level(), logicalEpochMinute);
		if (fee > state.inventory().itemCount(Inventory.ADENA_ID))
		{
			return unchanged(Status.INSUFFICIENT_ADENA, state, step.id());
		}
		return new TravelAdvance(Status.ARRIVED, position.get(), new Clock(state.clock().rngState(), 0, state.clock().residualEncounterMillis()), step.id(), fee);
	}

	private static boolean gatekeeperConditions(PhantomNormalGatekeeperTravel.Leg leg)
	{
		if (PlayerConfig.TELEPORT_WHILE_SIEGE_IN_PROGRESS)
		{
			return true;
		}
		final var town = TownManager.getTown(leg.sourceX(), leg.sourceY(), leg.sourceZ());
		if (town == null)
		{
			return false;
		}
		final var castle = CastleManager.getInstance().getCastleById(town.getTaxById());
		return (castle != null) && !castle.getSiege().isInProgress() && PhantomNormalGatekeeperTravel.destinationCastlesAvailable(leg.destinationCastleIds(), castleId ->
		{
			final var destinationCastle = CastleManager.getInstance().getCastleById(castleId);
			return (destinationCastle != null) && (destinationCastle.getSiege() != null) && !destinationCastle.getSiege().isInProgress();
		});
	}

	@Override
	public boolean nativeIngressPositionKnown(PhantomTopologyAnchor anchor, int heading)
	{
		return canonicalCommittedAnchorPosition(anchor, heading).isPresent();
	}

	@Override
	public Optional<Position> canonicalRecoveryPosition(int x, int y, int z, int instanceId, int heading)
	{
		if (instanceId != 0)
		{
			return Optional.empty();
		}
		final MapRegionData mapRegions = MapRegionData.getInstance();
		final int mapRegionLocId = mapRegions.getMapRegionLocId(x, y);
		if (mapRegionLocId == 0)
		{
			return Optional.empty();
		}
		final PhantomTopologyQuery topology = _topology.get();
		final PhantomTopologyPoint town = new PhantomTopologyPoint(x, y, z, instanceId);
		for (PhantomTopologyAnchorRole role : List.of(PhantomTopologyAnchorRole.RESPAWN, PhantomTopologyAnchorRole.CITY_CENTER, PhantomTopologyAnchorRole.ROUTE))
		{
			for (PhantomTopologyAnchor anchor : topology.nearestAnchors(town, role, 64, MAX_RECOVERY_ANCHOR_DISTANCE))
			{
				if (mapRegions.getMapRegionLocId(anchor.point().x(), anchor.point().y()) != mapRegionLocId)
				{
					continue;
				}
				final Optional<Position> canonical = canonicalCommittedAnchorPosition(anchor, heading);
				if (canonical.isPresent() && uniquelyIdentifiesAnchor(topology, canonical.get(), anchor.id()))
				{
					return canonical;
				}
			}
		}
		return Optional.empty();
	}

	private static boolean uniquelyIdentifiesAnchor(PhantomTopologyQuery topology, Position position, String expectedAnchorId)
	{
		String matchedAnchorId = null;
		for (PhantomTopologyAnchor anchor : topology.snapshot().anchors())
		{
			final Optional<Position> canonical = canonicalCommittedAnchorPosition(anchor, position.heading());
			if (canonical.isEmpty() || !atNativeAnchorPosition(position.x(), position.y(), position.z(), position.instanceId(), canonical.get(), anchor))
			{
				continue;
			}
			if (matchedAnchorId != null)
			{
				return false;
			}
			matchedAnchorId = anchor.id();
		}
		return expectedAnchorId.equals(matchedAnchorId);
	}

	public static Optional<Position> canonicalCommittedAnchorPosition(PhantomTopologyAnchor anchor, int heading)
	{
		Objects.requireNonNull(anchor, "anchor");
		final PhantomTopologyPoint point = anchor.point();
		final GeoEngine geoEngine = GeoEngine.getInstance();
		return canonicalCommittedAnchorPosition(anchor, heading, z -> geoEngine.getHeight(point.x(), point.y(), z), () -> nativeGatekeeperAnchor(anchor));
	}

	private static Optional<Position> canonicalCommittedAnchorPosition(PhantomTopologyAnchor anchor, int heading, IntUnaryOperator heightResolver)
	{
		return canonicalCommittedAnchorPosition(anchor, heading, heightResolver, () -> false);
	}

	static Optional<Position> canonicalCommittedAnchorPosition(PhantomTopologyAnchor anchor, int heading, IntUnaryOperator heightResolver, java.util.function.BooleanSupplier nativeGatekeeperProof)
	{
		Objects.requireNonNull(anchor, "anchor");
		Objects.requireNonNull(heightResolver, "heightResolver");
		final PhantomTopologyPoint point = anchor.point();
		if (point.instanceId() != 0)
		{
			return Optional.empty();
		}
		final int x = point.x();
		final int y = point.y();
		final int normalizedZ = heightResolver.applyAsInt(point.z());
		if (normalizedZ != heightResolver.applyAsInt(point.z()))
		{
			return Optional.empty();
		}
		if (Math.abs((long) normalizedZ - point.z()) > anchor.validationTolerance()
			&& !(anchor.role() == PhantomTopologyAnchorRole.GATEKEEPER && anchor.npcId() != null && anchor.validationTolerance() == 0 && nativeGatekeeperProof.getAsBoolean()))
		{
			return Optional.empty();
		}
		final int restoredZ = heightResolver.applyAsInt(normalizedZ);
		if (restoredZ != normalizedZ)
		{
			return Optional.empty();
		}
		return Optional.of(new Position(0, x, y, normalizedZ, heading, anchor.id()));
	}

	private static boolean nativeGatekeeperAnchor(PhantomTopologyAnchor anchor)
	{
		final var point = anchor.point();
		final var geo = GeoEngine.getInstance();
		if (point.instanceId() != 0 || !geo.hasGeo(point.x(), point.y())) { return false; }
		final var region = World.getInstance().getRegion(point.x(), point.y(), point.z());
		if (region == null) { return false; }
		for (var object : region.getVisibleObjects())
		{
			if (object instanceof org.l2jmobius.gameserver.model.actor.instance.Teleporter npc && npc.getId() == anchor.npcId()
				&& npc.getInstanceId() == 0 && !npc.isAlikeDead() && World.getInstance().findObject(npc.getObjectId()) == npc)
			{
				final var spawn = npc.getSpawn();
				// Stock non-monster NPCs retain their exact raw spawn Z; Geo canonicalizes only the stored anchor.
				if (spawn != null && spawn.getId() == npc.getId() && spawn.getX() == point.x() && spawn.getY() == point.y() && spawn.getZ() == point.z()
					&& npc.getX() == point.x() && npc.getY() == point.y() && npc.getZ() == point.z()) { return true; }
			}
		}
		return false;
	}

	@Override
	public List<AutoGetSkill> autoGetSkills(Identity identity, int level)
	{
		final PlayerClass playerClass = PlayerClass.getPlayerClass(identity.activeClassId());
		if (playerClass == null)
		{
			throw new IllegalArgumentException("Unknown active class for auto-get reconciliation.");
		}
		final Race race = Race.values()[identity.raceOrdinal()];
		final Map<Integer, Integer> levels = new HashMap<>();
		for (SkillLearn skill : SkillTreeData.getInstance().getCompleteClassSkillTree(playerClass).values())
		{
			if (skill.isAutoGet() && (skill.getGetLevel() <= level) && (skill.getRaces().isEmpty() || skill.getRaces().contains(race)))
			{
				levels.merge(skill.getSkillId(), skill.getSkillLevel(), Math::max);
			}
		}
		return levels.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> new AutoGetSkill(entry.getKey(), entry.getValue())).toList();
	}

	private List<AutoGetSkill> persistenceAutoGetSkills(Identity identity, Player player, PhantomBackgroundState previous, boolean nativePersistence)
	{
		final var floor = autoGetSkills(identity, player.getLevel());
		if (nativePersistence && previous != null && previous.identity().equals(identity)) { return previous.retainAutoGetRanks(floor); }
		final var owner = player.getNativeWorkOwner();
		if (!nativePersistence || previous != null || !player.isDead() || identity.classIndex() != 0 || !player.hasHeadlessOutboundSession() || owner == null || owner.player() != player || !owner.isCurrent() || !owner.sealed()
			|| World.getInstance().getPlayer(player.getObjectId()) != player || World.getInstance().findObject(player.getObjectId()) != player || player.getExpBeforeDeath() <= player.getExp()
			|| levelForExperience().levelFor(player.getExp()) != player.getLevel() || levelForExperience().levelFor(player.getExpBeforeDeath()) != player.getLevel() + 1) { return floor; }
		final Map<Integer, Integer> observed = new HashMap<>();
		for (var skill : floor) { final var known = player.getKnownSkill(skill.skillId()); if (known != null) { observed.put(skill.skillId(), known.getLevel()); } }
		return PhantomBackgroundState.retainObservedAutoGetRanks(floor, autoGetSkills(identity, player.getLevel() + 1), observed);
	}

	private Capability capability(Player player, PhantomBackgroundGoalSpec goal)
	{
		return capability(player, goal, false);
	}

	private Capability capability(Player player, PhantomBackgroundGoalSpec goal, boolean preserveDepletedSkill)
	{
		final PhantomProgressionCatalog catalog = _progression.get();
		if (goal == null || goal.summonNpcId() == 0)
		{
			Skill selected = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.offensiveSkill(player, null);
			if (selected == null && preserveDepletedSkill)
			{
				final Skill prepared = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.preparationSkill(player, null);
				if (prepared != null && !player.isSkillDisabled(prepared))
				{
					final int cost = Math.max(prepared.getMpInitialConsume() + prepared.getMpConsume(),
						player.getStat().getMpInitialConsume(prepared) + player.getStat().getMpConsume(prepared));
					if (player.getCurrentMp() < cost && cost <= player.getStat().getMaxRecoverableMp()) { selected = prepared; }
				}
			}
			if (selected == null) { return new Capability(ModelKind.MELEE, 0, 0, 0, 0, 0, null, null); }
			final ModelKind kind = selected.isMagic() ? ModelKind.MAGIC : ModelKind.MELEE;
			final int mp = Math.max(selected.getMpInitialConsume() + selected.getMpConsume(), player.getStat().getMpInitialConsume(selected) + player.getStat().getMpConsume(selected));
			final var mechanics = storedMechanics(selected.getId(), selected.getLevel(), mp, kind, player.getPlayerClass().getId());
			if (mechanics == null || !mechanics.equals(org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.classBound(org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.mechanics(selected), player.getPlayerClass().getId())))
			{ return new Capability(ModelKind.MELEE, 0, 0, 0, 0, 0, null, null); } // Unsupported/unattested rank cannot abort the native store or claim MAGIC.
			return new Capability(kind, selected.getId(), selected.getLevel(), mp, 0, 0, null, null);
		}
		final List<CapabilityRule> rules = catalog.capabilities(player.getActiveClass()).stream().filter(rule -> supportedCapability(rule.capabilityKey())).sorted(Comparator.comparingInt(CapabilityRule::rank).reversed().thenComparing(CapabilityRule::stableKey)).toList();
		final Map<String, Boolean> equippedFamilies = new HashMap<>();
		player.getInventory().getPaperdollItems().forEach(item ->
		{
			final var equipment = catalog.equipment(item.getId());
			if (equipment != null)
			{
				equippedFamilies.put(equipment.family(), true);
			}
		});
		for (CapabilityRule rule : rules)
		{
			final Skill known = player.getKnownSkill(rule.actionSkill().skillId());
			final SkillFact skill = catalog.skill(rule.actionSkill());
			if ((known == null) || (known.getLevel() < rule.actionSkill().skillLevel()) || (skill == null) || !skill.damage() || skill.pvpOnly() || skill.suicideAttack() || (skill.hpConsume() != 0) || (skill.itemConsumeId() != 0) || !rule.requiredItems().isEmpty() || !equippedFamilies.keySet().containsAll(rule.requiredEquipmentFamilies()))
			{
				continue;
			}
			if ((goal != null) && (goal.summonNpcId() > 0))
			{
				final Summon summon = player.getSummon();
				if ((summon == null) || (summon.getId() != goal.summonNpcId()))
				{
					continue;
				}
				final SummonActorFact summonFact = catalog.summonsByNpc(goal.summonNpcId()).stream().filter(fact -> fact.ownerClassIds().contains(player.getActiveClass()) && fact.attackSupported()).findFirst().orElse(null);
				if ((summonFact == null) || (summonFact.upkeepItemId() != goal.summonResourceItemId()) || ((summonFact.upkeepItemId() > 0) && (goal.summonResourcesPerEncounter() <= 0)))
				{
					continue;
				}
				return new Capability(ModelKind.SUMMON_PRIMARY, rule.actionSkill().skillId(), rule.actionSkill().skillLevel(), skill.mpConsume(), goal.summonNpcId(), summonFact.expMultiplier(), summon, summonFact);
			}
			final ModelKind kind = switch (rule.capabilityKey())
			{
				case "combat.melee_damage" -> ModelKind.MELEE;
				case "combat.ranged_physical_damage" -> ModelKind.RANGED;
				case "combat.ranged_magic_damage" -> ModelKind.MAGIC;
				default -> throw new IllegalStateException("Unsupported admitted capability.");
			};
			return new Capability(kind, rule.actionSkill().skillId(), rule.actionSkill().skillLevel(), skill.mpConsume(), 0, 0, null, null);
		}
		// Every canonical Player owns the ordinary physical attack represented by Loadout.none(); it consumes no skill MP or item resource.
		return new Capability(ModelKind.MELEE, 0, 0, 0, 0, 0, null, null);
	}

	private Tracking tracking(Player player, PhantomBackgroundGoalSpec goal, Capability capability)
	{
		if (goal.npcId() == 0)
		{
			final List<ItemObject> equipment = player.getInventory().getPaperdollItems().stream().sorted(Comparator.comparingInt(Item::getObjectId)).map(item -> new ItemObject(item.getObjectId(), item.getId(), item.getCount(), item.isStackable(), ItemLocation.PAPERDOLL)).toList();
			return new Tracking(List.of(), equipment);
		}
		final PhantomGameKnowledgeSnapshot knowledge = _knowledge.get().snapshot();
		final PhantomTopologyAnchor farmAnchor = _topology.get().findAnchor(goal.anchorId()).orElseThrow(() -> new IllegalArgumentException("Persisted farm anchor is absent."));
		final var npc = knowledge.npcById().get(goal.npcId());
		final NpcTemplate npcTemplate = NpcData.getInstance().getTemplate(goal.npcId());
		if ((farmAnchor.point().instanceId() != 0) || (npc == null) || (npcTemplate == null) || (npc.kind() != NpcKind.MONSTER) || !npc.attackable() || !npc.targetable() || (npc.level() != npcTemplate.getLevel()))
		{
			throw new IllegalArgumentException("Persisted target is not an authoritative instance-zero normal monster.");
		}
		final boolean spawned = knowledge.spawnAreasByNpc().getOrDefault(goal.npcId(), List.of()).stream().anyMatch(area -> (area.instanceId() == 0) && (area.totalConfiguredAmount() > 0) && farmAnchor.nodeId().equals(area.topologyNodeId()));
		if (!spawned)
		{
			throw new IllegalArgumentException("Persisted target has no authoritative spawn at the exact farm anchor.");
		}

		final TreeSet<Integer> mutableItemIds = new TreeSet<>();
		final TreeSet<Integer> groundLossItemIds = new TreeSet<>();
		for (DropFact fact : knowledge.dropFactsByNpc().getOrDefault(goal.npcId(), List.of()))
		{
			final ItemTemplate dropTemplate = ItemData.getInstance().getTemplate(fact.itemId());
			if (dropTemplate == null)
			{
				throw new IllegalArgumentException("Persisted target contains an unsupported death drop.");
			}
			if (dropDisposition(dropTemplate) == DropDisposition.ACQUIRE)
			{
				mutableItemIds.add(fact.itemId());
			}
			else
			{
				groundLossItemIds.add(fact.itemId());
			}
		}
		if (!ordinarySpoilSkillIds(player.getActiveClass()).isEmpty())
		{
			for (DropFact fact : knowledge.spoilFactsByNpc().getOrDefault(goal.npcId(), List.of()))
			{
				if (ItemData.getInstance().getTemplate(fact.itemId()) == null)
				{
					throw new IllegalArgumentException("Persisted target contains an unsupported spoil item.");
				}
				mutableItemIds.add(fact.itemId());
			}
		}
		if (groundLossItemIds.size() > PhantomBackgroundModel.MAX_GROUND_LOSS_ITEM_IDS)
		{
			throw new IllegalArgumentException("Exact farm projection has too many ground-loss item IDs.");
		}
		validateShot(player, goal, capability);
		validateSummonResource(player, goal, capability);
		if (goal.shotItemId() > 0)
		{
			mutableItemIds.add(goal.shotItemId());
		}
		if (goal.summonResourceItemId() > 0)
		{
			mutableItemIds.add(goal.summonResourceItemId());
		}
		if ((_travel != null) && !_travel.legs().isEmpty())
		{
			mutableItemIds.add(Inventory.ADENA_ID);
		}
		if (mutableItemIds.size() > PhantomBackgroundState.MAX_MUTABLE_ITEM_IDS)
		{
			throw new IllegalArgumentException("Exact farm projection has too many mutable item IDs.");
		}

		return tracking(player, List.copyOf(mutableItemIds));
	}

	private Tracking tracking(Player player, List<Integer> mutableItemIds)
	{
		final Set<Integer> mutable = Set.copyOf(mutableItemIds);
		final List<ItemObject> objects = player.getInventory().getItems().stream()
			.filter(item -> ((item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.INVENTORY) && mutable.contains(item.getId())) || (item.getItemLocation() == org.l2jmobius.gameserver.model.item.enums.ItemLocation.PAPERDOLL))
			.sorted(Comparator.comparingInt(Item::getObjectId))
			.map(item -> new ItemObject(item.getObjectId(), item.getId(), item.getCount(), item.isStackable(), ItemLocation.valueOf(item.getItemLocation().name())))
			.toList();
		return new Tracking(mutableItemIds, objects);
	}

	private void validateShot(Player player, PhantomBackgroundGoalSpec goal, Capability capability)
	{
		if (goal.shotItemId() == 0)
		{
			return;
		}
		final ItemTemplate template = ItemData.getInstance().getTemplate(goal.shotItemId());
		final EtcItem etcItem = template instanceof EtcItem item ? item : null;
		final var supply = _commerce.get().findSupply(goal.shotItemId());
		if ((etcItem == null) || (supply == null) || !supply.kinds().contains(SupplyKind.SHOT) || (ItemHandler.getInstance().getHandler(etcItem) == null))
		{
			throw new IllegalArgumentException("Configured shot is not an authoritative handled commerce supply.");
		}
		final ActionType action = template.getDefaultAction();
		final int expectedCount;
		if (capability.kind() == ModelKind.SUMMON_PRIMARY)
		{
			if ((action != ActionType.SUMMON_SOULSHOT) && (action != ActionType.SUMMON_SPIRITSHOT))
			{
				throw new IllegalArgumentException("Summon-primary background model requires an authoritative summon shot.");
			}
			expectedCount = action == ActionType.SUMMON_SOULSHOT ? capability.summon().getSoulShotsPerHit() : capability.summon().getSpiritShotsPerHit();
		}
		else
		{
			final Weapon weapon = player.getActiveWeaponItem();
			final ActionType expectedAction = capability.kind() == ModelKind.MAGIC ? ActionType.SPIRITSHOT : ActionType.SOULSHOT;
			if ((weapon == null) || (action != expectedAction) || (template.getCrystalType() != weapon.getCrystalTypePlus()))
			{
				throw new IllegalArgumentException("Configured shot type or grade does not match the captured model and weapon.");
			}
			expectedCount = expectedAction == ActionType.SPIRITSHOT ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
		}
		if ((expectedCount <= 0) || (expectedCount > 100) || (goal.shotsPerEncounter() != expectedCount))
		{
			throw new IllegalArgumentException("Configured shot count does not match the bounded per-encounter model contract.");
		}
	}

	private static void validateSummonResource(Player player, PhantomBackgroundGoalSpec goal, Capability capability)
	{
		if (capability.kind() != ModelKind.SUMMON_PRIMARY)
		{
			if ((goal.summonResourceItemId() != 0) || (goal.summonResourcesPerEncounter() != 0))
			{
				throw new IllegalArgumentException("Non-summon background model cannot consume summon resources.");
			}
			return;
		}
		final SummonActorFact fact = capability.summonFact();
		final int expectedItemId = fact.upkeepItemId();
		final int expectedCount = fact.upkeepItemCount();
		if ((goal.summonResourceItemId() != expectedItemId) || (goal.summonResourcesPerEncounter() != expectedCount))
		{
			throw new IllegalArgumentException("Summon resource does not match the authoritative progression fact.");
		}
		if ((expectedItemId > 0) && (player.getInventory().getAllItemsByItemId(expectedItemId, false).stream().mapToLong(Item::getCount).sum() < expectedCount))
		{
			throw new IllegalArgumentException("Authoritative summon resource reserve is absent.");
		}
	}

	private static CombatFacts combatFacts(Player player, Capability capability)
	{
		final boolean summonPrimary = capability.kind() == ModelKind.SUMMON_PRIMARY;
		final double physicalOffense = summonPrimary ? capability.summon().getPAtk(null) : player.getPAtk(null);
		final double magicOffense = summonPrimary ? capability.summon().getMAtk(null, null) : player.getMAtk(null, null);
		final double attackSpeed = summonPrimary ? capability.summon().getPAtkSpd() : player.getPAtkSpd();
		final double castSpeed = summonPrimary ? capability.summon().getMAtkSpd() : player.getMAtkSpd();
		return new CombatFacts(capability.kind(), physicalOffense, magicOffense, player.getPDef(null), player.getMDef(null, null), attackSpeed, castSpeed, Formulas.calcHpRegen(player) / 3d, Formulas.calcMpRegen(player) / 3d, player.getStat().getExpBonusMultiplier(), player.getStat().getSpBonusMultiplier(), capability.servitorExperienceMultiplier(), player.getStat().getBonusDropRateMultiplier(), player.getStat().getBonusDropAmountMultiplier(), player.getStat().getBonusDropAdenaMultiplier(), player.getStat().calcStat(Stat.REDUCE_EXP_LOST_BY_MOB, 1));
	}

	private List<Drop> drops(PhantomBackgroundState state, int targetLevel, List<DropFact> facts)
	{
		final List<Drop> result = new ArrayList<>();
		for (DropFact fact : facts)
		{
			result.add(drop(state, targetLevel, fact, DropOrigin.ORDINARY, false));
		}
		return List.copyOf(result);
	}

	private Drop drop(PhantomBackgroundState state, int targetLevel, DropFact fact, DropOrigin origin, boolean spoil)
	{
		return drop(state, targetLevel, fact, origin, spoil, null, ChampionType.NORMAL);
	}

	private Drop drop(PhantomBackgroundState state, int targetLevel, DropFact fact, DropOrigin origin, boolean spoil, Settings champion, ChampionType tier)
	{
		final ItemTemplate item = ItemData.getInstance().getTemplate(fact.itemId());
		if (item == null)
		{
			throw new FarmInputRejected(FarmInputFailure.UNSUPPORTED_LOOT, "farm.item_absent");
		}
		final DropDisposition disposition = spoil ? DropDisposition.ACQUIRE : dropDisposition(item);
		final Float configuredChance = spoil ? null : RatesConfig.RATE_DROP_CHANCE_BY_ID.get(fact.itemId());
		double chance = spoil ? RatesConfig.RATE_SPOIL_DROP_CHANCE_MULTIPLIER : configuredChance == null ? (item.hasExImmediateEffect() ? RatesConfig.RATE_HERB_DROP_CHANCE_MULTIPLIER : RatesConfig.RATE_DEATH_DROP_CHANCE_MULTIPLIER) : configuredChance;
		if (champion != null)
		{
			final float tierChance = spoil ? champion.spoilChance()
				: PhantomBackgroundChampionFarm.dropRate(champion, tier, fact.itemId(), configuredChance != null, item.hasExImmediateEffect(), false);
			chance = configuredChance == null ? (float) chance * tierChance : chance * tierChance;
		}
		if (!spoil && (configuredChance != null) && (fact.itemId() == Inventory.ADENA_ID) && (chance > 100))
		{
			chance = 100;
		}
		if (!spoil)
		{
			chance *= state.combat().dropChanceMultiplier();
		}
		final Float configuredAmount = spoil ? null : RatesConfig.RATE_DROP_AMOUNT_BY_ID.get(fact.itemId());
		double amount = spoil ? RatesConfig.RATE_SPOIL_DROP_AMOUNT_MULTIPLIER : configuredAmount == null
			? (item.hasExImmediateEffect() ? RatesConfig.RATE_HERB_DROP_AMOUNT_MULTIPLIER : RatesConfig.RATE_DEATH_DROP_AMOUNT_MULTIPLIER) : configuredAmount;
		if (champion != null)
		{
			final float tierAmount = spoil ? champion.spoilAmount()
				: PhantomBackgroundChampionFarm.dropRate(champion, tier, fact.itemId(), configuredAmount != null, item.hasExImmediateEffect(), true);
			amount = configuredAmount == null ? (float) amount * tierAmount : amount * tierAmount;
		}
		if (!spoil)
		{
			amount *= state.combat().dropAmountMultiplier();
		}
		if (!spoil && (fact.itemId() == Inventory.ADENA_ID))
		{
			amount *= state.combat().adenaAmountMultiplier();
		}
		final int levelDifference = targetLevel - state.progress().level();
		final double levelGapChance = spoil && champion == null ? 100d : MathUtil.scaleToRange(levelDifference, fact.itemId() == Inventory.ADENA_ID ? -RatesConfig.DROP_ADENA_MAX_LEVEL_DIFFERENCE : -RatesConfig.DROP_ITEM_MAX_LEVEL_DIFFERENCE, fact.itemId() == Inventory.ADENA_ID ? -RatesConfig.DROP_ADENA_MIN_LEVEL_DIFFERENCE : -RatesConfig.DROP_ITEM_MIN_LEVEL_DIFFERENCE, fact.itemId() == Inventory.ADENA_ID ? RatesConfig.DROP_ADENA_MIN_LEVEL_GAP_CHANCE : RatesConfig.DROP_ITEM_MIN_LEVEL_GAP_CHANCE, 100d);
		final Float occurrenceChance = spoil && champion != null ? RatesConfig.RATE_DROP_CHANCE_BY_ID.get(fact.itemId()) : configuredChance;
		return new Drop(fact.itemId(), fact.groupOrdinal(), fact.itemOrdinal(), fact.rawGroupChance(), fact.rawItemChance(), fact.minimumCount(), fact.maximumCount(), chance, occurrenceChance == null ? null : occurrenceChance.doubleValue(), amount, levelGapChance, item.isStackable(), item.getWeight(), disposition, origin);
	}

	private boolean durableSpoilEligible(PhantomBackgroundState state, Source source, Map<Integer, Integer> learnedSkills)
	{
		final PhantomProgressionCatalog catalog = _progression.get();
		return durableCapability(catalog, state.identity().activeClassId(), "profession.spoil", source.spoilSkillId(), source.spoilSkillLevel(), learnedSkills) && durableCapability(catalog, state.identity().activeClassId(), "profession.sweep", source.sweepSkillId(), source.sweepSkillLevel(), learnedSkills);
	}

	private static boolean durableCapability(PhantomProgressionCatalog catalog, int classId, String key, int skillId, int skillLevel, Map<Integer, Integer> known)
	{
		return (known.getOrDefault(skillId, 0) == skillLevel) && catalog.capabilities(classId).stream().filter(rule -> key.equals(rule.capabilityKey()) && (rule.actionSkill().skillId() == skillId) && (skillLevel >= rule.actionSkill().skillLevel()) && rule.requiredItems().isEmpty() && rule.requiredEquipmentFamilies().isEmpty()).anyMatch(rule -> rule.evidenceSkills().stream().allMatch(skill -> known.getOrDefault(skill.skillId(), 0) >= skill.skillLevel()));
	}

	private static DropDisposition dropDisposition(ItemTemplate item)
	{
		if (!item.hasExImmediateEffect() && (item.getTime() == -1))
		{
			return DropDisposition.ACQUIRE;
		}
		final boolean specificAutoLoot = PlayerConfig.AUTO_LOOT_ITEM_IDS.contains(item.getId());
		final boolean autoLoot = specificAutoLoot || (!item.hasExImmediateEffect() && PlayerConfig.AUTO_LOOT) || (item.hasExImmediateEffect() && PlayerConfig.AUTO_LOOT_HERBS);
		if (autoLoot)
		{
			throw new FarmInputRejected(FarmInputFailure.UNSUPPORTED_LOOT, "farm.immediate_or_timed_autoloot");
		}
		return DropDisposition.LEAVE_ON_GROUND;
	}

	private static final class FarmInputRejected extends IllegalArgumentException
	{
		private final FarmInputFailure _failure;
		private FarmInputRejected(FarmInputFailure failure, String reason)
		{
			super(reason);
			_failure = failure;
		}
	}

	private static String compositeKnowledgeHash(String knowledgeHash)
	{
		return digest("BACKGROUND_KNOWLEDGE_V1", knowledgeHash, lootPolicyFingerprint());
	}

	private static String lootPolicyFingerprint()
	{
		final List<Integer> itemIds = Objects.requireNonNull(PlayerConfig.AUTO_LOOT_ITEM_IDS, "Auto-loot item IDs are not loaded.").stream().sorted().toList();
		final List<Object> facts = new ArrayList<>(itemIds.size() + 4);
		facts.add(LOOT_POLICY_VERSION);
		facts.add(PlayerConfig.AUTO_LOOT);
		facts.add(PlayerConfig.AUTO_LOOT_HERBS);
		facts.add(PlayerConfig.AUTO_LOOT_SLOT_LIMIT);
		facts.addAll(itemIds);
		return digest(facts.toArray());
	}

	private static String digest(Object... values)
	{
		try
		{
			final MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (Object value : values)
			{
				digest.update(value.toString().getBytes(StandardCharsets.US_ASCII));
				digest.update((byte) 0);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException exception)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	private static DeathPolicy deathPolicy(PhantomBackgroundState state)
	{
		return new DeathPolicy()
		{
			@Override
			public double lossPercent(int level)
			{
				return ExperienceLossData.getInstance().getPercentLost(level);
			}

			@Override
			public double normalMonsterReductionMultiplier()
			{
				return state.combat().normalMonsterExperienceLossMultiplier();
			}
		};
	}

	private static ExperienceTable experienceTable()
	{
		return new ExperienceTable()
		{
			@Override
			public long experienceForLevel(int level)
			{
				return ExperienceData.getInstance().getExpForLevel(level);
			}

			@Override
			public int maximumLevel()
			{
				return ExperienceData.getInstance().getMaxLevel();
			}
		};
	}

	private static LevelForExperience levelForExperience()
	{
		return experience ->
		{
			final ExperienceData data = ExperienceData.getInstance();
			int low = 1;
			int high = data.getMaxLevel();
			while (low < high)
			{
				final int middle = (low + high + 1) >>> 1;
				if (data.getExpForLevel(middle) <= experience)
				{
					low = middle;
				}
				else
				{
					high = middle - 1;
				}
			}
			return low;
		};
	}

	/** Durable lineage never substitutes an anchor's coordinates for the native Player position. */
	private PhantomTopologyAnchor nativeAnchor(Player player, PhantomGoal goal, PhantomBackgroundState previous)
	{
		final var topology = _topology.get();
		// Initial historical capture has no durable lineage. Intent is not a source
		// anchor: require the same unique native point used by planInitial(). A later
		// native store may repair legacy intent-labelled XYZ at an exact factual point.
		if (previous == null) { return exactAnchor(player, null); }
		try { return exactAnchor(player, null); }
		catch (IllegalArgumentException offAnchor) { /* Preserve existing off-anchor native lineage below. */ }
		final var prior = previous == null ? null : topology.findAnchor(previous.position().committedAnchorId()).orElse(null);
		final var intended = goal.selectedAnchor() == null ? null : topology.findAnchor(goal.selectedAnchor().key()).orElse(null);
		if ((prior != null) && livePositionAllowed(topology, player, prior)) { return prior; }
		if ((intended != null) && livePositionAllowed(topology, player, intended)) { return intended; }
		if (prior != null) { return prior; }
		if (intended != null) { return intended; }
		throw new IllegalArgumentException("Native position has no proven previous or goal anchor.");
	}

	private PhantomTopologyAnchor exactAnchor(Player player, PhantomBackgroundState previous)
	{
		final PhantomTopologyQuery topology = _topology.get();
		if (previous != null)
		{
			final PhantomTopologyAnchor previousAnchor = topology.findAnchor(previous.position().committedAnchorId()).orElse(null);
			if ((previousAnchor != null) && (atAnchor(player, previousAnchor) || inFarmingArea(player.getX(), player.getY(), player.getZ(), player.getInstanceId(), previousAnchor)))
			{
				return previousAnchor;
			}
		}
		final List<PhantomTopologyAnchor> matches = topology.snapshot().anchors().stream().filter(anchor -> atAnchor(player, anchor)).sorted(Comparator.comparing(PhantomTopologyAnchor::id)).toList();
		if (matches.size() != 1)
		{
			throw new IllegalArgumentException("Canonical Player position does not identify exactly one topology anchor.");
		}
		return matches.getFirst();
	}

	private static boolean atAnchor(Player player, PhantomTopologyAnchor anchor)
	{
		final Optional<Position> canonical = canonicalCommittedAnchorPosition(anchor, player.getHeading());
		if (canonical.isEmpty() || (player.getInstanceId() != canonical.get().instanceId()))
		{
			return false;
		}
		return atNativeAnchorPosition(player.getX(), player.getY(), player.getZ(), player.getInstanceId(), canonical.get(), anchor);
	}

	private boolean atCanonicalAnchor(Position position, PhantomTopologyAnchor anchor)
	{
		final Optional<Position> canonical = canonicalCommittedAnchorPosition(anchor, position.heading());
		return canonical.isPresent() && (position.instanceId() == canonical.get().instanceId()) && position.committedAnchorId().equals(anchor.id()) && (atNativeAnchorPosition(position.x(), position.y(), position.z(), position.instanceId(), canonical.get(), anchor) || inFarmingArea(position.x(), position.y(), position.z(), position.instanceId(), anchor));
	}

	private boolean inFarmingArea(int x, int y, int z, int instanceId, PhantomTopologyAnchor anchor)
	{
		return inFarmingArea(_topology.get(), x, y, z, instanceId, anchor);
	}

	public static boolean livePositionAllowed(PhantomTopologyQuery topology, Player player, PhantomTopologyAnchor anchor)
	{
		return atAnchor(player, anchor) || inFarmingArea(topology, player.getX(), player.getY(), player.getZ(), player.getInstanceId(), anchor);
	}

	private static boolean inFarmingArea(PhantomTopologyQuery topology, int x, int y, int z, int instanceId, PhantomTopologyAnchor anchor)
	{
		return (anchor.role() == PhantomTopologyAnchorRole.FARMING) && topology.findNode(anchor.nodeId()).map(node -> node.area().contains(new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(x, y, z, instanceId))).orElse(false);
	}

	private static boolean atNativeAnchorPosition(int x, int y, int z, int instanceId, Position canonical, PhantomTopologyAnchor anchor)
	{
		return nativeAnchorPositionAllowed(x, y, z, instanceId, canonical, anchor.role(), anchor.validationTolerance(), () ->
		{
			final var geo = GeoEngine.getInstance();
			if (!geo.hasGeo(x, y)) { return Integer.MIN_VALUE; }
			final int floor = geo.getHeight(x, y, z);
			return floor == geo.getHeight(x, y, floor) ? floor : Integer.MIN_VALUE;
		});
	}

	static boolean nativeAnchorPositionAllowed(int x, int y, int z, int instanceId, Position canonical, PhantomTopologyAnchorRole role, int tolerance, java.util.function.IntSupplier groundHeight)
	{
		if (instanceId != canonical.instanceId()) { return false; }
		if (withinAnchorTolerance(x, y, z, canonical, tolerance)) { return true; }
		// Preserve raw native XYZ: a stock GK landing is five units above the same proven floor.
		return role == PhantomTopologyAnchorRole.ROUTE && tolerance == 0 && x == canonical.x() && y == canonical.y() && (long) z - canonical.z() == 5
			&& PhantomVisibleFarmTravel.atWalkDestination(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(x, y, z, instanceId),
				new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(canonical.x(), canonical.y(), canonical.z(), canonical.instanceId()), 0, groundHeight);
	}

	private static boolean withinAnchorTolerance(int x, int y, int z, Position canonical, int tolerance)
	{
		final long dx = (long) x - canonical.x();
		final long dy = (long) y - canonical.y();
		if ((Math.abs(dx) > tolerance) || (Math.abs(dy) > tolerance))
		{
			return false;
		}
		return ((dx * dx) + (dy * dy) <= ((long) tolerance * tolerance)) && (Math.abs((long) z - canonical.z()) <= tolerance);
	}

	private static void requireSupportedPlayer(Player player)
	{
		requireSupportedPlayer(player, false);
	}

    public static String configuredSimulationFingerprint()
    {
        return digest("ORDINARY_SCALAR_V3_PAID_NATIVE_CAST_DRAIN_092B", PlayerConfig.ENABLE_VITALITY, PlayerConfig.MAX_BONUS_EXP,
            PlayerConfig.MAX_BONUS_SP, RatesConfig.RATE_VITALITY_GAIN, RatesConfig.RATE_VITALITY_LOST,
            RatesConfig.RATE_VITALITY_LEVEL_1, RatesConfig.RATE_VITALITY_LEVEL_2,
            RatesConfig.RATE_VITALITY_LEVEL_3, RatesConfig.RATE_VITALITY_LEVEL_4,
            RatesConfig.RATE_XP, RatesConfig.RATE_SP, RatesConfig.MONSTER_EXP_MAX_LEVEL_DIFFERENCE,
            DynamicExpRateData.getInstance().isEnabled(), PlayerConfig.ALT_GAME_MAGICFAILURES, PlayerConfig.CALCULATE_MAGIC_SUCCESS_BY_SKILL_MAGIC_LEVEL,
            org.l2jmobius.gameserver.config.custom.AutoPlayConfig.ENABLE_AUTO_SKILL, org.l2jmobius.gameserver.config.custom.AutoPlayConfig.DISABLED_AUTO_SKILLS.stream().sorted().toList(),
            java.util.Arrays.toString(org.l2jmobius.gameserver.config.custom.ClassBalanceConfig.PVE_MAGICAL_SKILL_DAMAGE_MULTIPLIERS),
            java.util.Arrays.toString(org.l2jmobius.gameserver.config.custom.ClassBalanceConfig.PVE_PHYSICAL_SKILL_DAMAGE_MULTIPLIERS),
            java.util.Arrays.toString(org.l2jmobius.gameserver.config.custom.ClassBalanceConfig.SKILL_REUSE_MULTIPLIERS),
            org.l2jmobius.gameserver.config.NpcConfig.MIN_NPC_LEVEL_DMG_PENALTY, java.util.Arrays.toString(org.l2jmobius.gameserver.config.NpcConfig.NPC_SKILL_DMG_PENALTY),
            org.l2jmobius.gameserver.config.NpcConfig.MIN_NPC_LEVEL_MAGIC_PENALTY, java.util.Arrays.toString(org.l2jmobius.gameserver.config.NpcConfig.NPC_SKILL_CHANCE_PENALTY));
    }
	private static PhantomNativeContext.Capture nativeContext(Player player)
	{
		final int points = player.getVitalityPoints();
		final int consume = (int) player.getStat().calcStat(Stat.VITALITY_CONSUME_RATE, 1, player, null);
		final boolean ordinaryPolicy = !PlayerConfig.ENABLE_VITALITY || ((consume == 1) && !player.getNevitSystem().isAdventBlessingActive());
        final boolean staticEffects = player.getEffectList().getEffects().stream().allMatch(info -> info.getSkill().isPassive());
        // The scalar FARM model has no arrow/bolt debit; only native combat may consume this loadout.
        final boolean nativeAmmunition = player.getActiveWeaponItem() != null && player.getActiveWeaponItem().isRange();
        final boolean ordinaryContext = persistenceContextAllowed(false, player.isInCombat(), player.getKarma());
        final boolean rewards = ordinaryContext && !player.hasPremiumStatus() && !player.isInParty() && !player.hasSummon()
            && !player.getNevitSystem().isAdventBlessingActive() && player.getNevitHourglassMultiplier() == 1 && staticEffects
            && !DynamicExpRateData.getInstance().isEnabled() && player.getStat().calcStat(Stat.EXPSP_RATE, 1, null, null) == 1 && !nativeAmmunition;
        final var policy = new PhantomBackgroundSimulationPolicy(PhantomBackgroundSimulationPolicy.ALGORITHM_VERSION, player.getLevel(), points, points,
            rewards, false, ordinaryContext && player.getInstanceId() == 0, PlayerConfig.ENABLE_VITALITY, player.isLucky(), consume,
            RatesConfig.RATE_VITALITY_GAIN, RatesConfig.RATE_VITALITY_LOST,
            RatesConfig.RATE_VITALITY_LEVEL_1, RatesConfig.RATE_VITALITY_LEVEL_2,
            RatesConfig.RATE_VITALITY_LEVEL_3, RatesConfig.RATE_VITALITY_LEVEL_4,
            player.getStat().calcStat(Stat.BONUS_EXP, 0, null, null), player.getStat().calcStat(Stat.BONUS_SP, 0, null, null),
            PlayerConfig.MAX_BONUS_EXP, PlayerConfig.MAX_BONUS_SP, configuredSimulationFingerprint(), player.getRunSpeed(), 60000,
            (player.hasPremiumStatus() ? 1 : 0) | (player.isInParty() ? 2 : 0) | (player.hasSummon() ? 4 : 0)
            | (player.getNevitSystem().isAdventBlessingActive() || player.getNevitHourglassMultiplier() != 1 ? 8 : 0)
            | (!staticEffects ? 16 : 0) | (DynamicExpRateData.getInstance().isEnabled() ? 32 : 0)
            | (player.getStat().calcStat(Stat.EXPSP_RATE, 1, null, null) != 1 ? 64 : 0)
            | (nativeAmmunition ? PhantomBackgroundSimulationPolicy.NATIVE_AMMUNITION_REQUIRED : 0));
        return new PhantomNativeContext.Capture(points, (points == 1) && ordinaryPolicy && rewards
            ? PhantomNativeContext.Eligibility.SUPPORTED : PhantomNativeContext.Eligibility.VITALITY_REQUIRES_NATIVE, policy);
	}

	@Override
	public PhantomNativeContext.Capture captureNativeContext(Player player)
	{
		requireSupportedPlayer(Objects.requireNonNull(player), true);
		return nativeContext(player);
	}

	@Override
	public PhantomNativeContext.Capture captureNativeContext(Player player, PhantomBackgroundState captured)
	{
		requireSupportedPlayer(Objects.requireNonNull(player), true);
		if (!matchesRuntime(player, captured)) { throw new IllegalArgumentException("Native context snapshot changed."); }
		final var topology = _topology.get();
		final var anchor = topology.findAnchor(captured.position().committedAnchorId()).orElseThrow(() -> new IllegalArgumentException("Native context anchor is absent."));
		final var vitality = nativeContext(player);
        final boolean ordinaryContext = persistenceContextAllowed(false, player.isInCombat(), player.getKarma());
        final boolean farmPosition = !PhantomSsqFarmAccess.closedAnchor(anchor) && livePositionAllowed(topology, player, anchor);
		final PhantomBackgroundRest.Facts rest;
		if (captured.vitals().currentHp() > 0 && ordinaryContext && farmPosition && vitality.policy().ordinaryRewards()
			&& !player.isMoving() && !player.isTransformed() && canRestAt(captured.position(), new PhantomBackgroundGoalSpec(0, anchor.id(), 0, 0, 0, 0, 0)))
		{
			final var stat = player.getStat();
			final double hp = Formulas.calcHpRegen(player, false);
			final double mp = Formulas.calcMpRegen(player, false);
			final int hpLimit = Math.min(player.getMaxHp(), stat.getMaxRecoverableHp());
			final int mpLimit = Math.min(player.getMaxMp(), stat.getMaxRecoverableMp());
			rest = Double.isFinite(hp) && hp >= 0 && Double.isFinite(mp) && mp >= 0 && hpLimit > 0 && mpLimit >= 0
				? new PhantomBackgroundRest.Facts(Formulas.getRegeneratePeriod(player), hp, mp, hpLimit, mpLimit) : null;
		}
		else { rest = null; }
		return new PhantomNativeContext.Capture(vitality.vitalityPoints(), farmPosition ? vitality.eligibility()
            : PhantomNativeContext.Eligibility.POSITION_REQUIRES_NATIVE,
            vitality.policy().withPosition(ordinaryContext && farmPosition, ordinaryContext && captured.position().instanceId() == 0), rest);
	}

	private static boolean persistenceContextAllowed(boolean nativePersistence, boolean inCombat, int karma)
	{
		return karma == 0 && (nativePersistence || !inCombat);
	}

	private static void requireSupportedPlayer(Player player, boolean nativePersistence)
	{
		final String reason;
		if (player.getInstanceId() != 0) { reason = "instance"; }
		else if (player.isFlying()) { reason = "flying"; }
		else if (player.isFlyingMounted()) { reason = "flyingMounted"; }
		else if (player.isMounted()) { reason = "mounted"; }
		else if (player.isInParty() && !nativePersistence) { reason = "party"; }
		else if (!persistenceContextAllowed(nativePersistence, player.isInCombat(), player.getKarma())) { reason = player.isInCombat() ? "combat" : "karma"; }
		else if (player.isCombatFlagEquipped()) { reason = "combatFlag"; }
		else if (player.isGM()) { reason = "gm"; }
		else if (player.hasPremiumStatus() && !nativePersistence) { reason = "premium"; }
		else if (player.isOnEvent()) { reason = "event"; }
		else if (player.isFestivalParticipant()) { reason = "festival"; }
		else
		{
			final double nevit = player.getNevitHourglassMultiplier();
			if ((nevit != 1) && !nativePersistence) { reason = "nevit=" + nevit; }
			else
			{
				if (nativePersistence) { return; }
				final double vitality = player.getStat().getVitalityMultiplier();
				if (vitality == 1) { return; }
				reason = "vitality=" + vitality;
			}
		}
		throw new IllegalArgumentException("Canonical Player is in an unsupported background context. firstPredicate=" + reason);
	}

	private static boolean supportedCapability(String key)
	{
		return "combat.melee_damage".equals(key) || "combat.ranged_physical_damage".equals(key) || "combat.ranged_magic_damage".equals(key);
	}

	private static TravelAdvance unchanged(Status status, PhantomBackgroundState state, String edgeId)
	{
		return new TravelAdvance(status, state.position(), state.clock(), edgeId);
	}

	private static boolean close(double left, double right)
	{
		return Math.abs(left - right) <= 0.000001d;
	}

	private record Capability(ModelKind kind, int skillId, int skillLevel, int mpConsume, int summonNpcId, double servitorExperienceMultiplier, Summon summon, SummonActorFact summonFact)
	{
	}

	private record Tracking(List<Integer> mutableItemIds, List<ItemObject> objects)
	{
	}

	public record ShotContract(ModelKind modelKind, int shotItemId, int shotsPerEncounter, int summonResourceItemId, int summonResourcesPerEncounter)
	{
	}
}
