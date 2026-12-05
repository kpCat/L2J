package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Profile;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Reserve;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

public final class CombatTraining053Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 1)
		{
			try { stock(Path.of(args[0]).toRealPath()); }
			finally { ThreadPool.shutdown(); }
		}
		final var stock = new Reserve(1835, 2, 4, false);
		final var last = stock.prepare().consume();
		check(last.count() == 2 && !last.charged(), "first paid charge");
		final var prepared = last.prepare();
		check(prepared.prepare().equals(prepared), "no duplicate debit on an already charged weapon");
		check(prepared.charged() && prepared.count() == 0, "last paid charge can still be consumed");
		check(!prepared.consume().prepare().charged(), "finite exhaustion falls back to NONE");
		check(!Mode.SS.magic() && Mode.SPS.magic() && Mode.BSS.magic(), "separate physical and magical charges");
		System.out.println("CombatTraining053Checks PASS");
	}

	private static void stock(Path root) throws Exception
	{
		final Path datapack = Path.of("").toRealPath();
		check(datapack.startsWith(root) && Files.isRegularFile(root.resolve(".codex-owned.json")), "053 native checks need isolated stock");
		StockCombatTrainingCapture.start053Audit(datapack, root.resolve("geo"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var plan = new CombatTraining053Plan(datapack, "focused-test", List.of());
		final var exact = plan.slots().stream().filter(slot -> slot.phase() == CombatTraining053Plan.Phase.BREADTH)
			.map(CombatTraining053Plan.Slot::actor).toList();
		check(plan.professions() == 103 && plan.levels() == exact.stream().distinct().count() && exact.size() == plan.levels(), "exact legal coverage");
		check(exact.stream().noneMatch(a -> catalog.band(a.classId(), a.level()) == PhantomCombatKnowledge.UNKNOWN), "no illegal profession levels");
		check(exact.stream().anyMatch(a -> a.level() == 1) && exact.stream().filter(a -> a.level() == 85).count() == plan.professions(), "both endpoints covered");
		final var low = plan.capture(new CombatTraining053Plan.Slot(CombatTraining053Plan.Phase.DEMAND, new CombatTraining053Plan.Actor(0, 6),
			List.of(new CombatTraining053Plan.Recipe(2369, 18342)), 1));
		check(low.fixture() != null && low.fixture().scalar().actor().level() == 6 && low.fixture().actions().size() > 1, "actual low-level direct fixture");
		final var high = exact.stream().filter(actor -> actor.level() == 80).findFirst().orElseThrow();
		final var highSlot = plan.slots().stream().filter(slot -> slot.phase() == CombatTraining053Plan.Phase.BREADTH && slot.actor().equals(high)).findFirst().orElseThrow();
		final var highCapture = plan.capture(highSlot);
		check(highCapture.fixture() != null && highCapture.fixture().scalar().basic().grade() >= 5, "actual high-level graded fixture");
		for (var fixture : List.of(low.fixture(), highCapture.fixture()))
		{
			final var moves = new TreeMap<>(fixture.actions()).values().stream().map(PhantomShotAwareCombatTraining.Action::move).toList();
			final var result = PhantomShotAwareCombatTraining.trial(fixture, new Profile(Mode.SS, Mode.NONE), moves,
				moves.getFirst(), fixture.scalar().hp(), fixture.scalar().mp(), 53);
			check(result.soulSpent() > 0 && result.soulSpent() <= fixture.stock().get(Mode.SS).count(), "real finite paid trial");
			System.out.printf("053 SIM class=%d level=%d grade=%d skillRanks=%s outcome=%s hp=%.1f mp=%.1f ms=%d SS=%d%n",
				fixture.scalar().actor().classId(), fixture.scalar().actor().level(), fixture.scalar().basic().grade(), fixture.scalar().skills(),
				result.result().outcome(), result.result().hp(), result.result().mp(), result.result().millis(), result.soulSpent());
		}
		final var variant = PhantomCombatStockLoadout.describe((Weapon) ItemData.getInstance().getTemplate(2499), 1);
		check(variant.grade().getLevel() == 1 && variant.mayModelAfterEquipCheck(), "D-grade native fixture");
		final var mixed = StockCombatTrainingCapture.capture053(generator, 10, 20, variant, 20016);
		final var mixedMoves = new TreeMap<>(mixed.actions()).values().stream().map(PhantomShotAwareCombatTraining.Action::move).toList();
		final var magic = mixed.actions().get(1177);
		check(magic != null && magic.damage().containsKey(Mode.SPS) && magic.damage().containsKey(Mode.BSS),
			"native skill flags admit both mutually exclusive spirit modes: stock=" + mixed.stock() + " gaps=" + mixed.gaps()
				+ " actionGaps=" + mixed.actionGaps() + " capture=" + mixed.scalar().refusals());
		final var combined = new Profile(Mode.SS, Mode.BSS);
		final var mixedTrial = PhantomShotAwareCombatTraining.trial(mixed, combined, mixedMoves, magic.move(),
			mixed.scalar().hp(), magic.move().mp(), 53);
		final var basicTrial = PhantomShotAwareCombatTraining.trial(mixed, combined, mixedMoves, mixedMoves.getFirst(),
			mixed.scalar().hp(), magic.move().mp(), 53);
		check(mixedTrial.spiritSpent() > 0 && mixedTrial.chargedLanded() > 0 && basicTrial.soulSpent() > 0 && basicTrial.chargedLanded() > 0,
			"distinct charges under a matched mixed profile");
		System.out.printf("053 SIM mixed class=10 level=20 rank=1177:%d SS=%d BSS=%d chargedHits=%d%n", magic.move().skill().rank(),
			basicTrial.soulSpent(), mixedTrial.spiritSpent(), basicTrial.chargedLanded() + mixedTrial.chargedLanded());
		checkMixedProjection(generator, variant);
		StockCombatTrainingCapture.audit053(4, 22, variant, 18320, (player, target) ->
		{
			final var fixture = PhantomShotAwareCombatTraining.capture(generator, player, target);
			final Reserve reserve = fixture.stock().get(Mode.SS);
			check(reserve != null && reserve.item() != 1835, "native grade-specific SS selected");
			final Item paid = item(player, reserve.item(), reserve.price());
			final Item wrong = item(player, 1835, 8);
			final var handler = ItemHandler.getInstance().getHandler(paid.getEtcItem());
			check(handler != null && handler.getClass().getName().equals("handlers.items.SoulShots"), "actual stock soulshot handler");
			check(!handler.onItemUse(player, wrong, false) && wrong.getCount() == 8, "native wrong-grade refusal");
			final int x = player.getX(), y = player.getY(), z = GeoEngine.getInstance().getHeight(x, y, player.getZ());
			check(GeoEngine.getInstance().hasGeo(x, y), "native 053 geodata");
			player.setOnlineStatus(true, false);
			player.spawnMe(x, y, z);
			target.disableCoreAI(true);
			target.spawnMe(x + fixture.scalar().basic().distance(), y, z);
			target.getStatus().stopHpMpRegeneration();
			try
			{
				paidProjection(generator, player, target, fixture, paid, wrong);
				final double none = hit(player, target);
				check(handler.onItemUse(player, paid, false) && player.isChargedShot(ShotType.SOULSHOTS) && paid.getCount() == 0, "native pays last charge");
				check(!handler.onItemUse(player, paid, false) && player.isChargedShot(ShotType.SOULSHOTS), "native refuses duplicate debit");
				final double charged = hit(player, target);
				check(!player.isChargedShot(ShotType.SOULSHOTS) && !handler.onItemUse(player, paid, false), "native hit consumes last charge and cannot recharge");
				final var damage = fixture.actions().get(0).damage();
				final double spread = player.calcStat(Stat.RANDOM_DAMAGE, 0, null, null) / 100;
				check(inSpread(none, target.getMaxHp(), damage.get(Mode.NONE), spread)
					&& inSpread(charged, target.getMaxHp(), damage.get(Mode.SS), spread), "native HP outside stock spread: NONE=" + none
						+ " SS=" + charged + " captured=" + damage + " spread=" + spread + " targetHeading=" + target.getHeading());
				System.out.printf("053 NATIVE basic class=4 level=22 item=2499 npc=18320 NONE_HP=%.1f SS_HP=%.1f debit=%d%n", none, charged, reserve.price());
			}
			finally
			{
				player.abortAttack();
				player.setOnlineStatus(false, false);
				player.decayMe();
			}
			return fixture;
		});
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void paidProjection(PhantomCombatScenarioGenerator generator, Player player, Monster target,
		PhantomShotAwareCombatTraining.Fixture fixture, Item paid, Item wrong) throws InterruptedException
	{
		final var scope = (PhantomNativeWorkScope) player.getNativeWorkOwner();
		final int cost = fixture.stock().get(Mode.SS).price();
		player.setTarget(target);
		player.setCurrentHpMp(0.9 * player.getMaxHp(), 0.9 * player.getMaxMp());
		player.getStatus().stopHpMpRegeneration();
		final var powerShot = player.getKnownSkill(56);
		final var powerStrike = player.getKnownSkill(3);
		check(powerShot != null && !powerShot.checkCondition(player, target, false, false)
			&& powerShot.blockedByStockEquipment(player), "bow-only contender must not count with an equipped sword");
		check(powerStrike != null && powerStrike.checkCondition(player, target, false, false)
			&& !powerStrike.blockedByStockEquipment(player), "legal sword contender must remain in the opening policy");
		final var none = project(generator, player, target);
		check(none.context() != null && none.context().channel(0).mode() == DirectShot.NONE,
			"inert inventory is uncharged NONE: " + none.refusal() + ", stock actions=" + fixture.actions().keySet());
		check(PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player).equals(none.context().key().mechanics()),
			"live-mechanical facts equal the exact 053 recapture");
		scope.requireOffensiveShots(true);
		try
		{
			paid.setCount(0);
			check(PhantomPaidCombatProjection.legacyUncharged(player, none.context().actions()), "a preparing owner without usable stock remains uncharged for 049");
			paid.setCount(cost);
			// A wrong-grade stack is inert in the native selector, but cannot authorize a paid 053 projection.
			check(project(generator, player, target).refusal() == PhantomPaidCombatProjection.Refusal.SHOT_STOCK, "wrong grade");
			wrong.setCount(0);
			check(project(generator, player, target).refusal() == PhantomPaidCombatProjection.Refusal.SHOT_RESERVE, "too few paid uses");
			paid.setCount(5L * cost);
			check(project(generator, player, target).refusal() == PhantomPaidCombatProjection.Refusal.SHOT_RESERVE, "unproved excess reserve");
			paid.setCount(4L * cost);
			final var exact = project(generator, player, target);
			check(!PhantomPaidCombatProjection.legacyUncharged(player, none.context().actions()), "preparable paid stock may only use the 053 route");
			check(exact.context() != null && exact.context().channel(0).mode() == DirectShot.SS
				&& exact.context().channel(0).item() == paid && exact.context().channel(0).cost() == cost && paid.getCount() == 4L * cost,
				"real inventory exact reserve with a read-only projection");
			player.addAutoSoulShot(paid.getId());
			try
			{
				check(project(generator, player, target).refusal() == PhantomPaidCombatProjection.Refusal.SHOT_AUTO, "different auto payment order");
			}
			finally { player.removeAutoSoulShot(paid.getId()); }
			player.setChargedShot(ShotType.SOULSHOTS, true);
			try
			{
				check(project(generator, player, target).refusal() == PhantomPaidCombatProjection.Refusal.SHOT_PRECHARGED, "future prep cannot claim existing charge");
			}
			finally { player.setChargedShot(ShotType.SOULSHOTS, false); }
			final double damage = hit(player, target);
			check(damage > 0 && !player.isChargedShot(ShotType.SOULSHOTS) && paid.getCount() == 3L * cost,
				"native basic through owner preparation consumes the projected finite reserve once");
			System.out.printf("054 NATIVE projection class=%d level=%d item=%d npc=%d mode=SS HP=%.1f count=%d->%d cost=%d%n",
				player.getActiveClass(), player.getLevel(), player.getActiveWeaponItem().getId(), target.getId(), damage, 4 * cost, paid.getCount(), cost);
		}
		finally
		{
			scope.requireOffensiveShots(false);
			paid.setCount(cost);
			wrong.setCount(8);
		}
	}

	private static void checkMixedProjection(PhantomCombatScenarioGenerator generator, PhantomCombatStockLoadout.Variant variant) throws Exception
	{
		StockCombatTrainingCapture.audit053(10, 20, variant, 20016, (player, target) ->
		{
			final var fixture = PhantomShotAwareCombatTraining.capture(generator, player, target);
			final var scope = (PhantomNativeWorkScope) player.getNativeWorkOwner();
			final var ss = fixture.stock().get(Mode.SS);
			final var physical = item(player, ss.item(), ss.count());
			final int x = player.getX(), y = player.getY(), z = GeoEngine.getInstance().getHeight(x, y, player.getZ());
			player.setOnlineStatus(true, false);
			player.spawnMe(x, y, z);
			target.disableCoreAI(true);
			target.spawnMe(x + fixture.scalar().basic().distance(), y, z);
			target.getStatus().stopHpMpRegeneration();
			player.setTarget(target);
			player.setCurrentHpMp(.9 * player.getMaxHp(), .9 * player.getMaxMp());
			player.getStatus().stopHpMpRegeneration();
			scope.requireOffensiveShots(true);
			try
			{
				for (Mode mode : List.of(Mode.SPS, Mode.BSS))
				{
					final var expected = fixture.stock().get(mode);
					final var magic = item(player, expected.item(), expected.count());
					final var exact = project(generator, player, target);
					final var direct = DirectShot.valueOf(mode.name());
					check(exact.context() != null && exact.context().channel(0).item() == physical
						&& exact.context().channel(0).mode() == DirectShot.SS && exact.context().channel(1177).item() == magic
						&& exact.context().channel(1177).mode() == direct && magic.getCount() == expected.count(),
						"mixed source profile projects both exact stock channels " + mode + ": " + exact.refusal());
					final ShotType charge = mode == Mode.SPS ? ShotType.SPIRITSHOTS : ShotType.BLESSED_SPIRITSHOTS;
					PlayerNativeWork.run(player, List.of(target), "SIM054_NATIVE_MIXED_PREPARATION", () ->
						check(PlayerNativeWork.prepareOffensiveShot(player, true), "owner prepared actual magic charge"));
					check(player.isChargedShot(charge) && magic.getCount() == expected.count() - expected.price()
						&& physical.getCount() == ss.count(), "native prep spends only the selected magic reserve " + mode);
					player.setChargedShot(charge, false);
					magic.setCount(0);
				}
			}
			finally
			{
				scope.requireOffensiveShots(false);
				player.setOnlineStatus(false, false);
				player.decayMe();
			}
			System.out.println("054 NATIVE mixed projection SS/SPS and SS/BSS selected at exact four-use reserve with native per-channel debit");
			return null;
		});
	}

	private static PhantomPaidCombatProjection.Capture project(PhantomCombatScenarioGenerator generator, Player player, Monster target)
	{
		return PhantomPaidCombatProjection.captureLive(generator, player, target, System.nanoTime() + 1_000_000_000L);
	}

	private static Item item(Player player, int id, int count)
	{
		final var item = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		check(player.getInventory().addItem(ItemProcessType.REWARD, item, player, null) == item, "stock shot inventory");
		return item;
	}

	private static double hit(Player player, Monster target) throws InterruptedException
	{
		target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
		player.setTarget(target);
		for (int attempt = 0; attempt < 5; attempt++)
		{
			final boolean charged = player.isChargedShot(ShotType.SOULSHOTS) || player.getNativeWorkOwner().requiresOffensiveShots();
			PlayerNativeWork.run(player, List.of(target), "SIM053_NATIVE_BASIC_CHECK", () -> player.doAttack(target));
			final long deadline = System.nanoTime() + 2_000_000_000L;
			while (target.getCurrentHp() == target.getMaxHp() && System.nanoTime() < deadline) { Thread.sleep(15); }
			Thread.sleep(Math.min(1800, player.calculateTimeBetweenAttacks() + 100));
			if (target.getCurrentHp() < target.getMaxHp()) { return target.getMaxHp() - target.getCurrentHp(); }
			check(charged == player.isChargedShot(ShotType.SOULSHOTS), "miss preserves native soulshot");
		}
		throw new AssertionError("native ordinary attack did not land");
	}

	private static boolean inSpread(double actual, double maximum, PhantomShotAwareCombatTraining.Damage damage, double spread)
	{
		final int rolls = PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE ? 2 : 1;
		return java.util.stream.IntStream.of(damage.normal(), damage.critical()).anyMatch(expected ->
			actual >= Math.min(maximum, expected * Math.pow(1 - spread, rolls)) - 2
				&& actual <= Math.min(maximum, expected * Math.pow(1 + spread, rolls)) + 2);
	}

	private static void check(boolean condition, String name)
	{
		if (!condition) { throw new AssertionError(name); }
	}
}
