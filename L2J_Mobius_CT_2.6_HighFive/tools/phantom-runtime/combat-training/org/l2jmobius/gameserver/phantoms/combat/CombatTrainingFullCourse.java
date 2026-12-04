package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.plainDirectory;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;

import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Verdict;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingCurriculum.Domain;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Matched;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.ResourceBands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Scene;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture.Captured;

/** Frozen recipe order with serial stock capture, pure matched looks and one durable frontier. */
final class CombatTrainingFullCourse
{
	static final String DIRECTORY = "adaptive-049-course";
	private static final String VERSION = "combat-trainer/full-course/049/1";
	static final int MAX_FIXTURES = PhantomCombatTrainingRegistry.MAX_CAMPAIGNS + 775;
	private static final int MANIFEST_BYTES = 160 * MAX_FIXTURES + 4096;
	private static final int ROUNDS = CombatTrainingAdaptive.MAX_ROUNDS;
	private static final int BANDS = 4;
	private static final Duration TARGET = Duration.ofHours(24);
	private static final Duration DEADLINE = Duration.ofHours(48);
	private static final String ZERO = "-";
	private static final String NO_ALTERNATIVE = "NO_MODELED_ALTERNATIVE";
	private static final String HP_BAND_UNREACHABLE = "HP_BAND_UNREACHABLE";

	record Ref(Domain domain, int plan, int recipe, String fingerprint)
	{
		Ref
		{
			if (plan < 0 || recipe < 0 || !fingerprint.matches("[a-f0-9]{64}")) { throw new IllegalArgumentException("COURSE_RECIPE"); }
		}
		String encode() { return domain + "\t" + plan + "\t" + recipe + "\t" + fingerprint; }
	}

	record Inventory(List<Ref> recipes, int gradedProposals, int linkedProposals, int refused, int repeated, String refusalProof)
	{
		Inventory
		{
			recipes = List.copyOf(recipes);
			if (gradedProposals < 0 || linkedProposals < 0 || refused < 0 || repeated < 0
				|| gradedProposals + linkedProposals > MAX_FIXTURES
				|| recipes.size() + refused + repeated != gradedProposals + linkedProposals
				|| !refusalProof.matches("[a-f0-9]{64}") || recipes.stream().distinct().count() != recipes.size())
			{ throw new IllegalArgumentException("COURSE_INVENTORY"); }
		}
	}

	record Prior(Scene scene, ResourceBands band, List<Skill> actions, Verdict verdict, int blocks, String proof)
	{
		Prior { actions = List.copyOf(actions); }
	}
	@FunctionalInterface interface Capture { Captured read(Ref reference) throws Exception; }
	private record Identity(Scene scene, List<Skill> skills)
	{
		Identity { skills = List.copyOf(skills); }
	}
	private record Look(int through, long survivors, Verdict verdict, String proof) { }
	private record Cell(ResourceBands band, Prior inherited, List<Look> looks)
	{
		int rounds() { return looks.isEmpty() ? 0 : looks.getLast().through(); }
		Verdict verdict()
		{
			return inherited != null ? inherited.verdict() : looks.isEmpty() ? new Verdict(Status.TODO, -1) : looks.getLast().verdict();
		}
	}
	private record Frame(String key, Domain domain, Identity solo, boolean alias, List<Cell> cells)
	{
		long rounds() { return cells.stream().mapToLong(Cell::rounds).sum(); }
	}
	private record Sampled(int round, long seed, double hp, double mp, Arm basicOnly, List<Arm> arms) { }

	private final Path _root;
	private final String _binding, _manifest;
	private final Inventory _inventory;
	private final List<Prior> _prior;
	private final Map<String, Prior> _priorByCell = new LinkedHashMap<>();
	private final Clock _clock;
	private final Instant _start;
	private final long _disk, _maxBlocks;
	private final CombatTrainingCourseLedger _ledger;
	private final HashSet<String> _seen = new HashSet<>();
	private final EnumMap<Status, Integer> _counts = new EnumMap<>(Status.class);
	private final Map<String, Integer> _unsupported = new TreeMap<>();
	private final List<Matched> _qualified = new ArrayList<>();
	private long _committed, _gradedBlocks, _linkedBlocks, _computeNanos, _captureNanos, _commitNanos, _knownCells;
	private int _aliases, _eliminated;
	private Frame _active;

