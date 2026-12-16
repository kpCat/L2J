package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.jar.JarFile;

/** The model export has its own engine and trainer. Its files are never read as native evidence. */
record AcademyReleaseModelPlan(String plan, String engine, String trainer, String stock, String index, String model,
	long diagnosticCandidates, long acceptedDrivers, long modelDrivers, long jobsPerHour, long utilizationPercent, Bounds bounds,
	Reservations reservations)
{
	private static final String PREFIX = "ACADEMY_FACTORIZED_PLAN/";
	private static final String WORKLOAD = "workload.tsv", HOLDOUTS = "holdout-references.tsv";
	private static final Set<String> REQUIRED = Set.of("drivers.tsv.gz", "ranks.tsv.gz", "bindings.tsv.gz", "families.tsv", HOLDOUTS, WORKLOAD);
	private static final String UNKNOWN = "UNKNOWN";
	private static final int SUMMARY_LIMIT = 64 * 1024, WORKLOAD_LIMIT = 4 * 1024 * 1024;

	record Bounds(long nativeLower, long nativeUpper, long modelUpper, long etaLowerHours, long etaUpperHours)
	{
		String fields()
		{
			return nativeLower + "\t" + nativeUpper + "\t" + modelUpper + "\t" + etaLowerHours + "\t" + etaUpperHours;
		}
	}

	/** Cost of the initial reserved work, independent of convergence or admission. */
	record Reservations(long sharedSuccess, long sharedAttempts, long separateAttempts, long modelInputs) { }

	String record()
	{
		if (reservations != null)
		{
			final long rate = jobsPerHour * utilizationPercent;
			return String.join("\t", "ACADEMY_RELEASE_INITIAL_PLAN/1", plan, engine, trainer, stock, index, model,
				Long.toString(diagnosticCandidates), Long.toString(acceptedDrivers), Long.toString(modelDrivers),
				Long.toString(jobsPerHour), Long.toString(utilizationPercent), Long.toString(reservations.sharedSuccess()),
				Long.toString(reservations.separateAttempts()), Long.toString(reservations.modelInputs()),
				Long.toString(Math.ceilDiv(100 * reservations.sharedSuccess(), rate)),
				Long.toString(Math.ceilDiv(100 * reservations.separateAttempts(), rate)),
				Long.toString(reservations.sharedAttempts()), "QUALIFIED_ETA_UNAVAILABLE");
		}
		return String.join("\t", "ACADEMY_RELEASE_MODEL_PLAN/1", plan, engine, trainer, stock, index, model,
			Long.toString(diagnosticCandidates), Long.toString(acceptedDrivers), Long.toString(modelDrivers),
			Long.toString(jobsPerHour), Long.toString(utilizationPercent), bounds == null ? "-\t-\t-\t-\t-" : bounds.fields());
	}

	static boolean isFactorized(String summary) { return summary.startsWith(PREFIX); }

	static AcademyReleaseModelPlan inspect(Path data, String summary, String plan, String stock, String index) throws IOException
	{
		final Path directory = AcademyCampaign.plain(data);
		if (!digest(summary).equals(plan)) { throw new IOException("ACADEMY_MODEL_PLAN_PIN"); }
		final var lines = summary.lines().toList();
		if (lines.isEmpty() || !lines.getFirst().matches(PREFIX + "[1-9][0-9]{0,7}")) { throw new IOException("ACADEMY_MODEL_PLAN_SCHEMA"); }
		if (lines.getFirst().equals(AcademyInitialReleaseWork072.PLAN))
		{ return AcademyInitialReleaseWork072.inspect(directory, lines, plan, stock, index); }
		final var fields = scalarFields(lines.subList(1, lines.size()));
		final String engine = fieldPin(fields, "engine"), trainer = fieldPin(fields, "trainer"), model = fields.getOrDefault("model", "");
		if (!stock.equals(fieldPin(fields, "stock")) || !model.matches("ACADEMY_MECHANISTIC_MODEL/[1-9][0-9]{0,7}")
			|| number(fields, "drivers", AcademyProgram070.DRIVER_COUNT) != AcademyProgram070.DRIVER_COUNT
			|| number(fields, "holdouts", AcademyProgram070.HOLDOUT_COUNT) != AcademyProgram070.HOLDOUT_COUNT
			|| number(fields, "professions", 103) != 103 || number(fields, "classLevelPairs", 4271) != 4271)
		{ throw new IOException("ACADEMY_MODEL_PLAN_SCOPE"); }

		final var files = new HashMap<String, String>();
		for (String line : lines.subList(1, lines.size()))
		{
			if (!line.startsWith("fileSha256\t")) { continue; }
			final var row = line.split("\t", -1);
			if (row.length != 3 || !row[1].matches("[a-z][a-z0-9-]{0,49}\\.tsv(?:\\.gz)?") || !hash(row[2])
				|| files.putIfAbsent(row[1], row[2]) != null)
			{ throw new IOException("ACADEMY_MODEL_PLAN_FILE"); }
		}
		if (!files.keySet().containsAll(REQUIRED)) { throw new IOException("ACADEMY_MODEL_PLAN_MISSING_FILES"); }
		for (var file : files.entrySet())
		{
			if (!Set.of(WORKLOAD, HOLDOUTS).contains(file.getKey())) { verifyFile(directory.resolve(file.getKey()), file.getValue()); }
		}
		final String workload = pinnedText(directory.resolve(WORKLOAD), files.get(WORKLOAD), WORKLOAD_LIMIT);
		final var workLines = workload.lines().toList();
		if (!workLines.getFirst().equals("ACADEMY_PLAN_WORKLOAD/1")) { throw new IOException("ACADEMY_MODEL_WORKLOAD_SCHEMA"); }
		final var work = scalarFields(workLines.subList(1, workLines.size()));
		final var holdouts = pinnedText(directory.resolve(HOLDOUTS), files.get(HOLDOUTS), SUMMARY_LIMIT).lines().toList();
		verifyHoldouts(holdouts);
		verifyOpening(directory, lines.getFirst(), fields, work, files, index);
		verifyPvpControls(lines.getFirst(), fields, work, files);
		final long candidates = number(work, "modelDiagnosticCandidates", Long.MAX_VALUE);
		final long closed = number(work, "acceptedDriverClosures", AcademyProgram070.DRIVER_COUNT);
		final long modelClosed = number(work, "modelFullySatisfiedDrivers", AcademyProgram070.DRIVER_COUNT);
		final long rate = number(work, "baselineJobsPerHour", Long.MAX_VALUE), utilization = number(work, "illustrativeUtilizationPercent", 100);
		if (!index.equals(fieldPin(work, "acceptedIndexSha256")) || rate == 0 || utilization == 0
			|| rate != number(fields, "observedBaselineJobsPerHour", Long.MAX_VALUE) || candidates != number(fields, "diagnosticCandidates", Long.MAX_VALUE)
			|| modelClosed != number(fields, "validatedModelDriverClosures", AcademyProgram070.DRIVER_COUNT)
			|| !Objects.equals(fields.get("qualifiedWorkloadUpperBound"), work.get("qualifiedWorkloadUpperBound")))
		{ throw new IOException("ACADEMY_MODEL_PLAN_BASELINE"); }
		verifyBudget(fields, work, rate, utilization);
		return new AcademyReleaseModelPlan(plan, engine, trainer, stock, index, model, candidates, closed, modelClosed,
			rate, utilization, bounds(work, rate, utilization, number(fields, "provenNativeJobsSaved", Long.MAX_VALUE)), null);
	}

	private static void verifyPvpControls(String schema, Map<String, String> fields, Map<String, String> work,
		Map<String, String> files) throws IOException
	{
		final boolean present = files.containsKey(AcademyPvpSharedControls.FILE);
		if (present != schema.equals(AcademyPvpSharedControls.FACTORIZED_SCHEMA)
			|| !present && (work.containsKey("pvpSharedControlPairs") || fields.containsKey("pvpSharedControlPairs")))
		{ throw new IOException("ACADEMY_MODEL_PVP_CONTROLS_BINDING"); }
		if (!present) { return; }
		final var counts = AcademyPvpSharedControls.workload((int) number(work, "pvpSharedControlPairs", 36),
			(int) number(work, "pvpOpeningDiagnosticSuccessfulCycleJobs", Integer.MAX_VALUE));
		for (var field : counts.fields().entrySet())
		{
			if (!field.getValue().equals(fields.get(field.getKey())) || !field.getValue().equals(work.get(field.getKey())))
			{ throw new IOException("ACADEMY_MODEL_PVP_CONTROLS_COUNTS " + field.getKey()); }
		}
	}

	private static void verifyOpening(Path directory, String planSchema, Map<String, String> fields, Map<String, String> work,
		Map<String, String> files, String index) throws IOException
	{
		if (!fields.containsKey("openingProjection"))
		{
			if (planSchema.equals(AcademyFactorizedPlan.OPENING_SCHEMA) || work.containsKey("openingProjection")
				|| AcademyOpeningWork.FILES.stream().anyMatch(files::containsKey))
			{ throw new IOException("ACADEMY_MODEL_OPENING_MISSING_BINDING"); }
			return;
		}
		if (!AcademyOpeningWork.SCHEMA.equals(fields.get("openingProjection")) || !files.keySet().containsAll(AcademyOpeningWork.FILES))
		{ throw new IOException("ACADEMY_MODEL_OPENING_SCHEMA"); }
		final var opening = AcademyOpeningWork.openSealed(directory, index).statistics();
		for (var count : opening.fields().entrySet())
		{
			if (!count.getValue().equals(fields.get(count.getKey())) || !count.getValue().equals(work.get(count.getKey())))
			{ throw new IOException("ACADEMY_MODEL_OPENING_COUNTS " + count.getKey()); }
		}
	}

	private static void verifyBudget(Map<String, String> fields, Map<String, String> work, long rate, long utilization) throws IOException
	{
		for (int days : new int[] { 7, 14 })
		{
			final long capacity = number(work, "capacity" + days + "Days", Long.MAX_VALUE);
			final var calculated = BigInteger.valueOf(rate).multiply(BigInteger.valueOf(days * 24L * utilization)).divide(BigInteger.valueOf(100));
			if (!calculated.equals(BigInteger.valueOf(capacity)) || capacity != number(fields, "illustrative" + days + "DayJobBudget", Long.MAX_VALUE))
			{ throw new IOException("ACADEMY_MODEL_WORKLOAD_CAPACITY"); }
		}
	}

	private static Bounds bounds(Map<String, String> work, long rate, long utilization, long jobsSaved) throws IOException
	{
		if (UNKNOWN.equals(work.get("qualifiedEta")) && UNKNOWN.equals(work.get("qualifiedWorkloadUpperBound"))
			&& UNKNOWN.equals(work.get("modelWorkloadUpperBound")) && "UNPROVEN".equals(work.get("fullScopeCompression")))
		{ return null; }
		final long lower = number(work, "qualifiedNativeLowerBound", Long.MAX_VALUE), upper = number(work, "qualifiedWorkloadUpperBound", Long.MAX_VALUE);
		final long model = number(work, "modelWorkloadUpperBound", Long.MAX_VALUE);
		final long etaLower = number(work, "qualifiedEtaLowerHours", Long.MAX_VALUE), etaUpper = number(work, "qualifiedEtaUpperHours", Long.MAX_VALUE);
		final var upperCapacity = BigInteger.valueOf(rate).multiply(BigInteger.valueOf(utilization)).multiply(BigInteger.valueOf(etaUpper));
		if (!"BOUNDED".equals(work.get("qualifiedEta")) || !"PROVEN".equals(work.get("fullScopeCompression")) || jobsSaved == 0
			|| lower > upper || etaLower > etaUpper || etaUpper == 0 && (upper > 0 || model > 0)
			|| upperCapacity.compareTo(BigInteger.valueOf(upper).multiply(BigInteger.valueOf(100))) < 0)
		{ throw new IOException("ACADEMY_MODEL_WORKLOAD_BOUNDS"); }
		return new Bounds(lower, upper, model, etaLower, etaUpper);
	}

	void verifyBinaries(Path modelEngine, Path modelTrainer) throws IOException
	{
		verifyFile(modelEngine, engine);
		verifyFile(modelTrainer, trainer);
		try (var game = new JarFile(modelEngine.toFile()); var tools = new JarFile(modelTrainer.toFile()))
		{
			if (game.getJarEntry("org/l2jmobius/gameserver/model/skill/Skill.class") == null
				|| tools.getJarEntry(AcademyFactorizedPlan.class.getName().replace('.', '/') + ".class") == null)
			{ throw new IOException("ACADEMY_MODEL_PLAN_BINARY_ROLE"); }
		}
	}

	private static void verifyHoldouts(List<String> lines) throws IOException
	{
		if (lines.size() != 1 + AcademyProgram070.HOLDOUT_COUNT || !lines.getFirst().equals("driver\timmutableFixturePin"))
		{ throw new IOException("ACADEMY_MODEL_PLAN_HOLDOUTS"); }
		final var ids = new HashSet<String>();
		final var pins = new HashSet<String>();
		for (String line : lines.subList(1, lines.size()))
		{
			final var row = line.split("\t", -1);
			if (row.length != 2 || !hash(row[1]) || !ids.add(row[0]) || !pins.add(row[1]))
			{ throw new IOException("ACADEMY_MODEL_PLAN_HOLDOUT_MEMBERSHIP"); }
			try
			{
				if (!row[1].equals(AcademySemantic071.obligation(row[0]).holdout()))
				{ throw new IOException("ACADEMY_MODEL_PLAN_HOLDOUT_MEMBERSHIP"); }
			}
			catch (IllegalArgumentException malformed) { throw new IOException("ACADEMY_MODEL_PLAN_HOLDOUT_MEMBERSHIP", malformed); }
		}
	}

	private static Map<String, String> scalarFields(List<String> lines) throws IOException
	{
		final var fields = new HashMap<String, String>();
		for (String line : lines)
		{
			final var row = line.split("\t", -1);
			if (row.length == 2 && fields.putIfAbsent(row[0], row[1]) != null)
			{ throw new IOException("ACADEMY_MODEL_PLAN_DUPLICATE " + row[0]); }
		}
		return fields;
	}

	private static String pinnedText(Path file, String pin, int limit) throws IOException
	{
		final String value = read(AcademyCampaign.plain(file), limit);
		if (!digest(value).equals(pin)) { throw new IOException("ACADEMY_MODEL_PLAN_FILE_PIN " + file.getFileName()); }
		return value;
	}

	private static void verifyFile(Path file, String pin) throws IOException
	{
		final Path path = AcademyCampaign.plain(file);
		if (!Files.isRegularFile(path) || !PhantomSimCompatibility052.fileFingerprint(path).equals(pin))
		{ throw new IOException("ACADEMY_MODEL_PLAN_FILE_PIN " + path.getFileName()); }
	}

	private static String fieldPin(Map<String, String> fields, String name) throws IOException
	{
		final String value = fields.get(name);
		if (!hash(value)) { throw new IOException("ACADEMY_MODEL_PLAN_FIELD " + name); }
		return value;
	}

	private static boolean hash(String value) { return value != null && value.matches("[a-f0-9]{64}"); }

	private static long number(Map<String, String> fields, String name, long maximum) throws IOException
	{
		final String value = fields.getOrDefault(name, "");
		try
		{
			if (value.matches("0|[1-9][0-9]{0,18}"))
			{
				final long result = Long.parseLong(value);
				if (result <= maximum) { return result; }
			}
		}
		catch (NumberFormatException outsideLong) { throw new IOException("ACADEMY_MODEL_PLAN_FIELD " + name, outsideLong); }
		throw new IOException("ACADEMY_MODEL_PLAN_FIELD " + name);
	}
}
