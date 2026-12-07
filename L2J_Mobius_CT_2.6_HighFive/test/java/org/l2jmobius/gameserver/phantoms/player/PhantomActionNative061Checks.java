package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomActionForecast061Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor047Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;

/** Stock actor, commands, earned hits and cast settlements with an unpublished V2 store. */
final class PhantomActionNative061Checks
{
	private static final long PROFILE = 47;
	private static final int X = 7050, Y = 3711;

	static void run(Path root) throws Exception
	{
		final var datapack = Path.of(".").toRealPath();
		if (!root.isAbsolute() || !root.toRealPath().equals(root) || !datapack.startsWith(root)
			|| !Files.isRegularFile(root.resolve(".codex-owned.json"))
			|| Files.exists(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin")))
		{ throw new IllegalArgumentException("061 requires a fresh owned physical fixture"); }
		final var store = root.resolve("native061-v2-" + UUID.randomUUID());
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		System.setProperty("phantom.combat.knowledgeV2.directory", store.toString());
		System.setProperty("phantom.combat.knowledgeV2.decisionMode", "NATIVE");
		System.setProperty("phantom.combat.knowledgeV2.ordinaryActions", "true");
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "061 stock geodata absent");
		final int z = geo.getHeight(X, Y, -2640);
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final List<PhantomTacticalDecision.Choice> witnessed = new ArrayList<>();
		PhantomCombatExperience.start(datapack);
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.FIGHTER, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var player = managed.player;
			PhantomPickup109Checks.setupStockActor(player, 8);
			equip(player, 1);
			player.getAutoUseSettings().getAutoActions().add(2);
			player.setOnlineStatus(true, false);
			player.spawnMe(X, Y, z);
			player.setAutoPlayingRegistration(true);
			try
			{
				int misses = 0;
				for (int i = 0; i < 16; i++)
				{
					final var monster = spawn(z, 24 + i % 3);
					try
					{
						final var choice = choose(player, monster, null, true);
						if (!basic(player, monster, choice)) { misses++; }
					}
					finally { reset(player, monster); }
				}
				PhantomNativeCombatAdvisor047Checks.refresh();
				double stockError = 0, forecastError = 0;
				int holdoutHits = 0, calibratedHits = 0;
				for (int i = 0; i < 8; i++)
				{
					final var control = spawn(z, 27 + i % 3);
					try
					{
						final var choice = choose(player, control, null, true);
						final var prediction = PhantomActionForecast061Checks.prediction(choice);
						check(prediction[2] >= 8, "compatible native hits were not available to the hot forecast");
						if (basic(player, control, choice))
						{
							final var receipt = player.getNativeWorkOwner().evidence().lastBasicAttack();
							final double uncalibrated = receipt.action().critical() ? prediction[3] : prediction[0];
							final double calibrated = uncalibrated * prediction[1] / prediction[0];
							if (calibrated != uncalibrated) { calibratedHits++; }
							stockError += Math.abs(uncalibrated - receipt.hp());
							forecastError += Math.abs(calibrated - receipt.hp());
							holdoutHits++;
						}
					}
					finally { reset(player, control); }
				}
				// The deterministic forecast check covers correction and clamping. Stock can already be accurate in this native holdout.
				check(holdoutHits > 0, "061 holdout did not settle an uncapped native hit");
				System.out.printf(java.util.Locale.ROOT, "061 holdout hits=%d calibrated=%d misses=%d trainMisses=%d stockMAE=%.4f forecastMAE=%.4f%n",
					holdoutHits, calibratedHits, 8 - holdoutHits, misses, stockError / holdoutHits, forecastError / holdoutHits);
				check(managed.scope.firstNativeIncident() == null, "061 native owner incident");
			}
			finally { player.setAutoPlayingRegistration(false); player.setOnlineStatus(false, false); player.decayMe(); }
			physical(z, witnessed);
			witnessed.add(magic(z, 2509, DirectShot.SPS));
			witnessed.add(magic(z, 3947, DirectShot.BSS));
			witnessed.add(ranged(z));
		}
		finally { PhantomCombatExperience.stop(); }
		PhantomActionForecast061Checks.verifyNativeStore(store, catalog.fingerprint(), witnessed);
		check(!DatabaseFactory.isInitialized(), "061 initialized a database");
	}

