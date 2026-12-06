package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.isHash;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatDemand060.Snapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Cell;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Plan;

/** Signed finite course bound to a single observation by one GameServer boot. */
final class PhantomCombatCampaign060
{
	static final String DIRECTORY = "combat-training-060";
	static final String PROPERTY = "phantom.combat.sim060";
	static final String ORIGINAL_CAMPAIGN = "908f5cd79048fe30e93cb19aea5df13e22fa621368222e6fb453e93e779d273c";
	private static final String ORIGINAL_DEMAND = "26ec4a0fc6193d808517f24b9e0fe52c352217f9c6b129f8b0ff97928fdec2cf";
	private static final String ORIGINAL_OBSERVATION = "71e6fea6c3e72c06dd2779475a7e75db4a1c8c4140fd1c7bd0379570aab11b13";
	static final String PRIOR_CAMPAIGN = "8f0f7ee5e894d33b18b07e87da72e8f2137ae3cff5412c8d218da3e1437c8db9";
	static final String PRIOR_PLAN = "861dd239cbd1648e63d309deef1f710ca1c1e1ada98012eeb6d3582e58fefb7f";
	static final String PRIOR_INDEX = "57dcede8faf92a72d391b135cc7c7786a43a9259be030a50970c42c9ae030af4";
	static final String PRIOR_TERMINAL = "935c54c58e3704f91a486810cda43f20fb1703ebb62e94be1980aa527a5746c4";
	static final String PRIOR_DEMAND = "1ea9408fef245ac618a2a60a613a8b5ee28a1d1be413ca76687192ce275320bc";
	static final Duration WINDOW = PhantomCombatCampaign059.WINDOW, COURSE = PhantomCombatCampaign059.COURSE;
	static final int MAX_CELLS = PhantomCombatCampaign059.MAX_CELLS, MAX_BLOCKS = PhantomCombatCampaign059.MAX_BLOCKS;
	static final int MAX_DEMAND = PhantomCombatCampaign059.MAX_DEMAND;
	private static final String SEALED = "combat-seal/060/1";
	private static final int OBSERVATION_LIMIT = 512, SEAL_LIMIT = 1024;
	static final PhantomPublishedModelCompatibility.Model MODEL = new PhantomPublishedModelCompatibility.Model("060",
		PhantomSoloOpening060.MODEL, PhantomSoloUtility058.POLICY,
		List.of(PhantomSoloOpening060.class.getName(), PhantomUtilityRollout058.class.getName(), PhantomCombatPairedEvidence.class.getName()),
		List.of(PhantomCombatCampaign060.class.getName(), PhantomCombatFollow060.class.getName(), PhantomCombatDemand060.class.getName(),
			PhantomUtilityCourse058.class.getName(), PhantomUtilityAdvisor058.class.getName(), PhantomTacticalDecision.class.getName(),
			PhantomOpeningProjection060.class.getName(), PhantomOpeningAdvice060.class.getName(), PhantomNpcHit060.class.getName(),
			"org.l2jmobius.gameserver.model.actor.Creature"));

	enum Lineage
	{
		ORIGINAL("060", "FOLLOW:"), RETRY("060-r2", "FOLLOW-R2:");

		final String version, selector;

		Lineage(String version, String selector)
		{
			this.version = version;
			this.selector = selector;
		}

		String directory() { return "combat-training-" + version; }
		String artifacts() { return "combat-training-artifacts/" + version + "/1"; }
		String envelope() { return "combat-campaign/" + version + "/1"; }
	}

	record Envelope(String pin, String source, String game, String artifact, String stock, String signer, Lineage lineage) { }
	record Observation(Instant start, long pid, Instant boot, String exact) { }
	record Seal(Instant end, String demand, String plan, String exact) { }
	record Demand(Snapshot snapshot, String exact) { }
	record Selection(List<Cell> cells, Map<String, PhantomSoloOpening060.Context> replay, int heldout) { }

	private PhantomCombatCampaign060() { }

	static String envelopeLine(String source, String game, String artifact, String stock, String signer)
	{
		return envelopeLine(Lineage.ORIGINAL, source, game, artifact, stock, signer);
	}

	static String envelopeLine(Lineage lineage, String source, String game, String artifact, String stock, String signer)
	{
		final String common = line(lineage.envelope(), source, game, artifact, stock, signer, PRIOR_CAMPAIGN, PRIOR_PLAN, PRIOR_INDEX, PRIOR_TERMINAL,
			PRIOR_DEMAND, WINDOW.toSeconds(), COURSE.toSeconds(), PhantomCombatCampaign059.MIN_WORKERS, PhantomCombatCampaign059.MAX_WORKERS,
			MAX_CELLS, MAX_BLOCKS, MAX_DEMAND, PhantomUtilityCourse058.MAX_BYTES);
		return lineage == Lineage.ORIGINAL ? common : common.substring(0, common.length() - 1) + '\t'
			+ line(ORIGINAL_CAMPAIGN, ORIGINAL_DEMAND, ORIGINAL_OBSERVATION);
	}

