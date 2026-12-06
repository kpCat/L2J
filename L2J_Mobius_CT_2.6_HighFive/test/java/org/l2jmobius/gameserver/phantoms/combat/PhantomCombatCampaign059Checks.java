package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/** DB-free authorization and fixed-window checks. Uses the caller's owned scratch. */
public final class PhantomCombatCampaign059Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]);
		final var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final String signer = Base64.getUrlEncoder().withoutPadding().encodeToString(keys.getPublic().getEncoded());
		final String source = "a".repeat(40), game = "b".repeat(64), artifact = "c".repeat(64);
		final String stock = "d".repeat(64), previousPlan = "e".repeat(64);
		final String previousIndex = "f".repeat(64), previousTerminal = "0".repeat(64);
		final String envelope = PhantomCombatCampaign059.envelopeLine(source, game, artifact, stock, signer,
			previousPlan, previousIndex, previousTerminal);
		Files.writeString(root.resolve("campaign.tsv"), envelope);
		final var approved = PhantomCombatCampaign059.readEnvelope(root, PhantomCombatScenarioGenerator.digest(envelope));
		final Instant start = Instant.now().minusSeconds(1201), end = start.plusSeconds(1200);
		final String demand = "1".repeat(64), plan = "2".repeat(64), reuse = "3".repeat(64);
		final String seal = PhantomCombatCampaign059.sealLine(approved, start, end, demand, plan, reuse);
		final var sig = Signature.getInstance("Ed25519");
		sig.initSign(keys.getPrivate());
		sig.update(seal.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		final String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign()) + "\n";
		Files.writeString(root.resolve("seal.tsv"), seal + "signature\t" + signature);
		if (!PhantomCombatCampaign059.readSeal(root, approved).plan().equals(plan))
		{
			throw new AssertionError("sealed plan identity");
		}
		Files.writeString(root.resolve("seal.tsv"), seal.replace(plan, "4".repeat(64)) + "signature\t" + signature);
		refuses(() -> PhantomCombatCampaign059.readSeal(root, approved));
		refuses(() -> PhantomCombatCampaign059.sealLine(approved, start, end.plusMillis(1), demand, plan, reuse));
		refuses(() -> PhantomCombatCampaign059.readEnvelope(root, "5".repeat(64)));
		final Path accepted = root.resolve("accepted.tsv");
		PhantomCombatCampaign059.publishOnce(accepted, seal, 1024);
		PhantomCombatCampaign059.publishOnce(accepted, seal, 1024);
		refuses(() -> PhantomCombatCampaign059.publishOnce(accepted, seal.replace(plan, "4".repeat(64)), 1024));

		final var version = PhantomUtilityCourse058.Version.OBSERVED;
		final var empty = new PhantomUtilityCourse058.Plan(null, source, artifact, stock, demand, signer, true, List.of(), version);
		final String planText = empty.encode();
		final String approvedPlan = PhantomCombatScenarioGenerator.digest(planText);
		Files.writeString(root.resolve("plan.tsv"), planText);
		final var terminalPlan = PhantomUtilityCourse058.readPlan(root, approvedPlan, version);
		refuses(() -> PhantomUtilityCourse058.readPlan(root, approvedPlan));
		final String launchBody = PhantomUtilityCourse058.launchLine(terminalPlan, end);
		Files.writeString(root.resolve("launch.tsv"), launchBody + "signature\t" + sign(sig, launchBody));
		final var launch = PhantomUtilityCourse058.readLaunch(root, terminalPlan);
		if (!launch.deadline().equals(end.plusSeconds(7200))) { throw new AssertionError("absolute course deadline"); }
		final String terminal = PhantomUtilityCourse058.terminalLine(terminalPlan, launch, "COURSE_NO_NEW_TRAIN_CELLS", 0, 0,
			approvedPlan, end);
		final String index = PhantomReserveCourse056.line(version.schema, approvedPlan, PhantomCombatScenarioGenerator.digest(terminal));
		final String publication = PhantomUtilityCourse058.publicationLine(terminalPlan, launch, terminal, index, 0);
		Files.createDirectory(root.resolve("segments"));
		Files.writeString(root.resolve("terminal.tsv"), terminal);
		Files.writeString(root.resolve("index.tsv"), index);
		Files.writeString(root.resolve("publication.tsv"), publication);
		Files.writeString(root.resolve("publication.sig"), sign(sig, publication));
		if (!PhantomUtilityCourse058.verify(root, terminalPlan).rows().isEmpty()) { throw new AssertionError("empty terminal"); }
		Files.writeString(root.resolve("index.tsv"), index + "bad row\n");
		refuses(() -> PhantomUtilityCourse058.verify(root, terminalPlan));
		System.out.println("CAMPAIGN_059_AUTHORIZATION PASS");
	}

	private static String sign(Signature signer, String content) throws Exception
	{
		signer.update(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		return Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign()) + "\n";
	}

	private static void refuses(Checked action) throws Exception
	{
		try { action.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError("authorization accepted invalid input");
	}

	@FunctionalInterface
	private interface Checked { void run() throws Exception; }
}
