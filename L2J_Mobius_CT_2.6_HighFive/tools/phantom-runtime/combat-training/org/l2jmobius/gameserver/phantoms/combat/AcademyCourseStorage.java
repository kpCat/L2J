package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Coordinator-only durable output. Native actors and workers remain under their original scratch guard. */
final class AcademyCourseStorage
{
	static final String TASK = "PHANTOM-ACADEMY-FULL-SKILL-CURRICULUM-065";
	static final String CATALOG = "curriculum.tsv.gz";
	static final String SUMMARY = "curriculum-summary.tsv";
	static final String PLAN = "objective-applicability.tsv.gz";
	private final Path root;

	static Path validate(Path workerRoot, Path path) throws IOException
	{
		final Path course = AcademyCampaign.plain(path);
		final Path courses = course.getParent();
		if (!workerRoot.getParent().endsWith(TASK) || courses == null || !courses.endsWith(Path.of("L2J_Mobius_CT_2.6_HighFive",
			"dist", "learned", "combat-academy", "courses")) || !course.getFileName().toString().equals("065-" + workerRoot.getFileName())
			|| !workerRoot.getFileName().toString().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,31}")
			|| workerRoot.startsWith(course) || course.startsWith(workerRoot))
		{ throw new IOException("ACADEMY_DURABLE_PATH"); }
		final Path module = courses.getParent().getParent().getParent().getParent();
		if (!Files.exists(module.getParent().resolve(".git"), NOFOLLOW_LINKS) || !Files.isDirectory(course, NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_DURABLE_MODULE"); }
		final String marker = read(course.resolve(".codex-owned.json"), 4096);
		checkMarker(marker, "project", "PhantomWorld");
		checkMarker(marker, "task", TASK);
		checkMarker(marker, "run", course.getFileName().toString());
		checkMarker(marker, "absolute_root", course.toString().replace("\\", "\\\\"));
		checkMarker(marker, "worker_root", workerRoot.toString().replace("\\", "\\\\"));
		return course;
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

	static String cataloguePin(Path directory) throws IOException
	{
		final Path inventory = AcademyCampaign.plain(directory.resolve(CATALOG));
		final Path summary = AcademyCampaign.plain(directory.resolve(SUMMARY));
		final Path plan = AcademyCampaign.plain(directory.resolve(PLAN));
		if (!Files.isRegularFile(inventory, NOFOLLOW_LINKS) || Files.size(inventory) > 64L * 1024 * 1024
			|| !Files.isRegularFile(summary, NOFOLLOW_LINKS) || Files.size(summary) > 1024 * 1024
			|| !Files.isRegularFile(plan, NOFOLLOW_LINKS) || Files.size(plan) > 8 * 1024 * 1024)
		{ throw new IOException("ACADEMY_CURRICULUM_CATALOGUE_BOUNDS"); }
		return PhantomCombatScenarioGenerator.digest(PhantomSimCompatibility052.fileFingerprint(inventory) + "\n"
			+ PhantomSimCompatibility052.fileFingerprint(summary) + "\n" + PhantomSimCompatibility052.fileFingerprint(plan) + "\n");
	}
}
