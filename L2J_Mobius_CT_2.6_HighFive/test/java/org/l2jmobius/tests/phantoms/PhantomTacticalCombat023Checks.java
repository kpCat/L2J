/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.tests.phantoms;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.SkillDamage;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpponentObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSkillInventory;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Kind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Calibration;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.Encounter;
import org.l2jmobius.gameserver.scripting.ScriptEngine;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;

public final class PhantomTacticalCombat023Checks
{
	public static void main(String[] args) throws Exception
	{
		checkOpponentPerception();
		final var hit = action(0, true, 0.8, 0, 0, new Effect(Kind.PHYSICAL, 35, 0, 1));
		final var spell = action(10, true, 1.4, 22, 0, new Effect(Kind.MAGIC, 120, 0, 1));
		final var producer = action(11, true, 0.4, 0, 0, new Effect(Kind.CHARGE, 2, 0, 1));
		final var spender = action(12, false, 0.7, 0, 2, new Effect(Kind.PHYSICAL, 220, 0, 1));
		final var interrupt = action(13, true, 0.3, 5, 0, new Effect(Kind.CONTROL, 1, 2, 1));
		final var heal = action(14, true, 0.3, 5, 0, new Effect(Kind.HEAL, 60, 0, 1));
		check(plan(100, 0, 30, false, List.of(), hit, spell) == 0, "Overkill should conserve MP");
		check(plan(100, 0, 190, false, List.of(), hit, producer, spender) == 11, "A ready producer should unlock a better continuation");
		final var casting = new Source(12, 55, true, true, true, true, 1, 0.8);
		check(plan(48, 0, 220, false, List.of(casting), hit, spell, interrupt) == 13, "Interrupt should precede a lethal burst");
		final var root = action(15, true, 0.3, 5, 0, new Effect(Kind.ROOT, 1, 3, 1));
		check(plan(48, 0, 220, false, List.of(casting), hit, spell, root, interrupt) == 13, "Root must not replace a cast interrupt");
		final var pressure = new Source(24, 0, true, true, false, true, 1, 1);
		check(plan(18, 0, 260, false, List.of(pressure), hit, spell, heal) == 14, "Healing should beat dying in a long cast");
		final var neutral = new Source(200, 0, false, true, false, false, 0, 1);
		final var blocked = new Source(200, 0, true, false, false, false, 4, 1);
		final Scene pve = scene(50, 50, 100, false, List.of(pressure, neutral, blocked));
		final var threat = PhantomTacticalCombat.threat(pve);
		check(threat.incomingDps() == 24 && threat.attackers() == 2, "A neutral and a blocked attacker do not contribute immediate DPS");
		check(PhantomTacticalCombat.threat(scene(50, 50, 100, true, List.of(pressure))).dangerSeconds() > threat.dangerSeconds(), "Only PvP pressure should spend CP");
		final var pveInPvp = new Source(24, 0, true, true, false, true, 1, 1, false);
		check(PhantomTacticalCombat.threat(scene(50, 50, 100, true, List.of(pveInPvp))).dangerSeconds() == threat.dangerSeconds(), "NPC pressure must bypass PvP CP");
		final var timed = PhantomTacticalCombat.choose(pve, List.of(hit, spell, interrupt, heal), () -> 10, 10);
		check(timed.expansions() == 0 && timed.budgetLimited(), "Expired clock must return a bounded decision");
		checkCooldownWait();
		checkBurstAcrossSteps();
		checkFocusResourceLimits();
		checkHealingPotionTiming();
		checkQuietRest();
		checkCombatWalkUtility();
		checkAttackRenewalAdmission();
		checkCalibration();
		checkSkillDamageCalibration();
		System.out.println("TACTICAL_COMBAT_023 MODEL seed=23002301 PASS");
		if (args.length == 1) { checkCatalog(Path.of(args[0])); }
	}

