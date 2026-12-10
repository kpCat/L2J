package org.l2jmobius.gameserver.model.actor.instance;

import org.l2jmobius.gameserver.ai.Action;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Shared lethal-hit hold and recovery in both Hall of Suffering rooms. */
public final class RaidPairRecovery
{
	public static final int ARISING = 5824;
	public static final int RECOVERY_MILLIS = 20000;
	public static final int GUARD_MILLIS = 30000;

	private RaidPairRecovery() { }

	public static Skill rank() { return SkillData.getInstance().getExactSkill(ARISING, 1); }

	public static boolean fall(Npc boss, double hit)
	{
		if (!(boss instanceof RaidBoss) || boss.getId() != RaidPairPosition.KLODEKUS && boss.getId() != RaidPairPosition.KLANIKUS
			|| !(hit > 0))
		{
			return false;
		}
		synchronized (boss)
		{
			if (boss.isDead() || boss.isMortal() || boss.isInvul() || hit < boss.getCurrentHp())
			{
				return false;
			}
			boss.setCurrentHp(0);
			boss.setDead(true);
			boss.setTarget(null);
			boss.stopMove(null);
			boss.getStatus().stopHpMpRegeneration();
			boss.stopAllEffectsExceptThoseThatLastThroughDeath();
			boss.broadcastStatusUpdate();
			boss.getAI().notifyAction(Action.DEATH);
			return true;
		}
	}

	public static boolean revive(Npc fallen, Npc survivor)
	{
		if (!(fallen instanceof RaidBoss) || !(survivor instanceof RaidBoss)
			|| !RaidPairPosition.pair(fallen.getId(), survivor.getId()) || fallen.getInstanceId() != survivor.getInstanceId())
		{
			return false;
		}
		synchronized (fallen)
		{
			if (!fallen.isSpawned() || !survivor.isSpawned() || !fallen.isDead() || survivor.isAlikeDead())
			{
				return false;
			}
			final Skill arising = rank();
			if (arising == null)
			{
				return false;
			}
			fallen.doRevive();
			if (fallen.isDead())
			{
				return false;
			}
			fallen.doCast(arising);
			fallen.setCurrentHp(survivor.getCurrentHp());
			final var hated = survivor.asMonster().getMostHated();
			if (hated != null)
			{
				fallen.getAI().notifyAction(Action.AGGRESSION, hated, 1000);
			}
			survivor.setInvul(true);
			return true;
		}
	}
}
