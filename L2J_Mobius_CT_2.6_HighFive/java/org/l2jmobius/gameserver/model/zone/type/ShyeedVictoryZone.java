package org.l2jmobius.gameserver.model.zone.type;

import org.l2jmobius.gameserver.model.actor.Npc;

/** The shorter-lived benefit unlocked by defeating the ordinary raid at Stakato Nest. */
public final class ShyeedVictoryZone
{
	public static final int BOSS = 25671;
	public static final int ZONE = 200105;
	public static final int SKILL = 6171;
	public static final int RANK = 1;

	private ShyeedVictoryZone() { }

	public static boolean supplies(EffectZone zone)
	{
		return zone != null && zone.getId() == ZONE && zone.getSkillLevel(SKILL) == RANK;
	}

	public static boolean unlocked(Npc boss, EffectZone zone)
	{
		return boss != null && boss.getId() == BOSS && boss.isRaid() && boss.isDead() && supplies(zone);
	}

	public static void activate(Npc boss, EffectZone zone)
	{
		if (unlocked(boss, zone)) { zone.setEnabled(true); }
	}
}
