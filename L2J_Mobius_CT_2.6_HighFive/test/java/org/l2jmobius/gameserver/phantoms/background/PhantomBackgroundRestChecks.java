/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.background;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchRequest;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchResult;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.ReserveCause;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.InventoryFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemLocation;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemObject;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Loadout;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Vitals;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.tests.phantoms.PhantomAssertions;
import org.l2jmobius.tests.phantoms.PhantomTestContext;

public final class PhantomBackgroundRestChecks
{
	private PhantomBackgroundRestChecks() { }

	public static BatchResult projectFarmWindow(PhantomBackgroundState state, PhantomGoal goal,
		PhantomBackgroundAuthority.FarmInput input, PhantomNativeContext context, boolean recovery)
	{
		return PhantomBackgroundService.evaluateOrdinaryFarm(new PhantomBackgroundModel(), state, goal, input, context.afterPolicy(),
			true, recovery ? context.afterRest() : null);
	}

	public static byte[] encodeRestAttachment(PhantomNativeContext context, long scalarVersion)
	{
		return PhantomBackgroundRest.encode(context, scalarVersion);
	}

	public static boolean hasRest(PhantomNativeContext context)
	{
		return context != null && context.afterRest() != null;
	}

	public static boolean needsNativeRecovery(PhantomBackgroundState state, PhantomBackgroundAuthority.FarmInput input,
		PhantomNativeContext context)
	{
		return PhantomBackgroundRest.recoveryNeeded(PhantomBackgroundRest.need(state, input, context.afterRest(),
			context.afterPolicy().maximumBatchMillis()));
	}

	public static void verify(PhantomBackgroundState stock)
	{
		final var depleted = new Vitals(100, 500, 0, 400, 4, 10);
		final var rates = new PhantomBackgroundRest.Facts(3000, 2.25, 1.5, 200, 20);
		final var expected = new Vitals(145, 500, 20, 400, 4, 10);
		PhantomAssertions.assertEquals(expected, rates.recover(depleted), "Only 20 paid stock ticks, respecting reduced MP cap.");
		final var capped = new Vitals(240, 500, 22, 400, 4, 10);
		PhantomAssertions.assertEquals(capped, rates.recover(capped), "REST must leave existing above-cap vitals untouched.");
		PhantomAssertions.assertEquals(depleted, new PhantomBackgroundRest.Facts(3000, 0, 0, 500, 400).recover(depleted), "Zero rates created health or mana.");
		final var dead = new Vitals(0, 500, 0, 400, 0, 10);
		PhantomAssertions.assertEquals(dead, rates.recover(dead), "REST healed a corpse.");
		final var traveling = stock.after(stock.progress(), stock.vitals(), stock.position(), stock.inventory(), stock.autoGetSkills(),
			new Clock(stock.clock().rngState(), 1000, 0), stock.receipt());
		PhantomAssertions.assertFalse(PhantomBackgroundRest.quiet(traveling), "Paid travel allowed simultaneous REST.");
		final var fighting = stock.after(stock.progress(), stock.vitals(), stock.position(), stock.inventory(), stock.autoGetSkills(),
			new Clock(stock.clock().rngState(), 0, 1000), stock.receipt());
		PhantomAssertions.assertFalse(PhantomBackgroundRest.quiet(fighting), "Paid encounter time allowed simultaneous REST.");
	}

	public static void verifyResourceRefusals(PhantomBackgroundState stock, PhantomBackgroundAuthority.FarmInput input)
	{
		final var v = stock.vitals();
		final var facts = new PhantomBackgroundRest.Facts(3000, 1, 1, (int) v.maximumHp(), (int) v.maximumMp());
		final var captured = stock.loadout();
		final var costly = new Loadout(captured.selectedSkillId(), captured.selectedSkillLevel(), 0,
			(int) v.maximumMp() + 1, 0, 0, 0, 0);
		final var missingItem = new Loadout(captured.selectedSkillId(), captured.selectedSkillLevel(), 1,
			captured.skillMpPerEncounter(), 0, 0, 999999, 1);
		PhantomAssertions.assertEquals(PhantomBackgroundRest.Need.UNSUPPORTED_ENCOUNTER, PhantomBackgroundRest.need(withLoadout(stock, costly), input, facts, 60_000),
			"Impossible MP cost was mistaken for a recoverable reserve.");
		PhantomAssertions.assertEquals(PhantomBackgroundRest.Need.MANDATORY_ITEMS, PhantomBackgroundRest.need(withLoadout(stock, missingItem), input, facts, 60_000),
			"A missing item was mistaken for a recoverable MP reserve.");
	}

