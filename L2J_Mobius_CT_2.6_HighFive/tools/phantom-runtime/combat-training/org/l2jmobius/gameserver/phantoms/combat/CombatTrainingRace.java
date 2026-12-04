package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Verdict;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;

/** Matched opener comparisons with a fixed family of tests for each exact cell. */
final class CombatTrainingRace
{
	private static final int[] LOOKS = { 8, 16, 32, 64 };
	private static final int MIN_INFORMATIVE = 8;
	private static final double FAMILY_ERROR = .05;
	private static final double OUTCOME_MARGIN = .10;
	private static final double EFFICIENCY_MARGIN = .05;
	private static final double MATERIAL_DISAGREEMENT_MAX = .15;

	record Decision(BitSet survivors, Verdict verdict)
	{
		Decision { survivors = (BitSet) survivors.clone(); }
		@Override
		public BitSet survivors() { return (BitSet) survivors.clone(); }
	}

	private record Comparison(int winner, boolean equivalent) { }

	private CombatTrainingRace() { }

	static BitSet all(int armCount)
	{
		final var active = new BitSet(armCount);
		active.set(0, armCount);
		return active;
	}

	static int nextLook(int rounds)
	{
		if (rounds == 0) { return LOOKS[0]; }
		for (int i = 0; i < LOOKS.length - 1; i++) { if (rounds == LOOKS[i]) { return LOOKS[i + 1]; } }
		throw new IllegalArgumentException("No next adaptive look for " + rounds);
	}

	/**
	 * A row has one slot per original contender. An absent arm is fixed at its
	 * last shared look with an opponent. The caller evaluates only at a declared
	 * look, with the survivor set emitted before that look.
	 */
	static Decision evaluate(List<? extends List<Arm>> rounds, int[] actionIds, BitSet active)
	{
		final int count = actionIds.length, sampled = rounds.size();
		final int[] observed = validateRounds(rounds, actionIds, active);
		if (count < 2) { return decision(active, Status.UNSUPPORTED, -1); }
		if (sampled == 0) { return decision(active, Status.TODO, -1); }

		// Correct across the frozen pair count, every possible shared look, three
		// ordered criteria and the one-sided equivalence claim. An eliminated
		// opponent never reduces the correction for subsequent comparisons.
		final double alpha = FAMILY_ERROR / ((long) count * (count - 1) / 2 * LOOKS.length * 4);
		final var leaders = (BitSet) active.clone();
		final var beats = new BitSet[count];
		for (int i = active.nextSetBit(0); i >= 0; i = active.nextSetBit(i + 1)) { beats[i] = new BitSet(count); }
		boolean equivalent = active.cardinality() == count;
		for (int a = 0; a < count; a++)
		{
			for (int b = a + 1; b < count; b++)
			{
				if (!active.get(a) && !active.get(b)) { continue; }
				final var pair = compare(rounds, a, b, Math.min(observed[a], observed[b]), actionIds, alpha);
				equivalent &= pair.equivalent();
				final int winner = pair.winner();
				if (winner < 0) { continue; }
				final int loser = winner == a ? b : a;
				if (active.get(winner)) { beats[winner].set(loser); }
				if (active.get(winner) && active.get(loser)) { leaders.clear(loser); }
			}
		}
		for (int i = active.nextSetBit(0); i >= 0; i = active.nextSetBit(i + 1))
		{
			// No transitive preference through a removed contender. A preferred
			// opener has paired proof against every original contender.
			if (beats[i].cardinality() == count - 1)
			{
				final var winner = new BitSet(count);
				winner.set(i);
				return decision(winner, Status.PREFERRED, i);
			}
		}
		if (equivalent) { return decision(active, Status.EQUIVALENT, -1); }

		// Only an undefeated active contender can eliminate another contender.
		// In particular, a cycle cannot remove every participant.
		final var survivors = (BitSet) active.clone();
		for (int i = leaders.nextSetBit(0); i >= 0; i = leaders.nextSetBit(i + 1)) { survivors.andNot(beats[i]); }
		final boolean exhausted = sampled == LOOKS[LOOKS.length - 1] || survivors.cardinality() < 2;
		return decision(survivors, exhausted ? Status.BUDGET_INCONCLUSIVE : Status.RUNNING, -1);
	}

	private static Decision decision(BitSet mask, Status status, int preferred)
	{
		return new Decision(mask, new Verdict(status, preferred));
	}

