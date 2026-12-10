package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The stock attack-triggered Anger phase once Latana's introduction finishes. */
public final class PailakaDragonPhase
{
	public static final int TEMPLATE = 45;
	public static final int LATANA = 18660;
	public static final int ANGER = 5718;
	public static final long RECOVERY_MILLIS = 120_000;

	private static final double THRESHOLD = .30;

	private PailakaDragonPhase() { }

	public static Skill rank() { return SkillData.getInstance().getExactSkill(ANGER, 1); }

	public static boolean supplies(Player observer, Creature source, Skill skill)
	{
		if (observer == null || source == null || source.getId() != LATANA || skill == null || skill != rank()
			|| source.getInstanceId() != observer.getInstanceId()) { return false; }
		final var world = InstanceManager.getInstance().getWorld(observer);
		return world != null && world.getTemplateId() == TEMPLATE && world.isAllowed(observer);
	}

	public static boolean ready(Npc npc)
	{
		return npc.getId() == LATANA && !npc.isAlikeDead() && npc.getCurrentHp() < npc.getMaxHp() * THRESHOLD
			&& !npc.getVariables().getBoolean("i_ai0", false);
	}

	public static boolean onAttack(Npc npc, Player attacker)
	{
		if (!ready(npc)) { return false; }
		final var skill = rank();
		if (skill == null) { return false; }
		npc.setTarget(attacker);
		npc.doCast(skill);
		npc.getVariables().set("i_ai0", true);
		return true;
	}
}
