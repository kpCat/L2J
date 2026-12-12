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
package org.l2jmobius.gameserver.model.actor.status;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.logging.Logger;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.model.actor.Attackable;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.InventoryRecoveryCharm;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerLinkedAttackEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;

public class CreatureStatus
{
	protected static final Logger LOGGER = Logger.getLogger(CreatureStatus.class.getName());
	
	private final Creature _creature;
	
	private double _currentHp = 0; // Current HP of the Creature
	private volatile long _nativeHpRevision;
	private double _currentMp = 0; // Current MP of the Creature
	
	/** Array containing all clients that need to be notified about hp/mp updates of the Creature */
	private Set<Creature> _statusListener;
	
	private Future<?> _regTask;
	
	protected byte _flagsRegenActive = 0;
	
	protected static final byte REGEN_FLAG_CP = 4;
	private static final byte REGEN_FLAG_HP = 1;
	private static final byte REGEN_FLAG_MP = 2;
	
	public CreatureStatus(Creature creature)
	{
		_creature = creature;
	}
	
	/**
	 * Add the object to the list of Creature that must be informed of HP/MP updates of this Creature.<br>
	 * <br>
	 * <b><u>Concept</u>:</b><br>
	 * <br>
	 * Each Creature owns a list called <b>_statusListener</b> that contains all Player to inform of HP/MP updates.<br>
	 * Players who must be informed are players that target this Creature.<br>
	 * When a RegenTask is in progress sever just need to go through this list to send Server->Client packet StatusUpdate.<br>
	 * <br>
	 * <b><u>Example of use</u>:</b>
	 * <ul>
	 * <li>Target a PC or NPC</li>
	 * <ul>
	 * @param object Creature to add to the listener
	 */
	public void addStatusListener(Creature object)
	{
		if (object == _creature)
		{
			return;
		}
		
		getStatusListener().add(object);
	}
	
	/**
	 * Remove the object from the list of Creature that must be informed of HP/MP updates of this Creature.<br>
	 * <br>
	 * <b><u>Concept</u>:</b><br>
	 * <br>
	 * Each Creature owns a list called <b>_statusListener</b> that contains all Player to inform of HP/MP updates.<br>
	 * Players who must be informed are players that target this Creature.<br>
	 * When a RegenTask is in progress sever just need to go through this list to send Server->Client packet StatusUpdate.<br>
	 * <br>
	 * <b><u>Example of use </u>:</b>
	 * <ul>
	 * <li>Untarget a PC or NPC</li>
	 * </ul>
	 * @param object Creature to add to the listener
	 */
	public void removeStatusListener(Creature object)
	{
		getStatusListener().remove(object);
	}
	
	/**
	 * Return the list of Creature that must be informed of HP/MP updates of this Creature.<br>
	 * <br>
	 * <b><u>Concept</u>:</b><br>
	 * <br>
	 * Each Creature owns a list called <b>_statusListener</b> that contains all Player to inform of HP/MP updates.<br>
	 * Players who must be informed are players that target this Creature.<br>
	 * When a RegenTask is in progress sever just need to go through this list to send Server->Client packet StatusUpdate.
	 * @return The list of Creature to inform or null if empty
	 */
	public Set<Creature> getStatusListener()
	{
		if (_statusListener == null)
		{
			_statusListener = ConcurrentHashMap.newKeySet();
		}
		
		return _statusListener;
	}
	
	// place holder, only PcStatus has CP
	public void reduceCp(int value)
	{
	}
	
	/**
	 * Reduce the current HP of the Creature and launch the doDie Task if necessary.
	 * @param value
	 * @param attacker
	 */
	public void reduceHp(double value, Creature attacker)
	{
		reduceHp(value, attacker, true, false, false);
	}
	
	public void reduceHp(double value, Creature attacker, boolean isHpConsumption)
	{
		reduceHp(value, attacker, true, false, isHpConsumption);
	}
	
	public void reduceHp(double value, Creature attacker, boolean awake, boolean isDOT, boolean isHPConsumption)
	{
		reduceCreatureHp(value, attacker, awake, isDOT, isHPConsumption, null);
	}

	/** Native status subclasses retain their normal admission. Only attackable status carries skill evidence. */
	public void reduceHp(double value, Creature attacker, boolean awake, boolean isDOT, boolean isHPConsumption, Skill sourceSkill)
	{
		reduceHp(value, attacker, awake, isDOT, isHPConsumption);
	}

