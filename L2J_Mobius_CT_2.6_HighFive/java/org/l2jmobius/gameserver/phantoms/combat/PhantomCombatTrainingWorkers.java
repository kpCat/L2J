package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/** Owned by the offline runner. Calculation completes before the caller can pin or publish a batch. */
final class PhantomCombatTrainingWorkers implements AutoCloseable
{
	static final int MAX_WORKERS = 6;
	private final ExecutorService _pool;
	private final int _capacity;

	PhantomCombatTrainingWorkers(int capacity)
	{
		if (capacity < 1 || capacity > MAX_WORKERS) { throw new IllegalArgumentException("TRAINER_WORKERS"); }
		_capacity = capacity;
		_pool = Executors.newFixedThreadPool(capacity, Thread.ofPlatform().daemon().name("combat-rollout-", 1).factory());
	}

	<T, R> List<R> compute(List<T> requests, int allowed, Function<T, R> calculate) throws IOException
	{
		if (requests.isEmpty() || requests.size() > PhantomCombatTrainingCampaign.BATCH || allowed < 1 || allowed > _capacity)
		{ throw new IllegalArgumentException("TRAINER_COMPUTE_BOUNDS"); }
		final int lanes = Math.min(allowed, requests.size());
		if (lanes == 1) { return requests.stream().map(calculate).toList(); }
		final var tasks = new ArrayList<Callable<List<R>>>(lanes);
		for (int lane = 0; lane < lanes; lane++)
		{
			final int from = requests.size() * lane / lanes, to = requests.size() * (lane + 1) / lanes;
			tasks.add(() -> requests.subList(from, to).stream().map(calculate).toList());
		}
		try
		{
			final var ordered = new ArrayList<R>(requests.size());
			for (var result : _pool.invokeAll(tasks)) { ordered.addAll(result.get()); }
			return List.copyOf(ordered);
		}
		catch (InterruptedException error)
		{
			Thread.currentThread().interrupt();
			throw new IOException("TRAINER_COMPUTE_INTERRUPTED", error);
		}
		catch (ExecutionException error) { throw new IOException("TRAINER_COMPUTE_FAILED", error.getCause()); }
	}

	@Override
	public void close() throws IOException
	{
		_pool.shutdownNow();
		try
		{
			if (!_pool.awaitTermination(10, TimeUnit.SECONDS)) { throw new IOException("TRAINER_COMPUTE_DRAIN_TIMEOUT"); }
		}
		catch (InterruptedException error)
		{
			Thread.currentThread().interrupt();
			throw new IOException("TRAINER_COMPUTE_DRAIN_INTERRUPTED", error);
		}
	}
}
