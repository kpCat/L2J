package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Shape;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

public final class PhantomCombatTraining038Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path datapack = Path.of(".").toRealPath();
		ServerConfig.DATAPACK_ROOT = datapack.toFile();
		ServerConfig.SCRIPT_ROOT = datapack.resolve("data/scripts").toFile();
		PlayerConfig.load();
		org.l2jmobius.gameserver.scripting.ScriptEngine.getInstance().executeScript(
			org.l2jmobius.gameserver.scripting.ScriptEngine.EFFECT_MASTER_HANDLER_FILE);
		check(EffectHandler.getInstance().size() > 0, "stock effect handlers missing");
		generator(new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(datapack)));
	}

	public static void generator(PhantomCombatScenarioGenerator generator)
	{
		final var professions = new HashSet<Integer>();
		final var bands = new HashSet<String>();
		final var weapons = new HashSet<Integer>();
		for (int index = 0; index < generator.bandCount(); index++)
		{
			final var actor = generator.actorAt(38038, index);
			professions.add(actor.classId());
			weapons.add(actor.weapon());
			check(bands.add(actor.classId() + "/" + actor.band()), "duplicate stock band");
			final var ranks = new HashSet<Integer>();
			for (var candidate : actor.candidates())
			{
				check(ranks.add(candidate.rank().skillId()), "more than one rank per skill");
				check(generator.legalRank(actor, candidate.rank()), "invalid exact rank");
			}
		}
		check(professions.size() == 103 && bands.size() == 1763 && weapons.size() >= 2, "stock coverage or loadouts");
		final var identifiers = new HashSet<String>();
		for (int allies = 1; allies <= 9; allies++)
		{
			for (int enemies = 1; enemies <= 9; enemies++)
			{
				final var shape = new Shape(allies, enemies);
				final var plan = generator.plan(38038, 0, Mode.PVP, shape, 0);
				check(plan.equals(generator.plan(38038, 0, Mode.PVP, shape, 0)), "unstable plan");
				check(plan.allies().size() == allies && plan.opponents().size() == enemies && identifiers.add(plan.id()),
					"invalid roster or repeated plan");
				check(plan.support() == PhantomCombatScenarioGenerator.Support.PROPOSAL_ONLY, "group plan simulated");
			}
		}
		for (Mode mode : List.of(Mode.RAID, Mode.EPIC, Mode.RIFT, Mode.SSQ, Mode.PK, Mode.PARTY_PVE))
		{
			final var proposal = generator.plan(38038, 1, mode, new Shape(2, 1));
			check(proposal.support() != PhantomCombatScenarioGenerator.Support.SCALAR_REQUIRES_CAPTURE
				&& proposal.support() != PhantomCombatScenarioGenerator.Support.UNKNOWN_TARGET
				&& (proposal.npc() > 0 || !proposal.opponents().isEmpty()), "group proposal lacks stock target or entered scalar execution");
			if (mode == Mode.RIFT || mode == Mode.SSQ)
			{ check(proposal.support() == PhantomCombatScenarioGenerator.Support.UNKNOWN_ROUTE, "unverified route was treated as licensed"); }
		}
		check(generator.plan(38038, 1, Mode.RAID, new Shape(2, 1), 20003).support()
			== PhantomCombatScenarioGenerator.Support.UNKNOWN_TARGET, "ordinary NPC admitted as a raid boss");
		check(generator.plan(38038, 1, Mode.SOLO_PVE, new Shape(1, 1), Integer.MAX_VALUE).support()
			== PhantomCombatScenarioGenerator.Support.UNKNOWN_TARGET, "unknown NPC admitted");
		try
		{
			generator.actor(0, 1, Integer.MAX_VALUE);
			throw new AssertionError("unknown weapon admitted");
		}
		catch (IllegalArgumentException expected) { }
		final var novice = generator.actor(10, 1, 0);
		final var trained = generator.actor(10, 7, 0);
		check(!generator.legalRank(novice, new SkillRef(1040, 1))
			&& trained.candidates().stream().anyMatch(value -> value.rank().equals(new SkillRef(1177, 3)))
			&& trained.candidates().stream().noneMatch(value -> value.rank().equals(new SkillRef(1177, 2))), "class level or latest rank fence");
		final var strike = SkillData.getInstance().getSkill(3, 6);
		check(strike.matchesScalarWeaponConditions((Weapon) ItemData.getInstance().getTemplate(1))
			&& !strike.matchesScalarWeaponConditions((Weapon) ItemData.getInstance().getTemplate(10)), "weapon condition lost its exact restriction");
		System.out.printf("TRAINING038_GENERATOR professions=%d bands=%d shapes=%d stockWeapons=%s%n", professions.size(), bands.size(), identifiers.size(), weapons);
	}

	public static void campaign(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures, Path root, Path datapack) throws IOException
	{
		campaign(generator, fixtures, root, datapack, 0, 1024);
	}

	public static void campaign039(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures, Path root, Path datapack) throws IOException
	{
		campaign(generator, fixtures, root, datapack, 4096, 10_048);
	}

	private static void campaign(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures, Path root, Path datapack,
		int stopAt, int target) throws IOException
	{
		final var campaign = new PhantomCombatTrainingCampaign(generator, fixtures, 38038, 1_796_340_000_000L);
		try
		{
			campaign.run(root, datapack, 1);
			throw new AssertionError("a partial priority batch was admitted");
		}
		catch (IllegalArgumentException expected) { }
		final var first = stopAt == 0 ? null : campaign.run(root, datapack, stopAt);
		if (first != null)
		{
			check(first.trials() == stopAt && first.storage().receipts() > 0, "initial sustained campaign checkpoint " + first);
			if (first.storage().revision() == 0)
			{ check(first.newlyAccepted() == 0 && first.replayedSamples() == 0, "old baseline cursor was regenerated"); }
			System.out.println("TRAINING039_STOP " + first);
		}
		// Lose a positive commit's response before publishing the result cursor.
		try
		{
			campaign.run(root, datapack, stopAt + PhantomCombatTrainingCampaign.BATCH, () -> { throw new IOException("test lost commit response"); });
			throw new AssertionError("interruption was not injected");
		}
		catch (IOException e) { check(e.getMessage().equals("test lost commit response"), e.toString()); }
		final long start = System.nanoTime();
		final var result = campaign.run(root, datapack, target);
		final long wall = System.nanoTime() - start;
		final var replay = campaign.run(root, datapack, target);
		final long totalReceipts = (first == null ? 0 : first.storage().receipts()) + result.newlyAccepted() + result.replayedSamples();
		check(result.trials() == target && result.visitedCells() >= 3 && result.newlyAccepted() > 0 && result.replayedSamples() > 0,
			"no independent trials, alternatives or recovered credit: " + result);
		check(result.candidateRetreats() > 0, "no refusal for an unaffordable stock opener");
		if (first != null)
		{
			check(result.storage().revision() > first.storage().revision() && result.storage().compactions() > 0
				&& result.storage().logicalCommits() > first.storage().logicalCommits() && result.storage().activeRuns() < first.storage().logicalCommits(),
				"no compact and append after the sustained campaign checkpoint");
		}
		check(replay.store().segments() == result.store().segments() && replay.store().ledgerBytes() == result.store().ledgerBytes()
			&& replay.storage().revision() == result.storage().revision() && replay.storage().logicalCommits() == result.storage().logicalCommits()
			&& replay.newlyAccepted() == 0 && replay.replayedSamples() == 0,
			"same campaign reissued credit");
		check(fixtures.stream().map(fixture -> fixture.actor().classId()).distinct().count() >= 2
			&& fixtures.stream().anyMatch(fixture -> fixture.buff() != null), "missing stock effect and role contrasts");
		for (Fixture fixture : fixtures)
		{
			if (fixture.skills().isEmpty()) { continue; }
			final var trial = PhantomCombatScalarTraining.compare(fixture, 0, 77);
			check(trial.equals(PhantomCombatScalarTraining.compare(fixture, 0, 77)), "stock trial does not reproduce");
			check(trial.baseline().actions().stream().allMatch(id -> id == 0), "ordinary baseline used a cast");
			if (fixture.buff() != null)
			{
				final var plain = fixtures.stream().filter(value -> value.buff() == null && value.npc() == fixture.npc()
					&& value.actor().equals(fixture.actor())).findFirst().orElseThrow();
				check(fixture.physicalDefense() > plain.physicalDefense(), "stock Shield did not change physical defense");
				final var without = PhantomCombatScalarTraining.compare(plain, 0, 77);
				check(trial.candidate().hp() > without.candidate().hp(), "stock Shield did not change damage taken in a matched trial");
				System.out.printf(java.util.Locale.ROOT, "TRAINING038_EFFECT npc=%d pDef=%.3f:%.3f remainingHp=%.3f:%.3f%n",
					fixture.npc(), plain.physicalDefense(), fixture.physicalDefense(), without.candidate().hp(), trial.candidate().hp());
			}
		}
		try (var store = new PhantomCombatKnowledgeStore(root.resolve("simulated-v2"), campaign.knowledgeFingerprint()))
		{
			long simulated = 0;
			for (Fixture fixture : fixtures)
			{
				if (fixture.skills().isEmpty()) { continue; }
				final var move = fixture.move(0);
				final var context = fixture.context(move, 0, 0);
				check(store.forecast(Source.NATIVE, 1, move.skill(), context, 1, Long.MAX_VALUE).episodes() == 0 && store.legacy() == null,
					"simulation escaped its source");
				simulated += store.forecast(Source.SIMULATED, 1, move.skill(), context, 1, Long.MAX_VALUE).episodes();
			}
			check(simulated > 0 && store.receiptCount() == totalReceipts, "cold simulated count mismatch");
		}
		final var unique = new HashSet<String>();
		long baselineKills = 0, baselineDeaths = 0, baselineLimits = 0, baselineMillis = 0, candidateMillis = 0;
		long journalReceipts = 0;
		final int[] outcomes = new int[PhantomCombatScalarTraining.Outcome.values().length];
		double baselineHp = 0, candidateHp = 0, baselineMp = 0, candidateMp = 0;
		final var visitCounts = new java.util.HashMap<String, Integer>();
		try (var paths = Files.list(root))
		{
			for (Path path : paths.filter(file -> file.getFileName().toString().startsWith("batch-")).toList())
			{
				for (String line : PhantomCombatTrainingCampaign.rows(Files.readString(path)))
				{
					final var columns = line.split("\t");
					check(unique.add(columns[2]), "repeated trial identity");
					visitCounts.merge(columns[1], 1, Integer::sum);
					final var baseline = columns[7].split("/");
					final var candidate = columns[8].split("/");
					outcomes[PhantomCombatScalarTraining.Outcome.valueOf(candidate[0]).ordinal()]++;
					journalReceipts += Integer.parseInt(columns[10]);
					if (baseline[0].equals("KILL")) { baselineKills++; }
					if (baseline[0].equals("DEATH")) { baselineDeaths++; }
					if (baseline[0].equals("LIMIT")) { baselineLimits++; }
					baselineMillis += Long.parseLong(baseline[1]);
					candidateMillis += Long.parseLong(candidate[1]);
					baselineHp += Double.parseDouble(baseline[2]);
					candidateHp += Double.parseDouble(candidate[2]);
					baselineMp += Double.parseDouble(baseline[3]);
					candidateMp += Double.parseDouble(candidate[3]);
					check(baseline[5].equals("0") && candidate[5].equals("0"), "unsupported item use");
					if (candidate[0].equals("RETREAT") && candidate[6].equals("[]"))
					{ check(columns[10].equals("0"), "unaffordable opening produced positive credit"); }
				}
			}
		}
		check(unique.size() == target && result.candidateKills() > 0
			&& (result.candidateKills() != baselineKills || candidateMillis != baselineMillis), "no measurable combat comparison");
		check(journalReceipts == totalReceipts && outcomes[0] + outcomes[1] + outcomes[2] + outcomes[3] == target
			&& outcomes[PhantomCombatScalarTraining.Outcome.KILL.ordinal()] == result.candidateKills()
			&& outcomes[PhantomCombatScalarTraining.Outcome.DEATH.ordinal()] == result.candidateDeaths()
			&& outcomes[PhantomCombatScalarTraining.Outcome.RETREAT.ordinal()] == result.candidateRetreats()
			&& outcomes[PhantomCombatScalarTraining.Outcome.LIMIT.ordinal()] == result.candidateLimits(), "campaign lost receipts or modeled outcomes");
		check(java.util.Collections.max(visitCounts.values()) - java.util.Collections.min(visitCounts.values()) <= 2,
			"coverage deficit starved another stock cell");
		System.out.printf(java.util.Locale.ROOT,
			"TRAINING038_SIMULATION fixtures=%d trials=%d candidateCells=%d baselineKills=%d baselineDeaths=%d baselineLimits=%d candidateKills=%d deaths=%d retreats=%d limits=%d baselineMillis=%d candidateMillis=%d baselineAvgHp=%.3f candidateAvgHp=%.3f baselineAvgMp=%.3f candidateAvgMp=%.3f receipts=%d replay=%d segments=%d storeBytes=%d cacheBytes=%d planningMs=%.3f simMs=%.3f wallMs=%.3f trialsPerSecond=%.2f heapUsed=%d%n",
			fixtures.size(), result.trials(), result.visitedCells(), baselineKills, baselineDeaths, baselineLimits, result.candidateKills(), result.candidateDeaths(),
			result.candidateRetreats(), result.candidateLimits(), baselineMillis, candidateMillis, baselineHp / target, candidateHp / target,
			baselineMp / target, candidateMp / target, totalReceipts,
			result.replayedSamples(), result.store().segments(), result.store().ledgerBytes() + result.store().aggregateBytes() + result.store().framingBytes(),
			result.store().cacheBytes(), result.planningNanos() / 1e6, result.simulatedNanos() / 1e6, wall / 1e6, (target - stopAt) * 1e9 / wall,
			java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
		if (first != null) { System.out.println("TRAINING039_RESUME " + result); }
	}

	public record Witness(DamageReceipt receipt, Effects effects, int level, int weaponTraits) { }

	public static Witness nativeCast(Player actor, RaidBoss target, Skill skill) throws InterruptedException
	{
		final var effects = PhantomCombatContextCatalog.captureEffects(actor, skill);
		final var receipt = PhantomCombatExperience024Checks.raidCast(actor, target, skill, false);
		final var memory = PhantomCombatExperience.active();
		memory.observe(receipt, System.nanoTime(), System.currentTimeMillis());
		memory.observe(receipt, System.nanoTime(), System.currentTimeMillis());
		memory.checkpoint();
		return new Witness(receipt, effects, actor.getLevel(), actor.getActiveWeaponItem().getItemType().ordinal() + 1);
	}

	public static void nativeReadback(PhantomCombatContextCatalog catalog, Path datapack, Path shadow, List<Witness> witnesses) throws IOException
	{
		final var v1 = PhantomCombatLegacyKnowledge.read(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin"));
		check(v1.revision() == 2 && v1.experiments() == 0 && v1.samples().size() == 2, "V1 lost independent native credit");
		check(witnesses.size() == 2 && !witnesses.getFirst().receipt().target().equals(witnesses.getLast().receipt().target()),
			"native target identity did not change");
		try (var store = new PhantomCombatKnowledgeStore(shadow, catalog.fingerprint()))
		{
			check(store.receiptCount() == 2 && store.legacy() == null, "cold V2 did not contain exactly two actual native receipts");
			for (Witness witness : witnesses)
			{
				final var receipt = witness.receipt();
				final var target = receipt.target();
				final var hit = receipt.skill();
				final var nativeSample = v1.samples().stream().filter(sample -> sample.actor() == receipt.actorObjectId()
					&& sample.epoch() == receipt.epoch() && sample.target() == target.objectId() && sample.spawn() == target.spawnGeneration()
					&& sample.skill() == hit.skillId() && sample.rank() == hit.skillLevel()).findFirst().orElseThrow();
				final var key = v1.shared().keySet().stream().filter(value -> value.skill() == hit.skillId() && value.rank() == hit.skillLevel())
					.findFirst().orElseThrow();
				final var exact = new PhantomCombatKnowledge.Skill(hit.skillId(), hit.skillLevel(), key.definition());
				final var context = new Context(key.route(), key.classId(), catalog.band(key.classId(), witness.level()), key.gear(), key.target(),
					key.targetGear(), key.resources(), key.situation(), witness.effects(), null, 0, witness.level(), witness.weaponTraits(), Acquisition.CLASS_TREE);
				final var forecast = store.forecast(Source.NATIVE, 25, exact, context, 1, System.currentTimeMillis());
				check(forecast.episodes() == 2 && forecast.classEpisodes() == 2 && forecast.effectEpisodes() == 2,
					"native cold projection missing: " + forecast);
				final double meanDamage = witnesses.stream().mapToDouble(value -> value.receipt().hp()).average().orElseThrow();
				check(Math.abs(forecast.meanObserved() - meanDamage) < 0.01, "cold native observed damage differs from witnessed HP writes");
				check(store.forecast(Source.SIMULATED, 25, exact, context, 1, System.currentTimeMillis()).episodes() == 0, "native source leaked");
				// Replay reconstructs the identity of a witnessed receipt only after cold verification.
				final var episode = new Episode(nativeSample.boot(), nativeSample.actor(), nativeSample.epoch(), nativeSample.target(),
					nativeSample.instance(), nativeSample.spawn());
				final var replay = store.append(List.of(Sample.nativeDamage(episode, 25, exact, context, 1, receipt.hp(), System.currentTimeMillis())));
				check(replay.accepted() == 0 && replay.duplicate() == 1 && store.receiptCount() == 2, "native cold replay duplicated credit");
				System.out.printf("TRAINING038_NATIVE_RECEIPT actor=%d epoch=%d npc=%d object=%d spawn=%d skill=%d:%d damage=%.4f effects=%d%n",
					receipt.actorObjectId(), receipt.epoch(), key.target(), target.objectId(), target.spawnGeneration(), hit.skillId(),
					hit.skillLevel(), receipt.hp(), witness.effects().traits());
			}
		}
		System.out.println("TRAINING038_NATIVE_COLD_PASS receipts=2 simulated=0 replayDuplicates=2 v1Revision=2");
	}

	static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
