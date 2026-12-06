package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining058Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Arm;
import org.l2jmobius.gameserver.phantoms.combat.CombatTrainingAdaptive.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Cell;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Prefix;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Proof;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Finite 058 DB-free course with one durable writer and deterministic computation lanes. */
public final class CombatTraining058Course
{
	private static final int INDEX_RESERVE = 12 * 1024 * 1024;
	private static final long PID = ProcessHandle.current().pid();
	private final Path dist, tool, corpus, stock;
	private final long gamePid, gameEpoch;
	private final int initial, maximum;
	private final boolean live;
	private final boolean observed, opening;
	private final PhantomCombatCampaign060.Lineage openingLineage;
	private final String version;
	private final String directory;
	private final String artifact;
	private Map<String, Fixture> observedFixtures = Map.of();
	private Map<String, PhantomSoloOpening060.Context> openingFixtures = Map.of();
	private Instant nextSample = Instant.EPOCH;
	private long observedStorage;
	private long addedBytes;
	private int lanes;
	private String health = "HEALTHY";

	private CombatTraining058Course(String[] args) throws IOException
	{
		require(args.length == 9 && Runtime.version().feature() == 25, "UTILITY_ARGUMENTS");
		dist = plain(Path.of(args[1]));
		tool = plain(Path.of(args[2]));
		corpus = plain(Path.of(args[3]));
		stock = plain(dist.resolve("tools/combat-training/stock"));
		require(Path.of("").toRealPath().equals(stock), "UTILITY_STOCK_CWD");
		gamePid = Long.parseLong(args[5]);
		gameEpoch = Long.parseLong(args[6]);
		initial = Integer.parseInt(args[7]);
		maximum = Integer.parseInt(args[8]);
		lanes = initial;
		final String requested = System.getProperty("phantom.combat.courseVersion");
		openingLineage = PhantomCombatCampaign060.Lineage.RETRY.version.equals(requested)
			? PhantomCombatCampaign060.Lineage.RETRY : PhantomCombatCampaign060.Lineage.ORIGINAL;
		observed = "059".equals(requested);
		opening = PhantomCombatCampaign060.Lineage.ORIGINAL.version.equals(requested) || openingLineage == PhantomCombatCampaign060.Lineage.RETRY;
		version = opening ? openingLineage.version : observed ? "059" : "058";
		directory = "combat-training-" + version;
		live = tool.equals(dist.resolve("tools").resolve(directory));
		require(live == corpus.equals(dist.resolve("learned").resolve(directory))
			&& (live || !tool.startsWith(dist) && !corpus.startsWith(dist) && tool.getParent().equals(corpus.getParent()))
			&& initial >= (live ? 4 : 1) && maximum >= initial && maximum <= 6, "UTILITY_ROOT_OR_WORKERS");
		if (openingLineage == PhantomCombatCampaign060.Lineage.RETRY)
		{
			require(live || tool.endsWith("tools-060-r2") && corpus.endsWith("learned-060-r2"), "CAMPAIGN_060_R2_ROOTS");
			PhantomCombatCampaign060.verifyRetryHistory(dist);
		}
		final var manifest = new StringBuilder("combat-training-artifacts/" + version + "/1\n");
		for (String name : PhantomUtilityCourse058.JARS)
		{
			manifest.append(line(name, PhantomSimCompatibility052.fileFingerprint(tool.resolve("runner").resolve(name))));
		}
		final String exact = read(tool.resolve("artifacts.tsv"), 4096);
		require(exact.contentEquals(manifest), "UTILITY_ARTIFACTS");
		require(PhantomSimCompatibility052.strictLoadedJar(PhantomUtilityCourse058.class).equals(tool.resolve("runner/TrainerCore.jar"))
			&& PhantomSimCompatibility052.strictLoadedJar(CombatTraining058Course.class).equals(tool.resolve("runner/PhantomCombatTrainer.jar")),
			"UTILITY_LOADED_RUNNER");
		artifact = digest(exact);
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			final var course = new CombatTraining058Course(args);
			course.execute(args[0], args[4]);
			StockCombatTrainingCapture.requireDatabaseFree();
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError error) { error.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private void execute(String operation, String pin) throws Exception
	{
		final Path lock = corpus.resolve("writer.lock");
		try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = channel.tryLock())
		{
			require(lease != null, "UTILITY_WRITER_ACTIVE");
			if (opening)
			{
				switch (operation)
				{
					case "arm" -> armOpening(pin);
					case "seal" -> sealOpening(pin);
					case "start" -> start(openingPlan(pin, true));
					case "verify" -> verify(openingPlan(pin, false));
					default -> throw new IOException("CAMPAIGN_060_OPERATION");
				}
				return;
			}
			if (observed)
			{
				switch (operation)
				{
					case "arm" -> arm(pin);
					case "seal" -> seal(pin);
					case "start" ->
					{
						final var sealed = PhantomCombatCampaign059.readSeal(corpus, envelope(pin));
						require(line(pin, sealed.plan(), sealed.exact()).equals(read(corpus.resolve("accepted.tsv"), 512)),
							"CAMPAIGN_059_GS_ACCEPTANCE");
						start(observedPlan(pin));
					}
					case "verify" -> verify(observedPlan(pin));
					default -> throw new IOException("CAMPAIGN_059_OPERATION");
				}
				return;
			}
			switch (operation)
			{
				case "prepare" -> prepare(pin);
				case "start" -> start(plan(pin));
				case "verify" -> verify(plan(pin));
				default -> throw new IOException("UTILITY_OPERATION");
			}
		}
	}

