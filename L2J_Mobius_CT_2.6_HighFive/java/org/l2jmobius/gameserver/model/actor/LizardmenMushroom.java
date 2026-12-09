package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;

/** Common first-use behaviour of the Fantasy Mushroom on the Plains of the Lizardmen. */
public final class LizardmenMushroom
{
	public static final int NPC = 18864;
	public static final int SCOUT = 22768;
	public static final int MAGICIAN = 22773;
	public static final int PRESENTATION_ID = 6427;
	public static final int SHOCK_ID = 6622;
	public static final int RANK = 1;
	public static final int LURE_RADIUS = 1000;
	public static final int SHOCK_RADIUS = 200;
	public static final int DELAY_MILLIS = 4000;
	private static final SkillHolder PRESENTATION = new SkillHolder(PRESENTATION_ID, RANK);
	private static final SkillHolder SHOCK = new SkillHolder(SHOCK_ID, RANK);

	private LizardmenMushroom() { }

	public static boolean arm(Npc mushroom)
	{
		if (mushroom.getId() != NPC || mushroom.isAlikeDead() || !mushroom.isScriptValue(0)) { return false; }
		mushroom.setScriptValue(1);
		mushroom.setInvul(true);
		return true;
	}

	public static void attract(Npc mushroom, Attackable monster)
	{
		if (monster.getId() != SCOUT && monster.getId() != MAGICIAN) { return; }
		monster.setRunning();
		monster.getAI().setIntention(Intention.MOVE_TO, new Location(mushroom.getX(), mushroom.getY(), mushroom.getZ(), 0));
	}

	public static void announce(Npc mushroom)
	{
		mushroom.doCast(PRESENTATION.getSkill());
	}

	public static void shock(Npc mushroom, Attackable monster, Player attacker)
	{
		mushroom.setTarget(monster);
		mushroom.doCast(SHOCK.getSkill());
		monster.addDamageHate(attacker, 0, 999);
		monster.setRunning();
		monster.getAI().setIntention(Intention.ATTACK, attacker);
	}
}
