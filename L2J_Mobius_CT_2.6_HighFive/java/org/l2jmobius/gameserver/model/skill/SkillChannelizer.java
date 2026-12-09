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
package org.l2jmobius.gameserver.model.skill;

import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.network.SystemMessageId;
import org.l2jmobius.gameserver.network.serverpackets.MagicSkillLaunched;
import org.l2jmobius.gameserver.util.LocationUtil;

/**
 * Skill Channelizer implementation.
 * @author UnAfraid
 */
public class SkillChannelizer implements Runnable
{
	private static final Logger LOGGER = Logger.getLogger(SkillChannelizer.class.getName());
	
	private final Creature _channelizer;
	private List<Creature> _channelized;
	
	private volatile Skill _skill;
	private volatile ScheduledFuture<?> _task = null;
	
	public SkillChannelizer(Creature channelizer)
	{
		_channelizer = channelizer;
	}
	
	public Creature getChannelizer()
	{
		return _channelizer;
	}
	
	public List<Creature> getChannelized()
	{
		return _channelized;
	}
	
	public boolean hasChannelized()
	{
		return _channelized != null;
	}
	
	public synchronized void startChanneling(Skill skill)
	{
		// Verify for same status.
		if (isChanneling())
		{
			LOGGER.warning("Character: " + _channelizer + " is attempting to channel skill but he already does!");
			return;
		}
		
		// Start channeling.
		_skill = skill;
		final var player = _channelizer.asPlayer();
		_task = AcademyEffectTrace.privateOwner(player)
			? PlayerNativeWork.scheduleAtFixedRate(player, "SkillChannel", this, skill.getChannelingTickInitialDelay(), skill.getChannelingTickInterval())
			: ThreadPool.scheduleAtFixedRate(this, skill.getChannelingTickInitialDelay(), skill.getChannelingTickInterval());
	}
	
	public synchronized void stopChanneling()
	{
		// Verify for same status.
		if (!isChanneling())
		{
			LOGGER.warning("Character: " + _channelizer + " is attempting to stop channel skill but he does not!");
			return;
		}
		
		// Cancel the task and unset it.
		_task.cancel(true);
		_task = null;
		
		// Cancel target channelization and unset it.
		if (_channelized != null)
		{
			for (Creature creature : _channelized)
			{
				creature.getSkillChannelized().removeChannelizer(_skill.getChannelingSkillId(), _channelizer);
			}
			
			_channelized = null;
		}
		
		// unset skill.
		_skill = null;
	}
	
	public Skill getSkill()
	{
		return _skill;
	}
	
	public boolean isChanneling()
	{
		return _task != null;
	}
	