	private Plan plan(String pin) throws IOException
	{
		final var plan = PhantomUtilityCourse058.readPlan(corpus, pin);
		require(plan.artifact().equals(artifact)
			&& plan.coverage().equals(PhantomSimCompatibility052.fileFingerprint(corpus.resolve("coverage.tsv"))), "UTILITY_PLAN_ARTIFACT");
		return plan;
	}

	private static final String PRIOR_058 = "4ae8413dc1dbd9c73a4d999548808cc45d298d5d157a596d7e87912bc5695e64";

	private PhantomCombatFollow059.Published openingHistory() throws IOException
	{
		final var prior = historicalPlan(PRIOR_058);
		final var published = PhantomCombatFollow059.readPublished(dist, PhantomCombatCampaign060.PRIOR_CAMPAIGN,
			historical(prior), prior.pin());
		final Path priorDemand = dist.resolve("learned").resolve(PhantomCombatCampaign059.DIRECTORY).resolve("demand.tsv");
		require(PhantomCombatCampaign060.historical(published.generation())
			&& PhantomCombatCampaign060.PRIOR_PLAN.equals(published.source().plan())
			&& PhantomCombatCampaign060.PRIOR_DEMAND.equals(PhantomSimCompatibility052.fileFingerprint(priorDemand)), "CAMPAIGN_060_HISTORY_PIN");
		return published;
	}

	private void armOpening(String source) throws Exception
	{
		require(!live && source.matches("[a-f0-9]{40}") && Files.notExists(corpus.resolve("campaign.tsv"), NOFOLLOW_LINKS)
			&& Files.notExists(tool.resolve("publication-signing.key"), NOFOLLOW_LINKS), "CAMPAIGN_060_ARM_SCOPE");
		final var prior = openingHistory();
		final String stock = generator().gradedFingerprint();
		require(stock.equals(prior.source().stock()), "CAMPAIGN_060_STOCK");
		final var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final var encoding = Base64.getUrlEncoder().withoutPadding();
		PhantomCombatCampaign059.publishOnce(tool.resolve("publication-signing.key"), encoding.encodeToString(pair.getPrivate().getEncoded()) + "\n", 256);
		final String envelope = PhantomCombatCampaign060.envelopeLine(openingLineage, source,
			PhantomSimCompatibility052.gameCodeFingerprint(trainerCore()), artifact, stock, encoding.encodeToString(pair.getPublic().getEncoded()));
		PhantomCombatCampaign059.publishOnce(corpus.resolve("campaign.tsv"), envelope, 2048);
		System.out.printf("ARMED_060 lineage=%s campaign=%s priorDemand=%s%n", version, digest(envelope), PhantomCombatCampaign060.PRIOR_DEMAND);
	}

	private PhantomCombatCampaign060.Envelope openingEnvelope(String pin) throws IOException
	{
		final var envelope = PhantomCombatCampaign060.readEnvelope(corpus, pin, openingLineage);
		require(envelope.artifact().equals(artifact) && envelope.game().equals(PhantomSimCompatibility052.gameCodeFingerprint(trainerCore()))
			&& envelope.stock().equals(openingHistory().source().stock()), "CAMPAIGN_060_ACTIVE_RUNNER");
		return envelope;
	}

	private boolean sameObservation(PhantomCombatCampaign060.Observation observation)
	{
		return gamePid == observation.pid() && gameEpoch == observation.boot().toEpochMilli() && sameGame();
	}

	private void sealOpening(String pin) throws Exception
	{
		require(live && !Files.exists(corpus.resolve("seal.tsv"), NOFOLLOW_LINKS), "CAMPAIGN_060_SEAL_SCOPE");
		final var envelope = openingEnvelope(pin);
		final var observation = PhantomCombatCampaign060.observation(corpus, envelope);
		require(sameObservation(observation), "CAMPAIGN_060_OBSERVATION_OWNER");
		final var observedDemand = PhantomCombatCampaign060.demand(corpus, null, observation, openingLineage);
		reportDemand(observedDemand.snapshot());
		final var selection = PhantomCombatCampaign060.select(observedDemand.snapshot(), envelope.stock());
		final var plan = new Plan(null, envelope.source(), artifact, envelope.stock(), observedDemand.exact(), envelope.signer(), true,
			selection.cells(), PhantomUtilityCourse058.Version.OPENING);
		final String exact = plan.encode(), planPin = digest(exact);
		final String seal = PhantomCombatCampaign060.sealLine(envelope, observation,
			observation.start().plusNanos(observedDemand.snapshot().elapsedNanos()), observedDemand.exact(), planPin);
		final String signed = signature(signingKey(), seal);
		PhantomUtilityCourse058.verifySignature(envelope.signer(), seal, signed);
		PhantomCombatCampaign059.publishOnce(corpus.resolve("plan.tsv"), exact, PhantomUtilityCourse058.MAX_PLAN);
		PhantomUtilityCourse058.readPlan(corpus, planPin, PhantomUtilityCourse058.Version.OPENING);
		PhantomCombatCampaign059.publishOnce(corpus.resolve("seal.tsv"), seal + "signature\t" + signed, 1024);
		System.out.printf("SEALED_060 campaign=%s plan=%s cells=%d observedReplay=%d heldout=%d blocksMax=%d lineage=%s%n",
			pin, planPin, selection.cells().size(), selection.replay().size(), selection.heldout(), selection.cells().size() * 64, version);
	}

