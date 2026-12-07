package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.LegacySelection;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.ActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;

/** Optional observation sink and off-tick owner of the native decision view. */
final class PhantomCombatKnowledgeShadow implements AutoCloseable
{
	private static final System.Logger LOGGER = System.getLogger(PhantomCombatKnowledgeShadow.class.getName());
	private static final int ADMISSION = PhantomCombatKnowledgeStore.BATCH_LIMIT;
	private static final ProcessHandle PROCESS = ProcessHandle.current();
	private static final String STATUS_FILE = "runtime-status.json";
	private static final String[] KINDS = { "soloSkill", "soloBasic", "owner", "servitor", "pet", "other" };

	private record Runtime(Path directory, UUID boot, String bootstrap, String v1Selected, Path followStatus) { }

	private final PhantomCombatKnowledgeStore _store;
	private final PhantomCombatContextCatalog _catalog;
	private final Runtime _runtime;
	private final PhantomNativeCombatAdvisor _advisor;
	private final ArrayDeque<Sample> _queue = new ArrayDeque<>();
	private final ReentrantLock _queueLock = new ReentrantLock();
	private final LongAdder _offered = new LongAdder();
	private final LongAdder _contended = new LongAdder();
	private final LongAdder _full = new LongAdder();
	private final LongAdder _closing = new LongAdder();
	private final LongAdder _unavailable = new LongAdder();
	private final LongAdder _refused = new LongAdder();
	private final LongAdder _unsupported = new LongAdder();
	private final AtomicLongArray _admittedByKind = new AtomicLongArray(KINDS.length);
	private final long[] _committedByKind = new long[KINDS.length];
	private List<Sample> _pending = List.of();
	private long _duplicates;
	private long _reconciled;
	private volatile boolean _accepting = true;
	private boolean _closed;
	private volatile boolean _terminal;
	private IOException _problem;
	private AcademyLiveFeedback _academyFeedback;

	PhantomCombatKnowledgeShadow(PhantomCombatKnowledgeStore store, PhantomCombatContextCatalog catalog)
	{
		this(store, catalog, null);
	}

	private PhantomCombatKnowledgeShadow(PhantomCombatKnowledgeStore store, PhantomCombatContextCatalog catalog, Runtime runtime)
	{
		_store = store;
		_catalog = catalog;
		_runtime = runtime;
		final Path matched = runtime == null || !runtime.directory().getFileName().toString().equals("combat-v2") ? null
			: runtime.directory().resolveSibling("combat-training").resolve("export");
		final String staticPin = System.getProperty(PhantomNativeCombatAdvisor.MATCHED_PROPERTY, "OFF");
		final String configuredFollow = System.getProperty(PhantomSimPublicationFollow.PROPERTY, "OFF");
		PhantomSimPublicationFollow follow = null;
		if (!configuredFollow.equals("OFF") && runtime != null && runtime.followStatus() != null && matched != null
			&& staticPin.matches("(SHADOW|ADVISE):[a-f0-9]{64}:[a-f0-9]{64}"))
		{
			try
			{
				final var policy = PhantomSimPublicationFollow.Policy.parse(configuredFollow, staticPin.substring(staticPin.lastIndexOf(':') + 1));
				final Path tools = runtime.followStatus().getParent();
				final var compatibility = !PhantomSimCompatibility052.PLAN.equals(policy.plan()) ? null
					: new PhantomSimCompatibility052(tools.getParent().getParent().resolve("game"), tools,
						matched.resolveSibling("adaptive-049-course"), ServerConfig.DATAPACK_ROOT.toPath(), Path.of("."));
				follow = new PhantomSimPublicationFollow(policy, runtime.followStatus(), matched,
					runtime.directory().resolve("sim049-last-good-" + policy.plan() + ".tsv"), compatibility);
			}
			catch (IllegalArgumentException | java.time.DateTimeException invalid) { /* Report invalid opt-in; retain the fixed pin. */ }
		}
		final Path paidGame = runtime == null || runtime.followStatus() == null ? null
			: runtime.directory().getParent().resolveSibling("game");
		_advisor = new PhantomNativeCombatAdvisor(store, System.getProperty(PhantomNativeCombatAdvisor.MODE_PROPERTY, "OFF"),
			matched, staticPin, catalog, follow, follow == null && !configuredFollow.equals("OFF"), paidGame);
	}

	static PhantomCombatKnowledgeShadow open(Path datapack) throws IOException
	{
		return open(datapack, UUID.randomUUID(), new LegacySelection(null, null, false), 0);
	}