	static CombatTrainingFullCourse open(Path corpus, Path stock, String binding, Inventory inventory, List<Prior> prior,
		long disk, Clock clock, boolean create) throws IOException
	{
		final Path root = corpus.resolve(DIRECTORY);
		if (!create && Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) { return null; }
		plainDirectory(root, stock, create);
		final Path manifest = root.resolve("course.tsv");
		final String text;
		final Instant start;
		final long frozenDisk;
		if (Files.exists(manifest, LinkOption.NOFOLLOW_LINKS))
		{
			text = read(manifest, MANIFEST_BYTES);
			final String[] fields = CombatTrainingCourseLedger.checked(text).lines().findFirst().orElseThrow().split("\t", -1);
			if (fields.length != 11) { throw new IOException("COURSE_MANIFEST_FRAME"); }
			start = Instant.parse(fields[2]);
			frozenDisk = Long.parseLong(fields[5]);
		}
		else
		{
			if (!create) { throw new IOException("COURSE_MANIFEST_MISSING"); }
			start = Instant.ofEpochMilli(clock.millis());
			frozenDisk = disk;
			text = null;
		}
		final String expected = manifest(binding, inventory, start, frozenDisk);
		if (text != null && !expected.equals(text)) { throw new IOException("COURSE_MANIFEST_INPUT_CHANGED"); }
		final String pin = digest(expected);
		final var result = new CombatTrainingFullCourse(root, binding, pin, inventory, prior, start, frozenDisk, clock, create);
		if (text == null) { atomicWrite(manifest, expected, MANIFEST_BYTES, false); }
		return result;
	}

	private static String manifest(String binding, Inventory inventory, Instant start, long disk) throws IOException
	{
		if (!binding.matches("[a-f0-9]{64}") || disk < 8 * 1024L * 1024 || disk > 256 * 1024L * 1024)
		{ throw new IOException("COURSE_MANIFEST_BOUNDS"); }
		final var text = new StringBuilder(VERSION).append('\t').append(binding).append('\t').append(start).append('\t')
			.append(start.plus(TARGET)).append('\t').append(start.plus(DEADLINE)).append('\t').append(disk).append('\t')
			.append(inventory.gradedProposals()).append('\t').append(inventory.linkedProposals()).append('\t')
			.append(inventory.refused()).append('\t').append(inventory.repeated()).append('\t')
			.append((long) inventory.recipes().size() * BANDS * ROUNDS).append('\n');
		text.append("R\t").append(inventory.refusalProof()).append('\n');
		for (Ref reference : inventory.recipes()) { text.append(reference.encode()).append('\n'); }
		return CombatTrainingCourseLedger.seal(text.toString());
	}

	private CombatTrainingFullCourse(Path root, String binding, String manifest, Inventory inventory, List<Prior> prior,
		Instant start, long disk, Clock clock, boolean create) throws IOException
	{
		_root = root;
		_binding = binding;
		_manifest = manifest;
		_inventory = inventory;
		_prior = List.copyOf(prior);
		_start = start;
		_disk = disk;
		_clock = clock;
		_maxBlocks = (long) inventory.recipes().size() * BANDS * ROUNDS;
		for (Prior inherited : _prior)
		{
			final String key = sceneKey(new Identity(inherited.scene(), inherited.actions()));
			if (_priorByCell.putIfAbsent(cellKey(key, inherited.band()), inherited) != null)
			{ throw new IOException("COURSE_REPEATED_INHERITED_CELL"); }
			if (inherited.verdict().status() == Status.PREFERRED)
			{
				_qualified.add(new Matched(inherited.scene(), inherited.band(), inherited.actions(), inherited.verdict().preferred(), inherited.blocks(), inherited.proof()));
			}
		}
		_ledger = new CombatTrainingCourseLedger(root, manifest, inventory.recipes().size(), create);
		int index = 0;
		for (String entry : _ledger.closed()) { accept(decode(entry, inventory.recipes().get(index++)), true); }
		if (_ledger.active() != null) { _active = decode(_ledger.active(), inventory.recipes().get(index)); }
		if ("COURSE_COMPLETE".equals(_ledger.terminal()) && (_active != null || _ledger.cursor() != inventory.recipes().size()))
		{ throw new IOException("COURSE_FALSE_COMPLETION"); }
	}

