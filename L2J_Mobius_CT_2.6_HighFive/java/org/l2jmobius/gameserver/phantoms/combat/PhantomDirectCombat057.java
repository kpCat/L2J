package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.StringJoiner;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ItemLocation;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Additional fixed-position direct contexts. Historical capture and index keys use their own policy. */
final class PhantomDirectCombat057
{
	static final String MODEL = PhantomReserveCourse056.DIRECT_MODEL;
	static final String POLICY = PhantomReserveCourse056.DIRECT_POLICY;

	record Ammo(Item stack, int item, int grade, long count, boolean equipped, String refusal) { }
	record ImpactRolls(List<DirectDamage> outcomes, int spread, int draws, WeaponType family, boolean bowDistance, double distance)
	{
		int nominal(int state) { return damage(state, 1, 1); }

		int sample(int state, SplittableRandom random)
		{
			final double first = draws >= 1 && spread > 0 ? 1 + random.nextInt(-spread, spread + 1) / 100d : 1;
			final double second = draws >= 2 && spread > 0 ? 1 + random.nextInt(-spread, spread + 1) / 100d : 1;
			return damage(state, first, second);
		}

		private int damage(int state, double first, double second)
		{
			return damageAfterDistance(family, bowDistance, outcomes.get(state).damage(first, second), distance);
		}
	}

	private PhantomDirectCombat057() { }

	static PhantomCombatStockLoadout.Variant describe(Weapon weapon, int expertise)
	{
		final var stock = PhantomCombatStockLoadout.describe(weapon, expertise);
		if (!"UNSUPPORTED_CROSSBOW".equals(stock.status())) { return stock; }
		// The legacy descriptor has checked all shared template exclusions before the family switch.
		final String status = stock.grade().getLevel() > expertise ? "INSUFFICIENT_EXPERTISE"
			: weapon.isConditionAttached() ? "NATIVE_EQUIP_CONDITION_PENDING" : "MODELED";
		return new PhantomCombatStockLoadout.Variant(stock.itemId(), stock.family(), stock.grade(), status);
	}

	static PhantomCombatStockLoadout.Capture loadout(Player player)
	{
		final var original = PhantomCombatStockLoadout.capture(player);
		if (!"UNSUPPORTED_CROSSBOW".equals(original.status())) { return original; }
		final Weapon weapon = player.getActiveWeaponItem();
		final Item held = player.getActiveWeaponInstance();
		final Inventory inventory = player.getInventory();
		final int expertise = Math.min(player.getExpertiseLevel(), PhantomCombatStockLoadout.expertiseAt(player.getPlayerClass(), player.getLevel()));
		final var proposal = describe(weapon, expertise);
		String status = proposal.status();
		if (proposal.mayModelAfterEquipCheck())
		{
			if (player.getAttackType() != WeaponType.CROSSBOW || held == null || held.getTemplate() != weapon
				|| !equipped(player, held, Inventory.PAPERDOLL_RHAND) || held.getCount() != 1
				|| held.getEnchantLevel() != 0 || held.isAugmented() || held.getElementals() != null
				|| held.isShadowItem() || held.isTimeLimitedItem() || player.isGM() || !weapon.checkCondition(player, player, false))
			{ status = "NATIVE_EQUIP_CONDITION_FAILED"; }
			else
			{
				status = "MODELED";
				for (int slot = 0; slot < Inventory.PAPERDOLL_TOTALSLOTS; slot++)
				{
					if (slot != Inventory.PAPERDOLL_RHAND && slot != Inventory.PAPERDOLL_LHAND && inventory.getPaperdollItem(slot) != null)
					{ status = "UNSUPPORTED_CROSSBOW_ADDITIONAL_EQUIPMENT"; break; }
				}
			}
		}
		final var gear = new StringJoiner(",");
		if (held != null) { gear.add(Inventory.PAPERDOLL_RHAND + ":" + held.getId() + ":" + proposal.family() + ":" + proposal.grade()); }
		return new PhantomCombatStockLoadout.Capture(new PhantomCombatStockLoadout.Variant(proposal.itemId(), proposal.family(),
			proposal.grade(), status), gear.toString(), status);
	}

