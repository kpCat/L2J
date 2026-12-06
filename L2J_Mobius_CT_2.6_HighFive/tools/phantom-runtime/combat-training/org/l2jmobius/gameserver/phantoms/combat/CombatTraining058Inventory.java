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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.EnchantSkillGroupsData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSkillInventory.Ability;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSkillInventory.Category;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** DB-free stock audit. Historical evidence is read through the original sealed-plan and terminal readers. */
public final class CombatTraining058Inventory
{
	private static final int PROFESSIONS = 103, PAIRS = 4271, COVERED = 2982;
	private static final int LAST_LEVEL = 85;
	private static final String PLAN_056 = "08a121a8673938e9a3533944ea6881d8f2360364b9bf81d8d84f8fdc1f953075";
	private static final String PLAN_057 = "a5c690806cd1dbf02eece146cf8ed2e341a0355433974143070bb9c6daea7ec5";
	private static final String TERMINAL_056 = "68f3a20553acf6bf0112e2c1533bda6adf97ca1b9be0dfc37160c83532f163f9";
	private static final String TERMINAL_057 = "e57522026f32aa35777fa8f5a80c3cce2b81dd263cbdc8b9925977ec2f565015";
	private static final String INDEX_056 = "e4fec3c75e5019da1407d7c20bfbd6956b640a06ccafee47ccc73b4ac55d9cc0";
	private static final String INDEX_057 = "3d208a3d0720bee90facdc3eb530f61dffa3dd8ad01ed0786dc543429b582a44";
	private static final Comparator<Actor> ACTORS = Comparator.comparingInt(Actor::classId).thenComparingInt(Actor::level);

	record Actor(int classId, int level) { }
	record Course(int closed, int qualified, Map<Actor, Count> pairs, Map<Actor, Map<SkillRef, Count>> skills) { }
	record History(Course reserve, Course direct, Map<Actor, String> reserveState, Map<Actor, String> directState,
		Map<Actor, Integer> inherited, Map<Actor, Set<String>> directReasons, Set<Actor> gaps, int covered) { }

	static final class Count
	{
		private int planned, closed, qualified;
		int planned() { return planned; }
		int closed() { return closed; }
		int qualified() { return qualified; }
		@Override public String toString() { return planned + "/" + closed + "/" + qualified; }
	}

	private record Past(Course course, Map<Actor, String> states, Map<Actor, Integer> inherited,
		Map<Actor, Set<String>> reasons, String publication, String historicalPublication) { }

	static Set<Actor> gaps(Path dist) throws IOException { return history(dist).gaps(); }

	static History history(Path dist) throws IOException
	{
		final var root = dist.toRealPath().resolve("learned");
		final Past reserve = past(root.resolve(PhantomReserveCourse056.DIRECTORY), false);
		final Past direct = past(root.resolve(PhantomReserveCourse056.DIRECT_DIRECTORY), true);
		final var legal = reserve.states().keySet();
		require(reserve.publication().equals(direct.historicalPublication()) && legal.equals(direct.states().keySet())
			&& legal.containsAll(reserve.course().pairs().keySet()) && legal.containsAll(direct.course().pairs().keySet())
			&& legal.containsAll(reserve.inherited().keySet()) && legal.containsAll(direct.reasons().keySet())
			&& legal.size() == PAIRS && legal.stream().map(Actor::classId).distinct().count() == PROFESSIONS, "HISTORICAL_LEGAL_SET");
		final var covered = new HashSet<Actor>();
		int reserveCovered = 0, directCovered = 0;
		for (Actor actor : legal)
		{
			final boolean hadReserve = reserve.course().pairs().containsKey(actor) || reserve.inherited().containsKey(actor);
			final boolean hadDirect = direct.course().pairs().containsKey(actor);
			require((hadReserve ? "PLANNED_OR_REUSED" : "UNSUPPORTED_055_WEAPON_OR_NO_DIRECT_ALTERNATIVE").equals(reserve.states().get(actor))
				&& (hadDirect ? "CANDIDATE_057" : "NO_ELIGIBLE_REPRESENTATIVE_RECIPE").equals(direct.states().get(actor)), "HISTORICAL_ACTOR_COVERAGE");
			if (hadReserve) { reserveCovered++; }
			if (hadDirect) { directCovered++; }
			if (hadReserve || hadDirect) { covered.add(actor); }
		}
		require(reserveCovered == 2655 && directCovered == 1865 && covered.size() == COVERED, "HISTORICAL_COVERAGE_DENOMINATOR");
		final var gaps = new HashSet<>(legal);
		gaps.removeAll(covered);
		return new History(reserve.course(), direct.course(), reserve.states(), direct.states(), reserve.inherited(), direct.reasons(), Set.copyOf(gaps), COVERED);
	}

