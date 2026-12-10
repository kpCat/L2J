package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The stock low-HP self-cast of Gustav in Devastated Castle. */
public final class DevastatedCastlePhase
{
	public static final int GUSTAV = 35410;
	public static final int WINDOW = 4235;

	private DevastatedCastlePhase() { }

	public static Skill rank() { return SkillData.getInstance().getExactSkill(WINDOW, 1); }

	public static boolean permits(Npc npc)
	{
		return npc instanceof Monster && npc.getId() == GUSTAV && !npc.isAlikeDead()
			&& !npc.isCastingNow() && npc.getCurrentHp() < npc.getMaxHp() / 12;
	}

	public static void cast(Npc npc, Skill rank)
	{
		if (rank != null && rank == rank() && permits(npc)) { npc.getAI().setIntention(Intention.CAST, rank, npc); }
	}
}
