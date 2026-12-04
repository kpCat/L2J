package org.l2jmobius.gameserver.phantoms.player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.ActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSharedTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout.Variant;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability;
import org.l2jmobius.gameserver.phantoms.player.PhantomPickup109Checks.Managed;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Isolated stock equipment, resource and shared replay evidence. */
final class PhantomWeaponCampaign041Fixture
{
	private static final List<WeaponType> MELEE = List.of(WeaponType.SWORD, WeaponType.DAGGER, WeaponType.BLUNT, WeaponType.RAPIER, WeaponType.ANCIENTSWORD);
	private static final long TIME = 1_800_000_000_000L;

	static void run(Path root, boolean replay) throws Exception
	{
		final long started = System.nanoTime();
		final Path datapack = Path.of(".").toRealPath();
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")), "Expected owned isolated scratch");
		NpcConfig.load();
		PlayerConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("no-model-geodata"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var variants = PhantomCombatStockLoadout.variants(CrystalType.S84.getLevel());
		final var families = EnumSet.noneOf(WeaponType.class);
		final var grades = EnumSet.noneOf(CrystalType.class);
		final var fixtures = new ArrayList<Fixture>();
		final var alternates = new ArrayList<Fixture>();
		check(variants.size() == ItemData.getInstance().getAllWeapons().size(), "Incomplete stock catalogue");
		check(variants.stream().anyMatch(v -> v.family() == WeaponType.POLE && !v.mayModelAfterEquipCheck()), "Pole is not single-hit modelled");
		final var band = generator.actorAt(41, 0);
		final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(band.classId()), band.level());
		final var generated = generator.gradedWeapons(41, 0);
		check(!generated.isEmpty() && generated.stream().allMatch(v -> v.grade().getLevel() <= expertise), "Generated band offers illegal grade");
		System.out.printf("TRAINING041_CATALOG items=%d proposalFamilies=%s eligible=%d%n", variants.size(),
			variants.stream().map(Variant::family).distinct().sorted().toList(), variants.stream().filter(Variant::mayModelAfterEquipCheck).count());
		for (CrystalType grade : CrystalType.values())
		{
			final int firstLevel = java.util.stream.IntStream.rangeClosed(1, 85)
				.filter(level -> PhantomCombatStockLoadout.expertiseAt(PlayerClass.FIGHTER, level) == grade.getLevel())
				.findFirst().orElseThrow();
			final int level = Math.max(firstLevel, 12);
			if (firstLevel > 1)
			{
				check(PhantomCombatStockLoadout.expertiseAt(PlayerClass.FIGHTER, firstLevel - 1) == grade.getLevel() - 1, "Non-stock grade boundary");
			}
			final var available = available(variants, grade, MELEE.get(grade.getLevel() % MELEE.size()));
			final var loaded = available.get(available.size() / 2);
			final var profession = profession(catalog, level, grade.getLevel(), loaded.family());
			final var firstTarget = target(level, 0);
			final var representative = capture(generator, profession, level, loaded, firstTarget, 0);
			fixtures.add(representative);
			grades.add(grade);
			families.add(loaded.family());
			final var other = capture(generator, profession(catalog, level, grade.getLevel() + 1, loaded.family()), level,
				available.getFirst(), target(level, 1), 0);
			alternates.add(other);
			System.out.printf(Locale.ROOT, "TRAINING041_GRADE grade=%s floor=%d class=%d level=%d item=%d family=%s target=%d damage=%.1f interval=%d skills=%s%n",
				grade, firstLevel, representative.actor().classId(), level, loaded.itemId(), loaded.family(),
				representative.npc(), representative.ordinaryDamage(), representative.ordinaryInterval(), representative.skills());
			if (grade == CrystalType.D)
			{
				final var matching = available(variants, CrystalType.D, WeaponType.SWORD).getLast();
				final var weak = available(variants, CrystalType.NONE, WeaponType.SWORD).getFirst();
				final Fixture weakFixture = capture(generator, profession, level, weak, firstTarget, 0);
				final Fixture strongFixture = capture(generator, profession, level, matching, firstTarget, 0);
				check(strongFixture.ordinaryDamage() > weakFixture.ordinaryDamage(), "Legal lower grade did not change native-derived hit");
				check(!strongFixture.ordinaryAction().equals(weakFixture.ordinaryAction()), "Weapon definition alias");
				fixtures.add(weakFixture);
				alternates.add(strongFixture);
				expectRefusal("INSUFFICIENT_EXPERTISE", () -> capture(generator, PlayerClass.FIGHTER, firstLevel - 1, matching, firstTarget, 0));
				System.out.printf("TRAINING041_WEAK_COMPARE weapon=%d/%d damage=%.1f/%.1f%n", weak.itemId(), matching.itemId(),
					weakFixture.ordinaryDamage(), strongFixture.ordinaryDamage());
			}
			if (grade == CrystalType.B)
			{
				final var conditional = available(variants, grade, WeaponType.RAPIER).stream()
					.filter(variant -> !variant.modeled() && variant.family() == WeaponType.RAPIER).findFirst().orElseThrow();
				expectRefusal("NATIVE_EQUIP_CONDITION_FAILED", () -> capture(generator, PlayerClass.FIGHTER, level, conditional, firstTarget, 0));
			}
		}
		final Variant bow = available(variants, CrystalType.D, WeaponType.BOW).stream()
			.filter(v -> v.family() == WeaponType.BOW && v.weapon().getReducedMpConsume() == 0).findFirst().orElseThrow();
		final int bowLevel = java.util.stream.IntStream.rangeClosed(1, 85)
			.filter(level -> PhantomCombatStockLoadout.expertiseAt(PlayerClass.FIGHTER, level) == bow.grade().getLevel()).findFirst().orElseThrow();
		final var paid = capture(generator, PlayerClass.FIGHTER, bowLevel, bow, target(bowLevel, 0), 3);
		final var empty = capture(generator, PlayerClass.FIGHTER, bowLevel, bow, target(bowLevel, 0), 0);
		fixtures.add(paid);
		final var paidResult = PhantomCombatScalarTraining.compare(paid, -1, 41).baseline();
		final var emptyResult = PhantomCombatScalarTraining.compare(empty, -1, 41).baseline();
		check(paidResult.attacks().ammunition() > 0 && paidResult.attacks().ammunition() <= 3, "Stock bow debit");
		check(emptyResult.attacks().ammoRefusals() == 1 && emptyResult.itemCost() == 0 && emptyResult.observations().isEmpty(), "No-ammo basic witness");
		check(paid.ordinaryInterval() != fixtures.getFirst().ordinaryInterval(), "Bow and melee timing collapsed");
		check(grades.size() == CrystalType.values().length && families.size() >= 4 && !DatabaseFactory.isInitialized(), "Incomplete actual stock evidence");
		check(fixtures.stream().anyMatch(f -> !f.skills().isEmpty()) && alternates.stream().anyMatch(f -> !f.skills().isEmpty()), "Missing exact skill observations");
		System.out.printf(Locale.ROOT, "TRAINING041_BOW weapon=%d interval=%d paid=%s empty=%s mp=%.1f/%.1f%n",
			bow.itemId(), paid.ordinaryInterval(), paidResult.attacks(), emptyResult.attacks(), paidResult.mp(), emptyResult.mp());
		final Variant novice = available(variants, CrystalType.NONE, WeaponType.SWORD).getFirst();
		final var unbuffed = capture(generator, PlayerClass.MAGE, 14, novice, target(14, 0), 0);
		final var buffed = capture(generator, PlayerClass.MAGE, 14, novice, target(14, 0), 0, true);
		check(buffed.buff() != null && !unbuffed.fingerprint().equals(buffed.fingerprint()), "Missing native buff capture");
		fixtures.add(unbuffed);
		alternates.add(buffed);
		alternates.add(fixtures.getFirst());
		final Variant dagger = available(variants, CrystalType.NONE, WeaponType.DAGGER).getFirst();
		final var wrongFamily = capture(generator, PlayerClass.FIGHTER, 12, dagger, target(12, 0), 0);
		final var swordSkill = fixtures.getFirst().skills().getFirst();
		check(wrongFamily.refusals().stream().anyMatch(refusal -> refusal.rank().skillId() == swordSkill.id()
			&& refusal.reason().equals("UNSUPPORTED_EFFECT_OR_COST")), "Wrong-family skill did not fail native weapon admission");
		System.out.printf("TRAINING041_BUFF class=%d level=%d item=%d buff=%s%n",
			buffed.actor().classId(), buffed.actor().level(), novice.itemId(), buffed.buff());

		final var modelA = new PhantomCombatTrainingCampaign(generator, fixtures, 41041, TIME);
		final var modelB = new PhantomCombatTrainingCampaign(generator, alternates, 41042, TIME + 1000);
		final var sharedRoot = root.resolve("shared041");
		final var shared = PhantomCombatSharedTraining.graded(sharedRoot, datapack, generator);
		if (replay)
		{
			final var coldA = shared.run(modelA, 512);
			final var coldB = shared.run(modelB, 544);
			check(coldA.newlyAccepted() == 0 && coldB.newlyAccepted() == 0 && coldA.campaignReceipts() > 0
				&& coldB.campaignReceipts() > 0 && hasEvidence(coldB, ActionKind.BASIC_ATTACK) && hasEvidence(coldB, ActionKind.SKILL)
				&& !DatabaseFactory.isInitialized(), "Separate JVM replay differs");
			System.out.printf(Locale.ROOT, "TRAINING041_PROCESS_REPLAY A=%d/%d B=%d/%d seconds=%.3f%n",
				coldA.trials(), coldA.campaignReceipts(), coldB.trials(), coldB.campaignReceipts(), (System.nanoTime() - started) / 1e9);
			return;
		}
		final var old = new PhantomCombatSharedTraining(root.resolve("legacy-domain041"), datapack, generator);
		check(!shared.domainFingerprint().equals(old.domainFingerprint()), "Old 040 domain aliased by graded semantics");
		try { old.run(modelA, 32); throw new AssertionError("Legacy domain accepted graded corpus"); }
		catch (IOException expected) { check(expected.getMessage().contains("incompatible"), expected.getMessage()); }
		final var a = shared.run(modelA, 512);
		final var b = shared.run(modelB, 512);
		check(a.trials() == 512 && b.trials() == 512 && a.visits().stream().noneMatch(visits -> visits == 0)
			&& b.visits().stream().noneMatch(visits -> visits == 0), "Graded pair coverage incomplete");
		check(hasEvidence(a, ActionKind.BASIC_ATTACK) && hasEvidence(b, ActionKind.BASIC_ATTACK)
			&& hasEvidence(a, ActionKind.SKILL) && hasEvidence(b, ActionKind.SKILL), "An action kind did not produce actual observations");
		check(b.before().stream().anyMatch(cell -> cell.coverage() > 0), "Second campaign did not reuse exact first-campaign evidence");
		final var compacted = shared.compact();
		final var readback = PhantomCombatSharedTraining.graded(sharedRoot, datapack, generator);
		final var replayA = readback.run(modelA, 512);
		final var replayB = readback.run(modelB, 512);
		check(replayA.newlyAccepted() == 0 && replayB.newlyAccepted() == 0
			&& replayA.campaignReceipts() == a.campaignReceipts() && replayB.campaignReceipts() == b.campaignReceipts(), "Compacted replay diverged");
		check(replayB.after().equals(b.after()), "Cold forecasts diverged");
		final var resumed = readback.run(modelB, 544);
		check(resumed.trials() == 544 && resumed.newlyAccepted() > 0, "Cold resume did not advance");
		System.out.printf(Locale.ROOT, "TRAINING041_CAMPAIGNS A=%d/%d/%d/%s B=%d/%d/%d/%s resumed=%d/%d compact=%s storage=%s seconds=%.3f pairsPerSecond=%.1f domain=%s%n",
			a.trials(), a.campaignReceipts(), a.visits().size(), a.outcomes(),
			b.trials(), b.campaignReceipts(), b.visits().size(), b.outcomes(),
			resumed.trials(), resumed.newlyAccepted(), compacted, resumed.store(), (System.nanoTime() - started) / 1e9,
			1024e9 / (a.elapsedNanos() + b.elapsedNanos()), shared.domainFingerprint());
		check(!DatabaseFactory.isInitialized(), "Campaign initialized JDBC");
	}

