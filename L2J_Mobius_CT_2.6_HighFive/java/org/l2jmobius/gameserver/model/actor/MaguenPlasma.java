package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;

/** Stock Seed of Annihilation plasma progression and the corresponding combat buffs. */
public final class MaguenPlasma
{
	public static final int NPC = 18839;
	public static final int COLLECTOR = 15487;
	public static final int MACHINE = 9060;
	private static final int[] ELITES = { 22750, 22751, 22752, 22753, 22757, 22758, 22759, 22763, 22764, 22765 };

	public enum Family
	{
		BISTAKON(1, 6367, 6343), COKRAKON(2, 6368, 6365), REPTILIKON(3, 6369, 6366);

		private final int signal;
		private final int plasma;
		private final int bonus;

		Family(int signal, int plasma, int bonus)
		{
			this.signal = signal;
			this.plasma = plasma;
			this.bonus = bonus;
		}

		public int signal() { return signal; }
		public Skill plasma(int rank) { return SkillData.getInstance().getExactSkill(plasma, rank); }
		public Skill bonus(int rank) { return SkillData.getInstance().getExactSkill(bonus, rank); }
	}

	public record State(int bistakon, int cokrakon, int reptilikon)
	{
		public int count(Family family)
		{
			return switch (family)
			{
				case BISTAKON -> bistakon;
				case COKRAKON -> cokrakon;
				case REPTILIKON -> reptilikon;
			};
		}

		public Skill next(int signal)
		{
			for (var family : Family.values())
			{
				if (family.signal() != signal) { continue; }
				final int current = count(family);
				return current >= 0 && current < 3 ? family.plasma(current + 1) : null;
			}
			return null;
		}

		public boolean complete() { return bistakon + cokrakon + reptilikon == 3; }
		public boolean balanced() { return bistakon == 1 && cokrakon == 1 && reptilikon == 1; }

		public Family pure()
		{
			if (!complete()) { return null; }
			for (var family : Family.values())
			{
				if (count(family) == 3) { return family; }
			}
			return null;
		}
	}

	private MaguenPlasma() { }

	public static int[] elites() { return ELITES.clone(); }

	public static boolean elite(int id) { return java.util.Arrays.binarySearch(ELITES, id) >= 0; }

	public static boolean supplies(Creature source, Skill skill)
	{
		if (!(source instanceof org.l2jmobius.gameserver.model.actor.instance.Folk) || source.getId() != NPC || skill == null
			|| skill.getLevel() < 1 || skill.getLevel() > 3) { return false; }
		for (var family : Family.values())
		{
			if (family.plasma(skill.getLevel()) == skill || skill.getLevel() <= 2 && family.bonus(skill.getLevel()) == skill) { return true; }
		}
		return false;
	}

	public static State read(Player player)
	{
		return new State(rank(player, Family.BISTAKON), rank(player, Family.COKRAKON), rank(player, Family.REPTILIKON));
	}

	private static int rank(Player player, Family family)
	{
		final var info = player.getEffectList().getBuffInfoByAbnormalType(family.plasma(1).getAbnormalType());
		return info == null ? 0 : info.getSkill().getAbnormalLevel();
	}

	public static void clear(Player player)
	{
		for (var family : Family.values())
		{
			player.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, family.plasma(1).getAbnormalType());
		}
	}
}
