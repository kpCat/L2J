package org.l2jmobius.gameserver.model.actor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.tasks.creature.MagicUseTask;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ItemLocation;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFollowup;

/** Optional scalar observation of committed native writes and outcomes. */
public final class PlayerNativeEvidence
{
	public enum Phase { NONE, ROUTE, COMBAT, REGEN, DEATH_RECOVERY }
	public enum UnprovenReason { NONE, OWNER_FAILURE, INVALID_VALUE, INVALID_TARGET, TARGET_CAP, COUNTER_OVERFLOW, TIME_REGRESSION, INVALID_PHASE, PHASE_DEADLINE, COMBAT_ACCOUNTING }
	public record Target(int objectId, int instanceId, long spawnGeneration) { }
	public record TargetReceipts(long rewardSequence, Target rewardTarget, long killSequence, Target killTarget, long settledRewardSequence, Target settledTarget) { }
	public enum DirectShot { NONE, SS, SPS, BSS }
	public record SkillDamage(int skillId, int skillLevel, int classId, int classIndex, int weaponObjectId, CastIdentity cast, ShotWitness shot)
	{
		public SkillDamage(int skillId, int skillLevel, int classId, int classIndex, int weaponObjectId)
		{
			this(skillId, skillLevel, classId, classIndex, weaponObjectId, null);
		}

		public SkillDamage(int skillId, int skillLevel, int classId, int classIndex, int weaponObjectId, CastIdentity cast)
		{
			this(skillId, skillLevel, classId, classIndex, weaponObjectId, cast, null);
		}

		public DirectShot actualShot() { return shot != null && shot.complete && shot.proven ? shot.mode : null; }
		public boolean shotPending() { return shot != null && !shot.complete; }
	}

	public static final class ShotWitness
	{
		private final DirectShot mode;
		private boolean proven;
		private volatile boolean complete;

		private ShotWitness(DirectShot mode) { this.mode = mode; }
	}
	public record SkillImpact(int casterObjectId, long epoch, Target target, SkillDamage skill)
	{
		public SkillDamage sourceFor(int actorObjectId, long actorEpoch, Target recipient, int skillId, int skillLevel)
		{
			return casterObjectId == actorObjectId && epoch == actorEpoch && target.equals(recipient)
				&& skill.skillId() == skillId && skill.skillLevel() == skillLevel ? skill : null;
		}
	}
	public record DamageReceipt(int actorObjectId, long epoch, Target target, long sequence, long observedNanos, double hp, SkillDamage skill)
	{
		public DamageReceipt(int actorObjectId, long epoch, Target target, long sequence, long observedNanos, double hp)
		{
			this(actorObjectId, epoch, target, sequence, observedNanos, hp, null);
		}
	}
	public record RestoredHpReceipt(long sequence, String casterName, int restoredHp, double hpAtReceipt) { }
	private volatile RestoredHpReceipt _restoredHp;
	private volatile DamageReceipt _lastDamage;
	private final AtomicReference<ObservedSleep> _observedSleep = new AtomicReference<>();
	private final AtomicReference<AcademyFollowup> _academyFollowup = new AtomicReference<>();
	public AcademyFollowup academyFollowup() { return _academyFollowup.get(); }
	public void offerAcademyFollowup(AcademyFollowup step) { _academyFollowup.set(step); }
	public void retireAcademyFollowup(AcademyFollowup step) { _academyFollowup.compareAndSet(step, null); }

	public DamageReceipt lastDamage() { return _lastDamage; }

	public static final class BasicAttackReceipt
	{
		private final PhantomCombatExperience.BasicAttack _action;
		private final double _hp;
		private BasicAttackReceipt(PhantomCombatExperience.BasicAttack action, double hp) { _action = action; _hp = hp; }
		public PhantomCombatExperience.BasicAttack action() { return _action; }
		public double hp() { return _hp; }
	}
	private volatile BasicAttackReceipt _lastBasicAttack;
	private volatile PlayerLinkedAttackEvidence.Receipt _lastLinkedAttack;
	private long _basicAttackMisses;
	private static final ThreadLocal<ObservedBasicAttack> BASIC_HIT = new ThreadLocal<>();
	private static final ThreadLocal<ObservedBasicAttack> BASIC_WRITE = new ThreadLocal<>();

	public BasicAttackReceipt lastBasicAttack() { return _lastBasicAttack; }
	public PlayerLinkedAttackEvidence.Receipt lastLinkedAttack() { return _lastLinkedAttack; }
	void linkedAttack(PlayerLinkedAttackEvidence.Receipt receipt) { _lastLinkedAttack = receipt; }
	public synchronized long basicAttackMisses() { return _basicAttackMisses; }

	/** The exact hit task is the only producer. Observe the damage call separately from the remainder of its callback. */
	static final class ObservedBasicAttack
	{
		private final PlayerNativeWork.Owner _owner;
		private final long _epoch;
		private final long _profile;
		private final Monster _target;
		private final Target _recipient;
		private final int _classId, _classIndex, _level, _expertise;
		private final WeaponType _family;
		private final Weapon _template;
		private final Item _weapon, _ammo;
		private final long _ammoBefore;
		private final boolean _lastRound;
		private final List<Item> _equipment;
		private final Map<Integer, Skill> _skills;
		private final Set<BuffInfo> _actorEffects, _targetEffects;
		private final Runnable _openingReceipt;
		private final long _issued = System.nanoTime();
		private boolean _fired, _miss;
		private int _damage, _writes;
		private double _hp, _after;
		private PhantomCombatExperience.BasicAttack _action;
		private boolean _resolvedMiss;
		private double _resolvedHp;

		private ObservedBasicAttack(PlayerNativeWork.Owner owner, Monster target, WeaponType family)
		{
			final var actor = owner.player();
			_owner = owner;
			_epoch = owner.epoch();
			_profile = owner.profileId();
			_target = target;
			_recipient = target.getNativeEvidenceTarget();
			_classId = actor.getActiveClass();
			_classIndex = actor.getClassIndex();
			_level = actor.getLevel();
			_expertise = actor.getExpertiseLevel();
			_family = family;
			_template = actor.getActiveWeaponItem();
			_weapon = actor.getActiveWeaponInstance();
			_ammo = family.isRanged() ? actor.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LHAND) : null;
			_ammoBefore = _ammo == null ? 0 : _ammo.getCount();
			_lastRound = _ammoBefore == 1 && (org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision
				.directMatchedAmmunition(actor, target, _ammo, _ammoBefore)
				|| org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.ordinaryAmmunition(actor, target, _ammo, _ammoBefore));
			_equipment = equipment(actor);
			_skills = Map.copyOf(actor.getSkills());
			_actorEffects = activeEffects(actor);
			_targetEffects = activeEffects(target);
			_openingReceipt = org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.openingBasicReceipt(actor, target);
		}

		private static List<Item> equipment(Player actor)
		{
			final var slots = new ArrayList<Item>(Inventory.PAPERDOLL_TOTALSLOTS);
			for (int i = 0; i < Inventory.PAPERDOLL_TOTALSLOTS; i++) { slots.add(actor.getInventory().getPaperdollItem(i)); }
			return slots;
		}

		private static Set<BuffInfo> activeEffects(Creature actor)
		{
			final var active = new HashSet<BuffInfo>();
			for (BuffInfo effect : actor.getEffectList().getEffects()) { if (effect.isInUse()) { active.add(effect); } }
			return active;
		}

		private boolean admissible()
		{
			final var actor = _owner.player();
			final var weapon = actor.getActiveWeaponItem();
			return weapon != null && _weapon != null && weapon == _weapon.getTemplate() && weapon.getItemType() == _family
				&& _expertise >= weapon.getCrystalType().getLevel() && weapon.isAttackWeapon() && !weapon.isHeroItem()
				&& !weapon.isQuestItem() && !weapon.hasTriggeredSkills() && !actor.isCursedWeaponEquipped()
				&& !_target.isChampion() && !_target.hasMinions() && _target.getLeader() == null
				&& (!_family.isRanged() || (_ammoBefore > 1 || _lastRound) && _ammo.getItemType() == (_family == WeaponType.BOW ? EtcItemType.ARROW : EtcItemType.BOLT)
					&& _ammo.getTemplate().getCrystalTypePlus() == weapon.getCrystalTypePlus());
		}

		private boolean current()
		{
			final var actor = _owner.player();
			return _owner.epoch() == _epoch && _owner.profileId() == _profile && !_owner.sealed()
				&& PlayerNativeWork.observationEvidence(actor) == _owner.evidence() && actor.getNativeWorkOwner() == _owner
				&& actor.getTarget() == _target && actor.getInstanceId() == _recipient.instanceId()
				&& World.getInstance().findObject(actor.getObjectId()) == actor && World.getInstance().findObject(_target.getObjectId()) == _target
				&& _target.getNativeEvidenceTarget().equals(_recipient) && _recipient.spawnGeneration() > 0
				&& actor.getActiveClass() == _classId && actor.getClassIndex() == _classIndex && actor.getLevel() == _level
				&& actor.getExpertiseLevel() == _expertise && actor.getActiveWeaponInstance() == _weapon && actor.getActiveWeaponItem() == _template
				&& actor.getAttackType() == _family
				&& !actor.isTransformed() && !actor.isAlikeDead() && !_target.isDead() && actor.getParty() == null && actor.getSummon() == null
				&& actor.getTriggerSkills().isEmpty() && currentEquipment(actor) && _skills.equals(actor.getSkills())
				&& _actorEffects.equals(activeEffects(actor)) && _targetEffects.equals(activeEffects(_target))
				&& _equipment.stream().allMatch(item -> item == null || !item.isAugmented() && item.getEnchantLevel() == 0 && item.getAttackElementPower() == 0);
		}

		private boolean currentEquipment(Player actor)
		{
			final var current = equipment(actor);
			if (_lastRound && _ammo.getCount() == 0 && current.get(Inventory.PAPERDOLL_LHAND) == null
				&& actor.getInventory().getItemByObjectId(_ammo.getObjectId()) == null)
			{
				final var before = new ArrayList<>(_equipment);
				before.set(Inventory.PAPERDOLL_LHAND, null);
				return before.equals(current);
			}
			return _equipment.equals(current);
		}

		Runnable bind(Runnable hit, int damage, boolean crit, boolean miss, boolean soulshot)
		{
			try
			{
				if (!current() || _ammo != null && _ammo.getCount() != _ammoBefore - 1) { return hit; }
				_damage = damage;
				_miss = miss;
				_action = PhantomCombatExperience.captureBasicAttack(_owner.player(), _target, _recipient, _epoch, _profile,
					_family, _equipment, _ammo, crit, soulshot);
				if (_action == null) { return hit; }
			}
			catch (RuntimeException unsupported) { return hit; }
			return () ->
			{
				final var previous = BASIC_HIT.get();
				if (canWitness()) { BASIC_HIT.set(this); }
				try { hit.run(); }
				finally { restoreBasic(BASIC_HIT, previous); }
			};
		}

		private boolean canWitness()
		{
			if (_fired) { return false; }
			_fired = true;
			try
			{
				final var ticket = PlayerNativeWork.current(_owner);
				return ticket != null && ticket.semantics() == PlayerNativeWork.Semantics.EARNED
					&& System.nanoTime() - _issued <= TimeUnit.SECONDS.toNanos(8) && PhantomCombatExperience.accepts(_action) && current();
			}
			catch (RuntimeException unsupported) { return false; }
		}

		void miss()
		{
			_resolvedMiss = true;
			final var evidence = _owner.evidence();
			synchronized (evidence) { evidence._basicAttackMisses++; }
		}

		void shotFinished()
		{
			if (_action != null)
			{
				try
				{
					org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.finishMatchedBasicReceipt(_action.matchedReceipt());
					if (_resolvedMiss || _resolvedHp > 0)
					{ PhantomCombatExperience.settleOrdinaryBasic(_action, _owner.player(), _target, _resolvedHp, _resolvedMiss); }
				}
				catch (RuntimeException unsupported) { /* Optional SIM observation. */ }
			}
		}