	private static void checkOpponentPerception()
	{
		final var unknown = PhantomOpponentObservation.project(null, 0, 0, false, false, false, false);
		final var mage = PhantomOpponentObservation.project(PlayerClass.ARCHMAGE, 0, 4, false, false, false, false);
		final var castingMage = PhantomOpponentObservation.project(PlayerClass.ARCHMAGE, 0, 4, false, true, true, false);
		final var olderGear = PhantomOpponentObservation.project(PlayerClass.ARCHMAGE, 0, 1, false, false, false, false);
		final var equippedNovice = PhantomOpponentObservation.project(PlayerClass.FIGHTER, 7, 7, true, false, false, false);
		check(unknown.classId() == -1 && unknown.minimumLevel() < unknown.maximumLevel() && unknown.damagePerSecond() > 0
			&& unknown.confidence() < mage.confidence(), "Unknown appearance must retain a broad threat prior");
		check(mage.physicalDefense() > olderGear.physicalDefense() && castingMage.burst() > mage.burst()
			&& castingMage.damagePerSecond() > mage.damagePerSecond(), "Public armor and observed actions must affect the forecast");
		check(equippedNovice.minimumLevel() < 76 && equippedNovice.reach() > 500,
			"Visible high-grade ranged gear must not establish an exact level");
	}

	private static void checkCalibration()
	{
		final var cache = new Calibration(1);
		final var target = new Target(101, 0, 12);
		final var encounter = new Encounter(5, 9, 2, 0, target);
		final var first = new DamageReceipt(5, 9, target, 4, 1_000_000_000L, 18);
		final var next = new DamageReceipt(5, 9, target, 5, 2_000_000_000L, 56);
		check(cache.estimate(encounter, first, 20, first.observedNanos()) == 20, "First sample must retain the prior");
		final double corrected = cache.estimate(encounter, next, 20, next.observedNanos());
		check(corrected > 20 && corrected < 40, "Contiguous own damage should only partially correct the prior");
		check(cache.estimate(encounter, next, 20, next.observedNanos()) == corrected, "A duplicate must not increase confidence");
		final var foreign = new DamageReceipt(6, 9, target, 6, 2_200_000_000L, 1000);
		check(cache.estimate(encounter, foreign, 20, foreign.observedNanos()) == corrected, "Foreign damage must not influence the estimate");
		final var newer = new Encounter(5, 10, 2, 0, target);
		check(cache.estimate(newer, next, 20, next.observedNanos()) == 20, "Prior owner evidence must not cross an epoch");
	}

