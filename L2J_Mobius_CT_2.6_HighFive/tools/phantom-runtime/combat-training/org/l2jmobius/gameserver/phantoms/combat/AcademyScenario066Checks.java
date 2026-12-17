package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Functional receipts from short private stock scenes. No candidate is published. */
public final class AcademyScenario066Checks
{
	public static void main(String[] args)
	{
		if (args.length == 1 && args[0].equals("scout-budget")) { scoutBudget(); return; }
		int status = 0;
		try
		{
			final Path game = args.length > 0 ? Path.of(args[0]) : Path.of(".");
			final Path geo = args.length > 1 ? Path.of(args[1]) : game.resolve("data/geodata");
			AcademyActors.bootstrap(game, geo);
			if (args.length == 3 && args[2].equals("specialized")) { specialized(); }
			else if (args.length == 3 && args[2].equals("linked")) { linkedBasics(); }
			else if (args.length == 3 && args[2].equals("private-servitor-exit")) { privateServitorExit(39, 20, 1128, 1, 14479); }
			else if (args.length == 3 && args[2].equals("private-servitor-14128")) { privateServitorExit(96, 80, 1111, 18, 14128); }
			else { run(); }
		}
		catch (Throwable failure) { failure.printStackTrace(); status = 1; }
		finally { ThreadPool.shutdown(); StockCombatTrainingCapture.requireDatabaseFree(); }
		System.exit(status);
	}

