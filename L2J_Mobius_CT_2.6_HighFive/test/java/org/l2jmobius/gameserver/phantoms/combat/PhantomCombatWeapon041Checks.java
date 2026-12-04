package org.l2jmobius.gameserver.phantoms.combat;

import java.util.UUID;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.ActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;

/** Action identity and stock-backed campaign contracts for 041. */
public final class PhantomCombatWeapon041Checks
{
	public static void main(String[] args) throws Exception
	{
		final var basic = Skill.basicAttack(42);
		final var skill = new Skill(3, 1, 42);
		check(basic.kind() == ActionKind.BASIC_ATTACK && skill.kind() == ActionKind.SKILL, "Explicit action kinds");
		check(!basic.equals(skill), "Basic action aliases a skill");
		final var episode = new Episode(UUID.randomUUID(), 1, 1, 2, 0, 1);
		final var context = new PhantomCombatKnowledge.Context(PhantomCombatKnowledge.GRADED_TRAINING_ROUTE,
			0, 1, 1, 20003, -1, 0, 0, PhantomCombatKnowledge.Effects.EMPTY, null, 0);
		final var basicReceipt = PhantomCombatKnowledgeStore.Receipt.of(Sample.simulated(episode, 1, basic, context, 5, 4, 1));
		final var skillReceipt = PhantomCombatKnowledgeStore.Receipt.of(Sample.simulated(episode, 1, skill, context, 5, 4, 1));
		check(basicReceipt.valid() && skillReceipt.valid() && !basicReceipt.equals(skillReceipt), "Receipt action identity");
		final var nativeReceipt = PhantomCombatKnowledgeStore.Receipt.of(Sample.nativeDamage(episode, 1, basic, context, 5, 4, 1));
		check(nativeReceipt.valid() && !basicReceipt.equals(nativeReceipt), "Receipt source isolation");
		final var anotherWeapon = PhantomCombatKnowledgeStore.Receipt.of(Sample.simulated(episode, 1, Skill.basicAttack(43), context, 5, 4, 1));
		check(anotherWeapon.valid() && !basicReceipt.equals(anotherWeapon), "Receipt definition isolation");
		try
		{
			Sample.simulated(episode, 1, basic, new PhantomCombatKnowledge.Context(1, 0, 1, 1, 20003, -1, 0, 0,
				PhantomCombatKnowledge.Effects.EMPTY, null, 0), 5, 4, 1);
			throw new AssertionError("Basic attack admitted into old context");
		}
		catch (IllegalArgumentException expected)
		{
			// The reserved action belongs to the graded domain.
		}
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