	private static void checkCooldownWait()
	{
		final var hit = action(0, true, 1.3, 0, 0, new Effect(Kind.PHYSICAL, 35, 0, 1));
		final var fastHit = action(0, true, 0.9, 0, 0, new Effect(Kind.PHYSICAL, 35, 0, 1));
		final var spell = new Action(16, 16, false, true, 0.5, 2, 5, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.MAGIC, 240, 0, 1)), 0.4);
		final var wait = action(-1, true, 0.4, 0, 0, new Effect(Kind.WAIT, 0, 0, 1));
		check(plan(100, 0, 200, false, List.of(), hit, spell, wait) == -1, "A quiet short cooldown can unlock a preferable cast");
		check(plan(100, 0, 200, false, List.of(), fastHit, spell, wait) == 0, "A fast hit can fill the cooldown with useful progress");
		check(plan(100, 0, 30, false, List.of(), hit, spell, wait) == 0, "Normal finishing hit should beat waiting for overkill");
		check(plan(100, 0, 200, false, List.of(), hit, spell) != 16, "A projected spell is not legal before the cooldown actually ends");
		final var quietTarget = scene(100, 0, 200, false, List.of(new Source(2, 0, false, true, false, true, 1, 0.8)));
		check(PhantomTacticalCombat.mayWaitForReuse(quietTarget, false), "A neutral current target should permit a short wait");
		check(!PhantomTacticalCombat.mayWaitForReuse(quietTarget, true), "A secondary native attacker must preempt waiting before its first HP write");
	}

	private static void checkBurstAcrossSteps()
	{
		final var hit = new Action(0, 0, true, true, 0.35, 0.35, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.PHYSICAL, 35, 0, 1)));
		final var heal = action(17, true, 0.25, 0, 0, new Effect(Kind.HEAL, 25, 0, 1));
		final var primary = new Source(0, 1, true, true, true, true, 0, 1);
		final var secondary = new Source(0, 44, true, true, true, false, 0, 1);
		check(plan(25, 0, 60, false, List.of(primary), hit, heal) == 0, "A survivable cast should not delay a useful hit");
		check(plan(25, 0, 60, false, List.of(primary, secondary), hit, heal) == 17,
			"Two short actions must not skip the secondary caster's burst");
	}

	private static void checkFocusResourceLimits()
	{
		final var hit = action(0, true, 0.8, 0, 0, new Effect(Kind.PHYSICAL, 35, 0, 1));
		final var focus = new Action(8, 8, true, true, 0.3, 0.3, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.CHARGE, 1, 0, 1, 1)));
		final var chargedAttack = action(9, false, 0.4, 0, 2, new Effect(Kind.PHYSICAL, 210, 0, 1));
		check(plan(100, 0, 190, false, List.of(), focus, chargedAttack, hit) == 0,
			"Repeated Focus must not exceed the learned rank cap");
		final var soulFocus = action(502, true, 0.3, 0, 0, new Effect(Kind.SOUL, 5, 0, 1, 40));
		final var soulAttack = new Action(503, 503, false, true, 0.4, 1, 0, 0, 0, 0, 5, false,
			List.of(new Effect(Kind.PHYSICAL, 210, 0, 1)));
		check(plan(100, 0, 190, false, List.of(), soulFocus, soulAttack, hit) == 502,
			"A supported soul producer should unlock the exact resource cost");
		final var full = new Scene(100, 100, 0, 50, 50, 2, 40, 190, 190, 0, false, false, List.of());
		check(PhantomTacticalCombat.choose(full, List.of(focus, soulFocus), () -> 0, 1).first() == null,
			"Full resource producers cannot be used as an implicit wait");
		check(!soulFocus.usefulAtResources(0, 21, 21) && soulFocus.usefulAtResources(0, 20, 21),
			"A lower live soul cap must preclude an HP-consuming native no-op");
		final var mixed = new Action(504, 504, true, true, 0.3, 1, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.CHARGE, 1, 0, 1, 1), new Effect(Kind.PHYSICAL, 210, 0, 1)));
		check(PhantomTacticalCombat.choose(full, List.of(focus, soulFocus, mixed), () -> 0, 1).first() == mixed,
			"A capped resource effect must not hide the independent damage of a mixed action");
	}

	private static void checkHealingPotionTiming()
	{
		final var hit = action(0, true, 1.1, 0, 0, new Effect(Kind.PHYSICAL, 38, 0, 1));
		final var potion = new Action(-2, -2, true, true, 0.15, 10, 0, 0, 0.04, 0, 0, false,
			List.of(new Effect(Kind.HEAL_OVER_TIME, 80, 3, 1)));
		final var quickHeal = action(19, true, 0.3, 5, 0, new Effect(Kind.HEAL, 35, 0, 1));
		final var steady = new Source(6, 0, true, true, false, true, 0, 1);
		check(plan(26, 0, 450, false, List.of(steady), hit, potion) == -2,
			"Survivable pressure should leave time for a useful owned potion");
		final var imminent = new Source(6, 40, true, true, true, true, 0, 1);
		check(plan(26, 0, 450, false, List.of(imminent), hit, potion, quickHeal) == 19,
			"A delayed potion must not replace a heal needed before burst");
		check(plan(26, 0, 450, false, List.of(imminent), hit, potion) == 0,
			"A short potion prefix must not be chosen when its first tick cannot arrive alive");
		check(plan(26, 100, 450, true, List.of(imminent), hit, potion) == -2,
			"Eligible PvP damage must spend CP before ruling out a potion");
		final var npcBurst = new Source(6, 40, true, true, true, true, 0, 1, false);
		check(plan(26, 100, 450, true, List.of(npcBurst), hit, potion) == 0,
			"NPC damage must preclude the same potion when it bypasses CP");
		check(plan(60, 0, 25, false, List.of(), hit, potion) == 0,
			"A ready finishing blow should conserve the potion");
	}

	private static void checkQuietRest()
	{
		final var hit = action(0, true, 0.7, 0, 0, new Effect(Kind.PHYSICAL, 25, 0, 1));
		final var rest = new Action(-3, -3, true, false, 5.5, 5.5, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.REST, 6, 0, 1), new Effect(Kind.MP_RECOVERY, 7, 0, 1)));
		final var nextSpell = action(33, false, 0.8, 9, 0, new Effect(Kind.MAGIC, 80, 0, 1));
		final var neutral = new Source(60, 0, false, true, false, true, 0, 1);
		final var quiet = new Scene(78, 100, 0, 4, 50, 0, 0, 500, 500, 0, false, false, List.of(neutral));
		check(PhantomTacticalCombat.choose(quiet, List.of(hit, rest, nextSpell), () -> 0, 1).first() == rest,
			"Quiet rest can recover a depleted reserve before starting an expensive fight");
		final var oneCast = new Scene(78, 100, 0, 15, 50, 0, 0, 500, 500, 0, false, false, List.of(neutral));
		final var readySpell = action(33, true, 0.8, 9, 0, new Effect(Kind.MAGIC, 80, 0, 1));
		check(PhantomTacticalCombat.choose(oneCast, List.of(hit, rest, readySpell), () -> 0, 1).first() == rest,
			"Ordinary admission can permit one cast while recovery would build the reserve for a long fight");
		final var ready = new Scene(78, 100, 0, 50, 50, 0, 0, 500, 500, 0, false, false, List.of());
		check(PhantomTacticalCombat.choose(ready, List.of(hit, rest), () -> 0, 1).first() == hit,
			"Full MP should not manufacture a rest reward");
		final var attacker = new Source(1, 0, true, true, false, true, 0, 1);
		final var threatened = new Scene(78, 100, 0, 4, 50, 0, 0, 500, 500, 0, false, false, List.of(attacker));
		check(PhantomTacticalCombat.choose(threatened, List.of(hit, rest), () -> 0, 1).first() == hit,
			"An actually engaged attacker must reject optional seated recovery");
	}

	private static void checkCombatWalkUtility()
	{
		final var danger = new Source(28, 0, true, true, false, true, 0, 1, false);
		final var escape = Action.walk(-5, Kind.RETREAT, true, 0.7, 1.4, 500);
		final var slow = action(40, true, 1.2, 0, 0, new Effect(Kind.PHYSICAL, 100, 0, 1));
		check(plan(25, 0, 350, false, List.of(danger), slow, escape) == -5,
			"Surveyed retreat can beat a fatal attack without promising a completed escape");
		final var blocked = Action.walk(-5, Kind.RETREAT, false, 0.7, 1.4, 500);
		check(plan(25, 0, 350, false, List.of(danger), slow, blocked) == 40,
			"A walk without a native route cannot be the first action");
		final var finisher = action(41, true, 0.3, 0, 0, new Effect(Kind.PHYSICAL, 60, 0, 1));
		check(plan(25, 0, 35, false, List.of(danger), finisher, escape) == 41,
			"A safe finishing hit should beat paying for withdrawal");
		final var root = action(42, true, 0.25, 1, 0, new Effect(Kind.ROOT, 1, 2, 1));
		final var space = Action.walk(-4, Kind.MOVE, true, 0.85, 1.35, 300);
		final var ranged = new Action(43, 43, true, true, 0.95, 1, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.MAGIC, 220, 0, 1)), 0, 600, 0);
		final var tooShort = new Action(44, 44, true, true, 0.95, 1, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.PHYSICAL, 400, 0, 1)), 0, 70, 0);
		final var chain = PhantomTacticalCombat.choose(scene(22, 0, 350, false, List.of(danger)), List.of(root, space, ranged, tooShort), () -> 0, 1);
		check(chain.projectedActions().equals(List.of(42, -4, 43)),
			"Root can make a legal backstep survivable before ranged damage");
		final var archer = new Source(28, 0, true, true, false, true, 0, 1, true, false);
		final var versusBow = PhantomTacticalCombat.choose(scene(22, 0, 350, true, List.of(archer)), List.of(root, space, ranged), () -> 0, 1);
		check(!versusBow.projectedActions().contains(-4), "Root and spacing must not manufacture protection from a ranged attack");
	}

	private static void checkAttackRenewalAdmission()
	{
		final var releases = new AtomicInteger();
		final var attacks = new AtomicInteger();
		final var checked = new AtomicInteger();
		AutoPlayTaskManager.submitOrdinaryAttackRenewal(null, () -> checked.incrementAndGet() > 0, attacks::incrementAndGet);
		check(checked.get() == 0 && attacks.get() == 0, "Pausing the FARM writer must defer attack renewal");
		AutoPlayTaskManager.submitOrdinaryAttackRenewal(releases::incrementAndGet, () -> false, attacks::incrementAndGet);
		check(releases.get() == 1 && attacks.get() == 0, "An obsolete or rejected turn must release the writer without an attack");
		AutoPlayTaskManager.submitOrdinaryAttackRenewal(releases::incrementAndGet, () -> true, attacks::incrementAndGet);
		check(releases.get() == 2 && attacks.get() == 1, "An allowed turn must publish native renewal exactly once");
		final var captured = new Target(10, 0, 7);
		check(PhantomVisibleAutoPlay.capturedYieldActive(captured, captured, 9, 10),
			"The captured live spawn may finish under the existing completion lease");
		check(!PhantomVisibleAutoPlay.capturedYieldActive(captured, new Target(10, 0, 8), 9, 10)
			&& !PhantomVisibleAutoPlay.capturedYieldActive(captured, captured, 10, 10),
			"Respawn and expiry must revoke captured attack renewal");
	}

	private static void checkCatalog(Path game) throws Exception
	{
		ServerConfig.DATAPACK_ROOT = game.toFile();
		ServerConfig.SCRIPT_ROOT = game.resolve("data/scripts").toFile();
		PlayerConfig.load();
		ScriptEngine.getInstance().executeScript(ScriptEngine.EFFECT_MASTER_HANDLER_FILE);
		final var catalog = SkillData.getInstance();
		final var nativeTick = org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend.healingPotionTick(catalog.getSkill(2037, 1));
		check(nativeTick != null && nativeTick.delay() > 0 && nativeTick.hp() == 50 * nativeTick.delay(),
			"The ordinary Greater Healing Potion's first tick must come from its loaded native effect");
		check(org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend.healingPotionTick(catalog.getSkill(2038, 1)) == null,
			"An instant native potion must not be treated as a periodic candidate");
		final var shadowStep = catalog.getSkill(821, 1);
		check(shadowStep != null && PhantomSkillInventory.composition(shadowStep).components().stream().anyMatch(effect -> effect.kind() == Kind.MOVE)
			&& !PhantomTacticalDecision.hasSupportedProjection(shadowStep), "Mixed control must not admit an unaudited native teleport");
		final var sonicFocus = catalog.getSkill(8, 3);
		final var focusSouls = catalog.getSkill(502, 5);
		final var enchantedFocusSouls = catalog.getSkill(502, 101);
		check(PhantomSkillInventory.composition(sonicFocus).components().getFirst().focusChargeParameter() == 3,
			"Sonic Focus must expose the rank's cap, with one charge per cast");
		check(PhantomTacticalDecision.selfSkill(focusSouls) && PhantomTacticalDecision.selfSkill(enchantedFocusSouls)
			&& PhantomSkillInventory.composition(focusSouls).components().getFirst().focusChargeParameter() == 5
			&& PhantomSkillInventory.composition(enchantedFocusSouls).components().getFirst().focusChargeParameter() == 6,
			"Focus Souls must preserve the native learned and enchanted gain values");
		final var ranks = new HashSet<org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef>();
		final var coverage = new EnumMap<Kind, Integer>(Kind.class);
		int exact = 0, mixed = 0, passive = 0;
		for (int id : PhantomSkillInventory.classIds())
		{
			for (var entry : PhantomSkillInventory.theoretical(id))
			{
				if (!ranks.add(entry.skill())) { continue; }
				final var skill = catalog.getSkill(entry.skill().skillId(), entry.skill().skillLevel());
				if (skill == null || skill.getId() != entry.skill().skillId() || skill.getLevel() != entry.skill().skillLevel()) { continue; }
				final var composition = PhantomSkillInventory.composition(skill);
				check(composition.rank().equals(entry.skill()), "The descriptor lost the exact native rank");
				check(composition == PhantomSkillInventory.composition(skill), "One native definition should reuse one descriptor");
				exact++;
				if (composition.components().size() > 1) { mixed++; }
				if (composition.passive()) { passive++; }
				composition.components().forEach(effect -> coverage.merge(effect.kind(), 1, Integer::sum));
			}
		}
		check(exact > 500 && mixed > 0 && passive > 0, "Missing loaded stock effects or class ranks");
		check(coverage.containsKey(Kind.DRAIN) && coverage.containsKey(Kind.CONTROL) && coverage.containsKey(Kind.UNKNOWN), "Mixed and unsupported facts must be visible");
		System.out.println("TACTICAL_COMBAT_023 NATIVE_CATALOG exact=" + exact + " mixed=" + mixed + " passive=" + passive + " effects=" + coverage);
	}

	private static void checkSkillDamageCalibration()
	{
		final var target = new Target(101, 0, 12);
		final var encounter = new Encounter(5, 9, 2, 0, target);
		final var evidence = new PlayerNativeEvidence(5, 9);
		final var source = new SkillDamage(1177, 101, 2, 0, 702);
		final var impact = new PlayerNativeEvidence.SkillImpact(5, 9, target, source);
		check(impact.sourceFor(5, 9, target, 1177, 101) == source, "The native caster and original target must carry the exact skill rank");
		check(impact.sourceFor(6, 9, target, 1177, 101) == null, "A reflected write using a shared rank must not be attributed to the defender");
		final var cache = new Calibration(4);
		evidence.damage(target, 120, source, 1_000_000_000L);
		final DamageReceipt receipt = evidence.lastDamage();
		check(receipt.skill().equals(source), "Native evidence must retain the exact enchanted rank and weapon");
		final double corrected = cache.skillMultiplier(encounter, 20545, 1177, 101, 702, 80, receipt, 1_000_000_000L);
		check(corrected > 1 && corrected < 1.5, "One known write must produce a bounded correction");
		check(cache.skillMultiplier(encounter, 20545, 1177, 101, 702, 80, receipt, 1_000_000_000L) == corrected, "Repeated reading must not count twice");
		check(cache.skillMultiplier(encounter, 20545, 1177, 1, 702, 80, receipt, 1_000_000_000L) == 1, "Base rank must not inherit enchanted evidence");
		check(cache.skillMultiplier(encounter, 20545, 1177, 101, 703, 80, receipt, 1_000_000_000L) == 1, "Equipment change must start with its own prior");
		final var replacement = new Encounter(5, 10, 2, 0, target);
		check(cache.skillMultiplier(replacement, 20545, 1177, 101, 702, 80, receipt, 1_000_000_000L) == 1, "A stale owner's observation must be rejected");
		final var otherTarget = new Encounter(5, 9, 2, 0, new Target(102, 0, 13));
		check(new Calibration(4).skillMultiplier(otherTarget, 20545, 1177, 101, 702, 80, receipt, 1_000_000_000L) == 1, "A foreign spawn must not contribute a new sample");
		evidence.damage(target, 100, 2_000_000_000L);
		check(evidence.lastDamage().skill() == null, "Unattributed damage must remain unknown");
	}

	private static Scene scene(double hp, double cp, double targetHp, boolean pvp, List<Source> sources)
	{
		return new Scene(hp, 100, cp, 50, 50, 0, 0, targetHp, targetHp, 0, pvp, false, sources);
	}

	private static int plan(double hp, double cp, double targetHp, boolean pvp, List<Source> sources, Action... actions)
	{
		final var choice = PhantomTacticalCombat.choose(scene(hp, cp, targetHp, pvp, sources), List.of(actions), () -> 0, 1);
		check(choice.first() != null && choice.expansions() <= PhantomTacticalCombat.MAX_EXPANSIONS, "Missing first action or excessive search");
		return choice.first().id();
	}

	private static Action action(int id, boolean ready, double seconds, double mp, int charges, Effect effect)
	{
		return new Action(id, id, ready, true, seconds, 1, mp, 0, 0, charges, 0, false, List.of(effect));
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
