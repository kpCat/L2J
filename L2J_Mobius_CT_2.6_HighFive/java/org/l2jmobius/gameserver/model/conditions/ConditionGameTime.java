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

import java.util.concurrent.Callable;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/**
 * The Class ConditionGameTime.
 * @author mkizub
 */
public class ConditionGameTime extends Condition
{
	private static final ThreadLocal<Boolean> STOCK_CAPTURE_NIGHT = new ThreadLocal<>();
	private final boolean _required;

	/** Evaluates the native day/night predicate for an unpublished, DB-free stock capture. */
	public static <T> T withStockCaptureNight(boolean night, Callable<T> capture) throws Exception
	{
		if (DatabaseFactory.isInitialized() || STOCK_CAPTURE_NIGHT.get() != null)
		{ throw new IllegalStateException("Stock time scope requires an isolated, non-nested capture"); }
		STOCK_CAPTURE_NIGHT.set(night);
		try { return capture.call(); }
		finally { STOCK_CAPTURE_NIGHT.remove(); }
	}
	
	/**
	 * Instantiates a new condition game time.
	 * @param required the required
	 */
	public ConditionGameTime(boolean required)
	{
		_required = required;
	}
	
	/**
	 * Test impl.
	 * @return true, if successful
	 */
	@Override
	public boolean testImpl(Creature effector, Creature effected, Skill skill, ItemTemplate item)
	{
		final Boolean stockNight = STOCK_CAPTURE_NIGHT.get();
		return (stockNight == null ? GameTimeTaskManager.getInstance().isNight() : stockNight) == _required;
	}
}
