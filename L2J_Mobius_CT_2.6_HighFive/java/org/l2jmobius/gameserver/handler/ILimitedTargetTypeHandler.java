package org.l2jmobius.gameserver.handler;

import java.util.List;

import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.skill.Skill;

/** A stock route whose recipient cap truncates its eligible list in encounter order. */
public interface ILimitedTargetTypeHandler extends ITargetTypeHandler
{
	boolean appliesAffectLimit(Skill skill);

	/** Enumerates the uncapped route without drawing the cap or sending selection feedback. */
	List<WorldObject> getUncappedTargetList(Skill skill, Creature creature, Creature target);
}
