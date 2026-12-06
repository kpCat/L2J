package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.CombatTraining058Course.signature;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/** Signs one qualifying DB-free reconstructed cell with an ephemeral key and verifies it from disk. */
final class CombatTraining060Control
{
	private CombatTraining060Control() { }

	static boolean confirm(PhantomSoloOpening060.Context context, Path scratch) throws Exception
	{
		final var candidate = PhantomCombatCampaign060.cell(context.key(), context);
		final var cell = new PhantomUtilityCourse058.Cell(candidate.prefix(), candidate.key(), "1", candidate.actions());
		final PhantomUtilityCourse058.Proof proof;
		try (var workers = new PhantomCombatTrainingWorkers(4))
		{
			proof = CombatTraining058Course.train(context, workers, 1, cell.key());
			if (PhantomUtilityCourse058.qualified(cell, proof) == null) { return false; }
			final var parallel = CombatTraining058Course.train(context, workers, 4, cell.key());
			require(proof.encode().equals(parallel.encode()), "CONTROL_060_WORKER_ORDER");
		}
		final Path root = Files.createTempDirectory(scratch.toRealPath(), "opening060-control-");
		final var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final String signer = Base64.getUrlEncoder().withoutPadding().encodeToString(pair.getPublic().getEncoded());
		final var version = PhantomUtilityCourse058.Version.OPENING;
		final var unpinned = new PhantomUtilityCourse058.Plan(null, "0".repeat(40), digest("DB_FREE_STOCK_CONTROL_060"),
			context.fixture().stock(), PhantomCombatCampaign060.PRIOR_DEMAND, signer, false, List.of(cell), version);
		final String planText = unpinned.encode(), pin = digest(planText);
		atomicWrite(root.resolve("plan.tsv"), planText, PhantomUtilityCourse058.MAX_PLAN, false);
		final var plan = PhantomUtilityCourse058.readPlan(root, pin, version);
		final String launchBody = PhantomUtilityCourse058.launchLine(plan, Instant.now());
		atomicWrite(root.resolve("launch.tsv"), launchBody + "signature\t" + signature(pair.getPrivate(), launchBody), 512, false);
		final var launch = PhantomUtilityCourse058.readLaunch(root, plan);
		final String frame = PhantomUtilityCourse058.frame(plan, 0, pin, proof.encode());
		final String segment = frame + "signature\t" + signature(pair.getPrivate(), frame);
		Files.createDirectory(root.resolve("segments"));
		atomicWrite(PhantomUtilityCourse058.segment(root, 0), segment, PhantomUtilityCourse058.MAX_PROOF, false);
		final var verified = PhantomUtilityCourse058.readProof(root, plan, 0, pin, segment);
		final var opening = PhantomUtilityCourse058.qualified(cell, verified);
		final String head = digest(segment);
		final String terminal = PhantomUtilityCourse058.terminalLine(plan, launch, "COURSE_COMPLETE", 1, proof.blocks(), head, Instant.now());
		final String index = line(version.schema, pin, digest(terminal)) + PhantomUtilityCourse058.indexLine(cell, opening, head);
		final String publication = PhantomUtilityCourse058.publicationLine(plan, launch, terminal, index, 1);
		atomicWrite(root.resolve("terminal.tsv"), terminal, 1024, false);
		atomicWrite(root.resolve("index.tsv"), index, PhantomUtilityCourse058.MAX_PLAN, false);
		atomicWrite(root.resolve("publication.sig"), signature(pair.getPrivate(), publication), 128, false);
		atomicWrite(root.resolve("publication.tsv"), publication, 1024, false);
		final var generation = PhantomUtilityCourse058.verify(root, plan);
		require(generation.rows().size() == 1 && opening.equals(generation.rows().get(context.key())), "CONTROL_060_INDEX");
		System.out.printf("VERIFIED_060_CONTROL provenance=DEMAND_STOCK_RECONSTRUCTED root=%s plan=%s terminal=%s index=%s "
			+ "recipe=%s hp=%s/%s mp=%s/%s key=%s opening=%s blocks=%d deterministicLanes=1/4%n", root, pin, generation.terminal(),
			generation.index(), cell.prefix(), context.fixture().hp(), context.fixture().maximumHp(), context.fixture().mp(), context.maximumMp(),
			cell.key(), opening, proof.blocks());
		return true;
	}
}
