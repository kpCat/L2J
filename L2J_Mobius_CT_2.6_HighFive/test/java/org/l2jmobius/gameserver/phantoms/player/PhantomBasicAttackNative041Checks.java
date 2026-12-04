/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.BasicAttackReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.ActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTraining038Checks;
import org.l2jmobius.gameserver.phantoms.player.PhantomPickup109Checks.Managed;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Drives ordinary PlayerAI through the earned hit and the stock status writer. */
final class PhantomBasicAttackNative041Checks
{
	private static final int X = 7050;
	private static final int Y = 3711;
	private static final int BOW = 276;
	private static final int BONE_ARROW = 1341;
	private static final long PROFILE = 25;

	static void run(Path root) throws Exception
	{
		final long started = System.nanoTime();
		final var datapack = Path.of(".").toRealPath();
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")), "native041 needs a marked isolated shadow");
		final var shadow = root.resolve("native041-v2");
		final String destination = System.getProperty("phantom.combat.knowledgeV2.directory");
		check(destination != null && shadow.equals(Path.of(destination).normalize()) && !Files.exists(shadow)
			&& !Files.exists(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin")), "native041 requires fresh V1 and V2 scratch");
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "native041 stock fixture geodata missing");
		final int ground = geo.getHeight(X, Y, -2640);
		System.clearProperty("phantom.combat.knowledgeV2.shadow");
		PhantomCombatExperience.start(datapack);
		try { encounter(ground, false, false, false, catalog); }
		finally { PhantomCombatExperience.stop(); }
		check(!Files.exists(shadow), "default OFF created a V2 store");

		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		PhantomCombatExperience.start(datapack);
		final List<BasicAttackReceipt> witnesses;
		try
		{
			witnesses = List.of(encounter(ground, false, true, true, catalog), encounter(ground, true, false, true, catalog));
		}
		finally { PhantomCombatExperience.stop(); }
		try (var cold = new PhantomCombatKnowledgeStore(shadow, catalog.fingerprint()))
		{
			check(cold.receiptCount() == 3 && cold.legacy() == null,
				"expected two genuine basic attacks plus the separate native skill after cold open, got " + cold.receiptCount());
			for (BasicAttackReceipt witness : witnesses)
			{
				final var action = witness.action();
				final long now = System.currentTimeMillis();
				final var forecast = cold.forecast(Source.NATIVE, PROFILE, action.action(), action.context(), action.expected(), now);
				check(action.action().kind() == ActionKind.BASIC_ATTACK && forecast.episodes() == 1 && forecast.personalEpisodes() == 1
					&& forecast.situationEpisodes() == 1 && Math.abs(forecast.meanObserved() - witness.hp()) < 0.01,
					"cold typed basic evidence differs from its committed HP write: " + forecast);
				check(cold.forecast(Source.SIMULATED, PROFILE, action.action(), action.context(), action.expected(), now).episodes() == 0,
					"native ordinary credit escaped into simulated evidence");
				System.out.printf(java.util.Locale.ROOT, "TRAINING041_NATIVE actor=%d epoch=%d target=%d spawn=%d weapon=%d grade=%d hp=%.3f arrow=%d/%d%n",
					action.episode().actor(), action.episode().epoch(), action.episode().target(), action.episode().spawn(), action.context().gear(),
					action.context().situation() & 7, witness.hp(), action.ammunitionId(), action.ammunitionSpent());
			}
		}
		check(!DatabaseFactory.isInitialized(), "native041 initialized SQL");
		System.out.printf(java.util.Locale.ROOT, "TRAINING041_NATIVE_COLD_PASS receipts=3 basic=2 skill=1 SQL=0 sockets=0 wallSeconds=%.3f%n",
			(System.nanoTime() - started) / 1e9);
	}

	private static BasicAttackReceipt encounter(int ground, boolean ranged, boolean castSkill, boolean observe, PhantomCombatContextCatalog catalog) throws Exception
	{
		try (var managed = new Managed(PlayerClass.MAGE, PROFILE); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomPickup109Checks.setup038(actor, 20);
			final var generator = new PhantomCombatScenarioGenerator(catalog);
			final var plan = generator.actor(PlayerClass.MAGE.getId(), 20, 1);
			final var windRank = plan.candidates().stream().map(PhantomCombatScenarioGenerator.Candidate::rank)
				.filter(skill -> skill.skillId() == 1177).findFirst().orElseThrow();
			final var wind = SkillData.getInstance().getSkill(windRank.skillId(), windRank.skillLevel());
			actor.addSkill(wind, false);
			Item arrows = null;
			if (ranged)
			{
				equipDWeapon(actor, BOW);
				arrows = add(actor, BONE_ARROW, 20);
			}
			actor.setOnlineStatus(true, false);
			actor.spawnMe(X, Y, ground);
			final int reserved = IdManager.getInstance().getNextId();
			final var boss = new RaidBoss(NpcData.getInstance().getTemplate(25372));
			boss.setCurrentHpMp(boss.getMaxHp(), boss.getMaxMp());
			boss.disableCoreAI(true);
			boss.spawnMe(X + 25, Y, ground);
			try
			{
				check(GeoEngine.getInstance().canSeeTarget(actor, boss), "native041 target is unavailable");
				actor.setTarget(boss);
				final var witness = attack(actor, boss, arrows, observe);
				if (!observe) { return null; }
				attack(actor, boss, arrows, true); // A second genuine swing in the same episode spends no extra study credit.
				final var evidence = managed.scope.evidence();
				final var latest = evidence.lastBasicAttack();
				PlayerNativeWork.run(actor, "native041-unattributed", () -> boss.reduceCurrentHp(1, actor, null));
				check(evidence.lastBasicAttack() == latest, "unattributed HP damage produced a basic attack witness");
				if (castSkill)
				{
					PhantomCombatTraining038Checks.nativeCast(actor, boss, wind);
					refusedAttacks(actor, boss);
				}
				check(evidence.lastBasicAttack() == latest, "a stock skill or unattributed HP write reused the ordinary hit witness");
				check(managed.scope.firstNativeIncident() == null && !actor.isDead() && !boss.isDead(), "native041 fixture ended invalid");
				return witness;
			}
			finally
			{
				actor.getAI().setIntention(Intention.IDLE);
				actor.abortCast();
				actor.abortAttack();
				boss.stopAllEffects();
				boss.deleteMe();
				IdManager.getInstance().releaseId(reserved);
				actor.setOnlineStatus(false, false);
				if (actor.isSpawned()) { actor.decayMe(); }
			}
		}
	}

	private static void refusedAttacks(Player actor, RaidBoss target) throws InterruptedException
	{
		final var sword = actor.getActiveWeaponInstance();
		final var hammer = add(actor, 87, 1);
		refusedHit(actor, target, () -> actor.getInventory().equipItem(sword), () -> actor.getInventory().equipItem(hammer), "stale weapon");
		actor.getInventory().equipItem(sword);
		refusedHit(actor, target, () -> actor.setTarget(target), () -> actor.setTarget(null), "stale selected target");
		actor.setTarget(target);

		target.setMortal(false);
		try
		{
			final double delta = refusedHit(actor, target, () ->
			{
				target.setCurrentHp(target.getMaxHp());
				target.setCurrentHp(0.75);
			}, () -> { }, "clipping");
			check(delta == 0.75 && target.getCurrentHp() == 0, "native clipping did not commit its real floor HP delta");
		}
		finally { target.setCurrentHp(target.getMaxHp()); target.setMortal(true); }

		final var reflect = SkillData.getInstance().getSkill(948, 1);
		equipDWeapon(actor, 129);
		reflect.applyEffects(target, target);
		try
		{
			check(target.getStat().calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null) > 0, "stock reflect buff was not active");
			actor.setCurrentCp(0);
			final double originalHp = actor.getCurrentHp();
			refusedHit(actor, target, () -> { }, () -> { }, "reflection");
			check(actor.getCurrentHp() < originalHp, "stock swing did not cause reflected damage");
		}
		finally { target.stopSkillEffects(SkillFinishType.REMOVED, reflect.getId()); }
		System.out.println("TRAINING041_NATIVE_REFUSALS staleWeapon=true staleTarget=true clipping=true reflected=true unattributed=true skillSeparate=true");
	}

