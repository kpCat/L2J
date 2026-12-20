/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.DoubleSupplier;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32C;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.LocalRuntimeShutdown;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.BasicAttackReceipt;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerLinkedAttackEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.CastIdentity;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.SkillDamage;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** Capped empirical correction for witnessed native combat outcomes. */
public final class PhantomCombatExperience
{
	private static final System.Logger LOGGER = System.getLogger(PhantomCombatExperience.class.getName());
	private static final int FORMAT = 1;
	private static final int CONTEXT_LIMIT = 16000;
	private static final int RECEIPT_LIMIT = 8192;
	private static final int PROFILE_LIMIT = 32;
	private static final int ACTIVE_LIMIT = 256;
	private static final int PARTY_HEAL_ROUTE = 4;
	static final int PVP_DAMAGE_ROUTE = 5;
	private static final int NPC_SLEEP_ROUTE = 6;
	private static final int PVP_SLEEP_ROUTE = 7;
	private static final int NPC_PERIODIC_ROUTE = 8;
	static final int SSQ_DAMAGE_ROUTE = 11;
	static final int RIFT_DAMAGE_ROUTE = 12;
	static final int KAMALOKA_DAMAGE_ROUTE = 13;
	private static final long HALF_LIFE = 7 * 24 * 60 * 60 * 1000L;
	private static final int MIN_EFFECTIVE_OBSERVATIONS = 8;
	static final double MAX_EXPLORATION_GAP = 0.10;
	private static final double EXPLORATION_RATE = 0.05;
	private static final int MAX_BYTES = 16 * 1024 * 1024;
	static final long MAX_ACTION_NANOS = 8_000_000_000L;
	private static volatile PhantomCombatExperience _active;

	record Context(int route, int clazz, int gear, int targetArchetype, int targetGear, int ownResources, int situation)
	{
		static Context pvpDamage(int clazz, int gear, int ownResources, int situation, PhantomOpponentObservation opponent)
		{
			return new Context(PVP_DAMAGE_ROUTE, clazz, gear, opponent.classId(), opponent.weaponGrade() * 8 + opponent.armorGrade(),
				ownResources, situation);
		}

		Context sleepSequence(boolean escape)
		{
			// Keep ordinary, individual and Party PvE contexts distinct in the v1 situation field.
			final int continuation = situation * 16 + route * 2 + (escape ? 1 : 0);
			return new Context(route == PVP_DAMAGE_ROUTE ? PVP_SLEEP_ROUTE : NPC_SLEEP_ROUTE, clazz, gear,
				targetArchetype, targetGear, ownResources, continuation);
		}

		Context periodicDamage()
		{
			return new Context(NPC_PERIODIC_ROUTE, clazz, gear, targetArchetype, targetGear, ownResources, situation * 8 + route);
		}
	}

	private record Key(Context context, int skill, int rank, long definition, int previous)
	{
	}

	private record Episode(UUID boot, int actor, long epoch, Target target)
	{
	}

	private record Sample(Episode episode, int skill, int rank, int precedingSkill)
	{
	}

	record ShotTrial(org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot mode, double expected,
		PhantomCombatKnowledge.Context context, BooleanSupplier impactEligible) { }
	private record Accepted(long profile, Episode episode, Key key, int classIndex, int weapon, double estimate,
		long priorReceipt, long submittedNanos, CastIdentity cast, boolean experimental, PhantomCombatKnowledge.Context shadow,
		int decisionShots, double targetHp, ShotTrial shot, Consumer<SkillDamage> matchedReceipt, boolean paidSimReceipt, boolean ordinaryCast)
	{
	}

	record ExplorationCandidate(int skill, int rank, long definition, double gap) { }

	enum ExplorationEvent
	{
		NO_FRAME, NO_OPENING, UNSAFE, DEADLINE, NO_ALTERNATIVE, NOT_READY, UTILITY_GAP,
		CONFIDENT, COOLDOWN, ELIGIBLE, RANDOM_SKIP, SELECTED, CAST_BOUND, CAST_UNBOUND, OUTCOME, UNKNOWN_RECEIPT
	}

	private record Previous(Episode episode, int skill, long time)
	{
	}

	private sealed interface QueuedOutcome permits ObservedOutcome, SettledCast { }

	record ObservedOutcome(long profile, int actor, long epoch, Target recipient, Context context, int skill, int rank,
		long definition, double expected, double observed, long nanos, long millis) implements QueuedOutcome
	{
	}

	private record SettledCast(DamageReceipt receipt, PhantomOrdinaryActionForecast.Projection ordinary,
		long nanos, long millis) implements QueuedOutcome { }

	record PartyHealContext(long epoch, Target patient, Context context)
	{
	}

	private record Stats(double count, double mean, double squares, long updatedAt)
	{
		double weight(long now)
		{
			return count * Math.pow(0.5, Math.max(0, now - updatedAt) / (double) HALF_LIFE);
		}

		Stats add(double value, long now)
		{
			final double weight = weight(now);
			return new Stats(Math.min(256, weight + 1), mean + (value - mean) / (weight + 1),
				squares + (value * value - squares) / (weight + 1), Math.max(updatedAt, now));
		}

		double residual(long now)
		{
			return checkpointResidual(count, mean, squares, updatedAt, now);
		}
	}

	static double checkpointResidual(double count, double mean, double squares, long updatedAt, long now)
	{
		final double weight = count * Math.pow(0.5, Math.max(0, now - updatedAt) / (double) HALF_LIFE);
		if (weight < MIN_EFFECTIVE_OBSERVATIONS) { return 0; }
		final double variance = Math.max(0, squares - mean * mean);
		return Math.clamp(mean * weight / (weight + 12) / (1 + variance), -0.15, 0.15);
	}

	private final Path _directory;
	private PhantomCombatKnowledgeShadow _shadow;
	private final boolean _linkedAttacks;
	private final UUID _boot = UUID.randomUUID();
	private final java.util.SplittableRandom _random = new java.util.SplittableRandom(_boot.getLeastSignificantBits());
	private final Map<Key, Stats> _shared = new LinkedHashMap<>();
	private final Map<Long, Map<Key, Stats>> _personal = new LinkedHashMap<>();
	private final Map<Sample, Boolean> _samples = new LinkedHashMap<>();
	private final LinkedHashMap<Integer, Accepted> _accepted = new LinkedHashMap<>();
	private final Map<Integer, Previous> _previous = new LinkedHashMap<>();
	private final Map<Integer, Previous> _previousHeal = new LinkedHashMap<>();
	private final ConcurrentLinkedQueue<QueuedOutcome> _outcomes = new ConcurrentLinkedQueue<>();
	private final AtomicInteger _queuedOutcomes = new AtomicInteger();
	private final java.util.concurrent.atomic.LongAdder _droppedOutcomes = new java.util.concurrent.atomic.LongAdder();
	private final Map<Long, Long> _explored = new LinkedHashMap<>();
	private final AtomicLongArray _explorationEvents = new AtomicLongArray(ExplorationEvent.values().length);
	private int _personalCount;
	private long _revision;
	private long _savedRevision;
	private long _experiments;
	private ScheduledFuture<?> _checkpoint;
	private boolean _currentValid;
	private boolean _finished;

