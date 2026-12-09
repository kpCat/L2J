package org.l2jmobius.gameserver.model.actor.instance;

import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.util.LocationUtil;

/** The stock separation barrier shared by both Hall of Suffering instances. */
public final class RaidPairPosition
{
	public static final int KLODEKUS = 25665;
	public static final int KLANIKUS = 25666;
	public static final int RANGE = 500;
	public static final int POLL_MILLIS = 10000;

	private RaidPairPosition() { }

	public static boolean pair(int first, int second)
	{
		return first == KLODEKUS && second == KLANIKUS || first == KLANIKUS && second == KLODEKUS;
	}

	public static boolean refresh(Npc first, Npc second)
	{
		if (first == null || second == null || !pair(first.getId(), second.getId()) || first.getInstanceId() != second.getInstanceId())
		{ return false; }
		final boolean separated = !LocationUtil.checkIfInRange(RANGE, first, second, false);
		first.setInvul(separated);
		second.setInvul(separated);
		return separated;
	}
}
