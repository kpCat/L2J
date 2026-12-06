package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.concurrent.atomic.LongAdder;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Prefix;

/** 058 FOLLOW loads and verifies on the checkpoint, with an immutable bounded index in the combat path. */
final class PhantomUtilityAdvisor058
{
	record Advice(PhantomUtilityAdvisor058 owner, Generation generation, String key, Opening opening, PhantomUtilityRollout058.Action facts)
	{
		boolean current() { return owner.current() == generation; }
		boolean current(Player player, Monster npc, long deadline)
		{
			return current() && key.equals(owner.key(player, npc, deadline)) && current();
		}
	}

	private final String _approved;
	private final Path _dist;
	private final PhantomCombatContextCatalog _catalog;
	private volatile PhantomCombatScenarioGenerator _generator;
	private final LongAdder _hits = new LongAdder();
	private final LongAdder _submitted = new LongAdder();
	private volatile Generation _generation;
	private volatile String _state;
	private boolean _attempted;

	PhantomUtilityAdvisor058(Path game, PhantomCombatContextCatalog catalog, String setting)
	{
		_approved = setting.matches("FOLLOW:[a-f0-9]{64}") ? setting.substring(7) : null;
		_dist = game == null ? null : game.toAbsolutePath().normalize().getParent();
		_catalog = catalog;
		_state = setting.equals("OFF") ? "OFF" : _approved == null || _catalog == null || _dist == null
			? "INVALID_PIN_OR_ROOT" : "WAITING_FOR_APPROVED_COURSE";
	}

	void refresh()
	{
		if (_attempted || _approved == null || _catalog == null || _dist == null || !PhantomSimCompatibility052.current()) { return; }
		final var root = _dist.resolve("learned").resolve(PhantomUtilityCourse058.DIRECTORY);
		if (Files.notExists(root.resolve("publication.tsv"), LinkOption.NOFOLLOW_LINKS)) { return; }
		_attempted = true;
		try
		{
			final var plan = PhantomUtilityCourse058.readPlan(root, _approved);
			final var generator = new PhantomCombatScenarioGenerator(_catalog);
			PhantomReserveCourse056.require(plan.stock().equals(generator.gradedFingerprint())
				&& plan.coverage().equals(PhantomSimCompatibility052.fileFingerprint(root.resolve("coverage.tsv"))), "UTILITY_STOCK_AND_COVERAGE");
			final var generation = PhantomUtilityCourse058.verify(root, plan);
			PhantomUtilityCourse058.attest(_dist, plan, PhantomUtilityCourse058.readLaunch(root, plan), generation);
			PhantomPaidSimAdvisor.lastGood(root.resolveSibling(PhantomUtilityCourse058.DIRECTORY + "-follow"), _approved, generation.declaration());
			PhantomPaidCombatProjection.warmStock();
			PhantomSimCompatibility052.dispatch(() ->
			{
				_generator = generator;
				_generation = generation;
				_state = "VERIFIED";
				return true;
			}, false);
		}
		catch (IOException | RuntimeException refused)
		{
			final var message = refused.getMessage();
			_state = message != null && message.matches("[A-Z0-9_]{1,72}") ? message : "VERIFICATION_REFUSED";
		}
	}

	Generation current() { return PhantomSimCompatibility052.current() ? _generation : null; }

	boolean mayConsider(Player player, Monster npc)
	{
		final var generation = current();
		final var weapon = player.getActiveWeaponItem();
		return generation != null && weapon != null
			&& generation.prefixes().contains(new Prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), npc.getId()));
	}

	Advice advice(Player player, Monster npc, long deadline)
	{
		final var generation = current();
		final var weapon = player.getActiveWeaponItem();
		if (generation == null || weapon == null
			|| !generation.prefixes().contains(new Prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), npc.getId()))) { return null; }
		final var projected = projection(player, npc, deadline);
		if (projected == null) { return null; }
		final var key = projected.key();
		final var opening = generation.rows().get(key);
		if (opening == null || current() != generation || System.nanoTime() - deadline >= 0) { return null; }
		for (var action : projected.actions())
		{
			if (opening.id() == action.id() && opening.rank() == action.rank() && opening.kind() == action.kind())
			{
				_hits.increment();
				return new Advice(this, generation, key, opening, action);
			}
		}
		return null;
	}

	private String key(Player player, Monster npc, long deadline)
	{
		final var projected = projection(player, npc, deadline);
		return projected == null ? null : projected.key();
	}

	private PhantomUtilityRollout058.Fixture projection(Player player, Monster npc, long deadline)
	{
		if (System.nanoTime() - deadline >= 0) { return null; }
		try { return PhantomUtilityProjection058.capture(_generator, player, npc, deadline); }
		catch (IllegalArgumentException | ArithmeticException unavailable) { return null; }
	}

	void submitted() { _submitted.increment(); }

	String status()
	{
		final var generation = current();
		return "{\"state\":\"" + (generation == null && _generation != null ? "MODEL_RELOAD" : _state)
			+ "\",\"approvedPlan\":" + quote(_approved) + ",\"rows\":" + (generation == null ? 0 : generation.rows().size())
			+ ",\"index\":" + quote(generation == null ? null : generation.index())
			+ ",\"terminal\":" + quote(generation == null ? null : generation.terminal())
			+ ",\"exact\":" + _hits.sum() + ",\"submitted\":" + _submitted.sum() + "}";
	}

	private static String quote(String value) { return value == null ? "null" : '"' + value + '"'; }
}
