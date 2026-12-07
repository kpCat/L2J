package org.l2jmobius.gameserver.phantoms.player;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.AugmentationData;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.HennaData;
import org.l2jmobius.gameserver.data.xml.OptionData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.Henna;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.network.clientpackets.AbstractRefinePacket;

/** Extra stock loadouts in a DB-disabled private worker. The paperdoll, skills and stats belong to the real Player. */
public final class AcademyEquipment066
{
	private AcademyEquipment066() { }

	static List<Weapon> weapons(List<Weapon> legal, String profile)
	{
		final var eligible = legal.stream().filter(w -> profile.equals("special")
			? w.isEnchantable() && (w.hasSkills() || w.hasTriggeredSkills() || w.getEnchant4Skill() != null)
			: !w.isCommon() && w.getCrystalType().getLevel() >= org.l2jmobius.gameserver.model.item.type.CrystalType.C.getLevel()).toList();
		final int grade = eligible.stream().mapToInt(w -> w.getCrystalType().getLevel()).max().orElse(-1);
		return eligible.stream().filter(w -> w.getCrystalType().getLevel() == grade).toList();
	}

	/** Keep each complete stock set together; the native listener still performs the final containAll/skill checks. */
	static Map<BodyPart, Armor> armorSet(Player player, List<Armor> legal)
	{
		final var sets = ArmorSetData.getInstance();
		final var chests = legal.stream().filter(a -> a.getBodyPart() == BodyPart.CHEST || a.getBodyPart() == BodyPart.FULL_ARMOR)
			.filter(a -> (a.getItemType() == ArmorType.MAGIC) == player.getPlayerClass().isMage() && sets.isArmorSet(a.getId()))
			.sorted(Comparator.comparingInt((Armor a) -> a.getCrystalType().getLevel()).reversed().thenComparingInt(ItemTemplate::getId)).toList();
		for (var chest : chests)
		{
			final var set = sets.getSet(chest.getId());
			final var pieces = new EnumMap<BodyPart, Armor>(BodyPart.class);
			pieces.put(BodyPart.CHEST, chest);
			for (var slot : List.of(BodyPart.LEGS, BodyPart.HEAD, BodyPart.GLOVES, BodyPart.FEET))
			{
				if (slot == BodyPart.LEGS && chest.getBodyPart() == BodyPart.FULL_ARMOR) { continue; }
				legal.stream().filter(a -> a.getBodyPart() == slot && set.containItem(slot.getPaperdollSlot(), a.getId()))
					.min(Comparator.comparingInt(ItemTemplate::getId)).ifPresent(piece -> pieces.put(slot, piece));
			}
			if (set.containAll(chest.getId(), id(pieces.get(BodyPart.LEGS)), id(pieces.get(BodyPart.HEAD)),
				id(pieces.get(BodyPart.GLOVES)), id(pieces.get(BodyPart.FEET)))) { return Map.copyOf(pieces); }
		}
		throw new AcademyActors.Unsupported("NO_COMPLETE_LAWFUL_STOCK_SET");
	}

	private static int id(ItemTemplate template) { return template == null ? 0 : template.getId(); }

	private static void privateActor(Player player)
	{
		if (!DatabaseFactory.isDisabledForProcess() || !Boolean.getBoolean("phantom.academy.standalone") || player == null
			|| player.getNativeWorkOwner() == null || !player.getNativeWorkOwner().isCurrent() || !player.hasHeadlessOutboundSession())
		{ throw new IllegalStateException("ACADEMY_EQUIPMENT_REQUIRES_OWNED_OFFLINE_ACTOR"); }
	}

	/** Restore only after the ordinary refinery's checks, a real roll and both finite inventory debits. */
	static void augment(Player player)
	{
		privateActor(player);
		final var weapon = player.getActiveWeaponInstance();
		if (weapon == null) { throw new AcademyActors.Unsupported("NO_WEAPON_TO_REFINE"); }
		Refine.prepare(player, weapon);
	}

