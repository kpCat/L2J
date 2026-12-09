package org.l2jmobius.gameserver.model.actor.instance;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.skill.Skill;

/** One-time attack-speed phase of the ordinary Dragon Valley raid. */
public final class RaidLowHpAttackSpeed
{
	public static final int BOSS = 25719;
	public static final int SKILL = 6914;
	public static final int RANK = 3;
	public static final int THRESHOLD_PERMILLE = 300;
	private static final String CAST_FLAG = "CAST_FLAG";

	private RaidLowHpAttackSpeed() { }

	public static boolean supplies(int npcId, Skill rank)
	{
		return npcId == BOSS && rank != null && rank == SkillData.getInstance().getExactSkill(SKILL, RANK);
	}

	public static boolean belowThreshold(double hp, double maxHp)
	{
		return hp > 0 && hp < maxHp * (THRESHOLD_PERMILLE / 1000.0);
	}

	/** Claim the native cast after an attack has brought this boss below the threshold. */
	public static Skill claim(Npc npc)
	{
		if (npc.getId() != BOSS || !(npc instanceof RaidBoss)) { return null; }
		synchronized (npc)
		{
			if (npc.isAlikeDead() || !belowThreshold(npc.getCurrentHp(), npc.getMaxHp())
				|| npc.getVariables().getBoolean(CAST_FLAG, false)) { return null; }
			final var rank = SkillData.getInstance().getExactSkill(SKILL, RANK);
			if (rank == null || !rank.isActive()) { return null; }
			npc.getVariables().set(CAST_FLAG, true);
			return rank;
		}
	}
}