	@Override
	public void run()
	{
		final ScheduledFuture<?> task = _task;
		if (task == null)
		{
			return;
		}
		
		final Skill skill = _skill;
		if (skill == null)
		{
			return;
		}
		
		try
		{
			final boolean owned = AcademyEffectTrace.privateOwner(_channelizer.asPlayer());
			if (skill.getMpPerChanneling() > 0)
			{
				// Validate mana per tick.
				if (_channelizer.getCurrentMp() < skill.getMpPerChanneling())
				{
					if (_channelizer.isPlayer())
					{
						_channelizer.sendPacket(SystemMessageId.YOUR_SKILL_WAS_DEACTIVATED_DUE_TO_LACK_OF_MP);
					}
					
					_channelizer.abortCast();
					return;
				}
				
				// Reduce mana per tick
				final double before = owned ? _channelizer.getCurrentMp() : 0;
				_channelizer.reduceCurrentMp(skill.getMpPerChanneling());
				if (owned) { AcademyEffectTrace.channelDebit(_channelizer, skill, before, _channelizer.getCurrentMp()); }
			}
			
			if (skill.channelingEffectsOnlyOnTick())
			{
				tickChannelEffects(skill, task);
				return;
			}

			// Apply channeling skills on the targets.
			if (skill.getChannelingSkillId() > 0)
			{
				final Skill baseSkill = SkillData.getInstance().getSkill(skill.getChannelingSkillId(), 1);
				if (baseSkill == null)
				{
					LOGGER.warning(getClass().getSimpleName() + ": skill " + skill + " couldn't find effect id skill: " + skill.getChannelingSkillId() + " !");
					_channelizer.abortCast();
					return;
				}
				
				final List<Creature> targetList = new LinkedList<>();
				for (WorldObject chars : skill.getTargetList(_channelizer))
				{
					if (chars.isCreature() && (!owned || chars.getInstanceId() == _channelizer.getInstanceId()))
					{
						targetList.add(chars.asCreature());
						if (!owned) { chars.asCreature().getSkillChannelized().addChannelizer(skill.getChannelingSkillId(), _channelizer); }
					}
				}
				if (owned)
				{
					if (!registerTargets(skill, task, targetList)) { return; }
				}
				else if (!targetList.isEmpty()) { _channelized = targetList; }

				if (targetList.isEmpty())
				{
					return;
				}
				
				// Ground already resolves recipients around the aimed point. With no separate effectRange,
				// the furthest valid recipient is one effect radius past the maximum aiming distance.
				final int effectRange = skill.getEffectRange() < 0 && skill.getTargetType() == TargetType.GROUND
					&& skill.getCastRange() >= 0 && skill.getAffectRange() >= 0
					? skill.getCastRange() + skill.getAffectRange() : skill.getEffectRange();
				for (Creature creature : targetList)
				{
					if (owned && _skill != skill) { return; }
					if (!LocationUtil.checkIfInRange(effectRange, _channelizer, creature, true))
					{
						continue;
					}
					else if (!GeoEngine.getInstance().canSeeTarget(_channelizer, creature))
					{
						continue;
					}
					else
					{
						final int maxSkillLevel = SkillData.getInstance().getMaxLevel(skill.getChannelingSkillId());
						final int skillLevel = Math.min(creature.getSkillChannelized().getChannerlizersSize(skill.getChannelingSkillId()), maxSkillLevel);
						if (skillLevel == 0)
						{
							continue;
						}
						
						final BuffInfo info = creature.getEffectList().getBuffInfoBySkillId(skill.getChannelingSkillId());
						if ((info == null) || (info.getSkill().getLevel() < skillLevel))
						{
							final Skill channelingSkill = SkillData.getInstance().getSkill(skill.getChannelingSkillId(), skillLevel);
							if (channelingSkill == null)
							{
								LOGGER.warning(getClass().getSimpleName() + ": Non existent channeling skill requested: " + skill);
								_channelizer.abortCast();
								return;
							}
							
							if (!applyChannelEffect(skill, channelingSkill, creature, owned)) { continue; }
							
							// Reduce shots.
							if (skill.useSpiritShot())
							{
								_channelizer.setChargedShot(_channelizer.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) ? ShotType.BLESSED_SPIRITSHOTS : ShotType.SPIRITSHOTS, false);
							}
							else
							{
								_channelizer.setChargedShot(ShotType.SOULSHOTS, false);
							}
							
							// Shots are re-charged every cast.
							_channelizer.rechargeShots(skill.useSoulShot(), skill.useSpiritShot());
						}
						
						_channelizer.broadcastSkillPacket(new MagicSkillLaunched(_channelizer, skill.getId(), skill.getLevel(), creature), creature);
					}
				}
				if (owned) { AcademyEffectTrace.channelTickCompleted(_channelizer, skill); }
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "Error while channelizing skill: " + skill + " channelizer: " + _channelizer + " channelized: " + _channelized + "; ", e);
		}
	}

	private void tickChannelEffects(Skill skill, ScheduledFuture<?> task)
	{
		if (_channelizer.isAlikeDead() || _task != task || _skill != skill) { return; }
		final List<Creature> targets = skill.getTargetList(_channelizer).stream()
			.filter(target -> target.isCreature() && target.getInstanceId() == _channelizer.getInstanceId())
			.map(WorldObject::asCreature).toList();
		PlayerNativeWork.run(_channelizer, targets, "SkillChannelTick", () ->
		{
			if (!registerTargets(skill, task, targets)) { return; }
			for (Creature target : targets)
			{
				if (_task != task || _skill != skill) { return; }
				if (target.isAlikeDead() || target.isInvul() || target.isInvulAgainst(skill.getId(), skill.getLevel())
					|| !LocationUtil.checkIfInRange(skill.getEffectRange(), _channelizer, target, false)
					|| !GeoEngine.getInstance().canSeeTarget(_channelizer, target))
				{
					continue;
				}
				try (var trace = AcademyEffectTrace.channelChild(_channelizer, target, skill, skill))
				{
					skill.applyEffectScope(EffectScope.CHANNELING, new BuffInfo(_channelizer, target, skill), true, false);
				}
			}
			AcademyEffectTrace.channelTickCompleted(_channelizer, skill);
		});
	}

	private boolean applyChannelEffect(Skill parent, Skill child, Creature target, boolean owned)
	{
		if (!owned)
		{
			applyChannelEffect(child, target);
			return true;
		}
		final boolean[] applied = { false };
		PlayerNativeWork.run(_channelizer, List.of(target), "SkillChannelEffect", () ->
		{
			if (_skill != parent) { return; }
			try (var trace = AcademyEffectTrace.channelChild(_channelizer, target, parent, child))
			{
				applyChannelEffect(child, target);
				applied[0] = true;
			}
		});
		return applied[0];
	}

	private void applyChannelEffect(Skill child, Creature target)
	{
		if (target.isPlayable() && _channelizer.isPlayer() && child.hasNegativeEffect())
		{
			_channelizer.asPlayer().updatePvPStatus(target);
		}
		child.applyEffects(_channelizer, target);
	}

	private synchronized boolean registerTargets(Skill skill, ScheduledFuture<?> task, List<Creature> targets)
	{
		if (_skill != skill || _task != task) { return false; }
		final int id = skill.getChannelingSkillId();
		if (_channelized != null)
		{
			for (Creature old : _channelized)
			{ if (!targets.contains(old)) { old.getSkillChannelized().removeChannelizer(id, _channelizer); } }
		}
		for (Creature target : targets) { target.getSkillChannelized().addChannelizer(id, _channelizer); }
		_channelized = targets;
		return true;
	}
}
