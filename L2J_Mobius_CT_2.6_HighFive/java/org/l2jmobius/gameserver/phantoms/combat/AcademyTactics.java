/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;

/** An optional immutable projection input. The stock planner retains action admission and dispatch. */
public final class AcademyTactics
{
	private static final System.Logger LOGGER = System.getLogger(AcademyTactics.class.getName());
	private static volatile AcademyKnowledge live;

	static void start(Path datapack)
	{
		start(datapack, datapack.toAbsolutePath().normalize().resolveSibling("learned").resolve("combat-academy"));
	}

	static void start(Path datapack, Path stage)
	{
		live = null;
		if (!Boolean.getBoolean("phantom.academy.consume")) { return; }
		try
		{
			final var generation = System.getProperty("phantom.academy.generation", "");
			if (!generation.matches("[0-9a-f]{64}\\.academy")) { throw new IOException("Invalid Academy generation name"); }
			live = AcademyKnowledge.load(stage.resolve(generation), AcademyKnowledge.stockPin(datapack));
		}
		catch (IOException | RuntimeException refused)
		{
			LOGGER.log(System.Logger.Level.WARNING, "Academy generation refused. Stock tactics active.", refused);
		}
	}

	static void stop() { live = null; }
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

	public record Projection(String mechanic, String context, double opportunity, double factor, boolean consulted) { }

	public record Comparison(String key, int first, int second, int preference, boolean support)
	{
		int winner() { return preference < 0 ? first : second; }

		public boolean current(Player actor, Creature target)
		{
			final Skill a = first == 0 ? null : trainingSkill(actor, first);
			final Skill b = trainingSkill(actor, second);
			return (first == 0 || a != null) && b != null && key.equals(choiceKey(actor, target, a, b, support));
		}
	}