	/** Protected native admission and material pricing are shared with RequestRefine. No packet is constructed. */
	private abstract static class Refine extends AbstractRefinePacket
	{
		private static void prepare(Player actor, Item weapon)
		{
			final int stoneId = 8723; // Native level-46 ordinary Life Stone.
			final var stone = getLifeStone(stoneId);
			final var grade = weapon.getTemplate().getCrystalType();
			if (actor.getLevel() < stone.getPlayerLevel() || !isValid(actor, weapon)) { throw new AcademyActors.Unsupported("NATIVE_REFINE_ADMISSION"); }
			final int gemCount = getGemStoneCount(grade, stone.getGrade());
			final int gemId = getGemStoneId(grade);
			if (gemCount < 1 || gemId < 1) { throw new AcademyActors.Unsupported("NATIVE_REFINE_MATERIALS"); }
			final var life = AcademyActors.add(actor, stoneId, 1);
			final var gems = AcademyActors.add(actor, gemId, gemCount);
			if (!isValid(actor, weapon, life, gems)) { throw new AcademyActors.Unsupported("NATIVE_REFINE_MATERIALS"); }
			actor.getInventory().unEquipItemInBodySlot(weapon.getTemplate().getBodyPart());
			if (weapon.isEquipped()) { throw new IllegalStateException("REFINE_UNEQUIP_REFUSED"); }
			debit(actor, life, 1);
			debit(actor, gems, gemCount);
			final var augmentation = AugmentationData.getInstance().generateRandomAugmentation(stone.getLevel(), stone.getGrade(),
				weapon.getTemplate().getBodyPart(), stoneId, weapon);
			if (augmentation == null || OptionData.getInstance().getOptions(augmentation.getAugmentationId() & 0xffff) == null
				|| OptionData.getInstance().getOptions(augmentation.getAugmentationId() >>> 16) == null)
			{ throw new AcademyActors.Unsupported("UNRESOLVED_ROLLED_AUGMENTATION"); }
			try
			{
				// Item.restoreAttributes stores this object before its ordinary paperdoll listener applies the bonuses.
				final var slot = Item.class.getDeclaredField("_augmentation");
				slot.setAccessible(true);
				slot.set(weapon, augmentation);
			}
			catch (ReflectiveOperationException e) { throw new IllegalStateException("NATIVE_AUGMENT_RESTORE_CHANGED", e); }
			actor.getInventory().equipItem(weapon);
			if (actor.getActiveWeaponInstance() != weapon || weapon.getAugmentation() != augmentation)
			{ throw new IllegalStateException("NATIVE_AUGMENT_REEQUIP_REFUSED"); }
		}
	}

	/** Uses the ordinary slot/class/material constraints, then restores the private slot using the native QoL-aware recompute. */
	static void dye(Player player)
	{
		privateActor(player);
		if (player.getHennaEmptySlots() <= 0) { throw new AcademyActors.Unsupported("NO_HENNA_SLOT"); }
		final var henna = HennaData.getInstance().getHennaList(player.getPlayerClass()).stream()
			.filter(h -> h.isAllowedClass(player.getPlayerClass()) && h.getWearCount() > 0 && h.getWearFee() > 0)
			.sorted(Comparator.comparingInt(Henna::getDyeId)).findFirst().orElseThrow(() -> new AcademyActors.Unsupported("NO_NATIVE_CLASS_HENNA"));
		final var dyes = AcademyActors.add(player, henna.getDyeItemId(), henna.getWearCount());
		final var fee = AcademyActors.add(player, Inventory.ADENA_ID, henna.getWearFee());
		if (player.getAdena() < henna.getWearFee()) { throw new AcademyActors.Unsupported("NO_HENNA_FEE"); }
		debit(player, dyes, henna.getWearCount());
		debit(player, fee, henna.getWearFee());
		try
		{
			final var slotsField = Player.class.getDeclaredField("_henna");
			slotsField.setAccessible(true);
			final var slots = (Henna[]) slotsField.get(player);
			for (int i = 0; i < slots.length; i++)
			{
				if (slots[i] != null) { continue; }
				slots[i] = henna;
				final var recompute = Player.class.getDeclaredMethod("recalcHennaStats");
				recompute.setAccessible(true);
				recompute.invoke(player);
				if (player.getHenna(i + 1) != henna) { throw new IllegalStateException("HENNA_RESTORE_REFUSED"); }
				return;
			}
			throw new IllegalStateException("HENNA_SLOT_CHANGED");
		}
		catch (ReflectiveOperationException e) { throw new IllegalStateException("NATIVE_HENNA_RESTORE_CHANGED", e); }
	}

	private static void debit(Player actor, Item item, int count)
	{
		final long before = actor.getInventory().getInventoryItemCount(item.getId(), -1);
		if (actor.getInventory().destroyItem(ItemProcessType.FEE, item, count, actor, null) == null
			|| before - actor.getInventory().getInventoryItemCount(item.getId(), -1) != count)
		{ throw new IllegalStateException("NATIVE_MODIFIER_DEBIT_REFUSED"); }
	}

	public static Map<String, Double> measure(Player player)
	{
		privateActor(player);
		final var stat = player.getStat();
		final Map<String, Double> result = new java.util.TreeMap<>();
		result.put("P_ATK", player.getPAtk(null)); result.put("M_ATK", player.getMAtk(null, null));
		result.put("P_DEF", player.getPDef(null)); result.put("M_DEF", player.getMDef(null, null));
		result.put("MAX_HP", (double) player.getMaxHp()); result.put("MAX_MP", (double) player.getMaxMp());
		result.put("STR", (double) stat.getSTR()); result.put("CON", (double) stat.getCON()); result.put("DEX", (double) stat.getDEX());
		result.put("INT", (double) stat.getINT()); result.put("MEN", (double) stat.getMEN()); result.put("WIT", (double) stat.getWIT());
		return Map.copyOf(result);
	}
}
