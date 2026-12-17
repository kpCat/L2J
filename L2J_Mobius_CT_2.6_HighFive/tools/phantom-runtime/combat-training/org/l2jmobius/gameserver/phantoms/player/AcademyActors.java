package org.l2jmobius.gameserver.phantoms.player;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec;
import org.l2jmobius.gameserver.phantoms.combat.AcademySeedInfinity068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBeastFeeding068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyChestUnlock068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyDoorUnlock068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPaganKeys068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPailakaSupport068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPailakaDragon068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPailakaPowderKeg068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyChamberTreasure068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyZoneEfficacy068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFixedZone068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNaiaSporeZone068;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPailakaSilenos068;
import org.l2jmobius.gameserver.phantoms.combat.AcademySwampNpcZone068;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.PvpConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.config.custom.ChampionSelectionPolicy;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.handler.IItemHandler;
import org.l2jmobius.gameserver.handler.ITargetTypeHandler;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.handler.TargetHandler;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.StatSet;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.BeastFarmSpice;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType;
import org.l2jmobius.gameserver.model.actor.holders.player.SubClassHolder;
import org.l2jmobius.gameserver.model.actor.instance.FeedableBeast;
import org.l2jmobius.gameserver.model.actor.instance.Chest;
import org.l2jmobius.gameserver.model.actor.instance.Door;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements;
import org.l2jmobius.gameserver.model.actor.instance.EpidosRaidWave;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.instancezone.Instance;
import org.l2jmobius.gameserver.model.instancezone.InstanceWorld;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.model.zone.type.NaiaSporeChallenge;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign;
import org.l2jmobius.gameserver.phantoms.combat.AcademyProfile071;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSkillInventory;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;
import org.l2jmobius.gameserver.scripting.engine.ScriptExecutor;
import org.l2jmobius.gameserver.taskmanagers.DecayTaskManager;

/** One transient native encounter in a dedicated worker process. No live account, network client or store. */
public final class AcademyActors implements AutoCloseable
{
	public static final class Unsupported extends IllegalArgumentException
	{
		private final boolean beforeEvent;

		public Unsupported(String reason) { this(reason, false); }

		private Unsupported(String reason, boolean beforeEvent)
		{
			super(reason);
			this.beforeEvent = beforeEvent;
		}

		public static Unsupported beforeEvent(String reason) { return new Unsupported(reason, true); }

		public boolean beforeEvent() { return beforeEvent; }
	}

