package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Small stock-opening control driven by authenticated 059 demand. */
public final class CombatTraining060Preflight
{
	private static final String PRIOR_CAMPAIGN = "8f0f7ee5e894d33b18b07e87da72e8f2137ae3cff5412c8d218da3e1437c8db9";
	private static final String PRIOR_DEMAND = "1ea9408fef245ac618a2a60a613a8b5ee28a1d1be413ca76687192ce275320bc";
	private static final String SOURCE = "DEMAND_STOCK_RECONSTRUCTED";
	private static final int MAX_RECIPES = 16;
	private static final int CONTACT = 8;
	private static final long CONTROL_SEED = 60;

	private record Recipe(int profession, int level, int weapon, int npc, int npcLevel) { }

	private CombatTraining060Preflight() { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length < 2 || args.length > 3)
			{
				throw new IllegalArgumentException("Expected prior 059 learned directory, isolated stock datapack and optional owned control output");
			}
			final Path control = args.length == 3 ? Path.of(args[2]).toRealPath() : null;
			verify(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath(), control);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void verify(Path prior, Path stock, Path control) throws Exception
	{
		final var envelope = PhantomCombatCampaign059.readEnvelope(prior, PRIOR_CAMPAIGN);
		final var seal = PhantomCombatCampaign059.readSeal(prior, envelope);
		if (!seal.demand().equals(PRIOR_DEMAND)) { throw new IOException("PRIOR_059_DEMAND_PIN"); }
		final var demand = PhantomCombatCampaign059.demand(prior, seal);
		final var frequency = new HashMap<Recipe, Long>();
		long replayable = 0;
		long missingGearOrRank = 0;
		for (var row : demand.rows())
		{
			final var facts = row.facts();
			if (row.fixture() != null) { replayable += row.count(); }
			if (facts.gear().isEmpty() || facts.ranks().isEmpty()) { missingGearOrRank += row.count(); }
			if (facts.weapon() <= 0) { continue; }
			final var recipe = new Recipe(facts.profession(), facts.level(), facts.weapon(), facts.npc(), facts.npcLevel());
			frequency.merge(recipe, row.count(), Long::sum);
		}
		final var recipes = frequency.keySet().stream().sorted(Comparator.comparingLong((Recipe recipe) -> frequency.get(recipe)).reversed()
			.thenComparingInt(Recipe::profession).thenComparingInt(Recipe::level)
			.thenComparingInt(Recipe::weapon).thenComparingInt(Recipe::npc).thenComparingInt(Recipe::npcLevel)).limit(MAX_RECIPES).toList();
		System.out.printf("PRIOR_059 hash=%s observations=%d distinctTuples=%d priorReplayable=%d missingGearOrRank=%d%n",
			seal.demand(), demand.observedRecords(), frequency.size(), replayable, missingGearOrRank);

		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
		final List<String> basic = new ArrayList<>();
		final List<String> magic = new ArrayList<>();
		final List<Recipe> legal = new ArrayList<>();
		boolean qualified = false;
		for (var recipe : recipes)
		{
			final var profession = PlayerClass.getPlayerClass(recipe.profession());
			final String name = recipe.profession() + "/" + recipe.level() + "/" + recipe.weapon() + "/" + recipe.npc();
			try
			{
				final var context = capture(generator, recipe, profession, 1);
				final var actions = context.fixture().actions();
				if (actions.stream().noneMatch(action -> action.id() == 0)) { throw new AssertionError("NATIVE_BASIC_MISSING"); }
				final boolean openingSkill = actions.stream().anyMatch(action -> action.id() != 0 && action.magic() == profession.isMage());
				if (!openingSkill) { throw new IllegalArgumentException("MISSING_EXPECTED_DIRECT_SKILL"); }
				if (!capture(generator, recipe, profession, 1).key().equals(context.key()))
				{ throw new AssertionError("STOCK_RECAPTURE_CHANGED"); }
				for (int opening = 0; opening < actions.size(); opening++)
				{
					final var result = context.simulate(opening, CONTROL_SEED);
					if (result.first() != actions.get(opening).id() || !result.equals(context.simulate(opening, CONTROL_SEED)))
					{ throw new AssertionError("DIRECT_OPENING_REPLAY_CHANGED"); }
				}
				final String ranks = actions.stream().map(action -> action.id() + "/" + action.rank()).collect(Collectors.joining(","));
				System.out.printf("%s %s count=%d distance=%d fullHp=%s fullMp=%s direct=%s key=%s%n",
					SOURCE, name, frequency.get(recipe), CONTACT, context.fixture().hp(), context.fixture().mp(), ranks, context.key());
				(profession.isMage() ? magic : basic).add(name);
				legal.add(recipe);
				if (control != null && !qualified) { qualified = CombatTraining060Control.confirm(context, control); }
			}
			catch (IllegalArgumentException refusal)
			{
				System.out.printf("%s %s count=%d refused=%s%n", SOURCE, name, frequency.get(recipe), refusal.getMessage());
			}
		}
		if (control != null && !qualified)
		{
			qualified = exerciseOpeningUnderPressure(generator, legal, control);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		if (basic.isEmpty() || magic.isEmpty()) { throw new AssertionError("STOCK_OPENINGS basic=" + basic + " magic=" + magic); }
		if (control != null && !qualified) { throw new AssertionError("CONTROL_060_NO_QUALIFIED_OPENING"); }
		System.out.printf("PASS 060 stock preflight full-resource direct-only controls basic=%d magic=%d%n", basic.size(), magic.size());
	}

	private static boolean exerciseOpeningUnderPressure(PhantomCombatScenarioGenerator generator, List<Recipe> legal, Path control) throws Exception
	{
		// A stock actor can enter its next ordinary encounter after prior damage. This exact state stays in the isolated control.
		for (double hpFraction : List.of(.30, .15, .05))
		{
			for (var recipe : legal)
			{
				final var context = capture(generator, recipe, PlayerClass.getPlayerClass(recipe.profession()), hpFraction);
				if (CombatTraining060Control.confirm(context, control)) { return true; }
			}
		}
		return false;
	}

	private static PhantomSoloOpening060.Context capture(PhantomCombatScenarioGenerator generator, Recipe recipe, PlayerClass profession,
		double hpFraction) throws Exception
	{
		if (profession == null) { throw new IllegalArgumentException("UNKNOWN_STOCK_CLASS"); }
		final var item = ItemData.getInstance().getTemplate(recipe.weapon());
		final var weapon = PhantomCombatStockLoadout.describe(item instanceof Weapon held ? held : null,
			PhantomCombatStockLoadout.expertiseAt(profession, recipe.level()));
		if (!weapon.mayModelAfterEquipCheck() || weapon.family().isRanged())
		{ throw new IllegalArgumentException(weapon.family().isRanged() ? "STOCK_AMMUNITION_UNSPECIFIED" : weapon.status()); }
		// Stock contact, native class book, no offhand or charges. Only the recipe identity comes from 059.
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit058(recipe.profession(), recipe.level(),
			weapon, recipe.npc(), CONTACT, 0, 0, 0, (player, npc) ->
		{
			if (npc.getLevel() != recipe.npcLevel()) { throw new IllegalArgumentException("NPC_STOCK_LEVEL_CHANGED"); }
			if (hpFraction < 1)
			{
				player.setCurrentHp(player.getMaxHp() * hpFraction);
				player.getStatus().stopHpMpRegeneration();
			}
			final var context = PhantomUtilityProjection058.captureOpening060(generator, player, npc, true,
				skill -> skill.isDamage() && !PhantomSoloUtility058.inspect(skill).supported());
			final var fixture = context.fixture();
			if (context.phase() != PhantomSoloOpening060.Phase.OPENING || context.pending() != null
				|| fixture.hp() != fixture.maximumHp() * hpFraction || fixture.mp() != context.maximumMp()
				|| fixture.actions().stream().anyMatch(action -> action.kind() != Support.DIRECT_DAMAGE))
			{ throw new AssertionError("FULL_RESOURCE_DIRECT_OPENING"); }
			return context;
		}));
	}
}
