package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Fixed native measurement cohort and an independent ordinary-planner consumption check. */
public final class AcademyNativeTransferCheck
{
	private static final int PER_SET = 8;
	private static final int SECONDS = 5;
	private record Trial(AcademyActions.Receipt receipt, AcademyCampaign.Result result) { }

	public static void main(String[] args)
	{
		int exit = 0;
		try
		{
			if (args.length < 2 || args.length > 3 || args.length == 3 && !List.of("roles", "servitor").contains(args[2]))
			{ throw new IllegalArgumentException("Expected staged game and geodata directories, optional roles or servitor"); }
			final Path game = AcademyCampaign.plain(Path.of(args[0])), geo = AcademyCampaign.plain(Path.of(args[1]));
			if (args.length == 3)
			{
				AcademyActors.bootstrap(game, geo);
				if (args[2].equals("roles")) { roles(); }
				else { servitor(); }
			}
			else { run(game, geo); }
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

	private static void run(Path game, Path geo) throws Exception
	{
		final Path root = AcademyCampaign.owned(Path.of(System.getProperty("phantom.academy.root")));
		if (!game.startsWith(root) || !Path.of(".").toRealPath().equals(game) || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("FRESH_OWNED_WORKER_REQUIRED"); }
		final Path evidence = Files.createTempDirectory(root, "transfer-");
		AcademyCampaign.plain(evidence);
		final String protocol = "062/NATIVE_HEAL/3;TRAIN=8:7,9;HOLDOUT=8:8,10;PARTY=10+0,10+18;GOOD;COLISEUM;PATIENT_HP=10%;CAPPED=RAW_ONLY";
		final String campaign = PhantomCombatScenarioGenerator.digest(protocol);
		final var learning = new AcademyCampaignLearning();
		final var log = new StringBuilder(protocol).append('\n');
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
			final boolean holdout = i >= PER_SET;
			final long seed = 402 + 4L * i;
			// Cover the lower and upper equipment power bands on each side of the fixed split.
			final int level = (holdout ? 8 : 7) + (i % 2) * 2;
			final var trial = supportTrial(seed, holdout, level, null);
			final var receipt = trial.receipt();
			final var result = trial.result();
			learning.observe(i, holdout, false, result);
			log.append(i).append('\t').append(holdout).append('\t').append(level).append('\t').append(seed).append('\t').append(result.outcome())
				.append('\t').append(result.leftSurvivors()).append('\t').append(result.rightSurvivors()).append('\n');
			for (var action : result.actions())
			{
				log.append(action.mechanic()).append('\t').append(action.context()).append('\t')
					.append(action.effective()).append('\t').append(action.opportunity()).append('\n');
			}
			System.out.println("ACADEMY_NATIVE_TRIAL index=" + i + " holdout=" + holdout + " receiptCount=" + result.actions().size()
				+ " heal=" + receipt.amount() + " stock=" + receipt.opportunity());
		}
		final String ledger = log.toString();
		Files.writeString(evidence.resolve("native-cohort.tsv"), ledger, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
		final String evidencePin = PhantomCombatScenarioGenerator.digest(ledger);
		final Path generation = learning.publish(evidence, campaign, evidencePin, AcademyKnowledge.stockPin(game));
		check(!learning.rows().isEmpty(), "Fixed native cohort produced no qualified row. See " + evidence);
		System.setProperty("phantom.academy.consume", "true");
		System.setProperty("phantom.academy.generation", generation.getFileName().toString());
		AcademyTactics.start(game, evidence);
		check(AcademyTactics.live() != null && AcademyTactics.live().size() > 0, "Qualified generation failed startup");
		final var receipt = supportTrial(1002, true, 10, AcademyTactics.live()).receipt();
		check(receipt.academyApplied(), "No qualified row consulted by the ordinary party support scorer");
		System.out.println("ACADEMY_PRODUCTION_PLANNER_NATIVE_RECEIPT " + receipt + " factor="
			+ AcademyTactics.live().factor(receipt.mechanic(), receipt.context()) + " generation=" + generation
			+ " evidenceSHA256=" + evidencePin);
		System.setProperty("phantom.academy.consume", "false");
		AcademyTactics.start(game, evidence);
		check(AcademyTactics.live() == null, "Disable retained an active generation");
	}

	private static Trial supportTrial(long seed, boolean holdout, int level, AcademyKnowledge published) throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		try (var actors = AcademyActors.open("coliseum", new int[] { 10, holdout ? 18 : 0 }, new int[0],
			level, 1, seed, "good"))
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
			patient.setCurrentHp(patient.getMaxHp() * .1);
			final long started = System.nanoTime();
			try (var pending = published == null ? AcademyActions.chooseAndDispatch(actor, actors.left(), actors.monsters(), false, 1, null)
				: AcademyActions.dispatchPublishedHeal(actor, patient, published))
			{
				check(pending != null, "Native party heal not admitted");
				AcademyActions.Receipt receipt;
				while ((receipt = pending.poll()) == null) { Thread.sleep(20); }
				check(receipt.verified() && receipt.targetId() == patient.getObjectId() && receipt.skillId() == skill.getId()
					&& receipt.amount() > 0 && receipt.mpSpent() > 0,
					"No exact native ally HP write and paid Heal: " + receipt);
				final int left = (int) actors.left().stream().filter(member -> !member.isDead()).count();
				final int right = (int) actors.monsters().stream().filter(mob -> !mob.isDead()).count();
				final long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
				final var observation = AcademyCampaign.Action.from(receipt, elapsed);
				// This one-cast drill scores an elimination only if native combat actually eliminated a side.
				return new Trial(receipt, new AcademyCampaign.Result(left == 0 ? "LOSS" : right == 0 ? "WIN" : "DRAW",
					List.of(observation), left, right, elapsed));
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
			final var receipt = await(AcademyActions.chooseAndDispatch(owner, actors.left(), actors.monsters(), false, 0), "SUMMON");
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
