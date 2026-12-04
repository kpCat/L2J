/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.background;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.List;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority.FarmInput;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.RewardPolicy;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Target;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Vitals;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.Mechanics;

/** Standing native regeneration for one paid historical minute. */
final class PhantomBackgroundRest
{
	static final String COMPONENT_TYPE = "background.native-rest";
	static final int SCHEMA_VERSION = 1;
	static final long MINUTE_MILLIS = 60_000;
	private static final int FACT_BYTES = 3 * Integer.BYTES + 4 * Double.BYTES;
	private static final int ATTACHMENT_BYTES = Long.BYTES + 32 + 2 * (1 + FACT_BYTES);

	enum Need { READY, HP, MP, HP_AND_MP, MANDATORY_ITEMS, UNSUPPORTED_ENCOUNTER }

	record Facts(int periodMillis, double hpPerTick, double mpPerTick, int hpLimit, int mpLimit, double hpMultiplier, double mpMultiplier)
	{
		Facts(int periodMillis, double hpPerTick, double mpPerTick, int hpLimit, int mpLimit)
		{
			this(periodMillis, hpPerTick, mpPerTick, hpLimit, mpLimit, PlayerConfig.HP_REGEN_MULTIPLIER, PlayerConfig.MP_REGEN_MULTIPLIER);
		}

		Facts
		{
			if (periodMillis <= 0 || periodMillis > MINUTE_MILLIS || !Double.isFinite(hpPerTick) || hpPerTick < 0
				|| !Double.isFinite(mpPerTick) || mpPerTick < 0 || hpLimit <= 0 || mpLimit < 0
				|| !Double.isFinite(hpMultiplier) || hpMultiplier < 0 || !Double.isFinite(mpMultiplier) || mpMultiplier < 0)
			{
				throw new IllegalArgumentException("Invalid native recovery facts.");
			}
		}

		boolean matches(Vitals vitals) { return hpLimit <= vitals.maximumHp() && mpLimit <= vitals.maximumMp(); }
		boolean currentRates() { return hpMultiplier == PlayerConfig.HP_REGEN_MULTIPLIER && mpMultiplier == PlayerConfig.MP_REGEN_MULTIPLIER; }

		Vitals recover(Vitals before)
		{
			return recover(before, MINUTE_MILLIS / periodMillis);
		}

		Vitals recover(Vitals before, long ticks)
		{
			if (ticks < 0 || ticks > MINUTE_MILLIS / periodMillis)
			{
				throw new IllegalArgumentException("Standing recovery exceeds its minute budget.");
			}
			if (ticks == 0 || before.currentHp() <= 0 || !matches(before)) { return before; }
			return new Vitals(recover(before.currentHp(), hpLimit, hpPerTick, ticks), before.maximumHp(),
				recover(before.currentMp(), mpLimit, mpPerTick, ticks), before.maximumMp(), before.currentCp(), before.maximumCp());
		}

		private static double recover(double current, int limit, double perTick, long ticks)
		{
			if (current >= limit || perTick == 0) { return current; }
			double next = current;
			for (long tick = 0; tick < ticks && next < limit; tick++) { next = Math.min(limit, next + perTick); }
			// Offline character vitals are stored at whole-unit precision. Round down so no tick grants extra recovery.
			return Math.max(current, Math.floor(next));
		}
	}

	static boolean quiet(PhantomBackgroundState state)
	{
		return state.state() == PhantomBackgroundState.State.READY && state.vitals().currentHp() > 0
			&& state.position().instanceId() == 0 && state.clock().champion() == null
			&& state.clock().residualTravelMillis() == 0 && state.clock().residualEncounterMillis() == 0
			&& !PhantomOffscreenOutdoorTravel.taggedReceipt(state);
	}

	static boolean lowHp(Vitals vitals)
	{
		return vitals.currentHp() * 100 <= vitals.maximumHp() * PhantomCombatPolicy.PVE_CROWD_RETREAT_HP_PERCENT;
	}

	static boolean idleCandidate(PhantomBackgroundState state)
	{
		// An idle root has no stock encounter to prove any MP requirement.
		return quiet(state) && lowHp(state.vitals()) && state.combat().hpRegenPerSecond() > 0;
	}

	static Need need(PhantomBackgroundState state, FarmInput input, Facts facts, long budgetMillis)
	{
		final var vitals = state.vitals();
		if (input == null)
		{
			return lowHp(vitals) && hpReachable(vitals, facts) ? Need.HP : Need.READY;
		}
		final var loadout = state.loadout();
		if (loadout.summonResourcesPerEncounter() > 0
			&& state.inventory().itemCount(loadout.summonResourceItemId()) < loadout.summonResourcesPerEncounter())
		{
			return Need.MANDATORY_ITEMS;
		}
		return encounterNeed(state, vitals, input.target(), input.rewardPolicy(), input.mechanics(), facts, budgetMillis);
	}