	private static double refusedHit(Player actor, RaidBoss target, Runnable prepare, Runnable change, String reason) throws InterruptedException
	{
		final var evidence = actor.getNativeWorkOwner().evidence();
		final var ordinaryBefore = evidence.lastDamage();
		final var typedBefore = evidence.lastBasicAttack();
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(14);
		while (evidence.lastDamage() == ordinaryBefore && System.nanoTime() < until)
		{
			if (actor.isAttackDisabled() || actor.isCastingNow()) { Thread.sleep(15); continue; }
			prepare.run();
			actor.getAI().setIntention(Intention.ATTACK, target);
			actor.getAI().setIntention(Intention.IDLE);
			change.run();
			final long hitDeadline = Math.min(until, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(actor.calculateTimeBetweenAttacks() + 300));
			while (evidence.lastDamage() == ordinaryBefore && System.nanoTime() < hitDeadline) { Thread.sleep(10); }
		}
		final var actual = evidence.lastDamage();
		check(actual != ordinaryBefore && actual.skill() == null && actual.hp() > 0, "negative fixture needs committed ordinary damage for " + reason);
		final var callbackFinished = new CountDownLatch(1);
		ThreadPool.schedule(callbackFinished::countDown, 0);
		check(callbackFinished.await(2, TimeUnit.SECONDS), "stock hit executor did not reach the assertion barrier");
		check(evidence.lastBasicAttack() == typedBefore, "native basic witness accepted " + reason);
		return actual.hp();
	}

