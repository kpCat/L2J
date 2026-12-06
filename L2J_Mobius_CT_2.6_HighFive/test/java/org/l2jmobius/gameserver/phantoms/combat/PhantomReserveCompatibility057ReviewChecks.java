package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.courseModelFingerprint;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.gameCodeFingerprint;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCampaign060.Lineage;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPublishedModelCompatibility.Entry;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPublishedModelCompatibility.Model;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPublishedModelCompatibility.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCompatibility057.Review;

/** Preflight the reviewed 056 bridge before changing the GameServer JAR or the boot pin. */
public final class PhantomReserveCompatibility057ReviewChecks
{
	private static final int OPENING_PARITY_CELLS = 4;

	private record Published(Model model, Path core, Source source, PhantomShotSimIndex paidIndex,
		PhantomUtilityCourse058.Generation utility, int rowCount) { }
	private record Parity(String jar, String input, int count, String witness) { }

	public static void main(String[] args) throws Exception
	{
		switch (args[0])
		{
			case "prepare" -> prepare(Path.of(args[1]).toRealPath(), Path.of(args[2]).toRealPath(), args[3],
				Path.of(args[4]).toRealPath(), Path.of(args[5]).toRealPath());
			case "bridge" -> bridge(Path.of(args[1]).toRealPath(), Path.of(args[2]).toRealPath(), Path.of(args[3]).toRealPath(),
				args[4], Path.of(args[5]).toRealPath(), args[6], Path.of(args[7]).toRealPath());
			case "published-prepare" -> preparePublished(args);
			case "published-verify" -> verifyPublished(args);
			case "published-history" -> publishedHistory(args);
			case "published-legacy" -> verifyLegacyPublished(args);
			case "opening-parity" -> openingParity(Path.of(args[1]).toRealPath(), args[2], Lineage.ORIGINAL);
			case "opening-r2-parity" -> openingParity(Path.of(args[1]).toRealPath(), args[2], Lineage.RETRY);
			default -> throw new IllegalArgumentException("Unknown 057 review check");
		}
	}

	private static void publishedHistory(String[] args) throws Exception
	{
		check(args.length == 7, "published-history dist model approved expectedTerminal expectedIndex expectedRows");
		final var course = published(Path.of(args[1]).toRealPath(), args[2], args[3]);
		check(course.source().terminal().equals(args[4]) && course.source().index().equals(args[5])
			&& course.rowCount() == Integer.parseInt(args[6]), "exact historical terminal, index and rows");
		System.out.printf("PUBLISHED_HISTORY_%s plan=%s terminal=%s index=%s rows=%d%n", course.model().id(),
			course.source().plan(), course.source().terminal(), course.source().index(), course.rowCount());
	}

	private static void verifyLegacyPublished(String[] args) throws Exception
	{
		check(args.length == 4, "published-legacy historicalDist stagedGame reviewPin");
		final Path historical = Path.of(args[1]).toRealPath(), game = Path.of(args[2]).toRealPath();
		final Path learned = historical.resolve("learned/combat-training");
		System.setProperty(PhantomSimCompatibility052.REVIEW_PROPERTY, args[3]);
		final var verifier = new PhantomSimCompatibility052(game, game.getParent().resolve("tools/combat-training"),
			learned.resolve("adaptive-049-course"), game, game);
		final String generation = PhantomSimCompatibility052.GENERATION;
		final var snapshot = PhantomSimTactics.MatchedSnapshot.open(learned.resolve("export/" + generation + ".matched-sim"),
			generation, PhantomSimCompatibility052.STOCK);
		final var verified = verifier.attest(generation, snapshot);
		System.out.printf("PUBLISHED_MODEL_049 generation=%s terminal=%s rows=%d state=%s%n", generation,
			verified.checkpoint(), verified.rows().size(), verifier.state());
	}

