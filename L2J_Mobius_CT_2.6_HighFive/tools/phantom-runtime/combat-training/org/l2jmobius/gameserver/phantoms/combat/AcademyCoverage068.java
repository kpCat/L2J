package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.config.custom.ChampionSelectionPolicy;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionHolder;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Gear;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Shot;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Supply;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;

/** Finite exact encounter seeds. Each mandatory crossing is generated on its own, with no full product of axes. */
final class AcademyCoverage068
{
	private static final int[] DELTAS = { -20, -10, -5, -4, -2, -1, 0, 1, 2, 4, 5, 10, 20 };
	// Fighter, mage, archer, tank, healer, warcryer, dancer, summoner, dagger.
	private static final int[] HIGH_ROSTER = { 88, 94, 92, 90, 97, 116, 107, 96, 93 };
	private final List<Npc> npcs;
	private final TreeMap<Integer, Npc> npcLevels = new TreeMap<>();
	private final String arena;

	AcademyCoverage068(String arena)
	{
		this.arena = arena;
		npcs = AcademyActors.ordinaryTemplates().stream().map(template -> new Npc(template.getId(), template.getLevel())).toList();
		npcs.forEach(npc -> npcLevels.putIfAbsent(npc.level(), npc));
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
			.append("GAP_FIELDS\tskill\trank\tordinal\thandler\tstate\tstock_owner\n");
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
		for (var npc : npcs)
		{
			add(out, "ORDINARY_NPC_TEMPLATE", index, recipe(new int[] { 0 }, List.of(new Actor(Math.clamp(npc.level(), 1, 85), "ordinary")),
				new int[0], List.of(), List.of(npc), 68100L + index));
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
			for (var npc : eligible)
			{
				add(out, red ? "RED_CHAMPION" : "BLUE_CHAMPION", index,
					recipe(new int[] { 0 }, List.of(new Actor(Math.clamp(npc.level(), 1, 85), "ordinary")),
						new int[0], List.of(), List.of(npc), 68100L + index, profile));
				index++;
			}
			out.append("CHAMPION_APPLICABILITY\t").append(profile).append('\t').append(eligible.size()).append('\n');
		}
		for (String type : List.of("RaidBoss", "GrandBoss"))
		{
			final var bosses = NpcData.getInstance().getTemplates(t -> t.isType(type) && t.isTargetable() && !t.isUndying() && !t.isFlying())
				.stream().sorted(Comparator.comparingInt(NpcTemplate::getId)).toList();
			for (var boss : bosses)
			{
				final var roster = bossRoster(boss);
				if (roster.isEmpty())
				{
					out.append("BOSS_REFUSAL\t").append(boss.getId()).append('\t').append(type).append("\tROSTER_NOT_PRIVATE_1_TO_9\n");
					continue;
				}
				final boolean epic = type.equals("GrandBoss");
				add(out, epic ? "EPIC_BODY_ONLY" : "RAID_BODY_AND_MINIONS", index,
					recipe(HIGH_ROSTER, actors(9, 0), new int[0], List.of(), roster, 68100L + index, epic ? "raid:epic-body" : "raid:stock"));
				index++;
			}
		}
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
			out.append("GEAR_CANDIDATE\t").append(item.getId()).append('\t').append(item.getCrystalType())
				.append('\t').append(item.getItemType()).append('\t').append(sets.isArmorSet(item.getId()))
				.append("\tNATIVE_ADMISSION_REQUIRED\n");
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
		SkillData.getInstance().getLoadedDefinitions().stream()
			.sorted(Comparator.comparingInt(org.l2jmobius.gameserver.model.skill.Skill::getId).thenComparingInt(org.l2jmobius.gameserver.model.skill.Skill::getLevel))
			.forEach(skill -> AcademyMechanics.bindings(skill).stream().filter(binding -> binding.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER)
				.forEach(binding -> out.append("GAP\t").append(skill.getId()).append('\t').append(skill.getLevel()).append('\t')
					.append(binding.ordinal()).append('\t').append(binding.handler()).append('\t')
					.append(disposition(skill.getId(), skill.getLevel())).append('\n')));
		out.append("STATUS_STATE\t5760\tSEED_OF_CRITICAL\tEffectList\tConditionPlayerCheckAbnormal\n")
			.append("STATUS_STATE\t5397\tMAGICAL_STANCE\tEffectList\tSkillChannelizer\n");
		out.append("SUMMARY\tprofessions\t").append(curriculum.professions().size()).append("\tpairs\t").append(pairs)
			.append("\tpve_shapes\t81\tpvp_shapes\t81\tordinary_npc_templates\t").append(npcs.size())
			.append("\texact_seed_rows\t").append(index).append('\n');
		return out.toString();
	}

	private static String disposition(int id, int level)
	{
		return switch (id)
		{
			case 391 -> "COMMAND_CHANNEL_ADMISSION\tCommandChannelInvitationService";
			case 629 -> "EVENT_TREASURE_SEARCH\tRabbits";
			case 932 -> "GRACIA_COLLECTION\tStarStones";
			case 3511 -> "DIRECT_STOCK_SET_STATS\tArmorSetData/Inventory/ArmorSet";
			case 3025 -> level == 1 ? "STOCK_WEAPON_PROC_WITHOUT_CAST_HP_DEBIT\tWeapon.castOnCriticalSkill/Skill.activateSkill"
				: "UNRESOLVED\t-";
			default -> "UNRESOLVED\t-";
		};
	}

	private Recipe gearScene(int clazz, Gear gear, int index)
	{
		return recipe(new int[] { clazz }, List.of(new Actor(85, "ordinary", gear)), new int[0], List.of(), List.of(near(81)), 68100L + index);
	}

	private static List<Npc> bossRoster(NpcTemplate boss)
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
		final String encoded = new Job(index, 0, 0, false, recipe).encode();
		if (!Job.decode(encoded).encode().equals(encoded)) { throw new IllegalStateException("ACADEMY_068_COVERAGE_CODEC"); }
		out.append("SCENE\t").append(axis).append('\t').append(encoded).append('\n');
	}
}
