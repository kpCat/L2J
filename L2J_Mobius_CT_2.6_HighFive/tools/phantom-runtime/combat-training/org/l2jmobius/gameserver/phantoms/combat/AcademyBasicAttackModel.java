package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Distribution for the stock launch calculation, before HitTask applies the hit to either resource pool. */
final class AcademyBasicAttackModel
{
	static final String SCHEMA = "ACADEMY_BASIC_ATTACK/4";
	static final String FIXED_SWING_SCHEMA = "ACADEMY_BASIC_FIXED_SWING/2";
	static final String PRIMARY_SCHEMA = "ACADEMY_BASIC_PRIMARY_ATTACK/1";
	private static final int BINS = 8;

	enum Route { SINGLE, DUAL, RANGED, NATIVE_ONLY, POLE_PRIMARY }
	enum Scope { LAUNCH_MODEL, UNSUPPORTED_WEAPON, SPECIAL_SETUP, UNKNOWN_FIXTURE, INDEPENDENT_BLIND }
	record Work(Scope scope, Route route, WeaponType family, String encounter, String equipment) { }
	record Cost(int ammo, int ordinaryMp, int discountedMp, double discountChance, boolean affordableOnEveryRoll) { }
	record Range(double lower, double upper) { }
	record DamageLaw(NavigableMap<Integer, Integer> mass, int rolls)
	{
		DamageLaw { mass = Collections.unmodifiableNavigableMap(new TreeMap<>(mass)); }
	}
	record Branch(byte shield, boolean critical, double probability, int minimum, int maximum, Range expected, DamageLaw law)
	{
		Branch(byte shield, boolean critical, double probability, int minimum, int maximum, Range expected)
		{ this(shield, critical, probability, minimum, maximum, expected, null); }
	}
	record Forecast(Route route, double hitChance, double criticalChance, int attackMillis, int reuseMillis, Cost resources,
		List<Branch> hitBranches, Range expectedRawDamage)
	{
		Forecast { hitBranches = List.copyOf(hitBranches); }
	}
	record FirstImpact(Range expectedRemainingHp, Range expectedRemainingCp, Range hpDepletionProbability) { }
	record FixedSwing(Range expectedRemainingHp, Range expectedRemainingCp, Range hpLossProbability, Range cpLossProbability,
		Range hpDepletionProbability, Range contactProbability, double missProbability) { }
	/** Impact-time pools with direct damage admission, ordinary depletion and no intervening writes or effects. */
	record FixedPools(double hp, double cp, boolean cpEligible) { }
	record PositiveHitBranches(boolean normal, boolean critical)
	{
		boolean any() { return normal || critical; }
	}
	enum OpeningComponent
	{
		HIT("TRIAL:HIT"), CRITICAL("TRIAL:CRIT_GIVEN_HIT"), HP_LOSS("HIT:HP_LOSS"), CP_LOSS("HIT:CP_LOSS"),
		CONTACT("HIT:CONTACT"), MISS("HIT:MISS"), SHIELD("HIT:SHIELD"), SOULSHOT("HIT:SOULSHOT");

		final String atom;
		OpeningComponent(String operation) { atom = "-1:INTRINSIC:BasicAttack:" + operation + ":TARGET"; }
	}
	private record Part(double probability, boolean miss, int minimum, int maximum) { }
	private static final Part NO_SECOND_PART = new Part(1, true, 0, 0);

	static Route route(WeaponType family)
	{
		if (family == null) { return Route.NATIVE_ONLY; }
		return switch (family)
		{
			case NONE, SWORD, BLUNT, DAGGER, RAPIER, ANCIENTSWORD -> Route.SINGLE;
			case DUAL, DUALFIST, DUALDAGGER, FIST -> Route.DUAL;
			case BOW, CROSSBOW -> Route.RANGED;
			default -> Route.NATIVE_ONLY;
		};
	}

	/** Primary launch order conditional on entering Creature.doAttack with these actual inputs. */
	static Route launchShape(WeaponType family, boolean player)
	{
		if (family == WeaponType.POLE) { return Route.POLE_PRIMARY; }
		if (family == WeaponType.ETC || family == WeaponType.FIST && !player) { return Route.SINGLE; }
		return route(family);
	}

