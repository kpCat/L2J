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
	private static final String GATES = "K0=PASS\tK1=PASS\tK2=PASS\tK3=PASS\tK4=PASS\tK5=PASS\tK6=PASS";
	private static final int ARTIFACT_LIMIT = 4 * 1024 * 1024;

	static AcademyReleaseModelPlan require(Path program, Release release, Path versions) throws IOException
	{
		final Path bank = AcademyCampaign.plain(program.resolve("admissions"));
		final String raw = read(AcademyCampaign.plain(bank.resolve(release.admission() + ".tsv")), 4096);
		if (!digest(raw).equals(release.admission())) { throw new IOException("ACADEMY_RELEASE_ADMISSION_PIN"); }
		final String body = CombatTrainingCourseLedger.checked(raw);
		final String[] fields = body.split("\t", -1);
		final boolean factorized = fields[0].equals(MODEL_SCHEMA);
		if (fields.length != 15 || !hash(fields[6]) || !hash(fields[7])
			|| !body.equals(decision(release.programme(), release.ordinal(), release.trainer(), release.evaluator(),
				release.plan(), fields[6], fields[7], factorized)))
		{ throw new IOException("ACADEMY_RELEASE_ADMISSION_GATES"); }
		final String summary = read(requireArtifact(bank, release.plan(), ".plan.tsv"), ARTIFACT_LIMIT);
		if (!digest(summary).equals(release.plan()) || factorized != AcademyReleaseModelPlan.isFactorized(summary))
		{ throw new IOException("ACADEMY_RELEASE_ADMISSION_PLAN_SCHEMA"); }
		requireArtifact(bank, fields[6], ".benchmark.tsv");
		requireArtifact(bank, fields[7], ".report.md");
		final AcademyReleaseModelPlan model;
		final boolean nativeLane;
		if (factorized)
		{
			model = AcademyReleaseModelPlan.inspect(bank.resolve(release.plan()), summary, release.plan(), release.inputs().stock(), release.boundary().index());
			if (model.bounds() == null) { throw new IOException("ACADEMY_RELEASE_ADMISSION_OPEN_MODEL_WORKLOAD"); }
			model.verifyBinaries(versions.resolve(model.engine()).resolve("GameServer.jar"), AcademyProgram070.pinnedTrainer(versions, model.trainer()));
			nativeLane = AcademyInitialNativeLane072.approved(program, release.plan(), release.boundary().index()) != null;
		}
		else { model = null; nativeLane = false; }
		for (String binary : List.of(release.trainer(), release.evaluator()).stream().distinct().toList())
		{
			final Path jar = AcademyProgram070.pinnedTrainer(versions, binary);
			try (var zip = new JarFile(jar.toFile()))
			{
				if (zip.getJarEntry(AcademyReleaseAdmission.class.getName().replace('.', '/') + ".class") == null
					|| nativeLane && zip.getJarEntry(AcademyInitialNativeLane072.class.getName().replace('.', '/') + ".class") == null
					|| factorized && binary.equals(release.trainer())
						&& zip.getJarEntry(AcademyReleaseModelPlan.class.getName().replace('.', '/') + ".class") == null)
				{ throw new IOException("ACADEMY_RELEASE_ADMISSION_EXECUTOR"); }
			}
		}
		return model;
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