	String run(PhantomCombatTrainingWorkers workers, IntSupplier lanes, Capture capture, CombatTrainingAdaptive.Boundary boundary,
		CombatTrainingAdaptive.Progress progress) throws Exception
	{
		while (_ledger.terminal() == null)
		{
			if (_ledger.cursor() == _inventory.recipes().size()) { _ledger.finish("COURSE_COMPLETE"); break; }
			final String stop = checkpointBoundary(boundary, 0);
			if (stop != null) { return stop; }
			final Ref reference = _inventory.recipes().get(_ledger.cursor());
			final long started = System.nanoTime();
			final Captured exact = capture.read(reference);
			_captureNanos += System.nanoTime() - started;
			final var captured = exact.linked() == null ? exact.solo() : exact.linked().solo();
			final Frame fresh = frame(reference, exact, captured);
			if (_active != null && (!fresh.key().equals(_active.key()) || fresh.alias() != _active.alias()
				|| !java.util.Objects.equals(fresh.solo(), _active.solo()) || fresh.cells().size() != _active.cells().size()))
			{ throw new IOException("COURSE_FRONTIER_STOCK_MISMATCH"); }
			if (_active == null) { _active = fresh; }
			if (!_active.alias())
			{
				final int[] actions = actionIds(exact, captured);
				for (int index = 0; index < _active.cells().size(); index++)
				{
					final String reason = trainCell(workers, lanes, exact, captured, index, actions, boundary, progress);
					if (reason != null) { return reason; }
				}
			}
			save();
			_ledger.commit();
			accept(_active, true);
			_active = null;
			progress.accept();
		}
		return _ledger.terminal();
	}

	private String checkpointBoundary(CombatTrainingAdaptive.Boundary boundary, int count) throws IOException
	{
		if (!withinDeadline())
		{
			_ledger.finish("COURSE_DEADLINE");
			return _ledger.terminal();
		}
		final String reason = boundary.stopBefore(count);
		if ("COURSE_DEADLINE".equals(reason) || !withinDeadline())
		{
			_ledger.finish("COURSE_DEADLINE");
			return _ledger.terminal();
		}
		if ("DISK_BUDGET".equals(reason))
		{
			_ledger.finish("COURSE_DISK_CAP");
			return _ledger.terminal();
		}
		return reason;
	}

	private Frame frame(Ref reference, Captured exact, Fixture fixture) throws IOException
	{
		final boolean linked = reference.domain() == Domain.LINKED;
		final String actual = linked ? exact.linked() == null ? "" : exact.linked().fingerprint() : fixture.fingerprint();
		if (!actual.equals(reference.fingerprint()) || linked != (exact.linked() != null))
		{ throw new IOException("COURSE_CAPTURE_PIN_MISMATCH"); }
		final Identity identity;
		if (linked) { identity = null; }
		else
		{
			final var skills = new ArrayList<Skill>();
			skills.add(fixture.ordinaryAction());
			skills.addAll(fixture.skills());
			identity = new Identity(PhantomSimTactics.capture(fixture, fixture.move(-1)), skills);
		}
		final String key = linked ? actual : sceneKey(identity);
		if (_seen.contains(key)) { return new Frame(key, reference.domain(), identity, true, List.of()); }
		final var cells = new ArrayList<Cell>();
		final int actions = actionIds(exact, fixture).length;
		for (int hp = 0; hp <= 1; hp++)
		{
			for (int mp = 0; mp <= (fixture.mp() > 0 ? 1 : 0); mp++)
			{
				final var band = new ResourceBands(hp, mp);
				final Prior prior = _priorByCell.get(cellKey(key, band));
				final String unsupported = actions < 2 ? NO_ALTERNATIVE : hp == 0 && fixture.hp() <= 2 ? HP_BAND_UNREACHABLE : null;
				final var looks = new ArrayList<Look>();
				if (unsupported != null && prior == null) { looks.add(new Look(0, 0, new Verdict(Status.UNSUPPORTED, -1), unsupported)); }
				cells.add(new Cell(band, prior, looks));
			}
		}
		return new Frame(key, reference.domain(), identity, false, cells);
	}