	record LegacySelection(byte[] bytes, String name, boolean invalid) { }

	public PhantomCombatExperience(Path directory)
	{
		this(directory, null);
	}

	PhantomCombatExperience(Path directory, PhantomCombatKnowledgeShadow shadow)
	{
		_directory = directory.toAbsolutePath().normalize();
		_shadow = shadow;
		_linkedAttacks = Boolean.getBoolean("phantom.combat.knowledgeV2.linkedAttacks");
	}

	public static synchronized void start(Path datapack)
	{
		if (_active == null) { AcademyTactics.start(datapack); }
		if (_active != null || !Boolean.parseBoolean(System.getProperty("phantom.combat.adaptive", "true"))) { return; }
		final var memory = new PhantomCombatExperience(datapack.resolve("data/phantoms/combat/learned"));
		final var selected = memory.loadSelected();
		try { memory._shadow = PhantomCombatKnowledgeShadow.open(datapack, memory._boot, selected, memory._savedRevision); }
		catch (IOException | RuntimeException e) { PhantomCombatKnowledgeShadow.refused(memory._boot, e); }
		memory._checkpoint = ThreadPool.scheduleAtFixedRate(memory::checkpoint, 60_000, 60_000);
		if (memory._checkpoint == null && memory._shadow != null)
		{
			memory._shadow.schedulerUnavailable(memory._savedRevision);
			memory._shadow = null;
		}
		_active = memory;
		final String v2 = memory.shadowAccepting() ? "ACTIVE" : Boolean.getBoolean("phantom.combat.knowledgeV2.shadow") ? "REFUSED" : "OFF";
		final String academy = AcademyTactics.live() != null ? "LOADED" : Boolean.getBoolean("phantom.academy.consume") ? "REFUSED" : "OFF";
		LOGGER.log(System.Logger.Level.INFO, "Combat knowledge boot=" + memory._boot + " v2=" + v2 + " academy=" + academy);
	}

	public static void stop() { stop(LocalRuntimeShutdown::finalKnowledgeSaveFailed); }

	static synchronized void stop(Runnable failed)
	{
		AcademyTactics.stop();
		final var memory = _active;
		if (memory == null) { return; }
		_active = null;
		if (memory._checkpoint != null) { memory._checkpoint.cancel(false); }
		if (memory._shadow != null) { memory._shadow.stopAdmission(); }
		if (!memory.finish()) { failed.run(); }
	}

	static PhantomCombatExperience active() { return _active; }

	/** Native 041 ordinary attacks are optional V2 observations with no V1 tactical update. */
	public record BasicAttack(PhantomCombatKnowledge.Episode episode, long profile, PhantomCombatKnowledge.Skill action,
		PhantomCombatKnowledge.Context context, double expected, int weaponObjectId, boolean critical, boolean soulshot,
		int ammunitionId, int ammunitionSpent, Runnable matchedReceipt, PhantomOrdinaryActionForecast.Projection ordinary) { }

	public static boolean observesBasicAttacks()
	{
		final var memory = _active;
		return memory != null && memory.shadowAccepting();
	}

	public static BasicAttack captureBasicAttack(Player actor, Monster target, Target recipient, long epoch, long profile,
		WeaponType family, List<Item> equipment, Item ammunition, boolean critical, boolean soulshot)
	{
		final var memory = _active;
		if (memory == null || !memory.shadowAccepting() || epoch <= 0 || profile <= 0 || recipient.spawnGeneration() <= 0) { return null; }
		final var weapon = actor.getActiveWeaponInstance();
		final var template = actor.getActiveWeaponItem();
		if (weapon == null || template == null) { return null; }
		final Runnable matchedReceipt = PhantomTacticalDecision.matchedBasicReceipt(actor, target, weapon.getObjectId(), soulshot, ammunition);
		final var ordinary = PhantomTacticalDecision.ordinaryBasicLaunch(actor, target, soulshot, ammunition);
		if (soulshot && matchedReceipt == null && ordinary == null) { return null; }
		final int weaponId = weapon.getId();
		final int level = actor.getLevel();
		final int situation = template.getCrystalType().getLevel() | (family.ordinal() << 3)
			| (Math.min(255, (int) actor.calculateDistance3D(target) / 25) << 8) | (critical ? 1 << 16 : 0) | (soulshot ? 1 << 17 : 0);
		int equipmentTraits = 1;
		for (Item item : equipment) { equipmentTraits = 31 * equipmentTraits + (item == null ? 0 : item.getId()); }
		final int resources = actor.getCurrentHpPercent() / 10 * 16 + actor.getCurrentMpPercent() / 10;
		final var context = new PhantomCombatKnowledge.Context(PhantomCombatKnowledge.GRADED_TRAINING_ROUTE, actor.getActiveClass(),
			level, weaponId, target.getId(), PhantomCombatKnowledge.UNKNOWN, resources, situation,
			PhantomCombatContextCatalog.captureEffects(actor, null), null, 0, level, equipmentTraits, PhantomCombatKnowledge.Acquisition.OTHER_NATIVE);
		final double expected = soulshot ? Formulas.calcTrainingPhysicalDamage(actor, target, null, critical, true)
			: Formulas.calcTrainingBasicDamage(actor, target, critical);
		if (!(expected > 0) || !Double.isFinite(expected)) { return null; }
		final var episode = new PhantomCombatKnowledge.Episode(memory._boot, actor.getObjectId(), epoch,
			recipient.objectId(), recipient.instanceId(), recipient.spawnGeneration());
		// Distinct native definition version. Item, actual grade and family use stock identity.
		final long definition = 0x0414e4100000000L | Integer.toUnsignedLong(weaponId);
		return new BasicAttack(episode, profile, PhantomCombatKnowledge.Skill.basicAttack(definition), context, expected,
			weapon.getObjectId(), critical, soulshot, ammunition == null ? 0 : ammunition.getId(), ammunition == null ? 0 : 1,
			matchedReceipt, ordinary);
	}

