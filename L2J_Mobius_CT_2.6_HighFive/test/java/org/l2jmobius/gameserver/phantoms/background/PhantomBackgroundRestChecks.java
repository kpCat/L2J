/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.background;

import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Loadout;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Vitals;
import org.l2jmobius.tests.phantoms.PhantomAssertions;

public final class PhantomBackgroundRestChecks
{
	private PhantomBackgroundRestChecks() { }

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

	private static PhantomBackgroundState withLoadout(PhantomBackgroundState state, Loadout loadout)
	{
		return new PhantomBackgroundState(state.state(), state.identity(), state.progress(), state.vitals(), state.position(),
			state.combat(), loadout, state.inventory(), state.autoGetSkills(), state.clock(), state.receipt(), state.hashes());
	}
}
