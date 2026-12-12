package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Segment bookkeeping checks. Native estimator continuation is exercised by AcademyAdaptiveChecks. */
public final class AcademyProgram070Checks
{
	public static void main(String[] args) throws IOException
	{
		if (args.length == 2 && args[0].equals("--catalogue-fairness"))
		{
			checkCatalogueFairness(Path.of(args[1]));
			return;
		}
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
		checkPreparedSuccessor();
		System.out.println("ACADEMY_070_INDEX_CHECK_OK phases=3 rollovers=2 duplicateRejected=1 requiredGap=1 shardSelection=5");
	}

	private static void checkCatalogueFairness(Path file) throws IOException
	{
		final String sealed = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(file), 1024 * 1024);
		final var frozen = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(sealed));
		final var slots = new ArrayList<>(frozen.slots().stream()
			.map(slot -> new AcademyProgram070.Slot(slot.catalogue(), slot.head(), slot.counts().clone())).toList());
		final var open = new BitSet(slots.size());
		long blind = 0, qualification = 0;
		for (int i = 0; i < slots.size(); i++)
		{
			final long[] counts = slots.get(i).counts();
			if (counts[15] == 0) { continue; }
			open.set(i);
			if (counts[11] > blind || counts[11] == blind && counts[10] > qualification)
			{
				blind = counts[11];
				qualification = counts[10];
			}
		}
		if (open.isEmpty() || blind == 0)
		{ throw new AssertionError("A fixed BLIND backlog and a full open catalogue are required"); }
		final var seen = new BitSet(slots.size());
		long round = 0, validationTurns = 0;
		for (; round < 8L * open.cardinality() && !seen.equals(open); round++)
		{
			final long segment = frozen.last() + round;
			final int selected = new AcademyProgram070.Index(segment, frozen.terminal(), frozen.baseline(), frozen.source(), slots).next();
			if (selected < 0 || !open.get(selected)) { throw new AssertionError("Closed shard was selected"); }
			if (segment % 4 != 0)
			{
				final long[] counts = slots.get(selected).counts();
				if (counts[11] != blind || counts[10] != qualification) { throw new AssertionError("The pinned BLIND backlog lost priority"); }
				validationTurns++;
			}
			seen.set(selected);
			// Keep all open obligations and the validation backlog unchanged under steady work.
			slots.get(selected).counts()[17] += 4096;
		}
		if (!seen.equals(open) || validationTurns == 0 || !sealed.equals(PhantomCombatTrainingCampaign.read(file, 1024 * 1024)))
		{ throw new AssertionError("The complete accepted catalogue must remain reachable without editing its index"); }
		System.out.printf("ACADEMY_071_CATALOGUE_FAIRNESS ordinaryShards=%d reached=%d simulatedSegments=%d validationTurns=%d%n",
			open.cardinality(), seen.cardinality(), round, validationTurns);
	}

	private static void checkPreparedSuccessor() throws IOException
	{
		final var expected = new AcademyProgram070.SuccessorPreparation("a".repeat(64), "b".repeat(64), "c".repeat(64),
			"d".repeat(64), "e".repeat(64), "f".repeat(64));
		final String encoded = expected.encode();
		if (!expected.equals(AcademyProgram070.SuccessorPreparation.parse(encoded)))
		{ throw new AssertionError("A prepared candidate must round-trip with all immutable input pins"); }
		for (String invalid : List.of(encoded.replace("b".repeat(64), "c".repeat(64)),
			CombatTrainingCourseLedger.seal(CombatTrainingCourseLedger.checked(encoded).replace("b".repeat(64), "broken"))))
		{
			try
			{
				AcademyProgram070.SuccessorPreparation.parse(invalid);
				throw new AssertionError("Malformed or altered preparation accepted");
			}
			catch (IOException expectedFailure) { /* Malformed or altered receipt must fail closed. */ }
		}
		System.out.println("ACADEMY_071_PREPARATION_CHECK_OK roundtrip=1 rejected=2");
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
			|| new AcademyProgram070.Index(0, pin, "-", pin, slots).legacyNext() != 0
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
		checkIndexRollovers(scratch);
	}

	static void checkIndexRollovers(Path scratch) throws IOException
	{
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
			checkSuccessorScope(run);
			checkDrainSignal(run);
			checkSettledPartial(run);
			checkIndexedPredecessor(run, second);
		}
		finally
		{
			AcademyCampaign.plain(run);
			Files.deleteIfExists(file);
			Files.deleteIfExists(run.resolve("index-write.lock"));
			Files.delete(run);
		}
	}

	private static void checkIndexedPredecessor(Path run, AcademyProgram070.Index index) throws IOException
	{
		final Path course = Files.createDirectory(run.resolve("070-seg000001"));
		final Path manifest = course.resolve("manifest.tsv"), terminal = course.resolve("terminal.tsv");
		final String raw = "pinned fixture manifest\n";
		final String manifestPin = PhantomCombatScenarioGenerator.digest(raw);
		final String frame = CombatTrainingCourseLedger.seal("combat-trainer/course-ledger/049/1\t" + manifestPin
			+ "\t1\t" + "b".repeat(64) + "\t-\tCOURSE_WORK_BUDGET\n");
		final var accepted = index.withProof(PhantomCombatScenarioGenerator.digest(frame));
		try
		{
			AcademyCourseStorage.seal(manifest, raw, 4096);
			rejectIndexedPredecessor(run, accepted, "ACADEMY_071_INDEX_PREDECESSOR_MISSING");
			AcademyCourseStorage.seal(terminal, frame, 4096);
			AcademyProgram070.requireIndexedPredecessor(run, run, accepted);
			rejectIndexedPredecessor(run, index, "ACADEMY_071_INDEX_PREDECESSOR_TERMINAL");
			AcademyCourseStorage.atomicWrite(manifest, raw + "drift\n", 4096, true);
			rejectIndexedPredecessor(run, accepted, "ACADEMY_071_INDEX_PREDECESSOR_TERMINAL");
		}
		finally
		{
			Files.deleteIfExists(terminal);
			Files.deleteIfExists(manifest);
			Files.delete(course);
		}
		System.out.println("ACADEMY_071_INDEXED_PREDECESSOR_CHECK_OK terminal=1 rejected=3");
	}

	private static void rejectIndexedPredecessor(Path run, AcademyProgram070.Index index, String reason) throws IOException
	{
		try
		{
			AcademyProgram070.requireIndexedPredecessor(run, run, index);
			throw new AssertionError("A successor accepted a missing or changed predecessor proof");
		}
		catch (IOException expected)
		{
			if (!reason.equals(expected.getMessage())) { throw expected; }
		}
	}

	private static void checkSettledPartial(Path run) throws IOException
	{
		final String manifest = "a".repeat(64);
		final Path course = Files.createDirectory(run.resolve("paused-fixture"));
		final var storage = new AcademyCourseStorage(course, true);
		final var ledger = new CombatTrainingCourseLedger(course, manifest, 8, true, true);
		ledger.save("fixture\n");
		ledger.commit();
		final Path jobs = Files.createDirectory(course.resolve("jobs"));
		final Path lane = Files.createDirectory(AcademyCampaignWorker.jobDir(course, 1));
		final Path request = storage.reservation(1);
		final Path result = storage.result(1);
		final Path claim = lane.resolve("claim.tsv");
		final Path localResult = lane.resolve("result.tsv");
		final String checkpoint = ledger.proof();
		try
		{
			AcademyCourseStorage.seal(request, "unclaimed fixture\n", 256);
			AcademyCampaign.requireSettledPartial(course, course, manifest, 1, 8, checkpoint, 4);
			for (Path unsettled : List.of(result, claim, localResult))
			{
				AcademyCourseStorage.seal(unsettled, "unsettled fixture\n", 256);
				try
				{
					AcademyCampaign.requireSettledPartial(course, course, manifest, 1, 8, checkpoint, 4);
					throw new AssertionError("Unsettled episode was permitted at partial handoff");
				}
				catch (IOException expected)
				{
					if (!expected.getMessage().equals("ACADEMY_071_PARTIAL_UNSETTLED_JOB 1")) { throw expected; }
				}
				finally { Files.delete(unsettled); }
			}
			ledger.save("uncommitted frame\n");
			try
			{
				AcademyCampaign.requireSettledPartial(course, course, manifest, 1, 8, checkpoint, 4);
				throw new AssertionError("Uncommitted ledger frame was permitted at partial handoff");
			}
			catch (IOException expected)
			{
				if (!expected.getMessage().equals("ACADEMY_071_PARTIAL_UNCOMMITTED_FRONTIER")) { throw expected; }
			}
			System.out.println("ACADEMY_071_SETTLED_PARTIAL_OK pendingUnclaimed=1 rejectedJob=3 rejectedFrontier=1");
		}
		finally
		{
			for (Path file : List.of(request, course.resolve("frontier.tsv"), course.resolve("segments/00000.tsv"),
				lane, jobs, course.resolve("receipts"), course.resolve("segments"), course.resolve("blind-evidence"), course.resolve("generations"), course))
			{ Files.deleteIfExists(file); }
		}
	}

	private static void checkDrainSignal(Path run) throws IOException
	{
		final String epoch = "00000000-0000-0000-0000-000000000001";
		final String lease = epoch + "\t22\t100\n";
		final String later = "00000000-0000-0000-0000-000000000002\t22\t200\n";
		final Path drain = run.resolve("drain-" + epoch), stop = run.resolve("stop-" + epoch);
		try
		{
			Files.writeString(stop, lease);
			if (AcademyCampaign.drainRequested(run, lease)) { throw new AssertionError("An ordinary stop is not a drain"); }
			Files.writeString(drain, lease);
			if (!AcademyCampaign.drainRequested(run, lease) || AcademyCampaign.drainRequested(run, later))
			{ throw new AssertionError("A drain belongs only to its owner incarnation"); }
			Files.writeString(drain, later);
			try
			{
				AcademyCampaign.drainRequested(run, lease);
				throw new AssertionError("An unbound drain was accepted");
			}
			catch (IOException expected)
			{
				if (!expected.getMessage().equals("ACADEMY_071_DRAIN_OWNER")) { throw expected; }
			}
		}
		finally
		{
			Files.deleteIfExists(drain);
			Files.deleteIfExists(stop);
		}
		System.out.println("ACADEMY_071_DRAIN_SIGNAL_CHECK_OK current=1 ignored=2 invalid=1");
	}

	private static void checkSuccessorScope(Path docs) throws IOException
	{
		final String pkg = "org/l2jmobius/gameserver/phantoms/combat/";
		final String coordinator = pkg + "AcademyCampaign.class", nativeScene = pkg + "AcademyScenario066.class";
		final String executor = pkg + "AcademyWarmWorker$Group.class", manifest = "META-INF/MANIFEST.MF";
		final Path before = docs.resolve("before.jar"), after = docs.resolve("after.jar");
		try
		{
			writeProofJar(before, Map.of(coordinator, 1, nativeScene, 1, manifest, 1));
			writeProofJar(after, Map.of(coordinator, 2, nativeScene, 1, executor, 3, manifest, 1));
			if (!AcademyProgram070.compareSuccessor(before, after).equals(List.of(coordinator, executor)))
			{ throw new AssertionError("Successor delta must be exact and reproducible"); }
			for (var banned : List.of(Map.of(coordinator, 2, nativeScene, 2, manifest, 1),
				Map.of(nativeScene, 1, manifest, 1), Map.of(coordinator, 1, nativeScene, 1, manifest, 2)))
			{
				writeProofJar(after, banned);
				try
				{
					AcademyProgram070.compareSuccessor(before, after);
					throw new AssertionError("Successor can change only explicitly approved code and cannot remove a predecessor class");
				}
				catch (IOException expected)
				{
					if (!expected.getMessage().startsWith("ACADEMY_070_MEASUREMENT_")) { throw expected; }
				}
			}
		}
		finally
		{
			Files.deleteIfExists(before);
			Files.deleteIfExists(after);
		}
		System.out.println("ACADEMY_071_SUCCESSOR_SCOPE_CHECK_OK allowed=2 refused=3");
	}

	private static void writeProofJar(Path path, Map<String, Integer> entries) throws IOException
	{
		try (var jar = new java.util.jar.JarOutputStream(Files.newOutputStream(path)))
		{
			for (var entry : entries.entrySet())
			{
				jar.putNextEntry(new java.util.jar.JarEntry(entry.getKey()));
				jar.write(entry.getValue());
				jar.closeEntry();
			}
		}
	}
}