	private static void preparePublished(String[] args) throws Exception
	{
		check(args.length >= 9 && (args.length - 5) % 4 == 0,
			"published-prepare dist previousReview candidateJar candidate049Replay (model approved originalReplay candidateReplay)+");
		final Path dist = Path.of(args[1]).toRealPath(), previousPath = Path.of(args[2]).toRealPath(), candidate = Path.of(args[3]).toRealPath();
		final Path current = dist.resolve("libs/GameServer.jar");
		final String previous = PhantomReserveCourse056.read(previousPath, 32 * 1024);
		final var pinned = PhantomSimCompatibility052.parseReview(previous);
		check(previousPath.getFileName().toString().equals("reviewed-" + digest(previous) + ".tsv")
			&& pinned.jar().equals(fileFingerprint(current)) && pinned.code().equals(gameCodeFingerprint(current))
			&& pinned.newModel().equals(courseModelFingerprint(current)) && pinned.shot() != null,
			"previous reviewed boot and loaded-model pins");
		verifyLegacyReplay(Path.of(args[4]).toRealPath(), candidate);

		final var entries = new TreeMap<String, Entry>();
		for (int i = 5; i < args.length; i += 4)
		{
			final var source = published(dist, args[i], args[i + 1]);
			final var old = parity(Path.of(args[i + 2]).toRealPath(), source);
			final var next = parity(Path.of(args[i + 3]).toRealPath(), source);
			check(old.jar().equals(source.source().core()) && next.jar().equals(fileFingerprint(candidate))
				&& old.count() == next.count() && old.witness().equals(next.witness()), "paired JAR-bound model replay " + source.model().id());
			final var entry = PhantomPublishedModelCompatibility.build(source.model(), source.core(), source.source(), candidate, old.witness());
			check(entries.putIfAbsent(entry.id(), entry) == null, "one proof per model");
		}
		verifyRetainedSources(pinned.models(), entries);
		final var rows = previous.lines().toList();
		final var manifest = new StringBuilder(line(PhantomPublishedModelCompatibility.SCHEMA))
			.append(line("jar", fileFingerprint(candidate))).append(line("code", gameCodeFingerprint(candidate)))
			.append(line("oldModel", pinned.oldModel())).append(line("newModel", courseModelFingerprint(candidate)))
			.append(line(rows.get(5))).append(line(rows.get(6)));
		entries.values().forEach(entry -> manifest.append(entry.row()));
		PhantomSimCompatibility052.parseReview(manifest.toString());
		System.out.print(manifest);
	}