	private Plan openingPlan(String pin, boolean starting) throws IOException
	{
		final var envelope = openingEnvelope(pin);
		final var observation = PhantomCombatCampaign060.observation(corpus, envelope);
		final var seal = PhantomCombatCampaign060.readSeal(corpus, envelope, observation);
		final var snapshot = PhantomCombatCampaign060.demand(corpus, seal, observation, openingLineage).snapshot();
		reportDemand(snapshot);
		final var selection = PhantomCombatCampaign060.select(snapshot, envelope.stock());
		final var plan = PhantomCombatCampaign060.plan(corpus, envelope, seal, selection);
		final Path accepted = corpus.resolve("accepted.tsv"), launch = corpus.resolve("launch.tsv");
		require(!starting || live && sameObservation(observation), "CAMPAIGN_060_GS_IDENTITY");
		if (starting || Files.exists(accepted, NOFOLLOW_LINKS) || Files.exists(launch, NOFOLLOW_LINKS))
		{
			require(PhantomCombatCampaign060.acceptance(envelope, observation, seal).equals(read(accepted, 512)), "CAMPAIGN_060_ACCEPTED");
		}
		if (Files.exists(launch, NOFOLLOW_LINKS))
		{
			require(!PhantomUtilityCourse058.readLaunch(corpus, plan).start().isBefore(seal.end()), "CAMPAIGN_060_PRESEAL_LAUNCH");
		}
		openingFixtures = selection.replay();
		System.out.printf("PLAN_060 observedReplay=%d training=%d heldout=%d%n",
			selection.replay().size(), selection.cells().size(), selection.heldout());
		return plan;
	}

	private static void reportDemand(PhantomCombatDemand060.Snapshot demand)
	{
		final var refusals = new TreeMap<String, Long>();
		for (var row : demand.rows())
		{
			if (row.context() == null) { refusals.merge(row.refusal(), row.count(), Long::sum); }
		}
		System.out.printf("DEMAND_060 seen=%d observed=%d metrics=%s refusals=%s%n",
			demand.seen(), demand.observedRecords(), demand.metrics(), refusals);
	}

	private Plan historicalPlan(String pin) throws IOException
	{
		return PhantomUtilityCourse058.readPlan(dist.resolve("learned").resolve(PhantomUtilityCourse058.DIRECTORY), pin);
	}

	private PhantomUtilityCourse058.Generation historical(Plan plan) throws IOException
	{
		return PhantomUtilityCourse058.verify(dist.resolve("learned").resolve(PhantomUtilityCourse058.DIRECTORY), plan);
	}

	private Path trainerCore() { return tool.resolve("runner/TrainerCore.jar"); }

	private void arm(String source) throws Exception
	{
		require(!live && source.matches("[a-f0-9]{40}") && Files.notExists(corpus.resolve("campaign.tsv"), NOFOLLOW_LINKS)
			&& Files.notExists(tool.resolve("publication-signing.key"), NOFOLLOW_LINKS), "CAMPAIGN_059_ARM_SCOPE");
		final var prior = historicalPlan(PRIOR_058);
		final var generation = historical(prior);
		final var generator = generator();
		require(prior.stock().equals(generator.gradedFingerprint()), "CAMPAIGN_059_STOCK");
		final var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final var encoding = Base64.getUrlEncoder().withoutPadding();
		PhantomCombatCampaign059.publishOnce(tool.resolve("publication-signing.key"), encoding.encodeToString(pair.getPrivate().getEncoded()) + "\n", 256);
		final String envelope = PhantomCombatCampaign059.envelopeLine(source, PhantomSimCompatibility052.gameCodeFingerprint(trainerCore()),
			artifact, prior.stock(), encoding.encodeToString(pair.getPublic().getEncoded()), prior.pin(), generation.index(), generation.terminal());
		PhantomCombatCampaign059.publishOnce(corpus.resolve("campaign.tsv"), envelope, 2048);
		System.out.printf("ARMED_059 campaign=%s%n", digest(envelope));
	}

	private PhantomCombatCampaign059.Envelope envelope(String pin) throws IOException
	{
		final var approved = PhantomCombatCampaign059.readEnvelope(corpus, pin);
		require(approved.artifact().equals(artifact) && approved.game().equals(PhantomSimCompatibility052.gameCodeFingerprint(trainerCore())),
			"CAMPAIGN_059_ACTIVE_RUNNER");
		return approved;
	}

