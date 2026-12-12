package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.TrainingFrame;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;

/** Model hypotheses from the existing stock AI. This type cannot be encoded as a native action or learned row. */
final class AcademyTacticalProjection
{
	static final String SCHEMA = "ACADEMY_TACTICAL_PROJECTION/1";

	enum Scope { HOSTILE_OPENING, NATIVE_SUPPORT, NATIVE_THREAT, INDEPENDENT_BLIND, NATIVE_ONLY }
	enum Status { PROJECTED, NATIVE_ONLY, UNAVAILABLE_FRAME, TRUNCATED_THREAT, INELIGIBLE_ARM, INCOMPLETE_SEARCH }
	record Input(String driver, String relation, TrainingFrame frame) { }
	record Comparison(Status status, PhantomTacticalCombat.Decision stock, PhantomTacticalCombat.Forecast first,
		PhantomTacticalCombat.Forecast second)
	{
		double difference() { return status == Status.PROJECTED ? second.score() - first.score() : Double.NaN; }
	}

	static boolean paired(Objective objective)
	{
		return objective.adaptive() && objective.product() != AcademyKnowledge.Product.EFFECT;
	}

	static Scope scope(Objective objective)
	{
		if (!paired(objective)) { return Scope.NATIVE_ONLY; }
		if (!objective.blindFixturePin().isEmpty()) { return Scope.INDEPENDENT_BLIND; }
		if (objective.support()) { return Scope.NATIVE_SUPPORT; }
		if (objective.effect().equals("AGGRO")) { return Scope.NATIVE_THREAT; }
		return Scope.HOSTILE_OPENING;
	}

	static Input capture(Objective objective, Player actor, Creature target)
	{
		if (scope(objective) != Scope.HOSTILE_OPENING) { return null; }
		final var source = AcademyActions.captureOpening(actor, target, objective.first(), objective.firstRank(),
			objective.second(), objective.secondRank(), objective.product());
		if (source == null || !AcademyKnowledge.policyRelation(objective.product(), source.relation())) { return null; }
		final var actions = source.frame().actions().stream().filter(a -> a.id() == objective.first() || a.id() == objective.second()).toList();
		return new Input(objective.id(), source.relation(), new TrainingFrame(source.frame().scene(), actions));
	}

	static Comparison evaluate(Objective objective, Input input)
	{
		if (scope(objective) != Scope.HOSTILE_OPENING) { return refused(Status.NATIVE_ONLY); }
		if (input == null || !input.driver().equals(objective.id())
			|| !AcademyKnowledge.policyRelation(objective.product(), input.relation())) { return refused(Status.UNAVAILABLE_FRAME); }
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
		if (stock.budgetLimited() || first.decision().budgetLimited() || second.decision().budgetLimited()
			|| !Double.isFinite(first.score()) || !Double.isFinite(second.score()))
		{ return refused(Status.INCOMPLETE_SEARCH); }
		return new Comparison(Status.PROJECTED, stock, first, second);
	}

	private static Comparison refused(Status status) { return new Comparison(status, null, null, null); }

	private AcademyTacticalProjection() { }
}
