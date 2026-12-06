package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining058Inventory.Actor;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining058Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Focused stock and immutable-history controls for the standalone inventory. */
public final class CombatTraining058InventoryChecks
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			verify(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void verify(String[] args) throws Exception
	{
		if (args.length < 2 || args.length > 3) { throw new IllegalArgumentException("Expected prior dist, isolated stock datapack, optional new fixture coverage path"); }
		final Path dist = Path.of(args[0]).toRealPath();
		final Path stock = Path.of(args[1]).toRealPath();
		final var history = CombatTraining058Inventory.history(dist);
		check(history.gaps().size() == 1289 && history.covered() == 2982, "historical pair denominator");
		check(history.reserve().closed() == 20396 && history.reserve().qualified() == 855, "056 closed and qualified");
		check(history.direct().closed() == 7080 && history.direct().qualified() == 1073, "057 closed and qualified");
		check(history.gaps().contains(new Actor(0, 1)) && !history.gaps().contains(new Actor(10, 1)), "coverage uses exact profession");
		final var direct = history.direct().skills().get(new Actor(10, 1)).get(new SkillRef(1177, 1));
		check(direct != null && direct.planned() > 0 && direct.closed() == direct.planned(), "previous exact rank coverage");

		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		StockCombatTrainingCapture.auditBook058(10, 1, player ->
		{
			check(player.getKnownSkill(1216).getLevel() == 1, "level-one stock Self Heal");
			check(player.getKnownSkill(1011) == null, "future rank is not acquired");
			return null;
		});
		StockCombatTrainingCapture.auditBook058(10, 7, player ->
		{
			final var heal = player.getKnownSkill(1011);
			check(heal != null && heal.getTargetList(player, false, player).equals(List.of(player)), "ONE stock heal allows the caster");
			return null;
		});
		StockCombatTrainingCapture.auditBook058(37, 58, player ->
		{
			final var mana = player.getKnownSkill(417);
			check(mana != null && mana.getHpConsume() > 0 && mana.getTargetList(player, false, player).equals(List.of(player)),
				"learned stock MP recovery targets self and consumes HP");
			return null;
		});
		StockCombatTrainingCapture.auditBook058(29, 30, player ->
		{
			final var recharge = player.getKnownSkill(1013);
			check(recharge != null && !recharge.checkCondition(player, player, false, false), "Recharge refuses a caster who knows Recharge");
			return null;
		});
		final var sword = PhantomCombatStockLoadout.describe((Weapon) ItemData.getInstance().getTemplate(1), 0);
		StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0, (player, target) ->
		{
			check(player.getKnownSkill(92).blockedByStockEquipment(player), "the same rank is unavailable without a shield");
			return null;
		});
		StockCombatTrainingCapture.audit058(4, 20, sword, 20048, 8, 0, 0, 19, (player, target) ->
		{
			final var stun = player.getKnownSkill(92);
			check(player.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LHAND).getId() == 19
				&& !stun.blockedByStockEquipment(player) && stun.checkCondition(player, target, false, false),
				"058 fixture reuses the native shield equipment requirement");
			return null;
		});
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.println("PASS inventory058 historical plan/terminal/ranks, SELF and ONE heal, legal self-MP, Recharge refusal, shield gate");
		if (args.length == 3) { verifyPlan(dist, stock, Path.of(args[2])); }
	}

	private static void verifyPlan(Path dist, Path stock, Path output) throws Exception
	{
		final var cells = CombatTraining058Plan.build(dist, stock, false, 96, output);
		final var kinds = cells.stream().flatMap(cell -> cell.kinds().stream()).collect(Collectors.toSet());
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
		for (var kind : kinds.stream().filter(Support::supported).toList())
		{
			final var cell = cells.stream().filter(value -> value.kinds().contains(kind)).findFirst().orElseThrow();
			final var fixture = CombatTraining058Plan.capture(generator, cell.recipe());
			check(fixture.key().equals(cell.key()) && fixture.actions().stream().map(PhantomUtilityRollout058.Action::rank).toList().equals(cell.ranks()),
				"exact recapture of " + kind);
		}
		check(kinds.containsAll(Set.of(Support.HEAL, Support.DRAIN, Support.MANA_RECOVERY, Support.DEFENSE,
			Support.STUN, Support.ROOT, Support.DAMAGE_STUN, Support.STAT_DEBUFF)), "required utility families in fixture plan: " + kinds);
		final var nativeShots = EnumSet.noneOf(DirectShot.class);
		for (var cell : cells.stream().filter(value -> value.recipe().shotItem() != 0).toList())
		{
			final var recipe = cell.recipe();
			final var fixture = CombatTraining058Plan.capture(generator, recipe);
			final var channel = fixture.channels().physical().mode() != DirectShot.NONE ? fixture.channels().physical() : fixture.channels().magic();
			check(channel.item() == recipe.shotItem() && channel.auto() == ((recipe.shotFlags() & 1) != 0)
				&& channel.charged() == ((recipe.shotFlags() & 2) != 0)
				&& channel.count() == recipe.shotCount() - (channel.charged() ? channel.cost() : 0) && fixture.key().equals(cell.key()),
				"exact native finite shot state for " + channel.mode());
			nativeShots.add(channel.mode());
		}
		check(nativeShots.equals(EnumSet.of(DirectShot.SS, DirectShot.SPS, DirectShot.BSS)), "required finite native shot variants: " + nativeShots);
		verifyPreference(cells, generator);
		System.out.println("PASS inventory058 planner " + cells.size() + " exact fixture cells and representative recaptures " + kinds);
	}

	private static void verifyPreference(List<CombatTraining058Plan.Cell> cells, PhantomCombatScenarioGenerator generator) throws Exception
	{
		final var pressure = new Recipe(4, 20, 11613, 0, 20065, 8, 0, 0, .45, .80);
		final var npc = NpcData.getInstance().getTemplate(pressure.npc());
		check(npc != null && npc.getSoulShot() == 0, "the native NPC spawn template has no soulshots");
		check(cells.stream().anyMatch(cell -> cell.recipe().equals(pressure)), "ordinary stock pressure scene is included in the sealed plan");
		final var fixture = CombatTraining058Plan.capture(generator, pressure);
		final String key = fixture.key();
		try (var workers = new PhantomCombatTrainingWorkers(4))
		{
			final var one = CombatTraining058Course.train(fixture, workers, 1, key);
			check(one.winner() >= 0, "the stock pressure scene produces a paired preference");
			final var action = fixture.actions().get(one.winner());
			check(action.id() == 110 && action.rank() == 1 && action.kind() == Support.DEFENSE, "the preferred stock opening uses Ultimate Defense");
			int confirmed = 0;
			for (int round = 0; round < one.blocks(); round++)
			{
				final int mask = one.witnesses()[round * fixture.actions().size() + one.winner()];
				if (PhantomUtilityRollout058.Witness.confirms(action.kind(), mask)) { confirmed++; }
			}
			check(confirmed > 0, "the preferred defense prevents real projected incoming damage");
			final var four = CombatTraining058Course.train(fixture, workers, 4, key);
			check(one.encode().equals(four.encode()), "one/four lane proof mismatch");
			System.out.printf("UTILITY_PREFERENCE_058 %s %s/%s/%s blocks=%d witnesses=%d key=%s%n", pressure,
				action.id(), action.rank(), action.kind(), one.blocks(), confirmed, key);
		}
	}

	private static void check(boolean passed, String detail)
	{
		if (!passed) { throw new AssertionError(detail); }
	}

	private CombatTraining058InventoryChecks() { }
}
