/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.tasks.creature.MagicUseTask;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillUseHolder;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;
import org.l2jmobius.gameserver.util.LocationUtil;

/** An explicitly authorized cast borrows the existing Phantom owner and stock recipient/cast pipeline. */
public final class PhantomAreaControl131
{
	private static final int MAX_RECIPIENTS = 16;
	private static final int MAX_PARTY_MEMBERS = 9;
	private static final int MAX_PARTY_HEAL_RECIPIENTS = MAX_PARTY_MEMBERS * 2;
	private static final int MAX_RADIUS = 600;
	private static final Set<String> AREA_EFFECTS = Set.of("handlers.skill.effects.MagicalDamage", "handlers.skill.effects.PhysicalDamage",
		"handlers.skill.effects.Sleep", "handlers.skill.effects.Root", "handlers.skill.effects.Stun", "handlers.skill.effects.Paralyze",
		"handlers.skill.effects.Mute", "handlers.skill.effects.Fear");
	private static final ThreadLocal<Attempt> DISPATCH = new ThreadLocal<>();
	private static final ThreadLocal<Attempt> IMPACT = new ThreadLocal<>();
	private static final ThreadLocal<HealWrite> HEAL_WRITE = new ThreadLocal<>();

	public enum AreaDomain { PVE, PVP }

	private PhantomAreaControl131()
	{
	}