	private static Past past(Path root, boolean direct) throws IOException
	{
		final var plan = PhantomReserveCourse056.readPlan(root, direct ? PLAN_057 : PLAN_056, direct);
		final String publication = PhantomReserveCourse056.read(root.resolve(PhantomReserveCourse056.PUBLICATION), 2048);
		final var index = PhantomReserveCourse056.verify(root, plan, publication);
		final var header = index.header();
		final int closed = header.closed(), qualified = index.rowCount();
		require(plan.live() && "COURSE_COMPLETE".equals(header.terminal()) && closed == plan.cells().size()
			&& closed == (direct ? 7080 : 20396) && qualified == (direct ? 1073 : 855)
			&& (direct ? TERMINAL_057 : TERMINAL_056).equals(header.terminalProof())
			&& (direct ? INDEX_057 : INDEX_056).equals(publication.stripTrailing().split("\t", -1)[10]), "HISTORICAL_TERMINAL_PIN");
		final var states = new HashMap<Actor, String>();
		final var inherited = new HashMap<Actor, Integer>();
		final var reasons = new HashMap<Actor, Set<String>>();
		final var coverage = PhantomReserveCourse056.read(root.resolve("coverage.tsv"), (direct ? 16 : 1) * PhantomReserveCourse056.MIB);
		for (var entry : coverage.lines().toList())
		{
			final String[] row = entry.split("\t", -1);
			switch (row[0])
			{
				case "L" ->
				{
					require(row.length == (direct ? 13 : 4) && states.putIfAbsent(actor(row, 1), row[row.length - 1]) == null,
						"HISTORICAL_COVERAGE_ACTOR");
				}
				case "I" ->
				{
					require(!direct && row.length == 9 && row[8].equals(PhantomReserveCourse056.RESERVE_PROOF), "HISTORICAL_INHERITED");
					inherited.merge(actor(row, 3), 1, Math::addExact);
				}
				case "G" ->
				{
					require(direct && row.length >= 5, "HISTORICAL_GAP_REASON");
					final String reason = row[Math.min(row.length - 1, 8)];
					reasons.computeIfAbsent(actor(row, 1), ignored -> new TreeSet<>()).add(row[3] + "/" + reason);
				}
				default -> { }
			}
		}
		final var pairs = new HashMap<Actor, Count>();
		final var skills = new HashMap<Actor, Map<SkillRef, Count>>();
		for (int i = 0; i < plan.cells().size(); i++)
		{
			final var cell = plan.cells().get(i);
			final var actor = new Actor(cell.key().classId(), cell.key().level());
			final Count count = pairs.computeIfAbsent(actor, ignored -> new Count());
			count.planned++;
			if (i < closed) { count.closed++; }
			for (var action : cell.actions())
			{
				if (action.id() == 0) { continue; }
				final Count rank = skillCount(skills, actor, action);
				rank.planned++;
				if (i < closed) { rank.closed++; }
			}
		}
		for (var row : index.reserveRows())
		{
			final var actor = new Actor(row.key().classId(), row.key().level());
			pairs.get(actor).qualified++;
			if (row.preferred().id() != 0) { skillCount(skills, actor, row.preferred()).qualified++; }
		}
		return new Past(new Course(closed, qualified, pairs, skills), states, inherited, reasons,
			PhantomCombatScenarioGenerator.digest(publication), plan.historicalPublication());
	}

	private static Actor actor(String[] row, int offset)
	{
		return new Actor(Integer.parseInt(row[offset]), Integer.parseInt(row[offset + 1]));
	}

	private static Count skillCount(Map<Actor, Map<SkillRef, Count>> all, Actor actor, PhantomCombatKnowledge.Skill action)
	{
		return all.computeIfAbsent(actor, ignored -> new HashMap<>())
			.computeIfAbsent(new SkillRef(action.id(), action.rank()), ignored -> new Count());
	}

