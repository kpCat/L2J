package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.actor.LegendOrcFocus;
import org.l2jmobius.gameserver.model.actor.BeastFarmSpice;
import org.l2jmobius.gameserver.model.zone.type.SeedOfAnnihilationEfficacy;
import org.l2jmobius.gameserver.model.actor.PailakaCastleSupport;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.model.actor.HotSpringsDisease;
import org.l2jmobius.gameserver.model.actor.DragonValleyMorale;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition;
import org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed;
import org.l2jmobius.gameserver.model.actor.LizardmenFieldSupport;
import org.l2jmobius.gameserver.model.actor.LizardmenKillSupport;
import org.l2jmobius.gameserver.model.actor.LizardmenMushroom;
import org.l2jmobius.gameserver.model.actor.MaguenPlasma;
import org.l2jmobius.gameserver.model.actor.InventoryRecoveryCharm;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Cubic;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.stats.functions.FuncTemplate;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionSourceParser.SourceData;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066;
import org.w3c.dom.Element;

/** Native templates plus labelled source edges. A loaded definition is never itself an acquisition route. */
final class AcademyCapabilityCatalogue
{
	private static final Comparator<Skill> SKILLS = Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel);
	private static final Comparator<SkillRef> REFS = Comparator.comparingInt(SkillRef::skillId).thenComparingInt(SkillRef::skillLevel);
	private final Path stock;
	private final AcademySkillCurriculum.Table table;
	private final SourceData sources;
	private final Map<String, String> sourceDigests = new HashMap<>();
	private final Set<SkillRef> references;
	private final Map<SkillRef, Set<String>> supplemental = new TreeMap<>(REFS);

	private AcademyCapabilityCatalogue(Path stock, AcademySkillCurriculum.Table table, SourceData sources, Set<SkillRef> acquired)
	{
		this.stock = stock;
		this.table = table;
		this.sources = sources;
		references = new TreeSet<>(REFS);
		references.addAll(acquired);
	}

	static void write(Path stock, AcademySkillCurriculum.Table table, SourceData sources, Set<SkillRef> acquired) throws Exception
	{
		new AcademyCapabilityCatalogue(stock, table, sources, acquired).write(acquired);
	}

	private void write(Set<SkillRef> acquired) throws Exception
	{
		table.line("FIELDS_RANK", "skill", "rank", "sourceRoute", "target", "hostile", "pvpOnly", "area", "affectRadius",
			"castRange", "castCondition", "itemCondition", "operate", "hp", "initialMp", "mp", "upkeepMp", "itemId", "itemCost",
			"charges", "souls", "reuseGroup", "abnormal", "abnormalLevel", "duration", "source", "sourceSha256",
			"power", "magicLevel", "hitTime", "coolTime", "reuseMs", "effectRange", "physical", "magic", "static", "soulshot", "spiritshot", "rearRequired");
		table.line("FIELDS_CONDITIONAL_OBJECTIVE", "class", "first", "last", "skill", "rank");
		table.line("FIELDS_COMPONENT", "skill", "rank", "ordinal", "scope", "handler", "nativeType", "mechanism", "execution",
			"observation", "product", "consumer", "dependencies", "functions", "ticks", "instant", "attachCondition", "handlerSource", "handlerSha256");
		table.line("FIELDS_REFERENCE", "route", "owner", "requestedSkill", "requestedRank", "effectiveRank", "disposition", "definitionSource");
		table.line("FIELDS_NPC_PHASE_SOURCE", "npc", "mechanic", "admission", "authority");
		table.line("FIELDS_REQUIREMENT", "family", "identity", "declaration", "source", "sourceSha256");
		table.line("FIELDS_ATTACK", "weapon", "family", "grade", "reach", "radius", "angle", "soulshots", "spiritshots", "mp", "ammo", "nativeExecutor");
		table.line("FIELDS_ITEM_ACTION", "item", "family", "action", "nativeHandler", "nativeCondition");
		table.line("FIELDS_INVENTORY_RUNE_PROVIDER", "item", "skill", "rank", "lifetimeMinutes", "route");
		table.line("FIELDS_INVENTORY_RECOVERY_CHARM", "item", "skill", "rank", "child", "childRank", "thresholdPercent", "route");
		table.line("FIELDS_ELIXIR_PROVIDER", "item", "skill", "rank", "firstLevel", "lastLevel", "consumer", "handlerSha256");
		table.line("FIELDS_SHOT_PROVIDER", "item", "mode", "grade", "animationSkill", "animationRank", "handler", "consumer", "handlerSha256");
		table.line("FIELDS_PET_CONTROL_PROVIDER", "item", "skill", "rank", "npc", "firstLevel", "lastLevel", "syncLevel", "clanHalls",
			"handler", "handlerSha256", "effectSha256");
		table.line("FIELDS_BEAST_TRAINING_PROVIDER", "item", "wildNpc", "tamedNpc", "profile", "skill", "rank", "route", "scriptSha256");
		table.line("FIELDS_BEAST_SPICE_PROVIDER", "item", "skill", "rank", "target", "route", "scriptSha256");
		table.line("FIELDS_ZONE_EFFICACY_PROVIDER", "zone", "skill", "rank", "route", "zoneSha256", "scriptSha256");
		table.line("FIELDS_REVIVAL_SCROLL_PROVIDER", "item", "skill", "rank", "player", "pet", "minimumSeconds", "route", "handlerSha256", "effectSha256");
		table.line("FIELDS_DEATH_REVIVAL_ITEM", "item", "skill", "rank", "equipable", "itemCondition", "lifetimeMinutes", "route", "effectSha256");
		table.line("FIELDS_EQUIPMENT_STATS", "item", "grade", "slot", "nativeStatFunctions");
		final var loaded = SkillData.getInstance().getLoadedDefinitions().stream().sorted(SKILLS).toList();
		for (var skill : loaded) { writeChildren(skill); }
		writeSkillConditions();
		writeItems();
		writeNpcs();
		writeBeastTraining();
		writeBeastSpices();
		writeZoneEfficacy();
		writeNpcSupport();
		writePetControl();
		writeRevivalScrolls();
		writeDeathRevivalItems();
		writeEquipmentRequirements();
		for (var skill : loaded)
		{
			final var ref = new SkillRef(skill.getId(), skill.getLevel());
			final var routes = new TreeSet<>(supplemental.getOrDefault(ref, Set.of()));
			if (acquired.contains(ref)) { routes.add("ACQUISITION_TABLES"); }
			if (routes.isEmpty()) { routes.add("LOADED_ONLY_NO_CONFIRMED_ACQUISITION"); }
			final String source = sources.skillSources().get(skill.getId());
			table.line("RANK", skill.getId(), skill.getLevel(), routes, skill.getTargetType(), skill.hasNegativeEffect(), skill.isPvPOnly(),
				skill.isAOE(), skill.getAffectRange(), skill.getCastRange(), skill.hasCastPreconditions(), skill.hasItemCastPreconditions(),
				skill.isPassive() ? "PASSIVE" : skill.isToggle() ? "TOGGLE" : skill.isChanneling() ? "CHANNEL" : "ACTIVE",
				skill.getHpConsume(), skill.getMpInitialConsume(), skill.getMpConsume(), skill.getMpPerChanneling(), skill.getItemConsumeId(),
				skill.getItemConsumeCount(), skill.getChargeConsumeCount(), skill.getMaxSoulConsumeCount(), skill.getReuseHashCode(),
				skill.getAbnormalType(), skill.getAbnormalLevel(), skill.getAbnormalTime(), source == null ? "NATIVE_SKILL_DATA" : source, hash(source),
				skill.getPower(), skill.getMagicLevel(), skill.getHitTime(), skill.getCoolTime(), skill.getReuseDelay(), skill.getEffectRange(),
				skill.isPhysical(), skill.isMagic(), skill.isStatic(), skill.useSoulShot(), skill.useSpiritShot(), PhantomPvpSkillSafety.requiresRear(skill));
			writeComponents(skill);
		}
		for (var ref : references)
		{
			final var disposition = resolve(ref);
			if (!disposition.reason().equals("EXACT"))
			{
				table.line("DISPOSITION", ref.skillId(), ref.skillLevel(), disposition.rank(), disposition.reason(),
					sources.skillSources().getOrDefault(ref.skillId(), "NO_STOCK_XML"));
			}
		}
		table.line("SCOPE", "DYNAMIC_SCRIPT_GRANT", "EXACT_DEFINITION_REQUIRES_SCRIPT_OWNER_AND_NATIVE_ACQUISITION");
		for (var action : org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066.definitions())
		{
			if (AcademyGroundHerb068.groundItem(action.item())) { continue; }
			table.line("CONSUMABLE_PROVIDER", action.item(), action.skill().getId(), action.skill().getLevel(), "UseItem", "ITEM_DEBIT_AND_NATIVE_COMPONENT");
			final var levels = action.elixirLevels();
			if (!levels.isEmpty())
			{
				table.line("ELIXIR_PROVIDER", action.item(), action.skill().getId(), action.skill().getLevel(), levels.getFirst(), levels.getLast(),
					"UseItem/Elixir", hash("data/scripts/handlers/items/Elixir.java"));
			}
		}
		for (var shot : AcademyEquipment066.shotSources())
		{
			final var item = shot.item();
			final var handler = item.getHandlerName();
			table.line("SHOT_PROVIDER", item.getId(), shot.mode(), item.getCrystalTypePlus(), shot.animation().getId(), shot.animation().getLevel(),
				handler, "Player.rechargeShots", hash("data/scripts/handlers/items/" + handler + ".java"));
		}
		table.line("SCOPE", "UNIQUE_RAID_SCRIPT", "REQUIRES_PRIVATE_LIFECYCLE_AND_SCRIPT_ADMISSION");
	}

	private void writeBeastTraining() throws Exception
	{
		final var whip = ItemData.getInstance().getTemplate(TamedBeast.TRAINING_WHIP);
		if (whip == null || !whip.hasSkills() || java.util.Arrays.stream(whip.getSkills()).noneMatch(holder ->
			holder != null && holder.getSkillId() == AcademyTamedBeasts068.ABILITY && holder.getSkillLevel() == 1)) { return; }
		final String scriptDigest = hash("data/scripts/ai/areas/BeastFarm/BeastFarm.java");
		for (int wildId : List.of(18873, 18880, 18887, 18894))
		{
			final var wild = NpcData.getInstance().getTemplate(wildId);
			final var tamed = NpcData.getInstance().getTemplate(TamedBeast.trainedTemplate(wildId));
			if (wild == null || !wild.isType("FeedableBeast") || tamed == null || !tamed.isType("TamedBeast")) { continue; }
			for (var profile : TamedBeast.TrainingProfile.values())
			{
				for (var rank : profile.abilities())
				{
					edge("TAMED_BEAST_ABILITY", tamed.getId() + ":" + profile.name(), rank.getId(), rank.getLevel());
					table.line("BEAST_TRAINING_PROVIDER", whip.getId(), wild.getId(), tamed.getId(), profile.name(), rank.getId(),
						rank.getLevel(), "BeastFarm/TrainBeast/TamedBeast.castBeastSkills", scriptDigest);
				}
			}
		}
	}

	private void writeBeastSpices() throws Exception
	{
		final String script = hash("data/scripts/ai/areas/BeastFarm/BeastFarm.java");
		for (int id = BeastFarmSpice.FIRST_ITEM; id <= BeastFarmSpice.LAST_ITEM; id++)
		{
			if (!(ItemData.getInstance().getTemplate(id) instanceof EtcItem item)) { continue; }
			final var rank = BeastFarmSpice.rank(item);
			if (rank == null) { continue; }
			table.line("BEAST_SPICE_PROVIDER", id, rank.getId(), rank.getLevel(),
				id <= BeastFarmSpice.FIRST_ITEM + 1 ? "WILD_ALL_STAGES" : "WILD_YOUNG",
				"UseItem/ItemSkills/BeastFarm.onSkillSee", script);
		}
	}

	private void writeZoneEfficacy() throws Exception
	{
		final String zones = hash("data/zones/zone.xml");
		final String script = hash("data/scripts/ai/areas/Gracia/AI/SeedOfAnnihilation/SeedOfAnnihilation.java");
		for (int zone : SeedOfAnnihilationEfficacy.ZONES)
		{
			final var sourceZone = org.l2jmobius.gameserver.managers.ZoneManager.getInstance().getZoneById(zone,
				org.l2jmobius.gameserver.model.zone.type.EffectZone.class);
			if (sourceZone == null || !sourceZone.isEnabled()) { continue; }
			for (int id : SeedOfAnnihilationEfficacy.SKILLS)
			{
				if (SkillData.getInstance().getExactSkill(id, 1) == null) { continue; }
				edge("ZONE_SCRIPT", Integer.toString(zone), id, 1);
				table.line("ZONE_EFFICACY_PROVIDER", zone, id, 1, "SeedOfAnnihilation/EffectZone", zones, script);
			}
		}
	}

	private void writeComponents(Skill skill) throws Exception
	{
		final var bindings = AcademyMechanics.bindings(skill);
		int next = 0;
		for (var scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				final var binding = bindings.get(next++);
				final String relative = "data/scripts/" + effect.getClass().getName().replace('.', '/') + ".java";
				component(skill, binding, functions(effect.getFuncTemplates()), effect.getTicks(), effect.isInstant(),
					effect.hasAttachCondition(), relative, hash(relative));
			}
		}
		while (next < bindings.size())
		{
			final var binding = bindings.get(next++);
			final boolean petFeed = binding.mechanism() == AcademyMechanics.Mechanism.PET_FEED;
			final String source = petFeed ? "data/scripts/handlers/items/PetFood.java" : "NATIVE_SKILL";
			component(skill, binding, binding.handler().equals("SkillStatFunctions") ? functions(skill.getStatFunctionTemplates()) : List.of(),
				0, false, false, source, petFeed ? hash(source) : "ENGINE_PIN");
		}
	}

	private void component(Skill skill, AcademyMechanics.Binding b, List<String> functions, int ticks, boolean instant,
		boolean conditional, String source, String digest) throws IOException
	{
		final boolean reagent = b.mechanism() == AcademyMechanics.Mechanism.REAGENT_GRANT;
		table.line("COMPONENT", skill.getId(), skill.getLevel(), b.ordinal(), b.scope() == null ? "INTRINSIC" : b.scope(),
			b.handler(), b.type(), b.mechanism(), b.execution(), b.observation(), b.researchable() ? "MECHANICAL_EFFECT" : "NONE",
			reagent ? "STOCK_REAGENT_DEBIT" : b.mechanism() == AcademyMechanics.Mechanism.PET_FEED ? "STOCK_PET_FEED_SPEED"
				: b.researchable() ? "CONTEXTUAL_PROJECTION" : "STOCK_FALLBACK", b.statDependencies(), functions, ticks, instant,
			conditional, source, digest);
		if (reagent)
		{
			final var item = AcademyMechanics.reagentGrant(skill);
			table.line("REAGENT_PROVIDER", skill.getId(), skill.getLevel(), item.id(), item.count(), "Restoration/Creature");
		}
	}

	private static List<String> functions(List<FuncTemplate> templates)
	{
		if (templates == null) { return List.of(); }
		return templates.stream().map(f -> f.getStat() + "/" + f.getFunctionName() + "/" + f.getOrder() + "/" + f.getValue() + "/"
			+ (f.getAttachCondition() != null) + "/" + (f.getApplyCondition() != null)).toList();
	}

	private void writeChildren(Skill skill) throws IOException
	{
		int ordinal = 0;
		for (var scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				final String owner = skill.getId() + ":" + skill.getLevel() + "/" + scope + "/" + ordinal;
				final int linked = effect.getLinkedDefinitionId();
				if (linked >= 0) { table.line("LINKED_DEFINITION", owner, effect.getName(), linked); }
				if (effect.getName().equals("SummonCubic") && linked >= 0)
				{
					// SummonCubic.onStart derives the child's level before Player.addCubic.
					final int level = Cubic.actionLevel(skill.getLevel());
					for (var action : Cubic.actionReferences(linked, level))
					{ edge("CUBIC_ACTION", owner, action.getSkillId(), action.getSkillLevel()); }
					if (Cubic.curesDebuffs(linked))
					{ table.line("CUBIC_CURE", owner, "NATIVE_CUBIC_ACTION_REMOVES_DISPELLABLE_DEBUFF"); }
				}
				for (var child : effect.getReferencedSkills())
				{
					edge(effect.getName(), owner, child.getSkillId(), child.getSkillLevel());
				}
				ordinal++;
			}
		}
		final int channel = skill.getChannelingSkillId();
		if (channel > 0)
		{
			final String owner = skill.getId() + ":" + skill.getLevel();
			// SkillChannelizer selects the rank from the current number of channelizers, capped at the base maximum.
			for (int level = 1; level <= Math.max(1, SkillData.getInstance().getMaxLevel(channel)); level++)
			{ edge("CHANNELIZER_COUNT", owner, channel, level); }
		}
	}

	private void writeItems() throws IOException
	{
		for (var item : ItemData.getInstance().getAllItems())
		{
			if (item == null) { continue; }
			final String owner = Integer.toString(item.getId());
			if (item.isEquipable()) { table.line("EQUIPMENT_STATS", owner, item.getCrystalType(), item.getBodyPart(), functions(item.getStatFunctionTemplates())); }
			if (item.getEnchant4Skill() != null)
			{
				final var skill = item.getEnchant4Skill();
				edge("ITEM_ENCHANT_4", owner, skill.getId(), skill.getLevel());
			}
			if (item.hasSkills())
			{
				final boolean rune = item instanceof EtcItem etc && etc.getItemType() == EtcItemType.RUNE;
				final String route = item.isEquipable() ? "ITEM_EQUIP" : rune ? "ITEM_INVENTORY_PASSIVE"
					: AcademyGroundHerb068.groundItem(item.getId()) ? "GROUND_PICKUP_ITEM" : "ITEM_USE";
				for (var holder : item.getSkills()) { itemEdge(route, owner, holder); }
				final var rank = rune ? AcademyEquipment066.inventoryCombatRune((EtcItem) item) : null;
				if (rank != null)
				{
					table.line("INVENTORY_RUNE_PROVIDER", owner, rank.getId(), rank.getLevel(), item.getTime(),
						"Item.giveSkillsToOwner/PlayerInventory");
					final var charm = InventoryRecoveryCharm.forItem(item.getId());
					if (charm != null)
					{
						final var child = charm.child(rank);
						table.line("INVENTORY_RECOVERY_CHARM", owner, rank.getId(), rank.getLevel(), child.getId(), child.getLevel(),
							charm.percent(), "CreatureStatus/PlayerInventory/CallSkill");
					}
				}
			}
			if (item instanceof Weapon weapon)
			{
				if (weapon.isAttackWeapon())
				{
					final String ammo = switch (weapon.getItemType())
					{
						case BOW -> "ARROW";
						case CROSSBOW -> "BOLT";
						default -> "NONE";
					};
					table.line("ATTACK", item.getId(), weapon.getItemType(), weapon.getCrystalType(), weapon.getBaseAttackRange(),
						weapon.getBaseAttackRadius(), weapon.getBaseAttackAngle(), weapon.getSoulShotCount(), weapon.getSpiritShotCount(),
						weapon.getMpConsume(), ammo, "CREATURE_DO_ATTACK");
				}
				itemEdge("WEAPON_ON_MAGIC", owner, weapon.getOnMagicSkillReference());
				itemEdge("WEAPON_ON_CRIT", owner, weapon.getOnCriticalSkillReference());
			}
			else if (item instanceof EtcItem etc && (etc.getHandlerName() != null || item.hasSkills()))
			{
				table.line("ITEM_ACTION", item.getId(), etc.getItemType(), item.getDefaultAction(),
					etc.getHandlerName() == null ? "NATIVE_DEFAULT_ACTION" : etc.getHandlerName(), item.isConditionAttached());
			}
		}
	}

	private void writeSkillConditions() throws Exception
	{
		for (String path : new TreeSet<>(sources.skillSources().values()))
		{
			for (var skill : AcademySkillCurriculum.children(AcademySkillCurriculum.xml(stock.resolve(path))))
			{
				if (!skill.getTagName().equals("skill") || !skill.hasAttribute("id")) { continue; }
				final int id = Integer.parseInt(skill.getAttribute("id"));
				if (!path.equals(sources.skillSources().get(id))) { continue; }
				for (var section : AcademySkillCurriculum.children(skill))
				{
					final String sectionName = section.getTagName();
					if (sectionName.toLowerCase(java.util.Locale.ROOT).endsWith("conditions"))
					{ table.line("CONDITION_SOURCE", id, sectionName, declaration(section), path); }
					if (!sectionName.toLowerCase(java.util.Locale.ROOT).endsWith("effects")) { continue; }
					for (var effect : AcademySkillCurriculum.children(section))
					{
						if (effect.getAttribute("name").equals("Transformation"))
						{ table.line("FORM_ENTRY", id, sectionName, attributes(section), declaration(effect), path); }
					}
				}
			}
		}
	}

	private void itemEdge(String route, String item, SkillHolder holder) throws IOException
	{
		if (holder != null) { edge(route, item, holder.getSkillId(), holder.getSkillLevel()); }
	}

	private void writeNpcs() throws Exception
	{
		final var npcs = NpcData.getInstance().getTemplates(_ -> true);
		npcs.sort(Comparator.comparingInt(npc -> npc.getId()));
		final var raidPhases = org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.values();
		for (var npc : npcs)
		{
			for (var skill : npc.getSkills().values().stream().sorted(SKILLS).toList())
			{
				edge("NPC_TEMPLATE", npc.getId() + ":" + npc.getType() + ":" + npc.getLevel(), skill.getId(), skill.getLevel());
			}
			for (int disease : HotSpringsDisease.diseases(npc.getId()))
			{
				for (int rank = 1; rank <= HotSpringsDisease.MAX_RANK; rank++)
				{
					edge("NPC_SCRIPT", "HotSprings/onAttack:" + npc.getId() + ":" + npc.getLevel(), disease, rank);
				}
			}
			if (npc.getId() == LegendOrcFocus.SOURCE && npc.isType("Folk")
				&& npc.getSkills().get(LegendOrcFocus.RANK) == LegendOrcFocus.skill())
			{
				edge("NPC_SCRIPT", "LegendOrcBuff/onCreatureSee:" + npc.getId() + ":" + npc.getLevel(), LegendOrcFocus.RANK, 1);
			}
			final var castleHelp = PailakaCastleSupport.help(npc.getId());
			if (castleHelp != null && npc.isType("QuestGuard") && npc.getSkills().get(castleHelp.getId()) == castleHelp)
			{
				edge("NPC_SCRIPT", "Q00727_HopeWithinTheDarkness/buff:" + npc.getId() + ":" + npc.getLevel(),
					castleHelp.getId(), castleHelp.getLevel());
			}
			final var rapidShot = npc.getSkills().get(PailakaCastleSupport.RAPID_SHOT);
			if (npc.getId() == PailakaCastleSupport.RANGER && npc.isType("QuestGuard") && rapidShot != null && rapidShot.getLevel() == 2)
			{
				table.line("NPC_PHASE_SOURCE", npc.getId(), "RAPID_SHOT:2", "NATIVE_SELF_CAST", "PailakaRuneCastle/victims;AttackableAI/BUFF");
			}
			if (npc.getId() == 36567 && npc.isType("Folk") && rapidShot != null && rapidShot.getLevel() == 1)
			{
				table.line("NPC_PHASE_SOURCE", npc.getId(), "RAPID_SHOT:1", "LOADED_NO_SPAWN_OR_SCRIPT_SOURCE", "PailakaRuneCastle/victims");
			}
			if (npc.getId() == LizardmenMushroom.NPC)
			{
				final String owner = "PlainsOfLizardman/fantasy_mushroom:" + npc.getId() + ":" + npc.getLevel();
				edge("NPC_SCRIPT", owner, LizardmenMushroom.PRESENTATION_ID, LizardmenMushroom.RANK);
				edge("NPC_SCRIPT", owner, LizardmenMushroom.SHOCK_ID, LizardmenMushroom.RANK);
			}
			if (npc.getId() == MaguenPlasma.NPC && npc.isType("Folk"))
			{
				final String owner = "Maguen/onSkillSee:" + npc.getId() + ":" + npc.getLevel();
				for (var family : MaguenPlasma.Family.values())
				{
					for (int rank = 1; rank <= 3; rank++)
					{
						final var plasma = family.plasma(rank);
						if (plasma != null) { edge("NPC_SCRIPT", owner, plasma.getId(), rank); }
					}
					for (int rank = 1; rank <= 2; rank++)
					{
						final var bonus = family.bonus(rank);
						if (bonus != null) { edge("NPC_SCRIPT", owner, bonus.getId(), rank); }
					}
				}
				table.line("NPC_COLLECTOR_PROVIDER", MaguenPlasma.COLLECTOR, MaguenPlasma.MACHINE, 1, npc.getId(),
					"UseItem/ItemSkills/Maguen.onSkillSee/MaguenPlasma", hash("data/scripts/ai/areas/Gracia/AI/Maguen.java"));
			}
			for (var support : LizardmenFieldSupport.values())
			{
				if (support.trigger() == npc.getId())
				{
					edge("NPC_SCRIPT", "PlainsOfLizardman/onAttack:" + npc.getId() + ":" + LizardmenFieldSupport.CASTER,
						support.cast().getSkillId(), support.cast().getSkillLevel());
				}
			}
			if (LizardmenKillSupport.eligible(npc.getId()))
			{
				final String owner = "PlainsOfLizardman/onKill:" + npc.getId() + ":" + LizardmenFieldSupport.CASTER;
				for (var support : LizardmenKillSupport.ranks())
				{ edge("NPC_SCRIPT", owner, support.getSkillId(), support.getSkillLevel()); }
			}
			if (DragonValleyMorale.eligible(npc.getId()))
			{
				final String owner = "DragonValley/onKill/Spoil:" + npc.getId();
				for (int rank = 1; rank <= 3; rank++) { edge("NPC_SCRIPT", owner, DragonValleyMorale.SKILL, rank); }
			}
			if (npc.getId() == RaidPairPosition.KLODEKUS || npc.getId() == RaidPairPosition.KLANIKUS)
			{
				table.line("NPC_PHASE_SOURCE", npc.getId(), "PAIR_SEPARATION_INVULNERABILITY", "NATIVE_FLAGS",
					"HallOfSufferingAttack+HallOfSufferingDefence/isTwinSeparated/RaidPairPosition.refresh");
			}
			if (npc.getId() == RaidLowHpAttackSpeed.BOSS)
			{
				final var rank = SkillData.getInstance().getExactSkill(RaidLowHpAttackSpeed.SKILL, RaidLowHpAttackSpeed.RANK);
				if (rank != null && AcademyScenario066.nativeStatus(rank))
				{
					table.line("NPC_PHASE_SOURCE", npc.getId(), "LOW_HP_ATTACK_SPEED", "NATIVE_SELF_CAST",
						"DustRider.onAttack/RaidLowHpAttackSpeed.claim");
					edge("NPC_SCRIPT", "DustRider/onAttack:" + npc.getId() + ":" + npc.getLevel(), rank.getId(), rank.getLevel());
				}
			}
			if (org.l2jmobius.gameserver.model.actor.PrimevalFeeding.predator(npc.getId())
				&& org.l2jmobius.gameserver.model.actor.PrimevalFeeding.shield() != null)
			{
				table.line("NPC_PHASE_SOURCE", npc.getId(), "PRIMEVAL_FEEDING_SHIELD", "NATIVE_FEED_FINISH_AND_SHIELD",
					"PrimevalIsle.onCreatureSee/Npc.notifyQuestEventSkillFinished/PrimevalFeeding");
				edge("NPC_SCRIPT", "PrimevalFeeding/" + npc.getId() + ":FEED", 6172, 1);
				edge("NPC_SCRIPT", "PrimevalFeeding/" + npc.getId() + ":SHIELD", 5225, 1);
			}
			for (var phase : raidPhases)
			{
				if (phase.boss() == npc.getId())
				{ edge("NPC_SCRIPT", "RaidReinforcements/" + phase.name() + ":" + npc.getId() + ":" + npc.getLevel(), phase.marker(), 1); }
				if (phase == org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.FLY_QUARTER && phase.boss() == npc.getId())
				{
					edge("NPC_SCRIPT", "BleedingFly/lowHpCast:" + npc.getId() + ":" + npc.getLevel(),
						org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.LOW_HP_CAST_SPEED_ID,
						org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.LOW_HP_CAST_SPEED_RANK);
				}
			}
		}
	}

	private void writeNpcSupport() throws IOException
	{
		if (NpcData.getInstance().getTemplate(AcademyNpcSupport068.ADVENTURERS_GUIDE) == null) { return; }
		for (var route : NpcSupportMagic.Route.values())
		{
			for (boolean servitor : List.of(false, true))
			{
				final var ranks = new TreeSet<Integer>();
				for (var clazz : List.of(PlayerClass.FIGHTER, PlayerClass.MAGE))
				{
					for (int level : new int[] { 6, 16, 40 })
					{
						final var plan = NpcSupportMagic.plan(route, clazz, level, servitor, servitor, false);
						ranks.addAll(plan.buffs());
						if (plan.cubic()) { ranks.add(NpcSupportMagic.LIFE_CUBIC); }
					}
				}
				final String owner = AcademyNpcSupport068.ADVENTURERS_GUIDE + ":" + route + ":" + (servitor ? "SERVITOR" : "PLAYER");
				for (int id : ranks) { edge("NPC_SUPPORT_GRANT", owner, id, 1); }
			}
		}
	}

	private void writePetControl() throws Exception
	{
		final String handler = "data/scripts/handlers/items/SummonItems.java";
		final String effect = "data/scripts/handlers/skill/effects/SummonPet.java";
		for (var data : PetDataTable.getInstance().definitions())
		{
			final var rank = AcademyPetCall068.rank(data.getItemId());
			if (rank != null && PetDataTable.getInstance().getPetDataByItemId(data.getItemId()) == data && NpcData.getInstance().getTemplate(data.getNpcId()) != null)
			{
				table.line("PET_CONTROL_PROVIDER", data.getItemId(), rank.getId(), rank.getLevel(), data.getNpcId(), data.getMinLevel(),
					data.getMaxLevel(), data.isSynchLevel(), ItemData.getInstance().getTemplate(data.getItemId()).directClanHallIds(),
					"UseItem/SummonItems/SummonPet", hash(handler), hash(effect));
			}
		}
	}

	private void writeRevivalScrolls() throws Exception
	{
		final String handler = "data/scripts/handlers/items/ItemSkills.java";
		final String effect = "data/scripts/handlers/skill/effects/Resurrection.java";
		for (var item : ItemData.getInstance().getAllEtcItems().stream().sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final var rank = AcademyConsumables066.resurrectionScroll(item);
			if (rank != null)
			{
				table.line("REVIVAL_SCROLL_PROVIDER", item.getId(), rank.getId(), rank.getLevel(),
					rank.acceptsDirectTargetType(InstanceType.Player), rank.acceptsDirectTargetType(InstanceType.Pet), AcademyRevival068.seconds(rank),
					item.isConditionAttached() ? "ITEM_CONDITION_REQUIRED" : "ORDINARY_ARENA", hash(handler), hash(effect));
			}
		}
	}

	private void writeDeathRevivalItems() throws Exception
	{
		final String effect = "data/scripts/handlers/skill/effects/ResurrectionSpecial.java";
		for (var item : Arrays.stream(ItemData.getInstance().getAllItems()).filter(java.util.Objects::nonNull)
			.filter(ItemTemplate::hasSkills).sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			for (var holder : item.getSkills())
			{
				if (holder == null) { continue; }
				final var rank = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
				if (AcademyMechanics.delayedResurrection(rank))
				{
					table.line("DEATH_REVIVAL_ITEM", item.getId(), rank.getId(), rank.getLevel(), item.isEquipable(),
						item.isConditionAttached(), item.getTime(), item.isConditionAttached() ? "ITEM_CONDITION_REQUIRED"
							: item.getTime() > 0 ? "TIMED_EQUIPMENT_PROVIDER_REQUIRED" : "ITEM_PROVIDER_REQUIRED", hash(effect));
				}
			}
		}
	}

	private record Resolution(int rank, String reason) { }
	private Resolution resolve(SkillRef ref)
	{
		final int id = ref.skillId(), level = ref.skillLevel();
		final var data = SkillData.getInstance();
		final Skill exact = data.getExactSkill(id, level);
		if (exact != null && exact.getId() == id && exact.getLevel() == level) { return new Resolution(level, "EXACT"); }
		final int maximum = data.getMaxLevel(id);
		if (maximum == 0)
		{
			final String source = sources.skillSources().getOrDefault(id, "");
			return new Resolution(0, !GeneralConfig.CUSTOM_SKILLS_LOAD && source.contains("/custom/")
				? "CUSTOM_SKILLS_LOAD_DISABLED" : "EXACT_DEFINITION_MISSING");
		}
		return level > maximum ? new Resolution(maximum, "NATIVE_MAX_LEVEL_ALIAS") : new Resolution(0, "EXACT_DEFINITION_MISSING");
	}

	private void edge(String route, String owner, int id, int rank) throws IOException
	{
		if (id <= 0 || rank <= 0)
		{
			table.line("REFERENCE", route, owner, id, rank, 0, "DISABLED_REFERENCE", "-");
			return;
		}
		final var ref = new SkillRef(id, rank);
		references.add(ref);
		final var resolution = resolve(ref);
		if (resolution.rank() > 0)
		{ supplemental.computeIfAbsent(new SkillRef(id, resolution.rank()), _ -> new TreeSet<>()).add(route); }
		table.line("REFERENCE", route, owner, id, rank, resolution.rank(), resolution.reason(), sources.skillSources().getOrDefault(id, "NO_STOCK_XML"));
	}

	private void writeEquipmentRequirements() throws Exception
	{
		final var armorSets = ArmorSetData.getInstance();
		for (var chest : ItemData.getInstance().getAllArmors().stream().filter(item -> armorSets.isArmorSet(item.getId()))
			.sorted(Comparator.comparingInt(ItemTemplate::getId)).toList())
		{
			final var set = armorSets.getSet(chest.getId());
			final String owner = Integer.toString(chest.getId());
			for (var holder : set.getSkills()) { itemEdge("ARMOR_SET_FULL", owner, holder); }
			for (var holder : set.getShieldSkillId()) { itemEdge("ARMOR_SET_SHIELD", owner, holder); }
			for (var holder : set.getEnchant6skillId()) { itemEdge("ARMOR_SET_ENCHANT_6", owner, holder); }
		}
		for (String path : List.of("data/stats/hennaList.xml", "data/ElementalAttributeData.xml", "data/EnchantItemOptions.xml",
			"data/EnchantItemGroups.xml", "data/EnchantItemData.xml", "data/stats/enchantHPBonus.xml",
			"data/stats/augmentation/augmentation_skillmap.xml"))
		{
			for (var node : AcademySkillCurriculum.children(AcademySkillCurriculum.xml(stock.resolve(path))))
			{
				table.line("REQUIREMENT", node.getTagName(), attributes(node), declaration(node), path, hash(path));
			}
		}
		final Path options = stock.resolve("data/stats/augmentation/options");
		try (var files = Files.list(options))
		{
			for (var file : files.filter(p -> p.getFileName().toString().endsWith(".xml")).sorted().toList())
			{
				final String relative = stock.relativize(file).toString().replace('\\', '/');
				for (var option : AcademySkillCurriculum.children(AcademySkillCurriculum.xml(file)))
				{
					final String id = option.getAttribute("id");
					table.line("REQUIREMENT", "OPTION", id, declaration(option), relative, hash(relative));
					for (var value : AcademySkillCurriculum.children(option))
					{
						if (value.getTagName().endsWith("_skill") && value.hasAttribute("id") && value.hasAttribute("level"))
						{ edge("OPTION_" + value.getTagName(), id, Integer.parseInt(value.getAttribute("id")), Integer.parseInt(value.getAttribute("level"))); }
					}
				}
			}
		}
		for (String path : List.of("data/stats/augmentation/retailchances.xml", "data/stats/augmentation/retailchances_accessory.xml"))
		{ table.line("REQUIREMENT", "AUGMENTATION_PROBABILITIES", "STONE_AND_EQUIPMENT", "STOCK_WEIGHTED_ACQUISITION", path, hash(path)); }
	}

	private static Map<String, String> attributes(Element element)
	{
		final var result = new TreeMap<String, String>();
		final var attributes = element.getAttributes();
		for (int i = 0; i < attributes.getLength(); i++) { result.put(attributes.item(i).getNodeName(), attributes.item(i).getNodeValue()); }
		return result;
	}

	private static String declaration(Element node)
	{
		final var children = AcademySkillCurriculum.children(node);
		final String data = children.isEmpty() ? node.getTextContent().trim() : children.stream().map(AcademyCapabilityCatalogue::declaration).toList().toString();
		return node.getTagName() + attributes(node) + data;
	}

	private String hash(String relative) throws Exception
	{
		if (relative == null) { return "SOURCE_UNRESOLVED"; }
		String digest = sourceDigests.get(relative);
		if (digest == null)
		{
			final var path = stock.resolve(relative);
			digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
			sourceDigests.put(relative, digest);
		}
		return digest;
	}
}
