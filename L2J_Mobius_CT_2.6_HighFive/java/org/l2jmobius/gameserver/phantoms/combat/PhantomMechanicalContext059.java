package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.npc.AIType;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Contact melee equivalence for 058. This identity never substitutes for the source's exact key. */
final class PhantomMechanicalContext059
{
	static final String MODEL = "contact-single-hit-utility/059/1";

	record Capture(PhantomUtilityRollout058.Fixture fixture, String mechanicalKey, double distance) { }

	private record Position(int x, int y, int z, int heading)
	{
		Position(Creature actor) { this(actor.getX(), actor.getY(), actor.getZ(), actor.getHeading()); }
		boolean current(Creature actor)
		{
			return x == actor.getX() && y == actor.getY() && z == actor.getZ() && heading == actor.getHeading();
		}
	}

	private record PhysicalRolls(int id, int spread, boolean randomize, List<DirectDamage> outcomes) { }

	static final class Probe
	{
		private final Position _actor;
		private final Position _target;
		private final Predicate<PhantomUtilityRollout058.Fixture> _needProof;
		private String _key;
		private double _distance;

		Probe(Player actor, Monster target, Predicate<PhantomUtilityRollout058.Fixture> needProof)
		{
			_actor = new Position(actor);
			_target = new Position(target);
			_needProof = needProof;
		}

		Capture result(PhantomUtilityRollout058.Fixture exact) { return new Capture(exact, _key, _distance); }
		boolean hasKey() { return _key != null; }
		void revoke() { _key = null; }

		boolean requiresProof(PhantomUtilityRollout058.Fixture exact, double distance)
		{
			_distance = distance;
			return _needProof.test(exact);
		}

		void finish(PhantomUtilityRollout058.Fixture exact, Player actor, Monster npc, PhantomCombatScalarTraining.Fixture direct,
			List<Skill> skills, String book, int offhand, double distance, long deadline)
		{
			if (expired(deadline)) { return; }
			final int collision = actor.getTemplate().getCollisionRadius() + npc.getTemplate().getCollisionRadius();
			final int npcReach = npc.getPhysicalAttackRange() + collision;
			if (!PhantomReserveShots055.supported(direct.basic().family()) || exact.consumesAmmo()
				|| exact.incoming().approach() != 0 || exact.incoming().ranged() || direct.basicRefusal() != null
				|| exact.actions().size() < 2 || exact.actions().getFirst().id() != 0
				|| npc.getAiType() != AIType.FIGHTER && npc.getAiType() != AIType.BALANCED
				|| !npc.isTargetable() || npc.isMinion() || npc.isRaidMinion() || npc.hasMinions() || npc.getLeader() != null
				|| actor.getInstanceId() != 0 || npc.getInstanceId() != 0
				|| actor.getZ() != npc.getZ() || !(distance <= npcReach) || !PhantomDirectCombat057.attackRange(actor, npc)
				|| actor.isMoving() || npc.isMoving() || actor.isAttackingOrCastingNow() || npc.isAttackingOrCastingNow()
				|| actor.isTeleporting() || npc.isTeleporting()
				|| npc.isAttackDisabled() || npc.isPhysicalMuted() || actor.getQueuedSkill() != null
				|| skills.stream().anyMatch(skill -> skill.isActive() && actor.isSkillDisabled(skill))
				|| !_actor.current(actor) || !_target.current(npc))
			{
				return;
			}
			if (deadline != 0 && (!liveContact(actor, npc) || expired(deadline))) { return; }
			final List<PhysicalRolls> rolls = new ArrayList<>();
			for (var action : exact.actions())
			{
				if (expired(deadline)) { return; }
				if (action.kind() == PhantomSoloUtility058.Support.DIRECT_DAMAGE && !action.magic())
				{
					rolls.add(physicalRolls(actor, npc, action.id()));
				}
			}
			// reserveFingerprint removes BasicProfile.distance only. Everything the rollout consumes remains in exact.
			// The original 058 scene has another raw distance field; contact, relative facing and policy replace it.
			final String scene = direct.reserveFingerprint() + "/" + book + "/" + actor.getClassIndex() + "/" + offhand + "/"
				+ npc.getCurrentMp() + "/" + npcReach + "/" + direction(actor, npc) + "/" + direction(npc, actor);
			final var normalized = new PhantomUtilityRollout058.Fixture(exact.profession(), exact.level(), exact.weapon(), exact.npc(),
				exact.stock(), scene, exact.hp(), exact.maximumHp(), exact.recoverableHp(), exact.mp(), exact.recoverableMp(),
				exact.enemyHp(), exact.channels(), exact.ammunition(), exact.consumesAmmo(), exact.incoming(), exact.actions());
			final String key = PhantomCombatScenarioGenerator.digest(MODEL + "/" + normalized + "/" + rolls);
			if (!_actor.current(actor) || !_target.current(npc) || expired(deadline)
				|| exact.hp() != actor.getCurrentHp() || exact.mp() != actor.getCurrentMp() || exact.enemyHp() != npc.getCurrentHp())
			{
				return;
			}
			_key = key;
		}
	}

	private static boolean liveContact(Player actor, Monster npc)
	{
		final var geo = GeoEngine.getInstance();
		final var aggro = npc.getAggroList();
		final var hate = aggro.get(actor);
		final var attackers = npc.getAttackByList();
		return !GameTimeTaskManager.getInstance().isNight() && actor.isSpawned() && npc.isSpawned() && !actor.isInvisible() && !npc.isInvisible()
			&& actor.getTarget() == npc
			&& npc.getAI().getIntention() == Intention.ATTACK && npc.getAI().getAttackTarget() == actor
			&& hate != null && hate.getHate() > 0 && aggro.size() == 1
			&& (attackers.isEmpty() || attackers.size() == 1 && attackers.contains(actor))
			&& npc.isInSurroundingRegion(actor) && !npc.isInsidePeaceZone(actor)
			&& !actor.isInsideZone(ZoneId.WATER) && !npc.isInsideZone(ZoneId.WATER)
			&& geo.canSeeTarget(npc, actor);
	}

	private static PhysicalRolls physicalRolls(Player actor, Monster target, int id)
	{
		final var skill = id == 0 ? null : actor.getKnownSkill(id);
		final var rolls = new ArrayList<DirectDamage>(4);
		final double attack = actor.getPAtk(target), defense = target.getPDef(actor);
		for (boolean charged : List.of(false, true))
		{
			for (boolean critical : List.of(false, true))
			{
				rolls.add(Formulas.captureTrainingPhysicalImpact(actor, target, skill, Formulas.SHIELD_DEFENSE_FAILED,
					critical, charged, attack, defense));
			}
		}
		return new PhysicalRolls(id, (int) actor.calcStat(Stat.RANDOM_DAMAGE, 0, null, null),
			id == 0 ? PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE : PlayerConfig.RANDOMIZE_PHYSICAL_SKILL_DAMAGE, List.copyOf(rolls));
	}

	private static String direction(Creature actor, Creature target)
	{
		return actor.isBehind(target) ? "REAR" : actor.isInFrontOf(target) ? "FRONT" : "SIDE";
	}

	private static boolean expired(long deadline) { return deadline != 0 && System.nanoTime() - deadline >= 0; }

	private PhantomMechanicalContext059() { }
}
