package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.zone.type.ArenaZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Fixed native measurement cohort and an independent ordinary-planner consumption check. */
public final class AcademyNativeTransferCheck
{
	private static final int PER_SET = 8;
	private static final int SECONDS = 5;
	private static final String PROTOCOL = "063/NATIVE_HEAL/1;TRAIN=8:7,9;QUALIFY=8:8,10;PARTY=10+0,10+18;GOOD;COLISEUM;PATIENT_HP=10%;CAPPED=RAW_ONLY";
	private static final String COLUMNS = "phase\tindex\tarena\tcaster\tpatient\tlevel\tseed\tpreset\tgear\tinitialHpFraction\tcontext\tactualHp\tstockOpportunity"
		+ "\tmp\telapsedMs\tstockHp\tacademyHp\tstockScore\tacademyScore\tconsulted\tskill\tactorId\ttargetId\tsettlement";
	private record Drill(String arena, int caster, int patient, int level, long seed, String loadout, double hpFraction) { }
	private record Trial(AcademyActions.Receipt receipt, AcademyCampaign.Result result, String gear, double stockHp, double academyHp,
		int stockScore, int academyScore) { }

	// These recipes are fixed outside the train/qualification path, including compatible variation at the same native Heal rank.
	private static final List<Drill> BLIND = List.of(
		new Drill("giran", 25, 31, 11, 1400L, "good", .1),
		new Drill("giran", 38, 44, 12, 1401L, "good", .1),
		new Drill("giran", 25, 53, 13, 1402L, "good", .1),
		new Drill("giran", 38, 31, 13, 1403L, "good", .1),
		new Drill("giran", 25, 44, 12, 1404L, "good", .8));

	public static void main(String[] args)
	{
		int exit = 0;
		try
		{
			if (args.length < 2 || args.length > 4 || args.length == 3 && !List.of("roles", "servitor", "mechanics").contains(args[2])
				|| args.length == 4 && !args[2].equals("blind"))
			{ throw new IllegalArgumentException("Expected staged game and geodata directories, optional roles, servitor, mechanics, or blind <generation>"); }
			final Path game = AcademyCampaign.plain(Path.of(args[0])), geo = AcademyCampaign.plain(Path.of(args[1]));
			if (args.length == 3)
			{
				if (args[2].equals("mechanics")) { ownedRun(game); }
				AcademyActors.bootstrap(game, geo);
				switch (args[2])
				{
					case "roles" -> roles();
					case "servitor" -> servitor();
					case "mechanics" -> mechanics();
					default -> throw new IllegalStateException(args[2]);
				}
			}
			else if (args.length == 4) { blind(game, geo, Path.of(args[3])); }
			else { publish(game, geo); }
		}
		catch (Throwable failure) { failure.printStackTrace(); exit = 1; }
		finally
		{
			AcademyTactics.stop();
			ThreadPool.shutdown();
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		System.exit(exit);
	}

	private static Path ownedRun(Path game) throws Exception
	{
		final Path root = AcademyCampaign.owned(Path.of(System.getProperty("phantom.academy.root")));
		if (!game.startsWith(root) || !Path.of(".").toRealPath().equals(game) || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("FRESH_OWNED_WORKER_REQUIRED"); }
		return root;
	}

	private static void mechanics() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		try (var actors = AcademyActors.open("coliseum", new int[] { 10, 0 }, new int[] { 18 }, 9, 0, 402, "good"))
		{
			final var caster = actors.left().getFirst();
			final var ally = actors.left().get(1);
			final var foreign = actors.right().getFirst();
			final var heal = caster.getKnownSkill(1011);
			check(heal != null && heal.getLevel() == 3 && caster.getParty() == ally.getParty(), "Missing native Heal fixture");
			final int reach = caster.getMagicalAttackRange(heal) + caster.getTemplate().getCollisionRadius() + ally.getTemplate().getCollisionRadius();
			positionInArena(caster, ally, 120);
			final double nearDistance = caster.calculateDistance3D(ally);
			final String near = AcademyTactics.context(caster, ally, true, heal);
			positionInArena(caster, ally, 200);
			final double farDistance = caster.calculateDistance3D(ally);
			final String far = AcademyTactics.context(caster, ally, true, heal);
			check(nearDistance < 160 && farDistance > 160 && caster.isInsideRadius2D(ally, reach) && near.equals(far),
				"One native Heal changed context across the old 160 boundary: " + near + " / " + far);
			check(AcademyKnowledge.publishable("HEAL", far), "In-reach native Heal cannot transfer: " + far);
			positionInArena(caster, foreign, 200);
			check(!AcademyKnowledge.publishable("HEAL", AcademyTactics.context(caster, foreign, true, heal)), "Foreign party inherited a Heal key");
			positionInArena(caster, ally, reach + 64);
			check(!caster.isInsideRadius2D(ally, reach) && !AcademyKnowledge.publishable("HEAL", AcademyTactics.context(caster, ally, true, heal)),
				"Out-of-reach Heal inherited a key");
			positionInArena(caster, ally, 200);
			for (int id : List.copyOf(caster.getAutoSoulShot())) { caster.removeAutoSoulShot(id); }
			final String withoutShot = AcademyTactics.context(caster, ally, true, heal);
			check(far.contains(":BSS:") && withoutShot.contains(":NONE:") && !far.equals(withoutShot), "Changed native charge inherited a Heal key");
			System.out.println("ACADEMY_MECHANICS_NATIVE near=" + nearDistance + " far=" + farDistance + " reach=" + reach
				+ " key=" + far + " uncharged=" + withoutShot + " foreign=REFUSED outOfReach=REFUSED");
		}
		check(World.getInstance().getVisibleObjectsCount() == before, "Mechanical transfer check leaked world objects");
	}

