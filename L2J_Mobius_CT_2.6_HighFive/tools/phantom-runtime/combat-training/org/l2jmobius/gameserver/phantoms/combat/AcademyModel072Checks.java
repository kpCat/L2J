package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanisticModel.Rule;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Approval;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Boundary;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Handoff;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.NativeInputs;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Release;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Selection;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.SegmentBinding;

/** No native execution or publication. The benchmark reads definitions for identical catalogue rank references. */
public final class AcademyModel072Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 7 && args[0].equals("--model-admission") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			final Path scratch = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path source = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
			if (!args[3].matches("[a-z0-9-]{1,32}")) { throw new IllegalArgumentException("Model plan directory name"); }
			checkModelAdmission(Files.createTempDirectory(scratch, "model-check-"), source, args[3], args[4], args[5], args[6]);
			return;
		}
		if (args.length == 7 && args[0].equals("--replayed-partial") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			AcademyProgram070.checkReplayedPartial(Path.of(args[2]), AcademyFactorizedPlan.ownedRun(Path.of(args[1])),
				args[3], args[4], args[5], args[6]);
			return;
		}
		if (args.length == 5 && args[0].equals("--accepted-release") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			checkArchivedHandoff(AcademyFactorizedPlan.ownedRun(Path.of(args[1])), args[2], args[3], args[4]);
			return;
		}
		if (args.length == 2 && args[0].equals("--release") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			checkLineage(Files.createTempDirectory(root, "release-check-"));
			checkReleaseRollovers(Files.createTempDirectory(root, "index-check-"));
			AcademyProgram070Checks.checkIndexRollovers(root);
			return;
		}
		if (args.length == 3 && args[0].equals("--archive-ranks") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path stock = AcademyCampaign.plain(Path.of("."));
			require(stock.startsWith(root) && !stock.equals(root));
			AcademyCampaign.loadCatalogueStock(stock, true);
			AcademyStockDebit071.checkLoadedRankParity(stock, AcademyCampaign.plain(Path.of(args[2])), AcademyMechanisticModel::rank);
			System.exit(0);
			return;
		}
		if (args.length != 3 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyModel072Checks --model-reader <owned run> <plan directory> | --archive-ranks <owned run> <sealed course069>"); }
		final boolean modelReader = args[0].equals("--model-reader");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[modelReader ? 1 : 0]));
		final Path plan = AcademyCampaign.plain(Path.of(args[modelReader ? 2 : 1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(plan.startsWith(root) && stock.startsWith(root) && !plan.equals(root) && !stock.equals(root));
		final Path scratch = Files.createTempDirectory(root, "release-check-");
		checkLineage(scratch);
		final String stockPin = AcademyKnowledge.stockPin(stock, true);
		if (modelReader)
		{
			final var pins = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(plan.resolve("summary.tsv")), 64 * 1024).lines().toList();
			require(pins.contains("stock\t" + stockPin) && pins.contains("engine\t" + AcademyKnowledge.enginePin())
				&& pins.contains("trainer\t" + AcademyCampaign.trainerPin()) && pins.contains("model\t" + AcademyMechanisticModel.schema()));
		}
		reject(() -> AcademyKnowledge.load(plan.resolve("summary.tsv"), stockPin));
		AcademyCampaign.loadCatalogueStock(stock, true);
		checkStock();
		if (!modelReader)
		{ AcademyStockDebit071.checkLoadedRankParity(stock, AcademyCampaign.plain(Path.of(args[2])), AcademyMechanisticModel::rank); }
		benchmark(plan);
		System.out.println("ACADEMY_072_CHECKS_OK releaseEdges=2 wrongParent=1 wrongSchema=1 wrongDelta=1 replacedBoundary=1 oldDescriptor=1 modelRejectedByReader=1");
		System.exit(0);
	}

	private static void checkModelAdmission(Path scratch, Path source, String name, String pin, String stock, String index) throws IOException
	{
		final Path data = AcademyCampaign.plain(source.resolve(name));
		final String summary = read(AcademyCampaign.plain(data.resolve("summary.tsv")), 64 * 1024);
		final String workload = read(AcademyCampaign.plain(data.resolve("workload.tsv")), 4 * 1024 * 1024);
		final var actual = AcademyReleaseModelPlan.inspect(data, summary, pin, stock, index);
		final Path modelEngine = source.resolve("GameServer.jar"), modelTrainer = source.resolve("PhantomCombatTrainer.jar");
		actual.verifyBinaries(modelEngine, modelTrainer);
		final String nativeEngine = AcademyKnowledge.enginePin();
		require(actual.bounds() == null && !nativeEngine.equals(actual.engine()));
		rejectModel("ACADEMY_MODEL_PLAN_BASELINE", () -> AcademyReleaseModelPlan.inspect(data, summary, pin, stock, digest("wrong index")));
		rejectModel("ACADEMY_MODEL_PLAN_SCOPE", () -> AcademyReleaseModelPlan.inspect(data, summary, pin, digest("wrong stock"), index));
		rejectModel("ACADEMY_MODEL_PLAN_FILE_PIN", () -> actual.verifyBinaries(PhantomSimCompatibility052.strictLoadedJar(AcademyKnowledge.class), modelTrainer));

		final Path bank = Files.createDirectory(scratch.resolve("admissions")), versions = Files.createDirectory(scratch.resolve("versions"));
		final String gate = entry(AcademyReleaseAdmission.class), verifier = entry(AcademyReleaseModelPlan.class);
		final String previousEvaluator = jar(scratch, versions, 1, List.of(gate));
		final String trainer = jar(scratch, versions, 2, List.of(gate, verifier));
		final var inputs = new NativeInputs(nativeEngine, stock, digest("fixture geo"), digest("fixture dependencies"), digest("fixture source"));
		final var boundary = new Boundary(index, digest("fixture manifest"), digest("fixture checkpoint"), digest("fixture acceptance"),
			digest("fixture baseline"), digest("fixture continuation"));
		final String benchmark = "PROTOCOL_FIXTURE_ONLY no measured workload\n", report = "PROTOCOL_FIXTURE_ONLY no production approval\n";
		AcademyCourseStorage.seal(bank.resolve(digest(benchmark) + ".benchmark.tsv"), benchmark, 4096);
		AcademyCourseStorage.seal(bank.resolve(digest(report) + ".report.md"), report, 4096);
		copyModelFixture(data, bank, summary, workload);
		final var open = modelRelease(bank, summary, inputs, boundary, trainer, previousEvaluator, benchmark, report, true);
		rejectModel("ACADEMY_RELEASE_ADMISSION_OPEN_MODEL_WORKLOAD", () -> AcademyReleaseAdmission.require(scratch, open, versions));
		final var legacy = modelRelease(bank, summary, inputs, boundary, trainer, previousEvaluator, benchmark, report, false);
		rejectModel("ACADEMY_RELEASE_ADMISSION_PLAN_SCHEMA", () -> AcademyReleaseAdmission.require(scratch, legacy, versions));

		// The synthetic cost values below test the protocol only. The source export stays open and is never overwritten.
		final String protocolWork = workload.replace("qualifiedEta\tUNKNOWN\n",
			"qualifiedEta\tBOUNDED\nqualifiedEtaLowerHours\t24\nqualifiedEtaUpperHours\t48\nqualifiedNativeLowerBound\t900\n")
			.replace("qualifiedWorkloadUpperBound\tUNKNOWN\n", "qualifiedWorkloadUpperBound\t1400\n")
			.replace("fullScopeCompression\tUNPROVEN\n", "fullScopeCompression\tPROVEN\n")
			.replace("modelWorkloadUpperBound\tUNKNOWN\n", "modelWorkloadUpperBound\t6200\n");
		final String protocolSummary = summary.replace("qualifiedWorkloadUpperBound\tUNKNOWN\n", "qualifiedWorkloadUpperBound\t1400\n")
			.replace("provenNativeJobsSaved\t0\n", "provenNativeJobsSaved\t99\n")
			.replace("fileSha256\tworkload.tsv\t" + digest(workload), "fileSha256\tworkload.tsv\t" + digest(protocolWork));
		copyModelFixture(data, bank, protocolSummary, protocolWork);
		final var bounded = modelRelease(bank, protocolSummary, inputs, boundary, trainer, previousEvaluator, benchmark, report, true);
		final Path pinnedEngine = Files.createDirectory(versions.resolve(actual.engine())).resolve("GameServer.jar");
		final Path pinnedTrainer = Files.createDirectory(versions.resolve(actual.trainer())).resolve("PhantomCombatTrainer.jar");
		Files.copy(modelTrainer, pinnedTrainer);
		Files.copy(modelEngine, pinnedEngine);
		final var approved = AcademyReleaseAdmission.require(scratch, bounded, versions);
		require(approved.engine().equals(actual.engine()) && approved.trainer().equals(actual.trainer())
			&& approved.bounds().equals(new AcademyReleaseModelPlan.Bounds(900, 1400, 6200, 24, 48))
			&& bounded.evaluator().equals(previousEvaluator) && bounded.inputs().engine().equals(nativeEngine));
		final Path changed = bank.resolve(bounded.plan()).resolve("workload.tsv");
		AcademyCourseStorage.atomicWrite(changed, protocolWork + "fixtureChanged\t1\n", 4 * 1024 * 1024, true);
		rejectModel("ACADEMY_MODEL_PLAN_FILE_PIN", () -> AcademyReleaseAdmission.require(scratch, bounded, versions));
		System.out.println("ACADEMY_072_MODEL_ADMISSION_CHECK sourcePlanOpen=true nativeEngineRetained=true historicalEvaluatorRetained=true "
			+ "wrongIndexRejected=true wrongStockRejected=true swappedEngineRejected=true legacySchemaRejected=true changedWorkloadRejected=true "
			+ "boundedProtocolFixture=true publication=false");
	}

	private static void copyModelFixture(Path data, Path bank, String summary, String workload) throws IOException
	{
		final Path target = Files.createDirectory(bank.resolve(digest(summary)));
		AcademyCourseStorage.seal(bank.resolve(digest(summary) + ".plan.tsv"), summary, 64 * 1024);
		AcademyCourseStorage.seal(target.resolve("workload.tsv"), workload, 4 * 1024 * 1024);
		try (var files = Files.list(data))
		{
			for (Path file : files.toList())
			{
				final String name = file.getFileName().toString();
				if (!Set.of("summary.tsv", "workload.tsv").contains(name)) { Files.copy(AcademyCampaign.plain(file), target.resolve(name)); }
			}
		}
	}

	private static Release modelRelease(Path bank, String summary, NativeInputs inputs, Boundary boundary, String trainer, String evaluator,
		String benchmark, String report, boolean factorized) throws IOException
	{
		final String plan = digest(summary);
		final String proof = CombatTrainingCourseLedger.seal(AcademyReleaseAdmission.decision("fixture", 2, trainer, evaluator,
			plan, digest(benchmark), digest(report), factorized));
		AcademyCourseStorage.seal(bank.resolve(digest(proof) + ".tsv"), proof, 4096);
		return new Release("fixture", 2, digest("fixture predecessor"), trainer, evaluator, inputs, "NATIVE/1", digest("fixture preparation"),
			plan, digest(proof), boundary);
	}

	private static void rejectModel(String reason, Checked attempt) throws IOException
	{
		try { attempt.run(); }
		catch (IOException rejected)
		{
			if (rejected.getMessage().startsWith(reason)) { return; }
			throw rejected;
		}
		throw new AssertionError("Expected model rejection: " + reason);
	}

	private static void checkStock()
	{
		final var first = AcademyMechanisticModel.rank(10, 1);
		final var second = AcademyMechanisticModel.rank(10, 2);
		require(first != null && second != null && first.getItemConsumeCount() != second.getItemConsumeCount()
			&& AcademyMechanisticModel.rank(9, 1022) == null && AcademyMechanisticModel.rank(0, 0) == null);
	}

	private static void benchmark(Path plan) throws IOException
	{
		final var refs = new HashMap<Long, Integer>();
		final var drivers = new HashSet<String>();
		try (var file = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(plan.resolve("drivers.tsv.gz"))), StandardCharsets.UTF_8)))
		{
			final String header = file.readLine();
			require(header.startsWith("driver\tfixture\t"));
			final int width = header.endsWith("\tgeometryWitness") ? 14 : 13;
			String line;
			while ((line = file.readLine()) != null)
			{
				final var f = line.split("\t", -1);
				require(f.length == width && drivers.add(f[0]));
				reference(refs, f[6]);
				if (!f[7].equals(f[6])) { reference(refs, f[7]); }
			}
		}
		require(drivers.size() == AcademyProgram070.DRIVER_COUNT);
		final var clock = ManagementFactory.getThreadMXBean();
		final long cpu = clock.getCurrentThreadCpuTime(), start = System.nanoTime();
		final var onDemand = new EnumMap<Rule, Long>(Rule.class);
		for (var entry : refs.entrySet())
		{
			final int id = (int) (entry.getKey() >>> 32), rank = entry.getKey().intValue();
			for (int repetition = 0; repetition < entry.getValue(); repetition++)
			{
				for (Rule rule : rules(id, rank)) { onDemand.merge(rule, 1L, Long::sum); }
			}
		}
		final long onDemandTime = System.nanoTime() - start, onDemandCpu = clock.getCurrentThreadCpuTime() - cpu;
		final long foldedCpu = clock.getCurrentThreadCpuTime(), foldedStart = System.nanoTime();
		final var folded = new EnumMap<Rule, Long>(Rule.class);
		for (var entry : refs.entrySet())
		{
			final int id = (int) (entry.getKey() >>> 32), rank = entry.getKey().intValue();
			for (Rule rule : rules(id, rank)) { folded.merge(rule, entry.getValue().longValue(), Long::sum); }
		}
		final long foldedTime = System.nanoTime() - foldedStart, elapsedCpu = clock.getCurrentThreadCpuTime() - foldedCpu;
		require(onDemand.equals(folded) && folded.getOrDefault(Rule.RANK_DEFINITION, 0L) > 0);
		System.out.printf("ACADEMY_072_RANK_BENCH refs=%d unique=%d wallNs=%d/%d threadCpuNs=%d/%d rules=%s%n",
			refs.values().stream().mapToLong(Integer::longValue).sum(), refs.size(), onDemandTime, foldedTime, onDemandCpu, elapsedCpu, folded);
	}

	private static List<Rule> rules(int id, int rank)
	{
		final var skill = AcademyMechanisticModel.rank(id, rank);
		return skill == null ? List.of() : AcademyMechanisticModel.candidates(skill, AcademyMechanics.bindings(skill));
	}

	private static void reference(HashMap<Long, Integer> refs, String key)
	{
		final var parts = key.split(":", -1);
		final int id = Integer.parseInt(parts[0]), rank = Integer.parseInt(parts[1]);
		if (id > 0 && rank > 0) { refs.merge(((long) id << 32) | Integer.toUnsignedLong(rank), 1, Integer::sum); }
	}

	private static void checkArchivedHandoff(Path root, String expectedBefore, String expectedAfter, String expectedApproval) throws IOException
	{
		final Path state = AcademyCampaign.plain(root.resolve("acceptance-shadow"));
		final Path archive = AcademyCampaign.plain(root.resolve("archive"));
		final Path versions = AcademyCampaign.plain(state.resolve("versions"));
		final Path records = Files.createDirectory(state.resolve("records"));
		final Path index = state.resolve("index.tsv");
		final Path pointer = state.resolve("executor-selection.tsv");
		final String beforeRaw = read(archive.resolve("predecessor-index.tsv"), 1048576);
		final String afterRaw = read(archive.resolve("index.tsv"), 1048576);
		final String authorization = read(archive.resolve("prepared071.tsv"), 4096);
		require(digest(beforeRaw).equals(expectedBefore) && digest(afterRaw).equals(expectedAfter)
			&& digest(authorization).equals(expectedApproval));
		final var before = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(beforeRaw));
		final var after = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(afterRaw));
		final String raw = read(archive.resolve("acceptance.tsv"), 4096);
		final var accepted = AcademyProgram070.PartialAcceptance.parse(raw);
		require(digest(raw).equals(after.terminal()));
		final String contribution = read(archive.resolve("acceptance.contribution"), 32 * 1048576);
		final String fit = read(archive.resolve("acceptance.fit"), AcademyFitHistory.LIMIT);
		final var preparation = AcademyProgram070.SuccessorPreparation.parse(authorization);
		final var previous = AcademyProgram070.pinnedTrainer(versions, preparation.predecessor());
		final var selected = AcademyProgram070.pinnedTrainer(versions, preparation.trainer());
		final var delta = AcademyProgram070.compareSuccessor(previous, selected);
		require(digest(String.join("\n", delta) + "\n").equals(preparation.delta())
			&& preparation.engine().equals(AcademyKnowledge.enginePin()));
		final String scope = digest("ACADEMY_PROTOCOL/069/1\n" + preparation.engine() + "\n" + preparation.stock() + "\n");
		final Path bank = AcademyCampaign.plain(state.resolve("baselines"));
		final var baseline = AcademyBaseline070.audit(bank, after.baseline(), scope, preparation.stock());
		final var fromBoundary = new Boundary(expectedBefore, digest("archived predecessor fixture"), before.terminal(), before.terminal(),
			before.baseline().substring(0, 64), digest("archived predecessor continuation fixture"));
		final var boundary = new Boundary(expectedAfter, accepted.manifest(), accepted.checkpoint(), after.terminal(),
			after.baseline().substring(0, 64), accepted.fit());
		final var inputs = new NativeInputs(preparation.engine(), preparation.stock(), digest("archive fixture geo"),
			digest("archive fixture dependencies"), before.source());
		final var n = new Release("archive-rehearsal", 70, digest("fixture anchor"), preparation.predecessor(), preparation.predecessor(),
			inputs, "NATIVE/1", preparation.previousPreparation(), digest("fixture plan"), expectedApproval, fromBoundary);
		final var n1 = new Release(n.programme(), 71, n.pin(), preparation.trainer(), preparation.trainer(), inputs, n.evidenceSchema(),
			preparation.previousPreparation(), n.plan(), expectedApproval, boundary);
		for (var release : List.of(n, n1)) { AcademyReleaseLineage.retain(records, release); }
		final var authority = Map.of(n1.pin(), new Approval(n.pin(), n1.pin(), Set.copyOf(delta)));
		final var initial = new Selection(0, n.pin(), expectedBefore);
		final var handoff = new Handoff(initial, n1.pin(), expectedBefore, boundary, false);
		for (String lock : List.of("commands.lock", "supervisor.lock", "writer.lock", "index-write.lock"))
		{ Files.createFile(state.resolve(lock)); }
		AcademyCourseStorage.seal(index, beforeRaw, 1048576);
		AcademyCourseStorage.seal(pointer, initial.encode(), 4096);

		final AcademyReleaseLineage.AcceptanceUpdate commit = () ->
			AcademyProgram070.commitPartialIndex(state, before, after, accepted, contribution, fit, preparation.predecessor());
		reject(() -> AcademyReleaseLineage.handoff(root, state, handoff, n.pin(), authority, () ->
		{ throw new IOException("fixture interruption before index"); }));
		require(read(index, 1048576).equals(beforeRaw) && read(pointer, 4096).equals(initial.encode()));
		reject(() -> AcademyReleaseLineage.selection(pointer));
		reject(() -> AcademyReleaseLineage.handoff(root, state, handoff, n.pin(), authority, () ->
		{
			commit.confirm();
			throw new IOException("fixture interruption after index");
		}));
		require(read(index, 1048576).equals(afterRaw) && read(pointer, 4096).equals(initial.encode()));
		reject(() -> AcademyReleaseLineage.selection(pointer));
		final var recovered = AcademyReleaseLineage.pending(state);
		require(recovered.equals(handoff));
		reject(() -> Handoff.decode(CombatTrainingCourseLedger.seal(CombatTrainingCourseLedger.checked(recovered.encode()).replace("\tfalse\n", "\t0\n"))));
		final var changedBoundary = new Boundary(expectedAfter, accepted.manifest(), digest("wrong checkpoint"), after.terminal(),
			boundary.cumulative(), boundary.continuation());
		reject(() -> AcademyReleaseLineage.handoff(root, state, new Handoff(initial, n1.pin(), expectedBefore, changedBoundary, false),
			n.pin(), authority, commit));
		require(AcademyReleaseLineage.handoff(root, state, recovered, n.pin(), authority, commit));
		require(!AcademyReleaseLineage.handoff(root, state, handoff, n.pin(), authority, commit));
		// Recreate the disk state after the pointer write but before releasing the journal fence.
		AcademyCourseStorage.seal(state.resolve(AcademyProgram070.RELEASE_PENDING), handoff.encode(), 4096);
		reject(() -> AcademyReleaseLineage.selection(pointer));
		require(!AcademyReleaseLineage.handoff(root, state, handoff, n.pin(), authority, commit));
		require(AcademyReleaseLineage.selection(pointer).equals(handoff.selection()) && read(index, 1048576).equals(afterRaw));
		require(AcademyReleaseLineage.history(records, handoff.selection(), n.pin(), authority, versions).release().equals(n1));
		final Path courses = AcademyCampaign.plain(archive.resolve("courses"));
		require(AcademyIndexLineage.verify(state, expectedBefore, after, edge -> AcademyProgram070.verifyReleaseRollover(state, courses, edge)) == 1);
		require(AcademyIndexLineage.verify(state, handoff.selection().index(), after, edge -> { throw new AssertionError("followed past anchor"); }) == 0);
		require(AcademyBaseline070.audit(bank, after.baseline(), scope, preparation.stock()).equals(baseline));
		System.out.printf("ACADEMY_RELEASE_ARCHIVED_HANDOFF index=%s proof=%s jobs=%d rows=%d conflicts=%d retainedStates=%d crashStages=3 partialIndexEdge=1%n",
			expectedAfter, after.terminal(), accepted.jobs(), baseline.rows(), baseline.conflicts(), AcademyContinuation.Archive.parse(fit).states().size());
	}

	private static void checkLineage(Path scratch) throws IOException
	{
		final Path versions = Files.createDirectory(scratch.resolve("versions"));
		final Path records = Files.createDirectory(scratch.resolve("records"));
		final String a = entry(AcademyMechanisticModel.class), b = entry(AcademyFactorizedPlan.class), c = entry(AcademyReleaseLineage.class);
		final String gate = entry(AcademyReleaseAdmission.class);
		final String first = jar(scratch, versions, 1, List.of(a));
		final String second = jar(scratch, versions, 2, List.of(a, b, gate));
		final String third = jar(scratch, versions, 3, List.of(a, b, c, gate));
		final var inputs = new NativeInputs(digest("engine"), digest("stock"), digest("geo"), digest("deps"), digest("source"));
		final var boundary = boundary("original");
		final var nextBoundary = boundary("next segment");
		final var n = release(71, digest("anchor"), first, inputs, "NATIVE/1", boundary);
		final var n1 = release(72, n.pin(), second, inputs, "NATIVE/1", boundary);
		final String plan = "owned fixture plan\n", benchmark = "owned fixture benchmark\n", report = "owned fixture report\n";
		final String admission = CombatTrainingCourseLedger.seal(AcademyReleaseAdmission.decision(n1.programme(), 73, third, second,
			digest(plan), digest(benchmark), digest(report)));
		final var n2 = new Release(n1.programme(), 73, n1.pin(), third, second, inputs, n1.evidenceSchema(),
			digest("prepared/N+2"), digest(plan), digest(admission), nextBoundary);
		final var one = new Approval(n.pin(), n1.pin(), Set.of(b, gate));
		final var two = new Approval(n1.pin(), n2.pin(), Set.of(c), Set.of());
		AcademyReleaseLineage.inspect(n, n1, one, boundary, versions);
		AcademyReleaseLineage.inspect(n1, n2, two, nextBoundary, versions);
		for (var release : List.of(n, n1, n2, n2)) { AcademyReleaseLineage.retain(records, release); }
		final var historic = AcademyReleaseLineage.readRelease(records, n.pin());
		require(historic.equals(n));
		AcademyReleaseLineage.validate(List.of(historic, AcademyReleaseLineage.readRelease(records, n1.pin()),
			AcademyReleaseLineage.readRelease(records, n2.pin())), n.pin(), List.of(one, two), versions);
		final var wrongParent = release(73, n.pin(), third, inputs, "NATIVE/1", nextBoundary);
		reject(() -> AcademyReleaseLineage.inspect(n1, wrongParent, new Approval(n1.pin(), wrongParent.pin(), Set.of(c)), nextBoundary, versions));
		final var wrongSchema = release(73, n1.pin(), third, inputs, "NATIVE/2", nextBoundary);
		reject(() -> AcademyReleaseLineage.inspect(n1, wrongSchema, new Approval(n1.pin(), wrongSchema.pin(), Set.of(c)), nextBoundary, versions));
		reject(() -> AcademyReleaseLineage.inspect(n1, n2, new Approval(n1.pin(), n2.pin(), Set.of(b, c)), nextBoundary, versions));
		reject(() -> AcademyReleaseLineage.inspect(n1, n2, two, boundary, versions));

		final var trusted = Map.of(n1.pin(), one, n2.pin(), two);
		final Path authorities = Files.createDirectory(scratch.resolve("authorities"));
		final var authority = new AcademyReleaseAuthority(n.programme(), n.pin(), trusted);
		final String authorityPin = digest(authority.encode());
		AcademyCourseStorage.seal(authorities.resolve(authorityPin + ".tsv"), authority.encode(), 262144);
		AcademyCourseStorage.seal(authorities.resolve(digest("untrusted") + ".tsv"), authority.encode(), 262144);
		require(AcademyReleaseAuthority.pinned(authorities, authorityPin).equals(authority));
		reject(() -> AcademyReleaseAuthority.pinned(authorities, digest("untrusted")));
		final Path index = scratch.resolve("index.tsv"), pointer = scratch.resolve("executor-selection.tsv");
		for (String lock : List.of("commands.lock", "supervisor.lock", "writer.lock", "index-write.lock"))
		{ Files.createFile(scratch.resolve(lock)); }
		Files.writeString(index, "original/index", java.nio.file.StandardOpenOption.CREATE_NEW);
		final var initial = new Selection(0, n.pin(), boundary.index());
		AcademyCourseStorage.seal(pointer, initial.encode(), 4096);
		// A process can exit after retaining the approved descriptor before selecting it.
		require(AcademyReleaseLineage.resolve(records, AcademyReleaseLineage.selection(pointer), n.pin(), trusted, versions).equals(n));
		try (var writer = java.nio.channels.FileChannel.open(scratch.resolve("writer.lock"), java.nio.file.StandardOpenOption.WRITE);
			var lease = writer.lock())
		{
			reject(() -> AcademyReleaseLineage.select(scratch.getParent(), scratch, initial, n1.pin(), n.pin(), trusted, boundary, false));
		}
		require(AcademyReleaseLineage.selection(pointer).equals(initial));
		require(AcademyReleaseLineage.select(scratch.getParent(), scratch, initial, n1.pin(), n.pin(), trusted, boundary, false));
		require(!AcademyReleaseLineage.select(scratch.getParent(), scratch, initial, n1.pin(), n.pin(), trusted, boundary, false));
		final Selection selectedOne = AcademyReleaseLineage.selection(pointer);
		require(selectedOne.revision() == 1 && selectedOne.release().equals(n1.pin()));
		reject(() -> AcademyReleaseLineage.select(scratch.getParent(), scratch, selectedOne, n2.pin(), n.pin(), trusted, nextBoundary, false));
		AcademyCourseStorage.atomicWrite(index, "next segment/index", 4096, true);
		require(AcademyReleaseLineage.select(scratch.getParent(), scratch, selectedOne, n2.pin(), n.pin(), trusted, nextBoundary, false));
		final Selection selectedTwo = AcademyReleaseLineage.selection(pointer);
		require(AcademyReleaseLineage.resolve(records, selectedTwo, n.pin(), trusted, versions).equals(n2));
		reject(() -> AcademyReleaseLineage.resolve(records, selectedTwo, n.pin(), Map.of(n2.pin(), two), versions));
		require(authority.inspect(scratch, versions).release().equals(n2));
		reject(() -> new AcademyReleaseAuthority(n.programme(), n.pin(), Map.of(n2.pin(), two)).inspect(scratch, versions));
		AcademyCourseStorage.atomicWrite(pointer, selectedOne.encode(), 4096, true);
		reject(() -> authority.inspect(scratch, versions));
		AcademyCourseStorage.atomicWrite(pointer, selectedTwo.encode(), 4096, true);
		final var limits = new AcademyCampaignPlan.Limits(16, 1, 12, 300, 32, 512, 4, 72,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(), true, true, true);
		final String manifest = new AcademyCampaign.Manifest(scratch.resolve("stock"), scratch.resolve("geo"), null, 1,
			inputs.engine(), n.trainer(), inputs.stock(), digest("arena"), "stock", "off", 0, limits,
			scratch.resolve("070-seg000001"), digest("catalogue"), n.preparation()).encode();
		final var segment = new SegmentBinding("070-seg000001", digest(manifest), n.pin());
		require(segment.equals(SegmentBinding.decode(segment.encode())));
		require(PhantomSimCompatibility052.fileFingerprint(AcademyReleaseLineage.historicalEvaluator(historic, segment, manifest, versions)).equals(n.evaluator()));
		final Path oldCourse = Files.createDirectory(scratch.resolve(segment.course()));
		AcademyCourseStorage.seal(oldCourse.resolve("manifest.tsv"), manifest, AcademyCampaign.MANIFEST_LIMIT);
		AcademyCourseStorage.seal(oldCourse.resolve("release-binding.tsv"), segment.encode(), 4096);
		require(PhantomSimCompatibility052.fileFingerprint(AcademyReleaseAuthority.historicalEvaluator(authority.inspect(scratch, versions),
			oldCourse, versions)).equals(n.evaluator()));
		reject(() -> AcademyReleaseLineage.historicalEvaluator(n2, segment, manifest, versions));
		reject(() -> AcademyReleaseLineage.historicalEvaluator(historic, segment, manifest.replace("coliseum", "floran"), versions));
		reject(() -> AcademyReleaseLineage.inspect(n1, n2, new Approval(n1.pin(), n2.pin(), Set.of(c), Set.of(c)), nextBoundary, versions));
		final Path newCourse = Files.createDirectory(scratch.resolve("070-seg000002"));
		final String newManifest = executionManifest(scratch, newCourse, n2, limits);
		final var currentHistory = authority.inspect(scratch, versions);
		checkTrainingAdmission(scratch, versions, currentHistory.release(), first, admission, plan, benchmark, report);
		checkAcceptedApply(scratch, index, versions, n1, n2, Set.of(c));
		checkAdmittedPartial(scratch, index, versions, n1, n2, Set.of(c));
		final Path binding = newCourse.resolve("release-binding.tsv");
		reject(() -> AcademyReleaseAuthority.authorizeOperation(currentHistory, newCourse, newManifest, versions, true, n2.evaluator()));
		reject(() -> AcademyReleaseAuthority.authorizeOperation(currentHistory, newCourse, newManifest, versions, false, n2.evaluator()));
		require(Files.notExists(binding));
		require(AcademyReleaseAuthority.authorizeOperation(currentHistory, newCourse, newManifest, versions, false, n2.trainer()).equals(n2.trainer()));
		require(AcademyReleaseAuthority.authorizeOperation(currentHistory, newCourse, newManifest, versions, true, n2.evaluator()).equals(n2.trainer()));
		reject(() -> AcademyReleaseAuthority.authorizeOperation(currentHistory, newCourse, newManifest, versions, true, n2.trainer()));
		final Path unbound = Files.createDirectory(scratch.resolve("070-seg000003"));
		final String unboundManifest = executionManifest(scratch, unbound, n2, limits);
		Files.createDirectory(unbound.resolve("segments"));
		reject(() -> AcademyReleaseAuthority.authorizeOperation(currentHistory, unbound, unboundManifest, versions, false, n2.trainer()));
		AcademyCourseStorage.atomicWrite(index, "accepted under successor", 4096, true);
		reject(() -> AcademyReleaseLineage.select(scratch.getParent(), scratch, selectedTwo, n1.pin(), n.pin(), trusted, nextBoundary, true));
		AcademyCourseStorage.atomicWrite(index, "next segment/index", 4096, true);
		require(AcademyReleaseLineage.select(scratch.getParent(), scratch, selectedTwo, n1.pin(), n.pin(), trusted, nextBoundary, true));
		final Selection restored = AcademyReleaseLineage.selection(pointer);
		require(restored.release().equals(n1.pin()) && restored.revision() == 3 && restored.index().equals(nextBoundary.index()));
		final var reopened = authority.inspect(scratch, versions);
		require(reopened.release().equals(n1) && reopened.executed().containsKey(n2.pin()));
		require(AcademyReleaseAuthority.authorizeOperation(reopened, newCourse, newManifest, versions, true, n2.evaluator()).equals(n2.trainer()));
		reject(() -> AcademyReleaseAuthority.authorizeOperation(reopened, newCourse, newManifest, versions, false, n2.trainer()));
		final var counterfeit = new Selection(4, n2.pin(), nextBoundary.index());
		AcademyCourseStorage.atomicWrite(pointer, counterfeit.encode(), 4096, true);
		reject(() -> authority.inspect(scratch, versions));
		AcademyCourseStorage.atomicWrite(pointer, restored.encode(), 4096, true);
		reject(() -> AcademyReleaseLineage.select(scratch.getParent(), scratch, selectedOne, n2.pin(), n.pin(), trusted, nextBoundary, false));
		System.out.println("ACADEMY_RELEASE_SELECTION_OK edges=2 intentRetry=true idempotent=true writerBusy=true staleIndex=true "
			+ "historicalEvaluator=true rollback=true abaRejected=true authorityPin=true historyReopen=true forgedPointerRejected=2");
		System.out.println("ACADEMY_RELEASE_EXECUTION_ROLES_OK separateEvaluator=true restoredBinding=true unboundEvidenceRejected=true historicAfterRollback=true");
	}

	private static void checkAcceptedApply(Path scratch, Path acceptedIndex, Path versions, Release prior, Release candidate,
		Set<String> delta) throws IOException
	{
		final Path state = Files.createDirectory(scratch.resolve("apply-accepted")), records = Files.createDirectory(state.resolve("records"));
		final Path bank = Files.createDirectory(state.resolve("admissions"));
		try (var files = Files.list(scratch.resolve("admissions")))
		{
			for (Path file : files.toList()) { Files.copy(file, bank.resolve(file.getFileName())); }
		}
		final Path control = Files.createDirectory(scratch.resolve("retired-writer"));
		final Path writer = Files.createFile(control.resolve("writer.lock"));
		for (String lock : List.of("commands.lock", "supervisor.lock", "index-write.lock")) { Files.createFile(state.resolve(lock)); }
		final Boundary boundary = candidate.boundary();
		final var legacy = new Release(prior.programme(), prior.ordinal(), prior.predecessor(), prior.trainer(), prior.evaluator(),
			prior.inputs(), prior.evidenceSchema(), prior.preparation(), prior.plan(), prior.admission(), boundary);
		final var successor = new Release(candidate.programme(), candidate.ordinal(), legacy.pin(), candidate.trainer(), candidate.evaluator(),
			candidate.inputs(), candidate.evidenceSchema(), candidate.preparation(), candidate.plan(), candidate.admission(), boundary);
		AcademyReleaseLineage.retain(records, legacy);
		AcademyReleaseLineage.retain(records, successor);
		final var authority = new AcademyReleaseAuthority(legacy.programme(), legacy.pin(),
			Map.of(successor.pin(), new Approval(legacy.pin(), successor.pin(), delta, Set.of())));
		final Path index = Files.copy(acceptedIndex, state.resolve("index.tsv")), pointer = state.resolve("executor-selection.tsv");
		final String raw = read(index, 4096);
		require(digest(raw).equals(boundary.index()));
		final var request = new Handoff(new Selection(0, legacy.pin(), boundary.index()), successor.pin(), boundary.index(), boundary, false);
		try (var channel = java.nio.channels.FileChannel.open(writer, java.nio.file.StandardOpenOption.WRITE); var lease = channel.lock())
		{
			reject(() -> AcademyReleaseLineage.applyAccepted(state, versions, writer, request, authority, () -> { }));
		}
		reject(() -> AcademyReleaseLineage.applyAccepted(state, versions, writer, request, authority, () ->
		{ throw new IOException("fixture STOP changed after acquiring lease"); }));
		require(Files.notExists(pointer) && Files.notExists(state.resolve(AcademyProgram070.RELEASE_PENDING)));
		final var wrong = new Handoff(request.from(), request.target(), digest("uncommitted"), boundary, false);
		reject(() -> AcademyReleaseLineage.applyAccepted(state, versions, writer, wrong, authority, () -> { }));
		// Reopen the exact bootstrap intent before there is a selected pointer.
		AcademyCourseStorage.seal(state.resolve(AcademyProgram070.RELEASE_PENDING), request.encode(), 4096);
		require(AcademyReleaseLineage.applyAccepted(state, versions, writer, request, authority, () -> { }));
		require(!AcademyReleaseLineage.applyAccepted(state, versions, writer, request, authority, () -> { }));
		require(authority.inspect(state, versions).release().equals(successor) && read(index, 4096).equals(raw));
		System.out.println("ACADEMY_RELEASE_APPLY_ACCEPTED_OK bootstrap=true intentRecovered=true idempotent=true indexUnchanged=true "
			+ "writerBusy=true stopChanged=true uncommittedRejected=true");
	}

	private static void checkAdmittedPartial(Path scratch, Path acceptedIndex, Path versions, Release prior, Release candidate,
		Set<String> delta) throws IOException
	{
		final Path state = Files.createDirectory(scratch.resolve("apply-partial"));
		final Path records = Files.createDirectory(state.resolve("records"));
		final Path writer = Files.createFile(state.resolve("writer.lock"));
		for (String lock : List.of("commands.lock", "supervisor.lock", "index-write.lock")) { Files.createFile(state.resolve(lock)); }
		final String after = read(acceptedIndex, 4096), before = "unaccepted native prefix fixture";
		final var afterBoundary = candidate.boundary();
		final var beforeBoundary = new Boundary(digest(before), prior.boundary().manifest(), prior.boundary().checkpoint(),
			prior.boundary().acceptance(), prior.boundary().cumulative(), prior.boundary().continuation());
		final var legacy = new Release(prior.programme(), prior.ordinal(), prior.predecessor(), prior.trainer(), prior.evaluator(),
			prior.inputs(), prior.evidenceSchema(), prior.preparation(), prior.plan(), prior.admission(), beforeBoundary);
		final var successor = new Release(candidate.programme(), candidate.ordinal(), legacy.pin(), candidate.trainer(), candidate.evaluator(),
			candidate.inputs(), candidate.evidenceSchema(), candidate.preparation(), candidate.plan(), candidate.admission(), afterBoundary);
		AcademyReleaseLineage.retain(records, legacy);
		AcademyReleaseLineage.retain(records, successor);
		final var authority = new AcademyReleaseAuthority(legacy.programme(), legacy.pin(),
			Map.of(successor.pin(), new Approval(legacy.pin(), successor.pin(), delta, Set.of())));
		final var handoff = new Handoff(new Selection(0, legacy.pin(), digest(before)), successor.pin(), digest(before), afterBoundary, false);
		final Path index = state.resolve("index.tsv"), pointer = state.resolve("executor-selection.tsv");
		AcademyCourseStorage.seal(index, before, 4096);
		final String launch = "{\"token\":\"fixture\"}", runtime = "{\"state\":\"STOPPED\"}", active = "{\"segment\":\"seg000002\"}";
		final String stopBody = "{\"action\":\"DrainProgram\"}";
		for (var file : Map.of("STOP.flag", stopBody, "launch.json", launch, "supervisor.json", runtime, "active.json", active,
			"handoff.json", "{\"phase\":\"done\"}").entrySet())
		{ AcademyCourseStorage.seal(state.resolve(file.getKey()), file.getValue(), 4096); }
		final var stop = new AcademyProgram070.ReleaseStop(digest(stopBody), digest(launch), digest(runtime), digest(active));
		require(stop.segment(state).equals("seg000002"));
		final var changedStop = new AcademyProgram070.ReleaseStop(digest("another stop"), digest(launch), digest(runtime), digest(active));
		reject(() -> changedStop.segment(state));
		require(!stop.encode().equals(changedStop.encode()));
		final var installs = new int[1];
		final AcademyReleaseLineage.AcceptanceUpdate install = () ->
		{
			if (!read(index, 4096).equals(after))
			{
				AcademyCourseStorage.atomicWrite(index, after, 4096, true);
				installs[0]++;
			}
		};
		reject(() -> AcademyReleaseLineage.applyPartial(state, versions, writer, handoff, authority, () -> { }, install));
		require(Files.notExists(pointer) && Files.notExists(state.resolve(AcademyProgram070.RELEASE_PENDING)));
		final Path bank = Files.createDirectory(state.resolve("admissions"));
		try (var files = Files.list(scratch.resolve("admissions")))
		{
			for (Path file : files.toList()) { Files.copy(file, bank.resolve(file.getFileName())); }
		}
		reject(() -> AcademyReleaseLineage.applyPartial(state, versions, writer, handoff, authority, () -> { }, () ->
		{ throw new IOException("fixture interruption before index"); }));
		require(AcademyReleaseLineage.pending(state).equals(handoff) && Files.notExists(pointer) && read(index, 4096).equals(before));
		reject(() -> AcademyReleaseLineage.applyPartial(state, versions, writer, handoff, authority, () -> { }, () ->
		{ install.confirm(); throw new IOException("fixture interruption after index"); }));
		require(AcademyReleaseLineage.pending(state).equals(handoff) && Files.notExists(pointer) && read(index, 4096).equals(after));
		require(AcademyReleaseLineage.applyPartial(state, versions, writer, handoff, authority, () -> { }, install));
		require(!AcademyReleaseLineage.applyPartial(state, versions, writer, handoff, authority, () -> { }, install));
		require(installs[0] == 1 && authority.inspect(state, versions).release().equals(successor));
		System.out.println("ACADEMY_RELEASE_APPLY_PARTIAL_OK admissionRequired=true beforeIndexRetry=true afterIndexRetry=true oneInstall=true exactStop=true");
	}

	private static void checkTrainingAdmission(Path scratch, Path versions, Release selected, String legacy, String admission,
		String plan, String benchmark, String report) throws IOException
	{
		final Path bank = Files.createDirectory(scratch.resolve("admissions"));
		reject(() -> AcademyReleaseAdmission.require(scratch, selected, versions));
		final Path reportPath = bank.resolve(digest(report) + ".report.md");
		AcademyCourseStorage.seal(bank.resolve(selected.admission() + ".tsv"), admission, 4096);
		AcademyCourseStorage.seal(bank.resolve(digest(plan) + ".plan.tsv"), plan, 4096);
		AcademyCourseStorage.seal(bank.resolve(digest(benchmark) + ".benchmark.tsv"), benchmark, 4096);
		AcademyCourseStorage.seal(reportPath, report, 4096);
		AcademyReleaseAdmission.require(scratch, selected, versions);
		AcademyCourseStorage.atomicWrite(reportPath, report + "changed\n", 4096, true);
		reject(() -> AcademyReleaseAdmission.require(scratch, selected, versions));
		AcademyCourseStorage.atomicWrite(reportPath, report, 4096, true);

		final String bad = CombatTrainingCourseLedger.seal(CombatTrainingCourseLedger.checked(admission).replace("K3=PASS", "K3=OPEN"));
		final String old = CombatTrainingCourseLedger.seal(AcademyReleaseAdmission.decision(selected.programme(), selected.ordinal(),
			legacy, selected.evaluator(), selected.plan(), digest(benchmark), digest(report)));
		for (String proof : List.of(bad, old))
		{
			final String trainer = proof.equals(bad) ? selected.trainer() : legacy;
			final var refused = new Release(selected.programme(), selected.ordinal(), selected.predecessor(), trainer,
				selected.evaluator(), selected.inputs(), selected.evidenceSchema(), selected.preparation(), selected.plan(),
				digest(proof), selected.boundary());
			AcademyCourseStorage.seal(bank.resolve(refused.admission() + ".tsv"), proof, 4096);
			reject(() -> AcademyReleaseAdmission.require(scratch, refused, versions));
		}
		System.out.println("ACADEMY_RELEASE_TRAINING_ADMISSION_OK plan=true benchmark=true report=true missing=true changedReport=true openK3=true legacyExecutorRejected=true");
	}

	private static String executionManifest(Path scratch, Path course, Release release, AcademyCampaignPlan.Limits limits) throws IOException
	{
		final String manifest = new AcademyCampaign.Manifest(scratch.resolve("stock"), scratch.resolve("geo"), null, 1, release.inputs().engine(),
			release.trainer(), release.inputs().stock(), digest("arena"), "stock", "off", 0, limits, course,
			digest("catalogue"), release.preparation()).encode();
		AcademyCourseStorage.seal(course.resolve("manifest.tsv"), manifest, AcademyCampaign.MANIFEST_LIMIT);
		return manifest;
	}

	private static String entry(Class<?> type) { return type.getName().replace('.', '/') + ".class"; }

	private static void checkReleaseRollovers(Path program) throws IOException
	{
		final Path index = program.resolve("index.tsv"), courses = Files.createDirectory(program.resolve("courses"));
		final var first = new AcademyProgram070.Index(1, digest("at selection"), "-", digest("source069"), List.of());
		final String anchor = digest(CombatTrainingCourseLedger.seal(first.encode()));
		final var selected = new Selection(0, digest("operator-approved release"), anchor);
		AcademyCourseStorage.seal(program.resolve("executor-selection.tsv"), selected.encode(), 4096);
		AcademyCourseStorage.seal(index, CombatTrainingCourseLedger.seal(first.encode()), 4096);

		final var second = closedRollover(courses, first, 2);
		final var third = closedRollover(courses, second, 3);
		final AcademyIndexLineage.NativeProof nativeProof = edge -> AcademyProgram070.verifyReleaseRollover(program, courses, edge);
		// Interruption after staging the sidecar leaves the current index authoritative until CAS is retried.
		AcademyIndexLineage.retain(program, first, second);
		require(digest(read(index, 4096)).equals(anchor) && AcademyIndexLineage.verify(program, anchor, first, nativeProof) == 0);
		require(AcademyProgram070.switchIndex(index, first, second) && !AcademyProgram070.switchIndex(index, first, second));
		require(AcademyProgram070.switchIndex(index, second, third));
		require(AcademyIndexLineage.verify(program, anchor, third, nativeProof) == 2);
		reject(() -> AcademyProgram070.switchIndex(index, first, second));
		reject(() -> AcademyIndexLineage.verify(program, digest("foreign selector"), third, nativeProof));

		final Path secondEdge = program.resolve("index-lineage").resolve(digest(CombatTrainingCourseLedger.seal(second.encode())) + ".tsv");
		final String original = read(secondEdge, 1024);
		final var edge = AcademyIndexLineage.Edge.decode(original);
		Files.delete(secondEdge);
		reject(() -> AcademyIndexLineage.verify(program, anchor, third, nativeProof));
		final var changed = new AcademyIndexLineage.Edge(edge.segment(), edge.before(), edge.after(), edge.beforeBody(),
			edge.afterBody(), digest("foreign native predecessor"), edge.afterProof(), edge.source());
		AcademyCourseStorage.seal(secondEdge, changed.encode(), 1024);
		reject(() -> AcademyIndexLineage.verify(program, anchor, third, nativeProof));
		AcademyCourseStorage.atomicWrite(secondEdge, original, 1024, true);
		require(AcademyIndexLineage.verify(program, anchor, third, nativeProof) == 2);
		final Path bootstrap = Files.createDirectory(program.resolve("unfinished-bootstrap"));
		final Path bootstrapIndex = bootstrap.resolve("index.tsv");
		final String nextPin = digest(CombatTrainingCourseLedger.seal(second.encode()));
		final var accepted = new Boundary(nextPin, digest("bootstrap manifest"), digest("bootstrap checkpoint"), second.terminal(),
			digest("bootstrap baseline"), digest("bootstrap continuation"));
		AcademyCourseStorage.seal(bootstrapIndex, CombatTrainingCourseLedger.seal(first.encode()), 4096);
		AcademyCourseStorage.seal(bootstrap.resolve(AcademyProgram070.RELEASE_PENDING),
			new Handoff(selected, digest("bootstrap successor"), anchor, accepted, false).encode(), 4096);
		require(AcademyProgram070.switchIndex(bootstrapIndex, first, second)
			&& !AcademyProgram070.switchIndex(bootstrapIndex, first, second)
			&& Files.notExists(bootstrap.resolve("executor-selection.tsv"))
			&& AcademyIndexLineage.verify(bootstrap, anchor, second, nativeProof) == 1);
		System.out.println("ACADEMY_RELEASE_BOOTSTRAP_INDEX_EDGE_OK pendingWithoutSelection=true");
		System.out.println("ACADEMY_RELEASE_INDEX_ANCESTRY_OK terminalEdges=2 stagedBeforeSwap=true retry=true stale=true missing=true foreign=true alteredProof=true");
	}

	private static AcademyProgram070.Index closedRollover(Path courses, AcademyProgram070.Index before, long number) throws IOException
	{
		final Path course = Files.createDirectory(courses.resolve(String.format(java.util.Locale.ROOT, "070-seg%06d", number)));
		final String manifest = "sealed terminal verifier fixture " + number + "\n";
		final String reason = "COURSE_WORK_BUDGET";
		final String terminal = CombatTrainingCourseLedger.seal("combat-trainer/course-ledger/049/1\t" + digest(manifest)
			+ "\t1\t" + digest("checkpoint " + number) + "\t-\t" + reason + "\n");
		AcademyCourseStorage.seal(course.resolve("manifest.tsv"), manifest, AcademyCampaign.MANIFEST_LIMIT);
		AcademyCourseStorage.seal(course.resolve("terminal.tsv"), terminal, 1024);
		AcademyCourseStorage.seal(course.resolve("predecessor.tsv"),
			CombatTrainingCourseLedger.seal("0\t" + digest(before.encode()) + "\t" + digest("catalogue") + "\n"
				+ before.terminal() + "\n" + reason + "\n"), 1024);
		return new AcademyProgram070.Index(number, digest(terminal), before.baseline(), before.source(), before.slots());
	}

	private static String jar(Path scratch, Path versions, int index, List<String> entries) throws IOException
	{
		final Path file = scratch.resolve(index + ".jar");
		try (var zip = new ZipOutputStream(Files.newOutputStream(file, java.nio.file.StandardOpenOption.CREATE_NEW)))
		{
			for (String entry : entries)
			{
				zip.putNextEntry(new ZipEntry(entry));
				try (var resource = AcademyModel072Checks.class.getResourceAsStream("/" + entry))
				{ resource.transferTo(zip); }
				zip.closeEntry();
			}
		}
		final String pin = PhantomSimCompatibility052.fileFingerprint(file);
		final Path version = Files.createDirectory(versions.resolve(pin));
		Files.move(file, version.resolve("PhantomCombatTrainer.jar"));
		return pin;
	}

	private static Boundary boundary(String seed)
	{
		return new Boundary(digest(seed + "/index"), digest(seed + "/manifest"), digest(seed + "/checkpoint"),
			digest(seed + "/acceptance"), digest(seed + "/baseline"), digest(seed + "/continuation"));
	}

	private static Release release(long ordinal, String predecessor, String jar, NativeInputs inputs, String schema, Boundary boundary)
	{
		return new Release("fixture", ordinal, predecessor, jar, jar, inputs, schema,
			digest("prepared/" + ordinal), digest("plan/" + ordinal), digest("admission/" + ordinal), boundary);
	}

	private interface Checked { void run() throws IOException; }

	private static void reject(Checked attempt) throws IOException
	{
		try { attempt.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError("An incompatible input was admitted");
	}

	private static void require(boolean condition)
	{
		if (!condition) { throw new AssertionError("ACADEMY_072_CHECK"); }
	}
}
