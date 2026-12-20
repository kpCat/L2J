package org.l2jmobius.gameserver.phantoms.combat;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.util.LocationUtil;

/** A paid physical opening. Never turn an unavailable shot into an uncharged training sample. */
final class AcademySoulshot089
{
	static final String INDEX = "03e77542763468f124ee3d5142dae20c67b75c151c9481cc92022ac6075722ff";
	static final String BASE = "54ac4e3524908bf5e5b25ad55f96cfc186296e78ccba90cfdfa3ea25f6d5a18a";
	static final String KEY = "PVE/READY/W:SWORD:NONE:SS:FRONT:NPC:T0";
	static final String DRIVER = "eb_53_2_2_0_0_0_0_22_sword@o11^eebd323b6191669a8d893b8cda6a204993fa370fbe728dbbb844769336bc9079";

	static void face(Player actor, Creature target, Creature enemy)
	{
		if (actor != target) { actor.setHeading(LocationUtil.calculateHeadingFrom(actor, target)); }
		enemy.setHeading(LocationUtil.calculateHeadingFrom(enemy, actor));
	}

	static String charge(Player actor, Creature enemy)
	{
		var weapon = actor.getActiveWeaponItem();
		if (weapon == null || weapon.getSoulShotCount() <= 0 || actor.isChargedShot(ShotType.SOULSHOTS))
		{ throw new AcademyActors.Unsupported("SS_WEAPON"); }
		for (int id : actor.getAutoSoulShot())
		{
			var stack = actor.getInventory().getItemByItemId(id);
			if (stack == null || !stack.isEtcItem() || !"SoulShots".equals(stack.getEtcItem().getHandlerName())) { continue; }
			long before = stack.getCount();
			actor.rechargeShots(true, false);
			String key = AcademyTactics.context(actor, enemy, false, null);
			if (!actor.isChargedShot(ShotType.SOULSHOTS) || before - stack.getCount() != weapon.getSoulShotCount()
				|| !KEY.equals(key)) { throw new AcademyActors.Unsupported("SS_PAYMENT_OR_CONTEXT:" + key); }
			return key;
		}
		throw new AcademyActors.Unsupported("SS_NO_STACK");
	}

	private AcademySoulshot089() { }
}
