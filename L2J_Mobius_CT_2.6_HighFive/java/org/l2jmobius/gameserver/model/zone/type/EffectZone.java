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
package org.l2jmobius.gameserver.model.zone.type;

import java.util.Collections;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.model.zone.ZoneForm;
import org.l2jmobius.gameserver.model.zone.ZoneType;
import org.l2jmobius.gameserver.network.serverpackets.EtcStatusUpdate;

/**
 * Another type of damage zone with skills.
 * @author Kerberos
 */
public class EffectZone extends ZoneType
{
	int _chance;
	private int _initialDelay;
	private int _reuse;
	protected boolean _bypassConditions;
	private boolean _isShowDangerIcon;
	private boolean _removeEffectsOnExit;
	private int _academyInstance;
	private EffectZone _academySource;
	private boolean _academyFixedRank;
	private Boolean _academyNight;
	protected Map<Integer, Integer> _skills;
	protected volatile Future<?> _task;
	
	public EffectZone(int id)
	{
		super(id);
		_chance = 100;
		_initialDelay = 0;
		_reuse = 30000;
		setTargetType(InstanceType.Playable); // default only playable
		_bypassConditions = false;
		_isShowDangerIcon = true;
		_removeEffectsOnExit = false;
	}
	
	@Override
	public void setParameter(String name, String value)
	{
		switch (name)
		{
			case "chance":
			{
				_chance = Integer.parseInt(value);
				break;
			}
			case "initialDelay":
			{
				_initialDelay = Integer.parseInt(value);
				break;
			}
			case "reuse":
			{
				_reuse = Integer.parseInt(value);
				break;
			}
			case "bypassSkillConditions":
			{
				_bypassConditions = Boolean.parseBoolean(value);
				break;
			}
			case "maxDynamicSkillCount":
			{
				_skills = new ConcurrentHashMap<>(Integer.parseInt(value));
				break;
			}
			case "showDangerIcon":
			{
				_isShowDangerIcon = Boolean.parseBoolean(value);
				break;
			}
			case "skillIdLvl":
			{
				final String[] propertySplit = value.split(";");
				_skills = new ConcurrentHashMap<>(propertySplit.length);
				for (String skill : propertySplit)
				{
					final String[] skillSplit = skill.split("-");
					if (skillSplit.length != 2)
					{
						LOGGER.warning(getClass().getSimpleName() + ": invalid config property -> skillsIdLvl \"" + skill + "\"");
					}
					else
					{
						try
						{
							_skills.put(Integer.parseInt(skillSplit[0]), Integer.parseInt(skillSplit[1]));
						}
						catch (NumberFormatException nfe)
						{
							if (!skill.isEmpty())
							{
								LOGGER.warning(getClass().getSimpleName() + ": invalid config property -> skillsIdLvl \"" + skillSplit[0] + "\"" + skillSplit[1]);
							}
						}
					}
				}
				break;
			}
			case "removeEffectsOnExit":
			{
				_removeEffectsOnExit = Boolean.parseBoolean(value);
				break;
			}
			default:
			{
				super.setParameter(name, value);
			}
		}
	}
	
	@Override
	protected void onEnter(Creature creature)
	{
		if (_skills != null)
		{
			Future<?> task = _task;
			if (task == null)
			{
				synchronized (this)
				{
					task = _task;
					if (task == null)
					{
						_task = task = ThreadPool.scheduleAtFixedRate(new ApplySkill(), _initialDelay, _reuse);
					}
				}
			}
		}
		
		if (creature.isPlayer())
		{
			creature.setInsideZone(ZoneId.ALTERED, true);
			if (_isShowDangerIcon)
			{
				creature.setInsideZone(ZoneId.DANGER_AREA, true);
				creature.sendPacket(new EtcStatusUpdate(creature.asPlayer()));
			}
		}
	}
	