	private static void positionInArena(Player caster, Player recipient, int distance)
	{
		final var geo = GeoEngine.getInstance();
		final var zone = ZoneManager.getInstance().getZoneByName("colosseum_battle1", ArenaZone.class);
		for (int i = 0; i < 8; i++)
		{
			final double angle = i * Math.PI / 4;
			final int x = caster.getX() + (int) Math.round(distance * Math.cos(angle));
			final int y = caster.getY() + (int) Math.round(distance * Math.sin(angle));
			if (!geo.hasGeo(x, y)) { continue; }
			final int z = geo.getHeight(x, y, caster.getZ());
			if (zone.isInsideZone(x, y, z) && geo.canMoveToTarget(caster.getX(), caster.getY(), caster.getZ(), x, y, z, caster.getInstanceId()))
			{
				recipient.setXYZ(x, y, z);
				if (geo.canSeeTarget(caster, recipient)) { return; }
			}
		}
		throw new IllegalStateException("No visible native arena point at distance " + distance);
	}

	private static void publish(Path game, Path geo) throws Exception
	{
		final Path root = ownedRun(game);
		final Path evidence = Files.createTempDirectory(root, "transfer-");
		AcademyCampaign.plain(evidence);
		final String campaign = PhantomCombatScenarioGenerator.digest(PROTOCOL);
		final var learning = new AcademyCampaignLearning();
		final var log = new StringBuilder(PROTOCOL).append('\n').append(COLUMNS).append('\n');
		System.setProperty("phantom.academy.consume", "false");
		AcademyActors.bootstrap(game, geo);
		AcademyTactics.start(game, evidence);
		check(AcademyTactics.live() == null, "OFF loaded a generation");
		final var duel = new AcademyCampaign.Recipe("coliseum", new int[] { 10 }, new int[] { 0 }, 3, 0, 402, "good", SECONDS, false);
		final var combat = AcademyNativeEpisode.runBootstrapped(duel, false, AcademyKnowledge.empty());
		check(combat.metrics().getOrDefault("leftDispatches", 0d) > 0 && combat.metrics().getOrDefault("rightDispatches", 0d) > 0,
			"Native duel did not issue opposing actions");
		System.out.println("ACADEMY_NATIVE_DUEL outcome=" + combat.outcome() + " metrics=" + combat.metrics());
		for (int i = 0; i < 2 * PER_SET; i++)
		{
			final boolean qualification = i >= PER_SET;
			final int level = (qualification ? 8 : 7) + (i % 2) * 2;
			final var drill = new Drill("coliseum", 10, qualification ? 18 : 0, level, 402 + 4L * i, "good", .1);
			final var trial = supportTrial(drill, null, 1);
			learning.observe(i, qualification, false, trial.result());
			log.append(observation(qualification ? "QUALIFY" : "TRAIN", i, drill, trial));
			System.out.println("ACADEMY_NATIVE_TRIAL index=" + i + " qualification=" + qualification + " heal=" + trial.receipt().amount()
				+ " stock=" + trial.receipt().opportunity());
		}
		final String ledger = log.toString();
		Files.writeString(evidence.resolve("native-cohort.tsv"), ledger, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
		final String evidencePin = PhantomCombatScenarioGenerator.digest(ledger);
		final Path generation = learning.publish(evidence, campaign, evidencePin, AcademyKnowledge.stockPin(game));
		System.out.println("ACADEMY_TRANSFER_STAGED generation=" + generation + " rows=" + learning.rows().size() + " evidenceSHA256=" + evidencePin);
	}

	private static void blind(Path game, Path geo, Path requested) throws Exception
	{
		final Path root = ownedRun(game);
		final Path generation = AcademyCampaign.plain(requested);
		final Path stage = generation.getParent();
		check(stage != null && root.equals(stage.getParent()) && stage.getFileName().toString().startsWith("transfer-"), "Expected an owned transfer generation");
		final Path evaluation = stage.resolve("native-blind.tsv");
		check(Files.notExists(evaluation, LinkOption.NOFOLLOW_LINKS), "Blind evaluation already recorded");
		final String fit = PhantomCombatTrainingCampaign.read(stage.resolve("native-cohort.tsv"), 64 * 1024);
		final String evidencePin = PhantomCombatScenarioGenerator.digest(fit);
		final String artifact = PhantomCombatTrainingCampaign.read(generation, AcademyKnowledge.MAX_BYTES);
		final String[] header = artifact.lines().findFirst().orElseThrow().split("\t", -1);
		check(header.length == 5 && header[2].equals(PhantomCombatScenarioGenerator.digest(PROTOCOL)) && header[3].equals(evidencePin),
			"Generation was not published from the fixed train and qualification evidence");
		final var fitRecipes = fit.lines().skip(2).map(row -> row.split("\t", -1)).toList();
		check(fitRecipes.size() == 2 * PER_SET, "Unexpected number of training and qualification recipes");
		for (var drill : BLIND)
		{
			check(fitRecipes.stream().noneMatch(row -> row[2].equals(drill.arena()) || Integer.parseInt(row[3]) == drill.caster()
				|| Integer.parseInt(row[4]) == drill.patient() || Integer.parseInt(row[5]) == drill.level()), "Blind recipe overlaps a fitting dimension");
		}
		final Set<String> fitGear = fitRecipes.stream().map(row -> row[8]).collect(Collectors.toUnmodifiableSet());

		System.setProperty("phantom.academy.consume", "false");
		AcademyActors.bootstrap(game, geo);
		AcademyTactics.start(game, stage);
		check(AcademyTactics.live() == null, "OFF loaded a generation");
		final var stock = new ArrayList<Trial>();
		for (var drill : BLIND) { stock.add(supportTrial(drill, null, 0)); }

		System.setProperty("phantom.academy.consume", "true");
		System.setProperty("phantom.academy.generation", generation.getFileName().toString());
		AcademyTactics.start(game, stage);
		final var knowledge = AcademyTactics.live();
		check(knowledge != null, "Transfer generation failed startup");
		final var log = new StringBuilder(COLUMNS).append('\n');
		double stockError = 0, academyError = 0, stockMp = 0, academyMp = 0;
		double minGain = Double.POSITIVE_INFINITY, maxGain = Double.NEGATIVE_INFINITY;
		int consulted = 0, changedForecast = 0, changedScore = 0, improved = 0, tied = 0, worse = 0, capped = 0, unseenGear = 0;
		for (int i = 0; i < BLIND.size(); i++)
		{
			final var drill = BLIND.get(i);
			final var baseline = stock.get(i);
			final var trial = supportTrial(drill, knowledge, 0);
			final var receipt = trial.receipt();
			check(baseline.gear().equals(trial.gear()), "Matched stock and Academy recipes diverged in native gear");
			if (!fitGear.contains(trial.gear())) { unseenGear++; }
			if (receipt.academyApplied())
			{
				consulted++;
				System.out.println("ACADEMY_PRODUCTION_PLANNER_NATIVE_RECEIPT " + receipt + " factor="
					+ knowledge.factor(receipt.mechanic(), receipt.context()) + " generation=" + generation + " evidenceSHA256=" + evidencePin);
			}
			if (Math.abs(trial.academyHp() - trial.stockHp()) > 1e-8) { changedForecast++; }
			if (trial.academyScore() != trial.stockScore()) { changedScore++; }
			if (receipt.opportunity() == 0) { capped++; }
			// Same native effect for both forecasts, avoiding a second cast's crit or regeneration noise in the error comparison.
			final double stockAbsolute = Math.abs(trial.stockHp() - receipt.amount());
			final double academyAbsolute = Math.abs(trial.academyHp() - receipt.amount());
			minGain = Math.min(minGain, stockAbsolute - academyAbsolute);
			maxGain = Math.max(maxGain, stockAbsolute - academyAbsolute);
			if (academyAbsolute < stockAbsolute - 1e-8) { improved++; }
			else if (academyAbsolute > stockAbsolute + 1e-8) { worse++; }
			else { tied++; }
			stockError += stockAbsolute;
			academyError += academyAbsolute;
			stockMp += baseline.receipt().mpSpent();
			academyMp += receipt.mpSpent();
			log.append(observation("BLIND_STOCK", i, drill, baseline)).append(observation("BLIND_ACADEMY", i, drill, trial));
		}
		check(unseenGear > 0, "No unseen native equipment combination in blind cohort");
		check(PhantomCombatTrainingCampaign.read(generation, AcademyKnowledge.MAX_BYTES).equals(artifact), "Blind evaluation changed the publication");
		final int n = BLIND.size();
		final String summary = String.format(Locale.ROOT,
			"ACADEMY_BLIND_HEAL n=%d rows=%d consulted=%d changedForecast=%d changedScore=%d improved=%d tied=%d worse=%d capped=%d"
				+ " unseenGear=%d stockMAE=%.6f academyMAE=%.6f minPairedGain=%.6f maxPairedGain=%.6f"
				+ " stockMP=%.6f academyMP=%.6f skillChange=0 battleOutcome=NOT_MEASURED",
			n, knowledge.size(), consulted, changedForecast, changedScore, improved, tied, worse, capped, unseenGear,
			stockError / n, academyError / n, minGain, maxGain, stockMp, academyMp);
		Files.writeString(evaluation, log.append(summary).append('\n'), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
		System.out.println(summary + " evidence=" + evaluation);
		System.setProperty("phantom.academy.consume", "false");
		AcademyTactics.start(game, stage);
		check(AcademyTactics.live() == null, "Disable retained an active generation");
		check(knowledge.size() == 0 || consulted > 0, "No qualified row consulted by the ordinary party support scorer");
	}

	private static String observation(String phase, int index, Drill drill, Trial trial)
	{
		final var receipt = trial.receipt();
		return String.join("\t", phase, String.valueOf(index), drill.arena(), String.valueOf(drill.caster()), String.valueOf(drill.patient()),
			String.valueOf(drill.level()), String.valueOf(drill.seed()), drill.loadout(), trial.gear(), String.valueOf(drill.hpFraction()),
			receipt.context(), String.valueOf(receipt.amount()), String.valueOf(receipt.opportunity()), String.valueOf(receipt.mpSpent()),
			String.valueOf(trial.result().elapsedMillis()), String.valueOf(trial.stockHp()), String.valueOf(trial.academyHp()),
			String.valueOf(trial.stockScore()), String.valueOf(trial.academyScore()), String.valueOf(receipt.academyApplied()),
			String.valueOf(receipt.skillId()), String.valueOf(receipt.actorId()), String.valueOf(receipt.targetId()), receipt.reason()) + "\n";
	}

	private static String gear(Player player)
	{
		final var weapon = player.getActiveWeaponInstance();
		final var chest = player.getChestArmorInstance();
		return (weapon == null ? "none" : weapon.getId() + "+" + weapon.getEnchantLevel()) + "/"
			+ (chest == null ? "none" : chest.getId() + "+" + chest.getEnchantLevel());
	}

	private static Trial supportTrial(Drill drill, AcademyKnowledge published, int variant) throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		try (var actors = AcademyActors.open(drill.arena(), new int[] { drill.caster(), drill.patient() }, new int[0],
			drill.level(), 1, drill.seed(), drill.loadout()))
		{
			final var actor = actors.left().getFirst();
			final var patient = actors.left().get(1);
			final var skill = actor.getKnownSkill(1011);
			check(skill != null && skill.getLevel() == 3 && patient.getParty() == actor.getParty(), "Native party or Heal rank missing");
			if (published != null)
			{
				patient.setCurrentHp(patient.getMaxRecoverableHp() - 1);
				final var capped = PhantomSupportEffectAuthority.estimatePartyHeal(actor, patient, skill, List.of(patient), false, published);
				check(capped != null && capped.recovered() >= 0 && capped.recovered() <= 1, "Calibration exceeded native recipient deficit");
			}
			// This is the initial state of the drill. All subsequent recovery must come from the native Heal writer.
			patient.setCurrentHp(patient.getMaxHp() * drill.hpFraction());
			final double deficit = Math.max(0, patient.getMaxRecoverableHp() - patient.getCurrentHp());
			final String context = AcademyTactics.context(actor, patient, false, skill);
			final boolean qualified = published != null && published.contains("HEAL", context);
			final var stockProjection = PhantomSupportEffectAuthority.estimatePartyHeal(actor, patient, skill, List.of(patient));
			final var academyProjection = qualified
				? PhantomSupportEffectAuthority.estimatePartyHeal(actor, patient, skill, List.of(patient), false, published) : stockProjection;
			check(stockProjection != null && academyProjection != null, "Missing legal Heal projection");
			final long started = System.nanoTime();
			try (var pending = qualified ? AcademyActions.dispatchPublishedHeal(actor, patient, published)
				: AcademyActions.chooseAndDispatch(actor, actors.left(), actors.monsters(), false, variant, null))
			{
				check(pending != null, "Native party heal not admitted");
				AcademyActions.Receipt receipt;
				while ((receipt = pending.poll()) == null) { Thread.sleep(20); }
				check(receipt.verified() && receipt.actorId() == actor.getObjectId() && receipt.targetId() == patient.getObjectId()
					&& receipt.skillId() == skill.getId() && receipt.amount() > 0 && receipt.mpSpent() > 0
					&& receipt.academyApplied() == qualified,
					"No exact native ally HP write and paid Heal: " + receipt);
				final int left = (int) actors.left().stream().filter(member -> !member.isDead()).count();
				final int right = (int) actors.monsters().stream().filter(mob -> !mob.isDead()).count();
				final long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
				final var observation = AcademyCampaign.Action.from(receipt, elapsed);
				// This one-cast drill scores an elimination only if native combat actually eliminated a side.
				return new Trial(receipt, new AcademyCampaign.Result(left == 0 ? "LOSS" : right == 0 ? "WIN" : "DRAW",
					List.of(observation), left, right, elapsed), gear(actor) + "|" + gear(patient), Math.min(deficit, stockProjection.offered()),
					Math.min(deficit, academyProjection.offered()), stockProjection.score(), academyProjection.score());
			}
		}
		finally { check(World.getInstance().getVisibleObjectsCount() == before, "Native transfer round leaked world objects"); }
	}

	private static void roles() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		try (var actors = AcademyActors.open("coliseum", new int[] { 4, 0 }, new int[0], 24, 1, 108, "ordinary", 0))
		{
			final var tank = actors.left().getFirst();
			final var ally = actors.left().get(1);
			final var mob = actors.monsters().getFirst();
			check(tank.getKnownSkill(28) != null && mob.isAutoAttackable(ally), "Missing legal native Aggression fixture");
			// Establish the mob's initial choice through a real attack from the ally.
			ally.setTarget(mob);
			ally.getAI().setIntention(Intention.ATTACK, mob);
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			while (!mob.isDead() && (mob.getMostHated() != ally || !mob.hasAI() || mob.getAI().getAttackTarget() != ally)
				&& System.nanoTime() < deadline) { Thread.sleep(25); }
			check(!mob.isDead() && mob.getMostHated() == ally && mob.getAI().getAttackTarget() == ally, "Native ally hit did not establish threat");
			ally.getAI().setIntention(Intention.IDLE);
			final var receipt = await(AcademyActions.chooseAndDispatch(tank, actors.left(), actors.monsters(), false, 1), "AGGRO");
			final var aggro = tank.getKnownSkill(28);
			check(receipt.skillId() == aggro.getId() && receipt.mpSpent() == 0 && aggro.getMpConsume() == 0 && aggro.getMpInitialConsume() == 0
				&& mob.getMostHated() == tank && mob.getAI().getAttackTarget() == tank, "No zero-cost native threat and attack-target switch");
			System.out.println("ACADEMY_NATIVE_TANK " + receipt);
		}
		check(World.getInstance().getVisibleObjectsCount() == before, "Tank fixture leaked");
		try (var actors = AcademyActors.open("coliseum", new int[] { 0 }, new int[0], 24, 1, 108, "ordinary", 2375))
		{
			final var owner = actors.left().getFirst();
			check(owner.getSummon() != null && owner.getSummon().getOwner() == owner, "Missing owned Wolf");
			AcademyActions.Receipt receipt = null;
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
			while (System.nanoTime() < deadline && receipt == null && !owner.isAlikeDead() && !actors.monsters().getFirst().isAlikeDead())
			{
				try (var pending = AcademyActions.chooseAndDispatch(owner, actors.left(), actors.monsters(), false, 0))
				{
					AcademyActions.Receipt observed = null;
					while (pending != null && (observed = pending.poll()) == null && System.nanoTime() < deadline) { Thread.sleep(20); }
					if (observed != null && observed.verified() && observed.mechanic().equals("SUMMON")) { receipt = observed; }
				}
				if (receipt == null) { Thread.sleep(50); }
			}
			check(receipt != null && (receipt.hp() > 0 && receipt.reason().equals("native-hit-pool-write")
				|| receipt.amount() == 0 && receipt.reason().equals("native-attack-evaded")), "Wolf did not resolve a native hit or miss: " + receipt);
			check(receipt.actorId() == owner.getSummon().getObjectId() && receipt.targetId() == actors.monsters().getFirst().getObjectId(),
				"Wolf receipt missed native source or recipient");
			System.out.println("ACADEMY_NATIVE_WOLF " + receipt);
		}
		check(World.getInstance().getVisibleObjectsCount() == before, "Wolf fixture leaked");
	}

