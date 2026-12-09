package org.l2jmobius.gameserver.model.actor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;

/** Skill attempts issued by the Plains of the Lizardmen kill-reward script. */
public final class LizardmenKillSupport
{
	private static final SkillHolder LIFE = new SkillHolder(6625, 1);
	private static final SkillHolder LIFE_POWER = new SkillHolder(6626, 2);
	private static final SkillHolder LIFE_FULL = new SkillHolder(6627, 3);
	private static final SkillHolder MANA = new SkillHolder(6628, 1);
	private static final SkillHolder MANA_POWER = new SkillHolder(6629, 2);
	private static final SkillHolder MANA_FULL = new SkillHolder(6630, 3);
	private static final SkillHolder POWER = new SkillHolder(6631, 1);
	private static final SkillHolder ATTACK_SPEED = new SkillHolder(6633, 1);
	private static final SkillHolder CRITICAL_RATE = new SkillHolder(6635, 1);
	private static final SkillHolder SPEED = new SkillHolder(6636, 1);
	private static final SkillHolder MYSTERY = new SkillHolder(6638, 1);
	private static final SkillHolder CRITICAL_DAMAGE = new SkillHolder(6639, 1);
	private static final SkillHolder VITALITY = new SkillHolder(6640, 1);
	private static final SkillHolder RANGE = new SkillHolder(6674, 1);
	private static final List<SkillHolder> GENERAL = List.of(POWER, ATTACK_SPEED, CRITICAL_RATE, CRITICAL_DAMAGE, RANGE);
	private static final List<SkillHolder> RANKS = List.of(LIFE, LIFE_POWER, LIFE_FULL, MANA, MANA_POWER, MANA_FULL,
		POWER, ATTACK_SPEED, CRITICAL_RATE, SPEED, MYSTERY, CRITICAL_DAMAGE, VITALITY, RANGE);

	/** Each transcript follows the same draw order as the game script. */
	public enum Preset
	{
		NO_REWARD(99),
		LIFE(42, 99), LIFE_POWER(42, 45), LIFE_FULL(42, 7),
		POWER(25, 99, 0), ATTACK_SPEED(25, 99, 1), CRITICAL_RATE(25, 99, 2),
		CRITICAL_DAMAGE(25, 99, 3), RANGE(25, 99, 4),
		MANA_SPEED(11, 99, 99, 99, 0), MANA_POWER_MYSTERY(11, 99, 60, 6, 1), MANA_FULL_VITALITY(11, 99, 8, 3, 2),
		EXTRA_RANGE(10, 99, 99, 99, 0),
		RARE_POWER(1, 99, 99, 99, 0, 34), RARE_RANGE(1, 99, 99, 99, 0, 66), RARE_POOLS(1, 99, 99, 99, 0, 67);

		private final int gate;
		private final int[] draws;

		Preset(int gate, int... draws)
		{
			this.gate = gate;
			this.draws = draws;
		}

		public List<SkillHolder> attempts()
		{
			final var values = new ArrayList<SkillHolder>();
			final int[] consumed = { 0 };
			dispatch(gate, bound ->
			{
				final int index = consumed[0]++;
				if (index >= draws.length || draws[index] < 0 || draws[index] >= bound)
				{ throw new IllegalStateException("LIZARDMEN_KILL_DRAW"); }
				return draws[index];
			}, values::add);
			if (consumed[0] != draws.length) { throw new IllegalStateException("LIZARDMEN_KILL_UNUSED_DRAW"); }
			return List.copyOf(values);
		}
	}

	private LizardmenKillSupport() { }

	public static List<SkillHolder> ranks() { return RANKS; }

	public static boolean supplies(Skill rank)
	{
		return rank != null && RANKS.stream().anyMatch(ref -> ref.getSkillId() == rank.getId() && ref.getSkillLevel() == rank.getLevel()
			&& ref.getSkill() == rank);
	}

	public static boolean eligible(int npc) { return npc >= 22768 && npc <= 22774; }

	public static void dispatch(int gate, IntUnaryOperator random, Consumer<SkillHolder> cast)
	{
		if (gate <= 42) { cast.accept(tier(random.applyAsInt(100), 7, 45, LIFE, LIFE_POWER, LIFE_FULL)); }
		if (gate <= 11)
		{
			cast.accept(tier(random.applyAsInt(100), 8, 60, MANA, MANA_POWER, MANA_FULL));
			cast.accept(tier(random.applyAsInt(100), 3, 6, SPEED, MYSTERY, VITALITY));
		}
		if (gate <= 25) { cast.accept(GENERAL.get(random.applyAsInt(GENERAL.size()))); }
		if (gate <= 10) { cast.accept(RANGE); }
		if (gate <= 1)
		{
			final int jackpot = random.applyAsInt(100);
			if (jackpot <= 34)
			{
				cast.accept(POWER);
				cast.accept(ATTACK_SPEED);
				cast.accept(CRITICAL_RATE);
			}
			else if (jackpot < 67) { cast.accept(RANGE); }
			else
			{
				cast.accept(LIFE_FULL);
				cast.accept(MANA_FULL);
			}
		}
	}

	private static SkillHolder tier(int draw, int high, int middle, SkillHolder low, SkillHolder mid, SkillHolder top)
	{
		return draw <= high ? top : draw <= middle ? mid : low;
	}
}