	private void seal(String approved) throws Exception
	{
		require(live && gamePid > 0 && sameGame(), "CAMPAIGN_059_SEAL_SCOPE");
		if (Files.exists(corpus.resolve("seal.tsv"), NOFOLLOW_LINKS)) { observedPlan(approved); return; }
		final var envelope = envelope(approved);
		final var prior = historicalPlan(envelope.previousPlan());
		final var history = historical(prior);
		require(envelope.historical(history, prior.pin()), "CAMPAIGN_059_HISTORY_PIN");
		final String[] observation = read(corpus.resolve("observation.tsv"), 512).stripTrailing().split("\t", -1);
		require(observation.length == 4 && observation[0].equals(approved) && observation[2].equals(Long.toString(gamePid))
			&& Instant.parse(observation[3]).toEpochMilli() == gameEpoch, "CAMPAIGN_059_OBSERVATION_OWNER");
		final var started = Instant.parse(observation[1]);
		final var snapshot = PhantomCombatCampaign059.demand(corpus, null);
		final var ended = started.plusNanos(Math.min(snapshot.elapsedNanos(), PhantomCombatCampaign059.WINDOW.toNanos()));
		final var generator = generator();
		require(envelope.stock().equals(generator.gradedFingerprint()), "CAMPAIGN_059_STOCK");
		final Set<Prefix> addresses = snapshot.rows().stream().filter(r -> r.fixture() != null && r.mechanicalKey() != null
			&& !PhantomCombatCampaign059.holdout(r.key())).map(r -> prefix(r.fixture())).collect(Collectors.toUnmodifiableSet());
		final Set<String> demandKeys = snapshot.rows().stream().filter(r -> r.fixture() != null && r.mechanicalKey() != null
			&& !PhantomCombatCampaign059.holdout(r.key())).map(PhantomCombatDemand059.Row::mechanicalKey).collect(Collectors.toUnmodifiableSet());
		final var reused = new TreeMap<String, String>();
		final var ambiguous = new java.util.HashSet<String>();
		for (Cell cell : prior.cells())
		{
			final var opening = history.rows().get(cell.key());
			if (opening == null || !addresses.contains(cell.prefix())) { continue; }
			final var source = CombatTraining058Plan.recapture059(generator, recipe(cell));
			final var fixture = source.fixture();
			require(cell.key().equals(fixture.key()) && openings(fixture).equals(cell.actions()), "CAMPAIGN_059_RECAPTURE");
			final var key = source.mechanicalKey();
			if (key == null || !demandKeys.contains(key) || ambiguous.contains(key)) { continue; }
			final String previous = reused.putIfAbsent(key, cell.key());
			if (previous != null && !opening.equals(history.rows().get(previous)))
			{
				reused.remove(key);
				ambiguous.add(key);
			}
		}
		final var reuse = new StringBuilder(line(PhantomCombatCampaign059.REUSE, prior.pin(), history.index(), history.terminal()));
		reused.forEach((key, original) -> reuse.append(line(key, original, history.rows().get(original))));
		final String demand = PhantomSimCompatibility052.fileFingerprint(corpus.resolve("demand.tsv"));
		final var cells = PhantomCombatCampaign059.cells(snapshot, closed(prior), reused.keySet());
		final var plan = new Plan(null, envelope.source(), artifact, envelope.stock(), demand, envelope.signer(), true, cells,
			PhantomUtilityCourse058.Version.OBSERVED);
		final String exact = plan.encode();
		final String pin = digest(exact);
		final String seal = PhantomCombatCampaign059.sealLine(envelope, started, ended, demand, pin, digest(reuse.toString()));
		final String signed = signature(signingKey(), seal);
		PhantomUtilityCourse058.verifySignature(envelope.signer(), seal, signed);
		PhantomCombatCampaign059.publishOnce(corpus.resolve("reuse.tsv"), reuse.toString(), 32 * 1024);
		PhantomCombatCampaign059.publishOnce(corpus.resolve("plan.tsv"), exact, PhantomUtilityCourse058.MAX_PLAN);
		PhantomUtilityCourse058.readPlan(corpus, pin, PhantomUtilityCourse058.Version.OBSERVED);
		PhantomCombatCampaign059.publishOnce(corpus.resolve("seal.tsv"), seal + "signature\t" + signed, 1024);
		observedPlan(approved);
		System.out.printf("SEALED_059 campaign=%s plan=%s cells=%d reused=%d blocksMax=%d%n",
			approved, pin, cells.size(), reused.size(), cells.size() * 64);
	}

