package org.l2jmobius.gameserver.model.actor;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativePetRolePolicy;

/** Optional witness attached to one stock single-hit task. Native work owns execution and lifetime. */
public final class PlayerLinkedAttackEvidence
{
	private static final AtomicLong EVENTS = new AtomicLong();
	private static final ThreadLocal<PlayerLinkedAttackEvidence> IMPACT = new ThreadLocal<>();
	private static final ThreadLocal<PlayerLinkedAttackEvidence> WRITE = new ThreadLocal<>();

	public record Identity(int owner, long profile, long epoch, int actor, int linked, long generation, int template,
		int level, int activationId, int activationRank, long issued, PlayerNativeEvidence.Target target) { }

	public static final class Receipt
	{
		private final PhantomCombatExperience.LinkedAttack _action;
		private final double _hp;

		private Receipt(PhantomCombatExperience.LinkedAttack action, double hp)
		{
			_action = action;
			_hp = hp;
		}

		public PhantomCombatExperience.LinkedAttack action() { return _action; }
		public double hp() { return _hp; }
	}

	private final PlayerNativeWork.Owner _owner;
	private final Creature _source;
	private final Summon _link;
	private final Monster _target;
	private final Item _weapon, _control;
	private final Skill _activation;
	private final Skill _skill;
	private final Identity _identity;
	private final int _ownerClass, _ownerLevel, _damage;
	private final long _ownerLife, _targetLife;
	private final String _equipment;
	private final long _issuedAt = System.nanoTime();
	private final PhantomCombatExperience.LinkedAttack _action;
	private int _writes;
	private double _hp, _after;

	private PlayerLinkedAttackEvidence(PlayerNativeWork.Owner owner, Creature source, Summon link, Monster target, int damage, boolean critical,
		PhantomCombatStockLoadout.Capture loadout, Skill activation, Item control, Skill skill)
	{
		_owner = owner;
		_source = source;
		_link = link;
		_target = target;
		_weapon = owner.player().getActiveWeaponInstance();
		_equipment = loadout.equipment();
		_activation = activation;
		_skill = skill;
		_control = control;
		_ownerLevel = owner.player().getLevel();
		_ownerClass = owner.player().getActiveClass();
		_ownerLife = owner.player().linkedLifeRevision();
		_targetLife = target.linkedLifeRevision();
		_damage = damage;
		_identity = new Identity(owner.player().getObjectId(), owner.profileId(), owner.epoch(), source.getObjectId(), link.getObjectId(),
			link.getNativeLinkGeneration(), link.getId(), link.getLevel(), activation == null ? control.getId() : activation.getId(),
			activation == null ? 0 : activation.getLevel(), EVENTS.incrementAndGet(), target.getNativeEvidenceTarget());
		final Subject subject = source == owner.player() ? Subject.OWNER : link instanceof Pet ? Subject.PET : Subject.SERVITOR;
		_action = PhantomCombatExperience.captureLinkedAttack(owner.player(), source, target, _identity, subject, loadout, critical, skill);
	}

	static Runnable bind(Creature source, Creature target, int damage, boolean critical, Runnable hit)
	{
		if (!PhantomCombatExperience.observesLinkedAttacks() || !(target instanceof Monster monster) || damage <= 0) { return hit; }
		final var witness = capture(source, monster, damage, critical, null);
		return witness == null ? hit : () -> witness.impact(hit);
	}

	public static PlayerLinkedAttackEvidence captureSkill(Creature source, Skill skill, List<WorldObject> targets, boolean simultaneous)
	{
		if (!PhantomCombatExperience.observesLinkedAttacks() || !(source instanceof Servitor) || simultaneous || targets == null
			|| targets.size() != 1 || !(targets.getFirst() instanceof Monster target)) { return null; }
		try
		{
			final var mechanics = PhantomNativeCombatCapability.mechanics(skill);
			if (mechanics == null || mechanics.drainRatio() != 0 || skill.isSuicideAttack() || skill.getHpConsume() != 0 || skill.getItemConsumeCount() != 0
				|| !PhantomCombatLinkedScenarios.commandSkills(source.asSummon().getTemplate()).contains(skill)
				|| source.isChargedShot(ShotType.SOULSHOTS) || source.isChargedShot(ShotType.SPIRITSHOTS) || source.isChargedShot(ShotType.BLESSED_SPIRITSHOTS))
			{ return null; }
			return capture(source, target, 0, false, skill);
		}
		catch (RuntimeException unsupported) { return null; }
	}

