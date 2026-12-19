/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.player;

import java.util.Comparator;
import java.util.List;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.model.zone.type.ArenaZone;
import org.l2jmobius.gameserver.model.zone.type.PeaceZone;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFollowup;
import org.l2jmobius.gameserver.phantoms.combat.AcademyTactics;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomAreaControl131;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativePetRolePolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPvpSkillSafety;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;

/** Native training turn. Each handle belongs to one actor epoch, action, recipient and instance. */
public final class AcademyActions
{
	public record Receipt(String mechanic, String context, int actorId, int targetId, int skillId, double amount,
		double opportunity, double mpSpent, boolean verified, boolean academyApplied, String reason,
		int ownerId, long ownerEpoch, double hp, double cp, double submitted)
	{
		Receipt(String mechanic, String context, int actorId, int targetId, int skillId, double amount,
			double opportunity, double mpSpent, boolean verified, boolean academyApplied, String reason)
		{
			this(mechanic, context, actorId, targetId, skillId, amount, opportunity, mpSpent, verified, academyApplied, reason,
				actorId, 0, 0, 0, 0);
		}
	}

	public static Pending chooseAndDispatch(Player actor, List<Player> allies, List<? extends Creature> opponents, boolean pvp, long variant)
	{
		return chooseAndDispatch(actor, allies, opponents, pvp, variant, null);
	}

	/** For the same knowledge, none of the three role switches can change an action in this roster. */
	public static boolean sameStockRolePolicy(int allies, int opponents, boolean inParty)
	{
		return allies == 1 && opponents == 1 && !inParty;
	}

	public static Pending chooseAndDispatch(Player actor, List<Player> allies, List<? extends Creature> opponents, boolean pvp, long variant,
		AcademyKnowledge knowledge)
	{
		return chooseAndDispatch(actor, allies, opponents, pvp, variant == 0 ? RolePolicy.STOCK : RolePolicy.COMBINED, knowledge);
	}

	public enum RolePolicy
	{
		STOCK, COMBINED, CONTEXTUAL, RETARGET, AGGRO_ADMISSION, PARTY_MAINTENANCE;

		boolean retargets() { return this == CONTEXTUAL || this == RETARGET; }
		boolean checksAggroCapacity() { return this == CONTEXTUAL || this == AGGRO_ADMISSION; }
		boolean maintainsParty() { return this == CONTEXTUAL || this == PARTY_MAINTENANCE; }
	}

	public static Pending chooseAndDispatch(Player actor, List<Player> allies, List<? extends Creature> opponents, boolean pvp,
		RolePolicy policy, AcademyKnowledge knowledge)
	{
		return chooseAndDispatch(actor, allies, opponents, pvp, policy, knowledge, null);
	}

