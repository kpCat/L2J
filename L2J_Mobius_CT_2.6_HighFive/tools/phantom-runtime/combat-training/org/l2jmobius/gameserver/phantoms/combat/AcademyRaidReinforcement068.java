package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.EpidosRaidWave;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidLowHpAttackSpeed;
import org.l2jmobius.gameserver.model.actor.instance.RaidReinforcements;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidThreatFocus;

/** Observe the first stock reinforcement response and the party's real contact with the adds. */
final class AcademyRaidReinforcement068
{
	private AcademyRaidReinforcement068() { }

	private record Pursuit(boolean acquired, AcademyImpact.Settlement attack) { }

	static boolean periodic(AcademyCampaign.Recipe recipe, Skill marker, Monster boss)
	{
		return boss instanceof RaidBoss && periodicSource(recipe, marker, boss.getTemplate())
			&& boss.getKnownSkill(marker.getId()) == marker;
	}

	static boolean periodicSource(AcademyCampaign.Recipe recipe, Skill marker, NpcTemplate boss)
	{
		final var cast = recipe.setup().npcCast();
		return marker != null && cast.source() == 0 && cast.recipient() == 0
			&& cast.reflectWeapon() == null && !cast.absorbProbe() && !cast.reinforcementDefense() && !cast.raidRecovery()
			&& recipe.setup().encounter().equals("raid:stock") && marker.isPassive() && marker.getLevel() == 1
			&& marker.getId() == EpidosRaidWave.bookMarker(boss.getId())
			&& boss.getSkills().get(marker.getId()) == marker;
	}