	private static void verifyPublished(String[] args) throws Exception
	{
		check(args.length >= 7 && (args.length - 5) % 2 == 0, "published-verify dist reviewFile reviewPin previousReview (model approved)+");
		final Path dist = Path.of(args[1]).toRealPath(), reviewPath = Path.of(args[2]).toRealPath(), game = dist.resolve("game");
		final Path loaded = PhantomSimCompatibility052.strictLoadedJar(PhantomPublishedModelCompatibility.class);
		final var verifier = new PhantomSimCompatibility052(game, dist.resolve("tools/combat-training"),
			dist.resolve("learned/combat-training/adaptive-049-course"), game, game);
		final var review = verifier.verifyReviewFile(reviewPath, args[3]);
		verifier.verifyStock();
		verifyPaidHistory(dist.resolve("learned"), review.shot());
		reject(() -> verifier.verifyReviewFile(reviewPath, "0".repeat(64)), "SIM 052 evidence mismatch");
		final Path previousPath = Path.of(args[4]).toRealPath();
		final String previous = PhantomReserveCourse056.read(previousPath, 32 * 1024);
		final var prior = PhantomSimCompatibility052.parseReview(previous);
		check(!prior.jar().equals(review.jar()), "negative control uses a different loaded JAR");
		verifyRetainedSources(prior.models(), review.models());
		reject(() -> verifier.verifyReviewFile(previousPath, digest(previous)), "SIM 052 evidence mismatch");
		final var checked = new HashSet<String>();
		for (int i = 5; i < args.length; i += 2)
		{
			final var course = published(dist, args[i], args[i + 1]);
			final var model = course.model();
			check(checked.add(model.id()), "model verified twice");
			final var source = course.source();
			final var verified = review.models().get(model.id());
			PhantomPublishedModelCompatibility.verify(model, course.core(), source, loaded, verified);
			reject(() -> PhantomPublishedModelCompatibility.verify(model, course.core(), source, loaded, null), "RESERVE_COURSE_MODEL_REVIEW");
			for (String pin : List.of(source.plan(), source.source(), source.artifact(), source.stock(), source.launch(), source.terminal(),
				source.publication(), source.index(), source.core(), verified.model(), verified.policy(), verified.unchanged(), verified.oldReplay(), verified.newReplay()))
			{
				final String replacement = pin.matches("[a-f0-9]{40,64}") ? "0".repeat(pin.length()) : "foreign-model/" + model.id() + "/1";
				final var invalid = PhantomPublishedModelCompatibility.parse(verified.row().replace(pin, replacement).stripTrailing());
				reject(() -> PhantomPublishedModelCompatibility.verify(model, course.core(), source, loaded, invalid), "RESERVE_COURSE_MODEL_REVIEW");
			}
			if (model.historicalParity() != null)
			{
				final var counterfeit = PhantomPublishedModelCompatibility.parse(verified.row().replace(verified.parity(), "0".repeat(64)).stripTrailing());
				reject(() -> PhantomPublishedModelCompatibility.verify(model, course.core(), source, loaded, counterfeit), "RESERVE_COURSE_MODEL_PARITY");
			}
			if (course.paidIndex() == null)
			{
				System.out.printf("PUBLISHED_MODEL_%s plan=%s terminal=%s index=%s rows=%d witness=%s loaded=%s%n", model.id(),
					source.plan(), source.terminal(), source.index(), course.rowCount(), verified.parity(), review.jar());
				continue;
			}
			final var index = course.paidIndex();
			final var rows = new StringBuilder();
			for (var row : index.reserveRows())
			{
				final var lookup = index.lookup(row.key(), row.actions());
				check(row.equals(lookup.row()), "qualified row and exact key");
				check(index.lookup(row.key(), row.actions().reversed()).state() == PhantomShotSimIndex.State.POLICY_MISMATCH, "ordered actions");
				rows.append(row).append('\n').append(lookup).append('\n');
			}
			System.out.printf("PUBLISHED_MODEL_%s plan=%s terminal=%s index=%s rows=%d witness=%s loaded=%s%n", model.id(), source.plan(),
				source.terminal(), source.index(), index.rowCount(), digest(rows.toString()), review.jar());
		}
		check(checked.equals(review.models().keySet()), "verify every reviewed model source");
		PhantomSimCompatibility052.invalidateForReload();
		reject(() -> verifier.verifyReviewFile(reviewPath, args[3]), "SIM 052 evidence mismatch");
		check(!PhantomSimCompatibility052.dispatch(() -> true, false), "reload invalidates verified dispatch");
	}

	private static void verifyRetainedSources(Map<String, Entry> old, Map<String, Entry> next)
	{
		for (Entry historical : old.values())
		{
			final var retained = next.get(historical.id());
			check(retained != null && historical.source().equals(retained.source()) && historical.model().equals(retained.model())
				&& historical.policy().equals(retained.policy()) && historical.parity().equals(retained.parity()),
				"retained original publication and witness for " + historical.id());
		}
	}

