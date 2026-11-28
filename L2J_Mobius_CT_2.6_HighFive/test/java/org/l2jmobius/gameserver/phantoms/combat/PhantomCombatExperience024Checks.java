/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.SkillDamage;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;

public final class PhantomCombatExperience024Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path directory = Path.of(args[0]);
		final var memory = new PhantomCombatExperience(directory);
		final var farm = new PhantomCombatExperience.Context(1, 10, 0, 20001, 0, 9, 16);
		final var different = new PhantomCombatExperience.Context(1, 10, 0, 20001, 0, 6, 20);
		final long millis = 1_000_000;
		final long now = 20_000_000_000L;
		final int skill = 1177;
		final long definition = 2024;
		final int actor = 19;
		final long epoch = 123;
		final var hit = new SkillDamage(skill, 1, 10, 0, 45);
		final var target = new Target(100, 0, 1);
		memory.accept(7, actor, epoch, target, farm, skill, 1, definition, 0, 45, 100, 0, now);
		memory.observe(new DamageReceipt(actor, epoch + 1, target, 1, now + 1, 50, hit), now + 1, millis);
		memory.checkpoint();
		check(!Files.exists(directory.resolve("experience-v1.bin")), "Wrong epoch supplied an observation");
		memory.observe(new DamageReceipt(actor, epoch, target, 1, now + 1, 50, hit), now + 1, millis);
		check(memory.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis) == 1,
			"One poor outcome affected policy");
		final var random = new Random(24002401);
		check(!memory.explore(7, different, skill, 1, definition, 0.11, now, random::nextDouble), "Wide utility gap allowed an experiment");
		check(memory.explore(7, different, skill, 1, definition, 0.07, now, () -> random.nextDouble() * 0.01),
			"An under-sampled context could not explore a close alternative");
		check(!memory.explore(7, different, skill, 1, definition, 0.07, now + 1, () -> 0), "Cooldown allowed duplicate experiments");
		for (int i = 2; i <= 10; i++)
		{
			final var next = new Target(100 + i, 0, i);
			memory.accept(7, actor, epoch, next, farm, skill, 1, definition, 0, 45, 100, i - 1, now);
			final var receipt = new DamageReceipt(actor, epoch, next, i, now + 1, 50, hit);
			memory.observe(receipt, now + 1, millis);
			memory.observe(receipt, now + 1, millis);
		}
		final double learned = memory.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis);
		check(learned >= 0.85 && learned < 1, "Independent observations did not yield a bounded correction");
		check(memory.multiplier(7, actor, epoch, target, farm, skill, 1, definition + 1, now + 1, millis) == 1,
			"A changed skill definition inherited a correction");
		check(memory.multiplier(7, actor, epoch, target, different, skill, 1, definition, now + 1, millis) == 1,
			"A different context inherited a correction");
		memory.checkpoint();
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		check(cold.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis) == learned,
			"Cold load changed the correction");
		check(cold.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis + 8L * 24 * 60 * 60 * 1000) == 1,
			"Old observations did not decay back to prior");
		final var next = new Target(200, 0, 20);
		memory.accept(7, actor, epoch, next, farm, skill, 1, definition, 0, 45, 100, 10, now);
		memory.observe(new DamageReceipt(actor, epoch, next, 11, now + 1, 150, hit), now + 1, millis);
		memory.checkpoint();
		Files.write(directory.resolve("experience-v1.bin"), new byte[] { 1, 2, 3, 4 });
		final var recovered = new PhantomCombatExperience(directory);
		recovered.load();
		check(recovered.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis) == learned,
			"Corrupt current checkpoint displaced the last-good version");
		System.out.println("COMBAT_EXPERIENCE_024 seed=24002401 PASS");
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
