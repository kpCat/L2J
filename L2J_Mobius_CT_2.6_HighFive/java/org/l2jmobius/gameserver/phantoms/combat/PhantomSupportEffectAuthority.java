/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.OptionalInt;

import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** Read-only native abnormal authority used to prevent support recast spam. */
public final class PhantomSupportEffectAuthority
{
	/** Implemented by stock removal handlers so planning can inspect their actual parameters without RNG. */
	public interface DebuffRemoval
	{
		boolean supportsDebuffRemoval();

		List<BuffInfo> possibleRemovals(Player recipient);
	}

	public enum Status
	{
		MISSING,
		NEAR_EXPIRY,
		HEALTHY
	}

	private PhantomSupportEffectAuthority()
	{
	}

	/** Native maintenance uses the same low-MP boundary as party recharge planning. */
	public static boolean maintenanceAffordable(double currentMp, double maximumMp, double cost)
	{
		return Double.isFinite(currentMp) && Double.isFinite(maximumMp) && Double.isFinite(cost) && maximumMp > 0 && cost >= 0 && currentMp - cost >= maximumMp * 0.35;
	}

	public static boolean maintenanceAffordable(Player caster, Skill skill)
	{
		return caster != null && skill != null && maintenanceAffordable(caster.getCurrentMp(), caster.getMaxMp(), Math.max(skill.getMpInitialConsume() + skill.getMpConsume(), caster.getStat().getMpInitialConsume(skill) + caster.getStat().getMpConsume(skill)));
	}

	/** Learned native support outside the sparse authored progression catalog. No skill is granted. */
	public static String nativeCapability(Skill skill)
	{
		if (!ordinarySupport(skill) || nativeScope(skill) == null) { return null; }
		if (supportsCapability(skill, "combat.heal")) { return "combat.heal"; }
		if (supportsCapability(skill, "combat.recharge")) { return "combat.recharge"; }
		if (supportsCapability(skill, "combat.resurrection")) { return "combat.resurrection"; }
		if (supportsCapability(skill, "combat.cleanse")) { return "combat.cleanse"; }
		return skill.isContinuous() && !skill.getAbnormalType().isNone() && supportsCapability(skill, "combat.buff") ? "combat.buff" : null;
	}

	private static boolean ordinarySupport(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isPassive() && !skill.isToggle() && !skill.hasNegativeEffect() && !skill.isDebuff()
			&& !skill.isPvPOnly() && !skill.isSuicideAttack() && !skill.isHeroSkill() && !skill.isGMSkill() && !skill.is7Signs()
			&& !skill.isTransformation() && !skill.isChanneling() && !skill.isSimultaneousCast();
	}

	public static String nativeScope(Skill skill)
	{
		return switch (skill.getTargetType())
		{
			case SELF -> "SELF";
			case ONE, PC_BODY -> "SINGLE_TARGET";
			case PARTY, PARTY_MEMBER, PARTY_NOTME, PARTY_OTHER, TARGET_PARTY -> "PARTY";
			default -> null;
		};
	}

	public static String nativeVariant(Skill skill)
	{
		return "native.skill." + skill.getId();
	}

	/** PARTY heals choose recipients around the caster using the stock target handler's affect radius. */
	public static boolean partyHealInReach(Player caster, Player recipient, Skill skill)
	{
		if (caster == null || recipient == null || skill == null || skill.getTargetType() != TargetType.PARTY
			|| caster.getInstanceId() != recipient.getInstanceId() || recipient.isAlikeDead())
		{
			return false;
		}
		return caster == recipient || caster.getParty() != null && caster.getParty() == recipient.getParty()
			&& Skill.addCharacter(caster, recipient, skill.getAffectRange(), false);
	}

	/** Comparative base recovery over current legal Party recipients. Unknown effect shapes retain their prior. */
	public static OptionalInt partyHealUtility(Player caster, Player primary, Skill skill)
	{
		return partyHealUtility(0, caster, primary, skill);
	}

	/** One stock instant heal must give useful recovery to every threatened member. */
	public static boolean groupHealCovers(Player caster, Skill skill, List<Player> recipients)
	{
		if (caster == null || skill == null || skill.getTargetType() != TargetType.PARTY
			|| recipients.isEmpty() || recipients.size() > 9 || caster.getParty() == null) { return false; }
		final List<WorldObject> targets = skill.getTargetList(caster, false, caster);
		for (var target : recipients)
		{
			if (target.getParty() != caster.getParty() || !targets.contains(target) || target.isAlikeDead()
				|| target.isInvul() || target.isInvulAgainst(skill.getId(), skill.getLevel())
				|| !(target.getCurrentHp() < target.getMaxRecoverableHp())) { return false; }
		}
		final var estimate = estimatePartyHeal(caster, recipients.getFirst(), skill, targets);
		return estimate != null && estimate.recovered() > 0;
	}

