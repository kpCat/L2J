/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.model.actor;

import java.util.concurrent.ConcurrentHashMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.tasks.creature.MagicUseTask;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Observes the exact native callback of one temporary Academy command. */
public final class AcademyImpact implements AutoCloseable
{
	public enum Outcome { EFFECT, MISS, CONTACT }

	public record Settlement(Outcome outcome, double hp, double cp, double submitted, double mp, boolean conditional, boolean soulshot) { }

	private static final boolean ENABLED = Boolean.getBoolean("phantom.academy.standalone");
	private static final ConcurrentHashMap<Creature, AcademyImpact> COMMANDS = new ConcurrentHashMap<>();
	private static final ThreadLocal<AcademyImpact> HIT = new ThreadLocal<>();
	private static final ThreadLocal<BasicPart> BASIC = new ThreadLocal<>();
	private static final ThreadLocal<Damage> DAMAGE = new ThreadLocal<>();
	private static final ThreadLocal<AcademyImpact> DEBIT = new ThreadLocal<>();

	private final PlayerNativeWork.Owner owner;
	private final Creature source, target;
	private final Skill skill;
	private final int instance;
	private volatile MagicUseTask cast;
	private volatile Settlement settled;
	private volatile double mp;
	private int components, remaining, misses;
	private double swingHp, swingCp, swingSubmitted;
	private boolean swingContact;

	private final boolean opponent;
	private final Creature castAnchor;

	private AcademyImpact(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill, boolean opponent, Creature corpseAnchor)
	{
		this.owner = owner;
		this.source = source;
		this.target = target;
		this.skill = skill;
		this.opponent = opponent;
		castAnchor = corpseAnchor != null ? corpseAnchor : opponent && skill != null && switch (skill.getTargetType())
		{
			case AURA, FRONT_AURA, BEHIND_AURA -> true;
			default -> false;
		} ? source : target;
		instance = source.getInstanceId();
	}

	public static AcademyImpact open(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill)
	{
		return open(owner, source, target, skill, false);
	}

	static AcademyImpact openOpponent(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill)
	{
		return openOpponent(owner, source, target, skill, null);
	}

	static AcademyImpact openOpponent(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill, Player corpseAnchor)
	{
		if (owner != null && corpseAnchor == null && AcademyEffectTrace.privateOwner(owner.player())
			&& PailakaCastleSupport.supplies(source, skill)
			&& target == (skill.getId() == PailakaCastleSupport.RAPID_SHOT ? source : owner.player()))
		{ return open(owner, source, target, skill, true); }
		if (owner != null && target == owner.player() && AcademyEffectTrace.privateOwner(owner.player())
			&& (LizardmenFieldSupport.canObserve(source, skill) || MaguenPlasma.supplies(source, skill)
				|| LegendOrcFocus.supplies(source, skill)
				|| TreykanRitual.supplies(source, skill)
				|| source instanceof org.l2jmobius.gameserver.model.actor.instance.TamedBeast beast
					&& beast.acceptsTrainingFrom(owner.player()) && beast.hasTrainingAbility(skill)))
		{ return open(owner, source, target, skill, true); }
		if (owner == null || !AcademyEffectTrace.privateOwner(owner.player()) || !(source instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster)
			|| source instanceof org.l2jmobius.gameserver.model.actor.instance.GrandBoss || skill == null
			|| target != owner.player() && target != source && !(target instanceof org.l2jmobius.gameserver.model.actor.instance.Monster ally
				&& org.l2jmobius.gameserver.ai.AttackableAI.canHealClanMember(monster, ally, skill))
			|| source.getKnownSkill(skill.getId()) != skill && !scriptedOpponentRank(owner, monster, target, skill))
		{ throw new IllegalStateException("ACADEMY_OPPONENT_IMPACT_SCOPE"); }
		if (skill.isHostileCorpseArea() != (corpseAnchor != null)
			|| corpseAnchor != null && (!corpseAnchor.isDead() || corpseAnchor == target || source.getTarget() != corpseAnchor))
		{ throw new IllegalStateException("ACADEMY_OPPONENT_CORPSE_ANCHOR"); }
		return open(owner, source, target, skill, true, corpseAnchor);
	}

