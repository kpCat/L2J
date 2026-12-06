package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCampaign060.*;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCampaign059.publishOnce;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;

import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningAdvice060.PendingAliases;

/** Owned by the checkpoint thread. Runtime readers see only immutable verified generations. */
final class PhantomCombatFollow060
{
	record Published(Plan plan, Generation generation, Path core, PhantomPublishedModelCompatibility.Source source, PendingAliases aliases) { }

	private final Path _dist;
	private final Path _root;
	private final Path _tool;
	private final String _pin;
	private final Lineage _lineage;
	private volatile String _state = "WAITING_HISTORICAL";
	private volatile String _planPin;
	private volatile PhantomCombatDemand060 _observer;
	private volatile Generation _generation;
	private PendingAliases _aliases = PendingAliases.EMPTY;
	private Envelope _envelope;
	private Observation _observation;
	private Seal _seal;
	private Plan _plan;

	PhantomCombatFollow060(Path dist, String setting)
	{
		_dist = dist;
		_lineage = setting.startsWith(Lineage.RETRY.selector) ? Lineage.RETRY : Lineage.ORIGINAL;
		_root = dist.resolve("learned").resolve(_lineage.directory());
		_tool = dist.resolve("tools").resolve(_lineage.directory());
		_pin = setting.matches(_lineage.selector + "[a-f0-9]{64}") ? setting.substring(_lineage.selector.length()) : null;
		if (_pin == null) { _state = "INVALID_CAMPAIGN_060_PIN"; }
	}

	PhantomCombatDemand060 observer() { return _observer; }

	Generation current() { return PhantomSimCompatibility052.current() ? _generation : null; }
	PendingAliases pendingAliases(Generation generation) { return generation != null && generation == current() ? _aliases : PendingAliases.EMPTY; }

	void refresh(PhantomCombatScenarioGenerator generator, boolean oldSourcesReady, Generation historical059)
	{
		if (_pin == null || generator == null || !oldSourcesReady || !historical(historical059) || current() != null
			|| _state.startsWith("REFUSED_") || !PhantomSimCompatibility052.current()) { return; }
		try
		{
			if (_envelope == null)
			{
				if (!Files.notExists(_root.resolve("publication.tsv"), LinkOption.NOFOLLOW_LINKS))
				{
					final var published = readPublished(_dist, _pin, historical059, _lineage);
					require(published.plan().stock().equals(generator.gradedFingerprint()), "CAMPAIGN_060_STOCK");
					PhantomPublishedModelCompatibility.check(_dist, MODEL, published.core(), published.source());
					install(published);
					return;
				}
				if (_lineage == Lineage.RETRY) { verifyRetryHistory(_dist); }
				final var approved = readEnvelope(_root, _pin, _lineage);
				final Path core = _tool.resolve("runner/TrainerCore.jar");
				final Path loaded = PhantomPublishedModelCompatibility.loadedCore(_dist);
				require(approved.stock().equals(generator.gradedFingerprint()) && approved.artifact().equals(artifact(_tool, _lineage))
					&& approved.game().equals(PhantomSimCompatibility052.gameCodeFingerprint(loaded))
					&& PhantomSimCompatibility052.fileFingerprint(loaded).equals(PhantomSimCompatibility052.fileFingerprint(core)),
					"CAMPAIGN_060_BOOT_ATTESTATION");
				final var process = ProcessHandle.current();
				final Instant boot = process.info().startInstant().orElseThrow();
				final long now = System.nanoTime();
				publishOnce(_root.resolve("observation.tsv"), observationLine(approved, Instant.now(), process.pid(), boot), 512);
				_observation = observation(_root, approved);
				_envelope = approved;
				final var observer = new PhantomCombatDemand060(now);
				observer.prepare(generator);
				_observer = observer;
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
				final var seal = readSeal(_root, _envelope, _observation);
				final var selection = select(demand(_root, seal, _observation, _lineage).snapshot(), _envelope.stock());
				final var approvedPlan = plan(_root, _envelope, seal, selection);
				publishOnce(_root.resolve("accepted.tsv"), acceptance(_envelope, _observation, seal), 512);
				_plan = approvedPlan;
				_seal = seal;
				_planPin = approvedPlan.pin();
				_state = "WAITING_FOR_APPROVED_COURSE";
			}
			if (Files.notExists(_root.resolve("publication.tsv"), LinkOption.NOFOLLOW_LINKS)) { return; }
			final var selection = select(demand(_root, _seal, _observation, _lineage).snapshot(), _envelope.stock());
			final var published = verifyPublication(_root, _tool.resolve("runner/TrainerCore.jar"), _plan, _seal, selection);
			final var terminal = published.generation();
			PhantomPublishedModelCompatibility.check(_dist, MODEL, published.core(), published.source());
			PhantomPaidSimAdvisor.lastGood(_root.resolveSibling(_lineage.directory() + "-follow"), _planPin, terminal.declaration());
			install(published);
		}
		catch (IOException | RuntimeException problem)
		{
			final String message = problem.getMessage();
			_state = "REFUSED_" + (message != null && message.matches("[A-Z0-9_]{1,64}") ? message : "CAMPAIGN_060");
			_observer = null;
		}
	}

