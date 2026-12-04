package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.UUID;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Result;

/** Bounded, explicit offline entry point. No server scheduler or native evidence authority. */
public final class PhantomCombatTrainingCampaign
{
	public static final int MAX_TRIALS = 16_384;
	public static final int BATCH = 32;
	private static final int MAX_CELLS = 64;
	private static final int MAX_JOURNAL_BYTES = BATCH * 4096;
	static final long DESIRED_COVERAGE = 8;

	record Cell(Fixture fixture, int alternative, Move move, PhantomCombatLinkedTraining.Fixture linked)
	{
		String fingerprint() { return linked == null ? fixture.fingerprint() : linked.fingerprint(); }
		PhantomCombatKnowledge.Context context(int resources) { return linked == null ? fixture.context(move, resources, 0) : linked.coverageContext(resources); }
	}
	record Priority(int cell, long deficit, double confidence, long coverage) { }
	private record TrialRequest(int ordinal, int cell) { }
	record Entry(String line, List<Sample> samples, long simulatedNanos) { }
	record Batch(List<Entry> entries, String text) { }
	record TransferPair(int ordinal, int cell, double startingHp, double startingMp, Outcome outcome,
		String baseline, String candidate, int receipts) { }
	@FunctionalInterface interface AfterAppend { void run() throws IOException; }

	public record Summary(int trials, int visitedCells, int candidateKills, int candidateDeaths, int candidateRetreats,
		int candidateLimits, int newlyAccepted, int replayedSamples, long planningNanos, long simulatedNanos,
		PhantomCombatKnowledgeStore.Size store, PhantomCombatKnowledgeStore.Metrics storage)
	{
	}

	private final PhantomCombatScenarioGenerator _generator;
	private final List<Cell> _cells;
	private final long _seed, _time;
	private final String _manifest;
	private final String _knowledgeFingerprint;
	private final UUID _boot;
	private final boolean _graded;
	private final String _catalog, _version;
	static final String LINKED_VERSION = "combat-training/042/1";

	public PhantomCombatTrainingCampaign(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures, long seed, long evidenceTime)
	{
		if (fixtures.isEmpty() || fixtures.size() > MAX_CELLS || evidenceTime <= 0)
		{ throw new IllegalArgumentException("Campaign fixture or time bound"); }
		_generator = generator;
		_seed = seed;
		_time = evidenceTime;
		_graded = fixtures.getFirst().graded();
		_catalog = _graded ? generator.gradedFingerprint() : generator.fingerprint();
		_version = manifestVersion(_graded);
		final var cells = new ArrayList<Cell>();
		final var sorted = fixtures.stream().sorted(Comparator.comparing(Fixture::fingerprint)).toList();
		if (sorted.stream().map(Fixture::fingerprint).distinct().count() != sorted.size())
		{ throw new IllegalArgumentException("Repeated scalar fixture"); }
		for (Fixture fixture : sorted)
		{
			final var plan = generator.capturedSolo(seed, 0, fixture.actor(), fixture.npc(), fixture.buff());
			if (_graded != fixture.graded() || !catalog().equals(fixture.catalog())
				|| plan.support() != PhantomCombatScenarioGenerator.Support.SCALAR_REQUIRES_CAPTURE || fixture.skills().size() > MAX_CELLS)
			{ throw new IllegalArgumentException("Fixture left its stock planning envelope"); }
			for (int alternative = _graded ? -1 : 0; alternative < fixture.skills().size(); alternative++)
			{
				cells.add(new Cell(fixture, alternative, fixture.move(alternative), null));
			}
		}
		if (cells.isEmpty() || cells.size() > MAX_CELLS) { throw new IllegalArgumentException("Campaign has no eligible cells or exceeded the cell bound"); }
		_cells = List.copyOf(cells);
		_manifest = _version + "\n" + catalog() + "\n" + seed + "\n" + evidenceTime + "\n"
			+ String.join("\n", sorted.stream().map(Fixture::fingerprint).toList()) + "\n";
		_knowledgeFingerprint = PhantomCombatScenarioGenerator.digest(_manifest);
		_boot = UUID.nameUUIDFromBytes(_manifest.getBytes(StandardCharsets.UTF_8));
	}