	private static void equipDWeapon(Player actor, int itemId)
	{
		if (actor.getExpertiseLevel() == 0)
		{
			final var rank = SkillTreeData.getInstance().getAvailableAutoGetSkills(actor).stream()
				.filter(skill -> skill.getSkillId() == 239).findFirst().orElseThrow();
			actor.addSkill(SkillData.getInstance().getSkill(rank.getSkillId(), rank.getSkillLevel()), false);
		}
		final var weapon = add(actor, itemId, 1);
		check(weapon.getTemplate().checkCondition(actor, actor, false), "stock D weapon conditions rejected actor: " + itemId);
		actor.getInventory().equipItem(weapon);
		check(actor.getActiveWeaponInstance() == weapon && actor.getExpertiseLevel() >= weapon.getTemplate().getCrystalType().getLevel(),
			"native actor did not legally equip the D weapon: " + itemId);
	}

	private static Item add(Player actor, int itemId, long count)
	{
		final var item = new Item(itemId) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		check(actor.getInventory().addItem(ItemProcessType.REWARD, item, actor, null) == item, "stock item not present: " + itemId);
		return item;
	}

	private static BasicAttackReceipt attack(Player actor, RaidBoss target, Item arrows, boolean observe) throws InterruptedException
	{
		final var evidence = actor.getNativeWorkOwner().evidence();
		final var prior = evidence.lastDamage();
		final var priorBasic = evidence.lastBasicAttack();
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(14);
		while (System.nanoTime() < until)
		{
			if (actor.isAttackDisabled() || arrows != null && actor.getBowAttackEndTime() > GameTimeTaskManager.getInstance().getGameTicks())
			{ Thread.sleep(15); continue; }
			final long before = arrows == null ? 0 : arrows.getCount();
			actor.getAI().setIntention(Intention.ATTACK, target);
			actor.getAI().setIntention(Intention.IDLE);
			if (arrows != null) { check(arrows.getCount() == before - 1, "native bow failed to debit exactly one stock arrow"); }
			final long hitDeadline = Math.min(until, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(actor.calculateTimeBetweenAttacks() + 100));
			while (evidence.lastDamage() == prior && System.nanoTime() < hitDeadline) { Thread.sleep(10); }
			if (evidence.lastDamage() != prior) { break; }
		}
		final var receipt = evidence.lastDamage();
		check(receipt != null && receipt != prior && receipt.skill() == null && receipt.hp() > 0 && receipt.target().equals(target.getNativeEvidenceTarget()),
			"native ordinary attack did not damage the requested spawn");
		if (observe)
		{
			while (evidence.lastBasicAttack() == priorBasic && System.nanoTime() < until) { Thread.sleep(10); }
			final var basic = evidence.lastBasicAttack();
			check(basic != null && basic != priorBasic && basic.hp() == receipt.hp(), "ordinary positive HP write did not yield a typed native witness");
			check(basic.action().profile() == PROFILE && basic.action().weaponObjectId() == actor.getActiveWeaponInstance().getObjectId()
				&& basic.action().episode().spawn() == receipt.target().spawnGeneration()
				&& basic.action().ammunitionId() == (arrows == null ? 0 : BONE_ARROW)
				&& basic.action().ammunitionSpent() == (arrows == null ? 0 : 1), "native witness lost owner, weapon, spawn or ammunition identity");
			return basic;
		}
		check(evidence.lastBasicAttack() == null && evidence.basicAttackMisses() == 0, "default OFF still collected native basic evidence");
		return null;
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
