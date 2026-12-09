package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;

/** Stock cast routes unlocked by striking an object on the Plains of the Lizardmen. */
public enum LizardmenFieldSupport
{
	STICKY_MUSHROOM(18865, 6428),
	RAINBOW_FROG(18866, 6429),
	ENERGY_PLANT(18868, 6430);

	public static final int CASTER = 18919;
	public static final int CASTER_MILLIS = 6000;

	private final int trigger;
	private final SkillHolder cast;

	LizardmenFieldSupport(int trigger, int rank)
	{
		this.trigger = trigger;
		cast = new SkillHolder(rank, 1);
	}

	public int trigger() { return trigger; }
	public SkillHolder cast() { return cast; }

	public static LizardmenFieldSupport route(int trigger, Skill rank)
	{
		if (rank == null || rank.getLevel() != 1) { return null; }
		for (var route : values())
		{
			if (route.trigger == trigger && route.cast.getSkillId() == rank.getId() && route.cast.getSkill() == rank) { return route; }
		}
		return null;
	}

	public static boolean canObserve(Creature caster, Skill rank)
	{
		if (!(caster instanceof Folk) || caster.getId() != CASTER || rank == null) { return false; }
		for (var route : values())
		{
			if (route.cast.getSkillId() == rank.getId() && route.cast.getSkill() == rank) { return true; }
		}
		return LizardmenKillSupport.supplies(rank);
	}
}
