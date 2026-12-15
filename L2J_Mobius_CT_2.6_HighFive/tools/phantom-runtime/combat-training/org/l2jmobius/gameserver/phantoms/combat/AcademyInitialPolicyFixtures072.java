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
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Derive independent policy inputs while retaining the roles and shape of the source scene. */
final class AcademyInitialPolicyFixtures072
{
	private static final String OPPONENT_CONTRACT = "ACADEMY_INITIAL_POLICY_FIXTURES/1";
	private static final String PARTY_LOADOUT_CONTRACT = "ACADEMY_INITIAL_POLICY_FIXTURES/2";
	private static final String NPC_CAST_PARTY_CONTRACT = "ACADEMY_INITIAL_POLICY_FIXTURES/4";
	static final String CONTRACT = "ACADEMY_INITIAL_POLICY_FIXTURES/6";
	static final String FILE = "initial-policy-representatives.tsv";
	static final String[] LEGACY_COLUMNS = { "driver", "sourceDriver", "stage", "opponentSlot", "stockOpponent" };
	static final String[] COLUMNS = { "driver", "sourceDriver", "stage", "variation", "slot", "definitionOrOtherSlot" };

	enum Variation
	{
		OPPONENT, PARTY_LOADOUT, NPC_CAST_SOURCE, NPC_CAST_PARTY_MEMBER, LEAD_STARTING_HP, LEAD_HP_BOUNDARY;