	private String trainCell(PhantomCombatTrainingWorkers workers, IntSupplier lanes, Captured exact, Fixture fixture,
		int index, int[] actions, CombatTrainingAdaptive.Boundary boundary, CombatTrainingAdaptive.Progress progress) throws IOException
	{
		final Cell cell = _active.cells().get(index);
		if (!eligible(cell.verdict().status())) { return null; }
		final var observations = new ArrayList<List<Arm>>();
		BitSet survivors = CombatTrainingRace.all(actions.length);
		int round = 0;
		for (Look retained : cell.looks())
		{
			final var values = calculate(workers, lanes.getAsInt(), _ledger.cursor(), exact, fixture, cell.band(), round, retained.through(), survivors);
			observations.addAll(values.stream().map(Sampled::arms).toList());
			final var result = CombatTrainingRace.evaluate(observations, actions, survivors);
			final Look reproved = look(retained.through(), result, values);
			if (!retained.equals(reproved)) { throw new IOException("COURSE_FRONTIER_MODEL_REPLAY"); }
			survivors = result.survivors();
			round = retained.through();
		}
		while (eligible(cell.verdict().status()))
		{
			final int next = CombatTrainingRace.nextLook(round);
			final String stop = checkpointBoundary(boundary, next - round);
			if (stop != null) { return stop; }
			final long start = System.nanoTime();
			final var values = calculate(workers, lanes.getAsInt(), _ledger.cursor(), exact, fixture, cell.band(), round, next, survivors);
			_computeNanos += System.nanoTime() - start;
			if (!withinDeadline())
			{
				_ledger.finish("COURSE_DEADLINE");
				return _ledger.terminal();
			}
			observations.addAll(values.stream().map(Sampled::arms).toList());
			final var result = CombatTrainingRace.evaluate(observations, actions, survivors);
			cell.looks().add(look(next, result, values));
			save();
			survivors = result.survivors();
			round = next;
			progress.accept();
		}
		return null;
	}

	private List<Sampled> calculate(PhantomCombatTrainingWorkers workers, int lanes, int recipeOrdinal, Captured exact, Fixture fixture,
		ResourceBands band, int from, int until, BitSet survivors) throws IOException
	{
		final int arms = actionIds(exact, fixture).length;
		final long base = Long.parseUnsignedLong(_manifest.substring(0, 16), 16)
			^ ((long) recipeOrdinal << 32) ^ ((band.hp() * 2L + band.mp()) << 16);
		return workers.compute(IntStream.range(from, until).boxed().toList(), lanes, round ->
		{
			final long seed = exactSeed(base ^ round, fixture, band);
			final var list = new ArrayList<Arm>(java.util.Collections.nCopies(arms, null));
			if (exact.linked() != null)
			{
				final var pair = PhantomCombatLinkedTraining.compare(exact.linked(), seed);
				if (survivors.get(0)) { list.set(0, linkedArm(pair.ownerOnly(), pair.ownerOnly().ownerActions() == 0 ? -1 : 0)); }
				if (survivors.get(1)) { list.set(1, linkedArm(pair.coupled(), pair.coupled().linkedActions() == 0 ? -1 : 1)); }
				return new Sampled(round, seed, pair.startingHp(), pair.startingMp(), linkedArm(pair.ownerOnly(), 0),
					java.util.Collections.unmodifiableList(list));
			}
			PhantomCombatScalarTraining.Trial trial = null;
			for (int arm = survivors.nextSetBit(0); arm >= 0; arm = survivors.nextSetBit(arm + 1))
			{
				trial = PhantomCombatScalarTraining.compare(fixture, arm - 1, seed);
				list.set(arm, Arm.from(trial.candidate()));
			}
			if (trial == null) { throw new IllegalStateException("COURSE_EMPTY_RACE"); }
			return new Sampled(round, seed, trial.startingHp(), trial.startingMp(), Arm.from(trial.baseline()), java.util.Collections.unmodifiableList(list));
		});
	}

	private static int[] actionIds(Captured exact, Fixture fixture)
	{
		if (exact.linked() != null) { return new int[] { 0, 1 }; }
		return IntStream.range(0, fixture.skills().size() + 1).map(i -> fixture.move(i - 1).id()).toArray();
	}

	private static Arm linkedArm(PhantomCombatLinkedTraining.Result result, int action)
	{
		final var outcome = result.linkedEnd() == PhantomCombatLinkedTraining.End.DEATH
			? PhantomCombatScalarTraining.Outcome.DEATH : result.outcome();
		return new Arm(outcome, action, result.millis(), result.ownerHp(), result.ownerMp(), result.targetHp(),
			Math.toIntExact(result.activationItems() + result.upkeepItems() + result.food()), digest(result.toString()));
	}

