package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout.Variant;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Deterministic exact-level denominator and bounded, independently sealed stock proposals. */
final class CombatTraining053Plan
{
	static final int MAX_LEVEL = 85;
	static final int MAX_SLOTS = 18_000;
	static final int MAX_DOCUMENT = 12 * 1024 * 1024;
	private static final int MAX_DEMAND = 32;
	private static final int[] FALLBACK_DISTANCE = { 4, 8 };
	private static final Comparator<SkillRef> RANK_ORDER = Comparator.comparingInt(SkillRef::skillId).thenComparingInt(SkillRef::skillLevel);

	enum Phase { DEMAND, BREADTH, VARIATION }
	record Actor(int classId, int level) { }
	record Recipe(int weapon, int npc) { }
	record Demand(Actor actor, Recipe recipe, int count) { }
	record Slot(Phase phase, Actor actor, List<Recipe> recipes, int demand)
	{
		Slot { recipes = List.copyOf(recipes); }
	}
	record Captured(Recipe recipe, PhantomShotAwareCombatTraining.Fixture fixture, List<String> refusals) { }

	private final PhantomCombatContextCatalog catalog;
	private final PhantomCombatScenarioGenerator generator;
	private final List<Slot> slots;
	private final String coverage, proposal, hash;
	private final int levels, ranks;

