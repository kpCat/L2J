package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Uses a saved stock witness and isolated producer documents. No trainer processes or databases. */
public final class PhantomSimPublication050Checks
{
	private static final String PLAN = "a".repeat(64), INPUT = "b".repeat(64), ARTIFACT = "c".repeat(64);
	private static final String CUTOFF = "d".repeat(64), PROOF = "e".repeat(64);
	private static final long MINUTE = TimeUnit.MINUTES.toNanos(1);

	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]).toRealPath();
		check(Files.isRegularFile(root.resolve(".codex-owned.json")), "owned scratch required");
		if (args[1].equals("producer"))
		{
			verifyProducer(root, Path.of(args[2]), Path.of(args[3]), args[4], args[5]);
			return;
		}
		if (args[1].equals("cold"))
		{
			verifyColdNativeFollow(root, args[2], args[3], args[4], args[5], args[6], Long.parseLong(args[7]));
			return;
		}
		if (args[1].equals("staging052"))
		{
			final Path export = Path.of(args[2]).toRealPath();
			final var policy = PhantomSimPublicationFollow.Policy.parse(args[3], args[4]);
			final Path v2 = Files.createTempDirectory(root, "052-").resolve("combat-v2");
			Files.createDirectory(v2);
			final Path saved = v2.resolve("sim049-last-good-" + policy.plan() + ".tsv");
			try (var watcher = v2.getFileSystem().newWatchService())
			{
				v2.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
				var follow = new PhantomSimPublicationFollow(policy, Path.of(args[5]), export, saved);
				check(follow.refresh(MINUTE, policy.started()) != null && Files.isRegularFile(saved), "verified descriptor not written");
				var events = watcher.poll(5, TimeUnit.SECONDS);
				check(events != null && events.pollEvents().stream().allMatch(event -> event.context().equals(saved.getFileName())),
					"an interrupted write can leave a foreign staging file in strict V2");
			}
			System.out.println("052 FOLLOW staging outside strict V2: PASS");
			return;
		}
		final Path witness = Path.of(args[1]).toRealPath();
		final Path datapack = Path.of(args[3]).toRealPath();
		check(witness.startsWith(root) && datapack.startsWith(root), "isolated stock and witness required");
		final String hash = witness.getFileName().toString().substring(0, 64), stock = args[2];
		final Path lane = Files.createTempDirectory(root, "handoff-");
		final Path export = Files.createDirectory(lane.resolve("export"));
		final Path status = lane.resolve("trainer-status.json"), saved = lane.resolve("last-good.tsv");
		Files.copy(witness, export.resolve(witness.getFileName()));
		final var v2 = MatchedSnapshot.open(witness, hash, stock);
		final Instant started = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(20);
		final var snapshot = MatchedSnapshot.course(stock, INPUT, ARTIFACT, CUTOFF, PLAN, PROOF, started, 192, v2.rows());
		final String sha = snapshot.publish(export, PhantomSimTactics.MAX_BYTES);
		final var policy = PhantomSimPublicationFollow.Policy.parse(config(started), stock);
		final String terminal = terminal(sha, stock, started, v2.rows().size());
		StockCombatTrainingCapture.start(datapack);
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final String fixed = "ADVISE:" + hash + ":" + stock;
		final var follow = new PhantomSimPublicationFollow(policy, status, export, saved);
		final var advisor = new PhantomNativeCombatAdvisor(null, "OFF", export, fixed, catalog, follow);
		long tick = MINUTE;
		advisor.refresh(tick);
		final var bootstrap = advisor.matched(Instant.now());
		check(bootstrap != null && bootstrap.snapshot().version() == 2, "v2 bootstrap");
		Files.writeString(export.resolve(PROOF + ".matched-sim"), "bad data at the declared digest path");
		for (String invalid : List.of(terminal.replace("COURSE_COMPLETE", "COURSE_DEADLINE"),
			terminal.replace("\"pending\":false", "\"pending\":true"), terminal.replace("\"schema\":1", "\"schema\":1,\"schema\":1"),
			terminal.replace("\"COMPLETE\"", "\"RUNNING\""), terminal.replace("\"schema\":1", "\"schema\":\"1\""),
			terminal.replace("\"schema\":1", "\"sch\\u0065ma\":1"),
			terminal.replace(INPUT, PROOF), terminal.replace(ARTIFACT, INPUT), terminal.replace(PLAN, ARTIFACT),
			terminal.replace(stock, PROOF), terminal.replace(CUTOFF, PROOF), terminal.replace(PROOF, CUTOFF),
			terminal.replace(sha, "../" + sha), terminal.replace(sha, hash), terminal.replace(sha, PROOF), terminal.replace(sha, INPUT),
			terminal.replace("\"fixtureCursor\":1", "\"fixtureCursor\":0"), terminal.replace("\"pairedBlocks\":192", "\"pairedBlocks\":200"),
			terminal.replace("\"qualifiedExactBands\":" + v2.rows().size(), "\"qualifiedExactBands\":0"),
			terminal.replace("\"qualifiedExactBands\":" + v2.rows().size(), "\"qualifiedExactBands\":1"),
			terminal.substring(0, 70), " ".repeat(65_537) + terminal))
		{
			Files.writeString(status, invalid);
			advisor.refresh(tick += MINUTE);
			check(advisor.matched(Instant.now()) == bootstrap && Files.notExists(saved), "invalid status displaced bootstrap");
		}
		Files.writeString(status, terminal);
		final long switchTick = tick += MINUTE;
		check(advisor.dispatchMatched(bootstrap, () ->
		{
			advisor.refresh(switchTick);
			check(advisor.matched(Instant.now()) == bootstrap, "checkpoint swapped generation inside an admitted native invocation");
			return true;
		}, false), "current publication refused dispatch");
		advisor.refresh(++tick);
		final var accepted = advisor.matched(Instant.now());
		check(accepted != null && accepted != bootstrap && accepted.snapshot().version() == 3, "same advisor must adopt v3");
		check(!advisor.dispatchMatched(bootstrap, () -> { throw new AssertionError("stale callback was invoked"); }, false)
			&& advisor.matchedFence(accepted, Instant.now()) == null, "old generation must fail the dispatch fence");
		final long opens = follow.opens();
		advisor.refresh(tick += MINUTE);
		check(advisor.matched(Instant.now()) == accepted && follow.opens() == opens, "unchanged publication rebuilt");
		final var older = MatchedSnapshot.course(stock, INPUT, ARTIFACT, CUTOFF, PLAN, PROOF, started.minusSeconds(1), 192, v2.rows());
		Files.writeString(status, terminal(older.publish(export, PhantomSimTactics.MAX_BYTES), stock, started.minusSeconds(1), v2.rows().size()));
		advisor.refresh(tick += MINUTE);
		check(advisor.matched(Instant.now()) == accepted, "rollback lost last-good");
		final var fork = MatchedSnapshot.course(stock, INPUT, ARTIFACT, CUTOFF, PLAN, INPUT, started, 192, v2.rows());
		Files.writeString(status, terminal(fork.publish(export, PhantomSimTactics.MAX_BYTES), stock, started, v2.rows().size()).replace(PROOF, INPUT));
		advisor.refresh(tick += MINUTE);
		check(advisor.matched(Instant.now()) == accepted && follow.state().equals("ROLLBACK") && follow.opens() == opens,
			"a changed pointer for an accepted course must be refused without reopening");
		Files.delete(status);
		final var cold = new PhantomNativeCombatAdvisor(null, "OFF", export, fixed, catalog,
			new PhantomSimPublicationFollow(policy, status, export, saved));
		cold.refresh(MINUTE);
		check(cold.matched(Instant.now()).snapshot().version() == 3, "restart did not reverify durable last-good");
		final var early = new PhantomSimPublicationFollow(policy, status, export, saved);
		check(early.refresh(MINUTE, started.minusSeconds(1)) == null && early.recovered() && early.state().equals("FUTURE_START"),
			"cold acceptance proof bypassed future-start guard");
		check(early.refresh(2 * MINUTE, started) != null && early.opens() == 1, "clock recovery reopened an accepted immutable snapshot");
		final var unavailable = new PhantomSimPublicationFollow(policy, status, export, lane.resolve("unavailable.tsv"));
		for (int i = 1; i <= 8; i++)
		{
			Files.writeString(status, terminal.replace(sha, INPUT).replace("\"schema\":1", "\"schema\":1,\"elapsedMillis\":" + i));
			check(unavailable.refresh(5 * i * MINUTE, Instant.now()) == null, "missing export became active");
		}
		check(unavailable.opens() == 3, "irrelevant status changes reset bounded transient retries");
		final var corrupt = new PhantomSimPublicationFollow(policy, status, export, lane.resolve("corrupt.tsv"));
		Files.writeString(status, terminal.replace(sha, PROOF));
		check(corrupt.refresh(MINUTE, Instant.now()) == null && corrupt.refresh(11 * MINUTE, Instant.now()) == null && corrupt.opens() == 1,
			"deterministically corrupt export retried");
		final var ageCheck = new PhantomSimPublicationFollow(policy, status, export, lane.resolve("age.tsv"));
		Files.writeString(status, terminal);
		check(ageCheck.refresh(MINUTE, started.minusSeconds(1)) == null && ageCheck.state().equals("FUTURE_START"), "future snapshot became active");
		check(ageCheck.refresh(6 * MINUTE, started.plus(7, ChronoUnit.DAYS)) == null && ageCheck.state().equals("AGE_EXPIRED"), "expired snapshot became active");
		final var active = MatchedSnapshot.open(export.resolve(sha + ".matched-sim"), sha, stock);
		final var row = active.rows().getFirst();
		final var preferred = row.actions().get(row.preferred());
		final var other = row.actions().stream().filter(action -> !action.equals(preferred)).findFirst().orElseThrow();
		check(active.lookup(row.scene(), row.bands(), row.actions(), preferred, started).state() == MatchedSnapshot.LookupState.SAME_CHOICE, "same choice classified as preference");
		check(active.lookup(row.scene(), row.bands(), row.actions().reversed(), other, started).state() == MatchedSnapshot.LookupState.ACTION_POLICY_MISMATCH,
			"action policy mismatch classified as hit");
		check(Objects.equals(active.lookup(row.scene(), row.bands(), row.actions(), other, started).preference(), preferred), "exact preference lost");
		System.out.println("050 same advisor v2->v3, invalid metadata, generation fence and cold recovery: PASS");
	}

	private static void verifyColdNativeFollow(Path root, String catalog, String configured, String stock,
		String expectedSha, String lineage, long receipts) throws Exception
	{
		final Path lane = root.resolve("combat-v2").toRealPath();
		final Path export = root.resolve("export").toRealPath();
		check(lane.equals(root.resolve("combat-v2")) && export.equals(root.resolve("export")), "isolated store and export required");
		final var policy = PhantomSimPublicationFollow.Policy.parse(configured, stock);
		final Path descriptor = lane.resolve("sim049-last-good-" + policy.plan() + ".tsv");
		final long size = Files.size(descriptor);
		check(size > 0 && size <= 4096, "durable FOLLOW descriptor required");
		final String original = Files.readString(descriptor);
		try (var store = PhantomCombatKnowledgeStore.openNative(lane, catalog))
		{
			check(store.nativeLineage().toString().equals(lineage) && store.metrics().receipts() == receipts,
				"cold V2 lost existing lineage or receipts");
			final var follower = new PhantomSimPublicationFollow(policy, root.resolve("missing-trainer-status.json"), export, descriptor);
			final var recovered = follower.refresh(MINUTE, Instant.now());
			check(recovered != null && recovered.sha().equals(expectedSha) && recovered.snapshot().version() == 3 && follower.recovered(),
				"cold V2 did not reverify durable FOLLOW");
		}
		check(Files.readString(descriptor).equals(original), "recovery rewrote the durable FOLLOW descriptor");
		final Path foreign = lane.resolve(descriptor.getFileName() + ".foreign");
		Files.createFile(foreign);
		try (var store = PhantomCombatKnowledgeStore.openNative(lane, catalog))
		{
			throw new AssertionError("foreign file admitted to native V2");
		}
		catch (IOException expected)
		{
			check(expected.getMessage().contains(foreign.getFileName().toString()), "V2 refused for a different reason");
		}
		finally
		{
			Files.delete(foreign);
		}
		System.out.printf("051 cold V2 FOLLOW PASS lineage=%s receipts=%d sha=%s%n", lineage, receipts, expectedSha);
	}

	private static void verifyProducer(Path root, Path status, Path publication, String configured, String stock) throws Exception
	{
		check(status.toRealPath().startsWith(root) && publication.toRealPath().startsWith(root), "producer snapshot must be copied to scratch");
		final Path lane = Files.createTempDirectory(root, "producer-");
		final var follower = new PhantomSimPublicationFollow(PhantomSimPublicationFollow.Policy.parse(configured, stock), status,
			publication.getParent(), lane.resolve("last-good.tsv"));
		final var verified = follower.refresh(MINUTE, Instant.now());
		check(verified != null, "real producer publication refused: " + follower.state());
		final var snapshot = verified.snapshot();
		System.out.printf("050 read-only producer copy PASS sha=%s plan=%s checkpoint=%s cutoff=%s started=%s rows=%d blocks=%d opens=%d%n",
			verified.sha(), snapshot.plan(), snapshot.checkpoint(), snapshot.legacyCutoff(), snapshot.started(), snapshot.rows().size(),
			snapshot.committedBlocks(), follower.opens());
	}

	public record NativeFixture(String configuration, Path status, String body)
	{
		public void switchGeneration() throws Exception
		{
			final Path pending = Files.createTempFile(status.getParent(), "test-status-", ".writing");
			Files.writeString(pending, body);
			Files.move(pending, status, StandardCopyOption.ATOMIC_MOVE);
			PhantomCombatExperience.active().nativeAdvisor().refresh(System.nanoTime() + MINUTE);
		}
	}

	/** Wire fixture for the controlled 049 native replay only. */
	public static NativeFixture prepareNativeFixture(Path dist, Path export, String hash, String stock) throws Exception
	{
		final var bootstrap = MatchedSnapshot.open(export.resolve(hash + ".matched-sim"), hash, stock);
		final Instant start = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(20);
		final String sha = MatchedSnapshot.course(stock, INPUT, ARTIFACT, CUTOFF, PLAN, PROOF, start, 192, bootstrap.rows())
			.publish(export, PhantomSimTactics.MAX_BYTES);
		final Path status = Files.createDirectories(dist.resolve("tools/combat-training")).resolve("trainer-status.json");
		check(Files.notExists(status), "native fixture needs a fresh producer path");
		return new NativeFixture(config(start), status, terminal(sha, stock, start, bootstrap.rows().size()));
	}

	private static String config(Instant start)
	{
		return String.join(",", "FOLLOW", PLAN, INPUT, ARTIFACT, start.toString());
	}

	private static String terminal(String sha, String stock, Instant start, int bands)
	{
		return """
			{"schema":1,"source":"SIMULATED","state":"COMPLETE","reason":"COURSE_COMPLETE","pending":false,
			"inputFingerprint":"%s","artifactFingerprint":"%s",
			"fullCourse":{"version":"combat-trainer/full-course/049/1","plan":"%s","cutoff":"%s","terminal":"COURSE_COMPLETE",
			"fixtureCount":1,"fixtureCursor":1,"notProjectedFixtures":0,"startedUtc":"%s","gradedPairedBlocks":192,"inheritedPairedBlocks":0,
			"linkedPairedBlocks":64,"pairedBlocks":256},
			"adaptiveExport":{"version":3,"source":"SIMULATED","plan":"%s","stock":"%s","checkpoint":"%s",
			"sha256":"%s","qualifiedExactBands":%d,"pairedBlocks":192}}
			""".formatted(INPUT, ARTIFACT, PLAN, CUTOFF, start, PLAN, stock, PROOF, sha, bands);
	}

	private static void check(boolean value, String description)
	{
		if (!value) { throw new AssertionError(description); }
	}
}
