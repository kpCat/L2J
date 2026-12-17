package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyHistoricalPartial.Replay;

/** Runs in a standalone, separately pinned evaluator JVM. Outputs are projections in owned scratch. */
public final class AcademyHistoricalPartial
{
	static final String SCHEMA = "ACADEMY_HISTORICAL_PREFIX/1";
	static final String QUARANTINE = "COURSE_NATIVE_QUARANTINE_LIMIT";

	/** A cleanup abort terminates this ledger. It never makes it eligible for normal rotation. */
	static boolean retiredQuarantine(String evaluator, String state, String status) throws IOException
	{
		return AcademyPrefixReader074.retiredQuarantine(evaluator, state, status);
	}

	record Replay(CombatTrainingCourseLedger ledger, int battles, int actions, List<String> rows, AcademyContinuation.Archive fit,
		Map<String, Integer> coverage, List<AcademyRepository.Witness> witnesses) { }

	record Prefix(String segment, String evaluator, String manifest, String status, String checkpoint, int jobs, int actions,
		AcademyContinuation.Archive fit, AcademyRepository.Contribution contribution) { }

	static Prefix readResult(Path stage, String checkpoint, String expected) throws IOException
	{
		if (!checkpoint.matches("[0-9a-f]{64}") || !expected.matches("[0-9a-f]{64}"))
		{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_PIN"); }
		final Path out = AcademyCampaign.plain(stage.resolve("historical-prefix-" + checkpoint));
		final String raw = read(AcademyCampaign.plain(out.resolve("prefix.tsv")), 4096);
		final String[] f = CombatTrainingCourseLedger.checked(raw).stripTrailing().split("\t", -1);
		if (!digest(raw).equals(expected) || f.length != 10 || !f[0].equals(SCHEMA) || !AcademyProgram070.segmentName(f[1])
			|| !f[5].equals(checkpoint) || !f[6].matches("[1-9][0-9]{0,4}") || !f[7].matches("0|[1-9][0-9]{0,8}"))
		{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_PIN"); }
		for (int column : new int[] { 2, 3, 4, 8, 9 })
		{
			if (!f[column].matches("[0-9a-f]{64}")) { throw new IOException("ACADEMY_HISTORICAL_PREFIX_PIN"); }
		}
		final String fit = read(AcademyCampaign.plain(out.resolve("prefix.fit")), AcademyFitHistory.LIMIT);
		final String encoded = read(AcademyCampaign.plain(out.resolve("prefix.contribution")), 32 * 1048576);
		if (!f[8].equals(digest(fit)) || !f[9].equals(digest(encoded)))
		{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_PAYLOAD"); }
		final var contribution = AcademyRepository.Contribution.parse(encoded);
		if (!contribution.course().equals("070-" + f[1]) || !contribution.manifest().equals(f[3])
			|| !contribution.terminal().equals(checkpoint) || !contribution.fit().equals(f[8]))
		{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_PAYLOAD"); }
		return new Prefix(f[1], f[2], f[3], f[4], checkpoint, Integer.parseInt(f[6]), Integer.parseInt(f[7]),
			AcademyContinuation.Archive.parse(fit), contribution);
	}

	public static void main(String[] args) throws Throwable { AcademyPrefixReader074.main(args); }

	static String field(String status, String name) throws IOException
	{
		final String prefix = name + "\t";
		final var values = status.lines().filter(line -> line.startsWith(prefix)).toList();
		if (values.size() != 1) { throw new IOException("ACADEMY_HISTORICAL_PREFIX_STATUS " + name); }
		return values.getFirst().substring(prefix.length());
	}
}

// 074 already contains the 072 reader. Keep the evaluator first on the classpath
// and give the new entry point a name absent from both historical executors.
final class AcademyPrefixReader074
{
	private static final String LEGACY_070 = "54e0d39ff8e6b14dbc9e7992108d61ccc586f3355c6e811291a523ea6ac72711";
	private static final String LEGACY_071 = "c3ea6d9e735d031bb5aa9714212f6aa5ab3f8b5405883192bf4ee4e3b5ffed06";
	static final String ORIGINAL_072 = "908f6c6335bb9a37c75a97013f10b20d5529a1c512680a90e616c17f5a0b2451";
	static final String ORIGINAL_074 = "b384a682027d736411bad92c74b5d7643d6cb18b5be7517d64ed0c2ad2f494b1";

	static boolean retiredQuarantine(String evaluator, String state, String status) throws IOException
	{
		if (!AcademyHistoricalPartial.QUARANTINE.equals(state)) { return false; }
		if (!(LEGACY_071.equals(evaluator) || ORIGINAL_072.equals(evaluator) || ORIGINAL_074.equals(evaluator))
			|| !"2".equals(field(status, "outcome/ABORTED_NATIVE_CLEANUP"))
			|| !"0".equals(field(status, "inFlight")))
		{ throw new IOException("ACADEMY_HISTORICAL_QUARANTINE_CONTEXT"); }
		return true;
	}

	public static void main(String[] args) throws Throwable
	{
		if (args.length != 6 && args.length != 7 || Runtime.version().feature() != 25 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyHistoricalPartial <owned scratch> <worker> <segment> <evaluator SHA> <manifest SHA> <status SHA>"); }
		try
		{
			final Path stage = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
			if (args.length == 7 && !args[6].matches("release-partial|release-recheck-[0-9]+"))
			{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_STAGE"); }
			final Path output = args.length == 7 ? AcademyCampaign.plain(stage.resolve(args[6])) : stage;
			export(output, AcademyCampaign.owned(Path.of(args[1])),
				args[2], args[3], args[4], args[5]);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void export(Path stage, Path worker, String segment, String evaluator, String manifestPin, String statusPin) throws Throwable
	{
		if (!AcademyProgram070.segmentName(segment) || !evaluator.equals(AcademyCampaign.trainerPin()))
		{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_EXECUTOR"); }
		final Path jar = PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class);
		for (Class<?> type : List.of(AcademyProgram070.class, AcademyCampaignPlan.class, AcademyObjectivePlan.class,
			AcademyAdaptivePlanner.class, AcademyContinuation.class, AcademyRepository.class, AcademyCampaignWorker.class,
			CombatTrainingCourseLedger.class))
		{
			if (!jar.equals(PhantomSimCompatibility052.strictLoadedJar(type))) { throw new IOException("ACADEMY_HISTORICAL_PREFIX_MIXED_CLASSES"); }
		}
		System.setProperty("phantom.academy.campaign", segment);
		final Path course = AcademyCampaign.plain(AcademyProgram070.course(worker));
		final Path control = AcademyCampaign.plain(worker.resolve("academy-campaign-" + segment));
		final String status = read(course.resolve("status.tsv"), AcademyCampaign.STATUS_LIMIT);
		final String state = field(status, "state");
		final boolean quarantine = retiredQuarantine(evaluator, state, status);
		if (!digest(status).equals(statusPin) || !quarantine && !List.of("PAUSED_DRAIN", "PAUSED_STOP").contains(state)
			|| !field(status, "inFlight").equals("0"))
		{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_PAUSE"); }
		try (var channel = FileChannel.open(AcademyCampaign.plain(control.resolve("writer.lock")),
			StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS); var lease = channel.tryLock())
		{
			if (lease == null) { throw new IOException("ACADEMY_HISTORICAL_PREFIX_WRITER"); }
			final String raw = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
			final Manifest manifest = Manifest.parse(raw);
			final boolean legacy = evaluator.equals(LEGACY_070) || evaluator.equals(LEGACY_071);
			if (!digest(raw).equals(manifestPin) || !course.equals(manifest.course()) || legacy && !manifest.trainer().equals(evaluator)
				|| !raw.equals(read(control.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT))
				|| !status.equals(read(course.resolve("status.tsv"), AcademyCampaign.STATUS_LIMIT)))
			{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_MANIFEST"); }
			if (legacy) { AcademyCampaign.paths(worker, control, manifest); }
			else { AcademyCampaign.validateReplayContext(worker, control, manifest, raw); }
			if (!manifest.stockPin().equals(AcademyKnowledge.stockPin(manifest.stock(), true))
				|| AcademyCampaignWorker.alive(read(control.resolve("lease.tsv"), 256).strip().split("\t", -1)))
			{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_OWNER"); }
			final int jobs = Integer.parseInt(field(status, "completed"));
			final String checkpoint = field(status, "checkpoint");
			if (jobs <= 0 || jobs > manifest.limits().episodes() || !checkpoint.matches("[0-9a-f]{64}"))
			{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_CHECKPOINT"); }
			if (!evaluator.equals(LEGACY_070) && !quarantine)
			{ AcademyCampaign.requireSettledPartial(course, control, manifestPin, jobs, manifest.limits().episodes(), checkpoint, manifest.limits().workers()); }

			AcademyCampaign.loadCatalogueStock(manifest.stock(), true);
			ChampionMonstersConfig.load();
			final Replay replay = legacy ? legacy(control, manifest, manifestPin, evaluator) : AcademyCampaign.replayRetiredPrefix(control, manifest, manifestPin);
			final var ledger = replay.ledger();
			if (ledger.active() != null || !java.util.Objects.equals(ledger.terminal(), quarantine ? AcademyHistoricalPartial.QUARANTINE : null)
				|| ledger.cursor() != jobs || !checkpoint.equals(ledger.proof())
				|| replay.battles() != Integer.parseInt(field(status, "actualBattles"))
				|| replay.actions() != Integer.parseInt(field(status, "nativeActions"))
				|| replay.rows().size() != Integer.parseInt(field(status, "qualified"))
				|| !status.equals(read(course.resolve("status.tsv"), AcademyCampaign.STATUS_LIMIT)))
			{ throw new IOException("ACADEMY_HISTORICAL_PREFIX_REPLAY"); }
			if (quarantine)
			{
				final String generation = AcademyCampaignLearning.render(manifestPin, checkpoint, manifest.stockPin(), replay.rows(), AcademyKnowledge.PRODUCT_SCHEMA);
				final String name = digest(generation) + ".academy";
				if (replay.coverage().getOrDefault("outcome/ABORTED_NATIVE_CLEANUP", 0) != 2
					|| !name.equals(read(AcademyCampaign.plain(course.resolve("staged.tsv")), 128).strip())
					|| !generation.equals(read(AcademyCampaign.plain(course.resolve("generations").resolve(name)), AcademyKnowledge.CURRICULUM_MAX_BYTES)))
				{ throw new IOException("ACADEMY_HISTORICAL_QUARANTINE_GENERATION"); }
			}
			write(stage, segment, evaluator, manifestPin, statusPin, manifest, checkpoint, jobs, replay);
		}
	}

	/** The two immutable legacy trainers predate the typed replay entry. Use only their fixed, checked ABI. */
	@SuppressWarnings("unchecked")
	private static Replay legacy(Path dir, Manifest manifest, String manifestPin, String evaluator) throws Throwable
	{
		final Class<AcademyCampaign> type = AcademyCampaign.class;
		final var lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
		final var constructor = lookup.findConstructor(type, MethodType.methodType(void.class, Path.class, Manifest.class, String.class, boolean.class));
		final var replay = (AcademyCampaign) constructor.invokeExact(dir, manifest, manifestPin, false);
		if (evaluator.equals(LEGACY_071))
		{ lookup.findVirtual(type, "includeRollingCoverage", MethodType.methodType(void.class, boolean.class)).invokeExact(replay, false); }
		final var plan = (AcademyCampaignPlan) lookup.findGetter(type, "plan", AcademyCampaignPlan.class).invokeExact(replay);
		final var coverage = (Map<String, Integer>) (Map<?, ?>) lookup.findGetter(type, "coverage", Map.class).invokeExact(replay);
		final var objectives = plan.objectives();
		if (evaluator.equals(LEGACY_070))
		{
			objectives.discoveredObjectives().forEach(id -> coverage.put("discovered/" + id, 1));
			objectives.verifiedTransfers().forEach(id -> coverage.put(id, 1));
			final var metrics = new StringBuilder();
			objectives.status(metrics, false);
			metrics.toString().lines().filter(line -> line.startsWith("components/usefulScenes\t")).findFirst()
				.ifPresent(line -> coverage.put("components/usefulScenes", Integer.parseInt(line.split("\t")[1])));
		}
		return new Replay(
			(CombatTrainingCourseLedger) lookup.findGetter(type, "ledger", CombatTrainingCourseLedger.class).invokeExact(replay),
			(int) lookup.findGetter(type, "battles", int.class).invokeExact(replay),
			(int) lookup.findGetter(type, "receipts", int.class).invokeExact(replay),
			(List<String>) (List<?>) lookup.findVirtual(type, "publicationRows", MethodType.methodType(List.class)).invokeExact(replay),
			new AcademyContinuation.Archive(objectives.currentFit(), objectives.checkpoint()), coverage, objectives.witnesses());
	}

	private static void write(Path stage, String segment, String evaluator, String manifestPin, String statusPin,
		Manifest manifest, String checkpoint, int jobs, Replay replay) throws IOException
	{
		final String fit = replay.fit().encode();
		final var rows = AcademyRepository.localRows(replay.witnesses());
		if (!rows.equals(replay.rows().stream().sorted().toList())) { throw new IOException("ACADEMY_HISTORICAL_PREFIX_WITNESSES"); }
		final var closed = replay.witnesses().stream().filter(witness -> witness.verified() && rows.contains(witness.row()))
			.map(AcademyRepository.Witness::objective).collect(Collectors.toUnmodifiableSet());
		final String generation = AcademyCampaignLearning.render(manifestPin, checkpoint, manifest.stockPin(), rows, AcademyKnowledge.PRODUCT_SCHEMA);
		final String scope = AcademyRepository.compatibility(manifest.engine(), manifest.stockPin(), manifest.trainer());
		final var contribution = new AcademyRepository.Contribution(manifest.course().getFileName().toString(), scope, manifestPin, checkpoint,
			digest(generation), closed, rows, replay.coverage(), digest(fit), replay.witnesses());
		final String encoded = contribution.encode();
		final Path out = Files.createDirectory(stage.resolve("historical-prefix-" + checkpoint));
		AcademyCourseStorage.seal(out.resolve("prefix.fit"), fit, AcademyFitHistory.LIMIT);
		AcademyCourseStorage.seal(out.resolve("prefix.contribution"), encoded, 32 * 1048576);
		final String certificate = String.join("\t", AcademyHistoricalPartial.SCHEMA, segment, evaluator, manifestPin, statusPin, checkpoint,
			Integer.toString(jobs), Integer.toString(replay.actions()), digest(fit), digest(encoded)) + "\n";
		AcademyCourseStorage.seal(out.resolve("prefix.tsv"), CombatTrainingCourseLedger.seal(certificate), 4096);
		System.out.printf("ACADEMY_HISTORICAL_PREFIX segment=%s checkpoint=%s jobs=%d rows=%d states=%d proof=%s%n", segment, checkpoint, jobs,
			rows.size(), replay.fit().states().size(), digest(CombatTrainingCourseLedger.seal(certificate)));
	}

	private static String field(String status, String name) throws IOException { return AcademyHistoricalPartial.field(status, name); }
}