	private static boolean scriptedOpponentRank(PlayerNativeWork.Owner owner,
		org.l2jmobius.gameserver.model.actor.instance.Monster source, Creature target, Skill skill)
	{
		if (ChamberTreasurePhase.supplies(owner.player(), source, skill)
			&& target == (skill.getId() == ChamberTreasurePhase.EXPLOSION ? owner.player() : source)) { return true; }
		if (target == owner.player() && skill.getId() == PailakaDragonPhase.STUN
			&& PailakaDragonPhase.suppliesOpening(owner.player(), source, skill)) { return true; }
		if (target == owner.player()) { return HotSpringsDisease.next(source, target, skill.getId()) == skill; }
		if (target == source && PrimevalFeeding.predator(source.getId()) && PrimevalFeeding.shield() == skill) { return true; }
		if (target == source && PailakaDragonPhase.supplies(owner.player(), source, skill) && PailakaDragonPhase.ready(source)) { return true; }
		if (target == source && org.l2jmobius.gameserver.model.zone.type.EffectZone.SWAMP_MONSTERS.contains(source.getId()))
		{
			final var zone = org.l2jmobius.gameserver.managers.ZoneManager.getInstance().getZoneByName(
				org.l2jmobius.gameserver.model.zone.type.EffectZone.SWAMP_NPC_SOURCE, org.l2jmobius.gameserver.model.zone.type.EffectZone.class);
			if (zone != null && zone.suppliesAcademySwampRank(owner.player(), source, skill)) { return true; }
		}
		return target == source && source instanceof org.l2jmobius.gameserver.model.actor.instance.RaidBoss
			&& (org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.FLY_QUARTER.ready(source)
					&& org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements.suppliesCastSpeed(source.getId(), skill)
				|| org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed.supplies(source.getId(), skill)
					&& org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed.belowThreshold(source.getCurrentHp(), source.getMaxHp()));
	}

	/** Receipt for an admitted opponent's ordinary attack against its private scene owner. */
	public static AcademyImpact openOpponentBasic(PlayerNativeWork.Owner owner,
		org.l2jmobius.gameserver.model.actor.instance.Monster source)
	{
		if (owner == null || !AcademyEffectTrace.privateOwner(owner.player()) || source == null || source.isFakePlayer()
			|| source instanceof org.l2jmobius.gameserver.model.actor.instance.GrandBoss)
		{ throw new IllegalStateException("ACADEMY_OPPONENT_BASIC_IMPACT_SCOPE"); }
		return open(owner, source, owner.player(), null, true);
	}

	private static AcademyImpact open(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill, boolean opponent)
	{
		return open(owner, source, target, skill, opponent, null);
	}

	private static AcademyImpact open(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill, boolean opponent, Player corpseAnchor)
	{
		if (!ENABLED || !DatabaseFactory.isDisabledForProcess() || owner == null) { throw new IllegalStateException("ACADEMY_IMPACT_OFFLINE_REQUIRED"); }
		final var observation = new AcademyImpact(owner, source, target, skill, opponent, corpseAnchor);
		if (!observation.current() || COMMANDS.putIfAbsent(source, observation) != null)
		{ throw new IllegalStateException("ACADEMY_IMPACT_OWNER"); }
		return observation;
	}

	private boolean current()
	{
		final Player actor = owner.player();
		return instance > 0 && owner.isCurrent() && !owner.sealed() && actor.getNativeWorkOwner() == owner
			&& actor.getInstanceId() == instance && source.getInstanceId() == instance && target.getInstanceId() == instance
			&& (castAnchor == target || castAnchor == source || castAnchor.getInstanceId() == instance
				&& World.getInstance().findObject(castAnchor.getObjectId()) == castAnchor)
			&& (opponent || source == actor || source instanceof Summon summon && summon.getOwner() == actor
				&& actor.getSummon() == summon && !summon.isBetrayed())
			&& World.getInstance().findObject(source.getObjectId()) == source
			&& World.getInstance().findObject(target.getObjectId()) == target;
	}

