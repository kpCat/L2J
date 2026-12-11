package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** Focused checks for the obligation and holdout boundaries. */
public final class AcademySemantic071Checks
{
	public static void main(String[] args)
	{
		final String fit = "1".repeat(64), blind = "2".repeat(64), selector = "3".repeat(64);
		final String driver = "n-1_0_16_16_4338_1_4338_1_22_sword@o11^" + fit;
		final var direct = AcademySemantic071.obligation(driver);
		if (!direct.driver().equals(driver) || !direct.recipe().equals(fit) || !direct.holdout().isEmpty()
			|| !direct.requirement().equals("DISCOVER_AND_VERIFY_COMPONENTS"))
		{ throw new AssertionError("Discovery must keep its original recipe and require the discovered products"); }
		final var first = AcademyObjectivePlan.decode(driver.replace("n-1_", "n0_") + "~" + selector);
		final var second = AcademyObjectivePlan.decode(driver.replace("n-1_", "n2_") + "~" + selector);
		if (!AcademySemantic071.componentScene(first).equals(AcademySemantic071.componentScene(second)))
		{ throw new AssertionError("Independent component products of one dispatch can share the scene"); }
		for (String changed : new String[] { first.id().replace(fit, blind), first.id().replace("4338_1", "4338_2"),
			first.id().replace("@o11", "@p11"), first.id().replace("_16_16_", "_17_17_") })
		{
			if (AcademySemantic071.componentScene(first).equals(AcademySemantic071.componentScene(AcademyObjectivePlan.decode(changed))))
			{ throw new AssertionError("A different recipe, rank, modality, or level must not share an observation"); }
		}
		final String comparison = "cp_0_16_16_1_1_2_1_22_sword@o11^" + fit;
		final var transfer = AcademySemantic071.obligation(comparison + "^" + blind);
		if (!transfer.holdout().equals(blind) || !transfer.recipe().equals(fit) || !transfer.requirement().equals("CHOICE"))
		{ throw new AssertionError("Independent BLIND must remain distinct from the training recipe"); }
		checkColdFallback();
		System.out.println("ACADEMY_071_SEMANTIC_CHECKS_OK");
	}

	private static void checkColdFallback()
	{
		final var limits = new AcademyCampaignPlan.Limits(4, 1, 12, 180, 32, 512, 1, 7, List.of("coliseum"), List.of("ordinary"));
		final var manifest = new AcademyCampaign.Manifest(Path.of("stock"), Path.of("geo"), null, 1, "", "", "", "", "stock", "auto", 0,
			limits, null, "", "");
		final var actor = new AcademyScenarioSpec.Actor(16, "ordinary");
		final var npc = new AcademyScenarioSpec.Npc(20008, 14);
		final var setup = new AcademyScenarioSpec(List.of(actor), List.of(), List.of(npc));
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 11, "ordinary", 12, false, 11, setup);
		final String id = "n-1_0_16_16_3_1_3_1_22_sword@o11^" + "a".repeat(64);
		if (!AcademyWarmWorker.eligible(manifest, new Job(0, 0, 0, false, recipe, Phase.FIT, id))
			|| AcademyWarmWorker.eligible(manifest, new Job(0, 0, 0, false, recipe, Phase.BLIND_CHOICE, id))
			|| AcademyWarmWorker.eligible(manifest, new Job(0, 0, 0, false, recipe, Phase.FIT, id.replace("_3_1", "_4338_1"))))
		{ throw new AssertionError("Only the explicit serial native recipe is admitted"); }
	}

	private AcademySemantic071Checks() { }
}
