package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;

import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Release;

/** The operator's exact K0–K6 decision for one release and its measured plan. */
final class AcademyReleaseAdmission
{
	private static final String SCHEMA = "ACADEMY_RELEASE_ADMISSION/1", MODEL_SCHEMA = "ACADEMY_RELEASE_ADMISSION/2";
	private static final String INITIAL_SCHEMA = "ACADEMY_RELEASE_ADMISSION/3";
	private static final String GROUP_SCHEMA = "ACADEMY_RELEASE_ADMISSION/4";
	private static final String FIRST_GROUP_RELEASE = "d98fbfb2d8acf2224460c7d029ea16006220b47bd6bcdd1e69314493404b172f";
	private static final String SECOND_GROUP_RELEASE = "ecd341e5752233577abff6e7a1cdb995cde5682ac8f485234ee4b937a6b479bb";

	private static final String THIRD_GROUP_RELEASE = "00c926ac814ab2f1f9602b81aecb9cb2a8d25117d75e033cde5c3ddedededa20";
	private static final String COMPONENT_RELEASE = "e7ac7b51083f96a2b3a411dbcb8cd51a42243302fe2a5e6f3132155737e46de6";
	private static final String WARM_COMPONENT_RELEASE = "ce0524399d9033617174b8e67dbb539085c5fa06fdc3f05d8e4459f69c86c216";
	private static final String PREFIT_RELEASE = "9e54e0b47e4ae95f3a278f9444cda246bb82965ccb9b136de01a73344df06ca9";
	private static final String JOINT_RELEASE = "37adb7dccea29f25358b8729b63a3bfb50513813ddcb57bccb40da9241ff823f";
	private static final String FIELD_RELEASE = "a42d240c23230f0a877004af8f9ff71f9746fd0d1263c63378de49e264ad1cbf";
	private static final String ACTION_RELEASE = "99647c3a850c5a5ef49479374c780c8b220aaee73fb473026fbb7f0b67d31856";
	static boolean groupRelease(Release release) { return release.ordinal() >= 80 && release.ordinal() <= 89; }
	private static final String INITIAL_ONLY = "INITIAL_RESERVATIONS_ONLY\tNO_FAMILY_COURSE_CREDIT\tQUALIFIED_ETA_UNAVAILABLE";
	private static final String GATES = "K0=PASS\tK1=PASS\tK2=PASS\tK3=PASS\tK4=PASS\tK5=PASS\tK6=PASS";
	private static final int ARTIFACT_LIMIT = 4 * 1024 * 1024;
	private static final String FAMILY_FILE = "initial-family-schedule.tsv";
	private static final String FAMILY_SCHEMA = "ACADEMY_RELEASE_FAMILY_EXECUTION/1";
	private static final String SUCCESSOR_SCHEMA = "ACADEMY_RELEASE_FAMILY_EXECUTION/2";
	private static final String FAMILY_TERMINAL = "ACADEMY_RELEASE_FAMILY_TERMINAL/1";

	record Admitted(AcademyReleaseModelPlan model, String family, String measured)
	{
		String display()
		{
			if (measured == null) { return model.record(); }
			final String[] price = measured.split("\t", -1);
			return "ACADEMY_RELEASE_INITIAL_PLAN/2" + model.record().substring("ACADEMY_RELEASE_INITIAL_PLAN/1".length())
				+ "\t" + String.join("\t", price[5], price[6], price[7], price[8], price[9]);
		}
	}

	static AcademyReleaseModelPlan require(Path program, Release release, Path versions) throws IOException
	{
		return inspect(program, release, versions).model();
	}