	private static boolean hasEvidence(PhantomCombatSharedTraining.Summary summary, ActionKind kind)
	{
		return summary.after().stream().anyMatch(cell -> cell.skill().kind() == kind && cell.forecast().episodes() > 0);
	}

	private static List<Variant> available(List<Variant> variants, CrystalType grade, WeaponType family)
	{
		final var legal = variants.stream().filter(v -> v.grade() == grade && v.mayModelAfterEquipCheck())
			.filter(v -> v.weapon().isTradeable()).toList();
		final var preferred = legal.stream().filter(v -> v.family() == family).toList();
		return preferred.isEmpty() ? legal.stream().filter(v -> v.family() == WeaponType.SWORD && v.modeled()).toList() : preferred;
	}

	private static PlayerClass profession(PhantomCombatContextCatalog catalog, int level, int ordinal, WeaponType family)
	{
		final boolean kamael = family == WeaponType.RAPIER || family == WeaponType.ANCIENTSWORD;
		final var choices = catalog.professions().keySet().stream().sorted()
			.filter(classId -> catalog.band(classId, level) > 0).map(PlayerClass::getPlayerClass)
			.filter(profession -> profession.level() == (level < 20 ? 0 : level < 40 ? 1 : level < 76 ? 2 : 3))
			.filter(profession -> profession.getRace() != Race.DARK_ELF && (profession.getRace() == Race.KAMAEL) == kamael).toList();
		return choices.get(Math.floorMod(ordinal * 7, choices.size()));
	}