	private Plan observedPlan(String approved) throws IOException
	{
		final var envelope = envelope(approved);
		final var seal = PhantomCombatCampaign059.readSeal(corpus, envelope);
		final var prior = historicalPlan(envelope.previousPlan());
		final var history = historical(prior);
		require(envelope.historical(history, prior.pin()), "CAMPAIGN_059_HISTORY_PIN");
		final var reused = PhantomCombatCampaign059.reuse(corpus, envelope, seal, history);
		final var snapshot = PhantomCombatCampaign059.demand(corpus, seal);
		final var plan = PhantomCombatCampaign059.plan(corpus, envelope, seal);
		require(plan.cells().equals(PhantomCombatCampaign059.cells(snapshot, closed(prior), reused.keySet())),
			"CAMPAIGN_059_PLAN_DEMAND");
		if (gamePid > 0)
		{
			final String accepted = line(approved, plan.pin(), seal.exact());
			if (Files.exists(corpus.resolve("accepted.tsv"), NOFOLLOW_LINKS))
			{
				require(accepted.equals(read(corpus.resolve("accepted.tsv"), 512)), "CAMPAIGN_059_ACCEPTED_PIN");
			}
		}
		final var fixtures = new HashMap<String, Fixture>();
		snapshot.rows().forEach(row -> { if (row.fixture() != null) { fixtures.putIfAbsent(row.key(), row.fixture()); } });
		observedFixtures = Map.copyOf(fixtures);
		final long replayable = snapshot.rows().stream().filter(r -> r.fixture() != null).count();
		final long held = snapshot.rows().stream().filter(r -> r.fixture() != null && PhantomCombatCampaign059.holdout(r.key())).count();
		final long exactHeld = snapshot.rows().stream().filter(r -> r.fixture() != null && PhantomCombatCampaign059.holdout(r.key())
			&& history.rows().containsKey(r.key())).count();
		final long compatibleHeld = snapshot.rows().stream().filter(r -> r.fixture() != null && PhantomCombatCampaign059.holdout(r.key())
			&& !history.rows().containsKey(r.key()) && r.mechanicalKey() != null && reused.containsKey(r.mechanicalKey())).count();
		System.out.printf("DEMAND_059 seen=%d sampled=%d observed=%d unique=%d replayable=%d heldout=%d exactHeld=%d compatibleHeld=%d%n",
			snapshot.seen(), snapshot.sampled(), snapshot.observedRecords(), snapshot.rows().size(), replayable, held, exactHeld, compatibleHeld);
		return plan;
	}

	private static Set<String> closed(Plan history)
	{
		return history.cells().stream().map(Cell::key).collect(Collectors.toUnmodifiableSet());
	}

	private static Prefix prefix(Fixture f) { return new Prefix(f.profession(), f.level(), f.weapon(), f.npc()); }

	private static List<Opening> openings(Fixture f)
	{
		return f.actions().stream().map(move -> new Opening(move.id(), move.rank(), move.kind())).toList();
	}

	private void prepare(String source) throws Exception
	{
		require(!live && source.matches("[a-f0-9]{40}") && Files.notExists(corpus.resolve("plan.tsv"), NOFOLLOW_LINKS), "UTILITY_PREPARE");
		final boolean operational = Boolean.getBoolean("phantom.course058.stageProduction");
		final int limit = Integer.getInteger("phantom.course058.fixtureCells", 96);
		require(limit >= 1 && limit <= 256, "UTILITY_FIXTURE_LIMIT");
		final var generator = generator();
		final Path coverage = corpus.resolve("coverage.tsv");
		final var raw = CombatTraining058Plan.build(dist, stock, operational, limit, coverage, tool.resolve("demand.tsv"));
		final List<Cell> cells = raw.stream().map(record ->
		{
			final var recipe = record.recipe();
			final List<Opening> actions = IntStream.range(0, record.actionIds().size()).mapToObj(i ->
				new Opening(record.actionIds().get(i), record.ranks().get(i), record.kinds().get(i))).toList();
			return new Cell(new Prefix(recipe.classId(), recipe.level(), recipe.weapon(), recipe.npc()),
				record.key(), encode(recipe), actions);
		}).toList();
		require(!cells.isEmpty() && cells.size() <= PhantomUtilityCourse058.MAX_CELLS, "UTILITY_EMPTY_OR_OVERSIZED_PLAN");
		final var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final var encoding = Base64.getUrlEncoder().withoutPadding();
		atomicWrite(tool.resolve("publication-signing.key"), encoding.encodeToString(pair.getPrivate().getEncoded()) + "\n", 256, false);
		final var plan = new Plan(null, source, artifact, generator.gradedFingerprint(),
			PhantomSimCompatibility052.fileFingerprint(coverage), encoding.encodeToString(pair.getPublic().getEncoded()), operational, cells);
		final String exact = plan.encode(), pin = digest(exact);
		atomicWrite(corpus.resolve("plan.tsv"), exact, PhantomUtilityCourse058.MAX_PLAN, false);
		plan(pin);
		System.out.printf("SEALED_058 plan=%s cells=%d worstBlocks=%d operational=%s%n", pin, cells.size(), cells.size() * 64, operational);
	}

	private PhantomCombatScenarioGenerator generator() throws Exception
	{
		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		return new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
	}

	private static String encode(Recipe value)
	{
		return value.classId() + "/" + value.level() + "/" + value.weapon() + "/" + value.offhand() + "/" + value.npc() + "/"
			+ value.distance() + "/" + value.ammoId() + "/" + value.count() + "/" + value.hpFraction() + "/" + value.mpFraction()
			+ "/" + value.shotItem() + "/" + value.shotCount() + "/" + value.shotFlags();
	}