	private static void verifyPaidHistory(Path learned, PhantomSimCompatibility052.ShotReview shot) throws IOException
	{
		final var paid = PhantomShotSimIndex.open(learned.resolve("combat-training-054").resolve(shot.index() + PhantomShotSimIndex.NAME_SUFFIX), shot.index());
		final Path source = learned.resolve("combat-training-053");
		check(paid.header().terminalProof().equals(shot.terminal()) && paid.header().sourcePublicationSha().equals(shot.publication())
			&& digest(PhantomReserveCourse056.read(source.resolve("terminal.tsv"), 1024)).equals(shot.terminal())
			&& digest(PhantomReserveCourse056.read(source.resolve("publication-" + shot.terminal() + ".tsv"), 4 * 1024 * 1024))
				.equals(shot.publication()), "original paid terminal, publication and index");
		final Path supplement = learned.resolve("combat-training-055");
		final String index = PhantomReserveCourse056.RESERVE_INDEX;
		final var reserve = PhantomShotSimIndex.open(supplement.resolve(index + PhantomShotSimIndex.NAME_SUFFIX), index, true);
		final String proof = PhantomReserveCourse056.read(supplement.resolve(PhantomReserveCourse056.RESERVE_PROOF + ".reserve-proof"), 1024 * 1024);
		check(digest(proof).equals(reserve.header().terminalProof()) && reserve.header().terminalProof().equals(PhantomReserveCourse056.RESERVE_PROOF)
			&& reserve.header().sourcePublicationSha().equals(shot.publication()) && reserve.header().launch().equals(paid.header().launch()),
			"original reserve proof and paid source");
		reserve.verifyReserveProof(proof);
		System.out.printf("PUBLISHED_MODEL_054 terminal=%s index=%s rows=%d%n", shot.terminal(), shot.index(), paid.rowCount());
		System.out.printf("PUBLISHED_MODEL_055 terminal=%s index=%s rows=%d%n", reserve.header().terminalProof(), index, reserve.rowCount());
	}

	private static Published published(Path dist, String id, String approved) throws Exception
	{
		if (id.equals("058")) { return publishedUtility(dist, approved); }
		if (id.equals(Lineage.ORIGINAL.version) || id.equals(Lineage.RETRY.version))
		{
			final var lineage = id.equals(Lineage.RETRY.version) ? Lineage.RETRY : Lineage.ORIGINAL;
			final var historical = published(dist, "059", PhantomCombatCampaign060.PRIOR_CAMPAIGN);
			final var opening = PhantomCombatFollow060.readPublished(dist, approved, historical.utility(), lineage);
			return new Published(PhantomCombatCampaign060.MODEL, opening.core(), opening.source(), null, opening.generation(),
				opening.generation().rows().size());
		}
		if (id.equals("059"))
		{
			final Path root = dist.resolve("learned").resolve(PhantomCombatCampaign059.DIRECTORY);
			final var envelope = PhantomCombatCampaign059.readEnvelope(root, approved);
			final var historical = publishedUtility(dist, envelope.previousPlan());
			final var observed = PhantomCombatFollow059.readPublished(dist, approved, historical.utility(), historical.source().plan());
			return new Published(PhantomCombatFollow059.MODEL, observed.core(), observed.source(), null, observed.generation(),
				observed.generation().rows().size());
		}
		final var model = switch (id)
		{
			case "056" -> PhantomReserveCompatibility057.RESERVE;
			case "057" -> PhantomReserveCompatibility057.DIRECT;
			default -> throw new IllegalArgumentException("Unknown published model " + id);
		};
		final boolean direct = model == PhantomReserveCompatibility057.DIRECT;
		final String directory = direct ? PhantomReserveCourse056.DIRECT_DIRECTORY : PhantomReserveCourse056.DIRECTORY;
		final Path root = dist.resolve("learned").resolve(directory), tool = dist.resolve("tools").resolve(directory);
		final var plan = PhantomReserveCourse056.readPlan(root, approved, direct);
		check(plan.live(), "published source is a live-plan terminal");
		final var historical = direct ? PhantomReserveCourse056.directHistorical(tool, plan) : PhantomReserveCompatibility057.historical(tool, plan);
		if (direct)
		{
			check(plan.historicalPublication().equals(digest(PhantomReserveCourse056.read(
				dist.resolve("learned").resolve(PhantomReserveCourse056.DIRECTORY).resolve(PhantomReserveCourse056.PUBLICATION), 2048))),
				"exact prior 056 declaration");
		}
		final String declaration = PhantomReserveCourse056.read(root.resolve(PhantomReserveCourse056.PUBLICATION), 2048);
		final var source = PhantomReserveCourse056.reviewSource(plan, declaration, historical.sha());
		final var index = PhantomReserveCourse056.verify(root, plan, declaration);
		final Path lastGood = root.resolveSibling(directory + "-follow").resolve(approved + ".tsv");
		check(line(approved, source.publication()).equals(PhantomReserveCourse056.read(lastGood, 1024)), "original last-good publication");
		return new Published(model, historical.core(), source, index, null, index.rowCount());
	}

