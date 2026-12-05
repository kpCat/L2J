package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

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
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor047Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeShot051Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;

final class PhantomNativeShot051Fixture
{
	private static final String MODE = "phantom.combat.knowledgeV2.decisionMode";
	private static final String ENABLE = "phantom.combat.knowledgeV2.shotAware";
	private static final int X = 7050, Y = 3711, NPC = 20016;
	private static final int BSS = 3947, SPS = 2509, SS = 1835;
	private record MagicPriors(double legacy, double blessed) { }

	private static final class StockWeapon extends Item
	{
		volatile long paidAtClear = -1;
		Item stock;
		ShotType expected;

		StockWeapon(int actor) { super(actor + 100_000, 1); }
		@Override public void updateDatabase(boolean force) { }

		@Override public void setChargedShot(ShotType type, boolean charged)
		{
			final boolean clearing = !charged && type == expected && isChargedShot(type);
			super.setChargedShot(type, charged);
			if (clearing && !isChargedShot(type)) { paidAtClear = stock.getCount(); }
		}
	}

	static void run(Path root) throws Exception
	{
		final Path datapack = Path.of(".").toRealPath();
		final Path store = root.resolve("shot051-v2");
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")) && !Files.exists(store)
			&& !Files.exists(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin"))
			&& !Files.exists(datapack.resolve("data/phantoms/combat/learned/experience-v1.previous"))
			&& Boolean.getBoolean("phantom.combat.knowledgeV2.shadow")
			&& store.equals(Path.of(System.getProperty("phantom.combat.knowledgeV2.directory"))), "051 requires a fresh marked DB-free lane");
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var geo = GeoEngine.getInstance();
		final int z = geo.getHeight(X, Y, -2640);
		check(geo.hasGeo(X, Y), "051 stock geodata absent");
		final var receipts = new ArrayList<DamageReceipt>();
		final boolean magicFailure = PlayerConfig.ALT_GAME_MAGICFAILURES;
		final int magicCriticalCap = PlayerConfig.MAX_MCRIT_RATE;
		PlayerConfig.ALT_GAME_MAGICFAILURES = false;
		PlayerConfig.MAX_MCRIT_RATE = 0;
		try
		{
			System.setProperty(ENABLE, "true");
			physical(datapack, catalog, receipts, z);
			final var priors = magicControls(datapack, catalog, receipts, z);
			final var query = qualifiedMagic(datapack, catalog, store, receipts, z, priors);
			PhantomCombatExperience.stop();
			PhantomNativeShot051Checks.verify(catalog, datapack, store, query, receipts);
		}
		finally
		{
			PhantomCombatExperience.stop();
			PlayerConfig.ALT_GAME_MAGICFAILURES = magicFailure;
			PlayerConfig.MAX_MCRIT_RATE = magicCriticalCap;
		}
	}

