package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Path;
import java.util.Comparator;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.EnchantSkillGroupsData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics;

/** One private endgame loadout. Strip/re-equip invokes ordinary paperdoll listeners and preserves the item identity. */
public final class AcademyEquipment066Checks
{
	public static void check() throws Exception
	{
		final var before = new AcademyActors.WorldBaseline();
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.PHOENIX_KNIGHT.getId() }, new int[0], 85, 1,
			6685, "special", 0, 36, null, "ordinary"))
		{
			final var actor = scene.left().getFirst();
			final var weapon = actor.getActiveWeaponInstance();
			final var chest = actor.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST);
			final var set = ArmorSetData.getInstance().getSet(chest.getId());
			require(weapon != null && weapon.getTemplate().getCrystalType() == CrystalType.S84 && weapon.getEnchantLevel() == 6
				&& weapon.getAttackElementPower() > 0 && actor.getExpertiseWeaponPenalty() == 0, "S84_EXPERTISE_ENCHANT_ATTRIBUTE");
			require(set != null && set.containAll(actor) && set.getSkills().stream().anyMatch(h -> h.getSkill() != null
				&& actor.getKnownSkill(h.getSkillId()) == h.getSkill()), "ACQUIRED_NATIVE_SET_SKILL");
			final var equipped = AcademyEquipment066.measure(actor);
			final var identity = AcademyMechanics.equipmentFingerprint(actor);
			PlayerNativeWork.run(actor, "ACADEMY_GEAR_CHECK", () ->
			{
				actor.getInventory().unEquipItemInBodySlot(weapon.getTemplate().getBodyPart());
				require(!weapon.isEquipped() && !equipped.equals(AcademyEquipment066.measure(actor))
					&& !identity.equals(AcademyMechanics.equipmentFingerprint(actor)), "WEAPON_EFFECT_ON_NATIVE_STATS");
				actor.getInventory().equipItem(weapon);
				require(weapon == actor.getActiveWeaponInstance() && equipped.equals(AcademyEquipment066.measure(actor))
					&& identity.equals(AcademyMechanics.equipmentFingerprint(actor)), "WEAPON_RESTORED");
				AcademyEquipment066.dye(actor);
				require(actor.getHenna(1) != null && !equipped.equals(AcademyEquipment066.measure(actor)), "NATIVE_DYE_RECALC");
				AcademyEquipment066.augment(actor);
				require(weapon == actor.getActiveWeaponInstance() && weapon.isAugmented() && weapon.getAugmentation().getAugmentationId() != 0,
					"NATIVE_ROLL_AND_PAPERDOLL");
			});
			System.out.println("ACADEMY_EQUIPMENT_066 weapon=" + weapon.getId() + " chest=" + chest.getId() + " grade="
				+ weapon.getTemplate().getCrystalType() + " dye=" + actor.getHenna(1).getDyeId() + " augmentation=" + weapon.getAugmentation().getAugmentationId());
		}
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.CARDINAL.getId() }, new int[0],
			85, 1, 6686, "ordinary", 0, 36, null, "ordinary", false))
		{
			final var actor = scene.left().getFirst();
			final var transfer = SkillTreeData.getInstance().getAvailableTransferSkills(actor).stream()
				.filter(learn -> actor.getSkillLevel(learn.getSkillId()) < learn.getSkillLevel())
				.min(Comparator.comparingInt(SkillLearn::getSkillId)).orElseThrow();
			final var skill = SkillData.getInstance().getSkill(transfer.getSkillId(), transfer.getSkillLevel());
			final String learned = AcademyAcquisition066.prepare(actor, skill);
			require(learned.isEmpty() && actor.getKnownSkill(skill.getId()) == skill, "TRANSFER_TRAINER:" + learned);
			final var base = actor.getAllSkills().stream().filter(s -> EnchantSkillGroupsData.getInstance().getSkillEnchantmentForSkill(s) != null)
				.min(Comparator.comparingInt(Skill::getId)).orElseThrow();
			final var data = EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(base.getId());
			final int rank = data.getAllRoutes().stream().mapToInt(Integer::intValue).min().orElseThrow() * 100 + 1;
			final var target = SkillData.getInstance().getSkill(base.getId(), rank);
			final String outcome = AcademyAcquisition066.prepare(actor, target);
			require(outcome.isEmpty() && actor.getKnownSkill(base.getId()) == target
				|| outcome.equals("NATIVE_ENCHANT_ROLL_FAILED") && actor.getKnownSkill(base.getId()) == base, "NORMAL_ENCHANT:" + outcome);
			System.out.println("ACADEMY_ACQUISITION_066 transfer=" + skill.getId() + "/" + skill.getLevel() + " enchant="
				+ target.getId() + "/" + rank + " outcome=" + (outcome.isEmpty() ? "LEARNED" : outcome));
		}
		before.requireRestored("ACADEMY_EQUIPMENT_066_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 2) { throw new IllegalArgumentException("OWNED_GAME_AND_GEODATA_REQUIRED"); }
		try { AcademyActors.bootstrap(Path.of(args[0]), Path.of(args[1])); check(); }
		finally { ThreadPool.shutdown(); }
	}

	private static void require(boolean value, String reason)
	{
		if (!value) { throw new IllegalStateException(reason); }
	}

	private AcademyEquipment066Checks() { }
}
