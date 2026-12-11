package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Segment bookkeeping checks. Native estimator continuation is exercised by AcademyAdaptiveChecks. */
public final class AcademyProgram070Checks
{
	public static void main(String[] args) throws IOException
	{
		final String objective = "eb_0_1_2_0_0_0_0_22_sword";
		final String binding = "a".repeat(64);
		AcademyProgram070.Trial trial = null;
		for (String phase : List.of("FIT", "QUALIFICATION", "BLIND_EFFECT"))
		{
			final var state = new AcademyContinuation.State(trial == null ? "-" : trial.proof(), binding,
				phase + "\t\t\t\t\t0x1.0p0\t1\t1\t1\t2\tbudget\tfalse\n", "-");
			trial = AcademyProgram070.mergeTrial(trial, objective, state, Map.of("hypothesis/" + objective, 1), Set.of());
			if (!trial.open() || !trial.proof().equals(state.pin()) || !trial.active().phase().name().equals(phase))
			{ throw new AssertionError("lost " + phase); }
		}
		final var prior = trial;
		try
		{
			AcademyProgram070.mergeTrial(prior, objective, prior.active(), Map.of(), Set.of());
			throw new AssertionError("repeated continuation accepted");
		}
		catch (IOException expected)
		{
			if (!expected.getMessage().startsWith("ACADEMY_070_CONTINUATION_PARENT")) { throw expected; }
		}
		final var exhausted = new AcademyContinuation.State(prior.proof(), binding,
			"BLIND_EFFECT\tINSUFFICIENT_BLIND\t\t\t\t0x1.0p0\t48\t48\t8\t2\tbudget\tfalse\n", "-");
		trial = AcademyProgram070.mergeTrial(prior, objective, exhausted, Map.of(), Set.of());
		final long[] counts = AcademyProgram070.counts(List.of(objective), Map.of(objective, trial), new long[24]);
		if (counts[0] != 1 || counts[2] != 1 || counts[3] != 1 || counts[4] != 0 || counts[7] != 1
			|| counts[14] != 1 || counts[15] != 0 || AcademyProgram070.normalTerminal("COURSE_STORAGE_BUDGET"))
		{ throw new AssertionError("unresolved driver was not retained as a required gap"); }
		checkShardSelection();
		checkIndexRollovers();
		System.out.println("ACADEMY_070_INDEX_CHECK_OK phases=3 rollovers=2 duplicateRejected=1 requiredGap=1 shardSelection=4");
	}

	private static void checkShardSelection()
	{
		final String pin = "a".repeat(64);
		final var practiced = shard(pin, 256, 140, 2400, 7, 4);
		final var unseen = shard(pin, 256, 256, 0, 0, 0);
		final var nearBlind = shard(pin, 128, 32, 160, 0, 20);
		final var closed = shard(pin, 256, 0, 0, 100, 100);
		final var slots = List.of(practiced, unseen, nearBlind, closed);
		if (new AcademyProgram070.Index(0, pin, "-", pin, slots).next() != 1
			|| new AcademyProgram070.Index(1, pin, "-", pin, slots).next() != 2
			|| new AcademyProgram070.Index(4, pin, "-", pin, slots).next() != 1
			|| new AcademyProgram070.Index(4, pin, "-", pin, List.of(closed)).next() != -1)
		{ throw new AssertionError("Shard selection must explore, prioritize independent validation and skip closed shards"); }
	}

	private static AcademyProgram070.Slot shard(String pin, int drivers, int open, int jobs, int qualification, int blind)
	{
		final long[] metrics = new long[24];
		metrics[0] = drivers;
		metrics[10] = qualification;
		metrics[11] = blind;
		metrics[15] = open;
		metrics[17] = jobs;
		return new AcademyProgram070.Slot(pin, "-", metrics);
	}

	private static void checkIndexRollovers() throws IOException
	{
		final var scratch = AcademyCampaign.plain(Path.of(System.getProperty("java.io.tmpdir")));
		final var owner = AcademyCampaign.owned(scratch.getParent());
		if (!scratch.getFileName().toString().equals("child-temp") || !AcademyProgram070.authorizedRoot(owner)
			&& !owner.getParent().endsWith(AcademyWarmWorker.TASK))
		{ throw new IOException("ACADEMY_070_CHECK_PATH"); }
		final Path run = Files.createTempDirectory(scratch, "rollover-");
		final Path file = run.resolve("index.tsv");
		try
		{
			final String source = "a".repeat(64);
			final var first = new AcademyProgram070.Index(0, "b".repeat(64), "-", source, List.of());
			final var second = new AcademyProgram070.Index(1, "c".repeat(64), "-", source, List.of());
			final var third = new AcademyProgram070.Index(2, "d".repeat(64), "-", source, List.of());
			AcademyCourseStorage.seal(file, CombatTrainingCourseLedger.seal(first.encode()), 8192);
			if (!AcademyProgram070.switchIndex(file, first, second) || AcademyProgram070.switchIndex(file, first, second)
				|| !AcademyProgram070.switchIndex(file, second, third))
			{ throw new AssertionError("index did not continue exactly once per proof"); }
			if (!CombatTrainingCourseLedger.checked(Files.readString(file)).equals(third.encode()))
			{ throw new AssertionError("last committed head cannot be recovered"); }
			try
			{
				AcademyProgram070.switchIndex(file, first, second);
				throw new AssertionError("old writer restored an earlier segment");
			}
			catch (IOException expected)
			{
				if (!expected.getMessage().equals("ACADEMY_070_INDEX_PREDECESSOR")) { throw expected; }
			}
		}
		finally
		{
			AcademyCampaign.plain(run);
			Files.deleteIfExists(file);
			Files.deleteIfExists(run.resolve("index-write.lock"));
			Files.delete(run);
		}
	}
}