	// The maintenance releases keep the original family selection. Each link
	// must preserve the plan and inputs even though its accepted index has advanced.
	static Release planOrigin(Path program, Release release) throws IOException
	{
		final String origin = "e989ea2d6b59d4c5c4a99410f75689d2d2ac7946c526c2376cfcc6847350c175";
		final String maintenance = "b59e95d53026d15d057de9b01708d8a3b08ba2eab96f3ad0a3f6599b0cfe3301";
		final String positioning = "e6569f01f6b647054901d79c9460249d80b48957cc2ba0264e245fde4bd12ad4";
		final String servitor = "9765cc68bca55bae7cd7001f4c67a95b3b74856ca8e374643c3cd2443c613ff8";
		final String scheduling = "fc5ae457a226e6528cee314931ecff3d34c9574ed344ea48a1169e14c8e2eb8a";
		final String workerGeneration = "33ec47dc4fd2ebbbb751d6aa27c18c1ee022e300151d149970699d93512c6758";
		final String warmFit = "00cf3100e68ea2d00438dd7d3d822d403f932ca20b28872eccfa91428aebc3bb";
		Release current = release;
		while (current.predecessor().equals(ACTION_RELEASE) || current.predecessor().equals(FIELD_RELEASE) || current.predecessor().equals(JOINT_RELEASE)
			|| current.predecessor().equals(PREFIT_RELEASE) || current.predecessor().equals(WARM_COMPONENT_RELEASE)
			|| current.predecessor().equals(COMPONENT_RELEASE) || current.predecessor().equals(THIRD_GROUP_RELEASE)
			|| current.predecessor().equals(SECOND_GROUP_RELEASE) || current.predecessor().equals(FIRST_GROUP_RELEASE)
			|| current.predecessor().equals(AcademyGroupPass072.PREVIOUS)
			|| current.predecessor().equals(warmFit)
			|| current.predecessor().equals(workerGeneration) || current.predecessor().equals(scheduling)
			|| current.predecessor().equals(servitor) || current.predecessor().equals(positioning)
			|| current.predecessor().equals(maintenance) || current.predecessor().equals(origin))
		{
			final var previous = AcademyReleaseLineage.readRelease(program.resolve("records"), current.predecessor());
			if (!previous.plan().equals(release.plan())) { return release; }
			if (current.ordinal() != previous.ordinal() + 1 || !current.programme().equals(previous.programme())
				|| !current.inputs().equals(previous.inputs()) || !current.preparation().equals(previous.preparation())
				|| !current.evidenceSchema().equals(previous.evidenceSchema()))
			{ throw new IOException("ACADEMY_RELEASE_PLAN_ORIGIN"); }
			current = previous;
		}
		if (current != release && (!current.pin().equals(origin) || !current.trainer().equals(AcademyPrefixReader074.ORIGINAL_072)))
		{ throw new IOException("ACADEMY_RELEASE_PLAN_ORIGIN"); }
		return current;
	}

	static String completedSelection(Release original)
	{
		return digest(new AcademyReleaseLineage.Selection(1, original.pin(), original.boundary().index()).encode());
	}