	private static Pending chooseAndDispatch(Player actor, List<Player> allies, List<? extends Creature> opponents, boolean pvp,
		RolePolicy policy, AcademyKnowledge knowledge, Creature groupOpening)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (!Boolean.getBoolean("phantom.academy.standalone") || !AcademyActors.current(actor)
			|| !allies.contains(actor) || allies.size() > 9 || opponents.isEmpty()
			|| allies.stream().filter(AcademyActions::alive).anyMatch(ally -> !AcademyActors.allies(actor, ally) || ally.getInstanceId() != actor.getInstanceId()
				|| ally != actor && (actor.getParty() == null || ally.getParty() != actor.getParty()))
			|| opponents.stream().filter(AcademyActions::alive).anyMatch(enemy -> !AcademyActors.opponents(actor, enemy) || enemy.getInstanceId() != actor.getInstanceId()
				|| pvp != (enemy instanceof Player) || allies.contains(enemy)) || !alive(actor)
			|| actor.isAttackingOrCastingNow() || actor.isCastingSimultaneouslyNow() || actor.getQueuedSkill() != null) { return null; }
		final var enemies = opponents.stream().filter(AcademyActions::alive).filter(enemy -> enemy.isTargetable() && !enemy.isInvul())
			.filter(actor::permitsPhantomTarget)
			.filter(enemy -> !pvp || !enemy.isInsideZone(ZoneId.PEACE) && !enemy.isInsideZone(ZoneId.NO_PVP)
				&& !actor.isInsideZone(ZoneId.PEACE) && !actor.isInsideZone(ZoneId.NO_PVP) && enemy.isAutoAttackable(actor))
			.sorted(Comparator.comparingDouble(actor::calculateDistance3D)).toList();
		if (enemies.isEmpty()) { return null; }
		final Creature continuationTarget = knowledge == null ? null
			: enemies.stream().filter(candidate -> AcademyFollowup.continuesAgainst(actor, candidate, knowledge)).findFirst().orElse(null);
		final RolePolicy rolePolicy = sameStockRolePolicy(allies.size(), opponents.size(), actor.isInParty()) ? RolePolicy.STOCK : policy;
		final var skills = AcademyTactics.trainingSkills(actor).stream().filter(AcademyActions::roleActionSkill)
			.sorted(Comparator.comparingInt(Skill::getId)).toList();
		Creature selectedEnemy = continuationTarget == null ? enemies.getFirst() : continuationTarget;
		if (continuationTarget == null && (rolePolicy.retargets() || rolePolicy == RolePolicy.COMBINED))
		{
			for (Creature candidate : enemies)
			{
				final boolean chosen = rolePolicy.retargets() ? actionablePressure(actor, allies, candidate, skills, pvp)
					: candidate.announcesMagicCastAt(null) || candidate instanceof Monster mob && mob.getMostHated() instanceof Player victim
						&& victim != actor && allies.contains(victim) && victim.getCurrentHp() < victim.getMaxHp() * 0.7;
				if (chosen)
				{ selectedEnemy = candidate; break; }
			}
		}
		final Creature enemy = selectedEnemy;
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(actor.getX(), actor.getY()) || !geo.hasGeo(enemy.getX(), enemy.getY())) { return null; }
		final Player patient = allies.stream().filter(AcademyActions::alive).min(Comparator.comparingDouble(
			(Player member) -> member.getCurrentHp() / Math.max(1, member.getMaxHp()))).orElse(actor);
		// Both arms start with the same deliberately injured leader. Let a ready
		// designated healer handle that wound. Keep all ordinary offensive choices.
		final var response = groupOpening == enemy && patient == actor && !pvp ? AcademyTactics.groupHeal(actor, enemy) : null;
		if (patient.getCurrentHp() < patient.getMaxHp() * 0.9 && (response == null || response.target() != actor
			|| !allies.contains(response.performer()) || !availableResponder(response.performer())))
		{
			final var support = heal(actor, patient, skills, pvp, knowledge, false);
			if (support != null) { return support; }
		}
		final Pending role = role(actor, allies, enemy, skills, pvp, rolePolicy, knowledge);
		if (role != null) { return role; }
		actor.setTarget(enemy);
		final var choice = PhantomTacticalDecision.chooseTraining(actor, enemy, pvp, true,
			skill -> offensive(actor, enemy, skill, pvp), knowledge, AcademyActors::current);
		if (choice != null && choice.current(actor, enemy))
		{
			if (choice.potion() != null)
			{
				final var potion = choice.potion();
				final var action = new Pending(actor, actor, actor, potion.effectSkill(), "POTION", pvp, 0, null);
				if (L2jCombatBackend.useTacticalPotion(actor, potion, () -> action.current() && choice.current(actor, enemy))
					== org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome.ISSUED) { return action; }
				action.close();
			}
			if (choice.walk() != null)
			{
				final var destination = choice.walk().destination();
				return move(actor, enemy, pvp, new Location(destination.x(), destination.y(), destination.z()));
			}
			final Skill skill = choice.skill();
			if (choice.attack() || skill != null)
			{
				final var projection = choice.academy();
				final String mechanic = openingMechanic(skill);
				final var action = new Pending(actor, actor, enemy, skill, mechanic, pvp, projection == null ? 0 : projection.opportunity(),
					projection != null && projection.consulted() ? knowledge : null);
				if (action.dispatchOffense(choice)) { return action; }
				action.close();
			}
		}
		if (!geo.canSeeTarget(actor, enemy) || actor.calculateDistance3D(enemy) > actor.getPhysicalAttackRange() + enemy.getTemplate().getCollisionRadius())
		{
			return move(actor, enemy, pvp, new Location(enemy.getX(), enemy.getY(), enemy.getZ()));
		}
		return null;
	}

	/** Isolated acceptance drives the production chooser, including its live publication reference and normal deadline. */
	public static Pending dispatchPublished(Player actor, Creature enemy, Skill probe)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (!Boolean.getBoolean("phantom.academy.standalone") || !AcademyActors.opponents(actor, enemy) || !alive(actor)
			|| !alive(enemy) || actor.isAttackingOrCastingNow() || !enemy.isAutoAttackable(actor)) { return null; }
		actor.setTarget(enemy);
		final boolean pvp = enemy instanceof Player;
		final var choice = PhantomTacticalDecision.choose(actor, enemy, pvp, true,
			skill -> (probe == null || skill == probe) && offensive(actor, enemy, skill, pvp), _ -> null,
			false, false, actor.getNativeWorkOwner().profileId(), !pvp);
		if (choice == null || choice.privateTraining() || choice.academy() == null || !choice.academy().consulted()
			|| !choice.current(actor, enemy)) { return null; }
		final var projection = choice.academy();
		final var action = new Pending(actor, actor, enemy, choice.skill(), projection.mechanic(), pvp,
			projection.opportunity(), choice.academyPublication());
		if (action.dispatchOffense(choice)) { return action; }
		action.close();
		return null;
	}

	public static Pending dispatchPublishedHeal(Player actor, Player ally, AcademyKnowledge published)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (!Boolean.getBoolean("phantom.academy.standalone") || !AcademyTactics.loaded(published) || !AcademyActors.allies(actor, ally)
			|| !alive(actor) || !alive(ally) || actor.isAttackingOrCastingNow()) { return null; }
		return heal(actor, ally, actor.getAllSkills().stream().sorted(Comparator.comparingInt(Skill::getId)).toList(),
			!actor.recentPlayerAttackers(1).isEmpty(), published, true);
	}

	public record LessonOpening(Pending pending, String relation, int skillId, boolean compared, boolean effectConsulted, String refusal) { }
	public record OpeningFrame(String relation, PhantomTacticalDecision.TrainingFrame frame) { }
	public enum HealingAdmission { READY, OWNER, RANK, CAST, RELATION, UTILITY }
	public record HealingOpening(String relation, int firstUtility, int secondUtility, HealingAdmission admission)
	{
		HealingOpening(HealingAdmission admission) { this("", 0, 0, admission); }
	}

	public enum OpeningReadiness { READY, OWNERSHIP, TARGET, RANK, GEOMETRY, CONTEXT, CONTROL, ALTERNATIVE, SEARCH_LIMIT }

	public record OpeningAdmission(OpeningReadiness status, String relation) { }
	public record DirectContrast(int skillId, int rank, OpeningAdmission admission) { }

	/** Inspect the same forced hostile openings as lessonOpening without dispatching either one. */
	public static OpeningAdmission inspectPvPOpening(Player actor, Player target, int alternative, int rank)
	{
		return inspectPvPOpening(actor, target, alternative, rank, AcademyKnowledge.Product.CHOICE);
	}

	public static OpeningAdmission inspectPvPOpening(Player actor, Player target, int alternative, int rank, AcademyKnowledge.Product product)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (product != AcademyKnowledge.Product.CHOICE && product != AcademyKnowledge.Product.GROUP)
		{ throw new IllegalArgumentException("ACADEMY_PVP_OPENING_PRODUCT"); }
		if (!openingScene(actor, target, false)) { return new OpeningAdmission(OpeningReadiness.OWNERSHIP, ""); }
		if (actor.getTarget() != target) { return new OpeningAdmission(OpeningReadiness.TARGET, ""); }
		final Skill skill = AcademyTactics.trainingSkill(actor, alternative);
		if (alternative <= 0 || rank <= 0 || !knownRank(actor, skill, rank))
		{ return new OpeningAdmission(OpeningReadiness.RANK, ""); }
		if (!GeoEngine.getInstance().canSeeTarget(actor, target)) { return new OpeningAdmission(OpeningReadiness.GEOMETRY, ""); }
		final String relation = AcademyTactics.policyKey(product, actor, target, null, skill, false);
		if (relation.isEmpty()) { return new OpeningAdmission(OpeningReadiness.CONTEXT, ""); }
		final var control = openingChoice(actor, target, 0, alternative, 0, AcademyKnowledge.empty());
		final var candidate = openingChoice(actor, target, 0, alternative, alternative, AcademyKnowledge.empty());
		if (control != null && control.decision().budgetLimited() || candidate != null && candidate.decision().budgetLimited())
		{ return new OpeningAdmission(OpeningReadiness.SEARCH_LIMIT, relation); }
		if (!openingIs(control, 0) || !control.current(actor, target)) { return new OpeningAdmission(OpeningReadiness.CONTROL, relation); }
		if (!openingIs(candidate, alternative) || !candidate.current(actor, target))
		{ return new OpeningAdmission(OpeningReadiness.ALTERNATIVE, relation); }
		return new OpeningAdmission(OpeningReadiness.READY, relation);
	}

	/** Select an admitted direct intervention from the same stock action set before an initial-curriculum trial. */
	public static DirectContrast preparePvPDirectContrast(Player actor, Player target, int proposed, int rank, AcademyKnowledge.Product product)
	{
		final var original = inspectPvPOpening(actor, target, proposed, rank, product);
		if (original.status() == OpeningReadiness.READY) { return new DirectContrast(proposed, rank, original); }
		if (original.status() != OpeningReadiness.ALTERNATIVE && original.status() != OpeningReadiness.CONTEXT
			&& original.status() != OpeningReadiness.RANK)
		{ return new DirectContrast(proposed, rank, original); }
		final var frame = PhantomTacticalDecision.captureTrainingOpening(actor, target, true,
			skill -> skill.getId() != proposed && skill.isDamage() && offensive(actor, target, skill, true), AcademyActors::current);
		if (frame == null || frame.scene().truncated()) { return new DirectContrast(proposed, rank, original); }
		for (var action : frame.actions().stream().filter(candidate -> candidate.id() > 0 && candidate.ready() && candidate.projectable())
			.sorted(Comparator.comparingInt(org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action::id)).toList())
		{
			final var alternative = AcademyTactics.trainingSkill(actor, action.id());
			if (alternative == null) { continue; }
			final var admitted = inspectPvPOpening(actor, target, alternative.getId(), alternative.getLevel(), product);
			if (admitted.status() == OpeningReadiness.READY) { return new DirectContrast(alternative.getId(), alternative.getLevel(), admitted); }
			if (admitted.status() == OpeningReadiness.SEARCH_LIMIT || admitted.status() == OpeningReadiness.CONTROL) { break; }
		}
		return new DirectContrast(proposed, rank, original);
	}

	/** The blind actor gets its ordinary legal alternatives; the declared comparison only labels the observed decision. */
	public static LessonOpening evaluationOpening(Player actor, List<Player> allies, List<? extends Creature> opponents, Creature target,
		int first, int firstRank, int second, int secondRank, boolean support, boolean pvp, AcademyKnowledge knowledge, AcademyKnowledge.Product product)
	{
		final Skill a = first == 0 ? null : AcademyTactics.trainingSkill(actor, first);
		final Skill b = second == 0 ? null : AcademyTactics.trainingSkill(actor, second);
		if (first > 0 && !knownRank(actor, a, firstRank) || second > 0 && !knownRank(actor, b, secondRank)) { return refused("OBJECTIVE_SKILL_RANK"); }
		if (!support) { actor.setTarget(target); }
		final String relation = AcademyTactics.policyKey(product, actor, target, a, b, support);
		if (relation.isEmpty()) { return refused("OBJECTIVE_NATIVE_CONTEXT"); }
		final Pending action;
		if (support && AcademyTactics.maintenance(a) && AcademyTactics.maintenance(b))
		{
			final var options = AcademyTactics.trainingSkills(actor).stream().filter(s -> AcademyTactics.maintenanceReady(actor, target.asPlayer(), s))
				.sorted(Comparator.comparingInt(Skill::getId)).toList();
			action = maintenance(actor, target.asPlayer(), options, knowledge, null, pvp);
		}
		else if (target instanceof Monster monster && AcademyTactics.aggro(a) && AcademyTactics.aggro(b))
		{
			final var options = AcademyTactics.trainingSkills(actor).stream().filter(AcademyTactics::aggro).filter(s -> ready(actor, monster, s)
				&& s.getTargetList(actor, false, monster).equals(List.of(monster))).sorted(AcademyTactics.AGGRO_ORDER).toList();
			action = threat(actor, monster, options, knowledge, null);
		}
		else { action = chooseAndDispatch(actor, allies, opponents, pvp, RolePolicy.STOCK, knowledge,
			!support && product == AcademyKnowledge.Product.GROUP ? target : null); }
		if (action == null) { return refused("OBJECTIVE_POLICY_ABSTAINED"); }
		return new LessonOpening(action, relation, action.skill == null ? 0 : action.skill.getId(),
			action.target == target && action.comparison != null && relation.equals(action.comparison.key()), false, "");
	}

	private static Pending maintenance(Player caster, Player ally, List<Skill> ordered, AcademyKnowledge model, Skill forced, boolean pvp)
	{
		if (ordered.isEmpty()) { return null; }
		final var choice = AcademyTactics.maintenanceChoice(caster, ally, ordered, model);
		final var skill = forced == null ? choice.skill() : forced;
		if (!AcademyTactics.maintenanceReady(caster, ally, skill)) { return null; }
		final var action = new Pending(caster, caster, ally, skill, "BUFF", pvp, 0, null);
		action.comparison = forced == null ? choice.comparison() : null;
		if (PhantomAreaControl131.castSingleSupport(caster, skill, ally,
			() -> action.current() && caster.getParty() != null && caster.getParty() == ally.getParty(), recipient -> recipient == ally)) { return action; }
		action.close();
		return null;
	}

	/** Private response to an opponent currently attacking an exact member of the guardian's party. */
	public static Pending defendAgainst(Player guardian, Player victim, Monster threat, AcademyKnowledge knowledge)
	{
		if (guardian == victim || guardian.getParty() == null || guardian.getParty() != victim.getParty()
			|| !AcademyActors.allies(guardian, victim) || !AcademyActors.opponents(guardian, threat)
			|| !availableResponder(guardian) || !alive(victim) || !alive(threat)
			|| threat.getMostHated() != victim || !threat.hasAI() || threat.getAI().getAttackTarget() != victim
			|| !GeoEngine.getInstance().canSeeTarget(guardian, threat)) { return null; }
		final var choices = AcademyTactics.trainingSkills(guardian).stream()
			.filter(skill -> PhantomCombatSkillSafety.supportsNpcAggro(skill, guardian.isTransformed()) && ready(guardian, threat, skill)
				&& skill.getTargetList(guardian, false, threat).equals(List.of(threat)))
			.sorted(AcademyTactics.AGGRO_ORDER).toList();
		if (choices.isEmpty()) { return null; }
		guardian.setTarget(threat);
		return threat(guardian, threat, choices, knowledge, null);
	}

	public static Pending recoverFromThreat(Player healer, Player victim, AcademyKnowledge knowledge)
	{
		if (healer.getParty() == null || healer.getParty() != victim.getParty()
			|| !AcademyActors.allies(healer, victim) || !availableResponder(healer) || !alive(victim)
			|| victim.getCurrentHp() >= victim.getMaxRecoverableHp()) { return null; }
		final var skills = AcademyTactics.trainingSkills(healer).stream().filter(skill -> skill.getTargetType() == TargetType.ONE)
			.sorted(Comparator.comparingInt(Skill::getId)).toList();
		return heal(healer, victim, skills, false, knowledge, false);
	}

	private static boolean availableResponder(Player actor)
	{
		return Boolean.getBoolean("phantom.academy.standalone") && AcademyActors.current(actor) && alive(actor)
			&& !actor.isAttackingOrCastingNow() && !actor.isCastingSimultaneouslyNow() && actor.getQueuedSkill() == null;
	}

	private static Pending threat(Player actor, Monster monster, List<Skill> ordered, AcademyKnowledge model, Skill forced)
	{
		if (ordered.isEmpty() || !safeAssistance(actor, monster)) { return null; }
		final var choice = AcademyTactics.aggroChoice(actor, monster, ordered, model);
		final var skill = forced == null ? choice.skill() : forced;
		final var action = new Pending(actor, actor, monster, skill, "AGGRO", false, 0, null);
		action.comparison = forced == null ? choice.comparison() : null;
		try
		{
			AggroWrites.bind(action);
			action.tactical = new PlayerNativeEvidence.CastIdentity(true);
			if (PlayerNativeEvidence.observeTacticalCast(action.owner, monster, skill, action.tactical, () -> actor.useMagic(skill, false, false))) { return action; }
		}
		catch (RuntimeException failure) { action.close(); throw failure; }
		action.close();
		return null;
	}

	/** Selects an opening only for temporary actors, after each alternative passes the native planner's admission. */
	public static LessonOpening lessonOpening(Player actor, Creature target, int first, int second, boolean support,
		Integer forced, AcademyKnowledge knowledge)
	{
		return lessonOpening(actor, target, first, -1, second, -1, support, forced, knowledge);
	}

	public static LessonOpening lessonOpening(Player actor, Creature target, int first, int firstRank, int second, int secondRank,
		boolean support, Integer forced, AcademyKnowledge knowledge)
	{
		return lessonOpening(actor, target, first, firstRank, second, secondRank, support, forced, knowledge, AcademyKnowledge.Product.CHOICE);
	}

	public static LessonOpening lessonOpening(Player actor, Creature target, int first, int firstRank, int second, int secondRank,
		boolean support, Integer forced, AcademyKnowledge knowledge, AcademyKnowledge.Product product)
	{
		return lessonOpening(actor, target, first, firstRank, second, secondRank, support, forced, knowledge, product, null);
	}

	/** For a sealed comparison, check the live relation before putting an action on the native queue. */
	public static LessonOpening lessonOpening(Player actor, Creature target, int first, int firstRank, int second, int secondRank,
		boolean support, Integer forced, AcademyKnowledge knowledge, AcademyKnowledge.Product product, String expectedRelation)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (!openingScene(actor, target, support)) { return refused("OBJECTIVE_OWNERSHIP"); }
		if (forced != null && forced != first && forced != second) { return refused("OBJECTIVE_UNPLANNED_ACTION"); }
		final Skill a = first == 0 ? null : AcademyTactics.trainingSkill(actor, first);
		final Skill b = second == 0 ? null : AcademyTactics.trainingSkill(actor, second);
		if (first > 0 && a == null || second > 0 && b == null || support && (a == null || b == null))
		{ return refused("OBJECTIVE_SKILL_UNAVAILABLE"); }
		if ((first > 0 && firstRank > 0 && !knownRank(actor, a, firstRank))
			|| secondRank > 0 && !knownRank(actor, b, secondRank)) { return refused("OBJECTIVE_SKILL_RANK"); }
		if (!GeoEngine.getInstance().canSeeTarget(actor, target)) { return refused("OBJECTIVE_GEOMETRY"); }
		if (!support) { actor.setTarget(target); }
		if (first == second)
		{ return expectedRelation == null ? singleOpening(actor, target, b, support, knowledge, product == AcademyKnowledge.Product.GROUP)
			: refused("OBJECTIVE_RELATION_REQUIRED"); }
		final String relation = AcademyTactics.policyKey(product, actor, target, a, b, support);
		if (relation.isEmpty()) { return refused("OBJECTIVE_NATIVE_CONTEXT"); }
		if (expectedRelation != null && !expectedRelation.equals(relation))
		{ return new LessonOpening(null, relation, -1, false, false, "OBJECTIVE_RELATION_DRIFT"); }
		if (!support && AcademyTactics.aggro(a) && AcademyTactics.aggro(b) && target instanceof Monster monster)
		{
			if (!safeAssistance(actor, monster) || !ready(actor, target, a) || !ready(actor, target, b)
				|| !a.getTargetList(actor, false, monster).equals(List.of(monster)) || !b.getTargetList(actor, false, monster).equals(List.of(monster)))
			{ return refused("OBJECTIVE_THREAT_NOT_READY"); }
			final var ordered = List.of(a, b).stream().sorted(AcademyTactics.AGGRO_ORDER).toList();
			final var action = threat(actor, monster, ordered, knowledge, forced == null ? null : forced == first ? a : b);
			return action == null ? refused("OBJECTIVE_THREAT_DISPATCH_REFUSED") : new LessonOpening(action, relation, action.skill.getId(),
				action.comparison != null && relation.equals(action.comparison.key()), false, "");
		}
		if (support)
		{
			final Player patient = target.asPlayer();
			if (AcademyTactics.maintenance(a) && AcademyTactics.maintenance(b))
			{
				final var options = List.of(a, b).stream().sorted(Comparator.comparingInt(Skill::getId)).toList();
				final var action = maintenance(actor, patient, options, knowledge, forced == null ? null : forced == first ? a : b, false);
				return action == null ? refused("OBJECTIVE_MAINTENANCE_REFUSED") : new LessonOpening(action, relation, action.skill.getId(),
					action.comparison != null && relation.equals(action.comparison.key()), false, "");
			}
			final int scoreA = PhantomSupportEffectAuthority.partyHealUtility(0, actor, patient, a, false, knowledge).orElse(0);
			final int scoreB = PhantomSupportEffectAuthority.partyHealUtility(0, actor, patient, b, false, knowledge).orElse(0);
			if (scoreA <= 0 || scoreB <= 0 || !ready(actor, target, a) || !ready(actor, target, b))
			{ return refused("OBJECTIVE_SUPPORT_NOT_READY"); }
			final Skill selected = forced == null ? scoreB > scoreA ? b : a : forced == first ? a : b;
			final var comparison = forced == null ? PhantomSupportEffectAuthority.academyHealComparison(actor, patient, selected, knowledge) : null;
			final var action = dispatchHeal(actor, patient, selected, false, knowledge, false, comparison);
			final boolean effect = knowledge != null && action != null && knowledge.contains("HEAL", action.context);
			return action == null ? refused("OBJECTIVE_DISPATCH_REFUSED")
				: new LessonOpening(action, relation, selected.getId(), comparison != null && relation.equals(comparison.key()), effect, "");
		}
		final var planA = openingChoice(actor, target, first, second, first, AcademyKnowledge.empty());
		final var planB = openingChoice(actor, target, first, second, second, AcademyKnowledge.empty());
		if (!openingIs(planA, first) || !openingIs(planB, second)
			|| !planA.current(actor, target) || !planB.current(actor, target)) { return refused("OBJECTIVE_SOLVER_NOT_READY"); }
		final var selected = forced == null || knowledge != null && knowledge.size() > 0 ? openingChoice(actor, target, first, second, forced, knowledge)
			: forced == first ? planA : planB;
		if (!openingIs(selected, first) && !openingIs(selected, second)) { return refused("OBJECTIVE_SOLVER_ABSTAINED"); }
		return dispatchOpening(actor, target, selected, relation, knowledge);
	}

	private static boolean knownRank(Player actor, Skill skill, int rank)
	{
		return skill != null && skill.getLevel() == rank && AcademyTactics.trainingSkill(actor, skill.getId()) == skill;
	}

	private static boolean openingScene(Player actor, Creature target, boolean support)
	{
		return Boolean.getBoolean("phantom.academy.standalone") && AcademyActors.current(actor) && AcademyActors.current(target)
			&& alive(actor) && alive(target) && !actor.isAttackingOrCastingNow() && !actor.isCastingSimultaneouslyNow()
			&& actor.getQueuedSkill() == null && (support ? target instanceof Player ally && AcademyActors.allies(actor, ally)
				: AcademyActors.opponents(actor, target));
	}

	/** Forecasts offensive alternatives after the caller has selected the native target. No dispatch. */
	public static OpeningFrame captureOpening(Player actor, Creature target, int first, int firstRank, int second, int secondRank,
		AcademyKnowledge.Product product)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (first < 0 || second <= first || !openingScene(actor, target, false) || actor.getTarget() != target) { return null; }
		final Skill a = first == 0 ? null : AcademyTactics.trainingSkill(actor, first);
		final Skill b = AcademyTactics.trainingSkill(actor, second);
		if (first > 0 && !knownRank(actor, a, firstRank) || !knownRank(actor, b, secondRank)
			|| AcademyTactics.aggro(a) && AcademyTactics.aggro(b)) { return null; }
		final String relation = AcademyTactics.policyKey(product, actor, target, a, b, false);
		if (relation.isEmpty()) { return null; }
		final var frame = PhantomTacticalDecision.captureTrainingOpening(actor, target, first == 0,
			skill -> (skill == a || skill == b) && offensive(actor, target, skill, target.isPlayer()), AcademyActors::current);
		return frame == null ? null : new OpeningFrame(relation, frame);
	}

	/** Evaluate both currently legal heals with the same roster utility as native lesson dispatch. */
	public static HealingOpening captureHealingOpening(Player actor, Creature target, int first, int firstRank, int second,
		int secondRank, AcademyKnowledge.Product product)
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (first <= 0 || second <= first || !(target instanceof Player patient) || !openingScene(actor, target, true)
			|| !GeoEngine.getInstance().canSeeTarget(actor, target)) { return new HealingOpening(HealingAdmission.OWNER); }
		final var a = AcademyTactics.trainingSkill(actor, first);
		final var b = AcademyTactics.trainingSkill(actor, second);
		if (!knownRank(actor, a, firstRank) || !knownRank(actor, b, secondRank)) { return new HealingOpening(HealingAdmission.RANK); }
		if (!ready(actor, target, a) || !ready(actor, target, b)) { return new HealingOpening(HealingAdmission.CAST); }
		final String relation = AcademyTactics.policyKey(product, actor, target, a, b, true);
		if (relation.isEmpty()) { return new HealingOpening(HealingAdmission.RELATION); }
		final int scoreA = PhantomSupportEffectAuthority.partyHealUtility(0, actor, patient, a, false, AcademyKnowledge.empty()).orElse(0);
		final int scoreB = PhantomSupportEffectAuthority.partyHealUtility(0, actor, patient, b, false, AcademyKnowledge.empty()).orElse(0);
		return new HealingOpening(relation, scoreA, scoreB, scoreA <= 0 || scoreB <= 0 ? HealingAdmission.UTILITY : HealingAdmission.READY);
	}

	private static LessonOpening singleOpening(Player actor, Creature target, Skill skill, boolean support, AcademyKnowledge knowledge, boolean group)
	{
		if (target.isInvul() || !target.isTargetable() || actor.getExpertiseWeaponPenalty() != 0)
		{ return refused("OBJECTIVE_STOCK_CONDITION"); }
		if (support)
		{
			final Player patient = target.asPlayer();
			if (!ready(actor, target, skill) || PhantomSupportEffectAuthority.partyHealUtility(0, actor, patient, skill, false, knowledge).orElse(0) <= 0)
			{ return refused("OBJECTIVE_SUPPORT_NOT_READY"); }
			final var action = dispatchHeal(actor, patient, skill, false, knowledge, false, null, group);
			return action == null ? refused("OBJECTIVE_DISPATCH_REFUSED") : new LessonOpening(action, "", skill.getId(), false,
				knowledge != null && knowledge.contains("HEAL", action.context), "");
		}
		if ((!target.isMonster() && !target.isPlayer()) || !target.isAutoAttackable(actor)
			|| skill != null && (!skill.isDamage() && !AcademyTactics.comparativeControl(skill) || !offensive(actor, target, skill, target.isPlayer())))
		{ return refused("OBJECTIVE_OFFENSE_NOT_READY"); }
		actor.setTarget(target);
		final int id = skill == null ? 0 : skill.getId();
		final var choice = openingChoice(actor, target, id, id, id, knowledge);
		return !openingIs(choice, id) ? refused("OBJECTIVE_SOLVER_NOT_READY") : dispatchOpening(actor, target, choice, "", knowledge);
	}

	private static LessonOpening dispatchOpening(Player actor, Creature target, PhantomTacticalDecision.Choice selected,
		String relation, AcademyKnowledge knowledge)
	{
		final Skill skill = selected.skill();
		final var projection = selected.academy();
		final String mechanic = openingMechanic(skill);
		final var action = new Pending(actor, actor, target, skill, mechanic, target.isPlayer(), projection == null ? 0 : projection.opportunity(),
			projection != null && projection.consulted() ? knowledge : null);
		if (action.dispatchOffense(selected))
		{
			return new LessonOpening(action, relation, skill == null ? 0 : skill.getId(),
				selected.academyComparison() != null && relation.equals(selected.academyComparison().key()), projection != null && projection.consulted(), "");
		}
		action.close();
		return refused("OBJECTIVE_DISPATCH_REFUSED");
	}

	private static String openingMechanic(Skill skill)
	{
		if (skill == null) { return "BASIC"; }
		return !skill.isDamage() || AcademyTactics.comparativeControl(skill) ? "CONTROL" : skill.isMagic() ? "M_DAMAGE" : "P_DAMAGE";
	}

	private static LessonOpening refused(String reason) { return new LessonOpening(null, "", -1, false, false, reason); }

	private static PhantomTacticalDecision.Choice openingChoice(Player actor, Creature target, int first, int second, Integer forced,
		AcademyKnowledge knowledge)
	{
		return PhantomTacticalDecision.chooseTrainingOpening(actor, target, first == 0 && (forced == null || forced == 0),
			skill -> (forced == null ? skill.getId() == first || skill.getId() == second : skill.getId() == forced)
				&& offensive(actor, target, skill, target.isPlayer()), knowledge, AcademyActors::current);
	}

	private static boolean openingIs(PhantomTacticalDecision.Choice choice, int skill)
	{
		return choice != null && choice.decision().first().id() == skill;
	}

	private static Pending heal(Player actor, Player patient, List<Skill> skills, boolean pvp, AcademyKnowledge knowledge, boolean published)
	{
		if (!GeoEngine.getInstance().canSeeTarget(actor, patient)) { return null; }
		int best = 0;
		Skill selected = null;
		for (Skill skill : skills)
		{
			if (!"combat.heal".equals(PhantomSupportEffectAuthority.nativeCapability(skill)) || !ready(actor, patient, skill)) { continue; }
			final var utility = published ? PhantomSupportEffectAuthority.partyHealUtility(actor.getNativeWorkOwner().profileId(), actor, patient, skill)
				: PhantomSupportEffectAuthority.partyHealUtility(0, actor, patient, skill, pvp, knowledge);
			final int score = utility.orElse(0);
			if (score > best) { best = score; selected = skill; }
		}
		if (selected == null || published && !knowledge.contains("HEAL", AcademyTactics.context(actor, patient, pvp, selected))) { return null; }
		return dispatchHeal(actor, patient, selected, pvp, knowledge, published,
			pvp && !AcademyTactics.supportPvp(actor, patient) ? null : PhantomSupportEffectAuthority.academyHealComparison(actor, patient, selected, knowledge));
	}

	private static Pending dispatchHeal(Player actor, Player patient, Skill selected, boolean pvp, AcademyKnowledge knowledge,
		boolean published, AcademyTactics.Comparison comparison)
	{
		return dispatchHeal(actor, patient, selected, pvp, knowledge, published, comparison, false);
	}

	private static Pending dispatchHeal(Player actor, Player patient, Skill selected, boolean pvp, AcademyKnowledge knowledge,
		boolean published, AcademyTactics.Comparison comparison, boolean group)
	{
		if (comparison != null && !comparison.current(actor, patient)) { return null; }
		final var action = new Pending(actor, actor, patient, selected, "HEAL", pvp, 0, knowledge);
		action.comparison = comparison;
		final boolean comparisonReady = !pvp || AcademyTactics.supportPvp(actor, patient);
		action.continued = comparisonReady ? AcademyFollowup.healProposal(actor, patient, selected, knowledge) : null;
		if (comparisonReady && action.continued == null) { action.opened = AcademyFollowup.armTrainingHeal(knowledge, comparison, actor, patient, selected); }
		actor.setTarget(patient);
		boolean dispatched = false;
		try
		{
			if (!pvp && (group || action.continued != null) && actor != patient && selected.getId() == 69 && selected.getTargetType() == TargetType.ONE
				&& selected.getHpConsume() > 0 && selected.getMpConsume() == 0 && selected.getMpInitialConsume() == 0)
			{
				action.healCost = AcademyEffectTrace.open(action.owner, actor, patient, selected, java.util.Set.of(actor, patient), (c, l) -> false);
				action.impact = action.healCost.impact();
			}
			else if (selected.getTargetType() == TargetType.ONE) { action.observeImpact(); }
			dispatched = action.issued(PhantomAreaControl131.castTrainingHeal(actor, selected, patient,
				() -> action.current() && (!published || AcademyTactics.loaded(knowledge)), action::heal, action.opened));
			return dispatched ? action : null;
		}
		finally { if (!dispatched) { action.close(); } }
	}

	private static boolean alive(Creature creature) { return creature.isSpawned() && !creature.isAlikeDead(); }

	private static boolean ready(Player actor, Creature target, Skill skill)
	{
		return AcademyTactics.trainingSkill(actor, skill.getId()) == skill && !actor.isSkillDisabled(skill) && !actor.isAllSkillsDisabled()
			&& !skill.blockedByStockEquipment(actor) && actor.checkDoCastConditions(skill) && skill.checkCondition(actor, target, false, false);
	}

	private static boolean offensive(Player actor, Creature target, Skill skill, boolean pvp)
	{
		final var mode = skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL;
		return skill.getTargetType() == TargetType.ONE && !skill.isAOE() && !skill.isChanneling() && !skill.isSimultaneousCast()
			&& !skill.isTransformation() && !skill.isGMSkill() && !skill.isSuicideAttack() && skill.getFlyType() == null
			// The private worker admits the native form bar above the same single-target effect rules as an ordinary skill.
			&& (pvp ? PhantomPvpSkillSafety.supports(skill, mode, false) : PhantomCombatSkillSafety.supports(skill, mode, false))
			&& (!PhantomPvpSkillSafety.requiresRear(skill) || !actor.isInFrontOf(target)) && ready(actor, target, skill);
	}

	private static boolean actionablePressure(Player actor, List<Player> allies, Creature enemy, List<Skill> skills, boolean pvp)
	{
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(actor.getX(), actor.getY()) || !geo.hasGeo(enemy.getX(), enemy.getY()) || !geo.canSeeTarget(actor, enemy))
		{ return false; }
		if (allies.stream().anyMatch(ally -> alive(ally) && enemy.announcesMagicCastAt(ally))
			&& skills.stream().anyMatch(skill -> roleInterruptSkill(skill) && offensive(actor, enemy, skill, pvp) && immediateTarget(actor, enemy, skill)))
		{ return true; }
		return !pvp && enemy instanceof Monster monster && monster.getMostHated() instanceof Player victim && victim != actor
			&& allies.contains(victim) && canTakePressure(actor, victim) && safeAssistance(actor, monster)
			&& skills.stream().anyMatch(skill -> PhantomCombatSkillSafety.supportsNpcAggro(skill, actor.isTransformed())
				&& ready(actor, enemy, skill) && immediateTarget(actor, enemy, skill));
	}

	public static boolean roleActionSkill(Skill skill) { return skill.isActive() && !skill.isPassive() && !skill.isToggle(); }

	public static boolean roleInterruptSkill(Skill skill)
	{
		return skill.hasEffectType(EffectType.STUN, EffectType.PARALYZE, EffectType.SLEEP, EffectType.MUTE, EffectType.FEAR);
	}

	public static boolean roleMaintenanceSkill(Skill skill)
	{
		return "combat.buff".equals(PhantomSupportEffectAuthority.nativeCapability(skill))
			&& (skill.getTargetType() == TargetType.SELF || skill.getTargetType() == TargetType.ONE);
	}

	private static boolean canTakePressure(Player actor, Player victim)
	{
		final double wounded = victim.getCurrentHp() / Math.max(1, victim.getMaxHp());
		return alive(victim) && wounded < 0.8 && actor.getCurrentHp() / Math.max(1, actor.getMaxHp()) > wounded;
	}

	private static boolean immediateTarget(Player actor, Creature enemy, Skill skill)
	{
		return actor.calculateDistance3D(enemy) <= actor.getMagicalAttackRange(skill)
			&& skill.getTargetList(actor, false, enemy).equals(List.of(enemy));
	}

	private static Pending role(Player actor, List<Player> allies, Creature enemy, List<Skill> skills, boolean pvp,
		RolePolicy policy, AcademyKnowledge knowledge)
	{
		final var geo = GeoEngine.getInstance();
		final var summon = actor.getSummon();
		if (PhantomNativePetRolePolicy.allowAttack(actor, summon) && AcademyActors.current(summon) && alive(summon) && !summon.isBetrayed()
			&& geo.canSeeTarget(summon, enemy) && !summon.isAttackingOrCastingNow())
		{
			final var commands = summon instanceof Servitor ? PhantomCombatLinkedScenarios.commandSkills(summon.getTemplate()) : List.<Skill>of();
			for (Skill skill : commands.stream().sorted(Comparator.comparing(skill -> !disabling(skill))).toList())
			{
				final boolean control = disabling(skill);
				if ((!skill.isDamage() && !control) || !skill.isActive() || skill.getTargetType() != TargetType.ONE || skill.isAOE()
					|| skill.isTransformation() || skill.isSuicideAttack() || skill.isChanneling() || skill.isSimultaneousCast()
					|| skill.getFlyType() != null || summon.isSkillDisabled(skill) || summon.isAllSkillsDisabled()
					|| control && enemy.getEffectList().getBuffInfoBySkillId(skill.getId()) != null
					|| !skill.checkCondition(summon, enemy, false, false) || !skill.getTargetList(summon, false, enemy).equals(List.of(enemy))) { continue; }
				final var action = new Pending(actor, summon, enemy, skill, control ? "CONTROL" : "SUMMON", pvp, 0, null);
				summon.setTarget(enemy);
				if (!control) { action.observeImpact(); }
				if (summon.useMagic(skill, false, false)) { return action; }
				action.close();
			}
			if (summon.getAI().getAttackTarget() != enemy && summon.canAttack(false))
			{
				actor.setTarget(enemy);
				final var action = new Pending(actor, summon, enemy, null, "SUMMON", pvp, 0, null);
				summon.setTarget(enemy);
				action.observeImpact();
				if (action.attackSummon(summon)) { return action; }
				action.close();
			}
		}
		final Summon hostile = pvp && enemy instanceof Player opponent ? opponent.getSummon() : null;
		final boolean canMaintain = !actor.isInCombat() && (!actor.isInParty() || policy == RolePolicy.COMBINED
			|| policy.maintainsParty() && allies.stream().filter(AcademyActions::alive).noneMatch(Creature::isInCombat));
		for (Skill skill : skills)
		{
			if (hostile != null && skill.getTargetType() == TargetType.ENEMY_SUMMON && AcademyActors.opponents(actor, hostile) && alive(hostile)
				&& !hostile.isBetrayed() && skill.getEffects(EffectScope.GENERAL) != null
				&& skill.getEffects(EffectScope.GENERAL).stream().anyMatch(effect -> (effect.getEffectFlags() & EffectFlag.BETRAYED.getMask()) != 0)
				&& geo.canSeeTarget(actor, hostile) && skill.getTargetList(actor, false, hostile).equals(List.of(hostile)) && ready(actor, hostile, skill))
			{
				final var action = new Pending(actor, actor, hostile, skill, "CONTROL", true, 0, null);
				actor.setTarget(hostile);
				if (actor.useMagic(skill, false, false)) { return action; }
				action.close();
			}
			if (!pvp && enemy instanceof Monster monster && monster.getMostHated() instanceof Player victim && victim != actor
				&& allies.contains(victim) && switch (policy)
				{
					case COMBINED -> true;
					case CONTEXTUAL, AGGRO_ADMISSION -> canTakePressure(actor, victim);
					default -> victim.getCurrentHp() < victim.getMaxHp() * 0.8;
				}
				&& PhantomCombatSkillSafety.supportsNpcAggro(skill, actor.isTransformed()) && ready(actor, enemy, skill)
				&& (!policy.checksAggroCapacity() || immediateTarget(actor, enemy, skill))
				&& geo.canSeeTarget(actor, enemy) && safeAssistance(actor, monster))
			{
				final var action = new Pending(actor, actor, monster, skill, "AGGRO", false, 0, null);
				try
				{
					AggroWrites.bind(action);
					actor.setTarget(enemy);
					if (actor.useMagic(skill, false, false)) { return action; }
				}
				catch (RuntimeException failure) { action.close(); throw failure; }
				action.close();
			}
			if (canMaintain && roleMaintenanceSkill(skill) && PhantomSupportEffectAuthority.maintenanceAffordable(actor, skill))
			{
				final var recipient = skill.getTargetType() == TargetType.SELF ? actor : allies.stream().filter(AcademyActions::alive)
					.filter(member -> PhantomSupportEffectAuthority.status(member, skill, 0) == PhantomSupportEffectAuthority.Status.MISSING)
					.findFirst().orElse(actor);
				if (PhantomSupportEffectAuthority.status(recipient, skill, 0) != PhantomSupportEffectAuthority.Status.MISSING
					|| !ready(actor, recipient, skill) || !geo.canSeeTarget(actor, recipient)) { continue; }
				final var action = new Pending(actor, actor, recipient, skill, "BUFF", pvp, 0, null);
				if (PhantomAreaControl131.castSingleSupport(actor, skill, recipient, action::current, current -> current == recipient))
				{ return action; }
				action.close();
			}
		}
		return null;
	}

	private static boolean disabling(Skill skill)
	{
		return skill.hasEffectType(EffectType.STUN, EffectType.ROOT, EffectType.PARALYZE, EffectType.SLEEP, EffectType.MUTE, EffectType.FEAR);
	}

	private static boolean safeAssistance(Player actor, Monster monster)
	{
		final var template = monster.getTemplate();
		if (template.getClans() == null || template.getClans().isEmpty()) { return true; }
		return org.l2jmobius.gameserver.model.World.getInstance().getVisibleObjectsInRange(monster,
			org.l2jmobius.gameserver.model.actor.Attackable.class, template.getClanHelpRange()).stream()
			.filter(other -> other.getTemplate().isClan(template.getClans()))
			.allMatch(other -> AcademyActors.opponents(actor, other));
	}

	/** One native resource observer per private worker, multiplexed by exact owner and NPC spawn. */
	private static final class AggroWrites
	{
		private static final java.util.Map<Integer, Pending> slots = new java.util.HashMap<>();
		private static PlayerNativeEvidence.ResourceObservation observer;

		static synchronized void bind(Pending pending)
		{
			if (observer == null)
			{
				final String key = "phantom.learning131.nonce";
				final String prior = System.getProperty(key);
				try
				{
					System.setProperty(key, java.util.UUID.randomUUID().toString().replace("-", ""));
					observer = PlayerNativeEvidence.observeResourceWrites(_ -> { },
						cast -> commit(cast.actor(), cast.epoch(), cast.instance(), cast.skillId(), cast.skillLevel(),
							cast.switches(), cast.mpBefore() - cast.mpAfter()),
						cast -> commit(cast.actor(), cast.epoch(), cast.instance(), cast.skillId(), cast.skillLevel(), cast.switches(), 0));
				}
				finally { if (prior == null) { System.clearProperty(key); } else { System.setProperty(key, prior); } }
			}
			if (slots.putIfAbsent(pending.actor.getObjectId(), pending) != null) { throw new IllegalStateException("Actor already awaiting aggro"); }
		}

		private static synchronized void commit(int actorId, long epoch, int instance, int skillId, int rank,
			List<PlayerNativeEvidence.NpcAggroSwitch> switches, double spent)
		{
			final var p = slots.get(actorId);
			if (p == null || epoch != p.owner.epoch() || instance != p.actor.getInstanceId() || !p.current()
				|| skillId != p.skill.getId() || rank != p.skill.getLevel() || !(p.target instanceof Monster monster)
				|| monster.getMostHated() != p.actor || !monster.hasAI() || monster.getAI().getAttackTarget() != p.actor) { return; }
			if (switches.stream().anyMatch(change -> change.target().equals(monster.getNativeEvidenceTarget())
				&& p.previousHate instanceof Player previous && change.formerAlly() == previous.getObjectId()
				&& previous.getNativeWorkOwner() != null && previous.getNativeWorkOwner().epoch() == change.formerEpoch()))
			{
				p.aggro = new Receipt("AGGRO", p.context, p.actor.getObjectId(), monster.getObjectId(), p.skill.getId(), 1, 0,
					spent, true, false, spent > 0 ? "exact-native-aggro-switch-and-mp" : "exact-native-aggro-switch-zero-cost",
					p.actor.getObjectId(), p.owner.epoch(), 0, 0, 0);
			}
		}

		static synchronized void retire(Pending p)
		{
			slots.remove(p.actor.getObjectId(), p);
			if (slots.isEmpty() && observer != null) { observer.close(); observer = null; }
		}
	}

	private static Pending move(Player actor, Creature enemy, boolean pvp, Location destination)
	{
		if (actor.isMovementDisabled() || actor.calculateDistance2D(destination) < 8 || !arenaPath(actor, destination))
		{ return null; }
		final var action = new Pending(actor, actor, enemy, null, "MOVE", pvp, 0, null);
		action.destination = destination;
		actor.getAI().setIntention(Intention.MOVE_TO, destination);
		return action;
	}

	public static boolean arenaPath(Creature actor, Location destination)
	{
		final var zones = ZoneManager.getInstance();
		final var arena = zones.getZone(actor, ArenaZone.class);
		final double distance = actor.calculateDistance2D(destination);
		if (arena == null || distance > 1200 || Math.abs(actor.getZ() - destination.getZ()) > 128
			|| !GeoEngine.getInstance().canMoveToTarget(actor.getX(), actor.getY(), actor.getZ(), destination.getX(), destination.getY(), destination.getZ(), actor.getInstanceId())) { return false; }
		final int steps = Math.max(1, (int) Math.ceil(distance / 16));
		for (int i = 1; i <= steps; i++)
		{
			final int x = actor.getX() + (destination.getX() - actor.getX()) * i / steps;
			final int y = actor.getY() + (destination.getY() - actor.getY()) * i / steps;
			final int z = actor.getZ() + (destination.getZ() - actor.getZ()) * i / steps;
			if (!arena.isInsideZone(x, y, z) || zones.getZone(x, y, z, PeaceZone.class) != null
				|| zones.getZone(x, y, z, org.l2jmobius.gameserver.model.zone.type.OlympiadStadiumZone.class) != null) { return false; }
		}
		return true;
	}

	public static final class Pending implements AutoCloseable
	{
		private final Player actor;
		private final Creature source, target;
		private final PlayerNativeWork.Owner owner;
		private final int formId;
		private final Skill skill;
		private final String mechanic, context;
		private final boolean applied;
		private final double initialMp;
		private final int initialX, initialY, initialZ;
		private final long expiry = System.nanoTime() + 9_000_000_000L;
		private final BuffInfo previousEffect;
		private final Creature previousHate;
		private final double opportunity;
		private AcademyImpact impact;
		private AcademyEffectTrace healCost;
		private AcademyFollowup opened, continued;
		private AcademyTactics.Comparison comparison;
		private PlayerNativeEvidence.CastIdentity tactical;
		private boolean attackCommand;
		private volatile Receipt healed;
		private volatile Receipt aggro;
		private Location destination;
		private Receipt terminal;

		private Pending(Player actor, Creature source, Creature target, Skill skill, String mechanic, boolean pvp,
			double opportunity, AcademyKnowledge learned)
		{
			this.actor = actor;
			this.source = source;
			this.target = target;
			this.skill = skill;
			this.mechanic = mechanic;
			this.opportunity = opportunity;
			context = switch (mechanic)
			{
				case "BASIC", "P_DAMAGE", "M_DAMAGE", "HEAL" -> AcademyTactics.context(actor, target, pvp, skill);
				default -> AcademyTactics.observationContext(pvp, AcademyTactics.formId(actor));
			};
			applied = learned != null && learned.factor(mechanic, context) != 1;
			owner = actor.getNativeWorkOwner();
			formId = AcademyTactics.formId(actor);
			previousEffect = skill == null ? null : target.getEffectList().getBuffInfoBySkillId(skill.getId());
			previousHate = target instanceof Monster mob ? mob.getMostHated() : null;
			initialMp = source.getCurrentMp();
			initialX = actor.getX();
			initialY = actor.getY();
			initialZ = actor.getZ();
		}

		private boolean current()
		{
			return AcademyActors.current(actor) && AcademyTactics.formId(actor) == formId && AcademyActors.current(target) && AcademyActors.current(source)
				&& actor.getNativeWorkOwner() == owner && owner.isCurrent() && !owner.sealed() && source.getInstanceId() == target.getInstanceId()
				&& (mechanic.equals("HEAL") || mechanic.equals("BUFF") || mechanic.equals("POTION")
					? target instanceof Player ally && AcademyActors.allies(actor, ally) : AcademyActors.opponents(actor, target))
				&& (source == actor || source instanceof Summon summon && !summon.isBetrayed() && PhantomNativePetRolePolicy.allowAttack(actor, summon))
				&& (skill == null || mechanic.equals("POTION") || source != actor || AcademyTactics.trainingSkill(actor, skill.getId()) == skill);
		}

		private void observeImpact() { impact = AcademyImpact.open(owner, source, target, skill); }

		public boolean continues(Pending opening) { return opening != null && continued != null && continued == opening.opened; }

		public int skillRank() { return skill == null ? 0 : skill.getLevel(); }

		private boolean issued(boolean accepted)
		{
			if (accepted && continued != null) { continued.consumed(actor); }
			return accepted;
		}

		private boolean attackSummon(Summon summon)
		{
			attackCommand = true;
			summon.doSummonAttack(target);
			return summon.getAI().getAttackTarget() == target;
		}

		private boolean dispatchOffense(PhantomTacticalDecision.Choice choice)
		{
			if (!current() || !choice.current(actor, target) || !target.isAutoAttackable(actor)) { return false; }
			actor.setTarget(target);
			comparison = choice.academyComparison();
			continued = choice.academyFollowup();
			if (continued == null) { opened = AcademyFollowup.armTraining(choice, actor, target); }
			if (skill == null)
			{
				observeImpact();
				attackCommand = true;
				actor.getAI().setIntention(Intention.ATTACK, target);
				return issued(actor.isAttackingNow() || actor.getAI().getAttackTarget() == target || impact.settlement() != null);
			}
			if (!ready(actor, target, skill) || !skill.getTargetList(actor, false, target).equals(List.of(target))) { return false; }
			if (mechanic.equals("CONTROL") && AcademyTactics.comparativeControl(skill))
			{
				tactical = new PlayerNativeEvidence.CastIdentity(true);
				return issued(PlayerNativeEvidence.observeTacticalCast(owner, target, skill, tactical, () -> actor.useMagic(skill, false, false)));
			}
			if (skill.isDamage()) { observeImpact(); }
			return issued(actor.useMagic(skill, false, false));
		}

		private void heal(double recovered, double expected)
		{
			if (current())
			{
				healed = result(recovered, expected, true,
					skill.getTargetType() == TargetType.PARTY ? "native-party-heal-aggregate" : "exact-native-heal-write");
			}
		}

		private Receipt result(double amount, double expected, boolean verified, String reason)
		{
			return new Receipt(mechanic, context, source.getObjectId(), target.getObjectId(), skill == null ? 0 : skill.getId(),
				amount, expected, impact == null ? Math.max(0, initialMp - source.getCurrentMp()) : impact.mpSpent(), verified, applied && verified, reason,
				actor.getObjectId(), owner.epoch(), 0, 0, 0);
		}

		private Receipt impactReceipt(AcademyImpact.Settlement settlement)
		{
			final String reason = switch (settlement.outcome())
			{
				case EFFECT -> skill == null ? "native-hit-pool-write" : "native-cast-pool-write";
				case MISS -> "native-attack-evaded";
				case CONTACT -> skill == null ? "native-contact-without-pool-write" : "native-cast-without-pool-write";
			};
			final boolean compatible = settlement.conditional() && context.contains(":SS:") == settlement.soulshot();
			return new Receipt(mechanic, context, source.getObjectId(), target.getObjectId(), skill == null ? 0 : skill.getId(),
				settlement.hp() + settlement.cp(), compatible ? opportunity : 0, settlement.mp(), true,
				applied && settlement.outcome() == AcademyImpact.Outcome.EFFECT, reason,
				actor.getObjectId(), owner.epoch(), settlement.hp(), settlement.cp(), settlement.submitted());
		}

		/** Returns null until the native event is observed or its deadline expires. */
		public Receipt poll()
		{
			if (terminal != null) { return terminal; }
			if (!current()) { return finish(result(0, 0, false, "owner-or-target-expired")); }
			if (healed != null) { return finish(healed); }
			if (aggro != null) { return finish(aggro); }
			if (tactical != null && tactical.bound() && tactical.tactical() != null
				&& (!mechanic.equals("AGGRO") || target instanceof Monster mob && mob.getMostHated() != actor))
			{
				final var effect = tactical.tactical();
				return finish(result(effect == PlayerNativeEvidence.TacticalEffect.COMPLETED ? 0 : 1, 0, true,
					switch (effect) { case APPLIED -> "native-control-attached"; case INTERRUPTED -> "native-cast-interrupted"; case COMPLETED -> "native-cast-completed"; }));
			}
			final var settlement = impact == null ? null : impact.settlement();
			if (settlement != null) { return finish(impactReceipt(settlement)); }
			if (tactical == null && skill != null && (mechanic.equals("BUFF") || mechanic.equals("CONTROL") || mechanic.equals("POTION")))
			{
				final var effect = target.getEffectList().getBuffInfoBySkillId(skill.getId());
				if (effect != null && effect != previousEffect && effect.isInUse() && effect.getSkill() == skill
					&& effect.getEffector() == source && effect.getEffected() == target
					&& (skill.getTargetType() != TargetType.ENEMY_SUMMON || target.isBetrayed()))
				{ return finish(result(1, 0, true, mechanic.equals("POTION") ? "native-item-debit-and-effect" : "native-effect-attached")); }
			}
			if (destination != null && actor.calculateDistance2D(initialX, initialY, initialZ) >= 8
				&& actor.calculateDistance2D(destination) < Math.hypot(initialX - destination.getX(), initialY - destination.getY()))
			{ return finish(result(actor.calculateDistance2D(initialX, initialY, initialZ), 0, true, "native-movement")); }
			if (!alive(actor) || !alive(target) || System.nanoTime() >= expiry)
			{ return finish(result(0, 0, false, "no-settled-native-effect")); }
			return null;
		}

		private Receipt finish(Receipt receipt)
		{
			if (opened != null && receipt.verified() && receipt.amount() > 0 && !mechanic.equals("HEAL"))
			{ opened.trainingSettled(actor, target, skill); }
			terminal = receipt;
			close();
			return terminal;
		}

		public double unsettledNativeMp() { return impact == null ? 0 : impact.mpSpent(); }

		/** Only the debit made by this cast counts. Damage received while casting cannot pay for a heal. */
		public double paidHealHp(Receipt receipt)
		{
			if (healCost == null || receipt != terminal || receipt == null || !receipt.verified() || receipt.amount() <= 0
				|| !receipt.reason().equals("exact-native-heal-write") || receipt.targetId() != target.getObjectId()) { return 0; }
			final var costs = healCost.atoms().stream().filter(a -> a.phase().equals("DEBIT") && a.operation().equals("HP_COST")
				&& a.skillId() == receipt.skillId() && a.rank() == skill.getLevel() && a.ownerEpoch() == receipt.ownerEpoch()
				&& a.ownerId() == receipt.ownerId() && a.sourceId() == receipt.actorId() && a.targetId() == receipt.actorId()).toList();
			if (costs.size() != 1) { return 0; }
			final var cost = costs.getFirst();
			return Math.abs(cost.before() - cost.after() - skill.getHpConsume()) <= 1e-6 ? skill.getHpConsume() : 0;
		}

		@Override public void close()
		{
			if (healCost != null) { healCost.close(); }
			else if (impact != null) { impact.close(); }
			if ("AGGRO".equals(mechanic)) { AggroWrites.retire(this); }
			if (terminal == null) { terminal = result(0, 0, false, "retired"); }
			if (attackCommand && current() && source.hasAI() && source.getAI().getIntention() == Intention.ATTACK && source.getAI().getAttackTarget() == target)
			{ source.getAI().setIntention(Intention.IDLE); }
		}
	}

	private AcademyActions() { }
}
