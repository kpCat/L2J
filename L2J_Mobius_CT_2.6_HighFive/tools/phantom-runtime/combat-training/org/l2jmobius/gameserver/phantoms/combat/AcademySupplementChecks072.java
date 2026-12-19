package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;

public final class AcademySupplementChecks072
{
	public static void main(String[] args) throws Exception
	{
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
}