	public static void verifyFarmRecovery(PhantomTestContext context, BatchRequest physical, BatchRequest caster,
		PhantomBackgroundSimulationPolicy minute, PhantomBackgroundSimulationPolicy continuation,
		PhantomBackgroundSimulationPolicy tailBudget, PhantomBackgroundSimulationPolicy subTickBudget)
	{
		final var mana = new PhantomBackgroundRest.Facts(3_000, 0, 12, 100, 100);
		final var baseline = farm(caster, continuation, null);
		final var paid = farm(caster, continuation, mana);
		PhantomAssertions.assertEquals(1, baseline.normalVictories(), "Baseline did not reach a paid victory followed by an MP reserve.");
		PhantomAssertions.assertEquals(ReserveCause.MP, baseline.farmWindow().reserveCause(), "Actual cast MP reserve was not distinguished.");
		PhantomAssertions.assertEquals(2, paid.normalVictories(), "Two affordable casts did not settle after the paid MP reserve.");
		assertRecovery(paid, 2, 6_000, 1);
		PhantomAssertions.assertEquals(40d, paid.farmWindow().recovery().before().currentMp(), "First cast did not spend its exact MP.");
		PhantomAssertions.assertEquals(64d, paid.farmWindow().recovery().after().currentMp(), "Paid standing ticks did not use the pinned MP rates.");
		PhantomAssertions.assertEquals(4d, paid.vitals().currentMp(), "The second cast did not spend its exact MP.");
		PhantomAssertions.assertEquals(6L, paid.settlement().experience(), "Recovery must not pay EXP.");
		PhantomAssertions.assertEquals(4L, paid.settlement().skillPoints(), "Recovery must not pay SP.");
		PhantomAssertions.assertEquals(Map.of(57, 4L), paid.settlement().creditedLoot(), "Recovery must not pay any loot.");
		PhantomAssertions.assertEquals(paid, farm(caster, continuation, mana), "Re-evaluation changed paid ticks or rewards.");

		final var tail = farm(caster, tailBudget, mana);
		assertRecovery(tail, 2, 6_000, 0);
		PhantomAssertions.assertEquals(baseline.settlement(), tail.settlement(), "A terminal recovery tail duplicated the first reward.");
		PhantomAssertions.assertEquals(baseline.nextRngState(), tail.nextRngState(), "A terminal recovery tail rolled unpaid loot.");
		PhantomAssertions.assertEquals(64d, tail.vitals().currentMp(), "A terminal recovery tail was not retained.");
		final var nextBaseline = farm(after(caster, baseline), continuation, null);
		final var nextPaid = farm(after(caster, tail), continuation, null);
		PhantomAssertions.assertFalse(nextBaseline.mutated(), "The equal-clock baseline should require a separate REST before another win.");
		PhantomAssertions.assertTrue(nextPaid.normalVictories() > 0, "A paid tail did not enable the next historical minute.");
		PhantomAssertions.assertTrue(nextPaid.progress().experience() > nextBaseline.progress().experience()
			&& nextPaid.progress().skillPoints() > nextBaseline.progress().skillPoints() && !nextPaid.dead(),
			"Equal elapsed windows did not produce more earned progress after a paid recovery tail.");

		PhantomAssertions.assertEquals(farm(caster, subTickBudget, null), farm(caster, subTickBudget, mana), "Sub-tick remainder cannot pay standing recovery.");
		final var unusableCap = new PhantomBackgroundRest.Facts(3_000, 0, 12, 100, 55);
		final var noGain = new PhantomBackgroundRest.Facts(3_000, 0, .02, 100, 100);
		final var staleRates = new PhantomBackgroundRest.Facts(3_000, 0, 12, 100, 100,
			PlayerConfig.HP_REGEN_MULTIPLIER, PlayerConfig.MP_REGEN_MULTIPLIER + 1);
		for (var refused : List.of(unusableCap, noGain, staleRates))
		{
			PhantomAssertions.assertEquals(baseline, farm(caster, continuation, refused), "Unusable native standing facts changed baseline settlement.");
		}
		final var vitals = caster.state().vitals();
		final var empty = caster.state().after(caster.state().progress(), new Vitals(vitals.currentHp(), vitals.maximumHp(),
			0, vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp()), caster.state().position(), caster.state().inventory(),
			caster.state().autoGetSkills(), caster.state().clock(), caster.state().receipt());
		final var firstBlocked = farm(rebase(caster, empty), continuation, mana);
		PhantomAssertions.assertFalse(firstBlocked.mutated(), "A minute without a prior win must use standalone REST.");
		PhantomAssertions.assertEquals(null, firstBlocked.farmWindow().recovery(), "A pure REST minute was mislabeled FARM.");

		final int upkeepId = 999999;
		final var upkeepStock = caster.state().after(caster.state().progress(), vitals, caster.state().position(),
			InventoryFacts.sorted(List.of(upkeepId), List.of(new ItemObject(1, upkeepId, 1, true, ItemLocation.INVENTORY)),
				"mandatory-upkeep", 0, 100, 1, 100),
			caster.state().autoGetSkills(), caster.state().clock(), caster.state().receipt());
		final var upkeep = withLoadout(upkeepStock, new Loadout(1177, 1, 1, 60, 0, 0, upkeepId, 1));
		final var restCannotSupply = farm(rebase(caster, upkeep), minute, mana);
		PhantomAssertions.assertEquals(1, restCannotSupply.normalVictories(), "The one available mandatory item did not pay one encounter.");
		PhantomAssertions.assertEquals(ReserveCause.MANDATORY_ITEMS, restCannotSupply.farmWindow().reserveCause(), "Mandatory supply was classified as MP.");
		PhantomAssertions.assertEquals(null, restCannotSupply.farmWindow().recovery(), "Standing recovery tried to replace missing supply.");

		final var physicalBaseline = farm(physical, minute, null);
		final var health = new PhantomBackgroundRest.Facts(3_000, 22, 0, 100, 100);
		final var physicalPaid = farm(physical, minute, health);
		PhantomAssertions.assertTrue(physicalBaseline.dead(), "Baseline physical input must cross the survival reserve.");
		PhantomAssertions.assertFalse(physicalPaid.dead(), "Paid HP recovery did not protect continuation.");
		PhantomAssertions.assertTrue(physicalPaid.normalVictories() > physicalBaseline.normalVictories(), "Paid HP recovery did not enable additional real victories.");
		final var phase = physicalPaid.farmWindow().recovery();
		PhantomAssertions.assertTrue(phase.before().currentHp() < phase.after().currentHp(), "HP proof contains no gain.");
		PhantomAssertions.assertEquals(phase.before().currentCp(), phase.after().currentCp(), "Recovery changed CP.");
		assertRecovery(physicalPaid, 1, 3_000, physicalPaid.normalVictories() - 1);
		context.record("046.paired-model-caster", "baseline=" + baseline.farmWindow() + "; paid=" + paid.farmWindow() + "; tail=" + tail.farmWindow());
		context.record("046.paired-model-physical", "baseline=" + physicalBaseline.farmWindow() + "; paid=" + physicalPaid.farmWindow());
	}