	public static OptionalInt partyHealUtility(long profile, Player caster, Player primary, Skill skill)
	{
		final var academy = AcademyTactics.live();
		return partyHealUtility(profile, caster, primary, skill, academy != null && AcademyTactics.supportPvp(caster, primary), academy);
	}

	public static OptionalInt partyHealUtility(long profile, Player caster, Player primary, Skill skill, boolean pvp, AcademyKnowledge academy)
	{
		final var estimate = estimatePartyHeal(caster, primary, skill, null, pvp, academy);
		if (estimate == null) { return OptionalInt.empty(); }
		final var memory = PhantomCombatExperience.active();
		final var party = caster.getParty();
		final var context = profile > 0 && memory != null && (party == null || party.getMembers().stream().allMatch(Player::isNativeWorkManaged))
			? PhantomCombatExperience.partyHealContext(caster, primary, estimate.wounded()) : null;
		final double factor = context == null ? 1 : memory.partyHealMultiplier(profile, caster, skill, context, estimate.definition());
		if (factor != 1 && academy != null)
		{
			final var stock = estimatePartyHeal(caster, primary, skill, null, pvp, null);
			return stock == null ? OptionalInt.empty() : OptionalInt.of((int) Math.clamp(Math.round(stock.score() * factor), 0, 10000));
		}
		final boolean comparisonReady = factor == 1 && academy != null && (!pvp || AcademyTactics.supportPvp(caster, primary));
		final var followup = comparisonReady ? AcademyFollowup.healProposal(caster, primary, skill, academy) : null;
		final var relation = followup == null && comparisonReady ? academyHealComparison(caster, primary, skill, academy) : null;
		final double utility = followup != null || relation != null && relation.preference() != 0 && skill.getId() == relation.winner() ? 1.10 : 1;
		return OptionalInt.of((int) Math.clamp(Math.round(estimate.score() * factor * utility), 0, 10000));
	}

	public static AcademyTactics.Comparison academyHealComparison(Player caster, Player primary, Skill skill, AcademyKnowledge knowledge)
	{
		return AcademyTactics.comparison(knowledge, caster, primary, true, skill.getId(), id ->
		{
			final Skill alternative = AcademyTactics.trainingSkill(caster, id);
			if (alternative == null) { return false; }
			final var estimate = estimatePartyHeal(caster, primary, alternative, null);
			return estimate != null && estimate.score() > 0;
		});
	}

	record PartyHealEstimate(int score, double recovered, double offered, long definition, int wounded)
	{
	}

	static PartyHealEstimate estimatePartyHeal(Player caster, Player primary, Skill skill, List<WorldObject> exactTargets)
	{
		return estimatePartyHeal(caster, primary, skill, exactTargets, false, null);
	}

