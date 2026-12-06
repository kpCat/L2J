package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.functions.FuncMul;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** DB-free parity between the 055 projection and ordinary stock attacks and casts. */
public final class PhantomReserveShotsNative055Checks
{
	private static final int SWORD = 2499;
	private static final int BASIC_TARGET = 20207, MAGIC_TARGET = 20016;
	private static final int WIND_STRIKE = 1177;
	private static final int SS = 1463, SPS = 2510, BSS = 3948;
	private static final int COST = 3;

	private static final class ObservedWeapon extends Item
	{
		private final Item stock;
		private final ShotType type;
		private volatile long countAtClear = -1;

		ObservedWeapon(Item stock, ShotType type)
		{
			super(SWORD);
			this.stock = stock;
			this.type = type;
		}

		@Override public void updateDatabase(boolean force) { }

		@Override public void setChargedShot(ShotType shot, boolean charged)
		{
			final boolean clears = shot == type && !charged && isChargedShot(shot);
			super.setChargedShot(shot, charged);
			if (clears && !isChargedShot(shot)) { countAtClear = stock.getCount(); }
		}
	}

	public static void main(String[] args) throws Exception
	{
		check(args.length == 1, "expected the owned stock fixture root");
		final Path root = Path.of(args[0]).toRealPath();
		final Path game = Path.of(".").toRealPath();
		check(game.startsWith(root) && game.endsWith("dist/game") && Files.isRegularFile(root.resolve(".codex-owned.json")),
			"055 native parity requires an owned dist/game fixture");
		try
		{
			StockCombatTrainingCapture.start053Audit(game, root.resolve("geo"));
			final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(game));
			final var variant = PhantomCombatStockLoadout.describe((Weapon) ItemData.getInstance().getTemplate(SWORD), 1);
			StockCombatTrainingCapture.audit053(4, 22, variant, BASIC_TARGET, (player, target) ->
			{
				spawned(player, target, () -> basic(generator, player, target));
				return null;
			});
			for (var mode : List.of(DirectShot.SPS, DirectShot.BSS))
			{
				StockCombatTrainingCapture.audit053(10, 20, variant, MAGIC_TARGET, (player, target) ->
				{
					// Keep the source-admitted Stone Golem fight nonlethal even on a critical cast.
					target.addStatFunc(new FuncMul(Stat.MAX_HP, 0x30, target, 8, null));
					spawned(player, target, () -> magic(generator, player, target, mode));
					return null;
				});
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("055 native stock parity PASS");
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void basic(PhantomCombatScenarioGenerator generator, Player player, Monster target) throws Exception
	{
		final var stock = stock(player, SS, COST + 1);
		final var weapon = observeWeapon(player, stock, ShotType.SOULSHOTS);
		final var wrong = stock(player, 1835, COST + 1);
		player.addAutoSoulShot(wrong.getId());
		check(project(generator, player, target).refusal() == PhantomPaidCombatProjection.Refusal.SHOT_STOCK,
			"055 must refuse a wrong-grade auto item");
		player.removeAutoSoulShot(wrong.getId());
		player.addAutoSoulShot(SS);

		final var auto = projectChannel(generator, player, target, stock, DirectShot.SS, ShotType.SOULSHOTS);
		final var launched = auto.prepare(false);
		check(launched.count() == COST + 1 && !launched.charged() && launched.auto(), "auto-only SS must launch without prepayment");
		double firstDamage = 0;
		for (int attempt = 0; attempt < 5 && firstDamage == 0; attempt++)
		{
			if (attempt > 0)
			{
				// Restore the same isolated opening after a random native miss.
				player.setChargedShot(ShotType.SOULSHOTS, false);
				stock.setCount(COST + 1);
				weapon.countAtClear = -1;
			}
			PlayerNativeWork.run(player, List.of(target), "SIM055_NATIVE_BASIC", () ->
			{
				player.doAttack(target);
				assertState(player, stock, ShotType.SOULSHOTS, launched, "first SS launch");
			});
			waitFor(() -> stock.getCount() == 1 && player.isChargedShot(ShotType.SOULSHOTS), "first SS callback did not pay for its successor");
			waitFor(() -> !player.isAttackingNow(), "first SS attack did not settle");
			firstDamage = target.getMaxHp() - target.getCurrentHp();
			check(weapon.countAtClear == -1, "the first auto-only attack consumed a charge");
			assertState(player, stock, ShotType.SOULSHOTS, launched.afterBasic(firstDamage > 0), "post-impact SS recharge");
		}
		check(firstDamage > 0 && !target.isAlikeDead(), "no initially uncharged nonlethal stock hit landed");
		final var successor = launched.afterBasic(true);
		target.fullRestore();
		check(projectChannel(generator, player, target, stock, DirectShot.SS, ShotType.SOULSHOTS).equals(successor),
			"055 refused the already paid charge with a residual reserve");

		for (int attempt = 0; attempt < 5 && weapon.countAtClear < 0; attempt++)
		{
			PlayerNativeWork.run(player, List.of(target), "SIM055_NATIVE_PRECHARGED", () -> player.doAttack(target));
			// The stock miss aborts the attack animation before its recharge callback fires.
			Thread.sleep(player.calculateTimeBetweenAttacks() + 100L);
			if (weapon.countAtClear < 0)
			{
				check(target.getCurrentHp() == target.getMaxHp(), "a precharged hit did not clear SS");
				assertState(player, stock, ShotType.SOULSHOTS, successor.afterBasic(false), "precharged SS miss");
			}
		}
		final double paidDamage = target.getMaxHp() - target.getCurrentHp();
		check(paidDamage > 0 && !target.isAlikeDead() && weapon.countAtClear == 1,
			"a precharged SS hit must use the previously paid charge without another debit");
		assertState(player, stock, ShotType.SOULSHOTS, successor.afterBasic(true), "insufficient SS disables auto");
		System.out.printf("055 NATIVE SS firstHp=%.3f prechargedHp=%.3f count=%d->1->1 depletedAuto=false%n", firstDamage, paidDamage, COST + 1);
	}

	private static void magic(PhantomCombatScenarioGenerator generator, Player player, Monster target, DirectShot mode) throws Exception
	{
		final boolean blessed = mode == DirectShot.BSS;
		final var type = blessed ? ShotType.BLESSED_SPIRITSHOTS : ShotType.SPIRITSHOTS;
		final var stock = stock(player, blessed ? BSS : SPS, 2 * COST + 1);
		final var physical = stock(player, SS, COST + 1);
		final var weapon = observeWeapon(player, stock, type);
		player.addAutoSoulShot(stock.getId());
		player.addAutoSoulShot(SS);
		final var initialPhysical = projectChannel(generator, player, target, physical, DirectShot.SS, ShotType.SOULSHOTS);
		final var original = projectChannel(generator, player, target, stock, mode, type);
		final var launched = original.prepare(false);
		final var impact = launched.beforeSkillImpact();
		final var skill = player.getKnownSkill(WIND_STRIKE);
		check(skill != null && skill.getHitTime() > 0, "the stock fixture must use a timed Wind Strike");
		final int castMillis = player.calculateSkillCastTime(skill);
		PlayerNativeWork.run(player, List.of(target), "SIM055_NATIVE_TIMED_MAGIC", () ->
		{
			check(player.useMagic(skill, false, true), "stock Wind Strike refused the cast");
			check(player.getLastSkillCast() == skill && player.isCastingNow(), "stock Wind Strike did not start a timed cast");
			assertState(player, stock, type, launched, mode + " cast launch");
		});
		waitFor(() -> weapon.countAtClear >= 0 && !player.isCastingNow(), castMillis + 2_000L,
			"missing timed " + mode + " impact or finalizer after a projected " + castMillis + " ms native cast");
		final double damage = target.getMaxHp() - target.getCurrentHp();
		check(damage > 0 && !target.isAlikeDead() && impact.charged() && weapon.countAtClear == impact.count(),
			"native " + mode + " damage did not use hit-time payment");
		assertState(player, stock, type, impact.afterSkillImpact().finishSkill(true), mode + " timed finalizer prepayment");
		assertState(player, physical, ShotType.SOULSHOTS, initialPhysical, mode + " leaves the independent SS channel untouched");
		System.out.printf("055 NATIVE %s skill=%d:%d hp=%.3f count=%d->%d->%d nextCharged=true%n",
			mode, skill.getId(), skill.getLevel(), damage, original.count(), weapon.countAtClear, stock.getCount());
	}

	private static PhantomReserveShots055.Channel projectChannel(PhantomCombatScenarioGenerator generator, Player player, Monster target,
		Item stock, DirectShot mode, ShotType type)
	{
		final var before = new PhantomReserveShots055.Channel(stock.getCount(), COST,
			player.getAutoSoulShot().contains(stock.getId()), player.isChargedShot(type));
		final var capture = project(generator, player, target);
		if (capture.context() == null)
		{
			final var fixture = PhantomCombatScalarTraining.projectGraded(generator, player, target, System.nanoTime() + TimeUnit.SECONDS.toNanos(2), true);
			throw new AssertionError("055 auto-only projection refused " + mode + ": " + capture.refusal() + ", " + fixture.refusals());
		}
		check(!capture.context().reserve().prepares(), "055 fixture unexpectedly prepares shots");
		check(mode == DirectShot.SS || capture.context().magicActions().contains(WIND_STRIKE), "055 did not project the cast as a direct action");
		final var regime = capture.context().reserve();
		final var channel = mode == DirectShot.SS ? regime.physical() : regime.magic();
		check(channel.mode() == mode && channel.itemId() == stock.getId() && channel.item() == stock && channel.cost() == COST
			&& channel.keyCount() == before.count() && channel.state().equals(before),
			"055 exact finite " + mode + " channel must retain the stock identity, count, flags and cost");
		assertState(player, stock, type, before, mode + " read-only projection");
		return channel.state();
	}

	private static PhantomPaidCombatProjection.Capture project(PhantomCombatScenarioGenerator generator, Player player, Monster target)
	{
		return PhantomPaidCombatProjection.captureLive(generator, player, target, System.nanoTime() + TimeUnit.SECONDS.toNanos(2), true);
	}

	private static void assertState(Player player, Item stock, ShotType type, PhantomReserveShots055.Channel expected, String phase)
	{
		final long count = stock.getCount();
		final boolean auto = player.getAutoSoulShot().contains(stock.getId());
		final boolean charged = player.isChargedShot(type);
		check(expected.count() == count && expected.auto() == auto && expected.charged() == charged,
			phase + " stock count=" + count + " auto=" + auto + " charged=" + charged + " projected=" + expected);
	}

	private static Item stock(Player player, int id, int count)
	{
		final var shot = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		shot.setCount(count);
		check(player.getInventory().addItem(ItemProcessType.REWARD, shot, player, null) == shot, "fixture shot stack refused");
		return shot;
	}

	private static ObservedWeapon observeWeapon(Player player, Item stock, ShotType type)
	{
		final var weapon = new ObservedWeapon(stock, type);
		check(player.getInventory().addItem(ItemProcessType.REWARD, weapon, player, null) == weapon, "fixture sword refused");
		player.getInventory().equipItem(weapon);
		check(player.getActiveWeaponInstance() == weapon, "fixture sword was not equipped");
		return weapon;
	}

	@FunctionalInterface
	private interface NativeCheck { void run() throws Exception; }

	private static void spawned(Player player, Monster target, NativeCheck run) throws Exception
	{
		final var scope = (PhantomNativeWorkScope) player.getNativeWorkOwner();
		final var geo = GeoEngine.getInstance();
		final int x = player.getX(), y = player.getY(), z = geo.getHeight(x, y, player.getZ());
		check(geo.hasGeo(x, y), "missing owned stock geodata");
		player.setOnlineStatus(true, false);
		player.spawnMe(x, y, z);
		try
		{
			target.disableCoreAI(true);
			target.spawnMe(x + 8, y, z);
			player.setTarget(target);
			player.setCurrentHpMp(.9 * player.getMaxHp(), .9 * player.getMaxMp());
			player.getStatus().stopHpMpRegeneration();
			target.fullRestore();
			target.getStatus().stopHpMpRegeneration();
			run.run();
			check(scope.firstNativeIncident() == null, "055 native work incident: " + scope.firstNativeIncident());
		}
		finally
		{
			player.abortAttack();
			player.abortCast();
			player.getAI().setIntention(Intention.IDLE);
			player.setOnlineStatus(false, false);
			player.decayMe();
		}
	}

	private static void waitFor(BooleanSupplier condition, String failure) throws InterruptedException
	{
		waitFor(condition, 5_000L, failure);
	}

	private static void waitFor(BooleanSupplier condition, long timeoutMillis, String failure) throws InterruptedException
	{
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
		while (!condition.getAsBoolean() && System.nanoTime() < deadline) { Thread.sleep(10); }
		check(condition.getAsBoolean(), failure);
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
