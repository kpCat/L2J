package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Actor;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Demand;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining055Supplement.CapturedCell;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining055Supplement.Shots;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout.Variant;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.DamageKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.Cell;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Channel;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Stock;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Key;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.w3c.dom.Element;

/** Reproducible exact-level plans for the new direct actions and no replay of 056 keys. */
final class CombatTraining057Plan
{
	private static final String COVERAGE = "combat-direct-coverage/057/1";
	private static final int COVERAGE_BYTES = 16 * PhantomReserveCourse056.MIB;
	private static final int MAX_DEMAND = 128;
	private static final int AMMO = PhantomCombatScalarTraining.MAX_ACTIONS;
	private static final int ABUNDANT = PhantomReserveShots055.ABUNDANT_USES;
	private static final Bands FULL = new Bands(1, 1);
	private static final Bands LOW_MP = new Bands(1, 0);
	private static final List<String> PHASES = List.of("GAP_DEMAND", "GAP_BREADTH", "DEMAND", "BREADTH", "VARIATION");
	private static final Set<PlayerClass> FIXTURE_CLASSES = EnumSet.of(PlayerClass.MAGE, PlayerClass.ELVEN_MAGE, PlayerClass.WIZARD,
		PlayerClass.SORCERER, PlayerClass.ARCHMAGE, PlayerClass.ROGUE, PlayerClass.HAWKEYE, PlayerClass.SAGITTARIUS,
		PlayerClass.FEMALE_SOLDIER, PlayerClass.WARDER, PlayerClass.ARBALESTER, PlayerClass.TRICKSTER);
	private static final Set<Integer> FIXTURE_LEVELS = Set.of(8, 12, 16, 20, 28, 40, 52, 61, 76, 85);
	private static final Comparator<Actor> ACTORS = Comparator.comparingInt(Actor::level).thenComparingInt(Actor::classId);
	private static final Shots NONE = new Shots(Mode.NONE, 0, false, false);
	private static final Shots SS = new Shots(Mode.SS, ABUNDANT, true, false);
	private static final Shots SPS = new Shots(Mode.SPS, ABUNDANT, true, false);
	private static final Shots BSS = new Shots(Mode.BSS, ABUNDANT, true, false);

	private enum Route { BOW, CROSSBOW, MAGIC }

	private record Recipe(Actor actor, int weapon, int npc, int distance, int ammunition, int count)
	{
		String context() { return distance + "/" + ammunition + "/" + count; }
	}

	private record Setup(boolean prepares, Shots physical, Shots magic, Bands bands) { }
	private record Draft(Cell cell, Route route, int demand) { }
	private record Captured(Fixture fixture, String portable) { }
	private record Ranks(List<String> physical, List<String> magic, List<Skill> candidates) { }
	private record Weapons(List<Variant> templates, Map<Integer, Set<Race>> stockRaces) { }
	private record Targets(List<Integer> nearest, List<NpcTemplate> lower) { }
	private record Historical(String publication, Map<Actor, String> coverage, Map<Actor, Integer> planned,
		Map<Actor, Integer> closed, Map<Actor, Integer> qualified, Map<Actor, Integer> inherited, HashSet<Key> keys) { }

	private CombatTraining057Plan() { }

