package org.l2jmobius.gameserver.model.actor.instance;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Npc;

/** Combat phase rules shared by Orfen's world script and an isolated instance. */
public final class OrfenCombatPhase
{
	public static final int NPC_ID = 29014;
	public static final int CHECK_POSITION_INTERVAL_MS = 10_000;

	private OrfenCombatPhase() { }

	public static boolean retreat(boolean inNest, double hp, double maxHp)
	{
		return !inNest && hp < maxHp * 0.5;
	}

	public static boolean recovered(boolean inNest, double hp, double maxHp)
	{
		return inNest && hp > maxHp * 0.95;
	}

	public static void relocate(Npc boss, Location destination)
	{
		boss.asAttackable().clearAggroList();
		boss.getAI().setIntention(Intention.IDLE, null, null);
		boss.getSpawn().setLocation(destination);
		boss.teleToLocation(destination, boss.getInstanceId(), 0);
	}
}
