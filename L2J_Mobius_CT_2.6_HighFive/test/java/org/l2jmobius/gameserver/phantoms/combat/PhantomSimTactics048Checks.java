package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Arm;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.DomainCutoff;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Gear;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Header;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Metric;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Preference;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.ResourceBands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Target;

/** Format and compatibility checks. The operator gate independently exercises real stock and proof replay. */
public final class PhantomSimTactics048Checks
{
	private static final String STOCK = "a".repeat(64);
	private static final String PIN = "b".repeat(64);
	private static final String DIGEST = "c".repeat(64);
	private static final UUID ID = new UUID(0, 1);

	public static void main(String[] args) throws Exception
	{
		final Path directory = Path.of(args[0]).toRealPath();
		final var target = new Target(20001, 8, DIGEST);
		final var gear = new Gear(2, WeaponType.SWORD, 0, DIGEST, DIGEST, 40, 70, 0, 0);
		final var effect = new Effect(0, 0, Effects.EMPTY, Effects.EMPTY);
		final var scene = new Scene(0, 8, 0, gear, target, effect, DIGEST);
		final var wholeOnly = new Scene(0, 8, 0, gear, new Target(20003, 8, DIGEST), effect, DIGEST);
		final var opener = new Skill(3, 1, 9);
		final var band = new ResourceBands(1, 1);
		final var sparse = new ResourceBands(0, 0);
		final var baseline = new Arm(Outcome.LIMIT, 30000, 60, 50, 20, 0, 0, 0, 0);
		final var candidate = new Arm(Outcome.KILL, 26000, 70, 40, 0, 0, 0, 0, 3);
		final var noAction = new Arm(Outcome.RETREAT, 0, 20, 0, 80, 0, 0, 0, -1);
		final var header = new Header(STOCK, PIN, DIGEST, cutoff("GRADED", 32), cutoff("LINKED", 0));
		final var builder = new PhantomSimTactics.Builder();
		for (int i = 0; i < 23; i++) { builder.add(scene, opener, band, baseline, candidate); }
		builder.add(scene, opener, sparse, baseline, noAction);
		for (int i = 0; i < 8; i++) { builder.add(wholeOnly, opener, new ResourceBands(i % 2, i / 2 % 2), baseline, candidate); }
		refuses(() -> builder.publish(directory, header, 32), "must honor storage budget");
		final var published = builder.publish(directory, header, PhantomSimTactics.MAX_BYTES);
		final var again = builder.publish(directory, header, 0);
		check(again.reused() && published.sha256().equals(again.sha256()), "immutable generation reuse");
		final var reopened = PhantomSimTactics.open(published.path(), published.sha256(), STOCK);
		check(reopened.header().equals(header), "lineage must round trip exactly");
		final var result = reopened.query(scene, opener, band);
		check(result.status() == Status.QUALIFIED && result.preference() == Preference.CANDIDATE, "paired modeled wins");
		check(result.band().pairs() == 23 && result.wholeScene().pairs() == 24 && result.band().executions() == 23, "separate exact and scene sample coverage");
		check(result.band().candidateOutcomes().get(Outcome.KILL.ordinal()) == 23 && result.band().baselineOutcomes().get(Outcome.KILL.ordinal()) == 0, "use paired outcomes");
		check(result.band().delta(Metric.TIME_MILLIS).sum() == -92000, "signed time delta");
		check(reopened.query(scene, opener, sparse).status() == Status.INSUFFICIENT && reopened.query(scene, opener, sparse).band().noAction() == 1, "do not turn no action into execution or transfer the larger band");
		final var observedScene = reopened.queryScene(wholeOnly, opener);
		check(observedScene.status() == Status.QUALIFIED && observedScene.band() == null && observedScene.wholeScene().pairs() == 8,
			"a separately requested whole-scene comparison may qualify on its observed starting resources");
		check(reopened.query(wholeOnly, opener, band).status() == Status.INSUFFICIENT
			&& reopened.queryScene(wholeOnly, new Skill(3, 2, 9)).status() == Status.MISMATCH,
			"whole-scene evidence must not qualify a sparse band or an incompatible rank");
		check(reopened.query(scene, new Skill(3, 2, 9), band).status() == Status.MISMATCH, "rank mismatch");
		check(reopened.query(new Scene(0, 8, 0, new Gear(3, WeaponType.SWORD, 0, DIGEST, DIGEST, 40, 70, 0, 0), target, effect, DIGEST), opener, band).status() == Status.MISMATCH, "equipment mismatch");
		check(reopened.query(new Scene(0, 8, 0, gear, new Target(20002, 8, DIGEST), effect, DIGEST), opener, band).status() == Status.MISMATCH, "target mismatch");
		check(reopened.query(new Scene(0, 8, 0, gear, target, new Effect(1204, 1, Effects.EMPTY, Effects.EMPTY), DIGEST), opener, band).status() == Status.MISMATCH, "effect mismatch");
		refuses(() -> PhantomSimTactics.open(published.path(), published.sha256(), PIN), "stock mismatch");
		final byte[] tampered = Files.readAllBytes(published.path());
		tampered[16] ^= 1;
		final Path corrupt = directory.resolve("test-corrupt-048.sim");
		Files.write(corrupt, tampered);
		refuses(() -> PhantomSimTactics.open(corrupt, published.sha256(), STOCK), "tamper refusal");
		final byte[] nativeSource = Files.readAllBytes(published.path());
		nativeSource[8] = 0;
		final var sha = MessageDigest.getInstance("SHA-256");
		final int cutoff = nativeSource.length - 32;
		System.arraycopy(sha.digest(Arrays.copyOf(nativeSource, cutoff)), 0, nativeSource, cutoff, 32);
		Files.write(corrupt, nativeSource);
		final String knownWrongSource = HexFormat.of().formatHex(sha.digest(nativeSource));
		refuses(() -> PhantomSimTactics.open(corrupt, knownWrongSource, STOCK), "non-SIM source refusal with correct hash");
		final var otherHeader = new Header(STOCK, PIN, STOCK, header.graded(), header.linked());
		refuses(() -> builder.publish(directory, otherHeader, PhantomSimTactics.MAX_BYTES, _ -> { throw new IOException("probe failure"); }),
			"publication must reject failed independent validation");
		try (var files = Files.list(directory))
		{
			check(files.filter(path -> !path.equals(corrupt)).toList().equals(java.util.List.of(published.path())), "preserve verified generation without staging leftovers");
		}
		System.out.println("SIM tactics checks passed");
	}

	private static DomainCutoff cutoff(String domain, long pairs)
	{
		return new DomainCutoff(domain, DIGEST, domain.equals("GRADED") ? ID : new UUID(0, 2), PIN, ID,
			DIGEST, DIGEST, pairs == 0 ? 0 : 1, pairs / 32, pairs, pairs);
	}

	private static void check(boolean valid, String message)
	{
		if (!valid) { throw new AssertionError(message); }
	}

	private static void refuses(IoCheck check, String message) throws IOException
	{
		try { check.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError(message);
	}

	@FunctionalInterface
	private interface IoCheck { void run() throws IOException; }
}
