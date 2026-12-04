package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Block;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.Refusal;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** DB-free checks at the pure compute and native telemetry boundaries. */
public final class PhantomCombatTraining049Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 3)
		{
			checkPublished(Path.of(args[0]), args[1], args[2]);
			return;
		}
		final var requests = IntStream.range(0, 32).boxed().toList();
		try (var workers = new PhantomCombatTrainingWorkers(4))
		{
			final var serial = workers.compute(requests, 1, index -> index * index);
			final var parallel = workers.compute(requests, 4, index -> index * index);
			check(serial.equals(parallel), "compute must preserve request order");
			try
			{
				workers.compute(requests, 4, index ->
				{
					if (index == 18) { throw new IllegalStateException("trial-fault"); }
					return index;
				});
				throw new AssertionError("fault returned a partial batch");
			}
			catch (IOException expected) { check(expected.getCause() instanceof IllegalStateException, "worker cause"); }
			check(workers.compute(requests, 4, index -> index).equals(requests), "same request list must be retryable");
		}
		final var advisor = new PhantomNativeCombatAdvisor(null, "SHADOW");
		for (var reason : List.of(Refusal.AUTO_SHOTS, Refusal.TARGET_EFFECTS, Refusal.OTHER_ATTACKER))
		{ advisor.refuse(reason); }
		final String status = advisor.status(System.nanoTime());
		check(status.contains("\"risk\":3") && status.contains("\"AUTO_SHOTS\":1")
			&& status.contains("\"TARGET_EFFECTS\":1") && status.contains("\"OTHER_ATTACKER\":1"), "typed risk counters");
		checkStopping();
		if (args.length == 1) { checkStock(Path.of(args[0]).toRealPath()); }
		System.out.println("049 ordered compute, failure/retry, terminal bounds and native refusal counters: PASS");
	}

	private static void checkPublished(Path file, String hash, String stock) throws IOException
	{
		final var snapshot = PhantomSimTactics.MatchedSnapshot.open(file, hash, stock);
		check(!snapshot.rows().isEmpty() && snapshot.source() == PhantomCombatKnowledge.Source.SIMULATED, "real SIM export witness");
		for (var row : snapshot.rows())
		{
			final var chosen = row.actions().get(row.preferred());
			final var alternative = row.actions().stream().filter(action -> !action.equals(chosen)).findFirst().orElseThrow();
			final Instant now = snapshot.started().plusSeconds(1);
			check(snapshot.prefer(row.scene(), row.bands(), row.actions(), alternative, now).orElseThrow().equals(chosen), "real matched preference");
			check(snapshot.prefer(row.scene(), row.bands(), row.actions(), chosen, now).isEmpty(), "same choice");
			check(snapshot.prefer(row.scene(), row.bands(), row.actions().reversed(), alternative, now).isEmpty(), "policy mismatch");
			check(snapshot.prefer(row.scene(), row.bands(), row.actions(), alternative, now.plus(Duration.ofDays(8))).isEmpty(), "stale evidence");
			final var scene = row.scene();
			final var target = new PhantomSimTactics.Target(scene.target().npcId() + 1, scene.target().level(), scene.target().combatStats());
			final var wrong = new PhantomSimTactics.Scene(scene.profile(), scene.classId(), scene.level(), scene.levelBand(),
				scene.gear(), target, scene.effect(), scene.policyEnvelope());
			check(snapshot.prefer(wrong, row.bands(), row.actions(), alternative, now).isEmpty(), "target mismatch");
			System.out.printf("049 cold matched witness class=%d level=%d gear=%d target=%d hp=%d mp=%d blocks=%d preferred=%d:%d%n",
				scene.classId(), scene.level(), scene.gear().itemId(), scene.target().npcId(), row.bands().hp(), row.bands().mp(),
				row.blocks(), chosen.id(), chosen.rank());
		}
	}

	private static void checkStopping()
	{
		final String tag = "a".repeat(64);
		final var kill = new Arm(Outcome.KILL, 1, 1000, 100, 0, 0, 0, tag);
		final var loss = new Arm(Outcome.DEATH, 0, 1000, 0, 0, 100, 0, tag);
		final var normal = new Arm(Outcome.KILL, 0, 1000, 100, 0, 0, 0, tag);
		final int[] actions = { 0, 1 };
		final var straight = IntStream.range(0, 16).mapToObj(i -> new Block(i, i, 100, 0, loss, List.of(loss, kill))).toList();
		check(CombatTrainingAdaptive.decide(straight.subList(0, 8), actions).status() == Status.RUNNING, "correct for repeated looks");
		check(CombatTrainingAdaptive.decide(straight, actions).preferred() == 1, "credible survival advantage");
		final var same = IntStream.range(0, 64).mapToObj(i -> new Block(i, i, 100, 0, normal, List.of(normal, kill))).toList();
		check(CombatTrainingAdaptive.decide(same, actions).status() == Status.EQUIVALENT, "practical equivalence");
		final var mixed = IntStream.range(0, 64)
			.mapToObj(i -> new Block(i, i, 100, 0, loss, List.of(i % 2 == 0 ? loss : normal, kill))).toList();
		final var alternating = new Arm(Outcome.DEATH, 1, 1000, 0, 0, 100, 0, tag);
		final var tied = IntStream.range(0, 64)
			.mapToObj(i -> new Block(i, i, 100, 0, loss, i % 2 == 0 ? List.of(loss, kill) : List.of(normal, alternating))).toList();
		check(CombatTrainingAdaptive.decide(mixed, actions).status() == Status.PREFERRED, "adverse paired outcomes are informative");
		check(CombatTrainingAdaptive.decide(tied, actions).status() == Status.BUDGET_INCONCLUSIVE, "uncertain at cap");
		final Instant start = Instant.parse("2026-12-04T00:00:00Z");
		final Instant end = start.plus(Duration.ofHours(48));
		check(CombatTrainingAdaptive.withinDeadline(Clock.fixed(end.minusSeconds(1), ZoneOffset.UTC), start, end), "in budget");
		check(!CombatTrainingAdaptive.withinDeadline(Clock.fixed(end, ZoneOffset.UTC), start, end), "restart cannot extend deadline");
	}

	private static void checkStock(Path scratch) throws Exception
	{
		final Path stock = Path.of(".").toRealPath();
		StockCombatTrainingCapture.start(stock);
		try (var workers = new PhantomCombatTrainingWorkers(4))
		{
			final long captureStart = System.nanoTime();
			final var curriculum = new CombatTrainingCurriculum(stock);
			CombatTrainingAdaptive.Candidate selected = null;
			for (int i = 0; i < 60; i++)
			{
				final var attempt = curriculum.attempt(CombatTrainingCurriculum.Domain.GRADED, i);
				if (attempt.fixture() != null && attempt.fixture().solo().buff() == null
					&& !attempt.fixture().solo().skills().isEmpty() && attempt.fixture().solo().skills().size() < CombatTrainingAdaptive.MAX_ACTIONS)
				{
					selected = new CombatTrainingAdaptive.Candidate(new CombatTrainingAdaptive.FixtureId(0, i, attempt.recipe().fingerprint()), attempt.fixture().solo());
					break;
				}
			}
			check(selected != null, "actual stock fixture");
			final var candidate = selected;
			final long capture = System.nanoTime() - captureStart;
			final var cell = new CombatTrainingAdaptive.Cell(candidate, new PhantomSimTactics.ResourceBands(1, 1));
			final String pin = "b".repeat(64);
			final long disk = 256L * 1024 * 1024;
			CombatTrainingAdaptive.calculate(workers, 4, 0, 0, 32, cell, pin);
			final var serial = new java.util.ArrayList<Block>();
			final var parallel = new java.util.ArrayList<Block>();
			long serialNanos = 0, parallelNanos = 0;
			for (int i = 0; i < 4; i++)
			{
				long start = System.nanoTime();
				serial.addAll(CombatTrainingAdaptive.calculate(workers, 1, i, 0, 32, cell, pin));
				serialNanos += System.nanoTime() - start;
				start = System.nanoTime();
				parallel.addAll(CombatTrainingAdaptive.calculate(workers, 4, i, 0, 32, cell, pin));
				parallelNanos += System.nanoTime() - start;
			}
			check(serial.equals(parallel), "ordered stock outcomes and receipt proof bytes must match");
			final Path corpus = Files.createTempDirectory(scratch, "stock-049-check-");
			final Clock clock = Clock.fixed(Instant.parse("2026-12-04T00:00:00Z"), ZoneOffset.UTC);
			final var adaptive = CombatTrainingAdaptive.open(corpus, stock, pin, 128, disk, clock, true, () -> List.of(candidate), _ -> candidate);
			check("STOP_REQUESTED".equals(adaptive.run(workers, () -> 4, count -> adaptive.pairs() >= 32 ? "STOP_REQUESTED" : null, () -> { })),
				"stop is bounded and retains the frozen plan");
			final var reopened = CombatTrainingAdaptive.open(corpus, stock, pin, 256, disk, clock, false, List::of, _ -> candidate);
			check(reopened.pairs() == adaptive.pairs(), "same checkpoint after a new runner");
			check(reopened.status(true).get("pairLimit").equals(128), "restart cannot enlarge the global cap");
			try
			{
				CombatTrainingAdaptive.open(corpus, stock, "c".repeat(64), 128, disk, clock, false, List::of, _ -> candidate);
				throw new AssertionError("foreign corpus pin accepted");
			}
			catch (IOException expected) { check(expected.getMessage().equals("ADAPTIVE_PLAN_PIN"), "foreign plan rejected"); }
			final long resumeStart = System.nanoTime();
			final String terminal = reopened.run(workers, () -> 4, _ -> null, () -> { });
			check(List.of("CURRICULUM_COMPLETE", "ADAPTIVE_PAIR_CAP").contains(terminal), "terminal finish");
			final long before = reopened.pairs();
			check(reopened.run(workers, () -> 1, _ -> { throw new AssertionError("terminal requested new trials"); }, () -> { }).equals(terminal)
				&& reopened.pairs() == before, "terminal run remains closed");
			final var closed = CombatTrainingAdaptive.open(corpus, stock, pin, 256, disk, clock, false, List::of, _ -> candidate);
			check(closed.status(false).get("terminal").equals(terminal) && closed.pairs() == before, "cold terminal retained");
			final Path exports = Files.createDirectory(corpus.resolve("export"));
			final String sha = (String) closed.publish(exports, pin, pin, pin, disk).get("sha256");
			final Path immutable = exports.resolve(sha + ".matched-sim");
			final var snapshot = PhantomSimTactics.MatchedSnapshot.open(immutable, sha, pin);
			check(snapshot.committedBlocks() == before && snapshot.version() == 2, "matched cutoff and source");
			check(sha.equals(closed.publish(exports, pin, pin, pin, 0).get("sha256")), "reuse immutable generation");
			for (var row : snapshot.rows())
			{
				final var stockChoice = row.actions().get(row.preferred() == 0 ? 1 : 0);
				check(snapshot.prefer(row.scene(), row.bands(), row.actions(), stockChoice, clock.instant()).isPresent(), "actual exact matched query");
				check(snapshot.prefer(row.scene(), row.bands(), row.actions(), stockChoice, clock.instant().plus(Duration.ofDays(8))).isEmpty(), "stale");
				check(snapshot.prefer(row.scene(), row.bands(), List.of(stockChoice), stockChoice, clock.instant()).isEmpty(), "unsupported alternative set");
			}
			try
			{
				PhantomSimTactics.MatchedSnapshot.open(immutable, sha, "d".repeat(64));
				throw new AssertionError("foreign matched stock pin accepted");
			}
			catch (IOException expected) { check(expected.getMessage().contains("stock"), "foreign stock is typed"); }
			System.out.printf(java.util.Locale.ROOT,
				"049 stock class=%d level=%d item=%d target=%d pairs=128 serial_ms=%.3f parallel_ms=%.3f capture_ms=%.3f continuation_ms=%.3f committed=%d terminal=%s qualified=%d%n",
				candidate.fixture().actor().classId(), candidate.fixture().actor().level(), candidate.fixture().actor().weapon(),
				candidate.fixture().npc(), serialNanos / 1e6, parallelNanos / 1e6, capture / 1e6, (System.nanoTime() - resumeStart) / 1e6, before, terminal,
				snapshot.rows().size());
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