	public PhantomCombatTrainingCampaign(PhantomCombatLinkedScenarios stock, List<PhantomCombatLinkedTraining.Fixture> fixtures,
		long seed, long evidenceTime)
	{
		if (fixtures.isEmpty() || fixtures.size() > MAX_CELLS || evidenceTime <= 0)
		{ throw new IllegalArgumentException("Linked campaign fixture or time bound"); }
		_generator = stock.generator();
		_seed = seed;
		_time = evidenceTime;
		_graded = true;
		_catalog = stock.fingerprint();
		_version = LINKED_VERSION;
		final var sorted = fixtures.stream().sorted(Comparator.comparing(PhantomCombatLinkedTraining.Fixture::fingerprint)).toList();
		if (sorted.stream().map(PhantomCombatLinkedTraining.Fixture::fingerprint).distinct().count() != sorted.size()
			|| sorted.stream().anyMatch(fixture -> !_catalog.equals(fixture.catalog())))
		{ throw new IllegalArgumentException("Repeated linked fixture or incompatible stock"); }
		_cells = sorted.stream().map(fixture -> new Cell(fixture.solo(), -1, fixture.coverageMove(), fixture)).toList();
		_manifest = _version + "\n" + _catalog + "\n" + seed + "\n" + evidenceTime + "\n"
			+ String.join("\n", _cells.stream().map(Cell::fingerprint).toList()) + "\n";
		_knowledgeFingerprint = PhantomCombatScenarioGenerator.digest(_manifest);
		_boot = UUID.nameUUIDFromBytes(_manifest.getBytes(StandardCharsets.UTF_8));
	}

	String knowledgeFingerprint() { return _knowledgeFingerprint; }
	static String manifestVersion(boolean graded) { return graded ? "combat-training/041/1" : "combat-training/038/1"; }
	String catalog() { return _catalog; }
	String version() { return _version; }
	String manifest() { return _manifest; }
	UUID boot() { return _boot; }
	long evidenceTime() { return _time; }
	List<Cell> cells() { return _cells; }

	/** Total is an absolute batch-aligned target. Every resume uses the same priority boundaries. */
	public Summary run(Path directory, Path datapack, int total) throws IOException
	{
		return run(directory, datapack, total, () -> { });
	}

