package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Roll;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Shot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Swing;

public final class PhantomSoloOpening060Checks
{
	public static Skill verifiedStockOpening(Path root, String pin, Player player, Monster npc) throws Exception
	{
		final var plan = PhantomUtilityCourse058.readPlan(root, pin, PhantomUtilityCourse058.Version.OPENING);
		final var generation = PhantomUtilityCourse058.verify(root, plan);
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(Path.of(".")));
		final Predicate<Skill> admitted = skill -> skill.isDamage() && !PhantomSoloUtility058.inspect(skill).supported();
		final var facts = PhantomOpeningProjection060.capture(player, npc, true, admitted, 0);
		final var context = PhantomOpeningProjection060.project(generator, facts);
		final var selected = generation.rows().get(context.key());
		require(selected != null && selected.id() == 1177 && selected.rank() == 1 && selected.kind() == Support.DIRECT_DAMAGE,
			"verified terminal did not match the exact stock capture: " + context.key());
		final double mp = player.getCurrentMp();
		player.setCurrentMp(mp - 1);
		try
		{
			final var stale = PhantomUtilityProjection058.captureOpening060(generator, player, npc, true, admitted);
			require(generation.rows().get(stale.key()) == null && PhantomOpeningProjection060.project(generator, facts).key().equals(context.key()),
				"a live resource change aliased the terminal or changed the immutable snapshot");
		}
		finally { player.setCurrentMp(mp); player.getStatus().stopHpMpRegeneration(); }
		final var skill = player.getKnownSkill(selected.id());
		require(skill != null && selected.rank() == skill.getLevel() && PhantomDirectCombat057.skillReady(player, npc, skill),
			"verified opening was stale at native readiness");
		return skill;
	}

	public static void main(String[] args)
	{
		final var basic = action(0, Support.DIRECT_DAMAGE, 200, 0, 100, null);
		final var magic = action(1, Support.DIRECT_DAMAGE, 150, 7, 100, null);
		final var fixture = fixture(List.of(basic, magic));
		final var opening = new PhantomSoloOpening060.Context(fixture, 40, PhantomSoloOpening060.Phase.OPENING, null);
		final var direct = opening.simulate(1, 60L);
		require(direct.first() == 1 && direct.hp() == 100 && direct.mp() == 33 && direct.enemyHp() == 0,
			"full HP/MP must admit a direct-only magic alternative and spend exact MP");

		final var defense = action(2, Support.DEFENSE, 10, 4, 0, swing(1));
		final var defended = fixture(List.of(basic, defense));
		final var scheduled = new PhantomSoloOpening060.Pending(100_000_000L, incoming(25));
		final var pending = new PhantomSoloOpening060.Context(defended, 40, PhantomSoloOpening060.Phase.PENDING_NPC_HIT, scheduled);
		final var receipt = pending.simulate(1, 60L);
		require(receipt.hp() == 75 && receipt.mp() == 36 && receipt.witness().preventedDamage() == 0,
			"defense must not reduce an already scheduled native swing");
		require(!pending.key().equals(new PhantomSoloOpening060.Context(defended, 40, PhantomSoloOpening060.Phase.OPENING, null).key()),
			"a pending hit and an opening cannot share an exact key");
		try
		{
			new PhantomSoloOpening060.Context(fixture(List.of(basic)), 40, PhantomSoloOpening060.Phase.OPENING, null);
			throw new AssertionError("one legal action must not enter training");
		}
		catch (IllegalArgumentException refused)
		{
			require("ONLY_ONE_LEGAL_ACTION".equals(refused.getMessage()), "one-action refusal must be typed");
		}
		System.out.println("PHANTOM_SOLO_OPENING_060_MODEL_OK");
	}

	private static Fixture fixture(List<Action> actions)
	{
		return new Fixture(31, 5, 2369, 20532, "stock", "scene", 100, 100, 100, 40, 40, 50,
			new Channels(Shot.NONE, Shot.NONE, false), 0, false, incoming(10), actions);
	}

	private static Incoming incoming(int damage)
	{
		return new Incoming(0, 1_000, 2_000, 999, 0, swing(damage), 0, false, 0, 0, false);
	}

	private static Swing swing(int amount)
	{
		final var damage = new DirectDamage(amount, true, List.of());
		return new Swing(damage, damage, damage, damage);
	}

	private static Action action(int id, Support kind, int cast, int mp, int damage, Swing adjusted)
	{
		final var roll = new Roll(damage, damage, damage, damage, cast, 0, 100, null);
		return new Action(id, id == 0 ? 0 : 1, kind, id, 300, 0, mp, 0, 999, 0, 100, id == 1, false, 0,
			DirectShot.NONE, adjusted == null ? 0 : 1_000, 0, 1, adjusted, List.of(roll, roll, roll, roll));
	}

	private static void require(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
