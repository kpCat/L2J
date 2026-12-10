package org.l2jmobius.gameserver.model.zone.type;

import org.l2jmobius.gameserver.model.actor.Npc;

/** Stock trigger and first wave of the Tower of Naia spore challenge. */
public final class NaiaSporeChallenge
{
	public static final int ELPY = 25604;
	public static final int BASIC_SPORE = 25613;
	public static final int FIRST_WAVE = 10;
	public static final int ZONE = 200100;
	public static final int SKILL = 4148;
	public static final int RANK = 12;

	private NaiaSporeChallenge() { }

	public static boolean supplies(EffectZone zone)
	{
		return zone != null && zone.getId() == ZONE && zone.getSkillLevel(SKILL) == RANK;
	}

	public static boolean unlocked(Npc elpy, EffectZone zone)
	{
		return elpy != null && elpy.getId() == ELPY && elpy.isMonster() && !elpy.isRaid() && elpy.isDead() && supplies(zone);
	}

	public static void activate(Npc elpy, EffectZone zone)
	{
		if (unlocked(elpy, zone)) { zone.setEnabled(true); }
	}
}
