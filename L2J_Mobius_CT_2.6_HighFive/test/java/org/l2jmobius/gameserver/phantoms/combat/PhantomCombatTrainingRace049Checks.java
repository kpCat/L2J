package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;

/** Focused checks for look boundaries, sparse matched evidence, and conservative verdicts. */
public final class PhantomCombatTrainingRace049Checks
{
	private static final int[] ACTIONS = { 0, 11, 12 };
	private static final String PROOF = "a".repeat(64);

	public static void main(String[] args)
	{
		prunesOneArmAndKeepsDirectEvidence();
		doesNotCertifyByTransitivity();
		keepsEquivalenceSeparateFromUncertainty();
		System.out.println("049 adaptive race: PASS");
	}

	private static void prunesOneArmAndKeepsDirectEvidence()
	{
		final var rows = new ArrayList<List<Arm>>();
		for (int round = 0; round < 16; round++)
		{ rows.add(List.of(kill(0), kill(11), dead(12))); }
		final var start = CombatTrainingRace.all(3);
		final var atEight = CombatTrainingRace.evaluate(rows.subList(0, 8), ACTIONS, start);
		check(atEight.survivors().equals(start), "eight discordances do not clear multiplicity bound");
		final var atSixteen = CombatTrainingRace.evaluate(rows, ACTIONS, start);
		check(atSixteen.verdict().status() == Status.RUNNING && atSixteen.survivors().cardinality() == 2
			&& !atSixteen.survivors().get(2) && start.cardinality() == 3, "one losing arm is removed before the cell closes");
		for (int round = 16; round < 32; round++)
		{ rows.add(Arrays.asList(kill(0), dead(11), null)); }
		final var atThirtyTwo = CombatTrainingRace.evaluate(rows, ACTIONS, atSixteen.survivors());
		check(atThirtyTwo.verdict().status() == Status.PREFERRED && atThirtyTwo.verdict().preferred() == 0,
			"joint prefix retains direct evidence against the removed tactic");
		rows.set(24, List.of(kill(0), dead(11), dead(12)));
		try
		{
			CombatTrainingRace.evaluate(rows, ACTIONS, atSixteen.survivors());
			throw new AssertionError("removed arm resumed within the same frozen cell");
		}
		catch (IllegalArgumentException expected) { /* Replay must reject resurrection of a removed arm. */ }
	}

	private static void doesNotCertifyByTransitivity()
	{
		final var rows = new ArrayList<List<Arm>>();
		for (int round = 0; round < 16; round++)
		{ rows.add(List.of(kill(0), round < 8 ? kill(11) : dead(11), dead(12))); }
		final var atSixteen = CombatTrainingRace.evaluate(rows, ACTIONS, CombatTrainingRace.all(3));
		check(!atSixteen.survivors().get(2) && atSixteen.survivors().get(1), "only the proved loser can leave");
		for (int round = 16; round < 32; round++)
		{ rows.add(Arrays.asList(dead(0), kill(11), null)); }
		final var atThirtyTwo = CombatTrainingRace.evaluate(rows, ACTIONS, atSixteen.survivors());
		check(atThirtyTwo.verdict().status() == Status.RUNNING && atThirtyTwo.survivors().cardinality() == 2,
			"an uncertain contest is retained");
		for (int round = 32; round < 64; round++)
		{ rows.add(Arrays.asList(dead(0), kill(11), null)); }
		final var atCap = CombatTrainingRace.evaluate(rows, ACTIONS, atThirtyTwo.survivors());
		check(atCap.verdict().status() == Status.BUDGET_INCONCLUSIVE && atCap.verdict().preferred() == -1,
			"the new leader has insufficient direct evidence against the removed arm");
	}

	private static void keepsEquivalenceSeparateFromUncertainty()
	{
		final var rows = new ArrayList<List<Arm>>();
		for (int round = 0; round < 64; round++) { rows.add(List.of(kill(0), kill(11))); }
		final int[] actions = { 0, 11 };
		final var active = CombatTrainingRace.all(actions.length);
		check(CombatTrainingRace.evaluate(rows.subList(0, 32), actions, active).verdict().status() == Status.RUNNING,
			"zero observed difference at 32 is insufficient evidence of equivalence");
		check(CombatTrainingRace.evaluate(rows, actions, active).verdict().status() == Status.EQUIVALENT,
			"simultaneous upper bound is small enough at 64");
		rows.set(0, List.of(kill(0), new Arm(Outcome.KILL, 11, 500, 50, 20, 0, 0, PROOF)));
		check(CombatTrainingRace.evaluate(rows, actions, active).verdict().status() == Status.BUDGET_INCONCLUSIVE,
			"opposing time and health deltas cannot disappear into an equivalence claim");
	}

	private static Arm kill(int action) { return new Arm(Outcome.KILL, action, 1000, 100, 20, 0, 0, PROOF); }

	private static Arm dead(int action) { return new Arm(Outcome.DEATH, action, 1000, 0, 0, 10, 0, PROOF); }

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