	static Envelope readEnvelope(Path root, String expected) throws IOException
	{
		return readEnvelope(root, expected, Lineage.ORIGINAL);
	}

	static Envelope readEnvelope(Path root, String expected, Lineage lineage) throws IOException
	{
		final String exact = read(root.resolve("campaign.tsv"), 2048);
		final String[] f = exact.stripTrailing().split("\t", -1);
		require(isHash(expected) && expected.equals(digest(exact)) && f.length == (lineage == Lineage.ORIGINAL ? 19 : 22)
			&& f[1].matches("[a-f0-9]{40}")
			&& Arrays.stream(f, 2, 5).allMatch(PhantomReserveCourse056::isHash)
			&& exact.equals(envelopeLine(lineage, f[1], f[2], f[3], f[4], f[5])), "CAMPAIGN_060_PIN");
		PhantomUtilityCourse058.publicKey(f[5]);
		return new Envelope(expected, f[1], f[2], f[3], f[4], f[5], lineage);
	}

	static void verifyRetryHistory(Path dist) throws IOException
	{
		final Path original = dist.resolve("learned").resolve(DIRECTORY);
		require(ORIGINAL_CAMPAIGN.equals(digest(read(original.resolve("campaign.tsv"), 2048)))
			&& ORIGINAL_DEMAND.equals(digest(read(original.resolve("demand.tsv"), MAX_DEMAND)))
			&& ORIGINAL_OBSERVATION.equals(digest(read(original.resolve("observation.tsv"), OBSERVATION_LIMIT))),
			"CAMPAIGN_060_R2_HISTORY_PIN");
		for (String file : List.of("plan.tsv", "seal.tsv", "accepted.tsv", "launch.tsv", "terminal.tsv", "publication.tsv", "publication.sig", "index.tsv"))
		{
			require(Files.notExists(original.resolve(file), LinkOption.NOFOLLOW_LINKS), "CAMPAIGN_060_R2_HISTORY_NOT_CLOSED");
		}
	}

	static boolean historical(Generation verified059)
	{
		return verified059 != null && PRIOR_INDEX.equals(verified059.index()) && PRIOR_TERMINAL.equals(verified059.terminal());
	}

	static String observationLine(Envelope envelope, Instant start, long pid, Instant boot)
	{
		return line(envelope.pin(), start, pid, boot);
	}

	static Observation observation(Path root, Envelope envelope) throws IOException
	{
		final String exact = read(root.resolve("observation.tsv"), OBSERVATION_LIMIT);
		final String[] f = exact.stripTrailing().split("\t", -1);
		require(f.length == 4, "CAMPAIGN_060_OBSERVATION_FIELDS");
		final Instant start = Instant.parse(f[1]), boot = Instant.parse(f[3]);
		final long pid = Long.parseLong(f[2]);
		require(pid > 0 && !start.isBefore(boot) && !start.isAfter(Instant.now())
			&& observationLine(envelope, start, pid, boot).equals(exact), "CAMPAIGN_060_OBSERVATION_OWNER");
		return new Observation(start, pid, boot, digest(exact));
	}

	static String sealLine(Envelope envelope, Observation observation, Instant end, String demand, String plan) throws IOException
	{
		require(!end.isBefore(observation.start()) && !end.isAfter(observation.start().plus(WINDOW)) && isHash(demand) && isHash(plan),
			"CAMPAIGN_060_SEAL_WINDOW");
		return line(SEALED, envelope.pin(), observation.exact(), end, demand, plan);
	}

	static Seal readSeal(Path root, Envelope envelope, Observation observation) throws IOException
	{
		final String exact = read(root.resolve("seal.tsv"), SEAL_LIMIT);
		final String marker = "\nsignature\t";
		final int sig = exact.lastIndexOf(marker);
		require(sig >= 0, "CAMPAIGN_060_SEAL_SIGNATURE");
		final String body = exact.substring(0, sig + 1);
		PhantomUtilityCourse058.verifySignature(envelope.signer(), body, exact.substring(sig + marker.length()));
		final String[] f = body.stripTrailing().split("\t", -1);
		require(f.length == 6, "CAMPAIGN_060_SEAL_FIELDS");
		final Instant end = Instant.parse(f[3]);
		require(!end.isAfter(Instant.now()) && body.equals(sealLine(envelope, observation, end, f[4], f[5])), "CAMPAIGN_060_SEAL");
		return new Seal(end, f[4], f[5], digest(exact));
	}