	private static void servitor() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		System.setProperty("phantom.academy.servitors", "required");
		try (var actors = AcademyActors.open("coliseum", new int[] { 6 }, new int[0], 40, 1, 108, "ordinary", 0))
		{
			final var owner = actors.left().getFirst();
			final var panther = owner.getSummon();
			final var enemy = actors.monsters().getFirst();
			check(panther != null && panther.getId() == 14799 && panther.getOwner() == owner, "Missing native Dark Panther");
			final var claw = PhantomCombatLinkedScenarios.commandSkills(panther.getTemplate()).stream()
				.filter(skill -> skill.getId() == 6095 && skill.getLevel() == 1).findFirst().orElseThrow();
			for (int turn = 0; turn < 2; turn++)
			{
				final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(18);
				while ((owner.isAttackingOrCastingNow() || panther.isAttackingOrCastingNow() || panther.isSkillDisabled(claw))
					&& System.nanoTime() < deadline) { Thread.sleep(25); }
				check(!enemy.isDead() && !panther.isDead() && !panther.isSkillDisabled(claw), "Native target or repeat command unavailable");
				if (turn > 0) { check(panther.getTarget() == enemy, "Native servitor lost its original target"); }
				final var receipt = await(AcademyActions.chooseAndDispatch(owner, actors.left(), actors.monsters(), false, 0), "SUMMON");
				check(receipt.actorId() == panther.getObjectId() && receipt.targetId() == enemy.getObjectId()
					&& receipt.skillId() == claw.getId() && receipt.mpSpent() > 0, "Panther command missed native source, recipient or MP");
				System.out.println("ACADEMY_NATIVE_SERVITOR turn=" + turn + " " + receipt);
			}
		}
		check(World.getInstance().getVisibleObjectsCount() == before, "Panther fixture leaked");
	}

	private static AcademyActions.Receipt await(AcademyActions.Pending submitted, String mechanic) throws InterruptedException
	{
		check(submitted != null, "Native role not dispatched: " + mechanic);
		try (var pending = submitted)
		{
			AcademyActions.Receipt receipt;
			while ((receipt = pending.poll()) == null) { Thread.sleep(20); }
			final boolean evadedPetAttack = mechanic.equals("SUMMON") && receipt.skillId() == 0
				&& receipt.amount() == 0 && receipt.reason().equals("native-attack-evaded");
			check(receipt.verified() && receipt.mechanic().equals(mechanic) && (receipt.amount() > 0 || evadedPetAttack),
				"Native role not settled: " + receipt);
			return receipt;
		}
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new IllegalStateException(message); }
	}

	private AcademyNativeTransferCheck() { }
}
