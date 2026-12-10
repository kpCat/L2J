package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Latana's opening and attack-triggered Anger in the stock solo instance. */
public final class PailakaDragonPhase
{
	public static final int TEMPLATE = 45;
	public static final int LATANA = 18660;
	public static final int ANGER = 5718;
	public static final int RISE = 5759;
	public static final int STUN = 5716;
	public static final int FIRST_STUN_DELAY = 9700;
	public static final long RECOVERY_MILLIS = 120_000;

	private static final double THRESHOLD = .30;

	private PailakaDragonPhase() { }

	public static Skill rank() { return SkillData.getInstance().getExactSkill(ANGER, 1); }
	public static Skill rise() { return SkillData.getInstance().getExactSkill(RISE, 1); }
	public static Skill stun() { return SkillData.getInstance().getExactSkill(STUN, 1); }

	public static boolean supplies(Player observer, Creature source, Skill skill)
	{
		return skill != null && skill.getId() == ANGER && skill == rank() && inInstance(observer, source);
	}

	public static boolean suppliesOpening(Player observer, Creature source, Skill skill)
	{
		return skill != null && (skill.getId() == RISE && skill == rise() || skill.getId() == STUN && skill == stun())
			&& source instanceof Npc npc && npc.isScriptValue(1) && inInstance(observer, source);
	}

	private static boolean inInstance(Player observer, Creature source)
	{
		if (observer == null || source == null || source.getId() != LATANA || source.getInstanceId() != observer.getInstanceId()) { return false; }
		final var world = InstanceManager.getInstance().getWorld(observer);
		return world != null && world.getTemplateId() == TEMPLATE && world.isAllowed(observer);
	}

	public static void protectOpening(Npc npc)
	{
		if (npc.getId() != LATANA) { return; }
		npc.setInvul(true);
		npc.setParalyzed(true);
		npc.setLethalable(false);
	}

	public static boolean beginRise(Npc npc, Player player)
	{
		final var rank = rise();
		if (!suppliesOpening(player, npc, rank) || npc.isAlikeDead()) { return false; }
		npc.setTarget(player);
		npc.doCast(rank);
		return true;
	}

	public static boolean firstStun(Npc npc, Player player)
	{
		final var rank = stun();
		if (!suppliesOpening(player, npc, rank) || npc.isAlikeDead()) { return false; }
		// The first camera sequence does not deliver the release used by the attack-triggered sequence.
		npc.setInvul(false);
		npc.setParalyzed(false);
		npc.setTarget(player);
		npc.doCast(rank);
		return true;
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
