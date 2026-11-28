/*
 * Copyright (c) 2013 L2jMobius
 * 
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * 
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 * 
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR
 * IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package handlers.skill.effects;

import java.util.List;

import org.l2jmobius.gameserver.model.StatSet;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.conditions.Condition;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.util.LocationUtil;

/**
 * Rebalance HP effect implementation.
 * @author Adry_85, earendil, Brado
 */
public class RebalanceHP extends AbstractEffect
{
	public RebalanceHP(Condition attachCond, Condition applyCond, StatSet set, StatSet params)
	{
		super(attachCond, applyCond, set, params);
	}
	
	@Override
	public EffectType getEffectType()
	{
		return EffectType.REBALANCE_HP;
	}
	
	@Override
	public boolean isInstant()
	{
		return true;
	}
	
	@Override
	public void onStart(Creature effector, Creature effected, Skill skill)
	{
		if (!effector.isPlayer() || !effector.isInParty())
		{
			return;
		}

		final List<WorldObject> targets = skill.getTargetList(effector, false);
		final List<Creature> recipients = targets.stream()
			.filter(target -> target.isPlayer() || target.isSummon() && targets.contains(target.asSummon().getOwner()))
			.map(WorldObject::asCreature)
			.filter(target -> !target.isDead() && LocationUtil.checkIfInRange(skill.getAffectRange(), effector, target, true))
			.toList();
		double fullHp = 0;
		double currentHp = 0;
		for (Creature recipient : recipients)
		{
			fullHp += recipient.getMaxHp();
			currentHp += recipient.getCurrentHp();
		}
		if (fullHp <= 0) { return; }
		final double percentHp = currentHp / fullHp;
		for (Creature recipient : recipients)
		{
			applyHp(recipient, percentHp);
		}
	}

	private static void applyHp(Creature target, double percentHp)
	{
		double newHp = target.getMaxHp() * percentHp;
		if (newHp > target.getCurrentHp())
		{
			final double maximum = target.getMaxRecoverableHp();
			if (target.getCurrentHp() > maximum)
			{
				newHp = target.getCurrentHp();
			}
			else if (newHp > maximum)
			{
				newHp = maximum;
			}
		}
		target.setCurrentHp(newHp);
	}
}
