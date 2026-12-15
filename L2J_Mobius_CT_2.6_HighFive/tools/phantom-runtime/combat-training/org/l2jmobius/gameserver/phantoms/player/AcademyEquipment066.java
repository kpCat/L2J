package org.l2jmobius.gameserver.phantoms.player;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.AugmentationData;
import org.l2jmobius.gameserver.data.AugmentationData.RetailOptions;
import org.l2jmobius.gameserver.data.holders.ArmorSet;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.EnchantItemData;
import org.l2jmobius.gameserver.data.xml.EnchantItemOptionsData;
import org.l2jmobius.gameserver.data.xml.HennaData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.OptionData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.InventoryRecoveryCharm;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.clan.Clan;
import org.l2jmobius.gameserver.model.clan.ClanMember;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Henna;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.options.Augmentation;
import org.l2jmobius.gameserver.model.options.Options;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.network.clientpackets.AbstractRefinePacket;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Gear;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Attribute;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Shot;
import org.l2jmobius.gameserver.phantoms.combat.AcademyTactics;

/** Extra stock loadouts in a DB-disabled private worker. The paperdoll, skills and stats belong to the real Player. */
public final class AcademyEquipment066
{
	private static final Set<Stat> INVENTORY_RUNE_STATS = Set.of(Stat.MAX_HP, Stat.P_REUSE, Stat.MAGIC_REUSE_RATE,
		Stat.REFLECT_DAMAGE_PERCENT, Stat.WEIGHT_LIMIT);

	private AcademyEquipment066() { }

	/** Stock acquisition limits checked by both the planner and archived recipes. */
	public static String unavailableStockItemSource(int itemId)
	{
		if (itemId >= 20818 && itemId <= 20841) { return "GM_BUYLIST_10004_OR_UNISSUED_PACKAGE"; }
		if (itemId >= 20842 && itemId <= 20866) { return "SOUL_AVATAR_AND_OUTSIDER_PACKS_WITHOUT_STOCK_ISSUER"; }
		if (itemId >= 20983 && itemId <= 20991 || itemId >= 21000 && itemId <= 21008)
		{ return "BUFF_OF_CHEERS_PACKS_WITHOUT_STOCK_ISSUER"; }
		return switch (itemId)
		{
			case 9140 -> "SALVATION_BOW_WITHOUT_STOCK_ISSUER_PK_FORGIVENESS_DEFERRED";
			case 15507 -> "FOUL_FRUIT_WITHOUT_STOCK_ISSUER_SEL_MAHUM_CALLBACK_RETAINED";
			case 20954, 20955, 20992 -> "REPLENISHMENT_WITHOUT_STOCK_ISSUER";
			case 20956, 20957 -> "SOUL_STEALTH_PACK_WITHOUT_STOCK_ISSUER";
			default -> "";
		};
	}

	public static int unavailableStockItem(AcademyScenarioSpec setup)
	{
		if (setup == null) { return 0; }
		for (var side : List.of(setup.left(), setup.right()))
		{
			for (var actor : side)
			{
				final var gear = actor.gear();
				if (gear == null) { continue; }
				for (var piece : gear.pieces())
				{ if (!unavailableStockItemSource(piece.id()).isEmpty()) { return piece.id(); } }
				for (var supply : gear.supplies())
				{ if (!unavailableStockItemSource(supply.id()).isEmpty()) { return supply.id(); } }
			}
		}
		for (var status : setup.statuses())
		{ if (!unavailableStockItemSource(status.itemId()).isEmpty()) { return status.itemId(); } }
		return 0;
	}

	public static Skill inventoryCombatRune(EtcItem item)
	{
		if (item.getItemType() != EtcItemType.RUNE || item.isForNpc() || item.isHeroItem() || item.isQuestItem()
			|| !item.hasSkills() || item.getSkills().length != 1 || item.getSkills()[0] == null) { return null; }
		final var charm = InventoryRecoveryCharm.forItem(item.getId());
		if (charm != null) { return charm.passive(item); }
		final var holder = item.getSkills()[0];
		final var rank = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
		if (rank == null || !rank.isPassive() || rank.isGMSkill() || !rank.hasEffects(EffectScope.PASSIVE)
			|| rank.getEffects(EffectScope.PASSIVE).size() != 1) { return null; }
		return rank.getEffects(EffectScope.PASSIVE).stream().allMatch(effect -> !effect.isInstant()
			&& (effect.getName().equals("CrystalGradeModify") || effect.getName().equals("Buff") && effect.getFuncTemplates() != null
				&& !effect.getFuncTemplates().isEmpty() && effect.getFuncTemplates().stream()
					.allMatch(function -> INVENTORY_RUNE_STATS.contains(function.getStat())))) ? rank : null;
	}

