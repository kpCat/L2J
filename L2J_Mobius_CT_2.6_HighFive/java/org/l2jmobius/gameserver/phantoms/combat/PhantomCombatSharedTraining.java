package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.BATCH;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.batchPath;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.plainDirectory;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.IntSupplier;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Forecast;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Stats;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.HotStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Receipt;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.Batch;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.Ledger;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.Priority;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingRegistry.Membership;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingRegistry.State;

/** Explicit offline scalar training and verified 038/039 replay. No runtime or native writer entry point. */
public final class PhantomCombatSharedTraining
{
	// A compatibility version must change if the capture, rollout, gear (item ID), context or shared projection changes.
	private static final String DOMAIN = "combat-training/040/1\nSIMULATED\nscalar/038/1\ncontext/2\ngear/item-id\nsituation/full-context/1\n";
	private static final String GRADED_DOMAIN = "combat-training/041/1\nSIMULATED\nscalar/041/1\ncontext/041/1\naction/kind+stock\ngear/item+actual-grade+family+slots\nsituation/full-context/1\n";
	private static final String LINKED_DOMAIN = "combat-training/042/1\nSIMULATED\ncoupled/042/1\ncontext/042/1\nsubject+action+stock\nsituation/full-context/1\n";
	private static final int RESOURCE_BANDS = 4;
	private final Path _root, _datapack;
	private final String _stock, _domain;
	private final String _version;

	public record Plan(PhantomCombatTrainingCampaign campaign, int total) { }
	public record CellStatus(String fixture, int classId, int level, int npc, String effect, Skill skill, long coverage, Forecast forecast) { }
	public record Summary(UUID campaign, int trials, long campaignReceipts, int newlyAccepted, int replayedSamples,
		List<Integer> visits, Map<Outcome, Integer> outcomes, List<CellStatus> before, List<CellStatus> after,
		int firstPlannedCell, long queryTime, long elapsedNanos, PhantomCombatKnowledgeStore.Size store,
		PhantomCombatKnowledgeStore.Metrics storage) { }

	enum Phase { PINNED, RENAMED, COMMITTED }
	@FunctionalInterface interface Interrupt { void at(Phase phase) throws IOException; }
	record ObservedAction(int cell, int actor, long action) { }
	record Progress(int cursor, long receipts, int accepted, int replayed, boolean pending, Set<ObservedAction> observations) { }
	@FunctionalInterface interface Boundary { boolean proceed(Progress progress) throws IOException; }
	record CampaignProof(UUID boot, String manifestHash, int cursor, int receipts, boolean pending) { }
	record Verification(long pairs, long receipts, int campaigns, boolean pending, String receiptDigest, List<CampaignProof> proofs,
		UUID registryId, String storeFingerprint, UUID storeLineage, String proofDigest)
	{
		boolean matchesAfterCompaction(Verification packed)
		{
			if (storeLineage != null) { return equals(packed); }
			// An unpacked store has no persistent lineage. Its first compaction can assign one.
			return equals(new Verification(packed.pairs, packed.receipts, packed.campaigns, packed.pending, packed.receiptDigest,
				packed.proofs, packed.registryId, packed.storeFingerprint, null, packed.proofDigest));
		}
	}
	@FunctionalInterface interface CampaignVisitor
	{
		PhantomCombatTrainingRegistry.CompletedProof open(UUID boot, String manifestHash) throws Exception;
	}
	record Planning(int knownCells, long missingEpisodes) { }
	private static final Interrupt NO_INTERRUPT = _ -> { };
	private static final Boundary CONTINUE = _ -> true;

	public PhantomCombatSharedTraining(Path directory, Path datapack, PhantomCombatScenarioGenerator generator)
	{
		this(directory, datapack, generator.fingerprint(), PhantomCombatTrainingCampaign.manifestVersion(false), DOMAIN);
	}

	public static PhantomCombatSharedTraining graded(Path directory, Path datapack, PhantomCombatScenarioGenerator generator)
	{
		return new PhantomCombatSharedTraining(directory, datapack, generator.gradedFingerprint(),
			PhantomCombatTrainingCampaign.manifestVersion(true), GRADED_DOMAIN);
	}

	public static PhantomCombatSharedTraining linked(Path directory, Path datapack, PhantomCombatLinkedScenarios stock)
	{
		return new PhantomCombatSharedTraining(directory, datapack, stock.fingerprint(), PhantomCombatTrainingCampaign.LINKED_VERSION, LINKED_DOMAIN);
	}

