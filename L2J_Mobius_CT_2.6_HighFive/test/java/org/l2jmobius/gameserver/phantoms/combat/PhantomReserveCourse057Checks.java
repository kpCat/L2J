package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Exercises FOLLOW against a bounded real-stock publication from the standalone 057 runner. */
public final class PhantomReserveCourse057Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length != 2 && args.length != 3) { throw new IllegalArgumentException("corpus approvedPlan [watch|comparisonCorpus]"); }
		final Path corpus = Path.of(args[0]).toRealPath();
		final String approved = args[1];
		final boolean watch = args.length == 3 && "watch".equals(args[2]);
		final var plan = PhantomReserveCourse056.readPlan(corpus, approved, true);
		check(!plan.live() && !plan.cells().isEmpty(), "bounded real-stock fixture");
		check(plan.cells().size() <= PhantomReserveCourse056.DIRECT_MAX_CELLS, "cell cap");
		check(plan.cells().stream().map(PhantomReserveCourse056.Cell::key).distinct().count() == plan.cells().size(), "exact keys");
		final var follow = new PhantomReserveCourse056.Follow(corpus, approved, true);
		if (watch)
		{
			check(follow.poll(candidate -> { throw new AssertionError("published before runner started"); }) == null, "initially waiting");
			System.out.println("WAITING_FOR_APPROVED_COURSE_057");
		}
		final long until = System.nanoTime() + Duration.ofMinutes(3).toNanos();
		PhantomReserveCourse056.Publication publication;
		do
		{
			publication = follow.poll(candidate -> check(plan.equals(candidate), "approved plan bound"));
			if (publication == null && watch) { Thread.sleep(250); }
		}
		while (publication == null && watch && System.nanoTime() < until);
		check(publication != null && publication.index().rowCount() > 0, "proof-qualified stock rows");
		check(follow.poll(ignored -> { throw new AssertionError("re-read immutable generation"); }) == publication, "stable generation");
		final var launch = PhantomReserveCourse056.readLaunch(corpus, plan);
		check(Duration.between(launch.started(), launch.deadline()).equals(Duration.ofHours(24)), "absolute 24 h deadline");
		final var index = publication.index();
		check(index.header().plan().equals(approved), "plan pin");
		for (var row : index.reserveRows())
		{
			check(index.lookup(row.key(), row.actions()).row().equals(row), "qualified action");
			check(index.lookup(row.key(), row.actions().reversed()).state() == PhantomShotSimIndex.State.POLICY_MISMATCH, "ordered action pin");
		}
		reject(() -> PhantomReserveCourse056.readPlan(corpus, approved), "RESERVE_COURSE_PLAN_HEADER");
		final String foreign = (approved.startsWith("0") ? "1" : "0") + approved.substring(1);
		reject(() -> PhantomReserveCourse056.readPlan(corpus, foreign, true), "RESERVE_COURSE_PLAN_PIN");
		final String tampered = publication.declaration().replace(approved, foreign);
		reject(() -> PhantomReserveCourse056.verify(corpus, plan, tampered), "RESERVE_COURSE_PUBLICATION_BINDING");
		if (args.length == 3 && !watch)
		{
			final Path comparison = Path.of(args[2]).toRealPath();
			final var samePlan = PhantomReserveCourse056.readPlan(comparison, approved, true);
			final var sameIndex = PhantomReserveCourse056.verify(comparison, samePlan);
			check(samePlan.equals(plan) && sameIndex.reserveRows().equals(index.reserveRows()), "repeat rows identical");
			check(results(comparison).equals(results(corpus)), "repeat verdicts and paired proof identical");
			System.out.println("VERIFIED_057_REPEAT rows=" + index.rowCount());
		}
		System.out.println("VERIFIED_057_CHECKS rows=" + index.rowCount());
	}

	private static List<String> results(Path corpus) throws IOException
	{
		final var exact = new ArrayList<String>();
		try (var files = Files.list(corpus.resolve("segments")))
		{
			for (Path segment : files.sorted().toList())
			{
				PhantomReserveCourse056.read(segment, PhantomReserveCourse056.MAX_SEGMENT).lines()
					.filter(line -> line.startsWith("R\t")).forEach(exact::add);
			}
		}
		return exact;
	}

	private static void check(boolean pass, String reason)
	{
		if (!pass) { throw new AssertionError(reason); }
	}

	@FunctionalInterface
	private interface Proof { void read() throws IOException; }

	private static void reject(Proof proof, String code) throws IOException
	{
		try { proof.read(); }
		catch (IOException expected)
		{
			if (code.equals(expected.getMessage())) { return; }
			throw expected;
		}
		throw new AssertionError(code + " accepted");
	}
}
