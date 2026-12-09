package org.l2jmobius.gameserver.model.actor;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The cast selected on a successful infection roll by a Hot Springs monster. */
public final class HotSpringsDisease
{
	public static final int CHANCE = 10;
	public static final int MAX_RANK = 10;

	private static final int MALARIA = 4554;
	private static final List<Integer> RHEUMATISM = List.of(MALARIA, 4551);
	private static final List<Integer> CHOLERA = List.of(MALARIA, 4552);
	private static final List<Integer> FLU = List.of(MALARIA, 4553);

	private HotSpringsDisease() { }

	public static List<Integer> diseases(int npcId)
	{
		return switch (npcId)
		{
			case 21314, 21321 -> RHEUMATISM;
			case 21316, 21319 -> CHOLERA;
			case 21317, 21322 -> FLU;
			default -> List.of();
		};
	}

	public static Skill next(Npc source, Creature target, int diseaseId)
	{
		if (!diseases(source.getId()).contains(diseaseId)) { return null; }
		final var info = target.getEffectList().getBuffInfoBySkillId(diseaseId);
		final int level = info == null ? 1 : Math.min(MAX_RANK, info.getSkill().getLevel() + 1);
		return SkillData.getInstance().getExactSkill(diseaseId, level);
	}

	public static boolean infect(Npc source, Creature target, Skill expected)
	{
		if (expected == null || next(source, target, expected.getId()) != expected || source.isCastingNow()
			|| !source.checkDoCastConditions(expected)) { return false; }
		source.setTarget(target);
		source.doCast(expected);
		return true;
	}
}
