package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Bounded native proof of ordinary inventory transactions in the private worker. */
public final class AcademyTransientInventory072Checks
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | AssertionError | LinkageError failure)
		{
			failure.printStackTrace(System.err);
		}
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final boolean course = args.length == 5 && args[4].equals("--course-reward");
		require((args.length == 4 || course) && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"AcademyTransientInventory072Checks <owned run> <geo> <engine SHA> <stock SHA> [--course-reward]");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[1]));
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& AcademyKnowledge.enginePin().equals(args[2]) && AcademyKnowledge.stockPin(game, true).equals(args[3]), "exact owned engine and stock");
		System.setProperty("phantom.academy.root", root.toString());
		System.clearProperty("phantom.academy.transientInventory");
		AcademyActors.bootstrap(game, geo);
		final var idle = AcademyActors.idleBaseline();
		if (course)
		{
			checkCourseReward();
			AcademyActors.requireIdle(idle);
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("ACADEMY_COURSE_REWARD_OK transientInventory=false dead=true idle=true credit=NONE");
			return;
		}
		checkWithoutOptIn();
		AcademyActors.requireIdle(idle);
		System.setProperty("phantom.academy.transientInventory", "true");
		checkConversion(PlayerClass.MALE_SOUL_HOUND, 6581, Elementals.FIRE, 5, 720721L);
		AcademyActors.requireIdle(idle);
		checkConversion(PlayerClass.TRICKSTER, 7575, Elementals.WATER, 3, 720722L);
		AcademyActors.requireIdle(idle);
		checkSweep(1, 720723L);
		AcademyActors.requireIdle(idle);
		checkSweep(2, 720727L);
		AcademyActors.requireIdle(idle);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkCourseReward() throws Exception
	{
		require(!AcademyActors.transientInventoryRequested(), "ordinary course without family inventory");
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.MALE_SOUL_HOUND.getId() }, new int[0], 79,
			1, 720720L, "ordinary", 0, 80, null, "ordinary", false))
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			target.disableCoreAI(true);
			final var before = actor.getInventory().getItems().size();
			PlayerNativeWork.run(actor, List.of(target), "ACADEMY_COURSE_REWARD", () ->
				require(target.doDie(actor), "ordinary monster death"));
			require(target.isDead() && !target.isSweepActive() && actor.getInventory().getItems().size() == before,
				"ordinary course did not create a private reward");
		}
	}

	private static void checkWithoutOptIn() throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.MALE_SOUL_HOUND.getId() }, new int[0], 79,
			1, 720720L, "ordinary", 0, 80, null, "ordinary", false))
		{
			final var actor = scene.left().getFirst();
			require(!PlayerNativeWork.transientInventory(actor), "unopted actor");
			try
			{
				Item.createTransientInventoryItem(ItemData.getInstance().getTemplate(6581), actor);
				throw new AssertionError("unopted item allocation");
			}
			catch (IllegalStateException failure)
			{
				require("ACADEMY_TRANSIENT_INVENTORY_ITEM_SCOPE".equals(failure.getMessage()), "exact rejection");
			}
		}
		System.out.println("ACADEMY_TRANSIENT_INVENTORY_COUNTEREXAMPLE_OK");
	}

	private static void checkConversion(PlayerClass profession, int id, byte element, int enchant, long seed) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { profession.getId() }, new int[0], 79,
			1, seed, "ordinary", 0, 80, null, "ordinary", false))
		{
			scene.monsters().getFirst().disableCoreAI(true);
			final var actor = scene.left().getFirst();
			final var inventory = actor.getInventory();
			final var template = (Weapon) ItemData.getInstance().getTemplate(id);
			final var rank = AcademyTactics.trainingSkill(actor, 1473);
			require(PlayerNativeWork.transientInventory(actor) && rank != null && rank.getLevel() == 1
				&& template.getChangeWeaponId() > 0 && template.checkCondition(actor, actor, false), "legal stock fixture");
			final Item[] opening = { null };
			final boolean[] started = { false };
			final int attribute = Elementals.FIRST_WEAPON_BONUS;
			PlayerNativeWork.run(actor, "ACADEMY_TRANSIENT_INVENTORY_CONVERSION", () ->
			{
				final var old = actor.getActiveWeaponInstance();
				if (old != null)
				{
					inventory.unEquipItemInBodySlotAndRecord(old.getTemplate().getBodyPart());
				}
				opening[0] = inventory.addItem(ItemProcessType.REWARD, id, 1, actor, null);
				opening[0].setEnchantLevel(enchant);
				opening[0].setElementAttr(element, attribute);
				inventory.equipItem(opening[0]);
				require(actor.getActiveWeaponInstance() == opening[0], "opening equipment");
				actor.setTarget(actor);
				started[0] = actor.useMagic(rank, false, false);
			});
			require(started[0], "native cast admission");
			final int stockCastMillis = Formulas.calcAtkSpd(actor, rank, rank.getHitTime() + rank.getCoolTime());
			await(() -> !actor.isCastingNow(), stockCastMillis + 3000L);
			final Item converted = actor.getActiveWeaponInstance();
			require(!actor.isCastingNow() && converted != null && converted != opening[0]
				&& converted.getId() == template.getChangeWeaponId() && converted.getOwnerId() == actor.getObjectId()
				&& converted.getCount() == 1 && converted.getEnchantLevel() == enchant && converted.getElemental(element) != null
				&& converted.getElemental(element).getValue() == attribute && inventory.getItems().stream().noneMatch(item -> item == opening[0]),
				"native conversion stockMs=" + stockCastMillis + " casting=" + actor.isCastingNow()
					+ " expected=" + template.getChangeWeaponId() + " equipped=" + (converted == null ? "none" : converted.getId()));
			System.out.printf("ACADEMY_TRANSIENT_INVENTORY_CONVERSION_OK\t%s\t%d\t%d\t%d\t%d\t%d%n",
				profession, id, converted.getId(), enchant, element, attribute);
		}
	}

	private static void checkSweep(int size, long seed) throws Exception
	{
		for (int attempt = 0; attempt < 4; attempt++)
		{
			if (sweep(size, seed + attempt))
			{
				return;
			}
		}
		throw new AssertionError("no spoil settlement in four native attempts");
	}

	private static boolean sweep(int size, long seed) throws Exception
	{
		final int level = 35;
		final int npcId = 20087;
		final int[] classes = size == 1 ? new int[] { PlayerClass.SCAVENGER.getId() }
			: new int[] { PlayerClass.SCAVENGER.getId(), PlayerClass.CLERIC.getId() };
		final var setup = new AcademyScenarioSpec(Collections.nCopies(size, new AcademyScenarioSpec.Actor(level, "ordinary")),
			List.of(), List.of(new AcademyScenarioSpec.Npc(npcId, level, 25)));
		final var recipe = new AcademyCampaign.Recipe("coliseum", classes, new int[0], level, 1, seed, "ordinary", 12, false, seed, setup);
		try (var scene = AcademyActors.open(recipe, 0, 45, null, "ordinary", false, null, false, null))
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final var spoil = AcademyTactics.trainingSkill(actor, 254);
			final var sweep = AcademyTactics.trainingSkill(actor, 42);
			require(spoil != null && sweep != null && target.getId() == npcId && actor.isInParty() == (size > 1)
				&& !target.isSpoiled() && !target.isSweepActive(), "stock spoil starting state");
			target.disableCoreAI(true);
			final var started = new boolean[1];
			PlayerNativeWork.run(actor, List.of(target), "ACADEMY_TRANSIENT_INVENTORY_SPOIL", () ->
			{
				actor.setTarget(target);
				started[0] = actor.useMagic(spoil, false, false);
			});
			require(started[0], "native spoil admission");
			await(() -> !actor.isCastingNow());
			if (target.getSpoilerObjectId() != actor.getObjectId())
			{
				System.out.printf("ACADEMY_TRANSIENT_INVENTORY_SPOIL_RESISTED\t%d\t%d%n", size, seed);
				return false;
			}
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
			while (!target.isDead() && AcademyRaidReinforcement068.hitThatDamages(actor, target, deadline, () -> false) != null)
			{
				// Use the ordinary native damage path until the corpse is created.
			}
			require(target.isDead() && target.isSweepActive() && target.checkSpoilOwner(actor, false), "native corpse claim");
			final var itemIds = target.getSpoilLootItems().stream().map(item -> item.getId()).distinct().sorted().toList();
			require(!itemIds.isEmpty(), "nonempty pending stock reward");
			final var before = itemIds.stream().map(id -> count(scene.left(), id)).toList();
			PlayerNativeWork.run(actor, List.of(target), "ACADEMY_TRANSIENT_INVENTORY_SWEEP", () ->
			{
				actor.setTarget(target);
				started[0] = actor.useMagic(sweep, false, false);
			});
			require(started[0], "native sweep admission");
			await(() -> !actor.isCastingNow() && !target.isSweepActive());
			require(!target.isSweepActive(), "native sweep claim consumed");
			for (int i = 0; i < itemIds.size(); i++)
			{
				require(count(scene.left(), itemIds.get(i)) > before.get(i), "native reward credited to a lawful recipient");
			}
			System.out.printf("ACADEMY_TRANSIENT_INVENTORY_SWEEP_OK\t%d\t%d\t%d\t%s%n", size, seed, npcId, itemIds);
			return true;
		}
	}

	private static long count(List<Player> party, int item)
	{
		return party.stream().mapToLong(player -> player.getInventory().getInventoryItemCount(item, -1)).sum();
	}

	private static void await(BooleanSupplier settled) throws InterruptedException
	{
		await(settled, 7000L);
	}

	private static void await(BooleanSupplier settled, long millis) throws InterruptedException
	{
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
		while (!settled.getAsBoolean() && System.nanoTime() < deadline)
		{
			Thread.sleep(20);
		}
	}

	private static void require(boolean condition, String message)
	{
		if (!condition)
		{
			throw new AssertionError(message);
		}
	}
}