	static Need encounterNeed(PhantomBackgroundState state, Vitals vitals, Target target, RewardPolicy rewards, Mechanics mechanics,
		Facts facts, long budgetMillis)
	{
		final double hp = facts == null ? vitals.maximumHp() : Math.max(vitals.currentHp(), facts.hpPerTick() > 0 ? facts.hpLimit() : 0);
		final double mp = facts == null ? vitals.maximumMp() : Math.max(vitals.currentMp(), facts.mpPerTick() > 0 ? facts.mpLimit() : 0);
		final var attainable = new Vitals(hp, vitals.maximumHp(), mp, vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp());
		if (!PhantomCombatPolicy.farmRewardAvailable(state.progress().level() - target.level(),
			rewards.maximumLevelDifference(), Math.round(target.baseExperience()), (int) target.baseSkillPoints()))
		{
			return Need.UNSUPPORTED_ENCOUNTER;
		}
		double requiredMp = state.loadout().skillMpPerEncounter();
		final boolean needsHp;
		if (mechanics != null)
		{
			final var full = PhantomBackgroundModel.castEncounter(state.combat(), attainable, requiredMp, target, mechanics, List.of());
			if (!full.viable() || full.durationMillis() > budgetMillis) { return Need.UNSUPPORTED_ENCOUNTER; }
			final var enoughMp = new Vitals(vitals.currentHp(), vitals.maximumHp(), mp, vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp());
			needsHp = !PhantomBackgroundModel.castEncounter(state.combat(), enoughMp, requiredMp, target, mechanics, List.of()).viable();
			requiredMp = full.requiredMp();
		}
		else
		{
			if (!PhantomBackgroundModel.viableEncounter(state.combat(), attainable, requiredMp, target)
				|| PhantomBackgroundModel.estimateEncounter(state.combat(), target).durationMillis() > budgetMillis)
			{ return Need.UNSUPPORTED_ENCOUNTER; }
			final var enoughMp = new Vitals(vitals.currentHp(), vitals.maximumHp(), mp, vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp());
			needsHp = !PhantomBackgroundModel.viableEncounter(state.combat(), enoughMp, requiredMp, target);
		}
		if (!target.normalMonster() || requiredMp > mp || needsHp && !hpReachable(vitals, facts))
		{
			return Need.UNSUPPORTED_ENCOUNTER;
		}
		final boolean needsMp = vitals.currentMp() < requiredMp;
		if (needsHp) { return needsMp ? Need.HP_AND_MP : Need.HP; }
		return needsMp ? Need.MP : Need.READY;
	}

	static boolean recoveryNeeded(Need need) { return need == Need.HP || need == Need.MP || need == Need.HP_AND_MP; }

	static boolean useful(Need need, Vitals before, Vitals after)
	{
		return switch (need)
		{
			case HP -> after.currentHp() > before.currentHp();
			case MP -> after.currentMp() > before.currentMp();
			case HP_AND_MP -> after.currentHp() > before.currentHp() || after.currentMp() > before.currentMp();
			default -> false;
		};
	}

	private static boolean hpReachable(Vitals vitals, Facts facts)
	{
		return facts == null || facts.hpPerTick() > 0
			&& facts.hpLimit() * 100d >= vitals.maximumHp() * PhantomCombatPolicy.PVE_RECOVERY_HP_PERCENT;
	}

	// Keep the 034 scalar bytes intact. Both the raw PNC row revision and its state digest bind this optional attachment.
	static byte[] encode(PhantomNativeContext context, long scalarVersion)
	{
		final var bytes = ByteBuffer.allocate(ATTACHMENT_BYTES);
		bytes.putLong(scalarVersion).put(HexFormat.of().parseHex(context.stateDigest()));
		put(bytes, context.beforeRest());
		put(bytes, context.afterRest());
		return bytes.array();
	}

	static PhantomNativeContext attach(PhantomNativeContext context, long scalarVersion, byte[] payload)
	{
		if (payload.length != ATTACHMENT_BYTES) { return context; }
		final var bytes = ByteBuffer.wrap(payload);
		final long version = bytes.getLong();
		final byte[] digest = new byte[32];
		bytes.get(digest);
		if (version != scalarVersion || !HexFormat.of().formatHex(digest).equals(context.stateDigest())) { return context; }
		return context.withRest(get(bytes), get(bytes));
	}

	private static void put(ByteBuffer bytes, Facts facts)
	{
		if (facts == null) { bytes.put((byte) 0).position(bytes.position() + FACT_BYTES); }
		else
		{
			bytes.put((byte) 1).putInt(facts.periodMillis()).putDouble(facts.hpPerTick()).putDouble(facts.mpPerTick())
				.putInt(facts.hpLimit()).putInt(facts.mpLimit()).putDouble(facts.hpMultiplier()).putDouble(facts.mpMultiplier());
		}
	}

	private static Facts get(ByteBuffer bytes)
	{
		final byte present = bytes.get();
		if (present == 0) { bytes.position(bytes.position() + FACT_BYTES); return null; }
		if (present != 1) { throw new IllegalArgumentException("Invalid native recovery attachment."); }
		return new Facts(bytes.getInt(), bytes.getDouble(), bytes.getDouble(), bytes.getInt(), bytes.getInt(), bytes.getDouble(), bytes.getDouble());
	}
}