	static boolean directDriver(Objective objective)
	{
		return objective.component() && objective.first() == 0 && objective.second() == 0
			&& objective.itemId() == 0 && objective.linkedSource().isEmpty();
	}

	static Work plan(Objective objective, AcademyCampaign.Recipe recipe)
	{
		if (!objective.blindFixturePin().isEmpty()) { return open(Scope.INDEPENDENT_BLIND, "-"); }
		if (recipe == null || recipe.setup() == null) { return open(Scope.UNKNOWN_FIXTURE, "-"); }
		final var setup = recipe.setup();
		if (setup.npcCast() != null || setup.reagentCast() != null || setup.trapCast() != null || setup.cubicMode() != null
			|| setup.supportGrant() != null || setup.petMeal() != null || setup.petCall() != null || setup.revival() != null
			|| setup.pairedRaid() || setup.pairedRaidRecovery() || setup.fieldPull() != null || setup.groundHerb() != 0
			|| setup.maguenPlasma() != null || setup.groundMount() || !List.of("ordinary", "red", "blue", "raid:stock").contains(setup.encounter()))
		{ return open(Scope.SPECIAL_SETUP, setup.encounter()); }
		return openingEquipment(objective, recipe);
	}

	/** The same weapon declaration can be resolved after a separately admitted preparation. */
	static Work openingEquipment(Objective objective, AcademyCampaign.Recipe recipe)
	{
		final var setup = recipe.setup();
		final var gear = setup.left().getFirst().gear();
		final WeaponType family;
		if (gear == null) { family = objective.weaponFamily(); }
		else
		{
			final var weapons = gear.pieces().stream().map(piece -> ItemData.getInstance().getTemplate(piece.id()))
				.filter(Weapon.class::isInstance).map(Weapon.class::cast).toList();
			if (weapons.isEmpty() && objective.weaponFamily() == WeaponType.NONE)
			{
				final var template = PlayerTemplateData.getInstance().getTemplate(recipe.leftClasses()[0]);
				final var type = template == null ? null : template.getBaseAttackType();
				final var path = unarmedRoute(type);
				return new Work(path == Route.NATIVE_ONLY ? Scope.UNSUPPORTED_WEAPON : Scope.LAUNCH_MODEL,
					path, type, setup.encounter(), "EXACT_UNARMED");
			}
			family = weapons.size() == 1 ? weapons.getFirst().getItemType() : null;
		}
		final Route route = route(family);
		final Scope scope = route == Route.NATIVE_ONLY ? Scope.UNSUPPORTED_WEAPON : Scope.LAUNCH_MODEL;
		return new Work(scope, route, family, setup.encounter(), gear == null ? "STOCK_PRESET" : "EXACT_GEAR");
	}

	private static Work open(Scope scope, String encounter)
	{
		return new Work(scope, Route.NATIVE_ONLY, null, encounter, "-");
	}

	private static Route unarmedRoute(WeaponType family)
	{
		return family == WeaponType.FIST || family == WeaponType.NONE ? route(family) : Route.NATIVE_ONLY;
	}

	/** Uses a state observed at launch, including the active charge and position supplied by the caller. */
	static Optional<Forecast> launch(Player actor, Creature target, boolean soulshot, boolean night)
	{
		try { return launch(actor, target, soulshot, night, true); }
		catch (NoSuchMethodError historicalEngine) { return launch(actor, target, soulshot, night, false); }
	}

	static Optional<Forecast> launch(Player actor, Creature target, boolean soulshot, boolean night, boolean complete)
	{
		final Weapon weapon = actor.getActiveWeaponItem();
		final WeaponType family = actor.getAttackType();
		final Route route = weapon == null ? unarmedRoute(family) : route(family);
		return launch(actor, target, soulshot, night, complete, weapon, family, route);
	}

	/** POLE starts with the full-strength simple hit. Additional targets retain their native obligation. */
	static Optional<Forecast> primaryLaunch(Player actor, Creature target, boolean soulshot, boolean night)
	{
		final Weapon weapon = actor.getActiveWeaponItem();
		if (weapon == null) { return Optional.empty(); }
		final WeaponType family = actor.getAttackType();
		final Route path = family == WeaponType.POLE || family == WeaponType.ETC ? launchShape(family, true) : Route.NATIVE_ONLY;
		return launch(actor, target, soulshot, night, true, weapon, family, path);
	}

