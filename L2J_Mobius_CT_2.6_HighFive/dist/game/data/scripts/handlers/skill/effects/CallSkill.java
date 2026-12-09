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
package handlers.skill.effects;

import org.l2jmobius.gameserver.model.StatSet;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.conditions.Condition;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;

/**
 * Call Skill effect implementation.
 * @author NosBit
 */
public class CallSkill extends AbstractEffect
{
	private final SkillHolder _skill;
	private final boolean _naturalEndOnly;
	
	public CallSkill(Condition attachCond, Condition applyCond, StatSet set, StatSet params)
	{
		super(attachCond, applyCond, set, params);
		
		_skill = new SkillHolder(params.getInt("skillId"), params.getInt("skillLevel", 1));
		_naturalEndOnly = params.getBoolean("naturalEndOnly", false);
	}

	@Override
	public boolean requiresNaturalEnd()
	{
		return _naturalEndOnly;
	}
	
	@Override
	public boolean isInstant()
	{
		return true;
	}
	
	@Override
	public void onStart(Creature effector, Creature effected, Skill skill)
	{
		if (_naturalEndOnly && effected.isAlikeDead())
		{
			return;
		}
		// Only an opted-in continuous status can call itself from its delayed end.
		if ((skill != null) && (skill.getId() == _skill.getSkillId()) && (skill.getLevel() == _skill.getSkillLevel()))
		{
			if (!_naturalEndOnly || !skill.isContinuous() || skill.getAbnormalTime() <= 0
				|| !skill.hasEffects(EffectScope.END) || !skill.getEffects(EffectScope.END).contains(this))
			{
				return;
			}
		}
		
		effector.makeTriggerCast(_skill.getSkill(), effected, true);
	}
}
