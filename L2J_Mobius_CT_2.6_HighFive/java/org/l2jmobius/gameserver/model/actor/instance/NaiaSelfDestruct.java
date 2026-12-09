package org.l2jmobius.gameserver.model.actor.instance;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The ordinary Beleth's Slave room hazard. Each NPC can issue one explosion per spawn. */
public final class NaiaSelfDestruct
{
	public static final int MONSTER = 18490;
	public static final int SKILL = 5528;
	private static final int CHAIN_RADIUS = 100;
	private static final String PHASE = "NaiaSelfDestructPhase";
	private static final String ROOM = "NaiaSelfDestructRoom";
	private static final int PRIMARY = 1;
	private static final int LINKED = 2;
	private static final int FINISHED = 3;
	private static final List<AbnormalType> PREVENTING = List.of(AbnormalType.STUN, AbnormalType.SLEEP,
		AbnormalType.SILENCE, AbnormalType.SILENCE_ALL);

	private NaiaSelfDestruct() { }

	public static boolean rank(Skill skill)
	{
		return skill != null && skill.getId() == SKILL && skill.getLevel() == 1;
	}

	public static void enableRoomTrigger(Npc npc)
	{
		if (npc.getId() == MONSTER) { npc.getVariables().set(ROOM, true); }
	}

	public static void roomDamage(Npc npc)
	{
		if (npc.getVariables().getBoolean(ROOM, false)) { attacked(npc); }
	}

	public static boolean attacked(Npc npc)
	{
		return npc.getId() == MONSTER && npc.getCurrentHp() * 100 < npc.getMaxHp() * 30
			&& PREVENTING.stream().noneMatch(type -> npc.getEffectList().getBuffInfoByAbnormalType(type) != null)
			&& begin(npc, PRIMARY);
	}

	public static boolean activateLinked(Npc npc)
	{
		return begin(npc, LINKED);
	}

	private static boolean begin(Npc npc, int mode)
	{
		final var variables = npc.getVariables();
		final Skill skill = npc.getKnownSkill(SKILL);
		synchronized (variables)
		{
			if (npc.getId() != MONSTER || !rank(skill) || !npc.isSpawned() || npc.isAlikeDead() || variables.getInt(PHASE) != 0
				|| !npc.checkDoCastConditions(skill)) { return false; }
			variables.set(PHASE, mode);
		}
		npc.abortAttack();
		npc.abortCast();
		npc.stopMove(null);
		npc.getAI().setIntention(Intention.IDLE);
		npc.doCast(skill);
		return true;
	}

	public static boolean finish(Npc npc, Skill skill, Collection<? extends Npc> room, Consumer<Npc> signal)
	{
		if (npc.getId() != MONSTER || !rank(skill) || npc.isAlikeDead() || npc.getKnownSkill(SKILL) != skill) { return false; }
		final var variables = npc.getVariables();
		final int mode;
		synchronized (variables)
		{
			mode = variables.getInt(PHASE);
			if (mode != PRIMARY && mode != LINKED) { return false; }
			variables.set(PHASE, FINISHED);
		}
		for (Npc neighbor : List.copyOf(room))
		{
			if (neighbor != npc && neighbor.getId() == MONSTER && neighbor.getInstanceId() == npc.getInstanceId()
				&& neighbor.isSpawned() && !neighbor.isAlikeDead() && neighbor.getVariables().getInt(PHASE) == 0
				&& npc.isInsideRadius3D(neighbor, CHAIN_RADIUS))
			{ signal.accept(neighbor); }
		}
		if (mode == PRIMARY) { npc.doDie(npc); }
		else { npc.deleteMe(); }
		return true;
	}
}