		void damage(Runnable nativeDamage)
		{
			final double before = _target.getCurrentHp();
			final var previous = BASIC_WRITE.get();
			BASIC_WRITE.set(this);
			try { nativeDamage.run(); }
			finally { restoreBasic(BASIC_WRITE, previous); }
			try
			{
				if (_writes == 1 && _hp > 0 && _after == _target.getCurrentHp() && before - _after == _hp && current())
				{
					final var receipt = new BasicAttackReceipt(_action, _hp);
					_resolvedHp = _hp;
					if (PhantomCombatExperience.observeBasicAttack(receipt)) { _owner.evidence()._lastBasicAttack = receipt; }
					if (_openingReceipt != null) { _openingReceipt.run(); }
				}
			}
			catch (RuntimeException unsupported) { /* Optional observation never affects the earned hit. */ }
		}
	}

	static ObservedBasicAttack captureBasicAttack(Creature source, Creature target)
	{
		if (!(source instanceof Player actor) || !actor.isNativeWorkManaged() || !PhantomCombatExperience.observesBasicAttacks()
			|| !(target instanceof Monster monster)) { return null; }
		try
		{
			final var owner = actor.getNativeWorkOwner();
			if (owner == null || owner.profileId() <= 0 || owner.evidence() == null) { return null; }
			final var family = actor.getAttackType();
			return switch (family)
			{
				case SWORD, BLUNT, DAGGER, RAPIER, ANCIENTSWORD, BOW, CROSSBOW ->
				{
					final var hit = new ObservedBasicAttack(owner, monster, family);
					yield hit.admissible() && hit.current() ? hit : null;
				}
				default -> null;
			};
		}
		catch (RuntimeException unsupported) { return null; }
	}

	static ObservedBasicAttack takeBasicAttack(Creature actor, Creature target, int damage, boolean crit, boolean miss, boolean soulshot)
	{
		final var hit = BASIC_HIT.get();
		if (hit != null) { BASIC_HIT.remove(); }
		return hit != null && hit._owner.player() == actor && hit._target == target && hit._damage == damage && hit._miss == miss
			&& hit._action.critical() == crit && hit._action.soulshot() == soulshot ? hit : null;
	}

	private static void restoreBasic(ThreadLocal<ObservedBasicAttack> slot, ObservedBasicAttack previous)
	{
		if (previous == null) { slot.remove(); }
		else { slot.set(previous); }
	}

	/** Inside the stock HP lock. Count every same-target write in the direct impact scope. */
	public static void basicAttackHpWritten(Creature target, Player source, PlayerNativeWork.Owner owner, Skill skill, boolean periodic,
		boolean regeneration, double requestedBefore, double before, double after)
	{
		final var hit = BASIC_WRITE.get();
		if (hit == null || hit._target != target) { return; }
		hit._writes++;
		if (hit._writes == 1 && source == hit._owner.player() && owner == hit._owner && skill == null && !periodic && !regeneration
			&& requestedBefore == before && after >= 0.5 && after == before - hit._damage && after < before)
		{
			hit._hp = before - after;
			hit._after = after;
		}
	}
	private record NativeSkillImpact(PlayerNativeWork.Owner owner, Skill definition, SkillImpact witness, ObservedCast cast) { }
	private static final ThreadLocal<NativeSkillImpact> SKILL_IMPACT = new ThreadLocal<>();
	private static final ThreadLocal<DirectShotEffect> DIRECT_SHOT = new ThreadLocal<>();
	private static final ThreadLocal<ObservedCast> CAST_DISPATCH = new ThreadLocal<>();
	private static final ThreadLocal<ObservedCast> CAST_HIT = new ThreadLocal<>();

	/** Opaque identity carried by a damage receipt. It does not retain actors, skills or tasks. */
	public static final class CastIdentity
	{
		private final boolean _observeTactics;
		private volatile TacticalEffect _tactical;
		public CastIdentity() { this(false); }
		public CastIdentity(boolean observeTactics) { _observeTactics = observeTactics; }
		public TacticalEffect tactical() { return _tactical; }
		private boolean _bound;
		private double _initialMp;
		private double _impactMp;

		public boolean bound() { return _bound; }
		public boolean paidMp(double initial, double impact)
		{
			return _bound && Math.abs(_initialMp - initial) < 1e-8 && Math.abs(_impactMp - impact) < 1e-8;
		}
	}

	public enum TacticalEffect { APPLIED, INTERRUPTED, COMPLETED }

	public static <T> T observeTacticalCast(PlayerNativeWork.Owner owner, Creature target, Skill skill, CastIdentity identity, Supplier<T> dispatch)
	{ return dispatchCast(new ObservedCast(owner, target, skill, identity, null, null, null), dispatch); }

	/** A native status installed by this cast, or a publicly broadcast cancellation of the target's actual cast. */
	public static void observeTacticalEffect(Creature target, BuffInfo installed)
	{
		final var scope = SKILL_IMPACT.get();
		final var cast = scope == null ? null : scope.cast();
		if (cast == null || !cast._identity._observeTactics || cast._target != target || !cast.currentObservation(true)) { return; }
		if (installed == null) { cast._identity._tactical = TacticalEffect.INTERRUPTED; }
		else if (installed.getEffector() == cast._owner.player() && installed.getSkill() == cast._skill && installed.isInUse() && !installed.isRemoved()
			&& (!target.isPlayer() || cast._skill.hasAbnormalVisualEffects() || cast._skill.hasAbnormalVisualEffectsEvent() || cast._skill.hasAbnormalVisualEffectsSpecial()))
		{ cast._identity._tactical = TacticalEffect.APPLIED; }
	}

	/** Captured by the native task while the caller is publishing this exact cast. */
	public static final class ObservedCast
	{
		private final PlayerNativeWork.Owner _owner;
		private final Creature _target;
		private final Skill _skill;
		private final CastIdentity _identity;
		private final IntConsumer _announcedDamage;
		private final Consumer<SleepOutcome> _sleepOutcome;
		private final DoubleConsumer _periodicDamage;
		private final BooleanSupplier _shotFactsAtImpact;
		private Runnable _shotLaunch;
		private boolean _ordinaryMp;
		private Consumer<Boolean> _shotFinalizer;
		private final PlayerNativeWork.Owner _targetOwner;
		private final long _spawn;
		private final int _instance;
		private final int _classId;
		private final int _classIndex;
		private final int _weapon;
		private volatile boolean _cancelled;
		private int _announced;
		private int _submitted;

		private ObservedCast(PlayerNativeWork.Owner owner, Creature target, Skill skill, CastIdentity identity,
			IntConsumer announcedDamage, Consumer<SleepOutcome> sleepOutcome, DoubleConsumer periodicDamage)
		{
			this(owner, target, skill, identity, announcedDamage, sleepOutcome, periodicDamage, null);
		}

		private ObservedCast(PlayerNativeWork.Owner owner, Creature target, Skill skill, CastIdentity identity,
			IntConsumer announcedDamage, Consumer<SleepOutcome> sleepOutcome, DoubleConsumer periodicDamage, BooleanSupplier shotFactsAtImpact)
		{
			_owner = owner;
			_target = target;
			_skill = skill;
			_identity = identity;
			_announcedDamage = announcedDamage;
			_sleepOutcome = sleepOutcome;
			_periodicDamage = periodicDamage;
			_shotFactsAtImpact = shotFactsAtImpact;
			_targetOwner = target instanceof Player player ? player.getNativeWorkOwner() : null;
			_spawn = target instanceof Monster monster ? monster.getNativeEvidenceTarget().spawnGeneration() : 0;
			_instance = target.getInstanceId();
			_classId = owner.player().getActiveClass();
			_classIndex = owner.player().getClassIndex();
			final var weapon = owner.player().getActiveWeaponInstance();
			_weapon = weapon == null ? 0 : weapon.getObjectId();
		}

		public void cancelled() { _cancelled = true; }

		public boolean observesOrdinaryMp() { return _ordinaryMp; }

		public void shotFinished(boolean timed)
		{
			if (_shotFinalizer != null && !_cancelled)
			{
				try { _shotFinalizer.accept(timed); }
				catch (RuntimeException unsupported) { /* Optional SIM observation. */ }
			}
		}

		public void hit(Runnable nativeHit)
		{
			final var previous = CAST_HIT.get();
			CAST_HIT.set(this);
			try { nativeHit.run(); }
			finally { restoreCast(CAST_HIT, previous); }
		}

		private boolean matches(PlayerNativeWork.Owner owner, Creature target, Skill skill)
		{
			return !_cancelled && _owner == owner && _target == target && _skill == skill;
		}

		private boolean currentObservation(boolean requireSameInstance)
		{
			final Player actor = _owner.player();
			if (actor.getNativeWorkOwner() != _owner || !_owner.isCurrent() || _owner.sealed() || !_owner.nativeObservationHealthy()
				|| requireSameInstance && actor.getInstanceId() != _instance || _target.getInstanceId() != _instance
				|| World.getInstance().findObject(actor.getObjectId()) != actor || World.getInstance().findObject(_target.getObjectId()) != _target
				|| _target instanceof Player player && (player.getNativeWorkOwner() != _targetOwner
					|| _targetOwner != null && (!_targetOwner.isCurrent() || _targetOwner.sealed()))
				|| _target instanceof Monster monster && monster.getNativeEvidenceTarget().spawnGeneration() != _spawn
				|| actor.getActiveClass() != _classId || actor.getClassIndex() != _classIndex || actor.getKnownSkill(_skill.getId()) != _skill)
			{
				return false;
			}
			final var weapon = actor.getActiveWeaponInstance();
			return (weapon == null ? 0 : weapon.getObjectId()) == _weapon;
		}
	}

	public static <T> T observeCastDispatch(PlayerNativeWork.Owner owner, Monster target, Skill skill, CastIdentity identity, Supplier<T> dispatch)
	{
		return observeCastDispatch(owner, target, skill, identity, null, dispatch);
	}

	public static <T> T observeCastDispatch(PlayerNativeWork.Owner owner, Monster target, Skill skill, CastIdentity identity,
		BooleanSupplier shotFactsAtImpact, Supplier<T> dispatch)
	{
		return observeCastDispatch(owner, target, skill, identity, shotFactsAtImpact, null, null, dispatch);
	}

	public static <T> T observeCastDispatch(PlayerNativeWork.Owner owner, Monster target, Skill skill, CastIdentity identity,
		BooleanSupplier shotFactsAtImpact, Runnable shotLaunch, Consumer<Boolean> shotFinalizer, Supplier<T> dispatch)
	{
		return observeCastDispatch(owner, target, skill, identity, shotFactsAtImpact, shotLaunch, shotFinalizer, false, dispatch);
	}

	public static <T> T observeCastDispatch(PlayerNativeWork.Owner owner, Monster target, Skill skill, CastIdentity identity,
		BooleanSupplier shotFactsAtImpact, Runnable shotLaunch, Consumer<Boolean> shotFinalizer, boolean ordinaryMp, Supplier<T> dispatch)
	{
		final var cast = new ObservedCast(owner, target, skill, identity, null, null, null, shotFactsAtImpact);
		cast._shotLaunch = shotLaunch;
		cast._shotFinalizer = shotFinalizer;
		cast._ordinaryMp = ordinaryMp;
		return dispatchCast(cast, dispatch);
	}

	public static <T> T observePvpCastDispatch(PlayerNativeWork.Owner owner, Player target, Skill skill, CastIdentity identity,
		IntConsumer announcedDamage, Supplier<T> dispatch)
	{
		return dispatchCast(new ObservedCast(owner, target, skill, identity, announcedDamage, null, null), dispatch);
	}

	public static <T> T observeSleepCastDispatch(PlayerNativeWork.Owner owner, Creature target, Skill skill, CastIdentity identity,
		Consumer<SleepOutcome> outcome, Supplier<T> dispatch)
	{
		return dispatchCast(new ObservedCast(owner, target, skill, identity, null, outcome, null), dispatch);
	}

	public static <T> T observePeriodicCastDispatch(PlayerNativeWork.Owner owner, Monster target, Skill skill, CastIdentity identity,
		DoubleConsumer actualHp, Supplier<T> dispatch)
	{
		return dispatchCast(new ObservedCast(owner, target, skill, identity, null, null, actualHp), dispatch);
	}

	private static <T> T dispatchCast(ObservedCast cast, Supplier<T> dispatch)
	{
		final var previous = CAST_DISPATCH.get();
		CAST_DISPATCH.set(cast);
		try { return dispatch.get(); }
		finally { restoreCast(CAST_DISPATCH, previous); }
	}

	public static ObservedCast captureCast(Creature actor, Skill skill, List<WorldObject> targets, boolean simultaneous)
	{
		final var cast = CAST_DISPATCH.get();
		if (cast == null || cast._identity._bound || simultaneous || actor != cast._owner.player()
			|| !(actor instanceof Player player) || player.getNativeWorkOwner() != cast._owner || !cast._owner.isCurrent()
			|| skill != cast._skill || targets.size() != 1 || targets.getFirst() != cast._target)
		{
			return null;
		}
		cast._identity._bound = true;
		if (cast._shotLaunch != null)
		{
			try { cast._shotLaunch.run(); }
			catch (RuntimeException unsupported) { /* Optional SIM observation. */ }
		}
		return cast;
	}

	public static ObservedCast takeCastHit()
	{
		final var cast = CAST_HIT.get();
		if (cast != null) { CAST_HIT.remove(); }
		return cast;
	}

	private static void restoreCast(ThreadLocal<ObservedCast> scope, ObservedCast previous)
	{
		if (previous == null) { scope.remove(); }
		else { scope.set(previous); }
	}

	public static final class SkillImpactScope implements AutoCloseable
	{
		private final NativeSkillImpact _previous;
		private final NativeSkillImpact _current;

		private SkillImpactScope(NativeSkillImpact previous, NativeSkillImpact next)
		{
			_previous = previous;
			_current = next;
			if (next == null) { SKILL_IMPACT.remove(); }
			else { SKILL_IMPACT.set(next); }
		}

		@Override public void close()
		{
			if (_previous == null) { SKILL_IMPACT.remove(); }
			else { SKILL_IMPACT.set(_previous); }
		}

		public void completed()
		{
			final var cast = _current == null ? null : _current.cast();
			if (cast != null && cast._identity._observeTactics && cast._identity._tactical == null && cast.currentObservation(true))
			{ cast._identity._tactical = TacticalEffect.COMPLETED; }
			if (cast != null && cast._announcedDamage != null && !cast._cancelled && cast._announced > 0
				&& cast._announced == cast._submitted && cast.currentObservation(true))
			{
				final int amount = cast._announced;
				cast._announced = -1;
				cast._announcedDamage.accept(amount);
			}
		}
	}

	/** Bind only the opponent and caster of one actual native effect entry. Triggered calls mask an inherited cast. */
	public static SkillImpactScope observeSkillImpact(Creature caster, Skill skill, List<WorldObject> targets, ObservedCast cast)
	{
		if (caster instanceof Player player && player.isNativeWorkManaged() && skill.isActive() && skill.hasNegativeEffect()
			&& targets.size() == 1 && player.getKnownSkill(skill.getId()) == skill)
		{
			final var owner = player.getNativeWorkOwner();
			if (targets.getFirst() instanceof Monster target && target.getInstanceId() == player.getInstanceId()
				&& owner != null && owner.evidence() != null && PlayerNativeWork.observationEvidence(player) == owner.evidence())
			{
				final var weapon = player.getActiveWeaponInstance();
				final var identity = cast != null && cast.matches(owner, target, skill) ? cast._identity : null;
				final var source = new SkillDamage(skill.getId(), skill.getLevel(), player.getActiveClass(), player.getClassIndex(),
					weapon == null ? 0 : weapon.getObjectId(), identity);
				final var witness = new SkillImpact(player.getObjectId(), owner.epoch(), target.getNativeEvidenceTarget(), source);
				return new SkillImpactScope(SKILL_IMPACT.get(), new NativeSkillImpact(owner, skill, witness,
					identity != null && (identity._observeTactics || cast._shotFactsAtImpact != null || cast._sleepOutcome != null || cast._periodicDamage != null) ? cast : null));
			}
			if (cast != null && targets.getFirst() instanceof Player target && cast.matches(owner, target, skill)
				&& cast.currentObservation(true))
			{
				return new SkillImpactScope(SKILL_IMPACT.get(), new NativeSkillImpact(owner, skill, null, cast));
			}
		}
		return suspendSkillImpact();
	}

	/** Observes the same damage number sent to the attacker. No target resources are read. */
	public static void recordAnnouncedPvpDamage(Player actor, Creature receiver, int damage)
	{
		if (!(receiver instanceof Player target) || damage <= 0) { return; }
		final var impact = SKILL_IMPACT.get();
		final var cast = impact == null ? null : impact.cast();
		if (cast != null && cast._announcedDamage != null && actor == cast._owner.player() && target == cast._target)
		{
			cast._announced = cast._announced == 0 ? damage : -1;
		}
	}

	/** The number must also come from one direct native damage submission by the exact skill. */
	public static void matchPvpDamageSubmission(Player actor, Creature target, Skill skill, double amount)
	{
		final var impact = SKILL_IMPACT.get();
		final var cast = impact == null ? null : impact.cast();
		if (cast != null && impact.definition() == skill && actor == cast._owner.player() && target == cast._target)
		{
			final int declared = (int) amount;
			cast._submitted = cast._submitted == 0 && declared > 0 && declared == amount ? declared : -1;
		}
	}

	public static SkillImpactScope suspendSkillImpact()
	{
		final var previous = SKILL_IMPACT.get();
		return previous == null ? null : new SkillImpactScope(previous, null);
	}

	public static SkillDamage attributedSkillDamage(Player attacker, PlayerNativeWork.Owner owner, Target target, Skill sourceSkill)
	{
		final var impact = SKILL_IMPACT.get();
		final var damage = impact != null && impact.witness() != null && impact.owner() == owner && impact.definition() == sourceSkill
			? impact.witness().sourceFor(attacker.getObjectId(), owner.epoch(), target, sourceSkill.getId(), sourceSkill.getLevel()) : null;
		final var shot = DIRECT_SHOT.get();
		if (damage == null || shot == null || shot.impact != impact) { return damage; }
		if (++shot.hpWrites != 1 || shot.readMismatch || shot.reads != shot.requiredReads || !shot.current()) { return damage; }
		shot.attributed = true;
		return new SkillDamage(damage.skillId(), damage.skillLevel(), damage.classId(), damage.classIndex(),
			damage.weaponObjectId(), damage.cast(), shot.witness);
	}

	public static int directShotFlags(Item weapon)
	{
		return weapon == null ? 0 : (weapon.isChargedShot(ShotType.SOULSHOTS) ? 1 : 0)
			| (weapon.isChargedShot(ShotType.SPIRITSHOTS) ? 2 : 0)
			| (weapon.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) ? 4 : 0);
	}

	public static DirectShot directShotMode(int flags, boolean magic)
	{
		if (magic) { return (flags & 4) != 0 ? DirectShot.BSS : (flags & 2) != 0 ? DirectShot.SPS : DirectShot.NONE; }
		return (flags & 1) != 0 ? DirectShot.SS : DirectShot.NONE;
	}

	/** The stock instant handler reads these weapon flags before writing HP and clearing the charge. */
	public static DirectShotEffect observeDirectShotEffect(Creature actor, Creature target, Skill skill, AbstractEffect effect)
	{
		final var impact = SKILL_IMPACT.get();
		final var cast = impact == null ? null : impact.cast();
		if (cast == null || cast._shotFactsAtImpact == null || impact.witness() == null
			|| cast._owner.player() != actor || cast._target != target || cast._skill != skill || !cast.currentObservation(true)) { return null; }
		final String handler = effect.getClass().getName();
		final boolean magic = handler.equals("handlers.skill.effects.MagicalDamage") && skill.useSpiritShot() && !skill.useSoulShot();
		final boolean physical = handler.equals("handlers.skill.effects.PhysicalDamage") && skill.isPhysical() && skill.useSoulShot() && !skill.useSpiritShot();
		if (!magic && !physical) { return null; }
		try { return cast._shotFactsAtImpact.getAsBoolean() ? new DirectShotEffect(impact, magic) : null; }
		catch (RuntimeException unavailable) { return null; }
	}

	public static final class DirectShotEffect implements AutoCloseable
	{
		private final NativeSkillImpact impact;
		private final DirectShotEffect previous;
		private final Item weapon;
		private final int flags;
		private final int requiredReads;
		private final ShotWitness witness;
		private int reads;
		private boolean readMismatch;
		private int hpWrites;
		private int notifications;
		private boolean attributed;
		private boolean ordinaryDamage;
		private boolean completed;

		private DirectShotEffect(NativeSkillImpact impact, boolean magic)
		{
			this.impact = impact;
			previous = DIRECT_SHOT.get();
			weapon = impact.owner().player().getActiveWeaponInstance();
			flags = directShotFlags(weapon);
			requiredReads = magic ? 6 : 1;
			witness = new ShotWitness(directShotMode(flags, magic));
			DIRECT_SHOT.set(this);
		}

		private boolean current()
		{
			return !impact.cast()._cancelled && impact.cast().currentObservation(true) && impact.owner().player().getActiveWeaponInstance() == weapon
				&& directShotFlags(weapon) == flags;
		}

		public void completed() { completed = true; }

		@Override public void close()
		{
			if (previous == null) { DIRECT_SHOT.remove(); }
			else { DIRECT_SHOT.set(previous); }
			witness.proven = completed && attributed && hpWrites == 1 && notifications == 1 && ordinaryDamage && current();
			witness.complete = true;
		}
	}

	/** Witness the exact booleans delivered to the supported stock handler before the HP write. */
	public static void observeDirectShotRead(Player actor, Item weapon, ShotType type, boolean charged)
	{
		final var shot = DIRECT_SHOT.get();
		if (shot == null || type == null || shot.hpWrites != 0 || shot.impact != SKILL_IMPACT.get() || shot.impact.owner().player() != actor) { return; }
		final int bit = switch (type)
		{
			case SOULSHOTS -> 1;
			case SPIRITSHOTS -> 2;
			case BLESSED_SPIRITSHOTS -> 4;
			default -> 0;
		};
		if ((shot.requiredReads & bit) == 0) { return; }
		shot.readMismatch |= (shot.reads & bit) != 0 || weapon != shot.weapon || charged != ((shot.flags & bit) != 0);
		shot.reads |= bit;
	}

	/** The same stock effect announces critical status after its HP write. */
	public static void confirmDirectShotDamage(Creature actor, Creature target, Skill skill, boolean critical, boolean periodic)
	{
		final var shot = DIRECT_SHOT.get();
		if (shot == null || shot.impact != SKILL_IMPACT.get()) { return; }
		final var cast = shot.impact.cast();
		if (actor == cast._owner.player() && target == cast._target && skill == cast._skill)
		{
			shot.notifications++;
			shot.ordinaryDamage = shot.attributed && !critical && !periodic && shot.current();
		}
	}

	private static final ThreadLocal<PeriodicTick> PERIODIC_TICK = new ThreadLocal<>();

	private static final class PeriodicTick
	{
		private final ObservedCast _cast;
		private double _hp;
		private int _writes;

		private PeriodicTick(ObservedCast cast) { _cast = cast; }

		private boolean matches(Player actor, Creature target, Skill skill)
		{
			return actor == _cast._owner.player() && target == _cast._target && skill == _cast._skill;
		}
	}

	/** One positive, uncontested HP write from the exact scheduled NPC effect. */
	public static final class ObservedPeriodicDamage
	{
		private final ObservedCast _cast;
		private final BuffInfo _buff;
		private final AbstractEffect _effect;
		private final AtomicBoolean _settled = new AtomicBoolean();

		private ObservedPeriodicDamage(ObservedCast cast, BuffInfo buff, AbstractEffect effect)
		{
			_cast = cast;
			_buff = buff;
			_effect = effect;
		}

		public boolean tick(AbstractEffect effect)
		{
			final boolean ownTick = effect == _effect && !_settled.get();
			if (!ownTick || !current())
			{
				if (ownTick) { _settled.set(true); }
				return effect.onActionTime(_buff.getEffector(), _buff.getEffected(), _buff.getSkill());
			}
			final var previous = PERIODIC_TICK.get();
			final var observed = new PeriodicTick(_cast);
			PERIODIC_TICK.set(observed);
			final boolean keep;
			try { keep = effect.onActionTime(_buff.getEffector(), _buff.getEffected(), _buff.getSkill()); }
			finally
			{
				if (previous == null) { PERIODIC_TICK.remove(); }
				else { PERIODIC_TICK.set(previous); }
			}
			if (observed._writes == 1 && observed._hp > 0 && Double.isFinite(observed._hp)
				&& current() && _settled.compareAndSet(false, true))
			{
				_cast._periodicDamage.accept(observed._hp);
			}
			return keep;
		}

		private boolean current()
		{
			return _buff.isInUse() && !_buff.isRemoved() && _buff.getTime() > 0
				&& _buff.getEffected().getEffectList().contains(_buff) && _cast.currentObservation(true);
		}
	}

	public static ObservedPeriodicDamage capturePeriodicEffect(BuffInfo buff, AbstractEffect effect)
	{
		if (!(buff.getEffected() instanceof Monster) || buff.getEffected().getObjectId() <= 0 || (effect.getEffectType() != EffectType.DMG_OVER_TIME
			&& effect.getEffectType() != EffectType.DMG_OVER_TIME_PERCENT)) { return null; }
		final var impact = SKILL_IMPACT.get();
		final var cast = impact == null ? null : impact.cast();
		return cast != null && cast._periodicDamage != null && cast._spawn > 0 && buff.getEffector() == cast._owner.player()
			&& cast.matches(buff.getEffector().asPlayer().getNativeWorkOwner(), buff.getEffected(), buff.getSkill())
			&& cast.currentObservation(true) ? new ObservedPeriodicDamage(cast, buff, effect) : null;
	}

	public static boolean observingPeriodicDamage(Player actor, Creature target, Skill skill)
	{
		final var tick = PERIODIC_TICK.get();
		return tick != null && tick.matches(actor, target, skill);
	}

	public static void periodicHpWritten(Player actor, Creature target, Skill skill, double hp, boolean measured)
	{
		final var tick = PERIODIC_TICK.get();
		if (tick != null && tick.matches(actor, target, skill))
		{
			tick._writes++;
			tick._hp = measured ? hp : 0;
		}
	}

	public record SleepOutcome(double heldSeconds, int escapeCastMillis)
	{
		public boolean escaped() { return escapeCastMillis > 0; }
	}

	/** One actor-owned observation of the exact installed native Sleep instance. */
	public static final class ObservedSleep
	{
		private final ObservedCast _cast;
		private final BuffInfo _effect;
		private final long _installed = System.nanoTime();

		private ObservedSleep(ObservedCast cast, BuffInfo effect)
		{
			_cast = cast;
			_effect = effect;
		}

		private boolean active()
		{
			return _effect.isInUse() && !_effect.isRemoved() && _effect.getTime() > 0
				&& _effect.getEffected().getEffectList().contains(_effect);
		}

		private SleepOutcome outcome(int escapeCastMillis)
		{
			return new SleepOutcome(Math.max(0, (System.nanoTime() - _installed) / 1_000_000_000.0), escapeCastMillis);
		}
	}

	public static void observeInstalledSleep(BuffInfo info)
	{
		if (!(info.getEffector() instanceof Player actor) || !info.getSkill().isRemovedOnDamage()
			|| !info.getSkill().hasEffectType(EffectType.SLEEP)) { return; }
		final var impact = SKILL_IMPACT.get();
		final var cast = impact == null ? null : impact.cast();
		if (cast == null || cast._sleepOutcome == null || cast._owner.evidence() == null
			|| !cast.matches(actor.getNativeWorkOwner(), info.getEffected(), info.getSkill())
			|| !cast.currentObservation(true) || !info.isInUse() || info.isRemoved() || info.getTime() <= 0
			|| info.getEffects().stream().noneMatch(effect -> effect.getEffectType() == EffectType.SLEEP)) { return; }
		cast._owner.evidence()._observedSleep.set(new ObservedSleep(cast, info));
	}

	public static void observeRemovedSleep(BuffInfo info, Creature wakeSource)
	{
		if (!(info.getEffector() instanceof Player actor)) { return; }
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.evidence() == null) { return; }
		final var observed = owner.evidence()._observedSleep;
		final var sleep = observed.get();
		if (sleep != null && sleep._effect == info && observed.compareAndSet(sleep, null)
			&& wakeSource == actor && sleep._cast.currentObservation(true))
		{
			sleep._cast._sleepOutcome.accept(sleep.outcome(0));
		}
	}

	public static ObservedSleep sleepCoveringEscape(Player actor)
	{
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.evidence() == null) { return null; }
		final var sleep = owner.evidence()._observedSleep.get();
		return sleep != null && sleep._cast.currentObservation(true) && sleep.active()
			&& actor.calculateDistance3D(sleep._effect.getEffected()) <= 800 ? sleep : null;
	}

	/** Own confirmed observation only. Do not discover effects installed by someone else. */
	public static boolean observedOwnSleep(Player actor, Creature target, Skill skill)
	{
		if (!skill.hasEffectType(EffectType.SLEEP)) { return false; }
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.evidence() == null) { return false; }
		final var sleep = owner.evidence()._observedSleep.get();
		return sleep != null && sleep._cast._target == target && sleep._cast._skill == skill
			&& sleep._cast.currentObservation(true) && sleep.active();
	}

	public static void observeSleepEscape(Player actor, ObservedSleep sleep, int escapeCastMillis)
	{
		if (sleep == null || escapeCastMillis <= 0 || actor != sleep._cast._owner.player()
			|| !sleep._cast.currentObservation(false) || !sleep.active()) { return; }
		if (sleep._cast._owner.evidence()._observedSleep.compareAndSet(sleep, null))
		{
			sleep._cast._sleepOutcome.accept(sleep.outcome(escapeCastMillis));
		}
	}

	/** Passive witness of the stock HP-restored packet, fenced by the recipient's native owner. */
	public synchronized void recordRestoredHp(int recipientObjectId, long recipientEpoch, String casterName, int restoredHp, double hpAtReceipt)
	{
		if (!matches(recipientObjectId, recipientEpoch) || casterName == null || casterName.isBlank() || restoredHp <= 0
			|| !Double.isFinite(hpAtReceipt) || hpAtReceipt <= 0) { return; }
		final var previous = _restoredHp;
		if (previous == null || previous.sequence() < Long.MAX_VALUE)
		{
			_restoredHp = new RestoredHpReceipt(previous == null ? 1 : previous.sequence() + 1, casterName, restoredHp, hpAtReceipt);
		}
	}

	public RestoredHpReceipt restoredHpReceipt() { return _restoredHp; }
	public static final int MAX_TARGETS = 16;
	public static final long MAX_PHASE_NANOS = TimeUnit.SECONDS.toNanos(120);
	private static final ThreadLocal<RewardFrame> REWARD_CONTEXT = new ThreadLocal<>();
	private static final ThreadLocal<PickupFrame> PICKUP_CONTEXT = new ThreadLocal<>();
	private static final AtomicReference<ResourceObservation> RESOURCE_OBSERVER = new AtomicReference<>();
	private static final ThreadLocal<CastDebitContext> CAST_DEBIT = new ThreadLocal<>();
	private static final ThreadLocal<OrdinaryMpDebit> ORDINARY_MP_DEBIT = new ThreadLocal<>();
	private static final ThreadLocal<NpcAggroHit> AGGRO_HIT = new ThreadLocal<>();

	private record OrdinaryMpDebit(ObservedCast cast, boolean initial, double amount) { }

	static boolean observesOrdinaryInitialMp()
	{
		final var cast = CAST_DISPATCH.get();
		return cast != null && cast.observesOrdinaryMp();
	}

	static void observeOrdinaryInitialMp(Creature actor, Creature target, Skill skill, double amount, Runnable debit)
	{
		final var cast = CAST_DISPATCH.get();
		if (cast == null || cast._target != target || cast._skill != skill) { debit.run(); return; }
		observeOrdinaryMp(actor, cast, true, amount, debit);
	}

	static void observeOrdinaryImpactMp(Creature actor, MagicUseTask task, double amount, Runnable debit)
	{
		if (!actor.isCurrentNativeMagicUseTask(task) || task.getPhase() != 2) { debit.run(); return; }
		observeOrdinaryMp(actor, task.observedCast(), false, amount, debit);
	}

	private static void observeOrdinaryMp(Creature actor, ObservedCast cast, boolean initial, double amount, Runnable debit)
	{
		if (cast == null || !cast.observesOrdinaryMp() || cast._cancelled || actor != cast._owner.player()
			|| !cast.currentObservation(true) || ORDINARY_MP_DEBIT.get() != null)
		{ debit.run(); return; }
		ORDINARY_MP_DEBIT.set(new OrdinaryMpDebit(cast, initial, amount));
		try { debit.run(); }
		finally { ORDINARY_MP_DEBIT.remove(); }
	}

	public static boolean observesOrdinaryMpWrite() { return ORDINARY_MP_DEBIT.get() != null; }

	public sealed interface ResourceWrite permits ItemDebit, CastMpDebit
	{
		int actorObjectId();
		long actorEpoch();
	}
	public record ItemDebit(int actorObjectId, long actorEpoch, int itemObjectId, int itemId, long before, long after, Target selectedTarget,
		ItemProcessType process, long sequence, long observedNanos) implements ResourceWrite { }
	public record CastMpDebit(int actorObjectId, long actorEpoch, int skillId, int skillLevel, Target target, double before, double after) implements ResourceWrite { }
	private record CastDebitContext(ResourceObservation observer, Player actor, PlayerNativeWork.Owner owner, MagicUseTask task, Target target) { }
	public record NpcAggroSwitch(Target target, int formerAlly, long formerEpoch, long observedNanos)
	{
		public NpcAggroSwitch
		{
			if (!valid(target) || formerAlly <= 0 || formerEpoch <= 0 || formerAlly == target.objectId() || observedNanos <= 0)
			{ throw new IllegalArgumentException("Invalid native NPC aggro transition."); }
		}
	}

	public record NpcAggroCast(int actor, long epoch, int instance, int skillId, int skillLevel, long hitStartedNanos, long paidNanos,
		double mpBefore, double mpAfter, List<NpcAggroSwitch> switches)
	{
		public NpcAggroCast
		{
			switches = List.copyOf(switches);
			if (actor <= 0 || epoch <= 0 || instance < 0 || skillId <= 0 || skillLevel <= 0 || hitStartedNanos <= 0 || paidNanos < hitStartedNanos
				|| !Double.isFinite(mpBefore) || !Double.isFinite(mpAfter) || mpBefore <= mpAfter || mpAfter < 0 || switches.isEmpty() || switches.size() > MAX_TARGETS
				|| switches.stream().map(change -> change.target().objectId()).distinct().count() != switches.size()
				|| switches.stream().anyMatch(change -> change.formerAlly() == actor || change.target().objectId() == actor
					|| change.target().instanceId() != instance || change.observedNanos() < paidNanos))
			{ throw new IllegalArgumentException("Invalid paid native NPC aggro cast."); }
		}
	}

	/** A stock zero-MP cast with an observed NPC AI target write. */
	public record FreeNpcAggroCast(int actor, long epoch, int instance, int skillId, int skillLevel, List<NpcAggroSwitch> switches)
	{
		public FreeNpcAggroCast { switches = List.copyOf(switches); }
	}

	/** One explicit TEST observer. The callback only receives committed scalar writes and must return without blocking. */
	public static ResourceObservation observeResourceWrites(Consumer<ResourceWrite> observation)
	{
		return observeResourceWrites(observation, null);
	}

	public static ResourceObservation observeResourceWrites(Consumer<ResourceWrite> observation, Consumer<NpcAggroCast> aggro)
	{
		return observeResourceWrites(observation, aggro, null);
	}

	public static ResourceObservation observeResourceWrites(Consumer<ResourceWrite> observation, Consumer<NpcAggroCast> aggro,
		Consumer<FreeNpcAggroCast> freeAggro)
	{
		if (!System.getProperty("phantom.learning131.nonce", "").matches("[0-9a-f]{32}")) { throw new IllegalStateException("Missing scoped native resource observation claim."); }
		final var observer = new ResourceObservation(java.util.Objects.requireNonNull(observation), aggro, freeAggro);
		if (!RESOURCE_OBSERVER.compareAndSet(null, observer)) { throw new IllegalStateException("Native resource observer already installed."); }
		return observer;
	}

	public static boolean observesResourceWrites() { return RESOURCE_OBSERVER.get() != null; }

	public static boolean observesNpcAggro()
	{
		final var observer = RESOURCE_OBSERVER.get();
		return observer != null && (observer._aggro != null || observer._freeAggro != null);
	}

	public static final class ResourceObservation implements AutoCloseable
	{
		private record ItemWindow(long writes, long closedNanos) { }

		private final Consumer<ResourceWrite> _observation;
		private final Consumer<NpcAggroCast> _aggro;
		private final Consumer<FreeNpcAggroCast> _freeAggro;
		private final AtomicReference<String> _failure = new AtomicReference<>();
		private final AtomicReference<ItemWindow> _items = new AtomicReference<>(new ItemWindow(0, 0));
		private final long _openedNanos = timestamp();

		private ResourceObservation(Consumer<ResourceWrite> observation, Consumer<NpcAggroCast> aggro, Consumer<FreeNpcAggroCast> freeAggro)
		{
			_observation = observation;
			_aggro = aggro;
			_freeAggro = freeAggro;
		}
		public String failure() { return _failure.get(); }
		public long itemWrites() { return _items.get().writes(); }
		public long openedNanos() { return _openedNanos; }
		public long closedNanos() { return _items.get().closedNanos(); }

		private void itemDebited(int actorObjectId, long actorEpoch, int itemObjectId, int itemId, long before, long after,
			Target selectedTarget, ItemProcessType process)
		{
			for (;;)
			{
				final ItemWindow previous = _items.get();
				if (previous.closedNanos() != 0) { return; }
				if (previous.writes() == Long.MAX_VALUE)
				{
					_failure.compareAndSet(null, "ITEM_DEBIT_SEQUENCE_OVERFLOW");
					return;
				}
				final long sequence = previous.writes() + 1;
				final long observedNanos = timestamp();
				// The closure sees reservations even if their callbacks have yet to return.
				if (_items.compareAndSet(previous, new ItemWindow(sequence, 0)))
				{
					accept(new ItemDebit(actorObjectId, actorEpoch, itemObjectId, itemId, before, after, selectedTarget, process, sequence, observedNanos));
					return;
				}
			}
		}

		private void accept(ResourceWrite write)
		{
			if (RESOURCE_OBSERVER.get() != this || closedNanos() != 0 || failure() != null) { return; }
			try { _observation.accept(write); }
			catch (RuntimeException | Error failure) { _failure.compareAndSet(null, failure.getClass().getName()); }
		}

		private void acceptAggro(NpcAggroHit hit)
		{
			if (RESOURCE_OBSERVER.get() != this || closedNanos() != 0 || failure() != null || hit.switches.isEmpty()) { return; }
			if (_freeAggro != null && !hit.invalid && hit.paid == 0 && hit.zeroCost
				&& hit.player.getStat().getMpInitialConsume(hit.skill) == 0 && hit.player.getStat().getMpConsume(hit.skill) == 0)
			{
				try { _freeAggro.accept(new FreeNpcAggroCast(hit.player.getObjectId(), hit.owner.epoch(), hit.instance, hit.skill.getId(), hit.skill.getLevel(), hit.switches)); }
				catch (RuntimeException | Error failure) { _failure.compareAndSet(null, failure.getClass().getName()); }
				return;
			}
			if (_aggro == null) { return; }
			if (hit.invalid || hit.paid == 0)
			{
				_failure.compareAndSet(null, "NPC_AGGRO_HIT_MP_UNPROVEN");
				return;
			}
			try
			{
				_aggro.accept(new NpcAggroCast(hit.player.getObjectId(), hit.owner.epoch(), hit.instance, hit.skill.getId(), hit.skill.getLevel(),
					hit.started, hit.paid, hit.mpBefore, hit.mpAfter, hit.switches));
			}
			catch (RuntimeException | Error failure) { _failure.compareAndSet(null, failure.getClass().getName()); }
		}

		@Override public void close()
		{
			for (;;)
			{
				final ItemWindow previous = _items.get();
				if (previous.closedNanos() != 0 || _items.compareAndSet(previous, new ItemWindow(previous.writes(), timestamp())))
				{
					RESOURCE_OBSERVER.compareAndSet(this, null);
					return;
				}
			}
		}

		private static long timestamp()
		{
			long nanos;
			do { nanos = System.nanoTime(); } while (nanos == 0);
			return nanos;
		}
	}

	private static final class NpcAggroHit
	{
		final Player player;
		final PlayerNativeWork.Owner owner;
		final Party party;
		final MagicUseTask task;
		final Skill skill;
		final int instance;
		final Map<Monster, Target> targets;
		final boolean zeroCost;
		final long started = ResourceObservation.timestamp();
		final List<NpcAggroSwitch> switches = new ArrayList<>();
		boolean paying, invalid;
		Monster switching;
		NpcAggroSwitch pendingSwitch;
		long paid;
		double mpBefore, mpAfter;

		NpcAggroHit(Player player, PlayerNativeWork.Owner owner, Party party, MagicUseTask task, Skill skill, Map<Monster, Target> targets)
		{
			this.player = player;
			this.owner = owner;
			this.party = party;
			this.task = task;
			this.skill = skill;
			this.targets = targets;
			zeroCost = skill.getMpInitialConsume() == 0 && skill.getMpConsume() == 0 && player.getStat().getMpInitialConsume(skill) == 0
				&& player.getStat().getMpConsume(skill) == 0;
			instance = player.getInstanceId();
		}
	}

	/** Bound to the stock phase-2 task so other MP changes and triggered casts cannot authenticate this action. */
	public static void observeNpcAggroHit(Creature actor, MagicUseTask task, Runnable nativeHit)
	{
		final var observer = RESOURCE_OBSERVER.get();
		final var skill = task.getSkill();
		final Player player = actor.asPlayer();
		final var owner = player == null ? null : player.getNativeWorkOwner();
		final var party = player == null ? null : player.getParty();
		if (observer == null || observer._aggro == null && observer._freeAggro == null || AGGRO_HIT.get() != null || !owned(player, owner) || player.isAlikeDead() || party == null
			|| task.getPhase() != 2 || !actor.isCurrentNativeMagicUseTask(task) || skill == null || !skill.hasEffectType(EffectType.AGGRESSION)
			|| player.getKnownSkill(skill.getId()) != skill)
		{
			nativeHit.run();
			return;
		}
		final var targets = task.observeTargets(MAX_TARGETS, () -> actor.isCurrentNativeMagicUseTask(task));
		if (targets.status() != MagicUseTask.TargetStatus.READY)
		{
			nativeHit.run();
			return;
		}
		final var exact = new LinkedHashMap<Monster, Target>();
		for (WorldObject target : targets.targets())
		{
			if (!(target instanceof Monster monster) || monster.getInstanceId() != player.getInstanceId() || !monster.isSpawned()
				|| World.getInstance().findObject(target.getObjectId()) != monster)
			{
				nativeHit.run();
				return;
			}
			final Target generation = monster.getNativeEvidenceTarget();
			if (!valid(generation) || exact.putIfAbsent(monster, generation) != null)
			{
				nativeHit.run();
				return;
			}
		}
		final var hit = new NpcAggroHit(player, owner, party, task, skill, exact);
		AGGRO_HIT.set(hit);
		try { nativeHit.run(); }
		finally
		{
			AGGRO_HIT.remove();
			observer.acceptAggro(hit);
		}
	}

	/** Observe only GetAgro's stock NPC attack-target change, not clan assistance or a request to change intention. */
	public static void observeNpcAggroSwitch(Creature effector, Creature recipient, Skill skill, Runnable nativeSwitch)
	{
		final var hit = AGGRO_HIT.get();
		if (hit == null || hit.switching != null || hit.player != effector || hit.skill != skill || !(recipient instanceof Monster monster)
			|| !hit.targets.containsKey(monster) || !monster.hasAI() || monster.getAI().getIntention() != Intention.ATTACK)
		{
			nativeSwitch.run();
			return;
		}
		hit.switching = monster;
		final var ai = monster.getAI();
		try
		{
			nativeSwitch.run();
			if (hit.pendingSwitch != null && monster.hasAI() && monster.getAI() == ai && ai.getIntention() == Intention.ATTACK
				&& ai.getAttackTarget() == hit.player && hit.pendingSwitch.target().equals(monster.getNativeEvidenceTarget()))
			{
				hit.switches.add(hit.pendingSwitch);
			}
		}
		finally
		{
			hit.pendingSwitch = null;
			hit.switching = null;
		}
	}

	public static boolean expectsNpcAttackTarget(Creature recipient, Creature newTarget)
	{
		final var hit = AGGRO_HIT.get();
		return hit != null && hit.switching == recipient && hit.player == newTarget;
	}

	/** Called only by the actual NPC AI target setter in the synchronous GetAgro scope. */
	public static void npcAttackTargetWritten(Creature recipient, Creature before, Creature after)
	{
		final var hit = AGGRO_HIT.get();
		if (hit == null || hit.switching != recipient || hit.player != after) { return; }
		final Monster monster = hit.switching;
		final Player ally = before == null ? null : before.asPlayer();
		final var owner = ally == null ? null : ally.getNativeWorkOwner();
		if (ally == hit.player || !owned(ally, owner) || ally.isAlikeDead() || hit.player.isAlikeDead()
			|| ally.getParty() != hit.party || hit.player.getParty() != hit.party
			|| ally.getInstanceId() != hit.instance || World.getInstance().findObject(ally.getObjectId()) != ally
			|| !owned(hit.player, hit.owner) || !hit.player.isCurrentNativeMagicUseTask(hit.task) || monster.isAlikeDead()
			|| World.getInstance().findObject(monster.getObjectId()) != monster)
		{ return; }
		final Target target = hit.targets.get(monster);
		if (!target.equals(monster.getNativeEvidenceTarget()) || hit.pendingSwitch != null || hit.switches.size() >= MAX_TARGETS)
		{
			hit.invalid = true;
			return;
		}
		hit.pendingSwitch = new NpcAggroSwitch(target, ally.getObjectId(), owner.epoch(), ResourceObservation.timestamp());
	}

	private static boolean owned(Player player, PlayerNativeWork.Owner owner)
	{
		return owner != null && owner.player() == player && owner == player.getNativeWorkOwner() && owner.isCurrent() && owner.evidence() != null
			&& owner.evidence().matches(player.getObjectId(), owner.epoch());
	}

	/** Only the stock hit-consumption call opens this context; general MP writers cannot attribute a cast. */
	public static void observeOffensiveCastDebit(Creature actor, MagicUseTask task, Runnable debit)
	{
		final var aggro = AGGRO_HIT.get();
		if (aggro != null && aggro.task == task && aggro.player == actor)
		{
			aggro.paying = true;
			try { observeStockCastDebit(actor, task, debit); }
			finally { aggro.paying = false; }
			return;
		}
		observeStockCastDebit(actor, task, debit);
	}

	private static void observeStockCastDebit(Creature actor, MagicUseTask task, Runnable debit)
	{
		final var observer = RESOURCE_OBSERVER.get();
		final Player player = actor.asPlayer();
		final var owner = player == null ? null : player.getNativeWorkOwner();
		final var selected = task.getTargets();
		final var skill = task.getSkill();
		if (observer == null || CAST_DEBIT.get() != null || owner == null || owner.player() != player || !owner.isCurrent()
			|| owner.evidence() == null || !owner.evidence().matches(player.getObjectId(), owner.epoch()) || !actor.isCurrentNativeMagicUseTask(task)
			|| task.getPhase() != 2 || skill == null || !skill.isDamage() || player.getKnownSkill(skill.getId()) != skill
			|| selected == null || selected.size() != 1 || !(selected.getFirst() instanceof Monster target) || player.getTarget() != target || target.getInstanceId() != player.getInstanceId())
		{
			debit.run();
			return;
		}
		CAST_DEBIT.set(new CastDebitContext(observer, player, owner, task, target.getNativeEvidenceTarget()));
		try { debit.run(); }
		finally { CAST_DEBIT.remove(); }
	}

	/** Called by the actual MP writer under its existing lock. */
	public static void castMpWritten(Creature actor, double before, double after, boolean regeneration)
	{
		final var ordinary = ORDINARY_MP_DEBIT.get();
		if (ordinary != null && !regeneration && ordinary.cast()._owner.player() == actor)
		{
			final var identity = ordinary.cast()._identity;
			final boolean matches = after >= 0 && Math.abs(before - after - ordinary.amount()) < 1e-8;
			if (ordinary.initial()) { identity._initialMp = matches && identity._initialMp == 0 ? ordinary.amount() : Double.NaN; }
			else { identity._impactMp = matches && identity._impactMp == 0 ? ordinary.amount() : Double.NaN; }
		}
		final var aggro = AGGRO_HIT.get();
		if (aggro != null && aggro.paying && aggro.player == actor && !regeneration)
		{
			if (aggro.paid != 0 || !Double.isFinite(before) || !Double.isFinite(after) || before <= after || after < 0) { aggro.invalid = true; }
			else
			{
				aggro.paid = ResourceObservation.timestamp();
				aggro.mpBefore = before;
				aggro.mpAfter = after;
			}
		}
		final var context = CAST_DEBIT.get();
		if (context == null || regeneration || context.actor() != actor || context.actor().getNativeWorkOwner() != context.owner() || !context.owner().isCurrent()
			|| !valid(context.target()) || !Double.isFinite(before) || !Double.isFinite(after) || before <= after || after < 0) { return; }
		final var skill = context.task().getSkill();
		context.observer().accept(new CastMpDebit(actor.getObjectId(), context.owner().epoch(), skill.getId(), skill.getLevel(), context.target(), before, after));
	}
	// TEST-only observer of existing successful writers; it never selects or changes a recipient.
	private static volatile java.util.function.BiConsumer<String, long[]> _pickupObserver;
	private static volatile String _pickupObserverFailure = "";
	// TEST-only scalar witness of the existing successful native Heal HP writer.
	private static volatile java.util.function.BiConsumer<String, long[]> _healObserver;
	private static volatile String _healObserverFailure = "";
	public static boolean observesHeal() { return _healObserver != null; }
	public static void nativeHealWritten(Creature caster, Creature recipient, org.l2jmobius.gameserver.model.skill.Skill skill, double beforeHp, double afterHp)
	{
		if (_healObserver == null) { return; }
		try
		{
			if (caster == null || recipient == null || caster == recipient || !caster.isPlayer() || !recipient.isPlayer() || skill == null) { return; }
			final Player actor = caster.asPlayer(), target = recipient.asPlayer();
			final var owner = actor.getNativeWorkOwner(); final var targetOwner = target.getNativeWorkOwner();
			if (owner == null || targetOwner == null || !owner.isCurrent() || !targetOwner.isCurrent() || owner.player() != actor || targetOwner.player() != target || owner.evidence() == null || actor.getKnownSkill(skill.getId()) != skill) { return; }
			owner.evidence().healed(actor.getObjectId(), owner.epoch(), target.getObjectId(), targetOwner.epoch(), skill.getId(), skill.getLevel(), beforeHp, afterHp, actor.getCurrentMp(), actor.getSkillRemainingReuseTime(skill.getReuseHashCode()));
		}
		catch (Throwable unavailable) { _healObserverFailure = unavailable.getClass().getName(); }
	}
	/** Values come only from the locked before/after snapshot around the successful native Heal writer. */
	public void healed(int actorObjectId, long actorEpoch, int targetObjectId, long targetEpoch, int skillId, int skillLevel, double beforeHp, double afterHp, double casterMp, long reuseMillis)
	{
		final var observer = _healObserver;
		if (observer == null || !matches(actorObjectId, actorEpoch) || targetObjectId <= 0 || targetObjectId == actorObjectId || targetEpoch <= 0 || skillId <= 0 || skillLevel <= 0 || !Double.isFinite(beforeHp) || !Double.isFinite(afterHp) || !Double.isFinite(casterMp) || beforeHp < 0 || afterHp <= beforeHp || casterMp < 0) { return; }
		try { observer.accept("HEAL", new long[] { actorObjectId, actorEpoch, targetObjectId, targetEpoch, skillId, skillLevel, Double.doubleToRawLongBits(beforeHp), Double.doubleToRawLongBits(afterHp), Double.doubleToRawLongBits(casterMp), reuseMillis }); }
		catch (Throwable unavailable) { _healObserverFailure = unavailable.getClass().getName(); }
	}
	/** Historical consumption observer without a scoped inventory classification. */
	public void consumed(int actorObjectId, long actorEpoch, int itemObjectId, int itemId, long before, long after)
	{
		consumed(actorObjectId, actorEpoch, itemObjectId, itemId, before, after, null, null);
	}

	/** Called under the item's native count lock, after a successful owned decrement. */
	public void consumed(int actorObjectId, long actorEpoch, int itemObjectId, int itemId, long before, long after, ItemProcessType process, ItemLocation location)
	{
		final var resources = personalInventory(location) ? RESOURCE_OBSERVER.get() : null;
		final var observer = _pickupObserver;
		if (resources == null && observer == null) { return; }
		if (!matches(actorObjectId, actorEpoch) || itemObjectId <= 0 || itemId <= 0 || before <= after || after < 0) { return; }
		if (resources != null) { resources.itemDebited(actorObjectId, actorEpoch, itemObjectId, itemId, before, after, _selected, process); }
		if (observer == null) { return; }
		try { observer.accept("CONSUME", new long[] { _objectId, itemObjectId, itemId, before, _objectId, before - after, after, _epoch }); }
		catch (Throwable unavailable) { _pickupObserverFailure = unavailable.getClass().getName(); }
	}

	/** Complete stack destruction is part of the scoped resource ledger only. */
	public void itemDestroyed(int actorObjectId, long actorEpoch, int itemObjectId, int itemId, long before, ItemProcessType process, ItemLocation location)
	{
		final var resources = personalInventory(location) ? RESOURCE_OBSERVER.get() : null;
		if (resources != null && matches(actorObjectId, actorEpoch) && itemObjectId > 0 && itemId > 0 && before > 0)
		{
			resources.itemDebited(actorObjectId, actorEpoch, itemObjectId, itemId, before, 0, _selected, process);
		}
	}

	private static boolean personalInventory(ItemLocation location)
	{
		return location == ItemLocation.INVENTORY || location == ItemLocation.PAPERDOLL;
	}

	public record PickupReceipt(int sourceObjectId, int itemId, long count, long actorCount, long sequence, boolean nativeConsumed) { }
	private final Map<Integer, PickupReceipt> _pickups = new LinkedHashMap<>();
	private long _pickupSequence;
	private final Map<Integer, Long> _sweeps = new LinkedHashMap<>();
	private long _sweepSequence;
	private static final class PickupFrame
	{
		final PlayerNativeEvidence sink;
		final int sourceObjectId, itemId;
		final long maximum;
		long count, actorCount;
		boolean nativeConsumed;
		PickupFrame(PlayerNativeEvidence sink, int sourceObjectId, int itemId, long maximum)
		{
			this.sink = sink; this.sourceObjectId = sourceObjectId; this.itemId = itemId; this.maximum = maximum;
		}
	}

	/** Synchronous native pickup/party distribution only; no actor references or delayed authority escape this frame. */
	public static void withPickupSource(PlayerNativeEvidence sink, int sourceObjectId, int itemId, long count, Runnable action)
	{
		if (sink == null || sourceObjectId <= 0 || itemId <= 0 || count <= 0) { action.run(); return; }
		final PickupFrame previous = PICKUP_CONTEXT.get();
		final PickupFrame frame = new PickupFrame(sink, sourceObjectId, itemId, count);
		PICKUP_CONTEXT.set(frame);
		observePickup("START", frame, 0, 0);
		try { action.run(); }
		finally
		{
			if (previous == null) { PICKUP_CONTEXT.remove(); } else { PICKUP_CONTEXT.set(previous); }
			if (frame.count > 0) { sink.publishPickup(frame); }
			observePickup("END", frame, 0, 0);
		}
	}

	public static boolean capturesPickup(int itemId)
	{
		final var frame = PICKUP_CONTEXT.get();
		return frame != null && frame.itemId == itemId && frame.count < frame.maximum;
	}

	/** Called after the actual inventory writer, including ordinary real-party recipients. */
	public static void pickupGain(int recipientObjectId, int itemId, long actualGain)
	{
		final var frame = PICKUP_CONTEXT.get();
		if (frame == null || frame.itemId != itemId || actualGain <= 0) { return; }
		final long gain = Math.min(actualGain, frame.maximum - frame.count);
		frame.count += gain;
		if (recipientObjectId == frame.sink._objectId) { frame.actorCount += gain; }
		observePickup("GAIN", frame, recipientObjectId, actualGain);
	}

	private static void observePickup(String stage, PickupFrame frame, int recipient, long actualGain)
	{
		final var observer = _pickupObserver;
		if (observer == null) { return; }
		try { observer.accept(stage, new long[] { frame.sink._objectId, frame.sourceObjectId, frame.itemId, frame.maximum, recipient, actualGain, frame.count, frame.nativeConsumed ? 1 : 0 }); }
		catch (Throwable unavailable) { _pickupObserverFailure = unavailable.getClass().getName(); }
	}

	/** Called only after the exact stock immediate-effect item was picked and destroyed. No inventory credit. */
	public static void pickupConsumed(int sourceObjectId, int itemId, long count)
	{
		final var frame = PICKUP_CONTEXT.get();
		if (frame == null || frame.sourceObjectId != sourceObjectId || frame.itemId != itemId || frame.maximum != count || frame.count != 0) { return; }
		frame.count = count; frame.nativeConsumed = true;
	}

	private synchronized void publishPickup(PickupFrame frame)
	{
		if (_overflow) { return; }
		_pickupSequence = add(_pickupSequence, 1);
		if (_overflow) { return; }
		_pickups.put(frame.sourceObjectId, new PickupReceipt(frame.sourceObjectId, frame.itemId, frame.count, frame.actorCount, _pickupSequence, frame.nativeConsumed));
		if (_pickups.size() > 32) { final var oldest = _pickups.keySet().iterator(); oldest.next(); oldest.remove(); }
	}

	public synchronized long pickupSequence() { return _pickupSequence; }
	public synchronized PickupReceipt pickupReceipt(int sourceObjectId) { return _pickups.get(sourceObjectId); }
	public synchronized void swept(int sourceObjectId)
	{
		if (_overflow || sourceObjectId <= 0) { return; }
		_sweepSequence = add(_sweepSequence, 1);
		if (_overflow) { return; }
		_sweeps.put(sourceObjectId, _sweepSequence);
		if (_sweeps.size() > 32) { final var oldest = _sweeps.keySet().iterator(); oldest.next(); oldest.remove(); }
	}
	public synchronized long sweepSequence(int sourceObjectId) { return _sweeps.getOrDefault(sourceObjectId, 0L); }
	private final int _objectId;
	private final long _epoch;
	private final Map<Target, TargetState> _targets = new LinkedHashMap<>();
	private volatile Target _selected;
	private boolean _overflow;
	private UnprovenReason _firstUnprovenReason = UnprovenReason.NONE;
	private long _firstUnprovenNanos;
	private long _observedNanos;
	private long _sequence;
	private long _damageSequence;
	private long _killSequence;
	private long _rewardSequence;
	private Target _lastRewardTarget, _lastKillTarget, _lastSettledTarget;
	private long _lastSettledRewardSequence;
	private long _targetSequence;
	private long _farmCycleSequence;
	private long _expGained;
	private long _spGained;
	private long _lootSequence;
	private long _lootCount;
	private long _lastProgressNanos;
	private long _usefulProgressNanos;
	private Phase _phase = Phase.NONE;
	private long _phaseSinceNanos;
	private long _phaseDeadlineNanos;
	private boolean _nativeEpisodesRetired;
	private long _regenSinceNanos;
	private boolean _regenPositionObserved;
	private int _regenX, _regenY, _regenZ;
	private CombatEpisode _combatEpisode;
	/** Scalar token; its retired identity is retained by already captured work, never by an unbounded history. */
	public static final class CombatEpisode
	{
		private final long _since;
		private int _pending;
		private boolean _published;
		private boolean _retired;
		private CombatEpisode(long since) { _since = since; }
	}

	public PlayerNativeEvidence(int objectId, long epoch)
	{
		if ((objectId <= 0) || (epoch < 0)) { throw new IllegalArgumentException("NATIVE_EVIDENCE_IDENTITY"); }
		_objectId = objectId;
		_epoch = epoch;
		_observedNanos = epoch;
	}

	public boolean matches(int objectId, long epoch) { return (_objectId == objectId) && (_epoch == epoch); }
	public synchronized void markUnproven() { invalidate(UnprovenReason.OWNER_FAILURE, System.nanoTime()); }
	private void invalidate(UnprovenReason reason, long now)
	{
		if (!_overflow) { _firstUnprovenReason = reason; _firstUnprovenNanos = now; }
		_overflow = true;
	}

	// Capture live time under this monitor so concurrent writers cannot publish reversed timestamps.
	public synchronized void damage(Target target, double actualHpDelta) { damage(target, actualHpDelta, System.nanoTime()); }
	public synchronized void damage(Target target, double actualHpDelta, SkillDamage skill) { damage(target, actualHpDelta, skill, System.nanoTime()); }
	public synchronized void reward(Target target, long actualExp, long actualSp) { reward(target, actualExp, actualSp, System.nanoTime()); }
	public synchronized void killed(Target target) { killed(target, System.nanoTime()); }
	public synchronized void selected(Target target) { selected(target, System.nanoTime()); }
	public synchronized void loot(int itemObjectId, int itemId, long count) { loot(itemObjectId, itemId, count, System.nanoTime()); }
	public synchronized Snapshot snapshot() { return snapshot(System.nanoTime()); }

	public synchronized void damage(Target target, double actualHpDelta, long now)
	{
		damage(target, actualHpDelta, null, now);
	}

	public synchronized void damage(Target target, double actualHpDelta, SkillDamage skill, long now)
	{
		if (!Double.isFinite(actualHpDelta)) { invalidate(UnprovenReason.INVALID_VALUE, now); return; }
		if (_overflow || (actualHpDelta <= 0) || !observe(now)) { return; }
		final TargetState state = target(target);
		if (state == null) { return; }
		// A real positive offensive HP write completes the rest gap, even while new
		// casts keep MP below maximum. Repeated regeneration alone never renews it.
		retireRegeneration();
		state._damaged = true;
		completeCycle(target, state);
		_damageSequence = add(_damageSequence, 1);
		if (!_overflow) { _lastDamage = new DamageReceipt(_objectId, _epoch, target, _damageSequence, now, actualHpDelta, skill); }
		event(now, true);
	}

	public synchronized void reward(Target target, long actualExp, long actualSp, long now)
	{
		if ((actualExp < 0) || (actualSp < 0)) { invalidate(UnprovenReason.INVALID_VALUE, now); return; }
		if (_overflow || ((actualExp == 0) && (actualSp == 0)) || !observe(now)) { return; }
		final TargetState state = target(target);
		if (state == null) { return; }
		state._exp |= actualExp > 0;
		state._sp |= actualSp > 0;
		completeCycle(target, state);
		_expGained = add(_expGained, actualExp);
		_spGained = add(_spGained, actualSp);
		_rewardSequence = add(_rewardSequence, 1);
		if (!_overflow) { _lastRewardTarget = target; }
		event(now, state._damaged);
	}

	public synchronized void killed(Target target, long now)
	{
		if (_overflow || !observe(now)) { return; }
		final TargetState state = target(target);
		if ((state == null) || state._killed) { return; }
		state._killed = true;
		completeCycle(target, state);
		_killSequence = add(_killSequence, 1);
		if (!_overflow) { _lastKillTarget = target; }
		event(now, state._damaged);
	}

	/** Actual NPC death reached under its frozen reward boundary; only proven own HP damage qualifies. */
	public synchronized void killedIfDamaged(Target target)
	{
		final TargetState state = _targets.get(target);
		if ((state != null) && state._damaged) { killed(target); }
	}

	/** Actual dead-NPC reward boundary has finished every original award writer.
	 * Zero-SP or zero-award settlement is terminal truth, never an attributed farm cycle. */
	public synchronized void rewardSettled(Target target)
	{
		rewardSettled(target, true);
	}

	/** Frozen native positive-damage/last-attacker truth, never inferred from delayed sensor ordering. */
	public synchronized void rewardSettled(Target target, boolean contributing)
	{
		if (_overflow) { return; }
		// Early next-target selection can retire a completed cycle before the native
		// reward writer closes. Preserve only its exact latest award receipt, never a new cycle.
		if (valid(target) && _rewardSequence > 0 && target.equals(_lastRewardTarget))
		{
			_lastSettledTarget = target;
			_lastSettledRewardSequence = _rewardSequence;
		}
		final TargetState state = _targets.get(target);
		if (state == null) { return; }
		if (!contributing && !state._damaged)
		{
			// A pure Party recipient has no own pending damage/kill cycle or next hostile selection.
			// Keep actual EXP/SP totals, but free this terminal receipt without fabricating a farm cycle.
			_targets.remove(target);
			return;
		}
		state._rewardSettled = true;
		completeCycle(target, state);
	}

	public synchronized void selected(Target target, long now)
	{
		// Clearing/self/rejected targets are filtered by the native bridge and cannot erase a pending cycle.
		if (target == null) { return; }
		if (_overflow) { return; }
		if (!valid(target)) { invalidate(UnprovenReason.INVALID_TARGET, now); return; }
		if (target.equals(_selected) || !observe(now)) { return; }
		final TargetState previous = _targets.get(_selected);
		if (previous != null) { previous._nextSelected = true; completeCycle(_selected, previous); }
		// A successful native selection of a newer incarnation proves the older body has retired.
		// Undamaged older incarnations cannot complete an own farm cycle; retain every damaged
		// pending target so delayed death/reward ordering and the existing cap remain guarded.
		_targets.entrySet().removeIf(entry -> !entry.getValue()._damaged && (entry.getKey().objectId() == target.objectId()) && (entry.getKey().instanceId() == target.instanceId()) && (entry.getKey().spawnGeneration() < target.spawnGeneration()));
		if (target(target) == null) { return; }
		_selected = target;
		_targetSequence = add(_targetSequence, 1);
		event(now, false);
	}

	public synchronized void loot(int itemObjectId, int itemId, long count, long now)
	{
		if (_overflow || (count <= 0)) { return; }
		if ((itemObjectId <= 0) || (itemId <= 0)) { invalidate(UnprovenReason.INVALID_VALUE, now); return; }
		if (!observe(now)) { return; }
		_lootCount = add(_lootCount, count);
		_lootSequence = add(_lootSequence, 1);
		event(now, true);
	}

	public synchronized void phase(Phase phase, long sinceNanos, long deadlineNanos)
	{
		if (phase == null) { invalidate(UnprovenReason.INVALID_PHASE, _observedNanos); return; }
		if (_nativeEpisodesRetired && (phase != Phase.NONE)) { return; }
		if (phase == Phase.NONE)
		{
			if ((sinceNanos != 0) || (deadlineNanos != 0)) { invalidate(UnprovenReason.INVALID_PHASE, _observedNanos); return; }
			_phase = phase;
			_phaseSinceNanos = 0;
			_phaseDeadlineNanos = 0;
			return;
		}
		if ((sinceNanos < _epoch) || (deadlineNanos <= sinceNanos) || ((deadlineNanos - sinceNanos) > MAX_PHASE_NANOS)) { invalidate(UnprovenReason.INVALID_PHASE, _observedNanos); return; }
		if (_phase == phase)
		{
			// Only this episode may shorten its bound; retries or replacements cannot renew it.
			if (_phaseSinceNanos != sinceNanos) { return; }
			_phaseDeadlineNanos = Math.min(_phaseDeadlineNanos, deadlineNanos);
			return;
		}
		if (phasePriority(phase) < phasePriority(_phase)) { return; }
		_phase = phase;
		_phaseSinceNanos = sinceNanos;
		_phaseDeadlineNanos = deadlineNanos;
	}

	/** A stale producer can clear only the exact episode it published. */
	public synchronized boolean clearPhase(Phase expected, long sinceNanos)
	{
		if ((expected == null) || (expected == Phase.NONE) || (_phase != expected) || (_phaseSinceNanos != sinceNanos)) { return false; }
		_phase = Phase.NONE;
		_phaseSinceNanos = 0;
		_phaseDeadlineNanos = 0;
		return true;
	}

	/** Called at the original tagged HP/MP assignment; full generic healing can retire but cannot begin this gap. */
	public synchronized void nativeRegeneration(double hpGain, double mpGain, boolean full, boolean dead)
	{
		nativeRegenerationObserved(hpGain, mpGain, full, dead, true);
	}

	/** Only observed displacement during native movement ends passive rest; a stuck MOVE_TO flag cannot renew it. */
	public synchronized void nativeRegeneration(double hpGain, double mpGain, boolean full, boolean dead, boolean moving, int x, int y, int z)
	{
		final boolean advanced = _regenPositionObserved && moving && (x != _regenX || y != _regenY || z != _regenZ);
		_regenPositionObserved = true;
		_regenX = x; _regenY = y; _regenZ = z;
		nativeRegenerationObserved(hpGain, mpGain, full, dead, !advanced);
	}

	private void nativeRegenerationObserved(double hpGain, double mpGain, boolean full, boolean dead, boolean passive)
	{
		if (_nativeEpisodesRetired) { return; }
		if (dead || full) { retireRegeneration(); return; }
		if (!Double.isFinite(hpGain) || !Double.isFinite(mpGain)) { invalidate(UnprovenReason.INVALID_VALUE, System.nanoTime()); return; }
		if ((hpGain <= 0) && (mpGain <= 0)) { return; }
		if (!passive) { retireRegeneration(); return; }
		final long now = System.nanoTime();
		if (_regenSinceNanos == 0) { _regenSinceNanos = now; }
		publishBounded(Phase.REGEN, _regenSinceNanos);
	}

	/** Cancellation hides active attribution without granting another horizon for the same unfinished deficit. */
	public synchronized void pauseRegeneration(boolean full, boolean dead)
	{
		if (full || dead) { retireRegeneration(); }
		else if (_regenSinceNanos != 0) { clearPhase(Phase.REGEN, _regenSinceNanos); }
	}
	private void retireRegeneration()
	{
		if (_regenSinceNanos != 0) { checkLiveHorizon(_regenSinceNanos); clearPhase(Phase.REGEN, _regenSinceNanos); _regenSinceNanos = 0; }
	}

	/** Reserve observation before native publication. Rejected and running-cancelled work follow the real ticket lifecycle. */
	public synchronized CombatEpisode reserveCombat(CombatEpisode inherited)
	{
		if (_nativeEpisodesRetired || ((inherited != null) && ((inherited != _combatEpisode) || inherited._retired))) { return null; }
		if (_combatEpisode == null) { _combatEpisode = new CombatEpisode(System.nanoTime()); }
		if (_combatEpisode._pending >= 1024) { invalidate(UnprovenReason.COMBAT_ACCOUNTING, System.nanoTime()); return null; }
		_combatEpisode._pending++;
		return _combatEpisode;
	}
	public synchronized void combatDamage(CombatEpisode episode, double actualHpDelta)
	{
		if (_nativeEpisodesRetired || (episode == null) || (episode != _combatEpisode) || episode._retired || (episode._pending == 0) || !(actualHpDelta > 0) || !Double.isFinite(actualHpDelta)) { return; }
		episode._published = true;
		publishBounded(Phase.COMBAT, episode._since);
	}
	public synchronized void completeCombat(CombatEpisode episode, boolean passive)
	{
		if ((episode == null) || episode._retired || (episode != _combatEpisode)) { return; }
		if (episode._pending <= 0) { invalidate(UnprovenReason.COMBAT_ACCOUNTING, System.nanoTime()); return; }
		episode._pending--;
		if ((episode._pending == 0) && (!episode._published || passive)) { retireCombat(episode); }
	}
	public synchronized CombatEpisode currentCombatEpisode() { return _combatEpisode; }
	public synchronized void passiveCombat(CombatEpisode expected)
	{
		if ((expected != null) && (_combatEpisode == expected) && (expected._pending == 0)) { retireCombat(expected); }
	}
	private void retireCombat(CombatEpisode episode)
	{
		if (episode._published) { checkLiveHorizon(episode._since); }
		episode._retired = true;
		clearPhase(Phase.COMBAT, episode._since);
		if (_combatEpisode == episode) { _combatEpisode = null; }
	}
	private void publishBounded(Phase phase, long since)
	{
		if ((since < _epoch) || (since > Long.MAX_VALUE - MAX_PHASE_NANOS)) { invalidate(UnprovenReason.INVALID_PHASE, System.nanoTime()); return; }
		checkLiveHorizon(since);
		phase(phase, since, since + MAX_PHASE_NANOS);
	}
	private void checkLiveHorizon(long since)
	{
		if ((since < _epoch) || (since > Long.MAX_VALUE - MAX_PHASE_NANOS) || (since + MAX_PHASE_NANOS <= System.nanoTime())) { invalidate(UnprovenReason.PHASE_DEADLINE, System.nanoTime()); }
	}
	/** Successful permanent native drain only. Sticky UNPROVEN and useful counters are never reset. */
	public synchronized void retireNativeEpisodes()
	{
		if ((_phase != Phase.NONE) && (_phaseDeadlineNanos <= System.nanoTime())) { invalidate(UnprovenReason.PHASE_DEADLINE, System.nanoTime()); }
		_nativeEpisodesRetired = true;
		retireRegeneration();
		if (_combatEpisode != null) { retireCombat(_combatEpisode); }
		_phase = Phase.NONE; _phaseSinceNanos = 0; _phaseDeadlineNanos = 0;
	}

	private static int phasePriority(Phase phase)
	{
		return switch (phase)
		{
			case NONE -> 0;
			case REGEN -> 1;
			case ROUTE -> 2;
			case COMBAT -> 3;
			case DEATH_RECOVERY -> 4;
		};
	}

	/** Bounded source receipts; reading never awards credit or creates an own farm cycle. */
	public synchronized TargetReceipts targetReceipts()
	{
		return new TargetReceipts(_rewardSequence, _lastRewardTarget, _killSequence, _lastKillTarget, _lastSettledRewardSequence, _lastSettledTarget);
	}

	public synchronized Target selectedTarget() { return _selected; }

	public synchronized Snapshot snapshot(long sampleNanos)
	{
		observe(sampleNanos);
		if ((_regenSinceNanos != 0) && ((_regenSinceNanos > Long.MAX_VALUE - MAX_PHASE_NANOS) || (_regenSinceNanos + MAX_PHASE_NANOS <= _observedNanos))) { invalidate(UnprovenReason.PHASE_DEADLINE, _observedNanos); }
		if ((_combatEpisode != null) && _combatEpisode._published && ((_combatEpisode._since > Long.MAX_VALUE - MAX_PHASE_NANOS) || (_combatEpisode._since + MAX_PHASE_NANOS <= _observedNanos))) { invalidate(UnprovenReason.PHASE_DEADLINE, _observedNanos); }
		if ((_phase != Phase.NONE) && ((_phaseSinceNanos > _observedNanos) || (_phaseDeadlineNanos <= _observedNanos))) { invalidate(UnprovenReason.PHASE_DEADLINE, _observedNanos); }
		return currentSnapshot();
	}

	/** Read committed observations without advancing the native evidence clock. */
	public synchronized Snapshot currentSnapshot()
	{
		return new Snapshot(_objectId, _epoch, _observedNanos, _overflow, _sequence, _damageSequence, _killSequence, _rewardSequence, _targetSequence, _farmCycleSequence, _expGained, _spGained, _lootSequence, _lastProgressNanos, _phase, _phaseSinceNanos, _phaseDeadlineNanos, _usefulProgressNanos, _lootCount, _targets.size(), _firstUnprovenReason, _firstUnprovenNanos);
	}

	private boolean observe(long now)
	{
		if ((now < _epoch) || (now < _observedNanos)) { invalidate(UnprovenReason.TIME_REGRESSION, now); return false; }
		_observedNanos = now;
		return true;
	}

	private static boolean valid(Target target)
	{
		return (target != null) && (target.objectId() > 0) && (target.instanceId() >= 0) && (target.spawnGeneration() > 0);
	}

	private TargetState target(Target target)
	{
		if (!valid(target)) { invalidate(UnprovenReason.INVALID_TARGET, _observedNanos); return null; }
		final TargetState existing = _targets.get(target);
		if (existing != null) { return existing; }
		if (_targets.size() >= MAX_TARGETS) { invalidate(UnprovenReason.TARGET_CAP, _observedNanos); return null; }
		final var state = new TargetState();
		_targets.put(target, state);
		return state;
	}

	private long add(long value, long delta)
	{
		if (delta > (Long.MAX_VALUE - value)) { invalidate(UnprovenReason.COUNTER_OVERFLOW, _observedNanos); return Long.MAX_VALUE; }
		return value + delta;
	}

	private void event(long now, boolean useful)
	{
		_sequence = add(_sequence, 1);
		_lastProgressNanos = now;
		if (useful) { _usefulProgressNanos = now; }
	}

	private static final class TargetState
	{
		private boolean _damaged;
		private boolean _killed;
		private boolean _exp;
		private boolean _sp;
		private boolean _nextSelected;
		private boolean _counted;
		private boolean _rewardSettled;
	}
	private void completeCycle(Target target, TargetState state)
	{
		if (!state._counted && state._nextSelected && state._damaged && state._killed && state._exp && state._sp)
		{
			state._counted = true;
			_farmCycleSequence = add(_farmCycleSequence, 1);
			_targets.remove(target);
		}
		else if (state._rewardSettled && state._nextSelected) { _targets.remove(target); }
	}

	/** The scoped native calculateRewards target survives reward-before-kill ordering, without actor references. */
	public static RewardContext enterReward(Target target)
	{
		if (!valid(target)) { throw new IllegalArgumentException("NATIVE_REWARD_TARGET"); }
		final RewardFrame previous = REWARD_CONTEXT.get();
		final int depth = previous == null ? 1 : previous._depth + 1;
		if (depth > MAX_TARGETS) { throw new IllegalStateException("NATIVE_REWARD_CONTEXT_CAP"); }
		final var frame = new RewardFrame(target, previous, depth);
		REWARD_CONTEXT.set(frame);
		return new RewardContext(frame);
	}

	public static Target currentRewardTarget()
	{
		final RewardFrame frame = REWARD_CONTEXT.get();
		return frame == null ? null : frame._target;
	}

	private record RewardFrame(Target _target, RewardFrame _previous, int _depth) { }

	public static final class RewardContext implements AutoCloseable
	{
		private RewardFrame _frame;
		private RewardContext(RewardFrame frame) { _frame = frame; }
		@Override public void close()
		{
			if (_frame == null) { return; }
			if (REWARD_CONTEXT.get() != _frame) { throw new IllegalStateException("NATIVE_REWARD_CONTEXT_ORDER"); }
			if (_frame._previous == null) { REWARD_CONTEXT.remove(); } else { REWARD_CONTEXT.set(_frame._previous); }
			_frame = null;
		}
	}

	public record Snapshot(int objectId, long epoch, long sampleNanos, boolean overflow, long sequence, long damageSequence, long killSequence, long rewardSequence, long targetSequence, long farmCycleSequence, long expGained, long spGained, long lootSequence, long lastProgressNanos, Phase phase, long phaseSinceNanos, long phaseDeadlineNanos, long usefulProgressNanos, long lootCount, int trackedTargets, UnprovenReason firstUnprovenReason, long firstUnprovenNanos)
	{
		public Map<String, String> scalarMap()
		{
			final Map<String, String> fields = new LinkedHashMap<>();
			fields.put("nativeEvidenceVersion", "1");
			fields.put("nativeEvidenceOwner", "PHANTOM");
			fields.put("nativeEvidenceObjectId", Integer.toString(objectId));
			fields.put("nativeEvidenceEpoch", Long.toString(epoch));
			fields.put("nativeEvidenceSampleNanos", Long.toString(sampleNanos));
			fields.put("nativeEvidenceOverflow", Boolean.toString(overflow));
			fields.put("nativeFirstUnprovenReason", firstUnprovenReason.name());
			fields.put("nativeFirstUnprovenNanos", Long.toString(firstUnprovenNanos));
			fields.put("nativeEvidenceSequence", Long.toString(sequence));
			fields.put("nativeDamageSequence", Long.toString(damageSequence));
			fields.put("nativeKillSequence", Long.toString(killSequence));
			fields.put("nativeRewardSequence", Long.toString(rewardSequence));
			fields.put("nativeTargetSequence", Long.toString(targetSequence));
			fields.put("nativeFarmCycleSequence", Long.toString(farmCycleSequence));
			fields.put("nativeExpGained", Long.toString(expGained));
			fields.put("nativeSpGained", Long.toString(spGained));
			fields.put("nativeLootSequence", Long.toString(lootSequence));
			fields.put("nativeLastProgressNanos", Long.toString(lastProgressNanos));
			fields.put("nativePhase", phase.name());
			fields.put("nativePhaseSinceNanos", Long.toString(phaseSinceNanos));
			fields.put("nativePhaseDeadlineNanos", Long.toString(phaseDeadlineNanos));
			return Collections.unmodifiableMap(fields);
		}
	}
}
