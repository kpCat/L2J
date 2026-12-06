package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

/** Run against a bounded real-stock course produced by the standalone trainer. */
public final class PhantomReserveCourse056Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length < 2 || args.length > 3) { throw new IllegalArgumentException("corpus approvedPlan [watch]"); }
		final Path corpus = Path.of(args[0]).toRealPath();
		final String approved = args[1];
		final var plan = PhantomReserveCourse056.readPlan(corpus, approved);
		check(!plan.cells().isEmpty() && plan.cells().stream().map(PhantomReserveCourse056.Cell::key).distinct().count() == plan.cells().size(), "exact keys");
		final var follow = new PhantomReserveCourse056.Follow(corpus, approved);
		PhantomReserveCourse056.Publication publication;
		if (args.length == 3)
		{
			check(follow.poll(candidate -> check(!candidate.live(), "bounded fixture")) == null, "initially waiting");
			System.out.println("WAITING_FOR_APPROVED_COURSE");
			final long deadline = System.nanoTime() + Duration.ofMinutes(5).toNanos();
			do
			{
				Thread.sleep(500);
				publication = follow.poll(candidate -> check(!candidate.live(), "bounded fixture"));
			}
			while (publication == null && System.nanoTime() < deadline);
		}
		else { publication = follow.poll(candidate -> check(!candidate.live(), "bounded fixture")); }
		check(publication != null, "terminal publication available");
		final var index = publication.index();
		check(follow.poll(candidate -> { throw new AssertionError("reopened verified generation"); }) == publication, "generation stable");
		check(index.rowCount() > 0, "proof-qualified real stock rows");
		check(index.header().plan().equals(approved), "approved plan");
		final var row = index.reserveRows().getFirst();
		check(index.lookup(row.key(), row.actions()).row().equals(row), "qualified preference uses production lookup");
		check(index.lookup(row.key(), row.actions().reversed()).state() == PhantomShotSimIndex.State.POLICY_MISMATCH, "ordered actions pinned");
		unsupportedPair(corpus, plan, row);
		largeOrdinal(corpus, index.header(), row);
		try
		{
			PhantomReserveCourse056.verify(corpus, plan, publication.declaration().replace(approved, "0".repeat(64)));
			throw new AssertionError("foreign declaration accepted");
		}
		catch (IOException expected) { check("RESERVE_COURSE_PUBLICATION_BINDING".equals(expected.getMessage()), "foreign declaration rejection"); }
		final String foreign = (approved.startsWith("0") ? "1" : "0") + approved.substring(1);
		try
		{
			PhantomReserveCourse056.readPlan(corpus, foreign);
			throw new AssertionError("foreign plan accepted");
		}
		catch (IOException expected)
		{
			check("RESERVE_COURSE_PLAN_PIN".equals(expected.getMessage()), "foreign plan rejection");
		}
		System.out.println("VERIFIED_056_CHECKS rows=" + index.rowCount());
	}

	private static void unsupportedPair(Path corpus, PhantomReserveCourse056.Plan plan, PhantomShotSimIndex.Row row) throws Exception
	{
		final String tag = "R\t" + row.ordinal() + "\t";
		try (var segments = Files.list(corpus.resolve("segments")))
		{
			for (Path path : segments.toList())
			{
				final var found = PhantomReserveCourse056.read(path, PhantomReserveCourse056.MAX_SEGMENT).lines().filter(r -> r.startsWith(tag)).findFirst();
				if (found.isEmpty()) { continue; }
				final String[] fields = found.get().split("\t", -1);
				final String[] proof = fields[8].split("/", -1);
				final byte[] pairs = Base64.getUrlDecoder().decode(proof[1]);
				// Keep the structural counts, first-charge mask and look chain valid; remove the decisive pair.
				java.util.Arrays.fill(pairs, 1, PhantomCombatPairedEvidence.BYTES, (byte) 0);
				fields[8] = proof[0] + "/" + Base64.getUrlEncoder().withoutPadding().encodeToString(pairs);
				try
				{
					PhantomReserveCourse056.result(plan, row.ordinal(), String.join("\t", fields));
					throw new AssertionError("qualified row accepted without a decisive pair");
				}
				catch (IOException expected) { check("RESERVE_COURSE_RESULT_PAIR".equals(expected.getMessage()), "paired qualification"); }
				return;
			}
		}
		throw new AssertionError("no witness segment for qualified row");
	}

	private static void largeOrdinal(Path corpus, PhantomShotSimIndex.Header source, PhantomShotSimIndex.Row row) throws Exception
	{
		final Path staging = Files.createTempDirectory(corpus.getParent(), "index056-");
		Path published = null;
		try
		{
			final int ordinal = 65_536;
			final var header = new PhantomShotSimIndex.Header(source.source(), source.stock(), source.artifacts(), source.inputs(),
				source.plan(), source.coverage(), source.launch(), source.terminalProof(), source.terminal(), source.started(),
				source.published(), source.sourcePublicationSha(), ordinal + 1, ordinal + 1, true);
			final var high = new PhantomShotSimIndex.Row(row.key(), row.actions(), row.preferred(), ordinal, 0, row.rounds(),
				row.paid(), row.frame(), row.witness());
			published = PhantomShotSimIndex.publishCourse(staging, header, List.of(high), 4096);
			final String pin = published.getFileName().toString().substring(0, 64);
			check(PhantomShotSimIndex.openCourse(published, pin, header).reserveRows().equals(List.of(high)), "32-bit course ordinal");
		}
		finally
		{
			if (published != null) { Files.delete(published); }
			Files.delete(staging);
		}
	}

	private static void check(boolean pass, String reason)
	{
		if (!pass) { throw new AssertionError(reason); }
	}
}