	protected final void reduceCreatureHp(double value, Creature attacker, boolean awake, boolean isDOT, boolean isHPConsumption, Skill sourceSkill)
	{
		if (_creature.isDead())
		{
			return;
		}
		
		// invul handling
		if (!isHPConsumption && (_creature.isInvul() && !isDOT
			|| _creature.isAffected(EffectFlag.COMBAT_DAMAGE_BLOCKED)))
		{
			return;
		}
		
		if (attacker != null)
		{
			final Player attackerPlayer = attacker.asPlayer();
			if ((attackerPlayer != null) && attackerPlayer.isGM() && !attackerPlayer.getAccessLevel().canGiveDamage())
			{
				return;
			}
		}
		
		if (!isDOT && !isHPConsumption)
		{
			_creature.stopEffectsOnDamage(awake, attacker);
			if (_creature.isStunned() && (Rnd.get(10) == 0))
			{
				_creature.stopStunning(true);
			}
		}
		
		if (value > 0)
		{
			final boolean linked = !isHPConsumption && PhantomCombatExperience.observesLinkedAttacks() && PlayerLinkedAttackEvidence.watches(_creature);
			final boolean academy = !isDOT && !isHPConsumption && AcademyImpact.watches(_creature, attacker)
				|| org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.watchesPool(_creature, attacker);
			if ((_creature instanceof Attackable target) && target.isMonster() && (attacker instanceof Player player) && player.isNativeWorkManaged() && !isHPConsumption)
			{
				final double observedHp = _currentHp;
				setCurrentHp(afterDamage(observedHp, value), true, player, false, observedHp, sourceSkill, isDOT, linked || academy ? attacker : null);
			}
			else if (linked || academy)
			{
				final double observedHp = _currentHp;
				setCurrentHp(afterDamage(observedHp, value), true, null, false, observedHp, sourceSkill, isDOT, attacker);
			}
			else
			{
				setCurrentHp(afterDamage(_currentHp, value));
			}
		}
		
		if ((_creature.getCurrentHp() < 0.5) && _creature.isMortal()) // Die
		{
			_creature.abortAttack();
			_creature.abortCast();
			
			_creature.doDie(attacker);
		}
	}
	
	/** Pure subtraction at the pool boundary, after damage admission and mitigation. */
	public static double afterDamage(double pool, double amount)
	{
		return Math.max(pool - amount, 0);
	}

	public void reduceMp(double value)
	{
		setCurrentMp(Math.max(_currentMp - value, 0));
	}
	
	/**
	 * Start the HP/MP/CP Regeneration task.<br>
	 * <br>
	 * <b><u>Actions</u>:</b>
	 * <ul>
	 * <li>Calculate the regen task period</li>
	 * <li>Launch the HP/MP/CP Regeneration task with Medium priority</li>
	 * </ul>
	 */
	public synchronized void startHpMpRegeneration()
	{
		if (_creature instanceof Player player && player.isNativeStatProjection()) { return; }
		if ((_regTask == null) && !_creature.isDead())
		{
			// Get the Regeneration period
			final int period = Formulas.getRegeneratePeriod(_creature);
			
			// Create the HP/MP/CP Regeneration task
			_regTask = PlayerNativeWork.scheduleAtFixedRate(_creature instanceof Player player ? player : null, "PLAYER_REGEN", this::doRegeneration, period, period);
		}
	}
	
	/**
	 * Stop the HP/MP/CP Regeneration task.<br>
	 * <br>
	 * <b><u>Actions</u>:</b>
	 * <ul>
	 * <li>Set the RegenActive flag to False</li>
	 * <li>Stop the HP/MP/CP Regeneration task</li>
	 * </ul>
	 */
	public synchronized void stopHpMpRegeneration()
	{
		if (_regTask != null)
		{
			// Stop the HP/MP/CP Regeneration task
			_regTask.cancel(false);
			_regTask = null;
			
			// Set the RegenActive flag to false
			_flagsRegenActive = 0;
		}
		if (_creature instanceof Player player)
		{
			final var evidence = PlayerNativeWork.observationEvidence(player);
			if (evidence != null) { evidence.pauseRegeneration(nativeVitalsFull(), _creature.isDead()); }
		}
	}
	
