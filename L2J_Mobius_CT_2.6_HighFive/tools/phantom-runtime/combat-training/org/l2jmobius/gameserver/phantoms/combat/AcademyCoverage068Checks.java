package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.OptionData;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.BeastFarmSpice;
import org.l2jmobius.gameserver.model.actor.InventoryRecoveryCharm;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy;
import org.l2jmobius.gameserver.model.actor.instance.EpidosRaidWave;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidThreatFocus;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Attribute;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Gear;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Shot;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Status;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Supply;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** One standalone check of the exact recipe codec and its native admission. */
public final class AcademyCoverage068Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path stock = AcademyCampaign.plain(Path.of(args[0]));
		final Path root = AcademyCampaign.owned(Path.of(args[1]));
		final Path geo = AcademyCampaign.plain(Path.of(System.getProperty("phantom.academy.geo")));
		if (!root.getParent().endsWith(AcademyCourseStorage.COVERAGE) || !stock.startsWith(root) || stock.equals(root)
			|| !geo.startsWith(root) || geo.equals(root) || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("ACADEMY_068_PRIVATE_QA_ONLY"); }
		try
		{
			AcademyActors.bootstrap(stock, geo);
			if (args.length == 3 && args[2].equals("channel"))
			{
				final var initial = new AcademyActors.WorldBaseline();
				checkNativeChannel(AcademyArena.ids().getFirst());
				initial.requireRestored("ACADEMY_068_CHANNEL_CLEANUP");
			}
			else if (args.length == 3 && args[2].equals("raid"))
			{
				final var initial = new AcademyActors.WorldBaseline();
				checkNativeRaidParty(new AcademyCoverage068(AcademyArena.ids().getFirst()));
				initial.requireRestored("ACADEMY_068_RAID_CLEANUP");
			}
			else if (args.length == 3 && args[2].equals("end"))
			{
				final var initial = new AcademyActors.WorldBaseline();
				checkNativeEnd(AcademyArena.ids().getFirst());
				initial.requireRestored("ACADEMY_068_END_CLEANUP");
			}
			else if (args.length == 3 && args[2].equals("compound"))
			{
				final var initial = new AcademyActors.WorldBaseline();
				checkCompoundEnd(AcademyArena.ids().getFirst());
				initial.requireRestored("ACADEMY_068_COMPOUND_CLEANUP");
			}
			else if (args.length == 3 && Set.of("gracia-flight", "gracia-combat", "gracia-control", "ground-mount",
				"intrinsic-source-audit", "venom-displacement", "full-scope-course", "sepulcher-healing-response").contains(args[2]))
			{
				final var planner = new AcademyCoverage068(AcademyArena.ids().getFirst());
				final String pin = AcademyKnowledge.stockPin(stock, true);
				final String export = planner.export(AcademySkillCurriculum.load(), pin);
				AcademyCourseStorage.seal(root.resolve("coverage-068.tsv"), export, AcademyCoverage068.EXPORT_LIMIT);
				if (args[2].equals("gracia-flight")) { checkGraciaFlight(export, root); }
				else if (args[2].equals("gracia-control")) { checkGraciaControl(export, root); }
				else if (args[2].equals("gracia-combat"))
				{
					checkGraciaPvp(export, root);
					checkGraciaControl(export, root);
				}
				else if (args[2].equals("ground-mount")) { checkGroundMount(export, root); }
				else if (args[2].equals("venom-displacement")) { checkVenomDisplacement(export, root); }
				else if (args[2].equals("full-scope-course")) { checkFullScopeCourse(export, root); }
				else if (args[2].equals("sepulcher-healing-response")) { checkSepulcherHealingResponse(export); }
				else { checkIntrinsicSourceAudit(export); }
			}
			else if (args.length == 3 && List.of("supply", "elixir", "status-sources", "linked-status", "beast-shots", "talismans", "agathions", "npc-casts", "npc-auras", "item-forms", "support-profiles", "mixed-support", "status-interactions", "reagents", "traps", "cubics", "npc-support", "pet-food", "pet-call", "revival", "death-revival", "abnormal-slots", "npc-hit-procs", "npc-reflect", "farm", "raid-focus", "raid-transfer", "farm-transfer", "attack-absorb", "npc-front-area", "farm-roles", "raid-reflect-level", "received-procs", "weapon-procs", "random-weapon-cost", "option-triggers", "option-grants", "npc-diseases", "armor-sets", "direct-item-ranks", "npc-passives", "npc-elements", "raid-reinforcements", "raid-recovery", "field-lure", "field-support", "kill-support", "field-morale", "raid-pair", "magic-resistance", "social-pull", "ground-herbs", "maguen", "foodless-pet", "exact-shots", "npc-physical-power", "raid-stats", "stock-combat-items", "inventory-runes", "recovery-charms", "primeval-feeding", "undying-auras", "undying-debuffs", "undying-pressure", "restored-npc-control", "periodic-raid-wave", "summon-owner-threat", "restored-npc-strikes", "restored-control-chains", "restored-agathion-buffs", "restored-agathion-taunt", "npc-armor-piercing", "npc-area-channel", "npc-attack-status", "npc-sustain-auras", "npc-golem-area", "npc-stat-pressure", "undying-area", "ritual-corpse-area", "mist-of-oblivion", "stock-defence-heal", "stock-element-scrolls", "seed-consumables", "naia-self-destruct", "seed-cures", "seed-worms", "seed-worm-selection", "raid-attack-speed", "agathion-outsider", "stock-item-audit", "npc-corpse-summon", "npc-monastery", "npc-dragon-valley-casts", "npc-escalating-bleed", "npc-combat-windows", "npc-ally-heal", "npc-action-seal", "accessory-combat", "accessory-recovery", "npc-received-counter", "npc-putrefaction", "beast-training", "legend-orc-focus", "pailaka-castle-support", "beast-feeding", "zone-efficacy", "accessory-masks", "zone-hazards", "silenos-spear", "zone-support", "desert-heat", "swamp-npc-zone", "swamp-npc-forecast", "raid-victory-zone", "naia-spore-zone", "sepulcher-hazards", "sepulcher-paired-hazards", "received-heal-effect", "received-condition", "zone-damage-forecast", "empty-rank-audit", "beast-growth-stages", "beast-spice-return", "equipped-escape", "deferred-imperial-tomb", "chest-unlock", "door-unlock", "option-source-audit", "stock-definition-audit", "zone-overlap", "epic-encounter-scope", "treykan-ritual", "gustav-window", "pagan-keys", "monastery-keys", "pailaka-key", "crystal-keys", "disciples-doors", "unlock-consumers", "epic-subordinates", "definition-source-boundary", "zone-stat-forecast", "pailaka-dragon-anger", "service-source-audit", "chamber-treasure-phase", "raid-pair-recovery", "zone-walk-forecast", "plains-ranged-forecast", "pailaka-powder-keg", "empty-passive-source-audit", "chamber-treasure-spacing", "latana-opening", "stock-npc-source-audit", "stock-retirement-audit", "native-timing", "active-source-audit").contains(args[2]))
			{
				final String arena = AcademyArena.ids().getFirst();
				final var planner = new AcademyCoverage068(arena);
				final var curriculum = AcademySkillCurriculum.load();
				final String pin = AcademyKnowledge.stockPin(stock, true);
				final String export = planner.export(curriculum, pin);
				require(planner.export(curriculum, pin).equals(export), "deterministic targeted coverage");
				AcademyCourseStorage.seal(root.resolve("coverage-068.tsv"), export, AcademyCoverage068.EXPORT_LIMIT);
				final Path frozen = root.resolve("exact-frontier-068.tsv.gz");
				final var eligible = writeTargetedFrontier(export, frozen);
				require(AcademyCurriculumObjectives.readFrontier(frozen).open().equals(eligible), "targeted frontier round trip");
				System.out.println("ACADEMY_068 EXACT_FRONTIER jobs=" + eligible.size());
				curriculum.writeCapabilities(root.resolve(AcademyCourseStorage.CAPABILITIES));
				if (args[2].equals("supply") || args[2].equals("exact-shots"))
				{
					checkSupplyCoverage(export);
					final boolean pvp = args[2].equals("exact-shots");
					checkNativeSupplies(arena, pvp);
					if (pvp) { checkFoodlessPets(export); }
				}
				else if (args[2].equals("elixir")) { checkElixirs(export); }
				else if (args[2].equals("linked-status")) { checkLinkedStatus(export); }
				else if (args[2].equals("beast-shots")) { checkBeastShots(export); }
				else if (args[2].equals("talismans")) { checkTalismans(export); }
				else if (args[2].equals("agathions")) { checkAgathions(export); }
				else if (args[2].equals("npc-casts")) { checkNpcCasts(export); }
				else if (args[2].equals("npc-auras")) { checkNpcAuras(export); }
				else if (args[2].equals("item-forms")) { checkItemForms(export); }
				else if (args[2].equals("support-profiles")) { checkNativeSupportProfiles(export, curriculum); }
				else if (args[2].equals("mixed-support")) { checkMixedSupportProfiles(export); }
				else if (args[2].equals("status-interactions")) { checkStatusInteractions(export); }
				else if (args[2].equals("reagents")) { checkReagents(export); }
				else if (args[2].equals("traps")) { checkTraps(export); }
				else if (args[2].equals("cubics")) { checkCubics(export); }
				else if (args[2].equals("npc-support")) { checkNpcSupport(export); }
				else if (args[2].equals("pet-food")) { checkPetFood(export); }
				else if (args[2].equals("pet-call")) { checkPetCall(export); }
				else if (args[2].equals("revival")) { checkRevival(export); }
				else if (args[2].equals("death-revival")) { checkDeathRevival(export); }
				else if (args[2].equals("abnormal-slots")) { checkBareSlots(export); }
				else if (args[2].equals("npc-hit-procs")) { checkNpcHitProcs(export); }
				else if (args[2].equals("npc-reflect")) { checkNpcReflect(export); }
				else if (args[2].equals("farm")) { checkFarm(planner, export); }
				else if (args[2].equals("raid-focus")) { checkRaidFocus(export); }
				else if (args[2].equals("raid-transfer")) { checkRaidTransfer(export, root, pin); }
				else if (args[2].equals("farm-transfer")) { checkFarmTransfer(export, root, pin); }
				else if (args[2].equals("attack-absorb")) { checkAttackAbsorb(export); }
				else if (args[2].equals("npc-front-area")) { checkNpcFrontArea(export, root, pin); }
				else if (args[2].equals("farm-roles")) { checkFarmRoles(curriculum, export); }
				else if (args[2].equals("raid-reflect-level")) { checkRaidReflectLevel(export); }
				else if (args[2].equals("received-procs")) { checkReceivedProcs(export); }
				else if (args[2].equals("weapon-procs")) { checkWeaponProcs(export); }
				else if (args[2].equals("random-weapon-cost")) { checkWeaponCosts(export); }
				else if (args[2].equals("option-triggers")) { checkOptionTriggers(export, eligible); }
				else if (args[2].equals("option-grants")) { checkOptionGrants(export); }
				else if (args[2].equals("npc-diseases")) { checkNpcDiseases(export); }
				else if (args[2].equals("armor-sets")) { checkArmorSets(export); }
				else if (args[2].equals("direct-item-ranks")) { checkDirectItemRanks(export); }
				else if (args[2].equals("npc-passives")) { checkNpcPassives(export); }
				else if (args[2].equals("npc-elements")) { checkNpcElements(export); }
				else if (args[2].equals("raid-reinforcements")) { checkRaidReinforcements(export); }
				else if (args[2].equals("raid-recovery")) { checkRaidRecovery(export); }
				else if (args[2].equals("field-lure")) { checkFieldLure(export); }
				else if (args[2].equals("field-support")) { checkFieldSupport(export); }
				else if (args[2].equals("kill-support")) { checkKillSupport(export); }
				else if (args[2].equals("field-morale")) { checkMorale(export); }
				else if (args[2].equals("raid-pair")) { checkRaidPair(export); }
				else if (args[2].equals("magic-resistance")) { checkMagicResistance(export); }
				else if (args[2].equals("social-pull")) { checkSocialPull(export); }
				else if (args[2].equals("ground-herbs")) { checkGroundHerbs(export); }
				else if (args[2].equals("maguen")) { checkMaguen(export); }
				else if (args[2].equals("foodless-pet")) { checkFoodlessPets(export); }
				else if (args[2].equals("npc-physical-power")) { checkNpcPhysicalPower(export); }
				else if (args[2].equals("raid-stats")) { checkRestoredRaidStats(root, pin, export); }
				else if (args[2].equals("stock-combat-items")) { checkRestoredStockItems(export); }
				else if (args[2].equals("stock-defence-heal")) { checkStockDefenceHeal(export); }
				else if (args[2].equals("stock-element-scrolls")) { checkStockElementScrolls(export); }
				else if (args[2].equals("seed-consumables")) { checkSeedConsumables(export); }
				else if (args[2].equals("naia-self-destruct")) { checkNaiaSelfDestruct(export); }
				else if (args[2].equals("seed-cures")) { checkSeedCures(export); }
				else if (args[2].equals("seed-worms")) { checkSeedWorms(export); }
				else if (args[2].equals("seed-worm-selection")) { checkSeedWormSelection(export); }
				else if (args[2].equals("raid-attack-speed")) { checkRaidAttackSpeed(export); }
				else if (args[2].equals("agathion-outsider")) { checkAgathionOutsider(export, stock); }
				else if (args[2].equals("stock-item-audit")) { checkStockItemAudit(export); }
				else if (args[2].equals("npc-corpse-summon")) { checkNpcCorpseSummon(export); }
				else if (args[2].equals("npc-monastery")) { checkNpcMonastery(export); }
				else if (args[2].equals("npc-dragon-valley-casts")) { checkDragonValleyRaidCasts(export); }
				else if (args[2].equals("npc-escalating-bleed")) { checkEscalatingBleed(export); }
				else if (args[2].equals("npc-combat-windows")) { checkNpcCombatWindows(export); }
				else if (args[2].equals("npc-ally-heal")) { checkNpcAllyHeal(export); }
				else if (args[2].equals("npc-action-seal")) { checkNpcActionSeal(export); }
				else if (args[2].equals("accessory-combat")) { checkAccessoryCombat(export); }
				else if (args[2].equals("accessory-recovery")) { checkAccessoryRecovery(export); }
				else if (args[2].equals("npc-received-counter")) { checkNpcReceivedCounter(export); }
				else if (args[2].equals("beast-training")) { checkBeastTraining(export); }
				else if (args[2].equals("legend-orc-focus")) { checkLegendOrcFocus(export); }
				else if (args[2].equals("pailaka-castle-support")) { checkPailakaCastleSupport(export); }
				else if (args[2].equals("beast-feeding")) { checkBeastFeeding(export); }
				else if (args[2].equals("zone-efficacy")) { checkZoneEfficacy(export); }
				else if (args[2].equals("accessory-masks")) { checkAccessoryMasks(export); }
				else if (args[2].equals("zone-hazards")) { checkZoneHazards(export); }
				else if (args[2].equals("silenos-spear")) { checkSilenosSpears(export); }
				else if (args[2].equals("zone-support")) { checkZoneSupport(export); }
				else if (args[2].equals("desert-heat")) { checkDesertHeat(export); }
				else if (args[2].equals("swamp-npc-zone")) { checkSwampNpcZone(export); }
				else if (args[2].equals("swamp-npc-forecast")) { checkSwampNpcForecast(export, root, pin); }
				else if (args[2].equals("raid-victory-zone")) { checkRaidVictoryZone(export); }
				else if (args[2].equals("naia-spore-zone")) { checkNaiaSporeZone(export); }
				else if (args[2].equals("sepulcher-hazards")) { checkSepulcherHazards(export); }
				else if (args[2].equals("sepulcher-paired-hazards")) { checkSepulcherPairedHazards(export); }
				else if (args[2].equals("received-heal-effect")) { checkReceivedHealEffect(export); }
				else if (args[2].equals("received-condition")) { checkReceivedCondition(export); }
				else if (args[2].equals("native-timing"))
				{
					final var field = checkQuietField(export);
					checkMasteryEnd(export, arena);
					require(field != null && field.outcome().equals("MEASURED"), "native root and AI quiet cast " + field);
				}
				else if (args[2].equals("zone-damage-forecast")) { checkZoneDamageForecast(export, root, pin); }
				else if (args[2].equals("zone-stat-forecast")) { checkZoneStatForecast(export, root, pin); }
				else if (args[2].equals("zone-walk-forecast")) { checkZoneWalkForecast(export, root, pin); }
				else if (args[2].equals("plains-ranged-forecast")) { checkPlainsRangedForecast(export, root, pin); }
				else if (args[2].equals("empty-rank-audit")) { checkEmptyRankAudit(export); }
				else if (args[2].equals("beast-growth-stages")) { checkBeastGrowthStages(export); }
				else if (args[2].equals("beast-spice-return")) { checkBeastSpiceReturn(export); }
				else if (args[2].equals("equipped-escape")) { checkEquippedEscape(export, root, pin); }
				else if (args[2].equals("deferred-imperial-tomb")) { checkDeferredImperialTomb(export); }
				else if (args[2].equals("chest-unlock")) { checkChestUnlock(export); }
				else if (args[2].equals("door-unlock")) { checkDoorUnlock(export); }
				else if (args[2].equals("option-source-audit")) { checkOptionSourceAudit(export); }
				else if (args[2].equals("stock-definition-audit"))
				{
					checkStockDefinitionAudit(export);
					checkDefinitionSourceBoundary(export);
					checkEmptyPassiveSourceAudit(export);
					checkServiceSourceAudit(export);
					checkActiveSourceAudit(export);
					checkLegacyMechanismAudit(export, stock);
				}
				else if (args[2].equals("zone-overlap")) { checkZoneOverlap(export); }
				else if (args[2].equals("epic-encounter-scope")) { checkEpicEncounterScope(export); }
				else if (args[2].equals("treykan-ritual")) { checkTreykanRitual(export); }
				else if (args[2].equals("gustav-window")) { checkGustavWindow(export); }
				else if (args[2].equals("pailaka-dragon-anger")) { checkPailakaDragonAnger(export); }
				else if (args[2].equals("latana-opening")) { checkLatanaOpening(export, root, pin); }
				else if (args[2].equals("pailaka-powder-keg")) { checkPailakaPowderKeg(export, root, pin); }
				else if (args[2].equals("chamber-treasure-phase")) { checkChamberTreasure(export); }
				else if (args[2].equals("chamber-treasure-spacing")) { checkChamberSpacing(export, root, pin); }
				else if (args[2].equals("raid-pair-recovery")) { checkRaidPairRecovery(export, root, pin); }
				else if (args[2].equals("pagan-keys"))
				{ checkNamedDoorKeys(export, "PAGAN_NAMED_DOOR_KEY", AcademyPaganKeys068.GATES, 1); }
				else if (args[2].equals("monastery-keys"))
				{ checkNamedDoorKeys(export, "MONASTERY_NAMED_DOOR_KEY", AcademyPaganKeys068.MONASTERY, 2); }
				else if (args[2].equals("pailaka-key")) { checkPailakaDoorKey(export); }
				else if (args[2].equals("crystal-keys"))
				{ checkNamedDoorKeys(export, "CRYSTAL_NAMED_DOOR_KEY", AcademyPaganKeys068.CRYSTAL, 2); }
				else if (args[2].equals("disciples-doors")) { checkDisciplesDoors(export); }
				else if (args[2].equals("unlock-consumers")) { checkUnlockConsumers(export, root, pin); }
				else if (args[2].equals("epic-subordinates")) { checkEpicSubordinates(export); }
				else if (args[2].equals("stock-npc-source-audit")) { checkStockNpcSources(export, true); }
				else if (args[2].equals("stock-retirement-audit"))
				{
					checkStockNpcSources(export, false);
					checkBareAbnormalDefinitions(export);
				}
				else if (args[2].equals("active-source-audit")) { checkActiveSourceAudit(export); }
				else if (args[2].equals("definition-source-boundary")) { checkDefinitionSourceBoundary(export); }
				else if (args[2].equals("empty-passive-source-audit")) { checkEmptyPassiveSourceAudit(export); }
				else if (args[2].equals("service-source-audit")) { checkServiceSourceAudit(export); }
				else if (args[2].equals("npc-putrefaction"))
				{
					checkNpcPutrefaction(export);
					checkCorrectedMaskSpecifications(export);
					checkStockItemAudit(export);
				}
				else if (args[2].equals("inventory-runes")) { checkInventoryRunes(export); }
				else if (args[2].equals("recovery-charms")) { checkRecoveryCharms(export); }
				else if (args[2].equals("primeval-feeding")) { checkPrimevalFeeding(export); }
				else if (args[2].equals("undying-auras")) { checkUndyingAuras(export); }
				else if (args[2].equals("undying-debuffs")) { checkUndyingDebuffs(export); }
				else if (args[2].equals("undying-pressure")) { checkUndyingPressure(export); }
				else if (args[2].equals("restored-npc-control")) { checkRestoredNpcControl(export); }
				else if (args[2].equals("periodic-raid-wave")) { checkPeriodicRaidWave(export); }
				else if (args[2].equals("summon-owner-threat")) { checkSummonOwnerThreat(export); }
				else if (args[2].equals("restored-npc-strikes")) { checkRestoredNpcStrikes(export); }
				else if (args[2].equals("restored-control-chains")) { checkRestoredControlChains(export); }
				else if (args[2].equals("restored-agathion-buffs")) { checkRestoredAgathionBuffs(export); }
				else if (args[2].equals("restored-agathion-taunt")) { checkRestoredAgathionTaunt(export); }
				else if (args[2].equals("npc-armor-piercing")) { checkNpcArmorPiercing(export); }
				else if (args[2].equals("npc-area-channel")) { checkNpcAreaChannel(export); }
				else if (args[2].equals("npc-attack-status")) { checkNpcAttackStatus(export); }
				else if (args[2].equals("npc-sustain-auras")) { checkNpcSustainAuras(export); }
				else if (args[2].equals("npc-golem-area")) { checkNpcGolemArea(export); }
				else if (args[2].equals("npc-stat-pressure")) { checkNpcStatPressure(export); }
				else if (args[2].equals("undying-area")) { checkUndyingArea(export); }
				else if (args[2].equals("ritual-corpse-area")) { checkRitualCorpseArea(export); }
				else if (args[2].equals("mist-of-oblivion")) { checkMistOfOblivion(export); }
				else { checkStatusSources(export); }
				System.out.print(export.substring(export.lastIndexOf("\nSUMMARY\t") + 1));
			}
			else if (args.length == 2) { check(stock, root); }
			else { throw new IllegalArgumentException("ACADEMY_068_UNKNOWN_COVERAGE_CHECK:" + args[2]); }
		}
		finally { ThreadPool.shutdown(); }
	}

	private static List<String> writeTargetedFrontier(String export, Path frozen) throws java.io.IOException
	{
		final var coverage = AcademyCoverage068.adaptivePlan(export, coverageLimits(), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		coverage.write(frozen);
		return coverage.eligible();
	}

	private record FrozenFrontier(List<String> objectives, java.util.Set<String> fixtures) { }

	private static FrozenFrontier writeVerifiedFrontier(String export, Path frozen) throws java.io.IOException
	{
		final var coverage = AcademyCoverage068.adaptivePlan(export, coverageLimits(), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final var delayedRows = export.lines().filter(line -> line.startsWith("SCENE\tEND_")).toList();
		require(delayedRows.stream().anyMatch(row -> row.startsWith("SCENE\tEND_ORDINARY_ACTION\t") && row.contains("_1170_"))
			&& delayedRows.stream().anyMatch(row -> row.startsWith("SCENE\tEND_CONDITIONAL_ACTION\t") && row.contains("_1170_"))
			&& delayedRows.stream().anyMatch(row -> row.startsWith("SCENE\tEND_SPOIL_BOMB_ACTION\t") && row.contains("_537_"))
			&& delayedRows.stream().filter(row -> row.startsWith("SCENE\tEND_SCROLL_ACTION\t") && row.contains("_791_")).count() == 4,
			"ordinary, conditional, spoil and male/female Forgotten Scroll end seeds");
		final var delayed = AcademyCoverage068.adaptivePlan(String.join("\n", delayedRows), coverageLimits(120),
			java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final long admittedWithBudget = delayedRows.stream().map(line -> Job.decode(line.split("\t", 3)[2]).recipe())
			.filter(recipe -> recipe.durationSeconds() <= coverageLimits(120).seconds()).count();
		require(delayed.eligible().size() == admittedWithBudget, "delayed rows reopen with adequate episode budget");
		for (String row : delayedRows)
		{
			final var source = Job.decode(row.split("\t", 3)[2]);
			final boolean admitted = coverage.fixtures().containsKey(Job.fixturePin(source.recipe()));
			require(admitted == (source.recipe().durationSeconds() <= coverageLimits().seconds()), "duration admission for delayed recipe");
		}
		coverage.write(frozen);
		return new FrozenFrontier(coverage.eligible(), java.util.Set.copyOf(coverage.fixtures().keySet()));
	}

	private static void checkFrozenFrontier(String export, Path frozen) throws java.io.IOException
	{
		final var expected = writeVerifiedFrontier(export, frozen);
		final var reloaded = AcademyCurriculumObjectives.readFrontier(frozen);
		require(reloaded.open().equals(expected.objectives())
			&& reloaded.fixtures().keySet().equals(expected.fixtures()), "coverage seeds selectable through the frozen frontier");
		System.out.println("ACADEMY_068 EXACT_FRONTIER jobs=" + reloaded.open().size());
	}

	private static void check(Path stock, Path root) throws Exception
	{
		final var arena = AcademyArena.ids().getFirst();
		final var setup = new AcademyScenarioSpec(List.of(
			new Actor(12, "ordinary", new Gear(List.of(new Piece(2, 0)), List.of(), Shot.SS, 12)), new Actor(16, "partial")),
			List.of(new Actor(14, "budget")), List.of(), "ordinary", List.of(new Status(1, 0, 1068, 1)));
		final var recipe = new Recipe(arena, new int[] { 0, 10 }, new int[] { 18 }, 12, 0, 87, "ordinary", 8, false, 91, setup);
		final var job = new Job(0, 0, 0, false, recipe);
		require(Job.decode(job.encode()).recipe().setup().equals(setup), "exact recipe round trip");
		require(Job.decode(job.encode()).recipe().fixtureSeed() == 91, "fixture seed");
		final var legacy = new Job(0, 0, 0, false, new Recipe("open", new int[] { 0 }, new int[] { 18 }, 12, 0, 87, "ordinary", 2, false));
		require(Job.decode(legacy.encode()).encode().equals(legacy.encode()), "legacy recipe round trip");
		final var planner = new AcademyCoverage068(arena);
		final var curriculum = AcademySkillCurriculum.load();
		final String pin = AcademyKnowledge.stockPin(stock, true);
		final String export = planner.export(curriculum, pin);
		require(planner.export(curriculum, pin).equals(export), "deterministic dry coverage export");
		checkSupplyCoverage(export);
		for (String axis : List.of("WEAPON_SA_CANDIDATE", "ARMOR_JEWEL_ID_CANDIDATE", "ITEM_ENCHANT_OPTION_CANDIDATE",
			"SET_SHIELD_CANDIDATE", "PHYSICAL_WEAPON_AUGMENT", "MAGIC_WEAPON_AUGMENT", "RING_AUGMENT", "EARRING_AUGMENT", "NECKLACE_AUGMENT",
			"ENCHANT_CURVE_CANDIDATE", "ELEMENT_STONE_POWER_CANDIDATE", "DYE_CLASS_CANDIDATE",
			"SUPPORT_PROFILE_NONE", "SUPPORT_PROFILE_PARTIAL", "SUPPORT_PROFILE_FULL",
			"ORDINARY_STATUS_SELF", "ORDINARY_STATUS_ALLY", "ORDINARY_STATUS_DEBUFF", "CHANNEL_NATIVE",
			"RAID_PARTY_TACTICS_6", "RAID_PARTY_TACTICS_7", "RAID_PARTY_TACTICS_8", "RAID_PARTY_TACTICS_9"))
		{ require(export.contains("\nSCENE\t" + axis + "\t"), "stock equipment seeds " + axis); }
		require(export.lines().filter(line -> line.startsWith("SCENE\t")).noneMatch(line ->
			line.contains("\tEPIC_") || line.contains("raid:") && !line.contains(";raid:stock;")), "raid-only coverage");
		final var epicForms = Pattern.compile("(?:;;|,)(?:18847|29103|29119):(?:83|85)(?:,|;|:)");
		require(export.lines().filter(line -> line.startsWith("SCENE\t")).noneMatch(line -> epicForms.matcher(line).find()),
			"ordinary, red and blue omit scripted epic forms");
		AcademyCourseStorage.seal(root.resolve("coverage-068.tsv"), export, AcademyCoverage068.EXPORT_LIMIT);
		checkFrozenFrontier(export, root.resolve("exact-frontier-068.tsv.gz"));
		final var stockCapabilities = root.resolve(AcademyCourseStorage.CAPABILITIES);
		if (Files.notExists(stockCapabilities)) { curriculum.writeCapabilities(stockCapabilities); }
		checkFutureLane(root);
		final var initial = new AcademyActors.WorldBaseline();
		try (var scene = AcademyActors.open(recipe, 0, 60, null, "ordinary"))
		{
			require(scene.left().get(0).getLevel() == 12 && scene.left().get(1).getLevel() == 16
				&& scene.right().getFirst().getLevel() == 14, "independent native PvP levels");
			final var focal = scene.left().getFirst();
			require(focal.getActiveWeaponItem().getId() == 2 && focal.getAutoSoulShot().contains(1835), "native exact gear and shot mode");
			final double before = focal.getPAtk(null);
			AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
			require(focal.isAffectedBySkill(1068) && focal.getPAtk(null) > before, "native Might ownership and PAtk consumer");
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_MIGHT patk=%.4f->%.4f%n", before, focal.getPAtk(null));
		}
		final var npcs = AcademyActors.ordinaryTemplates().stream().filter(npc -> npc.getLevel() >= 22 && npc.getLevel() <= 25)
			.map(npc -> new Npc(npc.getId(), npc.getLevel())).distinct().limit(2).toList();
		require(npcs.size() == 2, "stock NPC criteria");
		final var pve = new Recipe(arena, recipe.leftClasses(), new int[0], 12, 2, 87, "ordinary", 10, false, 91,
			new AcademyScenarioSpec(setup.left(), List.of(), npcs));
		checkExactLearning(root, pve, npcs);
		try (var scene = AcademyActors.open(pve, 0, 0, null, "ordinary"))
		{
			for (int i = 0; i < npcs.size(); i++)
			{
				require(scene.monsters().get(i).getId() == npcs.get(i).id()
					&& scene.monsters().get(i).getLevel() == npcs.get(i).level(), "exact native NPC outside legacy band");
			}
		}
		initial.requireRestored("ACADEMY_068_FIXTURE_CLEANUP");
		checkStockSet(arena);
		checkExactAugmentation(arena);
		checkExactElements(arena);
		checkNativeSupplies(arena, false);
		checkElixirs(export);
		checkSupportProfiles(planner, curriculum);
		checkStatusSources(export);
		checkNativeChannel(arena);
		checkNativeEnd(arena);
		checkCompoundEnd(arena);
		checkNativeRaidParty(planner);
		final var seed = SkillData.getInstance().getExactSkill(5760, 1);
		require(AcademyMechanics.bindings(seed).stream().anyMatch(b -> b.handler().equals("AbnormalState")),
			"native conditional slot has an observation binding");
		final var result = AcademyNativeEpisode.runBootstrapped(pve, true, null);
		require(!result.actions().isEmpty(), "representative exact PvE native receipts: " + result.outcome());
		System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_FIGHT actions=%d shots=%.0f outcome=%s%n",
			result.actions().size(), result.metrics().getOrDefault("shotsConsumed", 0d), result.outcome());
		initial.requireRestored("ACADEMY_068_FIGHT_CLEANUP");
		AcademyAdaptiveChecks.main(new String[0]);
		System.out.print(export.substring(export.lastIndexOf("\nSUMMARY\t") + 1));
		System.out.println("ACADEMY_068 EXACT_NATIVE_SETUP_OK");
	}

	private static void checkStatusSources(String export) throws Exception
	{
		if (org.l2jmobius.gameserver.config.GeneralConfig.CUSTOM_ITEMS_LOAD)
		{
			require(ItemData.getInstance().isAcademyEtcOverride(733)
				&& statusJobs(export, "ITEM_OVERRIDE_ACTION").stream().anyMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 733)
				&& statusJobs(export, "ITEM_ACTION_CANDIDATE").stream().noneMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 733),
				"enabled custom potion resolves deterministically outside the original item seed range");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		final var acquired = statusJobs(export, "ACQUIRED_STATUS").stream().filter(job ->
			job.recipe().leftClasses()[0] == 94 && job.recipe().setup().statuses().getFirst().id() == 1532
				&& job.recipe().setup().right().isEmpty()).findFirst().orElseThrow();
		final var item = statusJobs(export, "ITEM_STATUS").stream().filter(job ->
			job.recipe().setup().statuses().getFirst().itemId() == 735 && job.recipe().setup().right().isEmpty()).findFirst().orElseThrow();
		final var replacement = statusJobs(export, "STATUS_REPLACEMENT").stream().filter(job ->
			job.recipe().setup().statuses().getFirst().id() == 1068 && job.recipe().setup().right().isEmpty()).findFirst().orElseThrow();
		for (var job : List.of(acquired, item, replacement))
		{
			require(Job.decode(job.encode()).encode().equals(job.encode()), "exact status provider round trip");
			try (var scene = AcademyActors.open(job.recipe(), 0, 22, null, "ordinary"))
			{
				final var patient = scene.left().getFirst();
				final var status = job.recipe().setup().statuses().getLast();
				final var before = AcademyScenario066.stats(patient);
				if (status.acquire()) { require(patient.getKnownSkill(status.id()) == null, "conditional rank absent before setup"); }
				AcademyScenario066.applyStatusProgram(scene, job.recipe(), () -> false);
				final var info = patient.getEffectList().getBuffInfoBySkillId(status.id());
				require(info != null && info.isInUse() && info.getTime() > 0 && info.getSkill().getLevel() == status.rank()
					&& info.getEffector() == scene.left().get(status.source()), "exact native status source and rank");
				final String stat = status.acquire() ? "M_ATK" : status.itemId() > 0 ? "P_ATK_SPD" : "P_ATK";
				final double after = AcademyScenario066.stats(patient).get(stat);
				require(after > before.get(stat), "native status stat " + stat + " " + before.get(stat) + "/" + after);
				if (status.acquire())
				{ require(patient.getKnownSkill(status.id()) == info.getSkill(), "native acquired book rank"); }
				if (status.itemId() > 0)
				{ require(patient.getInventory().getInventoryItemCount(status.itemId(), -1) == 0, "status item stack debited"); }
				if (job == replacement)
				{
					final var weak = job.recipe().setup().statuses().getFirst();
					require(weak.source() != status.source() && weak.rank() < status.rank()
						&& patient.getEffectList().getBuffs().stream().filter(buff -> buff.getSkill().getId() == status.id()).count() == 1,
						"stronger rank replaced earlier owner in one abnormal slot");
				}
				System.out.println("ACADEMY_068 NATIVE_STATUS_SOURCE id=" + status.id() + ":" + status.rank() + " level=" + patient.getLevel()
					+ " acquire=" + status.acquire() + " item=" + status.itemId() + " " + stat + "=" + before.get(stat) + "->" + after);
			}
		}
		baseline.requireRestored("ACADEMY_068_STATUS_SOURCE_CLEANUP");
	}

	private static List<Job> statusJobs(String export, String axis)
	{
		return export.lines().filter(line -> line.startsWith("SCENE\t" + axis + "\t"))
			.map(row -> Job.decode(row.split("\t", 3)[2])).toList();
	}

	private static void checkRaidAttackSpeed(String export) throws Exception
	{
		require(!RaidLowHpAttackSpeed.belowThreshold(300, 1000) && RaidLowHpAttackSpeed.belowThreshold(299, 1000)
			&& !RaidLowHpAttackSpeed.belowThreshold(0, 1000), "ordinary raid attack speed threshold");
		require(export.lines().filter(line -> line.startsWith("RAID_ATTACK_SPEED_RANK\t")).count() == 10
			&& export.contains("\nRAID_ATTACK_SPEED_RANK\t6914\t3\tDUST_RIDER_ON_ATTACK\n"),
			"stock ranks and confirmed raid provider");
		final var baseline = new AcademyActors.WorldBaseline();
		for (boolean phase : List.of(false, true))
		{
			final var jobs = statusJobs(export, phase ? "RAID_ATTACK_SPEED_PHASE" : "RAID_ATTACK_SPEED_CONTROL");
			require(jobs.size() == 4 && jobs.stream().map(job -> job.recipe().leftClasses().length)
				.collect(java.util.stream.Collectors.toSet()).equals(Set.of(6, 7, 8, 9)), "ordinary raid sizes");
			for (var job : jobs)
			{
				final var recipe = job.recipe();
				final var boss = recipe.setup().npcs().getFirst();
				require(boss.id() == RaidLowHpAttackSpeed.BOSS && boss.level() == 84 && recipe.setup().encounter().equals("raid:stock")
					&& RaidLowHpAttackSpeed.belowThreshold(boss.hpPermille(), 1000) == phase
					&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(recipe)
					&& Job.decode(job.encode()).encode().equals(job.encode()), "exact threshold and stable raid fixture");
			}
			final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 6).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_RAID_ATTACK_SPEED_CLEANUP");
			require(result.outcome().equals("MEASURED"), "raid attack speed phase=" + phase + " " + result.outcome());
			final var metrics = result.metrics();
			final double before = metrics.getOrDefault("nativeRaidAttackSpeedDelayBefore", 0d);
			final double after = metrics.getOrDefault("nativeRaidAttackSpeedDelayAfter", 0d);
			final var component = AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream()
				.anyMatch(key -> key.contains(":Buff:") && key.endsWith(":SOURCE"));
			require(metrics.getOrDefault("nativeRaidAttackSpeedTriggerDamage", 0d) > 0
				&& metrics.getOrDefault("nativeRaidAttackSpeedTriggered", -1d) == (phase ? 1d : 0d)
				&& before > 0 && after > 0 && (phase ? after < before : after == before)
				&& component == phase && !result.actions().isEmpty(), "raid attack speed and native response " + result.outcome() + " " + metrics);
			if (phase)
			{
				final double factor = metrics.get("nativeRaidAttackSpeedAfter") / metrics.get("nativeRaidAttackSpeedBefore");
				require(Math.abs(factor - 1.3) < .02, "native attack speed factor " + factor);
			}
			else
			{
				require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("ATTACK_INTERVAL_MS") && atom.before() == atom.after()),
					"native unchanged attack interval above the threshold");
			}
			System.out.println("ACADEMY_068 NATIVE_RAID_ATTACK_SPEED phase=" + phase + " delay=" + before + "->" + after
				+ " actions=" + result.actions().size());
		}
	}

	private static void checkFarm(AcademyCoverage068 planner, String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var sample = statusJobs(export, "ORDINARY_NPC_TEMPLATE");
		require(sample.size() > 1 && sample.size() < AcademyActors.ordinaryTemplates().size()
			&& export.contains("BODY:ACTIVE:") && export.contains("BODY:PASSIVE:") && export.contains("LEVEL_STAT:"), "stock encounter sampling");
		for (int size = 1; size <= 9; size++)
		{
			final String prefix = size == 1 ? "FARM_SOLO" : "FARM_PARTY_" + size;
			final var single = statusJobs(export, prefix + "_SINGLE");
			final var pack = statusJobs(export, prefix + "_PACK");
			require(!single.isEmpty() && !pack.isEmpty(), "farm shape " + size);
			require(single.getFirst().recipe().leftClasses().length == size && single.getFirst().recipe().npcCount() == 1
				&& pack.getFirst().recipe().leftClasses().length == size && pack.getFirst().recipe().npcCount() > 1, "exact farm sizes " + size);
			if (size < AcademyScenarioSpec.MIN_RAID_PARTY) { continue; }
			final var raids = statusJobs(export, "RAID_PARTY_TACTICS_" + size);
			require(raids.stream().anyMatch(job -> job.recipe().npcCount() == 1)
				&& raids.stream().anyMatch(job -> job.recipe().npcCount() > 1), "ordinary raid with and without guards " + size);
		}
		for (String axis : List.of("FARM_SOLO_SINGLE", "FARM_PARTY_4_PACK"))
		{
			final boolean party = axis.endsWith("_PACK");
			final var jobs = statusJobs(export, axis);
			final var job = party ? jobs.stream().filter(candidate -> candidate.recipe().level() >= 76
				&& candidate.recipe().level() > candidate.recipe().setup().npcs().getFirst().level()).findFirst().orElseThrow() : jobs.getFirst();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			var result = AcademyNativeEpisode.runBootstrapped(job.recipe(), false, null, () -> false, objective, party ? 0 : objective.second());
			if (party && result.metrics().containsKey("trajectoryOpeningWithoutEffect"))
			{
				result = AcademyNativeEpisode.runBootstrapped(job.recipe(), false, null, () -> false, objective, objective.second());
			}
			final var opening = result.opening();
			require(opening != null && opening.receiptIndex() >= 0 && result.actions().stream().anyMatch(action -> action.effective() > 0),
				"native farm strike " + axis + " " + result.outcome() + " " + opening);
			final String policy = AcademyKnowledge.bare(opening.relation());
			require(AcademyKnowledge.policyRelation(objective.product(), opening.relation()) && policy.charAt(4) == (party ? 'G' : 'S'),
				"runtime farm domain " + opening.relation());
			require(!party || result.metrics().containsKey("trajectoryRoleOwner") && result.metrics().containsKey("trajectoryReceipt"),
				"native complementary farm role " + opening.relation() + " " + result.metrics());
			System.out.println("ACADEMY_068 NATIVE_FARM " + axis + " " + policy.split("\\|", 2)[0] + " actions=" + result.actions().size()
				+ " followup=" + result.metrics().containsKey("trajectoryReceipt"));
		}
		checkNativeRaidParty(planner);
		baseline.requireRestored("ACADEMY_068_FARM_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkFarmRoles(AcademySkillCurriculum curriculum, String export) throws Exception
	{
		final var expected = new java.util.HashSet<String>();
		for (var profession : curriculum.professions())
		{
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++) { expected.add(profession.id() + ":" + level); }
		}
		final var solo = new java.util.HashSet<String>();
		final var party = new java.util.HashSet<String>();
		final var partySizes = new java.util.HashSet<Integer>();
		Job light = null;
		Job support = null;
		for (String axis : List.of("FARM_ROLE_SOLO_SINGLE", "FARM_ROLE_SOLO_PACK", "FARM_ROLE_PARTY_SINGLE", "FARM_ROLE_PARTY_PACK"))
		{
			final var planned = statusJobs(export, axis);
			require(!planned.isEmpty(), "farm role axis " + axis);
			for (var job : planned)
			{
				final var recipe = job.recipe();
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				final int clazz = recipe.leftClasses()[0], level = recipe.level();
				final int size = recipe.leftClasses().length;
				require(objective.matchesFixture(recipe) && (size == 1) == axis.contains("_SOLO_")
					&& (recipe.npcCount() == 1) == axis.endsWith("_SINGLE"), "exact farm role fixture " + axis);
				final var book = curriculum.ordinaryBook(clazz, level);
				require((objective.first() == 0 || book.stream().anyMatch(s -> s.getId() == objective.first() && s.getLevel() == objective.firstRank()))
					&& (objective.second() == 0 || book.stream().anyMatch(s -> s.getId() == objective.second() && s.getLevel() == objective.secondRank())),
					"farm opening is acquired by this exact profession and level");
				require((size == 1 ? solo : party).add(clazz + ":" + level), "duplicate farm role fixture " + axis);
				if (size > 1)
				{
					require(recipe.leftClasses()[1] != clazz, "heterogeneous farm party");
					partySizes.add(size);
				}
				if (size == 1 && clazz == PlayerClass.FIGHTER.getId() && level == 1 && objective.single()) { light = job; }
				if (objective.support() && clazz == PlayerClass.CLERIC.getId() && level == 39) { support = job; }
			}
		}
		require(solo.equals(expected) && party.equals(expected) && partySizes.equals(java.util.Set.of(2, 3, 4, 5, 6, 7, 8, 9)),
			"exact solo and party farm profession-level coverage");
		require(light != null && support != null, "basic and heal farm fixtures");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(light, support))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyNativeEpisode.runBootstrapped(job.recipe(), false, null, () -> false, objective, objective.second());
			require(result.opening() != null && result.opening().receiptIndex() >= 0 && result.actions().stream().anyMatch(action -> action.effective() > 0),
				"native farm role opening " + job.objectiveId() + " " + result.outcome() + " " + result.metrics());
			require(!objective.support() || result.metrics().getOrDefault("effectiveHealing", 0d) > 0
				&& result.metrics().containsKey("trajectoryReceipt") && AcademyKnowledge.policyRelation(objective.product(), result.opening().relation()),
				"native farm healing and distinct member attack " + result.metrics());
			System.out.println("ACADEMY_068 NATIVE_FARM_ROLE " + job.objectiveId() + " actions=" + result.actions().size()
				+ " followup=" + result.metrics().containsKey("trajectoryReceipt"));
		}
		System.out.println("ACADEMY_068 FARM_ROLE_PAIRS solo=" + solo.size() + " party=" + party.size());
		baseline.requireRestored("ACADEMY_068_FARM_ROLE_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkRaidFocus(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var pinned = new java.util.HashSet<String>();
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			for (String kind : List.of("UNGUARDED_BOSS", "GUARDED_BOSS", "GUARD"))
			{
				final var job = statusJobs(export, "RAID_FOCUS_" + kind + "_" + size).getFirst();
				final var recipe = job.recipe();
				final var spec = recipe.setup();
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				require(recipe.leftClasses().length == size && spec.encounter().equals("raid:stock")
					&& (recipe.npcCount() == 1) == kind.equals("UNGUARDED_BOSS")
					&& (kind.equals("GUARD") ? spec.raidFocusSlot() > 0 : spec.raidFocusSlot() == 0)
					&& objective.matchesFixture(recipe) && pinned.add(Job.fixturePin(recipe))
					&& Job.decode(job.encode()).recipe().setup().equals(spec), "exact raid target and party cross " + kind + " " + size);
			}
		}
		for (String kind : List.of("UNGUARDED_BOSS", "GUARD"))
		{
			final var job = statusJobs(export, "RAID_FOCUS_" + kind + "_6").getFirst();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			var result = AcademyNativeEpisode.runBootstrapped(job.recipe(), false, null, () -> false, objective, objective.first());
			if (result.metrics().containsKey("trajectoryOpeningWithoutEffect"))
			{
				result = AcademyNativeEpisode.runBootstrapped(job.recipe(), false, null, () -> false, objective, objective.second());
			}
			final var opening = result.opening();
			require(opening != null && opening.receiptIndex() >= 0
				&& AcademyKnowledge.bare(opening.relation()).matches((kind.equals("GUARD") ? "RM[LNH]G" : "RB[LNH]S") + "\\|.*")
				&& AcademyKnowledge.policyRelation(AcademyKnowledge.Product.GROUP, opening.relation()),
				"native raid opening " + kind + " " + result.outcome() + " " + opening + " " + result.metrics());
			final var first = result.actions().get(opening.receiptIndex());
			require(result.metrics().getOrDefault("lessonRaidFocusTarget", -1d) == first.targetId()
				&& opening.relation().contains(":D") && AcademyAdaptivePlanner.trajectory(objective, result),
				"native raid focus sequence credited by consumer " + kind + " " + opening.relation() + " " + result.metrics());
			System.out.println("ACADEMY_068 NATIVE_RAID_FOCUS " + kind + " slot=" + job.recipe().setup().raidFocusSlot()
				+ " context=" + AcademyKnowledge.bare(opening.relation()).split("\\|", 2)[0] + " party=6 followup=true");
		}
		baseline.requireRestored("ACADEMY_068_RAID_FOCUS_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkRaidTransfer(String export, Path root, String stock) throws Exception
	{
		final var retired = Set.of(29056, 29057, 29058, 29060);
		require(retired.stream().allMatch(id -> !AcademyActors.combatNpcAvailable(id)
			&& export.contains("\nNPC_SOURCE_UNAVAILABLE\t" + id + "\tLEGACY_ICE_QUEEN_")), "legacy Ice Queen sources are retired");
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tRAID_TRANSFER_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var limits = coverageLimits();
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, limits, java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final Path pinFile = root.resolve("raid-transfer-frontier.tsv.gz");
		plan.write(pinFile);
		final var frozen = AcademyCurriculumObjectives.readFrontier(pinFile);
		require(frozen.open().equals(plan.eligible()) && frozen.open().size() == 8 && frozen.fixtures().size() == 16,
			"frozen counterpart field for eight ordinary raid party and guard crosses");
		final var crosses = new java.util.HashSet<String>();
		for (String id : frozen.open())
		{
			final var objective = AcademyObjectivePlan.decode(id);
			final var a = frozen.fixtures().get(objective.fixturePin(Phase.FIT));
			final var b = frozen.fixtures().get(objective.fixturePin(Phase.BLIND_CHOICE));
			final var first = a.setup().npcs().getFirst();
			final var second = b.setup().npcs().getFirst();
			require(objective.matchesTransfer(a, b) && crosses.add(a.leftClasses().length + ":" + (a.npcCount() > 1))
				&& objective.fixturePin(Phase.FIT).equals(objective.fixturePin(Phase.QUALIFICATION))
				&& NpcData.getInstance().getTemplate(first.id()).getBasePDef() < NpcData.getInstance().getTemplate(second.id()).getBasePDef()
				&& java.util.stream.Stream.concat(a.setup().npcs().stream(), b.setup().npcs().stream())
					.allMatch(npc -> AcademyActors.combatNpcAvailable(npc.id())), "ordinary raid transfer mechanically varied pair " + id);
			AcademyObjectivePlan.objective(limits, new Job(0, 0, 0, false, Job.schedule(a, 11, 8, false, false), Phase.FIT, id));
			AcademyObjectivePlan.objective(limits, new Job(0, 0, 1, false, Job.schedule(a, 12, 8, true, false), Phase.QUALIFICATION, id));
			AcademyObjectivePlan.objective(limits, new Job(0, 0, 2, false, Job.schedule(b, 13, 8, true, false), Phase.BLIND_CHOICE, id));
		}
		final var objective = frozen.open().stream().map(AcademyObjectivePlan::decode)
			.filter(o -> o.leftSize() == AcademyScenarioSpec.MIN_RAID_PARTY && o.rightSize() > 1).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var fitRecipe = Job.schedule(frozen.fixtures().get(objective.fixturePin()), 7321, 8, false, false);
		for (int id : retired)
		{
			final var npc = NpcData.getInstance().getTemplate(id);
			final var setup = new AcademyScenarioSpec(fitRecipe.setup().left(), List.of(), List.of(new Npc(id, npc.getLevel())),
				"raid:stock", List.of());
			final var archived = new Recipe(fitRecipe.arena(), fitRecipe.leftClasses(), new int[0], fitRecipe.level(), 1, 0,
				fitRecipe.loadout(), 8, false, fitRecipe.fixtureSeed(), setup);
			try (var unexpected = AcademyActors.open(archived, 0, objective.distance(), objective.weaponFamily(), objective.encounter()))
			{ throw new AssertionError("unissued raid or guard entered the native fixture " + id); }
			catch (AcademyActors.Unsupported refusal)
			{ require(refusal.getMessage().equals("ACADEMY_NPC_SOURCE_UNAVAILABLE"), "exact refusal before actor creation " + id); }
		}
		final var fit = AcademyNativeEpisode.runBootstrapped(fitRecipe, false, null, () -> false, objective, objective.second());
		require(fit.opening() != null && fit.opening().receiptIndex() >= 0 && AcademyAdaptivePlanner.trajectory(objective, fit),
			"native donor boss and companion " + fit.outcome() + " " + fit.opening() + " " + fit.metrics());
		final String relation = fit.opening().relation();
		final String signature = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/ORDINARY_RAID_TRANSFER");
		final String body = AcademyCampaignLearning.render(signature, signature, stock, List.of("GROUP\t" + relation + "\t1\t24\t24"),
			AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var blindRecipe = Job.schedule(frozen.fixtures().get(objective.blindFixturePin()), 9479, 8, true, false);
		final var blind = AcademyNativeEpisode.runBootstrapped(blindRecipe, false, model, () -> false, objective, null);
		require(blind.opening() != null && blind.opening().receiptIndex() >= 0 && blind.opening().relation().equals(relation)
			&& blind.opening().compared() && blind.opening().skillId() == objective.second()
			&& blind.metrics().getOrDefault("trajectoryApplied", 0d) == 1d && AcademyAdaptivePlanner.trajectory(objective, blind),
			"native frozen GROUP on a different boss " + blind.outcome() + " " + blind.opening() + " " + blind.metrics());
		baseline.requireRestored("ACADEMY_068_RAID_TRANSFER_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.println("ACADEMY_068 RAID_TRANSFER ordinaryBoss=" + fitRecipe.setup().npcs().getFirst().id()
			+ " holdoutBoss=" + blindRecipe.setup().npcs().getFirst().id() + " party=6 guarded=true crosses=" + crosses.size()
			+ " data=FIXTURE_ONLY relation=" + relation + " followup=true");
	}

	private static void checkFarmTransfer(String export, Path root, String stock) throws Exception
	{
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tFARM_TRANSFER_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var limits = coverageLimits();
		final var planned = AcademyCoverage068.adaptivePlan(excerpt, limits, Set.of(), Map.of(), Map.of());
		final Path frontier = root.resolve("farm-transfer-frontier.tsv.gz");
		planned.write(frontier);
		final var frozen = AcademyCurriculumObjectives.readFrontier(frontier);
		require(frozen.open().equals(planned.eligible()) && frozen.open().size() == 18 && frozen.fixtures().size() == 36,
			"frozen farm transfer single/pack by size 1 to 9");
		final var crosses = new java.util.HashSet<String>();
		final var baseline = new AcademyActors.WorldBaseline();
		for (String id : frozen.open())
		{
			final var objective = AcademyObjectivePlan.decode(id);
			final var a = frozen.fixtures().get(objective.fixturePin(Phase.FIT));
			final var b = frozen.fixtures().get(objective.fixturePin(Phase.BLIND_CHOICE));
			final int size = objective.leftSize(), enemies = objective.rightSize();
			require(objective.matchesTransfer(a, b) && !objective.matchesTransfer(a, a)
				&& crosses.add(size + ":" + enemies), "distinct lawful farm transfer " + id);
			final var fitRecipe = Job.schedule(a, 7321, 8, false, false);
			final var blindRecipe = Job.schedule(b, 9479, 8, true, false);
			AcademyObjectivePlan.objective(limits, new Job(0, 0, 0, false, fitRecipe, Phase.FIT, id));
			AcademyObjectivePlan.objective(limits, new Job(0, 0, 1, false, Job.schedule(a, 7771, 8, true, false), Phase.QUALIFICATION, id));
			AcademyObjectivePlan.objective(limits, new Job(0, 0, 2, false, blindRecipe, Phase.BLIND_CHOICE, id));
			if (size != 1 && size != 3 || enemies != (size == 1 ? 1 : 2)) { continue; }
			final var fit = AcademyNativeEpisode.runBootstrapped(fitRecipe, false, null, () -> false, objective, objective.second());
			require(fit.opening() != null && fit.opening().receiptIndex() >= 0
				&& (!objective.trajectory() || AcademyAdaptivePlanner.trajectory(objective, fit)),
				"native farm donor opening " + fit.outcome() + " " + fit.opening() + " " + fit.metrics());
			final String relation = fit.opening().relation();
			final String signature = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/FARM_TRANSFER/" + size);
			final String body = AcademyCampaignLearning.render(signature, signature, stock,
				List.of(objective.product().name() + "\t" + relation + "\t1\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
			final var blind = AcademyNativeEpisode.runBootstrapped(blindRecipe, false, model, () -> false, objective, null);
			require(blind.opening() != null && blind.opening().receiptIndex() >= 0 && blind.opening().relation().equals(relation)
				&& blind.opening().compared() && blind.opening().skillId() == objective.second()
				&& (!objective.trajectory() || blind.metrics().getOrDefault("trajectoryApplied", 0d) == 1d
					&& AcademyAdaptivePlanner.trajectory(objective, blind)),
				"native frozen farm policy on a different encounter " + blind.outcome() + " " + blind.opening() + " " + blind.metrics());
			System.out.println("ACADEMY_068 FARM_TRANSFER party=" + size + " enemies=" + enemies + " product=" + objective.product()
				+ " donor=" + a.setup().npcs().getFirst().id() + " holdout=" + b.setup().npcs().getFirst().id() + " data=FIXTURE_ONLY");
		}
		baseline.requireRestored("ACADEMY_068_FARM_TRANSFER_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcCasts(String export) throws Exception
	{
		final var normal = npcCastJob(export, "NPC_CAST_ORDINARY", 20090, 4032);
		final var buff = npcCastJob(export, "NPC_CAST_ORDINARY", 20550, 4029);
		final var raid = npcCastJob(export, "NPC_CAST_RAID", 25007, 4178);
		for (String axis : List.of("NPC_CAST_BLUE", "NPC_CAST_RED", "NPC_CAST_GROUP", "NPC_CAST_RAID_MINION"))
		{ require(export.contains("\nSCENE\t" + axis + "\t"), "planned NPC confrontation axis " + axis); }
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(normal, buff, raid))
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var npc = recipe.setup().npcs().get(cast.source());
			require(Job.decode(job.encode()).encode().equals(job.encode()), "NPC cast fixture round trip");
			require(job != raid || recipe.setup().left().size() >= AcademyScenarioSpec.MIN_RAID_PARTY, "ordinary raid has six or more players");
			final var result = AcademyScenario066.runBootstrapped(recipe, AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			final String caster = job == raid ? "@NPC_CAST:RB" : "@NPC_CAST:" + npc.id() + ":" + npc.level() + ":";
			require(result.outcome().equals("MEASURED") && result.opening().relation().contains(caster)
				&& AcademyKnowledge.validComponentContext(result.opening().relation()),
				"bound NPC cast " + npc + " " + result.outcome() + " " + result.atoms());
			require(result.atoms().stream().anyMatch(atom -> atom.skillId() == cast.id() && atom.rank() == cast.rank() && atom.sourceId() != atom.ownerId()
				&& atom.sourceId() == result.metrics().get("primitiveSourceId")), "native NPC atom names the NPC as source");
			if (job == buff)
			{
				require(result.atoms().stream().anyMatch(atom -> atom.targetId() == atom.sourceId()
					&& atom.scope().equals("GENERAL") && atom.after() > atom.before()), "stock NPC self effect");
			}
			else { require(result.metrics().get("nativeNpcHpDamage") > 0, "stock NPC damage changed the player pool"); }
			System.out.println("ACADEMY_068 NATIVE_NPC_CAST npc=" + npc.id() + ":" + npc.level() + " skill=" + cast.id() + ":" + cast.rank()
				+ " allied=" + recipe.setup().left().size() + " loss=" + result.metrics().get("nativeNpcHpDamage") + " atoms=" + result.atoms().size());
		}
		final var recipe = normal.recipe();
		final var setup = recipe.setup();
		final var wrong = new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses(),
			new AcademyScenarioSpec.NpcCast(0, 0, 4032, 4));
		final var rejected = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed(), recipe.loadout(), recipe.durationSeconds(), false, recipe.fixtureSeed(), wrong);
		require(AcademyNativeEpisode.runBootstrapped(rejected, false, null).outcome().equals("UNSUPPORTED_EXACT_NPC_CAST_RANK_OR_TARGET"),
			"rank outside that NPC's stock book is refused");
		baseline.requireRestored("ACADEMY_068_NPC_CAST_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static Job npcCastJob(String export, String axis, int npcId, int skillId)
	{
		return statusJobs(export, axis).stream().filter(job ->
		{
			final var setup = job.recipe().setup();
			return setup.npcCast().id() == skillId && setup.npcs().get(setup.npcCast().source()).id() == npcId;
		}).findFirst().orElseThrow();
	}

	private static void checkNpcAuras(String export) throws Exception
	{
		for (String axis : List.of("ORDINARY", "BLUE", "RED", "GROUP", "RAID"))
		{ require(export.contains("\nSCENE\tNPC_AURA_" + axis + "\t"), "planned NPC aura axis " + axis); }
		final var group = statusJobs(export, "NPC_AURA_GROUP").stream().filter(job -> job.recipe().setup().npcCast().id() == 4033).findFirst().orElseThrow();
		final var raid = npcCastJob(export, "NPC_AURA_RAID", 25019, 4172);
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(group, raid))
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var npc = recipe.setup().npcs().get(cast.source());
			require(job != raid || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY, "aura raid has six or more players");
			final var result = AcademyScenario066.runBootstrapped(recipe, AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && AcademyKnowledge.validComponentContext(result.opening().relation()),
				"bound NPC aura " + npc + " " + result.outcome() + " " + result.atoms());
			final var victims = result.atoms().stream().filter(atom -> atom.skillId() == cast.id() && atom.rank() == cast.rank()
				&& atom.sourceId() == result.metrics().get("primitiveSourceId") && atom.operation().equals("HP") && atom.after() < atom.before())
				.map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet());
			require(victims.size() >= 2 && victims.contains(result.metrics().get("primitiveTargetId").intValue())
				&& victims.stream().anyMatch(target -> result.recipients().get(target) == AcademyCampaign.Recipient.SECONDARY_ENEMY)
				&& result.metrics().get("nativeNpcHpDamage") > 0, "native NPC aura damaged the selected bot and additional players");
			System.out.println("ACADEMY_068 NATIVE_NPC_AURA npc=" + npc.id() + ":" + npc.level() + " skill=" + cast.id() + ":" + cast.rank()
				+ " allied=" + recipe.leftClasses().length + " victims=" + victims.size() + " focusLoss=" + result.metrics().get("nativeNpcHpDamage"));
		}
		baseline.requireRestored("ACADEMY_068_NPC_AURA_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcFrontArea(String export, Path root, String stock) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		for (String axis : List.of("ORDINARY", "GROUP", "BLUE", "RED", "RAID"))
		{ require(export.contains("\nSCENE\tNPC_FRONT_AREA_" + axis + "\t"), "planned front area " + axis); }
		final var group = statusJobs(export, "NPC_FRONT_AREA_GROUP").stream()
			.filter(job -> job.recipe().setup().npcCast().id() == 4477).findFirst().orElseThrow();
		final var raid = npcCastJob(export, "NPC_FRONT_AREA_RAID", 25528, 5265);
		require(raid.recipe().setup().encounter().equals("raid:stock")
			&& raid.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY, "front area normal raid 6+");
		for (var job : List.of(group, raid))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.metrics().get("nativeNpcHpDamage") > 0,
				"front area native cast " + job.objectiveId() + " " + result.outcome());
			final double stockBurst = result.metrics().getOrDefault("nativeNpcStockBurstAmount", 0d);
			final double danger = result.metrics().getOrDefault("nativeNpcStockSupportDangerMs", -1d);
			require(stockBurst > 0 && danger >= 0 && !result.metrics().containsKey("nativeNpcBurstSupportDangerMs"),
				"native cast projects support risk before verified learning " + result.metrics());
			System.out.println("ACADEMY_068 NATIVE_STOCK_NPC_BURST encounter=" + job.recipe().setup().encounter()
				+ " skill=" + objective.first() + " amount=" + stockBurst + " supportDangerMs=" + danger);
			final var victims = result.atoms().stream().filter(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
				&& atom.sourceId() == result.metrics().get("primitiveSourceId") && atom.operation().equals("HP") && atom.after() < atom.before())
				.map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(victims.contains(result.metrics().get("primitiveTargetId").intValue())
				&& victims.stream().anyMatch(target -> result.recipients().get(target) == AcademyCampaign.Recipient.SECONDARY_ENEMY)
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":HP:SECONDARY_ENEMY") && entry.getValue() < 0),
				"front area natives hit the anchor and additional targets; projection " + values);
			System.out.println("ACADEMY_068 NATIVE_NPC_FRONT_AREA " + job.recipe().setup().encounter() + " party=" + job.recipe().leftClasses().length
				+ " skill=" + objective.first() + ":" + objective.firstRank() + " victims=" + victims.size());
			if (job == raid)
			{
				final String domain = result.metrics().keySet().stream()
					.filter(key -> key.startsWith(AcademyTactics.NPC_BURST_STOCK))
					.map(key -> key.substring(AcademyTactics.NPC_BURST_STOCK.length())).findFirst().orElseThrow();
				final String feature = "K@" + objective.first() + ":" + objective.firstRank() + "@NPC_BURST:" + domain
					+ "!" + AcademyKnowledge.NPC_BURST_FACTOR;
				checkNpcBurstReplay(root, stock, job, objective, feature, 1d);
			}
		}
		final var noTarget = SkillData.getInstance().getExactSkill(22130, 1);
		require(export.contains("\nBLOCKED_ITEM_TARGET\t20768\t22130\t1\tItemSkills/Skill.getTargetList/NO_TARGET_HANDLER\n")
			&& export.contains("\nGAP\t22130\t1\t-1\tAbnormalState\tUNRESOLVED\t")
			&& noTarget.getTargetList(null, false, null).isEmpty(), "item cast edge blocked, exact rank retains unresolved applications");
		baseline.requireRestored("ACADEMY_068_NPC_FRONT_AREA_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcBurstReplay(Path root, String stock, Job job, AcademyObjectivePlan.Objective objective,
		String feature, double estimate) throws Exception
	{
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/NPC_BURST");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + estimate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var recipe = job.recipe();
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), false, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		require(replay.outcome().equals("MEASURED")
			&& replay.metrics().getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, estimate), 0d) == 1d
			&& replay.metrics().containsKey("nativeNpcBurstSupportDangerMs"),
			"announced raid burst reaches the support and BLIND forecasts " + replay.outcome() + " " + replay.metrics());
		System.out.println("ACADEMY_068 NATIVE_NPC_BURST " + feature + " factor=" + estimate
			+ " supportDangerMs=" + replay.metrics().get("nativeNpcBurstSupportDangerMs"));
	}

	private static void checkItemForms(String export) throws Exception
	{
		final var gear = statusJobs(export, "EQUIPPED_FORM_ENTRY").stream().filter(job -> job.recipe().leftClasses()[0] == 0
			&& job.recipe().setup().left().getFirst().gear().pieces().stream().anyMatch(piece -> piece.id() == 20972)).findFirst().orElseThrow();
		final var scroll = statusJobs(export, "CONSUMABLE_FORM_ENTRY").stream().filter(job -> job.recipe().leftClasses()[0] == 0
			&& AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 10131).findFirst().orElseThrow();
		final var gearAttack = statusJobs(export, "EQUIPPED_FORM_RANK").stream().filter(job -> job.recipe().leftClasses()[0] == 0
			&& job.recipe().setup().npcs().size() == 1 && job.recipe().level() >= 20 && AcademyObjectivePlan.decode(job.objectiveId()).first() == 23211
			&& job.recipe().setup().left().getFirst().gear().pieces().stream().anyMatch(piece -> piece.id() == 20972)).findFirst().orElseThrow();
		final var scrollAttack = statusJobs(export, "CONSUMABLE_FORM_RANK").stream().filter(job -> job.recipe().leftClasses()[0] == 0
			&& job.recipe().setup().npcs().size() == 1 && AcademyObjectivePlan.decode(job.objectiveId()).first() == 584
			&& job.recipe().setup().statuses().getFirst().itemId() == 10131).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(gear, scroll, gearAttack, scrollAttack))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final boolean equipped = job == gear || job == gearAttack;
			final boolean entry = job == gear || job == scroll;
			final int form = equipped ? 20003 : 1;
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && AcademyKnowledge.validComponentContext(result.opening().relation()),
				"exact item form " + objective.id() + " " + result.outcome() + " " + result.atoms());
			if (entry)
			{
				require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("FORM_" + form) && atom.before() == 0 && atom.after() == 1),
					"native form state change");
				if (!equipped)
				{ require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_10131_COST") && atom.before() - atom.after() == 1), "native form scroll debit"); }
			}
			else
			{
				require(result.opening().relation().contains(":" + form + ":") && result.atoms().stream().anyMatch(atom -> atom.skillId() == objective.first()
					&& atom.rank() == objective.firstRank() && atom.operation().equals("HP") && atom.after() < atom.before()), "exact form bar rank caused native damage");
			}
			System.out.println("ACADEMY_068 NATIVE_ITEM_FORM form=" + form + " skill=" + objective.first() + ":" + objective.firstRank()
				+ " level=" + job.recipe().level() + " entry=" + entry + " atoms=" + result.atoms().size());
		}
		baseline.requireRestored("ACADEMY_068_ITEM_FORM_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkAgathions(String export) throws Exception
	{
		final var visualIds = java.util.stream.IntStream.concat(java.util.stream.IntStream.rangeClosed(23141, 23152),
			java.util.stream.IntStream.of(23181)).toArray();
		for (int id : visualIds)
		{
			require(export.contains("\nGAP\t" + id + "\t1\t-1\tIntrinsic\tAGATHION_PRESENTATION\t"), "exact stock performance disposition " + id);
		}
		final var summonedJob = agathionDragon(export, "AGATHION_SUMMON");
		final var buffJob = agathionDragon(export, "AGATHION_CONDITIONAL");
		final var releaseJob = agathionDragon(export, "AGATHION_RELEASE");
		final var baseline = new AcademyActors.WorldBaseline();
		final var opening = AcademyScenario066.runBootstrapped(summonedJob.recipe(), AcademyObjectivePlan.decode(summonedJob.objectiveId()),
			0, null, () -> false);
		require(opening.outcome().equals("MEASURED") && opening.atoms().stream().anyMatch(atom ->
			atom.handler().equals("SummonAgathion") && atom.operation().equals("AGATHION_STATE") && atom.before() == 0 && atom.after() == 1575),
			"native agathion state receipt " + opening.outcome() + " " + opening.atoms());
		final var recipe = buffJob.recipe();
		require(Job.decode(buffJob.encode()).encode().equals(buffJob.encode()), "exact agathion assembly round trip");
		try (var scene = AcademyActors.open(recipe, 0, 22, WeaponType.NONE, "ordinary"))
		{
			final var owner = scene.left().getFirst();
			final var spell = owner.getKnownSkill(23182);
			require(spell != null && spell.getLevel() == 1 && spell.requiredAgathionId() == 1575
				&& owner.getAgathionId() == 0 && !spell.checkCondition(owner, owner, false, false), "stock gate before summoning");
			AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
			require(owner.getAgathionId() == 1575 && spell.checkCondition(owner, owner, false, false), "stock gate after summoning");
			final double before = owner.getRunSpeed();
			final var buff = AcademyScenario066.measure(scene, recipe, spell, AcademyScenario066.Target.SELF, null, () -> false);
			final double after = owner.getRunSpeed();
			require(buff.outcome().equals("MEASURED") && owner.isAffectedBySkill(23182) && after > before
				&& buff.opening().relation().contains(":AGATHION:1575@"), "native conditioned skill " + buff.outcome() + " " + buff.atoms());
			final var release = AcademyObjectivePlan.decode(releaseJob.objectiveId());
			final var dismissed = AcademyScenario066.measure(scene, releaseJob.recipe(), owner.getKnownSkill(release.first()),
				AcademyScenario066.Target.SELF, null, () -> false);
			require(dismissed.outcome().equals("MEASURED") && dismissed.atoms().stream().anyMatch(atom ->
				atom.handler().equals("UnsummonAgathion") && atom.operation().equals("AGATHION_STATE") && atom.before() == 1575 && atom.after() == 0)
				&& owner.getAgathionId() == 0 && !spell.checkCondition(owner, owner, false, false),
				"native release and restored condition " + dismissed.outcome() + " " + dismissed.atoms());
			System.out.println("ACADEMY_068 NATIVE_AGATHION bracelet=20970 state=0->1575->0 buff=23182:1 runSpeed=" + before + "->" + after);
		}
		baseline.requireRestored("ACADEMY_068_AGATHION_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static Job agathionDragon(String export, String axis)
	{
		return statusJobs(export, axis).stream().filter(job -> !job.recipe().setup().right().isEmpty()
			&& job.recipe().setup().left().getFirst().gear().pieces().getFirst().id() == 20970).findFirst().orElseThrow();
	}

	private static void checkTalismans(String export) throws Exception
	{
		final var expected = new java.util.TreeSet<>(ItemData.getInstance().getAllArmors().stream()
			.filter(AcademyEquipment066::talisman).map(armor -> armor.getId()).toList());
		final var planned = new java.util.TreeSet<>(statusJobs(export, "TALISMAN_EQUIP").stream()
			.map(job -> job.recipe().setup().left().getFirst().gear().pieces().getLast().id()).toList());
		require(!expected.isEmpty() && expected.equals(planned), "all stock talisman equip candidates");
		final var low = talismanPower(export, "TALISMAN_INSUFFICIENT");
		final var last = talismanPower(export, "TALISMAN_LAST_CHARGE");
		final var full = talismanPower(export, "TALISMAN_ACTION");
		final var initial = new AcademyActors.WorldBaseline();
		for (var job : List.of(full, last, low))
		{
			require(Job.decode(job.encode()).encode().equals(job.encode()), "talisman exact mana round trip");
			final var recipe = job.recipe();
			final var piece = recipe.setup().left().getFirst().gear().pieces().getLast();
			final var exact = SkillData.getInstance().getExactSkill(3271, 1);
			final long openingTime = System.nanoTime();
			try (var scene = AcademyActors.open(recipe, 0, 22, WeaponType.NONE, "ordinary", false, exact, false, null))
			{
				final var actor = scene.left().getFirst();
				final var skill = actor.getKnownSkill(3271);
				final var item = AcademyTactics.equippedTalisman(actor, skill);
				require(item != null && skill == exact && !actor.isSkillDisabled(skill) && !actor.isAlikeDead()
					&& System.nanoTime() - openingTime >= java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(item.getEquipReuseDelay()),
					"stock equip grant and cooldown before opponents enter the scene");
				final int beforeMana = item.getMana();
				require(beforeMana == (piece.mana() > 0 ? piece.mana() : item.getTemplate().getDuration()), "exact native starting talisman mana");
				final double attack = actor.getPAtk(null);
				final var result = AcademyScenario066.measure(scene, recipe, skill, AcademyScenario066.Target.SELF, null, () -> false);
				if (job != low)
				{
					require(result.outcome().equals("MEASURED") && result.atoms().stream().anyMatch(a ->
						a.operation().equals("TALISMAN_9914_MANA_COST") && a.before() == beforeMana && a.before() - a.after() == item.useSkillDisTime()),
						"native talisman debit " + result.outcome() + " " + result.atoms());
					if (job == last)
					{
						require(actor.getInventory().getItemByItemId(9914) == null && actor.getKnownSkill(3271) == null && actor.getPAtk(null) == attack,
							"native expiry revokes the skill and stops the cast after the final debit");
					}
					else { require(item.isEquipped() && actor.getPAtk(null) > attack, "native talisman buff changes physical attack"); }
				}
				else
				{
					require(result.outcome().equals("UNSUPPORTED_NATIVE_TALISMAN_MANA_INSUFFICIENT")
						&& item.getMana() == piece.mana() && actor.getPAtk(null) == attack,
						"native refusal leaves talisman charge and stats " + result.outcome());
				}
				System.out.println("ACADEMY_068 NATIVE_TALISMAN id=9914 skill=3271:1 outcome=" + result.outcome() + " mana="
					+ beforeMana + "->" + item.getMana() + " P_ATK=" + attack + "->" + actor.getPAtk(null));
			}
		}
		initial.requireRestored("ACADEMY_068_TALISMAN_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static Job talismanPower(String export, String axis)
	{
		return statusJobs(export, axis).stream().filter(job -> job.recipe().setup().right().isEmpty()
			&& job.recipe().setup().left().getFirst().gear().pieces().getLast().id() == 9914).findFirst().orElseThrow();
	}

	private static void checkBeastShots(String export) throws Exception
	{
		final var jobs = statusJobs(export, "LINKED_BEAST_SHOT");
		final var items = new java.util.TreeSet<Integer>();
		for (var job : jobs)
		{
			items.add(job.recipe().setup().left().getFirst().beastShots().item());
			require(Job.decode(job.encode()).encode().equals(job.encode()), "beast shot recipe round trip");
		}
		require(items.equals(java.util.Set.of(0, 6645, 6646, 6647, 20332, 20333, 20334)), "all native beast shot items and uncharged control");
		final var chosen = new java.util.LinkedHashMap<Integer, Job>();
		for (var job : jobs)
		{
			if (!job.recipe().setup().right().isEmpty()) { continue; }
			final var shots = job.recipe().setup().left().getFirst().beastShots();
			if (shots.source().pet() && shots.item() == 6645 && !shots.automatic()
				|| !shots.source().pet() && shots.automatic() && (shots.item() == 6646 || shots.item() == 6647))
			{
				if (shots.count() == 0) { chosen.putIfAbsent(-shots.item(), job); }
				else if (shots.count() == 64) { chosen.putIfAbsent(shots.item(), job); }
			}
		}
		require(chosen.keySet().equals(java.util.Set.of(6645, -6646, 6646, 6647)), "targeted native beast witnesses");
		final var initial = new AcademyActors.WorldBaseline();
		for (var job : chosen.values())
		{
			final var shots = job.recipe().setup().left().getFirst().beastShots();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var cost = result.atoms().stream().filter(a -> a.operation().equals("BEAST_SHOT_" + shots.item() + "_COST")).findFirst();
			require(result.outcome().equals("MEASURED") && cost.isPresent() == (shots.count() > 0),
				"linked native attack and owner stack debit " + shots + " " + result.outcome() + " " + result.atoms());
			System.out.println("ACADEMY_068 NATIVE_BEAST_SHOT item=" + shots.item() + " mode=" + shots.mode() + " auto=" + shots.automatic()
				+ " source=" + shots.source() + " spell=" + objective.first() + ":" + objective.firstRank()
				+ " debit=" + cost.map(a -> a.before() - a.after()).orElse(0d));
		}
		initial.requireRestored("ACADEMY_068_BEAST_SHOT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkLinkedStatus(String export) throws Exception
	{
		final var jobs = statusJobs(export, "LINKED_STATUS");
		final var queen = jobs.stream().filter(job ->
		{
			final var status = job.recipe().setup().statuses().getFirst();
			return status.id() == 4700 && status.sourceLink().id() == 1331 && job.recipe().setup().right().isEmpty();
		}).findFirst().orElseThrow();
		final var hatchling = jobs.stream().filter(job ->
		{
			final var status = job.recipe().setup().statuses().getFirst();
			return status.id() == 4711 && status.sourceLink().id() == 3500 && job.recipe().setup().right().isEmpty();
		}).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(queen, hatchling))
		{
			require(Job.decode(job.encode()).encode().equals(job.encode()), "linked status recipe round trip");
			final var recipe = job.recipe();
			final var status = recipe.setup().statuses().getFirst();
			try (var scene = AcademyActors.open(recipe, 0, 22, null, "ordinary"))
			{
				final var owner = scene.left().get(status.source());
				final var source = owner.getSummon();
				final var patient = status.recipientLink() == null ? scene.left().get(status.recipient()) : source;
				final String stat = source.isPet() ? "P_DEF" : "P_ATK";
				final double before = source.isPet() ? patient.getPDef(null) : patient.getPAtk(null);
				final String digestBefore = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final var info = patient.getEffectList().getBuffInfoBySkillId(status.id());
				final double after = source.isPet() ? patient.getPDef(null) : patient.getPAtk(null);
				require(info != null && info.getEffector() == source && info.getSkill().getLevel() == status.rank()
					&& info.isInUse() && info.getTime() > 0 && after > before, "linked native status from stock companion");
				require(!digestBefore.equals(AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup())),
					"linked state is part of the opening digest");
				System.out.println("ACADEMY_068 NATIVE_LINKED_STATUS skill=" + status.id() + ":" + status.rank()
					+ " source=" + status.sourceLink() + " ownerLevel=" + owner.getLevel() + " " + stat + "=" + before + "->" + after);
			}
		}
		baseline.requireRestored("ACADEMY_068_LINKED_STATUS_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkElixirs(String export) throws Exception
	{
		final var jobs = export.lines().filter(row -> row.startsWith("SCENE\tELIXIR_")).map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		final var byItem = new java.util.TreeMap<Integer, java.util.Set<Integer>>();
		for (var job : jobs)
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var skill = SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
			require(objective.matchesFixture(job.recipe()) && skill.matchesScalarLevelRange(job.recipe().level()), "elixir scene has lawful level and domain");
			byItem.computeIfAbsent(objective.itemId(), _ -> new java.util.TreeSet<>()).add(job.recipe().level());
		}
		final var expected = new java.util.TreeSet<Integer>();
		for (var action : AcademyConsumables066.definitions())
		{
			if (!action.elixir()) { continue; }
			expected.add(action.item());
			final var levels = action.elixirLevels();
			require(!levels.isEmpty() && new java.util.HashSet<>(List.of(levels.getFirst(), levels.getLast())).equals(byItem.get(action.item())),
				"both legal boundaries represented for elixir " + action.item());
		}
		require(!expected.isEmpty() && byItem.keySet().equals(expected), "every supported elixir has a scene");
		final var initial = new AcademyActors.WorldBaseline();
		final var actions = java.util.Map.of(8622, "HP", 8630, "MP", 14699, "CP");
		final var levels = java.util.Map.of(8622, 19, 8630, 51, 14699, 76);
		for (int item : List.of(8622, 8630, 14699))
		{
			final var job = jobs.stream().filter(j -> j.objectiveId().endsWith((item == 14699 ? "@p11+" : "@o11+") + item)
				&& j.recipe().level() == levels.get(item)).findFirst().orElseThrow();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			final var recovery = result.atoms().stream().filter(atom -> atom.operation().equals(actions.get(item)) && atom.after() > atom.before()
				&& atom.sourceId() == atom.ownerId() && atom.targetId() == atom.ownerId()).findFirst().orElse(null);
			final double reuse = result.atoms().stream().filter(atom -> atom.operation().equals("ELIXIR_GROUP_REUSE_MS"))
				.mapToDouble(atom -> atom.after()).findFirst().orElse(0);
			require(result.outcome().equals("MEASURED") && recovery != null && reuse > 0
				&& result.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_" + item + "_COST") && atom.before() - atom.after() == 1),
				"native elixir " + item + " recovery, item debit and shared reuse: " + result.outcome() + " " + result.atoms());
			System.out.println("ACADEMY_068 NATIVE_ELIXIR item=" + item + " level=" + job.recipe().level() + " pool="
				+ recovery.operation() + " change=" + (recovery.after() - recovery.before()) + " reuseMs=" + reuse);
		}
		final var first = jobs.stream().filter(j -> j.objectiveId().endsWith("@o11+8622") && j.recipe().level() == 19).findFirst().orElseThrow();
		final var setup = new AcademyScenarioSpec(List.of(new Actor(20, "ordinary")), List.of(), first.recipe().setup().npcs());
		final var illegal = new Recipe(first.recipe().arena(), first.recipe().leftClasses(), new int[0], 20, 1,
			first.recipe().seed(), "ordinary", 8, false, first.recipe().fixtureSeed(), setup);
		final String objective = AcademyObjectivePlan.id("n-1", 0, 20, 20, 2287, 1, 2287, 1, 22, WeaponType.SWORD) + "@o11+8622";
		final var rejected = AcademyScenario066.runBootstrapped(illegal, AcademyObjectivePlan.decode(objective), 0, null, () -> false);
		require(rejected.outcome().equals("UNSUPPORTED_ELIXIR_NATIVE_CASTER_CONDITION") && rejected.atoms().isEmpty(), "no item debit outside the native level range");
		System.out.println("ACADEMY_068 ELIXIR_RANGE_OK ids=" + byItem.size() + " scenes=" + jobs.size());
		initial.requireRestored("ACADEMY_068_ELIXIR_CLEANUP");
	}

	private static void checkSupplyCoverage(String export)
	{
		final var selected = new java.util.TreeSet<Integer>();
		for (String row : export.lines().filter(line -> line.startsWith("SCENE\tEXACT_STOCK_")).toList())
		{
			final var fields = row.split("\t", 3);
			final var job = Job.decode(fields[2]);
			final var gear = job.recipe().setup().left().getFirst().gear();
			require(Job.decode(job.encode()).encode().equals(job.encode()), "exact supply recipe round trip");
			if (fields[1].equals("EXACT_STOCK_AMMUNITION"))
			{
				require(gear.shot() == Shot.NONE && gear.supplies().size() == 1, "exact ammo fixture");
				continue;
			}
			selected.add(gear.shotId());
			if (fields[1].equals("EXACT_STOCK_MAGIC_SHOT"))
			{
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				final var skill = SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
				require(skill != null && skill.useSpiritShot(), "exact magic shot fixture must cast a spell");
			}
		}
		require(selected.equals(new java.util.TreeSet<>(AcademyEquipment066.shotSources().stream().map(s -> s.item().getId()).toList())),
			"all admitted stock shot sources get a fixture");
		require(selected.contains(1835) && export.contains("\nGAP\t2039\t1\t-1\tIntrinsic\tSTOCK_SHOT_CHARGE\tSoulShots\n")
			&& export.contains("\nSCENE\tEXACT_STOCK_AMMUNITION\t"), "direct shot consumer and native ammunition routes");
	}

	private static void checkNativeSupplies(String arena, boolean pvp) throws Exception
	{
		final var initial = new AcademyActors.WorldBaseline();
		final var weapons = ItemData.getInstance().getAllWeapons().stream().filter(AcademyEquipment066::candidate)
			.filter(w -> w.getCrystalTypePlus() == CrystalType.NONE).sorted(java.util.Comparator.comparingInt(Weapon::getId)).toList();
		final var bow = weapons.stream().filter(w -> w.getItemType() == WeaponType.BOW && w.getSoulShotCount() > 0).findFirst().orElseThrow();
		final var staff = weapons.stream().filter(w -> w.isMagicWeapon() && w.getSpiritShotCount() > 0
			&& (w.getItemType() == WeaponType.BLUNT || w.getItemType() == WeaponType.SWORD)).findFirst().orElseThrow();
		final var arrows = ItemData.getInstance().getAllEtcItems().stream().filter(i -> AcademyEquipment066.ammunitionFits(bow, i) && !i.isForNpc())
			.min(java.util.Comparator.comparingInt(i -> i.getId())).orElseThrow();
		final var target = new Npc(18550, 50);
		for (int id : pvp ? new int[] { 0, 1835, 5790, 21851 } : new int[] { 1835, 5790, 21851 })
		{
			final var mode = id == 0 ? Shot.NONE : AcademyEquipment066.shotSources().stream()
				.filter(s -> s.item().getId() == id).findFirst().orElseThrow().mode();
			final boolean magic = mode != Shot.SS;
			final var weapon = magic ? staff : bow;
			final var gear = new Gear(List.of(new Piece(weapon.getId(), 0)), magic ? List.of() : List.of(new Supply(arrows.getId(), 12)),
				mode, id == 0 ? 0 : 24, List.of(), id);
			final var right = pvp ? List.of(new Actor(18, "ordinary", new Gear(List.of(), List.of(), Shot.NONE, 0))) : List.<Actor>of();
			final var recipe = new Recipe(arena, new int[] { magic ? 10 : 0 }, pvp ? new int[] { 0 } : new int[0], 19, pvp ? 0 : 1,
				68070, "ordinary", 9, false, 68070, new AcademyScenarioSpec(List.of(new Actor(19, "ordinary", gear)), right, pvp ? List.of() : List.of(target)));
			try (var scene = AcademyActors.open(recipe, 0, magic ? 120 : 300, weapon.getItemType(), "ordinary"))
			{
				final var actor = scene.left().getFirst();
				require(actor.getAutoSoulShot().equals(id == 0 ? java.util.Set.of() : java.util.Set.of(id)), "only the exact charge source enabled");
				final var openingShot = org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.directShotMode(
					org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.directShotFlags(actor.getActiveWeaponInstance()), magic);
				require(openingShot.name().equals(mode.name()), "native opening shot matches profile " + mode);
				final var spell = magic ? AcademyTactics.trainingSkill(actor, 1177) : null;
				require(!magic || spell != null && spell.useSpiritShot(), "native Wind Strike");
				final var action = AcademyScenario066.measure(scene, recipe, spell, AcademyScenario066.Target.ENEMY, null, () -> false);
				final var atoms = action.atoms();
				final var shotDebits = atoms.stream().filter(a -> a.operation().startsWith("SHOT_") && a.operation().endsWith("_COST")).toList();
				require(action.outcome().equals("MEASURED") && (id == 0 ? shotDebits.isEmpty() : shotDebits.size() == 1
					&& shotDebits.getFirst().operation().equals("SHOT_" + id + "_COST") && shotDebits.getFirst().before() == 24
					&& shotDebits.getFirst().after() < 24) && (magic || atoms.stream().anyMatch(a ->
						a.operation().equals("AMMUNITION_" + arrows.getId() + "_COST") && a.before() == 12 && a.after() < a.before())),
					"native exact stack charge and attack: " + id + " " + action.outcome() + " " + atoms);
				System.out.println("ACADEMY_068 NATIVE_STOCK_SUPPLY_OK domain=" + (pvp ? "PVP" : "PVE") + " mode=" + mode + " id=" + id
					+ " debits=" + atoms.stream().filter(a -> a.handler().equals("StockCombatSupply"))
						.map(a -> a.operation() + ":" + (a.before() - a.after())).toList());
			}
		}
		final var invalid = new Gear(List.of(new Piece(bow.getId(), 0)), List.of(), Shot.SS, 12, List.of(), 1463);
		final var wrongGrade = new Recipe(arena, new int[] { 0 }, new int[0], 19, 1, 68070, "ordinary", 9, false, 68070,
			new AcademyScenarioSpec(List.of(new Actor(19, "ordinary", invalid)), List.of(), List.of(target)));
		try (var scene = AcademyActors.open(wrongGrade, 0, 300, bow.getItemType(), "ordinary"))
		{ throw new AssertionError("wrong grade stock shot accepted"); }
		catch (AcademyActors.Unsupported expected) { require(expected.getMessage().equals("EXACT_STOCK_SHOT_CONDITION:1463"), "typed grade refusal"); }
		initial.requireRestored("ACADEMY_068_STOCK_SUPPLY_CLEANUP");
	}

	private static void checkCompoundEnd(String arena) throws Exception
	{
		checkCompoundEnd(arena, false);
	}

	private static void checkCompoundEnd(String arena, boolean shockOnly) throws Exception
	{
		final var bomb = SkillData.getInstance().getExactSkill(537, 1);
		final var shock = SkillData.getInstance().getExactSkill(791, 1);
		require(AcademyScenario066.safeCast(bomb) && AcademyScenario066.safeCast(shock)
			&& AcademyAcquisition066.hasForgottenScroll(shock), "stock compound end definition admission");
		final var npc = shockOnly ? new Npc(21002, 56) : AcademyActors.ordinaryTemplates().stream()
			.filter(t -> t.getLevel() >= 48 && t.getLevel() <= 55 && t.getBaseHpMax() > 2000)
			.findFirst().map(t -> new Npc(t.getId(), t.getLevel())).orElseThrow();
		final var refusedSetup = new AcademyScenarioSpec(List.of(new Actor(80, "ordinary")), List.of(), List.of(npc));
		final var refused = new Recipe(arena, new int[] { 132 }, new int[0], 80, 1, 68069, "ordinary", 12, false, 68069, refusedSetup);
		try (var scene = AcademyActors.open(refused, 0, 22, WeaponType.RAPIER, "ordinary"))
		{
			final var actor = scene.left().getFirst();
			require(AcademyAcquisition066.prepare(actor, shock).equals("NATIVE_SCROLL_CONDITION") && actor.getKnownSkill(791) == null
				&& actor.getInventory().getInventoryItemCount(10595, -1) == 0, "native scroll level condition enforced before inventory funding");
		}
		for (var skill : shockOnly ? List.of(shock) : List.of(bomb, shock))
		{
			final boolean spoil = skill == bomb;
			final int level = spoil ? 85 : 81;
			final var setup = new AcademyScenarioSpec(List.of(new Actor(level, "ordinary")), List.of(), List.of(npc));
			final int profession = spoil ? 117 : 132;
			final boolean mastery = AcademyScenario066.hasOrdinarySkillMastery(PlayerClass.getPlayerClass(profession), level);
			final var recipe = new Recipe(arena, new int[] { profession }, new int[0], level, 1, 68069, "ordinary",
				AcademyScenario066.endObservationSeconds(skill, mastery), false, 68069, setup);
			for (int attempt = 0; ; attempt++)
			{
				try (var scene = AcademyActors.open(recipe, 0, 22, spoil ? WeaponType.BLUNT : WeaponType.RAPIER, "ordinary"))
				{
					final var actor = scene.left().getFirst();
					final var enemy = scene.monsters().getFirst();
					if (spoil) { require(AcademyTactics.trainingSkill(actor, 537) == bomb, "Fortune Seeker exact Spoil Bomb rank"); }
					else
					{
						require(actor.getKnownSkill(791) == null, "Lightning Shock absent from ordinary book");
						require(actor.getInventory().getInventoryItemCount(10595, -1) == 0, "no initial Forgotten Scroll");
					}
					final var result = AcademyScenario066.measure(scene, recipe, skill, AcademyScenario066.Target.ENEMY, null, () -> false);
					final String trace = result.outcome() + ": " + result.atoms().stream()
						.map(a -> a.scope() + "/" + a.operation() + "/" + a.before() + "->" + a.after()).toList();
					final boolean expired = result.atoms().stream().anyMatch(a -> a.operation().equals("STATUS_EXPIRED"));
					if (attempt < 2 && !expired && result.atoms().stream().anyMatch(a -> a.skillId() == skill.getId()
						&& a.targetId() == enemy.getObjectId() && a.after() == 1
						&& (a.operation().equals("RESIST") || a.operation().equals("CONTINUOUS_RESIST")))) { continue; }
					require(result.outcome().equals("MEASURED") && expired, "compound native expiry " + skill.getId() + " " + trace);
					final String child = spoil ? "HP_CHILD_5430_1_" : "STATUS_CHILD_6092_1_";
					require(result.atoms().stream().anyMatch(a -> a.scope().equals("END") && a.handler().equals("CallSkill")
						&& a.skillId() == skill.getId() && a.rank() == 1 && a.targetId() == enemy.getObjectId()
						&& a.operation().startsWith(child) && (spoil ? a.before() > a.after() : a.after() > a.before())),
						"compound native child " + skill.getId() + " " + trace);
					if (spoil)
					{
						require(enemy.getSpoilerObjectId() == actor.getObjectId() && result.atoms().stream().anyMatch(a ->
							a.operation().equals("SPOIL_MARK") && a.targetId() == enemy.getObjectId() && a.after() == 1), "native spoil mark " + trace);
					}
					else
					{
						require(actor.getKnownSkill(791) == shock && actor.getInventory().getInventoryItemCount(10595, -1) == 0
							&& result.atoms().stream().anyMatch(a -> a.operation().equals("SOUL_COST") && a.before() > a.after())
							&& enemy.isParalyzed(), "native scroll payment, soul debit and child control " + trace);
					}
					System.out.println("ACADEMY_068 NATIVE_COMPOUND_OK skill=" + skill.getId() + ":1 npc=" + npc.id() + ":" + npc.level()
						+ " actorLevel=" + level + " " + trace);
					break;
				}
			}
		}
	}

	private static void checkNativeEnd(String arena) throws Exception
	{
		final var anchor = SkillData.getInstance().getExactSkill(1170, 13);
		require(AcademyScenario066.endObservationSeconds(anchor) >= 8 && AcademyScenario066.safeCast(anchor), "exact end rank admission");
		final var npc = AcademyActors.ordinaryTemplates().stream().filter(template -> template.getId() == 20207 && template.getLevel() == 26)
			.map(template -> new Npc(template.getId(), template.getLevel())).findFirst().orElseThrow();
		final var setup = new AcademyScenarioSpec(List.of(new Actor(74, "ordinary")), List.of(), List.of(npc));
		final var recipe = new Recipe(arena, new int[] { 13 }, new int[0], 74, 1, 68068, "ordinary", 12, false, 68068, setup);
		for (int attempt = 0; attempt < 3; attempt++)
		{
			try (var scene = AcademyActors.open(recipe, 0, 43, WeaponType.BLUNT, "ordinary"))
			{
				final var actor = scene.left().getFirst();
				final var enemy = scene.monsters().getFirst();
				require(AcademyTactics.trainingSkill(actor, 1170) == anchor, "lawful Anchor rank");
				final double rate = org.l2jmobius.gameserver.model.stats.Formulas.trainingEffectRate(actor, enemy, anchor, false);
				require(rate >= 70, "native Anchor fixture effect chance: " + rate);
				final var result = AcademyScenario066.measure(scene, recipe, anchor, AcademyScenario066.Target.ENEMY, null, () -> false);
				if (result.atoms().stream().anyMatch(atom -> atom.phase().equals("TRIAL") && atom.operation().equals("RESIST") && atom.after() == 1)
					&& result.atoms().stream().noneMatch(atom -> atom.operation().equals("STATUS_EXPIRED")))
				{ continue; }
				final var child = enemy.getEffectList().getBuffInfoBySkillId(6091);
				require(result.outcome().equals("MEASURED") && result.atoms().stream().anyMatch(atom -> atom.operation().equals("STATUS_EXPIRED"))
					&& result.atoms().stream().anyMatch(atom -> atom.scope().equals("END") && atom.handler().equals("CallSkill")
						&& atom.skillId() == 1170 && atom.rank() == 13 && atom.targetId() == enemy.getObjectId()
						&& atom.operation().startsWith("STATUS_CHILD_6091_1_") && atom.after() > atom.before())
					&& child != null && child.getEffector() == actor && child.getSkill().getLevel() == 1 && enemy.isParalyzed(),
					"native Anchor child after expiry: " + result.outcome() + " child=" + (child != null) + " atoms="
						+ result.atoms().stream().map(atom -> atom.scope() + "/" + atom.operation() + "/" + atom.after()).toList());
				System.out.println("ACADEMY_068 NATIVE_END_OK parent=1170:13 child=6091:1 npc=20207:26 chance=" + rate);
				return;
			}
		}
		throw new AssertionError("three independent native Anchor casts resisted");
	}

	private static void checkNativeRaidParty(AcademyCoverage068 planner) throws Exception
	{
		final var byLevel = new java.util.TreeMap<Integer, java.util.ArrayList<List<Npc>>>();
		for (var boss : NpcData.getInstance().getTemplates(t -> t.isType("RaidBoss") && t.isTargetable() && !t.isUndying()
			&& !t.isFlying() && t.getLevel() >= 45 && t.getLevel() <= 60).stream().sorted(java.util.Comparator.comparingInt(NpcTemplate::getId)).toList())
		{
			final var roster = AcademyCoverage068.bossRoster(boss);
			if (roster.size() > 1) { byLevel.computeIfAbsent((int) boss.getLevel(), _ -> new java.util.ArrayList<>()).add(roster); }
		}
		final var rosters = byLevel.values().stream().filter(group -> group.size() >= 2).findFirst().orElseThrow();
		final var first = planner.raidScene(rosters.getFirst(), 6, 68068);
		try
		{
			planner.raidScene(rosters.getFirst(), 5, 68068);
			throw new AssertionError("exact recipe accepted five bots");
		}
		catch (IllegalArgumentException expected) { require(expected.getMessage().equals("ACADEMY_EXACT_ROSTER"), "exact raid size guard"); }
		final var legacyFive = new Recipe(first.arena(), java.util.Arrays.copyOf(first.leftClasses(), 5), new int[0],
			first.level(), first.npcCount(), first.seed(), "ordinary", 8, false);
		final var refusedFive = AcademyNativeEpisode.runBootstrapped(legacyFive, true, null, () -> false,
			AcademyObjectivePlan.decode(AcademyObjectivePlan.id("gb", first.leftClasses()[0], first.level(), first.level(), 0, 0,
				3, 1, AcademyCoverage068.RAID_OPENING_DISTANCE, WeaponType.SWORD) + "@t6" + first.npcCount()), null);
		require(refusedFive.outcome().equals("UNSUPPORTED_ACADEMY_RAID_PARTY"), "native five-bot rejection");
		final var epic = NpcData.getInstance().getTemplates(t -> t.isType("GrandBoss") && t.getLevel() > 0).getFirst();
		final var forged = new Recipe(first.arena(), first.leftClasses(), new int[0], first.level(), 1, 68068, "ordinary", 8, false, 68068,
			new AcademyScenarioSpec(first.setup().left(), List.of(), List.of(new Npc(epic.getId(), epic.getLevel())), "raid:stock", List.of()));
		require(AcademyNativeEpisode.runBootstrapped(forged, true, null).outcome().equals("UNSUPPORTED_EXACT_STOCK_BOSS_ROSTER_UNAVAILABLE"),
			"native rejects epic under stock raid name");
		final var freya = new Recipe(first.arena(), new int[] { 0 }, new int[0], 85, 1, 68068, "ordinary", 8, false, 68068,
			new AcademyScenarioSpec(List.of(new Actor(85, "ordinary")), List.of(), List.of(new Npc(18847, 85)), "ordinary", List.of()));
		require(AcademyNativeEpisode.runBootstrapped(freya, true, null).outcome().equals("UNSUPPORTED_ACADEMY_RAID_SCOPE"),
			"native rejects Freya's Monster template");
		String shared = null;
		int rank = 0;
		for (var roster : rosters.subList(0, 2))
		{
			final var recipe = planner.raidScene(roster, 6, 68068);
			try (var scene = AcademyActors.open(recipe, 0, AcademyCoverage068.RAID_OPENING_DISTANCE, WeaponType.SWORD, "raid:stock"))
			{
				final var actor = scene.left().getFirst();
				final var target = scene.monsters().getFirst();
				require(target instanceof RaidBoss && target.getId() == roster.getFirst().id() && actor.getParty().getMembers().size() == 6
					&& scene.monsters().size() == roster.size() && scene.monsters().subList(1, roster.size()).stream().allMatch(minion -> minion.getLeader() == target),
					"native ordinary boss, six bots and authentic minions");
				actor.setTarget(target);
				target.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(target, actor));
				actor.setCurrentHp(.35 * actor.getMaxHp());
				final var skill = AcademyTactics.trainingSkill(actor, 3);
				final var key = AcademyTactics.policyKey(AcademyKnowledge.Product.GROUP, actor, target, null, skill, false);
				require(key.contains("@RBNG|") && AcademyKnowledge.policyRelation(AcademyKnowledge.Product.GROUP, key),
					"native group key for ordinary raid: " + key);
				require(shared == null || shared.equals(key), "different raid IDs share the same tactical key");
				shared = key;
				rank = skill.getLevel();
			}
		}
		final var objective = AcademyObjectivePlan.decode(AcademyObjectivePlan.id("gb", first.leftClasses()[0], first.level(), first.level(),
			0, 0, 3, rank, AcademyCoverage068.RAID_OPENING_DISTANCE, WeaponType.SWORD) + "@t6" + first.npcCount());
		final var result = AcademyNativeEpisode.runBootstrapped(first, false, null, () -> false, objective, 3);
		require(result.opening() != null && result.opening().relation().equals(shared) && result.opening().receiptIndex() >= 0
			&& result.metrics().containsKey("trajectoryRoleOwner") && result.actions().stream().anyMatch(action -> action.effective() > 0),
			"native raid group opening: " + result.outcome()
				+ " opening=" + result.opening() + " metrics=" + result.metrics());
		System.out.println("ACADEMY_068 NATIVE_RAID_PARTY_OK bosses=" + rosters.get(0).getFirst().id() + "," + rosters.get(1).getFirst().id()
			+ " party=6 actions=" + result.actions().size() + " transfer_key=RBNG followup=" + result.metrics().containsKey("trajectoryReceipt"));
	}

	private static void checkNativeChannel(String arena) throws Exception
	{
		final var volcano = SkillData.getInstance().getExactSkill(1419, 1);
		final var npc = AcademyActors.ordinaryTemplates().stream().filter(template -> template.getLevel() == 79)
			.map(template -> new Npc(template.getId(), template.getLevel())).findFirst().orElseThrow();
		final var setup = new AcademyScenarioSpec(List.of(new Actor(80, "ordinary")), List.of(), List.of(npc));
		final var recipe = new Recipe(arena, new int[] { 94 }, new int[0], 80, 1, 68068, "ordinary", 10, false, 68068, setup);
		try (var scene = AcademyActors.open(recipe, 0, 65, null, "ordinary"))
		{
			final var actor = scene.left().getFirst();
			final var enemy = scene.monsters().getFirst();
			final long before = actor.getInventory().getInventoryItemCount(8876, -1);
			final var result = AcademyScenario066.measure(scene, recipe, volcano, AcademyScenario066.Target.GROUND, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native channel objective: " + result.outcome());
			require(result.atoms().stream().anyMatch(atom -> atom.scope().equals("CHANNELING")
				&& atom.handler().equals("MagicalDamage") && atom.operation().equals("HP") && atom.after() < atom.before()),
				"Volcano actually hit via the natively scheduled child");
			require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("MP_CHANNEL_COST")
				&& atom.before() - atom.after() == 80), "native Volcano MP tick debit");
			require(before - actor.getInventory().getInventoryItemCount(8876, -1) == 1, "native Magic Symbol debit");
			require(!actor.getSkillChannelizer().isChanneling() && !enemy.getSkillChannelized().isChannelized(), "native channel retired");
			System.out.println("ACADEMY_068 NATIVE_CHANNEL_OK skill=1419 tickMp=80 item=8876");
		}
	}

	private static void checkSupportProfiles(AcademyCoverage068 planner, AcademySkillCurriculum curriculum) throws Exception
	{
		final var unbuffed = planner.supportProfile(curriculum, 88, true, 0, 68068);
		final var full = planner.supportProfile(curriculum, 88, true, 6, 68068);
		require(Job.decode(new Job(0, 0, 0, false, full).encode()).recipe().setup().equals(full.setup()), "retained status codec");
		double attack, defence, mp;
		try (var scene = AcademyActors.open(unbuffed, 0, 60, null, "ordinary"))
		{
			AcademyScenario066.applyStatusProgram(scene, unbuffed, () -> false);
			final var focal = scene.left().getFirst();
			require(focal.getEffectList().getBuffCount() == 0, "unbuffed control");
			attack = focal.getPAtk(null);
			defence = focal.getPDef(null);
			mp = scene.left().get(1).getCurrentMp();
		}
		try (var scene = AcademyActors.open(full, 0, 60, null, "ordinary"))
		{
			AcademyScenario066.applyStatusProgram(scene, full, () -> false);
			final var focal = scene.left().getFirst();
			final var source = scene.left().get(1);
			require(focal.getEffectList().getBuffCount() == full.setup().statuses().size() && focal.getPAtk(null) > attack
				&& focal.getPDef(null) > defence && source.getCurrentMp() < mp, "lawful full profile, actual stock stats and MP debit");
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_PROFILE retained=%d patk=%.2f->%.2f pdef=%.2f->%.2f mp=%.2f->%.2f%n",
				focal.getEffectList().getBuffCount(), attack, focal.getPAtk(null), defence, focal.getPDef(null), mp, source.getCurrentMp());
		}
	}

	private static void checkNativeSupportProfiles(String export, AcademySkillCurriculum curriculum) throws Exception
	{
		final var controls = statusJobs(export, "SUPPORT_NATIVE_NONE");
		final int pairs = curriculum.professions().stream().mapToInt(p -> p.lastLevel() - p.firstLevel() + 1).sum();
		require(controls.size() == pairs * 2 && controls.stream().allMatch(job -> job.recipe().setup().statuses().isEmpty()),
			"every exact profession and level has a no-buff control in both domains");
		require(export.contains("\nSCENE\tSUPPORT_NATIVE_DEBUFF\t"), "hostile spell with a full support profile in PvP");
		final var full = statusJobs(export, "SUPPORT_NATIVE_FULL").stream().map(Job::recipe).filter(recipe ->
			recipe.setup().right().isEmpty() && recipe.setup().statuses().size() >= 9
				&& recipe.setup().statuses().stream().map(Status::source).distinct().count() >= 3
				&& recipe.setup().statuses().stream().map(step -> SkillData.getInstance().getExactSkill(step.id(), step.rank()))
					.anyMatch(rank -> rank.isDance() && curriculum.requiredWeaponFamilies(rank).contains(WeaponType.DUAL)))
			.min(java.util.Comparator.comparingInt(recipe -> recipe.setup().statuses().size()))
			.orElseThrow(() -> new IllegalStateException("No multi-source profile with a dual-sword dance"));
		final var none = controls.stream().map(Job::recipe).filter(recipe -> recipe.seed() == full.seed() && recipe.setup().right().isEmpty())
			.findFirst().orElseThrow();
		final var partial = statusJobs(export, "SUPPORT_NATIVE_PARTIAL").stream().map(Job::recipe)
			.filter(recipe -> recipe.seed() == full.seed() && recipe.setup().right().isEmpty()).findFirst().orElseThrow();
		final var declared = new AcademySupportProfiles068(curriculum).compile(full.leftClasses(), full.setup().left(), 0);
		require(declared.full().equals(full.setup().statuses()) && declared.partial().equals(partial.setup().statuses())
			&& declared.partial().size() < declared.full().size() && declared.buffs() > 0 && declared.dances() > 0, "lawful matched profile variants");
		final var baseline = new AcademyActors.WorldBaseline();
		var results = new java.util.ArrayList<String>();
		for (var recipe : List.of(none, partial, full))
		{
			try (var scene = AcademyActors.open(recipe, 0, 22, null, "ordinary"))
			{
				final var focal = scene.left().getFirst();
				final double attack = focal.getPAtk(null);
				final double mana = scene.left().stream().mapToDouble(actor -> actor.getCurrentMp()).sum();
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final var effects = focal.getEffectList();
				final int received = effects.getBuffCount() + effects.getDanceCount();
				require(received == recipe.setup().statuses().size(), "retained all planned native casts");
				if (received > 0)
				{ require(scene.left().stream().mapToDouble(actor -> actor.getCurrentMp()).sum() < mana, "actual source resource costs"); }
				if (recipe == full)
				{
					require(effects.getDanceCount() == declared.dances() && effects.getBuffCount() == declared.buffs() && focal.getPAtk(null) != attack,
						"native buff/dance capacities and changed combat stat");
					final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.Target.ENEMY, null, () -> false);
					require(result.outcome().equals("MEASURED") && !result.atoms().isEmpty(), "measured native combat with the profile");
				}
				results.add(Integer.toString(received));
			}
		}
		baseline.requireRestored("ACADEMY_068_SUPPORT_PROFILE_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.println("ACADEMY_068 NATIVE_SUPPORT_PROFILES retained=" + String.join("/", results) + " buffs=" + declared.buffs()
			+ " dances=" + declared.dances() + " allies=" + full.leftClasses().length + " npcs=" + full.npcCount());
	}

	private static void checkMixedSupportProfiles(String export) throws Exception
	{
		final var partial = statusJobs(export, "SUPPORT_MIXED_CHAIN_PARTIAL").stream().map(Job::recipe)
			.filter(recipe -> recipe.setup().right().isEmpty()).findFirst().orElseThrow();
		final var full = statusJobs(export, "SUPPORT_MIXED_CHAIN_FULL").stream().map(Job::recipe)
			.filter(recipe -> recipe.setup().right().isEmpty() && recipe.seed() == partial.seed()).findFirst().orElseThrow();
		final var required = partial.setup().statuses().stream().filter(AcademyCoverage068Checks::specialSupport).toList();
		require(required.size() == 4 && full.setup().statuses().stream().filter(AcademyCoverage068Checks::specialSupport).toList().equals(required)
			&& partial.setup().statuses().size() > required.size() && full.setup().statuses().size() > partial.setup().statuses().size(),
			"both levels retain conditional, item, pet and servitor providers");
		require(export.contains("\nSCENE\tSUPPORT_MIXED_PARTIAL\t") && export.contains("\nSCENE\tSUPPORT_MIXED_FULL\t")
			&& statusJobs(export, "SUPPORT_MIXED_CHAIN_FULL").stream().anyMatch(job -> !job.recipe().setup().right().isEmpty()),
			"mixed support partners and both combat domains");
		final var baseline = new AcademyActors.WorldBaseline();
		try (var scene = AcademyActors.open(partial, 0, 22, null, "ordinary"))
		{
			final var acquired = required.stream().filter(Status::acquire).findFirst().orElseThrow();
			final var learner = scene.left().get(acquired.source());
			final double base = AcademyScenario066.stats(learner).get("M_ATK");
			require(learner.getKnownSkill(acquired.id()) == null, "the exact conditional rank starts absent");
			AcademyScenario066.applyStatusProgram(scene, partial, () -> false);
			final var observations = new java.util.ArrayList<String>();
			for (var step : required)
			{
				final var owner = scene.left().get(step.source());
				final var source = step.sourceLink() == null ? owner : owner.getSummon();
				final var targetOwner = scene.left().get(step.recipient());
				final var target = step.recipientLink() == null ? targetOwner : targetOwner.getSummon();
				final var effect = target.getEffectList().getBuffInfoBySkillId(step.id());
				require(effect != null && effect.isInUse() && effect.getTime() > 0 && effect.getEffector() == source
					&& effect.getSkill().getLevel() == step.rank(), "mixed native support rank and recipient " + step.id());
				if (step.itemId() > 0)
				{ require(owner.getInventory().getInventoryItemCount(step.itemId(), -1) == 0, "mixed support item was consumed"); }
				observations.add(step.id() + ":" + step.rank());
			}
			require(learner.getKnownSkill(acquired.id()) == SkillData.getInstance().getExactSkill(acquired.id(), acquired.rank())
				&& AcademyScenario066.stats(learner).get("M_ATK") > base, "mixed learned rank and native stat");
			final var combat = AcademyScenario066.measure(scene, partial, null, AcademyScenario066.Target.ENEMY, null, () -> false);
			require(combat.outcome().equals("MEASURED") && !combat.atoms().isEmpty(), "native battle after mixed support");
			System.out.println("ACADEMY_068 NATIVE_MIXED_SUPPORT exact=" + String.join(",", observations)
				+ " retained=" + partial.setup().statuses().size() + " full=" + full.setup().statuses().size());
		}
		baseline.requireRestored("ACADEMY_068_MIXED_SUPPORT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static boolean specialSupport(Status step)
	{
		return step.acquire() || step.itemId() > 0 || step.sourceLink() != null;
	}

	private static void checkStatusInteractions(String export) throws Exception
	{
		final var refresh = statusJobs(export, "STATUS_CAST_REFRESH");
		final var single = statusJobs(export, "STATUS_SELECT_SINGLE");
		final var mixed = statusJobs(export, "STATUS_SELECT_MIXED");
		final var decoy = statusJobs(export, "STATUS_SELECT_DECOY");
		require(refresh.stream().anyMatch(job -> job.recipe().npcCount() == 1) && refresh.stream().anyMatch(job -> job.recipe().rightClasses().length == 1)
			&& !single.isEmpty() && !mixed.isEmpty() && !decoy.isEmpty(), "exact refresh, match, mixed and decoy recipes");
		final var baseline = new AcademyActors.WorldBaseline();
		final var refreshJob = refresh.stream().filter(job -> job.recipe().npcCount() == 1
			&& AcademyObjectivePlan.decode(job.objectiveId()).first() == 1068).findFirst().orElseThrow();
		final var refreshed = statusInteraction(refreshJob);
		require(refreshed.atoms().stream().anyMatch(atom -> atom.operation().equals("STATUS_REFRESHED")), "native same-rank refresh");

		final var stealJob = mixed.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 1440)
			.reduce((first, last) -> last).orElseThrow();
		final var stolen = statusInteraction(stealJob);
		final var removals = stolen.atoms().stream().filter(atom -> atom.operation().startsWith("REMOVED_EXACT_")).toList();
		final var transfers = stolen.atoms().stream().filter(atom -> atom.operation().startsWith("STOLEN_SKILL_")).toList();
		require(stolen.atoms().stream().anyMatch(atom -> atom.operation().equals("STATUS_REMOVAL_COUNT") && atom.after() == removals.size())
			&& stolen.atoms().stream().anyMatch(atom -> atom.operation().equals("STATUS_TRANSFER_COUNT") && atom.after() == transfers.size()),
			"native counts include completed selections with zero results");
		for (var atom : transfers)
		{
			final String rank = atom.operation().substring("STOLEN_SKILL_".length());
			require(removals.stream().anyMatch(removal -> removal.operation().equals("REMOVED_EXACT_" + rank) && removal.targetId() != atom.targetId())
				&& stolen.atoms().stream().anyMatch(duration -> duration.operation().equals("STOLEN_SECONDS_" + rank) && duration.after() > 0),
				"transferred exact rank and remaining time");
		}
		final var decoyJob = decoy.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 1440)
			.reduce((first, last) -> last).orElse(null);
		if (decoyJob != null)
		{
			final var untouched = statusInteraction(decoyJob);
			require(untouched.atoms().stream().anyMatch(atom -> atom.operation().equals("STATUS_REMOVAL_COUNT") && atom.after() == 0)
				&& !untouched.opening().relation().equals(stolen.opening().relation()), "decoy preserved and context distinguished");
		}
		baseline.requireRestored("ACADEMY_068_STATUS_INTERACTION_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.println("ACADEMY_068 NATIVE_STATUS_INTERACTIONS refresh=" + refresh.size() + " single=" + single.size()
			+ " mixed=" + mixed.size() + " decoy=" + decoy.size() + " removed=" + removals.size() + " stolen=" + transfers.size()
			+ " nativeDecoy=" + (decoyJob != null));
	}

	private static void checkReagents(String export) throws Exception
	{
		final var sources = statusJobs(export, "REAGENT_PRODUCE");
		final var uses = statusJobs(export, "REAGENT_PRODUCE_AND_CAST");
		require(sources.stream().map(job -> AcademyObjectivePlan.decode(job.objectiveId()).first()).collect(java.util.stream.Collectors.toSet())
			.equals(java.util.Set.of(513, 621)), "exact stock reagent producers");
		require(uses.stream().map(job -> AcademyObjectivePlan.decode(job.objectiveId()).first()).collect(java.util.stream.Collectors.toSet())
			.equals(java.util.Set.of(509, 510, 523, 835)), "exact stock reagent consumers");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int consumer : new int[] { 509, 523 })
		{
			final int item = consumer == 509 ? 10113 : 10112;
			final boolean pvp = consumer == 523;
			final var job = uses.stream().filter(row -> (row.recipe().npcCount() == 0) == pvp
				&& AcademyObjectivePlan.decode(row.objectiveId()).first() == consumer).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native reagent route " + consumer + " " + result.outcome());
			final var debit = result.atoms().stream().filter(atom -> atom.operation().equals("ITEM_COST_" + item))
				.findFirst().orElseThrow();
			final var source = job.recipe().setup().reagentCast();
			require(result.metrics().getOrDefault("reagentProducerSkill", 0d) == source.id()
				&& result.metrics().getOrDefault("reagentProducerRank", 0d) == source.rank()
				&& result.metrics().getOrDefault("reagentProducedItem", 0d) == item
				&& result.metrics().getOrDefault("reagentProducedCount", 0d) == 1
				&& debit.skillId() == consumer && debit.before() == 1 && debit.after() == 0, "native inventory handoff");
			System.out.println("ACADEMY_068 NATIVE_REAGENT item=" + item + " from=" + source.id() + " to=" + consumer
				+ " pvp=" + pvp + " inventory=0/1/0");
		}
		baseline.requireRestored("ACADEMY_068_REAGENT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.println("ACADEMY_068 REAGENT_SCENES producer=" + sources.size() + " consumer=" + uses.size());
	}

	private static void checkTraps(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var triggers = statusJobs(export, "TRAP_TRIGGER");
		require(triggers.stream().anyMatch(job -> job.recipe().npcCount() > 0) && triggers.stream().anyMatch(job -> job.recipe().rightClasses().length > 0),
			"trap trigger stock PvE and PvP");
		final var fire = triggers.stream().filter(job -> job.recipe().npcCount() == 1
			&& AcademyObjectivePlan.decode(job.objectiveId()).first() == 514).findFirst().orElseThrow();
		final var fired = trapResult(fire);
		final double source = fired.metrics().getOrDefault("primitiveTrapSourceId", 0d);
		require(source > 0 && source != fired.metrics().getOrDefault("primitiveOwnerId", 0d)
			&& fired.atoms().stream().anyMatch(atom -> atom.operation().equals("TRAP_TRIGGERED") && atom.sourceId() == source)
			&& fired.atoms().stream().anyMatch(atom -> atom.sourceId() == source && atom.operation().startsWith("HP_CHILD_") && atom.after() < atom.before()),
			"native trap triggered and exact child HP write");
		System.out.println("ACADEMY_068 NATIVE_TRAP_TRIGGER source=" + (int) source);
		for (String axis : List.of("TRAP_DETECT", "TRAP_DISARM", "TRAP_DISARM_ABOVE_POWER"))
		{
			final var counter = statusJobs(export, axis).stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first()
				== (axis.equals("TRAP_DETECT") ? 470 : 471)).findFirst().orElseThrow();
			final var observed = trapResult(counter);
			final String op = switch (axis)
			{
				case "TRAP_DETECT" -> "TRAP_INFO_SENT";
				case "TRAP_DISARM" -> "TRAP_DISARMED";
				default -> "TRAP_COUNTER_LEVEL_BLOCK";
			};
			require(observed.opening().relation().contains("@TRAP:") && AcademyKnowledge.validComponentContext(observed.opening().relation())
				&& observed.atoms().stream().anyMatch(atom -> atom.operation().equals(op)
					&& atom.targetId() == observed.metrics().getOrDefault("primitiveTargetId", 0d)),
				"native trap counter " + axis + " " + observed.atoms());
			System.out.println("ACADEMY_068 NATIVE_" + op);
		}
		baseline.requireRestored("ACADEMY_068_TRAP_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkCubics(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var healing = statusJobs(export, "CUBIC_HEAL");
		final var attacks = statusJobs(export, "CUBIC_ATTACK");
		final var cures = statusJobs(export, "CUBIC_CURE");
		require(healing.stream().anyMatch(job -> job.recipe().npcCount() > 0)
			&& healing.stream().anyMatch(job -> job.recipe().rightClasses().length > 0)
			&& attacks.stream().anyMatch(job -> job.recipe().leftClasses().length == 3)
			&& cures.stream().map(job -> AcademyObjectivePlan.decode(job.objectiveId()).first()).collect(java.util.stream.Collectors.toSet())
				.equals(java.util.Set.of(779, 780, 781, 782, 783)), "cubic action, legal mass roster, life and all five smart sources");
		final var life = healing.stream().filter(job -> job.recipe().npcCount() == 1 && job.recipe().leftClasses().length == 2
			&& AcademyObjectivePlan.decode(job.objectiveId()).first() == 67).findFirst().orElseThrow();
		final var healed = cubicResult(life);
		final var hp = healed.atoms().stream().filter(atom -> atom.operation().startsWith("HP_CHILD_4051_") && atom.after() > atom.before())
			.findFirst().orElseThrow();
		require(hp.sourceId() != hp.targetId() && healed.recipients().get(hp.targetId()) == AcademyCampaign.Recipient.SECONDARY_ALLY
			&& healed.metrics().getOrDefault("primitiveCubicOwner0", 0d) == hp.sourceId(), "Life Cubic healed selected wounded party member");
		System.out.println("ACADEMY_068 NATIVE_CUBIC_HEAL " + hp.operation() + " hp=" + (hp.after() - hp.before()));

		final var cure = cures.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 779).findFirst().orElseThrow();
		final var cleansed = cubicResult(cure);
		final var status = cure.recipe().setup().statuses().getFirst();
		final String operation = "REMOVED_CHILD_5579_1_" + status.id() + "_" + status.rank();
		require(cleansed.atoms().stream().anyMatch(atom -> atom.operation().equals(operation)
			&& atom.sourceId() == atom.targetId() && atom.before() == 1 && atom.after() == 0), "Smart Cubic removed exact hostile rank");
		System.out.println("ACADEMY_068 NATIVE_CUBIC_CURE " + operation);

		final var storm = attacks.stream().filter(job -> job.recipe().npcCount() == 1
			&& AcademyObjectivePlan.decode(job.objectiveId()).first() == 10).findFirst().orElseThrow();
		final var activated = cubicResult(storm);
		final var trial = activated.atoms().stream().filter(atom -> atom.operation().equals("CUBIC_ACTIVATION")).findFirst().orElseThrow();
		require(trial.phase().equals("TRIAL") && (trial.after() == 0 || trial.after() == 1), "native attack activation trial");
		System.out.println("ACADEMY_068 NATIVE_CUBIC_ACTIVATION rolled=" + (int) trial.after());
		baseline.requireRestored("ACADEMY_068_CUBIC_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static AcademyCampaign.Result cubicResult(Job job) throws Exception
	{
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "exact cubic action " + job.objectiveId() + " " + result.outcome());
		return result;
	}

	private static void checkNpcSupport(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var guide = NpcSupportMagic.Route.GUIDE;
		final var bypass = NpcSupportMagic.Route.BYPASS;
		final var player = statusJobs(export, "NPC_SUPPORT_PLAYER");
		final var cubic = statusJobs(export, "NPC_SUPPORT_CUBIC");
		final var servitor = statusJobs(export, "NPC_SUPPORT_SERVITOR");
		for (var jobs : List.of(player, cubic, servitor))
		{
			for (var route : NpcSupportMagic.Route.values())
			{
				require(jobs.stream().anyMatch(job -> job.recipe().setup().supportGrant().route() == route && job.recipe().npcCount() > 0)
					&& jobs.stream().anyMatch(job -> job.recipe().setup().supportGrant().route() == route && job.recipe().rightClasses().length > 0),
					"NPC support route in PvE and PvP");
			}
		}
		require(cubic.stream().allMatch(job -> job.recipe().level() >= 16 && job.recipe().level() <= 34)
			&& NpcSupportMagic.plan(guide, PlayerClass.FIGHTER, 5, false, false, false).admission() == NpcSupportMagic.Admission.TOO_LOW
			&& NpcSupportMagic.plan(guide, PlayerClass.FIGHTER, 76, false, false, false).admission() == NpcSupportMagic.Admission.TOO_HIGH
			&& NpcSupportMagic.plan(guide, PlayerClass.FIGHTER, 39, false, false, false).buffs().contains(4327)
			&& NpcSupportMagic.plan(guide, PlayerClass.FIGHTER, 40, false, false, false).buffs().contains(5632)
			&& NpcSupportMagic.plan(bypass, PlayerClass.FIGHTER, 40, false, false, true).admission() == NpcSupportMagic.Admission.CURSED
			&& NpcSupportMagic.plan(guide, PlayerClass.ARCANA_LORD, 75, true, true, false).admission() == NpcSupportMagic.Admission.ALLOWED
			&& NpcSupportMagic.plan(bypass, PlayerClass.ARCANA_LORD, 75, true, true, false).admission() == NpcSupportMagic.Admission.THIRD_PROFESSION
			&& NpcSupportMagic.plan(guide, PlayerClass.WARLOCK, 40, true, false, false).admission() == NpcSupportMagic.Admission.NO_SERVITOR,
			"NPC support level, Haste boundary, cursed and servitor restrictions");

		final var fighter = player.stream().filter(job -> job.recipe().setup().supportGrant().route() == guide
			&& job.recipe().level() == 39 && job.recipe().npcCount() > 0 && job.recipe().leftClasses()[0] == PlayerClass.WARRIOR.getId())
			.findFirst().orElseThrow();
		final var haste = npcSupportResult(fighter);
		require(haste.opening().relation().contains("@STATUS:") && haste.metrics().getOrDefault("npcSupportRank4327", 0d) == 1
			&& haste.metrics().get("npcSupportAttackSpeedAfter") > haste.metrics().get("npcSupportAttackSpeedBefore"),
			"guide applied exact Haste to attacking fighter");
		System.out.println("ACADEMY_068 NATIVE_NPC_SUPPORT_HASTE " + haste.metrics().get("npcSupportAttackSpeedBefore") + "=>" + haste.metrics().get("npcSupportAttackSpeedAfter"));

		final var mage = cubic.stream().filter(job -> job.recipe().setup().supportGrant().route() == bypass
			&& job.recipe().level() == 16 && job.recipe().rightClasses().length > 0 && job.recipe().leftClasses()[0] == PlayerClass.MAGE.getId())
			.findFirst().orElseThrow();
		final var healed = npcSupportResult(mage);
		final var hp = healed.atoms().stream().filter(atom -> atom.operation().equals("HP_CHILD_4051_1_0") && atom.after() > atom.before())
			.findFirst().orElseThrow();
		require(healed.opening().relation().startsWith("K@4338:1@") && healed.opening().relation().contains("@STATUS:")
			&& healed.metrics().getOrDefault("npcSupportRank4329", 0d) == 1
			&& healed.metrics().get("npcSupportCastSpeedAfter") > healed.metrics().get("npcSupportCastSpeedBefore"),
			"bypass applied Acumen and granted Life Cubic with observed child healing");
		System.out.println("ACADEMY_068 NATIVE_NPC_SUPPORT_CUBIC hp=" + (hp.after() - hp.before()));

		final var summoned = servitor.stream().filter(job -> job.recipe().setup().supportGrant().route() == bypass && job.recipe().npcCount() > 0
			&& job.recipe().level() == 40 && job.recipe().leftClasses()[0] == PlayerClass.WARLOCK.getId()).findFirst().orElseThrow();
		final var linked = npcSupportResult(summoned);
		require(linked.metrics().getOrDefault("npcSupportRank5632", 0d) == 1
			&& linked.metrics().getOrDefault("npcSupportRank4331", 0d) == 1
			&& linked.metrics().get("npcSupportRecipient").equals(linked.metrics().get("primitiveSourceId"))
			&& !linked.metrics().get("npcSupportRecipient").equals(linked.metrics().get("primitiveOwnerId")),
			"exact servitor received both profiles and attacked");
		System.out.println("ACADEMY_068 NATIVE_NPC_SUPPORT_SERVITOR template=" + linked.metrics().get("primitiveLinkedNpc"));
		baseline.requireRestored("ACADEMY_068_NPC_SUPPORT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static AcademyCampaign.Result npcSupportResult(Job job) throws Exception
	{
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED") && result.metrics().getOrDefault("npcSupportNpc", 0d) == AcademyNpcSupport068.ADVENTURERS_GUIDE,
			"exact NPC support " + job.objectiveId() + " " + result.outcome());
		return result;
	}

	private static void checkPetFood(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var food = statusJobs(export, "PET_FOOD");
		final var hungry = statusJobs(export, "PET_HUNGRY_ATTACK");
		final var fed = statusJobs(export, "PET_FED_ATTACK");
		final var recovered = statusJobs(export, "PET_FOOD_ATTACK");
		for (var jobs : List.of(food, hungry, fed, recovered))
		{
			require(jobs.stream().anyMatch(job -> job.recipe().npcCount() > 0)
				&& jobs.stream().anyMatch(job -> job.recipe().rightClasses().length > 0), "pet food PvE and PvP seeds");
		}
		require(export.contains("\nGAP\t2006\t1\t-1\tIntrinsic\tSTOCK_ENCHANT_ITEM_SELECTION\t")
			&& export.contains("\nGAP\t2329\t1\t-1\tIntrinsic\tSTOCK_ATTRIBUTE_ITEM_SELECTION\t")
			&& export.contains("\nGAP\t2181\t1\t-1\tIntrinsic\tNON_COMBAT_FISHING_SHOT\t")
			&& !export.contains("\nGAP\t2048\t1\t-1\tIntrinsic\t"), "stock non-cast item routes and executable food disposition");
		final var ate = petFoodResult(food.stream().filter(job -> wolfMeal(job, 2515)).findFirst().orElseThrow());
		require(ate.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_COUNT") && atom.before() - atom.after() == 1)
			&& ate.atoms().stream().anyMatch(atom -> atom.operation().equals("FEED") && atom.after() > atom.before())
			&& ate.opening().relation().startsWith("K@2048:1@") && ate.opening().relation().endsWith("@ITEM:2515"),
			"food rank and actual pet inventory debit");
		final var unfedAttack = petFoodResult(hungry.stream().filter(job -> wolfMeal(job, 0)).findFirst().orElseThrow());
		final var fedAttack = petFoodResult(recovered.stream().filter(job -> wolfMeal(job, 2515)).findFirst().orElseThrow());
		require(unfedAttack.opening().relation().contains(":H@") && !fedAttack.opening().relation().contains(":H@")
			&& unfedAttack.metrics().get("petMealHungryAfter") == 1 && fedAttack.metrics().get("petMealHungryAfter") == 0
			&& fedAttack.metrics().get("petMealAttackSpeedAfter") == 2 * unfedAttack.metrics().get("petMealAttackSpeedAfter")
			&& fedAttack.metrics().get("petMealCastSpeedAfter") >= 2 * unfedAttack.metrics().get("petMealCastSpeedAfter")
			&& fedAttack.atoms().stream().anyMatch(atom -> atom.handler().equals("BasicAttack")
				&& atom.sourceId() == fedAttack.metrics().get("primitiveSourceId")), "native hunger penalty and linked combat after feeding");
		System.out.println("ACADEMY_068 NATIVE_PET_FOOD fed=" + ate.metrics().get("petMealFedBefore") + "=>" + ate.metrics().get("petMealFedAfter")
			+ " speed=" + unfedAttack.metrics().get("petMealAttackSpeedAfter") + "=>" + fedAttack.metrics().get("petMealAttackSpeedAfter"));
		baseline.requireRestored("ACADEMY_068_PET_FOOD_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static boolean wolfMeal(Job job, int item)
	{
		final var meal = job.recipe().setup().petMeal();
		return meal.pet().id() == 2375 && meal.item() == item && job.recipe().npcCount() > 0;
	}

	private static AcademyCampaign.Result petFoodResult(Job job) throws Exception
	{
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "exact pet meal " + job.objectiveId() + " " + result.outcome());
		return result;
	}

	private static void checkPetCall(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var calls = statusJobs(export, "PET_CONTROL_ITEM");
		final var attacks = statusJobs(export, "PET_CONTROL_ATTACK");
		for (var jobs : List.of(calls, attacks))
		{
			require(jobs.stream().anyMatch(job -> job.recipe().npcCount() > 0)
				&& jobs.stream().anyMatch(job -> job.recipe().rightClasses().length > 0), "pet control item routes in PvE and PvP");
		}
		require(calls.stream().anyMatch(job -> job.recipe().setup().petCall().pet().rank() != job.recipe().level()),
			"exact independent stored pet level");
		final var wolf = calls.stream().filter(job -> job.recipe().setup().petCall().pet().id() == 2375 && job.recipe().npcCount() == 1)
			.findFirst().orElseThrow();
		final var created = petCallResult(wolf);
		final var atom = created.atoms().getFirst();
		require(atom.skillId() == 2046 && atom.rank() == 1 && atom.operation().equals("SUMMON_CREATED")
			&& created.recipients().get(atom.targetId()) == AcademyCampaign.Recipient.LINKED_NEW
			&& created.opening().relation().endsWith("@ITEM:2375")
			&& created.metrics().get("petCallLevel") == wolf.recipe().setup().petCall().pet().rank()
			&& created.metrics().get("petCallItemCount") == 1, "wolf exact control item and new native link");
		final var baby = calls.stream().filter(job -> job.recipe().setup().petCall().pet().id() == 6648 && job.recipe().rightClasses().length == 1
			&& job.recipe().setup().petCall().pet().rank() > job.recipe().level())
			.findFirst().orElseThrow();
		final var createdBaby = petCallResult(baby);
		require(createdBaby.metrics().get("petCallNpc") == 12780 && createdBaby.metrics().get("petCallBaby") == 1,
			"native BabyPet subtype from control item");
		final var attack = attacks.stream().filter(job -> job.recipe().setup().petCall().pet().id() == 2375 && job.recipe().npcCount() == 1)
			.findFirst().orElseThrow();
		final var fought = petCallResult(attack);
		require(fought.metrics().get("primitiveSourceId").equals(fought.metrics().get("petCallSummonId"))
			&& fought.atoms().stream().anyMatch(hit -> hit.handler().equals("BasicAttack")), "summoned pet executed the measured attack");
		final var clanCall = calls.stream().filter(job -> job.recipe().setup().petCall().pet().id() == 10307 && job.recipe().npcCount() == 1)
			.findFirst().orElseThrow();
		final var calledInClan = petCallResult(clanCall);
		require(clanCall.recipe().setup().petCall().clanHall() == 36 && calledInClan.metrics().get("petCallClanHall") == 36
			&& calledInClan.opening().relation().endsWith("@ITEM:10307"), "native clan hall condition reached by declared provider");
		System.out.println("ACADEMY_068 NATIVE_PET_CONTROL wolfOwnerLevel=" + wolf.recipe().level() + " wolfLevel=" + created.metrics().get("petCallLevel")
			+ " wolf=" + created.metrics().get("petCallNpc") + " baby=" + createdBaby.metrics().get("petCallNpc")
			+ " babyOwnerLevel=" + baby.recipe().level() + " babyLevel=" + createdBaby.metrics().get("petCallLevel") + " linkedAttack=true"
			+ " clanHall=" + calledInClan.metrics().get("petCallClanHall"));
		baseline.requireRestored("ACADEMY_068_PET_CONTROL_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkRevival(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var rows = export.lines().filter(line -> line.startsWith("SCENE\tREVIVAL_")).toList();
		final var jobs = rows.stream().map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		final var scroll = jobs.stream().filter(job -> job.objectiveId().endsWith("+3936")
			&& job.recipe().rightClasses().length == 1 && job.recipe().setup().revival().corpses().equals(List.of(1))).findFirst().orElseThrow();
		final var pet = jobs.stream().filter(job -> job.objectiveId().endsWith("+6387") && job.recipe().npcCount() == 1
			&& job.recipe().setup().revival().petOwner() == 0).findFirst().orElseThrow();
		final var clan = jobs.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 1254
			&& job.recipe().leftClasses()[0] == PlayerClass.BISHOP.getId() && job.recipe().npcCount() == 1).findFirst().orElseThrow();
		require(jobs.stream().filter(job -> job.objectiveId().endsWith("+6387"))
			.allMatch(job -> job.recipe().setup().revival().pet() != null), "pet-only stock target restriction");
		require(jobs.stream().noneMatch(job -> job.objectiveId().endsWith("+10150") || job.objectiveId().endsWith("+17268")),
			"contextual scrolls require their native zone");
		final String excerpt = String.join("\n", rows);
		final var shortPlan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final var longPlan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(25), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final String petFixture = Job.fixturePin(pet.recipe());
		require(pet.recipe().durationSeconds() >= 17 && !shortPlan.fixtures().containsKey(petFixture)
			&& longPlan.fixtures().containsKey(petFixture), "native cast budget on exact frontier");
		final var revivedAlly = revivalResult(scroll);
		final var revivedPet = revivalResult(pet);
		final var revivedClan = revivalResult(clan);
		require(revivedAlly.opening().relation().endsWith("@ITEM:3936") && revivedAlly.metrics().get("nativeRevived") == 1,
			"consumed ally scroll and measured stock revival");
		require(revivedPet.opening().relation().endsWith("@ITEM:6387") && revivedPet.metrics().get("nativeRevivedPet") == 1,
			"consumed pet-only scroll and measured stock revival");
		require(revivedClan.metrics().get("nativeRevived") == 2 && revivedClan.leftSurvivors() == 4
			&& revivedClan.atoms().stream().anyMatch(atom -> atom.operation().equals("DEAD")
				&& revivedClan.recipients().get(atom.targetId()) == AcademyCampaign.Recipient.SECONDARY_ALLY), "two clan corpses revived; living witness unaffected");
		System.out.println("ACADEMY_068 NATIVE_REVIVAL rows=" + jobs.size() + " short=" + shortPlan.eligible().size()
			+ " long=" + longPlan.eligible().size() + " ally=3936 pet=6387 petMinimum=" + pet.recipe().durationSeconds()
			+ " clan=1254 clanRevived=" + revivedClan.metrics().get("nativeRevived").intValue());
		baseline.requireRestored("ACADEMY_068_REVIVAL_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static AcademyCampaign.Result revivalResult(Job job) throws Exception
	{
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "native revival " + job.objectiveId() + " " + result.outcome());
		return result;
	}

	private static void checkBareSlots(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var npc = npcCastJob(export, "ABNORMAL_SLOT_NPC", 35629, 4997);
		final var gear = export.lines().filter(line -> line.startsWith("SCENE\tABNORMAL_SLOT_EQUIPPED\t"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).filter(job -> job.recipe().rightClasses().length > 0
				&& job.recipe().setup().left().getFirst().gear().pieces().stream().anyMatch(piece -> piece.id() == 9883)
				&& AcademyObjectivePlan.decode(job.objectiveId()).first() == 3404).findFirst().orElseThrow();
		for (var job : List.of(npc, gear))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
			require(AcademyMechanics.bareAbnormalSlot(rank)
				&& export.contains("\nGAP\t" + rank.getId() + "\t" + rank.getLevel() + "\t-1\tAbnormalState\tSTOCK_SLOT_PROVIDER\t"),
				"native slot and corresponding audited provider");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "bare slot native cast " + job.objectiveId() + " " + result.outcome());
			final var components = AcademyAdaptivePlanner.componentValues(objective, result);
			final String role = rank.getId() == 4997 ? "SOURCE" : "OWNER";
			require(components.entrySet().stream().anyMatch(e -> e.getKey().endsWith(":AbnormalState:STATUS:STATUS_INSTALLED:" + role)
				&& e.getValue() == 1d)
				&& components.entrySet().stream().anyMatch(e -> e.getKey().endsWith(":AbnormalState:STATUS:DURATION_SECONDS:" + role)
					&& e.getValue() > 0 && e.getValue() <= rank.getAbnormalTime()), "stock slot installation and duration in component projection");
			require(result.atoms().stream().noneMatch(atom -> atom.handler().equals("AbnormalState") && atom.operation().startsWith("STAT_")),
				"slot evidence describes native state");
		}
		require(export.contains("\nGAP\t2240\t1\t-1\tIntrinsic\tEVENT_CONTEXT_REQUIRED\tRainbowSpringsChateau.onSkillSee")
			&& export.contains("\nGAP\t2630\t1\t-1\tIntrinsic\tQUEST_COLLECTION_PRESENTATION\tQ10274_CollectingInTheAir.onSkillSee"),
			"exact separate quest and event uses");
		System.out.println("ACADEMY_068 NATIVE_BARE_SLOTS npc=35629:4997 equipment=9883:3404 componentProjection=PASS");
		baseline.requireRestored("ACADEMY_068_BARE_SLOT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkOptionSourceAudit(String export)
	{
		final var selected = export.lines().filter(row -> row.startsWith("OPTION_TRIGGER_SCENE\t")).map(row -> row.split("\t")[6])
			.collect(java.util.stream.Collectors.toSet());
		final var absent = export.lines().filter(row -> row.startsWith("OPTION_TRIGGER_NO_ACTIVE_PROVIDER\t")).map(row -> row.split("\t", 3))
			.collect(java.util.stream.Collectors.toMap(row -> row[1], row -> row[2]));
		final var reasons = absent.values().stream().collect(java.util.stream.Collectors.groupingBy(reason -> reason,
			java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(selected.size() == 468 && java.util.Collections.disjoint(selected, absent.keySet())
			&& selected.size() + absent.size() == OptionData.getInstance().activationOptions().size(),
			"selectable and unavailable sources account for the loaded activation options");
		require(reasons.equals(java.util.Map.of("DISABLED_LEGACY_WEAPON_REFINEMENT", 70L, "NO_STOCK_REFINEMENT_OR_ENCHANT_SOURCE", 21L))
			&& "DISABLED_LEGACY_WEAPON_REFINEMENT".equals(absent.get("14568"))
			&& "NO_STOCK_REFINEMENT_OR_ENCHANT_SOURCE".equals(absent.get("21252")),
			"retail and enchant tables have no omitted activation provider " + reasons);
		System.out.println("ACADEMY_068 OPTION_SOURCE_AUDIT selectable=" + selected.size() + " unavailable=" + reasons);
	}

	private static void checkOptionTriggers(String export, List<String> shortFrontier) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var rows = export.lines().filter(line -> line.startsWith("OPTION_TRIGGER_SCENE\t"))
			.map(line -> line.split("\t"))
			.collect(java.util.stream.Collectors.toMap(fields -> Integer.parseInt(fields[1]), fields -> fields));
		require(rows.values().stream().map(fields -> fields[6]).distinct().count() == 468
			&& export.lines().filter(line -> line.startsWith("OPTION_TRIGGER_NO_ACTIVE_PROVIDER\t")).count() == 91
			&& export.lines().noneMatch(line -> line.startsWith("OPTION_TRIGGER_BLOCKED\t")), "active stock options are selectable");
		require(!statusJobs(export, "OPTION_TRIGGER_ATTACK_BASIC").isEmpty()
			&& !statusJobs(export, "OPTION_TRIGGER_CRITICAL_BASIC").isEmpty(), "native hit and critical option providers in the dry plan");
		final var timed = export.lines().filter(line -> line.startsWith("SCENE\tEND_OPTION_TRIGGER_")).map(line -> Job.decode(line.split("\t", 3)[2]))
			.map(job -> job.objectiveId() + "^" + Job.fixturePin(job.recipe())).collect(java.util.stream.Collectors.toSet());
		require(!timed.isEmpty() && shortFrontier.stream().noneMatch(timed::contains), "expiry recipes stay out of the short frontier");
		for (String test : List.of("MAGIC", "ATTACK", "PARALYZE"))
		{
			final boolean delayed = test.equals("PARALYZE");
			final String event = delayed ? "MAGIC" : test;
			final String axis = (delayed ? "END_" : "") + "OPTION_TRIGGER_" + event + "_CAST";
			final var job = statusJobs(export, axis).stream().filter(planned -> (planned.recipe().npcCount() == 0) == event.equals("ATTACK")
				&& rows.get(planned.index())[2].contains("WEAPON_AUGMENT")
				&& (Integer.parseInt(rows.get(planned.index())[8]) == (event.equals("ATTACK") ? 3088 : 3101)) == delayed)
				.findFirst().orElseThrow();
			final var row = rows.get(job.index());
			final int option = Integer.parseInt(row[6]);
			final var holder = OptionData.getInstance().getOptions(option).getActivationSkills().stream()
				.filter(skill -> skill.getSkill().getId() == Integer.parseInt(row[8]) && skill.getSkillType().name().equals(event))
				.findFirst().orElseThrow();
			final var gear = job.recipe().setup().left().getFirst().gear();
			final var piece = gear.pieces().getLast();
			require(piece.id() == Integer.parseInt(row[3]) && piece.augment() != null
				&& (piece.augment().first() == option || piece.augment().second() == option)
				&& holder.getOptionId() == option && holder.getSkill().getLevel() == Integer.parseInt(row[9]), "pinned exact retail option and rank");
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "option native action " + event + " " + result.outcome());
			final String operation = "PROC_" + event + "_CHILD_" + holder.getSkill().getId() + "_" + holder.getSkill().getLevel();
			final var roll = result.atoms().stream().filter(atom -> atom.handler().equals("Option" + option)
				&& atom.operation().equals(operation)).findFirst().orElseThrow(() ->
					new AssertionError("native roll " + option + " " + result.atoms()));
			require(roll.before() == 0 && (roll.after() == 0 || roll.after() == 1)
				&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":Option" + option + ":TRIAL:" + operation + ":TARGET") && entry.getValue() == roll.after()),
				"component uses actual option ID and binary observation");
			if (delayed)
			{
				require(job.recipe().durationSeconds() >= AcademyScenario066.optionEndSeconds(holder.getSkill()),
					"bounded budget admits the native equipment expiry callback");
				final String installed = "STATUS_INSTALLED_CHILD_" + holder.getSkill().getId() + "_" + holder.getSkill().getLevel() + "_";
				if (result.atoms().stream().anyMatch(atom -> atom.operation().startsWith(installed)))
				{ require(result.atoms().stream().anyMatch(atom -> atom.operation().startsWith("STATUS_EXPIRED" + installed.substring("STATUS_INSTALLED".length()))),
					"native precursor expiry"); }
			}
			if (event.equals("MAGIC") && !delayed)
			{
				final var control = statusJobs(export, axis + "_CONTROL").stream().filter(planned ->
					planned.objectiveId().equals(job.objectiveId()) && planned.recipe().setup().left().getFirst().gear().pieces().getLast().id() == piece.id())
					.findFirst().orElseThrow();
				final var plain = AcademyScenario066.runBootstrapped(control.recipe(), objective, 0, null, () -> false);
				require(plain.outcome().equals("MEASURED") && plain.atoms().stream().noneMatch(atom ->
					atom.handler().startsWith("Option") && atom.phase().equals("TRIAL")), "matching unequipped option control");
			}
			System.out.println("ACADEMY_068 NATIVE_OPTION_TRIGGER event=" + event + " option=" + option + " item=" + piece.id()
				+ " rank=" + holder.getSkill().getId() + ":" + holder.getSkill().getLevel() + " roll=" + roll.after());
			baseline.requireRestored("ACADEMY_068_OPTION_TRIGGER_CLEANUP");
		}
	}

	private static void checkOptionGrants(String export) throws Exception
	{
		final var rows = export.lines().filter(line -> line.startsWith("EQUIPMENT_GRANT_SCENE\t")).map(line -> line.split("\t"))
			.collect(java.util.stream.Collectors.toMap(row -> Integer.parseInt(row[1]), row -> row));
		require(rows.values().stream().map(row -> row[6]).distinct().count() > 1000
			&& rows.values().stream().anyMatch(row -> row[11].equals("PVP")), "equipment grants in the dry domain");
		require(export.contains("\t24982\t21236\t1\tNATIVE_WORLD_CONTEXT_REQUIRED"), "world escape classified separately");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int spell : List.of(3123, 3240, 21237))
		{
			final var row = rows.values().stream().filter(fields -> Integer.parseInt(fields[7]) == spell && fields[11].equals("PVE")
				&& (spell == 21237 ? fields[3].equals("21580") && fields[4].equals("9") : fields[2].contains("WEAPON_AUGMENT")))
				.min(java.util.Comparator.comparingInt(fields -> Integer.parseInt(fields[1]))).orElseThrow();
			final String axis = "EQUIPMENT_GRANT_" + row[2] + "_" + row[9];
			final var job = statusJobs(export, axis).stream().filter(seed -> seed.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getSkill(spell, objective.firstRank());
			final var gear = recipe.setup().left().getFirst().gear();
			final var grant = AcademyEquipment066.optionGrant(gear, rank);
			require(grant != null && grant.optionId() == Integer.parseInt(row[6]), "exact pinned rank provider");
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, rank, false, null))
			{
				final var actor = scene.left().getFirst();
				final var equipped = grant.item(actor);
				require(equipped != null && actor.getKnownSkill(spell) == rank, "native equip grants the rank");
				PlayerNativeWork.run(actor, "ACADEMY_OPTION_GRANT_CONTROL", () -> actor.getInventory().unEquipItemInSlotAndRecord(equipped.getLocationSlot()));
				require(grant.item(actor) == null && actor.getKnownSkill(spell) == null, "native unequip withdraws the rank");
				final var selector = AcademyScenario066.target(rank);
				require(AcademyScenario066.measure(scene, recipe, rank, selector, null, () -> false).outcome()
					.equals("UNSUPPORTED_NATIVE_EQUIPPED_OPTION_RANK_ABSENT"), "missing equipped option fails before acquisition");
				PlayerNativeWork.run(actor, "ACADEMY_OPTION_GRANT_RESTORE", () -> actor.getInventory().equipItem(equipped));
				require(grant.item(actor) == equipped && actor.getKnownSkill(spell) == rank, "native equip restores the same rank");
				final var result = AcademyScenario066.measure(scene, recipe, rank, selector, null, () -> false);
				require(result.outcome().equals("MEASURED"), "native option rank " + spell + " " + result.outcome());
				final var observed = result.atoms().stream().filter(atom -> spell == 3123 ? atom.operation().equals("HP") && atom.after() > atom.before()
					: spell == 3240 ? atom.operation().equals("P_ATK") && atom.after() > atom.before()
					: atom.handler().equals("Invincible") && atom.phase().equals("ATTACH") && atom.operation().equals("STATUS") && atom.after() > atom.before()).findFirst().orElseThrow(() ->
						new AssertionError("native rank component " + spell + " " + result.atoms()));
				final var components = AcademyAdaptivePlanner.componentValues(objective, result);
				require(components.keySet().stream().anyMatch(key -> key.endsWith(":Option" + grant.optionId() + ":PROVENANCE:RANK_EQUIPPED:OWNER"))
					&& components.keySet().stream().anyMatch(key -> key.contains(":" + observed.handler() + ":" + observed.phase() + ":" + observed.operation() + ":")),
					"consumer reads the source and native observation");
				System.out.println("ACADEMY_068 NATIVE_EQUIPMENT_GRANT item=" + equipped.getId() + " enchant=" + equipped.getEnchantLevel()
					+ " option=" + grant.optionId() + " rank=" + spell + ":" + rank.getLevel() + " component=" + observed.operation());
			}
			baseline.requireRestored("ACADEMY_068_EQUIPMENT_GRANT_CLEANUP");
		}
	}

	private static void checkNpcDiseases(String export) throws Exception
	{
		org.l2jmobius.gameserver.scripting.ScriptEngine.getInstance().executeScript(Path.of("ai", "areas", "HotSprings", "HotSprings.java"));
		final var solo = statusJobs(export, "NPC_DISEASE_SOLO");
		final var party = statusJobs(export, "NPC_DISEASE_PARTY");
		require(solo.size() == 40 && party.size() == 40 && party.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 8,
			"all four disease families and ten ranks in solo and party");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(solo.stream().filter(j -> j.recipe().setup().npcCast().id() == 4554 && j.recipe().setup().npcCast().rank() == 1)
			.findFirst().orElseThrow(), party.stream().filter(j -> j.recipe().setup().npcCast().id() == 4551 && j.recipe().setup().npcCast().rank() == 10)
			.findFirst().orElseThrow()))
		{
			final var recipe = job.recipe();
			final var metadata = recipe.setup().npcCast();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(metadata.id(), metadata.rank());
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
			{
				final var patient = scene.left().get(metadata.recipient());
				final var source = scene.monsters().get(metadata.source());
				final double defence = patient.getPDef(source), castSpeed = patient.getMAtkSpd();
				require(source.getKnownSkill(rank.getId()) == null, "the script chooses a rank outside the NPC skill book");
				final var result = AcademyNpcScenario068.measure(scene, recipe, rank, null, () -> false);
				require(result.outcome().equals("MEASURED") && result.metrics().get("nativeNpcDiseasePriorRank") == rank.getLevel() - 1
					&& result.metrics().get("nativeNpcDiseaseInstalledRank") == rank.getLevel(), "native disease rank increase");
				require((rank.getId() == 4551 ? patient.getPDef(source) < defence : patient.getMAtkSpd() > castSpeed)
					&& scene.left().stream().filter(person -> person != patient).noneMatch(person ->
						person.getEffectList().getBuffInfoBySkillId(rank.getId()) != null), "actual stat change on the permitted recipient");
				require(AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream().anyMatch(key -> key.endsWith(":ATTACH:STATUS:OWNER")),
					"existing component consumer accepts native status attachment");
				System.out.println("ACADEMY_068 NATIVE_NPC_DISEASE npc=" + source.getId() + " npcLevel=" + source.getLevel()
					+ " playerLevel=" + patient.getLevel() + " skill=" + rank.getId() + ":" + rank.getLevel()
					+ " allies=" + scene.left().size() + " recipient=" + metadata.recipient());
			}
			baseline.requireRestored("ACADEMY_068_NPC_DISEASE_CLEANUP");
		}
	}

	private static void checkArmorSets(String export) throws Exception
	{
		final var rows = export.lines().filter(line -> line.startsWith("ARMOR_SET_BATTLE_SCENE\t")).map(line -> line.split("\t"))
			.collect(java.util.stream.Collectors.toMap(fields -> Integer.parseInt(fields[1]), fields -> fields));
		require(rows.values().stream().filter(row -> row[3].equals("FULL") && row[8].equals("0"))
			.map(row -> row[2]).distinct().count() == 204, "all loaded stock sets have a full combat profile");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var test : List.of(List.of("14978", "FULL", "PVE", "0"), List.of("9821", "FULL", "PVE", "0"), List.of("9418", "FULL", "PVE", "0"),
			List.of("2381", "BELOW_6", "PVE", "0"), List.of("2381", "ENCHANT_6", "PVE", "3617"),
			List.of("16168", "FULL", "PVP", "8412")))
		{
			final String[] row = rows.values().stream().filter(fields -> fields[2].equals(test.get(0)) && fields[3].equals(test.get(1))
				&& fields[4].equals(test.get(2)) && fields[8].equals(test.get(3))).findFirst().orElseThrow();
			final String axis = "ARMOR_SET_BATTLE_" + row[3] + (row[8].equals("0") ? "" : "_RANK");
			final var job = statusJobs(export, axis).stream().filter(j -> j.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = objective.first() == 0 ? null : org.l2jmobius.gameserver.data.xml.SkillData.getInstance()
				.getExactSkill(objective.first(), objective.firstRank());
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
			{
				final var actor = scene.left().getFirst();
				final var worn = actor.getChestArmorInstance();
				final var set = org.l2jmobius.gameserver.data.xml.ArmorSetData.getInstance().getSet(worn.getId());
				require(worn.getId() == Integer.parseInt(row[2]) && set.containAll(actor), "actual full set on paperdoll");
				if (row[3].equals("BELOW_6"))
				{
					require(!set.isEnchanted6(actor) && actor.getKnownSkill(3617) == null, "one +5 piece with all others +6 leaves threshold inactive");
					continue;
				}
				if (worn.getId() == 14978)
				{
					require(worn.isTimeLimitedItem() && worn.getTime() > System.currentTimeMillis(), "native expiration of the temporary set");
					final int wit = actor.getStat().getWIT();
					PlayerNativeWork.run(actor, "ACADEMY_SET_COMPLETE_CONTROL", () -> actor.getInventory().unEquipItemInSlotAndRecord(worn.getLocationSlot()));
					require(actor.getStat().getWIT() == wit - set.getWIT() && actor.getKnownSkill(3535) == null, "native partial set removes rank and WIT");
					PlayerNativeWork.run(actor, "ACADEMY_SET_COMPLETE_RESTORE", () -> actor.getInventory().equipItem(worn));
					require(set.containAll(actor) && actor.getStat().getWIT() == wit, "native complete set restores WIT");
				}
				if (worn.getId() == 9821)
				{
					require(worn.isShadowItem() && worn.getMana() > 0 && actor.isClanLeader() && actor.getClan().getClanMember(actor.getObjectId()) != null,
						"native shadow item with a real private clan leader");
				}
				if (worn.getId() == 9418)
				{
					require(actor.isInCategory(org.l2jmobius.gameserver.data.enums.CategoryType.WEAPON_MASTER)
						&& !worn.getTemplate().allowsSetWearer(PlayerClass.PHOENIX_KNIGHT, false), "Dynasty uses the stock wearer category");
				}
				final var result = AcademyScenario066.measure(scene, recipe, rank, AcademyScenario066.target(rank), null, () -> false);
				require(result.outcome().equals("MEASURED"), "armor set battle " + test + " " + result.outcome());
				final var components = AcademyAdaptivePlanner.componentValues(objective, result);
				if (rank == null)
				{
					require(actor.getActiveWeaponItem() != null && components.keySet().stream().anyMatch(key -> key.endsWith(":TRIAL:HIT:TARGET")),
						"native weapon strike accounted in the set");
				}
				else
				{
					final String bonus = row[3].equals("ENCHANT_6") ? "ENCHANT_6" : "FULL";
					require(components.keySet().stream().anyMatch(key -> key.endsWith(":ArmorSet" + worn.getId() + ":PROVENANCE:" + bonus + ":OWNER"))
						&& (rank.getId() == 3617 ? set.isEnchanted6(actor) : result.atoms().stream().anyMatch(atom -> atom.operation().equals("PVP_PHYSICAL_DEF"))),
						"consumer reads the set provenance and native rank");
				}
				System.out.println("ACADEMY_068 NATIVE_ARMOR_SET chest=" + worn.getId() + " profile=" + row[3]
					+ " domain=" + row[4] + " rank=" + row[8] + ":" + row[9]);
			}
			baseline.requireRestored("ACADEMY_068_ARMOR_SET_CLEANUP");
		}
	}

	private static void checkAccessoryRecovery(String export) throws Exception
	{
		final var jobs = statusJobs(export, "ACCESSORY_RECOVERY_ACTIVE");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(21197, 21221, 23164))
		{
			final var options = jobs.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == id).toList();
			require(options.size() == 2 && options.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
				&& options.stream().map(job -> job.recipe().rightClasses().length).collect(java.util.stream.Collectors.toSet()).equals(Set.of(0, 1))
				&& !export.contains("\nGAP\t" + id + "\t"), "exact accessory recovery in PvE and PvP " + id);
			final var job = options.stream().filter(row -> (row.recipe().rightClasses().length > 0) == (id == 21221)).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = SkillData.getInstance().getExactSkill(id, objective.firstRank());
			final var grant = AcademyEquipment066.itemGrant(job.recipe().setup().left().getFirst().gear(), rank);
			require(grant != null, "native equipment grants the exact recovery rank " + id);
			if (id == 21197)
			{
				require(rank.requiredResourceCeiling() == 30, "exact accessory resource ceiling");
				try (var scene = AcademyActors.open(job.recipe(), 0, objective.distance(), objective.weaponFamily(), objective.encounter()))
				{
					final var actor = scene.left().getFirst();
					require(actor.getKnownSkill(id) == rank, "native exact equipped recovery rank");
					for (int boundary = 0; boundary < 4; boundary++)
					{
						final int pool = boundary;
						PlayerNativeWork.run(actor, "ACADEMY_ACCESSORY_RESOURCES", () ->
						{
							actor.setCurrentHp(actor.getMaxHp() * (pool == 0 ? .30 : .15));
							actor.setCurrentMp(actor.getMaxMp() * (pool == 1 ? .30 : .15));
							actor.setCurrentCp(actor.getMaxCp() * (pool == 2 ? .30 : .15));
						});
						require(rank.checkCondition(actor, actor, false, false) == (boundary == 3),
							"each resource independently gates at thirty percent " + boundary);
					}
				}
				baseline.requireRestored("ACADEMY_068_ACCESSORY_RESOURCE_CONTROL_CLEANUP");
			}
			else
			{
				require(job.recipe().setup().revival().corpses().equals(List.of(1))
					&& (id != 23164 || job.recipe().setup().statuses().stream().anyMatch(step -> step.id() == 21147))
					&& AcademyMechanics.directResurrection(rank), "lawful exact corpse and linked provider " + id);
			}
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_ACCESSORY_RECOVERY_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean witnessed = id == 21197
				? List.of("HP", "MP", "CP").stream().allMatch(pool -> values.entrySet().stream()
					.anyMatch(entry -> entry.getKey().endsWith(":INSTANT:" + pool + ":OWNER") && entry.getValue() > 0))
					&& result.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_COST_20976") && atom.before() - atom.after() == 1)
				: result.metrics().getOrDefault("nativeRevived", 0d) == 1 && values.keySet().stream()
					.anyMatch(key -> key.contains(":Resurrection:") && key.contains(":DEAD:"));
			final String origin = ":Item" + grant.piece().id() + ":PROVENANCE:RANK_EQUIPPED:OWNER";
			require(result.outcome().equals("MEASURED") && witnessed && values.keySet().stream().anyMatch(key -> key.endsWith(origin)),
				"accessory recovery and exact provenance " + id + " " + result.outcome() + " " + values);
			System.out.println("ACADEMY_068 NATIVE_ACCESSORY_RECOVERY item=" + grant.piece().id() + " rank=" + id
				+ " revived=" + result.metrics().getOrDefault("nativeRevived", 0d) + " components=" + values.size());
		}
	}

	private static void checkAccessoryCombat(String export) throws Exception
	{
		final var jobs = java.util.stream.Stream.concat(statusJobs(export, "ACCESSORY_COMBAT_ACTIVE").stream(),
			statusJobs(export, "ACCESSORY_COMBAT_PASSIVE").stream()).toList();
		for (int id : AcademyCoverage068.ACCESSORY_COMBAT_RANKS)
		{
			final var options = jobs.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == id).toList();
			require(options.size() == 2 && options.stream().anyMatch(job -> job.recipe().rightClasses().length == 0)
				&& options.stream().anyMatch(job -> job.recipe().rightClasses().length == 1)
				&& options.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
				&& !export.contains("\nGAP\t" + id + "\t"), "exact accessory combat rank in PvE and PvP " + id);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(21104, 21198, 21211))
		{
			final var job = jobs.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == id
				&& (row.recipe().rightClasses().length > 0) == (id == 21198)).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = SkillData.getInstance().getExactSkill(id, objective.firstRank());
			final var grant = AcademyEquipment066.itemGrant(job.recipe().setup().left().getFirst().gear(), rank);
			require(grant != null, "native equipment grants the exact accessory rank " + id);
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_ACCESSORY_COMBAT_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean witnessed = switch (id)
			{
				case 21104 -> List.of("POWER_ATTACK", "CRITICAL_RATE", "CRITICAL_DAMAGE").stream().allMatch(stat ->
					values.entrySet().stream().anyMatch(entry -> entry.getKey().contains(":" + stat + ":") && entry.getValue() > 0));
				case 21198 -> result.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_COST_20976") && atom.before() - atom.after() == 1)
					&& result.atoms().stream().filter(atom -> atom.operation().equals("MOVE_SPEED") && atom.after() > atom.before())
						.map(AcademyEffectTrace.Atom::targetId).distinct().count() == 2
					&& values.keySet().stream().anyMatch(key -> key.contains(":ITEM_COST_20976:"));
				default -> values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":PAIRED:RUN_SPEED:OWNER")
					&& entry.getValue() > 0);
			};
			final String origin = ":Item" + grant.piece().id() + ":PROVENANCE:RANK_EQUIPPED:OWNER";
			require(result.outcome().equals("MEASURED") && witnessed && values.keySet().stream().anyMatch(key -> key.endsWith(origin)),
				"accessory native measurement and exact provenance " + id + " " + result.outcome() + " " + values);
			System.out.println("ACADEMY_068 NATIVE_ACCESSORY_COMBAT item=" + grant.piece().id() + " rank=" + id
				+ " party=" + job.recipe().leftClasses().length + " components=" + values.size());
		}
	}

	private static void checkDirectItemRanks(String export) throws Exception
	{
		final var rows = export.lines().filter(line -> line.startsWith("DIRECT_ITEM_RANK_SCENE\t")).map(line -> line.split("\t")).toList();
		require(rows.size() > 1000 && rows.stream().noneMatch(row -> row[2].equals("4691") && row[4].equals("3024"))
			&& export.contains("DIRECT_ITEM_RANK_BLOCKED\t13035\t0\t8237\t1\t"), "direct ranks, critical trigger and stock instance constraints");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var test : List.of(List.of("4692", "3036", "PVP"), List.of("20019", "21004", "PVE"), List.of("15", "3599", "PVE"),
			List.of("52", "3411", "PVP")))
		{
			final var row = rows.stream().filter(r -> r[2].equals(test.get(0)) && r[4].equals(test.get(1)) && r[7].equals(test.get(2)))
				.findFirst().orElseThrow();
			final String axis = "DIRECT_ITEM_" + row[6];
			final var job = statusJobs(export, axis).stream().filter(j -> j.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
			final var expected = AcademyEquipment066.itemGrant(recipe.setup().left().getFirst().gear(), rank);
			require(expected != null && expected.piece().id() == Integer.parseInt(row[2]), "exact item supplies the requested rank");
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
			{
				final var actor = scene.left().getFirst();
				final var item = expected.item(actor);
				require(item != null && actor.getKnownSkill(rank.getId()) == rank, "native equipped item rank");
				PlayerNativeWork.run(actor, "ACADEMY_DIRECT_ITEM_UNEQUIP", () -> actor.getInventory().unEquipItemInSlotAndRecord(item.getLocationSlot()));
				require(expected.item(actor) == null && actor.getKnownSkill(rank.getId()) == null, "native removal withdraws the direct rank");
				final var selector = AcademyScenario066.target(rank);
				require(AcademyScenario066.measure(scene, recipe, rank, selector, null, () -> false).outcome()
					.equals("UNSUPPORTED_NATIVE_EQUIPPED_ITEM_RANK_ABSENT"), "native rank cannot be substituted for the missing item");
				final int threshold = expected.rank().minimumEnchant();
				if (threshold == 4)
				{
					PlayerNativeWork.run(actor, "ACADEMY_DIRECT_ITEM_BELOW_THRESHOLD", () ->
					{
						item.setEnchantLevel(threshold - 1);
						actor.getInventory().equipItem(item);
					});
					require(item.isEquipped() && actor.getKnownSkill(rank.getId()) == null && expected.item(actor) == null, "+3 does not grant the +4 rank");
					PlayerNativeWork.run(actor, "ACADEMY_DIRECT_ITEM_RESTORE_THRESHOLD", () ->
					{
						actor.getInventory().unEquipItemInSlotAndRecord(item.getLocationSlot());
						item.setEnchantLevel(threshold);
					});
				}
				PlayerNativeWork.run(actor, "ACADEMY_DIRECT_ITEM_REEQUIP", () -> actor.getInventory().equipItem(item));
				final double speed = actor.getRunSpeed();
				final var result = AcademyScenario066.measure(scene, recipe, rank, selector, null, () -> false);
				require(result.outcome().equals("MEASURED"), "direct item rank " + test + " " + result.outcome());
				final String operation = switch (rank.getId())
				{
					case 3036 -> "P_ATK_SPD";
					case 3599 -> "ATTACK_COUNT_MAX";
					case 3411 -> "PVP_PHYSICAL_DMG";
					default -> "STATUS";
				};
				require(result.atoms().stream().anyMatch(atom -> atom.operation().equals(operation) && atom.after() > atom.before())
					&& (rank.isPassive() || actor.getRunSpeed() > speed), "observed native change from the direct item rank");
				final var components = AcademyAdaptivePlanner.componentValues(objective, result);
				final String origin = threshold == 0 ? "RANK_EQUIPPED" : "RANK_ENCHANT_4";
				require(components.keySet().stream().anyMatch(key -> key.endsWith(":Item" + item.getId() + ":PROVENANCE:" + origin + ":OWNER"))
					&& components.keySet().stream().anyMatch(key -> key.contains(":" + operation + ":")), "consumer reads exact source and native component");
				System.out.println("ACADEMY_068 NATIVE_DIRECT_ITEM item=" + item.getId() + " rank=" + rank.getId() + ":" + rank.getLevel()
					+ " domain=" + row[7] + " component=" + operation);
			}
			baseline.requireRestored("ACADEMY_068_DIRECT_ITEM_CLEANUP");
		}
		require(!statusJobs(export, "DIRECT_ITEM_POLEARM_PACK").isEmpty(), "polearm pack fixtures");
	}

	private static void checkWeaponCosts(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final int miser = 4814;
		final var bow = (Weapon) ItemData.getInstance().getTemplate(miser);
		final var miserPrice = bow.soulShotCost();
		require(miserPrice.ordinary() == 8 && miserPrice.alternate() == 7 && miserPrice.chance() == 59 && miserPrice.affordability(7) == .59
			&& miserPrice.affordability(6) == 0 && miserPrice.affordability(8) == 1 && Math.abs(miserPrice.expectation() - 7.41) < 1e-8,
			"stock Miser price distribution");
		require(!statusJobs(export, "WEAPON_SS_CONTROL").isEmpty() && !statusJobs(export, "WEAPON_ATTACK_MP_CONTROL").isEmpty(),
			"stock controls planned");
		final var full = statusJobs(export, "WEAPON_SS_FULL").stream().filter(job -> job.recipe().npcCount() == 0
			&& job.recipe().setup().left().getFirst().gear().pieces().getFirst().id() == miser).findFirst().orElseThrow();
		final var residual = statusJobs(export, "WEAPON_SS_RESIDUAL").stream().filter(job ->
			job.recipe().setup().left().getFirst().gear().pieces().getFirst().id() == miser).findFirst().orElseThrow();
		final var crossbow = statusJobs(export, "WEAPON_SS_FULL").stream().filter(job -> job.recipe().npcCount() > 0
			&& job.recipe().setup().left().getFirst().gear().pieces().getFirst().id() == 9258).findFirst().orElseThrow();
		for (var job : List.of(full, residual, crossbow))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var gear = job.recipe().setup().left().getFirst().gear();
			final int shot = gear.shotId();
			final var weapon = (Weapon) ItemData.getInstance().getTemplate(gear.pieces().getFirst().id());
			final var price = weapon.soulShotCost();
			final AcademyCampaign.Result result;
			try (var scene = AcademyActors.open(job.recipe(), 0, 300, weapon.getItemType(), "ordinary"))
			{
				final var actor = scene.left().getFirst();
				if (job == full) { actor.setTarget(scene.right().getFirst()); }
				final var skill = actor.getAllSkills().stream().filter(candidate -> candidate.isActive()
					&& candidate.isPhysical() && candidate.useSoulShot() && !candidate.useSpiritShot()).findFirst().orElseThrow();
				require(PhantomNativeShotContext.capture(actor, skill, false).status() == (job == residual
					? PhantomNativeShotContext.Status.UNCERTAIN : PhantomNativeShotContext.Status.KNOWN), "runtime affordability");
				result = AcademyScenario066.measure(scene, job.recipe(), null, AcademyScenario066.Target.ENEMY, null, () -> false);
			}
			require(result.outcome().equals("MEASURED"), "stock SS scene " + result.outcome());
			final var roll = result.atoms().stream().filter(atom -> atom.operation().equals("SS_DISCOUNT_" + shot)).findFirst()
				.orElseThrow(() -> new AssertionError("native stock discount " + result.atoms()));
			final var paid = result.atoms().stream().filter(atom -> atom.operation().equals("SS_PAID_" + shot)).findFirst().orElseThrow();
			final int amount = roll.after() == 1 ? price.alternate() : price.ordinary();
			final boolean affordable = gear.shots() >= amount;
			require(paid.after() == (affordable ? 1 : 0) && result.atoms().stream().anyMatch(atom ->
				atom.operation().equals("SS_ACTIVATION_" + shot) && atom.before() - atom.after() == amount) == affordable
				&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":Weapon" + weapon.getId() + ":TRIAL:SS_DISCOUNT_" + shot + ":OWNER") && entry.getValue() == roll.after()),
				"observed native amount and materialized probability");
			final int projectile = gear.supplies().getFirst().id();
			require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("AMMUNITION_" + projectile + "_COST")
				&& atom.before() - atom.after() == 1), "exact stock arrow or bolt debit");
			System.out.println("ACADEMY_068 NATIVE_SS_COST weapon=" + weapon.getId() + " stock=" + gear.shots() + " roll=" + roll.after()
				+ " paid=" + paid.after() + " cost=" + amount);
			baseline.requireRestored("ACADEMY_068_WEAPON_SS_CLEANUP");
		}
		final var ranged = statusJobs(export, "WEAPON_ATTACK_MP").stream().filter(job -> job.recipe().npcCount() > 0).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(ranged.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(ranged.recipe(), objective, 0, null, () -> false);
		final int weaponId = ranged.recipe().setup().left().getFirst().gear().pieces().getFirst().id();
		require(result.outcome().equals("MEASURED"), "stock bow MP scene " + result.outcome());
		final var roll = result.atoms().stream().filter(atom -> atom.operation().equals("ATTACK_MP_DISCOUNT")).findFirst()
			.orElseThrow(() -> new AssertionError("native MP discount " + result.atoms()));
		require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("MP_COST") && atom.after() < atom.before())
			&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(entry ->
				entry.getKey().endsWith(":Weapon" + weaponId + ":TRIAL:ATTACK_MP_DISCOUNT:OWNER") && entry.getValue() == roll.after()),
			"ranged roll with native MP debit and component projection");
		System.out.println("ACADEMY_068 NATIVE_ATTACK_MP_COST weapon=" + weaponId + " roll=" + roll.after());
		baseline.requireRestored("ACADEMY_068_WEAPON_MP_CLEANUP");
	}

	private static void checkWeaponProcs(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var magic = statusJobs(export, "WEAPON_PROC_MAGIC");
		final var critical = statusJobs(export, "WEAPON_PROC_CRITICAL");
		final var controls = statusJobs(export, "WEAPON_PROC_MAGIC_CONTROL");
		require(critical.stream().anyMatch(job -> job.recipe().npcCount() == 0) && critical.stream().anyMatch(job -> job.recipe().npcCount() > 0)
			&& !statusJobs(export, "WEAPON_PROC_CRITICAL_CONTROL").isEmpty(), "stock critical providers and controls in the frontier");
		final int weapon = 6312;
		final var stock = (Weapon) ItemData.getInstance().getTemplate(weapon);
		final var child = stock.getOnMagicSkillReference();
		require(child.getSkillId() == 3078 && child.getSkillLevel() == 3, "stock Magic Silence reference");
		for (boolean pvp : List.of(false, true))
		{
			final var job = magic.stream().filter(row -> (row.recipe().npcCount() == 0) == pvp
				&& row.recipe().setup().left().getFirst().gear().pieces().getFirst().id() == weapon).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "stock weapon skill " + pvp + " " + result.outcome());
			final String operation = "PROC_MAGIC_CHILD_" + child.getSkillId() + "_" + child.getSkillLevel();
			final var roll = result.atoms().stream().filter(atom -> atom.handler().equals("Weapon" + weapon)
				&& atom.operation().equals(operation)).findFirst().orElseThrow(() ->
					new AssertionError("native weapon roll " + job.objectiveId() + " " + result.atoms()));
			require(roll.skillId() == objective.first() && roll.rank() == objective.firstRank() && roll.before() == 0
				&& (roll.after() == 0 || roll.after() == 1)
				&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":Weapon" + weapon + ":TRIAL:" + operation + ":TARGET") && entry.getValue() == roll.after()),
				"observed native weapon probability is accepted by the component learner");
			if (pvp)
			{
				final int shot = job.recipe().setup().left().getFirst().gear().shotId();
				require(shot > 0 && result.atoms().stream().anyMatch(atom -> atom.handler().equals("StockCombatSupply")
					&& atom.operation().equals("SHOT_" + shot + "_COST") && atom.after() < atom.before()), "PvP cast spends a stock spiritshot");
			}
			final var control = controls.stream().filter(row -> row.objectiveId().equals(job.objectiveId())
				&& ((Weapon) ItemData.getInstance().getTemplate(row.recipe().setup().left().getFirst().gear().pieces().getFirst().id()))
					.getName().equals("Sword of Whispering Death")).findFirst().orElseThrow();
			if (!pvp)
			{
				final var resultWithout = AcademyScenario066.runBootstrapped(control.recipe(), objective, 0, null, () -> false);
				require(resultWithout.outcome().equals("MEASURED") && resultWithout.atoms().stream().noneMatch(atom ->
					atom.scope().equals("EQUIPMENT") && atom.operation().startsWith("PROC_MAGIC")), "stock base weapon has no SA roll");
			}
			System.out.println("ACADEMY_068 NATIVE_WEAPON_PROC weapon=" + weapon + " pvp=" + pvp + " resolved=" + roll.after());
			baseline.requireRestored("ACADEMY_068_WEAPON_PROC_CLEANUP");
		}
	}

	private static void checkReceivedProcs(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var pve = statusJobs(export, "DAMAGE_RECEIVED_PROC_PVE");
		final var pvp = statusJobs(export, "DAMAGE_RECEIVED_PROC_PVP");
		require(pve.stream().noneMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 445),
			"mirage requires Playable attacker");
		final var chain = AcademyScenario066.receivedChainEnd(SkillData.getInstance().getExactSkill(784, 1));
		require(chain != null && chain.getId() == 5562 && chain.getLevel() == 3, "exact progressive phoenix seed chain");
		for (var job : List.of(
			pvp.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == 445).findFirst()
				.orElseThrow(() -> new AssertionError("missing Mirage PvP provider")),
			pve.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == 784).findFirst()
				.orElseThrow(() -> new AssertionError("missing Phoenix forgotten-scroll PvE provider"))))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native received proc " + objective.first() + " " + result.outcome());
			final var roll = result.atoms().stream().filter(a -> a.handler().equals("TriggerSkillByDamageReceived")
				&& a.operation().equals("PROC_ROLL")).findFirst().orElseThrow(() ->
					new AssertionError("native eligible hit for " + objective.first() + " " + result.atoms()));
			require(roll.skillId() == objective.first() && roll.rank() == 1 && roll.before() == 0
				&& (roll.after() == 0 || roll.after() == 1)
				&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":TriggerSkillByDamageReceived:TRIAL:PROC_ROLL:OWNER") && entry.getValue() == roll.after()),
				"one observed native trial consumed per scene");
			for (var atom : result.atoms())
			{
				if (atom.handler().equals("TriggerSkillByDamageReceived") && atom.operation().contains("_CHILD_"))
				{
					require(objective.first() == 445 ? atom.operation().contains("_CHILD_5144_1_") : atom.operation().contains("_CHILD_5562_"),
						"stock child provenance " + atom);
				}
			}
			System.out.println("ACADEMY_068 NATIVE_RECEIVED_PROC " + objective.first() + ":1 resolved=" + roll.after()
				+ " trials=" + result.atoms().stream().filter(a -> a.operation().startsWith("PROC_ROLL")).count());
			baseline.requireRestored("ACADEMY_068_RECEIVED_PROC_CLEANUP");
		}
	}

	private static void checkRaidReinforcements(String export) throws Exception
	{
		final var profiles = List.of("CONTROL", "FLY_HALF", "FLY_QUARTER", "SHADOW_QUARTER", "PURSUES_HEALER", "PURSUES_MAGE",
			"DEFENDS_HEALER", "DEFENDS_MAGE", "CAST_SPEED");
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRAID_REINFORCEMENT_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 16 && AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(12), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 24 && AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(16), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 32 && AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(24), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 40, "first reinforcement arrival and group response budget");
		require(export.contains("\nGAP\t6832\t1\t-1\tIntrinsic\tSTOCK_RAID_REINFORCEMENT\t")
			&& export.contains("\nGAP\t6835\t1\t-1\tIntrinsic\tSTOCK_RAID_REINFORCEMENT\t"), "script-owned reinforcement marker routes");
		for (String profile : profiles)
		{
			final var jobs = statusJobs(excerpt, "RAID_REINFORCEMENT_" + profile);
			require(jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 4
				&& jobs.stream().allMatch(job -> job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
					&& job.recipe().leftClasses().length <= 9 && job.recipe().setup().encounter().equals("raid:stock")
					&& job.recipe().setup().npcCast().reinforcementDefense() == profile.startsWith("DEFENDS_")),
				"lawful ordinary raid party sizes for " + profile);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		int contacts = 0;
		for (var test : List.of(List.of("CONTROL", "25720", "6", "0"), List.of("CAST_SPEED", "25720", "7", "4"),
			List.of("DEFENDS_MAGE", "25722", "8", "1")))
		{
			final var job = statusJobs(excerpt, "RAID_REINFORCEMENT_" + test.getFirst()).stream().filter(row ->
				row.recipe().setup().npcs().getFirst().id() == Integer.parseInt(test.get(1))
					&& row.recipe().leftClasses().length == Integer.parseInt(test.get(2))).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "raid reinforcement " + test.getFirst() + " " + result.outcome());
			final int adds = Integer.parseInt(test.getLast());
			final var components = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean castSpeed = test.getFirst().equals("CAST_SPEED");
			require(result.metrics().getOrDefault("nativeRaidReinforcementTriggerHp", 0d) > 0
				&& result.metrics().getOrDefault("nativeRaidReinforcementMembers", -1d) == adds
				&& (castSpeed || components.entrySet().stream().anyMatch(e ->
					e.getKey().endsWith(":OBSERVE:ADDS:SOURCE") && e.getValue() == adds)),
				"native reinforcement " + test.getFirst() + " hpPermille=" + result.metrics().get("nativeRaidReinforcementBossHpPermille")
					+ " phases=" + result.metrics().get("nativeRaidReinforcementPhases") + " adds=" + result.metrics().get("nativeRaidReinforcementMembers")
					+ " componentDeltas=" + components.values());
			final int responses = result.metrics().getOrDefault("nativeRaidReinforcementContacts", 0d).intValue();
			final int incoming = result.metrics().getOrDefault("nativeRaidReinforcementIncoming", 0d).intValue();
			if (castSpeed)
			{
				final double before = result.metrics().getOrDefault("nativeRaidCastSpeedBefore", 0d);
				final double after = result.metrics().getOrDefault("nativeRaidCastSpeedAfter", 0d);
				require(before > 0 && after > before && responses > 0 && !result.actions().isEmpty()
					&& components.keySet().stream().anyMatch(key -> key.contains(":Buff:") && key.endsWith(":SOURCE")),
					"native low-HP cast speed and concurrent adds " + result.metrics() + " components=" + components);
				System.out.println("ACADEMY_068 NATIVE_RAID_LOW_HP_CAST_SPEED before=" + before + " after=" + after + " components=" + components.size());
			}
			if (test.getFirst().equals("DEFENDS_MAGE"))
			{
				require(job.recipe().setup().npcCast().recipient() == 2 && incoming == 1
					&& result.metrics().getOrDefault("nativeRaidReinforcementInitialHate", 0d) == 1d
					&& result.metrics().getOrDefault("nativeRaidReinforcementIncomingHp", 0d) > 0
					&& result.metrics().getOrDefault("nativeRaidReinforcementPeels", 0d) == 1d
					&& result.metrics().getOrDefault("nativeRaidReinforcementHeals", 0d) == 1d,
					"reinforcement wounds the mage, guardian changes its target and a party healer restores HP "
						+ result.metrics());
			}
			contacts += responses + incoming;
			System.out.println("ACADEMY_068 NATIVE_RAID_REINFORCEMENT " + test.getFirst() + " boss=" + test.get(1)
				+ " party=" + test.get(2) + " adds=" + adds + " addContacts=" + responses + " addAttacks=" + incoming
				+ " partyActions=" + result.actions().stream().collect(java.util.stream.Collectors.groupingBy(AcademyCampaign.Action::mechanic,
					java.util.TreeMap::new, java.util.stream.Collectors.counting())));
			baseline.requireRestored("ACADEMY_068_RAID_REINFORCEMENT_CLEANUP");
		}
		require(contacts > 0, "at least one native combat callback involving the actual reinforcement");
		System.out.println("ACADEMY_068 RAID_REINFORCEMENT_PLAN scenes=40 compatibleAtEightSeconds=16 contacts=" + contacts);
	}

	private static void checkMaguen(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFIELD_MAGUEN_PLASMA\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var jobs = statusJobs(excerpt, "FIELD_MAGUEN_PLASMA");
		require(jobs.size() == 12 && export.contains("GAP\t9060\t1\t-1\tIntrinsic\tSTOCK_MAGUEN_COLLECTOR\t")
			&& jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 8, "Maguen exact signal and party frontier");
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyMaguen068.SECONDS), java.util.Set.of(),
			java.util.Map.of(), java.util.Map.of()).eligible().size() == jobs.size(), "Maguen frontier reopens at its budget");
		require(jobs.stream().allMatch(job -> Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup())),
			"Maguen recipe and signal codec");
		final var initial = new AcademyActors.WorldBaseline();
		for (int signal : List.of(1, 2))
		{
			final var job = jobs.stream().filter(candidate -> candidate.recipe().setup().maguenPlasma().signal() == signal
				&& candidate.recipe().setup().maguenPlasma().bonusRank() == (signal == 1 ? 2 : 0)
				&& candidate.recipe().setup().maguenPlasma().previous() == (signal == 1 ? 2 : 1)).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && metrics.get("nativeMaguenSignal") == signal
				&& metrics.get("nativeMaguenPlasmaRank") == (signal == 1 ? 3d : 2d)
				&& metrics.get("nativeMaguenCollectorCount") == 1d && metrics.get("nativeMaguenKillingHit") > 0
				&& metrics.get("nativeMaguenRecipients") >= (signal == 1 ? 2d : 1d)
				&& (signal == 2 || metrics.get("nativeMaguenStatAfter") > metrics.get("nativeMaguenStatBefore"))
				&& !AcademyAdaptivePlanner.componentValues(objective, result).isEmpty(), "native Maguen signal " + signal + " " + result);
			initial.requireRestored("ACADEMY_068_MAGUEN_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_MAGUEN signal=" + signal + " stage=" + metrics.get("nativeMaguenPlasmaRank")
				+ " recipients=" + metrics.get("nativeMaguenRecipients") + " stat=" + metrics.get("nativeMaguenStatBefore")
				+ "->" + metrics.get("nativeMaguenStatAfter") + " followupActions=" + metrics.get("nativeMaguenFollowupActions"));
		}
	}

	private static void checkFoodlessPets(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFOODLESS_PET_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(12), java.util.Set.of(),
			java.util.Map.of(), java.util.Map.of());
		require(!plan.eligible().isEmpty() && plan.eligible().size() == excerpt.lines().count(), "foodless pet exact frontier");
		final var data = org.l2jmobius.gameserver.data.xml.PetDataTable.getInstance().getPetDataByItemId(13019);
		final var grants = org.l2jmobius.gameserver.phantoms.player.AcademyLinked066.petSkills(data, 85).stream()
			.filter(rank -> rank.getId() == 5748).toList();
		require(data.getFood().isEmpty() && grants.size() == 1 && grants.getFirst().getLevel() == 1
			&& grants.getFirst().getAffectRange() == 400, "exact stock control, Meteor Shower course rank and radius");
		final var baseline = new AcademyActors.WorldBaseline();
		for (String mode : List.of("PVE", "PVP"))
		{
			final var job = statusJobs(excerpt, "FOODLESS_PET_AREA_" + mode).stream().filter(candidate ->
			{
				final var objective = AcademyObjectivePlan.decode(candidate.objectiveId());
				return objective.first() == 5748 && objective.firstRank() == 1 && objective.linkedSource().equals("p13019");
			}).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && !metrics.get("primitiveSourceId").equals(metrics.get("primitiveOwnerId"))
				&& metrics.get("primitivePetControl") == 13019d, "native Meteor Shower issued by the exact pet in " + mode + " " + result);
			final int source = metrics.get("primitiveSourceId").intValue();
			final var atoms = result.atoms().stream().filter(atom -> atom.skillId() == 5748 && atom.rank() == 1
				&& atom.sourceId() == source && atom.after() < atom.before()).toList();
			final var victims = atoms.stream().filter(atom -> atom.handler().equals("PhysicalDamage")
				&& (atom.operation().equals("HP") || atom.operation().equals("CP")))
				.map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet());
			final var mp = atoms.stream().filter(atom -> atom.phase().equals("DEBIT") && atom.operation().equals("MP_COST")
				&& atom.targetId() == source).mapToDouble(atom -> atom.before() - atom.after()).sum();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(victims.size() >= 2 && victims.stream().allMatch(target -> result.recipients().get(target) == AcademyCampaign.Recipient.SECONDARY_ENEMY
				|| target == metrics.get("primitiveTargetId").intValue()) && mp > 0
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().matches(".*:(HP|CP):SECONDARY_ENEMY") && entry.getValue() < 0),
				"Meteor Shower damages multiple enemies, excludes allies and debits the pet's MP in " + mode + " " + values + " victims=" + victims + " mp=" + mp);
			baseline.requireRestored("ACADEMY_068_FOODLESS_PET_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_FOODLESS_PET " + mode + " control=13019 skill=5748:1 victims=" + victims.size()
				+ " mp=" + mp + " projected=" + values.size());
		}
		System.out.println("ACADEMY_068 FOODLESS_PET_PLAN scenes=" + plan.eligible().size());
	}

	private static void checkGroundHerbs(String export) throws Exception
	{
		final String excerpt = export.lines().filter(line -> line.startsWith("SCENE\tGROUND_HERB_PICKUP\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var jobs = statusJobs(excerpt, "GROUND_HERB_PICKUP");
		require(!jobs.isEmpty() && AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyGroundHerb068.SECONDS),
			java.util.Set.of(), java.util.Map.of(), java.util.Map.of()).eligible().size() == jobs.size(), "ground herb exact frontier");
		final var stock = new java.util.TreeMap<String, Long>();
		for (var job : jobs)
		{
			final var setup = job.recipe().setup();
			final var npc = NpcData.getInstance().getTemplate(setup.npcs().getFirst().id());
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
			require(AcademyGroundHerb068.configuredDrops(npc).contains(setup.groundHerb()) && setup.npcs().size() == 2
				&& AcademyGroundHerb068.ranks(setup.groundHerb()).contains(rank)
				&& Job.decode(job.encode()).recipe().setup().equals(setup), "lawful ground herb provider and recipe codec");
			stock.merge(setup.groundHerb() + ":" + rank.getId() + ":" + rank.getLevel(), 1L, Long::sum);
		}
		require(stock.values().stream().allMatch(count -> count == 2)
			&& jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 9, "SOLO and Party size frontiers");
		final var initial = new AcademyActors.WorldBaseline();
		final var focused = java.util.Map.of(8600, 2278, 8603, 2279, 8612, 2284, 8614, 2279, 10655, 2512);
		for (int item : List.of(8600, 8603, 8612, 8614, 10655))
		{
			final var job = jobs.stream().filter(candidate -> candidate.recipe().setup().groundHerb() == item
				&& (candidate.recipe().leftClasses().length > 1) == (item == 8603)
				&& AcademyObjectivePlan.decode(candidate.objectiveId()).first() == focused.get(item)).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeHerbConsumed", 0d) == 1
				&& metrics.get("nativeHerbItem") == item && metrics.get("nativeHerbKillingHit") > 0
				&& metrics.get("nativeHerbSharedKill") == (item == 8603 ? 1d : 0d)
				&& result.opening().relation().contains("@GROUND:" + item), "ground herb kill, recipient and native pickup " + item + " " + result);
			final double effect = item == 8612 ? metrics.getOrDefault("nativeHerbBuffsInstalled", 0d) : result.atoms().stream()
				.filter(atom -> atom.operation().equals(item == 8600 ? "HP" : "MP") && atom.ownerId() == atom.targetId())
				.mapToDouble(atom -> atom.after() - atom.before()).max().orElse(0);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double measured = item != 10655 ? effect : values.entrySet().stream()
				.filter(entry -> entry.getKey().endsWith(":Buff:ABSORB:HP:OWNER")).mapToDouble(java.util.Map.Entry::getValue).sum();
			require(measured > 0 && !values.isEmpty() && (item != 8612 || effect == 3)
				&& (item != 8614 || metrics.get("nativeHerbHpDeltaFraction") >= .9 && metrics.get("nativeHerbMpDeltaFraction") >= .9),
				"ground herb recovery, statuses or absorb " + item + " " + result.atoms());
			initial.requireRestored("ACADEMY_068_GROUND_HERB_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_GROUND_HERB item=" + item + " party=" + job.recipe().leftClasses().length
				+ " shared=" + metrics.get("nativeHerbSharedKill") + " effect=" + measured + " followupActions=" + result.actions().size());
		}
	}

	private static void checkSocialPull(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFIELD_SOCIAL_PULL_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademySocialPull068.SECONDS), java.util.Set.of(), java.util.Map.of(),
			java.util.Map.of()).eligible().size() == 18, "social pull exact frontier");
		final var sizes = java.util.stream.IntStream.rangeClosed(1, 9).boxed().toList();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var mode : AcademyScenarioSpec.Pull.values())
		{
			final var jobs = statusJobs(excerpt, "FIELD_SOCIAL_PULL_" + mode.name());
			require(jobs.stream().map(job -> job.recipe().leftClasses().length).sorted().toList().equals(sizes)
				&& jobs.stream().allMatch(job -> job.recipe().setup().fieldPull() == mode
					&& Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup())), "social pull modes and actor codec");
			final var job = jobs.stream().filter(candidate -> candidate.recipe().leftClasses().length == 4).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final boolean quiet = mode == AcademyScenarioSpec.Pull.TEMPTATION;
			require(quiet ? result.outcome().equals("MEASURED") : List.of("WIN", "LOSS", "DRAW", "TIMEOUT").contains(result.outcome()),
				"social pull native " + mode + " " + result.outcome());
			final var metrics = result.metrics();
			final double joined = metrics.get("nativeSocialPullJoined"), range = metrics.get("nativeSocialPullHelpRange");
			final double spacing = metrics.get("nativeSocialPullSpacing"), hp = metrics.get("nativeSocialPullFirstDamage");
			require(hp > 0 && metrics.get("nativeSocialPullEligible") >= 1 && (quiet
				? joined == 0 && spacing > range && result.atoms().stream().anyMatch(atom ->
					atom.handler().equals("AddHate") && atom.operation().equals("HATE") && atom.after() > atom.before())
				: joined > 0 && spacing <= range), "social pull paired outcome " + metrics);
			baseline.requireRestored("ACADEMY_068_SOCIAL_PULL_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_SOCIAL_PULL mode=" + mode + " joined=" + joined
				+ "/" + metrics.get("nativeSocialPullEligible") + " firstDamage=" + hp + " range=" + range + " spacing=" + spacing
				+ " followupActions=" + result.actions().size());
		}
	}

	private static void checkMagicResistance(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tMAGIC_RESISTANCE_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(12), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 4, "magic resistance exact frontier");
		require(export.contains("GAP\t3419\t1\t-1\tIntrinsic\tSTOCK_ITEM_TEMPLATE_MAGIC_RESISTANCE\t"),
			"magic resistance marker native route");
		final var baseline = new AcademyActors.WorldBaseline();
		for (boolean pvp : List.of(false, true))
		{
			final var jobs = statusJobs(excerpt, "MAGIC_RESISTANCE_" + (pvp ? "PVP" : "PVE"));
			require(jobs.stream().map(job -> magicResistanceItem(job.recipe(), pvp)).sorted().toList().equals(List.of(10207, 10208))
				&& jobs.stream().allMatch(job -> Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup())),
				"magic resistance item and exact recipe");
			final int item = pvp ? 10208 : 10207;
			final var job = jobs.stream().filter(candidate -> magicResistanceItem(candidate.recipe(), pvp) == item).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "magic resistance native cast " + result.outcome());
			final var metrics = result.metrics();
			require(metrics.getOrDefault("nativeMagicResistanceItem", 0d) == item
				&& metrics.get("nativeMagicResistanceEquipped") > metrics.get("nativeMagicResistanceControl")
				&& metrics.get("nativeMagicSuccessEquipped") < metrics.get("nativeMagicSuccessControl")
				&& result.atoms().stream().anyMatch(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
					&& (atom.operation().equals("HP") || atom.operation().equals("CP")) && atom.after() < atom.before()),
				"magic resistance equipped and native hit " + metrics + " atoms=" + result.atoms());
			baseline.requireRestored("ACADEMY_068_MAGIC_RESISTANCE_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_MAGIC_RESISTANCE mode=" + (pvp ? "PVP" : "PVE") + " item=" + item
				+ " resistance=" + metrics.get("nativeMagicResistanceControl") + "->" + metrics.get("nativeMagicResistanceEquipped")
				+ " success=" + metrics.get("nativeMagicSuccessControl") + "->" + metrics.get("nativeMagicSuccessEquipped"));
		}
	}

	private static int magicResistanceItem(AcademyCampaign.Recipe recipe, boolean pvp)
	{
		return (pvp ? recipe.setup().right() : recipe.setup().left()).getFirst().gear().pieces().getFirst().id();
	}

	private static void checkRaidPair(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRAID_PAIR_REGROUP\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(24), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 4, "paired raid exact frontier");
		final var jobs = statusJobs(excerpt, "RAID_PAIR_REGROUP");
		require(jobs.stream().map(job -> job.recipe().leftClasses().length).sorted().toList().equals(List.of(6, 7, 8, 9))
			&& jobs.stream().allMatch(job -> job.recipe().setup().pairedRaid() && job.recipe().durationSeconds() == 24
				&& Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup())), "paired raid sizes and codec");
		final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 6).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		require(result.outcome().equals("TIMEOUT"), "paired raid native result " + result.outcome());
		final var metrics = result.metrics();
		final int range = org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition.RANGE;
		require(metrics.get("nativeRaidPairStartDistance") > range && metrics.get("nativeRaidPairEndDistance") <= range
			&& metrics.get("nativeRaidPairAttackBlocked") == 1 && metrics.get("nativeRaidPairTankMoved") >= 20
			&& metrics.get("nativeRaidPairDefenseGain") > 0 && metrics.get("nativeRaidPairShieldMillis") >= 10000
			&& metrics.get("nativeRaidPairFirstStrikeHp") > 0,
			"paired raid native separation, regroup and recovery " + metrics + " actions="
				+ result.actions().stream().map(AcademyCampaign.Action::mechanic).distinct().toList());
		baseline.requireRestored("ACADEMY_068_RAID_PAIR_CLEANUP");
		System.out.println("ACADEMY_068 NATIVE_RAID_PAIR distance=" + metrics.get("nativeRaidPairStartDistance") + "->"
			+ metrics.get("nativeRaidPairEndDistance") + " tankMoved=" + metrics.get("nativeRaidPairTankMoved")
			+ " pDefGain=" + metrics.get("nativeRaidPairDefenseGain")
			+ " shieldMillis=" + metrics.get("nativeRaidPairShieldMillis") + " shieldedHeals=" + metrics.get("nativeRaidPairShieldedHeals")
			+ " resumedStrikeHp=" + metrics.get("nativeRaidPairFirstStrikeHp")
			+ " resumedHits=" + metrics.get("nativeRaidPairResumedHits"));
	}

	private static void checkMorale(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFIELD_MORALE_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(20), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 24, "field morale exact plan");
		try
		{
			AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(16), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
			throw new AssertionError("field morale dispatched below minimum budget");
		}
		catch (IllegalArgumentException empty)
		{ require("ACADEMY_068_COVERAGE_EMPTY".equals(empty.getMessage()), "field morale minimum budget"); }
		for (int tier = 0; tier <= 3; tier++)
		{
			final int expectedRank = Math.max(1, tier);
			final var jobs = statusJobs(excerpt, "FIELD_MORALE_" + tier);
			require(jobs.stream().map(row -> row.recipe().leftClasses().length).sorted().toList().equals(tier == 0
				? List.of(1, 2, 3) : List.of(3, 4, 5, 6, 7, 8, 9))
				&& jobs.stream().allMatch(row -> row.recipe().setup().npcCast().rank() == expectedRank), "field morale profile " + tier);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int tier : List.of(0, 3))
		{
			final int size = tier == 0 ? 3 : 4;
			final var row = statusJobs(excerpt, "FIELD_MORALE_" + tier).stream()
				.filter(job -> job.recipe().leftClasses().length == size).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(row.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(row.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals(tier == 0 ? "NO_PROGRESS" : "MEASURED"), "field morale native result " + result.outcome());
			final var metrics = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double power = metrics.get("nativeMoralePowerAfter") - metrics.get("nativeMoralePowerBefore");
			final double speed = metrics.get("nativeMoraleSpeedAfter") - metrics.get("nativeMoraleSpeedBefore");
			require(metrics.get("nativeMoraleTriggerHp") > 0 && metrics.get("nativeMoraleRank") == tier
				&& metrics.get("nativeMoraleRecipients") == (tier == 0 ? 0 : size)
				&& metrics.get("nativeMoraleLowerLevel") == (tier == 0 ? 0 : 1)
				&& (tier == 0 ? values.isEmpty() : power > 0 && speed > 0 && !values.isEmpty()), "native morale " + metrics);
			baseline.requireRestored("ACADEMY_068_MORALE_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_FIELD_MORALE rank=" + tier + " party=" + size
				+ " recipients=" + metrics.get("nativeMoraleRecipients") + " underLevel80=" + metrics.get("nativeMoraleLowerLevel")
				+ " pAtkDelta=" + power + " speedDelta=" + speed + " actions=" + result.actions().size());
		}
	}

	private static void checkKillSupport(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFIELD_KILL_REWARD_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(16), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		require(plan.eligible().size() == 171, "kill-support exact plan " + plan.eligible().size());
		final var presets = org.l2jmobius.gameserver.model.actor.LizardmenKillSupport.Preset.values();
		final var covered = new java.util.HashSet<String>();
		for (var preset : presets)
		{
			final var jobs = statusJobs(excerpt, "FIELD_KILL_REWARD_" + preset.name());
			require(jobs.stream().map(row -> row.recipe().leftClasses().length).distinct().count() == 9
				&& jobs.stream().allMatch(row -> row.recipe().setup().npcCast().killReward() == preset), "kill reward sizes " + preset);
			if (!preset.attempts().isEmpty())
			{
				jobs.forEach(row ->
				{
					final var cast = row.recipe().setup().npcCast();
					covered.add(cast.id() + ":" + cast.rank());
				});
			}
		}
		require(covered.size() == 14, "all exact onKill cast ranks");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var row : List.of(List.of("NO_REWARD", 6631, 0), List.of("LIFE", 6625, 1),
			List.of("POWER", 6631, 2), List.of("MANA_SPEED", 6628, 4)))
		{
			final var job = statusJobs(excerpt, "FIELD_KILL_REWARD_" + row.getFirst()).stream()
				.filter(candidate -> candidate.recipe().leftClasses().length == 2 && candidate.recipe().setup().npcCast().id() == (Integer) row.get(1))
				.findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(List.of("MEASURED", "NO_PROGRESS").contains(result.outcome()),
				"native kill reward " + row.getFirst() + " " + result.outcome());
			final var metrics = result.metrics();
			final var components = AcademyAdaptivePlanner.componentValues(objective, result);
			final double hp = components.entrySet().stream().filter(entry -> entry.getKey().endsWith(":HealPercent:INSTANT:HP:OWNER"))
				.mapToDouble(java.util.Map.Entry::getValue).sum();
			final double power = metrics.get("nativeFieldPowerAfter") - metrics.get("nativeFieldPowerBefore");
			final boolean valid = switch ((String) row.getFirst())
			{
				case "NO_REWARD" -> components.isEmpty();
				case "LIFE" -> hp > 0;
				case "POWER" -> power > 0 && metrics.getOrDefault("nativeFieldStatus", 0d) == 1d;
				default -> components.isEmpty() || components.keySet().stream().allMatch(key -> key.contains("@NPC_CAST:18919:"));
			};
			require(valid && metrics.getOrDefault("nativeFieldKillReward", 0d) == 1d
				&& metrics.getOrDefault("nativeFieldRewardAttempts", -1d) == ((Integer) row.getLast()).doubleValue(),
				"actual kill and native resolution " + row.getFirst() + " " + metrics + " " + components);
			baseline.requireRestored("ACADEMY_068_KILL_SUPPORT_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_KILL_SUPPORT " + row.getFirst() + " rank=" + objective.first() + ":" + objective.firstRank()
				+ " heal=" + hp + " pAtkDelta=" + power + " observed=" + metrics.get("nativeFieldRewardObserved")
				+ " attempts=" + metrics.get("nativeFieldRewardAttempts"));
		}
	}

	private static void checkFieldSupport(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFIELD_SUPPORT_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(16), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 36, "field support routes across solo and party sizes");
		final var profiles = List.of("RAINBOW_FROG_BOW", "RAINBOW_FROG_SWORD", "ENERGY_PLANT", "STICKY_MUSHROOM");
		for (String profile : profiles)
		{
			final var jobs = statusJobs(excerpt, "FIELD_SUPPORT_" + profile);
			require(jobs.size() == 9 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 9
				&& jobs.stream().allMatch(job -> job.recipe().setup().npcCast().fieldSupport()), "exact field support " + profile);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (String profile : profiles.subList(0, 3))
		{
			final var job = statusJobs(excerpt, "FIELD_SUPPORT_" + profile).stream().filter(row -> row.recipe().leftClasses().length == 2)
				.findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native field support " + profile + " " + result.outcome());
			final var components = AcademyAdaptivePlanner.componentValues(objective, result);
			final var metrics = result.metrics();
			final double powerDelta = metrics.get("nativeFieldPowerAfter") - metrics.get("nativeFieldPowerBefore");
			final double regenDelta = metrics.get("nativeFieldRegenAfter") - metrics.get("nativeFieldRegenBefore");
			final double heal = components.entrySet().stream().filter(entry -> entry.getKey().endsWith(":HealPercent:INSTANT:HP:OWNER"))
				.mapToDouble(java.util.Map.Entry::getValue).sum();
			final boolean plant = profile.equals("ENERGY_PLANT");
			require(metrics.getOrDefault("nativeFieldTriggerHp", 0d) > 0 && components.keySet().stream().anyMatch(key -> key.contains("@NPC_CAST:18919:"))
				&& (plant ? heal > 0 : metrics.getOrDefault("nativeFieldStatus", 0d) == 1 && regenDelta > 0
					&& (profile.endsWith("_BOW") ? powerDelta > 0 : powerDelta == 0)),
				"native source, conditional bow buff, or healing " + profile + " " + metrics + " " + components);
			baseline.requireRestored("ACADEMY_068_FIELD_SUPPORT_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_FIELD_SUPPORT " + profile + " rank=" + objective.first() + ":" + objective.firstRank()
				+ " pAtkDelta=" + powerDelta + " regenDelta=" + regenDelta + " heal=" + heal + " actions=" + result.actions().size());
		}
	}

	private static void checkFieldLure(String export) throws Exception
	{
		final var solo = statusJobs(export, "FIELD_LURE_SOLO");
		final var party = statusJobs(export, "FIELD_LURE_PARTY");
		require(solo.size() == 2 && party.size() == 16 && party.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 8
			&& party.stream().map(job -> job.recipe().npcCount()).distinct().count() == 2,
			"field lure exact SOLO and party group sizes");
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tFIELD_LURE_")).collect(java.util.stream.Collectors.joining("\n"));
		require(AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(16), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 18 && export.contains("GAP\t6427\t1\t-1\tIntrinsic\tSTOCK_FIELD_LURE\t"),
			"field lure exact provider and time budget");
		final var job = party.stream().filter(row -> row.recipe().leftClasses().length == 3 && row.recipe().npcCount() == 5).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "field lure native outcome " + result.outcome());
		final var metrics = result.metrics();
		final var components = AcademyAdaptivePlanner.componentValues(objective, result);
		require(metrics.getOrDefault("nativeMushroomTriggerHp", 0d) > 0 && metrics.getOrDefault("nativeMushroomMoved", 0d) >= 2
			&& metrics.getOrDefault("nativeMushroomStruck", 0d) >= 2 && metrics.getOrDefault("nativeMushroomStunned", 0d) >= 1
			&& components.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":OBSERVE:STUNNED_MOBS:SOURCE") && entry.getValue() > 0)
			&& result.actions().stream().anyMatch(action -> action.hp() > 0),
			"native lure movement, Shock, and fight against the group " + metrics + " components=" + components + " actions=" + result.actions().size());
		baseline.requireRestored("ACADEMY_068_FIELD_LURE_CLEANUP");
		System.out.println("ACADEMY_068 NATIVE_FIELD_LURE scenes=18 triggerHp=" + metrics.get("nativeMushroomTriggerHp")
			+ " moved=" + metrics.get("nativeMushroomMoved") + " reached=" + metrics.get("nativeMushroomReached")
			+ " struck=" + metrics.get("nativeMushroomStruck") + " stunned=" + metrics.get("nativeMushroomStunned")
			+ " partyActions=" + result.actions().size());
	}

	private static void checkRaidRecovery(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRAID_RECOVERY_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var jobs = new ArrayList<Job>();
		for (String role : List.of("GUARD", "GUARDED", "UNGUARDED"))
		{
			final var samples = statusJobs(excerpt, "RAID_RECOVERY_" + role);
			require(samples.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 4
				&& samples.stream().allMatch(job -> job.recipe().setup().npcCast().raidRecovery()
					&& job.recipe().setup().encounter().equals("raid:stock")), "lawful raid recovery " + role);
			jobs.addAll(samples);
		}
		require(AcademyCoverage068.adaptivePlan(excerpt + "\n" + export.lines().filter(line -> line.startsWith("SCENE\tRAID_REINFORCEMENT_CONTROL\t"))
				.findFirst().orElseThrow(), coverageLimits(), java.util.Set.of(), java.util.Map.of(), java.util.Map.of()).eligible().size() == 1
			&& AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(16), java.util.Set.of(), java.util.Map.of(), java.util.Map.of())
				.eligible().size() == jobs.size(), "raid recovery exercise budget");
		final var witness = jobs.stream().filter(job -> job.recipe().leftClasses().length == 7
			&& job.recipe().setup().npcCast().id() == 4178 && job.recipe().level() >= 38 && job.recipe().level() <= 68)
			.findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var objective = AcademyObjectivePlan.decode(witness.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(witness.recipe(), objective, 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "raid recovery " + result.outcome());
		final var components = AcademyAdaptivePlanner.componentValues(objective, result);
		require(result.metrics().getOrDefault("nativeRaidBurstWounded", 0d) >= 2
			&& result.metrics().getOrDefault("nativeRaidBurstRecoveredRecipients", 0d) >= 1
			&& components.keySet().stream().anyMatch(key -> key.endsWith(":HP:SECONDARY_ENEMY")),
			"raid area damage and heal on an actual recipient " + witness.recipe().setup().npcs() + " " + result.metrics() + " " + components);
		baseline.requireRestored("ACADEMY_068_RAID_RECOVERY_CLEANUP");
		System.out.println("ACADEMY_068 NATIVE_RAID_RECOVERY scenes=" + jobs.size() + " source=" + witness.recipe().setup().npcs().getFirst()
			+ " rank=" + witness.recipe().setup().npcCast().rank() + " wounded=" + result.metrics().get("nativeRaidBurstWounded")
			+ " recovered=" + result.metrics().get("nativeRaidBurstRecoveredRecipients") + " actions=" + result.actions().size());
	}

	private static void checkNpcElements(String export) throws Exception
	{
		final var rows = export.lines().filter(line -> line.startsWith("NPC_ELEMENT_SCENE\t")).map(line -> line.split("\t")).toList();
		final var profiles = rows.stream().map(row -> row[2]).collect(java.util.stream.Collectors.toSet());
		require(profiles.containsAll(List.of("SOLO", "PARTY", "BLUE", "RED", "RAID_GUARDED", "RAID_UNGUARDED"))
			&& rows.stream().map(row -> row[7]).distinct().count() == 6
			&& rows.stream().map(row -> row[2] + ":" + row[5] + ":" + row[6] + ":" + AcademyNpcElement068.bucket(Integer.parseInt(row[8])))
				.distinct().count() == rows.size(), "elemental sample by exact rank, real strength and admitted opponent profile");
		require(export.contains("\nGAP\t5462\t1\t-1\tIntrinsic\tSTOCK_NPC_TEMPLATE_ELEMENT\t")
			&& export.contains("\nGAP\t4275\t2\t-1\tIntrinsic\tSTOCK_NPC_TEMPLATE_ELEMENT\t")
			&& export.contains("\nGAP\t4275\t1\t-1\tIntrinsic\tUNRESOLVED\t"), "native template route only for exact stock correlations");
		for (String profile : profiles)
		{
			final var jobs = statusJobs(export, "NPC_ELEMENT_" + profile);
			require(jobs.stream().allMatch(job ->
			{
				final var recipe = job.recipe();
				final var cast = recipe.setup().npcCast();
				final var npc = recipe.setup().npcs().get(cast.source());
				return !AcademyActors.epicMonsterForm(npc.id()) && recipe.setup().left().get(cast.recipient()).gear() != null
					&& (!profile.startsWith("RAID") || recipe.setup().encounter().equals("raid:stock")
						&& recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY && recipe.leftClasses().length <= 9);
			}), "native stock source, gear and raid admission for " + profile);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		int settled = 0;
		for (var test : List.of(List.of("SOLO", "5462", "1"), List.of("PARTY", "4275", "3"), List.of("RAID_UNGUARDED", "5467", "1")))
		{
			final var row = rows.stream().filter(r -> r[2].equals(test.get(0)) && r[5].equals(test.get(1)) && r[6].equals(test.get(2)))
				.min(java.util.Comparator.comparingInt(r -> Integer.parseInt(r[8]))).orElseThrow();
			final var job = statusJobs(export, "NPC_ELEMENT_" + row[2]).stream()
				.filter(candidate -> candidate.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native elemental battle " + String.join(":", test) + " " + result.outcome());
			final var factor = result.atoms().stream().filter(a -> a.operation().equals("ATTRIBUTE_FACTOR")).findFirst().orElseThrow();
			final boolean weakness = test.get(1).equals("4275");
			require((weakness ? factor.after() > factor.before() : factor.after() < factor.before())
				&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(e ->
					e.getKey().contains(":PAIRED:ATTRIBUTE_FACTOR:") && e.getValue() == factor.after() - factor.before()),
				"native attribute interaction is retained by the component reader");
			final int receipt = result.metrics().getOrDefault("nativeNpcElementStrikeObserved", 0d).intValue();
			settled += receipt;
			System.out.println("ACADEMY_068 NATIVE_NPC_ELEMENT npc=" + row[3] + " profile=" + row[2] + " rank=" + row[5] + ":" + row[6]
				+ " template=" + row[8] + " factor=" + factor.before() + "->" + factor.after() + " attackSettled=" + receipt);
			baseline.requireRestored("ACADEMY_068_NPC_ELEMENT_CLEANUP");
		}
		require(settled == 3, "native incoming and outgoing ordinary swing callbacks including the ordinary raid");
		System.out.println("ACADEMY_068 NPC_ELEMENT_PLAN scenes=" + rows.size() + " profiles=" + profiles.size() + " attacksSettled=" + settled);
	}

	private static void checkRestoredRaidStats(Path root, String stock, String export) throws Exception
	{
		final var scenes = java.util.stream.Stream.of("UNGUARDED", "GUARDED", "UNGUARDED_DEFENSE", "GUARDED_DEFENSE")
			.flatMap(profile -> statusJobs(export, "RESTORED_RAID_STATUS_" + profile).stream()).toList();
		final var baseline = new AcademyActors.WorldBaseline();
		for (int skill : List.of(AcademyNpcScenario068.SONIC_STRIKE, AcademyNpcScenario068.EARTH_SHIFT, AcademyNpcScenario068.TORUMBA_ROAR))
		{
			final var jobs = scenes.stream().filter(job -> job.recipe().setup().npcCast().id() == skill).toList();
			require(jobs.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet())
				.equals(java.util.Set.of(6, 7, 8, 9)), "ordinary raid party frontier for " + skill);
			final var job = jobs.stream().filter(candidate ->
				candidate.recipe().setup().statuses().isEmpty() != (skill == AcademyNpcScenario068.EARTH_SHIFT)).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(result.outcome().equals("MEASURED") && !values.isEmpty(), "native raid status and consumed components " + skill + " " + result);
			final var atoms = result.atoms();
			final var changed = atoms.stream().filter(atom -> atom.phase().equals("STAT") && atom.before() != atom.after()).toList();
			if (skill == AcademyNpcScenario068.SONIC_STRIKE)
			{
				for (String stat : List.of("MAX_HP", "MAX_MP"))
				{
					require(changed.stream().anyMatch(atom -> atom.operation().equals(stat) && Math.abs(atom.after() / atom.before() - 0.9d) < .01d)
						&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":STAT:" + stat + ":OWNER") && entry.getValue() < 0),
						"native lowered ceiling is measured and projected " + stat + " " + atoms);
				}
				require(atoms.stream().anyMatch(atom -> atom.handler().equals("DamOverTime") && atom.phase().equals("TICK")
					&& atom.operation().equals("HP") && atom.after() < atom.before()), "native periodic HP loss " + atoms);
			}
			else if (skill == AcademyNpcScenario068.EARTH_SHIFT)
			{
				require(atoms.stream().anyMatch(atom -> atom.handler().equals("PhysicalDamage") && atom.operation().equals("HP")
					&& atom.after() < atom.before())
					&& atoms.stream().anyMatch(atom -> atom.handler().equals("Debuff") && atom.phase().equals("TRIAL")
						&& atom.operation().equals("RESIST"))
					&& changed.stream().filter(atom -> atom.handler().equals("Debuff") && atom.operation().equals("MOVE_SPEED"))
						.allMatch(atom -> atom.after() < atom.before()), "native Earth Shift damage and slow trials " + atoms);
				final var forecast = result.metrics().entrySet().stream()
					.filter(metric -> metric.getKey().startsWith(AcademyTactics.NPC_BURST_STOCK)).findFirst().orElseThrow();
				require(forecast.getValue() > 0, "physical stock forecast reads the native raid multiplier");
				final String domain = forecast.getKey().substring(AcademyTactics.NPC_BURST_STOCK.length());
				final String feature = "K@" + objective.first() + ":" + objective.firstRank() + "@NPC_BURST:" + domain + "!" + AcademyKnowledge.NPC_BURST_FACTOR;
				// A fatal hit or perfect shield block cannot calibrate the estimate. Exercise the same reader with a fixture.
				checkNpcBurstReplay(root, stock, job, objective, feature, values.getOrDefault(feature, 1d));
			}
			else
			{
				final int source = result.metrics().get("primitiveSourceId").intValue();
				final var trial = atoms.stream().filter(atom -> atom.handler().equals("Buff") && atom.phase().equals("TRIAL")
					&& atom.operation().equals("RESIST") && atom.targetId() == source).findFirst().orElseThrow();
				require(changed.stream().noneMatch(atom -> atom.targetId() != source)
					&& (trial.after() == 1 ? changed.isEmpty() : List.of("MOVE_SPEED", "POWER_ATTACK_SPEED", "MAGIC_ATTACK_SPEED").stream()
						.allMatch(stat -> changed.stream().anyMatch(atom -> atom.operation().equals(stat) && atom.after() > atom.before()))),
					"native Torumba buff or resistance affects only the caster " + atoms);
			}
			System.out.println("ACADEMY_068 NATIVE_RAID_STATS skill=" + skill + " party=" + job.recipe().leftClasses().length
				+ " stats=" + changed.stream().map(atom -> atom.operation() + ":" + atom.before() + "->" + atom.after()).toList()
				+ " hpTicks=" + atoms.stream().filter(atom -> atom.phase().equals("TICK") && atom.operation().equals("HP")).count()
				+ " resistanceTrials=" + atoms.stream().filter(atom -> atom.phase().equals("TRIAL") && atom.operation().equals("RESIST"))
					.map(atom -> atom.after()).toList());
			baseline.requireRestored("ACADEMY_068_RESTORED_RAID_STATS_CLEANUP");
		}
		System.out.println("ACADEMY_068 RESTORED_RAID_STATS_PLAN scenes=" + scenes.size());
	}

	private static void checkNpcPhysicalPower(String export) throws Exception
	{
		final var rows = export.lines().filter(line -> line.startsWith("NPC_PHYSICAL_POWER_SCENE\t"))
			.map(line -> line.split("\t")).toList();
		require(rows.stream().map(row -> row[5]).collect(java.util.stream.Collectors.toSet()).equals(java.util.Set.of("1", "2", "3"))
			&& !export.contains("\nGAP\t5622\t"), "the exact applied ranks of stock physical skill power");
		for (int rank = 1; rank <= 7; rank++)
		{
			final var passive = SkillData.getInstance().getExactSkill(5622, rank);
			require(passive != null && AcademyMechanics.bindings(passive).stream().anyMatch(binding ->
				binding.statDependencies().contains("PHYSICAL_SKILL_POWER")), "loaded physical skill power rank " + rank);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		int forecasts = 0;
		for (String passiveRank : List.of("1", "2", "3"))
		{
			final var row = rows.stream().filter(candidate -> candidate[5].equals(passiveRank)
				&& (passiveRank.equals("1") ? candidate[2].equals("SOLO") : candidate[2].startsWith("RAID_")))
				.findFirst().orElseThrow();
			final var job = statusJobs(export, "NPC_PHYSICAL_POWER_" + row[2]).stream()
				.filter(candidate -> candidate.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			require(passiveRank.equals("1") || job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY,
				"ordinary raid party only");
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var metrics = result.metrics();
			final var power = metrics.getOrDefault("nativeNpcPhysicalSkillPower", 0d);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(result.outcome().equals("MEASURED") && power == Integer.parseInt(passiveRank) + 1
				&& metrics.getOrDefault("nativeNpcHpDamage", 0d) > 0
				&& result.atoms().stream().anyMatch(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
					&& atom.sourceId() == metrics.get("primitiveSourceId") && atom.handler().equals("PhysicalDamage")
					&& atom.operation().equals("HP") && atom.after() < atom.before()) && !values.isEmpty(),
				"native cast with physical skill multiplier " + passiveRank + " " + result);
			if (metrics.keySet().stream().anyMatch(key -> key.startsWith(AcademyTactics.NPC_BURST_STOCK))) { forecasts++; }
			System.out.println("ACADEMY_068 NATIVE_NPC_PHYSICAL_POWER npc=" + row[3] + " passive=" + row[4] + ":" + passiveRank
				+ " cast=" + row[6] + ":" + row[7] + " multiplier=" + power + " hp=" + metrics.get("nativeNpcHpDamage"));
			baseline.requireRestored("ACADEMY_068_NPC_PHYSICAL_POWER_CLEANUP");
		}
		require(forecasts > 0, "native physical skill power reaches the burst forecast");
		System.out.println("ACADEMY_068 NPC_PHYSICAL_POWER_PLAN scenes=" + rows.size());
	}

	private static void checkRestoredStockItems(String export) throws Exception
	{
		final var field = statusJobs(export, "RESTORED_STOCK_ITEM_PVE");
		final var pvp = statusJobs(export, "RESTORED_STOCK_ITEM_PVP");
		final var raid = statusJobs(export, "RESTORED_STOCK_ITEM_RAID");
		require(field.size() == 18 && pvp.size() == 27 && raid.size() == 8,
			"self and friendly-area movement across solo, party, PvP and normal raids");
		for (int rank : List.of(22172, 22173, 22177))
		{
			require(!export.contains("\nGAP\t" + rank + "\t") && pvp.stream()
				.filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == rank)
				.map(job -> job.recipe().leftClasses().length).distinct().count() == 9, "stock item rank and party frontier " + rank);
		}
		require(raid.stream().allMatch(job -> job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY)
			&& raid.stream().anyMatch(job -> job.recipe().npcCount() > 1)
			&& raid.stream().anyMatch(job -> job.recipe().npcCount() == 1), "movement in guarded and unguarded ordinary raids");
		final var self = field.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 21032
			&& job.recipe().leftClasses().length == 1).findFirst().orElseThrow();
		final var group = pvp.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 21033
			&& job.recipe().leftClasses().length == 3).findFirst().orElseThrow();
		final var recovery = pvp.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 21037
			&& job.recipe().leftClasses().length == 1).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(self, group, recovery))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final int item = objective.itemId();
			final String cost = "ITEM_" + item + "_COST";
			require(result.outcome().equals("MEASURED") && result.atoms().stream().filter(atom -> atom.operation().equals(cost))
				.mapToDouble(atom -> atom.before() - atom.after()).sum() == 1, "one native consumable spent " + item + " " + result);
			final int caster = result.metrics().get("primitiveOwnerId").intValue();
			final String operation = job == recovery ? "CP" : "MOVE_SPEED";
			final var changes = result.atoms().stream().filter(atom -> atom.operation().equals(operation)
				&& atom.phase().equals(job == recovery ? "INSTANT" : "STAT") && atom.after() > atom.before()).toList();
			final int count = job == group ? job.recipe().leftClasses().length : 1;
			require(changes.size() == count && changes.stream().anyMatch(atom -> atom.targetId() == caster)
				&& changes.stream().allMatch(atom -> atom.targetId() == caster
					|| result.recipients().get(atom.targetId()) == AcademyCampaign.Recipient.SECONDARY_ALLY)
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":" + operation + ":OWNER") && entry.getValue() > 0),
				"native self and friendly item writes reach the component consumer " + item + " " + result.atoms());
			if (job == recovery)
			{
				require(changes.getFirst().after() - changes.getFirst().before() == 300, "flat native CP restoration");
			}
			else
			{
				require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("DURATION_SECONDS") && atom.after() == 15)
					&& changes.stream().allMatch(atom -> atom.after() <= org.l2jmobius.gameserver.config.PlayerConfig.MAX_RUN_SPEED),
					"native duration and run speed cap");
			}
			System.out.println("ACADEMY_068 NATIVE_STOCK_COMBAT_ITEM item=" + item + " rank=" + objective.first() + ":" + objective.firstRank()
				+ " debit=1 " + operation + "=" + changes.stream().map(atom -> atom.before() + "->" + atom.after()).toList());
			baseline.requireRestored("ACADEMY_068_RESTORED_STOCK_ITEM_CLEANUP");
		}
	}

	private static void checkStockDefenceHeal(String export) throws Exception
	{
		final var field = statusJobs(export, "STOCK_DEFENCE_HEAL_PVE");
		final var pvp = statusJobs(export, "STOCK_DEFENCE_HEAL_PVP");
		final var raid = statusJobs(export, "STOCK_DEFENCE_HEAL_RAID");
		require(field.size() == 27 && pvp.size() == 27 && raid.size() == 12, "defence and recovery scenes by domain");
		for (int id : List.of(22170, 22171, 22174))
		{
			require(!export.contains("\nGAP\t" + id + "\t"), "restored item has a native component " + id);
			for (var domain : List.of(field, pvp, raid))
			{
				final var rows = domain.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == id).toList();
				require(rows.stream().allMatch(job -> job.recipe().durationSeconds() == 12)
					&& rows.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet())
						.equals(domain == raid ? Set.of(6, 7, 8, 9) : Set.of(1, 2, 3, 4, 5, 6, 7, 8, 9)),
					"exact party sizes and duration " + id);
				if (domain == raid)
				{
					require(rows.stream().anyMatch(job -> job.recipe().npcCount() == 1)
						&& rows.stream().anyMatch(job -> job.recipe().npcCount() > 1), "item available for both normal raid rosters");
				}
			}
		}
		final var physical = field.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 21030
			&& job.recipe().leftClasses().length == 1).findFirst().orElseThrow();
		final var magic = raid.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 21031
			&& job.recipe().npcCount() > 1).findFirst().orElseThrow();
		final var healing = pvp.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 21034
			&& job.recipe().leftClasses().length == 3).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(physical, magic, healing))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_STOCK_DEFENCE_HEAL_CLEANUP");
			final int item = objective.itemId();
			require(result.outcome().equals("MEASURED") && result.atoms().stream().filter(atom -> atom.operation().equals("ITEM_" + item + "_COST"))
				.mapToDouble(atom -> atom.before() - atom.after()).sum() == 1, "one exact native item debit " + item + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final int owner = result.metrics().get("primitiveOwnerId").intValue();
			if (job == healing)
			{
				final var healed = result.atoms().stream().filter(atom -> atom.handler().equals("Heal") && atom.operation().equals("HP")).toList();
				require(healed.size() == 3 && healed.stream().anyMatch(atom -> atom.targetId() == owner)
					&& healed.stream().allMatch(atom -> Math.abs(atom.after() - atom.before() - 500) < 1e-8 && (atom.targetId() == owner
						|| result.recipients().get(atom.targetId()) == AcademyCampaign.Recipient.SECONDARY_ALLY))
					&& hasComponentDelta(values, ":Heal:INSTANT:HP:OWNER", true)
					&& hasComponentDelta(values, ":Heal:INSTANT:HP:SECONDARY_ALLY", true),
					"flat native area recovery for allies only: " + healed + " roles=" + result.recipients() + " components=" + values);
				System.out.println("ACADEMY_068 STOCK_DEFENCE_HEAL item=" + item + " heal=500 allies=3 debit=1");
				continue;
			}
			final String defence = job == physical ? "POWER_DEFENCE" : "MAGIC_DEFENCE";
			require(values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Buff:STAT:" + defence + ":OWNER") && entry.getValue() >= 10000)
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Buff:STAT:CANCEL_VULN:OWNER") && entry.getValue() == -80)
				&& result.atoms().stream().anyMatch(atom -> atom.operation().equals("DURATION_SECONDS") && atom.after() == 10),
				"native defence and cancel resistance reach the component consumer " + item + " " + values);
			System.out.println("ACADEMY_068 STOCK_DEFENCE_HEAL item=" + item + " stat=" + defence + " cancelVuln=-80 seconds=10 debit=1");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkStockElementScrolls(String export) throws Exception
	{
		final var field = statusJobs(export, "STOCK_ELEMENT_SCROLL_PVE");
		final var pvp = statusJobs(export, "STOCK_ELEMENT_SCROLL_PVP");
		final var raid = statusJobs(export, "STOCK_ELEMENT_SCROLL_RAID");
		final var skills = SkillData.getInstance();
		for (int item = 20523; item <= 20527; item++)
		{
			final int id = item;
			final int rank = id - 20523 + 22079;
			final var skill = skills.getExactSkill(rank, 1);
			final byte element = AcademyElementScroll068.element(skill, id);
			require(element >= 0 && !export.contains("\nGAP\t" + rank + "\t")
				&& !export.contains("\nBLOCKED_ITEM_TARGET\t" + id + "\t") && skill.getHitTime() == 4000
				&& skill.getAbnormalTime() == 3600 && skill.getTargetType() == TargetType.SELF,
				"exact elemental item, self target and timing " + id);
			final var fields = field.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == id).toList();
			require(fields.size() == 18 && fields.stream().allMatch(job -> matchingScrollNpc(job, element))
				&& fields.stream().filter(job -> job.recipe().npcCount() == 1).map(job -> job.recipe().leftClasses().length).distinct().count() == 9
				&& fields.stream().filter(job -> job.recipe().npcCount() == 2).map(job -> job.recipe().leftClasses().length).distinct().count() == 9,
				"single and pack field scenes with matching element " + id);
			final var versus = pvp.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == id).toList();
			require(versus.size() == 9 && versus.stream().allMatch(job ->
				job.recipe().leftClasses().length + job.recipe().rightClasses().length == 10
				&& org.l2jmobius.gameserver.model.item.holders.Elementals.getItemElement(
					job.recipe().setup().right().getFirst().gear().pieces().getFirst().attributes().getFirst().stone()) == element),
				"mixed PvP rosters and exact attacker item element " + id);
			require(raid.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == id).allMatch(job ->
				job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY && matchingScrollNpc(job, element)),
				"normal raids have an eligible matching opponent and a legal party");
		}
		require(raid.stream().anyMatch(job -> job.recipe().npcCount() > 1)
			&& raid.stream().anyMatch(job -> job.recipe().npcCount() == 1), "guarded and unguarded elemental raid samples");
		final var water = field.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 20523
			&& job.recipe().leftClasses().length == 1 && job.recipe().npcCount() == 1).findFirst().orElseThrow();
		final var holy = pvp.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == 20526
			&& job.recipe().rightClasses().length == 1).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(water, holy))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final int item = objective.itemId();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_ELEMENT_SCROLL_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var stat = job == water ? "WATER_RES" : "HOLY_RES";
			final int expected = job == water ? 20 : 23;
			require(result.outcome().equals("MEASURED") && result.atoms().stream().filter(atom -> atom.operation().equals("ITEM_" + item + "_COST"))
				.mapToDouble(atom -> atom.before() - atom.after()).sum() == 1
				&& values.entrySet().stream().anyMatch(v -> v.getKey().endsWith(":Buff:STAT:" + stat + ":OWNER") && v.getValue() == expected)
				&& hasComponentDelta(values, ":ItemElementResistance:PAIRED:ATTRIBUTE_FACTOR:OWNER", false)
				&& result.metrics().getOrDefault("nativeElementScrollHitHp", 0d) + result.metrics().getOrDefault("nativeElementScrollHitCp", 0d) > 0,
				"elemental stat, exact item debit, native damage factor and actual matched strike " + item + " "
					+ result.outcome() + " " + result.metrics() + " " + values);
			System.out.println("ACADEMY_068 ELEMENT_SCROLL item=" + item + " stat=" + stat + " delta=" + expected + " debit=1 matchedHit=true");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static boolean matchingScrollNpc(Job job, byte element)
	{
		return job.recipe().durationSeconds() == 12 && job.recipe().setup().npcs().stream()
			.anyMatch(npc -> AcademyElementScroll068.matches(NpcData.getInstance().getTemplate(npc.id()), element));
	}

	private static void checkSeedWormSelection(String export) throws Exception
	{
		final var rows = export.lines().filter(row -> row.startsWith("SCENE\tSEED_WORM_SELECTION_")).toList();
		require(rows.size() == 105, "complete Worm selector profiles across exact party dimensions");
		final var jobs = rows.stream().map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		final var cells = new java.util.HashSet<String>();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var before = cast.wormState();
			final int selected = org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(cast.id(), before.abnormalLevel(),
				before.hpPermille() == 0 ? 1000 : before.hpPermille(), 1000);
			require(selected == cast.rank() && AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(recipe)
				&& Job.decode(job.encode()).encode().equals(job.encode())
				&& cells.add(cast.id() + ":" + before.abnormalLevel() + ":" + before.hpPermille() + ":" + recipe.leftClasses().length),
				"exact native branch and stable Worm profile");
		}
		for (int id : List.of(5866, 5870))
		{
			require(org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 8, 300, 1000) == 3
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 8, 301, 1000) == 2
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 9, 600, 1000) == 6
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 9, 601, 1000) == 5
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 9, 900, 1000) == 5
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 9, 901, 1000) == 4
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(id, 10, 601, 1000) == 8,
				"inclusive direct Worm HP thresholds for " + id);
		}
		require(org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(5867, 8, 1000, 1000) == 3
			&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.selectRank(5872, 10, 1000, 1000) == 0,
			"stock Soul cone exception and saturated area slot");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5870, 5868, 5871))
		{
			final int expected = id == 5870 ? 2 : id == 5868 ? 7 : 10;
			final var job = jobs.stream().filter(entry -> entry.recipe().leftClasses().length == 6
				&& entry.recipe().setup().npcCast().id() == id && entry.recipe().setup().npcCast().rank() == expected).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = runWormSelection(recipe, objective, baseline);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeSeedWormResolvedRank", 0d) == expected
				&& metrics.getOrDefault("nativeSeedWormPriorLevel", -1d) == cast.wormState().abnormalLevel()
				&& metrics.getOrDefault("nativeSeedWormPrimingCasts", -1d) >= (id == 5870 ? 0 : id == 5868 ? 1 : 2)
				&& result.atoms().stream().anyMatch(atom -> atom.skillId() == id && atom.rank() == expected),
				"live post-precursor Worm selection " + id + ":" + expected + " " + result.outcome() + " " + metrics);
			System.out.println("ACADEMY_068 SEED_WORM_SELECTION id=" + id + " rank=" + expected
				+ " prior=" + metrics.get("nativeSeedWormPriorLevel") + " primingCasts=" + metrics.get("nativeSeedWormPrimingCasts"));
		}
		// Use the same live stack with the non-damaging Ground Shaker precursor.
		final var job = jobs.stream().filter(entry -> entry.recipe().leftClasses().length == 6
			&& entry.recipe().setup().npcCast().id() == 5872 && entry.recipe().setup().npcCast().rank() == 10).findFirst().orElseThrow();
		final var recipe = job.recipe();
		final var setup = recipe.setup();
		final var saturated = AcademyScenarioSpec.NpcCast.selectingWorm(5872, 10, new AcademyScenarioSpec.WormState(10, 0));
		final var capped = new AcademyScenarioSpec(setup.left(), List.of(), setup.npcs(), setup.encounter(), List.of(), saturated);
		final var control = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed(), recipe.loadout(), recipe.durationSeconds(), false, recipe.fixtureSeed(), capped);
		final var refusal = runWormSelection(control, AcademyObjectivePlan.decode(job.objectiveId()), baseline);
		require(refusal.outcome().equals("UNSUPPORTED_EXACT_SEED_WORM_SELECTION_NO_CAST") && refusal.atoms().isEmpty(),
			"no area cast at saturated abnormal slot " + refusal.outcome());
		System.out.println("ACADEMY_068 SEED_WORM_SELECTION_SATURATED id=5872 level=10 result=NO_CAST");
	}

	private static AcademyCampaign.Result runWormSelection(Recipe recipe, AcademyObjectivePlan.Objective objective,
		AcademyActors.WorldBaseline baseline) throws Exception
	{
		AcademyCampaign.Result result = null;
		for (int attempt = 0; attempt < 3; attempt++)
		{
			result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_SEED_WORM_SELECTION_CLEANUP");
			if (!List.of("UNSUPPORTED_EXACT_SEED_WORM_SLOT_NOT_APPLIED", "UNSUPPORTED_EXACT_NPC_CAST_WITHOUT_NATIVE_WRITE")
				.contains(result.outcome())) { return result; }
		}
		return result;
	}

	private static void checkSeedWorms(String export) throws Exception
	{
		final var rows = export.lines().filter(row -> row.startsWith("SCENE\tSEED_WORM_") && !row.startsWith("SCENE\tSEED_WORM_SELECTION_")).toList();
		require(rows.size() == 544 && export.lines().filter(row -> row.startsWith("SEED_WORM_RANK\t")).count() == 85
			&& export.contains("\nSEED_WORM_RANK\t5874\t1\tORDINARY_PRECURSOR_UNAVAILABLE\n")
			&& export.contains("\nSEED_WORM_RANK\t5875\t1\tSTOCK_CAST_NOT_FOUND\n"), "exact executable and unavailable Worm ranks");
		final var jobs = rows.stream().map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		final var cells = new java.util.HashSet<String>();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var setup = recipe.setup();
			final var cast = setup.npcCast();
			final int template = AcademySeedInfinity068.template(setup.encounter());
			final var npc = org.l2jmobius.gameserver.data.xml.NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
			require(AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(recipe)
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.stageMonsters(template).contains(npc.getId())
				&& org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.precursor(npc, cast.id()) != null
				&& cells.add(cast.id() + ":" + cast.rank() + ":" + recipe.leftClasses().length + ":" + recipe.npcCount()),
				"stock precursor, fixture and unique Worm cell");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5868, 5871, 5872))
		{
			final var job = jobs.stream().filter(entry -> entry.recipe().leftClasses().length == 7 && entry.recipe().npcCount() == 2
				&& entry.recipe().setup().npcCast().id() == id && entry.recipe().setup().npcCast().rank() == 3).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var recipe = job.recipe();
			final var setup = recipe.setup();
			AcademyCampaign.Result result = null;
			java.util.Map<String, Double> values = java.util.Map.of();
			for (int attempt = 0; attempt < 5; attempt++)
			{
				result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_SEED_WORM_CLEANUP");
				if (result.outcome().equals("MEASURED"))
				{
					values = AcademyAdaptivePlanner.componentValues(objective, result);
					if (result.metrics().getOrDefault("nativeSeedWormApplied", 0d) >= 2
						&& hasComponentDelta(values, ":DamOverTime:TICK:HP:SECONDARY_ENEMY", false)) { break; }
				}
				else if (!List.of("UNSUPPORTED_EXACT_NPC_CAST_WITHOUT_NATIVE_WRITE", "UNSUPPORTED_EXACT_NPC_AURA_WITHOUT_RECIPIENT")
					.contains(result.outcome())) { break; }
			}
			require(result != null && result.outcome().equals("MEASURED"),
				"native Worm cast " + id + " " + (result == null ? "NO_RESULT" : result.outcome()));
			final double recipients = result.metrics().getOrDefault("nativeSeedWormRecipients", 0d);
			require(result.metrics().getOrDefault("nativeSeedWormPrecursor", 0d) > 0
				&& recipients >= 2 && (id != 5871 || recipients < recipe.leftClasses().length)
				&& (id != 5872 || recipients == recipe.leftClasses().length)
				&& result.metrics().getOrDefault("nativeSeedWormApplied", 0d) >= 2
				&& hasComponentDelta(values, ":DamOverTime:TICK:HP:SECONDARY_ENEMY", false),
				"native precursor, area geometry and periodic HP consumer " + id + " " + result.metrics() + " " + values);
			System.out.println("ACADEMY_068 SEED_WORM id=" + id + " recipients=" + recipients
				+ " applied=" + result.metrics().get("nativeSeedWormApplied") + " precursor=" + result.metrics().get("nativeSeedWormPrecursor"));
			if (id == 5872)
			{
				final var outsider = new AcademyScenarioSpec(setup.left(), List.of(), setup.npcs(), "ordinary", List.of(), setup.npcCast());
				final var control = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
					recipe.seed(), recipe.loadout(), recipe.durationSeconds(), false, recipe.fixtureSeed(), outsider);
				require(AcademyScenario066.runBootstrapped(control, objective, 0, null, () -> false).outcome()
					.equals("UNSUPPORTED_EXACT_NPC_RANK_SOURCE"), "the dynamic Worm source is restricted to a stock Seed stage");
				baseline.requireRestored("ACADEMY_068_SEED_WORM_OUTSIDE_CLEANUP");
			}
		}
	}

	private static void checkSeedCures(String export) throws Exception
	{
		final var cures = export.lines().filter(row -> row.startsWith("SCENE\tSEED_CURE_")).toList();
		require(cures.size() == 296 && !export.contains("\nGAP\t2625\t") && !export.contains("\nGAP\t2626\t") && !export.contains("\nGAP\t2627\t")
			&& export.contains("\nNPC_PRESENTATION_ONLY\t6133\t1\tNONCOMBAT\tCOSMETIC_BIG_HEAD\t")
			&& export.contains("\nNPC_PRESENTATION_ONLY\t6265\t1\tNONCOMBAT\tTIMED_VISUAL_SEPARATE_FROM_6264_BOOM\t")
			&& export.contains("\nNPC_THREAT_ONLY_PLACEHOLDER\t6135\t1\tUNRESOLVED\tANGRY_BUNNY_EVENT_PROVIDER_ABSENT\t"),
			"Seed cure planner and source classification");
		final var cells = new java.util.HashSet<String>();
		for (String row : cures)
		{
			final var job = Job.decode(row.split("\t", 3)[2]);
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final int template = AcademySeedInfinity068.template(recipe.setup().encounter());
			require(objective.matchesFixture(recipe) && AcademySeedInfinity068.admits(template, objective.itemId(), objective.first(), objective.firstRank())
				&& cells.add(row.split("\t", 3)[1] + ":" + objective.itemId() + ":" + recipe.leftClasses().length + ":" + recipe.npcCount())
				&& recipe.setup().statuses().stream().allMatch(status -> status.retain()
					&& AcademySeedInfinity068.cureSources(objective.itemId()).contains(status.id())),
				"exact Seed cure template, chronology and disjoint cells");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		final var jobs = cures.stream().map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		for (int id : List.of(5870, 5866, 5873, 5879))
		{
			final var job = jobs.stream().filter(entry -> entry.recipe().leftClasses().length == (id == 5879 ? 3 : 5) && entry.recipe().npcCount() == 2
				&& entry.recipe().setup().encounter().equals("seed:115") && entry.recipe().setup().statuses().size() == 1
				&& entry.recipe().setup().statuses().getFirst().id() == id).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			AcademyCampaign.Result result = null;
			for (int attempt = 0; attempt < 8; attempt++)
			{
				result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_SEED_CURE_CLEANUP");
				if (!result.outcome().equals("UNSUPPORTED_EXACT_STATUS_NOT_APPLIED")) { break; }
			}
			final int item = objective.itemId();
			require(result != null && result.outcome().equals("MEASURED"), "native Seed cure setup " + item + " " + id + " "
				+ (result == null ? "NO_RESULT" : result.outcome()));
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final String operation = "REMOVED_EXACT_" + id + "_1";
			require(result.metrics().getOrDefault("nativeSeedInstanceTemplate", 0d) == 115
				&& result.atoms().stream().filter(atom -> atom.operation().equals("ITEM_" + item + "_COST"))
					.mapToDouble(atom -> atom.before() - atom.after()).sum() == 1
				&& values.keySet().stream().anyMatch(key -> key.contains(":DispelBySlot:") && key.contains(operation)) == (id != 5879),
				"native exact cure/debit/cap " + item + " " + id + " " + result.outcome() + " " + values);
			System.out.println("ACADEMY_068 SEED_CURE item=" + item + " rank=" + id + ":1 removed=" + (id != 5879));
			if (id == 5873)
			{
				final var ordinary = new AcademyScenarioSpec(recipe.setup().left(), List.of(), recipe.setup().npcs(), "ordinary", List.of());
				final var control = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
					recipe.seed(), recipe.loadout(), recipe.durationSeconds(), false, recipe.fixtureSeed(), ordinary);
				require(AcademyScenario066.runBootstrapped(control, objective, 0, null, () -> false).outcome()
					.equals("UNSUPPORTED_ITEM_SKILL_SOURCE_OR_CONDITION"), "native refusal outside Seed of Infinity");
				baseline.requireRestored("ACADEMY_068_SEED_CURE_OUTSIDE_CLEANUP");
			}
		}
	}

	private static void checkNaiaSelfDestruct(String export) throws Exception
	{
		final var jobs = export.lines().filter(row -> row.startsWith("SCENE\tNAIA_SELF_DESTRUCT_"))
			.map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		require(jobs.size() == 18 && !export.contains("\nNPC_THREAT_ONLY_PLACEHOLDER\t5528\t"), "Naia native planner and placeholder retirement");
		final var shapes = new java.util.HashSet<String>();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var setup = recipe.setup();
			require(shapes.add(setup.left().size() + ":" + setup.npcs().size())
				&& setup.npcCast().id() == 5528 && setup.npcCast().rank() == 1 && setup.encounter().equals("ordinary")
				&& setup.npcs().stream().allMatch(npc -> npc.id() == 18490 && npc.level() == 86), "Naia exact lawful fixtures");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int count : List.of(1, 2))
		{
			final var job = jobs.stream().filter(entry -> entry.recipe().npcCount() == count
				&& entry.recipe().leftClasses().length == (count == 1 ? 1 : 3)).findFirst().orElseThrow();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && result.opening().relation().contains("@NPC_CAST:18490:86:")
				&& metrics.getOrDefault("nativeNaiaDetonations", 0d) == count && result.rightSurvivors() == 0
				&& metrics.getOrDefault("nativeNaiaPrimaryDamage", 0d) >= 2000
				&& (count == 1 || metrics.getOrDefault("nativeNaiaLinkedDamage", 0d) >= 2000),
				"native Naia trigger, chain, damage and lifecycle " + count + " " + result.outcome() + " " + metrics + " " + result.atoms());
			require(result.atoms().stream().filter(atom -> atom.handler().equals("StaticDamage") && atom.skillId() == 5528)
				.map(org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom::sourceId).distinct().count() == count,
				"one native damage source per detonation");
			final var values = AcademyAdaptivePlanner.componentValues(AcademyObjectivePlan.decode(job.objectiveId()), result);
			require(hasComponentDelta(values, ":StaticDamage:INSTANT:HP:OWNER", false)
				&& (count == 1 || (hasComponentDelta(values, ":NaiaSelfDestruct:OBSERVE:CHAIN_DETONATIONS:OWNER", true)
					&& hasComponentDelta(values, ":NaiaSelfDestruct:OBSERVE:CHAIN_DAMAGE:OWNER", false))),
				"exact primary and linked damage reach the existing component consumer " + values);
			baseline.requireRestored("ACADEMY_068_NAIA_SELF_DESTRUCT_CLEANUP");
			System.out.println("ACADEMY_068 NAIA_SELF_DESTRUCT size=" + job.recipe().leftClasses().length
				+ " explosions=" + count + " primary=" + metrics.get("nativeNaiaPrimaryDamage")
				+ " linked=" + metrics.getOrDefault("nativeNaiaLinkedDamage", 0d));
		}
	}

	private static void checkSeedConsumables(String export) throws Exception
	{
		final var jobs = export.lines().filter(row -> row.startsWith("SCENE\tSEED_CONSUMABLE_"))
			.map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		require(jobs.size() == 128 && !export.contains("\nGAP\t2623\t") && !export.contains("\nGAP\t2624\t"),
			"all exact Seed of Infinity item and instance pairs");
		final var axes = new java.util.HashSet<String>();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final int template = AcademySeedInfinity068.template(recipe.setup().encounter());
			require(objective.matchesFixture(recipe) && recipe.durationSeconds() == 12
				&& AcademySeedInfinity068.admits(template, objective.itemId(), objective.first(), objective.firstRank())
				&& AcademySeedInfinity068.roster(template, recipe.setup().left(), recipe.setup().npcs()),
				"stock item, fixture identity, exact roster and level restrictions " + job.objectiveId());
			require(axes.add(template + ":" + objective.itemId() + ":" + recipe.leftClasses().length + ":" + recipe.npcCount()),
				"distinct bounded coverage cells");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int template : List.of(119, 121))
		{
			final int item = template == 119 ? 13771 : 13772;
			final var job = jobs.stream().filter(row -> row.recipe().setup().encounter().equals(AcademySeedInfinity068.encounter(template))
				&& row.recipe().leftClasses().length == 3 && row.recipe().npcCount() == 2
				&& AcademyObjectivePlan.decode(row.objectiveId()).itemId() == item).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var ordinary = new AcademyScenarioSpec(recipe.setup().left(), List.of(), recipe.setup().npcs(), "ordinary", List.of());
			final var control = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
				recipe.seed(), recipe.loadout(), recipe.durationSeconds(), false, recipe.fixtureSeed(), ordinary);
			final var refusal = AcademyScenario066.runBootstrapped(control, objective, 0, null, () -> false);
			require(refusal.outcome().equals("UNSUPPORTED_ITEM_SKILL_SOURCE_OR_CONDITION"), "stock use refused outside Seed of Infinity " + item);
			baseline.requireRestored("ACADEMY_068_SEED_CONSUMABLE_OUTSIDE_CLEANUP");

			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_SEED_CONSUMABLE_CLEANUP");
			require(result.outcome().equals("MEASURED") && result.metrics().getOrDefault("nativeSeedInstanceTemplate", 0d) == template
				&& result.atoms().stream().filter(atom -> atom.operation().equals("ITEM_" + item + "_COST"))
					.mapToDouble(atom -> atom.before() - atom.after()).sum() == 1
				&& result.atoms().stream().anyMatch(atom -> atom.operation().equals("DURATION_SECONDS") && atom.after() == 1800),
				"native template, exact item debit and duration " + item + " " + result);
			final int instance = result.metrics().get("primitiveInstanceId").intValue();
			require(org.l2jmobius.gameserver.managers.InstanceManager.getInstance().getWorld(instance) == null,
				"private Seed world released");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			if (item == 13771)
			{
				require(List.of("MAX_HP", "MAX_MP", "POWER_DEFENCE", "ACCURACY_COMBAT", "HEAL_EFFECT", "MANA_CHARGE").stream()
					.allMatch(stat -> hasComponentDelta(values, ":Buff:STAT:" + stat + ":OWNER", true))
					&& List.of("PHYSICAL", "MAGICAL", "DANCE").stream().allMatch(kind -> values.entrySet().stream().anyMatch(entry ->
						entry.getKey().endsWith(":Buff:STAT:" + kind + "_MP_CONSUME_RATE:OWNER") && Math.abs(entry.getValue() + .15) < 1e-8)),
					"stock HP/MP, P.Def, accuracy, recovery and three independent MP rates " + values);
			}
			else
			{
				require(List.of("POISON", "BLEED").stream().allMatch(trait ->
					hasComponentDelta(values, ":DefenceTrait:ATTACH:DEFENCE_TRAIT_" + trait + ":OWNER", true))
					&& values.entrySet().stream().anyMatch(entry ->
						entry.getKey().endsWith(":Buff:STAT:DEBUFF_VULN:OWNER") && entry.getValue() == -30),
					"stock trait and general debuff resistance " + values);
			}
			System.out.println("ACADEMY_068 SEED_CONSUMABLE item=" + item + " template=" + template + " party=3 debit=1 outside=REFUSED");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkInventoryRunes(String export) throws Exception
	{
		final var jobs = java.util.stream.Stream.concat(statusJobs(export, "INVENTORY_COMBAT_RUNE_PVE").stream(),
			statusJobs(export, "INVENTORY_COMBAT_RUNE_PVP").stream()).toList();
		final var rows = export.lines().filter(line -> line.startsWith("INVENTORY_COMBAT_RUNE_SCENE\t"))
			.map(line -> line.split("\t")).toList();
		final var ids = rows.stream().map(row -> row[2]).collect(java.util.stream.Collectors.toSet());
		require(ids.equals(java.util.Set.of("20347", "20348", "20349", "20350", "20351", "20352", "20570", "20571", "22066"))
			&& rows.stream().filter(row -> row[3].equals("22041")).map(row -> row[5])
				.collect(java.util.stream.Collectors.toSet()).equals(java.util.Set.of("D", "C", "B", "A", "S", "S80", "S84")),
			"inventory providers and grade thresholds");
		final var baseline = new AcademyActors.WorldBaseline();
		int observedStrikes = 0;
		for (int item : List.of(20347, 20352, 20570, 22066))
		{
			final var job = jobs.stream().filter(j -> AcademyObjectivePlan.decode(j.objectiveId()).itemId() == item)
				.filter(j -> item != 20352 || j.recipe().rightClasses().length == 1).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.opening() != null, "owned inventory rune result " + item + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(result.opening().relation().endsWith("@ITEM:" + item) && !values.isEmpty(),
				"owned inventory rune observed and projected " + item + " " + result);
			if (objective.first() == 22041)
			{
				for (String pool : List.of("WEAPON_GRADE_PENALTY", "ARMOR_GRADE_PENALTY"))
				{
					require(result.atoms().stream().anyMatch(atom -> atom.operation().equals(pool) && atom.before() == 1 && atom.after() == 0),
						"native equipped grade penalty changes " + pool + " " + result);
				}
				final int expected = objective.firstRank() == 1 ? 3 : 5;
				require(result.atoms().stream().anyMatch(atom -> atom.operation().equals("EXPERTISE_BONUS")
					&& atom.before() == 0 && atom.after() == expected), "exact grade rune rank");
				observedStrikes += result.metrics().getOrDefault("nativeRuneStrikeObserved", 0d).intValue();
			}
			else
			{
				final var operations = result.atoms().stream().map(AcademyEffectTrace.Atom::operation).collect(java.util.stream.Collectors.toSet());
				require(operations.containsAll(item == 20570 ? List.of("MAX_HP", "P_REUSE", "MAGIC_REUSE_RATE", "REFLECT_DAMAGE_PERCENT")
					: List.of("WEIGHT_LIMIT")), "native combat rune properties " + item + " " + operations);
			}
			System.out.println("ACADEMY_068 NATIVE_INVENTORY_RUNE item=" + item + " rank=" + objective.first() + ":" + objective.firstRank()
				+ " stats=" + result.atoms().stream().map(atom -> atom.operation() + "=" + atom.before() + "->" + atom.after()).toList());
			baseline.requireRestored("ACADEMY_068_INVENTORY_RUNE_CLEANUP");
		}
		require(observedStrikes > 0, "native attack with the rune and gear installed");
		System.out.println("ACADEMY_068 INVENTORY_RUNE_PLAN scenes=" + rows.size() + " strikes=" + observedStrikes);
	}

	private static void checkRecoveryCharms(String export) throws Exception
	{
		final var pve = statusJobs(export, "INVENTORY_RECOVERY_CHARM_PVE");
		final var pvp = statusJobs(export, "INVENTORY_RECOVERY_CHARM_PVP");
		final var raid = statusJobs(export, "INVENTORY_RECOVERY_CHARM_RAID");
		require(pve.size() == 18 && pvp.size() == 18 && raid.size() == 8, "recovery charm planning totals");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var charm : InventoryRecoveryCharm.values())
		{
			final int item = charm.itemId();
			for (var jobs : List.of(pve, pvp, raid))
			{
				final var sizes = jobs.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == item)
					.map(job -> job.recipe().leftClasses().length).sorted().toList();
				require(sizes.equals(jobs == raid ? List.of(6, 7, 8, 9) : List.of(1, 2, 3, 4, 5, 6, 7, 8, 9)),
					"recovery charm party sizes " + item + " " + sizes);
			}
			require(raid.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).itemId() == item)
				.map(job -> job.recipe().npcCount() > 1).distinct().count() == 2, "recovery charm guards " + item);
			final boolean life = charm == InventoryRecoveryCharm.LIFE;
			final var job = (life ? pve : pvp).stream().filter(row -> row.recipe().leftClasses().length == 1
				&& AcademyObjectivePlan.decode(row.objectiveId()).itemId() == item).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.opening() != null
				&& result.opening().relation().endsWith("@ITEM:" + item), "native recovery charm " + item + " " + result.outcome());
			final String child = life ? "HP_CHILD_23214_1_" : "MP_CHILD_23215_1_";
			final String debit = "ITEM_" + item + "_COST";
			final var children = result.atoms().stream().filter(atom -> atom.operation().startsWith(child)).toList();
			final var debits = result.atoms().stream().filter(atom -> atom.operation().equals(debit)).toList();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(children.size() == 1 && Math.abs(children.getFirst().after() - children.getFirst().before() - 500) < 1e-9
				&& debits.size() == 1 && debits.getFirst().before() == 1 && debits.getFirst().after() == 0
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().contains(":" + child) && entry.getValue() > 0),
				"native recovery and debit reach the component consumer " + item + " " + result.atoms() + " " + values);
			System.out.println("ACADEMY_068 NATIVE_RECOVERY_CHARM item=" + item + " threshold=" + charm.percent()
				+ " child=" + children.getFirst().operation() + " delta=500 debit=1 exactBoundaryNoDebit=true exhaustedNoRecovery=true");
			baseline.requireRestored("ACADEMY_068_RECOVERY_CHARM_CLEANUP");
		}
		System.out.println("ACADEMY_068 RECOVERY_CHARM_PLAN pve=" + pve.size() + " pvp=" + pvp.size() + " raid=" + raid.size());
	}

	private static void checkPeriodicRaidWave(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRAID_PERIODIC_WAVE"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var jobs = statusJobs(excerpt, "RAID_PERIODIC_WAVE");
		final var alternate = statusJobs(excerpt, "RAID_PERIODIC_WAVE_COMPOSITION");
		require(jobs.size() == 16 && alternate.size() == 8 && EpidosRaidWave.bossIds().length == 4, "bounded periodic raid wave plan");
		require(alternate.stream().map(job -> job.recipe().leftClasses()[0]).distinct().count() == 2
			&& alternate.stream().map(job -> job.recipe().leftClasses()[1]).distinct().count() == 2
			&& alternate.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet()).equals(Set.of(6, 7, 8, 9)),
			"alternate lawful raid roles across party sizes");
		for (int id : EpidosRaidWave.bossIds())
		{
			final var variants = jobs.stream().filter(job -> job.recipe().setup().npcs().getFirst().id() == id).toList();
			require(variants.size() == 4 && variants.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet())
				.equals(Set.of(6, 7, 8, 9)) && variants.stream().map(job -> job.recipe().setup().npcs().getFirst().hpPermille()).distinct().count() == 3,
				"stock raid variants, party sizes and initial HP intervals " + id);
		}
		require(jobs.stream().allMatch(job -> job.recipe().setup().encounter().equals("raid:stock")
			&& job.recipe().setup().npcCast().id() == EpidosRaidWave.bookMarker(job.recipe().setup().npcs().getFirst().id()))
			&& AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(20), Set.of(), java.util.Map.of(), java.util.Map.of()).eligible().size() == 24
			&& jobs.stream().filter(job -> EpidosRaidWave.takesSample(new java.util.SplittableRandom(job.recipe().seed()).nextInt(1000))).count() == 12,
			"period admission and seeded roll outcomes");
		require(EpidosRaidWave.count(100, 100, 100, 0) == 11 && EpidosRaidWave.count(100, 95, 100, 6) == 6
			&& EpidosRaidWave.count(100, 94, 100, 9) == 3 && EpidosRaidWave.count(100, 85, 100, 10) == 0
			&& EpidosRaidWave.count(100, 84, 100, 6) == 6 && EpidosRaidWave.count(100, 70, 100, 7) == 0
			&& !EpidosRaidWave.takesSample(250) && EpidosRaidWave.takesSample(251), "stock health, capacity and random boundaries");
		final int bossObjectId = 9;
		final var threats = PhantomRaidThreatFocus.attackers(List.of(new PhantomRaidThreatFocus.Victim("tank", 42, true, List.of(9, 17)),
			new PhantomRaidThreatFocus.Victim("healer", 42, false, List.of(13, 12, 13)), new PhantomRaidThreatFocus.Victim("mage", 20, false, List.of(21)),
			new PhantomRaidThreatFocus.Victim("archer", 80, false, List.of(19))), bossObjectId, 4);
		require(threats.equals(List.of(21, 12, 13, 17)) && PhantomRaidThreatFocus.focus(17, threats) == 17
			&& PhantomRaidThreatFocus.focus(17, List.of(21, 12, 13)) == 21 && PhantomRaidThreatFocus.focus(17, List.of()) == 0,
			"lowest health, non-collector pressure, stable focus and release");
		final var job = alternate.stream().filter(row -> row.recipe().setup().npcs().getFirst().hpPermille() == 900
			&& EpidosRaidWave.takesSample(new java.util.SplittableRandom(row.recipe().seed()).nextInt(1000))).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_PERIODIC_RAID_WAVE_CLEANUP");
		require(result.outcome().equals("MEASURED") && result.opening() != null, "native periodic raid wave " + result.outcome());
		final var metrics = result.metrics();
		require(metrics.getOrDefault("nativeRaidWaveArrivalMs", 0d) >= EpidosRaidWave.PERIOD_MS
			&& metrics.getOrDefault("nativeRaidWaveTriggerDamage", 0d) > 0
			&& metrics.getOrDefault("nativeRaidWaveMembers", 0d) == 3
			&& metrics.getOrDefault("nativeRaidWaveContacts", 0d) > 0
			&& metrics.getOrDefault("nativeRaidWaveCollectorHits", 0d) > 0
			&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(
				row -> row.getKey().endsWith(":EpidosRaidWave:OBSERVE:ADDS:SOURCE") && row.getValue() == 3),
			"stock-linked spawns and combat response " + metrics);
		System.out.println("ACADEMY_068 NATIVE_PERIODIC_RAID_WAVE party=" + job.recipe().leftClasses().length
			+ " members=" + metrics.get("nativeRaidWaveMembers") + " contacts=" + metrics.get("nativeRaidWaveContacts")
			+ " collectorHits=" + metrics.get("nativeRaidWaveCollectorHits")
			+ " livingBeforeResponse=" + metrics.get("nativeRaidWaveLivingPartyBeforeResponse")
			+ " arrivalMs=" + metrics.get("nativeRaidWaveArrivalMs") + " triggerDamage=" + metrics.get("nativeRaidWaveTriggerDamage"));
	}

	private static void checkSummonOwnerThreat(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tSUMMON_OWNER_THREAT_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var pets = statusJobs(excerpt, "SUMMON_OWNER_THREAT_ORDINARY_PET");
		final var servitors = statusJobs(excerpt, "SUMMON_OWNER_THREAT_ORDINARY_SERVITOR");
		final var control = statusJobs(excerpt, "SUMMON_OWNER_THREAT_CONTROL_PET").getFirst();
		for (var fixtures : List.of(pets, servitors))
		{
			require(fixtures.size() == 9 && fixtures.stream().map(job -> job.recipe().leftClasses().length)
				.collect(java.util.stream.Collectors.toSet()).equals(Set.of(1, 2, 3, 4, 5, 6, 7, 8, 9)),
				"lawful summon threat coverage and party sizes");
		}
		require(export.contains("\nGAP\t6019\t1\t-1\tIntrinsic\tSTOCK_SUMMON_OWNER_THREAT\tAttackableAI/combatTarget\n")
			&& excerpt.contains("SUMMON_OWNER_THREAT_BLUE_PET") && excerpt.contains("SUMMON_OWNER_THREAT_RED_SERVITOR"),
			"confirmed stock AI route and champion axes");
		final var party = pets.stream().filter(job -> job.recipe().leftClasses().length == 3).findFirst().orElseThrow();
		for (var job : List.of(control, party))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var baseline = new AcademyActors.WorldBaseline();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_SUMMON_OWNER_THREAT_CLEANUP");
			final var metrics = result.metrics();
			final double redirected = job == control ? 0d : 1d;
			require(result.outcome().equals("MEASURED") && metrics.getOrDefault("summonThreatCompanionCredit", 0d) > 0
				&& metrics.getOrDefault("summonThreatOwnerTarget", -1d) == redirected
				&& metrics.getOrDefault("summonThreatSupportDanger", -1d) == redirected,
				"native target, companion damage credit and support danger " + result.outcome() + " " + metrics);
			if (redirected == 1d)
			{
				require(AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(
					row -> row.getKey().endsWith(":SearchingMaster:OBSERVE:OWNER_PRESSURE:OWNER") && row.getValue() == 1d),
					"stock owner pressure component");
			}
			else { require(AcademyAdaptivePlanner.componentValues(objective, result).isEmpty(), "control does not publish owner pressure"); }
			System.out.println("ACADEMY_068 SUMMON_OWNER_THREAT npc=" + job.recipe().setup().npcs().getFirst().id()
				+ " party=" + job.recipe().leftClasses().length + " redirect=" + redirected
				+ " petCredit=" + metrics.get("summonThreatCompanionCredit") + " supportDanger=" + metrics.get("summonThreatSupportDanger"));
		}
	}

	private static void checkRestoredNpcStrikes(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRESTORED_NPC_STRIKE_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var profiles = List.of("SINGLE", "PACK", "BLUE", "RED", "RAID_GUARDED", "RAID_UNGUARDED");
		final var jobs = profiles.stream().flatMap(profile -> statusJobs(excerpt, "RESTORED_NPC_STRIKE_" + profile).stream()).toList();
		final var ranks = jobs.stream().map(job -> job.recipe().setup().npcCast())
			.map(cast -> cast.id() + ":" + cast.rank()).collect(java.util.stream.Collectors.toSet());
		require(ranks.containsAll(Set.of("5375:4", "5977:1", "5977:2", "5977:3", "6143:1", "6144:1", "6494:28",
			"6502:17", "6515:20", "6559:16", "6566:17", "6597:9", "6598:9", "6610:9"))
			&& statusJobs(excerpt, "RESTORED_NPC_STRIKE_BLUE").size() > 0 && statusJobs(excerpt, "RESTORED_NPC_STRIKE_RED").size() > 0,
			"restored exact NPC ranks and both champion profiles");
		require(jobs.stream().allMatch(job ->
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var npc = recipe.setup().npcs().get(cast.source());
			final var template = NpcData.getInstance().getTemplate(npc.id());
			final var skill = SkillData.getInstance().getExactSkill(cast.id(), cast.rank());
			return skill != null && template.getSkills().get(cast.id()) == skill && skill.isDamage() && npc.level() == template.getLevel()
				&& !AcademyActors.epicMonsterForm(npc.id())
				&& (!recipe.setup().encounter().equals("raid:stock") || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY);
		}) && export.lines().noneMatch(line -> line.startsWith("NPC_THREAT_ONLY_PLACEHOLDER\t")
			&& ranks.contains(line.split("\t")[1] + ":" + line.split("\t")[2])), "actual stock source and no stale placeholder");
		record Witness(int skill, int rank, int party, int recipients) { }
		for (var test : List.of(new Witness(6502, 17, 3, 2), new Witness(6610, 9, 1, 1), new Witness(6559, 16, 3, 2)))
		{
			final var group = statusJobs(excerpt, "RESTORED_NPC_STRIKE_" + (test.party() == 1 ? "SINGLE" : "PACK"));
			final var job = group.stream().filter(candidate ->
			{
				final var recipe = candidate.recipe();
				final var cast = recipe.setup().npcCast();
				return cast.id() == test.skill() && cast.rank() == test.rank() && recipe.leftClasses().length == test.party();
			}).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var baseline = new AcademyActors.WorldBaseline();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_RESTORED_NPC_STRIKE_CLEANUP");
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeNpcHpDamage", 0d) > 0
				&& metrics.getOrDefault("nativeNpcStrikeRecipients", 0d) >= test.recipients()
				&& metrics.getOrDefault("nativeNpcStrikeElementPower", 0d) == 100d
				&& (objective.distance() == AcademyNpcScenario068.OPENING_DISTANCE
					|| metrics.getOrDefault("nativeNpcStrikeDistance", 0d) >= 200),
				"real ranged, aura and targeted area damage " + test + " " + result.outcome() + " " + metrics);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(values.entrySet().stream().anyMatch(row -> row.getKey().endsWith("!" + AcademyKnowledge.NPC_BURST_FACTOR)
				&& AcademyKnowledge.validNpcBurstFactor(row.getValue())), "native burst calibration reaches the support model");
			System.out.println("ACADEMY_068 RESTORED_NPC_STRIKE skill=" + test.skill() + ":" + test.rank()
				+ " distance=" + metrics.get("nativeNpcStrikeDistance") + " recipients=" + metrics.get("nativeNpcStrikeRecipients")
				+ " hp=" + metrics.get("nativeNpcHpDamage"));
		}
		System.out.println("ACADEMY_068 RESTORED_NPC_STRIKE_PLAN ranks=" + ranks.size() + " scenes=" + jobs.size());
	}

	private static void checkNpcAttackStatus(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tNPC_ATTACK_STATUS_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var singles = statusJobs(excerpt, "NPC_ATTACK_STATUS_SINGLE");
		final var packs = statusJobs(excerpt, "NPC_ATTACK_STATUS_PACK");
		final var blue = statusJobs(excerpt, "NPC_ATTACK_STATUS_BLUE");
		final var red = statusJobs(excerpt, "NPC_ATTACK_STATUS_RED");
		require(singles.size() == 18 && packs.size() == 18 && blue.size() == 2 && red.size() == 2,
			"ordinary solo, party and champion coverage for both NPC attack statuses");
		final var data = SkillData.getInstance();
		final var holy = data.getExactSkill(AcademyNpcScenario068.HOLY_INSPIRATION, 9);
		final var slow = data.getExactSkill(AcademyNpcScenario068.ATTACK_SPEED_SLOW, 9);
		require(!holy.isDebuff() && holy.isHostileStatus() && holy.getAffectRange() == 150 && holy.getMagicLevel() == -1
			&& slow.isDebuff() && slow.getMagicLevel() == 80 && slow.getAbnormalTime() == 5, "exact holy and slow targeting");
		final var scope = org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope.DEBUFF;
		for (var job : java.util.stream.Stream.of(singles, packs, blue, red).flatMap(List::stream).toList())
		{
			final var cast = job.recipe().setup().npcCast();
			final var source = NpcData.getInstance().getTemplate(job.recipe().setup().npcs().get(cast.source()).id());
			final var rank = data.getExactSkill(cast.id(), cast.rank());
			require(cast.rank() == 9 && source.getSkills().get(cast.id()) == rank && source.getAISkills(scope).contains(rank)
				&& !source.getAISkills(org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope.BUFF).contains(rank),
				"exact rank is cast at opponents by native NPC AI");
		}
		for (var rank : List.of(holy, slow))
		{
			final boolean inspiration = rank == holy;
			final String stat = inspiration ? "HOLY_POWER" : "POWER_ATTACK_SPEED";
			final var candidates = (inspiration ? packs : singles).stream().filter(job -> job.recipe().setup().npcCast().id() == rank.getId()
				&& (inspiration ? job.recipe().leftClasses().length >= 6 : true)).limit(3).toList();
			boolean measured = false;
			for (var job : candidates)
			{
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				final var baseline = new AcademyActors.WorldBaseline();
				final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_NPC_ATTACK_STATUS_CLEANUP");
				require(result.outcome().equals("MEASURED"), "NPC attack status settles " + result.outcome() + " " + result.metrics());
				final var statChange = result.atoms().stream().filter(atom -> atom.operation().equals(stat)
					&& (inspiration ? atom.after() - atom.before() == 20 : atom.after() < atom.before())).findFirst().orElse(null);
				if (statChange == null) { continue; }
				require(AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream().anyMatch(key -> key.contains(":STAT:" + stat + ":"))
					&& (inspiration || result.metrics().getOrDefault("nativeNpcAttackSpeedRestored", 0d) == 1),
					"native stat reaches the component reader and attack speed returns after expiry");
				System.out.println("ACADEMY_068 NPC_ATTACK_STATUS skill=" + rank.getId() + ":" + rank.getLevel() + " stat=" + stat
					+ " value=" + statChange.before() + "->" + statChange.after() + " party=" + job.recipe().leftClasses().length);
				measured = true;
				break;
			}
			require(measured, "one native application of attack status " + rank.getId());
		}
	}

	private static void checkNpcAreaChannel(String export) throws Exception
	{
		final var jobs = statusJobs(export, "NPC_AREA_CHANNEL_RAID_UNGUARDED");
		require(jobs.size() == 16, "four elemental channels and party sizes six to nine");
		final var skills = SkillData.getInstance();
		for (int id : AcademyNpcScenario068.AREA_CHANNEL_RANKS)
		{
			final var skill = skills.getExactSkill(id, 1);
			final var sizes = jobs.stream().filter(job -> job.recipe().setup().npcCast().id() == id)
				.map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet());
			require(skill != null && skill.isDamage() && skill.getAffectRange() == 250 && skill.getChannelingTickInterval() == 2000
				&& skill.getHitTime() == 15000 && skill.getElement() == id - 5513 && skill.getElementPower() == 180
				&& skill.channelingEffectsOnlyOnTick() && sizes.equals(Set.of(6, 7, 8, 9)), "actual channel parameters " + id);
		}
		require(jobs.stream().allMatch(job ->
		{
			final var cast = job.recipe().setup().npcCast();
			final var npc = NpcData.getInstance().getTemplate(job.recipe().setup().npcs().get(cast.source()).id());
			return npc.isType("RaidBoss") && npc.getSkills().get(cast.id()) == skills.getExactSkill(cast.id(), cast.rank())
				&& job.recipe().durationSeconds() == 20;
		}), "channel provider in the ordinary raid book");
		final var witness = jobs.getFirst();
		final var recipe = witness.recipe();
		final var objective = AcademyObjectivePlan.decode(witness.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_RAID_CHANNEL_CLEANUP");
		final var metrics = result.metrics();
		require(result.outcome().equals("MEASURED")
			&& metrics.getOrDefault("nativeNpcChannelHitsAfterRetreat", -1d) == 0
			&& metrics.getOrDefault("nativeNpcChannelObserverHitsAfterRetreat", 0d) >= 1
			&& metrics.getOrDefault("nativeNpcChannelUntimedHits", -1d) == 0
			&& metrics.getOrDefault("nativeNpcChannelRegisteredAfter", -1d) == 0, "real move out of the damaging channel " + metrics);
		require(AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream()
			.anyMatch(key -> key.contains(":CHANNELING:MagicalDamage:INSTANT:HP:")), "native tick feeds the component reader");

		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), null, recipe.setup().encounter()))
		{
			AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
			final var source = scene.monsters().getFirst();
			final var target = scene.left().getFirst();
			final var rank = skills.getExactSkill(recipe.setup().npcCast().id(), 1);
			source.disableCoreAI(true);
			source.setTarget(target);
			final double starting = target.getCurrentHp();
			PlayerNativeWork.run(source, scene.left(), "ACADEMY_TEST_RAID_CHANNEL", () -> source.doCast(rank));
			final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
			while (target.getCurrentHp() >= starting && System.nanoTime() < deadline) { Thread.sleep(25); }
			require(source.isChanneling() && target.getCurrentHp() < starting, "native tick before abort");
			source.abortCast();
			final double stopped = target.getCurrentHp();
			Thread.sleep(rank.getChannelingTickInterval() + 150);
			require(!source.isChanneling() && target.getCurrentHp() >= stopped
				&& scene.left().stream().noneMatch(player -> player.getSkillChannelized().isChannelized()), "abort retires all live target registrations");
		}
		baseline.requireRestored("ACADEMY_068_RAID_CHANNEL_ABORT_CLEANUP");
		System.out.println("ACADEMY_068 NPC_RAID_AREA_CHANNEL scenes=" + jobs.size() + " observerHits=" + metrics.get("nativeNpcChannelObserverHits")
			+ " observerHitsAfterRetreat=" + metrics.get("nativeNpcChannelObserverHitsAfterRetreat")
			+ " retreatHits=" + metrics.get("nativeNpcChannelRetreatHits") + " afterExit=" + metrics.get("nativeNpcChannelHitsAfterRetreat")
			+ " abort=OK");
	}

	private static void checkNpcArmorPiercing(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tNPC_ARMOR_PIERCING_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var solo = statusJobs(excerpt, "NPC_ARMOR_PIERCING_SINGLE");
		final var pack = statusJobs(excerpt, "NPC_ARMOR_PIERCING_PACK");
		final var blue = statusJobs(excerpt, "NPC_ARMOR_PIERCING_BLUE");
		final var red = statusJobs(excerpt, "NPC_ARMOR_PIERCING_RED");
		final var raids = statusJobs(excerpt, "NPC_ARMOR_PIERCING_RAID_UNGUARDED");
		require(solo.size() == 9 && pack.size() == 9 && blue.size() == 1 && red.size() == 1 && raids.size() == 8,
			"armor piercing across solo, packs, champions and ordinary raid party sizes");
		final var all = java.util.stream.Stream.of(solo, pack, blue, red, raids).flatMap(List::stream).toList();
		final String durationProbe = export.lines().filter(line -> line.startsWith("SCENE\tPROFESSION_LEVEL\t")).findFirst().orElseThrow()
			+ "\n" + excerpt;
		require(AcademyCoverage068.adaptivePlan(durationProbe, coverageLimits(), Set.of(), java.util.Map.of(), java.util.Map.of()).eligible().size() == 1
			&& AcademyCoverage068.adaptivePlan(durationProbe, coverageLimits(18), Set.of(), java.util.Map.of(), java.util.Map.of()).eligible().size() == all.size() + 1,
			"armor piercing scenes are admitted only with the full budget");
		final var skills = SkillData.getInstance();
		for (int id : AcademyNpcScenario068.ARMOR_PIERCING_STRIKES)
		{
			for (int level = 1; level <= 12; level++)
			{
				final var skill = skills.getExactSkill(id, level);
				require(skill != null && skill.isDamage() && skill.ignoreShield() && skill.getIgnorePhysicalDefencePercent() == 50
					&& skill.getPower() > 0 && AcademyNpcScenario068.supported(skill), "native armor piercing definition " + id + ":" + level);
			}
		}
		for (var job : all)
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var npc = recipe.setup().npcs().get(cast.source());
			final var source = NpcData.getInstance().getTemplate(npc.id());
			require(source.getSkills().get(cast.id()) == skills.getExactSkill(cast.id(), cast.rank())
				&& npc.level() == source.getLevel() && !AcademyActors.epicMonsterForm(npc.id())
				&& (!source.isType("RaidBoss") || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY),
				"native rank from an admissible opponent");
		}
		final var bossAura = raids.stream().filter(job -> job.recipe().setup().npcCast().id() == 6695
			&& job.recipe().leftClasses().length == AcademyScenarioSpec.MIN_RAID_PARTY).findFirst().orElseThrow();
		for (var job : List.of(solo.getFirst(), bossAura))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var baseline = new AcademyActors.WorldBaseline();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_NPC_ARMOR_PIERCING_CLEANUP");
			final var mitigation = result.atoms().stream().filter(atom -> atom.handler().equals("PhysicalDamage")
				&& atom.operation().equals("PDEF_USED")).toList();
			final int targets = job == bossAura ? 2 : 1;
			require(result.outcome().equals("MEASURED") && mitigation.stream().map(AcademyEffectTrace.Atom::targetId).distinct().count() >= targets
				&& mitigation.stream().allMatch(atom -> atom.before() > 2 && Math.abs(atom.after() / atom.before() - .5) < 1e-9)
				&& result.metrics().getOrDefault("nativeNpcHpDamage", 0d) > 0, "native mitigation and HP settlement for " + objective.first());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(values.keySet().stream().anyMatch(key -> key.contains(":PhysicalDamage:INSTANT:HP:"))
				&& (job == bossAura || result.metrics().keySet().stream().anyMatch(key -> key.startsWith(AcademyTactics.NPC_BURST_STOCK))),
				"native damage and stock baseline reach their consumers");
			System.out.println("ACADEMY_068 NPC_ARMOR_PIERCING skill=" + objective.first() + " party=" + job.recipe().leftClasses().length
				+ " targets=" + mitigation.size() + " pdef=" + mitigation.getFirst().before() + "->" + mitigation.getFirst().after());
		}
		System.out.println("ACADEMY_068 NPC_ARMOR_PIERCING_PLAN scenes=" + all.size());
	}

	private static void checkRestoredAgathionTaunt(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRESTORED_AGATHION_TAUNT_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var pve = statusJobs(excerpt, "RESTORED_AGATHION_TAUNT_PVE");
		final var pvp = statusJobs(excerpt, "RESTORED_AGATHION_TAUNT_PVP");
		final var guarded = statusJobs(excerpt, "RESTORED_AGATHION_TAUNT_RAID_GUARDED");
		final var unguarded = statusJobs(excerpt, "RESTORED_AGATHION_TAUNT_RAID_UNGUARDED");
		require(pve.size() == 9 && pvp.size() == 9 && guarded.size() == 4 && unguarded.size() == 4,
			"taunt in solo and parties, with ordinary guarded and unguarded raid parties of 6–9");
		require(java.util.stream.Stream.concat(guarded.stream(), unguarded.stream()).allMatch(job ->
			job.recipe().setup().encounter().equals("raid:stock") && job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
				&& job.recipe().setup().npcs().stream().noneMatch(npc -> AcademyActors.epicMonsterForm(npc.id()))),
			"ordinary raid mechanics and minimum party bounds");

		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(pve.get(1), pvp.get(1), guarded.getFirst()))
		{
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter()))
			{
				final var actor = scene.left().getFirst();
				final var other = scene.left().get(1);
				final var rank = actor.getKnownSkill(AcademyCoverage068.AGATHION_TAUNT);
				final boolean duel = !scene.right().isEmpty();
				final org.l2jmobius.gameserver.model.actor.Creature enemy = duel ? scene.right().getFirst() : scene.monsters().getFirst();
				require(rank != null && rank.getLevel() == 1 && !rank.checkCondition(actor, enemy, false, false),
					"the equipped rank is gated by its matching native summon");
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				require(actor.getAgathionId() == 1551 && rank.checkCondition(actor, enemy, false, false)
					&& rank.getTargetList(actor, false, enemy).equals(List.of(enemy)), "Gwangong enables the exact hostile single-target action");
				org.l2jmobius.gameserver.model.actor.PlayerNativeWork.run(enemy, List.of(other), "ACADEMY_TAUNT_PRIOR_TARGET", () ->
				{
					if (duel) { enemy.setTarget(other); }
					else
					{
						enemy.asAttackable().addDamageHate(other, 0, 10);
						enemy.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.ATTACK, other);
					}
				});
				require((duel ? enemy.getTarget() : enemy.getAI().getAttackTarget()) == other, "prior live target " + recipe.setup().encounter());
				final var result = AcademyScenario066.measure(scene, recipe, rank, AcademyScenario066.Target.ENEMY, null, () -> false);
				final var effects = AcademyAdaptivePlanner.componentValues(objective, result);
				final String effect = duel ? ":TargetMe:ATTACH:FORCED_TARGET:TARGET" : ":GetAgro:INSTANT:NPC_ATTACK_TARGET:TARGET";
				require(result.outcome().equals("MEASURED") && result.opening().relation().contains(":AGATHION:1551")
					&& effects.entrySet().stream().anyMatch(row -> row.getKey().endsWith(effect) && row.getValue() == 1d),
					"native target switch reaches the component reader " + result.outcome() + " " + effects);
				if (duel)
				{
					require(enemy.asPlayable().getLockedTarget() == actor && enemy.getTarget() == actor, "native forced target");
					enemy.setTarget(other);
					require(enemy.getTarget() == actor, "native lock refuses retargeting to the prior opponent");
				}
				System.out.println("ACADEMY_068 RESTORED_AGATHION_TAUNT domain=" + (duel ? "PVP" : recipe.setup().encounter())
					+ " receivers=" + recipe.npcCount() + " observed=" + effect);
			}
			baseline.requireRestored("ACADEMY_068_RESTORED_AGATHION_TAUNT_CLEANUP");
		}
	}

	private static void checkNpcAllyHeal(String export) throws Exception
	{
		final var representative = statusJobs(export, "NPC_ALLY_HEAL_PACK").stream()
			.filter(job -> job.recipe().setup().npcCast().id() == 6648).toList();
		require(representative.size() == 9 && representative.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 9
			&& representative.stream().allMatch(job -> job.recipe().setup().npcCast().allyRecipient() == 1
				&& job.recipe().setup().npcs().getFirst().id() == 18867
				&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& !export.contains("\nGAP\t6648\t"), "exact ordinary pack healer admitted for solo and parties 2–9");
		require(statusJobs(export, "NPC_ALLY_HEAL_RAID").stream().allMatch(job ->
			job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
				&& job.recipe().setup().npcs().size() > 1 && AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"native ally healing only in lawful ordinary raid rosters");
		final var job = representative.stream().filter(row -> row.recipe().leftClasses().length == 3).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_NPC_ALLY_HEAL_CLEANUP");
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		final double maximum = result.metrics().getOrDefault("nativeNpcHealTargetMaxHp", 0d);
		require(result.outcome().equals("MEASURED") && result.metrics().getOrDefault("nativeNpcHealFullHpRejected", 0d) == 1
			&& maximum > 0 && values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":HealPercent:INSTANT:HP:TARGET")
				&& Math.abs(entry.getValue() - maximum * .3) < 1e-6),
			"native living allied target receives exact healing " + result.outcome() + " " + result.metrics() + " " + values);
		System.out.println("ACADEMY_068 NATIVE_NPC_ALLY_HEAL source=18867 target=" + job.recipe().setup().npcs().get(1).id()
			+ " fullHpRejected=true heal=" + maximum * .3);
	}

	private static void checkNpcReceivedCounter(String export) throws Exception
	{
		final var singles = statusJobs(export, "NPC_RECEIVED_COUNTER_SINGLE");
		final var packs = statusJobs(export, "NPC_RECEIVED_COUNTER_PACK");
		final var raids = java.util.stream.Stream.concat(statusJobs(export, "NPC_RECEIVED_COUNTER_RAID_GUARDED").stream(),
			statusJobs(export, "NPC_RECEIVED_COUNTER_RAID_UNGUARDED").stream()).toList();
		final int id = AcademyNpcScenario068.PESTILENCE_PASSIVE;
		final var root = SkillData.getInstance().getExactSkill(id, 1);
		require(AcademyNpcScenario068.supportsReceivedCounter(root) && root.getEffects(org.l2jmobius.gameserver.model.skill.EffectScope.PASSIVE)
			.getFirst().getReferencedSkills().getFirst().getSkillId() == 5912, "exact lawful passive and linked counter rank");
		require(singles.size() == 9 && packs.size() == 9
			&& statusJobs(export, "NPC_RECEIVED_COUNTER_BLUE").size() == 1
			&& statusJobs(export, "NPC_RECEIVED_COUNTER_RED").size() == 1
			&& raids.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet()).equals(Set.of(6, 7, 8, 9))
			&& !export.contains("\nGAP\t5911\t") && !export.contains("\nGAP\t5912\t"),
			"counter rank across solo, packs, champions and ordinary raids");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(packs.stream().filter(row -> row.recipe().leftClasses().length == 3).findFirst().orElseThrow(),
			raids.stream().filter(row -> row.recipe().leftClasses().length == 7).findFirst().orElseThrow()))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()), "counter fixture round trip");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_NPC_RECEIVED_COUNTER_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var roll = values.entrySet().stream().filter(entry -> entry.getKey().endsWith(":PROC_ROLL:SOURCE"))
				.map(entry -> entry.getValue()).findFirst().orElse(-1d);
			final boolean installed = values.keySet().stream().anyMatch(key -> key.contains(":STATUS_CHILD_5912_1_0:OWNER"));
			final boolean resisted = values.keySet().stream().anyMatch(key -> key.contains(":CONTINUOUS_RESIST_CHILD_5912_1_0:OWNER"));
			require(result.outcome().equals("MEASURED") && (roll == 0 && !installed && !resisted || roll == 1 && (installed || resisted)),
				"defender roll and linked debuff result " + result.outcome() + " " + values + " atoms=" + result.atoms());
			if (installed)
			{
				require(List.of("P_REUSE", "MAGIC_REUSE_RATE").stream().allMatch(stat -> values.entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":" + stat + "_CHILD_5912_1_0:OWNER") && Math.abs(entry.getValue() - .30) < 1e-6)),
					"both reuse modifiers from exact counter reach consumer " + values);
			}
			System.out.println("ACADEMY_068 NATIVE_NPC_RECEIVED_COUNTER party=" + job.recipe().leftClasses().length
				+ " roll=" + roll + " installed=" + installed + " resisted=" + resisted + " components=" + values.size());
		}
	}

	private static void checkNpcPutrefaction(String export) throws Exception
	{
		final var packs = statusJobs(export, "NPC_PUTREFACTION_PACK");
		final var raids = java.util.stream.Stream.concat(statusJobs(export, "NPC_PUTREFACTION_RAID_GUARDED").stream(),
			statusJobs(export, "NPC_PUTREFACTION_RAID_UNGUARDED").stream()).toList();
		require(statusJobs(export, "NPC_PUTREFACTION_SINGLE").size() == 9 && packs.size() == 9
			&& statusJobs(export, "NPC_PUTREFACTION_BLUE").size() == 1 && statusJobs(export, "NPC_PUTREFACTION_RED").size() == 1
			&& raids.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet()).equals(Set.of(6, 7, 8, 9))
			&& !export.contains("\nGAP\t5914\t") && !export.contains("\nBLOCKED_PROC_TARGET\t5913\t"), "restored native proc coverage");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(packs.stream().filter(row -> row.recipe().leftClasses().length == 3).findFirst().orElseThrow(),
			raids.stream().filter(row -> row.recipe().leftClasses().length == 7).findFirst().orElseThrow()))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()), "Putrefaction stock fixture");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_PUTREFACTION_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean rolled = values.entrySet().stream().anyMatch(entry ->
				entry.getKey().endsWith(":TriggerSkillByDamageDealt:TRIAL:PROC_ROLL:OWNER") && entry.getValue() == 1d);
			final boolean installed = values.keySet().stream().anyMatch(key -> key.endsWith(":STATUS_CHILD_5914_1_0:OWNER"));
			final boolean resisted = values.keySet().stream().anyMatch(key -> key.endsWith(":CONTINUOUS_RESIST_CHILD_5914_1_0:OWNER"));
			require(result.outcome().equals("MEASURED") && rolled && (installed || resisted), "stock hit and resolved linked debuff " + values);
			if (installed)
			{
				require(List.of("POWER_DEFENCE", "MAGIC_DEFENCE", "MOVE_SPEED", "EVASION_RATE").stream().allMatch(stat ->
					values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":" + stat + "_CHILD_5914_1_0:OWNER")
						&& entry.getValue() < 0d)), "defence, movement and evasion reductions delivered to consumer " + values);
			}
			System.out.println("ACADEMY_068 NATIVE_PUTREFACTION party=" + job.recipe().leftClasses().length
				+ " modifiersInstalled=" + installed + " resisted=" + resisted + " components=" + values.size());
		}
	}

	private static void checkBeastTraining(String export) throws Exception
	{
		final var commands = statusJobs(export, "BEAST_TRAINING_COMMAND");
		final var abilities = statusJobs(export, "BEAST_TRAINING_ABILITY");
		require(commands.size() == 36 && abilities.size() == 22
			&& commands.stream().map(job -> job.recipe().setup().npcs().getFirst().id()).collect(java.util.stream.Collectors.toSet())
				.equals(Set.of(18873, 18880, 18887, 18894))
			&& java.util.stream.Stream.concat(commands.stream(), abilities.stream()).allMatch(job ->
				AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())), "exact Beast Farm template, command, actor and profile fixtures");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int command : List.of(AcademyTamedBeasts068.ACCOMPANY, AcademyTamedBeasts068.RELEASE, AcademyTamedBeasts068.RELEASE_NEARBY))
		{
			final var job = commands.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == command
				&& row.recipe().leftClasses().length == 3).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_BEAST_COMMAND_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final String effect = switch (command)
			{
				case AcademyTamedBeasts068.ACCOMPANY -> "ACCOMPANY";
				case AcademyTamedBeasts068.RELEASE -> "RELEASE";
				default -> "RELEASE_NEARBY";
			};
			require(result.outcome().equals("MEASURED") && values.entrySet().stream().anyMatch(entry ->
				entry.getKey().endsWith(":TrainBeast:INSTANT:BEAST_" + effect + ":OWNER")
					&& entry.getValue() == (command == AcademyTamedBeasts068.RELEASE_NEARBY ? 2 : 1)),
				"real follow and release operations " + effect + " " + result.outcome() + " " + values);
		}
		final var job = abilities.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == 6431
			&& row.recipe().leftClasses().length > 1).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_BEAST_ABILITY_CLEANUP");
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		require(result.outcome().equals("MEASURED") && result.metrics().get("nativeTrainedTemplate") == 18872
			&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":POWER_ATTACK:OWNER") && entry.getValue() > 0),
			"native Feral Might from the commanded stock profile " + result.outcome() + " " + values);
		System.out.println("ACADEMY_068 NATIVE_BEAST_TRAINING commands=3 cast=6431:1 source=18872 components=" + values.size());
	}

	private static void checkLegendOrcFocus(String export) throws Exception
	{
		final var sword = statusJobs(export, "LEGEND_ORC_FOCUS_SINGLE_SWORD");
		final var bow = statusJobs(export, "LEGEND_ORC_FOCUS_PACK_BOW");
		require(sword.size() == 9 && bow.size() == 9 && statusJobs(export, "LEGEND_ORC_FOCUS_SINGLE_BOW").size() == 9
			&& statusJobs(export, "LEGEND_ORC_FOCUS_PACK_SWORD").size() == 9
			&& !export.contains("\nGAP\t6235\t"), "all exact field support party sizes with both weapons and enemy formations");
		final var sounds = export.lines().filter(line -> line.startsWith("ITEM_AUDIT_SOURCE\tSOUND_CRYSTAL\t")).toList();
		require(sounds.size() == 32 && sounds.contains("ITEM_AUDIT_SOURCE\tSOUND_CRYSTAL\t4411\t2069\t1")
			&& sounds.contains("ITEM_AUDIT_SOURCE\tSOUND_CRYSTAL\t13267\t2603\t1")
			&& export.lines().filter(line -> line.startsWith("GAP\t") && line.contains("\tSTOCK_SOUND_CRYSTAL_PRESENTATION\t")).count() == 31,
			"exact sound crystal sources have a presentation-only disposition");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(sword.getFirst(), bow.stream().filter(row -> row.recipe().leftClasses().length == 3).findFirst().orElseThrow()))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()), "sight support exact fixture");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_LEGEND_ORC_CLEANUP");
			final int party = job.recipe().leftClasses().length;
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(result.outcome().equals("MEASURED") && result.metrics().get("nativeLegendOrcRecipients") == (party == 1 ? 1d : 2d)
				&& result.metrics().get("nativeLegendOrcOutside") == (party == 1 ? 0d : 1d)
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":CRITICAL_RATE:OWNER") && entry.getValue() > 0)
				&& (party == 1 || values.entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":CRITICAL_RATE:SECONDARY_ALLY") && entry.getValue() > 0)),
				"native focus split between the sight trigger and secondary area recipient " + result.outcome() + " " + values);
			System.out.println("ACADEMY_068 NATIVE_LEGEND_ORC party=" + party + " recipients="
				+ result.metrics().get("nativeLegendOrcRecipients") + " components=" + values.size());
		}
	}

	private static void checkPailakaCastleSupport(String export) throws Exception
	{
		final var single = statusJobs(export, "PAILAKA_CASTLE_SINGLE");
		final var pack = statusJobs(export, "PAILAKA_CASTLE_PACK");
		require(single.size() == 40 && pack.size() == 40 && java.util.stream.Stream.concat(single.stream(), pack.stream())
			.map(job -> AcademyObjectivePlan.decode(job.objectiveId())).noneMatch(goal -> goal.first() == 5968 && goal.firstRank() == 1),
			"only the five supplied Castle support ranks with party sizes 2 through 9");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5968, 5970, 5972))
		{
			final var job = (id == 5970 ? single : pack).stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == id
				&& row.recipe().leftClasses().length == (id == 5970 ? 2 : 3)).findFirst().orElseThrow();
			final var goal = AcademyObjectivePlan.decode(job.objectiveId());
			require(goal.matchesFixture(job.recipe()), "exact castle guard fixture");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), goal, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_PAILAKA_CASTLE_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(goal, result);
			final String stat = id == 5968 ? "POWER_ATTACK_SPEED:SOURCE" : id == 5970 ? "MAX_HP:OWNER" : "MAX_MP:OWNER";
			require(result.outcome().equals("MEASURED") && result.metrics().get("nativePailakaTemplate") == 84d
				&& result.metrics().get("nativePailakaGuard") == (double) AcademyPailakaSupport068.source(id)
				&& hasComponentDelta(values, ":STAT:" + stat, true)
				&& (id != 5968 || result.atoms().stream().anyMatch(atom -> atom.operation().equals("MP_COST") && atom.before() > atom.after())),
				"native Castle guard support " + id + " " + result.outcome() + " " + values + " " + result.atoms());
			System.out.println("ACADEMY_068 NATIVE_PAILAKA_CASTLE id=" + id + " party=" + job.recipe().leftClasses().length + " components=" + values.size());
		}
	}

	private static void checkBeastFeeding(String export) throws Exception
	{
		final var single = statusJobs(export, "BEAST_SPICE_SINGLE");
		final var pack = statusJobs(export, "BEAST_SPICE_PACK");
		require(single.size() == 54 && pack.size() == 54, "six exact spices across solo and lawful party sizes");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int item = 15474; item <= 15479; item++)
		{
			final int exactItem = item;
			final int party = item % 2 == 0 ? 1 : 3;
			final var job = (party == 1 ? single : pack).stream()
				.filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).itemId() == exactItem && row.recipe().leftClasses().length == party)
				.findFirst().orElseThrow();
			final var goal = AcademyObjectivePlan.decode(job.objectiveId());
			require(goal.matchesFixture(job.recipe()), "exact native spice item and wild target fixture");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), goal, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_BEAST_FEED_CLEANUP");
			require(result.outcome().equals("MEASURED"), "native spice route " + exactItem + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(goal, result);
			final double replacement = result.metrics().getOrDefault("nativeBeastReplacement", -1d);
			final int wild = job.recipe().setup().npcs().getFirst().id();
			require(result.metrics().get("nativeBeastSpiceSpent") == 1d
				&& hasComponentDelta(values, ":ITEM_COST_" + item + ":OWNER", false)
				&& values.keySet().stream().anyMatch(key -> key.endsWith(":BeastFarm:TRIAL:BEAST_GROWTH:TARGET"))
				&& values.keySet().stream().anyMatch(key -> key.endsWith(":BeastFarm:TRIAL:BEAST_TAMED:TARGET"))
				&& (item > 15475 || replacement == wild + item - 15473), "native debit and resolved growth opportunity " + goal.id()
					+ " " + result.outcome() + " " + replacement + " " + values);
			System.out.println("ACADEMY_068 NATIVE_BEAST_SPICE item=" + item + " party=" + party + " replacement=" + (int) replacement
				+ " components=" + values.size());
		}
	}

	private static void checkZoneEfficacy(String export) throws Exception
	{
		final var full = statusJobs(export, "ZONE_EFFICACY_FULL");
		final var partial = statusJobs(export, "ZONE_EFFICACY_PARTIAL");
		require(full.size() == 90 && partial.size() == 72, "three actual rotating buffs in all private region party shapes");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(6442, 6443, 6444))
		{
			final int zone = 60006 + id - 6442;
			final var job = (id == 6443 ? partial : full).stream().filter(row -> row.recipe().leftClasses().length == 3
				&& AcademyZoneEfficacy068.zone(row.recipe().setup().encounter()) == zone
				&& AcademyObjectivePlan.decode(row.objectiveId()).first() == id).findFirst().orElseThrow();
			final var goal = AcademyObjectivePlan.decode(job.objectiveId());
			require(goal.matchesFixture(job.recipe()), "exact native rotating effect-zone fixture");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), goal, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_EFFICACY_ZONE_CLEANUP");
			require(result.outcome().equals("MEASURED"), "native efficacy " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(goal, result);
			final var expected = switch (id)
			{
				case 6442 -> List.of("PVE_MAGICAL_DMG");
				case 6443 -> List.of("PVE_PHYSICAL_DMG", "PVE_PHYS_SKILL_DMG");
				default -> List.of("PVE_BOW_DMG", "PVE_BOW_SKILL_DMG");
			};
			require(result.metrics().get("nativeEfficacyZone") == (double) zone && result.metrics().get("nativeEfficacyRecipients") == (id == 6443 ? 1d : 3d)
				&& result.metrics().get("nativeEfficacyOutside") == (id == 6443 ? 2d : 0d)
				&& expected.stream().allMatch(stat -> hasComponentDelta(values, ":Buff:STAT:" + stat + ":OWNER", true))
				&& result.metrics().get("nativeEfficacyOpeningDamage") + result.metrics().get("nativeEfficacyFollowupDamage") > 0,
				"native zone boundaries, applicable PvE factors and damage " + values + " " + result.metrics());
			System.out.println("ACADEMY_068 NATIVE_ZONE_EFFICACY id=" + id + " zone=" + zone + " recipients="
				+ result.metrics().get("nativeEfficacyRecipients") + " components=" + values.size() + " actions=" + result.actions().size());
		}
	}

	private static void checkBeastGrowthStages(String export) throws Exception
	{
		final var grown = statusJobs(export, "BEAST_SPICE_GROWN");
		final var refused = statusJobs(export, "BEAST_SPICE_OTHER_FEEDER");
		require(grown.size() == 36 && refused.size() == 16 && java.util.stream.Stream.concat(grown.stream(), refused.stream()).allMatch(job ->
			AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())), "native later Beast Farm stages and party ownership boundary");
		for (int stage : List.of(1, 2))
		{
			require(grown.stream().filter(job -> BeastFarmSpice.stage(job.recipe().setup().npcs().getFirst().id()) == stage)
				.map(job -> job.recipe().leftClasses().length).distinct().sorted().toList().equals(java.util.stream.IntStream.rangeClosed(1, 9).boxed().toList())
				&& refused.stream().filter(job -> BeastFarmSpice.stage(job.recipe().setup().npcs().getFirst().id()) == stage)
					.map(job -> job.recipe().leftClasses().length).distinct().sorted().toList().equals(java.util.stream.IntStream.rangeClosed(2, 9).boxed().toList()),
				"both spices and lawful role sizes at reached stage " + stage);
		}
		final var other = refused.stream().filter(job -> job.recipe().leftClasses().length == 2
			&& BeastFarmSpice.stage(job.recipe().setup().npcs().getFirst().id()) == 2).findFirst().orElseThrow();
		final var owner = grown.stream().filter(job -> job.recipe().setup().npcs().equals(other.recipe().setup().npcs())
			&& job.objectiveId().equals(other.objectiveId())).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(owner, other))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_BEAST_GROWTH_STAGE_CLEANUP");
			require(result.outcome().equals("MEASURED"), "exact paid late feeding " + result.outcome());
			final var data = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean outsider = job == other;
			require(data.get("nativeBeastGrowthStage") == 2d && data.get("nativeBeastSpiceSpent") == 1d
				&& data.get("nativeBeastOtherFeeder") == (outsider ? 1d : 0d)
				&& (outsider ? data.get("nativeBeastReplacement") == 0d && hasComponentDelta(values, ":ADMISSION:BEAST_OWNER_REFUSAL:TARGET", true)
					&& values.keySet().stream().noneMatch(key -> key.contains(":TRIAL:BEAST_"))
					: values.keySet().stream().anyMatch(key -> key.endsWith(":TRIAL:BEAST_TAMED:TARGET"))),
				"real ownership refusal is separate from the owner's native trial " + data + " " + values);
			System.out.println("ACADEMY_068 BEAST_GROWTH_STAGE party=" + job.recipe().leftClasses().length + " npc="
				+ job.recipe().setup().npcs().getFirst().id() + " outsider=" + outsider + " replacement=" + data.get("nativeBeastReplacement")
				+ " components=" + values.size());
		}
	}

	private static void checkBeastSpiceReturn(String export) throws Exception
	{
		final var jobs = statusJobs(export, "BEAST_SPICE_TERMINAL");
		require(jobs.size() == 18 && jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())
			&& BeastFarmSpice.stage(job.recipe().setup().npcs().getFirst().id()) == 3)
			&& jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().sorted().toList()
				.equals(java.util.stream.IntStream.rangeClosed(1, 9).boxed().toList()),
			"terminal stage is reachable by both spices in solo and parties");
		final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 2 && row.recipe().npcCount() == 1)
			.findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_BEAST_SPICE_RETURN_CLEANUP");
		require(result.outcome().equals("MEASURED"), "native spice returned to the party " + result.outcome());
		final var data = result.metrics();
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		require(data.get("nativeBeastGrowthStage") == 3d && data.get("nativeBeastSpiceSpent") == 1d
			&& data.get("nativeBeastReturnedSpice") == 1d && data.get("nativeBeastReplacement") == 0d
			&& data.get("nativeBeastTerminalCombat") > 0 && hasComponentDelta(values, ":GROUND:BEAST_SPICE_RETURN:TARGET", true)
			&& values.keySet().stream().noneMatch(key -> key.contains(":TRIAL:BEAST_")),
			"paid terminal cast, exact native drop, party pickup and follow-up combat " + data + " " + values);
		System.out.println("ACADEMY_068 BEAST_SPICE_RETURN npc=" + job.recipe().setup().npcs().getFirst().id()
			+ " spent=" + data.get("nativeBeastSpiceSpent") + " returned=" + data.get("nativeBeastReturnedSpice")
			+ " pickerCredit=" + data.get("nativeBeastSpiceToPicker") + " combat=" + data.get("nativeBeastTerminalCombat")
			+ " components=" + values.size());
	}

	private static void checkDeferredImperialTomb(String export) throws Exception
	{
		final var deferred = java.util.stream.IntStream.rangeClosed(18328, 18339).boxed().toList();
		final var scenery = java.util.regex.Pattern.compile("[;,]183(?:2[89]|3[0-9]):83(?:[;,:]|$)");
		require(deferred.stream().allMatch(id -> AcademyActors.deferredEpicNpc(id)
			&& export.contains("NPC_OUT_OF_SCOPE\t" + id + "\tLAST_IMPERIAL_TOMB\n"))
			&& export.lines().noneMatch(row -> row.startsWith("SCENE\t") && scenery.matcher(row).find()),
			"all twelve epic encounter actors are excluded from selectable scenes");
		final long reserved = export.lines().filter(row -> row.startsWith("RETIRED_LAST_IMPERIAL_TOMB_SLOT\t")).count();
		require(reserved > 0, "specialized deferred fixtures retain their slots");
		final String farmRoles = "SCENE\tFARM_ROLE_";
		final var partyPacks = statusJobs(export, "FARM_ROLE_PARTY_PACK");
		require(export.lines().filter(row -> row.startsWith(farmRoles + "SOLO_")).count() == 4271
			&& export.lines().filter(row -> row.startsWith(farmRoles + "PARTY_")).count() == 4271
			&& !partyPacks.isEmpty() && partyPacks.stream().allMatch(row ->
			{
				final var roster = row.recipe().setup().npcs();
				final var leader = NpcData.getInstance().getTemplate(roster.getFirst().id());
				return roster.size() >= 2 && AcademyEncounterProfiles068.social(leader)
					&& roster.stream().allMatch(member -> NpcData.getInstance().getTemplate(member.id()).isClan(leader.getClans()));
			}), "preserved solo and party professions with lawful social stock packs");
		require(statusJobs(export, "EQUIPPED_ESCAPE").stream().anyMatch(row -> row.index() == 329424 && row.recipe().fixtureSeed() == 397524L),
			"earlier retired rows cannot renumber a later independent exact fixture");
		final var job = statusJobs(export, "PROFESSION_LEVEL").stream().filter(row -> row.recipe().setup().npcs().stream()
			.map(Npc::id).toList().equals(List.of(22769))).findFirst().orElseThrow();
		final var recipe = job.recipe();
		final var previousSetup = new AcademyScenarioSpec(recipe.setup().left(), recipe.setup().right(),
			List.of(new Npc(18328, 83)), recipe.setup().encounter(), recipe.setup().statuses());
		final var archived = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(), recipe.seed(),
			recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(), previousSetup);
		final var previousJob = new Job(job.index(), job.stratum(), job.round(), job.baseline(), archived, job.phase(), job.objectiveId());
		final var scope = new AcademyActors.WorldBaseline();
		final String currentRow = "SCENE\tPROFESSION_LEVEL\t" + job.encode();
		final var current = AcademyCoverage068.adaptivePlan(currentRow, coverageLimits(), Set.of(), java.util.Map.of(), java.util.Map.of());
		final var combined = AcademyCoverage068.adaptivePlan("SCENE\tPROFESSION_LEVEL\t" + previousJob.encode() + "\n" + currentRow,
			coverageLimits(), Set.of(), java.util.Map.of(), java.util.Map.of());
		require(current.eligible().equals(combined.eligible()) && current.fixtures().keySet().equals(combined.fixtures().keySet()),
			"the archived row remains decodable and cannot enter a newly planned frontier");
		try (var unexpected = AcademyActors.open(archived, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "ordinary"))
		{
			throw new AssertionError("the archived epic actor reached native admission");
		}
		catch (AcademyActors.Unsupported refused) { require(refused.getMessage().equals("ACADEMY_RAID_SCOPE"), "bound native admission refusal"); }
		scope.requireRestored("ACADEMY_068_DEFERRED_EPIC_ADMISSION_CLEANUP");
		try (var scene = AcademyActors.open(recipe, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "ordinary"))
		{
			final var actor = scene.left().getFirst();
			final var enemy = scene.monsters().getFirst();
			final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, enemy,
				System.nanoTime() + TimeUnit.SECONDS.toNanos(6), () -> false);
			require(enemy.getId() == 22769 && enemy.getLevel() == 83 && enemy.isSpawned() && hit != null && hit.hp() > 0,
				"lawful same-level field replacement fights through the ordinary recipe");
			System.out.println("ACADEMY_068 DEFERRED_IMPERIAL_TOMB npcs=" + deferred.size() + " reserved=" + reserved
				+ " replacement=" + enemy.getId() + ":" + enemy.getLevel() + " combat=" + hit.hp() + " stableIndex=" + job.index());
		}
		scope.requireRestored("ACADEMY_068_DEFERRED_EPIC_REPLACEMENT_CLEANUP");
	}

	private static void checkEpicEncounterScope(String export) throws Exception
	{
		final var excluded = Set.of(18853, 18854, 18855, 18856, 25699, 25700, 29002, 29003, 29004, 29005,
			29007, 29008, 29016, 29021, 29069, 29070, 29190);
		final var suspect = java.util.regex.Pattern.compile("[;,](?:" + String.join("|", excluded.stream().map(String::valueOf).toList()) + "):");
		final var representatives = export.lines().filter(row -> row.startsWith("ENCOUNTER_REPRESENTATIVE\t"))
			.map(row -> Integer.parseInt(row.split("\t", 5)[2])).toList();
		final var ordinary = AcademyActors.ordinaryTemplates();
		require(excluded.stream().allMatch(id ->
		{
			final String scope = AcademyActors.epicEncounterScope(id);
			final var template = NpcData.getInstance().getTemplate(id);
			return !scope.isEmpty() && (template.isType("RaidBoss")
				? export.contains("BOSS_REFUSAL\t" + id + "\tRaidBoss\t" + scope + "\n")
				: !ordinary.contains(template)) && !representatives.contains(id);
		}), "scripted actors including both Glakias are outside the representative universe");
		require(export.lines().filter(row -> row.startsWith("SCENE\t") && suspect.matcher(row).find()).map(row -> Job.decode(row.split("\t", 3)[2]))
			.noneMatch(job -> job.recipe().setup() != null && job.recipe().setup().npcs().stream().anyMatch(npc -> excluded.contains(npc.id()))),
			"no newly excluded actor is present in any exact seed");
		require(!AcademyActors.deferredEpicNpc(29011) && !AcademyActors.deferredEpicNpc(29015)
			&& export.contains("RETIRED_EPIC_ENCOUNTER_SLOT\t")
			&& statusJobs(export, "EQUIPPED_ESCAPE").stream().anyMatch(row -> row.index() == 329424 && row.recipe().fixtureSeed() == 397524L),
			"independent field placements and an unaffected historical fixture");
		final var tactics = export.lines().filter(row -> row.startsWith("SCENE\tRAID_PARTY_TACTICS_")).map(row -> Job.decode(row.split("\t", 3)[2])).toList();
		for (int size = 6; size <= 9; size++)
		{
			final int count = size;
			final var formations = tactics.stream().filter(job -> job.recipe().leftClasses().length == count).toList();
			require(formations.stream().anyMatch(job -> job.recipe().npcCount() == 1)
				&& formations.stream().anyMatch(job -> job.recipe().npcCount() > 1), "ordinary raid contexts for party " + count);
		}
		final var job = tactics.stream().filter(row -> row.recipe().leftClasses().length == 6 && row.recipe().npcCount() == 1)
			.findFirst().orElseThrow();
		final var recipe = job.recipe();
		final var setup = new AcademyScenarioSpec(recipe.setup().left(), recipe.setup().right(), List.of(new Npc(25699, 85)),
			recipe.setup().encounter(), recipe.setup().statuses());
		final var archived = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed(), recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(), setup);
		final var previous = new Job(job.index(), job.stratum(), job.round(), job.baseline(), archived, job.phase(), job.objectiveId());
		final String prefix = "SCENE\tRAID_PARTY_TACTICS_6\t";
		final var current = AcademyCoverage068.adaptivePlan(prefix + job.encode(), coverageLimits(), Set.of(), java.util.Map.of(), java.util.Map.of());
		final var mixed = AcademyCoverage068.adaptivePlan(prefix + previous.encode() + "\n" + prefix + job.encode(),
			coverageLimits(), Set.of(), java.util.Map.of(), java.util.Map.of());
		require(!current.fixtures().isEmpty() && current.eligible().equals(mixed.eligible())
			&& current.fixtures().keySet().equals(mixed.fixtures().keySet()), "archived epic phase cannot enter the frontier");
		final var world = new AcademyActors.WorldBaseline();
		try (var unexpected = AcademyActors.open(archived, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "raid:stock"))
		{
			throw new AssertionError("a subordinate epic phase reached native admission");
		}
		catch (AcademyActors.Unsupported refused) { require(refused.getMessage().equals("ACADEMY_RAID_SCOPE"), "epic refusal precedes actor creation"); }
		world.requireRestored("ACADEMY_068_EPIC_PHASE_ADMISSION_CLEANUP");
		try (var scene = AcademyActors.open(recipe, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "raid:stock"))
		{
			final var boss = scene.monsters().getFirst();
			final var hit = AcademyRaidReinforcement068.hitThatDamages(scene.left().getFirst(), boss,
				System.nanoTime() + TimeUnit.SECONDS.toNanos(6), () -> false);
			require(scene.left().size() == 6 && boss.getId() == recipe.setup().npcs().getFirst().id()
				&& boss.isRaid() && hit != null && hit.hp() > 0, "six actors still fight a legal native ordinary boss");
			System.out.println("ACADEMY_068 EPIC_ENCOUNTER_SCOPE excluded=" + excluded.size() + " ordinaryRaid=" + boss.getId()
				+ ":" + boss.getLevel() + " party=" + scene.left().size() + " combat=" + hit.hp() + " reserveIndex=329424");
		}
		world.requireRestored("ACADEMY_068_ORDINARY_RAID_SCOPE_CLEANUP");
	}

	private static void checkEpicSubordinates(String export) throws Exception
	{
		final var unavailable = Map.of(
			"ZAKEN_CAVERN", List.of(29023, 29024, 29026, 29027, 29182, 29183, 29184, 29185),
			"BAYLOR_BATTLE", List.of(18474), "BAYLOR_PRESENTATION", List.of(29104),
			"EKIMUS_BATTLE", List.of(29151), "TIAT_THRONE", List.of(29162));
		final var ids = unavailable.values().stream().flatMap(List::stream).collect(java.util.stream.Collectors.toUnmodifiableSet());
		require(unavailable.entrySet().stream().allMatch(entry -> entry.getValue().stream().allMatch(id ->
			AcademyActors.epicEncounterScope(id).equals(entry.getKey()) && export.contains("NPC_OUT_OF_SCOPE\t" + id + "\t" + entry.getKey() + "\n"))),
			"the certified encounter boundary admits neither control actors nor presentation actors");
		final var suspect = Pattern.compile("[;,](?:" + String.join("|", ids.stream().map(String::valueOf).toList()) + "):");
		require(export.lines().filter(row -> row.startsWith("SCENE\t") && suspect.matcher(row).find()).map(row -> Job.decode(row.split("\t", 3)[2]))
			.noneMatch(job -> job.recipe().setup() != null && job.recipe().setup().npcs().stream().anyMatch(npc -> ids.contains(npc.id()))),
			"no epic subordinate appears in any exact seed");
		require(List.of(22281, 22305, 18710, 22536).stream().noneMatch(AcademyActors::deferredEpicNpc)
			&& AcademyActors.deferredEpicNpc(29119) && statusJobs(export, "PAILAKA_NAMED_DOOR_KEY").size() == 7,
			"ordinary roles, a reused field source and protected fixture families remain admitted");

		final var job = statusJobs(export, "RAID_PARTY_TACTICS_6").stream().filter(row -> row.recipe().npcCount() >= 2).findFirst().orElseThrow();
		final var recipe = job.recipe();
		final var roster = new ArrayList<>(recipe.setup().npcs());
		roster.set(1, new Npc(29162, 82));
		final var setup = new AcademyScenarioSpec(recipe.setup().left(), recipe.setup().right(), roster, recipe.setup().encounter(), recipe.setup().statuses());
		final var archived = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed(), recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(), setup);
		final var previous = new Job(job.index(), job.stratum(), job.round(), job.baseline(), archived, job.phase(), job.objectiveId());
		final String prefix = "SCENE\tRAID_PARTY_TACTICS_6\t";
		final var current = AcademyCoverage068.adaptivePlan(prefix + job.encode(), coverageLimits(), Set.of(), Map.of(), Map.of());
		final var mixed = AcademyCoverage068.adaptivePlan(prefix + previous.encode() + "\n" + prefix + job.encode(), coverageLimits(), Set.of(), Map.of(), Map.of());
		require(!current.fixtures().isEmpty() && current.eligible().equals(mixed.eligible()) && current.fixtures().keySet().equals(mixed.fixtures().keySet()),
			"a formerly admitted subordinate cannot enter the frontier inside a legal ordinary boss roster");

		final var baseline = new AcademyActors.WorldBaseline();
		try (var unexpected = AcademyActors.open(archived, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "raid:stock"))
		{ throw new AssertionError("Tiat's bodyguard reached native admission"); }
		catch (AcademyActors.Unsupported refused) { require(refused.getMessage().equals("ACADEMY_RAID_SCOPE"), "native veto precedes spawn"); }
		baseline.requireRestored("ACADEMY_068_EPIC_SUBORDINATE_REFUSAL");
		try (var scene = AcademyActors.open(recipe, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "raid:stock"))
		{
			final var boss = scene.monsters().getFirst();
			final var hit = AcademyRaidReinforcement068.hitThatDamages(scene.left().getFirst(), boss,
				System.nanoTime() + TimeUnit.SECONDS.toNanos(6), () -> false);
			require(scene.left().size() == 6 && scene.monsters().size() == recipe.npcCount() && boss.isRaid()
				&& scene.monsters().stream().noneMatch(npc -> ids.contains(npc.getId())) && hit != null && hit.hp() > 0,
				"the guarded ordinary raid roster is still playable");
			System.out.println("ACADEMY_068 EPIC_SUBORDINATES denied=" + ids.size() + " guardedRaid=" + boss.getId()
				+ ":" + boss.getLevel() + " guards=" + (scene.monsters().size() - 1) + " nativeHp=" + hit.hp());
		}
		baseline.requireRestored("ACADEMY_068_GUARDED_ORDINARY_RAID_CLEANUP");
	}

	private static void checkStockNpcSources(String export, boolean full) throws Exception
	{
		final var sources = AcademyActors.unavailableNpcSources();
		final var retiredRaids = Set.of(25073, 25109, 25140, 25162, 25176, 25217, 25234, 25407,
			25412, 25467, 25470, 25487, 25490, 25509, 25514, 29096);
		final var retiredGuards = Set.of(25074, 25075, 25110, 25111, 25141, 25142, 25177, 25178, 25218, 25219,
			25408, 25409, 25413, 25414, 25468, 25469, 25471, 25472, 25488, 25489, 25491, 25492, 25510, 25511, 25515, 25516, 29097, 29098);
		final var expected = new java.util.HashSet<>(Set.of(25623, 25624, 25625, 25626, 25725, 25726, 25727, 25728, 25729, 25732,
			18565, 25668, 25669, 25670, 29029, 29056, 29057, 29058, 29060, 29105, 29152, 29169));
		expected.addAll(retiredRaids);
		expected.addAll(retiredGuards);
		require(sources.keySet().equals(expected)
			&& retiredRaids.stream().allMatch(id -> "RETIRED_HIGH_FIVE_RAID_WITHOUT_STOCK_SPAWN".equals(sources.get(id)))
			&& retiredGuards.stream().allMatch(id -> "RETIRED_HIGH_FIVE_RAID_GUARD_WITHOUT_STOCK_SPAWN".equals(sources.get(id)))
			&& sources.entrySet().stream().allMatch(entry -> export.contains("NPC_SOURCE_UNAVAILABLE\t" + entry.getKey() + "\t" + entry.getValue() + "\n"))
			&& AcademyActors.ordinaryTemplates().stream().noneMatch(template -> sources.containsKey(template.getId())),
			"loaded templates without a stock spawn are marked separately from deferred raids");
		final var suspect = Pattern.compile("[;,](?:" + expected.stream().sorted().map(String::valueOf)
			.collect(java.util.stream.Collectors.joining("|")) + "):");
		require(export.lines().filter(row -> row.startsWith("SCENE\t") && suspect.matcher(row).find())
			.map(row -> Job.decode(row.split("\t", 3)[2]))
			.noneMatch(job -> job.recipe().setup() != null && job.recipe().setup().npcs().stream().anyMatch(npc -> sources.containsKey(npc.id()))),
			"no unavailable actor appears in generated scenarios");
		final var job = statusJobs(export, "ORDINARY_ACTION").stream().filter(row -> row.recipe().npcCount() == 1
			&& row.recipe().setup().statuses().isEmpty()).findFirst().orElseThrow();
		final var raidJob = statusJobs(export, "RAID_PARTY_TACTICS_6").stream().filter(row -> row.recipe().npcCount() == 1)
			.findFirst().orElseThrow();
		final String prefix = "SCENE\tORDINARY_ACTION\t";
		final var previousRows = new StringBuilder();
		final var baseline = new AcademyActors.WorldBaseline();
		final var nativeCases = full ? sources.keySet() : Set.of(25073, 25074);
		for (int id : nativeCases)
		{
			final var template = org.l2jmobius.gameserver.data.xml.NpcData.getInstance().getTemplate(id);
			require(template != null, "the exclusion is about stock availability rather than a missing template " + id);
			final boolean raid = template.isType("RaidBoss");
			final var recipe = raid ? raidJob.recipe() : job.recipe();
			final var setup = new AcademyScenarioSpec(recipe.setup().left(), List.of(), List.of(new Npc(id, template.getLevel())),
				recipe.setup().encounter(), List.of());
			final var archived = new Recipe(recipe.arena(), recipe.leftClasses(), new int[0], recipe.level(), 1, recipe.seed(),
				recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(), setup);
			final var fixture = raid ? raidJob : job;
			final var row = new Job(fixture.index(), fixture.stratum(), fixture.round(), fixture.baseline(), archived, fixture.phase(), fixture.objectiveId());
			previousRows.append(raid ? "SCENE\tRAID_PARTY_TACTICS_6\t" : prefix).append(row.encode()).append('\n');
			try (var unexpected = AcademyActors.open(archived, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, archived.setup().encounter()))
			{ throw new AssertionError("unavailable stock NPC reached admission " + id); }
			catch (AcademyActors.Unsupported refused)
			{ require(refused.getMessage().equals("ACADEMY_NPC_SOURCE_UNAVAILABLE"), "native veto precedes actor creation " + id); }
			baseline.requireRestored("ACADEMY_068_STOCK_NPC_SOURCE_REFUSAL");
		}
		final var current = AcademyCoverage068.adaptivePlan(prefix + job.encode(), coverageLimits(), Set.of(), Map.of(), Map.of());
		final var mixed = AcademyCoverage068.adaptivePlan(previousRows.append(prefix).append(job.encode()).toString(),
			coverageLimits(), Set.of(), Map.of(), Map.of());
		require(!current.fixtures().isEmpty() && current.eligible().equals(mixed.eligible())
			&& current.fixtures().keySet().equals(mixed.fixtures().keySet()), "archived templates cannot capture an ordinary frontier slot");
		final var labels = Map.of("STOCK_SEPULCHER_BOSS_LABEL", Set.of(4921, 4922, 4923, 4924), "DEFERRED_GRAND_BOSS_LABEL", Set.of(5029),
			"STOCK_UNUSED_RAID_LABEL", Set.of(6064, 6065, 6066, 6067, 6068, 6069, 6070, 6071, 6072, 6073),
			"STOCK_UNAVAILABLE_RAID_LABEL", Set.of(6084, 6085, 6086, 6087, 6907));
		final var observed = export.lines().filter(row -> row.startsWith("GAP\t")).map(row -> row.split("\t", 7))
			.filter(row -> labels.containsKey(row[5]) && row[2].equals("1") && row[4].equals("Intrinsic"))
			.collect(java.util.stream.Collectors.groupingBy(row -> row[5], java.util.TreeMap::new,
				java.util.stream.Collectors.mapping(row -> Integer.valueOf(row[1]), java.util.stream.Collectors.toSet())));
		require(observed.equals(labels), "raid book labels are kept separate from actual native encounter ranks " + observed);
		require(export.contains("\nNPC_ESCALATING_BLEED_SOURCE\t6890\t1\t25729\tSTOCK_SOURCE_UNAVAILABLE\n")
			&& java.util.stream.Stream.concat(statusJobs(export, "NPC_ESCALATING_BLEED_RAID_GUARDED").stream(),
				statusJobs(export, "NPC_ESCALATING_BLEED_RAID_UNGUARDED").stream())
				.anyMatch(row -> row.recipe().setup().npcCast().id() == AcademyNpcScenario068.DRAINING_BLEED),
			"the removed solo bleed owner is separated from the active raid chain");
		require(export.contains("\nNPC_COMBAT_WINDOW_SOURCE\t6738\t1\t25728\tSTOCK_SOURCE_UNAVAILABLE\n")
			&& statusJobs(export, "NPC_COMBAT_WINDOW_SINGLE").stream()
				.noneMatch(row -> row.recipe().setup().npcCast().id() == AcademyNpcScenario068.NPC_FIELD_ROOT)
			&& statusJobs(export, "RESTORED_NPC_CONTROL_CHAIN_SINGLE").stream()
				.anyMatch(row -> row.recipe().setup().npcCast().id() == AcademyNpcScenario068.HOLD),
			"the dormant Hold rank is separate from the native linked Hold family");
		for (int size = AcademyScenarioSpec.MIN_RAID_PARTY; size <= 9; size++)
		{
			final var raidRecipes = statusJobs(export, "RAID_PARTY_TACTICS_" + size);
			require(raidRecipes.stream().anyMatch(row -> row.recipe().npcCount() == 1)
				&& raidRecipes.stream().anyMatch(row -> row.recipe().npcCount() > 1), "legal raid guard crossing " + size);
		}
		require(List.of(25339, 25342, 25346, 25349, 25718, 25719, 25720, 25721, 25722, 25723, 25724).stream()
			.allMatch(AcademyActors::combatNpcAvailable), "Four Sepulchers bosses and the actual Dragon Vortex roster stay available");
		if (full) { checkLegacyItemSourceAudit(export); }
		System.out.println("ACADEMY_068 STOCK_NPC_SOURCE_AUDIT denied=" + sources.size() + " native=" + nativeCases.size());
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkBareAbnormalDefinitions(String export)
	{
		final var expected = Map.of("STOCK_UNISSUED_ABNORMAL_DEFINITION", 45L, "STOCK_UNUSED_FOLK_ABNORMAL_DEFINITION", 1L,
			"STOCK_UNUSED_PET_ABNORMAL_DEFINITION", 2L, "NON_COMBAT_CLAN_HALL_EVENT_SLOT", 1L);
		final var open = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7))
			.filter(row -> row[4].equals("AbnormalState")).toList();
		final var actual = open.stream().filter(row -> expected.containsKey(row[5])).collect(java.util.stream.Collectors.groupingBy(
			row -> row[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(actual.equals(expected) && open.stream().noneMatch(row -> row[5].equals("UNRESOLVED")),
			"exact battle slot provenance and range of ranks " + actual);
		require(export.contains("GAP\t6411\t1\t-1\tIntrinsic\tNATIVE_FIELD_QUIET_CAST\t"),
			"available Turtlelian casting is separate from inert abnormal slots");
		System.out.println("ACADEMY_068 STOCK_ABNORMAL_SOURCE_AUDIT " + actual);
	}

	private static void checkDoorUnlock(String export) throws Exception
	{
		final var jobs = statusJobs(export, "DOOR_UNLOCK");
		final var doors = org.l2jmobius.gameserver.data.xml.DoorData.getInstance();
		final var worldDoor = doors.getDoor(AcademyDoorUnlock068.DOOR);
		require(worldDoor != null && !worldDoor.isOpen() && worldDoor.isOpenableBySkill() && worldDoor.checkCollision(),
			"exact closed world door template");
		require(jobs.size() == 48 && jobs.stream().filter(row -> row.recipe().setup().left().size() > 1).count() == 8
			&& jobs.stream().allMatch(row -> AcademyObjectivePlan.decode(row.objectiveId()).matchesFixture(row.recipe())),
			"exact taught and equipped sources plus independent party sizes");
		final var source = jobs.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == 3155)
			.findFirst().orElseThrow();
		final var party = jobs.stream().filter(row -> row.recipe().setup().left().size() == 2).findFirst().orElseThrow();
		final var scope = new AcademyActors.WorldBaseline();
		for (var job : List.of(source, party))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			scope.requireRestored("ACADEMY_068_DOOR_UNLOCK_CLEANUP");
			require(!worldDoor.isOpen() && result.outcome().equals("MEASURED"), "private stock door cast " + result.outcome());
			final var data = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(data.get("nativeDoorOpened") == 1 && data.get("nativeDoorMembersCrossed") == objective.leftSize()
				&& data.getOrDefault("nativeDoorCombatHp", 0d) > 0
				&& hasComponentDelta(values, ":DEBIT:ITEM_COST_1661:OWNER", false)
				&& hasComponentDelta(values, ":TRIAL:DOOR_UNLOCK:TARGET", true)
				&& hasComponentDelta(values, ":INSTANT:DOOR_PASSED_MEMBERS:TARGET", true),
				"stock lock, key debit, passage and actual combat " + data + " " + values);
			System.out.println("ACADEMY_068 DOOR_UNLOCK rank=" + objective.first() + ":" + objective.firstRank()
				+ " party=" + objective.leftSize() + " option=" + data.get("nativeDoorOption") + " keys=" + data.get("nativeDoorKeysBefore")
				+ " combat=" + data.get("nativeDoorCombatHp") + " components=" + values.size());
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkChestUnlock(String export) throws Exception
	{
		final var jobs = statusJobs(export, "CHEST_UNLOCK");
		final var rows = export.lines().filter(row -> row.startsWith("CHEST_UNLOCK_SCENE\t")).map(row -> row.split("\t")).toList();
		require(rows.size() == jobs.size() && rows.stream().filter(row -> row[5].equals("3155")).count() == 26
			&& rows.stream().filter(row -> row[5].equals("3155")).map(row -> row[6]).distinct().count() == 10
			&& rows.stream().filter(row -> row[5].equals("27")).map(row -> row[6]).distinct().count() == 14,
			"every lawful Unlock option and taught rank " + rows.size());
		require(jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"exact scope admits all chest fixtures");
		final var scope = new AcademyActors.WorldBaseline();
		for (var row : List.of(rows.stream().filter(probe -> probe[5].equals("3155")).findFirst().orElseThrow(),
			rows.stream().filter(probe -> probe[11].equals("false")).findFirst().orElseThrow(),
			rows.stream().filter(probe -> probe[10].equals("0")).findFirst().orElseThrow()))
		{
			final var job = jobs.stream().filter(probe -> probe.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			scope.requireRestored("ACADEMY_068_CHEST_CLEANUP");
			require(result.outcome().equals("MEASURED"), "native chest fixture " + String.join(" ", row) + " " + result.outcome());
			final var data = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final int keys = Integer.parseInt(row[10]);
			final boolean funded = keys > 0;
			final boolean opens = Boolean.parseBoolean(row[11]);
			require(funded == hasComponentDelta(values, ":DEBIT:ITEM_COST_1661:OWNER", false)
				&& (funded && opens) == hasComponentDelta(values, ":INSTANT:CHEST_OPEN_HP:TARGET", false)
				&& (!funded) == hasComponentDelta(values, ":ADMISSION:CHEST_KEYS_MISSING:OWNER", true)
				&& (funded && !opens) == hasComponentDelta(values, ":INSTANT:CHEST_HATE:TARGET", true)
				&& (funded && !opens) == hasComponentDelta(values, ":INSTANT:CHEST_RETALIATION_HP:OWNER", false),
				"native keys, open, refusal and attack settle into exact components " + data + " " + values);
			System.out.println("ACADEMY_068 CHEST_UNLOCK rank=" + row[5] + ":" + row[6] + " chest=" + row[8] + ":" + row[9]
				+ " keys=" + keys + " opened=" + data.get("nativeChestOpened") + " hate=" + data.get("nativeChestHate")
				+ " retaliation=" + data.get("nativeChestRetaliation") + " components=" + values.size());
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkUnlockConsumers(String export, Path root, String stock) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final int probe = export.lines().filter(row -> row.startsWith("CHEST_UNLOCK_SCENE\t")).map(row -> row.split("\t"))
			.filter(row -> row[11].equals("false") && Integer.parseInt(row[10]) > 0).mapToInt(row -> Integer.parseInt(row[1]))
			.findFirst().orElseThrow();
		final var job = statusJobs(export, "CHEST_UNLOCK").stream().filter(row -> row.index() == probe).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var control = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_UNLOCK_CONTROL_CLEANUP");
		require(control.outcome().equals("MEASURED") && control.opening() != null, "native chest control " + control.outcome());
		final var data = control.metrics();
		final var feature = AcademyAdaptivePlanner.componentValues(objective, control).entrySet().stream()
			.filter(value -> value.getKey().endsWith(":INSTANT:CHEST_RETALIATION_HP:OWNER") && value.getValue() < 0)
			.map(Map.Entry::getKey).findFirst().orElseThrow();
		final double projectedDamage = -Math.ceil(data.get("nativeChestSurvivableHp") + 1);
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/CHEST_LETHAL_RETALIATION");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + projectedDamage + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var recipe = job.recipe();
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_UNLOCK_BLIND_CLEANUP");
		final var metrics = replay.metrics();
		require(replay.outcome().equals("MEASURED") && replay.opening().effectConsulted()
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, projectedDamage), 0d) == 1d
			&& metrics.getOrDefault("nativeChestDeclinedLethalCast", 0d) == 1d && metrics.getOrDefault("nativeChestRetreated", 0d) == 1d
			&& metrics.get("nativeChestKeysAfter").equals(metrics.get("nativeChestKeys"))
			&& metrics.get("nativeChestHate") == 0 && metrics.get("nativeChestOpened") == 0 && replay.leftSurvivors() == 1
			&& hasComponentDelta(AcademyAdaptivePlanner.componentValues(objective, replay), ":ADMISSION:CHEST_LETHAL_CAST_DECLINED:OWNER", true),
			"a frozen lethal forecast prevents the cast and moves the actor out of reach " + replay.outcome() + " " + metrics);
		System.out.println("ACADEMY_068 CHEST_UNLOCK_BLIND actualHp=" + data.get("nativeChestRetaliation")
			+ " projectedHp=" + -projectedDamage + " retainedKeys=" + metrics.get("nativeChestKeysAfter"));

		final var key = statusJobs(export, "PAILAKA_NAMED_DOOR_KEY").stream().filter(row -> row.recipe().level() == 64).findFirst().orElseThrow();
		final var keyObjective = AcademyObjectivePlan.decode(key.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(key.recipe(), keyObjective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_NAMED_OPEN_CONSUMER_CLEANUP");
		require(result.outcome().equals("MEASURED") && result.opening() != null
			&& hasComponentDelta(AcademyAdaptivePlanner.componentValues(keyObjective, result), ":INSTANT:DOOR_UNLOCK:TARGET", true),
			"named item opening survives validation and reaches the component consumer " + result.outcome());
		System.out.println("ACADEMY_068 NAMED_DOOR_OPEN_COMPONENT item=" + keyObjective.itemId());
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkEquippedEscape(String export, Path root, String stock) throws Exception
	{
		final var jobs = statusJobs(export, "EQUIPPED_ESCAPE");
		final String anchor = export.lines().filter(row -> row.startsWith("SCENE\tPROFESSION_LEVEL\t")).findFirst().orElseThrow();
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tEQUIPPED_ESCAPE\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		require(jobs.size() == 180 && jobs.stream().allMatch(job ->
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			return objective.matchesFixture(job.recipe()) && AcademyEquippedEscape068.admits(job.recipe().setup(),
				SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank()));
		}), "ninety exact stock escape grants in PvE and PvP, with equipped source proof");
		require(AcademyCoverage068.adaptivePlan(anchor + "\n" + excerpt, coverageLimits(), Set.of(), java.util.Map.of(), java.util.Map.of())
			.eligible().size() == 1
			&& AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(68), Set.of(), java.util.Map.of(), java.util.Map.of())
				.eligible().size() == jobs.size(), "retreat fixtures wait for a sufficient budget");
		for (int rank : List.of(1, 2))
		{
			for (char domain : new char[] { 'o', 'p' })
			{
				final var sizes = jobs.stream().filter(job ->
				{
					final var objective = AcademyObjectivePlan.decode(job.objectiveId());
					return objective.first() == 3205 && objective.firstRank() == rank && objective.domain() == domain;
				}).map(job -> job.recipe().leftClasses().length).distinct().sorted().toList();
				require(sizes.equals(java.util.stream.IntStream.rangeClosed(2, 9).boxed().toList()), "mixed parties for each recall rank " + rank + domain);
			}
		}
		final var party = jobs.stream().filter(job ->
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			return objective.first() == 3205 && objective.firstRank() == 2 && objective.leftSize() == 3 && objective.domain() == 'p';
		}).findFirst().orElseThrow();
		final var pressure = jobs.stream().filter(job ->
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			return objective.first() == 3205 && objective.firstRank() == 2 && objective.leftSize() == 3 && objective.domain() == 'o';
		}).findFirst().orElseThrow();
		final var solo = jobs.stream().filter(job ->
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			return objective.first() == 21236 && objective.domain() == 'p';
		}).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : List.of(party, solo, pressure))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_EQUIPPED_ESCAPE_CLEANUP");
			require(result.outcome().equals("MEASURED"), "native gear retreat " + result.outcome());
			final var data = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean arrived = data.getOrDefault("nativeEscapeArrivals", 0d) == objective.leftSize()
				&& data.getOrDefault("nativeEscapeInterrupted", 0d) == 0 && data.getOrDefault("nativeEscapePeaceful", 0d) == objective.leftSize()
				&& hasComponentDelta(values, ":INSTANT:TOWN_ARRIVAL:OWNER", true)
				&& hasComponentDelta(values, ":INSTANT:ESCAPE_SETTLEMENT_MS:OWNER", true);
			final boolean interrupted = data.getOrDefault("nativeEscapeInterrupted", 0d) == 1
				&& hasComponentDelta(values, ":INSTANT:ESCAPE_TIME_MS:OWNER", true);
			final boolean notStarted = data.getOrDefault("nativeEscapeNotStarted", 0d) == 1
				&& hasComponentDelta(values, ":ADMISSION:ESCAPE_NOT_STARTED:OWNER", true)
				&& values.keySet().stream().noneMatch(key -> key.contains(":TOWN_ARRIVAL:") || key.contains(":ESCAPE_SETTLEMENT_MS:"));
			require(data.get("nativeEscapeCombat") > 0 && (arrived || job == pressure && (interrupted || notStarted))
				&& (job != party || hasComponentDelta(values, ":INSTANT:TOWN_ARRIVAL:SECONDARY_ALLY", true)
					&& hasComponentDelta(values, ":DEBIT:MP_COST:OWNER", false)),
				"actual combat and exact native self or party travel " + data + " " + values);
			System.out.println("ACADEMY_068 EQUIPPED_ESCAPE id=" + objective.first() + ":" + objective.firstRank()
				+ " item=" + data.get("nativeEscapeEquipment") + " option=" + data.get("nativeEscapeOption")
				+ " domain=" + objective.domain() + " interrupted=" + data.getOrDefault("nativeEscapeInterrupted", 0d)
				+ " notStarted=" + data.getOrDefault("nativeEscapeNotStarted", 0d)
				+ " arrivals=" + data.get("nativeEscapeArrivals") + " peaceful=" + data.get("nativeEscapePeaceful") + " combat=" + data.get("nativeEscapeCombat")
				+ " castMs=" + data.get("nativeEscapeCastMillis") + " components=" + values.size());
			if (job == party)
			{
				final String feature = result.opening().relation() + "!" + PhantomLearnedEscape.EQUIPMENT_SETTLEMENT;
				final double predicted = Math.ceil(data.get("nativeEscapeForecastMillis") * 1.05);
				final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/EQUIPPED_ESCAPE");
				final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
					List.of("COMPONENT\t" + feature + "\t" + predicted + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
				final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
				final var recipe = job.recipe();
				final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
					recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
				final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
				baseline.requireRestored("ACADEMY_068_EQUIPPED_ESCAPE_BLIND_CLEANUP");
				final var metrics = replay.metrics();
				require(replay.outcome().equals("MEASURED") && replay.opening().effectConsulted()
					&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, predicted), 0d) == 1d
					&& metrics.get("nativeEscapeForecastMillis") == predicted && metrics.get("nativeEscapeArrivals") == objective.leftSize(),
					"frozen timing is used by the independent retreat and stock still relocates exact recipients " + metrics);
				System.out.println("ACADEMY_068 EQUIPPED_ESCAPE_BLIND stockMs=" + data.get("nativeEscapeForecastMillis")
					+ " estimatedMs=" + predicted + " arrivals=" + metrics.get("nativeEscapeArrivals"));
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkZoneHazards(String export) throws Exception
	{
		final var full = statusJobs(export, "ZONE_HAZARD_FULL");
		final var partial = statusJobs(export, "ZONE_HAZARD_PARTIAL");
		require(full.size() == 110 && partial.size() == 88, "eleven stock hazards, solo and 2–9 varied roles, single mob and pack");
		for (var zone : AcademyFixedZone068.SOURCES)
		{
			require(zone.zone() != null && zone.skillDefinition() != null
				&& full.stream().filter(job -> job.recipe().setup().encounter().equals(zone.encounter(true))).count() == 10
				&& partial.stream().filter(job -> job.recipe().setup().encounter().equals(zone.encounter(false))).count() == 8,
				"stock zone source and coverage " + zone);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(4150, 4070, 6435))
		{
			final boolean lead = id == 4150;
			final var job = (lead ? partial : full).stream().filter(row ->
			{
				final var source = AcademyFixedZone068.source(row.recipe().setup().encounter());
				return row.recipe().leftClasses().length == 3 && source.skill() == id && source.rank() == (id == 4150 ? 5 : 1);
			}).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()) && !objective.matchesEncounter("effect-hazard:unrelated:full"),
				"fixed source or refused encounter " + job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_FIXED_ZONE_CLEANUP");
			require(result.outcome().equals("MEASURED"), "stock hazard " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(values.entrySet().stream().anyMatch(e -> e.getKey().endsWith(":EffectZone:TRIAL:ZONE_PULSE:OWNER") && e.getValue() == 1)
				&& result.metrics().get("nativeHazardRecipients") == (lead ? 1d : 3d)
				&& result.metrics().get("nativeHazardOutside") == (lead ? 2d : 0d),
				"measured native pulse and membership " + values + " " + result.metrics());
			final boolean resisted = values.entrySet().stream().anyMatch(e -> e.getKey().endsWith(":TRIAL:RESIST:OWNER") && e.getValue() == 1);
			final boolean changed = id == 4070 ? hasComponentDelta(values, ":Debuff:STAT:POWER_ATTACK_SPEED:OWNER", false)
				: result.metrics().get("nativeHazardHpLoss") > 0 && hasComponentDelta(values, ":TICK:HP:OWNER", false);
			require(resisted || changed,
				"native zone effect change " + id + " " + values + " " + result.metrics());
			require(id != 4150 || result.actions().stream().anyMatch(action -> action.hp() > 0), "one compact actual native field fight");
			System.out.println("ACADEMY_068 NATIVE_EFFECT_ZONE rank=" + objective.first() + ":" + objective.firstRank()
				+ " zone=" + result.metrics().get("nativeHazardZone") + " recipients=" + result.metrics().get("nativeHazardRecipients")
				+ " hpLoss=" + result.metrics().get("nativeHazardHpLoss") + " resisted=" + resisted
				+ " components=" + values.size() + " actions=" + result.actions().size());
		}
	}

	private static void checkNamedDoorKeys(String export, String axis, List<AcademyPaganKeys068.Gate> gates, int firstParty) throws Exception
	{
		final var cases = statusJobs(export, axis);
		require(cases.size() == gates.stream().mapToInt(gate -> gate.maxParty() - gate.minParty() + 1).sum()
			&& cases.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"each key has exact recipes for the admitted roster sizes");
		final var baseline = new AcademyActors.WorldBaseline();
		final var doorData = org.l2jmobius.gameserver.data.xml.DoorData.getInstance();
		for (var gate : gates)
		{
			final int size = firstParty + gates.indexOf(gate);
			require(cases.stream().filter(row -> row.recipe().setup().encounter().equals(gate.encounter()))
				.map(row -> row.recipe().leftClasses().length).sorted().toList()
				.equals(java.util.stream.IntStream.rangeClosed(gate.minParty(), gate.maxParty()).boxed().toList()),
				"each complete lawful roster range is selectable");
			final var original = gate.doors().stream().map(doorData::getDoor).toList();
			require(original.stream().noneMatch(java.util.Objects::isNull), "exact stock doors");
			final var states = original.stream().map(door -> door.isOpen()).toList();
			final var job = cases.stream().filter(row -> row.recipe().setup().encounter().equals(gate.encounter())
				&& row.recipe().leftClasses().length == size).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(cases.stream().filter(row -> !row.recipe().setup().encounter().equals(gate.encounter())
					&& row.recipe().leftClasses().length == size).noneMatch(row -> objective.matchesFixture(row.recipe())),
				"an exact key objective cannot cross to a different door route");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_DOOR_KEYS_CLEANUP");
			final var metrics = result.metrics();
			final String prefix = gate.metricPrefix();
			require(states.equals(original.stream().map(door -> door.isOpen()).toList()) && result.outcome().equals("MEASURED")
				&& metrics.get(prefix + "Item") == gate.item() && metrics.get(prefix + "Debit") == 1
				&& metrics.get(prefix + "Crossed") == size && metrics.get(prefix + "Combat") > 0
				&& metrics.get(prefix + "DoorsOpened") == gate.doors().size()
				&& (gate.instanceTemplate() == 0 || metrics.get(prefix + "InstanceTemplate") == gate.instanceTemplate())
				&& AcademyAdaptivePlanner.componentValues(objective, result).size() >= 3,
				"stock item consumption, private gate passage and combat " + gate.encounter() + " " + result.outcome() + " " + metrics);
			System.out.println("ACADEMY_068 NAMED_DOOR_KEY gate=" + gate.encounter() + " " + metrics);
		}
	}

	private static void checkDisciplesDoors(String export) throws Exception
	{
		final var keys = statusJobs(export, "DISCIPLES_NAMED_DOOR_KEY");
		final var strikes = statusJobs(export, "EINHASAD_STRIKE_AFTER_DOOR");
		require(keys.size() == 14 && strikes.size() == 7 && java.util.stream.Stream.concat(keys.stream(), strikes.stream())
			.allMatch(job -> job.recipe().leftClasses().length == 1 && job.recipe().npcCount() == 2
				&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())), "exact solo door and frontal pack objectives");
		final var levels = List.of(79, 80, 81, 82, 83, 84, 85);
		final var baseline = new AcademyActors.WorldBaseline();
		for (var gate : AcademyPaganKeys068.DISCIPLES)
		{
			require(keys.stream().filter(row -> row.recipe().setup().encounter().equals(gate.encounter()))
				.map(row -> row.recipe().level()).sorted().toList().equals(levels), "exact door route across quest levels");
		}
		require(strikes.stream().map(row -> row.recipe().level()).sorted().toList().equals(levels), "equipped strike across quest levels");
		final var witnesses = java.util.stream.Stream.concat(keys.stream().filter(row -> row.recipe().level() == 80),
			strikes.stream().filter(row -> row.recipe().level() == 84)).toList();
		for (var job : witnesses)
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var gate = AcademyPaganKeys068.gate(job.recipe().setup().encounter());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_DISCIPLES_DOOR_CLEANUP");
			require(result.outcome().equals("MEASURED") && result.opening() != null,
				"native Disciple's Necropolis route " + gate.encounter() + " " + result.outcome());
			final var metrics = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(metrics.get("nativeDisciplesKeyInstanceTemplate") == 112
				&& metrics.get("nativeDisciplesKeyItem") == gate.item() && metrics.get("nativeDisciplesKeyDebit") == 0
				&& metrics.get("nativeDisciplesKeyCrossed") == 1 && metrics.get("nativeEinhasadSword") == 15310
				&& metrics.get("nativeEinhasadVictims") == 2 && metrics.get("nativeEinhasadDamage") > 0
				&& (objective.first() == AcademyPaganKeys068.EINHASAD_STRIKE
					? hasComponentDelta(values, ":StaticDamage:INSTANT:HP:TARGET", false) : values.size() >= 3),
				"reusable door item and equipped frontal strike " + gate.encounter() + " " + result.outcome() + " " + metrics + " " + values);
			System.out.println("ACADEMY_068 DISCIPLES_DOOR skill=" + objective.first() + " " + metrics);
		}
	}

	private static void checkPailakaDoorKey(String export) throws Exception
	{
		final var gate = AcademyPaganKeys068.PAILAKA;
		final var cases = statusJobs(export, "PAILAKA_NAMED_DOOR_KEY");
		require(cases.size() == 7 && cases.stream().allMatch(job -> job.recipe().leftClasses().length == 1
			&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& cases.stream().map(job -> job.recipe().setup().left().getFirst().level()).sorted().toList()
				.equals(List.of(61, 62, 63, 64, 65, 66, 67)), "one exact Pailaka key route per lawful solo level");
		final var lead = new AcademyScenarioSpec.Actor(gate.leadLevel(), "ordinary");
		require(!gate.permitsPlayers(List.of(lead, lead)) && !gate.permitsPlayers(List.of(new AcademyScenarioSpec.Actor(60, "ordinary")))
			&& !gate.permitsPlayers(List.of(new AcademyScenarioSpec.Actor(68, "ordinary"))), "Pailaka bounds and solo roster");
		final var job = cases.stream().filter(row -> row.recipe().setup().left().getFirst().level() == gate.leadLevel()).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_PAILAKA_KEY_CLEANUP");
		final var metrics = result.metrics();
		require(result.outcome().equals("MEASURED") && metrics.get("nativePailakaKeyInstanceTemplate") == 44
			&& metrics.get("nativePailakaKeyItem") == 13150 && metrics.get("nativePailakaKeyDebit") == 1
			&& metrics.get("nativePailakaKeyCrossed") == 1 && metrics.get("nativePailakaKeyCombat") > 0
			&& AcademyAdaptivePlanner.componentValues(objective, result).size() >= 3,
			"native instance-conditioned key, passage and combat " + result.outcome() + " " + metrics);
		System.out.println("ACADEMY_068 PAILAKA_DOOR_KEY " + metrics);
	}

	private static void checkGustavWindow(String export) throws Exception
	{
		final var jobs = statusJobs(export, "GUSTAV_SELF_CAST_WINDOW");
		require(jobs.size() == 8 && jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 4,
			"both exact HP cases for party sizes 6 through 9");
		require(export.lines().anyMatch(row -> row.startsWith("GAP\t4235\t1\t") && row.contains("\tSTOCK_LOW_HP_SELF_CAST_WINDOW\t")),
			"the empty native skill has a measured tactical use");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : jobs.stream().filter(row -> row.recipe().leftClasses().length == 6).toList())
		{
			final var recipe = job.recipe();
			final boolean phase = recipe.setup().npcs().getFirst().hpPermille() == AcademyGustavWindow068.PHASE_HP;
			final var result = AcademyScenario066.runBootstrapped(recipe, AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_GUSTAV_WINDOW_CLEANUP");
			final var values = result.metrics();
			require(result.outcome().equals("MEASURED") && values.get("nativeGustavDamage") > 0 && values.get("nativeGustavStockDangerMs") > 0
				&& (phase ? values.get("nativeGustavNextPhaseMs") >= 1000 && values.get("nativeGustavHealHp") > 0
					&& values.get("nativeGustavWindowDangerMs") > values.get("nativeGustavStockDangerMs")
					: values.get("nativeGustavNextPhaseMs") == 0),
				"native threshold, announced wait and in-window party recovery " + result.outcome() + " " + values);
			System.out.println("ACADEMY_068 GUSTAV_WINDOW phase=" + phase + " " + values);
		}
	}

	private static void checkPailakaDragonAnger(String export) throws Exception
	{
		final var jobs = statusJobs(export, "PAILAKA_DRAGON_ANGER");
		require(jobs.size() == 10 && jobs.stream().map(job -> job.recipe().level()).distinct().count() == 5
			&& jobs.stream().allMatch(job -> job.recipe().leftClasses().length == 1
				&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"both HP bands at each lawful solo quest level");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : jobs.stream().filter(candidate -> candidate.recipe().level() == 74).toList())
		{
			final var recipe = job.recipe();
			final boolean anger = recipe.setup().npcs().getFirst().hpPermille() == AcademyPailakaDragon068.ANGER_HP;
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_PAILAKA_DRAGON_ANGER_CLEANUP");
			final var data = result.metrics();
			require(result.outcome().equals("MEASURED") && data.getOrDefault("nativePailakaAngerContact", 0d) > 0,
				"native legal hit precedes the stock HP check " + result.outcome() + " " + data);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(anger ? data.get("nativePailakaAngerTriggerHp") < 300 && data.get("nativePailakaAngerAttackDelta") > 0
				&& data.get("nativePailakaAngerDefenceLoss") > 0
				&& hasComponentDelta(values, ":Buff:STAT:POWER_ATTACK:SOURCE", true)
				&& hasComponentDelta(values, ":Buff:STAT:POWER_DEFENCE:SOURCE", false)
				: data.get("nativePailakaAngerTriggerHp") >= 300 && data.get("nativePailakaAngerAttackDelta") == 0
					&& data.get("nativePailakaAngerDefenceLoss") == 0,
				"actual self-buff components only below threshold " + data + " " + values);
			System.out.println("ACADEMY_068 PAILAKA_DRAGON_ANGER active=" + anger + " hp=" + data.get("nativePailakaAngerTriggerHp")
				+ " damage=" + data.get("nativePailakaAngerContact") + " attack=" + data.get("nativePailakaAngerAttackDelta")
				+ " defenceLoss=" + data.get("nativePailakaAngerDefenceLoss") + " components=" + values.size());
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkTreykanRitual(String export) throws Exception
	{
		final var jobs = statusJobs(export, "TREYKAN_RITUAL");
		require(jobs.size() == 13 && jobs.stream().filter(job -> job.recipe().setup().encounter().equals("raid:stock"))
			.map(job -> job.recipe().leftClasses().length).sorted().toList().equals(List.of(6, 7, 8, 9))
			&& jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"exact stock form across ordinary farming and four ordinary raid party sizes");
		require(export.contains("STATUS_ROUTE\t6408\t1\tSTOCK_NPC_FORM_COOLDOWN")
			&& export.lines().anyMatch(row -> row.startsWith("GAP\t967\t1\t") && row.contains("\tFORM_BAR_PRESENTATION\t")),
			"the native reentry restriction and empty form marker are distinct");
		final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 2).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_TREYKAN_CLEANUP");
		final var metrics = result.metrics();
		require(result.outcome().equals("MEASURED") && metrics.get("nativeTreykanForm") == 126
			&& metrics.get("nativeTreykanSourceMp") > 0 && metrics.get("nativeTreykanExhausted") == 1
			&& metrics.get("nativeTreykanHpRegen") > 0 && metrics.get("nativeTreykanHealHp") > 0
			&& metrics.get("nativeTreykanMoveSpeed") > 0 && metrics.get("nativeTreykanClawHp") > 0 && !result.atoms().isEmpty(),
			"native grant, cooldown, recovery and actions " + result.outcome() + " " + metrics);
		System.out.println("ACADEMY_068 TREYKAN_RITUAL " + metrics + " atoms=" + result.atoms().size());
	}

	private static void checkZoneOverlap(String export) throws Exception
	{
		final var jobs = statusJobs(export, "ZONE_OVERLAP");
		require(jobs.size() == 9 && jobs.stream().map(job -> job.recipe().setup().left().size()).distinct().count() == 9
			&& jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"native Plains overlap available for solo and every party size");
		final var job = jobs.stream().filter(row -> row.recipe().setup().left().size() == 3).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_ZONE_OVERLAP_CLEANUP");
		require(result.outcome().equals("MEASURED"), "native field overlap " + result.outcome());
		final var data = result.metrics();
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		final double single = data.get("nativeOverlapSingleMs");
		final double overlap = data.get("nativeOverlapZoneMs");
		final double combat = data.get("nativeOverlapCombatMs");
		require(data.get("nativeOverlapActiveRank") == 3 && data.get("nativeOverlapIncoming") > 0
			&& data.get("nativeOverlapTick") > 0 && Math.abs(overlap - single) <= single * .05
			&& combat < overlap && hasComponentDelta(values, ":DamOverTimePercent:TICK:HP:OWNER", false),
			"the active slot is counted once while actual archer pressure reduces the support window " + data + " " + values);
		System.out.println("ACADEMY_068 ZONE_OVERLAP activeRank=" + data.get("nativeOverlapActiveRank")
			+ " singleMs=" + single + " overlapMs=" + overlap + " combatMs=" + combat + " strike=" + data.get("nativeOverlapIncoming")
			+ " stun=" + data.get("nativeOverlapArcherStun"));
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkZoneDamageForecast(String export, Path root, String stock) throws Exception
	{
		final var job = statusJobs(export, "ZONE_HAZARD_FULL").stream().filter(row ->
		{
			final var source = AcademyFixedZone068.source(row.recipe().setup().encounter());
			return row.recipe().leftClasses().length == 3 && source.name().equals("fireswamp_1");
		}).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var before = new AcademyActors.WorldBaseline();
		final var recipe = job.recipe();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		before.requireRestored("ACADEMY_068_ZONE_DAMAGE_STOCK_CLEANUP");
		require(control.outcome().equals("MEASURED") && control.metrics().getOrDefault("nativeZonePredictedTick", 0d) > 0
			&& control.metrics().getOrDefault("nativeZoneSupportDangerMs", 0d) > 0, "native zone exposure reaches support " + control.metrics());
		final var stockMetrics = control.metrics();
		final double stockPulse = stockMetrics.get("nativeZonePulseChance"), stockLand = stockMetrics.get("nativeZoneLandChance");
		require(stockPulse == .5 && stockLand > 0 && stockLand < 1, "two independent stock rolls " + stockMetrics);
		final String context = control.opening().relation();
		final String feature = context + "!0:GENERAL:DamOverTime:TICK:HP:OWNER";
		final String pulse = context + "!-1:INTRINSIC:EffectZone:TRIAL:ZONE_PULSE:OWNER";
		final String resist = context + "!0:GENERAL:DamOverTime:TRIAL:RESIST:OWNER";
		require(List.of(feature, pulse, resist).stream().allMatch(AcademyKnowledge::validComponent), "exact periodic zone components");
		final double candidate = -.92 * control.metrics().get("nativeZonePredictedTick");
		final double learnedPulse = 14d / 24, learnedResist = Math.round((1 - stockLand) * 24) / 24d;
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/ZONE_DAMAGE");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + pulse + "\t" + learnedPulse + "\t24\t24",
				"COMPONENT\t" + feature + "\t" + candidate + "\t24\t24", "COMPONENT\t" + resist + "\t" + learnedResist + "\t24\t24"),
			AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		before.requireRestored("ACADEMY_068_ZONE_DAMAGE_BLIND_CLEANUP");
		final var metrics = replay.metrics();
		require(replay.outcome().equals("MEASURED")
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, candidate), 0d) == 1d
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(pulse, learnedPulse), 0d) == 1d
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(resist, learnedResist), 0d) == 1d
			&& Math.abs(metrics.getOrDefault("nativeZonePredictedTick", 0d) + candidate) < .001
			&& Math.abs(metrics.getOrDefault("nativeZonePulseChance", 0d) - learnedPulse) < .001
			&& Math.abs(metrics.getOrDefault("nativeZoneLandChance", 0d) - (1 - learnedResist)) < .001,
			"frozen component changes the native party support calculation " + metrics);
		final double ratio = (-candidate * learnedPulse * (1 - learnedResist)) / (stockMetrics.get("nativeZonePredictedTick") * stockPulse * stockLand);
		require(Math.abs(stockMetrics.get("nativeZoneSupportDangerMs") / metrics.get("nativeZoneSupportDangerMs") - ratio) < .01,
			"party support combines both trials and tick magnitude " + stockMetrics + " " + metrics);
		final var evidence = AcademyAdaptivePlanner.componentValues(objective, replay);
		final double actualPulse = evidence.getOrDefault(pulse, -1d);
		require(actualPulse == 0 || actualPulse == 1 && (evidence.containsKey(resist) || evidence.containsKey(feature)),
			"holdout native outcome measured independently of the prediction " + evidence);
		System.out.println("ACADEMY_068 ZONE_DAMAGE_FORECAST stockTick=" + control.metrics().get("nativeZonePredictedTick")
			+ " blindTick=" + metrics.get("nativeZonePredictedTick") + " stockPulse=" + stockPulse + " blindPulse=" + learnedPulse
			+ " stockLand=" + stockLand + " blindLand=" + metrics.get("nativeZoneLandChance")
			+ " stockDanger=" + stockMetrics.get("nativeZoneSupportDangerMs") + " blindDanger=" + metrics.get("nativeZoneSupportDangerMs")
			+ " actualPulse=" + actualPulse + " components=" + evidence.size());
	}

	private static void checkZoneStatForecast(String export, Path root, String stock) throws Exception
	{
		final var job = statusJobs(export, "ZONE_HAZARD_FULL").stream().filter(row ->
		{
			final var source = AcademyFixedZone068.source(row.recipe().setup().encounter());
			return row.recipe().leftClasses().length == 3 && source.name().equals("spore_boss_poison_zone");
		}).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var before = new AcademyActors.WorldBaseline();
		final var recipe = job.recipe();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		before.requireRestored("ACADEMY_068_ZONE_STAT_STOCK_CLEANUP");
		final var nativeMetrics = control.metrics();
		require(control.outcome().equals("MEASURED") && nativeMetrics.getOrDefault("nativeZoneProjectedSpeedLoss", 0d) > 0
			&& nativeMetrics.getOrDefault("nativeZoneProjectedAttackSeconds", 0d) > nativeMetrics.getOrDefault("nativeZoneCurrentAttackSeconds", 0d),
			"stock Sea of Spores slow reaches the attack timing model " + nativeMetrics);
		final String component = control.opening().relation() + "!0:GENERAL:Debuff";
		final String feature = component + ":STAT:POWER_ATTACK_SPEED:OWNER";
		require(AcademyKnowledge.validComponent(feature), "exact attack-speed zone component");
		final double candidate = -1.08 * nativeMetrics.get("nativeZoneProjectedSpeedLoss");
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/ZONE_ATTACK_SPEED");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + candidate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		before.requireRestored("ACADEMY_068_ZONE_STAT_BLIND_CLEANUP");
		final var metrics = replay.metrics();
		require(replay.outcome().equals("MEASURED")
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, candidate), 0d) == 1d
			&& Math.abs(metrics.getOrDefault("nativeZoneProjectedSpeedLoss", 0d) + candidate) < .001
			&& metrics.getOrDefault("nativeZoneProjectedAttackSeconds", 0d) > nativeMetrics.get("nativeZoneProjectedAttackSeconds"),
			"frozen attack interval reaches the same tactical model " + metrics);
		final var evidence = AcademyAdaptivePlanner.componentValues(objective, replay);
		require(evidence.getOrDefault(feature, 0d) < 0 || evidence.getOrDefault(component + ":TRIAL:RESIST:OWNER", 0d) == 1,
			"native status result is independent of the forecast " + evidence);
		System.out.println("ACADEMY_068 ZONE_STAT_FORECAST current=" + nativeMetrics.get("nativeZoneCurrentAttackSeconds")
			+ " stock=" + nativeMetrics.get("nativeZoneProjectedAttackSeconds") + " blind=" + metrics.get("nativeZoneProjectedAttackSeconds")
			+ " nativeSpeedDelta=" + evidence.get(feature) + " resisted=" + evidence.get(component + ":TRIAL:RESIST:OWNER"));
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkZoneWalkForecast(String export, Path root, String stock) throws Exception
	{
		final var job = statusJobs(export, "ZONE_HAZARD_FULL").stream().filter(row ->
		{
			final var source = AcademyFixedZone068.source(row.recipe().setup().encounter());
			return row.recipe().leftClasses().length == 3 && source.name().equals("18_25_naia_pillar_red");
		}).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var recipe = job.recipe();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_ZONE_WALK_STOCK_CLEANUP");
		final var stockMetrics = control.metrics();
		require(control.outcome().equals("MEASURED") && stockMetrics.getOrDefault("nativeZoneWalkSpeedLoss", 0d) > 0
			&& stockMetrics.getOrDefault("nativeZoneWalkProjectedSeconds", 0d) > stockMetrics.get("nativeZoneWalkStockSeconds")
			&& stockMetrics.get("nativeZoneWalkExitDelta") == 0, "exact in-zone movement slow reaches the walk planner " + control.outcome() + " " + stockMetrics);
		final String component = control.opening().relation() + "!0:GENERAL:Debuff";
		final String feature = component + ":STAT:MOVE_SPEED:OWNER";
		require(AcademyKnowledge.validComponent(feature), "exact movement-speed zone component");
		final double candidate = -1.08 * stockMetrics.get("nativeZoneWalkSpeedLoss");
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/ZONE_MOVE_SPEED");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + candidate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_ZONE_WALK_BLIND_CLEANUP");
		final var metrics = replay.metrics();
		require(replay.outcome().equals("MEASURED")
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, candidate), 0d) == 1d
			&& Math.abs(metrics.getOrDefault("nativeZoneWalkSpeedLoss", 0d) + candidate) < .001
			&& metrics.getOrDefault("nativeZoneWalkProjectedSeconds", 0d) > stockMetrics.get("nativeZoneWalkProjectedSeconds")
			&& metrics.get("nativeZoneWalkExitDelta") == 0,
			"frozen movement penalty extends in-zone walk budget only " + replay.outcome() + " " + metrics);
		final var evidence = AcademyAdaptivePlanner.componentValues(objective, replay);
		final double nativeChange = evidence.getOrDefault(feature, 0d);
		require(nativeChange < 0 && Math.abs(nativeChange + stockMetrics.get("nativeZoneWalkSpeedLoss")) < .01
			|| evidence.getOrDefault(component + ":TRIAL:RESIST:OWNER", 0d) == 1,
			"native movement slow or resistance is measured independently " + evidence);
		System.out.println("ACADEMY_068 ZONE_WALK_FORECAST distance=" + stockMetrics.get("nativeZoneWalkDistance")
			+ " current=" + stockMetrics.get("nativeZoneWalkStockSeconds") + " stock=" + stockMetrics.get("nativeZoneWalkProjectedSeconds")
			+ " blind=" + metrics.get("nativeZoneWalkProjectedSeconds") + " nativeSpeedDelta=" + evidence.get(feature)
			+ " resisted=" + evidence.get(component + ":TRIAL:RESIST:OWNER"));
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkPlainsRangedForecast(String export, Path root, String stock) throws Exception
	{
		final var crossbows = statusJobs(export, "ZONE_HAZARD_CROSSBOW");
		require(crossbows.size() == 8 && crossbows.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"four exact curse ranks with solo and mixed-party crossbow fixtures");
		final var bow = statusJobs(export, "ZONE_HAZARD_FULL").stream().filter(job ->
		{
			final var object = AcademyObjectivePlan.decode(job.objectiveId());
			return object.first() == 6435 && object.firstRank() == 3 && job.recipe().leftClasses().length == 3;
		}).findFirst().orElseThrow();
		final var crossbow = crossbows.stream().filter(job ->
		{
			final var object = AcademyObjectivePlan.decode(job.objectiveId());
			return object.first() == 6435 && object.firstRank() == 3 && job.recipe().leftClasses().length == 3;
		}).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		int nativeCombat = 0;
		for (var job : List.of(bow, crossbow))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var recipe = job.recipe();
			final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_PLAINS_RANGED_STOCK_CLEANUP");
			final var metrics = control.metrics();
			require(control.outcome().equals("MEASURED") && control.opening() != null,
				"exact native Plains fight " + control.outcome() + " " + metrics);
			final String feature = control.opening().relation() + "!0:GENERAL:DamOverTimePercent:STAT:CRITICAL_DAMAGE:OWNER";
			final var measured = AcademyAdaptivePlanner.componentValues(objective, control);
			require(metrics.getOrDefault("nativePlainsProjectedHit", 0d) > metrics.getOrDefault("nativePlainsCurrentHit", 0d)
				&& metrics.getOrDefault("nativePlainsCriticalRateGain", 0d) > 0 && metrics.getOrDefault("nativePlainsCriticalPowerGain", 0d) > 0
				&& metrics.getOrDefault("nativePlainsSecondActorForecast", -1d) == 0,
				"ranged forecast is conditional on weapon and the active effect is observed once " + control.outcome() + " " + metrics + " " + measured);
			checkPlainsRangedNative(control, measured, feature);
			if (metrics.getOrDefault("nativePlainsShotDamage", 0d) > 0) { nativeCombat++; }
			System.out.println("ACADEMY_068 PLAINS_RANGED_STOCK index=" + job.index() + " current=" + metrics.get("nativePlainsCurrentHit")
				+ " projected=" + metrics.get("nativePlainsProjectedHit") + " active=" + metrics.get("nativePlainsActiveHit")
				+ " nativeHit=" + metrics.get("nativePlainsShotDamage") + " criticalPowerDelta=" + measured.get(feature));
			if (job != crossbow) { continue; }
			final double estimate = metrics.get("nativePlainsCriticalPowerGain") * 1.08;
			final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/PLAINS_CROSSBOW_CRITICAL_POWER");
			final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
				List.of("COMPONENT\t" + feature + "\t" + estimate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
			final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
				recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
			final var blind = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
			baseline.requireRestored("ACADEMY_068_PLAINS_RANGED_BLIND_CLEANUP");
			final var observed = blind.metrics();
			require(blind.outcome().equals("MEASURED") && observed.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, estimate), 0d) == 1
				&& observed.getOrDefault("nativePlainsProjectedHit", 0d) > metrics.get("nativePlainsProjectedHit"),
				"the frozen product changes the forecast while the native active stat remains the same " + blind.outcome() + " " + observed);
			checkPlainsRangedNative(blind, AcademyAdaptivePlanner.componentValues(objective, blind), feature);
			if (metrics.containsKey("nativePlainsActiveHit") && observed.containsKey("nativePlainsActiveHit"))
			{ require(Math.abs(metrics.get("nativePlainsActiveHit") - observed.get("nativePlainsActiveHit")) < .001, "same settled crossbow formula"); }
			if (observed.getOrDefault("nativePlainsShotDamage", 0d) > 0) { nativeCombat++; }
			System.out.println("ACADEMY_068 PLAINS_RANGED_BLIND projected=" + observed.get("nativePlainsProjectedHit")
				+ " active=" + observed.get("nativePlainsActiveHit") + " nativeHit=" + observed.get("nativePlainsShotDamage"));
		}
		require(nativeCombat > 0, "actual native ranged attack after the zone observation");
	}

	private static void checkPlainsRangedNative(AcademyCampaign.Result result, Map<String, Double> measured, String feature)
	{
		final var metrics = result.metrics();
		if (metrics.containsKey("nativePlainsActiveHit"))
		{
			require(metrics.get("nativePlainsActiveHit") > metrics.get("nativePlainsCurrentHit")
				&& metrics.getOrDefault("nativePlainsRemainingCriticalGain", -1d) == 0 && measured.getOrDefault(feature, 0d) > 0,
				"the native buff feeds the active forecast once " + metrics + " " + measured);
			return;
		}
		require(measured.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":TRIAL:RESIST:OWNER") && entry.getValue() > 0
			|| entry.getKey().endsWith(":TRIAL:ZONE_PULSE:OWNER") && entry.getValue() == 0),
			"native resistance or failed pulse explains the absence of an active buff " + measured);
	}

	private static void checkDefinitionSourceBoundary(String export)
	{
		final var expected = Map.of("STOCK_LEGACY_WEARER_LABEL", 10L, "STOCK_LEGACY_WEAPON_LABEL", 30L,
			"STOCK_UNUSED_PASSIVE_PRESENTATION", 26L, "STOCK_FOLK_PRESENTATION", 1L, "STOCK_UNUSED_HEAL_DEFINITION", 3L,
			"STOCK_UNUSED_TARGET_CANCEL_DEFINITION", 1L, "STOCK_UNUSED_AGATHION_COMBAT_RANK", 2L);
		final var rows = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7)).toList();
		final var actual = rows.stream().filter(row -> expected.containsKey(row[5]))
			.collect(java.util.stream.Collectors.groupingBy(row -> row[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(actual.equals(expected), "exact guarded classifications for old descriptions and decorative passives " + actual);
		System.out.println("ACADEMY_068 DEFINITION_SOURCE_BOUNDARY " + actual);
	}

	private static void checkEmptyPassiveSourceAudit(String export)
	{
		final var expected = Map.of("STOCK_EMPTY_PASSIVE_WITHOUT_PRODUCER", 176L, "STOCK_FOLK_SCRIPT_ANIMATION", 2L,
			"STOCK_PACKET_MIRROR_PRESENTATION", 1L, "DEFERRED_BAYLOR_PRESENTATION", 3L);
		final var rows = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7)).toList();
		final var actual = rows.stream().filter(row -> expected.containsKey(row[5]))
			.collect(java.util.stream.Collectors.groupingBy(row -> row[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(actual.equals(expected), "empty passives and exact presentation owners " + actual);
		require(export.contains("\nGAP\t5714\t1\t-1\tIntrinsic\tSTOCK_FIELD_POWDER_KEG\t")
			&& export.contains("\nGAP\t5824\t1\t-1\tIntrinsic\tSTOCK_RAID_PAIR_RECOVERY\t"),
			"native scripted combat has an explicit route");
		System.out.println("ACADEMY_068 EMPTY_PASSIVE_SOURCE_AUDIT " + actual);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkServiceSourceAudit(String export)
	{
		final var expected = Map.of("NON_COMBAT_BOOKMARK_SLOTS", 1L, "NON_COMBAT_BOOKMARK_TRAVEL", 1L,
			"NON_COMBAT_BOOKMARK_PLACEHOLDER", 1L, "NON_COMBAT_INSTANCE_ACCESS_DEFINITION", 11L,
			"STOCK_UNUSED_TEST_DEFINITION", 13L, "STOCK_UNUSED_LEGACY_STATUS", 11L);
		final var rows = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7)).toList();
		final var actual = rows.stream().filter(row -> expected.containsKey(row[5]))
			.collect(java.util.stream.Collectors.groupingBy(row -> row[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(actual.equals(expected), "exact noncombat service and unused test/status ranks " + actual);
		require(rows.stream().anyMatch(row -> row[1].equals("2587") && row[6].equals("TeleportBookmark/Player.setBookmarkSlot"))
			&& rows.stream().anyMatch(row -> row[1].equals("2588") && row[6].equals("RequestTeleportBookMark/Player.teleportBookmarkCondition")),
			"separate native bookmark paths");
		System.out.println("ACADEMY_068 SERVICE_SOURCE_AUDIT " + actual);
	}

	private static void checkIntrinsicSourceAudit(String export)
	{
		final var rows = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7)).toList();
		require(rows.stream().filter(row -> row[5].equals("STOCK_UNISSUED_INTRINSIC_DEFINITION")).count() == 50,
			"STOCK_UNISSUED_INTRINSIC_DEFINITION exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_UNISSUED_PC_CAFE_ENCHANT_RANK")).count() == 5,
			"STOCK_UNISSUED_PC_CAFE_ENCHANT_RANK exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_QUEST_PRESENTATION_INTRINSIC")).count() == 4,
			"STOCK_QUEST_PRESENTATION_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_PACKET_PRESENTATION_INTRINSIC")).count() == 3,
			"STOCK_PACKET_PRESENTATION_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("DEFERRED_EPIC_PRESENTATION_INTRINSIC")).count() == 9,
			"DEFERRED_EPIC_PRESENTATION_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_UNUSED_NPC_INTRINSIC")).count() == 6,
			"STOCK_UNUSED_NPC_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_CLOSED_EVENT_INTRINSIC")).count() == 5,
			"STOCK_CLOSED_EVENT_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_ITEM_PRESENTATION_INTRINSIC")).count() == 40,
			"STOCK_ITEM_PRESENTATION_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_NONCOMBAT_FORM_PRESENTATION")).count() == 1,
			"STOCK_NONCOMBAT_FORM_PRESENTATION exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_NPC_PRESENTATION_INTRINSIC")).count() == 4,
			"STOCK_NPC_PRESENTATION_INTRINSIC exact rank count");
		require(rows.stream().filter(row -> row[5].equals("STOCK_UNISSUED_SACRED_WEAKNESS_RANK")).count() == 3,
			"three unissued ranks separate from active holy resistance");
		require(rows.stream().anyMatch(row -> row[1].equals("5218") && row[5].equals("STOCK_UNREACHABLE_NPC_DISPLAY")),
			"the stock AI cannot reach the shadowed display rank");
		System.out.println("ACADEMY_068 INTRINSIC_SOURCE_AUDIT open=" + rows.stream().filter(row -> row[5].equals("UNRESOLVED")).count());
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkActiveSourceAudit(String export)
	{
		final var expected = Map.of(
			"STOCK_PET_VARIANT_DESCRIPTION", Set.of(4714, 4715, 4716),
			"STOCK_UNUSED_DEATH_PENALTY_LABEL", Set.of(5077),
			"NON_COMBAT_CLAN_GATE_DISPLAY", Set.of(5109),
			"STOCK_EMPTY_FORT_NPC_HEAL_DEFINITION", Set.of(5457),
			"STOCK_UNAVAILABLE_NPC_HEAL_DEFINITION", Set.of(6657),
			"STOCK_UNUSED_PRESENTATION_CAST", Set.of(2611, 2612, 2613, 2614, 5609, 5610, 5611, 5612, 5946, 5947, 5948, 5949, 5954, 22117),
			"STOCK_UNAVAILABLE_PC_CAFE_ENCHANT_DEFINITION", Set.of(9004, 9005, 9006, 9008, 9009));
		final var rows = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7)).toList();
		final var actual = rows.stream().filter(row -> expected.containsKey(row[5]) && row[2].equals("1") && row[4].equals("Intrinsic"))
			.collect(java.util.stream.Collectors.groupingBy(row -> row[5], java.util.TreeMap::new,
				java.util.stream.Collectors.mapping(row -> Integer.valueOf(row[1]), java.util.stream.Collectors.toSet())));
		require(actual.equals(expected), "exact empty and noncombat active source dispositions " + actual);
		require(export.contains("\nGAP\t5759\t1\t-1\tIntrinsic\tSTOCK_LATANA_FIRST_STUN_WINDOW\t"),
			"Latana's opening remains on its native combat route");
		System.out.println("ACADEMY_068 ACTIVE_SOURCE_AUDIT " + actual);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkLegacyItemSourceAudit(String export)
	{
		final var passives = export.lines().filter(row -> row.startsWith("GAP\t") && row.contains("\tSTOCK_UNISSUED_LEGACY_ITEM_PASSIVE\t"))
			.map(row -> row.split("\t", 7)).toList();
		require(passives.size() == 88 && passives.stream().allMatch(row -> row[2].equals("1") && row[4].equals("Intrinsic")
			&& Integer.parseInt(row[1]) >= 22200 && Integer.parseInt(row[1]) < 22400),
			"exact unissued passives, independent of identically numbered NPCs");
		require(export.contains("\nGAP\t22277\t1\t-1\tIntrinsic\tSTOCK_EMPTY_REWARD_BOX_RANK\t")
			&& export.contains("\nGAP\t22254\t1\t-1\tIntrinsic\tSTOCK_UNUSED_LEGACY_ENCHANT_MARKER\t")
			&& export.contains("\nGAP\t22248\t1\t-1\tIntrinsic\tSTOCK_ENCHANT_ITEM_SELECTION\t")
			&& export.contains("\nGAP\t5560\t1\t-1\tAbnormalState\tSTOCK_UNUSED_LEGACY_STATUS\t")
			&& !export.contains("\nGAP\t5559\t"),
			"loaded reward box, unused enchant marker and actual scroll and Physical Pose paths stay distinct");
		System.out.println("ACADEMY_068 LEGACY_ITEM_SOURCE_AUDIT unissuedPassives=" + passives.size());
	}

	private static void checkChamberTreasure(String export) throws Exception
	{
		final var jobs = statusJobs(export, "CHAMBER_TREASURE_PHASE");
		require(jobs.size() == 24 && jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 4
			&& jobs.stream().map(job -> job.recipe().setup().encounter()).distinct().count() == 6,
			"both native branches, three box templates and party sizes 6 through 9");
		require(export.contains("\nGAP\t5758\t1\t-1\tIntrinsic\tSTOCK_TREASURE_PEER_CLOSE\t"),
			"self-finish effect is distinct from a client animation");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : jobs.stream().filter(row ->
		{
			final var stage = AcademyChamberTreasure068.stage(row.recipe().setup().encounter());
			return stage.template() == 127 && stage.explosion() && row.recipe().leftClasses().length == 6
				|| stage.template() == 131 && !stage.explosion() && row.recipe().leftClasses().length == 7;
		}).toList())
		{
			final var stage = AcademyChamberTreasure068.stage(job.recipe().setup().encounter());
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_CHAMBER_TREASURE_CLEANUP");
			require(result.outcome().equals("MEASURED"), "real treasure peer event and native cast " + result.outcome() + " " + result.metrics());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var data = result.metrics();
			require(data.get("nativeChamberTreasureContact") > 0 && data.get("nativeChamberTreasureSpacing") > 0
				&& data.get("nativeChamberTreasureSpacing") < 2000
				&& hasComponentDelta(values, ":ChamberTreasurePhase:INSTANT:CHEST_CLOSED:SOURCE", true)
				&& (stage.explosion() ? data.get("nativeChamberTreasureDamage") > 0 && data.get("nativeChamberTreasureTriggerAlive") == 1
					&& data.get("nativeChamberTreasureBurst") > 0 && data.get("nativeChamberTreasureAffected") >= 2
					: data.get("nativeChamberTreasureDamage") == 0 && data.get("nativeChamberTreasureTriggerAlive") == 0),
				"the native broadcast excludes its source and reaches a second box " + data + " " + values);
			System.out.println("ACADEMY_068 CHAMBER_TREASURE_PHASE template=" + stage.template() + " explosion=" + stage.explosion()
				+ " party=" + job.recipe().leftClasses().length + " " + data + " components=" + values.size());
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkRaidPairRecovery(String export, Path root, String stock) throws Exception
	{
		final var jobs = statusJobs(export, "RAID_PAIR_RECOVERY");
		require(jobs.size() == 8 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 4
			&& jobs.stream().allMatch(job -> job.recipe().setup().pairedRaidRecovery()
				&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())
				&& Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup())), "exact paired raid recovery fixtures");
		require(export.contains("\nGAP\t5824\t1\t-1\tIntrinsic\tSTOCK_RAID_PAIR_RECOVERY\t"), "raid revival has a native owner");
		final var examples = jobs.stream().filter(job -> job.recipe().leftClasses().length == 6).toList();
		final var missed = examples.stream().filter(job -> job.recipe().setup().npcs().getLast().hpPermille()
			== AcademyRaidPairRecovery068.SURVIVOR_HP).findFirst().orElseThrow();
		final var coordinated = examples.stream().filter(job -> job != missed).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var objective = AcademyObjectivePlan.decode(missed.objectiveId());
		final var recovered = AcademyScenario066.runBootstrapped(missed.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_RAID_PAIR_REVIVE_CLEANUP");
		require(recovered.outcome().equals("MEASURED"), "shared native raid recovery " + recovered.outcome() + " " + recovered.metrics());
		final var measured = recovered.metrics();
		final var evidence = AcademyAdaptivePlanner.componentValues(objective, recovered);
		final String delay = recovered.opening().relation() + "!" + AcademyRaidPairRecovery068.DELAY;
		require(measured.get("nativeRaidPairRecoveryMillis") >= 20000 && measured.get("nativeRaidPairSwitchedFocus") == 0
			&& measured.get("nativeRaidPairSecondContact") > 0 && measured.get("nativeRaidPairSurvivorGuard") == 1
			&& measured.get("nativeRaidPairInheritedThreat") == 1
			&& measured.get("nativeRaidPairRestoredHp").equals(measured.get("nativeRaidPairSurvivorHp"))
			&& evidence.getOrDefault(delay, 0d).equals(measured.get("nativeRaidPairRecoveryMillis"))
			&& hasComponentDelta(evidence, ":RaidPairRecovery:INSTANT:DEAD:SOURCE", false),
			"real fall, recovery delay, mirrored HP, protection and transfer " + measured + " " + evidence);
		final double candidate = 19000;
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/RAID_PAIR_RECOVERY");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + delay + "\t" + candidate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var recipe = coordinated.recipe();
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var onTime = AcademyScenario066.runBootstrapped(holdout, AcademyObjectivePlan.decode(coordinated.objectiveId()), 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_RAID_PAIR_FOCUS_CLEANUP");
		final var metrics = onTime.metrics();
		require(onTime.outcome().equals("MEASURED") && metrics.getOrDefault("nativeRaidPairSwitchedFocus", 0d) == 1
			&& metrics.getOrDefault("nativeRaidPairFirstContact", 0d) > 0 && metrics.getOrDefault("nativeRaidPairSecondContact", 0d) > 0
			&& metrics.getOrDefault("nativeRaidPairRecoveryMillis", -1d) == 0 && metrics.getOrDefault("nativeRaidPairForecastDelay", 0d) == candidate
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(delay, candidate), 0d) == 1,
			"policy switches to the survivor within the frozen window " + onTime.outcome() + " " + metrics);
		System.out.println("ACADEMY_068 RAID_PAIR_RECOVERY " + measured + " components=" + evidence.size() + " coordinated=" + metrics);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkChamberSpacing(String export, Path root, String stock) throws Exception
	{
		final var jobs = statusJobs(export, "CHAMBER_TREASURE_SPACING");
		require(jobs.size() == 12 && jobs.stream().allMatch(job -> job.recipe().npcCount() == 3
			&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 4
			&& jobs.stream().map(job -> job.recipe().setup().encounter()).distinct().count() == 3,
			"wounded ordinary parties can plan against two stock blast sources");
		require(statusJobs(export, "CHAMBER_TREASURE_PHASE").size() == 24, "original chamber fixtures remain present");
		final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 6
			&& AcademyChamberTreasure068.stage(row.recipe().setup().encounter()).template() == 127).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var recipe = job.recipe();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_CHAMBER_SPACING_STOCK_CLEANUP");
		final var nativeMetrics = control.metrics();
		require(control.outcome().equals("MEASURED") && nativeMetrics.getOrDefault("nativeChamberSpacingMoved", -1d) == 0
			&& nativeMetrics.get("nativeChamberBlastSources") == 2 && nativeMetrics.get("nativeChamberProtectedHpLoss") > 0,
			"both real peer blasts without safety movement " + control.outcome() + " " + nativeMetrics);
		final var values = AcademyAdaptivePlanner.componentValues(objective, control);
		final String feature = values.keySet().stream().filter(key -> key.contains("@NPC_BURST:")
			&& key.endsWith("!" + AcademyKnowledge.NPC_BURST_FACTOR)).findFirst().orElseThrow();
		final double candidate = 1.08;
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/CHAMBER_SPACING");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + candidate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_CHAMBER_SPACING_BLIND_CLEANUP");
		final var metrics = replay.metrics();
		require(replay.outcome().equals("MEASURED") && metrics.getOrDefault("nativeChamberSpacingMoved", 0d) == 1
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, candidate), 0d) == 1
			&& metrics.get("nativeChamberSpacingForecast") > metrics.get("nativeChamberSpacingPools")
			&& metrics.get("nativeChamberBlastSources") == 2 && metrics.get("nativeChamberProtectedHpLoss") == 0
			&& metrics.get("nativeChamberTreasureDamage") > 0 && metrics.get("nativeChamberTreasureAffected") < nativeMetrics.get("nativeChamberTreasureAffected"),
			"frozen risk makes the wounded actor leave both areas before the same native attack " + replay.outcome() + " " + metrics);
		System.out.println("ACADEMY_068 CHAMBER_TREASURE_SPACING stock=" + nativeMetrics + " component=" + values.get(feature)
			+ " blind=" + metrics);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkPailakaPowderKeg(String export, Path root, String stock) throws Exception
	{
		final var jobs = statusJobs(export, "PAILAKA_POWDER_KEG");
		require(jobs.stream().map(job -> job.recipe().level()).sorted().toList().equals(List.of(61, 62, 63, 64, 65, 66, 67))
			&& jobs.stream().allMatch(job -> job.recipe().leftClasses().length == 1 && job.recipe().npcCount() == 4
				&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())
				&& Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup())), "lawful solo stock powder keg encounters");
		require(export.contains("\nGAP\t5714\t1\t-1\tIntrinsic\tSTOCK_FIELD_POWDER_KEG\t"), "the powder keg owns real field damage");
		final var job = jobs.stream().filter(row -> row.recipe().level() == 64).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var recipe = job.recipe();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_PAILAKA_KEG_STOCK_CLEANUP");
		require(control.outcome().equals("MEASURED"), "native powder keg stock route " + control.outcome() + " " + control.metrics());
		final var components = AcademyAdaptivePlanner.componentValues(objective, control);
		final String feature = components.keySet().stream().filter(key ->
			key.endsWith("!-1:INTRINSIC:PailakaPowderKeg:INSTANT:HP:SECONDARY_ENEMY")).findFirst().orElseThrow();
		final var nativeMetrics = control.metrics();
		require(nativeMetrics.get("nativePailakaKegRecipients") == 2 && nativeMetrics.get("nativePailakaKegThreat") == 2
			&& nativeMetrics.get("nativePailakaKegOutsideHp") == 0 && nativeMetrics.get("nativePailakaKegContact") > 0
			&& nativeMetrics.get("nativePailakaKegInsideHp") >= 1000 && nativeMetrics.get("nativePailakaKegInsideHp") <= 1400
			&& -components.get(feature) == nativeMetrics.get("nativePailakaKegInsideHp"),
			"native blast damages and attracts the nearby pack only " + nativeMetrics + " " + components);
		final double candidate = -1100;
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/PAILAKA_POWDER_KEG");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + candidate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_PAILAKA_KEG_BLIND_CLEANUP");
		final var data = replay.metrics();
		require(replay.outcome().equals("MEASURED") && data.getOrDefault("nativePailakaKegForecast", 0d) == -candidate
			&& data.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, candidate), 0d) == 1
			&& data.getOrDefault("nativePailakaKegRecipients", 0d) == 2 && data.get("nativePailakaKegOutsideHp") == 0,
			"frozen area estimate reaches selection before the native contact " + replay.outcome() + " " + data);
		System.out.println("ACADEMY_068 PAILAKA_POWDER_KEG " + nativeMetrics + " blind=" + data);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkLatanaOpening(String export, Path root, String stock) throws Exception
	{
		final var jobs = statusJobs(export, "PAILAKA_LATANA_OPENING");
		require(jobs.stream().map(job -> job.recipe().level()).sorted().toList().equals(List.of(73, 74, 75, 76, 77))
			&& jobs.stream().allMatch(job -> job.recipe().leftClasses().length == 1
				&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())), "Latana first native attack fixtures");
		require(export.contains("\nGAP\t5759\t1\t-1\tIntrinsic\tSTOCK_LATANA_FIRST_STUN_WINDOW\t")
			&& statusJobs(export, "PAILAKA_DRAGON_ANGER").size() == 10, "first opening and the existing low-HP scene are separate");
		final var job = jobs.stream().filter(row -> row.recipe().level() == 74).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var recipe = job.recipe();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_LATANA_OPENING_STOCK_CLEANUP");
		final var nativeMetrics = control.metrics();
		require(control.outcome().equals("MEASURED") && nativeMetrics.get("nativeLatanaOpeningWindow") >= 9700
			&& nativeMetrics.get("nativeLatanaOpeningReleased") == 1 && nativeMetrics.get("nativeLatanaOpeningDefenseGain") > 0
			&& nativeMetrics.get("nativeLatanaDefenseIssued") < nativeMetrics.get("nativeLatanaOpeningWindow"),
			"the native first Stun runs after release with a real defense already active " + control.outcome() + " " + nativeMetrics);
		final var values = AcademyAdaptivePlanner.componentValues(objective, control);
		final String feature = values.keySet().stream().filter(key -> key.endsWith(":PailakaDragonPhase:INSTANT:OPENING_WINDOW:SOURCE"))
			.findFirst().orElseThrow();
		require(values.get(feature).equals(nativeMetrics.get("nativeLatanaOpeningWindow")), "the timed opening has its own component");
		final double candidate = 9100;
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/LATANA_OPENING");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + candidate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var replay = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_LATANA_OPENING_BLIND_CLEANUP");
		final var metrics = replay.metrics();
		require(replay.outcome().equals("MEASURED") && metrics.getOrDefault("nativeLatanaOpeningForecast", 0d) == candidate
			&& metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, candidate), 0d) == 1
			&& metrics.get("nativeLatanaDefenseIssued") < nativeMetrics.get("nativeLatanaDefenseIssued") - 300
			&& metrics.get("nativeLatanaOpeningWindow") >= 9700 && metrics.get("nativeLatanaOpeningReleased") == 1,
			"frozen estimate changes native preparation while the stock attack timer remains real " + replay.outcome() + " " + metrics);
		System.out.println("ACADEMY_068 LATANA_OPENING stock=" + nativeMetrics + " blind=" + metrics);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkStockDefinitionAudit(String export)
	{
		final var expected = java.util.Map.of("STOCK_UNUSED_EMPTY_DEFINITION", 73L, "STOCK_UNUSED_ABNORMAL_SLOT", 9L,
			"STOCK_FORM_MOTION", 7L, "NON_COMBAT_FISHING_DEFINITION", 4L, "STOCK_UNUSED_LEGACY_INDICATOR", 3L,
			"STOCK_CHEST_LABEL", 16L, "STOCK_UNUSED_ELEMENT_SHARD_RANK", 12L, "STOCK_ADMIN_ELEMENT_SHARD", 6L,
			"STOCK_UNAVAILABLE_EVENT_SOURCE", 1L);
		final var dispositions = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7))
			.filter(fields -> fields.length == 7 && expected.containsKey(fields[5]))
			.collect(java.util.stream.Collectors.groupingBy(fields -> fields[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(dispositions.equals(expected), "exact unused, client and item definition dispositions " + dispositions);
		final var legacy = java.util.Map.of("STOCK_UNUSED_TERRITORY_EVENT_SLOT", 27L, "STOCK_UNUSED_COMBAT_STATUS_DEFINITION", 26L,
			"STOCK_UNUSED_JEWELRY_TRAIT_DEFINITION", 20L, "STOCK_LEGACY_RACE_LABEL", 13L, "STOCK_UNUSED_MANOR_YIELD_TAG", 8L,
			"STOCK_UNUSED_NPC_STAT_LABEL", 2L, "STOCK_UNUSED_CHEERS_PASSIVE", 3L, "NON_COMBAT_UNUSED_PC_CAFE_DEFINITION", 6L);
		final var verified = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7))
			.filter(fields -> fields.length == 7 && legacy.containsKey(fields[5]))
			.collect(java.util.stream.Collectors.groupingBy(fields -> fields[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(verified.equals(legacy), "exact legacy battle, race, event and acquisition disambiguation " + verified);
		final var expectedRaces = AcademyActors.ordinaryTemplates().stream().filter(template -> template.getParameters().getMinionList("Privates")
			.stream().noneMatch(member -> AcademyActors.deferredEpicNpc(member.getId()))).map(template -> "RACE:" + template.getRace())
			.collect(java.util.stream.Collectors.toSet());
		final var selectedRaces = export.lines().filter(line -> line.startsWith("ENCOUNTER_REPRESENTATIVE\tordinary\t"))
			.flatMap(line -> java.util.Arrays.stream(line.split("\t", 5)[4].split(",")))
			.filter(feature -> feature.startsWith("RACE:")).collect(java.util.stream.Collectors.toSet());
		require(!expectedRaces.isEmpty() && selectedRaces.equals(expectedRaces), "the lawful sample covers actual template races " + selectedRaces);
		require(List.of(21172, 22165, 22166, 23183).stream().allMatch(id -> export.lines()
			.anyMatch(line -> line.startsWith("GAP\t" + id + "\t1\t") && line.contains("\tSTOCK_UNAVAILABLE_ITEM_RANK\t"))),
			"item-backed bonuses and energy replenishment lack player-accessible stock carriers");
		require(export.lines().anyMatch(line -> line.startsWith("GAP\t4235\t") && line.contains("\tSTOCK_LOW_HP_SELF_CAST_WINDOW\t"))
			&& export.lines().anyMatch(line -> line.startsWith("GAP\t967\t") && line.contains("\tFORM_BAR_PRESENTATION\t")),
			"the actual cast window and the empty form marker have distinct dispositions");
		require(export.contains("\nBLOCKED_ITEM_TARGET\t17163\t9165\t1\tItemSkills/Skill.getTargetList/NO_TARGET_HANDLER\tSTOCK_UNAVAILABLE_EVENT_SOURCE\n")
			&& export.lines().filter(line -> line.startsWith("ITEM_AUDIT_SOURCE\tADMIN_ELEMENT_SHARD\t")).count() == 6,
			"event and admin sources are registered independently of the trained course");
		System.out.println("ACADEMY_068 STOCK_DEFINITION_AUDIT " + dispositions);
		System.out.println("ACADEMY_068 STOCK_LEGACY_AUDIT " + verified + " races=" + selectedRaces.size());
	}

	private static void checkLegacyMechanismAudit(String export, Path stock) throws IOException
	{
		final var expected = Map.of("STOCK_EMPTY_SCENE_PRESENTATION", 52L, "DEFERRED_TIAT_CAST_PRESENTATION", 1L,
			"DEFERRED_GLAKIAS_SUMMON_MARKER", 1L, "DEFERRED_EPIC_PASSIVE_LABEL", 2L, "DEFERRED_EPIC_STATUS_DEFINITION", 3L,
			"STOCK_BIG_HEAD_PRESENTATION", 8L, "NON_COMBAT_LEGACY_VITALITY_SLOT", 5L, "STOCK_UNUSED_SOUL_STEALTH_STAGE", 3L,
			"STOCK_UNISSUED_WEAPON_TRIGGER_RANK", 5L, "STOCK_CLOSED_SEASONAL_MINIGAME", 4L);
		final var rows = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7)).toList();
		final var observed = rows.stream().filter(row -> expected.containsKey(row[5])).collect(java.util.stream.Collectors.groupingBy(
			row -> row[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(observed.equals(expected), "presentation, retired exact ranks, event and deferred encounters " + observed);
		final String event = Files.readString(stock.resolve("data/scripts/events/SavingSanta/config.xml"));
		require(event.contains("active=\"21 12 2019-11 01 2020\""), "pinned closed Saving Santa calendar");
		final var procs = ItemData.getInstance().getAllWeapons().stream().map(Weapon::getOnCriticalSkillReference)
			.filter(holder -> holder != null && holder.getSkillId() == 3025).map(holder -> holder.getSkillLevel()).toList();
		require(procs.equals(List.of(1, 1)) && export.contains("\nGAP\t3025\t1\t-1\tIntrinsic\tSTOCK_WEAPON_PROC_WITHOUT_CAST_HP_DEBIT\t"),
			"rank one retains its actual two stock critical triggers " + procs);
		require(List.of(25699, 25700, 29190).stream().allMatch(AcademyActors::deferredEpicNpc),
			"epic-only sources are still outside archived native admission");
		System.out.println("ACADEMY_068 LEGACY_MECHANISM_AUDIT " + observed);
	}

	private static void checkEmptyRankAudit(String export)
	{
		final var expected = java.util.Map.of("NON_COMBAT_TRADE_DEFINITION", 5L, "STOCK_ELEMENT_DESCRIPTION_ONLY", 40L,
			"STOCK_TWO_HANDED_DESCRIPTION_ONLY", 5L, "DEFERRED_EPIC_ANIMATION", 5L,
			"NON_COMBAT_EVENT_COUNTER", 5L, "STOCK_EMPTY_CONCENTRATION", 12L,
			"NON_COMBAT_REWARD_PLACE_DEFINITION", 21L, "STOCK_EMPTY_CONTROL_RESISTANCE", 25L);
		final var dispositions = export.lines().filter(line -> line.startsWith("GAP\t")).map(line -> line.split("\t", 7))
			.filter(fields -> fields.length == 7 && expected.containsKey(fields[5]))
			.collect(java.util.stream.Collectors.groupingBy(fields -> fields[5], java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(dispositions.equals(expected), "exact audited empty stock ranks " + dispositions);
		final var absentOrEmpty = java.util.Map.of(6377, "STOCK_UNAVAILABLE_ABNORMAL_SLOT", 6815, "STOCK_UNUSED_NPC_PASSIVE", 6897, "STOCK_UNUSED_NPC_PASSIVE",
			6838, "STOCK_EMPTY_RAID_PASSIVE", 6841, "STOCK_EMPTY_RAID_PASSIVE");
		final var expectedRanks = java.util.Map.of(6377, 10L, 6815, 16L, 6897, 12L, 6838, 1L, 6841, 1L);
		final var excluded = export.lines().filter(row -> row.startsWith("GAP\t")).map(row -> row.split("\t", 7))
			.filter(row -> row.length == 7 && row[5].equals(absentOrEmpty.get(Integer.parseInt(row[1]))))
			.collect(java.util.stream.Collectors.groupingBy(row -> Integer.parseInt(row[1]), java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		require(excluded.equals(expectedRanks), "exact unavailable ranks and dormant raid passives " + excluded);
		require(export.contains("\nITEM_AUDIT_SOURCE\tLEGACY_BEAST_FEED_NO_INITIAL_SPAWN\t6643\t2188\t1\n")
			&& export.contains("\nITEM_AUDIT_SOURCE\tLEGACY_BEAST_FEED_NO_INITIAL_SPAWN\t6644\t2189\t1\n"),
			"separate item audit for legacy listeners with no stocked starting beast");
		require(export.lines().filter(row -> row.startsWith("BLOCKED_PROC_TARGET\t4493\t") && row.endsWith("\tSTOCK_UNAVAILABLE_PARENT")).count() == 12,
			"preserve twelve target diagnostics and classify the missing source separately");
		require(export.contains("GAP\t6835\t1\t-1\tIntrinsic\tSTOCK_RAID_REINFORCEMENT\t"),
			"the real Shadow Summoner reinforcement stays attributed to its active route");
		System.out.println("ACADEMY_068 EMPTY_RANK_AUDIT " + dispositions);
		System.out.println("ACADEMY_068 UNAVAILABLE_NPC_RANK_AUDIT " + excluded);
	}

	private static void checkZoneSupport(String export) throws Exception
	{
		final var full = statusJobs(export, "ZONE_SUPPORT_FULL");
		final var partial = statusJobs(export, "ZONE_SUPPORT_PARTIAL");
		require(full.size() == 50 && partial.size() == 40, "five stock zone support ranks for solo and parties 2–9");
		for (var source : AcademyFixedZone068.SUPPORT)
		{
			require(source.zone() != null && full.stream().filter(job -> job.recipe().setup().encounter().equals(source.encounter(true))).count() == 10
				&& partial.stream().filter(job -> job.recipe().setup().encounter().equals(source.encounter(false))).count() == 8
				&& export.contains("\t" + source.name() + "\t" + source.skill() + "\t" + source.rank() + "\t" + source.effect() + "\t" + source.diseaseNpc()),
				"native static support zone and source " + source);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(4557, 5621, 22300))
		{
			final var job = (id == 5621 ? partial : full).stream().filter(r -> r.recipe().leftClasses().length == 3
				&& AcademyFixedZone068.source(r.recipe().setup().encounter()).skill() == id).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()), "exact fixed support source and rank");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_ZONE_SUPPORT_CLEANUP");
			require(result.outcome().equals("MEASURED"), "stock zone support " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var data = result.metrics();
			final boolean gained = switch (id)
			{
				case 4557 -> data.get("nativeZoneDiseasesBefore") == 2 && data.get("nativeZoneDiseasesAfter") == 0
					&& values.entrySet().stream().anyMatch(e -> e.getKey().endsWith(":DispelBySlot:INSTANT:STATUS_REMOVAL_COUNT:OWNER") && e.getValue() == 2);
				case 5621 -> data.get("nativeHazardRecipients") == 1 && data.get("nativeHazardOutside") == 2
					&& hasComponentDelta(values, ":ManaHeal:INSTANT:MP:OWNER", true);
				default -> data.get("nativeZoneBuffAfterExit") == 1 && hasComponentDelta(values, ":Buff:STAT:MOVE_SPEED:OWNER", true);
			};
			require(gained, "native support output and common consumer " + id + " " + values + " " + data);
			System.out.println("ACADEMY_068 NATIVE_ZONE_SUPPORT rank=" + id + ":" + objective.firstRank()
				+ " zone=" + data.get("nativeHazardZone") + " components=" + values.size() + " actions=" + result.actions().size());
		}
	}

	private static void checkDesertHeat(String export) throws Exception
	{
		require(export.lines().filter(row -> row.startsWith("ITEM_AUDIT_SOURCE\tVITALITY_PROGRESSION\t")).count() == 7
			&& export.lines().filter(row -> row.startsWith("ITEM_AUDIT_SOURCE\tBLOCK_CHECKER\t")).count() == 2
			&& export.contains("\nBLOCKED_ITEM_TARGET\t17163\t9165\t1\t"),
			"noncombat Vitality and Handy routes are explicit while the sprout source needs audit");
		final var baseline = new AcademyActors.WorldBaseline();
		for (String state : List.of("DAY", "REMEDY", "NIGHT"))
		{
			final var jobs = statusJobs(export, "DESERT_HEAT_" + state);
			require(jobs.size() == 18, "exact heat crossings " + state);
			final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 3 && row.recipe().npcCount() == 2).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()) && objective.first() == AcademyFixedZone068.DESERT_HEAT, "exact desert rank and source");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_DESERT_HEAT_CLEANUP");
			require(result.outcome().equals("MEASURED"), "desert heat " + state + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var metrics = result.metrics();
			final boolean passedZone = hasComponentDelta(values, ":EffectZone:TRIAL:ZONE_PULSE:OWNER", true);
			final boolean rejectedCondition = hasComponentDelta(values, ":EffectZone:ADMISSION:ZONE_CONDITION:OWNER", true);
			require(metrics.get("nativeZoneNight") == (state.equals("NIGHT") ? 1d : 0d)
				&& metrics.get("nativeZoneHeatProtection") == (state.equals("REMEDY") ? 1d : 0d)
				&& passedZone == state.equals("DAY") && rejectedCondition != passedZone
				&& (!state.equals("REMEDY") || job.recipe().setup().statuses().getFirst().itemId() == 9702),
				"stock time and purchased remedy use the native admission predicate " + state + " " + values + " " + metrics);
			System.out.println("ACADEMY_068 NATIVE_DESERT_HEAT state=" + state + " admitted=" + passedZone
				+ " components=" + values.size() + " actions=" + result.actions().size());
		}
	}

	private static void checkSwampNpcZone(String export) throws Exception
	{
		final var full = statusJobs(export, "SWAMP_NPC_ZONE_FULL");
		final var partial = statusJobs(export, "SWAMP_NPC_ZONE_PARTIAL");
		require(full.size() == 39 && partial.size() == 15
			&& export.lines().filter(row -> row.startsWith("SWAMP_NPC_ZONE_SOURCE\t")).count() == 26,
			"stock swamp bundle all party shapes and 26 actual sources");
		require(List.of("DAY", "REMEDY", "NIGHT").stream().allMatch(state -> statusJobs(export, "DESERT_HEAT_" + state).size() == 18),
			"previous committed Hellbound sources and stable scenes survive a fresh stock shadow");
		final var baseline = new AcademyActors.WorldBaseline();
		int realFights = 0;
		for (int id : List.of(4644, 4645, 4647))
		{
			final boolean lead = id == 4645;
			final var job = (lead ? partial : full).stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == id
				&& row.recipe().leftClasses().length == (lead ? 3 : 2) && row.recipe().npcCount() == 3).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(objective.matchesFixture(job.recipe()), "exact native swamp NPC bundle and opponent rank");
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_SWAMP_NPC_ZONE_CLEANUP");
			require(result.outcome().equals("MEASURED"), "swamp NPC zone " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var metrics = result.metrics();
			require(metrics.get("nativeSwampExposed") == (lead ? 1d : 3d) && metrics.get("nativeSwampOutside") == (lead ? 2d : 0d)
				&& values.keySet().stream().anyMatch(key -> key.endsWith(":EffectZone:TRIAL:ZONE_PULSE:SOURCE")),
				"shared consumer receives resolved NPC-only zone chance " + id + " " + values + " " + metrics);
			if (metrics.get("nativeSwampBuffRanks") > 0)
			{
				final String stat = id == 4644 ? "POWER_ATTACK_SPEED" : id == 4645 ? "CRITICAL_RATE" : "POWER_ATTACK";
				require(metrics.get("nativeSwampBuffRanks") == 3d && metrics.get("nativeSwampAttackGain") > 0
					&& metrics.get("nativeSwampSpeedGain") > 0 && metrics.get("nativeSwampCriticalGain") > 0
					&& hasComponentDelta(values, ":Buff:STAT:" + stat + ":SOURCE", true),
					"actual native NPC bundle and exact learned stat input " + id + " " + values + " " + metrics);
			}
			if (metrics.get("nativeSwampIncomingHp") > 0 || result.actions().stream().anyMatch(action -> action.hp() > 0)) { realFights++; }
			System.out.println("ACADEMY_068 NATIVE_SWAMP_NPC_ZONE rank=" + id + ":" + objective.firstRank()
				+ " buffs=" + metrics.get("nativeSwampBuffRanks") + " incomingHp=" + metrics.get("nativeSwampIncomingHp")
				+ " components=" + values.size() + " actions=" + result.actions().size());
		}
		require(realFights > 0, "actual native swamp combat");
	}

	private static void checkSepulcherPairedHazards(String export) throws Exception
	{
		final var jobs = statusJobs(export, "SEPULCHER_HAZARD_PAIR");
		require(jobs.size() == 6 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 6
			&& jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& AcademySepulcherHazard068.suppliesPair(), "native overlap geometry and party sizes four through nine");
		final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 6).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_SEPULCHER_PAIRED_CLEANUP");
		final var metrics = result.metrics();
		require(result.outcome().equals("MEASURED") && result.opening() != null, "paired native room " + result.outcome());
		final var atoms = AcademyAdaptivePlanner.componentValues(objective, result);
		require(metrics.getOrDefault("nativeSepulcherHealingTrial", 0d) > 0
			&& metrics.getOrDefault("nativeSepulcherPairDangerMs", 0d) > 0 && metrics.getOrDefault("nativeSepulcherIndependentStop", 0d) == 1
			&& metrics.getOrDefault("nativeSepulcherPairCharmDamage", 0d) > 0
			&& atoms.keySet().stream().anyMatch(key -> key.endsWith(":TRIAL:ZONE_PULSE:OWNER")),
			"two native pulse paths and one actual charm kill with the other hazard still enabled " + result.outcome() + " " + metrics + " " + atoms);
		if (metrics.get("nativeSepulcherHealingActive") == 1)
		{ require(metrics.get("nativeSepulcherHealingScale") < 1, "native recovery suppression stat"); }
		System.out.println("ACADEMY_068 SEPULCHER_PAIRED poisonHp=" + metrics.get("nativeSepulcherPairPoisonHp")
			+ " healingActive=" + metrics.get("nativeSepulcherHealingActive") + " healScale=" + metrics.get("nativeSepulcherHealingScale")
			+ " charmDamage=" + metrics.get("nativeSepulcherPairCharmDamage") + " dangerMs=" + metrics.get("nativeSepulcherPairDangerMs")
			+ " residualPoison=" + metrics.get("nativeSepulcherResidualPoison"));
	}

	private static void checkGraciaFlight(String export, Path root) throws Exception
	{
		final var entries = statusJobs(export, "GRACIA_FLIGHT_ENTRY");
		final var ranks = statusJobs(export, "GRACIA_FLIGHT_RANK");
		final var parties = statusJobs(export, "GRACIA_FLIGHT_PARTY");
		require(entries.size() == 6 && !ranks.isEmpty() && parties.size() == 54
			&& parties.stream().map(job -> job.recipe().setup().encounter() + ":" + job.recipe().leftClasses().length + ":" + job.recipe().npcCount())
				.distinct().count() == 54, "flight forms by legal entrant, exact rank, party and enemy count");
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tGRACIA_FLIGHT_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyGraciaCombat068.SECONDS), Set.of(), Map.of(), Map.of());
		final Path frontier = root.resolve("gracia-frontier.tsv.gz");
		plan.write(frontier);
		final var frozen = AcademyCurriculumObjectives.readFrontier(frontier);
		require(frozen.open().equals(plan.eligible()) && frozen.open().size() == entries.size() + ranks.size() + parties.size(),
			"frozen 55-second Gracia frontier is selectable");
		final var baseline = new AcademyActors.WorldBaseline();
		final var falcon = ranks.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 891).findFirst().orElseThrow();
		final var kamael = entries.stream().filter(job -> job.recipe().setup().encounter().equals("gracia:kamael")).findFirst().orElseThrow();
		final var owl = parties.stream().filter(job -> job.recipe().setup().encounter().equals("gracia:owl")
			&& job.recipe().leftClasses().length == 2 && job.recipe().npcCount() == 2).findFirst().orElseThrow();
		for (var job : List.of(falcon, kamael, owl))
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native Gracia exercise " + objective.id() + " " + result);
			require(job != kamael ? result.atoms().stream().anyMatch(atom -> atom.operation().equals("HP") && atom.after() < atom.before())
				: result.metrics().getOrDefault("nativeFlightSoulDebit", 0d) == 20
					&& result.atoms().stream().anyMatch(atom -> atom.operation().equals("FORM_260") && atom.after() == 1),
				"stock airborne impact or native Final Flying Form activation " + result);
			System.out.println("ACADEMY_068 GRACIA_FLIGHT " + job.recipe().setup().encounter() + " rank=" + objective.first() + ":"
				+ objective.firstRank() + " atoms=" + result.atoms().size());
		}
		baseline.requireRestored("ACADEMY_068_GRACIA_FLIGHT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkFullScopeCourse(String export, Path root) throws Exception
	{
		checkIntrinsicSourceAudit(export);
		require(export.lines().noneMatch(row -> row.startsWith("GAP\t") && row.contains("\tUNRESOLVED\t")),
			"the loaded stock has no unclassified combat handlers");
		require(export.contains("\nSUMMARY\tprofessions\t103\tpairs\t4271\tpve_shapes\t81\tpvp_shapes\t81\t"),
			"the native class and side sizes remain complete");
		final long scenes = export.lines().filter(row -> row.startsWith("SCENE\t")).count();
		final long blind = export.lines().filter(row -> row.startsWith("SCENE\tRAID_TRANSFER_") || row.startsWith("SCENE\tFARM_TRANSFER_"))
			.map(row -> Job.decode(row.split("\t", 3)[2])).filter(job -> job.phase().blind()).count();
		final Path frontier = root.resolve("full-scope-frontier-068.tsv.gz");
		final var expected = sealFullScopeFrontier(export, frontier);
		require(expected.open().size() + blind == scenes, "each scene is a selectable driver or its pinned BLIND holdout");
		requireFullScopeFrontier(expected, frontier);
		System.out.println("ACADEMY_068 FULL_SCOPE_DRY scenes=" + scenes + " jobs=" + expected.open().size() + " independentHoldouts=" + blind);
		checkSepulcherHealingResponse(export);
	}

	private static void checkSepulcherHealingResponse(String export) throws Exception
	{
		final var healing = statusJobs(export, AcademySepulcherHazard068.HEALING_RESPONSE);
		require(healing.size() == 12 && healing.stream().map(candidate -> candidate.recipe().leftClasses().length
			+ ":" + candidate.recipe().npcCount()).distinct().count() == 12, "both exposures in all legal Sepulcher party sizes");
		final var job = healing.stream()
			.filter(candidate -> candidate.recipe().leftClasses().length == 6 && candidate.recipe().npcCount() == 3)
			.findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		final var metrics = result.metrics();
		final double applied = metrics.getOrDefault("nativeSepulcherHealingApplied", -1d);
		final double utility = metrics.getOrDefault("nativeSepulcherHealingUnderExposure", -1d);
		final double scale = metrics.getOrDefault("nativeSepulcherHealingRecipientScale", -1d);
		require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeSepulcherHealingPresence", 0d) == 1
			&& metrics.getOrDefault("nativeSepulcherHealingBefore", 0d) > 0
			&& metrics.getOrDefault("nativeSepulcherHealingPulses", 0d) > 0
			&& (applied == 1 ? utility == 0 && scale == 0 : applied == 0 && utility > 0 && scale > 0)
			&& metrics.getOrDefault("nativeSepulcherHealingAlternateHp", 0d) > 0,
			"native heal authority separates exposure, resistance, applied suppression and recovery of another recipient " + result);
		System.out.println("ACADEMY_068 SEPULCHER_HEALING applied=" + applied + " scale=" + scale + " utility=" + utility
			+ " heals=" + metrics.get("nativeSepulcherHealingAlternateHp") + " resists=" + metrics.get("nativeSepulcherHealingResists"));
		baseline.requireRestored("ACADEMY_068_FULL_SCOPE_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private record FullScopeFrontier(List<String> open, Set<String> fixturePins) { }

	private static FullScopeFrontier sealFullScopeFrontier(String export, Path path) throws java.io.IOException
	{
		final var plan = AcademyCoverage068.adaptivePlan(export, coverageLimits(600), Set.of(), Map.of(), Map.of());
		plan.write(path);
		return new FullScopeFrontier(plan.eligible(), Set.copyOf(plan.fixtures().keySet()));
	}

	private static void requireFullScopeFrontier(FullScopeFrontier expected, Path path) throws java.io.IOException
	{
		final var frozen = AcademyCurriculumObjectives.readFrontier(path);
		require(frozen.open().equals(expected.open()) && frozen.fixtures().keySet().equals(expected.fixturePins()),
			"the full provider frontier and all fixture identities survive sealing and readback");
	}

	private static void checkVenomDisplacement(String export, Path root) throws Exception
	{
		require(export.contains("\nGAP\t4222\t1\t-1\tIntrinsic\tSTOCK_UNREACHABLE_NPC_CALLBACK\t")
			&& export.contains("\nGAP\t3261\t1\t-1\tIntrinsic\tSTOCK_UNAVAILABLE_ITEM_RANK\t9140\n")
			&& export.contains("\nGAP\t5407\t1\t-1\tIntrinsic\tSTOCK_UNAVAILABLE_PRESENTATION_NPC\t")
			&& export.contains("\nGAP\t5408\t1\t-1\tIntrinsic\tSTOCK_UNAVAILABLE_PRESENTATION_NPC\t")
			&& export.contains("\nGAP\t5409\t1\t-1\tIntrinsic\tSTOCK_UNAVAILABLE_PRESENTATION_NPC\t")
			&& export.contains("\nSTOCK_CALLBACK_SOURCE_UNAVAILABLE\t9075\t1\t15507\tSEL_MAHUM_STOVE_18933"),
			"exact unsupported producers remain distinct from reachable script callbacks");
		final var jobs = statusJobs(export, AcademyVenomRaid068.AXIS);
		require(jobs.size() == 8 && jobs.stream().allMatch(job -> AcademyVenomRaid068.exercise(job.recipe().setup())
			&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& jobs.stream().map(job -> job.recipe().setup().npcCast().id() + ":" + job.recipe().leftClasses().length).distinct().count() == 8,
			"the two siege-phase casts by ordinary raid party sizes 6–9");
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\t" + AcademyVenomRaid068.AXIS + "\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyVenomRaid068.SECONDS), Set.of(), Map.of(), Map.of());
		final var frontier = root.resolve("venom-displacement-frontier.tsv.gz");
		plan.write(frontier);
		require(AcademyCurriculumObjectives.readFrontier(frontier).open().equals(plan.eligible()) && plan.eligible().size() == 8,
			"the native raid displacement recipes survive the durable frontier");
		final var baseline = new AcademyActors.WorldBaseline();
		for (var job : jobs.stream().filter(candidate -> candidate.recipe().leftClasses().length == 6).toList())
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeRaidDisplacedPlayers", 0d) == (objective.first() == 4995 ? 1 : 2)
				&& metrics.getOrDefault("nativeRaidDisplacementDistance", 0d) >= 300d
				&& metrics.getOrDefault("nativeRaidDisplacementResponseDamage", 0d) > 0d
				&& AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream().anyMatch(feature -> feature.contains(":DISPLACEMENT_DISTANCE:OWNER")),
				"native displacement, threat loss, party response and committed component eligibility " + result);
			System.out.println("ACADEMY_068 VENOM_DISPLACEMENT rank=" + objective.first() + " moved=" + metrics.get("nativeRaidDisplacedPlayers")
				+ " distance=" + metrics.get("nativeRaidDisplacementDistance") + " handoff=" + metrics.get("nativeRaidDisplacementResponseDamage"));
		}
		baseline.requireRestored("ACADEMY_068_VENOM_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkGraciaControl(String export, Path root) throws Exception
	{
		final var jobs = statusJobs(export, "GRACIA_CONTROL_WINDOW");
		require(jobs.size() == 18 && jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& jobs.stream().map(job -> job.recipe().leftClasses().length + ":" + job.recipe().setup().npcs().getFirst().id())
				.distinct().count() == jobs.size(), "two stock flying targets by all party sizes");
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tGRACIA_CONTROL_WINDOW\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyGraciaCombat068.SECONDS), Set.of(), Map.of(), Map.of());
		final Path frontier = root.resolve("gracia-control-frontier.tsv.gz");
		plan.write(frontier);
		require(AcademyCurriculumObjectives.readFrontier(frontier).open().equals(plan.eligible()) && plan.eligible().size() == jobs.size(),
			"air control fixtures survive frozen frontier readback");
		final var baseline = new AcademyActors.WorldBaseline();
		AcademyCampaign.Result result = null;
		for (var job : jobs.stream().filter(candidate -> candidate.recipe().leftClasses().length == 3).toList())
		{
			result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			if (!result.outcome().equals("UNSUPPORTED_EXACT_AIR_ROOT_RESISTED")) { break; }
		}
		require(result != null, "air control party fixture");
		final var metrics = result.metrics();
		final double window = metrics.getOrDefault("nativeQuietNpcWindowMs", 0d);
		final double during = metrics.getOrDefault("nativeQuietNpcDuringDangerMs", 0d);
		require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeQuietNpcAirTravel", 0d) >= 150
			&& during > 0 && Math.abs(window - during) <= 250
			&& result.atoms().stream().anyMatch(atom -> atom.skillId() == 5793 && atom.operation().equals("NEXT_NATIVE_PHASE_MS")),
			"native aerial maneuver, root, autonomous self cast and danger timing " + result);
		System.out.println("ACADEMY_068 GRACIA_CONTROL travel=" + metrics.get("nativeQuietNpcAirTravel")
			+ " windowMs=" + metrics.get("nativeQuietNpcWindowMs") + " dangerMs=" + metrics.get("nativeQuietNpcBeforeDangerMs")
			+ "->" + metrics.get("nativeQuietNpcDuringDangerMs"));
		baseline.requireRestored("ACADEMY_068_GRACIA_CONTROL_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkGraciaPvp(String export, Path root) throws Exception
	{
		final var jobs = statusJobs(export, AcademyGraciaPvp068.AXIS);
		require(jobs.size() == 81 && jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& jobs.stream().map(job -> job.recipe().leftClasses().length + ":" + job.recipe().rightClasses().length).distinct().count() == 81
			&& jobs.stream().map(job -> job.recipe().setup().encounter()).distinct().count() == 9,
			"81 directed aerial party sizes and all ordered form pairs");
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\t" + AcademyGraciaPvp068.AXIS + "\t"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyGraciaCombat068.SECONDS), Set.of(), Map.of(), Map.of());
		final Path frontier = root.resolve("gracia-pvp-frontier.tsv.gz");
		plan.write(frontier);
		require(AcademyCurriculumObjectives.readFrontier(frontier).open().equals(plan.eligible()) && plan.eligible().size() == jobs.size(),
			"aerial PvP fixture identities survive freeze and readback");
		final var job = jobs.stream().filter(candidate -> candidate.recipe().leftClasses().length == 2
			&& candidate.recipe().rightClasses().length == 1).findFirst().orElseThrow();
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED") && result.metrics().getOrDefault("nativeAirPvpAllies", 0d) == 2
			&& result.metrics().getOrDefault("nativeAirPvpRivals", 0d) == 1
			&& result.metrics().getOrDefault("nativeAirPvpOpponentForm", 0d) == AcademyGraciaCombat068.Form.OWL.id
			&& result.atoms().stream().anyMatch(atom -> (atom.operation().equals("HP") || atom.operation().equals("CP"))
				&& atom.after() < atom.before() && atom.targetId() != atom.ownerId()),
			"mixed airborne parties interact through the stock PvP rules " + result);
		System.out.println("ACADEMY_068 GRACIA_PVP encounter=" + job.recipe().setup().encounter() + " shape=2:1 atoms=" + result.atoms().size());
		baseline.requireRestored("ACADEMY_068_GRACIA_PVP_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkGroundMount(String export, Path root) throws Exception
	{
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tGROUND_MOUNT_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var plan = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(AcademyGroundMount068.SECONDS), Set.of(), Map.of(), Map.of());
		final Path frontier = root.resolve("ground-mount-frontier.tsv.gz");
		plan.write(frontier);
		final var frozen = AcademyCurriculumObjectives.readFrontier(frontier);
		final Set<Integer> controls = Set.of(4422, 4423, 4424, 10307, 10308, 10309, 10310, 10426, 10611, 14819);
		final var jobs = statusJobs(export, "GROUND_MOUNT_COMBAT_APPROACH");
		require(frozen.open().equals(plan.eligible()) && frozen.open().size() == controls.size() * 9 && jobs.size() == frozen.open().size()
			&& jobs.stream().map(job -> job.recipe().setup().petCall().pet().id()).collect(java.util.stream.Collectors.toSet()).equals(controls)
			&& jobs.stream().map(job -> job.recipe().setup().petCall().pet().id() + ":" + job.recipe().leftClasses().length).distinct().count() == jobs.size(),
			"all stock issued ground mount controls by exact party size");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int item : List.of(4422, 10611))
		{
			final var job = jobs.stream().filter(candidate -> candidate.recipe().setup().petCall().pet().id() == item
				&& candidate.recipe().leftClasses().length == (item == 4422 ? 1 : 3)).findFirst().orElseThrow();
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED") && metrics.getOrDefault("nativeMountedTravel", 0d) >= 40
				&& metrics.getOrDefault("nativeDismountedDamage", 0d) > 0 && metrics.getOrDefault("nativeMountedHostileSkillBlocked", 0d) == 1d
				&& metrics.getOrDefault("petCallItem", 0d) == item && metrics.getOrDefault("petCallClanHall", 0d) == job.recipe().setup().petCall().clanHall(),
				"native summon, mount, travel, hostile skill gate and dismounted hit " + result);
			System.out.println("ACADEMY_068 GROUND_MOUNT control=" + item + " party=" + job.recipe().leftClasses().length
				+ " travel=" + metrics.get("nativeMountedTravel") + " damage=" + metrics.get("nativeDismountedDamage"));
		}
		baseline.requireRestored("ACADEMY_068_GROUND_MOUNT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static AcademyCampaign.Result checkQuietField(String export) throws Exception
	{
		final var jobs = statusJobs(export, "NPC_QUIET_FIELD_CAST");
		require(jobs.size() == 18 && jobs.stream().map(job -> job.recipe().setup().npcs().getFirst().id() + ":" + job.recipe().leftClasses().length)
			.distinct().count() == 18 && jobs.stream().allMatch(job -> job.recipe().durationSeconds() == AcademyQuietField068.SECONDS),
			"two ordinary sources by all solo and party sizes");
		final var baseline = new AcademyActors.WorldBaseline();
		AcademyCampaign.Result witness = null;
		for (var job : jobs.stream().filter(job -> job.recipe().leftClasses().length == 3).toList())
		{
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
			witness = result;
			if (!result.outcome().equals("MEASURED")) { continue; }
			final var values = result.metrics();
			require(values.getOrDefault("nativeQuietNpcWindowMs", 0d) > 0
				&& values.getOrDefault("nativeQuietNpcDuringDangerMs", 0d) > values.getOrDefault("nativeQuietNpcBeforeDangerMs", 0d)
				&& result.atoms().stream().anyMatch(atom -> atom.skillId() == AcademyQuietField068.REPTILIKON
					&& atom.operation().equals("NEXT_NATIVE_PHASE_MS") && atom.sourceId() == atom.targetId()),
				"the tactical consumer observed native quiet timing " + values);
			break;
		}
		baseline.requireRestored("ACADEMY_068_QUIET_FIELD_CLEANUP");
		System.out.println("ACADEMY_068 NATIVE_QUIET_FIELD " + (witness == null ? "missing" : witness.outcome() + " " + witness.metrics()));
		return witness;
	}

	private static void checkMasteryEnd(String export, String arena) throws Exception
	{
		final var shock = SkillData.getInstance().getExactSkill(791, 1);
		final int ordinary = AcademyScenario066.endObservationSeconds(shock);
		final int mastery = AcademyScenario066.endObservationSeconds(shock, true);
		final var recipes = statusJobs(export, "END_SCROLL_ACTION").stream()
			.filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == 791).toList();
		require(mastery == ordinary + shock.getAbnormalTime() && !recipes.isEmpty()
			&& recipes.stream().allMatch(job -> job.recipe().durationSeconds() == mastery), "dual duration budget for stock Lightning Shock");
		final var baseline = new AcademyActors.WorldBaseline();
		checkCompoundEnd(arena, true);
		baseline.requireRestored("ACADEMY_068_MASTERY_END_CLEANUP");
		System.out.println("ACADEMY_068 NATIVE_MASTERY_END base=" + ordinary + " mastery=" + mastery);
	}

	private static void checkReceivedCondition(String export) throws Exception
	{
		final String excerpt = export.lines().filter(row -> row.startsWith("SCENE\tRECEIVED_CONDITION_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var pve = statusJobs(excerpt, "RECEIVED_CONDITION_PVE");
		final var pvp = statusJobs(excerpt, "RECEIVED_CONDITION_PVP");
		final var control = statusJobs(excerpt, "RECEIVED_CONDITION_HEAL_CONTROL");
		final var icon = statusJobs(excerpt, "RECEIVED_CONDITION_HEAL_ICON");
		final var expected = Map.of(762, 5561, 785, 5562, 787, 5563, 789, 5564);
		final var cases = pve.stream().map(job -> AcademyObjectivePlan.decode(job.objectiveId())).toList();
		require(pve.size() == 36 && pvp.size() == 16 && control.size() == 8 && icon.size() == 8
			&& cases.stream().map(AcademyObjectivePlan.Objective::first).collect(java.util.stream.Collectors.toSet()).equals(expected.keySet()),
			"exact four knight abilities on private PvE and PvP pressure " + List.of(pve.size(), pvp.size(), control.size(), icon.size()));
		for (var objective : cases)
		{
			final var requested = SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
			final var end = AcademyScenario066.receivedChainEnd(AcademyScenario066.receivedConditionSource(requested));
			require(end != null && end.getId() == expected.get(objective.first()) && end.getLevel() == 3,
				"native rank three unlock for " + objective.first());
		}
		final var compiled = AcademyCoverage068.adaptivePlan(excerpt, coverageLimits(28), Set.of(), Map.of(), Map.of());
		require(compiled.eligible().size() == 68, "pressure fixtures admitted at their native observation budget");
		final var baseline = new AcademyActors.WorldBaseline();
		double reference = 0;
		for (var rows : List.of(control, icon))
		{
			final boolean affected = rows == icon;
			final var job = rows.stream().filter(r -> r.recipe().leftClasses().length == 3).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			try (var scene = AcademyActors.open(job.recipe(), 0, objective.distance(), objective.weaponFamily(), objective.encounter()))
			{
				final var healer = scene.left().getFirst();
				final var patient = scene.left().get(1);
				final var heal = healer.getKnownSkill(objective.first());
				require(heal != null && heal.getLevel() == objective.firstRank(), "exact native Heal");
				AcademyScenario066.applyStatusProgram(scene, job.recipe(), () -> false);
				final double modifier = patient.calcStat(Stat.HEAL_EFFECT, 100d);
				final var seed = patient.getEffectList().getBuffInfoBySkillId(5562);
				require(affected ? patient.isAffectedBySkill(785) && seed != null && seed.getSkill().getLevel() == 3
					&& Math.abs(modifier - 26) < .01 : modifier == 100,
					"native Flame Icon and the terminal Spirit of Phoenix multiply on the exact recipient " + modifier);
				patient.setCurrentHp(.35 * patient.getMaxHp());
				final double power = heal.getEffects(EffectScope.GENERAL).stream().filter(effect -> effect.getName().equals("Heal"))
					.findFirst().orElseThrow().getBaseInstantHeal(patient.getMaxHp());
				final double normal = PhantomSupportEffectAuthority.projectedHealNormal(healer, patient, heal, power);
				final var forecast = PhantomSupportEffectAuthority.estimatePartyHeal(healer, patient, heal, List.of(patient), false, null);
				if (!affected) { reference = normal; }
				else { require(Math.abs(normal / reference - modifier / 100) < .001 && forecast != null && forecast.recovered() < reference,
					"the ordinary party consumer accounts for the native recovery penalty"); }
				final var result = AcademyScenario066.measure(scene, job.recipe(), heal, AcademyScenario066.Target.ALLY, null, () -> false);
				require(result.outcome().equals("MEASURED"), "stock Heal settlement " + result.outcome());
				final var hp = result.atoms().stream().filter(atom -> atom.sourceId() == healer.getObjectId()
					&& atom.targetId() == patient.getObjectId() && atom.handler().equals("Heal") && atom.operation().equals("HP"))
					.findFirst().orElseThrow();
				final double actual = hp.after() - hp.before();
				require(actual > 0 && (Math.abs(actual - normal) < 1 || Math.abs(actual - 3 * normal) < 1),
					"native ally recovery at the modified value " + actual + " predicted=" + normal);
				System.out.println("ACADEMY_068 RECEIVED_CONDITION_HEAL affected=" + affected + " modifier=" + modifier + " normal=" + normal + " actual=" + actual);
			}
			baseline.requireRestored("ACADEMY_068_RECEIVED_CONDITION_CLEANUP");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkReceivedHealEffect(String export) throws Exception
	{
		final var control = statusJobs(export, "RECEIVED_HEAL_CONTROL");
		final var buffed = statusJobs(export, "RECEIVED_HEAL_FLAT");
		require(control.size() == 8 && buffed.size() == 8 && buffed.stream().allMatch(job ->
			AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())
				&& job.recipe().setup().statuses().size() == 1 && job.recipe().setup().statuses().getFirst().id() == 1459),
			"legal recipient modifier crossed with party sizes two through nine");
		final var baseline = new AcademyActors.WorldBaseline();
		double baseForecast = 0;
		for (var cases : List.of(control, buffed))
		{
			final var job = cases.stream().filter(row -> row.recipe().leftClasses().length == 3).findFirst().orElseThrow();
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final boolean modified = cases == buffed;
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter()))
			{
				final var healer = scene.left().getFirst();
				final var patient = scene.left().get(1);
				final var rank = healer.getKnownSkill(objective.first());
				require(rank != null && rank.getLevel() == objective.firstRank() && patient.getParty() == healer.getParty(), "exact Heal and patient");
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final double flat = patient.calcStat(Stat.HEAL_EFFECT, 0);
				require(modified ? patient.isAffectedBySkill(1459) && flat == 1000 : flat == 0, "stock Divine Power receipt");
				patient.setCurrentHp(patient.getMaxHp() * .35);
				final var prediction = PhantomSupportEffectAuthority.estimatePartyHeal(healer, patient, rank, List.of(patient), false, null);
				final int score = PhantomSupportEffectAuthority.partyHealUtility(0, healer, patient, rank, false, null).orElseThrow();
				require(prediction != null && prediction.recovered() > 0 && prediction.score() == score, "party utility consumes native recovery");
				if (!modified) { baseForecast = prediction.recovered(); }
				else { require(prediction.recovered() > baseForecast, "flat modifier changes forecast at the same HP"); }
				final double power = rank.getEffects(EffectScope.GENERAL).stream()
					.filter(effect -> effect.getName().equals("Heal")).findFirst().orElseThrow().getBaseInstantHeal(patient.getMaxHp());
				final double normal = PhantomSupportEffectAuthority.projectedHealNormal(healer, patient, rank, power);
				final double deficit = patient.getMaxRecoverableHp() - patient.getCurrentHp();
				final double critical = Formulas.healCriticalChance(healer, patient, rank);
				if (modified)
				{
					final double expected = (1 - critical) * Math.min(deficit, normal) + critical * Math.min(deficit, 3 * normal);
					require(Math.abs(prediction.recovered() - expected) < 1e-6, "forecast caps each possible native roll");
				}
				final var result = AcademyScenario066.measure(scene, recipe, rank, AcademyScenario066.Target.ALLY, null, () -> false);
				require(result.outcome().equals("MEASURED"), "native Heal " + result.outcome());
				final var hp = result.atoms().stream().filter(atom -> atom.sourceId() == healer.getObjectId()
					&& atom.targetId() == patient.getObjectId() && atom.handler().equals("Heal") && atom.operation().equals("HP")
					&& atom.after() > atom.before()).findFirst().orElseThrow();
				final double actual = hp.after() - hp.before();
				final double available = patient.getMaxRecoverableHp() - hp.before();
				require(Math.abs(actual - Math.min(available, normal)) < 1
					|| Math.abs(actual - Math.min(available, 3 * normal)) < 1,
					"native roll matches the offered heal and cap " + modified + " normal=" + normal + " actual=" + actual + " cap=" + available);
				System.out.println("ACADEMY_068 RECEIVED_HEAL modified=" + modified + " flat=" + flat + " predicted=" + prediction.recovered()
					+ " normal=" + normal + " actual=" + actual + " score=" + score);
			}
			baseline.requireRestored("ACADEMY_068_RECEIVED_HEAL_CLEANUP");
		}
	}

	private static void checkSwampNpcForecast(String export, Path root, String stock) throws Exception
	{
		final var job = statusJobs(export, "SWAMP_NPC_ZONE_PARTIAL").stream()
			.filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == 4647 && row.recipe().leftClasses().length == 3)
			.findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var recipe = job.recipe();
		final var baseline = new AcademyActors.WorldBaseline();
		final var control = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_SWAMP_FORECAST_CONTROL");
		final var stockMetrics = control.metrics();
		require(control.outcome().equals("MEASURED") && stockMetrics.getOrDefault("nativeSwampForecast", 0d) > 1
			&& stockMetrics.getOrDefault("nativeSwampForecastAttack", 0d) > 0 && stockMetrics.getOrDefault("nativeSwampForecastSpeed", 0d) > 0
			&& stockMetrics.getOrDefault("nativeSwampForecastCritical", 0d) > 0 && stockMetrics.get("nativeSwampOutsideForecast") == 1,
			"all three upcoming native swamp buffs inform pressure inside the footprint " + control.outcome() + " " + stockMetrics);
		final String feature = control.opening().relation() + "!0:GENERAL:Buff:STAT:POWER_ATTACK:SOURCE";
		require(AcademyKnowledge.validComponent(feature), "exact component for the native source's Might");
		final double estimate = stockMetrics.get("nativeSwampForecastAttack") * 1.08;
		final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/068/SWAMP_NPC_MIGHT");
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t" + estimate + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var frozen = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(root, body, stock, true), stock);
		final var holdout = new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed() + 10000, recipe.loadout(), recipe.durationSeconds(), true, recipe.fixtureSeed(), recipe.setup());
		final var blind = AcademyScenario066.runBootstrapped(holdout, objective, 0, frozen, () -> false);
		baseline.requireRestored("ACADEMY_068_SWAMP_FORECAST_BLIND");
		final var metrics = blind.metrics();
		require(blind.outcome().equals("MEASURED") && metrics.getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, estimate), 0d) == 1
			&& Math.abs(metrics.getOrDefault("nativeSwampForecastAttack", 0d) - estimate) < .001
			&& metrics.getOrDefault("nativeSwampForecast", 0d) > stockMetrics.get("nativeSwampForecast")
			&& metrics.get("nativeSwampOutsideForecast") == 1, "the BLIND estimate changes the shared pressure calculation " + blind.outcome() + " " + metrics);
		require(List.of(control, blind).stream().anyMatch(result -> result.metrics().getOrDefault("nativeSwampBuffRanks", 0d) == 3
			&& result.metrics().getOrDefault("nativeSwampRemainingForecast", 0d) == 1
			&& AcademyAdaptivePlanner.componentValues(objective, result).getOrDefault(feature, 0d) > 0
			&& (result.metrics().getOrDefault("nativeSwampIncomingHp", 0d) > 0 || result.actions().stream().anyMatch(action -> action.hp() > 0))),
			"real native buff and hit, with no second forecast once the native buffs apply");
		System.out.println("ACADEMY_068 SWAMP_NPC_FORECAST stock=" + stockMetrics.get("nativeSwampForecast")
			+ " blind=" + metrics.get("nativeSwampForecast") + " nativeMight=" + AcademyAdaptivePlanner.componentValues(objective, blind).get(feature)
			+ " controlHit=" + stockMetrics.get("nativeSwampIncomingHp") + " blindHit=" + metrics.get("nativeSwampIncomingHp"));
	}

	private static void checkRaidVictoryZone(String export) throws Exception
	{
		final var jobs = statusJobs(export, "RAID_VICTORY_ZONE");
		require(jobs.size() == 4 && jobs.stream().map(job -> job.recipe().leftClasses().length).sorted().toList().equals(List.of(6, 7, 8, 9)),
			"victory zone is reachable by actual ordinary raid parties 6–9");
		final var zone = AcademyRaidVictoryZone068.stock();
		require(zone != null && !zone.isEnabled(), "stock zone waits for the raid's death transition");
		final var baseline = new AcademyActors.WorldBaseline();
		final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 6).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		require(objective.matchesFixture(job.recipe()) && job.recipe().npcCount() == 5
			&& job.recipe().setup().npcs().getFirst().id() == 25671, "exact raid body and guards");
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_RAID_VICTORY_ZONE_CLEANUP");
		require(result.outcome().equals("MEASURED") && !zone.isEnabled(), "private victory observation " + result.outcome());
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		final var data = result.metrics();
		require(data.get("nativeVictoryZone") == 200105d && data.get("nativeVictoryDefeated") == 25671d
			&& data.get("nativeVictoryGuardCount") == 4d && data.get("nativeVictoryZoneRecipients") >= 1d
			&& data.get("nativeVictoryRaidDamage") > 0
			&& hasComponentDelta(values, ":EffectZone:TRIAL:ZONE_PULSE:OWNER", true)
			&& hasComponentDelta(values, ":Buff:STAT:POWER_ATTACK:OWNER", true)
			&& hasComponentDelta(values, ":Buff:STAT:POWER_ATTACK_SPEED:OWNER", true),
			"real raid damage and native post-defeat buff " + values + " " + data);
		System.out.println("ACADEMY_068 NATIVE_RAID_VICTORY_ZONE recipients=" + data.get("nativeVictoryZoneRecipients")
			+ " guards=" + data.get("nativeVictoryGuardCount") + " raidDamage=" + data.get("nativeVictoryRaidDamage")
			+ " components=" + values.size() + " actions=" + result.actions().size());
	}

	private static void checkNaiaSporeZone(String export) throws Exception
	{
		final var singles = statusJobs(export, "NAIA_SPORE_ZONE_SINGLE");
		final var packs = statusJobs(export, "NAIA_SPORE_ZONE_PACK");
		final var sizes = java.util.stream.IntStream.rangeClosed(2, 9).boxed().toList();
		require(singles.stream().map(job -> job.recipe().leftClasses().length).sorted().toList().equals(sizes)
			&& packs.stream().map(job -> job.recipe().leftClasses().length).sorted().toList().equals(sizes)
			&& java.util.stream.Stream.concat(singles.stream(), packs.stream()).allMatch(row ->
				AcademyObjectivePlan.decode(row.objectiveId()).matchesFixture(row.recipe()) && AcademyNaiaSporeZone068.admits(row.recipe().setup()))
			&& export.contains("\nZONE_DEFEAT_PHASE\t200100\t4148\t12\t25604\t25613\t10\n"),
			"Naia representative spores and poison for parties 2–9");
		final var zone = AcademyNaiaSporeZone068.stock();
		require(zone != null && !zone.isEnabled(), "stock poison waits for Elpy's death");
		final var baseline = new AcademyActors.WorldBaseline();
		final var job = packs.stream().filter(row -> row.recipe().leftClasses().length == 2).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_NAIA_SPORE_ZONE_CLEANUP");
		require(result.outcome().equals("MEASURED") && !zone.isEnabled(), "private spore challenge " + result.outcome());
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		final var data = result.metrics();
		final boolean resisted = hasComponentDelta(values, ":DamOverTime:TRIAL:RESIST:OWNER", true);
		final boolean ticks = data.get("nativeNaiaPoisonDamage") > 0 && hasComponentDelta(values, ":DamOverTime:TICK:HP:OWNER", false);
		require(data.get("nativeNaiaZone") == 200100d && data.get("nativeNaiaElpyDamage") > 0
			&& data.get("nativeNaiaInitialSpores") == 3d && data.get("nativeNaiaExposed") == 2d
			&& data.get("nativeNaiaSporeDamage") > 0 && (ticks || resisted)
			&& hasComponentDelta(values, ":EffectZone:TRIAL:ZONE_PULSE:OWNER", true),
			"real Elpy defeat, poison and spore combat " + values + " " + data);
		System.out.println("ACADEMY_068 NATIVE_NAIA_SPORE_ZONE elpy=" + data.get("nativeNaiaElpyDamage")
			+ " spores=" + data.get("nativeNaiaInitialSpores") + " party=" + data.get("nativeNaiaExposed")
			+ " poison=" + data.get("nativeNaiaPoisonDamage") + " resisted=" + resisted + " sporeDamage=" + data.get("nativeNaiaSporeDamage")
			+ " components=" + values.size());
	}

	private static void checkSepulcherHazards(String export) throws Exception
	{
		final var rooms = org.l2jmobius.gameserver.model.zone.type.FourSepulcherHazards.ROOMS;
		final var sizes = java.util.stream.IntStream.rangeClosed(4, 9).boxed().toList();
		for (var hazard : org.l2jmobius.gameserver.model.zone.type.FourSepulcherHazards.values())
		{
			final var jobs = statusJobs(export, "SEPULCHER_HAZARD_" + hazard.name());
			require(jobs.size() == 12 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().sorted().toList().equals(sizes)
				&& jobs.stream().allMatch(job -> AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())
					&& AcademySepulcherHazard068.source(job.recipe().setup()) == hazard)
				&& jobs.stream().map(job -> AcademySepulcherHazard068.room(hazard, job.recipe().leftClasses().length, job.recipe().npcCount()))
					.collect(java.util.stream.Collectors.toSet()).equals(Set.copyOf(rooms)),
				"exact Four Sepulchers charm, rooms, sizes and representative opponents " + hazard);
			for (String room : rooms)
			{
				final var zone = AcademySepulcherHazard068.stock(hazard, room);
				require(zone != null && !zone.isEnabled() && zone.getChance() == 70, "stock room-four activation " + room + " " + hazard);
			}
		}
		final var job = statusJobs(export, "SEPULCHER_HAZARD_ARMOR").stream()
			.filter(row -> row.recipe().leftClasses().length == 4 && row.recipe().npcCount() == 3).findFirst().orElseThrow();
		final var hazard = AcademySepulcherHazard068.source(job.recipe().setup());
		final var zone = AcademySepulcherHazard068.stock(hazard, AcademySepulcherHazard068.room(hazard, 4, 3));
		final var baseline = new AcademyActors.WorldBaseline();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_SEPULCHER_HAZARD_CLEANUP");
		require(result.outcome().equals("MEASURED") && !zone.isEnabled(), "private room-four charm " + result.outcome());
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		final var data = result.metrics();
		require(data.get("nativeSepulcherWave") == 4d && data.get("nativeSepulcherExposed") == 4d
			&& data.get("nativeSepulcherCharmDestroyed") == 18196d && data.get("nativeSepulcherCharmDamage") > 0
			&& values.keySet().stream().anyMatch(feature -> feature.endsWith(":EffectZone:TRIAL:ZONE_PULSE:OWNER")),
			"native zone trial and disabling the hazard through real charm defeat " + values + " " + data);
		System.out.println("ACADEMY_068 NATIVE_SEPULCHER_HAZARD zone=" + data.get("nativeSepulcherZone")
			+ " party=" + data.get("nativeSepulcherExposed") + " charm=" + data.get("nativeSepulcherCharmDestroyed")
			+ " damage=" + data.get("nativeSepulcherCharmDamage") + " components=" + values);
	}

	private static void checkSilenosSpears(String export) throws Exception
	{
		final var singles = statusJobs(export, "SILENOS_SPEAR_SINGLE");
		final var packs = statusJobs(export, "SILENOS_SPEAR_PACK");
		require(singles.size() == 15 && packs.size() == 15
			&& !export.contains("\nBLOCKED_PROC_TARGET\t8239\t1\t1\tTriggerSkillByDamageDealt\t5760\t1\t")
			&& export.contains("\nSTATUS_ROUTE\t5760\t8-9\tNO_TRANSITION_AFTER_TERMINAL_RANK_7"),
			"three lawful spears, quests levels 73–77, and terminal rank");
		final var stock = SkillData.getInstance();
		for (int stage = 1; stage <= 7; stage++)
		{
			final var charge = stock.getExactSkill(5760, stage);
			require(charge.getAbnormalLevel() == stage + 1 && charge.getTargetType() == TargetType.SELF,
				"exact Silenos charge " + stage);
			final var general = charge.getEffects(org.l2jmobius.gameserver.model.skill.EffectScope.GENERAL);
			final var next = general.stream().flatMap(effect -> effect.getReferencedSkills().stream()).toList();
			require(stage < 7 ? next.size() == 1 && next.getFirst().getSkillId() == 5760 && next.getFirst().getSkillLevel() == stage + 1
				: next.stream().noneMatch(reference -> reference.getSkillId() > 0), "exact next Silenos charge " + stage);
		}
		final var witness = packs.stream().filter(job -> job.recipe().level() == 77
			&& AcademyPailakaSilenos068.spear(job.recipe().setup().encounter()) == 13052).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(witness.objectiveId());
		require(objective.matchesFixture(witness.recipe()) && !objective.matchesEncounter("pailaka-silenos:13053"), "exact spear objective");
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(witness.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_SILENOS_CLEANUP");
		require(result.outcome().equals("MEASURED"), "native Silenos charge and Storm: " + result.outcome() + " " + result.metrics());
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		require(result.metrics().get("nativeSilenosSpear") == 13052d && result.metrics().get("nativeSilenosStageBefore") >= 4d
			&& result.metrics().get("nativeSilenosStageAfter") == 0d
			&& result.metrics().get("nativeSilenosBuffSpeed") > 0 && result.metrics().get("nativeSilenosChargedSpeed") > 0
			&& result.metrics().get("nativeSilenosBasicDamage") > 0
			&& hasComponentDelta(values, ":DispelBySlot:INSTANT:STATUS_REMOVAL_COUNT:OWNER", true)
			&& values.entrySet().stream().anyMatch(e -> e.getKey().contains(":PhysicalDamage:") && e.getKey().contains(":HP:") && e.getValue() < 0),
			"native equipped charge stages, Storm HP and slot debit " + result.metrics() + " " + values);
		System.out.println("ACADEMY_068 NATIVE_SILENOS_SPEAR " + result.metrics() + " components=" + values.size());
	}

	private static void checkAccessoryMasks(String export) throws Exception
	{
		final var jobs = statusJobs(export, "MASK_COMBAT_ACTIVE");
		require(jobs.size() == 28, "fourteen exact equipped sources of seven combat mask ranks in PvE and PvP");
		for (int id : AcademyCoverage068.MASK_COMBAT_RANKS)
		{
			final var variants = jobs.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == id).toList();
			require(variants.size() >= 2 && variants.stream().anyMatch(job -> job.recipe().npcCount() > 0)
				&& variants.stream().anyMatch(job -> job.recipe().rightClasses().length == 1)
				&& !export.contains("\nGAP\t" + id + "\t"), "exact native mask rank " + id);
		}
		require(export.lines().filter(line -> line.startsWith("ITEM_AUDIT_SOURCE\tAUGMENT_PRESENTATION\t")).count() == 39
			&& export.lines().filter(line -> line.startsWith("GAP\t") && line.contains("\tSTOCK_RESOURCE_DISPLAY\t")).count() == 53
			&& export.contains("STOCK_NPC_CAST_UNAVAILABLE\tFourSepulchers/VICTIM_CORE_AI_DISABLED"),
			"verified presentation, resource UI and unavailable NPC source audit");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(8375, 8377, 21200))
		{
			final var job = jobs.stream().filter(row -> AcademyObjectivePlan.decode(row.objectiveId()).first() == id
				&& (row.recipe().rightClasses().length == 1) == (id == 8377)).findFirst().orElseThrow();
			final var goal = AcademyObjectivePlan.decode(job.objectiveId());
			final var rank = SkillData.getInstance().getExactSkill(id, goal.firstRank());
			final var grant = AcademyEquipment066.itemGrant(job.recipe().setup().left().getFirst().gear(), rank);
			require(goal.matchesFixture(job.recipe()) && grant != null, "exact equipped mask source " + id);
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), goal, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_MASK_COMBAT_CLEANUP");
			require(result.outcome().equals("MEASURED"), "native accessory mask " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(goal, result);
			final String origin = ":Item" + grant.piece().id() + ":PROVENANCE:RANK_EQUIPPED:OWNER";
			final boolean observed = switch (id)
			{
				case 8375 -> List.of("PHYSICAL_MP_CONSUME_RATE", "MAGICAL_MP_CONSUME_RATE", "DANCE_MP_CONSUME_RATE").stream()
					.allMatch(stat -> hasComponentDelta(values, ":Buff:STAT:" + stat + ":OWNER", false))
					&& hasComponentDelta(values, ":Buff:STAT:DARK_RES:OWNER", true);
				case 8377 -> hasComponentDelta(values, ":Buff:STAT:DEBUFF_VULN:OWNER", false)
					&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Buff:STAT:MOVE_SPEED:OWNER")
						&& Math.abs(entry.getValue() - 20) < 1e-8);
				default -> hasComponentDelta(values, ":Buff:STAT:MAGIC_ATTACK:OWNER", true)
					&& hasComponentDelta(values, ":Buff:STAT:POWER_ATTACK_SPEED:OWNER", true)
					&& result.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_COST_20977") && atom.before() - atom.after() == 1);
			};
			require(observed && values.keySet().stream().anyMatch(key -> key.endsWith(origin)), "native mask stats and source " + id + " " + values);
			System.out.println("ACADEMY_068 NATIVE_ACCESSORY_MASK rank=" + id + " item=" + grant.piece().id() + " components=" + values.size());
		}
	}

	private static void checkCorrectedMaskSpecifications(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var recovery = statusJobs(export, "ACCESSORY_RECOVERY_ACTIVE").stream().filter(job ->
			AcademyObjectivePlan.decode(job.objectiveId()).first() == 21197 && job.recipe().rightClasses().length == 0).findFirst().orElseThrow();
		final var recoveryGoal = AcademyObjectivePlan.decode(recovery.objectiveId());
		final var recovered = AcademyScenario066.runBootstrapped(recovery.recipe(), recoveryGoal, 0, null, () -> false);
		final var values = AcademyAdaptivePlanner.componentValues(recoveryGoal, recovered);
		require(recovered.outcome().equals("MEASURED") && values.entrySet().stream().anyMatch(entry ->
			entry.getKey().endsWith(":CpHeal:INSTANT:CP:OWNER") && entry.getValue() > 0 && entry.getValue() <= 10000)
			&& recovered.atoms().stream().anyMatch(atom -> atom.operation().equals("ITEM_COST_20976") && atom.before() - atom.after() == 1),
			"flat stock CP restoration capped by recoverable CP with paid cast");
		baseline.requireRestored("ACADEMY_068_CORRECTED_CP_CLEANUP");

		final var loyalty = statusJobs(export, "ACCESSORY_COMBAT_ACTIVE").stream().filter(job ->
			AcademyObjectivePlan.decode(job.objectiveId()).first() == 21198 && job.recipe().rightClasses().length > 0).findFirst().orElseThrow();
		final var goal = AcademyObjectivePlan.decode(loyalty.objectiveId());
		try (var scene = AcademyActors.open(loyalty.recipe(), 0, goal.distance(), goal.weaponFamily(), goal.encounter()))
		{
			final var actor = scene.left().getFirst();
			final var ally = scene.left().get(1);
			final var rank = actor.getKnownSkill(21198);
			require(rank != null && rank.getCastRange() == 600 && rank.getEffectRange() == 600 && rank.getAffectRange() == 1000,
				"stock targeting distances and party radius");
			PlayerNativeWork.run(actor, List.of(ally), "ACADEMY_LOYALTY_RADIUS", () ->
			{
				ally.setXYZ(actor.getX() + 800, actor.getY(), actor.getZ());
				require(rank.getTargetList(actor, false, actor).contains(ally), "party radius admits a recipient past the cast range");
				ally.setXYZ(actor.getX() + 1100, actor.getY(), actor.getZ());
				require(!rank.getTargetList(actor, false, actor).contains(ally), "party radius rejects a recipient beyond the effect");
			});
		}
		baseline.requireRestored("ACADEMY_068_CORRECTED_LOYALTY_CLEANUP");
		System.out.println("ACADEMY_068 NATIVE_MASK_SPECIFICATIONS paidCp=true partyRadius=1000 admitted=800 refused=1100");
	}

	private static void checkNpcActionSeal(String export) throws Exception
	{
		final var raids = java.util.stream.Stream.concat(statusJobs(export, "NPC_ACTION_SEAL_RAID_UNGUARDED").stream(),
			statusJobs(export, "NPC_ACTION_SEAL_RAID_GUARDED").stream()).toList();
		final long heals = export.lines().filter(line -> line.startsWith("SCENE\tNPC_ALLY_HEAL_")).count();
		require(export.contains("\tnpc_ally_heal_seed_rows\t" + heals + "\tnpc_action_seal_seed_rows\t" + raids.size() + "\t"),
			"independent heal and seal counts in coverage summary");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : AcademyNpcScenario068.ACTION_SEAL_RANKS)
		{
			final var jobs = raids.stream().filter(job -> job.recipe().setup().npcCast().id() == id).toList();
			require(jobs.size() >= 4 && jobs.stream().map(job -> job.recipe().leftClasses().length).collect(java.util.stream.Collectors.toSet())
				.equals(Set.of(6, 7, 8, 9)) && jobs.stream().allMatch(job ->
					AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
				&& !export.contains("\nGAP\t" + id + "\t"), "exact ordinary raid seal ranks " + id);
			final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 7).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_NPC_ACTION_SEAL_CLEANUP");
			final var metrics = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean petrify = id == AcademyNpcScenario068.NPC_PETRIFY;
			final boolean settled = petrify ? metrics.getOrDefault("nativeNpcSealPeriodicDamage", -1d) == 0
				&& metrics.getOrDefault("nativeNpcSealHpRegen", -1d) == 0
				&& metrics.getOrDefault("nativeNpcSealManaDamageBlocked", 0d) == 1
				&& metrics.containsKey("nativeNpcSealReleased") && metrics.containsKey("nativeNpcSealBuffRestored")
				&& (hasComponentDelta(values, ":PhysicalDamage:INSTANT:HP:OWNER", false)
					|| hasComponentDelta(values, ":PhysicalDamage:INSTANT:CP:OWNER", false))
				: metrics.getOrDefault("nativeNpcSealPeriodicDamage", -1d) == 40
					&& metrics.getOrDefault("nativeNpcSealManaDamageBlocked", -1d) == 0
					&& !SkillData.getInstance().getExactSkill(id, 1).canBeDispeled();
			require(result.outcome().equals("MEASURED") && settled && metrics.containsKey("nativeNpcSealDisabledActions")
				&& metrics.containsKey("nativeNpcSealBuffRefused")
				&& values.keySet().stream().anyMatch(key -> key.contains(":Petrification:") && key.endsWith(":OWNER")),
				"native seal actions, damage, beneficial admission and consumer " + id + " " + result.outcome() + " " + metrics + " " + values);
			System.out.println("ACADEMY_068 NATIVE_NPC_ACTION_SEAL id=" + id + " seeds=" + jobs.size()
				+ " periodicDamage=" + metrics.get("nativeNpcSealPeriodicDamage") + " released=" + metrics.containsKey("nativeNpcSealReleased")
				+ " components=" + values.size());
		}
	}

	private static void checkNpcCombatWindows(String export) throws Exception
	{
		final var singles = statusJobs(export, "NPC_COMBAT_WINDOW_SINGLE");
		final var packs = statusJobs(export, "NPC_COMBAT_WINDOW_PACK");
		for (int id : AcademyNpcScenario068.COMBAT_WINDOW_RANKS)
		{
			final var jobs = singles.stream().filter(job -> job.recipe().setup().npcCast().id() == id).toList();
			if (id == AcademyNpcScenario068.NPC_FIELD_ROOT && !AcademyActors.combatNpcAvailable(25728))
			{
				require(jobs.isEmpty() && packs.stream().noneMatch(job -> job.recipe().setup().npcCast().id() == id),
					"dormant Death Knight Hold cannot enter the combat frontier");
				continue;
			}
			require(jobs.size() == 9 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 9
				&& packs.stream().filter(job -> job.recipe().setup().npcCast().id() == id).count() == 9
				&& jobs.stream().allMatch(job -> job.recipe().setup().npcCast().rank() == 1
					&& job.recipe().setup().left().stream().allMatch(member ->
						Math.abs(member.level() - job.recipe().setup().npcs().getFirst().level()) <= 2)
					&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
				&& !export.contains("\nGAP\t" + id + "\t"), "exact rank with level-matched solo and mixed party scenes " + id);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5719, 5772))
		{
			final var job = packs.stream().filter(row -> row.recipe().leftClasses().length == 3
				&& row.recipe().setup().npcCast().id() == id).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_NPC_COMBAT_WINDOW_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean witnessed = id == 5719 ? hasComponentDelta(values, ":Buff:STAT:POWER_DEFENCE:SOURCE", false)
					&& hasComponentDelta(values, ":Buff:STAT:MAGIC_DEFENCE:SOURCE", false)
					&& hasComponentDelta(values, ":Buff:STAT:DEFENCE_CRITICAL_RATE:SOURCE", true)
				: hasComponentDelta(values, ":Buff:STAT:FIRE_RES:SOURCE", false)
					&& hasComponentDelta(values, ":Buff:STAT:WATER_RES:SOURCE", true);
			require(result.outcome().equals("MEASURED") && witnessed,
				"native opponent window reaches consumer " + id + " " + result.outcome() + " " + values);
			System.out.println("ACADEMY_068 NATIVE_COMBAT_WINDOW id=" + id + " components=" + values.size());
		}
	}

	private static void checkEscalatingBleed(String export) throws Exception
	{
		require(export.lines().filter(line -> line.startsWith("NPC_ESCALATING_BLEED_LINK\t")).count() == 20
			&& export.contains("\nNPC_ESCALATING_BLEED_LINK\t6816\t14\t6816\t15\tNATURAL_END\n")
			&& export.contains("\nNPC_ESCALATING_BLEED_LINK\t6816\t15\t6816\t15\tNATURAL_END\n")
			&& export.contains("\nNPC_ESCALATING_BLEED_LINK\t6816\t16\t6816\t16\tNATURAL_END\n"),
			"exact stock bleed chain including sustained terminal ranks");
		final var singles = statusJobs(export, "NPC_ESCALATING_BLEED_SINGLE");
		final var packs = statusJobs(export, "NPC_ESCALATING_BLEED_PACK");
		require(export.contains("\nNPC_ESCALATING_BLEED_SOURCE\t6890\t1\t25729\tSTOCK_SOURCE_UNAVAILABLE\n")
			&& java.util.stream.Stream.concat(singles.stream(), packs.stream()).noneMatch(job -> job.recipe().setup().npcCast().id() == 6890),
			"the dormant solo opener cannot enter the ordinary fight frontier");
		final var raids = java.util.stream.Stream.concat(statusJobs(export, "NPC_ESCALATING_BLEED_RAID_GUARDED").stream(),
			statusJobs(export, "NPC_ESCALATING_BLEED_RAID_UNGUARDED").stream()).toList();
		require(raids.size() >= 8 && raids.stream().allMatch(job -> job.recipe().leftClasses().length >= 6
			&& job.recipe().leftClasses().length <= 9 && AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())),
			"bleed sources resolve to ordinary raid parties 6–9");
		final var job = raids.stream().filter(row -> row.recipe().leftClasses().length == 7
			&& row.recipe().setup().npcCast().id() == AcademyNpcScenario068.DRAINING_BLEED).findFirst().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var baseline = new AcademyActors.WorldBaseline();
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		baseline.requireRestored("ACADEMY_068_ESCALATING_BLEED_CLEANUP");
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		require(result.outcome().equals("MEASURED") && hasComponentDelta(values, ":Debuff:STAT:HEAL_EFFECT:OWNER", false)
			&& hasComponentDelta(values, ":CallSkill:TICK:HP_CHILD_6816_1_0:OWNER", false)
			&& hasComponentDelta(values, ":CallSkill:TICK:HP_CHILD_6816_2_0:OWNER", false),
			"heal suppression and two natural bleed transitions reach consumer " + result.outcome() + " " + values);
		System.out.println("ACADEMY_068 ESCALATING_BLEED nativeStages=2 components=" + values.size());
	}

	private static void checkDragonValleyRaidCasts(String export) throws Exception
	{
		require(export.lines().filter(line -> line.startsWith("DRAGON_VALLEY_RAID_RANK\t")).count() == 10
			&& export.contains("\nDRAGON_VALLEY_RAID_RANK\t6824\t1\t25718\n")
			&& export.contains("\nDRAGON_VALLEY_RAID_RANK\t6829\t1\t25720\n")
			&& export.contains("\nDRAGON_VALLEY_RAID_RANK\t6833\t1\t25721\n"),
			"exact ordinary Dragon Valley raid books");
		final var jobs = SkillData.getInstance().getLoadedDefinitions().stream()
			.filter(rank -> AcademyNpcScenario068.DRAGON_VALLEY_RAID_RANKS.contains(rank.getId()))
			.map(rank -> "NPC_DRAGON_VALLEY_RAID_CAST_" + rank.getTargetType()).distinct()
			.flatMap(axis -> statusJobs(export, axis).stream()).toList();
		require(jobs.size() == 36 && jobs.stream().allMatch(job -> job.recipe().leftClasses().length >= 6
			&& job.recipe().leftClasses().length <= 9 && AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
			&& export.contains("\nDRAGON_VALLEY_RAID_RANK\t6839\t2\tNO_CONFIRMED_EXACT_BOOK\n"),
			"stock raid parties 6–9, with unconfirmed rank kept out of scheduling");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(6824, AcademyNpcScenario068.DRAGON_VALLEY_VAMPIRIC_ATTACK))
		{
			final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 7
				&& row.recipe().setup().npcCast().id() == id).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_DRAGON_VALLEY_RAID_CLEANUP");
			require(result.outcome().equals("MEASURED"), "Dragon Valley raid native rank " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final boolean witnessed = id == 6824 ? hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:SECONDARY_ENEMY", false)
				: hasComponentDelta(values, ":HpDrain:INSTANT:HP:OWNER", false)
					&& hasComponentDelta(values, ":HpDrain:INSTANT:HP:SOURCE", true);
			require(witnessed, "native area or drain reaches the consumer " + id + " " + values);
			System.out.println("ACADEMY_068 NATIVE_DRAGON_VALLEY_RAID id=" + id + " components=" + values.size());
		}
	}

	private static void checkNpcMonastery(String export) throws Exception
	{
		final var singles = statusJobs(export, "NPC_MONASTERY_SINGLE");
		final var packs = statusJobs(export, "NPC_MONASTERY_PACK");
		final var skills = SkillData.getInstance();
		for (int id : AcademyNpcScenario068.MONASTERY_RANKS)
		{
			final var jobs = singles.stream().filter(job -> job.recipe().setup().npcCast().id() == id).toList();
			require(jobs.size() == 9 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 9
				&& jobs.stream().allMatch(job -> job.recipe().setup().npcCast().rank() == 1
					&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe()))
				&& !export.contains("\nGAP\t" + id + "\t"), "exact Monastery owner ranks " + id);
		}
		for (int rank = 1; rank <= 3; rank++)
		{
			final var power = skills.getExactSkill(AcademyNpcScenario068.MONASTERY_POWER_UP, rank);
			require(power != null && power.getAbnormalLevel() == rank && AcademyScenario066.nativeStatus(power), "exact power-up rank " + rank);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(AcademyNpcScenario068.MONASTERY_MULTI_SHOT, AcademyNpcScenario068.MONASTERY_POWER_UP))
		{
			final boolean shot = id == AcademyNpcScenario068.MONASTERY_MULTI_SHOT;
			final var job = (shot ? packs : singles).stream().filter(row -> row.recipe().leftClasses().length == 7
				&& row.recipe().setup().npcCast().id() == id).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_MONASTERY_CLEANUP");
			require(result.outcome().equals("MEASURED"), "Monastery native rank " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			if (shot)
			{
				require(values.entrySet().stream().anyMatch(entry -> entry.getKey().contains(":PhysicalDamage:")
					&& entry.getKey().endsWith(":HP:SECONDARY_ENEMY") && entry.getValue() < 0), "native fan damages a secondary enemy " + values);
			}
			else
			{
				require(values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Buff:STAT:PHYSICAL_SKILL_POWER:SOURCE")
					&& Math.abs(entry.getValue() - .1) < 1e-6)
					&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Buff:STAT:POWER_ATTACK:SOURCE")
						&& entry.getValue() > 0), "native pressure boosts both physical attack and skill power " + values);
			}
			System.out.println("ACADEMY_068 NATIVE_MONASTERY id=" + id + " components=" + values.size());
		}
	}

	private static void checkNpcCorpseSummon(String export) throws Exception
	{
		require(export.lines().filter(line -> line.startsWith("NPC_CORPSE_SUMMON_SOURCE\t")).count() == 8
			&& export.contains("\nNPC_CORPSE_SUMMON_SOURCE\t21557\t66\t4672\t1\t21548\n")
			&& !export.contains("\nGAP\t4672\t") && CorpseNecromancy.takesCorpse(29) && !CorpseNecromancy.takesCorpse(30),
			"stock corpse and summons with exact roll boundary");
		final var baseline = new AcademyActors.WorldBaseline();
		for (boolean active : List.of(false, true))
		{
			final var jobs = statusJobs(export, active ? "NPC_CORPSE_SUMMON_ACTIVE" : "NPC_CORPSE_SUMMON_CONTROL");
			require(jobs.size() == 9 && jobs.stream().map(job -> job.recipe().leftClasses().length).distinct().count() == 9
				&& jobs.stream().allMatch(job -> CorpseNecromancy.takesCorpse(AcademyNpcCorpse068.roll(job.recipe().fixtureSeed())) == active
					&& AcademyObjectivePlan.decode(job.objectiveId()).matchesFixture(job.recipe())), "solo and exact party sizes for corpse branches");
			final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == 6).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_CORPSE_SUMMON_CLEANUP");
			final var metrics = result.metrics();
			require(result.outcome().equals("MEASURED"), "corpse summons " + active + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double consumed = active ? 1d : 0d;
			require(metrics.getOrDefault("nativeCorpseSummonKillDamage", 0d) > 0
				&& metrics.getOrDefault("nativeCorpseSummonConsumed", -1d) == consumed
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":ConsumeBody:OBSERVE:CORPSE_CONSUMED:TARGET")
					&& entry.getValue() == consumed), "native corpse change and consumer " + metrics + " " + values);
			if (active)
			{
				final int expected = CorpseNecromancy.minionId(NpcData.getInstance().getTemplate(job.recipe().setup().npcs().getFirst().id()));
				require(metrics.getOrDefault("nativeCorpseSummonNpc", -1d) == expected
					&& metrics.getOrDefault("nativeCorpseSummonEnemy", 0d) == 1d && !result.actions().isEmpty(),
					"stock summoned minion takes the threat target and party responds " + metrics);
			}
			System.out.println("ACADEMY_068 NATIVE_CORPSE_SUMMON active=" + active + " consumed=" + consumed
				+ " npc=" + metrics.getOrDefault("nativeCorpseSummonNpc", 0d) + " actions=" + result.actions().size());
		}
	}

	private static void checkStockItemAudit(String export)
	{
		final var lines = export.lines().filter(line -> line.startsWith("ITEM_AUDIT_SOURCE\t") || line.startsWith("GAP\t")).toList();
		final var gaps = lines.stream().filter(line -> line.startsWith("GAP\t")).toList();
		final var sources = lines.stream().filter(line -> line.startsWith("ITEM_AUDIT_SOURCE\t")).toList();
		for (int rank = 2515; rank <= 2524; rank++)
		{
			final String prefix = "GAP\t" + rank + "\t1\t-1\tIntrinsic\tSTOCK_ENCHANT_SUPPORT_SELECTION\t";
			require(gaps.stream().anyMatch(line -> line.startsWith(prefix)), "registered native enchant-support rank " + rank);
		}
		require(sources.contains("ITEM_AUDIT_SOURCE\tENCHANT_SUPPORT\t12362\t2515\t1")
			&& sources.contains("ITEM_AUDIT_SOURCE\tAGATHION_TRICK\t9607\t5415\t1")
			&& sources.contains("ITEM_AUDIT_SOURCE\tHAIR_ACCESSORY\t9191\t3265\t1")
			&& sources.contains("ITEM_AUDIT_SOURCE\tAUGMENT_PRESENTATION\t14566\t3206\t1")
			&& sources.stream().distinct().count() == sources.size(), "exact deterministic stock item audit sources");
		require(gaps.stream().anyMatch(line -> line.startsWith("GAP\t21190\t1\t-1\tAbnormalState\tUNRESOLVED\t"))
			&& gaps.stream().noneMatch(line -> line.startsWith("GAP\t23153\t"))
			&& gaps.stream().filter(line -> line.contains("\tSTOCK_REWARD_RATE_OPTION\t")).count() == 10
			&& gaps.stream().filter(line -> line.contains("\tSTOCK_FIREWORK_PRESENTATION\t")).count() == 5
			&& sources.contains("ITEM_AUDIT_SOURCE\tREWARD_RATE_OPTION\t24955\t8416\t1")
			&& sources.contains("ITEM_AUDIT_SOURCE\tFIREWORK\t6403\t2023\t1"),
			"open combat ranks, exact reward-only options and native presentation routes");
		System.out.println("ACADEMY_068 STOCK_ITEM_AUDIT sources=" + sources.size()
			+ " enchantRanks=10 agathionSources=" + sources.stream().filter(line -> line.startsWith("ITEM_AUDIT_SOURCE\tAGATHION_TRICK\t")).count());
	}

	private static void checkAgathionOutsider(String export, Path stock) throws Exception
	{
		final String buylist = Files.readString(stock.resolve("data/buylists/0010004.xml"));
		final String prime = Files.readString(stock.resolve("data/PrimeShop.xml"));
		require(!Pattern.compile("<npc(?:\\s|>)", Pattern.CASE_INSENSITIVE).matcher(buylist).find()
			&& !new org.l2jmobius.gameserver.model.buylist.BuyListHolder(10004).isNpcAllowed(30001),
			"retired bracelet merchant list has no permitted NPC");
		final var ids = export.lines().filter(row -> row.startsWith("STOCK_ITEM_SOURCE_UNAVAILABLE\t"))
			.map(row -> Integer.valueOf(row.split("\t", 3)[1])).collect(java.util.stream.Collectors.toSet());
		require(ids.size() == 74 && ids.containsAll(Set.of(9140, 15507)) && java.util.stream.IntStream.rangeClosed(20818, 20841).allMatch(id ->
			ids.contains(id) && buylist.contains("<item id=\"" + id + "\""))
			&& ids.stream().noneMatch(id -> prime.contains("item=\"" + id + "\"")), "exact bracelet, package and drink sources");
		final var itemRef = Pattern.compile("\\b(?:" + ids.stream().sorted().map(String::valueOf)
			.collect(java.util.stream.Collectors.joining("|")) + ")\\b");
		require(export.lines().filter(row -> row.startsWith("SCENE\t") && itemRef.matcher(row).find())
			.map(row -> Job.decode(row.split("\t", 3)[2])).noneMatch(job -> AcademyCoverage068.unavailableStockItem(job) != 0)
			&& export.lines().filter(row -> row.startsWith("DIRECT_ITEM_RANK_SCENE\t"))
				.noneMatch(row -> ids.contains(Integer.parseInt(row.split("\t", 4)[2])))
			&& export.lines().filter(row -> row.startsWith("RETIRED_UNAVAILABLE_STOCK_ITEM_SLOT\t")
				&& row.contains("\tAGATHION_OUTSIDER_")).count() == 38,
			"retired fixtures retain their slots without selecting unavailable gear");
		require(export.contains("\nUNAVAILABLE_ITEM_RANK_SOURCE\t23153\t1\t")
			&& export.contains("\nUNAVAILABLE_ITEM_RANK_SOURCE\t22165\t1\t20954\tEMPTY_COMBAT_DEFINITION\n"),
			"real outsider modifiers and empty replenishment definition retain separate evidence");

		final var job = statusJobs(export, "ORDINARY_ACTION").stream().filter(row -> row.recipe().leftClasses().length == 1
			&& row.recipe().npcCount() == 1 && row.recipe().setup().statuses().isEmpty()).findFirst().orElseThrow();
		final var recipe = job.recipe();
		final var actor = recipe.setup().left().getFirst();
		final var baseline = new AcademyActors.WorldBaseline();
		final String prefix = "SCENE\tORDINARY_ACTION\t";
		final var archivedRows = new StringBuilder();
		final var bracelet = new Gear(List.of(new Piece(20819, 0)), List.of(), Shot.NONE, 0);
		final var supplies = new Gear(List.of(), List.of(new Supply(20955, 1)), Shot.NONE, 0);
		final var status = new Status(0, 0, 22168, 1, false, false, 20992);
		final var restricted = List.of(
			new AcademyScenarioSpec(List.of(new Actor(actor.level(), actor.loadout(), bracelet)), List.of(), recipe.setup().npcs(), "ordinary", List.of()),
			new AcademyScenarioSpec(List.of(new Actor(actor.level(), actor.loadout(), supplies)), List.of(), recipe.setup().npcs(), "ordinary", List.of()),
			new AcademyScenarioSpec(List.of(actor), List.of(), recipe.setup().npcs(), "ordinary", List.of(status)));
		for (var setup : restricted)
		{
			final var archived = new Recipe(recipe.arena(), recipe.leftClasses(), new int[0], recipe.level(), 1, recipe.seed(),
				recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(), setup);
			final var extracted = new Job(job.index(), job.stratum(), job.round(), job.baseline(), archived, job.phase(), job.objectiveId());
			final int item = AcademyCoverage068.unavailableStockItem(extracted);
			require(item != 0, "equipment, inventory source or scripted use detected");
			archivedRows.append(prefix).append(extracted.encode()).append('\n');
			try (var unexpected = AcademyActors.open(archived, 0, AcademyNpcScenario068.OPENING_DISTANCE, null, "ordinary"))
			{ throw new AssertionError("unavailable item reached actor creation " + item); }
			catch (AcademyActors.Unsupported refused)
			{ require(refused.getMessage().equals("EXACT_STOCK_ITEM_SOURCE_UNAVAILABLE:" + item), "native veto before actor creation"); }
			baseline.requireRestored("ACADEMY_068_STOCK_ITEM_SOURCE_REFUSAL");
		}
		final int level = recipe.level();
		final String directId = AcademyObjectivePlan.id("n-1", recipe.leftClasses()[0], level, level, 22165, 1, 22165, 1,
			AcademyNpcScenario068.OPENING_DISTANCE, WeaponType.SWORD) + "@o11+20954";
		final var direct = new Job(job.index(), job.stratum(), job.round(), false, recipe, job.phase(), directId);
		require(AcademyCoverage068.unavailableStockItem(direct) == 20954
			&& AcademyScenario066.runBootstrapped(recipe, AcademyObjectivePlan.decode(directId), 0, null, () -> false).outcome()
				.equals("UNSUPPORTED_EXACT_STOCK_ITEM_SOURCE_UNAVAILABLE"), "direct use is refused by native dispatch");
		baseline.requireRestored("ACADEMY_068_STOCK_DIRECT_ITEM_SOURCE_REFUSAL");
		final var current = AcademyCoverage068.adaptivePlan(prefix + job.encode(), coverageLimits(), Set.of(), Map.of(), Map.of());
		final var mixed = AcademyCoverage068.adaptivePlan(archivedRows.append(prefix).append(direct.encode()).append('\n')
			.append(prefix).append(job.encode()).toString(), coverageLimits(), Set.of(), Map.of(), Map.of());
		require(!current.fixtures().isEmpty() && current.eligible().equals(mixed.eligible())
			&& current.fixtures().keySet().equals(mixed.fixtures().keySet()), "archived gear and item objectives cannot capture a legal slot");
		System.out.println("ACADEMY_068 UNAVAILABLE_STOCK_ITEMS templates=" + ids.size() + " archivedRefusals=4");
	}

	private static void checkRestoredAgathionBuffs(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRESTORED_AGATHION_BUFF_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var pve = statusJobs(excerpt, "RESTORED_AGATHION_BUFF_PVE");
		final var pvp = statusJobs(excerpt, "RESTORED_AGATHION_BUFF_PVP");
		final var ranks = pve.stream().map(job -> AcademyObjectivePlan.decode(job.objectiveId()).first())
			.collect(java.util.stream.Collectors.toSet());
		require(ranks.size() == 11 && pve.size() == 13 && pve.size() == pvp.size() && pvp.stream()
			.map(job -> AcademyObjectivePlan.decode(job.objectiveId()).first()).collect(java.util.stream.Collectors.toSet()).equals(ranks),
			"every restored native buff and compatible bracelet is represented in both domains");
		require(export.lines().noneMatch(line -> line.startsWith("GAP\t") && ranks.contains(Integer.parseInt(line.split("\t", 3)[1]))),
			"no unimplemented abnormal slot remains for the restored ranks");

		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(23217, 23219, 23221))
		{
			final var job = (id == 23219 ? pvp : pve).stream()
				.filter(candidate -> AcademyObjectivePlan.decode(candidate.objectiveId()).first() == id).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var recipe = job.recipe();
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), recipe.loadout()))
			{
				final var owner = scene.left().getFirst();
				final var buff = owner.getKnownSkill(id);
				final var summon = recipe.setup().statuses().getFirst();
				require(buff != null && buff.getLevel() == 1 && buff.requiredAgathionId() == summon.agathionId()
					&& owner.getAgathionId() == 0 && !buff.checkCondition(owner, owner, false, false),
					"exact bracelet grants a rank whose native activation requires its agathion");
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				require(owner.getAgathionId() == summon.agathionId() && buff.checkCondition(owner, owner, false, false),
					"native summon satisfies the buff condition");
				final var strike = owner.getKnownSkill(3);
				require(strike != null && owner.getStat().getMpConsume(strike) > 0, "lawful physical skill consumes MP");
				final int stockMp = owner.getStat().getMpConsume(strike);
				final var resist = java.util.stream.IntStream.range(0, 6).map(element -> owner.getDefenseElementValue((byte) element)).toArray();
				final double attackSpeed = owner.getPAtkSpd();
				final var result = AcademyScenario066.measure(scene, recipe, buff, AcademyScenario066.Target.SELF, null, () -> false);
				final var active = owner.getEffectList().getBuffInfoBySkillId(id);
				require(result.outcome().equals("MEASURED") && active != null && active.getSkill() == buff && active.getEffector() == owner
					&& result.opening().relation().contains(":AGATHION:" + summon.agathionId() + "@"),
					"native bracelet buff and exact component context " + id + " " + result.outcome()
						+ " active=" + (active != null) + " dead=" + owner.isDead() + " relation=" + result.opening().relation()
						+ " atoms=" + result.atoms().stream().map(atom -> atom.phase() + "/" + atom.operation() + "/" + atom.after()).toList());
				final var values = AcademyAdaptivePlanner.componentValues(objective, result);
				if (id == 23217)
				{
					require(values.entrySet().stream().anyMatch(row -> row.getKey().endsWith(":Buff:ABSORB:HP:OWNER") && row.getValue() > 0),
						"Granny Tiger recovers HP after an actual melee attack " + values);
				}
				else
				{
					require(owner.getPAtkSpd() > attackSpeed && values.keySet().stream().anyMatch(key -> key.endsWith(":Buff:STAT:POWER_ATTACK_SPEED:OWNER")),
						"native attack-speed increase is visible to the component reader " + values);
					if (id == 23219)
					{
						require(java.util.stream.IntStream.range(0, 6).allMatch(element -> owner.getDefenseElementValue((byte) element) == resist[element] + 10),
							"Fairy's Blessing grants 10 defense for each element");
					}
					else
					{
						final int actual = owner.getStat().getMpConsume(strike);
						final var cast = AcademyScenario066.measure(scene, recipe, strike, AcademyScenario066.Target.ENEMY, null, () -> false);
						final double paid = cast.atoms().stream().filter(atom -> atom.phase().equals("DEBIT") && atom.operation().equals("MP_COST"))
							.mapToDouble(atom -> atom.before() - atom.after()).sum();
						require(actual < stockMp && cast.outcome().equals("MEASURED") && paid == actual + owner.getStat().getMpInitialConsume(strike),
							"Joy of Cheering reduces actual native MP payment " + stockMp + " -> " + actual + " paid=" + paid);
					}
				}
				System.out.println("ACADEMY_068 RESTORED_AGATHION_BUFF skill=" + id + " components=" + values.size());
			}
			baseline.requireRestored("ACADEMY_068_RESTORED_AGATHION_CLEANUP");
		}
		System.out.println("ACADEMY_068 RESTORED_AGATHION_PLAN ranks=" + ranks.size() + " pve=" + pve.size() + " pvp=" + pvp.size());
	}

	private static void checkRestoredControlChains(String export) throws Exception
	{
		final var excerpt = export.lines().filter(line -> line.startsWith("SCENE\tRESTORED_NPC_CONTROL_CHAIN_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var singles = statusJobs(excerpt, "RESTORED_NPC_CONTROL_CHAIN_SINGLE");
		final var packs = statusJobs(excerpt, "RESTORED_NPC_CONTROL_CHAIN_PACK");
		final var coverage = java.util.stream.Stream.concat(singles.stream(), packs.stream()).toList();
		require(!singles.isEmpty() && !packs.isEmpty(), "restored controls get solo and party recipes");
		require(coverage.stream().allMatch(job ->
		{
			final var cast = job.recipe().setup().npcCast();
			final var npc = job.recipe().setup().npcs().get(cast.source());
			final var template = NpcData.getInstance().getTemplate(npc.id());
			final var rank = template.getSkills().get(cast.id());
			return rank.getLevel() == cast.rank() && template.getLevel() == npc.level()
				&& cast.id() != AcademyNpcScenario068.POISON_PARALYSIS && !AcademyActors.epicMonsterForm(npc.id());
		}), "restored controls use exact stock books and levels");
		require(export.lines().anyMatch(line -> line.startsWith("NPC_CONTROL_CHAIN\t5706\t1\t5707\t1\tEND\t"))
			&& export.lines().noneMatch(line -> line.matches("NPC_THREAT_ONLY_PLACEHOLDER\\t(5706|5707|6167|6677|6678)\\t.*")),
			"natural end links exact child and retires restored placeholders");

		for (int id : List.of(AcademyNpcScenario068.PAILAKA_POISON, AcademyNpcScenario068.HOLD,
			AcademyNpcScenario068.HOLD_CANCEL, AcademyNpcScenario068.AURA_SHOCK))
		{
			final var job = (id == AcademyNpcScenario068.AURA_SHOCK ? packs : singles).stream()
				.filter(candidate -> candidate.recipe().setup().npcCast().id() == id
					&& candidate.recipe().leftClasses().length == (id == AcademyNpcScenario068.AURA_SHOCK ? 3 : 1))
				.findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var baseline = new AcademyActors.WorldBaseline();
			var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_RESTORED_CONTROLS_CLEANUP");
			for (int attempt = 1; id == AcademyNpcScenario068.PAILAKA_POISON && attempt < 5
				&& !result.metrics().containsKey("nativeNpcPoisonParalysis")
				&& result.atoms().stream().anyMatch(a -> a.phase().equals("TRIAL") && a.operation().equals("RESIST") && a.after() == 1);
				attempt++)
			{
				result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_RESTORED_CONTROLS_CLEANUP");
			}
			require(result.outcome().equals("MEASURED"), "native NPC control " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			switch (id)
			{
				case AcademyNpcScenario068.PAILAKA_POISON ->
					require(result.metrics().containsKey("nativeNpcPoisonParalysis")
						&& result.atoms().stream().anyMatch(a -> a.operation().equals("STATUS_EXPIRED"))
						&& values.keySet().stream().anyMatch(key -> key.contains(":DamOverTime:TICK:HP:"))
						&& values.keySet().stream().anyMatch(key -> key.contains(":END:CallSkill:") && key.contains("STATUS_CHILD_5707_1_")),
						"periodic HP and natural paralysis reach the component consumer " + result.metrics() + " " + values);
				case AcademyNpcScenario068.HOLD ->
					require(result.metrics().containsKey("nativeNpcHeldMovementOnly"), "Hold disables movement through native Root");
				case AcademyNpcScenario068.HOLD_CANCEL ->
					require(result.metrics().containsKey("nativeNpcHoldMovementRestored")
						&& values.keySet().stream().anyMatch(key -> key.contains(":DispelBySlot:") && key.contains("REMOVED_EXACT_6677_1")),
						"Hold Cancel removes the exact ROOT_MAGICALLY status and releases movement " + values);
				case AcademyNpcScenario068.AURA_SHOCK ->
					require(result.atoms().stream().filter(a -> a.handler().equals("PhysicalDamage") && a.operation().equals("HP")
						&& a.before() > a.after()).map(a -> a.targetId()).distinct().count() >= 2
						&& values.keySet().stream().anyMatch(key -> key.contains(":PhysicalDamage:INSTANT:HP:")),
						"area Shock damages multiple real recipients with a measured component");
			}
			System.out.println("ACADEMY_068 RESTORED_CONTROL_NATIVE skill=" + id + " atoms=" + result.atoms().size() + " components=" + values.size());
		}
		System.out.println("ACADEMY_068 RESTORED_CONTROL_PLAN solo_or_single=" + singles.size() + " pack=" + packs.size());
	}

	private static void checkRestoredNpcControl(String export) throws Exception
	{
		final var single = statusJobs(export, "RESTORED_NPC_CONTROL_SINGLE");
		final var pack = statusJobs(export, "RESTORED_NPC_CONTROL_PACK");
		final var blue = statusJobs(export, "RESTORED_NPC_CONTROL_BLUE");
		final var red = statusJobs(export, "RESTORED_NPC_CONTROL_RED");
		final var raid = statusJobs(export, "RESTORED_NPC_CONTROL_RAID_UNGUARDED");
		require(single.size() == 18 && pack.size() == 18 && blue.size() == 2 && red.size() == 2 && raid.size() == 4
			&& statusJobs(export, "RESTORED_NPC_CONTROL_RAID_GUARDED").isEmpty(), "restored NPC control domains");
		for (var jobs : List.of(single, pack, blue, red, raid))
		{
			require(jobs.stream().allMatch(job ->
			{
				final var setup = job.recipe().setup();
				final var cast = setup.npcCast();
				final var npc = NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
				return cast.recipient() == 0 && npc.getSkills().get(cast.id()) == SkillData.getInstance().getExactSkill(cast.id(), cast.rank())
					&& (cast.id() == 5905 && cast.rank() == 1 || cast.id() == 6168 && cast.rank() == 9 && jobs != raid)
					&& (jobs != raid || job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY);
			}), "stock NPC rank, observation target and raid party size");
		}
		require(List.of(5905, 6168).stream().noneMatch(id -> export.contains("\nNPC_THREAT_ONLY_PLACEHOLDER\t" + id + "\t")),
			"restored ranks have combat handlers");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5905, 6168))
		{
			final boolean silence = id == 5905;
			final var sources = (silence ? raid : single).stream().filter(row -> row.recipe().setup().npcCast().id() == id).toList();
			boolean witnessed = false;
			for (int attempt = 0; attempt < 4 && !witnessed; attempt++)
			{
				final var job = sources.get(attempt);
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_RESTORED_NPC_CONTROL_CLEANUP");
				if (result.outcome().equals("UNSUPPORTED_EXACT_NPC_CAST_WITHOUT_SETTLEMENT"))
				{
					System.out.println("ACADEMY_068 NATIVE_RESTORED_NPC_CONTROL_UNSETTLED id=" + id + " npc="
						+ job.recipe().setup().npcs().getFirst().id());
					continue;
				}
				require(result.outcome().equals("MEASURED") && result.opening() != null, "native NPC control " + id + " " + result.outcome());
				final var metrics = result.metrics();
				final var values = AcademyAdaptivePlanner.componentValues(objective, result);
				final double damage = metrics.getOrDefault("nativeNpcHpDamage", 0d) + metrics.getOrDefault("nativeNpcCpDamage", 0d);
				final double silenced = metrics.getOrDefault("nativeNpcDualMuteRecipients", 0d);
				final double fallback = metrics.getOrDefault("nativeNpcAttacksWhileMuted", 0d);
				final double stunned = metrics.getOrDefault("nativeNpcShockDisabledActions", 0d);
				witnessed = silence ? silenced >= 2 && fallback > 0 && List.of("Mute", "PhysicalMute").stream().allMatch(handler ->
					values.keySet().stream().anyMatch(key -> key.contains(":" + handler + ":ATTACH:STATUS:")))
					: stunned == 1 && damage > 0 && values.keySet().stream().anyMatch(key -> key.contains(":Stun:ATTACH:STATUS:"));
				System.out.println("ACADEMY_068 NATIVE_RESTORED_NPC_CONTROL id=" + id + " party=" + job.recipe().leftClasses().length
					+ " damage=" + damage + " dualMute=" + silenced + " basicAttacksWhileMuted=" + fallback + " stunned=" + stunned
					+ " witnessed=" + witnessed);
			}
			require(witnessed, "actual NPC control and lawful combat response " + id);
		}
	}

	private static void checkUndyingPressure(String export) throws Exception
	{
		final var single = statusJobs(export, "NPC_UNDYING_PRESSURE_SINGLE");
		final var pack = statusJobs(export, "NPC_UNDYING_PRESSURE_PACK");
		final var blue = statusJobs(export, "NPC_UNDYING_PRESSURE_BLUE");
		final var red = statusJobs(export, "NPC_UNDYING_PRESSURE_RED");
		final var raid = statusJobs(export, "NPC_UNDYING_PRESSURE_RAID_UNGUARDED");
		final var guarded = statusJobs(export, "NPC_UNDYING_PRESSURE_RAID_GUARDED");
		require(single.size() == 36 && pack.size() == 36 && blue.size() == 4 && red.size() == 4 && raid.size() == 8
			&& guarded.isEmpty(), "representative Undying control domains");
		for (var jobs : List.of(single, pack, blue, red, raid))
		{
			require(jobs.stream().allMatch(job ->
			{
				final var setup = job.recipe().setup();
				final var cast = setup.npcCast();
				final var npc = NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
				return cast.recipient() == 0 && npc.getSkills().get(cast.id()) == SkillData.getInstance().getExactSkill(cast.id(), cast.rank())
					&& (jobs != raid || job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY);
			}), "native Undying control rank and source");
		}
		final var domain = single.stream().map(job -> job.recipe().setup().npcCast()).map(cast -> cast.id() + ":" + cast.rank())
			.collect(java.util.stream.Collectors.toSet());
		require(domain.equals(Set.of("5889:1", "5890:1", "5890:3", "5891:1")), "observed stock-book ranks " + domain);
		require(export.contains("\nNPC_THREAT_ONLY_PLACEHOLDER\t") && List.of(5889, 5890, 5891).stream().noneMatch(id ->
			export.contains("\nNPC_THREAT_ONLY_PLACEHOLDER\t" + id + "\t")), "unresolved native placeholder classification");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5889, 5890))
		{
			final boolean mass = id == 5890;
			final var job = pack.stream().filter(row -> row.recipe().leftClasses().length == (mass ? 3 : 1)
				&& row.recipe().setup().npcCast().id() == id && row.recipe().setup().npcCast().rank() == 1).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			boolean witnessed = false;
			for (int attempt = 0; attempt < 4 && !witnessed; attempt++)
			{
				final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_UNDYING_PRESSURE_CLEANUP");
				require(result.outcome().equals("MEASURED") && result.opening() != null, "native Shackle " + id + " " + result.outcome());
				final var metrics = result.metrics();
				final var values = AcademyAdaptivePlanner.componentValues(objective, result);
				final double controlled = metrics.getOrDefault("nativeNpcControlRecipients", 0d);
				final double damage = metrics.getOrDefault("nativeNpcHpDamage", 0d) + metrics.getOrDefault("nativeNpcCpDamage", 0d);
				witnessed = controlled >= (mass ? 2 : 1) && damage > 0 && metrics.getOrDefault("nativeNpcRetargetRefused", 0d) == 1
					&& metrics.getOrDefault("nativeNpcStaleTargetLocks", -1d) == 0
					&& values.entrySet().stream().anyMatch(value -> value.getKey().endsWith(":TargetMe:ATTACH:FORCED_TARGET:OWNER") && value.getValue() == 1d)
					&& (!mass || values.entrySet().stream().anyMatch(value -> value.getKey().endsWith(":TargetMe:ATTACH:FORCED_TARGET:SECONDARY_ENEMY")
						&& value.getValue() > 0));
				System.out.println("ACADEMY_068 NATIVE_UNDYING_PRESSURE id=" + id + " party=" + job.recipe().leftClasses().length
					+ " damage=" + damage + " controlled=" + controlled + " refused=" + metrics.getOrDefault("nativeNpcRetargetRefused", 0d)
					+ " staleLocks=" + metrics.get("nativeNpcStaleTargetLocks") + " witnessed=" + witnessed);
			}
			require(witnessed, "damage, target lock, native restraint and release " + id);
		}
	}

	private static void checkUndyingDebuffs(String export) throws Exception
	{
		final var single = statusJobs(export, "NPC_UNDYING_DEBUFF_SINGLE");
		final var pack = statusJobs(export, "NPC_UNDYING_DEBUFF_PACK");
		final var blue = statusJobs(export, "NPC_UNDYING_DEBUFF_BLUE");
		final var red = statusJobs(export, "NPC_UNDYING_DEBUFF_RED");
		final var raid = statusJobs(export, "NPC_UNDYING_DEBUFF_RAID_UNGUARDED");
		final var guarded = statusJobs(export, "NPC_UNDYING_DEBUFF_RAID_GUARDED");
		require(single.size() == 45 && pack.size() == 45 && blue.size() == 5 && red.size() == 5 && raid.size() == 12
			&& guarded.isEmpty(), "representative Undying debuff domains");
		for (var jobs : List.of(single, pack, blue, red, raid))
		{
			require(jobs.stream().allMatch(job ->
			{
				final var setup = job.recipe().setup();
				final var cast = setup.npcCast();
				final var npc = NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
				return cast.recipient() == 0 && npc.getSkills().get(cast.id()) == SkillData.getInstance().getExactSkill(cast.id(), cast.rank())
					&& (jobs != raid || job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY);
			}), "native offensive rank sources");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : List.of(5881, 5887))
		{
			final boolean howl = id == 5887;
			final var job = (howl ? raid : single).stream().filter(row -> row.recipe().setup().npcCast().id() == id
				&& row.recipe().setup().npcCast().rank() == 1).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var expected = howl ? List.of("POWER_ATTACK", "MAGIC_ATTACK", "POWER_ATTACK_SPEED", "MAGIC_ATTACK_SPEED",
				"CRITICAL_RATE", "CRITICAL_DAMAGE", "ACCURACY_COMBAT") : List.of("MOVE_SPEED", "POWER_DEFENCE", "EVASION_RATE");
			boolean witnessed = false;
			for (int attempt = 0; attempt < 4 && !witnessed; attempt++)
			{
				final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_UNDYING_DEBUFF_CLEANUP");
				require(result.outcome().equals("MEASURED") && result.opening() != null,
					"native Undying debuff " + id + " " + result.outcome() + " " + result.metrics());
				final var values = AcademyAdaptivePlanner.componentValues(objective, result);
				final var affected = result.atoms().stream().filter(atom -> atom.phase().equals("STAT") && atom.after() < atom.before())
					.map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet());
				final double damage = result.metrics().getOrDefault("nativeNpcHpDamage", 0d) + result.metrics().getOrDefault("nativeNpcCpDamage", 0d);
				witnessed = expected.stream().allMatch(stat -> values.entrySet().stream().anyMatch(value ->
					value.getKey().contains(":STAT:" + stat + ":") && value.getValue() < 0))
					&& (howl ? affected.size() >= 2 && values.keySet().stream().anyMatch(key -> key.endsWith(":SECONDARY_ENEMY")) : affected.size() == 1 && damage > 0);
				if (witnessed)
				{
					System.out.println("ACADEMY_068 NATIVE_UNDYING_DEBUFF id=" + id + " party=" + job.recipe().leftClasses().length
						+ " affected=" + affected.size() + " damage=" + damage + " stats=" + expected);
				}
			}
			require(witnessed, "resolved native debuff components after lawful resist rolls " + id);
		}
		System.out.println("ACADEMY_068 UNDYING_DEBUFF_PLAN single=" + single.size() + " pack=" + pack.size()
			+ " blue=" + blue.size() + " red=" + red.size() + " raid=" + raid.size() + " guarded=" + guarded.size());
	}

	private static void checkUndyingAuras(String export) throws Exception
	{
		final var single = statusJobs(export, "NPC_UNDYING_AURA_SINGLE");
		final var pack = statusJobs(export, "NPC_UNDYING_AURA_PACK");
		final var blue = statusJobs(export, "NPC_UNDYING_AURA_BLUE");
		final var red = statusJobs(export, "NPC_UNDYING_AURA_RED");
		final var unguarded = statusJobs(export, "NPC_UNDYING_AURA_RAID_UNGUARDED");
		final var guarded = statusJobs(export, "NPC_UNDYING_AURA_RAID_GUARDED");
		require(single.size() == 27 && pack.size() == 24 && blue.size() == 3 && red.size() == 3
			&& unguarded.size() == 12, "Undying aura scene domains");
		for (var domain : List.of(single, pack, blue, red, unguarded, guarded))
		{
			require(domain.stream().allMatch(job ->
			{
				final var setup = job.recipe().setup();
				final var cast = setup.npcCast();
				final var npc = NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
				final var skill = npc.getSkills().get(cast.id());
				return cast.recipient() == -1 && cast.rank() == 1 && skill == SkillData.getInstance().getExactSkill(cast.id(), 1)
					&& npc.getAISkills(org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope.BUFF).contains(skill)
					&& (domain != unguarded && domain != guarded || job.recipe().leftClasses().length >= 6);
			}), "native NPC self-aura ranks and AI book");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		int attacks = 0;
		for (int id : List.of(5915, 5916, 5917))
		{
			require(!export.contains("\nGAP\t" + id + "\t"), "restored rank definitions " + id);
			final var jobs = switch (id) { case 5915 -> single; case 5916 -> unguarded; default -> blue; };
			final var job = jobs.stream().filter(row -> row.recipe().setup().npcCast().id() == id).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.opening() != null, "native Undying aura " + id + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final var stats = result.atoms().stream().filter(atom -> atom.phase().equals("STAT") && atom.after() > atom.before())
				.collect(java.util.stream.Collectors.toMap(AcademyEffectTrace.Atom::operation, atom -> atom.after() - atom.before()));
			final var expected = switch (id)
			{
				case 5915 -> List.of("POWER_DEFENCE");
				case 5916 -> List.of("POWER_ATTACK", "MAGIC_ATTACK", "CRITICAL_RATE", "CRITICAL_DAMAGE", "MAGIC_CRIT_DMG", "ACCURACY_COMBAT");
				default -> List.of("EVASION_RATE", "P_SKILL_EVASION", "M_SKILL_EVASION");
			};
			require(expected.stream().allMatch(stat -> stats.containsKey(stat) && values.entrySet().stream().anyMatch(
				value -> value.getKey().endsWith(":" + stat + ":SOURCE") && value.getValue() > 0)), "native aura components " + id + " " + stats + " " + values);
			if (id == 5915) { require(Math.abs(stats.get("POWER_DEFENCE") - 207.4) <= 1, "native flat defence " + stats); }
			if (id == 5916)
			{
				final var metrics = result.metrics();
				final double basisChange = metrics.get("nativeUndyingMagicCriticalBasisAfter") - metrics.get("nativeUndyingMagicCriticalBasisBefore");
				final double before = metrics.get("nativeUndyingMagicCriticalBefore"), after = metrics.get("nativeUndyingMagicCriticalAfter");
				final int cap = org.l2jmobius.gameserver.config.PlayerConfig.MAX_MCRIT_RATE;
				require(Math.abs(basisChange - 10) < 1e-9 && after <= cap && (after > before
					? stats.containsKey("MCRITICAL_RATE") : before == cap && after == cap),
					"native magic critical rate, including cap " + metrics);
			}
			if (id == 5917)
			{
				require(stats.get("P_SKILL_EVASION") == 10 && stats.get("M_SKILL_EVASION") == 10
					&& result.metrics().getOrDefault("nativeUndyingMagicEvasion", -1d) == 10
					&& result.metrics().getOrDefault("nativeUndyingFriendlyMagicEvasion", -1d) == 0, "native hostile/friendly magic avoidance");
			}
			attacks += result.actions().stream().filter(action -> action.hp() > 0).count();
			baseline.requireRestored("ACADEMY_068_UNDYING_AURA_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_UNDYING_AURA id=" + id + " party=" + job.recipe().leftClasses().length
				+ " profile=" + job.recipe().setup().encounter() + " statDeltas=" + new java.util.TreeMap<>(stats)
				+ " magicEvasion=" + result.metrics().getOrDefault("nativeUndyingMagicEvasion", 0d));
		}
		require(attacks > 0, "native combat after self aura");
		System.out.println("ACADEMY_068 UNDYING_AURA_PLAN single=" + single.size() + " pack=" + pack.size() + " blue=" + blue.size()
			+ " red=" + red.size() + " unguarded=" + unguarded.size() + " guarded=" + guarded.size() + " attacks=" + attacks);
	}

	private static void checkPrimevalFeeding(String export) throws Exception
	{
		final var jobs = statusJobs(export, "FIELD_FEEDING_SHIELD");
		require(jobs.stream().map(job -> job.recipe().leftClasses().length).sorted().toList().equals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9))
			&& jobs.stream().allMatch(job -> AcademyPrimevalFeeding068.supports(job.recipe().setup())
				&& Job.decode(job.encode()).recipe().setup().equals(job.recipe().setup()))
			&& jobs.stream().map(job -> job.recipe().setup().npcs().getFirst().id()).distinct().count() == 3, "Primeval feeding plan");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int size : List.of(1, 3))
		{
			final var job = jobs.stream().filter(row -> row.recipe().leftClasses().length == size).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.opening() != null, "native Primeval feeding " + size + " " + result.outcome());
			final var metrics = result.metrics();
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			require(metrics.get("nativePrimevalShieldActionRefused") == 1 && metrics.get("nativePrimevalAlternateDamage") > 0
				&& (size == 1 || metrics.get("nativePrimevalAlternateSelected") == 1)
				&& metrics.get("nativePrimevalShieldSeconds") == 30 && metrics.get("nativePrimevalShieldMillis") >= 4000
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":DURATION_SECONDS:SOURCE") && entry.getValue() == 30),
				"Primeval feed, native shield, target selection and consumer " + size + " " + metrics + " " + result.atoms() + " " + values);
			baseline.requireRestored("ACADEMY_068_PRIMEVAL_FEEDING_CLEANUP");
			System.out.println("ACADEMY_068 NATIVE_PRIMEVAL_FEEDING size=" + size + " planned=" + jobs.size() + " shieldSeconds="
				+ metrics.get("nativePrimevalShieldSeconds") + " alternateDamage=" + metrics.get("nativePrimevalAlternateDamage")
				+ " activationMillis=" + metrics.get("nativePrimevalShieldMillis"));
		}
	}

	private static void checkNpcPassives(String export) throws Exception
	{
		final var rows = export.lines().filter(line -> line.startsWith("NPC_PASSIVE_SCENE\t")).map(line -> line.split("\t")).toList();
		final var profiles = rows.stream().map(row -> row[2]).collect(java.util.stream.Collectors.toSet());
		require(rows.size() > 150 && profiles.containsAll(List.of("SOLO", "PARTY", "BLUE", "RED", "RAID_GUARD", "RAID_GUARDED",
			"RAID_UNGUARDED")), "representative NPC passive plan by solo, champion, pack, raid body and guard");
		require(rows.stream().map(row -> row[2] + ":" + row[5] + ":" + row[6]).distinct().count() == rows.size()
			&& rows.stream().noneMatch(row -> AcademyActors.epicMonsterForm(Integer.parseInt(row[3]))), "one rank per lawful opponent profile");
		for (String profile : List.of("RAID_GUARD", "RAID_GUARDED", "RAID_UNGUARDED"))
		{
			require(statusJobs(export, "NPC_PASSIVE_" + profile).stream().allMatch(job ->
				job.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
					&& job.recipe().leftClasses().length <= 9 && job.recipe().setup().encounter().equals("raid:stock")
					&& (job.recipe().setup().npcs().size() > 1) != profile.equals("RAID_UNGUARDED")
					&& (job.recipe().setup().npcCast().source() > 0) == profile.equals("RAID_GUARD")),
				"normal raid party and exact source for " + profile);
		}
		final var baseline = new AcademyActors.WorldBaseline();
		int settled = 0;
		for (var test : List.of(List.of("SOLO", "4274", "1", "TRAIT_BLUNT"), List.of("PARTY", "4412", "13", "POWER_DEFENCE")))
		{
			final var row = rows.stream().filter(r -> r[2].equals(test.get(0)) && r[5].equals(test.get(1)) && r[6].equals(test.get(2)))
				.findFirst().orElseThrow();
			final var job = statusJobs(export, "NPC_PASSIVE_" + row[2]).stream()
				.filter(candidate -> candidate.index() == Integer.parseInt(row[1])).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native NPC passive " + String.join(":", test) + " " + result.outcome());
			final var effect = result.atoms().stream().filter(a -> a.operation().equals(test.get(3))).findFirst().orElseThrow();
			final var damage = result.atoms().stream().filter(a -> a.operation().equals("PROBE_NORMAL_DAMAGE")).findFirst().orElseThrow();
			final boolean weaker = test.get(3).equals("TRAIT_BLUNT");
			require((weaker ? effect.after() < effect.before() && damage.after() > damage.before()
				: effect.after() > effect.before() && damage.after() < damage.before())
				&& AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(e ->
					e.getKey().endsWith(":PAIRED:" + test.get(3) + ":SOURCE") && e.getValue() == effect.after() - effect.before()),
				"native rank modifies the stock attack forecast and supplies isolated component evidence");
			settled += result.metrics().getOrDefault("nativeNpcPassiveStrikeObserved", 0d).intValue();
			System.out.println("ACADEMY_068 NATIVE_NPC_PASSIVE npc=" + row[3] + " rank=" + row[5] + ":" + row[6]
				+ " " + test.get(3) + "=" + effect.before() + "->" + effect.after() + " attackForecast=" + damage.before() + "->" + damage.after()
				+ " attackSettled=" + result.metrics().getOrDefault("nativeNpcPassiveStrikeObserved", 0d));
			baseline.requireRestored("ACADEMY_068_NPC_PASSIVE_CLEANUP");
		}
		require(settled > 0, "stock normal attack callback observed");
		System.out.println("ACADEMY_068 NPC_PASSIVE_PLAN scenes=" + rows.size() + " profiles=" + profiles.size() + " attacksSettled=" + settled);
	}

	private static void checkNpcHitProcs(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var job = npcCastJob(export, "NPC_HIT_PROC_ORDINARY", 22392, 5550);
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "NPC hit proc " + result.outcome());
		final var roll = result.atoms().stream().filter(a -> a.operation().equals("PROC_ROLL")).findFirst().orElseThrow();
		final var values = AcademyAdaptivePlanner.componentValues(objective, result);
		require(roll.skillId() == 5550 && roll.rank() == 11 && roll.before() == 0 && (roll.after() == 0 || roll.after() == 1)
			&& values.entrySet().stream().anyMatch(e -> e.getKey().endsWith(":TriggerSkillByDamageDealt:TRIAL:PROC_ROLL:OWNER")
				&& e.getValue() == roll.after()), "real NPC basic hit provides a resolved stock proc roll");
		require(export.contains("\nBLOCKED_PROC_TARGET\t4493\t1\t0\tTriggerSkillByDamageReceived\t5022\t1\t")
			&& !export.contains("\nBLOCKED_PROC_TARGET\t8239\t1\t1\tTriggerSkillByDamageDealt\t5760\t1\t"), "stock trigger targeting dispositions");
		require(statusJobs(export, "NPC_HIT_PROC_RAID").stream().allMatch(planned ->
			planned.recipe().leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
				&& planned.recipe().setup().encounter().equals("raid:stock")), "ordinary raid proc party admission");
		System.out.println("ACADEMY_068 NATIVE_NPC_HIT_PROC npc=22392 passive=5550:11 resolved=" + roll.after()
			+ " childAtoms=" + result.atoms().stream().filter(a -> a.operation().contains("_CHILD_5551_11_")).count());
		baseline.requireRestored("ACADEMY_068_NPC_HIT_PROC_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcReflect(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var melee = statusJobs(export, "NPC_REFLECT_ORDINARY_SWORD").stream()
			.filter(job -> job.recipe().setup().npcCast().id() == 4095).findFirst().orElseThrow();
		final int npc = melee.recipe().setup().npcs().getFirst().id();
		final var ranged = npcCastJob(export, "NPC_REFLECT_ORDINARY_BOW", npc, 4095);
		final var raid = statusJobs(export, "NPC_REFLECT_RAID_SWORD").stream()
			.filter(job -> job.recipe().setup().npcCast().id() == 4176).findFirst().orElseThrow();
		require(!Job.fixturePin(melee.recipe()).equals(Job.fixturePin(ranged.recipe())), "distinct ranged and melee fixture pins");
		for (var job : List.of(melee, ranged, raid))
		{
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var cast = recipe.setup().npcCast();
			require(Job.decode(job.encode()).encode().equals(job.encode()) && cast.reflectWeapon() == objective.weaponFamily(),
				"exact reflect channel codec");
			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.metrics().getOrDefault("nativeNpcReflectStrikeDamage", 0d) > 0,
				"actual hit against an installed NPC reflect rank " + result.outcome() + " " + cast);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double damage = result.metrics().get("nativeNpcReflectDamage");
			require(job == ranged ? damage == 0 && values.entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":Buff:REFLECT:RANGED_BYPASS:OWNER") && entry.getValue() == 1d)
				: damage > 0 && values.entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":Buff:REFLECT:HP:OWNER") && entry.getValue() == -damage),
				"native reflect outcome reaches the component consumer " + values);
			require(job != raid || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
				&& result.opening().relation().contains("@NPC_CAST:RB")
				&& result.opening().relation().contains("@NPC_RAID_SELF:"), "ordinary raid party and shared context");
			System.out.println("ACADEMY_068 NATIVE_NPC_REFLECT " + recipe.setup().encounter() + " party=" + recipe.leftClasses().length
				+ " rank=" + cast.id() + ":" + cast.rank() + " weapon=" + cast.reflectWeapon() + " returned=" + damage);
		}
		baseline.requireRestored("ACADEMY_068_NPC_REFLECT_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkMistOfOblivion(String export) throws Exception
	{
		final int id = AcademyNpcScenario068.MIST_OF_OBLIVION;
		final var skills = SkillData.getInstance();
		final var first = skills.getExactSkill(id, 1);
		final var second = skills.getExactSkill(id, 2);
		require(AcademyNpcScenario068.supported(first) && AcademyNpcScenario068.supported(second)
			&& first.getAffectRange() == 300 && second.getAffectRange() == 300 && first.getPower() == 121
			&& second.getPower() == 171 && second.getHitTime() == 22936, "exact Mist ranks and linked handlers");
		final var jobs = export.lines().filter(line -> line.startsWith("SCENE\tNPC_OBLIVION_"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var setup = recipe.setup();
			final var cast = setup.npcCast();
			final var npc = setup.npcs().get(cast.source());
			final var stock = NpcData.getInstance().getTemplate(npc.id());
			require(cast.id() == id && stock.getLevel() == npc.level() && stock.getSkills().get(id) == skills.getExactSkill(id, cast.rank())
				&& cast.recipient() == 0 && recipe.durationSeconds() == (cast.rank() == 1 ? 14 : 35)
				&& (!setup.encounter().equals("raid:stock") || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY),
				"exact Mist book, timing and legal raid party");
		}
		for (int size = 1; size <= 9; size++)
		{
			final int partySize = size;
			for (int opponents : List.of(1, 2))
			{
				require(jobs.stream().anyMatch(job -> job.recipe().setup().encounter().equals("ordinary")
					&& job.recipe().leftClasses().length == partySize && job.recipe().npcCount() == opponents), "ordinary solo and party Mist shapes");
			}
			if (size >= AcademyScenarioSpec.MIN_RAID_PARTY)
			{
				require(jobs.stream().anyMatch(job -> job.recipe().setup().encounter().equals("raid:stock")
					&& job.recipe().setup().npcCast().rank() == 2 && job.recipe().leftClasses().length == partySize), "long Mist normal raid shape");
			}
		}
		final var baseline = new AcademyActors.WorldBaseline();
		final var outcomes = new java.util.ArrayList<String>();
		for (var job : statusJobs(export, "NPC_OBLIVION_SINGLE").stream()
			.filter(job -> job.recipe().setup().npcCast().rank() == 1 && job.recipe().leftClasses().length >= 3).limit(4).toList())
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_MIST_CLEANUP");
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			outcomes.add(result.outcome() + " " + result.metrics() + " " + result.atoms().stream()
				.filter(atom -> atom.operation().startsWith("TARGET_CLEARED") || atom.operation().startsWith("PROC_ROLL"))
				.map(atom -> atom.handler() + ":" + atom.operation() + ":" + atom.after()).toList());
			if (result.outcome().equals("MEASURED") && result.metrics().getOrDefault("nativeMistSpecialRefused", 0d) == 1
				&& result.metrics().getOrDefault("nativeMistMutesWhileBasicAvailable", 0d) == 1
				&& hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:OWNER", false)
				&& List.of("TriggerSkillByDamageReceived", "TriggerSkillByDamageDealt").stream().allMatch(handler ->
					values.keySet().stream().anyMatch(key -> key.contains(":" + handler + ":INSTANT:TARGET_CLEARED_CHILD_5902_1_")
						&& key.endsWith(":OWNER"))))
			{
				System.out.println("ACADEMY_068 MIST_OF_OBLIVION rank=" + id + ":1 party=" + job.recipe().leftClasses().length
					+ " hp=" + result.metrics().get("nativeNpcHpDamage") + " muted=SPELL,PHYSICAL,SPECIAL targetClears=RECEIVED,DEALT");
				StockCombatTrainingCapture.requireDatabaseFree();
				return;
			}
		}
		require(false, "native Mist aura, special skill refusal and both linked target clears " + outcomes);
	}

	private static void checkRitualCorpseArea(String export) throws Exception
	{
		final int id = AcademyNpcScenario068.RITUAL_OF_ENTOMBMENT;
		final var skills = SkillData.getInstance();
		final var first = skills.getExactSkill(id, 1);
		final var second = skills.getExactSkill(id, 2);
		require(first.isHostileCorpseArea() && second.isHostileCorpseArea() && first.isAOE()
			&& first.getAffectRange() == 300 && first.getPower() == 119 && second.getPower() == 169 && second.getHitTime() == 34404,
			"exact Ritual ranks and hostile corpse area");
		final var jobs = export.lines().filter(line -> line.startsWith("SCENE\tNPC_CORPSE_AREA_"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var setup = recipe.setup();
			final var cast = setup.npcCast();
			final var npc = setup.npcs().get(cast.source());
			final var template = NpcData.getInstance().getTemplate(npc.id());
			require(cast.id() == id && template.getLevel() == npc.level() && template.getSkills().get(id) == skills.getExactSkill(id, cast.rank())
				&& cast.recipient() > 0 && cast.recipient() < recipe.leftClasses().length
				&& recipe.durationSeconds() == (cast.rank() == 1 ? 12 : 42)
				&& (!setup.encounter().equals("raid:stock") || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY),
				"exact Ritual book, distinct corpse and witness slots, and legal cast budget");
		}
		for (int size = 2; size <= 9; size++)
		{
			final int count = size;
			for (int opponents = 1; opponents <= 2; opponents++)
			{
				final int group = opponents;
				require(jobs.stream().anyMatch(job -> job.recipe().setup().encounter().equals("ordinary")
					&& job.recipe().leftClasses().length == count && job.recipe().npcCount() == group), "ordinary Ritual group shapes");
			}
			if (size >= AcademyScenarioSpec.MIN_RAID_PARTY)
			{
				require(jobs.stream().anyMatch(job -> job.recipe().setup().encounter().equals("raid:stock")
					&& job.recipe().leftClasses().length == count && job.recipe().setup().npcCast().rank() == 2),
					"long Ritual in a normal raid with a distinct corpse slot");
			}
		}
		final var samples = statusJobs(export, "NPC_CORPSE_AREA_SINGLE").stream()
			.filter(job -> job.recipe().setup().npcCast().rank() == 1 && job.recipe().leftClasses().length >= 3).limit(4).toList();
		final var baseline = new AcademyActors.WorldBaseline();
		final var outcomes = new java.util.ArrayList<String>();
		for (var job : samples)
		{
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_RITUAL_CORPSE_CLEANUP");
			outcomes.add(result.outcome() + " " + result.metrics());
			if (!result.outcome().equals("MEASURED")) { continue; }
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double corpse = result.metrics().getOrDefault("nativeNpcCorpseAnchor", 0d);
			require(corpse > 0 && result.metrics().getOrDefault("nativeNpcCorpseRemainsDead", 0d) == 1
				&& result.atoms().stream().noneMatch(atom -> atom.targetId() == corpse
					&& (atom.operation().equals("HP") || atom.operation().equals("STATUS"))),
				"corpse is the cast anchor without receiving living target effects");
			if (result.metrics().getOrDefault("nativeNpcCorpseRootedObserver", 0d) == 1
				&& result.metrics().getOrDefault("nativeNpcCorpseHoldImmunity", 0d) == 1
				&& hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:OWNER", false)
				&& hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:SECONDARY_ENEMY", false)
				&& values.keySet().stream().anyMatch(key -> key.contains(":Root:") && key.endsWith(":OWNER")))
			{
				System.out.println("ACADEMY_068 RITUAL_CORPSE_AREA rank=" + id + ":1 party=" + job.recipe().leftClasses().length
					+ " hp=" + result.metrics().get("nativeNpcHpDamage") + " corpse=DEAD rooted=true holdImmunity=1");
				StockCombatTrainingCapture.requireDatabaseFree();
				return;
			}
		}
		require(false, "native Ritual area damage, hold and trait settlement " + outcomes);
	}

	private static void checkUndyingArea(String export) throws Exception
	{
		final var skills = SkillData.getInstance();
		final var blast = skills.getExactSkill(AcademyNpcScenario068.BLAST_OF_ANCHOR, 1);
		final var drain = skills.getExactSkill(AcademyNpcScenario068.BURST_OF_PAIN, 1);
		final var disarm = skills.getExactSkill(AcademyNpcScenario068.BURST_OF_MISPLACE, 1);
		require(blast.getTargetType() == TargetType.AREA && blast.getAffectRange() == 300 && blast.getPower() == 61
			&& blast.getEffectPoint() == 100 && blast.isDebuff(), "target-centered hostile area with positive effect point");
		require(drain.getPower() == 121 && drain.getAffectRange() == 150 && drain.getCasterFanAngle() == 90
			&& drain.getEffects(org.l2jmobius.gameserver.model.skill.EffectScope.GENERAL).getFirst().getHpDrainRatio() == .8,
			"caster-centered Burst of Pain drain");
		require(disarm.getAffectRange() == 600 && disarm.getCasterFanAngle() == 90 && disarm.getPower() == 119
			&& disarm.getAbnormalTime() == 3, "caster-centered Burst of Misplace disarm");
		final var jobs = export.lines().filter(line -> line.startsWith("SCENE\tNPC_UNDYING_AREA_"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var setup = recipe.setup();
			final var cast = setup.npcCast();
			final var npc = setup.npcs().get(cast.source());
			final var source = NpcData.getInstance().getTemplate(npc.id());
			require(source.getLevel() == npc.level() && source.getSkills().get(cast.id()) == skills.getExactSkill(cast.id(), cast.rank())
				&& (cast.rank() == 1 || recipe.durationSeconds() == 30)
				&& (!setup.encounter().equals("raid:stock") || recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY),
				"exact area ability from an admitted roster with the cast budget");
		}
		final var baseline = new AcademyActors.WorldBaseline();
		for (var rank : List.of(blast, drain, disarm))
		{
			final var samples = statusJobs(export, "NPC_UNDYING_AREA_SINGLE").stream()
				.filter(job -> job.recipe().setup().npcCast().id() == rank.getId() && job.recipe().setup().npcCast().rank() == rank.getLevel()
					&& job.recipe().leftClasses().length >= 4).limit(4).toList();
			boolean witnessed = false;
			final var outcomes = new java.util.ArrayList<String>();
			for (var job : samples)
			{
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_UNDYING_AREA_CLEANUP");
				outcomes.add(result.outcome() + " " + result.metrics());
				if (!result.outcome().equals("MEASURED")) { continue; }
				final var values = AcademyAdaptivePlanner.componentValues(objective, result);
				final double fanTargets = result.metrics().getOrDefault("nativeNpcFanTargets", 0d);
				final boolean boundedFan = fanTargets >= 2 && fanTargets < job.recipe().leftClasses().length;
				final double unarmed = result.metrics().getOrDefault("nativeNpcDisarmed", 0d);
				witnessed = switch (rank.getId())
				{
					case AcademyNpcScenario068.BLAST_OF_ANCHOR -> hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:OWNER", false)
						&& hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:SECONDARY_ENEMY", false)
						&& hasComponentDelta(values, ":Debuff:STAT:POWER_DEFENCE:SECONDARY_ENEMY", false);
					case AcademyNpcScenario068.BURST_OF_PAIN -> boundedFan
						&& hasComponentDelta(values, ":HpDrain:INSTANT:HP:OWNER", false)
						&& hasComponentDelta(values, ":HpDrain:INSTANT:HP:SOURCE", true);
					case AcademyNpcScenario068.BURST_OF_MISPLACE -> boundedFan && unarmed > 0
						&& result.metrics().getOrDefault("nativeNpcReequipped", 0d) == unarmed
						&& hasComponentDelta(values, ":PhysicalDamage:INSTANT:HP:OWNER", false)
						&& values.keySet().stream().anyMatch(key -> key.contains(":Disarm:"));
					default -> false;
				};
				if (!witnessed) { continue; }
				System.out.println("ACADEMY_068 UNDYING_AREA rank=" + rank.getId() + ":" + rank.getLevel() + " party="
					+ job.recipe().leftClasses().length + " fanTargets=" + fanTargets + " disarmed=" + unarmed + " "
					+ values.entrySet().stream().filter(entry -> entry.getKey().contains(":INSTANT:HP:"))
						.map(entry -> entry.getKey().substring(entry.getKey().lastIndexOf('!') + 1) + "=" + entry.getValue()).toList());
				break;
			}
			require(witnessed, "native Undying area settlement " + rank.getId() + " " + outcomes);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcStatPressure(String export) throws Exception
	{
		final var jobs = export.lines().filter(line -> line.startsWith("SCENE\tNPC_STAT_PRESSURE_"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		final var skills = SkillData.getInstance();
		for (var job : jobs)
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var npc = recipe.setup().npcs().get(cast.source());
			final var rank = skills.getExactSkill(cast.id(), cast.rank());
			final var source = NpcData.getInstance().getTemplate(npc.id());
			require(source.getLevel() == npc.level() && source.getSkills().get(cast.id()) == rank
				&& (source.isType("RaidBoss") ? recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
					: !AcademyActors.epicMonsterForm(npc.id()))
				&& AcademyNpcScenario068.self(rank) == (cast.recipient() < 0)
				&& recipe.durationSeconds() * 1000 > rank.getHitTime(), "exact NPC stat pressure rank, role and cast budget");
		}
		for (int id : AcademyNpcScenario068.NPC_STAT_PRESSURE_RANKS)
		{
			for (int level = 1; level <= skills.getMaxLevel(id); level++)
			{
				final int rank = level;
				require(jobs.stream().anyMatch(job -> job.recipe().setup().npcCast().id() == id && job.recipe().setup().npcCast().rank() == rank),
					"executable NPC stat pressure source " + id + ":" + rank);
			}
		}
		require(jobs.stream().anyMatch(job -> job.recipe().setup().encounter().equals("raid:stock")
			&& job.recipe().setup().npcCast().id() == AcademyNpcScenario068.SOULLESS && job.recipe().setup().npcCast().rank() == 2),
			"long Soulless has an ordinary raid source");
		final var baseline = new AcademyActors.WorldBaseline();
		for (int id : AcademyNpcScenario068.NPC_STAT_PRESSURE_RANKS)
		{
			final var samples = statusJobs(export, "NPC_STAT_PRESSURE_SINGLE").stream()
				.filter(job -> job.recipe().setup().npcCast().id() == id).limit(4).toList();
			boolean measured = false;
			final var outcomes = new java.util.ArrayList<String>();
			for (var sample : samples)
			{
				final var objective = AcademyObjectivePlan.decode(sample.objectiveId());
				final var result = AcademyScenario066.runBootstrapped(sample.recipe(), objective, 0, null, () -> false);
				baseline.requireRestored("ACADEMY_068_NPC_STAT_PRESSURE_CLEANUP");
				outcomes.add(result.outcome());
				if (!result.outcome().equals("MEASURED")) { continue; }
				final var values = AcademyAdaptivePlanner.componentValues(objective, result);
				measured = switch (id)
				{
					case AcademyNpcScenario068.SOULLESS -> hasComponentDelta(values, ":PhysicalDamage:INSTANT:HP:OWNER", false)
						&& hasComponentDelta(values, ":STAT:MAGIC_ATTACK:OWNER", true)
						&& hasComponentDelta(values, ":STAT:MAGIC_ATTACK_SPEED:OWNER", true);
					case AcademyNpcScenario068.SPIKE_OF_ANCHOR -> hasComponentDelta(values, ":MagicalDamage:INSTANT:HP:OWNER", false)
						&& List.of("POWER_DEFENCE", "MAGIC_DEFENCE", "EVASION_RATE", "MOVE_SPEED").stream()
							.allMatch(stat -> hasComponentDelta(values, ":STAT:" + stat + ":OWNER", false));
					case AcademyNpcScenario068.EARTHWORM_AURA -> hasComponentDelta(values, ":STAT:POWER_ATTACK:SOURCE", true)
						&& hasComponentDelta(values, ":STAT:POWER_DEFENCE:SOURCE", true);
					case AcademyNpcScenario068.FORFEITURE_OF_WILL -> hasComponentDelta(values, ":STAT:POWER_DEFENCE:SOURCE", false);
					default -> false;
				};
				if (!measured) { continue; }
				System.out.println("ACADEMY_068 NPC_STAT_PRESSURE rank=" + id + ":" + objective.firstRank() + " "
					+ values.entrySet().stream().filter(entry -> entry.getKey().contains(":STAT:") || entry.getKey().contains(":INSTANT:HP:"))
						.map(entry -> entry.getKey().substring(entry.getKey().lastIndexOf('!') + 1) + "=" + entry.getValue()).toList());
				break;
			}
			require(measured, "native damage and directed stat settlement " + id + " " + outcomes);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcGolemArea(String export) throws Exception
	{
		final String excerpt = export.lines().filter(line -> line.startsWith("SCENE\tNPC_GOLEM_AREA_"))
			.collect(java.util.stream.Collectors.joining("\n"));
		final var singles = statusJobs(excerpt, "NPC_GOLEM_AREA_SINGLE");
		final var packs = statusJobs(excerpt, "NPC_GOLEM_AREA_PACK");
		final var raids = statusJobs(excerpt, "NPC_GOLEM_AREA_RAID_GUARDED");
		for (int size = 1; size <= 9; size++)
		{
			final int count = size;
			require(singles.stream().anyMatch(job -> job.recipe().leftClasses().length == count && job.recipe().npcCount() == 1)
				&& packs.stream().anyMatch(job -> job.recipe().leftClasses().length == count && job.recipe().npcCount() == 2),
				"golem area damage single and pack shapes");
			if (size >= AcademyScenarioSpec.MIN_RAID_PARTY)
			{
				require(raids.stream().anyMatch(job -> job.recipe().leftClasses().length == count && job.recipe().npcCount() > 1),
					"EMP raid uses a stock guarded roster and legal party size");
			}
		}
		require(statusJobs(excerpt, "NPC_GOLEM_AREA_BLUE").size() == 1 && statusJobs(excerpt, "NPC_GOLEM_AREA_RED").size() == 1,
			"golem area damage champion representatives");
		final var skills = SkillData.getInstance();
		final var boom = skills.getExactSkill(AcademyNpcScenario068.GOLEM_BOOM, 1);
		final var shock = skills.getExactSkill(AcademyNpcScenario068.EMP_SHOCK, 1);
		require(boom.isDamage() && boom.getPower() == 5627 && boom.getAffectRange() == 150 && boom.getHitTime() == 1000,
			"exact native Golem Boom power, radius and windup");
		require(shock.isDamage() && shock.getPower() == 2959 && shock.getAffectRange() == 100 && shock.getHitTime() == 2000
			&& shock.getAbnormalTime() == 2 && shock.getActivateRate() == 80
			&& shock.getEffects(org.l2jmobius.gameserver.model.skill.EffectScope.GENERAL).stream().anyMatch(effect -> effect.getName().equals("Stun")),
			"exact native EMP Shock power, radius, windup and stun");
		for (var job : List.of(packs.stream().filter(entry -> entry.recipe().leftClasses().length == 3).findFirst().orElseThrow(), raids.getFirst()))
		{
			final var recipe = job.recipe();
			final var cast = recipe.setup().npcCast();
			final var npc = recipe.setup().npcs().get(cast.source());
			final var source = NpcData.getInstance().getTemplate(npc.id());
			require(npc.level() == source.getLevel() && source.getSkills().get(cast.id()) == skills.getExactSkill(cast.id(), cast.rank()),
				"golem area cast from its exact stock book");
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var baseline = new AcademyActors.WorldBaseline();
			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			baseline.requireRestored("ACADEMY_068_NPC_GOLEM_AREA_CLEANUP");
			require(result.outcome().equals("MEASURED"), "native golem area outcome " + cast + " " + result.outcome());
			final long targets = result.atoms().stream().filter(atom -> atom.handler().equals("PhysicalDamage")
				&& atom.operation().equals("HP") && atom.before() > atom.after()).map(AcademyEffectTrace.Atom::targetId).distinct().count();
			require(targets >= 2 && AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream().anyMatch(entry ->
				entry.getKey().contains(":PhysicalDamage:INSTANT:HP:") && entry.getValue() < 0), "native area HP and its consumer");
			System.out.println("ACADEMY_068 NPC_GOLEM_AREA rank=" + cast.id() + ":" + cast.rank() + " party=" + recipe.leftClasses().length
				+ " targets=" + targets + " hpDamage=" + result.metrics().get("nativeNpcHpDamage"));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNpcSustainAuras(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var jobs = export.lines().filter(line -> line.startsWith("SCENE\tNPC_SUSTAIN_AURA_"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		for (int id : List.of(AcademyNpcScenario068.DECAYING_AURA, AcademyNpcScenario068.VAMPIRIC_AURA))
		{
			final var matches = jobs.stream().filter(job -> job.recipe().setup().npcCast().id() == id).toList();
			for (int level = 1; level <= 9; level++)
			{
				final var spell = SkillData.getInstance().getExactSkill(id, level);
				require(spell.getTargetType() == TargetType.SELF
					&& (id == AcademyNpcScenario068.DECAYING_AURA ? AcademyNpcScenario068.supportsReflect(spell) : AcademyNpcScenario068.supportsAbsorb(spell))
					&& !export.contains("\nGAP\t" + id + "\t" + level + "\t"), "native sustain aura definition " + id + ":" + level);
			}
			final var data = org.l2jmobius.gameserver.data.xml.NpcData.getInstance();
			for (var job : matches)
			{
				final var setup = job.recipe().setup();
				final var cast = setup.npcCast();
				final var npc = setup.npcs().get(cast.source());
				final var template = data.getTemplate(npc.id());
				require(template.getLevel() == npc.level() && template.getSkills().get(id) == SkillData.getInstance().getExactSkill(id, cast.rank()),
					"exact stock sustain source and rank");
			}
			for (int size = 1; size <= 9; size++)
			{
				final int count = size;
				for (int opponents : List.of(1, 2))
				{
					require(matches.stream().anyMatch(job -> job.recipe().leftClasses().length == count && job.recipe().npcCount() == opponents
						&& job.recipe().setup().encounter().equals("ordinary")), "ordinary sustain solo and pack party shapes");
				}
				if (size >= AcademyScenarioSpec.MIN_RAID_PARTY)
				{
					require(matches.stream().anyMatch(job -> job.recipe().leftClasses().length == count
						&& job.recipe().setup().encounter().equals("raid:stock")), "sustain normal raid party shape");
				}
			}
		}
		final var samples = List.of("NPC_SUSTAIN_AURA_REFLECT_SINGLE_SWORD", "NPC_SUSTAIN_AURA_REFLECT_SINGLE_BOW",
			"NPC_SUSTAIN_AURA_ABSORB_PACK", "NPC_SUSTAIN_AURA_ABSORB_RAID_UNGUARDED");
		for (String axis : samples)
		{
			final var job = statusJobs(export, axis).getFirst();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native sustain outcome " + axis + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			if (axis.contains("_REFLECT_"))
			{
				final boolean ranged = axis.endsWith("_BOW");
				require(hasComponentDelta(values, ranged ? ":Buff:REFLECT:RANGED_BYPASS:OWNER" : ":Buff:REFLECT:HP:OWNER", ranged)
					&& hasComponentDelta(values, ":Buff:STAT:MAX_HP:SOURCE", true)
					&& hasComponentDelta(values, ":Buff:STAT:REGENERATE_HP_RATE:SOURCE", true)
					&& hasComponentDelta(values, ":Buff:STAT:VENGEANCE_SKILL_MAGIC_DAMAGE:SOURCE", true),
					"reflection and installed health and magic defense " + values);
			}
			else
			{
				require(hasComponentDelta(values, ":Buff:ABSORB:HP:SOURCE", true)
					&& hasComponentDelta(values, ":Buff:STAT:POWER_ATTACK_SPEED:SOURCE", true), "lifesteal and attack speed projection " + values);
			}
			System.out.println("ACADEMY_068 NPC_SUSTAIN_AURA " + axis + " " + values.entrySet().stream()
				.filter(entry -> entry.getKey().contains(":STAT:") || entry.getKey().contains(":REFLECT:") || entry.getKey().contains(":ABSORB:"))
				.map(entry -> entry.getKey().substring(entry.getKey().lastIndexOf('!') + 1) + "=" + entry.getValue()).toList());
		}
		baseline.requireRestored("ACADEMY_068_NPC_SUSTAIN_AURAS_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static boolean hasComponentDelta(java.util.Map<String, Double> values, String suffix, boolean positive)
	{
		return values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(suffix)
			&& (positive ? entry.getValue() > 0 : entry.getValue() < 0));
	}

	private static void checkRaidReflectLevel(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var atLimit = statusJobs(export, "RAID_REFLECT_LEVEL_8");
		final var above = statusJobs(export, "RAID_REFLECT_LEVEL_9");
		require(!atLimit.isEmpty() && atLimit.size() == above.size(), "both sides of the stock raid reflect threshold");
		require(above.stream().anyMatch(job -> job.recipe().npcCount() == 1) && above.stream().anyMatch(job -> job.recipe().npcCount() > 1),
			"ordinary bosses with and without guards at the reflect threshold");
		final var marker = SkillData.getInstance().getExactSkill(4792, 1);
		require(marker == org.l2jmobius.gameserver.data.xml.NpcData.getInstance().getTemplate(25007).getSkills().get(4792)
			&& export.contains("\nGAP\t4792\t1\t-1\tIntrinsic\tRAID_BOOK_PRESENTATION\tNpcTemplate/Skill.icon.skillraid\n")
			&& !export.contains("\nGAP\t4176\t5\t-1\tIntrinsic\tRAID_BOOK_PRESENTATION\t"), "stock empty marker and actual reflect are distinct");
		for (int delta : List.of(8, 9))
		{
			final var job = npcCastJob(export, "RAID_REFLECT_LEVEL_" + delta, 25050, 4176);
			final var recipe = job.recipe();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			require(recipe.level() == recipe.setup().npcs().getFirst().level() + delta
				&& recipe.leftClasses().length >= AcademyScenarioSpec.MIN_RAID_PARTY
				&& recipe.setup().encounter().equals("raid:stock"), "exact ordinary raid reflect boundary");
			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.metrics().getOrDefault("nativeNpcReflectStrikeDamage", 0d) > 0,
				"native melee impact at raid boundary " + delta + " " + result.outcome());
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double damage = result.metrics().get("nativeNpcReflectDamage");
			require(delta == 8 ? damage > 0 && values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Buff:REFLECT:HP:OWNER")
				&& entry.getValue() == -damage) : damage == 0 && values.entrySet().stream().anyMatch(entry ->
					entry.getKey().endsWith(":Buff:REFLECT:RAID_LEVEL_BYPASS:OWNER") && entry.getValue() == 1d),
				"bound reflect or actual level bypass " + delta + " " + values);
			System.out.println("ACADEMY_068 NATIVE_RAID_REFLECT_LEVEL delta=" + delta + " party=" + recipe.leftClasses().length
				+ " strike=" + result.metrics().get("nativeNpcReflectStrikeDamage") + " returned=" + damage);
		}
		baseline.requireRestored("ACADEMY_068_RAID_REFLECT_LEVEL_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkAttackAbsorb(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var jobs = List.of(
			statusJobs(export, "ATTACK_ABSORB_SWORD").stream().filter(job -> job.objectiveId().contains("_250_1_250_1_")).findFirst().orElseThrow(),
			statusJobs(export, "ATTACK_ABSORB_BOW").stream().filter(job -> job.objectiveId().contains("_250_1_250_1_")).findFirst().orElseThrow(),
			statusJobs(export, "ORDINARY_ACTION").stream().filter(job -> job.objectiveId().contains("_1268_1_1268_1_")).findFirst().orElseThrow(),
			statusJobs(export, "NPC_ATTACK_ABSORB_ORDINARY").stream().filter(job -> job.recipe().setup().npcCast().id() == 4233).findFirst().orElseThrow());
		final var expected = List.of("MP:OWNER", "MP_RANGED_BYPASS:OWNER", "HP:TARGET", "HP:SOURCE");
		for (int i = 0; i < jobs.size(); i++)
		{
			final var job = jobs.get(i);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
			require(result.outcome().equals("MEASURED"), "native absorb " + job.objectiveId() + " " + result.outcome());
			final String feature = ":Buff:ABSORB:" + expected.get(i);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final double delta = values.entrySet().stream().filter(entry -> entry.getKey().endsWith(feature)).mapToDouble(java.util.Map.Entry::getValue).sum();
			require(i == 1 ? delta == 1 && values.keySet().stream().noneMatch(key -> key.endsWith(":ABSORB:MP:OWNER")) : delta > 0,
				"absorption by exact installed rank and recipient " + job.objectiveId() + " " + values);
			System.out.println("ACADEMY_068 NATIVE_ATTACK_ABSORB " + objective.first() + ":" + objective.firstRank() + " " + expected.get(i) + " delta=" + delta);
		}
		baseline.requireRestored("ACADEMY_068_ATTACK_ABSORB_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkDeathRevival(String export) throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var jobs = export.lines().filter(line -> line.startsWith("SCENE\tREVIVAL_DEATH_"))
			.map(line -> Job.decode(line.split("\t", 3)[2])).toList();
		for (int skill : new int[] { 438, 1410 })
		{
			final var matches = jobs.stream().filter(job -> AcademyObjectivePlan.decode(job.objectiveId()).first() == skill).toList();
			require(matches.stream().anyMatch(job -> job.recipe().npcCount() == 1)
				&& matches.stream().anyMatch(job -> job.recipe().rightClasses().length == 1), "death revival in both domains");
			final var job = matches.stream().filter(j -> j.recipe().npcCount() == (skill == 438 ? 1 : 0)).findFirst().orElseThrow();
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var result = revivalResult(job);
			final var values = AcademyAdaptivePlanner.componentValues(objective, result);
			final String target = skill == 438 ? "OWNER" : "TARGET";
			final int reagent = skill == 438 ? 8873 : 8874;
			require(result.metrics().get("nativeRetainedOnDeath") == 1d && result.metrics().get("nativeRevived") == 1d
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":ResurrectionSpecial:EXIT:REVIVE_PROPOSED:" + target)
					&& entry.getValue() == 1d)
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":ResurrectionSpecial:REVIVE:DEAD:" + target)
					&& entry.getValue() == -1d)
				&& values.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":Cast:DEBIT:ITEM_COST_" + reagent + ":OWNER")
					&& entry.getValue() == (skill == 438 ? -1d : -2d)), "native death, proposal, acceptance, retained status and paid reagent");
		}
		System.out.println("ACADEMY_068 NATIVE_DEATH_REVIVAL rows=" + jobs.size() + " pveSoul=438 pvpSalvation=1410 retained=1068 componentProjection=PASS");
		baseline.requireRestored("ACADEMY_068_DEATH_REVIVAL_CLEANUP");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static AcademyCampaign.Result petCallResult(Job job) throws Exception
	{
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "pet control item " + job.objectiveId() + " " + result.outcome());
		return result;
	}

	private static AcademyCampaign.Result trapResult(Job job) throws Exception
	{
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.decode(job.objectiveId()), 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "exact trap action " + job.objectiveId() + " " + result.outcome());
		return result;
	}

	private static AcademyCampaign.Result statusInteraction(Job job) throws Exception
	{
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "status action " + job.objectiveId() + ": " + result.outcome());
		final var key = result.opening().relation();
		require(key.contains("@STATUS:") && AcademyKnowledge.validComponentContext(key), "admitted status consumer context");
		return result;
	}

	private static void checkExactElements(String arena) throws Exception
	{
		final var base = new Gear(List.of(new Piece(6364, 0), new Piece(6379, 0)), List.of(), Shot.NONE, 0);
		final var element = new Gear(List.of(new Piece(6364, 0, List.of(new Attribute(9546, 25))),
			new Piece(6379, 0, List.of(new Attribute(9546, 12)))), List.of(), Shot.NONE, 0);
		final var setup = new AcademyScenarioSpec(List.of(new Actor(80, "ordinary", base), new Actor(80, "ordinary", element)),
			List.of(new Actor(72, "ordinary")), List.of());
		final var recipe = new Recipe(arena, new int[] { 0, 0 }, new int[] { 18 }, 80, 0, 87, "ordinary", 8, false, 91, setup);
		try (var scene = AcademyActors.open(recipe, 0, 60, null, "ordinary"))
		{
			final var before = scene.left().getFirst();
			final var after = scene.left().get(1);
			final int attack = after.getAttackElementValue(Elementals.FIRE) - before.getAttackElementValue(Elementals.FIRE);
			final int defence = after.getDefenseElementValue(Elementals.WATER) - before.getDefenseElementValue(Elementals.WATER);
			require(attack == 25 && defence == 12 && after.getInventory().getInventoryItemCount(9546, -1) == 0,
				"native weapon attack element, opposite armor resistance and finite stone debit");
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_ELEMENT attack=%d defence=%d%n", attack, defence);
		}
	}

	private static void checkExactAugmentation(String arena) throws Exception
	{
		final var weapon = new Augment(8723, 1, 7281);
		final var ring = new Augment(12754, 16687, 16669);
		final var baseGear = new Gear(List.of(new Piece(79, 0), new Piece(887, 0)), List.of(), Shot.NONE, 0);
		final var focusGear = new Gear(List.of(new Piece(4717, 0), new Piece(887, 0)), List.of(), Shot.NONE, 0);
		final var augmentedGear = new Gear(List.of(new Piece(79, 0, List.of(), weapon), new Piece(887, 0, List.of(), ring)),
			List.of(), Shot.NONE, 0);
		final var setup = new AcademyScenarioSpec(List.of(new Actor(76, "ordinary", baseGear), new Actor(76, "ordinary", augmentedGear),
			new Actor(76, "ordinary", focusGear)),
			List.of(new Actor(72, "ordinary")), List.of());
		final var recipe = new Recipe(arena, new int[] { 0, 0, 0 }, new int[] { 18 }, 76, 0, 87, "ordinary", 8, false, 91, setup);
		require(Job.decode(new Job(0, 0, 0, false, recipe).encode()).recipe().setup().equals(setup), "augmentation codec");
		try (var scene = AcademyActors.open(recipe, 0, 60, null, "ordinary"))
		{
			final var base = scene.left().getFirst();
			final var player = scene.left().get(1);
			final var inventory = player.getInventory();
			final var jewel = inventory.getPaperdollItem(Inventory.PAPERDOLL_RFINGER) != null
				? inventory.getPaperdollItem(Inventory.PAPERDOLL_RFINGER) : inventory.getPaperdollItem(Inventory.PAPERDOLL_LFINGER);
			require(player.getActiveWeaponInstance().getAugmentation().getAugmentationId() == weapon.packed()
				&& jewel != null && jewel.getAugmentation().getAugmentationId() == ring.packed(), "native exact augmentation identities");
			require(player.getPDef(null) > base.getPDef(null) && player.getMDef(null, null) > base.getMDef(null, null),
				"native weapon and accessory augmentation changes both defences");
			for (int spent : new int[] { 8723, 12754, 2130 })
			{ require(inventory.getInventoryItemCount(spent, -1) == 0, "finite native augmentation material debit " + spent); }
			final var focus = scene.left().get(2);
			require(focus.getActiveWeaponItem().getId() == 4717 && base.getKnownSkill(3010) == null
				&& focus.getKnownSkill(3010).getLevel() == 6 && focus.getCriticalHit(null, null) > base.getCriticalHit(null, null),
				"stock SA grants Focus and changes native critical rate");
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_SA weapon=4717 critical=%d->%d%n",
				base.getCriticalHit(null, null), focus.getCriticalHit(null, null));
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_AUGMENT pDef=%.2f->%.2f mDef=%.2f->%.2f%n",
				(double) base.getPDef(null), (double) player.getPDef(null), (double) base.getMDef(null, null), (double) player.getMDef(null, null));
		}
		final var forbiddenGear = new Gear(List.of(new Piece(79, 0, List.of(), new Augment(8723, 16687, 7281))), List.of(), Shot.NONE, 0);
		final var badSetup = new AcademyScenarioSpec(List.of(new Actor(76, "ordinary", forbiddenGear)), setup.right(), List.of());
		final var bad = new Recipe(arena, new int[] { 0 }, recipe.rightClasses(), 76, 0, 87, "ordinary", 8, false, 91, badSetup);
		try (var scene = AcademyActors.open(bad, 0, 60, null, "ordinary"))
		{
			throw new AssertionError("accessory option incorrectly admitted on a weapon");
		}
		catch (AcademyActors.Unsupported refusal)
		{ require(refusal.getMessage().startsWith("EXACT_STOCK_AUGMENT_UNREACHABLE"), "typed incompatible augmentation refusal"); }
	}

	private static AcademyCampaignPlan.Limits coverageLimits()
	{
		return coverageLimits(8);
	}

	private static AcademyCampaignPlan.Limits coverageLimits(int seconds)
	{
		return AcademyCampaignPlan.Limits.parse(new String[] { "16", "1", Integer.toString(seconds), "90", "128", "1536", "1", "68068",
			"coliseum,giran", "ordinary,budget", "coverage", "auto" }, 0);
	}

	private static void checkExactLearning(Path root, Recipe pve, List<Npc> npcs) throws Exception
	{
		final var limits = coverageLimits();
		final var setup = new AcademyScenarioSpec(List.of(new Actor(16, "ordinary"), pve.setup().left().getFirst()), List.of(), npcs);
		final var recipe = new Recipe(pve.arena(), new int[] { 10, 0 }, new int[0], 16, 2, 87, "ordinary", 8, false, 91, setup);
		final String might = AcademyObjectivePlan.id("n-1", 10, 16, 16, 1068, 1, 1068, 1, 45, WeaponType.BLUNT) + "@o22";
		final String seedRow = "SCENE\tNATIVE_SUPPORT_TEST\t"
			+ new Job(0, 0, 0, false, recipe, AcademyObjectivePlan.Phase.FIT, might).encode() + "\n";
		final var compiled = AcademyCoverage068.adaptivePlan(seedRow, limits, java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final var frontierPath = root.resolve("exact-learning-frontier.tsv.gz");
		compiled.write(frontierPath);
		final var read = AcademyCurriculumObjectives.readFrontier(frontierPath);
		final var plan = new AcademyAdaptivePlanner(limits.freeze(compiled.selected()), read.open(), null, read.closed(), compiled.fixtures());
		final var job = Job.decode(plan.next(0, 1).getFirst().encode());
		require(job.recipe().setup().equals(recipe.setup()) && job.recipe().fixtureSeed() == recipe.fixtureSeed()
			&& job.recipe().seed() != recipe.seed(), "reserved exact fixture and independent block seed");
		final var objective = AcademyObjectivePlan.objective(limits, job);
		final var drift = new Job(job.index(), job.stratum(), job.round(), job.baseline(),
			Job.schedule(job.recipe(), job.recipe().seed(), job.recipe().durationSeconds(), job.recipe().holdout(), true), job.phase(), job.objectiveId());
		try
		{
			AcademyObjectivePlan.objective(limits, drift);
			throw new AssertionError("worker accepted a changed fixture seed");
		}
		catch (IllegalArgumentException expected)
		{ require(expected.getMessage().equals("ACADEMY_RESERVED_EXACT_FIXTURE"), "worker fixture refusal"); }
		final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
		require(result.outcome().equals("MEASURED"), "scheduled exact primitive: " + result.outcome());
		plan.accept(job, result);
		final var status = new StringBuilder();
		plan.status(status, false);
		require(!status.toString().contains("components/reusedScenes\t0\n"), "same native block credited to multiple products");
		final var continuation = new AcademyContinuation.Archive(plan.currentFit, plan.checkpoint());
		final var saved = AcademyContinuation.Archive.parse(continuation.encode());
		final var nextLimits = limits.forCourse("068-continuation-fixture");
		final var resumedPlan = AcademyCoverage068.adaptivePlan(seedRow, nextLimits, java.util.Set.of(), java.util.Map.of(), saved.states());
		final var resumed = new AcademyAdaptivePlanner(nextLimits.freeze(resumedPlan.selected()), resumedPlan.eligible(), null,
			resumedPlan.closed(), resumedPlan.fixtures());
		resumed.restore(saved.states(), "6".repeat(64), AcademyContinuation.EMPTY);
		final var next = resumed.next(0, 1).getFirst();
		require(next.recipe().setup().equals(recipe.setup()) && next.recipe().fixtureSeed() == recipe.fixtureSeed()
			&& next.recipe().seed() != job.recipe().seed() && next.phase() == job.phase(), "continued exact scene and independent block");
		System.out.println("ACADEMY_068 EXACT_NATIVE_LEARNING_OK");
	}

	private static void checkStockSet(String arena) throws Exception
	{
		final var partial = List.of(new Piece(398, 6));
		final var full = List.of(new Piece(398, 6), new Piece(418, 6), new Piece(2431, 6));
		final var setup = new AcademyScenarioSpec(List.of(
			new Actor(40, "ordinary", new Gear(partial, List.of(), Shot.NONE, 0)),
			new Actor(40, "ordinary", new Gear(full, List.of(), Shot.NONE, 0))),
			List.of(new Actor(39, "ordinary")), List.of());
		final var recipe = new Recipe(arena, new int[] { 0, 0 }, new int[] { 18 }, 40, 0, 87, "ordinary", 8, false, 91, setup);
		try (var scene = AcademyActors.open(recipe, 0, 60, null, "ordinary"))
		{
			final var base = scene.left().get(0);
			final var set = scene.left().get(1);
			require(set.getStat().getSTR() == base.getStat().getSTR() + 4
				&& set.getStat().getCON() == base.getStat().getCON() - 1, "stock Plated Leather STR/CON consumer");
			require(set.getKnownSkill(3511) != null && set.getKnownSkill(3615) != null && base.getKnownSkill(3511) == null
				&& base.getKnownSkill(3615) == null, "stock armor set and +6 threshold");
			System.out.println("ACADEMY_068 NATIVE_SET chest=398 str=+4 con=-1 bonus=3615");
		}
	}

	private static void checkFutureLane(Path root) throws IOException
	{
		final var fixture = Files.createTempDirectory(root, "future-course-");
		final var module = fixture.resolve("L2J_Mobius_CT_2.6_HighFive");
		final var worker = fixture.resolve(Path.of("Codex", "PhantomWorld", AcademyCourseStorage.COVERAGE, "fixture"));
		final var course = module.resolve(Path.of("dist", "learned", "combat-academy", "courses", "068-fixture"));
		Files.createDirectories(worker);
		Files.createDirectories(course);
		final var ownership = "{\"project\":\"PhantomWorld\",\"task\":\"" + AcademyCourseStorage.COVERAGE + "\",\"run\":\"";
		Files.writeString(worker.resolve(".codex-owned.json"), ownership + "fixture\",\"absolute_root\":\"" + json(worker) + "\"}");
		Files.writeString(course.resolve(".codex-owned.json"), ownership + "068-fixture\",\"absolute_root\":\"" + json(course)
			+ "\",\"worker_root\":\"" + json(worker) + "\"}");
		require(AcademyCourseStorage.validateFutureCoverageCourse(module, worker, course).equals(course), "future course guard");
		try
		{
			AcademyCourseStorage.validateFutureCoverageCourse(module, worker, course.getParent());
			throw new AssertionError("future course guard accepted a repository-wide target");
		}
		catch (IOException expected) { require("ACADEMY_068_DURABLE_PATH".equals(expected.getMessage()), "typed future path refusal"); }
		require(Files.notExists(course.resolve("manifest.tsv")), "future lane has no writer");
	}

	private static String json(Path path) { return path.toString().replace("\\", "\\\\"); }

	private static void require(boolean condition, String label)
	{
		if (!condition) { throw new AssertionError(label); }
	}

	private AcademyCoverage068Checks() { }
}