	Summary run(Path directory, Path datapack, int total, AfterAppend afterAppend) throws IOException
	{
		validateTarget(total);
		final Path root = plainDirectory(directory, datapack, true);
		try (var channel = FileChannel.open(root.resolve("campaign.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
			LinkOption.NOFOLLOW_LINKS); var lock = channel.tryLock())
		{
			if (lock == null) { throw new IOException("Campaign already open"); }
			final Path manifest = root.resolve("manifest.txt");
			if (!Files.exists(manifest))
			{
				try (var paths = Files.list(root))
				{
					if (paths.anyMatch(path -> !List.of("campaign.lock", "manifest.txt.new").contains(path.getFileName().toString())))
					{ throw new IOException("Refusing an existing store without the campaign manifest"); }
				}
				atomicWrite(manifest, _manifest);
			}
			if (!_manifest.equals(read(manifest))) { throw new IOException("Campaign seed, stock source or fixture changed"); }
			final Path knowledge = root.resolve("simulated-v2");
			if (Files.exists(knowledge) && !knowledge.equals(knowledge.toRealPath()))
			{ throw new IOException("Simulated knowledge directory redirected"); }
			try (var store = new PhantomCombatKnowledgeStore(knowledge, _knowledgeFingerprint))
			{
				if (store.fault() != null || store.legacy() != null) { throw new IOException("Isolated V2 store unavailable"); }
				return runLocked(root, total, store, afterAppend);
			}
		}
		catch (OverlappingFileLockException e) { throw new IOException("Campaign already open in this JVM", e); }
	}

	private Summary runLocked(Path root, int total, PhantomCombatKnowledgeStore store, AfterAppend afterAppend) throws IOException
	{
		final var ledger = new Ledger(_cells.size());
		final Path pending = root.resolve("pending.tsv");
		for (Path file : completedBatches(root))
		{
			for (String line : rows(read(file))) { ledger.accept(fields(line, ledger.cursor)); }
		}
		int accepted = 0, duplicates = 0;
		long planning = 0, simulation = 0;
		if (!Files.exists(pending) && store.receiptCount() != ledger.receipts)
		{ throw new IOException("The outcome ledger and simulated receipts disagree"); }
		while (Files.exists(pending) || ledger.cursor < total)
		{
			final boolean recovery = Files.exists(pending);
			if (ledger.cursor >= MAX_TRIALS) { throw new IOException("Pending batch exceeds the finite campaign bound"); }
			final long started = System.nanoTime();
			final Batch batch = recovery ? replay(read(pending), ledger.cursor) : batch(ledger, total, store);
			final long elapsed = System.nanoTime() - started;
			final long simulated = batch.entries().stream().mapToLong(Entry::simulatedNanos).sum();
			simulation += simulated;
			planning += elapsed - simulated;
			final var samples = batch.entries().stream().flatMap(entry -> entry.samples().stream()).toList();
			final long existing = store.receiptCount();
			if (existing != ledger.receipts && (!recovery || existing != ledger.receipts + samples.size()))
			{ throw new IOException("The pending batch and simulated receipts disagree"); }
			if (!recovery) { atomicWrite(pending, batch.text()); }
			final var commit = store.append(samples);
			if (commit.duplicate() != existing - ledger.receipts || store.receiptCount() != ledger.receipts + samples.size())
			{ throw new IOException("Simulated receipt replay disagrees with the journal"); }
			accepted += commit.accepted();
			duplicates += commit.duplicate();
			afterAppend.run();
			final Path completed = batchPath(root, ledger.cursor);
			if (Files.exists(completed)) { throw new IOException("Outcome batch already published"); }
			Files.move(pending, completed, StandardCopyOption.ATOMIC_MOVE);
			for (Entry entry : batch.entries()) { ledger.accept(fields(entry.line(), ledger.cursor)); }
		}
		return new Summary(ledger.cursor, (int) java.util.Arrays.stream(ledger.visits).filter(count -> count > 0).count(),
			ledger.outcomes[Outcome.KILL.ordinal()], ledger.outcomes[Outcome.DEATH.ordinal()], ledger.outcomes[Outcome.RETREAT.ordinal()],
			ledger.outcomes[Outcome.LIMIT.ordinal()], accepted, duplicates, planning, simulation, store.size(), store.metrics());
	}

	private Batch batch(Ledger ledger, int total, PhantomCombatKnowledgeStore store) throws IOException
	{
		final var priorities = new ArrayList<Priority>(_cells.size());
		for (int cell = 0; cell < _cells.size(); cell++)
		{
			final var selected = _cells.get(cell);
			final var move = selected.move();
			final var forecast = store.forecast(Source.SIMULATED, cell + 1L, move.skill(), selected.context(0), move.forecast(), _time);
			priorities.add(new Priority(cell, forecast.deficit(DESIRED_COVERAGE, forecast.effectEpisodes()), forecast.confidence(), 0));
		}
		return batch(ledger, total, priorities, false, null, 1);
	}

	Batch sharedBatch(Ledger ledger, List<Priority> priorities, PhantomCombatTrainingWorkers workers, int allowed) throws IOException
	{
		return batch(ledger, ledger.cursor + BATCH, priorities, true, workers, allowed);
	}

	private Batch batch(Ledger ledger, int total, List<Priority> priorities, boolean shared,
		PhantomCombatTrainingWorkers workers, int allowed) throws IOException
	{
		final var requests = new ArrayList<TrialRequest>(BATCH);
		final var projected = ledger.visits.clone();
		final int end = Math.min(total, ledger.cursor + BATCH);
		for (int ordinal = ledger.cursor; ordinal < end; ordinal++)
		{
			final int offset = new SplittableRandom(_seed ^ ordinal).nextInt(_cells.size());
			final int least = java.util.Arrays.stream(projected).min().orElseThrow();
			final Comparator<Priority> order = shared
				? Comparator.<Priority>comparingLong(p -> Math.max(0, p.deficit() - projected[p.cell()] + ledger.visits[p.cell()])).reversed()
					.thenComparingLong(p -> p.coverage() + projected[p.cell()] - ledger.visits[p.cell()])
				: Comparator.comparingLong(Priority::deficit).reversed();
			final var priority = priorities.stream().filter(p -> shared || projected[p.cell()] <= least + 1)
				.min(order
					.thenComparingDouble(Priority::confidence)
					.thenComparingInt(p -> ledger.failures[p.cell()])
					.thenComparingInt(p -> projected[p.cell()])
					.thenComparingInt(p -> Math.floorMod(p.cell() - offset, _cells.size()))).orElseThrow();
			requests.add(new TrialRequest(ordinal, priority.cell()));
			projected[priority.cell()]++;
		}
		final var entries = workers == null ? requests.stream().map(this::trial).toList()
			: workers.compute(List.copyOf(requests), allowed, this::trial);
		final String body = String.join("\n", entries.stream().map(Entry::line).toList()) + "\n";
		return new Batch(entries, body + "sha256\t" + PhantomCombatScenarioGenerator.digest(body) + "\n");
	}

	private Entry trial(TrialRequest request) { return trial(request.ordinal(), request.cell()); }

	Batch replay(String text, int cursor) throws IOException
	{
		final var entries = new ArrayList<Entry>();
		for (String line : rows(text))
		{
			final var fields = fields(line, cursor);
			final var entry = trial(cursor++, fields.cell());
			if (!entry.line().equals(line)) { throw new IOException("Pending outcome no longer reproduces"); }
			entries.add(entry);
		}
		return new Batch(entries, text);
	}

	/** Binds an already audited proof to this recreated exact campaign, without generating new evidence. */
	List<TransferPair> transferPairs(String text, int cursor, boolean replayBatch) throws IOException
	{
		validateTarget(cursor);
		final var pairs = new ArrayList<TransferPair>(BATCH);
		for (String line : rows(text))
		{
			final Fields row = fields(line, cursor);
			final Cell selected = _cells.get(row.cell());
			final Fixture fixture = selected.fixture();
			final long seed = new SplittableRandom(_seed + cursor).nextLong();
			final var random = new SplittableRandom(seed);
			final double hp = Math.max(1, fixture.hp() * random.nextDouble(0.18, 1));
			final double mp = fixture.mp() * random.nextDouble(0.02, 1);
			final var plan = _generator.capturedSolo(seed, cursor, fixture.actor(), fixture.npc(), fixture.buff());
			final String identity = selected.linked() == null
				? plan.id() + "/" + fixture.fingerprint() + "/" + selected.move().skill()
				: _version + "/" + plan.id() + "/" + selected.linked().fingerprint();
			final String[] values = line.split("\t", -1);
			if (!values[2].equals(PhantomCombatScenarioGenerator.digest(identity)) || !values[4].equals(Long.toString(seed))
				|| !values[5].equals(Double.toString(hp)) || !values[6].equals(Double.toString(mp)))
			{ throw new IOException("Committed paired outcome differs from its recreated scenario"); }
			if (replayBatch && !trial(cursor, row.cell()).line().equals(line))
			{ throw new IOException("Committed paired outcome no longer reproduces"); }
			pairs.add(new TransferPair(cursor++, row.cell(), hp, mp, row.outcome(), values[7], values[8], row.receipts()));
		}
		return List.copyOf(pairs);
	}

	private Entry trial(int ordinal, int index)
	{
		final Cell selected = _cells.get(index);
		final Fixture fixture = selected.fixture();
		final long seed = new SplittableRandom(_seed + ordinal).nextLong();
		if (selected.linked() != null) { return linkedTrial(ordinal, index, selected.linked(), seed); }
		final var plan = _generator.capturedSolo(seed, ordinal, fixture.actor(), fixture.npc(), fixture.buff());
		final String id = PhantomCombatScenarioGenerator.digest(plan.id() + "/" + fixture.fingerprint() + "/" + selected.move().skill());
		final long started = System.nanoTime();
		final var comparison = PhantomCombatScalarTraining.compare(fixture, selected.alternative(), seed);
		final long simulated = System.nanoTime() - started;
		final var episode = new Episode(_boot, fixture.actor().classId() + 1, ordinal + 1L, fixture.npc(), 0, 1);
		final var observations = new ArrayList<>(comparison.candidate().observations());
		if (_graded && observations.stream().noneMatch(observation -> observation.skill().kind() == PhantomCombatKnowledge.ActionKind.BASIC_ATTACK))
		{
			// Paired arms share starting resources: admit one ordinary observation per pair and definition.
			observations.addAll(comparison.baseline().observations());
		}
		final var samples = observations.stream().map(observation -> Sample.simulated(episode, index + 1L,
			observation.skill(), observation.context(), observation.expected(), observation.observed(), _time)).toList();
		final String line = ordinal + "\t" + index + "\t" + id + "\t" + comparison.candidate().outcome() + "\t" + seed
			+ "\t" + comparison.startingHp() + "\t" + comparison.startingMp()
			+ "\t" + result(comparison.baseline(), _graded) + "\t" + result(comparison.candidate(), _graded)
			+ "\t" + PhantomCombatScenarioGenerator.digest(observations.toString()) + "\t" + samples.size();
		return new Entry(line, samples, simulated);
	}

	private Entry linkedTrial(int ordinal, int index, PhantomCombatLinkedTraining.Fixture fixture, long seed)
	{
		final var solo = fixture.solo();
		final var plan = _generator.capturedSolo(seed, ordinal, solo.actor(), solo.npc(), solo.buff());
		final String id = PhantomCombatScenarioGenerator.digest(_version + "/" + plan.id() + "/" + fixture.fingerprint());
		final long started = System.nanoTime();
		final var pair = PhantomCombatLinkedTraining.compare(fixture, seed);
		final long elapsed = System.nanoTime() - started;
		final var observations = new ArrayList<>(pair.ownerOnly().observations());
		observations.addAll(pair.coupled().observations());
		final var samples = observations.stream().map(observation ->
		{
			final var subject = PhantomCombatKnowledge.Subject.of(observation.context());
			final int actor = 8 * (solo.actor().classId() + 1) + subject.ordinal();
			final var episode = new Episode(_boot, actor, ordinal + 1L, solo.npc(), 0, 1);
			return Sample.simulated(episode, index + 1L, observation.skill(), observation.context(), observation.expected(), observation.observed(), _time);
		}).toList();
		final String line = ordinal + "\t" + index + "\t" + id + "\t" + pair.coupled().outcome() + "\t" + seed
			+ "\t" + pair.startingHp() + "\t" + pair.startingMp() + "\t" + linkedResult(pair.ownerOnly()) + "\t" + linkedResult(pair.coupled())
			+ "\t" + PhantomCombatScenarioGenerator.digest(observations.toString()) + "\t" + samples.size();
		return new Entry(line, samples, elapsed);
	}

	private static String linkedResult(PhantomCombatLinkedTraining.Result result)
	{
		return result.outcome() + "/" + result.millis() + "/" + result.ownerHp() + "/" + result.ownerMp() + "/" + result.linkedHp() + "/"
			+ result.linkedMp() + "/" + result.targetHp() + "/" + result.ownerDamage() + "/" + result.linkedDamage() + "/"
			+ result.ownerActions() + "/" + result.linkedActions() + "/" + result.activationItems() + "/" + result.upkeepItems() + "/"
			+ result.food() + "/" + result.remainingFeed() + "/" + result.linkedEnd() + "/" + result.linkedStoppedAt() + "/"
			+ result.lastLinkedIssue() + "/" + result.lastLinkedImpact();
	}

	private static String result(Result value, boolean graded)
	{
		return value.outcome() + "/" + value.millis() + "/" + value.hp() + "/" + value.mp() + "/" + value.enemyHp()
			+ "/" + value.itemCost() + "/" + value.actions() + (graded ? "/" + value.attacks() : "");
	}

	record Fields(int cell, Outcome outcome, int receipts) { }

	Fields fields(String line, int cursor) throws IOException
	{
		try
		{
			final String[] split = line.split("\t", -1);
			final int cell = Integer.parseInt(split[1]);
			final int receipts = Integer.parseInt(split[10]);
			if (split.length != 11 || cursor >= MAX_TRIALS || Integer.parseInt(split[0]) != cursor || cell < 0 || cell >= _cells.size()
				|| receipts < 0 || receipts > PhantomCombatScalarTraining.MAX_ACTIONS
				|| !split[2].matches("[a-f0-9]{64}") || !split[9].matches("[a-f0-9]{64}"))
			{ throw new IOException("Invalid outcome ledger record"); }
			return new Fields(cell, Outcome.valueOf(split[3]), receipts);
		}
		catch (IllegalArgumentException | IndexOutOfBoundsException e) { throw new IOException("Invalid outcome ledger record", e); }
	}

	static final class Ledger
	{
		final int[] visits, failures;
		final int[] outcomes = new int[Outcome.values().length];
		int cursor;
		long receipts;

		Ledger(int cells) { visits = new int[cells]; failures = new int[cells]; }

		void accept(Fields fields)
		{
			visits[fields.cell()]++;
			outcomes[fields.outcome().ordinal()]++;
			receipts += fields.receipts();
			if (fields.outcome() != Outcome.KILL) { failures[fields.cell()]++; }
			cursor++;
		}
	}

	static Path batchPath(Path root, int start)
	{
		return root.resolve(String.format(java.util.Locale.ROOT, "batch-%04d.tsv", start));
	}

	private static int batchStart(Path root, Path path) throws IOException
	{
		final String name = path.getFileName().toString();
		if (!name.matches("batch-[0-9]{4,5}\\.tsv")) { throw new IOException("Invalid outcome batch filename"); }
		final int start = Integer.parseInt(name.substring(6, name.length() - 4));
		if (start >= MAX_TRIALS || start % BATCH != 0 || !path.equals(batchPath(root, start)))
		{ throw new IOException("Invalid outcome batch ordinal"); }
		return start;
	}

	static List<Path> completedBatches(Path root) throws IOException
	{
		final int limit = MAX_TRIALS / BATCH;
		try (var paths = Files.list(root))
		{
			final var files = paths.filter(file -> file.getFileName().toString().startsWith("batch-"))
				.limit(limit + 1L).toList();
			if (files.size() > limit) { throw new IOException("Outcome ledger capacity exceeded"); }
			final var ordered = new TreeMap<Integer, Path>();
			for (Path file : files)
			{
				if (ordered.put(batchStart(root, file), file) != null) { throw new IOException("Duplicate outcome batch ordinal"); }
			}
			int cursor = 0;
			for (int start : ordered.keySet())
			{
				if (start != cursor) { throw new IOException("Outcome ledger gap"); }
				cursor += BATCH;
			}
			return List.copyOf(ordered.values());
		}
	}

	static void validateTarget(int total)
	{
		if (total < 0 || total > MAX_TRIALS || total % BATCH != 0)
		{ throw new IllegalArgumentException("Trial target must be a multiple of " + BATCH + " within 0.." + MAX_TRIALS); }
	}

	static Path plainDirectory(Path directory, Path datapack, boolean create) throws IOException
	{
		final Path root = directory.toAbsolutePath().normalize();
		final Path data = datapack.toRealPath();
		if (root.getParent() == null || !root.getParent().equals(root.getParent().toRealPath()) || root.startsWith(data) || data.startsWith(root))
		{ throw new IOException("Campaign must be in a plain directory outside the datapack"); }
		if (create && Files.notExists(root, LinkOption.NOFOLLOW_LINKS))
		{
			try { Files.createDirectory(root); }
			catch (java.nio.file.FileAlreadyExistsException ignored) { /* Another opener created it. Validate below. */ }
		}
		if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || !root.equals(root.toRealPath()))
		{ throw new IOException("Campaign directory is missing or redirected"); }
		return root;
	}