		boolean variesStartingHealth()
		{
			return this == LEAD_STARTING_HP || this == LEAD_HP_BOUNDARY;
		}
	}
	record Choice(Variation variation, int slot, int value)
	{
		Choice(int slot, int definition) { this(Variation.OPPONENT, slot, definition); }
	}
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
		return (AcademyInitialComposition072.ordinaryScene(setup) || boundNpcCast(setup)) && setup.linkedActors().isEmpty()
			&& setup.statuses().stream().allMatch(status -> status.source() < setup.left().size())
			&& setup.npcs().stream().allMatch(npc -> npc.equals(new Npc(npc.id(), npc.level(), 1000, npc.raidFocus())));
	}

	private static boolean boundNpcCast(AcademyScenarioSpec setup)
	{
		return setup.npcCast() != null && (setup.encounter().equals("ordinary") || setup.encounter().equals("raid:stock"))
			&& setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses(), setup.npcCast()));
	}

	static List<Choice> startingHealthChoices(Recipe recipe, Stage phase)
	{
		if (recipe == null || recipe.holdout() || recipe.setup() == null || recipe.setup().left().isEmpty()
			|| recipe.setup().left().getFirst().initialHpPermille() != 0) { return List.of(); }
		return switch (phase)
		{
			case FIT -> List.of(new Choice(Variation.LEAD_STARTING_HP, 0, 920), new Choice(Variation.LEAD_STARTING_HP, 0, 620));
			case QUALIFICATION -> List.of(new Choice(Variation.LEAD_STARTING_HP, 0, 870), new Choice(Variation.LEAD_STARTING_HP, 0, 570));
			case BLIND -> List.of(new Choice(Variation.LEAD_STARTING_HP, 0, 820), new Choice(Variation.LEAD_STARTING_HP, 0, 520));
		};
	}

	/** Reserve actual resource states after the existing inputs. Phases have disjoint HP values. */
	static List<Choice> additionalStartingHealthChoices(Recipe recipe, Stage phase)
	{
		if (startingHealthChoices(recipe, phase).isEmpty()) { return List.of(); }
		final int shift = 13 * phase.ordinal();
		return java.util.stream.IntStream.of(988, 688, 958, 658, 928, 628, 898, 598, 808, 478, 778, 448)
			.mapToObj(hp -> new Choice(Variation.LEAD_HP_BOUNDARY, 0, hp - shift)).toList();
	}

	List<Choice> choices(Recipe source)
	{
		if (!supports(source)) { return List.of(); }
		final var setup = source.setup();
		final var choices = new ArrayList<Choice>();
		if (boundNpcCast(setup))
		{
			final var cast = setup.npcCast();
			final var rank = AcademyMechanisticModel.rank(cast.id(), cast.rank());
			if (rank == null) { return List.of(); }
			final boolean raidCast = setup.encounter().equals("raid:stock");
			final var templates = raidCast ? bossesByWidth.getOrDefault(setup.npcs().size(), List.of())
				: ordinary.getOrDefault(setup.npcs().get(cast.source()).level(), List.of());
			for (int id : templates)
			{
				final int actor = raidCast ? raid.get(id).get(cast.source()).id() : id;
				if (actor != setup.npcs().get(cast.source()).id() && NpcData.getInstance().getTemplate(actor).getSkills().get(cast.id()) == rank)
				{
					choices.add(new Choice(Variation.NPC_CAST_SOURCE, cast.source(), id));
				}
			}
			for (int slot = 1; slot < setup.left().size(); slot++)
			{
				if (!canReplacePartyMember(setup, slot)) { continue; }
				final int level = setup.left().get(slot).level();
				for (var profession : PlayerClass.values())
				{
					if (lawful(profession, level)) { choices.add(new Choice(Variation.NPC_CAST_PARTY_MEMBER, slot, profession.getId())); }
				}
			}
			return choices;
		}
		if (setup.encounter().equals("raid:stock"))
		{
			for (int id : bossesByWidth.getOrDefault(setup.npcs().size(), List.of())) { choices.add(new Choice(0, id)); }
		}
		else
		{
			// Change the lead opponent first. Later slots provide independent party and group conditions.
			for (int slot = 0; slot < setup.right().size(); slot++)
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
		}
		for (int first = 1; first < setup.left().size(); first++)
		{
			for (int second = first + 1; second < setup.left().size(); second++)
			{
				if (canSwapLoadouts(source, first, second)) { choices.add(new Choice(Variation.PARTY_LOADOUT, first, second)); }
			}
		}
		return choices;
	}

	Recipe substitute(Objective parent, Recipe source, Choice choice, Stage phase)
	{
		if (!parent.matchesFixture(source) || !parent.fixturePin().equals(Job.fixturePin(source))
			|| !parent.blindFixturePin().isEmpty()) { return null; }
		if (choice.variation() == Variation.LEAD_STARTING_HP)
		{ return parent.component() && startingHealthChoices(source, phase).contains(choice) ? substituteStartingHealth(source, choice.value()) : null; }
		if (choice.variation() == Variation.LEAD_HP_BOUNDARY)
		{ return parent.component() && additionalStartingHealthChoices(source, phase).contains(choice) ? substituteStartingHealth(source, choice.value()) : null; }
		if (!supports(source)) { return null; }
		if (choice.variation() == Variation.NPC_CAST_SOURCE) { return substituteNpcCastSource(parent, source, choice, phase); }
		if (choice.variation() == Variation.NPC_CAST_PARTY_MEMBER) { return substituteNpcCastPartyMember(parent, source, choice, phase); }
		if (source.setup().npcCast() != null) { return null; }
		if (choice.variation() == Variation.PARTY_LOADOUT) { return swapLoadouts(parent, source, choice, phase); }
		if (choice.slot() < 0 || choice.slot() >= parent.rightSize()) { return null; }
		final var setup = source.setup();
		final int[] classes = source.rightClasses();
		final var npcs = new ArrayList<>(setup.npcs());
		final int slot = choice.slot(), definition = choice.value();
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

	private static Recipe substituteStartingHealth(Recipe source, int hp)
	{
		final var setup = source.setup();
		final var left = new ArrayList<>(setup.left());
		final var lead = left.getFirst();
		left.set(0, new Actor(lead.level(), lead.loadout(), lead.gear(), lead.beastShots(), hp));
		final var variant = new AcademyScenarioSpec(left, setup.right(), setup.npcs(), setup.encounter(), setup.statuses(), setup.npcCast(),
			setup.reagentCast(), setup.trapCast(), setup.cubicMode(), setup.supportGrant(), setup.petMeal(), setup.petCall(), setup.revival());
		return new Recipe(source.arena(), source.leftClasses(), source.rightClasses(), source.level(), source.npcCount(),
			source.seed(), source.loadout(), source.durationSeconds(), false, source.fixtureSeed(), variant);
	}

	private Recipe substituteNpcCastSource(Objective parent, Recipe source, Choice choice, Stage phase)
	{
		final var setup = source.setup();
		if (!boundNpcCast(setup) || parent.first() != setup.npcCast().id() || parent.firstRank() != setup.npcCast().rank()) { return null; }
		final var cast = setup.npcCast();
		if (choice.slot() != cast.source()) { return null; }
		final int definition = choice.value();
		final var npcs = new ArrayList<>(setup.npcs());
		final var prior = npcs.get(cast.source());
		if (setup.encounter().equals("raid:stock"))
		{
			final var replacement = raid.get(definition);
			if (replacement == null || replacement.size() != npcs.size() || npcs.getFirst().id() == definition) { return null; }
			npcs.clear();
			npcs.addAll(replacement);
			final int focus = setup.raidFocusSlot();
			if (focus >= 0)
			{
				final var selected = npcs.get(focus);
				npcs.set(focus, new Npc(selected.id(), selected.level(), 1000, true));
			}
		}
		else
		{
			if (!ordinary.getOrDefault(prior.level(), List.of()).contains(definition)) { return null; }
			npcs.set(cast.source(), new Npc(definition, prior.level(), 1000, prior.raidFocus()));
		}
		final int actual = npcs.get(cast.source()).id();
		final var rank = AcademyMechanisticModel.rank(cast.id(), cast.rank());
		if (rank == null || actual == prior.id() || NpcData.getInstance().getTemplate(actual).getSkills().get(cast.id()) != rank) { return null; }
		final var variant = new AcademyScenarioSpec(setup.left(), setup.right(), npcs, setup.encounter(), setup.statuses(), cast);
		final var recipe = new Recipe(source.arena(), source.leftClasses(), source.rightClasses(), source.level(), source.npcCount(),
			source.seed(), source.loadout(), source.durationSeconds(), false, source.fixtureSeed(), variant);
		return parent.matchesFixture(recipe) && phase == opponentPhase(recipe) ? recipe : null;
	}

	private static boolean canReplacePartyMember(AcademyScenarioSpec setup, int slot)
	{
		if (slot <= 0 || slot >= setup.left().size() || slot == setup.npcCast().recipient()) { return false; }
		final var actor = setup.left().get(slot);
		return actor.gear() == null && actor.beastShots() == null
			&& setup.statuses().stream().noneMatch(status -> status.source() == slot || status.recipient() == slot);
	}

	private static Recipe substituteNpcCastPartyMember(Objective parent, Recipe source, Choice choice, Stage phase)
	{
		final var setup = source.setup();
		final int slot = choice.slot(), definition = choice.value();
		if (!boundNpcCast(setup) || !canReplacePartyMember(setup, slot)) { return null; }
		final int[] left = source.leftClasses().clone();
		if (left[slot] == definition || !lawful(PlayerClass.getPlayerClass(definition), setup.left().get(slot).level())) { return null; }
		left[slot] = definition;
		final var recipe = new Recipe(source.arena(), left, source.rightClasses(), source.level(), source.npcCount(),
			source.seed(), source.loadout(), source.durationSeconds(), false, source.fixtureSeed(), setup);
		final String pin = PhantomCombatScenarioGenerator.digest(NPC_CAST_PARTY_CONTRACT + "\n" + Variation.NPC_CAST_PARTY_MEMBER + "\n" + statePin(recipe));
		return parent.matchesFixture(recipe) && phase == reservedPhase(pin) ? recipe : null;
	}

	private static boolean canSwapLoadouts(Recipe source, int first, int second)
	{
		final var left = source.setup().left();
		if (first < 1 || first >= second || second >= left.size()) { return false; }
		final var a = left.get(first);
		final var b = left.get(second);
		final int[] classes = source.leftClasses();
		return (classes[first] != classes[second] || a.level() != b.level()) && !a.loadout().equals(b.loadout())
			&& a.gear() == null && b.gear() == null && a.beastShots() == null && b.beastShots() == null;
	}

	private static Recipe swapLoadouts(Objective parent, Recipe source, Choice choice, Stage phase)
	{
		final int first = choice.slot(), second = choice.value();
		if (!canSwapLoadouts(source, first, second)) { return null; }
		final var setup = source.setup();
		final var left = new ArrayList<>(setup.left());
		final var a = left.get(first);
		final var b = left.get(second);
		left.set(first, new Actor(a.level(), b.loadout()));
		left.set(second, new Actor(b.level(), a.loadout()));
		final var variant = new Recipe(source.arena(), source.leftClasses(), source.rightClasses(), source.level(), source.npcCount(),
			source.seed(), source.loadout(), source.durationSeconds(), false, source.fixtureSeed(),
			new AcademyScenarioSpec(left, setup.right(), setup.npcs(), setup.encounter(), setup.statuses()));
		final String pin = PhantomCombatScenarioGenerator.digest(PARTY_LOADOUT_CONTRACT + "\n" + Variation.PARTY_LOADOUT + "\n" + statePin(variant));
		return parent.matchesFixture(variant) && phase == reservedPhase(pin) ? variant : null;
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
		return reservedPhase(PhantomCombatScenarioGenerator.digest(OPPONENT_CONTRACT + "\n" + setup.encounter() + "\n" + String.join(",", opponents)));
	}

	private static Stage reservedPhase(String pin)
	{
		return Stage.values()[Integer.parseInt(pin.substring(0, 6), 16) % Stage.values().length];
	}

	static String statePin(Recipe recipe)
	{
		return PhantomCombatScenarioGenerator.digest(recipe.arena() + "\n" + Arrays.toString(recipe.leftClasses()) + "\n"
			+ Arrays.toString(recipe.rightClasses()) + "\n" + recipe.setup().encode());
	}
}