	private static Optional<Forecast> launch(Player actor, Creature target, boolean soulshot, boolean night, boolean complete,
		Weapon weapon, WeaponType family, Route route)
	{
		if (actor == target || actor.isTransformed() || weapon != null && weapon.getItemType() != family || route == Route.NATIVE_ONLY
			|| !(target instanceof Player || target instanceof Monster) || target.isAlikeDead()) { return Optional.empty(); }
		final int attackMillis = actor.calculateTimeBetweenAttacks();
		final int reuse = route == Route.RANGED ? PhantomDirectCombat057.attackReuse(actor, weapon, attackMillis) : attackMillis;
		final int spread = actor.getRandomDamageSpread();
		final int draws = PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE ? 2 : 1;
		final double hit = (Formulas.physicalHitChance(actor, target, night) + 1) / 1000d;
		final double crit = Formulas.physicalCriticalRate(actor, target);
		final double shield = Formulas.trainingShieldRate(actor, target);
		final double distance = actor.calculateDistance3D(target);
		if (attackMillis <= 0 || spread < 0 || spread >= 100 || !Double.isFinite(crit) || !Double.isFinite(shield)
			|| !Double.isFinite(distance) || shield > 0 && PlayerConfig.ALT_GAME_SHIELD_BLOCKS) { return Optional.empty(); }
		final double criticalChance = criticalRolls(crit) / 1000d;
		// The perfect block uses (100 - setting) < roll; the other shield roll is strictly below the rate.
		final double perfect = shield > 0 ? below(PlayerConfig.ALT_PERFECT_SHLD_BLOCK - 1, 100) : 0;
		final double blocked = (1 - perfect) * below(shield, 100);
		final double exposed = 1 - perfect - blocked;
		final double attack = actor.getPAtk(target), defence = target.getPDef(actor);
		if (!Double.isFinite(attack) || !Double.isFinite(defence) || attack < 0 || defence <= 0) { return Optional.empty(); }
		final boolean bowDistance = PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE;
		final var branches = new ArrayList<Branch>(6);
		for (boolean critical : List.of(false, true))
		{
			final double chance = critical ? criticalChance : 1 - criticalChance;
			if (chance == 0) { continue; }
			if (complete)
			{
				if (exposed > 0 && !exactBranch(branches, actor, target, soulshot, critical, exposed * chance,
					Formulas.SHIELD_DEFENSE_FAILED, route, family, distance, bowDistance, spread, draws, attack, defence))
				{ return Optional.empty(); }
				if (blocked > 0 && !exactBranch(branches, actor, target, soulshot, critical, blocked * chance,
					Formulas.SHIELD_DEFENSE_SUCCEED, route, family, distance, bowDistance, spread, draws, attack, defence))
				{ return Optional.empty(); }
				if (perfect > 0)
				{
					final int amount = launchAmount(1, route, family, distance, bowDistance);
					final var mass = new TreeMap<Integer, Integer>();
					mass.put(amount, 1);
					branches.add(exactBranch(Formulas.SHIELD_DEFENSE_PERFECT_BLOCK, critical, perfect * chance, mass, 1));
				}
				continue;
			}
			final double neutral = Formulas.calcTrainingPhysicalDamage(actor, target, null, critical, soulshot);
			final DirectDamage raw = Formulas.captureTrainingPhysicalImpact(actor, target, null,
				Formulas.SHIELD_DEFENSE_FAILED, critical, soulshot, attack, defence);
			if (!supported(raw)) { return Optional.empty(); }
			final double represented = raw.damage(1, 1);
			if (!Double.isFinite(neutral) || neutral < 0 || !Double.isFinite(represented) || represented < 0
				|| represented == 0 && neutral != 0) { return Optional.empty(); }
			// DirectDamage omits some fixed post-spread PvE/PvP multipliers. Recover their product
			// from the full native neutral calculation. Neither the base damage nor their values are copied here.
			final double suffix = represented > 0 ? neutral / represented : 1;
			if (!Double.isFinite(suffix) || suffix < 0 || neutral == 0 && represented > 0) { return Optional.empty(); }
			if (exposed > 0)
			{
				branches.add(branch(raw, suffix, exposed * chance, Formulas.SHIELD_DEFENSE_FAILED, critical,
					route, family, distance, bowDistance, spread, draws));
			}
			if (blocked > 0)
			{
				final DirectDamage guarded = Formulas.captureTrainingPhysicalImpact(actor, target, null,
					Formulas.SHIELD_DEFENSE_SUCCEED, critical, soulshot, attack, defence);
				if (!supported(guarded)) { return Optional.empty(); }
				branches.add(branch(guarded, suffix, blocked * chance, Formulas.SHIELD_DEFENSE_SUCCEED, critical,
					route, family, distance, bowDistance, spread, draws));
			}
			if (perfect > 0)
			{
				final int damage = launchAmount(1, route, family, distance, bowDistance);
				branches.add(new Branch(Formulas.SHIELD_DEFENSE_PERFECT_BLOCK, critical, perfect * chance, damage, damage, new Range(damage, damage)));
			}
		}
		final int swings = route == Route.DUAL ? 2 : 1;
		final double low = branches.stream().mapToDouble(b -> b.probability() * b.expected().lower()).sum() * hit * swings;
		final double high = branches.stream().mapToDouble(b -> b.probability() * b.expected().upper()).sum() * hit * swings;
		final double largest = branches.stream().mapToDouble(Branch::maximum).max().orElse(0);
		if (!Double.isFinite(low) || !Double.isFinite(high) || largest >= Integer.MAX_VALUE || low > high)
		{ return Optional.empty(); }
		final Cost resources = resources(actor, weapon, route);
		return Optional.of(new Forecast(route, hit, criticalChance, attackMillis, reuse, resources, branches, new Range(low, high)));
	}

