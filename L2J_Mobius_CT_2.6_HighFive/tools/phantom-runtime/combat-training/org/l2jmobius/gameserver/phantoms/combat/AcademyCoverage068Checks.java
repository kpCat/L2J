package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.instance.DragonRegeneration;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Attribute;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Gear;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Shot;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Status;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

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
			else if (args.length == 3 && args[2].equals("orfen"))
			{
				final var initial = new AcademyActors.WorldBaseline();
				checkOrfen(new AcademyCoverage068(AcademyArena.ids().getFirst()), AcademySkillCurriculum.load());
				initial.requireRestored("ACADEMY_068_ORFEN_CLEANUP");
			}
			else if (args.length == 3 && args[2].equals("dragon"))
			{
				final var initial = new AcademyActors.WorldBaseline();
				checkDragonRegeneration(new AcademyCoverage068(AcademyArena.ids().getFirst()));
				initial.requireRestored("ACADEMY_068_DRAGON_CLEANUP");
			}
			else { check(stock, root); }
		}
		finally { ThreadPool.shutdown(); }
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
		for (String axis : List.of("WEAPON_SA_CANDIDATE", "ARMOR_JEWEL_ID_CANDIDATE", "ITEM_ENCHANT_OPTION_CANDIDATE",
			"SET_SHIELD_CANDIDATE", "PHYSICAL_WEAPON_AUGMENT", "MAGIC_WEAPON_AUGMENT", "RING_AUGMENT", "EARRING_AUGMENT", "NECKLACE_AUGMENT",
			"ENCHANT_CURVE_CANDIDATE", "ELEMENT_STONE_POWER_CANDIDATE", "DYE_CLASS_CANDIDATE",
			"SUPPORT_PROFILE_NONE", "SUPPORT_PROFILE_PARTIAL", "SUPPORT_PROFILE_FULL",
			"ORDINARY_STATUS_SELF", "ORDINARY_STATUS_ALLY", "ORDINARY_STATUS_DEBUFF", "CHANNEL_NATIVE", "EPIC_ORFEN_RETREAT",
			"EPIC_ANTHARAS_REGEN", "EPIC_VALAKAS_REGEN"))
		{ require(export.contains("\nSCENE\t" + axis + "\t"), "stock equipment seeds " + axis); }
		AcademyCourseStorage.seal(root.resolve("coverage-068.tsv"), export, AcademyCoverage068.EXPORT_LIMIT);
		final var coverage = AcademyCoverage068.adaptivePlan(export, coverageLimits(), java.util.Set.of(), java.util.Map.of(), java.util.Map.of());
		final Path frozen = root.resolve("exact-frontier-068.tsv.gz");
		coverage.write(frozen);
		final var reloaded = AcademyCurriculumObjectives.readFrontier(frozen);
		require(reloaded.open().equals(coverage.eligible()) && reloaded.fixtures().size() == coverage.eligible().size()
			&& reloaded.fixtures().keySet().equals(coverage.fixtures().keySet()), "coverage seeds selectable through the frozen frontier");
		System.out.println("ACADEMY_068 EXACT_FRONTIER jobs=" + reloaded.open().size());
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
		checkSupportProfiles(planner, curriculum);
		checkNativeChannel(arena);
		checkOrfen(planner, curriculum);
		checkDragonRegeneration(planner);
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

	private static void checkDragonRegeneration(AcademyCoverage068 planner) throws Exception
	{
		for (int id : new int[] { DragonRegeneration.ANTHARAS, DragonRegeneration.VALAKAS })
		{
			require(DragonRegeneration.phase(id, 750, 1000).band() == 1 && DragonRegeneration.phase(id, 749, 1000).band() == 2
				&& DragonRegeneration.phase(id, 500, 1000).band() == 2 && DragonRegeneration.phase(id, 499, 1000).band() == 3
				&& DragonRegeneration.phase(id, 250, 1000).band() == 3 && DragonRegeneration.phase(id, 249, 1000).band() == 4,
				"stock Dragon regeneration boundaries");
			final double[] measured = new double[2];
			for (int i = 0; i < measured.length; i++)
			{
				final int hp = i == 0 ? 875 : 125;
				final var recipe = planner.dragonScene(id, 2, hp, 68068);
				try (var scene = AcademyActors.open(recipe, 0, 65, null, recipe.setup().encounter()))
				{
					final var boss = scene.monsters().getFirst();
					final var observed = scene.dragonPhase();
					final var active = boss.getEffectList().getBuffInfoBySkillId(observed.skillId());
					require(boss.getId() == id && observed.band() == (i == 0 ? 1 : 4) && active != null && active.getSkill().getLevel() == observed.rank()
						&& active.getEffector() == boss && active.getTime() > 0 && active.isInUse()
						&& !DragonRegeneration.cast(boss), "observed native Dragon phase and stable existing rank");
					measured[i] = observed.hpPerTick();
				}
			}
			require(measured[0] > 0 && measured[1] > measured[0], "native Dragon HP recovery differs by phase");
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_DRAGON_REGEN_OK npc=%d hpPerTick=%.2f->%.2f%n", id, measured[0], measured[1]);
		}
	}

	private static void checkOrfen(AcademyCoverage068 planner, AcademySkillCurriculum curriculum) throws Exception
	{
		final var source = planner.orfenScene(false, 2, 500, 68068);
		final var skill = curriculum.ordinaryBook(12, source.level()).stream().filter(s -> s.getId() == 1231).findFirst().orElseThrow();
		final var setup = Job.decode(new Job(0, 0, 0, false, source).encode()).recipe().setup();
		require(setup.equals(source.setup()), "Orfen fixture codec");
		try (var scene = AcademyActors.open(source, 0, 65, null, "raid:orfen"))
		{
			final var boss = scene.monsters().getFirst();
			final int startX = boss.getX(), startY = boss.getY();
			require(boss.getId() == 29014 && boss.getLevel() == 50 && boss.getMinionList().getSpawnedMinions().size() == 4,
				"Orfen exact stock body and minions");
			final double before = boss.getCurrentHp();
			final var result = AcademyScenario066.measure(scene, source, skill, AcademyScenario066.Target.ENEMY, null, () -> false);
			require(result.outcome().equals("MEASURED") && result.atoms().stream().anyMatch(a -> a.handler().equals("OrfenRetreat")),
				"native Orfen phase observation: " + result.outcome() + " hp=" + before + "->" + boss.getCurrentHp()
					+ "/" + boss.getMaxHp() + " phase=" + scene.orfenPhase() + " atoms=" + result.atoms().stream()
						.map(a -> a.operation() + "=" + (a.after() - a.before())).toList());
			final double distance = Math.hypot(boss.getX() - startX, boss.getY() - startY);
			final var phase = scene.orfenPhase();
			require(phase.nest() && phase.retreats() == 1 && distance >= 32 && phase.lastRetreatHpFraction() < 0.5 && scene.contains(boss),
				"real damage triggers one stock retreat within private instance " + phase + " distance=" + distance);
			System.out.printf(java.util.Locale.ROOT, "ACADEMY_068 NATIVE_ORFEN_RETREAT_OK minions=%d distance=%.1f hpFraction=%.6f%n",
				boss.getMinionList().getSpawnedMinions().size(), distance, phase.lastRetreatHpFraction());
		}
		final var recovering = planner.orfenScene(true, 2, 1000, 68068);
		try (var scene = AcademyActors.open(recovering, 0, 65, null, "raid:orfen-nest"))
		{
			final var boss = scene.monsters().getFirst();
			final int startX = boss.getX(), startY = boss.getY();
			require(scene.orfenPhase().nest(), "native Orfen nest snapshot");
			final long due = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(13);
			while (scene.orfenPhase().returns() == 0 && System.nanoTime() < due) { Thread.sleep(50); }
			require(!scene.orfenPhase().nest() && scene.orfenPhase().returns() == 1
				&& Math.hypot(boss.getX() - startX, boss.getY() - startY) >= 32 && scene.contains(boss), "stock recovery timer returns Orfen to roaming");
			System.out.println("ACADEMY_068 NATIVE_ORFEN_RECOVERY_OK");
		}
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
		return AcademyCampaignPlan.Limits.parse(new String[] { "16", "1", "8", "90", "128", "1536", "1", "68068",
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
		final var plan = new AcademyAdaptivePlanner(limits.freeze(compiled.selected()), read.open(), null, read.closed(), read.fixtures());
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
