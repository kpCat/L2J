package org.l2jmobius.gameserver.model.actor.instance;

import java.util.List;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.skill.Skill;

/** First reinforcement waves used by the ordinary raid scripts. */
public enum RaidReinforcements
{
	FLY_HALF(25720, 6832, 500, 1000, 0),
	FLY_QUARTER(25720, 6832, 250, 1000, 0),
	SHADOW_QUARTER(25722, 6835, 250, 1000, 5000);

	public static final int LOW_HP_CAST_SPEED_ID = 6915;
	public static final int LOW_HP_CAST_SPEED_RANK = 3;

	public record Member(int npc, int dx, int dy) { }

	private final int boss, marker, threshold, firstDelay, summonDelay;

	RaidReinforcements(int boss, int marker, int threshold, int firstDelay, int summonDelay)
	{
		this.boss = boss;
		this.marker = marker;
		this.threshold = threshold;
		this.firstDelay = firstDelay;
		this.summonDelay = summonDelay;
	}

	public int boss() { return boss; }
	public int marker() { return marker; }
	public int threshold() { return threshold; }
	public int firstDelay() { return firstDelay; }
	public int summonDelay() { return summonDelay; }
	public int arrival() { return firstDelay + summonDelay; }

	public static boolean describes(int boss, int marker)
	{
		for (var phase : values()) { if (phase.boss == boss && phase.marker == marker) { return true; } }
		return false;
	}

	public static boolean suppliesCastSpeed(int boss, Skill rank)
	{
		return boss == FLY_QUARTER.boss && rank != null && rank.getId() == LOW_HP_CAST_SPEED_ID
			&& rank.getLevel() == LOW_HP_CAST_SPEED_RANK && SkillData.getInstance().getExactSkill(LOW_HP_CAST_SPEED_ID, LOW_HP_CAST_SPEED_RANK) == rank;
	}

	public boolean ready(Npc npc)
	{
		return npc.getId() == boss && npc.getCurrentHp() < npc.getMaxHp() * (threshold / 1000.0);
	}

	public boolean accepts(int id) { return this == SHADOW_QUARTER ? id == 25730 || id == 25731 : id == 25734; }

	public List<Member> members(IntUnaryOperator random)
	{
		return this == SHADOW_QUARTER ? List.of(new Member(random.applyAsInt(2) < 1 ? 25730 : 25731, 150, 150))
			: List.of(new Member(25734, random.applyAsInt(150), random.applyAsInt(150)),
				new Member(25734, random.applyAsInt(150), random.applyAsInt(150)));
	}
}
