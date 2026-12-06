package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatDemand059.Facts;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatDemand059.Resources;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Roll;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Shot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Swing;

public final class PhantomCombatDemand059Checks
{
	private PhantomCombatDemand059Checks() { }

	public static void main(String[] args) throws IOException
	{
		final long started = 100;
		final var demand = new PhantomCombatDemand059(started);
		for (int i = 0; i < 7; i++) { require(!demand.sample(started), "more than one eighth of decisions sampled"); }
		require(demand.sample(started), "eighth decision was not sampled");
		final var damage = new DirectDamage(20.125, true, List.of(1d));
		final var swing = new Swing(damage, damage, damage, damage);
		final var spread = new PhantomDirectCombat057.ImpactRolls(List.of(damage, damage), 10, 2, WeaponType.SWORD, false, 0);
		final var roll = new Roll(3, 5, 0, 0, 30, 0, 0, spread);
		final var attack = new Action(0, 0, PhantomSoloUtility058.Support.DIRECT_DAMAGE, 0, 60, 0, 0, 0, 800,
			10.25, 0, false, false, 0, DirectShot.NONE, 0, 0, 1, null, List.of(roll, roll, roll, roll));
		final var healRoll = new Roll(0, 0, 0, 0, 45, 100, 100, null);
		final var heal = new Action(1216, 1, PhantomSoloUtility058.Support.HEAL, 1216, 111, 0, 10.125, 0, 999,
			0, 0, true, false, 0, DirectShot.NONE, 0, 0, 1, null, List.of(healRoll, healRoll, healRoll, healRoll));
		final var state = new Resources(41.125, 100, 90, 17.75, 70, 65);
		final var enemy = new Resources(40, 40, 40, 2, 2, 2);
		final var fixture = new Fixture(1, 6, 4, 18342, "1".repeat(64), "2".repeat(64) + "/1216/1/0/0x1.0p3/0/2.0",
			state.hp(), state.maximumHp(), state.recoverableHp(), state.mp(), state.recoverableMp(), enemy.hp(),
			new Channels(Shot.NONE, Shot.NONE, false), 0, false, new Incoming(0, 10, 30, 999, 3.5, swing, 0, false, 0, 0, false),
			List.of(attack, heal));
		final var facts = new Facts("ORDINARY", 1, 6, 4, 18342, 7, state, enemy, 8.0, 40, 40, 0, 1,
			List.of(4), List.of(new PhantomCombatDemand059.Rank(1216, 1)), List.of(), 0, 0, 0);
		final String mechanical = "3".repeat(64);
		demand.offer(facts, null, fixture, mechanical);
		final var partial = PhantomCombatDemand059.decode(demand.snapshot(started + 1));
		require(!partial.sealed() && partial.observedRecords() == 1, "checkpoint counters differ");
		require(partial.rows().getFirst().fixture().equals(fixture) && partial.rows().getFirst().key().equals(fixture.key())
			&& mechanical.equals(partial.rows().getFirst().mechanicalKey()),
			"projected replay roundtrip changed exact facts or key");
		for (int i = 0; i < 7; i++) { require(!demand.sample(started), "sampling phase changed"); }
		require(demand.sample(started), "second sample was lost");
		demand.offer(facts, null, fixture, mechanical);
		final long end = started + PhantomCombatDemand059.WINDOW_NANOS;
		final byte[] bytes = demand.snapshot(end);
		final var finalState = PhantomCombatDemand059.decode(bytes);
		require(finalState.sealed() && finalState.rows().size() == 1 && finalState.rows().getFirst().count() == 2,
			"seal or context deduplication failed");
		require(!demand.sample(end), "sealed observer sampled a new decision");
		final String replaced = new String(bytes, StandardCharsets.UTF_8).replace(fixture.key(), "f".repeat(64));
		try
		{
			PhantomCombatDemand059.decode(replaced.getBytes(StandardCharsets.UTF_8));
			throw new AssertionError("substituted fixture key was accepted");
		}
		catch (IOException invalid) { require(invalid.getMessage().contains("DEMAND"), "unrelated decode failure"); }
		if (args.length == 1 && args[0].equals("parity"))
		{
			final var jar = PhantomSimCompatibility052.strictLoadedJar(PhantomCombatDemand059.class);
			System.out.printf("NATIVE059_CODEC %s %s%n", PhantomSimCompatibility052.fileFingerprint(jar),
				PhantomCombatScenarioGenerator.digest(new String(bytes, StandardCharsets.UTF_8)));
		}
		System.out.println("PHANTOM_COMBAT_DEMAND_059_OK");
	}

	private static void require(boolean condition, String reason)
	{
		if (!condition) { throw new AssertionError(reason); }
	}
}