	static PhantomCombatKnowledgeShadow open(Path datapack, UUID boot, LegacySelection selected, long revision) throws IOException
	{
		if (!Boolean.getBoolean("phantom.combat.knowledgeV2.shadow")) { return null; }
		final Path root = datapack.toRealPath();
		final Path directory = checkedDirectory(root);
		if (selected.invalid()) { throw new IOException("No valid V1 checkpoint (current and fallback were rejected or unavailable)"); }
		final var catalog = PhantomCombatContextCatalog.load(root);
		final var store = PhantomCombatKnowledgeStore.openNative(directory, catalog.fingerprint());
		try
		{
			final String bootstrap = store.initializeNativeRuntime(selected.bytes(), false);
			final Path dist = root.getParent();
			final Path status = dist != null && dist.endsWith("dist") && root.endsWith("game") && directory.equals(dist.resolve("learned/combat-v2"))
				? dist.resolve("tools/combat-training/trainer-status.json") : null;
			final var shadow = new PhantomCombatKnowledgeShadow(store, catalog, new Runtime(directory, boot, bootstrap, selected.name(), status));
			try { shadow._academyFeedback = AcademyLiveFeedback.open(root, directory); }
			catch (IOException | RuntimeException refused) { LOGGER.log(System.Logger.Level.WARNING, "Academy live feedback unavailable", refused); }
			shadow.publishStatus("ACTIVE", revision);
			return shadow;
		}
		catch (IOException | RuntimeException e)
		{
			try { store.close(); }
			catch (IOException closeError) { e.addSuppressed(closeError); }
			throw e;
		}
	}