	private static long exactSeed(long entry, Fixture fixture, ResourceBands band)
	{
		final var candidates = new SplittableRandom(entry);
		for (int i = 0; i < 256; i++)
		{
			final long seed = candidates.nextLong();
			final var resources = new SplittableRandom(seed);
			final double hp = Math.max(1, fixture.hp() * resources.nextDouble(0.18, 1));
			final double mp = fixture.mp() * resources.nextDouble(0.02, 1);
			if (PhantomSimTactics.resources(fixture, hp, mp).equals(band)) { return seed; }
		}
		throw new IllegalStateException("COURSE_NO_RESOURCE_DRAW");
	}

	private static Look look(int until, CombatTrainingRace.Decision decision, List<Sampled> blocks)
	{
		final long[] words = decision.survivors().toLongArray();
		return new Look(until, words.length == 0 ? 0 : words[0], decision.verdict(), digest(transcript(blocks)));
	}

	private static String transcript(List<Sampled> blocks)
	{
		final var text = new StringBuilder();
		for (Sampled block : blocks)
		{
			text.append(block.round()).append('\t').append(block.seed()).append('\t').append(block.hp()).append('\t').append(block.mp())
				.append('\t').append(block.basicOnly().encode());
			for (Arm arm : block.arms()) { text.append('\t').append(arm == null ? ZERO : arm.encode()); }
			text.append('\n');
		}
		return text.toString();
	}

	Map<String, Object> replay(int ordinal, Capture capture) throws Exception
	{
		if (ordinal < 0 || ordinal >= _ledger.cursor()) { throw new IOException("COURSE_REPLAY_REQUIRES_CLOSED_FIXTURE"); }
		final Ref reference = _inventory.recipes().get(ordinal);
		final Frame frame = decode(_ledger.closed().get(ordinal), reference);
		if (frame.alias()) { return Map.of("ordinal", ordinal, "fixture", frame.key(), "alias", true); }
		final Captured exact = capture.read(reference);
		final Fixture fixture = exact.linked() == null ? exact.solo() : exact.linked().solo();
		final int[] actions = actionIds(exact, fixture);
		final var cells = new ArrayList<Map<String, Object>>();
		try (var workers = new PhantomCombatTrainingWorkers(1))
		{
			for (Cell cell : frame.cells())
			{
				if (cell.inherited() != null || cell.verdict().status() == Status.UNSUPPORTED) { continue; }
				final var observations = new ArrayList<List<Arm>>();
				final var audit = new ArrayList<String>();
				int round = 0;
				BitSet survivors = CombatTrainingRace.all(actions.length);
				for (Look retained : cell.looks())
				{
					final var results = calculate(workers, 1, ordinal, exact, fixture, cell.band(), round, retained.through(), survivors);
					observations.addAll(results.stream().map(Sampled::arms).toList());
					final var decision = CombatTrainingRace.evaluate(observations, actions, survivors);
					if (!retained.equals(look(retained.through(), decision, results))) { throw new IOException("COURSE_CLOSED_MODEL_REPLAY"); }
					audit.add(transcript(results));
					survivors = decision.survivors();
					round = retained.through();
				}
				cells.add(Map.of("hpBand", cell.band().hp(), "mpBand", cell.band().mp(), "rounds", round,
					"verdict", cell.verdict().status().name(), "matchedTranscript", List.copyOf(audit)));
			}
		}
		return Map.of("ordinal", ordinal, "fixture", frame.key(), "domain", frame.domain().name(), "proof", digest(_ledger.closed().get(ordinal)),
			"source", "SIMULATED", "cells", cells);
	}

	private static boolean eligible(Status status) { return status == Status.TODO || status == Status.RUNNING; }

	private static String sceneKey(Identity identity) { return digest(identity.scene() + "\n" + identity.skills()); }

	private static String cellKey(String key, ResourceBands band) { return key + "/" + band.hp() + "/" + band.mp(); }

	private void save() throws IOException
	{
		final long start = System.nanoTime();
		_ledger.save(encode(_active));
		_commitNanos += System.nanoTime() - start;
	}