	public static boolean accepts(BasicAttack action)
	{
		final var memory = _active;
		return memory != null && memory.shadowAccepting() && action.episode().boot().equals(memory._boot);
	}

	public static boolean observeBasicAttack(BasicAttackReceipt receipt)
	{
		final var action = receipt.action();
		final double hp = receipt.hp();
		final var memory = _active;
		if (memory == null || memory._shadow == null || !action.episode().boot().equals(memory._boot) || !(hp > 0) || hp > Float.MAX_VALUE)
		{ return false; }
		if (action.matchedReceipt() != null) { action.matchedReceipt().run(); }
		if (action.ordinary() != null) { return true; }
		// Paid SIM proof is attributed separately. It must never seed the uncharged V2 basic model.
		if (action.soulshot()) { return true; }
		return memory._shadow.offer(PhantomCombatKnowledge.Sample.nativeDamage(action.episode(), action.profile(),
			action.action(), action.context(), action.expected(), hp, System.currentTimeMillis()));
	}

	public static void settleOrdinaryBasic(BasicAttack action, Player actor, Monster target, double hp, boolean miss)
	{
		final var forecast = action.ordinary();
		if (forecast == null || !forecast.basicSettled(actor, target, miss)) { return; }
		final double expected = action.critical() ? forecast.critical() : forecast.stock();
		offerOrdinaryAction(forecast, action.episode(), action.profile(), expected, hp, miss);
	}

