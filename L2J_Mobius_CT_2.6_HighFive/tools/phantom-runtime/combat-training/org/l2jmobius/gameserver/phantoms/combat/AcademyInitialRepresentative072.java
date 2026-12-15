package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;

/** Independent starting health inputs on the same stock actor roster and event source. */
final class AcademyInitialRepresentative072
{
	static final String CONTRACT = "ACADEMY_INITIAL_REPRESENTATIVE/3";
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
		return AcademyInitialComposition072.ordinarySource(source) && exactSource(source, recipe)
			&& (ordinaryPve(source, setup) || setup.npcs().stream().anyMatch(AcademyInitialRepresentative072::variableHealth)
				&& stockEvent(source, recipe) != null);
	}

	static boolean supportsAdmission(Objective source, Recipe recipe)
	{
		if (supports(source, recipe)) { return true; }
		final var setup = recipe.setup();
		final var provider = AcademyStockDispatch072.provider(source);
		return provider != null && provider != AcademyStockDispatch072.Provider.SUMMON && exactSource(source, recipe)
			&& (ordinaryPve(source, setup) || revival(setup) && setup.npcs().stream().anyMatch(AcademyInitialRepresentative072::variableHealth));
	}

	private static boolean exactSource(Objective source, Recipe recipe)
	{
		return recipe.setup() != null && !recipe.holdout() && source.blindFixturePin().isEmpty()
			&& source.matchesFixture(recipe) && Job.fixturePin(recipe).equals(source.fixturePin());
	}

	static boolean revival(AcademyScenarioSpec setup)
	{
		return setup != null && setup.revival() != null;
	}

	private static boolean ordinaryPve(Objective source, AcademyScenarioSpec setup)
	{
		return source.domain() == 'o' && setup.encounter().equals("ordinary") && AcademyInitialComposition072.ordinaryScene(setup)
			&& setup.linkedActors().isEmpty() && setup.npcs().stream().allMatch(npc -> npc.equals(new Npc(npc.id(), npc.level())));
	}

	private static boolean variableHealth(Npc npc)
	{
		return npc.hpPermille() == 1000 && npc.pull() == null && npc.herbItem() == 0 && npc.plasma() == null;
	}

	private static AcademyInitialPrivateDispatch072.Boundary stockEvent(Objective source, Recipe recipe)
	{
		final var boundary = AcademyInitialPrivateDispatch072.boundary(source, recipe,
			AcademyMechanisticModel.rank(source.first(), source.firstRank()));
		return boundary != null && boundary.route() == AcademyInitialPrivateDispatch072.Route.STOCK_EVENT ? boundary : null;
	}

	static Recipe recipe(Objective source, Recipe original, int hp)
	{
		final var setup = original.setup();
		final var npcs = setup.npcs().stream().map(npc -> variableHealth(npc) ? new Npc(npc.id(), npc.level(), hp, npc.raidFocus()) : npc).toList();
		final AcademyScenarioSpec variantSetup;
		try
		{
			variantSetup = new AcademyScenarioSpec(setup.left(), setup.right(), npcs, setup.encounter(), setup.statuses(), setup.npcCast(),
				setup.reagentCast(), setup.trapCast(), setup.cubicMode(), setup.supportGrant(), setup.petMeal(), setup.petCall(), setup.revival());
		}
		catch (IllegalArgumentException invalid)
		{
			if ("ACADEMY_EXACT_ROSTER".equals(invalid.getMessage())) { return null; }
			throw invalid;
		}
		final var variant = new Recipe(original.arena(), original.leftClasses(), original.rightClasses(), original.level(), original.npcCount(),
			original.seed(), original.loadout(), original.durationSeconds(), false, original.fixtureSeed(), variantSetup);
		if (ordinaryPve(source, setup)) { return variant; }
		final var event = stockEvent(source, original);
		if (event != null)
		{
			return event.equals(stockEvent(AcademyObjectivePlan.decode(driver(source, variant)), variant)) ? variant : null;
		}
		// Revival prepares the player. NPC cast executors may replace the NPC's initial health.
		return revival(setup) ? variant : null;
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
