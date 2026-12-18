/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.ChamberTreasurePhase;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.DragonValleyMorale;
import org.l2jmobius.gameserver.model.actor.HotSpringsDisease;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.PailakaDragonPhase;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.tasks.creature.MagicUseTask;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Calculator;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.model.stats.functions.FuncMul;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.model.zone.ZoneType;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;

/** An optional immutable projection input. The stock planner retains action admission and dispatch. */
public final class AcademyTactics
{
	private static final System.Logger LOGGER = System.getLogger(AcademyTactics.class.getName());
	private static volatile AcademyKnowledge live;
	private static Path liveRoot;

	static void start(Path datapack)
	{
		start(datapack, datapack.toAbsolutePath().normalize().resolveSibling("learned").resolve("combat-academy"));
	}

	static synchronized void start(Path datapack, Path stage)
	{
		final Path root = stage.toAbsolutePath().normalize();
		if (!Boolean.getBoolean("phantom.academy.consume")) { stop(); return; }
		if (!root.equals(liveRoot)) { stop(); }
		// A reload may keep last-good only after rechecking its original stock identity.
		boolean compatiblePrior = false;
		try
		{
			final var generation = System.getProperty("phantom.academy.generation", "");
			if (live != null) { compatiblePrior = liveStock.equals(AcademyKnowledge.stockPin(datapack, live.products())); }
			if (!generation.matches("[0-9a-f]{64}\\.academy")) { throw new IOException("Invalid Academy generation name"); }
			if (!root.equals(root.toRealPath())) { throw new IOException("ACADEMY_ROOT_ALIAS"); }
			final Path legacy = root.resolve(generation), current = root.resolve("generations").resolve(generation);
			final boolean nested = java.nio.file.Files.exists(current, java.nio.file.LinkOption.NOFOLLOW_LINKS);
			if (nested && java.nio.file.Files.exists(legacy, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_AMBIGUOUS_GENERATION"); }
			final String stock = AcademyKnowledge.stockPin(datapack, nested);
			final AcademyKnowledge next = nested ? AcademyKnowledge.loadPublished(current, stock) : AcademyKnowledge.load(legacy, stock);
			if (nested != next.products()) { throw new IOException("ACADEMY_GENERATION_LAYOUT"); }
			liveStock = stock;
			liveRoot = root;
			live = next;
		}
		catch (IOException | RuntimeException refused)
		{
			if (!compatiblePrior) { stop(); }
			LOGGER.log(System.Logger.Level.WARNING, "Academy generation refused.", refused);
		}
	}

	private static String liveStock = "";
	static synchronized void stop() { live = null; liveRoot = null; liveStock = ""; }
	static AcademyKnowledge live() { return live; }
	public static boolean loaded(AcademyKnowledge model) { return model != null && model == live; }

	public static int formId(Player actor)
	{
		final var form = actor.getTransformation();
		return form == null ? 0 : form.getId();
	}

	/** Mirrors the native skill request's rank lookup and transformed skill-bar restriction. */
	public static Skill trainingSkill(Player actor, int id)
	{
		final var form = actor.getTransformation();
		final Skill known = actor.getKnownSkill(id);
		if (form == null) { return known; }
		final Skill granted = actor.getTransformSkill(id);
		if (granted == null && !form.canUseWeaponStats()) { return null; }
		return known != null ? known : granted;
	}

	public static List<Skill> trainingSkills(Player actor)
	{
		final var form = actor.getTransformation();
		if (form == null) { return List.copyOf(actor.getAllSkills()); }
		final var available = new java.util.TreeMap<Integer, Skill>();
		final java.util.function.IntConsumer include = id ->
		{
			final Skill skill = trainingSkill(actor, id);
			if (skill != null) { available.put(id, skill); }
		};
		actor.getAllSkills().forEach(skill -> include.accept(skill.getId()));
		final var template = form.getTemplate(actor);
		if (template != null)
		{
			template.getSkills().forEach(holder -> include.accept(holder.getSkillId()));
			template.getAdditionalSkills().forEach(holder -> include.accept(holder.getSkillId()));
		}
		return List.copyOf(available.values());
	}

	static double projectedHealing(Player actor, Creature patient, Skill skill, boolean pvp, double offeredHp, AcademyKnowledge knowledge)
	{
		return knowledge == null ? offeredHp : offeredHp * knowledge.factor("HEAL", context(actor, patient, pvp, skill));
	}

	/** The native HP write measures effective recovery after the recipient cap. Keep the offered-HP baseline distinct. */
	static double recoveredHealing(Player actor, Creature patient, Skill skill, double offered, double deficit, AcademyKnowledge knowledge)
	{
		final double stock = Math.min(offered, deficit);
		if (stock <= 0 || knowledge == null || !knowledge.products() || !healRecipient(actor, patient, skill)) { return stock; }
		final var composition = PhantomSkillInventory.composition(skill).components();
		if (composition.size() != 1 || composition.getFirst().kind() != PhantomTacticalCombat.Kind.HEAL) { return stock; }
		final var component = composition.getFirst();
		final String atom = "!0:" + component.scope() + ":" + component.handler() + ":INSTANT:HP:" + (patient == actor ? "OWNER" : "TARGET");
		for (var estimate : componentPredictions(knowledge, actor, patient, skill))
		{
			if (estimate.feature().endsWith(atom) && estimate.change() > 0)
			{ return Math.min(deficit, boundedAmount(stock, estimate.change())); }
		}
		return stock;
	}

	private static double boundedAmount(double stock, double measured)
	{
		return Math.clamp(measured, .9 * stock, 1.1 * stock);
	}

	public record ZoneDamage(double tick, double dps, double pulseChance, double landChance,
		List<AcademyKnowledge.ComponentEstimate> estimates, boolean active) { }

	/** Project the native HP debit of an admitted pulse using the same exact context as its receipt. */
	public static ZoneDamage projectedZoneDamage(Player actor, EffectZone zone, Skill skill, AcademyKnowledge knowledge)
	{
		if (zone == null || skill == null || !zone.admitsDamageForecast(actor, skill)) { return null; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.size() != 1) { return null; }
		final var effect = effects.getFirst();
		final double stock = effect.getPeriodicDamageTick(actor.getCurrentHp());
		final double period = effect.getTicks() * PlayerConfig.EFFECT_TICK_RATIO / 1000d;
		final double available = actor.getCurrentHp() - 1;
		final boolean active = zone.hasActiveDamagePulse(actor, skill);
		double pulseChance = active ? 1 : Math.clamp(zone.getChance() / 100d, 0, 1);
		if (stock <= 0 || period <= 0 || available <= 0 || pulseChance <= 0) { return null; }
		final boolean blessed = actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS);
		double landChance = active ? 1 : stockEffectChance(actor, actor, skill, blessed);
		if (landChance <= 0) { return null; }
		double amount = stock;
		final var estimates = new ArrayList<AcademyKnowledge.ComponentEstimate>(3);
		if (knowledge != null && knowledge.products() && knowledge.hasComponentRank(skill.getId(), skill.getLevel()))
		{
			final String base = componentContext(actor, actor, actor, skill);
			if (!base.isEmpty())
			{
				final String context = base + "@ZONE:" + zone.getId();
				final String component = context + "!0:GENERAL:" + effect.getClass().getSimpleName();
				final String pulse = context + "!-1:INTRINSIC:EffectZone:TRIAL:ZONE_PULSE:OWNER";
				for (var estimate : knowledge.components(context))
				{
					if (estimate.feature().equals(component + ":TICK:HP:OWNER") && estimate.change() < 0)
					{
						amount = boundedAmount(stock, -estimate.change());
						estimates.add(estimate);
					}
					else if (!active && estimate.feature().equals(pulse))
					{ pulseChance = calibratedZoneProbability(estimate, pulseChance, estimates); }
					else if (!active && estimate.feature().equals(component + ":TRIAL:RESIST:OWNER"))
					{ landChance = 1 - calibratedZoneProbability(estimate, 1 - landChance, estimates); }
				}
			}
		}
		final double tick = Math.min(available, amount);
		return new ZoneDamage(tick, tick * pulseChance * landChance / period, pulseChance, landChance, List.copyOf(estimates), active);
	}

	private static double calibratedZoneProbability(AcademyKnowledge.ComponentEstimate row, double nativeRate,
		List<AcademyKnowledge.ComponentEstimate> estimates)
	{
		final double calibrated = boundedProbability(row, nativeRate, nativeRate);
		if (calibrated != nativeRate || row.change() == nativeRate) { estimates.add(row); }
		return calibrated;
	}

	record PlainsRangedForecast(double hit, double currentHit, double criticalRateGain, double criticalPowerGain,
		int abnormalLevel, boolean active, List<AcademyKnowledge.ComponentEstimate> estimates) { }

	static PlainsRangedForecast plainsRangedForecast(Player actor, Monster target, Iterable<? extends ZoneType> zones,
		AcademyKnowledge knowledge, long deadline, boolean learnedOnly)
	{
		final var weapon = actor.getActiveWeaponItem();
		if (weapon == null || weapon.getItemType() != WeaponType.BOW && weapon.getItemType() != WeaponType.CROSSBOW
			|| actor.isTransformed() || target.getInstanceId() != actor.getInstanceId() || target.isAlikeDead()) { return null; }
		PlainsRangedForecast selected = null;
		for (var source : zones)
		{
			if (System.nanoTime() - deadline >= 0) { break; }
			if (!(source instanceof EffectZone zone)) { continue; }
			final int id = zone.getSkillLevel(6435) > 0 ? 6435 : 6436;
			final int level = zone.getSkillLevel(id);
			if (level <= 0) { continue; }
			final var rank = SkillData.getInstance().getExactSkill(id, level);
			final var forecast = plainsRangedForecast(actor, target, zone, rank, knowledge, learnedOnly);
			if (forecast != null && (selected == null || !selected.active() && (forecast.active()
				|| forecast.abnormalLevel() > selected.abnormalLevel()))) { selected = forecast; }
		}
		return selected;
	}

	private static PlainsRangedForecast plainsRangedForecast(Player actor, Monster target, EffectZone zone, Skill rank,
		AcademyKnowledge knowledge, boolean learnedOnly)
	{
		final var pulse = projectedZoneDamage(actor, zone, rank, knowledge);
		if (pulse == null) { return null; }
		final var incumbent = actor.getEffectList().getBuffInfoByAbnormalType(rank.getAbnormalType());
		if (!pulse.active() && incumbent != null && incumbent.isInUse()) { return null; }
		final var weapon = actor.getActiveWeaponItem();
		final var shot = shotMode(actor, null, false, true);
		if (shot == null) { return null; }
		final double normal = PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, shot, false);
		final double critical = PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, shot, true);
		final double rate = Formulas.physicalCriticalRate(actor, target);
		final double probability = Math.clamp(Math.ceil(rate) / 1000d, 0, 1);
		final double current = normal + probability * (critical - normal);
		if (pulse.active()) { return new PlainsRangedForecast(current, current, 0, 0, rank.getAbnormalLevel(), true, List.of()); }
		final var effect = rank.getEffects(EffectScope.GENERAL).getFirst();
		final double baseRate = actor.getCriticalHit(target, null);
		final double basePower = actor.calcStat(Stat.CRITICAL_DAMAGE, 1, target, null);
		if (baseRate <= 0 || basePower <= 0) { return null; }
		final var estimates = new ArrayList<AcademyKnowledge.ComponentEstimate>(pulse.estimates());
		final String context = componentContext(actor, actor, actor, rank) + "@ZONE:" + zone.getId();
		final var functions = effect.getStatFuncs(actor, actor, rank);
		final double rateGain = plainsCriticalGain(actor, target, rank, Stat.CRITICAL_RATE, actor.getTemplate().getBaseCritRate(),
			baseRate, functions, context, knowledge, estimates);
		final double powerGain = plainsCriticalGain(actor, target, rank, Stat.CRITICAL_DAMAGE, 1, basePower, functions, context, knowledge, estimates);
		if (rateGain <= 0 && powerGain <= 0 || learnedOnly && estimates.isEmpty()) { return null; }
		final double criticalRate = Formulas.captureTrainingRangedCriticalRate(actor, target, Math.min(PlayerConfig.MAX_PCRIT_RATE, baseRate + rateGain));
		final double enhancedOdds = Math.clamp(Math.ceil(criticalRate) / 1000d, 0, 1);
		final var enhanced = Formulas.captureTrainingRangedDamage(actor, target, true, shot == DirectShot.SS, 1 + powerGain / basePower);
		final double enhancedHit = PhantomDirectCombat057.ordinaryDamage(weapon, actor, target, enhanced.damage(1, 1));
		final double gain = normal + enhancedOdds * (enhancedHit - normal) - current;
		final double hit = current + Math.max(0, gain) * pulse.pulseChance() * pulse.landChance();
		return new PlainsRangedForecast(hit, current, rateGain, powerGain, rank.getAbnormalLevel(), false, List.copyOf(estimates));
	}

	private static double plainsCriticalGain(Player actor, Monster target, Skill rank, Stat stat, double initial, double base,
		List<AbstractFunction> functions, String context, AcademyKnowledge knowledge,
		List<AcademyKnowledge.ComponentEstimate> estimates)
	{
		for (var function : functions)
		{
			if (!(function instanceof FuncMul mul) || mul.getStat() != stat || mul.getApplyCond() == null
				|| !mul.getApplyCond().test(actor, actor, rank)) { continue; }
			final var current = actor.getCalculators()[stat.ordinal()];
			final var proposed = current == null ? new Calculator() : new Calculator(current);
			proposed.addFunc(mul);
			final double value = proposed.calc(actor, target, null, initial);
			final double stock = (stat == Stat.CRITICAL_RATE ? Math.floor(Math.min(value, PlayerConfig.MAX_PCRIT_RATE) + .5) : value) - base;
			if (stock <= 0 || knowledge == null || !knowledge.products() || !knowledge.hasComponentRank(rank.getId(), rank.getLevel())
				|| !AcademyKnowledge.validComponentContext(context)) { return stock; }
			final String feature = context + "!0:GENERAL:DamOverTimePercent:STAT:" + stat.name() + ":OWNER";
			for (var row : knowledge.components(context))
			{
				if (!row.feature().equals(feature) || row.change() <= 0) { continue; }
				estimates.add(row);
				return boundedAmount(stock, row.change());
			}
			return stock;
		}
		return 0;
	}

	public record ZoneAttackTiming(double seconds, double speedLoss, AcademyKnowledge.ComponentEstimate estimate) { }

	/** Estimate one upcoming slow using an unconditional native attack-speed multiplier. */
	static ZoneAttackTiming projectedZoneAttackTiming(Player actor, EffectZone zone, Skill skill, AcademyKnowledge knowledge)
	{
		final double speed = actor.getPAtkSpd();
		final var slow = projectedZoneSlow(actor, zone, skill, knowledge, Stat.POWER_ATTACK_SPEED, speed);
		if (slow == null) { return null; }
		final double current = normalAttackSeconds(speed);
		final double slowed = normalAttackSeconds(speed - slow.loss());
		return new ZoneAttackTiming(current + slow.chance() * (slowed - current), slow.loss(), slow.estimate());
	}

	record ZoneMovement(double secondsPerUnit, double speedLoss, AcademyKnowledge.ComponentEstimate estimate) { }

	static ZoneMovement projectedZoneMovement(Player actor, EffectZone zone, Skill skill, AcademyKnowledge knowledge)
	{
		final double moving = actor.getMoveSpeed();
		if (moving <= 0) { return null; }
		// The native MOVE_SPEED receipt is in running units even when the actor is walking.
		final double running = actor.getRunSpeed();
		final var slow = projectedZoneSlow(actor, zone, skill, knowledge, Stat.MOVE_SPEED, running);
		if (slow == null) { return null; }
		final double current = 1 / moving;
		final double slowed = 1 / Math.max(1, moving * (1 - slow.loss() / running));
		return new ZoneMovement(current + slow.chance() * (slowed - current), slow.loss(), slow.estimate());
	}

	private record ZoneSlow(double loss, double chance, AcademyKnowledge.ComponentEstimate estimate) { }

	private static ZoneSlow projectedZoneSlow(Player actor, EffectZone zone, Skill skill, AcademyKnowledge knowledge,
		Stat stat, double speed)
	{
		if (speed <= 0 || skill == null || !skill.isContinuous() || !zone.admitsDamageForecast(actor, skill) || zone.hasActiveDamagePulse(actor, skill))
		{ return null; }
		final var incumbent = actor.getEffectList().getBuffInfoByAbnormalType(skill.getAbnormalType());
		if (incumbent != null && incumbent.isInUse()) { return null; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.size() != 1) { return null; }
		final var effect = effects.getFirst();
		final var functions = effect.getStatFuncs(actor, actor, skill);
		if (functions.size() != 1 || !(functions.getFirst() instanceof FuncMul multiplier)
			|| multiplier.getStat() != stat || multiplier.getApplyCond() != null
			|| multiplier.getValue() <= 0 || multiplier.getValue() >= 1) { return null; }
		final boolean blessed = actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS);
		final double chance = Math.clamp(zone.getChance() / 100d, 0, 1)
			* stockEffectChance(actor, actor, skill, blessed);
		final double loss = speed - multiplier.calc(actor, actor, skill, speed);
		if (chance <= 0 || loss <= 0) { return null; }
		AcademyKnowledge.ComponentEstimate learned = null;
		if (knowledge != null && knowledge.products() && knowledge.hasComponentRank(skill.getId(), skill.getLevel()))
		{
			final String base = componentContext(actor, actor, actor, skill);
			if (!base.isEmpty())
			{
				final String context = base + "@ZONE:" + zone.getId();
				final String feature = context + "!0:GENERAL:" + effect.getClass().getSimpleName() + ":STAT:" + stat.name() + ":OWNER";
				learned = knowledge.components(context).stream().filter(row -> row.feature().equals(feature) && row.change() < 0).findFirst().orElse(null);
			}
		}
		final double speedLoss = learned == null ? loss : boundedAmount(loss, -learned.change());
		return new ZoneSlow(speedLoss, chance, learned);
	}

	static double normalAttackSeconds(double speed)
	{
		return Math.clamp(500 / Math.max(1, speed), .3, 2.5);
	}

	record SwampPressure(double multiplier, double attackGain, double speedGain, double criticalGain,
		List<AcademyKnowledge.ComponentEstimate> estimates) { }

	static SwampPressure swampPressure(Player actor, Monster enemy, Iterable<? extends ZoneType> zones,
		AcademyKnowledge knowledge, long deadline, boolean learnedOnly)
	{
		SwampPressure strongest = null;
		for (var source : zones)
		{
			if (System.nanoTime() - deadline >= 0) { break; }
			if (!(source instanceof EffectZone zone)) { continue; }
			final var forecast = swampPressure(actor, enemy, zone, knowledge, learnedOnly);
			if (forecast != null && (strongest == null || forecast.multiplier() > strongest.multiplier())) { strongest = forecast; }
		}
		return strongest;
	}

	private static SwampPressure swampPressure(Player actor, Monster enemy, EffectZone zone, AcademyKnowledge knowledge, boolean learnedOnly)
	{
		final double attack = enemy.getPAtk(actor);
		final double speed = enemy.getPAtkSpd();
		final double critical = enemy.getCriticalHit(actor, null);
		final var estimates = new ArrayList<AcademyKnowledge.ComponentEstimate>(3);
		final double attackGain = swampBuffGain(actor, enemy, zone, 4647, Stat.POWER_ATTACK, attack, knowledge, estimates);
		final double speedGain = swampBuffGain(actor, enemy, zone, 4644, Stat.POWER_ATTACK_SPEED, speed, knowledge, estimates);
		final double criticalGain = swampBuffGain(actor, enemy, zone, 4645, Stat.CRITICAL_RATE, critical, knowledge, estimates);
		if (attackGain <= 0 && speedGain <= 0 && criticalGain <= 0 || learnedOnly && estimates.isEmpty()) { return null; }
		final double defence = Math.max(1, actor.getPDef(enemy));
		final double nativeCrit = Formulas.physicalCriticalRate(enemy, actor);
		final double cappedCrit = Math.min(PlayerConfig.MAX_PCRIT_RATE, critical + criticalGain);
		final double boostedCrit = enemy.calcStat(Stat.CRITICAL_RATE_POS, cappedCrit, actor, null);
		final double current = swampExpectedHit(actor, enemy, attack, defence, nativeCrit) / normalAttackSeconds(speed);
		if (current <= 0 || !Double.isFinite(current)) { return null; }
		final double boosted = swampExpectedHit(actor, enemy, attack + attackGain, defence, boostedCrit) / normalAttackSeconds(speed + speedGain);
		if (boosted <= current || !Double.isFinite(boosted)) { return null; }
		// The zone rolls once for the entire bundle on each recipient.
		final double chance = Math.clamp(zone.getChance() / 100d, 0, 1);
		return new SwampPressure(1 + chance * (boosted / current - 1), attackGain, speedGain, criticalGain, List.copyOf(estimates));
	}

	private static double swampBuffGain(Player actor, Monster enemy, EffectZone zone, int id, Stat stat, double base,
		AcademyKnowledge knowledge, List<AcademyKnowledge.ComponentEstimate> estimates)
	{
		final int rank = zone.getSkillLevel(id);
		if (rank <= 0) { return 0; }
		final var skill = SkillData.getInstance().getExactSkill(id, rank);
		if (base <= 0 || !zone.admitsSwampForecast(actor, enemy, skill)) { return 0; }
		final var incumbent = enemy.getEffectList().getBuffInfoByAbnormalType(skill.getAbnormalType());
		if (incumbent != null && incumbent.isInUse()) { return 0; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.size() != 1) { return 0; }
		final var effect = effects.getFirst();
		final var functions = effect.getStatFuncs(enemy, enemy, skill);
		if (functions.size() != 1 || !(functions.getFirst() instanceof FuncMul multiplier)
			|| multiplier.getStat() != stat || multiplier.getApplyCond() != null || multiplier.getValue() <= 1) { return 0; }
		final double stock = multiplier.calc(enemy, enemy, skill, base) - base;
		if (stock <= 0 || knowledge == null || !knowledge.products()
			|| !knowledge.hasComponentRank(skill.getId(), skill.getLevel())) { return stock; }
		final String baseContext = componentContext(actor, enemy, enemy, skill);
		if (baseContext.isEmpty()) { return stock; }
		final String context = baseContext + "@ZONE:" + zone.getId();
		final String feature = context + "!0:GENERAL:" + effect.getClass().getSimpleName() + ":STAT:" + stat.name() + ":SOURCE";
		for (var row : knowledge.components(context))
		{
			if (!row.feature().equals(feature) || row.change() <= 0) { continue; }
			estimates.add(row);
			return boundedAmount(stock, row.change());
		}
		return stock;
	}

	private static double swampExpectedHit(Player actor, Monster enemy, double attack, double defence, double critical)
	{
		final double chance = Math.clamp(Math.ceil(critical) / 1000d, 0, 1);
		final var hits = PhantomUtilityProjection058.swing(enemy, actor, attack, defence, false);
		return hits.normal().beforeSpread() * (1 - chance) + hits.critical().beforeSpread() * chance;
	}

	/** Relative AoE damage on the approved NPC roster. The numerator is one total for all secondary targets. */
	static double areaPower(Player actor, Creature primary, Skill skill, int recipients, double stock, AcademyKnowledge knowledge)
	{
		if (stock <= 0 || recipients < 2 || recipients > 9 || knowledge == null || !knowledge.products()
			|| !knowledge.hasComponentRank(skill.getId(), skill.getLevel()) || !primary.isMonster() || !skill.isDamage()
			|| actor.getParty() == null || actor.getKnownSkill(skill.getId()) != skill || actor.isSkillDisabled(skill)
			|| !PhantomAreaControl131.supportsArea(skill) || !actor.checkDoCastConditions(skill)
			|| !skill.checkCondition(actor, primary, false, false)) { return stock; }
		final var roster = actor.getParty().getMembers();
		if (roster.size() > 9 || !roster.contains(actor) || roster.stream().anyMatch(member -> member.isAlikeDead()
			|| member.getInstanceId() != actor.getInstanceId() || !actor.isInSurroundingRegion(member))) { return stock; }
		final String key = componentKey(actor, primary, skill);
		if (key.isEmpty()) { return stock; }
		final String group = AcademyKnowledge.areaContext(key, roster.size(), recipients);
		final var secondary = knowledge.components(group);
		if (secondary.isEmpty()) { return stock; }
		final var facts = PhantomSkillInventory.composition(skill).components();
		int damage = -1;
		for (int i = 0; i < facts.size(); i++)
		{
			final var kind = facts.get(i).kind();
			if (kind == PhantomTacticalCombat.Kind.PHYSICAL || kind == PhantomTacticalCombat.Kind.MAGIC)
			{
				if (damage >= 0) { return stock; }
				damage = i;
			}
		}
		if (damage < 0) { return stock; }
		final var binding = facts.get(damage);
		final String atom = "!" + damage + ":" + binding.scope() + ":" + binding.handler() + ":INSTANT:HP:";
		for (var first : knowledge.components(key))
		{
			if (first.change() >= 0 || !first.feature().equals(key + atom + "TARGET")) { continue; }
			final String secondaryFeature = group + atom + "SECONDARY_ENEMY";
			for (var rest : secondary)
			{
				if (rest.change() < 0 && secondaryFeature.equals(rest.feature()))
				{
					final double relative = (first.change() + rest.change()) / (first.change() * recipients);
					return boundedAmount(stock, stock * relative);
				}
			}
		}
		return stock;
	}

	static SelfRecovery potionTick(Player actor, PhantomCombatActorLease.TacticalPotion potion, AcademyKnowledge knowledge)
	{
		final var skill = potion.effectSkill();
		if (knowledge == null || !knowledge.products() || !knowledge.hasComponentRank(skill.getId(), skill.getLevel())) { return null; }
		final String context = itemComponentKey(actor, actor, skill, potion.itemId());
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		final String feature = context + "!0:GENERAL:" + effect.getClass().getSimpleName() + ":TICK:HP:OWNER";
		for (var estimate : knowledge.components(context))
		{
			if (!estimate.feature().equals(feature) || estimate.change() <= 0) { continue; }
			final double amount = Math.min(Math.max(0, actor.getMaxRecoverableHp() - actor.getCurrentHp()),
				boundedAmount(potion.firstTickHp(), estimate.change()));
			return new SelfRecovery(new Effect(PhantomTacticalCombat.Kind.HEAL_OVER_TIME, amount, potion.firstTickDelay(), 1),
				new Projection("POTION", "", 0, 1, true, context));
		}
		return null;
	}

	static boolean selfRecoveryRank(AcademyKnowledge knowledge, Skill skill)
	{
		if (knowledge == null || !knowledge.products() || skill == null || !knowledge.hasComponentRank(skill.getId(), skill.getLevel())
			|| skill.getTargetType() != TargetType.SELF || !skill.isActive() || skill.isPassive() || skill.isToggle()
			|| skill.isTransformation() || skill.hasNegativeEffect() || skill.isGMSkill() || skill.isHeroSkill() || skill.is7Signs()
			|| skill.isAOE() || skill.isChanneling() || skill.isSimultaneousCast() || skill.isSuicideAttack()
			|| skill.getFlyType() != null || skill.getFlyRadius() != 0) { return false; }
		final var facts = PhantomSkillInventory.composition(skill).components();
		if (facts.size() != 1 || facts.getFirst().scope() != EffectScope.GENERAL || !facts.getFirst().instant() || facts.getFirst().conditional()) { return false; }
		return switch (facts.getFirst().handler()) { case "CpHeal", "CpHealPercent", "ManaHeal", "ManaHealPercent" -> true; default -> false; };
	}

	record SelfRecovery(Effect effect, Projection projection) { }

	/** Admit a self-recovery forecast only for a confirmed write to this pool in the actor's current context. */
	static SelfRecovery selfRecovery(AcademyKnowledge knowledge, Player actor, Skill skill)
	{
		final var primary = skill.getEffects(EffectScope.GENERAL).getFirst();
		final boolean cp = primary.getName().startsWith("CpHeal");
		final int limit = cp ? actor.getMaxRecoverableCp() : actor.getMaxRecoverableMp();
		final double missing = limit - (cp ? actor.getCurrentCp() : actor.getCurrentMp());
		if (missing <= 0) { return null; }
		double offer = cp ? primary.getBaseInstantCpHeal(actor.getMaxCp()) : primary.getBaseInstantManaHeal(actor.getMaxMp());
		if (!cp && primary.getName().equals("ManaHeal") && !skill.isStatic()) { offer = actor.calcStat(Stat.MANA_CHARGE, offer, null, null); }
		final double stock = Math.min(missing, offer);
		if (!Double.isFinite(stock) || stock <= 0) { return null; }
		final String atom = "!0:GENERAL:" + primary.getClass().getSimpleName() + ":INSTANT:" + (cp ? "CP" : "MP") + ":OWNER";
		for (var row : componentPredictions(knowledge, actor, actor, skill))
		{
			if (row.change() <= 0 || !row.feature().endsWith(atom)) { continue; }
			final String context = row.feature().substring(0, row.feature().indexOf('!'));
			final var kind = cp ? PhantomTacticalCombat.Kind.CP_RECOVERY : PhantomTacticalCombat.Kind.MP_RECOVERY;
			return new SelfRecovery(new Effect(kind, Math.min(missing, boundedAmount(stock, row.change())), 0, 1, limit),
				new Projection(kind.name(), "", 0, 1, false, context));
		}
		return null;
	}

	public record Projection(String mechanic, String context, double opportunity, double factor, boolean consulted, String componentContext)
	{
		public Projection(String mechanic, String context, double opportunity, double factor, boolean consulted)
		{ this(mechanic, context, opportunity, factor, consulted, ""); }

		boolean current(Player actor, Creature target, boolean pvp, Skill skill)
		{
			final Creature recipient = skill != null && skill.getTargetType() == TargetType.SELF ? actor : target;
			return (!mechanic.equals("CP_RECOVERY") || actor.getCurrentCp() < actor.getMaxRecoverableCp())
				&& (!mechanic.equals("MP_RECOVERY") || actor.getCurrentMp() < actor.getMaxRecoverableMp())
				&& (context.isEmpty() || context.equals(AcademyTactics.context(actor, target, pvp, skill)))
				&& (componentContext.isEmpty() || (skill == null ? !choiceAction(actor, target, null, false).isEmpty()
					: !actor.isSkillDisabled(skill) && actor.checkDoCastConditions(skill) && skill.checkCondition(actor, recipient, false, false))
					&& componentContext.equals(componentKey(actor, recipient, skill)));
		}
	}

	public record Comparison(String key, int first, int second, int preference, boolean support)
	{
		int winner() { return preference < 0 ? first : second; }
		public AcademyKnowledge.Product product()
		{
			return key.startsWith("G@") ? AcademyKnowledge.Product.GROUP : key.startsWith("S@") ? AcademyKnowledge.Product.SEQUENCE : AcademyKnowledge.Product.CHOICE;
		}
		public List<Integer> projectedActions(int selected)
		{
			if (preference == 0 || selected != winner() || product() == AcademyKnowledge.Product.CHOICE) { return List.of(selected); }
			return List.of(selected, selected == first ? second : first);
		}

		public boolean current(Player actor, Creature target)
		{
			final Skill a = first == 0 ? null : trainingSkill(actor, first);
			final Skill b = trainingSkill(actor, second);
			if ((first != 0 && a == null) || b == null) { return false; }
			final String current = choiceKey(actor, target, a, b, support);
			return key.equals(policyKey(product(), actor, target, a, b, current))
				|| key.equals(policyKey(product(), actor, target, a, b, legacyChoiceKey(actor, target, current)));
		}
	}

	public static String policyKey(AcademyKnowledge.Product product, Player actor, Creature target, Skill a, Skill b, boolean support)
	{
		return policyKey(product, actor, target, a, b, choiceKey(actor, target, a, b, support));
	}

	private static String policyKey(AcademyKnowledge.Product product, Player actor, Creature target, Skill a, Skill b, String relation)
	{
		if (relation.isEmpty() || product == AcademyKnowledge.Product.CHOICE) { return relation; }
		if (product != AcademyKnowledge.Product.SEQUENCE && product != AcademyKnowledge.Product.GROUP) { return ""; }
		final var party = actor.getParty();
		final var members = party == null ? List.of(actor) : party.getMembers();
		if (members.size() > 9 || !members.contains(actor) || product == AcademyKnowledge.Product.GROUP && members.size() < 2) { return ""; }
		final var prefix = new StringBuilder(product == AcademyKnowledge.Product.GROUP ? "G@" : "S@");
		prefix.append(actor.getPlayerClass().getId()).append(':').append(actor.getLevel());
		final GroupStep step = product == AcademyKnowledge.Product.GROUP ? groupStep(actor, target) : null;
		boolean partner = false;
		for (Player ally : members)
		{
			if (ally == actor) { continue; }
			if (ally.isAlikeDead() || ally.getInstanceId() != actor.getInstanceId() || ally.getParty() != party) { return ""; }
			if (!partner && product == AcademyKnowledge.Product.GROUP && step == null)
			{
				if (ally.getNativeWorkOwner() == null || !ally.isInsideRadius2D(actor, 600) || !GeoEngine.getInstance().canSeeTarget(ally, target)
					|| b == null || trainingSkill(ally, b.getId()) != b || a != null && trainingSkill(ally, a.getId()) != a) { return ""; }
				partner = true;
			}
			prefix.append(':').append(ally.getPlayerClass().getId()).append(':').append(ally.getLevel());
		}
		if (step != null) { prefix.append(step.marker()); }
		return prefix.append('@').append(relation).toString();
	}

	public record GroupStep(Player performer, Creature target, Skill skill, int position, boolean healing)
	{
		public int skillId() { return skill == null ? 0 : skill.getId(); }
		public int rank() { return skill == null ? 0 : skill.getLevel(); }
		String marker() { return (healing ? ":H" : ":D") + position + ":" + skillId() + ":" + rank(); }
	}

	/** Use the ally's observed hostile target after support, or a party healer after an offensive opening. */
	public static GroupStep groupStep(Player opener, Creature openingTarget)
	{
		final Party party = opener.getParty();
		if (party == null || opener.isAlikeDead() || opener.getNativeWorkOwner() == null) { return null; }
		if (openingTarget instanceof Player patient && patient != opener && patient.getParty() == party)
		{
			return patient.getTarget() instanceof Creature enemy && validGroupEnemy(patient, enemy)
				? roleStep(opener, party, enemy, patient, false) : null;
		}
		final GroupStep heal = groupHeal(opener, openingTarget);
		return heal != null || !validGroupEnemy(opener, openingTarget) ? heal
			: roleStep(opener, party, openingTarget, opener, false);
	}

	public static GroupStep groupHeal(Player opener, Creature enemy)
	{
		final Party party = opener.getParty();
		if (party == null || opener.isAlikeDead() || opener.getNativeWorkOwner() == null || !validGroupEnemy(opener, enemy)
			|| opener.getCurrentHp() >= .65 * opener.getMaxRecoverableHp()) { return null; }
		return roleStep(opener, party, opener, null, true);
	}

	private static boolean validGroupEnemy(Player actor, Creature target)
	{
		return target != null && actor.getTarget() == target && actor.getInstanceId() == target.getInstanceId() && !target.isAlikeDead()
			&& target.isTargetable() && !target.isInvul() && (target instanceof Monster || target instanceof Player player
				&& player.getNativeWorkOwner() != null && player.getNativeWorkOwner().isCurrent() && !player.getNativeWorkOwner().sealed())
			&& damageRecipient(actor, target, target.isPlayer(), null) && GeoEngine.getInstance().canSeeTarget(actor, target);
	}

	private static GroupStep roleStep(Player opener, Party party, Creature target, Player observer, boolean healing)
	{
		final var roster = party.getMembers().stream().filter(player -> player != opener).toList();
		for (int i = 0; i < roster.size(); i++)
		{
			final Player member = roster.get(i);
			final var owner = member.getNativeWorkOwner();
			if (owner == null || !owner.isCurrent() || owner.sealed() || member.getPlayerClass() == opener.getPlayerClass()
				|| member.getParty() != party || member.isAlikeDead() || member.getInstanceId() != opener.getInstanceId()
				|| !member.isInsideRadius2D(opener, 600) || !GeoEngine.getInstance().canSeeTarget(member, opener)
				|| !healing && (observer == null || !member.isInsideRadius2D(observer, 600)
					|| !GeoEngine.getInstance().canSeeTarget(member, observer) || !validGroupEnemy(member, target))) { continue; }
			// Do not bind the group key to a healer whose scoped cast would be refused at dispatch.
			if (healing && !PhantomAreaControl131.supportsScopedCast(member)) { continue; }
			final boolean ordinaryAttack = !healing && legalFollowup(member, target, null, false);
			if (ordinaryAttack && !target.announcesMagicCastAt(null))
			{ return new GroupStep(member, target, null, i + 1, false); }
			final Skill skill = trainingSkills(member).stream()
				.filter(s -> healing ? "combat.heal".equals(PhantomSupportEffectAuthority.nativeCapability(s)) : s.isDamage() || comparativeControl(s))
				.filter(s -> legalFollowup(member, target, s, healing)
					&& (!healing || PhantomSupportEffectAuthority.partyHealUtility(0, member, opener, s, supportPvp(member, opener), null).orElse(0) > 0))
				.min(java.util.Comparator.<Skill, Boolean>comparing(s -> !healing && !comparativeControl(s)).thenComparingInt(Skill::getId)).orElse(null);
			if (skill != null || ordinaryAttack)
			{ return new GroupStep(member, target, skill, i + 1, healing); }
		}
		return null;
	}

	/** Sparse exact native context for a single component. Hostile player state is outside this projection. */
	public static String componentKey(Player actor, Creature target, Skill skill)
	{
		if (actor == null || skill != null && (trainingSkill(actor, skill.getId()) != skill || skill.blockedByStockEquipment(actor))) { return ""; }
		return componentContext(actor, actor, target, skill);
	}

	public static String npcLifeCubicComponentKey(Player actor, Skill rank, NpcSupportMagic.Route route)
	{
		final var plan = NpcSupportMagic.plan(route, actor, false);
		if (!plan.cubic() || rank == null || rank.getId() != NpcSupportMagic.LIFE_CUBIC
			|| rank.getLevel() != 1 || !NpcSupportMagic.hasActiveBuffs(actor)) { return ""; }
		return componentContext(actor, actor, actor, rank);
	}

	public static String petFoodComponentKey(Player actor, org.l2jmobius.gameserver.model.actor.instance.Pet pet, Skill rank, Item food)
	{
		if (actor == null || pet == null || pet.getOwner() != actor || actor.getSummon() != pet || !pet.isSpawned() || pet.isAlikeDead()
			|| rank == null || rank.getFeed() <= 0 || food == null || !pet.canEatFoodId(food.getId())
			|| pet.getInventory().getItemByObjectId(food.getObjectId()) != food || food.getEtcItem() == null
			|| !"PetFood".equals(food.getEtcItem().getHandlerName()) || !food.getTemplate().hasSkills()
			|| java.util.Arrays.stream(food.getTemplate().getSkills()).noneMatch(holder -> holder.getSkill() == rank)) { return ""; }
		return itemComponentKey(componentContext(actor, pet, pet, rank), food.getId());
	}

	public static String opponentComponentKey(Player observer, org.l2jmobius.gameserver.model.actor.instance.Monster source, Creature target, Skill skill)
	{
		final boolean corpse = observer != null && AcademyEffectTrace.privateOwner(observer) && source != null
			&& target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster body
			&& skill != null && skill == org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy.skill()
			&& org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy.canUse(source, body);
		final boolean healingAlly = observer != null && AcademyEffectTrace.privateOwner(observer) && source != null && skill != null
			&& target instanceof Monster ally && org.l2jmobius.gameserver.ai.AttackableAI.canHealClanMember(source, ally, skill);
		final boolean tamedAbility = target == observer && source instanceof org.l2jmobius.gameserver.model.actor.instance.TamedBeast beast
			&& beast.acceptsTrainingFrom(observer) && beast.hasTrainingAbility(skill);
		final boolean pailakaAnger = target == source && PailakaDragonPhase.supplies(observer, source, skill);
		final boolean pailakaOpening = PailakaDragonPhase.suppliesOpening(observer, source, skill)
			&& target == (skill.getId() == PailakaDragonPhase.RISE ? source : observer);
		final boolean pailakaKeg = target == source && org.l2jmobius.gameserver.model.actor.PailakaPowderKeg.supplies(observer, source, skill);
		final boolean raidPairArising = observer != null && AcademyEffectTrace.privateOwner(observer)
			&& target == source && source instanceof org.l2jmobius.gameserver.model.actor.instance.RaidBoss
			&& observer.getInstanceId() == source.getInstanceId()
			&& (source.getId() == org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition.KLODEKUS
				|| source.getId() == org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition.KLANIKUS)
			&& skill != null && skill.getId() == org.l2jmobius.gameserver.model.actor.instance.RaidPairRecovery.ARISING
			&& skill == org.l2jmobius.gameserver.model.actor.instance.RaidPairRecovery.rank();
		final boolean chamberTreasure = ChamberTreasurePhase.supplies(observer, source, skill)
			&& target == (skill.getId() == ChamberTreasurePhase.EXPLOSION ? observer : source);
		if (observer == null || source == null || target != observer && target != source && !corpse && !healingAlly || skill == null
			|| !source.isSpawned() || source.isAlikeDead()
			|| !tamedAbility && !pailakaAnger && !pailakaOpening && !pailakaKeg && !chamberTreasure && !raidPairArising
				&& !opponentRank(source, target, skill)
				&& (source.getKnownSkill(skill.getId()) != skill
				|| !org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.available(observer, source, skill))) { return ""; }
		return componentContext(observer, source, target, skill);
	}

	public static String fieldSupportComponentKey(Player observer, Creature source, Skill skill)
	{
		return observer != null && source != null && source.isSpawned() && !source.isAlikeDead()
			&& (org.l2jmobius.gameserver.model.actor.LizardmenFieldSupport.canObserve(source, skill)
				|| org.l2jmobius.gameserver.model.actor.LegendOrcFocus.supplies(source, skill))
			? componentContext(observer, source, observer, skill) : "";
	}

	public static String pailakaSupportComponentKey(Player observer, Creature source, Creature target, Skill skill)
	{
		return observer != null && AcademyEffectTrace.privateOwner(observer)
			&& org.l2jmobius.gameserver.model.actor.PailakaCastleSupport.supplies(source, skill)
			&& target == (skill.getId() == org.l2jmobius.gameserver.model.actor.PailakaCastleSupport.RAPID_SHOT ? source : observer)
			? componentContext(observer, source, target, skill) : "";
	}

	public static String zoneEfficacyComponentKey(Player owner, Skill skill, int zone)
	{
		if (!AcademyEffectTrace.privateOwner(owner) || skill == null
			|| !org.l2jmobius.gameserver.model.zone.type.SeedOfAnnihilationEfficacy.supplies(zone, skill.getId(), skill.getLevel())) { return ""; }
		final String context = componentContext(owner, owner, owner, skill);
		return context.isEmpty() ? "" : context + "@ZONE:" + zone;
	}

	public static String fixedZoneComponentKey(Player owner, Skill skill, org.l2jmobius.gameserver.model.zone.type.EffectZone zone)
	{
		if (zone == null || !zone.suppliesAcademyRank(owner, skill)) { return ""; }
		final String context = componentContext(owner, owner, owner, skill);
		return context.isEmpty() ? "" : context + "@ZONE:" + zone.getId();
	}

	public static String swampZoneComponentKey(Player observer, Monster source, Skill skill, org.l2jmobius.gameserver.model.zone.type.EffectZone zone)
	{
		if (zone == null || source == null || !source.isSpawned() || source.isAlikeDead() || !zone.suppliesAcademySwampRank(observer, source, skill)) { return ""; }
		final String context = componentContext(observer, source, source, skill);
		return context.isEmpty() ? "" : context + "@ZONE:" + zone.getId();
	}

	public static String defeatZoneComponentKey(Player owner, Monster trigger, Skill skill, org.l2jmobius.gameserver.model.zone.type.EffectZone zone)
	{
		if (zone == null || !zone.suppliesAcademyDefeatRank(owner, trigger, skill)) { return ""; }
		final String context = componentContext(owner, owner, owner, skill);
		return context.isEmpty() ? "" : context + "@ZONE:" + zone.getId();
	}

	public static String charmZoneComponentKey(Player owner, Monster charm, Skill skill, org.l2jmobius.gameserver.model.zone.type.EffectZone zone)
	{
		if (zone == null || !zone.suppliesAcademyCharmRank(owner, charm, skill)) { return ""; }
		final String context = componentContext(owner, owner, owner, skill);
		return context.isEmpty() ? "" : context + "@ZONE:" + zone.getId();
	}

	public static String fieldMoraleComponentKey(Player recipient, Skill rank)
	{
		return AcademyEffectTrace.privateOwner(recipient) && DragonValleyMorale.supplies(rank)
			? componentContext(recipient, recipient, recipient, rank) : "";
	}

	public static String maguenComponentKey(Player recipient, Creature source, Skill rank)
	{
		return AcademyEffectTrace.privateOwner(recipient) && source != null && source.isSpawned() && !source.isAlikeDead()
			&& org.l2jmobius.gameserver.model.actor.MaguenPlasma.supplies(source, rank)
			? componentContext(recipient, source, recipient, rank) : "";
	}

	private static boolean opponentRank(org.l2jmobius.gameserver.model.actor.instance.Monster source, Creature target, Skill rank)
	{
		return source.getTemplate().getSkills().get(rank.getId()) == rank && source.getKnownSkill(rank.getId()) == rank
			|| target instanceof Player && HotSpringsDisease.next(source, target, rank.getId()) == rank
			|| target == source && org.l2jmobius.gameserver.model.actor.PrimevalFeeding.predator(source.getId())
				&& org.l2jmobius.gameserver.model.actor.PrimevalFeeding.shield() == rank
			|| target == source && source instanceof org.l2jmobius.gameserver.model.actor.instance.RaidBoss
				&& (org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.suppliesCastSpeed(source.getId(), rank)
					|| org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed.supplies(source.getId(), rank)
					|| rank.getLevel() == 1 && rank.isPassive()
						&& org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.describes(source.getId(), rank.getId()));
	}

	static final String NPC_BURST_STOCK = "npcBurstStock_";

	record NpcBurst(String domain, String context, double stock)
	{
		String feature() { return context + "!" + AcademyKnowledge.NPC_BURST_FACTOR; }
	}

	record ObservedNpcBurst(double amount, AcademyKnowledge.ComponentEstimate estimate) { }

	/** Stock prediction before impact. Only a single instant native damage write can calibrate it. */
	static NpcBurst npcBurst(Player victim, Monster source, Skill rank)
	{
		if (rank == null || !rank.isDamage() || victim.isAlikeDead() || victim.isInOlympiadMode() || source.isInvisible()
			|| victim.getInstanceId() != source.getInstanceId() || !source.isSpawned() || source.isAlikeDead()
			|| (source.getKnownSkill(rank.getId()) != rank || source.getTemplate().getSkills().get(rank.getId()) != rank)
				&& !ChamberTreasurePhase.supplies(victim, source, rank))
		{ return null; }
		final var components = PhantomSkillInventory.composition(rank).components();
		if (components.isEmpty() || components.stream().skip(1).anyMatch(component ->
			component.instant() || !(component.handler().equals("DamOverTime")
				|| component.scope() == EffectScope.GENERAL && component.handler().equals("Debuff")))) { return null; }
		final var damage = components.getFirst();
		if (!damage.instant() || damage.conditional() || damage.scope() != EffectScope.GENERAL) { return null; }
		final boolean magic = damage.handler().equals("MagicalDamage");
		if (!magic && !damage.handler().equals("PhysicalDamage")) { return null; }
		final String domain = source.isRaid() ? raidChoiceDomain(victim, source) : source.getChampionType().name() + levelGap(victim, source);
		if (domain.isEmpty()) { return null; }
		final double offense = magic ? source.getMAtk(victim, rank) : source.getPAtk(victim);
		final double defense = magic ? victim.getMDef(source, rank) : Formulas.physicalDefenceForSkill(victim.getPDef(source), rank);
		final double base = PhantomTacticalDecision.plainDirectDamage(magic, offense, rank.getPower(source, victim, false, false), Math.max(1, defense));
		final double stock = magic ? base : source.calcStat(Stat.PHYSICAL_SKILL_POWER, base, null, null);
		return Double.isFinite(stock) && stock > 0 ? new NpcBurst(domain, "K@" + rank(rank) + "@NPC_BURST:" + domain, stock) : null;
	}

	/** Predict only a current hostile task with this victim among its native recipients. */
	static ObservedNpcBurst announcedNpcBurst(Player victim, Monster source, AcademyKnowledge knowledge, boolean allowStock)
	{
		final boolean canConsult = knowledge != null && knowledge.products();
		if ((!canConsult && !allowStock) || !source.isCastingNow()) { return null; }
		final var observation = source.observeNativeMagicUse(16);
		final var cast = observation.primary();
		if (cast == null || cast.status() != MagicUseTask.TargetStatus.READY || cast.disposition() != MagicUseTask.Disposition.HOSTILE
			|| !cast.targets().contains(victim))
		{ return null; }
		final var forecast = npcBurst(victim, source, cast.skill());
		if (forecast == null) { return null; }
		final var projected = projectNpcBurst(forecast, victim, source, cast.skill(), knowledge, allowStock);
		return (allowStock || projected.estimate() != null) && observation.isCurrent() ? projected : null;
	}

	static ObservedNpcBurst projectNpcBurst(NpcBurst baseline, Player victim, Monster source, Skill rank,
		AcademyKnowledge knowledge, boolean allowStock)
	{
		final var calibrated = calibratedNpcBurst(baseline, rank, knowledge);
		if (calibrated.estimate() != null || !allowStock || !AcademyEffectTrace.privateOwner(victim)) { return calibrated; }
		// Incoming damage uses the admissible upper branch as a conservative pressure estimate.
		if (Boolean.getBoolean("phantom.academy.magicDamageModel"))
		{
			final var forecast = AcademyMagicDamageLaw.forecast(source, victim, rank);
			if (forecast.isPresent()) { return new ObservedNpcBurst(forecast.get().maximum(), null); }
		}
		if (Boolean.getBoolean("phantom.academy.physicalDamageModel"))
		{
			final var maximum = AcademyPhysicalDamageLaw.maximumThreat(source, victim, rank);
			if (maximum.isPresent()) { return new ObservedNpcBurst(maximum.getAsInt(), null); }
		}
		return calibrated;
	}

	static ObservedNpcBurst calibratedNpcBurst(NpcBurst forecast, Skill rank, AcademyKnowledge knowledge)
	{
		if (knowledge != null && knowledge.products() && knowledge.hasComponentRank(rank.getId(), rank.getLevel()))
		{
			for (var estimate : knowledge.components(forecast.context()))
			{
				if (estimate.feature().equals(forecast.feature()))
				{
					return new ObservedNpcBurst(boundedAmount(forecast.stock(), forecast.stock() * estimate.change()), estimate);
				}
			}
		}
		return new ObservedNpcBurst(forecast.stock(), null);
	}

	public static boolean legalLinkedRank(Player actor, Summon summon, Skill skill)
	{
		if (actor == null || summon == null || summon != actor.getSummon() || summon.getOwner() != actor || summon.isBetrayed() || summon.isAlikeDead()
			|| summon.isPet() && (summon.asPet().isUncontrollable() || summon.getLevel() - actor.getLevel() > 20)
			|| summon instanceof org.l2jmobius.gameserver.model.actor.instance.BabyPet baby && !baby.isInSupportMode()) { return false; }
		if (summon instanceof org.l2jmobius.gameserver.model.actor.instance.Pet pet)
		{
			final var control = pet.getControlItem();
			if (control == null || control.getOwnerId() != actor.getObjectId() || control.getCount() != 1
				|| pet.getPetData() == null || control.getId() != pet.getPetData().getItemId()) { return false; }
		}
		else if (summon instanceof org.l2jmobius.gameserver.model.actor.instance.Servitor servitor)
		{
			final var learned = trainingSkill(actor, servitor.getReferenceSkill());
			if (learned == null || learned.getLevel() != servitor.getReferenceSkillRank()) { return false; }
		}
		else { return false; }
		if (skill == null) { return PhantomNativePetRolePolicy.allowAttack(actor, summon); }
		if (skill.isPassive() || skill.isGMSkill()) { return false; }
		final int rank;
		if (summon.isPet())
		{
			final var pet = org.l2jmobius.gameserver.data.xml.PetDataTable.getInstance().getPetData(summon.getId());
			if (pet == null) { return false; }
			rank = pet.getAvailableLevel(skill.getId(), summon.getLevel());
		}
		else
		{
			if (PhantomCombatLinkedScenarios.commandSkills(summon.getTemplate()).contains(skill)) { return true; }
			rank = org.l2jmobius.gameserver.data.xml.PetSkillData.getInstance().getAvailableLevel(summon, skill.getId());
		}
		return rank > 0 && rank == skill.getLevel() && org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getSkill(skill.getId(), rank) == skill;
	}

	public static String componentKey(Player actor, Summon summon, Creature target, Skill skill)
	{
		return legalLinkedRank(actor, summon, skill) ? componentContext(actor, summon, target, skill) : "";
	}

	private static String linkedState(Summon summon)
	{
		final String identity;
		final int remaining;
		if (summon instanceof org.l2jmobius.gameserver.model.actor.instance.Pet pet)
		{
			final var item = pet.getControlItem();
			if (item == null) { return ""; }
			identity = "P" + item.getId();
			remaining = poolBand(pet.getCurrentFed(), pet.getMaxFed());
		}
		else if (summon instanceof org.l2jmobius.gameserver.model.actor.instance.Servitor servitor)
		{
			identity = "S" + servitor.getReferenceSkill() + ":" + servitor.getReferenceSkillRank();
			remaining = poolBand(servitor.getLifeTimeRemaining(), servitor.getLifeTime());
		}
		else { return ""; }
		final int shots = (summon.isChargedShot(org.l2jmobius.gameserver.model.item.enums.ShotType.SOULSHOTS) ? 1 : 0)
			| (summon.isChargedShot(org.l2jmobius.gameserver.model.item.enums.ShotType.SPIRITSHOTS) ? 2 : 0)
			| (summon.isChargedShot(org.l2jmobius.gameserver.model.item.enums.ShotType.BLESSED_SPIRITSHOTS) ? 4 : 0);
		return identity + ":" + poolBand(summon.getCurrentHp(), summon.getMaxHp()) + ":" + shots + ":" + remaining
			+ (summon instanceof org.l2jmobius.gameserver.model.actor.instance.Pet pet && pet.isHungry() ? ":H" : "");
	}

	/** Calibrate the native linked attack witness against its exact actor, activation, stock rank and ordinary NPC. */
	static double linkedForecast(AcademyKnowledge knowledge, Player owner, Summon source, Creature target, Skill skill, boolean critical, double stock)
	{
		if (knowledge == null || !knowledge.products() || critical || !knowledge.hasComponentRank(skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel())
			|| !(stock > 0) || !(target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster) || target.isAlikeDead()
			|| !target.isSpawned() || target.isInvul() || owner.getTarget() != target || source.getTarget() != target || !target.isAutoAttackable(source)
			|| !source.isSpawned() || !owner.isSpawned() || !legalLinkedRank(owner, source, skill)) { return stock; }
		final String suffix;
		final double sign;
		if (skill == null)
		{
			if (source.isLockedTarget() || owner.calculateDistance3D(target) > 3000 || owner.isInsidePeaceZone(source, target)
				|| owner.isSiegeFriend(target)) { return stock; }
			suffix = "!-1:INTRINSIC:BasicAttack:HIT:HP_LOSS_UNGUARDED:TARGET";
			sign = 1;
		}
		else
		{
			if (skill.getTargetType() != TargetType.ONE || skill.isAOE() || !skill.checkCondition(source, target, false, false)) { return stock; }
			final var composition = PhantomSkillInventory.composition(skill).components();
			if (composition.size() != 1 || !composition.getFirst().instant() || composition.getFirst().conditional()
				|| composition.getFirst().kind() != PhantomTacticalCombat.Kind.MAGIC && composition.getFirst().kind() != PhantomTacticalCombat.Kind.PHYSICAL) { return stock; }
			final var part = composition.getFirst();
			suffix = "!0:" + part.scope() + ":" + part.handler() + ":INSTANT:HP:TARGET";
			sign = -1;
		}
		final String key = componentKey(owner, source, target, skill);
		for (var estimate : knowledge.components(key))
		{
			if (estimate.feature().equals(key + suffix) && sign * estimate.change() > 0)
			{ return boundedAmount(stock, sign * estimate.change()); }
		}
		return stock;
	}

	private static String componentContext(Player actor, Creature source, Creature target, Skill skill)
	{
		final boolean trapTarget = target instanceof org.l2jmobius.gameserver.model.actor.instance.Trap;
		final var trapCounter = trapTarget && skill != null ? skill.getTrapCounter() : null;
		final boolean legendFocus = org.l2jmobius.gameserver.model.actor.LegendOrcFocus.supplies(source, skill);
		final boolean aura = skill != null && (skill.getTargetType() == TargetType.AURA || skill.getTargetType() == TargetType.AURA_FRIENDLY || legendFocus
			|| skill.getTargetType() == TargetType.CORPSE_CLAN && AcademyMechanics.directResurrection(skill)
			|| trapCounter != null && trapCounter.detection());
		final Skill reachSkill = source instanceof org.l2jmobius.gameserver.model.actor.instance.Monster && skill != null && skill.isPassive() ? null : skill;
		final boolean doorWithoutCastRange = source == actor && target != null && target.isDoor()
			&& actor.getTarget() == target && skill != null && skill.getTargetType() == TargetType.UNLOCKABLE
			&& skill.getCastRange() < 0 && AcademyEffectTrace.privateOwner(actor) && skill.checkCondition(actor, target, false, false);
		if (target == null || actor.isAlikeDead() || actor.isInOlympiadMode() || actor.getInstanceId() != target.getInstanceId()
			|| source.getInstanceId() != actor.getInstanceId() || actor.getExpertiseWeaponPenalty() != 0 || source != target && (!(aura
			? source.isInsideRadius2D(target, skill.getAffectRange()) : doorWithoutCastRange || directReach(source, target, reachSkill))
				|| !GeoEngine.getInstance().canSeeTarget(source, target))) { return ""; }
		final var item = actor.getActiveWeaponInstance();
		final String gear = item == null ? "0:0" : item.getId() + ":" + item.getEnchantLevel();
		final Player targetOwner = target.isSummon() ? target.asSummon().getOwner() : target.isPlayer() ? target.asPlayer() : null;
		final boolean opponent = targetOwner != null && actor != targetOwner && (actor.getParty() == null || actor.getParty() != targetOwner.getParty());
		if (opponent && (actor.getTarget() != target || !target.isAutoAttackable(source) || source.isInsidePeaceZone(source, target)
			|| actor.isInsideZone(ZoneId.NO_PVP) || target.isInsideZone(ZoneId.NO_PVP) || skill != null && !actor.checkPvpSkill(target, skill))) { return ""; }
		final String linked = source instanceof Summon summon ? "@LINK:" + summon.getId() + ":" + summon.getLevel() + ":" + Math.round(summon.getPAtk(null))
			+ ":" + Math.round(summon.getMAtk(null, skill)) + ":" + poolBand(summon.getCurrentMp(), summon.getMaxMp()) + ":" + linkedState(summon) : "";
		final var talisman = source == actor ? equippedTalisman(actor, skill) : null;
		final String mana = talisman == null ? "" : ":TALISMAN:" + talisman.getId() + ":" + talisman.getMana();
		final String agathion = actor.getAgathionId() == 0 ? "" : ":AGATHION:" + actor.getAgathionId();
		final String raidCaster = source instanceof Monster && source.isRaid() ? raidChoiceDomain(actor, source) : "";
		if (source instanceof Monster && source.isRaid() && raidCaster.isEmpty()) { return ""; }
		final String npc = source instanceof Monster monster
			? "@NPC_CAST:" + (raidCaster.isEmpty() ? monster.getId() + ":" + monster.getLevel() + ":" + monster.getChampionType() : raidCaster)
			: org.l2jmobius.gameserver.model.actor.LizardmenFieldSupport.canObserve(source, skill)
				|| org.l2jmobius.gameserver.model.actor.MaguenPlasma.supplies(source, skill) || legendFocus
				|| org.l2jmobius.gameserver.model.actor.PailakaCastleSupport.supplies(source, skill)
				? "@NPC_CAST:" + source.getId() + ":" + source.getLevel() + ":NORMAL" : "";
		// Exact hostile status books belong only to a pair of private Academy actors.
		final String status = !opponent || AcademyEffectTrace.privateOwner(actor) && AcademyEffectTrace.privateOwner(targetOwner)
			? statusContext(source, target, skill) : "";
		final String actorKey = "K@" + (skill == null ? "0:0" : rank(skill)) + "@" + actor.getPlayerClass().getId() + ":" + actor.getLevel() + "@" + gear + ":" + formId(actor)
			+ ":" + PlayerNativeEvidence.directShotFlags(item) + ":" + Math.round(actor.getPAtk(null)) + ":" + Math.round(actor.getMAtk(null, skill))
			+ ":" + AcademyMechanics.equipmentFingerprint(actor) + mana + agathion + linked + npc + status;
		if (opponent)
		{
			return actorKey + "@PVP:UNKNOWN:" + (actor.isBehind(target) ? "REAR" : actor.isInFrontOf(target) ? "FRONT" : "SIDE")
				+ ":" + poolBand(actor.getCurrentMp(), actor.getMaxMp()) + ":" + actor.getAbnormalVisualEffects();
		}
		if (!raidCaster.isEmpty() && target == source)
		{
			return actorKey + "@NPC_RAID_SELF:" + poolBand(target.getCurrentHp(), target.getMaxHp())
				+ ":" + poolBand(actor.getCurrentMp(), actor.getMaxMp()) + ":" + actor.getAbnormalVisualEffects() + ":" + target.getAbnormalVisualEffects();
		}
		final String domain = target == actor ? "SELF" : target.isPlayer() ? "ALLY" : target.isSummon() ? "SUMMON" : trapTarget ? "TRAP"
			: target instanceof org.l2jmobius.gameserver.model.actor.instance.GrandBoss ? "EPIC"
			: target.isRaid() ? "RAID" : target.isChampion() ? target.asAttackable().getChampionType().name() : "NPC";
		final String recipient = target.isPlayer() ? Integer.toString(target.asPlayer().getPlayerClass().getId()) : Integer.toString(target.getId());
		return actorKey + "@" + domain + ":" + recipient + ":" + target.getLevel() + ":" + Math.round(target.getPDef(actor)) + ":" + Math.round(target.getMDef(actor, skill))
			+ ":" + poolBand(target.getCurrentHp(), target.getMaxHp()) + ":" + poolBand(actor.getCurrentMp(), actor.getMaxMp())
			+ ":" + actor.getAbnormalVisualEffects() + ":" + target.getAbnormalVisualEffects();
	}

	private static String statusContext(Creature source, Creature target, Skill skill)
	{
		final boolean npcProfile = NpcSupportMagic.hasActiveBuffs(source) || source != target && NpcSupportMagic.hasActiveBuffs(target);
		if (!npcProfile)
		{
			if (skill == null) { return ""; }
			final var current = target.getEffectList().getBuffInfoBySkillId(skill.getId());
			final boolean refresh = skill.isContinuous() && current != null && current.isInUse() && current.getSkill() == skill;
			if (!refresh && java.util.Arrays.stream(EffectScope.values()).map(skill::getEffects).filter(java.util.Objects::nonNull).flatMap(List::stream)
				.noneMatch(effect -> effect.getStatusSelection() != null)) { return ""; }
		}
		final var context = new StringBuilder();
		appendStatusContext(context, source);
		appendStatusContext(context, target);
		return "@STATUS:" + PhantomCombatScenarioGenerator.digest(context.toString());
	}

	private static void appendStatusContext(StringBuilder context, Creature actor)
	{
		context.append('/').append(actor.getLevel()).append(':');
		final var effects = actor.getEffectList();
		for (var entries : List.of(effects.getBuffs(), effects.getTriggered(), effects.getDances(), effects.getDebuffs(), effects.getToggles()))
		{
			context.append('|');
			for (BuffInfo info : entries)
			{
				context.append(rank(info.getSkill())).append(info.isInUse() ? '+' : '-').append(',');
			}
		}
	}

	public static org.l2jmobius.gameserver.model.item.instance.Item equippedTalisman(Player actor, Skill skill)
	{
		if (skill == null || skill.isPassive() || skill.getReferenceItemId() <= 0 || trainingSkill(actor, skill.getId()) != skill) { return null; }
		return actor.getInventory().getAllItemsByItemId(skill.getReferenceItemId()).stream().filter(item -> item.isEquipped()
			&& item.isShadowItem() && item.getTemplate().getBodyPart() == org.l2jmobius.gameserver.model.item.enums.BodyPart.DECO)
			.findFirst().orElse(null);
	}

	public static String itemComponentKey(String context, int itemId)
	{
		return context.isEmpty() || itemId <= 0 ? "" : context + "@ITEM:" + itemId;
	}

	public static String itemComponentKey(Player actor, Creature target, Skill skill, int itemId)
	{
		if (actor == null || skill == null || target == null) { return ""; }
		final var item = actor.getInventory().getItemByItemId(itemId);
		if (item == null || item.getCount() < 1 || item.getOwnerId() != actor.getObjectId() || item.getEtcItem() == null
			|| !item.getTemplate().checkCondition(actor, actor, false) || !item.getTemplate().hasSkills()
			|| java.util.Arrays.stream(item.getTemplate().getSkills()).noneMatch(h -> h != null && h.getSkill() == skill))
		{ return ""; }
		return itemComponentKey(componentContext(actor, actor, target, skill), itemId);
	}

	/** A ground pickup has its own context and cannot match an inventory consumable observation. */
	public static String groundHerbContext(Player actor, Item source, Skill skill)
	{
		if (!AcademyEffectTrace.privateOwner(actor) || source == null || skill == null || !source.isSpawned()
			|| source.getInstanceId() != actor.getInstanceId() || World.getInstance().findObject(source.getObjectId()) != source
			|| source.getEtcItem() == null || !source.getTemplate().hasExImmediateEffect() || !source.getTemplate().hasSkills()
			|| java.util.Arrays.stream(source.getTemplate().getSkills()).noneMatch(rank -> rank != null && rank.getSkill() == skill))
		{ return ""; }
		final String context = componentContext(actor, actor, actor, skill);
		return context.isEmpty() ? "" : context + "@GROUND:" + source.getId();
	}

	public static List<AcademyKnowledge.ComponentEstimate> componentPredictions(AcademyKnowledge knowledge, Player actor, Creature target, Skill skill)
	{
		if (knowledge == null || !knowledge.products() || !knowledge.hasComponentRank(skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel())
			|| actor == null || target == null || skill != null && !skill.isPassive()
			&& (actor.isSkillDisabled(skill) || !actor.checkDoCastConditions(skill) || !skill.checkCondition(actor, target, false, false)))
		{ return List.of(); }
		final String context = componentKey(actor, target, skill);
		final var exact = knowledge.components(context);
		if (context.isEmpty() || exact.stream().anyMatch(row -> row.feature().endsWith("!" + AcademyKnowledge.MP_DEBIT))) { return exact; }
		final double cost = stockCastMp(actor, target, skill, context);
		if (!(cost > 0)) { return exact; }
		final var residuals = knowledge.components(castMpContext(skill));
		if (residuals.isEmpty()) { return exact; }
		final var residual = residuals.getFirst();
		final var combined = new java.util.ArrayList<>(exact);
		combined.add(new AcademyKnowledge.ComponentEstimate(context + "!" + AcademyKnowledge.MP_DEBIT,
			-cost * (1 + residual.change()), residual.fittedBlocks(), residual.qualifiedBlocks()));
		return List.copyOf(combined);
	}

	static String castMpContext(Skill skill) { return "K@" + rank(skill) + "@CAST_MP"; }

	/** Cast debit uses the caster's current, stat-adjusted initial and final MP charge. Target defence is immaterial. */
	static double stockCastMp(Player actor, Creature target, Skill skill, String exact)
	{
		if (exact.isEmpty() || exact.contains("@PVP:") || skill == null || target.isAlikeDead()
			|| !skill.isActive() || skill.isPassive() || skill.isToggle() || skill.isChanneling() || skill.isSimultaneousCast()
			|| trainingSkill(actor, skill.getId()) != skill || skill.isGMSkill() || skill.hasNegativeEffect() && !target.isAutoAttackable(actor)
			|| actor.isSkillDisabled(skill) || !actor.checkDoCastConditions(skill) || !skill.checkCondition(actor, target, false, false))
		{ return 0; }
		final double cost = actor.getStat().getMpInitialConsume(skill) + actor.getStat().getMpConsume(skill);
		return Double.isFinite(cost) && cost > 0 && actor.getCurrentMp() >= cost ? cost : 0;
	}

	/** Pairwise utility admits cases where a scalar damage forecast is unsupported. */
	public static String choiceKey(Player actor, Creature target, Skill first, Skill second, boolean support)
	{
		if (actor == null || target == null || second == null
			|| actor.isAlikeDead() || target.isAlikeDead() || target.isInvul() || !target.isTargetable()
			|| actor.getInstanceId() != target.getInstanceId() || actor.isInOlympiadMode() || actor.getExpertiseWeaponPenalty() != 0
			|| actor.isAllSkillsDisabled() || actor.getActiveWeaponItem() == null || formId(actor) != 0)
		{ return ""; }
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(actor.getX(), actor.getY()) || !geo.hasGeo(target.getX(), target.getY()) || !geo.canSeeTarget(actor, target)) { return ""; }
		if (support)
		{
			if (first == null || !healRecipient(actor, target, first) || !healRecipient(actor, target, second)) { return ""; }
			if (maintenance(first) || maintenance(second))
			{
				if (!(target instanceof Player ally) || !maintenanceReady(actor, ally, first) || !maintenanceReady(actor, ally, second)
					|| first.getAbnormalType() == second.getAbnormalType()) { return ""; }
			}
			else if (!PhantomAreaControl131.supportsPartyHeal(first) || !PhantomAreaControl131.supportsPartyHeal(second)
				|| target.getCurrentHp() >= .9 * target.getMaxRecoverableHp()) { return ""; }
		}
		else if (!target.isAutoAttackable(actor) || (target.isPlayer() ? !damageRecipient(actor, target, true, second)
			: !(target instanceof Monster)))
		{ return ""; }
		if (!support && (aggro(first) || aggro(second)) && (!(aggro(first) && aggro(second))
			|| !(target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster) || !protectingParty(actor, monster))) { return ""; }
		final String a = choiceAction(actor, target, first, support);
		final String b = choiceAction(actor, target, second, support);
		if (a.isEmpty() || b.isEmpty() || first != null && first.getId() >= second.getId()) { return ""; }
		final var weapon = actor.getActiveWeaponItem();
		final String position = support ? actor == target ? "SELF" : "ALLY"
			: actor.isBehind(target) ? "REAR" : actor.isInFrontOf(target) ? "FRONT" : "SIDE";
		final String domain;
		if (support) { domain = (maintenance(second) ? "B" : "H") + (supportPvp(actor, target.asPlayer()) ? "PVP" : ""); }
		else if (target.isRaid() || target.isRaidMinion())
		{
			final String raid = raidChoiceDomain(actor, target);
			if (raid.isEmpty()) { return ""; }
			final Monster monster = (Monster) target;
			final Monster boss = monster.isRaidMinion() ? monster.getLeader() : monster;
			domain = raid + (boss.hasMinions() && boss.getMinionList().getSpawnedMinions().stream().anyMatch(minion ->
				minion.isSpawned() && !minion.isAlikeDead() && minion.getInstanceId() == actor.getInstanceId()) ? "G" : "S");
		}
		else { domain = target.isPlayer() ? "P" : farmDomain(actor, (Monster) target); }
		return domain + "|" + a + "|" + b + "|" + weapon.getItemType().name() + ":" + weapon.getCrystalType().name()
			+ "|" + position + "|" + (!support && target.isPlayer() ? "U" : poolBand(target.getCurrentHp(), target.getMaxHp()))
			+ ":" + poolBand(actor.getCurrentMp(), actor.getMaxMp()) + "|T0";
	}

	private static String farmDomain(Player actor, Monster target)
	{
		final var template = target.getTemplate();
		final var clans = template.getClans();
		final boolean social = clans != null && !clans.isEmpty() && template.getClanHelpRange() > 0
			&& !World.getInstance().getVisibleObjectsInRange(target, Monster.class, template.getClanHelpRange() + template.getCollisionRadius(),
				ally -> ally != target && !ally.isAlikeDead() && ally.getInstanceId() == target.getInstanceId()
					&& template.isClan(ally.getTemplate().getClans()) && (!ally.getTemplate().hasIgnoreClanNpcIds()
						|| !ally.getTemplate().getIgnoreClanNpcIds().contains(target.getId()))).isEmpty();
		final boolean guards = target.hasMinions() && target.getMinionList().getSpawnedMinions().stream().anyMatch(minion ->
			minion.isSpawned() && !minion.isAlikeDead() && minion.getInstanceId() == actor.getInstanceId());
		final var party = actor.getParty();
		final int members = party == null ? 1 : party.getMembers().size();
		return "F" + target.getChampionType().name().charAt(0) + (target.isAggressive() && template.getAggroRange() > 0 ? "A" : "P")
			+ (target.getPhysicalAttackRange() >= 120 ? "R" : "M") + (social || guards ? "G" : "S")
			+ levelGap(actor, target) + ":" + actor.getPlayerClass().getId() + ":" + actor.getLevel() + ":" + members;
	}

	private static String legacyChoiceKey(Player actor, Creature target, String key)
	{
		final int separator = key.indexOf('|');
		if (key.startsWith("F"))
		{
			if (target.isChampion()) { return "C" + target.asAttackable().getChampionType().name() + target.getId() + key.substring(separator); }
			return Math.abs(actor.getLevel() - target.getLevel()) <= 2 ? "O" + key.substring(separator) : "";
		}
		if (separator == 4 && key.startsWith("R")) { return key.substring(0, 3) + key.substring(separator); }
		return key;
	}

	private static String raidChoiceDomain(Player actor, Creature target)
	{
		if (!(target instanceof Monster monster)) { return ""; }
		final var boss = monster.isRaidMinion() ? monster.getLeader() : monster;
		if (!(boss instanceof org.l2jmobius.gameserver.model.actor.instance.RaidBoss)
			|| !boss.getTemplate().isType("RaidBoss") || boss.getInstanceId() != actor.getInstanceId()) { return ""; }
		final var party = actor.getParty();
		if (party == null || party.getMembers().stream().filter(member -> member.getInstanceId() == actor.getInstanceId()
			&& !member.isAlikeDead() && member.hasHeadlessOutboundSession() && member.getNativeWorkOwner() != null
			&& member.getNativeWorkOwner().isCurrent() && !member.getNativeWorkOwner().sealed()).count() < 6) { return ""; }
		return (monster.isRaidMinion() ? "RM" : "RB") + levelGap(actor, target);
	}

	private static String levelGap(Player actor, Creature target)
	{
		final int delta = target.getLevel() - actor.getLevel();
		return delta < -2 ? "L" : delta > 2 ? "H" : "N";
	}

	private static int poolBand(double current, double maximum)
	{
		return Math.clamp((int) (4 * current / Math.max(1, maximum)), 0, 3);
	}

	/** The caster's own recent damage and the public selected target of an authorized nearby party member. */
	public static boolean supportPvp(Player caster, Player ally)
	{
		if (caster == null || ally == null || caster.getInstanceId() != ally.getInstanceId()
			|| caster != ally && (caster.getParty() == null || caster.getParty() != ally.getParty())) { return false; }
		return !caster.recentPlayerAttackers(1).isEmpty() || visibleOpponent(caster, caster)
			|| caster != ally && caster.isInsideRadius2D(ally, 1200) && GeoEngine.getInstance().canSeeTarget(caster, ally) && visibleOpponent(caster, ally);
	}

	private static boolean visibleOpponent(Player caster, Player observer)
	{
		return observer.getTarget() instanceof Player hostile && hostile != caster && hostile != observer
			&& hostile.getInstanceId() == caster.getInstanceId() && (caster.getParty() == null || caster.getParty() != hostile.getParty())
			&& hostile.isSpawned() && !hostile.isAlikeDead() && hostile.isTargetable() && hostile.isAutoAttackable(caster)
			&& caster.isInsideRadius2D(hostile, 1200) && GeoEngine.getInstance().canSeeTarget(caster, hostile);
	}

	/** Only hostile control actions already understood by the same stock tactical beam. */
	public static boolean comparativeControl(Skill skill)
	{
		if (skill == null || !skill.hasNegativeEffect() || skill.getTargetType() != TargetType.ONE
			|| !PhantomTacticalDecision.hasSupportedProjection(skill)) { return false; }
		return PhantomSkillInventory.composition(skill).components().stream().anyMatch(c -> switch (c.kind())
		{
			case CONTROL, ROOT, INTERRUPT, DEBUFF, PERIODIC -> true;
			default -> false;
		});
	}

	public static boolean aggro(Skill skill) { return skill != null && PhantomCombatSkillSafety.supportsNpcAggro(skill, false); }

	public static boolean maintenance(Skill skill)
	{
		return skill != null && skill.getTargetType() == TargetType.ONE && skill.getAffectRange() == 0 && !skill.isAOE()
			&& "combat.buff".equals(PhantomSupportEffectAuthority.nativeCapability(skill));
	}

	public static boolean maintenanceReady(Player actor, Player ally, Skill skill)
	{
		return maintenance(skill) && actor != ally && actor.getParty() != null && actor.getParty() == ally.getParty()
			&& !ally.isAlikeDead() && !actor.isAlikeDead() && actor.getInstanceId() == ally.getInstanceId() && trainingSkill(actor, skill.getId()) == skill
			&& !actor.isSkillDisabled(skill) && !actor.isAllSkillsDisabled() && actor.checkDoCastConditions(skill) && skill.checkCondition(actor, ally, false, false)
			&& !skill.blockedByStockEquipment(actor) && directReach(actor, ally, skill) && GeoEngine.getInstance().canSeeTarget(actor, ally)
			&& PhantomSupportEffectAuthority.maintenanceAffordable(actor, skill) && PhantomSupportEffectAuthority.status(ally, skill, 0) == PhantomSupportEffectAuthority.Status.MISSING
			&& !ally.getEffectList().inspectAbnormalSlot(skill).blocked();
	}

	public static boolean maintenanceModelLoaded() { final var model = live; return model != null && model.products(); }

	/** Both alternatives have already been authorized for the same native support slot. */
	public static RoleChoice maintenanceChoice(Player actor, Player ally, List<Skill> ordered, AcademyKnowledge model)
	{
		final var stock = ordered.getFirst();
		if (model == null || !model.products() || ordered.size() > 32 || !maintenanceReady(actor, ally, stock)) { return new RoleChoice(stock, null); }
		final var relation = comparison(model, actor, ally, true, stock.getId(), id -> ordered.stream().anyMatch(s -> s.getId() == id && maintenanceReady(actor, ally, s)));
		if (relation == null || relation.product() != AcademyKnowledge.Product.CHOICE || !relation.current(actor, ally)) { return new RoleChoice(stock, null); }
		return new RoleChoice(relation.preference() == 0 ? stock : ordered.stream().filter(s -> s.getId() == relation.winner()).findFirst().orElse(stock), relation);
	}

	public static int liveMaintenanceChoice(Player actor, Player ally, List<Skill> ordered)
	{
		if (actor.getNativeWorkOwner() == null || !actor.getNativeWorkOwner().isCurrent() || actor.getNativeWorkOwner().sealed()) { return ordered.getFirst().getId(); }
		return maintenanceChoice(actor, ally, ordered, live).skill().getId();
	}

	private static boolean protectingParty(Player actor, org.l2jmobius.gameserver.model.actor.instance.Monster monster)
	{
		return actor.getParty() != null && monster.getMostHated() instanceof Player ally && ally != actor && ally.getParty() == actor.getParty()
			&& monster.hasAI() && monster.getAI().getAttackTarget() == ally && ally.getInstanceId() == actor.getInstanceId() && !ally.isAlikeDead();
	}

	public static final java.util.Comparator<Skill> AGGRO_ORDER = java.util.Comparator.<Skill>comparingInt(s -> PhantomCombatSkillSafety.supportsNpcAreaAggro(s, false) ? 0 : 1)
		.thenComparingInt(Skill::getEffectPoint).thenComparing(java.util.Comparator.comparingInt(Skill::getLevel).reversed()).thenComparingInt(Skill::getId);

	public record RoleChoice(Skill skill, Comparison comparison) { }
	public static RoleChoice aggroChoice(Player actor, org.l2jmobius.gameserver.model.actor.instance.Monster target, List<Skill> ordered, AcademyKnowledge model)
	{
		final Skill stock = ordered.getFirst();
		if (model == null || !model.products() || ordered.size() > 32 || !aggro(stock) || !protectingParty(actor, target))
		{ return new RoleChoice(stock, null); }
		final var relation = comparison(model, actor, target, false, stock.getId(), id -> ordered.stream().anyMatch(s -> s.getId() == id && aggro(s)));
		if (relation == null || relation.product() != AcademyKnowledge.Product.CHOICE || !relation.current(actor, target)) { return new RoleChoice(stock, null); }
		final Skill skill = relation.preference() == 0 ? stock : ordered.stream().filter(s -> s.getId() == relation.winner()).findFirst().orElse(stock);
		return new RoleChoice(skill, relation);
	}

	private static String choiceAction(Player actor, Creature target, Skill skill, boolean support)
	{
		if (!(support && skill != null ? healRecipient(actor, target, skill) : directReach(actor, target, skill))) { return ""; }
		if (skill == null)
		{
			final var weapon = actor.getActiveWeaponItem();
			if (support || weapon == null || actor.isAttackDisabled() || weapon.isRange() && (PhantomDirectCombat057.ammo(actor, weapon).refusal() != null
				|| actor.getCurrentMp() < PhantomDirectCombat057.rangedMp(actor, weapon))) { return ""; }
		}
		else if (trainingSkill(actor, skill.getId()) != skill || !skill.isActive() || (!support && skill.getTargetType() != TargetType.ONE)
			|| actor.isSkillDisabled(skill) || !actor.checkDoCastConditions(skill) || !skill.checkCondition(actor, target, false, false)
			|| target.isInvulAgainst(skill.getId(), skill.getLevel()) || skill.blockedByStockEquipment(actor)
			|| support && (!healRecipient(actor, target, skill) || !(PhantomAreaControl131.supportsPartyHeal(skill) || maintenance(skill)))
			|| !support && ((!skill.isDamage() && !comparativeControl(skill) && !aggro(skill)) || skill.isAOE() || skill.isChanneling() || skill.isSimultaneousCast()
				|| skill.isTransformation() || skill.isGMSkill() || skill.isSuicideAttack() || skill.getFlyType() != null
				|| !hostileSkill(actor, target, skill)
				|| PhantomPvpSkillSafety.requiresRear(skill) && actor.isInFrontOf(target)))
		{ return ""; }
		final DirectShot shot = shotMode(actor, skill, skill != null && skill.isMagic(), !support);
		return shot == null ? "" : (skill == null ? "0:0" : rank(skill)) + ":" + shot;
	}

	private static boolean hostileSkill(Player actor, Creature target, Skill skill)
	{
		final var mode = skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL;
		return target.isPlayer() ? actor.getTarget() == target && actor.checkPvpSkill(target, skill)
			&& PhantomPvpSkillSafety.supports(skill, mode, actor.isTransformed()) : PhantomCombatSkillSafety.supports(skill, mode, actor.isTransformed());
	}

	static boolean legalFollowup(Player actor, Creature target, Skill skill, boolean support)
	{
		return !actor.isAttackingOrCastingNow() && !actor.isCastingSimultaneouslyNow()
			&& actor.getQueuedSkill() == null && !actor.isAllSkillsDisabled() && target.isTargetable()
			&& !target.isInvul() && actor.getExpertiseWeaponPenalty() == 0 && formId(actor) == 0
			&& (!support || skill != null && healRecipient(actor, target, skill) && target.getCurrentHp() < .9 * target.getMaxRecoverableHp())
			&& (support || damageRecipient(actor, target, target.isPlayer(), skill))
			&& GeoEngine.getInstance().canSeeTarget(actor, target) && !choiceAction(actor, target, skill, support).isEmpty();
	}

	static Comparison comparison(AcademyKnowledge knowledge, Player actor, Creature target, boolean support,
		int incumbent, IntPredicate admitted)
	{
		if (knowledge == null) { return null; }
		final var opponents = knowledge.opponents(support, incumbent);
		if (!opponents.isEmpty()) { return indexedComparison(knowledge, actor, target, support, incumbent, admitted, opponents); }
		for (var relation : knowledge.legacyRelations())
		{
			if (relation.support() != support || incumbent != relation.first() && incumbent != relation.second()
				|| !admitted.test(relation.first()) || !admitted.test(relation.second())) { continue; }
			final var evidence = new Comparison(relation.key(), relation.first(), relation.second(), relation.preference(), support);
			if (evidence.current(actor, target)) { return evidence; }
		}
		return null;
	}

	private static Comparison indexedComparison(AcademyKnowledge knowledge, Player actor, Creature target, boolean support,
		int incumbent, IntPredicate admitted, Set<Integer> opponents)
	{
		if (actor == null || target == null || formId(actor) != 0 || !admitted.test(incumbent)
			|| knowledge.products() && opponents.size() > 32) { return null; }
		final Skill current = incumbent == 0 ? null : trainingSkill(actor, incumbent);
		if (incumbent != 0 && current == null) { return null; }
		var best = opponents.contains(0) && admitted.test(0) ? indexedRelation(knowledge, actor, target, support, incumbent, current, 0) : null;
		// Iterate the smaller of the learned candidate IDs and the actor's native book, never the generation's context rows.
		final var known = actor.getSkills();
		final var candidates = opponents.size() <= known.size() ? opponents : known.keySet();
		for (int other : candidates)
		{
			if (other == 0 || !opponents.contains(other) || !admitted.test(other)) { continue; }
			final var relation = indexedRelation(knowledge, actor, target, support, incumbent, current, other);
			// Keep the legacy lexical tie order when several exact current comparisons apply.
			if (relation != null && (best == null || relation.key().compareTo(best.key()) < 0)) { best = relation; }
		}
		return best == null ? null : new Comparison(best.key(), best.first(), best.second(), best.preference(), support);
	}

	private static AcademyKnowledge.Relation indexedRelation(AcademyKnowledge knowledge, Player actor, Creature target,
		boolean support, int incumbent, Skill current, int other)
	{
		final Skill alternative = other == 0 ? null : trainingSkill(actor, other);
		if (other != 0 && alternative == null) { return null; }
		final Skill a = incumbent < other ? current : alternative;
		final Skill b = incumbent < other ? alternative : current;
		final String key = choiceKey(actor, target, a, b, support);
		final String legacy = legacyChoiceKey(actor, target, key);
		if (!knowledge.products()) { return knowledge.relation(legacy); }
		for (String context : key.equals(legacy) ? List.of(key) : List.of(key, legacy))
		{
			if (context.isEmpty()) { continue; }
			AcademyKnowledge.Relation applicable = null;
			for (var product : List.of(AcademyKnowledge.Product.GROUP, AcademyKnowledge.Product.SEQUENCE, AcademyKnowledge.Product.CHOICE))
			{
				final var row = knowledge.relation(policyKey(product, actor, target, a, b, context));
				if (row == null) { continue; }
				if (applicable != null && row.preference() != applicable.preference()) { return null; }
				if (applicable == null) { applicable = row; }
			}
			if (applicable != null) { return applicable; }
		}
		return null;
	}

	static Map<Integer, Projection> project(Player actor, Creature target, boolean pvp, List<Action> actions, AcademyKnowledge knowledge)
	{
		return project(actor, target, pvp, actions, knowledge, _ -> true);
	}

	static Map<Integer, Projection> project(Player actor, Creature target, boolean pvp, List<Action> actions, AcademyKnowledge knowledge, IntPredicate stockForecast)
	{
		final Map<Integer, Projection> result = new HashMap<>();
		int componentQueries = 0;
		for (int i = 0; i < actions.size(); i++)
		{
			Action action = actions.get(i);
			if (knowledge != null && knowledge.products() && !stockForecast.test(action.id())) { continue; }
			String componentContext = "";
			if (knowledge != null && knowledge.products() && action.ready() && action.projectable() && action.id() >= 0)
			{
				final Skill known = action.id() == 0 ? null : trainingSkill(actor, action.id());
				if ((action.id() == 0 || known != null) && knowledge.hasComponentRank(action.id(), known == null ? 0 : known.getLevel()) && componentQueries < 12)
				{
					componentQueries++;
					final var recipient = known != null && known.getTargetType() == TargetType.SELF ? actor : target;
					final var predictions = componentPredictions(knowledge, actor, recipient, known);
					if (!predictions.isEmpty())
					{
						final var adjusted = applyComponents(actor, recipient, known, action, predictions);
						if (adjusted != action)
						{
							actions.set(i, adjusted);
							final String feature = predictions.getFirst().feature();
							componentContext = feature.substring(0, feature.indexOf('!'));
							result.put(action.id(), new Projection("COMPONENT", "", 0, 1, false, componentContext));
							continue;
						}
					}
				}
			}
			if (action.id() < 0 || !action.ready() || !action.projectable() || action.effects().size() != 1) { continue; }
			final Effect effect = action.effects().getFirst();
			final String mechanic = switch (effect.kind())
			{
				case PHYSICAL -> action.id() == 0 ? "BASIC" : "P_DAMAGE";
				case MAGIC -> "M_DAMAGE";
				default -> null;
			};
			if (mechanic == null || effect.amount() <= 0) { continue; }
			final Skill skill = action.id() == 0 ? null : trainingSkill(actor, action.id());
			if (action.id() > 0 && skill == null) { continue; }
			final String context = context(actor, target, pvp, skill);
			if (!AcademyKnowledge.publishable(mechanic, context)) { continue; }
			final double factor = knowledge == null ? 1 : knowledge.factor(mechanic, context);
			// Receipts calibrate the amount conditional on a landed impact. The stock planner retains hit probability.
			result.put(action.id(), new Projection(mechanic, context, effect.amount(), factor, knowledge != null && knowledge.contains(mechanic, context), componentContext));
			if (factor == 1) { continue; }
			final var effects = List.of(new Effect(effect.kind(), effect.amount() * factor, effect.seconds(), effect.likelihood(), effect.resourceLimit()));
			actions.set(i, new Action(action.id(), action.reuseGroup(), action.ready(), action.projectable(), action.seconds(), action.reuse(),
				action.mp(), action.hp(), action.itemPrice(), action.charges(), action.souls(), action.redundant(), effects,
				action.availableAfter(), action.maximumRange(), action.walkDestinationRange()));
		}
		return result;
	}

	private static Action applyComponents(Player actor, Creature target, Skill skill, Action stock, List<AcademyKnowledge.ComponentEstimate> predictions)
	{
		final var facts = skill == null ? List.<PhantomSkillInventory.Component>of() : PhantomSkillInventory.composition(skill).components();
		final var effects = new java.util.ArrayList<>(stock.effects());
		double mp = stock.mp(), hp = stock.hp();
		for (var row : predictions)
		{
			final String[] atom = row.feature().substring(row.feature().indexOf('!') + 1).split(":");
			final double change = row.change();
			final int ordinal = Integer.parseInt(atom[0]);
			if (ordinal < 0)
			{
				if (skill == null && atom[3].equals("TRIAL") && target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster
					&& effects.size() == 1 && effects.getFirst().kind() == PhantomTacticalCombat.Kind.PHYSICAL && !choiceAction(actor, target, null, false).isEmpty())
				{
					final var effect = effects.getFirst();
					effects.set(0, applyBasicProbability(actor, monster, effect, row, atom[4]));
					continue;
				}
				if (!atom[1].equals("INTRINSIC") || !atom[2].equals("Cast") || !atom[3].equals("DEBIT") || !atom[5].equals("OWNER") || change >= 0) { continue; }
				if (atom[4].equals("MP_COST")) { mp = Math.max(mp, boundedAmount(mp, -change)); }
				if (atom[4].equals("HP_COST")) { hp = Math.max(hp, boundedAmount(hp, -change)); }
				continue;
			}
			if (ordinal >= facts.size()) { continue; }
			final var component = facts.get(ordinal);
			if (!component.scope().name().equals(atom[1]) || !component.handler().equals(atom[2])) { continue; }
			final boolean self = target == actor || component.scope() == EffectScope.SELF;
			if (!atom[5].equals(self ? "OWNER" : "TARGET")) { continue; }
			// A tactical Effect has no ordinal. Only an unambiguous kind can be replaced safely.
			final var kind = component.kind();
			if (facts.stream().filter(c -> c.kind() == kind).count() != 1) { continue; }
			for (int i = 0; i < effects.size(); i++)
			{
				final var effect = effects.get(i);
				if (effect.kind() != kind) { continue; }
				double amount = effect.amount(), seconds = effect.seconds(), likelihood = effect.likelihood();
				final boolean duration = atom[3].equals("ATTACH") && atom[4].equals("DURATION_SECONDS") && change > 0;
				if (atom[3].equals("TRIAL") && atom[4].equals("RESIST") && !self && target.isMonster() && skill.isContinuous() && !skill.isToggle()
					&& !component.conditional() && (kind == PhantomTacticalCombat.Kind.CONTROL || kind == PhantomTacticalCombat.Kind.ROOT))
				{
					final boolean blessed = actor.isChargedShot(org.l2jmobius.gameserver.model.item.enums.ShotType.BLESSED_SPIRITSHOTS);
					final double nativeLand = stockEffectChance(actor, target, skill, blessed);
					final double stockLand = PhantomTacticalDecision.stockControlChance(skill.getActivateRate());
					if (nativeLand > 0)
					{
						final double resistance = boundedProbability(row, 1 - stockLand, 1 - nativeLand);
						likelihood = Math.clamp(effect.likelihood() * (1 - resistance) / stockLand, 0, 1);
					}
				}
				else if (duration && switch (kind) { case CONTROL, ROOT, DEFENSE, DEBUFF, PERIODIC -> true; default -> false; })
				{ seconds = Math.min(6d, boundedAmount(seconds, change)); }
				else if (atom[3].equals("INSTANT") && (kind == PhantomTacticalCombat.Kind.PHYSICAL || kind == PhantomTacticalCombat.Kind.MAGIC)
					&& !self && !target.isPlayable() && atom[4].equals("HP") && change < 0)
				{ amount = boundedAmount(amount, -change); }
				else if (atom[3].equals("TICK") && kind == PhantomTacticalCombat.Kind.PERIODIC && !self && !target.isPlayable()
					&& atom[4].equals("HP") && change < 0)
				{
					final long tickMillis = (long) component.ticks() * org.l2jmobius.gameserver.config.PlayerConfig.EFFECT_TICK_RATIO;
					if (tickMillis > 0) { amount = boundedAmount(amount, -change * 1000d / tickMillis); }
				}
				else if (self && change > 0 && atom[3].equals("INSTANT") && switch (kind)
				{
					case HEAL -> atom[4].equals("HP");
					case MP_RECOVERY -> atom[4].equals("MP");
					case CHARGE -> atom[4].equals("CHARGES");
					case SOUL -> atom[4].equals("SOULS");
					default -> false;
				})
				{
					final double bounded = boundedAmount(amount, change);
					amount = kind == PhantomTacticalCombat.Kind.CHARGE || kind == PhantomTacticalCombat.Kind.SOUL ? Math.rint(bounded) : bounded;
				}
				if (amount != effect.amount() || seconds != effect.seconds() || likelihood != effect.likelihood())
				{ effects.set(i, new Effect(kind, amount, seconds, likelihood, effect.resourceLimit())); }
				break;
			}
		}
		if (mp == stock.mp() && hp == stock.hp() && effects.equals(stock.effects())) { return stock; }
		return new Action(stock.id(), stock.reuseGroup(), stock.ready(), stock.projectable(), stock.seconds(), stock.reuse(),
			mp, hp, stock.itemPrice(), stock.charges(), stock.souls(), stock.redundant(), List.copyOf(effects),
			stock.availableAfter(), stock.maximumRange(), stock.walkDestinationRange());
	}

	private static Effect applyBasicProbability(Player actor, org.l2jmobius.gameserver.model.actor.instance.Monster target,
		Effect effect, AcademyKnowledge.ComponentEstimate row, String operation)
	{
		double amount = effect.amount(), likelihood = effect.likelihood();
		if (operation.equals("HIT"))
		{
			final double nativeHit = Math.clamp((Formulas.physicalHitChance(actor, target) + 1) / 1000d, 0, 1);
			likelihood = boundedProbability(row, likelihood, nativeHit);
		}
		else if (operation.equals("CRIT_GIVEN_HIT") && stockDamageCompatible(actor, target, null, false))
		{
			final var weapon = actor.getActiveWeaponItem();
			if (weapon == null || PhantomDirectCombat057.basicRefusal(actor, target, weapon, PhantomDirectCombat057.ammo(actor, weapon)) != null) { return effect; }
			final var shot = shotMode(actor, null, false, true);
			if (shot == null) { return effect; }
			final double nativeCrit = Math.clamp(Math.ceil(Formulas.physicalCriticalRate(actor, target)) / 1000d, 0, 1);
			final double learned = boundedProbability(row, nativeCrit, nativeCrit);
			if (learned == nativeCrit) { return effect; }
			final double normal = Math.min(target.getCurrentHp(), PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, shot, false));
			final double critical = Math.min(target.getCurrentHp(), PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, shot, true));
			final double prior = normal + (critical - normal) * nativeCrit;
			if (prior > 0 && Double.isFinite(prior) && Double.isFinite(critical))
			{ amount = boundedAmount(amount, amount * (normal + (critical - normal) * learned) / prior); }
		}
		return amount == effect.amount() && likelihood == effect.likelihood() ? effect : new Effect(effect.kind(), amount, effect.seconds(), likelihood, effect.resourceLimit());
	}

	static double boundedProbability(AcademyKnowledge.ComponentEstimate row, double stock, double nativeRate)
	{
		final var interval = row.probabilityInterval();
		if (interval == null || !Double.isFinite(nativeRate) || nativeRate < interval.lower() - 1e-12 || nativeRate > interval.upper() + 1e-12) { return stock; }
		return Math.clamp(row.change(), Math.max(0, stock - .10), Math.min(1, stock + .10));
	}

	public static String context(Player actor, Creature target, boolean pvp, Skill skill)
	{
		final int form = formId(actor);
		final var weapon = actor.getActiveWeaponItem();
		final String gear = actor.getActiveWeaponInstance() == null || weapon == null ? "UNARMED:NONE"
			: weapon.getItemType().name() + ":" + weapon.getCrystalType().name();
		final String fallback = observationContext(pvp, form);
		if (pvp && target.isPlayer() && actor != target && (actor.getParty() == null || actor.getParty() != target.asPlayer().getParty()))
		{ return fallback; }
		if (actor.getInstanceId() != target.getInstanceId() || actor.isAlikeDead() || target.isAlikeDead()
			|| !target.isTargetable() || target.isInvul() || actor.isInOlympiadMode() || actor.getExpertiseWeaponPenalty() != 0)
		{ return fallback; }
		final var geo = GeoEngine.getInstance();
		if (actor != target && (!geo.hasGeo(actor.getX(), actor.getY()) || !geo.hasGeo(target.getX(), target.getY())
			|| !geo.canSeeTarget(actor, target))) { return fallback; }
		if (skill != null && (trainingSkill(actor, skill.getId()) != skill || target.isInvulAgainst(skill.getId(), skill.getLevel())
			|| skill.blockedByStockEquipment(actor) || !skill.checkCondition(actor, target, false, false))) { return fallback; }

		final String handler = skill == null ? "" : directHandler(skill);
		final boolean heal = handler.equals("Heal") || handler.equals("HealPercent");
		final boolean magic = handler.equals("MagicalDamage");
		if (!heal && skill != null && !magic && !handler.equals("PhysicalDamage")) { return fallback; }
		final String features;
		if (heal)
		{
			if (!healRecipient(actor, target, skill) || !PhantomAreaControl131.supportsPartyHeal(skill)
				|| (!skill.isStatic() && (!unity(target.calcStat(Stat.HEAL_EFFECT, 100, null, null) / 100)
					|| skill.getItemConsumeCount() <= 0 && !unity(ClassBalanceConfig.PLAYER_HEALING_SKILL_MULTIPLIERS[actor.getPlayerClass().getId()]))))
			{ return fallback; }
			final DirectShot shot = handler.equals("HealPercent") ? DirectShot.NONE : shotMode(actor, skill, skill.isMagic(), false);
			if (shot == null) { return fallback; }
			features = "H:" + rank(skill) + ":" + skill.getTargetType().name() + ":" + gear + ":" + shot + ":"
				+ (actor.isMageClass() ? "MAGE:" : "OTHER:") + (actor == target ? "SELF" : "ALLY");
		}
		else
		{
			if (!damageRecipient(actor, target, pvp, skill) || !directReach(actor, target, skill)
				|| !stockDamageCompatible(actor, target, skill, magic)) { return fallback; }
			final DirectShot shot = shotMode(actor, skill, magic, true);
			if (shot == null) { return fallback; }
			final String action = skill == null ? "W" : (magic ? "MD:" : "PD:") + rank(skill);
			final String angle = magic ? "ANY" : actor.isBehind(target) ? "REAR" : actor.isInFrontOf(target) ? "FRONT" : "SIDE";
			final String recipient = target.isPlayer() ? target.getCurrentCp() > 0 ? "PLAYER_CP" : "PLAYER_HP" : "NPC";
			features = action + ":" + gear + ":" + shot + ":" + angle + ":" + recipient;
		}
		return (pvp ? "PVP/READY/" : "PVE/READY/") + features + ":T" + form;
	}

	public static String observationContext(boolean pvp, int form)
	{
		return (pvp ? "PVP/UNMODELED:T" : "PVE/UNMODELED:T") + form;
	}

	private static String rank(Skill skill) { return skill.getId() + ":" + skill.getLevel(); }

	/** Probability of passing the stock continuous-effect roll over the integers 0 through 99. */
	static double stockEffectChance(Creature actor, Creature target, Skill skill, boolean blessed)
	{
		return Math.clamp(Math.ceil(Formulas.trainingEffectRate(actor, target, skill, blessed)) / 100d, 0, 1);
	}

	static String directHandler(Skill skill)
	{
		final var general = skill.getEffects(EffectScope.GENERAL);
		if (general == null || general.size() != 1) { return ""; }
		for (EffectScope scope : EffectScope.values())
		{
			if (scope != EffectScope.GENERAL && skill.hasEffects(scope)) { return ""; }
		}
		final AbstractEffect effect = general.getFirst();
		return effect.isInstant() && !effect.hasAttachCondition() && effect.getClass().getPackageName().equals("handlers.skill.effects")
			? effect.getClass().getSimpleName() : "";
	}

	static boolean healRecipient(Player actor, Creature target, Skill skill)
	{
		if (!(target instanceof Player patient) || actor != patient && (actor.getParty() == null || actor.getParty() != patient.getParty()))
		{ return false; }
		return switch (skill.getTargetType())
		{
			case SELF -> actor == patient;
			case PARTY -> PhantomSupportEffectAuthority.partyHealInReach(actor, patient, skill);
			case PARTY_OTHER -> actor != patient && directReach(actor, patient, skill);
			case ONE, PARTY_MEMBER -> actor == patient || directReach(actor, patient, skill);
			default -> false;
		};
	}

	private static boolean damageRecipient(Player actor, Creature target, boolean pvp, Skill skill)
	{
		return actor != target && (pvp ? target.isPlayer() : target.isMonster()) && target.isAutoAttackable(actor)
			&& !target.isInsidePeaceZone(actor) && !actor.isInsideZone(ZoneId.NO_PVP) && !target.isInsideZone(ZoneId.NO_PVP)
			&& (!pvp || actor.getTarget() == target)
			&& (skill == null || skill.getTargetType() == TargetType.ONE && !skill.isAOE() && !skill.isChanneling()
				&& !skill.isSimultaneousCast() && skill.getFlyType() == null && (pvp ? actor.checkPvpSkill(target, skill) : !skill.isPvPOnly()));
	}

	/** Immediate reach uses the same range and template collision radii as the native AI. */
	private static boolean directReach(Creature actor, Creature target, Skill skill)
	{
		final int range = skill == null ? actor.getPhysicalAttackRange() : actor.getMagicalAttackRange(skill);
		return range >= 0 && actor.isInsideRadius2D(target, range + actor.getTemplate().getCollisionRadius() + target.getTemplate().getCollisionRadius());
	}

	private static DirectShot shotMode(Player actor, Skill skill, boolean magic, boolean offensive)
	{
		final var equipped = actor.getActiveWeaponInstance();
		final DirectShot charged = PlayerNativeEvidence.directShotMode(PlayerNativeEvidence.directShotFlags(equipped), magic);
		final var owner = actor.getNativeWorkOwner();
		if (skill == null)
		{
			if (charged != DirectShot.NONE || equipped == null || owner == null || !owner.requiresOffensiveShots()) { return charged; }
			if (actor.getInventory().getSize() > 256) { return null; }
			final var reserve = PhantomNativeShotControl.select(actor, actor.getActiveWeaponItem(), false);
			if (reserve == null) { return DirectShot.NONE; }
			final var handler = ItemHandler.getInstance().getHandler(reserve.getEtcItem());
			return handler != null && handler.getClass().getName().equals("handlers.items.SoulShots") ? DirectShot.SS : null;
		}
		if (!skill.useSpiritShot() && !skill.useSoulShot()) { return offensive && magic ? DirectShot.NONE : charged; }
		final var capture = PhantomNativeShotContext.capture(actor, skill, magic);
		final var state = capture.state();
		// A friendly cast does not run the offensive preparation hook. Do not extrapolate its prepared charge.
		return state == null || !offensive && state.preparation() != null ? null : state.mode();
	}

	/** The shared stock projection already accounts for attack and defence stats. Fence omitted native modifiers. */
	private static boolean stockDamageCompatible(Player actor, Creature target, Skill skill, boolean magic)
	{
		if (target.isRaid() || target.isRaidMinion() || target.isChampion()
			|| target.isMonster() && target.getLevel() >= NpcConfig.MIN_NPC_LEVEL_DMG_PENALTY && target.getLevel() - actor.getLevel() >= 2
			|| !unity(Formulas.calcAttributeBonus(actor, target, skill)) || !magic && !unity(Formulas.calcAttackTraitBonus(actor, target))
			|| skill != null && (skill.isMagic() != magic || !magic && (!skill.isPhysical() || !unity(actor.calcStat(Stat.PHYSICAL_SKILL_POWER, 1)))
				|| !unity(Formulas.calcGeneralTraitBonus(actor, target, skill.getTraitType(), false)))) { return false; }
		final int clazz = actor.getPlayerClass().getId();
		if (target instanceof Player opponent)
		{
			final int other = opponent.getPlayerClass().getId();
			if (magic)
			{
				return unity(actor.calcStat(Stat.PVP_MAGICAL_DMG, 1)) && unity(target.calcStat(Stat.PVP_MAGICAL_DEF, 1))
					&& unity(ClassBalanceConfig.PVP_MAGICAL_SKILL_DAMAGE_MULTIPLIERS[clazz])
					&& unity(ClassBalanceConfig.PVP_MAGICAL_SKILL_DEFENCE_MULTIPLIERS[other]);
			}
			return unity(actor.calcStat(skill == null ? Stat.PVP_PHYSICAL_DMG : Stat.PVP_PHYS_SKILL_DMG, 1))
				&& unity(target.calcStat(skill == null ? Stat.PVP_PHYSICAL_DEF : Stat.PVP_PHYS_SKILL_DEF, 1))
				&& unity(ClassBalanceConfig.PVP_PHYSICAL_SKILL_DEFENCE_MULTIPLIERS[other])
				&& unity((skill == null ? ClassBalanceConfig.PVP_PHYSICAL_ATTACK_DAMAGE_MULTIPLIERS
					: ClassBalanceConfig.PVP_PHYSICAL_SKILL_DAMAGE_MULTIPLIERS)[clazz]);
		}
		if (magic) { return unity(actor.calcStat(Stat.PVE_MAGICAL_DMG, 1)) && unity(ClassBalanceConfig.PVE_MAGICAL_SKILL_DAMAGE_MULTIPLIERS[clazz]); }
		final WeaponType type = actor.getAttackType();
		if (type == WeaponType.BOW || type == WeaponType.CROSSBOW)
		{ return unity(actor.calcStat(skill == null ? Stat.PVE_BOW_DMG : Stat.PVE_BOW_SKILL_DMG, 1)); }
		return unity(actor.calcStat(Stat.PVE_PHYSICAL_DMG, 1)) && unity((skill == null ? ClassBalanceConfig.PVE_PHYSICAL_ATTACK_DAMAGE_MULTIPLIERS
			: ClassBalanceConfig.PVE_PHYSICAL_SKILL_DAMAGE_MULTIPLIERS)[clazz]);
	}

	private static boolean unity(double value) { return Math.abs(value - 1) <= 0.000001; }

	private AcademyTactics() { }
}