	private static PlayerLinkedAttackEvidence capture(Creature source, Monster monster, int damage, boolean critical, Skill skill)
	{
		try
		{
			final Player player = source instanceof Player direct ? direct : source instanceof Summon summon ? summon.getOwner() : null;
			if (player == null || !player.isNativeWorkManaged()) { return null; }
			final var owner = player.getNativeWorkOwner();
			final var link = player.getSummon();
			if (owner == null || owner.profileId() <= 0 || PlayerNativeWork.current(owner) == null || owner.evidence() == null
				|| !(source == player || source == link) || !PhantomNativePetRolePolicy.allowAttack(player, link)) { return null; }
			final var loadout = PhantomCombatStockLoadout.capture(player);
			if (!loadout.modeled() || loadout.variant().family().isRanged() || source != player && source.getActiveWeaponItem() != null)
			{ return null; }
			Skill activation = null;
			Item control = null;
			if (link instanceof Servitor servitor && servitor.getTemplate().getRace() != Race.SIEGE_WEAPON && servitor.getReferenceSkillRank() > 0)
			{
				activation = SkillData.getInstance().getSkill(servitor.getReferenceSkill(), servitor.getReferenceSkillRank());
				if (activation == null || player.getKnownSkill(activation.getId()) != activation) { return null; }
			}
			else if (link instanceof Pet pet && !pet.isUncontrollable() && pet.getLevel() - player.getLevel() <= 20)
			{
				control = pet.getControlItem();
				if (control == null || control.getId() != pet.getPetData().getItemId()) { return null; }
			}
			else { return null; }
			final var witness = new PlayerLinkedAttackEvidence(owner, source, link, monster, damage, critical, loadout, activation, control, skill);
			return witness._action != null && witness.current() ? witness : null;
		}
		catch (RuntimeException unsupported) { return null; }
	}

	void skillImpact(Skill skill, List<WorldObject> targets, Runnable nativeSkill)
	{
		if (_skill != skill || targets.size() != 1 || targets.getFirst() != _target
			|| _source.isChargedShot(ShotType.SOULSHOTS) || _source.isChargedShot(ShotType.SPIRITSHOTS) || _source.isChargedShot(ShotType.BLESSED_SPIRITSHOTS))
		{ nativeSkill.run(); return; }
		damage(nativeSkill);
	}

	private boolean current()
	{
		final var player = _owner.player();
		final var world = World.getInstance();
		final var loadout = PhantomCombatStockLoadout.capture(player);
		return !_owner.sealed() && _owner.epoch() == _identity.epoch() && _owner.profileId() == _identity.profile()
			&& player.getNativeWorkOwner() == _owner && PlayerNativeWork.observationEvidence(player) == _owner.evidence()
			&& player.getSummon() == _link && _link.getOwner() == player && _link.getNativeLinkGeneration() == _identity.generation()
			&& player.linkedLifeRevision() == _ownerLife && _target.linkedLifeRevision() == _targetLife
			&& _link.getLevel() == _identity.level() && _link.getActiveWeaponItem() == null && currentActivation(player)
			&& player.isSpawned() && _link.isSpawned() && _target.isSpawned() && !player.isAlikeDead() && !_link.isAlikeDead() && !_target.isAlikeDead()
			&& player.getInstanceId() == _identity.target().instanceId() && _link.getInstanceId() == player.getInstanceId()
			&& world.findObject(player.getObjectId()) == player && world.findObject(_link.getObjectId()) == _link
			&& world.findObject(_target.getObjectId()) == _target && _identity.target().spawnGeneration() > 0 && _target.getNativeEvidenceTarget().equals(_identity.target())
			&& _source.getTarget() == _target && player.getTarget() == _target && player.getParty() == null && !player.isTransformed() && !player.isMounted()
			&& player.getActiveClass() == _ownerClass && player.getLevel() == _ownerLevel && player.getActiveWeaponInstance() == _weapon
			&& !_target.isRaid() && !_target.isChampion() && !_target.isQuestMonster() && !_target.getTemplate().isUndying() && _target.isMortal()
			&& !_target.hasMinions() && !_target.isRaidMinion() && _target.getLeader() == null && _target.getTemplate() == NpcData.getInstance().getTemplate(_target.getId())
			&& _link.getTemplate() == NpcData.getInstance().getTemplate(_link.getId()) && _source.getTriggerSkills().isEmpty()
			&& noEffects(_source) && noEffects(_link) && noEffects(player) && noEffects(_target)
			&& loadout.modeled() && _equipment.equals(loadout.equipment());
	}