	static void offerOrdinaryAction(PhantomOrdinaryActionForecast.Projection forecast, PhantomCombatKnowledge.Episode episode,
		long profile, double expected, double hp, boolean miss)
	{
		final var memory = _active;
		if (memory == null || memory._shadow == null || !episode.boot().equals(memory._boot)
			|| forecast.advisor() != memory.nativeAdvisor()) { return; }
		if (miss ? hp != 0 : !decisionRatio(hp, expected))
		{
			forecast.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.REFUSED);
			return;
		}
		forecast.advisor().action(miss ? PhantomNativeCombatAdvisor.ActionEvent.MISS : PhantomNativeCombatAdvisor.ActionEvent.HIT);
		if (memory._shadow.offer(PhantomCombatKnowledge.Sample.nativeAction(episode, profile, forecast.query(), expected, hp, miss,
			System.currentTimeMillis())))
		{
			forecast.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.ADMITTED);
			forecast.advisor().actionReceipt(episode, profile, forecast, hp, miss);
		}
	}

	public record LinkedAttack(PhantomCombatKnowledge.NativeLink provenance, PlayerLinkedAttackEvidence.Identity identity, PhantomCombatKnowledge.Episode episode,
		PhantomCombatKnowledge.Skill action, PhantomCombatKnowledge.Context context, double expected, boolean critical) { }

	public static boolean observesLinkedAttacks()
	{
		final var memory = _active;
		return memory != null && memory._linkedAttacks && memory.shadowAccepting();
	}

	public static LinkedAttack captureLinkedAttack(Player owner, Creature actor, Monster target, PlayerLinkedAttackEvidence.Identity identity,
		PhantomCombatKnowledge.Subject subject, PhantomCombatStockLoadout.Capture loadout, boolean critical, Skill skill)
	{
		final var memory = _active;
		if (memory == null || !memory._linkedAttacks || !memory.shadowAccepting()) { return null; }
		final double expected;
		if (skill == null) { expected = Formulas.calcTrainingBasicDamage(actor, target, critical); }
		else
		{
			final var mechanics = PhantomNativeCombatCapability.targetBound(PhantomNativeCombatCapability.mechanics(skill), actor.getLevel(), target.getLevel());
			if (mechanics == null || !PhantomNativeCombatCapability.magicLevelReady(mechanics, actor.getLevel(), target.getLevel())) { return null; }
			expected = PhantomTacticalDecision.plainDirectDamage(skill.isMagic(), skill.isMagic() ? actor.getMAtk(target, skill) : actor.getPAtk(target),
				mechanics.power(), Math.max(1, skill.isMagic() ? target.getMDef(actor, skill) : target.getPDef(actor)));
		}
		if (!(expected > 0) || !Double.isFinite(expected)) { return null; }
		final var variant = loadout.variant();
		final int situation = variant.grade().getLevel() | (variant.family().ordinal() << 3)
			| (Math.min(255, (int) actor.calculateDistance3D(target) / 25) << 8) | (critical ? 1 << 16 : 0);
		final String compound = identity.template() + "/" + identity.level() + "/" + identity.activationId() + "/" + identity.activationRank();
		final int equipment = (int) PhantomCombatScalarTraining.definition(loadout.equipment() + "/" + compound);
		final int resources = actor.getCurrentHpPercent() / 10 * 16 + actor.getCurrentMpPercent() / 10;
		final int level = owner.getLevel();
		final var context = subject.in(new PhantomCombatKnowledge.Context(PhantomCombatKnowledge.GRADED_TRAINING_ROUTE, owner.getActiveClass(),
			level, variant.itemId(), target.getId(), PhantomCombatKnowledge.UNKNOWN, resources, situation, PhantomCombatKnowledge.Effects.EMPTY,
			null, 0, level, equipment, PhantomCombatKnowledge.Acquisition.OTHER_NATIVE));
		final String rank = skill == null ? "basic" : skill.getId() + ":" + skill.getLevel();
		final long definition = PhantomCombatScalarTraining.definition("042/native/" + rank + "/" + subject + "/" + variant.itemId() + "/" + compound);
		final var action = skill == null ? PhantomCombatKnowledge.Skill.basicAttack(definition) : new PhantomCombatKnowledge.Skill(skill.getId(), skill.getLevel(), definition);
		final var provenance = new PhantomCombatKnowledge.NativeLink(memory._boot, identity.profile(), identity.owner(), identity.linked(),
			identity.generation(), identity.template(), identity.level(), identity.activationId(), identity.activationRank(), identity.issued(), subject);
		final var episode = provenance.episode(identity.actor(), identity.epoch(), identity.target().objectId(), identity.target().instanceId(),
			identity.target().spawnGeneration(), action);
		final double forecast = actor instanceof org.l2jmobius.gameserver.model.actor.Summon summon
			? AcademyTactics.linkedForecast(AcademyTactics.live(), owner, summon, target, skill, critical, expected) : expected;
		return new LinkedAttack(provenance, identity, episode, action, context, forecast, critical);
	}

	public static boolean accepts(LinkedAttack action)
	{
		final var memory = _active;
		return memory != null && memory._linkedAttacks && memory.shadowAccepting() && memory._boot.equals(action.provenance().serverBoot());
	}

	public static boolean observeLinkedAttack(PlayerLinkedAttackEvidence.Receipt receipt)
	{
		final var memory = _active;
		final var action = receipt.action();
		if (memory == null || memory._shadow == null || !memory._linkedAttacks || !memory._boot.equals(action.provenance().serverBoot())
			|| !(receipt.hp() > 0) || receipt.hp() > Float.MAX_VALUE)
		{ return false; }
		return memory._shadow.offer(PhantomCombatKnowledge.Sample.nativeLinkedDamage(action.episode(), action.provenance(),
			action.action(), action.context(), action.expected(), receipt.hp(), System.currentTimeMillis()));
	}

	PhantomCombatKnowledge.Context shadowContext(Player actor, Skill skill, Context stock)
	{
		return shadowAccepting() ? _shadow.capture(actor, skill, stock) : null;
	}

	PhantomNativeCombatAdvisor nativeAdvisor()
	{
		return _shadow == null ? null : _shadow.advisor();
	}

	private boolean shadowAccepting() { return _shadow != null && _shadow.accepting(); }

	static PartyHealContext partyHealContext(Player caster, Player patient, int wounded)
	{
		final var actorOwner = caster.getNativeWorkOwner();
		final var patientOwner = patient.getNativeWorkOwner();
		if (actorOwner == null || patientOwner == null || !actorOwner.isCurrent() || !patientOwner.isCurrent()
			|| actorOwner.sealed() || patientOwner.sealed() || actorOwner.epoch() <= 0 || patientOwner.epoch() <= 0)
		{
			return null;
		}
		final var weapon = caster.getActiveWeaponItem();
		final var patientWeapon = patient.getActiveWeaponItem();
		final int resources = bucket(caster.getCurrentHp(), caster.getMaxHp()) * 4 + bucket(caster.getCurrentMp(), caster.getMaxMp());
		final int distance = Math.min(3, (int) (caster.calculateDistance2D(patient) / 200));
		final int situation = (caster.isInCombat() ? 1 : 0) + distance * 2 + bucket(patient.getCurrentHp(), patient.getMaxHp()) * 8 + Math.min(3, wounded) * 32;
		// Managed ally epochs are distinct from positive NPC spawn generations in the existing checkpoint.
		final var target = new Target(patient.getObjectId(), patient.getInstanceId(), -patientOwner.epoch());
		return new PartyHealContext(actorOwner.epoch(), target, new Context(PARTY_HEAL_ROUTE, caster.getActiveClass(),
			weapon == null ? 0 : weapon.getCrystalType().getLevel(), patient.getActiveClass(),
			patientWeapon == null ? 0 : patientWeapon.getCrystalType().getLevel(), resources, situation));
	}

	private static int bucket(double current, double maximum)
	{
		return Math.clamp((int) (4 * current / Math.max(1, maximum)), 0, 3);
	}

	void queueOutcome(ObservedOutcome outcome)
	{
		final boolean validRoute = switch (outcome.context().route())
		{
			case PARTY_HEAL_ROUTE -> outcome.recipient().spawnGeneration() < 0;
			case PVP_DAMAGE_ROUTE, PVP_SLEEP_ROUTE -> outcome.recipient().spawnGeneration() == 0;
			case NPC_SLEEP_ROUTE, NPC_PERIODIC_ROUTE -> outcome.recipient().spawnGeneration() > 0;
			default -> false;
		};
		if (outcome.profile() <= 0 || outcome.epoch() <= 0 || !validRoute || !(outcome.observed() > 0) || !(outcome.expected() > 0)
			|| !Double.isFinite(outcome.observed()) || !Double.isFinite(outcome.expected())) { return; }
		queue(outcome);
	}

	private void queue(QueuedOutcome outcome)
	{
		if (_queuedOutcomes.incrementAndGet() > ACTIVE_LIMIT)
		{
			_queuedOutcomes.decrementAndGet();
			_droppedOutcomes.increment();
			return;
		}
		_outcomes.offer(outcome);
	}

	private void drainOutcomes(int limit)
	{
		for (int i = 0; i < limit; i++)
		{
			final var entry = _outcomes.poll();
			if (entry == null) { return; }
			_queuedOutcomes.decrementAndGet();
			if (entry instanceof SettledCast cast)
			{
				observe(cast.receipt(), cast.nanos(), cast.millis(), true, cast.ordinary());
				continue;
			}
			final var outcome = (ObservedOutcome) entry;
			final var episode = new Episode(_boot, outcome.actor(), outcome.epoch(), outcome.recipient());
			int preceding = 0;
			if (outcome.context().route() == PARTY_HEAL_ROUTE)
			{
				final var last = _previousHeal.get(outcome.actor());
				if (last != null && outcome.nanos() <= last.time()) { continue; }
				preceding = previous(_previousHeal, episode, outcome.nanos());
				_previousHeal.put(outcome.actor(), new Previous(episode, outcome.skill(), outcome.nanos()));
				trim(_previousHeal, ACTIVE_LIMIT);
			}
			final double residual = Math.clamp(outcome.observed() / outcome.expected() - 1, -0.50, 0.50);
			final var key = new Key(outcome.context(), outcome.skill(), outcome.rank(), outcome.definition(),
				preceding == outcome.skill() ? 0 : preceding);
			recordOutcome(outcome.profile(), episode, key, residual, outcome.millis());
		}
	}

	synchronized void consumeObservedOutcomes()
	{
		if (_queuedOutcomes.get() > 0) { drainOutcomes(8); }
	}

	synchronized double partyHealMultiplier(long profile, Player caster, Skill skill, PartyHealContext context, long definition)
	{
		drainOutcomes(8);
		return multiplier(profile, caster.getObjectId(), context.epoch(), context.patient(), context.context(),
			skill.getId(), skill.getLevel(), definition, System.nanoTime(), System.currentTimeMillis());
	}

	void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast)
	{
		accept(profile, actor, epoch, target, context, skill, rank, definition, classIndex, weapon, estimate, priorReceipt, now, cast, false);
	}

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast, boolean experimental)
	{
		accept(profile, actor, epoch, target, context, skill, rank, definition, classIndex, weapon, estimate, priorReceipt, now,
			cast, experimental, null);
	}

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast,
		boolean experimental, PhantomCombatKnowledge.Context shadow)
	{
		accept(profile, actor, epoch, target, context, skill, rank, definition, classIndex, weapon, estimate, priorReceipt,
			now, cast, experimental, shadow, -1, 0, null);
	}

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast,
		boolean experimental, PhantomCombatKnowledge.Context shadow, int decisionShots, double targetHp)
	{
		accept(profile, actor, epoch, target, context, skill, rank, definition, classIndex, weapon, estimate, priorReceipt,
			now, cast, experimental, shadow, decisionShots, targetHp, null);
	}

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast,
		boolean experimental, PhantomCombatKnowledge.Context shadow, int decisionShots, double targetHp, ShotTrial shot)
	{
		accept(profile, actor, epoch, target, context, skill, rank, definition, classIndex, weapon, estimate, priorReceipt,
			now, cast, experimental, shadow, decisionShots, targetHp, shot, null, false);
	}

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast,
		boolean experimental, PhantomCombatKnowledge.Context shadow, int decisionShots, double targetHp, ShotTrial shot,
		Consumer<SkillDamage> matchedReceipt, boolean paidSimReceipt)
	{
		accept(profile, actor, epoch, target, context, skill, rank, definition, classIndex, weapon, estimate, priorReceipt, now, cast,
			experimental, shadow, decisionShots, targetHp, shot, matchedReceipt, paidSimReceipt, false);
	}

	synchronized void accept(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, int classIndex, int weapon, double estimate, long priorReceipt, long now, CastIdentity cast,
		boolean experimental, PhantomCombatKnowledge.Context shadow, int decisionShots, double targetHp, ShotTrial shot,
		Consumer<SkillDamage> matchedReceipt, boolean paidSimReceipt, boolean ordinaryCast)
	{
		if (cast == null || profile <= 0 || epoch <= 0 || target.spawnGeneration() <= 0 || !(estimate > 0) || !Double.isFinite(estimate)) { return; }
		final var episode = new Episode(_boot, actor, epoch, target);
		final int previous = previous(_previous, episode, now);
		abandonReceipt(_accepted.put(actor, new Accepted(profile, episode, new Key(context, skill, rank, definition, previous),
			classIndex, weapon, estimate, priorReceipt, now, cast, experimental, shadow, decisionShots, targetHp, shot, matchedReceipt, paidSimReceipt, ordinaryCast)));
		if (_accepted.size() > ACTIVE_LIMIT) { abandonReceipt(_accepted.pollFirstEntry().getValue()); }
	}

	private void abandonReceipt(Accepted action)
	{
		if (action != null && action.experimental() && action.cast().bound()) { recordExploration(ExplorationEvent.UNKNOWN_RECEIPT); }
	}

	synchronized void discard(int actor, CastIdentity cast)
	{
		final var action = _accepted.get(actor);
		if (action != null && action.cast() == cast) { _accepted.remove(actor); }
	}

	synchronized void observe(DamageReceipt receipt, long now, long millis)
	{
		observe(receipt, now, millis, false, null);
	}

	void finishOrdinaryCast(DamageReceipt receipt, PhantomOrdinaryActionForecast.Projection qualified)
	{
		queue(new SettledCast(receipt, qualified, System.nanoTime(), System.currentTimeMillis()));
	}

	private void observe(DamageReceipt receipt, long now, long millis, boolean finalized,
		PhantomOrdinaryActionForecast.Projection ordinary)
	{
		if (receipt == null || receipt.skill() == null || !(receipt.hp() > 0) || !Double.isFinite(receipt.hp())) { return; }
		final var action = _accepted.get(receipt.actorObjectId());
		if (action == null || receipt.epoch() != action.episode().epoch() || !receipt.target().equals(action.episode().target())
			|| receipt.sequence() <= action.priorReceipt() || receipt.observedNanos() < action.submittedNanos()
			|| receipt.observedNanos() > now || now - action.submittedNanos() > MAX_ACTION_NANOS) { return; }
		if (action.ordinaryCast() && !finalized) { return; }
		final var hit = receipt.skill();
		final var key = action.key();
		if (hit.cast() != action.cast() || hit.skillId() != key.skill() || hit.skillLevel() != key.rank() || hit.classId() != key.context().clazz()
			|| hit.classIndex() != action.classIndex() || hit.weaponObjectId() != action.weapon()) { return; }
		if ((action.shot() != null || action.paidSimReceipt()) && hit.shotPending()) { return; }
		_accepted.remove(receipt.actorObjectId());
		if (action.matchedReceipt() != null) { action.matchedReceipt().accept(hit); }
		if (action.experimental()) { recordExploration(ExplorationEvent.OUTCOME); }
		_previous.put(receipt.actorObjectId(), new Previous(action.episode(), key.skill(), receipt.observedNanos()));
		trim(_previous, ACTIVE_LIMIT);
		final double outcome = Math.clamp(receipt.hp() / action.estimate() - 1, -0.50, 0.50);
		final boolean first = recordOutcome(action.profile(), action.episode(), key, outcome, millis);
		final var shadow = action.shadow();
		if (first && _shadow != null && shadow != null && shadow.route() == key.context().route()
			&& shadow.classId() == key.context().clazz() && receipt.actorObjectId() > 0 && receipt.target().objectId() > 0
			&& key.skill() > 0 && key.rank() > 0 && receipt.hp() <= Float.MAX_VALUE && millis > 0)
		{
			final var e = action.episode();
			final var target = e.target();
			final var episode = new PhantomCombatKnowledge.Episode(e.boot(), e.actor(), e.epoch(), target.objectId(),
				target.instanceId(), target.spawnGeneration());
			final var skill = new PhantomCombatKnowledge.Skill(key.skill(), key.rank(), key.definition());
			final var context = shadow.after(nativePrevious(key.skill(), key.previous()));
			final boolean nonfatal = receipt.hp() < action.targetHp()
				&& org.l2jmobius.gameserver.model.World.getInstance().findObject(target.objectId()) instanceof Monster monster
				&& !monster.isAlikeDead() && target.equals(monster.getNativeEvidenceTarget())
				&& monster.getEffectList().getEffects().stream().noneMatch(effect -> effect.isInUse());
			final var shot = action.shot();
			final var advisor = _shadow.advisor();
			if (shot != null && advisor != null)
			{
				final var actual = shot.impactEligible().getAsBoolean() ? hit.actualShot() : null;
				if (actual != null)
				{
					advisor.shot(switch (actual)
					{
						case NONE -> PhantomNativeCombatAdvisor.ShotEvent.ACTUAL_NONE;
						case SS -> PhantomNativeCombatAdvisor.ShotEvent.ACTUAL_SS;
						case SPS -> PhantomNativeCombatAdvisor.ShotEvent.ACTUAL_SPS;
						case BSS -> PhantomNativeCombatAdvisor.ShotEvent.ACTUAL_BSS;
					});
				}
				if (actual == shot.mode() && nonfatal && context.equals(shot.context()) && decisionRatio(receipt.hp(), shot.expected()))
				{
					if (offerCastSample(PhantomCombatKnowledge.Sample.nativeShotDamage(episode, action.profile(), skill, context,
						action.estimate(), receipt.hp(), millis, PhantomCombatKnowledge.normalizedShotKey(actual), shot.expected()), ordinary))
					{ advisor.shot(PhantomNativeCombatAdvisor.ShotEvent.ACCEPTED); }
					return;
				}
				advisor.shot(actual != null && actual != shot.mode() ? PhantomNativeCombatAdvisor.ShotEvent.MISMATCH
					: PhantomNativeCombatAdvisor.ShotEvent.UNCONFIRMED);
			}
			offerCastSample(action.decisionShots() >= 0 && nonfatal && decisionRatio(receipt.hp(), action.estimate())
				? PhantomCombatKnowledge.Sample.nativeDecisionDamage(episode, action.profile(), skill, context,
					action.estimate(), receipt.hp(), millis, action.decisionShots())
				: PhantomCombatKnowledge.Sample.nativeDamage(episode, action.profile(), skill, context, action.estimate(), receipt.hp(), millis), ordinary);
		}
	}

	private boolean offerCastSample(PhantomCombatKnowledge.Sample sample, PhantomOrdinaryActionForecast.Projection ordinary)
	{
		if (ordinary == null || !decisionRatio(sample.observed, ordinary.stock())) { return _shadow.offer(sample); }
		ordinary.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.HIT);
		final boolean admitted = _shadow.offer(sample.withOrdinaryAction(ordinary.query(), ordinary.stock()));
		if (admitted)
		{
			ordinary.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.ADMITTED);
			ordinary.advisor().actionReceipt(sample.episode, sample.profile, ordinary, sample.observed, false);
		}
		return admitted;
	}

	private static boolean decisionRatio(double actual, double expected)
	{
		final double ratio = actual / expected;
		return ratio >= 0.5 && ratio <= 1.5;
	}

	private boolean recordOutcome(long profile, Episode episode, Key key, double outcome, long millis)
	{
		final boolean first = newSample(episode, key.skill(), key.rank(), 0);
		if (first)
		{
			update(profile, new Key(key.context(), key.skill(), key.rank(), key.definition(), 0), outcome, millis);
			_revision++;
		}
		if (key.previous() != 0 && newSample(episode, key.skill(), key.rank(), key.previous()))
		{
			update(profile, key, outcome, millis);
			_revision++;
		}
		return first;
	}

	private boolean newSample(Episode episode, int skill, int rank, int precedingSkill)
	{
		if (_samples.putIfAbsent(new Sample(episode, skill, rank, precedingSkill), Boolean.TRUE) != null) { return false; }
		trim(_samples, RECEIPT_LIMIT);
		return true;
	}

	private static int previous(Map<Integer, Previous> history, Episode episode, long now)
	{
		final var previous = history.get(episode.actor());
		return previous != null && previous.episode().equals(episode) && now >= previous.time()
			&& now - previous.time() < MAX_ACTION_NANOS ? previous.skill() : 0;
	}

	private void update(long profile, Key key, double value, long now)
	{
		_shared.put(key, _shared.getOrDefault(key, new Stats(0, 0, 0, now)).add(value, now));
		trim(_shared, CONTEXT_LIMIT);
		final var personal = _personal.computeIfAbsent(profile, _ -> new LinkedHashMap<>());
		if (!personal.containsKey(key))
		{
			if (personal.size() >= PROFILE_LIMIT) { personal.remove(personal.keySet().iterator().next()); _personalCount--; }
			_personalCount++;
		}
		personal.put(key, personal.getOrDefault(key, new Stats(0, 0, 0, now)).add(value, now));
		if (_personalCount > CONTEXT_LIMIT)
		{
			final var oldest = _personal.keySet().iterator().next();
			_personalCount -= _personal.remove(oldest).size();
		}
	}

	synchronized double multiplier(long profile, int actor, long epoch, Target target, Context context, int skill, int rank,
		long definition, long now, long millis)
	{
		final int previous = !usesSequence(context.route()) ? 0
			: previous(context.route() == PARTY_HEAL_ROUTE ? _previousHeal : _previous, new Episode(_boot, actor, epoch, target), now);
		return multiplier(profile, context, skill, rank, definition, previous, millis);
	}

	record NativeCalibration(double multiplier, int previous) { }

	synchronized NativeCalibration nativeCalibration(long profile, int actor, long epoch, Target target, Context context,
		int skill, int rank, long definition, long now, long millis)
	{
		final int previous = previous(_previous, new Episode(_boot, actor, epoch, target), now);
		return new NativeCalibration(multiplier(profile, context, skill, rank, definition, previous, millis), nativePrevious(skill, previous));
	}

	private static int nativePrevious(int skill, int previous) { return previous == skill ? 0 : previous; }

	private double multiplier(long profile, Context context, int skill, int rank, long definition, int previous, long millis)
	{
		final var base = new Key(context, skill, rank, definition, 0);
		final var sequence = new Key(context, skill, rank, definition, previous);
		final var local = _personal.getOrDefault(profile, Map.of());
		return combineResiduals(residual(_shared, base, millis), residual(local, base, millis),
			previous == 0 ? 0 : residual(local, sequence, millis));
	}

	static double combineResiduals(double shared, double personal, double sequence)
	{
		return 1 + Math.clamp(shared * 0.55 + personal * 0.30 + sequence * 0.15, -0.15, 0.15);
	}

	static boolean usesSequence(int route) { return route < PVP_DAMAGE_ROUTE; }

	private static double residual(Map<Key, Stats> values, Key key, long now)
	{
		final Stats stats = values.get(key);
		return stats == null ? 0 : stats.residual(now);
	}

	synchronized int explore(long profile, Context context, List<ExplorationCandidate> candidates,
		long now, long millis, long deadline, DoubleSupplier random)
	{
		if (context.route() != 1 || candidates.isEmpty()) { return 0; }
		if (now - _explored.getOrDefault(profile, now - MAX_ACTION_NANOS) < MAX_ACTION_NANOS)
		{
			recordExploration(ExplorationEvent.COOLDOWN);
			return 0;
		}
		final var eligible = new ArrayList<ExplorationCandidate>();
		boolean close = false;
		for (var candidate : candidates)
		{
			if (!(candidate.gap() >= 0 && candidate.gap() <= MAX_EXPLORATION_GAP)) { continue; }
			close = true;
			final var observations = _shared.get(new Key(context, candidate.skill(), candidate.rank(), candidate.definition(), 0));
			if (observations == null || observations.weight(millis) < MIN_EFFECTIVE_OBSERVATIONS) { eligible.add(candidate); }
		}
		if (System.nanoTime() - deadline >= 0) { recordExploration(ExplorationEvent.DEADLINE); return 0; }
		if (eligible.isEmpty()) { recordExploration(close ? ExplorationEvent.CONFIDENT : ExplorationEvent.UTILITY_GAP); return 0; }
		recordExploration(ExplorationEvent.ELIGIBLE);
		final double roll = random.getAsDouble();
		if (!(roll >= 0 && roll < EXPLORATION_RATE)) { recordExploration(ExplorationEvent.RANDOM_SKIP); return 0; }
		// The successful range of the one probability draw also selects among eligible skills.
		final int selected = Math.min(eligible.size() - 1, (int) (eligible.size() * roll / EXPLORATION_RATE));
		_explored.put(profile, now);
		trim(_explored, ACTIVE_LIMIT);
		_experiments++;
		recordExploration(ExplorationEvent.SELECTED);
		return eligible.get(selected).skill();
	}

	int explore(long profile, Context context, List<ExplorationCandidate> candidates, long now, long millis, long deadline)
	{
		return explore(profile, context, candidates, now, millis, deadline, _random::nextDouble);
	}

	void recordExploration(ExplorationEvent event)
	{
		_explorationEvents.incrementAndGet(event.ordinal());
	}

	private void logExploration()
	{
		final var counts = new StringJoiner(" ");
		for (var event : ExplorationEvent.values())
		{
			final long count = _explorationEvents.getAndSet(event.ordinal(), 0);
			if (count > 0) { counts.add(event.name() + "=" + count); }
		}
		if (counts.length() > 0) { LOGGER.log(System.Logger.Level.INFO, "Combat exploration since checkpoint: " + counts); }
	}

	private static void trim(Map<?, ?> entries, int limit)
	{
		if (entries.size() > limit) { entries.remove(entries.keySet().iterator().next()); }
	}

	private record Snapshot(Map<Key, Stats> shared, Map<Long, Map<Key, Stats>> personal, Map<Sample, Boolean> samples,
		long revision, long experiments)
	{
	}

	private synchronized Snapshot snapshot()
	{
		drainOutcomes(ACTIVE_LIMIT);
		final long now = System.nanoTime();
		_accepted.values().removeIf(action ->
		{
			if (!action.experimental() || now - action.submittedNanos() <= MAX_ACTION_NANOS) { return false; }
			abandonReceipt(action);
			return true;
		});
		final var personal = new LinkedHashMap<Long, Map<Key, Stats>>();
		_personal.forEach((profile, stats) -> personal.put(profile, new LinkedHashMap<>(stats)));
		return new Snapshot(new LinkedHashMap<>(_shared), personal, new LinkedHashMap<>(_samples), _revision, _experiments);
	}

	private final java.util.concurrent.locks.ReentrantLock _writer = new java.util.concurrent.locks.ReentrantLock();

	public void checkpoint()
	{
		_writer.lock();
		try
		{
			if (_finished) { return; }
			saveCheckpoint();
			if (_shadow != null)
			{
				try { _shadow.flush(_savedRevision); }
				catch (IOException e) { LOGGER.log(System.Logger.Level.WARNING, "Combat knowledge V2 shadow checkpoint failed", e); }
			}
		}
		finally { _writer.unlock(); }
	}

	private boolean finish()
	{
		_writer.lock();
		try
		{
			_finished = true;
			final boolean saved = saveCheckpoint();
			if (_shadow != null)
			{
				try { _shadow.close(_savedRevision); }
				catch (IOException | RuntimeException e)
				{
					LOGGER.log(System.Logger.Level.WARNING, "Combat knowledge V2 final shadow checkpoint failed", e);
					return false;
				}
			}
			return saved;
		}
		finally { _writer.unlock(); }
	}

	private boolean saveCheckpoint()
	{
		try
		{
			final var snapshot = snapshot();
			logExploration();
			if (snapshot.revision() == _savedRevision) { return true; }
			final var bytes = new ByteArrayOutputStream();
			try (var stream = new DataOutputStream(bytes))
			{
				stream.writeInt(FORMAT);
				stream.writeLong(snapshot.revision());
				stream.writeLong(snapshot.experiments());
				writeStats(stream, snapshot.shared());
				stream.writeInt(snapshot.personal().size());
				for (var profile : snapshot.personal().entrySet())
				{
					stream.writeLong(profile.getKey());
					writeStats(stream, profile.getValue());
				}
				stream.writeInt(snapshot.samples().size());
				for (Sample sample : snapshot.samples().keySet())
				{
					final var e = sample.episode();
					stream.writeLong(e.boot().getMostSignificantBits());
					stream.writeLong(e.boot().getLeastSignificantBits());
					stream.writeInt(e.actor());
					stream.writeLong(e.epoch());
					stream.writeInt(e.target().objectId());
					stream.writeInt(e.target().instanceId());
					stream.writeLong(e.target().spawnGeneration());
					stream.writeInt(sample.skill());
					stream.writeInt(sample.rank());
					stream.writeInt(sample.precedingSkill());
				}
				final var crc = new CRC32C();
				crc.update(bytes.toByteArray());
				stream.writeLong(crc.getValue());
			}
			final var next = bytes.toByteArray();
			if (next.length > MAX_BYTES) { throw new IOException("Combat checkpoint exceeds its cap"); }
			Files.createDirectories(_directory);
			final Path current = _directory.resolve("experience-v1.bin");
			final Path previous = _directory.resolve("experience-v1.previous");
			final Path writing = Files.createTempFile(_directory, "experience-v1-", ".writing");
			try
			{
				Files.write(writing, next);
				if (_currentValid && Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS))
				{
					Files.move(current, previous, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				}
				Files.move(writing, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				_currentValid = true;
			}
			finally { Files.deleteIfExists(writing); }
			_savedRevision = snapshot.revision();
			LOGGER.log(System.Logger.Level.INFO, "Combat experience checkpoint v1 shared={0} personalProfiles={1} episodes={2} updates={3} experiments={4}",
				snapshot.shared().size(), snapshot.personal().size(), snapshot.samples().size(), snapshot.revision(), snapshot.experiments());
			final long droppedOutcomes = _droppedOutcomes.sumThenReset();
			if (droppedOutcomes > 0) { LOGGER.log(System.Logger.Level.WARNING, "Combat experience dropped queued observations: {0}", droppedOutcomes); }
			return true;
		}
		catch (IOException | RuntimeException e)
		{
			LOGGER.log(System.Logger.Level.WARNING, "Combat experience checkpoint failed", e);
			return false;
		}
	}

	public void load() { loadSelected(); }

	private LegacySelection loadSelected()
	{
		boolean invalid = false;
		for (String name : new String[] { "experience-v1.bin", "experience-v1.previous" })
		{
			final Path file = _directory.resolve(name);
			try
			{
				final BasicFileAttributes attributes;
				try { attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
				catch (NoSuchFileException missing) { continue; }
				if (!attributes.isRegularFile()) { throw new IOException("Checkpoint is not a regular file"); }
				final long size = attributes.size();
				if (size < 32 || size > MAX_BYTES) { throw new IOException("Invalid checkpoint size " + size); }
				final byte[] data;
				try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))
				{
					data = input.readNBytes((int) size + 1);
				}
				if (data.length != size) { throw new IOException("Checkpoint changed while reading"); }
				final int body = data.length - Long.BYTES;
				final var crc = new CRC32C();
				crc.update(data, 0, body);
				final var stream = new DataInputStream(new ByteArrayInputStream(data));
				if (stream.readInt() != FORMAT) { throw new IOException("Incompatible checkpoint format"); }
				final long revision = stream.readLong(), experiments = stream.readLong();
				final var shared = readStats(stream, CONTEXT_LIMIT);
				final var personal = new LinkedHashMap<Long, Map<Key, Stats>>();
				int total = 0;
				for (int i = boundedCount(stream, CONTEXT_LIMIT); i > 0; i--)
				{
					final long profile = stream.readLong();
					final var stats = readStats(stream, PROFILE_LIMIT);
					total += stats.size();
					if (profile <= 0 || total > CONTEXT_LIMIT || personal.put(profile, stats) != null)
					{
						throw new IOException("Invalid personal checkpoint identity or count");
					}
				}
				final var samples = new LinkedHashMap<Sample, Boolean>();
				for (int i = boundedCount(stream, RECEIPT_LIMIT); i > 0; i--)
				{
					final var boot = new UUID(stream.readLong(), stream.readLong());
					final int actor = stream.readInt();
					final long epoch = stream.readLong();
					final var target = new Target(stream.readInt(), stream.readInt(), stream.readLong());
					final var sample = new Sample(new Episode(boot, actor, epoch, target), stream.readInt(), stream.readInt(), stream.readInt());
					if (samples.put(sample, Boolean.TRUE) != null)
					{
						throw new IOException("Duplicate combat episode");
					}
				}
				if (revision < 0 || experiments < 0 || stream.available() != Long.BYTES || stream.readLong() != crc.getValue())
				{
					throw new IOException("Invalid combat checkpoint CRC " + HexFormat.of().toHexDigits(crc.getValue()));
				}
				synchronized (this)
				{
					_shared.clear(); _shared.putAll(shared);
					_personal.clear(); _personal.putAll(personal);
					_samples.clear(); _samples.putAll(samples);
					_personalCount = total;
					_experiments = experiments;
					_revision = revision;
					_savedRevision = revision;
					_currentValid = name.endsWith(".bin");
				}
				LOGGER.log(System.Logger.Level.INFO, "Combat experience loaded " + name + " v1 shared=" + shared.size()
					+ " personal=" + total + " episodes=" + samples.size() + " updates=" + revision);
				return new LegacySelection(data, name, false);
			}
			catch (IOException | RuntimeException e)
			{
				invalid = true;
				LOGGER.log(System.Logger.Level.WARNING, "Combat experience checkpoint rejected " + name, e);
			}
		}
		return new LegacySelection(null, null, invalid);
	}

	private static int boundedCount(DataInputStream stream, int limit) throws IOException
	{
		final int count = stream.readInt();
		if (count < 0 || count > limit) { throw new IOException("Invalid combat checkpoint count"); }
		return count;
	}

	private static void writeStats(DataOutputStream stream, Map<Key, Stats> values) throws IOException
	{
		stream.writeInt(values.size());
		for (var entry : values.entrySet())
		{
			final var key = entry.getKey();
			final var context = key.context();
			stream.writeInt(context.route());
			stream.writeInt(context.clazz());
			stream.writeInt(context.gear());
			stream.writeInt(context.targetArchetype());
			stream.writeInt(context.targetGear());
			stream.writeInt(context.ownResources());
			stream.writeInt(context.situation());
			stream.writeInt(key.skill());
			stream.writeInt(key.rank());
			stream.writeLong(key.definition());
			stream.writeInt(key.previous());
			final var stats = entry.getValue();
			stream.writeDouble(stats.count());
			stream.writeDouble(stats.mean());
			stream.writeDouble(stats.squares());
			stream.writeLong(stats.updatedAt());
		}
	}

	private static Map<Key, Stats> readStats(DataInputStream stream, int limit) throws IOException
	{
		final var result = new LinkedHashMap<Key, Stats>();
		for (int i = boundedCount(stream, limit); i > 0; i--)
		{
			final var context = new Context(stream.readInt(), stream.readInt(), stream.readInt(), stream.readInt(), stream.readInt(),
				stream.readInt(), stream.readInt());
			final var key = new Key(context, stream.readInt(), stream.readInt(), stream.readLong(), stream.readInt());
			final var stats = new Stats(stream.readDouble(), stream.readDouble(), stream.readDouble(), stream.readLong());
			if (!(stats.count() > 0 && stats.count() <= 256 && Math.abs(stats.mean()) <= 0.5
				&& stats.squares() >= 0 && stats.squares() <= 0.25 && stats.updatedAt() > 0)
				|| result.put(key, stats) != null)
			{
				throw new IOException("Invalid combat checkpoint statistics");
			}
		}
		return result;
	}
}