	static Demand demand(Path root, Seal seal, Observation observation) throws IOException
	{
		return demand(root, seal, observation, Lineage.ORIGINAL);
	}

	static Demand demand(Path root, Seal seal, Observation observation, Lineage lineage) throws IOException
	{
		final String exact = read(root.resolve("demand.tsv"), MAX_DEMAND);
		require(lineage != Lineage.RETRY || exact.startsWith(PhantomCombatDemand060.RETRY_SCHEMA + '\t'),
			"CAMPAIGN_060_R2_DEMAND_SCHEMA");
		final var snapshot = PhantomCombatDemand060.decode(exact.getBytes(StandardCharsets.UTF_8));
		require(snapshot.sealed() && snapshot.elapsedNanos() >= 0 && snapshot.elapsedNanos() <= WINDOW.toNanos(), "CAMPAIGN_060_DEMAND_WINDOW");
		final String pin = digest(exact);
		require(seal == null || seal.demand().equals(pin) && seal.end().equals(observation.start().plusNanos(snapshot.elapsedNanos())),
			"CAMPAIGN_060_DEMAND_DIGEST");
		return new Demand(snapshot, pin);
	}

	static Selection select(Snapshot demand, String stock) throws IOException
	{
		final var replay = new HashMap<String, PhantomSoloOpening060.Context>();
		final var assignments = new HashMap<String, String>();
		final var totals = new HashMap<String, Long>();
		final var groups = new TreeSet<String>();
		for (var row : demand.rows())
		{
			if (row.context() == null) { continue; }
			require(isHash(row.key()) && row.key().equals(row.context().key()) && isHash(row.group()) && row.count() > 0,
				"CAMPAIGN_060_ACTUAL_ROW");
			require(stock.equals(row.context().fixture().stock()), "CAMPAIGN_060_ACTUAL_STOCK");
			final var assigned = assignments.putIfAbsent(row.key(), row.group());
			require(assigned == null || assigned.equals(row.group()), "CAMPAIGN_060_GROUP_CONFLICT");
			replay.putIfAbsent(row.key(), row.context());
			groups.add(row.group());
			totals.merge(row.key(), row.count(), Long::sum);
		}
		require(!replay.isEmpty(), "CAMPAIGN_060_NO_ACTUAL_REPLAY");
		final var held = new TreeSet<>(groups.stream().filter(PhantomCombatCampaign059::holdout).toList());
		// A singleton group trains. With more groups, keep both sides populated without splitting a group.
		if (held.size() == groups.size()) { held.removeFirst(); }
		if (held.isEmpty() && groups.size() > 1) { held.add(groups.getLast()); }
		final var cells = replay.keySet().stream().filter(key -> !held.contains(assignments.get(key)))
			.sorted(Comparator.<String>comparingLong(totals::get).reversed().thenComparing(Comparator.naturalOrder()))
			.limit(MAX_CELLS).map(key -> cell(key, replay.get(key))).toList();
		return new Selection(cells, Map.copyOf(replay), replay.size() - cells.size());
	}

	static Cell cell(String key, PhantomSoloOpening060.Context context)
	{
		final var f = context.fixture();
		return new Cell(new PhantomUtilityCourse058.Prefix(f.profession(), f.level(), f.weapon(), f.npc()), key, "0",
			f.actions().stream().map(a -> new PhantomUtilityCourse058.Opening(a.id(), a.rank(), a.kind())).toList());
	}

	static Plan plan(Path root, Envelope envelope, Seal seal, Selection selection) throws IOException
	{
		final var plan = PhantomUtilityCourse058.readPlan(root, seal.plan(), PhantomUtilityCourse058.Version.OPENING);
		require(plan.live() && plan.stock().equals(envelope.stock()) && plan.coverage().equals(seal.demand())
			&& plan.artifact().equals(envelope.artifact()) && plan.source().equals(envelope.source()) && plan.signer().equals(envelope.signer())
			&& plan.cells().equals(selection.cells()), "CAMPAIGN_060_PLAN_BINDING");
		return plan;
	}

	static String acceptance(Envelope envelope, Observation observation, Seal seal)
	{
		return line(envelope.pin(), seal.plan(), seal.exact(), observation.exact());
	}

	static String artifact(Path tool, Lineage lineage) throws IOException
	{
		final var text = new StringBuilder(lineage.artifacts() + "\n");
		for (String name : PhantomUtilityCourse058.JARS)
		{
			text.append(line(name, PhantomSimCompatibility052.fileFingerprint(tool.resolve("runner").resolve(name))));
		}
		require(text.toString().equals(read(tool.resolve("artifacts.tsv"), 4096)), "CAMPAIGN_060_RUNNER_ARTIFACT");
		return digest(text.toString());
	}
}
