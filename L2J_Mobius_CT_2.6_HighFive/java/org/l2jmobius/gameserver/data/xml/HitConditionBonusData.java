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
package org.l2jmobius.gameserver.data.xml;

import java.io.File;
import java.util.function.BooleanSupplier;

import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import org.l2jmobius.commons.util.IXmlReader;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/**
 * This class load, holds and calculates the hit condition bonuses.
 * @author Nik
 */
public class HitConditionBonusData implements IXmlReader
{
	public enum Side { FRONT, FLANK, BACK }

	private int frontBonus = 0;
	private int sideBonus = 0;
	private int backBonus = 0;
	private int highBonus = 0;
	private int lowBonus = 0;
	private int darkBonus = 0;
	@SuppressWarnings("unused")
	private int rainBonus = 0;
	
	/**
	 * Instantiates a new hit condition bonus.
	 */
	protected HitConditionBonusData()
	{
		load();
	}
	
	@Override
	public void load()
	{
		parseDatapackFile("data/stats/hitConditionBonus.xml");
		LOGGER.info(getClass().getSimpleName() + ": Loaded hit condition bonuses.");
	}
	
	@Override
	public void parseDocument(Document document, File file)
	{
		for (Node d = document.getFirstChild().getFirstChild(); d != null; d = d.getNextSibling())
		{
			final NamedNodeMap attrs = d.getAttributes();
			switch (d.getNodeName())
			{
				case "front":
				{
					frontBonus = parseInteger(attrs, "val");
					break;
				}
				case "side":
				{
					sideBonus = parseInteger(attrs, "val");
					break;
				}
				case "back":
				{
					backBonus = parseInteger(attrs, "val");
					break;
				}
				case "high":
				{
					highBonus = parseInteger(attrs, "val");
					break;
				}
				case "low":
				{
					lowBonus = parseInteger(attrs, "val");
					break;
				}
				case "dark":
				{
					darkBonus = parseInteger(attrs, "val");
					break;
				}
				case "rain":
				{
					rainBonus = parseInteger(attrs, "val");
					break;
				}
			}
		}
	}
	
	/**
	 * Gets the condition bonus.
	 * @param attacker the attacking character.
	 * @param target the attacked character.
	 * @return the bonus of the attacker against the target.
	 */
	public double getConditionBonus(Creature attacker, Creature target)
	{
		return getConditionBonus(attacker, target, () -> GameTimeTaskManager.getInstance().isNight());
	}

	public double getConditionBonus(Creature attacker, Creature target, boolean night)
	{
		return getConditionBonus(attacker, target, () -> night);
	}

	/** The same stock modifiers on a fixed state, without a clock or world lookup. */
	public double getConditionBonus(int heightDifference, boolean night, Side side)
	{
		return applySide(weather(height(heightDifference), night), side);
	}

	public record ConditionSample(int heightDifference, boolean night, Side side, double bonus) { }

	/** The real inputs of the native conditional bonus, taken in evaluation order. */
	public ConditionSample sampleCondition(Creature attacker, Creature target)
	{
		final int difference = attacker.getZ() - target.getZ();
		final boolean night = GameTimeTaskManager.getInstance().isNight();
		final Side side = side(attacker, target);
		return new ConditionSample(difference, night, side, getConditionBonus(difference, night, side));
	}

	private double getConditionBonus(Creature attacker, Creature target, BooleanSupplier isNight)
	{
		final double weather = weather(height(attacker.getZ() - target.getZ()), isNight.getAsBoolean());
		return applySide(weather, side(attacker, target));
	}

	private static Side side(Creature attacker, Creature target)
	{
		return attacker.isBehind(target) ? Side.BACK : attacker.isInFrontOf(target) ? Side.FRONT : Side.FLANK;
	}

	private double height(int difference)
	{
		if (difference > 50) { return 100d + highBonus; }
		if (difference < -50) { return 100d + lowBonus; }
		return 100;
	}

	private double weather(double bonus, boolean night) { return night ? bonus + darkBonus : bonus; }

	private double applySide(double bonus, Side side)
	{
		final int direction = switch (side)
		{
			case FRONT -> frontBonus;
			case FLANK -> sideBonus;
			case BACK -> backBonus;
		};
		return Math.max((bonus + direction) / 100, 0);
	}
	
	/**
	 * Gets the single instance of HitConditionBonus.
	 * @return single instance of HitConditionBonus
	 */
	public static HitConditionBonusData getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final HitConditionBonusData INSTANCE = new HitConditionBonusData();
	}
}