	// place holder, only PcStatus has CP
	public double getCurrentCp()
	{
		return 0;
	}
	
	// place holder, only PcStatus has CP
	public void setCurrentCp(double newCp)
	{
	}
	
	public double getCurrentHp()
	{
		return _currentHp;
	}
	
	public void setCurrentHp(double newHp)
	{
		setCurrentHp(newHp, true);
	}
	
	/**
	 * Sets the current hp of this character.
	 * @param newHp the new hp
	 * @param broadcastPacket if true StatusUpdate packet will be broadcasted.
	 * @return @{code true} if hp was changed, @{code false} otherwise.
	 */
	public boolean setCurrentHp(double newHp, boolean broadcastPacket)
	{
		return setCurrentHp(newHp, broadcastPacket, false);
	}
	protected boolean setCurrentHp(double newHp, boolean broadcastPacket, boolean nativeRegeneration)
	{
		return setCurrentHp(newHp, broadcastPacket, nativeRegeneration, null, Double.NaN);
	}
	protected boolean setCurrentHp(double newHp, boolean broadcastPacket, boolean nativeRegeneration, Player damageAttacker, double observedHp)
	{
		return setCurrentHp(newHp, broadcastPacket, damageAttacker, nativeRegeneration, observedHp);
	}

	protected boolean setCurrentHp(double newHp, boolean broadcastPacket, boolean nativeRegeneration,
		Player damageAttacker, double observedHp, Creature rawSource)
	{
		return setCurrentHp(newHp, broadcastPacket, damageAttacker, nativeRegeneration, observedHp, null, false, rawSource);
	}
	
	private boolean setCurrentHp(double newHp, boolean broadcastPacket, Player damageAttacker, boolean nativeRegeneration, double observedHp)
	{
		return setCurrentHp(newHp, broadcastPacket, damageAttacker, nativeRegeneration, observedHp, null, false, null);
	}

	public long nativeHpRevision() { return _nativeHpRevision; }

