package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Native damage and threat transfer from a struck powder keg in Devil's Legacy. */
public final class PailakaPowderKeg
{
	public static final int TEMPLATE = 44;
	public static final int KEG = 18622;
	public static final int BOOM = 5714;
	public static final int RANGE = 600;
	public static final int DISPOSAL_MILLIS = 2000;
	public static final int MIN_DAMAGE = 500;
	public static final int MAX_DAMAGE = 700;

	private PailakaPowderKeg() { }

	public static Skill rank() { return SkillData.getInstance().getExactSkill(BOOM, 1); }

	public static boolean supplies(Player player, Creature source, Skill skill)
	{
		if (player == null || !(source instanceof Monster) || source.getId() != KEG || skill == null
			|| skill.getId() != BOOM || skill != rank() || source.getInstanceId() != player.getInstanceId()) { return false; }
		final var world = InstanceManager.getInstance().getWorld(player);
		return world != null && world.getTemplateId() == TEMPLATE && world.isAllowed(player);
	}

	public static boolean onAttack(Npc keg, Player player, double damage, Runnable scheduleDisposal)
	{
		final Skill boom = rank();
		if (!(damage > 0) || !supplies(player, keg, boom)) { return false; }
		synchronized (keg)
		{
			if (!keg.isScriptValue(0)) { return false; }
			keg.setScriptValue(1);
		}
		World.getInstance().forEachVisibleObjectInRange(keg, Monster.class, RANGE, monster ->
		{
			monster.addDamageHate(keg, 0, 999);
			monster.getAI().setIntention(Intention.ATTACK, keg);
			monster.reduceCurrentHp(Rnd.get(MIN_DAMAGE, MAX_DAMAGE), keg, boom);
		});
		keg.doCast(boom);
		scheduleDisposal.run();
		return true;
	}
}