	private static boolean equipped(Player player, Item item, int slot)
	{
		return item == player.getInventory().getPaperdollItem(slot) && item.getOwnerId() == player.getObjectId()
			&& item.getItemLocation() == ItemLocation.PAPERDOLL && item.getLocationSlot() == slot
			&& item == player.getInventory().getItemByObjectId(item.getObjectId())
			&& item.getTemplate() == ItemData.getInstance().getTemplate(item.getId());
	}

	static EtcItem ammunition(Weapon weapon)
	{
		if (weapon == null || !weapon.isRange()) { return null; }
		final var type = weapon.isBow() ? EtcItemType.ARROW : EtcItemType.BOLT;
		return ItemData.getInstance().getAllEtcItems().stream().filter(item -> item.isStackable() && item.getItemType() == type
			&& item.getCrystalTypePlus() == weapon.getCrystalTypePlus()).min(Comparator.comparingInt(EtcItem::getId)).orElse(null);
	}

	static Ammo ammo(Player player, Weapon weapon)
	{
		return ammo(player, weapon, false);
	}

	static Ammo ammo(Player player, Weapon weapon, boolean nativeBoltEquip)
	{
		if (!weapon.isRange()) { return new Ammo(null, 0, 0, 0, false, null); }
		final var inventory = player.getInventory();
		final var offhand = inventory.getPaperdollItem(Inventory.PAPERDOLL_LHAND);
		// The scalar direct path requires a fitted bolt. The native crossbow launcher can equip it from inventory.
		final var item = offhand != null ? offhand : weapon.isBow() ? inventory.findArrowForBow(weapon)
			: nativeBoltEquip ? inventory.findBoltForCrossBow(weapon) : null;
		if (item == null) { return new Ammo(null, 0, 0, 0, false, "NO_NATIVE_AMMUNITION"); }
		final var type = weapon.isBow() ? EtcItemType.ARROW : EtcItemType.BOLT;
		final int grade = item.getTemplate().getCrystalTypePlus().getLevel();
		final boolean inSlot = offhand != null;
		final String refusal;
		if (item.getItemType() != type || item.getTemplate().getCrystalTypePlus() != weapon.getCrystalTypePlus())
		{ refusal = "WRONG_AMMUNITION_TYPE_OR_GRADE"; }
		else if (item.getCount() <= 0 || item.getOwnerId() != player.getObjectId()
			|| inventory.getItemByObjectId(item.getObjectId()) != item || item.getTemplate() != ItemData.getInstance().getTemplate(item.getId())
			|| inSlot && !equipped(player, item, Inventory.PAPERDOLL_LHAND) || !inSlot && item.getItemLocation() != ItemLocation.INVENTORY)
		{ refusal = "UNCONFIRMED_AMMUNITION_STACK"; }
		else if (inventory.getItems().stream().filter(other -> other.getCount() > 0 && other.getItemType() == type
			&& other.getTemplate().getCrystalTypePlus() == weapon.getCrystalTypePlus()).limit(2).count() != 1)
		{ refusal = "AMBIGUOUS_AMMUNITION_STACKS"; }
		else { refusal = null; }
		return new Ammo(item, item.getId(), grade, item.getCount(), inSlot, refusal);
	}

	static boolean attackRange(Player player, Monster target)
	{
		int range = player.getPhysicalAttackRange() + player.getTemplate().getCollisionRadius();
		range += target.getTemplate().getCollisionRadius();
		return player.isInsideRadius2D(target, range);
	}

	static double rangedMp(Player player, Weapon weapon)
	{
		return Math.max(0, (int) player.calcStat(Stat.BOW_MP_CONSUME_RATE, weapon.getMpConsume(), null, null));
	}