	private boolean setCurrentHp(double newHp, boolean broadcastPacket, Player damageAttacker, boolean nativeRegeneration,
		double observedHp, Skill sourceSkill, boolean periodic, Creature rawSource)
	{
		final PlayerNativeWork.Owner damageOwner = (damageAttacker != null) && (_creature instanceof Attackable) ? damageAttacker.getNativeWorkOwner() : null;
		final PlayerNativeEvidence damageEvidence = (damageOwner != null) && (damageOwner.player() == damageAttacker) && damageOwner.isCurrent() ? damageOwner.evidence() : null;
		PlayerNativeEvidence.Target damageTarget = null;
		double actualHpDelta = 0;
		boolean uncontestedWrite = false;
		
		// Get the Max HP of the Creature
		final int currentHp = (int) _currentHp;
		final double maxHp = _creature.getMaxHp();
		
		// Tempfix for updating UserInfo when skills like Final Frenzy and Final Fortress conditions activate.
		final double thirtyPercent = maxHp * 0.3;
		final boolean updateUserInfo = _creature.isPlayer() && (((currentHp < thirtyPercent) && (newHp > thirtyPercent)) || ((currentHp > thirtyPercent) && (newHp < thirtyPercent)));
		final double beforeHp;
		final double settledHp;
		
		synchronized (this)
		{
			if (_creature.isDead())
			{
				if ((damageAttacker != null) && (_creature instanceof Player target))
				{
					org.l2jmobius.gameserver.phantoms.learning.LearningCastEvidence.pvpPoolInterfered(target, damageAttacker);
				}
				return false;
			}
			beforeHp = _currentHp;
			
			if (newHp >= maxHp)
			{
				// Set the RegenActive flag to false
				_currentHp = maxHp;
				_flagsRegenActive &= ~REGEN_FLAG_HP;
				
				// Stop the HP/MP/CP Regeneration task
				if (_flagsRegenActive == 0)
				{
					stopHpMpRegeneration();
				}
			}
			else
			{
				// Set the RegenActive flag to true
				_currentHp = newHp;
				_flagsRegenActive |= REGEN_FLAG_HP;
				
				// Start the HP/MP/CP Regeneration task with Medium priority
				startHpMpRegeneration();
			}
			PlayerNativeEvidence.basicAttackHpWritten(_creature, damageAttacker, damageOwner, sourceSkill, periodic,
				nativeRegeneration, observedHp, beforeHp, _currentHp);
			AcademyImpact.poolWritten(_creature, rawSource, false, observedHp, beforeHp, _currentHp);
			if (!nativeRegeneration) { AcademyImpact.hpPaid(_creature, beforeHp, _currentHp); }
			org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.pool(_creature, rawSource, sourceSkill, nativeRegeneration,
				observedHp, "HP", beforeHp, _currentHp);
			if (PhantomCombatExperience.observesLinkedAttacks())
			{
				_nativeHpRevision++;
				PlayerLinkedAttackEvidence.written(_creature, rawSource, sourceSkill, periodic, nativeRegeneration, observedHp, beforeHp, _currentHp);
			}
			// Attribute this write, not a before/after read that could include another attacker's hit.
			if ((damageEvidence != null) && (_creature instanceof Attackable target) && (target.getInstanceId() == damageAttacker.getInstanceId()))
			{
				damageTarget = target.getNativeEvidenceTarget();
				actualHpDelta = beforeHp - _currentHp;
				uncontestedWrite = beforeHp == observedHp;
			}
			if ((damageAttacker != null) && !nativeRegeneration && (_creature instanceof Player target))
			{
				if (beforeHp != observedHp)
				{
					org.l2jmobius.gameserver.phantoms.learning.LearningCastEvidence.pvpPoolInterfered(target, damageAttacker);
				}
				else if (_currentHp < beforeHp)
				{
					org.l2jmobius.gameserver.phantoms.learning.LearningCastEvidence.pvpHpWritten(target, damageAttacker, beforeHp, _currentHp);
				}
			}
			org.l2jmobius.gameserver.phantoms.learning.HealEvidenceV3.hpWritten(_creature, beforeHp, _currentHp, nativeRegeneration);
			org.l2jmobius.gameserver.phantoms.combat.PhantomAreaControl131.observedHealWritten(_creature, beforeHp, _currentHp, nativeRegeneration);
			observeRegeneration(nativeRegeneration ? _currentHp - beforeHp : 0, 0);
			settledHp = _currentHp;
		}
		if ((damageTarget != null) && (damageAttacker.getNativeWorkOwner() == damageOwner) && damageOwner.isCurrent() && damageEvidence.matches(damageAttacker.getObjectId(), damageOwner.epoch()))
		{
			final var skillDamage = !periodic && sourceSkill != null && uncontestedWrite && observedHp - actualHpDelta >= 0.5 && actualHpDelta > 0
				? PlayerNativeEvidence.attributedSkillDamage(damageAttacker, damageOwner, damageTarget, sourceSkill) : null;
			if (periodic && sourceSkill != null)
			{
				// A lethal or floor-clipped tick does not establish the untruncated rate.
				PlayerNativeEvidence.periodicHpWritten(damageAttacker, _creature, sourceSkill, actualHpDelta,
					uncontestedWrite && observedHp - actualHpDelta > 1);
			}
			damageEvidence.damage(damageTarget, actualHpDelta, skillDamage);
			PlayerNativeWork.combatDamage(damageAttacker, damageOwner, damageEvidence, actualHpDelta);
			if (uncontestedWrite)
			{
				org.l2jmobius.gameserver.phantoms.learning.LearningCastEvidence.actualDamage(damageAttacker, damageOwner, damageTarget, actualHpDelta, observedHp, observedHp - actualHpDelta);
			}
		}
		
		if (!nativeRegeneration) { InventoryRecoveryCharm.LIFE.afterDrop(_creature, beforeHp, settledHp, maxHp); }
		final boolean hpWasChanged = currentHp != _currentHp;
		
		// Send the Server->Client packet StatusUpdate with current HP and MP to all other Player to inform
		if (hpWasChanged && broadcastPacket)
		{
			_creature.broadcastStatusUpdate();
		}
		
		if (updateUserInfo)
		{
			_creature.asPlayer().updateUserInfo();
		}
		
		return hpWasChanged;
	}
	
	public void setCurrentHpMp(double newHp, double newMp)
	{
		final boolean hpChanged = setCurrentHp(newHp, false);
		final boolean mpChanged = setCurrentMp(newMp, false);
		if (hpChanged || mpChanged)
		{
			_creature.broadcastStatusUpdate();
		}
	}
	
