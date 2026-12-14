package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Derive independent policy inputs by substituting stock opponents in an existing exact layout. */
final class AcademyInitialPolicyFixtures072
{
	static final String CONTRACT = "ACADEMY_INITIAL_POLICY_FIXTURES/1";
	static final String FILE = "initial-policy-representatives.tsv";
	static final String[] COLUMNS = { "driver", "sourceDriver", "stage", "opponentSlot", "stockOpponent" };

	record Choice(int slot, int definition) { }
	record Input(String driver, String source, Stage stage, Choice choice) { }

	private final Map<Integer, List<Integer>> ordinary = new HashMap<>();
	private final Map<Integer, List<Npc>> raid = new HashMap<>();
	private final Map<Integer, List<Integer>> bossesByWidth = new HashMap<>();

	AcademyInitialPolicyFixtures072()
	{
		for (var npc : AcademyActors.ordinaryTemplates())
		{
			if (!AcademyActors.epicMonsterForm(npc.getId()))
			{ ordinary.computeIfAbsent((int) npc.getLevel(), unused -> new ArrayList<>()).add(npc.getId()); }
		}
		final var bosses = NpcData.getInstance().getTemplates(npc -> npc.isType("RaidBoss") && npc.isTargetable()
			&& !npc.isUndying() && !npc.isFlying()).stream().sorted(Comparator.comparingInt(npc -> npc.getId())).toList();
		for (var boss : bosses)
		{
			final var roster = AcademyCoverage068.bossRoster(boss);
			if (roster.isEmpty() || roster.stream().anyMatch(npc -> !AcademyActors.combatNpcAvailable(npc.id()))) { continue; }
			raid.put(boss.getId(), roster);
			bossesByWidth.computeIfAbsent(roster.size(), unused -> new ArrayList<>()).add(boss.getId());
		}
	}

	static boolean supports(Recipe recipe)
	{
		if (recipe == null || recipe.holdout() || recipe.setup() == null) { return false; }
		final var setup = recipe.setup();
		return AcademyInitialComposition072.ordinaryScene(setup) && setup.linkedActors().isEmpty()
			&& setup.statuses().stream().allMatch(status -> status.source() < setup.left().size())
			&& setup.npcs().stream().allMatch(npc -> npc.equals(new Npc(npc.id(), npc.level(), 1000, npc.raidFocus())));
	}

	List<Choice> choices(Recipe source)
	{
		final var setup = source.setup();
		if (setup.encounter().equals("raid:stock"))
		{ return bossesByWidth.getOrDefault(setup.npcs().size(), List.of()).stream().map(id -> new Choice(0, id)).toList(); }
		final var choices = new ArrayList<Choice>();
		// Change the lead opponent first. Later slots provide independent party and group conditions.
		for (int slot = 0; slot < source.rightClasses().length; slot++)
		{
			final var opponent = setup.right().get(slot);
			if (opponent.gear() != null || opponent.beastShots() != null) { continue; }
			for (PlayerClass profession : PlayerClass.values())
			{
				if (lawful(profession, opponent.level())) { choices.add(new Choice(slot, profession.getId())); }
			}
		}
		for (int slot = 0; slot < setup.npcs().size(); slot++)
		{
			for (int id : ordinary.getOrDefault(setup.npcs().get(slot).level(), List.of()))
			{ choices.add(new Choice(slot, id)); }
		}
		return choices;
	}

	Recipe substitute(Objective parent, Recipe source, Choice choice, Stage phase)
	{
		if (!supports(source) || !parent.matchesFixture(source) || !parent.fixturePin().equals(Job.fixturePin(source))
			|| !parent.blindFixturePin().isEmpty() || choice.slot() < 0 || choice.slot() >= parent.rightSize()) { return null; }
		final var setup = source.setup();
		final int[] classes = source.rightClasses();
		final var npcs = new ArrayList<>(setup.npcs());
		final int slot = choice.slot(), definition = choice.definition();
		if (setup.encounter().equals("raid:stock"))
		{
			final var replacement = raid.get(definition);
			if (slot != 0 || replacement == null || replacement.size() != npcs.size() || npcs.getFirst().id() == definition) { return null; }
			final int focus = setup.raidFocusSlot();
			npcs.clear();
			npcs.addAll(replacement);
			if (focus >= 0)
			{
				final var preferred = npcs.get(focus);
				npcs.set(focus, new Npc(preferred.id(), preferred.level(), 1000, true));
			}
		}
		else if (classes.length > 0)
		{
			final var actor = setup.right().get(slot);
			if (actor.gear() != null || actor.beastShots() != null || classes[slot] == definition
				|| !lawful(PlayerClass.getPlayerClass(definition), actor.level())) { return null; }
			classes[slot] = definition;
		}
		else
		{
			final var prior = npcs.get(slot);
			if (prior.id() == definition || !ordinary.getOrDefault(prior.level(), List.of()).contains(definition)) { return null; }
			npcs.set(slot, new Npc(definition, prior.level()));
		}
		final var variant = new AcademyScenarioSpec(setup.left(), setup.right(), npcs, setup.encounter(), setup.statuses());
		final var recipe = new Recipe(source.arena(), source.leftClasses(), classes, source.level(), source.npcCount(),
			source.seed(), source.loadout(), source.durationSeconds(), false, source.fixtureSeed(), variant);
		return parent.matchesFixture(recipe) && phase == opponentPhase(recipe) ? recipe : null;
	}

	private static boolean lawful(PlayerClass profession, int level)
	{
		return profession != null && level >= Math.max(1, PhantomProgressionService.minimumProfessionLevel(profession.level()));
	}

	private static Stage opponentPhase(Recipe recipe)
	{
		final var setup = recipe.setup();
		final int[] classes = recipe.rightClasses();
		final var opponents = new ArrayList<String>();
		for (int i = 0; i < classes.length; i++) { opponents.add(classes[i] + ":" + setup.right().get(i).encode()); }
		for (var npc : setup.npcs()) { opponents.add(npc.id() + ":" + npc.level()); }
		opponents.sort(Comparator.naturalOrder());
		final String pin = PhantomCombatScenarioGenerator.digest(CONTRACT + "\n" + setup.encounter() + "\n" + String.join(",", opponents));
		return Stage.values()[Integer.parseInt(pin.substring(0, 6), 16) % Stage.values().length];
	}

	static String statePin(Recipe recipe)
	{
		return PhantomCombatScenarioGenerator.digest(recipe.arena() + "\n" + Arrays.toString(recipe.leftClasses()) + "\n"
			+ Arrays.toString(recipe.rightClasses()) + "\n" + recipe.setup().encode());
	}
}
