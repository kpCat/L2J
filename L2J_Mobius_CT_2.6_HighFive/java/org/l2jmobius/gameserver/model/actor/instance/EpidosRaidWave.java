package org.l2jmobius.gameserver.model.actor.instance;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.l2jmobius.gameserver.model.actor.holders.npc.MinionList;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;

/** The native periodic reinforcement rule shared by all four Epidos variants. */
public final class EpidosRaidWave
{
	private static final int FIRST_BOSS = 25609;
	private static final int VARIANTS = 4;
	private static final int FIRST_MINION = 25605;
	private static final int FIRST_MARKER = 5615;
	public static final int PERIOD_MS = 10000;

	private EpidosRaidWave() { }

	public static int[] bossIds()
	{
		return java.util.stream.IntStream.range(FIRST_BOSS, FIRST_BOSS + VARIANTS).toArray();
	}

	public static int minionId(int boss)
	{
		return boss >= FIRST_BOSS && boss < FIRST_BOSS + VARIANTS ? FIRST_MINION + boss - FIRST_BOSS : 0;
	}

	public static int bookMarker(int boss)
	{
		return minionId(boss) == 0 ? 0 : FIRST_MARKER + boss - FIRST_BOSS;
	}

	public static boolean takesSample(int roll)
	{
		return roll > 250 && roll < 1000;
	}

	public static int count(double previousHp, double currentHp, double maxHp, int existing)
	{
		final int decrease = (int) ((previousHp - currentHp) * 100 / maxHp);
		if (decrease > 5 && decrease <= 15 && existing <= 9) { return 3; }
		if ((decrease > 1 && decrease <= 5 || decrease > 15 && decrease <= 30) && existing <= 6) { return 6; }
		return existing == 0 ? 11 : 0;
	}

	public static List<Monster> summon(Monster boss, double previousHp, int roll, Function<NpcTemplate, Monster> factory)
	{
		final int minion = minionId(boss.getId());
		if (minion == 0 || !takesSample(roll) || !(boss instanceof RaidBoss) || !boss.isSpawned() || boss.isAlikeDead())
		{ return List.of(); }
		final int size = count(previousHp, boss.getCurrentHp(), boss.getMaxHp(), boss.getMinionList().getSpawnedMinionCount());
		final var spawned = new ArrayList<Monster>(size);
		for (int i = 0; i < size; i++)
		{
			final var member = MinionList.spawnMinion(boss, minion, factory);
			if (member != null) { spawned.add(member); }
		}
		return List.copyOf(spawned);
	}
}
