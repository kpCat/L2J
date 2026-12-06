package org.l2jmobius.gameserver.phantoms.combat;

/** Sufficient paired counts for the adaptive race's decision, without retaining whole rollouts. */
final class PhantomCombatPairedEvidence
{
	static final int BYTES = 10;
	record Pair(int samples, int leftExecuted, int rightExecuted, int leftAlive, int rightAlive,
		int leftWins, int rightWins, int leftEfficient, int rightEfficient, boolean conflictingEffort)
	{
		Pair
		{
			if (samples != 8 && samples != 16 && samples != 32 && samples != 64 || leftExecuted < 0 || leftExecuted > samples
				|| rightExecuted < 0 || rightExecuted > samples || !valid(leftAlive, rightAlive, samples)
				|| !valid(leftWins, rightWins, samples) || !valid(leftEfficient, rightEfficient, samples))
			{ throw new IllegalArgumentException("Invalid paired counts"); }
		}

		private static boolean valid(int left, int right, int samples) { return left >= 0 && right >= 0 && left + right <= samples; }

		byte[] encode()
		{
			return new byte[] { (byte) samples, (byte) leftExecuted, (byte) rightExecuted, (byte) leftAlive, (byte) rightAlive,
				(byte) leftWins, (byte) rightWins, (byte) leftEfficient, (byte) rightEfficient, (byte) (conflictingEffort ? 1 : 0) };
		}

		static Pair decode(byte[] bytes, int offset)
		{
			if (bytes[offset + 9] != 0 && bytes[offset + 9] != 1) { throw new IllegalArgumentException("Invalid paired effort flag"); }
			return new Pair(bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3], bytes[offset + 4],
				bytes[offset + 5], bytes[offset + 6], bytes[offset + 7], bytes[offset + 8], bytes[offset + 9] == 1);
		}

		int direction(double alpha)
		{
			int direction = 0;
			if (leftAlive + rightAlive != 0) { direction = superiority(leftAlive, rightAlive, samples, alpha); }
			else if (permitsLowerCriterion(alpha))
			{
				if (leftWins + rightWins != 0) { direction = superiority(leftWins, rightWins, samples, alpha); }
				else if (!conflictingEffort) { direction = superiority(leftEfficient, rightEfficient, samples, alpha); }
			}
			return direction > 0 && leftExecuted * 4 >= samples * 3 ? 1 : direction < 0 && rightExecuted * 4 >= samples * 3 ? -1 : 0;
		}

		boolean equivalent(double alpha)
		{
			return leftExecuted * 4 >= samples * 3 && rightExecuted * 4 >= samples * 3
				&& leftAlive + rightAlive + leftWins + rightWins + leftEfficient + rightEfficient == 0
				&& !conflictingEffort && permitsLowerCriterion(alpha);
		}

		private boolean permitsLowerCriterion(double alpha) { return -Math.expm1(Math.log(alpha) / samples) <= .15; }
	}

	private PhantomCombatPairedEvidence() { }

	static double alpha(int actions) { return .05 / ((long) actions * (actions - 1) / 2 * 4 * 4); }

	private static int superiority(int left, int right, int samples, double alpha)
	{
		final int informative = left + right, difference = left - right;
		if (informative < 8 || Math.abs(difference) < .10 * samples) { return 0; }
		double probability = Math.scalb(1d, -informative), tail = probability;
		for (int i = 1; i <= Math.min(left, right); i++)
		{
			probability *= (informative - i + 1d) / i;
			tail += probability;
		}
		return 2 * tail <= alpha ? Integer.signum(difference) : 0;
	}
}