	static void prepare(Path dist, Path tool, Path corpus, Path stock, String sourceCommit, String artifact, boolean live) throws Exception
	{
		final var history = historical(dist);
		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		final var catalog = PhantomCombatContextCatalog.load(stock);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var legal = catalog.professions().values().stream().flatMap(profession ->
			java.util.stream.IntStream.rangeClosed(1, CombatTraining053Plan.MAX_LEVEL)
				.filter(level -> catalog.band(profession.id(), level) != PhantomCombatKnowledge.UNKNOWN)
				.mapToObj(level -> new Actor(profession.id(), level))).sorted(ACTORS).toList();
		require(legal.size() == 4271 && legal.stream().map(Actor::classId).distinct().count() == 103
			&& history.coverage().keySet().equals(new HashSet<>(legal)), "DIRECT_LEGAL_DENOMINATOR");
		final String demand = demandIdentity(tool);
		final var coverage = new StringBuilder(line(COVERAGE, 103, legal.size(), history.publication(), demand));
		appendObserved(coverage, tool);
		final var demands = groupDemand(tool);
		final var weapons = stockWeapons(stock, coverage);
		final var targets = targets();
		final var drafts = new ArrayList<Draft>();
		int checked = 0;
		for (Actor actor : legal)
		{
			final var profession = PlayerClass.getPlayerClass(actor.classId());
			final int expertise = PhantomCombatStockLoadout.expertiseAt(profession, actor.level());
			final var ranks = ranks(catalog, generator, actor);
			final String previous = history.coverage().get(actor);
			final boolean gap = !"PLANNED_OR_REUSED".equals(previous);
			final int before = drafts.size();
			final var reasons = new StringBuilder();
			final boolean inspect = live || FIXTURE_CLASSES.contains(profession) && FIXTURE_LEVELS.contains(actor.level());
			if (inspect)
			{
				proposals(generator, actor, ranks, expertise, gap, demands.getOrDefault(actor, List.of()), weapons,
					targets.get(actor.level()), reasons, drafts);
			}
			final String state = !inspect ? "FIXTURE_NOT_CAPTURED" : before == drafts.size() ? "NO_ELIGIBLE_REPRESENTATIVE_RECIPE" : "CANDIDATE_057";
			coverage.append(line("L", actor.classId(), actor.level(), profession.getRace(), expertise, previous,
				history.planned().getOrDefault(actor, 0), history.closed().getOrDefault(actor, 0), history.qualified().getOrDefault(actor, 0),
				history.inherited().getOrDefault(actor, 0), render(ranks.physical()), render(ranks.magic()),
				state));
			coverage.append(reasons);
			if (++checked % 1024 == 0 && live)
			{ System.out.printf("AUDITED_057 pairs=%d/%d candidateCells=%d%n", checked, legal.size(), drafts.size()); }
		}
		final var selected = select(drafts, history.keys(), live);
		final long actions = selected.stream().mapToLong(value -> value.cell().actions().size()).sum();
		require(!selected.isEmpty() && actions <= PhantomShotSimIndex.MAX_TOTAL_ACTIONS
			&& PhantomShotSimIndex.courseBytes(selected.size(), actions) <= PhantomShotSimIndex.MAX_BYTES, "DIRECT_PLAN_BOUND");
		final long eligibleActors = drafts.stream().map(draft -> actor(draft.cell().key())).distinct().count();
		final long gapActors = drafts.stream().map(draft -> actor(draft.cell().key())).distinct()
			.filter(actor -> !"PLANNED_OR_REUSED".equals(history.coverage().get(actor))).count();
		coverage.append(line("LIMITS", PhantomReserveCourse056.DIRECT_MAX_CELLS, PhantomReserveCourse056.DIRECT_BLOCK_LIMIT, 24,
			PhantomReserveCourse056.DIRECT_DISK_LIMIT,
			"HP_LOW_OUTSIDE_LIVE_RISK", "SAVED_COUNTS_ARE_NOT_LIVE_FLAGS"));
		coverage.append(line("RESULT", selected.size(), eligibleActors, gapActors, live ? "OPERATIONAL" : "BOUNDED_FIXTURE"));
		StockCombatTrainingCapture.requireDatabaseFree();
		final String exactCoverage = coverage.toString();
		final var plan = new StringBuilder(PhantomReserveCourse056.planHeader057(sourceCommit, artifact, demand, digest(exactCoverage),
			history.publication(), Instant.now().truncatedTo(ChronoUnit.MILLIS), live, selected.size()));
		for (Draft draft : selected) { plan.append(PhantomReserveCourse056.cellLine(draft.cell())); }
		final String exactPlan = plan.toString();
		final String pin = digest(exactPlan);
		atomicWrite(corpus.resolve("coverage.tsv"), exactCoverage, COVERAGE_BYTES, false);
		atomicWrite(corpus.resolve(PhantomReserveCourse056.PLAN), exactPlan, PhantomReserveCourse056.MAX_PLAN, false);
		PhantomReserveCourse056.readPlan(corpus, pin, true);
		System.out.printf("SEALED_057 plan=%s legal=%d eligible=%d priorGapsEligible=%d cells=%d worstBlocks=%d%n",
			pin, legal.size(), eligibleActors, gapActors, selected.size(), selected.size() * 64);
	}

	private static String render(List<String> values) { return values.isEmpty() ? "-" : String.join(",", values); }

	private static Actor actor(Key key) { return new Actor(key.classId(), key.level()); }

	static String demandIdentity(Path tool) throws Exception
	{
		return digest(line(CombatTraining053Course.sha(tool.resolve("demand.tsv")),
			CombatTraining053Course.sha(tool.resolve("demand-contexts.tsv"))));
	}