	/** Forecast only the first resolved part of an admitted launch, with fixed pools and no impact-time redirects. */
	static Optional<FirstImpact> firstImpact(Forecast forecast, double hp, double cp, boolean cpEligible)
	{
		if (!Double.isFinite(hp) || !Double.isFinite(cp) || hp <= 0 || cp < 0) { return Optional.empty(); }
		final double miss = 1 - forecast.hitChance();
		double hpLower = miss * hp, hpUpper = hpLower, cpLower = miss * cp, cpUpper = cpLower;
		double defeatLower = 0, defeatUpper = 0;
		for (Branch branch : forecast.hitBranches())
		{
			final double weight = forecast.hitChance() * branch.probability();
			final var lowDamage = AcademyMechanisticModel.damagePools(hp, cp, branch.minimum(), cpEligible).orElseThrow();
			final var highDamage = AcademyMechanisticModel.damagePools(hp, cp, branch.maximum(), cpEligible).orElseThrow();
			// Native pool writes are monotone over the raw interval. Applying the mean damage
			// to a pool would lose the clipping boundary and could reverse a risk comparison.
			hpLower += weight * highDamage.remainingHp();
			hpUpper += weight * lowDamage.remainingHp();
			cpLower += weight * highDamage.remainingCp();
			cpUpper += weight * lowDamage.remainingCp();
			if (lowDamage.remainingHp() == 0) { defeatLower += weight; }
			if (highDamage.remainingHp() == 0) { defeatUpper += weight; }
		}
		return Optional.of(new FirstImpact(new Range(Math.min(hp, hpLower), Math.min(hp, hpUpper)),
			new Range(Math.min(cp, cpLower), Math.min(cp, cpUpper)),
			new Range(Math.min(1, defeatLower), Math.min(1, defeatUpper))));
	}

	/** Component reachability of the stock melee settlement against an ordinary, unredirected and surviving NPC. */
	static Set<OpeningComponent> openingComponents(Forecast forecast, double targetHp, long availableMillis)
	{
		return openingComponents(forecast, new FixedPools(targetHp, 0, false), availableMillis);
	}

	/** Reachable components on a fixed, unredirected primary target which survives the full opening. */
	static Set<OpeningComponent> openingComponents(Forecast forecast, FixedPools pools, long availableMillis)
	{
		return openingComponents(forecast, pools, availableMillis, false, false);
	}

