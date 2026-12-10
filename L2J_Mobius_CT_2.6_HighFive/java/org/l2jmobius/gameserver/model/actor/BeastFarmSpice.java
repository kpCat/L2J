package org.l2jmobius.gameserver.model.actor;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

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
	private static final Map<Npc, Integer> FEEDERS = Collections.synchronizedMap(new WeakHashMap<>());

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

	/** Each stock family has the young template followed by three Golden/Crystal pairs. */
	public static int stage(int npcId)
	{
		for (int young : YOUNG)
		{
			final int offset = npcId - young;
			if (offset >= 0 && offset <= 6) { return (offset + 1) / 2; }
		}
		return -1;
	}

	public static boolean fedBy(Npc beast, Player feeder)
	{
		return feeder != null && Integer.valueOf(feeder.getObjectId()).equals(FEEDERS.get(beast));
	}

	public static void recordGrowthFeeder(Npc beast, Player feeder)
	{
		if (beast instanceof FeedableBeast && feeder != null && beast.getInstanceId() == feeder.getInstanceId() && stage(beast.getId()) > 0)
		{ FEEDERS.put(beast, feeder.getObjectId()); }
	}

	public static void clearGrowthFeeder(Npc beast, Player feeder)
	{
		if (feeder != null) { FEEDERS.remove(beast, feeder.getObjectId()); }
	}

	public static void clearGrowthFeeder(Npc beast) { FEEDERS.remove(beast); }

	/** Admit a reachable stage in a private scene without starting a public Beast Farm event. */
	public static boolean admitAcademyGrowthStage(Npc beast, Player feeder)
	{
		if (!AcademyEffectTrace.privateOwner(feeder) || !(beast instanceof FeedableBeast) || !beast.isSpawned() || beast.isAlikeDead()
			|| beast.getInstanceId() != feeder.getInstanceId() || stage(beast.getId()) < 1 || stage(beast.getId()) > 2
			|| PlayerNativeWork.current(feeder.getNativeWorkOwner()) == null) { return false; }
		recordGrowthFeeder(beast, feeder);
		return fedBy(beast, feeder);
	}
}
