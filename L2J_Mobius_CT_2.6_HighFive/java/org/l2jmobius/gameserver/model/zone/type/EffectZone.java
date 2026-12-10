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
import java.util.List;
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
import org.l2jmobius.gameserver.model.actor.instance.Monster;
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
	public static final String SWAMP_NPC_SOURCE = "godad_swamp_monster1";
	public static final List<Integer> SWAMP_MONSTERS = List.of(21508, 21509, 21510, 21511, 21512);
	private static final Map<Integer, Integer> SWAMP_RANKS = Map.of(4644, 2, 4645, 3, 4647, 3);

	int _chance;
	private int _initialDelay;
	private int _reuse;
	protected boolean _bypassConditions;
	private boolean _isShowDangerIcon;
	private boolean _removeEffectsOnExit;
	private int _academyInstance;
	private EffectZone _academySource;
	private Player _academyObserver;
	private Monster _academyDefeatTrigger;
	private Monster _academyCharm;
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
		final var copy = academyCopy(owner, owner, footprint, false, true);
		copy.addSkill(rank.getId(), rank.getLevel());
		return copy;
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
		final var copy = academyCopy(owner, owner, footprint, true, true);
		copy.addSkill(rank.getId(), rank.getLevel());
		copy._academyNight = night;
		return copy;
	}

	public boolean suppliesAcademyRank(Player player, Skill rank)
	{
		return rank != null && AcademyEffectTrace.privateOwner(player) && isAffected(player)
			&& ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) == this
			&& getSkillLevel(rank.getId()) == rank.getLevel();
	}

	public boolean suppliesAcademySwampRank(Player observer, Monster recipient, Skill rank)
	{
		return rank != null && recipient != null && AcademyEffectTrace.privateOwner(observer) && observer.getInstanceId() == recipient.getInstanceId()
			&& SWAMP_MONSTERS.contains(recipient.getId()) && !recipient.isRaid() && isAffected(recipient) && isSwampNpcSource()
			&& ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) == this && getSkillLevel(rank.getId()) == rank.getLevel();
	}

	public boolean isSwampNpcSource()
	{
		return getTargetType() == InstanceType.Npc && getName() != null && getName().matches("godad_swamp_monster(?:[1-9]|1[0-9]|2[0-6])")
			&& configuredRanks().equals(SWAMP_RANKS);
	}

	public EffectZone academySwampCopy(Player observer, Monster recipient, Skill rank, ZoneForm footprint)
	{
		if (!suppliesAcademySwampRank(observer, recipient, rank)) { throw new IllegalArgumentException("ACADEMY_SWAMP_ZONE_SOURCE"); }
		final var copy = academyCopy(observer, recipient, footprint, true, true);
		copy._academyObserver = observer;
		configuredRanks().forEach(copy::addSkill);
		return copy;
	}

	public boolean admitsSwampForecast(Player observer, Monster recipient, Skill rank)
	{
		if (rank == null || !isEnabled() || recipient.isAlikeDead() || recipient.isRaid() || observer.isInOlympiadMode()
			|| observer.getInstanceId() != recipient.getInstanceId() || !SWAMP_MONSTERS.contains(recipient.getId())
			|| getSkillLevel(rank.getId()) != rank.getLevel() || !admitsPulse(recipient, rank)) { return false; }
		if (_academySource != null) { return _academyObserver == observer && academyRecipient(recipient, rank); }
		return isSwampNpcSource() && isAffected(recipient) && isCharacterInZone(recipient) && isInsideZone(recipient)
			&& ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) == this;
	}

	public boolean suppliesAcademyDefeatRank(Player owner, Monster trigger, Skill rank)
	{
		return rank != null && (getId() == ShyeedVictoryZone.ZONE && rank.getId() == ShyeedVictoryZone.SKILL && rank.getLevel() == ShyeedVictoryZone.RANK
			|| getId() == NaiaSporeChallenge.ZONE && rank.getId() == NaiaSporeChallenge.SKILL && rank.getLevel() == NaiaSporeChallenge.RANK)
			&& AcademyEffectTrace.privateOwner(owner) && defeatUnlocked(trigger)
			&& trigger.getInstanceId() == owner.getInstanceId() && isAffected(owner, false)
			&& ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) == this;
	}

	public EffectZone academyDefeatCopy(Player owner, Monster trigger, Skill rank, ZoneForm footprint)
	{
		if (!suppliesAcademyDefeatRank(owner, trigger, rank)) { throw new IllegalArgumentException("ACADEMY_DEFEAT_ZONE"); }
		final var copy = academyCopy(owner, owner, footprint, true, false);
		copy._academyDefeatTrigger = trigger;
		copy.addSkill(rank.getId(), rank.getLevel());
		return copy;
	}

	private boolean defeatUnlocked(Monster trigger)
	{
		return ShyeedVictoryZone.unlocked(trigger, this) || NaiaSporeChallenge.unlocked(trigger, this);
	}

	public boolean suppliesAcademyCharmRank(Player owner, Monster charm, Skill rank)
	{
		if (!AcademyEffectTrace.privateOwner(owner) || owner.getParty() == null || charm == null || !charm.isSpawned() || charm.isAlikeDead()
			|| owner.getParty().getMemberCount() < FourSepulcherHazards.MIN_PARTY || charm.getInstanceId() != owner.getInstanceId()
			|| !isAffected(owner, false) || ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) != this)
		{ return false; }
		final var source = FourSepulcherHazards.forCharm(charm.getId());
		return source != null && source.supplies(this) && rank != null && rank.getId() == source.skill() && rank.getLevel() == source.rank();
	}

	public EffectZone academyCharmCopy(Player owner, Monster charm, Skill rank, ZoneForm footprint)
	{
		if (!suppliesAcademyCharmRank(owner, charm, rank)) { throw new IllegalArgumentException("ACADEMY_SEPULCHER_HAZARD_ZONE"); }
		final var copy = academyCopy(owner, owner, footprint, true, false);
		copy._academyCharm = charm;
		copy.addSkill(rank.getId(), rank.getLevel());
		copy.setEnabled(false);
		FourSepulcherHazards.activate(FourSepulcherHazards.WAVE, copy, this);
		return copy;
	}

	private EffectZone academyCopy(Player owner, Creature recipient, ZoneForm footprint, boolean fixed, boolean requireEnabled)
	{
		if (!AcademyEffectTrace.privateOwner(owner) || !owner.getNativeWorkOwner().isCurrent() || owner.getInstanceId() <= 0
			|| recipient.getInstanceId() != owner.getInstanceId() || footprint == null || !isAffected(recipient, requireEnabled)
			|| ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) != this)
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
		return copy;
	}

	public boolean academyRecipient(Creature creature, Skill rank)
	{
		return rank != null && academyMember(creature) && isCharacterInZone(creature) && isInsideZone(creature)
			&& getSkillLevel(rank.getId()) == rank.getLevel();
	}

	/** Admission for a read-only prediction of the current or next native player pulse. */
	public boolean admitsDamageForecast(Player player, Skill rank)
	{
		if (player == null || rank == null || !isEnabled() || player.isAlikeDead() || player.isInOlympiadMode()
			|| !rank.hasNegativeEffect() || getSkillLevel(rank.getId()) != rank.getLevel())
		{ return false; }
		final boolean member = _academySource != null ? academyRecipient(player, rank)
			: isCharacterInZone(player) && isInsideZone(player) && isAffected(player)
				&& ZoneManager.getInstance().getZoneById(getId(), EffectZone.class) == this;
		return member && (hasActiveDamagePulse(player, rank) || !player.isAffectedBySkill(rank.getId()) && admitsPulse(player, rank));
	}

	public boolean hasActiveDamagePulse(Player player, Skill rank)
	{
		final var active = player.getEffectList().getBuffInfoBySkillId(rank.getId());
		return active != null && active.getSkill() == rank && active.isInUse() && active.getTime() > 0
			&& active.getEffector() == player && active.getEffected() == player;
	}

	private boolean academyMember(Creature creature)
	{
		if (_academySource == null || creature.getInstanceId() != _academyInstance
			|| !_academySource.isAffected(creature, _academyDefeatTrigger == null && _academyCharm == null)) { return false; }
		if (_academyDefeatTrigger != null && (_academyDefeatTrigger.getInstanceId() != _academyInstance
			|| !_academySource.defeatUnlocked(_academyDefeatTrigger))) { return false; }
		if (_academyCharm != null)
		{
			if (FourSepulcherHazards.stops(_academyCharm, _academySource)) { setEnabled(false); }
			if (!isEnabled() || _academyCharm.getInstanceId() != _academyInstance || !_academyCharm.isSpawned() || _academyCharm.isAlikeDead())
			{ return false; }
		}
		final Player observer = academyObserver(creature);
		return AcademyEffectTrace.privateOwner(observer) && observer.getInstanceId() == _academyInstance
			&& observer.getNativeWorkOwner().isCurrent() && !observer.getNativeWorkOwner().sealed()
			&& (_academyObserver == null || creature instanceof Monster monster && !monster.isRaid() && SWAMP_MONSTERS.contains(monster.getId()));
	}

	private Player academyObserver(Creature recipient) { return _academyObserver == null ? recipient.asPlayer() : _academyObserver; }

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
				final Player observer = academyObserver(creature);
				if (_academyFixedRank) { AcademyEffectTrace.zoneTrial(this, observer, creature, rank, passed); }
				if (passed) { AcademyEffectTrace.zonePulse(this, observer, creature, rank, _academyFixedRank); }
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

	private void runPulse(Creature character, Runnable action)
	{
		if (_academyObserver == null) { PlayerNativeWork.run(character, Collections.emptyList(), "ZONE_EFFECT", action); }
		else { PlayerNativeWork.run(_academyObserver, List.of(character), "ACADEMY_NPC_ZONE_EFFECT", action); }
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
				runPulse(character, () ->
				{
					if (!character.isDead() && (character.isPlayer() || character.isNpc() && getTargetType().isType(InstanceType.Npc)))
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
										AcademyEffectTrace.zoneConditionRefused(EffectZone.this, academyObserver(character), character, skill);
									}
							}
						}
					}
				});
			}
		}
	}
}