	private static NpcTemplate target(int level, int index)
	{
		final var candidates = NpcData.getInstance().getTemplates(npc -> npc.isType("Monster")
			&& npc.isTargetable() && !npc.isQuestMonster() && !npc.isUndying()
			&& npc.getLevel() <= level - 2 && npc.getLevel() >= level - 7)
			.stream().sorted(Comparator.comparingInt(NpcTemplate::getId)).toList();
		return candidates.get(index);
	}

	private static Fixture capture(PhantomCombatScenarioGenerator generator, PlayerClass profession, int level,
		Variant weapon, NpcTemplate target, int ammunition) throws Exception
	{
		return capture(generator, profession, level, weapon, target, ammunition, false);
	}

	private static Fixture capture(PhantomCombatScenarioGenerator generator, PlayerClass profession, int level,
		Variant weapon, NpcTemplate target, int ammunition, boolean buffed) throws Exception
	{
		final var npc = new Monster(target);
		try (var managed = new Managed(profession); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player player = managed.player;
			PhantomPickup109Checks.setupStockActor(player, level);
			SkillTreeData.getInstance().getAllAvailableSkills(player, profession, false, true, false).stream()
				.filter(skill -> skill != null && (buffed || skill.isPassive() || PhantomNativeCombatCapability.mechanics(skill) != null))
				.forEach(skill -> player.addSkill(skill, false));
			check(player.getExpertiseLevel() == PhantomCombatStockLoadout.expertiseAt(profession, level), "Actual learned Expertise mismatch");
			if (ammunition > 0)
			{
				final var arrow = java.util.Arrays.stream(ItemData.getInstance().getAllItems()).filter(java.util.Objects::nonNull)
					.filter(item -> item.getItemType() == EtcItemType.ARROW && item.getCrystalTypePlus() == weapon.weapon().getCrystalTypePlus())
					.min(Comparator.comparingInt(item -> item.getId())).orElseThrow();
				item(player, arrow.getId(), ammunition);
			}
			final var held = item(player, weapon.itemId(), 1);
			player.getInventory().equipItem(held);
			player.refreshExpertisePenalty();
			check(player.getActiveWeaponInstance() == held, "Native inventory rejected selected fixture weapon");
			player.setXYZ(7050, 3711, -2640);
			npc.setXYZ(weapon.family() == WeaponType.BOW ? 7170 : 7058, 3711, -2640);
			player.setCurrentHpMp(player.getMaxHp(), player.getMaxMp());
			SkillRef buff = null;
			if (buffed)
			{
				player.setTarget(player);
				final var skill = generator.gradedActor(profession.getId(), level, weapon).candidates().stream()
					.filter(candidate -> candidate.ability() == PhantomCombatScenarioGenerator.Ability.SELF_OR_ALLY_BUFF)
					.map(candidate -> player.getKnownSkill(candidate.rank().skillId())).filter(java.util.Objects::nonNull)
					.filter(candidate -> !candidate.hasNegativeEffect() && !candidate.hasCastPreconditions() && !candidate.hasItemCastPreconditions()
						&& candidate.checkCondition(player, player, false) && candidate.checkCondition(player, player, true))
					.findFirst().orElseThrow();
				PlayerNativeWork.run(player, "TEST041_EFFECT_CAPTURE", () -> skill.applyEffects(player, player));
				buff = new SkillRef(skill.getId(), skill.getLevel());
			}
			try { return PhantomCombatScalarTraining.captureGraded(generator, player, npc, buff); }
			catch (IllegalArgumentException refused)
			{
				System.out.printf(Locale.ROOT, "TRAINING041_REFUSAL class=%d level=%d item=%d npc=%d elemental=%d raid=%s targetable=%s reason=%s%n",
					profession.getId(), level, weapon.itemId(), npc.getId(), player.getAttackElement(), npc.isRaid(), npc.isTargetable(), refused.getMessage());
				throw refused;
			}
		}
		finally { npc.deleteMe(); }
	}

	private static Item item(Player player, int id, int count)
	{
		final var item = new Item(id)
		{
			@Override public void updateDatabase(boolean force) { }
		};
		item.setCount(count);
		check(player.getInventory().addItem(ItemProcessType.REWARD, item, player, null) == item, "Fixture item insertion failed");
		return item;
	}

	@FunctionalInterface
	private interface CaptureAttempt { void run() throws Exception; }

	private static void expectRefusal(String reason, CaptureAttempt attempt) throws Exception
	{
		try { attempt.run(); throw new AssertionError("Expected refusal " + reason); }
		catch (IllegalArgumentException expected) { check(reason.equals(expected.getMessage()), "Unexpected refusal " + expected.getMessage()); }
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
