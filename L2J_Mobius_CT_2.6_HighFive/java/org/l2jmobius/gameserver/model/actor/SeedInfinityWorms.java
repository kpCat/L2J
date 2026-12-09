package org.l2jmobius.gameserver.model.actor;

import java.util.List;
import java.util.stream.IntStream;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The Worm calls and the ordinary Seed of Infinity mobs with a stock precursor. */
public final class SeedInfinityWorms
{
	private static final List<Integer> SINGLE_RANKS = IntStream.rangeClosed(1, 10).boxed().toList();

	private SeedInfinityWorms() { }

	public static List<Integer> ranks(int id)
	{
		return switch (id)
		{
			case 5866, 5870 -> SINGLE_RANKS;
			case 5867 -> List.of(3, 10);
			case 5868, 5869, 5871, 5872 -> List.of(3, 7, 10);
			default -> List.of();
		};
	}

	public static boolean direct(int id)
	{
		return id == 5866 || id == 5870;
	}

	public static int primer(int id)
	{
		return id >= 5866 && id <= 5869 ? 5869 : id >= 5870 && id <= 5872 ? 5872 : 0;
	}

	public static int activeLevel(Creature target, int id)
	{
		final int primer = primer(id);
		if (primer == 0) { return 0; }
		final var active = target.getEffectList().getBuffInfoByAbnormalType(primer == 5869 ? AbnormalType.POISON : AbnormalType.BLEEDING);
		return active != null && active.isInUse() && active.getTime() > 0 ? active.getSkill().getAbnormalLevel() : 0;
	}

	/** Resolve the follow-up from the target's occupied slot and current HP after the precursor. */
	public static int selectRank(int id, int activeLevel, double hp, double maxHp)
	{
		if (primer(id) == 0 || activeLevel < 0 || activeLevel > 10 || !(hp > 0) || !(maxHp > 0)) { return 0; }
		if (!direct(id))
		{
			if (activeLevel < 8) { return 3; }
			if (activeLevel == 8) { return id == 5867 ? 3 : 7; }
			return activeLevel == 9 ? 10 : 0;
		}
		if (activeLevel <= 8) { return hp <= maxHp * .30 ? 3 : hp <= maxHp * .60 ? 2 : 1; }
		if (activeLevel == 9) { return hp <= maxHp * .30 ? 7 : hp <= maxHp * .60 ? 6 : hp <= maxHp * .90 ? 5 : 4; }
		return hp <= maxHp * .30 ? 10 : hp <= maxHp * .60 ? 9 : 8;
	}

	public static List<Integer> stageMonsters(int template)
	{
		return switch (template)
		{
			case 115, 116 -> List.of(22509, 22510, 22511, 22512, 22513, 22514, 22515);
			case 119, 120, 121 -> List.of(22516, 22520, 22522, 22524, 22526, 22532);
			case 122 -> List.of(22516, 22520, 22522, 22523, 22524, 22526, 22532);
			default -> List.of();
		};
	}

	public static Skill precursor(NpcTemplate template, int skill)
	{
		final var ids = switch (skill)
		{
			case 5866 -> List.of(5894, 5895, 5896);
			case 5867 -> List.of(5903, 5899);
			case 5868 -> List.of(5898);
			case 5869 -> List.of(5905, 5904);
			case 5870 -> List.of(5878, 5883, 5889, 5880, 5881, 5891);
			case 5871 -> List.of(5884, 5885);
			case 5872 -> List.of(5886, 5887, 5890);
			default -> List.<Integer>of();
		};
		for (int id : ids)
		{
			final var rank = template.getSkills().get(id);
			if (rank != null && rank.isActive()) { return rank; }
		}
		return null;
	}

	public static boolean available(Player observer, Monster source, Skill skill)
	{
		if (skill == null || !ranks(skill.getId()).contains(skill.getLevel())
			|| !AcademyEffectTrace.privateOwner(observer) || !source.isSpawned() || source.isAlikeDead()
			|| source.getInstanceId() != observer.getInstanceId()
			|| SkillData.getInstance().getExactSkill(skill.getId(), skill.getLevel()) != skill) { return false; }
		final var world = InstanceManager.getInstance().getPlayerWorld(observer);
		return world != null && world.getInstanceId() == source.getInstanceId()
			&& stageMonsters(world.getTemplateId()).contains(source.getId()) && precursor(source.getTemplate(), skill.getId()) != null;
	}
}
