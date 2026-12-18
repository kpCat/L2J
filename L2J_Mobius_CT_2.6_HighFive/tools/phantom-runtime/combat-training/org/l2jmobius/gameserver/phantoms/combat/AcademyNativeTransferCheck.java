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
import org.l2jmobius.gameserver.model.item.type.WeaponType;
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
			if (args.length < 2 || args.length > 4 || args.length == 3 && !List.of("roles", "sacrifice", "servitor", "mechanics", "fixture066").contains(args[2])
				|| args.length == 4 && !args[2].equals("blind"))
			{ throw new IllegalArgumentException("Expected staged game and geodata directories, optional roles, sacrifice, servitor, mechanics, fixture066 or blind <generation>"); }
			final Path game = AcademyCampaign.plain(Path.of(args[0])), geo = AcademyCampaign.plain(Path.of(args[1]));
			if (args.length == 3)
			{
				if (args[2].equals("mechanics")) { ownedRun(game); }
				AcademyActors.bootstrap(game, geo);
				switch (args[2])
				{
					case "roles" -> roles();
					case "sacrifice" -> sacrifice();
					case "servitor" -> servitor();
					case "mechanics" -> mechanics();
					case "fixture066" -> fixture066(game);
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

	private static void fixture066(Path game) throws Exception
	{
		final Path scratch = Files.createTempDirectory(ownedRun(game), "fixture-policy-");
		final String stock = AcademyKnowledge.stockPin(game, true);
		pvpSupportFixture(scratch, stock);
		linkedForecastFixture(scratch, stock);
		try (var actors = AcademyActors.open("coliseum", new int[] { 10, 0 }, new int[0], 9, 1, 402, "good", 0, 36, null, "ordinary"))
		{
			final var caster = actors.left().getFirst();
			final var patient = actors.left().get(1);
			final var skill = caster.getKnownSkill(1011);
			check(skill != null && skill.getLevel() == 3, "Fixture actor lacks the required legal Heal rank");
			patient.setCurrentHp(.1 * patient.getMaxHp());
			final String context = AcademyTactics.context(caster, patient, false, skill);
			check(AcademyKnowledge.publishable("HEAL", context), "Fixture native party Heal is out of domain " + context);
			final String fixture = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/066/SHARED_HEAL");
			final var mob = actors.monsters().getFirst();
			final var strike = caster.getKnownSkill(1177);
			final String damageContext = AcademyTactics.componentKey(caster, mob, strike);
			check(strike != null && AcademyKnowledge.validComponentContext(damageContext), "Fixture stock magic context");
			final String component = damageContext + "!0:GENERAL:MagicalDamage:INSTANT:HP:TARGET";
			final String body = AcademyCampaignLearning.render(fixture, fixture, stock, List.of("HEAL\t" + context + "\t0.95\t24\t24",
				"COMPONENT\t" + component + "\t-95\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final Path file = AcademyCampaignLearning.publish(scratch, body, stock, true);
			try { AcademyKnowledge.load(file, stock); throw new AssertionError("Fixture generation accepted by the production reader"); }
			catch (java.io.IOException expected) { check(expected.getMessage().equals("ACADEMY_GENERATION_BINDING"), "Unexpected reader refusal"); }
			final var model = AcademyKnowledge.loadBlind(file, stock);
			transferFixture(scratch, stock, model, component, strike.getLevel());
			final var effect = new PhantomTacticalCombat.Effect(PhantomTacticalCombat.Kind.MAGIC, 100, 0, .8);
			final var candidate = new PhantomTacticalCombat.Action(strike.getId(), strike.getReuseHashCode(), true, true, 1, 1, 12, 0, 0, 0, 0, false, List.of(effect));
			final var actions = new java.util.ArrayList<>(List.of(candidate));
			final var projection = AcademyTactics.project(caster, mob, false, actions, model).get(strike.getId());
			check(projection != null && projection.componentContext().equals(damageContext) && projection.current(caster, mob, false, strike)
				&& actions.getFirst().effects().getFirst().amount() == 95 && actions.getFirst().effects().getFirst().likelihood() == .8,
				"Verified native-key component did not change landed HP projection");
			actions.set(0, candidate);
			AcademyTactics.project(caster, mob, false, actions, model, _ -> false);
			check(actions.getFirst() == candidate, "Historical forecast received a second component correction");
			System.out.println("ACADEMY_066_COMPONENT_FORECAST source=FIXTURE_ONLY learned=false skill=1177 channel=HP stock=100 component=95 likelihood=0.8 historical=unchanged");
			final var opening = AcademyActions.lessonOpening(caster, patient, 1011, 3, 1011, 3, true, 1011, model);
			check(opening.effectConsulted(), "Frozen fixture estimate was not consulted");
			final var receipt = await(opening.pending(), "HEAL");
			check(receipt.actorId() == caster.getObjectId() && receipt.targetId() == patient.getObjectId()
				&& receipt.academyApplied() && receipt.skillId() == 1011 && receipt.mpSpent() > 0 && receipt.amount() > 0,
				"Shared support choice lacks its exact native paid Heal settlement");
			System.out.println("ACADEMY_066_FIXTURE_SHARED_HEAL source=FIXTURE_ONLY learned=false skill=1011:3 hp=" + receipt.amount() + " mp=" + receipt.mpSpent());
		}
		try (var actors = AcademyActors.open("coliseum", new int[] { 88 }, new int[] { 88 }, 78, 0, 403, "good", 0, 36, null, "ordinary"))
		{
			final var fighter = actors.left().getFirst();
			final var opponent = actors.right().getFirst();
			final var braveheart = fighter.getKnownSkill(440);
			check(braveheart != null && braveheart.getLevel() == 1, "Duelist lacks native Braveheart");
			fighter.setCurrentCp(0);
			fighter.setTarget(opponent);
			final String context = AcademyTactics.componentKey(fighter, fighter, braveheart);
			final String signature = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/066/SELF_CP");
			final String body = AcademyCampaignLearning.render(signature, signature, stock,
				List.of("COMPONENT\t" + context + "!0:GENERAL:CpHeal:INSTANT:CP:OWNER\t950\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(scratch, body, stock, true), stock);
			final var choice = PhantomTacticalDecision.chooseTrainingOpening(fighter, opponent, false, candidate -> candidate == braveheart, model, AcademyActors::current);
			check(choice != null && choice.skill() == braveheart && choice.current(fighter, opponent)
				&& choice.decision().first().effects().getFirst().kind() == PhantomTacticalCombat.Kind.CP_RECOVERY
				&& choice.decision().first().effects().getFirst().amount() == 950, "Qualified native Braveheart CP forecast did not reach the ordinary solver");
			fighter.setCurrentCp(fighter.getMaxRecoverableCp());
			check(!choice.current(fighter, opponent), "Fully recovered actor retained a stale CP proposal");
			System.out.println("ACADEMY_066_COMPONENT_SELF_CP source=FIXTURE_ONLY learned=false skill=440:1 stock=1000 component=950 full=refused");
		}
		try (var actors = AcademyActors.open("coliseum", new int[] { 12, 12 }, new int[0], 56, 2, 510, "good", 0, 36, null, "ordinary"))
		{
			final var caster = actors.left().getFirst();
			final var primary = actors.monsters().getFirst();
			final var spell = caster.getKnownSkill(1171);
			check(spell != null && PhantomAreaControl131.supportsArea(spell), "Missing lawful Blazing Circle");
			final String key = AcademyTactics.componentKey(caster, primary, spell);
			check(AcademyKnowledge.validComponentContext(key), "Missing native area context");
			final String atom = "!0:GENERAL:MagicalDamage:INSTANT:HP:";
			final String pin = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/066/AREA");
			final String body = AcademyCampaignLearning.render(pin, pin, stock, List.of("COMPONENT\t" + key + atom + "TARGET\t-100\t24\t24",
				"COMPONENT\t" + AcademyKnowledge.areaContext(key, 2, 2) + atom + "SECONDARY_ENEMY\t-90\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(scratch, body, stock, true), stock);
			check(AcademyTactics.areaPower(caster, primary, spell, 2, 100, model) == 95
				&& AcademyTactics.areaPower(caster, primary, spell, 3, 100, model) == 100, "Native AoE shape or secondary total mismatch");
			System.out.println("ACADEMY_066_COMPONENT_AREA source=FIXTURE_ONLY skill=1171 group=2x2 stock=100 adjusted=95 otherShape=100");
		}
	}

	private static void transferFixture(Path scratch, String stock, AcademyKnowledge previous, String source, int rank) throws Exception
	{
		final String target = source.replace("@10:9@", "@25:9@");
		check(!target.equals(source), "Expected the fixture donor to be a level 9 Human Mystic");
		final int separator = target.indexOf('!');
		final String context = target.substring(0, separator);
		final String id = "n0_25_9_9_1177_" + rank + "_1177_" + rank + "_22_sword@o11~"
			+ AcademyObjectivePlan.componentSelector(target.substring(separator + 1));
		final var limits = new AcademyCampaignPlan.Limits(96, 1, 8, 3000, 64, 512, 1, 66,
			List.of("giran", "coliseum"), List.of("good"), List.of(id), true, true);
		for (String condition : List.of("MATCH", "FIT_MISMATCH", "BLIND_MISMATCH"))
		{
			final boolean fitted = !condition.equals("FIT_MISMATCH");
			final double estimate = fitted ? -95 : -85;
			final var plan = new AcademyCampaignPlan(limits, List.of(id), previous);
			for (int i = 0; i < limits.episodes(); i++)
			{
				final var wave = plan.next(i, 1);
				if (wave.isEmpty()) { break; }
				final var job = wave.getFirst();
				double change = estimate;
				if (fitted && job.phase() == AcademyObjectivePlan.Phase.FIT) { change = job.round() % 2 == 0 ? -98 : -91; }
				if (job.phase().blind() && condition.equals("BLIND_MISMATCH")) { change = -35; }
				final var atom = new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(1, 2, 1, 3, 7, 1177, rank, 0,
					"GENERAL", "MagicalDamage", "INSTANT", "HP", 250, 250 + change);
				final var metrics = new java.util.HashMap<>(java.util.Map.of("primitiveTargetId", 3d, "primitiveSourceId", 1d,
					"primitiveOwnerId", 1d, "primitiveOwnerEpoch", 2d, "primitiveInstanceId", 7d));
				if (job.phase().blind()) { metrics.put(AcademyAdaptivePlanner.consultedComponent(target, estimate), 1d); }
				plan.accept(job, new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 100, metrics,
					new AcademyCampaign.Opening(context, "a".repeat(64), 1177, -1, false, job.phase().blind()), List.of(atom)));
				if (!job.phase().blind()) { check(plan.objectives().verifiedTransfers().isEmpty(), "Transfer escaped independent holdout"); }
			}
			final var edges = condition.equals("MATCH") ? Set.of(AcademyTransfer066.edge(source, target)) : Set.of();
			check(plan.objectives().verifiedTransfers().equals(edges), "Transfer evidence mismatch " + condition);
			final var rows = condition.equals("BLIND_MISMATCH") ? List.of() : List.of("COMPONENT\t" + target + "\t" + estimate + "\t24\t24");
			check(plan.objectives().rows().equals(rows), "Fitted target row mismatch " + condition);
		}
		final String signature = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/066/TRANSFER_DISAGREEMENT");
		final var body = AcademyCampaignLearning.render(signature, signature, stock, List.of("COMPONENT\t" + source + "\t-95\t24\t24",
			"COMPONENT\t" + source.replace("@10:9@", "@38:9@") + "\t-94\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final var conflict = new AcademyTransfer066(AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(scratch, body, stock, true), stock));
		check(conflict.candidate(target, java.util.Collections.nCopies(24, -95d)) == null, "Disagreeing donors authorized a transfer");
		System.out.println("ACADEMY_066_TRANSFER source=FIXTURE_ONLY match=verified fitMismatch=local blindMismatch=rejected ambiguous=abstained");
	}

	private static void pvpSupportFixture(Path scratch, String stock) throws Exception
	{
		try (var actors = AcademyActors.open("coliseum", new int[] { 10, 0 }, new int[] { 18 }, 14, 0, 404, "good", 0, 36, null, "ordinary"))
		{
			final var caster = actors.left().getFirst();
			final var ally = actors.left().get(1);
			final var enemy = actors.right().getFirst();
			ally.setCurrentHp(.12 * ally.getMaxHp());
			ally.setTarget(enemy);
			final var candidates = AcademyTactics.trainingSkills(caster).stream()
				.filter(s -> PhantomSupportEffectAuthority.partyHealUtility(0, caster, ally, s, true, null).orElse(0) > 0)
				.sorted(java.util.Comparator.<org.l2jmobius.gameserver.model.skill.Skill>comparingInt(s ->
					PhantomSupportEffectAuthority.partyHealUtility(0, caster, ally, s, true, null).orElse(0)).reversed().thenComparingInt(s -> s.getId())).toList();
			check(candidates.size() >= 2, "Missing legal native ally Heal alternatives");
			final var winner = candidates.getFirst();
			final var other = candidates.get(1);
			final var first = winner.getId() < other.getId() ? winner : other;
			final var second = first == winner ? other : winner;
			final String relation = AcademyTactics.choiceKey(caster, ally, first, second, true);
			check(relation.startsWith("HPVP|"), "Public party engagement did not select PvP support domain: " + relation);
			final String signature = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/066/PVP_ALLY_HEAL");
			final String body = AcademyCampaignLearning.render(signature, signature, stock,
				List.of("CHOICE\t" + relation + "\t" + (winner == first ? -1 : 1) + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(scratch, body, stock, true), stock);
			final int base = PhantomSupportEffectAuthority.partyHealUtility(0, caster, ally, winner, true, null).orElseThrow();
			check(PhantomSupportEffectAuthority.partyHealUtility(0, caster, ally, winner, true, model).orElseThrow() > base,
				"Frozen PvP pair did not reach the shared ally scorer");
			ally.setTarget(null);
			check(PhantomSupportEffectAuthority.partyHealUtility(0, caster, ally, winner, true, model).orElseThrow() == base,
				"PvP preference survived loss of its public combat context");
			ally.setTarget(enemy);
			final var open = AcademyActions.evaluationOpening(caster, actors.left(), actors.right(), ally,
				first.getId(), first.getLevel(), second.getId(), second.getLevel(), true, true, model, AcademyKnowledge.Product.CHOICE);
			check(open.compared() && open.skillId() == winner.getId(), "Unforced native PvP party chooser did not enact the frozen pair");
			final var settled = await(open.pending(), "HEAL");
			check(settled.targetId() == ally.getObjectId() && settled.ownerId() == caster.getObjectId() && settled.skillId() == winner.getId()
				&& settled.amount() > 0 && settled.mpSpent() > 0, "Missing paid exact native ally Heal");
			System.out.println("ACADEMY_066_PVP_SUPPORT source=FIXTURE_ONLY skill=" + settled.skillId() + " hp=" + settled.amount() + " mp=" + settled.mpSpent());
		}
	}

	private static void linkedForecastFixture(Path scratch, String stock) throws Exception
	{
		try (var actors = AcademyActors.open("coliseum", new int[] { 0 }, new int[0], 15, 1, 508, "good", 2375, 22, null, "ordinary"))
		{
			final var owner = actors.left().getFirst();
			final var wolf = owner.getSummon();
			final var target = actors.monsters().getFirst();
			owner.setTarget(target);
			wolf.setTarget(target);
			final var destination = target.getLocation();
			check(AcademyActions.arenaPath(wolf, destination), "Missing linked fixture approach");
			wolf.setFollowStatus(false);
			wolf.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.MOVE_TO, destination);
			final long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
			String key;
			while ((key = AcademyTactics.componentKey(owner, wolf, target, null)).isEmpty() && System.nanoTime() < until) { Thread.sleep(20); }
			wolf.stopMove(null);
			check(AcademyKnowledge.validComponentContext(key) && key.contains(":P2375:"), "Missing exact linked control context");
			final String row = "COMPONENT\t" + key + "!-1:INTRINSIC:BasicAttack:HIT:HP_LOSS_UNGUARDED:TARGET\t95\t24\t24";
			final String pin = PhantomCombatScenarioGenerator.digest("FIXTURE_ONLY/066/LINKED_FORECAST");
			final var body = AcademyCampaignLearning.render(pin, pin, stock, List.of(row), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(scratch, body, stock, true), stock);
			check(AcademyTactics.linkedForecast(model, owner, wolf, target, null, false, 100) == 95
				&& AcademyTactics.linkedForecast(model, owner, wolf, target, null, true, 100) == 100, "Linked native outcome context mismatch");
			owner.setTarget(null);
			check(AcademyTactics.linkedForecast(model, owner, wolf, target, null, false, 100) == 100, "Stale linked target forecast");
			System.out.println("ACADEMY_066_LINKED_FORECAST source=FIXTURE_ONLY stock=100 linked=95 critical=100 stale=100");
		}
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

	private static void sacrifice() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		try (var actors = AcademyActors.open(AcademyAdaptiveChecks.sacrificeScene(), 0, 22, WeaponType.SWORD, "ordinary"))
		{
			final var leader = actors.left().getFirst();
			final var enemy = actors.monsters().getFirst();
			AcademyNativeEpisode.prepareGroupTarget(leader, actors.left().get(1), enemy, 51);
			final var step = AcademyTactics.groupStep(leader, enemy);
			check(step != null && step.healing() && step.skillId() == 69 && step.rank() == 3, "Missing Sacrifice fixture");
			final var opening = AcademyActions.lessonOpening(step.performer(), leader, 69, 3, 69, 3, true, 69,
				AcademyKnowledge.empty(), AcademyKnowledge.Product.GROUP, null);
			final var receipt = await(opening.pending(), "HEAL");
			check(receipt.targetId() == leader.getObjectId() && receipt.mpSpent() == 0
				&& opening.pending().paidHealHp(receipt) == 1042, "Sacrifice must prove the caster's own HP debit: " + receipt);
		}
		check(World.getInstance().getVisibleObjectsCount() == before, "Sacrifice check leaked world objects");
		System.out.println("ACADEMY_GROUP_SACRIFICE_OK skill=69 rank=3 hp=1042 mp=0 verified=true");
	}

	private static void roles() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		// The first party healer knows the stronger Heal, but its weapon prevents a scoped cast.
		final var setup = AcademyScenarioSpec.decode("85:ordinary,84:ordinary,85:budget;;18717:81,18708:81,18710:81;ordinary;");
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 90, 97, 94 }, new int[0], 85, 3, 354046,
			"ordinary", 12, false, 354046, setup);
		try (var actors = AcademyActors.open(recipe, 0, 22, WeaponType.SWORD, "ordinary"))
		{
			final var leader = actors.left().getFirst();
			final var blocked = actors.left().get(1);
			final var enemy = actors.monsters().getFirst();
			leader.setTarget(enemy);
			leader.setCurrentHp(.35 * leader.getMaxHp());
			check(blocked.getKnownSkill(1011) != null && blocked.getActiveWeaponItem().hasTriggeredSkills(), "Missing trigger weapon control");
			final var step = AcademyTactics.groupStep(leader, enemy);
			check(step != null && step.healing() && step.performer() == actors.left().get(2) && step.target() == leader,
				"Group must select the next healer eligible for a native cast");
			final var opening = AcademyActions.lessonOpening(step.performer(), leader, step.skillId(), step.rank(),
				step.skillId(), step.rank(), true, step.skillId(), AcademyKnowledge.empty());
			final var receipt = await(opening.pending(), "HEAL");
			check(receipt.targetId() == leader.getObjectId() && receipt.mpSpent() > 0, "Group follow-up needs a real heal");
		}
		check(World.getInstance().getVisibleObjectsCount() == before, "Group healer check leaked world objects");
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
