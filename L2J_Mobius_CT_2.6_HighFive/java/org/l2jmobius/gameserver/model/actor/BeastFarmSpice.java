package org.l2jmobius.gameserver.model.actor;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.instance.FeedableBeast;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;

/** The six exact Freya Beast Farm spices. Growth and taming are resolved by BeastFarm.onSkillSee. */
public final class BeastFarmSpice
{
	public static final List<Integer> YOUNG = List.of(18873, 18880, 18887, 18894);
	public static final int FIRST_ITEM = 15474;
	public static final int LAST_ITEM = 15479;
	private static final int FIRST_RANK_ID = 9049;

	private BeastFarmSpice() { }

	public static Skill rank(EtcItem item)
	{
		if (item == null || item.getId() < FIRST_ITEM || item.getId() > LAST_ITEM || !"ItemSkills".equals(item.getHandlerName())
			|| item.getDefaultAction() != ActionType.SKILL_REDUCE || !item.hasSkills() || item.getSkills().length != 1) { return null; }
		final var holder = item.getSkills()[0];
		final var rank = holder == null ? null : SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
		return matches(item.getId(), rank) ? rank : null;
	}

	public static boolean matches(int item, Skill rank)
	{
		return rank != null && matches(item, rank.getId(), rank.getLevel()) && rank.getItemConsumeId() == item && rank.getItemConsumeCount() == 1
			&& rank.isStatic() && rank.getTargetType() == TargetType.ONE;
	}

	public static boolean matches(int item, int skill, int rank)
	{
		return item >= FIRST_ITEM && item <= LAST_ITEM && skill == FIRST_RANK_ID + item - FIRST_ITEM && rank == 1;
	}

	public static boolean accepts(Npc target, Skill rank)
	{
		return target instanceof FeedableBeast && target.getId() >= YOUNG.getFirst() && target.getId() <= 18900
			&& rank != null && matches(rank.getItemConsumeId(), rank)
			&& (rank.getItemConsumeId() <= FIRST_ITEM + 1 || YOUNG.contains(target.getId()));
	}
}