	private void accept(Frame frame, boolean closed) throws IOException
	{
		if (closed && frame.cells().stream().anyMatch(cell -> eligible(cell.verdict().status())))
		{ throw new IOException("COURSE_OPEN_SEGMENT"); }
		if (frame.alias() != _seen.contains(frame.key())) { throw new IOException("COURSE_SCENE_MEMBERSHIP"); }
		if (frame.alias()) { _aliases++; return; }
		_seen.add(frame.key());
		_committed += frame.rounds();
		if (frame.domain() == Domain.GRADED) { _gradedBlocks += frame.rounds(); }
		else { _linkedBlocks += frame.rounds(); }
		for (Cell cell : frame.cells())
		{
			if (cell.inherited() != null) { continue; }
			_knownCells++;
			final Verdict result = cell.verdict();
			_counts.merge(result.status(), 1, Integer::sum);
			if (result.status() == Status.UNSUPPORTED) { _unsupported.merge(cell.looks().getFirst().proof(), 1, Integer::sum); }
			if (!cell.looks().isEmpty() && result.status() != Status.UNSUPPORTED)
			{
				final int contenders = frame.solo() == null ? 2 : frame.solo().skills().size();
				_eliminated += contenders - Long.bitCount(cell.looks().getLast().survivors());
			}
			if (result.status() == Status.PREFERRED && frame.solo() != null) { _qualified.add(matched(frame.solo(), cell)); }
		}
	}

	private static Matched matched(Identity identity, Cell cell)
	{
		final int chosen = cell.verdict().preferred();
		final var path = new StringBuilder();
		int common = cell.rounds();
		for (Look look : cell.looks())
		{
			path.append(look.proof()).append('\n');
			if (Long.bitCount(look.survivors()) < identity.skills().size()) { common = Math.min(common, look.through()); }
		}
		return new Matched(identity.scene(), cell.band(), identity.skills(), chosen, common, digest(path.toString()));
	}

	private static String encode(Frame frame) throws IOException
	{
		final var text = new StringBuilder(frame.key()).append('\t').append(frame.domain()).append('\t')
			.append(frame.alias()).append('\t').append(encode(frame.solo())).append('\n');
		for (Cell cell : frame.cells())
		{
			text.append("C\t").append(cell.band().hp()).append('\t').append(cell.band().mp()).append('\t')
				.append(cell.inherited() == null ? ZERO : cell.inherited().proof()).append('\n');
			for (Look look : cell.looks())
			{
				text.append("L\t").append(look.through()).append('\t').append(Long.toUnsignedString(look.survivors(), 16)).append('\t')
					.append(look.verdict().status()).append('\t').append(look.verdict().preferred()).append('\t').append(look.proof()).append('\n');
			}
		}
		return text.toString();
	}

	private static String encode(Identity identity) throws IOException
	{
		if (identity == null) { return ZERO; }
		final var bytes = new ByteArrayOutputStream();
		try (var output = new DataOutputStream(bytes))
		{
			PhantomSimTactics.writeScene(output, identity.scene());
			output.writeByte(identity.skills().size());
			for (Skill skill : identity.skills()) { PhantomSimTactics.writeSkill(output, skill); }
		}
		return Base64.getEncoder().encodeToString(bytes.toByteArray());
	}

