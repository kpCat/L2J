package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.courseModelFingerprint;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.gameCodeFingerprint;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCompatibility057.Review;

/** Preflight the reviewed 056 bridge before changing the GameServer JAR or the boot pin. */
public final class PhantomReserveCompatibility057ReviewChecks
{
	public static void main(String[] args) throws Exception
	{
		switch (args[0])
		{
			case "prepare" -> prepare(Path.of(args[1]).toRealPath(), Path.of(args[2]).toRealPath(), args[3],
				Path.of(args[4]).toRealPath(), Path.of(args[5]).toRealPath());
			case "bridge" -> bridge(Path.of(args[1]).toRealPath(), Path.of(args[2]).toRealPath(), Path.of(args[3]).toRealPath(),
				args[4], Path.of(args[5]).toRealPath(), args[6], Path.of(args[7]).toRealPath());
			default -> throw new IllegalArgumentException("Unknown 057 review check");
		}
	}

	private static void prepare(Path tool, Path corpus, String approved, Path previousReview, Path candidate) throws Exception
	{
		final var plan = PhantomReserveCourse056.readPlan(corpus, approved);
		final var old = PhantomReserveCompatibility057.historical(tool, plan);
		final String previous = PhantomReserveCourse056.read(previousReview, 4096);
		final var pinned = PhantomSimCompatibility052.parseReview(previous);
		check(previousReview.getFileName().toString().equals("reviewed-" + digest(previous) + ".tsv"), "previous review file pin");
		check(pinned.jar().equals(old.sha()) && pinned.code().equals(gameCodeFingerprint(old.core()))
			&& pinned.newModel().equals(courseModelFingerprint(old.core())) && pinned.shot() != null && pinned.reserve() == null,
			"previous reviewed boot and sealed 056 core");
		final var rows = previous.lines().toList();
		System.out.print(line(rows.getFirst()) + line("jar", fileFingerprint(candidate)) + line("code", gameCodeFingerprint(candidate))
			+ line("oldModel", pinned.oldModel()) + line("newModel", courseModelFingerprint(candidate))
			+ line(rows.get(5)) + line(rows.get(6)) + PhantomReserveCompatibility057.review(plan, old, candidate).row());
	}

	private static void bridge(Path dist, Path tool, Path corpus, String approved, Path reviewFile, String pin, Path scratch) throws Exception
	{
		final Path game = dist.resolve("game");
		final var verifier = new PhantomSimCompatibility052(game, dist.resolve("tools/combat-training"),
			dist.resolve("learned/combat-training/adaptive-049-course"), game, game);
		final var review = verifier.verifyReviewFile(reviewFile, pin);
		verifier.verifyStock();
		final Path loaded = PhantomSimCompatibility052.loadedJar(PhantomReserveCompatibility057.class);
		final var follow = new PhantomReserveCourse056.Follow(corpus, approved);
		final var publication = follow.poll(plan ->
		{
			final var historical = PhantomReserveCompatibility057.historical(tool, plan);
			PhantomReserveCompatibility057.verifyBridge(plan, historical, loaded, review.reserve());
		});
		check(publication != null, "verified terminal accepted");
		final var plan = publication.plan();
		final var historical = PhantomReserveCompatibility057.historical(tool, plan);
		final var bridge = review.reserve();
		reject(() -> verifier.verifyReviewFile(reviewFile, "0".repeat(64)), "SIM 052 evidence mismatch");
		reject(() -> PhantomReserveCompatibility057.verifyBridge(plan, historical, loaded, null), "RESERVE_COURSE_REVIEW");
		for (Review invalid : List.of(
			new Review("0".repeat(64), bridge.source(), bridge.artifact(), bridge.core(), bridge.unchanged(), bridge.parity()),
			new Review(bridge.plan(), bridge.source(), "0".repeat(64), bridge.core(), bridge.unchanged(), bridge.parity())
		))
		{
			reject(() -> PhantomReserveCompatibility057.verifyBridge(plan, historical, loaded, invalid), "RESERVE_COURSE_REVIEW");
		}
		final Path counterfeit = Files.createTempDirectory(scratch, "bad-056-review-");
		final Path artifact = counterfeit.resolve("artifacts.tsv");
		final Path reviewPath = counterfeit.resolve("reviewed.tsv");
		try
		{
			final String manifest = PhantomReserveCourse056.read(tool.resolve("artifacts.tsv"), 4096);
			Files.writeString(artifact, manifest.replace(historical.sha(), "0".repeat(64)));
			reject(() -> PhantomReserveCompatibility057.historical(counterfeit, plan), "RESERVE_COURSE_ARTIFACT");
			final String foreign = PhantomReserveCourse056.read(reviewFile, 4096).replace(line("jar", review.jar()), line("jar", "0".repeat(64)));
			Files.writeString(reviewPath, foreign);
			reject(() -> verifier.verifyReviewFile(reviewPath, digest(foreign)), "SIM 052 evidence mismatch");
		}
		finally
		{
			Files.deleteIfExists(artifact);
			Files.deleteIfExists(reviewPath);
			Files.delete(counterfeit);
		}
		System.out.printf("FOLLOW056_REVIEWED plan=%s terminal=%s rows=%d loaded=%s original=%s unchanged=%s%n", approved,
			publication.index().header().terminalProof(), publication.index().rowCount(), review.jar(), historical.sha(), bridge.unchanged());
	}

	@FunctionalInterface
	private interface Check { void run() throws IOException; }

	private static void reject(Check operation, String reason) throws Exception
	{
		try { operation.run(); }
		catch (IOException invalid) { check(reason.equals(invalid.getMessage()), "wrong rejection: " + invalid.getMessage()); return; }
		throw new AssertionError(reason + " accepted");
	}

	private static void check(boolean pass, String evidence)
	{
		if (!pass) { throw new AssertionError(evidence); }
	}
}