	static PartyHealEstimate estimatePartyHeal(Player caster, Player primary, Skill skill, List<WorldObject> exactTargets, boolean pvp, AcademyKnowledge academy)
	{
		if (caster == null || primary == null || caster.getInstanceId() != primary.getInstanceId()
			|| !ordinarySupport(skill) || !skill.hasEffectType(EffectType.HEAL)) { return null; }
		final var party = caster.getParty();
		if (caster != primary && (party == null || party != primary.getParty())) { return null; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.isEmpty()) { return null; }
		final var direct = effects.stream().filter(effect -> effect.getEffectType() == EffectType.HEAL && effect.isInstant()).toList();
		if (direct.isEmpty() || direct.stream().anyMatch(effect -> effect.hasAttachCondition()
			|| !Double.isFinite(effect.getBaseInstantHeal(100)))) { return null; }
		final boolean stockHeal = !skill.isStatic() && direct.size() == 1 && direct.getFirst().getName().equals("Heal");
		final List<WorldObject> targets = exactTargets != null ? exactTargets : switch (skill.getTargetType())
		{
			case PARTY -> partyHealInReach(caster, primary, skill) ? skill.getTargetList(caster, false, primary) : List.of();
			case ONE, PARTY_MEMBER -> List.of(primary);
			case PARTY_OTHER -> caster != primary ? List.of(primary) : List.of();
			case SELF -> caster == primary ? List.of(primary) : List.of();
			default -> List.of();
		};
		if (targets.isEmpty() || targets.size() > 18 || targets.stream().noneMatch(target -> target == primary)) { return null; }
		double offered = 0;
		double recovered = 0;
		double primaryCoverage = 0;
		double secondaryRecovery = 0;
		int wounded = 0;
		boolean evaluated = false;
		for (WorldObject object : targets)
		{
			final Creature recipient = object.asCreature();
			if (recipient == null || recipient.isAlikeDead() || recipient.isInvul()
				|| recipient.isInvulAgainst(skill.getId(), skill.getLevel()) || recipient.getInstanceId() != caster.getInstanceId()) { continue; }
			final Player owner = recipient.isSummon() ? recipient.asSummon().getOwner() : recipient.asPlayer();
			if (owner != caster && (owner == null || party == null || owner.getParty() != party)) { continue; }
			final double maximum = recipient.getMaxHp();
			final double deficit = Math.max(0, recipient.getMaxRecoverableHp() - recipient.getCurrentHp());
			if (maximum <= 0 || !Double.isFinite(deficit)) { continue; }
			final double base = direct.stream().mapToDouble(effect -> effect.getBaseInstantHeal(maximum)).sum();
			if (base <= 0 || !Double.isFinite(base)) { continue; }
			final double forecast;
			final double useful;
			if (stockHeal && Formulas.hasHealEffectModifier(recipient))
			{
				final double normal = Math.max(0, projectedHealNormal(caster, recipient, skill, base));
				final double critical = Formulas.healCriticalChance(caster, recipient, skill);
				forecast = (1 + 2 * critical) * normal;
				useful = instantHealRecovery(normal, deficit, critical).expected();
			}
			else
			{
				forecast = AcademyTactics.projectedHealing(caster, recipient, skill, pvp, base, academy);
				useful = forecast == base ? AcademyTactics.recoveredHealing(caster, recipient, skill, forecast, deficit, academy)
					: Math.min(forecast, deficit);
			}
			evaluated = true;
			offered += forecast;
			recovered += useful;
			if (useful > 0) { wounded++; }
			if (recipient == primary) { primaryCoverage = deficit > 0 ? useful / deficit : 0; }
			else { secondaryRecovery += Math.min(1, useful / maximum); }
		}
		if (caster.getParty() != party || caster != primary && primary.getParty() != party
			|| !evaluated || offered < 0 || !Double.isFinite(offered) || !Double.isFinite(recovered)) { return null; }
		final double cost = caster.getStat().getMpInitialConsume(skill) + caster.getStat().getMpConsume(skill);
		final double mpFraction = Math.clamp(cost / Math.max(1, caster.getCurrentMp()), 0, 1);
		final double score = offered == 0 ? 0
			: 4500 * primaryCoverage + 1700 * Math.min(2, secondaryRecovery) + 1500 * (recovered / offered) - 1000 * mpFraction;
		final long definition = 2L << Integer.SIZE | Integer.toUnsignedLong(java.util.Objects.hash(skill.getId(), skill.getLevel(),
			skill.getTargetType().name(), skill.getAffectRange(), skill.getHitTime(), skill.getMpInitialConsume(), skill.getMpConsume(),
			direct.stream().map(effect -> List.of(effect.getName(), effect.getBaseInstantHeal(100))).toList()));
		return Double.isFinite(score) ? new PartyHealEstimate((int) Math.clamp(Math.round(score), 0, 10000), recovered, offered, definition, wounded) : null;
	}

	record InstantHeal(double noncritical, double critical, double criticalChance)
	{
		double expected() { return (1 - criticalChance) * noncritical + criticalChance * critical; }
	}

	/** Branches of the stock Heal handler at the recipient's pre-effect HP boundary. */
	static InstantHeal instantHealRecovery(double normal, double deficit, double criticalChance)
	{
		final double amount = Math.max(0, normal);
		return new InstantHeal(Math.min(amount, deficit), Math.min(3 * amount, deficit), criticalChance);
	}

	/** The cast's stock auto-recharge can add a spiritshot before Heal reads the charge. */
	static double projectedHealNormal(Player caster, Creature recipient, Skill skill, double power)
	{
		if (!skill.isStatic() && skill.isMagic() && skill.useSpiritShot())
		{
			final var shot = PhantomNativeShotContext.capture(caster, skill, true, false).state();
			if (shot != null)
			{ return Formulas.calcInstantHeal(caster, recipient, skill, power, shot.mode() == DirectShot.SPS, shot.mode() == DirectShot.BSS); }
		}
		return Formulas.calcInstantHeal(caster, recipient, skill, power);
	}

