package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.IntStream;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Gear;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Matched;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.ResourceBands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Target;

/** DB-free wire and exact-index contract checks, independent of qualified battle evidence. */
public final class PhantomSimMatchedCourse049Checks
{
	private static final String STOCK = "a".repeat(64);
	private static final String PIN = "b".repeat(64);
	private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
	private static final int COURSE_SIZE = PhantomCombatTrainingRegistry.MAX_CAMPAIGNS;
	private static final List<Skill> ACTIONS = IntStream.range(0, 64)
		.mapToObj(id -> id == 0 ? Skill.basicAttack(5) : new Skill(id, 1, id + 5)).toList();
	private static final ResourceBands HIGH = new ResourceBands(1, 1);

	public static void main(String[] args) throws Exception
	{
		final Path directory = Path.of(args[0]).toRealPath();
		final var rows = new ArrayList<Matched>(COURSE_SIZE * 4);
		for (int i = 0; i < COURSE_SIZE; i++)
		{
			final Scene scene = scene(i);
			for (int hp = 0; hp < 2; hp++)
			{
				for (int mp = 0; mp < 2; mp++) { rows.add(new Matched(scene, new ResourceBands(hp, mp), ACTIONS, 63, 64, PIN)); }
			}
		}
		final long blocks = rows.size() * 64L;
		final var snapshot = course(rows.reversed(), blocks);
		refuses(() -> snapshot.publish(directory, 0), "SIM disk budget");
		final String pin = snapshot.publish(directory, PhantomSimTactics.MAX_BYTES);
		final Path published = directory.resolve(pin + ".matched-sim");
		check(Files.size(published) < rows.size() * 400L, "scene and contender identities should be shared across bands");
		check(course(rows, blocks).publish(directory, 0).equals(pin), "canonical course bytes and immutable reuse");
		final var memory = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
		final long beforeBytes = memory.getCurrentThreadAllocatedBytes();
		final long beforeLoad = System.nanoTime();
		final var read = MatchedSnapshot.open(published, pin, STOCK);
		final long loadNanos = System.nanoTime() - beforeLoad, loadBytes = memory.getCurrentThreadAllocatedBytes() - beforeBytes;
		check(read.version() == 3 && read.committedBlocks() == blocks && read.rows().size() == rows.size(), "full finite course round trip");
		final Scene last = scene(COURSE_SIZE - 1);
		check(read.mayMatch(last.classId(), last.level(), last.gear().itemId(), last.target().npcId(), HIGH, START), "coarse index finds last scene");
		check(!read.mayMatch(last.classId(), last.level(), last.gear().itemId(), last.target().npcId() + 1, HIGH, START), "coarse index rejects unknown target");
		check(read.prefer(last, HIGH, ACTIONS, ACTIONS.getFirst(), START).orElseThrow().equals(ACTIONS.getLast()), "exact index finds last contender");
		check(read.prefer(last, HIGH, ACTIONS.reversed(), ACTIONS.getFirst(), START).isEmpty(), "exact ordered policy check");
		check(read.lookup(last, HIGH, ACTIONS, ACTIONS.getLast(), START).state() == MatchedSnapshot.LookupState.SAME_CHOICE, "same choice is typed");
		check(read.lookup(last, HIGH, ACTIONS, new Skill(2, 2, 7), START).state() == MatchedSnapshot.LookupState.STOCK_CHOICE_ABSENT, "unknown stock rank is typed");
		check(read.prefer(last, HIGH, ACTIONS, ACTIONS.getFirst(), START.plus(Duration.ofDays(7))).isEmpty(), "stale exact preference");
		check(read.prefer(last, HIGH, ACTIONS, new Skill(2, 2, 7), START).isEmpty(), "unknown rank cannot authorize");
		check(read.prefer(new Scene(last.classId(), last.level(), last.levelBand(), last.gear(), last.target(), last.effect(), STOCK),
			HIGH, ACTIONS, ACTIONS.getFirst(), START).isEmpty(), "same coarse key cannot substitute another exact policy");
		check(course(List.of(rows.getLast()), 64).prefer(last, new ResourceBands(0, 1), ACTIONS, ACTIONS.getFirst(), START).isEmpty(),
			"same exact scene cannot substitute another HP/MP band");
		refuses(() -> MatchedSnapshot.open(published, pin, PIN), "foreign stock");
		final byte[] corrupt = Files.readAllBytes(published);
		corrupt[8] = 0;
		final Path damaged = directory.resolve("wrong-source.matched-sim");
		Files.write(damaged, corrupt);
		final String changed = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(corrupt));
		refuses(() -> MatchedSnapshot.open(damaged, changed, STOCK), "non-SIM source with valid external hash");
		if (args.length == 4)
		{
			final String previousSha = args[2];
			final var previous = MatchedSnapshot.open(Path.of(args[1]), previousSha, args[3]);
			check(previous.version() == 2 && previous.publish(directory, 65_536).equals(previousSha), "v2 byte-for-byte re-publication");
		}
		final int lookups = 200_000;
		final long beforeLookup = System.nanoTime();
		int found = 0;
		for (int i = 0; i < lookups; i++)
		{
			final var row = rows.get(i % rows.size());
			if (read.mayMatch(row.scene().classId(), row.scene().level(), row.scene().gear().itemId(), row.scene().target().npcId(), row.bands(), START)
				&& ACTIONS.getLast().equals(read.lookup(row.scene(), row.bands(), ACTIONS, ACTIONS.getFirst(), START).preference())) { found++; }
		}
		final long lookupNanos = System.nanoTime() - beforeLookup;
		check(found == lookups, "max-wire mixed prefix and exact probes lost entries");
		System.out.printf("050 max-wire loadMs=%.3f threadAllocatedBytes=%d lookupCount=%d lookupMeanNanos=%d%n",
			loadNanos / 1e6, loadBytes, lookups, lookupNanos / lookups);
		System.out.printf("049 matched course v3 PASS scenes=%d rows=%d contenders=%d bytes=%d sha=%s%n",
			COURSE_SIZE, rows.size(), ACTIONS.size(), Files.size(published), pin);
	}

	private static Scene scene(int index)
	{
		final var gear = new Gear(2, WeaponType.SWORD, 0, PIN, PIN, 40, 70, 0, 0);
		final var target = new Target(20001 + index, 8, PIN);
		return new Scene(0, 8, 0, gear, target, new Effect(0, 0, Effects.EMPTY, Effects.EMPTY), PIN);
	}

	private static MatchedSnapshot course(List<Matched> rows, long blocks)
	{
		return MatchedSnapshot.course(STOCK, PIN, PIN, PIN, PIN, PIN, START, blocks, rows);
	}

	@FunctionalInterface
	private interface Check { void run() throws IOException; }

	private static void refuses(Check operation, String message) throws IOException
	{
		try { operation.run(); }
		catch (IOException refused) { return; }
		throw new AssertionError(message);
	}

	private static void check(boolean value, String description)
	{
		if (!value) { throw new AssertionError(description); }
	}
}
