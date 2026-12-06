package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining058Inventory.Actor;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout.Variant;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Deterministic breadth plan. All admitted recipes are recaptured through the shared projection before use. */
final class CombatTraining058Plan
{
	static final int MAX_CELLS = 8192;
	private static final int MAX_ATTEMPTS_PER_PAIR = 7;
	private static final int ARROWS = 64;
	private static final int SMALL_SHIELD = 19;
	private static final int MAX_SHOT_VARIANTS = 3;
	private static final int MAX_LEVEL = CombatTraining053Plan.MAX_LEVEL;
	private static final Comparator<Actor> ACTORS = Comparator.comparingInt(Actor::level).thenComparingInt(Actor::classId);
	private static final Set<Actor> FIXTURE_ANCHORS = Set.of(new Actor(10, 1), new Actor(10, 7), new Actor(49, 7),
		new Actor(11, 20), new Actor(1, 20), new Actor(4, 20), new Actor(19, 20), new Actor(15, 25), new Actor(11, 25),
		new Actor(4, 28), new Actor(37, 58), new Actor(97, 80), new Actor(106, 83));

	record Recipe(int classId, int level, int weapon, int offhand, int npc, int distance, int ammoId, int count,
		double hpFraction, double mpFraction, int shotItem, int shotCount, int shotFlags)
	{
		Recipe(int classId, int level, int weapon, int offhand, int npc, int distance, int ammoId, int count,
			double hpFraction, double mpFraction)
		{
			this(classId, level, weapon, offhand, npc, distance, ammoId, count, hpFraction, mpFraction, 0, 0, 0);
		}

		Recipe
		{
			if (PlayerClass.getPlayerClass(classId) == null || level < 1 || level > MAX_LEVEL || weapon <= 0 || offhand < 0
				|| npc <= 0 || distance < 1 || distance > 2000 || ammoId < 0 || count < 0 || count > 64 || (ammoId == 0) != (count == 0)
				|| !(hpFraction >= .25 && hpFraction <= .9) || !(mpFraction >= .2 && mpFraction <= 1)
				|| shotItem < 0 || shotCount < 0 || shotCount > 128 || shotFlags < 0 || shotFlags > 3
				|| (shotItem == 0) != (shotCount == 0) || (shotItem == 0) != (shotFlags == 0))
			{ throw new IllegalArgumentException("UTILITY_RECIPE"); }
		}
	}

	record Cell(Recipe recipe, String key, List<Integer> actionIds, List<Integer> ranks, List<Support> kinds)
	{
		Cell
		{
			actionIds = List.copyOf(actionIds);
			ranks = List.copyOf(ranks);
			kinds = List.copyOf(kinds);
			if (actionIds.size() < 2 || actionIds.size() != kinds.size() || ranks.size() != actionIds.size()
				|| actionIds.stream().distinct().count() != actionIds.size()
				|| kinds.stream().noneMatch(Support::supported) || !key.matches("[a-f0-9]{64}"))
			{ throw new IllegalArgumentException("UTILITY_CELL"); }
		}
	}

	private record Prepared(Actor actor, boolean gap, List<CombatTraining053Plan.Demand> demand) { }
	private record Weapons(Variant melee, Variant blunt, Variant magic, Variant bow) { }
	private record AbilitySet(Set<Support> kinds, boolean shield, boolean blunt) { }
	private record Targets(List<NpcTemplate> nearby, NpcTemplate durable, NpcTemplate pressure) { }

	private CombatTraining058Plan() { }

	static List<Cell> build(Path dist, Path stock, boolean live, int fixtureLimit, Path coverageOut) throws Exception
	{
		final Path freshDemand = dist.resolve("tools/combat-training-058/demand.tsv");
		return build(dist, stock, live, fixtureLimit, coverageOut, Files.isRegularFile(freshDemand)
			? freshDemand : dist.resolve("tools/combat-training-057/demand.tsv"));
	}

