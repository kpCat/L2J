package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.EnchantSkillGroupsData;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.data.xml.TransformData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.CommonSkill;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.ActorKind;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionSourceParser;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionSourceParser.SourceData;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionSourceParser.TreeSkillKey;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyLinked066;
import org.w3c.dom.Element;

/** Canonical stock facts and private-actor recipe candidates. No actor is created or granted a skill here. */
final class AcademySkillCurriculum
{
	static final String VERSION = "academy-stock-curriculum/065/2";

	enum Kind { DIRECT, HEAL }
	record Profession(int id, int firstLevel, int lastLevel) { }
	record Candidate(Skill skill, Kind kind, List<WeaponType> weaponFamilies) { }
	List<WeaponType> requiredWeaponFamilies(Skill skill) { return definition(ref(skill)).weaponFamilies(); }
	record Conditional(int clazz, int firstLevel, int lastLevel, Skill skill) { }
	record Linked(int clazz, int firstLevel, int lastLevel, String source, Skill command) { }
	private record Book(List<SkillLearn> tree, List<List<Skill>> ordinary) { }
	private record Definition(Skill skill, List<WeaponType> weaponFamilies, String equipment, String group, String support, String investigation) { }
	private record FormRank(int form, String sex, int minimum, SkillRef rank, String source) { }
	private record FormSource(int form, String firstRank, String lastRank) { }
	private record PetAction(int npc, int id, int rank) { }
	private record ConditionSource(String firstRank, String lastRank, String expression) { }
	private record SkillSources(Map<Integer, List<FormSource>> forms, Map<Integer, List<ConditionSource>> conditions, Map<Integer, AffectLimitSource> affectLimits) { }
	private record AffectLimitSource(String expression, List<String> values, int baseRanks)
	{
		private String parameters(int rank)
		{
			// DocumentSkill resolves the base value of an enchanted rank at the last ordinary rank.
			final int baseRank = rank >= 100 ? baseRanks : rank;
			final String value = expression.startsWith("#")
				? (baseRank <= values.size() ? values.get(baseRank - 1) : "") : expression;
			return value.matches("[0-9]+-[0-9]+") ? value : "UNRESOLVED_STOCK_PARAMETERS";
		}
	}