	private static Published publishedUtility(Path dist, String approved) throws Exception
	{
		final String directory = PhantomUtilityCourse058.DIRECTORY;
		final Path root = dist.resolve("learned").resolve(directory), tool = dist.resolve("tools").resolve(directory);
		final var plan = PhantomUtilityCourse058.readPlan(root, approved);
		final String manifest = PhantomReserveCourse056.read(tool.resolve("artifacts.tsv"), 4096);
		check(plan.live() && plan.artifact().equals(digest(manifest))
			&& plan.coverage().equals(fileFingerprint(root.resolve("coverage.tsv"))), "sealed 058 course and runner");
		final var listed = new StringBuilder(PhantomUtilityCourse058.ARTIFACTS + '\n');
		for (String name : PhantomUtilityCourse058.JARS)
		{
			listed.append(line(name, fileFingerprint(tool.resolve("runner").resolve(name))));
		}
		check(manifest.contentEquals(listed), "original 058 runner artifacts");
		final var generation = PhantomUtilityCourse058.verify(root, plan);
		final var launch = PhantomUtilityCourse058.readLaunch(root, plan);
		final Path core = tool.resolve("runner/TrainerCore.jar");
		final var source = new Source(approved, plan.source(), plan.artifact(), plan.stock(),
			digest(launch.exact()), generation.terminal(), digest(generation.declaration()), generation.index(), fileFingerprint(core));
		final Path lastGood = root.resolveSibling(directory + "-follow").resolve(approved + ".tsv");
		check(line(approved, source.publication()).equals(PhantomReserveCourse056.read(lastGood, 1024)), "original 058 last-good publication");
		return new Published(PhantomUtilityCourse058.MODEL, core, source, null, generation, generation.rows().size());
	}

	private static Parity parity(Path evidence, Published course) throws IOException
	{
		final String id = course.model().id();
		if (id.equals("059")) { return observedParity(evidence, course); }
		final var receipts = evidenceLines(evidence).stream().filter(row -> row.startsWith("058_MODEL_PARITY\t" + id + '\t')).toList();
		check(receipts.size() == 1, "one parity witness per JAR and model");
		final var fields = receipts.getFirst().split("\t", -1);
		check(fields.length == 6 && PhantomReserveCourse056.isHash(fields[2]) && PhantomReserveCourse056.isHash(fields[5]), "replay receipt pins");
		final var receipt = new Parity(fields[2], fields[3], Integer.parseInt(fields[4]), fields[5]);
		check(switch (id)
		{
			case "056" -> receipt.input().equals("fixed-stock-056") && receipt.count() == 128
				&& receipt.witness().equals(PhantomReserveCompatibility057.PARITY);
			case "057" -> receipt.input().equals(course.source().plan()) && receipt.count() == 6;
			case "058" -> receipt.input().equals(course.source().plan()) && receipt.count() == PhantomReserveCompatibility057Checks.UTILITY_PARITY_CELLS;
			case "060" -> receipt.input().equals(course.source().plan()) && receipt.count() > 0
				&& receipt.count() == Math.min(OPENING_PARITY_CELLS, course.rowCount());
			default -> false;
		}, "bounded model replay input");
		return receipt;
	}

	private static void openingParity(Path dist, String approved, Lineage lineage) throws Exception
	{
		final var course = published(dist, lineage.version, approved);
		final Path root = dist.resolve("learned").resolve(lineage.directory());
		final var envelope = PhantomCombatCampaign060.readEnvelope(root, approved, lineage);
		final var observation = PhantomCombatCampaign060.observation(root, envelope);
		final var seal = PhantomCombatCampaign060.readSeal(root, envelope, observation);
		final var selected = PhantomCombatCampaign060.select(PhantomCombatCampaign060.demand(root, seal, observation, lineage).snapshot(), envelope.stock());
		final var keys = course.utility().rows().keySet().stream().sorted().limit(OPENING_PARITY_CELLS).toList();
		check(!keys.isEmpty(), "060 bounded parity needs at least one qualified historical preference");
		final var witness = new StringBuilder();
		for (String key : keys)
		{
			final var context = selected.replay().get(key);
			check(context != null && context.key().equals(key), "060 replay matches the qualified context");
			witness.append(line(key, course.utility().rows().get(key)));
			for (int action = 0; action < context.fixture().actions().size(); action++)
			{
				for (long seed = 0; seed < 8; seed++) { witness.append(line(action, seed, context.simulate(action, seed))); }
			}
		}
		final Path loaded = PhantomSimCompatibility052.strictLoadedJar(PhantomSoloOpening060.class);
		System.out.print(line("058_MODEL_PARITY", "060", fileFingerprint(loaded), course.source().plan(), keys.size(), digest(witness.toString())));
	}

