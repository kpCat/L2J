package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Filter;
import java.util.logging.Logger;

import org.l2jmobius.commons.config.ThreadConfig;
import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.IdManagerConfig;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.config.custom.ServitorShareConfig;
import org.l2jmobius.gameserver.data.xml.AdminData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.holders.player.BlockList;
import org.l2jmobius.gameserver.model.actor.holders.player.ContactList;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.holders.ItemHolder;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios.Proposal;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Ability;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout.Variant;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.scripting.ScriptEngine;

/** Only on the standalone trainer and fixture classpaths. No server startup entry point. */
public final class StockCombatTrainingCapture
{
	private static final int X = 7050, Y = 3711, Z = -2640;
	private static int _nextId = 920_000_000;

	private StockCombatTrainingCapture() { }

	public static void start(Path datapack) throws Exception
	{
		start(datapack, datapack.resolve("no-model-geodata"));
	}

	private static void start(Path datapack, Path geoRoot) throws Exception
	{
		requireDatabaseFree();
		ThreadConfig.THREADS_FOR_LOADING = false;
		final var scheduled = new ScheduledThreadPoolExecutor(1);
		scheduled.setRemoveOnCancelPolicy(true);
		fixturePool("SCHEDULED_POOL", scheduled);
		fixturePool("INSTANT_POOL", new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>()));
		IdManagerConfig.load();
		IdManagerConfig.DATABASE_CLEAN_UP = false;
		NpcConfig.load();
		PlayerConfig.load();
		ClassBalanceConfig.load();
		RatesConfig.load();
		ServitorShareConfig.load();
		loadEffects(datapack, geoRoot);
	}

	public static void start053Audit(Path datapack, Path geoRoot) throws Exception
	{
		start(datapack, geoRoot);
		ScriptEngine.getInstance().executeScript(ScriptEngine.MASTER_HANDLER_FILE);
	}

	private static void fixturePool(String field, ThreadPoolExecutor executor) throws ReflectiveOperationException
	{
		final var slot = ThreadPool.class.getDeclaredField(field);
		slot.setAccessible(true);
		if (slot.get(null) != null) { throw new IllegalStateException("Training requires an unpublished fixture JVM"); }
		slot.set(null, executor);
	}

	static void loadHandlers(Path datapack, Path geoRoot) throws Exception
	{
		loadEffects(datapack, geoRoot);
		ScriptEngine.getInstance().executeScript(ScriptEngine.MASTER_HANDLER_FILE);
	}

	private static void loadEffects(Path datapack, Path geoRoot) throws Exception
	{
		requireDatabaseFree();
		ServerConfig.DATAPACK_ROOT = datapack.toFile();
		ServerConfig.SCRIPT_ROOT = datapack.resolve("data/scripts").toFile();
		GeoEngineConfig.GEODATA_PATH = geoRoot;
		ScriptEngine.getInstance().executeScript(ScriptEngine.EFFECT_MASTER_HANDLER_FILE);
	}

	static Player unpublished(int id, PlayerClass profession, String account, Consumer<Player> binding) throws Exception
	{
		requireDatabaseFree();
		final var constructor = Player.class.getDeclaredConstructor(int.class, PlayerTemplate.class, String.class, PlayerAppearance.class, Consumer.class);
		constructor.setAccessible(true);
		final var player = constructor.newInstance(id, PlayerTemplateData.getInstance().getTemplate(profession.getId()), account,
			new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, false), binding);
		final var finish = Player.class.getDeclaredMethod("finishNativeLoad", Throwable.class);
		finish.setAccessible(true);
		finish.invoke(player, new Object[] { null });
		player.stopAllTasks();
		verifyUnpublished(player);
		return player;
	}

	static void setAccess(Player player) throws ReflectiveOperationException
	{
		final var access = Player.class.getDeclaredField("_accessLevel");
		access.setAccessible(true);
		access.set(player, AdminData.getInstance().getAccessLevel(0));
	}

	static void setupStockActor(Player player, int level) throws ReflectiveOperationException
	{
		setAccess(player);
		// The unpublished constructor does not restore the class fields normally read from the character row.
		final int classId = player.getPlayerClass().getId();
		final var active = Player.class.getDeclaredField("_activeClass");
		active.setAccessible(true);
		active.setInt(player, classId);
		player.setBaseClass(classId);
		player.getStat().setLevel((byte) level);
	}

	public record Captured(PhantomCombatScalarTraining.Fixture solo, PhantomCombatLinkedTraining.Fixture linked) { }

	public static Captured capture(PhantomCombatScenarioGenerator generator, PhantomCombatLinkedScenarios stock,
		int classId, int level, Variant weapon, int npc, boolean buffed, Proposal proposal) throws Exception
	{
		return captureStock(classId, level, weapon, npc, (owner, target) ->
		{
			final SkillRef buff = buffed ? applyBuff(generator, owner, weapon) : null;
			if (proposal == null) { return new Captured(PhantomCombatScalarTraining.captureGraded(generator, owner, target, buff), null); }
			return new Captured(null, linked(stock, owner, target, buff, proposal));
		});
	}

	public static PhantomShotAwareCombatTraining.Fixture capture053(PhantomCombatScenarioGenerator generator,
		int classId, int level, Variant weapon, int npc) throws Exception
	{
		return captureStock(classId, level, weapon, npc, (owner, target) -> PhantomShotAwareCombatTraining.capture(generator, owner, target));
	}

	public static <T> T audit053(int classId, int level, Variant weapon, int npc, StockRead<T> read) throws Exception
	{
		return captureStock(classId, level, weapon, npc, read);
	}

	/** An exact 057 scene. The native equipment listener selects the supplied ammunition. */
	public static <T> T audit057(int classId, int level, Variant weapon, int npc, int distance, int ammoId, int ammoCount,
		StockRead<T> read) throws Exception
	{
		return audit058(classId, level, weapon, npc, distance, ammoId, ammoCount, 0, read);
	}

	/** The 058 scene also permits a canonical shield for native shield-skill conditions. */
	public static <T> T audit058(int classId, int level, Variant weapon, int npc, int distance, int ammoId, int ammoCount,
		int offhandId, StockRead<T> read) throws Exception
	{
		if (distance < 1 || distance > 2000 || ammoCount < 0 || ammoCount > 64 || (ammoCount == 0) != (ammoId == 0)
			|| ammoCount > 0 && !weapon.family().isRanged() || offhandId < 0
			|| offhandId != 0 && (ammoCount != 0 || weapon.weapon().getBodyPart() != BodyPart.R_HAND))
		{ throw new IllegalArgumentException("INVALID_DIRECT_STOCK_SCENE"); }
		return captureStock(classId, level, weapon, npc, new DirectScene(distance, ammoId, ammoCount, offhandId), read);
	}

	private record DirectScene(int distance, int ammunition, int count, int offhand) { }

	@FunctionalInterface
	public interface StockRead<T>
	{
		T capture(Player owner, Monster target) throws Exception;
	}

	@FunctionalInterface
	public interface StockBookRead<T>
	{
		T capture(Player owner) throws Exception;
	}

	/** Reads the exact acquired stock ranks at one level without creating or engaging a target. */
	public static <T> T auditBook058(int classId, int level, StockBookRead<T> read) throws Exception
	{
		final var profession = Objects.requireNonNull(PlayerClass.getPlayerClass(classId));
		return readUnpublished(profession, player ->
		{
			learnStock(player, profession, level);
			player.setCurrentHpMp(player.getMaxHp(), player.getMaxMp());
			return read.capture(player);
		});
	}

	static <T> T readUnpublished(PlayerClass profession, StockBookRead<T> read) throws Exception
	{
		try (var managed = new Managed(profession, true);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			return read.capture(managed.player);
		}
	}

	private static void learnStock(Player owner, PlayerClass profession, int level) throws ReflectiveOperationException
	{
		setupStockActor(owner, level);
		SkillTreeData.getInstance().getAllAvailableSkills(owner, profession, false, true, false).stream()
			.filter(Objects::nonNull).sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel))
			.forEach(skill -> owner.addSkill(skill, false));
		if (owner.getExpertiseLevel() != PhantomCombatStockLoadout.expertiseAt(profession, level))
		{ throw new IllegalArgumentException("EXPERTISE_MISMATCH"); }
	}

	private static <T> T captureStock(int classId, int level, Variant weapon, int npc, StockRead<T> read) throws Exception
	{
		return captureStock(classId, level, weapon, npc, null, read);
	}

	private static <T> T captureStock(int classId, int level, Variant weapon, int npc, DirectScene scene, StockRead<T> read) throws Exception
	{
		final var profession = PlayerClass.getPlayerClass(classId);
		final var template = NpcData.getInstance().getTemplate(npc);
		if (template == null || !template.isType("Monster") || !template.isTargetable() || template.isQuestMonster() || template.isUndying())
		{ throw new IllegalArgumentException("TARGET_OUTSIDE_SOLO_STOCK"); }
		final var target = new Monster(template);
		try (var managed = new Managed(profession, scene != null);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var owner = managed.player;
			learnStock(owner, profession, level);
			if (!weapon.mayModelAfterEquipCheck() || !weapon.weapon().checkCondition(owner, owner, false))
			{ throw new IllegalArgumentException("NATIVE_EQUIP_CONDITION"); }
			Item ammunition = null;
			if (scene != null && scene.count() > 0)
			{
				final var templateAmmo = ItemData.getInstance().getTemplate(scene.ammunition());
				final var kind = weapon.family() == WeaponType.BOW ? EtcItemType.ARROW : EtcItemType.BOLT;
				if (templateAmmo == null || templateAmmo.getItemType() != kind || templateAmmo.getCrystalTypePlus() != weapon.weapon().getCrystalTypePlus())
				{ throw new IllegalArgumentException("WRONG_STOCK_AMMUNITION"); }
				ammunition = item(owner, owner.getInventory(), scene.ammunition(), scene.count());
			}
			final var held = item(owner, owner.getInventory(), weapon.itemId(), 1);
			owner.getInventory().equipItem(held);
			if (scene != null && scene.offhand() != 0) { equipShield(owner, scene.offhand()); }
			owner.refreshExpertisePenalty();
			if (owner.getActiveWeaponInstance() != held) { throw new IllegalArgumentException("NATIVE_EQUIP_REFUSED"); }
			if (ammunition != null && owner.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LHAND) != ammunition)
			{ throw new IllegalArgumentException("NATIVE_AMMUNITION_EQUIP_REFUSED"); }
			final boolean bow = weapon.family() == WeaponType.BOW;
			if (scene == null && bow)
			{
				final int ammo = Arrays.stream(ItemData.getInstance().getAllItems()).filter(Objects::nonNull)
					.filter(item -> item.getItemType() == EtcItemType.ARROW && item.getCrystalTypePlus() == weapon.weapon().getCrystalTypePlus())
					.mapToInt(item -> item.getId()).min().orElseThrow(() -> new IllegalArgumentException("NO_STOCK_ARROWS"));
				item(owner, owner.getInventory(), ammo, 64);
			}
			owner.setXYZ(X, Y, Z);
			target.setXYZ(X + (scene != null ? scene.distance() : bow ? 120 : 8), Y, Z);
			target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
			owner.setCurrentHpMp(owner.getMaxHp(), owner.getMaxMp());
			if (scene != null) { owner.setTarget(target); }
			return read.capture(owner, target);
		}
		finally { target.deleteMe(); }
	}

	private static void equipShield(Player owner, int id)
	{
		final var shield = ItemData.getInstance().getTemplate(id);
		if (shield == null || shield.getItemType() != ArmorType.SHIELD || shield.getBodyPart() != BodyPart.L_HAND
			|| shield.getCrystalType().getLevel() > owner.getExpertiseLevel()
			|| !shield.checkCondition(owner, owner, false))
		{ throw new IllegalArgumentException("WRONG_STOCK_SHIELD"); }
		final var equipped = item(owner, owner.getInventory(), id, 1);
		owner.getInventory().equipItem(equipped);
		if (owner.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LHAND) != equipped)
		{ throw new IllegalArgumentException("NATIVE_SHIELD_EQUIP_REFUSED"); }
	}

	/** Exactly one finite native charge channel, installed only in an unpublished 058 fixture. */
	public static void setupShots058(Player owner, int itemId, int initial, int flags)
	{
		verifyUnpublished(owner);
		final var weapon = owner.getActiveWeaponItem();
		final var held = owner.getActiveWeaponInstance();
		if (weapon == null || held == null || flags < 1 || flags > 3 || initial < 1 || initial > 128
			|| !owner.getAutoSoulShot().isEmpty() || PlayerNativeEvidence.directShotFlags(held) != 0
			|| !(ItemData.getInstance().getTemplate(itemId) instanceof EtcItem template) || !template.isStackable()
			|| template.getCrystalTypePlus() != weapon.getCrystalTypePlus())
		{ throw new IllegalArgumentException("INVALID_UTILITY_SHOT_STOCK"); }
		final var handler = ItemHandler.getInstance().getHandler(template);
		final int expected = handler == null ? 0 : switch (handler.getClass().getName())
		{
			case "handlers.items.SoulShots" -> 1;
			case "handlers.items.SpiritShot" -> 2;
			case "handlers.items.BlessedSpiritShot" -> 4;
			default -> 0;
		};
		final boolean physical = expected == 1;
		final int cost = physical ? weapon.getSoulShotCount() : weapon.getSpiritShotCount();
		if (expected == 0 || cost <= 0 || initial < cost
			|| template.getDefaultAction() != (physical ? ActionType.SOULSHOT : ActionType.SPIRITSHOT)
			|| physical && weapon.getReducedSoulShot() > 0 && weapon.getReducedSoulShotChance() > 0)
		{ throw new IllegalArgumentException("UNKNOWN_UTILITY_SHOT_PRICE"); }
		final Item shots = item(owner, owner.getInventory(), itemId, initial);
		owner.addAutoSoulShot(itemId);
		if ((flags & 2) != 0)
		{
			PlayerNativeWork.run(owner, "SIM_TRAINER_UTILITY_PRECHARGE", () -> owner.rechargeShots(physical, !physical));
			if (PlayerNativeEvidence.directShotFlags(held) != expected || shots.getCount() != initial - cost)
			{ throw new IllegalArgumentException("NATIVE_UTILITY_SHOT_PRECHARGE_REFUSED"); }
		}
		if ((flags & 1) == 0) { owner.removeAutoSoulShot(itemId); }
	}

	private static SkillRef applyBuff(PhantomCombatScenarioGenerator generator, Player player, Variant weapon)
	{
		player.setTarget(player);
		final var skill = generator.gradedActor(player.getActiveClass(), player.getLevel(), weapon).candidates().stream()
			.filter(candidate -> candidate.ability() == Ability.SELF_OR_ALLY_BUFF)
			.map(candidate -> player.getKnownSkill(candidate.rank().skillId())).filter(Objects::nonNull)
			.filter(candidate -> !candidate.hasNegativeEffect() && !candidate.hasCastPreconditions() && !candidate.hasItemCastPreconditions()
				&& candidate.checkCondition(player, player, false) && candidate.checkCondition(player, player, true))
			.findFirst().orElseThrow(() -> new IllegalArgumentException("NO_SUPPORTED_SELF_BUFF"));
		PlayerNativeWork.run(player, "SIM_TRAINER_EFFECT_CAPTURE", () -> skill.applyEffects(player, player));
		return new SkillRef(skill.getId(), skill.getLevel());
	}

	private static PhantomCombatLinkedTraining.Fixture linked(PhantomCombatLinkedScenarios stock, Player owner, Monster target,
		SkillRef buff, Proposal proposal)
	{
		final var template = NpcData.getInstance().getTemplate(proposal.npc());
		final Summon controlled;
		final PhantomCombatLinkedTraining.Preparation prepared;
		if (proposal.fromControlItem())
		{
			final var control = item(owner, owner.getInventory(), proposal.pet().controlItemId(), 1);
			prepared = PhantomCombatLinkedTraining.prepare(stock, owner, target, proposal, buff);
			final var pet = new Pet(template, owner, control, (byte) proposal.level());
			try
			{
				pet.setCurrentFed(Math.max(1, (int) (pet.getMaxFed() * proposal.pet().hungryLimit() / 100f)));
				item(owner, pet.getInventory(), proposal.pet().foodItemIds().stream().min(Integer::compare).orElseThrow(), 4);
			}
			catch (RuntimeException error)
			{
				pet.getInventory().deleteMe();
				pet.deleteMe();
				throw error;
			}
			controlled = pet;
		}
		else
		{
			final var fact = proposal.summon();
			final var skill = owner.getKnownSkill(fact.skillId());
			if (skill == null || skill.getLevel() != proposal.rank().skillLevel())
			{ throw new IllegalArgumentException("LINKED_ACTIVATION_NOT_ACQUIRED"); }
			if (skill.getItemConsumeId() > 0) { item(owner, owner.getInventory(), skill.getItemConsumeId(), 2 * skill.getItemConsumeCount()); }
			if (fact.upkeepItemId() > 0 && fact.upkeepItemId() != skill.getItemConsumeId())
			{ item(owner, owner.getInventory(), fact.upkeepItemId(), 2 * fact.upkeepItemCount()); }
			prepared = PhantomCombatLinkedTraining.prepare(stock, owner, target, proposal, buff);
			final var servitor = new Servitor(template, owner);
			servitor.setReferenceSkill(skill);
			servitor.setExpMultiplier((float) fact.expMultiplier());
			servitor.setLifeTime(fact.lifetimeMillis());
			servitor.setItemConsume(new ItemHolder(fact.upkeepItemId(), fact.upkeepItemCount()));
			servitor.setItemConsumeInterval(fact.upkeepIntervalMillis());
			controlled = servitor;
		}
		try
		{
			controlled.setXYZ(X, Y, Z);
			controlled.fullRestore();
			owner.setPet(controlled);
			return PhantomCombatLinkedTraining.capture(prepared, controlled);
		}
		finally
		{
			owner.setPet(null);
			if (controlled instanceof Pet pet) { pet.getInventory().deleteMe(); }
			controlled.deleteMe();
		}
	}

	private static Item item(Player owner, org.l2jmobius.gameserver.model.itemcontainer.Inventory inventory, int id, int count)
	{
		if (count < 1 || ItemData.getInstance().getTemplate(id) == null) { throw new IllegalArgumentException("INVALID_STOCK_ITEM"); }
		final var item = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		if (inventory.addItem(ItemProcessType.REWARD, item, owner, null) != item)
		{ throw new IllegalStateException("Private fixture inventory refused an item"); }
		return item;
	}

	private static final class Managed implements AutoCloseable
	{
		private final PhantomIdentityLeaseRegistry.Lease identity;
		private final PhantomNativeWorkScope scope;
		private final Player player;
		private final boolean direct;

		private Managed(PlayerClass profession, boolean direct) throws Exception
		{
			this.direct = direct;
			final int id = ++_nextId;
			identity = Objects.requireNonNull(PhantomIdentityLeaseRegistry.getInstance().tryAcquire(id, PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM));
			final var authority = new PhantomNativeWorkScope[1];
			try
			{
				final Consumer<Player> bind = value ->
				{
					authority[0] = new PhantomNativeWorkScope(new Object(), value, identity, id, null, 0);
					value.attachNativeWorkOwner(authority[0]);
				};
				player = direct ? unpublished057(id, profession, bind) : unpublished(id, profession, "DB_FREE_SIM_TRAINER", bind);
				scope = authority[0];
				if (!scope.open() || !scope.isCurrent()) { throw new IllegalStateException("Fixture authority unavailable"); }
			}
			catch (Exception failure)
			{
				identity.close();
				throw failure;
			}
		}

		@Override
		public void close()
		{
			try
			{
				if (direct)
				{
					// An unpublished fixture has no effect-icon or status audience. Remove effects without queued packets.
					PlayerNativeWork.run(player, "SIM_TRAINER_DIRECT_CLEANUP", () -> player.getEffectList().stopAllEffectsWithoutExclusions(false, false));
				}
				else { player.stopAllEffects(); }
				player.stopAllTasks();
				player.getInventory().deleteMe();
				scope.drainAndSeal(System.nanoTime() + 5_000_000_000L);
				if (scope.outstanding() != 0 || scope.pendingTimers() != 0) { throw new IllegalStateException("Fixture leaked native work"); }
				scope.detach();
				verifyUnpublished(player);
			}
			finally
			{
				player.detachNativeWorkOwner(scope);
				identity.close();
			}
		}
	}

	private static Player unpublished057(int id, PlayerClass profession, Consumer<Player> bind) throws Exception
	{
		// These two constructors attempt an optional list restore before the private actor is admitted.
		// The uninitialized pool throws before obtaining any connection. Keep all other diagnostics.
		final Logger contacts = Logger.getLogger(ContactList.class.getName());
		final Logger blocks = Logger.getLogger(BlockList.class.getName());
		final Filter previousContacts = contacts.getFilter();
		final Filter previousBlocks = blocks.getFilter();
		try
		{
			suppressMissingPool(contacts, previousContacts, "restore");
			suppressMissingPool(blocks, previousBlocks, "loadList");
			return unpublished(id, profession, "DB_FREE_SIM_TRAINER", bind);
		}
		finally
		{
			contacts.setFilter(previousContacts);
			blocks.setFilter(previousBlocks);
		}
	}

	private static void suppressMissingPool(Logger logger, Filter previous, String method)
	{
		logger.setFilter(record -> (previous == null || previous.isLoggable(record))
			&& !(method.equals(record.getSourceMethodName()) && record.getThrown() instanceof IllegalStateException absent
				&& "Database connection pool is not initialized.".equals(absent.getMessage()) && !DatabaseFactory.isInitialized()));
	}

	private static void verifyUnpublished(Player player)
	{
		requireDatabaseFree();
		if (player.isSpawned() || World.getInstance().findObject(player.getObjectId()) != null)
		{ throw new IllegalStateException("Fixture is visible to World"); }
	}

	public static void requireDatabaseFree()
	{
		if (DatabaseFactory.isInitialized()) { throw new IllegalStateException("Training cannot initialize JDBC"); }
	}
}
