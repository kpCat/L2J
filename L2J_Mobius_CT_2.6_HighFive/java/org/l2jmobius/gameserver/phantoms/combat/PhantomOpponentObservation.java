/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;

/** A forecast built from CharInfo appearance and local, observable combat evidence. */
public record PhantomOpponentObservation(int classId, int minimumLevel, int estimatedLevel, int maximumLevel,
	int weaponGrade, int armorGrade, double effectivePool, double physicalDefense, double magicalDefense,
	double damagePerSecond, double burst, double reach, double confidence, boolean casting, boolean footAttack)
{
	public static PhantomOpponentObservation observe(Player observer, Creature target)
	{
		final boolean casting = target.announcesMagicCastAt(null);
		final boolean attacked = observer.recentPlayerAttackNanos(target.getObjectId()) > 0;
		if (!(target instanceof Player player))
		{
			return project(null, 0, 0, false, casting, attacked, true);
		}
		final String name = player.getName();
		final var clazz = name != null && name.equals(player.getAppearance().getVisibleName())
			&& player.getTransformationDisplayId() == 0 && !player.isTransformed() ? player.getPlayerClass() : null;
		final var inventory = player.getInventory();
		final var items = ItemData.getInstance();
		final var weapon = items.getTemplate(inventory.getPaperdollItemDisplayId(Inventory.PAPERDOLL_RHAND));
		int armor = 0;
		for (int slot : ArmorSlots.VISIBLE)
		{
			armor = Math.max(armor, grade(items.getTemplate(inventory.getPaperdollItemDisplayId(slot))));
		}
		return project(clazz, grade(weapon), armor, weapon instanceof Weapon known && known.getItemType().isRanged(),
			casting, attacked, false);
	}

	public static boolean observedFootAttack(Player player)
	{
		final int displayId = player.getInventory().getPaperdollItemDisplayId(Inventory.PAPERDOLL_RHAND);
		final var weapon = ItemData.getInstance().getTemplate(displayId);
		return player.isAttackingNow() && player.getTransformationDisplayId() == 0
			&& (displayId == 0 || weapon instanceof Weapon known && !known.getItemType().isRanged());
	}

	/** Compare time to danger with time to neutralize, using an own-class baseline for output. */
	public int relativeStrength(int actorLevel, double actorPool, double distance)
	{
		final double outgoing = 12 + actorLevel * 1.5 + actorLevel * actorLevel * 0.037;
		final double timeToNeutralize = effectivePool / outgoing;
		final double approach = Math.max(0, distance - reach) / 120;
		final double timeToDanger = approach + Math.max(0, actorPool - burst) / damagePerSecond;
		final double neutral = actorLevel * 10000.0 / estimatedLevel;
		final double forecast = 10000 * timeToDanger / Math.max(1, timeToNeutralize);
		return (int) Math.round(Math.clamp(neutral + confidence * (forecast - neutral), 0, 20000));
	}

	public static PhantomOpponentObservation project(PlayerClass clazz, int weaponGrade, int armorGrade,
		boolean rangedWeapon, boolean casting, boolean recentAttack, boolean summon)
	{
		final int tier = clazz == null ? -1 : Math.min(3, clazz.level());
		final int lower = switch (tier) { case 1 -> 20; case 2 -> 40; case 3 -> 76; default -> 1; };
		final int classEstimate = switch (tier) { case 0 -> 14; case 1 -> 31; case 2 -> 57; case 3 -> 81; default -> 43; };
		final int visibleGrade = Math.clamp(Math.max(weaponGrade, armorGrade), 0, 7);
		final int gearEstimate = switch (visibleGrade) { case 1 -> 24; case 2 -> 43; case 3 -> 54; case 4 -> 64;
			case 5 -> 76; case 6 -> 80; case 7 -> 84; default -> classEstimate; };
		final int level = Math.max(lower, (3 * classEstimate + gearEstimate) / 4);
		final boolean mage = clazz != null && clazz.isMage();
		final boolean ranged = rangedWeapon || mage || tier < 0 || casting;
		final double dps = (12 + level * 1.5 + level * level * 0.037 + weaponGrade * 11)
			* (mage ? 1.12 : 1) * (recentAttack ? 1.15 : 1);
		final double confidence = tier < 0 ? 0.25 : visibleGrade == 0 ? 0.44 : 0.56;
		final double pool = (140 + 22 * level + 0.95 * level * level) * (summon ? 0.72 : mage ? 0.88 : 1.12);
		return new PhantomOpponentObservation(clazz == null ? -1 : clazz.getId(), lower, level, 85, weaponGrade, armorGrade,
			pool, 22 + 5.8 * level + 24 * armorGrade, 24 + 6.1 * level,
			dps, casting ? dps * 2.4 : 0, ranged ? 650 : 100, confidence,
			casting, !ranged && recentAttack);
	}

	private static int grade(ItemTemplate item)
	{
		return item == null ? 0 : item.getCrystalType().getLevel();
	}

	private static final class ArmorSlots
	{
		private static final int[] VISIBLE = { Inventory.PAPERDOLL_LHAND, Inventory.PAPERDOLL_CHEST,
			Inventory.PAPERDOLL_LEGS, Inventory.PAPERDOLL_GLOVES, Inventory.PAPERDOLL_FEET };
	}
}
