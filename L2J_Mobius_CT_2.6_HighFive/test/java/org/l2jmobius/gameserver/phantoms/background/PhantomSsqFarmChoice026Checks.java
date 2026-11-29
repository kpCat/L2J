/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.background;

public final class PhantomSsqFarmChoice026Checks
{
	public static void main(String[] args)
	{
		final double local = PhantomHistoricalBackgroundPlanner.visibleFarmValue(155, 8, 22, 22, 300);
		final double nearbySsq = PhantomHistoricalBackgroundPlanner.visibleFarmValue(425, 21, 22, 22, 1300);
		final double distantSsq = PhantomHistoricalBackgroundPlanner.visibleFarmValue(425, 21, 22, 22, 15000);
		final double harderSsq = PhantomHistoricalBackgroundPlanner.visibleFarmValue(170, 8, 22, 26, 1300);
		check(nearbySsq > local, "Nearby stronger objective must compete with local farming.");
		check(local > distantSsq, "Excess walking must preserve the local option.");
		check(local > harderSsq, "Marginal rewards must not justify a harder target.");
		System.out.println("PhantomSsqFarmChoice026Checks 3/3");
	}

	private static void check(boolean condition, String message)
	{
		if (!condition)
		{
			throw new AssertionError(message);
		}
	}
}
