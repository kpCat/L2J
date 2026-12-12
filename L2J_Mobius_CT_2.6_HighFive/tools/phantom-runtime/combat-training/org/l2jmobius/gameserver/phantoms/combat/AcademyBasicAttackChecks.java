package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Tests the native RNG/calculation on unpublished stock actors. It does not submit attack jobs or write receipts. */
public final class AcademyBasicAttackChecks
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final boolean pvpOnly = args.length == 4 && args[3].equals("--pvp");
		final boolean poolsOnly = args.length == 4 && args[3].equals("--pools");
		if ((!pvpOnly && !poolsOnly && args.length != 3) || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyBasicAttackChecks <owned run> <engine SHA> <stock SHA> [--pvp|--pools]"); }
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		if (!stock.startsWith(root) || stock.equals(root) || !AcademyKnowledge.enginePin().equals(args[1])
			|| !AcademyKnowledge.stockPin(stock, true).equals(args[2])) { throw new IOException("ACADEMY_BASIC_STOCK_PIN"); }
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var sword = PhantomCombatStockLoadout.describe((Weapon) ItemData.getInstance().getTemplate(1), 0);
		if (poolsOnly)
		{
			poolParity(sword);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (pvpOnly)
		{
			final int branches = shieldedPvp(sword);
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.printf("ACADEMY_072_BASIC_PVP_PARITY fixtures=1 nativeDamageCalls=%d shieldBranches=%d%n", branches * 128, branches);
			return;
		}
		final var bow = PhantomCombatStockLoadout.variants(0).stream()
			.filter(variant -> variant.family() == WeaponType.BOW && variant.modeled()).findFirst().orElseThrow();
		final int arrow = java.util.Arrays.stream(ItemData.getInstance().getAllItems()).filter(java.util.Objects::nonNull)
			.filter(item -> item.getItemType() == EtcItemType.ARROW && item.getCrystalTypePlus() == bow.weapon().getCrystalTypePlus())
			.mapToInt(item -> item.getId()).min().orElseThrow();

		final double uncharged = weapon(sword, 4, 20, 8, 0, false, false);
		final double charged = weapon(sword, 4, 20, 8, 0, true, false);
		final double novice = weapon(sword, 0, 8, 8, 0, false, true);
		final double bowNear = weapon(bow, 4, 20, 120, arrow, false, false);
		final double bowFar = weapon(bow, 4, 20, 420, arrow, false, false);
		require(charged > uncharged && novice != uncharged
			&& (!PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE || bowNear < bowFar), "charges, stock level and bow distance");
		final int pvp = shieldedPvp(sword);
		require(AcademyBasicAttackModel.route(WeaponType.POLE) == AcademyBasicAttackModel.Route.NATIVE_ONLY, "multi-target scope");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf("ACADEMY_072_BASIC_PARITY fixtures=6 nativeDamageCalls=%d pvpShieldBranches=%d stockInputs=true privatePublication=false%n",
			1280 + pvp * 128, pvp);
	}

	private static void poolParity(PhantomCombatStockLoadout.Variant sword) throws Exception
	{
		StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0, (defender, monster) ->
			StockCombatTrainingCapture.auditBook058(4, 20, attacker ->
			{
				require(defender.getMaxCp() >= 25 && defender.getMaxHp() > 25, "stock pools");
				poolWrite(defender, attacker, 2.5, true);
				poolWrite(defender, attacker, 9.75, true);
				poolWrite(defender, attacker, 14, true);
				poolWrite(defender, monster, 4.5, false);
				poolWrite(monster, defender, 3.75, false);
				defender.setCurrentCp(9.75);
				final double health = defender.getCurrentHp();
				final var bypass = AcademyMechanisticModel.damagePools(health, 9.75, 4.25, false).orElseThrow();
				defender.getStatus().reduceHp(4.25, attacker, true, false, false, true);
				require(defender.getCurrentHp() == bypass.remainingHp() && defender.getCurrentCp() == bypass.remainingCp(), "explicit CP bypass");
				defender.setInvul(true);
				final double protectedHealth = defender.getCurrentHp();
				defender.reduceCurrentHp(4.25, attacker, null);
				require(defender.getCurrentHp() == protectedHealth && defender.getCurrentCp() == 9.75, "admission counterexample");
				return null;
			}));
		final var lethal = AcademyMechanisticModel.damagePools(10.25, 2.75, 50, true).orElseThrow();
		require(lethal.remainingHp() == 0 && lethal.remainingCp() == 0, "pool saturation");
		require(AcademyMechanisticModel.damagePools(0, 5, 1, true).isEmpty()
			&& AcademyMechanisticModel.damagePools(10, 5, Double.NaN, true).isEmpty(), "outside domain");

		double checksum = 0;
		final int evaluations = 100_000;
		final long start = System.nanoTime();
		for (int n = 0; n < evaluations; n++)
		{
			final var result = AcademyMechanisticModel.damagePools(321, 107, n % 443, (n & 1) == 0).orElseThrow();
			checksum += result.remainingHp() + result.remainingCp();
		}
		System.out.printf(java.util.Locale.ROOT, "ACADEMY_072_POOL_PARITY writes=6 refused=1 evaluations=%d modelWallNs=%d checksum=%.1f%n",
			evaluations, System.nanoTime() - start, checksum);
	}

	private static void poolWrite(Creature target, Creature attacker, double damage, boolean cpEligible)
	{
		if (target instanceof Player player) { player.setCurrentCp(9.75); }
		final double beforeHp = target.getCurrentHp(), beforeCp = target.getCurrentCp();
		final var expected = AcademyMechanisticModel.damagePools(beforeHp, beforeCp, damage, cpEligible).orElseThrow();
		require(target.getCurrentHp() == beforeHp && target.getCurrentCp() == beforeCp, "forecast did not mutate target");
		target.reduceCurrentHp(damage, attacker, null);
		require(target.getCurrentHp() == expected.remainingHp() && target.getCurrentCp() == expected.remainingCp(), "native HP/CP write");
	}

	private static int shieldedPvp(PhantomCombatStockLoadout.Variant sword) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit058(4, 20, sword,
			20048, 8, 0, 0, 19, (defender, unused) -> StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0,
				(actor, ignored) ->
				{
					defender.setXYZ(actor.getX() + 8, actor.getY(), actor.getZ());
					defender.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(defender, actor));
					actor.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(actor, defender));
					require(Formulas.trainingShieldRate(actor, defender) > 0, "the actual shield must be in reach");
					final var forecast = AcademyBasicAttackModel.launch(actor, defender, false, false);
					if (PlayerConfig.ALT_GAME_SHIELD_BLOCKS)
					{
						require(forecast.isEmpty(), "unsupported flat shield subtraction");
						return 0;
					}
					final var value = forecast.orElseThrow();
					require(value.hitBranches().stream().anyMatch(b -> b.shield() == Formulas.SHIELD_DEFENSE_SUCCEED), "native shield branch");
					checkBranches(actor, defender, false, value);
					System.out.printf("ACADEMY_BASIC_PVP shield=19 hit=%.3f crit=%.3f expected=%.3f..%.3f branches=%d%n", value.hitChance(),
						value.criticalChance(), value.expectedRawDamage().lower(), value.expectedRawDamage().upper(), value.hitBranches().size());
					return value.hitBranches().size();
				})));
	}

	private static double weapon(PhantomCombatStockLoadout.Variant variant, int profession, int level, int distance, int arrow,
		boolean charged, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () -> StockCombatTrainingCapture.audit057(profession, level, variant,
			20048, distance, arrow, arrow > 0 ? 16 : 0, (actor, target) -> check(actor, target, charged, night)));
	}

	private static double check(Player actor, Creature target, boolean charged, boolean night)
	{
		final double health = target.getCurrentHp(), mana = actor.getCurrentMp();
		final long start = System.nanoTime();
		final var forecast = AcademyBasicAttackModel.launch(actor, target, charged, night).orElseThrow();
		final long modelNanos = System.nanoTime() - start;
		require(forecast.route() != AcademyBasicAttackModel.Route.NATIVE_ONLY && forecast.resources().affordableOnEveryRoll(), "stock resource eligibility");
		require(forecast.hitChance() == (Formulas.physicalHitChance(actor, target, night) + 1) / 1000d, "native hit threshold");
		require(Math.abs(forecast.hitBranches().stream().mapToDouble(AcademyBasicAttackModel.Branch::probability).sum() - 1) < 1e-12,
			"normalized hit branch probabilities");
		final long sampleStart = System.nanoTime();
		require(forecast.hitBranches().size() == 2, "unshielded stock normal and critical");
		final var observed = checkBranches(actor, target, charged, forecast);
		require(target.getCurrentHp() == health && actor.getCurrentMp() == mana, "calculation mutated resource pools");
		final var expected = forecast.expectedRawDamage();
		System.out.printf("ACADEMY_BASIC_COMPARE item=%d level=%d charged=%s night=%s observed=%d..%d expectation=%.3f..%.3f "
			+ "modelNs=%d nativeFormulaNs=%d attackMs=%d reuseMs=%d ammo=%d%n", actor.getActiveWeaponItem().getId(), actor.getLevel(),
			charged, night, (int) observed.lower(), (int) observed.upper(), expected.lower(), expected.upper(), modelNanos, System.nanoTime() - sampleStart,
			forecast.attackMillis(), forecast.reuseMillis(), forecast.resources().ammo());
		return (expected.lower() + expected.upper()) / 2;
	}

	private static AcademyBasicAttackModel.Range checkBranches(Player actor, Creature target, boolean charged, AcademyBasicAttackModel.Forecast forecast)
	{
		final var family = actor.getAttackType();
		final double distance = actor.calculateDistance3D(target);
		int minimum = Integer.MAX_VALUE, maximum = 0;
		for (var branch : forecast.hitBranches())
		{
			for (int n = 0; n < 128; n++)
			{
				final double damage = Formulas.calcPhysDam(actor, target, null, branch.shield(), branch.critical(), charged);
				final int amount = PhantomDirectCombat057.damageAfterDistance(family, PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE, damage, distance);
				require(amount >= branch.minimum() && amount <= branch.maximum(), "native amount outside supported envelope: " + amount + " " + branch);
				minimum = Math.min(minimum, amount);
				maximum = Math.max(maximum, amount);
			}
		}
		return new AcademyBasicAttackModel.Range(minimum, maximum);
	}

	private static void require(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private AcademyBasicAttackChecks() { }
}
