package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/** DB-free signed-plan format checks, using a caller-owned scratch directory. */
public final class PhantomCombatCampaign060Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]);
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
		System.out.println("CAMPAIGN_060_PLAN_FORMAT_AND_BOOT_AUTHORITY PASS");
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

	@FunctionalInterface
	private interface Checked { void run() throws Exception; }
}