	private static Identity identity(String value) throws IOException
	{
		if (ZERO.equals(value)) { return null; }
		try (var input = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value))))
		{
			final Scene scene = PhantomSimTactics.readScene(input);
			final int range = input.readUnsignedByte();
			if (range < 1 || range > 64 || scene.profile() != PhantomSimTactics.Profile.GRADED_SOLO_PVE)
			{ throw new IOException("COURSE_IDENTITY_BOUNDS"); }
			final var skills = new ArrayList<Skill>(range);
			for (int i = 0; i < range; i++) { skills.add(PhantomSimTactics.readSkill(input)); }
			if (input.read() != -1 || skills.getFirst().id() != 0 || skills.stream().map(Skill::id).distinct().count() != range)
			{ throw new IOException("COURSE_IDENTITY_TRAILING_DATA"); }
			return new Identity(scene, skills);
		}
	}

	private Frame decode(String data, Ref reference) throws IOException
	{
		try
		{
			final List<String> lines = data.lines().toList();
			final String[] header = lines.getFirst().split("\t", -1);
			if (header.length != 4 || !header[0].matches("[a-f0-9]{64}") || !reference.domain().name().equals(header[1]))
			{ throw new IOException("COURSE_SEGMENT_HEADER"); }
			final String key = header[0];
			final Domain domain = reference.domain();
			final Identity scene = identity(header[3]);
			if (domain == Domain.GRADED ? scene == null || !sceneKey(scene).equals(key) : scene != null || !reference.fingerprint().equals(key))
			{ throw new IOException("COURSE_SEGMENT_SCENE"); }
			final boolean alias = Boolean.parseBoolean(header[2]);
			final var cells = new ArrayList<Cell>();
			final var bands = new HashSet<ResourceBands>();
			for (String line : lines.subList(1, lines.size()))
			{
				final String[] row = line.split("\t", -1);
				if (row.length == 4 && row[0].equals("C"))
				{
					final var band = new ResourceBands(Integer.parseInt(row[1]), Integer.parseInt(row[2]));
					final Prior prior = _priorByCell.get(cellKey(key, band));
					if (alias || !bands.add(band) || !(prior == null ? ZERO : prior.proof()).equals(row[3]))
					{ throw new IOException("COURSE_SEGMENT_BAND"); }
					cells.add(new Cell(band, prior, new ArrayList<>()));
				}
				else if (row.length == 6 && row[0].equals("L") && !cells.isEmpty())
				{
					final Cell cell = cells.getLast();
					final int count = scene == null ? 2 : scene.skills().size();
					final var look = new Look(Integer.parseInt(row[1]), Long.parseUnsignedLong(row[2], 16),
						new Verdict(Status.valueOf(row[3]), Integer.parseInt(row[4])), row[5]);
					checkLook(cell, look, count);
					cell.looks().add(look);
				}
				else { throw new IOException("COURSE_SEGMENT_ROW"); }
			}
			final var frame = new Frame(key, domain, scene, alias, cells);
			if ((!alias && cells.size() != 2 && cells.size() != 4) || !encode(frame).equals(data))
			{ throw new IOException("COURSE_SEGMENT_FRAME"); }
			return frame;
		}
		catch (IllegalArgumentException | java.util.NoSuchElementException error) { throw new IOException("COURSE_SEGMENT_VALUE", error); }
	}

	private static void checkLook(Cell cell, Look look, int contenders) throws IOException
	{
		if (cell.inherited() != null || !eligible(cell.verdict().status())) { throw new IOException("COURSE_SEGMENT_ALREADY_TERMINAL"); }
		final Status state = look.verdict().status();
		final long allowed = cell.looks().isEmpty() ? contenders == 64 ? -1L : (1L << contenders) - 1 : cell.looks().getLast().survivors();
		final int chosen = look.verdict().preferred();
		if (state == Status.UNSUPPORTED)
		{
			if (!cell.looks().isEmpty() || look.through() != 0 || look.survivors() != 0 || chosen != -1
				|| !List.of(NO_ALTERNATIVE, HP_BAND_UNREACHABLE).contains(look.proof()))
			{ throw new IOException("COURSE_SEGMENT_UNSUPPORTED"); }
		}
		else if (look.through() != CombatTrainingRace.nextLook(cell.rounds()) || !look.proof().matches("[a-f0-9]{64}")
			|| (look.survivors() & ~allowed) != 0
			|| (state == Status.PREFERRED ? chosen < 0 || chosen >= contenders || (1L << chosen) != look.survivors() : chosen != -1)
			|| !List.of(Status.RUNNING, Status.PREFERRED, Status.EQUIVALENT, Status.BUDGET_INCONCLUSIVE).contains(state)
			|| (state == Status.RUNNING && (look.through() == ROUNDS || Long.bitCount(look.survivors()) < 2)))
		{ throw new IOException("COURSE_SEGMENT_LOOK"); }
	}

	long pairs() { return _committed + (_active == null ? 0 : _active.rounds()); }
	long disk() { return _disk; }
	long storage() { return _ledger.bytes(); }
	boolean withinDeadline() { return CombatTrainingAdaptive.withinDeadline(_clock, _start, _start.plus(DEADLINE)); }

	Map<String, Object> status(boolean paused)
	{
		final Map<String, Object> out = new TreeMap<>();
		out.put("version", VERSION);
		out.put("plan", _manifest);
		out.put("cutoff", _binding);
		out.put("startedUtc", _start.toString());
		out.put("targetUtc", _start.plus(TARGET).toString());
		out.put("deadlineUtc", _start.plus(DEADLINE).toString());
		out.put("terminal", _ledger.terminal() == null ? ZERO : _ledger.terminal());
		out.put("gradedProposals", _inventory.gradedProposals());
		out.put("linkedProposals", _inventory.linkedProposals());
		out.put("refusedProposals", _inventory.refused());
		out.put("recipeAliases", _inventory.repeated());
		out.put("exactSceneAliases", _aliases);
		out.put("fixtureCount", _inventory.recipes().size());
		out.put("fixtureCursor", _ledger.cursor());
		out.put("notProjectedFixtures", _inventory.recipes().size() - _ledger.cursor() - (_active == null ? 0 : 1));
		out.put("inheritedCells", _prior.size());
		out.put("inheritedPairedBlocks", _prior.stream().mapToLong(Prior::blocks).sum());
		out.put("pairedBlocks", pairs());
		out.put("linkedPairedBlocks", _linkedBlocks);
		out.put("gradedPairedBlocks", _gradedBlocks);
		out.put("pairUpperBound", remainingUpper() + pairs());
		out.put("frozenPairCeiling", _maxBlocks);
		out.put("eliminatedTacticsInClosedCells", _eliminated);
		out.put("diskLimit", _disk);
		out.put("checkpointSegmentBytes", storage());
		out.put("elapsedMillis", Math.max(0, Duration.between(_start, _clock.instant()).toMillis()));
		out.put("computeMillis", _computeNanos / 1_000_000);
		out.put("captureMillis", _captureNanos / 1_000_000);
		out.put("commitMillis", _commitNanos / 1_000_000);
		out.put("projectionStatus", _ledger.terminal() == null ? "DURABLE_PREFIX" : _ledger.terminal().equals("COURSE_COMPLETE") ? "COMPLETE" : "CUT_OFF_NOT_TRAINED");
		final var counts = new TreeMap<String, Integer>();
		for (Status status : Status.values()) { counts.put(status.name(), _counts.getOrDefault(status, 0)); }
		for (Prior prior : _prior) { counts.merge(prior.verdict().status().name(), 1, Integer::sum); }
		out.put("cellCount", _knownCells + _prior.size() + (_active == null ? 0 : _active.cells().stream().filter(cell -> cell.inherited() == null).count()));
		if (_active != null)
		{
			final boolean cut = _ledger.terminal() != null;
			for (Cell cell : _active.cells())
			{
				if (cell.inherited() != null) { continue; }
				final Status st = cell.verdict().status();
				counts.merge(eligible(st) && cut ? Status.CUT_OFF_NOT_TRAINED.name()
					: eligible(st) && paused ? Status.PAUSED.name() : st.name(), 1, Integer::sum);
			}
			out.put("frontier", _inventory.recipes().get(_ledger.cursor()).encode());
		}
		out.put("outcomes", counts);
		out.put("unsupportedMechanics", Map.copyOf(_unsupported));
		return out;
	}

	long remainingUpper()
	{
		if (_ledger.terminal() != null) { return 0; }
		final long pending = _inventory.recipes().size() - _ledger.cursor() - (_active == null ? 0 : 1);
		return Math.min(_maxBlocks - pairs(), pending * BANDS * ROUNDS + (_active == null ? 0
			: _active.cells().stream().filter(cell -> eligible(cell.verdict().status())).mapToInt(cell -> ROUNDS - cell.rounds()).sum()));
	}

	Map<String, Object> publish(Path directory, String stock, String input, String artifact, long available) throws IOException
	{
		final var rows = new ArrayList<>(_qualified);
		long graded = _gradedBlocks + _prior.stream().mapToLong(Prior::blocks).sum();
		if (_ledger.terminal() != null && _active != null && _active.solo() != null)
		{
			graded += _active.rounds();
			for (Cell cell : _active.cells())
			{
				if (cell.inherited() == null && cell.verdict().status() == Status.PREFERRED) { rows.add(matched(_active.solo(), cell)); }
			}
		}
		final var snapshot = PhantomSimTactics.MatchedSnapshot.course(stock, input, artifact, _binding, _manifest, _ledger.proof(), _start, graded, rows);
		final String hash = snapshot.publish(directory, available);
		return Map.of("source", snapshot.source().name(), "version", snapshot.version(), "sha256", hash, "stock", stock,
			"pairedBlocks", graded, "qualifiedExactBands", rows.size(), "plan", _manifest, "checkpoint", snapshot.checkpoint());
	}
}
