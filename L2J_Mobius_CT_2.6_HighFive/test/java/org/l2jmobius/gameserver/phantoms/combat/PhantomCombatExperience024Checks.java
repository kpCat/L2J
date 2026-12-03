/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.CastIdentity;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.SkillDamage;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.ExplorationCandidate;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;

public final class PhantomCombatExperience024Checks
{
	public static void checkNativeRaidMemory(Player actor, RaidBoss boss, Skill skill, Path datapack) throws Exception
	{
		final var directory = datapack.resolve("data/phantoms/combat/learned");
		final var checkpoint = directory.resolve("experience-v1.bin");
		final var previous = directory.resolve("experience-v1.previous");
		final var owner = actor.getNativeWorkOwner();
		PhantomCombatExperience.start(datapack);
		try
		{
			final var memory = PhantomCombatExperience.active();
			final var first = raidCast(actor, boss, skill);
			memory.observe(first, System.nanoTime(), System.currentTimeMillis());
			memory.observe(first, System.nanoTime(), System.currentTimeMillis());
			memory.checkpoint();
			checkRaidCheckpoint(checkpoint, 1);

			final int x = boss.getX(), y = boss.getY(), z = boss.getZ();
			boss.decayMe();
			boss.spawnMe(x, y, z);
			final var second = raidCast(actor, boss, skill);
			check(!first.target().equals(second.target()), "target respawn retained old forecast identity");
			memory.observe(first, System.nanoTime(), System.currentTimeMillis());
			memory.observe(second, System.nanoTime(), System.currentTimeMillis());
			memory.checkpoint();
			checkRaidCheckpoint(checkpoint, 2);
			checkRaidCheckpoint(previous, 1);
		}
		finally { PhantomCombatExperience.stop(); }

		// A corrupt primary in the fixture must recover the prior witnessed episode.
		Files.writeString(checkpoint, "damaged fixture checkpoint");
		PhantomCombatExperience.start(datapack);
		try
		{
			final int x = boss.getX(), y = boss.getY(), z = boss.getZ();
			boss.decayMe();
			boss.spawnMe(x, y, z);
			final var third = raidCast(actor, boss, skill);
			final var memory = PhantomCombatExperience.active();
			memory.observe(third, System.nanoTime(), System.currentTimeMillis());
			memory.checkpoint();
			checkRaidCheckpoint(checkpoint, 2);
			checkRaidCheckpoint(previous, 1);
			check(third.epoch() == owner.epoch() && owner.nativeObservationHealthy(), "raid cast lost exact actor epoch");
		}
		finally { PhantomCombatExperience.stop(); }
	}

	private static DamageReceipt raidCast(Player actor, RaidBoss boss, Skill skill) throws InterruptedException
	{
		return raidCast(actor, boss, skill, true);
	}