	private static Parity observedParity(Path evidence, Published course) throws IOException
	{
		final var rows = evidenceLines(evidence);
		final var jars = rows.stream().filter(row -> row.matches("NATIVE059_JAR [a-f0-9]{64}")).toList();
		final var codecs = rows.stream().filter(row -> row.matches("NATIVE059_CODEC [a-f0-9]{64} [a-f0-9]{64}")).toList();
		final String fields = "sourceKey=([a-f0-9]{64}) key=([a-f0-9]{64}) distance=8\\.0->9\\.0 reach=22 exactKeysDiffer=true";
		final var mechanical = rows.stream().filter(row -> row.matches("NATIVE059_MECHANICAL_PARITY " + fields)).distinct().toList();
		final var applied = rows.stream().filter(row -> row.matches("NATIVE059_COMPATIBLE_APPLIED sourceKey=[a-f0-9]{64}"
			+ " distance=8\\.0->9\\.0 MP=-10\\.0 PDef=\\+1800\\.0")).toList();
		check(jars.size() == 1 && codecs.size() == 1 && mechanical.size() == 1 && applied.size() == 1,
			"one JAR-bound 059 codec, mechanical and native receipt");
		final String jar = jars.getFirst().substring("NATIVE059_JAR ".length());
		final var codec = codecs.getFirst().split(" ");
		check(jar.equals(codec[1]), "059 codec and native receipts use the same JAR");
		final var key = Pattern.compile(fields).matcher(mechanical.getFirst());
		check(key.find() && applied.getFirst().contains("sourceKey=" + key.group(1) + " "), "059 parity uses the same qualified historical key");
		return new Parity(jar, course.source().plan(), 1, digest(line(mechanical.getFirst()) + line(applied.getFirst()) + line(codec[2])));
	}

	private static void verifyLegacyReplay(Path evidence, Path candidate) throws IOException
	{
		final var rows = evidenceLines(evidence);
		final String prefix = "MODEL_CODE_SOURCE ";
		final var sources = rows.stream().filter(row -> row.startsWith(prefix)).toList();
		final var jars = rows.stream().filter(row -> row.startsWith("049_MODEL_SHA ")).toList();
		final var witnesses = rows.stream().filter(row -> row.startsWith("049_PARITY ")).toList();
		check(sources.size() == 1 && candidate.equals(Path.of(URI.create(sources.getFirst().substring(prefix.length()))).toRealPath())
			&& jars.equals(List.of("049_MODEL_SHA " + fileFingerprint(candidate)))
			&& witnesses.equals(List.of("049_PARITY comparisons=48 sha256=" + PhantomSimCompatibility052.LEGACY_PARITY)),
			"candidate 049 stock-loadout replay witness");
	}

	private static List<String> evidenceLines(Path evidence) throws IOException
	{
		check(Files.isRegularFile(evidence, LinkOption.NOFOLLOW_LINKS), "parity receipt file");
		try (var input = Files.newInputStream(evidence, LinkOption.NOFOLLOW_LINKS))
		{
			final byte[] bytes = input.readNBytes(16 * 1024 + 1);
			check(bytes.length > 0 && bytes.length <= 16 * 1024 && bytes[bytes.length - 1] == '\n', "bounded parity output");
			return new String(bytes, StandardCharsets.UTF_8).lines().toList();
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
