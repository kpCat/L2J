package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCampaign059.*;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Checkpoint-owned state. The only hot-path entry offers bounded observations in memory. */
final class PhantomCombatFollow059
{
	private final String _pin;
	private final Path _dist;
	private final Path _root;
	private volatile String _state = "WAITING_HISTORICAL";
	private volatile PhantomCombatDemand059 _observer;
	private volatile String _planPin;
	private volatile PhantomUtilityCourse058.Generation _generation;
	private Envelope _envelope;
	private Instant _started;
	private Seal _seal;
	private PhantomUtilityCourse058.Plan _plan;

	PhantomCombatFollow059(Path dist, String setting)
	{
		_dist = dist;
		_root = dist.resolve("learned").resolve(DIRECTORY);
		_pin = setting.matches("FOLLOW:[a-f0-9]{64}") ? setting.substring(7) : null;
		if (_pin == null) { _state = "INVALID_CAMPAIGN_059_PIN"; }
	}

	PhantomUtilityCourse058.Generation current()
	{
		return PhantomSimCompatibility052.current() ? _generation : null;
	}

	void observe(PhantomCombatScenarioGenerator generator, Player player, Monster target, String caller, String refusal,
		boolean normalAttack, Predicate<Skill> admitted)
	{
		final var observer = _observer;
		if (observer != null)
		{
			observer.observe(generator, player, target, caller, refusal, System.nanoTime() + 600_000L, normalAttack, admitted);
		}
	}

	void refresh(PhantomUtilityAdvisor058 owner, PhantomCombatScenarioGenerator generator,
		PhantomUtilityCourse058.Generation historical, String historicalPlan, boolean oldSourcesReady)
	{
		if (_pin == null || !oldSourcesReady || historical == null || generator == null || current() != null
			|| _state.startsWith("REFUSED_")) { return; }
		try
		{
			if (_envelope == null)
			{
				final var armed = readEnvelope(_root, _pin);
				final var loaded = PhantomSimCompatibility052.strictLoadedJar(PhantomCombatFollow059.class);
				require(armed.historical(historical, historicalPlan) && armed.stock().equals(generator.gradedFingerprint())
					&& armed.game().equals(PhantomSimCompatibility052.gameCodeFingerprint(loaded))
					&& armed.artifact().equals(artifact(_dist.resolve("tools").resolve(DIRECTORY))), "CAMPAIGN_059_BOOT_ATTESTATION");
				final long startNanos = System.nanoTime();
				_started = Instant.now();
				final Instant process = ProcessHandle.current().info().startInstant().orElseThrow();
				publishOnce(_root.resolve("observation.tsv"), line(_pin, _started, ProcessHandle.current().pid(), process), 512);
				_envelope = armed;
				_observer = new PhantomCombatDemand059(startNanos);
				_state = "OBSERVING";
			}
			if (_observer != null)
			{
				final byte[] snapshot = _observer.snapshot(System.nanoTime());
				if (!_observer.sealed()) { return; }
				publishOnce(_root.resolve("demand.tsv"), new String(snapshot, StandardCharsets.UTF_8), MAX_DEMAND);
				_observer = null;
				_state = "DEMAND_SEALED";
			}
			if (_seal == null)
			{
				if (Files.notExists(_root.resolve("seal.tsv"), LinkOption.NOFOLLOW_LINKS)) { return; }
				final var sealed = readSeal(_root, _envelope);
				require(_started.equals(sealed.start()), "CAMPAIGN_059_OTHER_WINDOW");
				final var facts = demand(_root, sealed);
				require(sealed.end().equals(_started.plusNanos(Math.min(facts.elapsedNanos(), WINDOW.toNanos()))),
					"CAMPAIGN_059_DEMAND_WINDOW");
				final var reused = reuse(_root, _envelope, sealed, historical);
				final var plan = plan(_root, _envelope, sealed);
				final var oldRoot = _root.resolveSibling(PhantomUtilityCourse058.DIRECTORY);
				final var closed = PhantomUtilityCourse058.readPlan(oldRoot, historicalPlan).cells().stream()
					.map(PhantomUtilityCourse058.Cell::key).collect(Collectors.toUnmodifiableSet());
				require(plan.cells().equals(cells(facts, closed, reused.keySet())), "CAMPAIGN_059_PLAN_DEMAND");
				publishOnce(_root.resolve("accepted.tsv"), line(_pin, sealed.plan(), sealed.exact()), 512);
				owner.installCompatibility(historical, reused);
				_plan = plan;
				_seal = sealed;
				_planPin = plan.pin();
				_state = "WAITING_FOR_APPROVED_COURSE";
			}
			if (Files.notExists(_root.resolve("publication.tsv"), LinkOption.NOFOLLOW_LINKS)) { return; }
			final var terminal = PhantomUtilityCourse058.verify(_root, _plan);
			final var launch = PhantomUtilityCourse058.readLaunch(_root, _plan);
			require(!launch.start().isBefore(_seal.end()), "CAMPAIGN_059_PRESEAL_LAUNCH");
			PhantomPaidSimAdvisor.lastGood(_root.resolveSibling(DIRECTORY + "-follow"), _planPin, terminal.declaration());
			PhantomSimCompatibility052.dispatch(() ->
			{
				_generation = terminal;
				_state = "VERIFIED";
				return true;
			}, false);
		}
		catch (IOException | RuntimeException problem)
		{
			final var message = problem.getMessage();
			_state = "REFUSED_" + (message != null && message.matches("[A-Z0-9_]{1,64}") ? message : "CAMPAIGN_059");
			_observer = null;
		}
	}

	String status()
	{
		final var loaded = current();
		return "{\"state\":\"" + _state + "\",\"campaign\":" + quote(_pin) + ",\"approvedPlan\":" + quote(_planPin)
			+ ",\"index\":" + quote(loaded == null ? null : loaded.index()) + ",\"terminal\":" + quote(loaded == null ? null : loaded.terminal())
			+ ",\"rows\":" + (loaded == null ? 0 : loaded.rows().size()) + "}";
	}

	private static String quote(String field) { return field == null ? "null" : '"' + field + '"'; }
}
