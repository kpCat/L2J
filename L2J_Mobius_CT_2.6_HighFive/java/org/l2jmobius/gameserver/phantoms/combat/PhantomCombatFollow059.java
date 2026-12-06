package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCampaign059.*;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.gameCodeFingerprint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Checkpoint-owned state. The only hot-path entry offers bounded observations in memory. */
final class PhantomCombatFollow059
{
	static final PhantomPublishedModelCompatibility.Model MODEL = new PhantomPublishedModelCompatibility.Model("059",
		PhantomUtilityCourse058.Version.OBSERVED.model, PhantomUtilityCourse058.Version.OBSERVED.policy,
		List.of(PhantomCombatCampaign059.class.getName(), PhantomMechanicalContext059.class.getName(), PhantomSoloUtility058.class.getName()),
		List.of(PhantomCombatFollow059.class.getName(), PhantomCombatDemand059.class.getName(), PhantomUtilityCourse058.class.getName(),
			PhantomUtilityRollout058.class.getName(), PhantomUtilityProjection058.class.getName(),
			PhantomUtilityAdvisor058.class.getName(), PhantomTacticalDecision.class.getName(), L2jCombatBackend.class.getName(), Player.class.getName(),
			"org.l2jmobius.gameserver.model.actor.Creature", "org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence",
			"org.l2jmobius.gameserver.model.actor.PlayerNativeWork"),
		"83c0f3d9c0734891cf1441aa96e563686a93ee30767ff0cbb9de748caffa13c6");

	record Published(PhantomUtilityCourse058.Generation generation, Path core, PhantomPublishedModelCompatibility.Source source,
		Map<String, String> reuse) { }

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
			|| !PhantomSimCompatibility052.current() || _state.startsWith("REFUSED_")) { return; }
		try
		{
			if (_envelope == null)
			{
				if (!Files.notExists(_root.resolve("publication.tsv"), LinkOption.NOFOLLOW_LINKS))
				{
					final var published = readPublished(_dist, _pin, historical, historicalPlan);
					require(published.source().stock().equals(generator.gradedFingerprint()), "CAMPAIGN_059_STOCK");
					PhantomPublishedModelCompatibility.check(_dist, MODEL, published.core(), published.source());
					PhantomSimCompatibility052.dispatch(() ->
					{
						owner.installCompatibility(historical, published.reuse());
						_planPin = published.source().plan();
						_generation = published.generation();
						_state = "VERIFIED";
						return true;
					}, false);
					return;
				}
				final var armed = readEnvelope(_root, _pin);
				final var loaded = PhantomSimCompatibility052.strictLoadedJar(PhantomCombatFollow059.class);
				require(armed.historical(historical, historicalPlan) && armed.stock().equals(generator.gradedFingerprint())
					&& armed.game().equals(gameCodeFingerprint(loaded))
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
				final var reused = reuse(_root, _envelope, sealed, historical);
				final var plan = verifiedPlan(_root, _envelope, sealed, reused);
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

	/** Verify the closed campaign against the original runner and the already verified 058 generation. */
	static Published readPublished(Path dist, String pin, PhantomUtilityCourse058.Generation historical,
		String historicalPlan) throws IOException
	{
		final Path root = dist.resolve("learned").resolve(DIRECTORY), tool = dist.resolve("tools").resolve(DIRECTORY);
		final var envelope = readEnvelope(root, pin);
		final Path core = tool.resolve("runner/TrainerCore.jar");
		require(envelope.historical(historical, historicalPlan) && envelope.artifact().equals(artifact(tool))
			&& envelope.game().equals(gameCodeFingerprint(core)), "CAMPAIGN_059_HISTORICAL_SOURCE");
		final var seal = readSeal(root, envelope);
		final String recorded = read(root.resolve("observation.tsv"), 512);
		final var observation = recorded.stripTrailing().split("\t", -1);
		require(observation.length == 4 && pin.equals(observation[0]) && seal.start().toString().equals(observation[1])
			&& observation[2].matches("[1-9][0-9]{0,18}"), "CAMPAIGN_059_OBSERVATION");
		final Instant originalBoot = Instant.parse(observation[3]);
		require(!originalBoot.isAfter(seal.start()) && line(pin, seal.start(), observation[2], originalBoot).equals(recorded)
			&& line(pin, seal.plan(), seal.exact()).equals(read(root.resolve("accepted.tsv"), 512)), "CAMPAIGN_059_ACCEPTED");
		final var reused = reuse(root, envelope, seal, historical);
		final var plan = verifiedPlan(root, envelope, seal, reused);
		final var launch = PhantomUtilityCourse058.readLaunch(root, plan);
		require(!launch.start().isBefore(seal.end()), "CAMPAIGN_059_PRESEAL_LAUNCH");
		final var generation = PhantomUtilityCourse058.verify(root, plan);
		final String publication = digest(generation.declaration());
		final Path lastGood = root.resolveSibling(DIRECTORY + "-follow").resolve(plan.pin() + ".tsv");
		require(line(plan.pin(), publication).equals(read(lastGood, 1024)), "CAMPAIGN_059_LAST_GOOD");
		final var source = new PhantomPublishedModelCompatibility.Source(plan.pin(), plan.source(), plan.artifact(), plan.stock(),
			digest(launch.exact()), generation.terminal(), publication, generation.index(), fileFingerprint(core));
		return new Published(generation, core, source, reused);
	}

	private static PhantomUtilityCourse058.Plan verifiedPlan(Path root, Envelope envelope, Seal seal, Map<String, String> reused) throws IOException
	{
		final var facts = demand(root, seal);
		require(seal.end().equals(seal.start().plusNanos(Math.min(facts.elapsedNanos(), WINDOW.toNanos()))), "CAMPAIGN_059_DEMAND_WINDOW");
		final var plan = plan(root, envelope, seal);
		final var oldRoot = root.resolveSibling(PhantomUtilityCourse058.DIRECTORY);
		final var closed = PhantomUtilityCourse058.readPlan(oldRoot, envelope.previousPlan()).cells().stream()
			.map(PhantomUtilityCourse058.Cell::key).collect(Collectors.toUnmodifiableSet());
		require(plan.cells().equals(cells(facts, closed, reused.keySet())), "CAMPAIGN_059_PLAN_DEMAND");
		return plan;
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