	private void install(Published published)
	{
		PhantomSimCompatibility052.dispatch(() ->
		{
			_planPin = published.plan().pin();
			_aliases = published.aliases();
			_generation = published.generation();
			_state = "VERIFIED";
			return true;
		}, false);
	}

	/** Cold original-source verification for the reviewed publication registry. */
	static Published readPublished(Path dist, String pin, Generation historical059) throws IOException
	{
		return readPublished(dist, pin, historical059, Lineage.ORIGINAL);
	}

	static Published readPublished(Path dist, String pin, Generation historical059, Lineage lineage) throws IOException
	{
		if (lineage == Lineage.RETRY) { verifyRetryHistory(dist); }
		final Path root = dist.resolve("learned").resolve(lineage.directory()), tool = dist.resolve("tools").resolve(lineage.directory());
		final var envelope = readEnvelope(root, pin, lineage);
		final Path core = tool.resolve("runner/TrainerCore.jar");
		require(historical(historical059) && envelope.artifact().equals(artifact(tool, lineage))
			&& envelope.game().equals(PhantomSimCompatibility052.gameCodeFingerprint(core)), "CAMPAIGN_060_HISTORICAL_SOURCE");
		final var observation = observation(root, envelope);
		final var seal = readSeal(root, envelope, observation);
		require(acceptance(envelope, observation, seal).equals(read(root.resolve("accepted.tsv"), 512)), "CAMPAIGN_060_ACCEPTED");
		final var selection = select(demand(root, seal, observation, lineage).snapshot(), envelope.stock());
		final var plan = plan(root, envelope, seal, selection);
		final var published = verifyPublication(root, core, plan, seal, selection);
		final Path lastGood = root.resolveSibling(lineage.directory() + "-follow").resolve(plan.pin() + ".tsv");
		require(line(plan.pin(), published.source().publication()).equals(read(lastGood, 1024)), "CAMPAIGN_060_LAST_GOOD");
		return published;
	}

	private static Published verifyPublication(Path root, Path core, Plan plan, Seal seal, Selection selection) throws IOException
	{
		final var launch = PhantomUtilityCourse058.readLaunch(root, plan);
		require(!launch.start().isBefore(seal.end()), "CAMPAIGN_060_PRESEAL_LAUNCH");
		final var generation = PhantomUtilityCourse058.verify(root, plan);
		final var source = new PhantomPublishedModelCompatibility.Source(plan.pin(), plan.source(), plan.artifact(), plan.stock(),
			digest(launch.exact()), generation.terminal(), digest(generation.declaration()), generation.index(), fileFingerprint(core));
		return new Published(plan, generation, core, source, PhantomOpeningAdvice060.pendingAliases(plan, selection.replay(), generation));
	}

	String status()
	{
		final var loaded = current();
		return "{\"state\":\"" + _state + "\",\"lineage\":\"" + _lineage.version + "\",\"campaign\":" + quote(_pin)
			+ ",\"approvedPlan\":" + quote(_planPin)
			+ ",\"index\":" + quote(loaded == null ? null : loaded.index()) + ",\"terminal\":" + quote(loaded == null ? null : loaded.terminal())
			+ ",\"rows\":" + (loaded == null ? 0 : loaded.rows().size()) + "}";
	}

	private static String quote(String field) { return field == null ? "null" : '"' + field + '"'; }
}
