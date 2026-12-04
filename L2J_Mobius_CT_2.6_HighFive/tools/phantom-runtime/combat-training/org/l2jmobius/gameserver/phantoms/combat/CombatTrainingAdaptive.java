package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Result;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.ResourceBands;

/**
 * Versioned paired-strategy checkpoint under the trainer's existing exclusive lock.
 * The legacy registry counts damage observations. The matched arms here represent
 * strategy outcomes and must never be credited as additional V2 damage receipts.
 */
final class CombatTrainingAdaptive
{
	static final String VERSION = "combat-trainer/adaptive/049/1";
	static final int MAX_FIXTURES = 3;
	static final int MAX_ACTIONS = 6;
	static final int MAX_ROUNDS = 64;
	static final int MAX_BLOCKS = MAX_FIXTURES * 4 * MAX_ROUNDS;
	static final int CHECKPOINT_RESERVE = 4 * 1024 * 1024;
	private static final int MAX_MANIFEST = 16 * 1024;
	private static final int[] LOOKS = { 8, 16, 32, MAX_ROUNDS };
	private static final Duration DEADLINE = Duration.ofHours(48);
	private static final Duration TARGET = Duration.ofHours(24);

	enum Status { TODO, RUNNING, PAUSED, PREFERRED, EQUIVALENT, BUDGET_INCONCLUSIVE, UNSUPPORTED, CUT_OFF_NOT_TRAINED }
	record FixtureId(int plan, int recipe, String fingerprint) { }
	record Candidate(FixtureId id, Fixture fixture)
	{
		Candidate
		{
			if (!fixture.graded() || !id.fingerprint().equals(fixture.fingerprint()) || fixture.buff() != null
				|| fixture.skills().size() + 1 > MAX_ACTIONS)
			{ throw new IllegalArgumentException("ADAPTIVE_STOCK_FIXTURE"); }
		}

		int arms() { return fixture.skills().size() + 1; }
	}
	record Cell(Candidate candidate, ResourceBands resources) { }
	record Verdict(Status status, int preferred) { }
	record Arm(Outcome outcome, int first, long millis, double hp, double mp, double targetHp, int items, String proof)
	{
		static Arm from(Result result)
		{
			return new Arm(result.outcome(), result.actions().isEmpty() ? -1 : result.actions().getFirst(),
				result.millis(), result.hp(), result.mp(), result.enemyHp(), result.itemCost(), digest(result.toString()));
		}

		String encode()
		{
			return outcome + "/" + first + "/" + millis + "/" + hp + "/" + mp + "/" + targetHp + "/" + items + "/" + proof;
		}

		static Arm decode(String text)
		{
			final String[] row = text.split("/", -1);
			if (row.length != 8 || !row[7].matches("[0-9a-f]{64}")) { throw new IllegalArgumentException("ADAPTIVE_ARM_ROW"); }
			final var arm = new Arm(Outcome.valueOf(row[0]), Integer.parseInt(row[1]), Long.parseLong(row[2]), Double.parseDouble(row[3]),
				Double.parseDouble(row[4]), Double.parseDouble(row[5]), Integer.parseInt(row[6]), row[7]);
			if (!arm.encode().equals(text) || arm.first < -1 || arm.millis < 0 || arm.items < 0 || arm.hp < 0 || arm.mp < 0 || arm.targetHp < 0
				|| !Double.isFinite(arm.hp + arm.mp + arm.targetHp)) { throw new IllegalArgumentException("ADAPTIVE_ARM_VALUES"); }
			return arm;
		}
	}
	record Block(int round, long seed, double hp, double mp, Arm legacy, List<Arm> arms)
	{
		String encode()
		{
			return round + "\t" + seed + "\t" + hp + "\t" + mp + "\t" + legacy.encode() + "\t"
				+ String.join("\t", arms.stream().map(Arm::encode).toList());
		}
	}

	@FunctionalInterface interface FixtureReader { Candidate open(FixtureId id) throws Exception; }
	@FunctionalInterface interface Boundary { String stopBefore(int nextBlocks) throws IOException; }
	@FunctionalInterface interface Capture { List<Candidate> select() throws Exception; }
	@FunctionalInterface interface Progress { void accept() throws IOException; }