	private static PhantomTacticalDecision.Choice ranged(int z) throws Exception
	{
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.FIGHTER, PROFILE + 5);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomPickup109Checks.setupStockActor(actor, 8);
			equip(actor, 13);
			actor.getAutoUseSettings().getAutoActions().add(2);
			actor.setOnlineStatus(true, false);
			actor.spawnMe(X, Y, z);
			final var monster = spawn(z, 55);
			try
			{
				actor.setTarget(monster);
				final var depleted = PhantomTacticalDecision.choose(actor, monster, false, true, _ -> false,
					_ -> null, false, false, managed.scope.profileId(), true);
				check(depleted == null || depleted.ordinaryAction() == null, "061 forecast admitted a depleted bow");
				final var arrow = new Item(actor.getObjectId() + 150_000, 17) { @Override public void updateDatabase(boolean force) { } };
				arrow.setCount(1);
				check(actor.getInventory().addItem(ItemProcessType.REWARD, arrow, actor, null) == arrow, "061 stock arrow missing");
				final var choice = choose(actor, monster, null, true);
				final boolean hit = basic(actor, monster, choice);
				check(arrow.getCount() == 0, "061 bow did not debit its last native arrow");
				if (hit) { check(managed.scope.evidence().lastBasicAttack().action().ammunitionId() == 17, "061 bow lost the arrow witness"); }
				System.out.println("061 short bow stock arrow debit=1, hit=" + hit);
				return choice;
			}
			finally { reset(actor, monster); actor.setOnlineStatus(false, false); actor.decayMe(); }
		}
	}

	private static void physical(int z, List<PhantomTacticalDecision.Choice> witnessed) throws Exception
	{
		// The normal actor progress observation has a 16-target cap. Give this fixture its own owner.
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.FIGHTER, PROFILE + 4);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var player = managed.player;
			PhantomPickup109Checks.setupStockActor(player, 8);
			final var sword = equip(player, 1);
			player.getAutoUseSettings().getAutoActions().add(2);
			player.setOnlineStatus(true, false);
			player.spawnMe(X, Y, z);
			try
			{
				final var paid = new Item(player.getObjectId() + 150_000, 1835) { @Override public void updateDatabase(boolean force) { } };
				paid.setCount(16);
				check(player.getInventory().addItem(ItemProcessType.REWARD, paid, player, null) == paid, "061 paid stock missing");
				managed.scope.requireOffensiveShots(true);
				final var paidTarget = spawn(z, 24);
				try
				{
					final var choice = choose(player, paidTarget, null, true);
					final long before = paid.getCount();
					final boolean hit = basic(player, paidTarget, choice);
					check(paid.getCount() == before - 1, "061 paid basic did not debit exactly one SS");
					check(!hit || player.getNativeWorkOwner().evidence().lastBasicAttack().action().soulshot(), "061 paid hit lost actual charge");
					witnessed.add(choice);
				}
				finally { reset(player, paidTarget); }
				managed.scope.requireOffensiveShots(false);
				sword.unChargeAllShots();
				final var power = SkillData.getInstance().getSkill(3, 3);
				final var unlearned = spawn(z, 24);
				try
				{
					player.setTarget(unlearned);
					final var choice = PhantomTacticalDecision.choose(player, unlearned, false, false, skill -> skill == power,
						_ -> null, false, false, managed.scope.profileId(), true);
					check(choice == null || choice.ordinaryAction() == null, "061 forecast admitted an unlearned rank");
				}
				finally { reset(player, unlearned); }
				player.addSkill(power, false);
				final var multiple = spawn(z, 24);
				try
				{
					final var choice = choose(player, multiple, power, true, true);
					player.setTarget(null);
					check(!choice.current(player, multiple), "061 compared plan survived a target identity change");
					player.setTarget(multiple);
					if (choice.attack()) { basic(player, multiple, choice); }
					else { cast(player, multiple, power, DirectShot.NONE, choice); }
					System.out.println("061 ready basic and Power Strike, compared and dispatched=" + choice.decision().first().id());
				}
				finally { reset(player, multiple); }
				final var direct = spawn(z, 24);
				try
				{
					final var choice = choose(player, direct, power, false);
					cast(player, direct, power, DirectShot.NONE, choice);
					witnessed.add(choice);
				}
				finally { reset(player, direct); }
				final var charged = spawn(z, 24);
				try
				{
					player.setTarget(charged);
					player.setCurrentMp(0);
					final var emptyMp = PhantomTacticalDecision.choose(player, charged, false, false, skill -> skill == power,
						_ -> null, false, false, managed.scope.profileId(), true);
					check(emptyMp == null || emptyMp.ordinaryAction() == null, "061 forecast admitted a cast with no MP");
					player.addAutoSoulShot(1835);
					final long before = paid.getCount();
					final var choice = choose(player, charged, power, false);
					cast(player, charged, power, DirectShot.SS, choice);
					final int cost = sword.getWeaponItem().getSoulShotCount();
					check(paid.getCount() == before - 2L * cost, "061 direct SS did not settle its used and carried charge");
					witnessed.add(choice);
					System.out.println("061 Power Strike SS item=1835 debit=" + (before - paid.getCount()));
				}
				finally { reset(player, charged); }
			}
			finally { player.setOnlineStatus(false, false); player.decayMe(); }
		}
	}

	private static PhantomTacticalDecision.Choice magic(int z, int shotId, DirectShot shot) throws Exception
	{
		final boolean failures = PlayerConfig.ALT_GAME_MAGICFAILURES;
		final int critical = PlayerConfig.MAX_MCRIT_RATE;
		PlayerConfig.ALT_GAME_MAGICFAILURES = false;
		PlayerConfig.MAX_MCRIT_RATE = 0;
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.MAGE, PROFILE + shot.ordinal());
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomPickup109Checks.setupStockActor(actor, 8);
			final var weapon = equip(actor, 1);
			final var wind = SkillData.getInstance().getSkill(1177, 1);
			actor.addSkill(wind, false);
			final var stock = new Item(actor.getObjectId() + 150_000, shotId) { @Override public void updateDatabase(boolean force) { } };
			stock.setCount(16);
			check(actor.getInventory().addItem(ItemProcessType.REWARD, stock, actor, null) == stock, "061 magic stock missing");
			actor.addAutoSoulShot(shotId);
			actor.setOnlineStatus(true, false);
			actor.spawnMe(X, Y, z);
			final var monster = spawn(z, 55);
			try
			{
				final long before = stock.getCount();
				final var choice = choose(actor, monster, wind, false);
				cast(actor, monster, wind, shot, choice);
				final int cost = weapon.getWeaponItem().getSpiritShotCount();
				check(stock.getCount() == before - 2L * cost, "061 magic did not settle a used charge and one carried forward");
				System.out.println("061 stock cast=" + shot + " item=" + shotId + " debit=" + (before - stock.getCount()));
				return choice;
			}
			finally { reset(actor, monster); actor.setOnlineStatus(false, false); actor.decayMe(); }
		}
		finally
		{
			PlayerConfig.ALT_GAME_MAGICFAILURES = failures;
			PlayerConfig.MAX_MCRIT_RATE = critical;
		}
	}

	private static void cast(Player player, Monster target, Skill skill, DirectShot shot,
		PhantomTacticalDecision.Choice choice) throws InterruptedException
	{
		final var evidence = player.getNativeWorkOwner().evidence();
		final var previous = evidence.lastDamage();
		final double beforeHp = target.getCurrentHp(), beforeMp = player.getCurrentMp();
		check(choice.dispatchMatched(() -> PhantomTacticalDecision.observeCast(player, target, choice,
			() -> player.useMagic(skill, false, true)), false), "061 native cast command rejected");
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
		while ((evidence.lastDamage() == previous || player.isCastingNow()) && System.nanoTime() < until) { Thread.sleep(10); }
		final var damage = evidence.lastDamage();
		check(damage != null && damage != previous && damage.target().equals(target.getNativeEvidenceTarget())
			&& damage.skill() != null && damage.skill().skillId() == skill.getId() && damage.skill().skillLevel() == skill.getLevel()
			&& damage.skill().actualShot() == shot && damage.skill().cast().paidMp(
				player.getStat().getMpInitialConsume(skill), player.getStat().getMpConsume(skill)),
			"061 direct cast did not produce its exact native HP and shot receipt, HP=" + beforeHp + "->" + target.getCurrentHp()
				+ ", MP=" + beforeMp + "->" + player.getCurrentMp() + ", receipt=" + damage + ", expectedShot=" + shot);
	}

	private static Item equip(Player player, int id)
	{
		final var item = new Item(player.getObjectId() + 100_000, id) { @Override public void updateDatabase(boolean force) { } };
		check(player.getInventory().addItem(ItemProcessType.REWARD, item, player, null) == item, "061 stock weapon missing");
		player.getInventory().equipItem(item);
		check(player.getActiveWeaponInstance() == item, "061 stock weapon not equipped");
		return item;
	}

	private static Monster spawn(int z, int distance)
	{
		final int reserved = IdManager.getInstance().getNextId();
		final Monster monster;
		try { monster = new Monster(NpcData.getInstance().getTemplate(20016)); }
		finally { IdManager.getInstance().releaseId(reserved); }
		monster.disableCoreAI(true);
		monster.setCurrentHpMp(monster.getMaxHp(), monster.getMaxMp());
		monster.spawnMe(X + distance, Y, z);
		monster.getStatus().stopHpMpRegeneration();
		return monster;
	}

	private static PhantomTacticalDecision.Choice choose(Player actor, Monster target, Skill skill, boolean basic) throws InterruptedException
	{
		return choose(actor, target, skill, basic, false);
	}

	private static PhantomTacticalDecision.Choice choose(Player actor, Monster target, Skill skill, boolean basic, boolean comparison) throws InterruptedException
	{
		actor.stopMove(actor.getLocation());
		actor.setTarget(target);
		actor.setCurrentHpMp(actor.getMaxHp(), actor.getMaxMp());
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
		while (System.nanoTime() < until)
		{
			final var choice = PhantomTacticalDecision.choose(actor, target, false, basic, known -> known == skill,
				_ -> null, false, false, actor.getNativeWorkOwner().profileId(), true);
			if (choice != null && choice.ordinaryAction() != null && (!comparison || choice.ordinaryCompared())
				&& choice.current(actor, target)) { return choice; }
			Thread.sleep(10);
		}
		throw new AssertionError("061 did not choose a supported native action");
	}

	private static boolean basic(Player actor, Monster target, PhantomTacticalDecision.Choice choice) throws InterruptedException
	{
		final var evidence = actor.getNativeWorkOwner().evidence();
		check(PlayerNativeWork.observationEvidence(actor) == evidence && actor.isInSurroundingRegion(target),
			"061 fixture actor and spawn did not share a current native observation region");
		final var previous = evidence.lastBasicAttack();
		final var damage = evidence.lastDamage();
		final double targetHp = target.getCurrentHp();
		final long misses = evidence.basicAttackMisses();
		check(choice.attack() && choice.dispatchMatched(() ->
		{
			actor.getAI().setIntention(Intention.ATTACK, target);
			check(actor.isAttackingNow(), "061 PlayerAI did not publish the native swing, intention=" + actor.getAI().getIntention()
				+ ", peace=" + target.isInsidePeaceZone(actor) + ", range=" + actor.calculateDistance3D(target)
				+ ", evidence=" + evidence.snapshot().firstUnprovenReason());
			actor.getAI().setIntention(Intention.IDLE);
			return true;
		}, false), "061 basic command did not reach stock PlayerAI");
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
		while (evidence.lastBasicAttack() == previous && evidence.basicAttackMisses() == misses && System.nanoTime() < until)
		{ Thread.sleep(10); }
		final var receipt = evidence.lastBasicAttack();
		check(receipt != previous || evidence.basicAttackMisses() > misses,
			"061 native basic did not resolve, HP=" + targetHp + "->" + target.getCurrentHp()
				+ ", nativeDamage=" + (evidence.lastDamage() != damage) + ", evidence=" + evidence.snapshot().firstUnprovenReason());
		Thread.sleep(35);
		if (receipt == previous) { return false; }
		check(receipt.action().ordinary() != null && receipt.action().episode().spawn() == target.getNativeEvidenceTarget().spawnGeneration(),
			"061 hit receipt did not retain the owned forecast and exact spawn");
		return true;
	}

	private static void reset(Player actor, Monster monster)
	{
		actor.abortAttack();
		actor.abortCast();
		actor.getAI().setIntention(Intention.IDLE);
		actor.getAttackByList().clear();
		monster.clearAggroList();
		monster.deleteMe();
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private PhantomActionNative061Checks() { }
}
