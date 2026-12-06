package org.l2jmobius.gameserver.phantoms.combat;

/** DB-free phase checks for the bounded stock solo-PvE model. */
public final class PhantomReserveShots055Checks
{
	public static void main(String[] args)
	{
		basicAutoOnlyPaysAfterImpact();
		basicPreparationAndDepletion();
		skillAutoPaysAtImpact();
		System.out.println("055 reserve shot phases PASS");
	}

	private static void basicAutoOnlyPaysAfterImpact()
	{
		final var initial = new PhantomReserveShots055.Channel(10, 3, true, false);
		final var launched = initial.prepare(false);
		check(!launched.charged() && launched.count() == 10, "Auto alone does not charge the initial basic launch");
		final var next = launched.afterBasic(true);
		check(next.charged() && next.count() == 7, "Basic impact pays for the next attack");
		check(next.afterBasic(false).equals(next), "A basic miss preserves the previously paid charge");
		final var hit = next.afterBasic(true);
		check(hit.charged() && hit.count() == 4, "A precharged hit pays only for its successor");
	}

	private static void basicPreparationAndDepletion()
	{
		final var initial = new PhantomReserveShots055.Channel(7, 3, true, false);
		final var prep = initial.prepare(true);
		check(prep.charged() && prep.count() == 4, "Owner preparation pays for the first hit");
		final var next = prep.afterBasic(true);
		check(next.charged() && next.count() == 1 && next.auto(), "First hit pays once for the next charge");
		final var last = next.afterBasic(true);
		check(!last.charged() && last.count() == 1 && !last.auto(), "An insufficient residual stack disables auto on attempted recharge");
		check(last.prepare(true).equals(last), "Owner preparation cannot grant a free charge");
		check(new PhantomReserveShots055.Channel(98, 3, true, false).keyCount() == 98, "Finite reserve remains exact");
		check(new PhantomReserveShots055.Channel(99, 3, true, false).keyCount() == -1, "33 affordable uses cover 32 actions plus ending prepayment");
		check(new PhantomReserveShots055.Channel(443, 3, true, false).keyCount() == -1, "Abundant live stock uses the same proved key");
	}

	private static void skillAutoPaysAtImpact()
	{
		final var initial = new PhantomReserveShots055.Channel(5, 2, true, false);
		final var cast = initial.prepare(false);
		check(!cast.charged() && cast.count() == 5, "Auto alone cannot shorten the first cast");
		final var impact = cast.beforeSkillImpact();
		check(impact.charged() && impact.count() == 3, "Skill impact uses its newly paid charge");
		check(impact.beforeSkillImpact().equals(impact), "Hit-time recharge does not charge twice when already charged");
		final var cleared = impact.afterSkillImpact();
		check(!cleared.charged() && cleared.count() == 3, "Skill effects clear only the charge they used");
		check(cleared.finishSkill(false).equals(cleared), "An instant cast does not advance the native cast counter");
		final var finished = cleared.finishSkill(true);
		check(finished.charged() && finished.count() == 1 && finished.auto(), "A timed cast advances the counter and prepays the next charge");
	}

	private static void check(boolean expected, String description)
	{
		if (!expected) { throw new AssertionError(description); }
	}
}
