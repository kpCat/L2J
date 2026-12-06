package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;

/** The versioned handler boundary for exact solo utility lessons. Context legality is checked separately. */
public final class PhantomSoloUtility058
{
	public static final String MODEL = "solo-class-utility/058/1";
	public static final String POLICY = "solo-pve-utility/058/1";

	public enum Support
	{
		HEAL, DRAIN, MANA_RECOVERY, DEFENSE, STUN, ROOT, DAMAGE_STUN, DAMAGE_ROOT, STAT_DEBUFF,
		PASSIVE_STOCK_STATS, NON_ACTIVE, TOGGLE_OR_TRANSFORM, TARGET_SCOPE, CONDITIONAL_CAST,
		ITEM_COST, CHARGE_OR_SOUL, EFFECT_SCOPE, EFFECT_CONDITION, PERIODIC, SLEEP_OR_MUTE,
		DIRECT_DAMAGE, UNSUPPORTED_COMPOSITION;

		public boolean supported()
		{
			return switch (this)
			{
				case HEAL, DRAIN, MANA_RECOVERY, DEFENSE, STUN, ROOT, DAMAGE_STUN, DAMAGE_ROOT, STAT_DEBUFF -> true;
				default -> false;
			};
		}

		boolean self()
		{
			return this == HEAL || this == MANA_RECOVERY || this == DEFENSE;
		}
	}

	private PhantomSoloUtility058() { }

	public static Support inspect(Skill skill)
	{
		if (skill.isPassive()) { return Support.PASSIVE_STOCK_STATS; }
		if (skill.isToggle() || skill.isTransformation()) { return Support.TOGGLE_OR_TRANSFORM; }
		if (!skill.isActive() || skill.isChanneling() || skill.isSimultaneousCast() || skill.isSuicideAttack()
			|| skill.isHeroSkill() || skill.isGMSkill() || skill.is7Signs() || skill.getFlyType() != null || skill.getFlyRadius() != 0)
		{ return Support.NON_ACTIVE; }
		final boolean self = skill.getTargetType() == TargetType.SELF;
		if ((!self && skill.getTargetType() != TargetType.ONE) || skill.isAOE() || skill.isPvPOnly() || skill.getAffectRange() != 0)
		{ return Support.TARGET_SCOPE; }
		if (skill.getItemConsumeCount() != 0) { return Support.ITEM_COST; }
		if (skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0) { return Support.CHARGE_OR_SOUL; }
		// Stock shield and blunt requirements have a fixed equipment answer for the entire encounter.
		if (skill.hasItemCastPreconditions() || skill.hasCastPreconditions() && skill.getId() != 92 && skill.getId() != 100)
		{ return Support.CONDITIONAL_CAST; }
		final var components = PhantomSkillInventory.composition(skill).components();
		if (components.stream().anyMatch(effect -> effect.scope() != EffectScope.GENERAL
			&& (self || !skill.hasNegativeEffect() || effect.scope() != EffectScope.PVE))) { return Support.EFFECT_SCOPE; }
		if (components.stream().anyMatch(PhantomSkillInventory.Component::conditional)) { return Support.EFFECT_CONDITION; }
		if (components.stream().anyMatch(effect -> effect.ticks() > 0)) { return Support.PERIODIC; }
		final List<String> handlers = components.stream().map(PhantomSkillInventory.Component::handler).toList();
		if (handlers.stream().anyMatch(name -> name.equals("Sleep") || name.startsWith("Mute"))) { return Support.SLEEP_OR_MUTE; }
		if (handlers.stream().anyMatch(name -> name.startsWith("Focus") || name.equals("SoulEating"))) { return Support.CHARGE_OR_SOUL; }
		final boolean hostile = !self && skill.hasNegativeEffect();
		if (!hostile)
		{
			if (handlers.equals(List.of("Heal")) || handlers.equals(List.of("HealPercent"))) { return Support.HEAL; }
			if (self && (handlers.equals(List.of("ManaHeal")) || handlers.equals(List.of("ManaHealPercent"))))
			{ return Support.MANA_RECOVERY; }
			if (self && defensive(components, handlers)) { return Support.DEFENSE; }
			return Support.UNSUPPORTED_COMPOSITION;
		}
		if (handlers.equals(List.of("HpDrain"))) { return Support.DRAIN; }
		if (handlers.equals(List.of("Stun"))) { return Support.STUN; }
		if (handlers.equals(List.of("Root")) || skill.getId() == 1201 && handlers.equals(List.of("Root", "DefenceTrait")))
		{ return Support.ROOT; }
		if (handlers.equals(List.of("Debuff")) && attackDebuff(components.getFirst())) { return Support.STAT_DEBUFF; }
		if (!handlers.isEmpty() && (handlers.getFirst().equals("PhysicalDamage") || handlers.getFirst().equals("MagicalDamage")))
		{
			if (handlers.size() == 1) { return Support.DIRECT_DAMAGE; }
			if (handlers.size() == 2 && handlers.getLast().equals("Stun")) { return Support.DAMAGE_STUN; }
			if (handlers.size() == 2 && handlers.getLast().equals("Root")) { return Support.DAMAGE_ROOT; }
		}
		return Support.UNSUPPORTED_COMPOSITION;
	}

	private static boolean defensive(List<PhantomSkillInventory.Component> effects, List<String> handlers)
	{
		if (!(handlers.equals(List.of("Buff")) || handlers.equals(List.of("ImmobileBuff")))) { return false; }
		final var mods = effects.getFirst().modifiers();
		return mods.stream().anyMatch(mod -> mod.stat().equals("POWER_DEFENCE") || mod.stat().equals("MAGIC_DEFENCE"))
			&& mods.stream().allMatch(mod -> !mod.conditional() && (mod.stat().equals("POWER_DEFENCE")
				|| mod.stat().equals("MAGIC_DEFENCE") || mod.stat().equals("CANCEL_VULN")));
	}

	private static boolean attackDebuff(PhantomSkillInventory.Component effect)
	{
		return !effect.modifiers().isEmpty() && effect.modifiers().stream().allMatch(mod -> !mod.conditional()
			&& (mod.stat().equals("POWER_ATTACK") || mod.stat().equals("MAGIC_ATTACK")));
	}

	static double restored(double hp, double recoverableHp, double offer)
	{
		return hp > 0 ? recovered(hp, recoverableHp, offer) : 0;
	}

	static double recovered(double current, double cap, double offer)
	{
		return Math.max(0, Math.min(offer, cap - current));
	}

	static double drainOffer(double enemyHp, int landedDamage, double ratio)
	{
		return ratio * Math.max(0, Math.min((int) enemyHp, landedDamage));
	}

	static boolean blocksAttack(Support control, boolean inMeleeRange, boolean ranged)
	{
		return switch (control)
		{
			case STUN, DAMAGE_STUN -> true;
			case ROOT, DAMAGE_ROOT -> !inMeleeRange && !ranged;
			default -> false;
		};
	}
}