	private static BatchResult farm(BatchRequest request, PhantomBackgroundSimulationPolicy policy, PhantomBackgroundRest.Facts facts)
	{
		return new PhantomBackgroundModel().evaluate(request, policy, null, 1, 1, false, _ -> 0, Long.MAX_VALUE, true, facts);
	}

	private static BatchRequest rebase(BatchRequest request, PhantomBackgroundState state)
	{
		return new BatchRequest(state, request.target(), request.rewardPolicy(), request.deathPolicy(), request.experienceTable(),
			request.levelForExperience(), false, request.mechanics());
	}

	private static BatchRequest after(BatchRequest request, BatchResult batch)
	{
		final var current = request.state();
		return rebase(request, current.after(batch.progress(), batch.vitals(), current.position(), current.inventory(),
			current.autoGetSkills(), batch.nextClock(), current.receipt()));
	}

	private static void assertRecovery(BatchResult batch, long ticks, long millis, int winsAfter)
	{
		final var window = batch.farmWindow();
		final var phase = window.recovery();
		PhantomAssertions.assertTrue(phase != null, "Expected a paid recovery phase.");
		PhantomAssertions.assertEquals(ticks, phase.ticks(), "Unexpected number of whole standing ticks.");
		PhantomAssertions.assertEquals(millis, phase.millis(), "Unexpected exact time of standing recovery.");
		PhantomAssertions.assertEquals(winsAfter, phase.normalWinsAfter(), "Unexpected number of paid wins after standing recovery.");
		PhantomAssertions.assertEquals(window.budgetMillis(), batch.elapsedMillis() + window.unusedMillis(), "Minute budget was overdrawn.");
		PhantomAssertions.assertEquals(batch.elapsedMillis(),
			window.carriedMillis() + window.combatMillis() + window.disengageMillis() + window.searchMillis() + phase.millis(),
			"Standing recovery overlapped paid combat.");
	}

	private static PhantomBackgroundState withLoadout(PhantomBackgroundState state, Loadout loadout)
	{
		return new PhantomBackgroundState(state.state(), state.identity(), state.progress(), state.vitals(), state.position(),
			state.combat(), loadout, state.inventory(), state.autoGetSkills(), state.clock(), state.receipt(), state.hashes());
	}
}