	public double getCurrentMp()
	{
		return _currentMp;
	}
	
	public void setCurrentMp(double newMp)
	{
		setCurrentMp(newMp, true);
	}
	
	/**
	 * Sets the current mp of this character.
	 * @param newMp the new mp
	 * @param broadcastPacket if true StatusUpdate packet will be broadcasted.
	 * @return @{code true} if mp was changed, @{code false} otherwise.
	 */
	public boolean setCurrentMp(double newMp, boolean broadcastPacket)
	{
		return setCurrentMp(newMp, broadcastPacket, false);
	}
	protected boolean setCurrentMp(double newMp, boolean broadcastPacket, boolean nativeRegeneration)
	{
		// Get the Max MP of the Creature
		final int currentMp = (int) _currentMp;
		final int maxMp = _creature.getMaxMp();
		final double beforeMp;
		final double settledMp;
		
		synchronized (this)
		{
			if (_creature.isDead())
			{
				return false;
			}
			beforeMp = _currentMp;
			
			if (newMp >= maxMp)
			{
				// Set the RegenActive flag to false
				_currentMp = maxMp;
				_flagsRegenActive &= ~REGEN_FLAG_MP;
				
				// Stop the HP/MP/CP Regeneration task
				if (_flagsRegenActive == 0)
				{
					stopHpMpRegeneration();
				}
			}
			else
			{
				// Set the RegenActive flag to true
				_currentMp = newMp;
				_flagsRegenActive |= REGEN_FLAG_MP;
				
				// Start the HP/MP/CP Regeneration task with Medium priority
				startHpMpRegeneration();
			}
			org.l2jmobius.gameserver.phantoms.learning.HealEvidenceV3.mpWritten(_creature, beforeMp, _currentMp, nativeRegeneration);
			AcademyImpact.mpWritten(_creature, beforeMp, _currentMp, nativeRegeneration);
			if (!nativeRegeneration) { org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.write(_creature, "MP", beforeMp, _currentMp); }
			org.l2jmobius.gameserver.phantoms.learning.LearningCastEvidence.mpWritten(_creature, beforeMp, _currentMp, nativeRegeneration);
			if (org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.observesResourceWrites()
				|| org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.observesOrdinaryMpWrite())
			{
				org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.castMpWritten(_creature, beforeMp, _currentMp, nativeRegeneration);
			}
			observeRegeneration(0, nativeRegeneration ? _currentMp - beforeMp : 0);
			settledMp = _currentMp;
		}
		
		if (!nativeRegeneration) { InventoryRecoveryCharm.MIND.afterDrop(_creature, beforeMp, settledMp, maxMp); }
		final boolean mpWasChanged = currentMp != _currentMp;
		
		// Send the Server->Client packet StatusUpdate with current HP and MP to all other Player to inform
		if (mpWasChanged && broadcastPacket)
		{
			_creature.broadcastStatusUpdate();
		}
		
		return mpWasChanged;
	}
	private boolean nativeVitalsFull()
	{
		return (_currentHp >= _creature.getMaxRecoverableHp()) && (_currentMp >= _creature.getMaxRecoverableMp());
	}
	private void observeRegeneration(double hpGain, double mpGain)
	{
		if (_creature instanceof Player player)
		{
			final var evidence = PlayerNativeWork.observationEvidence(player);
			if (evidence != null)
			{
				evidence.nativeRegeneration(hpGain, mpGain, nativeVitalsFull(), _creature.isDead(), player.isMoving(), player.getX(), player.getY(), player.getZ());
			}
		}
	}
	
	protected void doRegeneration()
	{
		// Modify the current HP/MP of the Creature and broadcast Server->Client packet StatusUpdate
		if (!_creature.isDead() && ((_currentHp < _creature.getMaxRecoverableHp()) || (_currentMp < _creature.getMaxRecoverableMp())))
		{
			final double newHp = _currentHp + Formulas.calcHpRegen(_creature);
			final double newMp = _currentMp + Formulas.calcMpRegen(_creature);
			setCurrentHpMp(newHp, newMp);
		}
		else
		{
			stopHpMpRegeneration();
		}
	}
	
	public Creature getActiveChar()
	{
		return _creature;
	}
}
