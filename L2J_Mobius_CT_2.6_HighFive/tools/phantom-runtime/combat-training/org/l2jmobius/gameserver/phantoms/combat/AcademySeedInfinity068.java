package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

/** Stock instance admission for exercises involving Seed of Infinity consumables. */
public final class AcademySeedInfinity068
{
	private AcademySeedInfinity068() { }

	static List<Integer> templates() { return List.of(115, 116, 119, 120, 121, 122); }

	static String encounter(int template) { return "seed:" + template; }

	public static int template(String encounter)
	{
		return switch (encounter)
		{
			case "seed:115" -> 115;
			case "seed:116" -> 116;
			case "seed:119" -> 119;
			case "seed:120" -> 120;
			case "seed:121" -> 121;
			case "seed:122" -> 122;
			default -> 0;
		};
	}

	static boolean itemRank(int item, int skill, int rank)
	{
		return rank == 1 && (item == 13771 && skill == 2623 || item == 13772 && skill == 2624);
	}

	static boolean admits(int template, int item, int skill, int rank)
	{
		return itemRank(item, skill, rank) && templates().contains(template) && (item == 13772 || template == 119 || template == 120);
	}

	static List<Integer> enemies(int template)
	{
		return switch (template)
		{
			case 115, 116 -> List.of(22509, 22510);
			case 119, 120 -> List.of(22516, 22522);
			case 121, 122 -> List.of(22520, 22522);
			default -> List.of();
		};
	}

	static boolean roster(int template, List<AcademyScenarioSpec.Actor> allies, List<AcademyScenarioSpec.Npc> opponents)
	{
		final var candidates = enemies(template);
		return allies.size() >= 2 && allies.stream().allMatch(actor -> actor.level() >= 75)
			&& !opponents.isEmpty() && opponents.stream().allMatch(npc -> candidates.contains(npc.id()));
	}
}
