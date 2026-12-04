package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Checkpoint ordering, continuation, corruption and terminal fencing, without a database. */
public final class PhantomCombatTrainingCourse049Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path scratch = Path.of(args[0]).toRealPath();
		final Path directory = Files.createTempDirectory(scratch, "course-049-");
		final String plan = "c".repeat(64);
		var journal = new CombatTrainingCourseLedger(directory, plan, 5000, true);
		journal.save("first look\n");
		journal = new CombatTrainingCourseLedger(directory, plan, 5000, false);
		check(journal.cursor() == 0 && "first look\n".equals(journal.active()), "recover unsealed frontier only");
		journal.save("first finished\n");
		journal.commit();
		final String original = Files.readString(directory.resolve("segments/00000.tsv"));
		journal.save("second look\n");
		journal = new CombatTrainingCourseLedger(directory, plan, 5000, false);
		check(journal.cursor() == 1 && "second look\n".equals(journal.active()), "recover exact committed prefix and frontier");
		check(original.equals(Files.readString(directory.resolve("segments/00000.tsv"))), "no rewrite of closed entries");
		journal.finish("COURSE_DEADLINE");
		journal = new CombatTrainingCourseLedger(directory, plan, 5000, false);
		check("COURSE_DEADLINE".equals(journal.terminal()) && journal.cursor() == 1, "terminal preserved with incomplete tail");
		try { journal.commit(); throw new AssertionError("terminal accepted a new commit"); }
		catch (IOException expected) { /* A terminal checkpoint cannot reopen. */ }
		Files.writeString(directory.resolve("segments/00000.tsv"), original.replace("finished", "tampered"));
		try { new CombatTrainingCourseLedger(directory, plan, 5000, false); throw new AssertionError("tampered committed proof accepted"); }
		catch (IOException expected) { /* The digest and chain authenticate the checkpoint. */ }
		System.out.println("049 append-only course checkpoint and restart guards: PASS");
		if (args.length == 2 && args[1].equals("worker-cap")) { benchmark(); }
	}

	private static void benchmark() throws Exception
	{
		final Path stock = Path.of(".").toRealPath();
		StockCombatTrainingCapture.start(stock);
		try (var workers = new PhantomCombatTrainingWorkers(6))
		{
			final var curriculum = new CombatTrainingCurriculum(stock);
			final var fixtures = new java.util.ArrayList<PhantomCombatScalarTraining.Fixture>();
			for (int index = 40; index < 90 && fixtures.size() < 4; index++)
			{
				final var attempt = curriculum.attempt(CombatTrainingCurriculum.Domain.GRADED, index);
				if (attempt.fixture() != null && !attempt.fixture().solo().skills().isEmpty()) { fixtures.add(attempt.fixture().solo()); }
			}
			check(fixtures.size() == 4, "four real stock fixtures for health cap benchmark");
			final var requests = IntStream.range(0, 32).boxed().toList();
			final java.util.function.Function<Integer, List<PhantomCombatScalarTraining.Result>> rollout = index ->
			{
				final var fixture = fixtures.get(index % fixtures.size());
				return IntStream.range(-1, fixture.skills().size()).mapToObj(opener ->
					PhantomCombatScalarTraining.compare(fixture, opener, 49002L + index).candidate()).toList();
			};
			check(workers.compute(requests, 4, rollout).equals(workers.compute(requests, 6, rollout)), "4/6 ordered proof equality");
			final long[] four = new long[3], six = new long[3];
			for (int i = 0; i < four.length; i++)
			{
				if (i % 2 == 0)
				{
					four[i] = elapsed(workers, requests, 4, rollout);
					six[i] = elapsed(workers, requests, 6, rollout);
				}
				else
				{
					six[i] = elapsed(workers, requests, 6, rollout);
					four[i] = elapsed(workers, requests, 4, rollout);
				}
			}
			java.util.Arrays.sort(four);
			java.util.Arrays.sort(six);
			System.out.printf(java.util.Locale.ROOT, "049 stock cap, 128 blocks per measured lane: four=%.3fms six=%.3fms ratio=%.3f%n",
				four[1] / 1e6, six[1] / 1e6, (double) four[1] / six[1]);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static <T> long elapsed(PhantomCombatTrainingWorkers workers, List<Integer> requests, int lanes,
		java.util.function.Function<Integer, T> rollout) throws IOException
	{
		final long start = System.nanoTime();
		for (int batch = 0; batch < 4; batch++) { workers.compute(requests, lanes, rollout); }
		return System.nanoTime() - start;
	}

	private static void check(boolean ok, String message)
	{
		if (!ok) { throw new AssertionError(message); }
	}
}