	private static final AtomicInteger IDS = new AtomicInteger(910_000_000);
	private static final Map<Integer, String> UNAVAILABLE_NPC_SOURCES = Map.ofEntries(
		Map.entry(25073, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25109, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25140, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25162, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25176, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25217, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25234, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25407, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25412, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25467, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25470, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25487, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25490, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25509, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25514, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(29096, "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(25074, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25075, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25110, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25111, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25141, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25142, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25177, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25178, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25218, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25219, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25408, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25409, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25413, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25414, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25468, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25469, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25471, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25472, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25488, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25489, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25491, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25492, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25511, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25510, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25516, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(25515, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(29098, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(29097, "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN"),
		Map.entry(29105, "CRYSTALLINE_GOLEM_TEMPLATE_WITHOUT_STOCK_SPAWN_OR_SCRIPT"),
		Map.entry(18565, "BRAVE_MARTIM_MISSING_FROM_STOCK_KAMALOKA_SPAWN_ROSTER"),
		Map.entry(25668, "STAKATO_CHIEF_VARIANT_WITHOUT_STOCK_SPAWN"),
		Map.entry(25669, "STAKATO_CHIEF_VARIANT_WITHOUT_STOCK_SPAWN"),
		Map.entry(25670, "STAKATO_CHIEF_VARIANT_WITHOUT_STOCK_SPAWN"),
		Map.entry(25623, "GRACIA_AIR_QUEST_KILL_LISTENER_WITHOUT_STOCK_SPAWN"),
		Map.entry(25624, "GRACIA_AIR_QUEST_KILL_LISTENER_WITHOUT_STOCK_SPAWN"),
		Map.entry(25625, "GRACIA_AIR_QUEST_KILL_LISTENER_WITHOUT_STOCK_SPAWN"),
		Map.entry(25626, "GRACIA_AIR_QUEST_KILL_LISTENER_WITHOUT_STOCK_SPAWN"),
		Map.entry(25725, "DRAGON_VALLEY_QUEST_CORPSE_LISTENER_WITHOUT_STOCK_RAID_SPAWN"),
		Map.entry(25726, "DRAGON_VALLEY_QUEST_CORPSE_LISTENER_WITHOUT_STOCK_RAID_SPAWN"),
		Map.entry(25727, "DRAGON_VALLEY_QUEST_CORPSE_LISTENER_WITHOUT_STOCK_RAID_SPAWN"),
		Map.entry(25728, "DRAGON_VALLEY_TEMPLATE_WITHOUT_STOCK_SPAWN"),
		Map.entry(25729, "DRAGON_VALLEY_TEMPLATE_WITHOUT_STOCK_SPAWN"),
		Map.entry(25732, "DRAGON_VALLEY_TEMPLATE_WITHOUT_STOCK_SPAWN"),
		Map.entry(29029, "QUEST_KILL_LISTENER_WITHOUT_STOCK_SPAWN_OR_TARGET"),
		Map.entry(29056, "LEGACY_ICE_QUEEN_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(29057, "LEGACY_ICE_QUEEN_GUARD_WITHOUT_STOCK_RAID"),
		Map.entry(29058, "LEGACY_ICE_QUEEN_GUARD_WITHOUT_STOCK_RAID"),
		Map.entry(29060, "LEGACY_ICE_QUEEN_RAID_WITHOUT_STOCK_SPAWN"),
		Map.entry(29152, "TEMPLATE_WITHOUT_STOCK_SPAWN"),
		Map.entry(29169, "NON_ATTACKABLE_TEMPLATE_WITHOUT_STOCK_SPAWN"));
	private static final long RETIRE_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(15);
	private static final Set<Integer> STOCK_WORLD_INSTANCES = Set.of(-1, 0);
	private static volatile AcademyActors active;
	private static boolean booted;
	private static boolean quarantined;
	private final Instance instance;
	private final List<Player> left = new ArrayList<>();
	private final List<Player> right = new ArrayList<>();
	private final List<Monster> monsters = new ArrayList<>();
	private List<Location> pendingNaiaSpores = List.of();
	private Door lessonDoor;
	private List<Door> lessonDoors = List.of();
	private AcademyPaganKeys068.Gate paganGate;
	private final List<Owner> owners = new ArrayList<>();
	private final List<Party> parties = new ArrayList<>();
	private final WorldBaseline baseObjects = new WorldBaseline();
	private final int baseLeases = PhantomIdentityLeaseRegistry.getInstance().getActiveLeaseCount();
	private volatile boolean admitted;
	private boolean closed;

	private AcademyActors(int template, boolean privateRoster)
	{
		instance = InstanceManager.getInstance().createDynamicInstance(privateRoster ? 0 : template);
		if (privateRoster) { instance.loadInstanceTemplate(template); }
	}

	public static final class CleanupFailure extends IllegalStateException
	{
		private static final long serialVersionUID = 1L;

		private CleanupFailure(String reason, Throwable cause) { super(reason, cause); }
	}

	/** Keep the private worker's count guard and identify any ownership differences when it fails. */
	public static final class WorldBaseline
	{
		private final int count = World.getInstance().getVisibleObjectsCount();
		private final Set<Integer> ids = World.getInstance().getVisibleObjects().stream()
			.map(WorldObject::getObjectId).collect(Collectors.toSet());

		public void requireRestored(String reason)
		{
			final var world = World.getInstance();
			final int current = world.getVisibleObjectsCount();
			if (current == count && ids.stream().allMatch(id -> world.findObject(id) != null)) { return; }
			final var added = world.getVisibleObjects().stream().filter(object -> !ids.contains(object.getObjectId()))
				.sorted(Comparator.comparingInt(WorldObject::getObjectId)).limit(6).map(WorldBaseline::describe).toList();
			final var missing = ids.stream().filter(id -> world.findObject(id) == null).sorted().limit(6).toList();
			throw new CleanupFailure(reason + " expected=" + count + " current=" + current + " added=" + added + " missing=" + missing, null);
		}

		private static String describe(WorldObject object)
		{
			final String ownership = switch (object)
			{
				case Item item -> "/owner=" + item.getOwnerId() + "/location=" + item.getItemLocation();
				case Summon summon ->
				{
					final Player owner = summon.getOwner();
					yield "/owner=" + (owner == null ? 0 : owner.getObjectId());
				}
				case Player player -> "/managed=" + (player.getNativeWorkOwner() != null);
				default -> "";
			};
			return object.getClass().getName() + "/object=" + object.getObjectId() + "/template=" + object.getId()
				+ "/instance=" + object.getInstanceId() + "/spawned=" + object.isSpawned() + ownership;
		}
	}

	public static synchronized void bootstrap(Path game, Path geo) throws Exception
	{
		if (booted || !Boolean.getBoolean("phantom.academy.standalone")) { throw new IllegalStateException("DEDICATED_WORKER_REQUIRED"); }
		final String configured = System.getProperty("phantom.academy.root");
		if (configured == null) { throw new IllegalStateException("MISSING_ACADEMY_ROOT"); }
		final Path root = AcademyCampaign.owned(Path.of(configured));
		final Path data = AcademyCampaign.plain(game);
		final Path tiles = AcademyCampaign.plain(geo);
		final Path cwd = AcademyCampaign.plain(Path.of("."));
		if (!cwd.equals(data) || data.equals(root) || !data.startsWith(root) || tiles.equals(root) || !tiles.startsWith(root)
			|| Files.exists(data.resolve("data/phantoms/combat/learned/experience-v1.bin")) || !Files.isDirectory(tiles))
		{ throw new IllegalStateException("FRESH_OWNED_GAME_REQUIRED"); }
		StockCombatTrainingCapture.requireDatabaseFree();
		DatabaseFactory.disableForProcess();
		ServerConfig.DATAPACK_ROOT = data.toFile();
		GeoEngineConfig.load();
		GeneralConfig.load();
		ChampionMonstersConfig.load();
		// The legacy trainer's public full-handler entry also instantiates GM/social/economic services.
		final var start = StockCombatTrainingCapture.class.getDeclaredMethod("start", Path.class, Path.class);
		start.setAccessible(true);
		start.invoke(null, data, tiles);
		PvpConfig.load();
		// The private worker owns all training gear. Native death still runs, and inventory is retired with its actor.
		RatesConfig.PLAYER_RATE_DROP = 0;
		RatesConfig.KARMA_RATE_DROP = 0;
		loadCombatHandlers(data);
		PlayerConfig.RESTORE_SERVITOR_ON_RECONNECT = false;
		PlayerConfig.SUMMON_STORE_SKILL_COOLTIME = false;
		// A native retreat can enter a PeaceZone. The private players have no persisted Nevit or recommendation state.
		PlayerConfig.NEVIT_ENABLED = false;
		// These stock managers publish the worker's static map objects on first LOS, before encounter baselines.
		ZoneManager.getInstance();
		org.l2jmobius.gameserver.data.xml.DoorData.getInstance();
		org.l2jmobius.gameserver.data.xml.FenceData.getInstance();
		InstanceManager.getInstance();
		// The first summon must not parse the entire NPC stock while a native cast timer is running.
		NpcData.getInstance();
		org.l2jmobius.gameserver.data.xml.SkillLearnData.getInstance();
		org.l2jmobius.gameserver.managers.WalkingManager.getInstance();
		booted = true;
	}

	public static synchronized WorldBaseline idleBaseline()
	{
		final var baseline = new WorldBaseline();
		requireIdle(baseline);
		return baseline;
	}

	public static synchronized void requireIdle(WorldBaseline baseline)
	{
		if (!booted || quarantined || active != null || PhantomIdentityLeaseRegistry.getInstance().getActiveLeaseCount() != 0)
		{ throw new CleanupFailure("ACADEMY_071_WORKER_NOT_IDLE", null); }
		requireStockInstanceRegistry();
		baseline.requireRestored("ACADEMY_071_WORLD_DRIFT");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	public static void requireStockInstanceRegistry()
	{
		// InstanceManager always owns the stock multiverse (-1) and universe (0).
		final var instances = InstanceManager.getInstance().getInstances().keySet();
		if (!instances.equals(STOCK_WORLD_INSTANCES))
		{ throw new CleanupFailure("ACADEMY_071_INSTANCE_DRIFT ids=" + instances.stream().sorted().limit(8).toList(), null); }
	}

	private static void loadCombatHandlers(Path data) throws Exception
	{
		final var scripts = data.resolve("data/scripts/handlers");
		final List<Path> targets;
		try (var files = Files.list(scripts.resolve("skill/targets")))
		{
			targets = files.filter(f -> f.getFileName().toString().endsWith(".java")).sorted().toList();
		}
		final var items = List.of("SoulShots", "SpiritShot", "BlessedSpiritShot", "BeastSoulShot", "BeastSpiritShot", "ItemSkills", "ItemSkillsTemplate", "Elixir", "PetFood", "SummonItems");
		final var files = new ArrayList<>(targets);
		for (String name : items) { files.add(scripts.resolve("items").resolve(name + ".java")); }
		final var failures = new ScriptExecutor().executeScripts(files);
		if (!failures.isEmpty()) { throw new IllegalStateException("NATIVE_COMBAT_SCRIPT_COMPILATION", failures.values().iterator().next()); }
		final var loader = EffectHandler.getInstance().getHandler("Heal").getClassLoader();
		for (Path target : targets)
		{
			final String filename = target.getFileName().toString();
			final var type = loader.loadClass("handlers.skill.targets." + filename.substring(0, filename.length() - 5)).asSubclass(ITargetTypeHandler.class);
			TargetHandler.getInstance().registerHandler(type.getConstructor().newInstance());
		}
		for (String name : items)
		{
			final var type = loader.loadClass("handlers.items." + name).asSubclass(IItemHandler.class);
			ItemHandler.getInstance().registerHandler(type.getConstructor().newInstance());
		}
	}

	public static List<Integer> professions() { return PhantomSkillInventory.classIds(); }
	public static List<String> loadouts() { return List.of("budget", "ordinary", "good", "partial", "depleted", "form", "special", "augmented", "dye"); }
	public List<Player> left() { return List.copyOf(left); }
	public List<Player> right() { return List.copyOf(right); }
	public List<Monster> monsters() { return List.copyOf(monsters); }
	public Door lessonDoor() { return lessonDoor; }

	public int instanceId() { return instance.getId(); }
	public static boolean current(Creature entity) { final var episode = active; return episode != null && episode.contains(entity); }

	public static boolean allies(Player actor, Player other)
	{
		final var e = active;
		return e != null && e.contains(actor) && e.contains(other)
			&& (e.left.contains(actor) && e.left.contains(other) || e.right.contains(actor) && e.right.contains(other));
	}

	public static boolean opponents(Player actor, Creature other)
	{
		final var e = active;
		if (e == null || !e.contains(actor) || !e.contains(other)) { return false; }
		final Creature member = other instanceof Summon summon ? summon.getOwner() : other;
		return e.left.contains(actor) && (e.right.contains(member) || e.monsters.contains(member))
			|| e.right.contains(actor) && e.left.contains(member);
	}

	public boolean contains(Creature entity)
	{
		if (!admitted || entity == null || !entity.isSpawned() || entity.getInstanceId() != instanceId()
			|| World.getInstance().findObject(entity.getObjectId()) != entity) { return false; }
		if (entity instanceof Summon linked) { return linked.getOwner().getSummon() == linked && contains(linked.getOwner()); }
		if (entity instanceof org.l2jmobius.gameserver.model.actor.instance.Trap trap)
		{ return trap.getOwner() != null && trap.getOwner().getTrap() == trap && contains(trap.getOwner()); }
		if (entity instanceof Player p) { return (left.contains(p) || right.contains(p)) && p.getNativeWorkOwner() != null && p.hasHeadlessOutboundSession(); }
		return monsters.contains(entity);
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount, long seed, String loadout) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, Integer.parseInt(System.getProperty("phantom.academy.petControl", "0")));
	}

	/** An optional pet is present at episode admission, with a physical control item and finite food. */
	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount, long seed, String loadout, int petControlItem) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, 0);
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, null);
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, openingWeapon,
			openingDistance > 0 ? "ordinary" : System.getProperty("phantom.academy.encounter", "stock"));
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon, String encounter) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, openingWeapon, encounter, true);
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon, String encounter, boolean prepareServitors) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, openingWeapon, encounter, prepareServitors, null);
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon, String encounter, boolean prepareServitors, Skill requested) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, openingWeapon, encounter, prepareServitors, requested, false, null);
	}

	public static synchronized AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon, String encounter, boolean prepareServitors,
		Skill requested, boolean pinnedPet, Skill pinnedSummoning) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, openingWeapon,
			encounter, prepareServitors, requested, pinnedPet, pinnedSummoning, null, () -> false);
	}

	public static synchronized AcademyActors open(Recipe recipe, int pet, int distance, WeaponType weapon, String encounter) throws Exception
	{
		return open(recipe, pet, distance, weapon, encounter, true, null, false, null);
	}

	public static synchronized AcademyActors open(Recipe recipe, int pet, int distance, WeaponType weapon, String encounter,
		boolean servitors, Skill requested, boolean pinnedPet, Skill pinnedSummoning) throws Exception
	{
		return open(recipe, pet, distance, weapon, encounter, servitors, requested, pinnedPet, pinnedSummoning, () -> false);
	}

	public static synchronized AcademyActors open(Recipe recipe, int pet, int distance, WeaponType weapon, String encounter,
		boolean servitors, Skill requested, boolean pinnedPet, Skill pinnedSummoning, BooleanSupplier cancelled) throws Exception
	{
		try (var profile = AcademyProfile071.span(AcademyProfile071.Stage.SCENE_SETUP, -1))
		{
			return open(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(), recipe.fixtureSeed(),
				recipe.loadout(), pet, distance, weapon, encounter, servitors, requested, pinnedPet, pinnedSummoning, recipe.setup(), cancelled);
		}
	}

	/** Keep the stock equipment draws fixed while checking an independently placed ordinary PvP roster. */
	public static synchronized AcademyActors openOrdinaryPvp(Recipe recipe, long equipmentSeed, int distance, WeaponType weapon) throws Exception
	{
		final var setup = recipe.setup();
		if (!Boolean.getBoolean("phantom.academy.standalone") || recipe.npcCount() != 0 || recipe.rightClasses().length == 0 || distance <= 0
			|| setup == null || !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), List.of())))
		{ throw new Unsupported("EXACT_PVP_EQUIPMENT_FIXTURE"); }
		try (var profile = AcademyProfile071.span(AcademyProfile071.Stage.SCENE_SETUP, -1))
		{
			return open(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), 0, recipe.fixtureSeed(),
				recipe.loadout(), 0, distance, weapon, "ordinary", false, null, false, null, setup, () -> false, equipmentSeed);
		}
	}

	private static AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon, String encounter, boolean prepareServitors,
		Skill requested, boolean pinnedPet, Skill pinnedSummoning, AcademyScenarioSpec setup, BooleanSupplier cancelled) throws Exception
	{
		return open(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, petControlItem, openingDistance, openingWeapon,
			encounter, prepareServitors, requested, pinnedPet, pinnedSummoning, setup, cancelled, seed);
	}

	private static AcademyActors open(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount,
		long seed, String loadout, int petControlItem, int openingDistance, WeaponType openingWeapon, String encounter, boolean prepareServitors,
		Skill requested, boolean pinnedPet, Skill pinnedSummoning, AcademyScenarioSpec setup, BooleanSupplier cancelled, long equipmentSeed)
		throws Exception
	{
		if (setup != null && !setup.encounter().equals(encounter)) { throw new Unsupported("EXACT_ENCOUNTER_MISMATCH"); }
		if (setup != null && setup.npcs().stream().anyMatch(npc -> deferredEpicNpc(npc.id())))
		{ throw new Unsupported("ACADEMY_RAID_SCOPE"); }
		if (setup != null && setup.npcs().stream().anyMatch(npc -> UNAVAILABLE_NPC_SOURCES.containsKey(npc.id())))
		{ throw new Unsupported("ACADEMY_NPC_SOURCE_UNAVAILABLE"); }
		if (AcademyChestUnlock068.isEncounter(encounter) && (setup == null || !AcademyChestUnlock068.supports(requested)
			|| petControlItem != 0 || pinnedPet || pinnedSummoning != null))
		{ throw new Unsupported("EXACT_CHEST_SOURCE"); }
		final var paganGate = AcademyPaganKeys068.gate(encounter);
		final boolean doorLesson = AcademyDoorUnlock068.isEncounter(encounter) || paganGate != null;
		if (doorLesson && (setup == null || petControlItem != 0 || pinnedPet || pinnedSummoning != null
			|| (paganGate == null ? !AcademyDoorUnlock068.supports(requested) || !AcademyDoorUnlock068.roster(setup.npcs())
				: !AcademyPaganKeys068.roster(paganGate, setup.npcs()))))
		{ throw new Unsupported("EXACT_DOOR_SOURCE"); }
		if (encounter.startsWith("raid:"))
		{
			if (!encounter.equals("raid:stock")) { throw new Unsupported("ACADEMY_RAID_SCOPE"); }
			if (leftClasses.length < AcademyScenarioSpec.MIN_RAID_PARTY || rightClasses.length > 0 || npcCount == 0)
			{ throw new Unsupported("ACADEMY_RAID_PARTY"); }
		}
		if (!booted || quarantined || active != null) { throw new IllegalStateException("ACADEMY_WORKER_NOT_IDLE"); }
		StockCombatTrainingCapture.requireDatabaseFree();
		if (leftClasses.length < 1 || leftClasses.length > 9 || rightClasses.length > 9 || npcCount < 0 || npcCount > 9
			|| rightClasses.length + npcCount < 1 || rightClasses.length + npcCount > 9 || !loadouts().contains(loadout))
		{ throw new IllegalArgumentException("INVALID_ACADEMY_RECIPE"); }
		final var leftSpecs = setup == null ? java.util.Collections.nCopies(leftClasses.length, new AcademyScenarioSpec.Actor(level, loadout)) : setup.left();
		final var rightSpecs = setup == null ? java.util.Collections.nCopies(rightClasses.length, new AcademyScenarioSpec.Actor(level, loadout)) : setup.right();
		final int unavailableItem = AcademyEquipment066.unavailableStockItem(setup);
		if (unavailableItem != 0) { throw new Unsupported("EXACT_STOCK_ITEM_SOURCE_UNAVAILABLE:" + unavailableItem); }
		validateRoster(leftClasses, leftSpecs);
		validateRoster(rightClasses, rightSpecs);
		final var flight = org.l2jmobius.gameserver.phantoms.combat.AcademyGraciaCombat068.form(encounter);
		final boolean venom = org.l2jmobius.gameserver.phantoms.combat.AcademyVenomRaid068.exercise(setup);
		final int seedTemplate = AcademySeedInfinity068.template(encounter);
		final int pailakaTemplate = AcademyPailakaSupport068.template(encounter);
		final int silenosSpear = AcademyPailakaSilenos068.spear(encounter);
		final int dragonTemplate = AcademyPailakaDragon068.template(encounter);
		final int kegTemplate = AcademyPailakaPowderKeg068.template(encounter);
		final var chamber = AcademyChamberTreasure068.stage(encounter);
		if (dragonTemplate > 0 && !AcademyPailakaDragon068.admits(setup, AcademyPailakaDragon068.rank(encounter)))
		{ throw new Unsupported("EXACT_PAILAKA_DRAGON_ROSTER"); }
		final int keyTemplate = paganGate == null ? 0 : paganGate.instanceTemplate();
		final int instanceTemplate = keyTemplate > 0 ? keyTemplate : silenosSpear > 0 ? AcademyPailakaSilenos068.TEMPLATE
			: chamber != null ? chamber.template() : dragonTemplate > 0 ? dragonTemplate
				: kegTemplate > 0 ? kegTemplate : seedTemplate != 0 ? seedTemplate : pailakaTemplate;
		if (instanceTemplate > 0 && (setup == null || petControlItem != 0 || prepareServitors || pinnedSummoning != null))
		{ throw new Unsupported(seedTemplate > 0 ? "EXACT_SEED_INFINITY_PROVIDER" : "EXACT_PAILAKA_CASTLE_PROVIDER"); }
		final var scene = new AcademyActors(instanceTemplate,
			silenosSpear > 0 || keyTemplate > 0 || dragonTemplate > 0 || kegTemplate > 0 || chamber != null);
		if (org.l2jmobius.gameserver.phantoms.combat.AcademyGraciaCombat068.pvp(encounter)) { scene.instance.setPvP(true); }
		scene.paganGate = paganGate;
		active = scene;
		try
		{
			if (keyTemplate > 0)
			{
				final var world = new InstanceWorld();
				world.setInstance(scene.instance);
				if (world.getTemplateId() != keyTemplate) { throw new Unsupported("EXACT_NAMED_DOOR_KEY_TEMPLATE"); }
				InstanceManager.getInstance().addWorld(world);
			}
			final boolean lesson = openingDistance > 0;
			final var reagentCast = setup == null ? null : setup.reagentCast();
			final var grant = reagentCast == null ? null : AcademyMechanics.reagentGrant(SkillData.getInstance().getExactSkill(reagentCast.id(), reagentCast.rank()));
			if (reagentCast != null && grant == null) { throw new Unsupported("EXACT_REAGENT_PRODUCER"); }
			final boolean alignOpposingLead = lesson && (encounter.equals("raid:stock") || seedTemplate > 0 && setup.npcCast() != null
				|| AcademyZoneEfficacy068.zone(encounter) > 0 || AcademyFixedZone068.isEncounter(encounter) || silenosSpear > 0
				|| AcademySwampNpcZone068.isEncounter(encounter) || AcademyChestUnlock068.isEncounter(encounter)
				|| org.l2jmobius.gameserver.phantoms.combat.AcademyQuietField068.exercise(setup));
			final var points = flight != null ? org.l2jmobius.gameserver.phantoms.combat.AcademyGraciaCombat068.formation(leftClasses.length, rightClasses.length, npcCount)
				: venom ? org.l2jmobius.gameserver.phantoms.combat.AcademyVenomRaid068.formation(leftClasses.length)
				: paganGate != null ? paganGate.formation(leftClasses.length) : doorLesson ? AcademyDoorUnlock068.formation(leftClasses.length)
				: kegTemplate > 0 ? AcademyPailakaPowderKeg068.formation(scene.instanceId())
				: AcademyArena.formation(arena, scene.instanceId(), leftClasses.length, rightClasses.length + npcCount, seed,
					openingDistance, alignOpposingLead, setup != null && setup.pairedRaid() && !setup.pairedRaidRecovery());
			if (doorLesson)
			{
				final var ids = paganGate == null ? List.of(AcademyDoorUnlock068.DOOR) : paganGate.doors();
				if (keyTemplate == 0)
				{
					for (int id : ids)
					{
						final var door = new StatSet();
						door.set("DoorId", id);
						scene.instance.addDoor(door);
					}
				}
				scene.instance.spawnDoors();
				scene.lessonDoors = List.copyOf(scene.instance.getDoors());
				scene.lessonDoor = scene.instance.getDoor(ids.getFirst());
				if (ids.stream().anyMatch(id -> scene.instance.getDoor(id) == null)) { throw new Unsupported("EXACT_DOOR_GROUP_FIXTURE"); }
				if (!(paganGate == null ? AcademyDoorUnlock068.admits(scene.lessonDoor, scene.instanceId())
					: AcademyPaganKeys068.admits(paganGate, scene.lessonDoor, scene.instanceId())))
				{ throw new Unsupported("EXACT_DOOR_FIXTURE"); }
			}
			final var random = new SplittableRandom(equipmentSeed);
			final ZoneId playerZone = flight != null ? ZoneId.LANDING : !venom && !doorLesson && kegTemplate == 0 ? ZoneId.PVP : null;
			int index = 0;
			for (int i = 0; i < leftClasses.length; i++)
			{
				final boolean focal = lesson && index == 0;
				scene.createPlayer(scene.left, leftClasses[i], leftSpecs.get(i), points.get(index++), random, focal, focal ? openingWeapon : null,
					i == 0 && grant != null ? grant.id() : 0, playerZone);
			}
			for (int i = 0; i < rightClasses.length; i++)
			{ scene.createPlayer(scene.right, rightClasses[i], rightSpecs.get(i), points.get(index++), random, false, null, 0, flight != null ? ZoneId.LANDING : ZoneId.PVP); }
			if (instanceTemplate > 0 && keyTemplate == 0)
			{
				final var world = new InstanceWorld();
				world.setInstance(scene.instance);
				if (world.getTemplateId() != instanceTemplate)
				{ throw new Unsupported(seedTemplate > 0 ? "EXACT_SEED_INFINITY_INSTANCE" : "EXACT_PAILAKA_CASTLE_INSTANCE"); }
				scene.left.forEach(world::addAllowed);
				InstanceManager.getInstance().addWorld(world);
				if (silenosSpear > 0) { scene.equipSilenosSpear(silenosSpear); }
			}
			scene.party(scene.left);
			scene.party(scene.right);
			if (!loadout.equals("depleted"))
			{
				final Player focal = scene.left.getFirst();
				final var statusLinks = scene.preparePinnedCompanions(setup, petControlItem, pinnedSummoning);
				final Skill command = requested != null && (pinnedPet || pinnedSummoning != null || focal.getKnownSkill(requested.getId()) != requested) ? requested : null;
				final var candidate = pinnedSummoning != null || !pinnedPet && command == null ? null : AcademyLinked066.pet(focal, command, petControlItem);
				if (pinnedPet && candidate == null) { throw new Unsupported("EXACT_PET_COMMAND_UNAVAILABLE"); }
				if (candidate != null && !focal.hasSummon() && !statusLinks.containsKey(focal)) { scene.createPet(focal, candidate.item(), candidate.level()); }
				else if (petControlItem != 0 && !focal.hasSummon()) { scene.createPet(focal, petControlItem, 0); }
				if (prepareServitors || !statusLinks.isEmpty()) { scene.prepareServitors(command, pinnedSummoning, statusLinks, prepareServitors); }
				if (requested != null)
				{
					final Player recipientOwner = switch (requested.getTargetType())
					{
						case PET, SUMMON, OWNER_PET, AREA_SUMMON -> focal;
						case ENEMY_SUMMON -> scene.right.isEmpty() ? null : scene.right.getFirst();
						default -> null;
					};
					if (recipientOwner != null && !recipientOwner.hasSummon())
					{
						final var recipient = AcademyLinked066.pet(recipientOwner, null, 0);
						if (recipient != null) { scene.createPet(recipientOwner, recipient.item(), recipient.level()); }
					}
				}
				if (loadout.equals("form")) { scene.prepareForms(); }
			}
			if (setup != null)
			{
				for (int i = 0; i < scene.left.size(); i++) { prepareBeastShots(scene.left.get(i), setup.left().get(i).beastShots()); }
				for (int i = 0; i < scene.right.size(); i++) { prepareBeastShots(scene.right.get(i), setup.right().get(i).beastShots()); }
				// The actual arena opponents are admitted once equipment cooldowns have elapsed.
				AcademyEquipment066.awaitTalisman(scene.left.getFirst(), requested, cancelled);
				for (var status : setup.statuses())
				{
					if (status.sourceLink() != null || status.itemId() > 0 || status.acquire()
						|| status.source() >= scene.left.size() + scene.right.size()) { continue; }
					final var owner = status.source() < scene.left.size() ? scene.left.get(status.source()) : scene.right.get(status.source() - scene.left.size());
					AcademyEquipment066.awaitTalisman(owner, SkillData.getInstance().getExactSkill(status.id(), status.rank()), cancelled);
				}
			}
			if (npcCount > 0)
			{
				final int focus = setup == null ? -1 : setup.raidFocusSlot();
				final var opponentPoints = points.subList(index, points.size());
				final List<Location> locations = focus > 0 ? new ArrayList<>(opponentPoints) : opponentPoints;
				// Keep boss and minion identities in stock roster order, but give the focal opponent
				// the normal opening position opposite the party lead.
				if (focus > 0) { java.util.Collections.swap(locations, 0, focus); }
				if (setup == null) { scene.createMonsters(npcCount, level, locations, random, encounter); }
				else
				{
					final boolean beastFeed = AcademyBeastFeeding068.isEncounter(encounter);
					final boolean fieldSupport = beastFeed || doorLesson || AcademyZoneEfficacy068.zone(encounter) > 0 || AcademyFixedZone068.isEncounter(encounter)
						|| AcademySwampNpcZone068.isEncounter(encounter);
					if (AcademyNaiaSporeZone068.admits(setup))
					{
						scene.createExactMonsters(setup.npcs().subList(0, 1), locations, "ordinary", false, false, false);
						scene.pendingNaiaSpores = List.copyOf(locations.subList(1, locations.size()));
					}
					else
					{
						scene.createExactMonsters(setup.npcs(), locations, instanceTemplate > 0 || fieldSupport || setup.groundMount()
							? "ordinary" : encounter, setup.pairedRaid(),
							setup.npcCast() != null && setup.npcCast().beastTraining() != null, beastFeed);
					}
				}
			}
			for (Player ally : scene.left)
			{
				for (Player enemy : scene.right)
				{
					if (!enemy.isAutoAttackable(ally) || !ally.isAutoAttackable(enemy)) { throw new Unsupported("STOCK_PVP_REFUSED"); }
				}
			}
			scene.admitted = true;
			return scene;
		}
		catch (Exception | Error failure)
		{
			try { scene.close(); }
			catch (RuntimeException cleanup) { cleanup.addSuppressed(failure); throw cleanup; }
			throw failure;
		}
	}

	private static void validateRoster(int[] classes, List<AcademyScenarioSpec.Actor> specs)
	{
		for (int i = 0; i < classes.length; i++)
		{
			final var profession = PlayerClass.getPlayerClass(classes[i]);
			final var spec = specs.get(i);
			if (profession == null || spec.level() < Math.max(1, PhantomProgressionService.minimumProfessionLevel(profession.level())))
			{ throw new Unsupported("ILLEGAL_PROFESSION_LEVEL:" + classes[i] + "/" + spec.level()); }
			if (!loadouts().contains(spec.loadout())) { throw new Unsupported("UNKNOWN_ACTOR_LOADOUT:" + spec.loadout()); }
		}
	}

	private static final class Owner
	{
		final PhantomIdentityLeaseRegistry.Lease identity;
		PhantomNativeWorkScope scope;
		Player player;
		Player.OutboundSessionAttachment outbound;

		Owner(int id) { identity = PhantomIdentityLeaseRegistry.getInstance().tryAcquire(id, PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM); }
	}

	/** Prepare the same first-seat paperdoll and book as the ordinary recipe, before any arena publication. */
	public static <T> T readDetachedOrdinaryOwner(Recipe recipe, int openingDistance, WeaponType openingWeapon,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		return readDetachedPassiveOwner(recipe, openingDistance, openingWeapon, false, false, null, read);
	}

	/** The lead is equipped before the other seats and before the stock party is formed. */
	public static <T> T readDetachedStockContactLead(Recipe recipe, int distance, WeaponType weapon,
		boolean fixedEquipment,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess()
			|| active != null || distance < 1 || !stockContactFixture(recipe, fixedEquipment) || recipe.npcCount() != 1)
		{ throw new Unsupported("DETACHED_STOCK_CONTACT_SCOPE"); }
		return readDetachedBasicOwner(recipe, recipe.setup().left().getFirst(), weapon, read);
	}

	@FunctionalInterface
	public interface StockContactRead<T>
	{
		T capture(Player attacker, Player defender) throws Exception;
	}

	@FunctionalInterface
	public interface StockPartiesRead<T>
	{
		T capture(List<Player> left, List<Player> right) throws Exception;
	}

	/** Open the original stocked party roles while keeping every projected player unpublished. */
	public static <T> T readDetachedStockParties(Recipe recipe, int distance, WeaponType weapon, StockPartiesRead<T> read) throws Exception
	{
		return readDetachedStockParties(recipe, distance, weapon, false, read);
	}

	/** For conditional state evaluation, autonomous opponents have no predicted action in the detached read. */
	public static <T> T readDetachedStockParties(Recipe recipe, int distance, WeaponType weapon, boolean autonomousOpponent,
		StockPartiesRead<T> read) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess()
			|| active != null || distance < 1 || !stockContactFixture(recipe, true, autonomousOpponent))
		{ throw new Unsupported("DETACHED_STOCK_PARTY_SCOPE"); }
		final var setup = recipe.setup();
		final var equipment = new SplittableRandom(recipe.fixtureSeed());
		final var left = new ArrayList<Player>();
		final var right = new ArrayList<Player>();
		return readDetachedContactSeats(recipe.leftClasses(), setup.left(), left, weapon, true, equipment,
			() -> readDetachedContactSeats(recipe.rightClasses(), setup.right(), right, null, false, equipment,
				() -> readDetachedParty(left, () -> readDetachedParty(right, () -> read.capture(List.copyOf(left), List.copyOf(right))))));
	}

	private static <T> T readDetachedContactSeats(int[] classes, List<AcademyScenarioSpec.Actor> seats, List<Player> actors,
		WeaponType weapon, boolean left, SplittableRandom equipment, java.util.concurrent.Callable<T> read) throws Exception
	{
		final int index = actors.size();
		if (index == seats.size()) { return read.call(); }
		final boolean lead = left && index == 0;
		return readDetachedContactSeat(classes[index], seats.get(index), lead ? weapon : null, lead, equipment, actor ->
		{
			actors.add(actor);
			try { return readDetachedContactSeats(classes, seats, actors, weapon, left, equipment, read); }
			finally { actors.removeLast(); }
		});
	}

	private static <T> T readDetachedParty(List<Player> team, java.util.concurrent.Callable<T> read) throws Exception
	{
		if (team.size() < 2) { return read.call(); }
		final var party = new Party(team.getFirst(), PartyDistributionType.RANDOM);
		// Target handlers read the roster and party level. Unpublished projections have no packet audience or party timer.
		party.getMembers().addAll(team.subList(1, team.size()));
		party.recalculatePartyLevel();
		team.forEach(actor -> actor.setParty(party));
		try { return read.call(); }
		finally
		{
			team.forEach(actor -> actor.setParty(null));
			party.getMembers().clear();
		}
	}

	/** Reproduce the arena's shared equipment RNG in seat order, without publishing or dispatching an actor. */
	public static <T> T readDetachedStockContactPair(Recipe recipe, int distance, WeaponType weapon,
		boolean fixedEquipment,
		StockContactRead<T> read) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess()
			|| active != null || distance < 1 || !stockContactFixture(recipe, fixedEquipment) || recipe.npcCount() != 0)
		{ throw new Unsupported("DETACHED_STOCK_CONTACT_PAIR_SCOPE"); }
		final var setup = recipe.setup();
		final int[] left = recipe.leftClasses();
		final var equipment = new SplittableRandom(recipe.fixtureSeed());
		return readDetachedContactSeat(left[0], setup.left().getFirst(), weapon, true, equipment, attacker ->
		{
			for (int i = 1; i < left.length; i++)
			{
				readDetachedContactSeat(left[i], setup.left().get(i), null, false, equipment, unused -> null);
			}
			return readDetachedContactSeat(recipe.rightClasses()[0], setup.right().getFirst(), null, false, equipment,
				defender -> read.capture(attacker, defender));
		});
	}

	private static <T> T readDetachedContactSeat(int classId, AcademyScenarioSpec.Actor seat, WeaponType weapon, boolean lead,
		SplittableRandom equipment, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		final var profession = PlayerClass.getPlayerClass(classId);
		return StockCombatTrainingCapture.readUnpublished(profession, actor ->
		{
			setInitialOwnerStats(actor, profession, seat.level());
			prepareOwner(actor, profession, seat, equipment, lead, weapon, 0, 0, null);
			actor.setInsideZone(ZoneId.PVP, true);
			return read.capture(actor);
		});
	}

	public static boolean stockContactFixture(Recipe recipe, boolean fixedEquipment)
	{
		return stockContactFixture(recipe, fixedEquipment, false);
	}

	public static boolean stockContactFixture(Recipe recipe, boolean fixedEquipment, boolean autonomousOpponent)
	{
		if (recipe == null || recipe.holdout() || recipe.npcCount() > 1 || recipe.setup() == null) { return false; }
		final var setup = recipe.setup();
		if (!setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))
			|| java.util.stream.Stream.concat(setup.left().stream(), setup.right().stream())
				.anyMatch(seat -> !List.of("budget", "ordinary", "good", "partial", "depleted").contains(seat.loadout())
				|| seat.beastShots() != null || seat.gear() != null && (!fixedEquipment || !fixedContactEquipment(seat.gear())))
			|| java.util.stream.IntStream.concat(Arrays.stream(recipe.leftClasses()), Arrays.stream(recipe.rightClasses()))
				.mapToObj(PlayerClass::getPlayerClass).anyMatch(p -> p == null || p.isSummoner()))
		{ return false; }
		if (recipe.npcCount() == 0) { return true; }
		final var npc = setup.npcs().getFirst();
		final var template = NpcData.getInstance().getTemplate(npc.id());
		return npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level())) && ordinaryTemplateSlot(template)
			&& (autonomousOpponent || !template.isAggressive()) && combatNpcAvailable(npc.id()) && template.getLevel() == npc.level();
	}

	private static boolean fixedContactEquipment(AcademyScenarioSpec.Gear gear)
	{
		return gear.shot() == AcademyScenarioSpec.Shot.NONE && gear.supplies().isEmpty() && gear.pieces().stream().allMatch(piece ->
		{
			final var item = ItemData.getInstance().getTemplate(piece.id());
			return item != null && piece.augment() == null && piece.mana() == -1 && item.getDuration() <= 0 && item.getTime() == -1;
		});
	}

	/** The same quiet owner preparation, with the exact stock paperdoll where supplied. */
	public static <T> T readDetachedPassiveOwner(Recipe recipe, int openingDistance, WeaponType openingWeapon, AcademyEquipment066.AugmentRoutes routes,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		return readDetachedPassiveOwner(recipe, openingDistance, openingWeapon, true, false, routes, read);
	}

	/** A passive observes the opening paperdoll, including a stock charge already prepared through the normal handler. */
	public static <T> T readDetachedEquippedPassiveOwner(Recipe recipe, int openingDistance, WeaponType openingWeapon,
		AcademyEquipment066.AugmentRoutes routes, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		return readDetachedPassiveOwner(recipe, openingDistance, openingWeapon, true, true, routes, read);
	}

	private static <T> T readDetachedPassiveOwner(Recipe recipe, int openingDistance, WeaponType openingWeapon, boolean exactGear, boolean preparedCharge,
		AcademyEquipment066.AugmentRoutes routes, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		final var owner = detachedPassiveOwner(recipe, openingDistance);
		final var gear = owner.gear();
		if (gear != null && (!exactGear || !preparedCharge && gear.shot() != AcademyScenarioSpec.Shot.NONE
			|| gear.pieces().stream().anyMatch(piece -> piece.mana() != -1)))
		{
			throw new Unsupported("DETACHED_ORDINARY_OWNER_GEAR");
		}
		if (gear != null && preparedCharge && (gear.pieces().stream().anyMatch(piece ->
		{
			final var item = ItemData.getInstance().getTemplate(piece.id());
			return item == null || item.getDuration() > 0 || item.getTime() != -1;
		}) || gear.supplies().stream().anyMatch(supply ->
			ItemData.getInstance().getTemplate(supply.id()) instanceof EtcItem item && AcademyEquipment066.inventoryCombatRune(item) != null)))
		{
			throw new Unsupported("DETACHED_PASSIVE_OWNER_ACTIVE_SUPPLY");
		}
		return readDetachedBasicOwner(recipe, owner, openingWeapon, routes, read);
	}

	private record PassiveBookRank(Skill initial, Skill reached) { }

	/** Read the same legal class book used by the native scene, including its active subclass seat. */
	public static <T> T readAcquisitionBook(int classId, int level, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		final var profession = PlayerClass.getPlayerClass(classId);
		if (!profession.equalsOrChildOf(PlayerClass.INSPECTOR))
		{ return StockCombatTrainingCapture.auditBook058(classId, level, read); }
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess() || active != null)
		{ throw new Unsupported("DETACHED_ACQUISITION_BOOK_SCOPE"); }
		return StockCombatTrainingCapture.readUnpublished(profession, player ->
		{
			setInitialOwnerStats(player, profession, level);
			availableOwnerRanks(player, profession, level).stream()
				.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel))
				.forEach(skill -> player.addSkill(skill, false));
			return read.capture(player);
		});
	}

	/** Open the unpublished stock book at an already-reached passive rank. */
	public static <T> T readDetachedPreparedPassive(Recipe recipe, int openingDistance, WeaponType openingWeapon, Skill initial, Skill reached,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		final var owner = detachedPassiveOwner(recipe, openingDistance);
		if (owner.gear() != null || !owner.loadout().equals("ordinary") || !initial.isPassive() || !reached.isPassive()
			|| initial.getId() != reached.getId() || initial.getLevel() >= reached.getLevel() || reached.getLevel() < 100)
		{ throw new Unsupported("DETACHED_PREPARED_PASSIVE_SCOPE"); }
		return readDetachedBasicOwner(recipe, owner, openingWeapon, null, new PassiveBookRank(initial, reached), read);
	}

	private static AcademyScenarioSpec.Actor detachedPassiveOwner(Recipe recipe, int openingDistance)
	{
		final var setup = recipe.setup();
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess() || active != null
			|| recipe.holdout() || setup == null || setup.left().size() != 1
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))
			|| !setup.encounter().equals("ordinary") || openingDistance < 1 || recipe.loadout().equals("form")
			|| setup.left().getFirst().beastShots() != null)
		{ throw new Unsupported("DETACHED_ORDINARY_OWNER_SCOPE"); }
		return setup.left().getFirst();
	}

	/** Read the untouched opening book and paperdoll of an ordinary exact solo recipe. */
	public static <T> T readDetachedBasicOwner(Recipe recipe, WeaponType openingWeapon,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess() || active != null
			|| !detachedBasicFixture(recipe))
		{ throw new Unsupported("DETACHED_BASIC_OWNER_SCOPE"); }
		return readDetachedBasicOwner(recipe, recipe.setup().left().getFirst(), openingWeapon, read);
	}

	/** Materialize the exact paperdoll once for multiple stock Henna variants. */
	public static <T> T readDetachedDyeBase(Recipe recipe, WeaponType openingWeapon,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess() || active != null
			|| !detachedDyeFixture(recipe))
		{ throw new Unsupported("DETACHED_DYE_OWNER_SCOPE"); }
		final var spec = recipe.setup().left().getFirst();
		final var gear = spec.gear();
		final var base = new AcademyScenarioSpec.Gear(gear.pieces(), gear.supplies(), gear.shot(), gear.shots());
		return readDetachedBasicOwner(recipe, new AcademyScenarioSpec.Actor(spec.level(), spec.loadout(), base), openingWeapon, read);
	}

	private static <T> T readDetachedBasicOwner(Recipe recipe, AcademyScenarioSpec.Actor spec, WeaponType openingWeapon,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		return readDetachedBasicOwner(recipe, spec, openingWeapon, null, read);
	}

	public static <T> T readDetachedAugmented(Recipe recipe, WeaponType openingWeapon, boolean stripped,
		AcademyEquipment066.AugmentRoutes routes, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || !DatabaseFactory.isDisabledForProcess() || active != null
			|| !detachedAugmentFixture(recipe))
		{ throw new Unsupported("DETACHED_AUGMENT_OWNER_SCOPE"); }
		final var actor = recipe.setup().left().getFirst();
		if (!stripped) { return readDetachedBasicOwner(recipe, actor, openingWeapon, routes, read); }
		final var item = actor.gear().pieces().getFirst();
		final var base = new AcademyScenarioSpec.Piece(item.id(), item.enchant(), item.attributes());
		final var gear = new AcademyScenarioSpec.Gear(List.of(base), List.of(), AcademyScenarioSpec.Shot.NONE, 0);
		return readDetachedBasicOwner(recipe, new AcademyScenarioSpec.Actor(actor.level(), actor.loadout(), gear), openingWeapon, routes, read);
	}

	private static <T> T readDetachedBasicOwner(Recipe recipe, AcademyScenarioSpec.Actor spec, WeaponType openingWeapon,
		AcademyEquipment066.AugmentRoutes routes, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		return readDetachedBasicOwner(recipe, spec, openingWeapon, routes, null, read);
	}

	private static <T> T readDetachedBasicOwner(Recipe recipe, AcademyScenarioSpec.Actor spec, WeaponType openingWeapon,
		AcademyEquipment066.AugmentRoutes routes, PassiveBookRank passive, StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		final var profession = PlayerClass.getPlayerClass(recipe.leftClasses()[0]);
		return StockCombatTrainingCapture.readUnpublished(profession, actor ->
		{
			setInitialOwnerStats(actor, profession, recipe.level());
			prepareOwner(actor, profession, spec, new SplittableRandom(recipe.fixtureSeed()), true, openingWeapon, 0, 0, routes, passive);
			return read.capture(actor);
		});
	}

	public static boolean detachedBasicFixture(Recipe recipe)
	{
		return detachedExactBasicFixture(recipe) && recipe.setup().left().getFirst().gear().dyes().isEmpty();
	}

	public static boolean detachedDyeFixture(Recipe recipe)
	{
		return detachedExactBasicFixture(recipe) && !recipe.setup().left().getFirst().gear().dyes().isEmpty();
	}

	private static boolean detachedExactBasicFixture(Recipe recipe)
	{
		return detachedPlainSoloFixture(recipe) && recipe.setup().left().getFirst().gear().pieces().stream()
			.allMatch(piece -> piece.augment() == null && piece.mana() == -1 && ItemData.getInstance().getTemplate(piece.id()) instanceof Weapon);
	}

	public static boolean detachedAugmentFixture(Recipe recipe)
	{
		if (!detachedPlainSoloFixture(recipe)) { return false; }
		final var gear = recipe.setup().left().getFirst().gear();
		if (gear.pieces().size() != 1 || !gear.dyes().isEmpty()) { return false; }
		final var piece = gear.pieces().getFirst();
		return piece.augment() != null && piece.mana() == -1;
	}

	private static boolean detachedPlainSoloFixture(Recipe recipe)
	{
		return detachedEquipmentOpeningFixture(recipe) && recipe.setup().left().getFirst().gear().pieces().size() <= 1;
	}

	/** Exact ordinary paperdoll with no launch-time consumable or expiring item. */
	public static boolean detachedEquipmentOpeningFixture(Recipe recipe)
	{
		if (recipe == null || recipe.holdout() || recipe.setup() == null || recipe.leftClasses().length != 1
			|| recipe.rightClasses().length != 0 || recipe.npcCount() != 1 || !recipe.loadout().equals("ordinary")) { return false; }
		final var setup = recipe.setup();
		if (!setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))) { return false; }
		final var actor = setup.left().getFirst();
		final var gear = actor.gear();
		if (!actor.loadout().equals("ordinary") || actor.beastShots() != null || gear == null
			|| gear.shot() != AcademyScenarioSpec.Shot.NONE || !gear.supplies().isEmpty()
			|| gear.pieces().stream().anyMatch(piece -> piece.mana() != -1)) { return false; }
		final var npc = setup.npcs().getFirst();
		final var template = NpcData.getInstance().getTemplate(npc.id());
		return npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level())) && ordinaryTemplateSlot(template)
			&& combatNpcAvailable(npc.id()) && template.getLevel() == npc.level();
	}

	/** Exercise the ordinary formation in the native instance without publishing any actor. */
	public static synchronized List<Location> inspectOrdinaryFormation(Recipe recipe, int openingDistance)
	{
		final var setup = recipe.setup();
		final int left = recipe.leftClasses().length;
		final int right = recipe.rightClasses().length + recipe.npcCount();
		if (!booted || quarantined || active != null || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalStateException("ACADEMY_WORKER_NOT_IDLE"); }
		StockCombatTrainingCapture.requireDatabaseFree();
		if (openingDistance < 1 || recipe.holdout() || left < 1 || left > 9 || right < 1 || right > 9
			|| recipe.rightClasses().length != 0 && recipe.npcCount() != 0
			|| setup == null || !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs())))
		{ throw new Unsupported("ORDINARY_FORMATION_SCOPE"); }
		try (var scene = new AcademyActors(0, false))
		{
			active = scene;
			if (!scene.instance.getDoors().isEmpty()) { throw new Unsupported("ORDINARY_FORMATION_DYNAMIC_DOORS"); }
			return AcademyArena.formation(recipe.arena(), scene.instanceId(), left, right, recipe.fixtureSeed(), openingDistance, false);
		}
	}

	public static boolean transientInventoryRequested()
	{
		return Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& Boolean.getBoolean("phantom.academy.transientInventory");
	}

	private void createPlayer(List<Player> team, int clazz, AcademyScenarioSpec.Actor setup, Location at, SplittableRandom random,
		boolean lesson, WeaponType openingWeapon, int omittedReagent, ZoneId expectedZone) throws Exception
	{
		final int level = setup.level();
		final int id = IDS.incrementAndGet();
		final var owner = new Owner(id);
		if (owner.identity == null) { throw new IllegalStateException("ACADEMY_LEASE_CONFLICT"); }
		owners.add(owner);
		final var profession = PlayerClass.getPlayerClass(clazz);
		final var player = StockCombatTrainingCapture.unpublished(id, profession, "ACADEMY_" + id, value ->
		{
			owner.player = value;
			owner.scope = new PhantomNativeWorkScope(this, value, owner.identity, id, null, id);
			value.attachNativeWorkOwner(owner.scope);
		});
		owner.outbound = player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512));
		if (setup.gear() != null || setup.beastShots() != null) { owner.scope.preserveAcademyStockShotProfile(); }
		if (transientInventoryRequested()) { owner.scope.enableAcademyTransientInventory(); }
		final var setName = Player.class.getDeclaredMethod("setUnpublishedCreationName", String.class);
		setName.setAccessible(true);
		setName.invoke(player, "Academy" + id);
		setInitialOwnerStats(player, profession, level);
		if (paganGate != null && paganGate.instanceTemplate() > 0)
		{
			final var world = InstanceManager.getInstance().getWorld(instanceId());
			if (world == null || world.getTemplateId() != paganGate.instanceTemplate() || team != left)
			{ throw new Unsupported("EXACT_NAMED_DOOR_KEY_MEMBER"); }
			world.addAllowed(player);
			player.setInstanceId(instanceId());
		}
		final int key = paganGate != null && team == left && team.isEmpty() ? paganGate.item() : 0;
		prepareOwner(player, profession, setup, random, lesson, openingWeapon, omittedReagent, key);
		player.setOnlineStatus(true, false);
		player.setInstanceId(instanceId());
		player.spawnMe(at.getX(), at.getY(), at.getZ());
		player.revalidateZone(true);
		if (expectedZone != null && !player.isInsideZone(expectedZone) || expectedZone != ZoneId.LANDING && player.isInsideZone(ZoneId.PEACE)
			|| World.getInstance().findObject(id) != player || !owner.scope.isCurrent())
		{ throw new Unsupported("PLAYER_SPAWN_OR_STOCK_ZONE_REFUSED"); }
		team.add(player);
		// Item resolves an inventory rune's owner through World.
		AcademyEquipment066.acquireInventoryRunes(player, setup.gear());
	}

	private static void setInitialOwnerStats(Player player, PlayerClass profession, int level) throws ReflectiveOperationException
	{
		if (profession.equalsOrChildOf(PlayerClass.FEMALE_SOLDIER)) { player.getAppearance().setFemale(); }
		StockCombatTrainingCapture.setupStockActor(player, level);
		if (player.getLevel() != level) { throw new Unsupported("NATIVE_PLAYER_LEVEL_MISMATCH:" + profession.getId() + "/" + level); }
	}

	private static void prepareOwner(Player player, PlayerClass profession, AcademyScenarioSpec.Actor setup, SplittableRandom random,
		boolean lesson, WeaponType openingWeapon, int omittedReagent, int key) throws ReflectiveOperationException
	{
		prepareOwner(player, profession, setup, random, lesson, openingWeapon, omittedReagent, key, null);
	}

	private static void prepareOwner(Player player, PlayerClass profession, AcademyScenarioSpec.Actor setup, SplittableRandom random,
		boolean lesson, WeaponType openingWeapon, int omittedReagent, int key, AcademyEquipment066.AugmentRoutes routes) throws ReflectiveOperationException
	{
		prepareOwner(player, profession, setup, random, lesson, openingWeapon, omittedReagent, key, routes, null);
	}

	private static void prepareOwner(Player player, PlayerClass profession, AcademyScenarioSpec.Actor setup, SplittableRandom random,
		boolean lesson, WeaponType openingWeapon, int omittedReagent, int key, AcademyEquipment066.AugmentRoutes routes, PassiveBookRank passive)
		throws ReflectiveOperationException
	{
		final int level = setup.level();
		final String loadout = setup.loadout();
		final var ranks = availableOwnerRanks(player, profession, level);
		final int replacement = passive == null ? 0 : passive.initial().getId();
		if (passive != null && ranks.stream().filter(skill -> skill.getId() == replacement).max(Comparator.comparingInt(Skill::getLevel))
			.orElse(null) != passive.initial())
		{ throw new Unsupported("DETACHED_PREPARED_PASSIVE_BOOK"); }
		final Unsupported[] refused = { null };
		PlayerNativeWork.run(player, "ACADEMY_PREPARE", () ->
		{
			ranks.stream().filter(skill -> skill.getId() != replacement).sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel))
				.forEach(skill -> player.addSkill(skill, false));
			if (player.getExpertiseLevel() != PhantomCombatStockLoadout.expertiseAt(profession, level)) { throw new IllegalStateException("EXPERTISE_MISMATCH"); }
			try
			{
				if (setup.gear() == null) { equip(player, loadout, random, lesson, openingWeapon, omittedReagent); }
				else { AcademyEquipment066.exact(player, setup.gear(), openingWeapon, key, routes); }
			}
			catch (Unsupported unavailable) { refused[0] = unavailable; return; }
			if (passive != null)
			{
				if (player.getKnownSkill(replacement) != null) { refused[0] = new Unsupported("DETACHED_PREPARED_PASSIVE_PROVIDER"); return; }
				player.addSkill(passive.reached(), false);
			}
			player.refreshExpertisePenalty();
			player.fullRestore();
			if (loadout.equals("partial")) { player.setCurrentMp(player.getMaxMp() * 0.55); }
			if (loadout.equals("depleted")) { player.setCurrentMp(player.getMaxMp() * 0.12); }
		});
		if (refused[0] != null) { throw refused[0]; }
	}

	private static java.util.Collection<Skill> availableOwnerRanks(Player player, PlayerClass profession, int level)
		throws ReflectiveOperationException
	{
		if (profession.equalsOrChildOf(PlayerClass.INSPECTOR)) { setupInspector(player, profession, level); }
		return SkillTreeData.getInstance().getAllAvailableSkills(player, profession, false, true, false);
	}

	/** Stock VillageMaster admits Inspector after a second level-75 subclass. These rows exist only in memory. */
	private static void setupInspector(Player player, PlayerClass activeClass, int level) throws ReflectiveOperationException
	{
		if (level < PlayerConfig.BASE_SUBCLASS_LEVEL || level > PlayerConfig.MAX_SUBCLASS_LEVEL) { throw new Unsupported("SUBCLASS_LEVEL_LIMIT"); }
		player.setBaseClass(PlayerClass.FEMALE_SOUL_HOUND.getId());
		player.getStat().setLevel((byte) 76);
		final var experience = ExperienceData.getInstance();
		final int[] classes = { PlayerClass.BERSERKER.getId(), PlayerClass.ARBALESTER.getId(), activeClass.getId() };
		for (int i = 0; i < classes.length; i++)
		{
			final int rank = i == 2 ? level : 75;
			player.getSubClasses().put(i + 1, new SubClassHolder(classes[i], experience.getExpForLevel(rank), 0, (byte) rank, i + 1));
		}
		final var index = Player.class.getDeclaredField("_classIndex");
		index.setAccessible(true);
		index.setInt(player, 3);
		if (player.getLevel() != level || !player.isSubClassActive()) { throw new IllegalStateException("NATIVE_SUBCLASS_CONTEXT"); }
	}

	private void createPet(Player owner, int controlId, int requestedLevel)
	{
		final var data = PetDataTable.getInstance().getPetDataByItemId(controlId);
		final var controlTemplate = ItemData.getInstance().getTemplate(controlId);
		if (data == null || controlTemplate == null || !controlTemplate.checkCondition(owner, owner, false)
			|| data.getFood().isEmpty() && !AcademyLinked066.withoutFood(data)
			|| data.getMinLevel() > owner.getLevel() || owner.hasSummon()) { throw new Unsupported("PET_CONTROL_UNAVAILABLE"); }
		final var nativeTemplate = NpcData.getInstance().getTemplate(data.getNpcId());
		final int petLevel = data.isSynchLevel() ? Math.min(owner.getLevel(), data.getMaxLevel()) : requestedLevel == 0 ? data.getMinLevel() : requestedLevel;
		if (petLevel < data.getMinLevel() || petLevel > Math.min(owner.getLevel(), data.getMaxLevel())) { throw new Unsupported("PET_LEVEL_UNAVAILABLE"); }
		if (nativeTemplate == null || data.getPetLevelData(petLevel) == null
			|| data.getFood().isEmpty() && !AcademyLinked066.controllableAt(data, petLevel)) { throw new Unsupported("PET_STOCK_LEVEL_UNAVAILABLE"); }
		if (data.getFood().isEmpty() && owner.getNativeWorkOwner() instanceof PhantomNativeWorkScope scope)
		{ scope.preserveAcademyStockShotProfile(); }
		PlayerNativeWork.run(owner, "ACADEMY_PET_PREPARATION", () ->
		{
			final var control = add(owner, controlId, 1);
			final Pet pet = nativeTemplate.isType("BabyPet") ? new org.l2jmobius.gameserver.model.actor.instance.BabyPet(nativeTemplate, owner, control, (byte) petLevel)
			{
				@Override public void storeMe() { }
			} : new Pet(nativeTemplate, owner, control, (byte) petLevel)
			{
				@Override public void storeMe() { }
			};
			owner.setPet(pet);
			World.getInstance().addPet(owner.getObjectId(), pet);
			final var foodId = data.getFood().stream().min(Integer::compareTo);
			if (foodId.isPresent())
			{
				final var food = new Item(foodId.get()) { @Override public void updateDatabase(boolean force) { } };
				food.setCount(8);
				if (pet.getInventory().addItem(ItemProcessType.REWARD, food, owner, pet) != food) { throw new IllegalStateException("PET_FOOD_REFUSED"); }
			}
			control.setEnchantLevel(petLevel);
			pet.setCurrentFed(pet.getMaxFed());
			pet.fullRestore();
			pet.spawnMe();
			pet.startFeed();
			if (!pet.isSpawned() || pet.getOwner() != owner || pet.getInstanceId() != instanceId()) { throw new IllegalStateException("PET_SPAWN_REFUSED"); }
		});
	}

	private record Summoning(Player owner, Skill rank, long before, double mpBefore, long deadline) { }

	private Map<Player, Skill> preparePinnedCompanions(AcademyScenarioSpec setup, int focalPet, Skill focalServitor)
	{
		if (setup == null) { return Map.of(); }
		final var summons = new java.util.LinkedHashMap<Player, Skill>();
		for (var entry : setup.linkedActors().entrySet())
		{
			final int index = entry.getKey();
			final var owner = index < left.size() ? left.get(index) : right.get(index - left.size());
			final var link = entry.getValue();
			if (link.pet())
			{
				if (index == 0 && (focalServitor != null || focalPet != 0 && focalPet != link.id()))
				{ throw new Unsupported("STATUS_COMPANION_CONFLICT"); }
				createPet(owner, link.id(), link.rank());
				if (owner.getSummon().getLevel() != link.rank()) { throw new Unsupported("EXACT_STATUS_PET_LEVEL"); }
				continue;
			}
			final var exact = SkillData.getInstance().getExactSkill(link.id(), link.rank());
			if (exact == null || AcademyLinked066.servitor(exact) == null || index == 0 && (focalPet != 0 || focalServitor != null && focalServitor != exact))
			{ throw new Unsupported("EXACT_STATUS_SERVITOR_SOURCE:" + link.id()); }
			summons.put(owner, exact);
		}
		return summons;
	}

	private static void prepareBeastShots(Player owner, AcademyScenarioSpec.BeastShots gear)
	{
		if (gear == null) { return; }
		final var summon = owner.getSummon();
		if (summon == null || !summon.isSpawned() || summon.getOwner() != owner)
		{ throw new Unsupported("EXACT_BEAST_SHOT_COMPANION"); }
		if (gear.mode() == AcademyScenarioSpec.Shot.NONE) { return; }
		final var template = ItemData.getInstance().getTemplate(gear.item());
		final var shot = template instanceof EtcItem etc ? AcademyEquipment066.beastShotSource(etc) : null;
		if (shot == null || shot.mode() != gear.mode() || !template.checkCondition(owner, owner, true)
			|| owner.getInventory().getInventoryItemCount(gear.item(), -1) != 0)
		{ throw new Unsupported("EXACT_BEAST_SHOT_ITEM:" + gear.item()); }
		final boolean physical = gear.mode() == AcademyScenarioSpec.Shot.SS;
		final int cost = physical ? summon.getSoulShotsPerHit() : summon.getSpiritShotsPerHit();
		if (cost <= 0) { throw new Unsupported("EXACT_BEAST_SHOT_COST:" + gear.item()); }
		if (gear.count() == 0) { return; }
		final var item = add(owner, gear.item(), gear.count());
		if (gear.count() < cost) { return; }
		final ShotType type = physical ? ShotType.SOULSHOTS : gear.mode() == AcademyScenarioSpec.Shot.SPS ? ShotType.SPIRITSHOTS : ShotType.BLESSED_SPIRITSHOTS;
		PlayerNativeWork.run(owner, "ACADEMY_BEAST_SHOT_SETUP", () ->
		{
			if (gear.automatic())
			{
				owner.addAutoSoulShot(gear.item());
				summon.rechargeShots(physical, !physical);
			}
			else
			{
				final var handler = ItemHandler.getInstance().getHandler(item.getEtcItem());
				if (handler == null || !handler.onItemUse(owner, item, false))
				{ throw new Unsupported("EXACT_BEAST_SHOT_HANDLER:" + gear.item()); }
			}
		});
		if (!summon.isChargedShot(type) || owner.getInventory().getInventoryItemCount(gear.item(), -1) != gear.count() - cost)
		{ throw new Unsupported("EXACT_BEAST_SHOT_DEBIT:" + gear.item()); }
	}

	/** Activate only a learned, legal, self-targeted stock form. The effect handler owns the skill bar and stats. */
	private void prepareForms() throws InterruptedException
	{
		boolean observed = false;
		for (Owner owner : owners)
		{
			final Player actor = owner.player;
			final Skill skill = actor.getAllSkills().stream().filter(s -> s.isActive() && !s.isToggle()
				&& s.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF && !actor.isSkillDisabled(s)
				&& PhantomSkillInventory.composition(s).components().stream().anyMatch(c -> c.handler().equals("Transformation"))
				&& s.checkCondition(actor, actor, false) && s.checkCondition(actor, actor, true))
				.min(Comparator.comparingInt(Skill::getId)).orElse(null);
			if (skill == null) { continue; }
			final boolean[] issued = { false };
			final double mpBefore = actor.getCurrentMp();
			PlayerNativeWork.run(actor, "ACADEMY_FORM", () -> { actor.setTarget(actor); issued[0] = actor.useMagic(skill, false, true); });
			if (!issued[0]) { throw new Unsupported("NATIVE_FORM_CAST_REFUSED:" + skill.getId()); }
			final long deadline = System.nanoTime() + (actor.calculateSkillCastTime(skill) + 3000L) * 1_000_000L;
			while ((actor.getTransformation() == null || !actor.isAffectedBySkill(skill.getId())) && System.nanoTime() < deadline) { Thread.sleep(20); }
			if (actor.getTransformation() == null || !actor.isAffectedBySkill(skill.getId())) { throw new Unsupported("NATIVE_FORM_NOT_OBSERVED:" + skill.getId()); }
			observed = true;
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_FORM owner=%d skill=%d rank=%d transform=%d mpBefore=%.2f mpAfter=%.2f%n",
				actor.getObjectId(), skill.getId(), skill.getLevel(), actor.getTransformation().getId(), mpBefore, actor.getCurrentMp());
		}
		if (!observed) { throw new Unsupported("NO_LEGAL_LEARNED_FORM"); }
	}

	private void prepareServitors(Skill command, Skill pinned, Map<Player, Skill> statusLinks, boolean automatic) throws InterruptedException
	{
		final String mode = System.getProperty("phantom.academy.servitors", "auto");
		if (mode.equals("off"))
		{
			if (!statusLinks.isEmpty()) { throw new Unsupported("EXACT_STATUS_SERVITOR_MODE"); }
			return;
		}
		if (!mode.equals("auto") && !mode.equals("required")) { throw new IllegalArgumentException("UNKNOWN_SERVITOR_MODE"); }
		final var casting = new ArrayList<Summoning>();
		for (Owner resource : owners)
		{
			final var p = resource.player;
			final Skill status = statusLinks.get(p);
			if (!automatic && status == null) { continue; }
			final Skill exact = status == null && p == left.getFirst() ? pinned : status;
			final boolean targeted = exact != null || p == left.getFirst() && command != null;
			if (p.hasSummon() || !targeted && !p.getPlayerClass().isSummoner() && !mode.equals("required")) { continue; }
			final var skill = p.getSkills().values().stream().filter(s -> s.isActive() && !s.isToggle()
				&& (s.getItemConsumeId() > 0 && s.getItemConsumeCount() > 0 && p.getInventory().getInventoryItemCount(s.getItemConsumeId(), -1) >= s.getItemConsumeCount()
					|| exact == s && s.getItemConsumeId() <= 0 && s.getItemConsumeCount() <= 0)
				&& PhantomSkillInventory.composition(s).components().stream().anyMatch(c -> c.handler().equals("Summon")))
				.filter(s -> !p.isSkillDisabled(s) && s.checkCondition(p, p, false) && s.checkCondition(p, p, true))
				.filter(s -> exact == null || s == exact)
				.filter(s -> exact == s || p.getPlayerClass().isSummoner() || mode.equals("required") || AcademyLinked066.servitorCommands(s).contains(command))
				.sorted(Comparator.comparing((Skill s) -> targeted && command != null && !AcademyLinked066.servitorCommands(s).contains(command))
					.thenComparingInt(Skill::getId)).findFirst().orElse(null);
			if (skill == null)
			{
				if (status != null) { throw new Unsupported("EXACT_STATUS_SERVITOR_NOT_LEARNED_OR_PAID:" + status.getId()); }
				continue;
			}
			final long before = p.getInventory().getInventoryItemCount(skill.getItemConsumeId(), -1);
			final double mp = p.getCurrentMp();
			final boolean[] issued = { false };
			PlayerNativeWork.run(p, "ACADEMY_SERVITOR_CAST", () -> { p.setTarget(p); issued[0] = p.useMagic(skill, false, true); });
			if (!issued[0]) { throw new Unsupported("NATIVE_SERVITOR_CAST_REFUSED:" + skill.getId()); }
			final long timeoutMs = Math.max(2000L, p.calculateSkillCastTime(skill) + 3000L);
			casting.add(new Summoning(p, skill, before, mp, System.nanoTime() + timeoutMs * 1_000_000L));
		}
		if (mode.equals("required") && casting.isEmpty()) { throw new Unsupported("NO_LEGAL_PAID_SERVITOR"); }
		for (var cast : casting)
		{
			final var p = cast.owner();
			while ((p.getSummon() == null || !p.getSummon().isSpawned() || p.isCastingNow() || p.isCastingSimultaneouslyNow())
				&& System.nanoTime() < cast.deadline()) { Thread.sleep(15); }
			if (!(p.getSummon() instanceof Servitor link) || !link.isSpawned() || link.getOwner() != p || link.getInstanceId() != instanceId()
				|| p.isCastingNow() || p.isCastingSimultaneouslyNow()
				|| link.getReferenceSkill() != cast.rank().getId() || link.getReferenceSkillRank() != cast.rank().getLevel()
				|| p.getInventory().getInventoryItemCount(cast.rank().getItemConsumeId(), -1) != cast.before() - cast.rank().getItemConsumeCount())
			{ throw new Unsupported("NATIVE_PAID_SERVITOR_NOT_OBSERVED:" + cast.rank().getId()); }
			link.setRestoreSummon(true);
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_SERVITOR owner=%d npc=%d skill=%d rank=%d item=%d paid=%d mpBefore=%.2f mpAfter=%.2f%n",
				p.getObjectId(), link.getId(), cast.rank().getId(), cast.rank().getLevel(), cast.rank().getItemConsumeId(),
				cast.rank().getItemConsumeCount(), cast.mpBefore(), p.getCurrentMp());
		}
	}

	public static boolean hasTrainingParty(int seats)
	{
		return seats >= 2;
	}

	private void party(List<Player> team)
	{
		if (!hasTrainingParty(team.size())) { return; }
		final var leader = team.getFirst();
		final var party = new Party(leader, PartyDistributionType.RANDOM);
		parties.add(party);
		leader.setParty(party);
		for (int i = 1; i < team.size(); i++) { team.get(i).joinParty(party); }
		if (!party.getMembers().equals(team)) { throw new IllegalStateException("NATIVE_PARTY_INCOMPLETE"); }
	}

	static boolean equipmentAllowed(Player player, ItemTemplate template)
	{
		return template.isEquipable() && !template.isForNpc() && !template.isHeroItem() && !template.isPvpItem()
			&& !template.isQuestItem() && !template.isPetItem() && template.getTime() == -1 && template.getDuration() <= 0
			&& template.getReferencePrice() > 0 && template.getCrystalType().getLevel() <= player.getExpertiseLevel()
			&& template.checkCondition(player, player, false);
	}

	public static WeaponType weaponFamily(PlayerClass clazz)
	{
		if (clazz.equalsOrChildOf(PlayerClass.HAWKEYE) || clazz.equalsOrChildOf(PlayerClass.SILVER_RANGER)
			|| clazz.equalsOrChildOf(PlayerClass.PHANTOM_RANGER)) { return WeaponType.BOW; }
		if (clazz.equalsOrChildOf(PlayerClass.ARBALESTER)) { return WeaponType.CROSSBOW; }
		if (clazz.equalsOrChildOf(PlayerClass.BERSERKER)) { return WeaponType.ANCIENTSWORD; }
		if (clazz.getRace() == org.l2jmobius.gameserver.model.actor.enums.creature.Race.KAMAEL) { return WeaponType.RAPIER; }
		if (clazz.equalsOrChildOf(PlayerClass.ROGUE) || clazz.equalsOrChildOf(PlayerClass.ELVEN_SCOUT)
			|| clazz.equalsOrChildOf(PlayerClass.ASSASSIN)) { return WeaponType.DAGGER; }
		if (clazz.equalsOrChildOf(PlayerClass.WARLORD)) { return WeaponType.POLE; }
		if (clazz.equalsOrChildOf(PlayerClass.ORC_MONK)) { return WeaponType.DUALFIST; }
		if (clazz.equalsOrChildOf(PlayerClass.GLADIATOR) || clazz.equalsOrChildOf(PlayerClass.BLADEDANCER)) { return WeaponType.DUAL; }
		return clazz.isMage() ? WeaponType.BLUNT : WeaponType.SWORD;
	}

	private static <T extends ItemTemplate> T priced(List<T> catalog, String loadout, SplittableRandom random)
	{
		if (catalog.isEmpty()) { return null; }
		final var sorted = catalog.stream().sorted(Comparator.comparingInt(ItemTemplate::getReferencePrice).thenComparingInt(ItemTemplate::getId)).toList();
		final int segment = Math.max(1, sorted.size() / 4);
		final int offset = switch (loadout) { case "good" -> sorted.size() - segment; case "budget", "depleted" -> 0; default -> (sorted.size() - segment) / 2; };
		return sorted.get(offset + random.nextInt(segment));
	}

	public Item addPetControl(Player actor, int id)
	{
		if (active != this || left.isEmpty() || actor != left.getFirst() || !contains(actor)
			|| !AcademyEffectTrace.privateOwner(actor) || PetDataTable.getInstance().getPetDataByItemId(id) == null)
		{ throw new Unsupported("EXACT_PET_CONTROL_STOCK"); }
		return add(actor, id, 1);
	}

	static Item add(Player actor, int id, int count)
	{
		final var item = new Item(id)
		{
			@Override public void updateDatabase(boolean force) { }

			@Override
			public void stopAllTasks()
			{
				super.stopAllTasks();
				if (isShadowItem()) { org.l2jmobius.gameserver.taskmanagers.ItemManaTaskManager.getInstance().remove(this); }
			}
		};
		item.setCount(count);
		final var result = actor.getInventory().addItem(ItemProcessType.REWARD, item, actor, null);
		if (result == null || result.getOwnerId() != actor.getObjectId()) { throw new IllegalStateException("TRANSIENT_INVENTORY_REFUSED:" + id); }
		return result;
	}

	private void equipSilenosSpear(int id)
	{
		final Player owner = left.getFirst();
		final var template = ItemData.getInstance().getTemplate(id);
		if (left.size() != 1 || right.size() != 0 || !AcademyPailakaSilenos068.WEAPONS.contains(id)
			|| !(template instanceof Weapon weapon) || weapon.getItemType() != WeaponType.POLE
			|| !weapon.isEquipable() || weapon.getCrystalType().getLevel() > owner.getExpertiseLevel()
			|| !weapon.checkCondition(owner, owner, false))
		{ throw new Unsupported("EXACT_SILENOS_SPEAR_CONDITION"); }
		final boolean[] equipped = { false };
		PlayerNativeWork.run(owner, "ACADEMY_SILENOS_SPEAR_EQUIP", () ->
		{
			final Item item = add(owner, id, 1);
			owner.getInventory().equipItem(item);
			equipped[0] = owner.getActiveWeaponInstance() == item;
		});
		if (!equipped[0]) { throw new Unsupported("EXACT_SILENOS_SPEAR_EQUIP"); }
	}

	/** Same in-memory restore operation as Item.restoreAttributes. The public setter immediately persists to JDBC. */
	private static void prepareAttribute(Item item, SplittableRandom random)
	{
		if (!item.isElementable() || item.getTemplate().getCrystalType().getLevel() < CrystalType.S.getLevel()
			|| item.getTemplate().getElementals() != null || item.getElementals() != null) { return; }
		final int stoneId = 9546 + random.nextInt(6);
		if (Elementals.getItemElemental(stoneId) == null) { throw new Unsupported("NO_STOCK_ELEMENT_STONE:" + stoneId); }
		AcademyEquipment066.restoreAttribute(item, Elementals.getItemElement(stoneId), Elementals.FIRST_WEAPON_BONUS);
	}

	private static void equip(Player p, String preset, SplittableRandom random, boolean lesson, WeaponType openingWeapon, int omittedReagent)
	{
		final var items = ItemData.getInstance();
		final var family = openingWeapon == null ? weaponFamily(p.getPlayerClass()) : openingWeapon;
		final var legal = items.getAllWeapons().stream().filter(w -> w.isAttackWeapon() && !w.isForceEquip()
			&& (w.getBodyPart() == BodyPart.R_HAND || w.getBodyPart() == BodyPart.LR_HAND)
			&& w.getItemType() != WeaponType.FISHINGROD && w.getItemType() != WeaponType.ETC && !w.useWeaponSkillsOnly()
			// Exact shot projection refuses stock weapons with a random Soulshot-cost special ability.
			&& (!lesson || w.getReducedSoulShot() <= 0 || w.getReducedSoulShotChance() <= 0)
			&& equipmentAllowed(p, w)).toList();
		var preferred = legal.stream().filter(w -> w.getItemType() == family
			&& (openingWeapon != null || !p.getPlayerClass().isMage() || w.isMagicWeapon())).toList();
		if (openingWeapon != null && !preferred.isEmpty())
		{
			// Keep the exact grade comparable while varying stock items within the same lesson.
			final var grade = preferred.stream().map(Weapon::getCrystalType).max(Comparator.naturalOrder()).orElseThrow();
			preferred = preferred.stream().filter(w -> w.getCrystalType() == grade).toList();
		}
		final var fallback = legal.stream().filter(w -> (w.getItemType() == WeaponType.SWORD || w.getItemType() == WeaponType.BLUNT)
			&& w.isMagicWeapon() == p.getPlayerClass().isMage()).toList();
		if (preset.equals("special") || preset.equals("augmented"))
		{
			preferred = AcademyEquipment066.weapons(preferred, preset);
			if (preferred.isEmpty()) { throw new Unsupported("PROFILE_WEAPON_UNAVAILABLE:" + preset + "/" + family); }
		}
		final var weapon = priced(openingWeapon == null && preferred.isEmpty() ? fallback : preferred, preset, random);
		if (weapon == null && openingWeapon != null) { throw new Unsupported("OBJECTIVE_WEAPON_UNAVAILABLE:" + openingWeapon); }
		if (weapon == null) { throw new Unsupported("NO_EQUIPPABLE_WEAPON:" + p.getActiveClass()); }
		final int stacks = switch (preset) { case "good" -> 96; case "depleted" -> 0; case "partial" -> 12; default -> 36; };
		final var templates = Arrays.stream(items.getAllItems()).filter(java.util.Objects::nonNull).toList();
		if (weapon.getItemType().isRanged() && stacks > 0)
		{
			final var type = weapon.getItemType() == WeaponType.BOW ? EtcItemType.ARROW : EtcItemType.BOLT;
			final var ammo = templates.stream().filter(t -> t.getItemType() == type && t.getCrystalTypePlus() == weapon.getCrystalTypePlus())
				.min(Comparator.comparingInt(ItemTemplate::getId)).orElseThrow(() -> new Unsupported("MISSING_GRADED_AMMO"));
			add(p, ammo.getId(), stacks);
		}
		final var wielded = add(p, weapon.getId(), 1);
		if (preset.equals("special")) { wielded.setEnchantLevel(6); }
		else if (preset.equals("good") && weapon.isEnchantable()) { wielded.setEnchantLevel(3); }
		if (preset.equals("good") || preset.equals("special")) { prepareAttribute(wielded, random); }
		p.getInventory().equipItem(wielded);
		if (p.getActiveWeaponInstance() != wielded) { throw new Unsupported("NATIVE_WEAPON_EQUIP_REFUSED"); }
		final var armor = templates.stream().filter(Armor.class::isInstance).map(Armor.class::cast).filter(a -> equipmentAllowed(p, a))
			.filter(a -> p.getRace() != org.l2jmobius.gameserver.model.actor.enums.creature.Race.KAMAEL
				|| a.getItemType() != ArmorType.HEAVY && a.getItemType() != ArmorType.MAGIC && a.getItemType() != ArmorType.SHIELD).toList();
		org.l2jmobius.gameserver.data.holders.ArmorSet set = null;
		final var selectedSet = preset.equals("special") ? AcademyEquipment066.armorSet(p, armor) : java.util.Map.<BodyPart, Armor>of();
		for (var slot : List.of(BodyPart.CHEST, BodyPart.LEGS, BodyPart.FEET, BodyPart.GLOVES, BodyPart.HEAD, BodyPart.NECK, BodyPart.LR_EAR, BodyPart.LR_FINGER, BodyPart.L_HAND))
		{
			if (slot == BodyPart.LEGS && selectedSet.containsKey(BodyPart.CHEST)
				&& selectedSet.get(BodyPart.CHEST).getBodyPart() == BodyPart.FULL_ARMOR) { continue; }
			if (slot == BodyPart.L_HAND && (weapon.getBodyPart() != BodyPart.R_HAND || p.getPlayerClass().isMage())) { continue; }
			final var alternatives = armor.stream().filter(a -> a.getBodyPart() == slot)
				.filter(a -> slot != BodyPart.L_HAND || a.getItemType() == ArmorType.SHIELD)
				.filter(a -> slot != BodyPart.CHEST && slot != BodyPart.LEGS || (p.getPlayerClass().isMage() ? a.getItemType() == ArmorType.MAGIC : a.getItemType() != ArmorType.MAGIC))
				.toList();
			final var targetSet = set;
			final var matched = !preset.equals("good") ? List.<Armor>of() : alternatives.stream().filter(a ->
				slot == BodyPart.CHEST ? ArmorSetData.getInstance().isArmorSet(a.getId()) : targetSet != null &&
					(slot == BodyPart.L_HAND ? targetSet.containShield(a.getId()) : targetSet.containItem(slot.getPaperdollSlot(), a.getId()))).toList();
			final var selected = selectedSet.containsKey(slot) ? selectedSet.get(slot) : priced(matched.isEmpty() ? alternatives : matched, preset, random);
			if (selected != null)
			{
				final var piece = add(p, selected.getId(), 1);
				if (selected.isEnchantable() && (preset.equals("good") || preset.equals("special"))) { piece.setEnchantLevel(preset.equals("special") ? 6 : 3); }
				p.getInventory().equipItem(piece);
				if (!piece.isEquipped()) { throw new Unsupported("NATIVE_ARMOR_EQUIP_REFUSED:" + selected.getId()); }
				if (slot == BodyPart.CHEST && preset.equals("good")) { set = ArmorSetData.getInstance().getSet(selected.getId()); }
			}
		}
		if (stacks > 0)
		{
			final String spirit = preset.equals("good") ? "BlessedSpiritShot" : "SpiritShot";
			for (String handler : List.of("SoulShots", spirit))
			{
				final var shots = templates.stream().filter(EtcItem.class::isInstance).map(EtcItem.class::cast)
					.filter(t -> handler.equals(t.getHandlerName()) && t.isStackable() && t.getCrystalTypePlus() == weapon.getCrystalTypePlus())
					.min(Comparator.comparingInt(ItemTemplate::getId));
				shots.ifPresent(t -> { add(p, t.getId(), stacks); p.addAutoSoulShot(t.getId()); });
			}
			add(p, preset.equals("good") ? 1061 : 1060, Math.max(1, stacks / 24));
			stockReagents(p.getSkills().values()).forEach((id, count) -> { if (id != omittedReagent) { add(p, id, count); } });
		}
		if (preset.equals("special") && !ArmorSetData.getInstance().getSet(selectedSet.get(BodyPart.CHEST).getId()).containAll(p))
		{ throw new Unsupported("NATIVE_SET_INCOMPLETE"); }
		if (preset.equals("augmented")) { AcademyEquipment066.augment(p); }
		if (preset.equals("dye")) { AcademyEquipment066.dye(p); }
	}

	public static Map<Integer, Integer> stockReagents(java.util.Collection<Skill> book)
	{
		final var costs = new java.util.TreeMap<Integer, Integer>();
		final var items = ItemData.getInstance();
		for (Skill skill : book)
		{
			if (skill.getItemConsumeId() > 0 && skill.getItemConsumeCount() > 0 && items.getTemplate(skill.getItemConsumeId()) != null)
			{ costs.merge(skill.getItemConsumeId(), Math.multiplyExact(2, skill.getItemConsumeCount()), Math::max); }
		}
		return costs;
	}

	public static List<NpcTemplate> ordinaryTemplates()
	{
		return ordinaryTemplateSlots().stream().filter(template -> combatNpcAvailable(template.getId())).toList();
	}

	/** Includes retired fixture slots so the seeds of unrelated exercises do not shift. */
	public static List<NpcTemplate> ordinaryTemplateSlots()
	{
		return NpcData.getInstance().getTemplates(AcademyActors::ordinaryTemplateSlot).stream()
			.sorted(Comparator.comparingInt(NpcTemplate::getId)).toList();
	}

	private static boolean ordinaryTemplateSlot(NpcTemplate template)
	{
		return template != null && template.isType("Monster") && template.isTargetable() && !template.isUndying()
			&& !template.isQuestMonster() && !template.isFlying() && template.getLevel() > 0;
	}

	/** The stock Monster variants of Freya, Baylor and Beleth are part of their scripted encounters. */
	public static boolean epicMonsterForm(int id)
	{
		return id == 18847 || id == 29103 || id == 29119;
	}

	/** The hall and choir actors have their stock origin in Frintezza's Last Imperial Tomb. */
	public static boolean lastImperialTombNpc(int id) { return id >= 18328 && id <= 18339; }

	public static String epicEncounterScope(int id)
	{
		if (lastImperialTombNpc(id)) { return "LAST_IMPERIAL_TOMB"; }
		if (epicMonsterForm(id)) { return "EPIC_MONSTER_FORM"; }
		return switch (id)
		{
			case 18853, 18854, 18855, 18856, 25699, 25700 -> "FREYA_BATTLE";
			case 29002, 29003, 29004, 29005 -> "QUEEN_ANT";
			case 29007, 29008 -> "CORE";
			case 29016 -> "ORFEN";
			case 29021 -> "BAIUM";
			case 29069, 29070, 29190 -> "ANTHARAS";
			case 29023, 29024, 29026, 29027, 29182, 29183, 29184, 29185 -> "ZAKEN_CAVERN";
			case 18474 -> "BAYLOR_BATTLE";
			case 29104 -> "BAYLOR_PRESENTATION";
			case 29151 -> "EKIMUS_BATTLE";
			case 29162 -> "TIAT_THRONE";
			default -> "";
		};
	}

	public static boolean deferredEpicNpc(int id) { return !epicEncounterScope(id).isEmpty(); }

	public static Map<Integer, String> unavailableNpcSources() { return UNAVAILABLE_NPC_SOURCES; }

	public static boolean combatNpcAvailable(int id) { return !deferredEpicNpc(id) && !UNAVAILABLE_NPC_SOURCES.containsKey(id); }

	private void createExactMonsters(List<AcademyScenarioSpec.Npc> requested, List<Location> points, String encounter, boolean pairedRaid,
		boolean beastTraining, boolean beastFeed)
		throws Exception
	{
		if (encounter.equals("raid:stock"))
		{
			if (pairedRaid)
			{
				for (var spec : requested) { monsters.addAll(AcademyRaidRoster.exact(spec.id(), 1)); }
			}
			else { monsters.addAll(AcademyRaidRoster.exact(requested.getFirst().id(), requested.size())); }
			for (int i = 0; i < monsters.size(); i++)
			{
				final var monster = monsters.get(i);
				final var spec = requested.get(i);
				if (monster.getId() != spec.id() || monster.getLevel() != spec.level())
				{ throw new Unsupported("EXACT_STOCK_RAID_ROSTER_MISMATCH:" + spec.id()); }
				spawnMonster(monster, points.get(i));
				if (spec.hpPermille() != 1000) { monster.setCurrentHp(monster.getMaxHp() * (spec.hpPermille() / 1000.0)); }
			}
			return;
		}
		if (AcademyChestUnlock068.isEncounter(encounter))
		{
			if (!AcademyChestUnlock068.roster(requested)) { throw new Unsupported("EXACT_CHEST_ROSTER"); }
			final var chest = new Chest(NpcData.getInstance().getTemplate(requested.getFirst().id()))
			{
				@Override protected void calculateRewards(Creature killer) { }
			};
			monsters.add(chest);
			spawnMonster(chest, points.getFirst());
			return;
		}
		final boolean flight = org.l2jmobius.gameserver.phantoms.combat.AcademyGraciaCombat068.form(encounter) != null;
		if (!flight && !List.of("ordinary", "red", "blue").contains(encounter)) { throw new Unsupported("EXACT_ENCOUNTER_PROFILE_REQUIRED"); }
		for (int i = 0; i < requested.size(); i++)
		{
			final var npc = requested.get(i);
			final var template = NpcData.getInstance().getTemplate(npc.id());
			if ((beastFeed || beastTraining && i == 0) && template != null && template.isType("FeedableBeast") && template.getLevel() == npc.level()
				&& (beastFeed ? BeastFarmSpice.stage(npc.id()) >= 0 : TamedBeast.trainedTemplate(npc.id()) != 0))
			{
				final var beast = new FeedableBeast(template)
				{
					@Override protected void calculateRewards(Creature killer) { }
				};
				monsters.add(beast);
				spawnMonster(beast, points.get(i));
				continue;
			}
			final boolean admitted = flight ? template != null && template.isType("Monster") && template.isTargetable()
				&& template.isFlying() && !template.isUndying() && !template.isQuestMonster() : ordinaryTemplateSlot(template);
			if (!admitted || !combatNpcAvailable(npc.id()) || template.getLevel() != npc.level())
			{ throw new Unsupported("EXACT_STOCK_NPC_MISMATCH:" + npc.id()); }
			createMonster(template, points.get(i), flight ? "ordinary" : encounter);
			if (npc.hpPermille() != 1000)
			{
				final var monster = monsters.getLast();
				monster.setCurrentHp(monster.getMaxHp() * (npc.hpPermille() / 1000.0));
			}
		}
	}

	private void createMonsters(int count, int level, List<Location> points, SplittableRandom random, String encounter) throws Exception
	{
		if (encounter.equals("raid:stock"))
		{
			final var roster = AcademyRaidRoster.create(count, level, random);
			monsters.addAll(roster);
			for (int i = 0; i < roster.size(); i++) { spawnMonster(roster.get(i), points.get(i)); }
			return;
		}
		if (!List.of("stock", "ordinary", "red", "blue").contains(encounter)) { throw new IllegalArgumentException("UNKNOWN_ENCOUNTER:" + encounter); }
		final var pool = ordinaryTemplates().stream()
			.sorted(Comparator.comparingInt((NpcTemplate t) -> Math.abs(t.getLevel() - level)).thenComparingInt(NpcTemplate::getId)).toList();
		if (pool.isEmpty()) { throw new Unsupported("NO_ATTACKABLE_STOCK_NPC"); }
		final var band = pool.stream().filter(t -> Math.abs(t.getLevel() - level) <= Math.max(2, Math.abs(pool.getFirst().getLevel() - level))).toList();
		final var social = band.stream().filter(t -> t.getClans() != null && !t.getClans().isEmpty() && t.getClanHelpRange() > 0).toList();
		final var base = (count > 1 && !social.isEmpty()) ? social : band;
		final var first = base.get(random.nextInt(base.size()));
		final var relatives = first.getClans() == null || first.getClans().isEmpty() ? List.of(first)
			: band.stream().filter(t -> t == first || t.isClan(first.getClans())).toList();
		for (int i = 0; i < count; i++)
		{
			final var template = i == 0 ? first : relatives.get(random.nextInt(relatives.size()));
			createMonster(template, points.get(i), encounter);
		}
	}

	private void createMonster(NpcTemplate template, Location point, String encounter) throws Exception
	{
		final var monster = new Monster(template)
			{
				@Override
				protected void calculateRewards(Creature lastAttacker)
				{
					// The historical course engine has no transient inventory API. Keep its reward callback empty.
					if (!transientInventoryRequested()) { return; }
					final var player = lastAttacker == null ? null : lastAttacker.asPlayer();
					if (PlayerNativeWork.transientInventory(player) && AcademyActors.this.contains(player))
					{
						prepareSweepLoot(getTemplate(), player);
					}
				}
			};
			monsters.add(monster);
			if (encounter.equals("stock")) { monster.setChampionType(ChampionMonstersConfig.select(monster, instanceId())); }
			else if (!encounter.equals("ordinary"))
			{
				final boolean red = encounter.equals("red");
				final var settings = red ? ChampionMonstersConfig.RED : ChampionMonstersConfig.BLUE;
				final boolean enabled = red ? ChampionMonstersConfig.CHAMPION_ENABLE : ChampionMonstersConfig.BLUE_CHAMPION_ENABLE;
				if (settings == null || !ChampionSelectionPolicy.eligible(monster.isMonster(), monster.isQuestMonster(), template.isUndying(),
					monster.isRaid(), monster.isMinion() || monster.isRaidMinion(), monster.getLevel(), instanceId(),
					enabled, settings.minimumLevel(), settings.maximumLevel(), settings.instances()))
				{ throw new Unsupported("CHAMPION_PROFILE_INELIGIBLE:" + encounter); }
				monster.setChampionType(red ? ChampionType.RED : ChampionType.BLUE);
			}
			spawnMonster(monster, point);
	}

	public List<Monster> spawnNaiaSpores(Monster elpy) throws Exception
	{
		final var source = ZoneManager.getInstance().getZoneById(NaiaSporeChallenge.ZONE, EffectZone.class);
		final var template = NpcData.getInstance().getTemplate(NaiaSporeChallenge.BASIC_SPORE);
		if (pendingNaiaSpores.isEmpty() || !contains(elpy) || monsters.size() != 1 || monsters.getFirst() != elpy
			|| !NaiaSporeChallenge.unlocked(elpy, source) || !ordinaryTemplateSlot(template) || template.getLevel() != 83)
		{ throw new Unsupported("EXACT_NAIA_SPORE_WAVE_SOURCE"); }
		final var positions = pendingNaiaSpores;
		pendingNaiaSpores = List.of();
		for (var location : positions) { createMonster(template, location, "ordinary"); }
		return List.copyOf(monsters.subList(1, monsters.size()));
	}

	public Monster addRaidReinforcement(Monster boss, RaidReinforcements wave, RaidReinforcements.Member member) throws Exception
	{
		final var template = NpcData.getInstance().getTemplate(member.npc());
		if (!contains(boss) || monsters.getFirst() != boss || !(boss instanceof RaidBoss) || boss.isAlikeDead()
			|| left.size() < AcademyScenarioSpec.MIN_RAID_PARTY || boss.getId() != wave.boss() || !wave.accepts(member.npc())
			|| template == null || !template.isType("Monster") || !template.isTargetable() || template.isUndying())
		{ throw new Unsupported("EXACT_RAID_REINFORCEMENT_SOURCE"); }
		final int x = boss.getX() + member.dx(), y = boss.getY() + member.dy();
		final var point = new Location(x, y, GeoEngine.getInstance().getHeight(x, y, boss.getZ()), boss.getHeading());
		if (!AcademyActions.arenaPath(boss, point)) { throw new Unsupported("EXACT_RAID_REINFORCEMENT_LOCATION"); }
		final var monster = new Monster(template)
		{
			@Override protected void calculateRewards(Creature killer) { }
		};
		monsters.add(monster);
		spawnMonster(monster, point);
		return monster;
	}

	public void registerCorpseMinion(Monster source, Monster minion) throws Unsupported
	{
		if (!contains(source) || minion == null || !minion.isSpawned() || minion.getLeader() != source
			|| minion.getInstanceId() != instanceId() || World.getInstance().findObject(minion.getObjectId()) != minion
			|| minion.getId() != org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy.minionId(source.getTemplate()))
		{ throw new Unsupported("EXACT_NPC_CORPSE_SUMMON_OWNERSHIP"); }
		monsters.add(minion);
	}

	public List<Monster> spawnEpidosWave(Monster boss, double previousHp, int roll) throws Unsupported
	{
		final var template = NpcData.getInstance().getTemplate(EpidosRaidWave.minionId(boss.getId()));
		if (!contains(boss) || boss != monsters.getFirst() || !(boss instanceof RaidBoss) || boss.isAlikeDead()
			|| left.size() < AcademyScenarioSpec.MIN_RAID_PARTY || template == null || !template.isType("Monster")
			|| !template.isTargetable() || template.isUndying())
		{ throw new Unsupported("EXACT_PERIODIC_RAID_WAVE_SOURCE"); }
		final var wave = EpidosRaidWave.summon(boss, previousHp, roll, model ->
		{
			final var minion = new Monster(model)
			{
				@Override protected void calculateRewards(Creature attacker) { }
			};
			monsters.add(minion);
			return minion;
		});
		if (wave.stream().anyMatch(minion -> !contains(minion) || minion.getLeader() != boss || minion.getTemplate() != template))
		{ throw new Unsupported("EXACT_PERIODIC_RAID_WAVE_OWNERSHIP"); }
		return wave;
	}

	private void spawnMonster(Monster monster, Location at) throws Exception
	{
		final var spawn = new Spawn(monster.getTemplate());
		spawn.stopRespawn();
		spawn.setXYZ(at);
		spawn.setInstanceId(instanceId());
		monster.setSpawn(spawn);
		monster.setInstanceId(instanceId());
		monster.fullRestore();
		monster.spawnMe(at.getX(), at.getY(), at.getZ());
		if (!monster.isSpawned() || World.getInstance().findObject(monster.getObjectId()) != monster) { throw new IllegalStateException("MONSTER_SPAWN_FAILED"); }
	}

	private static void halt(Creature creature)
	{
		creature.abortAttack();
		creature.abortCast();
		creature.stopMove(null);
		if (creature.hasAI())
		{
			creature.getAI().setIntention(Intention.IDLE);
			creature.getAI().stopAITask();
		}
		creature.setTarget(null);
		creature.getStatus().stopHpMpRegeneration();
		DecayTaskManager.getInstance().cancel(creature);
	}

	private static void retireSummon(Player player)
	{
		final var summon = player.getSummon();
		if (summon == null) { return; }
		halt(summon);
		if (summon instanceof Servitor servitor)
		{
			servitor.setRestoreSummon(true);
			servitor.unSummon(player);
		}
		else if (summon instanceof Pet pet)
		{
			pet.stopFeed();
			org.l2jmobius.gameserver.taskmanagers.DecayTaskManager.getInstance().cancel(pet);
			World.getInstance().removePet(player.getObjectId());
			clearInventory(pet.getInventory());
		}
		// Stock unsummon leaves a dead servitor spawned for its decay task. The scene has already cancelled that task.
		if (summon.isSpawned())
		{
			final var region = ZoneManager.getInstance().getRegion(summon);
			if (region != null) { region.removeFromZones(summon); }
			summon.decayMe();
		}
		summon.setInstanceId(0);
		summon.deleteMe();
		player.setPet(null);
		if (World.getInstance().findObject(summon.getObjectId()) != null) { throw new IllegalStateException("ACADEMY_SUMMON_REMAINS"); }
		IdManager.getInstance().releaseId(summon.getObjectId());
	}

	private static void clearInventory(org.l2jmobius.gameserver.model.itemcontainer.Inventory inv)
	{
		// A native pickup can return a stock Item. ItemContainer.deleteMe also persists it and its variables.
		if (!DatabaseFactory.isDisabledForProcess()) { throw new IllegalStateException("ACADEMY_PRIVATE_INVENTORY_REQUIRED"); }
		final var remaining = List.copyOf(inv.getItems());
		for (var item : remaining) { item.stopAllTasks(); }
		for (var item : remaining) { World.getInstance().removeObject(item); }
		inv.getItems().clear();
		for (var item : remaining) { IdManager.getInstance().releaseId(item.getObjectId()); }
	}

	private static void stopPlayer(Owner owner)
	{
		final var player = owner.player;
		if (player == null) { return; }
		final var trap = player.getTrap();
		if (trap != null) { trap.retirePrivate(System.nanoTime() + RETIRE_TIMEOUT_NANOS); }
		PlayerNativeWork.run(player, "ACADEMY_STOP", () ->
		{
			halt(player);
			player.stopCubics();
			player.stopChargeTask();
			player.stopSoulTask();
			retireSummon(player);
			player.getEffectList().stopAllEffectsWithoutExclusions(false, false);
			player.stopAllTasks();
		});
	}

	private static void removePlayer(Owner owner, long drainDeadline)
	{
		final var player = owner.player;
		if (player == null) { owner.identity.close(); return; }
		final var scope = owner.scope;
		try
		{
			try { scope.drainAndSeal(drainDeadline); }
			catch (RuntimeException failure)
			{
				// A failed owner has already stopped accepting work. Keep its first incident ahead
				// of secondary world/instance failures in the bounded quarantine diagnostic.
				final var incident = scope.firstNativeIncident();
				if (incident == null) { throw failure; }
				final var summon = player.getSummon();
				final String detail = incident.detail();
				throw new CleanupFailure("ACADEMY_NATIVE_INCIDENT owner=" + player.getObjectId()
					+ " summon=" + (summon == null ? "-" : summon.getId()) + " "
					+ detail.substring(0, Math.min(1200, detail.length())), failure);
			}
			if (!scope.sealed() || scope.outstanding() != 0 || scope.pendingTimers() != 0) { throw new IllegalStateException("ACADEMY_NATIVE_WORK_REMAINS"); }
			// A cast already executing at abortAttack/abortCast may have published its summon during the drain.
			if (player.getSummon() != null) { retireSummon(player); }
			if (player.getTrap() != null) { player.getTrap().retirePrivate(drainDeadline); }
			player.setOnlineStatus(false, false);
			if (player.isSpawned())
			{
				final var region = ZoneManager.getInstance().getRegion(player);
				if (region != null) { region.removeFromZones(player); }
				player.decayMe();
				player.setWorldRegion(null);
			}
			player.setInstanceId(0);
			clearInventory(player.getInventory());
			scope.detach();
			if (World.getInstance().findObject(player.getObjectId()) != null) { throw new IllegalStateException("ACADEMY_PLAYER_REMAINS"); }
		}
		finally
		{
			if (owner.outbound != null) { owner.outbound.close(); }
			if (scope.outstanding() == 0 && scope.pendingTimers() == 0)
			{
				player.detachNativeWorkOwner(scope);
				owner.identity.close();
			}
		}
	}

	private static void cleanup(List<RuntimeException> failures, Runnable action)
	{
		try { action.run(); }
		catch (RuntimeException ex) { failures.add(ex); }
	}

	@Override public void close()
	{
		try (var profile = AcademyProfile071.span(AcademyProfile071.Stage.SCENE_CLEANUP, -1)) { closeScene(); }
	}

	private void closeScene()
	{
		synchronized (AcademyActors.class)
		{
			if (closed) { return; }
			closed = true;
			admitted = false;
			final var failures = new ArrayList<RuntimeException>();
			for (var monster : monsters)
			{
				cleanup(failures, () ->
				{
					monster.disableCoreAI(true);
					halt(monster);
					monster.clearAggroList();
					monster.getEffectList().stopAllEffectsWithoutExclusions(false, false);
				});
			}
			for (var owner : owners) { cleanup(failures, () -> stopPlayer(owner)); }
			for (var party : parties) { cleanup(failures, party::disbandParty); }
			// An aborted native cast still owns its earned callback until the stock scheduler retires it.
			// A reserved Party Recall can take 20 s before cast-speed modifiers. Never cancel earned work.
			final long drainDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(75);
			for (var owner : owners) { cleanup(failures, () -> removePlayer(owner, drainDeadline)); }
			for (var monster : monsters.reversed())
			{
				cleanup(failures, () ->
				{
					monster.setSpawn(null);
					monster.setInstanceId(0);
					monster.deleteMe();
					IdManager.getInstance().releaseId(monster.getObjectId());
				});
			}
			cleanup(failures, () ->
			{
				if (!instance.getPlayers().isEmpty() || !instance.getNpcs().isEmpty()) { throw new IllegalStateException("ACADEMY_INSTANCE_ENTITY_REMAINS"); }
				lessonDoors.forEach(Door::closeMe);
				InstanceManager.getInstance().destroyInstance(instanceId());
				lessonDoors.forEach(door -> IdManager.getInstance().releaseId(door.getObjectId()));
				baseObjects.requireRestored("ACADEMY_WORLD_OR_LEASE_REMAINS");
				if (PhantomIdentityLeaseRegistry.getInstance().getActiveLeaseCount() != baseLeases)
				{ throw new IllegalStateException("ACADEMY_WORLD_OR_LEASE_REMAINS leases=" + PhantomIdentityLeaseRegistry.getInstance().getActiveLeaseCount()
					+ " expected=" + baseLeases); }
				StockCombatTrainingCapture.requireDatabaseFree();
			});
			active = null;
			if (!failures.isEmpty())
			{
				quarantined = true;
				final var ex = new CleanupFailure("ACADEMY_WORKER_QUARANTINED", failures.getFirst());
				failures.stream().skip(1).forEach(ex::addSuppressed);
				throw ex;
			}
		}
	}
}
