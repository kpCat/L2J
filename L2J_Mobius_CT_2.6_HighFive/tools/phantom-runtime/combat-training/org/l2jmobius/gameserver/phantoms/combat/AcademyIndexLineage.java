package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.AcademyProgram070.Index;

/** Index ancestry after a versioned selection. Every edge is sealed before the index CAS. */
final class AcademyIndexLineage
{
	private static final String SCHEMA = "ACADEMY_INDEX_EDGE/1";
	private static final String DIRECTORY = "index-lineage";
	private static final int LIMIT = 1024;

	record Edge(long segment, String before, String after, String beforeBody, String afterBody,
		String beforeProof, String afterProof, String source)
	{
		Edge
		{
			if (segment < 1 || before.equals(after) || !List.of(before, after, beforeBody, afterBody, beforeProof, afterProof, source)
				.stream().allMatch(AcademyIndexLineage::hash))
			{ throw new IllegalArgumentException("ACADEMY_INDEX_EDGE_FIELDS"); }
		}

		String encode()
		{
			return CombatTrainingCourseLedger.seal(String.join("\t", SCHEMA, Long.toString(segment), before, after, beforeBody, afterBody,
				beforeProof, afterProof, source) + "\n");
		}

		static Edge decode(String raw) throws IOException
		{
			final String[] row = CombatTrainingCourseLedger.checked(raw).stripTrailing().split("\t", -1);
			if (row.length != 9 || !row[0].equals(SCHEMA)) { throw new IOException("ACADEMY_INDEX_EDGE_SCHEMA"); }
			try
			{
				final var edge = new Edge(Long.parseLong(row[1]), row[2], row[3], row[4], row[5], row[6], row[7], row[8]);
				if (!raw.equals(edge.encode())) { throw new IOException("ACADEMY_INDEX_EDGE_CANONICAL"); }
				return edge;
			}
			catch (IllegalArgumentException malformed) { throw new IOException("ACADEMY_INDEX_EDGE_FIELDS", malformed); }
		}
	}

	@FunctionalInterface
	interface NativeProof { void verify(Edge edge) throws IOException; }

	static boolean enabled(Path program) throws IOException
	{
		final Path pointer = program.resolve("executor-selection.tsv");
		if (Files.notExists(pointer, NOFOLLOW_LINKS)) { return false; }
		AcademyReleaseLineage.Selection.decode(read(AcademyCampaign.plain(pointer), 4096));
		return true;
	}

	private static Edge edge(Index before, Index after)
	{
		final String a = before.encode(), b = after.encode();
		return new Edge(after.last(), digest(CombatTrainingCourseLedger.seal(a)), digest(CombatTrainingCourseLedger.seal(b)),
			digest(a), digest(b), before.terminal(), after.terminal(), after.source());
	}

	/** Called within the existing index-write lease, after the predecessor check. */
	static void retain(Path program, Index before, Index after) throws IOException
	{
		final Edge edge = edge(before, after);
		if (!Files.notExists(program.resolve(AcademyProgram070.RELEASE_PENDING), NOFOLLOW_LINKS))
		{
			final var pending = AcademyReleaseLineage.pending(program);
			if (!pending.priorIndex().equals(edge.before()) || !pending.accepted().index().equals(edge.after())
				|| !pending.accepted().acceptance().equals(edge.afterProof()))
			{ throw new IOException("ACADEMY_INDEX_EDGE_HANDOFF"); }
		}
		final Path directory = program.resolve(DIRECTORY);
		if (Files.notExists(directory, NOFOLLOW_LINKS)) { Files.createDirectory(directory); }
		AcademyCourseStorage.seal(path(program, edge.after()), edge.encode(), LIMIT);
	}

	static void requireExisting(Path program, Index before, Index after) throws IOException
	{
		final Edge edge = edge(before, after);
		if (!edge.equals(load(program, edge.after()))) { throw new IOException("ACADEMY_INDEX_EDGE_REPLAY"); }
	}

	static long verify(Path program, String anchor, Index tip, NativeProof nativeProof) throws IOException
	{
		if (!hash(anchor)) { throw new IOException("ACADEMY_INDEX_EDGE_ANCHOR"); }
		final String initial = tip.encode();
		String index = digest(CombatTrainingCourseLedger.seal(initial)), body = digest(initial), proof = tip.terminal();
		long segment = tip.last();
		while (!anchor.equals(index))
		{
			if (segment <= 0) { throw new IOException("ACADEMY_INDEX_EDGE_ANCHOR"); }
			final Edge edge = load(program, index);
			if (edge.segment() != segment || !edge.afterBody().equals(body) || !edge.afterProof().equals(proof) || !edge.source().equals(tip.source()))
			{ throw new IOException("ACADEMY_INDEX_EDGE_DRIFT"); }
			nativeProof.verify(edge);
			index = edge.before();
			body = edge.beforeBody();
			proof = edge.beforeProof();
			segment--;
		}
		return tip.last() - segment;
	}

	private static Edge load(Path program, String after) throws IOException
	{
		final Edge edge = Edge.decode(read(AcademyCampaign.plain(path(program, after)), LIMIT));
		if (!edge.after().equals(after)) { throw new IOException("ACADEMY_INDEX_EDGE_PIN"); }
		return edge;
	}

	private static Path path(Path program, String after) { return program.resolve(DIRECTORY).resolve(after + ".tsv"); }

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private AcademyIndexLineage() { }
}
