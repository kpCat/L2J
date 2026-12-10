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
package org.l2jmobius.gameserver.model.effects;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.model.StatSet;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.conditions.Condition;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.TraitType;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.model.stats.functions.FuncTemplate;

/**
 * Abstract effect implementation.
 * @author Zoey76, Mobius
 */
public abstract class AbstractEffect
{
	protected static final Logger LOGGER = Logger.getLogger(AbstractEffect.class.getName());
	
	private final Condition _attachCond;
	private List<FuncTemplate> _funcTemplates;
	private final String _name;
	private final int _ticks;
	private final int _focusChargeParameter;
	private final double _periodicHealPower;
	private final double _periodicDamagePower;
	private final double _instantHealPower;
	private final double _instantManaHealPower;
	private final double _instantCpHealPower;
	private final List<SkillHolder> _referencedSkills;
	private final int _linkedDefinitionId;
	private final int _activationSkillId;
	private final StatusSelection _statusSelection;
	private final RestoredItem _restoredItem;
	private final TrapCounter _trapCounter;
	private final NpcHitTrigger _npcHitTrigger;
	private final Set<TraitType> _defenceTraits;

	public record StatusSelection(String category, String slots, int max, int rate) { }
	public record RestoredItem(int id, long count) { }
	public record TrapCounter(boolean detection, int power) { }
	public record NpcHitTrigger(int firstLevel, int lastLevel, int rate) { }
	public record DamageReceivedTrigger(int firstLevel, int lastLevel, int rate, InstanceType attackerType, TargetType targetType) { }
	
	/**
	 * Abstract effect constructor.
	 * @param attachCond the attach condition
	 * @param applyCond the apply condition
	 * @param set the attributes
	 * @param params the parameters
	 */
	protected AbstractEffect(Condition attachCond, Condition applyCond, StatSet set, StatSet params)
	{
		_attachCond = attachCond;
		_name = set.getString("name");
		_ticks = set.getInt("ticks", 0);
		_activationSkillId = "TriggerSkillBySkill".equals(_name) ? params.getInt("castSkillId", 0) : 0;
		_focusChargeParameter = "FocusEnergy".equals(_name) || "FocusSouls".equals(_name) ? params.getInt("charge", 0) : 0;
		_periodicHealPower = "HealOverTime".equals(_name) ? params.getDouble("power", 0) : 0;
		_periodicDamagePower = "DamOverTime".equals(_name) || "DamOverTimePercent".equals(_name) ? params.getDouble("power", 0) : 0;
		_instantHealPower = switch (_name)
		{
			case "Heal" -> params.getDouble("power", 0);
			case "HealPercent" -> params.getInt("power", 0);
			default -> Double.NaN;
		};
		_instantManaHealPower = "ManaHeal".equals(_name) || "ManaHealPercent".equals(_name)
			? params.getDouble("power", 0) : Double.NaN;
		_instantCpHealPower = "CpHeal".equals(_name) || "CpHealPercent".equals(_name)
			? params.getDouble("power", 0) : Double.NaN;
		_referencedSkills = switch (_name)
		{
			case "CallSkill", "SetSkill", "TriggerSkillByDamageDealt", "TriggerSkillByDamageReceived" ->
				List.of(new SkillHolder(params.getInt("skillId", 0), params.getInt("skillLevel", 1)));
			case "TriggerSkillByAvoid", "TriggerSkillBySkill" ->
				List.of(new SkillHolder(params.getInt("skillId", 0), params.getInt("skillLevel", 0)));
			case "ApplySkillEffects" -> referencedSkillList(params.getString("skills", null));
			default -> List.of();
		};
		_linkedDefinitionId = switch (_name)
		{
			case "Summon", "SummonNpc", "SummonTrap" -> params.getInt("npcId", 0);
			case "SummonCubic" -> params.getInt("cubicId", -1);
			case "Transformation" -> params.getInt("id", 0);
			default -> -1;
		};
		_statusSelection = switch (_name)
		{
			case "DispelBySlot" -> new StatusSelection("slot", params.getString("dispel", ""), 0, 100);
			case "DispelBySlotProbability" -> new StatusSelection("slot-probability", params.getString("dispel", ""), 0, params.getInt("rate", 0));
			case "DispelByCategory", "StealAbnormal" -> new StatusSelection(params.getString("slot", ""), "", params.getInt("max", 0), params.getInt("rate", 0));
			case "DispelAll" -> new StatusSelection("all", "", 0, 100);
			default -> null;
		};
		_restoredItem = "Restoration".equals(_name) ? new RestoredItem(params.getInt("itemId", 0), params.getLong("itemCount", 0)) : null;
		_trapCounter = switch (_name)
		{
			case "TrapDetect" -> new TrapCounter(true, params.getInt("power", 0));
			case "TrapRemove" -> new TrapCounter(false, params.getInt("power", 0));
			default -> null;
		};
		_npcHitTrigger = "TriggerSkillByDamageDealt".equals(_name)
			&& params.getBoolean("allowNormalAttack", true)
			&& "ALL".equalsIgnoreCase(params.getString("allowWeapons", "ALL"))
			&& "Creature".equals(params.getString("attackerType", "Creature"))
			&& "ONE".equals(params.getString("targetType", "SELF"))
			? new NpcHitTrigger(params.getInt("minAttackerLevel", 1), params.getInt("maxAttackerLevel", 127), params.getInt("chance", 100))
			: null;
		_defenceTraits = "DefenceTrait".equals(_name) ? defenceTraits(params) : Set.of();
	}

