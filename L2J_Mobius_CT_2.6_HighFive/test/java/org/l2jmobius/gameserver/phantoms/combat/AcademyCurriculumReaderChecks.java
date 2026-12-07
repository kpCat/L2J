package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Synthetic format/scale check. The caller supplies its owned scratch directory and the candidate JAR. */
public final class AcademyCurriculumReaderChecks
{
	private static final String STOCK = "c".repeat(64);
	private static final String CURRICULUM = "ACADEMY_NATIVE/065/1";
	private static final String BLIND = "ACADEMY_NATIVE/065/BLIND/1";
	private static final String LEGACY = "ACADEMY_NATIVE/064/1";
	private static final String EFFECT = "PVE/READY/W:SWORD:NONE:NONE:FRONT:NPC:T0";
	private static final String EFFECT_ROW = "BASIC\t" + EFFECT + "\t1.02\t2\t2\n";
	private static final String CHOICE = "O|0:0:NONE|3:1:NONE|SWORD:NONE|FRONT|0:3|T0";

	public static void main(String[] args) throws IOException
	{
		final Path root = Path.of(args[0]).toRealPath();
		final Path stage = Files.createTempDirectory(root, "academy-reader-065-");
		try
		{
			final String bindings = "\t" + AcademyKnowledge.enginePin() + "\t" + "a".repeat(64) + "\t" + "b".repeat(64) + "\t" + STOCK + "\n";
			checkSyntheticScale(stage, bindings);
			checkMalformedRows(stage, bindings);
			checkPublicationModes(stage, bindings);
			System.out.println("ACADEMY_CURRICULUM_READER_SYNTHETIC_OK");
		}
		finally
		{
			try (var files = Files.list(stage))
			{
				for (Path file : files.toList()) { Files.delete(file); }
			}
			Files.delete(stage);
		}
	}

	private static void checkSyntheticScale(Path stage, String bindings) throws IOException
	{
		final var body = new StringBuilder(CURRICULUM).append(bindings);
		for (int i = 0; i < 55_000; i++)
		{
			body.append("CHOICE\tO|0:0:NONE|").append(1_000_000_000 + i)
				.append(":2147483647:NONE|ANCIENTSWORD:S84|FRONT|0:3|T0\t1\t8\t8\n");
		}
		body.append(EFFECT_ROW);
		if (body.length() <= 4 * 1024 * 1024) { throw new AssertionError("Synthetic fixture did not exceed the legacy byte limit"); }
		final var model = AcademyKnowledge.load(write(stage, body.toString()), STOCK);
		if (model.factor("BASIC", EFFECT) != 1.02) { throw new AssertionError("Effect after the large relation set was not loaded"); }
		final String last = "O|0:0:NONE|1000054999:2147483647:NONE|ANCIENTSWORD:S84|FRONT|0:3|T0";
		final var relation = model.relation(last);
		if (relation == null || relation.winner() != 1000054999 || model.relation(last.replace("|FRONT|", "|REAR|")) != null
			|| !model.opponents(false, 1000054999).contains(0) || model.opponents(false, 0).size() != 55_000
			|| !model.opponents(true, 0).isEmpty())
		{ throw new AssertionError("The index must find both sides of an exact-context comparison through the end of the large set"); }
		refuse(stage, "legacy byte limit", LEGACY + body.substring(CURRICULUM.length()), "ACADEMY_GENERATION_BYTE_LIMIT");
		final var legacy = new StringBuilder(LEGACY).append(bindings).append(EFFECT_ROW);
		for (int i = 1; i <= 128; i++) { legacy.append(choice(CHOICE.replace("|3:1:", "|" + i + ":1:"), 1)); }
		if (AcademyKnowledge.load(write(stage, legacy.toString()), STOCK).factor("BASIC", EFFECT) != 1.02)
		{ throw new AssertionError("The old format rejected a generation at its documented comparison limit"); }
		legacy.append(choice(CHOICE.replace("|3:1:", "|129:1:"), 1));
		refuse(stage, "legacy comparison limit", legacy.toString());
		final var tooMany = new StringBuilder(CURRICULUM).append(bindings);
		for (int i = 1; i <= 65_537; i++) { tooMany.append(choice(CHOICE.replace("|3:1:", "|" + i + ":1:"), 1)); }
		refuse(stage, "curriculum row limit", tooMany.toString(), "ACADEMY_GENERATION_ROW_LIMIT");
		refuse(stage, "curriculum byte limit", CURRICULUM + bindings + "x".repeat(16 * 1024 * 1024) + "\n", "ACADEMY_GENERATION_BYTE_LIMIT");
	}

	private static void checkMalformedRows(Path stage, String bindings) throws IOException
	{
		final String header = CURRICULUM + bindings;
		refuse(stage, "duplicate effect", header + EFFECT_ROW + EFFECT_ROW);
		refuse(stage, "conflicting choice", header + choice(CHOICE, 1) + choice(CHOICE, -1));
		refuse(stage, "aliased basic id", header + choice(CHOICE.replace("|0:0:", "|00:0:"), 1));
		refuse(stage, "invalid basic rank", header + choice(CHOICE.replace("|0:0:", "|0:1:"), 1));
		refuse(stage, "skill with zero rank", header + choice(CHOICE.replace("|3:1:", "|3:0:"), 1));
		refuse(stage, "support comparison with a basic attack", header + choice(CHOICE.replace("O|", "H|").replace("|FRONT|", "|ALLY|"), 1));
		refuse(stage, "offense comparison in an ally position", header + choice(CHOICE.replace("|FRONT|", "|ALLY|"), 1));
		refuse(stage, "unknown weapon", header + choice(CHOICE.replace("|SWORD:", "|FAKE_WEAPON:"), 1));
		refuse(stage, "aliased form id", header + choice(CHOICE.replace("|T0", "|T00"), 1));
		refuse(stage, "unknown schema", "ACADEMY_NATIVE/065/2" + bindings + EFFECT_ROW);
	}

	private static void checkPublicationModes(Path stage, String bindings) throws IOException
	{
		final String provisional = BLIND + bindings + choice(CHOICE, 1);
		refuse(stage, "provisional generation through regular loading", provisional);
		final var model = AcademyKnowledge.loadBlind(write(stage, provisional), STOCK);
		if (model.relation(CHOICE) == null) { throw new AssertionError("Blind consumption did not load its frozen comparison"); }
		final Path accepted = write(stage, CURRICULUM + bindings + choice(CHOICE, 1));
		try { AcademyKnowledge.loadBlind(accepted, STOCK); }
		catch (IOException expected) { return; }
		throw new AssertionError("Blind loading accepted a final generation");
	}

	private static String choice(String key, int preference)
	{
		return "CHOICE\t" + key + "\t" + preference + "\t8\t8\n";
	}

	private static Path write(Path stage, String body) throws IOException
	{
		return Files.writeString(stage.resolve(PhantomCombatScenarioGenerator.digest(body) + ".academy"), body);
	}

	private static void refuse(Path stage, String label, String body) throws IOException
	{
		refuse(stage, label, body, null);
	}

	private static void refuse(Path stage, String label, String body, String diagnostic) throws IOException
	{
		final Path file = write(stage, body);
		try { AcademyKnowledge.load(file, STOCK); }
		catch (IOException refused)
		{
			if (diagnostic != null && !diagnostic.equals(refused.getMessage())) { throw refused; }
			return;
		}
		throw new AssertionError("Academy reader accepted " + label);
	}
}