	static Set<OpeningComponent> openingComponents(Forecast forecast, FixedPools pools, long availableMillis, boolean settlementSignals,
		boolean shot)
	{
		final var route = forecast.route();
		if (route != Route.SINGLE && route != Route.DUAL || !Double.isFinite(pools.hp()) || pools.hp() <= 0
			|| !Double.isFinite(pools.cp()) || pools.cp() < 0
			|| forecast.attackMillis() >= availableMillis || forecast.resources().ammo() != 0
			|| forecast.resources().ordinaryMp() != 0 || forecast.resources().discountedMp() != 0
			|| !forecast.resources().affordableOnEveryRoll()) { return Set.of(); }
		final var result = EnumSet.of(OpeningComponent.HIT);
		if (settlementSignals && shot) { result.add(OpeningComponent.SOULSHOT); }
		if (forecast.hitChance() < 1) { result.add(OpeningComponent.MISS); }
		if (forecast.hitChance() > 0)
		{
			if (forecast.hitBranches().isEmpty()) { return Set.of(); }
			result.add(OpeningComponent.CRITICAL);
			for (Branch branch : forecast.hitBranches())
			{
				if (branch.probability() <= 0) { continue; }
				if (branch.law() == null) { return Set.of(); }
				final var impact = applyParts(pools, branch.maximum(), route == Route.DUAL ? branch.maximum() : 0);
				if (impact.remainingHp() == 0) { return Set.of(); }
				if (settlementSignals && branch.shield() > 0) { result.add(OpeningComponent.SHIELD); }
				if (branch.minimum() == 0) { result.add(OpeningComponent.CONTACT); }
				if (impact.remainingHp() < pools.hp()) { result.add(OpeningComponent.HP_LOSS); }
				if (impact.remainingCp() < pools.cp()) { result.add(OpeningComponent.CP_LOSS); }
			}
		}
		return Collections.unmodifiableSet(result);
	}

	/** Whether the stock hit callback can enter its damage > 0 block in any represented state. */
	static PositiveHitBranches positiveHitBranches(List<Forecast> laws)
	{
		boolean normal = false, critical = false;
		for (Forecast law : laws)
		{
			if (law.hitChance() == 0) { continue; }
			for (Branch branch : law.hitBranches())
			{
				if (branch.probability() <= 0 || branch.maximum() <= 0) { continue; }
				if (branch.critical()) { critical = true; }
				else { normal = true; }
			}
		}
		return new PositiveHitBranches(normal, critical);
	}

	/** The two parts of a dual attack independently draw from the same frozen launch state. */
	static Optional<FixedSwing> fixedSwing(Forecast forecast, FixedPools pools)
	{
		if (forecast.route() == Route.NATIVE_ONLY || forecast.route() == Route.POLE_PRIMARY
			|| !Double.isFinite(pools.hp()) || !Double.isFinite(pools.cp())
			|| pools.hp() <= 0 || pools.cp() < 0) { return Optional.empty(); }
		final List<Part> parts = new ArrayList<>();
		parts.add(new Part(1 - forecast.hitChance(), true, 0, 0));
		for (Branch branch : forecast.hitBranches())
		{
			addParts(parts, branch, forecast.hitChance() * branch.probability());
		}
		final List<Part> secondParts = forecast.route() == Route.DUAL ? parts : List.of(NO_SECOND_PART);
		double hpLower = 0, hpUpper = 0, cpLower = 0, cpUpper = 0, miss = 0;
		double hpLossLower = 0, hpLossUpper = 0, cpLossLower = 0, cpLossUpper = 0;
		double defeatLower = 0, defeatUpper = 0, contactLower = 0, contactUpper = 0;
		for (Part first : parts)
		{
			for (Part second : secondParts)
			{
				final double weight = first.probability() * second.probability();
				if (weight == 0) { continue; }
				final var lowDamage = applyParts(pools, first.minimum(), second.minimum());
				final var highDamage = applyParts(pools, first.maximum(), second.maximum());
				hpLower += weight * highDamage.remainingHp();
				hpUpper += weight * lowDamage.remainingHp();
				cpLower += weight * highDamage.remainingCp();
				cpUpper += weight * lowDamage.remainingCp();
				if (lowDamage.remainingHp() < pools.hp()) { hpLossLower += weight; }
				if (highDamage.remainingHp() < pools.hp()) { hpLossUpper += weight; }
				if (lowDamage.remainingCp() < pools.cp()) { cpLossLower += weight; }
				if (highDamage.remainingCp() < pools.cp()) { cpLossUpper += weight; }
				if (lowDamage.remainingHp() == 0) { defeatLower += weight; }
				if (highDamage.remainingHp() == 0) { defeatUpper += weight; }
				if (first.miss() && second.miss()) { miss += weight; }
				else
				{
					// finishPart emits CONTACT when a non-miss landed and neither pool was written.
					if (unchanged(highDamage, pools)) { contactLower += weight; }
					if (unchanged(lowDamage, pools)) { contactUpper += weight; }
				}
			}
		}
		return Optional.of(new FixedSwing(bounded(hpLower, hpUpper, pools.hp()), bounded(cpLower, cpUpper, pools.cp()),
			bounded(hpLossLower, hpLossUpper, 1), bounded(cpLossLower, cpLossUpper, 1), bounded(defeatLower, defeatUpper, 1),
			bounded(contactLower, contactUpper, 1), miss));
	}