	private static String count(Count value) { return value == null ? "0/0/0" : value.toString(); }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length != 3) { throw new IllegalArgumentException("Expected prior dist, isolated stock datapack and new audit TSV path"); }
			final Path dist = Path.of(args[0]).toRealPath();
			final Path stock = Path.of(args[1]).toRealPath();
			final Path requested = Path.of(args[2]).toAbsolutePath().normalize();
			final Path output = requested.getParent().toRealPath().resolve(requested.getFileName());
			require(!output.startsWith(dist) && !output.startsWith(stock), "OUTPUT_INSIDE_READ_ONLY_INPUT");
			inspect(dist, stock, output);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	static void inspect(Path dist, Path stock, Path output) throws Exception
	{
		final History history = history(dist);
		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		final var catalog = PhantomCombatContextCatalog.load(stock);
		final var legal = catalog.professions().values().stream().flatMap(profession -> IntStream.rangeClosed(1, LAST_LEVEL)
			.filter(level -> catalog.band(profession.id(), level) != PhantomCombatKnowledge.UNKNOWN)
			.mapToObj(level -> new Actor(profession.id(), level))).sorted(ACTORS).toList();
		require(legal.size() == PAIRS && catalog.professions().size() == PROFESSIONS && new HashSet<>(legal).equals(history.reserveState().keySet()),
			"STOCK_LEGAL_SET");
		final var stats = new Summary();
		try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			line(writer, "combat-class-rank-inventory/058/1", catalog.fingerprint(), PROFESSIONS, PAIRS, history.covered(), history.gaps().size());
			line(writer, "SCHEMA", "C=canonical class/rank unlock; D=rank definition; A=acquired rank observation; P=pair outcome; S=totals",
				"056/057 counts=planned/terminal-closed/index-qualified; rank qualified counts only the preferred rank",
				"Canonical eligibility joins C.minimumLevel with P.level; A shows exact acquired ranks including any outside the tree",
				"Native cost modifiers shown for the unarmed daytime stock book; exact equipment, hostile target and combat state still need scene capture");
			line(writer, "FIELDS_C", "class", "skill", "rank", "minimumLevel", "autoGet", "learnedByNpc", "definition");
			line(writer, "FIELDS_D", "skill", "rank", "name", "category", "target", "affectScope", "mode", "negative", "magic", "static",
				"area", "castRange", "effectRange", "trait", "magicLevel", "activationRate", "abnormal", "abnormalRank", "seconds",
				"hitMs", "coolMs", "reuseMs", "reuseGroup", "initialMP", "castMP", "HP", "item", "itemCount", "charges", "souls",
				"castConditions", "itemConditions", "transformation", "enchantRoute", "enchantRank", "inventorySupport", "utilityShape", "effects");
			line(writer, "FIELDS_A", "class", "level", "skill", "rank", "origin", "nativeBookOrRoute", "observedInitialMP", "observedCastMP", "056", "057");
			line(writer, "FIELDS_P", "class", "level", "className", "race", "role", "expertise", "056State", "056", "055Reused",
				"057State", "057", "057Reasons", "priorGap", "acquiredRanks", "appliedPassiveRanks", "utilityCandidates", "utilityShapeSummary", "utilityDiscovery");
			final var definitions = new HashSet<SkillRef>();
			for (int classId : new TreeSet<>(catalog.professions().keySet()))
			{
				for (var learn : PhantomSkillInventory.theoretical(classId))
				{
					if (learn.minimumCharacterLevel() > LAST_LEVEL) { continue; }
					final SkillRef rank = learn.skill();
					final Skill skill = catalog.definition(rank);
					line(writer, "C", classId, rank.skillId(), rank.skillLevel(), learn.minimumCharacterLevel(), learn.autoGet(), learn.learnedByNpc(),
						skill == null ? "MISSING_EXACT_DEFINITION" : "DISCOVERED");
					stats.canonical++;
					if (skill != null) { definition(writer, definitions, classId, skill, null); }
				}
			}
			for (Actor actor : legal)
			{
				ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.auditBook058(actor.classId(), actor.level(), owner ->
				{
					auditActor(writer, catalog, history, definitions, stats, actor, owner);
					return null;
				}));
			}
			line(writer, "S", "canonicalClassUnlocks=" + stats.canonical, "uniqueDefinitions=" + definitions.size(),
				"missingStockDefinitions=" + catalog.missingDefinitions(), "acquiredExactRanks=" + stats.acquired,
				"passiveApplied=" + stats.passive, "priorGapsWithUtilityCandidates=" + stats.gapWithUtility, "categories=" + stats.categories,
				"utilityShapes=" + stats.support, "utilityPairs=" + stats.utilityPairs, "gapUtilityPairs=" + stats.gapUtilityPairs,
				"rechargeSelfRefused=" + stats.rechargeRefused);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf("INVENTORY058 legal=%d/%d previous=%d gaps=%d gapUtilityCandidates=%d acquired=%d canonical=%d passivesApplied=%d rechargeSelfRefused=%d%n",
			PROFESSIONS, PAIRS, history.covered(), history.gaps().size(), stats.gapWithUtility, stats.acquired, stats.canonical, stats.passive, stats.rechargeRefused);
	}

	private static final class Summary
	{
		private int canonical, acquired, passive, gapWithUtility, rechargeRefused;
		private final Map<Category, Integer> categories = new EnumMap<>(Category.class);
		private final Map<Support, Integer> support = new EnumMap<>(Support.class);
		private final Map<Support, Integer> utilityPairs = new EnumMap<>(Support.class);
		private final Map<Support, Integer> gapUtilityPairs = new EnumMap<>(Support.class);
	}

	private static void auditActor(BufferedWriter writer, PhantomCombatContextCatalog catalog, History history, Set<SkillRef> definitions,
		Summary stats, Actor actor, Player owner) throws IOException
	{
		final var clazz = owner.getPlayerClass();
		final var profession = catalog.professions().get(actor.classId());
		final var book = PhantomSkillInventory.capture(actor.classId(), owner.getClassIndex(), catalog.fingerprint(), owner.getAllSkills(),
			id -> EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(id));
		final Set<Skill> passives = owner.getEffectList().getPassives().stream().filter(info -> info.isInUse())
			.map(info -> info.getSkill()).collect(Collectors.toSet());
		final var alternatives = new EnumMap<Support, Integer>(Support.class);
		int applied = 0;
		for (Ability ability : book.abilities())
		{
			final SkillRef rank = ability.skill();
			final Skill skill = owner.getKnownSkill(rank.skillId());
			require(skill != null && skill.getLevel() == rank.skillLevel(), "ACQUIRED_RANK_CHANGED");
			final Support support = definition(writer, definitions, actor.classId(), skill, ability);
			final boolean canonical = SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel()) == skill;
			final String route = canonical ? nativeRoute(owner, skill, support, passives) : "NONCANONICAL_DEFINITION";
			if (route.equals("PASSIVE_APPLIED")) { applied++; }
			if (skill.getId() == 1013 && route.equals("SELF_NATIVE_CONDITION_REFUSED")) { stats.rechargeRefused++; }
			if (support.supported() && (route.equals("SELF_TARGET_CONDITIONS_PASS") || route.equals("HOSTILE_SCENE_REQUIRED")))
			{ alternatives.merge(support, 1, Math::addExact); }
			stats.categories.merge(ability.category(), 1, Math::addExact);
			stats.support.merge(support, 1, Math::addExact);
			line(writer, "A", actor.classId(), actor.level(), rank.skillId(), rank.skillLevel(), profession.originOfKnownRank(actor.level(), rank),
				route, owner.getStat().getMpInitialConsume(skill), owner.getStat().getMpConsume(skill),
				count(history.reserve().skills().getOrDefault(actor, Map.of()).get(rank)), count(history.direct().skills().getOrDefault(actor, Map.of()).get(rank)));
		}
		final boolean gap = history.gaps().contains(actor);
		stats.acquired += book.abilities().size();
		stats.passive += applied;
		if (gap && !alternatives.isEmpty()) { stats.gapWithUtility++; }
		for (Support support : alternatives.keySet())
		{
			stats.utilityPairs.merge(support, 1, Math::addExact);
			if (gap) { stats.gapUtilityPairs.merge(support, 1, Math::addExact); }
		}
		line(writer, "P", actor.classId(), actor.level(), clazz, clazz.getRace(), role(clazz, alternatives), owner.getExpertiseLevel(),
			history.reserveState().get(actor), count(history.reserve().pairs().get(actor)), history.inherited().getOrDefault(actor, 0),
			history.directState().get(actor), count(history.direct().pairs().get(actor)), history.directReasons().getOrDefault(actor, Set.of()),
			gap, book.abilities().size(), applied, alternatives.values().stream().mapToInt(Integer::intValue).sum(), alternatives,
			alternatives.isEmpty() ? "NO_SUPPORTED_STOCK_UTILITY_RANK" : "EXACT_COMBAT_SCENE_REQUIRED");
	}

	private static String nativeRoute(Player player, Skill skill, Support support, Set<Skill> passives)
	{
		if (skill.isPassive()) { return passives.contains(skill) ? "PASSIVE_APPLIED" : "PASSIVE_CONDITION_REQUIRES_CONTEXT"; }
		if (skill.isToggle()) { return "TOGGLE_NOT_A_SOLO_ACTION"; }
		if (skill.getId() == 1013 || support.self())
		{
			if (!skill.checkCondition(player, player, false, false) || !skill.checkCondition(player, player, true, false))
			{ return "SELF_NATIVE_CONDITION_REFUSED"; }
			return skill.getTargetList(player, false, player).equals(List.of(player)) ? "SELF_TARGET_CONDITIONS_PASS" : "SELF_TARGET_HANDLER_REFUSED";
		}
		if (support.supported() || skill.getTargetType() == TargetType.ONE && skill.hasNegativeEffect()) { return "HOSTILE_SCENE_REQUIRED"; }
		return "OUTSIDE_NATIVE_UTILITY_ROUTE";
	}

	private static String role(PlayerClass clazz, Map<Support, Integer> alternatives)
	{
		if (clazz.equalsOrChildOf(PlayerClass.KNIGHT) || clazz == PlayerClass.ELVEN_KNIGHT || clazz == PlayerClass.PALUS_KNIGHT
			|| clazz.equalsOrChildOf(PlayerClass.TEMPLE_KNIGHT) || clazz.equalsOrChildOf(PlayerClass.SHILLIEN_KNIGHT)) { return "TANK"; }
		if (clazz.equalsOrChildOf(PlayerClass.BISHOP) || clazz.equalsOrChildOf(PlayerClass.ORACLE)
			|| clazz.equalsOrChildOf(PlayerClass.SHILLIEN_ORACLE) || clazz == PlayerClass.CLERIC) { return "HEALER"; }
		return alternatives.containsKey(Support.HEAL) || alternatives.containsKey(Support.DRAIN) || alternatives.containsKey(Support.DEFENSE)
			? "HYBRID" : "DD";
	}

	private static Support definition(BufferedWriter writer, Set<SkillRef> definitions, int classId, Skill skill, Ability acquired) throws IOException
	{
		final var comp = PhantomSkillInventory.composition(skill);
		final Support support = PhantomSoloUtility058.inspect(skill);
		if (definitions.add(comp.rank()))
		{
			final Ability ability = acquired != null ? acquired : PhantomSkillInventory.capture(classId, 0, "0".repeat(64), List.of(skill),
				id -> EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(id)).abilities().getFirst();
			final var effects = new ArrayList<String>();
			for (var component : comp.components())
			{
				effects.add(component.scope() + "/" + component.handler() + "/" + component.type() + "/" + component.kind()
					+ "(instant=" + component.instant() + ",ticks=" + component.ticks() + ",tickMultiplier=" + component.tickMultiplier()
					+ ",conditional=" + component.conditional() + ",drain=" + component.drainRatio() + ",focus=" + component.focusChargeParameter()
					+ ",modifiers=" + component.modifiers() + ")");
			}
			line(writer, "D", skill.getId(), skill.getLevel(), skill.getName(), ability.category(), comp.target(), comp.affectScope(),
				skill.isPassive() ? "PASSIVE" : skill.isToggle() ? "TOGGLE" : skill.isActive() ? "ACTIVE" : "OTHER",
				comp.hostile(), skill.isMagic(), skill.isStatic(), comp.area(), skill.getCastRange(), skill.getEffectRange(), skill.getTraitType(),
				skill.getMagicLevel(), comp.activationRate(), comp.abnormal(), comp.abnormalRank(), comp.duration(), skill.getHitTime(),
				skill.getCoolTime(), comp.reuseMillis(), comp.reuseGroup(), skill.getMpInitialConsume(), skill.getMpConsume(), comp.hp(),
				comp.itemId(), comp.items(), comp.charges(), comp.souls(), comp.conditional(), skill.hasItemCastPreconditions(), comp.transformation(),
				ability.enchantRoute().known() ? ability.enchantRoute().value() : "UNKNOWN",
				ability.enchantLevel().known() ? ability.enchantLevel().value() : "UNKNOWN", ability.support(), support, String.join(";", effects));
		}
		return support;
	}

	private static void line(BufferedWriter writer, Object... values) throws IOException
	{
		for (int i = 0; i < values.length; i++)
		{
			if (i > 0) { writer.write('\t'); }
			writer.write(String.valueOf(values[i]).replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));
		}
		writer.write('\n');
	}

	private static void require(boolean condition, String reason) throws IOException
	{
		if (!condition) { throw new IOException("INVENTORY058_" + reason); }
	}

	private CombatTraining058Inventory() { }
}
