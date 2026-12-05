package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;

/** Standalone handoff; the live v3 reader does not consume this protocol. */
final class CombatTraining053Publication
{
	static final int MAX_BYTES = 4 * 1024 * 1024;
	static final String SCHEMA = "combat-sim-shot-publication/053/1";
	record Identity(String source, String stock, String artifacts, String inputs, String plan, String coverage, String launch) { }

	private CombatTraining053Publication() { }

	static Path publish(Path root, Identity identity, CombatTraining053Plan plan, CombatTrainingCourseLedger ledger) throws IOException
	{
		final Path path = root.resolve("publication-" + ledger.proof() + ".tsv");
		final Instant published = Files.exists(path, LinkOption.NOFOLLOW_LINKS) ? publicationTime(path) : Instant.now();
		final String expected = render(identity, plan, ledger, published);
		if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) { atomicWrite(path, expected, MAX_BYTES, false); }
		verify(path, identity, plan, ledger);
		return path;
	}

	static void verify(Path path, Identity identity, CombatTraining053Plan plan, CombatTrainingCourseLedger ledger) throws IOException
	{
		if (!path.getFileName().toString().equals("publication-" + ledger.proof() + ".tsv")
			|| !read(path, MAX_BYTES).equals(render(identity, plan, ledger, publicationTime(path))))
		{ throw new IOException("COURSE_PUBLICATION_IDENTITY_MISMATCH"); }
	}

	private static Instant publicationTime(Path path) throws IOException
	{
		final String content = CombatTrainingCourseLedger.checked(read(path, MAX_BYTES));
		final var header = content.lines().findFirst().orElseThrow();
		final var fields = header.split("\t", -1);
		if (fields.length != 14 || !SCHEMA.equals(fields[0])) { throw new IOException("COURSE_PUBLICATION_HEADER"); }
		return Instant.parse(fields[13]);
	}

	private static String render(Identity identity, CombatTraining053Plan plan, CombatTrainingCourseLedger ledger, Instant published) throws IOException
	{
		if (ledger.terminal() == null) { throw new IOException("COURSE_PUBLICATION_REQUIRES_TERMINAL"); }
		final var body = new StringBuilder(String.join("\t", SCHEMA, "SIMULATED", PhantomShotAwareCombatTraining.MODEL,
			CombatTraining053Course.POLICY, identity.source(), identity.stock(), identity.artifacts(), identity.inputs(), identity.plan(),
			identity.coverage(), identity.launch(), ledger.proof(), ledger.terminal(), published.toString())).append('\n');
		final var closedFrames = ledger.closed();
		for (int ordinal = 0; ordinal < plan.slots().size(); ordinal++)
		{
			final var slot = plan.slots().get(ordinal);
			final boolean closed = ordinal < ledger.cursor();
			final String frame = closed ? closedFrames.get(ordinal) : ordinal == ledger.cursor() ? ledger.active() : null;
			final var counts = frame == null ? Map.<Status, Integer>of() : counts(frame);
			final String state = !closed ? frame == null ? "CUT_OFF_NOT_TRAINED" : "PARTIAL_CUT_OFF_NOT_TRAINED" : frame.startsWith("REFUSED\t") ? "NATIVE_UNSUPPORTED"
				: frame.startsWith("ALIAS\t") ? "EXACT_COURSE_ALIAS" : "PROJECTED";
			body.append("S\t").append(ordinal).append('\t').append(slot.phase()).append('\t').append(slot.actor().classId()).append('\t')
				.append(slot.actor().level()).append('\t').append(state).append('\t').append(frame == null ? "-" : digest(frame));
			for (Status status : List.of(Status.PREFERRED, Status.EQUIVALENT, Status.BUDGET_INCONCLUSIVE, Status.UNSUPPORTED))
			{ body.append('\t').append(counts.getOrDefault(status, 0)); }
			body.append('\n');
		}
		return CombatTrainingCourseLedger.seal(body.toString());
	}

	static Map<Status, Integer> counts(String frame)
	{
		final var result = new EnumMap<Status, Integer>(Status.class);
		frame.lines().filter(line -> line.startsWith("C\t")).forEach(line -> result.merge(Status.valueOf(line.split("\t", -1)[5]), 1, Integer::sum));
		return result;
	}
}