	public static boolean supportsArea(Skill skill)
	{
		if (!active(skill) || !skill.hasNegativeEffect() || skill.isOverhit() || skill.getAffectRange() < 1
			|| skill.getAffectRange() > MAX_RADIUS || !(skill.getTargetType() == TargetType.AURA
				|| skill.getTargetType() == TargetType.AREA && skill.getCastRange() >= 0))
		{
			return false;
		}
		int count = 0;
		boolean primaryEffect = false;
		for (EffectScope scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects == null || effects.isEmpty()) { continue; }
			if (scope != EffectScope.GENERAL) { return false; }
			for (var effect : effects)
			{
				if (++count > 2) { return false; }
				final String handler = effect.getClass().getName();
				if (AREA_EFFECTS.contains(handler)) { primaryEffect = true; }
				else if (!"handlers.skill.effects.DefenceTrait".equals(handler) || !skill.hasEffectType(EffectType.SLEEP)) { return false; }
			}
		}
		return primaryEffect;
	}

	private static boolean active(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isPassive() && !skill.isToggle() && !skill.isChanneling()
			&& !skill.isSimultaneousCast() && !skill.isSuicideAttack() && !skill.isHeroSkill() && !skill.isGMSkill() && !skill.is7Signs()
			&& !skill.isTransformation() && !skill.isStatic() && skill.getFlyType() == null
			&& skill.getFlyRadius() == 0 && skill.getReferenceItemId() == 0;
	}

	private static boolean hasDamageRedirect(Player player)
	{
		// Damage may also be reflected onto the caster before these native transfer paths run.
		return player != null && (player.getTransferingDamageTo() != null || player.hasServitor());
	}

	/**
	 * Deterministic opportunity count over the owner's bounded authorization set.
	 * The stock target list and its affect-limit RNG are evaluated only by the actual cast.
	 */
	public static int estimateArea(Player caster, Skill skill, Creature primary, List<? extends Creature> approved,
		AreaDomain domain, BooleanSupplier currentAuthority, Predicate<Creature> currentRecipient)
	{
		if (!supportsArea(skill) || domain == null) { return 0; }
		final var attempt = prepare(caster, skill, primary, approved, domain, currentAuthority, currentRecipient, null);
		if (attempt == null || !attempt.current() || !attempt.eligible(primary)) { return 0; }
		final int count = (int) attempt._approved.stream().filter(recipient -> attempt.eligible(recipient.target())).count();
		return attempt.current() ? count : 0;
	}

	public static Attempt castArea(Player caster, Skill skill, Creature primary, List<? extends Creature> approved,
		AreaDomain domain, boolean forceUse, BooleanSupplier currentAuthority, Predicate<Creature> currentRecipient, Runnable atPublication)
	{
		if (domain == null || !supportsArea(skill)) { return null; }
		final Attempt attempt = prepare(caster, skill, primary, approved, domain, currentAuthority, currentRecipient, atPublication);
		return dispatch(attempt, forceUse) ? attempt : null;
	}

	static Attempt castCompleteArea(Player caster, Skill skill, Creature primary, List<? extends Creature> approved,
		BooleanSupplier currentAuthority, Predicate<Creature> currentRecipient)
	{
		if (!supportsArea(skill)) { return null; }
		final var attempt = prepare(caster, skill, primary, approved, AreaDomain.PVE, currentAuthority, currentRecipient, null);
		if (attempt == null) { return null; }
		attempt._requireCompleteArea = true;
		return dispatch(attempt, false) ? attempt : null;
	}

	public static boolean castSingleSupport(Player caster, Skill skill, Creature recipient,
		BooleanSupplier currentAuthority, Predicate<Creature> currentRecipient)
	{
		return castSingleSupport(caster, skill, recipient, currentAuthority, currentRecipient, null, null);
	}

	private static boolean castSingleSupport(Player caster, Skill skill, Creature recipient,
		BooleanSupplier currentAuthority, Predicate<Creature> currentRecipient, BooleanSupplier launchCurrent, Runnable defenseReceipt)
	{
		if (!(recipient instanceof Player) || !active(skill) || skill.isDamage() || skill.hasNegativeEffect() || skill.isDebuff()
			|| skill.getAffectRange() != 0 || !(skill.getTargetType() == TargetType.ONE || skill.getTargetType() == TargetType.SELF && caster == recipient))
		{
			return false;
		}
		final var attempt = prepare(caster, skill, recipient, List.of(recipient), null, currentAuthority, currentRecipient, null);
		if (attempt != null && defenseReceipt != null && caster == recipient && PhantomSoloUtility058.inspect(skill) == PhantomSoloUtility058.Support.DEFENSE)
		{
			attempt._soloDefenseReceipt = defenseReceipt;
		}
		return dispatch(attempt, false, launchCurrent);
	}

	/** Recheck the decision before Player.useMagic sets its transient casting state. */
	static boolean castSoloUtility(Player caster, Skill skill, BooleanSupplier launchCurrent, BooleanSupplier impactCurrent, Runnable defenseReceipt)
	{
		return castSingleSupport(caster, skill, caster, impactCurrent, recipient -> recipient == caster, launchCurrent, defenseReceipt);
	}

	static boolean supportsScopedCast(Player caster)
	{
		final var weapon = caster.getActiveWeaponItem();
		return !caster.isTransformed() && (weapon == null || !weapon.hasTriggeredSkills()) && caster.getTriggerSkills().isEmpty();
	}

	static boolean supportsPartyHeal(Skill skill)
	{
		if (!active(skill) || skill.isPvPOnly() || skill.isDamage() || skill.isDebuff() || skill.hasNegativeEffect()
			|| !PhantomSupportEffectAuthority.supportsCapability(skill, "combat.heal"))
		{
			return false;
		}
		return switch (skill.getTargetType())
		{
			case ONE, SELF, PARTY, PARTY_MEMBER, PARTY_NOTME, PARTY_OTHER, TARGET_PARTY, AURA_FRIENDLY, AREA_FRIENDLY ->
				!skill.hasEffects(EffectScope.START);
			default -> false;
		};
	}

	public static boolean castPartyHeal(Player caster, Skill skill, Player primary, boolean stationary, BooleanSupplier authority, long profile)
	{
		return castPartyHeal(caster, skill, primary, stationary, authority, profile, null, null);
	}

	/** Standalone trainer observes the same owned native HP writes as party-heal learning. */
	public static boolean castTrainingHeal(Player caster, Skill skill, Player primary, BooleanSupplier authority,
		java.util.function.BiConsumer<Double, Double> settlement)
	{
		return castTrainingHeal(caster, skill, primary, authority, settlement, null);
	}

	public static boolean castTrainingHeal(Player caster, Skill skill, Player primary, BooleanSupplier authority,
		java.util.function.BiConsumer<Double, Double> settlement, AcademyFollowup opening)
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || org.l2jmobius.commons.database.DatabaseFactory.isInitialized()
			|| caster.getInstanceId() <= 0 || !caster.hasHeadlessOutboundSession() || settlement == null) { return false; }
		return castPartyHeal(caster, skill, primary, true, authority, 0, settlement, opening);
	}

	private static boolean castPartyHeal(Player caster, Skill skill, Player primary, boolean stationary, BooleanSupplier authority, long profile,
		java.util.function.BiConsumer<Double, Double> settlement, AcademyFollowup opening)
	{
		if (!supportsPartyHeal(skill) || caster == null || primary == null || authority == null || !ownedPhantom(caster)
			|| caster.isCastingNow() || caster.isCastingSimultaneouslyNow()
			|| skill.getTargetType() == TargetType.PARTY && !PhantomSupportEffectAuthority.partyHealInReach(caster, primary, skill)
			|| caster.getBowAttackEndTime() > GameTimeTaskManager.getInstance().getGameTicks())
		{
			return false;
		}
		final Party party = caster.getParty();
		final List<Player> roster = party == null ? List.of(caster) : List.copyOf(party.getMembers());
		if (roster.size() > MAX_PARTY_MEMBERS || !roster.contains(caster) || !roster.contains(primary))
		{
			return false;
		}
		final Lifetime actor = Lifetime.capture(caster);
		if (actor == null || actor.owner() == null) { return false; }
		final List<Lifetime> approved = new ArrayList<>(roster.size() * 2);
		for (Player member : roster)
		{
			final var player = Lifetime.capture(member);
			if (player != null) { approved.add(player); }
			final var summon = member.getSummon();
			if (summon != null)
			{
				final var pet = Lifetime.capture(summon);
				if (pet != null) { approved.add(pet); }
			}
		}
		final var attempt = new Attempt(actor, skill, primary, List.copyOf(approved), null,
			() -> authority.getAsBoolean() && currentParty(caster, party, roster), creature -> true, null, true);
		if (!attempt.current() || !attempt.eligible(primary)) { return false; }
		final var followup = settlement == null ? AcademyFollowup.healProposal(caster, primary, skill, AcademyTactics.live()) : null;
		if (settlement == null)
		{
			attempt.prepareHealObservation(caster, primary, roster, profile);
			if (followup == null) { attempt._academyHeal = AcademyFollowup.armHeal(caster, primary, skill); }
		}
		else { attempt._trainingHeal = settlement; attempt._academyHeal = opening; }
		final boolean issued = caster.useMagic(skill, false, stationary, attempt)
			&& (attempt._published || attempt._intentTarget != null && caster.getAI().getIntention() == Intention.CAST
				&& caster.getAI().getCastTarget() == attempt._intentTarget);
		if (issued && followup != null) { followup.consumed(caster); }
		return issued;
	}

	private static boolean currentParty(Player caster, Party party, List<Player> roster)
	{
		return caster.getParty() == party && (party == null || sameRoster(roster, party.getMembers())
			&& roster.stream().allMatch(member -> member.getParty() == party));
	}

	static boolean sameRoster(List<?> expected, List<?> actual)
	{
		if (expected.size() != actual.size()) { return false; }
		final Set<Object> members = Collections.newSetFromMap(new IdentityHashMap<>());
		members.addAll(expected);
		for (Object member : actual)
		{
			if (!members.remove(member)) { return false; }
		}
		return members.isEmpty();
	}

	static boolean supportsSingleResurrection(Skill skill)
	{
		if (!active(skill) || skill.getTargetType() != TargetType.PC_BODY || skill.getAffectRange() != 0
			|| skill.isDamage() || skill.hasNegativeEffect() || skill.isDebuff()) { return false; }
		for (var scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (scope == EffectScope.GENERAL)
			{
				if (effects == null || effects.size() != 1 || effects.getFirst().getEffectType() != EffectType.RESURRECTION
					|| !"handlers.skill.effects.Resurrection".equals(effects.getFirst().getClass().getName())) { return false; }
			}
			else if (effects != null && !effects.isEmpty()) { return false; }
		}
		return true;
	}

	public static boolean castSingleResurrection(Player caster, Skill skill, Player corpse, BooleanSupplier currentAuthority)
	{
		if (caster == null || caster == corpse || currentAuthority == null || !ownedHeadlessCorpse(corpse) || !supportsSingleResurrection(skill))
		{
			return false;
		}
		final var party = caster.getParty();
		if (party == null || corpse.getParty() != party) { return false; }
		return dispatch(prepare(caster, skill, corpse, List.of(corpse), null,
			() -> caster.getParty() == party && corpse.getParty() == party && currentAuthority.getAsBoolean(),
			target -> target == corpse && ownedHeadlessCorpse(corpse), null), false);
	}

	/** Called only at creation of the current native proposal, before any dialog can be delivered. */
	public static boolean permitsResurrectionAnswer(Player corpse, Player reviver)
	{
		final var attempt = IMPACT.get();
		return attempt != null && attempt._effectsEntered && attempt._skill.getTargetType() == TargetType.PC_BODY
			&& attempt._actor.target() == reviver && attempt._primary == corpse && ownedHeadlessCorpse(corpse)
			&& corpse.isReviveRequested() && !corpse.isRevivingPet() && attempt.currentTargets(attempt._pinned);
	}

	private static boolean ownedHeadlessCorpse(Player player)
	{
		return player != null && player.isDead() && !player.isResurrectionBlocked() && player.isNativeWorkManaged()
			&& player.hasHeadlessOutboundSession() && !player.isGM() && !player.isFakePlayer()
			&& PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(player.getObjectId()) == PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM;
	}

	private static Attempt prepare(Player caster, Skill skill, Creature primary, List<? extends Creature> approved,
		AreaDomain domain, BooleanSupplier authority, Predicate<Creature> currentRecipient, Runnable atPublication)
	{
		if (caster == null || primary == null || approved == null || authority == null || currentRecipient == null
			|| domain != AreaDomain.PVP && skill.isPvPOnly()
			|| approved.size() < (domain == null ? 1 : 2) || approved.size() > MAX_RECIPIENTS
			|| !ownedPhantom(caster))
		{
			return null;
		}
		final Lifetime actor = Lifetime.capture(caster);
		if (actor == null || actor.owner() == null) { return null; }

		final List<Lifetime> lifetimes = new ArrayList<>();
		final Set<Creature> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
		boolean canReachPrimary = false;
		for (Creature target : approved)
		{
			if (!distinct.add(target) || !(domain == AreaDomain.PVE ? target instanceof Monster : target instanceof Player)) { return null; }
			final Lifetime lifetime = Lifetime.capture(target);
			if (lifetime == null) { return null; }
			lifetimes.add(lifetime);
			canReachPrimary |= target == primary;
		}
		return canReachPrimary ? new Attempt(actor, skill, primary, List.copyOf(lifetimes), domain, authority, currentRecipient, atPublication, false) : null;
	}

	private static boolean ownedPhantom(Player caster)
	{
		return caster.isNativeWorkManaged() && caster.hasHeadlessOutboundSession() && !caster.isGM() && !caster.isFakePlayer()
			&& PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(caster.getObjectId()) == PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM;
	}

	private static boolean dispatch(Attempt attempt, boolean forceUse)
	{
		return dispatch(attempt, forceUse, null);
	}

	private static boolean dispatch(Attempt attempt, boolean forceUse, BooleanSupplier launchCurrent)
	{
		if (attempt == null || DISPATCH.get() != null || IMPACT.get() != null) { return false; }
		final Player caster = (Player) attempt._actor.target();
		PlayerNativeWork.runOriginalCombat(caster, attempt._approved.stream().map(Lifetime::target).toList(), "task131-authorized-cast", () ->
		{
			if (!attempt.current() || !attempt.eligible(attempt._primary) || !attempt.usesExpectedTarget()
				|| caster.isMoving() || caster.isAttackingOrCastingNow() || caster.isCastingSimultaneouslyNow() || caster.getQueuedSkill() != null
				|| caster.getBowAttackEndTime() > GameTimeTaskManager.getInstance().getGameTicks()
				|| caster.isSkillDisabled(attempt._skill) || !caster.checkDoCastConditions(attempt._skill)
				|| launchCurrent != null && !launchCurrent.getAsBoolean())
			{
				return;
			}
			final SkillUseHolder prior = caster.getCurrentSkill();
			DISPATCH.set(attempt);
			try
			{
				if (!caster.bindScopedNativeCast(attempt, attempt._skill)) { return; }
				try
				{
					caster.useMagic(attempt._skill, forceUse, true);
				}
				finally
				{
					// A failed synchronous cast cannot leave an AI intention that will recast later.
					final SkillUseHolder current = caster.getCurrentSkill();
					try
					{
						if (!attempt._published && current != null && current != prior && current.getSkill() == attempt._skill
							&& caster.getNativeWorkOwner() == attempt._actor.owner() && caster.hasAI() && caster.getAI().getIntention() == Intention.CAST)
						{
							caster.getAI().setIntention(Intention.ACTIVE);
						}
					}
					finally { caster.releaseScopedNativeCast(attempt); }
				}
			}
			finally { DISPATCH.remove(); }
		});
		return attempt._published;
	}

	/** Capture only this stock cast before it starts creating native work. */
	public static Attempt pending(Creature actor, Skill skill)
	{
		final Attempt attempt = DISPATCH.get();
		return attempt != null && attempt._actor.target() == actor && attempt._skill == skill ? attempt : null;
	}

	/** The synchronous stock cast can borrow its only authorized recipient as the selected target. */
	public static boolean pendingSingleSelfSupport(Player caster, Skill skill)
	{
		final var attempt = pending(caster, skill);
		return attempt != null && attempt._primary == caster && attempt._domain == null && !attempt._partyHeal
			&& attempt._approved.size() == 1 && (skill.getTargetType() == TargetType.ONE || skill.getTargetType() == TargetType.SELF);
	}

	/** Recheck after the canonical native-write boundary has admitted all captured participants. */
	public static boolean permitsImpact(Creature caster, Skill skill, List<WorldObject> targets)
	{
		final Attempt attempt = IMPACT.get();
		return attempt == null || attempt._actor.target() != caster || (attempt._skill == skill && attempt.enterEffects(targets));
	}

	public static HealWrite beginObservedHeal(Creature caster, Creature recipient, Skill skill, AbstractEffect effect)
	{
		final HealWrite enclosing = HEAL_WRITE.get();
		if (enclosing != null)
		{
			enclosing._attempt._healAmbiguous = true;
			return null;
		}
		final Attempt attempt = IMPACT.get();
		if (attempt == null || attempt._healImpact == null || attempt._healAmbiguous || attempt._actor.target() != caster
			|| attempt._skill != skill || effect.getEffectType() != EffectType.HEAL || effect.hasAttachCondition()
			|| !Double.isFinite(effect.getBaseInstantHeal(100))
			|| attempt._pinned.stream().noneMatch(target -> target == recipient)) { return null; }
		final var write = new HealWrite(attempt, recipient);
		HEAL_WRITE.set(write);
		return write;
	}

	/** Called inside the canonical HP writer. Accumulate one exact synchronous write only. */
	public static void observedHealWritten(Creature recipient, double before, double after, boolean regeneration)
	{
		final var write = HEAL_WRITE.get();
		if (write == null || write._recipient != recipient || regeneration) { return; }
		if (++write._writes != 1 || !Double.isFinite(before) || !Double.isFinite(after) || after < before)
		{
			write._attempt._healAmbiguous = true;
			return;
		}
		write._recovered = after - before;
		if (write._attempt._trainingHeal != null && after >= recipient.getMaxRecoverableHp() - 1e-8)
		{
			write._attempt._trainingHealCapped = true;
		}
	}

	public static void finishObservedPartyHeal(Creature caster, Skill skill, Collection<WorldObject> targets)
	{
		final Attempt attempt = IMPACT.get();
		if (attempt == null || attempt._healImpact == null || attempt._actor.target() != caster || attempt._skill != skill
			|| !(targets instanceof List<?> list) || !sameNativeRecipients(attempt._pinned, list)) { return; }
		final var impact = attempt._healImpact;
		attempt._healImpact = null;
		if (attempt._trainingHeal != null)
		{
			if (!attempt._healAmbiguous && attempt._healRecovered > 0 && attempt.currentTargets(attempt._pinned))
			{
				if (attempt._academyHeal != null && attempt._primaryRecovered > 0) { attempt._academyHeal.settled(); }
				final boolean singleUncapped = !attempt._trainingHealCapped && attempt._pinned.size() == 1
					&& attempt._pinned.getFirst() == attempt._primary;
				attempt._trainingHeal.accept(attempt._healRecovered, singleUncapped ? impact.offered() : 0);
			}
			return;
		}
		final var context = attempt._healContext;
		final var active = PhantomCombatExperience.active();
		if (attempt._healAmbiguous || !(attempt._healRecovered > 0) || !attempt.currentTargets(attempt._pinned)) { return; }
		if (attempt._academyHeal != null && attempt._primaryRecovered > 0) { attempt._academyHeal.settled(); }
		if (active == null || context == null || active != attempt._healMemory) { return; }
		active.queueOutcome(new PhantomCombatExperience.ObservedOutcome(attempt._healProfile, caster.getObjectId(), context.epoch(),
			context.patient(), context.context(), skill.getId(), skill.getLevel(), impact.definition(), impact.recovered(),
			attempt._healRecovered, System.nanoTime(), System.currentTimeMillis()));
	}

	public static final class HealWrite implements AutoCloseable
	{
		private final Attempt _attempt;
		private final Creature _recipient;
		private int _writes;
		private double _recovered;

		private HealWrite(Attempt attempt, Creature recipient)
		{
			_attempt = attempt;
			_recipient = recipient;
		}

		@Override
		public void close()
		{
			HEAL_WRITE.remove();
			if (_writes == 1)
			{
				_attempt._healRecovered += _recovered;
				if (_recipient == _attempt._primary) { _attempt._primaryRecovered += _recovered; }
			}
		}
	}

	public static boolean scopedSupportEffect(Creature caster, Creature recipient, Skill skill)
	{
		final Attempt attempt = IMPACT.get();
		return attempt != null && attempt._domain == null && attempt._actor.target() == caster
			&& attempt._primary == recipient && attempt._skill == skill;
	}

	/** Balance Life evaluates the entire Party again inside its stock effect. Borrow the admitted cast list there. */
	public static List<WorldObject> partyHealRecipients(Creature caster, Skill skill)
	{
		final Attempt attempt = IMPACT.get();
		if (attempt == null || !attempt._partyHeal || attempt._actor.target() != caster || attempt._skill != skill) { return null; }
		return attempt._effectsEntered && attempt.currentTargets(attempt._pinned) ? attempt._pinned : List.of();
	}

	static <T> List<T> pinNativeRecipients(List<T> stock, List<? extends T> approved, T primary, int minimum)
	{
		return pinNativeRecipients(stock, approved, primary, minimum, MAX_RECIPIENTS);
	}

	private static <T> List<T> pinNativeRecipients(List<T> stock, List<? extends T> approved, T primary, int minimum, int maximum)
	{
		if (stock == null || approved == null || primary == null || minimum < 1 || stock.size() < minimum
			|| stock.size() > maximum || approved.size() > maximum)
		{
			return List.of();
		}
		final Set<T> exact = Collections.newSetFromMap(new IdentityHashMap<>());
		exact.addAll(approved);
		boolean hasPrimary = false;
		for (T target : stock)
		{
			if (target == null || !exact.remove(target)) { return List.of(); }
			hasPrimary |= target == primary;
		}
		return hasPrimary ? List.copyOf(stock) : List.of();
	}

	static boolean sameNativeRecipients(List<?> pinned, List<?> observed)
	{
		if (pinned == null || observed == null || pinned.isEmpty() || pinned.size() != observed.size()) { return false; }
		int index = 0;
		for (Object recipient : observed)
		{
			if (recipient != pinned.get(index++)) { return false; }
		}
		return true;
	}

	static boolean sameMonsterSpawn(PlayerNativeEvidence.Target pinned, PlayerNativeEvidence.Target observed)
	{
		return pinned != null && pinned.spawnGeneration() > 0 && pinned.equals(observed);
	}

	private record Lifetime(Creature target, int instanceId, PlayerNativeWork.Owner owner, long epoch, PlayerNativeEvidence.Target monsterSpawn, long corpseGeneration)
	{
		static Lifetime capture(Creature creature)
		{
			final Player player = creature.isSummon() ? creature.asSummon().getOwner() : creature.asPlayer();
			final var owner = player == null ? null : player.getNativeWorkOwner();
			if (player != null && player.isNativeWorkManaged() && owner == null) { return null; }
			final var spawn = creature instanceof Monster monster ? monster.getNativeEvidenceTarget() : null;
			final long corpse = player != null && player.isDead() ? player.nativeCorpseGeneration() : 0;
			return new Lifetime(creature, creature.getInstanceId(), owner, owner == null ? 0 : owner.epoch(), spawn, corpse);
		}

		boolean current()
		{
			return current(false);
		}

		boolean current(boolean corpse)
		{
			final Player player = target.isSummon() ? target.asSummon().getOwner() : target.asPlayer();
			return target.isSpawned() && (corpse ? player != null && corpseGeneration > 0 && corpseGeneration == player.nativeCorpseGeneration()
				: !target.isAlikeDead()) && !target.isTeleporting() && target.getInstanceId() == instanceId
				&& World.getInstance().findObject(target.getObjectId()) == target
				&& (player == null || player.isOnline() && World.getInstance().getPlayer(player.getObjectId()) == player
					&& player.getNativeWorkOwner() == owner)
				&& (!target.isSummon() || player != null && player.getSummon() == target)
				&& (!(target instanceof Monster monster) || sameMonsterSpawn(monsterSpawn, monster.getNativeEvidenceTarget()))
				&& (owner == null || owner.player() == player && owner.epoch() == epoch && owner.isCurrent() && !owner.sealed());
		}

		boolean ticketed()
		{
			return owner == null || PlayerNativeWork.current(owner) != null;
		}
	}

	public static final class Attempt
	{
		private final Lifetime _actor;
		private final Skill _skill;
		private final Creature _primary;
		private final List<Lifetime> _approved;
		private final AreaDomain _domain;
		private final BooleanSupplier _authority;
		private final Predicate<Creature> _recipient;
		private final boolean _partyHeal;
		private Runnable _atPublication;
		private Creature _intentTarget;
		private SkillUseHolder _holder;
		private List<WorldObject> _pinned = List.of();
		private volatile boolean _published;
		private volatile boolean _effectsEntered;
		private boolean _requireCompleteArea;
		private PhantomCombatExperience _healMemory;
		private java.util.function.BiConsumer<Double, Double> _trainingHeal;
		private boolean _trainingHealCapped;
		private AcademyFollowup _academyHeal;
		private double _primaryRecovered;
		private PhantomCombatExperience.PartyHealContext _healContext;
		private PhantomSupportEffectAuthority.PartyHealEstimate _healImpact;
		private long _healProfile;
		private double _healRecovered;
		private boolean _healAmbiguous;
		private Runnable _soloDefenseReceipt;
		private boolean _soloDefensePaid;

		private Attempt(Lifetime actor, Skill skill, Creature primary, List<Lifetime> approved, AreaDomain domain,
			BooleanSupplier authority, Predicate<Creature> recipient, Runnable atPublication, boolean partyHeal)
		{
			_actor = actor;
			_skill = skill;
			_primary = primary;
			_approved = approved;
			_domain = domain;
			_authority = authority;
			_recipient = recipient;
			_atPublication = atPublication;
			_partyHeal = partyHeal;
		}

		private void prepareHealObservation(Player caster, Player primary, List<Player> roster, long profile)
		{
			final var memory = PhantomCombatExperience.active();
			if (profile <= 0 || memory == null || !_actor.owner().nativeObservationHealthy()
				|| !roster.stream().allMatch(Player::isNativeWorkManaged)) { return; }
			final var estimate = PhantomSupportEffectAuthority.estimatePartyHeal(caster, primary, _skill, null);
			if (estimate == null || estimate.recovered() <= 0) { return; }
			_healContext = PhantomCombatExperience.partyHealContext(caster, primary, estimate.wounded());
			if (_healContext == null) { return; }
			_healMemory = memory;
			_healProfile = profile;
		}

		public boolean bindPartyHealIntent(Player caster, Skill skill, Creature target)
		{
			if (!_partyHeal || _actor.target() != caster || _skill != skill || target == null || _intentTarget != null
				|| !current() || !eligible(_primary) || lifetime(target) == null) { return false; }
			_intentTarget = target;
			return true;
		}

		/** Resume the same intent after PlayerAI has brought the caster into native range. */
		public boolean resumePartyHeal(Player caster, Skill skill, Runnable nativeCast)
		{
			if (!_partyHeal || _actor.target() != caster || _skill != skill || _intentTarget == null || _holder != null
				|| DISPATCH.get() != null || IMPACT.get() != null || !current() || !eligible(_primary)
				|| caster.getAI().getIntention() != Intention.CAST || caster.getAI().getCastTarget() != _intentTarget)
			{
				return false;
			}
			DISPATCH.set(this);
			try { nativeCast.run(); }
			finally { DISPATCH.remove(); }
			return _published;
		}

		public boolean pendingPartyHealCovers(Player caster, int recipientId)
		{
			final var holder = caster.getCurrentSkill();
			if (!_partyHeal || caster != _actor.target() || holder == null || holder.partyHeal() != this
				|| _effectsEntered || !current()) { return false; }
			if (!_published)
			{
				return recipientId == _primary.getObjectId() && eligible(_primary)
					&& caster.getAI().getIntention() == Intention.CAST && caster.getAI().getCastTarget() == _intentTarget;
			}
			final var observed = caster.observeNativeMagicUse(MAX_PARTY_HEAL_RECIPIENTS).primary();
			return _holder == holder && observed != null && observed.skill() == _skill && observed.status() == MagicUseTask.TargetStatus.READY
				&& sameNativeRecipients(_pinned, observed.targets()) && _pinned.stream().allMatch(target -> eligible(target.asCreature()))
				&& _pinned.stream().anyMatch(target -> target.getObjectId() == recipientId)
				&& observed.isCurrent() && caster.getCurrentSkill() == holder && !_effectsEntered && _authority.getAsBoolean();
		}

		public List<WorldObject> selectNativeTargets(Creature origin, List<WorldObject> stock, boolean simultaneous)
		{
			final Player caster = (Player) _actor.target();
			final SkillUseHolder holder = caster.getCurrentSkill();
			if (simultaneous || (_partyHeal ? lifetime(origin) == null : origin != castOrigin())
				|| _holder != null || holder == null || holder.getSkill() != _skill || _partyHeal && holder.partyHeal() != this
				|| !_actor.ticketed() || !current())
			{
				return List.of();
			}
			_holder = holder;
			_pinned = pinNativeRecipients(stock, _approved.stream().map(Lifetime::target).toList(), _primary, _domain == null ? 1 : 2,
				_partyHeal ? MAX_PARTY_HEAL_RECIPIENTS : MAX_RECIPIENTS);
			if (_requireCompleteArea && _pinned.size() != _approved.size()) { return List.of(); }
			// Additional native recipients are admitted by cast-frontend just after selection.
			return _partyHeal ? _pinned : currentTargets(_pinned) ? _pinned : List.of();
		}

		public boolean currentTargets(List<WorldObject> targets)
		{
			return sameNativeRecipients(_pinned, targets) && current()
				&& _holder == ((Player) _actor.target()).getCurrentSkill() && _actor.ticketed()
				&& targets.stream().allMatch(target -> eligible(target.asCreature()) && lifetime(target.asCreature()).ticketed())
				&& _authority.getAsBoolean();
		}

		public void published()
		{
			_published = true;
			final Runnable preparation = _atPublication;
			_atPublication = null;
			if (preparation != null)
			{
				preparation.run();
			}
		}

		public void cancel()
		{
			final Player caster = (Player) _actor.target();
			if (_published && !_effectsEntered && _actor.current() && caster.getCurrentSkill() == _holder && caster.hasAI()
				&& caster.getAI().getIntention() == Intention.CAST && caster.getAI().getCastTarget() == castOrigin())
			{
				caster.abortCast();
				caster.getAI().setIntention(Intention.IDLE);
			}
		}

		public void impact(Runnable effect)
		{
			if (!_published || IMPACT.get() != null) { return; }
			IMPACT.set(this);
			try
			{
				final var receipt = _soloDefenseReceipt;
				_soloDefenseReceipt = null;
				if (receipt == null || !_soloDefensePaid)
				{
					effect.run();
					return;
				}
				final var recipient = _actor.target();
				final var before = recipient.getEffectList().getBuffInfoBySkillId(_skill.getId());
				effect.run();
				final var after = recipient.getEffectList().getBuffInfoBySkillId(_skill.getId());
				if (_effectsEntered && after != null && after != before && after.isInUse() && after.getSkill() == _skill
					&& after.getEffector() == recipient && after.getEffected() == recipient && currentTargets(_pinned))
				{
					receipt.run();
				}
			}
			finally { IMPACT.remove(); }
		}

		public boolean observesSoloDefenseDebit() { return _soloDefenseReceipt != null; }

		/** Acknowledges the MP actually debited by the canonical native hit writer for this attempt. */
		public void soloDefenseDebit(double cost, double before, double after)
		{
			_soloDefensePaid = _published && _soloDefenseReceipt != null && cost > 0 && Double.isFinite(before)
				&& after < before && after == before - cost;
		}

		private boolean enterEffects(List<WorldObject> targets)
		{
			if (!_published || _effectsEntered || !currentTargets(targets)) { return false; }
			_effectsEntered = true;
			if (_trainingHeal != null || _academyHeal != null || _healMemory != null && _healMemory == PhantomCombatExperience.active() && _actor.owner().nativeObservationHealthy()
				&& _actor.target().asPlayer().getActiveClass() == _healContext.context().clazz())
			{
				final var estimate = PhantomSupportEffectAuthority.estimatePartyHeal(_actor.target().asPlayer(), _primary.asPlayer(), _skill, targets);
				if (estimate != null && estimate.recovered() > 0) { _healImpact = estimate; }
			}
			return true;
		}

		private Creature castOrigin()
		{
			return _skill.getTargetType() == TargetType.AURA || _skill.getTargetType() == TargetType.SELF ? _actor.target() : _primary;
		}

		private boolean usesExpectedTarget()
		{
			// Stock useMagic resolves AURA/SELF to the caster without a current target.
			return castOrigin() == _actor.target() || _actor.target().getTarget() == _primary;
		}

		private boolean current()
		{
			final Player caster = (Player) _actor.target();
			return _actor.current() && _authority.getAsBoolean() && caster.getKnownSkill(_skill.getId()) == _skill
				&& supportsScopedCast(caster)
				&& (_domain == null || !_skill.isDamage() || !hasDamageRedirect(caster));
		}

		private Lifetime lifetime(Creature candidate)
		{
			for (Lifetime lifetime : _approved)
			{
				if (lifetime.target() == candidate) { return lifetime; }
			}
			return null;
		}

		private boolean eligible(Creature target)
		{
			final Player caster = (Player) _actor.target();
			final Lifetime lifetime = lifetime(target);
			if (_partyHeal)
			{
				return lifetime != null && lifetime.current() && target.getInstanceId() == _actor.instanceId();
			}
			final var geo = GeoEngine.getInstance();
			final boolean resurrection = _skill.getTargetType() == TargetType.PC_BODY;
			if (lifetime == null || !lifetime.current(resurrection) || target.getInstanceId() != _actor.instanceId()
				|| resurrection && !_effectsEntered && target.asPlayer().isReviveRequested()
				|| !caster.isInSurroundingRegion(target) || !_recipient.test(target)
				|| !geo.hasGeo(caster.getX(), caster.getY()) || !geo.hasGeo(target.getX(), target.getY())
				|| !geo.canSeeTarget(caster, target)
				|| target == _primary && castOrigin() != caster
					&& !LocationUtil.checkIfInRange(Math.max(40, caster.getMagicalAttackRange(_skill)), caster, target, true))
			{
				return false;
			}
			if (_domain == null) { return _skill.checkCondition(caster, target, false); }

			// Native area checks do not include distance and do allow some foreign domains.
			// The caller's authorization and pinned lifetimes above are required independently.
			final boolean arena = caster.isInsideZone(ZoneId.PVP) && !caster.isInsideZone(ZoneId.SIEGE);
			return target != caster && !target.isInvul() && !target.isInvulAgainst(_skill.getId(), _skill.getLevel())
				&& !target.isInsidePeaceZone(caster) && !target.isSleeping()
				&& (target == castOrigin() || LocationUtil.checkIfInRange(_skill.getAffectRange(), castOrigin(), target, true))
				&& Skill.checkForAreaOffensiveSkills(caster, target, _skill, arena) && _skill.checkCondition(caster, target, false)
				&& (!_skill.isDamage() || !hasDamageRedirect(target.asPlayer()))
				&& (!_skill.isDamage() || target.getEffectList().getEffects().stream().noneMatch(info -> info.isInUse() && info.getSkill().isRemovedOnDamage()))
				&& !target.isAffectedBySkill(_skill.getId());
		}
	}
}