	/** Descriptive class evidence never substitutes for the learned native action's actual effect. */
	public static boolean supportsCapability(Skill skill, String capabilityKey)
	{
		if (skill == null || capabilityKey == null) { return false; }
		return switch (capabilityKey)
		{
			case "combat.heal" -> skill.hasEffectType(EffectType.HEAL) || skill.hasEffectType(EffectType.REBALANCE_HP);
			case "combat.recharge" -> skill.hasEffectType(EffectType.MANAHEAL_BY_LEVEL) || skill.hasEffectType(EffectType.MANAHEAL_PERCENT);
			case "combat.resurrection" -> skill.hasEffectType(EffectType.RESURRECTION) || skill.hasEffectType(EffectType.RESURRECTION_SPECIAL);
			case "combat.cleanse" -> !cleanseEffects(skill).isEmpty();
			// A native self-effect may disable its caster even when Skill.hasNegativeEffect() is false.
			case "combat.buff", "combat.song", "combat.dance" -> !skill.hasEffectType(EffectType.PARALYZE, EffectType.ROOT, EffectType.SLEEP, EffectType.STUN, EffectType.MUTE, EffectType.FEAR, EffectType.FAKE_DEATH);
			default -> true;
		};
	}

	private static List<AbstractEffect> cleanseEffects(Skill skill)
	{
		if (!ordinarySupport(skill) || skill.getFlyType() != null || skill.getAffectRange() > 0
			|| skill.getTargetType() != TargetType.ONE && skill.getTargetType() != TargetType.SELF)
		{
			return List.of();
		}
		for (EffectScope scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects != null && !effects.isEmpty() && (scope != EffectScope.GENERAL
				|| effects.stream().anyMatch(effect -> effect instanceof DebuffRemoval removal
					? !removal.supportsDebuffRemoval() : effect.getEffectType() != EffectType.HEAL)))
			{
				return List.of();
			}
		}
		final var general = skill.getEffects(EffectScope.GENERAL);
		return general == null ? List.of() : general.stream().filter(DebuffRemoval.class::isInstance).toList();
	}

	/** 0 when no harmful effect is eligible, 1 for a debuff, 2 for a disabling effect. */
	public static int cleanseUrgency(Player caster, Player recipient, Skill skill)
	{
		if (caster == null || recipient == null || recipient.isAlikeDead()) { return 0; }
		int urgency = 0;
		for (AbstractEffect effect : cleanseEffects(skill))
		{
			if (!effect.canStart(caster, recipient, skill)) { continue; }
			for (BuffInfo candidate : ((DebuffRemoval) effect).possibleRemovals(recipient))
			{
				if (candidate.isRemoved()) { continue; }
				final Skill active = candidate.getSkill();
				// A slot handler can match a beneficial or protected effect. It cannot be offered as Cleanse in that state.
				if (!active.isDebuff() || !active.canBeDispeled()) { return 0; }
				final boolean disabling = active.hasEffectType(EffectType.STUN, EffectType.SLEEP, EffectType.PARALYZE, EffectType.ROOT, EffectType.MUTE, EffectType.FEAR);
				urgency = Math.max(urgency, disabling ? 2 : 1);
			}
		}
		return urgency;
	}

	public static Status status(Player target, Skill incoming, int rebuffRemainingSeconds)
	{
		if ((target == null) || (incoming == null) || (rebuffRemainingSeconds < 0))
		{
			throw new IllegalArgumentException("Support effect inspection input is invalid.");
		}
		final BuffInfo exact = target.getEffectList().getBuffInfoBySkillId(incoming.getId());
		final BuffInfo current = incoming.getAbnormalType().isNone() ? exact : target.getEffectList().getBuffInfoByAbnormalType(incoming.getAbnormalType());
		if (current == null)
		{
			return Status.MISSING;
		}
		final Skill active = current.getSkill();
		if ((active.getId() == incoming.getId()) && (active.getLevel() < incoming.getLevel()))
		{
			return Status.MISSING;
		}
		if (active.getAbnormalLevel() < incoming.getAbnormalLevel())
		{
			return Status.MISSING;
		}
		final int remaining = current.getTime();
		return (remaining > 0) && (remaining <= rebuffRemainingSeconds) ? Status.NEAR_EXPIRY : Status.HEALTHY;
	}
}
