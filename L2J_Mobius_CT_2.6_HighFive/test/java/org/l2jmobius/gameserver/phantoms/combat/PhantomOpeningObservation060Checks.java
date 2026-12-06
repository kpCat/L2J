package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningObservation060.ActionFact;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningObservation060.ActionState;

public final class PhantomOpeningObservation060Checks
{
	public static void main(String[] args) throws Exception
	{
		final var actions = new ArrayList<>(List.of(new ActionFact(0, 0, false, ActionState.READY),
			new ActionFact(1177, 1, true, ActionState.READY)));
		require("ALTERNATIVES_CONTROLLER_RESTRICTED".equals(PhantomOpeningObservation060.alternativeRefusal(actions)));
		actions.set(0, new ActionFact(0, 0, false, ActionState.OUT_OF_RANGE));
		require("NO_SECOND_NATIVE_READY_ACTION".equals(PhantomOpeningObservation060.alternativeRefusal(actions)));
		actions.set(0, new ActionFact(3, 3, true, ActionState.REUSE));
		require("ALTERNATIVES_TEMPORARILY_UNAVAILABLE".equals(PhantomOpeningObservation060.alternativeRefusal(actions)));
		actions.set(0, new ActionFact(16, 1, true, ActionState.UNMODELED));
		require("ALTERNATIVES_NATIVE_OR_MODEL_UNPROVEN".equals(PhantomOpeningObservation060.alternativeRefusal(actions)));
		actions.set(0, new ActionFact(0, 0, true, ActionState.READY));
		require(PhantomOpeningObservation060.alternativeRefusal(actions) == null);
		System.out.println("060 factual alternatives: controller, reach, reuse, unsupported and native-ready controls passed");
	}

	private static void require(boolean condition)
	{
		if (!condition) { throw new AssertionError("Opening alternatives"); }
	}
}