	static DamageReceipt raidCast(Player actor, RaidBoss boss, Skill skill, boolean legacyReset) throws InterruptedException
	{
		final var sensor = actor.getNativeWorkOwner().evidence();
		final var prior = sensor.lastDamage();
		final var target = boss.getNativeEvidenceTarget();
		actor.abortAttack();
		actor.setTarget(boss);
		if (legacyReset)
		{
			actor.enableSkill(skill);
			actor.setCurrentHp(actor.getMaxHp());
			actor.setCurrentMp(actor.getMaxMp());
			boss.setCurrentHp(boss.getMaxHp());
		}
		final double beforeHp = boss.getCurrentHp();
		final var request = new PhantomRaidCombatRequest(25, boss.getObjectId(), boss.getId(), boss.getInstanceId(),
			ContentKind.RAID, NpcKind.RAID_BOSS, "A".repeat(64), PhantomCombatMode.RANGED_MAGIC, false, false,
			boss.getLevel() + 8, 10_000, () -> false);
		PhantomTacticalDecision.Choice choice = null;
		for (int attempt = 0; attempt < 12 && choice == null; attempt++)
		{
			final var candidate = PhantomTacticalDecision.chooseRaid(actor, boss, request, false, skill::equals, _ -> null);
			if (candidate != null && skill.equals(candidate.skill()) && candidate.current(actor, boss)) { choice = candidate; }
		}
		check(choice != null && choice.experience() != null, "stock raid had no current forecast and observed context");
		if (legacyReset) { actor.setChargedShot(ShotType.SPIRITSHOTS, true); }
		final int castMillis = actor.calculateSkillCastTime(skill);
		check(castMillis > 0 && castMillis < 7500, "fixture cast does not fit the native observation window: " + castMillis);
		check(PhantomTacticalDecision.observeCast(actor, boss, choice, () -> actor.useMagic(skill, false, true)),
			"stock raid cast was not submitted");
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(castMillis + 1200);
		while (System.nanoTime() < deadline)
		{
			final var receipt = sensor.lastDamage();
			if (receipt != null && receipt != prior && receipt.target().equals(target) && receipt.skill() != null
				&& receipt.skill().cast().bound() && receipt.skill().skillId() == skill.getId() && receipt.hp() > 0 && !actor.isCastingNow())
			{
				return receipt;
			}
			Thread.sleep(10);
		}
		throw new AssertionError("stock raid target did not receive exact skill damage. beforeHp=" + beforeHp
			+ " currentHp=" + boss.getCurrentHp() + " castMillis=" + castMillis + " intention=" + actor.getAI().getIntention()
			+ " casterZone=" + actor.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE)
			+ " targetZone=" + boss.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE)
			+ " target=" + target + " lastDamage=" + sensor.lastDamage());
	}

	private static void checkRaidCheckpoint(Path checkpoint, long revision) throws Exception
	{
		try (var input = new DataInputStream(Files.newInputStream(checkpoint)))
		{
			check(input.readInt() == 1 && input.readLong() == revision && input.readLong() == 0,
				"unexpected v1 raid revision or exploration count: " + checkpoint);
			check(input.readInt() == 1 && input.readInt() == 9, "raid damage escaped its one dedicated v1 context");
		}
	}

	public static void checkNativePvpHiddenMutation(Player actor, Player target, List<Skill> skills, Runnable mutate)
	{
		final var before = PhantomOpponentObservation.observe(actor, target);
		final var beforeKey = PhantomCombatExperience.Context.pvpDamage(actor.getActiveClass(), 0, 15, 0, before);
		final int beforeRisk = before.relativeStrength(actor.getLevel(), actor.getCurrentHp() + actor.getCurrentCp(), actor.calculateDistance2D(target));
		final var choices = skills.stream().map(skill -> new SelectedSkill(skill.getId(), skill.getLevel())).toList();
		final var stock = skills.stream().map(skill -> L2jCombatBackend.stockPvpSkill(actor, target, skill,
			new SelectedSkill(skill.getId(), skill.getLevel()), true)).toList();
		check(stock.stream().allMatch(candidate -> candidate.nativeReady() && candidate.elementalPenalty() == 0),
			"fixture needs the same legally selectable candidate set");
		final var fallback = PhantomNativeCombatCapability.rankOffense(actor, target, true, choices);
		final var plan = nativePvpPlan(actor, target, choices);
		mutate.run();
		final var after = PhantomOpponentObservation.observe(actor, target);
		check(after.equals(before), "private opponent mutation changed the observed input");
		check(beforeRisk == after.relativeStrength(actor.getLevel(), actor.getCurrentHp() + actor.getCurrentCp(), actor.calculateDistance2D(target)),
			"private opponent mutation changed the time-to-danger estimate");
		check(beforeKey.equals(PhantomCombatExperience.Context.pvpDamage(actor.getActiveClass(), 0, 15, 0, after)),
			"private opponent mutation changed the learning key");
		check(fallback.equals(PhantomNativeCombatCapability.rankOffense(actor, target, true, choices)),
			"private opponent mutation reordered the PvP fallback");
		check(stock.equals(skills.stream().map(skill -> L2jCombatBackend.stockPvpSkill(actor, target, skill,
			new SelectedSkill(skill.getId(), skill.getLevel()), true)).toList()), "stock adapter consumed enemy defence or another caster's effect");
		check(plan.equals(nativePvpPlan(actor, target, choices)), "private opponent mutation changed the PvP tactical forecast or choice");
	}

	private static PhantomTacticalCombat.Decision nativePvpPlan(Player actor, Player target, List<SelectedSkill> candidates)
	{
		for (int attempt = 0; attempt < 12; attempt++)
		{
			final var choice = PhantomTacticalDecision.choose(actor, target, true, false,
				skill -> candidates.contains(new SelectedSkill(skill.getId(), skill.getLevel())), _ -> null, false, false, 7, false);
			if (choice != null && choice.skill() != null && !choice.decision().budgetLimited()) { return choice.decision(); }
		}
		throw new AssertionError("no complete native PvP tactical choice in the bounded fixture");
	}

	public static void main(String[] args) throws Exception
	{
		final Path directory = Path.of(args[0]);
		if (args.length == 2 && args[1].equals("--dungeon-damage"))
		{
			dungeonDamage(directory);
			return;
		}
		if (args.length == 2 && args[1].equals("--party-heal"))
		{
			partyHeal(directory);
			return;
		}
		if (args.length == 2 && args[1].equals("--pvp-damage"))
		{
			pvpDamage(directory);
			return;
		}
		if (args.length == 2 && args[1].equals("--sleep-sequence"))
		{
			sleepSequence(directory);
			return;
		}
		if (args.length == 2 && args[1].equals("--periodic-damage"))
		{
			periodicDamage(directory);
			return;
		}
		final var memory = new PhantomCombatExperience(directory);
		final var farm = new PhantomCombatExperience.Context(1, 10, 0, 20001, 0, 9, 16);
		final var different = new PhantomCombatExperience.Context(1, 10, 0, 20001, 0, 6, 20);
		final long millis = 1_000_000;
		final long now = 20_000_000_000L;
		final long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
		final int skill = 1177;
		final long definition = 2024;
		final int actor = 19;
		final long epoch = 123;
		final var target = new Target(100, 0, 1);
		final var cancelled = new CastIdentity();
		final var cast = new CastIdentity();
		final var hit = hit(skill, cast);
		memory.accept(7, actor, epoch, target, farm, skill, 1, definition, 0, 45, 100, 0, now, cancelled);
		memory.accept(7, actor, epoch, target, farm, skill, 1, definition, 0, 45, 100, 0, now, cast);
		memory.discard(actor, cancelled);
		memory.observe(new DamageReceipt(actor, epoch + 1, target, 1, now + 1, 50, hit), now + 1, millis);
		memory.checkpoint();
		check(!Files.exists(directory.resolve("experience-v1.bin")), "Wrong epoch supplied an observation");
		memory.observe(new DamageReceipt(actor, epoch, target, 1, now + 1, 50, hit(skill, null)), now + 1, millis);
		memory.observe(new DamageReceipt(actor, epoch, target, 2, now + 1, 50, hit(skill, cancelled)), now + 1, millis);
		memory.checkpoint();
		check(!Files.exists(directory.resolve("experience-v1.bin")), "A later unbound cast inherited the tactical attempt");
		memory.observe(new DamageReceipt(actor, epoch, target, 3, now + 1, 50, hit), now + 1, millis);
		memory.checkpoint();
		check(Files.isRegularFile(directory.resolve("experience-v1.bin")), "Current cast lost its own receipt");
		check(memory.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis) == 1,
			"One poor outcome affected policy");
		final var random = new Random(24002401);
		check(memory.explore(7, different, List.of(new ExplorationCandidate(skill, 1, definition, 0.11)), now, millis, deadline, random::nextDouble) == 0,
			"Wide utility gap allowed an experiment");
		final var close = List.of(new ExplorationCandidate(skill, 1, definition, 0.07));
		check(memory.explore(7, different, close, now, millis, deadline, () -> random.nextDouble() * 0.01) == skill,
			"An under-sampled context could not explore a close alternative");
		check(memory.explore(7, different, close, now + 1, millis, deadline, () -> 0) == 0, "Cooldown allowed duplicate experiments");
		for (int i = 4; i <= 12; i++)
		{
			final var next = new Target(100 + i, 0, i);
			final var nextCast = new CastIdentity();
			memory.accept(7, actor, epoch, next, farm, skill, 1, definition, 0, 45, 100, i - 1, now, nextCast);
			final var receipt = new DamageReceipt(actor, epoch, next, i, now + 1, 50, hit(skill, nextCast));
			memory.observe(receipt, now + 1, millis);
			memory.observe(receipt, now + 1, millis);
		}
		final double learned = memory.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis);
		check(learned >= 0.85 && learned < 1, "Independent observations did not yield a bounded correction");
		check(memory.multiplier(7, actor, epoch, target, farm, skill, 1, definition + 1, now + 1, millis) == 1,
			"A changed skill definition inherited a correction");
		check(memory.multiplier(7, actor, epoch, target, different, skill, 1, definition, now + 1, millis) == 1,
			"A different context inherited a correction");
		checkExplorationCheckpointLog(memory);
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		check(cold.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis) == learned,
			"Cold load changed the correction");
		final long agedMillis = millis + TimeUnit.DAYS.toMillis(8);
		check(cold.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, agedMillis) == 1,
			"Old observations did not decay back to prior");
		final var revisitRandom = new Random(27002901);
		check(cold.explore(7, farm, close, now, millis, deadline, () -> 0) == 0,
			"Fresh confidence unexpectedly allowed another experiment");
		check(cold.explore(7, farm, close, now, agedMillis, deadline, () -> revisitRandom.nextDouble() * 0.01) == skill,
			"A decayed context stayed excluded after its correction had returned to prior");
		final var second = new ExplorationCandidate(skill + 1, 1, definition, 0.08);
		final var alternatives = List.of(close.getFirst(), second);
		check(cold.explore(8, farm, alternatives, now, millis, deadline, () -> 0) == second.skill(),
			"A confident first choice hid an eligible alternative");
		check(cold.explore(9, farm, alternatives, now, agedMillis, deadline, () -> 0.04999) == second.skill(),
			"The single probability draw could not select a later eligible alternative");
		check(cold.explore(10, farm, alternatives, now, agedMillis, deadline, () -> 0.05) == 0,
			"Multiple eligible alternatives exceeded the five percent decision budget");
		check(cold.explore(10, farm, alternatives, now, agedMillis, System.nanoTime() - 1, () -> 0) == 0,
			"An expired tactical plan selected an experiment");
		final var next = new Target(200, 0, 20);
		final var nextCast = new CastIdentity();
		memory.accept(7, actor, epoch, next, farm, skill, 1, definition, 0, 45, 100, 12, now, nextCast);
		memory.observe(new DamageReceipt(actor, epoch, next, 13, now + 1, 150, hit(skill, nextCast)), now + 1, millis);
		memory.checkpoint();
		Files.write(directory.resolve("experience-v1.bin"), new byte[] { 1, 2, 3, 4 });
		final var recovered = new PhantomCombatExperience(directory);
		recovered.load();
		check(recovered.multiplier(7, actor, epoch, target, farm, skill, 1, definition, now + 1, millis) == learned,
			"Corrupt current checkpoint displaced the last-good version");
		System.out.println("COMBAT_EXPERIENCE_024 seed=24002401 PASS");
	}

	private static void checkExplorationCheckpointLog(PhantomCombatExperience memory)
	{
		final var logger = java.util.logging.Logger.getLogger(PhantomCombatExperience.class.getName());
		final var message = new java.util.concurrent.atomic.AtomicReference<String>();
		final var handler = new java.util.logging.Handler()
		{
			@Override public void publish(java.util.logging.LogRecord record)
			{
				if (record.getMessage().startsWith("Combat exploration since checkpoint: ")) { message.set(record.getMessage()); }
			}
			@Override public void flush() { }
			@Override public void close() { }
		};
		logger.addHandler(handler);
		try { memory.checkpoint(); }
		finally { logger.removeHandler(handler); }
		check(message.get() != null && message.get().contains("SELECTED=1"),
			"The Bartz log formatter reads the raw message and lost the exploration counts");
	}

	private static void partyHeal(Path directory)
	{
		final var memory = new PhantomCombatExperience(directory);
		final var context = new PhantomCombatExperience.Context(4, 10, 0, 12, 0, 15, 64);
		final int actor = 21;
		final long epoch = 12;
		final long now = 20_000_000_000L;
		final long millis = 1_000_000;
		final var first = new Target(23, 0, -1);
		for (int sample = 0; sample < 12; sample++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, actor, epoch, first, context, 1027, 15,
				240027, 200, 100, now + sample, millis));
		}
		memory.checkpoint();
		check(memory.multiplier(7, actor, epoch, first, context, 1027, 15, 240027, now + 20, millis) == 1,
			"Repeated heal of one patient incarnation changed the correction");
		for (int lifetime = 2; lifetime <= 10; lifetime++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, actor, epoch, new Target(23, 0, -lifetime),
				context, 1027, 15, 240027, 200, 100, now + 20 + lifetime, millis));
		}
		memory.checkpoint();
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		final double learned = cold.multiplier(7, actor, epoch, first, context, 1027, 15, 240027, now + 40, millis);
		check(learned >= 0.85 && learned < 1, "Independent actual heal outcomes did not survive cold load");
		check(cold.multiplier(7, actor, epoch, first, context, 1027, 14, 240027, now + 40, millis) == 1,
			"Party heal experience leaked across ranks");
		check(cold.multiplier(7, actor, epoch, first, new PhantomCombatExperience.Context(1, 10, 0, 12, 0, 15, 64),
			1027, 15, 240027, now + 40, millis) == 1, "Party heal experience leaked into ordinary PvE");
		System.out.println("COMBAT_PARTY_HEAL_024_INDEPENDENCE_AND_COLD_LOAD_PASS");
	}

	private static SkillDamage hit(int skill, CastIdentity cast)
	{
		return new SkillDamage(skill, 1, 10, 0, 45, cast);
	}

	private static void pvpDamage(Path directory)
	{
		final var memory = new PhantomCombatExperience(directory);
		final int route = PhantomCombatExperience.PVP_DAMAGE_ROUTE;
		final var context = new PhantomCombatExperience.Context(route, 10, 2, 12, 20, 15, 64);
		final var target = new Target(200, 0, 0);
		final long now = 20_000_000_000L;
		final long millis = 1_000_000;
		for (int i = 0; i < 20; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, 21, 12, target, context, 1177, 5, 240024,
				200, 100, now + i, millis));
		}
		memory.checkpoint();
		check(memory.multiplier(7, 21, 12, target, context, 1177, 5, 240024, now + 20, millis) == 1,
			"Repeated announcements in one PvP episode changed the estimate");
		for (int i = 1; i < 11; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, 21, 12, new Target(200 + i, 0, 0),
				context, 1177, 5, 240024, 200, 100, now + 20 + i, millis));
		}
		memory.checkpoint();
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		final double personal = cold.multiplier(7, 21, 12, target, context, 1177, 5, 240024, now + 40, millis);
		final double shared = cold.multiplier(8, 21, 12, target, context, 1177, 5, 240024, now + 40, millis);
		check(personal >= 0.85 && personal < shared && shared < 1, "PvP model did not reload shared and personal corrections");
		check(cold.multiplier(7, 21, 12, target, context, 1177, 4, 240024, now + 40, millis) == 1,
			"PvP outcome affected another learned rank");
		final var differentAppearance = new PhantomCombatExperience.Context(route, 10, 2, 12, 21, 15, 64);
		final var farm = new PhantomCombatExperience.Context(1, 10, 2, 12, 20, 15, 64);
		for (var other : java.util.List.of(differentAppearance, farm))
		{
			check(cold.multiplier(7, 21, 12, target, other, 1177, 5, 240024, now + 40, millis) == 1,
				"PvP outcome affected a different observable context");
		}
		System.out.println("COMBAT_PVP_PUBLIC_DAMAGE_024_INDEPENDENCE_AND_COLD_LOAD_PASS");
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private static void dungeonDamage(Path directory)
	{
		final var ordinary = new PhantomCombatExperience.Context(1, 10, 0, 18554, 0, 9, 16);
		final var ssq = new PhantomCombatExperience.Context(PhantomCombatExperience.SSQ_DAMAGE_ROUTE, 10, 0, 18554, 0, 9, 16);
		final var rift = new PhantomCombatExperience.Context(PhantomCombatExperience.RIFT_DAMAGE_ROUTE, 10, 0, 18554, 2, 9, 16);
		final var otherTier = new PhantomCombatExperience.Context(PhantomCombatExperience.RIFT_DAMAGE_ROUTE, 10, 0, 18554, 4, 9, 16);
		final var kama = new PhantomCombatExperience.Context(PhantomCombatExperience.KAMALOKA_DAMAGE_ROUTE, 10, 0, 18554, 57, 9, 16);
		final var memory = new PhantomCombatExperience(directory);
		final long now = 20_000_000_000L;
		final long millis = 1_000_000;
		final var target = new Target(300, 0, 1);
		for (int i = 0; i < 10; i++)
		{
			observeDungeonDamage(memory, ordinary, 300 + i, 50, now + 2 * i, millis);
		}
		memory.checkpoint();
		final var reloaded = new PhantomCombatExperience(directory);
		reloaded.load();
		for (int i = 0; i < 10; i++)
		{
			observeDungeonDamage(reloaded, rift, 500 + i, 150, now + 2 * i, millis);
		}
		reloaded.checkpoint();
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		check(cold.multiplier(7, 21, 12, target, ordinary, 1177, 1, 260026, now + 40, millis) < 1,
			"Existing ordinary outcomes did not survive the dungeon checkpoint.");
		check(cold.multiplier(7, 21, 12, target, rift, 1177, 1, 260026, now + 40, millis) > 1,
			"Rift outcomes did not survive the v1 checkpoint.");
		for (var context : java.util.List.of(ssq, otherTier, kama))
		{
			check(cold.multiplier(7, 21, 12, target, context, 1177, 1, 260026, now + 40, millis) == 1,
				"Rift outcomes leaked into another dungeon context.");
		}
		System.out.println("COMBAT_DUNGEON_DAMAGE_026_COLD_LOAD_PASS");
	}

	private static void observeDungeonDamage(PhantomCombatExperience memory, PhantomCombatExperience.Context context,
		int targetId, double damage, long now, long millis)
	{
		final var target = new Target(targetId, 0, 1);
		final var cast = new CastIdentity();
		memory.accept(7, 21, 12, target, context, 1177, 1, 260026, 0, 45, 100, 0, now, cast);
		memory.observe(new DamageReceipt(21, 12, target, 1, now + 1, damage, hit(1177, cast)), now + 1, millis);
	}

	private static void sleepSequence(Path directory)
	{
		final var memory = new PhantomCombatExperience(directory);
		final var context = new PhantomCombatExperience.Context(PhantomCombatExperience.PVP_DAMAGE_ROUTE, 12, 2, 10, 20, 8, 16);
		final var wake = context.sleepSequence(false);
		final var escape = context.sleepSequence(true);
		final var ordinary = new PhantomCombatExperience.Context(1, 12, 2, 20001, 0, 8, 16);
		final var party = new PhantomCombatExperience.Context(3, 12, 2, 20001, 0, 8, 16);
		check(!ordinary.sleepSequence(false).equals(party.sleepSequence(false)),
			"Ordinary and coordinated NPC Sleep outcomes shared a context");
		final int actor = 21;
		final long epoch = 12;
		final long now = 20_000_000_000L;
		final long millis = 1_000_000;
		final Target sample = new Target(200, 0, 0);
		for (int i = 0; i < 10; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, actor, epoch, sample, wake, 1069, 130,
				240069, 6, 1, now + i, millis));
		}
		memory.checkpoint();
		check(memory.multiplier(7, actor, epoch, sample, wake, 1069, 130, 240069, now + 10, millis) == 1,
			"Repeated early wakes from the same episode changed policy");
		for (int i = 1; i <= 10; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, actor, epoch, new Target(200 + i, 0, 0),
				wake, 1069, 130, 240069, 6, 1, now + 10 + i, millis));
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, actor, epoch, new Target(300 + i, 0, 0),
				escape, 1069, 130, 240069, 6, 6, now + 20 + i, millis));
		}
		memory.checkpoint();
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		final double wakeCorrection = cold.multiplier(7, actor, epoch, sample, wake, 1069, 130, 240069, now + 40, millis);
		check(wakeCorrection >= 0.85 && wakeCorrection < 1, "Independent early wakes did not adjust the matching sequence");
		check(cold.multiplier(7, actor, epoch, sample, escape, 1069, 130, 240069, now + 40, millis) == 1
			&& cold.multiplier(7, actor, epoch, sample, wake, 1069, 129, 240069, now + 40, millis) == 1,
			"An early wake affected Sleep→Return or another rank");
		final var elsewhere = new PhantomCombatExperience.Context(context.route(), 12, 2, 10, 20, 8, 4);
		check(cold.multiplier(7, actor, epoch, sample, elsewhere.sleepSequence(false), 1069, 130, 240069, now + 40, millis) == 1,
			"An early wake affected a different danger context");
		System.out.println("COMBAT_SLEEP_SEQUENCE_024_INDEPENDENCE_AND_COLD_LOAD_PASS");
	}

	private static void periodicDamage(Path directory)
	{
		final var memory = new PhantomCombatExperience(directory);
		final var ordinary = new PhantomCombatExperience.Context(1, 12, 2, 20001, 0, 8, 16);
		final var party = new PhantomCombatExperience.Context(3, 12, 2, 20001, 0, 8, 16);
		final var periodic = ordinary.periodicDamage();
		final var target = new Target(200, 0, 20);
		final long now = 20_000_000_000L, millis = 1_000_000;
		for (int i = 0; i < 12; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, 21, 12, target, periodic, 96, 1,
				240096, 100, 60, now + i, millis));
		}
		for (int i = 0; i < 12; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, 21, 12, new Target(300 + i, 0, 0), periodic, 96, 1,
				240096, 100, 60, now + i, millis));
		}
		memory.checkpoint();
		check(memory.multiplier(7, 21, 12, target, periodic, 96, 1, 240096, now + 20, millis) == 1,
			"One NPC spawn or a PvP target entered periodic calibration as independent samples");
		for (int i = 1; i <= 10; i++)
		{
			memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(7, 21, 12, new Target(200, 0, 20 + i), periodic, 96, 1,
				240096, 100, 60, now + 20 + i, millis));
		}
		memory.checkpoint();
		final var cold = new PhantomCombatExperience(directory);
		cold.load();
		final double learned = cold.multiplier(7, 21, 12, target, periodic, 96, 1, 240096, now + 40, millis);
		check(learned >= 0.85 && learned < 1, "Independent exact periodic damage did not adjust the forecast after cold load");
		check(cold.multiplier(7, 21, 12, target, ordinary, 96, 1, 240096, now + 40, millis) == 1
			&& cold.multiplier(7, 21, 12, target, party.periodicDamage(), 96, 1, 240096, now + 40, millis) == 1
			&& cold.multiplier(7, 21, 12, target, periodic, 96, 2, 240096, now + 40, millis) == 1,
			"Periodic outcome contaminated direct damage, a different PvE route or another rank");
		System.out.println("COMBAT_PERIODIC_DAMAGE_024_INDEPENDENCE_AND_COLD_LOAD_PASS");
	}
}