	@Override
	protected void onExit(Creature creature)
	{
		if (creature.isPlayer())
		{
			creature.setInsideZone(ZoneId.ALTERED, false);
			if (_isShowDangerIcon)
			{
				creature.setInsideZone(ZoneId.DANGER_AREA, false);
				if (!creature.isInsideZone(ZoneId.DANGER_AREA))
				{
					creature.sendPacket(new EtcStatusUpdate(creature.asPlayer()));
				}
			}
			
			if (_removeEffectsOnExit && (_skills != null))
			{
				for (Entry<Integer, Integer> e : _skills.entrySet())
				{
					final Skill skill = SkillData.getInstance().getSkill(e.getKey().intValue(), e.getValue().intValue());
					if ((skill != null) && creature.isAffectedBySkill(skill.getId()))
					{
						creature.stopSkillEffects(SkillFinishType.REMOVED, skill.getId());
					}
				}
			}
		}
		
		if (getCharactersInside().isEmpty() && (_task != null))
		{
			_task.cancel(true);
			_task = null;
		}
	}
	
	public int getChance()
	{
		return _chance;
	}
	
	public void addSkill(int skillId, int skillLevel)
	{
		if (skillLevel < 1) // remove skill
		{
			removeSkill(skillId);
			return;
		}
		
		if (_skills == null)
		{
			synchronized (this)
			{
				if (_skills == null)
				{
					_skills = new ConcurrentHashMap<>(3);
				}
			}
		}
		
		_skills.put(skillId, skillLevel);
	}
	
	public void removeSkill(int skillId)
	{
		if (_skills != null)
		{
			_skills.remove(skillId);
		}
	}
	
	public void clearSkills()
	{
		if (_skills != null)
		{
			_skills.clear();
		}
	}
	
	public int getSkillLevel(int skillId)
	{
		if ((_skills == null) || !_skills.containsKey(skillId))
		{
			return 0;
		}
		
		return _skills.get(skillId);
	}

	public Map<Integer, Integer> configuredRanks()
	{
		return _skills == null ? Map.of() : Map.copyOf(_skills);
	}

	/** Build an unregistered copy of a native zone for one private Academy instance. */
	public EffectZone academyEfficacyCopy(Player owner, Skill rank, ZoneForm footprint)
	{
		if (rank == null || !SeedOfAnnihilationEfficacy.supplies(getId(), rank.getId(), rank.getLevel()))
		{ throw new IllegalArgumentException("ACADEMY_ZONE_EFFICACY_RANK"); }
		return academyCopy(owner, rank, footprint, false);
	}

	public EffectZone academyFixedCopy(Player owner, Skill rank, ZoneForm footprint)
	{
		return academyFixedCopy(owner, rank, footprint, null);
	}

	public EffectZone academyFixedCopy(Player owner, Skill rank, ZoneForm footprint, Boolean night)
	{
		if (rank == null || getSkillLevel(rank.getId()) != rank.getLevel())
		{ throw new IllegalArgumentException("ACADEMY_ZONE_FIXED_RANK"); }
		if (night != null && (rank.getId() != 5399 || rank.getLevel() != 1 || !"area_dehydration".equals(getName())))
		{ throw new IllegalArgumentException("ACADEMY_ZONE_STOCK_TIME_SOURCE"); }
		final var copy = academyCopy(owner, rank, footprint, true);
		copy._academyNight = night;
		return copy;
	}

