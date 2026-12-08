package org.l2jmobius.gameserver.phantoms.player;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.AugmentationData;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.EnchantItemData;
import org.l2jmobius.gameserver.data.xml.HennaData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.OptionData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Henna;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.network.clientpackets.AbstractRefinePacket;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Gear;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Attribute;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Shot;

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

	public static boolean candidate(ItemTemplate template)
	{
		return template != null && template.isEquipable() && !template.isForNpc()
			&& !template.isHeroItem() && !template.isQuestItem() && !template.isPetItem()
			&& template.getTime() == -1 && template.getDuration() <= 0
			&& (template instanceof Armor || template instanceof Weapon weapon && !weapon.isForceEquip() && weapon.isAttackWeapon()
				&& weapon.getItemType() != WeaponType.FISHINGROD);
	}

	private static boolean classEquipment(Player player, ItemTemplate item)
	{
		final boolean kamael = player.getRace() == Race.KAMAEL;
		if (item instanceof Weapon weapon)
		{
			return kamael ? weapon.getItemType() != WeaponType.NONE
				: weapon.getItemType() != WeaponType.RAPIER && weapon.getItemType() != WeaponType.CROSSBOW
					&& weapon.getItemType() != WeaponType.ANCIENTSWORD;
		}
		return !kamael || item.getItemType() != ArmorType.HEAVY && item.getItemType() != ArmorType.MAGIC;
	}

	static void exact(Player player, Gear gear, WeaponType required)
	{
		privateActor(player);
		final var data = ItemData.getInstance();
		final var equipped = new java.util.ArrayList<Item>();
		for (var piece : gear.pieces())
		{
			final var template = data.getTemplate(piece.id());
			if (!candidate(template) || !classEquipment(player, template) || !template.checkCondition(player, player, false))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_GEAR_CONDITION:" + piece.id()); }
			if (!enchantReachable(template, piece.enchant()))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_ENCHANT_UNREACHABLE:" + piece.id() + "/" + piece.enchant()); }
			if (template.getBodyPart() == BodyPart.DECO && player.getInventory().getTalismanSlots() == 0)
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_TALISMAN_SLOT:" + piece.id()); }
			final var item = AcademyActors.add(player, piece.id(), 1);
			item.setEnchantLevel(piece.enchant());
			attributes(item, piece.attributes());
			player.getInventory().equipItem(item);
			equipped.add(item);
		}
		if (equipped.stream().anyMatch(i -> !i.isEquipped()))
		{ throw new AcademyActors.Unsupported("EXACT_STOCK_PAPERDOLL_CONFLICT"); }
		for (int dyeId : gear.dyes()) { dye(player, dyeId); }
		final var weapon = player.getActiveWeaponInstance() != null ? player.getActiveWeaponItem() : null;
		if (required != null && required != (weapon == null ? WeaponType.NONE : weapon.getItemType()))
		{ throw new AcademyActors.Unsupported("EXACT_STOCK_WEAPON_CONDITION"); }
		for (var supply : gear.supplies())
		{
			final var template = data.getTemplate(supply.id());
			if (!(template instanceof EtcItem item) || !supplyAllowed(player, weapon, item))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_SUPPLY_CONDITION:" + supply.id()); }
			AcademyActors.add(player, supply.id(), supply.count());
		}
		if (gear.shot() != Shot.NONE && gear.shots() > 0)
		{
			final int shot = shotItem(gear.shot(), weapon == null ? CrystalType.NONE : weapon.getCrystalTypePlus());
			AcademyActors.add(player, shot, gear.shots());
			player.addAutoSoulShot(shot);
			if (!player.getAutoSoulShot().contains(shot)) { throw new AcademyActors.Unsupported("EXACT_STOCK_AUTO_SHOT_REFUSED"); }
		}
	}

	private static void attributes(Item item, List<Attribute> attributes)
	{
		if (attributes.isEmpty()) { return; }
		if (!item.isElementable() || !item.isWeapon() && !item.isArmor() || item.getTemplate().getElementals() != null
			|| item.isWeapon() && attributes.size() != 1) { throw new AcademyActors.Unsupported("EXACT_STOCK_ELEMENT_ADMISSION"); }
		final var seen = new java.util.HashSet<Byte>();
		for (var attribute : attributes)
		{
			final byte stone = Elementals.getItemElement(attribute.stone());
			final int level = Elementals.getMaxElementLevel(attribute.stone());
			final int[] limits = item.isWeapon() ? Elementals.WEAPON_VALUES : Elementals.ARMOR_VALUES;
			if (stone == Elementals.NONE || level < 0 || level >= limits.length)
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_ELEMENT_STONE:" + attribute.stone()); }
			final byte applied = item.isWeapon() ? stone : Elementals.getOppositeElement(stone);
			final int first = item.isWeapon() ? Elementals.FIRST_WEAPON_BONUS : Elementals.ARMOR_BONUS;
			final int step = item.isWeapon() ? Elementals.NEXT_WEAPON_BONUS : Elementals.ARMOR_BONUS;
			final int power = attribute.power(), limit = limits[level];
			if (seen.contains(Elementals.getOppositeElement(applied)) || !seen.add(applied)
				|| power > limit || power != limit && (power < first || (power - first) % step != 0))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_ELEMENT_CONFLICT"); }
			restoreAttribute(item, applied, power);
		}
	}

	static void restoreAttribute(Item item, byte element, int power)
	{
		try
		{
			// Item.restoreAttributes uses this in-memory path before attaching paperdoll listeners.
			final var apply = Item.class.getDeclaredMethod("applyAttribute", byte.class, int.class);
			apply.setAccessible(true);
			apply.invoke(item, element, power);
			final var actual = item.getElemental(element);
			if (actual == null || actual.getElement() != element || actual.getValue() != power)
			{ throw new IllegalStateException("NATIVE_ELEMENT_ATTRIBUTE_REFUSED"); }
		}
		catch (ReflectiveOperationException failure) { throw new IllegalStateException("STOCK_ATTRIBUTE_RESTORE_CHANGED", failure); }
	}

	public static boolean enchantReachable(ItemTemplate template, int enchant)
	{
		if (enchant == 0) { return true; }
		if (enchant < 0 || enchant > 255 || !template.isEnchantable()) { return false; }
		final var scrolls = EnchantItemData.getInstance().getScrolls();
		for (int level = 0; level < enchant; level++)
		{
			final int current = level;
			if (scrolls.stream().noneMatch(scroll -> scroll.isValid(template, current, null)
				&& scroll.getChance(template, current) >= 0
				&& scroll.getChance(template, current) + scroll.getBonusRate() > 0)) { return false; }
		}
		return true;
	}

	private static boolean supplyAllowed(Player player, Weapon weapon, EtcItem item)
	{
		if (!item.checkCondition(player, player, false)) { return false; }
		if (item.getItemType() == EtcItemType.ARROW || item.getItemType() == EtcItemType.BOLT)
		{
			return weapon != null && item.getCrystalTypePlus() == weapon.getCrystalTypePlus()
				&& (weapon.getItemType() == WeaponType.BOW && item.getItemType() == EtcItemType.ARROW
					|| weapon.getItemType() == WeaponType.CROSSBOW && item.getItemType() == EtcItemType.BOLT);
		}
		return AcademyConsumables066.supported(item) || player.getSkills().values().stream().anyMatch(skill ->
			skill.getItemConsumeId() == item.getId() && skill.getItemConsumeCount() > 0);
	}

	private static int shotItem(Shot mode, CrystalType grade)
	{
		final String handler = switch (mode)
		{
			case SS -> "SoulShots";
			case SPS -> "SpiritShot";
			case BSS -> "BlessedSpiritShot";
			case NONE -> throw new IllegalArgumentException("ACADEMY_SHOT_MODE");
		};
		return ItemData.getInstance().getAllEtcItems().stream().filter(item ->
			handler.equals(item.getHandlerName()) && item.isStackable() && item.getCrystalTypePlus() == grade)
			.mapToInt(ItemTemplate::getId).min().orElseThrow(() -> new AcademyActors.Unsupported("EXACT_STOCK_SHOT_UNAVAILABLE"));
	}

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
		dye(player, 0);
	}

	private static void dye(Player player, int id)
	{
		privateActor(player);
		if (player.getHennaEmptySlots() <= 0) { throw new AcademyActors.Unsupported("NO_HENNA_SLOT"); }
		final var henna = HennaData.getInstance().getHennaList(player.getPlayerClass()).stream()
			.filter(h -> (id == 0 || h.getDyeId() == id) && h.isAllowedClass(player.getPlayerClass()) && h.getWearCount() > 0 && h.getWearFee() > 0)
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
