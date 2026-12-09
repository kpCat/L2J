package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.actor.SeedInfinityWorms;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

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
		return rank == 1 && skill == switch (item)
		{
			case 13771 -> 2623;
			case 13772 -> 2624;
			case 13773 -> 2625;
			case 13774 -> 2626;
			case 13775 -> 2627;
			default -> -1;
		};
	}

	static boolean admits(int template, int item, int skill, int rank)
	{
		return itemRank(item, skill, rank) && templates().contains(template) && (item != 13771 || template == 119 || template == 120);
	}

	static List<Integer> cureSources(int item)
	{
		return switch (item)
		{
			case 13773 -> List.of(5870, 5879);
			case 13774 -> List.of(5866);
			case 13775 -> List.of(5873, 5870, 5866);
			default -> List.of();
		};
	}

	static void prepareCureSources(AcademyActors scene, AcademyScenarioSpec spec, int item)
	{
		final int template = template(spec.encounter());
		if (template == 0 || cureSources(item).isEmpty()) { return; }
		final var observer = scene.left().getFirst();
		final var world = InstanceManager.getInstance().getPlayerWorld(observer);
		if (!scene.contains(observer) || world == null || world.getInstanceId() != scene.instanceId()
			|| world.getTemplateId() != template || spec.statuses().isEmpty())
		{ throw new AcademyActors.Unsupported("EXACT_SEED_CURE_WORLD_OR_STATUS"); }
		final var allowed = cureSources(item);
		final int players = scene.left().size();
		for (var status : spec.statuses())
		{
			if (!allowed.contains(status.id()) || status.rank() != 1 || status.source() < players || status.recipient() != 0
				|| status.itemId() != 0 || status.acquire() || status.sourceLink() != null || status.recipientLink() != null)
			{ throw new AcademyActors.Unsupported("EXACT_SEED_CURE_SOURCE"); }
			final var monster = scene.monsters().get(status.source() - players);
			final var skill = SkillData.getInstance().getExactSkill(status.id(), status.rank());
			if (!scene.contains(monster) || !enemies(template).contains(monster.getId()) || skill == null || !AcademyScenario066.nativeStatus(skill))
			{ throw new AcademyActors.Unsupported("EXACT_SEED_CURE_NATIVE_RANK"); }
			if (skill.getId() == 5879)
			{
				if (monster.getId() != 22510 || monster.getKnownSkill(skill.getId()) != skill)
				{ throw new AcademyActors.Unsupported("EXACT_SEED_CURE_BLEED_LIMIT_SOURCE"); }
				continue;
			}
			// The inherited Seed AI selects these ranks dynamically, independently of the NPC's static XML skill list.
			monster.addSkill(skill);
		}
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
		final var candidates = SeedInfinityWorms.stageMonsters(template);
		return allies.size() >= 2 && allies.stream().allMatch(actor -> actor.level() >= 75)
			&& !opponents.isEmpty() && opponents.stream().allMatch(npc -> candidates.contains(npc.id()));
	}
}
