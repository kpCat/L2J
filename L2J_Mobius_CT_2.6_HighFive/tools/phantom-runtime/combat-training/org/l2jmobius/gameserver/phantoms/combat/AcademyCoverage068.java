package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.ai.AttackableAI;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.config.custom.ChampionSelectionPolicy;
import org.l2jmobius.gameserver.data.AugmentationData;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.EnchantItemData;
import org.l2jmobius.gameserver.data.xml.EnchantItemOptionsData;
import org.l2jmobius.gameserver.data.xml.HennaData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.OptionData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.BeastFarmSpice;
import org.l2jmobius.gameserver.model.actor.DevastatedCastlePhase;
import org.l2jmobius.gameserver.model.actor.ChamberTreasurePhase;
import org.l2jmobius.gameserver.model.actor.PailakaPowderKeg;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.HotSpringsDisease;
import org.l2jmobius.gameserver.model.actor.DragonValleyMorale;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairRecovery;
import org.l2jmobius.gameserver.model.actor.instance.VenomRaidDisplacement;
import org.l2jmobius.gameserver.model.actor.LizardmenFieldSupport;
import org.l2jmobius.gameserver.model.actor.LegendOrcFocus;
import org.l2jmobius.gameserver.model.actor.LizardmenKillSupport;
import org.l2jmobius.gameserver.model.actor.LizardmenMushroom;
import org.l2jmobius.gameserver.model.actor.MaguenPlasma;
import org.l2jmobius.gameserver.model.actor.PailakaCastleSupport;
import org.l2jmobius.gameserver.model.actor.PailakaDragonPhase;
import org.l2jmobius.gameserver.model.actor.TreykanRitual;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionHolder;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope;
import org.l2jmobius.gameserver.model.actor.instance.Cubic;
import org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy;
import org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed;
import org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements;
import org.l2jmobius.gameserver.model.actor.instance.EpidosRaidWave;
import org.l2jmobius.gameserver.model.actor.instance.NaiaSelfDestruct;
import org.l2jmobius.gameserver.model.actor.SeedInfinityWorms;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.effects.AbstractEffect.StatusSelection;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Henna;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.actor.InventoryRecoveryCharm;
import org.l2jmobius.gameserver.model.actor.PrimevalFeeding;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.options.OptionSkillHolder;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.FourSepulcherHazards;
import org.l2jmobius.gameserver.model.zone.type.NaiaSporeChallenge;
import org.l2jmobius.gameserver.model.zone.type.SeedOfAnnihilationEfficacy;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Attribute;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.BeastShots;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.CubicMode;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Gear;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Link;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.NpcCast;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.PetCall;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.PetMeal;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.ReagentCast;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Revival;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Shot;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Status;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Supply;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.SupportGrant;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.TrapCast;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.AcademyLinked066;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Finite exact encounter seeds. Each mandatory crossing is generated on its own, with no full product of axes. */
final class AcademyCoverage068
{
	private static final Set<Integer> UNUSED_STOCK_DEFINITIONS = Set.of(392, 393, 394, 397, 398, 399, 491, 635, 636, 805, 1377, 1378, 1379,
		2581, 2582, 2583, 3855, 3871, 5642, 5649, 5650, 5995, 5996, 5997, 5998, 5999,
		6000, 6001, 6002, 6003, 6004, 6005, 6006, 6007, 6008, 6009, 6010, 6011, 6012,
		6013, 6014, 6015, 6016, 6017, 6018, 6025, 6026, 6027, 6028, 6029, 6030, 6031,
		6032, 7008, 7009, 7010, 7011, 7012, 7013, 7023, 7024, 7025, 7026, 7027, 7033,
		7034, 7035, 7036, 7037, 7038, 7039, 7040);
	private static final Set<Integer> EMPTY_TEST_RANKS = Set.of(7022, 7065, 7066, 7067, 7069, 7070, 7071, 7073, 7074, 7077, 7079, 8252, 8253);
	private static final Set<Integer> EMPTY_LEGACY_STATUS_RANKS = Set.of(2904, 5436, 5484, 5485, 5488, 5489, 5557, 5558, 5560, 8279, 8280);
	private static final Set<Integer> UNISSUED_ABNORMAL_DEFINITIONS = Set.of(
		2618, 2993, 5416, 5454, 5455, 5486, 5661, 5778, 5927, 5928, 5929, 5945, 5989, 6139, 6140, 6208,
		6271, 6272, 6624, 6632, 6634, 6645, 6651, 8336, 8371, 23073, 23074, 23118, 23157, 23158, 23159, 23160, 23163);
	private static final Set<Integer> EMPTY_PRESENTATION_RANKS_WITHOUT_PRODUCER = Set.of(
		2611, 2612, 2613, 2614, 5609, 5610, 5611, 5612, 5946, 5947, 5948, 5949, 5954, 22117);
	private static final Set<Integer> EMPTY_PC_CAFE_ENCHANT_RANKS = Set.of(9004, 9005, 9006, 9008, 9009);
	private static final int RECEIVED_CONDITION_SECONDS = 28;
	private static final Set<Integer> UNISSUED_LEGACY_ITEM_PASSIVES = Set.of(
		22211, 22212, 22225, 22226, 22227, 22228, 22229, 22230, 22231, 22232, 22233,
		22234, 22235, 22236, 22237, 22238, 22239, 22240, 22241, 22242, 22243, 22244,
		22245, 22246, 22251, 22252, 22253, 22255, 22256, 22257, 22258, 22259, 22260,
		22261, 22262, 22263, 22264, 22265, 22266, 22267, 22268, 22270, 22278, 22279,
		22280, 22281, 22282, 22283, 22289, 22302, 22304, 22305, 22306, 22307, 22308,
		22309, 22310, 22311, 22320, 22321, 22327, 22341, 22342, 22343, 22349, 22350,
		22351, 22352, 22369, 22370, 22371, 22372, 22373, 22374, 22375, 22376, 22377,
		22378, 22379, 22383, 22392, 22393, 22394, 22395, 22396, 22397, 22398, 22399);
	private static final Map<Integer, Integer> SEPULCHER_BOSS_LABELS = Map.of(4921, 25339, 4922, 25342, 4923, 25346, 4924, 25349);
	// Exact empty passives with no producer in the stock books, items, NPCs, linked ranks, transformations or scripts.
	private static final Set<Integer> EMPTY_PASSIVES_WITHOUT_PRODUCER = Set.of(
		4022, 4023, 4056, 4311, 4312, 4313, 4381, 5041, 5478, 5626, 5776, 5777,
		5848, 5850, 6088, 6731, 6733, 6734, 6745, 6746, 6848, 6884, 6906, 6909,
		6910, 6911, 6912, 6917, 6918, 6919, 8268, 8269, 8270, 8271, 8272, 8299,
		8368, 8518, 8519, 8520, 8524, 8525, 8526, 9169, 9170, 9171, 9172, 9173,
		9178, 9183, 14156, 14157, 14158, 14164, 14165, 21260, 22181, 22185, 22186, 22322,
		22323, 22324, 22325, 22326, 22328, 22329, 22330, 22331, 22332, 22333, 22334, 22335,
		22336, 22337, 22338, 22339, 22340, 22344, 22345, 22346, 22347, 22348, 22354, 22380,
		22384, 22385, 22387, 22389, 22390, 22391, 22408, 22409, 23304, 23327, 23328, 23329,
		23331, 23332, 23333, 23334, 23335, 23336, 23337, 23338, 23339, 23340,
		3001, 3002, 3003, 3004, 4013, 4014, 4015, 4016, 6061, 6699, 6700, 6701,
		6751, 6767, 6847, 6856, 6864, 6868, 6883, 8266, 8267, 8273, 8274, 8281, 8282,
		8365, 8366, 8367, 8511, 8512, 8513, 8514, 9167, 9168, 9176, 9184, 14167, 14168,
		20000, 20001, 21222, 21223, 21224, 21225, 21226, 21227, 21228, 21229, 21230, 21231,
		21238, 21246, 21247, 21250, 21251, 21261, 21262, 21263, 21264, 21265, 21267,
		22187, 22188, 22189, 22402, 22404, 23301, 23302, 23303, 23330);
	private static final Set<Integer> LEGACY_BIG_HEAD_SLOTS = Set.of(6137, 6464, 8325, 23004, 23007, 23013, 23059, 23165);
	private static final Set<Integer> LEGACY_VITALITY_SLOTS = Set.of(6123, 6196, 9035, 23156, 23161);
	private static final Set<Integer> INSTANCE_ACCESS_RANKS = Set.of(2589, 2590, 2591, 2619, 2620, 2621, 2892, 22019, 22020, 22021);
	static final int EXPORT_LIMIT = 96 * 1024 * 1024;
	static final int RAID_OPENING_DISTANCE = 22;
	private static final int[] DELTAS = { -20, -10, -5, -4, -2, -1, 0, 1, 2, 4, 5, 10, 20 };
	// Fighter, mage, archer, tank, healer, warcryer, dancer, summoner, dagger.
	private static final int[] HIGH_ROSTER = { 88, 94, 92, 90, 97, 116, 107, 96, 93 };
	static final Set<Integer> ACCESSORY_COMBAT_RANKS = Set.of(21104, 21193, 21198, 21201, 21211);
	static final Set<Integer> MASK_COMBAT_RANKS = Set.of(8372, 8373, 8374, 8375, 8376, 8377, 21200);
	static final Set<Integer> ACCESSORY_RECOVERY_RANKS = Set.of(21197, 21221, 23164);
	private static final List<PlayerClass> RAID_ROLES = List.of(PlayerClass.PHOENIX_KNIGHT, PlayerClass.CARDINAL,
		PlayerClass.ARCHMAGE, PlayerClass.SAGITTARIUS, PlayerClass.DOOMCRYER, PlayerClass.DUELIST,
		PlayerClass.SPECTRAL_DANCER, PlayerClass.EVA_SAINT, PlayerClass.ARCANA_LORD);
	private static final List<PlayerClass> SUPPORT_ROLES = List.of(PlayerClass.HIEROPHANT, PlayerClass.SWORD_MUSE,
		PlayerClass.SHILLIEN_SAINT, PlayerClass.SPECTRAL_DANCER, PlayerClass.DOOMCRYER, PlayerClass.CARDINAL,
		PlayerClass.EVA_SAINT, PlayerClass.PHOENIX_KNIGHT);
	// Preserve the fixture seeds of all existing non-raid objectives after retiring the original epic rows.
	private static final int RETIRED_EPIC_SLOTS = 23;
	private static final int TANTA_LIZARDMAN_WARRIOR = 22769;
	private static final int SEL_MAHUM_RECRUIT = 22782;
	private final List<Npc> npcs;
	private final TreeMap<Integer, Npc> npcLevels = new TreeMap<>();
	private final String arena;

	AcademyCoverage068(String arena)
	{
		this.arena = arena;
		npcs = AcademyActors.ordinaryTemplateSlots().stream().map(template -> new Npc(template.getId(), template.getLevel())).toList();
		npcs.stream().filter(npc -> !AcademyActors.epicMonsterForm(npc.id())).forEach(npc -> npcLevels.putIfAbsent(npc.level(), npc));
		npcLevels.replaceAll((level, npc) -> AcademyActors.combatNpcAvailable(npc.id()) ? npc : farmSingle(NpcData.getInstance().getTemplate(npc.id())));
	}

	private static Npc fieldLizardman(int level)
	{
		final var template = NpcData.getInstance().getTemplate(TANTA_LIZARDMAN_WARRIOR);
		if (template == null || !template.isType("Monster") || template.getExp() <= 0 || template.getLevel() != level)
		{ throw new IllegalStateException("ACADEMY_068_STOCK_LIZARDMAN_REPLACEMENT"); }
		return new Npc(template.getId(), level);
	}

	private static List<NpcTemplate> indexedOrdinary()
	{
		// Preserve allocation of the old recipe slots. Admission below removes the deferred encounter's slots.
		return AcademyActors.ordinaryTemplateSlots().stream().filter(template -> !AcademyActors.epicMonsterForm(template.getId())).toList();
	}

	private static boolean permittedEncounter(NpcTemplate template)
	{
		return AcademyActors.combatNpcAvailable(template.getId())
			&& template.getParameters().getMinionList("Privates").stream().allMatch(member -> AcademyActors.combatNpcAvailable(member.getId()));
	}

	private static Set<NpcTemplate> lawfulRepresentatives(StringBuilder out, String axis, List<NpcTemplate> indexed, boolean raid,
		Set<NpcTemplate> retained)
	{
		final var lawful = indexed.stream().filter(AcademyCoverage068::permittedEncounter).toList();
		return Set.copyOf(AcademyEncounterProfiles068.select(out, axis, lawful, raid, retained, !raid));
	}

	private Recipe recipe(int[] left, List<Actor> allies, int[] right, List<Actor> opponents, List<Npc> monsters, long seed)
	{
		return recipe(left, allies, right, opponents, monsters, seed, "ordinary");
	}

	private Recipe recipe(int[] left, List<Actor> allies, int[] right, List<Actor> opponents, List<Npc> monsters, long seed, String encounter)
	{
		return new Recipe(arena, left, right, allies.getFirst().level(), monsters.size(), seed, allies.getFirst().loadout(),
			12, false, seed, new AcademyScenarioSpec(allies, opponents, monsters, encounter, List.of()));
	}

	private Npc near(int level)
	{
		final var below = npcLevels.floorEntry(level);
		final var above = npcLevels.ceilingEntry(level);
		if (above == null || below != null && level - below.getKey() <= above.getKey() - level) { return below.getValue(); }
		return above.getValue();
	}

	private static List<Actor> actors(int count, int offset)
	{
		final var actors = new ArrayList<Actor>(count);
		for (int i = 0; i < count; i++) { actors.add(new Actor(76 + (offset + i) % 10, i % 2 == 0 ? "ordinary" : "budget")); }
		return List.copyOf(actors);
	}

	List<Recipe> shapes(boolean pvp)
	{
		final var recipes = new ArrayList<Recipe>(81);
		for (int left = 1; left <= 9; left++)
		{
			for (int right = 1; right <= 9; right++)
			{
				final var monsters = new ArrayList<Npc>();
				for (int i = 0; !pvp && i < right; i++) { monsters.add(near(67 + (left * 5 + right + i * 7) % 21)); }
				recipes.add(recipe(Arrays.copyOf(HIGH_ROSTER, left), actors(left, 0),
					pvp ? Arrays.copyOf(HIGH_ROSTER, right) : new int[0], pvp ? actors(right, 4) : List.of(),
					monsters, 68000L + (pvp ? 100 : 0) + recipes.size()));
			}
		}
		return List.copyOf(recipes);
	}

	String export(AcademySkillCurriculum curriculum, String stockPin)
	{
		final var out = new StringBuilder("ACADEMY_COVERAGE\t068/1\t").append(stockPin).append('\n')
			.append("SCENE_FIELDS\taxis\tproviders use canonical Job fields; planned only\n")
			.append("GEAR_FIELDS\titem\tgrade\tfamily\tstock_set_chest\tcondition\n")
			.append("GAP_FIELDS\tskill\trank\tordinal\thandler\tstate\tstock_owner\n")
			.append("ENCOUNTER_REPRESENTATIVE_FIELDS\tdomain\ttemplate\tlevel\tcovered_features\n");
		int index = 0, pairs = 0;
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				final int delta = DELTAS[pairs++ % DELTAS.length];
				add(out, "PROFESSION_LEVEL", index, recipe(new int[] { profession.id() }, List.of(new Actor(level, "ordinary")),
					new int[0], List.of(), List.of(near(Math.max(1, level + delta))), 68100L + index));
				index++;
			}
		}
		if (curriculum.professions().size() != 103 || pairs != 4271) { throw new IllegalStateException("ACADEMY_068_STOCK_PROFESSION_DENOMINATOR"); }
		for (boolean pvp : List.of(false, true))
		{
			for (var shape : shapes(pvp)) { add(out, pvp ? "PVP_SHAPE" : "PVE_SHAPE", index++, shape); }
		}
		int retiredNpcSlots = 0;
		final var ordinary = indexedOrdinary();
		// Farm and specialized indices retain the previous sample order. Template slots also cover the current legal feature universe.
		final var ordinarySample = Set.copyOf(AcademyEncounterProfiles068.select(new StringBuilder(), "ordinary", ordinary, false));
		final var lawfulOrdinarySample = lawfulRepresentatives(out, "ordinary", ordinary, false, ordinarySample);
		AcademyActors.unavailableNpcSources().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
			out.append("NPC_SOURCE_UNAVAILABLE\t").append(entry.getKey()).append('\t').append(entry.getValue()).append('\n'));
		for (var npc : npcs)
		{
			if (!AcademyActors.combatNpcAvailable(npc.id()))
			{
				if (AcademyActors.deferredEpicNpc(npc.id()))
				{ out.append("NPC_OUT_OF_SCOPE\t").append(npc.id()).append('\t').append(AcademyActors.epicEncounterScope(npc.id())).append('\n'); }
				retiredNpcSlots++;
				index++;
				continue;
			}
			if (lawfulOrdinarySample.contains(NpcData.getInstance().getTemplate(npc.id())))
			{
				add(out, "ORDINARY_NPC_TEMPLATE", index, recipe(new int[] { 0 }, List.of(new Actor(Math.clamp(npc.level(), 1, 85), "ordinary")),
					new int[0], List.of(), List.of(npc), 68100L + index));
			}
			else { retiredNpcSlots++; }
			index++;
		}
		for (String profile : List.of("blue", "red"))
		{
			final boolean red = profile.equals("red");
			final boolean enabled = red ? ChampionMonstersConfig.CHAMPION_ENABLE : ChampionMonstersConfig.BLUE_CHAMPION_ENABLE;
			final var settings = red ? ChampionMonstersConfig.RED : ChampionMonstersConfig.BLUE;
			final var eligible = settings == null ? List.<Npc>of() : npcs.stream().filter(npc ->
				ChampionSelectionPolicy.eligible(true, false, false, false, false, npc.level(), 1, enabled,
					settings.minimumLevel(), settings.maximumLevel(), settings.instances())).toList();
			final var admitted = eligible.stream().filter(npc -> !AcademyActors.epicMonsterForm(npc.id()))
				.map(npc -> NpcData.getInstance().getTemplate(npc.id())).toList();
			final var retained = Set.copyOf(AcademyEncounterProfiles068.select(new StringBuilder(), profile, admitted, false));
			final var sample = lawfulRepresentatives(out, profile, admitted, false, retained);
			for (var npc : eligible)
			{
				if (AcademyActors.combatNpcAvailable(npc.id()) && sample.contains(NpcData.getInstance().getTemplate(npc.id())))
				{
					add(out, red ? "RED_CHAMPION" : "BLUE_CHAMPION", index,
						recipe(new int[] { 0 }, List.of(new Actor(Math.clamp(npc.level(), 1, 85), "ordinary")),
							new int[0], List.of(), List.of(npc), 68100L + index, profile));
				}
				else { retiredNpcSlots++; }
				index++;
			}
			out.append("CHAMPION_APPLICABILITY\t").append(profile).append('\t')
				.append(admitted.stream().filter(npc -> AcademyActors.combatNpcAvailable(npc.getId())).count()).append('\n');
		}
		final var bosses = NpcData.getInstance().getTemplates(t -> t.isType("RaidBoss") && t.isTargetable() && !t.isUndying() && !t.isFlying())
			.stream().sorted(Comparator.comparingInt(NpcTemplate::getId)).toList();
		final var raidCandidates = bosses.stream().filter(boss -> !bossRoster(boss).isEmpty()).toList();
		final var previousRaidSample = Set.copyOf(AcademyEncounterProfiles068.select(new StringBuilder(), "raid", raidCandidates, true));
		final var raidSample = lawfulRepresentatives(out, "raid", raidCandidates, true, previousRaidSample);
		final var raidCrosses = new HashSet<String>();
		final int firstRaid = index;
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			if (roster.isEmpty())
			{
				out.append("BOSS_REFUSAL\t").append(boss.getId()).append("\tRaidBoss\tROSTER_NOT_PRIVATE_1_TO_9\n");
				continue;
			}
			final int count = AcademyScenarioSpec.MIN_RAID_PARTY + (index - firstRaid) % 4;
			if (!permittedEncounter(boss))
			{
				final var restricted = roster.stream().filter(npc -> !AcademyActors.combatNpcAvailable(npc.id())).findFirst().orElseThrow();
				out.append("BOSS_REFUSAL\t").append(boss.getId()).append("\tRaidBoss\t")
					.append(AcademyActors.unavailableNpcSources().getOrDefault(restricted.id(), AcademyActors.epicEncounterScope(restricted.id()))).append('\n');
			}
			if (raidSample.contains(boss))
			{
				addRaidTactics(out, curriculum, index, roster, count);
				raidCrosses.add(count + ":" + (roster.size() > 1));
			}
			else { retiredNpcSlots++; }
			index++;
		}
		index += RETIRED_EPIC_SLOTS;
		for (int delta : DELTAS)
		{
			add(out, "NPC_LEVEL_DELTA", index, recipe(new int[] { 0 }, List.of(new Actor(50, "ordinary")),
				new int[0], List.of(), List.of(near(50 + delta)), 68100L + index));
			index++;
		}
		final var equipment = Arrays.stream(ItemData.getInstance().getAllItems()).filter(AcademyEquipment066::candidate)
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		final var sets = ArmorSetData.getInstance();
		final var representatives = new java.util.HashSet<String>();
		for (var item : equipment)
		{
			final String unavailableSource = AcademyEquipment066.unavailableStockItemSource(item.getId());
			out.append("GEAR_CANDIDATE\t").append(item.getId()).append('\t').append(item.getCrystalType())
				.append('\t').append(item.getItemType()).append('\t').append(sets.isArmorSet(item.getId()))
				.append('\t').append(unavailableSource.isEmpty() ? "NATIVE_ADMISSION_REQUIRED" : unavailableSource).append('\n');
			if (item instanceof Weapon weapon && representatives.add(weapon.getItemType() + ":" + weapon.getCrystalType()))
			{
				final var supplies = ammunition(weapon);
				final int clazz = switch (weapon.getItemType())
				{
					case RAPIER, CROSSBOW, ANCIENTSWORD -> 123;
					default -> 0;
				};
				for (Shot shot : Shot.values())
				{
					final var gear = new Gear(List.of(new Piece(item.getId(), 0)), supplies, shot, shot == Shot.NONE ? 0 : 12);
					add(out, "WEAPON_GRADE_AUTO_SHOT_CANDIDATE", index, gearScene(clazz, gear, index));
					index++;
				}
			}
			if (item instanceof Armor && sets.isArmorSet(item.getId()))
			{
				final var complete = setPieces(item, equipment);
				if (complete.isEmpty())
				{
					out.append("SET_REFUSAL\t").append(item.getId()).append("\tMISSING_STOCK_PIECE\n");
					continue;
				}
				for (var profile : List.of(List.of(complete.getFirst()), complete))
				{
					add(out, "SET_CANDIDATE", index, gearScene(0, new Gear(profile, List.of(), Shot.NONE, 0), index));
					index++;
				}
				if (complete.stream().allMatch(piece -> AcademyEquipment066.enchantReachable(ItemData.getInstance().getTemplate(piece.id()), 6)))
				{
					final var threshold = complete.stream().map(piece -> new Piece(piece.id(), 6)).toList();
					add(out, "SET_ENCHANT_6_CANDIDATE", index, gearScene(0, new Gear(threshold, List.of(), Shot.NONE, 0), index));
					index++;
				}
			}
		}
		final int encounterSeeds = index;
		index = addRankScenes(out, curriculum, index, false);
		final int rankSeeds = index - encounterSeeds;
		final int firstEquipment = index;
		final var optionTriggers = new LinkedHashMap<String, EquipmentTrigger>();
		final var optionGrants = new LinkedHashMap<String, EquipmentGrant>();
		index = addEquipmentScenes(out, equipment, optionTriggers, optionGrants, index);
		index = addDyeScenes(out, curriculum, index);
		final int firstStatus = index;
		index = addStatusScenes(out, curriculum, index);
		final int statusSeeds = index - firstStatus;
		final int firstChannel = index;
		index = addChannelScenes(out, curriculum, index);
		final int channelSeeds = index - firstChannel;
		final int firstEnd = index;
		index = addRankScenes(out, curriculum, index, true);
		final int firstNewEnd = index;
		index = addSpoilBombScenes(out, curriculum, index);
		final int endSeeds = index - firstEnd;
		final int firstScroll = index;
		for (var rank : curriculum.forgottenScrollObjectives())
		{
			final var skill = rank.skill();
			if (AcademyScenario066.safeCast(skill) && nativeRank(skill, false))
			{
				final String axis = nativeRank(skill, true) ? "END_SCROLL_ACTION" : "SCROLL_ACTION";
				index = addRank(out, axis, index, rank.clazz(), rank.firstLevel(), skill, "", curriculum.requiredWeaponFamilies(skill));
			}
		}
		final int firstStockSupply = index;
		final var shotSources = AcademyEquipment066.shotSources();
		index = addStockSupplyScenes(out, curriculum, equipment, shotSources, index);
		final int firstElixir = index;
		index = addElixirScenes(out, index);
		final int firstProviderStatus = index;
		final var mixedProviders = new LinkedHashMap<String, Recipe>();
		index = addStatusProviderScenes(out, curriculum, index, mixedProviders);
		final int firstStack = index;
		index = addStatusReplacementScenes(out, curriculum, index);
		final int firstItemOverride = index;
		for (var action : AcademyConsumables066.definitions())
		{
			if (!action.elixir() && ItemData.getInstance().isAcademyEtcOverride(action.item()) && nativeRank(action.skill(), false))
			{ index = addRank(out, "ITEM_OVERRIDE_ACTION", index, 0, 85, action.skill(), "+" + action.item(), List.of()); }
		}
		final int firstLinkedStatus = index;
		index = addLinkedStatusScenes(out, curriculum, index, mixedProviders);
		final int firstBeastShots = index;
		final var beastShots = AcademyEquipment066.beastShotSources();
		index = addBeastShotScenes(out, curriculum, beastShots, index);
		final int firstTalismans = index;
		index = addTalismanScenes(out, index);
		final int firstAgathions = index;
		final var agathionVisuals = new HashSet<Skill>();
		index = addAgathionScenes(out, index, agathionVisuals);
		final int firstNpcCasts = index;
		index = addNpcCastScenes(out, bosses, index, NpcCastKind.DIRECT);
		final int firstNpcAuras = index;
		index = addNpcCastScenes(out, bosses, index, NpcCastKind.AURA);
		final int firstItemForms = index;
		final var formPresentation = new HashSet<Skill>();
		index = addItemFormScenes(out, index, formPresentation);
		final int firstNativeProfiles = index;
		index = addNativeSupportProfiles(out, curriculum, index);
		final int firstMixedProfiles = index;
		index = addMixedSupportProfiles(out, curriculum, index, mixedProviders.values());
		final int firstStatusInteractions = index;
		index = addStatusInteractionScenes(out, curriculum, index);
		final int firstReagents = index;
		index = addReagentScenes(out, curriculum, index);
		final int firstTraps = index;
		index = addTrapScenes(out, curriculum, index);
		final int firstCubics = index;
		index = addCubicScenes(out, curriculum, index);
		final int firstNpcSupport = index;
		index = addNpcSupportScenes(out, curriculum, index);
		final int firstPetMeals = index;
		index = addPetMealScenes(out, curriculum, index);
		final int firstPetCalls = index;
		index = addPetCallScenes(out, curriculum, index);
		final int firstRevivals = index;
		index = addRevivalScenes(out, curriculum, index);
		final int firstSlots = index;
		final var slotRoutes = new IdentityHashMap<Skill, Set<String>>();
		index = addBareSlotScenes(out, bosses, index, slotRoutes);
		final int firstNpcProcs = index;
		index = addNpcHitProcScenes(out, bosses, index);
		final int firstNpcReflect = index;
		index = addNpcReflectScenes(out, bosses, index);
		final int firstFarm = index;
		index = addFarmScenes(out, curriculum, ordinary, ordinarySample, index);
		final int firstRaidCross = index;
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			for (boolean guarded : List.of(false, true))
			{
				if (raidCrosses.contains(size + ":" + guarded)) { continue; }
				final var roster = raidCandidates.stream().filter(raidSample::contains).map(AcademyCoverage068::bossRoster)
					.filter(members -> (members.size() > 1) == guarded).findFirst().orElseThrow();
				addRaidTactics(out, curriculum, index++, roster, size);
			}
		}
		final int firstRaidFocus = index;
		index = addRaidFocusScenes(out, curriculum, raidSample, index);
		final int firstAttackAbsorb = index;
		index = addAttackAbsorbScenes(out, curriculum, index);
		final int firstNpcAbsorb = index;
		index = addNpcAbsorbScenes(out, bosses, index);
		final int firstNpcFrontArea = index;
		index = addNpcCastScenes(out, bosses, index, NpcCastKind.FRONT_AREA);
		final int firstFarmRole = index;
		index = addFarmRoleScenes(out, curriculum, ordinary, ordinarySample, index);
		final int firstRaidReflectLevel = index;
		index = addRaidReflectLevelScenes(out, raidCandidates, index);
		final int firstReceivedProc = index;
		index = addReceivedProcScenes(out, curriculum, index);
		final int firstWeaponProc = index;
		index = addWeaponProcScenes(out, curriculum, equipment, shotSources, index);
		final int firstWeaponResource = index;
		index = addWeaponResourceScenes(out, equipment, shotSources, index);
		final int firstOptionTrigger = index;
		index = addOptionTriggerScenes(out, curriculum, equipment, optionTriggers.values(), shotSources, index);
		final int firstOptionGrant = index;
		index = addOptionGrantScenes(out, equipment, optionGrants.values(), shotSources, index);
		final int firstNpcDisease = index;
		index = addNpcDiseaseScenes(out, index);
		final int firstArmorSetCombat = index;
		index = addArmorSetCombatScenes(out, equipment, shotSources, index);
		final int firstItemRank = index;
		index = addDirectItemRanks(out, equipment, shotSources, index, "", Set.of());
		final int firstNpcPassive = index;
		index = addNpcPassiveScenes(out, bosses, index);
		final int firstNpcElement = index;
		final var npcElements = new HashSet<Skill>();
		index = addNpcElementScenes(out, raidCandidates, index, npcElements);
		final int firstRaidReinforcement = index;
		final var raidReinforcements = new HashSet<Skill>();
		index = addRaidReinforcementScenes(out, raidCandidates, index, raidReinforcements);
		final int firstRaidRecovery = index;
		index = addRaidRecoveryScenes(out, raidCandidates, index);
		final int firstMushroom = index;
		index = addMushroomScenes(out, index);
		final boolean hasMushroom = index > firstMushroom;
		final int firstFieldSupport = index;
		index = addFieldSupportScenes(out, index);
		final int firstKillSupport = index;
		index = addKillSupportScenes(out, index);
		final int firstMorale = index;
		index = addMoraleScenes(out, index);
		final int firstRaidPair = index;
		index = addRaidPairScenes(out, bosses, index);
		final int firstMagicResistance = index;
		final var magicResistanceMarkers = new HashSet<Skill>();
		index = addMagicResistanceScenes(out, curriculum, equipment, ordinary, magicResistanceMarkers, index);
		final int firstSocialPull = index;
		index = addSocialPullScenes(out, curriculum, ordinary, index);
		final int firstGroundHerb = index;
		index = addGroundHerbScenes(out, ordinary, index);
		final int firstMaguen = index;
		index = addMaguenScenes(out, ordinary, index);
		final boolean hasMaguen = index > firstMaguen;
		final int firstFoodlessPet = index;
		index = addFoodlessPetScenes(out, curriculum, index);
		final int firstNpcPower = index;
		index = addNpcPhysicalPowerScenes(out, ordinary, raidCandidates, index);
		final int firstRaidStatus = index;
		index = addRestoredRaidStatusScenes(out, raidCandidates, index);
		final int firstRestoredStockItem = index;
		index = addRestoredStockItems(out, raidCandidates.stream().filter(raidSample::contains).toList(), index, "RESTORED_STOCK_ITEM_");
		final int firstInventoryRune = index;
		index = addInventoryRunes(out, equipment, index);
		final int firstRecoveryCharm = index;
		index = addRecoveryCharms(out, raidCandidates.stream().filter(raidSample::contains).toList(), index);
		final int firstPrimevalFeeding = index;
		index = addPrimevalFeeding(out, index);
		final int firstUndyingAura = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_UNDYING_AURA_", List.of(5915, 5916, 5917), false);
		final int firstUndyingDebuff = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_UNDYING_DEBUFF_", List.of(5880, 5881, 5887), true);
		final int firstUndyingPressure = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_UNDYING_PRESSURE_", List.of(5889, 5890, 5891), true);
		final int firstNpcControl = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "RESTORED_NPC_CONTROL_", List.of(5905, 6168), true);
		final int firstPeriodicRaidWave = index;
		index = addPeriodicRaidWaves(out, raidCandidates, index, false);
		final int firstPeriodicRaidComposition = index;
		index = addPeriodicRaidWaves(out, raidCandidates, index, true);
		final int firstSummonThreat = index;
		index = addSummonThreatScenes(out, curriculum, ordinary, index);
		final boolean hasSummonThreat = index > firstSummonThreat;
		final int firstRestoredStrike = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "RESTORED_NPC_STRIKE_", AcademyNpcScenario068.RESTORED_NPC_STRIKES, true);
		final int firstControlChain = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "RESTORED_NPC_CONTROL_CHAIN_",
			List.of(AcademyNpcScenario068.PAILAKA_POISON, AcademyNpcScenario068.AURA_SHOCK, AcademyNpcScenario068.HOLD, AcademyNpcScenario068.HOLD_CANCEL), true);
		final int firstRestoredAgathion = index;
		index = addRestoredAgathionBuffs(out, index);
		final int firstAgathionTaunt = index;
		index = addRestoredAgathionTaunt(out, index, raidCandidates);
		final int firstArmorPiercing = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_ARMOR_PIERCING_", AcademyNpcScenario068.ARMOR_PIERCING_STRIKES, true);
		final int firstAreaChannel = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_AREA_CHANNEL_", AcademyNpcScenario068.AREA_CHANNEL_RANKS, true);
		final int firstAttackStatus = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_ATTACK_STATUS_", AcademyNpcScenario068.ATTACK_STATUS_RANKS, true);
		final int firstSustainAura = index;
		index = addSustainAuraScenes(out, raidCandidates, index);
		final int firstGolemArea = index;
		index = addGolemAreaScenes(out, raidCandidates, index);
		final int firstNpcStatPressure = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_STAT_PRESSURE_", AcademyNpcScenario068.NPC_STAT_PRESSURE_RANKS, true);
		final int firstUndyingArea = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_UNDYING_AREA_", AcademyNpcScenario068.UNDYING_AREA_RANKS, true);
		final int firstCorpseArea = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_CORPSE_AREA_",
			List.of(AcademyNpcScenario068.RITUAL_OF_ENTOMBMENT), true);
		final int firstMist = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_OBLIVION_",
			List.of(AcademyNpcScenario068.MIST_OF_OBLIVION), true);
		final int firstDefenceHeal = index;
		index = addRestoredStockItems(out, raidCandidates.stream().filter(raidSample::contains).toList(), index, "STOCK_DEFENCE_HEAL_");
		final int firstElementScroll = index;
		index = addElementScrollScenes(out, ordinary, raidCandidates, index);
		final int firstSeedConsumable = index;
		index = addSeedConsumables(out, index);
		final int firstNaiaSelfDestruct = index;
		index = addNaiaSelfDestruct(out, index);
		final int firstSeedCure = index;
		index = addSeedCures(out, index);
		final int firstSeedWorm = index;
		index = addSeedWorms(out, index);
		final int firstSeedWormSelection = index;
		index = addSeedWormSelections(out, index);
		final int firstRaidAttackSpeed = index;
		index = addRaidAttackSpeed(out, raidCandidates, index);
		final int firstOutsiderBuff = index;
		index = addOutsiderBuffs(out, raidCandidates, index);
		final int firstCorpseSummon = index;
		index = addCorpseSummons(out, ordinary, index);
		final int firstMonastery = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_MONASTERY_", AcademyNpcScenario068.MONASTERY_RANKS, true);
		final int firstDragonValleyRaid = index;
		index = addDragonValleyRaidCasts(out, raidCandidates, index);
		final int firstEscalatingBleed = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_ESCALATING_BLEED_", AcademyNpcScenario068.BLEED_OPENERS, true);
		appendEscalatingBleedLinks(out);
		final int firstCombatWindows = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_COMBAT_WINDOW_", AcademyNpcScenario068.COMBAT_WINDOW_RANKS, true);
		if (!AcademyActors.combatNpcAvailable(25728))
		{ out.append("NPC_COMBAT_WINDOW_SOURCE\t6738\t1\t25728\tSTOCK_SOURCE_UNAVAILABLE\n"); }
		final int firstNpcAllyHeals = index;
		index = addNpcAllyHeals(out, ordinary, raidCandidates, index);
		final int firstNpcActionSeals = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_ACTION_SEAL_", AcademyNpcScenario068.ACTION_SEAL_RANKS, true);
		final int firstAccessoryCombat = index;
		index = addDirectItemRanks(out, equipment, shotSources, index, "ACCESSORY_COMBAT_", ACCESSORY_COMBAT_RANKS);
		final int firstAccessoryRecovery = index;
		index = addDirectItemRanks(out, equipment, shotSources, index, "ACCESSORY_RECOVERY_", ACCESSORY_RECOVERY_RANKS);
		final int firstNpcReceivedCounter = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_RECEIVED_COUNTER_",
			List.of(AcademyNpcScenario068.PESTILENCE_PASSIVE), true);
		final int firstNpcPutrefaction = index;
		index = addRepresentativeNpcRankScenes(out, raidCandidates, index, "NPC_PUTREFACTION_",
			List.of(AcademyNpcScenario068.PUTREFACTION_PASSIVE), true);
		final int firstBeastTraining = index;
		index = addBeastTraining(out, index);
		final int firstLegendFocus = index;
		index = addLegendFocus(out, index);
		final int firstCastleSupport = index;
		index = addPailakaCastleSupport(out, index);
		final int firstBeastFeeding = index;
		index = addBeastFeeding(out, index);
		final int firstEfficacy = index;
		index = addZoneEfficacy(out, index);
		final int firstMaskCombat = index;
		index = addDirectItemRanks(out, equipment, shotSources, index, "MASK_COMBAT_", MASK_COMBAT_RANKS);
		final int firstFixedZone = index;
		index = addFixedZones(out, index, AcademyFixedZone068.SOURCES, "ZONE_HAZARD");
		final int firstSilenosSpear = index;
		index = addSilenosSpears(out, index);
		final int firstZoneSupport = index;
		index = addFixedZones(out, index, AcademyFixedZone068.SUPPORT, "ZONE_SUPPORT");
		final int firstHeatProtection = index;
		index = addDesertHeat(out, index);
		final int firstSwampZone = index;
		index = addSwampNpcZones(out, index);
		final int firstRaidVictoryZone = index;
		index = addRaidVictoryZone(out, index);
		final int firstNaiaSporeZone = index;
		index = addNaiaSporeZone(out, index);
		final int firstSepulcherHazard = index;
		index = addSepulcherHazards(out, index);
		final int firstBeastGrowth = index;
		index = addBeastGrowth(out, index, false);
		final int firstBeastSpiceReturn = index;
		index = addBeastGrowth(out, index, true);
		final int firstEquippedEscape = index;
		index = addEquippedEscapes(out, equipment, optionGrants.values(), ordinarySample, index);
		final int firstChestUnlock = index;
		index = addUnlocks(out, curriculum, optionGrants.values(), index, false);
		final int firstDoorUnlock = index;
		index = addUnlocks(out, curriculum, optionGrants.values(), index, true);
		final int firstZoneOverlap = index;
		index = addZoneOverlap(out, index);
		final int firstTreykan = index;
		index = addTreykan(out, index);
		final int firstGustav = index;
		index = addGustavWindow(out, index);
		final int firstPaganKeys = index;
		index = addNamedDoorKeys(out, index, AcademyPaganKeys068.GATES, "PAGAN_NAMED_DOOR_KEY");
		final int firstMonasteryKeys = index;
		index = addNamedDoorKeys(out, index, AcademyPaganKeys068.MONASTERY, "MONASTERY_NAMED_DOOR_KEY");
		final int firstPailakaKeys = index;
		index = addNamedDoorKeys(out, index, List.of(AcademyPaganKeys068.PAILAKA), "PAILAKA_NAMED_DOOR_KEY");
		final int firstCrystalKeys = index;
		index = addNamedDoorKeys(out, index, AcademyPaganKeys068.CRYSTAL, "CRYSTAL_NAMED_DOOR_KEY");
		final int firstDisciplesKeys = index;
		index = addNamedDoorKeys(out, index, AcademyPaganKeys068.DISCIPLES, "DISCIPLES_NAMED_DOOR_KEY");
		final int firstEinhasadStrike = index;
		index = addNamedDoorKeys(out, index, AcademyPaganKeys068.DISCIPLES.subList(0, 1), "EINHASAD_STRIKE_AFTER_DOOR");
		final int firstPailakaAnger = index;
		index = addPailakaDragonAnger(out, index);
		final int firstChamberTreasure = index;
		index = addChamberTreasure(out, index, AcademyChamberTreasure068.STAGES, "CHAMBER_TREASURE_PHASE");
		final int firstRaidPairRecovery = index;
		index = addRaidPairRecoveryScenes(out, bosses, index);
		final boolean hasRaidPairRecovery = index > firstRaidPairRecovery;
		final int firstPailakaKeg = index;
		index = addPailakaKegScenes(out, index);
		final int firstChamberSpacing = index;
		index = addChamberTreasure(out, index, AcademyChamberTreasure068.SPACING, "CHAMBER_TREASURE_SPACING");
		final int firstLatanaOpening = index;
		index = addLatanaOpening(out, index);
		final int firstPlainsCrossbow = index;
		index = addPlainsCrossbow(out, index);
		final int firstSepulcherPair = index;
		index = addSepulcherPairs(out, index);
		final int firstReceivedHeal = index;
		index = addReceivedHeal(out, curriculum, index);
		final int firstRaidTransfer = index;
		index = addRaidTransfers(out, curriculum, raidCandidates, index);
		final int firstReceivedCondition = index;
		index = addReceivedConditions(out, curriculum, ordinary, index);
		final int firstFarmTransfer = index;
		index = addFarmTransfers(out, curriculum, index);
		final int firstQuietField = index;
		index = addQuietField(out, index);
		final int firstGracia = index;
		index = addGracia(out, index);
		final int firstMount = index;
		index = addGroundMounts(out, index);
		final int firstGraciaControl = index;
		index = addGraciaControl(out, index);
		final int firstGraciaPvp = index;
		for (var job : AcademyGraciaPvp068.jobs(arena, index))
		{
			add(out, AcademyGraciaPvp068.AXIS, job);
			index++;
		}
		final int firstVenom = index;
		index = addVenomDisplacement(out, index);
		final int firstHealingResponse = index;
		index = addSepulcherHealingResponses(out, index);
		final var definitions = SkillData.getInstance().getLoadedDefinitions().stream()
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
		final var unavailable = missingAuditedProviders(curriculum, definitions, optionGrants.values());
		final var stakato = NpcData.getInstance().getTemplate(25667);
		final var devotee = NpcData.getInstance().getTemplate(22394);
		final Skill teleportDisplay = SkillData.getInstance().getExactSkill(5218, 1);
		if (stakato != null && devotee != null && teleportDisplay != null)
		{
			final var order = stakato.getAISkills(AISkillScope.UNIVERSAL);
			out.append("NPC_DISPLAY_PRIORITY\t5218\t25667\t").append(order.indexOf(stakato.getSkills().get(4161)))
				.append('\t').append(order.indexOf(teleportDisplay)).append('\t').append(stakatoEarlierDisplay(stakato, teleportDisplay))
				.append("\t22394\t").append(devotee.getSkills().get(5218) == teleportDisplay).append('\n');
		}
		final int npcEffectPlaceholders = appendNpcEffectPlaceholders(out, ordinary.stream().filter(AcademyCoverage068::permittedEncounter).toList(),
			raidCandidates.stream().filter(AcademyCoverage068::permittedEncounter).toList());
		final int blockedProcEdges = appendBlockedProcEdges(out, definitions, unavailable);
		final int blockedItemEdges = appendBlockedItemCastEdges(out);
		final var itemActions = itemActionsByRank();
		final var itemAudit = stockItemAudit(out);
		final var unavailableItems = appendUnavailableItemSources(out, curriculum, optionGrants.values());
		if (unavailableItems.containsKey(SkillData.getInstance().getExactSkill(9075, 1)))
		{ out.append("STOCK_CALLBACK_SOURCE_UNAVAILABLE\t9075\t1\t15507\tSEL_MAHUM_STOVE_18933_CASTS_6688_WHEN_ITEM_IS_LEGALLY_AVAILABLE\n"); }
		final var shotHandlers = new IdentityHashMap<Skill, java.util.Set<String>>();
		for (var source : java.util.stream.Stream.concat(shotSources.stream(), beastShots.stream()).toList())
		{
			shotHandlers.computeIfAbsent(source.animation(), _ -> new java.util.TreeSet<>()).add(source.item().getHandlerName());
		}
		final var markers = raidBookMarkers(curriculum, raidCandidates, definitions);
		definitions.forEach(skill -> AcademyMechanics.bindings(skill).stream().filter(binding -> binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER
				|| binding.handler().equals("AbnormalState") && AcademyMechanics.bareAbnormalSlot(skill))
				.forEach(binding -> out.append("GAP\t").append(skill.getId()).append('\t').append(skill.getLevel()).append('\t')
					.append(binding.ordinal()).append('\t').append(binding.handler()).append('\t')
					.append(binding.ordinal() == -1 && binding.handler().equals("Intrinsic") && shotHandlers.containsKey(skill)
						? "STOCK_SHOT_CHARGE\t" + String.join(",", shotHandlers.get(skill))
						: agathionVisuals.contains(skill) && binding.ordinal() == -1 ? "AGATHION_PRESENTATION\tCreature.doCast/ConditionPlayerAgathionId"
						: unavailableItems.containsKey(skill) ? unavailableItems.get(skill)
						: itemAudit.containsKey(skill) ? itemAudit.get(skill)
						: formPresentation.contains(skill) && binding.ordinal() == -1 ? "FORM_BAR_PRESENTATION\tTransformData/Player.sendSkillList"
						: markers.contains(skill) && binding.ordinal() == -1 ? "RAID_BOOK_PRESENTATION\tNpcTemplate/Skill.icon.skillraid"
						: npcElements.contains(skill) && binding.ordinal() == -1 ? "STOCK_NPC_TEMPLATE_ELEMENT\tNpcData/CreatureStat/Formulas.calcAttributeBonus"
						: magicResistanceMarkers.contains(skill) && binding.ordinal() == -1
							? "STOCK_ITEM_TEMPLATE_MAGIC_RESISTANCE\tItemData/Inventory/Formulas.magicSuccessRate"
						: raidReinforcements.contains(skill) && binding.ordinal() == -1 ? "STOCK_RAID_REINFORCEMENT\tBleedingFly/ShadowSummoner/onAttack/addSpawn"
						: hasMushroom && skill.getId() == LizardmenMushroom.PRESENTATION_ID && skill.getLevel() == LizardmenMushroom.RANK
							&& binding.ordinal() == -1 ? "STOCK_FIELD_LURE\tPlainsOfLizardman/onAttack/Shock"
						: hasMaguen && skill.getId() == MaguenPlasma.MACHINE && skill.getLevel() == 1 && binding.ordinal() == -1
							? "STOCK_MAGUEN_COLLECTOR\tUseItem/ItemSkills/Maguen.onSkillSee/MaguenPlasma"
						: hasSummonThreat && skill.getId() == AttackableAI.SEARCHING_MASTER && skill.getLevel() == 1
							&& binding.ordinal() == -1 ? "STOCK_SUMMON_OWNER_THREAT\tAttackableAI/combatTarget"
						: AcademyChestUnlock068.supports(skill) && binding.handler().equals("OpenChest")
							? "STOCK_FIELD_CHEST_UNLOCK\tOpenChest/Chest/Creature.doCast"
						: skill.getId() == AcademyTreykan068.CURSED_BODY && skill.getLevel() == 1 && binding.ordinal() == -1
							? "FORM_BAR_PRESENTATION\tTransformData/Heal/Formulas.calcHpRegen"
						: skill.getId() == DevastatedCastlePhase.WINDOW && skill.getLevel() == 1 && binding.ordinal() == -1
							? "STOCK_LOW_HP_SELF_CAST_WINDOW\tDevastatedCastlePhase/NativeMagicUseObservation/PhantomTacticalDecision"
						: skill.getId() == ChamberTreasurePhase.FIREWORK && skill.getLevel() == 1 && binding.ordinal() == -1
							? "STOCK_TREASURE_PEER_CLOSE\tChamberTreasurePhase/Npc.broadcastEvent/OnNpcSkillFinished"
						: skill.getId() == RaidPairRecovery.ARISING && AcademyRaidPairRecovery068.rank(skill)
							&& binding.ordinal() == -1 && hasRaidPairRecovery
							? "STOCK_RAID_PAIR_RECOVERY\tRaidPairRecovery/Creature.doRevive/PhantomRaidThreatFocus"
						: skill.getId() == PailakaPowderKeg.BOOM && skill.getLevel() == 1 && binding.ordinal() == -1
							? "STOCK_FIELD_POWDER_KEG\tPailakaPowderKeg/World.forEachVisibleObjectInRange/Creature.reduceCurrentHp"
						: skill.getId() == PailakaDragonPhase.RISE && skill.getLevel() == 1 && binding.ordinal() == -1
							? "STOCK_LATANA_FIRST_STUN_WINDOW\tPailakaDragonPhase/Creature.doCast/ACADEMY_TIMED_DEFENSE"
						: disposition(skill, itemActions.getOrDefault(skill, Set.of()), slotRoutes.get(skill), unavailable)).append('\n')));
		out.append("STATUS_STATE\t5760\tSEED_OF_CRITICAL\tEffectList\tConditionPlayerCheckAbnormal\n")
			.append("STATUS_ROUTE\t5760\t1-7\tNATIVE_SILENOS_SPEAR_CRITICAL_CHAIN\t8240:1-3\n")
			.append("STATUS_ROUTE\t5760\t8-9\tNO_TRANSITION_AFTER_TERMINAL_RANK_7\tPailaka:45\n")
			.append("STATUS_STATE\t5397\tMAGICAL_STANCE\tEffectList\tSkillChannelizer\n");
		final String retiredHerb = "\nRETIRED_GROUND_HERB_SLOT\t";
		int retiredHerbs = 0;
		for (int at = out.indexOf(retiredHerb); at >= 0; at = out.indexOf(retiredHerb, at + retiredHerb.length())) { retiredHerbs++; }
		final String retiredImperial = "\nRETIRED_LAST_IMPERIAL_TOMB_SLOT\t";
		int retiredImperialSlots = 0;
		for (int at = out.indexOf(retiredImperial); at >= 0; at = out.indexOf(retiredImperial, at + retiredImperial.length())) { retiredImperialSlots++; }
		final String retiredEpicEncounter = "\nRETIRED_EPIC_ENCOUNTER_SLOT\t";
		int retiredEpicEncounterSlots = 0;
		for (int at = out.indexOf(retiredEpicEncounter); at >= 0; at = out.indexOf(retiredEpicEncounter, at + retiredEpicEncounter.length())) { retiredEpicEncounterSlots++; }
		final String retiredNoSource = "\nRETIRED_UNAVAILABLE_NPC_SLOT\t";
		int retiredNoSourceSlots = 0;
		for (int at = out.indexOf(retiredNoSource); at >= 0; at = out.indexOf(retiredNoSource, at + retiredNoSource.length())) { retiredNoSourceSlots++; }
		final String retiredItem = "\nRETIRED_UNAVAILABLE_STOCK_ITEM_SLOT\t";
		final var retiredItemSlots = new ArrayList<Integer>();
		for (int at = out.indexOf(retiredItem); at >= 0; at = out.indexOf(retiredItem, at + retiredItem.length()))
		{
			final int firstField = at + retiredItem.length();
			retiredItemSlots.add(Integer.parseInt(out, firstField, out.indexOf("\t", firstField), 10));
		}
		out.append("SUMMARY\tprofessions\t").append(curriculum.professions().size()).append("\tpairs\t").append(pairs)
			.append("\tpve_shapes\t81\tpvp_shapes\t81\tordinary_npc_templates\t")
			.append(ordinary.stream().filter(npc -> AcademyActors.combatNpcAvailable(npc.getId())).count())
			.append("\tordinary_npc_representatives\t").append(lawfulOrdinarySample.size())
			.append("\tordinary_raid_candidates\t").append(raidCandidates.stream().filter(AcademyCoverage068::permittedEncounter).count())
			.append("\tencounter_seed_rows\t").append(encounterSeeds - RETIRED_EPIC_SLOTS - retiredNpcSlots)
			.append("\trank_seed_rows\t").append(rankSeeds)
			.append("\tequipment_seed_rows\t").append(activeSeedRows(firstEquipment, firstStatus, retiredItemSlots))
			.append("\tstatus_seed_rows\t").append(statusSeeds)
			.append("\tchannel_seed_rows\t").append(channelSeeds)
			.append("\tend_seed_rows\t").append(endSeeds)
			.append("\tspoil_end_seed_rows\t").append(firstScroll - firstNewEnd)
			.append("\tscroll_seed_rows\t").append(firstStockSupply - firstScroll)
			.append("\tstock_supply_seed_rows\t").append(firstElixir - firstStockSupply)
			.append("\telixir_seed_rows\t").append(firstProviderStatus - firstElixir)
			.append("\tprovider_status_seed_rows\t").append(firstStack - firstProviderStatus)
			.append("\tstatus_replacement_seed_rows\t").append(firstItemOverride - firstStack)
			.append("\titem_override_seed_rows\t").append(firstLinkedStatus - firstItemOverride)
			.append("\tlinked_status_seed_rows\t").append(firstBeastShots - firstLinkedStatus)
			.append("\tbeast_shot_seed_rows\t").append(firstTalismans - firstBeastShots)
			.append("\ttalisman_seed_rows\t").append(firstAgathions - firstTalismans)
			.append("\tagathion_seed_rows\t").append(activeSeedRows(firstAgathions, firstNpcCasts, retiredItemSlots))
			.append("\tnpc_cast_seed_rows\t").append(firstNpcAuras - firstNpcCasts)
			.append("\tnpc_aura_seed_rows\t").append(firstItemForms - firstNpcAuras)
			.append("\titem_form_seed_rows\t").append(firstNativeProfiles - firstItemForms)
			.append("\tnative_support_seed_rows\t").append(firstMixedProfiles - firstNativeProfiles)
			.append("\tmixed_support_seed_rows\t").append(firstStatusInteractions - firstMixedProfiles)
			.append("\tstatus_interaction_seed_rows\t").append(firstReagents - firstStatusInteractions)
			.append("\treagent_seed_rows\t").append(firstTraps - firstReagents)
			.append("\ttrap_seed_rows\t").append(firstCubics - firstTraps)
			.append("\tcubic_seed_rows\t").append(firstNpcSupport - firstCubics)
			.append("\tnpc_support_seed_rows\t").append(firstPetMeals - firstNpcSupport)
			.append("\tpet_meal_seed_rows\t").append(firstPetCalls - firstPetMeals)
			.append("\tpet_call_seed_rows\t").append(firstRevivals - firstPetCalls)
			.append("\trevival_seed_rows\t").append(firstSlots - firstRevivals)
			.append("\tbare_slot_seed_rows\t").append(firstNpcProcs - firstSlots)
			.append("\tnpc_hit_proc_seed_rows\t").append(firstNpcReflect - firstNpcProcs)
			.append("\tnpc_reflect_seed_rows\t").append(firstFarm - firstNpcReflect)
			.append("\tfarm_seed_rows\t").append(firstRaidCross - firstFarm)
			.append("\tblocked_proc_target_edges\t").append(blockedProcEdges)
			.append("\tblocked_item_target_edges\t").append(blockedItemEdges)
			.append("\traid_seed_rows\t").append(raidSample.size() + firstRaidFocus - firstRaidCross)
			.append("\traid_focus_seed_rows\t").append(firstAttackAbsorb - firstRaidFocus)
			.append("\tattack_absorb_seed_rows\t").append(firstNpcAbsorb - firstAttackAbsorb)
			.append("\tnpc_absorb_seed_rows\t").append(firstNpcFrontArea - firstNpcAbsorb)
			.append("\tnpc_front_area_seed_rows\t").append(firstFarmRole - firstNpcFrontArea)
			.append("\tfarm_role_seed_rows\t").append(firstRaidReflectLevel - firstFarmRole)
			.append("\traid_reflect_level_seed_rows\t").append(firstReceivedProc - firstRaidReflectLevel)
			.append("\tdamage_received_proc_seed_rows\t").append(firstWeaponProc - firstReceivedProc)
			.append("\tweapon_proc_seed_rows\t").append(firstWeaponResource - firstWeaponProc)
			.append("\tweapon_resource_seed_rows\t").append(firstOptionTrigger - firstWeaponResource)
			.append("\toption_trigger_seed_rows\t").append(firstOptionGrant - firstOptionTrigger)
			.append("\tequipment_grant_seed_rows\t").append(firstNpcDisease - firstOptionGrant)
			.append("\tnpc_disease_seed_rows\t").append(firstArmorSetCombat - firstNpcDisease)
			.append("\tarmor_set_battle_seed_rows\t").append(firstItemRank - firstArmorSetCombat)
			.append("\tdirect_item_rank_seed_rows\t").append(activeSeedRows(firstItemRank, firstNpcPassive, retiredItemSlots))
			.append("\tnpc_passive_seed_rows\t").append(firstNpcElement - firstNpcPassive)
			.append("\tnpc_element_seed_rows\t").append(firstRaidReinforcement - firstNpcElement)
			.append("\tnpc_element_ranks\t").append(npcElements.size())
			.append("\traid_reinforcement_seed_rows\t").append(firstRaidRecovery - firstRaidReinforcement)
			.append("\traid_reinforcement_markers\t").append(raidReinforcements.size())
			.append("\traid_recovery_seed_rows\t").append(firstMushroom - firstRaidRecovery)
			.append("\tfield_mushroom_seed_rows\t").append(firstFieldSupport - firstMushroom)
			.append("\tfield_support_seed_rows\t").append(firstKillSupport - firstFieldSupport)
			.append("\tfield_kill_support_seed_rows\t").append(firstMorale - firstKillSupport)
			.append("\tfield_morale_seed_rows\t").append(firstRaidPair - firstMorale)
			.append("\traid_pair_seed_rows\t").append(firstMagicResistance - firstRaidPair)
			.append("\tmagic_resistance_seed_rows\t").append(firstSocialPull - firstMagicResistance)
			.append("\tfield_social_pull_seed_rows\t").append(firstGroundHerb - firstSocialPull)
			.append("\tground_herb_seed_rows\t").append(firstMaguen - firstGroundHerb)
			.append("\tmaguen_seed_rows\t").append(firstFoodlessPet - firstMaguen)
			.append("\tfoodless_pet_seed_rows\t").append(firstNpcPower - firstFoodlessPet)
			.append("\tnpc_physical_power_seed_rows\t").append(firstRaidStatus - firstNpcPower)
			.append("\trestored_raid_status_seed_rows\t").append(firstRestoredStockItem - firstRaidStatus)
			.append("\trestored_stock_item_seed_rows\t").append(firstInventoryRune - firstRestoredStockItem)
			.append("\tinventory_combat_rune_seed_rows\t").append(firstRecoveryCharm - firstInventoryRune)
			.append("\tinventory_recovery_charm_seed_rows\t").append(firstPrimevalFeeding - firstRecoveryCharm)
			.append("\tprimeval_feeding_seed_rows\t").append(firstUndyingAura - firstPrimevalFeeding)
			.append("\tnpc_undying_aura_seed_rows\t").append(firstUndyingDebuff - firstUndyingAura)
			.append("\tnpc_undying_debuff_seed_rows\t").append(firstUndyingPressure - firstUndyingDebuff)
			.append("\tnpc_undying_pressure_seed_rows\t").append(firstNpcControl - firstUndyingPressure)
			.append("\trestored_npc_control_seed_rows\t").append(firstPeriodicRaidWave - firstNpcControl)
			.append("\traid_periodic_wave_seed_rows\t").append(firstPeriodicRaidComposition - firstPeriodicRaidWave)
			.append("\traid_periodic_composition_seed_rows\t").append(firstSummonThreat - firstPeriodicRaidComposition)
			.append("\tsummon_threat_seed_rows\t").append(firstRestoredStrike - firstSummonThreat)
			.append("\trestored_npc_strike_seed_rows\t").append(firstControlChain - firstRestoredStrike)
			.append("\trestored_npc_control_chain_seed_rows\t").append(firstRestoredAgathion - firstControlChain)
			.append("\trestored_agathion_buff_seed_rows\t").append(firstAgathionTaunt - firstRestoredAgathion)
			.append("\trestored_agathion_taunt_seed_rows\t").append(firstArmorPiercing - firstAgathionTaunt)
			.append("\tnpc_armor_piercing_seed_rows\t").append(firstAreaChannel - firstArmorPiercing)
			.append("\tnpc_area_channel_seed_rows\t").append(firstAttackStatus - firstAreaChannel)
			.append("\tnpc_attack_status_seed_rows\t").append(firstSustainAura - firstAttackStatus)
			.append("\tnpc_sustain_aura_seed_rows\t").append(firstGolemArea - firstSustainAura)
			.append("\tnpc_golem_area_seed_rows\t").append(firstNpcStatPressure - firstGolemArea)
			.append("\tnpc_stat_pressure_seed_rows\t").append(firstUndyingArea - firstNpcStatPressure)
			.append("\tnpc_undying_area_seed_rows\t").append(firstCorpseArea - firstUndyingArea)
			.append("\tnpc_corpse_area_seed_rows\t").append(firstMist - firstCorpseArea)
			.append("\tnpc_oblivion_seed_rows\t").append(firstDefenceHeal - firstMist)
			.append("\tstock_defence_heal_seed_rows\t").append(firstElementScroll - firstDefenceHeal)
			.append("\tstock_element_scroll_seed_rows\t").append(firstSeedConsumable - firstElementScroll)
			.append("\tseed_consumable_seed_rows\t").append(firstNaiaSelfDestruct - firstSeedConsumable)
			.append("\tnaia_self_destruct_seed_rows\t").append(firstSeedCure - firstNaiaSelfDestruct)
			.append("\tseed_cure_seed_rows\t").append(firstSeedWorm - firstSeedCure)
			.append("\tseed_worm_seed_rows\t").append(firstSeedWormSelection - firstSeedWorm)
			.append("\tseed_worm_selection_seed_rows\t").append(firstRaidAttackSpeed - firstSeedWormSelection)
			.append("\traid_attack_speed_seed_rows\t").append(firstOutsiderBuff - firstRaidAttackSpeed)
			.append("\tagathion_outsider_seed_rows\t").append(activeSeedRows(firstOutsiderBuff, firstCorpseSummon, retiredItemSlots))
			.append("\tnpc_corpse_summon_seed_rows\t").append(firstMonastery - firstCorpseSummon)
			.append("\tnpc_monastery_seed_rows\t").append(firstDragonValleyRaid - firstMonastery)
			.append("\tdragon_valley_raid_cast_seed_rows\t").append(firstEscalatingBleed - firstDragonValleyRaid)
			.append("\tnpc_escalating_bleed_seed_rows\t").append(firstCombatWindows - firstEscalatingBleed)
			.append("\tnpc_combat_window_seed_rows\t").append(firstNpcAllyHeals - firstCombatWindows)
			.append("\tnpc_ally_heal_seed_rows\t").append(firstNpcActionSeals - firstNpcAllyHeals)
			.append("\tnpc_action_seal_seed_rows\t").append(firstAccessoryCombat - firstNpcActionSeals)
			.append("\taccessory_combat_seed_rows\t").append(firstAccessoryRecovery - firstAccessoryCombat)
			.append("\taccessory_recovery_seed_rows\t").append(firstNpcReceivedCounter - firstAccessoryRecovery)
			.append("\tnpc_received_counter_seed_rows\t").append(firstNpcPutrefaction - firstNpcReceivedCounter)
			.append("\tnpc_putrefaction_seed_rows\t").append(firstBeastTraining - firstNpcPutrefaction)
			.append("\tbeast_training_seed_rows\t").append(firstLegendFocus - firstBeastTraining)
			.append("\tlegend_focus_seed_rows\t").append(firstCastleSupport - firstLegendFocus)
			.append("\tpailaka_castle_support_seed_rows\t").append(firstBeastFeeding - firstCastleSupport)
			.append("\tbeast_feeding_seed_rows\t").append(firstEfficacy - firstBeastFeeding)
			.append("\tzone_efficacy_seed_rows\t").append(firstMaskCombat - firstEfficacy)
			.append("\tmask_combat_seed_rows\t").append(firstFixedZone - firstMaskCombat)
			.append("\tfixed_zone_seed_rows\t").append(firstSilenosSpear - firstFixedZone)
			.append("\tsilenos_spear_seed_rows\t").append(firstZoneSupport - firstSilenosSpear)
			.append("\tfixed_zone_support_seed_rows\t").append(firstHeatProtection - firstZoneSupport)
			.append("\tdesert_heat_seed_rows\t").append(firstSwampZone - firstHeatProtection)
			.append("\tswamp_npc_zone_seed_rows\t").append(firstRaidVictoryZone - firstSwampZone)
			.append("\traid_victory_zone_seed_rows\t").append(firstNaiaSporeZone - firstRaidVictoryZone)
			.append("\tnaia_spore_zone_seed_rows\t").append(firstSepulcherHazard - firstNaiaSporeZone)
			.append("\tsepulcher_hazard_seed_rows\t").append(firstBeastGrowth - firstSepulcherHazard)
			.append("\tbeast_growth_seed_rows\t").append(firstBeastSpiceReturn - firstBeastGrowth)
			.append("\tbeast_spice_return_seed_rows\t").append(firstEquippedEscape - firstBeastSpiceReturn)
			.append("\tequipped_escape_seed_rows\t").append(firstChestUnlock - firstEquippedEscape)
			.append("\tchest_unlock_seed_rows\t").append(firstDoorUnlock - firstChestUnlock)
			.append("\tdoor_unlock_seed_rows\t").append(firstZoneOverlap - firstDoorUnlock)
			.append("\tzone_overlap_seed_rows\t").append(firstTreykan - firstZoneOverlap)
			.append("\ttreykan_seed_rows\t").append(firstGustav - firstTreykan)
			.append("\tgustav_window_seed_rows\t").append(firstPaganKeys - firstGustav)
			.append("\tpagan_key_seed_rows\t").append(firstMonasteryKeys - firstPaganKeys)
			.append("\tmonastery_key_seed_rows\t").append(firstPailakaKeys - firstMonasteryKeys)
			.append("\tpailaka_key_seed_rows\t").append(firstCrystalKeys - firstPailakaKeys)
			.append("\tcrystal_key_seed_rows\t").append(firstDisciplesKeys - firstCrystalKeys)
			.append("\tdisciples_key_seed_rows\t").append(firstEinhasadStrike - firstDisciplesKeys)
			.append("\teinhasad_strike_seed_rows\t").append(firstPailakaAnger - firstEinhasadStrike)
			.append("\tpailaka_dragon_anger_seed_rows\t").append(firstChamberTreasure - firstPailakaAnger)
			.append("\tchamber_treasure_seed_rows\t").append(firstRaidPairRecovery - firstChamberTreasure)
			.append("\traid_pair_recovery_seed_rows\t").append(firstPailakaKeg - firstRaidPairRecovery)
			.append("\tpailaka_powder_keg_seed_rows\t").append(firstChamberSpacing - firstPailakaKeg)
			.append("\tchamber_treasure_spacing_seed_rows\t").append(firstLatanaOpening - firstChamberSpacing)
			.append("\tlatana_opening_seed_rows\t").append(firstPlainsCrossbow - firstLatanaOpening)
			.append("\tplains_crossbow_seed_rows\t").append(firstSepulcherPair - firstPlainsCrossbow)
			.append("\tsepulcher_paired_hazard_seed_rows\t").append(firstReceivedHeal - firstSepulcherPair)
			.append("\treceived_heal_seed_rows\t").append(firstRaidTransfer - firstReceivedHeal)
			.append("\traid_transfer_seed_rows\t").append(firstReceivedCondition - firstRaidTransfer)
			.append("\treceived_condition_seed_rows\t").append(firstFarmTransfer - firstReceivedCondition)
			.append("\tfarm_transfer_seed_rows\t").append(firstQuietField - firstFarmTransfer)
			.append("\tquiet_field_seed_rows\t").append(firstGracia - firstQuietField)
			.append("\tgracia_flight_seed_rows\t").append(firstMount - firstGracia)
			.append("\tgracia_control_seed_rows\t").append(firstGraciaPvp - firstGraciaControl)
			.append("\tgracia_pvp_seed_rows\t").append(firstVenom - firstGraciaPvp)
			.append("\tvenom_displacement_seed_rows\t").append(firstHealingResponse - firstVenom)
			.append("\tsepulcher_healing_response_seed_rows\t").append(index - firstHealingResponse)
			.append("\tground_mount_seed_rows\t").append(firstGraciaControl - firstMount)
			.append("\tnpc_threat_only_placeholders\t").append(npcEffectPlaceholders)
			.append("\tretired_ground_herb_slots\t").append(retiredHerbs)
			.append("\tretired_last_imperial_tomb_slots\t").append(retiredImperialSlots)
			.append("\tretired_unavailable_npc_slots\t").append(retiredNoSourceSlots)
			.append("\tretired_unavailable_stock_item_slots\t").append(retiredItemSlots.size())
			.append("\traid_book_markers\t").append(markers.size())
			.append("\texact_seed_rows\t").append(index - RETIRED_EPIC_SLOTS - retiredNpcSlots - retiredHerbs - retiredImperialSlots
				- retiredEpicEncounterSlots - retiredNoSourceSlots - retiredItemSlots.size()).append('\n');
		return out.toString();
	}

	private static long activeSeedRows(int first, int end, List<Integer> retired)
	{
		return end - first - retired.stream().filter(slot -> slot >= first && slot < end).count();
	}

	private static String supportSource(Status step)
	{
		if (step.acquire()) { return "ACQUIRED"; }
		if (step.itemId() > 0) { return "ITEM"; }
		return step.sourceLink().pet() ? "PET" : "SERVITOR";
	}

	private static void rememberMixedProvider(Map<String, Recipe> providers, Recipe recipe, Skill rank)
	{
		if (!recipe.setup().right().isEmpty() || rank.isPvPOnly() || rank.isDebuff() || rank.isDamage() || rank.hasNegativeEffect()
			|| rank.isTransformation() || rank.isSuicideAttack() || rank.isAbnormalInstant() || rank.getAbnormalTime() < 15) { return; }
		final var step = recipe.setup().statuses().getFirst();
		if (step.recipient() >= recipe.setup().left().size()
			|| rank.getTargetType() == TargetType.AURA && step.source() == step.recipient()
				&& java.util.Objects.equals(step.sourceLink(), step.recipientLink())) { return; }
		final String key = supportSource(step) + "/" + step.id() + "/" + step.rank() + "/" + step.itemId() + "/" + step.sourceLink();
		providers.putIfAbsent(key, recipe);
	}

	private int addMixedSupportProfiles(StringBuilder out, AcademySkillCurriculum curriculum, int index, java.util.Collection<Recipe> providers)
	{
		final var planner = new AcademySupportProfiles068(curriculum);
		final var witnesses = new ArrayList<Recipe>();
		for (var provider : providers)
		{
			final var step = provider.setup().statuses().getFirst();
			// These four stock routes have a native provider witness in the standalone checks.
			if (step.acquire() && step.id() == 1532 && provider.leftClasses()[0] == 94 || step.itemId() == 735
				|| step.sourceLink() != null && (step.id() == 4700 && step.sourceLink().id() == 1331
					|| step.id() == 4711 && step.sourceLink().id() == 3500))
			{
				if (witnesses.stream().noneMatch(earlier -> supportSource(earlier.setup().statuses().getFirst()).equals(supportSource(step))))
				{ witnesses.add(provider); }
			}
		}
		for (var provider : providers)
		{
			final var step = provider.setup().statuses().getFirst();
			final var rank = SkillData.getInstance().getExactSkill(step.id(), step.rank());
			final var partners = witnesses.stream().filter(other ->
			{
				final var otherStep = other.setup().statuses().getFirst();
				final var otherRank = SkillData.getInstance().getExactSkill(otherStep.id(), otherStep.rank());
				return !supportSource(step).equals(supportSource(otherStep)) && rank.getId() != otherRank.getId()
					&& (rank.getAbnormalType().isNone() || rank.getAbnormalType() != otherRank.getAbnormalType());
			}).toList();
			final var sources = partners.isEmpty() ? List.of(provider)
				: List.of(provider, partners.get((step.id() + step.rank()) % partners.size()));
			index = addMixedSupportPair(out, planner, index, sources, "SUPPORT_MIXED");
		}
		if (witnesses.size() == 4)
		{ index = addMixedSupportPair(out, planner, index, witnesses, "SUPPORT_MIXED_CHAIN"); }
		return index;
	}

	private int addMixedSupportPair(StringBuilder out, AcademySupportProfiles068 planner, int index, List<Recipe> sources, String axis)
	{
		final var participants = new ArrayList<Integer>();
		final var actors = new ArrayList<Actor>();
		final var reserved = new ArrayList<Status>();
		for (var recipe : sources)
		{
			final var original = recipe.setup().statuses().getFirst();
			final int offset = actors.size();
			reserved.add(new Status(offset + original.source(), offset + original.recipient(), original.id(), original.rank(), true,
				original.acquire(), original.itemId(), original.sourceLink(), original.recipientLink()));
			for (int clazz : recipe.leftClasses()) { participants.add(clazz); }
			actors.addAll(recipe.setup().left());
		}
		reserved.sort(Comparator.<Status>comparingInt(step -> SkillData.getInstance().getExactSkill(step.id(), step.rank()).getAbnormalTime()).reversed());
		final int receiver = sources.getFirst().setup().statuses().getFirst().recipient();
		final int level = actors.get(receiver).level();
		final int supportLevel = Math.clamp(level + 1, 10, 85);
		participants.add(roleAt(PlayerClass.HIEROPHANT, supportLevel));
		actors.add(new Actor(supportLevel, "ordinary"));
		final var classes = participants.stream().mapToInt(Integer::intValue).toArray();
		final var profile = planner.compile(classes, actors, receiver, reserved);
		final int ordinary = profile.full().size() - reserved.size();
		if (ordinary == 0) { return index; }
		final var partial = new ArrayList<>(profile.full().subList(0, ordinary / 2));
		partial.addAll(reserved);
		final long seed = 68100L + index;
		for (boolean pvp : List.of(false, true))
		{
			final int rivalLevel = Math.clamp(level - 2, 1, 85);
			final int[] right = pvp ? new int[] { roleAt(PlayerClass.PHOENIX_KNIGHT, rivalLevel) } : new int[0];
			final var opponents = pvp ? List.of(new Actor(rivalLevel, "budget")) : List.<Actor>of();
			final var monsters = pvp ? List.<Npc>of() : List.of(near(rivalLevel));
			add(out, axis + "_PARTIAL", index++, nativeSupportScene(classes, right, actors, opponents, monsters, partial, seed));
			add(out, axis + "_FULL", index++, nativeSupportScene(classes, right, actors, opponents, monsters, profile.full(), seed));
		}
		return index;
	}

	private int addNativeSupportProfiles(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var profiles = new AcademySupportProfiles068(curriculum);
		for (var profession : curriculum.professions())
		{
			final int clazz = profession.id();
			final var crossedDebuffs = new HashSet<Skill>();
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				final int[] left = new int[2 + (clazz + level) % 8];
				left[0] = clazz;
				final var allies = new ArrayList<Actor>();
				allies.add(new Actor(level, "ordinary"));
				for (int slot = 1; slot < left.length; slot++)
				{
					final int supportLevel = Math.clamp(level + DELTAS[slot + 2], 10, 85);
					left[slot] = roleAt(SUPPORT_ROLES.get(slot - 1), supportLevel);
					allies.add(new Actor(supportLevel, "ordinary"));
				}
				final var profile = profiles.compile(left, allies, 0);
				out.append("SUPPORT_ROSTER\t").append(clazz).append('\t').append(level).append('\t').append(left.length)
					.append('\t').append(profile.buffs()).append('\t').append(profile.dances()).append('\n');
				final long seed = 68100L + index;
				for (boolean pvp : List.of(false, true))
				{
					final int width = 1 + (clazz * 7 + level * 5) % 9;
					final var right = new int[pvp ? width : 0];
					final var opponents = new ArrayList<Actor>();
					final var monsters = new ArrayList<Npc>();
					for (int slot = 0; slot < width; slot++)
					{
						final int enemyLevel = Math.clamp(level + DELTAS[(clazz + level + slot) % DELTAS.length], 1, 85);
						if (pvp)
						{
							right[slot] = roleAt(RAID_ROLES.get(slot), enemyLevel);
							opponents.add(new Actor(enemyLevel, slot % 2 == 0 ? "ordinary" : "budget"));
						}
						else { monsters.add(near(enemyLevel)); }
					}
					final var none = nativeSupportScene(left, right, allies, opponents, monsters, List.of(), seed);
					add(out, "SUPPORT_NATIVE_NONE", index++, none);
					if (profile.full().isEmpty()) { continue; }
					if (!profile.partial().isEmpty())
					{
						add(out, "SUPPORT_NATIVE_PARTIAL", index++, nativeSupportScene(left, right, allies, opponents, monsters, profile.partial(), seed));
					}
					final var full = nativeSupportScene(left, right, allies, opponents, monsters, profile.full(), seed);
					add(out, "SUPPORT_NATIVE_FULL", index++, full);
					if (!pvp) { continue; }
					final var debuff = curriculum.ordinaryBook(clazz, level).stream().filter(skill -> skill.isDebuff() && skill.hasNegativeEffect()
						&& skill.getTargetType() == TargetType.ONE && AcademyScenario066.nativeStatus(skill) && !crossedDebuffs.contains(skill)).findFirst().orElse(null);
					if (debuff != null)
					{
						crossedDebuffs.add(debuff);
						final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz));
						final String id = AcademyObjectivePlan.id("n-1", clazz, level, level, debuff.getId(), debuff.getLevel(),
							debuff.getId(), debuff.getLevel(), 22, weapon) + "@p" + left.length + right.length;
						add(out, "SUPPORT_NATIVE_DEBUFF", new Job(index++, 0, 0, false, full, Phase.FIT, id));
					}
				}
			}
		}
		return index;
	}

	private Recipe nativeSupportScene(int[] left, int[] right, List<Actor> allies, List<Actor> opponents, List<Npc> monsters,
		List<Status> statuses, long seed)
	{
		return new Recipe(arena, left, right, allies.getFirst().level(), monsters.size(), seed, "ordinary", 12, false, seed,
			new AcademyScenarioSpec(allies, opponents, monsters, "ordinary", statuses));
	}

	private int addItemFormScenes(StringBuilder out, int index, Set<Skill> presentation)
	{
		final var data = SkillData.getInstance();
		for (var item : Arrays.stream(ItemData.getInstance().getAllItems()).filter(item -> item != null && item.hasSkills())
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final boolean consumed = item instanceof EtcItem;
			final List<Skill> entries;
			if (item instanceof EtcItem etc)
			{
				final var entry = AcademyConsumables066.formEntry(etc);
				entries = entry == null ? List.of() : List.of(entry);
			}
			else if (AcademyEquipment066.candidate(item))
			{
				entries = Arrays.stream(item.getSkills()).map(holder -> data.getExactSkill(holder.getSkillId(), holder.getSkillLevel()))
					.filter(skill -> AcademyAcquisition066.groundCombatForm(skill) != null).distinct()
					.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
			}
			else { continue; }

			for (Skill entry : entries)
			{
				final var form = AcademyAcquisition066.groundCombatForm(entry);
				final String axis = consumed ? "CONSUMABLE_FORM_" : "EQUIPPED_FORM_";
				final int itemId = consumed ? item.getId() : 0;
				final Gear gear = consumed ? null : new Gear(item.getBodyPart() == BodyPart.DECO
					? List.of(new Piece(9589, 0), new Piece(item.getId(), 0)) : List.of(new Piece(item.getId(), 0)), List.of(), Shot.NONE, 0);
				final var status = new Status(0, 0, entry.getId(), entry.getLevel(), true, false, itemId);
				for (boolean female : List.of(false, true))
				{
					if (form.getTemplate(female) == null || female && (item.getItemType() == ArmorType.HEAVY || item.getItemType() == ArmorType.MAGIC)) { continue; }
					final int clazz = female ? PlayerClass.FEMALE_SOLDIER.getId() : consumed ? PlayerClass.FIGHTER.getId() : equipmentClass(item);
					final var profession = PlayerClass.getPlayerClass(clazz);
					final int minimum = java.util.stream.IntStream.rangeClosed(1, 85)
						.filter(level -> item.getCrystalType().getLevel() <= PhantomCombatStockLoadout.expertiseAt(profession, level)).findFirst().orElse(86);
					if (minimum > 85) { continue; }
					final int representative = Math.max(minimum, 40);
					out.append("FORM_ITEM_PROVIDER\t").append(item.getId()).append('\t').append(entry.getId()).append('\t')
						.append(entry.getLevel()).append('\t').append(form.getId()).append('\t').append(female ? "FEMALE" : "MALE")
						.append('\t').append(consumed ? "ITEM_USE" : "EQUIP_AND_CAST").append('\n');
					index = addFormAction(out, axis + "ENTRY", index, clazz, representative, gear, entry, List.of(), itemId, false);
					for (var grant : AcademyAcquisition066.formBar(entry, female))
					{
						final Skill skill = grant.skill();
						if (skill.getId() == 5779 && skill.isPassive() && skill.getTargetType() == TargetType.NONE) { presentation.add(skill); }
						final int level = Math.max(Math.max(minimum, grant.first()), Math.min(40, grant.last()));
						if (level > 85 || level > grant.last() || !skill.isActive() || skill.isSuicideAttack() || skill.isGMSkill()
							|| !AcademyScenario066.safeCast(skill)) { continue; }
						final var target = AcademyScenario066.target(skill);
						if (!skill.isPvPOnly() && target != AcademyScenario066.Target.ENEMY_SUMMON)
						{ index = addFormAction(out, axis + "RANK", index, clazz, level, gear, skill, List.of(status), 0, false); }
						if (skill.isPvPOnly() || target == AcademyScenario066.Target.ENEMY || target == AcademyScenario066.Target.ENEMY_SUMMON)
						{ index = addFormAction(out, axis + "RANK", index, clazz, level, gear, skill, List.of(status), 0, true); }
					}
				}
			}
		}
		return index;
	}

	private int addFormAction(StringBuilder out, String axis, int index, int clazz, int level, Gear gear, Skill skill,
		List<Status> statuses, int item, boolean pvp)
	{
		final var focal = new Actor(level, "ordinary", gear);
		final var target = AcademyScenario066.target(skill);
		final boolean ally = target == AcademyScenario066.Target.ALLY || target == AcademyScenario066.Target.DEAD_ALLY;
		final int[] classes = ally ? new int[] { clazz, 10 } : new int[] { clazz };
		final var actors = ally ? List.of(focal, new Actor(level, "budget")) : List.of(focal);
		final var recipe = statusRecipe(pvp, classes, actors, statuses, 68100L + index);
		final var weapon = gear == null ? AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz))
			: gear.pieces().stream().map(piece -> ItemData.getInstance().getTemplate(piece.id())).filter(Weapon.class::isInstance)
				.map(template -> ((Weapon) template).getItemType()).findFirst().orElse(WeaponType.NONE);
		final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, skill.getId(), skill.getLevel(),
			skill.getId(), skill.getLevel(), 22, weapon) + "@" + (pvp ? 'p' : 'o') + actors.size() + "1" + (item > 0 ? "+" + item : "");
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private enum NpcCastKind
	{
		DIRECT("NPC_CAST_"),
		AURA("NPC_AURA_"),
		FRONT_AREA("NPC_FRONT_AREA_");

		private final String axis;

		NpcCastKind(String axis) { this.axis = axis; }

		boolean matches(Skill skill)
		{
			return switch (this)
			{
				case DIRECT -> !AcademyNpcScenario068.aura(skill) && skill.getTargetType() != TargetType.FRONT_AREA;
				case AURA -> AcademyNpcScenario068.aura(skill);
				case FRONT_AREA -> skill.getTargetType() == TargetType.FRONT_AREA;
			};
		}
	}

	private int addNpcCastScenes(StringBuilder out, List<NpcTemplate> bosses, int index, NpcCastKind kind)
	{
		final String axis = kind.axis;
		final var championRanks = new HashSet<String>();
		final var groupRanks = new HashSet<String>();
		final var frontAreaRanks = new HashSet<String>();
		for (var template : indexedOrdinary())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			for (var skill : npcCastRanks(template, kind))
			{
				final int level = Math.clamp(npc.level() + DELTAS[Math.floorMod(index, DELTAS.length)], 1, 85);
				final var ordinary = new Actor(level, "ordinary");
				final String rank = skill.getId() + "/" + skill.getLevel();
				if (kind != NpcCastKind.FRONT_AREA || frontAreaRanks.add("ordinary/" + rank))
				{ index = addNpcCast(out, axis + "ORDINARY", index, new int[] { 0 }, List.of(ordinary), List.of(npc), "ordinary", 0, 0, skill); }
				if (skill.isAOE() && skill.getId() != AcademyNpcScenario068.BLAST_OF_ANCHOR
					&& !AcademyNpcScenario068.self(skill) && groupRanks.add(rank))
				{
					final var allies = List.of(ordinary, new Actor(Math.max(1, level - 2), "ordinary"), new Actor(Math.max(1, level - 5), "budget"));
					if (kind == NpcCastKind.FRONT_AREA)
					{
						// A three-column formation puts bots 0 and 3 directly in front of NPC 0.
						final var twoRows = new ArrayList<>(allies);
						twoRows.add(new Actor(Math.max(1, level - 1), "budget"));
						index = addNpcCast(out, axis + "GROUP", index, new int[] { 0, 10, 18, 25 }, twoRows, List.of(npc, npc, npc), "ordinary", 0, 0, skill);
					}
					else
					{ index = addNpcCast(out, axis + "GROUP", index, new int[] { 0, 10, 18 }, allies, List.of(npc, npc), "ordinary", 1, 2, skill); }
				}
				for (String profile : List.of("blue", "red"))
				{
					final boolean red = profile.equals("red");
					final var settings = red ? ChampionMonstersConfig.RED : ChampionMonstersConfig.BLUE;
					final boolean enabled = red ? ChampionMonstersConfig.CHAMPION_ENABLE : ChampionMonstersConfig.BLUE_CHAMPION_ENABLE;
					if (settings != null && ChampionSelectionPolicy.eligible(true, false, false, false, false, npc.level(), 1, enabled,
						settings.minimumLevel(), settings.maximumLevel(), settings.instances()) && championRanks.add(profile + "/" + rank))
					{
						index = addNpcCast(out, axis + (red ? "RED" : "BLUE"), index, new int[] { 0 }, List.of(ordinary),
							List.of(npc), profile, 0, 0, skill);
					}
				}
			}
		}
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			if (roster.isEmpty()) { continue; }
			for (int source = 0; source < roster.size(); source++)
			{
				final var template = NpcData.getInstance().getTemplate(roster.get(source).id());
				for (var skill : npcCastRanks(template, kind))
				{
					if (kind == NpcCastKind.FRONT_AREA && !frontAreaRanks.add((source == 0 ? "boss/" : "guard/") + skill.getId() + "/" + skill.getLevel()))
					{ continue; }
					final int size = AcademyScenarioSpec.MIN_RAID_PARTY + index % 4;
					final var raid = raidScene(roster, size, 68100L + index);
					final int reach = kind == NpcCastKind.AURA ? skill.getAffectRange() : skill.getCastRange();
					index = addNpcCast(out, axis + (source == 0 ? "RAID" : "RAID_MINION"), index, raid.leftClasses(),
						raid.setup().left(), roster, "raid:stock", source, reach >= 180 ? index % size : source % 3, skill);
				}
			}
		}
		return index;
	}

	private int addNpcDiseaseScenes(StringBuilder out, int index)
	{
		out.append("NPC_DISEASE_FIELDS\tseed\tprofile\tpartysize\tnpc\tnpcLevel\trecipient\tskill\trank\tpriorRank\n");
		final var sources = new TreeMap<Integer, List<Npc>>();
		for (var template : indexedOrdinary())
		{
			for (int id : HotSpringsDisease.diseases(template.getId()))
			{
				sources.computeIfAbsent(id, _ -> new ArrayList<>()).add(new Npc(template.getId(), template.getLevel()));
			}
		}
		for (var entry : sources.entrySet())
		{
			final var family = entry.getValue().stream().sorted(Comparator.comparingInt(Npc::id)).toList();
			for (int level = 1; level <= HotSpringsDisease.MAX_RANK; level++)
			{
				final Skill skill = SkillData.getInstance().getExactSkill(entry.getKey(), level);
				if (!AcademyNpcScenario068.supported(skill)) { continue; }
				for (String kind : List.of("solo", "party", "blue", "red"))
				{
					final boolean champion = kind.equals("blue") || kind.equals("red");
					final var legal = champion ? family.stream().filter(npc -> diseaseChampion(npc, kind.equals("red"))).toList() : family;
					if (legal.isEmpty()) { continue; }
					final var source = legal.get((level - 1) % legal.size());
					final int size = kind.equals("party") ? 2 + (level - 1) % 8 : 1;
					final int recipient = (level - 1) % size;
					final var allies = actors(size, level);
					final var opponents = size == 1 ? List.of(source) : List.of(source, near(source.level() - 2));
					out.append("NPC_DISEASE_SCENE\t").append(index).append('\t').append(kind).append('\t').append(size)
						.append('\t').append(source.id()).append('\t').append(source.level()).append('\t').append(recipient)
						.append('\t').append(skill.getId()).append('\t').append(level).append('\t').append(level - 1).append('\n');
					index = addNpcCast(out, "NPC_DISEASE_" + kind.toUpperCase(java.util.Locale.ROOT), index,
						Arrays.copyOf(HIGH_ROSTER, size), allies, opponents, champion ? kind : "ordinary", 0, recipient, skill);
				}
			}
		}
		return index;
	}

	private static boolean diseaseChampion(Npc npc, boolean red)
	{
		final var settings = red ? ChampionMonstersConfig.RED : ChampionMonstersConfig.BLUE;
		final boolean enabled = red ? ChampionMonstersConfig.CHAMPION_ENABLE : ChampionMonstersConfig.BLUE_CHAMPION_ENABLE;
		return settings != null && ChampionSelectionPolicy.eligible(true, false, false, false, false, npc.level(), 1, enabled,
			settings.minimumLevel(), settings.maximumLevel(), settings.instances());
	}

	private static List<Skill> npcCastRanks(NpcTemplate template, NpcCastKind kind)
	{
		return template.getSkills().values().stream().filter(skill -> skill.getId() != AcademyNpcScenario068.BLOOD_SPURT
			&& !NaiaSelfDestruct.rank(skill)
			&& !AcademyNpcScenario068.restoredRaidStatus(skill) && !AcademyNpcScenario068.undyingAura(skill) && !AcademyNpcScenario068.undyingDebuff(skill)
			&& !AcademyNpcScenario068.undyingPressure(skill) && !AcademyNpcScenario068.restoredNpcControl(skill)
			&& !AcademyNpcScenario068.restoredNpcStrike(skill) && !AcademyNpcScenario068.restoredControlChain(skill)
			&& !AcademyNpcScenario068.restoredSustainAura(skill) && skill.getId() != AcademyNpcScenario068.EMP_SHOCK
			&& skill.getId() != AcademyNpcScenario068.SOULLESS && skill.getId() != AcademyNpcScenario068.EARTHWORM_AURA
			&& skill.getId() != AcademyNpcScenario068.FORFEITURE_OF_WILL
			&& skill.getId() != AcademyNpcScenario068.BURST_OF_PAIN && skill.getId() != AcademyNpcScenario068.BURST_OF_MISPLACE
			&& skill.getId() != AcademyNpcScenario068.RITUAL_OF_ENTOMBMENT
			&& skill.getId() != AcademyNpcScenario068.MIST_OF_OBLIVION
			&& !AcademyNpcScenario068.MONASTERY_RANKS.contains(skill.getId())
			&& !AcademyNpcScenario068.BLEED_OPENERS.contains(skill.getId())
			&& !AcademyNpcScenario068.COMBAT_WINDOW_RANKS.contains(skill.getId())
			&& !AcademyNpcScenario068.ACTION_SEAL_RANKS.contains(skill.getId())
			&& skill.getId() != 6648
			&& !AcademyNpcScenario068.DRAGON_VALLEY_RAID_RANKS.contains(skill.getId())
			&& kind.matches(skill) && AcademyNpcScenario068.supported(skill))
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private int addBareSlotScenes(StringBuilder out, List<NpcTemplate> bosses, int index, Map<Skill, Set<String>> routes)
	{
		final var equipment = Arrays.stream(ItemData.getInstance().getAllItems()).filter(AcademyEquipment066::candidate)
			.filter(ItemTemplate::hasSkills).sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		for (var item : equipment)
		{
			if (item.isConditionAttached()) { continue; }
			final var ranks = Arrays.stream(item.getSkills()).filter(java.util.Objects::nonNull)
				.map(holder -> SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel()))
				.filter(java.util.Objects::nonNull).distinct().sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
			for (var skill : ranks)
			{
				if (!AcademyMechanics.bareAbnormalSlot(skill) || skill.getTargetType() != TargetType.SELF) { continue; }
				final int agathion = skill.requiredAgathionId();
				final var summoning = agathion <= 0 ? null : ranks.stream()
					.filter(rank -> AcademyScenario066.agathionSummonId(rank) == agathion).findFirst().orElse(null);
				if (agathion > 0 && summoning == null) { continue; }
				final var steps = summoning == null ? List.<Status>of() : List.of(Status.agathion(0, summoning.getId(), summoning.getLevel(), agathion));
				final var gear = new Gear(List.of(new Piece(item.getId(), 0)), List.of(), Shot.NONE, 0);
				rememberSlot(routes, skill, summoning == null ? "EQUIPPED_CAST" : "AGATHION_CAST");
				for (boolean pvp : skill.isPvPOnly() ? List.of(true) : List.of(false, true))
				{ index = addAgathionAction(out, "ABNORMAL_SLOT_EQUIPPED", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, skill, steps, pvp); }
			}
		}
		for (var template : indexedOrdinary())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			for (var skill : bareSlotRanks(template))
			{
				rememberSlot(routes, skill, "NPC_CAST");
				final int level = Math.clamp(npc.level() - 2, 1, 85);
				index = addNpcCast(out, "ABNORMAL_SLOT_NPC", index, new int[] { PlayerClass.FIGHTER.getId() },
					List.of(new Actor(level, "ordinary")), List.of(npc), "ordinary", 0, 0, skill);
			}
		}
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			if (roster.isEmpty()) { continue; }
			for (int source = 0; source < roster.size(); source++)
			{
				for (var skill : bareSlotRanks(NpcData.getInstance().getTemplate(roster.get(source).id())))
				{
					rememberSlot(routes, skill, "RAID_CAST");
					final int size = AcademyScenarioSpec.MIN_RAID_PARTY + index % 4;
					final var raid = raidScene(roster, size, 68100L + index);
					index = addNpcCast(out, "ABNORMAL_SLOT_RAID", index, raid.leftClasses(), raid.setup().left(), roster, "raid:stock", source, 0, skill);
				}
			}
		}
		return index;
	}

	private static List<Skill> bareSlotRanks(NpcTemplate template)
	{
		return template.getSkills().values().stream().filter(AcademyNpcScenario068::supportsBareSlot)
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private static void rememberSlot(Map<Skill, Set<String>> routes, Skill skill, String route)
	{
		routes.computeIfAbsent(skill, _ -> new java.util.TreeSet<>()).add(route);
	}

	private int addNpcHitProcScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		for (var template : indexedOrdinary())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			for (var skill : npcHitProcRanks(template))
			{
				final int lower = Math.clamp(npc.level() - 2, 1, 85);
				final int upper = Math.clamp(npc.level() + 2, 1, 85);
				index = addNpcCast(out, "NPC_HIT_PROC_ORDINARY", index, new int[] { PlayerClass.FIGHTER.getId() },
					List.of(new Actor(lower, "ordinary")), List.of(npc), "ordinary", 0, 0, skill);
				index = addNpcCast(out, "NPC_HIT_PROC_ORDINARY", index,
					new int[] { upper >= 76 ? PlayerClass.PHOENIX_KNIGHT.getId() : PlayerClass.MAGE.getId() },
					List.of(new Actor(upper, "ordinary")), List.of(npc), "ordinary", 0, 0, skill);
			}
		}
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			if (roster.isEmpty()) { continue; }
			for (int source = 0; source < roster.size(); source++)
			{
				for (var skill : npcHitProcRanks(NpcData.getInstance().getTemplate(roster.get(source).id())))
				{
					final int size = AcademyScenarioSpec.MIN_RAID_PARTY + index % 4;
					final var raid = raidScene(roster, size, 68100L + index);
					index = addNpcCast(out, "NPC_HIT_PROC_RAID", index, raid.leftClasses(), raid.setup().left(), roster, "raid:stock", source, 0, skill);
				}
			}
		}
		return index;
	}

	private static List<Skill> npcHitProcRanks(NpcTemplate template)
	{
		return template.getSkills().values().stream().filter(skill -> skill.getId() != AcademyNpcScenario068.PUTREFACTION_PASSIVE
			&& AcademyNpcScenario068.supportsHitProc(skill, template.getLevel()))
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private int addNpcReflectScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var champions = new HashSet<String>();
		for (var template : indexedOrdinary())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			final int level = Math.clamp(npc.level() + 1, 1, 85);
			final int[] classes = { roleAt(PlayerClass.PHOENIX_KNIGHT, level) };
			final var actors = List.of(new Actor(level, "ordinary"));
			for (var skill : npcReflectRanks(template))
			{
				index = addNpcReflectPair(out, index, classes, actors, List.of(npc), "ordinary", 0, skill);
				for (String profile : List.of("blue", "red"))
				{
					final boolean red = profile.equals("red");
					final var settings = red ? ChampionMonstersConfig.RED : ChampionMonstersConfig.BLUE;
					final boolean enabled = red ? ChampionMonstersConfig.CHAMPION_ENABLE : ChampionMonstersConfig.BLUE_CHAMPION_ENABLE;
					if (settings != null && ChampionSelectionPolicy.eligible(true, false, false, false, false, npc.level(), 1, enabled,
						settings.minimumLevel(), settings.maximumLevel(), settings.instances())
						&& champions.add(profile + "/" + skill.getId() + "/" + skill.getLevel()))
					{ index = addNpcReflectPair(out, index, classes, actors, List.of(npc), profile, 0, skill); }
				}
			}
		}
		final var raidRanks = new HashSet<String>();
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			for (int source = 0; source < roster.size(); source++)
			{
				for (var skill : npcReflectRanks(NpcData.getInstance().getTemplate(roster.get(source).id())))
				{
					if (!raidRanks.add((source == 0 ? "boss/" : "minion/") + skill.getId() + "/" + skill.getLevel())) { continue; }
					final var raid = raidScene(roster, AcademyScenarioSpec.MIN_RAID_PARTY + index / 2 % 4, 68100L + index);
					index = addNpcReflectPair(out, index, raid.leftClasses(), raid.setup().left(), roster, "raid:stock", source, skill);
				}
			}
		}
		return index;
	}

	private static List<Skill> npcReflectRanks(NpcTemplate template)
	{
		return template.getSkills().values().stream().filter(AcademyNpcScenario068::supportsReflect)
			.filter(skill -> !AcademyNpcScenario068.restoredSustainAura(skill))
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private int addRaidReflectLevelScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var guarded = java.util.Collections.newSetFromMap(new IdentityHashMap<Skill, Boolean>());
		final var unguarded = java.util.Collections.newSetFromMap(new IdentityHashMap<Skill, Boolean>());
		for (var boss : bosses)
		{
			if (boss.getLevel() + 9 > 85) { continue; }
			final var monsters = bossRoster(boss);
			for (var rank : npcReflectRanks(boss))
			{
				if (!(monsters.size() == 1 ? unguarded : guarded).add(rank)) { continue; }
				final int size = AcademyScenarioSpec.MIN_RAID_PARTY + (guarded.size() + unguarded.size() - 1) % 4;
				final long seed = 68100L + index;
				final var base = raidScene(monsters, size, seed);
				final var cast = new NpcCast(0, 0, rank.getId(), rank.getLevel(), WeaponType.SWORD);
				for (int delta : List.of(8, 9))
				{
					final int level = boss.getLevel() + delta;
					final var left = base.leftClasses();
					left[0] = roleAt(PlayerClass.PHOENIX_KNIGHT, level);
					final var allies = new ArrayList<>(base.setup().left());
					allies.set(0, new Actor(level, "ordinary"));
					final var recipe = new Recipe(arena, left, new int[0], level, monsters.size(), seed, "ordinary", 12, false, seed,
						new AcademyScenarioSpec(allies, List.of(), monsters, "raid:stock", List.of(), cast));
					final String id = AcademyObjectivePlan.id("n-1", left[0], level, level, rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(),
						AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.SWORD) + "@t" + allies.size() + monsters.size();
					add(out, "RAID_REFLECT_LEVEL_" + delta, new Job(index++, 0, 0, false, recipe, Phase.FIT, id));
				}
			}
		}
		return index;
	}

	private static Set<Skill> raidBookMarkers(AcademySkillCurriculum curriculum, List<NpcTemplate> bosses, List<Skill> definitions)
	{
		final var markers = java.util.Collections.newSetFromMap(new IdentityHashMap<Skill, Boolean>());
		for (var boss : bosses)
		{
			boss.getSkills().values().stream().filter(skill -> skill.isPassive() && !skill.isGMSkill() && skill.getTargetType() == TargetType.SELF
				&& "icon.skillraid".equals(skill.getIcon()) && skill.getAbnormalType().isNone() && !skill.hasCastPreconditions()
				&& !skill.hasItemCastPreconditions() && AcademyMechanics.bindings(skill).stream()
					.allMatch(binding -> binding.handler().equals("Intrinsic") && binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER))
				.forEach(markers::add);
		}
		for (var template : NpcData.getInstance().getTemplates(npc -> !npc.isType("RaidBoss")))
		{ template.getSkills().values().forEach(markers::remove); }
		for (var item : ItemData.getInstance().getAllItems())
		{
			if (item == null || !item.hasSkills()) { continue; }
			for (var holder : item.getSkills()) { removeMarkerReference(markers, holder); }
		}
		for (var profession : curriculum.professions()) { curriculum.ordinaryBook(profession.id(), profession.lastLevel()).forEach(markers::remove); }
		for (var acquired : curriculum.conditionalObjectives()) { markers.remove(acquired.skill()); }
		for (var linked : curriculum.linkedObjectives()) { markers.remove(linked.command()); }
		for (var parent : definitions)
		{
			for (var scope : EffectScope.values())
			{
				if (!parent.hasEffects(scope)) { continue; }
				for (var effect : parent.getEffects(scope))
				{
					for (var reference : effect.getReferencedSkills()) { removeMarkerReference(markers, reference); }
				}
			}
		}
		return markers;
	}

	private static void removeMarkerReference(Set<Skill> markers, org.l2jmobius.gameserver.model.skill.holders.SkillHolder holder)
	{
		if (holder != null) { markers.remove(SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel())); }
	}

	private int addAttackAbsorbScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var picked = new HashSet<Skill>();
		final var tested = new IdentityHashMap<Skill, Boolean>();
		for (var profession : curriculum.professions())
		{
			final int clazz = profession.id();
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (Skill skill : curriculum.ordinaryBook(clazz, level))
				{
					if (!tested.computeIfAbsent(skill, rank -> rank.isPassive() && AcademyMechanics.bindings(rank).stream()
						.anyMatch(AcademyMechanics.Binding::absorbsFromAttack)) || picked.contains(skill)) { continue; }
					final var weapons = curriculum.requiredWeaponFamilies(skill);
					if (!weapons.isEmpty() && (!weapons.contains(WeaponType.SWORD) || !weapons.contains(WeaponType.BOW))) { continue; }
					picked.add(skill);
					final long seed = 68100L + index;
					final var scene = recipe(new int[] { clazz }, List.of(new Actor(level, "ordinary")), new int[0], List.of(),
						List.of(near(Math.max(1, level - 1))), seed);
					for (var weapon : List.of(WeaponType.SWORD, WeaponType.BOW))
					{
						final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, skill.getId(), skill.getLevel(),
							skill.getId(), skill.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o11";
						add(out, "ATTACK_ABSORB_" + weapon, new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
					}
				}
			}
		}
		return index;
	}

	private int addNpcAbsorbScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var picked = new HashSet<Skill>();
		for (var template : indexedOrdinary())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			final int level = Math.clamp(npc.level() + 1, 1, 85);
			for (var skill : npcAbsorbRanks(template))
			{
				if (!picked.add(skill)) { continue; }
				index = addNpcAbsorb(out, index, new int[] { roleAt(PlayerClass.PHOENIX_KNIGHT, level) },
					List.of(new Actor(level, "ordinary")), List.of(npc), "ordinary", 0, skill);
			}
		}
		final var raidRanks = new HashSet<String>();
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			for (int source = 0; source < roster.size(); source++)
			{
				for (var skill : npcAbsorbRanks(NpcData.getInstance().getTemplate(roster.get(source).id())))
				{
					if (!raidRanks.add((source == 0 ? "B:" : "M:") + skill.getId() + ":" + skill.getLevel())) { continue; }
					final var scene = raidScene(roster, AcademyScenarioSpec.MIN_RAID_PARTY + index % 4, 68100L + index);
					index = addNpcAbsorb(out, index, scene.leftClasses(), scene.setup().left(), roster, "raid:stock", source, skill);
				}
			}
		}
		return index;
	}

	private static List<Skill> npcAbsorbRanks(NpcTemplate template)
	{
		return template.getSkills().values().stream().filter(AcademyNpcScenario068::supportsAbsorb)
			.filter(skill -> !AcademyNpcScenario068.restoredSustainAura(skill))
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private int addNpcAbsorb(StringBuilder out, int index, int[] classes, List<Actor> actors, List<Npc> monsters, String encounter,
		int source, Skill skill)
	{
		return addNpcAbsorb(out, index, classes, actors, monsters, encounter, source, skill,
			npcDomain(encounter) == 't' ? "NPC_ATTACK_ABSORB_RAID" : "NPC_ATTACK_ABSORB_ORDINARY");
	}

	private int addNpcAbsorb(StringBuilder out, int index, int[] classes, List<Actor> actors, List<Npc> monsters, String encounter,
		int source, Skill skill, String axis)
	{
		final int level = actors.getFirst().level();
		final long seed = 68100L + index;
		final var cast = new NpcCast(source, skill.isPassive() ? 0 : -1, skill.getId(), skill.getLevel(), null, true);
		final var setup = new AcademyScenarioSpec(actors, List.of(), monsters, encounter, List.of(), cast);
		final var recipe = new Recipe(arena, classes, new int[0], level, monsters.size(), seed, "ordinary", 12, false, seed, setup);
		final char domain = npcDomain(encounter);
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, skill.getId(), skill.getLevel(), skill.getId(),
			skill.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0])))
			+ "@" + domain + actors.size() + monsters.size();
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addNpcReflectPair(StringBuilder out, int index, int[] classes, List<Actor> actors, List<Npc> monsters, String encounter,
		int source, Skill skill)
	{
		final String domain = npcDomain(encounter) == 't' ? "RAID" : encounter.toUpperCase(java.util.Locale.ROOT);
		return addNpcReflectPair(out, index, classes, actors, monsters, encounter, source, skill, "NPC_REFLECT_" + domain);
	}

	private int addNpcReflectPair(StringBuilder out, int index, int[] classes, List<Actor> actors, List<Npc> monsters, String encounter,
		int source, Skill skill, String axis)
	{
		final int level = actors.getFirst().level();
		final long seed = 68100L + index;
		final char domain = npcDomain(encounter);
		for (var weapon : List.of(WeaponType.SWORD, WeaponType.BOW))
		{
			final var cast = new NpcCast(source, 0, skill.getId(), skill.getLevel(), weapon);
			final var recipe = new Recipe(arena, classes, new int[0], level, monsters.size(), seed, "ordinary", 12, false, seed,
				new AcademyScenarioSpec(actors, List.of(), monsters, encounter, List.of(), cast));
			final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, skill.getId(), skill.getLevel(),
				skill.getId(), skill.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@" + domain + actors.size() + monsters.size();
			add(out, axis + "_" + weapon, new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		}
		return index;
	}

	private static int appendBlockedProcEdges(StringBuilder out, List<Skill> definitions, Set<Integer> unavailable)
	{
		if (org.l2jmobius.gameserver.handler.TargetHandler.getInstance().getHandler(TargetType.NONE) != null) { return 0; }
		int count = 0;
		final var stock = SkillData.getInstance();
		for (var parent : definitions)
		{
			for (var scope : EffectScope.values())
			{
				if (!parent.hasEffects(scope)) { continue; }
				for (var effect : parent.getEffects(scope))
				{
					if (!effect.getName().equals("TriggerSkillByDamageDealt") && !effect.getName().equals("TriggerSkillByDamageReceived")) { continue; }
					for (var ref : effect.getReferencedSkills())
					{
						final var child = stock.getExactSkill(ref.getSkillId(), ref.getSkillLevel());
						if (child == null || child.getTargetType() != TargetType.NONE) { continue; }
						out.append("BLOCKED_PROC_TARGET\t").append(parent.getId()).append('\t').append(parent.getLevel()).append('\t')
							.append(AcademyMechanics.ordinalOf(parent, scope, effect)).append('\t').append(effect.getName()).append('\t')
							.append(child.getId()).append('\t').append(child.getLevel()).append("\tCreature.makeTriggerCast/NO_TARGET_HANDLER");
						if (parent.getId() == 4493 && child.getId() == 5022 && unavailable.contains(4493))
						{ out.append("\tSTOCK_UNAVAILABLE_PARENT"); }
						out.append('\n');
						count++;
					}
				}
			}
		}
		return count;
	}

	private static int appendBlockedItemCastEdges(StringBuilder out)
	{
		if (org.l2jmobius.gameserver.handler.TargetHandler.getInstance().getHandler(TargetType.NONE) != null) { return 0; }
		int count = 0;
		final var stock = SkillData.getInstance();
		for (var item : ItemData.getInstance().getAllEtcItems().stream().filter(ItemTemplate::hasSkills)
			.filter(item -> "ItemSkills".equals(item.getHandlerName()) || "ItemSkillsTemplate".equals(item.getHandlerName()))
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final var ranks = Arrays.stream(item.getSkills()).filter(java.util.Objects::nonNull)
				.map(holder -> stock.getExactSkill(holder.getSkillId(), holder.getSkillLevel()))
				.filter(skill -> AcademyMechanics.bareAbnormalSlot(skill) && skill.getTargetType() == TargetType.NONE)
				.distinct().sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
			for (var rank : ranks)
			{
				out.append("BLOCKED_ITEM_TARGET\t").append(item.getId()).append('\t').append(rank.getId()).append('\t').append(rank.getLevel())
					.append('\t').append(item.getHandlerName()).append("/Skill.getTargetList/NO_TARGET_HANDLER");
				if (item.getId() == 17163 && item.isForNpc() && rank.getId() == 9165 && rank.getLevel() == 1)
				{ out.append("\tSTOCK_UNAVAILABLE_EVENT_SOURCE"); }
				out.append('\n');
				count++;
			}
		}
		return count;
	}

	private int addNpcPassiveScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var seen = new HashSet<String>();
		for (var template : indexedOrdinary())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			for (var rank : npcPassiveRanks(template))
			{
				for (String profile : List.of("SOLO", "PARTY", "BLUE", "RED"))
				{
					final boolean champion = profile.equals("BLUE") || profile.equals("RED");
					if (champion && !diseaseChampion(npc, profile.equals("RED"))) { continue; }
					if (!seen.add(profile + ":" + rank.getId() + ":" + rank.getLevel())) { continue; }
					final int size = profile.equals("PARTY") ? 2 + Math.floorMod(rank.getId() + rank.getLevel(), 8) : 1;
					final int[] classes = new int[size];
					final var allies = new ArrayList<Actor>();
					for (int slot = 0; slot < size; slot++)
					{
						final int level = Math.clamp(npc.level() + 2 - slot, 1, 85);
						classes[slot] = roleAt(RAID_ROLES.get(slot), level);
						allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final var monsters = profile.equals("PARTY") ? List.of(npc, near(Math.max(1, npc.level() - 2))) : List.of(npc);
					index = addNpcPassive(out, profile, index, classes, allies, monsters, rank, 0,
						champion ? profile.toLowerCase(java.util.Locale.ROOT) : "ordinary");
				}
			}
		}
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			for (int source = 0; source < roster.size(); source++)
			{
				final String profile = source > 0 ? "RAID_GUARD" : roster.size() > 1 ? "RAID_GUARDED" : "RAID_UNGUARDED";
				for (var rank : npcPassiveRanks(NpcData.getInstance().getTemplate(roster.get(source).id())))
				{
					if (!seen.add(profile + ":" + rank.getId() + ":" + rank.getLevel())) { continue; }
					final var raid = raidScene(roster, AcademyScenarioSpec.MIN_RAID_PARTY + index % 4, 68100L + index);
					index = addNpcPassive(out, profile, index, raid.leftClasses(), new ArrayList<>(raid.setup().left()),
						roster, rank, source, "raid:stock");
				}
			}
		}
		return index;
	}

	private static List<Skill> npcPassiveRanks(NpcTemplate template)
	{
		return template.getSkills().values().stream().filter(AcademyNpcPassive068::supported)
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private int addNpcPassive(StringBuilder out, String profile, int index, int[] classes, List<Actor> allies, List<Npc> roster,
		Skill rank, int source, String encounter)
	{
		final var traits = AcademyNpcPassive068.traits(rank);
		final var weapon = java.util.stream.Stream.of(WeaponType.SWORD, WeaponType.BLUNT, WeaponType.DAGGER, WeaponType.BOW,
			WeaponType.POLE, WeaponType.DUAL, WeaponType.DUALFIST, WeaponType.DUALDAGGER, WeaponType.RAPIER,
			WeaponType.ANCIENTSWORD, WeaponType.CROSSBOW).filter(type -> traits.contains(type.getTraitType()))
			.findFirst().orElse(WeaponType.SWORD);
		final var npc = roster.get(source);
		final int distance = weapon.isRanged() ? 300 : AcademyNpcScenario068.OPENING_DISTANCE;
		final int minimum = switch (weapon)
		{
			case DUALDAGGER -> 81;
			case RAPIER, ANCIENTSWORD, CROSSBOW, DUALFIST -> 40;
			default -> 1;
		};
		final int level = Math.max(minimum, allies.getFirst().level());
		classes[0] = switch (weapon)
		{
			case RAPIER -> roleAt(PlayerClass.MALE_SOUL_HOUND, level);
			case ANCIENTSWORD -> roleAt(PlayerClass.DOOMBRINGER, level);
			case CROSSBOW -> roleAt(PlayerClass.TRICKSTER, level);
			default -> roleAt(PlayerClass.PHOENIX_KNIGHT, level);
		};
		allies.set(0, new Actor(level, "ordinary"));
		final var cast = new NpcCast(source, 0, rank.getId(), rank.getLevel());
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, new int[0], level, roster.size(), seed, "ordinary", 12, false, seed,
			new AcademyScenarioSpec(allies, List.of(), roster, encounter, List.of(), cast));
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(),
			rank.getId(), rank.getLevel(), distance, weapon) + "@" + npcDomain(encounter) + allies.size() + roster.size();
		out.append("NPC_PASSIVE_SCENE\t").append(index).append('\t').append(profile).append('\t').append(npc.id()).append('\t')
			.append(npc.level()).append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\t').append(weapon).append('\n');
		add(out, "NPC_PASSIVE_" + profile, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addNpcElementScenes(StringBuilder out, List<NpcTemplate> bosses, int index, Set<Skill> measured)
	{
		final var seen = new HashSet<String>();
		final var order = Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - 79)).thenComparingInt(NpcTemplate::getId);
		for (var template : indexedOrdinary().stream().sorted(order).toList())
		{
			final var npc = new Npc(template.getId(), template.getLevel());
			for (var skill : npcElementRanks(template))
			{
				final int strength = AcademyNpcElement068.strength(template, skill);
				for (String profile : List.of("SOLO", "PARTY", "BLUE", "RED"))
				{
					final boolean champion = profile.equals("BLUE") || profile.equals("RED");
					if (champion && !diseaseChampion(npc, profile.equals("RED"))) { continue; }
					if (!seen.add(elementCoverage(profile, skill, strength))) { continue; }
					final int size = profile.equals("PARTY") ? 2 + index % 8 : 1;
					final int[] classes = new int[size];
					final var allies = new ArrayList<Actor>();
					for (int slot = 0; slot < size; slot++)
					{
						final int level = Math.clamp(npc.level() + 1 - slot % 5, 1, 85);
						classes[slot] = roleAt(RAID_ROLES.get(slot), level);
						allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final var roster = size > 1 ? List.of(npc, near(Math.max(1, npc.level() - 3))) : List.of(npc);
					index = addNpcElement(out, profile, index, classes, allies, roster, skill, strength, 0, 0,
						champion ? profile.toLowerCase(java.util.Locale.ROOT) : "ordinary");
					measured.add(skill);
				}
			}
		}
		for (var boss : bosses.stream().sorted(order).toList())
		{
			final var roster = bossRoster(boss);
			for (int source = 0; source < roster.size(); source++)
			{
				final String profile = source > 0 ? "RAID_GUARD" : roster.size() > 1 ? "RAID_GUARDED" : "RAID_UNGUARDED";
				final var npc = NpcData.getInstance().getTemplate(roster.get(source).id());
				for (var skill : npcElementRanks(npc))
				{
					final int strength = AcademyNpcElement068.strength(npc, skill);
					if (!seen.add(elementCoverage(profile, skill, strength))) { continue; }
					final var scene = raidScene(roster, AcademyScenarioSpec.MIN_RAID_PARTY + index % 4, 68100L + index);
					index = addNpcElement(out, profile, index, scene.leftClasses(), new ArrayList<>(scene.setup().left()), roster, skill, strength,
						source, source % 3, "raid:stock");
					measured.add(skill);
				}
			}
		}
		return index;
	}

	private static List<Skill> npcElementRanks(NpcTemplate template)
	{
		return template.getSkills().values().stream().filter(AcademyNpcElement068::annotation)
			.filter(skill -> AcademyNpcElement068.strength(template, skill) > 0)
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private static String elementCoverage(String profile, Skill rank, int strength)
	{
		return profile + ":" + rank.getId() + ":" + rank.getLevel() + ":" + AcademyNpcElement068.bucket(strength);
	}

	private int addNpcElement(StringBuilder out, String profile, int index, int[] classes, List<Actor> allies, List<Npc> roster,
		Skill rank, int strength, int source, int recipient, String encounter)
	{
		final var npc = roster.get(source);
		final var actor = allies.get(recipient);
		final int level = Math.max(76, actor.level());
		classes[recipient] = roleAt(RAID_ROLES.get(recipient), level);
		allies.set(recipient, new Actor(level, actor.loadout(), AcademyNpcElement068.gear(rank)));
		final int lead = allies.getFirst().level();
		final long seed = 68100L + index;
		final var cast = new NpcCast(source, recipient, rank.getId(), rank.getLevel());
		final var recipe = new Recipe(arena, classes, new int[0], lead, roster.size(), seed, "ordinary", 12, false, seed,
			new AcademyScenarioSpec(allies, List.of(), roster, encounter, List.of(), cast));
		final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], lead, lead, rank.getId(), rank.getLevel(),
			rank.getId(), rank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon)
			+ "@" + npcDomain(encounter) + allies.size() + roster.size();
		out.append("NPC_ELEMENT_SCENE\t").append(index).append('\t').append(profile).append('\t').append(npc.id()).append('\t')
			.append(npc.level()).append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\t')
			.append(AcademyNpcElement068.element(rank)).append('\t').append(strength).append('\t').append(recipient).append('\n');
		add(out, "NPC_ELEMENT_" + profile, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addRaidReinforcementScenes(StringBuilder out, List<NpcTemplate> bosses, int index, Set<Skill> exact)
	{
		for (var boss : bosses)
		{
			final var phases = Arrays.stream(RaidReinforcements.values()).filter(phase -> phase.boss() == boss.getId()).toList();
			if (phases.isEmpty()) { continue; }
			final var marker = SkillData.getInstance().getExactSkill(phases.getFirst().marker(), 1);
			if (marker == null || !marker.isPassive() || AcademyMechanics.bindings(marker).stream()
				.noneMatch(binding -> binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER)) { continue; }
			final var roster = bossRoster(boss);
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				index = addRaidReinforcement(out, index, roster, size, phases.getFirst(), marker, true, 0, false);
				for (var phase : phases) { index = addRaidReinforcement(out, index, roster, size, phase, marker, false, 0, false); }
			}
			exact.add(marker);
		}
		final var pursuit = RaidReinforcements.SHADOW_QUARTER;
		final var pursuitMarker = SkillData.getInstance().getExactSkill(pursuit.marker(), 1);
		final var pursuitBoss = NpcData.getInstance().getTemplate(pursuit.boss());
		if (exact.contains(pursuitMarker) && bosses.contains(pursuitBoss))
		{
			final var roster = bossRoster(pursuitBoss);
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				index = addRaidReinforcement(out, index, roster, size, pursuit, pursuitMarker, false, 1, false);
				index = addRaidReinforcement(out, index, roster, size, pursuit, pursuitMarker, false, 2, false);
			}
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				index = addRaidReinforcement(out, index, roster, size, pursuit, pursuitMarker, false, 1, true);
				index = addRaidReinforcement(out, index, roster, size, pursuit, pursuitMarker, false, 2, true);
			}
		}
		final var fastCast = RaidReinforcements.FLY_QUARTER;
		final var fastBoss = NpcData.getInstance().getTemplate(fastCast.boss());
		final var fastRank = SkillData.getInstance().getExactSkill(RaidReinforcements.LOW_HP_CAST_SPEED_ID,
			RaidReinforcements.LOW_HP_CAST_SPEED_RANK);
		if (RaidReinforcements.suppliesCastSpeed(fastCast.boss(), fastRank) && AcademyScenario066.nativeStatus(fastRank) && bosses.contains(fastBoss))
		{
			final var roster = bossRoster(fastBoss);
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{ index = addRaidReinforcement(out, index, roster, size, fastCast, fastRank, false, 0, false); }
		}
		return index;
	}

	private int addRaidReinforcement(StringBuilder out, int index, List<Npc> roster, int size, RaidReinforcements phase, Skill marker,
		boolean control, int initiator, boolean defense)
	{
		final long seed = 68100L + index;
		final var base = raidScene(roster, size, seed);
		final int hp = phase.threshold() + (control ? 20 : -10);
		final var opponents = new ArrayList<>(roster);
		opponents.set(0, new Npc(roster.getFirst().id(), roster.getFirst().level(), hp));
		final var skill = new NpcCast(0, initiator, marker.getId(), marker.getLevel(), null, false, defense);
		final boolean fastCast = RaidReinforcements.suppliesCastSpeed(phase.boss(), marker);
		final int duration = defense ? 24 : initiator > 0 ? 16 : fastCast || !control && phase.arrival() > 1000 ? 12 : 8;
		final var preparation = defense ? List.of(new Status(0, 0, 110, 2, true)) : List.<Status>of();
		final var recipe = new Recipe(arena, base.leftClasses(), new int[0], base.level(), roster.size(), seed, base.loadout(), duration, false, seed,
			new AcademyScenarioSpec(base.setup().left(), List.of(), opponents, "raid:stock", preparation, skill));
		final int clazz = base.leftClasses()[0];
		final String objective = AcademyObjectivePlan.id("n-1", clazz, base.level(), base.level(), marker.getId(), marker.getLevel(),
			marker.getId(), marker.getLevel(), RAID_OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz)))
			+ "@t" + size + roster.size();
		final String profile = control ? "CONTROL" : fastCast ? "CAST_SPEED" : initiator == 0 ? phase.name()
			: (defense ? "DEFENDS_" : "PURSUES_") + (initiator == 1 ? "HEALER" : "MAGE");
		out.append("RAID_REINFORCEMENT_SCENE\t").append(index).append('\t').append(profile).append('\t').append(phase.boss())
			.append('\t').append(hp).append('\t').append(size).append('\t').append(marker.getId()).append('\t').append(duration).append('\n');
		add(out, "RAID_REINFORCEMENT_" + profile, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addRaidAttackSpeed(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var skills = SkillData.getInstance();
		final var boss = NpcData.getInstance().getTemplate(RaidLowHpAttackSpeed.BOSS);
		final var effect = skills.getExactSkill(RaidLowHpAttackSpeed.SKILL, RaidLowHpAttackSpeed.RANK);
		if (boss == null || effect == null || !bosses.contains(boss) || !AcademyScenario066.nativeStatus(effect)) { return index; }
		for (int rank = 1; rank <= 10; rank++)
		{
			final var skill = skills.getExactSkill(RaidLowHpAttackSpeed.SKILL, rank);
			if (skill != null && AcademyScenario066.nativeStatus(skill))
			{
				out.append("RAID_ATTACK_SPEED_RANK\t").append(skill.getId()).append('\t').append(rank).append('\t')
					.append(RaidLowHpAttackSpeed.supplies(boss.getId(), skill) ? "DUST_RIDER_ON_ATTACK" : "NO_CONFIRMED_STOCK_PROVIDER").append('\n');
			}
		}
		final var roster = bossRoster(boss);
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			for (int offset : List.of(-10, 20))
			{
				final var opponents = new ArrayList<>(roster);
				final var first = roster.getFirst();
				opponents.set(0, new Npc(first.id(), first.level(), RaidLowHpAttackSpeed.THRESHOLD_PERMILLE + offset));
				final long seed = 68100L + index;
				final var base = raidScene(opponents, size, seed);
				final var cast = new NpcCast(0, 0, effect.getId(), effect.getLevel());
				final var setup = new AcademyScenarioSpec(base.setup().left(), List.of(), opponents, "raid:stock", List.of(), cast);
				final var recipe = new Recipe(arena, base.leftClasses(), new int[0], base.level(), opponents.size(), seed, base.loadout(), 12, false, seed, setup);
				final int clazz = base.leftClasses()[0];
				final String objective = AcademyObjectivePlan.id("n-1", clazz, base.level(), base.level(), effect.getId(), effect.getLevel(),
					effect.getId(), effect.getLevel(), RAID_OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz)))
					+ "@t" + size + opponents.size();
				add(out, offset < 0 ? "RAID_ATTACK_SPEED_PHASE" : "RAID_ATTACK_SPEED_CONTROL",
					new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addCorpseSummons(StringBuilder out, List<NpcTemplate> ordinary, int index)
	{
		final var rank = CorpseNecromancy.skill();
		if (rank == null || rank.getTargetType() != TargetType.CORPSE_MOB) { return index; }
		final var providers = ordinary.stream().filter(npc -> CorpseNecromancy.minionId(npc) > 0)
			.sorted(Comparator.comparingInt(NpcTemplate::getId)).toList();
		if (providers.isEmpty()) { return index; }
		for (var npc : providers)
		{
			out.append("NPC_CORPSE_SUMMON_SOURCE\t").append(npc.getId()).append('\t').append(npc.getLevel())
				.append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\t').append(CorpseNecromancy.minionId(npc)).append('\n');
		}
		for (int size = 1; size <= 9; size++)
		{
			final var source = providers.get((size - 1) % providers.size());
			final var corpse = near(source.getLevel() - 2);
			final var roster = List.of(new Npc(source.getId(), source.getLevel()), new Npc(corpse.id(), corpse.level(), 1));
			for (boolean summon : List.of(false, true))
			{
				final int[] classes = Arrays.copyOf(HIGH_ROSTER, size);
				final var allies = actors(classes.length, size - 1);
				final int level = allies.getFirst().level();
				final long seed = 68100L + index;
				final long fixture = java.util.stream.LongStream.range(seed, seed + 100)
					.filter(value -> CorpseNecromancy.takesCorpse(AcademyNpcCorpse068.roll(value)) == summon).findFirst().orElseThrow();
				final var setup = new AcademyScenarioSpec(allies, List.of(), roster, "ordinary", List.of(),
					new NpcCast(0, 0, rank.getId(), rank.getLevel()));
				final var recipe = new Recipe(arena, classes, new int[0], level, roster.size(), seed, "ordinary", 18, false, fixture, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(),
					rank.getId(), rank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE,
					AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + size + roster.size();
				add(out, summon ? "NPC_CORPSE_SUMMON_ACTIVE" : "NPC_CORPSE_SUMMON_CONTROL", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addDragonValleyRaidCasts(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var skills = SkillData.getInstance();
		for (int id : AcademyNpcScenario068.DRAGON_VALLEY_RAID_RANKS)
		{
			for (int level = 1; level <= skills.getMaxLevel(id); level++)
			{
				final var rank = skills.getExactSkill(id, level);
				if (!AcademyNpcScenario068.supported(rank)) { continue; }
				final var boss = bosses.stream().filter(npc -> exactNpcCastBook(npc, rank))
					.min(Comparator.comparingInt(NpcTemplate::getId)).orElse(null);
				out.append("DRAGON_VALLEY_RAID_RANK\t").append(id).append('\t').append(level).append('\t')
					.append(boss == null ? "NO_CONFIRMED_EXACT_BOOK" : Integer.toString(boss.getId())).append('\n');
				if (boss == null) { continue; }
				final var roster = bossRoster(boss);
				for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
				{
					final var base = raidScene(roster, size, 68100L + index);
					index = addNpcCast(out, "NPC_DRAGON_VALLEY_RAID_CAST_" + rank.getTargetType(), index, base.leftClasses(),
						base.setup().left(), roster, "raid:stock", 0, 0, rank);
				}
			}
		}
		return index;
	}

	private record RaidRecoveryAxis(TargetType shape, boolean magic, int levelBand, boolean guarded, boolean guardSource) { }

	private record NpcAllyHealAxis(int id, int rank, int sourceBand, boolean raid, boolean guardSource, boolean guardTarget) { }

	private int addNpcAllyHeals(StringBuilder out, List<NpcTemplate> ordinary, List<NpcTemplate> bosses, int index)
	{
		final var clans = new TreeMap<Integer, List<NpcTemplate>>();
		for (var npc : ordinary)
		{
			if (npc.getClans() == null) { continue; }
			for (int clan : npc.getClans()) { clans.computeIfAbsent(clan, _ -> new ArrayList<>()).add(npc); }
		}
		final var represented = new HashSet<NpcAllyHealAxis>();
		for (var source : ordinary)
		{
			final var ranks = npcAllyHealRanks(source);
			if (ranks.isEmpty() || source.getClans() == null) { continue; }
			final var target = source.getClans().stream().flatMap(clan -> clans.getOrDefault(clan, List.of()).stream())
				.filter(npc -> npc != source && npc.isClan(source.getClans()))
				.min(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - source.getLevel()))
					.thenComparingInt(NpcTemplate::getId)).orElse(null);
			if (target == null) { continue; }
			final var roster = List.of(new Npc(source.getId(), source.getLevel()), new Npc(target.getId(), target.getLevel()));
			for (var rank : ranks)
			{
				if (!represented.add(new NpcAllyHealAxis(rank.getId(), rank.getLevel(), source.getLevel() / 10, false, false, false))) { continue; }
				appendNpcAllyHealSource(out, "ORDINARY", source, target, rank);
				final var cast = NpcCast.healAlly(0, 1, rank.getId(), rank.getLevel());
				for (int size = 1; size <= 9; size++)
				{
					final var classes = new int[size];
					final var party = representativeNpcOpponents(classes, roster.getFirst(), 0, false, true);
					index = addNpcCast(out, "NPC_ALLY_HEAL_PACK", index, classes, party, roster, "ordinary", rank, List.of(), cast);
				}
			}
		}
		final var data = NpcData.getInstance();
		for (var boss : bosses)
		{
			final var roster = bossRoster(boss);
			for (int sourceSlot = 0; sourceSlot < roster.size(); sourceSlot++)
			{
				final var source = data.getTemplate(roster.get(sourceSlot).id());
				if (source.getClans() == null) { continue; }
				for (var rank : npcAllyHealRanks(source))
				{
					for (int targetSlot = 0; targetSlot < roster.size(); targetSlot++)
					{
						if (sourceSlot == targetSlot) { continue; }
						final var target = data.getTemplate(roster.get(targetSlot).id());
						if (!target.isClan(source.getClans()) || !represented.add(new NpcAllyHealAxis(rank.getId(), rank.getLevel(),
							source.getLevel() / 10, true, sourceSlot > 0, targetSlot > 0))) { continue; }
						appendNpcAllyHealSource(out, "RAID", source, target, rank);
						final var cast = NpcCast.healAlly(sourceSlot, targetSlot, rank.getId(), rank.getLevel());
						for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
						{
							final var party = raidScene(roster, size, 68100L + index);
							index = addNpcCast(out, "NPC_ALLY_HEAL_RAID", index, party.leftClasses(), party.setup().left(),
								roster, "raid:stock", rank, List.of(), cast);
						}
					}
				}
			}
		}
		return index;
	}

	private static List<Skill> npcAllyHealRanks(NpcTemplate source)
	{
		return source.getAISkills(org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope.HEAL).stream()
			.filter(rank -> rank.getTargetType() == TargetType.ONE && !rank.hasNegativeEffect() && AcademyNpcScenario068.supported(rank))
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}

	private static void appendNpcAllyHealSource(StringBuilder out, String domain, NpcTemplate source, NpcTemplate target, Skill rank)
	{
		out.append("NPC_ALLY_HEAL_SOURCE\t").append(domain).append('\t').append(source.getId()).append('\t').append(target.getId())
			.append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\n');
	}

	private static void appendEscalatingBleedLinks(StringBuilder out)
	{
		final var skills = SkillData.getInstance();
		for (int id : List.of(AcademyNpcScenario068.DEADLY_BLEED, 6825, AcademyNpcScenario068.DRAINING_BLEED, 6890))
		{
			for (int level = 1; level <= skills.getMaxLevel(id); level++)
			{
				final var child = AcademyNpcScenario068.bleedSuccessor(skills.getExactSkill(id, level));
				if (child != null)
				{
					out.append("NPC_ESCALATING_BLEED_LINK\t").append(id).append('\t').append(level).append('\t')
						.append(child.getId()).append('\t').append(child.getLevel()).append("\tNATURAL_END\n");
				}
			}
		}
		if (!AcademyActors.combatNpcAvailable(25729))
		{ out.append("NPC_ESCALATING_BLEED_SOURCE\t6890\t1\t25729\tSTOCK_SOURCE_UNAVAILABLE\n"); }
	}

	private int addPeriodicRaidWaves(StringBuilder out, List<NpcTemplate> bosses, int index, boolean alternate)
	{
		final var skills = SkillData.getInstance();
		final var data = NpcData.getInstance();
		final int[] earlierLoss = { 0, 20, 100, 100 };
		final int firstBoss = EpidosRaidWave.bossIds()[0];
		for (var boss : bosses)
		{
			final int markerId = EpidosRaidWave.bookMarker(boss.getId());
			if (markerId == 0) { continue; }
			final int variant = boss.getId() - firstBoss;
			if (alternate && variant % 2 != 0) { continue; }
			final var marker = skills.getExactSkill(markerId, 1);
			final var minion = data.getTemplate(EpidosRaidWave.minionId(boss.getId()));
			if (marker == null || !marker.isPassive() || boss.getSkills().get(markerId) != marker
				|| minion == null || !minion.isType("Monster") || !minion.isTargetable() || minion.isUndying()) { continue; }
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final int branch = (variant + size - AcademyScenarioSpec.MIN_RAID_PARTY) % earlierLoss.length;
				final boolean rollsThrough = branch != earlierLoss.length - 1;
				final int startingHp = 1000 - earlierLoss[branch];
				final long firstSeed = 680680000L + 128L * index;
				final long seed = java.util.stream.LongStream.range(firstSeed, firstSeed + 128)
					.filter(candidate -> EpidosRaidWave.takesSample(new java.util.SplittableRandom(candidate).nextInt(1000)) == rollsThrough)
					.findFirst().orElseThrow();
				final var roster = new ArrayList<>(bossRoster(boss));
				roster.set(0, new Npc(boss.getId(), boss.getLevel(), startingHp));
				final var base = raidScene(roster, size, seed);
				final int[] classes = base.leftClasses().clone();
				final List<Status> preparation;
				if (alternate)
				{
					final var roles = variant == 0
						? List.of(PlayerClass.SHILLIEN_TEMPLAR, PlayerClass.EVA_SAINT, PlayerClass.STORM_SCREAMER, PlayerClass.MOONLIGHT_SENTINEL)
						: List.of(PlayerClass.PHOENIX_KNIGHT, PlayerClass.SHILLIEN_SAINT, PlayerClass.ARCHMAGE, PlayerClass.GHOST_SENTINEL);
					for (int slot = 0; slot < roles.size(); slot++)
					{ classes[slot] = roleAt(roles.get(slot), base.setup().left().get(slot).level()); }
					preparation = List.of(new Status(0, 0, 110, 2, true));
				}
				else { preparation = List.of(); }
				final var recipe = new Recipe(arena, classes, new int[0], base.level(), roster.size(), seed, base.loadout(), 20,
					false, seed, new AcademyScenarioSpec(base.setup().left(), List.of(), roster, "raid:stock", preparation, new NpcCast(0, 0, markerId, 1)));
				final int clazz = classes[0];
				final String objective = AcademyObjectivePlan.id("n-1", clazz, base.level(), base.level(), markerId, 1, markerId, 1,
					RAID_OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz))) + "@t" + size + roster.size();
				out.append("RAID_PERIODIC_WAVE_PROVIDER\t").append(index).append('\t').append(boss.getId()).append('\t')
					.append(minion.getId()).append('\t').append(startingHp).append('\t').append(rollsThrough).append('\t').append(size).append('\n');
				add(out, alternate ? "RAID_PERIODIC_WAVE_COMPOSITION" : "RAID_PERIODIC_WAVE",
					new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addSummonThreatScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<NpcTemplate> ordinary, int index)
	{
		final var rank = SkillData.getInstance().getExactSkill(AttackableAI.SEARCHING_MASTER, 1);
		if (rank == null || !rank.isPassive()) { return index; }
		final var eligible = ordinary.stream().filter(npc -> npc.getSkills().get(rank.getId()) == rank && !npc.isAggressive() && npc.getExp() > 0)
			.toList();
		if (eligible.isEmpty()) { return index; }
		final var providers = AcademyEncounterProfiles068.select(out, "SUMMON_OWNER_THREAT", eligible, false);
		final var control = ordinary.stream().filter(npc -> !npc.getSkills().containsKey(rank.getId()) && !npc.isAggressive()
			&& npc.getLevel() == providers.getFirst().getLevel()).findFirst().orElse(null);
		for (boolean pet : List.of(true, false))
		{
			for (int size = 1; size <= 9; size++)
			{
				final var provider = providers.get((size - 1) % providers.size());
				index = addSummonThreat(out, curriculum, index, provider, size, pet, "ordinary", false);
			}
			for (boolean red : List.of(false, true))
			{
				final var settings = red ? ChampionMonstersConfig.RED : ChampionMonstersConfig.BLUE;
				final boolean enabled = red ? ChampionMonstersConfig.CHAMPION_ENABLE : ChampionMonstersConfig.BLUE_CHAMPION_ENABLE;
				final var champion = providers.stream().filter(npc -> settings != null && ChampionSelectionPolicy.eligible(
					true, false, false, false, false, npc.getLevel(), 1, enabled, settings.minimumLevel(), settings.maximumLevel(), settings.instances()))
					.findFirst().orElse(null);
				if (champion != null)
				{ index = addSummonThreat(out, curriculum, index, champion, 3, pet, red ? "red" : "blue", false); }
			}
			if (control != null) { index = addSummonThreat(out, curriculum, index, control, 1, pet, "ordinary", true); }
		}
		return index;
	}

	private int addSummonThreat(StringBuilder out, AcademySkillCurriculum curriculum, int index, NpcTemplate provider,
		int size, boolean pet, String encounter, boolean control)
	{
		final int level = Math.min(85, provider.getLevel() + 1);
		final int[] classes = new int[size];
		classes[0] = roleAt(pet ? PlayerClass.PHOENIX_KNIGHT : PlayerClass.ARCANA_LORD, level);
		final AcademyScenarioSpec.Link link;
		if (pet)
		{
			final int controlItem = 9882;
			final var data = PetDataTable.getInstance().getPetDataByItemId(controlItem);
			if (data == null || !PhantomNativePetRolePolicy.combatPet(data.getNpcId())
				|| data.getPetLevelData(level - 3) == null) { return index; }
			link = new AcademyScenarioSpec.Link(true, controlItem, level - 3);
		}
		else
		{
			final var call = curriculum.ordinaryBook(classes[0], level).stream().filter(skill -> skill.getId() == 1276)
				.max(Comparator.comparingInt(Skill::getLevel)).orElse(null);
			if (call == null) { return index; }
			link = new AcademyScenarioSpec.Link(false, call.getId(), call.getLevel());
		}
		final var actors = new ArrayList<Actor>();
		actors.add(new Actor(level, "ordinary", null, new BeastShots(link, Shot.NONE, 0, 0, false)));
		for (int slot = 1; slot < size; slot++)
		{
			final int allyLevel = level - slot;
			classes[slot] = roleAt(RAID_ROLES.get(slot), allyLevel);
			actors.add(new Actor(allyLevel, slot % 2 == 0 ? "budget" : "ordinary"));
		}
		final long seed = 68100L + index;
		final var npcs = new ArrayList<Npc>();
		npcs.add(new Npc(provider.getId(), provider.getLevel()));
		if (size > 1 && encounter.equals("ordinary")) { npcs.add(near(provider.getLevel() - 4)); }
		final int marker = AttackableAI.SEARCHING_MASTER;
		final var setup = new AcademyScenarioSpec(actors, List.of(), npcs, encounter, List.of(), new NpcCast(0, 0, marker, 1));
		final var recipe = new Recipe(arena, classes, new int[0], level, npcs.size(), seed, "ordinary",
			AcademySummonThreat068.SECONDS, false, seed, setup);
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, marker, 1, marker, 1,
			AcademyNpcScenario068.OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0])))
			+ "@" + npcDomain(encounter) + size + npcs.size();
		final String axis = control ? "CONTROL" : encounter.toUpperCase(java.util.Locale.ROOT);
		add(out, "SUMMON_OWNER_THREAT_" + axis + (pet ? "_PET" : "_SERVITOR"),
			new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addRaidRecoveryScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var axes = new HashSet<RaidRecoveryAxis>();
		for (var boss : bosses.stream().sorted(Comparator.comparingInt(NpcTemplate::getLevel).thenComparingInt(NpcTemplate::getId)).toList())
		{
			final var roster = bossRoster(boss);
			for (int source = 0; source < roster.size(); source++)
			{
				final var npc = NpcData.getInstance().getTemplate(roster.get(source).id());
				for (var rank : npc.getSkills().values().stream().filter(AcademyNpcScenario068::supportsRaidRecovery)
					.filter(skill -> skill.getId() != AcademyNpcScenario068.BLOOD_SPURT && !AcademyNpcScenario068.restoredRaidStatus(skill)
						&& !AcademyNpcScenario068.BLEED_OPENERS.contains(skill.getId())
						&& !AcademyNpcScenario068.DRAGON_VALLEY_RAID_RANKS.contains(skill.getId())
						&& !AcademyNpcScenario068.undyingDebuff(skill) && !AcademyNpcScenario068.undyingPressure(skill)
						&& !AcademyNpcScenario068.restoredNpcControl(skill) && !AcademyNpcScenario068.restoredNpcStrike(skill)
						&& !AcademyNpcScenario068.restoredControlChain(skill) && skill.getId() != AcademyNpcScenario068.EMP_SHOCK
						&& !AcademyNpcScenario068.UNDYING_AREA_RANKS.contains(skill.getId()) && skill.getId() != AcademyNpcScenario068.MIST_OF_OBLIVION)
					.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList())
				{
					final var axis = new RaidRecoveryAxis(rank.getTargetType(), rank.isMagic(), npc.getLevel() / 15, roster.size() > 1, source > 0);
					if (!axes.add(axis)) { continue; }
					for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
					{
						final long seed = 68100L + index;
						final var raid = raidScene(roster, size, seed);
						final int clazz = raid.leftClasses()[0], level = raid.level();
						final var cast = new NpcCast(source, source % 3, rank.getId(), rank.getLevel(), null, false, false, true);
						final var recipe = new Recipe(arena, raid.leftClasses(), new int[0], level, roster.size(), seed, raid.loadout(), 16,
							false, seed, new AcademyScenarioSpec(raid.setup().left(), List.of(), roster, "raid:stock", List.of(), cast));
						final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, rank.getId(), rank.getLevel(),
							rank.getId(), rank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE,
							AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz))) + "@t" + size + roster.size();
						final String role = source > 0 ? "GUARD" : roster.size() > 1 ? "GUARDED" : "UNGUARDED";
						out.append("RAID_RECOVERY_SCENE\t").append(index).append('\t').append(role).append('\t').append(size)
							.append('\t').append(npc.getId()).append('\t').append(npc.getLevel()).append('\t').append(rank.getId())
							.append('\t').append(rank.getLevel()).append('\t').append(rank.getTargetType()).append('\t').append(rank.isMagic()).append('\n');
						add(out, "RAID_RECOVERY_" + role, new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
					}
				}
			}
		}
		return index;
	}

	private int addMushroomScenes(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		final var mushroom = data.getTemplate(LizardmenMushroom.NPC);
		final var scout = data.getTemplate(LizardmenMushroom.SCOUT);
		final var magician = data.getTemplate(LizardmenMushroom.MAGICIAN);
		if (mushroom == null || scout == null || magician == null) { return index; }
		final var marker = mushroom.getSkills().get(LizardmenMushroom.PRESENTATION_ID);
		final var shock = mushroom.getSkills().get(LizardmenMushroom.SHOCK_ID);
		if (marker == null || marker.getLevel() != LizardmenMushroom.RANK || shock == null || shock.getLevel() != LizardmenMushroom.RANK
			|| !AcademyMechanics.safeForPrivateDispatch(shock)) { return index; }
		for (int group : List.of(2, 4))
		{
			final var monsters = new ArrayList<Npc>();
			monsters.add(new Npc(mushroom.getId(), mushroom.getLevel()));
			for (int member = 0; member < group; member++)
			{
				final var template = member % 2 == 0 ? scout : magician;
				monsters.add(new Npc(template.getId(), template.getLevel()));
			}
			for (int size = 1; size <= 9; size++)
			{
				final long seed = 68100L + index;
				final int[] classes = new int[size];
				final var allies = new ArrayList<Actor>();
				final int leadLevel = 78;
				classes[0] = roleAt(PlayerClass.CARDINAL, leadLevel);
				final var triggerGear = new Gear(List.of(new Piece(1, 0)), List.of(), Shot.NONE, 0);
				allies.add(new Actor(leadLevel, "ordinary", triggerGear));
				for (int slot = 1; slot < size; slot++)
				{
					final int level = 79 + slot % 6;
					classes[slot] = roleAt(RAID_ROLES.get(slot == 1 ? 0 : slot), level);
					allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
				}
				final var cast = new NpcCast(0, 0, marker.getId(), marker.getLevel());
				final var recipe = new Recipe(arena, classes, new int[0], leadLevel, monsters.size(), seed, "ordinary", 16, false, seed,
					new AcademyScenarioSpec(allies, List.of(), monsters, "ordinary", List.of(), cast));
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], leadLevel, leadLevel, marker.getId(), marker.getLevel(),
					marker.getId(), marker.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.SWORD) + "@o" + size + monsters.size();
				add(out, size == 1 ? "FIELD_LURE_SOLO" : "FIELD_LURE_PARTY", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addFieldSupportScenes(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		final var scout = data.getTemplate(LizardmenMushroom.SCOUT);
		final var caster = data.getTemplate(LizardmenFieldSupport.CASTER);
		if (scout == null || caster == null || !caster.isType("Folk")) { return index; }
		for (var route : LizardmenFieldSupport.values())
		{
			final var trigger = data.getTemplate(route.trigger());
			final var rank = route.cast().getSkill();
			if (trigger == null || LizardmenFieldSupport.route(route.trigger(), rank) != route || !AcademyMechanics.safeForPrivateDispatch(rank))
			{ continue; }
			final boolean frog = route == LizardmenFieldSupport.RAINBOW_FROG;
			for (var weapon : frog ? List.of(WeaponType.BOW, WeaponType.SWORD) : List.of(WeaponType.SWORD))
			{
				final String profile = route.name() + (frog ? "_" + weapon.name() : "");
				final var opponents = List.of(new Npc(trigger.getId(), trigger.getLevel()), new Npc(scout.getId(), scout.getLevel()));
				index = addFieldSupportProfile(out, index, "FIELD_SUPPORT_" + profile, opponents,
					NpcCast.fieldSupport(rank.getId(), rank.getLevel()), weapon, frog ? PlayerClass.SAGITTARIUS : PlayerClass.CARDINAL);
			}
		}
		return index;
	}

	private int addLegendFocus(StringBuilder out, int index)
	{
		final var rank = LegendOrcFocus.skill();
		final var source = NpcData.getInstance().getTemplate(LegendOrcFocus.SOURCE);
		final var follower = NpcData.getInstance().getTemplate(22706);
		final var commander = NpcData.getInstance().getTemplate(22707);
		if (rank == null || source == null || !source.isType("Folk") || source.getSkills().get(rank.getId()) != rank
			|| follower == null || commander == null || !AcademyMechanics.safeForPrivateDispatch(rank)) { return index; }
		final var first = new Npc(follower.getId(), follower.getLevel());
		final var second = new Npc(commander.getId(), commander.getLevel());
		final var cast = NpcCast.fieldSupport(rank.getId(), rank.getLevel());
		for (var weapons : List.of(WeaponType.SWORD, WeaponType.BOW))
		{
			final var role = weapons == WeaponType.BOW ? PlayerClass.SAGITTARIUS : PlayerClass.PHOENIX_KNIGHT;
			index = addFieldSupportProfile(out, index, "LEGEND_ORC_FOCUS_SINGLE_" + weapons, List.of(first), cast, weapons, role);
			index = addFieldSupportProfile(out, index, "LEGEND_ORC_FOCUS_PACK_" + weapons, List.of(first, second), cast, weapons, role);
		}
		return index;
	}

	private int addPailakaCastleSupport(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		final var enemies = AcademyPailakaSupport068.OPPONENTS.stream().map(data::getTemplate).toList();
		if (enemies.stream().anyMatch(npc -> npc == null || !npc.isType("Monster"))) { return index; }
		final var roster = enemies.stream().map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
		for (int id : List.of(PailakaCastleSupport.RAPID_SHOT, 5970, 5971, 5972, 5973))
		{
			final var source = data.getTemplate(AcademyPailakaSupport068.source(id));
			final var skill = source == null ? null : source.getSkills().get(id);
			if (source == null || !source.isType("QuestGuard") || skill == null || !AcademyPailakaSupport068.rank(id, skill.getLevel())
				|| !AcademyMechanics.safeForPrivateDispatch(skill)) { continue; }
			for (var opponents : List.of(roster.subList(0, 1), roster.subList(1, 3)))
			{
				for (int size = 2; size <= 9; size++)
				{
					final int[] classes = new int[size];
					final var allies = new ArrayList<Actor>(size);
					for (int slot = 0; slot < size; slot++)
					{
						final int level = 80 + (slot + size) % 6;
						classes[slot] = roleAt(RAID_ROLES.get((slot + size - 2) % RAID_ROLES.size()), level);
						allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final int level = allies.getFirst().level();
					final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
					final long seed = 68100L + index;
					final var recipe = new Recipe(arena, classes, new int[0], level, opponents.size(), seed, "ordinary",
						AcademyPailakaSupport068.SECONDS, false, seed, new AcademyScenarioSpec(allies, List.of(), opponents,
							AcademyPailakaSupport068.ENCOUNTER, List.of(), NpcCast.fieldSupport(id, skill.getLevel())));
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, id, skill.getLevel(), id, skill.getLevel(),
						AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + opponents.size();
					add(out, "PAILAKA_CASTLE_" + (opponents.size() == 1 ? "SINGLE" : "PACK"), new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addBeastFeeding(StringBuilder out, int index)
	{
		final var young = BeastFarmSpice.YOUNG.stream().map(NpcData.getInstance()::getTemplate).toList();
		if (young.stream().anyMatch(npc -> npc == null || !npc.isType("FeedableBeast"))) { return index; }
		final var beasts = young.stream().map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
		for (int itemId = BeastFarmSpice.FIRST_ITEM; itemId <= BeastFarmSpice.LAST_ITEM; itemId++)
		{
			if (!(ItemData.getInstance().getTemplate(itemId) instanceof EtcItem item)) { continue; }
			final var rank = BeastFarmSpice.rank(item);
			if (rank == null) { continue; }
			for (int size = 1; size <= 9; size++)
			{
				for (int count : List.of(1, 2))
				{
					final int offset = (itemId - BeastFarmSpice.FIRST_ITEM + size + count) % beasts.size();
					final var opponents = count == 1 ? List.of(beasts.get(offset)) : List.of(beasts.get(offset), beasts.get((offset + 2) % beasts.size()));
					final int[] classes = new int[size];
					final var allies = new ArrayList<Actor>(size);
					for (int slot = 0; slot < size; slot++)
					{
						final int level = 79 + (slot + offset + size) % 7;
						classes[slot] = roleAt(RAID_ROLES.get((slot + offset) % RAID_ROLES.size()), level);
						allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final int level = allies.getFirst().level();
					final long seed = 68100L + index;
					final var recipe = new Recipe(arena, classes, new int[0], level, count, seed, "ordinary", AcademyBeastFeeding068.SECONDS,
						false, seed, new AcademyScenarioSpec(allies, List.of(), opponents, AcademyBeastFeeding068.ENCOUNTER, List.of()));
					final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(),
						rank.getId(), rank.getLevel(), 22, weapon) + "@o" + size + count + "+" + itemId;
					add(out, count == 1 ? "BEAST_SPICE_SINGLE" : "BEAST_SPICE_PACK", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addZoneEfficacy(StringBuilder out, int index)
	{
		for (int zone : SeedOfAnnihilationEfficacy.ZONES)
		{
			final var stock = org.l2jmobius.gameserver.managers.ZoneManager.getInstance().getZoneById(zone,
				org.l2jmobius.gameserver.model.zone.type.EffectZone.class);
			final var local = AcademyZoneEfficacy068.opponents(zone).stream().map(NpcData.getInstance()::getTemplate).toList();
			if (stock == null || !stock.isEnabled() || local.stream().anyMatch(npc -> npc == null || !npc.isType("Monster"))) { continue; }
			final var foes = local.stream().map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
			for (int id : SeedOfAnnihilationEfficacy.SKILLS)
			{
				final var rank = SkillData.getInstance().getExactSkill(id, 1);
				if (rank == null || !AcademyMechanics.safeForPrivateDispatch(rank)) { continue; }
				final PlayerClass role = id == 6442 ? PlayerClass.ARCHMAGE : id == 6443 ? PlayerClass.DUELIST : PlayerClass.SAGITTARIUS;
				for (int size = 1; size <= 9; size++)
				{
					for (var opponents : List.of(List.of(foes.getFirst()), foes))
					{
						final boolean full = size == 1 || opponents.size() == 1;
						final int[] classes = new int[size];
						final var allies = new ArrayList<Actor>(size);
						for (int slot = 0; slot < size; slot++)
						{
							final int level = 80 + (slot + size + id) % 6;
							classes[slot] = roleAt(slot == 0 ? role : RAID_ROLES.get(slot), level);
							allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
						}
						final int level = allies.getFirst().level();
						final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
						final long seed = 68100L + index;
						final var recipe = new Recipe(arena, classes, new int[0], level, opponents.size(), seed, "ordinary", AcademyZoneEfficacy068.SECONDS,
							false, seed, new AcademyScenarioSpec(allies, List.of(), opponents, AcademyZoneEfficacy068.encounter(zone, full), List.of()));
						final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, id, 1, id, 1,
							AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + opponents.size();
						add(out, full ? "ZONE_EFFICACY_FULL" : "ZONE_EFFICACY_PARTIAL", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
					}
				}
			}
		}
		return index;
	}

	private int addFixedZones(StringBuilder out, int index, List<AcademyFixedZone068.Source> sources, String axis)
	{
		for (var source : sources)
		{
			final var zone = source.zone();
			final var skill = source.skillDefinition();
			if (zone == null || skill == null || !AcademyMechanics.safeForPrivateDispatch(skill)) { continue; }
			final var diseaseSource = source.diseaseNpc() == 0 ? null : NpcData.getInstance().getTemplate(source.diseaseNpc());
			if (source.diseaseNpc() != 0 && (diseaseSource == null || !diseaseSource.isType("Monster"))) { continue; }
			final var first = diseaseSource == null ? near(source.level() - 1) : new Npc(diseaseSource.getId(), diseaseSource.getLevel());
			final var second = near(source.level() + 1);
			out.append("ZONE_FIXED_SOURCE\t").append(zone.getId()).append('\t').append(source.name()).append('\t').append(source.skill())
				.append('\t').append(source.rank()).append('\t').append(source.effect()).append('\t').append(source.diseaseNpc()).append('\n');
			for (int size = 1; size <= 9; size++)
			{
				for (var foes : List.of(List.of(first), List.of(first, second)))
				{
					final boolean full = size == 1 || foes.size() == 1;
					final var allies = new ArrayList<Actor>(size);
					final int[] classes = new int[size];
					for (int slot = 0; slot < size; slot++)
					{
						final int level = Math.min(85, source.level() - 3 + (slot + size) % 6);
						final var role = slot != 0 ? RAID_ROLES.get(slot)
							: foes.size() == 1 ? PlayerClass.SAGITTARIUS : PlayerClass.PHOENIX_KNIGHT;
						classes[slot] = roleAt(role, level);
						allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final int level = allies.getFirst().level();
					final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
					final long seed = 68100L + index;
					final var setup = new AcademyScenarioSpec(allies, List.of(), foes, source.encounter(full), List.of());
					final var recipe = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
						AcademyFixedZone068.SECONDS, false, seed, setup);
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, source.skill(), source.rank(), source.skill(),
						source.rank(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + foes.size();
					add(out, axis + (full ? "_FULL" : "_PARTIAL"), new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addDesertHeat(StringBuilder out, int index)
	{
		final String day = AcademyFixedZone068.heatEncounter(true, false);
		final var source = AcademyFixedZone068.source(day);
		final int remedy = AcademyFixedZone068.CARAVAN_REMEDY;
		final int protection = AcademyFixedZone068.HEAT_PROTECTION;
		final var protectiveRank = SkillData.getInstance().getExactSkill(protection, 1);
		final var item = ItemData.getInstance().getTemplate(remedy);
		if (source.zone() == null || source.skillDefinition() == null || protectiveRank == null
			|| !(item instanceof EtcItem potion) || potion.isForNpc() || !"ItemSkills".equals(potion.getHandlerName())
			|| Arrays.stream(potion.getSkills()).noneMatch(holder -> holder != null && holder.getSkill() == protectiveRank)) { return index; }
		final var first = near(78);
		final var second = near(81);
		for (int size = 1; size <= 9; size++)
		{
			final int[] classes = new int[size];
			final var actors = new ArrayList<Actor>(size);
			for (int slot = 0; slot < size; slot++)
			{
				final int level = 77 + (size + slot) % 9;
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				actors.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
			}
			final int level = actors.getFirst().level();
			final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
			for (var foes : List.of(List.of(first), List.of(first, second)))
			{
				final boolean full = size == 1 || foes.size() == 1;
				for (String state : List.of("DAY", "REMEDY", "NIGHT"))
				{
					final var statuses = state.equals("REMEDY") ? List.of(new Status(0, 0, protection, 1, true, false, remedy)) : List.<Status>of();
					final String encounter = AcademyFixedZone068.heatEncounter(full, state.equals("NIGHT"));
					final long seed = 68100L + index;
					final var setup = new AcademyScenarioSpec(actors, List.of(), foes, encounter, statuses);
					final var recipe = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
						AcademyFixedZone068.SECONDS, false, seed, setup);
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, source.skill(), source.rank(), source.skill(),
						source.rank(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + foes.size();
					add(out, "DESERT_HEAT_" + state, new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addSwampNpcZones(StringBuilder out, int index)
	{
		final var zone = AcademySwampNpcZone068.stock();
		if (zone == null) { return index; }
		final var monsters = org.l2jmobius.gameserver.model.zone.type.EffectZone.SWAMP_MONSTERS.stream().map(NpcData.getInstance()::getTemplate)
			.filter(npc -> npc != null && npc.isType("Monster")).map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
		if (monsters.size() != org.l2jmobius.gameserver.model.zone.type.EffectZone.SWAMP_MONSTERS.size()) { return index; }
		org.l2jmobius.gameserver.managers.ZoneManager.getInstance().getAllZones(org.l2jmobius.gameserver.model.zone.type.EffectZone.class).stream()
			.filter(source -> source.isEnabled() && source.isSwampNpcSource()).sorted(Comparator.comparingInt(source -> source.getId()))
			.forEach(source -> out.append("SWAMP_NPC_ZONE_SOURCE\t").append(source.getId()).append('\t').append(source.getName())
				.append("\t4644:2,4645:3,4647:3\t").append(source.getChance()).append('\n'));
		final var ranks = new TreeMap<>(zone.configuredRanks());
		for (var entry : ranks.entrySet())
		{
			final int id = entry.getKey(), rank = entry.getValue();
			final var skill = SkillData.getInstance().getExactSkill(id, rank);
			if (skill == null || !AcademyMechanics.safeForPrivateDispatch(skill)) { continue; }
			for (int size = 1; size <= 9; size++)
			{
				final var actors = new ArrayList<Actor>(size);
				final int[] classes = new int[size];
				for (int slot = 0; slot < size; slot++)
				{
					final int level = 65 + (size + slot + id) % 10;
					classes[slot] = roleAt(RAID_ROLES.get(slot), level);
					actors.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
				}
				final int leader = (size + id) % monsters.size();
				final var first = monsters.get(leader);
				final var pack = List.of(first, monsters.get((leader + 1) % monsters.size()), monsters.get((leader + 2) % monsters.size()));
				for (var foes : List.of(List.of(first), pack))
				{
					final boolean full = foes.size() == 1 || size % 2 == 0;
					final long seed = 68100L + index;
					final int level = actors.getFirst().level();
					final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
					final var setup = new AcademyScenarioSpec(actors, List.of(), foes, AcademySwampNpcZone068.encounter(full), List.of());
					final var recipe = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
						AcademySwampNpcZone068.SECONDS, false, seed, setup);
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, id, rank, id, rank,
						AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + foes.size();
					add(out, full ? "SWAMP_NPC_ZONE_FULL" : "SWAMP_NPC_ZONE_PARTIAL",
						new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addRaidVictoryZone(StringBuilder out, int index)
	{
		final var zone = AcademyRaidVictoryZone068.stock();
		final var stock = NpcData.getInstance().getTemplate(org.l2jmobius.gameserver.model.zone.type.ShyeedVictoryZone.BOSS);
		final int id = org.l2jmobius.gameserver.model.zone.type.ShyeedVictoryZone.SKILL;
		final var effect = SkillData.getInstance().getExactSkill(id, 1);
		if (zone == null || stock == null || !stock.isType("RaidBoss") || effect == null || !AcademyMechanics.safeForPrivateDispatch(effect)) { return index; }
		final var npcs = new ArrayList<>(bossRoster(stock));
		if (npcs.isEmpty()) { return index; }
		npcs.set(0, new Npc(stock.getId(), stock.getLevel(), 1));
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			final var allies = new ArrayList<Actor>(size);
			final int[] classes = new int[size];
			for (int slot = 0; slot < size; slot++)
			{
				final int level = 82 + (slot + size) % 4;
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
			}
			final int level = allies.getFirst().level();
			final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
			final long seed = 68100L + index;
			final var setup = new AcademyScenarioSpec(allies, List.of(), npcs, "raid:stock", List.of(), new NpcCast(0, 0, id, 1));
			final var recipe = new Recipe(arena, classes, new int[0], level, npcs.size(), seed, "ordinary",
				AcademyRaidVictoryZone068.SECONDS, false, seed, setup);
			final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, id, 1, id, 1, AcademyNpcScenario068.OPENING_DISTANCE, weapon)
				+ "@t" + size + npcs.size();
			add(out, "RAID_VICTORY_ZONE", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		}
		return index;
	}

	private int addNaiaSporeZone(StringBuilder out, int index)
	{
		final var zone = AcademyNaiaSporeZone068.stock();
		final var elpy = NpcData.getInstance().getTemplate(NaiaSporeChallenge.ELPY);
		final var spore = NpcData.getInstance().getTemplate(NaiaSporeChallenge.BASIC_SPORE);
		final var rank = SkillData.getInstance().getExactSkill(NaiaSporeChallenge.SKILL, NaiaSporeChallenge.RANK);
		if (zone == null || elpy == null || spore == null || !elpy.isType("Monster") || !spore.isType("Monster")
			|| rank == null || !AcademyMechanics.safeForPrivateDispatch(rank)) { return index; }
		out.append("ZONE_DEFEAT_PHASE\t").append(zone.getId()).append('\t').append(rank.getId()).append('\t').append(rank.getLevel())
			.append('\t').append(elpy.getId()).append('\t').append(spore.getId()).append('\t').append(NaiaSporeChallenge.FIRST_WAVE).append('\n');
		// Keep the party fixture seeds when applying the stock room admission rule.
		final long seedBase = 68500L + index + 2;
		final int first = index;
		for (int size = AcademyNaiaSporeZone068.MIN_PARTY; size <= 9; size++)
		{
			final var allies = new ArrayList<Actor>(size);
			final int[] classes = new int[size];
			for (int slot = 0; slot < size; slot++)
			{
				final int level = 80 + (size + slot) % 6;
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
			}
			final int level = allies.getFirst().level();
			final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
			for (int count : List.of(1, 3))
			{
				final var npcs = new ArrayList<Npc>();
				npcs.add(new Npc(elpy.getId(), elpy.getLevel(), 100));
				npcs.addAll(java.util.Collections.nCopies(count, new Npc(spore.getId(), spore.getLevel())));
				final var setup = new AcademyScenarioSpec(allies, List.of(), npcs, "ordinary", List.of(),
					new NpcCast(0, 0, rank.getId(), rank.getLevel()));
				if (!AcademyNaiaSporeZone068.admits(setup)) { continue; }
				final long seed = seedBase + index - first;
				final var recipe = new Recipe(arena, classes, new int[0], level, npcs.size(), seed, "ordinary",
					AcademyNaiaSporeZone068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(),
					rank.getId(), rank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + npcs.size();
				add(out, count == 1 ? "NAIA_SPORE_ZONE_SINGLE" : "NAIA_SPORE_ZONE_PACK",
					new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addSepulcherHazards(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		final var mage = data.getTemplate(AcademySepulcherHazard068.ASTROLOGER);
		final var knight = data.getTemplate(AcademySepulcherHazard068.KNIGHT);
		if (mage == null || knight == null || !mage.isType("Monster") || !knight.isType("Monster")) { return index; }
		for (var hazard : FourSepulcherHazards.values())
		{
			final var npc = data.getTemplate(hazard.charm());
			final var rank = SkillData.getInstance().getExactSkill(hazard.skill(), hazard.rank());
			if (npc == null || !npc.isType("Monster") || rank == null || !AcademyMechanics.safeForPrivateDispatch(rank)) { continue; }
			for (String room : FourSepulcherHazards.ROOMS)
			{
				final var zone = AcademySepulcherHazard068.stock(hazard, room);
				if (zone == null) { continue; }
				out.append("SEPULCHER_HAZARD_SOURCE\t").append(room).append('\t').append(zone.getId()).append('\t').append(hazard.charm())
					.append('\t').append(hazard.skill()).append('\t').append(hazard.rank()).append('\t').append(zone.getChance()).append('\n');
			}
			final var charm = new Npc(npc.getId(), npc.getLevel(), 3);
			for (int size = FourSepulcherHazards.MIN_PARTY; size <= 9; size++)
			{
				final var allies = new ArrayList<Actor>(size);
				final int[] classes = new int[size];
				for (int slot = 0; slot < size; slot++)
				{
					final int level = 77 + (size + slot + hazard.ordinal()) % 6;
					classes[slot] = roleAt(RAID_ROLES.get(slot), level);
					allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
				}
				final int level = allies.getFirst().level();
				final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
				for (var foes : List.of(List.of(charm), List.of(charm, new Npc(mage.getId(), mage.getLevel()), new Npc(knight.getId(), knight.getLevel()))))
				{
					if (AcademySepulcherHazard068.stock(hazard, AcademySepulcherHazard068.room(hazard, size, foes.size())) == null) { continue; }
					final var setup = new AcademyScenarioSpec(allies, List.of(), foes, "ordinary", List.of(),
						new NpcCast(0, 0, hazard.skill(), hazard.rank()));
					final long seed = 68600L + index;
					final var recipe = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
						AcademySepulcherHazard068.SECONDS, false, seed, setup);
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, hazard.skill(), hazard.rank(),
						hazard.skill(), hazard.rank(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + foes.size();
					add(out, "SEPULCHER_HAZARD_" + hazard.name(), new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addBeastGrowth(StringBuilder out, int index, boolean terminal)
	{
		final var npcs = NpcData.getInstance();
		for (int stage : terminal ? List.of(3) : List.of(1, 2))
		{
			for (int spice = 0; spice < 2; spice++)
			{
				final int itemId = BeastFarmSpice.FIRST_ITEM + spice;
				if (!(ItemData.getInstance().getTemplate(itemId) instanceof EtcItem item)) { continue; }
				final var rank = BeastFarmSpice.rank(item);
				if (rank == null) { continue; }
				for (int size = 1; size <= 9; size++)
				{
					final int family = (size + stage + spice) % BeastFarmSpice.YOUNG.size();
					final int young = BeastFarmSpice.YOUNG.get(family);
					final var grown = npcs.getTemplate(young + 2 * stage - 1 + spice);
					final var nearby = npcs.getTemplate(BeastFarmSpice.YOUNG.get((family + 1) % BeastFarmSpice.YOUNG.size()));
					if (grown == null || nearby == null || !grown.isType("FeedableBeast") || !nearby.isType("FeedableBeast")
						|| BeastFarmSpice.stage(grown.getId()) != stage) { continue; }
					final var classes = new int[size];
					final var allies = new ArrayList<Actor>(size);
					for (int slot = 0; slot < size; slot++)
					{
						final int level = 79 + (size + slot + spice) % 7;
						classes[slot] = roleAt(RAID_ROLES.get(slot), level);
						allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final var beast = new Npc(grown.getId(), grown.getLevel());
					final var foes = (spice + size) % 2 == 0 ? List.of(beast) : List.of(beast, new Npc(nearby.getId(), nearby.getLevel()));
					final int level = allies.getFirst().level();
					final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
					final var routes = terminal ? List.of(AcademyBeastFeeding068.TERMINAL) : size >= 2 && spice == (size + stage) % 2
						? List.of(AcademyBeastFeeding068.GROWN, AcademyBeastFeeding068.OTHER_FEEDER) : List.of(AcademyBeastFeeding068.GROWN);
					for (String route : routes)
					{
						final long seed = 68700L + index;
						final var setup = new AcademyScenarioSpec(allies, List.of(), foes, route, List.of());
						final var recipe = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
							AcademyBeastFeeding068.SECONDS, false, seed, setup);
						final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(),
							rank.getId(), rank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + foes.size() + "+" + itemId;
						final String axis = terminal ? "BEAST_SPICE_TERMINAL"
							: route.equals(AcademyBeastFeeding068.GROWN) ? "BEAST_SPICE_GROWN" : "BEAST_SPICE_OTHER_FEEDER";
						add(out, axis,
							new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
					}
				}
			}
		}
		return index;
	}

	private int addSilenosSpears(StringBuilder out, int index)
	{
		final var monsters = AcademyPailakaSilenos068.OPPONENTS.stream().map(NpcData.getInstance()::getTemplate)
			.filter(npc -> npc != null && npc.isType("Monster")).map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
		if (monsters.size() != AcademyPailakaSilenos068.OPPONENTS.size()) { return index; }
		for (int spear : AcademyPailakaSilenos068.WEAPONS)
		{
			final int rank = AcademyPailakaSilenos068.stormRank(spear);
			final var storm = SkillData.getInstance().getExactSkill(AcademyPailakaSilenos068.STORM, rank);
			final var weapon = ItemData.getInstance().getTemplate(spear);
			if (storm == null || !(weapon instanceof Weapon w) || w.getItemType() != WeaponType.POLE
				|| Arrays.stream(w.getSkills()).noneMatch(holder -> holder != null && holder.getSkillId() == storm.getId()
					&& holder.getSkillLevel() == storm.getLevel())) { continue; }
			for (int level = AcademyPailakaSilenos068.MIN_LEVEL; level <= AcademyPailakaSilenos068.MAX_LEVEL; level++)
			{
				for (var foes : List.of(List.of(monsters.getLast()), monsters))
				{
					final var role = foes.size() == 1 ? PlayerClass.TITAN : PlayerClass.DREADNOUGHT;
					final int profession = roleAt(role, level);
					final long seed = 68100L + index;
					final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")), List.of(), foes,
						AcademyPailakaSilenos068.encounter(spear), List.of());
					final var recipe = new Recipe(arena, new int[] { profession }, new int[0], level, foes.size(), seed, "ordinary",
						AcademyPailakaSilenos068.SECONDS, false, seed, setup);
					final String objective = AcademyObjectivePlan.id("n-1", profession, level, level, storm.getId(), rank, storm.getId(), rank,
						AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.POLE) + "@o1" + foes.size();
					add(out, foes.size() == 1 ? "SILENOS_SPEAR_SINGLE" : "SILENOS_SPEAR_PACK",
						new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addKillSupportScenes(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		final var scout = data.getTemplate(LizardmenMushroom.SCOUT);
		final var caster = data.getTemplate(LizardmenFieldSupport.CASTER);
		if (scout == null || caster == null || !caster.isType("Folk")) { return index; }
		final var covered = new HashSet<Skill>();
		final var opponents = List.of(new Npc(scout.getId(), scout.getLevel(), 1), new Npc(scout.getId(), scout.getLevel()));
		final var control = SkillData.getInstance().getExactSkill(6631, 1);
		for (var preset : LizardmenKillSupport.Preset.values())
		{
			final var attempts = preset.attempts().stream().map(SkillHolder::getSkill).toList();
			if (attempts.stream().anyMatch(rank -> !LizardmenKillSupport.supplies(rank) || !AcademyMechanics.safeForPrivateDispatch(rank)))
			{ continue; }
			final var newRanks = attempts.stream().filter(covered::add).toList();
			final var focal = attempts.isEmpty() ? control == null ? List.<Skill>of() : List.of(control)
				: newRanks.isEmpty() ? List.of(attempts.getLast()) : newRanks;
			for (var rank : focal)
			{
				if (!LizardmenKillSupport.supplies(rank)) { continue; }
				final boolean mana = rank.hasEffectType(EffectType.MANAHEAL_PERCENT);
				index = addFieldSupportProfile(out, index, "FIELD_KILL_REWARD_" + preset.name(), opponents,
					NpcCast.killReward(rank.getId(), rank.getLevel(), preset), mana ? WeaponType.BOW : WeaponType.SWORD,
					mana ? PlayerClass.SAGITTARIUS : PlayerClass.DUELIST);
			}
		}
		return index;
	}

	private int addRaidPairScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var first = bosses.stream().filter(boss -> boss.getId() == RaidPairPosition.KLODEKUS).findFirst().orElse(null);
		final var second = bosses.stream().filter(boss -> boss.getId() == RaidPairPosition.KLANIKUS).findFirst().orElse(null);
		if (first == null || second == null || bossRoster(first).size() != 1 || bossRoster(second).size() != 1) { return index; }
		final var roster = List.of(new Npc(first.getId(), first.getLevel()), new Npc(second.getId(), second.getLevel()));
		final var gear = raidGuardGear();
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			final long seed = 68100L + index;
			final var base = raidScene(roster, size, seed);
			final var allies = new ArrayList<>(base.setup().left());
			allies.set(0, new Actor(84, "ordinary", gear));
			final var recipe = new Recipe(arena, base.leftClasses(), new int[0], 84, 2, seed, "ordinary", 24, false, seed,
				new AcademyScenarioSpec(allies, List.of(), roster, "raid:stock", List.of()));
			final String objective = AcademyObjectivePlan.id("n-1", recipe.leftClasses()[0], 84, 84, 0, 0,
				0, 0, AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.SWORD) + "@t" + size + "2";
			add(out, "RAID_PAIR_REGROUP", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		}
		return index;
	}

	private static Gear raidGuardGear()
	{
		return new Gear(List.of(new Piece(13457, 0), new Piece(13432, 6), new Piece(13438, 6),
			new Piece(13137, 6), new Piece(13439, 6), new Piece(13440, 6), new Piece(13471, 0)), List.of(), Shot.NONE, 0);
	}

	private int addRaidPairRecoveryScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var first = bosses.stream().filter(boss -> boss.getId() == RaidPairPosition.KLODEKUS).findFirst().orElse(null);
		final var second = bosses.stream().filter(boss -> boss.getId() == RaidPairPosition.KLANIKUS).findFirst().orElse(null);
		final var rank = RaidPairRecovery.rank();
		if (first == null || second == null || rank == null || bossRoster(first).size() != 1 || bossRoster(second).size() != 1)
		{ throw new IllegalStateException("ACADEMY_068_STOCK_RAID_PAIR_RECOVERY"); }
		final var pieces = new ArrayList<>(raidGuardGear().pieces());
		pieces.set(0, new Piece(13457, 8));
		final var gear = new Gear(pieces, List.of(), Shot.SS, 24);
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			for (int survivorHp : new int[] { AcademyRaidPairRecovery068.LOW_HP, AcademyRaidPairRecovery068.SURVIVOR_HP })
			{
				final var roster = List.of(new Npc(first.getId(), first.getLevel(), AcademyRaidPairRecovery068.LOW_HP),
					new Npc(second.getId(), second.getLevel(), survivorHp));
				final long seed = 68100L + index;
				final var base = raidScene(roster, size, seed);
				final var classes = base.leftClasses();
				final int healer = classes[1];
				classes[1] = classes[5];
				classes[5] = healer;
				final var allies = new ArrayList<>(base.setup().left());
				allies.set(5, allies.get(1));
				allies.set(0, new Actor(84, "ordinary", gear));
				allies.set(1, new Actor(85, "ordinary", gear));
				final var recipe = new Recipe(arena, classes, new int[0], 84, 2, seed, "ordinary",
					AcademyRaidPairRecovery068.SECONDS, false, seed, new AcademyScenarioSpec(allies, List.of(), roster, "raid:stock", List.of()));
				final String objective = AcademyObjectivePlan.id("n-1", recipe.leftClasses()[0], 84, 84,
					rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(), 22, WeaponType.SWORD) + "@t" + size + "2";
				add(out, "RAID_PAIR_RECOVERY", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addNpcPhysicalPowerScenes(StringBuilder out, List<NpcTemplate> ordinary, List<NpcTemplate> bosses, int index)
	{
		final var candidates = java.util.stream.Stream.concat(ordinary.stream(), bosses.stream()).filter(npc -> npc.getSkills().containsKey(5622))
			.sorted(Comparator.comparing((NpcTemplate npc) -> npc.isType("RaidBoss")).thenComparingInt(NpcTemplate::getId)).toList();
		final var covered = new HashSet<String>();
		for (var template : candidates)
		{
			final var ability = template.getSkills().get(5622);
			final var attack = template.getSkills().values().stream().filter(skill -> skill.isPhysical() && skill.isDamage()
				&& AcademyNpcScenario068.supported(skill) && !AcademyNpcScenario068.self(skill)
				&& AcademyMechanics.bindings(skill).stream().anyMatch(binding -> binding.handler().equals("PhysicalDamage")))
				.sorted(Comparator.comparingInt((Skill skill) -> PhantomSkillInventory.composition(skill).components().size())
					.thenComparingInt(Skill::getId)).findFirst().orElse(null);
			if (attack == null) { continue; }
			final boolean raid = template.isType("RaidBoss");
			final var npc = new Npc(template.getId(), template.getLevel());
			final var roster = raid ? bossRoster(template) : List.of(npc);
			if (raid)
			{
				final String profile = roster.size() == 1 ? "RAID_UNGUARDED" : "RAID_GUARDED";
				if (!covered.add(profile + ":" + ability.getLevel())) { continue; }
				for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
				{
					final var scene = raidScene(roster, size, 68100L + index);
					index = addNpcPhysicalPower(out, index, profile, scene.leftClasses(), scene.setup().left(), roster,
						"raid:stock", ability, attack);
				}
				continue;
			}
			for (String profile : List.of("SOLO", "PARTY", "BLUE", "RED"))
			{
				final boolean champion = profile.equals("BLUE") || profile.equals("RED");
				if (champion && !diseaseChampion(npc, profile.equals("RED")) || !covered.add(profile + ":" + ability.getLevel())) { continue; }
				final int size = profile.equals("PARTY") ? 4 : 1;
				final var allies = new ArrayList<Actor>();
				final int[] classes = new int[size];
				for (int i = 0; i < size; i++)
				{
					final int level = Math.clamp(npc.level() - i - 1, 1, 85);
					classes[i] = roleAt(RAID_ROLES.get(i), level);
					allies.add(new Actor(level, i % 2 == 0 ? "ordinary" : "budget"));
				}
				index = addNpcPhysicalPower(out, index, profile, classes, allies, size == 1 ? roster : List.of(npc, near(Math.max(1, npc.level() - 2))),
					champion ? profile.toLowerCase(java.util.Locale.ROOT) : "ordinary", ability, attack);
			}
		}
		return index;
	}

	private int addNpcPhysicalPower(StringBuilder out, int index, String profile, int[] classes, List<Actor> actors, List<Npc> roster,
		String encounter, Skill ability, Skill attack)
	{
		out.append("NPC_PHYSICAL_POWER_SCENE\t").append(index).append('\t').append(profile).append('\t').append(roster.getFirst().id())
			.append('\t').append(ability.getId()).append('\t').append(ability.getLevel()).append('\t')
			.append(attack.getId()).append('\t').append(attack.getLevel()).append('\n');
		return addNpcCast(out, "NPC_PHYSICAL_POWER_" + profile, index, classes, actors, roster, encounter, 0, 0, attack);
	}

	private int addRestoredRaidStatusScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var covered = new HashSet<String>();
		for (var boss : bosses)
		{
			for (var skill : boss.getSkills().values().stream().filter(AcademyNpcScenario068::restoredRaidStatus)
				.filter(AcademyNpcScenario068::supported).sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList())
			{
				final var roster = bossRoster(boss);
				final String profile = roster.size() == 1 ? "UNGUARDED" : "GUARDED";
				if (!covered.add(profile + ":" + skill.getId() + ":" + skill.getLevel())) { continue; }
				for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
				{
					final var scene = raidScene(roster, size, 68100L + index);
					final int recipient = skill.getId() == AcademyNpcScenario068.SONIC_STRIKE ? size - AcademyScenarioSpec.MIN_RAID_PARTY : 0;
					out.append("RESTORED_RAID_STATUS_SCENE\t").append(index).append('\t').append(profile).append('\t')
						.append(boss.getId()).append('\t').append(size).append('\t').append(skill.getId()).append('\t')
						.append(skill.getLevel()).append('\t').append(recipient).append('\n');
					index = addNpcCast(out, "RESTORED_RAID_STATUS_" + profile, index, scene.leftClasses(), scene.setup().left(),
						roster, "raid:stock", 0, recipient, skill);
					if (skill.getId() == AcademyNpcScenario068.EARTH_SHIFT)
					{
						final var protectedParty = new ArrayList<>(scene.setup().left());
						protectedParty.set(0, new Actor(84, "ordinary", raidGuardGear()));
						out.append("RESTORED_RAID_STATUS_SCENE\t").append(index).append('\t').append(profile).append("_DEFENSE\t")
							.append(boss.getId()).append('\t').append(size).append('\t').append(skill.getId()).append('\t')
							.append(skill.getLevel()).append("\t0\n");
						index = addNpcCast(out, "RESTORED_RAID_STATUS_" + profile + "_DEFENSE", index, scene.leftClasses(), protectedParty,
							roster, "raid:stock", 0, 0, skill, List.of(new Status(0, 0, 110, 2, true), new Status(0, 0, 528, 1, true)));
					}
				}
			}
		}
		return index;
	}

	// Recovered item routes are appended so existing frozen course indices keep their meanings.
	private static String restoredStockItemAxis(AcademyConsumables066.Action action)
	{
		if (AcademyElementScroll068.element(action.skill(), action.item()) >= 0) { return "STOCK_ELEMENT_SCROLL_"; }
		if (AcademySeedInfinity068.itemRank(action.item(), action.skill().getId(), action.skill().getLevel())
			&& "ItemSkills".equals(action.handler()))
		{ return AcademySeedInfinity068.cureSources(action.item()).isEmpty() ? "SEED_CONSUMABLE_" : "SEED_CURE_"; }
		final int skill = switch (action.item())
		{
			case 21030 -> 22170;
			case 21031 -> 22171;
			case 21032 -> 22172;
			case 21033 -> 22173;
			case 21034 -> 22174;
			case 21037 -> 22177;
			default -> 0;
		};
		if (action.skill().getId() != skill || action.skill().getLevel() != 1 || !"ItemSkills".equals(action.handler())) { return ""; }
		return switch (skill)
		{
			case 22170, 22171, 22174 -> "STOCK_DEFENCE_HEAL_";
			default -> "RESTORED_STOCK_ITEM_";
		};
	}

	private int addSeedConsumables(StringBuilder out, int index)
	{
		for (var action : AcademyConsumables066.definitions())
		{
			if (!restoredStockItemAxis(action).equals("SEED_CONSUMABLE_") || !nativeRank(action.skill(), false)) { continue; }
			for (int template : AcademySeedInfinity068.templates())
			{
				if (!AcademySeedInfinity068.admits(template, action.item(), action.skill().getId(), action.skill().getLevel())) { continue; }
				final var roster = AcademySeedInfinity068.enemies(template).stream().map(NpcData.getInstance()::getTemplate)
					.map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
				for (int size = 2; size <= 9; size++)
				{
					for (var opponents : List.of(List.of(roster.getFirst()), roster))
					{
						final var classes = Arrays.copyOf(HIGH_ROSTER, size);
						final var allies = actors(size, (size + template) % 10);
						final var scene = recipe(classes, allies, new int[0], List.of(), opponents, 68100L + index, AcademySeedInfinity068.encounter(template));
						index = addRestoredStockItem(out, "SEED_CONSUMABLE_", Integer.toString(template), index, scene, action);
					}
				}
			}
		}
		return index;
	}

	private int addSeedCures(StringBuilder out, int index)
	{
		for (var action : AcademyConsumables066.definitions())
		{
			if (!restoredStockItemAxis(action).equals("SEED_CURE_") || !nativeRank(action.skill(), false)) { continue; }
			final int sourceSkill = AcademySeedInfinity068.cureSources(action.item()).getFirst();
			final var rank = SkillData.getInstance().getExactSkill(sourceSkill, 1);
			if (rank == null || !AcademyScenario066.nativeStatus(rank)) { continue; }
			for (int template : AcademySeedInfinity068.templates())
			{
				if (!AcademySeedInfinity068.admits(template, action.item(), action.skill().getId(), action.skill().getLevel())) { continue; }
				final var roster = AcademySeedInfinity068.enemies(template).stream().map(NpcData.getInstance()::getTemplate)
					.map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
				for (int size = 2; size <= 9; size++)
				{
					for (var opponents : List.of(List.of(roster.getFirst()), roster))
					{
						final var classes = Arrays.copyOf(HIGH_ROSTER, size);
						final var allies = actors(size, (size + template) % 10);
						final long seed = 68100L + index;
						final var setup = new AcademyScenarioSpec(allies, List.of(), opponents, AcademySeedInfinity068.encounter(template),
							List.of(new Status(size, 0, sourceSkill, 1, true)));
						final var scene = new Recipe(arena, classes, new int[0], allies.getFirst().level(), opponents.size(), seed, "ordinary", 12, false,
							seed, setup);
						index = addRestoredStockItem(out, "SEED_CURE_", Integer.toString(template), index, scene, action);
					}
				}
				final var classes = Arrays.copyOf(HIGH_ROSTER, 3);
				final var allies = actors(3, (template + 3) % 10);
				final long seed = 68100L + index;
				final String encounter = AcademySeedInfinity068.encounter(template);
				if (action.item() == 13775)
				{
					final var statuses = List.of(new Status(3, 0, 5873, 1, true), new Status(4, 0, 5870, 1, true), new Status(4, 0, 5866, 1, true));
					final var setup = new AcademyScenarioSpec(allies, List.of(), roster, encounter, statuses);
					final var scene = new Recipe(arena, classes, new int[0], allies.getFirst().level(), roster.size(), seed, "ordinary", 12, false, seed, setup);
					index = addRestoredStockItem(out, "SEED_CURE_MIXED_", Integer.toString(template), index, scene, action);
				}
				if (action.item() == 13773 && roster.stream().anyMatch(npc -> npc.id() == 22510))
				{
					final int source = roster.getFirst().id() == 22510 ? 3 : 4;
					final var setup = new AcademyScenarioSpec(allies, List.of(), roster, encounter, List.of(new Status(source, 0, 5879, 1, true)));
					final var scene = new Recipe(arena, classes, new int[0], allies.getFirst().level(), roster.size(), seed, "ordinary", 12, false, seed, setup);
					index = addRestoredStockItem(out, "SEED_CURE_ABOVE_CAP_", Integer.toString(template), index, scene, action);
				}
			}
		}
		return index;
	}

	private int addSeedWorms(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		for (int id = 5866; id <= 5875; id++)
		{
			final var providers = new ArrayList<Map.Entry<Integer, Npc>>();
			final var eligible = SeedInfinityWorms.ranks(id);
			final int maxRank = id < 5873 ? 10 : 5;
			for (int template : AcademySeedInfinity068.templates())
			{
				for (int npcId : SeedInfinityWorms.stageMonsters(template))
				{
					final var npc = data.getTemplate(npcId);
					if (npc == null) { continue; }
					final var precursor = SeedInfinityWorms.precursor(npc, id);
					if (precursor != null && AcademyNpcScenario068.supported(precursor))
					{ providers.add(Map.entry(template, new Npc(npc.getId(), npc.getLevel()))); }
				}
			}
			for (int level = 1; level <= maxRank; level++)
			{
				final var rank = SkillData.getInstance().getExactSkill(id, level);
				final boolean planned = eligible.contains(level) && !providers.isEmpty() && AcademyNpcScenario068.supported(rank);
				final String route = planned ? "NPC_CAST_AFTER_STOCK_PRECURSOR"
					: id == 5873 && level == 1 ? "CURE_PROBE_ONLY"
					: id == 5873 || id == 5874 ? "ORDINARY_PRECURSOR_UNAVAILABLE" : "STOCK_CAST_NOT_FOUND";
				out.append("SEED_WORM_RANK\t").append(id).append('\t').append(level).append('\t').append(route).append('\n');
				if (!planned) { continue; }
				for (int size = 2; size <= 9; size++)
				{
					for (int count : List.of(1, 2))
					{
						final var provider = providers.get(Math.floorMod(level + size + count - 4, providers.size()));
						final int template = provider.getKey();
						final var primary = provider.getValue();
						final int other = AcademySeedInfinity068.enemies(template).stream().filter(npc -> npc != primary.id()).findFirst().orElseThrow();
						final var roster = count == 1 ? List.of(primary) : List.of(primary, new Npc(other, data.getTemplate(other).getLevel()));
						index = addNpcCast(out, "SEED_WORM_" + rank.getTargetType(), index, Arrays.copyOf(HIGH_ROSTER, size),
							actors(size, 0), roster, AcademySeedInfinity068.encounter(template), 0, 0, rank);
					}
				}
			}
		}
		return index;
	}

	private int addSeedWormSelections(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		for (int id = 5866; id <= 5872; id++)
		{
			final boolean direct = SeedInfinityWorms.direct(id);
			final int caster = switch (id)
			{
				case 5866, 5870 -> 22510;
				case 5867, 5869 -> 22514;
				case 5868 -> 22512;
				default -> 22509;
			};
			final int primer = SeedInfinityWorms.primer(id) == 5869 ? 22514 : 22509;
			final var source = data.getTemplate(caster);
			final var helper = data.getTemplate(primer);
			if (source == null || helper == null || !AcademyNpcScenario068.supported(SeedInfinityWorms.precursor(source, id))
				|| !AcademyNpcScenario068.supported(SeedInfinityWorms.precursor(helper, SeedInfinityWorms.primer(id)))) { continue; }
			final var focal = new Npc(caster, source.getLevel());
			for (int prior : direct ? List.of(0, 9, 10) : List.of(0, 8, 9))
			{
				final var healthBands = !direct ? List.of(0) : prior == 9 ? List.of(200, 450, 750, 980) : List.of(200, 450, 750);
				for (int hp : healthBands)
				{
					final int rank = SeedInfinityWorms.selectRank(id, prior, direct ? hp : 1000, 1000);
					final var skill = SkillData.getInstance().getExactSkill(id, rank);
					if (!AcademyNpcScenario068.supported(skill)) { continue; }
					for (int size : List.of(2, 6, 9))
					{
						final int template = (rank + prior + size) % 2 == 0 ? 115 : 116;
						final int alternative = caster == 22509 ? 22510 : 22509;
						final int second = prior > 0 && caster != primer ? primer : alternative;
						final boolean packed = prior > 0 && caster != primer || size == 6;
						final var roster = packed ? List.of(focal, new Npc(second, data.getTemplate(second).getLevel())) : List.of(focal);
						final var allies = actors(size, 0);
						final int[] classes = Arrays.copyOf(HIGH_ROSTER, size);
						final int level = allies.getFirst().level();
						final var cast = NpcCast.selectingWorm(id, rank, new AcademyScenarioSpec.WormState(prior, hp));
						final long seed = 68100L + index;
						final int seconds = prior == 0 ? 12 : 28;
						final var setup = new AcademyScenarioSpec(allies, List.of(), roster, AcademySeedInfinity068.encounter(template), List.of(), cast);
						final var recipe = new Recipe(arena, classes, new int[0], level, roster.size(), seed, "ordinary", seconds, false, seed, setup);
						final int distance = id == 5868 ? 280 : AcademyNpcScenario068.OPENING_DISTANCE;
						final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, id, rank, id, rank, distance,
							AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + size + roster.size();
						add(out, "SEED_WORM_SELECTION_" + skill.getTargetType(), new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
					}
				}
			}
		}
		return index;
	}

	private int addElementScrollScenes(StringBuilder out, List<NpcTemplate> ordinary, List<NpcTemplate> bosses, int index)
	{
		final var pvp = shapes(true);
		final var data = NpcData.getInstance();
		final var raidRosters = bosses.stream().map(AcademyCoverage068::bossRoster).toList();
		for (var action : AcademyConsumables066.definitions())
		{
			final byte element = AcademyElementScroll068.element(action.skill(), action.item());
			if (element < 0 || !nativeRank(action.skill(), false)) { continue; }
			final var sources = ordinary.stream().filter(template -> AcademyElementScroll068.matches(template, element))
				.sorted(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(AcademyElementScroll068.power(npc, element) - 65))
					.thenComparingInt(npc -> Math.abs(npc.getLevel() - 78)).thenComparingInt(NpcTemplate::getId))
				.map(npc -> new Npc(npc.getId(), npc.getLevel())).toList();
			for (int size = 1; size <= 9; size++)
			{
				if (!sources.isEmpty())
				{
					final var npc = sources.getFirst();
					final var classes = Arrays.copyOf(HIGH_ROSTER, size);
					final var allies = actors(classes.length, size - 1);
					for (var roster : List.of(List.of(npc), List.of(npc, near(npc.level() - 2))))
					{
						final var field = recipe(classes, allies, new int[0], List.of(), roster, 68100L + index);
						index = addRestoredStockItem(out, "STOCK_ELEMENT_SCROLL_", "PVE", index, field, action);
					}
				}
				final var shape = pvp.get((size - 1) * 9 + 9 - size);
				final var opponents = new ArrayList<>(shape.setup().right());
				final var opponent = opponents.getFirst();
				final var gear = new Gear(List.of(new Piece(AcademyNpcElement068.WEAPON, 0,
					List.of(new Attribute(AcademyNpcElement068.stone(element), 50)))), List.of(), Shot.NONE, 0);
				opponents.set(0, new Actor(opponent.level(), opponent.loadout(), gear));
				final var versus = recipe(shape.leftClasses(), shape.setup().left(), shape.rightClasses(), opponents, List.of(), 68100L + index);
				index = addRestoredStockItem(out, "STOCK_ELEMENT_SCROLL_", "PVP", index, versus, action);
			}
			for (String champion : List.of("blue", "red"))
			{
				final var npc = sources.stream().filter(candidate -> diseaseChampion(candidate, champion.equals("red"))).findFirst().orElse(null);
				if (npc == null) { continue; }
				final var classes = Arrays.copyOf(HIGH_ROSTER, 3);
					final var allies = actors(classes.length, 0);
				final var field = recipe(classes, allies, new int[0], List.of(), List.of(npc), 68100L + index, champion);
				index = addRestoredStockItem(out, "STOCK_ELEMENT_SCROLL_", champion.toUpperCase(java.util.Locale.ROOT), index, field, action);
			}
			for (boolean guarded : List.of(false, true))
			{
				final var roster = raidRosters.stream().filter(rosterCandidate -> (rosterCandidate.size() > 1) == guarded
					&& rosterCandidate.stream().anyMatch(npc -> AcademyElementScroll068.matches(data.getTemplate(npc.id()), element))).findFirst().orElse(null);
				if (roster == null) { continue; }
				for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
				{
					index = addRestoredStockItem(out, "STOCK_ELEMENT_SCROLL_", "RAID", index, raidScene(roster, size, 68100L + index), action);
				}
			}
		}
		return index;
	}

	private int addRestoredStockItems(StringBuilder out, List<NpcTemplate> bosses, int index, String axis)
	{
		final var soloAndParty = shapes(false);
		final var pvp = shapes(true);
		for (var action : AcademyConsumables066.definitions())
		{
			if (!axis.equals(restoredStockItemAxis(action)) || !nativeRank(action.skill(), false)) { continue; }
			final boolean recovery = action.skill().getId() == 22177;
			for (int size = 1; size <= 9; size++)
			{
				final int offset = (size - 1) * 9;
				if (!recovery)
				{
					final var field = soloAndParty.get(offset + (size == 1 ? 0 : 9 - size));
					index = addRestoredStockItem(out, axis, "PVE", index, field, action);
				}
				index = addRestoredStockItem(out, axis, "PVP", index, pvp.get(offset + 9 - size), action);
			}
			if (recovery) { continue; }
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final boolean guarded = size % 2 == 0;
				final var boss = bosses.stream().filter(template -> (bossRoster(template).size() > 1) == guarded).findFirst().orElse(null);
				if (boss == null) { continue; }
				index = addRestoredStockItem(out, axis, "RAID", index, raidScene(bossRoster(boss), size, 68100L + index), action);
			}
		}
		return index;
	}

	private int addRestoredStockItem(StringBuilder out, String axis, String profile, int index, Recipe scene, AcademyConsumables066.Action action)
	{
		final long seed = 68100L + index;
		final int seconds = axis.equals("STOCK_DEFENCE_HEAL_") ? 12 : scene.durationSeconds();
		final var recipe = Job.schedule(scene, seed, seconds, false, false);
		final int clazz = recipe.leftClasses()[0], level = recipe.level();
		final var skill = action.skill();
		final int opponents = recipe.rightClasses().length > 0 ? recipe.rightClasses().length : recipe.npcCount();
		final char domain = recipe.rightClasses().length > 0 ? 'p' : switch (recipe.setup().encounter())
		{
			case "raid:stock" -> 't';
			case "blue" -> 'b';
			case "red" -> 'r';
			default -> 'o';
		};
		final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, skill.getId(), skill.getLevel(), skill.getId(),
			skill.getLevel(), 22, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz)))
			+ "@" + domain + recipe.leftClasses().length + opponents + "+" + action.item();
		add(out, axis + profile, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addInventoryRunes(StringBuilder out, List<ItemTemplate> equipment, int index)
	{
		final var weapons = new EnumMap<CrystalType, Weapon>(CrystalType.class);
		final var armor = new EnumMap<CrystalType, Armor>(CrystalType.class);
		for (var item : equipment)
		{
			if (item.getReferencePrice() <= 0 || item.hasSkills()
				|| !AcademyEquipment066.allowsItemRankWearer(item, PlayerClass.PHOENIX_KNIGHT)) { continue; }
			final var grade = item.getCrystalType();
			if (item instanceof Weapon weapon && weapon.getItemType() == WeaponType.SWORD && !weapon.isMagicWeapon()
				&& !weapon.useWeaponSkillsOnly() && !weapon.hasTriggeredSkills()) { weapons.putIfAbsent(grade, weapon); }
			else if (item instanceof Armor body && body.getItemType() == ArmorType.HEAVY
				&& (body.getBodyPart() == BodyPart.CHEST || body.getBodyPart() == BodyPart.FULL_ARMOR))
			{ armor.putIfAbsent(grade, body); }
		}
		final var runes = ItemData.getInstance().getAllEtcItems().stream().filter(item -> item.getItemType() == EtcItemType.RUNE)
			.sorted(Comparator.comparingInt(EtcItem::getId)).toList();
		for (var item : runes)
		{
			final var rank = AcademyEquipment066.inventoryCombatRune(item);
			if (rank == null || InventoryRecoveryCharm.forItem(item.getId()) != null) { continue; }
			final boolean expertise = AcademyMechanics.bindings(rank).stream().anyMatch(binding -> binding.handler().equals("CrystalGradeModify"));
			for (var grade : expertise ? List.of(CrystalType.D, CrystalType.C, CrystalType.B, CrystalType.A, CrystalType.S, CrystalType.S80, CrystalType.S84)
				: List.of(CrystalType.A))
			{
				final var weapon = weapons.get(grade);
				final var body = armor.get(grade);
				if (weapon == null || body == null) { continue; }
				final int level = expertise ? java.util.stream.IntStream.rangeClosed(2, 85)
					.filter(candidate -> PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(roleAt(PlayerClass.PHOENIX_KNIGHT, candidate)),
						candidate) >= grade.getLevel())
					.findFirst().orElse(86) - 1 : 85;
				final var clazz = PlayerClass.getPlayerClass(roleAt(PlayerClass.PHOENIX_KNIGHT, level));
				if ((expertise && PhantomCombatStockLoadout.expertiseAt(clazz, level) >= grade.getLevel())
					|| !AcademyEquipment066.allowsItemRankWearer(weapon, clazz) || !AcademyEquipment066.allowsItemRankWearer(body, clazz)) { continue; }
				final var gear = new Gear(List.of(new Piece(weapon.getId(), 0), new Piece(body.getId(), 0)),
					List.of(new Supply(item.getId(), 1)), Shot.NONE, 0);
				for (boolean pvp : List.of(false, true))
				{
					final int opponent = level < 85 ? level + 1 : 82;
					final var recipe = recipe(new int[] { clazz.getId() }, List.of(new Actor(level, "ordinary", gear)),
						pvp ? new int[] { roleAt(PlayerClass.CARDINAL, opponent) } : new int[0],
						pvp ? List.of(new Actor(opponent, "budget")) : List.of(), pvp ? List.of() : List.of(near(opponent)), 68100L + index);
					final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, rank.getId(), rank.getLevel(),
						rank.getId(), rank.getLevel(), 22, weapon.getItemType()) + (pvp ? "@p11+" : "@o11+") + item.getId();
					out.append("INVENTORY_COMBAT_RUNE_SCENE\t").append(index).append('\t').append(item.getId()).append('\t')
						.append(rank.getId()).append('\t').append(rank.getLevel()).append('\t').append(grade).append('\t').append(level).append('\n');
					add(out, "INVENTORY_COMBAT_RUNE_" + (pvp ? "PVP" : "PVE"), new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addRecoveryCharms(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var pve = shapes(false);
		final var pvp = shapes(true);
		for (var charm : InventoryRecoveryCharm.values())
		{
			if (!(ItemData.getInstance().getTemplate(charm.itemId()) instanceof EtcItem item)) { continue; }
			final var rank = charm.passive(item);
			if (rank == null) { continue; }
			for (int size = 1; size <= 9; size++)
			{
				final int offset = (size - 1) * 9;
				index = addRecoveryCharm(out, "PVE", index, pve.get(offset + (size == 1 ? 0 : 9 - size)), rank, charm.itemId());
				index = addRecoveryCharm(out, "PVP", index, pvp.get(offset + 9 - size), rank, charm.itemId());
			}
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final boolean guarded = size % 2 == 0;
				final var boss = bosses.stream().filter(candidate -> candidate.getLevel() >= 76
					&& (bossRoster(candidate).size() > 1) == guarded).findFirst().orElse(null);
				if (boss != null) { index = addRecoveryCharm(out, "RAID", index, raidScene(bossRoster(boss), size, 68100L + index), rank, charm.itemId()); }
			}
		}
		return index;
	}

	private int addRecoveryCharm(StringBuilder out, String domain, int index, Recipe scene, Skill rank, int item)
	{
		final var left = new ArrayList<>(scene.setup().left());
		final var actor = left.getFirst();
		final var gear = new Gear(List.of(new Piece(80, 0)), List.of(new Supply(item, 1)), Shot.NONE, 0);
		left.set(0, new Actor(actor.level(), actor.loadout(), gear));
		final var recipe = recipe(scene.leftClasses(), left, scene.rightClasses(), scene.setup().right(), scene.setup().npcs(),
			68100L + index, scene.setup().encounter());
		final int rivals = recipe.rightClasses().length == 0 ? recipe.npcCount() : recipe.rightClasses().length;
		final String objective = AcademyObjectivePlan.id("n-1", recipe.leftClasses()[0], actor.level(), actor.level(),
			rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(), 22, WeaponType.SWORD)
			+ "@" + (domain.equals("RAID") ? 't' : domain.equals("PVP") ? 'p' : 'o') + left.size() + rivals + "+" + item;
		add(out, "INVENTORY_RECOVERY_CHARM_" + domain, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addPrimevalFeeding(StringBuilder out, int index)
	{
		final var shield = PrimevalFeeding.shield();
		if (shield == null || SkillData.getInstance().getExactSkill(PrimevalFeeding.FEED, 1) == null) { return index; }
		final int[] prey = { 22200, 22203, 22224 };
		final var data = NpcData.getInstance();
		for (int size = 1; size <= 9; size++)
		{
			final int variant = (size - 1) % prey.length;
			final int[] ids = { 22215 + variant, prey[variant], 22223 };
			final var templates = Arrays.stream(ids).mapToObj(data::getTemplate).toList();
			if (templates.stream().anyMatch(template -> template == null || !template.isType("Monster") || template.isUndying()
				|| !template.isTargetable() || template.isFlying())) { continue; }
			final var roster = templates.stream().map(template -> new Npc(template.getId(), template.getLevel())).toList();
			final var allies = actors(size, 0);
			final long seed = 68100L + index;
			final int level = allies.getFirst().level();
			final var recipe = new Recipe(arena, Arrays.copyOf(HIGH_ROSTER, size), new int[0], level, roster.size(), seed,
				"ordinary", AcademyPrimevalFeeding068.SECONDS, false, seed, new AcademyScenarioSpec(allies, List.of(), roster,
					"ordinary", List.of(), new NpcCast(0, 0, shield.getId(), shield.getLevel())));
			final String objective = AcademyObjectivePlan.id("n-1", recipe.leftClasses()[0], level, level, shield.getId(), shield.getLevel(),
				shield.getId(), shield.getLevel(), 22, WeaponType.SWORD) + "@o" + size + roster.size();
			add(out, "FIELD_FEEDING_SHIELD", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		}
		return index;
	}

	private int addGolemAreaScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var golem = NpcData.getInstance().getTemplate(22812);
		final var boom = golem.getSkills().get(AcademyNpcScenario068.GOLEM_BOOM);
		if (AcademyNpcScenario068.supported(boom))
		{
			final var npc = new Npc(golem.getId(), golem.getLevel());
			for (int size = 1; size <= 9; size++)
			{
				final var classes = Arrays.copyOf(HIGH_ROSTER, size);
				final var party = actors(size, size - 1);
				index = addNpcCast(out, "NPC_GOLEM_AREA_SINGLE", index, classes, party, List.of(npc), "ordinary", 0, 0, boom);
				index = addNpcCast(out, "NPC_GOLEM_AREA_PACK", index, classes, party,
					List.of(npc, near(npc.level() - 2)), "ordinary", 0, 0, boom);
			}
			for (String champion : List.of("blue", "red"))
			{
				if (!diseaseChampion(npc, champion.equals("red"))) { continue; }
				index = addNpcCast(out, "NPC_GOLEM_AREA_" + champion.toUpperCase(java.util.Locale.ROOT), index,
					Arrays.copyOf(HIGH_ROSTER, 3), actors(3, 1), List.of(npc), champion, 0, 0, boom);
			}
		}
		for (var boss : bosses)
		{
			final var shock = boss.getSkills().get(AcademyNpcScenario068.EMP_SHOCK);
			if (!AcademyNpcScenario068.supported(shock)) { continue; }
			final var roster = bossRoster(boss);
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final var raid = raidScene(roster, size, 68100L + index);
				index = addNpcCast(out, "NPC_GOLEM_AREA_RAID_GUARDED", index, raid.leftClasses(), raid.setup().left(),
					roster, "raid:stock", 0, 0, shock);
			}
		}
		return index;
	}

	private int addSustainAuraScenes(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var data = NpcData.getInstance();
		final var skills = SkillData.getInstance();
		for (int id : List.of(AcademyNpcScenario068.DECAYING_AURA, AcademyNpcScenario068.VAMPIRIC_AURA))
		{
			for (int level = 1; level <= skills.getMaxLevel(id); level++)
			{
				final var rank = skills.getExactSkill(id, level);
				final var sources = indexedOrdinary().stream().filter(template -> exactNpcCastBook(template, rank))
					.sorted(Comparator.comparingInt(NpcTemplate::getId)).map(template -> new Npc(template.getId(), template.getLevel())).toList();
				for (int size = 1; size <= 9 && !sources.isEmpty(); size++)
				{
					final var npc = sources.get((size - 1) % sources.size());
					final var classes = Arrays.copyOf(HIGH_ROSTER, size);
					final var party = actors(size, npc.level() - 2);
					index = addSustainAura(out, index, classes, party, List.of(npc), "ordinary", 0, rank, "SINGLE");
					index = addSustainAura(out, index, classes, party, List.of(npc, near(npc.level() - 2)), "ordinary", 0, rank, "PACK");
				}
				for (String champion : List.of("blue", "red"))
				{
					final var npc = sources.stream().filter(candidate -> diseaseChampion(candidate, champion.equals("red"))).findFirst().orElse(null);
					if (npc == null) { continue; }
					index = addSustainAura(out, index, Arrays.copyOf(HIGH_ROSTER, 3), actors(3, npc.level() - 2), List.of(npc),
						champion, 0, rank, champion.toUpperCase(java.util.Locale.ROOT));
				}
				final var represented = new HashSet<Boolean>();
				for (var boss : bosses)
				{
					final var roster = bossRoster(boss);
					final boolean guarded = roster.size() > 1;
					if (represented.contains(guarded)) { continue; }
					for (int slot = 0; slot < roster.size(); slot++)
					{
						if (!exactNpcCastBook(data.getTemplate(roster.get(slot).id()), rank)) { continue; }
						for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
						{
							final var raid = raidScene(roster, size, 68100L + index);
							index = addSustainAura(out, index, raid.leftClasses(), raid.setup().left(), roster, "raid:stock", slot, rank,
								guarded ? "RAID_GUARDED" : "RAID_UNGUARDED");
						}
						represented.add(guarded);
						break;
					}
				}
			}
		}
		return index;
	}

	private int addSustainAura(StringBuilder out, int index, int[] classes, List<Actor> party, List<Npc> roster, String encounter,
		int source, Skill rank, String context)
	{
		return rank.getId() == AcademyNpcScenario068.DECAYING_AURA
			? addNpcReflectPair(out, index, classes, party, roster, encounter, source, rank, "NPC_SUSTAIN_AURA_REFLECT_" + context)
			: addNpcAbsorb(out, index, classes, party, roster, encounter, source, rank, "NPC_SUSTAIN_AURA_ABSORB_" + context);
	}

	private int addRepresentativeNpcRankScenes(StringBuilder out, List<NpcTemplate> bosses, int index, String axis, List<Integer> ids, boolean hostile)
	{
		final var ordinary = indexedOrdinary();
		final var data = NpcData.getInstance();
		final var raidRosters = bosses.stream().map(AcademyCoverage068::bossRoster).toList();
		final var skills = SkillData.getInstance();
		final var ranks = ids.stream().flatMap(id -> java.util.stream.IntStream.rangeClosed(1, hostile ? skills.getMaxLevel(id) : 1)
			.mapToObj(level -> skills.getExactSkill(id, level)))
			.filter(rank -> AcademyNpcScenario068.supported(rank) || AcademyNpcScenario068.supportsReceivedCounter(rank)
				|| rank != null && rank.getId() == AcademyNpcScenario068.PUTREFACTION_PASSIVE
					&& AcademyNpcScenario068.supportsHitProc(rank, rank.getMagicLevel())).toList();
		for (var rank : ranks)
		{
			final int id = rank.getId();
			final boolean corpseArea = rank.isHostileCorpseArea();
			final var child = AcademyNpcScenario068.poisonChild(rank);
			final boolean matchNpcLevel = AcademyNpcScenario068.COMBAT_WINDOW_RANKS.contains(id)
				|| AcademyNpcScenario068.supportsReceivedCounter(rank) || id == AcademyNpcScenario068.PUTREFACTION_PASSIVE;
			final var sources = ordinary.stream().filter(template -> exactNpcCastBook(template, rank))
				.sorted(Comparator.comparingInt(NpcTemplate::getId)).map(template -> new Npc(template.getId(), template.getLevel())).toList();
			if (!sources.isEmpty())
			{
				for (int size = corpseArea ? 2 : 1; size <= 9; size++)
				{
					final int slot = matchNpcLevel ? (size - 1) * (sources.size() - 1) / 8 : (size - 1) % sources.size();
					final var npc = sources.get(slot);
					final var classes = Arrays.copyOf(HIGH_ROSTER, size);
					final var allies = representativeNpcOpponents(classes, npc, size - 1, child != null, matchNpcLevel);
					final int recipient = corpseArea ? size - 1 : 0;
					index = addNpcCast(out, axis + "SINGLE", index, classes, allies, List.of(npc), "ordinary", 0, recipient, rank);
					if (hostile || size > 1)
					{
						index = addNpcCast(out, axis + "PACK", index, classes, allies,
							List.of(npc, near(npc.level() - 2)), "ordinary", 0, recipient, rank);
					}
				}
				for (String champion : List.of("blue", "red"))
				{
					final var npc = sources.stream().filter(template -> diseaseChampion(template, champion.equals("red"))).findFirst().orElse(null);
					if (npc != null)
					{
						final var classes = Arrays.copyOf(HIGH_ROSTER, 3);
						index = addNpcCast(out, axis + champion.toUpperCase(java.util.Locale.ROOT), index,
							classes, representativeNpcOpponents(classes, npc, 0, child != null, matchNpcLevel), List.of(npc), champion, 0,
							corpseArea ? classes.length - 1 : 0, rank);
					}
				}
			}
			for (boolean guarded : List.of(false, true))
			{
				for (var roster : raidRosters)
				{
					if ((roster.size() > 1) != guarded) { continue; }
					int source = 0;
					while (source < roster.size() && !exactNpcCastBook(data.getTemplate(roster.get(source).id()), rank)) { source++; }
					if (source == roster.size()) { continue; }
					for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
					{
						final var raid = raidScene(roster, size, 68100L + index);
						if (rank.channelingEffectsOnlyOnTick() || AcademyNpcScenario068.BLEED_OPENERS.contains(rank.getId())
							|| id == AcademyNpcScenario068.NPC_PETRIFY)
						{
							final var party = new ArrayList<>(raid.setup().left());
							final var jewels = List.of(new Piece(858, 6), new Piece(889, 6), new Piece(920, 6));
							final var tankPieces = new ArrayList<>(raidGuardGear().pieces());
							tankPieces.addAll(jewels);
							party.set(0, new Actor(84, "ordinary", new Gear(tankPieces, List.of(), Shot.NONE, 0)));
							party.set(size - 1, new Actor(party.getLast().level(), "ordinary", new Gear(jewels, List.of(), Shot.NONE, 0)));
							index = addNpcCast(out, axis + (guarded ? "RAID_GUARDED" : "RAID_UNGUARDED"),
								index, raid.leftClasses(), party, roster, "raid:stock", source, 0, rank,
								List.of(new Status(0, 0, 110, 2, true)));
							continue;
						}
						index = addNpcCast(out, axis + (guarded ? "RAID_GUARDED" : "RAID_UNGUARDED"),
							index, raid.leftClasses(), raid.setup().left(), roster, "raid:stock", source, corpseArea ? size - 1 : 0, rank);
					}
					break;
				}
			}
			if (child != null && !sources.isEmpty())
			{
				out.append("NPC_CONTROL_CHAIN\t").append(id).append('\t').append(rank.getLevel()).append('\t')
					.append(child.getId()).append('\t').append(child.getLevel()).append("\tEND\t")
					.append(sources.stream().map(npc -> Integer.toString(npc.id())).collect(java.util.stream.Collectors.joining(","))).append('\n');
			}
		}
		return index;
	}

	private static List<Actor> representativeNpcOpponents(int[] classes, Npc npc, int offset, boolean poison, boolean matchNpcLevel)
	{
		if (!poison && !matchNpcLevel) { return actors(classes.length, offset); }
		final var actors = new ArrayList<Actor>();
		for (int slot = 0; slot < classes.length; slot++)
		{
			if (matchNpcLevel)
			{
				final int level = Math.clamp(npc.level() + slot % 5 - 2, 1, 85);
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				actors.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
				continue;
			}
			classes[slot] = PlayerClass.getPlayerClass(classes[slot]).getParent().getId();
			actors.add(new Actor(Math.clamp(npc.level() + slot, 40, 75), slot % 2 == 0 ? "ordinary" : "budget"));
		}
		return actors;
	}

	private int addBeastTraining(StringBuilder out, int index)
	{
		final var gear = new Gear(List.of(new Piece(TamedBeast.TRAINING_WHIP, 0)), List.of(), Shot.NONE, 0);
		final var skills = SkillData.getInstance();
		final var templates = List.of(18873, 18880, 18887, 18894).stream().map(NpcData.getInstance()::getTemplate)
			.filter(template -> template != null && template.isType("FeedableBeast")).toList();
		final var profiles = TamedBeast.TrainingProfile.values();
		if (templates.isEmpty() || AcademyTamedBeasts068.COMMANDS.stream()
			.anyMatch(id -> AcademyEquipment066.itemGrant(gear, skills.getExactSkill(id, 1)) == null)) { return index; }
		out.append("BEAST_TRAINING_FIELDS\tseed\twhip\twildTemplate\ttamedTemplate\tprofile\tfood\tskill\trank\tparty\n");
		for (int id : AcademyTamedBeasts068.COMMANDS)
		{
			for (int size = 1; size <= 9; size++)
			{
				final var template = templates.get((size - 1) % templates.size());
				final var profile = profiles[(size - 1) % profiles.length];
				index = addBeastTraining(out, index, gear, template, profile, size, skills.getExactSkill(id, 1), "BEAST_TRAINING_COMMAND");
			}
		}
		for (var profile : profiles)
		{
			for (var rank : profile.abilities())
			{
				if (!AcademyMechanics.safeForPrivateDispatch(rank)) { continue; }
				index = addBeastTraining(out, index, gear, templates.getFirst(), profile, 1, rank, "BEAST_TRAINING_ABILITY");
				index = addBeastTraining(out, index, gear, templates.getLast(), profile, 2 + profile.ordinal(), rank, "BEAST_TRAINING_ABILITY");
			}
		}
		return index;
	}

	private int addBeastTraining(StringBuilder out, int index, Gear gear, NpcTemplate template, TamedBeast.TrainingProfile profile,
		int size, Skill rank, String axis)
	{
		final int level = template.getLevel();
		final var npc = new Npc(template.getId(), level);
		final int[] classes = Arrays.copyOf(HIGH_ROSTER, size);
		final var actors = new ArrayList<>(representativeNpcOpponents(classes, npc, 0, false, true));
		classes[0] = roleAt(RAID_ROLES.get((size - 1) % RAID_ROLES.size()), level);
		actors.set(0, new Actor(level, "ordinary", gear));
		final int food = size % 2 == 0 ? TamedBeast.CRYSTAL_SPICE : TamedBeast.GOLDEN_SPICE;
		final var training = new AcademyScenarioSpec.BeastTraining(food, profile);
		final var roster = size == 1 ? List.of(npc) : List.of(npc, near(level - 1));
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, new int[0], level, roster.size(), seed, "ordinary", AcademyTamedBeasts068.SECONDS,
			false, seed, new AcademyScenarioSpec(actors, List.of(), roster, "ordinary", List.of(), NpcCast.beastTraining(rank.getId(), training)));
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(),
			rank.getId(), rank.getLevel(), 45, WeaponType.NONE) + "@o" + size + roster.size();
		out.append("BEAST_TRAINING_SCENE\t").append(index).append('\t').append(TamedBeast.TRAINING_WHIP).append('\t')
			.append(template.getId()).append('\t').append(TamedBeast.trainedTemplate(template.getId())).append('\t')
			.append(profile.name()).append('\t').append(food).append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\t').append(size).append('\n');
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private static boolean exactNpcCastBook(NpcTemplate source, Skill rank)
	{
		if (source.getSkills().get(rank.getId()) != rank) { return false; }
		if (rank.getId() == AcademyNpcScenario068.PUTREFACTION_PASSIVE)
		{ return AcademyNpcScenario068.supportsHitProc(rank, source.getLevel()); }
		final var child = AcademyNpcScenario068.poisonChild(rank);
		final var hold = source.getSkills().get(AcademyNpcScenario068.HOLD);
		return (child == null || source.getSkills().get(child.getId()) == child)
			&& (rank.getId() != AcademyNpcScenario068.HOLD_CANCEL || hold != null && hold.getLevel() == 1);
	}

	private static int appendNpcEffectPlaceholders(StringBuilder out, List<NpcTemplate> ordinary, List<NpcTemplate> bosses)
	{
		final var data = NpcData.getInstance();
		final var providers = new java.util.TreeMap<Skill, Set<Integer>>(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel));
		final var raid = bosses.stream().flatMap(boss -> bossRoster(boss).stream()).map(member -> data.getTemplate(member.id()));
		java.util.stream.Stream.concat(ordinary.stream(), raid).distinct().forEach(template ->
		{
			for (var rank : template.getSkills().values())
			{
				if (!rank.isActive() || rank.getTargetType() != TargetType.NONE || !rank.hasNegativeEffect()) { continue; }
				final var bindings = AcademyMechanics.bindings(rank);
				if (bindings.size() == 1 && bindings.getFirst().handler().equals("EffectPoint"))
				{
					providers.computeIfAbsent(rank, _ -> new java.util.TreeSet<>()).add(template.getId());
				}
			}
		});
		int unresolved = 0;
		for (var entry : providers.entrySet())
		{
			final var rank = entry.getKey();
			final var ids = entry.getValue();
			final boolean regularRank = rank.getLevel() == 1;
			final String scope = regularRank && rank.getId() == 6133 && ids.equals(Set.of(149, 151, 156)) ? "COSMETIC_BIG_HEAD"
				: regularRank && rank.getId() == 6265 && ids.equals(Set.of(25705)) ? "TIMED_VISUAL_SEPARATE_FROM_6264_BOOM"
				: "";
			if (scope.isEmpty()) { unresolved++; }
			out.append(scope.isEmpty() ? "NPC_THREAT_ONLY_PLACEHOLDER\t" : "NPC_PRESENTATION_ONLY\t")
				.append(rank.getId()).append('\t').append(rank.getLevel()).append('\t');
			if (!scope.isEmpty()) { out.append("NONCOMBAT\t").append(scope); }
			else if (regularRank && rank.getId() == 6135 && ids.equals(Set.of(150, 152, 157)))
			{ out.append("UNRESOLVED\tANGRY_BUNNY_EVENT_PROVIDER_ABSENT"); }
			else { out.append("UNRESOLVED\tNO_NATIVE_CAST_TARGET_OR_EFFECT"); }
			out.append('\t').append(ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","))).append('\n');
		}
		return unresolved;
	}

	private int addFoodlessPetScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var areas = new LinkedHashMap<String, AcademySkillCurriculum.Linked>();
		for (var row : curriculum.foodlessPetObjectives())
		{
			final var skill = row.command();
			final int control = Integer.parseInt(row.source().substring(1));
			if (skill == null || AcademyPetCall068.rank(control) == null || !nativeRank(skill, false)
				|| !AcademyScenario066.safeCast(skill) || skill.isTransformation() || skill.isSuicideAttack()
				|| ItemData.getInstance().getTemplate(control).directClanHallIds().stream().anyMatch(id -> id > 0))
			{
				if (skill != null)
				{
					out.append("FOODLESS_PET_BLOCKED\t").append(row.source()).append('\t').append(skill.getId()).append('\t').append(skill.getLevel())
						.append("\tSPECIALIZED_ACTION_OR_CONTROL_REQUIRED\n");
				}
				continue;
			}
			out.append("FOODLESS_PET_RANK\t").append(row.source()).append('\t').append(row.clazz()).append('\t').append(row.firstLevel()).append('\t')
				.append(row.lastLevel()).append('\t').append(skill.getId()).append('\t').append(skill.getLevel()).append('\n');
			for (int level : java.util.stream.IntStream.of(row.firstLevel(), row.lastLevel()).distinct().toArray())
			{
				index = addRank(out, "FOODLESS_PET_ACTION", index, row.clazz(), level, skill, "!" + row.source(), List.of());
			}
			if (skill.isAOE() && skill.hasNegativeEffect() && AcademyScenario066.target(skill) == AcademyScenario066.Target.ENEMY)
			{
				final String key = row.source() + "/" + skill.getId() + "/" + skill.getLevel();
				areas.merge(key, row, (old, candidate) -> candidate.lastLevel() > old.lastLevel() ? candidate : old);
			}
		}
		for (var row : areas.values())
		{
			for (boolean pvp : row.command().isPvPOnly() ? List.of(true) : List.of(false, true))
			{ index = addFoodlessPetArea(out, index, row, pvp); }
		}
		return index;
	}

	private int addFoodlessPetArea(StringBuilder out, int index, AcademySkillCurriculum.Linked row, boolean pvp)
	{
		final var skill = row.command();
		final int level = row.lastLevel();
		final int ally = Math.max(1, level - 2);
		final int foe = Math.max(1, level - 3);
		final int[] left = { row.clazz(), roleAt(PlayerClass.CARDINAL, ally) };
		final int[] opposing = pvp ? new int[] { roleAt(PlayerClass.PHOENIX_KNIGHT, foe), roleAt(PlayerClass.ARCHMAGE, ally), roleAt(PlayerClass.SAGITTARIUS, level) } : new int[0];
		final var actors = List.of(new Actor(level, "ordinary"), new Actor(ally, "budget"));
		final var adversaries = pvp ? List.of(new Actor(foe, "budget"), new Actor(ally, "ordinary"), new Actor(level, "budget")) : List.<Actor>of();
		final var mobs = pvp ? List.<Npc>of() : List.of(near(foe), near(Math.max(1, foe - 4)), near(Math.max(1, foe - 6)));
		final long seed = 68100L + index;
		final var recipe = recipe(left, actors, opposing, adversaries, mobs, seed);
		final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(row.clazz()));
		final String objective = AcademyObjectivePlan.id("n-1", row.clazz(), level, level, skill.getId(), skill.getLevel(), skill.getId(), skill.getLevel(), 22, weapon)
			+ (pvp ? "@p23!" : "@o23!") + row.source();
		add(out, pvp ? "FOODLESS_PET_AREA_PVP" : "FOODLESS_PET_AREA_PVE", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		return index;
	}

	private int addMaguenScenes(StringBuilder out, List<NpcTemplate> ordinary, int index)
	{
		final var template = NpcData.getInstance().getTemplate(MaguenPlasma.NPC);
		final var machine = AcademyConsumables066.maguenCollector();
		final var elites = ordinary.stream().filter(npc -> MaguenPlasma.elite(npc.getId())).toList();
		if (template == null || !template.isType("Folk") || machine == null || elites.isEmpty())
		{ return index; }
		out.append("MAGUEN_FIELDS\tseed\tsignal\tprevious\tbonusRank\titem\telite\tskill\trank\tparty\n");
		int variation = 0;
		for (var family : MaguenPlasma.Family.values())
		{
			for (int stage = 0; stage < 4; stage++)
			{
				final int previous = Math.min(2, stage);
				final int bonus = stage < 2 ? 0 : stage - 1;
				final var skill = bonus == 0 ? family.plasma(previous + 1) : family.bonus(bonus);
				if (skill == null || family.plasma(previous + 1) == null || previous > 0 && family.plasma(previous) == null) { continue; }
				final int size = 2 + variation % 8;
				final var spawn = elites.get(variation % elites.size());
				final int[] classes = new int[size];
				final var allies = new ArrayList<Actor>();
				for (int slot = 0; slot < size; slot++)
				{
					final int level = 85 - slot;
					classes[slot] = roleAt(RAID_ROLES.get(slot == 0 ? 3 : slot == 3 ? 0 : slot), level);
					allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
				}
				final var phase = new AcademyScenarioSpec.Plasma(family.signal(), previous, bonus);
				final var opponents = List.of(new Npc(spawn.getId(), spawn.getLevel(), 1, false, null, 0, phase), near(81));
				final long seed = 68100L + index;
				final var recipe = new Recipe(arena, classes, new int[0], 85, opponents.size(), seed, "ordinary", AcademyMaguen068.SECONDS,
					false, seed, new AcademyScenarioSpec(allies, List.of(), opponents));
				final var objective = AcademyObjectivePlan.id("n-1", classes[0], 85, 85, skill.getId(), skill.getLevel(),
					skill.getId(), skill.getLevel(), 300, WeaponType.BOW) + "@o" + size + opponents.size();
				out.append("MAGUEN_SCENE\t").append(index).append('\t').append(phase.signal()).append('\t').append(previous).append('\t').append(bonus)
					.append('\t').append(MaguenPlasma.COLLECTOR).append('\t').append(spawn.getId()).append('\t').append(skill.getId())
					.append('\t').append(skill.getLevel()).append('\t').append(size).append('\n');
				add(out, "FIELD_MAGUEN_PLASMA", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
				variation++;
			}
		}
		return index;
	}

	private int addGroundHerbScenes(StringBuilder out, List<NpcTemplate> ordinary, int index)
	{
		final var sources = new TreeMap<Integer, NpcTemplate>();
		final var stock = ordinary.stream().filter(npc -> npc.getLevel() >= 1 && npc.getLevel() <= 83)
			.sorted(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(40 - npc.getLevel())).thenComparingInt(NpcTemplate::getId)).toList();
		for (var npc : stock)
		{
			for (int item : AcademyGroundHerb068.configuredDrops(npc))
			{
				if (AcademyGroundHerb068.groundItem(item)) { sources.putIfAbsent(item, npc); }
			}
		}
		out.append("GROUND_HERB_FIELDS\tseed\titem\tskill\trank\tnpc\tnpcLevel\tparty\trecipient\n");
		int variation = 0;
		for (var pair : sources.entrySet())
		{
			final int item = pair.getKey();
			final var ranks = AcademyGroundHerb068.ranks(item);
			if (ranks.isEmpty())
			{
				out.append("GROUND_HERB_BLOCKED\t").append(item).append("\tNO_ADMITTED_SELF_COMBAT_RANK\n");
				continue;
			}
			final var npc = pair.getValue();
			final int level = npc.getLevel() + 2;
			for (var rank : ranks)
			{
				out.append("GROUND_HERB_PROVIDER\t").append(item).append('\t').append(rank.getId()).append('\t').append(rank.getLevel())
					.append('\t').append(npc.getId()).append('\t').append(npc.getLevel()).append("\tPlayer.doPickupItem/ItemSkills\n");
				for (int size : new int[] { 1, 2 + variation % 8 })
				{
					final int[] classes = new int[size];
					final var allies = new ArrayList<Actor>();
					for (int slot = 0; slot < size; slot++)
					{
						final int allyLevel = Math.max(1, level - slot % 4);
						classes[slot] = roleAt(RAID_ROLES.get(slot), allyLevel);
						allies.add(new Actor(allyLevel, slot % 2 == 0 ? "ordinary" : "budget"));
					}
					final var dropper = new Npc(npc.getId(), npc.getLevel(), 70, false, null, item);
					final var opponents = List.of(dropper, near(npc.getLevel()));
					final long seed = 68100L + index;
					final var scene = new Recipe(arena, classes, new int[0], level, opponents.size(), seed, "ordinary",
						AcademyGroundHerb068.SECONDS, false, seed, new AcademyScenarioSpec(allies, List.of(), opponents));
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(), rank.getId(),
						rank.getLevel(), 22, WeaponType.SWORD) + "@o" + size + opponents.size();
					out.append("GROUND_HERB_SCENE\t").append(index).append('\t').append(item).append('\t').append(rank.getId()).append('\t')
						.append(rank.getLevel()).append('\t').append(npc.getId()).append('\t').append(npc.getLevel()).append('\t').append(size)
						.append('\t').append(rank.isRecoveryHerb() && size > 1 ? 1 : 0).append('\n');
					add(out, "GROUND_HERB_PICKUP", new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
				}
				variation++;
			}
		}
		return index;
	}

	private int addSocialPullScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<NpcTemplate> ordinary, int index)
	{
		final var byProfile = new TreeMap<Integer, List<NpcTemplate>>();
		for (var target : ordinary.stream().filter(AcademySocialPull068::caller).toList())
		{
			final int band = target.getLevel() / 8 * 10 + target.getClanHelpRange() / 70;
			if (byProfile.containsKey(band)) { continue; }
			final var neighbors = ordinary.stream().filter(candidate -> candidate != target && AcademySocialPull068.related(target, candidate))
				.sorted(Comparator.comparingInt((NpcTemplate candidate) -> Math.abs(candidate.getLevel() - target.getLevel()))
					.thenComparingInt(NpcTemplate::getId)).limit(3).toList();
			if (neighbors.isEmpty()) { continue; }
			final var roster = new ArrayList<NpcTemplate>();
			roster.add(target);
			roster.addAll(neighbors);
			byProfile.put(band, List.copyOf(roster));
		}
		final var packs = List.copyOf(byProfile.values());
		if (packs.isEmpty()) { return index; }
		out.append("FIELD_SOCIAL_PULL_FIELDS\tseed\tmode\tparty\tcaller\tlevel\tclanHelpRange\thelpers\n");
		for (int size = 1; size <= 9; size++)
		{
			final var pack = packs.get((size - 1) % packs.size());
			final var target = pack.getFirst();
			final int level = Math.max(49, target.getLevel() + size % 3);
			final int[] classes = new int[size];
			classes[0] = roleAt(PlayerClass.TRICKSTER, level);
			final var quietRank = curriculum.ordinaryBook(classes[0], level).stream()
				.filter(rank -> rank.getId() == AcademySocialPull068.TEMPTATION && rank.getLevel() == 1 && !rank.isPvPOnly()).findFirst().orElse(null);
			if (quietRank == null) { continue; }
			final var allies = new ArrayList<Actor>();
			allies.add(new Actor(level, "ordinary"));
			for (int slot = 1; slot < size; slot++)
			{
				final int allyLevel = level - slot % 4 - 1;
				classes[slot] = roleAt(RAID_ROLES.get(slot), allyLevel);
				allies.add(new Actor(allyLevel, slot % 2 == 0 ? "budget" : "ordinary"));
			}
			final int opponents = Math.min(pack.size(), 2 + size % 3);
			final long seed = 68100L + index;
			for (var mode : AcademyScenarioSpec.Pull.values())
			{
				final var npcs = new ArrayList<Npc>();
				npcs.add(new Npc(target.getId(), target.getLevel(), 1000, false, mode));
				for (var helper : pack.subList(1, opponents)) { npcs.add(new Npc(helper.getId(), helper.getLevel())); }
				final int skill = mode == AcademyScenarioSpec.Pull.TEMPTATION ? quietRank.getId() : 0, rank = skill == 0 ? 0 : quietRank.getLevel();
				final var scene = new Recipe(arena, classes, new int[0], level, opponents, seed, "ordinary",
					AcademySocialPull068.SECONDS, false, seed, new AcademyScenarioSpec(allies, List.of(), npcs));
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, skill, rank, skill, rank,
					AcademySocialPull068.OPENING_DISTANCE, WeaponType.CROSSBOW) + "@o" + size + opponents;
				out.append("FIELD_SOCIAL_PULL_SCENE\t").append(index).append('\t').append(mode).append('\t').append(size)
					.append('\t').append(target.getId()).append('\t').append(target.getLevel()).append('\t').append(target.getClanHelpRange())
					.append('\t').append(opponents - 1).append('\n');
				add(out, "FIELD_SOCIAL_PULL_" + mode.name(), new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addMagicResistanceScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<ItemTemplate> equipment,
		List<NpcTemplate> ordinary, Set<Skill> markers, int index)
	{
		final var sourceClass = PlayerClass.STORM_SCREAMER;
		final int sourceLevel = 76;
		final int defenderClass = PlayerClass.PHOENIX_KNIGHT.getId();
		final var pvpRank = curriculum.ordinaryBook(sourceClass.getId(), sourceLevel).stream()
			.filter(skill -> skill.getId() == 1239 && AcademyMagicResistance068.comparable(skill)).findFirst().orElse(null);
		final var weapon = AcademyActors.weaponFamily(sourceClass);
		out.append("MAGIC_RESISTANCE_FIELDS\tseed\titem\tgrade\tdomain\tcaster\tcasterLevel\tdefenderLevel\tskill\trank\n");
		for (var item : equipment.stream().filter(AcademyMagicResistance068::supplies).toList())
		{
			final int level = item.getCrystalType().getLevel() <= PhantomCombatStockLoadout.expertiseAt(PlayerClass.PHOENIX_KNIGHT, 82) ? 82 : 85;
			if (!AcademyEquipment066.allowsItemRankWearer(item, PlayerClass.PHOENIX_KNIGHT)
				|| item.getCrystalType().getLevel() > PhantomCombatStockLoadout.expertiseAt(PlayerClass.PHOENIX_KNIGHT, level)) { continue; }
			final var defender = new Actor(level, "ordinary",
				new Gear(List.of(new Piece(item.getId(), 0), new Piece(6364, 0)), List.of(), Shot.NONE, 0));
			final int expectedNpcLevel = level - 7;
			final var npc = ordinary.stream().filter(candidate -> Math.abs(candidate.getLevel() - expectedNpcLevel) <= 2
				&& magicResistanceNpcRank(candidate, level) != null)
				.min(Comparator.comparingInt((NpcTemplate candidate) -> Math.abs(candidate.getLevel() - expectedNpcLevel))
					.thenComparingInt(NpcTemplate::getId)).orElse(null);
			if (npc != null)
			{
				final var rank = magicResistanceNpcRank(npc, level);
				magicResistanceRow(out, index, item, "PVE", npc.getId(), npc.getLevel(), level, rank);
				index = addNpcCast(out, "MAGIC_RESISTANCE_PVE", index, new int[] { defenderClass }, List.of(defender),
					List.of(new Npc(npc.getId(), npc.getLevel())), "ordinary", 0, 0, rank);
			}
			if (pvpRank != null)
			{
				final var duel = recipe(new int[] { sourceClass.getId() }, List.of(new Actor(sourceLevel, "ordinary")),
					new int[] { defenderClass }, List.of(defender), List.of(), 68100L + index);
				final String objective = AcademyObjectivePlan.id("n-1", sourceClass.getId(), sourceLevel, sourceLevel, pvpRank.getId(),
					pvpRank.getLevel(), pvpRank.getId(), pvpRank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@p11";
				magicResistanceRow(out, index, item, "PVP", sourceClass.getId(), sourceLevel, level, pvpRank);
				add(out, "MAGIC_RESISTANCE_PVP", new Job(index++, 0, 0, false, duel, Phase.FIT, objective));
			}
			if (npc != null && pvpRank != null && item.hasSkills())
			{
				Arrays.stream(item.getSkills()).filter(holder -> holder.getSkillId() == AcademyMagicResistance068.MARKER)
					.map(holder -> SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel()))
					.filter(java.util.Objects::nonNull).forEach(markers::add);
			}
		}
		return index;
	}

	private static Skill magicResistanceNpcRank(NpcTemplate npc, int level)
	{
		return npcCastRanks(npc, NpcCastKind.DIRECT).stream().filter(AcademyMagicResistance068::comparable)
			.filter(rank -> rank.getMagicLevel() > level - 14 && rank.getMagicLevel() <= level - 4)
			.findFirst().orElse(null);
	}

	private static void magicResistanceRow(StringBuilder out, int index, ItemTemplate item, String domain, int caster,
		int casterLevel, int defenderLevel, Skill rank)
	{
		out.append("MAGIC_RESISTANCE_SCENE\t").append(index).append('\t').append(item.getId()).append('\t').append(item.getCrystalType())
			.append('\t').append(domain).append('\t').append(caster).append('\t').append(casterLevel).append('\t').append(defenderLevel)
			.append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\n');
	}

	private int addMoraleScenes(StringBuilder out, int index)
	{
		final var data = NpcData.getInstance();
		final var profiles = List.of(
			List.of(PlayerClass.CARDINAL, PlayerClass.PHOENIX_KNIGHT),
			List.of(PlayerClass.PHOENIX_KNIGHT, PlayerClass.DUELIST),
			List.of(PlayerClass.DREADNOUGHT, PlayerClass.PHOENIX_KNIGHT),
			List.of(PlayerClass.ARCANA_LORD, PlayerClass.EVA_TEMPLAR));
		final var equipment = List.of(new Piece(13457, 10), new Piece(13432, 6), new Piece(13438, 6), new Piece(13137, 6),
			new Piece(13439, 6), new Piece(13440, 6), new Piece(13471, 0));
		final var gear = new Gear(equipment, List.of(), Shot.SS, 32, List.of(), 1467);
		for (int tier = 0; tier <= 3; tier++)
		{
			final var rank = DragonValleyMorale.rank(Math.max(1, tier));
			final var source = data.getTemplate(tier <= 1 ? 22826 : tier == 2 ? 22823 : 22834);
			final var opponent = data.getTemplate(22826);
			if (!DragonValleyMorale.supplies(rank) || source == null || opponent == null
				|| !DragonValleyMorale.eligible(source.getId())) { continue; }
			final var npcs = List.of(new Npc(source.getId(), source.getLevel(), 1), new Npc(opponent.getId(), opponent.getLevel()));
			for (int size = tier == 0 ? 1 : 3; size <= (tier == 0 ? 3 : 9); size++)
			{
				final int[] classes = new int[size];
				final var allies = new ArrayList<Actor>(size);
				final var members = new ArrayList<DragonValleyMorale.Member>(size);
				for (int slot = 0; slot < size; slot++)
				{
					final int level = slot == 0 ? 85 : slot == 1 ? 82 : slot == 2 && tier > 0 ? 80 : 79 - slot % 4;
					final var role = slot == 0 ? PlayerClass.FORTUNE_SEEKER
						: slot < 3 ? profiles.get(tier).get(slot - 1) : RAID_ROLES.get(slot);
					classes[slot] = roleAt(role, level);
					allies.add(slot == 0 ? new Actor(level, "ordinary", gear) : new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
					members.add(new DragonValleyMorale.Member(PlayerClass.getPlayerClass(classes[slot]), level, true));
				}
				if (DragonValleyMorale.tier(members) != tier) { throw new IllegalStateException("ACADEMY_MORALE_PROFILE"); }
				final long seed = 68100L + index;
				final var cast = new NpcCast(0, 0, rank.getId(), rank.getLevel());
				final var recipe = new Recipe(arena, classes, new int[0], 85, npcs.size(), seed, "ordinary", 20, false, seed,
					new AcademyScenarioSpec(allies, List.of(), npcs, "ordinary", List.of(), cast));
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], 85, 85, rank.getId(), rank.getLevel(),
					rank.getId(), rank.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.SWORD) + "@o" + size + npcs.size();
				add(out, "FIELD_MORALE_" + tier, new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addFieldSupportProfile(StringBuilder out, int index, String axis, List<Npc> opponents, NpcCast cast, WeaponType weapon, PlayerClass leader)
	{
		final boolean bow = weapon == WeaponType.BOW;
		final var gear = cast.killReward() != null
			? new Gear(List.of(new Piece(bow ? 7575 : 6364, 0)), bow ? List.of(new Supply(1345, 32)) : List.of(), Shot.NONE, 0)
			: new Gear(List.of(new Piece(bow ? 13 : 1, 0)), bow ? List.of(new Supply(17, 32)) : List.of(), Shot.NONE, 0);
		for (int size = 1; size <= 9; size++)
		{
			final long seed = 68100L + index;
			final int[] classes = new int[size];
			final int level = 82;
			classes[0] = roleAt(leader, level);
			final var allies = new ArrayList<Actor>();
			allies.add(new Actor(level, "ordinary", gear));
			for (int slot = 1; slot < size; slot++)
			{
				final int allyLevel = 79 + slot % 6;
				classes[slot] = roleAt(RAID_ROLES.get(slot == 1 ? 0 : slot), allyLevel);
				allies.add(new Actor(allyLevel, slot % 2 == 0 ? "ordinary" : "budget"));
			}
			final var recipe = new Recipe(arena, classes, new int[0], level, opponents.size(), seed, "ordinary", 16, false, seed,
				new AcademyScenarioSpec(allies, List.of(), opponents, "ordinary", List.of(), cast));
			final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, cast.id(), cast.rank(),
				cast.id(), cast.rank(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + opponents.size();
			add(out, axis, new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		}
		return index;
	}

	private int addNpcCast(StringBuilder out, String axis, int index, int[] classes, List<Actor> actors, List<Npc> monsters,
		String encounter, int source, int recipient, Skill skill)
	{
		return addNpcCast(out, axis, index, classes, actors, monsters, encounter, source, recipient, skill, List.of());
	}

	private int addNaiaSelfDestruct(StringBuilder out, int index)
	{
		final var provider = NpcData.getInstance().getTemplate(NaiaSelfDestruct.MONSTER);
		final var rank = provider == null ? null : provider.getSkills().get(NaiaSelfDestruct.SKILL);
		if (!AcademyNaiaSelfDestruct068.supported(rank) || !provider.isType("Monster")) { return index; }
		final var primary = new Npc(provider.getId(), provider.getLevel(), 299);
		final var linked = new Npc(provider.getId(), provider.getLevel());
		for (int count = 1; count <= 9; count++)
		{
			final var actors = new ArrayList<Actor>(count);
			final var classes = new int[count];
			for (int slot = 0; slot < count; slot++)
			{
				final int level = 85 - slot;
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				actors.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
			}
			index = addNpcCast(out, "NAIA_SELF_DESTRUCT_SINGLE", index, classes, actors, List.of(primary), "ordinary", 0, 0, rank);
			index = addNpcCast(out, "NAIA_SELF_DESTRUCT_CHAIN", index, classes, actors, List.of(primary, linked), "ordinary", 0, 0, rank);
		}
		return index;
	}

	private int addNpcCast(StringBuilder out, String axis, int index, int[] classes, List<Actor> actors, List<Npc> monsters,
		String encounter, int source, int recipient, Skill skill, List<Status> statuses)
	{
		final var cast = new NpcCast(source, !skill.isPassive() && AcademyNpcScenario068.self(skill) ? -1 : recipient, skill.getId(), skill.getLevel());
		return addNpcCast(out, axis, index, classes, actors, monsters, encounter, skill, statuses, cast);
	}

	private int addNpcCast(StringBuilder out, String axis, int index, int[] classes, List<Actor> actors, List<Npc> monsters,
		String encounter, Skill skill, List<Status> statuses, NpcCast cast)
	{
		final int level = actors.getFirst().level();
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, new int[0], level, monsters.size(), seed, "ordinary", AcademyNpcScenario068.castDurationSeconds(skill), false, seed,
			new AcademyScenarioSpec(actors, List.of(), monsters, encounter, statuses, cast));
		final char domain = npcDomain(encounter);
		final int distance = AcademyNpcScenario068.restoredNpcStrike(skill) && skill.getCastRange() >= 600
			? actors.size() == 1 ? 280 : 240 : skill.getId() == 5868 && AcademySeedInfinity068.template(encounter) > 0
				? 280 : AcademyNpcScenario068.OPENING_DISTANCE;
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, skill.getId(), skill.getLevel(),
			skill.getId(), skill.getLevel(), distance, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0])))
			+ "@" + domain + actors.size() + monsters.size();
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private static char npcDomain(String encounter)
	{
		return switch (encounter)
		{
			case "blue" -> 'b';
			case "red" -> 'r';
			case "raid:stock" -> 't';
			default -> 'o';
		};
	}

	private int addAgathionScenes(StringBuilder out, int index, Set<Skill> visuals)
	{
		final var bracelets = ItemData.getInstance().getAllArmors().stream().filter(AcademyEquipment066::candidate)
			.filter(item -> item.hasSkills() && (item.getBodyPart() == BodyPart.L_BRACELET || item.getBodyPart() == BodyPart.R_BRACELET))
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		for (var item : bracelets)
		{
			final var skills = Arrays.stream(item.getSkills()).filter(java.util.Objects::nonNull)
				.map(holder -> SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel()))
				.filter(java.util.Objects::nonNull).distinct().sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
			final var gear = new Gear(List.of(new Piece(item.getId(), 0)), List.of(), Shot.NONE, 0);
			for (var summoning : skills)
			{
				final int agathion = AcademyScenario066.agathionSummonId(summoning);
				if (agathion <= 0) { continue; }
				index = addAgathionAction(out, "AGATHION_SUMMON", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, summoning, List.of(), false);
				index = addAgathionAction(out, "AGATHION_SUMMON", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, summoning, List.of(), true);
				final var steps = List.of(Status.agathion(0, summoning.getId(), summoning.getLevel(), agathion));
				for (var skill : skills)
				{
					if (skill.requiredAgathionId() == agathion && agathionPresentation(skill)) { visuals.add(skill); }
					if (!skill.isActive() || skill.isToggle() || !AcademyScenario066.safeCast(skill)) { continue; }
					final boolean release = AcademyMechanics.bindings(skill).stream().anyMatch(binding -> binding.handler().equals("UnsummonAgathion"));
					if (release)
					{
						index = addAgathionAction(out, "AGATHION_RELEASE", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, skill, steps, false);
						index = addAgathionAction(out, "AGATHION_RELEASE", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, skill, steps, true);
					}
					else if (skill.requiredAgathionId() == agathion && nativeRank(skill, false)
						&& !restoredAgathionBuff(skill) && !ACCESSORY_RECOVERY_RANKS.contains(skill.getId()))
					{
						if (!skill.isPvPOnly())
						{ index = addAgathionAction(out, "AGATHION_CONDITIONAL", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, skill, steps, false); }
						index = addAgathionAction(out, "AGATHION_CONDITIONAL", index, gear, PlayerClass.FIGHTER, WeaponType.NONE, skill, steps, true);
					}
				}
			}
		}
		return index;
	}

	private static boolean agathionPresentation(Skill skill)
	{
		final int id = skill.getId();
		// Audited client performances for the twelve Soul Avatars and the Three-headed Dragon.
		return (id >= 23141 && id <= 23152 || id == 23181) && skill.getLevel() == 1 && skill.isActive()
			&& !skill.isContinuous() && !skill.hasNegativeEffect() && skill.getTargetType() == TargetType.SELF && skill.getEffectPoint() == 0
			&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER);
	}

	static boolean restoredAgathionBuff(Skill skill)
	{
		final int id = skill.getId();
		return id >= 23217 && id <= 23237 && id % 2 == 1 && skill.getLevel() == 1;
	}

	static final int AGATHION_TAUNT = 23124;
	static final int OUTSIDER_BUFF = 23153;

	private int addRestoredAgathionTaunt(StringBuilder out, int index, List<NpcTemplate> bosses)
	{
		final var bracelet = ItemData.getInstance().getTemplate(20774);
		final var skills = SkillData.getInstance();
		final var taunt = skills.getExactSkill(AGATHION_TAUNT, 1);
		final var summon = skills.getExactSkill(21142, 1);
		if (taunt == null || summon == null || !AcademyScenario066.safeCast(taunt) || !taunt.hasNegativeEffect()
			|| taunt.requiredAgathionId() != AcademyScenario066.agathionSummonId(summon)
			|| taunt.requiredAgathionId() <= 0) { return index; }
		final var ranks = AcademyEquipment066.itemRanks(bracelet);
		if (ranks.stream().noneMatch(entry -> entry.minimumEnchant() == 0 && entry.skill() == taunt)
			|| ranks.stream().noneMatch(entry -> entry.minimumEnchant() == 0 && entry.skill() == summon)) { return index; }
		final var gear = new Gear(List.of(new Piece(79, 0), new Piece(358, 0), new Piece(2380, 0),
			new Piece(2416, 0), new Piece(bracelet.getId(), 0)), List.of(), Shot.NONE, 0);
		final var setup = List.of(Status.agathion(0, summon.getId(), summon.getLevel(), taunt.requiredAgathionId()));
		for (int size = 1; size <= 9; size++)
		{
			final var allies = actors(size, size - 1);
			final var classes = Arrays.copyOf(HIGH_ROSTER, size);
			index = addAgathionPartyAction(out, "RESTORED_AGATHION_TAUNT_PVE", index, classes.clone(), allies, new int[0], List.of(),
				size == 1 ? List.of(near(78)) : List.of(near(79), near(77), near(76)), "ordinary", gear, setup, taunt);
			final int rivals = size == 1 ? 1 : 2;
			index = addAgathionPartyAction(out, "RESTORED_AGATHION_TAUNT_PVP", index, classes, allies, Arrays.copyOfRange(HIGH_ROSTER, 1, 1 + rivals),
				actors(rivals, 3), List.of(), "ordinary", gear, setup, taunt);
		}
		for (boolean guarded : List.of(false, true))
		{
			final var boss = bosses.stream().filter(candidate -> (bossRoster(candidate).size() > 1) == guarded)
				.min(Comparator.comparingInt((NpcTemplate candidate) -> Math.abs(candidate.getLevel() - 80)).thenComparingInt(NpcTemplate::getId))
				.orElse(null);
			if (boss == null) { continue; }
			final var roster = bossRoster(boss);
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final var scene = raidScene(roster, size, 68100L + index);
				index = addAgathionPartyAction(out, guarded ? "RESTORED_AGATHION_TAUNT_RAID_GUARDED" : "RESTORED_AGATHION_TAUNT_RAID_UNGUARDED", index, scene.leftClasses(),
					scene.setup().left(), new int[0], List.of(), roster, "raid:stock", gear, setup, taunt);
			}
		}
		return index;
	}

	private int addAgathionPartyAction(StringBuilder out, String axis, int index, int[] classes, List<Actor> actors, int[] rivalClasses,
		List<Actor> rivals, List<Npc> enemies, String encounter, Gear gear, List<Status> statuses, Skill skill)
	{
		final var roster = new ArrayList<>(actors);
		final var actor = actors.getFirst();
		final int level = actor.level();
		classes[0] = roleAt(PlayerClass.PHOENIX_KNIGHT, level);
		roster.set(0, new Actor(level, actor.loadout(), gear));
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, rivalClasses, level, enemies.size(), seed, "ordinary", 18, false, seed,
			new AcademyScenarioSpec(roster, rivals, enemies, encounter, statuses));
		final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, skill.getId(), skill.getLevel(),
			skill.getId(), skill.getLevel(), 22, WeaponType.SWORD)
			+ "@" + (rivals.isEmpty() ? npcDomain(encounter) : 'p') + classes.length + Math.max(rivals.size(), enemies.size());
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addRestoredAgathionBuffs(StringBuilder out, int index)
	{
		final var stock = ItemData.getInstance().getAllArmors().stream().filter(AcademyEquipment066::itemRankCandidate)
			.filter(item -> item.getBodyPart() == BodyPart.L_BRACELET).sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		for (var bracelet : stock)
		{
			final var ranks = AcademyEquipment066.itemRanks(bracelet);
			for (var entry : ranks)
			{
				final var buff = entry.skill();
				if (!restoredAgathionBuff(buff) || !AcademyScenario066.nativeStatus(buff) || !nativeRank(buff, false)) { continue; }
				final int agathion = buff.requiredAgathionId();
				final var summons = ranks.stream().map(AcademyEquipment066.ItemRank::skill)
					.filter(skill -> agathion > 0 && AcademyScenario066.agathionSummonId(skill) == agathion).findFirst().orElse(null);
				if (summons == null)
				{
					directItemBlocked(out, bracelet, entry, "EXACT_AGATHION_SOURCE_REQUIRED");
					continue;
				}
				// A lawful B-grade melee loadout gives the PvE recipient time to receive a real counterattack.
				final var gear = new Gear(List.of(new Piece(79, 0), new Piece(358, 0), new Piece(2380, 0),
					new Piece(2416, 0), new Piece(bracelet.getId(), 0)), List.of(), Shot.NONE, 0);
				final var clazz = buff.getId() == 23217 ? PlayerClass.PHOENIX_KNIGHT : PlayerClass.DUELIST;
				final var steps = List.of(Status.agathion(0, summons.getId(), summons.getLevel(), agathion));
				index = addAgathionAction(out, "RESTORED_AGATHION_BUFF_PVE", index, gear, clazz, WeaponType.SWORD, buff, steps, false);
				index = addAgathionAction(out, "RESTORED_AGATHION_BUFF_PVP", index, gear, clazz, WeaponType.SWORD, buff, steps, true);
			}
		}
		return index;
	}

	private record OutsiderBracelet(Gear gear, Status summon) { }

	private int addOutsiderBuffs(StringBuilder out, List<NpcTemplate> bosses, int index)
	{
		final var rank = SkillData.getInstance().getExactSkill(OUTSIDER_BUFF, 1);
		if (rank == null || !AcademyScenario066.nativeStatus(rank)) { return index; }
		final var sources = new ArrayList<OutsiderBracelet>();
		for (var bracelet : ItemData.getInstance().getAllArmors().stream()
			.filter(item -> item.getBodyPart() == BodyPart.L_BRACELET && AcademyEquipment066.itemRankCandidate(item))
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final var ranks = AcademyEquipment066.itemRanks(bracelet);
			if (ranks.stream().noneMatch(entry -> entry.minimumEnchant() == 0 && entry.skill() == rank)) { continue; }
			final var summon = ranks.stream().filter(entry -> entry.minimumEnchant() == 0
				&& AcademyScenario066.agathionSummonId(entry.skill()) > 0).map(AcademyEquipment066.ItemRank::skill).findFirst().orElse(null);
			if (summon == null) { continue; }
			final var state = Status.agathion(0, summon.getId(), summon.getLevel(), AcademyScenario066.agathionSummonId(summon));
			final var gear = new Gear(List.of(new Piece(79, 0), new Piece(358, 0), new Piece(2380, 0),
				new Piece(2416, 0), new Piece(bracelet.getId(), 0)), List.of(), Shot.NONE, 0);
			sources.add(new OutsiderBracelet(gear, state));
			out.append("AGATHION_OUTSIDER_SOURCE\t").append(bracelet.getId()).append('\t')
				.append(state.id()).append('\t').append(state.agathionId()).append('\n');
			index = addAgathionAction(out, "AGATHION_OUTSIDER_PVE", index, gear, PlayerClass.PHOENIX_KNIGHT, WeaponType.SWORD, rank,
				List.of(state), false);
			index = addAgathionAction(out, "AGATHION_OUTSIDER_PVP", index, gear, PlayerClass.PHOENIX_KNIGHT, WeaponType.SWORD, rank,
				List.of(state), true);
		}
		if (sources.isEmpty()) { return index; }
		for (int size = 2; size <= 9; size++)
		{
			final var source = sources.get((size - 2) % sources.size());
			final var actors = actors(size, size - 1);
			final var monsters = size % 2 == 0 ? List.of(near(79)) : List.of(near(79), near(77), near(76));
			index = addAgathionPartyAction(out, "AGATHION_OUTSIDER_PARTY", index, Arrays.copyOf(HIGH_ROSTER, size), actors,
				new int[0], List.of(), monsters, "ordinary", source.gear(), List.of(source.summon()), rank);
		}
		for (boolean guards : List.of(false, true))
		{
			final var boss = bosses.stream().filter(candidate -> (bossRoster(candidate).size() > 1) == guards)
				.min(Comparator.comparingInt((NpcTemplate candidate) -> Math.abs(candidate.getLevel() - 80)).thenComparingInt(NpcTemplate::getId))
				.orElse(null);
			if (boss == null) { continue; }
			final var roster = bossRoster(boss);
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final var source = sources.get((size - AcademyScenarioSpec.MIN_RAID_PARTY + (guards ? 4 : 0)) % sources.size());
				final var base = raidScene(roster, size, 68100L + index);
				index = addAgathionPartyAction(out, guards ? "AGATHION_OUTSIDER_RAID_GUARDED" : "AGATHION_OUTSIDER_RAID_UNGUARDED",
					index, base.leftClasses(), base.setup().left(), new int[0], List.of(), roster, "raid:stock", source.gear(), List.of(source.summon()), rank);
			}
		}
		return index;
	}

	private int addAgathionAction(StringBuilder out, String axis, int index, Gear gear, PlayerClass ownerClass, WeaponType weapon, Skill skill,
		List<Status> steps, boolean pvp)
	{
		final int clazz = ownerClass.getId();
		final int rival = weapon == WeaponType.NONE ? clazz : PlayerClass.PHOENIX_KNIGHT.getId();
		final boolean ally = switch (AcademyScenario066.target(skill))
		{
			case ALLY, DEAD_ALLY -> true;
			default -> false;
		};
		final var owner = new Actor(85, "ordinary", gear);
		final var actors = ally ? List.of(owner, new Actor(83, "ordinary")) : List.of(owner);
		final var enemies = pvp ? List.of(new Actor(81, "budget")) : List.<Actor>of();
		final var monsters = pvp ? List.<Npc>of() : List.of(near(81));
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, ally ? new int[] { clazz, clazz } : new int[] { clazz }, pvp ? new int[] { rival } : new int[0],
			85, monsters.size(), seed, "ordinary", 18, false, seed, new AcademyScenarioSpec(actors, enemies, monsters, "ordinary", steps));
		final String objective = AcademyObjectivePlan.id("n-1", clazz, 85, 85, skill.getId(), skill.getLevel(),
			skill.getId(), skill.getLevel(), 22, weapon) + (pvp ? "@p" : "@o") + actors.size() + "1";
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addTalismanScenes(StringBuilder out, int index)
	{
		final var resourceProfiles = new HashSet<String>();
		final var talismans = ItemData.getInstance().getAllArmors().stream().filter(AcademyEquipment066::talisman)
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		for (var item : talismans)
		{
			final int id = item.getId();
			final int clazz = equipmentClass(item);
			add(out, "TALISMAN_EQUIP", index, gearScene(clazz, talismanGear(id, -1), index));
			index++;
			for (var holder : item.getSkills())
			{
				final var skill = holder == null ? null : SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
				if (skill == null || !skill.isActive() || skill.isToggle() || !nativeRank(skill, false) || !AcademyScenario066.safeCast(skill)) { continue; }
				final var target = AcademyScenario066.target(skill);
				final boolean pvpOnly = skill.isPvPOnly() || target == AcademyScenario066.Target.ENEMY_SUMMON;
				final boolean pveOnly = switch (skill.getTargetType())
				{
					case CORPSE_MOB, AREA_CORPSE_MOB, AURA_CORPSE_MOB -> true;
					default -> false;
				};
				for (boolean pvp : pvpOnly ? List.of(true) : pveOnly ? List.of(false) : List.of(false, true))
				{
					index = addTalismanAction(out, "TALISMAN_ACTION", index, item, skill, pvp, -1);
					final int cost = item.useSkillDisTime();
					if (cost > 0 && cost <= item.getDuration() && resourceProfiles.add(target + "/" + cost + "/" + pvp))
					{
						index = addTalismanAction(out, "TALISMAN_LAST_CHARGE", index, item, skill, pvp, cost);
						if (cost > 1) { index = addTalismanAction(out, "TALISMAN_INSUFFICIENT", index, item, skill, pvp, cost - 1); }
					}
				}
			}
		}
		return index;
	}

	private static Gear talismanGear(int item, int mana)
	{
		return new Gear(List.of(new Piece(9589, 0), new Piece(item, 0, List.of(), null, mana)), List.of(), Shot.NONE, 0);
	}

	private int addTalismanAction(StringBuilder out, String axis, int index, ItemTemplate item, Skill skill, boolean pvp, int mana)
	{
		final int clazz = equipmentClass(item);
		final var target = AcademyScenario066.target(skill);
		final boolean ally = target == AcademyScenario066.Target.ALLY || target == AcademyScenario066.Target.DEAD_ALLY;
		final int[] classes = ally ? new int[] { clazz, PlayerClass.FIGHTER.getId() } : new int[] { clazz };
		final var focal = new Actor(85, "ordinary", talismanGear(item.getId(), mana));
		final var actors = ally ? List.of(focal, new Actor(83, "budget")) : List.of(focal);
		final var recipe = recipe(classes, actors, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			pvp ? List.of(new Actor(81, "budget")) : List.of(), pvp ? List.of() : List.of(near(81)), 68100L + index);
		final String objective = AcademyObjectivePlan.id("n-1", clazz, 85, 85, skill.getId(), skill.getLevel(),
			skill.getId(), skill.getLevel(), 22, WeaponType.NONE) + (pvp ? "@p" : "@o") + actors.size() + "1";
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addLinkedStatusScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index, Map<String, Recipe> mixedProviders)
	{
		final var checked = new IdentityHashMap<Skill, Boolean>();
		final var planned = new HashSet<String>();
		for (var rank : curriculum.linkedObjectives())
		{
			final var skill = rank.command();
			if (skill == null || !checked.computeIfAbsent(skill, AcademyScenario066::nativeStatus)) { continue; }
			final var type = skill.getTargetType();
			final int target = type == TargetType.PARTY ? 1 : type == TargetType.OWNER_PET ? 0 : statusRecipient(skill);
			if (target < 0) { continue; }
			final int ownerLevel = rank.firstLevel();
			final var link = exactCompanion(rank);
			if (link == null) { continue; }
			if (!planned.add(rank.clazz() + "/" + ownerLevel + "/" + link + "/" + skill.getId() + "/" + skill.getLevel())) { continue; }
			final boolean ally = !skill.isDebuff() && target == 1;
			final int[] classes = ally ? new int[] { rank.clazz(), PlayerClass.FIGHTER.getId() } : new int[] { rank.clazz() };
			final var actors = ally ? List.of(new Actor(ownerLevel, "ordinary"), new Actor(Math.max(1, ownerLevel - 2), "ordinary"))
				: List.of(new Actor(ownerLevel, "ordinary"));
			final var status = new Status(0, target, skill.getId(), skill.getLevel(), true, false, 0, link,
				target == 0 && type != TargetType.OWNER_PET ? link : null);
			for (boolean pvp : skill.isPvPOnly() ? List.of(true) : List.of(false, true))
			{
				final var recipe = statusRecipe(pvp, classes, actors, List.of(status), 68100L + index);
				add(out, "LINKED_STATUS", index, recipe);
				rememberMixedProvider(mixedProviders, recipe, skill);
				index++;
			}
		}
		return index;
	}

	private static Link exactCompanion(AcademySkillCurriculum.Linked row)
	{
		final String source = row.source();
		if (source.startsWith("s"))
		{
			final int sep = source.indexOf(':');
			return new Link(false, Integer.parseInt(source.substring(1, sep)), Integer.parseInt(source.substring(sep + 1)));
		}
		final int item = Integer.parseInt(source.substring(1));
		final var data = PetDataTable.getInstance().getPetDataByItemId(item);
		final int limit = Math.min(row.firstLevel(), data.getMaxLevel());
		final int level = java.util.stream.IntStream.rangeClosed(data.isSynchLevel() || row.command() == null ? limit : data.getMinLevel(), limit)
			.filter(candidate -> data.getPetLevelData(candidate) != null
				&& (row.command() == null || AcademyLinked066.petSkills(data, candidate).contains(row.command()))).findFirst().orElse(0);
		return level == 0 ? null : new Link(true, item, level);
	}

	private int addBeastShotScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<AcademyEquipment066.ShotSource> items, int index)
	{
		final var witnesses = new LinkedHashMap<String, AcademySkillCurriculum.Linked>();
		for (var row : curriculum.linkedObjectives())
		{
			final int level = Math.max(row.firstLevel(), 40);
			if (level > row.lastLevel()) { continue; }
			final var witness = new AcademySkillCurriculum.Linked(row.clazz(), level, row.lastLevel(), row.source(), row.command());
			if (exactCompanion(witness) == null) { continue; }
			final var skill = row.command();
			if (skill == null || skill.useSpiritShot() && skill.isMagic() && skill.isDamage() && !skill.isPvPOnly()
				&& skill.getTargetType() == TargetType.ONE && AcademyScenario066.safeCast(skill))
			{ witnesses.putIfAbsent(row.source().charAt(0) + "/" + (skill != null), witness); }
		}
		for (var row : witnesses.values())
		{
			final var link = exactCompanion(row);
			final boolean magic = row.command() != null;
			final int cost = beastShotCost(link, magic);
			if (cost <= 0) { continue; }
			for (boolean pvp : List.of(false, true))
			{
				index = addBeastShotScene(out, row, pvp, index, new BeastShots(link, Shot.NONE, 0, 0, false));
				boolean empty = false;
				for (var item : items)
				{
					if ((item.mode() != Shot.SS) != magic) { continue; }
					final int id = item.item().getId();
					if (!empty)
					{
						index = addBeastShotScene(out, row, pvp, index, new BeastShots(link, item.mode(), id, 0, true));
						if (cost > 1) { index = addBeastShotScene(out, row, pvp, index, new BeastShots(link, item.mode(), id, cost - 1, true)); }
						index = addBeastShotScene(out, row, pvp, index, new BeastShots(link, item.mode(), id, cost, true));
						empty = true;
					}
					index = addBeastShotScene(out, row, pvp, index, new BeastShots(link, item.mode(), id, 64, false));
					index = addBeastShotScene(out, row, pvp, index, new BeastShots(link, item.mode(), id, 64, true));
				}
			}
		}
		return index;
	}

	private static int beastShotCost(Link link, boolean magic)
	{
		if (link.pet())
		{
			final var data = PetDataTable.getInstance().getPetDataByItemId(link.id()).getPetLevelData(link.rank());
			return magic ? data.getPetSpiritShot() : data.getPetSoulShot();
		}
		final var creature = AcademyLinked066.servitor(SkillData.getInstance().getExactSkill(link.id(), link.rank()));
		return Math.max(1, magic ? creature.getSpiritShot() : creature.getSoulShot());
	}

	private int addBeastShotScene(StringBuilder out, AcademySkillCurriculum.Linked row, boolean pvp, int index, BeastShots shots)
	{
		final int level = row.firstLevel();
		final int targetLevel = Math.clamp(level + (pvp ? 3 : -2), 1, 85);
		final var actors = List.of(new Actor(level, "ordinary", null, shots));
		final var recipe = recipe(new int[] { row.clazz() }, actors, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			pvp ? List.of(new Actor(targetLevel, "budget")) : List.of(), pvp ? List.of() : List.of(near(targetLevel)), 68100L + index);
		final int id = row.command() == null ? 0 : row.command().getId(), rank = row.command() == null ? 0 : row.command().getLevel();
		final String objective = AcademyObjectivePlan.id("n-1", row.clazz(), level, level, id, rank, id, rank, 22,
			AcademyActors.weaponFamily(PlayerClass.getPlayerClass(row.clazz()))) + (pvp ? "@p11!" : "@o11!") + row.source();
		add(out, "LINKED_BEAST_SHOT", new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addStatusProviderScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index, Map<String, Recipe> mixedProviders)
	{
		final var checked = new IdentityHashMap<Skill, Boolean>();
		final var planned = new HashSet<String>();
		for (var route : List.of(curriculum.conditionalObjectives(), curriculum.forgottenScrollObjectives()))
		{
			for (var rank : route)
			{
				final var skill = rank.skill();
				if (!checked.computeIfAbsent(skill, AcademyScenario066::conditionalStatus)
					|| statusRecipient(skill) < 0 || !planned.add(rank.clazz() + "/" + skill.getId() + "/" + skill.getLevel())) { continue; }
				index = addProviderStatus(out, "ACQUIRED_STATUS", index, rank.clazz(), rank.firstLevel(), skill, true, 0, mixedProviders);
			}
		}
		for (var action : AcademyConsumables066.definitions())
		{
			final var skill = action.skill();
			if (restoredStockItemAxis(action).isEmpty() && AcademyScenario066.nativeStatus(skill) && statusRecipient(skill) >= 0)
			{
				final int level = java.util.stream.IntStream.rangeClosed(1, 85).filter(skill::matchesScalarLevelRange).max().orElse(85);
				index = addProviderStatus(out, "ITEM_STATUS", index, PlayerClass.FIGHTER.getId(), level, skill, false, action.item(), mixedProviders);
			}
		}
		return index;
	}

	private int addProviderStatus(StringBuilder out, String axis, int index, int clazz, int level, Skill skill, boolean acquire, int item,
		Map<String, Recipe> mixedProviders)
	{
		final int target = statusRecipient(skill);
		final boolean ally = !skill.isDebuff() && target == 1;
		final int[] classes = ally ? new int[] { clazz, PlayerClass.FIGHTER.getId() } : new int[] { clazz };
		final var actors = ally ? List.of(new Actor(level, "ordinary"), new Actor(Math.max(1, level - 2), "ordinary"))
			: List.of(new Actor(level, "ordinary"));
		for (boolean pvp : skill.isPvPOnly() ? List.of(true) : List.of(false, true))
		{
			final var status = new Status(0, target, skill.getId(), skill.getLevel(), true, acquire, item);
			final var recipe = statusRecipe(pvp, classes, actors, List.of(status), 68100L + index);
			add(out, axis, index, recipe);
			rememberMixedProvider(mixedProviders, recipe, skill);
			index++;
		}
		return index;
	}

	private record BuffCaster(int clazz, int level, Skill skill) { }

	private int addCubicScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var seen = new HashSet<String>();
		final var cubicIds = new IdentityHashMap<Skill, Integer>();
		final int debuffer = PlayerClass.SHILLIEN_SAINT.getId();
		final int debufferLevel = 83;
		final var stigma = curriculum.ordinaryBook(debuffer, debufferLevel).stream()
			.filter(skill -> skill.getId() == 1539 && AcademyScenario066.nativeStatus(skill) && skill.canBeDispeled())
			.findFirst().orElseThrow(() -> new IllegalStateException("ACADEMY_CUBIC_STIGMA_SOURCE"));
		final var source = new BuffCaster(debuffer, debufferLevel, stigma);
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					final int id = cubicIds.computeIfAbsent(skill, AcademyScenario066::cubicId);
					if (id > 0 && seen.add(profession.id() + "/" + skill.getId() + "/" + skill.getLevel()))
					{ index = addCubicRank(out, index, new BuffCaster(profession.id(), level, skill), id, source); }
				}
			}
		}
		for (var row : curriculum.conditionalObjectives())
		{
			final var skill = row.skill();
			final int id = cubicIds.computeIfAbsent(skill, AcademyScenario066::cubicId);
			if (id > 0 && seen.add(row.clazz() + "/" + skill.getId() + "/" + skill.getLevel()))
			{ index = addCubicRank(out, index, new BuffCaster(row.clazz(), row.firstLevel(), skill), id, source); }
		}
		return index;
	}

	private int addCubicRank(StringBuilder out, int index, BuffCaster caster, int id, BuffCaster debuffer)
	{
		final Skill skill = caster.skill();
		final var actions = Cubic.actionReferences(id, Cubic.actionLevel(skill.getLevel()));
		if (actions.isEmpty() || !AcademyScenario066.safeCast(skill)) { return index; }
		final boolean mass = skill.getTargetType() == TargetType.PARTY;
		final boolean healing = actions.stream().anyMatch(holder -> holder.getSkillId() == Cubic.SKILL_CUBIC_HEAL);
		final boolean attack = actions.stream().anyMatch(holder -> holder.getSkillId() != Cubic.SKILL_CUBIC_HEAL);
		for (boolean pvp : List.of(false, true))
		{
			if (attack) { index = addCubicScene(out, index, caster, mass ? 3 : 1, pvp, CubicMode.ATTACK, null); }
			if (healing)
			{
				for (int size : new int[] { 1, 2 }) { index = addCubicScene(out, index, caster, size, pvp, CubicMode.HEAL, null); }
			}
		}
		if (Cubic.curesDebuffs(id)) { index = addCubicScene(out, index, caster, 1, true, CubicMode.CURE, debuffer); }
		return index;
	}

	private int addCubicScene(StringBuilder out, int index, BuffCaster caster, int allies, boolean pvp, CubicMode mode, BuffCaster debuffer)
	{
		final int level = caster.level(), foeLevel = debuffer == null ? Math.clamp(level + (pvp ? 2 : -2), 1, 85) : debuffer.level();
		final int[] classes = new int[allies];
		final var actors = new ArrayList<Actor>();
		classes[0] = caster.clazz();
		actors.add(new Actor(level, "ordinary"));
		for (int slot = 1; slot < allies; slot++)
		{
			classes[slot] = slot == 1 ? PlayerClass.FIGHTER.getId() : PlayerClass.MAGE.getId();
			actors.add(new Actor(Math.max(1, level - slot), "budget"));
		}
		final long seed = 68100L + index;
		final var statuses = debuffer == null ? List.<Status>of()
			: List.of(new Status(allies, 0, debuffer.skill().getId(), debuffer.skill().getLevel(), true));
		final var setup = new AcademyScenarioSpec(actors, pvp ? List.of(new Actor(foeLevel, "ordinary")) : List.of(),
			pvp ? List.of() : List.of(near(foeLevel)), "ordinary", statuses, null, null, null, mode);
		final var recipe = new Recipe(arena, classes, pvp ? new int[] { debuffer == null ? PlayerClass.FIGHTER.getId() : debuffer.clazz() } : new int[0],
			level, setup.npcs().size(), seed, "ordinary", 12, false, seed, setup);
		return addExactAction(out, "CUBIC_" + mode, index, caster.skill(), recipe);
	}

	private int addNpcSupportScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var lifeCubic = SkillData.getInstance().getExactSkill(NpcSupportMagic.LIFE_CUBIC, 1);
		if (lifeCubic == null || AcademyScenario066.cubicId(lifeCubic) != Cubic.LIFE_CUBIC)
		{ throw new IllegalStateException("ACADEMY_STOCK_SUPPORT_CUBIC"); }
		final var cataloguedSummons = new IdentityHashMap<Skill, Boolean>();
		for (var profession : curriculum.professions())
		{
			final var clazz = PlayerClass.getPlayerClass(profession.id());
			final var representatives = new java.util.EnumMap<NpcSupportMagic.Route, Set<NpcSupportMagic.Plan>>(NpcSupportMagic.Route.class);
			final var servitors = new HashSet<List<Integer>>();
			for (int level = Math.max(6, profession.firstLevel()); level <= Math.min(75, profession.lastLevel()); level++)
			{
				for (var route : NpcSupportMagic.Route.values())
				{
					final var plan = NpcSupportMagic.plan(route, clazz, level, false, false, false);
					if (plan.admission() != NpcSupportMagic.Admission.ALLOWED) { continue; }
					final boolean newProfile = representatives.computeIfAbsent(route, _ -> new HashSet<>()).add(plan);
					if (newProfile || clazz == PlayerClass.FIGHTER || clazz == PlayerClass.MAGE || level == 39 || level == 40 || level == 75)
					{
						final var grant = new SupportGrant(route, null);
						index = addNpcSupportPair(out, index, profession.id(), level, grant, null);
						if (plan.cubic()) { index = addNpcSupportPair(out, index, profession.id(), level, grant, lifeCubic); }
					}
				}
				for (var summon : curriculum.ordinaryBook(profession.id(), level))
				{
					if (!cataloguedSummons.computeIfAbsent(summon, skill -> skill.isActive() && AcademyScenario066.safeCast(skill)
						&& AcademyLinked066.servitor(skill) != null)) { continue; }
					for (var route : NpcSupportMagic.Route.values())
					{
						final var plan = NpcSupportMagic.plan(route, clazz, level, true, true, false);
						final int haste = plan.buffs().isEmpty() ? 0 : plan.buffs().getLast();
						if (plan.admission() == NpcSupportMagic.Admission.ALLOWED
							&& servitors.add(List.of(route.ordinal(), summon.getId(), summon.getLevel(), haste)))
						{
							final var grant = new SupportGrant(route, new Link(false, summon.getId(), summon.getLevel()));
							index = addNpcSupportPair(out, index, profession.id(), level, grant, null);
						}
					}
				}
			}
		}
		return index;
	}

	private int addNpcSupportPair(StringBuilder out, int index, int clazz, int level, SupportGrant grant, Skill lifeCubic)
	{
		final String axis = lifeCubic != null ? "NPC_SUPPORT_CUBIC" : grant.servitor() != null ? "NPC_SUPPORT_SERVITOR" : "NPC_SUPPORT_PLAYER";
		for (boolean pvp : List.of(false, true))
		{
			final int foeLevel = pvp ? level + 2 : level - 2;
			final long seed = 68100L + index;
			final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")),
				pvp ? List.of(new Actor(foeLevel, "ordinary")) : List.of(), pvp ? List.of() : List.of(near(foeLevel)),
				"ordinary", List.of(), null, null, null, null, grant);
			final var recipe = new Recipe(arena, new int[] { clazz }, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
				level, setup.npcs().size(), seed, "ordinary", lifeCubic == null ? 10 : 17, false, seed, setup);
			index = addExactAction(out, axis, index, lifeCubic, recipe);
		}
		return index;
	}

	private int addPetMealScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		for (var data : PetDataTable.getInstance().definitions())
		{
			if (!AcademyLinked066.available(data) || PetDataTable.getInstance().getPetDataByItemId(data.getItemId()) != data) { continue; }
			final int level = data.getMinLevel();
			final var nativeLevel = data.getPetLevelData(level);
			if (nativeLevel == null || level < 1 || level > 85 || nativeLevel.getPetMaxFeed() < 1 || data.getHungryLimit() < 1) { continue; }
			final int owner = curriculum.professions().stream()
				.filter(profession -> profession.firstLevel() <= level && profession.lastLevel() >= level).findFirst().orElseThrow().id();
			final int activeFeed = Math.max(0, (int) Math.ceil((data.getHungryLimit() / 100f) * nativeLevel.getPetMaxFeed()) - 1);
			final var pet = new Link(true, data.getItemId(), level);
			final boolean combat = activeFeed > 0 && org.l2jmobius.gameserver.phantoms.combat.PhantomNativePetRolePolicy.combatPet(data.getNpcId());
			boolean baseline = false;
			for (int food : data.getFood().stream().sorted().toList())
			{
				final var rank = AcademyPetFood068.foodRank(food);
				if (rank == null) { continue; }
				for (boolean pvp : List.of(false, true))
				{
					index = addPetMealScene(out, "PET_FOOD", index, owner, pvp, new PetMeal(pet, food, activeFeed), rank);
					if (combat)
					{
						if (!baseline)
						{
							index = addPetMealScene(out, "PET_HUNGRY_ATTACK", index, owner, pvp, new PetMeal(pet, 0, activeFeed), null);
							index = addPetMealScene(out, "PET_FED_ATTACK", index, owner, pvp, new PetMeal(pet, 0, nativeLevel.getPetMaxFeed()), null);
						}
						index = addPetMealScene(out, "PET_FOOD_ATTACK", index, owner, pvp, new PetMeal(pet, food, activeFeed), null);
					}
				}
				baseline = true;
			}
		}
		return index;
	}

	private int addPetMealScene(StringBuilder out, String axis, int index, int owner, boolean pvp, PetMeal meal, Skill action)
	{
		final int level = meal.pet().rank();
		final int foe = Math.clamp(level + (pvp ? 2 : -2), 1, 85);
		final long seed = 68100L + index;
		final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")),
			pvp ? List.of(new Actor(foe, "ordinary")) : List.of(), pvp ? List.of() : List.of(near(foe)),
			"ordinary", List.of(), null, null, null, null, null, meal);
		final var recipe = new Recipe(arena, new int[] { owner }, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			level, setup.npcs().size(), seed, "ordinary", 10, false, seed, setup);
		return addExactAction(out, axis, index, action, recipe);
	}

	private int addPetCallScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		for (var data : PetDataTable.getInstance().definitions())
		{
			if (data.getItemId() <= 0 || PetDataTable.getInstance().getPetDataByItemId(data.getItemId()) != data
				|| NpcData.getInstance().getTemplate(data.getNpcId()) == null) { continue; }
			final var skill = AcademyPetCall068.rank(data.getItemId());
			if (skill == null) { continue; }
			final int hall = ItemData.getInstance().getTemplate(data.getItemId()).directClanHallIds().stream()
				.filter(id -> id > 0).findFirst().orElse(0);
			final int last = Math.min(85, data.getMaxLevel());
			for (int petLevel : java.util.stream.IntStream.of(data.getMinLevel(), last).distinct().toArray())
			{
				if (petLevel < 1 || petLevel > last || data.getPetLevelData(petLevel) == null) { continue; }
				final int level = data.isSynchLevel() ? petLevel : Math.clamp(petLevel + (petLevel == last ? -3 : 3), 1, 85);
				final int owner = curriculum.professions().stream()
					.filter(profession -> profession.firstLevel() <= level && profession.lastLevel() >= level).findFirst().orElseThrow().id();
				for (boolean pvp : List.of(false, true))
				{
					final var call = new PetCall(new Link(true, data.getItemId(), petLevel), hall);
					index = addPetCallScene(out, "PET_CONTROL_ITEM", index, owner, level, pvp, call, skill);
					if (org.l2jmobius.gameserver.phantoms.combat.PhantomNativePetRolePolicy.combatPet(data.getNpcId()))
					{ index = addPetCallScene(out, "PET_CONTROL_ATTACK", index, owner, level, pvp, call, null); }
				}
			}
		}
		return index;
	}

	private int addPetCallScene(StringBuilder out, String axis, int index, int owner, int level, boolean pvp, PetCall call, Skill action)
	{
		final int foe = Math.clamp(level + (pvp ? 2 : -2), 1, 85);
		final long seed = 68100L + index;
		final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")),
			pvp ? List.of(new Actor(foe, "ordinary")) : List.of(), pvp ? List.of() : List.of(near(foe)),
			"ordinary", List.of(), null, null, null, null, null, null, call);
		final var recipe = new Recipe(arena, new int[] { owner }, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			level, setup.npcs().size(), seed, "ordinary", 12, false, seed, setup);
		return addExactAction(out, axis, index, action, recipe);
	}

	private int addRevivalScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var wolf = PetDataTable.getInstance().getPetDataByItemId(2375);
		final var pet = new Link(true, wolf.getItemId(), wolf.getMinLevel());
		for (var item : ItemData.getInstance().getAllEtcItems().stream().sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final var skill = AcademyConsumables066.resurrectionScroll(item);
			if (skill == null || item.isConditionAttached()) { continue; }
			final var caster = new BuffCaster(PlayerClass.FIGHTER.getId(), 45, skill);
			for (boolean pvp : List.of(false, true))
			{
				if (skill.acceptsDirectTargetType(InstanceType.Player))
				{ index = addRevivalScene(out, "REVIVAL_SCROLL_ALLY", index, caster, pvp, item.getId(), new Revival(List.of(1), -1, null), 2); }
				if (skill.acceptsDirectTargetType(InstanceType.Pet))
				{
					index = addRevivalScene(out, "REVIVAL_SCROLL_PET", index, caster, pvp, item.getId(), new Revival(List.of(), 0, pet), 1);
					index = addRevivalScene(out, "REVIVAL_SCROLL_ALLIED_PET", index, caster, pvp, item.getId(), new Revival(List.of(), 1, pet), 2);
				}
			}
		}
		final var seen = new HashSet<String>();
		final var direct = new IdentityHashMap<Skill, Boolean>();
		final var delayed = new IdentityHashMap<Skill, Boolean>();
		final var delayedCasters = new ArrayList<BuffCaster>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (direct.computeIfAbsent(skill, AcademyMechanics::directResurrection))
					{ index = addRevivalRank(out, index, new BuffCaster(profession.id(), level, skill), pet, seen); }
					if (delayed.computeIfAbsent(skill, AcademyMechanics::delayedResurrection))
					{ delayedCasters.add(new BuffCaster(profession.id(), level, skill)); }
				}
			}
		}
		for (var route : List.of(curriculum.conditionalObjectives(), curriculum.forgottenScrollObjectives()))
		{
			for (var rank : route)
			{
				if (direct.computeIfAbsent(rank.skill(), AcademyMechanics::directResurrection))
				{ index = addRevivalRank(out, index, new BuffCaster(rank.clazz(), rank.firstLevel(), rank.skill()), pet, seen); }
				if (delayed.computeIfAbsent(rank.skill(), AcademyMechanics::delayedResurrection))
				{ delayedCasters.add(new BuffCaster(rank.clazz(), rank.firstLevel(), rank.skill())); }
			}
		}
		for (var caster : delayedCasters)
		{
			final var skill = caster.skill();
			if (!seen.add(caster.clazz() + "/" + skill.getId() + "/" + skill.getLevel())) { continue; }
			for (boolean pvp : skill.isPvPOnly() ? List.of(true) : List.of(false, true))
			{ index = addDeathRevivalScene(out, index, caster, pvp); }
		}
		return index;
	}

	private int addDeathRevivalScene(StringBuilder out, int index, BuffCaster caster, boolean pvp)
	{
		final var skill = caster.skill();
		final int level = caster.level();
		final boolean self = skill.getTargetType() == TargetType.SELF;
		final int foe = Math.clamp(level + (pvp ? 2 : -2), 1, 85);
		final int patient = self ? 0 : 2;
		final var left = new ArrayList<>(List.of(new Actor(level, "ordinary"), new Actor(16, "ordinary")));
		if (!self) { left.add(new Actor(Math.clamp(level - 1, 1, 85), "ordinary")); }
		final int[] classes = self ? new int[] { caster.clazz(), PlayerClass.MAGE.getId() }
			: new int[] { caster.clazz(), PlayerClass.MAGE.getId(), PlayerClass.FIGHTER.getId() };
		final var setup = new AcademyScenarioSpec(left, pvp ? List.of(new Actor(foe, "ordinary")) : List.of(),
			pvp ? List.of() : List.of(near(foe)), "ordinary", List.of(new Status(1, patient, 1068, 1, true)),
			null, null, null, null, null, null, null, Revival.onDeath(patient));
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			level, setup.npcs().size(), seed, "ordinary", AcademyRevival068.seconds(skill), false, seed, setup);
		return addExactAction(out, self ? "REVIVAL_DEATH_SELF" : "REVIVAL_DEATH_ALLY", index, skill, recipe);
	}

	private int addRevivalRank(StringBuilder out, int index, BuffCaster caster, Link pet, Set<String> seen)
	{
		final Skill skill = caster.skill();
		if (!seen.add(caster.clazz() + "/" + skill.getId() + "/" + skill.getLevel())) { return index; }
		for (boolean pvp : skill.isPvPOnly() ? List.of(true) : List.of(false, true))
		{
			if (skill.getTargetType() == TargetType.CORPSE_CLAN)
			{ index = addRevivalScene(out, "REVIVAL_MASS_CLAN", index, caster, pvp, 0, new Revival(List.of(1, 2), -1, null), 4); }
			else if (skill.acceptsDirectTargetType(InstanceType.Pet))
			{ index = addRevivalScene(out, "REVIVAL_CLASS_PET", index, caster, pvp, 0, new Revival(List.of(), 1, pet), 2); }
		}
		return index;
	}

	private int addRevivalScene(StringBuilder out, String axis, int index, BuffCaster caster, boolean pvp, int item, Revival revival, int allies)
	{
		final int level = caster.level();
		final int foe = Math.clamp(level + (pvp ? 2 : -2), 1, 85);
		final int[] classes = new int[allies];
		classes[0] = caster.clazz();
		final var left = new ArrayList<Actor>(allies);
		left.add(new Actor(level, "ordinary"));
		for (int slot = 1; slot < allies; slot++)
		{
			classes[slot] = (slot % 2 == 1 ? PlayerClass.FIGHTER : PlayerClass.MAGE).getId();
			left.add(new Actor(Math.clamp(level - slot, 1, 85), "ordinary"));
		}
		final var setup = new AcademyScenarioSpec(left, pvp ? List.of(new Actor(foe, "ordinary")) : List.of(),
			pvp ? List.of() : List.of(near(foe)), "ordinary", List.of(), null, null, null, null, null, null, null, revival);
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			level, setup.npcs().size(), seed, "ordinary", AcademyRevival068.seconds(caster.skill()), false, seed, setup);
		return addExactAction(out, axis, index, caster.skill(), recipe, 22, item == 0 ? "" : "+" + item);
	}

	private record TrapSeed(BuffCaster caster, int npcLevel) { }

	private int addTrapScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var seen = new HashSet<String>();
		final var counters = new ArrayList<BuffCaster>();
		final var traps = new ArrayList<TrapSeed>();
		final var templates = new IdentityHashMap<Skill, NpcTemplate>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (Skill skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (!seen.add(profession.id() + "/" + skill.getId() + "/" + skill.getLevel())) { continue; }
					final var caster = new BuffCaster(profession.id(), level, skill);
					if (skill.getTrapCounter() != null && AcademyScenario066.safeCast(skill)) { counters.add(caster); continue; }
					final var effects = skill.getEffects(EffectScope.GENERAL);
					if (effects == null || effects.stream().noneMatch(effect -> effect.getName().equals("SummonTrap"))) { continue; }
					final var trap = templates.computeIfAbsent(skill, AcademyCoverage068::trapTemplate);
					if (trap != null) { traps.add(new TrapSeed(caster, trap.getLevel())); }
				}
			}
		}
		for (var trap : traps)
		{
			for (boolean pvp : trap.caster().skill().isPvPOnly() ? List.of(true) : List.of(false, true))
			{ index = addTrapScene(out, "TRAP_TRIGGER", index, trap.caster(), null, pvp); }
		}
		final var byLevel = new TreeMap<Integer, TrapSeed>();
		for (var trap : traps) { byLevel.putIfAbsent(trap.npcLevel(), trap); }
		for (var counter : counters)
		{
			final var operation = counter.skill().getTrapCounter();
			final var withinPower = byLevel.floorEntry(operation.power());
			final var abovePower = byLevel.higherEntry(operation.power());
			final String axis = operation.detection() ? "TRAP_DETECT" : "TRAP_DISARM";
			if (withinPower != null) { index = addTrapScene(out, axis, index, counter, withinPower.getValue().caster(), true); }
			if (abovePower != null) { index = addTrapScene(out, axis + "_ABOVE_POWER", index, counter, abovePower.getValue().caster(), true); }
		}
		return index;
	}

	private static NpcTemplate trapTemplate(Skill skill)
	{
		if (!AcademyScenario066.safeCast(skill)) { return null; }
		return skill.getEffects(EffectScope.GENERAL).stream().filter(effect -> effect.getName().equals("SummonTrap"))
			.map(effect -> NpcData.getInstance().getTemplate(effect.getLinkedDefinitionId())).filter(java.util.Objects::nonNull)
			.findFirst().orElse(null);
	}

	private int addTrapScene(StringBuilder out, String axis, int index, BuffCaster action, BuffCaster enemyTrap, boolean pvp)
	{
		final int level = action.level();
		final int otherLevel = enemyTrap != null ? enemyTrap.level() : Math.clamp(level + (pvp ? 2 : -2), 1, 85);
		final long seed = 68100L + index;
		final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")), pvp ? List.of(new Actor(otherLevel, "ordinary")) : List.of(),
			pvp ? List.of() : List.of(near(otherLevel)), "ordinary", List.of(), null, null,
			enemyTrap == null ? null : new TrapCast(0, enemyTrap.skill().getId(), enemyTrap.skill().getLevel()));
		final int[] right = pvp ? new int[] { enemyTrap == null ? PlayerClass.FIGHTER.getId() : enemyTrap.clazz() } : new int[0];
		final var recipe = new Recipe(arena, new int[] { action.clazz() }, right, level, setup.npcs().size(), seed, "ordinary", 12, false, seed, setup);
		return addExactAction(out, axis, index, action.skill(), recipe, enemyTrap == null ? 22 : 210);
	}

	private int addReagentScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var seen = new HashSet<String>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				final var book = curriculum.ordinaryBook(profession.id(), level);
				final var producers = new TreeMap<Integer, Skill>();
				for (var skill : book)
				{
					final var grant = AcademyMechanics.reagentGrant(skill);
					if (grant != null && AcademyMechanics.safeForPrivateDispatch(skill))
					{ producers.putIfAbsent(grant.id(), skill); }
				}
				if (producers.isEmpty()) { continue; }
				for (var producer : producers.values())
				{
					if (seen.add(profession.id() + "/" + producer.getId() + "/" + producer.getLevel()))
					{
						index = addReagentScene(out, index, new BuffCaster(profession.id(), level, producer), null, false);
					}
				}
				for (var skill : book)
				{
					final var producer = producers.get(skill.getItemConsumeId());
					if (producer == null || skill.getItemConsumeCount() != AcademyMechanics.reagentGrant(producer).count()
						|| !AcademyScenario066.safeCast(skill) || !seen.add(profession.id() + "/" + skill.getId() + "/" + skill.getLevel()))
					{ continue; }
					final var action = new BuffCaster(profession.id(), level, skill);
					for (boolean pvp : skill.isPvPOnly() ? List.of(true) : List.of(false, true))
					{ index = addReagentScene(out, index, action, producer, pvp); }
				}
			}
		}
		return index;
	}

	private int addReagentScene(StringBuilder out, int index, BuffCaster action, Skill producer, boolean pvp)
	{
		final Skill skill = action.skill();
		final int level = action.level(), otherLevel = Math.clamp(level + (pvp ? 2 : -2), 1, 85);
		final long seed = 68100L + index;
		final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")),
			pvp ? List.of(new Actor(otherLevel, "ordinary")) : List.of(), pvp ? List.of() : List.of(near(otherLevel)), "ordinary",
			List.of(), null, producer == null ? null : new ReagentCast(producer.getId(), producer.getLevel()));
		final var recipe = new Recipe(arena, new int[] { action.clazz() }, pvp ? new int[] { PlayerClass.FIGHTER.getId() } : new int[0],
			level, setup.npcs().size(), seed, "ordinary", 24, false, seed, setup);
		return addExactAction(out, producer == null ? "REAGENT_PRODUCE" : "REAGENT_PRODUCE_AND_CAST", index, skill, recipe);
	}

	private int addStatusInteractionScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var actions = new LinkedHashMap<Skill, BuffCaster>();
		final var seen = new HashSet<Skill>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (seen.add(skill) && (refreshable(skill) || !statusSelectors(skill).isEmpty() && nativeRank(skill, false)))
					{ actions.put(skill, new BuffCaster(profession.id(), level, skill)); }
				}
			}
		}
		final var providers = new ArrayList<List<BuffCaster>>();
		for (var clazz : List.of(PlayerClass.HIEROPHANT, PlayerClass.SHILLIEN_SAINT, PlayerClass.DOOMCRYER,
			PlayerClass.ARCHMAGE, PlayerClass.STORM_SCREAMER, PlayerClass.NECROMANCER, PlayerClass.DREADNOUGHT))
		{
			final int level = clazz == PlayerClass.HIEROPHANT ? 83 : 85;
			providers.add(curriculum.ordinaryBook(clazz.getId(), level).stream()
				.filter(skill -> !skill.getAbnormalType().isNone() && skill.getAbnormalTime() > 24 && !skill.isTransformation()
					&& !skill.isDamage() && AcademyScenario066.nativeStatus(skill)
					&& (skill.getTargetType() == TargetType.ONE || !skill.isDebuff() && skill.getTargetType() == TargetType.SELF))
				.sorted(Comparator.comparingInt(Skill::getId)).map(skill -> new BuffCaster(clazz.getId(), level, skill)).toList());
		}
		for (var action : actions.values())
		{
			final var skill = action.skill();
			if (refreshable(skill))
			{
				final int[] classes = { action.clazz(), PlayerClass.FIGHTER.getId(), action.clazz() };
				final var allies = List.of(new Actor(action.level(), "ordinary"), new Actor(Math.max(1, action.level() - 2), "budget"),
					new Actor(action.level(), "ordinary"));
				final var statuses = List.of(new Status(2, 1, skill.getId(), skill.getLevel(), true));
				for (boolean pvp : List.of(false, true))
				{
					final var recipe = statusRecipe(pvp, classes, allies, statuses, 68100L + index);
					index = addExactAction(out, "STATUS_CAST_REFRESH", index, skill, recipe);
				}
			}
			final var selectors = statusSelectors(skill);
			final var target = AcademyScenario066.target(skill);
			if (selectors.isEmpty() || target != AcademyScenario066.Target.ENEMY && target != AcademyScenario066.Target.ALLY
				&& target != AcademyScenario066.Target.SELF) { continue; }
			final boolean offensive = target == AcademyScenario066.Target.ENEMY;
			final boolean steal = skill.hasEffectType(org.l2jmobius.gameserver.model.effects.EffectType.STEAL_ABNORMAL);
			for (var book : providers)
			{
				final var matching = new ArrayList<BuffCaster>();
				final var decoys = new ArrayList<BuffCaster>();
				final var slots = new HashSet<AbnormalType>();
				for (var candidate : book)
				{
					final var status = candidate.skill();
					if (offensive == status.isDebuff() || offensive == status.hasNegativeEffect()) { continue; }
					if (selectors.stream().anyMatch(selector -> selects(selector, status, steal)))
					{
						if (slots.add(status.getAbnormalType())) { matching.add(candidate); }
					}
					else { decoys.add(candidate); }
				}
				if (matching.isEmpty()) { continue; }
				final var mixed = new ArrayList<>(matching.subList(0, Math.min(steal ? 8 : 3, matching.size())));
				final var decoy = decoys.stream().filter(candidate -> !slots.contains(candidate.skill().getAbnormalType())).findFirst().orElse(null);
				if (decoy != null) { mixed.add(decoy); }
				index = addStatusSelection(out, "STATUS_SELECT_SINGLE", index, action, target, matching.subList(0, 1));
				if (mixed.size() > 1) { index = addStatusSelection(out, "STATUS_SELECT_MIXED", index, action, target, mixed); }
				if (decoy != null) { index = addStatusSelection(out, "STATUS_SELECT_DECOY", index, action, target, List.of(decoy)); }
				break;
			}
		}
		return index;
	}

	private static boolean refreshable(Skill skill)
	{
		return skill.getTargetType() == TargetType.ONE && !skill.hasNegativeEffect() && !skill.isDamage() && !skill.isDebuff()
			&& !skill.isPvPOnly() && !skill.isTransformation() && !skill.getAbnormalType().isNone() && skill.getAbnormalTime() > 24
			&& AcademyScenario066.nativeStatus(skill) && nativeRank(skill, false);
	}

	private static List<StatusSelection> statusSelectors(Skill skill)
	{
		return java.util.stream.Stream.of(EffectScope.GENERAL, EffectScope.SELF, EffectScope.PVP)
			.map(skill::getEffects).filter(java.util.Objects::nonNull).flatMap(List::stream).map(effect -> effect.getStatusSelection())
			.filter(java.util.Objects::nonNull).toList();
	}

	private static boolean selects(StatusSelection selector, Skill status, boolean steal)
	{
		if (steal && !status.canBeStolen()) { return false; }
		return switch (selector.category())
		{
			case "buff" -> status.canBeStolen();
			case "debuff" -> status.isDebuff() && status.canBeDispeled();
			case "all" -> true;
			case "slot", "slot-probability" -> Arrays.stream(selector.slots().split(";")).map(entry -> entry.split(","))
				.anyMatch(fields -> AbnormalType.getAbnormalType(fields[0]) == status.getAbnormalType()
					&& (fields.length == 1 || Integer.parseInt(fields[1]) < 0 || Integer.parseInt(fields[1]) >= status.getAbnormalLevel()));
			default -> false;
		};
	}

	private int addStatusSelection(StringBuilder out, String axis, int index, BuffCaster action, AcademyScenario066.Target target,
		List<BuffCaster> profile)
	{
		final boolean ally = target == AcademyScenario066.Target.ALLY;
		final var provider = profile.getFirst();
		final var allies = new ArrayList<Actor>();
		allies.add(new Actor(action.level(), "ordinary"));
		if (ally) { allies.add(new Actor(Math.max(1, action.level() - 1), "budget")); }
		final int recipient = target == AcademyScenario066.Target.ENEMY ? allies.size() : ally ? 1 : 0;
		final var statuses = profile.stream().map(row -> new Status(allies.size(), recipient, row.skill().getId(), row.skill().getLevel(), true)).toList();
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, ally ? new int[] { action.clazz(), PlayerClass.FIGHTER.getId() } : new int[] { action.clazz() },
			new int[] { provider.clazz() }, action.level(), 0, seed, "ordinary", 24, false, seed,
			new AcademyScenarioSpec(allies, List.of(new Actor(provider.level(), "ordinary")), List.of(), "ordinary", statuses));
		return addExactAction(out, axis, index, action.skill(), recipe);
	}

	private static int addExactAction(StringBuilder out, String axis, int index, Skill skill, Recipe recipe)
	{
		return addExactAction(out, axis, index, skill, recipe, 22);
	}

	private static int addExactAction(StringBuilder out, String axis, int index, Skill skill, Recipe recipe, int distance)
	{
		return addExactAction(out, axis, index, skill, recipe, distance, "");
	}

	private static int addExactAction(StringBuilder out, String axis, int index, Skill skill, Recipe recipe, int distance, String provider)
	{
		final boolean pvp = recipe.rightClasses().length > 0;
		final int clazz = recipe.leftClasses()[0];
		final int id = skill == null ? 0 : skill.getId(), rank = skill == null ? 0 : skill.getLevel();
		final String objective = AcademyObjectivePlan.id("n-1", clazz, recipe.level(), recipe.level(), id, rank,
			id, rank, distance, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz)))
			+ "@" + (pvp ? 'p' : 'o') + recipe.leftClasses().length + (pvp ? recipe.rightClasses().length : recipe.npcCount()) + provider;
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, objective));
		return index + 1;
	}

	private int addStatusReplacementScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var bySkill = new TreeMap<Integer, TreeMap<Integer, BuffCaster>>();
		final var checked = new IdentityHashMap<Skill, Boolean>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (!checked.computeIfAbsent(skill, s -> s.getTargetType() == TargetType.ONE && !s.isDebuff()
						&& !s.isPvPOnly() && !s.getAbnormalType().isNone() && s.getAbnormalTime() > 24 && AcademyScenario066.nativeStatus(s))) { continue; }
					bySkill.computeIfAbsent(skill.getId(), _ -> new TreeMap<>()).putIfAbsent(skill.getAbnormalLevel(),
						new BuffCaster(profession.id(), level, skill));
				}
			}
		}
		for (var ranks : bySkill.values())
		{
			if (ranks.size() < 2) { continue; }
			final var lower = ranks.firstEntry().getValue();
			final var higher = ranks.lastEntry().getValue();
			final var statuses = List.of(new Status(1, 0, lower.skill().getId(), lower.skill().getLevel()),
				new Status(2, 0, higher.skill().getId(), higher.skill().getLevel(), true));
			final int[] classes = { PlayerClass.FIGHTER.getId(), lower.clazz(), higher.clazz() };
			final var allies = List.of(new Actor(Math.max(lower.level(), higher.level()), "ordinary"),
				new Actor(lower.level(), "ordinary"), new Actor(higher.level(), "ordinary"));
			for (boolean pvp : List.of(false, true))
			{ add(out, "STATUS_REPLACEMENT", index, statusRecipe(pvp, classes, allies, statuses, 68100L + index++)); }
		}
		return index;
	}

	private int addElixirScenes(StringBuilder out, int index)
	{
		for (var action : AcademyConsumables066.definitions())
		{
			if (!action.elixir()) { continue; }
			final var skill = action.skill();
			final var levels = action.elixirLevels();
			final var pool = AcademyMechanics.bindings(skill).getFirst().mechanism();
			final String axis = switch (pool)
			{
				case HEAL -> "ELIXIR_HP";
				case MP_HEAL -> "ELIXIR_MP";
				case CP_HEAL -> "ELIXIR_CP";
				default -> "";
			};
			if (levels.isEmpty() || axis.isEmpty() || AcademyScenario066.target(skill) != AcademyScenario066.Target.SELF)
			{
				out.append("ELIXIR_REFUSAL\t").append(action.item()).append("\tNO_SCALAR_RECOVERY_SCENE\n");
				continue;
			}
			final var clazz = pool == AcademyMechanics.Mechanism.MP_HEAL ? PlayerClass.MAGE : PlayerClass.FIGHTER;
			final var other = clazz == PlayerClass.MAGE ? PlayerClass.FIGHTER : PlayerClass.MAGE;
			for (int level : java.util.stream.Stream.of(levels.getFirst(), levels.getLast()).distinct().toList())
			{
				for (boolean pvp : pool == AcademyMechanics.Mechanism.CP_HEAL ? List.of(true) : List.of(false, true))
				{
					final int opposite = Math.clamp(level + (pvp ? 3 : -2), 1, 85);
					final var scene = recipe(new int[] { clazz.getId() }, List.of(new Actor(level, "ordinary")),
						pvp ? new int[] { other.getId() } : new int[0], pvp ? List.of(new Actor(opposite, "budget")) : List.of(),
						pvp ? List.of() : List.of(near(opposite)), 68100L + index);
					final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, skill.getId(), skill.getLevel(),
						skill.getId(), skill.getLevel(), 22, AcademyActors.weaponFamily(clazz)) + (pvp ? "@p11" : "@o11") + "+" + action.item();
					add(out, axis, new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private int addStockSupplyScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<ItemTemplate> equipment,
		List<AcademyEquipment066.ShotSource> shots, int index)
	{
		final var weapons = equipment.stream().filter(Weapon.class::isInstance).map(Weapon.class::cast).toList();
		final int mage = PlayerClass.ARCHMAGE.getId();
		final var spell = curriculum.ordinaryBook(mage, 85).stream().filter(skill -> skill.isMagic() && skill.isDamage()
			&& skill.useSpiritShot() && skill.getTargetType() == TargetType.ONE && !skill.hasCastPreconditions() && !skill.hasItemCastPreconditions()
			&& AcademyScenario066.safeCast(skill)).findFirst().orElseThrow();
		for (var source : shots)
		{
			final boolean magic = source.mode() != Shot.SS;
			final var choices = new LinkedHashMap<String, Weapon>();
			for (var weapon : weapons)
			{
				if (!source.fits(weapon) || magic && (!weapon.isMagicWeapon() || weaponProfession(weapon) != 0)) { continue; }
				final String role = magic ? "magic" : weapon.getItemType().isRanged() ? "ranged" : "melee";
				choices.putIfAbsent(weapon.getCrystalType() + ":" + role, weapon);
			}
			for (var weapon : choices.values())
			{
				final var gear = new Gear(List.of(new Piece(weapon.getId(), 0)), ammunition(weapon), source.mode(), 24, List.of(), source.item().getId());
				final var scene = gearScene(magic ? mage : weaponProfession(weapon), gear, index);
				if (magic)
				{
					final String objective = AcademyObjectivePlan.id("n-1", mage, 85, 85, spell.getId(), spell.getLevel(),
						spell.getId(), spell.getLevel(), 150, weapon.getItemType()) + "@o11";
					add(out, "EXACT_STOCK_MAGIC_SHOT", new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
				}
				else { add(out, "EXACT_STOCK_PHYSICAL_SHOT", index++, scene); }
			}
		}
		final var ammunition = ItemData.getInstance().getAllEtcItems().stream().filter(i -> i.isStackable() && !i.isForNpc()
			&& !i.isQuestItem() && !i.isHeroItem() && !i.isPetItem() && i.getTime() == -1 && i.getDuration() <= 0
			&& (i.getItemType() == EtcItemType.ARROW || i.getItemType() == EtcItemType.BOLT))
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		for (var item : ammunition)
		{
			final var weapon = weapons.stream().filter(w -> AcademyEquipment066.ammunitionFits(w, item)).findFirst().orElse(null);
			if (weapon == null) { continue; }
			final var gear = new Gear(List.of(new Piece(weapon.getId(), 0)), List.of(new Supply(item.getId(), 12)), Shot.NONE, 0);
			add(out, "EXACT_STOCK_AMMUNITION", index, gearScene(weaponProfession(weapon), gear, index));
			index++;
		}
		return index;
	}

	private static int weaponProfession(Weapon weapon)
	{
		return switch (weapon.getItemType())
		{
			case RAPIER, CROSSBOW, ANCIENTSWORD -> PlayerClass.MALE_SOLDIER.getId();
			default -> PlayerClass.FIGHTER.getId();
		};
	}

	Recipe raidScene(List<Npc> roster, int count, long seed)
	{
		final int bossLevel = roster.getFirst().level();
		final int[] classes = new int[count];
		final var allies = new ArrayList<Actor>();
		for (int i = 0; i < count; i++)
		{
			final int level = Math.clamp(bossLevel + (i % 5) - 2, 1, 85);
			classes[i] = roleAt(RAID_ROLES.get(i), level);
			allies.add(new Actor(level, i < 2 ? "ordinary" : i % 2 == 0 ? "budget" : "ordinary"));
		}
		return recipe(classes, allies, new int[0], List.of(), roster, seed, "raid:stock");
	}

	private void addRaidTactics(StringBuilder out, AcademySkillCurriculum curriculum, int index, List<Npc> roster, int count)
	{
		final var scene = raidScene(roster, count, 68100L + index);
		final int clazz = scene.leftClasses()[0], level = scene.level();
		final var skill = curriculum.ordinaryBook(clazz, level).stream().filter(s -> s.getId() == 3).findFirst().orElse(null);
		final String objective = skill == null ? "" : AcademyObjectivePlan.id("gb", clazz, level, level, 0, 0,
			skill.getId(), skill.getLevel(), RAID_OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz)))
			+ "@t" + count + roster.size();
		add(out, skill == null ? "RAID_BODY_AND_MINIONS" : "RAID_PARTY_TACTICS_" + count,
			new Job(index, 0, 0, false, scene, Phase.FIT, objective));
	}

	private int addRaidFocusScenes(StringBuilder out, AcademySkillCurriculum curriculum, Set<NpcTemplate> sample, int index)
	{
		final int[] levels = { 52, 61, 73, 80 };
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			final int level = levels[size - AcademyScenarioSpec.MIN_RAID_PARTY];
			for (boolean guarded : List.of(false, true))
			{
				final var boss = sample.stream().filter(template -> (bossRoster(template).size() > 1) == guarded)
					.min(Comparator.comparingInt((NpcTemplate template) -> Math.abs(template.getLevel() - level)).thenComparingInt(NpcTemplate::getId))
					.orElseThrow();
				final var roster = bossRoster(boss);
				index = addRaidFocus(out, curriculum, index, roster, size, 0, guarded ? "GUARDED_BOSS" : "UNGUARDED_BOSS");
				if (guarded)
				{
					final var guard = java.util.stream.IntStream.range(1, roster.size()).boxed().min(Comparator
						.comparingInt((Integer slot) -> Math.abs(roster.get(slot).level() - boss.getLevel()))
						.thenComparingInt(Integer::intValue)).orElseThrow();
					index = addRaidFocus(out, curriculum, index, roster, size, guard, "GUARD");
				}
			}
		}
		return index;
	}

	private int addRaidFocus(StringBuilder out, AcademySkillCurriculum curriculum, int index, List<Npc> roster, int size, int focus, String kind)
	{
		add(out, "RAID_FOCUS_" + kind + "_" + size, raidFocusJob(curriculum, index, roster, size, focus, 68100L + index));
		return index + 1;
	}

	private int addRaidTransfers(StringBuilder out, AcademySkillCurriculum curriculum, List<NpcTemplate> bosses, int index)
	{
		final var pools = bosses.stream().filter(AcademyCoverage068::permittedEncounter).collect(java.util.stream.Collectors.groupingBy(
			boss -> bossRoster(boss).stream().map(Npc::level).toList()));
		final var byDefence = Comparator.comparingInt(NpcTemplate::getBasePDef).thenComparingInt(NpcTemplate::getId);
		final var pairs = pools.values().stream().filter(pool -> pool.size() >= 2)
			.map(pool -> List.of(java.util.Collections.min(pool, byDefence), java.util.Collections.max(pool, byDefence)))
			.filter(pair -> pair.getFirst().getBasePDef() != pair.getLast().getBasePDef()).toList();
		final int[] levels = { 52, 61, 73, 80 };
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			final int level = levels[size - AcademyScenarioSpec.MIN_RAID_PARTY];
			for (boolean guarded : List.of(false, true))
			{
				final var pair = pairs.stream().filter(bossesWithSameRoster -> (bossRoster(bossesWithSameRoster.getFirst()).size() > 1) == guarded)
					.min(Comparator.<List<NpcTemplate>>comparingInt(bodies -> Math.abs(bodies.getFirst().getLevel() - level))
						.thenComparingInt(bodies -> bodies.getFirst().getBasePDef() - bodies.getLast().getBasePDef())
						.thenComparingInt(bodies -> bodies.getFirst().getId())).orElseThrow();
				final String axis = guarded ? "RAID_TRANSFER_GUARDED" : "RAID_TRANSFER_UNGUARDED";
				final long fixture = 68100L + index;
				final var fit = raidFocusJob(curriculum, index++, bossRoster(pair.getFirst()), size, 0, fixture);
				final var blind = raidFocusJob(curriculum, index++, bossRoster(pair.getLast()), size, 0, fixture);
				final String id = fit.objectiveId() + "^" + Job.fixturePin(fit.recipe()) + "^" + Job.fixturePin(blind.recipe());
				add(out, axis, new Job(fit.index(), 0, 0, false, Job.schedule(fit.recipe(), fixture, 8, false, false), Phase.FIT, id));
				add(out, axis, new Job(blind.index(), 0, 0, false, Job.schedule(blind.recipe(), fixture, 8, true, false), Phase.BLIND_CHOICE, id));
			}
		}
		return index;
	}

	private Job raidFocusJob(AcademySkillCurriculum curriculum, int index, List<Npc> roster, int size, int focus, long fixtureSeed)
	{
		final var selected = roster.get(focus);
		final var opponents = new ArrayList<>(roster);
		opponents.set(focus, new Npc(selected.id(), selected.level(), selected.hpPermille(), true));
		final int bossLevel = roster.getFirst().level();
		final int level = Math.clamp(selected.level() + 1, Math.clamp(bossLevel - 5, 1, 85), Math.clamp(bossLevel + 5, 1, 85));
		final int[] classes = new int[size];
		final var allies = new ArrayList<Actor>(size);
		classes[0] = roleAt(PlayerClass.PHOENIX_KNIGHT, level);
		allies.add(new Actor(level, "ordinary"));
		for (int i = 1; i < size; i++)
		{
			final int memberLevel = Math.clamp(level + (i % 5) - 2, 1, 85);
			final PlayerClass role = i == 1 ? PlayerClass.SAGITTARIUS : i == 3 ? PlayerClass.CARDINAL : RAID_ROLES.get(i);
			classes[i] = roleAt(role, memberLevel);
			allies.add(new Actor(memberLevel, i % 2 == 0 ? "budget" : "ordinary"));
		}
		final var skill = farmOpening(curriculum, classes[0], level);
		if (skill == null) { throw new IllegalStateException("ACADEMY_068_RAID_FOCUS_OPENING"); }
		final var scene = recipe(classes, allies, new int[0], List.of(), opponents, fixtureSeed, "raid:stock");
		final String objective = AcademyObjectivePlan.id("gb", classes[0], level, level, 0, 0, skill.getId(), skill.getLevel(),
			RAID_OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@t" + size + roster.size();
		return new Job(index, 0, 0, false, scene, Phase.FIT, objective);
	}

	private int addFarmScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<NpcTemplate> ordinary,
		Set<NpcTemplate> sample, int index)
	{
		final var representatives = ordinary.stream().filter(sample::contains).toList();
		final var social = representatives.stream().filter(AcademyEncounterProfiles068::social).toList();
		if (representatives.isEmpty() || social.isEmpty()) { throw new IllegalStateException("ACADEMY_068_FARM_STOCK_SAMPLE"); }
		for (int size = 1; size <= 9; size++)
		{
			final var single = representatives.get((size - 1) * (representatives.size() - 1) / 8);
			final var pack = social.get((size - 1) * (social.size() - 1) / 8);
			index = addFarmScene(out, curriculum, index, List.of(farmSingle(single)), size, size - 1);
			index = addFarmScene(out, curriculum, index, farmPack(ordinary, pack, size == 1 ? 2 : size), size, size);
		}
		for (int i = 0; i < representatives.size(); i++)
		{
			final var target = representatives.get(i);
			final int size = 1 + i % 9;
			final var roster = AcademyEncounterProfiles068.social(target) && i % 2 == 1
				? farmPack(ordinary, target, 2 + i % 8) : List.of(farmSingle(target));
			index = addFarmScene(out, curriculum, index, roster, size, i + 3);
		}
		return index;
	}

	private int addFarmTransfers(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		// Permanent stock encounters. Each pair preserves reach, aggression and the exact levels while changing the hunting ground and defence.
		final int[][] donors = { { 21165, 21185 }, { 22677, 22676 }, { 22265, 22266 } };
		final int[][] holdouts = { { 21347, 21327 }, { 22215, 22199 }, { 22377, 22362 } };
		for (int size = 1; size <= 9; size++)
		{
			final int sample = (size - 1) / 3;
			for (int enemies = 1; enemies <= 2; enemies++)
			{
				final List<Npc> donor = farmTransferRoster(donors[sample], enemies);
				final List<Npc> holdout = farmTransferRoster(holdouts[sample], enemies);
				if (!AcademyEncounterProfiles068.farmTransfer(donor, holdout))
				{ throw new IllegalStateException("ACADEMY_068_FARM_TRANSFER_SOURCE:" + donor + ":" + holdout); }
				final int level = donor.getFirst().level();
				final var allies = new ArrayList<Actor>(size);
				final int[] classes = new int[size];
				for (int slot = 0; slot < size; slot++)
				{
					final int exact = Math.min(85, level + slot % 3 - (slot == 0 ? 0 : 1));
					allies.add(new Actor(exact, slot % 2 == 0 ? "ordinary" : "budget"));
					final var role = slot == 1 ? PlayerClass.SAGITTARIUS : slot == 2 ? PlayerClass.CARDINAL : slot == 3
						? PlayerClass.ARCHMAGE : RAID_ROLES.get(slot);
					classes[slot] = roleAt(role, exact);
				}
				final var skill = farmOpening(curriculum, classes[0], level);
				if (skill == null) { throw new IllegalStateException("ACADEMY_068_FARM_TRANSFER_OPENING"); }
				final long fixture = 68100L + index;
				final var fit = recipe(classes, allies, new int[0], List.of(), donor, fixture);
				final var blind = recipe(classes, allies, new int[0], List.of(), holdout, fixture);
				final String id = AcademyObjectivePlan.id(size == 1 ? "cb" : "gb", classes[0], level, level, 0, 0, skill.getId(),
					skill.getLevel(), 22, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + size + enemies
					+ "^" + Job.fixturePin(fit) + "^" + Job.fixturePin(blind);
				final String axis = enemies == 1 ? "FARM_TRANSFER_SINGLE" : "FARM_TRANSFER_PACK";
				add(out, axis, new Job(index++, 0, 0, false, Job.schedule(fit, fixture, 8, false, false), Phase.FIT, id));
				add(out, axis, new Job(index++, 0, 0, false, Job.schedule(blind, fixture, 8, true, false), Phase.BLIND_CHOICE, id));
			}
		}
		return index;
	}

	private int addQuietField(StringBuilder out, int index)
	{
		final var rank = SkillData.getInstance().getExactSkill(AcademyQuietField068.REPTILIKON, 1);
		for (int id : List.of(22754, 22757))
		{
			final var source = NpcData.getInstance().getTemplate(id);
			if (!AcademyQuietField068.supplies(source, rank) || !permittedEncounter(source))
			{ throw new IllegalStateException("ACADEMY_068_FIELD_QUIET_SOURCE:" + id); }
			for (int size = 1; size <= 9; size++)
			{
				final int level = source.getLevel();
				final int[] classes = new int[size];
				final var allies = new ArrayList<Actor>(size);
				for (int slot = 0; slot < size; slot++)
				{
					final int exact = level - slot % 4;
					classes[slot] = roleAt(slot == 0 ? PlayerClass.HIEROPHANT : RAID_ROLES.get(slot), exact);
					allies.add(new Actor(exact, "ordinary"));
				}
				final var roster = List.of(new Npc(id, level));
				final var setup = new AcademyScenarioSpec(allies, List.of(), roster, "ordinary", List.of(), new NpcCast(0, -1, rank.getId(), rank.getLevel()));
				final long seed = (68100L + index) * 3;
				final var scene = new Recipe(arena, classes, new int[0], level, 1, seed, "ordinary", AcademyQuietField068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(), rank.getId(),
					rank.getLevel(), AcademyQuietField068.DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + size + "1";
				add(out, "NPC_QUIET_FIELD_CAST", new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addGracia(StringBuilder out, int index)
	{
		for (var form : AcademyGraciaCombat068.Form.values())
		{
			final int minimumLevel = form == AcademyGraciaCombat068.Form.KAMAEL ? 76 : 75;
			for (boolean female : List.of(false, true))
			{
				final var role = female ? PlayerClass.FEMALE_SOUL_HOUND
					: form == AcademyGraciaCombat068.Form.KAMAEL ? PlayerClass.MALE_SOUL_HOUND : PlayerClass.SAGITTARIUS;
				index = addGraciaScene(out, index, "GRACIA_FLIGHT_ENTRY", form, form.entry(), role, minimumLevel, 1, 1);
				for (var grant : AcademyAcquisition066.formBar(form.entry(), female, true))
				{
					final var skill = grant.skill();
					final int level = Math.max(minimumLevel, grant.first());
					if (level > 85 || level > grant.last()) { continue; }
					if (!skill.isActive() || skill.isPvPOnly() || !AcademyScenario066.safeCast(skill))
					{
						out.append("GRACIA_FLIGHT_SOURCE\t").append(form.id).append('\t').append(skill.getId()).append('\t')
							.append(skill.getLevel()).append('\t').append(female ? "FEMALE" : "MALE").append("\tSPECIALIZED_NATIVE_TARGET_OR_LIFECYCLE\n");
						continue;
					}
					final int enemies = skill.isAOE() && skill.getTargetType() != TargetType.SELF ? 2 : 1;
					index = addGraciaScene(out, index, "GRACIA_FLIGHT_RANK", form, skill, role, level, 1, enemies);
				}
			}
			for (int size = 1; size <= 9; size++)
			{
				final int level = minimumLevel + size % 4;
				final var role = form == AcademyGraciaCombat068.Form.KAMAEL ? PlayerClass.MALE_SOUL_HOUND : PlayerClass.SAGITTARIUS;
				final int projectile = switch (form) { case FALCON -> 891; case OWL -> 892; case KAMAEL -> 1544; };
				final var skill = AcademyAcquisition066.formBar(form.entry(), false, true).stream()
					.filter(grant -> grant.skill().getId() == projectile && grant.first() <= level && grant.last() >= level)
					.map(AcademyAcquisition066.BarSkill::skill).findFirst().orElseThrow();
				for (int enemies = 1; enemies <= 2; enemies++)
				{ index = addGraciaScene(out, index, "GRACIA_FLIGHT_PARTY", form, skill, role, level, size, enemies); }
			}
		}
		return index;
	}

	private int addGraciaScene(StringBuilder out, int index, String axis, AcademyGraciaCombat068.Form form, Skill rank,
		PlayerClass role, int level, int size, int enemies)
	{
		final var allies = new ArrayList<Actor>(size);
		final int[] classes = new int[size];
		for (int slot = 0; slot < size; slot++)
		{
			final int exact = Math.min(85, level + slot % 4);
			classes[slot] = roleAt(slot == 0 ? role : RAID_ROLES.get(slot), exact);
			allies.add(new Actor(exact, slot % 2 == 0 ? "ordinary" : "budget"));
		}
		final var roster = enemies == 1 ? List.of(new Npc(AcademyGraciaCombat068.FIRST_ZOMBIE, 75))
			: List.of(new Npc(AcademyGraciaCombat068.FIRST_ZOMBIE, 75), new Npc(AcademyGraciaCombat068.SECOND_ZOMBIE, 76));
		final var setup = new AcademyScenarioSpec(allies, List.of(), roster, form.encounter, List.of());
		final long seed = 68100L + index;
		final var recipe = new Recipe(arena, classes, new int[0], level, enemies, seed, "ordinary", AcademyGraciaCombat068.SECONDS, false, seed, setup);
		final String id = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(),
			22, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + size + enemies;
		add(out, axis, new Job(index, 0, 0, false, recipe, Phase.FIT, id));
		return index + 1;
	}

	private int addSepulcherHealingResponses(StringBuilder out, int index)
	{
		final var hazard = FourSepulcherHazards.HEALING;
		final var data = NpcData.getInstance();
		final var charm = data.getTemplate(hazard.charm());
		final var astrologer = data.getTemplate(AcademySepulcherHazard068.ASTROLOGER);
		final var knight = data.getTemplate(AcademySepulcherHazard068.KNIGHT);
		for (int size = FourSepulcherHazards.MIN_PARTY; size <= 9; size++)
		{
			final var allies = new ArrayList<Actor>(size);
			final var classes = new int[size];
			for (int slot = 0; slot < size; slot++)
			{
				final int level = 77 + (size + slot + hazard.ordinal()) % 6;
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget"));
			}
			final var anchor = new Npc(charm.getId(), charm.getLevel(), 3);
			for (var foes : List.of(List.of(anchor), List.of(anchor, new Npc(astrologer.getId(), astrologer.getLevel()),
				new Npc(knight.getId(), knight.getLevel()))))
			{
				if (AcademySepulcherHazard068.stock(hazard, AcademySepulcherHazard068.room(hazard, size, foes.size())) == null)
				{ throw new IllegalStateException("ACADEMY_068_STOCK_HEALING_ZONE"); }
				final int level = allies.getFirst().level();
				final var setup = new AcademyScenarioSpec(allies, List.of(), foes, "ordinary", List.of(),
					new NpcCast(0, -1, hazard.skill(), hazard.rank()));
				final long seed = 68100L + index;
				final var scene = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
					AcademySepulcherHazard068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, hazard.skill(), hazard.rank(),
					hazard.skill(), hazard.rank(), AcademyNpcScenario068.OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0])))
					+ "@o" + size + foes.size();
				add(out, AcademySepulcherHazard068.HEALING_RESPONSE, new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addVenomDisplacement(StringBuilder out, int index)
	{
		final var source = NpcData.getInstance().getTemplate(VenomRaidDisplacement.VENOM);
		if (!permittedEncounter(source) || !source.isType("RaidBoss"))
		{ throw new IllegalStateException("ACADEMY_068_VENOM_SOURCE"); }
		for (int id : List.of(VenomRaidDisplacement.SINGLE, VenomRaidDisplacement.AREA))
		{
			final var rank = VenomRaidDisplacement.rank(id);
			if (rank == null) { throw new IllegalStateException("ACADEMY_068_VENOM_CAST:" + id); }
			out.append("STOCK_SCRIPTED_NPC_DISPLACEMENT\t").append(source.getId()).append('\t').append(rank.getId()).append('\t')
				.append(rank.getLevel()).append("\tRUNE_CASTLE_ACTIVE_SIEGE_PHASE/onAttack/onSpellFinished\n");
			for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
			{
				final var allies = new ArrayList<Actor>(size);
				final int[] classes = new int[size];
				for (int slot = 0; slot < size; slot++)
				{
					final int level = source.getLevel() + slot % 4;
					final var role = slot == 2 ? PlayerClass.SAGITTARIUS : RAID_ROLES.get(slot);
					classes[slot] = roleAt(role, level);
					allies.add(new Actor(level, "ordinary"));
				}
				final var roster = List.of(new Npc(source.getId(), source.getLevel()));
				final int level = allies.getFirst().level();
				final var setup = new AcademyScenarioSpec(allies, List.of(), roster, "raid:stock", List.of(),
					new NpcCast(0, 0, rank.getId(), rank.getLevel()));
				final long seed = 68100L + index;
				final var scene = new Recipe(arena, classes, new int[0], level, 1, seed, "ordinary", AcademyVenomRaid068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, id, 1, id, 1,
					42, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@t" + size + "1";
				add(out, AcademyVenomRaid068.AXIS, new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addGraciaControl(StringBuilder out, int index)
	{
		final var form = AcademyGraciaCombat068.Form.OWL;
		for (int size = 1; size <= 9; size++)
		{
			for (int id : List.of(AcademyGraciaCombat068.FIRST_ZOMBIE, AcademyGraciaCombat068.SECOND_ZOMBIE))
			{
				final var target = NpcData.getInstance().getTemplate(id);
				if (!AcademyQuietField068.supplies(target, AcademyQuietField068.airMarker()))
				{ throw new IllegalStateException("ACADEMY_068_GRACIA_CONTROL_NPC:" + id); }
				final int level = 76 + size % 4;
				final var allies = new ArrayList<Actor>(size);
				final var classes = new int[size];
				for (int slot = 0; slot < size; slot++)
				{
					final int exact = level - slot % 2;
					classes[slot] = roleAt(slot == 0 ? PlayerClass.SAGITTARIUS : RAID_ROLES.get(slot), exact);
					allies.add(new Actor(exact, "budget"));
				}
				final var root = AcademyAcquisition066.formBar(form.entry(), false, true).stream()
					.filter(grant -> grant.skill().getId() == AcademyGraciaCombat068.SKY_CLUTCH && grant.first() <= level && level <= grant.last())
					.map(AcademyAcquisition066.BarSkill::skill).findFirst().orElseThrow();
				final var roster = List.of(new Npc(id, target.getLevel()));
				final var setup = new AcademyScenarioSpec(allies, List.of(), roster, AcademyGraciaCombat068.CONTROL, List.of());
				final long seed = 68100L + index;
				final var scene = new Recipe(arena, classes, new int[0], level, 1, seed, "budget", AcademyGraciaCombat068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, root.getId(), root.getLevel(),
					root.getId(), root.getLevel(), 22, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + size + "1";
				add(out, "GRACIA_CONTROL_WINDOW", new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addGroundMounts(StringBuilder out, int index)
	{
		for (var pet : PetDataTable.getInstance().definitions())
		{
			final int control = pet.getItemId();
			if (!AcademyGroundMount068.control(control)) { continue; }
			final var item = ItemData.getInstance().getTemplate(control);
			final int hall = item.directClanHallIds().stream().mapToInt(Integer::intValue).min().orElse(0);
			for (int size = 1; size <= 9; size++)
			{
				final int petLevel = Math.min(Math.min(85, pet.getMaxLevel()), Math.max(55, pet.getMinLevel()) + size - 1);
				final int level = Math.min(85, petLevel + 1);
				final var allies = new ArrayList<Actor>(size);
				final int[] classes = new int[size];
				for (int slot = 0; slot < size; slot++)
				{
					final int exact = Math.clamp(level - slot % 4, 1, 85);
					classes[slot] = roleAt(RAID_ROLES.get(slot), exact);
					allies.add(new Actor(exact, "ordinary"));
				}
				final var call = new PetCall(new Link(true, control, petLevel), hall);
				final var setup = new AcademyScenarioSpec(allies, List.of(), List.of(near(level - 3)), AcademyGroundMount068.ENCOUNTER,
					List.of(), null, null, null, null, null, null, call, null);
				final long seed = 68100L + index;
				final var recipe = new Recipe(arena, classes, new int[0], level, 1, seed, "ordinary", AcademyGroundMount068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, 0, 0, 0, 0, 220, WeaponType.SWORD) + "@o" + size + "1";
				add(out, "GROUND_MOUNT_COMBAT_APPROACH", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private static List<Npc> farmTransferRoster(int[] ids, int size)
	{
		final var roster = new ArrayList<Npc>(size);
		for (int slot = 0; slot < size; slot++)
		{
			final var template = NpcData.getInstance().getTemplate(ids[slot]);
			roster.add(new Npc(template.getId(), template.getLevel()));
		}
		return List.copyOf(roster);
	}

	private static Npc farmSingle(NpcTemplate candidate)
	{
		if (AcademyActors.lastImperialTombNpc(candidate.getId())) { return fieldLizardman(candidate.getLevel()); }
		if (!AcademyActors.combatNpcAvailable(candidate.getId())) { candidate = epicFieldReplacement(candidate.getLevel()); }
		return new Npc(candidate.getId(), candidate.getLevel());
	}

	private static NpcTemplate epicFieldReplacement(int level)
	{
		// Same-level social actors with permanent stock placements across independent hunting zones.
		final int id = switch (level)
		{
			case 35 -> 22022;
			case 37 -> 21640;
			case 38 -> 20580;
			case 39 -> 21642;
			case 49 -> 20685;
			case 50 -> 21151;
			case 55 -> 21797;
			case 74 -> 21517;
			case 85 -> 22852;
			default -> throw new IllegalStateException("ACADEMY_068_FIELD_EPIC_REPLACEMENT_LEVEL:" + level);
		};
		final var field = NpcData.getInstance().getTemplate(id);
		if (field == null || !field.isType("Monster") || field.getLevel() != level || !AcademyEncounterProfiles068.social(field)
			|| field.getExp() <= 0 || !permittedEncounter(field))
		{ throw new IllegalStateException("ACADEMY_068_FIELD_EPIC_REPLACEMENT:" + id); }
		return field;
	}

	private static List<Npc> farmPack(List<NpcTemplate> ordinary, NpcTemplate candidate, int count)
	{
		final var leader = AcademyActors.lastImperialTombNpc(candidate.getId())
			? NpcData.getInstance().getTemplate(SEL_MAHUM_RECRUIT)
			: !AcademyActors.combatNpcAvailable(candidate.getId()) ? epicFieldReplacement(candidate.getLevel()) : candidate;
		if (leader == null || !leader.isType("Monster") || !AcademyEncounterProfiles068.social(leader)
			|| leader.getLevel() != candidate.getLevel()) { throw new IllegalStateException("ACADEMY_068_STOCK_PACK_REPLACEMENT"); }
		final var siblings = ordinary.stream().filter(template -> AcademyActors.combatNpcAvailable(template.getId())
			&& template != leader && template.isClan(leader.getClans())
			&& AcademyEncounterProfiles068.social(template) && Math.abs(template.getLevel() - leader.getLevel()) <= 5)
			.sorted(Comparator.comparingInt((NpcTemplate template) -> Math.abs(template.getLevel() - leader.getLevel()))
				.thenComparingInt(NpcTemplate::getId)).toList();
		final var members = new ArrayList<Npc>(count);
		members.add(new Npc(leader.getId(), leader.getLevel()));
		for (int i = 1; i < count; i++)
		{
			final var template = siblings.isEmpty() ? leader : siblings.get((i - 1) % siblings.size());
			members.add(new Npc(template.getId(), template.getLevel()));
		}
		return List.copyOf(members);
	}

	private int addFarmScene(StringBuilder out, AcademySkillCurriculum curriculum, int index, List<Npc> roster, int count, int variation)
	{
		final int delta = List.of(-2, 0, 2, 5, -5).get(variation % 5);
		final int level = Math.clamp(roster.getFirst().level() + delta, 7, 85);
		final var roles = List.of(PlayerClass.PHOENIX_KNIGHT, PlayerClass.ARCHMAGE, PlayerClass.SAGITTARIUS);
		final int[] classes = new int[count];
		classes[0] = roleAt(roles.get(variation % roles.size()), level);
		var skill = farmOpening(curriculum, classes[0], level);
		if (skill == null)
		{
			classes[0] = roleAt(PlayerClass.PHOENIX_KNIGHT, level);
			skill = farmOpening(curriculum, classes[0], level);
		}
		if (skill == null) { throw new IllegalStateException("ACADEMY_068_FARM_OPENING"); }
		final var allies = new ArrayList<Actor>(count);
		allies.add(new Actor(level, variation % 3 == 1 ? "budget" : "ordinary"));
		for (int i = 1; i < count; i++)
		{
			final int allyLevel = Math.clamp(level + (i % 5) - 2, 7, 85);
			classes[i] = roleAt(RAID_ROLES.get(i), allyLevel);
			allies.add(new Actor(allyLevel, i % 2 == 0 ? "budget" : "ordinary"));
		}
		final var scene = recipe(classes, allies, new int[0], List.of(), roster, 68100L + index);
		final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
		final String objective = AcademyObjectivePlan.id(count == 1 ? "cb" : "gb", classes[0], level, level, 0, 0,
			skill.getId(), skill.getLevel(), 22, weapon) + "@o" + count + roster.size();
		final String axis = (count == 1 ? "FARM_SOLO" : "FARM_PARTY_" + count) + (roster.size() == 1 ? "_SINGLE" : "_PACK");
		add(out, axis, new Job(index, 0, 0, false, scene, Phase.FIT, objective));
		return index + 1;
	}

	private static Skill farmOpening(AcademySkillCurriculum curriculum, int clazz, int level)
	{
		return curriculum.ordinaryBook(clazz, level).stream().filter(skill -> skill.getId() == 3 || skill.getId() == 19
			|| skill.getId() == 1177).min(Comparator.comparingInt(skill -> skill.getId() == 19 ? 0 : skill.getId())).orElse(null);
	}

	private int addFarmRoleScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<NpcTemplate> ordinary,
		Set<NpcTemplate> sample, int index)
	{
		final var representatives = ordinary.stream().filter(sample::contains).toList();
		final var packTemplates = representatives.stream().filter(AcademyEncounterProfiles068::social).toList();
		final var packs = new HashMap<Integer, List<Npc>>();
		for (var template : packTemplates) { packs.put(template.getId(), farmPack(ordinary, template, 9)); }
		final var armed = new HashMap<String, Boolean>();
		final var weapons = ItemData.getInstance().getAllWeapons().stream().filter(AcademyEquipment066::candidate)
			.filter(weapon -> weapon.isAttackWeapon() && !weapon.isForceEquip() && !weapon.useWeaponSkillsOnly() && !weapon.isConditionAttached()
				&& (weapon.getBodyPart() == BodyPart.R_HAND || weapon.getBodyPart() == BodyPart.LR_HAND)
				&& weapon.getReferencePrice() > 0 && (!weapon.isRange() || armed.computeIfAbsent(weapon.getItemType() + ":" + weapon.getCrystalTypePlus(),
					_ -> !ammunition(weapon).isEmpty()))
				&& (weapon.getReducedSoulShot() <= 0 || weapon.getReducedSoulShotChance() <= 0))
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		for (var profession : curriculum.professions())
		{
			final var clazz = PlayerClass.getPlayerClass(profession.id());
			final var preferred = AcademyActors.weaponFamily(clazz);
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				final int grade = PhantomCombatStockLoadout.expertiseAt(clazz, level);
				final var weapon = weapons.stream().filter(item -> item.getCrystalType().getLevel() <= grade
					&& (item.getItemType() == preferred || item.getItemType() == WeaponType.SWORD))
					.min(Comparator.<Weapon, Boolean>comparing(item -> item.getItemType() != preferred)
						.thenComparing(item -> clazz.isMage() && !item.isMagicWeapon())).orElseThrow();
				final var legal = curriculum.candidates(profession.id(), level).stream().filter(candidate -> lawfulFarmOpening(candidate.skill(), weapon)).toList();
				final var damage = legal.stream().filter(candidate -> candidate.kind() == AcademySkillCurriculum.Kind.DIRECT
					&& candidate.skill().getCastRange() >= 22 && !org.l2jmobius.gameserver.phantoms.combat.PhantomPvpSkillSafety.requiresRear(candidate.skill()))
					.map(AcademySkillCurriculum.Candidate::skill)
					.min(Comparator.comparingInt(Skill::getMagicLevel).reversed().thenComparingInt(Skill::getId)).orElse(null);
				final var heals = legal.stream().filter(candidate -> candidate.kind() == AcademySkillCurriculum.Kind.HEAL
					&& candidate.skill().getTargetType() == TargetType.ONE && candidate.skill().getCastRange() >= 36)
					.map(AcademySkillCurriculum.Candidate::skill).sorted(Comparator.comparingInt(Skill::getId)).limit(2).toList();
				final int variation = profession.id() + level;
				final int delta = DELTAS[1 + variation % (DELTAS.length - 2)];
				final int opponentLevel = Math.clamp(level + delta, 1, 85);
				final var single = closestFarmTemplate(representatives, opponentLevel);
				final var pack = closestFarmTemplate(packTemplates, opponentLevel);
				final var solo = List.of(farmSingle(single));
				final var group = packs.get(pack.getId()).subList(0, 2 + (variation / 2) % 8);
				final boolean soloPack = variation % 2 == 0;
				index = addFarmRoleScene(out, index, clazz, level, 1, soloPack ? group : solo, weapon.getItemType(), damage, List.of());
				index = addFarmRoleScene(out, index, clazz, level, 2 + (variation / 3) % 8, soloPack ? solo : group,
					weapon.getItemType(), damage, heals);
			}
		}
		return index;
	}

	private static boolean lawfulFarmOpening(Skill skill, Weapon weapon)
	{
		return !skill.isPvPOnly() && !skill.isGMSkill() && !skill.isSuicideAttack() && !skill.isTransformation()
			&& skill.getItemConsumeId() <= 0 && skill.getChargeConsumeCount() <= 0 && skill.getMaxSoulConsumeCount() <= 0
			&& skill.matchesScalarWeaponConditions(weapon);
	}

	private static NpcTemplate closestFarmTemplate(List<NpcTemplate> candidates, int level)
	{
		return candidates.stream().min(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - level))
			.thenComparingInt(NpcTemplate::getId)).orElseThrow();
	}

	private int addFarmRoleScene(StringBuilder out, int index, PlayerClass clazz, int level, int count, List<Npc> opponents,
		WeaponType weapon, Skill damage, List<Skill> heals)
	{
		final int variation = clazz.getId() + level;
		final var profiles = List.of("ordinary", "budget", "partial", "good");
		final var allies = new ArrayList<Actor>(count);
		final int[] classes = new int[count];
		classes[0] = clazz.getId();
		allies.add(new Actor(level, variation / 2 % 2 == 0 ? "ordinary" : "budget"));
		for (int i = 1; i < count; i++)
		{
			final int memberLevel = Math.clamp(level + (i % 5) - 2, 1, 85);
			int member = roleAt(RAID_ROLES.get((variation + i) % RAID_ROLES.size()), memberLevel);
			if (i == 1 && member == clazz.getId())
			{
				member = RAID_ROLES.stream().mapToInt(role -> roleAt(role, memberLevel)).filter(id -> id != clazz.getId()).findFirst().orElseThrow();
			}
			classes[i] = member;
			allies.add(new Actor(memberLevel, profiles.get((variation + i) % profiles.size())));
		}
		final boolean healing = heals.size() == 2;
		final Skill first = healing ? heals.getFirst() : null;
		final Skill second = healing ? heals.getLast() : damage;
		final String product = healing ? "gh" : damage == null ? "eb" : count == 1 ? "cb" : "gb";
		final String id = AcademyObjectivePlan.id(product, clazz.getId(), level, level, first == null ? 0 : first.getId(), first == null ? 0 : first.getLevel(),
			second == null ? 0 : second.getId(), second == null ? 0 : second.getLevel(), 22, weapon) + "@o" + count + opponents.size();
		final String axis = (count == 1 ? "FARM_ROLE_SOLO_" : "FARM_ROLE_PARTY_") + (opponents.size() == 1 ? "SINGLE" : "PACK");
		final var scene = recipe(classes, allies, new int[0], List.of(), opponents, 68100L + index);
		add(out, axis, new Job(index, 0, 0, false, scene, Phase.FIT, id));
		return index + 1;
	}

	private static int roleAt(PlayerClass role, int level)
	{
		while (PhantomProgressionService.minimumProfessionLevel(role.level()) > level) { role = role.getParent(); }
		return role.getId();
	}

	private int addChannelScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var available = new HashSet<Skill>();
		for (var profession : curriculum.professions())
		{
			final var previous = new HashSet<Skill>();
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (!skill.isChanneling() || skill.getChannelingSkillId() <= 0 || !previous.add(skill)
						|| !AcademyScenario066.nativeChannel(skill)) { continue; }
					available.add(skill);
					index = addRank(out, "CHANNEL_NATIVE", index, profession.id(), level, skill, "", curriculum.requiredWeaponFamilies(skill));
				}
			}
		}
		SkillData.getInstance().getLoadedDefinitions().stream().filter(skill -> skill.isChanneling() && skill.getChannelingSkillId() > 0)
			.sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).forEach(skill ->
				out.append("CHANNEL_ROUTE\t").append(skill.getId()).append('\t').append(skill.getLevel()).append('\t')
					.append(skill.getChannelingSkillId()).append('\t').append(available.contains(skill) ? "ORDINARY_EXACT_SCENE" : "CONTEXT_REQUIRED")
					.append("\tSkillChannelizer\n"));
		return index;
	}

	private int addStatusScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var rankAdmission = new IdentityHashMap<Skill, Boolean>();
		final var prepared = new HashSet<String>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (!rankAdmission.computeIfAbsent(skill, AcademyScenario066::nativeStatus)
						|| !prepared.add(profession.id() + "/" + skill.getId() + "/" + skill.getLevel())) { continue; }
					final int recipient = statusRecipient(skill);
					if (recipient < 0) { continue; }
					for (boolean pvp : List.of(false, true))
					{
						final var status = new Status(0, recipient, skill.getId(), skill.getLevel(), true);
						final int[] classes = !skill.isDebuff() && recipient == 1 ? new int[] { profession.id(), 0 } : new int[] { profession.id() };
						final var actor = new Actor(level, "ordinary");
						final var allies = classes.length == 2 ? List.of(actor, actor) : List.of(actor);
						final var plan = statusRecipe(pvp, classes, allies, List.of(status), 68100L + index);
						add(out, skill.isDebuff() ? "ORDINARY_STATUS_DEBUFF" : recipient == 0 ? "ORDINARY_STATUS_SELF" : "ORDINARY_STATUS_ALLY",
							index++, plan);
					}
				}
			}
		}
		for (int role : new int[] { 88, 94, 90 })
		{
			for (boolean pvp : List.of(false, true))
			{
				for (int effects : new int[] { 0, 3, 6 })
				{
					add(out, switch (effects) { case 0 -> "SUPPORT_PROFILE_NONE"; case 3 -> "SUPPORT_PROFILE_PARTIAL"; default -> "SUPPORT_PROFILE_FULL"; },
						index, supportProfile(curriculum, role, pvp, effects, 68100L + index));
					index++;
				}
			}
		}
		return index;
	}

	private static int statusRecipient(Skill skill)
	{
		return skill.isDebuff() ? switch (skill.getTargetType())
		{
			case ONE, AREA, AREA_UNDEAD, AURA, BEHIND_AREA, BEHIND_AURA, FRONT_AREA, FRONT_AURA, UNDEAD -> 1;
			default -> -1;
		} : switch (skill.getTargetType())
		{
			case SELF, AURA, AURA_FRIENDLY, PARTY -> 0;
			case ONE, AREA_FRIENDLY, PARTY_MEMBER, PARTY_NOTME, PARTY_OTHER, TARGET_PARTY -> 1;
			default -> -1;
		};
	}

	Recipe supportProfile(AcademySkillCurriculum curriculum, int role, boolean pvp, int count, long seed)
	{
		final Map<Integer, int[]> desired = Map.of(
			88, new int[] { 1068, 1040, 1086, 1077, 1240, 1242 },
			94, new int[] { 1059, 1040, 1078, 1303, 1035, 1189 },
			90, new int[] { 1040, 1035, 1036, 1045, 1068, 1086 });
		final int[] ids = desired.get(role);
		if (ids == null || count < 0 || count > ids.length) { throw new IllegalArgumentException("ACADEMY_SUPPORT_PROFILE"); }
		final int supporter = role == 94 ? 112 : 98;
		final var book = curriculum.ordinaryBook(supporter, 85);
		final var statuses = new ArrayList<Status>();
		final var slots = new HashSet<AbnormalType>();
		for (int i = 0; i < count; i++)
		{
			final int id = ids[i];
			final var skill = book.stream().filter(candidate -> candidate.getId() == id).findFirst().orElseThrow();
			if (!AcademyScenario066.nativeStatus(skill) || skill.isDebuff()
				|| !skill.getAbnormalType().isNone() && !slots.add(skill.getAbnormalType()))
			{ throw new IllegalStateException("ACADEMY_SUPPORT_PROFILE_STOCK:" + id); }
			statuses.add(new Status(1, 0, id, skill.getLevel(), true));
		}
		return statusRecipe(pvp, new int[] { role, supporter }, List.of(new Actor(82, "ordinary"), new Actor(85, "ordinary")), statuses, seed);
	}

	private Recipe statusRecipe(boolean pvp, int[] classes, List<Actor> allies, List<Status> statuses, long seed)
	{
		final int level = allies.getFirst().level();
		final var monsters = pvp ? List.<Npc>of() : List.of(near(level));
		return new Recipe(arena, classes, pvp ? new int[] { 0 } : new int[0], level, monsters.size(), seed,
			"ordinary", 24, false, seed, new AcademyScenarioSpec(allies, pvp ? List.of(new Actor(level, "ordinary")) : List.of(),
				monsters, "ordinary", statuses));
	}

	private record EquipmentTrigger(String provider, List<Piece> pieces, int minimumLevel, OptionSkillHolder trigger) { }

	private record EquipmentGrant(String provider, List<Piece> pieces, int minimumLevel, int option, Skill rank) { }

	private int addEquipmentScenes(StringBuilder out, List<ItemTemplate> equipment, Map<String, EquipmentTrigger> triggers,
		Map<String, EquipmentGrant> grants, int index)
	{
		final var augmentProfiles = new HashSet<String>();
		final var elementalProfiles = new HashSet<String>();
		final var enchantProfiles = new HashSet<String>();
		final var optionData = EnchantItemOptionsData.getInstance();
		final var elementalStones = ItemData.getInstance().getAllEtcItems().stream().filter(ItemTemplate::isStackable)
			.mapToInt(ItemTemplate::getId).filter(id -> Elementals.getItemElemental(id) != null).sorted().toArray();
		for (var item : equipment)
		{
			final int clazz = equipmentClass(item);
			final var pieces = item.getBodyPart() == BodyPart.DECO
				? List.of(new Piece(9589, 0), new Piece(item.getId(), 0)) : List.of(new Piece(item.getId(), 0));
			final var supplies = item instanceof Weapon weapon ? ammunition(weapon) : List.<Supply>of();
			final String axis = item instanceof Weapon weapon && (weapon.hasSkills() || weapon.hasTriggeredSkills())
				? "WEAPON_SA_CANDIDATE" : item instanceof Weapon ? "WEAPON_ID_CANDIDATE" : "ARMOR_JEWEL_ID_CANDIDATE";
			add(out, axis, index, gearScene(clazz, new Gear(pieces, supplies, Shot.NONE, 0), index));
			index++;
			final var thresholds = new java.util.TreeSet<>(optionData.getLevels(item.getId()));
			if (item instanceof Weapon weapon && weapon.getEnchant4Skill() != null) { thresholds.add(4); }
			for (int enchant : thresholds)
			{
				if (!AcademyEquipment066.enchantReachable(item, enchant)) { continue; }
				final var enchanted = new ArrayList<>(pieces);
				enchanted.set(enchanted.size() - 1, new Piece(item.getId(), enchant));
				final var options = optionData.getOptions(item.getId(), enchant);
				if (options != null)
				{
					addEnchantTriggers(out, triggers, List.copyOf(enchanted), options.getOptions());
					addEnchantGrants(grants, List.copyOf(enchanted), options.getOptions());
				}
				add(out, "ITEM_ENCHANT_OPTION_CANDIDATE", index, gearScene(clazz, new Gear(enchanted, supplies, Shot.NONE, 0), index));
				index++;
			}
			if (item instanceof Armor && ArmorSetData.getInstance().isArmorSet(item.getId()))
			{ index = addSetVariants(out, item, equipment, clazz, index); }
			final String family = item.getItemType() + ":" + item.getCrystalType() + ":" + (item instanceof Armor ? item.getBodyPart() : "");
			if (item.isElementable() && item.getElementals() == null && elementalProfiles.add(family))
			{ index = addElements(out, item, supplies, clazz, elementalStones, index); }
			if (AcademyEquipment066.enchantReachable(item, 1) && enchantProfiles.add(family))
			{
				for (int enchant = 1; enchant <= 255 && AcademyEquipment066.enchantReachable(item, enchant); enchant++)
				{
					final var enchanted = new ArrayList<>(pieces);
					enchanted.set(enchanted.size() - 1, new Piece(item.getId(), enchant));
					add(out, "ENCHANT_CURVE_CANDIDATE", index, gearScene(clazz, new Gear(enchanted, supplies, Shot.NONE, 0), index));
					index++;
				}
			}
			final String augmentAxis = item instanceof Weapon ? item.isMagicWeapon() ? "MAGIC_WEAPON_AUGMENT" : "PHYSICAL_WEAPON_AUGMENT"
				: switch (item.getBodyPart())
				{
					case LR_FINGER -> "RING_AUGMENT";
					case LR_EAR -> "EARRING_AUGMENT";
					case NECK -> "NECKLACE_AUGMENT";
					default -> "";
				};
			if (!augmentAxis.isEmpty() && !augmentProfiles.contains(augmentAxis))
			{
				final var routes = AcademyEquipment066.retailAugments(item);
				if (!routes.isEmpty())
				{
					augmentProfiles.add(augmentAxis);
					addAugmentTriggers(out, triggers, item, augmentAxis, routes);
					addAugmentGrants(out, grants, item, augmentAxis, routes);
					index = addAugments(out, item, supplies, clazz, augmentAxis, routes, index);
				}
			}
		}
		return index;
	}

	private static List<Skill> optionRanks(int id)
	{
		final var option = OptionData.getInstance().getOptions(id);
		if (option == null) { return List.of(); }
		return java.util.stream.Stream.of(option.getActiveSkill(), option.getPassiveSkill()).filter(java.util.Objects::nonNull).toList();
	}

	private static void addEnchantGrants(Map<String, EquipmentGrant> grants, List<Piece> pieces, int[] options)
	{
		final var source = pieces.getLast();
		for (int option : options)
		{
			for (var rank : optionRanks(option))
			{
				final String key = "ENCHANT:" + source.id() + ":" + source.enchant() + ":" + option + ":" + rank.getId();
				grants.put(key, new EquipmentGrant("ENCHANT", pieces, 1, option, rank));
			}
		}
	}

	private static void addAugmentGrants(StringBuilder out, Map<String, EquipmentGrant> grants, ItemTemplate item, String profile,
		List<AcademyEquipment066.AugmentRoute> routes)
	{
		final var missingCompanion = new TreeMap<String, String>();
		for (var route : routes)
		{
			for (boolean low : List.of(true, false))
			{
				final var options = low ? route.options().first() : route.options().second();
				final var others = low ? route.options().second() : route.options().first();
				final String provider = profile + (low ? "_LOW" : "_HIGH");
				final int quiet = others.stream().mapToInt(Integer::intValue).filter(id -> optionRanks(id).isEmpty() && activationSkills(id).isEmpty()).findFirst().orElse(0);
				for (int option : options)
				{
					for (var rank : optionRanks(option))
					{
						final String key = provider + ":" + option + ":" + rank.getId() + ":" + rank.getLevel();
						if (grants.containsKey(key)) { continue; }
						final int companion = quiet != 0 ? quiet : others.stream().mapToInt(Integer::intValue)
							.filter(id -> optionRanks(id).stream().noneMatch(other -> other.getId() == rank.getId())).findFirst().orElse(0);
						if (companion == 0) { missingCompanion.put(key, provider + "\t" + option + "\t" + rank.getId() + "\t" + rank.getLevel()); continue; }
						final var augment = new Augment(route.stone(), low ? option : companion, low ? companion : option);
						grants.put(key, new EquipmentGrant(provider, List.of(new Piece(item.getId(), 0, List.of(), augment)), route.minimumLevel(), option, rank));
					}
				}
			}
		}
		missingCompanion.forEach((key, row) ->
		{
			if (!grants.containsKey(key)) { out.append("EQUIPMENT_GRANT_BLOCKED\t").append(row).append("\tNO_DISTINCT_RETAIL_COMPANION\n"); }
		});
	}

	private static void addEnchantTriggers(StringBuilder out, Map<String, EquipmentTrigger> triggers, List<Piece> pieces, int[] options)
	{
		final var winning = new LinkedHashMap<Integer, OptionSkillHolder>();
		final var source = pieces.getLast();
		for (int id : options)
		{
			for (var holder : activationSkills(id))
			{
				final var previous = winning.put(holder.getSkill().getId(), holder);
				if (previous != null && previous.getOptionId() != holder.getOptionId())
				{ out.append("OPTION_TRIGGER_SHADOWED\t").append(source.id()).append('\t').append(source.enchant())
					.append('\t').append(previous.getOptionId()).append('\t').append(holder.getOptionId()).append('\n'); }
			}
		}
		for (var holder : winning.values())
		{
			final String key = "ENCHANT:" + source.id() + ":" + source.enchant() + ":" + optionIdentity(holder);
			triggers.put(key, new EquipmentTrigger("ENCHANT", pieces, 1, holder));
		}
	}

	private static void addAugmentTriggers(StringBuilder out, Map<String, EquipmentTrigger> triggers, ItemTemplate item, String profile,
		List<AcademyEquipment066.AugmentRoute> routes)
	{
		final var blocked = new java.util.TreeSet<Integer>();
		for (var route : routes)
		{
			final var first = route.options().first();
			final var second = route.options().second();
			for (boolean low : List.of(true, false))
			{
				final var options = low ? first : second;
				final var companions = low ? second : first;
				for (int option : options)
				{
					final var linked = activationSkills(option);
					if (linked.isEmpty()) { continue; }
					final int companion = companions.stream().filter(other -> activationSkills(other).isEmpty()).mapToInt(Integer::intValue)
						.findFirst().orElse(0);
					for (var holder : linked)
					{
						final String key = profile + ":" + low + ":" + optionIdentity(holder);
						if (triggers.containsKey(key)) { continue; }
						if (companion == 0) { blocked.add(option); continue; }
						final var aug = new Augment(route.stone(), low ? option : companion, low ? companion : option);
						triggers.put(key, new EquipmentTrigger(profile + (low ? "_LOW" : "_HIGH"),
							List.of(new Piece(item.getId(), 0, List.of(), aug)), route.minimumLevel(), holder));
					}
				}
			}
		}
		for (int option : blocked)
		{
			if (triggers.values().stream().noneMatch(fixture -> fixture.provider().startsWith(profile) && fixture.trigger().getOptionId() == option))
			{ out.append("OPTION_TRIGGER_BLOCKED\t").append(profile).append('\t').append(option).append("\tNO_ISOLATED_RETAIL_COMPANION\n"); }
		}
	}

	private static List<OptionSkillHolder> activationSkills(int option)
	{
		final var stock = OptionData.getInstance().getOptions(option);
		return stock == null ? List.of() : stock.getActivationSkills();
	}

	private static String optionIdentity(OptionSkillHolder holder)
	{
		return holder.getOptionId() + ":" + holder.getSkillType() + ":" + holder.getSkill().getId() + ":" + holder.getSkill().getLevel();
	}

	private int addElements(StringBuilder out, ItemTemplate item, List<Supply> supplies, int clazz, int[] stones, int index)
	{
		final int first = item instanceof Weapon ? Elementals.FIRST_WEAPON_BONUS : Elementals.ARMOR_BONUS;
		for (int stone : stones)
		{
			final int limit = AcademyEquipment066.attributeLimit(item, stone);
			if (limit == 0) { continue; }
			for (int power : java.util.stream.IntStream.of(Math.min(first, limit), limit).distinct().toArray())
			{
				final var gear = new Gear(List.of(new Piece(item.getId(), 0, List.of(new Attribute(stone, power)))), supplies, Shot.NONE, 0);
				add(out, "ELEMENT_STONE_POWER_CANDIDATE", index, gearScene(clazz, gear, index));
				index++;
			}
		}
		return index;
	}

	private int addDyeScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		for (var pair : curriculum.professions())
		{
			final var profession = PlayerClass.getPlayerClass(pair.id());
			if (profession.level() == 0) { continue; }
			final var dyes = HennaData.getInstance().getHennaList(profession).stream()
				.filter(henna -> henna.isAllowedClass(profession) && henna.getWearCount() > 0 && henna.getWearFee() > 0)
				.mapToInt(Henna::getDyeId).distinct().sorted().toArray();
			for (int dye : dyes)
			{
				final var gear = new Gear(List.of(), List.of(), Shot.NONE, 0, List.of(dye));
				final var setup = List.of(new Actor(pair.lastLevel(), "ordinary", gear));
				add(out, "DYE_CLASS_CANDIDATE", index, recipe(new int[] { pair.id() }, setup, new int[0], List.of(),
					List.of(near(pair.lastLevel())), 68100L + index));
				index++;
			}
		}
		return index;
	}

	private int addAugments(StringBuilder out, ItemTemplate item, List<Supply> supplies, int clazz, String axis,
		List<AcademyEquipment066.AugmentRoute> routes, int index)
	{
		for (var route : routes)
		{
			final var first = route.options().first();
			final var second = route.options().second();
			for (int i = 0; i < Math.max(first.size(), second.size()); i++)
			{
				final var aug = new Augment(route.stone(), first.get(i % first.size()), second.get(i % second.size()));
				final var gear = new Gear(List.of(new Piece(item.getId(), 0, List.of(), aug)), supplies, Shot.NONE, 0);
				add(out, axis, index, gearScene(clazz, gear, index));
				index++;
			}
		}
		return index;
	}

	private int addSetVariants(StringBuilder out, ItemTemplate chest, List<ItemTemplate> equipment, int clazz, int index)
	{
		final var complete = setPieces(chest, equipment);
		if (complete.isEmpty()) { return index; }
		final var set = ArmorSetData.getInstance().getSet(chest.getId());
		final var data = ItemData.getInstance();
		for (var item : equipment)
		{
			final boolean shield = set.containShield(item.getId());
			int replacement = -1;
			for (int i = 1; !shield && i < complete.size(); i++)
			{
				final var standard = data.getTemplate(complete.get(i).id());
				if (item.getId() != standard.getId() && item.getBodyPart() == standard.getBodyPart()
					&& set.containItem(standard.getBodyPart().getPaperdollSlot(), item.getId()))
				{ replacement = i; break; }
			}
			if (!shield && replacement < 0) { continue; }
			final var variant = new ArrayList<>(complete);
			final var piece = new Piece(item.getId(), 0);
			if (shield) { variant.add(piece); }
			else { variant.set(replacement, piece); }
			add(out, shield ? "SET_SHIELD_CANDIDATE" : "SET_ALTERNATIVE_PIECE_CANDIDATE", index,
				gearScene(clazz, new Gear(variant, List.of(), Shot.NONE, 0), index));
			index++;
		}
		return index;
	}

	private int addArmorSetCombatScenes(StringBuilder out, List<ItemTemplate> equipment, List<AcademyEquipment066.ShotSource> shotItems, int index)
	{
		out.append("ARMOR_SET_BATTLE_FIELDS\tseed\tchest\tprofile\tdomain\tclass\tlevel\tweapon\tskill\trank\n");
		final var armors = Arrays.stream(ItemData.getInstance().getAllItems()).filter(AcademyEquipment066::setArmorCandidate)
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		final var sets = ArmorSetData.getInstance();
		for (var chest : armors)
		{
			final var set = sets.getSet(chest.getId());
			if (set == null) { continue; }
			final var complete = setPieces(chest, armors);
			if (complete.isEmpty())
			{ out.append("ARMOR_SET_BATTLE_BLOCKED\t").append(chest.getId()).append("\tMISSING_STOCK_PART\n"); continue; }
			final boolean robe = chest.getItemType() == ArmorType.MAGIC;
			final var preferred = robe ? PlayerClass.ARCHMAGE : PlayerClass.PHOENIX_KNIGHT;
			final var clazz = Arrays.stream(PlayerClass.values()).filter(candidate -> candidate.level() == preferred.level()
				&& complete.stream().map(piece -> ItemData.getInstance().getTemplate(piece.id()))
					.allMatch(item -> AcademyEquipment066.allowsSetWearer(item, candidate)))
				.min(Comparator.comparing((PlayerClass candidate) -> candidate != preferred)
					.thenComparing(candidate -> candidate.isMage() != robe).thenComparingInt(PlayerClass::getId)).orElse(null);
			if (clazz == null)
			{ out.append("ARMOR_SET_BATTLE_BLOCKED\t").append(chest.getId()).append("\tNO_COMPATIBLE_STOCK_WEARER\n"); continue; }
			final int grade = complete.stream().map(piece -> ItemData.getInstance().getTemplate(piece.id()))
				.mapToInt(piece -> piece.getCrystalType().getLevel()).max().orElseThrow();
			int level = PhantomProgressionService.minimumProfessionLevel(clazz.level());
			while (level <= 85 && PhantomCombatStockLoadout.expertiseAt(clazz, level) < grade) { level++; }
			if (level > 85)
			{ out.append("ARMOR_SET_BATTLE_BLOCKED\t").append(chest.getId()).append("\tNO_LAWFUL_EXPERTISE\n"); continue; }
			final var weapon = equipment.stream().filter(item -> item instanceof Weapon w && w.getItemType() == WeaponType.SWORD
				&& !w.isConditionAttached() && !w.useWeaponSkillsOnly() && !w.hasSkills() && !w.hasTriggeredSkills()
				&& w.getReferencePrice() > 0 && w.getCrystalType().getLevel() <= grade)
				.map(Weapon.class::cast).max(Comparator.comparingInt((Weapon w) -> w.getCrystalType().getLevel())
					.thenComparing(w -> w.isMagicWeapon() == robe).thenComparingInt(w -> -w.getId())).orElseThrow();
			final int ss = shotItems.stream().filter(s -> s.mode() == Shot.SS && s.fits(weapon)).mapToInt(s -> s.item().getId()).findFirst().orElse(0);
			final var profiles = new LinkedHashMap<String, List<Piece>>();
			if (complete.size() > 1) { profiles.put("PARTIAL", complete.subList(0, complete.size() - 1)); }
			profiles.put("FULL", complete);
			if (!set.getEnchant6skillId().isEmpty() && complete.stream().allMatch(piece ->
				AcademyEquipment066.enchantReachable(ItemData.getInstance().getTemplate(piece.id()), 6)))
			{
				final var enchanted = complete.stream().map(piece -> new Piece(piece.id(), 6)).toList();
				final var below = new ArrayList<>(enchanted);
				below.set(below.size() - 1, new Piece(below.getLast().id(), 5));
				profiles.put("BELOW_6", below);
				profiles.put("ENCHANT_6", enchanted);
			}
			for (var piece : armors)
			{
				if (set.containShield(piece.getId()))
				{
					final var withShield = new ArrayList<>(complete);
					withShield.add(new Piece(piece.getId(), 0));
					profiles.put("SHIELD_" + piece.getId(), withShield);
				}
				for (int slot = 1; slot < complete.size(); slot++)
				{
					final var original = ItemData.getInstance().getTemplate(complete.get(slot).id());
					if (original.getId() != piece.getId() && original.getBodyPart() == piece.getBodyPart()
						&& set.containItem(piece.getBodyPart().getPaperdollSlot(), piece.getId()))
					{
						final var alternative = new ArrayList<>(complete);
						alternative.set(slot, new Piece(piece.getId(), 0));
						profiles.put("ALTERNATE_" + piece.getId(), alternative);
					}
				}
			}
			for (var profile : profiles.entrySet())
			{
				final String label = profile.getKey();
				if (profile.getValue().stream().map(piece -> ItemData.getInstance().getTemplate(piece.id()))
					.anyMatch(item -> !AcademyEquipment066.allowsSetWearer(item, clazz)))
				{ out.append("ARMOR_SET_VARIANT_BLOCKED\t").append(chest.getId()).append('\t').append(label).append("\tSTOCK_WEARER_CONDITION\n"); continue; }
				final var worn = new ArrayList<>(profile.getValue());
				worn.addFirst(new Piece(weapon.getId(), 0));
				final var ranks = label.equals("FULL") ? set.getSkills() : label.equals("ENCHANT_6") ? set.getEnchant6skillId()
					: label.startsWith("SHIELD_") ? set.getShieldSkillId() : List.<org.l2jmobius.gameserver.model.skill.holders.SkillHolder>of();
				final String axis = label.startsWith("SHIELD_") ? "SHIELD" : label.startsWith("ALTERNATE_") ? "ALTERNATE" : label;
				for (boolean pvp : List.of(false, true))
				{
					if (pvp && label.startsWith("ALTERNATE_")) { continue; }
					final var gear = new Gear(worn, List.of(), pvp && ss != 0 ? Shot.SS : Shot.NONE, pvp && ss != 0 ? 24 : 0,
						List.of(), pvp ? ss : 0);
					index = armorSetBattle(out, chest.getId(), label, axis, clazz, level, weapon, gear, null, pvp, index);
					for (var holder : ranks)
					{
						final var rank = holder.getSkill();
						if (rank != null && rank.getLevel() == holder.getSkillLevel() && !rank.isGMSkill() && (pvp || !rank.isPvPOnly())
							&& AcademyMechanics.bindings(rank).stream().allMatch(AcademyMechanics.Binding::researchable)
							&& (rank.isPassive() || AcademyScenario066.safeCast(rank, true)))
						{ index = armorSetBattle(out, chest.getId(), label, axis + "_RANK", clazz, level, weapon, gear, rank, pvp, index); }
					}
				}
			}
		}
		return index;
	}

	private int armorSetBattle(StringBuilder out, int chest, String label, String axis, PlayerClass clazz, int level, Weapon weapon,
		Gear gear, Skill rank, boolean pvp, int index)
	{
		final var scene = optionTriggerRecipe(clazz, level, gear, pvp, index);
		final int skill = rank == null ? 0 : rank.getId(), skillRank = rank == null ? 0 : rank.getLevel();
		final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, skill, skillRank, skill, skillRank, 22, weapon.getItemType());
		out.append("ARMOR_SET_BATTLE_SCENE\t").append(index).append('\t').append(chest).append('\t').append(label)
			.append('\t').append(pvp ? "PVP" : "PVE").append('\t').append(clazz.getId()).append('\t').append(level)
			.append('\t').append(weapon.getId()).append('\t').append(skill).append('\t').append(skillRank).append('\n');
		add(out, "ARMOR_SET_BATTLE_" + axis, new Job(index, 0, 0, false, scene, Phase.FIT, objective + (pvp ? "@p11" : "@o11")));
		return index + 1;
	}

	private int addDirectItemRanks(StringBuilder out, List<ItemTemplate> stock, List<AcademyEquipment066.ShotSource> shots,
		int index, String accessoryAxis, Set<Integer> accessoryRanks)
	{
		final boolean accessory = !accessoryAxis.isEmpty();
		if (!accessory) { out.append("DIRECT_ITEM_RANK_FIELDS\tseed\titem\tenchant\tskill\trank\tmode\tdomain\tclass\tlevel\n"); }
		final var items = Arrays.stream(ItemData.getInstance().getAllItems()).filter(AcademyEquipment066::itemRankCandidate)
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList();
		final var fallback = optionFallbackWeapon(stock);
		final var poleGroups = new HashSet<Integer>();
		for (var source : items)
		{
			final var itemRanks = AcademyEquipment066.itemRanks(source);
			final var weapon = source instanceof Weapon held ? held : fallback;
			final var ammunition = ammunition(weapon);
			for (var entry : itemRanks)
			{
				final Skill skill = entry.skill();
				final int rankId = skill.getId();
				if (accessory ? !accessoryRanks.contains(rankId) : ACCESSORY_COMBAT_RANKS.contains(rankId) || ACCESSORY_RECOVERY_RANKS.contains(rankId)
					|| MASK_COMBAT_RANKS.contains(rankId))
				{ continue; }
				if (restoredAgathionBuff(skill) || skill.getId() == AGATHION_TAUNT || skill.getId() == OUTSIDER_BUFF) { continue; }
				final var target = AcademyScenario066.target(skill);
				final var bindings = AcademyMechanics.bindings(skill);
				final var provider = itemRanks.stream().map(AcademyEquipment066.ItemRank::skill)
					.filter(candidate -> skill.requiredAgathionId() > 0 && AcademyScenario066.agathionSummonId(candidate) == skill.requiredAgathionId())
					.findFirst().orElse(null);
				final String blocked = directItemRestriction(source, weapon, ammunition, skill, entry.minimumEnchant(), bindings, provider);
				if (!blocked.isEmpty()) { directItemBlocked(out, source, entry, blocked); continue; }
				final var preferred = optionProfession(weapon, skill.isMagic());
				final boolean needsServitor = target == AcademyScenario066.Target.OWN_SUMMON && skill.getTargetType() == TargetType.SERVITOR;
				final var clazz = Arrays.stream(PlayerClass.values()).filter(candidate -> candidate.level() == preferred.level()
					&& (!needsServitor || candidate.isSummoner()) && AcademyEquipment066.allowsItemRankWearer(source, candidate)
					&& AcademyEquipment066.allowsItemRankWearer(weapon, candidate))
					.min(Comparator.comparing((PlayerClass candidate) -> candidate != preferred)
						.thenComparing(candidate -> candidate.isMage() != skill.isMagic()).thenComparingInt(PlayerClass::getId)).orElse(null);
				if (clazz == null) { directItemBlocked(out, source, entry, "EXACT_WEARER_OR_LINKED_CONTEXT_REQUIRED"); continue; }
				int level = PhantomProgressionService.minimumProfessionLevel(clazz.level());
				while (level <= 85 && PhantomCombatStockLoadout.expertiseAt(clazz, level)
					< Math.max(source.getCrystalType().getLevel(), weapon.getCrystalType().getLevel())) { level++; }
				if (level > 85) { directItemBlocked(out, source, entry, "NO_LAWFUL_EXPERTISE"); continue; }
				final var pieces = new ArrayList<Piece>();
				if (!(source instanceof Weapon)) { pieces.add(new Piece(weapon.getId(), 0)); }
				if (source.getBodyPart() == BodyPart.DECO) { pieces.add(new Piece(9589, 0)); }
				pieces.add(new Piece(source.getId(), entry.minimumEnchant()));
				final var statuses = provider == null ? List.<Status>of() : List.of(Status.agathion(0, provider.getId(), provider.getLevel(), skill.requiredAgathionId()));
				final boolean pvpOnly = skill.isPvPOnly() || target == AcademyScenario066.Target.ENEMY_SUMMON;
				final boolean mobCorpse = switch (skill.getTargetType()) { case CORPSE_MOB, AREA_CORPSE_MOB, AURA_CORPSE_MOB -> true; default -> false; };
				final var charge = skill.isMagic() ? Shot.SPS : Shot.SS;
				final int shotId = shots.stream().filter(s -> s.mode() == charge && s.fits(weapon)).mapToInt(s -> s.item().getId()).findFirst().orElse(0);
				final var supplies = new ArrayList<>(ammunition);
				if (accessory && skill.getItemConsumeId() > 0)
				{ supplies.add(new Supply(skill.getItemConsumeId(), skill.getItemConsumeCount())); }
				for (boolean pvp : pvpOnly ? List.of(true) : mobCorpse ? List.of(false) : List.of(false, true))
				{
					final var gear = new Gear(pieces, supplies, pvp && shotId > 0 ? charge : Shot.NONE, pvp && shotId > 0 ? 24 : 0,
						List.of(), pvp ? shotId : 0);
					index = addDirectItemRank(out, source, entry, clazz, level, weapon, gear, statuses, target, pvp, index, accessoryAxis);
				}
				if (skill.getId() == 3599 && weapon.getItemType() == WeaponType.POLE && poleGroups.add(weapon.getCrystalType().ordinal()))
				{
					final var gear = new Gear(pieces, ammunition, Shot.NONE, 0);
					final var pack = List.of(near(level - 2), near(level - 1), near(level - 3));
					final var shape = recipe(new int[] { clazz.getId() }, List.of(new Actor(level, "ordinary", gear)), new int[0], List.of(), pack, 68100L + index);
					final var id = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, 0, 0, 0, 0, 22, WeaponType.POLE) + "@o13";
					add(out, "DIRECT_ITEM_POLEARM_PACK", new Job(index++, 0, 0, false, shape, Phase.FIT, id));
				}
			}
		}
		return index;
	}

	private static String directItemRestriction(ItemTemplate source, Weapon weapon, List<Supply> ammunition, Skill skill, int enchant,
		List<AcademyMechanics.Binding> bindings, Skill agathion)
	{
		if (!AcademyEquipment066.enchantReachable(source, enchant)) { return "STOCK_ENCHANT_THRESHOLD_UNREACHABLE"; }
		if (weapon.isRange() && ammunition.isEmpty()) { return "EXACT_AMMUNITION_REQUIRED"; }
		if (skill.requiredAgathionId() > 0 && agathion == null) { return "EXACT_AGATHION_SOURCE_REQUIRED"; }
		if (directItemSeconds(source, skill) > 600) { return "NATIVE_EQUIP_OR_END_WINDOW_TOO_LONG"; }
		if (bindings.stream().anyMatch(binding -> binding.handler().equals("Escape") || binding.handler().equals("Teleport")))
		{ return "NATIVE_WORLD_CONTEXT_REQUIRED"; }
		if (skill.isGMSkill() || skill.isSuicideAttack() || bindings.stream().anyMatch(binding -> !binding.researchable()))
		{ return "NO_ADMITTED_NATIVE_COMPONENT"; }
		if (skill.isActive() && (skill.getTargetType() == TargetType.NONE || !AcademyScenario066.safeCast(skill, true)
			&& !(AcademyMechanics.bareAbnormalSlot(skill) && AcademyScenario066.admittedSlotTarget(skill))))
		{ return "SPECIALIZED_NATIVE_TARGET_OR_LIFECYCLE"; }
		return "";
	}

	private static void directItemBlocked(StringBuilder out, ItemTemplate source, AcademyEquipment066.ItemRank entry, String reason)
	{
		out.append("DIRECT_ITEM_RANK_BLOCKED\t").append(source.getId()).append('\t').append(entry.minimumEnchant()).append('\t')
			.append(entry.skill().getId()).append('\t').append(entry.skill().getLevel()).append('\t').append(reason).append('\n');
	}

	private int addDirectItemRank(StringBuilder out, ItemTemplate item, AcademyEquipment066.ItemRank entry, PlayerClass clazz, int level,
		Weapon weapon, Gear gear, List<Status> statuses, AcademyScenario066.Target selector, boolean pvp, int index, String accessoryAxis)
	{
		final Skill rank = entry.skill();
		final boolean party = selector == AcademyScenario066.Target.ALLY || selector == AcademyScenario066.Target.DEAD_ALLY
			|| rank.getTargetType() == TargetType.PARTY;
		final int peerLevel = level == 76 ? 77 : level - 1;
		final var actor = new Actor(level, "ordinary", gear);
		final var allies = party ? List.of(actor, new Actor(peerLevel, "budget")) : List.of(actor);
		final int[] classes = party ? new int[] { clazz.getId(), PlayerClass.CARDINAL.getId() } : new int[] { clazz.getId() };
		final int antagonist = (selector == AcademyScenario066.Target.ENEMY_SUMMON ? PlayerClass.ARCANA_LORD : PlayerClass.PHOENIX_KNIGHT).getId();
		final var foes = pvp ? List.of(new Actor(peerLevel, "budget")) : List.<Actor>of();
		final var monsters = pvp ? List.<Npc>of() : List.of(near(peerLevel));
		final int[] right = pvp ? new int[] { antagonist } : new int[0];
		final boolean timed = AcademyScenario066.endObservationSeconds(rank) > 0 || rank.isActive() && item.getEquipReuseDelay() > 0;
		final Revival revival = !accessoryAxis.isEmpty() && selector == AcademyScenario066.Target.DEAD_ALLY
			&& AcademyMechanics.directResurrection(rank) ? new Revival(List.of(1), -1, null) : null;
		final int usualSeconds = timed ? directItemSeconds(item, rank) : 12;
		final int seconds = revival == null ? usualSeconds : Math.max(usualSeconds, AcademyRevival068.seconds(rank) + (statuses.isEmpty() ? 0 : 5));
		final long seed = 68100L + index;
		final var scene = new Recipe(arena, classes, right, level, monsters.size(), seed, actor.loadout(), seconds, false, seed,
			new AcademyScenarioSpec(allies, foes, monsters, "ordinary", statuses, null, null, null, null, null, null, null, revival));
		final String mode = rank.isPassive() ? "PASSIVE" : "ACTIVE";
		final String axis = !accessoryAxis.isEmpty() ? accessoryAxis + mode : (timed ? "END_" : "") + "DIRECT_ITEM_" + mode;
		final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, rank.getId(), rank.getLevel(),
			rank.getId(), rank.getLevel(), 22, weapon.getItemType()) + (pvp ? "@p" : "@o") + allies.size() + "1";
		final var job = new Job(index, 0, 0, false, scene, Phase.FIT, objective);
		if (unavailableStockItem(job) == 0)
		{
			out.append("DIRECT_ITEM_RANK_SCENE\t").append(index).append('\t').append(item.getId()).append('\t').append(entry.minimumEnchant())
				.append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\t').append(mode)
				.append('\t').append(pvp ? "PVP" : "PVE").append('\t').append(clazz.getId()).append('\t').append(level).append('\n');
		}
		add(out, axis, job);
		return index + 1;
	}

	private static int directItemSeconds(ItemTemplate item, Skill rank)
	{
		final int equipSeconds = rank.isActive() ? Math.ceilDiv(item.getEquipReuseDelay(), 1000) : 0;
		return Math.max(AcademyScenario066.endObservationSeconds(rank), Math.ceilDiv(rank.getHitTime(), 1000) + 4) + equipSeconds;
	}

	private static int equipmentClass(ItemTemplate item)
	{
		if (item instanceof Weapon weapon)
		{
			return switch (weapon.getItemType())
			{
				case RAPIER, CROSSBOW, ANCIENTSWORD -> 123;
				default -> item.isMagicWeapon() ? 10 : 0;
			};
		}
		return item.getItemType() == ArmorType.MAGIC ? 10 : 0;
	}

	private int addRankScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index, boolean end)
	{
		final var capabilities = new IdentityHashMap<Skill, Boolean>();
		final var weaponChoices = new IdentityHashMap<Skill, List<WeaponType>>();
		final var ranks = new HashSet<String>();
		final String prefix = end ? "END_" : "";
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (Skill skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (end && skill.getId() == 537 || !capabilities.computeIfAbsent(skill, s -> nativeRank(s, end))
						|| !ranks.add(profession.id() + "/" + skill.getId() + "/" + skill.getLevel())) { continue; }
					index = addRank(out, prefix + "ORDINARY_ACTION", index, profession.id(), level, skill, "",
						weaponChoices.computeIfAbsent(skill, curriculum::requiredWeaponFamilies));
				}
			}
		}
		for (var rank : curriculum.conditionalObjectives())
		{
			final var skill = rank.skill();
			if (capabilities.computeIfAbsent(skill, s -> nativeRank(s, end)))
			{
				index = addRank(out, prefix + "CONDITIONAL_ACTION", index, rank.clazz(), rank.firstLevel(), skill, "",
					weaponChoices.computeIfAbsent(skill, curriculum::requiredWeaponFamilies));
			}
		}
		for (var rank : curriculum.linkedObjectives())
		{
			final var skill = rank.command();
			if (skill == null ? !end : capabilities.computeIfAbsent(skill, s -> nativeRank(s, end)))
			{ index = addRank(out, prefix + "LINKED_ACTION", index, rank.clazz(), rank.firstLevel(), skill, "!" + rank.source(), List.of()); }
		}
		for (var item : AcademyConsumables066.definitions())
		{
			if (item.elixir() || !restoredStockItemAxis(item).isEmpty() || ItemData.getInstance().isAcademyEtcOverride(item.item())) { continue; }
			final Skill skill = item.skill();
			if (capabilities.computeIfAbsent(skill, s -> nativeRank(s, end)))
			{ index = addRank(out, prefix + "ITEM_ACTION_CANDIDATE", index, 0, 85, skill, "+" + item.item(), List.of()); }
		}
		return index;
	}

	private int addReceivedProcScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var capabilities = new IdentityHashMap<Skill, Boolean>();
		for (var profession : curriculum.professions())
		{
			final var seen = new HashSet<Skill>();
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (Skill skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (capabilities.computeIfAbsent(skill, AcademyCoverage068::receivedProcRank) && seen.add(skill))
					{ index = addReceivedProc(out, curriculum, index, profession.id(), level, skill); }
				}
			}
		}
		for (var rank : curriculum.conditionalObjectives())
		{
			if (capabilities.computeIfAbsent(rank.skill(), AcademyCoverage068::receivedProcRank))
			{ index = addReceivedProc(out, curriculum, index, rank.clazz(), rank.firstLevel(), rank.skill()); }
		}
		for (var rank : curriculum.forgottenScrollObjectives(true))
		{
			if (capabilities.computeIfAbsent(rank.skill(), AcademyCoverage068::receivedProcRank))
			{ index = addReceivedProc(out, curriculum, index, rank.clazz(), rank.firstLevel(), rank.skill()); }
		}
		return index;
	}

	private int addWeaponProcScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<ItemTemplate> equipment,
		List<AcademyEquipment066.ShotSource> shots, int index)
	{
		final var weapons = equipment.stream().filter(Weapon.class::isInstance).map(Weapon.class::cast)
			.filter(weapon -> weapon.isAttackWeapon() && !weapon.isForceEquip() && !weapon.useWeaponSkillsOnly()
				&& !weapon.isConditionAttached()).toList();
		final var bases = new HashMap<String, List<Weapon>>();
		for (var weapon : weapons)
		{
			if (!weapon.hasTriggeredSkills() && !weapon.hasSkills())
			{ bases.computeIfAbsent(weapon.getName(), _ -> new ArrayList<>()).add(weapon); }
		}
		final var controls = new HashSet<String>();
		for (var weapon : weapons)
		{
			if (!weapon.hasTriggeredSkills() || weapon.isRange() && ammunition(weapon).isEmpty()) { continue; }
			final var baseName = weapon.getName().split(" - ", 2)[0];
			final var base = bases.getOrDefault(baseName, List.of()).stream().filter(candidate -> candidate.getId() != weapon.getId()
				&& candidate.getItemType() == weapon.getItemType() && candidate.getCrystalType() == weapon.getCrystalType()
				&& candidate.getBodyPart() == weapon.getBodyPart())
				.findFirst().orElse(null);
			final boolean kamael = switch (weapon.getItemType())
			{
				case RAPIER, CROSSBOW, ANCIENTSWORD -> true;
				default -> false;
			};
			final int fighter = kamael ? PlayerClass.MALE_SOUL_HOUND.getId() : PlayerClass.DUELIST.getId();
			final int mage = kamael ? PlayerClass.MALE_SOUL_HOUND.getId() : PlayerClass.ARCHMAGE.getId();
			if (exactTrigger(weapon.getOnCriticalSkillReference()) != null)
			{
				index = addWeaponProcPair(out, "CRITICAL", weapon, base, fighter, null, index, controls, shots);
			}
			final var child = exactTrigger(weapon.getOnMagicSkillReference());
			if (child == null) { continue; }
			final boolean offensive = child.hasNegativeEffect();
			final var trigger = curriculum.ordinaryBook(mage, 85).stream()
				.filter(skill -> skill.isActive() && (skill.isMagic() || child.isMagic()) && !skill.isStatic() && !skill.isToggle()
					&& lawfulFarmOpening(skill, weapon) && AcademyMechanics.safeForPrivateDispatch(skill)
					&& skill.hasNegativeEffect() == offensive
					&& (offensive ? skill.getTargetType() == TargetType.ONE && skill.isDamage() && skill.isMagic()
						&& skill.useSpiritShot() && skill.getCastRange() >= 22
						: (skill.getTargetType() == TargetType.SELF || skill.getTargetType() == TargetType.ONE && skill.getCastRange() >= 40)
							&& skill.isContinuous() && skill.getAbnormalTime() > 0))
				.min(Comparator.<Skill, Boolean>comparing(skill -> skill.getTargetType() != TargetType.SELF)
					.thenComparingInt(Skill::getMagicLevel).thenComparingInt(Skill::getId)).orElse(null);
			if (trigger != null)
			{ index = addWeaponProcPair(out, "MAGIC", weapon, base, mage, trigger, index, controls, shots); }
			else { out.append("WEAPON_PROC_BLOCKED\t").append(weapon.getId()).append("\tMAGIC\tNO_COMPATIBLE_STOCK_OPENING\n"); }
		}
		return index;
	}

	private static Skill exactTrigger(org.l2jmobius.gameserver.model.skill.holders.SkillHolder holder)
	{
		return holder == null ? null : SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
	}

	private int addWeaponProcPair(StringBuilder out, String event, Weapon weapon, Weapon base, int clazz, Skill trigger, int index,
		Set<String> controls, List<AcademyEquipment066.ShotSource> shots)
	{
		final int id = trigger == null ? 0 : trigger.getId();
		final int rank = trigger == null ? 0 : trigger.getLevel();
		final int distance = trigger == null && weapon.isRange() ? 300 : 22;
		final String objective = AcademyObjectivePlan.id("n-1", clazz, 85, 85, id, rank, id, rank, distance, weapon.getItemType());
		final boolean ally = trigger != null && AcademyScenario066.target(trigger) == AcademyScenario066.Target.ALLY;
		final Shot pvpShot = trigger == null ? Shot.SS : trigger.hasNegativeEffect() ? Shot.SPS : Shot.NONE;
		for (char domain : new char[] { 'o', 'p' })
		{
			final Shot shot = domain == 'p' ? pvpShot : Shot.NONE;
			index = addWeaponProcScene(out, "WEAPON_PROC_" + event, weapon, clazz, index, domain, objective, ally, shot, shots);
			if (base != null && controls.add(event + ":" + base.getId() + ":" + objective + ":" + domain))
			{ index = addWeaponProcScene(out, "WEAPON_PROC_" + event + "_CONTROL", base, clazz, index, domain, objective, ally, shot, shots); }
		}
		return index;
	}

	private int addWeaponProcScene(StringBuilder out, String axis, Weapon weapon, int clazz, int index, char domain, String objective, boolean ally,
		Shot shot, List<AcademyEquipment066.ShotSource> shots)
	{
		final boolean pvp = domain == 'p';
		final int shotId = shot == Shot.NONE ? 0 : shots.stream().filter(source -> source.mode() == shot && source.fits(weapon))
			.mapToInt(source -> source.item().getId()).findFirst().orElse(0);
		if (shot != Shot.NONE && shotId == 0)
		{
			out.append("WEAPON_PROC_BLOCKED\t").append(weapon.getId()).append('\t').append(axis).append("\tNO_NATIVE_SHOT_PROVIDER\n");
			return index;
		}
		final int supply = shot == Shot.NONE ? 0 : Math.max(16, 2 * (shot == Shot.SS ? weapon.getSoulShotCount() : weapon.getSpiritShotCount()));
		final var gear = new Gear(List.of(new Piece(weapon.getId(), 0)), ammunition(weapon), shot, supply, List.of(), shotId);
		final int tank = PlayerClass.PHOENIX_KNIGHT.getId();
		final var owner = new Actor(85, "ordinary", gear);
		final var allies = ally ? List.of(owner, new Actor(82, "budget")) : List.of(owner);
		final var scene = recipe(ally ? new int[] { clazz, tank } : new int[] { clazz }, allies, pvp ? new int[] { tank } : new int[0],
			pvp ? List.of(new Actor(83, "budget")) : List.of(), pvp ? List.of() : List.of(near(81)), 68100L + index);
		add(out, axis, new Job(index, 0, 0, false, scene, Phase.FIT, objective + "@" + domain + allies.size() + "1"));
		return index + 1;
	}

	private int addWeaponResourceScenes(StringBuilder out, List<ItemTemplate> equipment, List<AcademyEquipment066.ShotSource> sources, int index)
	{
		out.append("WEAPON_RESOURCE_FIELDS\titem\tresource\tordinary\talternate\tchance_percent\n");
		final var controls = new HashSet<String>();
		for (var item : equipment)
		{
			if (!(item instanceof Weapon weapon) || weapon.soulShotCost().chance() == 0 && weapon.attackMpCost().chance() == 0) { continue; }
			final var arrows = ammunition(weapon);
			final var race = resourceProfession(weapon).getRace();
			if (!weapon.isAttackWeapon() || weapon.isForceEquip() || weapon.useWeaponSkillsOnly() || !weapon.allowsRaceWithoutOtherConditions(race)
				|| weapon.isRange() && arrows.isEmpty())
			{
				out.append("WEAPON_RESOURCE_BLOCKED\t").append(weapon.getId()).append("\tNATIVE_EQUIPMENT_OR_AMMUNITION_REQUIRED\n");
				continue;
			}
			final int shot = resourceSoulShot(weapon, sources);
			final var ss = weapon.soulShotCost();
			if (ss.chance() > 0)
			{
				appendWeaponResource(out, weapon, "SS", ss);
				if (shot > 0)
				{
					final int full = 2 * Math.max(ss.ordinary(), ss.alternate());
					index = addWeaponResource(out, "WEAPON_SS_FULL", weapon, arrows, shot, full, false, index);
					index = addWeaponResource(out, "WEAPON_SS_FULL", weapon, arrows, shot, full, true, index);
					final int floor = Math.min(ss.ordinary(), ss.alternate());
					if (ss.affordability(floor) > 0 && ss.affordability(floor) < 1)
					{ index = addWeaponResource(out, "WEAPON_SS_RESIDUAL", weapon, arrows, shot, floor, false, index); }
				}
				else { out.append("WEAPON_RESOURCE_BLOCKED\t").append(weapon.getId()).append("\tNO_NATIVE_SHOT_PROVIDER\n"); }
			}
			final var mp = weapon.attackMpCost();
			if (weapon.isRange() && mp.chance() > 0)
			{
				appendWeaponResource(out, weapon, "ATTACK_MP", mp);
				index = addWeaponResource(out, "WEAPON_ATTACK_MP", weapon, arrows, 0, 0, false, index);
				if (shot > 0)
				{ index = addWeaponResource(out, "WEAPON_ATTACK_MP", weapon, arrows, shot, 2 * Math.max(ss.ordinary(), ss.alternate()), true, index); }
			}
			final String baseName = weapon.getName().split(" - ", 2)[0];
			final var base = equipment.stream().filter(Weapon.class::isInstance).map(Weapon.class::cast)
				.filter(candidate -> candidate.getName().equals(baseName) && candidate.getId() != weapon.getId()
					&& candidate.getItemType() == weapon.getItemType() && candidate.getCrystalType() == weapon.getCrystalType()
					&& candidate.getBodyPart() == weapon.getBodyPart() && candidate.soulShotCost().chance() == 0
					&& candidate.attackMpCost().chance() == 0 && candidate.allowsRaceWithoutOtherConditions(race) && !candidate.isForceEquip()
					&& candidate.isAttackWeapon() && !candidate.useWeaponSkillsOnly()).findFirst().orElse(null);
			if (base != null && mp.chance() > 0 && weapon.isRange() && controls.add("MP:" + base.getId()))
			{ index = addWeaponResource(out, "WEAPON_ATTACK_MP_CONTROL", base, arrows, 0, 0, false, index); }
			if (base != null && ss.chance() > 0 && controls.add("SS:" + base.getId()))
			{
				final int baseShot = resourceSoulShot(base, sources);
				if (baseShot > 0)
				{ index = addWeaponResource(out, "WEAPON_SS_CONTROL", base, arrows, baseShot, 2 * base.getSoulShotCount(), false, index); }
			}
		}
		return index;
	}

	private static void appendWeaponResource(StringBuilder out, Weapon weapon, String resource, Weapon.ResourceCost cost)
	{
		out.append("WEAPON_RESOURCE\t").append(weapon.getId()).append('\t').append(resource).append('\t')
			.append(cost.ordinary()).append('\t').append(cost.alternate()).append('\t').append(cost.chance()).append('\n');
	}

	private static int resourceSoulShot(Weapon weapon, List<AcademyEquipment066.ShotSource> sources)
	{
		return sources.stream().filter(source -> source.mode() == Shot.SS && source.fits(weapon))
			.mapToInt(source -> source.item().getId()).findFirst().orElse(0);
	}

	private static PlayerClass resourceProfession(Weapon weapon)
	{
		return switch (weapon.getItemType())
		{
			case BOW -> PlayerClass.SAGITTARIUS;
			case CROSSBOW -> PlayerClass.TRICKSTER;
			case RAPIER, ANCIENTSWORD -> PlayerClass.MALE_SOUL_HOUND;
			default -> PlayerClass.DUELIST;
		};
	}

	private int addWeaponResource(StringBuilder out, String axis, Weapon weapon, List<Supply> ammo, int shot, int count, boolean pvp, int index)
	{
		final var clazz = resourceProfession(weapon);
		final var gear = new Gear(List.of(new Piece(weapon.getId(), 0)), ammo, shot > 0 ? Shot.SS : Shot.NONE, count, List.of(), shot);
		final var scene = recipe(new int[] { clazz.getId() }, List.of(new Actor(85, "ordinary", gear)),
			pvp ? new int[] { PlayerClass.PHOENIX_KNIGHT.getId() } : new int[0], pvp ? List.of(new Actor(83, "budget")) : List.of(),
			pvp ? List.of() : List.of(near(81)), 68100L + index);
		final String id = AcademyObjectivePlan.id("n-1", clazz.getId(), 85, 85, 0, 0, 0, 0,
			weapon.isRange() ? 300 : 22, weapon.getItemType()) + (pvp ? "@p11" : "@o11");
		add(out, axis, new Job(index, 0, 0, false, scene, Phase.FIT, id));
		return index + 1;
	}

	private int addOptionTriggerScenes(StringBuilder out, AcademySkillCurriculum curriculum, List<ItemTemplate> equipment,
		java.util.Collection<EquipmentTrigger> fixtures, List<AcademyEquipment066.ShotSource> shots, int index)
	{
		out.append("OPTION_TRIGGER_FIELDS\tseed\tsource\titem\tenchant\tstone\toption\tevent\tchild\trank\tchance\n");
		final var reachable = fixtures.stream().map(fixture -> fixture.trigger().getOptionId()).collect(java.util.stream.Collectors.toSet());
		final var augmentation = AugmentationData.getInstance();
		final var enchant = EnchantItemOptionsData.getInstance();
		final var legacyWeaponOptions = legacyWeaponOptions();
		for (var option : OptionData.getInstance().activationOptions())
		{
			final int id = option.getId();
			if (reachable.contains(id)) { continue; }
			final boolean legacyWeapon = legacyWeaponOptions.contains(id);
			final boolean legacyAccessory = augmentation.hasLegacyAccessorySkillOption(id);
			final String reason;
			if (augmentation.hasRetailOption(id) || enchant.hasOption(id)
				|| legacyWeapon && !PlayerConfig.RETAIL_LIKE_AUGMENTATION
				|| legacyAccessory && !PlayerConfig.RETAIL_LIKE_AUGMENTATION_ACCESSORY)
			{ reason = "UNRESOLVED_REFERENCED_PROVIDER"; }
			else if (legacyWeapon) { reason = "DISABLED_LEGACY_WEAPON_REFINEMENT"; }
			else if (legacyAccessory) { reason = "DISABLED_LEGACY_ACCESSORY_REFINEMENT"; }
			else { reason = "NO_STOCK_REFINEMENT_OR_ENCHANT_SOURCE"; }
			out.append("OPTION_TRIGGER_NO_ACTIVE_PROVIDER\t").append(id).append('\t').append(reason).append('\n');
		}
		final var fallback = optionFallbackWeapon(equipment);
		final var controls = new HashSet<String>();
		for (var fixture : fixtures)
		{
			final var holder = fixture.trigger();
			final var child = holder.getSkill();
			final var item = ItemData.getInstance().getTemplate(fixture.pieces().getLast().id());
			final var weapon = item instanceof Weapon held ? held : fallback;
			final var type = holder.getSkillType();
			final boolean magic = type == OptionSkillType.MAGIC;
			final var clazz = optionProfession(weapon, magic);
			int level = Math.max(PhantomProgressionService.minimumProfessionLevel(clazz.level()), fixture.minimumLevel());
			while (level <= 85 && PhantomCombatStockLoadout.expertiseAt(clazz, level) < Math.max(
				item.getCrystalType().getLevel(), weapon.getCrystalType().getLevel())) { level++; }
			if (level > 85 || !item.allowsRaceWithoutOtherConditions(clazz.getRace()) || !weapon.isAttackWeapon()
				|| weapon.isForceEquip() || weapon.useWeaponSkillsOnly() || weapon.isRange() && ammunition(weapon).isEmpty())
			{ blockedOption(out, fixture, "NATIVE_EQUIPMENT_OR_AMMUNITION_REQUIRED"); continue; }
			if (child.isGMSkill() || child.isSuicideAttack() || child.getTargetType() == TargetType.NONE
				|| !AcademyMechanics.safeForPrivateDispatch(child) && AcademyScenario066.optionEndSeconds(child) == 0)
			{ blockedOption(out, fixture, "UNADMITTED_NATIVE_CHILD"); continue; }
			final var pieces = new ArrayList<>(fixture.pieces());
			if (weapon == fallback && !(item instanceof Weapon)) { pieces.addFirst(new Piece(weapon.getId(), 0)); }
			if (type == OptionSkillType.ATTACK || type == OptionSkillType.CRITICAL)
			{
				index = addOptionTriggerPair(out, fixture, pieces, weapon, clazz, level, null, shots, index, controls);
				if (type == OptionSkillType.CRITICAL) { continue; }
			}
			final var opening = curriculum.ordinaryBook(clazz.getId(), level).stream()
				.filter(skill -> skill.isActive() && !skill.isStatic() && !skill.isToggle() && skill.getTargetType() == TargetType.ONE
					&& skill.isDamage() && skill.getCastRange() >= 22 && lawfulFarmOpening(skill, weapon)
					&& AcademyMechanics.safeForPrivateDispatch(skill) && (magic ? skill.isMagic() && skill.useSpiritShot()
						: skill.isPhysical() && skill.useSoulShot())
					&& !org.l2jmobius.gameserver.phantoms.combat.PhantomPvpSkillSafety.requiresRear(skill))
				.min(Comparator.comparingInt(Skill::getMagicLevel).thenComparingInt(Skill::getId)).orElse(null);
			if (opening != null)
			{ index = addOptionTriggerPair(out, fixture, pieces, weapon, clazz, level, opening, shots, index, controls); }
			else if (magic) { blockedOption(out, fixture, "NO_COMPATIBLE_STOCK_MAGIC_OPENING"); }
		}
		return index;
	}

	private static Set<Integer> legacyWeaponOptions()
	{
		// The native loader omits this table when retail refinement is enabled.
		final var file = ServerConfig.DATAPACK_ROOT.toPath().resolve("data/stats/augmentation/augmentation_skillmap.xml");
		try
		{
			final var ids = new HashSet<Integer>();
			for (var option : AcademySkillCurriculum.children(AcademySkillCurriculum.xml(file)))
			{
				if (option.getTagName().equals("augmentation")) { ids.add(Integer.parseInt(option.getAttribute("id"))); }
			}
			return ids;
		}
		catch (Exception invalid)
		{
			throw new IllegalStateException("ACADEMY_LEGACY_AUGMENTATION_SOURCE", invalid);
		}
	}

	private static Weapon optionFallbackWeapon(List<ItemTemplate> equipment)
	{
		return equipment.stream().filter(item -> item instanceof Weapon weapon && weapon.getItemType() == WeaponType.SWORD
			&& weapon.isAttackWeapon() && !weapon.useWeaponSkillsOnly() && !weapon.isForceEquip() && !weapon.isConditionAttached()
			&& !weapon.hasSkills() && !weapon.hasTriggeredSkills() && weapon.getReferencePrice() > 0)
			.map(Weapon.class::cast).findFirst().orElseThrow();
	}

	private int addOptionGrantScenes(StringBuilder out, List<ItemTemplate> equipment, java.util.Collection<EquipmentGrant> fixtures,
		List<AcademyEquipment066.ShotSource> shots, int index)
	{
		out.append("EQUIPMENT_GRANT_FIELDS\tseed\tsource\titem\tenchant\tstone\toption\tskill\trank\tmode\tselector\tdomain\n");
		final var fallback = optionFallbackWeapon(equipment);
		for (var fixture : fixtures)
		{
			final var rank = fixture.rank();
			final var target = AcademyScenario066.target(rank);
			final var source = fixture.pieces().getLast();
			final var item = ItemData.getInstance().getTemplate(source.id());
			final var weapon = item instanceof Weapon held ? held : fallback;
			final var clazz = optionProfession(weapon, rank.isMagic());
			final int level = Math.max(PhantomProgressionService.minimumProfessionLevel(clazz.level()), fixture.minimumLevel());
			final boolean combat = AcademyMechanics.bindings(rank).stream().allMatch(AcademyMechanics.Binding::researchable);
			final boolean town = AcademyMechanics.bindings(rank).stream()
				.anyMatch(binding -> binding.handler().equals("Escape") || binding.handler().equals("Teleport"));
			if (town && PhantomLearnedEscape.equipmentEscape(rank)) { continue; }
			if (AcademyChestUnlock068.supports(rank)) { continue; }
			if (rank.getTargetType() == TargetType.UNLOCKABLE)
			{ blockedGrant(out, fixture, "NATIVE_UNLOCKABLE_CONTEXT"); continue; }
			if (town || !combat || rank.isGMSkill() || !rank.isPassive() && (!AcademyScenario066.safeCast(rank, true)
				|| rank.getTargetType() == TargetType.NONE || rank.isSuicideAttack()))
			{ blockedGrant(out, fixture, town ? "NATIVE_WORLD_CONTEXT_REQUIRED" : "UNADMITTED_NATIVE_RANK"); continue; }
			if (target == AcademyScenario066.Target.OWN_SUMMON || target == AcademyScenario066.Target.ENEMY_SUMMON)
			{ blockedGrant(out, fixture, "EXACT_LINKED_RECIPIENT_REQUIRED"); continue; }
			int exactLevel = level;
			while (exactLevel <= 85 && PhantomCombatStockLoadout.expertiseAt(clazz, exactLevel)
				< Math.max(item.getCrystalType().getLevel(), weapon.getCrystalType().getLevel())) { exactLevel++; }
			final var ammo = ammunition(weapon);
			if (exactLevel > 85 || !item.allowsRaceWithoutOtherConditions(clazz.getRace()) || !weapon.isAttackWeapon()
				|| weapon.isForceEquip() || weapon.useWeaponSkillsOnly() || weapon.isRange() && ammo.isEmpty())
			{ blockedGrant(out, fixture, "NATIVE_EQUIPMENT_OR_AMMUNITION_REQUIRED"); continue; }
			final var pieces = new ArrayList<>(fixture.pieces());
			if (!(item instanceof Weapon) && pieces.stream().noneMatch(piece -> ItemData.getInstance().getTemplate(piece.id()) instanceof Weapon))
			{ pieces.addFirst(new Piece(weapon.getId(), 0)); }
			final boolean teammate = target == AcademyScenario066.Target.ALLY || target == AcademyScenario066.Target.DEAD_ALLY
				|| rank.getTargetType() == TargetType.PARTY;
			final int peerLevel = exactLevel == 76 ? 77 : exactLevel - 1;
			final int[] classes = teammate ? new int[] { clazz.getId(), PlayerClass.CARDINAL.getId() } : new int[] { clazz.getId() };
			final int end = AcademyScenario066.endObservationSeconds(rank, AcademyScenario066.hasOrdinarySkillMastery(clazz, exactLevel));
			final String mode = rank.isPassive() ? "PASSIVE" : "ACTIVE";
			final String axis = (end == 0 ? "" : "END_") + "EQUIPMENT_GRANT_" + fixture.provider() + "_" + mode;
			final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), exactLevel, exactLevel, rank.getId(), rank.getLevel(),
				rank.getId(), rank.getLevel(), 22, weapon.getItemType());
			final Shot shot = rank.isMagic() ? Shot.SPS : Shot.SS;
			final int shotId = shots.stream().filter(candidate -> candidate.mode() == shot && candidate.fits(weapon))
				.mapToInt(candidate -> candidate.item().getId()).findFirst().orElse(0);
			for (boolean pvp : List.of(false, true))
			{
				if (!pvp && rank.isPvPOnly()) { continue; }
				final boolean charge = pvp && shotId > 0 && !rank.isPassive();
				final var gear = new Gear(pieces, ammo, charge ? shot : Shot.NONE, charge ? 24 : 0, List.of(), charge ? shotId : 0);
				final var actor = new Actor(exactLevel, "ordinary", gear);
				final var allies = teammate ? List.of(actor, new Actor(peerLevel, "budget")) : List.of(actor);
				final var scene = recipe(classes, allies, pvp ? new int[] { PlayerClass.PHOENIX_KNIGHT.getId() } : new int[0],
					pvp ? List.of(new Actor(peerLevel, "budget")) : List.of(), pvp ? List.of() : List.of(near(peerLevel)), 68100L + index);
				out.append("EQUIPMENT_GRANT_SCENE\t").append(index).append('\t').append(fixture.provider()).append('\t').append(source.id())
					.append('\t').append(source.enchant()).append('\t').append(source.augment() == null ? 0 : source.augment().stone())
					.append('\t').append(fixture.option()).append('\t').append(rank.getId()).append('\t').append(rank.getLevel())
					.append('\t').append(mode).append('\t').append(target.name()).append('\t').append(pvp ? "PVP" : "PVE").append('\n');
				add(out, axis, new Job(index++, 0, 0, false, end == 0 ? scene : Job.schedule(scene, scene.seed(), end, false, false),
					Phase.FIT, objective + (pvp ? "@p" : "@o") + allies.size() + "1"));
			}
		}
		return index;
	}

	private int addEquippedEscapes(StringBuilder out, List<ItemTemplate> equipment, java.util.Collection<EquipmentGrant> fixtures,
		Set<NpcTemplate> ordinarySample, int index)
	{
		out.append("EQUIPPED_ESCAPE_FIELDS\tseed\tsource\titem\tenchant\tstone\toption\tskill\trank\tdomain\tparty\n");
		final var fallback = optionFallbackWeapon(equipment);
		// These fixtures begin with the grant and weapon. A peer with ordinary attack power lets the native cast window open.
		final var pressure = ordinarySample.stream().filter(npc -> AcademyActors.combatNpcAvailable(npc.getId()))
			.filter(AcademyEquippedEscape068::pressureSource)
			.filter(npc -> npc.getBasePAtk() <= 2000 && npc.getBaseMAtk() <= 2000).toList();
		if (pressure.isEmpty()) { throw new IllegalStateException("ACADEMY_EQUIPPED_ESCAPE_NO_PRESSURE_SOURCE"); }
		final var peers = List.of(PlayerClass.PHOENIX_KNIGHT, PlayerClass.CARDINAL, PlayerClass.SPECTRAL_DANCER,
			PlayerClass.SAGITTARIUS, PlayerClass.EVA_SAINT, PlayerClass.WIND_RIDER, PlayerClass.ARCANA_LORD, PlayerClass.DUELIST);
		final int[] partyOffset = new int[3];
		for (var fixture : fixtures)
		{
			final var rank = fixture.rank();
			if (!PhantomLearnedEscape.equipmentEscape(rank)) { continue; }
			final var source = fixture.pieces().getLast();
			final var item = ItemData.getInstance().getTemplate(source.id());
			final var weapon = item instanceof Weapon held ? held : fallback;
			final var clazz = optionProfession(weapon, rank.isMagic());
			int level = Math.max(PhantomProgressionService.minimumProfessionLevel(clazz.level()), fixture.minimumLevel());
			while (level <= 85 && PhantomCombatStockLoadout.expertiseAt(clazz, level)
				< Math.max(item.getCrystalType().getLevel(), weapon.getCrystalType().getLevel())) { level++; }
			final var ammo = ammunition(weapon);
			if (level > 85 || !item.allowsRaceWithoutOtherConditions(clazz.getRace()) || !weapon.isAttackWeapon()
				|| weapon.isForceEquip() || weapon.useWeaponSkillsOnly() || weapon.isRange() && ammo.isEmpty())
			{
				blockedGrant(out, fixture, "NATIVE_ESCAPE_EQUIPMENT_REQUIRED");
				continue;
			}
			final var pieces = new ArrayList<>(fixture.pieces());
			if (!(item instanceof Weapon) && pieces.stream().noneMatch(piece -> ItemData.getInstance().getTemplate(piece.id()) instanceof Weapon))
			{ pieces.addFirst(new Piece(weapon.getId(), 0)); }
			final var gear = new Gear(pieces, ammo, Shot.NONE, 0, List.of(), 0);
			final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, rank.getId(), rank.getLevel(),
				rank.getId(), rank.getLevel(), 22, weapon.getItemType());
			final int party = rank.getTargetType() == TargetType.PARTY ? 2 + partyOffset[rank.getLevel()]++ % 8 : 1;
			for (boolean pvp : List.of(false, true))
			{
				final var allies = new ArrayList<Actor>();
				final int[] classes = new int[party];
				classes[0] = clazz.getId();
				allies.add(new Actor(level, "ordinary", gear));
				for (int i = 1; i < party; i++)
				{
					classes[i] = peers.get(i - 1).getId();
					allies.add(new Actor(76 + (level - 75 + i) % 10, "budget"));
				}
				final int enemyLevel = level == 76 ? 77 : level - 1;
				final var opponent = pvp ? null : pressure.stream().min(Comparator
					.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - enemyLevel)).thenComparingInt(NpcTemplate::getId)).orElseThrow();
				final long seed = 68100L + index;
				final var scene = recipe(classes, allies, pvp ? new int[] { PlayerClass.PHOENIX_KNIGHT.getId() } : new int[0],
					pvp ? List.of(new Actor(enemyLevel, "budget")) : List.of(),
					pvp ? List.of() : List.of(new Npc(opponent.getId(), opponent.getLevel())), seed);
				final int castBudget = (rank.getHitTime() + rank.getCoolTime()) * (rank.isStatic() ? 1 : 3);
				final int seconds = Math.max(12, (castBudget + 999) / 1000 + 8);
				out.append("EQUIPPED_ESCAPE_SCENE\t").append(index).append('\t').append(fixture.provider()).append('\t').append(source.id())
					.append('\t').append(source.enchant()).append('\t').append(source.augment() == null ? 0 : source.augment().stone())
					.append('\t').append(fixture.option()).append('\t').append(rank.getId()).append('\t').append(rank.getLevel())
					.append('\t').append(pvp ? "PVP" : "PVE").append('\t').append(party).append('\n');
				add(out, "EQUIPPED_ESCAPE", new Job(index++, 0, 0, false, Job.schedule(scene, seed, seconds, false, false),
					Phase.FIT, objective + (pvp ? "@p" : "@o") + party + "1"));
			}
		}
		return index;
	}

	private int addUnlocks(StringBuilder out, AcademySkillCurriculum curriculum, java.util.Collection<EquipmentGrant> fixtures, int index, boolean door)
	{
		out.append(door ? "DOOR_UNLOCK_FIELDS\tseed\tsource\titem\toption\tskill\trank\tactor_level\tdoor\tparty\tkeys\n"
			: "CHEST_UNLOCK_FIELDS\tseed\tsource\titem\toption\tskill\trank\tactor_level\tchest\tchest_level\tkeys\tlevel_allowed\n");
		final var chests = door ? List.<NpcTemplate>of() : AcademyChestUnlock068.fieldChests();
		if (!door && chests.isEmpty()) { throw new IllegalStateException("ACADEMY_CHEST_SPAWN_POOL"); }
		final var learned = new TreeMap<Integer, ActorSkill>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (Skill skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (skill.getId() == 27 && AcademyChestUnlock068.supports(skill))
					{ learned.putIfAbsent(skill.getLevel(), new ActorSkill(profession.id(), level, skill)); }
				}
			}
		}
		for (var source : learned.values())
		{
			index = door ? addDoorUnlock(out, index, source, null, 1) : addChestUnlock(out, chests, index, source, null, true, true);
		}
		if (door && learned.containsKey(8))
		{
			for (int party = 2; party <= 9; party++) { index = addDoorUnlock(out, index, learned.get(8), null, party); }
		}
		else if (!door && !learned.isEmpty())
		{
			index = addChestUnlock(out, chests, index, learned.firstEntry().getValue(), null, true, false);
			index = addChestUnlock(out, chests, index, learned.firstEntry().getValue(), null, false, true);
		}
		for (var fixture : fixtures)
		{
			final var rank = fixture.rank();
			if (!(door ? AcademyDoorUnlock068.supports(rank) : AcademyChestUnlock068.supports(rank))) { continue; }
			final var item = ItemData.getInstance().getTemplate(fixture.pieces().getLast().id());
			if (!(item instanceof Weapon weapon))
			{
				blockedGrant(out, fixture, door ? "NATIVE_DOOR_WEAPON_SOURCE" : "NATIVE_CHEST_WEAPON_SOURCE");
				continue;
			}
			final var clazz = optionProfession(weapon, rank.isMagic());
			int level = Math.max(PhantomProgressionService.minimumProfessionLevel(clazz.level()), fixture.minimumLevel());
			while (level <= 85 && PhantomCombatStockLoadout.expertiseAt(clazz, level) < item.getCrystalType().getLevel()) { level++; }
			if (level > 85 || !item.allowsRaceWithoutOtherConditions(clazz.getRace()) || !weapon.isAttackWeapon()
				|| weapon.isForceEquip() || weapon.useWeaponSkillsOnly() || weapon.isRange() && ammunition(weapon).isEmpty())
			{
				blockedGrant(out, fixture, door ? "NATIVE_DOOR_EQUIPMENT_REQUIRED" : "NATIVE_CHEST_EQUIPMENT_REQUIRED");
				continue;
			}
			final var source = new ActorSkill(clazz.getId(), level, rank);
			index = door ? addDoorUnlock(out, index, source, fixture, 1) : addChestUnlock(out, chests, index, source, fixture, true, true);
		}
		return index;
	}

	private int addZoneOverlap(StringBuilder out, int index)
	{
		final var roles = List.of(PlayerClass.SAGITTARIUS, PlayerClass.PHOENIX_KNIGHT, PlayerClass.CARDINAL, PlayerClass.SPECTRAL_DANCER,
			PlayerClass.DOOMCRYER, PlayerClass.WIND_RIDER, PlayerClass.ARCHMAGE, PlayerClass.DUELIST, PlayerClass.EVA_SAINT);
		final var source = AcademyZoneOverlap068.primary();
		for (int party = 1; party <= roles.size(); party++)
		{
			final int[] classes = roles.subList(0, party).stream().mapToInt(PlayerClass::getId).toArray();
			final var allies = new ArrayList<Actor>();
			for (int member = 0; member < party; member++)
			{ allies.add(new Actor(76 + (party + member + 4) % 10, member == 0 ? "ordinary" : "budget")); }
			final int level = allies.getFirst().level();
			final long seed = 68100L + index;
			final var scene = recipe(classes, allies, new int[0], List.of(), List.of(new Npc(AcademyZoneOverlap068.ARCHER, 83)), seed,
				AcademyZoneOverlap068.ENCOUNTER);
			final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, source.skill(), source.rank(), source.skill(),
				source.rank(), 240, WeaponType.BOW) + "@o" + party + "1";
			add(out, "ZONE_OVERLAP", new Job(index++, 0, 0, false, Job.schedule(scene, seed, AcademyZoneOverlap068.SECONDS, false, false),
				Phase.FIT, objective));
		}
		return index;
	}

	private int addTreykan(StringBuilder out, int index)
	{
		final var rank = TreykanRitual.transformation();
		final var field = NpcData.getInstance().getTemplate(AcademyTreykan068.TURTLELIAN);
		final var boss = NpcData.getInstance().getTemplate(AcademyTreykan068.TORUMBA);
		final var roles = List.of(PlayerClass.DUELIST, PlayerClass.CARDINAL, PlayerClass.PHOENIX_KNIGHT, PlayerClass.SPECTRAL_DANCER,
			PlayerClass.DOOMCRYER, PlayerClass.WIND_RIDER, PlayerClass.ARCHMAGE, PlayerClass.SAGITTARIUS, PlayerClass.EVA_SAINT);
		if (rank == null || field == null || field.getLevel() != 85 || !field.isType("Monster") || boss == null || !boss.isType("RaidBoss")
			|| bossRoster(boss).isEmpty()) { throw new IllegalStateException("ACADEMY_068_STOCK_TREYKAN"); }
		for (boolean raid : List.of(false, true))
		{
			final var roster = raid ? bossRoster(boss) : List.of(new Npc(field.getId(), field.getLevel()));
			for (int party = raid ? AcademyScenarioSpec.MIN_RAID_PARTY : 1; party <= 9; party++)
			{
				final int[] classes = roles.subList(0, party).stream().mapToInt(PlayerClass::getId).toArray();
				final var allies = new ArrayList<Actor>();
				for (int member = 0; member < party; member++)
				{ allies.add(new Actor(85 - member, member % 2 == 0 ? "ordinary" : "budget")); }
				final long seed = 68100L + index;
				final var scene = recipe(classes, allies, new int[0], List.of(), roster, seed, raid ? "raid:stock" : "ordinary");
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], 85, 85, rank.getId(), 1, rank.getId(), 1,
					22, AcademyActors.weaponFamily(PlayerClass.DUELIST)) + "@" + (raid ? 't' : 'o') + party + roster.size();
				add(out, "TREYKAN_RITUAL", new Job(index++, 0, 0, false, Job.schedule(scene, seed, AcademyTreykan068.SECONDS, false, false),
					Phase.FIT, objective));
			}
		}
		out.append("STATUS_ROUTE\t6408\t1\tSTOCK_NPC_FORM_COOLDOWN\t32739:6649:1\n");
		return index;
	}

	private int addGustavWindow(StringBuilder out, int index)
	{
		final var rank = DevastatedCastlePhase.rank();
		final var target = NpcData.getInstance().getTemplate(DevastatedCastlePhase.GUSTAV);
		if (rank == null || target == null || !target.isType("Monster") || target.getLevel() != AcademyGustavWindow068.LEVEL)
		{ throw new IllegalStateException("ACADEMY_068_STOCK_GUSTAV_WINDOW"); }
		for (int party = AcademyScenarioSpec.MIN_RAID_PARTY; party <= 9; party++)
		{
			final int[] classes = new int[party];
			final var allies = new ArrayList<Actor>();
			for (int member = 0; member < party; member++)
			{
				final int level = 80 - member % 5;
				classes[member] = roleAt(member == 1 ? PlayerClass.CARDINAL : RAID_ROLES.get(member), level);
				allies.add(new Actor(level, member % 2 == 0 ? "ordinary" : "budget"));
			}
			for (int hp : List.of(AcademyGustavWindow068.CONTROL_HP, AcademyGustavWindow068.PHASE_HP))
			{
				final long seed = 68100L + index;
				final var roster = List.of(new Npc(target.getId(), target.getLevel(), hp));
				final var scene = recipe(classes, allies, new int[0], List.of(), roster, seed);
				final int level = scene.level();
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, rank.getId(), 1, rank.getId(), 1, 22,
					AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + party + "1";
				add(out, "GUSTAV_SELF_CAST_WINDOW", new Job(index++, 0, 0, false,
					Job.schedule(scene, seed, AcademyGustavWindow068.SECONDS, false, false), Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addPailakaDragonAnger(StringBuilder out, int index)
	{
		final var rank = PailakaDragonPhase.rank();
		final var target = NpcData.getInstance().getTemplate(PailakaDragonPhase.LATANA);
		if (rank == null || target == null || !target.isType("Monster") || target.getLevel() != 75)
		{ throw new IllegalStateException("ACADEMY_068_STOCK_PAILAKA_ANGER"); }
		for (int level = 73; level <= 77; level++)
		{
			final int clazz = roleAt(PlayerClass.PHOENIX_KNIGHT, level);
			final var allies = List.of(new Actor(level, "ordinary"));
			for (int hp : List.of(AcademyPailakaDragon068.CONTROL_HP, AcademyPailakaDragon068.ANGER_HP))
			{
				final long seed = 68100L + index;
				final var scene = recipe(new int[] { clazz }, allies, new int[0], List.of(),
					List.of(new Npc(target.getId(), target.getLevel(), hp)), seed, AcademyPailakaDragon068.ENCOUNTER);
				final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, rank.getId(), 1, rank.getId(), 1, 22,
					AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz))) + "@o11";
				add(out, "PAILAKA_DRAGON_ANGER", new Job(index++, 0, 0, false,
					Job.schedule(scene, seed, AcademyPailakaDragon068.SECONDS, false, false), Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addChamberTreasure(StringBuilder out, int index, List<AcademyChamberTreasure068.Stage> stages, String axis)
	{
		for (var stage : stages)
		{
			final var rank = stage.rank();
			final var box = NpcData.getInstance().getTemplate(stage.box());
			if (rank == null || box == null || !box.isType("Monster") || box.getLevel() != stage.level())
			{ throw new IllegalStateException("ACADEMY_068_STOCK_CHAMBER_TREASURE"); }
			for (int party = AcademyScenarioSpec.MIN_RAID_PARTY; party <= 9; party++)
			{
				final int[] classes = new int[party];
				final var allies = new ArrayList<Actor>();
				for (int member = 0; member < party; member++)
				{
					final int level = 80 + member % 6;
					classes[member] = roleAt(RAID_ROLES.get(member), level);
					allies.add(new Actor(level, member % 2 == 0 ? "ordinary" : "budget"));
				}
				final long seed = 68100L + index;
				final var roster = new ArrayList<Npc>();
				roster.add(new Npc(box.getId(), box.getLevel(), AcademyChamberTreasure068.TRIGGER_HP));
				roster.addAll(java.util.Collections.nCopies(stage.boxes() - 1, new Npc(box.getId(), box.getLevel())));
				final var scene = recipe(classes, allies, new int[0], List.of(), roster, seed, stage.encounter());
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], scene.level(), scene.level(),
					rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(), 22,
					AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]))) + "@o" + party + stage.boxes();
				final int duration = stage.spacing() ? AcademyChamberTreasure068.SPACING_SECONDS : AcademyChamberTreasure068.SECONDS;
				add(out, axis, new Job(index++, 0, 0, false, Job.schedule(scene, seed, duration, false, false), Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addPailakaKegScenes(StringBuilder out, int index)
	{
		final var rank = PailakaPowderKeg.rank();
		final var keg = NpcData.getInstance().getTemplate(PailakaPowderKeg.KEG);
		final var grudge = NpcData.getInstance().getTemplate(AcademyPailakaPowderKeg068.GRUDGE);
		if (rank == null || keg == null || grudge == null || !keg.isType("Monster") || !grudge.isType("Monster")
			|| keg.getLevel() != AcademyPailakaPowderKeg068.LEVEL || grudge.getLevel() != AcademyPailakaPowderKeg068.LEVEL)
		{ throw new IllegalStateException("ACADEMY_068_STOCK_PAILAKA_KEG"); }
		final var mob = new Npc(grudge.getId(), grudge.getLevel());
		final var opponents = List.of(new Npc(keg.getId(), keg.getLevel()), mob, mob, mob);
		for (int level = 61; level <= 67; level++)
		{
			final int clazz = roleAt(level % 2 == 0 ? PlayerClass.PHOENIX_KNIGHT : PlayerClass.DUELIST, level);
			final long seed = 68100L + index;
			final var scene = recipe(new int[] { clazz }, List.of(new Actor(level, "ordinary")), new int[0], List.of(),
				opponents, seed, AcademyPailakaPowderKeg068.ENCOUNTER);
			final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, rank.getId(), rank.getLevel(),
				rank.getId(), rank.getLevel(), 32, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz))) + "@o14";
			add(out, "PAILAKA_POWDER_KEG", new Job(index++, 0, 0, false,
				Job.schedule(scene, seed, AcademyPailakaPowderKeg068.SECONDS, false, false), Phase.FIT, objective));
		}
		return index;
	}

	private int addSepulcherPairs(StringBuilder out, int index)
	{
		final var hazard = FourSepulcherHazards.POISON;
		final var healing = FourSepulcherHazards.HEALING;
		final var data = NpcData.getInstance();
		final var poisonCharm = data.getTemplate(hazard.charm());
		final var healingCharm = data.getTemplate(healing.charm());
		final var knight = data.getTemplate(AcademySepulcherHazard068.KNIGHT);
		final var striker = ItemData.getInstance().getTemplate(15554);
		if (!AcademySepulcherHazard068.suppliesPair() || poisonCharm == null || healingCharm == null || knight == null
			|| !poisonCharm.isType("Monster") || !healingCharm.isType("Monster") || !knight.isType("Monster")
			|| !(striker instanceof Weapon bow) || bow.getItemType() != WeaponType.BOW || ammunition(bow).isEmpty()) { return index; }
		final var marksman = new Gear(List.of(new Piece(bow.getId(), 3)), ammunition(bow), Shot.SS, 18);
		final var foes = List.of(new Npc(poisonCharm.getId(), poisonCharm.getLevel(), 1),
			new Npc(healingCharm.getId(), healingCharm.getLevel()), new Npc(knight.getId(), knight.getLevel()));
		for (int size = FourSepulcherHazards.MIN_PARTY; size <= 9; size++)
		{
			final var allies = new ArrayList<Actor>(size);
			final int[] classes = new int[size];
			for (int slot = 0; slot < size; slot++)
			{
				final boolean rangedDamage = RAID_ROLES.get(slot) == PlayerClass.SAGITTARIUS;
				final int level = rangedDamage ? 84 + size % 2 : 77 + (size + slot) % 6;
				classes[slot] = roleAt(RAID_ROLES.get(slot), level);
				allies.add(new Actor(level, slot % 2 == 0 ? "ordinary" : "budget", rangedDamage ? marksman : null));
			}
			final int level = allies.getFirst().level();
			final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[0]));
			final long seed = 68100L + index;
			final var setup = new AcademyScenarioSpec(allies, List.of(), foes, "ordinary", List.of(),
				new NpcCast(0, 0, hazard.skill(), hazard.rank()));
			final var recipe = new Recipe(arena, classes, new int[0], level, foes.size(), seed, "ordinary",
				AcademySepulcherHazard068.PAIRED_SECONDS, false, seed, setup);
			final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, hazard.skill(), hazard.rank(),
				hazard.skill(), hazard.rank(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + foes.size();
			add(out, "SEPULCHER_HAZARD_PAIR", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
		}
		return index;
	}

	private int addReceivedHeal(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		final var threat = NpcData.getInstance().getTemplate(AcademyZoneOverlap068.ARCHER);
		if (threat == null || !threat.isType("Monster") || !AcademyActors.combatNpcAvailable(threat.getId())) { return index; }
		final var foes = List.of(new Npc(threat.getId(), threat.getLevel()));
		for (int size = 2; size <= 9; size++)
		{
			final int level = 79 + size % 4;
			final int patientLevel = 82 + size % 4;
			final int[] professions = new int[size];
			professions[0] = PlayerClass.HIEROPHANT.getId();
			professions[1] = PlayerClass.CARDINAL.getId();
			final var heal = curriculum.ordinaryBook(professions[0], level).stream().filter(rank -> rank.getId() == 1011).findFirst().orElse(null);
			final var modifier = curriculum.ordinaryBook(professions[1], patientLevel).stream().filter(rank -> rank.getId() == 1459).findFirst().orElse(null);
			if (heal == null || modifier == null || !AcademyScenario066.nativeStatus(modifier)) { continue; }
			final var allies = new ArrayList<Actor>(size);
			allies.add(new Actor(level, "ordinary"));
			allies.add(new Actor(patientLevel, "budget", new Gear(List.of(new Piece(2, 0)), List.of(), Shot.NONE, 0)));
			for (int slot = 2; slot < size; slot++)
			{
				final int peerLevel = 77 + (size + slot) % 5;
				professions[slot] = roleAt(RAID_ROLES.get(slot - 2), peerLevel);
				allies.add(new Actor(peerLevel, "ordinary"));
			}
			final var weapon = AcademyActors.weaponFamily(PlayerClass.HIEROPHANT);
			final long fixture = 68100L + index;
			for (boolean active : new boolean[] { false, true })
			{
				final var statuses = active ? List.of(new Status(1, 1, modifier.getId(), modifier.getLevel(), true)) : List.<Status>of();
				final long seed = 68100L + index;
				final var recipe = new Recipe(arena, professions, new int[0], level, 1, seed, "ordinary", 10, false, fixture,
					new AcademyScenarioSpec(allies, List.of(), foes, "ordinary", statuses));
				final String objective = AcademyObjectivePlan.id("n-1", professions[0], level, level, heal.getId(), heal.getLevel(),
					heal.getId(), heal.getLevel(), AcademyNpcScenario068.OPENING_DISTANCE, weapon) + "@o" + size + "1";
				add(out, active ? "RECEIVED_HEAL_FLAT" : "RECEIVED_HEAL_CONTROL", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addReceivedConditions(StringBuilder out, AcademySkillCurriculum curriculum, List<NpcTemplate> ordinary, int index)
	{
		final var pressure = new ArrayList<Npc>();
		for (int level = 77; level <= 82; level++)
		{
			final int exactLevel = level;
			final var npc = ordinary.stream().filter(AcademyCoverage068::permittedEncounter)
				.filter(template -> template.getLevel() == exactLevel && template.getBasePAtk() >= 100)
				.min(Comparator.<NpcTemplate, Boolean>comparing(template -> template.getSkills().values().stream()
					.anyMatch(skill -> skill.isActive() && (skill.isDamage() || skill.hasNegativeEffect())))
					.thenComparingInt(template -> Math.abs(template.getBasePAtk() - 350))
					.thenComparingInt(NpcTemplate::getId)).orElseThrow();
			pressure.add(new Npc(npc.getId(), npc.getLevel()));
		}
		for (var provider : curriculum.forgottenScrollObjectives(true))
		{
			final var rank = provider.skill();
			final var seed = AcademyScenario066.receivedConditionSource(rank);
			if (seed == null || AcademyScenario066.receivedChainEnd(seed) == null) { continue; }
			for (int size = 1; size <= 9; size++)
			{
				final int level = Math.max(provider.firstLevel(), 84 + size % 2);
				if (level > provider.lastLevel()) { continue; }
				final int[] classes = new int[size];
				final var allies = new ArrayList<Actor>(size);
				for (int i = 0; i < size; i++)
				{
					final int memberLevel = i == 0 ? level : 77 + (i + size) % 8;
					classes[i] = i == 0 ? provider.clazz() : roleAt(RAID_ROLES.get(i), memberLevel);
					allies.add(i == 0 ? new Actor(memberLevel, "ordinary", raidGuardGear())
						: new Actor(memberLevel, i % 2 == 0 ? "ordinary" : "budget"));
				}
				final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(provider.clazz()));
				final String objective = AcademyObjectivePlan.id("n-1", provider.clazz(), level, level, rank.getId(), rank.getLevel(),
					rank.getId(), rank.getLevel(), RAID_OPENING_DISTANCE, weapon);
				final long fixture = 68100L + index;
				final var setup = new AcademyScenarioSpec(allies, List.of(), pressure, "ordinary", List.of());
				final var recipe = new Recipe(arena, classes, new int[0], level, pressure.size(), fixture, "ordinary",
					RECEIVED_CONDITION_SECONDS, false, fixture, setup);
				add(out, "RECEIVED_CONDITION_PVE", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective + "@o" + size + pressure.size()));
				if (size == 1 || size == 2 || size == 6 || size == 9)
				{
					final int count = 2 + size / 2;
					final int[] enemies = new int[count];
					final var rivals = new ArrayList<Actor>(count);
					for (int i = 0; i < count; i++)
					{
						final int rivalLevel = 77 + i;
						enemies[i] = roleAt(i % 2 == 0 ? PlayerClass.SAGITTARIUS : PlayerClass.MOONLIGHT_SENTINEL, rivalLevel);
						rivals.add(new Actor(rivalLevel, "budget"));
					}
					final long pvpSeed = 68100L + index;
					final var pvp = new Recipe(arena, classes, enemies, level, 0, pvpSeed, "ordinary", RECEIVED_CONDITION_SECONDS, false, pvpSeed,
						new AcademyScenarioSpec(allies, rivals, List.of(), "ordinary", List.of()));
					add(out, "RECEIVED_CONDITION_PVP", new Job(index++, 0, 0, false, pvp, Phase.FIT, objective + "@p" + size + count));
				}
			}
		}
		final var icon = SkillData.getInstance().getExactSkill(785, 1);
		if (icon == null || !AcademyScenario066.conditionalStatus(icon)) { return index; }
		for (int size = 2; size <= 9; size++)
		{
			final int level = 79 + size % 4;
			final int[] classes = new int[size];
			classes[0] = PlayerClass.HIEROPHANT.getId();
			classes[1] = PlayerClass.PHOENIX_KNIGHT.getId();
			final var allies = new ArrayList<>(List.of(new Actor(level, "ordinary"), new Actor(84 + size % 2, "ordinary", raidGuardGear())));
			for (int i = 2; i < size; i++)
			{
				final int peerLevel = 76 + (size + i) % 8;
				classes[i] = roleAt(RAID_ROLES.get(i), peerLevel);
				allies.add(new Actor(peerLevel, "budget"));
			}
			final var heal = curriculum.ordinaryBook(classes[0], level).stream().filter(skill -> skill.getId() == 1011).findFirst().orElseThrow();
			final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level, heal.getId(), heal.getLevel(),
				heal.getId(), heal.getLevel(), RAID_OPENING_DISTANCE, AcademyActors.weaponFamily(PlayerClass.HIEROPHANT)) + "@o" + size + pressure.size();
			final long fixture = 68100L + index;
			for (boolean active : List.of(false, true))
			{
				final var statuses = active ? List.of(new Status(1, 1, icon.getId(), icon.getLevel(), true, true, 0)) : List.<Status>of();
				final long seed = 68100L + index;
				final var recipe = new Recipe(arena, classes, new int[0], level, pressure.size(), seed, "ordinary",
					RECEIVED_CONDITION_SECONDS, false, fixture, new AcademyScenarioSpec(allies, List.of(), pressure, "ordinary", statuses));
				add(out, active ? "RECEIVED_CONDITION_HEAL_ICON" : "RECEIVED_CONDITION_HEAL_CONTROL",
					new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addPlainsCrossbow(StringBuilder out, int index)
	{
		final var archer = NpcData.getInstance().getTemplate(AcademyZoneOverlap068.ARCHER);
		if (archer == null || !archer.isType("Monster") || archer.getLevel() != 83) { return index; }
		final var opponents = List.of(new Npc(archer.getId(), archer.getLevel()));
		for (var source : AcademyFixedZone068.SOURCES)
		{
			if ((source.skill() != 6435 && source.skill() != 6436) || source.zone() == null || source.skillDefinition() == null) { continue; }
			for (int size : List.of(1, 3))
			{
				final int[] classes = Arrays.copyOf(new int[] { PlayerClass.TRICKSTER.getId(), PlayerClass.PHOENIX_KNIGHT.getId(),
					PlayerClass.CARDINAL.getId() }, size);
				final var allies = List.of(new Actor(84, "ordinary"), new Actor(82, "budget"), new Actor(80, "ordinary")).subList(0, size);
				final long seed = 68100L + index;
				final var setup = new AcademyScenarioSpec(allies, List.of(), opponents, source.encounter(true), List.of());
				final var recipe = new Recipe(arena, classes, new int[0], 84, 1, seed, "ordinary", AcademyFixedZone068.SECONDS, false, seed, setup);
				final String objective = AcademyObjectivePlan.id("n-1", classes[0], 84, 84, source.skill(), source.rank(),
					source.skill(), source.rank(), AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.CROSSBOW) + "@o" + size + "1";
				add(out, "ZONE_HAZARD_CROSSBOW", new Job(index++, 0, 0, false, recipe, Phase.FIT, objective));
			}
		}
		return index;
	}

	private int addLatanaOpening(StringBuilder out, int index)
	{
		final var rank = PailakaDragonPhase.rise();
		final var target = NpcData.getInstance().getTemplate(PailakaDragonPhase.LATANA);
		if (rank == null || PailakaDragonPhase.stun() == null || target == null || !target.isType("Monster") || target.getLevel() != 75)
		{ throw new IllegalStateException("ACADEMY_068_STOCK_LATANA_OPENING"); }
		for (int level = 73; level <= 77; level++)
		{
			final int clazz = roleAt(PlayerClass.PHOENIX_KNIGHT, level);
			final long seed = 68100L + index;
			final var scene = recipe(new int[] { clazz }, List.of(new Actor(level, "ordinary")), new int[0], List.of(),
				List.of(new Npc(target.getId(), target.getLevel())), seed, AcademyPailakaDragon068.OPENING);
			final String objective = AcademyObjectivePlan.id("n-1", clazz, level, level, rank.getId(), 1, rank.getId(), 1, 22, WeaponType.SWORD) + "@o11";
			add(out, "PAILAKA_LATANA_OPENING", new Job(index++, 0, 0, false,
				Job.schedule(scene, seed, AcademyPailakaDragon068.OPENING_SECONDS, false, false), Phase.FIT, objective));
		}
		return index;
	}

	private int addNamedDoorKeys(StringBuilder out, int index, List<AcademyPaganKeys068.Gate> gates, String axis)
	{
		final boolean swordLesson = axis.equals("EINHASAD_STRIKE_AFTER_DOOR");
		for (var gate : gates)
		{
			final var keyRank = gate.rank();
			final var rank = swordLesson ? SkillData.getInstance().getExactSkill(AcademyPaganKeys068.EINHASAD_STRIKE, 1) : keyRank;
			final var monster = NpcData.getInstance().getTemplate(gate.enemy());
			if (!gate.owns(keyRank, gate.item()) || rank == null || monster == null || !monster.isType("Monster")
				|| monster.getLevel() != gate.enemyLevel()) { throw new IllegalStateException("ACADEMY_068_STOCK_DOOR_KEY:" + gate.encounter()); }
			final var gear = new Gear(List.of(new Piece(gate.weapon(), 0)), List.of(new Supply(gate.item(), 1)), Shot.NONE, 0);
			for (int level = gate.firstLeadLevel(); level <= gate.lastLeadLevel(); level++)
			{
				for (int party = gate.minParty(); party <= gate.maxParty(); party++)
				{
					final int[] classes = new int[party];
					classes[0] = (level >= 76 ? PlayerClass.PHOENIX_KNIGHT : PlayerClass.PALADIN).getId();
					final var allies = new ArrayList<Actor>();
					allies.add(new Actor(level, "ordinary", gear));
					for (int member = 1; member < party; member++)
					{
						final int memberLevel = gate.companionLevel(member);
						classes[member] = roleAt(RAID_ROLES.get(member), memberLevel);
						allies.add(new Actor(memberLevel, member % 2 == 0 ? "ordinary" : "budget"));
					}
					final long seed = 68100L + index;
					final var opponents = gate.opponents();
					final var scene = recipe(classes, allies, new int[0], List.of(), opponents, seed, gate.encounter());
					final String objective = AcademyObjectivePlan.id("n-1", classes[0], level, level,
						rank.getId(), 1, rank.getId(), 1, 36, WeaponType.SWORD)
						+ "@o" + party + opponents.size() + (swordLesson ? "" : "+" + gate.item());
					add(out, axis, new Job(index++, 0, 0, false,
						Job.schedule(scene, seed, AcademyPaganKeys068.SECONDS, false, false), Phase.FIT, objective));
				}
			}
		}
		return index;
	}

	private record ActorSkill(int profession, int level, Skill rank) { }

	private int addDoorUnlock(StringBuilder out, int index, ActorSkill source, EquipmentGrant fixture, int party)
	{
		final var rank = source.rank();
		final var pieces = fixture == null ? List.<Piece>of() : fixture.pieces();
		final int item = pieces.isEmpty() ? 0 : pieces.getLast().id();
		final var weapon = item == 0 ? null : (Weapon) ItemData.getInstance().getTemplate(item);
		final var supplies = new ArrayList<Supply>();
		supplies.add(new Supply(AcademyChestUnlock068.KEY, rank.getItemConsumeCount()));
		if (weapon != null) { supplies.addAll(ammunition(weapon)); }
		final var allies = new ArrayList<Actor>();
		allies.add(new Actor(source.level(), "ordinary", new Gear(pieces, supplies, Shot.NONE, 0)));
		final int[] classes = new int[party];
		classes[0] = source.profession();
		final var peers = List.of(PlayerClass.PALADIN, PlayerClass.BISHOP, PlayerClass.BLADEDANCER, PlayerClass.HAWKEYE,
			PlayerClass.SWORDSINGER, PlayerClass.WARLOCK, PlayerClass.GLADIATOR, PlayerClass.SORCERER);
		for (int member = 1; member < party; member++)
		{
			classes[member] = peers.get(member - 1).getId();
			allies.add(new Actor(45 + member, "budget"));
		}
		final long seed = 68100L + index;
		final var scene = recipe(classes, allies, new int[0], List.of(), List.of(new Npc(AcademyDoorUnlock068.FLYER, 47)), seed,
			AcademyDoorUnlock068.ENCOUNTER);
		final String objective = AcademyObjectivePlan.id("n-1", source.profession(), source.level(), source.level(),
			rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(), 32, weapon == null ? WeaponType.NONE : weapon.getItemType());
		out.append("DOOR_UNLOCK_SCENE\t").append(index).append('\t').append(fixture == null ? "SKILL_TREE" : fixture.provider())
			.append('\t').append(item).append('\t').append(fixture == null ? 0 : fixture.option()).append('\t').append(rank.getId())
			.append('\t').append(rank.getLevel()).append('\t').append(source.level()).append('\t').append(AcademyDoorUnlock068.DOOR)
			.append('\t').append(party).append('\t').append(rank.getItemConsumeCount()).append('\n');
		add(out, "DOOR_UNLOCK", new Job(index, 0, 0, false, Job.schedule(scene, seed, 12, false, false), Phase.FIT, objective + "@o" + party + "1"));
		return index + 1;
	}

	private int addChestUnlock(StringBuilder out, List<NpcTemplate> chests, int index, ActorSkill source, EquipmentGrant fixture,
		boolean allowed, boolean funded)
	{
		final var chest = chests.stream().filter(npc -> org.l2jmobius.gameserver.model.actor.instance.Chest.canOpenAtLevels(
			source.level(), npc.getLevel()) == allowed).min(Comparator
				.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - source.level())).thenComparingInt(NpcTemplate::getId)).orElseThrow();
		final int keys = funded ? source.rank().getItemConsumeCount() : 0;
		final var supplies = new ArrayList<Supply>();
		if (keys > 0) { supplies.add(new Supply(AcademyChestUnlock068.KEY, keys)); }
		final var pieces = fixture == null ? List.<Piece>of() : fixture.pieces();
		final int item = pieces.isEmpty() ? 0 : pieces.getLast().id();
		final var weapon = item == 0 ? null : (Weapon) ItemData.getInstance().getTemplate(item);
		if (weapon != null) { supplies.addAll(ammunition(weapon)); }
		final var gear = new Gear(pieces, supplies, Shot.NONE, 0);
		final long seed = 68100L + index;
		final var scene = recipe(new int[] { source.profession() }, List.of(new Actor(source.level(), "ordinary", gear)),
			new int[0], List.of(), List.of(new Npc(chest.getId(), chest.getLevel())), seed, AcademyChestUnlock068.ENCOUNTER);
		final var rank = source.rank();
		final String objective = AcademyObjectivePlan.id("n-1", source.profession(), source.level(), source.level(),
			rank.getId(), rank.getLevel(), rank.getId(), rank.getLevel(), 22, weapon == null ? WeaponType.NONE : weapon.getItemType());
		out.append("CHEST_UNLOCK_SCENE\t").append(index).append('\t').append(fixture == null ? "SKILL_TREE" : fixture.provider())
			.append('\t').append(item).append('\t').append(fixture == null ? 0 : fixture.option())
			.append('\t').append(rank.getId()).append('\t').append(rank.getLevel()).append('\t').append(source.level())
			.append('\t').append(chest.getId()).append('\t').append(chest.getLevel()).append('\t').append(keys).append('\t').append(allowed).append('\n');
		add(out, "CHEST_UNLOCK", new Job(index, 0, 0, false, Job.schedule(scene, seed, 12, false, false), Phase.FIT, objective + "@o11"));
		return index + 1;
	}

	private static void blockedGrant(StringBuilder out, EquipmentGrant fixture, String reason)
	{
		out.append("EQUIPMENT_GRANT_BLOCKED\t").append(fixture.provider()).append('\t').append(fixture.option()).append('\t')
			.append(fixture.rank().getId()).append('\t').append(fixture.rank().getLevel()).append('\t').append(reason).append('\n');
	}

	private static PlayerClass optionProfession(Weapon weapon, boolean magic)
	{
		return switch (weapon.getItemType())
		{
			case RAPIER, ANCIENTSWORD -> magic ? PlayerClass.MALE_SOUL_HOUND : PlayerClass.DOOMBRINGER;
			case CROSSBOW -> magic ? PlayerClass.MALE_SOUL_HOUND : PlayerClass.TRICKSTER;
			case DAGGER, DUALDAGGER -> magic ? PlayerClass.ARCHMAGE : PlayerClass.ADVENTURER;
			case BOW -> magic ? PlayerClass.ARCHMAGE : PlayerClass.SAGITTARIUS;
			case FIST, DUALFIST -> magic ? PlayerClass.ARCHMAGE : PlayerClass.GRAND_KHAVATARI;
			case POLE -> magic ? PlayerClass.ARCHMAGE : PlayerClass.DREADNOUGHT;
			default -> magic ? PlayerClass.ARCHMAGE : PlayerClass.DUELIST;
		};
	}

	private int addOptionTriggerPair(StringBuilder out, EquipmentTrigger fixture, List<Piece> pieces, Weapon weapon, PlayerClass clazz, int level,
		Skill opening, List<AcademyEquipment066.ShotSource> shots, int index, Set<String> controls)
	{
		final var holder = fixture.trigger();
		final var child = holder.getSkill();
		final var source = pieces.getLast();
		final int id = opening == null ? 0 : opening.getId(), rank = opening == null ? 0 : opening.getLevel();
		final int distance = opening == null && weapon.isRange() ? 300 : 22;
		final String objective = AcademyObjectivePlan.id("n-1", clazz.getId(), level, level, id, rank, id, rank, distance, weapon.getItemType());
		final String axis = "OPTION_TRIGGER_" + holder.getSkillType() + (opening == null ? "_BASIC" : "_CAST");
		final int end = AcademyScenario066.optionEndSeconds(child);
		final Shot charge = opening != null && opening.isMagic() ? Shot.SPS : Shot.SS;
		final int shotId = shots.stream().filter(candidate -> candidate.mode() == charge && candidate.fits(weapon))
			.mapToInt(candidate -> candidate.item().getId()).findFirst().orElse(0);
		for (boolean pvp : List.of(false, true))
		{
			if (pvp && shotId == 0) { continue; }
			if (!pvp && child.isPvPOnly()) { continue; }
			final String key = objective + (pvp ? "@p11" : "@o11");
			final var equipped = new Gear(pieces, ammunition(weapon), pvp ? charge : Shot.NONE, pvp ? 24 : 0, List.of(), pvp ? shotId : 0);
			final var openingScene = optionTriggerRecipe(clazz, level, equipped, pvp, index);
			final var scene = end == 0 ? openingScene : Job.schedule(openingScene, openingScene.seed(),
				end + (opening == null ? 2 : Math.ceilDiv(opening.getHitTime(), 1000)), false, false);
			out.append("OPTION_TRIGGER_SCENE\t").append(index).append('\t').append(fixture.provider()).append('\t').append(source.id())
				.append('\t').append(source.enchant()).append('\t').append(source.augment() == null ? 0 : source.augment().stone())
				.append('\t').append(holder.getOptionId()).append('\t').append(holder.getSkillType()).append('\t').append(child.getId())
				.append('\t').append(child.getLevel()).append('\t').append(holder.getChance()).append('\n');
			add(out, end == 0 ? axis : "END_" + axis, new Job(index++, 0, 0, false, scene, Phase.FIT, key));
			if (source.augment() == null) { continue; }
			final var without = new ArrayList<>(pieces);
			without.set(without.size() - 1, new Piece(source.id(), source.enchant(), source.attributes(), null));
			if (controls.add(key + ":" + without))
			{
				final var control = new Gear(without, equipped.supplies(), equipped.shot(), equipped.shots(), List.of(), equipped.shotId());
				add(out, axis + "_CONTROL", new Job(index, 0, 0, false, optionTriggerRecipe(clazz, level, control, pvp, index), Phase.FIT, key));
				index++;
			}
		}
		return index;
	}

	private Recipe optionTriggerRecipe(PlayerClass clazz, int level, Gear gear, boolean pvp, int index)
	{
		final int opponent = level == 76 ? 77 : level - 1;
		return recipe(new int[] { clazz.getId() }, List.of(new Actor(level, "ordinary", gear)),
			pvp ? new int[] { PlayerClass.PHOENIX_KNIGHT.getId() } : new int[0], pvp ? List.of(new Actor(opponent, "budget")) : List.of(),
			pvp ? List.of() : List.of(near(opponent)), 68100L + index);
	}

	private static void blockedOption(StringBuilder out, EquipmentTrigger fixture, String reason)
	{
		out.append("OPTION_TRIGGER_BLOCKED\t").append(fixture.provider()).append('\t').append(fixture.trigger().getOptionId())
			.append('\t').append(reason).append('\n');
	}

	private static boolean receivedProcRank(Skill skill)
	{
		final var effect = AcademyScenario066.receivedEffect(skill);
		final var child = AcademyScenario066.receivedChild(effect);
		if (child == null || child.isGMSkill() || skill.isGMSkill() || skill.isSuicideAttack() || child.isSuicideAttack()
			|| skill.isTransformation() || child.isTransformation()
			|| !Set.of(TargetType.SELF, TargetType.ONE, TargetType.PARTY).contains(effect.getDamageReceivedTrigger().targetType())
			|| !Set.of(TargetType.SELF, TargetType.ONE, TargetType.PARTY).contains(child.getTargetType()))
		{ return false; }
		final var target = AcademyScenario066.target(skill);
		if (target != AcademyScenario066.Target.SELF && target != AcademyScenario066.Target.ALLY) { return false; }
		return skill.isPassive() ? AcademyMechanics.safeForPrivateDispatch(child) : AcademyScenario066.safeCast(skill, true);
	}

	private int addReceivedProc(StringBuilder out, AcademySkillCurriculum curriculum, int index, int clazz, int level, Skill skill)
	{
		final var effect = AcademyScenario066.receivedEffect(skill);
		final var trigger = effect.getDamageReceivedTrigger();
		final int minimum = Math.max(1, trigger.firstLevel()), maximum = Math.min(85, trigger.lastLevel());
		if (minimum > maximum) { return index; }
		final var child = AcademyScenario066.receivedChild(effect);
		final boolean ally = AcademyScenario066.target(skill) == AcademyScenario066.Target.ALLY;
		final int opponent = Math.clamp(level + 2, minimum, maximum);
		final int companion = Math.clamp(level - 2, 1, 85);
		final var allies = ally ? List.of(new Actor(level, "ordinary"), new Actor(companion, "budget"))
			: List.of(new Actor(level, "ordinary"));
		final var classes = ally ? new int[] { clazz, roleAt(PlayerClass.PHOENIX_KNIGHT, companion) } : new int[] { clazz };
		final var preferred = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz));
		final var weapons = curriculum.requiredWeaponFamilies(skill);
		final var weapon = weapons.isEmpty() || weapons.contains(preferred) ? preferred : weapons.getFirst();
		final String id = AcademyObjectivePlan.id("n-1", clazz, level, level, skill.getId(), skill.getLevel(), skill.getId(), skill.getLevel(), 22, weapon);
		if (!skill.isPvPOnly() && !child.isPvPOnly() && InstanceType.Monster.isType(trigger.attackerType()))
		{
			final var eligible = npcLevels.subMap(minimum, true, maximum, true);
			if (!eligible.isEmpty())
			{
				final var nearest = near(opponent);
				final var npc = eligible.getOrDefault(nearest.level(), eligible.firstEntry().getValue());
				final var scene = recipe(classes, allies, new int[0], List.of(), List.of(npc), 68100L + index);
				add(out, "DAMAGE_RECEIVED_PROC_PVE", new Job(index++, 0, 0, false, scene, Phase.FIT, id + "@o" + allies.size() + "1"));
			}
		}
		if (InstanceType.Player.isType(trigger.attackerType()))
		{
			final int rival = roleAt(clazz == PlayerClass.DUELIST.getId() ? PlayerClass.GRAND_KHAVATARI : PlayerClass.DUELIST, opponent);
			final var scene = recipe(classes, allies, new int[] { rival }, List.of(new Actor(opponent, "budget")), List.of(), 68100L + index);
			add(out, "DAMAGE_RECEIVED_PROC_PVP", new Job(index++, 0, 0, false, scene, Phase.FIT, id + "@p" + allies.size() + "1"));
		}
		return index;
	}

	private int addSpoilBombScenes(StringBuilder out, AcademySkillCurriculum curriculum, int index)
	{
		// Append newly admitted ranks so frozen schedules keep their existing indices and seeds.
		for (var profession : curriculum.professions())
		{
			final var admitted = new HashSet<Skill>();
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				for (var skill : curriculum.ordinaryBook(profession.id(), level))
				{
					if (skill.getId() == 537 && nativeRank(skill, true) && admitted.add(skill))
					{ index = addRank(out, "END_SPOIL_BOMB_ACTION", index, profession.id(), level, skill, "", curriculum.requiredWeaponFamilies(skill)); }
				}
			}
		}
		return index;
	}

	private static boolean nativeRank(Skill skill, boolean end)
	{
		if (end) { return AcademyScenario066.endObservationSeconds(skill) > 0 && AcademyScenario066.safeCast(skill); }
		return !skill.isGMSkill() && AcademyMechanics.bindings(skill).stream().anyMatch(binding -> binding.researchable()
			// Equipment-gated Agathion lifecycles have their own fixtures appended after the existing axes.
			&& binding.mechanism() != AcademyMechanics.Mechanism.AGATHION_STATE
			&& binding.mechanism() != AcademyMechanics.Mechanism.REAGENT_GRANT
			&& !binding.handler().equals("ChannelSkill") && !binding.handler().equals("ChannelUpkeep"));
	}

	private int addRank(StringBuilder out, String axis, int index, int clazz, int level, Skill skill, String source, List<WeaponType> weapons)
	{
		final var target = AcademyScenario066.target(skill);
		final boolean opponent = switch (target)
		{
			case ENEMY, ENEMY_SUMMON, DEAD_ENEMY, GROUND -> true;
			default -> false;
		};
		final boolean pvpOnly = target == AcademyScenario066.Target.ENEMY_SUMMON || skill != null && skill.isPvPOnly();
		final boolean pveOnly = skill != null && (axis.equals("END_SPOIL_BOMB_ACTION") || AcademyTactics.aggro(skill) || switch (skill.getTargetType())
		{
			case CORPSE_MOB, AREA_CORPSE_MOB, AURA_CORPSE_MOB -> true;
			default -> false;
		});
		final var preferred = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz));
		final var weapon = weapons.isEmpty() || weapons.contains(preferred) ? preferred : weapons.getFirst();
		for (char domain : pvpOnly ? new char[] { 'p' } : pveOnly || !opponent ? new char[] { 'o' } : new char[] { 'o', 'p' })
		{
			final boolean pvp = domain == 'p';
			final int otherLevel = Math.clamp(level + (pvp ? 3 : -2), 1, 85);
			final boolean ally = target == AcademyScenario066.Target.ALLY || target == AcademyScenario066.Target.DEAD_ALLY;
			final var actors = ally ? List.of(new Actor(level, "ordinary"), new Actor(otherLevel, "budget")) : List.of(new Actor(level, "ordinary"));
			final var classes = ally ? new int[] { clazz, clazz == 0 ? 10 : 0 } : new int[] { clazz };
			var recipe = recipe(classes, actors, pvp ? new int[] { clazz == 0 ? 10 : 0 } : new int[0],
				pvp ? List.of(new Actor(otherLevel, "budget")) : List.of(), pvp ? List.of() : List.of(near(otherLevel)), 68100L + index);
			if (axis.startsWith("END_"))
			{
				final boolean mastery = AcademyScenario066.hasOrdinarySkillMastery(PlayerClass.getPlayerClass(clazz), level);
				recipe = Job.schedule(recipe, recipe.seed(), AcademyScenario066.endObservationSeconds(skill, mastery), false, false);
			}
			final int skillId = skill == null ? 0 : skill.getId(), rank = skill == null ? 0 : skill.getLevel();
			final String id = AcademyObjectivePlan.id("n-1", clazz, level, level, skillId, rank, skillId, rank, 22, weapon)
				+ "@" + domain + actors.size() + "1" + source;
			add(out, axis, new Job(index++, 0, 0, false, recipe, Phase.FIT, id));
		}
		return index;
	}

	private static Map<Skill, Set<String>> itemActionsByRank()
	{
		final var actions = new IdentityHashMap<Skill, Set<String>>();
		for (var item : ItemData.getInstance().getAllEtcItems())
		{
			if (!item.hasSkills()) { continue; }
			for (var holder : item.getSkills())
			{
				if (holder == null) { continue; }
				final var skill = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
				if (skill != null)
				{ actions.computeIfAbsent(skill, _ -> new HashSet<>()).add(item.getHandlerName() == null ? "NATIVE_DEFAULT_ACTION" : item.getHandlerName()); }
			}
		}
		return actions;
	}

	private static Map<Skill, String> appendUnavailableItemSources(StringBuilder out, AcademySkillCurriculum curriculum,
		java.util.Collection<EquipmentGrant> grants)
	{
		final var itemSources = new IdentityHashMap<Skill, java.util.SortedSet<Integer>>();
		final Set<Skill> other = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for (var item : Arrays.stream(ItemData.getInstance().getAllItems()).filter(java.util.Objects::nonNull)
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final String unavailable = AcademyEquipment066.unavailableStockItemSource(item.getId());
			if (!unavailable.isEmpty())
			{ out.append("STOCK_ITEM_SOURCE_UNAVAILABLE\t").append(item.getId()).append('\t').append(unavailable).append('\n'); }
			if (item.getEnchant4Skill() != null) { other.add(item.getEnchant4Skill()); }
			if (!item.hasSkills()) { continue; }
			for (var holder : item.getSkills())
			{
				if (holder == null) { continue; }
				final var rank = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
				if (rank == null) { continue; }
				if (unavailable.isEmpty()) { other.add(rank); }
				else { itemSources.computeIfAbsent(rank, _ -> new java.util.TreeSet<>()).add(item.getId()); }
			}
		}
		for (var profession : curriculum.professions()) { other.addAll(curriculum.ordinaryBook(profession.id(), profession.lastLevel())); }
		curriculum.conditionalObjectives().forEach(source -> other.add(source.skill()));
		curriculum.linkedObjectives().forEach(source -> other.add(source.command()));
		grants.forEach(source -> other.add(source.rank()));
		for (var option : OptionData.getInstance().activationOptions())
		{ option.getActivationSkills().forEach(holder -> other.add(holder.getSkill())); }
		for (var npc : NpcData.getInstance().getTemplates(template -> true)) { other.addAll(npc.getSkills().values()); }
		final var disposition = new IdentityHashMap<Skill, String>();
		itemSources.entrySet().stream().filter(entry -> !other.contains(entry.getKey()))
			.sorted(Comparator.comparingInt((Map.Entry<Skill, java.util.SortedSet<Integer>> entry) -> entry.getKey().getId())
				.thenComparingInt(entry -> entry.getKey().getLevel())).forEach(entry ->
			{
				final var rank = entry.getKey();
				final int id = rank.getId();
				if (rank.getLevel() != 1 || !(id == 3261 || id == 9075 || id >= 21172 && id <= 21190 || id == 22165 || id == 22166 || id == 22168
					|| id == OUTSIDER_BUFF || id == 23175 || id >= 23183 && id <= 23199 && id % 2 == 1)) { return; }
				final String sources = entry.getValue().stream().map(Object::toString).collect(java.util.stream.Collectors.joining(","));
				final boolean executable = AcademyMechanics.bindings(rank).stream().anyMatch(binding ->
					binding.mechanism() != AcademyMechanics.Mechanism.NO_MEASURED_HANDLER && !binding.handler().equals("AbnormalState"));
				out.append("UNAVAILABLE_ITEM_RANK_SOURCE\t").append(id).append('\t').append(rank.getLevel()).append('\t')
					.append(sources).append('\t').append(executable ? "NATIVE_COMPONENT_PRESENT" : "EMPTY_COMBAT_DEFINITION").append('\n');
				disposition.put(rank, "STOCK_UNAVAILABLE_ITEM_RANK\t" + sources);
			});
		return disposition;
	}

	private static Map<Skill, String> stockItemAudit(StringBuilder out)
	{
		final var routes = new IdentityHashMap<Skill, String>();
		final var enchant = EnchantItemData.getInstance();
		final var vitality = Map.of(14742, 2883, 14743, 2884, 14744, 9166, 14770, 2893, 15427, 9041, 17093, 9113, 20768, 22130);
		final var blockChecker = Map.of(13787, 2616, 13788, 2617);
		for (var item : ItemData.getInstance().getAllEtcItems().stream().sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			if (!item.hasSkills()) { continue; }
			final boolean enchantSupport = enchant.getSupportItemById(item.getId()) != null
				&& (item.getItemType() == EtcItemType.SCRL_INC_ENCHANT_PROP_WP || item.getItemType() == EtcItemType.SCRL_INC_ENCHANT_PROP_AM);
			final boolean itemCast = "ItemSkills".equals(item.getHandlerName());
			if (!enchantSupport && !itemCast) { continue; }
			for (var holder : item.getSkills())
			{
				if (holder == null) { continue; }
				final var rank = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
				if (itemCast && rank != null && item.getId() >= 7912 && item.getId() <= 7917
					&& rank.getId() == item.getId() - 5658 && rank.getLevel() == 3 && presentationCast(rank)
					&& rank.getTargetType() == TargetType.NONE)
				{
					recordItemAudit(out, routes, "ADMIN_ELEMENT_SHARD", item.getId(), rank,
						"STOCK_ADMIN_ELEMENT_SHARD\tGM_SHOP_9903/EMPTY_SKILL_NO_TARGET");
				}
				if (itemCast && rank != null && rank.getLevel() == 1 && (item.getId() == 6643 && rank.getId() == 2188
					|| item.getId() == 6644 && rank.getId() == 2189) && rank.getTargetType() == TargetType.ONE
					&& rank.getItemConsumeId() == item.getId() && rank.getItemConsumeCount() == 1)
				{
					recordItemAudit(out, routes, "LEGACY_BEAST_FEED_NO_INITIAL_SPAWN", item.getId(), rank,
						"STOCK_UNAVAILABLE_LEGACY_FEED\tFeedableBeasts/NO_STOCK_INITIAL_SPAWN");
				}
				if (itemCast && rank != null && rank.getLevel() == 1 && rank.getTargetType() == TargetType.NONE && AcademyMechanics.bareAbnormalSlot(rank))
				{
					if (vitality.getOrDefault(item.getId(), 0) == rank.getId()
						&& (rank.getAbnormalType() == AbnormalType.VP_UP || rank.getAbnormalType() == AbnormalType.VP_KEEP))
					{
						recordItemAudit(out, routes, "VITALITY_PROGRESSION", item.getId(), rank,
							"NON_COMBAT_VITALITY\tHIGH_FIVE:p_recovery_vp");
					}
					else if (blockChecker.getOrDefault(item.getId(), 0) == rank.getId())
					{
						recordItemAudit(out, routes, "BLOCK_CHECKER", item.getId(), rank,
							"MINIGAME_BLOCK_CHECKER_ONLY\tEventItem/useBlockCheckerItem");
					}
					else if (item.getId() == 17163 && item.isForNpc() && rank.getId() == 9165 && rank.getItemConsumeId() == item.getId())
					{
						recordItemAudit(out, routes, "UNAVAILABLE_EVENT_SPROUT", item.getId(), rank,
							"STOCK_UNAVAILABLE_EVENT_SOURCE\tPACKS_17164_22566_NO_ISSUER_OR_NATIVE_TARGET");
					}
				}
				if (enchantSupport && presentationCast(rank) && rank.getTargetType() == TargetType.NONE)
				{
					recordItemAudit(out, routes, "ENCHANT_SUPPORT", item.getId(), rank,
						"STOCK_ENCHANT_SUPPORT_SELECTION\tEnchantItemData/RequestExTryToPutEnchantSupportItem/RequestEnchantItem");
				}
				else if (itemCast && rank != null && rank.getLevel() == 1 && soundCrystalRank(rank.getId())
					&& rank.getTargetType() == TargetType.SELF && presentationCast(rank))
				{
					recordItemAudit(out, routes, "SOUND_CRYSTAL", item.getId(), rank,
						"STOCK_SOUND_CRYSTAL_PRESENTATION\tItemSkills/Creature.doCast");
				}
			}
		}
		for (var item : ItemData.getInstance().getAllArmors().stream().filter(AcademyEquipment066::itemRankCandidate)
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final var ranks = AcademyEquipment066.itemRanks(item);
			final boolean hasAgathion = item.getBodyPart() == BodyPart.L_BRACELET
				&& ranks.stream().map(AcademyEquipment066.ItemRank::skill).anyMatch(rank -> AcademyScenario066.agathionSummonId(rank) > 0);
			final boolean hair = Set.of(BodyPart.HAIR, BodyPart.HAIR2, BodyPart.HAIRALL).contains(item.getBodyPart());
			for (var entry : ranks)
			{
				final var rank = entry.skill();
				if (hasAgathion && "icon.skill_agathion_cute".equals(rank.getIcon()) && presentationCast(rank))
				{
					recordItemAudit(out, routes, "AGATHION_TRICK", item.getId(), rank,
						"STOCK_AGATHION_TRICK_PRESENTATION\tInventory/SummonAgathion/Creature.doCast");
				}
				else if (hair && ((rank.getId() == 3266 || rank.getId() == 3405) && presentationCast(rank)
					|| rank.getId() == 3265 && rank.isStatic() && rank.getAbnormalType() == AbnormalType.BIG_HEAD
						&& rank.getTargetType() == TargetType.SELF && AcademyMechanics.bareAbnormalSlot(rank)))
				{
					recordItemAudit(out, routes, "HAIR_ACCESSORY", item.getId(), rank,
						"STOCK_HAIR_ACCESSORY_PRESENTATION\tInventory/Creature.doCast");
				}
			}
		}
		// The thirteen stock option families each grant a firework, music and a large firework.
		final var activationRanks = List.of(3156, 3206, 3157);
		for (int first : List.of(14565, 14743, 14921, 15099, 15277, 15455, 15633, 15811, 15989, 16167, 21249, 22887, 24525))
		{
			for (int i = 0; i < activationRanks.size(); i++)
			{
				final int optionId = first + i;
				final var option = OptionData.getInstance().getOptions(optionId);
				final var rank = option == null ? null : option.getActiveSkill();
				if (presentationCast(rank) && rank.getId() == activationRanks.get(i) && rank.getLevel() == 1)
				{
					recordItemAudit(out, routes, "AUGMENT_PRESENTATION", optionId, rank,
						"STOCK_AUGMENT_PRESENTATION\tOptionData/Creature.doCast");
				}
			}
		}
		final var fireworks = new TreeMap<>(Map.of(6403, 2023, 6406, 2024, 6407, 2025, 13268, 2604, 13269, 2605));
		for (var entry : fireworks.entrySet())
		{
			final var rank = SkillData.getInstance().getExactSkill(entry.getValue(), 1);
			if (ItemData.getInstance().getTemplate(entry.getKey()) instanceof EtcItem item
				&& "ItemSkills".equals(item.getHandlerName()) && item.hasSkills() && presentationCast(rank)
				&& rank.getTargetType() == TargetType.SELF && rank.getItemConsumeId() == item.getId() && rank.getItemConsumeCount() == 1
				&& Arrays.stream(item.getSkills()).anyMatch(holder -> holder != null && holder.getSkill() == rank))
			{
				recordItemAudit(out, routes, "FIREWORK", item.getId(), rank,
					"STOCK_FIREWORK_PRESENTATION\tItemSkills/Creature.doCast");
			}
		}
		for (int optionId = 24955; optionId <= 24964; optionId++)
		{
			final int offset = optionId - 24955;
			final var option = OptionData.getInstance().getOptions(optionId);
			final var rank = SkillData.getInstance().getExactSkill(8416 + offset / 5, 1 + offset % 5);
			if (option != null && rank != null && option.getPassiveSkill() == rank && rank.isPassive()
				&& rank.getTargetType() == TargetType.NONE && AcademyMechanics.bindings(rank).stream()
					.allMatch(binding -> binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER))
			{
				recordItemAudit(out, routes, "REWARD_RATE_OPTION", optionId, rank,
					"STOCK_REWARD_RATE_OPTION\tOptionData/HighFive:p_item_chance");
			}
		}
		return routes;
	}

	private static boolean presentationCast(Skill rank)
	{
		return rank != null && rank.isActive() && rank.isStatic() && !rank.isContinuous() && !rank.hasNegativeEffect()
			&& rank.getAbnormalType().isNone() && (rank.getTargetType() == TargetType.NONE || rank.getTargetType() == TargetType.SELF)
			&& AcademyMechanics.bindings(rank).stream().allMatch(binding -> binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER);
	}

	private static boolean soundCrystalRank(int id)
	{
		// Theme, race, carol and special music; the stock effect lists for these exact ranks are empty.
		return id >= 2066 && id <= 2073 || id >= 2140 && id <= 2149 || id >= 2597 && id <= 2603
			|| id == 2187 || id == 2230 || id == 2272 || id == 2487 || id == 2584 || id == 2585;
	}

	private static void recordItemAudit(StringBuilder out, Map<Skill, String> routes, String kind, int source, Skill rank, String route)
	{
		routes.putIfAbsent(rank, route);
		out.append("ITEM_AUDIT_SOURCE\t").append(kind).append('\t').append(source).append('\t')
			.append(rank.getId()).append('\t').append(rank.getLevel()).append('\n');
	}

	private static Set<Integer> missingAuditedProviders(AcademySkillCurriculum curriculum, List<Skill> definitions,
		java.util.Collection<EquipmentGrant> grants)
	{
		// These ids also passed the source audit for scripted casts and producers. Stock references keep the exclusion reversible.
		final Set<Integer> missing = new HashSet<>(UNUSED_STOCK_DEFINITIONS);
		missing.addAll(List.of(4493, 6377, 6815, 6897));
		definitions.stream().map(Skill::getId).filter(AcademyCoverage068::auditedNativeSource).forEach(missing::add);
		for (var npc : NpcData.getInstance().getTemplates(template -> true))
		{
			npc.getSkills().values().stream().filter(skill -> !auditedNpcDefinition(npc, skill))
				.forEach(skill -> missing.remove(skill.getId()));
		}
		for (var item : ItemData.getInstance().getAllItems())
		{
			if (item == null) { continue; }
			if (item.getEnchant4Skill() != null) { missing.remove(item.getEnchant4Skill().getId()); }
			if (item instanceof Weapon weapon)
			{
				final var critical = weapon.getOnCriticalSkillReference();
				final var magic = weapon.getOnMagicSkillReference();
				if (critical != null) { missing.remove(critical.getSkillId()); }
				if (magic != null) { missing.remove(magic.getSkillId()); }
			}
			if (!item.hasSkills()) { continue; }
			for (var holder : item.getSkills())
			{
				if (holder != null && !auditedItemIntrinsic(holder.getSkillId(), item.getId())) { missing.remove(holder.getSkillId()); }
			}
		}
		grants.forEach(grant -> missing.remove(grant.rank().getId()));
		for (var option : OptionData.getInstance().activationOptions())
		{ option.getActivationSkills().forEach(holder -> missing.remove(holder.getSkill().getId())); }
		for (var profession : curriculum.professions())
		{ curriculum.ordinaryBook(profession.id(), profession.lastLevel()).forEach(skill -> missing.remove(skill.getId())); }
		curriculum.conditionalObjectives().forEach(source -> missing.remove(source.skill().getId()));
		for (var source : curriculum.linkedObjectives())
		{
			if (source.command() != null) { missing.remove(source.command().getId()); }
		}
		for (var parent : definitions)
		{
			for (var scope : EffectScope.values())
			{
				if (!parent.hasEffects(scope)) { continue; }
				for (var effect : parent.getEffects(scope))
				{
					for (var holder : effect.getReferencedSkills()) { missing.remove(holder.getSkillId()); }
				}
			}
		}
		return missing;
	}

	private static boolean legacyTerritorySlot(int id)
	{
		return id >= 6107 && id <= 6115 || id >= 6241 && id <= 6249 || id >= 6253 && id <= 6261;
	}

	private static boolean unusedJewelryTraits(int id)
	{
		return id >= 3362 && id <= 3399 && (id - 3362) % 6 < 3;
	}

	private static boolean auditedNpcDefinition(NpcTemplate npc, Skill skill)
	{
		final int id = npc.getId();
		return switch (skill.getId())
		{
			case 4714 -> npc.isType("Pet") && (id == 12313 || id == 12528);
			case 4715 -> npc.isType("Pet") && (id == 12311 || id == 12526);
			case 4716 -> npc.isType("Pet") && (id == 12312 || id == 12527);
			case 4921, 4922, 4923, 4924 -> id == SEPULCHER_BOSS_LABELS.get(skill.getId()) && npc.isType("Monster");
			case 4992 -> id == 35594 && npc.isType("Folk") && hasNpcParameterSkill(npc, "DDMagic", skill);
			case 5029 -> id == 25512 && npc.isType("GrandBoss");
			case 5099, 5100, 5101, 5102 -> id >= 22215 && id <= 22217 && npc.isType("Monster")
				&& hasNpcParameterSkill(npc, switch (skill.getId())
				{
					case 5099 -> "CaptureCancel_a";
					case 5100 -> "CaptureCancel_b";
					case 5101 -> "CaptureCancel_c";
					default -> "CaptureCancel_all";
				}, skill);
			case 5218 -> id == 18565 && !AcademyActors.combatNpcAvailable(id)
				|| id >= 25668 && id <= 25670 && !AcademyActors.combatNpcAvailable(id)
				|| id == 25667 && stakatoEarlierDisplay(npc, skill);
			case 5405, 5406 -> id == 29104 && AcademyActors.deferredEpicNpc(id);
			case 5407, 5408, 5409 -> id == 29105 && !AcademyActors.combatNpcAvailable(id)
				&& hasNpcParameterSkill(npc, "d_skill" + (skill.getId() - 5406), skill);
			case 5077 -> id == 30981 && npc.isType("Folk") && hasNpcParameterSkill(npc, "s_penaltyoff", skill);
			case 5457 -> (npc.isType("FortCommander") || npc.isType("Defender")) && hasNpcParameterSkill(npc, "selfheal_skill", skill);
			case 5792 -> id == 25625 && !AcademyActors.combatNpcAvailable(id) && hasNpcParameterSkill(npc, "Skill02_ID", skill);
			case 6084, 6085, 6086, 6087 -> id == 25623 + skill.getId() - 6084 && !AcademyActors.combatNpcAvailable(id);
			case 6236 -> id >= 25667 && id <= 25670 && hasNpcParameterSkill(npc, "party_recall_display", skill);
			case 6298 -> (id == 25699 || id == 25700) && AcademyActors.deferredEpicNpc(id);
			case 6644 -> id >= 29177 && id <= 29180 && npc.isType("GrandBoss");
			case 6655 -> id == 29190 && AcademyActors.deferredEpicNpc(id);
			case 6657 -> id == 29029 && !AcademyActors.combatNpcAvailable(id) && hasNpcParameterSkill(npc, "Skill_Heal", skill);
			case 6742 -> npc.isType("Folk") && id >= 18964 && id <= 18966;
			case 6907 -> (id == 25727 || id == 25732) && !AcademyActors.combatNpcAvailable(id);
			case 23169, 23170 -> npc.isType("Pet") && (skill.getId() == 23169 ? id >= 1568 && id <= 1573 : id >= 1562 && id <= 1567)
				&& hasNpcParameterSkill(npc, "step0_skill_debuff", skill);
			case 23250 -> id == 1596 && npc.isType("Folk");
			case 23318 -> id >= 1601 && id <= 1603 && npc.isType("Folk");
			case 23325, 23326 -> id == 2501;
			default -> false;
		};
	}

	private static boolean hasNpcParameterSkill(NpcTemplate npc, String name, Skill skill)
	{
		final var holder = npc.getParameters().getSkillHolder(name);
		return holder != null && holder.getSkill() == skill;
	}

	private static boolean stakatoEarlierDisplay(NpcTemplate npc, Skill rank)
	{
		final Skill first = npc.getSkills().get(4161);
		final var options = npc.getAISkills(AISkillScope.UNIVERSAL);
		return first != null && hasNpcParameterSkill(npc, "summon_display_skill", first)
			&& hasNpcParameterSkill(npc, "teleport_display_skill", rank)
			&& first.getTargetType() == TargetType.ONE && rank.getTargetType() == TargetType.ONE
			&& first.getCastRange() >= rank.getCastRange() && first.getReuseDelay() == 0
			&& first.getMpConsume() <= rank.getMpConsume() && first.getMpInitialConsume() <= rank.getMpInitialConsume()
			&& first.isMagic() == rank.isMagic() && first.isStatic() == rank.isStatic()
			&& first.isSimultaneousCast() == rank.isSimultaneousCast()
			&& options.indexOf(first) >= 0 && options.indexOf(first) < options.indexOf(rank);
	}

	private static boolean auditedNativeSource(int id)
	{
		return legacyTerritorySlot(id) || unusedJewelryTraits(id) || id >= 4290 && id <= 4310 || id == 4407
			|| id == 5613 || id == 5713 || id == 7006 || id == 7007 || id >= 6702 && id <= 6704
			|| id >= 22284 && id <= 22288 || id == 22407 || sourceFreeBattleDefinition(id) != null
			|| id == 2588 || id == 22403 || EMPTY_TEST_RANKS.contains(id) || EMPTY_LEGACY_STATUS_RANKS.contains(id)
			|| UNISSUED_ABNORMAL_DEFINITIONS.contains(id) || id == 4992 || id == 23169 || id == 23170
			|| EMPTY_PASSIVES_WITHOUT_PRODUCER.contains(id) || scriptedVisualDefinition(id) != null
			|| EMPTY_PRESENTATION_RANKS_WITHOUT_PRODUCER.contains(id) || EMPTY_PC_CAFE_ENCHANT_RANKS.contains(id)
			|| id >= 4714 && id <= 4716 || id == 5077 || id == 5109 || id == 5457 || id == 6657
			|| raidLabelDisposition(id) != null || UNISSUED_LEGACY_ITEM_PASSIVES.contains(id) || id == 22254
			|| legacyScenePresentation(id) || id == 6298 || id == 6644 || id == 6655
			|| id == 5864 || id == 5865 || id == 5974 || id >= 23176 && id <= 23178
			|| auditedIntrinsicSource(id) != null || id == 6141;
	}

	private static boolean auditedItemIntrinsic(int skill, int item)
	{
		return switch (skill)
		{
			case 2841 -> item == 14559;
			case 2910, 2911, 2912 -> item == 14820 + skill - 2910;
			case 3315 -> item == 9951 || item == 10158;
			case 3421, 3422 -> item == 10273;
			case 5538 -> item == 10316;
			case 5542 -> item == 10322;
			case 6916 -> item == 21986;
			case 8323 -> item == 14675;
			case 8326 -> item == 14774;
			case 8329 -> item == 15208;
			case 8359 -> item == 15351;
			case 8497 -> item == 17033;
			case 8510 -> item == 17050;
			case 9040 -> item == 15426;
			case 9061, 9062, 9063 -> item == 15431 + skill - 9061;
			case 9150, 9151, 9152, 9153, 9154, 9155, 9156, 9157 -> item == 17130 + skill - 9150;
			case 21006 -> item == 20018 || item == 20415;
			case 21092, 21093, 21094 -> item == 20613 + skill - 21092 || item == 20616 + skill - 21092;
			case 21152 -> item == 20789;
			case 22126 -> item == 20769;
			case 22129 -> item == 20896;
			case 23060 -> item == 20302;
			case 23234 -> item == 21152 || item == 21153;
			case 23305, 23306 -> item == 21727 || item == 21728;
			case 23307 -> item == 21729;
			default -> false;
		};
	}

	private static String auditedIntrinsicSource(int id)
	{
		return switch (id)
		{
			case 2629, 2859, 2906, 4469, 4513, 4514, 4550, 4989, 4990, 5039, 5088, 5091, 5121, 5204,
				5400, 5410, 5411, 5412, 5419, 5433, 5440, 5619, 5662, 5757, 5847, 5893, 5906, 5963, 5964, 5979,
				6037, 6045, 6089, 6128, 6198, 6374, 6375, 6465, 6466, 6623, 6646, 6647, 6673, 6696, 6858, 8465,
				10002, 23092, 23093 -> "STOCK_UNISSUED_INTRINSIC_DEFINITION\tNO_STOCK_CAST_OR_EFFECT";
			case 9000, 9001, 9002, 9003, 9007 -> "STOCK_UNISSUED_PC_CAFE_ENCHANT_RANK\tNO_STOCK_ENCHANT_ITEM_OR_COMPONENT";
			case 4339, 4546, 4549, 5089 -> "STOCK_QUEST_PRESENTATION_INTRINSIC\tQUEST_STATE_AND_REWARDS_HANDLED_SEPARATELY_FROM_CAST";
			case 4222 -> "STOCK_UNREACHABLE_NPC_CALLBACK\tVENOM_SELF_CAST_HAS_NO_PRODUCER_OR_NATIVE_SELF_COMPLETION_DISPATCH";
			case 5218 -> "STOCK_UNREACHABLE_NPC_DISPLAY\tACTIVE_STAKATO_SELECTS_4161_FIRST_AND_NAIA_PARAMETER_IS_NOT_A_CAST";
			case 5103, 5965, 5966 -> "STOCK_PACKET_PRESENTATION_INTRINSIC\tCLAN_OR_FIREWORK_MAGIC_SKILL_USE";
			case 4687, 5006, 5405, 5406, 5531, 5532, 5533, 5534, 5991 ->
				"DEFERRED_EPIC_PRESENTATION_INTRINSIC\tEXCLUSIVE_VALAKAS_FRINTEZZA_BAYLOR_BELETH_OR_TIAT";
			case 5099, 5100, 5101, 5102 -> "STOCK_UNUSED_NPC_INTRINSIC\tTYRANNOSAURUS_CAPTURE_CANCEL_UNREAD_PARAMETERS";
			case 5407, 5408, 5409 -> "STOCK_UNAVAILABLE_PRESENTATION_NPC\tCRYSTALLINE_GOLEM_29105_WITHOUT_STOCK_SPAWN";
			case 5792 -> "STOCK_UNUSED_NPC_INTRINSIC\tENIRA_25625_NOT_SPAWNED_BY_STOCK";
			case 6236 -> "STOCK_UNUSED_NPC_INTRINSIC\tSTAKATO_PARTY_RECALL_DISPLAY_UNREAD_PARAMETER";
			case 23020, 23021, 23023 -> "STOCK_CLOSED_EVENT_INTRINSIC\tLEGACY_TURKEY_OR_SAVING_SANTA_PRESENTATION";
			case 2841, 2910, 2911, 2912, 3315, 3421, 3422, 5538, 5542, 6916, 8323, 8326, 8329, 8359, 8497, 8510,
				9040, 9061, 9062, 9063, 9150, 9151, 9152, 9153, 9154, 9155, 9156, 9157, 21006, 21092, 21093, 21094,
				21152, 22126, 22129, 23060, 23234, 23305, 23306, 23307 ->
				"STOCK_ITEM_PRESENTATION_INTRINSIC\tAUDITED_ITEM_OWNER_WITHOUT_NATIVE_BATTLE_ACTION";
			case 23154 -> "STOCK_NONCOMBAT_FORM_PRESENTATION\tKADOMAS_NON_COMBAT_FIREWORK";
			case 23250, 23318, 23325, 23326 -> "STOCK_NPC_PRESENTATION_INTRINSIC\tEMPTY_PASSIVE_IN_EVENT_NPC_TEMPLATE";
			default -> null;
		};
	}

	private static boolean legacyScenePresentation(int id)
	{
		return id >= 5781 && id <= 5791 || id >= 5815 && id <= 5821 || id == 5823 || id == 5825
			|| id >= 6173 && id <= 6186 || id >= 6445 && id <= 6463;
	}

	private static String raidLabelDisposition(int id)
	{
		if (SEPULCHER_BOSS_LABELS.containsKey(id)) { return "STOCK_SEPULCHER_BOSS_LABEL\tNPC_TEMPLATE_LEVEL_NOT_A_BATTLE_MODIFIER"; }
		if (id >= 6064 && id <= 6073) { return "STOCK_UNUSED_RAID_LABEL\tNO_STOCK_NPC_OWNER"; }
		if (id >= 6084 && id <= 6087 || id == 6907) { return "STOCK_UNAVAILABLE_RAID_LABEL\tNO_STOCK_BOSS_SPAWN"; }
		return id == 5029 ? "DEFERRED_GRAND_BOSS_LABEL\tDR_CHAOS_GOLEM_25512" : null;
	}

	private static String scriptedVisualDefinition(int id)
	{
		return switch (id)
		{
			case 5090 -> "STOCK_FOLK_SCRIPT_ANIMATION\tSAILREN_CAMERA_32110";
			case 6192 -> "STOCK_FOLK_SCRIPT_ANIMATION\tSSQ_DISCIPLES_FOLK_32719";
			case 5441 -> "STOCK_PACKET_MIRROR_PRESENTATION\tCRYSTAL_CAVERNS_AND_DARK_CLOUD_MagicSkillUse";
			case 5402, 5403, 5404 -> "DEFERRED_BAYLOR_PRESENTATION\tGRAND_BOSS_PARAMETERS_AND_CRYSTAL_CAVERNS_CAMERA";
			default -> null;
		};
	}

	private static String sourceFreeBattleDefinition(int id)
	{
		if (id >= 3338 && id <= 3347) { return "STOCK_LEGACY_WEARER_LABEL\tITEM_CATEGORY_RACE_AND_PLEDGE_CONDITIONS"; }
		if (id >= 8466 && id <= 8480) { return "STOCK_LEGACY_WEAPON_LABEL\tNO_NATIVE_WEAPON_GRANT_OR_STAT_EFFECT"; }
		if (id >= 6739 && id <= 6741 || id >= 6780 && id <= 6802)
		{ return "STOCK_UNUSED_PASSIVE_PRESENTATION\tNO_NATIVE_CAST_OR_STAT_EFFECT"; }
		return switch (id)
		{
			case 6742 -> "STOCK_FOLK_PRESENTATION	ANTHARAS_SYMBOLS_NO_NATIVE_CAST_OR_STAT_EFFECT";
			case 5990 -> "STOCK_UNUSED_HEAL_DEFINITION\tNO_NATIVE_PRODUCER_OR_HP_COMPONENT";
			case 23075 -> "STOCK_UNUSED_TARGET_CANCEL_DEFINITION\tNO_SOURCE_OR_NATIVE_TARGET_CANCEL";
			case 23126, 23128 -> "STOCK_UNUSED_AGATHION_COMBAT_RANK\tACTUAL_BRACELETS_ONLY_GRANT_SEAL_DISMISS_AND_PRESENTATION";
			default -> null;
		};
	}

	private static String auditedEmptyDefinition(Skill skill)
	{
		final int id = skill.getId();
		final TargetType target = skill.getTargetType();
		if (skill.isPassive() && (id == 6644 && target == TargetType.SELF || id == 6655 && target == TargetType.NONE))
		{ return "DEFERRED_EPIC_PASSIVE_LABEL\tNPC_TEMPLATE_WITHOUT_COMBAT_COMPONENT"; }
		if (skill.isPassive() && target == TargetType.SELF && "icon.skillraid".equals(skill.getIcon()))
		{ return raidLabelDisposition(id); }
		if (id >= 4714 && id <= 4716 && skill.isPassive() && target == TargetType.SELF)
		{ return "STOCK_PET_VARIANT_DESCRIPTION\tPET_LEVEL_STATS_AND_NPC_TEMPLATE"; }
		if (!skill.isActive() || skill.isContinuous() || skill.hasNegativeEffect() || !skill.getAbnormalType().isNone()) { return null; }
		if (legacyScenePresentation(id) && (target == TargetType.SELF || target == TargetType.ONE))
		{
			return id == 5818 ? "DEFERRED_TIAT_CAST_PRESENTATION\tSEED_OF_DESTRUCTION_PHASE"
				: "STOCK_EMPTY_SCENE_PRESENTATION\tNO_NATIVE_COMBAT_COMPONENT_OR_ACTIVE_OWNER";
		}
		if (EMPTY_PRESENTATION_RANKS_WITHOUT_PRODUCER.contains(id) && (target == TargetType.ONE || target == TargetType.NONE))
		{ return "STOCK_UNUSED_PRESENTATION_CAST\tEMPTY_FIREWORK_SOUND_OR_CUTE_TRICK_WITHOUT_STOCK_PRODUCER"; }
		if (EMPTY_PC_CAFE_ENCHANT_RANKS.contains(id) && target == TargetType.NONE)
		{ return "STOCK_UNAVAILABLE_PC_CAFE_ENCHANT_DEFINITION\tNO_ITEM_SOURCE_OR_ENCHANT_COMPONENT"; }
		if (id == 22254 && target == TargetType.SELF)
		{ return "STOCK_UNUSED_LEGACY_ENCHANT_MARKER\tACTUAL_BLESSED_OLF_SCROLLS_USE_22248"; }
		return switch (id)
		{
			case 5077 -> target == TargetType.NONE ? "STOCK_UNUSED_DEATH_PENALTY_LABEL\tFOLK_30981_PARAMETER_WITHOUT_EFFECT" : null;
			case 5109 -> target == TargetType.ONE ? "NON_COMBAT_CLAN_GATE_DISPLAY\tCastleCourtMagician/CallPc.checkSummonTargetStatus" : null;
			case 5457 -> target == TargetType.NONE ? "STOCK_EMPTY_FORT_NPC_HEAL_DEFINITION\tSELFHEAL_PARAMETER_WITHOUT_HP_EFFECT" : null;
			case 6298 -> target == TargetType.ONE ? "DEFERRED_GLAKIAS_SUMMON_MARKER\tICE_QUEEN_CASTLE_COMMAND_CHANNEL_10" : null;
			case 6657 -> target == TargetType.NONE && !AcademyActors.combatNpcAvailable(29029)
				? "STOCK_UNAVAILABLE_NPC_HEAL_DEFINITION\tNO_HP_EFFECT_OR_STOCK_SPAWN_29029" : null;
			default -> null;
		};
	}

	private static String disposition(Skill skill, Set<String> itemActions, Set<String> slotRoutes, Set<Integer> unavailable)
	{
		if (slotRoutes != null)
		{ return "STOCK_SLOT_PROVIDER\t" + String.join(",", slotRoutes) + "/Skill.applyEffects/EffectList"; }
		if (AcademyMechanics.bareAbnormalSlot(skill))
		{
			if (skill.getLevel() == 1 && skill.getAbnormalType() == AbnormalType.BIG_HEAD && LEGACY_BIG_HEAD_SLOTS.contains(skill.getId()))
			{ return "STOCK_BIG_HEAD_PRESENTATION\tABNORMAL_VISUAL_EFFECT_WITHOUT_BATTLE_STAT"; }
			if (skill.getLevel() == 1 && (skill.getAbnormalType() == AbnormalType.VP_KEEP || skill.getAbnormalType() == AbnormalType.VP_UP)
				&& LEGACY_VITALITY_SLOTS.contains(skill.getId()))
			{ return "NON_COMBAT_LEGACY_VITALITY_SLOT\tNO_NATIVE_BATTLE_COMPONENT"; }
			if (unavailable.contains(skill.getId()))
			{
				if (UNISSUED_ABNORMAL_DEFINITIONS.contains(skill.getId()) && (skill.getTargetType() == TargetType.NONE
					|| skill.getId() == 5945 && skill.getTargetType() == TargetType.ONE
					|| skill.getId() == 23118 && skill.getTargetType() == TargetType.SELF))
				{ return "STOCK_UNISSUED_ABNORMAL_DEFINITION\tNO_NATIVE_APPLICATION_SOURCE_OR_EFFECT_COMPONENT"; }
				if (skill.getLevel() == 1 && skill.getId() == 4992 && skill.getTargetType() == TargetType.SELF
					&& skill.getAbnormalType() == AbnormalType.STUN)
				{ return "STOCK_UNUSED_FOLK_ABNORMAL_DEFINITION\tFOLK_35594_DDMAGIC_WITHOUT_CAST_OR_CONTROL_COMPONENT"; }
				if (skill.getLevel() == 1 && skill.getTargetType() == TargetType.NONE && (skill.getId() == 23169 || skill.getId() == 23170))
				{ return "STOCK_UNUSED_PET_ABNORMAL_DEFINITION\tTEMPLATE_PARAMETER_WITHOUT_PETDATA_COMMAND_OR_COMPONENT"; }
				if (skill.getLevel() == 1 && skill.getTargetType() == TargetType.NONE && (skill.getId() == 5864 || skill.getId() == 5865 || skill.getId() == 5974))
				{ return "DEFERRED_EPIC_STATUS_DEFINITION\tNO_AVAILABLE_STOCK_CAST_SOURCE"; }
				if (skill.getLevel() == 1 && skill.getTargetType() == TargetType.NONE && skill.getId() >= 23176 && skill.getId() <= 23178)
				{ return "STOCK_UNUSED_SOUL_STEALTH_STAGE\tNO_STOCK_TRANSITION_OR_EFFECT_COMPONENT"; }
				if (skill.getLevel() == 1 && skill.getTargetType() == TargetType.NONE && EMPTY_TEST_RANKS.contains(skill.getId()))
				{ return "STOCK_UNUSED_TEST_DEFINITION\tNO_NATIVE_SOURCE_OR_COMBAT_COMPONENT"; }
				if (skill.getLevel() == 1 && skill.getTargetType() == TargetType.NONE && EMPTY_LEGACY_STATUS_RANKS.contains(skill.getId()))
				{ return "STOCK_UNUSED_LEGACY_STATUS\tNO_NATIVE_SOURCE_OR_STAT_EFFECT"; }
				if (legacyTerritorySlot(skill.getId()) && skill.getAbnormalType() == org.l2jmobius.gameserver.model.skill.AbnormalType.EVENT_TERRITORY)
				{ return "STOCK_UNUSED_TERRITORY_EVENT_SLOT\tNO_STOCK_EVENT_PRODUCER_OR_COMBAT_MODIFIER"; }
				if (skill.getId() == 5613 || skill.getId() == 5713 || skill.getId() == 7006 || skill.getId() == 7007)
				{ return "STOCK_UNUSED_COMBAT_STATUS_DEFINITION\tNO_SOURCE_OR_STAT_EFFECT"; }
			}
			if (UNUSED_STOCK_DEFINITIONS.contains(skill.getId()) && unavailable.contains(skill.getId()) && skill.getTargetType() == TargetType.NONE)
			{ return "STOCK_UNUSED_ABNORMAL_SLOT\tNO_NATIVE_PRODUCER_OR_MODIFIER"; }
			if (skill.getId() == 6377 && skill.getTargetType() == TargetType.NONE && unavailable.contains(skill.getId()))
			{ return "STOCK_UNAVAILABLE_ABNORMAL_SLOT\tATTACK_TIME_DOWN_NO_NATIVE_PRODUCER_OR_MODIFIER"; }
			if (skill.getId() == 6103 && skill.getTargetType() == TargetType.NONE
				&& skill.getAbnormalType() == org.l2jmobius.gameserver.model.skill.AbnormalType.EVENT_WIN)
			{ return "NON_COMBAT_EVENT_COUNTER\tEVENT_WIN_NO_BATTLE_COMPONENT"; }
			if (skill.getId() == 4991 && skill.getLevel() == 1 && skill.getTargetType() == TargetType.SELF
				&& skill.getAbnormalType() == AbnormalType.ALL_SPEED_DOWN)
			{ return "NON_COMBAT_CLAN_HALL_EVENT_SLOT\tRAINBOW_SPRINGS_APPLIES_SLOT_WITHOUT_SPEED_COMPONENT"; }
			return skill.getTargetType() == TargetType.NONE ? "UNRESOLVED\tSLOT_REQUIRES_NATIVE_APPLICATION"
				: "UNRESOLVED\tSLOT_SOURCE_CONDITION_OR_TARGET";
		}
		if (skill.getId() == 3025 && skill.getLevel() >= 2 && skill.getLevel() <= 6 && skill.getTargetType() == TargetType.SELF
			&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic")))
		{ return "STOCK_UNISSUED_WEAPON_TRIGGER_RANK\tONLY_RANK_1_IN_STOCK_CRITICAL_PROC"; }
		if (AcademyQuietField068.rank(skill) && AcademyQuietField068.supplies(NpcData.getInstance().getTemplate(22754), skill))
		{ return "NATIVE_FIELD_QUIET_CAST\tATTACKABLE_AI_SELF_CAST_WINDOW_DURING_NATIVE_ROOT"; }
		if (AcademyQuietField068.rank(skill) && AcademyQuietField068.supplies(NpcData.getInstance().getTemplate(AcademyGraciaCombat068.FIRST_ZOMBIE), skill))
		{ return "NATIVE_GRACIA_QUIET_CAST\tATTACKABLE_AI_SELF_CAST_WINDOW_AFTER_SKY_CLUTCH"; }
		if ((skill.getId() == 6100 && skill.getLevel() >= 1 && skill.getLevel() <= 3 || skill.getId() == 6116 && skill.getLevel() == 1)
			&& skill.getTargetType() == TargetType.SELF && AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic")))
		{ return "STOCK_CLOSED_SEASONAL_MINIGAME\tSAVING_SANTA_CONFIG_2019_2020"; }
		if (itemActions.equals(Set.of("EnchantScrolls")))
		{ return "STOCK_ENCHANT_ITEM_SELECTION\tEnchantScrolls/RequestEnchantItem"; }
		if (itemActions.equals(Set.of("EnchantAttribute")))
		{ return "STOCK_ATTRIBUTE_ITEM_SELECTION\tEnchantAttribute/RequestExEnchantItemAttribute"; }
		if (itemActions.equals(Set.of("FishShots")))
		{ return "NON_COMBAT_FISHING_SHOT\tFishShots/Fishing"; }
		if (skill.getId() == 4275 && (skill.getLevel() == 1 || skill.getLevel() == 4 || skill.getLevel() == 5)
			&& skill.isPassive() && skill.getTargetType() == TargetType.SELF && itemActions.isEmpty()
			&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic"))
			&& NpcData.getInstance().getTemplates(template -> template.getSkills().containsValue(skill)).isEmpty())
		{ return "STOCK_UNISSUED_SACRED_WEAKNESS_RANK\tACTIVE_NPC_TEMPLATES_DECLARE_RANKS_2_AND_3"; }
		if (unavailable.contains(skill.getId()) && (skill.getLevel() == 1 || skill.getId() == 23021 && skill.getLevel() <= 3)
			&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic")
				&& binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER))
		{
			if (skill.getId() == 6141 && skill.getTargetType() == TargetType.NONE && skill.getAbnormalType() == AbnormalType.ATTACK_TIME_UP)
			{ return "STOCK_UNISSUED_INTRINSIC_DEFINITION\tSWAMP_WISH_HAS_NO_APPLICATION_OR_ATTACK_SPEED_EFFECT"; }
			final String audit = auditedIntrinsicSource(skill.getId());
			if (audit != null && skill.getAbnormalType().isNone() && !skill.hasNegativeEffect()) { return audit; }
		}
		if (skill.getLevel() == 1 && unavailable.contains(skill.getId()))
		{
			if (UNISSUED_LEGACY_ITEM_PASSIVES.contains(skill.getId()) && skill.isPassive() && skill.getTargetType() == TargetType.NONE
				&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic")))
			{ return "STOCK_UNISSUED_LEGACY_ITEM_PASSIVE\tNO_ITEM_OR_OTHER_STOCK_PROVIDER"; }
			if (EMPTY_PASSIVES_WITHOUT_PRODUCER.contains(skill.getId()) && skill.isPassive()
				&& (skill.getTargetType() == TargetType.NONE || skill.getTargetType() == TargetType.SELF))
			{ return "STOCK_EMPTY_PASSIVE_WITHOUT_PRODUCER\tNO_STOCK_BOOK_ITEM_NPC_OPTION_LINK_OR_SCRIPT"; }
			final String visual = scriptedVisualDefinition(skill.getId());
			if (visual != null && skill.isActive() && !skill.isContinuous() && !skill.hasNegativeEffect() && skill.getAbnormalType().isNone())
			{ return visual; }
			final String audited = auditedEmptyDefinition(skill);
			if (audited != null && AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic")))
			{ return audited; }
		}
		final String sourceFree = unavailable.contains(skill.getId()) && skill.getTargetType() == TargetType.NONE
			? sourceFreeBattleDefinition(skill.getId()) : null;
		final String emptyDefinition = switch (skill.getId())
		{
			case 2587 -> skill.getLevel() == 1 && itemActions.equals(Set.of("TeleportBookmark"))
				? "NON_COMBAT_BOOKMARK_SLOTS\tTeleportBookmark/Player.setBookmarkSlot" : "";
			case 2588 -> skill.getLevel() == 1 && unavailable.contains(skill.getId()) && skill.getTargetType() == TargetType.NONE
				? "NON_COMBAT_BOOKMARK_TRAVEL\tRequestTeleportBookMark/Player.teleportBookmarkCondition" : "";
			case 2610 -> skill.getLevel() == 1 && itemActions.equals(Set.of("ItemSkills")) && skill.getTargetType() == TargetType.NONE
				? "NON_COMBAT_BOOKMARK_PLACEHOLDER\tEVENT_SPELLBOOK_NO_NATIVE_BATTLE_EFFECT" : "";
			case 22403 -> skill.getLevel() == 1 && skill.isPassive() && unavailable.contains(skill.getId())
				? "NON_COMBAT_INSTANCE_ACCESS_DEFINITION\tEMPTY_PASSIVE_WITHOUT_STOCK_SOURCE" : "";
			case 940, 941, 942, 943, 944, 965, 966 -> skill.getLevel() == 1 && skill.isActive() && !skill.hasNegativeEffect()
				? "STOCK_FORM_MOTION\tTransformData/MagicSkillUse" : "";
			case 1316, 1317, 1318, 1319 -> skill.getLevel() == 1 && skill.isPassive()
				? "NON_COMBAT_FISHING_DEFINITION\tReeling/Pumping/EXPERTISE_1315" : "";
			case 4267, 4268, 4269 -> skill.getLevel() == 1 && skill.isPassive()
				? "STOCK_UNUSED_LEGACY_INDICATOR\tCURRENT_GRADE_PENALTIES_6209_6213_AND_NATIVE_ZONE_LOGIC" : "";
			case 4497, 4498, 4499, 4500, 4501, 4502, 4503, 4504, 4505, 4506, 4507, 4508, 4509, 4510, 4511, 4512 ->
				skill.getLevel() == 1 && skill.isPassive() ? "STOCK_CHEST_LABEL\tACTUAL_LEVEL_FROM_NPC_TEMPLATE" : "";
			case 2254, 2255, 2256, 2257, 2258, 2259 -> skill.getLevel() < 3 && skill.getTargetType() == TargetType.NONE
				? "STOCK_UNUSED_ELEMENT_SHARD_RANK\tGM_SHOP_SHARD_LINKS_ONLY_RANK_3" : "";
			case 165 -> "NON_COMBAT_TRADE_DEFINITION\tMERCHANT_DISCOUNT_DESCRIPTION";
			case 4271 -> "STOCK_RESOURCE_DISPLAY\tPlayer.increaseCharges/EtcStatusUpdate";
			case 5446 -> "STOCK_RESOURCE_DISPLAY\tPlayer.increaseSouls/EtcStatusUpdate";
			case 512 -> "STOCK_UNUSED_RESOURCE_DEFINITION\tNO_ACQUISITION_OR_REAGENT_OUTPUT";
			case 3206 -> skill.getLevel() > 1 ? "STOCK_AUGMENT_PRESENTATION_WITHOUT_SOURCE\tNO_NATIVE_OPTION_RANK" : "";
			case 4494 -> "STOCK_NPC_REWARD_MARKER\tNPC_TEMPLATE/RAID_REWARDS";
			case 4449 -> "STOCK_NPC_RESIST_DESCRIPTION\tNO_NATIVE_TWO_HANDED_RESIST_COMPONENT";
			case 4009, 4010, 4011, 4012, 4279, 4280, 4281, 4282 ->
				"STOCK_ELEMENT_DESCRIPTION_ONLY\tNpcData/NpcTemplate/NO_PASSIVE_MODIFIER";
			case 4428 -> "STOCK_TWO_HANDED_DESCRIPTION_ONLY\tNO_PASSIVE_MODIFIER";
			case 4290, 4291, 4292, 4293, 4294, 4295, 4296, 4297, 4298, 4299, 4300, 4301, 4302 ->
				unavailable.contains(skill.getId()) ? "STOCK_LEGACY_RACE_LABEL\tNpcData/ConditionTargetRace" : "";
			case 4303, 4304, 4305, 4306, 4307, 4308, 4309, 4310 ->
				unavailable.contains(skill.getId()) ? "STOCK_UNUSED_MANOR_YIELD_TAG\tAttackable.setSeeded/CROP_COUNT_ONLY" : "";
			case 4407 -> unavailable.contains(skill.getId()) ? "STOCK_UNUSED_NPC_STAT_LABEL\tBASE_HP_AND_ACTIVE_4408_INSTEAD" : "";
			case 6702, 6703, 6704 -> unavailable.contains(skill.getId()) ? "STOCK_UNUSED_CHEERS_PASSIVE\tNO_COMBAT_PROVIDER" : "";
			case 22284, 22285, 22286, 22287, 22288, 22407 ->
				unavailable.contains(skill.getId()) ? "NON_COMBAT_UNUSED_PC_CAFE_DEFINITION\tVITALITY_REWARD_WITHOUT_STOCK_SOURCE" : "";
			case 4628 -> "STOCK_NPC_CAST_PRESENTATION\tNPC_TEMPLATE/MYSTERIOUS_AURA";
			case 5007 -> "DEFERRED_EPIC_ANIMATION\tLastImperialTomb.playRandomSong/MagicSkillUse/EFFECT_5008";
			case 6234 -> "STOCK_NPC_CAST_PRESENTATION\tFrightenedRagnaOrc/ADENA_FIREWORK";
			case 6815, 6897 -> skill.isPassive() && skill.getTargetType() == TargetType.NONE && unavailable.contains(skill.getId())
				? "STOCK_UNUSED_NPC_PASSIVE\tNO_STOCK_PRODUCER_OR_EFFECT" : "";
			case 6838 -> skill.getLevel() == 1 && skill.isPassive() && skill.getTargetType() == TargetType.NONE
				? "STOCK_EMPTY_RAID_PASSIVE\tSHADOW_SUMMONER_REINFORCES_VIA_6835" : "";
			case 6841 -> skill.getLevel() == 1 && skill.isPassive() && skill.getTargetType() == TargetType.NONE
				? "STOCK_EMPTY_RAID_PASSIVE\tSPIKE_SLASHER_NO_SUBORDINATE_CALLBACK" : "";
			case 4697 -> skill.getLevel() == 9 ? "STOCK_NPC_CAST_UNAVAILABLE\tFourSepulchers/VICTIM_CORE_AI_DISABLED"
				: "STOCK_NPC_CAST_UNAVAILABLE\tNO_ACTIVE_NPC_SOURCE";
			case 23236, 23251, 23252 -> "STOCK_INACTIVE_AGATHION_PRESENTATION\tEQUIPPED_EMPTY_PASSIVE";
			case 22269, 22353 -> "STOCK_EMPTY_CONCENTRATION\tNO_NATIVE_CAST_INTERRUPTION_MODIFIER";
			case 22277 -> skill.getLevel() == 1 && skill.isPassive() && skill.getTargetType() == TargetType.NONE
				&& itemActions.equals(Set.of("ItemSkills")) && ItemData.getInstance().getTemplate(21753) instanceof EtcItem box
				&& "ItemSkills".equals(box.getHandlerName()) && box.hasSkills()
				&& Arrays.stream(box.getSkills()).anyMatch(holder -> holder != null && holder.getSkill() == skill)
				? "STOCK_EMPTY_REWARD_BOX_RANK\tPABLOS_BOX_21753_NO_NATIVE_REWARD_OR_BATTLE_EFFECT" : "";
			case 22314, 22315, 22316, 22317, 22318, 22319 ->
				"NON_COMBAT_REWARD_PLACE_DEFINITION\tNO_ITEM_OR_BATTLE_EFFECT";
			case 23313, 23314, 23315, 23316, 23317 ->
				"STOCK_EMPTY_CONTROL_RESISTANCE\tNO_NATIVE_TRAIT_OR_IMMUNITY_MODIFIER";
			default ->
			{
				final int id = skill.getId();
				if (skill.getLevel() == 1 && skill.getTargetType() == TargetType.NONE
					&& INSTANCE_ACCESS_RANKS.contains(id) && itemActions.equals(Set.of("ItemSkills")))
				{ yield "NON_COMBAT_INSTANCE_ACCESS_DEFINITION\tEXTRA_INSTANCE_ADMISSION_NO_BATTLE_EFFECT"; }
				if (!unavailable.contains(id)) { yield ""; }
				if (skill.getLevel() == 1 && EMPTY_TEST_RANKS.contains(id))
				{ yield "STOCK_UNUSED_TEST_DEFINITION\tNO_NATIVE_SOURCE_OR_COMBAT_COMPONENT"; }
				if (sourceFree != null) { yield sourceFree; }
				if (unusedJewelryTraits(id)) { yield "STOCK_UNUSED_JEWELRY_TRAIT_DEFINITION\tNO_EQUIPMENT_SOURCE_OR_ATTACK_TRAIT"; }
				yield UNUSED_STOCK_DEFINITIONS.contains(id) ? "STOCK_UNUSED_EMPTY_DEFINITION\tNO_NATIVE_PRODUCER_OR_EFFECT" : "";
			}
		};
		if (!emptyDefinition.isEmpty() && AcademyMechanics.bindings(skill).stream().allMatch(binding -> binding.handler().equals("Intrinsic")
			&& binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER)) { return emptyDefinition; }
		return switch (skill.getId())
		{
			case 391 -> "COMMAND_CHANNEL_ADMISSION\tCommandChannelInvitationService";
			case 629 -> "EVENT_TREASURE_SEARCH\tRabbits";
			case 2240, 2241, 2242, 2243 -> "EVENT_CONTEXT_REQUIRED\tRainbowSpringsChateau.onSkillSee";
			case 2630 -> "QUEST_COLLECTION_PRESENTATION\tQ10274_CollectingInTheAir.onSkillSee";
			case 7000 -> "QUEST_PRESENTATION\tQ00120_PavelsLastResearch";
			case 932 -> "GRACIA_COLLECTION\tStarStones";
			case 5780 -> "GRACIA_AGATHION_COLLECTION\tEnergySeeds.onSkillSee";
			case 3006 -> "STOCK_SET_PRESENTATION\tArmorSetData/Inventory/ArmorSetListener";
			case 3511 -> "DIRECT_STOCK_SET_STATS\tArmorSetData/Inventory/ArmorSet";
			case 5748 -> skill.getLevel() == 1 ? "UNRESOLVED\tPET_COMMAND_HAS_NO_NATIVE_DAMAGE_COMPONENT"
				: "UNRESOLVED\tNO_CONFIRMED_PET_RANK_ACQUISITION_OR_NATIVE_DAMAGE_COMPONENT";
			case 3025 -> skill.getLevel() == 1 ? "STOCK_WEAPON_PROC_WITHOUT_CAST_HP_DEBIT\tWeapon.castOnCriticalSkill/Skill.activateSkill"
				: "UNRESOLVED\t-";
			default -> "UNRESOLVED\t-";
		};
	}

	/** Compile the seed stream with each axis entitled to a slot before revisiting an axis. */
	static AcademyCurriculumObjectives.Plan adaptivePlan(String cover, Limits limits, Set<String> closed,
		Map<String, Long> attempts, Map<String, AcademyContinuation.State> continuation)
	{
		if (!limits.coverage()) { throw new IllegalArgumentException("ACADEMY_068_LIMITS_MODE"); }
		final var axes = new LinkedHashMap<String, ArrayList<String>>();
		final var fixtures = new TreeMap<String, Recipe>();
		final var base = new LinkedHashSet<String>();
		final var transfers = new LinkedHashSet<AcademyObjectivePlan.Objective>();
		final var incompatible = new LinkedHashMap<String, String>();
		cover.lines().filter(line -> line.startsWith("SCENE\t")).forEach(line ->
		{
			final String[] row = line.split("\t", 3);
			if (row.length != 3) { throw new IllegalArgumentException("ACADEMY_068_COVERAGE_ROW"); }
			final var source = Job.decode(row[2]);
			final var recipe = source.recipe();
			if (unavailableStockItem(source) != 0) { return; }
			if (recipe.setup() != null && recipe.setup().npcs().stream().anyMatch(npc -> !AcademyActors.combatNpcAvailable(npc.id())))
			{ return; }
			if ((row[1].startsWith("END_") || row[1].startsWith("REVIVAL_") || row[1].startsWith("RAID_REINFORCEMENT_") || row[1].startsWith("RAID_RECOVERY_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("FIELD_LURE_") || row[1].startsWith("FIELD_SUPPORT_") || row[1].startsWith("FIELD_KILL_REWARD_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("FIELD_MORALE_") || row[1].equals("RAID_PAIR_REGROUP") || row[1].equals("RAID_PAIR_RECOVERY"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("MAGIC_RESISTANCE_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("FIELD_SOCIAL_PULL_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].equals("GROUND_HERB_PICKUP") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].equals("FIELD_MAGUEN_PLASMA") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].equals("FIELD_FEEDING_SHIELD") && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].equals("EQUIPPED_ESCAPE") || row[1].equals("CHEST_UNLOCK") || row[1].equals("DOOR_UNLOCK")
				|| row[1].equals("ZONE_OVERLAP") || row[1].equals("TREYKAN_RITUAL") || row[1].equals("GUSTAV_SELF_CAST_WINDOW")
				|| row[1].equals("PAGAN_NAMED_DOOR_KEY") || row[1].equals("MONASTERY_NAMED_DOOR_KEY") || row[1].equals("PAILAKA_NAMED_DOOR_KEY")
				|| row[1].equals("CRYSTAL_NAMED_DOOR_KEY") || row[1].equals("DISCIPLES_NAMED_DOOR_KEY")
				|| row[1].equals("EINHASAD_STRIKE_AFTER_DOOR") || row[1].equals("PAILAKA_DRAGON_ANGER") || row[1].equals("PAILAKA_LATANA_OPENING")
				|| row[1].equals("PAILAKA_POWDER_KEG") || row[1].equals("CHAMBER_TREASURE_PHASE") || row[1].equals("CHAMBER_TREASURE_SPACING"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("RAID_PERIODIC_WAVE") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("RAID_ATTACK_SPEED_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].equals("RAID_VICTORY_ZONE") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NAIA_SPORE_ZONE_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("SEPULCHER_HAZARD_") || row[1].equals(AcademySepulcherHazard068.HEALING_RESPONSE))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NPC_CORPSE_SUMMON_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NPC_MONASTERY_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NPC_DRAGON_VALLEY_RAID_CAST_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NPC_ESCALATING_BLEED_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("NPC_COMBAT_WINDOW_") || row[1].equals("NPC_QUIET_FIELD_CAST"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("GRACIA_FLIGHT_") || row[1].equals("GRACIA_CONTROL_WINDOW") || row[1].equals(AcademyGraciaPvp068.AXIS))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].equals(AcademyVenomRaid068.AXIS) && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("GROUND_MOUNT_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NPC_ALLY_HEAL_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("NPC_ACTION_SEAL_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("NPC_RECEIVED_COUNTER_") || row[1].startsWith("NPC_PUTREFACTION_") || row[1].startsWith("BEAST_TRAINING_")
				|| row[1].startsWith("LEGEND_ORC_FOCUS_") || row[1].startsWith("PAILAKA_CASTLE_") || row[1].startsWith("BEAST_SPICE_")
				|| row[1].startsWith("ZONE_EFFICACY_") || row[1].startsWith("ZONE_HAZARD_") || row[1].startsWith("ZONE_SUPPORT_")
				|| row[1].startsWith("SILENOS_SPEAR_") || row[1].startsWith("DESERT_HEAT_") || row[1].startsWith("SWAMP_NPC_ZONE_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("ACCESSORY_COMBAT_") || row[1].startsWith("ACCESSORY_RECOVERY_") || row[1].startsWith("MASK_COMBAT_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("SUMMON_OWNER_THREAT_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("RESTORED_NPC_STRIKE_") || row[1].startsWith("RESTORED_NPC_CONTROL_CHAIN_")
				|| row[1].startsWith("NPC_ARMOR_PIERCING_") || row[1].startsWith("NPC_AREA_CHANNEL_") || row[1].startsWith("NPC_ATTACK_STATUS_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("NPC_SUSTAIN_AURA_") || row[1].startsWith("NPC_GOLEM_AREA_") || row[1].startsWith("NPC_STAT_PRESSURE_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("NPC_CORPSE_AREA_") || row[1].startsWith("NPC_OBLIVION_")) && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("STOCK_DEFENCE_HEAL_") || row[1].startsWith("STOCK_ELEMENT_SCROLL_") || row[1].startsWith("SEED_CONSUMABLE_")
				|| row[1].startsWith("NAIA_SELF_DESTRUCT_") || row[1].startsWith("SEED_CURE_") || row[1].startsWith("SEED_WORM_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			final var cast = recipe.setup() == null ? null : recipe.setup().npcCast();
			if (cast != null && AcademyNpcScenario068.UNDYING_AREA_RANKS.contains(cast.id())
				&& (row[1].startsWith("NPC_UNDYING_AREA_") || cast.rank() == 2) && limits.seconds() < recipe.durationSeconds()) { return; }
			if ((row[1].startsWith("RESTORED_AGATHION_") || row[1].startsWith("AGATHION_OUTSIDER_"))
				&& limits.seconds() < recipe.durationSeconds()) { return; }
			if (row[1].startsWith("RECEIVED_CONDITION_") && limits.seconds() < recipe.durationSeconds()) { return; }
			if (!limits.arenas().contains(recipe.arena()) || !limits.loadouts().contains(recipe.loadout()))
			{ throw new IllegalArgumentException("ACADEMY_068_COVERAGE_LIMITS"); }
			final String pin = Job.fixturePin(recipe);
			final boolean transfer = row[1].startsWith("RAID_TRANSFER_") || row[1].startsWith("FARM_TRANSFER_");
			final String id = transfer ? source.objectiveId()
				: source.objectiveId().isEmpty() ? fixtureObjective(recipe, pin) : source.objectiveId() + "^" + pin;
			final var objective = AcademyObjectivePlan.decode(id);
			if (!objective.matchesFixture(recipe) || !objective.fixturePin(source.phase()).equals(pin)
				|| transfer && (objective.blindFixturePin().isEmpty() || source.phase() != Phase.FIT && source.phase() != Phase.BLIND_CHOICE))
			{
				incompatible.putIfAbsent(row[1], source.index() + ":" + id + ":" + (recipe.setup() == null ? "legacy" : recipe.setup().encounter()));
				return;
			}
			fixtures.putIfAbsent(pin, recipe);
			if (transfer)
			{
				transfers.add(objective);
				if (source.phase().blind()) { return; }
			}
			if (!base.add(id)) { throw new IllegalArgumentException("ACADEMY_068_DUPLICATE_OBJECTIVE"); }
			axes.computeIfAbsent(row[1], ignored -> new ArrayList<>()).add(id);
		});
		if (!incompatible.isEmpty()) { throw new IllegalArgumentException("ACADEMY_068_COVERAGE_OBJECTIVE " + incompatible); }
		for (var objective : transfers)
		{
			final var fit = fixtures.get(objective.fixturePin());
			final var blind = fixtures.get(objective.blindFixturePin());
			if (!base.contains(objective.id()) || fit == null || blind == null || !objective.matchesTransfer(fit, blind))
			{ throw new IllegalArgumentException("ACADEMY_068_COVERAGE_ENCOUNTER_TRANSFER"); }
		}
		if (base.isEmpty()) { throw new IllegalArgumentException("ACADEMY_068_COVERAGE_EMPTY"); }
		final var found = new LinkedHashSet<>(base);
		for (String id : new java.util.TreeSet<>(continuation.keySet()))
		{
			final int selector = id.indexOf('~');
			if (selector < 0 || !id.startsWith("n") || !AcademyObjectivePlan.supported(id, true)) { continue; }
			final String driver = "n-1" + id.substring(id.indexOf('_'), selector);
			if (base.contains(driver)) { found.add(id); }
		}
		final var excluded = new java.util.HashSet<>(closed);
		excluded.retainAll(found);
		final var ordered = new LinkedHashSet<String>();
		found.stream().filter(continuation::containsKey)
			.sorted(Comparator.<String>comparingInt(id -> continuation.get(id).phase().ordinal()).reversed().thenComparing(Comparator.naturalOrder()))
			.forEach(id ->
			{
				if (continuation.get(id).terminal()) { excluded.add(id); }
				else { ordered.add(id); }
			});
		final var queues = new ArrayDeque<ArrayDeque<String>>();
		for (var ids : axes.values())
		{
			ids.sort(Comparator.comparingLong(id -> attempts.getOrDefault(id, 0L)));
			queues.add(new ArrayDeque<>(ids));
		}
		while (!queues.isEmpty())
		{
			final var axis = queues.removeFirst();
			while (!axis.isEmpty() && (ordered.contains(axis.getFirst()) || excluded.contains(axis.getFirst()))) { axis.removeFirst(); }
			if (!axis.isEmpty()) { ordered.add(axis.removeFirst()); }
			if (!axis.isEmpty()) { queues.addLast(axis); }
		}
		ordered.addAll(found);
		final int window = Math.min(limits.strata(), limits.episodes() / 2);
		return new AcademyCurriculumObjectives.Plan(List.copyOf(ordered), ordered.stream().filter(id -> !excluded.contains(id)).limit(window).toList(),
			true, Set.copyOf(excluded), Map.copyOf(fixtures));
	}

	private static String fixtureObjective(Recipe recipe, String pin)
	{
		final var setup = recipe.setup();
		final var gear = setup.left().getFirst().gear();
		final int clazz = recipe.leftClasses()[0];
		final WeaponType weapon = gear == null ? AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz))
			: gear.pieces().stream().map(piece -> ItemData.getInstance().getTemplate(piece.id()))
				.filter(Weapon.class::isInstance).map(item -> ((Weapon) item).getItemType()).findFirst().orElse(WeaponType.NONE);
		final char domain = setup.right().isEmpty() ? switch (setup.encounter())
		{
			case "blue" -> 'b';
			case "red" -> 'r';
			case "raid:stock" -> 't';
			default -> 'o';
		} : 'p';
		return AcademyObjectivePlan.id("n-1", clazz, recipe.level(), recipe.level(), 0, 0, 0, 0, weapon.isRanged() ? 300 : 22, weapon)
			+ "@" + domain + setup.left().size() + (setup.right().size() + setup.npcs().size()) + "^" + pin;
	}

	private Recipe gearScene(int clazz, Gear gear, int index)
	{
		return recipe(new int[] { clazz }, List.of(new Actor(85, "ordinary", gear)), new int[0], List.of(), List.of(near(81)), 68100L + index);
	}

	static List<Npc> bossRoster(NpcTemplate boss)
	{
		final var members = boss.getParameters().getMinionList("Privates").stream().sorted(Comparator.comparingInt(MinionHolder::getId)).toList();
		if (boss.getLevel() < 1 || members.stream().mapToInt(MinionHolder::getCount).sum() >= 9) { return List.of(); }
		final var roster = new ArrayList<Npc>();
		roster.add(new Npc(boss.getId(), boss.getLevel()));
		for (var member : members)
		{
			final var template = NpcData.getInstance().getTemplate(member.getId());
			if (template == null || template.getLevel() <= 0) { return List.of(); }
			for (int i = 0; i < member.getCount(); i++) { roster.add(new Npc(template.getId(), template.getLevel())); }
		}
		return List.copyOf(roster);
	}

	private static List<Supply> ammunition(Weapon weapon)
	{
		if (weapon.getItemType() != WeaponType.BOW && weapon.getItemType() != WeaponType.CROSSBOW) { return List.of(); }
		final var type = weapon.getItemType() == WeaponType.BOW ? EtcItemType.ARROW : EtcItemType.BOLT;
		return ItemData.getInstance().getAllEtcItems().stream()
			.filter(item -> item.getItemType() == type && weapon.getCrystalTypePlus() == item.getCrystalTypePlus())
			.min(Comparator.comparingInt(ItemTemplate::getId)).map(item -> List.of(new Supply(item.getId(), 24))).orElse(List.of());
	}

	private static List<Piece> setPieces(ItemTemplate chest, List<ItemTemplate> equipment)
	{
		final var set = ArmorSetData.getInstance().getSet(chest.getId());
		final int[] ids = new int[4];
		final var slots = List.of(BodyPart.LEGS, BodyPart.HEAD, BodyPart.GLOVES, BodyPart.FEET);
		final var result = new ArrayList<Piece>();
		result.add(new Piece(chest.getId(), 0));
		for (int i = 0; i < slots.size(); i++)
		{
			final var slot = slots.get(i);
			if (slot == BodyPart.LEGS && chest.getBodyPart() == BodyPart.FULL_ARMOR) { continue; }
			ids[i] = equipment.stream().filter(item -> item.getBodyPart() == slot && set.containItem(slot.getPaperdollSlot(), item.getId()))
				.mapToInt(ItemTemplate::getId).findFirst().orElse(0);
			if (ids[i] != 0) { result.add(new Piece(ids[i], 0)); }
		}
		return set.containAll(chest.getId(), ids[0], ids[1], ids[2], ids[3]) ? List.copyOf(result) : List.of();
	}

	private static void add(StringBuilder out, String axis, int index, Recipe recipe)
	{
		add(out, axis, new Job(index, 0, 0, false, recipe));
	}

	static int unavailableStockItem(Job seed)
	{
		final int prepared = AcademyEquipment066.unavailableStockItem(seed.recipe().setup());
		if (prepared != 0 || seed.objectiveId().indexOf('+') < 0) { return prepared; }
		final int item = AcademyObjectivePlan.decode(seed.objectiveId()).itemId();
		return AcademyEquipment066.unavailableStockItemSource(item).isEmpty() ? 0 : item;
	}

	private static void add(StringBuilder out, String axis, Job seed)
	{
		final var setup = seed.recipe().setup();
		final int unavailableItem = unavailableStockItem(seed);
		if (unavailableItem != 0)
		{
			out.append("RETIRED_UNAVAILABLE_STOCK_ITEM_SLOT\t").append(seed.index()).append('\t').append(axis).append('\t')
				.append(unavailableItem).append('\t').append(AcademyEquipment066.unavailableStockItemSource(unavailableItem)).append('\n');
			return;
		}
		final int prepared = setup == null ? 0 : setup.statuses().stream().mapToInt(Status::itemId)
			.filter(AcademyGroundHerb068::groundItem).findFirst().orElse(0);
		final int action = seed.objectiveId().indexOf('+') < 0 ? 0 : AcademyObjectivePlan.decode(seed.objectiveId()).itemId();
		if (prepared != 0 || AcademyGroundHerb068.groundItem(action))
		{
			out.append("RETIRED_GROUND_HERB_SLOT\t").append(seed.index()).append('\t').append(axis).append('\t')
				.append(prepared == 0 ? action : prepared).append("\tREQUIRES_GROUND_PICKUP\n");
			return;
		}
		if (setup != null)
		{
			final var unavailable = setup.npcs().stream().filter(npc -> AcademyActors.unavailableNpcSources().containsKey(npc.id())).findFirst();
			if (unavailable.isPresent())
			{
				final int id = unavailable.get().id();
				out.append("RETIRED_UNAVAILABLE_NPC_SLOT\t").append(seed.index()).append('\t').append(axis).append('\t')
					.append(id).append('\t').append(AcademyActors.unavailableNpcSources().get(id)).append('\n');
				return;
			}
			final var deferred = setup.npcs().stream().filter(npc -> AcademyActors.deferredEpicNpc(npc.id())).findFirst();
			if (deferred.isPresent())
			{
				final int id = deferred.get().id();
				if (AcademyActors.lastImperialTombNpc(id))
				{
					out.append("RETIRED_LAST_IMPERIAL_TOMB_SLOT\t").append(seed.index()).append('\t').append(axis).append('\t').append(id).append('\n');
				}
				else
				{
					out.append("RETIRED_EPIC_ENCOUNTER_SLOT\t").append(seed.index()).append('\t').append(axis).append('\t')
						.append(id).append('\t').append(AcademyActors.epicEncounterScope(id)).append('\n');
				}
				return;
			}
		}
		final String encoded = seed.encode();
		if (!Job.decode(encoded).encode().equals(encoded)) { throw new IllegalStateException("ACADEMY_068_COVERAGE_CODEC"); }
		out.append("SCENE\t").append(axis).append('\t').append(encoded).append('\n');
	}
}