	private static Historical historical(Path dist) throws IOException
	{
		final Path learned = dist.resolve("learned");
		final Path old = learned.resolve(PhantomReserveCourse056.DIRECTORY);
		final String publication = PhantomReserveCourse056.read(old.resolve(PhantomReserveCourse056.PUBLICATION), 2048);
		final var publicationFields = publication.stripTrailing().split("\t", -1);
		require(publicationFields.length == 11 && publicationFields[0].equals(PhantomReserveCourse056.PUBLICATION_VERSION), "DIRECT_HISTORY_056_PUBLICATION");
		final var plan = PhantomReserveCourse056.readPlan(old, publicationFields[1]);
		require(plan.live(), "DIRECT_HISTORY_056_FIXTURE");
		final var index = PhantomReserveCourse056.verify(old, plan, publication);
		final var coverage = new HashMap<Actor, String>();
		final var inherited = new HashMap<Actor, Integer>();
		final String map = PhantomReserveCourse056.read(old.resolve("coverage.tsv"), PhantomReserveCourse056.MIB);
		for (String entry : map.lines().toList())
		{
			final var row = entry.split("\t", -1);
			if (row[0].equals("L"))
			{
				require(row.length == 4 && coverage.putIfAbsent(new Actor(Integer.parseInt(row[1]), Integer.parseInt(row[2])), row[3]) == null,
					"DIRECT_HISTORY_056_DUPLICATE");
			}
			else if (row[0].equals("I"))
			{
				inherited.merge(new Actor(Integer.parseInt(row[3]), Integer.parseInt(row[4])), 1, Math::addExact);
			}
		}
		final Path previous = learned.resolve("combat-training-053");
		final String exact = PhantomReserveCourse056.read(previous.resolve("coverage-catalog.tsv"), CombatTraining053Plan.MAX_DOCUMENT);
		require(digest(exact).equals(PhantomShotSimIndex.COVERAGE)
			&& digest(PhantomReserveCourse056.read(previous.resolve("terminal.tsv"), 2048)).equals(PhantomReserveCourse056.LEGACY_TERMINAL),
			"DIRECT_HISTORY_053_PIN");
		final var previousActors = new HashSet<Actor>();
		for (String entry : exact.lines().filter(row -> row.startsWith("LEVEL\t")).toList())
		{
			final var row = entry.split("\t", -1);
			require(previousActors.add(new Actor(Integer.parseInt(row[1]), Integer.parseInt(row[2]))), "DIRECT_HISTORY_053_DUPLICATE");
		}
		require(previousActors.equals(coverage.keySet()), "DIRECT_HISTORY_DENOMINATOR");
		final var planned = new HashMap<Actor, Integer>();
		final var closed = new HashMap<Actor, Integer>();
		final var qualified = new HashMap<Actor, Integer>();
		final var keys = new HashSet<Key>();
		for (int i = 0; i < plan.cells().size(); i++)
		{
			final Key key = plan.cells().get(i).key();
			final var actor = actor(key);
			require(coverage.containsKey(actor) && keys.add(key), "DIRECT_HISTORY_056_ACTOR");
			planned.merge(actor, 1, Math::addExact);
			if (i < index.header().closed()) { closed.merge(actor, 1, Math::addExact); }
		}
		for (var row : index.reserveRows()) { qualified.merge(actor(row.key()), 1, Math::addExact); }
		for (var entry : coverage.entrySet())
		{
			final Actor actor = entry.getKey();
			require("PLANNED_OR_REUSED".equals(entry.getValue()) == (planned.containsKey(actor) || inherited.containsKey(actor)),
				"DIRECT_HISTORY_056_COVERAGE");
		}
		return new Historical(digest(publication), Map.copyOf(coverage), Map.copyOf(planned), Map.copyOf(closed), Map.copyOf(qualified),
			Map.copyOf(inherited), keys);
	}

	private static void appendObserved(StringBuilder coverage, Path tool) throws IOException
	{
		final var rows = PhantomReserveCourse056.read(tool.resolve("demand-contexts.tsv"), 64 * 1024).lines().toList();
		final var snapshot = rows.getFirst().split("\t", -1);
		require(snapshot.length == 2 && snapshot[0].equals("observed/057"), "DIRECT_DEMAND_SNAPSHOT");
		coverage.append(line("OBSERVED", snapshot[0], Instant.parse(snapshot[1])));
		for (String entry : rows.subList(1, rows.size()))
		{
			final var row = entry.split("\t", -1);
			require(row.length == 9 && row[8].equals("UNKNOWN_STOCK_FLAGS"), "DIRECT_DEMAND_FLAGS");
			coverage.append(line("OBSERVED_BAND", entry));
		}
	}

	private static Map<Actor, List<Demand>> groupDemand(Path tool) throws IOException
	{
		return CombatTraining053Plan.readDemand(tool.resolve("demand.tsv")).stream().limit(MAX_DEMAND)
			.collect(Collectors.groupingBy(Demand::actor));
	}

	private static Weapons stockWeapons(Path stock, StringBuilder coverage) throws Exception
	{
		final var stocks = new TreeMap<String, Integer>();
		final var weapons = new ArrayList<Variant>();
		for (Weapon weapon : ItemData.getInstance().getAllWeapons())
		{
			final var variant = PhantomDirectCombat057.describe(weapon, Integer.MAX_VALUE);
			stocks.merge(variant.grade() + "/" + variant.family() + "/" + variant.status(), 1, Math::addExact);
			if (variant.mayModelAfterEquipCheck() && weapon.isTradeable()) { weapons.add(variant); }
		}
		stocks.forEach((key, count) -> coverage.append(line("WEAPONS", key, count)));
		final var templates = weapons.stream().sorted(Comparator.comparingInt((Variant variant) -> variant.grade().getLevel()).reversed()
			.thenComparing(variant -> !variant.modeled()).thenComparingInt(Variant::itemId)).toList();
		return new Weapons(templates, crossbowRaceFences(stock, coverage));
	}

