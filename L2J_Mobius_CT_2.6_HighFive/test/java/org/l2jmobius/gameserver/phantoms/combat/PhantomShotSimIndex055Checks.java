package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Header;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Row;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.State;

public final class PhantomShotSimIndex055Checks
{
	private static final String SHA = "1".repeat(64);
	private static final Skill BASIC = Skill.basicAttack(1);
	private static final Skill MAGIC = new Skill(1177, 1, 2);
	private static final List<Skill> ACTIONS = List.of(BASIC, MAGIC);
	private static final List<Skill> CHANGED_ACTIONS = List.of(BASIC, new Skill(1177, 2, 2));

	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]).toRealPath();
		check(Files.isRegularFile(root.resolve(".codex-owned.json")), "owned scratch required");
		final Path output = Files.createTempDirectory(root, "codec055-");
		try
		{
			reserveRoundTrip(output);
			versionIsolation(output);
			qualificationBounds(output);
			qualifiedProofBinding(output);
			if (args.length == 3)
			{
				final Path file = Path.of(args[1]);
				final var index = PhantomShotSimIndex.open(file, pin(file), true);
				final String proof = Files.readString(Path.of(args[2]));
				check(index.header().terminalProof().equals(digest(proof)), "actual proof SHA");
				index.verifyReserveProof(proof);
				System.out.println("PhantomShotSimIndex055Checks verified actual rows=" + index.rowCount());
			}
		}
		finally
		{
			try (var paths = Files.list(output))
			{
				for (Path file : paths.toList()) { Files.delete(file); }
			}
			Files.delete(output);
		}
		System.out.println("PhantomShotSimIndex055Checks PASS");
	}

	private static void reserveRoundTrip(Path output) throws IOException
	{
		final Header header = supplement("SUPPLEMENT_CUTOFF", 5, 4);
		final Key abundant = key(DirectShot.SS, -1);
		final Key prepaid = key(DirectShot.SS, 0);
		final Key finite = key(DirectShot.SS, 65);
		final Path file = PhantomShotSimIndex.publish(output, header,
			List.of(row(abundant, 0, 0, 8), row(prepaid, 2, 0, 1), row(finite, 3, 0, 8)));
		final var index = PhantomShotSimIndex.open(file, pin(file), true);
		check(index.header().equals(header) && index.rowCount() == 3, "supplement has its own terminal and closed frontier");
		check(index.lookup(abundant, ACTIONS).state() == State.HIT, "abundant count key survived round trip");
		check(index.lookup(prepaid, ACTIONS).state() == State.HIT, "zero stock while already charged survived round trip");
		check(index.lookup(finite, ACTIONS).state() == State.HIT, "largest finite key survived round trip");
		check(index.lookup(key(DirectShot.SS, 64), ACTIONS).state() == State.CONTEXT_MISS, "finite residual count is exact");
		check(index.lookup(abundant, CHANGED_ACTIONS).state() == State.POLICY_MISMATCH, "action policy is exact");
	}

	private static void versionIsolation(Path output) throws Exception
	{
		final Key key = key(DirectShot.SS, 8);
		final Header legacy = new Header(PhantomShotSimIndex.SOURCE, PhantomShotSimIndex.STOCK, PhantomShotSimIndex.ARTIFACTS,
			PhantomShotSimIndex.INPUTS, PhantomShotSimIndex.PLAN, PhantomShotSimIndex.COVERAGE, PhantomShotSimIndex.LAUNCH,
			SHA, "COURSE_COMPLETE", PhantomShotSimIndex.START, PhantomShotSimIndex.START.plusSeconds(1), SHA,
			PhantomShotSimIndex.SLOTS, PhantomShotSimIndex.SLOTS);
		final List<Row> rows = List.of(row(key, 0, 0, 8));
		final Path oldFile = PhantomShotSimIndex.publish(output, legacy, rows);
		final Path newFile = PhantomShotSimIndex.publish(output, supplement("SUPPLEMENT_COMPLETE", 1, 1), rows);
		check(PhantomShotSimIndex.open(oldFile, pin(oldFile)).header().equals(legacy), "054 still opens through its original API");
		expectIo(() -> PhantomShotSimIndex.open(newFile, pin(newFile)), "legacy reader must refuse 055 bytes");
		expectIo(() -> PhantomShotSimIndex.open(oldFile, pin(oldFile), true), "055 reader must refuse 054 bytes");
	}

	private static void qualificationBounds(Path output) throws Exception
	{
		final Header header = supplement("SUPPLEMENT_CUTOFF", 3, 2);
		final Key finite = key(DirectShot.SS, 7);
		expectIo(() -> PhantomShotSimIndex.publish(output, header, List.of(row(finite, 2, 0, 8))), "open ordinal rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, header,
			List.of(row(finite, 0, 0, 8), row(key(DirectShot.SS, 10), 0, 0, 8))), "second row for the same cell rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, header, List.of(row(finite, 0, 1, 8))), "legacy subcell rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, header, List.of(row(finite, 0, 0, 0))), "uncharged-only evidence rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, header, List.of(row(key(DirectShot.NONE, 0), 0, 0, 8))), "row without stock channel rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, header, List.of(row(key(DirectShot.SS, -2), 0, 0, 8))), "unknown count encoding rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, header, List.of(row(key(DirectShot.SS, 66), 0, 0, 8))), "abundant count must use sentinel");
		expectIo(() -> PhantomShotSimIndex.publish(output, supplement("SUPPLEMENT_COMPLETE", 129, 129), List.of()), "129th planned cell rejected");
		expectIo(() -> PhantomShotSimIndex.publish(output, supplement("SUPPLEMENT_COMPLETE", 3, 2), List.of()), "false completion rejected");
	}

	private static void qualifiedProofBinding(Path output) throws Exception
	{
		final Header template = supplement("SUPPLEMENT_CUTOFF", 2, 1);
		final String source = "combat-sim-reserve-source/055/1\n" + line("H", template.source(), template.stock(), template.artifacts(),
			template.inputs(), template.plan(), template.coverage(), template.launch(), SHA, "COURSE_COMPLETE", PhantomShotSimIndex.START,
			PhantomShotSimIndex.START.plusSeconds(1), SHA, PhantomShotSimIndex.SLOTS, PhantomShotSimIndex.SLOTS, 1024, SHA, "-")
			+ line("S", 10, 20, 2499, 20016, 7, SHA, SHA, 1, "SEALED_053_DEMAND_FALLBACK", false);
		final String plan = "Shots[mode=SS, uses=33, auto=true, charged=false]";
		final String none = "Shots[mode=NONE, uses=0, auto=false, charged=false]";
		final String winner = line("C", 0, "PREFERRED", 0, 8, 8, 8, SHA, "SS/1463/2/66/a-", "NONE", ACTIONS, "8:" + SHA + ":{0},");
		final String proof = "combat-sim-reserve-proof/055/1\n" + line("T", template.terminal(), "DEADLINE", template.started(), template.published(),
			template.started().plusSeconds(1800), 4, 2, 1, 8192, 16, 12, 1, "{PREFERRED=1}", "{SS=1}", "solo-scalar-shot-reserve/055/1",
			"stock-auto-reserve/055/1", digest(source)) + source
			+ line("P", 0, 7, SHA, 1, 0, true, plan, none) + line("P", 1, 7, SHA, 1, 0, false, plan, none) + winner
			+ line("C", 1, "RUNNING", -1, 8, 4, 0, SHA, "SS/1463/2/66/a-", "NONE", ACTIONS, "8:" + SHA + ":{0, 1},");
		final Header header = new Header(template.source(), template.stock(), template.artifacts(), template.inputs(), template.plan(),
			template.coverage(), template.launch(), digest(proof), template.terminal(), template.started(), template.published(), SHA, 2, 1, true);
		final Key key = key(DirectShot.SS, -1);
		final Path file = PhantomShotSimIndex.publish(output, header, List.of(new Row(key, ACTIONS, BASIC, 0, 0, 8, 8, SHA, digest(winner))));
		final var index = PhantomShotSimIndex.open(file, pin(file), true);
		index.verifyReserveProof(proof);
		expectIo(() -> index.verifyReserveProof(proof.replace("\t16\t12\t1\t", "\t17\t12\t1\t")), "proof block count must match the cells");
		final Path forged = PhantomShotSimIndex.publish(output, header, List.of(new Row(key, ACTIONS, MAGIC, 0, 0, 8, 8, SHA, digest(winner))));
		expectIo(() -> PhantomShotSimIndex.open(forged, pin(forged), true).verifyReserveProof(proof), "proof must authorize the actual selected arm");
		final Path wrongCount = PhantomShotSimIndex.publish(output, header,
			List.of(new Row(key(DirectShot.SS, 65), ACTIONS, BASIC, 0, 0, 8, 8, SHA, digest(winner))));
		expectIo(() -> PhantomShotSimIndex.open(wrongCount, pin(wrongCount), true).verifyReserveProof(proof), "proof must authorize the actual stock key");
	}

	private static String line(Object... fields)
	{
		return String.join("\t", java.util.Arrays.stream(fields).map(String::valueOf).toList()) + '\n';
	}

	private static Header supplement(String terminal, int slots, int closed)
	{
		return new Header(PhantomShotSimIndex.SOURCE, PhantomShotSimIndex.STOCK, PhantomShotSimIndex.ARTIFACTS,
			PhantomShotSimIndex.INPUTS, PhantomShotSimIndex.PLAN, PhantomShotSimIndex.COVERAGE, PhantomShotSimIndex.LAUNCH,
			SHA, terminal, PhantomShotSimIndex.START.plusSeconds(2), PhantomShotSimIndex.START.plusSeconds(3), SHA, slots, closed, true);
	}

	private static Key key(DirectShot mode, long count)
	{
		return new Key(10, 20, 2499, 20016, SHA, mode, DirectShot.NONE,
			mode == DirectShot.SS ? 1463 : 0, mode == DirectShot.SS ? 2 : 0, count, 0, 0, 0, new Bands(1, 0));
	}

	private static Row row(Key key, int ordinal, int cell, int paid)
	{
		return new Row(key, ACTIONS, BASIC, ordinal, cell, 8, paid, SHA, SHA);
	}

	private static String pin(Path file) { return file.getFileName().toString().substring(0, 64); }

	private static void check(boolean condition, String label)
	{
		if (!condition) { throw new AssertionError(label); }
	}

	private static void expectIo(Io operation, String label) throws Exception
	{
		try { operation.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError(label);
	}

	@FunctionalInterface
	private interface Io { void run() throws Exception; }
}