	private PhantomCombatSharedTraining(Path directory, Path datapack, String stock, String version, String domain)
	{
		_root = directory.toAbsolutePath().normalize();
		_datapack = datapack;
		_stock = stock;
		_version = version;
		_domain = digest(domain + _stock + "\n");
	}

	public String domainFingerprint() { return _domain; }

	/** Finite absolute, batch-aligned targets, serialized under one corpus writer. */
	public List<Summary> run(List<Plan> plans) throws IOException
	{
		final var requested = List.copyOf(plans);
		if (requested.isEmpty() || requested.size() > PhantomCombatTrainingRegistry.MAX_CAMPAIGNS)
		{ throw new IllegalArgumentException("Invalid number of campaign plans"); }
		for (Plan plan : requested) { validate(plan.campaign(), plan.total()); }
		return withCorpus(session ->
		{
			final var results = new ArrayList<Summary>(requested.size());
			for (Plan plan : requested) { results.add(session.execute(plan.campaign(), plan.total(), null, NO_INTERRUPT)); }
			return List.copyOf(results);
		});
	}

	public Summary run(PhantomCombatTrainingCampaign campaign, int total) throws IOException
	{
		return run(campaign, total, NO_INTERRUPT);
	}

	Summary run(PhantomCombatTrainingCampaign campaign, int total, Interrupt interrupt) throws IOException
	{
		validate(campaign, total);
		return withCorpus(session -> session.execute(campaign, total, null, interrupt));
	}

	Summary train(PhantomCombatTrainingCampaign campaign, int total, Boundary boundary, Interrupt interrupt) throws IOException
	{
		return train(campaign, total, boundary, interrupt, null, () -> 1);
	}

	Summary train(PhantomCombatTrainingCampaign campaign, int total, Boundary boundary, Interrupt interrupt,
		PhantomCombatTrainingWorkers workers, IntSupplier allowed) throws IOException
	{
		validate(campaign, total);
		return withCorpus(session -> session.execute(campaign, total, null, interrupt, boundary, workers, allowed), _ -> { }, point ->
		{
			if (point == PhantomCombatKnowledgeStore.PublishPoint.AFTER_RENAME) { interrupt.at(Phase.RENAMED); }
		});
	}

	/** Reopens an existing SIM corpus without creating control files or recovering a writer. */
	Verification verify() throws IOException
	{
		return readCorpus(PhantomCombatSharedTraining::verification);
	}

	void visitCommitted(Verification cutoff, CampaignVisitor campaigns) throws IOException
	{
		readCorpus((registry, store) ->
		{
			if (cutoff.pending() || !cutoff.equals(verification(registry, store)))
			{ throw new IOException("TRANSFER_CORPUS_CUTOFF_CHANGED"); }
			for (State state : registry.states())
			{
				if (state.cursor() == 0) { continue; }
				try { registry.visitCompleted(state, campaigns.open(state.boot(), state.manifestHash())); }
				catch (IOException e) { throw e; }
				catch (Exception e) { throw new IOException("TRANSFER_CAMPAIGN_RECREATION_FAILED: " + state.boot(), e); }
			}
			return null;
		});
	}

	Verification verifyRecovering(UUID activeBoot, String manifestHash, int target) throws IOException
	{
		return withCorpus(session -> verification(session.registry, session.store), registry ->
		{
			for (State state : registry.states())
			{
				if (state.boot().equals(activeBoot) ? !state.manifestHash().equals(manifestHash) : state.hasPending())
				{ throw new IOException("CURRICULUM_RECOVERY_NOT_OWNED"); }
				if (state.hasPending())
				{
					if (state.cursor() + BATCH > target) { throw new IOException("PENDING_EXCEEDS_CAMPAIGN_TARGET"); }
					registry.pending(state); // Read the exact staged/published proof before writable corpus recovery.
				}
			}
			if (registry.registered() && registry.states().stream().noneMatch(state -> state.boot().equals(activeBoot) && state.hasPending()))
			{ throw new IOException("CURRICULUM_RECOVERY_REQUIRES_PINNED_BATCH"); }
		}, _ -> { });
	}