	static AcademyCampaign.Result measurePeriodic(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster boss, Skill marker,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws Exception
	{
		final var observer = scene.left().getFirst();
		final var initialEnemies = scene.monsters();
		final String key = AcademyTactics.opponentComponentKey(observer, boss, boss, marker);
		final long start = System.nanoTime(), pulse = start + TimeUnit.MILLISECONDS.toNanos(EpidosRaidWave.PERIOD_MS);
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		if (key.isEmpty() || !scene.contains(boss) || scene.monsters().getFirst() != boss || deadline <= pulse
			|| scene.left().size() < AcademyScenarioSpec.MIN_RAID_PARTY || scene.left().size() > 9)
		{ throw new AcademyActors.Unsupported("EXACT_PERIODIC_RAID_WAVE_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			marker.getId(), -1, false, false);
		final double previousHp = boss.getMaxHp();
		final double openingHp = boss.getCurrentHp();
		final var hit = hitThatDamages(observer, boss, Math.min(pulse, start + TimeUnit.SECONDS.toNanos(4)), cancelled);
		if (hit == null || boss.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_PERIODIC_RAID_WAVE_TRIGGER_HIT"); }
		engageGuardian(observer, boss, Math.min(pulse, System.nanoTime() + TimeUnit.SECONDS.toNanos(3)), cancelled);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		respond(scene.left(), scene.monsters(), actions, java.util.Set.of(), start, pulse, knowledge, cancelled);
		while (System.nanoTime() < pulse) { AcademyNpcScenario068.pause(cancelled); }
		if (boss.isAlikeDead() || System.nanoTime() >= deadline) { throw new AcademyActors.Unsupported("EXACT_PERIODIC_RAID_WAVE_BUDGET"); }

		final int roll = new SplittableRandom(recipe.seed()).nextInt(1000);
		final double pulseHp = boss.getCurrentHp();
		final int existing = boss.getMinionList().getSpawnedMinionCount();
		final var wave = scene.spawnEpidosWave(boss, previousHp, roll);
		final var adds = wave.stream().map(Monster::getObjectId).collect(java.util.stream.Collectors.toSet());
		final var metrics = AcademyNpcScenario068.identity(boss, observer, boss);
		metrics.put("nativeRaidWaveOpeningHp", openingHp);
		metrics.put("nativeRaidWaveTriggerDamage", hit.hp());
		metrics.put("nativeRaidWaveSampleLoss", 100 * (previousHp - pulseHp) / previousHp);
		metrics.put("nativeRaidWaveRoll", (double) roll);
		metrics.put("nativeRaidWaveExisting", (double) existing);
		metrics.put("nativeRaidWaveMembers", (double) adds.size());
		metrics.put("nativeRaidWaveArrivalMs", (double) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
		final var roster = scene.monsters();
		if (!adds.isEmpty())
		{
			metrics.put("nativeRaidWaveCollectorHpBeforeResponse", observer.getCurrentHp());
			metrics.put("nativeRaidWaveCollectorDistance", observer.calculateDistance3D(boss));
			metrics.put("nativeRaidWaveCollectorAttackDisabled", observer.isAttackDisabled() ? 1d : 0d);
			metrics.put("nativeRaidWaveLivingPartyBeforeResponse", (double) scene.left().stream().filter(member -> !member.isAlikeDead()).count());
			// A native post-wave hit lets MinionList assist the boss before the party reacts to its attackers.
			final long holdDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
			final var held = hitThatDamages(observer, boss, holdDeadline, cancelled);
			final int beforeResponse = actions.size();
			respond(scene.left(), roster, actions, adds, start, deadline, knowledge, cancelled);
			final var response = actions.subList(beforeResponse, actions.size());
			metrics.put("nativeRaidWaveContacts", (double) response.stream()
				.filter(action -> adds.contains(action.targetId()) && action.hp() > 0).count());
			metrics.put("nativeRaidWaveCollectorHits", (held == null ? 0d : 1d) + response.stream().filter(action ->
				action.actorId() == observer.getObjectId() && action.targetId() == boss.getObjectId() && action.hp() > 0).count());
			metrics.put("nativeRaidWaveCollectorHoldDamage", held == null ? 0d : held.hp());
		}
		final var atom = new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), boss.getObjectId(),
			boss.getObjectId(), boss.getInstanceId(), marker.getId(), marker.getLevel(), -1, "INTRINSIC", "EpidosRaidWave", "OBSERVE",
			"ADDS", existing, existing + adds.size());
		metrics.put("nativeRaidWaveLivingAdds", (double) wave.stream().filter(member -> !member.isDead()).count());
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(player -> !player.isDead()).count(),
			(int) initialEnemies.stream().filter(enemy -> !enemy.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, List.of(atom), Map.of());
	}

	static boolean designated(AcademyCampaign.Recipe recipe, Skill marker, Monster source)
	{
		return source instanceof RaidBoss && reinforcementSource(recipe, marker, source.getId());
	}

	static boolean reinforcementSource(AcademyCampaign.Recipe recipe, Skill marker, int source)
	{
		final var cast = recipe.setup().npcCast();
		if (marker == null || !recipe.setup().encounter().equals("raid:stock")
			|| cast.source() != 0 || cast.recipient() < 0 || cast.id() != marker.getId() || cast.rank() != marker.getLevel()
			|| cast.reflectWeapon() != null || cast.absorbProbe()) { return false; }
		if (RaidReinforcements.suppliesCastSpeed(source, marker))
		{ return cast.recipient() == 0 && !cast.reinforcementDefense() && AcademyScenario066.nativeStatus(marker); }
		return marker.getLevel() == 1 && marker.isPassive()
			&& (cast.recipient() == 0 || source == RaidReinforcements.SHADOW_QUARTER.boss())
			&& RaidReinforcements.describes(source, marker.getId());
	}

	static boolean attackSpeedPhase(AcademyCampaign.Recipe recipe, Skill rank, Monster source)
	{
		final var cast = recipe.setup().npcCast();
		return source instanceof RaidBoss && RaidLowHpAttackSpeed.supplies(source.getId(), rank)
			&& recipe.setup().encounter().equals("raid:stock") && cast.source() == 0 && cast.recipient() == 0
			&& cast.id() == rank.getId() && cast.rank() == rank.getLevel() && cast.reflectWeapon() == null
			&& !cast.absorbProbe() && !cast.reinforcementDefense() && !cast.raidRecovery() && AcademyScenario066.nativeStatus(rank);
	}

	static AcademyCampaign.Result measureAttackSpeed(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster boss, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var observer = scene.left().getFirst();
		final var source = recipe.setup().npcs().getFirst();
		final String key = AcademyTactics.opponentComponentKey(observer, boss, boss, rank);
		if (key.isEmpty() || !scene.contains(boss) || scene.monsters().getFirst() != boss || boss.getLevel() != source.level()
			|| scene.left().size() < AcademyScenarioSpec.MIN_RAID_PARTY || scene.left().size() > 9)
		{ throw new AcademyActors.Unsupported("EXACT_RAID_ATTACK_SPEED_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		boss.disableCoreAI(true);
		final var hit = hitThatDamages(observer, boss, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(4)), cancelled);
		if (hit == null || boss.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_RAID_ATTACK_SPEED_TRIGGER_HIT"); }
		final var metrics = AcademyNpcScenario068.identity(boss, observer, boss);
		final double hp = boss.getCurrentHp(), maxHp = boss.getMaxHp();
		metrics.put("nativeRaidAttackSpeedTriggerDamage", hit.hp());
		metrics.put("nativeRaidAttackSpeedTriggerHpPermille", hp * 1000 / maxHp);
		final int delayBefore = boss.calculateTimeBetweenAttacks();
		final Skill requested = RaidLowHpAttackSpeed.claim(boss);
		final boolean shouldCast = RaidLowHpAttackSpeed.belowThreshold(hp, maxHp);
		if ((requested == rank) != shouldCast || requested != null && RaidLowHpAttackSpeed.claim(boss) != null)
		{ throw new AcademyActors.Unsupported("EXACT_RAID_ATTACK_SPEED_REQUEST"); }
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		if (requested != null) { atoms.addAll(accelerate(scene, observer, boss, rank, metrics, deadline, cancelled, true)); }
		final int delayAfter = boss.calculateTimeBetweenAttacks();
		if (requested == null)
		{
			atoms.add(new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), boss.getObjectId(),
				boss.getObjectId(), boss.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "RaidLowHpAttackSpeed",
				"OBSERVE", "ATTACK_INTERVAL_MS", delayBefore, delayAfter));
		}
		metrics.put("nativeRaidAttackSpeedTriggered", requested == null ? 0d : 1d);
		metrics.put("nativeRaidAttackSpeedDelayBefore", (double) delayBefore);
		metrics.put("nativeRaidAttackSpeedDelayAfter", (double) delayAfter);
		final var attack = AcademyNpcScenario068.basicAttack(observer, boss, true,
			Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3)), cancelled);
		if (attack != null) { metrics.put("nativeRaidAttackSpeedIncomingDamage", attack.hp() + attack.cp()); }
		boss.disableCoreAI(false);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		respond(scene.left(), scene.monsters(), actions, java.util.Set.of(), start, deadline, knowledge, cancelled);
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster boss, Skill marker,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws Exception
	{
		final int initiator = recipe.setup().npcCast().recipient();
		final boolean defense = recipe.setup().npcCast().reinforcementDefense();
		final boolean accelerated = RaidReinforcements.suppliesCastSpeed(boss.getId(), marker);
		final var observer = scene.left().get(initiator);
		final var key = AcademyTactics.opponentComponentKey(observer, boss, boss, marker);
		if (key.isEmpty() || !scene.contains(boss) || scene.left().size() < AcademyScenarioSpec.MIN_RAID_PARTY
			|| scene.left().size() > 9 || scene.monsters().getFirst() != boss)
		{ throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			marker.getId(), -1, false, false);
		final var initialEnemies = scene.monsters();
		final int before = initialEnemies.size();
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var actions = new ArrayList<AcademyCampaign.Action>();
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		if (initiator > 0)
		{ engageGuardian(scene.left().getFirst(), boss, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(3)), cancelled); }
		final var primary = hitThatDamages(observer, boss, Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
		if (primary == null || boss.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_TRIGGER_HIT"); }
		final long triggered = System.nanoTime();
		final int trigger = accelerated ? RaidReinforcements.FLY_QUARTER.marker() : marker.getId();
		final var phases = Arrays.stream(RaidReinforcements.values()).filter(phase -> phase.marker() == trigger && phase.ready(boss)).toList();
		if (accelerated && !phases.contains(RaidReinforcements.FLY_QUARTER))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_CAST_SPEED_PHASE"); }
		final var metrics = AcademyNpcScenario068.identity(boss, observer, boss);
		metrics.put("nativeRaidReinforcementTriggerHp", primary.hp());
		metrics.put("nativeRaidReinforcementBossHpPermille", 1000.0 * boss.getCurrentHp() / boss.getMaxHp());
		metrics.put("nativeRaidReinforcementPhases", (double) phases.size());
		final var random = new SplittableRandom(recipe.seed());
		for (var phase : phases)
		{
			final long arrival = triggered + TimeUnit.MILLISECONDS.toNanos(phase.arrival());
			if (arrival >= deadline) { throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_BUDGET"); }
			if (initiator > 0) { respond(scene.left(), scene.monsters(), actions, java.util.Set.of(), start, arrival, knowledge, cancelled); }
			while (System.nanoTime() < arrival) { AcademyNpcScenario068.pause(cancelled); }
			for (var member : phase.members(random::nextInt))
			{
				final var added = scene.addRaidReinforcement(boss, phase, member);
				metrics.put("nativeRaidReinforcementTemplate" + (scene.monsters().size() - before), (double) added.getId());
			}
			if (accelerated && phase == RaidReinforcements.FLY_QUARTER)
			{ atoms.addAll(accelerate(scene, observer, boss, marker, metrics, deadline, cancelled, false)); }
		}
		final var roster = scene.monsters();
		final boolean pursuesAttacker = phases.contains(RaidReinforcements.SHADOW_QUARTER);
		metrics.put("nativeRaidReinforcementInitiatorAtArrivalHp", observer.getCurrentHp());
		final int actionsBeforeContact = actions.size();
		if (pursuesAttacker && before < roster.size())
		{
			final var added = roster.get(before);
			final var pursuit = observePursuit(observer, added,
				Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(defense ? 7 : 4)), defense, cancelled);
			final var attack = pursuit.attack();
			if (attack != null)
			{
				metrics.put("nativeRaidReinforcementIncoming", 1d);
				metrics.put("nativeRaidReinforcementIncomingHp", attack.hp());
			}
			if (pursuit.acquired()) { metrics.put("nativeRaidReinforcementInitialHate", 1d); }
			if (defense && attack != null && attack.hp() > 0 && !observer.isAlikeDead())
			{
				final int startDefense = actions.size();
				defend(scene.left(), observer, added, actions, metrics, start,
					Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), knowledge, cancelled);
				final var defenses = actions.subList(startDefense, actions.size());
				metrics.put("nativeRaidReinforcementPeels", (double) defenses.stream().filter(action ->
					action.targetId() == added.getObjectId() && action.reason().startsWith("exact-native-aggro-switch-")).count());
				metrics.put("nativeRaidReinforcementHeals", (double) defenses.stream().filter(action ->
					action.targetId() == observer.getObjectId() && action.reason().equals("exact-native-heal-write") && action.effective() > 0).count());
			}
		}
		int contacts = 0;
		if (initiator > 0 && before < roster.size())
		{
			final var additions = roster.subList(before, roster.size()).stream().map(Monster::getObjectId).collect(java.util.stream.Collectors.toSet());
			respond(scene.left(), roster, actions, additions, start, deadline, knowledge, cancelled);
			contacts = (int) actions.stream().filter(action -> additions.contains(action.targetId()) && action.effective() > 0
				&& !action.mechanic().equals("MOVE")).count();
		}
		else
		{
			for (int i = before; i < roster.size() && System.nanoTime() < deadline; i++)
			{
				final var responder = scene.left().get((i - before) % 2 == 0 ? 5 : 3);
				if (AcademyNpcScenario068.basicAttack(responder, roster.get(i), false, deadline, cancelled) != null) { contacts++; }
			}
		}
		if (accelerated)
		{ respond(scene.left(), roster, actions, java.util.Set.of(), start, deadline, knowledge, cancelled); }
		metrics.put("nativeRaidReinforcementContacts", (double) contacts);
		metrics.put("nativeRaidReinforcementPartyActions", (double) actions.size());
		metrics.put("nativeRaidReinforcementResponseActions", (double) (actions.size() - actionsBeforeContact));
		metrics.put("nativeRaidReinforcementMembers", (double) (roster.size() - before));
		metrics.put("nativeRaidReinforcementLivingAdds", (double) roster.subList(before, roster.size()).stream().filter(member -> !member.isDead()).count());
		if (!accelerated)
		{
			atoms.add(new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), boss.getObjectId(), boss.getObjectId(),
				boss.getInstanceId(), marker.getId(), marker.getLevel(), -1, "INTRINSIC", "RaidReinforcement", "OBSERVE", "ADDS",
				before, roster.size()));
		}
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) initialEnemies.stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}

	private static List<AcademyEffectTrace.Atom> accelerate(AcademyActors scene, Player observer, Monster boss, Skill rank,
		Map<String, Double> metrics, long deadline, BooleanSupplier cancelled, boolean physical) throws InterruptedException
	{
		while ((boss.isCastingNow() || boss.isCastingSimultaneouslyNow()) && System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (System.nanoTime() >= deadline || boss.isAlikeDead() || !boss.checkDoCastConditions(rank)
			|| !rank.checkCondition(boss, boss, false, false) || !rank.getTargetList(boss, false, boss).equals(List.of(boss)))
		{ throw new AcademyActors.Unsupported(physical ? "EXACT_RAID_ATTACK_SPEED_CONDITION" : "EXACT_RAID_CAST_SPEED_CONDITION"); }
		final var encounter = new java.util.HashSet<org.l2jmobius.gameserver.model.actor.Creature>(scene.left());
		encounter.addAll(scene.monsters());
		final double before = physical ? boss.getPAtkSpd() : boss.getMAtkSpd();
		final var old = boss.getEffectList().getBuffInfoBySkillId(rank.getId());
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), boss, boss, rank, java.util.Set.copyOf(encounter),
			AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(boss, List.of(boss, observer), physical ? "ACADEMY_RAID_ATTACK_SPEED" : "ACADEMY_RAID_CAST_SPEED",
				() -> boss.doCast(rank));
			while (!trace.primaryCastFinished() && !boss.isAlikeDead() && System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			final var fresh = boss.getEffectList().getBuffInfoBySkillId(rank.getId());
			final double after = physical ? boss.getPAtkSpd() : boss.getMAtkSpd();
			final var evidence = trace.atoms();
			if (!trace.primaryCastFinished() || fresh == old || !AcademyScenario066.statusActive(fresh, boss, rank.getId(), rank.getLevel())
				|| after <= before || evidence.stream().noneMatch(atom -> atom.targetId() == boss.getObjectId() && atom.handler().equals("Buff")))
			{ throw new AcademyActors.Unsupported(physical ? "EXACT_RAID_ATTACK_SPEED_WITHOUT_NATIVE_WRITE" : "EXACT_RAID_CAST_SPEED_WITHOUT_NATIVE_WRITE"); }
			final var key = physical ? "nativeRaidAttackSpeed" : "nativeRaidCastSpeed";
			metrics.put(key + "Before", before);
			metrics.put(key + "After", after);
			return evidence;
		}
	}

	private static Pursuit observePursuit(Player target, Monster add, long deadline, boolean requireDamage, BooleanSupplier cancelled)
		throws InterruptedException
	{
		if (target.isAlikeDead()) { return new Pursuit(false, null); }
		boolean acquired = false;
		boolean started = false;
		AcademyImpact.Settlement settled = null;
		while (System.nanoTime() < deadline && !add.isAlikeDead() && !target.isAlikeDead())
		{
			try (var receipt = AcademyImpact.openOpponentBasic(target.getNativeWorkOwner(), add))
			{
				if (!started)
				{
					PlayerNativeWork.run(add, List.of(target), "ACADEMY_RAID_ADD_PURSUIT", () ->
					{
						add.addDamageHate(target, 0, 10000);
						add.setRunning();
						add.getAI().setIntention(Intention.ATTACK, target);
					});
					started = true;
					acquired = add.getMostHated() == target;
				}
				while (receipt.settlement() == null && System.nanoTime() < deadline && !add.isAlikeDead() && !target.isAlikeDead())
				{ AcademyNpcScenario068.pause(cancelled); }
				if (receipt.settlement() != null) { settled = receipt.settlement(); }
				if (settled != null && (!requireDamage || settled.hp() > 0)) { break; }
			}
		}
		return new Pursuit(acquired, settled);
	}

	private static void engageGuardian(Player guardian, Monster boss, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final var aggression = AcademyTactics.trainingSkill(guardian, 28);
		if (aggression == null || aggression.isDamage() || !PhantomCombatSkillSafety.supportsNpcAggro(aggression, guardian.isTransformed()))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_GUARDIAN_SKILL"); }
		PlayerNativeWork.run(guardian, List.of(boss), "ACADEMY_RAID_GUARDIAN_ENGAGE", () ->
		{
			guardian.setTarget(boss);
			guardian.useMagic(aggression, false, false);
		});
		while (boss.getMostHated() != guardian && !guardian.isAlikeDead() && !boss.isAlikeDead() && System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (boss.getMostHated() != guardian || guardian.isAlikeDead())
		{ throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_GUARDIAN_ENGAGEMENT"); }
	}

	static void respond(List<Player> party, List<Monster> enemies, List<AcademyCampaign.Action> actions, java.util.Set<Integer> additions,
		long start, long deadline, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		respond(party, enemies, actions, additions, start, deadline, knowledge, cancelled, null);
	}

	static int respond(List<Player> party, List<Monster> enemies, List<AcademyCampaign.Action> actions, java.util.Set<Integer> additions,
		long start, long deadline, AcademyKnowledge knowledge, BooleanSupplier cancelled, Predicate<Player> observeAttack) throws InterruptedException
	{
		final var pending = new LinkedHashMap<Player, AcademyActions.Pending>();
		final var observed = new HashSet<Player>();
		final Monster first = enemies.isEmpty() ? null : enemies.getFirst();
		final var raidAdds = first instanceof RaidBoss ? enemies.stream()
			.filter(enemy -> additions.contains(enemy.getObjectId()) && enemy.getLeader() == first).toList() : List.<Monster>of();
		int focusId = 0;
		int observedAttacks = 0;
		try
		{
			while (System.nanoTime() < deadline && actions.size() < AcademyCampaign.MAX_EPISODE_ACTIONS - party.size())
			{
				for (var it = pending.entrySet().iterator(); it.hasNext();)
				{
					final var entry = it.next();
					final var receipt = entry.getValue().poll();
					if (receipt == null) { continue; }
					it.remove();
					final boolean tracked = observed.remove(entry.getKey());
					if (receipt.verified()) { actions.add(AcademyCampaign.Action.from(receipt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))); }
					if (tracked && receipt.verified() && receipt.skillId() == 0 && receipt.hp() > 0
						&& receipt.actorId() == entry.getKey().getObjectId() && observeAttack.test(entry.getKey())) { observedAttacks++; }
				}
				if (enemies.stream().noneMatch(enemy -> (additions.isEmpty() || additions.contains(enemy.getObjectId())) && !enemy.isAlikeDead())) { break; }
				final var pressure = enemies.stream().filter(enemy -> additions.contains(enemy.getObjectId()) && !enemy.isAlikeDead()
					&& enemy.getMostHated() instanceof Player victim && !victim.isAlikeDead() && party.contains(victim)).toList();
				final Monster focused;
				if (raidAdds.isEmpty()) { focused = null; }
				else
				{
					final var incoming = new LinkedHashMap<Player, List<Integer>>();
					for (var add : raidAdds)
					{
						if (!add.isAlikeDead() && add.hasAI() && add.getAI().getIntention() == Intention.ATTACK
							&& add.getAI().getAttackTarget() instanceof Player victim)
						{ incoming.computeIfAbsent(victim, _ -> new ArrayList<>()).add(add.getObjectId()); }
					}
					final var victims = party.stream().filter(member -> !member.isAlikeDead()).map(member ->
					{
						final int hp = Math.clamp((int) Math.round(100 * member.getCurrentHp() / member.getMaxHp()), 0, 100);
						return new PhantomRaidThreatFocus.Victim(Integer.toString(member.getObjectId()), hp,
							member == party.getFirst(), incoming.getOrDefault(member, List.of()));
					}).toList();
					focusId = PhantomRaidThreatFocus.focus(focusId, PhantomRaidThreatFocus.attackers(victims, first.getObjectId(), 8));
					final int chosen = focusId;
					focused = raidAdds.stream().filter(add -> add.getObjectId() == chosen).findFirst().orElse(null);
				}
				for (var member : party)
				{
					if (pending.containsKey(member) || member.isAlikeDead()) { continue; }
					final List<Monster> candidates;
					if (raidAdds.isEmpty()) { candidates = member == party.getFirst() || pressure.isEmpty() ? enemies : pressure; }
					else if (!first.isAlikeDead() && (member == party.getFirst() || focused == null)) { candidates = List.of(first); }
					else { candidates = focused == null ? enemies : List.of(focused); }
					final boolean tracked = observeAttack != null && observeAttack.test(member);
					final var action = AcademyActions.chooseAndDispatch(member, party, candidates, false, 1, knowledge);
					if (action != null)
					{
						pending.put(member, action);
						if (tracked) { observed.add(member); }
					}
				}
				AcademyNpcScenario068.pause(cancelled);
			}
		}
		finally { pending.values().forEach(AcademyActions.Pending::close); }
		return observedAttacks;
	}

	private static void defend(List<Player> party, Player victim, Monster add, List<AcademyCampaign.Action> actions, Map<String, Double> metrics,
		long start, long deadline, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var guardian = party.getFirst();
		metrics.put("nativeRaidDefenseGuardianHp", guardian.getCurrentHp());
		metrics.put("nativeRaidDefenseVictimDeficit", Math.max(0, victim.getMaxRecoverableHp() - victim.getCurrentHp()));
		final var pending = new ArrayList<AcademyActions.Pending>(2);
		boolean peeled = false;
		boolean healing = false;
		try
		{
			while (System.nanoTime() < deadline && !victim.isAlikeDead() && actions.size() < AcademyCampaign.MAX_EPISODE_ACTIONS - 2)
			{
				for (var it = pending.iterator(); it.hasNext();)
				{
					final var receipt = it.next().poll();
					if (receipt == null) { continue; }
					it.remove();
					if (receipt.verified()) { actions.add(AcademyCampaign.Action.from(receipt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))); }
				}
				if (peeled && healing && pending.isEmpty()) { return; }
				if (!peeled)
				{
					final var peel = AcademyActions.defendAgainst(guardian, victim, add, knowledge);
					if (peel != null) { pending.add(peel); peeled = true; }
				}
				if (!healing)
				{
					for (var healer : party)
					{
						if (healer == guardian) { continue; }
						final var recovery = AcademyActions.recoverFromThreat(healer, victim, knowledge);
						if (recovery != null) { pending.add(recovery); healing = true; break; }
					}
				}
				AcademyNpcScenario068.pause(cancelled);
			}
		}
		finally
		{
			metrics.put("nativeRaidDefensePeelDispatched", peeled ? 1d : 0d);
			metrics.put("nativeRaidDefenseHealDispatched", healing ? 1d : 0d);
			pending.forEach(AcademyActions.Pending::close);
		}
	}

	static AcademyImpact.Settlement hitThatDamages(Player observer, Monster boss, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		while (System.nanoTime() < deadline)
		{
			if (!observer.isAttackDisabled())
			{
				final var attack = AcademyNpcScenario068.basicAttack(observer, boss, false, deadline, cancelled);
				if (attack != null && attack.hp() > 0) { return attack; }
			}
			AcademyNpcScenario068.pause(cancelled);
		}
		return null;
	}
}
