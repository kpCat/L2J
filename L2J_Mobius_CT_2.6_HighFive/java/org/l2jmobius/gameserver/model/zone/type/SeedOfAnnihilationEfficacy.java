package org.l2jmobius.gameserver.model.zone.type;

import java.util.List;

/** The three effective buffs rotated among the native Seed of Annihilation zones. */
public final class SeedOfAnnihilationEfficacy
{
	public static final List<Integer> ZONES = List.of(60006, 60007, 60008);
	public static final List<Integer> SKILLS = List.of(6443, 6444, 6442);

	private SeedOfAnnihilationEfficacy() { }

	public static int skillForDisplay(int display)
	{
		return display == 0 ? 0 : SKILLS.get(display - 1);
	}

	public static boolean supplies(int zone, int skill, int rank)
	{
		return rank == 1 && ZONES.contains(zone) && SKILLS.contains(skill);
	}
}