	private static Verification verification(PhantomCombatTrainingRegistry registry, PhantomCombatKnowledgeStore store) throws IOException
	{
		registry.audit(store);
		final var states = registry.states();
		final var exact = new Membership();
		final var proofs = new ArrayList<CampaignProof>(states.size());
		for (State state : states)
		{
			final int previous = exact.count();
			store.visitReceipts(state.boot(), Source.SIMULATED, exact::accept);
			proofs.add(new CampaignProof(state.boot(), state.manifestHash(), state.cursor(), exact.count() - previous, state.hasPending()));
		}
		final var generation = store.generation();
		final UUID durableLineage = generation.revision() > 0 ? generation.lineage() : null;
		return new Verification(states.stream().mapToLong(State::cursor).sum(), exact.count(), states.size(),
			states.stream().anyMatch(State::hasPending), exact.hash(), List.copyOf(proofs), registry.id(),
			registry.storeFingerprint(), durableLineage, registry.proofDigest());
	}

	Planning coverageBeforeAdmission(PhantomCombatTrainingCampaign campaign) throws IOException
	{
		validate(campaign, 0);
		final long desired = PhantomCombatTrainingCampaign.DESIRED_COVERAGE;
		if (Files.notExists(_root, LinkOption.NOFOLLOW_LINKS)) { return new Planning(0, desired * campaign.cells().size()); }
		return readCorpus((registry, store) ->
		{
			final var cells = coverage(campaign, store, campaign.evidenceTime());
			return new Planning((int) cells.stream().filter(cell -> cell.coverage() > 0).count(),
				cells.stream().mapToLong(cell -> cell.forecast().deficit(desired, cell.coverage())).sum());
		});
	}

	@FunctionalInterface
	private interface ReadAction<T> { T read(PhantomCombatTrainingRegistry registry, PhantomCombatKnowledgeStore store) throws IOException; }