	static int attackReuse(Player player, Weapon weapon, int hitTime)
	{
		if (!weapon.isRange()) { return hitTime; }
		final int full = Math.addExact(hitTime, player.calculateReuseTime(weapon));
		return Math.max(hitTime, full / GameTimeTaskManager.MILLIS_IN_TICK * GameTimeTaskManager.MILLIS_IN_TICK);
	}

	static int damageAfterDistance(WeaponType family, boolean configured, double nativeDamage, double distance)
	{
		int damage = (int) nativeDamage;
		if (family == WeaponType.BOW && configured) { damage *= distance / 4000 + 0.8; }
		return damage;
	}

	static int ordinaryDamage(Weapon weapon, Player player, Monster target, double damage)
	{
		return damageAfterDistance(weapon.getItemType(), PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE, damage, player.calculateDistance3D(target));
	}

	static ImpactRolls impactRolls(Player player, Monster target, Skill skill, DirectShot shot)
	{
		final var weapon = player.getActiveWeaponItem();
		if (skill == null && !weapon.isRange() || skill != null && !skill.isMagic()) { return null; }
		final int spread = (int) player.calcStat(Stat.RANDOM_DAMAGE, 0, null, null);
		if (spread < 0 || spread >= 100) { throw new IllegalArgumentException("DIRECT_WEAPON_SPREAD_UNSUPPORTED"); }
		if (skill == null)
		{
			return new ImpactRolls(List.of(Formulas.captureTrainingRangedDamage(player, target, false, shot == DirectShot.SS),
				Formulas.captureTrainingRangedDamage(player, target, true, shot == DirectShot.SS)), spread,
				PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE ? 2 : 1, weapon.getItemType(), PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE,
				player.calculateDistance3D(target));
		}
		final boolean sps = shot == DirectShot.SPS, bss = shot == DirectShot.BSS;
		return new ImpactRolls(List.of(Formulas.captureTrainingDirectMagicDamage(player, target, skill, sps, bss, false, 0),
			Formulas.captureTrainingDirectMagicDamage(player, target, skill, sps, bss, true, 0),
			Formulas.captureTrainingDirectMagicDamage(player, target, skill, sps, bss, false, 1),
			Formulas.captureTrainingDirectMagicDamage(player, target, skill, sps, bss, false, 2)), spread,
			PlayerConfig.RANDOMIZE_MAGICAL_SKILL_DAMAGE ? 1 : 0, weapon.getItemType(), false, 0);
	}

	static String basicRefusal(Player player, Monster target, Weapon weapon, Ammo ammo)
	{
		if (!weapon.isRange() && !PhantomReserveShots055.supported(weapon.getItemType())) { return "UNSUPPORTED_BASIC_WEAPON"; }
		if (!attackRange(player, target)) { return "BASIC_OUTSIDE_RANGE"; }
		if (player.isPhysicalMuted()) { return "BASIC_PHYSICALLY_MUTED"; }
		if (!weapon.isRange()) { return null; }
		if (ammo.refusal() != null) { return ammo.refusal(); }
		if (weapon.getReducedMpConsume() > 0 && weapon.getReducedMpConsumeChance() > 0) { return "RANDOM_RANGED_MP_DISCOUNT"; }
		if (player.isRangeAttackingNow()) { return "RANGED_REUSE_ACTIVE"; }
		return player.getCurrentMp() < rangedMp(player, weapon) ? "RANGED_INSUFFICIENT_MP" : null;
	}

	static boolean skillRange(Player player, Monster target, Skill skill)
	{
		final int range = player.getMagicalAttackRange(skill);
		final int actorRadius = player.getTemplate().getCollisionRadius();
		final int escapeRange = skill.getEffectRange() > 0 ? skill.getEffectRange()
			: skill.getCastRange() < 0 && skill.getAffectRange() > 80 ? skill.getAffectRange() : 0;
		return (range < 0 || player.isInsideRadius2D(target, range + actorRadius + target.getTemplate().getCollisionRadius()))
			&& (escapeRange == 0 || player.isInsideRadius3D(target.getX(), target.getY(), target.getZ(), escapeRange + actorRadius));
	}