	/** Pairwise utility admits cases where a scalar damage forecast is unsupported. */
	public static String choiceKey(Player actor, Creature target, Skill first, Skill second, boolean support)
	{
		if (actor == null || target == null || second == null || target.isRaid() || target.isRaidMinion() || target.isChampion()
			|| actor.isAlikeDead() || target.isAlikeDead() || target.isInvul() || !target.isTargetable()
			|| actor.getInstanceId() != target.getInstanceId() || actor.isInOlympiadMode() || actor.getExpertiseWeaponPenalty() != 0
			|| actor.isAllSkillsDisabled() || actor.getActiveWeaponItem() == null || formId(actor) != 0)
		{ return ""; }
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(actor.getX(), actor.getY()) || !geo.hasGeo(target.getX(), target.getY()) || !geo.canSeeTarget(actor, target)) { return ""; }
		if (support)
		{
			if (first == null || !healRecipient(actor, target, first) || !healRecipient(actor, target, second)
				|| !PhantomAreaControl131.supportsPartyHeal(first) || !PhantomAreaControl131.supportsPartyHeal(second)
				|| target.getCurrentHp() >= .9 * target.getMaxRecoverableHp()) { return ""; }
		}
		else if (!target.isMonster() || !target.isAutoAttackable(actor) || Math.abs(target.getLevel() - actor.getLevel()) > 2)
		{ return ""; }
		final String a = choiceAction(actor, target, first, support);
		final String b = choiceAction(actor, target, second, support);
		if (a.isEmpty() || b.isEmpty() || first != null && first.getId() >= second.getId()) { return ""; }
		final var weapon = actor.getActiveWeaponItem();
		final String position = support ? actor == target ? "SELF" : "ALLY"
			: actor.isBehind(target) ? "REAR" : actor.isInFrontOf(target) ? "FRONT" : "SIDE";
		return (support ? "H|" : "O|") + a + "|" + b + "|" + weapon.getItemType().name() + ":" + weapon.getCrystalType().name()
			+ "|" + position + "|" + poolBand(target.getCurrentHp(), target.getMaxHp())
			+ ":" + poolBand(actor.getCurrentMp(), actor.getMaxMp()) + "|T0";
	}

	private static int poolBand(double current, double maximum)
	{
		return Math.clamp((int) (4 * current / Math.max(1, maximum)), 0, 3);
	}

	private static String choiceAction(Player actor, Creature target, Skill skill, boolean support)
	{
		if (!directReach(actor, target, skill)) { return ""; }
		if (skill == null)
		{
			final var weapon = actor.getActiveWeaponItem();
			if (support || actor.isAttackDisabled() || weapon.isRange() && (PhantomDirectCombat057.ammo(actor, weapon).refusal() != null
				|| actor.getCurrentMp() < PhantomDirectCombat057.rangedMp(actor, weapon))) { return ""; }
		}
		else if (trainingSkill(actor, skill.getId()) != skill || !skill.isActive() || skill.getTargetType() != TargetType.ONE
			|| actor.isSkillDisabled(skill) || !actor.checkDoCastConditions(skill) || !skill.checkCondition(actor, target, false, false)
			|| target.isInvulAgainst(skill.getId(), skill.getLevel()) || skill.blockedByStockEquipment(actor)
			|| !support && (!skill.isDamage() || skill.isAOE() || skill.isChanneling() || skill.isSimultaneousCast()
				|| skill.isTransformation() || skill.isGMSkill() || skill.isSuicideAttack() || skill.getFlyType() != null
				|| PhantomPvpSkillSafety.requiresRear(skill) && actor.isInFrontOf(target)))
		{ return ""; }
		final DirectShot shot = shotMode(actor, skill, skill != null && skill.isMagic(), !support);
		return shot == null ? "" : (skill == null ? "0:0" : rank(skill)) + ":" + shot;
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
		if (actor == null || target == null || formId(actor) != 0 || !admitted.test(incumbent)) { return null; }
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
		final String key = incumbent < other ? choiceKey(actor, target, current, alternative, support)
			: choiceKey(actor, target, alternative, current, support);
		return knowledge.relation(key);
	}

	static Map<Integer, Projection> project(Player actor, Creature target, boolean pvp, List<Action> actions, AcademyKnowledge knowledge)
	{
		final Map<Integer, Projection> result = new HashMap<>();
		for (int i = 0; i < actions.size(); i++)
		{
			final Action action = actions.get(i);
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
			result.put(action.id(), new Projection(mechanic, context, effect.amount(), factor, knowledge != null && knowledge.contains(mechanic, context)));
			if (factor == 1) { continue; }
			final var effects = List.of(new Effect(effect.kind(), effect.amount() * factor, effect.seconds(), effect.likelihood(), effect.resourceLimit()));
			actions.set(i, new Action(action.id(), action.reuseGroup(), action.ready(), action.projectable(), action.seconds(), action.reuse(),
				action.mp(), action.hp(), action.itemPrice(), action.charges(), action.souls(), action.redundant(), effects,
				action.availableAfter(), action.maximumRange(), action.walkDestinationRange()));
		}
		return result;
	}

	public static String context(Player actor, Creature target, boolean pvp, Skill skill)
	{
		final int form = formId(actor);
		final var weapon = actor.getActiveWeaponItem();
		final String gear = actor.getActiveWeaponInstance() == null || weapon == null ? "UNARMED:NONE"
			: weapon.getItemType().name() + ":" + weapon.getCrystalType().name();
		final String fallback = observationContext(pvp, form);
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

	private static String directHandler(Skill skill)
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

	private static boolean healRecipient(Player actor, Creature target, Skill skill)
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
			&& (!pvp || target.asPlayer().getTransformation() == null && actor.getTarget() == target)
			&& (skill == null || skill.getTargetType() == TargetType.ONE && !skill.isAOE() && !skill.isChanneling()
				&& !skill.isSimultaneousCast() && skill.getFlyType() == null && (pvp ? actor.checkPvpSkill(target, skill) : !skill.isPvPOnly()));
	}

	/** Immediate reach uses the same range and template collision radii as the native AI. */
	private static boolean directReach(Player actor, Creature target, Skill skill)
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
