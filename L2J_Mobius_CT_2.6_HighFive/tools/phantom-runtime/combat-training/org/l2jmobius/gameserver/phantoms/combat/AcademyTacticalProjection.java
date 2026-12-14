package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.TrainingFrame;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Model hypotheses from the existing stock AI. This type cannot be encoded as a native action or learned row. */
final class AcademyTacticalProjection
{
	static final String SCHEMA = "ACADEMY_TACTICAL_PROJECTION/3";

	enum Scope { HOSTILE_OPENING, HEALING_OPENING, NATIVE_SUPPORT, NATIVE_THREAT, INDEPENDENT_BLIND, NATIVE_ONLY }
	enum Status { PROJECTED, NATIVE_ONLY, UNAVAILABLE_FRAME, TRUNCATED_THREAT, INELIGIBLE_ARM, INCOMPLETE_SEARCH,
		HEAL_OWNER, HEAL_RANK, HEAL_CAST, HEAL_RELATION, HEAL_UTILITY }
	enum PressureStatus { SINGLE_OPPONENT, ROSTER_UNAVAILABLE, ORDER_CHANGES, SAME_ORDER_IN_TESTED_SCENARIOS, CURRENT_HEALING_ROSTER }
	record Input(String driver, String relation, TrainingFrame frame, List<PhantomTacticalCombat.Source> rosterSources,
		AcademyActions.HealingOpening healing)
	{
		Input { rosterSources = List.copyOf(rosterSources); }

		Input(String driver, String relation, TrainingFrame frame, List<PhantomTacticalCombat.Source> rosterSources)
		{
			this(driver, relation, frame, rosterSources, null);
		}
	}
	record Pressure(PressureStatus status, PhantomTacticalCombat.Forecast first, PhantomTacticalCombat.Forecast second)
	{
		double difference() { return first == null || second == null ? Double.NaN : second.score() - first.score(); }
	}
	record Comparison(Status status, PhantomTacticalCombat.Decision stock, PhantomTacticalCombat.Forecast first,
		PhantomTacticalCombat.Forecast second, Pressure pressure, double roleDifference)
	{
		Comparison(Status status, PhantomTacticalCombat.Decision stock, PhantomTacticalCombat.Forecast first,
			PhantomTacticalCombat.Forecast second, Pressure pressure)
		{
			this(status, stock, first, second, pressure, Double.NaN);
		}

		double difference()
		{
			return status != Status.PROJECTED ? Double.NaN : Double.isFinite(roleDifference) ? roleDifference : second.score() - first.score();
		}
	}

	static boolean paired(Objective objective)
	{
		return objective.adaptive() && objective.product() != AcademyKnowledge.Product.EFFECT;
	}

	static Scope scope(Objective objective)
	{
		if (!paired(objective)) { return Scope.NATIVE_ONLY; }
		if (!objective.blindFixturePin().isEmpty()) { return Scope.INDEPENDENT_BLIND; }
		if (objective.effect().equals("HEAL")) { return Scope.HEALING_OPENING; }
		if (objective.support()) { return Scope.NATIVE_SUPPORT; }
		if (objective.effect().equals("AGGRO")) { return Scope.NATIVE_THREAT; }
		return Scope.HOSTILE_OPENING;
	}

	static boolean projectableOpening(Objective objective)
	{
		final var scope = scope(objective);
		return scope == Scope.HOSTILE_OPENING || scope == Scope.HEALING_OPENING;
	}

	static boolean rosterReaction(Objective objective)
	{
		return scope(objective) == Scope.HOSTILE_OPENING && objective.rightSize() > 1;
	}

	static boolean admitsDirection(double difference, PressureStatus status)
	{
		return Double.isFinite(difference) && difference != 0d
			&& (status == PressureStatus.SINGLE_OPPONENT || status == PressureStatus.SAME_ORDER_IN_TESTED_SCENARIOS
				|| status == PressureStatus.CURRENT_HEALING_ROSTER);
	}

	/** Choice consumed by the native opening only after the current frame has been captured. */
	static int preferredOpening(Objective objective, Comparison projection)
	{
		if (projection.status() != Status.PROJECTED || !admitsDirection(projection.difference(), projection.pressure().status())) { return -1; }
		return projection.difference() > 0 ? objective.second() : objective.first();
	}

	static Input capture(Objective objective, Player actor, Creature target, List<? extends Creature> opponents)
	{
		if (!projectableOpening(objective)) { return null; }
		if (scope(objective) == Scope.HEALING_OPENING)
		{
			final var opening = AcademyActions.captureHealingOpening(actor, target, objective.first(), objective.firstRank(),
				objective.second(), objective.secondRank(), objective.product());
			return new Input(objective.id(), opening.relation(), null, List.of(), opening);
		}
		final var source = AcademyActions.captureOpening(actor, target, objective.first(), objective.firstRank(),
			objective.second(), objective.secondRank(), objective.product());
		if (source == null || !AcademyKnowledge.policyRelation(objective.product(), source.relation())) { return null; }
		final var actions = source.frame().actions().stream().filter(a -> a.id() == objective.first() || a.id() == objective.second()).toList();
		final var pressure = rosterReaction(objective)
			? PhantomTacticalDecision.captureTrainingPressure(actor, target, opponents, AcademyActors::current) : List.<PhantomTacticalCombat.Source>of();
		return new Input(objective.id(), source.relation(), new TrainingFrame(source.frame().scene(), actions), pressure);
	}

