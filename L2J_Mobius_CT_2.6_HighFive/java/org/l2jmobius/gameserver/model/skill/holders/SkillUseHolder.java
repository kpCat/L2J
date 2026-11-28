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
package org.l2jmobius.gameserver.model.skill.holders;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomAreaControl131;

/**
 * @author UnAfraid
 */
public class SkillUseHolder extends SkillHolder
{
	private final boolean _ctrlPressed;
	private final boolean _shiftPressed;
	private final PhantomAreaControl131.Attempt _partyHeal;
	
	public SkillUseHolder(Skill skill, boolean ctrlPressed, boolean shiftPressed)
	{
		this(skill, ctrlPressed, shiftPressed, null);
	}

	public SkillUseHolder(Skill skill, boolean ctrlPressed, boolean shiftPressed, PhantomAreaControl131.Attempt partyHeal)
	{
		super(skill);
		_ctrlPressed = ctrlPressed;
		_shiftPressed = shiftPressed;
		_partyHeal = partyHeal;
	}

	public PhantomAreaControl131.Attempt partyHeal()
	{
		return _partyHeal;
	}
	
	public boolean isCtrlPressed()
	{
		return _ctrlPressed;
	}
	
	public boolean isShiftPressed()
	{
		return _shiftPressed;
	}
}
