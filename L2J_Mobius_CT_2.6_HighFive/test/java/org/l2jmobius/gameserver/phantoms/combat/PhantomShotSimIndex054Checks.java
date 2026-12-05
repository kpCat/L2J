package org.l2jmobius.gameserver.phantoms.combat;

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

public final class PhantomShotSimIndex054Checks
{
	private static final String SHA = "1".repeat(64);
	private static final Skill BASIC = Skill.basicAttack(1);
	private static final Skill MAGIC = new Skill(1177, 1, 2);
	private static final List<Skill> ACTIONS = List.of(BASIC, MAGIC);

	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]).toRealPath();
		check(Files.isRegularFile(root.resolve(".codex-owned.json")), "owned scratch required");
		final Path output = Files.createTempDirectory(root, "codec054-");
		try
		{
			coldRoundTrip(output);
			conflictAndBounds(output);
		}
		finally
		{
			try (var paths = Files.list(output))
			{
				for (Path file : paths.toList()) { Files.delete(file); }
			}
			Files.delete(output);
		}
		System.out.println("PhantomShotSimIndex054Checks PASS");
	}

	private static Header header(String terminal)
	{
		return new Header(PhantomShotSimIndex.SOURCE, PhantomShotSimIndex.STOCK, PhantomShotSimIndex.ARTIFACTS,
			PhantomShotSimIndex.INPUTS, PhantomShotSimIndex.PLAN, PhantomShotSimIndex.COVERAGE, PhantomShotSimIndex.LAUNCH,
			SHA, terminal, PhantomShotSimIndex.START, PhantomShotSimIndex.START.plusSeconds(1), SHA, PhantomShotSimIndex.SLOTS,
			terminal.equals("COURSE_COMPLETE") ? PhantomShotSimIndex.SLOTS : 2);
	}

	private static Key key(String mechanics, long soul)
	{
		return new Key(10, 20, 2499, 20016, mechanics, DirectShot.SS, DirectShot.BSS, 1463, 2, soul, 3948, 1, 4, new Bands(1, 0));
	}

	private static Row row(Key key, Skill preferred, int ordinal)
	{
		return new Row(key, ACTIONS, preferred, ordinal, 1, 16, 2, SHA, SHA);
	}

	private static void coldRoundTrip(Path output) throws Exception
	{
		final Key key = key(SHA, 8);
		final Header expected = header("COURSE_COMPLETE");
		final Path file = PhantomShotSimIndex.publish(output, expected, List.of(row(key, MAGIC, 0)));
		final String pin = file.getFileName().toString().substring(0, 64);
		final var index = PhantomShotSimIndex.open(file, pin);
		check(index.header().equals(expected) && index.rowCount() == 1, "sealed source provenance");
		check(index.lookup(key, ACTIONS).row().preferred().equals(MAGIC), "exact mixed preference");
		check(index.lookup(key, List.of(BASIC, new Skill(1177, 2, 2))).state() == State.POLICY_MISMATCH, "exact rank required");
		check(index.lookup(key("2".repeat(64), 8), ACTIONS).state() == State.CONTEXT_MISS, "mechanical context required");
		check(!index.prefix(10, 21, 2499, 20016, key.bands()), "exact level prefix");
		check(PhantomShotSimIndex.publish(output, expected, List.of(row(key, MAGIC, 0))).equals(file), "immutable re-export");
		expectIo(() -> PhantomShotSimIndex.open(file, "2".repeat(64)), "foreign index hash");
		final byte[] corrupt = Files.readAllBytes(file);
		corrupt[corrupt.length - 1] ^= 1;
		Files.write(file, corrupt);
		expectIo(() -> PhantomShotSimIndex.open(file, pin), "corrupt index rejected");
	}

	private static void conflictAndBounds(Path output) throws Exception
	{
		final Key key = key(SHA, 8);
		final Header cutoff = header("COURSE_BLOCK_CAP");
		final Path file = PhantomShotSimIndex.publish(output, cutoff, List.of(row(key, MAGIC, 0), row(key, BASIC, 1)));
		final var index = PhantomShotSimIndex.open(file, file.getFileName().toString().substring(0, 64));
		check(index.lookup(key, ACTIONS).state() == State.CONFLICT, "conflicting rows refuse without pooling");
		check(index.lookup(key(SHA, 9), ACTIONS).state() == State.CONTEXT_MISS, "excess raw stock differs");
		expectIo(() -> PhantomShotSimIndex.publish(output, cutoff, List.of(row(key, MAGIC, 2))), "cutoff frontier rejected");
		check(PhantomShotSimIndex.bands(18, 100, 2, 100).equals(new Bands(0, 0)), "sample floors included");
		check(PhantomShotSimIndex.bands(50, 100, 50, 100).equals(new Bands(1, 1)), "split belongs to high bucket");
		check(PhantomShotSimIndex.bands(100, 100, 2, 100) == null && PhantomShotSimIndex.bands(80, 100, 0, 100) == null,
			"unsampled maximum HP and depleted MP excluded");
		check(PhantomShotSimIndex.bands(80, 100, 0, 0).equals(new Bands(1, 0)), "zero max MP has one cell");
	}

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