	static AcademyImpact command(Creature source, Creature target, Skill skill)
	{
		if (!ENABLED) { return null; }
		final var observation = COMMANDS.get(source);
		return observation != null && observation.castAnchor == target && observation.skill == skill && observation.current()
			? observation : null;
	}

	static AcademyImpact swing(Creature source, Creature target, int components)
	{
		final var observation = command(source, target, null);
		return observation != null && observation.beginSwing(components) ? observation : null;
	}

	private synchronized boolean beginSwing(int count)
	{
		if (components != 0 || !active()) { return false; }
		components = count;
		remaining = count;
		return true;
	}

	private static final class BasicPart
	{
		Settlement result;
	}

	static Runnable bindHit(AcademyImpact observation, Runnable nativeHit)
	{
		if (observation == null) { return nativeHit; }
		return () ->
		{
			final var ticket = PlayerNativeWork.current(observation.owner);
			if (observation.active() && ticket != null && ticket.semantics() == PlayerNativeWork.Semantics.EARNED)
			{
				final var part = new BasicPart();
				with(HIT, observation, () -> with(BASIC, part, nativeHit));
				observation.finishPart(part.result);
			}
			else { nativeHit.run(); }
		};
	}

	private synchronized void finishPart(Settlement result)
	{
		if (!active()) { return; }
		if (result != null)
		{
			swingHp += result.hp();
			swingCp += result.cp();
			swingSubmitted += result.submitted();
			if (result.outcome() == Outcome.MISS) { misses++; }
			if (result.outcome() == Outcome.CONTACT) { swingContact = true; }
		}
		if (--remaining != 0) { return; }
		if (swingHp + swingCp > 0)
		{
			final boolean conditional = components == 1 && result != null && result.conditional() && !target.isAlikeDead();
			settled = new Settlement(Outcome.EFFECT, swingHp, swingCp, swingSubmitted, mp, conditional, result != null && result.soulshot());
		}
		else if (misses == components) { settled = new Settlement(Outcome.MISS, 0, 0, 0, mp, false, false); }
		else if (swingContact) { settled = new Settlement(Outcome.CONTACT, 0, 0, swingSubmitted, mp, false, false); }
	}

	void bindCast(MagicUseTask task) { if (cast == null) { cast = task; AcademyEffectTrace.castBound(this); } }

	static AcademyImpact cast(Creature source, MagicUseTask task)
	{
		if (!ENABLED) { return null; }
		final var observation = COMMANDS.get(source);
		return observation != null && observation.cast == task && observation.active() ? observation : null;
	}

	void debit(Runnable nativeDebit) { with(DEBIT, this, nativeDebit); }

	public static void hpPaid(Creature source, double before, double after)
	{
		final var observation = ENABLED ? DEBIT.get() : null;
		if (observation != null && source == observation.source && after < before)
		{ AcademyEffectTrace.debit(observation, "HP_COST", before, after); }
	}

	public static void mpWritten(Creature source, double before, double after, boolean regeneration)
	{
		final var observation = ENABLED ? DEBIT.get() : null;
		if (observation != null && source == observation.source && !regeneration && after < before)
		{
			observation.mp += before - after;
			AcademyEffectTrace.debit(observation, "MP_COST", before, after);
		}
	}

	static void missed(Creature source, Creature target)
	{
		final var observation = ENABLED ? HIT.get() : null;
		if (observation != null && observation.source == source && observation.target == target)
		{ BASIC.get().result = new Settlement(Outcome.MISS, 0, 0, 0, 0, false, false); }
	}

	static void hitFlags(Creature source, Creature target, boolean crit, boolean miss, byte shield, boolean shot)
	{
		if (observingBasic(source, target)) { AcademyEffectTrace.basicRoll(HIT.get(), target, crit, miss, shield, shot); }
	}

