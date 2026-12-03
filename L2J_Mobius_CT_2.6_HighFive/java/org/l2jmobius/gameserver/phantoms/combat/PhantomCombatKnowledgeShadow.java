package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;

/** Optional observation sink. The native path only captures and offers, and never queries disk. */
final class PhantomCombatKnowledgeShadow implements AutoCloseable
{
	private static final System.Logger LOGGER = System.getLogger(PhantomCombatKnowledgeShadow.class.getName());
	private static final int ADMISSION = PhantomCombatKnowledgeStore.BATCH_LIMIT;
	private final PhantomCombatKnowledgeStore _store;
	private final PhantomCombatContextCatalog _catalog;
	private final ArrayDeque<Sample> _queue = new ArrayDeque<>();
	private final ReentrantLock _queueLock = new ReentrantLock();
	private final LongAdder _backpressure = new LongAdder();
	private final LongAdder _unsupported = new LongAdder();
	private List<Sample> _pending = List.of();
	private boolean _accepting = true;

	PhantomCombatKnowledgeShadow(PhantomCombatKnowledgeStore store, PhantomCombatContextCatalog catalog)
	{
		_store = store;
		_catalog = catalog;
	}

	static PhantomCombatKnowledgeShadow open(Path datapack) throws IOException
	{
		if (!Boolean.getBoolean("phantom.combat.knowledgeV2.shadow")) { return null; }
		final String configured = System.getProperty("phantom.combat.knowledgeV2.directory");
		if (configured == null || !Path.of(configured).isAbsolute()) { throw new IOException("V2 requires an explicit absolute directory"); }
		final Path requested = Path.of(configured).normalize();
		final Path root = datapack.toRealPath();
		final Path directory = Files.exists(requested) ? requested.toRealPath()
			: requested.getParent().toRealPath().resolve(requested.getFileName().toString());
		if (directory.startsWith(root) || root.startsWith(directory))
		{ throw new IOException("V2 must use a distinct directory outside the game datapack"); }
		final var catalog = PhantomCombatContextCatalog.load(root);
		final var store = new PhantomCombatKnowledgeStore(directory, catalog.fingerprint());
		if (store.fault() != null)
		{
			store.close();
			throw new IOException("V2 store needs recovery: " + store.fault());
		}
		return new PhantomCombatKnowledgeShadow(store, catalog);
	}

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
		if (!_queueLock.tryLock())
		{
			_backpressure.increment();
			return false;
		}
		try
		{
			if (!_accepting || _queue.size() >= ADMISSION)
			{
				_backpressure.increment();
				return false;
			}
			return _queue.offer(sample);
		}
		finally { _queueLock.unlock(); }
	}

	synchronized void flush() throws IOException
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
			if (!_pending.isEmpty())
			{
				_store.append(_pending);
				_pending = List.of();
			}
		}
		finally
		{
			final long refused = _backpressure.sumThenReset();
			final long unsupported = _unsupported.sumThenReset();
			if (refused != 0 || unsupported != 0)
			{
				LOGGER.log(System.Logger.Level.WARNING, "Combat knowledge V2 shadow refused={0}, unavailable context={1}", refused, unsupported);
			}
		}
	}

	@Override
	public synchronized void close() throws IOException
	{
		_queueLock.lock();
		try { _accepting = false; }
		finally { _queueLock.unlock(); }
		try
		{
			flush();
			flush();
		}
		finally { _store.close(); }
	}
}