	static List<Cell> build(Path dist, Path stock, boolean live, int fixtureLimit, Path coverageOut, Path demandFile) throws Exception
	{
		final var gaps = CombatTraining058Inventory.gaps(dist);
		final var catalog = PhantomCombatContextCatalog.load(stock);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var demand = new HashMap<Actor, List<CombatTraining053Plan.Demand>>();
		for (var row : CombatTraining053Plan.readDemand(demandFile))
		{
			final Actor actor = new Actor(row.actor().classId(), row.actor().level());
			if (catalog.band(actor.classId(), actor.level()) != PhantomCombatKnowledge.UNKNOWN)
			{ demand.computeIfAbsent(actor, ignored -> new ArrayList<>()).add(row); }
		}
		final List<Prepared> ordered = catalog.professions().keySet().stream().flatMap(classId -> IntStream.rangeClosed(1, MAX_LEVEL)
			.filter(level -> catalog.band(classId, level) != PhantomCombatKnowledge.UNKNOWN).mapToObj(level -> new Actor(classId, level)))
			.map(actor -> new Prepared(actor, gaps.contains(actor), demand.getOrDefault(actor, List.of())))
			.sorted(Comparator.comparingInt((Prepared row) -> !live && FIXTURE_ANCHORS.contains(row.actor()) ? 0 : row.gap() ? 1 : 2)
				.thenComparingInt(row -> row.demand().isEmpty() ? 0 : -row.demand().getFirst().count())
				.thenComparing(Prepared::actor, ACTORS)).toList();
		if (ordered.size() != 4271 || catalog.professions().size() != 103 || gaps.size() != 1289)
		{ throw new IOException("UTILITY_PLAN_DENOMINATOR"); }
		final long gapsInStock = ordered.stream().filter(Prepared::gap).count();
		if (gapsInStock != gaps.size()) { throw new IOException("UTILITY_STOCK_DENOMINATOR"); }
		final int limit = live ? MAX_CELLS : Math.clamp(fixtureLimit, 1, MAX_CELLS);
		final int breadthLimit = limit >= 24 ? limit - MAX_SHOT_VARIANTS : limit;
		final var weapons = weapons();
		final var targets = targets();
		final var plan = new ArrayList<Cell>();
		final var keys = new HashSet<String>();
		final var covered = new HashSet<Actor>();
		final var represented = new EnumMap<Support, Integer>(Support.class);
		try (var map = Files.newBufferedWriter(coverageOut, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			line(map, "combat-solo-utility-coverage/058/1", catalog.fingerprint(), generator.gradedFingerprint(),
				103, 4271, gaps.size(), live ? "OPERATIONAL" : "BOUNDED_FIXTURE", limit, CombatTraining053Course.sha(demandFile));
			line(map, "FIELDS_P", "class", "level", "priorGap", "discoveredUtility", "plannedBreadthScenes", "result");
			line(map, "FIELDS_C", "class", "level", "weapon", "offhand", "npc", "distance", "ammoId", "ammoCount",
				"hpFraction", "mpFraction", "shotItem", "shotCountBeforePrecharge", "shotFlags", "resultOrExactKey", "actionsAndKinds");
			for (Prepared row : ordered)
			{
				final Actor actor = row.actor();
				final AbilitySet ability = abilities(catalog, generator, actor);
				final Targets choices = targets.get(actor.level());
				final int before = plan.size();
				final String status;
				if (ability.kinds().isEmpty()) { status = "NO_CANONICAL_UTILITY_RANK"; }
				else if (plan.size() >= breadthLimit) { status = "BOUNDED_CELL_LIMIT"; }
				else if (choices.nearby().isEmpty()) { status = "NO_ORDINARY_STOCK_TARGET"; }
				else
				{
					final var profession = PlayerClass.getPlayerClass(actor.classId());
					final int expertise = PhantomCombatStockLoadout.expertiseAt(profession, actor.level());
					final var proposals = proposals(row, ability, weapons.get(expertise), choices, profession.isMage(), expertise);
					final boolean anchor = FIXTURE_ANCHORS.contains(actor);
					final int perPairLimit = anchor && live ? MAX_ATTEMPTS_PER_PAIR : anchor || variation(ability) ? 2 : 1;
					for (Recipe recipe : proposals)
					{
						if (plan.size() >= breadthLimit) { break; }
						final Fixture fixture;
						try { fixture = capture(generator, recipe); }
						catch (IllegalArgumentException refusal)
						{
							recipeLine(map, recipe, CombatTrainingCurriculum.reason(refusal.getMessage()), "-");
							continue;
						}
						final String key = fixture.key();
						if (!keys.add(key)) { recipeLine(map, recipe, "DUPLICATE_EXACT_SCENE", "-"); continue; }
						addCell(map, plan, represented, recipe, fixture, key);
						covered.add(actor);
						if (plan.size() >= before + perPairLimit) { break; }
					}
					status = before < plan.size() ? "PLANNED" : proposals.isEmpty() ? "NO_MODELED_STOCK_LOADOUT" : "SCENE_ADMISSION_REFUSED";
				}
				line(map, "P", actor.classId(), actor.level(), row.gap(), ability.kinds(), plan.size() - before, status);
			}
			final var shotVariants = limit > breadthLimit ? shotVariants(map, plan, represented, keys, generator, limit) : EnumSet.noneOf(Mode.class);
			final long gapsPlanned = covered.stream().filter(gaps::contains).count();
			line(map, "RESULT", "cells=" + plan.size(), "pairs=" + covered.size(), "priorGapsPlanned=" + gapsPlanned,
				"classes=" + covered.stream().map(Actor::classId).distinct().count(), "kinds=" + represented, "nativeShotVariants=" + shotVariants);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		if (plan.isEmpty()) { throw new IOException("UTILITY_NO_ADMITTED_RECIPES"); }
		return List.copyOf(plan);
	}

	static Fixture capture(PhantomCombatScenarioGenerator generator, Recipe recipe) throws Exception
	{
		return capture(recipe, (player, npc) ->
		{
			final var fixture = PhantomUtilityProjection058.capture(generator, player, npc, 0);
			if (fixture.actions().size() < 2) { throw new IllegalArgumentException("ONLY_ONE_LEGAL_ACTION"); }
			return fixture;
		});
	}

	static PhantomMechanicalContext059.Capture recapture059(PhantomCombatScenarioGenerator generator, Recipe recipe) throws Exception
	{
		return capture(recipe, (player, npc) -> PhantomUtilityProjection058.capture059(generator, player, npc, 0));
	}

	private static <T> T capture(Recipe recipe, StockCombatTrainingCapture.StockRead<T> projection) throws Exception
	{
		final var profession = PlayerClass.getPlayerClass(recipe.classId());
		final int expertise = PhantomCombatStockLoadout.expertiseAt(profession, recipe.level());
		final Variant weapon = weapon(recipe.weapon(), expertise);
		if (!weapon.mayModelAfterEquipCheck()) { throw new IllegalArgumentException(weapon.status()); }
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit058(recipe.classId(), recipe.level(), weapon, recipe.npc(), recipe.distance(),
			recipe.ammoId(), recipe.count(), recipe.offhand(), (player, npc) ->
		{
			player.setCurrentHpMp(player.getMaxRecoverableHp() * recipe.hpFraction(), player.getMaxRecoverableMp() * recipe.mpFraction());
			if (recipe.shotItem() != 0) { StockCombatTrainingCapture.setupShots058(player, recipe.shotItem(), recipe.shotCount(), recipe.shotFlags()); }
			return projection.capture(player, npc);
		}));
	}

	private static void addCell(BufferedWriter map, List<Cell> plan, Map<Support, Integer> represented, Recipe recipe, Fixture fixture, String key) throws IOException
	{
		final var actions = fixture.actions();
		final var kinds = actions.stream().map(PhantomUtilityRollout058.Action::kind).toList();
		plan.add(new Cell(recipe, key, actions.stream().map(PhantomUtilityRollout058.Action::id).toList(),
			actions.stream().map(PhantomUtilityRollout058.Action::rank).toList(), kinds));
		kinds.stream().filter(Support::supported).distinct().forEach(kind -> represented.merge(kind, 1, Integer::sum));
		recipeLine(map, recipe, key, actions.stream().map(action -> action.id() + "/" + action.rank() + "/" + action.kind()).toList());
	}

	private static EnumSet<Mode> shotVariants(BufferedWriter map, List<Cell> plan, Map<Support, Integer> represented,
		Set<String> keys, PhantomCombatScenarioGenerator generator, int limit) throws Exception
	{
		final var added = EnumSet.noneOf(Mode.class);
		final List<Cell> base = List.copyOf(plan);
		for (Mode mode : List.of(Mode.SS, Mode.SPS, Mode.BSS))
		{
			final var lessonCandidates = base.stream().filter(cell -> cell.recipe().offhand() == 0 && (mode.magic()
				? cell.kinds().contains(Support.DRAIN) || cell.kinds().contains(Support.HEAL) : cell.kinds().contains(Support.DAMAGE_STUN)))
				.limit(12).toList();
			for (Cell candidate : lessonCandidates)
			{
				if (plan.size() >= limit) { return added; }
				final Recipe plain = candidate.recipe();
				final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(plain.classId()), plain.level());
				final var stock = ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit057(plain.classId(), plain.level(), weapon(plain.weapon(), expertise),
					plain.npc(), plain.distance(), plain.ammoId(), plain.count(), (player, npc) ->
						PhantomShotAwareCombatTraining.capture057(generator, player, npc).stock().get(mode)));
				if (stock == null) { continue; }
				final int flags = mode == Mode.SS ? 1 : mode == Mode.SPS ? 3 : 2;
				final var recipe = new Recipe(plain.classId(), plain.level(), plain.weapon(), 0, plain.npc(), plain.distance(), plain.ammoId(), plain.count(),
					plain.hpFraction(), plain.mpFraction(), stock.item(), (mode == Mode.BSS ? 2 : 4) * stock.price(), flags);
				final Fixture fixture;
				try { fixture = capture(generator, recipe); }
				catch (IllegalArgumentException refusal)
				{
					recipeLine(map, recipe, CombatTrainingCurriculum.reason(refusal.getMessage()), "-");
					continue;
				}
				final var channel = mode.magic() ? fixture.channels().magic() : fixture.channels().physical();
				if (!channel.mode().name().equals(mode.name()) || fixture.actions().stream().noneMatch(action -> action.kind().supported()
					&& action.shot() == (mode.magic() ? DirectShot.SPS : DirectShot.SS)))
				{
					recipeLine(map, recipe, "NO_UTILITY_ACTION_USES_SHOT_CHANNEL", "-");
					continue;
				}
				final String key = fixture.key();
				if (!keys.add(key)) { continue; }
				addCell(map, plan, represented, recipe, fixture, key);
				line(map, "SHOT_VARIATION", mode, candidate.key(), key);
				added.add(mode);
				break;
			}
		}
		return added;
	}

	private static Variant weapon(int itemId, int expertise)
	{
		return PhantomDirectCombat057.describe(ItemData.getInstance().getTemplate(itemId) instanceof Weapon value ? value : null, expertise);
	}

	private static AbilitySet abilities(PhantomCombatContextCatalog catalog, PhantomCombatScenarioGenerator generator, Actor actor)
	{
		final var kinds = EnumSet.noneOf(Support.class);
		boolean shield = false, blunt = false;
		for (var entry : generator.actor(actor.classId(), actor.level(), 0).candidates())
		{
			final var skill = catalog.definition(entry.rank());
			final Support kind = PhantomSoloUtility058.inspect(skill);
			if (!kind.supported()) { continue; }
			kinds.add(kind);
			shield |= skill.getId() == 92;
			blunt |= skill.getId() == 100;
		}
		return new AbilitySet(kinds, shield, blunt);
	}

	private static Map<Integer, Weapons> weapons()
	{
		final var all = ItemData.getInstance().getAllWeapons().stream().filter(weapon -> weapon.getReferencePrice() > 0 && !weapon.hasSkills())
			.sorted(Comparator.comparingInt((Weapon weapon) -> weapon.getCrystalType().getLevel()).reversed()
				.thenComparing(Comparator.comparingInt(Weapon::getReferencePrice)).thenComparingInt(Weapon::getId)).toList();
		final var map = new HashMap<Integer, Weapons>();
		for (int grade = 0; grade <= 8; grade++)
		{
			final int expertise = grade;
			final var eligible = all.stream().map(weapon -> PhantomDirectCombat057.describe(weapon, expertise)).filter(Variant::modeled).toList();
			map.put(grade, new Weapons(first(eligible, Set.of(WeaponType.SWORD, WeaponType.DAGGER), false, true),
				first(eligible, Set.of(WeaponType.BLUNT), false, true), first(eligible, Set.of(WeaponType.BLUNT, WeaponType.SWORD), true, false),
				first(eligible, Set.of(WeaponType.BOW), false, false)));
		}
		return map;
	}

	private static Variant first(List<Variant> weapons, Set<WeaponType> families, boolean magic, boolean oneHanded)
	{
		return weapons.stream().filter(weapon -> families.contains(weapon.family()) && weapon.weapon().isMagicWeapon() == magic
			&& (!oneHanded || weapon.weapon().getBodyPart() == BodyPart.R_HAND)).findFirst().orElse(null);
	}

	private static Map<Integer, Targets> targets()
	{
		final var ordinary = NpcData.getInstance().getTemplates(CombatTraining058Plan::ordinary);
		final var byLevel = new HashMap<Integer, Targets>();
		for (int level = 1; level <= MAX_LEVEL; level++)
		{
			final int actorLevel = level;
			final var eligible = ordinary.stream().filter(npc -> Math.abs(npc.getLevel() - actorLevel) <= 8).toList();
			final var nearby = eligible.stream().sorted(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - actorLevel))
				.thenComparingInt(NpcTemplate::getId)).limit(2).toList();
			final var durable = eligible.stream().filter(npc -> npc.getLevel() >= actorLevel - 3 && npc.getLevel() <= actorLevel + 3)
				.sorted(Comparator.comparingDouble(NpcTemplate::getBaseHpMax).reversed().thenComparingInt(NpcTemplate::getId))
				.findFirst().orElse(nearby.isEmpty() ? null : nearby.getFirst());
			final var pressure = eligible.stream().filter(npc -> npc.getLevel() >= actorLevel && npc.getLevel() <= actorLevel + 5)
				.sorted(Comparator.comparingLong((NpcTemplate npc) -> (long) npc.getBasePAtk() * npc.getBasePAtkSpd()).reversed()
					.thenComparingInt(NpcTemplate::getId)).findFirst().orElse(durable);
			byLevel.put(level, new Targets(nearby, durable, pressure));
		}
		return byLevel;
	}

	private static boolean ordinary(NpcTemplate npc)
	{
		if (npc == null || !npc.isType("Monster") || !npc.isTargetable() || npc.isQuestMonster() || npc.isUndying()
			|| npc.getExp() <= 0 || npc.getBaseHpMax() <= 0 || npc.getSkills().values().stream().anyMatch(Skill::isActive)) { return false; }
		return !(ItemData.getInstance().getTemplate(npc.getRHandId()) instanceof Weapon weapon) || !weapon.isRange();
	}

	private static List<Recipe> proposals(Prepared row, AbilitySet ability, Weapons weapons, Targets choices,
		boolean mage, int expertise)
	{
		final Actor actor = row.actor();
		final var recipes = new LinkedHashSet<Recipe>();
		for (var demand : row.demand().stream().limit(1).toList())
		{
			final int npc = demand.recipe().npc();
			if (ordinary(NpcData.getInstance().getTemplate(npc)))
			{ offer(recipes, actor, weapon(demand.recipe().weapon(), expertise), 0, npc, 8, .55, .65); }
		}
		final int nearest = choices.nearby().getFirst().getId();
		final int durable = choices.durable().getId();
		final int pressure = choices.pressure().getId();
		final Variant common = mage && weapons.magic() != null ? weapons.magic() : weapons.melee();
		if (ability.shield()) { offer(recipes, actor, weapons.melee(), SMALL_SHIELD, nearest, 8, .55, .8); }
		if (ability.blunt())
		{
			offer(recipes, actor, weapons.blunt(), 0, pressure, 8, .30, .8);
			offer(recipes, actor, weapons.blunt(), 0, nearest, 8, .55, .8);
		}
		if (ability.kinds().contains(Support.DEFENSE)) { offer(recipes, actor, common, 0, pressure, 8, .45, .8); }
		if (ability.kinds().contains(Support.ROOT) || ability.kinds().contains(Support.DAMAGE_ROOT))
		{
			offer(recipes, actor, weapons.bow(), 0, nearest, 240, .55, .8);
			if (FIXTURE_ANCHORS.contains(actor)) { offer(recipes, actor, weapons.bow(), 0, nearest, 240, .55, .8, 1); }
		}
		if (ability.kinds().contains(Support.HEAL)) { offer(recipes, actor, common, 0, durable, 8, .40, .8); }
		if (ability.kinds().contains(Support.MANA_RECOVERY)) { offer(recipes, actor, common, 0, durable, 8, .72, .28); }
		offer(recipes, actor, common, 0, nearest, 8, .55, .8);
		offer(recipes, actor, common, 0, durable, 8, .70, .65);
		if (choices.nearby().size() > 1) { offer(recipes, actor, common, 0, choices.nearby().get(1).getId(), 8, .55, .8); }
		return recipes.stream().limit(MAX_ATTEMPTS_PER_PAIR).toList();
	}

	private static void offer(Set<Recipe> recipes, Actor actor, Variant weapon, int offhand, int npc, int distance, double hp, double mp)
	{
		offer(recipes, actor, weapon, offhand, npc, distance, hp, mp, ARROWS);
	}

	private static void offer(Set<Recipe> recipes, Actor actor, Variant weapon, int offhand, int npc, int distance, double hp, double mp, int rounds)
	{
		if (weapon == null || !weapon.mayModelAfterEquipCheck()) { return; }
		final var ammo = PhantomDirectCombat057.ammunition(weapon.weapon());
		if (weapon.family().isRanged() && ammo == null) { return; }
		recipes.add(new Recipe(actor.classId(), actor.level(), weapon.itemId(), offhand, npc, distance,
			ammo == null ? 0 : ammo.getId(), ammo == null ? 0 : rounds, hp, mp));
	}

	private static boolean variation(AbilitySet ability)
	{
		return ability.shield() || ability.blunt() || ability.kinds().contains(Support.ROOT) || ability.kinds().contains(Support.MANA_RECOVERY);
	}

	private static void recipeLine(BufferedWriter writer, Recipe recipe, String result, Object actions) throws IOException
	{
		line(writer, "C", recipe.classId(), recipe.level(), recipe.weapon(), recipe.offhand(), recipe.npc(), recipe.distance(),
			recipe.ammoId(), recipe.count(), recipe.hpFraction(), recipe.mpFraction(), recipe.shotItem(), recipe.shotCount(), recipe.shotFlags(), result, actions);
	}

	private static void line(BufferedWriter writer, Object... fields) throws IOException
	{
		writer.write(java.util.Arrays.stream(fields).map(String::valueOf).collect(Collectors.joining("\t")));
		writer.write('\n');
	}
}
