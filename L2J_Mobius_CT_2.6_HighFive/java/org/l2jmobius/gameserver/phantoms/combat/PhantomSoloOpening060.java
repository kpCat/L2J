package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.MAX_ACTIONS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.MAX_MILLIS;

import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.TreeSet;

import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Result;

/** Exact 060 replay input. A pending hit carries its pre-roll distribution, never its sampled outcome. */
final class PhantomSoloOpening060
{
	static final String MODEL = "solo-opening-phase/060/1";

	enum Phase { OPENING, BETWEEN_ACTIONS, PENDING_NPC_HIT }

	record Pending(long remainingNanos, Incoming reserved)
	{
		Pending
		{
			Objects.requireNonNull(reserved);
			if (remainingNanos <= 0 || reserved.interval() <= 0 || remainingNanos > 1_000_000L * reserved.interval()
				|| reserved.approach() != 0 || reserved.ranged())
			{
				throw new IllegalArgumentException("UNKNOWN_PENDING_NPC_HIT");
			}
		}

		long settlementMillis() { return 1 + (remainingNanos - 1) / 1_000_000L; }
	}

	record TimingWindow(int firstMillis, int lastMillis)
	{
		boolean contains(Pending pending)
		{
			return pending != null && contains(pending.remainingNanos());
		}

		boolean contains(long remainingNanos)
		{
			return (firstMillis - 1L) * 1_000_000 < remainingNanos && remainingNanos <= lastMillis * 1_000_000L;
		}
	}

	record Context(Fixture fixture, double maximumMp, Phase phase, Pending pending)
	{
		Context
		{
			Objects.requireNonNull(fixture);
			Objects.requireNonNull(phase);
			if ((phase == Phase.PENDING_NPC_HIT) != (pending != null)
				|| pending != null && (fixture.incoming().approach() != 0 || fixture.incoming().ranged()))
			{
				throw new IllegalArgumentException("UNKNOWN_PENDING_NPC_HIT");
			}
			if (fixture.hp() <= 0 || !within(fixture.hp(), fixture.maximumHp()) || !within(fixture.recoverableHp(), fixture.maximumHp())
				|| !within(fixture.mp(), maximumMp) || !within(fixture.recoverableMp(), maximumMp))
			{
				throw new IllegalArgumentException("INVALID_RESOURCES");
			}
			if (fixture.actions().size() < 2) { throw new IllegalArgumentException("ONLY_ONE_LEGAL_ACTION"); }
			if (fixture.actions().size() > 16) { throw new IllegalArgumentException("ACTION_COUNT"); }
			final var actions = new HashSet<Integer>();
			boolean direct = false;
			for (var action : fixture.actions())
			{
				if (!actions.add(action.id()) || action.hpCost() >= fixture.hp()
					|| !within(action.initialMp() + action.castMp(), fixture.mp())
					|| action.id() == 0 && fixture.consumesAmmo() && fixture.ammunition() <= 0)
				{
					throw new IllegalArgumentException("ILLEGAL_OPENING_ACTION");
				}
				direct |= action.kind() == PhantomSoloUtility058.Support.DIRECT_DAMAGE;
			}
			if (!direct) { throw new IllegalArgumentException("NO_DIRECT_CONTINUATION"); }
		}

		String key()
		{
			return PhantomCombatScenarioGenerator.digest(MODEL + '/' + phase + '/' + Double.toHexString(maximumMp) + '/' + pending + '/' + fixture);
		}

		String pendingMechanics()
		{
			return pending == null ? null : PhantomCombatScenarioGenerator.digest(MODEL + "/pending-order/" + Double.toHexString(maximumMp)
				+ '/' + pending.reserved() + '/' + fixture);
		}

		TimingWindow pendingWindow()
		{
			if (pending == null || fixture.incoming().interval() <= 0) { return null; }
			final int remaining = Math.toIntExact(pending.settlementMillis());
			final int reservedInterval = pending.reserved().interval(), interval = fixture.incoming().interval();
			final int horizon = Math.toIntExact(MAX_MILLIS);
			if (remaining > horizon) { return new TimingWindow(horizon + 1, reservedInterval); }

			// With contact melee, root cannot move the NPC clock and stun does not move its scheduled attempts.
			// The shifts from the reserved settlement are 0, reservedInterval, reservedInterval + interval, ... .
			int lower = 0, upper = Math.min(horizon, reservedInterval) + 1;
			final var actor = actorTimingBoundaries(fixture, horizon);
			for (int time = actor.nextSetBit(0); time >= 0; time = actor.nextSetBit(time + 1))
			{
				if (time == remaining) { return null; }
				if (time < remaining) { lower = Math.max(lower, time); }
				else { upper = Math.min(upper, time); }
				final int firstFollowUp = time - reservedInterval;
				if (firstFollowUp < remaining) { lower = Math.max(lower, firstFollowUp); }
				else
				{
					final long nextBoundary = remaining + (long) Math.floorMod(firstFollowUp - remaining, interval);
					if (nextBoundary == remaining) { return null; }
					upper = (int) Math.min(upper, nextBoundary);
					lower = (int) Math.max(lower, nextBoundary - interval);
				}
			}
			// A tie may change an impact or expiry. Include only whole modeled milliseconds between boundaries.
			// Moving a fatal settlement changes the death timestamp, which the paired race does not score.
			return new TimingWindow(lower + 1, upper - 1);
		}

		Result simulate(int opening, long seed)
		{
			return PhantomUtilityRollout058.simulate(this, opening, seed);
		}
	}

	private static BitSet actorTimingBoundaries(Fixture fixture, int horizon)
	{
		final var delays = new TreeSet<Integer>();
		final var durations = new TreeSet<Integer>();
		for (var action : fixture.actions())
		{
			if (action.reuse() > 0) { delays.add(action.reuse()); }
			if (action.duration() > 0) { durations.add(action.duration()); }
			for (var mode : action.modes()) { delays.add(Math.max(1, mode.cast())); }
		}
		final int[] actionDelays = delays.stream().mapToInt(Integer::intValue).toArray();
		final int[] effectDurations = durations.stream().mapToInt(Integer::intValue).toArray();
		// Each actor clock is zero or the impact/reuse deadline of a preceding action. Include all such paths,
		// regardless of RNG and resources, plus every possible effect expiry and the fixed horizon.
		final int[] fewestActions = new int[horizon + 1];
		Arrays.fill(fewestActions, MAX_ACTIONS + 1);
		fewestActions[0] = 0;
		final var boundaries = new BitSet(horizon + 1);
		boundaries.set(horizon);
		for (int time = 0; time <= horizon; time++)
		{
			final int used = fewestActions[time];
			if (used > MAX_ACTIONS) { continue; }
			boundaries.set(time);
			for (int duration : effectDurations)
			{
				if (duration > horizon - time) { break; }
				boundaries.set(time + duration);
			}
			if (used == MAX_ACTIONS) { continue; }
			for (int delay : actionDelays)
			{
				if (delay > horizon - time) { break; }
				fewestActions[time + delay] = Math.min(fewestActions[time + delay], used + 1);
			}
		}
		return boundaries;
	}

	private static boolean within(double value, double maximum)
	{
		return Double.isFinite(value) && Double.isFinite(maximum) && value >= 0 && value <= maximum;
	}

	private PhantomSoloOpening060() { }
}