	private static final Comparator<SkillRef> RANK_ORDER = Comparator.comparingInt(SkillRef::skillId).thenComparingInt(SkillRef::skillLevel);
	private static final Comparator<SkillLearn> LEARN_ORDER = Comparator.comparingInt(SkillLearn::getSkillId).thenComparingInt(SkillLearn::getSkillLevel);
	private static final Comparator<Skill> SKILL_ORDER = Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel);
	// Native recipe capacity is read by Player's craft accessors and has no skill effect handler in stock XML.
	private static final Set<Integer> CRAFT_CAPACITY_SKILLS = Set.of(172, 1320);
	private static final Set<String> ECONOMY_HANDLERS = Set.of("OpenDwarfRecipeBook", "OpenCommonRecipeBook", "Spoil", "Sweeper", "Sow", "Harvest", "Fishing", "FishingStart", "FishingShot", "ExtractItem");

	private final List<Profession> professions;
	private final Map<Integer, Book> books;
	private final Map<SkillRef, Definition> definitions = new HashMap<>();
	private final List<Weapon> representatives;
	private final Path stock;
	private List<Conditional> conditional;
	private final List<Linked> linked = new ArrayList<>();

	private AcademySkillCurriculum(Path stock)
	{
		this.stock = stock;
		final var families = new EnumMap<WeaponType, Weapon>(WeaponType.class);
		ItemData.getInstance().getAllWeapons().stream().filter(Weapon::isAttackWeapon).sorted(Comparator.comparingInt(Weapon::getId))
			.forEach(weapon -> families.putIfAbsent(weapon.getItemType(), weapon));
		representatives = List.copyOf(families.values());
		final var result = new ArrayList<Profession>();
		final var captured = new HashMap<Integer, Book>();
		final int last = ExperienceData.getInstance().getMaxLevel() - 1;
		for (int id : PhantomSkillInventory.classIds())
		{
			final PlayerClass profession = PlayerClass.getPlayerClass(id);
			final int first = PhantomProgressionService.minimumProfessionLevel(profession.level());
			if (first > last) { continue; }
			final var tree = sorted(SkillTreeData.getInstance().getCompleteClassSkillTree(profession));
			if (tree.isEmpty()) { throw new IllegalStateException("CURRICULUM_EMPTY_PROFESSION:" + id); }
			result.add(new Profession(id, first, last));
			final var ordinary = new ArrayList<List<Skill>>();
			for (int level = first; level <= last; level++) { ordinary.add(ordinaryAt(tree, level)); }
			captured.put(id, new Book(tree, List.copyOf(ordinary)));
		}
		if (result.isEmpty()) { throw new IllegalStateException("CURRICULUM_EMPTY"); }
		professions = List.copyOf(result);
		books = Map.copyOf(captured);
	}

	static AcademySkillCurriculum load() throws IOException
	{
		return new AcademySkillCurriculum(ServerConfig.DATAPACK_ROOT.toPath().toRealPath());
	}

	public static void main(String[] args) throws Exception
	{
		if ((args.length != 1 && (args.length != 2 || !args[1].equals("capabilities")))
			|| Runtime.version().feature() != 25 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("DEDICATED_CURRICULUM_EXPORT_REQUIRED"); }
		final Path root = AcademyCampaign.owned(Path.of(args[0]));
		final Path game = AcademyCampaign.plain(Path.of(".").toAbsolutePath().normalize());
		if (game.equals(root) || !game.startsWith(root)) { throw new IOException("CURRICULUM_GAME_OUTSIDE_OWNED_ROOT"); }
		try
		{
			StockCombatTrainingCapture.start(game);
			final var curriculum = load();
			if (args.length == 2) { curriculum.writeCapabilities(root.resolve("stock-capabilities.tsv.gz")); }
			else { curriculum.write(root.resolve("stock-curriculum.tsv.gz"), root.resolve("stock-curriculum-summary.tsv")); }
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("ACADEMY_STOCK_CURRICULUM_EXPORTED");
		}
		finally { ThreadPool.shutdown(); }
	}

	List<Profession> professions() { return professions; }

	List<Linked> linkedObjectives() { conditionalObjectives(); return List.copyOf(linked); }

	List<Conditional> forgottenScrollObjectives()
	{
		return forgottenScrollObjectives(false);
	}

	List<Conditional> forgottenScrollObjectives(boolean includeMultipleGrants)
	{
		final var rows = new ArrayList<Conditional>();
		for (var profession : professions)
		{
			for (var learn : books.get(profession.id()).tree())
			{
				if (!learn.isLearnedByFS()) { continue; }
				final var skill = exact(ref(learn));
				final int first = Math.max(profession.firstLevel(), learn.getGetLevel());
				if (skill != null && first <= profession.lastLevel() && AcademyAcquisition066.hasForgottenScroll(skill, includeMultipleGrants))
				{ rows.add(new Conditional(profession.id(), first, profession.lastLevel(), skill)); }
			}
		}
		return rows.stream().distinct().sorted(Comparator.comparingInt(Conditional::clazz)
			.thenComparingInt(Conditional::firstLevel).thenComparing(Conditional::skill, SKILL_ORDER)).toList();
	}

	/** Stable sparse actor recipes. A rank enters the evidence ledger only after the private native owner admits it. */
	List<Conditional> conditionalObjectives()
	{
		if (conditional != null) { return conditional; }
		final var rows = new ArrayList<Conditional>();
		final var trees = SkillTreeData.getInstance();
		final var bases = new TreeMap<Integer, Conditional>();
		addFormObjectives(rows);
		for (var profession : professions)
		{
			final var clazz = PlayerClass.getPlayerClass(profession.id());
			if (clazz.level() != 3) { continue; }
			final var ordinary = ordinaryBook(profession.id(), profession.lastLevel()).stream().map(AcademySkillCurriculum::ref).collect(Collectors.toSet());
			for (var learn : books.get(profession.id()).tree())
			{
				final var base = EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(learn.getSkillId());
				if (base == null || base.getBaseLevel() != learn.getSkillLevel() || !ordinary.contains(ref(learn))) { continue; }
				final int minimum = Math.max(profession.firstLevel(), learn.getGetLevel());
				final var prior = bases.get(learn.getSkillId());
				if (prior == null || minimum < prior.firstLevel() || minimum == prior.firstLevel() && profession.id() < prior.clazz())
				{ bases.put(learn.getSkillId(), new Conditional(profession.id(), minimum, profession.lastLevel(), exact(ref(learn)))); }
			}
			for (var learn : sorted(trees.getTransferSkillTree(clazz)))
			{
				final var skill = exact(ref(learn));
				final int minimum = Math.max(profession.firstLevel(), learn.getGetLevel());
				if (skill != null && minimum <= profession.lastLevel() && !ordinary.contains(ref(learn)))
				{ rows.add(new Conditional(profession.id(), minimum, profession.lastLevel(), skill)); }
			}
		}
		for (var base : bases.values())
		{
			final var data = EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(base.skill().getId());
			for (int route : new TreeSet<>(data.getAllRoutes()))
			{
				for (int rank = route * 100 + 1; rank < (route + 1) * 100 && data.getEnchantSkillHolder(rank) != null; rank++)
				{
					final var skill = exact(new SkillRef(base.skill().getId(), rank));
					if (skill != null) { rows.add(new Conditional(base.clazz(), base.firstLevel(), base.lastLevel(), skill)); }
					if (data.isMaxEnchant(rank)) { break; }
				}
			}
		}
		final var representative = professions.stream().filter(p -> PlayerClass.getPlayerClass(p.id()) == PlayerClass.FIGHTER).findFirst().orElseThrow();
		addPetObjectives(representative, linked, false);
		final var minimumByGrade = new TreeMap<Integer, Integer>();
		for (int level = representative.firstLevel(); level <= representative.lastLevel(); level++)
		{ minimumByGrade.putIfAbsent(PhantomCombatStockLoadout.expertiseAt(PlayerClass.FIGHTER, level), level); }
		for (var entry : AcademyAcquisition066.equipmentGrants().entrySet())
		{
			final var first = minimumByGrade.ceilingEntry(entry.getValue().getFirst().getCrystalType().getLevel());
			final var skill = exact(entry.getKey());
			if (first != null && skill != null) { rows.add(new Conditional(representative.id(), first.getValue(), representative.lastLevel(), skill)); }
		}
		if (PlayerConfig.ALLOW_TRANSFORM_WITHOUT_QUEST)
		{
			for (var learn : sorted(trees.getTransformSkillTree()))
			{
				final var owner = professions.stream().filter(p -> learn.getRaces().isEmpty() || learn.getRaces().contains(PlayerClass.getPlayerClass(p.id()).getRace()))
					.min(Comparator.comparingInt(Profession::firstLevel).thenComparingInt(Profession::id)).orElse(null);
				final var skill = exact(ref(learn));
				if (owner != null && skill != null && learn.getGetLevel() <= owner.lastLevel())
				{ rows.add(new Conditional(owner.id(), Math.max(owner.firstLevel(), learn.getGetLevel()), owner.lastLevel(), skill)); }
			}
		}
		conditional = rows.stream().distinct().sorted(Comparator.comparingInt(Conditional::clazz)
			.thenComparingInt(Conditional::firstLevel).thenComparing(Conditional::skill, SKILL_ORDER)).toList();
		return conditional;
	}

	private void addFormObjectives(List<Conditional> rows)
	{
		final var male = new java.util.IdentityHashMap<Skill, List<AcademyAcquisition066.BarSkill>>();
		final var female = new java.util.IdentityHashMap<Skill, List<AcademyAcquisition066.BarSkill>>();
		final var summonsActor = new java.util.IdentityHashMap<Skill, Boolean>();
		for (var profession : professions)
		{
			final boolean isFemale = PlayerClass.getPlayerClass(profession.id()).equalsOrChildOf(PlayerClass.FEMALE_SOLDIER);
			final var cache = isFemale ? female : male;
			final var spans = new TreeMap<Skill, List<int[]>>(SKILL_ORDER);
			final var summonLevels = new TreeMap<Skill, List<int[]>>(SKILL_ORDER);
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var entry : ordinaryBook(profession.id(), level))
				{
					if (summonsActor.computeIfAbsent(entry, s -> AcademyLinked066.servitor(s) != null)) { addSpan(summonLevels, entry, level); }
					for (var grant : cache.computeIfAbsent(entry, s -> AcademyAcquisition066.formBar(s, isFemale)))
					{
						if (level < grant.first() || level > grant.last()) { continue; }
						addSpan(spans, grant.skill(), level);
					}
				}
			}
			spans.forEach((skill, intervals) -> intervals.forEach(span -> rows.add(new Conditional(profession.id(), span[0], span[1], skill))));
			summonLevels.forEach((summon, intervals) ->
			{
				final String source = "s" + summon.getId() + ":" + summon.getLevel();
				final var commands = AcademyLinked066.servitorCommands(summon);
				for (var span : intervals)
				{
					linked.add(new Linked(profession.id(), span[0], span[1], source, null));
					for (var command : commands) { linked.add(new Linked(profession.id(), span[0], span[1], source, command)); }
				}
			});
		}
	}

	private static void addSpan(Map<Skill, List<int[]>> spans, Skill skill, int level)
	{
		final var intervals = spans.computeIfAbsent(skill, _ -> new ArrayList<>());
		if (intervals.isEmpty() || intervals.getLast()[1] < level - 1) { intervals.add(new int[] { level, level }); }
		else { intervals.getLast()[1] = level; }
	}

	List<Linked> foodlessPetObjectives()
	{
		final var result = new ArrayList<Linked>();
		for (var profession : professions)
		{
			switch (PlayerClass.getPlayerClass(profession.id()))
			{
				case FIGHTER, WARRIOR, BISHOP, SAGITTARIUS -> addPetObjectives(profession, result, true);
				default -> { }
			}
		}
		return List.copyOf(result);
	}

	private static void addPetObjectives(Profession owner, List<Linked> objectives, boolean foodless)
	{
		for (var data : org.l2jmobius.gameserver.data.xml.PetDataTable.getInstance().definitions())
		{
			if (!(foodless ? AcademyLinked066.withoutFood(data) : AcademyLinked066.available(data))) { continue; }
			final var levels = new TreeMap<Skill, java.util.BitSet>(SKILL_ORDER);
			final String source = "p" + data.getItemId();
			if (PhantomNativePetRolePolicy.combatPet(data.getNpcId()) && data.getMinLevel() <= owner.lastLevel())
			{ objectives.add(new Linked(owner.id(), Math.max(owner.firstLevel(), data.getMinLevel()), owner.lastLevel(), source, null)); }
			for (int level = Math.max(1, data.getMinLevel()); level <= Math.min(owner.lastLevel(), data.getMaxLevel()); level++)
			{
				if (foodless && !AcademyLinked066.controllableAt(data, level)) { continue; }
				for (var skill : AcademyLinked066.petSkills(data, level))
				{
					final int last = !data.isSynchLevel() || level == data.getMaxLevel() ? owner.lastLevel() : level;
					levels.computeIfAbsent(skill, _ -> new java.util.BitSet()).set(level, last + 1);
				}
			}
			levels.forEach((skill, bands) ->
			{
				for (int first = bands.nextSetBit(owner.firstLevel()); first >= 0; first = bands.nextSetBit(bands.nextClearBit(first)))
				{ objectives.add(new Linked(owner.id(), first, bands.nextClearBit(first) - 1, source, skill)); }
			});
		}
	}

	List<Skill> ordinaryBook(int classId, int level)
	{
		final var profession = PlayerClass.getPlayerClass(classId);
		final var book = books.get(classId);
		if (profession == null || book == null) { throw new IllegalArgumentException("CURRICULUM_PROFESSION:" + classId); }
		final int index = level - PhantomProgressionService.minimumProfessionLevel(profession.level());
		if (index < 0 || index >= book.ordinary().size()) { throw new IllegalArgumentException("CURRICULUM_LEVEL:" + classId + "/" + level); }
		return book.ordinary().get(index);
	}

	List<Candidate> candidates(int classId, int level)
	{
		final var candidates = new ArrayList<Candidate>();
		for (Skill skill : ordinaryBook(classId, level))
		{
			final Kind kind = candidateKind(skill);
			if (kind != null) { candidates.add(new Candidate(skill, kind, definition(ref(skill)).weaponFamilies())); }
		}
		return List.copyOf(candidates);
	}

	private static List<Skill> ordinaryAt(List<SkillLearn> tree, int level)
	{
		final var known = new TreeMap<Integer, Skill>();
		for (SkillLearn learn : tree)
		{
			if (learn.getGetLevel() > level || !learn.isAutoGet() && !learn.isLearnedByNpc()
				|| !learn.getRequiredItems().isEmpty() && !learn.isLearnedByFS()
				|| learn.getSkillId() == CommonSkill.DIVINE_INSPIRATION.getId() && !PlayerConfig.AUTO_LEARN_DIVINE_INSPIRATION) { continue; }
			final Skill previous = known.get(learn.getSkillId());
			if (learn.getSkillLevel() != (previous == null ? 1 : previous.getLevel() + 1)) { continue; }
			final Skill skill = exact(ref(learn));
			if (skill != null) { known.put(skill.getId(), skill); }
		}
		return List.copyOf(known.values());
	}

	private static Kind candidateKind(Skill skill)
	{
		if (safeDirectCast(skill) && PhantomTacticalDecision.hasSupportedProjection(skill)) { return Kind.DIRECT; }
		if ("combat.heal".equals(PhantomSupportEffectAuthority.nativeCapability(skill)) && (skill.getTargetType() == TargetType.ONE
			|| skill.getTargetType() == TargetType.PARTY || skill.getTargetType() == TargetType.PARTY_MEMBER
			|| skill.getTargetType() == TargetType.PARTY_OTHER || skill.getTargetType() == TargetType.TARGET_PARTY)) { return Kind.HEAL; }
		return null;
	}

	private static boolean safeDirectCast(Skill skill)
	{
		return skill.getTargetType() == TargetType.ONE && !skill.isAOE() && skill.isDamage() && !skill.isChanneling()
			&& !skill.isSimultaneousCast() && skill.getFlyType() == null && PhantomCombatSkillSafety.supports(skill,
				skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL, false);
	}

	private Definition definition(SkillRef rank)
	{
		return definitions.computeIfAbsent(rank, key -> describe(exact(key)));
	}

	private Definition describe(Skill skill)
	{
		if (skill == null) { return new Definition(null, List.of(), "UNKNOWN", "UNCLASSIFIED", "UNSUPPORTED_MISSING_EXACT_DEFINITION", "Resolve the stock tree/definition mismatch"); }
		final var composition = PhantomSkillInventory.composition(skill);
		final List<WeaponType> families = skill.hasCastPreconditions() && !skill.hasItemCastPreconditions() ? representatives.stream()
			.filter(skill::matchesScalarWeaponConditions).map(Weapon::getItemType).toList() : List.of();
		final String equipment = !skill.hasCastPreconditions() && !skill.hasItemCastPreconditions() ? "NO_EXPLICIT_REQUIREMENT"
			: families.isEmpty() ? "NATIVE_EQUIPMENT_OR_DYNAMIC_CONDITION" : "EXACT_SCALAR_WEAPON_MASK";
		final Kind candidate = candidateKind(skill);
		if (candidate != null || safeDirectCast(skill))
		{
			final String group = candidate == Kind.HEAL ? "HEAL" : skill.isMagic() ? "DIRECT_MAGIC"
				: families.contains(WeaponType.BOW) || families.contains(WeaponType.CROSSBOW) ? "DIRECT_RANGED" : "DIRECT_PHYSICAL";
			if (candidate == null)
			{
				return new Definition(skill, families, equipment, group, "UNSUPPORTED_BY_TACTICAL_PROJECTION",
					"Prove a native opening projection for the listed handler and resource conditions");
			}
			return new Definition(skill, families, equipment, group, "CATALOGUED_NATIVE_PREFLIGHT_REQUIRED", "Native opening; per-effect receipt and independent choice qualification");
		}
		final Set<EffectType> types = composition.components().stream().map(PhantomSkillInventory.Component::type).collect(Collectors.toSet());
		final Set<String> handlers = composition.components().stream().map(PhantomSkillInventory.Component::handler).collect(Collectors.toSet());
		if (CRAFT_CAPACITY_SKILLS.contains(skill.getId()) || types.contains(EffectType.FISHING) || types.contains(EffectType.FISHING_START)
			|| handlers.stream().anyMatch(ECONOMY_HANDLERS::contains))
		{ return new Definition(skill, families, equipment, "ECONOMY", "NON_COMBAT", "Separate native craft, spoil, gathering or fishing route"); }
		if (skill.isPassive()) { return new Definition(skill, families, equipment, "PASSIVE", "NATIVE_STATS_INPUT", "Check acquired passive, equipment and native stat recompute/forecast"); }
		if (skill.isToggle()) { return new Definition(skill, families, equipment, "TOGGLE", "UNSUPPORTED_BY_TOGGLE_SETTLEMENT", "Measure native upkeep and effect duration with a dedicated scene"); }
		if (skill.isTransformation()) { return new Definition(skill, families, equipment, "FORM", "CONDITIONAL_FORM", "Verify native form entry, bar and stat/weapon changes"); }
		final String group;
		if (types.contains(EffectType.SUMMON) || types.contains(EffectType.SUMMON_PET) || types.contains(EffectType.SUMMON_NPC) || handlers.contains("SummonCubic")) { group = "SUMMON"; }
		else if (types.contains(EffectType.RESURRECTION) || types.contains(EffectType.RESURRECTION_SPECIAL)) { group = "RESURRECTION"; }
		else if (types.contains(EffectType.DISPEL) || types.contains(EffectType.DISPEL_BY_SLOT) || types.contains(EffectType.STEAL_ABNORMAL)) { group = "DISPEL"; }
		else if (types.contains(EffectType.HEAL) || types.contains(EffectType.REBALANCE_HP) || types.contains(EffectType.CPHEAL)) { group = "OTHER_HEAL"; }
		else if (types.contains(EffectType.MANAHEAL_BY_LEVEL) || types.contains(EffectType.MANAHEAL_PERCENT)) { group = "RECHARGE"; }
		else if (skill.isDamage()) { group = skill.isAOE() || skill.getAffectRange() > 0 ? "AREA_DAMAGE" : "OTHER_DAMAGE"; }
		else if (types.contains(EffectType.AGGRESSION) || types.contains(EffectType.HATE)) { group = "AGGRO"; }
		else if (!java.util.Collections.disjoint(types, Set.of(EffectType.STUN, EffectType.ROOT, EffectType.PARALYZE, EffectType.SLEEP, EffectType.MUTE, EffectType.FEAR))) { group = "CONTROL"; }
		else if (skill.getFlyType() != null || types.contains(EffectType.TELEPORT) || types.contains(EffectType.TELEPORT_TO_TARGET)) { group = "MOVEMENT"; }
		else if (skill.isDebuff() || types.contains(EffectType.DEBUFF)) { group = "DEBUFF"; }
		else if (types.contains(EffectType.BUFF) || "combat.buff".equals(PhantomSupportEffectAuthority.nativeCapability(skill))) { group = "BUFF"; }
		else { group = composition.components().isEmpty() ? "UNCLASSIFIED" : "OTHER_UTILITY"; }
		return new Definition(skill, families, equipment, group, "UNSUPPORTED_BY_" + group + "_LESSON",
			"Use the listed native handler/target and prove settlement in a dedicated scene");
	}

	private static List<SkillLearn> sorted(Map<Integer, SkillLearn> tree)
	{
		return tree == null ? List.of() : tree.values().stream().sorted(LEARN_ORDER).toList();
	}

	private static SkillRef ref(SkillLearn learn) { return new SkillRef(learn.getSkillId(), learn.getSkillLevel()); }
	private static SkillRef ref(Skill skill) { return new SkillRef(skill.getId(), skill.getLevel()); }
	private static Skill exact(SkillRef rank)
	{
		final Skill skill = SkillData.getInstance().getExactSkill(rank.skillId(), rank.skillLevel());
		return skill != null && skill.getId() == rank.skillId() && skill.getLevel() == rank.skillLevel() ? skill : null;
	}

	void write(Path gzip, Path summary) throws Exception
	{
		if (Files.exists(gzip, LinkOption.NOFOLLOW_LINKS) || Files.exists(summary, LinkOption.NOFOLLOW_LINKS))
		{ throw new java.nio.file.FileAlreadyExistsException("CURRICULUM_OUTPUT_EXISTS"); }
		final Path pendingGzip = Files.createTempFile(gzip.getParent(), "curriculum-", ".gz.part");
		try
		{
			final Path pendingSummary = Files.createTempFile(summary.getParent(), "curriculum-", ".tsv.part");
			try
			{
				writeStaged(pendingGzip, pendingSummary);
				Files.move(pendingGzip, gzip);
				try { Files.move(pendingSummary, summary); }
				catch (IOException failure)
				{
					try { Files.delete(gzip); }
					catch (IOException cleanup) { failure.addSuppressed(cleanup); }
					throw failure;
				}
			}
			finally { Files.deleteIfExists(pendingSummary); }
		}
		finally { Files.deleteIfExists(pendingGzip); }
	}

	private void writeStaged(Path gzip, Path summary) throws Exception
	{
		final var sources = new PhantomProgressionSourceParser(stock, PhantomProgressionPolicy.productionDefaults()).parse();
		final var stockSkills = readSkillSources(stock, sources);
		final var catalogueDigest = digest();
		final var compressedDigest = digest();
		final var ranks = new TreeSet<>(RANK_ORDER);
		final var owners = new TreeMap<SkillRef, Set<Integer>>(RANK_ORDER);
		final Map<String, Long> counts;
		try (var out = Files.newOutputStream(gzip, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
			var zip = new GZIPOutputStream(new DigestOutputStream(out, compressedDigest));
			var writer = new BufferedWriter(new OutputStreamWriter(new DigestOutputStream(zip, catalogueDigest), StandardCharsets.UTF_8)))
		{
			final var table = new Table(writer);
			table.line("SCHEMA", VERSION, "UTF-8 TSV in gzip", "Inclusive level intervals; L joins P by profession or * and by requirement domain",
				"O identifies the ordinary private actor's highest projected rank; L retains every rank and its acquisition requirements",
				"Definition classification is catalogue evidence; native execution requires a current actor, exact book, equipment, target and preflight");
			table.line("FIELDS_P", "class", "profession", "race", "tier", "enumParent", "skillTreeParent", "first", "last", "classRequirement");
			table.line("FIELDS_X", "class", "level", "expertise", "ordinaryBookSize", "directCandidates", "healCandidates");
			table.line("FIELDS_L", "acquisition", "class", "declaringClass", "skill", "rank", "rawMinimum", "minimumDomain", "first", "last",
				"autoGet", "npc", "forgottenScroll", "sp", "requiredItems", "explicitPrerequisiteSkills", "previousRankIfSequential",
				"races", "socialClass", "residences", "subclassIndexLevels", "acquisitionRequirement", "source");
			table.line("FIELDS_O", "class", "skill", "rank", "first", "last");
			table.line("FIELDS_D", "skill", "rank", "name", "mode", "mechanicalGroup", "target", "area", "effectReach", "castReach", "affectLimitParameters",
				"effectScopesAndHandlers", "abnormal", "abnormalLevel", "abnormalDuration", "basePower", "magicLevel", "physical", "magic", "static", "hostile", "pvpOnly",
				"mpInitial", "mp", "mpChannel", "hp", "item", "itemCount", "charges", "souls", "soulshot", "spiritshot", "fishshot", "ammoForWeaponFamilies",
				"castMillis", "coolMillis", "reuseMillis", "reuseGroup", "rear", "castCondition", "itemCastCondition", "conditionSource",
				"weaponFamilies", "equipmentRequirement", "nativeSupport", "settlementResearch", "definitionSource");
			table.line("FIELDS_T", "acquisition", "classOrState", "skill", "rank", "first", "last", "requirement");
			table.line("FIELDS_E", "skill", "rank", "baseRank", "requiredPreviousRank", "route", "eligibleClassesAndFirstLevels", "lastLevel",
				"normalSp", "normalAdena", "firstRankBook", "requirement");
			table.line("FIELDS_F", "form", "formType", "sex", "skill", "rank", "minimumCharacterLevel", "weaponStats", "requirement", "source");
			table.line("FIELDS_F_SOURCE", "skill", "rank", "form", "source");
			table.line("FIELDS_S", "summonKind", "actor", "skill", "rank", "knownProfessionOwners", "lifetimeMs", "expMultiplier", "castItem", "castItemCount",
				"upkeepItem", "upkeepItemCount", "upkeepIntervalMs", "soulshots", "spiritshots", "templateSkills", "nativeCommandSkills", "requirement", "source");
			table.line("FIELDS_PET", "actor", "controlItem", "food", "minimumPetLevel", "maximumPetLevel", "syncLevel", "hungryLimit", "load", "controlSkill", "acquisition", "source");
			table.line("FIELDS_PET_SKILL", "actor", "skill", "rank", "minimumPetLevel", "rankPolicy", "source");
			table.line("FIELDS_ITEM", "id", "family", "slot", "grade", "action", "equipCondition", "grantedSkills", "enchant4Skill", "triggerSkills", "soulshots", "spiritshots", "route");
			table.line("FIELDS_SET", "chest", "setSkills", "shieldSkills", "enchant6Skills", "STR", "DEX", "CON", "INT", "WIT", "MEN", "requirement");
			writeAcquisitions(table, sources, ranks, owners);
			for (SkillRef rank : ranks) { writeDefinition(table, rank, sources, stockSkills); }
			counts = Map.copyOf(table.counts);
		}
		final var totals = new TreeMap<>(counts);
		totals.put("compressedBytes", Files.size(gzip));
		try (var writer = Files.newBufferedWriter(summary, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE))
		{
			final var table = new Table(writer);
			table.line("schema", VERSION);
			table.line("stockCombatFingerprint", PhantomCombatContextCatalog.load(stock).fingerprint());
			table.line("associatedStockFingerprint", associatedStockFingerprint());
			table.line("canonicalSha256", HexFormat.of().formatHex(catalogueDigest.digest()));
			table.line("gzipSha256", HexFormat.of().formatHex(compressedDigest.digest()));
			for (var entry : totals.entrySet()) { table.line(entry.getKey(), entry.getValue()); }
		}
	}

	private void writeAcquisitions(Table table, SourceData sources, Set<SkillRef> ranks, Map<SkillRef, Set<Integer>> owners) throws Exception
	{
		writeClasses(table, sources, ranks, owners);
		writeSpecialTrees(table, sources, ranks);
		writeEnchants(table, ranks, owners);
		writeEquipment(table, ranks);
		writeCompanions(table, sources, ranks, owners);
		writeForms(table, stock, ranks);
	}

	/** Independent 066 format. Historical 065 exports and their membership pins remain readable. */
	void writeCapabilities(Path output) throws Exception
	{
		if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) { throw new java.nio.file.FileAlreadyExistsException(output.toString()); }
		final var pending = Files.createTempFile(output.toAbsolutePath().getParent(), "capabilities-", ".gz.part");
		try
		{
			final var sources = new PhantomProgressionSourceParser(stock, PhantomProgressionPolicy.productionDefaults()).parse();
			try (var zip = new GZIPOutputStream(Files.newOutputStream(pending));
				var writer = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8)))
			{
				final var table = new Table(writer);
				table.line("SCHEMA", AcademyMechanics.VERSION);
				table.line("ACQUISITION_SCHEMA", VERSION);
				final var ranks = new TreeSet<>(RANK_ORDER);
				writeAcquisitions(table, sources, ranks, new TreeMap<>(RANK_ORDER));
				for (var recipe : conditionalObjectives())
				{ table.line("CONDITIONAL_OBJECTIVE", recipe.clazz(), recipe.firstLevel(), recipe.lastLevel(), recipe.skill().getId(), recipe.skill().getLevel()); }
				for (var recipe : linkedObjectives())
				{ table.line("LINKED_OBJECTIVE", recipe.clazz(), recipe.firstLevel(), recipe.lastLevel(), recipe.source(),
					recipe.command() == null ? 0 : recipe.command().getId(), recipe.command() == null ? 0 : recipe.command().getLevel()); }
				AcademyCapabilityCatalogue.write(stock, table, sources, ranks);
			}
			Files.move(pending, output);
		}
		finally { Files.deleteIfExists(pending); }
	}

	private void writeClasses(Table table, SourceData sources, Set<SkillRef> ranks, Map<SkillRef, Set<Integer>> owners) throws IOException
	{
		final var trees = SkillTreeData.getInstance();
		for (Profession profession : professions)
		{
			final int id = profession.id();
			final PlayerClass playerClass = PlayerClass.getPlayerClass(id);
			final String route = playerClass.equalsOrChildOf(PlayerClass.INSPECTOR) ? "KAMAEL_SUBCLASS_AND_NATIVE_TRANSFERS"
				: playerClass.getParent() == null ? "CREATION" : "NATIVE_PROFESSION_TRANSFER";
			table.line("P", id, playerClass, playerClass.getRace(), playerClass.level(), playerClass.getParent() == null ? -1 : playerClass.getParent().getId(),
				sources.skillTreeParents().getOrDefault(id, -1), profession.firstLevel(), profession.lastLevel(), route);
			for (SkillLearn learn : books.get(id).tree())
			{
				final SkillRef rank = ref(learn);
				final int declaring = declaringClass(id, rank, learn, sources, trees);
			final String type = "classSkillTree";
				final String acquire = declaring < 0 ? "COMMON" : declaring == id ? "CLASS" : "INHERITED";
				final String prerequisite = learn.isLearnedByFS() ? "FORGOTTEN_SCROLL_IF_REQUIRED" : !learn.getRequiredItems().isEmpty() ? "REQUIRED_ITEMS"
					: learn.getSkillId() == CommonSkill.DIVINE_INSPIRATION.getId() ? "NATIVE_DIVINE_INSPIRATION_POLICY"
					: learn.isAutoGet() ? "NATIVE_AUTO_GET" : learn.isLearnedByNpc() ? "STOCK_TRAINER_SP_AND_RANK" : "NATIVE_ROUTE_UNRESOLVED";
				writeLearn(table, acquire, id, declaring, learn, "CHARACTER_LEVEL", Math.max(profession.firstLevel(), learn.getGetLevel()),
					profession.lastLevel(), prerequisite, sourceOf(sources, type, declaring, rank), ranks);
				if (learn.getGetLevel() <= profession.lastLevel()) { owners.computeIfAbsent(rank, _ -> new TreeSet<>()).add(id); }
			}
			for (SkillLearn learn : sorted(trees.getTransferSkillTree(playerClass)))
			{
				final PlayerClass declaringClass = playerClass.level() >= 3 ? playerClass.getParent() : playerClass;
				writeLearn(table, "TRANSFER", id, declaringClass.getId(), learn, "TRANSFER_TRAINER", profession.firstLevel(), profession.lastLevel(),
					"CONDITIONAL_NATIVE_TRANSFER_POINTS_AND_TRAINER", sourceOf(sources, "transferSkillTree", declaringClass.getId(), ref(learn)), ranks);
			}
			writeOrdinary(table, profession, playerClass);
		}
	}

	private static int declaringClass(int id, SkillRef rank, SkillLearn learn, SourceData sources, SkillTreeData tree)
	{
		if (tree.getCommonSkillTree().get(SkillData.getSkillHashCode(rank.skillId(), rank.skillLevel())) == learn) { return -1; }
		for (int declared = id; declared >= 0; declared = sources.skillTreeParents().getOrDefault(declared, -1))
		{
			if (sources.treeSkillSources().containsKey(new TreeSkillKey("classSkillTree", declared, rank.skillId(), rank.skillLevel()))) { return declared; }
		}
		throw new IllegalStateException("CURRICULUM_CLASS_SOURCE:" + id + "/" + rank);
	}

	private void writeOrdinary(Table table, Profession profession, PlayerClass playerClass) throws IOException
	{
		final var active = new TreeMap<SkillRef, Integer>(RANK_ORDER);
		final int id = profession.id();
		for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
		{
			final var ordinary = ordinaryBook(id, level);
			final var available = candidates(id, level);
			final long direct = available.stream().filter(value -> value.kind() == Kind.DIRECT).count();
			table.line("X", id, level, PhantomCombatStockLoadout.expertiseAt(playerClass, level), ordinary.size(), direct, available.size() - direct);
			table.count("ORDINARY_MEMBERSHIPS", ordinary.size());
			table.count("DIRECT_CANDIDATE_MEMBERSHIPS", direct);
			table.count("HEAL_CANDIDATE_MEMBERSHIPS", available.size() - direct);
			final var ranks = ordinary.stream().map(AcademySkillCurriculum::ref).collect(Collectors.toSet());
			for (var iterator = active.entrySet().iterator(); iterator.hasNext();)
			{
				final var entry = iterator.next();
				if (!ranks.contains(entry.getKey()))
				{
					table.line("O", id, entry.getKey().skillId(), entry.getKey().skillLevel(), entry.getValue(), level - 1);
					iterator.remove();
				}
			}
			for (SkillRef rank : ranks) { active.putIfAbsent(rank, level); }
		}
		for (var entry : active.entrySet())
		{ table.line("O", id, entry.getKey().skillId(), entry.getKey().skillLevel(), entry.getValue(), profession.lastLevel()); }
	}

	private void writeSpecialTrees(Table table, SourceData sources, Set<SkillRef> ranks) throws IOException
	{
		final var tree = SkillTreeData.getInstance();
		final int maximum = professions.getFirst().lastLevel();
		for (var route : List.of(
			new Special("FISHING", "fishingSkillTree", tree.getFishingSkillTree(), "CHARACTER_LEVEL", "NON_COMBAT_STOCK_FISHING_TRAINER"),
			new Special("COLLECTION", "collectSkillTree", tree.getCollectSkillTree(), "GRACIA_COLLECTION_TRAINER", "NON_COMBAT_STOCK_COLLECTION_TRAINER"),
			new Special("CLAN", "pledgeSkillTree", tree.getPledgeSkillTree(), "CLAN_LEVEL", "CONDITIONAL_CLAN_OWNERSHIP_AND_SOCIAL_RANK"),
			new Special("CLAN_SQUAD", "subPledgeSkillTree", tree.getSubPledgeSkillTree(), "CLAN_LEVEL", "CONDITIONAL_CLAN_SQUAD"),
			new Special("SUBCLASS", "subClassSkillTree", tree.getSubClassSkillTree(), "CHARACTER_LEVEL", "CONDITIONAL_SUBCLASS_CERTIFICATION_AND_SLOT"),
			new Special("TRANSFORM_LEARN", "transformSkillTree", tree.getTransformSkillTree(), "CHARACTER_LEVEL", "CONDITIONAL_TRANSFORMATION_TRAINER_RACE_AND_ITEMS")))
		{
			for (SkillLearn learn : sorted(route.tree()))
			{
				final int first = route.domain().equals("CHARACTER_LEVEL") ? Math.max(1, learn.getGetLevel()) : 1;
				writeLearn(table, route.acquisition(), "*", -1, learn, route.domain(), first, maximum, route.requirement(),
					sourceOf(sources, route.sourceType(), -1, ref(learn)), ranks);
			}
		}
		writeStateTree(table, "NOBLE", "NOBLESSE_QUEST_AND_NATIVE_NOBLE_STATUS", tree.getNobleSkillTree(), maximum, ranks);
		writeStateTree(table, "HERO", "NATIVE_HERO_STATUS_ON_ACTIVE_BASE_CLASS", tree.getHeroSkillTree(), maximum, ranks);
		table.line("SCOPE", "QUEST_SCRIPT_GRANTS", "CONDITIONAL_SCRIPT_OWNER", "Dynamic quest-script rewards beyond native loader routes require per-script verification");
		table.line("SCOPE", "SKILL_ENCHANTING", "CONDITIONAL_SEPARATE_PROGRESSION", "Requires exact maximum base rank, eligible class/level, route and native enchant receipt");
		table.line("SCOPE", "OLYMPIAD", "OUT_OF_COURSE");
	}

	private record Special(String acquisition, String sourceType, Map<Integer, SkillLearn> tree, String domain, String requirement) { }

	private void writeEnchants(Table table, Set<SkillRef> ranks, Map<SkillRef, Set<Integer>> owners) throws IOException
	{
		final int maximum = professions.getFirst().lastLevel();
		final int thirdClassLevel = PhantomProgressionService.minimumProfessionLevel(3);
		final var enchant = EnchantSkillGroupsData.getInstance();
		for (var entry : owners.entrySet())
		{
			final SkillRef base = entry.getKey();
			if (!SkillData.getInstance().isEnchantable(base.skillId())) { continue; }
			final var learn = enchant.getSkillEnchantmentBySkillId(base.skillId());
			if (learn == null || learn.getBaseLevel() != base.skillLevel()) { continue; }
			final var eligible = new TreeMap<Integer, Integer>();
			for (int owner : entry.getValue())
			{
				if (PlayerClass.getPlayerClass(owner).level() < 3) { continue; }
				final int unlock = books.get(owner).tree().stream().filter(l -> ref(l).equals(base)).mapToInt(SkillLearn::getGetLevel).findFirst().orElseThrow();
				eligible.put(owner, Math.max(thirdClassLevel, unlock));
			}
			if (eligible.isEmpty()) { continue; }
			for (int route : new TreeSet<>(learn.getAllRoutes()))
			{
				for (int level = 100 * route + 1; level < 100 * (route + 1); level++)
				{
					final var holder = learn.getEnchantSkillHolder(level);
					if (holder == null) { break; }
					final var rank = new SkillRef(base.skillId(), level);
					ranks.add(rank);
					final int book = PlayerConfig.ES_SP_BOOK_NEEDED && level % 100 == 1 ? EnchantSkillGroupsData.NORMAL_ENCHANT_BOOK : 0;
					table.line("E", base.skillId(), level, base.skillLevel(), learn.getMinSkillLevel(level), route, eligible, maximum,
						holder.getSpCost() * EnchantSkillGroupsData.NORMAL_ENCHANT_COST_MULTIPLIER,
						holder.getAdenaCost() * EnchantSkillGroupsData.NORMAL_ENCHANT_COST_MULTIPLIER, book,
						"CONDITIONAL_NATIVE_ENCHANT_AND_PRIOR_RANK");
					if (learn.isMaxEnchant(level)) { break; }
				}
			}
		}
	}

	private static void writeStateTree(Table table, String route, String prerequisite, Map<Integer, Skill> tree, int maximum, Set<SkillRef> ranks) throws IOException
	{
		for (Skill skill : tree.values().stream().sorted(SKILL_ORDER).toList())
		{
			ranks.add(ref(skill));
			table.line("T", route, "*", skill.getId(), skill.getLevel(), 1, maximum, prerequisite);
		}
	}

	private static String sourceOf(SourceData sources, String type, int declaring, SkillRef rank)
	{
		return sources.treeSkillSources().getOrDefault(new TreeSkillKey(type, declaring, rank.skillId(), rank.skillLevel()), "NATIVE_TREE:" + type);
	}

	private static void writeLearn(Table table, String acquisition, Object profession, int declaring, SkillLearn learn, String domain,
		int first, int last, String requirement, String source, Set<SkillRef> ranks) throws IOException
	{
		final SkillRef rank = ref(learn);
		ranks.add(rank);
		final var items = learn.getRequiredItems().stream().map(item -> item.getId() + ":" + item.getCount()).sorted().toList();
		final var prerequisites = learn.getPreReqSkills().stream().map(skill -> skill.getSkillId() + ":" + skill.getSkillLevel()).sorted().toList();
		final var subclasses = learn.getSubClassConditions().stream().map(subclass -> subclass.getSlot() + ":" + subclass.getLvl()).sorted().toList();
		table.line("L", acquisition, profession, declaring, rank.skillId(), rank.skillLevel(), learn.getGetLevel(), domain, first <= last ? first : "-",
			first <= last ? last : "-", learn.isAutoGet(), learn.isLearnedByNpc(), learn.isLearnedByFS(), learn.getLevelUpSp(), items, prerequisites,
			!acquisition.equals("TRANSFER") && rank.skillLevel() > 1 ? rank.skillLevel() - 1 : 0, new TreeSet<>(learn.getRaces()), learn.getSocialClass(),
			new TreeSet<>(learn.getResidenceIds()), subclasses, requirement, source);
		if (first <= last && profession instanceof Integer) { table.count("ACQUISITION_MEMBERSHIPS", last - first + 1L); }
		table.count("acquisition." + acquisition, 1);
	}

	private static void writeEquipment(Table table, Set<SkillRef> ranks) throws IOException
	{
		final var armorSets = ArmorSetData.getInstance();
		final var sets = new TreeSet<Integer>();
		for (ItemTemplate item : ItemData.getInstance().getAllItems())
		{
			if (item == null) { continue; }
			final Skill enchant = item.getEnchant4Skill();
			if (!item.isEquipable() && !item.hasSkills() && enchant == null && !Set.of("ARROW", "BOLT", "SHOT").contains(item.getItemType().toString())) { continue; }
			final var skills = item.hasSkills() ? Arrays.asList(item.getSkills()) : List.<SkillHolder>of();
			final List<String> granted = linkedSkills(skills, ranks);
			if (enchant != null) { ranks.add(ref(enchant)); }
			final Weapon weapon = item instanceof Weapon value ? value : null;
			table.line("ITEM", item.getId(), item.getItemType(), item.getBodyPart(), item.getCrystalType(), item.getDefaultAction(),
				item.isConditionAttached(), granted, enchant == null ? "-" : rankLabel(ref(enchant)), weapon != null && weapon.hasTriggeredSkills(),
				weapon == null ? 0 : weapon.getSoulShotCount(), weapon == null ? 0 : weapon.getSpiritShotCount(),
				item.isEquipable() ? "NATIVE_EQUIP_EXPERTISE_AND_ITEM_CONDITION" : "NATIVE_ITEM_ACQUISITION_AND_USE");
			final var set = armorSets.getSet(item.getId());
			if (set != null && sets.add(set.getChestId()))
			{
				table.line("SET", set.getChestId(), linkedSkills(set.getSkills(), ranks), linkedSkills(set.getShieldSkillId(), ranks),
					linkedSkills(set.getEnchant6skillId(), ranks), set.getSTR(), set.getDEX(), set.getCON(), set.getINT(), set.getWIT(), set.getMEN(),
					"NATIVE_COMPLETE_SET_SHIELD_OR_ENCHANT_THRESHOLD");
			}
		}
	}

	private static List<String> linkedSkills(List<SkillHolder> skills, Set<SkillRef> ranks)
	{
		final var result = new ArrayList<String>();
		if (skills != null)
		{
			for (var skill : skills)
			{
				if (skill.getSkillId() > 0 && skill.getSkillLevel() > 0)
				{
					final var rank = new SkillRef(skill.getSkillId(), skill.getSkillLevel());
					ranks.add(rank);
					result.add(rankLabel(rank));
				}
			}
		}
		return result.stream().distinct().sorted().toList();
	}

	private void writeCompanions(Table table, SourceData sources, Set<SkillRef> ranks, Map<SkillRef, Set<Integer>> owners) throws Exception
	{
		final var npcs = NpcData.getInstance();
		for (var raw : sources.summons().stream().sorted(Comparator.comparingInt(PhantomProgressionSourceParser.RawSummon::skillId)
			.thenComparingInt(PhantomProgressionSourceParser.RawSummon::skillLevel).thenComparingInt(PhantomProgressionSourceParser.RawSummon::actorIdentity)).toList())
		{
			final var rank = new SkillRef(raw.skillId(), raw.skillLevel());
			ranks.add(rank);
			final Skill skill = exact(rank);
			final var template = raw.actorKind() == ActorKind.CUBIC ? null : npcs.getTemplate(raw.actorIdentity());
			final var classOwners = owners.getOrDefault(rank, Set.of());
			final var templateSkills = new ArrayList<SkillRef>();
			final var commandSkills = new ArrayList<SkillRef>();
			if (template != null)
			{
				template.getSkills().values().stream().sorted(SKILL_ORDER).map(AcademySkillCurriculum::ref).forEach(templateSkills::add);
				PhantomCombatLinkedScenarios.commandSkills(template).stream().sorted(SKILL_ORDER).map(AcademySkillCurriculum::ref).forEach(commandSkills::add);
				ranks.addAll(templateSkills);
				ranks.addAll(commandSkills);
			}
			final boolean siege = template != null && template.getRace() == org.l2jmobius.gameserver.model.actor.enums.creature.Race.SIEGE_WEAPON;
			final int upkeepInterval = raw.upkeepItemId() == 0 ? 0 : raw.upkeepIntervalMillis() > 0 ? raw.upkeepIntervalMillis() : siege ? 60_000 : 240_000;
			final String requirement = raw.actorKind() == ActorKind.CUBIC ? "CONDITIONAL_CUBIC_HANDLER"
				: template == null ? "UNSUPPORTED_MISSING_NPC_TEMPLATE" : classOwners.isEmpty() ? "CONDITIONAL_NONCLASS_SUMMON_SOURCE" : "CONDITIONAL_NATIVE_OWNER_SUMMON";
			table.line("S", siege ? "SIEGE_SUMMON" : raw.actorKind(), raw.actorIdentity(), rank.skillId(), rank.skillLevel(), classOwners,
				raw.lifetimeMillis(), raw.expMultiplier(), skill == null ? -1 : skill.getItemConsumeId(), skill == null ? -1 : skill.getItemConsumeCount(),
				raw.upkeepItemId(), raw.upkeepItemCount(), upkeepInterval, template == null ? 0 : template.getSoulShot(), template == null ? 0 : template.getSpiritShot(),
				templateSkills.stream().map(AcademySkillCurriculum::rankLabel).toList(), commandSkills.stream().map(AcademySkillCurriculum::rankLabel).toList(), requirement, raw.sourcePath());
		}
		for (var raw : sources.pets().stream().sorted(Comparator.comparingInt(PhantomProgressionSourceParser.RawPet::npcId)).toList())
		{
			final var loaded = PetDataTable.getInstance().getPetData(raw.npcId());
			if (loaded == null)
			{
				table.line("PET", raw.npcId(), raw.controlItemId(), new TreeSet<>(raw.foodItemIds()), raw.minimumLevel(), raw.maximumLevel(), raw.synchronizedLevel(),
					raw.hungryLimit(), raw.load(), "-", "UNSUPPORTED_MISSING_NATIVE_PET", raw.sourcePath());
				continue;
			}
			final var control = ItemData.getInstance().getTemplate(loaded.getItemId());
			final var triggers = control == null || !control.hasSkills() ? List.<String>of() : linkedSkills(Arrays.asList(control.getSkills()), ranks);
			table.line("PET", raw.npcId(), loaded.getItemId(), new TreeSet<>(loaded.getFood()), loaded.getMinLevel(), loaded.getMaxLevel(), loaded.isSynchLevel(),
				loaded.getHungryLimit(), loaded.getLoad(), triggers, control == null ? "CONDITIONAL_SCRIPT_OR_MOUNT" : "CONDITIONAL_OWNER_CONTROL_ITEM", raw.sourcePath());
			for (var skill : loaded.getAvailableSkills().stream().sorted(Comparator.comparingInt(org.l2jmobius.gameserver.data.holders.PetData.PetSkillLearn::getSkillId)
				.thenComparingInt(org.l2jmobius.gameserver.data.holders.PetData.PetSkillLearn::getMinLevel).thenComparingInt(org.l2jmobius.gameserver.data.holders.PetData.PetSkillLearn::getSkillLevel)).toList())
			{
				if (skill.getSkillLevel() > 0) { ranks.add(new SkillRef(skill.getSkillId(), skill.getSkillLevel())); }
				table.line("PET_SKILL", raw.npcId(), skill.getSkillId(), skill.getSkillLevel(), skill.getMinLevel(), "NATIVE_PET_DATA_LEVEL", raw.sourcePath());
			}
			final var petSkillIds = loaded.getAvailableSkills().stream().map(value -> value.getSkillId()).collect(Collectors.toCollection(TreeSet::new));
			for (int skillId : petSkillIds)
			{
				int previous = 0;
				for (int level = loaded.getMinLevel(); level <= loaded.getMaxLevel(); level++)
				{
					final int rank = loaded.getAvailableLevel(skillId, level);
					if (rank != previous && rank > 0)
					{
						ranks.add(new SkillRef(skillId, rank));
						table.line("PET_SKILL", raw.npcId(), skillId, rank, level, "RESOLVED_NATIVE_PET_LEVEL", raw.sourcePath());
					}
					previous = rank;
				}
			}
		}
		final Path overrides = stock.resolve("data/PetSkillData.xml");
		final var actions = new TreeSet<>(Comparator.comparingInt(PetAction::npc).thenComparingInt(PetAction::id).thenComparingInt(PetAction::rank));
		for (Element skill : children(xml(overrides)))
		{
			if (skill.getTagName().equals("skill"))
			{ actions.add(new PetAction(attribute(skill, "npcId"), attribute(skill, "skillId"), attribute(skill, "skillLevel"))); }
		}
		for (PetAction action : actions)
		{
			if (action.rank() > 0) { ranks.add(new SkillRef(action.id(), action.rank())); }
			else
			{
				final int maximum = Math.min(SkillData.getInstance().getMaxLevel(action.id()), 7 + (professions.getFirst().lastLevel() - 70) / 5);
				for (int rank = 1; rank <= maximum; rank++) { ranks.add(new SkillRef(action.id(), rank)); }
			}
			table.line("PET_SKILL", action.npc(), action.id(), action.rank(), 1, action.rank() == 0
				? "LEVEL_SCALED_1_TO_69_DECILES_70_PLUS_FIVE_LEVELS_CAPPED_BY_STOCK_MAX_RANK" : "FIXED_ACTIVE_COMMAND", "data/PetSkillData.xml");
		}
	}

	private static void writeForms(Table table, Path stock, Set<SkillRef> ranks) throws Exception
	{
		final Path directory = stock.resolve("data/stats/transformations");
		final var forms = new ArrayList<FormRank>();
		try (var paths = Files.list(directory))
		{
			for (Path file : paths.filter(path -> path.getFileName().toString().endsWith(".xml")).sorted().toList())
			{
				for (Element form : children(xml(file)))
				{
					if (!form.getTagName().equalsIgnoreCase("transform")) { continue; }
					for (Element sex : children(form))
					{
						for (Element book : children(sex))
						{
							if (!Set.of("skills", "additionalSkills").contains(book.getTagName())) { continue; }
							for (Element skill : children(book))
							{
								if (!skill.getTagName().equals("skill")) { continue; }
								final var rank = new SkillRef(attribute(skill, "id"), attribute(skill, "level"));
								ranks.add(rank);
								forms.add(new FormRank(attribute(form, "id"), sex.getTagName(), skill.hasAttribute("minLevel") ? attribute(skill, "minLevel") : 1,
									rank, stock.relativize(file).toString().replace('\\', '/')));
							}
						}
					}
				}
			}
		}
		for (FormRank entry : forms.stream().distinct().sorted(Comparator.comparingInt(FormRank::form).thenComparing(FormRank::sex)
			.thenComparing(FormRank::rank, RANK_ORDER).thenComparingInt(FormRank::minimum).thenComparing(FormRank::source)).toList())
		{
			final var nativeForm = TransformData.getInstance().getTransform(entry.form());
			table.line("F", entry.form(), nativeForm == null ? "MISSING" : nativeForm.getType(), entry.sex(), entry.rank().skillId(), entry.rank().skillLevel(),
				entry.minimum(), nativeForm == null ? "UNKNOWN" : nativeForm.canUseWeaponStats(),
				nativeForm == null ? "UNSUPPORTED_MISSING_FORM" : "CONDITIONAL_NATIVE_FORM_BAR", entry.source());
		}
	}

	private void writeDefinition(Table table, SkillRef rank, SourceData sources, SkillSources extra) throws IOException
	{
		final var definition = definition(rank);
		final Skill skill = definition.skill();
		table.count("support." + definition.support(), 1);
		table.count("mechanic." + definition.group(), 1);
		final String source = sources.skillSources().getOrDefault(rank.skillId(), "NATIVE_SKILL_DATA");
		if (skill == null)
		{
			table.line("MISSING", rank.skillId(), rank.skillLevel(), definition.support(), definition.investigation(), source);
			return;
		}
		final var composition = PhantomSkillInventory.composition(skill);
		final var effects = composition.components().stream().map(effect -> effect.scope() + ":" + effect.handler() + ":" + effect.type()
			+ ":" + effect.ticks() + ":" + effect.tickMultiplier() + ":" + effect.instant() + ":" + effect.conditional() + ":" + effect.modifiers()).toList();
		final var conditions = extra.conditions().getOrDefault(rank.skillId(), List.of()).stream()
			.filter(condition -> includesRank(condition.firstRank(), condition.lastRank(), rank.skillLevel())).map(ConditionSource::expression).toList();
		final var affectLimit = extra.affectLimits().get(rank.skillId());
		// Skill.getAffectLimit() samples RNG. Stock stores the base and the argument to Rnd.get.
		final String affectLimitParameters = affectLimit != null ? affectLimit.parameters(rank.skillLevel())
			: sources.skillSources().containsKey(rank.skillId()) ? "0-0" : "UNRESOLVED_STOCK_PARAMETERS";
		table.line("D", rank.skillId(), rank.skillLevel(), skill.getName(), skill.isPassive() ? "PASSIVE" : skill.isToggle() ? "TOGGLE" : skill.isActive() ? "ACTIVE" : "OTHER",
			definition.group(), composition.target(), composition.area(), skill.getEffectRange(), skill.getCastRange(), affectLimitParameters, effects,
			skill.getAbnormalType(), skill.getAbnormalLevel(), skill.getAbnormalTime(), skill.getPower(), skill.getMagicLevel(), skill.isPhysical(), skill.isMagic(), skill.isStatic(),
			skill.hasNegativeEffect(), skill.isPvPOnly(), skill.getMpInitialConsume(), skill.getMpConsume(), skill.getMpPerChanneling(), skill.getHpConsume(),
			skill.getItemConsumeId(), skill.getItemConsumeCount(), skill.getChargeConsumeCount(), skill.getMaxSoulConsumeCount(), skill.useSoulShot(), skill.useSpiritShot(),
			skill.useFishShot(), definition.weaponFamilies().contains(WeaponType.BOW) ? "ARROW" : definition.weaponFamilies().contains(WeaponType.CROSSBOW) ? "BOLT" : "NATIVE_WEAPON_AND_CAST",
			skill.getHitTime(), skill.getCoolTime(), skill.getReuseDelay(), skill.getReuseHashCode(), PhantomPvpSkillSafety.requiresRear(skill), skill.hasCastPreconditions(),
			skill.hasItemCastPreconditions(), conditions, definition.weaponFamilies(), definition.equipment(), definition.support(), definition.investigation(), source);
		for (FormSource form : extra.forms().getOrDefault(rank.skillId(), List.of()))
		{
			if (includesRank(form.firstRank(), form.lastRank(), rank.skillLevel())) { table.line("F_SOURCE", skill.getId(), skill.getLevel(), form.form(), source); }
		}
	}

	private static SkillSources readSkillSources(Path stock, SourceData sources) throws Exception
	{
		final var forms = new HashMap<Integer, List<FormSource>>();
		final var conditions = new HashMap<Integer, List<ConditionSource>>();
		final var affectLimits = new HashMap<Integer, AffectLimitSource>();
		for (String relative : new TreeSet<>(sources.skillSources().values()))
		{
			for (Element skill : children(xml(stock.resolve(relative))))
			{
				if (!skill.getTagName().equals("skill") || !skill.hasAttribute("id")) { continue; }
				final int id = attribute(skill, "id");
				if (!relative.equals(sources.skillSources().get(id))) { continue; }
				final var sections = children(skill);
				for (Element section : sections)
				{
					if (section.getTagName().equals("affectLimit"))
					{
						final String expression = section.hasAttributes() || !children(section).isEmpty() ? "" : section.getTextContent().trim();
						final List<String> values = expression.startsWith("#") ? sections.stream().filter(element -> element.getTagName().equals("table")
							&& element.getAttribute("name").equals(expression)).reduce((_, last) -> last)
							.map(element -> List.of(element.getTextContent().trim().split("\\s+"))).orElseGet(List::of) : List.of();
						affectLimits.put(id, new AffectLimitSource(expression, values, attribute(skill, "levels")));
					}
					if (section.getTagName().equals("conditions") || section.getTagName().equals("itemConditions"))
					{
						conditions.computeIfAbsent(id, _ -> new ArrayList<>()).add(new ConditionSource(section.getAttribute("fromLevel"),
							section.getAttribute("toLevel"), conditionExpression(section)));
					}
					if (!section.getTagName().contains("effects") && !section.getTagName().contains("Effects")) { continue; }
					for (Element effect : children(section))
					{
						if (!effect.getTagName().equals("effect") || !effect.getAttribute("name").equals("Transformation")) { continue; }
						for (Element value : children(effect))
						{
							if (!value.getTagName().equals("id")) { continue; }
							final String form = value.getTextContent().trim();
							forms.computeIfAbsent(id, _ -> new ArrayList<>()).add(new FormSource(form.matches("[0-9]+") ? Integer.parseInt(form) : -1,
								effect.hasAttribute("fromLevel") ? effect.getAttribute("fromLevel") : section.getAttribute("fromLevel"),
								effect.hasAttribute("toLevel") ? effect.getAttribute("toLevel") : section.getAttribute("toLevel")));
						}
					}
				}
			}
		}
		return new SkillSources(forms, conditions, affectLimits);
	}

	private static boolean includesRank(String first, String last, int rank)
	{
		return (!first.matches("[0-9]+") || rank >= Integer.parseInt(first)) && (!last.matches("[0-9]+") || rank <= Integer.parseInt(last));
	}

	private static String conditionExpression(Element node)
	{
		final var attributes = new TreeMap<String, String>();
		final var raw = node.getAttributes();
		for (int i = 0; i < raw.getLength(); i++) { attributes.put(raw.item(i).getNodeName(), raw.item(i).getNodeValue()); }
		return node.getTagName() + attributes + children(node).stream().map(AcademySkillCurriculum::conditionExpression).toList();
	}

	private String associatedStockFingerprint() throws IOException
	{
		final var digest = digest();
		PhantomCombatContextCatalog.hashFile(stock, stock.resolve("data/PetSkillData.xml"), digest);
		for (String path : List.of("data/stats/items", "data/stats/armorsets", "data/stats/npcs", "data/stats/pets", "data/stats/transformations"))
		{
			try (var files = Files.walk(stock.resolve(path)))
			{
				for (Path file : files.filter(value -> value.getFileName().toString().endsWith(".xml")).sorted().toList())
				{ PhantomCombatContextCatalog.hashFile(stock, file, digest); }
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	static Element xml(Path file) throws Exception
	{
		final var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		try (var input = Files.newInputStream(file)) { return factory.newDocumentBuilder().parse(input).getDocumentElement(); }
	}

	static List<Element> children(Element parent)
	{
		final var elements = new ArrayList<Element>();
		for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling())
		{ if (node instanceof Element element) { elements.add(element); } }
		return elements;
	}

	private static int attribute(Element element, String name) { return Integer.parseInt(element.getAttribute(name)); }
	private static String rankLabel(SkillRef rank) { return rank.skillId() + ":" + rank.skillLevel(); }

	private static MessageDigest digest()
	{
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
	}

	static final class Table
	{
		private final BufferedWriter writer;
		private final Map<String, Long> counts = new TreeMap<>();

		private Table(BufferedWriter writer) { this.writer = writer; }

		private void count(String kind, long amount) { counts.merge(kind, amount, Math::addExact); }

		void line(String kind, Object... values) throws IOException
		{
			count(kind, 1);
			writer.write(kind);
			for (Object value : values)
			{
				writer.write('\t');
				writer.write(String.valueOf(value).replace('\t', ' ').replace('\r', ' ').replace('\n', ' '));
			}
			writer.write('\n');
		}
	}
}