	private static void addParts(List<Part> parts, Branch branch, double weight)
	{
		final DamageLaw law = branch.law();
		if (law == null)
		{
			parts.add(new Part(weight, false, branch.minimum(), branch.maximum()));
			return;
		}
		// The exact support may be large. Bound the joint transition using at most BINS
		// consecutive support intervals, with their exact probability mass.
		final int size = law.mass().size();
		final int width = Math.ceilDiv(size, BINS);
		int index = 0, first = 0, count = 0;
		for (var entry : law.mass().entrySet())
		{
			if (count == 0) { first = entry.getKey(); }
			count += entry.getValue();
			if (++index % width == 0 || index == size)
			{
				parts.add(new Part(weight * count / law.rolls(), false, first, entry.getKey()));
				count = 0;
			}
		}
	}

	private static AcademyMechanisticModel.DamagePools applyParts(FixedPools pools, int first, int second)
	{
		final var after = AcademyMechanisticModel.damagePools(pools.hp(), pools.cp(), first, pools.cpEligible()).orElseThrow();
		return second == 0 || after.remainingHp() == 0 ? after
			: AcademyMechanisticModel.damagePools(after.remainingHp(), after.remainingCp(), second, pools.cpEligible()).orElseThrow();
	}

	private static boolean unchanged(AcademyMechanisticModel.DamagePools after, FixedPools before)
	{
		return after.remainingHp() == before.hp() && after.remainingCp() == before.cp();
	}

	private static Range bounded(double lower, double upper, double cap)
	{
		return new Range(Math.min(lower, cap), Math.min(upper, cap));
	}

	private static Cost resources(Player actor, Weapon weapon, Route route)
	{
		if (route != Route.RANGED) { return new Cost(0, 0, 0, 0, true); }
		final int ordinary = (int) PhantomDirectCombat057.rangedMp(actor, weapon);
		final double chance = weapon.getReducedMpConsume() > 0 ? below(weapon.getReducedMpConsumeChance(), 100) : 0;
		final int discounted = chance > 0 ? Math.max(0, (int) actor.calcStat(Stat.BOW_MP_CONSUME_RATE, weapon.getReducedMpConsume(), null, null)) : ordinary;
		final int maximum = chance == 1 ? discounted : Math.max(ordinary, discounted);
		return new Cost(1, ordinary, discounted, chance, PhantomDirectCombat057.ammo(actor, weapon, true).refusal() == null && actor.getCurrentMp() >= maximum);
	}

	/** A strict comparison to Rnd.get(bound) counts each admissible integer once. */
	private static double below(double threshold, int bound)
	{
		return rollsBelow(threshold, bound) / bound;
	}

	static int criticalRolls(double threshold)
	{
		if (!Double.isFinite(threshold)) { throw new IllegalArgumentException("ACADEMY_UNDEFINED_CRITICAL_THRESHOLD"); }
		return (int) rollsBelow(threshold, 1000);
	}

