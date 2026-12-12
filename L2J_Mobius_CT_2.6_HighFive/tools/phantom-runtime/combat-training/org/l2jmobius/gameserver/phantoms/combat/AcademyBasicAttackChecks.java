package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.AcademyBasicAuditBoundaryProbe;
import org.l2jmobius.gameserver.model.actor.AcademyBasicAuditBoundaryProbe.Perturbation;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Tests the native RNG/calculation on unpublished stock actors. It does not submit attack jobs or write receipts. */
public final class AcademyBasicAttackChecks
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final boolean pvpOnly = args.length == 4 && args[3].equals("--pvp");
		final boolean poolsOnly = args.length == 4 && args[3].equals("--pools");
		final boolean firstImpact = args.length == 4 && args[3].equals("--first-impact");
		final boolean fixedSwing = args.length == 4 && args[3].equals("--fixed-swing");
		final boolean projectileReplay = args.length == 5 && args[3].equals("--projectile-replay");
		final boolean nativeLaunch = args.length == 9 && args[3].equals("--stock-launch");
		final boolean openingSwing = args.length >= 9 && args.length <= 24 && args[3].equals("--opening-swing");
		final boolean auditContract = args.length == 7 && args[3].equals("--audit-contract");
		final boolean auditBoundary = args.length == 9 && args[3].equals("--audit-boundary");
		if ((!pvpOnly && !poolsOnly && !firstImpact && !fixedSwing && !projectileReplay && !nativeLaunch && !openingSwing
			&& !auditContract && !auditBoundary && args.length != 3)
			|| !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyBasicAttackChecks <owned run> <engine SHA> <stock SHA> "
			+ "[--pvp | --pools | --first-impact | --fixed-swing | --projectile-replay <course069> "
			+ "| --stock-launch <programme> <index> <geo> <bare ID> <crossbow ID> "
			+ "| --opening-swing <programme> <index> <geo SHA> <output name> <IDs...> "
			+ "| --audit-contract <receipt stem> <manifest SHA> <receipt SHA> "
			+ "| --audit-boundary <programme> <index> <geo SHA> <output name> <PvP dual ID>]"); }
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		if (!stock.startsWith(root) || stock.equals(root) || !AcademyKnowledge.enginePin().equals(args[1])
			|| !AcademyKnowledge.stockPin(stock, true).equals(args[2])) { throw new IOException("ACADEMY_BASIC_STOCK_PIN"); }
		if (firstImpact)
		{
			firstImpactBounds();
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (nativeLaunch)
		{
			checkStockLaunch(root, stock, Path.of(args[4]), args[5], Path.of(args[6]), Set.of(args[7], args[8]));
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (openingSwing)
		{
			checkOpeningSwings(root, stock, args);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (auditBoundary)
		{
			checkAuditBoundary(root, stock, args);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		AcademyCampaign.loadCatalogueStock(stock, true);
		if (projectileReplay)
		{
			checkProjectileReplay(stock, AcademyCampaign.plain(Path.of(args[4])));
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		final var sword = PhantomCombatStockLoadout.describe((Weapon) ItemData.getInstance().getTemplate(1), 0);
		if (auditContract)
		{
			checkBasicAudit(args, sword);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (fixedSwing)
		{
			checkFixedSwing(sword);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (poolsOnly)
		{
			poolParity(sword);
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (pvpOnly)
		{
			final int branches = shieldedPvp(sword);
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.printf("ACADEMY_072_BASIC_PVP_PARITY fixtures=1 nativeDamageCalls=%d shieldBranches=%d%n", branches * 128, branches);
			return;
		}
		final var bow = PhantomCombatStockLoadout.variants(0).stream()
			.filter(variant -> variant.family() == WeaponType.BOW && variant.modeled()).findFirst().orElseThrow();
		final int arrow = java.util.Arrays.stream(ItemData.getInstance().getAllItems()).filter(java.util.Objects::nonNull)
			.filter(item -> item.getItemType() == EtcItemType.ARROW && item.getCrystalTypePlus() == bow.weapon().getCrystalTypePlus())
			.mapToInt(item -> item.getId()).min().orElseThrow();

		final double uncharged = weapon(sword, 4, 20, 8, 0, false, false);
		final double charged = weapon(sword, 4, 20, 8, 0, true, false);
		final double novice = weapon(sword, 0, 8, 8, 0, false, true);
		final double bowNear = weapon(bow, 4, 20, 120, arrow, false, false);
		final double bowFar = weapon(bow, 4, 20, 420, arrow, false, false);
		require(charged > uncharged && novice != uncharged
			&& (!PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE || bowNear < bowFar), "charges, stock level and bow distance");
		final int pvp = shieldedPvp(sword);
		require(AcademyBasicAttackModel.route(WeaponType.POLE) == AcademyBasicAttackModel.Route.NATIVE_ONLY, "multi-target scope");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf("ACADEMY_072_BASIC_PARITY fixtures=6 nativeDamageCalls=%d pvpShieldBranches=%d stockInputs=true privatePublication=false%n",
			1280 + pvp * 128, pvp);
	}

	private static void checkAuditBoundary(Path root, Path stock, String[] args) throws Exception
	{
		final Path geo = AcademyCampaign.plain(root.resolve("geo"));
		require(Boolean.getBoolean("phantom.academy.basicAudit") && AcademyOrdinaryGeometry.fingerprint(geo).equals(args[6])
			&& args[7].matches("[a-z0-9-]{1,32}"), "pinned native audit boundary");
		final Path output = root.resolve(args[7] + ".tsv");
		require(!Files.exists(output), "exclusive diagnostic output");
		final var recipes = new TreeMap<String, AcademyCampaign.Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(AcademyCampaign.plain(Path.of(args[4])), o -> args[8].equals(o.id()),
			(o, recipe) -> { if (recipe != null) { recipes.put(o.id(), recipe); } });
		require(accepted.index().equals(args[5]) && recipes.keySet().equals(Set.of(args[8])), "pinned single QA fixture");
		final var recipe = recipes.get(args[8]);
		final var driver = AcademyObjectivePlan.decode(args[8]);
		require(AcademyBasicAttackModel.directDriver(driver) && driver.domain() == 'p' && driver.blindFixturePin().isEmpty()
			&& !recipe.holdout() && driver.matchesFixture(recipe) && recipe.setup().left().size() == 1
			&& recipe.setup().right().size() == 1 && recipe.setup().npcs().isEmpty(), "ordinary private PvP pair");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var idle = AcademyActors.idleBaseline();
		final var rows = new java.util.ArrayList<String>();
		long timing = 0;
		int attempts = 0;
		for (Perturbation variation : Perturbation.values())
		{
			try (var scene = AcademyActors.open(recipe, 0, driver.distance(), driver.weaponFamily(), driver.encounter(), false, null, false, null))
			{
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final var actor = scene.left().getFirst();
				final var target = scene.right().getFirst();
				target.setCurrentCp(10.25);
				target.getStatus().stopHpMpRegeneration();
				final boolean shot = actor.isChargedShot(ShotType.SOULSHOTS);
				final boolean night = GameTimeTaskManager.getInstance().isNight();
				final var forecast = AcademyMechanisticModel.basic(actor, target, night).orElseThrow();
				require(forecast.route() == AcademyBasicAttackModel.Route.DUAL, "dual native callbacks");
				final var observed = AcademyBasicAuditBoundaryProbe.dual(actor, target, variation);
				final var trace = AcademyBasicAudit072.read(observed.metrics());
				final var differences = AcademyBasicAudit072.compare(trace, forecast, shot, true);
				final var expected = switch (variation)
				{
					case NONE -> Set.of();
					case INVULNERABLE -> Set.of(AcademyBasicAudit072.Difference.POOL_WRITE);
					case CP_BETWEEN_PARTS -> Set.of(AcademyBasicAudit072.Difference.POOL_DRIFT);
				};
				require(differences.equals(expected), "conditional native classification " + variation + " yielded " + differences);
				require(trace.parts().size() == 2 && trace.parts().stream().allMatch(part -> part.admitted() && part.hit() && part.raw() > 0)
					&& Math.abs(trace.parts().stream().mapToDouble(AcademyBasicAudit072.Part::hpWritten).sum() - observed.settlement().hp()) < 1e-9
					&& Math.abs(trace.parts().stream().mapToDouble(AcademyBasicAudit072.Part::cpWritten).sum() - observed.settlement().cp()) < 1e-9,
					"recorded parts reconcile to stock settlement");
				rows.add(String.join("\t", "verdict", variation.name(), differences.isEmpty() ? "CONDITIONAL_MATCH" : differences.iterator().next().name()));
				rows.add(String.join("\t", "rollAttempts", variation.name(), Integer.toString(observed.rollAttempts())));
				rows.add(String.join("\t", "forecast", variation.name(), Double.toString(forecast.hitChance()), Double.toString(forecast.criticalChance()),
					Boolean.toString(shot), observed.settlement().outcome().name()));
				final var metrics = new TreeMap<>(observed.metrics());
				for (var row : metrics.entrySet()) { rows.add(String.join("\t", "metric", variation.name(), row.getKey(), row.getValue().toString())); }
				attempts += observed.rollAttempts();
				if (variation == Perturbation.NONE)
				{
					final long start = System.nanoTime();
					int differencesFound = 0;
					for (int i = 0; i < 8192; i++) { differencesFound += AcademyBasicAudit072.compare(trace, forecast, shot, true).size(); }
					timing = System.nanoTime() - start;
					require(differencesFound == 0, "repeatable cached evaluation");
				}
			}
			AcademyActors.requireIdle(idle);
		}
		Files.writeString(output, "ACADEMY_STOCK_AUDIT_BOUNDARY/1\n" + String.join("\t", "pins", args[5], args[1], args[2],
			AcademyCampaign.trainerPin(), args[6], args[8]) + "\n" + String.join("\n", rows) + "\n", StandardOpenOption.CREATE_NEW);
		System.out.printf("ACADEMY_BASIC_AUDIT_BOUNDARY modes=3 nativeCallbacks=6 nativeAttackJobs=0 rollAttempts=%d "
			+ "comparisons=8192 wallNs=%d verifiedRows=0%n", attempts, timing);
	}

	private static void checkBasicAudit(String[] args, PhantomCombatStockLoadout.Variant sword) throws Exception
	{
		final String request = read(AcademyCampaign.plain(Path.of(args[4] + ".request")), Job.REQUEST_LIMIT);
		final var lines = request.lines().toList();
		require(lines.size() == 2 && lines.getFirst().equals(args[5]), "pinned historical request");
		final var job = Job.decode(lines.getLast());
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		require(AcademyBasicAudit072.eligible(job, objective), "read only independent non-holdout FIT");
		final String receipt = read(AcademyCampaign.plain(Path.of(args[4] + ".tsv")), AcademyCampaign.RESULT_LIMIT);
		require(receipt.startsWith(request) && PhantomCombatScenarioGenerator.digest(receipt).equals(args[6]), "pinned historical FIT receipt");
		final var old = AcademyCampaignWorker.decode(receipt, args[5], job);
		require(old.metrics().keySet().stream().noneMatch(k -> k.startsWith("basicAudit")), "old receipt without diagnostic data");

		final var fixture = StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0, (actor, target) ->
		{
			final var condition = HitConditionBonusData.getInstance().sampleCondition(actor, target);
			final int accuracy = actor.getAccuracy(), evasion = target.getEvasionRate(actor);
			final int threshold = Formulas.physicalHitChance(accuracy - evasion, condition.bonus());
			require(threshold == Formulas.physicalHitChance(actor, target), "native conditional threshold on fixed actors");
			final var metrics = new TreeMap<String, Double>();
			metrics.putAll(Map.of("basicAuditVersion", 1d, "basicAuditParts", 2d, "basicAuditLaunchHp", 100d, "basicAuditLaunchCp", 10d));
			for (int part = 1; part <= 2; part++)
			{
				final String key = "basicAuditP" + part;
				metrics.put(key + "Accuracy", (double) accuracy);
				metrics.put(key + "Evasion", (double) evasion);
				metrics.put(key + "Height", (double) Math.abs((long) condition.heightDifference()));
				metrics.put(key + "Below", condition.heightDifference() < 0 ? 1d : 0d);
				metrics.put(key + "Night", condition.night() ? 1d : 0d);
				metrics.put(key + "Side", (double) condition.side().ordinal());
				metrics.put(key + "Bonus", condition.bonus());
				metrics.put(key + "HitThreshold", (double) threshold);
				metrics.put(key + "HitRoll", part == 1 ? 0d : 999d);
				metrics.put(key + "FinishOrder", 3d - part);
				metrics.put(key + "HpBefore", 100d);
				metrics.put(key + "CpBefore", 10d);
				metrics.put(key + "HpAfter", part == 1 ? 95d : 100d);
				metrics.put(key + "CpAfter", part == 1 ? 0d : 10d);
			}
			metrics.putAll(Map.of("basicAuditP1CritSuccesses", 12d, "basicAuditP1CritRoll", 4d, "basicAuditP1Raw", 15d,
				"basicAuditP1Shield", 0d, "basicAuditP1Shot", 0d, "basicAuditP1Outcome", 1d, "basicAuditP1HpWritten", 5d,
				"basicAuditP1CpWritten", 10d, "basicAuditP1Submitted", 15d));
			return metrics;
		});
		final var trace = AcademyBasicAudit072.read(fixture);
		require(trace.parts().getFirst().order() == 2 && trace.parts().getFirst().critical() && trace.parts().getFirst().hpWritten() == 5
			&& !trace.parts().getLast().admitted() && trace.parts().stream().allMatch(AcademyBasicAudit072::stockConditionMatches),
			"reversed callback order, cancelled second part and stock geometry");
		final var metrics = new TreeMap<>(old.metrics());
		metrics.putAll(fixture);
		final var contract = new AcademyCampaign.Result(old.outcome(), old.actions(), old.leftSurvivors(), old.rightSurvivors(),
			old.elapsedMillis(), metrics, old.opening(), old.atoms(), old.recipients());
		final var roundTrip = AcademyCampaignWorker.decode(AcademyCampaignWorker.encode(args[5], job, contract), args[5], job);
		require(roundTrip.metrics().equals(metrics) && AcademyAdaptivePlanner.componentValues(objective, roundTrip)
			.equals(AcademyAdaptivePlanner.componentValues(objective, old)), "no learned product from the diagnostic fixture");
		for (Phase phase : List.of(Phase.QUALIFICATION, Phase.BLIND_EFFECT))
		{
			final var wrongStage = new Job(job.index(), job.stratum(), job.round(), false, job.recipe(), phase, job.objectiveId());
			try { AcademyBasicAudit072.validate(wrongStage, contract); throw new AssertionError("non-FIT audit accepted"); }
			catch (IOException expected) { require(expected.getMessage().contains("FIT only"), "wrong-stage refusal"); }
		}
		fixture.put("basicAuditP2FinishOrder", 2d);
		try { AcademyBasicAudit072.read(fixture); throw new AssertionError("duplicate part order accepted"); }
		catch (IOException expected) { require(expected.getMessage().contains("completion order"), "ambiguous-order refusal"); }
		System.out.println("ACADEMY_BASIC_AUDIT nativeGeometry=1 historicalFIT=1 contractParts=2 phaseRefusals=2 orderRefusals=1 nativeAttackJobs=0");
	}

	private static void firstImpactBounds()
	{
		final var normal = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_FAILED, false, .75, 6, 14,
			new AcademyBasicAttackModel.Range(10, 10));
		final var critical = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_FAILED, true, .25, 18, 18,
			new AcademyBasicAttackModel.Range(18, 18));
		for (var route : List.of(AcademyBasicAttackModel.Route.SINGLE, AcademyBasicAttackModel.Route.DUAL, AcademyBasicAttackModel.Route.RANGED))
		{
			final var forecast = firstImpactFixture(route, normal, critical);
			final var covered = AcademyBasicAttackModel.firstImpact(forecast, 8, 4, true).orElseThrow();
			require(covered.expectedRemainingHp().equals(new AcademyBasicAttackModel.Range(4, 6.25))
				&& covered.expectedRemainingCp().equals(new AcademyBasicAttackModel.Range(2, 2))
				&& covered.hpDepletionProbability().equals(new AcademyBasicAttackModel.Range(.125, .5)), "CP, miss and clipping across branches");
			final var bypass = AcademyBasicAttackModel.firstImpact(forecast, 6, 40, false).orElseThrow();
			require(bypass.expectedRemainingHp().equals(new AcademyBasicAttackModel.Range(3, 3))
				&& bypass.expectedRemainingCp().equals(new AcademyBasicAttackModel.Range(40, 40))
				&& bypass.hpDepletionProbability().equals(new AcademyBasicAttackModel.Range(.5, .5)), "bypass and exact depletion");
			final var safe = AcademyBasicAttackModel.firstImpact(forecast, 1, 19, true).orElseThrow();
			require(safe.hpDepletionProbability().equals(new AcademyBasicAttackModel.Range(0, 0))
				&& safe.expectedRemainingHp().equals(new AcademyBasicAttackModel.Range(1, 1))
				&& AcademyBasicAttackModel.firstImpact(forecast, 0, 19, true).isEmpty(), "CP buffer and invalid HP");
		}
		final var benchmark = firstImpactFixture(AcademyBasicAttackModel.Route.SINGLE, normal, critical);
		final long start = System.nanoTime();
		double checksum = 0;
		for (int i = 0; i < 16384; i++)
		{ checksum += AcademyBasicAttackModel.firstImpact(benchmark, 1 + i % 41, i % 17, i % 2 == 0).orElseThrow().expectedRemainingHp().lower(); }
		require(checksum > 0, "benchmark output consumed");
		System.out.printf(Locale.ROOT, "ACADEMY_072_BASIC_FIRST_IMPACT routes=3 evaluations=16384 wallNs=%d checksum=%.4f source=FIXTURE_ONLY%n",
			System.nanoTime() - start, checksum);
	}

	private static AcademyBasicAttackModel.Forecast firstImpactFixture(AcademyBasicAttackModel.Route route,
		AcademyBasicAttackModel.Branch normal, AcademyBasicAttackModel.Branch critical)
	{
		return new AcademyBasicAttackModel.Forecast(route, .5, .25, 400, 450,
			new AcademyBasicAttackModel.Cost(0, 0, 0, 0, true), List.of(normal, critical), new AcademyBasicAttackModel.Range(6, 6));
	}

	private static void checkFixedSwing(PhantomCombatStockLoadout.Variant sword) throws Exception
	{
		final var contact = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_PERFECT_BLOCK, false, .75, 0, 0,
			new AcademyBasicAttackModel.Range(0, 0));
		final var normal = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_FAILED, false, .75, 6, 14,
			new AcademyBasicAttackModel.Range(10, 10));
		final var critical = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_FAILED, true, .25, 18, 18,
			new AcademyBasicAttackModel.Range(18, 18));
		final var pools = new AcademyBasicAttackModel.FixedPools(8, 4, true);
		final var dual = firstImpactFixture(AcademyBasicAttackModel.Route.DUAL, normal, critical);
		final var joint = AcademyBasicAttackModel.fixedSwing(dual, pools).orElseThrow();
		require(joint.expectedRemainingHp().equals(new AcademyBasicAttackModel.Range(2, 4.25))
			&& joint.expectedRemainingCp().equals(new AcademyBasicAttackModel.Range(1, 1))
			&& joint.hpLossProbability().equals(new AcademyBasicAttackModel.Range(.75, .75))
			&& joint.cpLossProbability().equals(new AcademyBasicAttackModel.Range(.75, .75))
			&& joint.hpDepletionProbability().equals(new AcademyBasicAttackModel.Range(.375, .75))
			&& joint.contactProbability().equals(new AcademyBasicAttackModel.Range(0, 0))
			&& joint.missProbability() == .25, "joint roll, CP saturation and stop after depletion");
		final var mixed = firstImpactFixture(AcademyBasicAttackModel.Route.DUAL, contact, critical);
		final var missOrContact = AcademyBasicAttackModel.fixedSwing(mixed, pools).orElseThrow();
		require(missOrContact.contactProbability().equals(new AcademyBasicAttackModel.Range(33d / 64, 33d / 64))
			&& missOrContact.missProbability() == .25, "a landed zero is CONTACT while two misses are MISS");

		final var mass = new TreeMap<>(Map.of(0, 1, 6, 3));
		final var law = new AcademyBasicAttackModel.DamageLaw(mass, 4);
		final var conditional = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_PERFECT_BLOCK, false, .75, 0, 6,
			new AcademyBasicAttackModel.Range(4.5, 4.5), law);
		final var split = firstImpactFixture(AcademyBasicAttackModel.Route.DUAL, conditional, critical);
		final var refined = AcademyBasicAttackModel.fixedSwing(split, pools).orElseThrow();
		require(refined.hpLossProbability().equals(new AcademyBasicAttackModel.Range(663d / 1024, 663d / 1024))
			&& refined.contactProbability().equals(new AcademyBasicAttackModel.Range(105d / 1024, 105d / 1024)),
			"check launch mass applied to both branches of the swing");
		for (var route : List.of(AcademyBasicAttackModel.Route.SINGLE, AcademyBasicAttackModel.Route.RANGED))
		{
			final var single = firstImpactFixture(route, normal, critical);
			final var expected = AcademyBasicAttackModel.firstImpact(single, pools.hp(), pools.cp(), pools.cpEligible()).orElseThrow();
			final var actual = AcademyBasicAttackModel.fixedSwing(single, pools).orElseThrow();
			require(actual.expectedRemainingHp().equals(expected.expectedRemainingHp())
				&& actual.expectedRemainingCp().equals(expected.expectedRemainingCp())
				&& actual.hpDepletionProbability().equals(expected.hpDepletionProbability())
				&& actual.missProbability() == .5, "legacy one-part results");
		}
		require(AcademyBasicAttackModel.fixedSwing(firstImpactFixture(AcademyBasicAttackModel.Route.NATIVE_ONLY, normal, critical), pools).isEmpty()
			&& AcademyBasicAttackModel.fixedSwing(dual, new AcademyBasicAttackModel.FixedPools(0, 4, true)).isEmpty(), "invalid initial state");

		StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0, (player, monster) ->
			StockCombatTrainingCapture.auditBook058(4, 20, attacker ->
			{
				checkNativePoolPair(player, attacker, 7, true);
				checkNativePoolPair(player, attacker, 4, true);
				checkNativePoolPair(player, monster, 7, false);
				checkNativePoolPair(monster, player, 7, false);
				player.setInvul(true);
				final double hp = player.getCurrentHp(), cp = player.getCurrentCp();
				player.reduceCurrentHp(7, attacker, null);
				player.reduceCurrentHp(7, attacker, null);
				require(player.getCurrentHp() == hp && player.getCurrentCp() == cp, "invulnerability counterexample to fixed pool admission");
				return null;
			}));

		final int evaluations = 16_384;
		double checksum = 0;
		final long start = System.nanoTime();
		for (int i = 0; i < evaluations; i++)
		{
			final var input = new AcademyBasicAttackModel.FixedPools(1 + i % 41, i % 17, i % 2 == 0);
			checksum += AcademyBasicAttackModel.fixedSwing(dual, input).orElseThrow().expectedRemainingHp().lower();
		}
		require(checksum > 0, "joint model benchmark output consumed");
		System.out.printf(Locale.ROOT, "ACADEMY_FIXED_SWING schema=%s nativePoolPairs=4 nativeRefusals=1 nativeAttackJobs=0 "
			+ "evaluations=%d wallNs=%d checksum=%.4f%n", AcademyBasicAttackModel.FIXED_SWING_SCHEMA, evaluations,
			System.nanoTime() - start, checksum);
	}

	private static void checkNativePoolPair(Creature target, Creature source, int damage, boolean cpEligible)
	{
		if (target instanceof Player player) { player.setCurrentCp(9.75); }
		final var state = new AcademyBasicAttackModel.FixedPools(target.getCurrentHp(), target.getCurrentCp(), cpEligible);
		require(state.hp() > 2 * damage && (!(target instanceof Player) || state.cp() == 9.75), "stock parity pools");
		final var amount = new AcademyBasicAttackModel.Range(damage, damage);
		final var landed = new AcademyBasicAttackModel.Branch(Formulas.SHIELD_DEFENSE_FAILED, false, 1, damage, damage, amount);
		final var launch = new AcademyBasicAttackModel.Forecast(AcademyBasicAttackModel.Route.DUAL, 1, 0, 400, 400,
			new AcademyBasicAttackModel.Cost(0, 0, 0, 0, true), List.of(landed), new AcademyBasicAttackModel.Range(2 * damage, 2 * damage));
		final var forecast = AcademyBasicAttackModel.fixedSwing(launch, state).orElseThrow();
		require(target.getCurrentHp() == state.hp() && target.getCurrentCp() == state.cp(), "pure model");
		target.reduceCurrentHp(damage, source, null);
		target.reduceCurrentHp(damage, source, null);
		final var nativeHp = new AcademyBasicAttackModel.Range(target.getCurrentHp(), target.getCurrentHp());
		final var nativeCp = new AcademyBasicAttackModel.Range(target.getCurrentCp(), target.getCurrentCp());
		require(forecast.expectedRemainingHp().equals(nativeHp) && forecast.expectedRemainingCp().equals(nativeCp)
			&& forecast.hpLossProbability().lower() == (nativeHp.lower() < state.hp() ? 1 : 0)
			&& forecast.cpLossProbability().lower() == (nativeCp.lower() < state.cp() ? 1 : 0), "native two-part HP/CP");
	}

	private static void checkOpeningSwings(Path root, Path stock, String[] args) throws Exception
	{
		final Path geo = AcademyCampaign.plain(root.resolve("geo"));
		require(AcademyOrdinaryGeometry.fingerprint(geo).equals(args[6]) && args[7].matches("[a-z0-9-]{1,32}"), "pinned swing probe inputs");
		final Path output = root.resolve(args[7] + ".tsv");
		require(!Files.exists(output), "exclusive swing probe filename");
		final var ids = Set.of(Arrays.copyOfRange(args, 8, args.length));
		final var fixtures = new TreeMap<String, AcademyCampaign.Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(AcademyCampaign.plain(Path.of(args[4])), o -> ids.contains(o.id()),
			(o, recipe) -> { if (recipe != null) { fixtures.put(o.id(), recipe); } });
		require(accepted.index().equals(args[5]) && fixtures.keySet().equals(ids), "pinned swing recipes");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final var data = new java.util.ArrayList<String>();
		int branches = 0;
		for (var entry : fixtures.entrySet())
		{
			final var driver = AcademyObjectivePlan.decode(entry.getKey());
			final var recipe = entry.getValue();
			final var setup = recipe.setup();
			require(AcademyBasicAttackModel.directDriver(driver) && driver.blindFixturePin().isEmpty() && !recipe.holdout() && driver.matchesFixture(recipe)
				&& (driver.domain() == 'o' || driver.domain() == 'p') && setup != null
				&& setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), "ordinary", setup.statuses())),
				"ordinary non-holdout swing recipe");
			try (var scene = AcademyActors.open(recipe, 0, driver.distance(), driver.weaponFamily(), driver.encounter(), false, null, false, null))
			{
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final var actor = scene.left().getFirst();
				final Creature target = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
				for (boolean night : List.of(false, true))
				{
					branches += ConditionGameTime.withStockCaptureNight(night,
						() -> sampleOpeningSwing(data, driver, actor, target, night));
				}
			}
			AcademyActors.requireIdle(world);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		try (var out = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			out.write(String.join("\t", AcademyBasicAttackModel.FIXED_SWING_SCHEMA, args[5], args[1], args[2], AcademyCampaign.trainerPin(), args[6]));
			out.newLine();
			out.write("driver\tlight\tequipment\troute\tsoulshot\thp\tcp\tpartDamageSample\thpLossProbability\tcpLossProbability"
				+ "\tcontactProbability\tmissProbability\texpectedHp\texpectedCp\tstatus\texactBranches\trawMean"
				+ "\tlegacyHpLossProbability\tlegacyCpLossProbability\tlegacyContactProbability\tlegacyExpectedHp\tlegacyExpectedCp");
			out.newLine();
			for (String line : data) { out.write(line); out.newLine(); }
		}
		System.out.printf("ACADEMY_OPENING_FIXED_SWING scenes=%d projections=%d nativeDamageCalls=%d nativeAttackJobs=0 verifiedClosures=0%n",
			fixtures.size(), data.size(), branches * 128);
	}

	private static int sampleOpeningSwing(List<String> rows, AcademyObjectivePlan.Objective driver, Player actor, Creature target, boolean night)
	{
		final var pools = new AcademyBasicAttackModel.FixedPools(target.getCurrentHp(), target.getCurrentCp(), target instanceof Player);
		final String paperdoll = AcademyMechanics.equipmentFingerprint(actor);
		final boolean charged = actor.isChargedShot(ShotType.SOULSHOTS);
		final var forecast = AcademyMechanisticModel.basic(actor, target, night);
		final var swing = forecast.flatMap(value -> AcademyBasicAttackModel.fixedSwing(value, pools));
		final String inputs = String.join("\t", driver.id(), night ? "NIGHT" : "DAY", paperdoll,
			forecast.map(value -> value.route().name()).orElse("-"), Boolean.toString(charged), Double.toString(pools.hp()), Double.toString(pools.cp()));
		if (swing.isEmpty())
		{
			rows.add(inputs + "\t-\t-\t-\t-\t-\t-\t-\tUNRESOLVED\t0\t-\t-\t-\t-\t-\t-");
			return 0;
		}
		final var launch = forecast.orElseThrow();
		final var oldLaunch = AcademyBasicAttackModel.launch(actor, target, charged, night, false).orElseThrow();
		require(oldLaunch.route() == launch.route() && oldLaunch.hitChance() == launch.hitChance()
			&& oldLaunch.criticalChance() == launch.criticalChance(), "matching frozen launch for interval comparison");
		final var old = AcademyBasicAttackModel.fixedSwing(oldLaunch, pools).orElseThrow();
		final var sample = checkBranches(actor, target, charged, launch);
		final var result = swing.orElseThrow();
		require(target.getCurrentHp() == pools.hp() && target.getCurrentCp() == pools.cp()
			&& paperdoll.equals(AcademyMechanics.equipmentFingerprint(actor)), "projection must leave native state untouched");
		rows.add(String.join("\t", inputs, range(sample), range(result.hpLossProbability()), range(result.cpLossProbability()),
			range(result.contactProbability()), Double.toString(result.missProbability()), range(result.expectedRemainingHp()),
			range(result.expectedRemainingCp()), "UNQUALIFIED_FIXED_POOLS",
			Long.toString(launch.hitBranches().stream().filter(b -> b.law() != null).count()), range(launch.expectedRawDamage()),
			range(old.hpLossProbability()), range(old.cpLossProbability()), range(old.contactProbability()),
			range(old.expectedRemainingHp()), range(old.expectedRemainingCp())));
		return launch.hitBranches().size();
	}

	private static String range(AcademyBasicAttackModel.Range value) { return value.lower() + ":" + value.upper(); }

	static void checkProjectileReplay(Path stock, Path course) throws Exception
	{
		final var exact = AcademyStockDebit071.auditedRules072(stock, course);
		final String manifestPin = AcademyStockDebit071.MANIFEST_069;
		final var manifest = AcademyCampaign.Manifest.parse(read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT));
		final var ledger = new CombatTrainingCourseLedger(course, manifestPin, manifest.limits().episodes(), false);
		require(ledger.active() == null && ledger.proof().equals(AcademyStockDebit071.TERMINAL_069), "accepted archive");
		final Job origin = Job.decode(ledger.closed().get(50).lines().findFirst().orElseThrow());
		final var objective = AcademyObjectivePlan.decode(origin.objectiveId());
		require(origin.phase() == AcademyObjectivePlan.Phase.FIT && !origin.recipe().holdout()
			&& objective.blindFixturePin().isEmpty() && objective.weaponFamily() == WeaponType.BOW, "target FIT only");
		AcademyAdaptivePlanner legacy = null, candidate = null;
		String component = "";
		int control = 0, modeled = 0;
		for (String frame : ledger.closed())
		{
			final String[] fields = frame.split("\n", -1);
			final Job job = Job.decode(fields[0]);
			if (job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout()
				|| !(job.objectiveId().equals(origin.objectiveId()) || job.objectiveId().equals(component)))
			{ continue; }
			final String number = String.format(Locale.ROOT, "%05d", job.index());
			final String receipt = read(course.resolve("receipts/" + number + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			final String request = read(course.resolve("receipts/" + number + ".request"), Job.REQUEST_LIMIT);
			require(fields[1].equals(PhantomCombatScenarioGenerator.digest(receipt)) && request.equals(manifestPin + "\n" + fields[0] + "\n"),
				"pinned projectile receipt");
			final var result = AcademyCampaignWorker.decode(receipt, manifestPin, job);
			final String picked = AcademyStockDebit071.projectileComponent(objective, result);
			require(!picked.isEmpty() && !exact.proof(objective, result, picked, -1d).isEmpty()
				&& exact.proof(objective, result, picked, -2d).isEmpty()
				&& exact.proof(objective, result, picked.replace("ARROW_COST_", "BOLT_COST_"), -1d).isEmpty(), "one owner debit");
			if (legacy == null)
			{
				component = origin.objectiveId() + "~" + AcademyObjectivePlan.componentSelector(picked.substring(picked.indexOf('!') + 1));
				final var limits = new AcademyCampaignPlan.Limits(80, 1, 60, 600, 64, 512, 1, 72,
					List.of("coliseum", "giran"), List.of("ordinary"), List.of(component), true, true, true);
				final var fixtures = Map.of(objective.fixturePin(), origin.recipe());
				legacy = new AcademyAdaptivePlanner(limits, List.of(component), null, Set.of(), fixtures);
				candidate = new AcademyAdaptivePlanner(limits, List.of(component), null, Set.of(), fixtures);
				candidate.bindExactDebit(exact);
				legacy.restore(Map.of(), manifestPin, AcademyContinuation.EMPTY);
				candidate.restore(Map.of(), manifestPin, AcademyContinuation.EMPTY);
			}
			final var next = legacy.next(control, 1).getFirst();
			require(next.phase() == AcademyObjectivePlan.Phase.FIT, "archive feeds only FIT");
			legacy.accept(next, result, fields[1]);
			control++;
			final var modeledWork = candidate.next(modeled, 1);
			if (!modeledWork.isEmpty())
			{
				candidate.accept(modeledWork.getFirst(), result, fields[1]);
				modeled++;
			}
		}
		require(control == 24 && modeled == 1 && !candidate.hasOpen() && candidate.witnesses().isEmpty()
			&& candidate.checkpoint().get(component).data().contains("\tSTOCK_EXACT\t"),
			"exact projectile component and unchanged evidence schema, control=" + control + ", model=" + modeled);
		require(AcademyProgram070.mergeTrial(null, component, candidate.checkpoint().get(component), Map.of(), Set.of()).exact(),
			"the sealed continuation accepts an owner projectile proof");
		System.out.printf(Locale.ROOT, "ACADEMY_072_PROJECTILE_REPLAY oldFit=%d modeledFit=%d omittedTargetReservations=%d "
			+ "verifiedRowsAdded=0 courseJobsSaved=UNKNOWN%n", control, modeled, control - modeled);
	}

	private static void checkStockLaunch(Path root, Path stock, Path programme, String index, Path geoInput, Set<String> drivers) throws Exception
	{
		final Path geo = AcademyCampaign.plain(geoInput);
		require(geo.startsWith(root) && !geo.equals(root), "owned geo");
		final var fixtures = new TreeMap<String, AcademyCampaign.Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, objective -> drivers.contains(objective.id()), (objective, recipe) ->
		{
			if (recipe != null) { fixtures.put(objective.id(), recipe); }
		});
		require(accepted.index().equals(index) && fixtures.keySet().equals(drivers), "pinned stock launch fixtures");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		for (var entry : fixtures.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			require(AcademyBasicAttackModel.directDriver(objective) && objective.blindFixturePin().isEmpty(), "untouched BLIND");
			final var recipe = Job.schedule(entry.getValue(), 18297L, 12, false, false);
			final var work = AcademyBasicAttackModel.plan(objective, recipe);
			require(work.scope() == AcademyBasicAttackModel.Scope.LAUNCH_MODEL, "launch candidate");
			try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
			{
				final var actor = scene.left().getFirst();
				final Creature target = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
				final var forecast = AcademyMechanisticModel.basic(actor, target, false).orElseThrow();
				require(actor.getAttackType() == work.family() && forecast.route() == work.route(), "native resolved weapon and route");
				checkBranches(actor, target, actor.isChargedShot(ShotType.SOULSHOTS), forecast);
				final boolean ranged = work.route() == AcademyBasicAttackModel.Route.RANGED;
				final var ammo = ranged ? PhantomDirectCombat057.ammo(actor, actor.getActiveWeaponItem(), true) : null;
				if (ranged)
				{
					require(ammo.refusal() == null && forecast.resources().ammo() == 1 && forecast.resources().affordableOnEveryRoll(),
						"admitted native bolt stack: " + ammo.refusal());
					require(!ammo.equipped() && PhantomDirectCombat057.ammo(actor, actor.getActiveWeaponItem()).refusal() != null,
						"ordinary native launcher may use an unequipped bolt; the scalar path still requires LHAND");
				}
				else { require(actor.getActiveWeaponInstance() == null && forecast.resources().ammo() == 0, "native hands without equipment"); }
				final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.Target.ENEMY, null, () -> false);
				require(result.outcome().equals("MEASURED") && result.atoms().stream().anyMatch(atom -> atom.handler().equals("BasicAttack")
					&& atom.phase().equals("TRIAL") && atom.operation().equals("HIT")), "native launch settled: " + result.outcome());
				final String component = AcademyStockDebit071.projectileComponent(objective, result);
				if (ranged)
				{
					require(component.endsWith(":BOLT_COST_" + ammo.item() + ":OWNER")
						&& actor.getInventory().getInventoryItemCount(ammo.item(), -1) == ammo.count() - 1, "one actual bolt debit");
				}
				else { require(component.isEmpty(), "bare attack has no projectile debit"); }
				System.out.printf("ACADEMY_072_STOCK_LAUNCH family=%s gear=%s route=%s nativeAmmo=%d hitProbability=%.3f%n",
					work.family(), work.equipment(), work.route(), forecast.resources().ammo(), forecast.hitChance());
			}
		}
		AcademyActors.requireIdle(world);
	}

	private static void poolParity(PhantomCombatStockLoadout.Variant sword) throws Exception
	{
		StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0, (defender, monster) ->
			StockCombatTrainingCapture.auditBook058(4, 20, attacker ->
			{
				require(defender.getMaxCp() >= 25 && defender.getMaxHp() > 25, "stock pools");
				poolWrite(defender, attacker, 2.5, true);
				poolWrite(defender, attacker, 9.75, true);
				poolWrite(defender, attacker, 14, true);
				poolWrite(defender, monster, 4.5, false);
				poolWrite(monster, defender, 3.75, false);
				defender.setCurrentCp(9.75);
				final double health = defender.getCurrentHp();
				final var bypass = AcademyMechanisticModel.damagePools(health, 9.75, 4.25, false).orElseThrow();
				defender.getStatus().reduceHp(4.25, attacker, true, false, false, true);
				require(defender.getCurrentHp() == bypass.remainingHp() && defender.getCurrentCp() == bypass.remainingCp(), "explicit CP bypass");
				defender.setInvul(true);
				final double protectedHealth = defender.getCurrentHp();
				defender.reduceCurrentHp(4.25, attacker, null);
				require(defender.getCurrentHp() == protectedHealth && defender.getCurrentCp() == 9.75, "admission counterexample");
				return null;
			}));
		final var lethal = AcademyMechanisticModel.damagePools(10.25, 2.75, 50, true).orElseThrow();
		require(lethal.remainingHp() == 0 && lethal.remainingCp() == 0, "pool saturation");
		require(AcademyMechanisticModel.damagePools(0, 5, 1, true).isEmpty()
			&& AcademyMechanisticModel.damagePools(10, 5, Double.NaN, true).isEmpty(), "outside domain");

		double checksum = 0;
		final int evaluations = 100_000;
		final long start = System.nanoTime();
		for (int n = 0; n < evaluations; n++)
		{
			final var result = AcademyMechanisticModel.damagePools(321, 107, n % 443, (n & 1) == 0).orElseThrow();
			checksum += result.remainingHp() + result.remainingCp();
		}
		System.out.printf(java.util.Locale.ROOT, "ACADEMY_072_POOL_PARITY writes=6 refused=1 evaluations=%d modelWallNs=%d checksum=%.1f%n",
			evaluations, System.nanoTime() - start, checksum);
	}

	private static void poolWrite(Creature target, Creature attacker, double damage, boolean cpEligible)
	{
		if (target instanceof Player player) { player.setCurrentCp(9.75); }
		final double beforeHp = target.getCurrentHp(), beforeCp = target.getCurrentCp();
		final var expected = AcademyMechanisticModel.damagePools(beforeHp, beforeCp, damage, cpEligible).orElseThrow();
		require(target.getCurrentHp() == beforeHp && target.getCurrentCp() == beforeCp, "forecast did not mutate target");
		target.reduceCurrentHp(damage, attacker, null);
		require(target.getCurrentHp() == expected.remainingHp() && target.getCurrentCp() == expected.remainingCp(), "native HP/CP write");
	}

	private static int shieldedPvp(PhantomCombatStockLoadout.Variant sword) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit058(4, 20, sword,
			20048, 8, 0, 0, 19, (defender, unused) -> StockCombatTrainingCapture.audit057(4, 20, sword, 20048, 8, 0, 0,
				(actor, ignored) ->
				{
					defender.setXYZ(actor.getX() + 8, actor.getY(), actor.getZ());
					defender.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(defender, actor));
					actor.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(actor, defender));
					require(Formulas.trainingShieldRate(actor, defender) > 0, "the actual shield must be in reach");
					final var forecast = AcademyBasicAttackModel.launch(actor, defender, false, false);
					if (PlayerConfig.ALT_GAME_SHIELD_BLOCKS)
					{
						require(forecast.isEmpty(), "unsupported flat shield subtraction");
						return 0;
					}
					final var value = forecast.orElseThrow();
					require(value.hitBranches().stream().anyMatch(b -> b.shield() == Formulas.SHIELD_DEFENSE_SUCCEED), "native shield branch");
					checkBranches(actor, defender, false, value);
					System.out.printf("ACADEMY_BASIC_PVP shield=19 hit=%.3f crit=%.3f expected=%.3f..%.3f branches=%d%n", value.hitChance(),
						value.criticalChance(), value.expectedRawDamage().lower(), value.expectedRawDamage().upper(), value.hitBranches().size());
					return value.hitBranches().size();
				})));
	}

	private static double weapon(PhantomCombatStockLoadout.Variant variant, int profession, int level, int distance, int arrow,
		boolean charged, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () -> StockCombatTrainingCapture.audit057(profession, level, variant,
			20048, distance, arrow, arrow > 0 ? 16 : 0, (actor, target) -> check(actor, target, charged, night)));
	}

	private static double check(Player actor, Creature target, boolean charged, boolean night)
	{
		final double health = target.getCurrentHp(), mana = actor.getCurrentMp();
		final long start = System.nanoTime();
		final var forecast = AcademyBasicAttackModel.launch(actor, target, charged, night).orElseThrow();
		final long modelNanos = System.nanoTime() - start;
		require(forecast.route() != AcademyBasicAttackModel.Route.NATIVE_ONLY && forecast.resources().affordableOnEveryRoll(), "stock resource eligibility");
		require(forecast.hitChance() == (Formulas.physicalHitChance(actor, target, night) + 1) / 1000d, "native hit threshold");
		require(Math.abs(forecast.hitBranches().stream().mapToDouble(AcademyBasicAttackModel.Branch::probability).sum() - 1) < 1e-12,
			"normalized hit branch probabilities");
		final long sampleStart = System.nanoTime();
		require(forecast.hitBranches().size() == 2, "unshielded stock normal and critical");
		final var observed = checkBranches(actor, target, charged, forecast);
		require(target.getCurrentHp() == health && actor.getCurrentMp() == mana, "calculation mutated resource pools");
		final var expected = forecast.expectedRawDamage();
		System.out.printf("ACADEMY_BASIC_COMPARE item=%d level=%d charged=%s night=%s observed=%d..%d expectation=%.3f..%.3f "
			+ "modelNs=%d nativeFormulaNs=%d attackMs=%d reuseMs=%d ammo=%d%n", actor.getActiveWeaponItem().getId(), actor.getLevel(),
			charged, night, (int) observed.lower(), (int) observed.upper(), expected.lower(), expected.upper(), modelNanos, System.nanoTime() - sampleStart,
			forecast.attackMillis(), forecast.reuseMillis(), forecast.resources().ammo());
		return (expected.lower() + expected.upper()) / 2;
	}

	private static AcademyBasicAttackModel.Range checkBranches(Player actor, Creature target, boolean charged, AcademyBasicAttackModel.Forecast forecast)
	{
		final var family = actor.getAttackType();
		final double distance = actor.calculateDistance3D(target);
		final int spreadSupport = 2 * actor.getRandomDamageSpread() + 1;
		final int expectedDraws = PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE ? spreadSupport * spreadSupport : spreadSupport;
		int minimum = Integer.MAX_VALUE, maximum = 0;
		for (var branch : forecast.hitBranches())
		{
			final var law = branch.law();
			require(law != null || !Boolean.getBoolean("phantom.academy.requireExactBasic"), "complete stock launch distribution");
			final var observations = new TreeMap<Integer, Integer>();
			for (int n = 0; n < 128; n++)
			{
				final double damage = Formulas.calcPhysDam(actor, target, null, branch.shield(), branch.critical(), charged);
				final int single = PhantomDirectCombat057.damageAfterDistance(family, PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE, damage, distance);
				final int amount = forecast.route() == AcademyBasicAttackModel.Route.DUAL ? single / 2 : single;
				require(amount >= branch.minimum() && amount <= branch.maximum(), "native amount outside supported envelope: " + amount + " " + branch);
				if (law != null)
				{
					require(law.mass().containsKey(amount), "native amount outside stock support: " + amount);
					observations.merge(amount, 1, Integer::sum);
				}
				minimum = Math.min(minimum, amount);
				maximum = Math.max(maximum, amount);
			}
			if (law != null)
			{
				require(law.rolls() == (branch.shield() == Formulas.SHIELD_DEFENSE_PERFECT_BLOCK ? 1 : expectedDraws)
					&& law.mass().values().stream().mapToInt(Integer::intValue).sum() == law.rolls(), "native roll multiplicities");
				int model = 0, nativeCount = 0;
				for (var point : law.mass().entrySet())
				{
					model += point.getValue();
					nativeCount += observations.getOrDefault(point.getKey(), 0);
					require(Math.abs((double) model / law.rolls() - nativeCount / 128d) <= .29, "native damage distribution broad parity");
				}
			}
		}
		return new AcademyBasicAttackModel.Range(minimum, maximum);
	}

	private static void require(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private AcademyBasicAttackChecks() { }
}
