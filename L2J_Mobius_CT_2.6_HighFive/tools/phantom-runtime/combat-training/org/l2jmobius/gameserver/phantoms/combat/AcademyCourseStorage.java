package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Coordinator-only durable output. Native actors and workers remain under their original scratch guard. */
final class AcademyCourseStorage
{
	static final String TASK = "PHANTOM-ACADEMY-FULL-SKILL-CURRICULUM-065";
	static final String ARCHITECTURE = "PHANTOM-ACADEMY-COMPLETE-LEARNING-ARCHITECTURE-066";
	static final String PRODUCTIVE = "PHANTOM-ACADEMY-PRODUCTIVE-LEARNING-AND-FUNCTIONAL-QA-067";
	static final String COVERAGE = "PHANTOM-ACADEMY-COMPLETE-COMBAT-COVERAGE-068";
	static final String CAPABILITIES = "stock-capabilities.tsv.gz";
	static final String CATALOG = "curriculum.tsv.gz";
	static final String SUMMARY = "curriculum-summary.tsv";
	static final String PLAN = "objective-applicability.tsv.gz";
	private final Path root;

	static Path validate(Path workerRoot, Path path) throws IOException
	{
		final Path course = AcademyCampaign.plain(path);
		final Path courses = course.getParent();
		if (workerRoot.getParent().endsWith(PRODUCTIVE))
		{
			final String campaign = System.getProperty("phantom.academy.campaign", "");
			final String courseName = "067-" + workerRoot.getFileName() + (campaign.isEmpty() ? "" : "-" + campaign);
			if (courses == null || !courses.endsWith(Path.of("academy-repository", "courses"))
				|| !AcademyCampaign.owned(courses.getParent().getParent()).getParent().equals(workerRoot.getParent())
				|| !courseName.matches("067-[A-Za-z0-9][A-Za-z0-9_-]{0,31}") || !campaign.matches("(?:[a-z0-9][a-z0-9-]{0,23})?")
				|| !course.getFileName().toString().equals(courseName) || !Files.isDirectory(course, NOFOLLOW_LINKS))
			{ throw new IOException("ACADEMY_PRIVATE_DURABLE_PATH"); }
			checkCourseOwner(workerRoot, course, PRODUCTIVE);
			return course;
		}
		final boolean adaptive = workerRoot.getParent().endsWith(ARCHITECTURE);
		if (!adaptive && !workerRoot.getParent().endsWith(TASK) || courses == null || !courses.endsWith(Path.of("L2J_Mobius_CT_2.6_HighFive",
			"dist", "learned", "combat-academy", "courses")) || !course.getFileName().toString().equals((adaptive ? "066-" : "065-") + workerRoot.getFileName())
			|| !workerRoot.getFileName().toString().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,31}")
			|| workerRoot.startsWith(course) || course.startsWith(workerRoot))
		{ throw new IOException("ACADEMY_DURABLE_PATH"); }
		final Path module = courses.getParent().getParent().getParent().getParent();
		if (!Files.exists(module.getParent().resolve(".git"), NOFOLLOW_LINKS) || !Files.isDirectory(course, NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_DURABLE_MODULE"); }
		checkCourseOwner(workerRoot, course, adaptive ? ARCHITECTURE : TASK);
		return course;
	}

	/** Read-only admission for a future coordinator. Caller supplies the separately approved module,
	 * never a module inferred from an untrusted course path. */
	static Path validateFutureCoverageCourse(Path approvedModule, Path workerRoot, Path requested) throws IOException
	{
		final Path worker = AcademyCampaign.owned(workerRoot);
		final Path module = AcademyCampaign.plain(approvedModule);
		final Path course = AcademyCampaign.plain(requested);
		final String run = worker.getFileName().toString();
		if (!worker.getParent().endsWith(COVERAGE) || !run.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,31}")
			|| !module.endsWith("L2J_Mobius_CT_2.6_HighFive") || !Files.isDirectory(module.resolve("dist"), NOFOLLOW_LINKS)
			|| !course.equals(module.resolve(Path.of("dist", "learned", "combat-academy", "courses", "068-" + run)))
			|| course.startsWith(worker) || worker.startsWith(module) || !Files.isDirectory(course, NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_068_DURABLE_PATH"); }
		checkCourseOwner(worker, course, COVERAGE);
		return course;
	}

	private static void checkCourseOwner(Path workerRoot, Path course, String task) throws IOException
	{
		final String marker = read(course.resolve(".codex-owned.json"), 4096);
		checkMarker(marker, "project", "PhantomWorld");
		checkMarker(marker, "task", task);
		checkMarker(marker, "run", course.getFileName().toString());
		checkMarker(marker, "absolute_root", course.toString().replace("\\", "\\\\"));
		checkMarker(marker, "worker_root", workerRoot.toString().replace("\\", "\\\\"));
	}

	private static void checkMarker(String marker, String key, String value) throws IOException
	{
		final var field = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"\r\n]*)\"").matcher(marker);
		if (!field.find() || !field.group(1).equals(value) || field.find()) { throw new IOException("ACADEMY_DURABLE_OWNER_" + key); }
	}

	AcademyCourseStorage(Path root, boolean create) throws IOException
	{
		this.root = root;
		for (String child : new String[] { "receipts", "blind-evidence", "generations" })
		{
			final Path directory = root.resolve(child);
			if (create && Files.notExists(directory, NOFOLLOW_LINKS)) { Files.createDirectory(directory); }
			if (!Files.isDirectory(AcademyCampaign.plain(directory), NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_DURABLE_LAYOUT"); }
		}
	}

	Path result(int index) { return numbered("receipts", index, ".tsv"); }
	Path blind(int index) { return numbered("blind-evidence", index, ".academy"); }
	Path reservation(int index) { return numbered("receipts", index, ".request"); }

	private Path numbered(String parent, int index, String extension)
	{
		return root.resolve(parent).resolve(String.format(Locale.ROOT, "%05d%s", index, extension));
	}

	static void seal(Path target, String value, int limit) throws IOException
	{
		AcademyCampaign.plain(target.getParent());
		if (Files.notExists(target, NOFOLLOW_LINKS)) { atomicWrite(target, value, limit, false); }
		if (!read(target, limit).equals(value)) { throw new IOException("ACADEMY_DURABLE_CONFLICT " + target.getFileName()); }
	}

	static void atomicWrite(Path target, String value, int limit, boolean replace) throws IOException
	{
		final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		if (bytes.length > limit) { throw new IOException("ACADEMY_OUTPUT_BOUND"); }
		final Path parent = AcademyCampaign.plain(target.getParent());
		if (!replace && Files.exists(target, NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_OUTPUT_ALREADY_EXISTS"); }
		final Path staged = parent.resolve(".academy-" + UUID.randomUUID() + ".new");
		boolean created = false;
		try
		{
			try (var file = java.nio.channels.FileChannel.open(staged, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, NOFOLLOW_LINKS))
			{
				created = true;
				final var data = java.nio.ByteBuffer.wrap(bytes);
				while (data.hasRemaining()) { file.write(data); }
				file.force(true);
			}
			if (replace) { Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
			else { Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE); }
		}
		finally { if (created) { Files.deleteIfExists(staged); } }
	}

	static String cataloguePin(Path directory) throws IOException { return cataloguePin(directory, false); }

	/** Before the first manifest exists, a failed start has no committed inputs. Retry installs exact bytes by digest. */
	static void retainCatalogue(Path prepared, Path course, String pin) throws IOException
	{
		if (!pin.matches("[0-9a-f]{64}") || Files.exists(course.resolve("manifest.tsv"), NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_COURSE_ALREADY_COMMITTED"); }
		final Path destination = course.resolve(pin);
		if (Files.notExists(destination, NOFOLLOW_LINKS)) { Files.createDirectory(destination); }
		AcademyCampaign.plain(destination);
		for (String name : new String[] { CATALOG, SUMMARY, PLAN, CAPABILITIES, AcademyFitHistory.FILE, AcademyLivePrior.FILE })
		{
			final Path input = AcademyCampaign.plain(prepared.resolve(name));
			final Path output = destination.resolve(name);
			if (Files.notExists(output, NOFOLLOW_LINKS))
			{
				final Path temp = Files.createTempFile(destination, ".preparing-", ".new");
				try
				{
					Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
					try (var file = java.nio.channels.FileChannel.open(temp, StandardOpenOption.WRITE)) { file.force(true); }
					Files.move(temp, output, StandardCopyOption.ATOMIC_MOVE);
				}
				finally { Files.deleteIfExists(temp); }
			}
			if (Files.mismatch(input, AcademyCampaign.plain(output)) != -1) { throw new IOException("ACADEMY_BOOTSTRAP_CONFLICT"); }
		}
		if (!cataloguePin(destination, true).equals(pin)) { throw new IOException("ACADEMY_BOOTSTRAP_CHANGED"); }
	}

	static String cataloguePin(Path directory, boolean adaptive) throws IOException
	{
		return cataloguePin(directory, adaptive, false);
	}

	static String coverageCataloguePin(Path directory) throws IOException
	{
		return cataloguePin(directory, true, true);
	}

	private static String cataloguePin(Path directory, boolean adaptive, boolean coverage) throws IOException
	{
		final Path inventory = AcademyCampaign.plain(directory.resolve(CATALOG));
		final Path summary = AcademyCampaign.plain(directory.resolve(SUMMARY));
		final Path plan = AcademyCampaign.plain(directory.resolve(PLAN));
		final long planLimit = coverage ? AcademyCurriculumObjectives.EXACT_FRONTIER_BYTES : adaptive ? 32L * 1024 * 1024 : 8L * 1024 * 1024;
		if (!Files.isRegularFile(inventory, NOFOLLOW_LINKS) || Files.size(inventory) > 64L * 1024 * 1024
			|| !Files.isRegularFile(summary, NOFOLLOW_LINKS) || Files.size(summary) > 1024 * 1024
			|| !Files.isRegularFile(plan, NOFOLLOW_LINKS) || Files.size(plan) > planLimit)
		{ throw new IOException("ACADEMY_CURRICULUM_CATALOGUE_BOUNDS"); }
		String components = "";
		if (adaptive)
		{
			final Path graph = AcademyCampaign.plain(directory.resolve(CAPABILITIES));
			if (!Files.isRegularFile(graph, NOFOLLOW_LINKS) || Files.size(graph) > 256L * 1024 * 1024) { throw new IOException("ACADEMY_COMPONENT_GRAPH_BOUND"); }
			final Path prior = AcademyCampaign.plain(directory.resolve(AcademyFitHistory.FILE));
			if (!Files.isRegularFile(prior, NOFOLLOW_LINKS) || Files.size(prior) > AcademyFitHistory.LIMIT) { throw new IOException("ACADEMY_FIT_PRIOR_SIZE"); }
			final Path live = AcademyCampaign.plain(directory.resolve(AcademyLivePrior.FILE));
			if (!Files.isRegularFile(live, NOFOLLOW_LINKS) || Files.size(live) > AcademyLivePrior.LIMIT) { throw new IOException("ACADEMY_LIVE_PRIOR_SIZE"); }
			components = PhantomSimCompatibility052.fileFingerprint(graph) + "\n" + PhantomSimCompatibility052.fileFingerprint(prior) + "\n"
				+ PhantomSimCompatibility052.fileFingerprint(live) + "\n";
		}
		final String frontier = coverage ? boundedFingerprint(plan, planLimit) : PhantomSimCompatibility052.fileFingerprint(plan);
		final String export = coverage ? boundedFingerprint(AcademyCampaign.plain(directory.resolve("coverage-068.tsv")),
			AcademyCoverage068.EXPORT_LIMIT) + "\n" : "";
		return PhantomCombatScenarioGenerator.digest(PhantomSimCompatibility052.fileFingerprint(inventory) + "\n"
			+ PhantomSimCompatibility052.fileFingerprint(summary) + "\n" + frontier + "\n" + components + export);
	}

	private static String boundedFingerprint(Path path, long limit) throws IOException
	{
		if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > limit)
		{ throw new IOException("ACADEMY_COVERAGE_ARTIFACT_BOUNDS"); }
		try (var input = Files.newInputStream(path, StandardOpenOption.READ, NOFOLLOW_LINKS))
		{
			final var digest = MessageDigest.getInstance("SHA-256");
			final byte[] buffer = new byte[64 * 1024];
			long remaining = limit;
			for (int count; (count = input.read(buffer)) >= 0;)
			{
				remaining -= count;
				if (remaining < 0) { throw new IOException("ACADEMY_COVERAGE_ARTIFACT_BOUNDS"); }
				digest.update(buffer, 0, count);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException missing) { throw new AssertionError(missing); }
	}
}