	public static Item acquireInventoryRune(Player actor, int id, Skill rank)
	{
		privateActor(actor);
		if (rank == null || !(ItemData.getInstance().getTemplate(id) instanceof EtcItem item) || inventoryCombatRune(item) != rank
			|| !item.checkCondition(actor, actor, false) || actor.getKnownSkill(rank.getId()) != null
			|| actor.getInventory().getItemByItemId(id) != null)
		{ throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_SOURCE:" + id); }
		final var acquired = AcademyActors.add(actor, id, 1);
		if (!acquired.hasPassiveSkills() || actor.getKnownSkill(rank.getId()) != rank)
		{ throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_NOT_GRANTED:" + id); }
		actor.refreshExpertisePenalty();
		return acquired;
	}

	static void acquireInventoryRunes(Player actor, Gear gear)
	{
		if (gear == null) { return; }
		for (var supply : gear.supplies())
		{
			if (!(ItemData.getInstance().getTemplate(supply.id()) instanceof EtcItem item)) { continue; }
			final var rank = inventoryCombatRune(item);
			if (rank == null) { continue; }
			PlayerNativeWork.run(actor, "ACADEMY_INVENTORY_RUNE_SETUP", () ->
			{
				acquireInventoryRune(actor, supply.id(), rank);
				actor.setCurrentHp(actor.getMaxHp());
			});
		}
	}

	public record EquippedOption(Piece piece, int optionId)
	{
		public Item item(Player actor)
		{
			return actor.getInventory().getPaperdollItems(item -> item.getId() == piece.id() && item.getEnchantLevel() == piece.enchant()
				&& (piece.augment() == null
					? java.util.Arrays.stream(item.getEnchantOptions()).anyMatch(id -> id == optionId)
					: item.getAugmentation() != null && item.getAugmentation().getAugmentationId() == piece.augment().packed()))
				.stream().findFirst().orElse(null);
		}
	}

	public static EquippedOption optionGrant(Gear gear, Skill rank)
	{
		if (gear == null || rank == null) { return null; }
		for (var piece : gear.pieces())
		{
			final var enchant = EnchantItemOptionsData.getInstance().getOptions(piece.id(), piece.enchant());
			if (enchant != null)
			{
				for (int id : enchant.getOptions())
				{
					if (grantedRank(id, rank)) { return new EquippedOption(piece, id); }
				}
			}
			final var augment = piece.augment();
			if (augment != null)
			{
				if (grantedRank(augment.first(), rank)) { return new EquippedOption(piece, augment.first()); }
				if (grantedRank(augment.second(), rank)) { return new EquippedOption(piece, augment.second()); }
			}
		}
		return null;
	}

	private static boolean grantedRank(int id, Skill rank)
	{
		final var option = OptionData.getInstance().getOptions(id);
		return option != null && (option.getActiveSkill() == rank || option.getPassiveSkill() == rank);
	}

	public record ItemRank(Skill skill, int minimumEnchant) { }

	public record EquippedItemRank(Piece piece, ItemRank rank)
	{
		public Item item(Player actor)
		{
			return actor.getInventory().getPaperdollItems(item -> item.getId() == piece.id()
				&& item.getEnchantLevel() == piece.enchant() && item.getEnchantLevel() >= rank.minimumEnchant()).stream().findFirst().orElse(null);
		}
	}

	public static boolean itemRankCandidate(ItemTemplate template)
	{
		return wearable(template) && (template.hasSkills() || template.getEnchant4Skill() != null);
	}

	public static List<ItemRank> itemRanks(ItemTemplate template)
	{
		if (!itemRankCandidate(template)) { return List.of(); }
		final var ranks = new java.util.ArrayList<ItemRank>();
		if (template.hasSkills())
		{
			for (var holder : template.getSkills())
			{
				if (holder == null) { continue; }
				final var skill = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
				if (skill != null) { ranks.add(new ItemRank(skill, 0)); }
			}
		}
		if (template.getEnchant4Skill() != null) { ranks.add(new ItemRank(template.getEnchant4Skill(), 4)); }
		return ranks.stream().distinct().toList();
	}

	public static EquippedItemRank itemGrant(Gear gear, Skill skill)
	{
		if (gear == null || skill == null) { return null; }
		for (var piece : gear.pieces())
		{
			for (var rank : itemRanks(ItemData.getInstance().getTemplate(piece.id())))
			{
				if (rank.skill() == skill && piece.enchant() >= rank.minimumEnchant()) { return new EquippedItemRank(piece, rank); }
			}
		}
		return null;
	}

	public enum SetBonus { FULL, SHIELD, ENCHANT_6 }

	public record EquippedSet(ArmorSet set, SetBonus bonus)
	{
		public boolean active(Player player)
		{
			final var chest = player.getChestArmorInstance();
			return chest != null && chest.getId() == set.getChestId() && set.containAll(player) && switch (bonus)
			{
				case FULL -> true;
				case SHIELD -> set.containShield(player);
				case ENCHANT_6 -> set.isEnchanted6(player);
			};
		}
	}

	public static EquippedSet setGrant(Gear gear, Skill rank)
	{
		final var set = selectedSet(gear);
		if (set == null || rank == null) { return null; }
		final var worn = new EnumMap<BodyPart, Piece>(BodyPart.class);
		for (var piece : gear.pieces())
		{
			final var item = ItemData.getInstance().getTemplate(piece.id());
			if (item != null) { worn.put(item.getBodyPart(), piece); }
		}
		if (!set.containAll(set.getChestId(), pieceId(worn.get(BodyPart.LEGS)), pieceId(worn.get(BodyPart.HEAD)),
			pieceId(worn.get(BodyPart.GLOVES)), pieceId(worn.get(BodyPart.FEET)))) { return null; }
		if (set.getSkills().stream().anyMatch(holder -> holder.getSkill() == rank)) { return new EquippedSet(set, SetBonus.FULL); }
		if (set.containShield(pieceId(worn.get(BodyPart.L_HAND))) && set.getShieldSkillId().stream().anyMatch(holder -> holder.getSkill() == rank))
		{ return new EquippedSet(set, SetBonus.SHIELD); }
		if (gear.pieces().stream().filter(piece -> coreSetPiece(set, ItemData.getInstance().getTemplate(piece.id()))).allMatch(piece -> piece.enchant() >= 6)
			&& set.getEnchant6skillId().stream().anyMatch(holder -> holder.getSkill() == rank))
		{ return new EquippedSet(set, SetBonus.ENCHANT_6); }
		return null;
	}

	private static int pieceId(Piece piece) { return piece == null ? 0 : piece.id(); }

	private static ArmorSet selectedSet(Gear gear)
	{
		if (gear == null) { return null; }
		return gear.pieces().stream().map(piece -> ArmorSetData.getInstance().getSet(piece.id()))
			.filter(java.util.Objects::nonNull).findFirst().orElse(null);
	}

	private static boolean coreSetPiece(ArmorSet set, ItemTemplate item)
	{
		return item instanceof Armor && (item.getId() == set.getChestId() || set.containItem(item.getBodyPart().getPaperdollSlot(), item.getId()));
	}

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
		return wearable(template) && template.getTime() == -1 && template.getDuration() <= 0;
	}

	public static boolean talisman(ItemTemplate template)
	{
		return wearable(template) && template.getTime() == -1 && template.getBodyPart() == BodyPart.DECO && template.getDuration() > 0 && template.hasSkills();
	}

	public static boolean setArmorCandidate(ItemTemplate template)
	{
		return template instanceof Armor && wearable(template) && switch (template.getBodyPart())
		{
			case CHEST, FULL_ARMOR, LEGS, HEAD, GLOVES, FEET, L_HAND -> true;
			default -> false;
		};
	}

	public static void awaitTalisman(Player actor, Skill skill, BooleanSupplier cancelled) throws InterruptedException
	{
		final var item = AcademyTactics.equippedTalisman(actor, skill);
		if (item == null) { return; }
		awaitItemSkill(actor, item, skill, cancelled, "EXACT_TALISMAN_READY:");
		if (AcademyTactics.equippedTalisman(actor, skill) != item)
		{ throw new AcademyActors.Unsupported("EXACT_TALISMAN_READY:" + item.getId()); }
	}

	public static void awaitItemSkill(Player actor, Item item, Skill skill, BooleanSupplier cancelled) throws InterruptedException
	{
		awaitItemSkill(actor, item, skill, cancelled, "EXACT_EQUIPPED_SKILL_READY:");
	}

	private static void awaitItemSkill(Player actor, Item item, Skill skill, BooleanSupplier cancelled, String refusal) throws InterruptedException
	{
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(item.getEquipReuseDelay() + 1000L);
		while (item.isEquipped() && actor.isSkillDisabled(skill) && System.nanoTime() < deadline)
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy cancelled during equipped skill preparation"); }
			Thread.sleep(20);
		}
		if (!item.isEquipped() || actor.getKnownSkill(skill.getId()) != skill || actor.isSkillDisabled(skill))
		{ throw new AcademyActors.Unsupported(refusal + item.getId()); }
	}