	static boolean skillReady(Player player, Monster target, Skill skill)
	{
		return skill != null && skill.isDamage() && !skill.isPvPOnly() && skill.getTargetType() == TargetType.ONE
			&& skill.isMagic() != skill.isPhysical() && skill.isMagic() == skill.useSpiritShot() && skill.isPhysical() == skill.useSoulShot()
			&& skill.matchesScalarWeaponConditions(player.getActiveWeaponItem())
			&& !player.isSkillDisabled(skill) && !(skill.isMagic() ? player.isMuted() : player.isPhysicalMuted())
			&& !target.isInvulAgainst(skill.getId(), skill.getLevel()) && skillRange(player, target, skill)
			&& skill.getHpConsume() == 0 && skill.getItemConsumeCount() == 0 && skill.getChargeConsumeCount() == 0
			&& skill.getMaxSoulConsumeCount() == 0
			&& player.getCurrentMp() >= player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill)
			&& (!PhantomPvpSkillSafety.requiresRear(skill) || !player.isInFrontOf(target))
			&& !target.isInsidePeaceZone(player)
			&& skill.checkCondition(player, target, false, false) && skill.checkCondition(player, target, true, false);
	}

	static int skillReuse(Player player, Skill skill)
	{
		final double rate = skill.isStaticReuse() || skill.isStatic() ? 1
			: player.calcStat(skill.isMagic() ? Stat.MAGIC_REUSE_RATE : Stat.P_REUSE, 1, null, null);
		return (int) ((int) (skill.getReuseDelay() * rate) * ClassBalanceConfig.SKILL_REUSE_MULTIPLIERS[player.getPlayerClass().getId()]);
	}

	static boolean randomSkillReuse(Player player, Skill skill)
	{
		if (skill.isStatic() || skillReuse(player, skill) <= 10) { return false; }
		final int mastery = (int) player.calcStat(Stat.SKILL_MASTERY, 0, null, null);
		return (mastery == 1 || mastery == 4) && player.calcStat(Stat.SKILL_MASTERY_RATE, 1, null, null)
			* ClassBalanceConfig.SKILL_MASTERY_CHANCE_MULTIPLIERS[player.getPlayerClass().getId()] > 0;
	}

	static boolean sceneReady(Player player, Monster target)
	{
		final var geo = GeoEngine.getInstance();
		return player.getTarget() == target && !player.isAttackDisabled() && !player.isAlikeDead()
			&& !player.isAttackingOrCastingNow() && player.getQueuedSkill() == null
			&& !player.isSitting() && !player.isMounted() && !player.isMoving() && !player.isInStoreMode()
			&& player.getAttackElement() < 0 && !target.isAlikeDead() && !target.isCastingNow()
			&& target.getCurrentHp() == target.getMaxHp() && target.getCurrentMp() == target.getMaxMp()
			&& player.getInstanceId() == target.getInstanceId() && geo.hasGeo(player.getX(), player.getY())
			&& geo.hasGeo(target.getX(), target.getY()) && geo.canSeeTarget(player, target);
	}

	static PhantomShotSimIndex.Key key(int classId, int level, int weapon, int npc, String mechanics, boolean prepares,
		PhantomReserveShots055.Stock physical, PhantomReserveShots055.Stock magic, PhantomShotSimIndex.Bands bands)
	{
		return new PhantomShotSimIndex.Key(classId, level, weapon, npc,
			PhantomCombatScenarioGenerator.digest(MODEL + '/' + POLICY + '/' + mechanics + '/' + prepares + '/' + physical.flags() + '/' + magic.flags()),
			physical.mode(), magic.mode(), physical.itemId(), physical.cost(), physical.keyCount(),
			magic.itemId(), magic.cost(), magic.keyCount(), bands);
	}
}
