package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;

public final class AcademySupplementChecks072
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 4 && (args[0].equals("--prefit") || args[0].equals("--joint")))
		{
			try { verifyPreFit(java.nio.file.Path.of(args[1]), java.nio.file.Path.of(args[2]), java.nio.file.Path.of(args[3]), args[0].equals("--joint")); }
			finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
			return;
		}
		if (args.length != 0) { reproduce(args); return; }
		if (!AcademyGroupPass072.selection(84).equals(AcademyGroupPass072.COMPONENT)
			|| !AcademyGroupPass072.selection(85).equals(AcademyPreFit085.PIN)
			|| !AcademyGroupPass072.selection(86).equals(AcademyPreFit085.JOINT_PIN)
			|| AcademyPreFit085.boundary(AcademyGroupPass072.selection(86)).equals(AcademyPreFit085.INDEX))
		{ throw new AssertionError("Each pre-FIT pass must have its own selection and boundary"); }
		if (!AcademyPreFit085.compatible(.981, .981, 23d / 24) || AcademyPreFit085.compatible(.981, .95, 23d / 24)
			|| AcademyPreFit085.compatible(.981, .981, .8) || AcademyPreFit085.compatible(.981, .981, 1)
			|| AcademyPreFit085.compatible(.981, .981, Double.NaN))
		{ throw new AssertionError("Only stable first-roll estimates with bounded calibration error can transfer"); }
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

	private static void verifyPreFit(java.nio.file.Path program, java.nio.file.Path bank, java.nio.file.Path generation, boolean joint) throws Exception
	{
		final var stock = java.nio.file.Path.of(".").toRealPath();
		org.l2jmobius.gameserver.phantoms.player.AcademyActors.bootstrap(stock, java.nio.file.Path.of(System.getProperty("phantom.academy.geo")));
		final var idle = org.l2jmobius.gameserver.phantoms.player.AcademyActors.idleBaseline();
		final String pin = AcademyGroupPass072.selection(joint ? 86 : 85);
		final String index = AcademyPreFit085.boundary(pin);
		final var catalogue = AcademyProgram070.candidateCatalogue(program, index);
		final var knowledge = AcademyCampaignWorker.loadWorkerGeneration(generation, AcademyKnowledge.stockPin(stock, true), false);
		final var frozen = AcademyPreFit085.read(bank, knowledge, pin);
		final var text = java.nio.file.Files.readString(bank.resolve(pin + ".pass.tsv"));
		final var pass = AcademyGroupPass072.parse(text, index, AcademyKnowledge.enginePin());
		AcademyProgram070.verifyGroupPass(program, pass);
		final var recipes = new java.util.HashMap<String, AcademyCampaign.Recipe>();
		final var drivers = new java.util.HashMap<String, String>();
		final var shards = new java.util.TreeSet<>(List.of(0, 136, 137, 151, 158));
		shards.addAll(pass.shards().keySet());
		for (int shard : shards)
		{
			final var slice = catalogue.slice(shard);
			recipes.putAll(slice.target().fixtures());
			for (String id : slice.target().drivers())
			{
				if (id.startsWith("n-1_") && id.contains("@o11^")) { drivers.put(AcademyObjectivePlan.decode(id).fixturePin(), id); }
			}
		}
		int checks = 0;
		for (String row : text.lines().skip(1).toList())
		{
			final String[] f = row.split("\t"), parts = f[3].split("\\|");
			final var target = AcademyObjectivePlan.decode(f[2]);
			if (!pass.permits(Integer.parseInt(f[0]), f[2])) { throw new AssertionError("Wrong shard"); }
			for (int i = 1; i < parts.length; i += 4)
			{
				final String feature = parts[0] + "!" + (i == 1 ? AcademyHitFamilyFit072.COMPONENT : AcademyHitFamilyFit072.CRITICAL);
				final var proposal = frozen.get(AcademyAdaptivePlanner.discoveredComponent(target, feature));
				if (checks == 0) { checkFallback(target, recipes.get(target.fixturePin()), knowledge, frozen, proposal); }
				final var source = AcademyObjectivePlan.decode(drivers.get(parts[i]));
				for (var objective : List.of(source, target))
				{
					final var recipe = recipes.get(objective.fixturePin());
					if (!objective.matchesFixture(recipe) || !AcademyBasicAttackModel.directDriver(objective)
						|| !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe))) { throw new AssertionError("Fixture drift"); }
					try (var scene = org.l2jmobius.gameserver.phantoms.player.AcademyActors.open(recipe, 0, objective.distance(),
						objective.weaponFamily(), recipe.setup().encounter(), true, null, false, null))
					{
						final var actor = scene.left().getFirst();
						final var npc = scene.monsters().getFirst();
						final String context = AcademyTactics.componentKey(actor, npc, null);
						final double crit = AcademyBasicAttackModel.criticalRolls(
							org.l2jmobius.gameserver.model.stats.Formulas.physicalCriticalRate(actor, npc)) / 1000d;
						for (boolean night : List.of(false, true))
						{
							final double law = i == 1 ? (org.l2jmobius.gameserver.model.stats.Formulas.physicalHitChance(actor, npc, night) + 1) / 1000d : crit;
							if (AcademyBasicAttackModel.route(actor.getAttackType()) != AcademyBasicAttackModel.Route.SINGLE
								|| !(objective == source ? proposal.donor().feature() : feature).startsWith(context + "!")
								|| law != Double.parseDouble(parts[i + 3])) { throw new AssertionError("Stock probability or actor drift " + f[2]); }
						}
					}
					org.l2jmobius.gameserver.phantoms.player.AcademyActors.requireIdle(idle);
				}
				checks++;
			}
		}
		if (checks != (joint ? 23 : 19) || frozen.size() != checks || pass.targets().size() != 16) { throw new AssertionError("Missing proposals"); }
		final var driver = AcademyObjectivePlan.decode(drivers.get("584f1c9e1bf19f8f27d94438d79bdbafb6d26656d392d010870c9fde0b8e37f3"));
		final var src = recipes.get(driver.fixturePin());
		final var families = new AcademyFamilyTransfer071(knowledge, AcademyFamilyTransfer071::stock);
		for (int npc : List.of(20440, 20120))
		{
			final var setup = new AcademyScenarioSpec(src.setup().left(), List.of(), List.of(new AcademyScenarioSpec.Npc(npc, AcademyFamilyTransfer071.stock(npc).level())));
			final var recipe = new AcademyCampaign.Recipe(src.arena(), src.leftClasses(), src.rightClasses(), src.level(),
				src.npcCount(), src.seed(), src.loadout(), src.durationSeconds(), false, src.fixtureSeed(), setup);
			final var objective = AcademyObjectivePlan.decode(driver.id().replace(driver.fixturePin(), AcademyCampaignPlan.Job.fixturePin(recipe)));
			final var offers = AcademyPreFit085.amounts(objective, recipe, knowledge, families);
			if (npc == 20440 ? offers.size() != 1 || offers.values().iterator().next().donor().change() != -90 : !offers.isEmpty())
			{ throw new AssertionError("Wrong transfer between stock profiles"); }
		}
		org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture.requireDatabaseFree();
		System.out.println("PREFIT_CHECK_OK targets=16 rolls=" + checks + " skill=20440 rejected=20120");
	}

	private static void checkFallback(AcademyObjectivePlan.Objective parent, AcademyCampaign.Recipe recipe, AcademyKnowledge knowledge,
		Map<String, AcademyPreFit085.Proposal> frozen, AcademyPreFit085.Proposal proposal) throws Exception
	{
		final String child = AcademyAdaptivePlanner.discoveredComponent(parent, proposal.target());
		final var limits = new AcademyCampaignPlan.Limits(256, 1, 60, 7200, 256, 2048, 1, 85001,
			List.of("coliseum", "arena"), List.of(recipe.loadout()), List.of(child), true, true, true);
		final var fixtures = Map.of(parent.fixturePin(), recipe);
		final var planner = new AcademyAdaptivePlanner(limits, List.of(child), knowledge, Set.of(), fixtures);
		final String scope = PhantomCombatScenarioGenerator.digest("PREFIT_CHECK");
		planner.restore(Map.of(), scope, scope + ".academy");
		planner.bindPreFit(frozen);
		final var seeds = new java.util.HashSet<Long>();
		for (int i = 0; i < 48; i++)
		{
			final var job = planner.next(i, 1).getFirst();
			if (job.phase() != AcademyObjectivePlan.Phase.QUALIFICATION || !seeds.add(job.recipe().seed()))
			{ throw new AssertionError("Pre-FIT must begin with independent qualification"); }
			planner.accept(job, new AcademyCampaign.Result("UNSUPPORTED_NO_TARGET", List.of(), 0, 0, 0));
		}
		final var next = planner.next(48, 1).getFirst();
		if (next.phase() != AcademyObjectivePlan.Phase.FIT || !seeds.add(next.recipe().seed()) || !planner.verifiedTransfers().isEmpty()
			|| !planner.rows(0).isEmpty()) { throw new AssertionError("Failed donor must train locally without credit"); }
		final var reopened = new AcademyAdaptivePlanner(limits, List.of(child), knowledge, Set.of(), fixtures);
		reopened.restore(planner.checkpoint(), scope, scope + ".academy");
		reopened.bindPreFit(frozen);
		if (!next.encode().equals(reopened.next(48, 1).getFirst().encode())) { throw new AssertionError("Repeated donor after resume"); }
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
