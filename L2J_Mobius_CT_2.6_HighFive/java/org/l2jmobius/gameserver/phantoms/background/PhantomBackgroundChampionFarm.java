/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.background;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig.Settings;
import org.l2jmobius.gameserver.config.custom.ChampionSelectionPolicy;
import org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchRequest;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.CastCycle;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.DeterministicRandom;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Drop;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Target;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ChampionFight;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ModelKind;

/** The champion extension to the ordinary background scalar model. */
public final class PhantomBackgroundChampionFarm
{
	static final long MAX_FIGHT_MILLIS = 300_000;
	static final int MAX_ACTIONS = 1024;
	private static final long REGEN_TICK_MILLIS = 3000;
	static final long DISENGAGE_MILLIS = 2000;

	private PhantomBackgroundChampionFarm()
	{
	}

	public record Stock(int redFrequency, int blueFrequency, Settings red, Settings blue)
	{
		static Stock capture()
		{
			return new Stock(ChampionMonstersConfig.CHAMPION_ENABLE ? ChampionMonstersConfig.CHAMPION_FREQUENCY : 0,
				ChampionMonstersConfig.BLUE_CHAMPION_ENABLE ? ChampionMonstersConfig.BLUE_CHAMPION_FREQUENCY : 0,
				ChampionMonstersConfig.CHAMPION_ENABLE ? ChampionMonstersConfig.RED : null,
				ChampionMonstersConfig.BLUE_CHAMPION_ENABLE ? ChampionMonstersConfig.BLUE : null);
		}
	}

	public record Tiers(int redFrequency, int blueFrequency, Tier red, Tier blue, Stock stock)
	{
		ChampionType select(DeterministicRandom random)
		{
			if (!ChampionSelectionPolicy.validFrequencies(redFrequency, blueFrequency)
				|| ((redFrequency == 0 || red == null) && (blueFrequency == 0 || blue == null)))
			{
				return ChampionType.NORMAL;
			}
			return ChampionSelectionPolicy.select(redFrequency, blueFrequency, red != null, blue != null, random.nextInt(100));
		}

		Tier get(ChampionType type)
		{
			return type == ChampionType.RED ? red : blue;
		}

		boolean current()
		{
			return stock == null || stock.equals(Stock.capture());
		}

		Stream<Drop> bonusDrops()
		{
			return Stream.of(red, blue).filter(Objects::nonNull).flatMap(tier -> tier.bonusDrops().stream());
		}
	}

	public record Tier(ChampionType type, Target target, double hpRegenPerTick, float nativeBaseHp, double expSp, boolean vitality, List<Drop> bonusDrops, int lowerRewardChance, int higherRewardChance, boolean groupRewards, boolean ungroupedRewards, boolean spoilRewards)
	{
		public Tier
		{
			bonusDrops = List.copyOf(bonusDrops);
			if (type == null || type == ChampionType.NORMAL || !Double.isFinite(hpRegenPerTick) || hpRegenPerTick < 0
				|| !Float.isFinite(nativeBaseHp) || nativeBaseHp <= 0 || !Double.isFinite(expSp) || expSp < 0)
			{
				throw new IllegalArgumentException("Invalid background champion profile.");
			}
		}
	}

	public enum Outcome { AVOIDED, PARTIAL, VICTORY, DEFEAT, INTERRUPTED }

	public record Evidence(ChampionType type, Outcome outcome, long elapsedMillis)
	{
	}

	record Step(Outcome outcome, ChampionFight next, long millis, double hp, double mp, int shots, long disengageMillis)
	{
	}