	private static MagicPriors magicControls(Path datapack, PhantomCombatContextCatalog catalog,
		List<DamageReceipt> receipts, int z) throws Exception
	{
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.MAGE, 47);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			final Skill skill = prepareActor(actor, catalog, 1177, z);
			final var weapon = equip(actor);
			var control = target(z, 55);
			try
			{
				System.setProperty(ENABLE, "false");
				start(datapack, "OFF");
				actor.addAutoSoulShot(BSS);
				final double old = damage(choose(actor, control, skill));
				System.setProperty(ENABLE, "true");
				start(datapack, "OFF");
				check(damage(choose(actor, control, skill)) == old, "depleted autoshot altered the stock fallback");
				final var blessed = stock(actor, BSS);
				final var spirit = stock(actor, SPS);
				final var prior = choose(actor, control, skill, choice -> Math.abs(damage(choice) / old - 2) < 1e-9);
				final double blessedPrior = damage(prior);
				check(Math.abs(blessedPrior / old - 2) < 1e-9 && blessed.getCount() == 96
					&& !actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS), "paid BSS prior or read-only planning failed");
				actor.removeAutoSoulShot(BSS);
				check(!prior.current(actor, control), "auto change did not invalidate the legal choice");
				actor.addAutoSoulShot(BSS);
				final var reusable = choose(actor, control, skill);
				actor.disableSkill(skill, 1000);
				check(!reusable.current(actor, control), "reuse change did not invalidate the legal choice");
				actor.enableSkill(skill);
				actor.getInventory().unEquipItemInSlot(org.l2jmobius.gameserver.model.itemcontainer.Inventory.PAPERDOLL_RHAND);
				check(!reusable.current(actor, control), "weapon change did not invalidate the legal choice");
				actor.getInventory().equipItem(weapon);
				reset(actor, control);
				check(!reusable.current(actor, control), "removed spawn did not invalidate the legal choice");
				control = null;
				final var cancelled = target(z, 55);
				try { rejectCancelledAndForeign(managed, cancelled, skill); }
				finally { reset(actor, cancelled); }
				actor.removeAutoSoulShot(BSS);
				weapon.unChargeAllShots();
				final var noShot = target(z, 55);
				try { receipts.add(cast(managed, noShot, skill, weapon, null, null, DirectShot.NONE, false)); }
				finally { reset(actor, noShot); }
				actor.addAutoSoulShot(SPS);
				final var sps = target(z, 55);
				try { receipts.add(cast(managed, sps, skill, weapon, spirit, ShotType.SPIRITSHOTS, DirectShot.SPS, false)); }
				finally { reset(actor, sps); }
				weapon.unChargeAllShots();
				// Pay SPS first, then let the hit timer pay BSS above the existing SPS flag.
				actor.rechargeShots(false, true);
				check(actor.isChargedShot(ShotType.SPIRITSHOTS), "stock SPS did not charge");
				actor.removeAutoSoulShot(SPS);
				actor.addAutoSoulShot(BSS);
				final var both = target(z, 55);
				try { receipts.add(cast(managed, both, skill, weapon, blessed, ShotType.BLESSED_SPIRITSHOTS, DirectShot.BSS, false)); }
				finally { reset(actor, both); }
				check(actor.isChargedShot(ShotType.SPIRITSHOTS), "native BSS clear also removed the unrelated SPS flag");
				weapon.unChargeAllShots();
				// The materialized owner can choose paid BSS at cast preparation even with only SPS auto-enabled.
				managed.scope.requireOffensiveShots(true);
				actor.removeAutoSoulShot(BSS);
				actor.addAutoSoulShot(SPS);
				final var prepared = target(z, 55);
				try
				{
					choose(actor, prepared, skill, choice -> damage(choice) == blessedPrior);
					receipts.add(cast(managed, prepared, skill, weapon, blessed, ShotType.BLESSED_SPIRITSHOTS, DirectShot.BSS, false));
				}
				finally { reset(actor, prepared); managed.scope.requireOffensiveShots(false); }
				check(!DatabaseFactory.isInitialized() && managed.scope.firstNativeIncident() == null, "051 escaped DB-free ownership");
				return new MagicPriors(old, blessedPrior);
			}
			finally { if (control != null) { reset(actor, control); } depart(actor); }
		}
	}

	private static List<PhantomNativeShot051Checks.Probe> qualifiedMagic(Path datapack, PhantomCombatContextCatalog catalog, Path store,
		List<DamageReceipt> receipts, int z, MagicPriors priors) throws Exception
	{
		// Use a fresh owner so the independent BSS spawns fit the native evidence target budget.
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.MAGE, 47);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			final var skill = prepareActor(actor, catalog, 1177, z);
			final var weapon = equip(actor);
			final var blessed = stock(actor, BSS);
			final double blessedPrior = priors.blessed();
			Monster control = null;
			try
			{
				actor.addAutoSoulShot(BSS);
				for (int i = 0; i < 13; i++)
				{
					final var victim = target(z, 55);
					try { receipts.add(cast(managed, victim, skill, weapon, blessed, ShotType.BLESSED_SPIRITSHOTS, DirectShot.BSS, false)); }
					finally { reset(actor, victim); }
				}
				control = target(z, 55);
				final var query = PhantomNativeShot051Checks.probe(catalog, actor, control, skill, DirectShot.BSS, blessedPrior, 16);
				PhantomCombatExperience.stop();
				final double proposed = PhantomNativeShot051Checks.qualifiedMultiplier(catalog, store, query);
				final boolean expectedApplication = Math.abs(proposed - 1) >= 0.005;
				start(datapack, "SHADOW");
				choose(actor, control, skill);
				PhantomNativeCombatAdvisor047Checks.refresh();
				final var shadow = choose(actor, control, skill);
				check(!shadow.nativeAdvised() && damage(shadow) == blessedPrior, "SHADOW changed the shot prior");
				start(datapack, "NATIVE");
				choose(actor, control, skill);
				PhantomNativeCombatAdvisor047Checks.refresh();
				final var nativeChoice = choose(actor, control, skill, choice -> choice.nativeAdvised() == expectedApplication);
				final double expected = blessedPrior * (expectedApplication ? proposed : 1);
				check(Math.abs(damage(nativeChoice) - expected) <= 0.0001, "NATIVE forecast disagreed with the qualified BSS ledger");
				PhantomNativeCombatAdvisor047Checks.refresh();
				final String status = Files.readString(store.resolve("runtime-status.json"));
				check(status.matches("(?s).*\"deadline\":[0-9]+,\"qualified\":[1-9][0-9]*,\"applied\":"
					+ (expectedApplication ? "[1-9][0-9]*" : "0") + ",.*"), "NATIVE hot view did not qualify the expected BSS forecast");
				System.out.printf("051 A/B action=%d OFF-old=%.3f OFF-prior=%.3f SHADOW=%.3f NATIVE=%.3f proposed=%.8f applied=%s%n",
					skill.getId(), priors.legacy(), blessedPrior, damage(shadow), damage(nativeChoice), proposed, expectedApplication);
				receipts.add(cast(managed, control, skill, weapon, blessed, ShotType.BLESSED_SPIRITSHOTS, DirectShot.BSS, false));
				reset(actor, control);
				control = null;
				// Change enabled stock after dispatch, before the native hit timer can recharge.
				final var mismatch = target(z, 55);
				try { receipts.add(cast(managed, mismatch, skill, weapon, blessed, null, DirectShot.NONE, true)); }
				finally { reset(actor, mismatch); }
				check(!DatabaseFactory.isInitialized() && managed.scope.firstNativeIncident() == null, "051 escaped DB-free ownership");
				return List.of(query);
			}
			finally { if (control != null) { reset(actor, control); } depart(actor); }
		}
	}

	private static void physical(Path datapack, PhantomCombatContextCatalog catalog, List<DamageReceipt> receipts, int z) throws Exception
	{
		start(datapack, "OFF");
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.WARRIOR, 47);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			final Skill skill = prepareActor(actor, catalog, 3, z);
			final var weapon = equip(actor);
			final var shot = stock(actor, SS);
			final var target = target(z, 8, 18320);
			try
			{
				actor.setAutoPlayingRegistration(true);
				actor.addAutoSoulShot(SS);
				final double prior = 70 * (2 * actor.getPAtk(target) + skill.getPower(actor, target, false, true)) / target.getPDef(actor);
				final var choice = choose(actor, target, skill, projected -> Math.abs(damage(projected) - prior) < 1e-9);
				check(Math.abs(damage(choice) - prior) < 1e-9, "SS multiplied other damage besides PAtk");
				receipts.add(cast(managed, target, skill, weapon, shot, ShotType.SOULSHOTS, DirectShot.SS, false));
				check(!DatabaseFactory.isInitialized() && managed.scope.firstNativeIncident() == null, "051 physical owner incident");
			}
			finally { actor.setAutoPlayingRegistration(false); reset(actor, target); depart(actor); }
		}
		finally { PhantomCombatExperience.stop(); }
	}

	private static void start(Path datapack, String mode)
	{
		PhantomCombatExperience.stop();
		System.setProperty(MODE, mode);
		PhantomCombatExperience.start(datapack);
	}

	private static Skill prepareActor(Player actor, PhantomCombatContextCatalog catalog, int skillId, int z) throws Exception
	{
		PhantomPickup109Checks.setupStockActor(actor, 20);
		final var rank = new PhantomCombatScenarioGenerator(catalog).actor(actor.getActiveClass(), 20, 1).candidates().stream()
			.map(PhantomCombatScenarioGenerator.Candidate::rank).filter(candidate -> candidate.skillId() == skillId).findFirst().orElseThrow();
		final var skill = SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel());
		actor.addSkill(skill, false);
		actor.setOnlineStatus(true, false);
		actor.spawnMe(X, Y, z);
		return skill;
	}

	private static StockWeapon equip(Player actor)
	{
		final var weapon = new StockWeapon(actor.getObjectId());
		check(actor.getInventory().addItem(ItemProcessType.REWARD, weapon, actor, null) == weapon, "fixture weapon missing");
		actor.getInventory().equipItem(weapon);
		check(actor.getActiveWeaponInstance() == weapon, "fixture weapon inactive");
		return weapon;
	}

	private static Item stock(Player actor, int id)
	{
		final var item = new Item(90006000 + id, id) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(96);
		check(actor.getInventory().addItem(ItemProcessType.REWARD, item, actor, null) == item, "fixture shot stock missing");
		return item;
	}

	private static Monster target(int z, int distance)
	{
		return target(z, distance, NPC);
	}

	private static Monster target(int z, int distance, int npc)
	{
		final int reserved = IdManager.getInstance().getNextId();
		final Monster target;
		try { target = new Monster(NpcData.getInstance().getTemplate(npc)); }
		finally { IdManager.getInstance().releaseId(reserved); }
		check(target.getObjectId() > 0, "fixture NPC has no positive native objectId");
		target.disableCoreAI(true);
		target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
		target.spawnMe(X + distance, Y, z);
		target.getStatus().stopHpMpRegeneration();
		return target;
	}

	private static PhantomTacticalDecision.Choice choose(Player actor, Monster target, Skill skill)
	{
		return choose(actor, target, skill, _ -> true);
	}

	private static PhantomTacticalDecision.Choice choose(Player actor, Monster target, Skill skill, Predicate<PhantomTacticalDecision.Choice> expected)
	{
		actor.setCurrentHpMp(actor.getMaxHp(), actor.getMaxMp());
		actor.enableSkill(skill);
		actor.setTarget(target);
		for (int attempt = 0; attempt < 64; attempt++)
		{
			final var choice = PhantomTacticalDecision.choose(actor, target, false, false, known -> known == skill,
				_ -> null, false, false, 47, true);
			if (choice != null && choice.skill() == skill && !choice.decision().budgetLimited() && choice.current(actor, target)
				&& expected.test(choice)) { return choice; }
		}
		throw new AssertionError("051 missing legal native choice for " + skill.getId());
	}

	private static double damage(PhantomTacticalDecision.Choice choice) { return choice.decision().first().effects().getFirst().amount(); }

	private static void rejectCancelledAndForeign(PhantomPickup109Checks.Managed managed, Monster target, Skill skill) throws Exception
	{
		final var actor = managed.player;
		final var before = managed.scope.evidence().lastDamage();
		final var choice = choose(actor, target, skill);
		check(PhantomTacticalDecision.observeCast(actor, target, choice, () ->
		{
			final boolean queued = actor.useMagic(skill, false, true);
			actor.abortCast();
			return queued;
		}), "could not queue the cancelled control");
		Thread.sleep(4200);
		check(managed.scope.evidence().lastDamage() == before, "cancelled cast produced damage");
		PlayerNativeWork.run(actor, "NATIVE_SHOT_FIXTURE_FOREIGN", () -> target.reduceCurrentHp(1, actor, skill));
		final var foreign = managed.scope.evidence().lastDamage();
		check(foreign != null && foreign != before && foreign.skill() == null, "unbound HP write was attributed to the cancelled cast");
		PhantomNativeCombatAdvisor047Checks.observe(foreign);
	}

	private static DamageReceipt cast(PhantomPickup109Checks.Managed managed, Monster target, Skill skill, StockWeapon weapon,
		Item stock, ShotType clears, DirectShot actual, boolean changeAfterDispatch) throws Exception
	{
		final var actor = managed.player;
		weapon.paidAtClear = -1;
		weapon.expected = clears;
		weapon.stock = stock;
		if (clears != null) { weapon.setChargedShot(clears, false); weapon.paidAtClear = -1; }
		if (changeAfterDispatch) { weapon.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, false); }
		final var prior = managed.scope.evidence().lastDamage();
		final long before = stock == null ? 0 : stock.getCount();
		final double targetHp = target.getCurrentHp();
		if (clears == ShotType.SPIRITSHOTS || clears == ShotType.SOULSHOTS)
		{
			final boolean soul = clears == ShotType.SOULSHOTS;
			actor.rechargeShots(soul, !soul);
			final int cost = soul ? actor.getActiveWeaponItem().getSoulShotCount() : actor.getActiveWeaponItem().getSpiritShotCount();
			check(actor.isChargedShot(clears) && stock.getCount() == before - cost,
				"stock recharge failed: " + clears + " count=" + stock.getCount() + " enabled=" + actor.getAutoSoulShot());
		}
		final var choice = choose(actor, target, skill);
		check(PhantomTacticalDecision.observeCast(actor, target, choice, () ->
		{
			final boolean queued = actor.useMagic(skill, false, true);
			if (changeAfterDispatch)
			{
				actor.removeAutoSoulShot(stock.getId());
				weapon.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, false);
			}
			return queued;
		}), "native useMagic refused the legal choice");
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		DamageReceipt receipt;
		do
		{
			Thread.sleep(5);
			receipt = managed.scope.evidence().lastDamage();
		}
		while (System.nanoTime() < until && (receipt == null || receipt == prior || receipt.skill() == null
			|| receipt.skill().actualShot() == null || clears != null && weapon.paidAtClear == -1));
		check(receipt != null && receipt != prior && receipt.target().equals(target.getNativeEvidenceTarget()) && !target.isAlikeDead()
			&& receipt.actorObjectId() == actor.getObjectId() && receipt.epoch() == managed.scope.epoch()
			&& receipt.skill() != null && receipt.skill().skillId() == skill.getId() && receipt.skill().skillLevel() == skill.getLevel()
			&& receipt.skill().cast() != null && receipt.skill().cast().bound() && receipt.skill().weaponObjectId() == weapon.getObjectId()
			&& receipt.skill().actualShot() == actual && receipt.hp() > 0,
			"051 missing exact noncritical HP receipt for " + actual + ": " + receipt + " proven="
				+ (receipt == null || receipt.skill() == null ? null : receipt.skill().actualShot()) + " projected=" + damage(choice)
				+ " stockBefore=" + before + " stockAfter=" + (stock == null ? 0 : stock.getCount()) + " clear=" + weapon.paidAtClear
				+ " targetHp=" + targetHp + "->" + target.getCurrentHp() + " target=" + target.getNativeEvidenceTarget()
				+ " owner=" + managed.scope.evidence().snapshot().firstUnprovenReason() + " incident=" + managed.scope.firstNativeIncident());
		if (clears != null)
		{
			final var template = actor.getActiveWeaponItem();
			final int cost = clears == ShotType.SOULSHOTS ? template.getSoulShotCount() : template.getSpiritShotCount();
			check(before - weapon.paidAtClear == cost, "wrong stock debit at shot clear for " + clears);
		}
		if (changeAfterDispatch) { check(stock.getCount() == before, "late disable still charged stock"); }
		PhantomNativeCombatAdvisor047Checks.observe(receipt);
		System.out.printf("051 actual=%s rank=%d:%d hp=%.1f projected=%.3f%n", actual,
			skill.getId(), skill.getLevel(), receipt.hp(), damage(choice));
		final long finalizeBy = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
		while (actor.isCastingNow() && System.nanoTime() < finalizeBy) { Thread.sleep(5); }
		return receipt;
	}

	private static void reset(Player actor, Monster target)
	{
		actor.abortCast();
		actor.abortAttack();
		actor.getAI().setIntention(Intention.IDLE);
		actor.getAttackByList().clear();
		target.getAI().setIntention(Intention.IDLE);
		target.setTarget(null);
		target.clearAggroList();
		target.deleteMe();
	}

	private static void depart(Player actor)
	{
		actor.setOnlineStatus(false, false);
		if (actor.isSpawned()) { actor.decayMe(); }
	}

	private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