	private static void run() throws Exception
	{
		final var before = new AcademyActors.WorldBaseline();
		final var party = new AcademyCampaign.Recipe("coliseum", new int[] { 10, 0 }, new int[0], 9, 1, 402, "good", 8, false);
		for (int id : List.of(1011, 1177, 1068, 249))
		{
			try (var actors = open(party, "ordinary", 0))
			{
				final Player caster = actors.left().getFirst();
				final var patient = actors.left().get(1);
				check(caster.getParty() != null && caster.getParty().getMembers().equals(actors.left()) && patient.getParty() == caster.getParty(), "native uneven party");
				final var skill = caster.getKnownSkill(id);
				check(skill != null, "stock class book " + id);
				final var result = AcademyScenario066.measure(actors, party, skill, AcademyScenario066.target(skill), AcademyKnowledge.empty(), () -> false);
				final String operation = switch (id) { case 249 -> "P_ATK"; case 1068 -> "STATUS"; default -> "HP"; };
				check(result.atoms().stream().anyMatch(a -> a.skillId() == id && a.ownerId() == caster.getObjectId() && a.ownerEpoch() == caster.getNativeWorkOwner().epoch()
					&& a.rank() == skill.getLevel() && a.operation().equals(operation) && (id == 1177 ? a.before() > a.after() : a.after() > a.before())),
					"stock " + id + " " + operation + " " + result.outcome() + " " + result.atoms());
				if (id != 249) { check(result.atoms().stream().anyMatch(a -> a.operation().equals("MP_COST") && a.before() > a.after()), "paid cast " + id); }
				if (id == 1177) { check(result.atoms().stream().noneMatch(a -> a.operation().startsWith("REMOVED_SKILL_")), "ordinary attack cannot claim cleanse"); }
				if (id == 249)
				{
					final var weapon = caster.getActiveWeaponInstance();
					final var equipped = AcademyScenario066.stats(caster);
					PlayerNativeWork.run(caster, "ACADEMY_EQUIP_CHECK", () ->
					{
						caster.getInventory().unEquipItemInBodySlot(weapon.getTemplate().getBodyPart());
						check(!weapon.isEquipped() && !equipped.equals(AcademyScenario066.stats(caster)), "stock unequip stat comparison");
						caster.getInventory().equipItem(weapon);
						check(caster.getActiveWeaponInstance() == weapon && equipped.equals(AcademyScenario066.stats(caster)), "stock re-equip stat comparison");
					});
				}
				final var job = new AcademyCampaignPlan.Job(0, 0, 0, true, party, AcademyObjectivePlan.Phase.FIT);
				final String proof = AcademyCampaignWorker.encode("a".repeat(64), job, result);
				check(AcademyCampaignWorker.decode(proof, "a".repeat(64), job).atoms().equals(result.atoms()), "typed proof round-trip");
				System.out.println("ACADEMY_066_MEASURED skill=" + id + " atoms=" + result.atoms().stream().map(AcademyEffectTrace.Atom::operation).toList());
			}
		}
		final var corpse = new AcademyCampaign.Recipe("coliseum", new int[] { 15, 0 }, new int[0], 20, 1, 406, "good", 12, false);
		try (var actors = open(corpse, "ordinary", 0))
		{
			final var skill = actors.left().getFirst().getKnownSkill(1016);
			final var result = AcademyScenario066.measure(actors, corpse, skill, AcademyScenario066.Target.DEAD_ALLY, AcademyKnowledge.empty(), () -> false);
			check(result.atoms().stream().anyMatch(a -> a.operation().equals("DEAD") && a.before() == 1 && a.after() == 0)
				&& !actors.left().get(1).isDead(), "native resurrection " + result.outcome() + " " + result.atoms());
		}
		final var solo = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 24, 1, 108, "ordinary", 8, false);
		try (var scene = open(solo, "blue", 2375))
		{
			final var mob = scene.monsters().getFirst();
			final var actor = scene.left().getFirst();
			check(mob.isChampion() && scene.contains(actor.getSummon()), "champion and linked wolf");
			final var result = AcademyScenario066.measure(scene, solo, null, AcademyScenario066.Target.ENEMY, AcademyKnowledge.empty(), () -> false);
			check(result.atoms().stream().anyMatch(a -> a.handler().equals("BasicAttack") && a.targetId() == mob.getObjectId()), "native ordinary attack " + result);
		}
		final var raid = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 23, 5, 212, "ordinary", 4, false);
		try (var scene = open(raid, "raid:stock", 0))
		{
			final var boss = scene.monsters().getFirst();
			check(boss.isRaid() && scene.monsters().size() == 5 && boss.getMinionList().getSpawnedMinions().size() == 4
				&& scene.monsters().stream().skip(1).allMatch(m -> m.isRaidMinion() && m.getLeader() == boss && scene.contains(m)), "native raid roster");
		}
		final var control = new AcademyCampaign.Recipe("coliseum", new int[] { 15 }, new int[0], 25, 1, 501, "good", 7, false);
		try (var scene = open(control, "ordinary", 0))
		{
			final var skill = scene.left().getFirst().getKnownSkill(1201);
			final var result = AcademyScenario066.measure(scene, control, skill, AcademyScenario066.Target.ENEMY, null, () -> false);
			check(result.atoms().stream().anyMatch(a -> a.skillId() == 1201 && a.targetId() == scene.monsters().getFirst().getObjectId()
				&& (a.operation().equals("STATUS") || a.operation().equals("CONTINUOUS_RESIST"))), "native Dryad Root " + result);
			System.out.println("ACADEMY_066_CONTROL " + result.atoms().stream().map(AcademyEffectTrace.Atom::operation).toList());
		}
		final var cleanse = new AcademyCampaign.Recipe("coliseum", new int[] { 10, 0 }, new int[] { 10 }, 9, 0, 503, "good", 9, false);
		try (var scene = open(cleanse, "ordinary", 0))
		{
			final var skill = scene.left().getFirst().getKnownSkill(1012);
			final var result = AcademyScenario066.measure(scene, cleanse, skill, AcademyScenario066.Target.ALLY, null, () -> false);
			check(result.outcome().equals("UNSUPPORTED_NATIVE_STATUS_SETUP") || result.atoms().stream().anyMatch(a -> a.operation().equals("REMOVED_SKILL_1168")
				&& a.targetId() == scene.left().get(1).getObjectId() && !scene.left().get(1).isAffectedBySkill(1168)), "native Cure Poison " + result);
			System.out.println("ACADEMY_066_CLEANSE " + result.outcome() + " " + result.atoms().stream().map(AcademyEffectTrace.Atom::operation).toList());
		}
		final var linked = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 40, 1, 505, "good", 8, false);
		{
			final var weapon = org.l2jmobius.gameserver.model.item.type.WeaponType.BLUNT;
			final String id = AcademyObjectivePlan.id("n0", 0, 40, 40, 4713, 1, 4713, 1, 180, weapon) + "@o11";
			final var result = AcademyScenario066.runBootstrapped(linked, AcademyObjectivePlan.decode(id), 0, null, () -> false);
			final int source = result.metrics().getOrDefault("primitiveSourceId", 0d).intValue();
			final int owner = result.metrics().getOrDefault("primitiveOwnerId", 0d).intValue();
			check(result.opening().relation().contains("@LINK:") && source != owner && result.metrics().getOrDefault("primitivePetControl", 0d) > 0
				&& result.metrics().getOrDefault("primitiveWeaponFamily", -1d) == weapon.ordinal()
				&& result.metrics().getOrDefault("primitiveOpeningDistance", 0d) >= 160
				&& result.atoms().stream().anyMatch(a -> a.operation().equals("HP") && a.after() > a.before()
				&& a.sourceId() == source && a.ownerId() == owner && a.targetId() == source)
				&& result.atoms().stream().anyMatch(a -> a.operation().equals("MP_COST") && a.targetId() == source && a.before() > a.after()),
				"native Hatchling Bright Heal " + result);
			System.out.println("ACADEMY_066_LINKED " + result.atoms().stream().map(AcademyEffectTrace.Atom::operation).toList());
		}
		org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066Checks.check();
		before.requireRestored("ACADEMY_066_SMOKE_CLEANUP");
		System.out.println("ACADEMY_066_NATIVE_PASS");
	}

	private static AcademyActors open(AcademyCampaign.Recipe r, String encounter, int pet) throws Exception
	{
		return AcademyActors.open(r.arena(), r.leftClasses(), r.rightClasses(), r.level(), r.npcCount(), r.seed(), r.loadout(), pet, 36, null, encounter);
	}

	private static void specialized() throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		final var trap = new AcademyCampaign.Recipe("coliseum", new int[] { 126 }, new int[0], 28, 1, 507, "good", 9, false);
		try (var scene = open(trap, "ordinary", 0))
		{
			final var owner = scene.left().getFirst();
			final var rank = owner.getKnownSkill(514);
			final var result = AcademyScenario066.measure(scene, trap, rank, AcademyScenario066.target(rank), null, () -> false);
			check(result.atoms().stream().anyMatch(a -> a.handler().equals("SummonTrap") && a.operation().equals("TRAP_CREATED") && a.sourceId() == owner.getObjectId()),
				"Warder native Fire Trap " + result);
			System.out.println("ACADEMY_066_TRAP " + result.atoms().stream().map(AcademyEffectTrace.Atom::operation).toList());
		}
		baseline.requireRestored("ACADEMY_066_TRAP_CLEANUP");
		final var potion = AcademyObjectivePlan.decode("n0_0_9_9_2031_1_2031_1_22_sword@o11+1060");
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 9, 1, 510, "good", 9, false);
		final var result = AcademyScenario066.runBootstrapped(recipe, potion, 0, null, () -> false);
		check(result.opening() != null && result.opening().relation().endsWith("@ITEM:1060")
			&& result.atoms().stream().anyMatch(a -> a.operation().equals("ITEM_1060_COST") && a.before() - a.after() == 1)
			&& result.atoms().stream().anyMatch(a -> a.phase().equals("TICK") && a.operation().equals("HP") && a.after() > a.before()),
			"native lesser healing potion, debit and recovery " + result);
		System.out.println("ACADEMY_066_CONSUMABLE " + result.atoms().stream().map(a -> a.phase() + "/" + a.operation()).toList());
		baseline.requireRestored("ACADEMY_066_ITEM_CLEANUP");
		System.out.println("ACADEMY_066_SPECIALIZED_PASS");
	}

	private static void linkedBasics() throws Exception
	{
		final var baseline = new AcademyActors.WorldBaseline();
		for (String link : List.of("p2375", "s1128:1"))
		{
			final int clazz = link.charAt(0) == 'p' ? 0 : 39;
			final int level = clazz == 0 ? 15 : 20;
			final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { clazz }, new int[0], level, 1, 508, "good", 8, false);
			final var family = AcademyActors.weaponFamily(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.getPlayerClass(clazz));
			final var objective = AcademyObjectivePlan.decode(AcademyObjectivePlan.id("n-1", clazz, level, level, 0, 0, 0, 0, 22, family) + "@o11!" + link);
			final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
			final int owner = result.metrics().getOrDefault("primitiveOwnerId", 0d).intValue();
			final int source = result.metrics().getOrDefault("primitiveSourceId", 0d).intValue();
			check(owner > 0 && source != owner && result.opening().relation().contains("@LINK:") && result.atoms().stream().anyMatch(a ->
				a.handler().equals("BasicAttack") && a.phase().equals("HIT") && a.sourceId() == source && a.ownerId() == owner && a.targetId() != source),
				"reserved linked basic " + link + " " + result);
			System.out.println("ACADEMY_066_LINKED_BASIC " + link + " " + result.atoms().stream().map(AcademyEffectTrace.Atom::operation).toList());
			baseline.requireRestored("ACADEMY_066_LINKED_BASIC_CLEANUP");
		}
	}

	private static void scoutBudget()
	{
		final var budget = new AcademyScoutBudget();
		final var sample = new java.util.HashMap<>(java.util.Map.of("server_session", "test", "state", "PHYSICAL_SCOUTS_RUNNING",
			"active", "32", "moving", "25", "pressure_samples", "0", "path_queue", "0", "native_legs_completed", "0",
			"walked_units", "0", "last_progress", "2026-01-01T00:00:00Z"));
		final long start = java.time.Instant.parse(sample.get("last_progress")).getEpochSecond();
		check(budget.sample(sample, start, 8) == 6, "start at six");
		sample.put("last_progress", "2026-01-01T00:02:29Z");
		sample.put("native_legs_completed", "330");
		sample.put("walked_units", "300000");
		check(budget.sample(sample, start + 149, 8) == 6, "observe before increasing");
		sample.put("last_progress", "2026-01-01T00:02:30Z");
		check(budget.sample(sample, start + 150, 8) == 8, "healthy progress");
		sample.put("pressure_samples", "4");
		check(budget.sample(sample, start + 151, 8) == 4, "back off at scout pressure");
		sample.put("pressure_samples", "0");
		check(budget.sample(sample, start + 152, 8) == 6, "restart observation");
		check(budget.sample(sample, start + 181, 8) == 4, "stale report");
		System.out.println("ACADEMY_SCOUT_BUDGET_OK");
	}

	private static void privateServitorExit(int ownerClass, int level, int skill, int skillLevel, int npc) throws Exception
	{
		final var world = AcademyActors.idleBaseline();
		final var rank = AcademyMechanisticModel.rank(skill, skillLevel);
		check(rank != null, "stock servitor rank");
		for (boolean death : List.of(true, false))
		{
			final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { ownerClass }, new int[0], level, 1,
				death ? 76121 : 76122, "good", 8, false);
			try (var scene = AcademyActors.open(recipe, 0, 22, null, "ordinary", true, null, false, rank))
			{
				final var owner = scene.left().getFirst();
				check(AcademyEffectTrace.privateOwner(owner) && owner.getSummon() instanceof Servitor, "private stock servitor");
				final var servitor = (Servitor) owner.getSummon();
				check(servitor.getId() == npc && servitor.isSpawned() && scene.contains(servitor) && !servitor.isDead(), "live servitor in the native roster");
				final var killer = scene.monsters().getFirst();
				PlayerNativeWork.run(owner, List.of(servitor, killer), "ACADEMY_PRIVATE_SERVITOR_EXIT", () ->
				{
					if (death) { check(servitor.doDie(killer) && servitor.isDead(), "native death committed"); }
					else
					{
						servitor.unSummon(owner);
						check(owner.getSummon() == null && !servitor.isSpawned(), "native unsummon cleared roster ownership");
					}
				});
			}
			AcademyActors.requireIdle(world);
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("ACADEMY_PRIVATE_SERVITOR_EXIT death=" + death + " drained=true");
		}
	}

	private static void check(boolean value, String label) { if (!value) { throw new IllegalStateException(label); } }
	private AcademyScenario066Checks() { }
}
