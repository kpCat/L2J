package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashSet;
import java.util.Objects;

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

		Result simulate(int opening, long seed)
		{
			return PhantomUtilityRollout058.simulate(this, opening, seed);
		}
	}

	private static boolean within(double value, double maximum)
	{
		return Double.isFinite(value) && Double.isFinite(maximum) && value >= 0 && value <= maximum;
	}

	private PhantomSoloOpening060() { }
}