	private final Path _root;
	private final Clock _clock;
	private final Instant _start, _target, _deadline;
	private final String _binding, _planHash;
	private final int _limit;
	private final long _disk;
	private final List<Cell> _cells;
	private final List<List<Block>> _committed;
	private String _terminal = "-";
	private long _computeNanos, _commitNanos;

	static CombatTrainingAdaptive open(Path corpus, Path stock, String binding, int pairs, long disk, Clock clock, boolean create,
		Capture capture, FixtureReader reader) throws Exception
	{
		final Path root = corpus.resolve("adaptive-049");
		if (!create && Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) { return null; }
		PhantomCombatTrainingCampaign.plainDirectory(root, stock, create);
		final Path path = root.resolve("plan.tsv");
		if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS))
		{
			if (!create || Files.exists(root.resolve("checkpoint.tsv"), LinkOption.NOFOLLOW_LINKS))
			{ throw new IOException("ADAPTIVE_PLAN_MISSING"); }
			final Instant start = Instant.ofEpochMilli(clock.millis());
			final List<Candidate> candidates = List.copyOf(capture.select());
			final int limit = Math.min(pairs, candidates.size() * 4 * MAX_ROUNDS);
			final String body = manifest(binding, start, limit, disk, candidates);
			atomicWrite(path, seal(body), MAX_MANIFEST, false);
			return new CombatTrainingAdaptive(root, clock, binding, start, limit, disk, candidates, digest(body));
		}
		final String text = read(path, MAX_MANIFEST);
		final List<String> rows = unseal(text);
		final var header = rows.getFirst().split("\t", -1);
		if (header.length != 7 || !header[0].equals(VERSION) || !header[1].equals(binding) || rows.size() > MAX_FIXTURES + 1)
		{ throw new IOException("ADAPTIVE_PLAN_PIN"); }
		final var candidates = new ArrayList<Candidate>();
		for (String row : rows.subList(1, rows.size()))
		{
			final String[] fields = row.split("\t", -1);
			if (fields.length != 6 || !fields[0].equals("F")) { throw new IOException("ADAPTIVE_PLAN_RECIPE"); }
			candidates.add(reader.open(new FixtureId(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]), fields[3])));
		}
		final Instant start = Instant.parse(header[2]);
		final int limit = Integer.parseInt(header[5]);
		final long frozenDisk = Long.parseLong(header[6]);
		final String body = manifest(binding, start, limit, frozenDisk, candidates);
		if (!seal(body).equals(text)) { throw new IOException("ADAPTIVE_PLAN_MISMATCH"); }
		return new CombatTrainingAdaptive(root, clock, binding, start, limit, frozenDisk, candidates, digest(body));
	}

	private CombatTrainingAdaptive(Path root, Clock clock, String binding, Instant start, int limit, long disk, List<Candidate> candidates,
		String planHash) throws IOException
	{
		_root = root;
		_clock = clock;
		_binding = binding;
		_planHash = planHash;
		_start = start;
		_target = start.plus(TARGET);
		_deadline = start.plus(DEADLINE);
		_limit = limit;
		_disk = disk;
		final var cells = new ArrayList<Cell>();
		for (Candidate fixture : candidates)
		{
			for (int hp = 0; hp <= 1; hp++)
			{
				final int mpMax = fixture.fixture().mp() > 0 ? 1 : 0;
				for (int mp = 0; mp <= mpMax; mp++) { cells.add(new Cell(fixture, new ResourceBands(hp, mp))); }
			}
		}
		_cells = List.copyOf(cells);
		_committed = _cells.stream().<List<Block>>map(_ -> new ArrayList<>()).toList();
		recover();
	}

	private static String manifest(String binding, Instant start, int limit, long disk, List<Candidate> candidates) throws IOException
	{
		if (!binding.matches("[0-9a-f]{64}") || limit < 0 || limit > candidates.size() * 4 * MAX_ROUNDS
			|| disk < 8L * 1024 * 1024 || disk > 256L * 1024 * 1024
			|| candidates.size() > MAX_FIXTURES || new HashSet<>(candidates.stream().map(candidate -> candidate.id().fingerprint()).toList()).size() != candidates.size())
		{ throw new IOException("ADAPTIVE_MANIFEST_BOUNDS"); }
		final var body = new StringBuilder().append(VERSION).append('\t').append(binding).append('\t').append(start)
			.append('\t').append(start.plus(TARGET)).append('\t').append(start.plus(DEADLINE)).append('\t').append(limit).append('\t').append(disk).append('\n');
		for (Candidate candidate : candidates)
		{
			body.append("F\t").append(candidate.id().plan()).append('\t').append(candidate.id().recipe()).append('\t')
				.append(candidate.id().fingerprint()).append('\t').append(candidate.fixture().ordinaryAction()).append('\t')
				.append(candidate.fixture().skills()).append('\n');
		}
		return body.toString();
	}

	private void recover() throws IOException
	{
		final Path checkpoint = _root.resolve("checkpoint.tsv");
		if (Files.notExists(checkpoint, LinkOption.NOFOLLOW_LINKS))
		{
			recoverTerminal();
			return;
		}
		final String text = read(checkpoint, CHECKPOINT_RESERVE);
		final List<String> rows = unseal(text);
		final String[] header = rows.getFirst().split("\t", -1);
		if (header.length != 3 || !VERSION.equals(header[0]) || !_planHash.equals(header[1]) || !header[2].equals("-")
			|| rows.size() - 1 > _limit) { throw new IOException("ADAPTIVE_CHECKPOINT_PIN"); }
		final var seeds = new HashSet<Long>();
		try
		{
			for (String row : rows.subList(1, rows.size()))
			{
				final String[] values = row.split("\t", -1);
				final int cell = Integer.parseInt(values[0]);
				final var blocks = _committed.get(cell);
				final var arms = new ArrayList<Arm>();
				for (int i = 6; i < values.length; i++) { arms.add(Arm.decode(values[i])); }
				final var block = new Block(Integer.parseInt(values[1]), Long.parseLong(values[2]), Double.parseDouble(values[3]),
					Double.parseDouble(values[4]), Arm.decode(values[5]), List.copyOf(arms));
				final Cell exact = _cells.get(cell);
				final long seed = seed(_planHash, cell, blocks.size(), exact);
				final var random = new SplittableRandom(seed);
				if (block.round() != blocks.size() || block.round() >= MAX_ROUNDS || block.seed() != seed || !seeds.add(seed)
					|| block.hp() != startingHp(exact, random) || block.mp() != startingMp(exact, random) || arms.size() != exact.candidate().arms())
				{ throw new IOException("ADAPTIVE_CHECKPOINT_TRIAL"); }
				blocks.add(block);
			}
		}
		catch (IllegalArgumentException | IndexOutOfBoundsException bad) { throw new IOException("ADAPTIVE_CHECKPOINT_FORMAT", bad); }
		try (var serial = new PhantomCombatTrainingWorkers(1))
		{
			for (int i = 0; i < _cells.size(); i++)
			{
				final var blocks = _committed.get(i);
				if (blocks.isEmpty()) { continue; }
				final int n = blocks.size();
				if (java.util.Arrays.stream(LOOKS).noneMatch(look -> look == n)
					|| !calculate(serial, 1, i, 0, 1, _cells.get(i), _planHash).getFirst().equals(blocks.getFirst())
					|| !calculate(serial, 1, i, n - 1, 1, _cells.get(i), _planHash).getFirst().equals(blocks.getLast()))
				{ throw new IOException("ADAPTIVE_CHECKPOINT_REPLAY"); }
			}
		}
		if (!seal(checkpoint()).equals(text)) { throw new IOException("ADAPTIVE_CHECKPOINT_MISMATCH"); }
		validateSchedule();
		recoverTerminal();
	}

	private void validateSchedule() throws IOException
	{
		final int[] rounds = new int[_cells.size()];
		long unseen = pairs();
		while (unseen > 0)
		{
			final int index = nextCell(rounds);
			if (index < 0) { throw new IOException("ADAPTIVE_CHECKPOINT_AFTER_TERMINAL_LOOK"); }
			final int next = nextLook(rounds[index]);
			if (_committed.get(index).size() < next) { throw new IOException("ADAPTIVE_CHECKPOINT_SCHEDULE_GAP"); }
			unseen -= next - rounds[index];
			rounds[index] = next;
		}
	}

	private void recoverTerminal() throws IOException
	{
		final Path file = _root.resolve("terminal.tsv");
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) { return; }
		final String text = read(file, 1024);
		final String[] row = unseal(text).getFirst().split("\t", -1);
		if (row.length != 4) { throw new IOException("ADAPTIVE_TERMINAL_FORMAT"); }
		final String reason = row[3];
		final int next = nextCell();
		if (!List.of("CURRICULUM_COMPLETE", "ADAPTIVE_NO_ELIGIBLE_FIXTURES", "ADAPTIVE_PAIR_CAP", "ADAPTIVE_DEADLINE", "ADAPTIVE_DISK_CAP").contains(reason)
			|| !terminalRecord(reason).equals(text)
			|| ("CURRICULUM_COMPLETE".equals(reason) && (next != -1 || _cells.isEmpty()))
			|| ("ADAPTIVE_NO_ELIGIBLE_FIXTURES".equals(reason) && !_cells.isEmpty())
			|| ("ADAPTIVE_PAIR_CAP".equals(reason) && (next < 0 || pairs() + nextLook(_committed.get(next).size()) - _committed.get(next).size() <= _limit)))
		{ throw new IOException("ADAPTIVE_TERMINAL_MISMATCH"); }
		_terminal = reason;
	}

	String run(PhantomCombatTrainingWorkers workers, IntSupplier lanes, Boundary boundary, Progress progress) throws IOException
	{
		while (_terminal.equals("-"))
		{
			final int index = nextCell();
			if (index < 0) { finish(_cells.isEmpty() ? "ADAPTIVE_NO_ELIGIBLE_FIXTURES" : "CURRICULUM_COMPLETE"); break; }
			if (!withinDeadline(_clock, _start, _deadline)) { finish("ADAPTIVE_DEADLINE"); break; }
			final var blocks = _committed.get(index);
			final int count = nextLook(blocks.size()) - blocks.size();
			if (pairs() + count > _limit) { finish("ADAPTIVE_PAIR_CAP"); break; }
			final String stop = boundary.stopBefore(count);
			if ("DISK_BUDGET".equals(stop)) { finish("ADAPTIVE_DISK_CAP"); break; }
			if (stop != null) { return stop; }
			final long started = System.nanoTime();
			final List<Block> result = calculate(workers, lanes.getAsInt(), index, blocks.size(), count, _cells.get(index), _planHash);
			_computeNanos += System.nanoTime() - started;
			if (!withinDeadline(_clock, _start, _deadline)) { finish("ADAPTIVE_DEADLINE"); break; }
			blocks.addAll(result);
			save();
			progress.accept();
		}
		return _terminal;
	}

	static List<Block> calculate(PhantomCombatTrainingWorkers workers, int lanes, int index, int from, int count, Cell cell, String plan) throws IOException
	{
		return workers.compute(IntStream.range(from, from + count).boxed().toList(), lanes, round ->
		{
			final long seed = seed(plan, index, round, cell);
			final Fixture fixture = cell.candidate().fixture();
			final var arms = new ArrayList<Arm>();
			final var ordinary = PhantomCombatScalarTraining.compare(fixture, -1, seed);
			arms.add(Arm.from(ordinary.candidate()));
			for (int i = 0; i < fixture.skills().size(); i++)
			{ arms.add(Arm.from(PhantomCombatScalarTraining.compare(fixture, i, seed).candidate())); }
			return new Block(round, seed, ordinary.startingHp(), ordinary.startingMp(), Arm.from(ordinary.baseline()), List.copyOf(arms));
		});
	}

	private static long seed(String plan, int cell, int round, Cell exact)
	{
		final long base = Long.parseUnsignedLong(plan.substring(0, 16), 16);
		final var candidates = new SplittableRandom(base ^ (((long) cell) << 32) ^ round);
		for (int i = 0; i < 256; i++)
		{
			final long seed = candidates.nextLong();
			final var resources = new SplittableRandom(seed);
			if (PhantomSimTactics.resources(exact.candidate().fixture(), startingHp(exact, resources), startingMp(exact, resources)).equals(exact.resources()))
			{ return seed; }
		}
		throw new IllegalStateException("ADAPTIVE_RESOURCE_SEED_UNAVAILABLE");
	}

	private static double startingHp(Cell cell, SplittableRandom random)
	{
		return Math.max(1, cell.candidate().fixture().hp() * random.nextDouble(0.18, 1));
	}

	private static double startingMp(Cell cell, SplittableRandom random)
	{
		return cell.candidate().fixture().mp() * random.nextDouble(0.02, 1);
	}

	static boolean withinDeadline(Clock clock, Instant start, Instant deadline)
	{
		final Instant now = clock.instant();
		return !now.isBefore(start) && now.isBefore(deadline);
	}

	private int nextCell()
	{
		return nextCell(null);
	}

	private int nextCell(int[] rounds)
	{
		int next = -1;
		int least = Integer.MAX_VALUE;
		for (int i = 0; i < _cells.size(); i++)
		{
			final var all = _committed.get(i);
			final var blocks = rounds == null ? all : all.subList(0, rounds[i]);
			if (_cells.get(i).candidate().arms() < 2 || !eligible(verdict(blocks, _cells.get(i)).status())) { continue; }
			if (blocks.size() < least) { next = i; least = blocks.size(); }
		}
		return next;
	}

	private static boolean eligible(Status status) { return status == Status.TODO || status == Status.RUNNING; }

	private static int nextLook(int current)
	{
		for (int look : LOOKS) { if (look > current) { return look; } }
		throw new IllegalArgumentException("ADAPTIVE_LOOK_BOUND");
	}

	private static Verdict verdict(List<Block> data, Cell cell)
	{
		if (cell.candidate().arms() < 2) { return new Verdict(Status.UNSUPPORTED, -1); }
		if (data.isEmpty()) { return new Verdict(Status.TODO, -1); }
		final int[] actions = new int[cell.candidate().arms()];
		for (int i = 1; i < actions.length; i++) { actions[i] = cell.candidate().fixture().move(i - 1).id(); }
		return decide(data, actions);
	}

	static Verdict decide(List<Block> data, int[] actions)
	{
		final int n = data.size(), count = actions.length;
		// Bonferroni across pairings, four looks and the three ordered criteria.
		final double alpha = 0.05 / (count * (count - 1) / 2 * LOOKS.length * 3);
		boolean equivalent = true;
		final int[] wins = new int[count];
		for (int first = 0; first < count; first++)
		{
			for (int second = first + 1; second < count; second++)
			{
				final int a = first, b = second;
				final var diffs = new int[3][2];
				boolean efficiencyConflict = false;
				int executedA = 0, executedB = 0;
				for (Block block : data)
				{
					final var x = block.arms().get(a);
					final var y = block.arms().get(b);
					if (x.first() == actions[a]) { executedA++; }
					if (y.first() == actions[b]) { executedB++; }
					tally(diffs[0], Boolean.compare(y.outcome() == Outcome.DEATH, x.outcome() == Outcome.DEATH));
					tally(diffs[1], Boolean.compare(x.outcome() == Outcome.KILL, y.outcome() == Outcome.KILL));
					final int efficiency = efficiency(x, y);
					if (efficiency == 2) { efficiencyConflict = true; }
					else { tally(diffs[2], efficiency); }
				}
				final int sign = superiority(diffs, n, alpha, efficiencyConflict);
				if (sign > 0 && executedA * 4 >= n * 3) { wins[a]++; }
				if (sign < 0 && executedB * 4 >= n * 3) { wins[b]++; }
				// With zero material disagreements the one-sided exact upper bound is 1 - alpha^(1/n).
				equivalent &= !efficiencyConflict && n >= 8 && executedA * 4 >= n * 3 && executedB * 4 >= n * 3
					&& 1 - Math.pow(alpha, 1d / n) <= .15
					&& java.util.Arrays.stream(diffs).allMatch(diff -> diff[0] == 0 && diff[1] == 0);
			}
		}
		for (int i = 0; i < wins.length; i++)
		{
			if (wins[i] == count - 1) { return new Verdict(Status.PREFERRED, i); }
		}
		if (equivalent) { return new Verdict(Status.EQUIVALENT, -1); }
		return new Verdict(n == MAX_ROUNDS ? Status.BUDGET_INCONCLUSIVE : Status.RUNNING, -1);
	}

	private static int efficiency(Arm x, Arm y)
	{
		if (x.outcome() != Outcome.KILL || y.outcome() != Outcome.KILL) { return x.outcome() == y.outcome() ? 0 : 2; }
		int sign = 0;
		for (double difference : new double[] { relative(y.millis(), x.millis()), relative(x.hp(), y.hp()),
			relative(x.mp(), y.mp()), relative(y.items(), x.items()) })
		{
			if (Math.abs(difference) <= .05) { continue; }
			final int next = difference > 0 ? 1 : -1;
			if (sign != 0 && sign != next) { return 2; }
			sign = next;
		}
		return sign;
	}

	private static double relative(double a, double b) { return (a - b) / Math.max(1, Math.max(a, b)); }

	private static void tally(int[] counts, int sign)
	{
		if (sign != 0) { counts[sign > 0 ? 0 : 1]++; }
	}

	private static int superiority(int[][] diffs, int count, double alpha, boolean efficiencyConflict)
	{
		for (int criterion = 0; criterion < diffs.length; criterion++)
		{
			if (criterion == 2 && efficiencyConflict) { return 0; }
			final int[] pair = diffs[criterion];
			final int total = pair[0] + pair[1];
			if (total == 0) { continue; }
			final int difference = pair[0] - pair[1];
			if (total < 8 || Math.abs(difference) < .10 * count) { return 0; }
			double probability = Math.scalb(1d, -total), tail = probability;
			for (int i = 1; i <= Math.min(pair[0], pair[1]); i++)
			{
				probability *= (total - i + 1d) / i;
				tail += probability;
			}
			return 2 * tail <= alpha ? Integer.signum(difference) : 0;
		}
		return 0;
	}

	private void finish(String reason) throws IOException
	{
		atomicWrite(_root.resolve("terminal.tsv"), terminalRecord(reason), 1024, false);
		_terminal = reason;
	}

	private String terminalRecord(String reason)
	{
		return seal(VERSION + "\t" + _planHash + "\t" + digest(seal(checkpoint())) + "\t" + reason + "\n");
	}

	private void save() throws IOException
	{
		final long start = System.nanoTime();
		atomicWrite(_root.resolve("checkpoint.tsv"), seal(checkpoint()), CHECKPOINT_RESERVE, true);
		_commitNanos += System.nanoTime() - start;
	}

	private String checkpoint()
	{
		final var body = new StringBuilder(VERSION).append('\t').append(_planHash).append("\t-\n");
		for (int i = 0; i < _committed.size(); i++)
		{
			for (Block block : _committed.get(i)) { body.append(i).append('\t').append(block.encode()).append('\n'); }
		}
		return body.toString();
	}

	private static String seal(String body) { return body + "sha256\t" + digest(body) + "\n"; }

	private static List<String> unseal(String text) throws IOException
	{
		final var rows = text.lines().toList();
		final var body = rows.subList(0, rows.size() - 1);
		if (rows.size() < 2 || !seal(String.join("\n", body) + "\n").equals(text))
		{ throw new IOException("ADAPTIVE_CHECKSUM"); }
		return body;
	}

	long pairs() { return _committed.stream().mapToLong(List::size).sum(); }
	long disk() { return _disk; }

	List<CombatTrainingFullCourse.Prior> terminalCells() throws IOException
	{
		if (_terminal.equals("-")) { throw new IOException("COURSE_REQUIRES_CLOSED_PREVIOUS_ADAPTIVE_PLAN"); }
		final var result = new ArrayList<CombatTrainingFullCourse.Prior>();
		for (int i = 0; i < _cells.size(); i++)
		{
			final Cell cell = _cells.get(i);
			final var blocks = _committed.get(i);
			final Verdict verdict = verdict(blocks, cell);
			if (eligible(verdict.status())) { continue; }
			final Fixture fixture = cell.candidate().fixture();
			final var actions = new ArrayList<PhantomCombatKnowledge.Skill>();
			actions.add(fixture.ordinaryAction());
			actions.addAll(fixture.skills());
			final String proof = digest(String.join("\n", blocks.stream().map(Block::encode).toList()) + "\n");
			result.add(new CombatTrainingFullCourse.Prior(PhantomSimTactics.capture(fixture, fixture.move(-1)), cell.resources(),
				actions, verdict, blocks.size(), proof));
		}
		return List.copyOf(result);
	}

	Map<String, Object> publish(Path directory, String stock, String input, String artifact, long bytes) throws IOException
	{
		if (_terminal.equals("-")) { throw new IOException("TRANSFER_REQUIRES_TERMINAL_ADAPTIVE_PLAN"); }
		final var qualified = new ArrayList<PhantomSimTactics.Matched>();
		for (int i = 0; i < _cells.size(); i++)
		{
			final var cell = _cells.get(i);
			final var blocks = _committed.get(i);
			final var verdict = verdict(blocks, cell);
			if (verdict.status() != Status.PREFERRED) { continue; }
			final Fixture fixture = cell.candidate().fixture();
			final var actions = new ArrayList<PhantomCombatKnowledge.Skill>();
			actions.add(fixture.ordinaryAction());
			actions.addAll(fixture.skills());
			final String proof = digest(String.join("\n", blocks.stream().map(Block::encode).toList()) + "\n");
			qualified.add(new PhantomSimTactics.Matched(PhantomSimTactics.capture(fixture, fixture.move(-1)),
				cell.resources(), actions, verdict.preferred(), blocks.size(), proof));
		}
		final var snapshot = new PhantomSimTactics.MatchedSnapshot(stock, input, artifact, _binding, _planHash,
			digest(terminalRecord(_terminal)), _start, pairs(), qualified);
		final String pin = snapshot.publish(directory, bytes);
		return Map.of("source", snapshot.source().name(), "version", snapshot.version(), "sha256", pin, "stock", stock,
			"pairedBlocks", pairs(), "qualifiedExactBands", qualified.size(), "plan", _planHash, "checkpoint", snapshot.checkpoint());
	}

	List<Long> remaining()
	{
		if (!_terminal.equals("-")) { return List.of(0L, 0L); }
		long least = 0, most = 0;
		for (int i = 0; i < _cells.size(); i++)
		{
			final var blocks = _committed.get(i);
			if (!eligible(verdict(blocks, _cells.get(i)).status())) { continue; }
			least += nextLook(blocks.size()) - blocks.size();
			most += MAX_ROUNDS - blocks.size();
		}
		final long budget = _limit - pairs();
		return List.of(Math.min(least, budget), Math.min(most, budget));
	}

	Map<String, Object> status(boolean paused)
	{
		final var totals = new EnumMap<Status, Integer>(Status.class);
		final var cells = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < _cells.size(); i++)
		{
			final var cell = _cells.get(i);
			final var blocks = _committed.get(i);
			final var verdict = verdict(blocks, cell);
			final var fixture = cell.candidate().fixture();
			final Status state = eligible(verdict.status()) ? !_terminal.equals("-") ? Status.CUT_OFF_NOT_TRAINED
				: paused ? Status.PAUSED : verdict.status() : verdict.status();
			totals.merge(state, 1, Integer::sum);
			cells.add(Map.of("fixture", fixture.fingerprint(), "class", fixture.actor().classId(), "level", fixture.actor().level(),
				"target", fixture.npc(), "hpBand", cell.resources().hp(), "mpBand", cell.resources().mp(), "pairedBlocks", blocks.size(),
				"state", state.name(), "preferred", verdict.preferred() < 0 ? "-" : fixture.move(verdict.preferred() - 1).skill().toString()));
		}
		final Map<String, Object> result = new TreeMap<>();
		result.put("version", VERSION);
		result.put("plan", _planHash);
		result.put("cutoff", _binding);
		result.put("startedUtc", _start.toString());
		result.put("targetUtc", _target.toString());
		result.put("deadlineUtc", _deadline.toString());
		result.put("elapsedMillis", Math.max(0, Duration.between(_start, _clock.instant()).toMillis()));
		result.put("cellCount", _cells.size());
		result.put("pairedBlocks", pairs());
		result.put("pairLimit", _limit);
		result.put("diskLimit", _disk);
		result.put("terminal", _terminal);
		result.put("computeMillis", _computeNanos / 1_000_000);
		result.put("commitMillis", _commitNanos / 1_000_000);
		final Map<String, Integer> outcomes = new TreeMap<>();
		for (Status status : Status.values()) { outcomes.put(status.name(), totals.getOrDefault(status, 0)); }
		result.put("outcomes", outcomes);
		result.put("cells", cells);
		return result;
	}
}