	static Recipe recipe(Cell cell) throws IOException
	{
		final var f = cell.recipe().split("/", -1);
		require(f.length == 13, "UTILITY_RECIPE");
		final var result = new Recipe(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]),
			Integer.parseInt(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6]), Integer.parseInt(f[7]),
			Double.parseDouble(f[8]), Double.parseDouble(f[9]), Integer.parseInt(f[10]), Integer.parseInt(f[11]), Integer.parseInt(f[12]));
		require(cell.recipe().equals(encode(result)) && cell.prefix().equals(new Prefix(result.classId(), result.level(), result.weapon(), result.npc())),
			"UTILITY_RECIPE_BINDING");
		return result;
	}

	private static final class Cursor
	{
		private final StringBuilder rows = new StringBuilder();
		private int closed, blocks, qualified;
		private int preferred, equivalent, inconclusive;
		private String head;

		private Cursor(String head) { this.head = head; }
	}

	private Cursor recover(Plan plan) throws IOException
	{
		final var cursor = new Cursor(plan.pin());
		final var directory = corpus.resolve("segments");
		if (Files.notExists(directory, NOFOLLOW_LINKS)) { return cursor; }
		plain(directory);
		try (var segments = Files.list(directory))
		{
			final var paths = segments.limit(plan.cells().size() + 1L).sorted().toList();
			require(paths.size() <= plan.cells().size(), "UTILITY_SEGMENT_COUNT");
			for (Path path : paths)
			{
				require(path.equals(PhantomUtilityCourse058.segment(corpus, cursor.closed)), "UTILITY_SEGMENT_GAP");
				accept(plan, cursor, read(path, PhantomUtilityCourse058.MAX_PROOF));
			}
		}
		return cursor;
	}

	private void verify(Plan plan) throws IOException
	{
		if (Files.exists(corpus.resolve("publication.tsv"), NOFOLLOW_LINKS))
		{
			final var generation = PhantomUtilityCourse058.verify(corpus, plan);
			System.out.printf("VERIFIED_%s terminal=%s index=%s rows=%d%n", version,
				generation.terminal(), generation.index(), generation.rows().size());
		}
		else
		{
			final var cursor = recover(plan);
			if (cursor.closed > 0) { PhantomUtilityCourse058.readLaunch(corpus, plan); }
			System.out.printf("VERIFIED_%s_CHECKPOINT plan=%s closed=%d blocks=%d qualified=%d proof=%s%n",
				version, plan.pin(), cursor.closed, cursor.blocks, cursor.qualified, cursor.head);
		}
	}

	private void start(Plan plan) throws Exception
	{
		require(live == plan.live() && (!live || gamePid > 0 && sameGame()), "UTILITY_START_SCOPE");
		if (Files.exists(corpus.resolve("publication.tsv"), NOFOLLOW_LINKS)) { verify(plan); return; }
		final var signing = signingKey();
		final Path launchFile = corpus.resolve("launch.tsv");
		final Path segments = corpus.resolve("segments");
		if (Files.notExists(launchFile, NOFOLLOW_LINKS))
		{
			require(Files.notExists(segments, NOFOLLOW_LINKS), "UTILITY_MISSING_LAUNCH");
			final String launch = PhantomUtilityCourse058.launchLine(plan, Instant.now());
			final String signature = signature(signing, launch);
			PhantomUtilityCourse058.verifySignature(plan.signer(), launch, signature);
			atomicWrite(launchFile, launch + "signature\t" + signature, 512, false);
		}
		final var launch = PhantomUtilityCourse058.readLaunch(corpus, plan);
		final var generator = observed || opening ? null : generator();
		if (generator != null) { require(plan.stock().equals(generator.gradedFingerprint()), "UTILITY_STOCK"); }
		if (Files.notExists(segments, NOFOLLOW_LINKS)) { Files.createDirectory(segments); }
		final var cursor = recover(plan);
		final Path terminalFile = corpus.resolve("terminal.tsv");
		String state = observed && plan.cells().isEmpty() ? "COURSE_NO_NEW_TRAIN_CELLS" : "COURSE_COMPLETE";
		try (var workers = new PhantomCombatTrainingWorkers(maximum))
		{
			while (cursor.closed < plan.cells().size() && Files.notExists(terminalFile, NOFOLLOW_LINKS))
			{
				final Instant now = Instant.now();
				if (!now.isBefore(launch.deadline())) { state = "COURSE_DEADLINE"; break; }
				if (Files.isRegularFile(tool.resolve("stop.request"), NOFOLLOW_LINKS)
					&& read(tool.resolve("stop.request"), 64).strip().equals(Long.toString(PID)))
				{ status(plan, cursor, launch, "PAUSED_STOP"); return; }
				if (live && !sameGame()) { status(plan, cursor, launch, "PAUSED_GS_IDENTITY"); return; }
				if (!now.isBefore(nextSample))
				{
					sample(now);
					status(plan, cursor, launch, health.equals("HEALTHY") ? "RUNNING" : "WAITING_HEALTH");
				}
				if (observedStorage + addedBytes + INDEX_RESERVE + PhantomUtilityCourse058.MAX_PROOF > PhantomUtilityCourse058.MAX_BYTES
					|| Files.getFileStore(corpus).getUsableSpace() < INDEX_RESERVE)
				{ state = "COURSE_DISK_LIMIT"; break; }
				if (!health.equals("HEALTHY")) { TimeUnit.SECONDS.sleep(1); continue; }
				final Cell cell = plan.cells().get(cursor.closed);
				final var context = openingFixtures.get(cell.key());
				require(!opening || context != null, "CAMPAIGN_060_REPLAY_ABSENT");
				final var fixture = opening ? context.fixture()
					: observed ? observedFixtures.get(cell.key()) : CombatTraining058Plan.capture(generator, recipe(cell));
				require(fixture != null, "CAMPAIGN_059_FIXTURE_ABSENT");
				final String recaptured = opening ? context.key() : fixture.key();
				require(recaptured.equals(cell.key()) && openings(fixture).equals(cell.actions()),
					"UTILITY_RECAPTURE_" + cursor.closed + "_" + cell.key() + "_" + recaptured);
				final Proof proof = opening ? train(context, workers, lanes, cell.key()) : train(fixture, workers, lanes, cell.key());
				if (!Instant.now().isBefore(launch.deadline())) { state = "COURSE_DEADLINE"; break; }
				final String body = PhantomUtilityCourse058.frame(plan, cursor.closed, cursor.head, proof.encode());
				final String text = body + "signature\t" + signature(signing, body);
				PhantomUtilityCourse058.readProof(corpus, plan, cursor.closed, cursor.head, text);
				atomicWrite(PhantomUtilityCourse058.segment(corpus, cursor.closed), text, PhantomUtilityCourse058.MAX_PROOF, false);
				addedBytes += text.length();
				accept(plan, cursor, text);
				status(plan, cursor, launch, "RUNNING");
			}
		}
		if (opening && !sameGame()) { status(plan, cursor, launch, "PAUSED_GS_IDENTITY"); return; }
		final String terminal = Files.exists(terminalFile, NOFOLLOW_LINKS) ? read(terminalFile, 1024)
			: PhantomUtilityCourse058.terminalLine(plan, launch, state, cursor.closed, cursor.blocks, cursor.head, Instant.now());
		put(terminalFile, terminal, 1024);
		final String index = line(plan.version().schema, plan.pin(), digest(terminal)) + cursor.rows;
		put(corpus.resolve("index.tsv"), index, PhantomUtilityCourse058.MAX_PLAN);
		final String declaration = PhantomUtilityCourse058.publicationLine(plan, launch, terminal, index, cursor.qualified);
		final String signed = signature(signing, declaration);
		PhantomUtilityCourse058.verifySignature(plan.signer(), declaration, signed);
		put(corpus.resolve("publication.sig"), signed, 128);
		put(corpus.resolve("publication.tsv"), declaration, 1024);
		PhantomUtilityCourse058.verify(corpus, plan);
		status(plan, cursor, launch, terminal.split("\t")[3]);
	}

	private PrivateKey signingKey() throws Exception
	{
		final byte[] bytes = Base64.getUrlDecoder().decode(read(tool.resolve("publication-signing.key"), 256).stripTrailing());
		try
		{
			return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(bytes));
		}
		finally { java.util.Arrays.fill(bytes, (byte) 0); }
	}

	static String signature(PrivateKey key, String body) throws Exception
	{
		final var signer = Signature.getInstance("Ed25519");
		signer.initSign(key);
		signer.update(body.getBytes(StandardCharsets.UTF_8));
		return Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign()) + "\n";
	}

	private static void put(Path file, String expected, int limit) throws IOException
	{
		if (Files.notExists(file, NOFOLLOW_LINKS)) { atomicWrite(file, expected, limit, false); }
		else { require(expected.equals(read(file, limit)), "UTILITY_STABLE_PUBLISH"); }
	}

	private void accept(Plan plan, Cursor cursor, String text) throws IOException
	{
		final var proof = PhantomUtilityCourse058.readProof(corpus, plan, cursor.closed, cursor.head, text);
		final var cell = plan.cells().get(cursor.closed);
		cursor.head = digest(text);
		cursor.closed++;
		cursor.blocks += proof.blocks();
		require(cursor.blocks <= plan.version().blocks, "UTILITY_BLOCK_LIMIT");
		switch (proof.outcome())
		{
			case "PREFERRED" -> cursor.preferred++;
			case "EQUIVALENT" -> cursor.equivalent++;
			case "BUDGET_INCONCLUSIVE" -> cursor.inconclusive++;
			default -> throw new IOException("UTILITY_OUTCOME");
		}
		final var opening = PhantomUtilityCourse058.qualified(cell, proof);
		if (opening != null)
		{
			cursor.qualified++;
			cursor.rows.append(PhantomUtilityCourse058.indexLine(cell, opening, cursor.head));
		}
	}

	static Proof train(Fixture fixture, PhantomCombatTrainingWorkers workers, int lanes, String key) throws IOException
	{
		return train(fixture, (arm, seed) -> PhantomUtilityRollout058.simulate(fixture, arm, seed), workers, lanes, key);
	}

	static Proof train(PhantomSoloOpening060.Context context, PhantomCombatTrainingWorkers workers, int lanes, String key) throws IOException
	{
		return train(context.fixture(), context::simulate, workers, lanes, key);
	}

	@FunctionalInterface
	private interface PairedRollout { PhantomUtilityRollout058.Result simulate(int arm, long seed); }

	private static Proof train(Fixture fixture, PairedRollout rollout, PhantomCombatTrainingWorkers workers, int lanes, String key) throws IOException
	{
		final int[] ids = fixture.actions().stream().mapToInt(PhantomUtilityRollout058.Action::id).toArray();
		final long seed = Long.parseUnsignedLong(key.substring(0, 16), 16);
		final var rounds = new ArrayList<List<Arm>>();
		final var witnesses = new ByteArrayOutputStream();
		var decision = CombatTrainingRace.evaluate(rounds, ids, CombatTrainingRace.all(ids.length));
		while (decision.verdict().status() == Status.TODO || decision.verdict().status() == Status.RUNNING)
		{
			final int next = CombatTrainingRace.nextLook(rounds.size());
			for (var row : workers.compute(IntStream.range(rounds.size(), next).boxed().toList(), lanes, ordinal ->
				IntStream.range(0, ids.length).mapToObj(arm -> rollout.simulate(arm, seed + ordinal)).toList()))
			{
				final var arms = new ArrayList<Arm>();
				for (int i = 0; i < ids.length; i++)
				{
					final var result = row.get(i);
					witnesses.write(result.witness().mask() | (result.first() == ids[i] ? PhantomUtilityRollout058.Witness.EXECUTED : 0));
					arms.add(new Arm(result.outcome(), result.first(), result.millis(), result.hp(), result.mp(), result.enemyHp(),
						result.items(), key));
				}
				rounds.add(arms);
			}
			decision = CombatTrainingRace.evaluate(rounds, ids, CombatTrainingRace.all(ids.length));
		}
		final var comparisons = new ByteArrayOutputStream();
		for (int a = 0; a < ids.length; a++)
		{
			for (int b = a + 1; b < ids.length; b++)
			{
				comparisons.writeBytes(CombatTrainingRace.pairedCounts(rounds, a, b, rounds.size(), ids).encode());
			}
		}
		return new Proof(rounds.size(), decision.verdict().status().name(), decision.verdict().preferred(),
			witnesses.toByteArray(), comparisons.toByteArray());
	}

	private boolean sameGame()
	{
		return ProcessHandle.of(gamePid).filter(ProcessHandle::isAlive).flatMap(process -> process.info().startInstant())
			.map(start -> start.toEpochMilli() == gameEpoch).orElse(false);
	}

	private void sample(Instant now) throws IOException
	{
		observedStorage = bytes(tool) + bytes(corpus);
		final var follow = corpus.resolveSibling(directory + "-follow");
		if (live && Files.exists(follow, NOFOLLOW_LINKS)) { observedStorage += bytes(follow); }
		addedBytes = 0;
		nextSample = now.plusSeconds(15);
		if (!live) { return; }
		final var measured = CombatTraining053Course.health(dist, gamePid, gameEpoch);
		health = measured.state();
		lanes = !health.equals("HEALTHY") || measured.cpu() > .82 || measured.gsCpu() > .78
			|| measured.heap() > 12_288L * 1024 * 1024 * .85 || measured.queue() > 8 ? 4
			: measured.cpu() < .72 && measured.gsCpu() < .65 && measured.heap() < 12_288L * 1024 * 1024 * .80
				&& measured.queue() <= 4 && measured.availableMemory() >= 1536L * 1024 * 1024 ? Math.min(maximum, lanes + 1) : lanes;
	}

	private static long bytes(Path root) throws IOException
	{
		long size = 0;
		try (var paths = Files.walk(plain(root)))
		{
			final var iterator = paths.iterator();
			while (iterator.hasNext())
			{
				final var path = iterator.next();
				require(path.equals(path.toRealPath()), "UTILITY_STORAGE_LINK");
				if (Files.isRegularFile(path, NOFOLLOW_LINKS)) { size = Math.addExact(size, Files.size(path)); }
				if (size >= PhantomUtilityCourse058.MAX_BYTES) { break; }
			}
		}
		return size;
	}

	private void status(Plan plan, Cursor cursor, PhantomUtilityCourse058.Launch launch, String state) throws IOException
	{
		final Instant now = Instant.now();
		final String proof = state.startsWith("COURSE_") ? digest(read(corpus.resolve("terminal.tsv"), 1024)) : cursor.head;
		atomicWrite(tool.resolve("course-status.properties"), "state=" + state + "\nplan=" + plan.pin() + "\npid=" + PID
			+ "\ngsPid=" + gamePid + "\nhealth=" + health + "\nlanes=" + lanes + "\nstartedUtc=" + launch.start()
			+ "\ndeadlineUtc=" + launch.deadline() + "\nupdatedUtc=" + now + "\nclosedCells=" + cursor.closed + "\nclosedBlocks="
			+ cursor.blocks + "\nqualified=" + cursor.qualified + "\nproof=" + proof + "\nPREFERRED=" + cursor.preferred
			+ "\nEQUIVALENT=" + cursor.equivalent + "\nBUDGET_INCONCLUSIVE=" + cursor.inconclusive + "\nremainingCells="
			+ (plan.cells().size() - cursor.closed) + "\nblockLimit=" + plan.version().blocks + "\ndiskLimit="
			+ PhantomUtilityCourse058.MAX_BYTES + "\nsecondsSinceLaunch=" + Math.max(0, Duration.between(launch.start(), now).toSeconds()) + "\n", 8192, true);
	}

	private static Path plain(Path path) throws IOException
	{
		final Path value = path.toAbsolutePath().normalize();
		require(Files.isDirectory(value, NOFOLLOW_LINKS) && value.equals(value.toRealPath()), "UTILITY_PLAIN_DIRECTORY");
		return value;
	}
}