	private static boolean wearable(ItemTemplate template)
	{
		return template != null && template.isEquipable() && !template.isForNpc()
			&& !template.isHeroItem() && !template.isQuestItem() && !template.isPetItem()
			&& (template instanceof Armor || template instanceof Weapon weapon && !weapon.isForceEquip() && weapon.isAttackWeapon()
				&& weapon.getItemType() != WeaponType.FISHINGROD);
	}

	private static boolean classEquipment(PlayerClass profession, ItemTemplate item)
	{
		final boolean kamael = profession.getRace() == Race.KAMAEL;
		if (item instanceof Weapon weapon)
		{
			return kamael ? weapon.getItemType() != WeaponType.NONE
				: weapon.getItemType() != WeaponType.RAPIER && weapon.getItemType() != WeaponType.CROSSBOW
					&& weapon.getItemType() != WeaponType.ANCIENTSWORD;
		}
		return !kamael || item.getItemType() != ArmorType.HEAVY && item.getItemType() != ArmorType.MAGIC;
	}

	public record OpeningGearAdmission(int refusedItem, boolean unresolvedConditions) { }

	/** Static wearer conditions. A refusal holds even if the eventual owner qualifies as a clan leader. */
	public static OpeningGearAdmission openingGearAdmission(int classId, Gear gear)
	{
		final var profession = PlayerClass.getPlayerClass(classId);
		if (profession == null) { return new OpeningGearAdmission(0, true); }
		boolean unresolved = false;
		for (var piece : gear.pieces())
		{
			final var item = ItemData.getInstance().getTemplate(piece.id());
			if (item == null)
			{
				unresolved = true;
				continue;
			}
			if (!classEquipment(profession, item)) { return new OpeningGearAdmission(piece.id(), true); }
			if (item.allowsSetWearer(profession, false)) { continue; }
			// This stock reader rejects an unknown condition for every class. One accepting class
			// proves that the whole condition is composed of the supported wearer predicates.
			if (!item.allowsSetWearer(profession, true)
				&& java.util.Arrays.stream(PlayerClass.values()).anyMatch(other -> item.allowsSetWearer(other, true)))
			{ return new OpeningGearAdmission(piece.id(), true); }
			unresolved = true;
		}
		return new OpeningGearAdmission(0, unresolved);
	}

