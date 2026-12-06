package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.isHash;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A boot-pinned envelope and one exact, off-tick signed plan for that boot's demand. */
final class PhantomCombatCampaign059
{
	static final String DIRECTORY = "combat-training-059";
	static final String PROPERTY = "phantom.combat.sim059";
	static final String ENVELOPE = "combat-campaign/059/1";
	static final String SEALED = "combat-seal/059/1";
	static final String ARTIFACTS = "combat-training-artifacts/059/1";
	static final String REUSE = "combat-reuse/059/1";
	static final Duration WINDOW = Duration.ofMinutes(20);
	static final Duration COURSE = Duration.ofHours(2);
	static final int MIN_WORKERS = 4, MAX_WORKERS = 6, MAX_CELLS = 2048, MAX_BLOCKS = 131072;
	static final int MAX_DEMAND = 8 * 1024 * 1024;

	record Envelope(String pin, String source, String game, String artifact, String stock, String signer,
		String previousPlan, String previousIndex, String previousTerminal)
	{
		boolean historical(PhantomUtilityCourse058.Generation previous, String plan)
		{
			return previous != null && previousPlan.equals(plan) && previousIndex.equals(previous.index())
				&& previousTerminal.equals(previous.terminal());
		}
	}

	record Seal(Instant start, Instant end, String demand, String plan, String reuse, String exact) { }

	private PhantomCombatCampaign059() { }

	static String envelopeLine(String source, String game, String artifact, String stock, String signer,
		String previousPlan, String previousIndex, String previousTerminal)
	{
		return line(ENVELOPE, source, game, artifact, stock, signer, previousPlan, previousIndex, previousTerminal,
			WINDOW.toSeconds(), COURSE.toSeconds(), MIN_WORKERS, MAX_WORKERS, MAX_CELLS, MAX_BLOCKS, MAX_DEMAND,
			PhantomUtilityCourse058.MAX_BYTES);
	}

