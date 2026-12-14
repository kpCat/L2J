package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Family test inputs derived from a real ordinary PvE actor scene and its stock NPC roster. */
final class AcademyInitialRepresentative072
{
	static final String CONTRACT = "ACADEMY_INITIAL_REPRESENTATIVE/1";
	static final String FILE = "initial-representatives.tsv";
	static final String[] COLUMNS = { "driver", "sourceDriver", "stage", "initialNpcHpPermille" };

	record Input(String driver, String source, Stage stage, int hp) { }

	static List<Integer> hitPools(Stage stage)
	{
		return switch (stage)
		{
			case FIT -> List.of(900, 600);
			case QUALIFICATION -> List.of(850, 550);
			case BLIND -> List.of(800, 500);
		};
	}

	static boolean supports(Objective source, Recipe recipe)
	{
		final var setup = recipe.setup();
		return setup != null && !recipe.holdout() && source.domain() == 'o' && source.blindFixturePin().isEmpty()
			&& AcademyInitialComposition072.ordinarySource(source) && source.matchesFixture(recipe)
			&& Job.fixturePin(recipe).equals(source.fixturePin()) && setup.encounter().equals("ordinary")
			&& AcademyInitialComposition072.ordinaryScene(setup) && setup.linkedActors().isEmpty()
			&& setup.npcs().stream().allMatch(npc -> npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level())));
	}

	static Recipe recipe(Recipe original, int hp)
	{
		final var setup = original.setup();
		final var npcs = setup.npcs().stream().map(npc -> new AcademyScenarioSpec.Npc(npc.id(), npc.level(), hp)).toList();
		return new Recipe(original.arena(), original.leftClasses(), original.rightClasses(), original.level(), original.npcCount(),
			original.seed(), original.loadout(), original.durationSeconds(), false, original.fixtureSeed(),
			new AcademyScenarioSpec(setup.left(), setup.right(), npcs, setup.encounter(), setup.statuses()));
	}

	static String driver(Objective source, Recipe variant)
	{
		return source.id().substring(0, source.id().indexOf('^') + 1) + Job.fixturePin(variant);
	}

	static String state(Recipe variant)
	{
		// Distinct seed, duration or fixture layout cannot substitute for a distinct starting combat state.
		return variant.arena() + "\n" + java.util.Arrays.toString(variant.leftClasses()) + "\n" + variant.setup().encode();
	}

	private AcademyInitialRepresentative072() { }
}
