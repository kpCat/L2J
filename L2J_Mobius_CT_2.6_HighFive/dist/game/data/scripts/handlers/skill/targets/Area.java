/*
 * This file is part of the L2J Mobius project.
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package handlers.skill.targets;

import java.util.LinkedList;
import java.util.List;
import java.util.function.IntSupplier;

import org.l2jmobius.gameserver.handler.ILimitedTargetTypeHandler;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.network.SystemMessageId;
import org.l2jmobius.gameserver.util.LocationUtil;

/**
 * @author UnAfraid
 */
public class Area implements ILimitedTargetTypeHandler
{
	@Override
	public List<WorldObject> getTargetList(Skill skill, Creature creature, boolean onlyFirst, Creature target)
	{
		return select(skill, creature, onlyFirst, target, skill::getAffectLimit, true);
	}

	@Override
	public boolean appliesAffectLimit(Skill skill)
	{
		return true;
	}

	@Override
	public List<WorldObject> getUncappedTargetList(Skill skill, Creature creature, Creature target)
	{
		return select(skill, creature, false, target, () -> 0, false);
	}

	private List<WorldObject> select(Skill skill, Creature creature, boolean onlyFirst, Creature target, IntSupplier limit, boolean notify)
	{
		final List<WorldObject> targetList = new LinkedList<>();
		if ((target == null) || (((target == creature) || target.isAlikeDead()) && (skill.getCastRange() >= 0)) || (!(target.isAttackable() || target.isPlayable())))
		{
			if (notify)
			{
				creature.sendPacket(SystemMessageId.THAT_IS_AN_INCORRECT_TARGET);
			}
			return targetList;
		}
		
		final Creature origin;
		final boolean srcInArena = (creature.isInsideZone(ZoneId.PVP) && !creature.isInsideZone(ZoneId.SIEGE));
		if (skill.getCastRange() >= 0)
		{
			if (!Skill.checkForAreaOffensiveSkills(creature, target, skill, srcInArena))
			{
				return targetList;
			}
			
			if (onlyFirst)
			{
				targetList.add(target);
				return targetList;
			}
			
			origin = target;
			targetList.add(origin); // Add target to target list
		}
		else
		{
			origin = creature;
		}
		
		final int maxTargets = limit.getAsInt();
		World.getInstance().forEachVisibleObject(creature, Creature.class, obj ->
		{
			if (!(obj.isAttackable() || obj.isPlayable()) || (obj == origin))
			{
				return;
			}
			
			if (LocationUtil.checkIfInRange(skill.getAffectRange(), origin, obj, true))
			{
				if (!Skill.checkForAreaOffensiveSkills(creature, obj, skill, srcInArena))
				{
					return;
				}
				
				if ((maxTargets > 0) && (targetList.size() >= maxTargets))
				{
					return;
				}
				
				targetList.add(obj);
			}
		});
		
		return targetList;
	}
	
	@Override
	public Enum<TargetType> getTargetType()
	{
		return TargetType.AREA;
	}
}
