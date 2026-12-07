package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCampaign060.Lineage;

/** DB-free signed-plan format checks, using a caller-owned scratch directory. */
public final class PhantomCombatCampaign060Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length < 1 || args.length > 2) { throw new IllegalArgumentException("Expected an empty owned scratch child and optional read-only dist"); }
		final Path root = ownedFixture(args[0]);
		final Path archive = args.length == 2 ? Path.of(args[1]).toRealPath() : null;
		if (archive != null && (root.startsWith(archive) || archive.startsWith(root))) { throw new IOException("CAMPAIGN_060_TEST_ARCHIVE_OVERLAP"); }
		final String retryPin = "a".repeat(64);
		final var follow = new PhantomCombatFollow060(root, "FOLLOW-R2:" + retryPin);
		if (!follow.status().contains("\"campaign\":\"" + retryPin + "\"") || !follow.status().contains("\"lineage\":\"060-r2\""))
		{
			throw new AssertionError("060-r2 requires an independent explicit campaign selector");
		}
		final KeyPair keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final String signer = Base64.getUrlEncoder().withoutPadding().encodeToString(keys.getPublic().getEncoded());
		final var actions = List.of(new PhantomUtilityCourse058.Opening(0, 0, PhantomSoloUtility058.Support.DIRECT_DAMAGE),
			new PhantomUtilityCourse058.Opening(3, 1, PhantomSoloUtility058.Support.DIRECT_DAMAGE));
		final var cell = new PhantomUtilityCourse058.Cell(new PhantomUtilityCourse058.Prefix(1, 22, 2499, 18320),
			"a".repeat(64), "0", actions);
		final var version = PhantomUtilityCourse058.Version.OPENING;
		if (!plan(root, signer, List.of(cell), version).cells().equals(List.of(cell)))
		{
			throw new AssertionError("060 must admit two lawful direct alternatives");
		}
		refuses(() -> plan(root, signer, List.of(), version));
		refuses(() -> plan(root, signer, List.of(cell), PhantomUtilityCourse058.Version.OBSERVED));
		final var refusal = new PhantomCombatDemand060.Row("-", "f".repeat(64), 1, "ONLY_ONE_LEGAL_ACTION", null);
		final var counts = new PhantomCombatDemand060.DocumentStats(1, 1, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0);
		final var noReplay = new PhantomCombatDemand060.Snapshot(true, 1, 1, 1, List.of(refusal), counts);
		refuses(() -> PhantomCombatCampaign060.select(noReplay, "d".repeat(64)));
		seal(root, keys, signer);
		retry(root, signer);
		if (archive != null) { retryHistory(root, archive); }
		System.out.println("CAMPAIGN_060_PLAN_FORMAT_AND_BOOT_AUTHORITY PASS");
	}

	private static Path ownedFixture(String argument) throws IOException
	{
		final Path root = Path.of(argument).toAbsolutePath().normalize();
		if (!root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("CAMPAIGN_060_TEST_FIXTURE_PATH"); }
		try (var files = Files.list(root))
		{
			if (files.findAny().isPresent()) { throw new IOException("CAMPAIGN_060_TEST_FIXTURE_NOT_EMPTY"); }
		}
		for (Path run = root.getParent(); run != null; run = run.getParent())
		{
			final Path marker = run.resolve(".codex-owned.json");
			if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) || Files.size(marker) > 4096) { continue; }
			final String text = Files.readString(marker);
			final boolean owner = property(text, "task", "PHANTOM-SOLO-OPENING-AND-LIVE-DEMAND-060")
				|| property(text, "task", "PHANTOM-ACTION-LEVEL-COMBAT-EXPERIENCE-061")
				|| property(text, "task", "PHANTOM-COMBAT-ACADEMY-062")
				|| property(text, "task", "PHANTOM-ACADEMY-NATIVE-EVIDENCE-AND-QUALITY-063")
				|| property(text, "task", "PHANTOM-ACADEMY-OBJECTIVE-DRIVEN-LEARNING-064")
				|| property(text, "task", "PHANTOM-ACADEMY-FULL-SKILL-CURRICULUM-065");
			if (property(text, "project", "PhantomWorld") && owner
				&& property(text, "run", run.getFileName().toString()) && property(text, "absolute_root", run.toString())) { return root; }
			break;
		}
		throw new IOException("CAMPAIGN_060_TEST_FIXTURE_NOT_OWNED");
	}

	private static boolean property(String text, String name, String expected)
	{
		final String escaped = expected.replace("\\", "\\\\").replace("\"", "\\\"");
		return Pattern.compile("\"" + name + "\"\\s*:\\s*\"" + Pattern.quote(escaped) + "\"").matcher(text).find();
	}

	private static void retry(Path root, String signer) throws Exception
	{
		final Path retry = Files.createDirectory(root.resolve("retry"));
		final Path campaign = retry.resolve("campaign.tsv");
		final String original = Files.readString(root.resolve("campaign.tsv"));
		final String envelope = PhantomCombatCampaign060.envelopeLine(Lineage.RETRY,
			"a".repeat(40), "b".repeat(64), "c".repeat(64), "d".repeat(64), signer);
		final String pin = PhantomCombatScenarioGenerator.digest(envelope);
		Files.writeString(campaign, envelope);
		if (PhantomCombatCampaign060.readEnvelope(retry, pin, Lineage.RETRY).lineage() != Lineage.RETRY)
		{
			throw new AssertionError("retry lineage changed");
		}
		refuses(() -> PhantomCombatCampaign060.readEnvelope(retry, pin));
		final String foreign = envelope.replace(PhantomCombatCampaign060.ORIGINAL_CAMPAIGN, "0".repeat(64));
		Files.writeString(campaign, foreign);
		refuses(() -> PhantomCombatCampaign060.readEnvelope(retry, PhantomCombatScenarioGenerator.digest(foreign), Lineage.RETRY));
		Files.writeString(campaign, original);
		refuses(() -> PhantomCombatCampaign060.readEnvelope(retry, PhantomCombatScenarioGenerator.digest(original), Lineage.RETRY));
		Files.writeString(retry.resolve("demand.tsv"), "combat-demand/060/1\ttrue\n");
		refuses(() -> PhantomCombatCampaign060.demand(retry, null, null, Lineage.RETRY), "CAMPAIGN_060_R2_DEMAND_SCHEMA");
		final var fresh = new PhantomCombatDemand060(0);
		Files.write(retry.resolve("demand.tsv"), fresh.snapshot(PhantomCombatCampaign060.WINDOW.toNanos()));
		final var sealed = PhantomCombatCampaign060.demand(retry, null, null, Lineage.RETRY).snapshot();
		if (!sealed.sealed()) { throw new AssertionError("fresh retry schema did not round-trip"); }
		refuses(() -> PhantomCombatCampaign060.select(sealed, "d".repeat(64)), "CAMPAIGN_060_NO_ACTUAL_REPLAY");
	}

	private static void retryHistory(Path root, Path originalDist) throws Exception
	{
		PhantomCombatCampaign060.verifyRetryHistory(originalDist);
		final Path isolated = root.resolve("archive");
		final Path history = Files.createDirectories(isolated.resolve("learned").resolve(Lineage.ORIGINAL.directory()));
		final Path original = originalDist.resolve("learned").resolve(Lineage.ORIGINAL.directory());
		final var archived = PhantomCombatCampaign060.demand(original, null, null).snapshot();
		if (!archived.sealed() || archived.observedRecords() != 2135) { throw new AssertionError("archived original demand changed"); }
		for (String name : List.of("campaign.tsv", "demand.tsv", "observation.tsv")) { Files.copy(original.resolve(name), history.resolve(name)); }
		PhantomCombatCampaign060.verifyRetryHistory(isolated);
		Files.writeString(history.resolve("seal.tsv"), "stale\n");
		refuses(() -> PhantomCombatCampaign060.verifyRetryHistory(isolated), "CAMPAIGN_060_R2_HISTORY_NOT_CLOSED");
		Files.delete(history.resolve("seal.tsv"));
		Files.writeString(history.resolve("demand.tsv"), "foreign\n");
		refuses(() -> PhantomCombatCampaign060.verifyRetryHistory(isolated), "CAMPAIGN_060_R2_HISTORY_PIN");
	}

	private static void seal(Path root, KeyPair keys, String signer) throws Exception
	{
		final String envelopeLine = PhantomCombatCampaign060.envelopeLine("a".repeat(40), "b".repeat(64), "c".repeat(64), "d".repeat(64), signer);
		Files.writeString(root.resolve("campaign.tsv"), envelopeLine);
		final var approved = PhantomCombatCampaign060.readEnvelope(root, PhantomCombatScenarioGenerator.digest(envelopeLine));
		final Instant start = Instant.parse("2026-07-01T00:00:00Z"), boot = start.minusSeconds(1), end = start.plusSeconds(1200);
		final String demand = "e".repeat(64), plan = "f".repeat(64);
		final Path observed = root.resolve("observation.tsv");
		Files.writeString(observed, PhantomCombatCampaign060.observationLine(approved, start, 33340, boot));
		final var observation = PhantomCombatCampaign060.observation(root, approved);
		final String content = PhantomCombatCampaign060.sealLine(approved, observation, end, demand, plan);
		final var signerTool = Signature.getInstance("Ed25519");
		signerTool.initSign(keys.getPrivate());
		signerTool.update(content.getBytes(StandardCharsets.UTF_8));
		final String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(signerTool.sign());
		Files.writeString(root.resolve("seal.tsv"), content + "signature\t" + signature + "\n");
		if (!PhantomCombatCampaign060.readSeal(root, approved, observation).plan().equals(plan))
		{
			throw new AssertionError("signed plan could not be read");
		}
		Files.writeString(observed, PhantomCombatCampaign060.observationLine(approved, start, 33340, boot.minusSeconds(1)));
		final var foreign = PhantomCombatCampaign060.observation(root, approved);
		refuses(() -> PhantomCombatCampaign060.readSeal(root, approved, foreign));
		refuses(() -> PhantomCombatCampaign060.sealLine(approved, observation, end.plusNanos(1), demand, plan));
	}

	private static PhantomUtilityCourse058.Plan plan(Path root, String signer, List<PhantomUtilityCourse058.Cell> cells,
		PhantomUtilityCourse058.Version version) throws IOException
	{
		final var plan = new PhantomUtilityCourse058.Plan(null, "b".repeat(40), "c".repeat(64), "d".repeat(64),
			"e".repeat(64), signer, true, cells, version);
		final String body = plan.encode();
		Files.writeString(root.resolve("plan.tsv"), body);
		return PhantomUtilityCourse058.readPlan(root, PhantomCombatScenarioGenerator.digest(body), version);
	}

	private static void refuses(Checked action) throws Exception
	{
		try { action.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError("invalid course plan accepted");
	}

	private static void refuses(Checked action, String code) throws Exception
	{
		try { action.run(); }
		catch (IOException invalid)
		{
			if (("RESERVE_COURSE_" + code).equals(invalid.getMessage())) { return; }
			throw invalid;
		}
		throw new AssertionError("expected " + code);
	}

	@FunctionalInterface
	private interface Checked { void run() throws Exception; }
}