	static List<String> rows(String text) throws IOException
	{
		final var lines = text.lines().limit(BATCH + 2L).toList();
		if (lines.size() != BATCH + 1 || !text.endsWith("\n")) { throw new IOException("Invalid outcome batch"); }
		final var rows = lines.subList(0, BATCH);
		final String body = String.join("\n", rows) + "\n";
		if (!lines.getLast().equals("sha256\t" + PhantomCombatScenarioGenerator.digest(body)))
		{ throw new IOException("Outcome batch checksum mismatch"); }
		return rows;
	}

	static String read(Path path) throws IOException
	{
		return read(path, MAX_JOURNAL_BYTES);
	}

	static String read(Path path, int limit) throws IOException
	{
		try (var input = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final long size = input.size();
			if (size < 1 || size > limit) { throw new IOException("Campaign file length is outside bounds"); }
			final var buffer = ByteBuffer.allocate((int) size);
			while (buffer.hasRemaining()) { if (input.read(buffer) < 0) { throw new IOException("Truncated campaign file"); } }
			return StandardCharsets.UTF_8.newDecoder().decode(buffer.flip()).toString();
		}
	}

	static void atomicWrite(Path path, String text) throws IOException
	{
		atomicWrite(path, text, MAX_JOURNAL_BYTES, false);
	}

	static void atomicWrite(Path path, String text, int limit, boolean replace) throws IOException
	{
		final Path temporary = path.resolveSibling(path.getFileName() + ".new");
		try (var output = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
			StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
		{
			final var bytes = StandardCharsets.UTF_8.encode(text);
			if (bytes.remaining() > limit) { throw new IOException("Campaign file capacity exceeded"); }
			while (bytes.hasRemaining()) { output.write(bytes); }
			output.force(true);
		}
		if (replace) { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
		else { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE); }
	}
}