	static Comparison evaluate(Objective objective, Input input)
	{
		if (!projectableOpening(objective)) { return refused(Status.NATIVE_ONLY); }
		if (input == null || !input.driver().equals(objective.id())) { return refused(Status.UNAVAILABLE_FRAME); }
		if (scope(objective) == Scope.HEALING_OPENING)
		{
			final var healing = input.healing();
			if (healing == null || !healing.relation().equals(input.relation())) { return refused(Status.UNAVAILABLE_FRAME); }
			if (healing.admission() != AcademyActions.HealingAdmission.READY)
			{ return refused(Status.valueOf("HEAL_" + healing.admission().name())); }
			if (!AcademyKnowledge.policyRelation(objective.product(), input.relation())
				|| healing.firstUtility() <= 0 || healing.secondUtility() <= 0) { return refused(Status.INELIGIBLE_ARM); }
			return new Comparison(Status.PROJECTED, null, null, null, new Pressure(PressureStatus.CURRENT_HEALING_ROSTER, null, null),
				(double) healing.secondUtility() - healing.firstUtility());
		}
		if (input.frame() == null || !AcademyKnowledge.policyRelation(objective.product(), input.relation()))
		{ return refused(Status.UNAVAILABLE_FRAME); }
		final var scene = input.frame().scene();
		// Only run this compiled hypothesis when the same solver observed an untruncated threat set.
		if (scene.truncated()) { return refused(Status.TRUNCATED_THREAT); }
		final List<PhantomTacticalCombat.Action> actions = input.frame().actions();
		if (actions.size() != 2 || actions.stream().noneMatch(a -> a.id() == objective.first())
			|| actions.stream().noneMatch(a -> a.id() == objective.second())
			|| actions.stream().anyMatch(a -> !a.ready() || !a.projectable() || a.effects().stream()
				.anyMatch(effect -> effect.kind() == PhantomTacticalCombat.Kind.UNKNOWN)))
		{ return refused(Status.INELIGIBLE_ARM); }
		// The beam keeps its own depth, width and expansion limit. A captured frame has no live clock.
		final var stock = PhantomTacticalCombat.choose(scene, actions, () -> 0L, 1L);
		final var first = PhantomTacticalCombat.forecast(scene, actions, objective.first(), () -> 0L, 1L);
		final var second = PhantomTacticalCombat.forecast(scene, actions, objective.second(), () -> 0L, 1L);
		if (first == null || second == null) { return refused(Status.INELIGIBLE_ARM); }
		if (stock.budgetLimited() || !complete(first) || !complete(second))
		{ return refused(Status.INCOMPLETE_SEARCH); }
		return new Comparison(Status.PROJECTED, stock, first, second, pressure(objective, input, second.score() - first.score()));
	}

	private static Pressure pressure(Objective objective, Input input, double nominal)
	{
		if (!rosterReaction(objective)) { return new Pressure(PressureStatus.SINGLE_OPPONENT, null, null); }
		final var sources = input.rosterSources();
		if (sources.size() != objective.rightSize() || sources.stream().filter(PhantomTacticalCombat.Source::primary).count() != 1
			|| sources.stream().anyMatch(s -> !s.incoming()))
		{ return new Pressure(PressureStatus.ROSTER_UNAVAILABLE, null, null); }
		final var scene = input.frame().scene();
		// Treat all members of the scene roster as incoming, using their actual positions and stock projections.
		// This is a second model scenario, not a bound or an assertion that this reaction occurs.
		final var engaged = new PhantomTacticalCombat.Scene(scene.hp(), scene.maximumHp(), scene.cp(), scene.mp(), scene.maximumMp(),
			scene.charges(), scene.souls(), scene.targetHp(), scene.maximumTargetHp(), scene.targetRegen(), scene.outgoingDps(),
			scene.pvp(), false, sources, scene.maximumRecoverableHp());
		final var first = PhantomTacticalCombat.forecast(engaged, input.frame().actions(), objective.first(), () -> 0L, 1L);
		final var second = PhantomTacticalCombat.forecast(engaged, input.frame().actions(), objective.second(), () -> 0L, 1L);
		if (!complete(first) || !complete(second)) { return new Pressure(PressureStatus.ROSTER_UNAVAILABLE, null, null); }
		final var status = Math.signum(nominal) == Math.signum(second.score() - first.score())
			? PressureStatus.SAME_ORDER_IN_TESTED_SCENARIOS : PressureStatus.ORDER_CHANGES;
		return new Pressure(status, first, second);
	}

	private static boolean complete(PhantomTacticalCombat.Forecast forecast)
	{
		return forecast != null && !forecast.decision().budgetLimited() && Double.isFinite(forecast.score());
	}

	private static Comparison refused(Status status) { return new Comparison(status, null, null, null, null); }

	private AcademyTacticalProjection() { }
}