	static Envelope readEnvelope(Path root, String expected) throws IOException
	{
		final String exact = read(root.resolve("campaign.tsv"), 2048);
		final String[] f = exact.stripTrailing().split("\t", -1);
		require(isHash(expected) && expected.equals(digest(exact)) && f.length == 17 && f[0].equals(ENVELOPE)
			&& f[1].matches("[a-f0-9]{40}") && Arrays.stream(f, 2, 5).allMatch(PhantomReserveCourse056::isHash)
			&& Arrays.stream(f, 6, 9).allMatch(PhantomReserveCourse056::isHash)
			&& exact.equals(envelopeLine(f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8])), "CAMPAIGN_059_PIN");
		PhantomUtilityCourse058.publicKey(f[5]);
		return new Envelope(expected, f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8]);
	}

	static String sealLine(Envelope envelope, Instant start, Instant end, String demand, String plan, String reuse) throws IOException
	{
		require(!end.isBefore(start) && !end.isAfter(start.plus(WINDOW)) && isHash(demand) && isHash(plan) && isHash(reuse),
			"CAMPAIGN_059_SEAL_WINDOW");
		return line(SEALED, envelope.pin(), start, end, demand, plan, reuse);
	}

	static Seal readSeal(Path root, Envelope envelope) throws IOException
	{
		final String exact = read(root.resolve("seal.tsv"), 1024);
		final int sig = exact.lastIndexOf("\nsignature\t");
		require(sig >= 0, "CAMPAIGN_059_SEAL_SIGNATURE");
		final String body = exact.substring(0, sig + 1);
		PhantomUtilityCourse058.verifySignature(envelope.signer(), body, exact.substring(sig + "\nsignature\t".length()));
		final String[] f = body.stripTrailing().split("\t", -1);
		require(f.length == 7, "CAMPAIGN_059_SEAL_FIELDS");
		final Instant start = Instant.parse(f[2]), end = Instant.parse(f[3]);
		require(!end.isAfter(Instant.now()) && body.equals(sealLine(envelope, start, end, f[4], f[5], f[6])), "CAMPAIGN_059_SEAL");
		return new Seal(start, end, f[4], f[5], f[6], digest(exact));
	}

	static PhantomUtilityCourse058.Plan plan(Path root, Envelope envelope, Seal seal) throws IOException
	{
		final var plan = PhantomUtilityCourse058.readPlan(root, seal.plan(), PhantomUtilityCourse058.Version.OBSERVED);
		require(plan.live() && plan.stock().equals(envelope.stock()) && plan.coverage().equals(seal.demand())
			&& plan.artifact().equals(envelope.artifact()) && plan.source().equals(envelope.source())
			&& plan.signer().equals(envelope.signer()), "CAMPAIGN_059_PLAN_BINDING");
		return plan;
	}

	static String artifact(Path tool) throws IOException
	{
		final var text = new StringBuilder(ARTIFACTS + "\n");
		for (String name : PhantomUtilityCourse058.JARS)
		{
			text.append(line(name, PhantomSimCompatibility052.fileFingerprint(tool.resolve("runner").resolve(name))));
		}
		require(text.toString().equals(read(tool.resolve("artifacts.tsv"), 4096)), "CAMPAIGN_059_RUNNER_ARTIFACT");
		return digest(text.toString());
	}

	static PhantomCombatDemand059.Snapshot demand(Path root, Seal seal) throws IOException
	{
		final String exact = read(root.resolve("demand.tsv"), MAX_DEMAND);
		require(seal == null || seal.demand().equals(digest(exact)), "CAMPAIGN_059_DEMAND_DIGEST");
		final var snapshot = PhantomCombatDemand059.decode(exact.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		require(snapshot.sealed(), "CAMPAIGN_059_DEMAND_OPEN");
		return snapshot;
	}

	static Map<String, String> reuse(Path root, Envelope envelope, Seal seal, PhantomUtilityCourse058.Generation historical) throws IOException
	{
		final String exact = read(root.resolve("reuse.tsv"), 32 * 1024);
		final List<String> lines = exact.lines().toList();
		require(seal.reuse().equals(digest(exact)) && !lines.isEmpty() && lines.size() <= 158
			&& lines.getFirst().equals(line(REUSE, envelope.previousPlan(), envelope.previousIndex(), envelope.previousTerminal()).stripTrailing()),
			"CAMPAIGN_059_REUSE_DIGEST");
		final Map<String, String> result = new HashMap<>();
		for (String row : lines.subList(1, lines.size()))
		{
			final String[] f = row.split("\t", -1);
			final var opening = f.length == 3 ? historical.rows().get(f[1]) : null;
			require(opening != null && isHash(f[0]) && f[2].equals(opening.toString())
				&& result.putIfAbsent(f[0], f[1]) == null, "CAMPAIGN_059_REUSE_ROW");
		}
		return Map.copyOf(result);
	}

	static boolean holdout(String key)
	{
		// Every occurrence of an exact observed state is assigned to the same side.
		return Integer.parseInt(key.substring(0, 4), 16) % 5 == 0;
	}

	static List<PhantomUtilityCourse058.Cell> cells(PhantomCombatDemand059.Snapshot demand, Set<String> closed, Set<String> reuseKeys)
	{
		final Set<String> seen = new HashSet<>();
		return demand.rows().stream()
			.filter(row -> row.fixture() != null && !holdout(row.key()) && !closed.contains(row.key())
				&& (row.mechanicalKey() == null || !reuseKeys.contains(row.mechanicalKey())))
			.sorted(Comparator.comparingLong(PhantomCombatDemand059.Row::count).reversed()
				.thenComparingInt(row -> row.fixture().level()).thenComparing(PhantomCombatDemand059.Row::key))
			.filter(row -> seen.add(row.key())).limit(MAX_CELLS)
			.map(row ->
			{
				final var f = row.fixture();
				return new PhantomUtilityCourse058.Cell(new PhantomUtilityCourse058.Prefix(f.profession(), f.level(), f.weapon(), f.npc()),
					row.key(), "0", f.actions().stream().map(a -> new PhantomUtilityCourse058.Opening(a.id(), a.rank(), a.kind())).toList());
			}).toList();
	}

	static void publishOnce(Path file, String exact, int limit) throws IOException
	{
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS))
		{
			final Path staged = Files.createTempFile(file.getParent(), "course059-", ".writing");
			try
			{
				PhantomCombatTrainingCampaign.atomicWrite(staged, exact, limit, true);
				try { Files.createLink(file, staged); }
				catch (java.nio.file.FileAlreadyExistsException concurrent) { /* Check the immutable winner below. */ }
			}
			finally { Files.deleteIfExists(staged); }
		}
		require(exact.equals(read(file, limit)), "CAMPAIGN_059_IMMUTABLE");
	}
}