	static Step advance(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary, Tiers tiers, ChampionType type, ChampionFight fight, long goalId, long goalRevision, long budget, double hp, double mp, long availableShots)
	{
		final var state = request.state();
		final var loadout = state.loadout();
		final Tier tier = tiers == null ? null : tiers.get(type);
		if (tier == null || tier.target() == null)
		{
			return disengage(fight, budget, hp, mp);
		}
		final Target target = tier.target();
		final String binding = binding(request, ordinary, tiers, tier, goalId, goalRevision);
		if (fight != null && (fight.npcId() != target.npcId() || !fight.binding().equals(binding) || fight.remainingHp() > target.maximumHp()))
		{
			return disengage(fight, budget, hp, mp);
		}
		final CastCycle cycle = request.mechanics() == null
			? state.combat().modelKind() != ModelKind.MAGIC && loadout.selectedSkillId() == 0 ? PhantomBackgroundModel.plainPhysicalCycle(state.combat(), target) : null
			: PhantomBackgroundModel.estimateCastCycle(state.combat(), target, request.mechanics()).orElse(null);
		if (cycle == null || cycle.castMillis() > PhantomBackgroundModel.MAX_ELAPSED_MILLIS || cycle.intervalMillis() > PhantomBackgroundModel.MAX_ELAPSED_MILLIS
			|| loadout.summonNpcId() != 0 || loadout.summonResourcesPerEncounter() != 0)
		{
			return disengage(fight, budget, hp, mp);
		}
		final int actionMp = request.mechanics() == null ? 0 : loadout.skillMpPerEncounter();
		final double damage = cycle.damagePerCast();
		if (fight == null && !possible(state.combat(), tier, cycle, hp, mp, actionMp))
		{
			return disengage(null, budget, hp, mp);
		}

		long elapsed = fight == null ? 0 : fight.elapsedMillis();
		final long start = elapsed;
		double remaining = fight == null ? target.maximumHp() : fight.remainingHp();
		long paidMillis = fight == null ? 0 : fight.paidActionMillis();
		long cooldownMillis = fight == null ? 0 : fight.cooldownMillis();
		int paidActions = fight == null ? 0 : fight.paidActions();
		int shots = 0;
		final double damagePerMillis = PhantomBackgroundModel.incomingDamage(state.combat(), target, 1000) / 1000;
		// The canonical writer stores whole vitals. Carry damage by absolute exposure
		// so rounding cannot erase damage every time a paid action crosses a window.
		hp = Math.floor(hp);
		mp = Math.floor(mp);
		while (elapsed - start < budget && elapsed < MAX_FIGHT_MILLIS)
		{
			if (paidMillis == 0 && cooldownMillis == 0)
			{
				if (paidActions >= MAX_ACTIONS || mp < actionMp)
				{
					break;
				}
				paidMillis = cycle.castMillis();
				paidActions++;
				mp -= actionMp;
				if (loadout.shotsPerEncounter() <= availableShots - shots)
				{
					shots += loadout.shotsPerEncounter();
				}
			}
			final boolean waiting = cooldownMillis > 0;
			final long step = Math.min(waiting ? cooldownMillis : paidMillis, Math.min(budget - (elapsed - start), MAX_FIGHT_MILLIS - elapsed));
			final long before = Math.round(damagePerMillis * elapsed);
			final long incoming = Math.round(damagePerMillis * (elapsed + step)) - before;
			if (hp <= incoming)
			{
				final long untilDeath = damagePerMillis == 0 ? step : (long) Math.ceil((before + hp - 0.5) / damagePerMillis) - elapsed;
				return new Step(Outcome.DEFEAT, null, elapsed - start + Math.clamp(untilDeath, 1, step), 0, mp, shots, 0);
			}
			hp -= incoming;
			remaining = Math.min(target.maximumHp(), remaining + (((elapsed + step) / REGEN_TICK_MILLIS) - (elapsed / REGEN_TICK_MILLIS)) * tier.hpRegenPerTick());
			elapsed += step;
			if (waiting)
			{
				cooldownMillis -= step;
			}
			else
			{
				paidMillis -= step;
				if (paidMillis == 0)
				{
					remaining -= damage;
					if (remaining <= 0)
					{
						return new Step(Outcome.VICTORY, null, elapsed - start, hp, mp, shots, 0);
					}
					cooldownMillis = cycle.intervalMillis() - cycle.castMillis();
				}
			}
		}
		final boolean canContinue = elapsed < MAX_FIGHT_MILLIS && (paidMillis > 0 || (paidActions < MAX_ACTIONS && mp >= actionMp));
		if (canContinue)
		{
			return new Step(Outcome.PARTIAL, new ChampionFight(tier.type(), target.npcId(), binding, remaining, elapsed, paidMillis, cooldownMillis, paidActions), elapsed - start, hp, mp, shots, 0);
		}
		final long disengageMillis = Math.min(budget - (elapsed - start), DISENGAGE_MILLIS);
		return new Step(Outcome.INTERRUPTED, null, elapsed - start + disengageMillis, hp, mp, shots, disengageMillis);
	}

	private static boolean possible(PhantomBackgroundState.CombatFacts combat, Tier tier, CastCycle cycle, double hp, double mp, int actionMp)
	{
		final double interval = cycle.intervalMillis();
		final double net = cycle.damagePerCast() - tier.hpRegenPerTick() * interval / REGEN_TICK_MILLIS;
		final double actions = Math.ceil(tier.target().maximumHp() / net);
		final double exposure = cycle.castMillis() + (actions - 1) * interval;
		return net > 0 && Double.isFinite(actions) && actions >= 1 && actions <= MAX_ACTIONS && actions * actionMp <= mp
			&& exposure <= MAX_FIGHT_MILLIS && Math.round(PhantomBackgroundModel.incomingDamage(combat, tier.target(), exposure)) < Math.floor(hp);
	}

	private static Step disengage(ChampionFight fight, long budget, double hp, double mp)
	{
		final long millis = Math.min(budget, DISENGAGE_MILLIS);
		return new Step(fight == null ? Outcome.AVOIDED : Outcome.INTERRUPTED, null, millis, hp, mp, 0, millis);
	}

	private static String binding(BatchRequest request, PhantomBackgroundSimulationPolicy ordinary, Tiers tiers, Tier tier, long goalId, long goalRevision)
	{
		final var state = request.state();
		final String scalars = "champion-farm-1\n" + goalId + '\n' + goalRevision + '\n' + state.identity() + '\n' + state.position() + '\n'
			+ state.progress().level() + '\n' + state.combat() + '\n' + state.loadout() + '\n' + state.hashes() + '\n'
			+ request.rewardPolicy() + '\n' + request.mechanics() + '\n' + tiers.redFrequency() + '\n' + tiers.blueFrequency() + '\n'
			+ tiers.stock() + '\n' + tier + '\n' + (ordinary == null ? "" : ordinary.rulesFingerprint());
		try
		{
			return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(scalars.getBytes(StandardCharsets.UTF_8)));
		}
		catch (java.security.NoSuchAlgorithmException exception)
		{
			throw new IllegalStateException("Missing SHA-256 digest.", exception);
		}
	}

	public static float dropRate(Settings settings, ChampionType type, int itemId, boolean override, boolean herb, boolean amount)
	{
		if (!override && herb)
		{
			return 1;
		}
		if (type == ChampionType.BLUE || override)
		{
			if (itemId == 57) { return amount ? settings.adenaAmount() : settings.adenaChance(); }
			if (type == ChampionType.RED) { return 1; }
			if (ChampionMonstersConfig.isSealStone(itemId)) { return amount ? settings.sealAmount() : settings.sealChance(); }
		}
		return amount ? settings.dropAmount() : settings.dropChance();
	}
}