	static void contact(Creature source, Creature target)
	{
		if (observingBasic(source, target))
		{ BASIC.get().result = new Settlement(Outcome.CONTACT, 0, 0, 0, 0, false, false); }
	}

	static void basicDamage(Creature source, Creature target, boolean critical, byte shield, boolean soulshot, Runnable nativeReduction)
	{
		final var observation = ENABLED ? HIT.get() : null;
		if (observation == null || observation.target != target || observation.source != source)
		{ nativeReduction.run(); return; }
		final var pool = new Damage(target);
		with(DAMAGE, pool, nativeReduction);
		BASIC.get().result = pool.result(0, !critical && shield == 0, soulshot);
	}

	void castDamage(Runnable nativeImpact)
	{
		final var damage = new Damage(target);
		with(DAMAGE, damage, () -> with(HIT, this, () -> AcademyEffectTrace.cast(this, nativeImpact)));
		settle(damage.result(mp, false, false));
	}

	/** Establish a direct reduction frame and suspend it across any nested native reduction. */
	static void reduction(Creature target, Creature source, Skill skill, boolean periodic, double submitted, Runnable nativeReduction)
	{
		final var observation = ENABLED ? HIT.get() : null;
		final var active = ENABLED ? DAMAGE.get() : null;
		if (active == null || observation == null)
		{ nativeReduction.run(); return; }
		if (!active.direct && !periodic && skill == observation.skill && target == observation.target && source == observation.source)
		{
			active.submitted += submitted;
			active.direct = true;
			try { nativeReduction.run(); }
			finally { active.direct = false; }
		}
		else { with(DAMAGE, null, nativeReduction); }
	}

	private static final class Damage
	{
		final Creature target;
		double hp, cp, submitted;
		boolean direct;
		boolean uncontested = true;

		Damage(Creature target) { this.target = target; }

		Settlement result(double mp, boolean conditional, boolean soulshot)
		{
			final boolean written = uncontested && hp + cp > 0;
			return new Settlement(written ? Outcome.EFFECT : Outcome.CONTACT, written ? hp : 0, written ? cp : 0, submitted,
				mp, written && conditional && Math.abs(hp + cp - submitted) < 0.00001, soulshot);
		}
	}

	public static boolean watches(Creature target, Creature source)
	{
		final var damage = ENABLED ? DAMAGE.get() : null;
		final var hit = ENABLED ? HIT.get() : null;
		return damage != null && damage.direct && damage.target == target && hit != null && hit.source == source;
	}

	public static void poolWritten(Creature target, Creature source, boolean cp, double expectedBefore, double before, double after)
	{
		if (!watches(target, source) || !Double.isFinite(expectedBefore)) { return; }
		final var damage = DAMAGE.get();
		if (before != expectedBefore) { damage.uncontested = false; }
		else if (after < before)
		{
			if (cp) { damage.cp += before - after; }
			else { damage.hp += before - after; }
		}
	}

	static boolean observingReduction() { return ENABLED && DAMAGE.get() != null; }
	static boolean executing(AcademyImpact observation) { return ENABLED && HIT.get() == observation; }

	static boolean observingBasic(Creature source, Creature target)
	{
		final var hit = ENABLED ? HIT.get() : null;
		return hit != null && hit.skill == null && hit.source == source && hit.target == target;
	}

	private boolean active() { return settled == null && COMMANDS.get(source) == this && current(); }
	private synchronized void settle(Settlement result)
	{
		if (active()) { settled = result; }
	}

	private static <T> void with(ThreadLocal<T> scope, T value, Runnable action)
	{
		final T prior = scope.get();
		if (value == null) { scope.remove(); }
		else { scope.set(value); }
		try { action.run(); }
		finally
		{
			if (prior == null) { scope.remove(); }
			else { scope.set(prior); }
		}
	}

	public Settlement settlement() { return settled; }
	public double mpSpent() { return mp; }
	@Override public void close() { COMMANDS.remove(source, this); }
}
