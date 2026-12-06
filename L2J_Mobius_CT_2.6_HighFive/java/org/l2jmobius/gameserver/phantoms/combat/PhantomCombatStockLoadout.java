/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.StringJoiner;

import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemLocation;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.CommonSkill;

/** Stock inventory proposals and read-only proof of equipment for the 041 scalar model. */
public final class PhantomCombatStockLoadout
{
	private static final String MODELED = "MODELED";
	private static final String CONDITIONAL = "NATIVE_EQUIP_CONDITION_PENDING";

	private PhantomCombatStockLoadout()
	{
	}

	public record Variant(int itemId, WeaponType family, CrystalType grade, String status)
	{
		public boolean modeled()
		{
			return MODELED.equals(status);
		}

		public boolean mayModelAfterEquipCheck()
		{
			return modeled() || CONDITIONAL.equals(status);
		}

		public Weapon weapon()
		{
			return ItemData.getInstance().getTemplate(itemId) instanceof Weapon weapon ? weapon : null;
		}
	}

	public record Capture(Variant variant, String equipment, String status)
	{
		public boolean modeled()
		{
			return MODELED.equals(status);
		}
	}

	/** Lowest stock entitlement across the root classes at this level. */
	public static int expertiseAt(int level)
	{
		return Arrays.stream(PlayerClass.values()).filter(profession -> profession.getParent() == null)
			.mapToInt(profession -> expertiseAt(profession, level)).min().orElse(0);
	}

	/** Estimates unlocked Expertise from the same inherited class tree the server uses for auto-learning. */
	public static int expertiseAt(PlayerClass profession, int level)
	{
		return SkillTreeData.getInstance().getCompleteClassSkillTree(profession).values().stream()
			.filter(learn -> learn.getSkillId() == CommonSkill.EXPERTISE.getId() && learn.isAutoGet() && learn.getGetLevel() <= level)
			.mapToInt(learn -> learn.getSkillLevel()).max().orElse(0);
	}

	/** Includes stock families with their rejection reasons as well as variants eligible for proposals. */
	public static List<Variant> variants(int expertise)
	{
		return ItemData.getInstance().getAllWeapons().stream().map(weapon -> describe(weapon, expertise))
			.sorted(Comparator.comparingInt((Variant variant) -> variant.grade().getLevel()).thenComparing(Variant::family).thenComparingInt(Variant::itemId)).toList();
	}

	public static Variant describe(Weapon weapon, int expertise)
	{
		if (weapon == null)
		{
			return new Variant(0, WeaponType.NONE, CrystalType.NONE, "NO_STOCK_WEAPON");
		}
		return new Variant(weapon.getId(), weapon.getItemType(), weapon.getCrystalType(), weaponStatus(weapon, expertise));
	}

	private static String weaponStatus(Weapon weapon, int expertise)
	{
		if (ItemData.getInstance().getTemplate(weapon.getId()) != weapon)
		{
			return "NO_STOCK_WEAPON";
		}
		final BodyPart hand = weapon.getBodyPart();
		if ((hand != BodyPart.R_HAND && hand != BodyPart.LR_HAND) || weapon.isForceEquip() || !weapon.isAttackWeapon())
		{
			return "SPECIAL_WEAPON";
		}
		final String restriction = restrictedTemplate(weapon);
		if (restriction != null)
		{
			return restriction;
		}
		if (weapon.useWeaponSkillsOnly() || weapon.hasTriggeredSkills())
		{
			return "UNSUPPORTED_WEAPON_EFFECT";
		}
		final String family = switch (weapon.getItemType())
		{
			case SWORD, BLUNT, DAGGER, BOW, RAPIER, ANCIENTSWORD -> MODELED;
			case POLE -> "UNSUPPORTED_MULTI_TARGET_WEAPON";
			case FIST, DUALFIST, DUAL, DUALDAGGER -> "UNSUPPORTED_MULTI_HIT_WEAPON";
			case CROSSBOW -> "UNSUPPORTED_CROSSBOW";
			default -> "SPECIAL_WEAPON_FAMILY";
		};
		if (!MODELED.equals(family))
		{
			return family;
		}
		if (weapon.getCrystalType().getLevel() > expertise)
		{
			return "INSUFFICIENT_EXPERTISE";
		}
		return weapon.isConditionAttached() ? CONDITIONAL : MODELED;
	}

	/** Verifies the actual equipped objects and native conditions on a private, quiescent actor. */
	public static Capture capture(Player player)
	{
		return capture(player, false);
	}