	public static boolean allowsSetWearer(ItemTemplate item, PlayerClass profession)
	{
		return classEquipment(profession, item) && item.allowsSetWearer(profession, true);
	}

	public static boolean allowsItemRankWearer(ItemTemplate item, PlayerClass profession)
	{
		return classEquipment(profession, item) && item.allowsSetWearer(profession, false);
	}

	static void exact(Player player, Gear gear, WeaponType required, int privateDoorKey)
	{
		exact(player, gear, required, privateDoorKey, null);
	}

	static void exact(Player player, Gear gear, WeaponType required, int privateDoorKey, AugmentRoutes routes)
	{
		privateActor(player);
		final var data = ItemData.getInstance();
		final var set = selectedSet(gear);
		if (set != null && player.getClan() == null)
		{
			final var pieces = gear.pieces().stream().map(piece -> data.getTemplate(piece.id()))
				.filter(item -> setArmorCandidate(item) && (coreSetPiece(set, item) || set.containShield(item.getId()))).toList();
			final var profession = player.getPlayerClass();
			if (pieces.stream().allMatch(item -> allowsSetWearer(item, profession))
				&& pieces.stream().anyMatch(item -> !item.allowsSetWearer(profession, false)))
			{
				final var clan = new Clan(player.getObjectId(), "Academy");
				clan.setLeader(new ClanMember(clan, player));
				player.setClan(clan);
				player.setPledgeClass(ClanMember.calculatePledgeClass(player));
			}
		}
		final var equipped = new java.util.ArrayList<Item>();
		for (var piece : gear.pieces())
		{
			final var template = data.getTemplate(piece.id());
			final boolean setPiece = set != null && setArmorCandidate(template) && (coreSetPiece(set, template) || set.containShield(piece.id()));
			if (!(candidate(template) || talisman(template) || setPiece || itemRankCandidate(template))
				|| !classEquipment(player.getPlayerClass(), template) || !template.checkCondition(player, player, false))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_GEAR_CONDITION:" + piece.id()); }
			if (piece.mana() > 0 && (!talisman(template) || piece.mana() > template.getDuration()))
			{ throw new AcademyActors.Unsupported("EXACT_TALISMAN_MANA_RANGE:" + piece.id()); }
			if (!enchantReachable(template, piece.enchant()))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_ENCHANT_UNREACHABLE:" + piece.id() + "/" + piece.enchant()); }
			if (template.getBodyPart() == BodyPart.DECO && player.getInventory().getTalismanSlots() == 0)
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_TALISMAN_SLOT:" + piece.id()); }
			final var item = AcademyActors.add(player, piece.id(), 1);
			if (piece.mana() > 0 && piece.mana() < item.getMana())
			{
				item.decreaseMana(false, item.getMana() - piece.mana());
				if (item.getMana() != piece.mana()) { throw new IllegalStateException("EXACT_TALISMAN_MANA_NOT_OBSERVED"); }
			}
			item.setEnchantLevel(piece.enchant());
			attributes(player, item, piece.attributes());
			if (piece.augment() != null) { Refine.prepare(player, item, piece.augment(), routes); }
			player.getInventory().equipItem(item);
			if (piece.augment() != null && (item.getAugmentation() == null || item.getAugmentation().getAugmentationId() != piece.augment().packed()))
			{ throw new IllegalStateException("EXACT_STOCK_AUGMENT_NOT_EQUIPPED"); }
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
			if (!(template instanceof EtcItem item) || !supplyAllowed(player, weapon, item)
				&& (supply.id() != privateDoorKey || supply.count() != 1 || !item.checkCondition(player, player, false)))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_SUPPLY_CONDITION:" + supply.id()); }
			final var rune = inventoryCombatRune(item);
			if (rune == null) { AcademyActors.add(player, supply.id(), supply.count()); }
			else if (supply.count() != 1) { throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_COUNT:" + supply.id()); }
		}
		if (gear.shot() != Shot.NONE && gear.shots() > 0)
		{
			final int shot = gear.shotId() == 0 ? shotItem(gear.shot(), weapon == null ? CrystalType.NONE : weapon.getCrystalTypePlus())
				: exactShot(player, weapon, gear).item().getId();
			AcademyActors.add(player, shot, gear.shots());
			player.addAutoSoulShot(shot);
			if (!player.getAutoSoulShot().contains(shot)) { throw new AcademyActors.Unsupported("EXACT_STOCK_AUTO_SHOT_REFUSED"); }
			player.rechargeShots(gear.shot() == Shot.SS, gear.shot() != Shot.SS);
		}
		else if (gear.shotId() != 0) { exactShot(player, weapon, gear); }
	}

	public static int attributeLimit(ItemTemplate item, int stoneId)
	{
		final var stone = Elementals.getItemElemental(stoneId);
		if (!item.isElementable() || item.getElementals() != null || stone == null || !(item instanceof Weapon || item instanceof Armor))
		{ return 0; }
		final double chance = switch (stone.getType())
		{
			case STONE, ROUGH_ORE -> PlayerConfig.ENCHANT_CHANCE_ELEMENT_STONE;
			case CRYSTAL -> PlayerConfig.ENCHANT_CHANCE_ELEMENT_CRYSTAL;
			case JEWEL -> PlayerConfig.ENCHANT_CHANCE_ELEMENT_JEWEL;
			case ENERGY -> PlayerConfig.ENCHANT_CHANCE_ELEMENT_ENERGY;
		};
		final var limits = item instanceof Weapon ? Elementals.WEAPON_VALUES : Elementals.ARMOR_VALUES;
		final int level = stone.getType().getMaxLevel();
		return chance > 0 && level > 0 && level < limits.length - 1 ? limits[level] : 0;
	}

	private static void attributes(Player player, Item item, List<Attribute> attributes)
	{
		if (attributes.isEmpty()) { return; }
		if (!item.isElementable() || !item.isWeapon() && !item.isArmor() || item.getTemplate().getElementals() != null
			|| item.isWeapon() && attributes.size() != 1) { throw new AcademyActors.Unsupported("EXACT_STOCK_ELEMENT_ADMISSION"); }
		final var seen = new java.util.HashSet<Byte>();
		for (var attribute : attributes)
		{
			final byte stone = Elementals.getItemElement(attribute.stone());
			final var material = ItemData.getInstance().getTemplate(attribute.stone());
			final int limit = attributeLimit(item.getTemplate(), attribute.stone());
			if (limit == 0 || !(material instanceof EtcItem) || !material.isStackable() || !material.checkCondition(player, player, false))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_ELEMENT_STONE:" + attribute.stone()); }
			final byte applied = item.isWeapon() ? stone : Elementals.getOppositeElement(stone);
			final int first = item.isWeapon() ? Elementals.FIRST_WEAPON_BONUS : Elementals.ARMOR_BONUS;
			final int step = item.isWeapon() ? Elementals.NEXT_WEAPON_BONUS : Elementals.ARMOR_BONUS;
			final int power = attribute.power();
			if (seen.contains(Elementals.getOppositeElement(applied)) || !seen.add(applied)
				|| power > limit || power != limit && (power < first || (power - first) % step != 0))
			{ throw new AcademyActors.Unsupported("EXACT_STOCK_ELEMENT_CONFLICT"); }
			final int count = 1 + (Math.max(0, power - first) + step - 1) / step;
			debit(player, AcademyActors.add(player, attribute.stone(), count), count);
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
			return ammunitionFits(weapon, item);
		}
		return inventoryCombatRune(item) != null || AcademyConsumables066.supported(item) || player.getSkills().values().stream().anyMatch(skill ->
			skill.getItemConsumeId() == item.getId() && skill.getItemConsumeCount() > 0);
	}

	public static boolean ammunitionFits(Weapon weapon, EtcItem item)
	{
		return weapon != null && item.getCrystalTypePlus() == weapon.getCrystalTypePlus()
			&& switch (weapon.getItemType())
			{
				case BOW -> item.getItemType() == EtcItemType.ARROW;
				case CROSSBOW -> item.getItemType() == EtcItemType.BOLT;
				default -> false;
			};
	}

	public record ShotSource(EtcItem item, Shot mode, Skill animation)
	{
		public boolean fits(Weapon weapon)
		{
			return weapon != null && weapon.getCrystalTypePlus() == item.getCrystalTypePlus()
				&& (mode == Shot.SS ? weapon.getSoulShotCount() : weapon.getSpiritShotCount()) > 0;
		}
	}

	public static List<ShotSource> shotSources()
	{
		return ItemData.getInstance().getAllEtcItems().stream().map(AcademyEquipment066::shotSource)
			.filter(java.util.Objects::nonNull).sorted(Comparator.comparingInt(s -> s.item().getId())).toList();
	}

	public static List<ShotSource> beastShotSources()
	{
		return ItemData.getInstance().getAllEtcItems().stream().map(AcademyEquipment066::beastShotSource)
			.filter(java.util.Objects::nonNull).sorted(Comparator.comparingInt(s -> s.item().getId())).toList();
	}

	static ShotSource beastShotSource(EtcItem item) { return shotSource(item, true); }
	private static ShotSource shotSource(EtcItem item) { return shotSource(item, false); }

	private static ShotSource shotSource(EtcItem item, boolean beast)
	{
		// The stock handlers admit 1835 from ordinary player shops even though its template also sets for_npc.
		if (item.getHandlerName() == null || !item.isStackable() || !item.hasSkills()
			|| item.isQuestItem() || item.isHeroItem() || item.isPetItem() || item.getTime() != -1 || item.getDuration() > 0) { return null; }
		final var mode = beast ? switch (item.getHandlerName())
		{
			case "BeastSoulShot" -> item.getDefaultAction() == ActionType.SUMMON_SOULSHOT ? Shot.SS : null;
			case "BeastSpiritShot" -> item.getDefaultAction() != ActionType.SUMMON_SPIRITSHOT ? null
				: item.getId() == 6647 || item.getId() == 20334 ? Shot.BSS : Shot.SPS;
			default -> null;
		} : switch (item.getHandlerName())
		{
			case "SoulShots" -> item.getDefaultAction() == ActionType.SOULSHOT ? Shot.SS : null;
			case "SpiritShot" -> item.getDefaultAction() == ActionType.SPIRITSHOT ? Shot.SPS : null;
			case "BlessedSpiritShot" -> item.getDefaultAction() == ActionType.SPIRITSHOT ? Shot.BSS : null;
			default -> null;
		};
		final var holder = item.getSkills()[0];
		final var skill = holder == null ? null : holder.getSkill();
		return mode == null || skill == null || skill.isGMSkill() || skill.getId() != holder.getSkillId() || skill.getLevel() != holder.getSkillLevel()
			? null : new ShotSource(item, mode, skill);
	}

	private static ShotSource exactShot(Player player, Weapon weapon, Gear gear)
	{
		final var template = ItemData.getInstance().getTemplate(gear.shotId());
		final var source = template instanceof EtcItem item ? shotSource(item) : null;
		if (source == null || source.mode() != gear.shot() || !source.fits(weapon) || !source.item().checkCondition(player, player, false))
		{ throw new AcademyActors.Unsupported("EXACT_STOCK_SHOT_CONDITION:" + gear.shotId()); }
		return source;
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
		Refine.prepare(player, weapon, null);
	}

	public record AugmentRoute(int stone, int minimumLevel, RetailOptions options) { }

	/** The lifetime of this cache is one pinned detached stock evaluation. */
	public static final class AugmentRoutes
	{
		private record Key(ItemTemplate template, int stone, int grade) { }
		private final Map<Key, RetailOptions> reachable = new HashMap<>();

		private RetailOptions retail(ItemTemplate template, int stone, int grade)
		{
			return reachable.computeIfAbsent(new Key(template, stone, grade),
				key -> AugmentationData.getInstance().retailOptions(key.template(), key.stone(), key.grade()));
		}

		public int routes() { return reachable.size(); }
	}

	public static List<Options> stockAugmentOptions(Augment augment)
	{
		final var data = OptionData.getInstance();
		final var first = data.getOptions(augment.first());
		final var second = data.getOptions(augment.second());
		return first == null || second == null ? List.of() : List.of(first, second);
	}

	/** Passive grants and overlapping books or triggers require a freshly prepared actor. */
	public static boolean canReuseAugment(Player player, Augment augment)
	{
		final var options = stockAugmentOptions(augment);
		if (options.isEmpty()) { return true; } // Let the stock refinery report the exact rejection.
		final var active = new java.util.HashSet<Integer>();
		final var triggers = new java.util.HashSet<Integer>();
		for (var option : options)
		{
			if (option.hasPassiveSkill()) { return false; }
			if (option.hasActiveSkill())
			{
				final var skill = option.getActiveSkill();
				if (!active.add(skill.getId()) || player.getKnownSkill(skill.getId()) != null
					|| player.getSkillRemainingReuseTime(skill.getReuseHashCode()) > 0) { return false; }
			}
			for (var trigger : option.getActivationSkills())
			{
				final int id = trigger.getSkill().getId();
				if (!triggers.add(id) || player.getTriggerSkills().containsKey(id)) { return false; }
			}
		}
		return true;
	}

	public static <T> T readDetachedAugment(Player actor, int itemId, Augment augment, AugmentRoutes routes,
		StockCombatTrainingCapture.StockBookRead<T> read) throws Exception
	{
		privateActor(actor);
		final var pieces = actor.getInventory().getPaperdollItems(item -> item.getId() == itemId);
		if (actor.isSpawned() || World.getInstance().findObject(actor.getObjectId()) != null || pieces.size() != 1
			|| !canReuseAugment(actor, augment)) { throw new IllegalStateException("ACADEMY_AUGMENT_CAPTURE_SCOPE"); }
		final var item = pieces.iterator().next();
		if (item.isAugmented()) { throw new IllegalStateException("ACADEMY_AUGMENT_BASE_NOT_CLEAN"); }
		final var book = Map.copyOf(actor.getSkills());
		final var triggers = Map.copyOf(actor.getTriggerSkills());
		final var stats = measure(actor);
		try
		{
			final AcademyActors.Unsupported[] refused = { null };
			PlayerNativeWork.run(actor, "ACADEMY_AUGMENT_CAPTURE", () ->
			{
				try { Refine.prepare(actor, item, augment, routes); }
				catch (AcademyActors.Unsupported unavailable) { refused[0] = unavailable; return; }
				actor.refreshExpertisePenalty();
				actor.fullRestore();
			});
			if (refused[0] != null) { throw refused[0]; }
			if (!item.isEquipped() || !item.isAugmented() || item.getAugmentation().getAugmentationId() != augment.packed())
			{ throw new IllegalStateException("ACADEMY_AUGMENT_CAPTURE_NOT_APPLIED"); }
			return read.capture(actor);
		}
		finally
		{
			PlayerNativeWork.run(actor, "ACADEMY_AUGMENT_CAPTURE_RESTORE", () ->
			{
				if (item.isAugmented())
				{
					Refine.unequip(actor, item);
					Refine.restore(item, null);
				}
				if (!item.isEquipped()) { actor.getInventory().equipItem(item); }
				actor.refreshExpertisePenalty();
				actor.fullRestore();
			});
			if (item.isAugmented() || !item.isEquipped() || !book.equals(actor.getSkills())
				|| !triggers.equals(actor.getTriggerSkills()) || !stats.equals(measure(actor)))
			{ throw new IllegalStateException("ACADEMY_AUGMENT_CAPTURE_NOT_RESTORED"); }
		}
	}

	public static List<AugmentRoute> retailAugments(ItemTemplate template)
	{
		return Refine.routes(template);
	}

	/** Protected native admission and material pricing are shared with RequestRefine. No packet is constructed. */
	private abstract static class Refine extends AbstractRefinePacket
	{
		private static boolean accessory(ItemTemplate template)
		{
			return template instanceof Armor && switch (template.getBodyPart())
			{
				case LR_FINGER, LR_EAR, NECK -> true;
				default -> false;
			};
		}

		private static List<AugmentRoute> routes(ItemTemplate template)
		{
			if (!candidate(template) || template.getCrystalType().isLesser(CrystalType.C) || template.isCommon()
				|| template.isPvpItem() && !PlayerConfig.ALT_ALLOW_AUGMENT_PVP_ITEMS
				|| java.util.Arrays.binarySearch(PlayerConfig.AUGMENTATION_BLACKLIST, template.getId()) >= 0)
			{ return List.of(); }
			final boolean accessory = accessory(template);
			if (!accessory && (!(template instanceof Weapon weapon) || weapon.getItemType() == WeaponType.NONE))
			{ return List.of(); }
			final var result = new java.util.ArrayList<AugmentRoute>();
			final var data = AugmentationData.getInstance();
			for (int id : data.retailStoneIds())
			{
				final var stone = getLifeStone(id);
				if (stone == null || accessory != (stone.getGrade() == GRADE_ACC) || ItemData.getInstance().getTemplate(id) == null
					|| getGemStoneCount(template.getCrystalType(), stone.getGrade()) < 1) { continue; }
				final var available = data.retailOptions(template, id, stone.getGrade());
				if (!available.first().isEmpty() && !available.second().isEmpty())
				{ result.add(new AugmentRoute(id, stone.getPlayerLevel(), available)); }
			}
			return List.copyOf(result);
		}

		private static void prepare(Player actor, Item item, Augment exact)
		{
			prepare(actor, item, exact, null);
		}

		private static void prepare(Player actor, Item item, Augment exact, AugmentRoutes routes)
		{
			privateActor(actor);
			final int stoneId = exact == null ? 8723 : exact.stone();
			final var stone = getLifeStone(stoneId);
			final var grade = item.getTemplate().getCrystalType();
			if (stone == null || actor.getLevel() < stone.getPlayerLevel() || !isValid(actor, item)
				|| accessory(item.getTemplate()) != (stone.getGrade() == GRADE_ACC))
			{ throw new AcademyActors.Unsupported("NATIVE_REFINE_ADMISSION"); }
			final var data = AugmentationData.getInstance();
			if (exact != null)
			{
				final var available = routes == null ? data.retailOptions(item.getTemplate(), stoneId, stone.getGrade())
					: routes.retail(item.getTemplate(), stoneId, stone.getGrade());
				if (!available.supports(exact.first(), exact.second()))
				{ throw new AcademyActors.Unsupported("EXACT_STOCK_AUGMENT_UNREACHABLE:" + item.getId() + "/" + stoneId); }
			}
			final int gemCount = getGemStoneCount(grade, stone.getGrade());
			final int gemId = getGemStoneId(grade);
			if (gemCount < 1 || gemId < 1) { throw new AcademyActors.Unsupported("NATIVE_REFINE_MATERIALS"); }
			final var life = AcademyActors.add(actor, stoneId, 1);
			final var gems = AcademyActors.add(actor, gemId, gemCount);
			if (!isValid(actor, item, life, gems)) { throw new AcademyActors.Unsupported("NATIVE_REFINE_MATERIALS"); }
			final boolean equipped = item.isEquipped();
			unequip(actor, item);
			debit(actor, life, 1);
			debit(actor, gems, gemCount);
			final var augmentation = exact == null ? data.generateRandomAugmentation(stone.getLevel(), stone.getGrade(),
				item.getTemplate().getBodyPart(), stoneId, item) : new Augmentation(exact.packed());
			if (augmentation == null || OptionData.getInstance().getOptions(augmentation.getAugmentationId() & 0xffff) == null
				|| OptionData.getInstance().getOptions(augmentation.getAugmentationId() >>> 16) == null)
			{ throw new AcademyActors.Unsupported("UNRESOLVED_ROLLED_AUGMENTATION"); }
			restore(item, augmentation);
			if (equipped)
			{
				actor.getInventory().equipItem(item);
				if (!item.isEquipped() || item.getAugmentation() != augmentation) { throw new IllegalStateException("NATIVE_AUGMENT_REEQUIP_REFUSED"); }
			}
		}

		private static void unequip(Player actor, Item item)
		{
			if (!item.isEquipped()) { return; }
			actor.getInventory().unEquipItemInSlotAndRecord(item.getLocationSlot());
			if (item.isEquipped()) { throw new IllegalStateException("REFINE_UNEQUIP_REFUSED"); }
		}

		private static void restore(Item item, Augmentation augmentation)
		{
			try
			{
				// Item.restoreAttributes stores this object before its ordinary paperdoll listener applies the bonuses.
				final var slot = Item.class.getDeclaredField("_augmentation");
				slot.setAccessible(true);
				slot.set(item, augmentation);
			}
			catch (ReflectiveOperationException e) { throw new IllegalStateException("NATIVE_AUGMENT_RESTORE_CHANGED", e); }
		}
	}

	/** Uses the ordinary slot/class/material constraints, then restores the private slot using the native QoL-aware recompute. */
	static void dye(Player player)
	{
		dye(player, 0);
	}

	/** Use the existing exact Henna admission and debit path on a private, fully restored base actor. */
	public static <T> T readDetachedDyes(Player player, List<Integer> ids, StockCombatTrainingCapture.StockBookRead<T> read)
		throws Exception
	{
		privateActor(player);
		if (player.isSpawned() || World.getInstance().findObject(player.getObjectId()) != null || player.hasHennas()
			|| ids.isEmpty() || ids.size() > 3 || ids.stream().anyMatch(id -> id <= 0))
		{ throw new IllegalStateException("ACADEMY_HENNA_CAPTURE_SCOPE"); }
		try
		{
			final AcademyActors.Unsupported[] refused = { null };
			PlayerNativeWork.run(player, "ACADEMY_HENNA_CAPTURE", () ->
			{
				try
				{
					for (int id : ids) { dye(player, id); }
				}
				catch (AcademyActors.Unsupported unavailable) { refused[0] = unavailable; return; }
				player.refreshExpertisePenalty();
				player.fullRestore();
			});
			if (refused[0] != null) { throw refused[0]; }
			for (int i = 0; i < ids.size(); i++)
			{
				if (player.getHenna(i + 1) == null || player.getHenna(i + 1).getDyeId() != ids.get(i))
				{ throw new IllegalStateException("ACADEMY_HENNA_CAPTURE_NOT_APPLIED"); }
			}
			return read.capture(player);
		}
		finally
		{
			PlayerNativeWork.run(player, "ACADEMY_HENNA_CAPTURE_RESTORE", () ->
			{
				Arrays.fill(player.getHennaList(), null);
				recomputeHennaStats(player);
				player.refreshExpertisePenalty();
				player.fullRestore();
			});
			if (player.hasHennas()) { throw new IllegalStateException("ACADEMY_HENNA_CAPTURE_NOT_RESTORED"); }
		}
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
				recomputeHennaStats(player);
				if (player.getHenna(i + 1) != henna) { throw new IllegalStateException("HENNA_RESTORE_REFUSED"); }
				return;
			}
			throw new IllegalStateException("HENNA_SLOT_CHANGED");
		}
		catch (ReflectiveOperationException e) { throw new IllegalStateException("NATIVE_HENNA_RESTORE_CHANGED", e); }
	}

	private static void recomputeHennaStats(Player player)
	{
		try
		{
			final var recompute = Player.class.getDeclaredMethod("recalcHennaStats");
			recompute.setAccessible(true);
			recompute.invoke(player);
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
