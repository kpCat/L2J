package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Read-only admission check on the original archive. A refusal never creates a repinned file. */
public final class AcademyGenerationInspection
{
	public static void main(String[] args) throws IOException
	{
		if (args.length != 2) { throw new IllegalArgumentException("Expected frozen stock and original generation"); }
		final Path stock = AcademyCampaign.plain(Path.of(args[0]));
		final Path file = AcademyCampaign.plain(Path.of(args[1]));
		if (java.nio.file.Files.size(file) > AcademyKnowledge.CURRICULUM_MAX_BYTES) { throw new IOException("ACADEMY_ARCHIVE_BYTE_LIMIT"); }
		final String sha = PhantomSimCompatibility052.fileFingerprint(file);
		if (!file.getFileName().toString().equals(sha + ".academy")) { throw new IOException("ACADEMY_GENERATION_DIGEST"); }
		final String body = read(file, AcademyKnowledge.CURRICULUM_MAX_BYTES);
		final String[] header = body.lines().findFirst().orElse("").split("\t", -1);
		if (header.length != 5 || !List.of(AcademyKnowledge.SCHEMA, AcademyKnowledge.OBJECTIVE_SCHEMA,
			AcademyKnowledge.CURRICULUM_SCHEMA, AcademyKnowledge.PRODUCT_SCHEMA).contains(header[0]))
		{ throw new IOException("ACADEMY_FINAL_SCHEMA_REQUIRED"); }
		for (int i = 1; i < header.length; i++) { if (!header[i].matches("[a-f0-9]{64}")) { throw new IOException("ACADEMY_GENERATION_HEADER"); } }
		final String actualStock = AcademyKnowledge.stockPin(stock, header[0].equals(AcademyKnowledge.PRODUCT_SCHEMA));
		final boolean sameStock = actualStock.equals(header[4]);
		final boolean sameEngine = AcademyKnowledge.enginePin().equals(header[1]);
		if (!sameStock || !sameEngine)
		{
			System.out.printf("ACADEMY_ARCHIVE_RETAINED sha=%s schema=%s engineMatch=%b stockMatch=%b admissible=false%n", sha, header[0], sameEngine, sameStock);
			throw new IOException("ACADEMY_SEMANTIC_REVALIDATION_REQUIRED");
		}
		final var view = AcademyKnowledge.load(file, actualStock);
		System.out.printf("ACADEMY_ARCHIVE_COMPATIBLE sha=%s schema=%s mechanics=%d admissible=true%n", sha, header[0], view.size());
	}

	private AcademyGenerationInspection() { }
}