	public boolean suppliesAcademyRank(Player player, Skill rank)
	{
		return rank != null && AcademyEffectTrace.privateOwner(player) && isAffected(player)
			&& ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) == this
			&& getSkillLevel(rank.getId()) == rank.getLevel();
	}

	private EffectZone academyCopy(Player owner, Skill rank, ZoneForm footprint, boolean fixed)
	{
		if (!AcademyEffectTrace.privateOwner(owner) || !owner.getNativeWorkOwner().isCurrent() || owner.getInstanceId() <= 0
			|| footprint == null || !isAffected(owner)
			|| ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) != this || !isEnabled())
		{ throw new IllegalArgumentException("ACADEMY_ZONE_SOURCE"); }
		final var copy = new EffectZone(getId());
		copy._chance = _chance;
		copy._initialDelay = _initialDelay;
		copy._reuse = _reuse;
		copy._bypassConditions = _bypassConditions;
		copy._isShowDangerIcon = _isShowDangerIcon;
		copy._removeEffectsOnExit = _removeEffectsOnExit;
		copy._academyInstance = owner.getInstanceId();
		copy._academySource = this;
		copy._academyFixedRank = fixed;
		copy.setTargetType(getTargetType());
		copy.setInstanceId(copy._academyInstance);
		copy.setZone(footprint);
		copy.addSkill(rank.getId(), rank.getLevel());
		return copy;
	}

	public boolean academyRecipient(Creature creature, Skill rank)
	{
		return rank != null && academyMember(creature) && isCharacterInZone(creature) && isInsideZone(creature)
			&& getSkillLevel(rank.getId()) == rank.getLevel();
	}

	private boolean academyMember(Creature creature)
	{
		return _academySource != null && creature instanceof Player player && AcademyEffectTrace.privateOwner(player)
			&& player.getInstanceId() == _academyInstance && player.getNativeWorkOwner().isCurrent()
			&& !player.getNativeWorkOwner().sealed() && _academySource.isAffected(player);
	}

	@Override
	public void revalidateInZone(Creature creature)
	{
		if (_academySource != null && !academyMember(creature)) { removeCharacter(creature); }
		else { super.revalidateInZone(creature); }
	}

	private void pulse(Creature creature, Skill rank, boolean passed)
	{
		if (_academyInstance == 0)
		{
			if (passed) { rank.applyEffects(creature, creature); }
			return;
		}
		synchronized (this)
		{
			if (academyRecipient(creature, rank))
			{
				final Player player = creature.asPlayer();
				if (_academyFixedRank) { AcademyEffectTrace.zoneTrial(this, player, rank, passed); }
				if (passed) { AcademyEffectTrace.zonePulse(this, player, rank, _academyFixedRank); }
			}
		}
	}

	private boolean admitsPulse(Creature creature, Skill rank)
	{
		if (_bypassConditions) { return true; }
		if (_academyNight == null) { return rank.checkCondition(creature, creature, false); }
		try
		{
			return ConditionGameTime.withStockCaptureNight(_academyNight, () -> rank.checkCondition(creature, creature, false));
		}
		catch (Exception failure) { throw new IllegalStateException("ACADEMY_ZONE_STOCK_TIME", failure); }
	}
	
	private class ApplySkill implements Runnable
	{
		protected ApplySkill()
		{
			if (_skills == null)
			{
				throw new IllegalStateException("No skills defined.");
			}
		}
		
		@Override
		public void run()
		{
			if (getCharactersInside().isEmpty())
			{
				if (_task != null)
				{
					_task.cancel(false);
					_task = null;
				}
				return;
			}
			
			if (!isEnabled())
			{
				return;
			}
			
			for (Creature character : getCharactersInside())
			{
				if (character == null) { continue; }
				PlayerNativeWork.run(character, Collections.emptyList(), "ZONE_EFFECT", () ->
				{
					if (character.isPlayer() && !character.isDead())
					{
						final boolean passed = Rnd.get(100) < _chance;
						if (!passed && !_academyFixedRank) { return; }
						for (Entry<Integer, Integer> e : _skills.entrySet())
						{
							final Skill skill = SkillData.getInstance().getSkill(e.getKey().intValue(), e.getValue().intValue());
								if (skill != null)
							{
									final boolean eligible = admitsPulse(character, skill);
									if (eligible && !character.isAffectedBySkill(skill.getId()))
								{
									pulse(character, skill, passed);
								}
									else if (_academyFixedRank && passed && !eligible && academyRecipient(character, skill))
									{
										AcademyEffectTrace.zoneConditionRefused(EffectZone.this, character.asPlayer(), skill);
									}
							}
						}
					}
				});
			}
		}
	}
}
