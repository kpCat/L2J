package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;

/** Measures the same hostile spell against the equipped and empty underwear slot. */
final class AcademyMagicResistance068
{
	static final int MARKER = 3419;

	private record Sample(double resistance, int success)
	{
		static Sample read(Creature caster, Player target, Skill skill)
		{
			return new Sample(target.calcStat(Stat.MAGIC_SUCCESS_RES, 1, null, skill),
				Formulas.magicSuccessRate(caster, target, skill));
		}
	}

	private AcademyMagicResistance068() { }

	static boolean supplies(ItemTemplate item)
	{
		return item.getBodyPart() == BodyPart.UNDERWEAR
			&& item.getStatFunctionTemplates().stream().anyMatch(func -> func.getStat() == Stat.MAGIC_SUCCESS_RES);
	}

	static boolean comparable(Skill skill)
	{
		return skill != null && skill.isActive() && skill.isMagic() && skill.getPower() > 0
			&& skill.getTargetType() == TargetType.ONE && skill.hasEffectType(EffectType.MAGICAL_ATTACK)
			&& AcademyMechanics.safeForPrivateDispatch(skill);
	}

	static void observe(Map<String, Double> metrics, Creature caster, Creature target, Skill skill)
	{
		if (!(target instanceof Player defender) || caster == defender || !PlayerConfig.ALT_GAME_MAGICFAILURES
			|| !comparable(skill)) { return; }
		final var inventory = defender.getInventory();
		final int slot = Inventory.PAPERDOLL_UNDER;
		final var item = inventory.getPaperdollItem(slot);
		if (item == null || !supplies(item.getTemplate())) { return; }

		final var equipped = Sample.read(caster, defender, skill);
		final var control = new Sample[1];
		PlayerNativeWork.run(defender, List.of(caster), "ACADEMY_MAGIC_RESISTANCE_PAIR", () ->
		{
			inventory.unEquipItemInSlotAndRecord(slot);
			if (item.isEquipped()) { throw new IllegalStateException("ACADEMY_MAGIC_RESISTANCE_UNEQUIP"); }
			try { control[0] = Sample.read(caster, defender, skill); }
			finally { inventory.equipItem(item); }
		});
		if (inventory.getPaperdollItem(slot) != item || !equipped.equals(Sample.read(caster, defender, skill)))
		{ throw new IllegalStateException("ACADEMY_MAGIC_RESISTANCE_RESTORE"); }
		metrics.put("nativeMagicResistanceItem", (double) item.getId());
		metrics.put("nativeMagicResistanceControl", control[0].resistance());
		metrics.put("nativeMagicResistanceEquipped", equipped.resistance());
		metrics.put("nativeMagicSuccessControl", (double) control[0].success());
		metrics.put("nativeMagicSuccessEquipped", (double) equipped.success());
	}
}
