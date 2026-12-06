package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.background.L2jPhantomBackgroundAuthority;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.BasicAttack;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.FollowUp;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Gear;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.ResourceBands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Target;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Kind;

/** Read-only scalar/041 facts for an already admitted, current stock melee owner. */
final class PhantomCombatMatchedProjection
{
	record Context(Scene scene, ResourceBands bands, List<Skill> actions, int weaponObjectId, double hp, double mp) { }

	private PhantomCombatMatchedProjection() { }

	static Context capture(PhantomCombatScenarioGenerator generator, String modelPin, Player player, Monster target, long deadline)
	{
		if (expired(deadline) || !attackReady(player, target, false)) { return null; }
		final var weapon = player.getActiveWeaponItem();
		final var held = player.getActiveWeaponInstance();
		final var loadout = PhantomCombatStockLoadout.capture(player);
		if (!loadout.modeled() || weapon == null || held == null || weapon.isRange() || loadout.variant().family() == WeaponType.BOW) { return null; }
		final var actor = generator.gradedActor(player.getActiveClass(), player.getLevel(), loadout.variant());
		final int distance = (int) Math.ceil(player.calculateDistance3D(target));
		final int range = range(player, target);
		final int interval = player.calculateTimeBetweenAttacks();
		final int damage = (int) Formulas.calcTrainingBasicDamage(player, target, false);
		final int critical = (int) Formulas.calcTrainingBasicDamage(player, target, true);
		if (damage <= 0 || critical <= 0 || expired(deadline)) { return null; }
		final var basic = new BasicAttack(distance, range, 0, 0, Formulas.physicalHitChance(player, target, false),
			Formulas.physicalCriticalRate(player, target), damage, critical, 0, interval / 2, interval);
		final var vitals = L2jPhantomBackgroundAuthority.nativePlanningCombat(player, target, null);
		final var stockTarget = L2jPhantomBackgroundAuthority.nativePlanningTarget(target, false, player);
		final var gear = Gear.from(loadout, vitals.combat(), vitals.vitals().maximumHp(), vitals.vitals().maximumMp(), basic);
		final var effects = PhantomCombatContextCatalog.captureEffects(player, null);
		final long definition = PhantomCombatScalarTraining.definition(PhantomCombatScalarTraining.GRADED_MODEL + "/basic/" + modelPin
			+ "/" + actor.weapon() + "/" + loadout.variant().grade().getLevel() + "/" + loadout.variant().family());
		final var ordinary = Skill.basicAttack(definition);
		final var policy = new ArrayList<FollowUp>();
		policy.add(new FollowUp(ordinary, 0, Kind.PHYSICAL, damage, damage, basic.castMillis(), interval, 0, effects));
		for (var candidate : actor.candidates())
		{
			if (expired(deadline)) { return null; }
			final var rank = candidate.rank();
			final var skill = player.getKnownSkill(rank.skillId());
			if (skill == null || skill != SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel())
				|| !skill.matchesScalarWeaponConditions(weapon) || player.isSkillDisabled(skill) || skill.getHpConsume() != 0
				|| skill.getItemConsumeCount() != 0 || skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0)
			{ continue; }
			final var facts = L2jPhantomBackgroundAuthority.nativePlanningCombat(player, target, skill);
			final var mechanics = PhantomNativeCombatCapability.targetBound(facts.mechanics(), actor.level(), target.getLevel());
			if (mechanics == null || mechanics.drainRatio() != 0 || !PhantomNativeCombatCapability.magicLevelReady(mechanics, actor.level(), target.getLevel())
				|| distance > (skill.getCastRange() > 0 ? skill.getCastRange() : range))
			{ continue; }
			final var cycle = PhantomBackgroundModel.estimateCastCycle(facts.combat(), stockTarget, mechanics).orElse(null);
			if (cycle == null || cycle.castMillis() > PhantomCombatScalarTraining.MAX_MILLIS) { continue; }
			final boolean magic = skill.isMagic();
			final double expected = PhantomTacticalDecision.plainDirectDamage(magic,
				magic ? facts.combat().magicOffense() : facts.combat().physicalOffense(), mechanics.power(),
				Math.max(1, magic ? stockTarget.magicDefense() : stockTarget.physicalDefense()));
			if (!(expected > 0) || !Double.isFinite(expected)) { continue; }
			final var exact = new Skill(rank.skillId(), rank.skillLevel(),
				PhantomCombatScalarTraining.definition("041/scalar/" + modelPin + "/" + rank));
			policy.add(new FollowUp(exact, skill.getReuseHashCode(), magic ? Kind.MAGIC : Kind.PHYSICAL, cycle.damagePerCast(), expected,
				cycle.castMillis(), cycle.intervalMillis(), facts.requiredMp(), PhantomCombatContextCatalog.captureEffects(player, skill)));
		}
		if (expired(deadline) || policy.size() < 2) { return null; }
		final var scene = new Scene(actor.classId(), actor.level(), actor.band(), gear, Target.from(stockTarget),
			new Effect(0, 0, effects, effects), PhantomSimTactics.policyEnvelope(policy));
		final double hp = player.getCurrentHp(), mp = player.getCurrentMp();
		return new Context(scene, ResourceBands.of(hp, vitals.vitals().maximumHp(), mp, vitals.vitals().maximumMp()),
			policy.stream().map(FollowUp::skill).toList(), held.getObjectId(), hp, mp);
	}

	static boolean ready(Player player, Monster target, int id)
	{
		return ready(player, target, id, false);
	}

	static boolean ready(Player player, Monster target, int id, boolean observeShots)
	{
		if (!attackReady(player, target, observeShots)) { return false; }
		if (id == 0) { return true; }
		final var skill = player.getKnownSkill(id);
		return skill != null && skill.isDamage() && !skill.isPvPOnly() && skill.getTargetType() == TargetType.ONE
			&& skill.matchesScalarWeaponConditions(player.getActiveWeaponItem()) && !player.isSkillDisabled(skill)
			&& (!skill.isMagic() || !player.isMuted()) && (!skill.isPhysical() || !player.isPhysicalMuted())
			&& (!PhantomPvpSkillSafety.requiresRear(skill) || !player.isInFrontOf(target))
			&& player.getCurrentMp() >= player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill)
			&& player.calculateDistance3D(target) <= Math.max(40, Math.min(skill.getCastRange(), player.getMagicalAttackRange(skill)))
			&& !target.isInvulAgainst(id, skill.getLevel());
	}

	private static boolean attackReady(Player player, Monster target, boolean observeShots)
	{
		final var owner = player.getNativeWorkOwner();
		final var geo = GeoEngine.getInstance();
		return owner != null && owner.isCurrent() && !owner.sealed() && owner.player() == player
			&& player.getTarget() == target && !player.isAttackDisabled() && !player.isPhysicalMuted()
			&& !player.isAttackingOrCastingNow() && !player.isCastingSimultaneouslyNow() && player.getQueuedSkill() == null
			&& !player.isSitting() && !player.isMounted() && !player.isMoving() && !player.isInStoreMode()
			&& player.getAttackElement() < 0 && (observeShots || player.getAutoSoulShot().isEmpty()
				&& !player.isChargedShot(ShotType.SOULSHOTS) && !player.isChargedShot(ShotType.SPIRITSHOTS)
				&& !player.isChargedShot(ShotType.BLESSED_SPIRITSHOTS)) && !target.isAlikeDead() && !target.isCastingNow()
			&& target.getCurrentHp() == target.getMaxHp() && target.getCurrentMp() == target.getMaxMp()
			&& player.getInstanceId() == target.getInstanceId() && player.isInsideRadius2D(target, range(player, target))
			&& geo.hasGeo(player.getX(), player.getY()) && geo.hasGeo(target.getX(), target.getY()) && geo.canSeeTarget(player, target);
	}

	private static int range(Player player, Monster target)
	{
		int range = player.getPhysicalAttackRange() + player.getTemplate().getCollisionRadius();
		range += target.getTemplate().getCollisionRadius();
		return range;
	}

	private static boolean expired(long deadline) { return System.nanoTime() - deadline >= 0; }
}
