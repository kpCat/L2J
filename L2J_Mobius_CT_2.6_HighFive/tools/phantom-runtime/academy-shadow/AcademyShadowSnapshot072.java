package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

/** Offline only. Use the coordinator's class path and the destination's stock definitions.
 * Never publish a generation, rewrite an engine binding or load the trainer on Bartz. */
public final class AcademyShadowSnapshot072
{
	public static void main(String[] args) throws IOException
	{
		if (args.length != 4) { throw new IllegalArgumentException("program academyGame bartzGame scratch"); }
		final Path program = Path.of(args[0]).toRealPath();
		final Path game = Path.of(args[1]).toRealPath();
		final Path bartz = Path.of(args[2]).toRealPath();
		final Path out = Path.of(args[3]).toRealPath();
		if (!program.getFileName().toString().equals("070-full-curriculum") || !Files.isRegularFile(out.resolve(".codex-owned.json"))
			|| out.startsWith(program) || out.startsWith(game.getParent()) || out.startsWith(bartz.getParent())) { throw new IOException("Unsafe snapshot location"); }

		final Path index = program.resolve("index.tsv");
		final String before = read(index, 16 << 20);
		final var accepted = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(before));
		final String stock = AcademyKnowledge.stockPin(game, true);
		final String live = AcademyKnowledge.stockPin(bartz, true);
		System.out.println("academyStock=" + stock + " bartzStock=" + live);
		if (!stock.equals(AcademyShadowModel072.SOURCE) || !live.equals(AcademyShadowModel072.LIVE)
			|| !accepted.baseline().equals(AcademyShadowModel072.GENERATION + ".academy"))
		{ throw new IOException("Unreviewed engine data or segment"); }
		final String engine = AcademyKnowledge.enginePin();
		final String scope = digest("ACADEMY_PROTOCOL/069/1\n" + engine + "\n" + stock + "\n");
		final Path bank = program.resolve("baselines");
		final String name = accepted.baseline();
		final var audited = AcademyBaseline070.audit(bank, name, scope, stock);
		final Path generation = bank.resolve(name);
		AcademyKnowledge.load(generation, stock);
		final String body = read(generation, 1 << 20);
		if (!name.equals(digest(body) + ".academy") || !before.equals(read(index, 16 << 20)))
		{
			throw new IOException("Generation changed during audit");
		}
		final Path copy = out.resolve(name);
		if (Files.notExists(copy)) { Files.writeString(copy, body, StandardOpenOption.CREATE_NEW); }
		else if (!copy.equals(copy.toRealPath()) || !body.equals(read(copy, 1 << 20))) { throw new IOException("Existing snapshot mismatch"); }
		System.out.println("segment=" + accepted.last() + " index=" + digest(before) + " " + audited + " generation=" + name + " stock=" + stock);
	}

	private AcademyShadowSnapshot072() { }
}