	private boolean currentActivation(Player player)
	{
		if (_link instanceof Pet pet)
		{
			return pet.getControlItem() == _control && _control.getCount() == 1 && !pet.isUncontrollable()
				&& pet.getLevel() - player.getLevel() <= 20 && World.getInstance().getPet(player.getObjectId()) == pet;
		}
		return _link instanceof Servitor servitor && _activation != null && servitor.getReferenceSkill() == _activation.getId()
			&& servitor.getReferenceSkillRank() == _activation.getLevel() && player.getKnownSkill(_activation.getId()) == _activation;
	}

	private static boolean noEffects(Creature actor)
	{
		return actor.getEffectList().getEffects().stream().noneMatch(effect -> effect.isInUse());
	}

	private void impact(Runnable hit)
	{
		final var previous = IMPACT.get();
		boolean allowed = false;
		try
		{
			final var ticket = PlayerNativeWork.current(_owner);
			allowed = ticket != null && ticket.semantics() == PlayerNativeWork.Semantics.EARNED && PhantomCombatExperience.accepts(_action)
				&& System.nanoTime() - _issuedAt <= TimeUnit.SECONDS.toNanos(8) && current();
		}
		catch (RuntimeException unsupported) { /* The stock hit is still executed. */ }
		if (allowed) { IMPACT.set(this); }
		else { IMPACT.remove(); }
		try { hit.run(); }
		finally { restore(IMPACT, previous); }
	}

	static PlayerLinkedAttackEvidence take(Creature source, Creature target, int damage, boolean critical, boolean miss, boolean soulshot)
	{
		if (!PhantomCombatExperience.observesLinkedAttacks()) { return null; }
		final var witness = IMPACT.get();
		if (witness == null) { return null; }
		IMPACT.remove();
		return witness._source == source && witness._target == target && witness._damage == damage && witness._action.critical() == critical
			&& !miss && !soulshot ? witness : null;
	}

	void damage(Runnable nativeDamage)
	{
		boolean allowed = false;
		try
		{
			final var ticket = PlayerNativeWork.current(_owner);
			allowed = ticket != null && ticket.semantics() == PlayerNativeWork.Semantics.EARNED && PhantomCombatExperience.accepts(_action)
				&& System.nanoTime() - _issuedAt <= TimeUnit.SECONDS.toNanos(_skill == null ? 8 : 30) && current();
		}
		catch (RuntimeException unsupported) { /* Fall back to the stock hit. */ }
		if (!allowed) { nativeDamage.run(); return; }
		final long revision = _target.getStatus().nativeHpRevision();
		final double before = _target.getCurrentHp();
		final var previous = WRITE.get();
		WRITE.set(this);
		try { nativeDamage.run(); }
		finally { restore(WRITE, previous); }
		try
		{
			if (_writes == 1 && _hp > 0 && _after == _target.getCurrentHp() && before - _after == _hp
				&& _target.getStatus().nativeHpRevision() - revision == 1 && current())
			{
				final var receipt = new Receipt(_action, _hp);
				if (PhantomCombatExperience.observeLinkedAttack(receipt)) { _owner.evidence().linkedAttack(receipt); }
			}
		}
		catch (RuntimeException unsupported) { /* Observation does not own gameplay. */ }
	}

	public static boolean watches(Creature target)
	{
		final var witness = WRITE.get();
		return witness != null && witness._target == target;
	}

	/** Called under the native HP lock with the actual Creature, including non-Player sources. */
	public static void written(Creature target, Creature source, Skill skill, boolean periodic, boolean regeneration,
		double requestedBefore, double before, double after)
	{
		final var witness = WRITE.get();
		if (witness == null || witness._target != target) { return; }
		witness._writes++;
		if (witness._writes == 1 && witness._source == source && skill == witness._skill && !periodic && !regeneration && requestedBefore == before
			&& after >= 0.5 && (witness._skill != null || after == before - witness._damage) && after < before)
		{
			witness._hp = before - after;
			witness._after = after;
		}
	}

	private static void restore(ThreadLocal<PlayerLinkedAttackEvidence> slot, PlayerLinkedAttackEvidence previous)
	{
		if (previous == null) { slot.remove(); }
		else { slot.set(previous); }
	}
}
