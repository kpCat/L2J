package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomDirectCombat057Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomDirectCombat057Checks.Charge;
import org.l2jmobius.gameserver.phantoms.combat.PhantomDirectCombat057Checks.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;

/** Ordinary native effects and inventory debits on unmodified stock actors and targets. */
final class PhantomDirectNative057Checks
{
	private static final int X = 7050, Y = 3711, PROFILE = 57;

	static void run(Path scratch) throws Exception
	{
		run(scratch, null, null);
	}

	static void runAdvice(Path scratch, Path learned, String approved) throws Exception
	{
		run(scratch, learned, approved);
	}

	private static void run(Path scratch, Path learned, String approved) throws Exception
	{
		final Path root = scratch.toRealPath();
		final Path game = Path.of(".").toRealPath();
		check(game.startsWith(root) && Files.isRegularFile(root.resolve(".codex-owned.json"))
			&& !DatabaseFactory.isInitialized(), "057 requires owned DB-free stock inputs");
		final Path output = root.resolve("native057-v2-" + UUID.randomUUID());
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		System.setProperty("phantom.combat.knowledgeV2.directory", output.toString());
		System.setProperty("phantom.combat.knowledgeV2.decisionMode", "OFF");
		System.setProperty("phantom.combat.knowledgeV2.shotAware", "true");
		if (learned != null) { System.setProperty("phantom.combat.sim057", "FOLLOW:" + approved); }
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var catalog = PhantomCombatContextCatalog.load(game);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "057 needs actual stock geodata");
		final int z = geo.getHeight(X, Y, -2640);
		PhantomCombatExperience.start(game);
		try
		{
			if (learned != null)
			{
				final var openings = PhantomDirectCombat057Checks.loadFixture(learned, approved);
				boolean applied = false;
				for (var opening : openings.stream().limit(16).toList())
				{
					if (advice(opening, z)) { applied = true; break; }
				}
				check(applied, "no qualified direct advice receipt from the verified bounded course: " + PhantomDirectCombat057Checks.fixtureStatus());
			}
			else
			{
				if (!Boolean.getBoolean("phantom.test.057.magicOnly"))
				{
					ranged(generator, PlayerClass.FIGHTER, 12, 13, 17, 1835, 20016, z);
					ranged(generator, PlayerClass.WARDER, 25, 9212, 9633, 1463, 20206, z);
				}
				magic(generator, 2509, ShotType.SPIRITSHOTS, PlayerNativeEvidence.DirectShot.SPS, z);
				magic(generator, 3947, ShotType.BLESSED_SPIRITSHOTS, PlayerNativeEvidence.DirectShot.BSS, z);
			}
			check(!DatabaseFactory.isInitialized(), "057 native controls initialized a JDBC pool");
		}
		finally { PhantomCombatExperience.stop(); }
	}

	private static boolean advice(Opening opening, int z) throws Exception
	{
		final var profession = PlayerClass.getPlayerClass(opening.classId());
		try (var managed = new PhantomPickup109Checks.Managed(profession, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			StockCombatTrainingCapture.setupStockActor(actor, opening.level());
			if (opening.ammoCount() > 0) { stock(actor, opening.ammo(), opening.ammoCount()); }
			PhantomMatchedNative049Checks.equipStock(actor, profession, opening.level(), opening.weapon());
			managed.scope.requireOffensiveShots(opening.prepares());
			final var target = target(actor, opening.npc(), opening.distance(), z);
			try
			{
				install(actor, opening.physical(), true);
				install(actor, opening.magic(), false);
				final var choice = PhantomMatchedNative049Checks.pick(actor, target, true, true, _ -> true);
				if (choice == null || !choice.matchedAdvised() || choice.decision().first().id() != opening.preferred()) { return false; }
				final double hp = target.getCurrentHp();
				final boolean dispatched = choice.dispatchMatched(() ->
				{
					if (!choice.current(actor, target)) { return false; }
					if (choice.attack())
					{
						actor.getAI().setIntention(Intention.ATTACK, target);
						actor.getAI().setIntention(Intention.IDLE);
					}
					else if (!PhantomTacticalDecision.observeCast(actor, target, choice, () -> actor.useMagic(choice.skill(), false, true)))
					{ return false; }
					PhantomTacticalDecision.submitted("057-bounded-native", PROFILE, actor, target, choice);
					return true;
				}, false);
				if (!dispatched) { return false; }
				final long until = System.nanoTime() + Duration.ofSeconds(7).toNanos();
				while (System.nanoTime() < until && !PhantomDirectCombat057Checks.fixtureStatus()
					.contains("\"lastReceiptOrdinal\":" + opening.ordinal() + ","))
				{
					final var damage = managed.scope.evidence().lastDamage();
					if (!choice.attack() && damage != null && damage.skill() != null && !damage.skill().shotPending())
					{ org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor047Checks.observe(damage); }
					Thread.sleep(10);
				}
				if (target.getCurrentHp() >= hp || !PhantomDirectCombat057Checks.fixtureStatus()
					.contains("\"lastReceiptOrdinal\":" + opening.ordinal() + ",")) { return false; }
				System.out.printf("NATIVE057_APPLIED ordinal=%d action=%d HP-loss=%.1f%n", opening.ordinal(), opening.preferred(), hp - target.getCurrentHp());
				return true;
			}
			finally { reset(actor, target); }
		}
	}

	private static void install(Player actor, Charge charge, boolean physical)
	{
		if (charge.mode() == PlayerNativeEvidence.DirectShot.NONE) { return; }
		final long count = charge.count() + (charge.prepared() ? charge.cost() : 0);
		if (count > 0) { stock(actor, charge.item(), count); }
		if (charge.auto() || charge.prepared()) { actor.addAutoSoulShot(charge.item()); }
		if (charge.prepared()) { actor.rechargeShots(physical, !physical); }
		if (!charge.auto() && charge.prepared()) { actor.removeAutoSoulShot(charge.item()); }
	}

	private static void ranged(PhantomCombatScenarioGenerator generator, PlayerClass profession, int level, int weaponId, int ammoId,
		int shotId, int npc, int z) throws Exception
	{
		try (var managed = new PhantomPickup109Checks.Managed(profession, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			StockCombatTrainingCapture.setupStockActor(actor, level);
			final var ammo = stock(actor, ammoId, 3);
			PhantomMatchedNative049Checks.equipStock(actor, profession, level, weaponId);
			final var weapon = actor.getActiveWeaponItem();
			final int price = weapon.getSoulShotCount();
			final var shots = stock(actor, shotId, 4L * price);
			final var target = target(actor, npc, 120, z);
			try
			{
				actor.addAutoSoulShot(shotId);
				actor.rechargeShots(true, false);
				check(actor.isChargedShot(ShotType.SOULSHOTS) && shots.getCount() == 3L * price, "native SS precharge exact debit");
				check(actor.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LHAND) == ammo, "native ammo not in LHAND");
				check(PhantomDirectCombat057Checks.basicReady(actor, target), "057 refused real ranged weapon and exact ammunition");
				PhantomDirectCombat057Checks.stockRanged(generator, actor, target, ammoId, 3);
				double landed = 0;
				long misses = 0;
				for (int beforeAmmo = 3; beforeAmmo > 0; beforeAmmo--)
				{
					final double beforeHp = target.getCurrentHp();
					final double beforeMp = actor.getCurrentMp();
					actor.getAI().setIntention(Intention.ATTACK, target);
					actor.getAI().setIntention(Intention.IDLE);
					check(ammo.getCount() == beforeAmmo - 1, "ranged native ammo debit missing");
					check(actor.getCurrentMp() == beforeMp - PhantomDirectCombat057Checks.rangedMp(actor), "ranged native MP debit mismatch");
					check(!PhantomDirectCombat057Checks.basicReady(actor, target), "057 allowed ranged attack during reuse");
					final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
					while (System.nanoTime() < until && (actor.isAttackingOrCastingNow() || System.nanoTime() < until - TimeUnit.SECONDS.toNanos(5)))
					{ Thread.sleep(10); }
					check(!target.isAlikeDead() && !actor.isAttackingOrCastingNow(), "unexpected terminal state after controlled attack");
					final double loss = beforeHp - target.getCurrentHp();
					if (loss > 0) { landed += loss; }
					else { misses++; }
					check(actor.isChargedShot(ShotType.SOULSHOTS), "paid charge not retained/recharged");
				}
				check(landed > 0 && shots.getCount() == misses * price && actor.getInventory().getItemByObjectId(ammo.getObjectId()) == null
					&& !PhantomDirectCombat057Checks.basicReady(actor, target), "last ammunition or paid ranged HP/stock proof absent");
				System.out.printf("NATIVE057 %s ammo=%d 3->0 SS=%d -> %d HP-loss=%.1f misses=%d%n",
					weapon.getItemType(), ammoId, 4L * price, shots.getCount(), landed, misses);
			}
			finally { reset(actor, target); }
		}
	}

	private static void magic(PhantomCombatScenarioGenerator generator, int shotId, ShotType flag,
		PlayerNativeEvidence.DirectShot mode, int z) throws Exception
	{
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.MAGE, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomMatchedNative049Checks.equipStock(actor, PlayerClass.MAGE, 14, 1);
			final int price = actor.getActiveWeaponItem().getSpiritShotCount();
			final var shots = stock(actor, shotId, 2L * price);
			final var target = target(actor, 20016, 300, z);
			try
			{
				final var skill = actor.getKnownSkill(1177);
				check(skill != null && !PhantomDirectCombat057Checks.basicReady(actor, target) && L2jCombatBackend.nativePveSkillReady(actor, target, skill),
					"magic-only native cast needs its own range");
				actor.addAutoSoulShot(shotId);
				actor.rechargeShots(false, true);
				check(actor.isChargedShot(flag) && shots.getCount() == price, "native magic precharge exact debit");
				PhantomDirectCombat057Checks.stockMagic(generator, actor, target, skill.getId(), mode);
				final double hp = target.getCurrentHp();
				final double mp = actor.getCurrentMp();
				final double cost = actor.getStat().getMpInitialConsume(skill) + actor.getStat().getMpConsume(skill);
				check(actor.useMagic(skill, false, true), "native magic-only cast refused");
				final long until = System.nanoTime() + Duration.ofSeconds(7).toNanos();
				double previousMp = mp;
				double debitedMp = 0;
				while (System.nanoTime() < until && (actor.isCastingNow() || target.getCurrentHp() == hp || shots.getCount() != 0))
				{
					final double currentMp = actor.getCurrentMp();
					debitedMp += Math.max(0, previousMp - currentMp);
					previousMp = currentMp;
					Thread.sleep(1);
				}
				debitedMp += Math.max(0, previousMp - actor.getCurrentMp());
				check(target.getCurrentHp() < hp && Math.abs(debitedMp - cost) < 1e-9 && shots.getCount() == 0 && actor.isChargedShot(flag),
					"native " + mode + " HP " + hp + " -> " + target.getCurrentHp() + " MP " + mp + " -> " + actor.getCurrentMp()
						+ " debit=" + debitedMp + " cost=" + cost + " stock=" + shots.getCount() + " charged=" + actor.isChargedShot(flag));
				System.out.printf("NATIVE057 %s skill=%d:%d stock=%d -> %d -> 0 HP-loss=%.1f MP=%.1f%n",
					mode, skill.getId(), skill.getLevel(), 2L * price, price, hp - target.getCurrentHp(), debitedMp);
			}
			finally { reset(actor, target); }
		}
	}

	private static Monster target(Player actor, int npc, int distance, int z)
	{
		final var target = new Monster(NpcData.getInstance().getTemplate(npc));
		target.disableCoreAI(true);
		actor.setOnlineStatus(true, false);
		actor.spawnMe(X, Y, z);
		target.spawnMe(X + distance, Y, z);
		actor.setTarget(target);
		actor.setAutoPlayingRegistration(true);
		actor.setCurrentHpMp(0.85 * actor.getMaxHp(), 0.85 * actor.getMaxMp());
		target.fullRestore();
		actor.getStatus().stopHpMpRegeneration();
		target.getStatus().stopHpMpRegeneration();
		check(GeoEngine.getInstance().canSeeTarget(actor, target), "native target is out of LOS");
		return target;
	}

	private static Item stock(Player player, int id, long count)
	{
		final Item item = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		check(player.getInventory().addItem(ItemProcessType.REWARD, item, player, null) == item, "no exact stock item " + id);
		return item;
	}

	private static void reset(Player actor, Monster target)
	{
		actor.abortCast();
		actor.abortAttack();
		actor.getAI().setIntention(Intention.IDLE);
		actor.setAutoPlayingRegistration(false);
		target.deleteMe();
	}

	private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
