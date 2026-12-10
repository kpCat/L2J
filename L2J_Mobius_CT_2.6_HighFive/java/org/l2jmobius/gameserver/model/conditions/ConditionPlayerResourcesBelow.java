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
package org.l2jmobius.gameserver.model.conditions;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;

public class ConditionPlayerResourcesBelow extends Condition
{
	private final int _percent;

	public ConditionPlayerResourcesBelow(int percent)
	{
		if (percent < 1 || percent > 100)
		{
			throw new IllegalArgumentException("Resource ceiling must be between 1 and 100");
		}
		_percent = percent;
	}

	public int percent()
	{
		return _percent;
	}

	@Override
	public boolean testImpl(Creature effector, Creature effected, Skill skill, ItemTemplate item)
	{
		if (effector == null || !effector.isPlayer() || effector.isAlikeDead())
		{
			return false;
		}
		final double ceiling = _percent / 100d;
		return effector.getCurrentHp() < effector.getMaxHp() * ceiling
			&& effector.getCurrentMp() < effector.getMaxMp() * ceiling
			&& effector.getCurrentCp() < effector.getMaxCp() * ceiling;
	}
}