	static Admitted inspect(Path program, Release release, Path versions) throws IOException
	{
		final Path bank = AcademyCampaign.plain(program.resolve("admissions"));
		final String raw = read(AcademyCampaign.plain(bank.resolve(release.admission() + ".tsv")), 4096);
		if (!digest(raw).equals(release.admission())) { throw new IOException("ACADEMY_RELEASE_ADMISSION_PIN"); }
		final String body = CombatTrainingCourseLedger.checked(raw);
		final String[] fields = body.split("\t", -1);
		final boolean group = fields[0].equals(GROUP_SCHEMA);
		final boolean initial = group || fields[0].equals(INITIAL_SCHEMA);
		final boolean factorized = initial || fields[0].equals(MODEL_SCHEMA);
		if (group != groupRelease(release) || fields.length != (group ? 20 : initial ? 18 : 15) || !hash(fields[6]) || !hash(fields[7])
			|| !body.equals(group ? groupDecision(release, fields[6], fields[7]) : initial ? initialDecision(release, fields[6], fields[7])
				: decision(release.programme(), release.ordinal(), release.trainer(), release.evaluator(),
					release.plan(), fields[6], fields[7], factorized)))
		{ throw new IOException("ACADEMY_RELEASE_ADMISSION_GATES"); }
		final String summary = read(requireArtifact(bank, release.plan(), ".plan.tsv"), ARTIFACT_LIMIT);
		if (!digest(summary).equals(release.plan()) || factorized != AcademyReleaseModelPlan.isFactorized(summary))
		{ throw new IOException("ACADEMY_RELEASE_ADMISSION_PLAN_SCHEMA"); }
		final Path benchmark = requireArtifact(bank, fields[6], ".benchmark.tsv");
		requireArtifact(bank, fields[7], ".report.md");
		final AcademyReleaseModelPlan model;
		final AcademyInitialNativeLane072.Prepared nativeLane;
		if (factorized)
		{
			final var origin = planOrigin(program, release);
			model = AcademyReleaseModelPlan.inspect(bank.resolve(release.plan()), summary, release.plan(), release.inputs().stock(), origin.boundary().index());
			if (initial ? model.reservations() == null || model.bounds() != null : model.bounds() == null)
			{ throw new IOException("ACADEMY_RELEASE_ADMISSION_OPEN_MODEL_WORKLOAD"); }
			model.verifyBinaries(versions.resolve(model.engine()).resolve("GameServer.jar"), AcademyProgram070.pinnedTrainer(versions, model.trainer()));
			nativeLane = AcademyInitialNativeLane072.approved(program, release.plan(), origin.boundary().index());
			if (group)
			{
				final String engine = AcademyCampaignWorker.SERVITOR_ENGINE;
				final String predecessor = release.ordinal() == 80 ? AcademyGroupPass072.PREVIOUS
					: release.ordinal() == 81 ? FIRST_GROUP_RELEASE : release.ordinal() == 82 ? SECOND_GROUP_RELEASE
					: release.ordinal() == 83 ? THIRD_GROUP_RELEASE : release.ordinal() == 84 ? COMPONENT_RELEASE
					: release.ordinal() == 85 ? WARM_COMPONENT_RELEASE : release.ordinal() == 86 ? PREFIT_RELEASE
					: release.ordinal() == 87 ? JOINT_RELEASE : release.ordinal() == 88 ? FIELD_RELEASE : ACTION_RELEASE;
				// 80/81 opened the pass. The next handoff must use a later accepted boundary verified by release/index lineage.
				if (!predecessor.equals(release.predecessor()) || (release.ordinal() <= 81) != AcademyGroupPass072.INDEX.equals(release.boundary().index())
					|| release.ordinal() == 83 && !AcademySupplementTransfer072.BOUNDARY.equals(release.boundary().index())
					|| release.ordinal() == 84 && AcademySupplementTransfer072.BOUNDARY.equals(release.boundary().index())
					|| release.ordinal() == 85 && !AcademyPreFit085.INDEX.equals(release.boundary().index())
					|| release.ordinal() == 86 && !AcademyPreFit085.JOINT_INDEX.equals(release.boundary().index())
					|| release.ordinal() == 87 && !AcademyPreFit085.FIELD_INDEX.equals(release.boundary().index())
					|| release.ordinal() == 88 && !AcademyGroupPass072.ACTION_INDEX.equals(release.boundary().index())
					|| release.ordinal() == 89 && !AcademySoulshot089.INDEX.equals(release.boundary().index())
					|| !engine.equals(PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(versions.resolve(engine).resolve("GameServer.jar"))))
					|| nativeLane == null) { throw new IOException("ACADEMY_GROUP_PASS_ORIGIN"); }
				AcademyProgram070.verifyGroupPass(program, nativeLane.groupPass(AcademyGroupPass072.read(program, fields[9])).group());
			}
		}
		else { model = null; nativeLane = null; }
		final String family = family(bank.resolve(release.plan()), summary, nativeLane, versions);
		String measured = null;
		if (initial)
		{
			if (family == null || !family.startsWith(SUCCESSOR_SCHEMA + "\t") || !summary.startsWith(AcademyInitialReleaseWork072.PLAN + "\n"))
			{ throw new IOException("ACADEMY_RELEASE_INITIAL_SCHEDULE_REQUIRED"); }
			final String artifact = read(benchmark, 131072);
			AcademyInitialReleaseWork072.verifyPrice(bank.resolve(release.plan()), model, family, artifact);
			measured = artifact.lines().findFirst().orElseThrow();
		}
		for (String binary : List.of(release.trainer(), release.evaluator()).stream().distinct().toList())
		{
			final Path jar = AcademyProgram070.pinnedTrainer(versions, binary);
			try (var zip = new JarFile(jar.toFile()))
			{
				if (zip.getJarEntry(AcademyReleaseAdmission.class.getName().replace('.', '/') + ".class") == null
					|| nativeLane != null && zip.getJarEntry(AcademyInitialNativeLane072.class.getName().replace('.', '/') + ".class") == null
					|| factorized && binary.equals(release.trainer())
						&& zip.getJarEntry(AcademyReleaseModelPlan.class.getName().replace('.', '/') + ".class") == null)
				{ throw new IOException("ACADEMY_RELEASE_ADMISSION_EXECUTOR"); }
			}
		}
		return new Admitted(model, family, measured);
	}

	static String family(Path directory, String summary, AcademyInitialNativeLane072.Prepared nativeLane, Path versions) throws IOException
	{
		final String prefix = "fileSha256\t" + FAMILY_FILE + "\t";
		final var declarations = summary.lines().filter(line -> line.startsWith(prefix)).toList();
		if (declarations.isEmpty() && nativeLane == null) { return null; }
		if (declarations.size() != 1 || nativeLane == null)
		{ throw new IOException("ACADEMY_RELEASE_FAMILY_NATIVE_PAIR"); }
		final String pin = declarations.getFirst().substring(prefix.length());
		final String raw = read(AcademyCampaign.plain(directory.resolve(FAMILY_FILE)), 1024);
		final String[] fields = raw.stripTrailing().split("\t", -1);
		final boolean continuation = fields.length == 13 && fields[0].equals(SUCCESSOR_SCHEMA);
		if (!hash(pin) || !digest(raw).equals(pin) || !raw.equals(String.join("\t", fields) + "\n")
			|| !continuation && (fields.length != 12 || !fields[0].equals(FAMILY_SCHEMA))
			|| continuation && (!hash(fields[12]) || fields[12].equals(fields[1]))
			|| !nativeLane.lane().recipeIndex().equals(continuation ? fields[12] : fields[1])
			|| !java.util.Arrays.stream(fields, 1, 7).allMatch(AcademyReleaseAdmission::hash)
			|| !fields[7].matches("[a-z][a-z0-9-]{0,39}") || !fields[8].matches("[a-z][a-z0-9-]{0,39}")
			|| !fields[9].matches("[a-z][a-z0-9-]{0,39}") || fields[8].equals(fields[9])
			|| !fields[10].matches("[1-9][0-9]?") || !fields[11].matches("[1-9][0-9]{0,3}")
			|| Integer.parseInt(fields[10]) < 2 || Integer.parseInt(fields[10]) > 24
			|| !nativeLane.lane().matchesFamilyInputs(fields[2], fields[1], fields[5], fields[6]))
		{ throw new IOException("ACADEMY_RELEASE_FAMILY_BOUNDARY"); }
		final Path engine = AcademyCampaign.plain(versions.resolve(fields[5]).resolve("GameServer.jar"));
		if (!PhantomSimCompatibility052.fileFingerprint(engine).equals(fields[5]))
		{ throw new IOException("ACADEMY_RELEASE_FAMILY_ENGINE"); }
		try (var trainer = new JarFile(AcademyProgram070.pinnedTrainer(versions, fields[6]).toFile()))
		{
			if (trainer.getJarEntry(AcademyInitialCurriculumFit072.class.getName().replace('.', '/') + ".class") == null)
			{ throw new IOException("ACADEMY_RELEASE_FAMILY_EXECUTOR"); }
		}
		return raw.stripTrailing();
	}

	// Preserve the historical descriptor used by already sealed segment planners.
	static void requireFamilyComplete(Path worker, Path program, String selection, String family) throws IOException
	{
		familyOutcomes(worker, program, selection, family);
	}

	static AcademyFamilyOutcome072 familyOutcomes(Path worker, Path program, String selection, String family) throws IOException
	{
		if (family == null || !hash(selection)) { throw new IOException("ACADEMY_RELEASE_FAMILY_TERMINAL_REQUIRED"); }
		final Path terminal = program.resolve("family-terminal-" + selection + ".tsv");
		if (Files.notExists(terminal, java.nio.file.LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_RELEASE_FAMILY_TERMINAL_REQUIRED"); }
		final String[] closed = CombatTrainingCourseLedger.checked(read(AcademyCampaign.plain(terminal), 1024)).stripTrailing().split("\t", -1);
		final String[] schedule = family.split("\t", -1);
		final boolean successor = schedule.length == 13 && schedule[0].equals(SUCCESSOR_SCHEMA);
		if ((successor ? closed.length != 5 || !closed[0].equals("ACADEMY_RELEASE_FAMILY_TERMINAL/2") || !hash(closed[4])
			: schedule.length != 12 || !schedule[0].equals(FAMILY_SCHEMA) || closed.length != 4 || !closed[0].equals(FAMILY_TERMINAL)) || !closed[1].equals(selection)
			|| !closed[2].matches("family-[a-f0-9]{32}") || !hash(closed[3]))
		{ throw new IOException("ACADEMY_RELEASE_FAMILY_TERMINAL_PIN"); }
		final Path owner = AcademyFactorizedPlan.ownedRun(worker.getParent().getParent()
			.resolve("PHANTOM-ACADEMY-FACTORIZED-COMBAT-MODEL-072").resolve(schedule[7]));
		final String boundary = read(AcademyCampaign.plain(owner.resolve(closed[2]).resolve("summary.tsv")), 1024);
		final String[] fields = CombatTrainingCourseLedger.checked(boundary).stripTrailing().split("\t", -1);
		if (!digest(boundary).equals(closed[3]) || fields.length != 12 || !fields[0].equals("ACADEMY_INITIAL_FAMILY_BOUNDARY/2")
			|| !fields[1].equals(schedule[2]) || !fields[2].equals(schedule.length == 13 ? schedule[12] : schedule[1]) || !fields[3].equals(schedule[6])
			|| !fields[4].equals(schedule[4]) || !fields[5].equals(schedule[10]) || !fields[6].equals("COMPLETE") || !fields[7].equals("0")
			|| !fields[8].matches("0|[1-9][0-9]{0,17}") || !fields[9].matches("0|[1-9][0-9]{0,4}")
			|| Integer.parseInt(fields[9]) > Integer.parseInt(schedule[11])
			|| !fields[10].equals("FAMILY_RESERVATIONS_TRAVERSED_OPEN_GATES_RETAINED") || !fields[11].equals("NO_COURSE_CREDIT"))
		{ throw new IOException("ACADEMY_RELEASE_FAMILY_TERMINAL_BOUNDARY"); }
		return successor ? AcademyFamilyOutcome072.complete(program, owner, schedule, closed) : null;
	}

	// A separate operator decision may authorize only the bounded first sweep. All seven release gates still apply.
	private static String groupDecision(Release release, String benchmark, String report)
	{
		return String.join("\t", GROUP_SCHEMA, release.programme(), Long.toString(release.ordinal()), release.trainer(),
			release.evaluator(), release.plan(), benchmark, report, "GROUP_PASS_072", AcademyGroupPass072.selection(release.ordinal()),
			AcademyCampaignWorker.SERVITOR_ENGINE, "NO_FAMILY_COURSE_CREDIT", "QUALIFIED_ETA_UNAVAILABLE", GATES) + "\n";
	}

	private static String initialDecision(Release release, String benchmark, String report)
	{
		return String.join("\t", INITIAL_SCHEMA, release.programme(), Long.toString(release.ordinal()), release.trainer(),
			release.evaluator(), release.plan(), benchmark, report, INITIAL_ONLY, GATES) + "\n";
	}

	static String decision(String programme, long ordinal, String trainer, String evaluator, String plan, String benchmark, String report)
	{
		return decision(programme, ordinal, trainer, evaluator, plan, benchmark, report, false);
	}

	static String decision(String programme, long ordinal, String trainer, String evaluator, String plan, String benchmark, String report,
		boolean factorized)
	{
		return String.join("\t", factorized ? MODEL_SCHEMA : SCHEMA, programme, Long.toString(ordinal), trainer, evaluator, plan, benchmark, report, GATES) + "\n";
	}

	private static Path requireArtifact(Path bank, String pin, String suffix) throws IOException
	{
		final Path path = AcademyCampaign.plain(bank.resolve(pin + suffix));
		if (Files.size(path) > ARTIFACT_LIMIT || !PhantomSimCompatibility052.fileFingerprint(path).equals(pin))
		{ throw new IOException("ACADEMY_RELEASE_ADMISSION_ARTIFACT " + suffix); }
		return path;
	}

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private AcademyReleaseAdmission() { }
}
