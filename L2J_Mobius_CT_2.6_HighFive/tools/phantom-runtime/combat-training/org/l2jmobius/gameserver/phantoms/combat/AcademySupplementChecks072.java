package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;

public final class AcademySupplementChecks072
{
	public static void main(String[] args) throws Exception
	{
		if (args.length != 0) { reproduce(args); return; }
		final var expected = AcademyMechanisticModel.damagePools(6689, 0, 115, false).orElseThrow();
		if (AcademyBasicAudit072.poolDifference(expected, 6689, 0, 5820, 0, 115, 0, true) != AcademyBasicAudit072.Difference.POOL_DRIFT
			|| AcademyBasicAudit072.poolDifference(expected, 6689, 0, 5820, 0, 869, 0, true) != AcademyBasicAudit072.Difference.POOL_WRITE
			|| AcademyBasicAudit072.poolDifference(expected, 6689, 0, 6574, 0, 115, 0, true) != null)
		{ throw new AssertionError("A nested HP loss must neither invalidate the direct law nor supply a clean sample"); }
		final var needs = Set.of("status=SINGLE");
		final var pool = List.of(
			new AcademySupplement072.Option("seen", Stage.FIT, needs),
			new AcademySupplement072.Option("hidden", Stage.BLIND, needs),
			new AcademySupplement072.Option("wrong", Stage.FIT, Set.of("status=NONE")),
			new AcademySupplement072.Option("fresh", Stage.FIT, needs));
		if (!"fresh".equals(AcademySupplement072.reserve(pool, Stage.FIT, needs, Set.of("seen")))
			|| AcademySupplement072.reserve(pool, Stage.QUALIFICATION, needs, Set.of()) != null
			|| AcademySupplement072.reserve(pool, Stage.FIT, Set.of(), Set.of()) != null)
		{ throw new AssertionError("Reserve crossed a phase, repeated a fixture or ignored the missing condition"); }
		final var proof = new AcademySupplementTransfer072.Proof("dispatch", "APPLICABILITY",
			"dispatch/o/BASIC_OR_SCENE/BASIC_OR_SCENE/executor/ACTOR", "ACCEPTED", "pin");
		final var member = new AcademySupplementTransfer072.Member("actor", "scene", Set.of("dispatch", "missing"));
		final var decisions = Map.of(proof.unit(), proof);
		if (!member.remaining("actor", "scene", decisions).equals(Set.of("missing"))
			|| !member.remaining("actor", "unseen", decisions).equals(member.dependencies()))
		{ throw new AssertionError("Only the proven component of the exact member can be removed"); }
		if (!member.reuses("actor", "scene", proof) || member.reuses("other", "scene", proof)
			|| member.reuses("actor", "other", proof)
			|| member.reuses("actor", "scene", new AcademySupplementTransfer072.Proof("dispatch", "POLICY", "x", "ACCEPTED", "pin"))
			|| member.reuses("actor", "scene", new AcademySupplementTransfer072.Proof("missing", "APPLICABILITY", "x", "REJECTED", "pin")))
		{ throw new AssertionError("An unrelated or failed family must never reduce the remaining work"); }
		final var shortPanel = java.util.stream.IntStream.range(0, AcademyNumericImpactGate072.SAMPLE)
			.mapToObj(i -> new AcademyNumericImpactGate072.Observation("MODEL_SAMPLE", i,
				java.util.Collections.nCopies(3, new AcademyNumericImpactGate072.Draw(.5, i % 2 == 0)))).toList();
		if (AcademyNumericImpactGate072.calibrated(shortPanel, 4 * AcademyNumericImpactGate072.SAMPLE)
			|| AcademyNumericImpactGate072.calibrated(shortPanel, 1))
		{ throw new AssertionError("An incomplete or arbitrary reservation was admitted"); }
		System.out.println("ACADEMY_SUPPLEMENT_CHECKS_OK");
	}

	private static void reproduce(String[] args) throws Exception
	{
		final var source = AcademyCampaign.plain(java.nio.file.Path.of(args[0]));
		AcademyDiscoveryPlan072.require(AcademyDiscoveryPlan072.digest(source).equals(
			"43fb20253c5b5263042ffc379d87d1d5e157d740aed36f0804106b073de05483"), "original diagnostic input");
		final var lines = CombatTrainingCourseLedger.checked(java.nio.file.Files.readString(source)).lines().toList();
		final var job = AcademyCampaignPlan.Job.decode(lines.get(1));
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		try
		{
			org.l2jmobius.gameserver.phantoms.player.AcademyActors.bootstrap(java.nio.file.Path.of(".").toRealPath(),
				java.nio.file.Path.of(System.getProperty("phantom.academy.geo")));
			int comparable = 0;
			for (int i = 0; i < 8; i++)
			{
				final var result = AcademyScenario066.observeInitialPrimitive(job.recipe(), objective);
				final var sample = AcademyInitialEffectOutcome072.read(objective, result, AcademyBasicAttackModel.Route.SINGLE);
				System.out.println("DIAGNOSTIC_ONLY " + sample + " initial=" + (result.opening() == null ? "-" : result.opening().initial()));
				AcademyDiscoveryPlan072.require(!sample.conflict(), "native roll or direct write conflict");
				if (sample.comparable()) { comparable++; }
			}
			AcademyDiscoveryPlan072.require(comparable > 0, "no clean diagnostic frame");
		}
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}
}