	private static int[] validateRounds(List<? extends List<Arm>> rows, int[] actionIds, BitSet active)
	{
		final int count = actionIds.length, sampled = rows.size();
		if (active.length() > count || (sampled == 0 && active.cardinality() != count)
			|| (sampled > 0 && (count < 2 || active.cardinality() < 2 || !isLook(sampled)))
			|| Arrays.stream(actionIds).distinct().count() != count)
		{ throw new IllegalArgumentException("Invalid adaptive comparison dimensions"); }
		final int[] observed = new int[count];
		for (int sample = 0; sample < sampled; sample++)
		{
			final var row = rows.get(sample);
			if (row.size() != count) { throw new IllegalArgumentException("Adaptive comparison arm index changed"); }
			for (int i = 0; i < count; i++)
			{
				if (row.get(i) == null) { continue; }
				if (observed[i] != sample) { throw new IllegalArgumentException("A removed adaptive contender reappeared"); }
				observed[i]++;
			}
		}
		for (int i = 0; i < count; i++)
		{
			if (active.get(i) ? observed[i] != sampled : !isLook(observed[i]) || observed[i] == sampled)
			{ throw new IllegalArgumentException("Adaptive contender changed outside a look"); }
		}
		return observed;
	}

	private static boolean isLook(int length)
	{
		for (int look : LOOKS) { if (look == length) { return true; } }
		return false;
	}

	private static Comparison compare(List<? extends List<Arm>> rounds, int a, int b, int samples, int[] actionIds, double alpha)
	{
		final int[] death = new int[2], win = new int[2], effort = new int[2];
		boolean effortConflict = false;
		int executedA = 0, executedB = 0;
		for (int sample = 0; sample < samples; sample++)
		{
			final var row = rounds.get(sample);
			final Arm left = row.get(a), right = row.get(b);
			if (left.first() == actionIds[a]) { executedA++; }
			if (right.first() == actionIds[b]) { executedB++; }
			tally(death, Boolean.compare(right.outcome() == Outcome.DEATH, left.outcome() == Outcome.DEATH));
			tally(win, Boolean.compare(left.outcome() == Outcome.KILL, right.outcome() == Outcome.KILL));
			final int efficient = efficiency(left, right);
			if (efficient == 2) { effortConflict = true; }
			else { tally(effort, efficient); }
		}
		final boolean permitsLowerCriterion = -Math.expm1(Math.log(alpha) / samples) <= MATERIAL_DISAGREEMENT_MAX;
		final boolean bothExecuted = executedA * 4 >= samples * 3 && executedB * 4 >= samples * 3;
		final boolean sameDeaths = death[0] + death[1] == 0, sameWins = win[0] + win[1] == 0;
		int direction = 0;
		if (!sameDeaths) { direction = superiority(death, samples, alpha); }
		else if (permitsLowerCriterion && !sameWins) { direction = superiority(win, samples, alpha); }
		else if (permitsLowerCriterion && !effortConflict) { direction = superiority(effort, samples, alpha); }

		final int winner = direction > 0 && executedA * 4 >= samples * 3 ? a
			: direction < 0 && executedB * 4 >= samples * 3 ? b : -1;
		return new Comparison(winner, bothExecuted && sameDeaths && sameWins && effort[0] + effort[1] == 0
			&& !effortConflict && permitsLowerCriterion);
	}

	private static void tally(int[] counts, int sign)
	{
		if (sign > 0) { counts[0]++; }
		else if (sign < 0) { counts[1]++; }
	}

	private static int superiority(int[] pair, int samples, double alpha)
	{
		final int informative = pair[0] + pair[1], difference = pair[0] - pair[1];
		if (informative < MIN_INFORMATIVE || Math.abs(difference) < OUTCOME_MARGIN * samples) { return 0; }
		double probability = Math.scalb(1d, -informative), tail = probability;
		for (int i = 1; i <= Math.min(pair[0], pair[1]); i++)
		{
			probability *= (informative - i + 1d) / i;
			tail += probability;
		}
		return 2 * tail <= alpha ? Integer.signum(difference) : 0;
	}

	private static int efficiency(Arm left, Arm right)
	{
		if (left.outcome() != Outcome.KILL || right.outcome() != Outcome.KILL)
		{ return left.outcome() == right.outcome() ? 0 : 2; }
		final double time = relative(right.millis(), left.millis()), health = relative(left.hp(), right.hp());
		final double mana = relative(left.mp(), right.mp()), items = relative(right.items(), left.items());
		final double best = Math.max(Math.max(time, health), Math.max(mana, items));
		final double worst = Math.min(Math.min(time, health), Math.min(mana, items));
		if (best > EFFICIENCY_MARGIN) { return worst < -EFFICIENCY_MARGIN ? 2 : 1; }
		return worst < -EFFICIENCY_MARGIN ? -1 : 0;
	}

	private static double relative(double a, double b) { return (a - b) / Math.max(1, Math.max(a, b)); }
}
