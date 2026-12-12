package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Approval;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.History;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Release;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.SegmentBinding;

/** Operator-issued pins and exact class allowlists, supplied independently of the release candidate. */
record AcademyReleaseAuthority(String programme, String anchor, Map<String, Approval> approvals)
{
	private static final String SCHEMA = "ACADEMY_RELEASE_AUTHORITY/1";
	private static final int LIMIT = 256 * 1024;
	private static final String SEGMENT_BINDING = "release-binding.tsv";

	AcademyReleaseAuthority
	{
		if (!programme.matches("[a-z0-9-]{1,80}") || !hash(anchor) || approvals.containsKey(anchor)
			|| approvals.entrySet().stream().anyMatch(e -> !e.getKey().equals(e.getValue().candidate())))
		{ throw new IllegalArgumentException("ACADEMY_RELEASE_AUTHORITY_FIELDS"); }
		approvals = Map.copyOf(approvals);
	}

	String encode()
	{
		final var raw = new StringBuilder(SCHEMA).append('\t').append(programme).append('\t').append(anchor).append('\n');
		new TreeMap<>(approvals).forEach((candidate, approval) -> raw.append(candidate).append('\t').append(approval.predecessor())
			.append('\t').append(entries(approval.trainerDelta())).append('\t').append(entries(approval.evaluatorDelta())).append('\n'));
		return CombatTrainingCourseLedger.seal(raw.toString());
	}

	static AcademyReleaseAuthority pinned(Path directory, String pin) throws IOException
	{
		if (!hash(pin)) { throw new IOException("ACADEMY_RELEASE_AUTHORITY_PIN"); }
		final String raw = read(AcademyCampaign.plain(directory.resolve(pin + ".tsv")), LIMIT);
		if (!digest(raw).equals(pin)) { throw new IOException("ACADEMY_RELEASE_AUTHORITY_PIN"); }
		final var lines = CombatTrainingCourseLedger.checked(raw).lines().iterator();
		if (!lines.hasNext()) { throw new IOException("ACADEMY_RELEASE_AUTHORITY_SCHEMA"); }
		final String[] header = lines.next().split("\t", -1);
		if (header.length != 3 || !header[0].equals(SCHEMA)) { throw new IOException("ACADEMY_RELEASE_AUTHORITY_SCHEMA"); }
		try
		{
			final Map<String, Approval> approvals = new TreeMap<>();
			while (lines.hasNext())
			{
				final String[] row = lines.next().split("\t", -1);
				if (row.length != 4 || approvals.putIfAbsent(row[0], new Approval(row[1], row[0], entries(row[2]), entries(row[3]))) != null)
				{ throw new IOException("ACADEMY_RELEASE_AUTHORITY_ENTRY"); }
			}
			final var result = new AcademyReleaseAuthority(header[1], header[2], approvals);
			if (!result.encode().equals(raw)) { throw new IOException("ACADEMY_RELEASE_AUTHORITY_NONCANONICAL"); }
			return result;
		}
		catch (IllegalArgumentException malformed) { throw new IOException("ACADEMY_RELEASE_AUTHORITY_FIELDS", malformed); }
	}

	History inspect(Path program, Path versions) throws IOException
	{
		final Path pointer = program.resolve("executor-selection.tsv");
		final var selection = AcademyReleaseLineage.selection(pointer);
		final var history = AcademyReleaseLineage.history(AcademyCampaign.plain(program.resolve("records")), selection, anchor, approvals, versions);
		if (!history.release().programme().equals(programme) || !AcademyReleaseLineage.selection(pointer).equals(selection))
		{ throw new IOException("ACADEMY_RELEASE_AUTHORITY_SELECTION"); }
		return history;
	}

	static Path historicalEvaluator(History history, Path course, Path versions) throws IOException
	{
		final String raw = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final var binding = segmentBinding(course);
		return AcademyReleaseLineage.historicalEvaluator(segmentRelease(history, course, binding, raw), binding, raw, versions);
	}

	/** Check the binary actually loaded. Only an untouched course may acquire its first immutable release binding. */
	static String authorizeOperation(History history, Path course, String manifest, Path versions, boolean verifying, String loaded) throws IOException
	{
		final Path file = course.resolve(SEGMENT_BINDING);
		final boolean unbound = Files.notExists(file, LinkOption.NOFOLLOW_LINKS);
		if (unbound && (verifying || List.of("segments", "frontier.tsv", "terminal.tsv", "receipts", "status.tsv").stream()
			.anyMatch(name -> !Files.notExists(course.resolve(name), LinkOption.NOFOLLOW_LINKS))))
		{ throw new IOException("ACADEMY_RELEASE_UNBOUND_EVIDENCE"); }
		final var binding = unbound ? new SegmentBinding(course.getFileName().toString(), digest(manifest), history.release().pin())
			: segmentBinding(course);
		final var release = segmentRelease(history, course, binding, manifest);
		AcademyReleaseLineage.historicalEvaluator(release, binding, manifest, versions);
		if (!loaded.equals(verifying ? release.evaluator() : release.trainer()) || !verifying && !release.equals(history.release()))
		{ throw new IOException("ACADEMY_RELEASE_LOADED_ROLE"); }
		if (unbound) { AcademyCourseStorage.seal(file, binding.encode(), 4096); }
		return release.trainer();
	}

	private static SegmentBinding segmentBinding(Path course) throws IOException
	{
		return SegmentBinding.decode(read(AcademyCampaign.plain(course.resolve(SEGMENT_BINDING)), 4096));
	}

	private static Release segmentRelease(History history, Path course, SegmentBinding binding, String raw) throws IOException
	{
		final var release = history.executed().get(binding.release());
		if (release == null || !binding.course().equals(course.getFileName().toString()))
		{ throw new IOException("ACADEMY_RELEASE_SEGMENT_UNEXECUTED"); }
		if (!course.equals(AcademyCampaign.Manifest.parse(raw).course())) { throw new IOException("ACADEMY_RELEASE_COURSE_PATH"); }
		return release;
	}

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private static String entries(Set<String> names)
	{
		return names.isEmpty() ? "-" : String.join(",", names.stream().sorted().toList());
	}

	private static Set<String> entries(String raw)
	{
		if (raw.equals("-")) { return Set.of(); }
		final String[] names = raw.split(",", -1);
		if (Arrays.stream(names).anyMatch(name -> !name.matches("org/l2jmobius/gameserver/phantoms/(combat|player)/[A-Za-z0-9_$]+\\.class")))
		{ throw new IllegalArgumentException("ACADEMY_RELEASE_AUTHORITY_CLASS"); }
		return Set.of(names);
	}
}