	private static Path checkedDirectory(Path root) throws IOException
	{
		final String configured = System.getProperty("phantom.combat.knowledgeV2.directory");
		if (configured == null || !Path.of(configured).isAbsolute()) { throw new IOException("V2 requires an explicit absolute directory"); }
		final Path requested = Path.of(configured).normalize();
		if (requested.startsWith(root) || root.startsWith(requested))
		{ throw new IOException("V2 must use a distinct directory outside the game datapack"); }
		final Path dist = root.getParent();
		final boolean standardLayout = root.endsWith("game") && dist != null && dist.endsWith("dist");
		final boolean canonical = standardLayout && requested.equals(dist.resolve("learned/combat-v2"));
		if (standardLayout && requested.startsWith(dist) && !canonical)
		{ throw new IOException("The only V2 destination within dist is learned/combat-v2"); }
		if (!canonical && !Files.isDirectory(requested.getParent(), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("An external V2 destination requires an existing directory as its parent"); }
		Path ancestor = requested.getRoot();
		for (Path component : requested)
		{
			ancestor = ancestor.resolve(component);
			if (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) { continue; }
			final var attributes = Files.readAttributes(ancestor, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			if (!attributes.isDirectory() || attributes.isOther() || !ancestor.equals(ancestor.toRealPath()))
			{ throw new IOException("V2 destination intersects a link, reparse point or non-directory: " + ancestor); }
		}
		return requested;
	}

	static void refused(UUID boot, Exception problem)
	{
		logState("REFUSED", boot, problem);
	}

	private static void logState(String state, UUID boot, Exception problem)
	{
		LOGGER.log(System.Logger.Level.WARNING, "{\"version\":1,\"state\":" + quoted(state) + ",\"serverBoot\":" + quoted(boot)
			+ ",\"pid\":" + PROCESS.pid() + ",\"processStartedUtc\":" + quoted(PROCESS.info().startInstant().orElse(null))
			+ ",\"updatedUtc\":" + quoted(Instant.now()) + ",\"cause\":" + quoted(problem.getMessage()) + "}");
	}

	boolean accepting() { return _accepting; }
	PhantomNativeCombatAdvisor advisor() { return _accepting ? _advisor : null; }

	Context capture(Player actor, Skill skill, PhantomCombatExperience.Context stock)
	{
		try
		{
			final var context = _catalog.capture(actor, skill, stock);
			if (context != null) { return context; }
		}
		catch (RuntimeException ignored)
		{
			// Failure to describe optional evidence leaves the native cast and V1 path eligible.
		}
		_unsupported.increment();
		return null;
	}

	boolean offer(Sample sample)
	{
		_offered.increment();
		if (sample.source != Source.NATIVE)
		{
			_refused.increment();
			return false;
		}
		if (!_accepting)
		{
			admissionStopped();
			return false;
		}
		if (!_queueLock.tryLock())
		{
			_contended.increment();
			return false;
		}
		try
		{
			if (!_accepting)
			{
				admissionStopped();
				return false;
			}
			if (_queue.size() >= ADMISSION)
			{
				_full.increment();
				return false;
			}
			_queue.add(sample);
			_admittedByKind.incrementAndGet(kind(sample));
			return true;
		}
		finally { _queueLock.unlock(); }
	}

	private void admissionStopped()
	{
		if (_terminal) { _unavailable.increment(); }
		else { _closing.increment(); }
	}

	private static int kind(Sample sample)
	{
		if (sample.nativeLink != null)
		{
			return switch (sample.nativeLink.subject())
			{
				case OWNER -> 2;
				case SERVITOR -> 3;
				case PET -> 4;
				default -> 5;
			};
		}
		if (sample.skill.kind() == ActionKind.BASIC_ATTACK) { return 1; }
		return sample.context.route() == 1 ? 0 : 5;
	}

	void flush() throws IOException { flush(-1); }

	synchronized void flush(long v1Revision) throws IOException
	{
		if (_closed) { return; }
		if (!_terminal)
		{
			try { commitPending(); }
			catch (IOException e)
			{
				_advisor.invalidate();
				try { publishStatus("DEGRADED", v1Revision); }
				catch (IOException statusError) { e.addSuppressed(statusError); }
				throw e;
			}
			_advisor.refresh(System.nanoTime());
		}
		publishStatus(_problem == null ? "ACTIVE" : "DEGRADED", v1Revision);
	}

	private void commitPending() throws IOException
	{
		if (_pending.isEmpty())
		{
			_queueLock.lock();
			try
			{
				_pending = new ArrayList<>(_queue);
				_queue.clear();
			}
			finally { _queueLock.unlock(); }
		}
		try
		{
			if (_pending.isEmpty()) { return; }
			final var result = _store.appendNative(_pending);
			if (_academyFeedback != null)
			{
				try { _academyFeedback.committed(_store.generation(), result.newSamples()); }
				catch (IOException | RuntimeException refused)
				{
					_academyFeedback = null;
					LOGGER.log(System.Logger.Level.WARNING, "Academy live feedback stopped after the V2 commit", refused);
				}
			}
			for (Sample sample : result.newSamples())
			{
				_committedByKind[kind(sample)]++;
				if (sample.context.route() == PhantomCombatKnowledge.ORDINARY_ACTION_ROUTE || sample.ordinaryAction != null)
				{ _advisor.action(PhantomNativeCombatAdvisor.ActionEvent.COMMITTED); }
			}
			_duplicates += result.commit().duplicate();
			if (result.reconciled()) { _reconciled++; }
			_pending = List.of();
			if (_store.fault() != null) { throw new IOException(_store.fault()); }
			_problem = null;
		}
		catch (IOException | RuntimeException failure)
		{
			_problem = failure instanceof IOException io ? io : new IOException("V2 append failed", failure);
			if (_store.fault() != null || failure instanceof RuntimeException)
			{
				_terminal = true;
				stopAdmission();
			}
			throw _problem;
		}
	}

	void stopAdmission()
	{
		_queueLock.lock();
		try
		{
			_accepting = false;
			_advisor.invalidate();
		}
		finally { _queueLock.unlock(); }
	}

	void schedulerUnavailable(long v1Revision)
	{
		_problem = new IOException("Combat knowledge checkpoint scheduler is unavailable");
		_terminal = true;
		try { close(v1Revision); }
		catch (IOException e) { refused(_runtime.boot(), e); }
	}

	@Override
	public void close() throws IOException { close(-1); }

	synchronized void close(long v1Revision) throws IOException
	{
		if (_closed)
		{
			if (_problem != null) { throw _problem; }
			return;
		}
		stopAdmission();
		try
		{
			if (_terminal) { throw _problem; }
			commitForClose();
			commitForClose();
			if (!_pending.isEmpty() || !_queue.isEmpty()) { throw new IOException("V2 shutdown did not drain admissions"); }
			publishStatus("CLOSED", v1Revision);
		}
		catch (IOException | RuntimeException e)
		{
			_problem = e instanceof IOException io ? io : new IOException("V2 close failed", e);
			try { publishStatus("DEGRADED", v1Revision); }
			catch (IOException | RuntimeException statusError)
			{
				if (statusError != _problem) { _problem.addSuppressed(statusError); }
			}
		}
		finally
		{
			_closed = true;
			try { _store.close(); }
			catch (IOException closeError)
			{
				if (_problem == null) { _problem = closeError; }
				else { _problem.addSuppressed(closeError); }
				if (_runtime != null) { logState("DEGRADED", _runtime.boot(), closeError); }
			}
		}
		if (_problem != null) { throw _problem; }
	}

	private void commitForClose() throws IOException
	{
		try { commitPending(); }
		catch (IOException first)
		{
			if (_terminal) { throw first; }
			try { commitPending(); }
			catch (IOException retry)
			{
				if (retry != first) { retry.addSuppressed(first); }
				throw retry;
			}
		}
	}

	private void publishStatus(String state, long v1Revision) throws IOException
	{
		if (_runtime == null) { return; }
		final int queue;
		final long[] admitted = new long[KINDS.length];
		_queueLock.lock();
		try
		{
			queue = _queue.size();
			for (int i = 0; i < admitted.length; i++) { admitted[i] = _admittedByKind.get(i); }
		}
		finally { _queueLock.unlock(); }
		final long contended = _contended.sum(), full = _full.sum(), closing = _closing.sum(), refused = _refused.sum();
		final long unavailable = _unavailable.sum();
		final var legacy = _store.legacy();
		final var metrics = _store.metrics();
		final var size = _store.size();
		final String reason = _problem == null ? _store.fault() : _problem.getMessage();
		final String json = "{\"version\":1,\"state\":" + quoted(state)
			+ ",\"serverBoot\":" + quoted(_runtime.boot()) + ",\"pid\":" + PROCESS.pid()
			+ ",\"processStartedUtc\":" + quoted(PROCESS.info().startInstant().orElse(null)) + ",\"updatedUtc\":" + quoted(Instant.now())
			+ ",\"catalogFingerprint\":" + quoted(_store.contentFingerprint()) + ",\"lineage\":" + quoted(_store.nativeLineage())
			+ ",\"bootstrap\":" + quoted(_runtime.bootstrap()) + ",\"v1Selected\":" + quoted(_runtime.v1Selected())
			+ ",\"v1Revision\":" + (v1Revision < 0 ? "null" : v1Revision)
			+ ",\"legacySha256\":" + quoted(legacy == null ? null : legacy.sha256())
			+ ",\"legacyRevision\":" + (legacy == null ? "null" : legacy.revision())
			+ ",\"legacyCrc32c\":" + (legacy == null ? "null" : legacy.crc())
			+ ",\"legacySharedKeys\":" + (legacy == null ? 0 : legacy.shared().size())
			+ ",\"legacyPersonalKeys\":" + (legacy == null ? 0 : legacy.personal().values().stream().mapToInt(java.util.Map::size).sum())
			+ ",\"legacySampleKeys\":" + (legacy == null ? 0 : legacy.samples().size())
			+ ",\"cause\":" + quoted(reason) + ",\"admissionOpen\":" + _accepting + ",\"queueCapacity\":" + ADMISSION
			+ ",\"queue\":" + queue + ",\"pending\":" + _pending.size() + ",\"offered\":" + _offered.sum()
			+ ",\"accepted\":" + total(admitted) + ",\"rejected\":" + (contended + full + closing + refused + unavailable)
			+ ",\"contended\":" + contended + ",\"queueFull\":" + full + ",\"closing\":" + closing
			+ ",\"refused\":" + refused + ",\"unavailable\":" + unavailable + ",\"unsupportedContext\":" + _unsupported.sum()
			+ ",\"committed\":" + total(_committedByKind) + ",\"duplicate\":" + _duplicates
			+ ",\"reconciledCommits\":" + _reconciled
			+ ",\"admittedByKind\":" + byKind(admitted) + ",\"committedByKind\":" + byKind(_committedByKind)
			+ ",\"receipts\":" + metrics.receipts() + ",\"nativeReceipts\":" + metrics.receipts()
			+ ",\"logicalCommits\":" + metrics.logicalCommits() + ",\"revision\":" + metrics.revision()
			+ ",\"runs\":" + metrics.activeRuns() + ",\"compactions\":" + metrics.compactions()
			+ ",\"activeBytes\":" + metrics.activeBytes() + ",\"retainedBytes\":" + metrics.retainedBytes()
			+ ",\"ledgerBytes\":" + size.ledgerBytes() + ",\"aggregateBytes\":" + size.aggregateBytes()
			+ ",\"framingBytes\":" + size.framingBytes() + ",\"legacyArchiveBytes\":" + size.legacyBytes()
			+ ",\"decisionAdvisor\":" + _advisor.status(System.nanoTime()) + "}\n";
		final Path file = _runtime.directory().resolve(STATUS_FILE);
		if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("Invalid V2 runtime status path"); }
		final Path pending = Files.createTempFile(_runtime.directory(), "runtime-status-", ".writing");
		try
		{
			Files.writeString(pending, json);
			Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		}
		finally { Files.deleteIfExists(pending); }
	}

	private static long total(long[] counters) { return java.util.Arrays.stream(counters).sum(); }

	private static String byKind(long[] counts)
	{
		final var result = new StringJoiner(",", "{", "}");
		for (int i = 0; i < counts.length; i++) { result.add(quoted(KINDS[i]) + ":" + counts[i]); }
		return result.toString();
	}

	private static String quoted(Object value)
	{
		return value == null ? "null" : "\"" + value.toString().replaceAll("[\\p{Cntrl}]", " ")
			.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}
}
