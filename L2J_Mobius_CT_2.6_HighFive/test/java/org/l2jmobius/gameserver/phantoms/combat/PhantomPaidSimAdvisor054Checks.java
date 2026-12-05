package org.l2jmobius.gameserver.phantoms.combat;

/** Fail-closed opt-in and cross-source precedence for the 053 consumer. */
public final class PhantomPaidSimAdvisor054Checks
{
	public static void main(String[] args)
	{
		final String hash = "a".repeat(64);
		var pin = PhantomPaidSimAdvisor.Pin.parse("ADVISE:" + hash);
		check(pin != null && pin.advises() && pin.sha().equals(hash), "ADVISE pins one exact index");
		pin = PhantomPaidSimAdvisor.Pin.parse("SHADOW:" + hash);
		check(pin != null && !pin.advises(), "SHADOW cannot replace the stock action");
		check(PhantomPaidSimAdvisor.Pin.parse("ADVISE:../../index") == null, "path input refused");
		check(PhantomPaidSimAdvisor.Pin.parse("OFF") == null, "off has no generation");
		check(PhantomPaidSimAdvisor.conflicts(3, 0), "different qualified actions fall back to native");
		check(!PhantomPaidSimAdvisor.conflicts(0, 0), "the same native action agrees");
		check(!PhantomPaidSimAdvisor.conflicts(-1, 3), "an absent legacy verdict is not a conflict");
		System.out.println("054 consumer pin and cross-source precedence PASS");
	}

	private static void check(boolean expected, String label)
	{
		if (!expected) { throw new AssertionError(label); }
	}
}