	/** Rank-resolved selector metadata. The native handler owns selection, chance and removal. */
	public StatusSelection getStatusSelection() { return _statusSelection; }

	public RestoredItem getRestoredItem() { return _restoredItem; }

	public TrapCounter getTrapCounter() { return _trapCounter; }
	public NpcHitTrigger getNpcHitTrigger() { return _npcHitTrigger; }
	public DamageReceivedTrigger getDamageReceivedTrigger() { return null; }

	private static List<SkillHolder> referencedSkillList(String skills)
	{
		if (skills == null) { return List.of(); }
		final List<SkillHolder> result = new ArrayList<>();
		for (String pair : skills.split(";"))
		{
			final String[] fields = pair.split(",");
			result.add(new SkillHolder(Integer.parseInt(fields[0]), Integer.parseInt(fields[1])));
		}
		return List.copyOf(result);
	}

	/** Rank-resolved references declared by native call, grant and reactive handlers. Never resolves or fires them. */
	public List<SkillHolder> getReferencedSkills() { return _referencedSkills; }

	public Set<TraitType> defenceTraits() { return _defenceTraits; }

	private static Set<TraitType> defenceTraits(StatSet params)
	{
		final var result = EnumSet.noneOf(TraitType.class);
		for (var trait : TraitType.values())
		{
			if (!(params.getSet().get(trait.name()) instanceof String value)) { continue; }
			try
			{
				final float strength = Float.parseFloat(value);
				if (Float.isFinite(strength) && strength != 0) { result.add(trait); }
			}
			catch (NumberFormatException ignored)
			{
				// The native effect logs and skips malformed trait strengths.
			}
		}
		return Set.copyOf(result);
	}

	/** Native form, cubic or NPC identity from the same resolved rank parameters. */
	public int getLinkedDefinitionId() { return _linkedDefinitionId; }
	public int getActivationSkillId() { return _activationSkillId; }
	
	/**
	 * Creates an effect given the parameters.
	 * @param attachCond the attach condition
	 * @param applyCond the apply condition
	 * @param set the attributes
	 * @param params the parameters
	 * @return the new effect
	 */
	public static AbstractEffect createEffect(Condition attachCond, Condition applyCond, StatSet set, StatSet params)
	{
		final String name = set.getString("name");
		final Class<? extends AbstractEffect> handler = EffectHandler.getInstance().getHandler(name);
		if (handler == null)
		{
			LOGGER.warning(AbstractEffect.class.getSimpleName() + ": Requested unexistent effect handler: " + name);
			return null;
		}
		
		final Constructor<?> constructor;
		try
		{
			constructor = handler.getConstructor(Condition.class, Condition.class, StatSet.class, StatSet.class);
		}
		catch (NoSuchMethodException | SecurityException e)
		{
			LOGGER.warning(AbstractEffect.class.getSimpleName() + ": Requested unexistent constructor for effect handler: " + name + ": " + e.getMessage());
			return null;
		}
		
		try
		{
			return (AbstractEffect) constructor.newInstance(attachCond, applyCond, set, params);
		}
		catch (InstantiationException | IllegalAccessException | IllegalArgumentException | InvocationTargetException e)
		{
			LOGGER.warning(AbstractEffect.class.getSimpleName() + ": Unable to initialize effect handler: " + name + ": " + e.getMessage());
		}
		
		return null;
	}
	
	/**
	 * Tests the attach condition.
	 * @param caster the caster
	 * @param target the target
	 * @param skill the skill
	 * @return {@code true} if there isn't a condition to test or it's passed, {@code false} otherwise
	 */
	public boolean testConditions(Creature caster, Creature target, Skill skill)
	{
		return (_attachCond == null) || _attachCond.test(caster, target, skill);
	}

	/** Read-only metadata for conservative simulation admission; never executes an effect. */
	public boolean hasAttachCondition() { return _attachCond != null; }

	/** Fraction of actual HP damage recovered by an ordinary native drain; unsupported by default. */
	public double getHpDrainRatio() { return 0; }

	/** Loaded rank parameter used by FocusEnergy as a cap and by FocusSouls as a gain. */
	public int getFocusChargeParameter() { return _focusChargeParameter; }

	/** Native HP restored when a single HealOverTime tick runs. */
	public double getPeriodicHealTick() { return _periodicHealPower * getTicksMultiplier(); }

	/** The native HP debit before the recipient's nonlethal floor and mitigation. */
	public double getPeriodicDamageTick(double currentHp)
	{
		return _periodicDamagePower * getTicksMultiplier() * ("DamOverTimePercent".equals(_name) ? currentHp : 1);
	}