	private static double rollsBelow(double threshold, int bound)
	{
		return Math.clamp(Math.ceil(threshold), 0, bound);
	}

	private static boolean supported(DirectDamage damage)
	{
		return Double.isFinite(damage.beforeSpread()) && damage.afterSpread().stream().allMatch(factor -> Double.isFinite(factor) && factor >= 0);
	}

	private static boolean exactBranch(List<Branch> result, Player actor, Creature target, boolean shot, boolean critical,
		double probability, byte shield, Route route, WeaponType family, double distance, boolean bowDistance,
		int spread, int draws, double attack, double defence)
	{
		final DirectDamage damage;
		try { damage = Formulas.captureTrainingBasicImpact(actor, target, shield, critical, shot, attack, defence); }
		catch (IllegalStateException incomplete) { return false; }
		if (!supported(damage)) { return false; }
		final int primary = 2 * spread + 1, secondary = draws == 2 ? primary : 1;
		final var mass = new TreeMap<Integer, Integer>();
		for (int x = 0; x < primary; x++)
		{
			final double first = multiplier(x, spread);
			for (int y = 0; y < secondary; y++)
			{
				final double value = damage.damage(first, draws == 2 ? multiplier(y, spread) : 1);
				if (!Double.isFinite(value) || value < 0) { return false; }
				mass.merge(launchAmount(value, route, family, distance, bowDistance), 1, Integer::sum);
			}
		}
		result.add(exactBranch(shield, critical, probability, mass, primary * secondary));
		return true;
	}

	private static Branch exactBranch(byte shield, boolean critical, double probability, NavigableMap<Integer, Integer> mass, int rolls)
	{
		final long total = mass.entrySet().stream().mapToLong(entry -> (long) entry.getKey() * entry.getValue()).sum();
		final double mean = (double) total / rolls;
		return new Branch(shield, critical, probability, mass.firstKey(), mass.lastKey(), new Range(mean, mean), new DamageLaw(mass, rolls));
	}

	private static Branch branch(DirectDamage damage, double suffix, double probability, byte shield, boolean critical, Route route,
		WeaponType family, double distance, boolean bowDistance, int spread, int draws)
	{
		// Rounding in the original multiplication order can affect a nearby integer boundary.
		// Bound each bin by both endpoints, with a small allowance before either native truncation.
		final int support = 2 * spread + 1, bins = Math.min(BINS, support), secondary = draws == 2 ? support : 1;
		final int secondBins = Math.min(BINS, secondary);
		double low = 0, high = 0;
		int minimum = Integer.MAX_VALUE, maximum = 0;
		for (int x = 0; x < bins; x++)
		{
			final int first = x * support / bins, last = (x + 1) * support / bins - 1;
			for (int y = 0; y < secondBins; y++)
			{
				final int from = y * secondary / secondBins, to = (y + 1) * secondary / secondBins - 1;
				final double a = damage.damage(multiplier(first, spread), draws == 2 ? multiplier(from, spread) : 1) * suffix;
				final double b = damage.damage(multiplier(last, spread), draws == 2 ? multiplier(to, spread) : 1) * suffix;
				final double tolerance = Math.max(Math.ulp(b) * 32, 1e-9);
				final int floor = launchAmount(Math.max(0, a - tolerance), route, family, distance, bowDistance);
				final int ceil = launchAmount(b + tolerance, route, family, distance, bowDistance);
				final double share = (double) (last - first + 1) * (to - from + 1) / (support * secondary);
				minimum = Math.min(minimum, floor);
				maximum = Math.max(maximum, ceil);
				low += floor * share;
				high += ceil * share;
			}
		}
		return new Branch(shield, critical, probability, minimum, maximum, new Range(low, high));
	}

	private static double multiplier(int index, int spread) { return 1 + (index - spread) / 100d; }

	static int launchAmount(double value, Route route, WeaponType family, double distance, boolean bowDistance)
	{
		final int hit = PhantomDirectCombat057.damageAfterDistance(family, bowDistance, value, distance);
		return route == Route.DUAL ? hit / 2 : hit;
	}

	private AcademyBasicAttackModel() { }
}
