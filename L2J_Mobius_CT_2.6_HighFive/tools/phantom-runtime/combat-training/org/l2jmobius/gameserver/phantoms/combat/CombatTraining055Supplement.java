package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Actor;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Captured;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Regime;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Header;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Row;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** A sealed-source reader and a bounded independent 055 trainer, each on its own DB-free classpath. */
public final class CombatTraining055Supplement
{
	private static final String TASK = "PHANTOM-AUTO-SHOT-AND-RESERVE-LEARNING-055";
	private static final String SOURCE_SCHEMA = "combat-sim-reserve-source/055/1";
	private static final String PROOF_SCHEMA = "combat-sim-reserve-proof/055/1";
	private static final String SOURCE_SUFFIX = ".reserve-source";
	private static final String PROOF_SUFFIX = ".reserve-proof";
	private static final int MAX_SOURCE_BYTES = 32 * 1024;
	private static final int MAX_PROOF_BYTES = 256 * 1024;
	private static final int BLOCK_LIMIT = 8192;
	private static final int LANES = 4;
	private static final Duration DURATION = Duration.ofMinutes(30);
	private static final Bands DEMAND_BANDS = new Bands(1, 1);
	private static final Pattern HASH = Pattern.compile("[a-f0-9]{64}");

	record SceneKey(Actor actor, Recipe recipe) { }
	private record Frame(int ordinal, String phase, String header, String hash) { }
	record Scene(SceneKey key, int ordinal, String capture, String frame, int demand, String origin, boolean magic) { }
	private record Source(List<Scene> scenes, String[] facts, String exact) { }
	record Shots(Mode mode, int uses, boolean auto, boolean charged) { }
	record Cell(Scene scene, boolean prepares, Shots physical, Shots magic) { }
	record CapturedCell(Fixture fixture, String portable, Regime regime) { }
	private record Round(List<Arm> arms, BitSet charged) { }
	record Result(Status status, int preferred, int rounds, int charged, int winnerCharged, String looks, String qualification) { }