	static Capture capture(Player player, boolean shield058)
	{
		final Inventory inventory = player.getInventory();
		final Item equipped = inventory.getPaperdollItem(Inventory.PAPERDOLL_RHAND);
		final Weapon weapon = equipped != null && equipped.getTemplate() instanceof Weapon stock ? stock : null;
		final int expertise = Math.min(Math.max(0, player.getExpertiseLevel()), expertiseAt(player.getPlayerClass(), player.getLevel()));
		final Variant proposal = describe(weapon, expertise);
		String status = proposal.status();
		if (player.isCursedWeaponEquipped() || player.isCombatFlagEquipped() || player.isTransformed() || player.isMounted() || player.isDisarmed() || player.isFishing())
		{
			status = "UNSUPPORTED_ACTOR_EQUIPMENT_STATE";
		}
		else if (proposal.mayModelAfterEquipCheck())
		{
			if (equipped != player.getActiveWeaponInstance() || weapon != player.getActiveWeaponItem() || player.getAttackType() != proposal.family())
			{
				status = "WRONG_ACTIVE_WEAPON";
			}
			else
			{
				status = MODELED;
			}
		}
		else if (equipped == null && player.getAttackType() == WeaponType.FIST)
		{
			// Creature.doAttack routes a player's unarmed FIST type through the two-hit branch as well.
			status = "UNSUPPORTED_UNARMED_MULTI_HIT";
		}

		final StringJoiner gear = new StringJoiner(",");
		for (int slot = 0; slot < Inventory.PAPERDOLL_TOTALSLOTS; slot++)
		{
			final Item item = inventory.getPaperdollItem(slot);
			if (item == null)
			{
				continue;
			}
			if (slot == Inventory.PAPERDOLL_LHAND && isBowAmmunition(item, weapon))
			{
				if (MODELED.equals(status) && (!confirmedEquipment(player, inventory, item, slot) || item.getCount() <= 0))
				{
					status = "UNCONFIRMED_EQUIPPED_AMMUNITION";
				}
				continue;
			}
			final ItemTemplate template = item.getTemplate();
			gear.add(slot + ":" + item.getId() + ":" + template.getItemType() + ":" + template.getCrystalType()
				+ ":" + template.getBodyPart() + ":" + item.getEnchantLevel());
			if (MODELED.equals(status))
			{
				status = equipmentStatus(player, inventory, item, slot, expertise, shield058);
			}
		}
		final Item chest = inventory.getPaperdollItem(Inventory.PAPERDOLL_CHEST);
		if (chest != null)
		{
			final var set = ArmorSetData.getInstance().getSet(chest.getId());
			if (set != null && set.containAll(player))
			{
				gear.add("set:" + chest.getId() + ":" + set.containShield(player));
				if (MODELED.equals(status))
				{
					status = "UNSUPPORTED_ARMOR_SET";
				}
			}
		}
		final Variant actual = MODELED.equals(status) ? new Variant(proposal.itemId(), proposal.family(), proposal.grade(), status) : proposal;
		return new Capture(actual, gear.toString(), status);
	}

	private static boolean isBowAmmunition(Item item, Weapon weapon)
	{
		return weapon != null && weapon.isBow() && item.isEtcItem() && item.getEtcItem().getItemType() == EtcItemType.ARROW
			&& item.getTemplate().getCrystalTypePlus() == weapon.getCrystalTypePlus();
	}

	private static String equipmentStatus(Player player, Inventory inventory, Item item, int slot, int expertise, boolean shield058)
	{
		final ItemTemplate template = item.getTemplate();
		if (!confirmedEquipment(player, inventory, item, slot) || item.getCount() != 1)
		{
			return "UNCONFIRMED_EQUIPPED_ITEM";
		}
		if (template.getCrystalType().getLevel() > expertise)
		{
			return "INSUFFICIENT_EXPERTISE";
		}
		final String restriction = restrictedTemplate(template);
		if (restriction != null)
		{
			return restriction;
		}
		if ((template.isConditionAttached() && player.isGM()) || !template.checkCondition(player, player, false))
		{
			return "NATIVE_EQUIP_CONDITION_FAILED";
		}
		if (item.getEnchantLevel() != 0 || item.isAugmented() || item.getElementals() != null || item.isShadowItem() || item.isTimeLimitedItem())
		{
			return "UNSUPPORTED_ITEM_MODIFIER";
		}
		if (slot == Inventory.PAPERDOLL_LHAND && shield058 && template.getBodyPart() == BodyPart.L_HAND
			&& template.isArmor() && template.getItemType() == org.l2jmobius.gameserver.model.item.type.ArmorType.SHIELD)
		{
			return MODELED;
		}
		if (slot == Inventory.PAPERDOLL_LHAND || (slot != Inventory.PAPERDOLL_RHAND && !template.isArmor()))
		{
			return "UNSUPPORTED_OFFHAND_OR_ACCESSORY";
		}
		return MODELED;
	}

	private static boolean confirmedEquipment(Player player, Inventory inventory, Item item, int slot)
	{
		return item.getOwnerId() == player.getObjectId() && item.getItemLocation() == ItemLocation.PAPERDOLL && item.getLocationSlot() == slot
			&& inventory.getItemByObjectId(item.getObjectId()) == item && ItemData.getInstance().getTemplate(item.getId()) == item.getTemplate();
	}

	private static String restrictedTemplate(ItemTemplate template)
	{
		if (!template.isEquipable() || template.isHeroItem() || template.isForNpc() || template.isQuestItem() || template.isPetItem() || template.isPvpItem())
		{
			return "RESTRICTED_STOCK_ITEM";
		}
		if (template.hasExImmediateEffect() || template.getDuration() > 0 || template.getTime() != -1)
		{
			return "SPECIAL_OR_TEMPORARY_STOCK_ITEM";
		}
		if (template.hasSkills() || template.getUnequipSkill() != null || template.getElementals() != null || template.getDefaultEnchantLevel() != 0)
		{
			return "UNSUPPORTED_ITEM_EFFECT";
		}
		return null;
	}
}