	/** Loaded base for an ordinary instant heal, before native stats, shots and critical rolls. */
	public double getBaseInstantHeal(double maximumHp)
	{
		return "HealPercent".equals(_name) ? maximumHp * _instantHealPower / 100.0 : _instantHealPower;
	}

	/** Loaded power of a supported instant MP effect, before native stat modifiers and the MP cap. */
	public double getBaseInstantManaHeal(double maximumMp)
	{
		return "ManaHealPercent".equals(_name) ? maximumMp * _instantManaHealPower / 100.0 : _instantManaHealPower;
	}

	/** Loaded instant CP recovery before the recipient's current recoverable CP limit. */
	public double getBaseInstantCpHeal(double maximumCp)
	{
		return "CpHealPercent".equals(_name) ? maximumCp * _instantCpHealPower / 100.0 : _instantCpHealPower;
	}
	
	/**
	 * Attaches a function template.
	 * @param f the function
	 */
	public void attach(FuncTemplate f)
	{
		if (_funcTemplates == null)
		{
			_funcTemplates = new ArrayList<>(1);
		}
		
		_funcTemplates.add(f);
	}
	
	/**
	 * Gets the effect name.
	 * @return the name
	 */
	public String getName()
	{
		return _name;
	}
	
	/**
	 * Gets the effect ticks
	 * @return the ticks
	 */
	public int getTicks()
	{
		return _ticks;
	}
	
	public double getTicksMultiplier()
	{
		return (getTicks() * PlayerConfig.EFFECT_TICK_RATIO) / 1000f;
	}
	
	public List<FuncTemplate> getFuncTemplates()
	{
		return _funcTemplates;
	}
	
	/**
	 * Calculates whether this effects land or not.<br>
	 * If it lands will be scheduled and added to the character effect list.<br>
	 * Override in effect implementation to change behavior.<br>
	 * <b>Warning:</b> Must be used only for instant effects continuous effects will not call this they have their success handled by activate_rate.
	 * @param effector
	 * @param effected
	 * @param skill
	 * @return {@code true} if this effect land, {@code false} otherwise
	 */
	public boolean calcSuccess(Creature effector, Creature effected, Skill skill)
	{
		return true;
	}
	
	/**
	 * Get this effect's type.
	 * @return the effect type
	 */
	public EffectType getEffectType()
	{
		return EffectType.NONE;
	}
	
	/**
	 * Verify if the buff can start.<br>
	 * Used for continuous effects.
	 * @param effector
	 * @param effected
	 * @param skill
	 * @return {@code true} if all the start conditions are meet, {@code false} otherwise
	 */
	public boolean canStart(Creature effector, Creature effected, Skill skill)
	{
		return true;
	}
	
	public int getSummonResurrectionPower()
	{
		return -1;
	}

	public void onStart(Creature effector, Creature effected, Skill skill)
	{
	}

	public boolean requiresNaturalEnd()
	{
		return false;
	}
	
	public void onSummonMirrorStart(BuffInfo mirror)
	{
		onStart(mirror.getEffector(), mirror.getEffected(), mirror.getSkill());
	}

	public void onSummonMirrorExit(BuffInfo mirror)
	{
		onExit(mirror.getEffector(), mirror.getEffected(), mirror.getSkill());
	}

	/**
	 * Called on each tick.<br>
	 * If the abnormal time is lesser than zero it will last forever.
	 * @param effector
	 * @param effected
	 * @param skill
	 * @return if {@code true} this effect will continue forever, if {@code false} it will stop after abnormal time has passed
	 */
	public boolean onActionTime(Creature effector, Creature effected, Skill skill)
	{
		return false;
	}
	
	/**
	 * Called when the effect is exited.
	 * @param effector
	 * @param effected
	 * @param skill
	 */
	public void onExit(Creature effector, Creature effected, Skill skill)
	{
	}
	
	/**
	 * Get this effect's stats functions.
	 * @param caster the caster
	 * @param target the target
	 * @param skill the skill
	 * @return a list of stat functions.
	 */
	public List<AbstractFunction> getStatFuncs(Creature caster, Creature target, Skill skill)
	{
		if (_funcTemplates == null)
		{
			return Collections.<AbstractFunction> emptyList();
		}
		
		final List<AbstractFunction> functions = new ArrayList<>(_funcTemplates.size());
		for (FuncTemplate functionTemplate : _funcTemplates)
		{
			final AbstractFunction function = functionTemplate.getFunc(caster, target, skill, this);
			if (function != null)
			{
				functions.add(function);
			}
		}
		
		return functions;
	}
	
	/**
	 * Get the effect flags.
	 * @return bit flag for current effect
	 */
	public int getEffectFlags()
	{
		return EffectFlag.NONE.getMask();
	}
	
	@Override
	public String toString()
	{
		return "Effect " + _name;
	}
	
	public void decreaseForce()
	{
	}
	
	public void increaseEffect()
	{
	}
	
	public boolean checkCondition(Object obj)
	{
		return true;
	}
	
	/**
	 * Verify if this effect is an instant effect.
	 * @return {@code true} if this effect is instant, {@code false} otherwise
	 */
	public boolean isInstant()
	{
		return false;
	}
}
