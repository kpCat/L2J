package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.StandardOpenOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Forecast;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Stats;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.HotStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.PublishPoint;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Receipt;

public final class PhantomCombatKnowledge039Checks
{
	private static final String CONTENT = "3".repeat(64);
	private static final long NOW = 1_796_340_000_000L;
	private static final Skill SKILL = new Skill(1177, 1, 57);
	private static final Context CONTEXT = new Context(1, 10, 20, 1, 203, 0, 6, 3, Effects.EMPTY, null, 29);

	public static void main(String[] args) throws Exception
	{
		final Path directory = Path.of(args[1]);
		if (args[0].equals("faults")) { faults(directory); return; }
		if (args[0].equals("scale")) { scale(directory); return; }
		if (args[0].equals("sustain")) { sustain(directory); return; }
		if (args[0].equals("create-038"))
		{
			try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
			{
				check(store.importLegacy(Path.of(args[2])), "exact V1 archive import");
				for (int i = 1; i <= 2048; i++)
				{
					final var samples = i == 1 ? List.of(sample(i), nativeSample()) : List.of(sample(i));
					check(store.append(samples).accepted() == samples.size(), "fixture commit " + i);
				}
				check(store.size().segments() == 2048, "fixture must use the original 038 writer");
			}
			System.out.println("OLD038 bytes=" + diskBytes(directory) + " logicalCommits=2048 receipts=2049");
			return;
		}
		check(args[0].equals("continue-039"), "unknown check mode");
		try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
		{
			check(store.fault() == null && store.receiptCount() == 2049, "exact old segment and watermark compatibility");
			check(store.append(List.of(sample(1), nativeSample())).duplicate() == 2, "old namespace-specific duplicate");
			check(store.append(List.of(sample(2049))).accepted() == 1, "append beyond the old physical segment cap");
			check(store.append(List.of(sample(2050))).accepted() == 1, "future append after compaction");
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
		{
			check(store.fault() == null && store.receiptCount() == 2051 && store.size().segments() < 2048, "cold compacted recovery");
			check(store.append(List.of(sample(1), sample(1024), sample(2050), nativeSample())).duplicate() == 4, "cold exact replay");
			check(store.forecast(Source.SIMULATED, 1, SKILL, CONTEXT, 100, NOW).episodes() == 2050, "simulated moments after compaction");
			check(store.forecast(Source.NATIVE, 1, SKILL, CONTEXT, 100, NOW).episodes() == 1, "native source isolation");
			check(store.legacy().sha256().equals("c556ac9604e7866386d0536822d3fef8890000a5ff0e2daf11ed9b02e973c3f7"), "V1 raw archive hash");
			check(store.metrics().logicalCommits() == 2050, "logical commits advanced independently of the run count");
			System.out.println("CONTINUE039 bytes=" + diskBytes(directory) + " " + store.metrics());
		}
	}

	private static void sustain(Path directory) throws IOException
	{
		long merges;
		try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
		{
			check(store.receiptCount() == 0 && store.metrics().logicalCommits() == 0, "fresh 039 sustained fixture");
			for (int i = 1; i <= 2130; i++)
			{
				final var samples = i == 1 ? List.of(sample(i), nativeSample()) : List.of(sample(i));
				check(store.append(samples).accepted() == samples.size(), "available logical commit " + i);
			}
			merges = store.metrics().compactions();
			check(merges > 1 && store.metrics().activeRuns() < 32, "automatic maintenance continued over the former cap");
			System.out.println("SUSTAIN039 " + store.metrics());
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
		{
			check(store.fault() == null && store.metrics().logicalCommits() == 2130 && store.receiptCount() == 2131, "cold maintained ordinal");
			check(store.append(List.of(sample(1), nativeSample(), sample(2048), sample(2130))).duplicate() == 4, "cold replay across maintenance levels");
			check(store.forecast(Source.SIMULATED, 1, SKILL, CONTEXT, 100, NOW).episodes() == 2130, "maintained moments");
		}
	}

	private record Evidence(HashSet<Receipt> receipts, Map<Key, Stats> rows)
	{
		Evidence() { this(new HashSet<>(), new HashMap<>()); }
	}

	private static Evidence oldEvidence(Path directory) throws IOException
	{
		final var result = new Evidence();
		try (var paths = Files.list(directory))
		{
			for (Path path : paths.filter(file -> file.getFileName().toString().endsWith(".segment")).sorted().toList())
			{
				final var bytes = ByteBuffer.wrap(Files.readAllBytes(path));
				final int receipts = bytes.getInt(16), rows = bytes.getInt(20);
				int offset = 24;
				for (int i = 0; i < receipts; i++, offset += 56)
				{ check(result.receipts().add(Receipt.read(bytes, offset)), "duplicate baseline identity"); }
				for (int i = 0; i < rows; i++, offset += 92)
				{
					final var key = Key.read(bytes, offset);
					final int stat = offset + 48;
					result.rows().merge(key, new Stats(bytes.getInt(stat), bytes.getDouble(stat + 4), bytes.getDouble(stat + 12),
						bytes.getDouble(stat + 20), bytes.getDouble(stat + 28), bytes.getLong(stat + 36)), Stats::plus);
				}
			}
		}
		return result;
	}

	private static void packedEvidence(Evidence result, Path directory, long id, UUID lineage, byte[] content) throws IOException
	{
		final var path = PhantomCombatKnowledgeRun.path(directory, id);
		final var descriptor = PhantomCombatKnowledgeRun.ownedHeader(path, lineage, content, 32L * 1024 * 1024 * 1024);
		final var cache = new PhantomCombatKnowledgeRun.Cache();
		final var run = PhantomCombatKnowledgeRun.verify(path, descriptor, lineage, content, 32L * 1024 * 1024 * 1024, cache);
		final var ledger = run.ledger(cache, false);
		final var rows = run.rows(cache, false);
		for (long i = 0; i < ledger.count(); i++)
		{
			final var position = ledger.at(i);
			check(result.receipts().add(Receipt.read(position.bytes(), position.offset())), "packed duplicate identity");
		}
		for (long i = 0; i < rows.count(); i++)
		{
			final var position = rows.at(i);
			final var row = PhantomCombatKnowledgeRun.aggregate(position.bytes(), position.offset());
			result.rows().merge(row.key(), row.stats(), Stats::plus);
		}
	}

	private static void sameEvidence(Evidence left, Evidence right)
	{
		check(left.receipts().equals(right.receipts()) && left.rows().keySet().equals(right.rows().keySet()), "full key or receipt set changed");
		left.rows().forEach((key, a) ->
		{
			final var b = right.rows().get(key);
			check(a.count() == b.count() && a.latest() == b.latest() && near(a.weight(), b.weight()) && near(a.sum(), b.sum())
				&& near(a.squares(), b.squares()) && near(a.observed(), b.observed()), "moments changed for " + key);
		});
	}

	private static boolean near(double left, double right)
	{
		return Math.abs(left - right) <= 1e-12 * Math.max(1, Math.max(Math.abs(left), Math.abs(right)));
	}

	private static void scale(Path directory) throws IOException
	{
		final String content = "a".repeat(64); // The exact 037 benchmark store, produced by the baseline binary.
		final byte[] fingerprint = java.util.HexFormat.of().parseHex(content);
		final long time = 1_790_000_000_000L;
		final long bytesBefore = diskBytes(directory);
		final var witness = oldEvidence(directory);
		final var fixture = PhantomCombatKnowledge037Checks.benchmarkFixture();
		check(witness.receipts().size() == 100_000 && fixture.stream().allMatch(sample -> witness.receipts().contains(Receipt.of(sample))),
			"all 100k authoritative IDs from the 037 fixture");
		final var requests = new ArrayList<Query>();
		for (int i = 0; i < 768; i++)
		{
			final var sample = fixture.get(i * 97);
			final var skill = i % 3 == 0 ? new Skill(sample.skill.id(), sample.skill.rank(), 999) : sample.skill;
			requests.add(new Query(sample.source, sample.profile, skill, sample.context));
		}
		final var stock = requests.get(1);
		final var model = java.lang.management.ManagementFactory.getMemoryMXBean();
		final long startHeap = model.getHeapMemoryUsage().getUsed();
		long firstMerge, secondMerge, immediatelyAfter;
		try (var store = new PhantomCombatKnowledgeStore(directory, content))
		{
			final var before = new ArrayList<Forecast>();
			for (Query query : requests) { before.add(cold(store, query, time)); }
			check(store.compact(), "migrate 037 scale store");
			firstMerge = store.metrics().compactionNanos();
			final var one = store.generation();
			final var merged = new Evidence();
			packedEvidence(merged, directory, one.revision(), one.lineage(), fingerprint);
			sameEvidence(witness, merged);
			for (int i = 0; i < requests.size(); i++) { sameForecast(before.get(i), cold(store, requests.get(i), time)); }
			final var view = store.hotView(requests);
			check(store.append(List.of(sample(1))).accepted() == 1, "append after bulk compaction");
			check(view.lookup(stock, store.generation(), 100, NOW).status() == HotStatus.STALE, "hot view accepted a different revision");
			final var two = store.generation();
			packedEvidence(merged, directory, two.revision(), two.lineage(), fingerprint);
			check(store.compact(), "second merge includes the new append");
			secondMerge = store.metrics().compactionNanos() - firstMerge;
			final var three = store.generation();
			final var mergedAgain = new Evidence();
			packedEvidence(mergedAgain, directory, three.revision(), three.lineage(), fingerprint);
			sameEvidence(merged, mergedAgain);
			immediatelyAfter = diskBytes(directory);
			check(store.metrics().retainedBytes() > 0, "rollback generation bytes accounted");
			check(store.append(List.of(sample(2))).accepted() == 1, "maintenance keeps writing");
		}
		final long startOpen = System.nanoTime();
		try (var store = new PhantomCombatKnowledgeStore(directory, content))
		{
			final long reload = System.nanoTime() - startOpen;
			final long[] coldHit = new long[512], coldMiss = new long[256], warmHit = new long[512], warmMiss = new long[256];
			final var expected = new ArrayList<Forecast>();
			measureDisk(store, requests, expected, coldHit, coldMiss);
			measureDisk(store, requests, new ArrayList<>(), warmHit, warmMiss);
			final long buildStart = System.nanoTime();
			final var hot = store.hotView(requests);
			final long build = System.nanoTime() - buildStart;
			check(failsOverBudget(store, stock), "hot admission cap");
			final var generation = store.generation();
			final var metrics = store.metrics();
			final long[] hotHit = new long[5120], hotMiss = new long[2560];
			int hits = 0, misses = 0;
			for (int repetition = 0; repetition < 10; repetition++)
			{
				for (int i = 0; i < requests.size(); i++)
				{
					final long started = System.nanoTime();
					final var answer = hot.lookup(requests.get(i), generation, 100, NOW);
					final long elapsed = System.nanoTime() - started;
					final boolean hit = i % 3 != 0;
					check(answer.status() == (hit ? HotStatus.HIT : HotStatus.UNKNOWN) && answer.forecast().equals(expected.get(i)), "hot parity " + i);
					if (hit) { hotHit[hits++] = elapsed; }
					else { hotMiss[misses++] = elapsed; }
				}
			}
			check(metrics.pageReads() == store.metrics().pageReads(), "hot lookup read a file page");
			check(hot.lookup(stock, null, 100, NOW).status() == HotStatus.UNAVAILABLE, "unavailable hot view status");
			check(hot.lookup(new Query(Source.NATIVE, stock.profile(), stock.skill(), stock.context()), generation, 123, NOW)
				.forecast().predicted() == 123, "an unrequested or different source leaked into hot fallback");
			check(store.receiptCount() == 100_002 && store.append(List.of(fixture.getFirst(), fixture.getLast(), sample(1), sample(2))).duplicate() == 4,
				"age and source independent exact scale replay");
			final var size = store.size();
			check(diskBytes(directory) == metrics.activeBytes() + metrics.retainedBytes(), "actual file bytes not accounted");
			System.out.printf(Locale.ROOT, "SCALE039 receipts=%d uniqueKeys=%d before=%d afterSecond=%d finalDisk=%d ledger=%d aggregates=%d framing=%d legacy=%d retained=%d runs=%d compactionsMs=%.3f/%.3f reloadMs=%.3f cache=%d heapDeltaSample=%d hotViewEntries=%d hotBuildMs=%.3f pageReads=%d hotPageReads=0%n",
				store.receiptCount(), witness.rows().size(), bytesBefore, immediatelyAfter, diskBytes(directory), size.ledgerBytes(), size.aggregateBytes(),
				size.framingBytes(), size.legacyBytes(), metrics.retainedBytes(), size.segments(), firstMerge / 1e6, secondMerge / 1e6, reload / 1e6,
				size.cacheBytes(), model.getHeapMemoryUsage().getUsed() - startHeap, hot.entries(), build / 1e6, metrics.pageReads());
			System.out.printf(Locale.ROOT, "QUERIES039 median/p95 us coldHit=%s coldMiss=%s warmHit=%s warmMiss=%s hotHit=%s hotMiss=%s%n",
				times(coldHit), times(coldMiss), times(warmHit), times(warmMiss), times(hotHit), times(hotMiss));
		}
	}

	private static boolean failsOverBudget(PhantomCombatKnowledgeStore store, Query query) throws IOException
	{
		try { store.hotView(java.util.Collections.nCopies(PhantomCombatKnowledgeStore.HOT_VIEW_LIMIT + 1, query)); }
		catch (IllegalArgumentException expected) { return true; }
		return false;
	}

	private static void measureDisk(PhantomCombatKnowledgeStore store, List<Query> requests, List<Forecast> expected,
		long[] hitTimes, long[] missTimes) throws IOException
	{
		int hits = 0, misses = 0;
		for (int i = 0; i < requests.size(); i++)
		{
			final long start = System.nanoTime();
			final var forecast = cold(store, requests.get(i), NOW);
			final long elapsed = System.nanoTime() - start;
			final boolean hit = i % 3 != 0;
			check((forecast.episodes() > 0) == hit, "cold benchmark coverage " + i);
			if (hit) { hitTimes[hits++] = elapsed; }
			else { missTimes[misses++] = elapsed; }
			expected.add(forecast);
		}
	}

	private static Forecast cold(PhantomCombatKnowledgeStore store, Query query, long now) throws IOException
	{
		return store.forecast(query.source(), query.profile(), query.skill(), query.context(), 100, now);
	}

	private static void sameForecast(Forecast left, Forecast right)
	{
		check(left.episodes() == right.episodes() && left.latest() == right.latest() && left.classEpisodes() == right.classEpisodes()
			&& left.effectEpisodes() == right.effectEpisodes() && left.sequenceEpisodes() == right.sequenceEpisodes()
			&& left.personalEpisodes() == right.personalEpisodes() && left.situationEpisodes() == right.situationEpisodes()
			&& left.groupEpisodes() == right.groupEpisodes() && near(left.predicted(), right.predicted()) && near(left.variance(), right.variance())
			&& near(left.confidence(), right.confidence()) && near(left.meanObserved(), right.meanObserved()), "forecast changed during compaction");
	}

	private static String times(long[] values)
	{
		Arrays.sort(values);
		return String.format(Locale.ROOT, "%.3f/%.3f", values[values.length / 2] / 1e3, values[(int) Math.ceil(values.length * .95) - 1] / 1e3);
	}

	private static void faults(Path root) throws IOException
	{
		for (PublishPoint point : PublishPoint.values())
		{
			final Path directory = root.resolve(point.name());
			final boolean compact = point.name().startsWith("COMPACT");
			final boolean published = point != PublishPoint.BEFORE_MOVE && point != PublishPoint.COMPACT_BEFORE_WRITE
				&& point != PublishPoint.COMPACT_AFTER_FILES && point != PublishPoint.COMPACT_BEFORE_PUBLISH;
			final boolean[] armed = { false };
			long revision;
			try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT, stage ->
			{
				if (armed[0] && stage == point) { throw new IOException("039 injected " + point); }
			}))
			{
				store.append(List.of(sample(1), nativeSample()));
				store.append(List.of(sample(2)));
				check(store.compact(), "initial packed generation");
				store.append(List.of(sample(3)));
				revision = store.metrics().revision();
				armed[0] = true;
				final var failure = fails(() -> { if (compact) { store.compact(); } else { store.append(List.of(sample(4))); } });
				check(failure.getMessage().equals("039 injected " + point), "wrong fault: " + failure);
			}
			try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
			{
				final boolean accepted = !compact && published;
				check(store.fault() == null && store.metrics().revision() == revision + (published ? 1 : 0)
					&& store.receiptCount() == (accepted ? 5 : 4), "cold boundary at " + point + " " + store.fault());
				check(store.append(List.of(sample(1), nativeSample(), sample(2), sample(3))).duplicate() == 4, "lost exact old IDs at " + point);
				check(store.append(List.of(sample(4))).accepted() == (accepted ? 0 : 1), "wrong replay for new ID at " + point);
				check(store.append(List.of(sample(5))).accepted() == 1, "future append after " + point);
				check(store.forecast(Source.SIMULATED, 1, SKILL, CONTEXT, 100, NOW).episodes() == 5, "double or lost aggregate credit at " + point);
			}
		}
		for (String mode : List.of("missing-run", "changed-run", "missing-manifest", "changed-manifest", "missing-shared", "missing-control", "changed-control"))
		{
			final Path directory = root.resolve(mode);
			try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
			{
				store.append(List.of(sample(1), nativeSample()));
				store.compact();
				store.append(List.of(sample(2)));
			}
			final var damaged = directory.resolve(mode.equals("missing-shared") ? "packed-v2-1.run"
				: mode.endsWith("run") ? "packed-v2-2.run" : mode.endsWith("control") ? "packed-v2.control" : "packed-v2.manifest.0");
			if (mode.startsWith("missing")) { Files.delete(damaged); }
			else
			{
				final byte[] bad = Files.readAllBytes(damaged);
				bad[mode.endsWith("control") ? 0 : bad.length - 5] ^= 1;
				Files.write(damaged, bad, StandardOpenOption.TRUNCATE_EXISTING);
			}
			if (mode.equals("missing-shared"))
			{
				check(fails(() -> { try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT)) { store.receiptCount(); } })
					.getMessage().startsWith("No checked V2 generation"), "shared loss served an unverified prefix");
				continue;
			}
			try (var store = new PhantomCombatKnowledgeStore(directory, CONTENT))
			{
				final int retained = mode.endsWith("control") ? 3 : 2;
				check(store.fault() != null && store.generation() == null && store.receiptCount() == retained, "missing verified fallback for " + mode);
				check(store.forecast(Source.SIMULATED, 1, SKILL, CONTEXT, 100, NOW).episodes() == retained - 1, "fallback double counted " + mode);
				fails(() -> store.append(List.of(sample(2))));
				fails(store::compact);
			}
		}
		try (var store = new PhantomCombatKnowledgeStore(root.resolve("warm-old"), CONTENT))
		{
			store.append(List.of(sample(1)));
			final Path path = root.resolve("warm-old/000001.segment");
			final var bytes = Files.readAllBytes(path);
			bytes[24 + 15] ^= 1; // Change boot UUID, preserving the structural shape of the receipt.
			Files.write(path, bytes, StandardOpenOption.TRUNCATE_EXISTING);
			fails(store::compact);
			check(!Files.exists(root.resolve("warm-old/packed-v2.manifest.1")), "migration committed changed input despite warm old cache");
		}
		final Path foreignStore = root.resolve("foreign"), ownedStore = root.resolve("owned");
		try (var store = new PhantomCombatKnowledgeStore(foreignStore, CONTENT)) { store.append(List.of(sample(100))); }
		try (var store = new PhantomCombatKnowledgeStore(ownedStore, CONTENT))
		{
			store.append(List.of(sample(1)));
			store.append(List.of(sample(2)));
			store.compact();
			Files.copy(foreignStore.resolve("000001.segment"), ownedStore.resolve("000001.segment"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			store.append(List.of(sample(3)));
		}
		try (var store = new PhantomCombatKnowledgeStore(ownedStore, CONTENT))
		{
			check(store.fault() == null && store.receiptCount() == 3 && Files.exists(ownedStore.resolve("000001.segment"))
				&& !Files.exists(ownedStore.resolve("000002.segment")), "retirement must delete exactly the proven migration inputs");
		}
		System.out.println("FAULTS039 stages=" + PublishPoint.values().length + " committedDamageCases=7 migrationIntegrityAndOwnership=2");
	}

	@FunctionalInterface
	private interface Attempt { void run() throws IOException; }

	private static IOException fails(Attempt attempt) throws IOException
	{
		try { attempt.run(); }
		catch (IOException expected) { return expected; }
		throw new AssertionError("Expected an IOException");
	}

	private static long diskBytes(Path directory) throws java.io.IOException
	{
		long total = 0;
		try (var files = Files.list(directory))
		{
			for (Path file : files.toList()) { total += Files.size(file); }
		}
		return total;
	}

	private static Sample sample(int id)
	{
		return Sample.simulated(episode(id), 1, SKILL, CONTEXT, 100, 75 + id % 50, NOW - id * 1000L);
	}

	private static Sample nativeSample()
	{
		return Sample.nativeDamage(episode(1), 1, SKILL, CONTEXT, 100, 120, NOW - 1000);
	}

	private static Episode episode(int id) { return new Episode(new UUID(0, 39), 1, id, 203, 0, 1); }

	private static void check(boolean condition, String detail)
	{
		if (!condition) { throw new AssertionError(detail); }
	}
}