	private static Map<Integer, Set<Race>> crossbowRaceFences(Path stock, StringBuilder coverage) throws Exception
	{
		// Only a top-level, single player predicate proves a race exclusion. Every admitted loadout still checks native equip.
		final var races = new TreeMap<Integer, Set<Race>>();
		final var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		final var parser = factory.newDocumentBuilder();
		try (var files = Files.list(stock.resolve("data/stats/items")))
		{
			for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".xml")).sorted().toList())
			{
				if (!Files.readString(file).contains("CROSSBOW")) { continue; }
				final var items = parser.parse(file.toFile()).getElementsByTagName("item");
				for (int i = 0; i < items.getLength(); i++)
				{
					if (!(items.item(i) instanceof Element item)) { continue; }
					final int id = Integer.parseInt(item.getAttribute("id"));
					if (!(ItemData.getInstance().getTemplate(id) instanceof Weapon weapon) || route(PhantomDirectCombat057.describe(weapon, Integer.MAX_VALUE)) != Route.CROSSBOW)
					{ continue; }
					final var conditions = item.getElementsByTagName("conditions");
					if (conditions.getLength() != 1 || conditions.item(0).getParentNode() != item) { continue; }
					final var children = conditions.item(0).getChildNodes();
					final var elements = new ArrayList<Element>();
					for (int n = 0; n < children.getLength(); n++)
					{ if (children.item(n) instanceof Element condition) { elements.add(condition); } }
					if (elements.size() != 1 || !"player".equals(elements.getFirst().getTagName()) || !elements.getFirst().hasAttribute("races"))
					{ continue; }
					final var allowed = EnumSet.noneOf(Race.class);
					for (String label : elements.getFirst().getAttribute("races").split(",")) { allowed.add(Race.valueOf(label)); }
					races.put(id, Set.copyOf(allowed));
				}
			}
		}
		races.forEach((item, allowed) -> coverage.append(line("STOCK_RACES", item, allowed.stream().sorted().toList())));
		return Map.copyOf(races);
	}

	private static Map<Integer, Targets> targets()
	{
		final var stock = NpcData.getInstance().getTemplates(npc -> npc.isType("Monster") && npc.isTargetable() && !npc.isUndying()
			&& !npc.isQuestMonster() && npc.getExp() > 0 && npc.getBaseHpMax() > 0);
		final var byLevel = new HashMap<Integer, Targets>();
		for (int level = 1; level <= CombatTraining053Plan.MAX_LEVEL; level++)
		{
			final int exact = level;
			final var nearby = stock.stream().filter(npc -> Math.abs(npc.getLevel() - exact) <= 8)
				.sorted(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - exact)).thenComparingInt(NpcTemplate::getId))
				.toList();
			final var lower = new LinkedHashMap<Byte, NpcTemplate>();
			for (NpcTemplate npc : nearby)
			{
				if (npc.getLevel() < exact) { lower.putIfAbsent(npc.getLevel(), npc); }
			}
			byLevel.put(level, new Targets(nearby.stream().limit(2).map(NpcTemplate::getId).toList(), List.copyOf(lower.values())));
		}
		return Map.copyOf(byLevel);
	}

	private static Ranks ranks(PhantomCombatContextCatalog catalog, PhantomCombatScenarioGenerator generator, Actor actor)
	{
		final var physical = new ArrayList<String>();
		final var magic = new ArrayList<String>();
		final var candidates = new ArrayList<Skill>();
		for (var candidate : generator.actor(actor.classId(), actor.level(), 0).candidates())
		{
			final var rank = candidate.rank();
			final Skill skill = catalog.definition(rank);
			final var facts = PhantomNativeCombatCapability.mechanics(skill);
			if (facts != null)
			{
				(facts.kind() == DamageKind.MAGIC ? magic : physical).add(rank.skillId() + "/" + rank.skillLevel());
				if (facts.drainRatio() == 0 && skill.isDamage() && skill.getTargetType() == TargetType.ONE && !skill.isPvPOnly()
					&& skill.isMagic() == skill.useSpiritShot() && skill.isPhysical() == skill.useSoulShot()
					&& skill.getHpConsume() == 0 && skill.getItemConsumeCount() == 0 && skill.getChargeConsumeCount() == 0
					&& skill.getMaxSoulConsumeCount() == 0)
				{ candidates.add(skill); }
			}
		}
		return new Ranks(List.copyOf(physical), List.copyOf(magic), List.copyOf(candidates));
	}

	private static void proposals(PhantomCombatScenarioGenerator generator, Actor actor, Ranks ranks, int expertise, boolean gap,
		List<Demand> demands, Weapons weapons, Targets targets, StringBuilder coverage, List<Draft> drafts) throws Exception
	{
		for (Demand actual : demands)
		{
			final var item = ItemData.getInstance().getTemplate(actual.recipe().weapon());
			final var weapon = PhantomDirectCombat057.describe(item instanceof Weapon stock ? stock : null, expertise);
			final Route route = route(weapon);
			if (route == null || !weapon.mayModelAfterEquipCheck())
			{ coverage.append(line("D", actor.classId(), actor.level(), actual.recipe().weapon(), actual.recipe().npc(), weapon.status(), "OUTSIDE_057_DIRECT_DEMAND")); }
			else { propose(generator, actor, weapon, actual.recipe().npc(), route, ranks, gap, actual.count(), coverage, drafts); }
		}
		for (Route route : Route.values())
		{
			if (route == Route.MAGIC && ranks.magic().isEmpty())
			{ coverage.append(line("G", actor.classId(), actor.level(), route, "NO_STOCK_DIRECT_MAGIC_RANK")); continue; }
			final var race = PlayerClass.getPlayerClass(actor.classId()).getRace();
			final var eligible = representative(weapons.templates(), route, ranks, expertise, weapons.stockRaces(), race);
			if (eligible.isEmpty())
			{ coverage.append(line("G", actor.classId(), actor.level(), route, "NO_REPRESENTATIVE_OF_LEGAL_GRADE_OR_STOCK_RACE")); continue; }
			if (targets.nearest().isEmpty())
			{ coverage.append(line("G", actor.classId(), actor.level(), route, "NO_ORDINARY_STOCK_TARGET")); continue; }
			breadth(generator, actor, eligible, targets, route, ranks, gap, coverage, drafts);
		}
	}

	private static Route route(Variant variant)
	{
		return switch (variant.family())
		{
			case BOW -> Route.BOW;
			case CROSSBOW -> Route.CROSSBOW;
			case SWORD, BLUNT, DAGGER, ANCIENTSWORD, RAPIER -> Route.MAGIC;
			default -> null;
		};
	}

	private static List<Variant> representative(List<Variant> weapons, Route route, Ranks ranks, int expertise,
		Map<Integer, Set<Race>> stockRaces, Race race)
	{
		// Keep one stock item per grade and family. A legal ordinary weapon remains a fallback for a spell.
		final var selected = new LinkedHashMap<String, Variant>();
		final var order = route == Route.MAGIC ? weapons.stream().sorted(Comparator.comparing(weapon -> !weapon.weapon().isMagicWeapon())).toList() : weapons;
		for (Variant weapon : order)
		{
			if (weapon.grade().getLevel() > expertise || route(weapon) != route
				|| stockRaces.containsKey(weapon.itemId()) && !stockRaces.get(weapon.itemId()).contains(race)) { continue; }
			if (route != Route.MAGIC && ranks.physical().isEmpty() && ranks.magic().isEmpty())
			{ return List.of(weapon); }
			selected.putIfAbsent(weapon.grade() + "/" + weapon.family(), weapon);
			if (selected.size() >= 3) { break; }
		}
		return List.copyOf(selected.values());
	}

	private static void breadth(PhantomCombatScenarioGenerator generator, Actor actor, List<Variant> weapons, Targets targets,
		Route route, Ranks ranks, boolean gap, StringBuilder coverage, List<Draft> drafts) throws Exception
	{
		for (Variant weapon : weapons)
		{
			for (int target : targets.nearest())
			{
				if (propose(generator, actor, weapon, target, route, ranks, gap, 0, coverage, drafts)) { return; }
			}
			if (gap && !ranks.magic().isEmpty())
			{
				final boolean ranged = route != Route.MAGIC;
				final var lower = targets.lower().stream().filter(npc -> !targets.nearest().contains(npc.getId())
					&& possible(ranks, weapon.weapon(), ranged, ranged ? 8 : 120, actor.level(), npc.getLevel())).limit(2).toList();
				for (NpcTemplate npc : lower)
				{
					// The actor level and learned ranks never move when choosing a nearby legal NPC.
					if (propose(generator, actor, weapon, npc.getId(), route, ranks, true, 0, coverage, drafts)) { return; }
				}
				if (lower.isEmpty())
				{ coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), "NO_NEARBY_LOWER_NPC_FOR_EXACT_DIRECT_RANKS")); }
			}
		}
	}

	private static boolean propose(PhantomCombatScenarioGenerator generator, Actor actor, Variant weapon, int npc, Route route,
		Ranks ranks, boolean gap, int demand, StringBuilder coverage, List<Draft> drafts) throws Exception
	{
		final boolean ranged = route != Route.MAGIC;
		final var ammo = ranged ? PhantomDirectCombat057.ammunition(weapon.weapon()) : null;
		if (ranged && ammo == null)
		{
			coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), npc, weapon.grade(), "NO_EXACT_GRADE_AMMUNITION"));
			return false;
		}
		final int item = ammo == null ? 0 : ammo.getId();
		final int count = ammo == null ? 0 : AMMO;
		final String phase = (gap ? "GAP_" : "") + (demand > 0 ? "DEMAND" : "BREADTH");
		for (int distance : ranged ? new int[] { 120, 8 } : new int[] { 120 })
		{
			final var recipe = new Recipe(actor, weapon.itemId(), npc, distance, item, count);
			if (!possible(ranks, weapon.weapon(), ranged, distance, actor.level(), 0))
			{
				coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), weapon.grade(), npc, recipe.context(),
					"FEWER_THAN_TWO_DIRECT_ACTIONS_BY_STOCK_WEAPON_AND_CAST_RANGE"));
				continue;
			}
			final var template = NpcData.getInstance().getTemplate(npc);
			if (gap && template != null && !possible(ranks, weapon.weapon(), ranged, distance, actor.level(), template.getLevel()))
			{
				coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), weapon.grade(), npc, recipe.context(),
					"FEWER_THAN_TWO_DIRECT_ACTIONS_AT_EXACT_NPC_LEVEL", template.getLevel()));
				continue;
			}
			if (!captureDrafts(generator, recipe, weapon, route, phase, demand, coverage, drafts)) { continue; }
			if (demand == 0 && variationLevel(actor.level()))
			{
				if (possible(ranks, weapon.weapon(), ranged, 300, actor.level(), gap && template != null ? template.getLevel() : 0))
				{ captureDrafts(generator, new Recipe(actor, weapon.itemId(), npc, 300, item, count), weapon, route, "VARIATION", demand, coverage, drafts); }
				if (ranged)
				{
					captureDrafts(generator, new Recipe(actor, weapon.itemId(), npc, distance, item, 1), weapon, route,
						"VARIATION", demand, coverage, drafts);
				}
			}
			return true;
		}
		return false;
	}

	private static boolean variationLevel(int level) { return level <= 16 || level % 10 == 0 || level == 85; }

	private static boolean possible(Ranks ranks, Weapon weapon, boolean ranged, int distance, int actorLevel, int targetLevel)
	{
		final int requiredSkills = ranged ? 1 : 2;
		return ranks.candidates().stream().filter(skill -> skill.matchesScalarWeaponConditions(weapon)
			&& (skill.getCastRange() < 0 || skill.getCastRange() >= distance)
			&& (targetLevel == 0 || PhantomNativeCombatCapability.magicLevelReady(PhantomNativeCombatCapability.mechanics(skill), actorLevel, targetLevel)))
			.limit(requiredSkills).count() == requiredSkills;
	}

	private static boolean captureDrafts(PhantomCombatScenarioGenerator generator, Recipe recipe, Variant weapon, Route route,
		String phase, int demand, StringBuilder coverage, List<Draft> drafts) throws Exception
	{
		final Actor actor = recipe.actor();
		final Captured captured;
		try
		{
			captured = audit(recipe, weapon, (player, target) ->
			{
				final var fixture = PhantomShotAwareCombatTraining.capture057(generator, player, target);
				final String portable = PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player);
				if (portable == null) { throw new IllegalArgumentException("NONPORTABLE_DIRECT_BOOK"); }
				return new Captured(fixture, portable);
			});
		}
		catch (IllegalArgumentException refusal)
		{
			coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), weapon.grade(), recipe.npc(), recipe.context(),
				CombatTrainingCurriculum.reason(refusal.getMessage())));
			return false;
		}
		final var fixture = captured.fixture();
		final var moves = CombatTraining055Supplement.moves(fixture);
		final boolean basic = fixture.actions().values().stream().anyMatch(PhantomShotAwareCombatTraining.Action::basic);
		final String basicRefusal = fixture.scalar().basicRefusal();
		final var directRanks = fixture.scalar().actor().candidates().stream()
			.filter(candidate -> candidate.ability() == PhantomCombatScenarioGenerator.Ability.DIRECT)
			.map(PhantomCombatScenarioGenerator.Candidate::rank).collect(Collectors.toSet());
		final String refusedRanks = fixture.scalar().refusals().stream().filter(refusal -> directRanks.contains(refusal.rank()))
			.map(refusal -> refusal.rank().skillId() + "/" + refusal.rank().skillLevel() + "/" + refusal.reason()).collect(Collectors.joining(","));
		final String rejection = moves.isEmpty() ? "NO_LEGAL_DIRECT_ACTION" : moves.size() == 1 ? "ONLY_ONE_LEGAL_ACTION"
			: moves.size() > 64 ? "DIRECT_ACTION_LIST_BOUND"
			: route == Route.MAGIC && basic ? "ORDINARY_ATTACK_WITHIN_RANGE"
			: route != Route.MAGIC && !basic ? "NO_LEGAL_RANGED_BASIC" : null;
		final var actionList = new StringBuilder();
		for (var move : moves)
		{
			final var action = fixture.actions().get(move.id());
			if (!actionList.isEmpty()) { actionList.append(','); }
			actionList.append(action.basic() ? "BASIC" : action.magic() ? "MAGIC" : "PHYSICAL").append('/').append(move.id())
				.append('/').append(move.skill().rank());
		}
		if (rejection != null)
		{
			coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), weapon.grade(), recipe.npc(), recipe.context(),
				rejection, basicRefusal, actionList, refusedRanks, new TreeMap<>(fixture.actionGaps())));
			return false;
		}
		final var setups = setups(fixture, route, recipe.count() == 1, variationLevel(actor.level()));
		if (setups.isEmpty())
		{
			coverage.append(line("G", actor.classId(), actor.level(), route, weapon.itemId(), weapon.grade(), recipe.npc(), recipe.context(),
				"NO_SUPPORTED_EXACT_SHOT_REGIME", basicRefusal, actionList, refusedRanks, new TreeMap<>(fixture.gaps()), new TreeMap<>(fixture.actionGaps())));
			return false;
		}
		coverage.append(line("R", actor.classId(), actor.level(), route, weapon.itemId(), weapon.grade(), recipe.npc(), recipe.context(),
			"CANDIDATE_057", demand, basicRefusal, actionList, refusedRanks, new TreeMap<>(fixture.actionGaps()),
			NpcData.getInstance().getTemplate(recipe.npc()).getLevel()));
		for (int i = 0; i < setups.size(); i++)
		{
			final var setup = setups.get(i);
			final var key = PhantomDirectCombat057.key(actor.classId(), actor.level(), weapon.itemId(), recipe.npc(), captured.portable(),
				setup.prepares(), stock(fixture, setup.physical()), stock(fixture, setup.magic()), setup.bands());
			final String context = recipe.context();
			final String frame = digest(line("CURRENT_STOCK_CAPTURE_057", List.of(actor.classId(), actor.level(), weapon.itemId(), recipe.npc()),
				fixture.fingerprint(), context));
			final var cell = new Cell(i == 0 ? phase : "VARIATION", -1, fixture.fingerprint(), frame, setup.prepares(), shotLine(setup.physical()),
				shotLine(setup.magic()), key, moves.stream().map(PhantomCombatScalarTraining.Move::skill).toList(), context);
			drafts.add(new Draft(cell, route, demand));
		}
		return true;
	}

	private static List<Setup> setups(Fixture fixture, Route route, boolean lastAmmo, boolean finiteStock)
	{
		final boolean physical = route != Route.MAGIC && supported(fixture, Mode.SS);
		final boolean sps = supported(fixture, Mode.SPS);
		final boolean bss = supported(fixture, Mode.BSS);
		if (!physical && !sps && !bss) { return List.of(); }
		final var regimes = new ArrayList<Setup>();
		if (physical) { regimes.add(new Setup(true, SS, NONE, FULL)); }
		if (!lastAmmo)
		{
			if (sps) { regimes.add(new Setup(true, NONE, SPS, FULL)); }
			if (bss) { regimes.add(new Setup(true, NONE, BSS, FULL)); }
			if (physical && (sps || bss)) { regimes.add(new Setup(true, SS, bss ? BSS : SPS, FULL)); }
			final var primary = regimes.getFirst();
			if (fixture.actions().values().stream().allMatch(action -> action.move().mp() <= fixture.scalar().mp() * .02))
			{ regimes.add(new Setup(primary.prepares(), primary.physical(), primary.magic(), LOW_MP)); }
			if (finiteStock && physical)
			{ regimes.add(new Setup(false, new Shots(Mode.SS, 2, true, true), NONE, FULL)); }
			if (finiteStock && route == Route.MAGIC)
			{ regimes.add(new Setup(false, NONE, new Shots(bss ? Mode.BSS : Mode.SPS, 2, true, true), FULL)); }
		}
		return regimes;
	}

	private static boolean supported(Fixture fixture, Mode mode)
	{
		return fixture.stock().containsKey(mode) && !fixture.gaps().containsKey(mode)
			&& fixture.actions().values().stream().anyMatch(action -> action.damage().containsKey(mode));
	}

	private static Stock stock(Fixture fixture, Shots shots)
	{
		if (shots.mode() == Mode.NONE) { return new Stock(DirectShot.NONE, 0, null, null); }
		final var reserve = fixture.stock().get(shots.mode());
		return new Stock(DirectShot.valueOf(shots.mode().name()), reserve.item(), null,
			new Channel((long) reserve.price() * shots.uses(), reserve.price(), shots.auto(), shots.charged()));
	}

	private static String shotLine(Shots shots)
	{
		return shots.mode() + "/" + shots.uses() + "/" + shots.auto() + "/" + shots.charged();
	}

	private static List<Draft> select(List<Draft> drafts, HashSet<Key> history, boolean live) throws IOException
	{
		final var ordering = Comparator.comparingInt((Draft draft) -> PHASES.indexOf(draft.cell().phase()))
			.thenComparing(draft -> draft.cell().key().level() > 16)
			.thenComparing(Comparator.comparingInt(Draft::demand).reversed())
			.thenComparing(draft -> actor(draft.cell().key()), ACTORS);
		final var keys = new HashSet<>(history);
		final var distinct = drafts.stream().sorted(ordering).filter(draft -> keys.add(draft.cell().key()))
			.limit(PhantomReserveCourse056.DIRECT_MAX_CELLS).toList();
		if (live) { return distinct; }
		final int limit = Integer.getInteger("phantom.course057.fixtureCells", 24);
		require(limit > 0 && limit <= 256, "DIRECT_COURSE_FIXTURE_SIZE");
		final var strata = new LinkedHashMap<String, List<Draft>>();
		for (Draft draft : distinct)
		{
			final var key = draft.cell().key();
			final int levelBand = key.level() <= 16 ? 0 : key.level() < 61 ? 1 : 2;
			final String group = draft.route() + "/" + key.physical() + "/" + key.magic() + "/" + levelBand
				+ "/" + draft.cell().context().endsWith("/1");
			strata.computeIfAbsent(group, _ -> new ArrayList<>()).add(draft);
		}
		final var fixture = new ArrayList<Draft>();
		for (int sample = 0; fixture.size() < Math.min(limit, distinct.size()); sample++)
		{
			for (List<Draft> stratum : strata.values())
			{
				if (sample < stratum.size()) { fixture.add(stratum.get(sample)); }
				if (fixture.size() == limit) { break; }
			}
		}
		return fixture.stream().sorted(ordering).toList();
	}

	private static <T> T audit(Recipe recipe, Variant weapon, StockCombatTrainingCapture.StockRead<T> read) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit057(recipe.actor().classId(),
			recipe.actor().level(), weapon, recipe.npc(), recipe.distance(), recipe.ammunition(), recipe.count(), read));
	}

	static CombatTraining055Supplement.Result train(PhantomCombatScenarioGenerator generator, PhantomCombatTrainingWorkers workers,
		Cell cell, long deadlineNanos, int lanes) throws Exception
	{
		final var key = cell.key();
		final var actor = actor(key);
		final var fields = cell.context().split("/", -1);
		final var recipe = new Recipe(actor, key.weaponId(), key.npcId(), Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
		final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(actor.classId()), actor.level());
		final var template = ItemData.getInstance().getTemplate(recipe.weapon());
		final var weapon = PhantomDirectCombat057.describe(template instanceof Weapon stock ? stock : null, expertise);
		final var physical = CombatTraining056Plan.shots(cell.physical());
		final var magic = CombatTraining056Plan.shots(cell.magic());
		final var captured = audit(recipe, weapon, (player, target) ->
		{
			final var fixture = PhantomShotAwareCombatTraining.capture057(generator, player, target);
			final String portable = PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player);
			require(fixture.fingerprint().equals(cell.capture()) && portable != null, "DIRECT_COURSE_CAPTURE_PIN");
			final var owner = (PhantomNativeWorkScope) player.getNativeWorkOwner();
			owner.requireOffensiveShots(cell.prepares());
			final var physicalItem = CombatTraining055Supplement.install(player, fixture, physical);
			final var magicItem = CombatTraining055Supplement.install(player, fixture, magic);
			final var model = PhantomPaidCombatProjection.mechanical(player, target, fixture.scalar(), 0, true, true);
			require(model.fingerprint().equals(fixture.fingerprint()), "DIRECT_COURSE_NEUTRAL_STOCK_PIN");
			final var regime = PhantomReserveShots055.capture(player, player.getActiveWeaponInstance(), player.getActiveWeaponItem(), owner, model, true);
			require(regime != null && regime.prepares() == cell.prepares() && regime.physical().item() == physicalItem && regime.magic().item() == magicItem
				&& CombatTraining055Supplement.matches(regime.physical(), physical) && CombatTraining055Supplement.matches(regime.magic(), magic),
				"DIRECT_COURSE_NATIVE_STOCK");
			require(key.equals(PhantomDirectCombat057.key(key.classId(), key.level(), key.weaponId(), key.npcId(), portable, regime.prepares(),
				regime.physical(), regime.magic(), key.bands())), "DIRECT_COURSE_CAPTURE_KEY");
			return new CapturedCell(fixture, portable, regime);
		});
		final var moves = CombatTraining055Supplement.moves(captured.fixture());
		require(cell.actions().equals(moves.stream().map(PhantomCombatScalarTraining.Move::skill).toList()), "DIRECT_COURSE_ACTIONS");
		return CombatTraining055Supplement.compareDirect(workers, captured, key, moves, deadlineNanos, lanes);
	}
}