	private CombatTraining055Supplement() { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length < 3) { throw new IOException("SUPPLEMENT_055_ARGUMENTS"); }
			final Path dist = plain(Path.of(args[1]));
			final Path scratch = plain(Path.of(args[2]));
			final Path stock = plain(dist.resolve("tools/combat-training/stock"));
			checkScratch(scratch, dist, stock);
			if (args[0].equals("verify-source") && args.length <= 4)
			{
				verifySource(dist, scratch, args.length == 4 ? Path.of(args[3]).toAbsolutePath().normalize() : null);
			}
			else if (args[0].equals("run") && args.length == 4) { run(dist, stock, scratch, args[3]); }
			else { throw new IOException("SUPPLEMENT_055_ARGUMENTS"); }
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError error) { error.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static Path plain(Path path) throws IOException
	{
		final Path value = path.toAbsolutePath().normalize();
		if (!value.equals(value.toRealPath()) || !Files.isDirectory(value, NOFOLLOW_LINKS))
		{ throw new IOException("SUPPLEMENT_055_ROOT"); }
		return value;
	}

	private static void checkScratch(Path scratch, Path dist, Path stock) throws IOException
	{
		final Path marker = scratch.resolve(".codex-owned.json");
		if (scratch.getParent() == null || scratch.getParent().getFileName() == null || !scratch.getParent().getFileName().toString().equals(TASK)
			|| scratch.startsWith(dist) || dist.startsWith(scratch) || !Files.isRegularFile(marker, NOFOLLOW_LINKS)
			|| !Path.of("").toRealPath().equals(stock) || Runtime.version().feature() != 25 || Runtime.getRuntime().maxMemory() > 2048 * CombatTraining053Course.MIB)
		{ throw new IOException("SUPPLEMENT_055_REQUIRES_OWNED_RUN_AND_STOCK_CWD"); }
		final String contents = read(marker, 4096);
		if (!singleProperty(contents, "project", "PhantomWorld") || !singleProperty(contents, "task", TASK)
			|| !singleProperty(contents, "run", scratch.getFileName().toString()) || !singleProperty(contents, "absolute_root", scratch.toString()))
		{ throw new IOException("SUPPLEMENT_055_SCRATCH_OWNER"); }
	}

	private static boolean singleProperty(String text, String name, String value)
	{
		final String encoded = value.replace("\\", "\\\\").replace("\"", "\\\"");
		final var field = Pattern.compile("(?m)^\\s*\"" + name + "\"\\s*:\\s*\"(.*)\"\\s*,?\\s*$").matcher(text);
		return field.find() && encoded.equals(field.group(1)) && !field.find();
	}

	/** Runs with the same sealed core, stock and helper that the 054 export verified. */
	private static void verifySource(Path dist, Path scratch, Path observedDemand) throws Exception
	{
		final Path sealedDemand = dist.resolve("tools/combat-training-053/demand.tsv");
		if (observedDemand != null && (!scratch.equals(observedDemand.getParent()) || !Files.isRegularFile(observedDemand, NOFOLLOW_LINKS)
			|| !observedDemand.equals(observedDemand.toRealPath())))
		{ throw new IOException("SUPPLEMENT_055_DEMAND_SCOPE"); }
		final var verified = CombatTraining053Course.verifyForExport(dist);
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(verified.stock()));
		final var sourceFrames = new HashMap<SceneKey, Frame>();
		final var closed = verified.ledger().closed();
		for (int ordinal = 0; ordinal < closed.size(); ordinal++)
		{
			final String frame = closed.get(ordinal);
			if (!frame.startsWith("CAPTURED\t")) { continue; }
			final String head = frame.substring(0, frame.indexOf('\n'));
			final var fields = head.split("\t", -1);
			final var slot = verified.plan().slots().get(ordinal);
			final var recipe = new Recipe(Integer.parseInt(fields[7]), Integer.parseInt(fields[8]));
			sourceFrames.putIfAbsent(new SceneKey(slot.actor(), recipe), new Frame(ordinal, slot.phase().name(), head, digest(frame)));
		}
		final var selected = new ArrayList<Scene>();
		final var visited = new HashSet<SceneKey>();
		if (observedDemand != null)
		{ select(generator, sourceFrames, observedDemand, "CURRENT_BARTZ_049_DEMAND", visited, selected); }
		select(generator, sourceFrames, sealedDemand, "SEALED_053_DEMAND_FALLBACK", visited, selected);
		final var header = verified.header();
		final var source = new StringBuilder(SOURCE_SCHEMA).append('\n');
		line(source, "H", header.source(), header.stock(), header.artifacts(), header.inputs(), header.plan(), header.coverage(),
			header.launch(), header.terminalProof(), header.terminal(), header.started(), header.published(), header.sourcePublicationSha(),
			header.slots(), header.closed(), verified.availableIndexBytes(), CombatTraining053Course.sha(sealedDemand),
			observedDemand == null ? "-" : CombatTraining053Course.sha(observedDemand));
		for (Scene scene : selected)
		{
			line(source, "S", scene.key().actor().classId(), scene.key().actor().level(), scene.key().recipe().weapon(), scene.key().recipe().npc(),
				scene.ordinal(), scene.capture(), scene.frame(), scene.demand(), scene.origin(), scene.magic());
		}
		final Path path = immutable(scratch, SOURCE_SUFFIX, source.toString(), MAX_SOURCE_BYTES);
		System.out.printf("VERIFIED_055_SOURCE file=%s scenes=%d bands=1/1 currentDemand=%s%n", path, selected.size(), observedDemand != null);
	}

	private static void select(PhantomCombatScenarioGenerator generator, Map<SceneKey, Frame> frames, Path demand, String origin,
		HashSet<SceneKey> visited, List<Scene> selected) throws Exception
	{
		int ordinary = (int) selected.stream().filter(scene -> !scene.magic()).count();
		boolean magic = selected.stream().anyMatch(Scene::magic);
		for (var row : CombatTraining053Plan.readDemand(demand))
		{
			if (ordinary == 3 && magic) { break; }
			final var key = new SceneKey(row.actor(), row.recipe());
			final var frame = frames.get(key);
			if (frame == null || !visited.add(key)) { continue; }
			final var fields = frame.header().split("\t", -1);
			if (!supportedStockFamily(fields[11]) || !fields[14].equals("0") || !fields[15].equals("0") || !fields[19].contains(",")) { continue; }
			final boolean hasMagic = !fields[21].contains("SPS=NO_SUPPORTED_ACTION_FOR_STOCK_CHARGE") && fields[20].contains("SPS=Reserve");
			if (hasMagic ? magic : ordinary == 3) { continue; }
			audit(key, (player, target) ->
			{
				final Fixture fixture = PhantomShotAwareCombatTraining.capture(generator, player, target);
				final var moves = moves(fixture);
				final String sourceKey = frame.ordinal() + "\t" + frame.phase() + "\t" + key.actor().classId() + "\t" + key.actor().level();
				final var reconstructed = CombatTraining053Course.header(sourceKey, new Captured(key.recipe(), fixture, List.of()),
					Integer.parseInt(fields[6]), moves).split("\t", -1);
				if (!Arrays.equals(fields, 0, 23, reconstructed, 0, 23)) { throw new IOException("SUPPLEMENT_055_SEALED_RECAPTURE"); }
				return null;
			});
			selected.add(new Scene(key, frame.ordinal(), fields[5], frame.hash(), row.count(), origin, hasMagic));
			if (hasMagic) { magic = true; }
			else { ordinary++; }
		}
	}

	private static boolean supportedStockFamily(String name)
	{
		return switch (WeaponType.valueOf(name))
		{
			case SWORD, BLUNT, DAGGER, ANCIENTSWORD, RAPIER -> true;
			default -> false;
		};
	}

	static <T> T audit(SceneKey key, StockCombatTrainingCapture.StockRead<T> action) throws Exception
	{
		final var template = ItemData.getInstance().getTemplate(key.recipe().weapon());
		final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(key.actor().classId()), key.actor().level());
		final var weapon = PhantomCombatStockLoadout.describe(template instanceof Weapon item ? item : null, expertise);
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit053(key.actor().classId(), key.actor().level(),
			weapon, key.recipe().npc(), action));
	}

	static List<Move> moves(Fixture fixture)
	{
		return new TreeMap<>(fixture.actions()).values().stream().map(PhantomShotAwareCombatTraining.Action::move).toList();
	}

	/** Runs on the candidate trainer and core, without putting its classes on the sealed verification classpath. */
	private static void run(Path dist, Path stock, Path scratch, String sourceSha) throws Exception
	{
		final Source source = readSource(dist, scratch, sourceSha);
		final var plan = plan(source.scenes());
		if (plan.isEmpty() || plan.size() > PhantomShotSimIndex.RESERVE_MAX_CELLS) { throw new IOException("SUPPLEMENT_055_PLAN_SIZE"); }
		final Instant started = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		final long deadline = System.nanoTime() + DURATION.toNanos();
		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
		final var evidence = new StringBuilder();
		for (int index = 0; index < plan.size(); index++)
		{
			final Cell cell = plan.get(index);
			line(evidence, "P", index, cell.scene().ordinal(), cell.scene().frame(), DEMAND_BANDS.hp(), DEMAND_BANDS.mp(),
				cell.prepares(), cell.physical(), cell.magic());
		}
		int closed = 0, blocks = 0, charged = 0;
		final var counts = new EnumMap<Status, Integer>(Status.class);
		final var qualifiedModes = new EnumMap<Mode, Integer>(Mode.class);
		final var rows = new ArrayList<Row>();
		String cutoff = "-";
		try (var workers = new PhantomCombatTrainingWorkers(LANES))
		{
			for (int index = 0; index < plan.size(); index++)
			{
				if (System.nanoTime() - deadline >= 0) { cutoff = "DEADLINE"; break; }
				if (blocks + 64 > BLOCK_LIMIT) { cutoff = "BLOCK_LIMIT"; break; }
				final Cell cell = plan.get(index);
				final CapturedCell captured;
				try { captured = capture(generator, cell); }
				catch (IllegalArgumentException refusal)
				{
					line(evidence, "C", index, Status.UNSUPPORTED, -1, 0, 0, 0, CombatTrainingCurriculum.reason(refusal.getMessage()));
					counts.merge(Status.UNSUPPORTED, 1, Integer::sum);
					closed++;
					continue;
				}
				final List<Move> moves = moves(captured.fixture());
				final var key = captured.regime().key(cell.scene().key().actor().classId(), cell.scene().key().actor().level(),
					cell.scene().key().recipe().weapon(), cell.scene().key().recipe().npc(), captured.portable(), DEMAND_BANDS);
				final Result result = compare(workers, captured, key, moves, deadline);
				blocks += result.rounds();
				charged += result.charged();
				final var witness = new StringBuilder();
				line(witness, "C", index, result.status(), result.preferred(), result.rounds(), result.charged(), result.winnerCharged(),
					key.mechanics(), shotEvidence(captured.regime().physical()), shotEvidence(captured.regime().magic()),
					moves.stream().map(Move::skill).toList(), result.looks());
				evidence.append(witness);
				if (result.status() == Status.RUNNING) { cutoff = "DEADLINE"; break; }
				counts.merge(result.status(), 1, Integer::sum);
				closed++;
				if (result.status() == Status.PREFERRED && result.winnerCharged() > 0)
				{
					final var actions = moves.stream().map(Move::skill).toList();
					rows.add(new Row(key, actions, actions.get(result.preferred()), index, 0, result.rounds(), result.winnerCharged(),
						cell.scene().frame(), digest(witness.toString())));
					if (cell.physical().mode() != Mode.NONE) { qualifiedModes.merge(cell.physical().mode(), 1, Integer::sum); }
					if (cell.magic().mode() != Mode.NONE) { qualifiedModes.merge(cell.magic().mode(), 1, Integer::sum); }
				}
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		final Instant published = Instant.now();
		final String terminal = closed == plan.size() ? "SUPPLEMENT_COMPLETE" : "SUPPLEMENT_CUTOFF";
		final var proof = new StringBuilder(PROOF_SCHEMA).append('\n');
		line(proof, "T", terminal, cutoff, started, published, started.plus(DURATION), LANES, plan.size(), closed, BLOCK_LIMIT, blocks, charged,
			rows.size(), counts, qualifiedModes, PhantomReserveShots055.MODEL, PhantomShotSimIndex.RESERVE_POLICY, sourceSha);
		proof.append(source.exact()).append(evidence);
		final var facts = source.facts();
		final long availableBytes = Long.parseLong(facts[15]) - installedSupplementBytes(dist.resolve("learned/combat-training-055"));
		if (availableBytes <= proof.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
		{ throw new IOException("SUPPLEMENT_055_LEARNED_DISK_CAP"); }
		final Path proofFile = immutable(scratch, PROOF_SUFFIX, proof.toString(), MAX_PROOF_BYTES);
		final String proofSha = CombatTraining053Course.sha(proofFile);
		final var header = new Header(facts[1], facts[2], facts[3], facts[4], facts[5], facts[6], facts[7], proofSha, terminal, started,
			published, facts[12], plan.size(), closed, true);
		final Path indexFile = PhantomShotSimIndex.publish(scratch, header, rows, availableBytes - Files.size(proofFile));
		final String indexSha = CombatTraining053Course.sha(indexFile);
		final var index = PhantomShotSimIndex.open(indexFile, indexSha, true);
		if (!proof.toString().equals(read(proofFile, MAX_PROOF_BYTES)) || !header.equals(index.header()) || rows.size() != index.rowCount())
		{ throw new IOException("SUPPLEMENT_055_COLD_READBACK"); }
		for (Row row : rows)
		{
			if (!row.equals(index.lookup(row.key(), row.actions()).row())) { throw new IOException("SUPPLEMENT_055_COLD_ROW"); }
		}
		System.out.printf("COLD_055 terminal=%s cutoff=%s cells=%d/%d blocks=%d charged=%d lanes=%d rows=%d modes=%s counts=%s proof=%s index=%s%n",
			terminal, cutoff, closed, plan.size(), blocks, charged, LANES, rows.size(), qualifiedModes, counts, proofFile, indexFile);
	}

	private static Source readSource(Path dist, Path scratch, String sha) throws Exception
	{
		if (!HASH.matcher(sha).matches()) { throw new IOException("SUPPLEMENT_055_SOURCE_SHA"); }
		final Path path = scratch.resolve(sha + SOURCE_SUFFIX);
		final String exact = read(path, MAX_SOURCE_BYTES);
		if (!sha.equals(digest(exact))) { throw new IOException("SUPPLEMENT_055_SOURCE_BYTES"); }
		final var lines = exact.lines().toList();
		if (lines.size() < 2 || lines.size() > 6 || !lines.getFirst().equals(SOURCE_SCHEMA)) { throw new IOException("SUPPLEMENT_055_SOURCE_SCHEMA"); }
		final var facts = lines.get(1).split("\t", -1);
		if (facts.length != 18 || !facts[0].equals("H")) { throw new IOException("SUPPLEMENT_055_SOURCE_HEADER"); }
		final var header = new Header(facts[1], facts[2], facts[3], facts[4], facts[5], facts[6], facts[7], facts[8], facts[9], Instant.parse(facts[10]),
			Instant.parse(facts[11]), facts[12], Integer.parseInt(facts[13]), Integer.parseInt(facts[14]));
		PhantomShotSimIndex.validateHeader(header);
		final Path corpus = dist.resolve("learned/combat-training-053");
		final String publication = read(corpus.resolve("publication-" + header.terminalProof() + ".tsv"), CombatTraining053Publication.MAX_BYTES);
		if (!header.sourcePublicationSha().equals(digest(publication)))
		{ throw new IOException("SUPPLEMENT_055_SOURCE_PUBLICATION_CHANGED"); }
		final var publishedRows = CombatTrainingCourseLedger.checked(publication).lines().toList();
		final var scenes = new ArrayList<Scene>();
		final var ordinals = new HashSet<Integer>();
		for (String line : lines.subList(2, lines.size()))
		{
			final var row = line.split("\t", -1);
			if (row.length != 11 || !row[0].equals("S") || !HASH.matcher(row[6]).matches() || !HASH.matcher(row[7]).matches()
				|| !List.of("CURRENT_BARTZ_049_DEMAND", "SEALED_053_DEMAND_FALLBACK").contains(row[9]) || !List.of("true", "false").contains(row[10]))
			{ throw new IOException("SUPPLEMENT_055_SOURCE_SCENE"); }
			final var key = new SceneKey(new Actor(Integer.parseInt(row[1]), Integer.parseInt(row[2])),
				new Recipe(Integer.parseInt(row[3]), Integer.parseInt(row[4])));
			final int ordinal = Integer.parseInt(row[5]), demand = Integer.parseInt(row[8]);
			if (ordinal < 0 || ordinal >= header.closed() || !ordinals.add(ordinal) || demand <= 0)
			{ throw new IOException("SUPPLEMENT_055_SOURCE_ORDINAL"); }
			final var scene = new Scene(key, ordinal, row[6], row[7], demand, row[9], Boolean.parseBoolean(row[10]));
			checkSourceFrame(corpus, publishedRows.get(ordinal + 1), scene);
			scenes.add(scene);
		}
		return new Source(List.copyOf(scenes), facts, exact);
	}

	private static void checkSourceFrame(Path corpus, String published, Scene scene) throws IOException
	{
		final var row = published.split("\t", -1);
		final var key = scene.key();
		if (row.length != 11 || !row[0].equals("S") || !row[1].equals(Integer.toString(scene.ordinal())) || !row[5].equals("PROJECTED")
			|| !row[3].equals(Integer.toString(key.actor().classId())) || !row[4].equals(Integer.toString(key.actor().level())) || !row[6].equals(scene.frame()))
		{ throw new IOException("SUPPLEMENT_055_SOURCE_FRAME"); }
		final var file = corpus.resolve("segments").resolve(String.format(java.util.Locale.ROOT, "%05d.tsv", scene.ordinal()));
		final String sealed = CombatTrainingCourseLedger.checked(read(file, CombatTrainingCourseLedger.MAX_FRAME_BYTES));
		final String frame = sealed.substring(sealed.indexOf('\n') + 1);
		final var capture = frame.substring(0, frame.indexOf('\n')).split("\t", -1);
		if (!digest(frame).equals(scene.frame()) || !capture[0].equals("CAPTURED") || !capture[5].equals(scene.capture())
			|| !capture[7].equals(Integer.toString(key.recipe().weapon())) || !capture[8].equals(Integer.toString(key.recipe().npc())))
		{ throw new IOException("SUPPLEMENT_055_SOURCE_FRAME_CAPTURE"); }
	}

	private static List<Cell> plan(List<Scene> scenes)
	{
		final var plan = new ArrayList<Cell>();
		final var none = new Shots(Mode.NONE, 0, false, false);
		final int abundant = PhantomReserveShots055.ABUNDANT_USES;
		final var soul = new Shots(Mode.SS, abundant, true, false);
		for (Scene scene : scenes)
		{
			plan.add(new Cell(scene, true, soul, none));
			plan.add(new Cell(scene, true, new Shots(Mode.SS, abundant, true, true), none));
			plan.add(new Cell(scene, true, new Shots(Mode.SS, 2, true, false), none));
			plan.add(new Cell(scene, false, soul, none));
			if (scene.magic())
			{
				final var spirit = new Shots(Mode.SPS, abundant, true, false);
				plan.add(new Cell(scene, true, none, spirit));
				plan.add(new Cell(scene, true, none, new Shots(Mode.BSS, abundant, true, false)));
				plan.add(new Cell(scene, true, none, new Shots(Mode.BSS, 2, true, true)));
				plan.add(new Cell(scene, true, soul, spirit));
			}
		}
		return List.copyOf(plan);
	}

	static CapturedCell capture(PhantomCombatScenarioGenerator generator, Cell cell) throws Exception
	{
		return audit(cell.scene().key(), (player, target) ->
		{
			final var legacy = PhantomShotAwareCombatTraining.capture(generator, player, target);
			if (!legacy.fingerprint().equals(cell.scene().capture())) { throw new IOException("SUPPLEMENT_055_CANDIDATE_SOURCE_CHANGED"); }
			final var fixture = PhantomShotAwareCombatTraining.capture(generator, player, target, true);
			if (!PhantomReserveShots055.supported(fixture.scalar().basic().family()) || fixture.actions().size() < 2)
			{ throw new IllegalArgumentException("NO_SUPPORTED_RESERVE_ALTERNATIVE"); }
			final String portable = PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player);
			if (portable == null) { throw new IllegalArgumentException("NONPORTABLE_RESERVE_BOOK"); }
			final var owner = (PhantomNativeWorkScope) player.getNativeWorkOwner();
			owner.requireOffensiveShots(cell.prepares());
			final var physical = install(player, fixture, cell.physical());
			final var magic = install(player, fixture, cell.magic());
			final var facts = PhantomPaidCombatProjection.mechanical(player, target, fixture.scalar(), 0, true);
			if (!fixture.fingerprint().equals(facts.fingerprint()) || !portable.equals(PhantomPaidCombatProjection.portableFingerprint(facts.fingerprint(), player)))
			{ throw new IOException("SUPPLEMENT_055_NEUTRAL_CAPTURE_CHANGED_WITH_STOCK"); }
			final var regime = PhantomReserveShots055.capture(player, player.getActiveWeaponInstance(), player.getActiveWeaponItem(), owner, facts);
			if (regime == null || regime.prepares() != cell.prepares() || regime.physical().item() != physical || regime.magic().item() != magic
				|| !matches(regime.physical(), cell.physical()) || !matches(regime.magic(), cell.magic()))
			{ throw new IOException("SUPPLEMENT_055_NATIVE_STOCK_CAPTURE_MISMATCH"); }
			return new CapturedCell(fixture, portable, regime);
		});
	}

	static Item install(Player player, Fixture fixture, Shots shots) throws IOException
	{
		if (shots.mode() == Mode.NONE) { return null; }
		final var reserve = fixture.stock().get(shots.mode());
		if (reserve == null || fixture.gaps().containsKey(shots.mode())) { throw new IllegalArgumentException("NO_SUPPORTED_ACTION_FOR_STOCK_CHARGE"); }
		final var item = new Item(reserve.item()) { @Override public void updateDatabase(boolean force) { } };
		final long count = (long) reserve.price() * shots.uses();
		item.setCount(count + (shots.charged() ? reserve.price() : 0));
		if (player.getInventory().addItem(ItemProcessType.REWARD, item, player, null) != item)
		{ throw new IOException("SUPPLEMENT_055_PRIVATE_STOCK_REFUSED"); }
		if (shots.auto()) { player.addAutoSoulShot(item.getId()); }
		if (shots.charged())
		{
			final var handler = ItemHandler.getInstance().getHandler(item.getEtcItem());
			if (handler == null || !handler.onItemUse(player, item, false) || item.getCount() != count)
			{ throw new IOException("SUPPLEMENT_055_NATIVE_PREPAY_MISMATCH"); }
		}
		return item;
	}

	static boolean matches(PhantomReserveShots055.Stock stock, Shots requested)
	{
		if (!stock.mode().name().equals(requested.mode().name())) { return false; }
		final var state = stock.state();
		return state == null ? requested.mode() == Mode.NONE : state.auto() == requested.auto() && state.charged() == requested.charged()
			&& state.count() == (long) state.cost() * requested.uses();
	}

	private static String shotEvidence(PhantomReserveShots055.Stock stock)
	{
		final var state = stock.state();
		return state == null ? DirectShot.NONE.name() : stock.mode() + "/" + stock.itemId() + "/" + state.cost() + "/" + state.count() + "/" + stock.flags();
	}

	private static Result compare(PhantomCombatTrainingWorkers workers, CapturedCell captured, Key key, List<Move> moves, long deadline) throws IOException
	{
		return compare(workers, captured, key, moves, deadline, LANES);
	}

	static Result compare(PhantomCombatTrainingWorkers workers, CapturedCell captured, Key key, List<Move> moves, long deadline, int lanes) throws IOException
	{
		return compare(workers, captured, key, moves, deadline, lanes, PhantomShotSimIndex.RESERVE_POLICY, 0);
	}

	static Result compareDirect(PhantomCombatTrainingWorkers workers, CapturedCell captured, Key key, List<Move> moves, long deadline, int lanes) throws IOException
	{
		// Sample within the resource envelope where every declared opener is legal.
		final double openingMp = moves.stream().mapToDouble(Move::mp).max().orElseThrow();
		return compare(workers, captured, key, moves, deadline, lanes, PhantomDirectCombat057.POLICY, openingMp);
	}

	private static Result compare(PhantomCombatTrainingWorkers workers, CapturedCell captured, Key key, List<Move> moves,
		long deadline, int lanes, String policy, double openingMp) throws IOException
	{
		final int[] ids = moves.stream().mapToInt(Move::id).toArray();
		final long seed = PhantomCombatScalarTraining.definition(policy + "/" + key);
		final var evidence = new ArrayList<List<Arm>>();
		final var looks = new StringBuilder();
		var active = CombatTrainingRace.all(ids.length);
		final int[] chargedByArm = new int[ids.length];
		final long[] chargedMask = new long[ids.length];
		int charged = 0;
		while (System.nanoTime() - deadline < 0)
		{
			final int look = CombatTrainingRace.nextLook(evidence.size());
			final var contenders = active;
			final var requests = IntStream.range(evidence.size(), look).boxed().toList();
			final var matched = workers.compute(requests, lanes, index -> round(captured, moves, contenders, seed, index, key.bands(), openingMp));
			for (Round round : matched)
			{
				evidence.add(round.arms());
				if (!round.charged().isEmpty()) { charged++; }
				for (int index = round.charged().nextSetBit(0); index >= 0; index = round.charged().nextSetBit(index + 1))
				{
					chargedByArm[index]++;
					chargedMask[index] |= 1L << (evidence.size() - 1);
				}
			}
			final var decision = CombatTrainingRace.evaluate(evidence, ids, active);
			active = decision.survivors();
			final Status status = decision.verdict().status();
			final int preferred = decision.verdict().preferred();
			looks.append(look).append(':').append(digest(matched.toString())).append(':').append(active).append(',');
			if (System.nanoTime() - deadline >= 0) { break; }
			if (status != Status.RUNNING)
			{
				final String proof = status == Status.PREFERRED ? qualification(evidence, ids, preferred, chargedMask[preferred]) : "-";
				return new Result(status, preferred, look, charged, preferred < 0 ? 0 : chargedByArm[preferred], looks.toString(), proof);
			}
		}
		return new Result(Status.RUNNING, -1, evidence.size(), charged, 0, looks.toString(), "-");
	}

	private static String qualification(List<List<Arm>> evidence, int[] ids, int winner, long charged)
	{
		final var proof = new java.io.ByteArrayOutputStream((ids.length - 1) * PhantomCombatPairedEvidence.BYTES);
		for (int opponent = 0; opponent < ids.length; opponent++)
		{
			if (opponent == winner) { continue; }
			int shared = 0;
			while (shared < evidence.size() && evidence.get(shared).get(opponent) != null) { shared++; }
			proof.writeBytes(CombatTrainingRace.pairedCounts(evidence, winner, opponent, shared, ids).encode());
		}
		return Long.toUnsignedString(charged, 16) + "/" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(proof.toByteArray());
	}

	private static Round round(CapturedCell captured, List<Move> moves, BitSet active, long seed, int index, Bands bands, double openingMp)
	{
		final var random = new SplittableRandom(seed + 0x9E3779B97F4A7C15L * index);
		final var fixture = captured.fixture();
		final double hp = Math.max(1, fixture.scalar().hp() * random.nextDouble(.5, 1));
		final double mp = Math.max(openingMp, fixture.scalar().mp() * (bands.mp() == 0 ? random.nextDouble(.02, .5) : random.nextDouble(.5, 1)));
		final long common = random.nextLong();
		final var arms = new ArrayList<Arm>(Collections.nCopies(moves.size(), null));
		final var charged = new BitSet(moves.size());
		for (int arm = active.nextSetBit(0); arm >= 0; arm = active.nextSetBit(arm + 1))
		{
			final var regime = captured.regime();
			final var trial = PhantomShotAwareCombatTraining.reserveTrial(fixture, regime.physical(), regime.magic(), regime.prepares(),
				moves, moves.get(arm), hp, mp, common);
			if (trial.chargedLanded() > 0) { charged.set(arm); }
			final var result = trial.result();
			arms.set(arm, new Arm(result.outcome(), result.actions().isEmpty() ? -1 : result.actions().getFirst(), result.millis(), result.hp(),
				result.mp(), result.enemyHp(), Math.addExact(result.itemCost(), trial.spent()), digest(trial.toString())));
		}
		return new Round(Collections.unmodifiableList(arms), charged);
	}

	private static long installedSupplementBytes(Path root) throws IOException
	{
		if (Files.notExists(root, NOFOLLOW_LINKS)) { return 0; }
		long bytes = 0;
		try (var entries = Files.list(plain(root)))
		{
			for (Path path : entries.toList())
			{
				if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) { throw new IOException("SUPPLEMENT_055_EXISTING_LEARNED_SCOPE"); }
				bytes = Math.addExact(bytes, Files.size(path));
			}
		}
		return bytes;
	}

	private static void line(StringBuilder out, Object... fields)
	{
		out.append(String.join("\t", Arrays.stream(fields).map(String::valueOf).toList())).append('\n');
	}

	private static Path immutable(Path root, String suffix, String exact, int maximumBytes) throws Exception
	{
		final String sha = digest(exact);
		final Path destination = root.resolve(sha + suffix);
		final Path temporary = Files.createTempFile(root, "supplement-055-", ".new");
		try
		{
			Files.writeString(temporary, exact, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			if (Files.size(temporary) > maximumBytes) { throw new IOException("SUPPLEMENT_055_PROOF_SIZE"); }
			try (var file = FileChannel.open(temporary, StandardOpenOption.WRITE, NOFOLLOW_LINKS)) { file.force(true); }
			try { Files.createLink(destination, temporary); }
			catch (FileAlreadyExistsException exists)
			{
				if (!sha.equals(CombatTraining053Course.sha(destination)) || !exact.equals(read(destination, maximumBytes)))
				{ throw new IOException("SUPPLEMENT_055_IMMUTABLE_CONFLICT", exists); }
			}
			if (!sha.equals(CombatTraining053Course.sha(destination)) || !exact.equals(read(destination, maximumBytes)))
			{ throw new IOException("SUPPLEMENT_055_IMMUTABLE_READBACK"); }
			return destination;
		}
		finally { Files.deleteIfExists(temporary); }
	}
}