	CombatTraining053Plan(Path stock, String binding, List<Demand> demand) throws IOException
	{
		catalog = PhantomCombatContextCatalog.load(stock);
		generator = new PhantomCombatScenarioGenerator(catalog);
		final var inventory = new StringBuilder("combat-coverage-catalog/053/1\n");
		final var targets = targetIndex();
		final var weapons = PhantomCombatStockLoadout.variants(Integer.MAX_VALUE);
		final var byGradeFamily = new LinkedHashMap<String, Variant>();
		final var families = new TreeMap<String, Integer>();
		for (Variant weapon : weapons)
		{
			final var family = weapon.grade() + "/" + weapon.family();
			families.merge(family + "/" + weapon.status(), 1, Integer::sum);
			if (weapon.mayModelAfterEquipCheck() && weapon.weapon().isTradeable())
			{
				byGradeFamily.merge(family, weapon, (a, b) -> a.modeled() || !b.modeled() ? a : b);
			}
		}
		families.forEach((family, count) -> inventory.append("WEAPONS\t").append(family).append('\t').append(count).append('\n'));
		for (var mode : PhantomShotAwareCombatTraining.Mode.values())
		{ inventory.append("SHOT\t").append(mode).append("\tEXACT_STOCK_OR_REFUSAL\n"); }
		for (int allies = 1; allies <= 9; allies++)
		{
			for (int opponents = 1; opponents <= 9; opponents++)
			{
				inventory.append("SHAPE\t").append(allies).append('\t').append(opponents).append('\t')
					.append(allies == 1 && opponents == 1 ? "SOLO_PVE_PLANNED" : "CATALOG_ONLY_GROUP_OUT_OF_SCOPE_053").append('\n');
			}
		}
		for (String dimension : List.of("PARTY_PVE", "PVP", "PK", "RAID", "EPIC", "RIFT", "SSQ", "SERVITOR", "COMBAT_PET", "SUPPORT_PET",
			"CUBIC", "HEAL", "THREAT", "CONTROL", "DEBUFF", "CLEANSE", "AOE", "MULTI_HIT", "CHAIN", "SHIELD", "SA", "ARMOR_SET",
			"ENCHANT", "ATTRIBUTE_GEAR", "AUGMENT", "DYES", "GEAR_EFFECT", "SELF_BUFF", "PARTY_BUFF", "CHARGED_RANGED", "FULL_TERRAIN"))
		{ inventory.append("DIMENSION\t").append(dimension).append("\tOUT_OF_SCOPE_053\n"); }
		for (var role : PhantomCombatScenarioGenerator.Role.values())
		{ inventory.append("ROLE\t").append(role).append("\tSOLO_BASIC_AND_DIRECT_ONLY\n"); }

		final var breadth = new ArrayList<Slot>();
		final var variation = new ArrayList<Slot>();
		int rankCount = 0;
		final var legal = new java.util.HashSet<Actor>();
		for (var profession : new TreeMap<>(catalog.professions()).values())
		{
			final var sorted = profession.unlocks().keySet().stream().sorted(RANK_ORDER).toList();
			for (SkillRef rank : sorted)
			{
				final var skill = catalog.definition(rank);
				final String type = skill.isPassive() ? "PASSIVE_EFFECTIVE_STATS" : skill.isToggle() ? "TOGGLE_OUT_OF_SCOPE"
					: PhantomNativeCombatCapability.mechanics(skill) != null ? "DIRECT_CAPTURE_REQUIRED" : "ACTIVE_UNSUPPORTED";
				inventory.append("RANK\t").append(profession.id()).append('\t').append(rank.skillId()).append('\t')
					.append(rank.skillLevel()).append('\t').append(profession.unlocks().get(rank)).append('\t').append(type).append('\n');
				rankCount++;
			}
			int previousGrade = -1;
			for (int level = 1; level <= MAX_LEVEL; level++)
			{
				if (catalog.band(profession.id(), level) == PhantomCombatKnowledge.UNKNOWN) { continue; }
				final var actor = new Actor(profession.id(), level);
				legal.add(actor);
				final int grade = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(profession.id()), level);
				final var bare = generator.actor(profession.id(), level, 0);
				inventory.append("LEVEL\t").append(actor.classId()).append('\t').append(level).append('\t').append(grade)
					.append('\t').append(bare.role()).append("\tPLANNED\n");
				final var highest = byGradeFamily.values().stream().filter(v -> v.grade().getLevel() <= grade).sorted(Comparator
					.comparingInt((Variant v) -> v.grade().getLevel()).reversed().thenComparing(v -> !v.modeled())
					.thenComparing(Comparator.comparingInt((Variant v) -> compatible(bare, v)).reversed())
					.thenComparingInt(v -> v.family().isRanged() ? 10 : v.family().ordinal()).thenComparingInt(Variant::itemId)).toList();
				final var npcs = targets.get(level);
				final var recipes = new ArrayList<Recipe>();
				for (Variant weapon : highest.stream().limit(3).toList())
				{
					for (int npc : npcs.stream().limit(2).toList()) { recipes.add(new Recipe(weapon.itemId(), npc)); }
				}
				breadth.add(new Slot(Phase.BREADTH, actor, recipes, 0));
				final int exact = level;
				if (!recipes.isEmpty() && (grade != previousGrade || profession.unlocks().containsValue(exact) || level == MAX_LEVEL))
				{
					final var primary = highest.getFirst();
					final var different = highest.stream().filter(v -> v.family() != primary.family() || v.grade() != primary.grade()).toList();
					for (int index = 0; index < Math.min(2, different.size()); index++)
					{
						final int offset = Math.floorMod(actor.classId() + level + index, different.size());
						variation.add(new Slot(Phase.VARIATION, actor, List.of(new Recipe(different.get(offset).itemId(), npcs.getLast())), 0));
					}
				}
				previousGrade = grade;
			}
		}
		levels = legal.size();
		ranks = rankCount;
		inventory.append("CATALOG\t").append(catalog.professions().size()).append('\t').append(levels).append('\t').append(ranks)
			.append('\t').append(catalog.resolvedRanks()).append('\t').append(catalog.missingDefinitions()).append('\n');
		coverage = CombatTrainingCourseLedger.seal(inventory.toString());
		final var output = new ArrayList<Slot>();
		for (Demand value : demand)
		{
			if (value.actor().level() < 1 || value.actor().level() > 15 || !legal.contains(value.actor())) { continue; }
			output.add(new Slot(Phase.DEMAND, value.actor(), List.of(value.recipe()), value.count()));
			if (output.size() == MAX_DEMAND) { break; }
		}
		breadth.sort(Comparator.comparingInt((Slot s) -> s.actor().level()).thenComparingInt(s -> s.actor().classId()));
		output.addAll(breadth);
		output.addAll(variation);
		if (breadth.size() != levels || output.size() > MAX_SLOTS || levels == 0) { throw new IOException("COURSE_EXACT_LEVEL_BOUND"); }
		slots = List.copyOf(output);
		final var rows = new StringBuilder("combat-exact-plan/053/1\t").append(PhantomShotAwareCombatTraining.MODEL).append('\t')
			.append(generator.gradedFingerprint()).append('\t').append(digest(coverage)).append('\t').append(binding).append('\n');
		for (int ordinal = 0; ordinal < slots.size(); ordinal++)
		{
			final var slot = slots.get(ordinal);
			rows.append(ordinal).append('\t').append(slot.phase()).append('\t').append(slot.actor().classId()).append('\t')
				.append(slot.actor().level()).append('\t').append(slot.demand());
			for (Recipe recipe : slot.recipes()) { rows.append('\t').append(recipe.weapon()).append('/').append(recipe.npc()); }
			rows.append('\n');
		}
		proposal = CombatTrainingCourseLedger.seal(rows.toString());
		hash = digest(proposal);
	}

	List<Slot> slots() { return slots; }
	String coverage() { return coverage; }
	String proposal() { return proposal; }
	String hash() { return hash; }
	int levels() { return levels; }
	int ranks() { return ranks; }
	int professions() { return catalog.professions().size(); }

	Captured capture(Slot slot) throws Exception
	{
		final var result = new ArrayList<String>();
		if (slot.recipes().isEmpty()) { return new Captured(null, null, List.of("NO_REPRESENTATIVE_LEGAL_STOCK")); }
		final var actor = slot.actor();
		final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(actor.classId()), actor.level());
		for (Recipe recipe : slot.recipes())
		{
			try
			{
				final var item = ItemData.getInstance().getTemplate(recipe.weapon());
				final Variant variant = PhantomCombatStockLoadout.describe(item instanceof Weapon weapon ? weapon : null, expertise);
				if (!variant.mayModelAfterEquipCheck()) { throw new IllegalArgumentException(variant.status()); }
			final var fixture = ConditionGameTime.withStockCaptureNight(false,
				() -> StockCombatTrainingCapture.capture053(generator, actor.classId(), actor.level(), variant, recipe.npc()));
				return new Captured(recipe, fixture, List.copyOf(result));
			}
			catch (IllegalArgumentException refusal)
			{ result.add(recipe.weapon() + "/" + recipe.npc() + "/" + CombatTrainingCurriculum.reason(refusal.getMessage())); }
		}
		return new Captured(null, null, List.copyOf(result));
	}

	static List<Demand> readDemand(Path file) throws IOException
	{
		if (Files.size(file) > 32_768) { throw new IOException("COURSE_DEMAND_BOUND"); }
		final var combined = new HashMap<List<Integer>, Integer>();
		for (String line : Files.readAllLines(file))
		{
			final String[] fields = line.split("\t", -1);
			if (fields.length != 5) { throw new IOException("COURSE_DEMAND_ROW"); }
			final var row = java.util.Arrays.stream(fields).map(Integer::parseInt).toList();
			if (row.getFirst() < 0 || row.get(1) < 1 || row.get(1) > MAX_LEVEL || row.get(2) < 0 || row.get(3) <= 0 || row.getLast() <= 0)
			{ throw new IOException("COURSE_DEMAND_VALUE"); }
			combined.merge(row.subList(0, 4), row.getLast(), Math::addExact);
		}
		return combined.entrySet().stream().map(e -> new Demand(new Actor(e.getKey().get(0), e.getKey().get(1)),
			new Recipe(e.getKey().get(2), e.getKey().get(3)), e.getValue())).sorted(Comparator.comparingInt(Demand::count).reversed()
			.thenComparingInt(d -> d.actor().level()).thenComparingInt(d -> d.actor().classId())
			.thenComparingInt(d -> d.recipe().weapon()).thenComparingInt(d -> d.recipe().npc())).toList();
	}

	private int compatible(PhantomCombatScenarioGenerator.Actor actor, Variant weapon)
	{
		return (int) actor.candidates().stream().filter(c -> c.ability() == PhantomCombatScenarioGenerator.Ability.DIRECT)
			.filter(c -> catalog.definition(c.rank()).matchesScalarWeaponConditions(weapon.weapon())).count();
	}

	private static Map<Integer, List<Integer>> targetIndex()
	{
		final var stock = NpcData.getInstance().getTemplates(npc -> npc.isType("Monster") && npc.isTargetable() && !npc.isUndying()
			&& !npc.isQuestMonster() && npc.getExp() > 0 && npc.getBaseHpMax() > 0);
		final var result = new HashMap<Integer, List<Integer>>();
		for (int level = 1; level <= MAX_LEVEL; level++)
		{
			final int exact = level;
			for (int delta : FALLBACK_DISTANCE)
			{
				final var possible = stock.stream().filter(npc -> Math.abs(exact - npc.getLevel()) <= delta)
					.sorted(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - exact)).thenComparingInt(NpcTemplate::getId))
					.limit(4).map(NpcTemplate::getId).toList();
				result.put(exact, possible);
				if (!possible.isEmpty()) { break; }
			}
		}
		return Map.copyOf(result);
	}
}