	private <T> T readCorpus(ReadAction<T> action) throws IOException
	{
		final Path root = plainDirectory(_root, _datapack, false);
		try (var channel = FileChannel.open(root.resolve("corpus.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
			var lock = channel.tryLock(0, Long.MAX_VALUE, true))
		{
			if (lock == null) { throw new IOException("Shared training corpus already has a writer"); }
			if (!Files.isRegularFile(root.resolve("registry.tsv"), LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Missing trainer registry"); }
			final var registry = PhantomCombatTrainingRegistry.open(root, _domain, _stock, _version);
			final Path knowledge = plainDirectory(root.resolve("knowledge"), _datapack, false);
			try (var store = PhantomCombatKnowledgeStore.readOnlySharedSimulation(knowledge, registry.storeFingerprint()))
			{
				return action.read(registry, store);
			}
		}
	}

	/** Import only a pinned, complete original campaign. Both original locks are held in read-only mode. */
	public Summary importIsolated(PhantomCombatTrainingCampaign campaign, Path directory) throws IOException
	{
		return importIsolated(campaign, directory, NO_INTERRUPT);
	}

	Summary importIsolated(PhantomCombatTrainingCampaign campaign, Path directory, Interrupt interrupt) throws IOException
	{
		validate(campaign, 0);
		final Path source = plainDirectory(directory, _datapack, false);
		if (source.startsWith(_root) || _root.startsWith(source)) { throw new IOException("Source and shared corpus must be disjoint"); }
		try (var channel = FileChannel.open(source.resolve("campaign.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
			var lock = channel.tryLock(0, Long.MAX_VALUE, true))
		{
			if (lock == null) { throw new IOException("Isolated campaign may still be writing"); }
			if (!campaign.manifest().equals(read(source.resolve("manifest.txt")))
				|| Files.exists(source.resolve("pending.tsv"), LinkOption.NOFOLLOW_LINKS)
				|| Files.exists(source.resolve("pending.tsv.new"), LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("Isolated campaign is incomplete or its exact inputs differ"); }
			final Path knowledge = plainDirectory(source.resolve("simulated-v2"), _datapack, false);
			try (var store = PhantomCombatKnowledgeStore.readOnly(knowledge, campaign.knowledgeFingerprint()))
			{
				final var replay = verifyIsolated(campaign, source, store);
				return withCorpus(session -> session.execute(campaign, replay.files().size() * BATCH, replay, interrupt));
			}
		}
		catch (OverlappingFileLockException e) { throw new IOException("Isolated campaign already open in this JVM", e); }
	}

	/** Explicit maintenance and a second exact ledger readback. */
	public PhantomCombatKnowledgeStore.Metrics compact() throws IOException
	{
		return withCorpus(session ->
		{
			session.store.compact();
			session.registry.audit(session.store);
			return session.store.metrics();
		});
	}

	private void validate(PhantomCombatTrainingCampaign campaign, int total) throws IOException
	{
		PhantomCombatTrainingCampaign.validateTarget(total);
		if (!_version.equals(campaign.version()) || !_stock.equals(campaign.catalog()))
		{ throw new IOException("Campaign stock or scalar mechanics are incompatible with this simulation domain"); }
	}

	@FunctionalInterface
	private interface Action<T> { T run(Session session) throws IOException; }

	@FunctionalInterface
	private interface RegistryCheck { void check(PhantomCombatTrainingRegistry registry) throws IOException; }

	private <T> T withCorpus(Action<T> action) throws IOException
	{
		return withCorpus(action, _ -> { }, _ -> { });
	}

	private <T> T withCorpus(Action<T> action, RegistryCheck check, PhantomCombatKnowledgeStore.PublishHook hook) throws IOException
	{
		final Path root = plainDirectory(_root, _datapack, true);
		try (var channel = FileChannel.open(root.resolve("corpus.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
			LinkOption.NOFOLLOW_LINKS); var lock = channel.tryLock())
		{
			if (lock == null) { throw new IOException("Shared training corpus already has a writer"); }
			final var registry = PhantomCombatTrainingRegistry.open(root, _domain, _stock, _version);
			check.check(registry);
			final Path knowledge = plainDirectory(root.resolve("knowledge"), _datapack, !registry.registered());
			if (registry.registered() && !Files.isRegularFile(knowledge.resolve(PhantomCombatKnowledgeStore.SHARED_CONTENT), LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("Registered shared V2 identity is missing"); }
			try (var store = PhantomCombatKnowledgeStore.sharedSimulation(knowledge, registry.storeFingerprint(), hook))
			{
				return action.run(new Session(registry, store, registry.audit(store)));
			}
		}
		catch (OverlappingFileLockException e) { throw new IOException("Shared training corpus already open in this JVM", e); }
	}

	private final class Session
	{
		final PhantomCombatTrainingRegistry registry;
		final PhantomCombatKnowledgeStore store;
		long latest;

		Session(PhantomCombatTrainingRegistry registry, PhantomCombatKnowledgeStore store, long latest)
		{
			this.registry = registry;
			this.store = store;
			this.latest = latest;
		}

		Summary execute(PhantomCombatTrainingCampaign campaign, int total, IsolatedReplay replay, Interrupt interrupt) throws IOException
		{
			return execute(campaign, total, replay, interrupt, CONTINUE, null, () -> 1);
		}

		Summary execute(PhantomCombatTrainingCampaign campaign, int total, IsolatedReplay replay, Interrupt interrupt, Boundary boundary,
			PhantomCombatTrainingWorkers workers, IntSupplier allowed) throws IOException
		{
			final long started = System.nanoTime();
			State state = registry.admit(campaign, replay == null ? PhantomCombatTrainingRegistry.NONE : replay.origin());
			final var ledger = new Ledger(campaign.cells().size());
			final int[] cellsByEpoch = boundary == CONTINUE ? null : new int[total];
			final var observations = new HashSet<ObservedAction>();
			String previous = PhantomCombatTrainingRegistry.NONE;
			for (int start = 0; start < state.cursor(); start += BATCH)
			{
				final var proof = registry.readProof(batchPath(registry.directory(state), start), state, start, previous);
				accept(campaign, ledger, proof.outcomes(), cellsByEpoch);
				previous = proof.hash();
			}
			if (cellsByEpoch != null && ledger.cursor > 0)
			{
				store.visitReceipts(state.boot(), Source.SIMULATED, receipt ->
				{
					if (receipt.epoch() <= ledger.cursor) { observe(receipt, cellsByEpoch, observations); }
				});
			}
			final var before = coverage(campaign, store, Math.max(latest, campaign.evidenceTime()));
			int accepted = 0, recovered = 0, first = -1;
			long queryTime = 0;
			while (true)
			{
				final boolean proceed = boundary.proceed(new Progress(ledger.cursor, ledger.receipts, accepted, recovered,
					state.hasPending(), observations));
				if (!proceed || (!state.hasPending() && ledger.cursor >= total)) { break; }
				final Batch batch;
				if (state.hasPending())
				{
					batch = campaign.replay(registry.pending(state).outcomes(), ledger.cursor);
				}
				else if (replay != null)
				{
					batch = replay.batch(campaign, ledger.cursor);
				}
				else
				{
					final var cells = coverage(campaign, store, Math.max(latest, campaign.evidenceTime()));
					final var priorities = new ArrayList<Priority>(cells.size());
					for (int index = 0; index < cells.size(); index++)
					{
						final CellStatus cell = cells.get(index);
						priorities.add(new Priority(index, cell.forecast().deficit(PhantomCombatTrainingCampaign.DESIRED_COVERAGE,
							cell.coverage()), cell.forecast().confidence(), cell.coverage()));
					}
					batch = campaign.sharedBatch(ledger, priorities, workers, allowed.getAsInt());
					if (first < 0) { first = campaign.fields(batch.entries().getFirst().line(), ledger.cursor).cell(); }
				}
				final var samples = samples(batch).stream().map(Sample::forSharedSimulation).toList();
				final var receipts = receipts(samples);
				final var expected = membership(receipts);
				final String exactDigest = expected.hash();
				final String payload = PhantomCombatKnowledgeStore.payloadHash(samples);
				final int present = present(store, receipts);
				if (!state.hasPending())
				{
					if (present != 0) { throw new IOException("A fresh campaign batch has previously credited receipts"); }
					state = registry.prepare(state, batch.text(), expected.count(), exactDigest, payload,
						replay == null ? store.generation() : null, replay == null ? Math.max(latest, campaign.evidenceTime()) : 0);
					interrupt.at(Phase.PINNED);
				}
				final var proof = registry.pending(state);
				queryTime = proof.queryTime();
				if (!proof.outcomes().equals(batch.text()) || proof.count() != receipts.size() || !proof.receipts().equals(exactDigest)
					|| !proof.payload().equals(payload)
					|| (present != 0 && present != receipts.size()))
				{ throw new IOException("Pinned batch replay or exact receipt membership disagrees"); }
				registry.publishPending(state);
				if (present == 0 && !samples.isEmpty())
				{
					final var commit = store.appendShared(samples, proof.hash());
					if (commit.duplicate() != 0 || commit.accepted() != receipts.size() || present(store, receipts) != receipts.size())
					{ throw new IOException("Shared V2 did not publish the exact prepared batch"); }
					accepted += commit.accepted();
				}
				else { recovered += present; }
				if (!samples.isEmpty() && !store.hasSharedProof(proof.hash(), payload))
				{ throw new IOException("Shared V2 commit proof differs from the pinned observations"); }
				interrupt.at(Phase.COMMITTED);
				state = registry.advance(state);
				accept(campaign, ledger, batch.text(), cellsByEpoch);
				if (cellsByEpoch != null) { receipts.forEach(receipt -> observe(receipt, cellsByEpoch, observations)); }
				if (!receipts.isEmpty()) { latest = Math.max(latest, campaign.evidenceTime()); }
			}
			final var outcomes = new EnumMap<Outcome, Integer>(Outcome.class);
			for (Outcome outcome : Outcome.values()) { outcomes.put(outcome, ledger.outcomes[outcome.ordinal()]); }
			return new Summary(campaign.boot(), ledger.cursor, ledger.receipts, accepted, recovered, Arrays.stream(ledger.visits).boxed().toList(),
				Map.copyOf(outcomes), before, coverage(campaign, store, Math.max(latest, campaign.evidenceTime())),
				first, queryTime, System.nanoTime() - started, store.size(), store.metrics());
		}
	}

	private static List<CellStatus> coverage(PhantomCombatTrainingCampaign campaign, PhantomCombatKnowledgeStore store, long now) throws IOException
	{
		final var queries = new ArrayList<Query>(campaign.cells().size() * RESOURCE_BANDS);
		for (var cell : campaign.cells())
		{
			for (int resources = 0; resources < RESOURCE_BANDS; resources++)
			{ queries.add(new Query(Source.SIMULATED, 0, cell.move().skill(), cell.context(resources))); }
		}
		final var view = store.sharedPlanningView(queries);
		final var result = new ArrayList<CellStatus>(campaign.cells().size());
		for (int index = 0; index < campaign.cells().size(); index++)
		{
			final var cell = campaign.cells().get(index);
			final var fixture = cell.fixture();
			Forecast representative = null;
			long count = 0;
			for (int resources = 0; resources < RESOURCE_BANDS; resources++)
			{
				final var answer = view.lookup(queries.get(index * RESOURCE_BANDS + resources), store.generation(), cell.move().forecast(), now);
				if (answer.status() == HotStatus.STALE || answer.status() == HotStatus.UNAVAILABLE)
				{ throw new IOException("Shared planning snapshot became unavailable"); }
				final Forecast forecast = answer.forecast();
				count += forecast.situationEpisodes();
				if (representative == null || forecast.situationEpisodes() > representative.situationEpisodes()) { representative = forecast; }
			}
			result.add(new CellStatus(cell.fingerprint(), fixture.actor().classId(), fixture.actor().level(), fixture.npc(),
				String.valueOf(fixture.buff()), cell.move().skill(), count, representative));
		}
		return List.copyOf(result);
	}

	private record IsolatedReplay(String origin, List<Path> files, List<String> hashes)
	{
		Batch batch(PhantomCombatTrainingCampaign campaign, int start) throws IOException
		{
			final int slot = start / BATCH;
			final String text = read(files.get(slot));
			if (!hashes.get(slot).equals(digest(text))) { throw new IOException("Isolated outcome changed during replay"); }
			return campaign.replay(text, start);
		}
	}

	private static IsolatedReplay verifyIsolated(PhantomCombatTrainingCampaign campaign, Path source, PhantomCombatKnowledgeStore store) throws IOException
	{
		final var files = PhantomCombatTrainingCampaign.completedBatches(source);
		if (files.isEmpty()) { throw new IOException("Isolated campaign has no completed outcomes"); }
		final var hashes = new ArrayList<String>(files.size());
		if (store.fault() != null) { throw new IOException("Isolated V2 is not a verified source"); }
		long count = 0;
		int start = 0;
		final Map<Key, Stats> expected = new HashMap<>();
		for (Path file : files)
		{
			final String text = read(file);
			final var samples = samples(campaign.replay(text, start));
			final var receipts = receipts(samples);
			if (present(store, receipts) != receipts.size()) { throw new IOException("Isolated outcome does not prove the exact V2 receipts"); }
			for (Sample sample : samples) { PhantomCombatKnowledgeStore.accumulate(expected, sample, false); }
			count += receipts.size();
			hashes.add(digest(text));
			start += BATCH;
		}
		if (count != store.receiptCount()) { throw new IOException("Isolated V2 contains unrelated or missing receipts"); }
		store.verifyIsolatedAggregates(expected);
		return new IsolatedReplay(digest("isolated-replay/040/1\n" + campaign.knowledgeFingerprint() + "\n" + String.join("\n", hashes) + "\n"),
			files, List.copyOf(hashes));
	}

	private static void accept(PhantomCombatTrainingCampaign campaign, Ledger ledger, String outcomes, int[] cellsByEpoch) throws IOException
	{
		for (String line : PhantomCombatTrainingCampaign.rows(outcomes))
		{
			final var fields = campaign.fields(line, ledger.cursor);
			if (cellsByEpoch != null) { cellsByEpoch[ledger.cursor] = fields.cell(); }
			ledger.accept(fields);
		}
	}

	private static void observe(Receipt receipt, int[] cellsByEpoch, Set<ObservedAction> observations)
	{
		observations.add(new ObservedAction(cellsByEpoch[(int) receipt.epoch() - 1], (int) receipt.owner(), receipt.skill()));
	}

	private static List<Sample> samples(Batch batch)
	{
		return batch.entries().stream().flatMap(entry -> entry.samples().stream()).toList();
	}

	private static TreeSet<Receipt> receipts(List<Sample> samples) throws IOException
	{
		final var result = new TreeSet<Receipt>();
		for (Sample sample : samples)
		{
			if (sample.source != Source.SIMULATED || !result.add(Receipt.of(sample)))
			{ throw new IOException("Duplicate or foreign evidence in deterministic batch"); }
		}
		return result;
	}

	private static Membership membership(TreeSet<Receipt> receipts)
	{
		final var result = new Membership();
		receipts.forEach(result::accept);
		return result;
	}

	private static int present(PhantomCombatKnowledgeStore store, TreeSet<Receipt> receipts) throws IOException
	{
		int count = 0;
		for (Receipt receipt : receipts)
		{
			if (store.hasReceipt(receipt)) { count++; }
		}
		return count;
	}
}
