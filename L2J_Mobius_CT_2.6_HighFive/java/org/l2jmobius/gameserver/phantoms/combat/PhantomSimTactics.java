package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.CombatFacts;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedTraining.End;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;

/** Immutable advice from pairs of modeled PvE outcomes under the 041 and 042 policies. */
public final class PhantomSimTactics
{
	public static final int MAX_BYTES = 32 * 1024 * 1024;
	public static final int MIN_PAIRED_SAMPLES = 8;
	private static final int MAX_ROWS = 96_000;
	private static final int MAX_PAIRS = 1_000_000;
	private static final int MAGIC = 0x50535443;
	private static final int VERSION = 1;
	private static final int SIMULATED = 1;
	private static final int SHA_BYTES = 32;
	private static final int FRAME_BYTES = 13;
	private static final HexFormat HEX = HexFormat.of();
	private static final Comparator<Gear> GEAR_ORDER = Comparator.comparingInt(Gear::itemId).thenComparing(Gear::family)
		.thenComparingInt(Gear::grade).thenComparing(Gear::slots).thenComparing(Gear::combatStats).thenComparingInt(Gear::distance)
		.thenComparingInt(Gear::range).thenComparingInt(Gear::ammunitionItem).thenComparingLong(Gear::ammunition);
	private static final Comparator<Target> TARGET_ORDER = Comparator.comparingInt(Target::npcId).thenComparingInt(Target::level).thenComparing(Target::combatStats);
	private static final Comparator<Effects> TRAIT_ORDER = Comparator.comparingLong(Effects::traits).thenComparingLong(Effects::control);
	private static final Comparator<Effect> EFFECT_ORDER = Comparator.comparingInt(Effect::skillId).thenComparingInt(Effect::rank)
		.thenComparing(Effect::baselineTraits, TRAIT_ORDER).thenComparing(Effect::candidateTraits, TRAIT_ORDER);
	private static final Comparator<Scene> SCENE_ORDER = Comparator.comparing(Scene::profile).thenComparingInt(Scene::classId)
		.thenComparingInt(Scene::level).thenComparingInt(Scene::levelBand).thenComparing(Scene::gear, GEAR_ORDER)
		.thenComparing(Scene::target, TARGET_ORDER).thenComparing(Scene::effect, EFFECT_ORDER).thenComparing(Scene::policyEnvelope);
	private static final Comparator<Skill> SKILL_ORDER = Comparator.comparingInt(Skill::id).thenComparingInt(Skill::rank).thenComparingLong(Skill::definition);
	private static final Comparator<ResourceBands> BAND_ORDER = Comparator.comparingInt(ResourceBands::hp).thenComparingInt(ResourceBands::mp);
	private static final Comparator<Link> LINK_ORDER = Comparator.comparing(Link::role).thenComparingInt(Link::actorId).thenComparingInt(Link::level)
		.thenComparing(Link::activation).thenComparing(Link::controls).thenComparing(Link::resources);
	private static final Comparator<SoloKey> SOLO_ORDER = Comparator.comparing(SoloKey::scene, SCENE_ORDER)
		.thenComparing(SoloKey::action, SKILL_ORDER).thenComparing(SoloKey::bands, BAND_ORDER);
	private static final Comparator<LinkedKey> LINKED_ORDER = Comparator.comparing(LinkedKey::scene, SCENE_ORDER)
		.thenComparing(LinkedKey::link, LINK_ORDER).thenComparing(LinkedKey::bands, BAND_ORDER);

	public enum Profile { GRADED_SOLO_PVE, LINKED_PVE }
	public enum Status { QUALIFIED, INSUFFICIENT, MISMATCH, REFUSED }
	public enum Preference { CANDIDATE, BASELINE, UNRESOLVED }
	public enum Metric
	{
		DEATHS_AVOIDED, WINS_GAINED, TIME_MILLIS, OWNER_HP, OWNER_MP, ENEMY_HP, ITEM_COST,
		AMMUNITION, AMMUNITION_REFUSALS, EFFICIENCY, LINKED_HP, LINKED_MP, OWNER_ACTIONS,
		LINKED_ACTIONS, ACTIVATION_ITEMS, UPKEEP_ITEMS, FOOD, REMAINING_FEED
	}

	private static final int SOLO_METRICS = Metric.EFFICIENCY.ordinal() + 1;
	private static final int LINKED_METRICS = Metric.values().length;
	private static final int OUTCOMES = Outcome.values().length;
	private static final int LINK_ENDS = End.values().length;

	public record DomainCutoff(String domain, String domainFingerprint, UUID registryId, String storeFingerprint,
		UUID storeLineage, String proofDigest, String receiptDigest, int campaigns, long batches, long pairs, long receipts)
	{
		public DomainCutoff
		{
			if (!("GRADED".equals(domain) || "LINKED".equals(domain)) || campaigns < 0 || campaigns > 10000
				|| batches < 0 || batches > MAX_PAIRS / 32 || pairs != 32 * batches || receipts < 0 || receipts > 192 * batches
				|| (pairs > 0 && (campaigns == 0 || campaigns > batches)))
			{ throw new IllegalArgumentException("Invalid SIM domain cutoff"); }
			Objects.requireNonNull(registryId);
			Objects.requireNonNull(storeLineage);
			requirePins(domainFingerprint, storeFingerprint, proofDigest, receiptDigest);
		}
	}

	public record Header(String stock, String originalInputPin, String activeArtifactPin, DomainCutoff graded, DomainCutoff linked)
	{
		public Header
		{
			requirePins(stock, originalInputPin, activeArtifactPin);
			if (!graded.domain().equals("GRADED") || !linked.domain().equals("LINKED")
				|| graded.registryId().equals(linked.registryId()) || graded.pairs() + linked.pairs() > MAX_PAIRS)
			{ throw new IllegalArgumentException("Invalid SIM export domains"); }
		}

		public Source source() { return Source.SIMULATED; }
		public int version() { return VERSION; }
		public String gradedModel() { return PhantomCombatScalarTraining.GRADED_MODEL; }
		public String linkedModel() { return "coupled/042/1"; }
	}

	/** Exact stock attack facts obtainable from the same loadout capture and read-only combat calculations. */
	public record BasicAttack(int distance, int range, int ammunitionItem, long ammunition, int hitChance, double criticalRate,
		double damage, double criticalDamage, double mp, long castMillis, long intervalMillis)
	{
		public BasicAttack
		{
			if (hitChance < 0 || hitChance > 1000 || castMillis < 0 || intervalMillis <= 0 || castMillis > intervalMillis)
			{ throw new IllegalArgumentException("Invalid stock basic attack timing or chance"); }
			requireValues(criticalRate, damage, criticalDamage, mp);
		}
	}

	public record Gear(int itemId, WeaponType family, int grade, String slots, String combatStats, int distance, int range,
		int ammunitionItem, long ammunition)
	{
		public Gear
		{
			if (itemId <= 0 || grade < 0 || grade > 7 || family == null || !supportedFamily(family) || distance < 0 || range <= 0
				|| ammunitionItem < 0 || ammunition < 0 || (ammunitionItem == 0 && ammunition != 0)
				|| (family != WeaponType.BOW && (ammunitionItem != 0 || ammunition != 0)))
			{ throw new IllegalArgumentException("Unsupported stock gear context"); }
			requirePins(slots, combatStats);
		}

		public static Gear from(PhantomCombatStockLoadout.Capture loadout, CombatFacts facts, double maxHp, double maxMp, BasicAttack attack)
		{
			if (!loadout.modeled()) { throw new IllegalArgumentException("Unsupported stock gear context"); }
			return from(loadout.variant().itemId(), loadout.variant().family(), loadout.variant().grade().getLevel(), loadout.equipment(),
				facts, maxHp, maxMp, attack);
		}

		private static Gear from(int itemId, WeaponType family, int grade, String equipment, CombatFacts facts,
			double maxHp, double maxMp, BasicAttack attack)
		{
			if (equipment.isEmpty() || !(maxHp > 0)) { throw new IllegalArgumentException("Unknown stock equipment or vitals"); }
			final String stats = facts.modelKind().name() + "/" + values(maxHp, maxMp, facts.physicalOffense(), facts.magicOffense(),
				facts.physicalDefense(), facts.magicDefense(), facts.attackSpeed(), facts.castSpeed(), facts.hpRegenPerSecond(), facts.mpRegenPerSecond(),
				attack.hitChance(), attack.criticalRate(), attack.damage(), attack.criticalDamage(), attack.mp(), attack.castMillis(), attack.intervalMillis());
			return new Gear(itemId, family, grade, digest(equipment), digest(stats), attack.distance(), attack.range(), attack.ammunitionItem(), attack.ammunition());
		}
	}

	public record Target(int npcId, int level, String combatStats)
	{
		public Target
		{
			if (npcId <= 0 || level <= 0) { throw new IllegalArgumentException("Unknown stock monster"); }
			requirePins(combatStats);
		}

		public static Target from(PhantomBackgroundModel.Target target)
		{
			if (!target.normalMonster()) { throw new IllegalArgumentException("Unsupported stock opponent"); }
			final var defenses = target.castDefense();
			return new Target(target.npcId(), target.level(), digest(values(target.maximumHp(), target.maximumMp(), target.physicalOffense(),
				target.magicOffense(), target.physicalDefense(), target.magicDefense(), target.attackSpeed(), target.castSpeed(),
				defenses.magicSuccessResistance()) + "/" + defenses.elements()));
		}
	}

	/** A 0/0 rank means observed no buff. Unknown effect flags are never admitted. */
	public record Effect(int skillId, int rank, Effects baselineTraits, Effects candidateTraits)
	{
		public Effect
		{
			if (skillId < 0 || rank < 0 || ((skillId == 0) != (rank == 0))
				|| baselineTraits.traits() == 0 || candidateTraits.traits() == 0)
			{ throw new IllegalArgumentException("Unknown stock effect context"); }
		}
	}

	/** Ordered follow-up mechanics are part of a strategy, separate from the forced opener. */
	public record FollowUp(Skill skill, int reuseGroup, PhantomTacticalCombat.Kind kind, double damage, double forecast,
		long castMillis, long intervalMillis, double mp, Effects effects)
	{
		public FollowUp
		{
			Objects.requireNonNull(skill);
			Objects.requireNonNull(kind);
			Objects.requireNonNull(effects);
			requireValues(damage, forecast, castMillis, intervalMillis, mp);
		}
	}

	public record Scene(Profile profile, int classId, int level, int levelBand, Gear gear, Target target, Effect effect, String policyEnvelope)
	{
		public Scene(int classId, int level, int levelBand, Gear gear, Target target, Effect effect, String policyEnvelope)
		{
			this(Profile.GRADED_SOLO_PVE, classId, level, levelBand, gear, target, effect, policyEnvelope);
		}

		public Scene
		{
			if (classId < 0 || level <= 0 || levelBand < 0) { throw new IllegalArgumentException("Unknown stock actor context"); }
			Objects.requireNonNull(profile);
			Objects.requireNonNull(gear);
			Objects.requireNonNull(target);
			Objects.requireNonNull(effect);
			requirePins(policyEnvelope);
		}
	}

	/** Linked identities are advisory only. The same owner in solo has a different scene profile. */
	public record Link(Subject role, int actorId, int level, String activation, String controls, String resources)
	{
		public Link
		{
			if ((role != Subject.SERVITOR && role != Subject.PET) || actorId <= 0 || level <= 0)
			{ throw new IllegalArgumentException("Unknown linked actor identity"); }
			requirePins(activation, controls, resources);
		}
	}

	/** Lower and upper halves of starting maximum HP and MP. Scene vitals also attest a zero-MP stock actor. */
	public record ResourceBands(int hp, int mp)
	{
		public ResourceBands
		{
			if (hp < 0 || hp > 1 || mp < 0 || mp > 1) { throw new IllegalArgumentException("Unknown starting resource band"); }
		}

		public static ResourceBands of(double hp, double maxHp, double mp, double maxMp)
		{
			requireValues(hp, maxHp, mp, maxMp);
			if (!(maxHp > 0) || hp > maxHp || mp > maxMp) { throw new IllegalArgumentException("Invalid starting vitals"); }
			return new ResourceBands(hp >= maxHp * 0.5 ? 1 : 0, maxMp > 0 && mp >= maxMp * 0.5 ? 1 : 0);
		}
	}

	public record Arm(Outcome outcome, long millis, double hp, double mp, double enemyHp, long itemCost, int ammunition,
		int ammunitionRefusals, int firstAction)
	{
		public Arm
		{
			Objects.requireNonNull(outcome);
			requireValues(millis, hp, mp, enemyHp, itemCost, ammunition, ammunitionRefusals);
			if (firstAction < -1) { throw new IllegalArgumentException("Invalid executed action"); }
		}
	}

	public record LinkedArm(Outcome outcome, long millis, double ownerHp, double ownerMp, double enemyHp, int activationItems,
		long upkeepItems, int food, int remainingFeed, double linkedHp, double linkedMp, int ownerActions, int linkedActions, End end)
	{
		public LinkedArm
		{
			Objects.requireNonNull(outcome);
			Objects.requireNonNull(end);
			requireValues(millis, ownerHp, ownerMp, enemyHp, activationItems, upkeepItems, food, remainingFeed, linkedHp, linkedMp, ownerActions, linkedActions);
		}
	}

	public record SoloKey(Scene scene, Skill action, ResourceBands bands)
	{
		public SoloKey
		{
			if (scene.profile() != Profile.GRADED_SOLO_PVE) { throw new IllegalArgumentException("Solo comparison requires solo PvE"); }
			Objects.requireNonNull(action);
			Objects.requireNonNull(bands);
		}
	}

	public record LinkedKey(Scene scene, Link link, ResourceBands bands)
	{
		public LinkedKey
		{
			if (scene.profile() != Profile.LINKED_PVE) { throw new IllegalArgumentException("Linked comparison requires linked PvE"); }
			Objects.requireNonNull(link);
			Objects.requireNonNull(bands);
		}
	}

	public record Moments(double sum, double sumSquares)
	{
		public Moments
		{
			if (!Double.isFinite(sum) || !Double.isFinite(sumSquares) || sumSquares < 0)
			{ throw new IllegalArgumentException("Invalid SIM observation moments"); }
		}

		public double mean(int pairs) { return sum / pairs; }

		public double standardError(int pairs)
		{
			return pairs < 2 ? Double.POSITIVE_INFINITY : Math.sqrt(Math.max(0, sumSquares - sum * sum / pairs) / (pairs - 1) / pairs);
		}
	}

	/** Owner/target outcomes and signed candidate-minus-baseline deltas. The first two metrics favor survival/success. */
	public record Totals(int pairs, int executions, int noAction, int baselineNoAction, List<Integer> baselineOutcomes,
		List<Integer> candidateOutcomes, List<Integer> linkedEnds, List<Moments> deltas)
	{
		public Totals
		{
			baselineOutcomes = List.copyOf(baselineOutcomes);
			candidateOutcomes = List.copyOf(candidateOutcomes);
			linkedEnds = List.copyOf(linkedEnds);
			deltas = List.copyOf(deltas);
			if (pairs < 1 || pairs > MAX_PAIRS || executions < 0 || noAction < 0 || (long) executions + noAction > pairs
				|| baselineNoAction < 0 || baselineNoAction > pairs || !counts(baselineOutcomes, OUTCOMES, pairs)
				|| !counts(candidateOutcomes, OUTCOMES, pairs) || (linkedEnds.isEmpty() ? deltas.size() != SOLO_METRICS
					: !counts(linkedEnds, LINK_ENDS, pairs) || deltas.size() != LINKED_METRICS))
			{ throw new IllegalArgumentException("Invalid SIM comparison counts"); }
			final double deaths = baselineOutcomes.get(Outcome.DEATH.ordinal()) - candidateOutcomes.get(Outcome.DEATH.ordinal());
			final double wins = candidateOutcomes.get(Outcome.KILL.ordinal()) - baselineOutcomes.get(Outcome.KILL.ordinal());
			if (delta(Metric.DEATHS_AVOIDED, deltas).sum() != deaths || delta(Metric.WINS_GAINED, deltas).sum() != wins
				|| !binaryDelta(deaths, delta(Metric.DEATHS_AVOIDED, deltas).sumSquares(), pairs)
				|| !binaryDelta(wins, delta(Metric.WINS_GAINED, deltas).sumSquares(), pairs))
			{ throw new IllegalArgumentException("Mismatched SIM paired outcomes"); }
		}

		public Moments delta(Metric metric) { return delta(metric, deltas); }
		private static Moments delta(Metric metric, List<Moments> deltas) { return deltas.get(metric.ordinal()); }
	}

	public record Comparison(Status status, Preference preference, Totals band, Totals wholeScene) { }
	public record Published(Path path, String sha256, long bytes, int gradedRows, int linkedRows, boolean reused) { }

	// The admitted 041 campaign already bounds one exact fixture to 64 modeled actions including the attack.
	private static final int MATCHED_ACTIONS = 64;

	/** 049 exact, matched opener comparisons. The v1 basic-only and linked export keeps its existing format. */
	public record Matched(Scene scene, ResourceBands bands, List<Skill> actions, int preferred, int blocks, String proof)
	{
		public Matched
		{
			actions = List.copyOf(actions);
			Objects.requireNonNull(bands);
			if (scene.profile() != Profile.GRADED_SOLO_PVE || actions.size() < 2 || actions.size() > MATCHED_ACTIONS
				|| actions.getFirst().kind() != PhantomCombatKnowledge.ActionKind.BASIC_ATTACK
				|| actions.stream().distinct().count() != actions.size() || preferred < 0 || preferred >= actions.size()
				|| blocks < MIN_PAIRED_SAMPLES || blocks > 64 || !proof.matches("[a-f0-9]{64}"))
			{ throw new IllegalArgumentException("Invalid matched SIM preference"); }
		}
	}

	public static final class MatchedSnapshot
	{
		private static final int PILOT_FORMAT = 2;
		private static final int COURSE_FORMAT = 3;
		private static final int PILOT_BYTES = 64 * 1024;
		private static final int PILOT_ROWS = 12;
		private static final int PILOT_ACTIONS = 6;
		private static final int RESOURCE_BANDS = 4;
		private static final int COURSE_SCENES = PhantomCombatTrainingRegistry.MAX_CAMPAIGNS;
		private static final int COURSE_ROWS = COURSE_SCENES * RESOURCE_BANDS;
		private static final Duration MAX_AGE = Duration.ofDays(7);
		private static final Comparator<Matched> ORDER = Comparator.comparing(Matched::scene, SCENE_ORDER).thenComparing(Matched::bands, BAND_ORDER);

		private record Pins(String stock, String input, String artifact, String legacyCutoff, String plan, String checkpoint) { }
		record Key(Scene scene, ResourceBands bands) { }
		private record Prefilter(int classId, int level, int itemId, int npcId, ResourceBands bands) { }

		private final int _version;
		private final Pins _pins;
		private final Instant _started;
		private final long _committedBlocks;
		private final List<Matched> _rows;
		private final Map<Key, Matched> _exact;
		private final Set<Prefilter> _prefilter;
		private final Map<Key, Matched> _distance;
		private final Set<Key> _distanceRefused;
		private final boolean _attested;

		public MatchedSnapshot(String stock, String input, String artifact, String legacyCutoff, String plan,
			String checkpoint, Instant started, long committedBlocks, List<Matched> rows)
		{
			this(PILOT_FORMAT, new Pins(stock, input, artifact, legacyCutoff, plan, checkpoint), started, committedBlocks, rows);
		}

		/** The 041 subset of the course. Linked outcomes remain in their separate store and cannot authorize solo actions. */
		public static MatchedSnapshot course(String stock, String input, String artifact, String legacyCutoff, String plan,
			String checkpoint, Instant started, long committedBlocks, List<Matched> rows)
		{
			if (rows.size() > COURSE_ROWS) { throw new IllegalArgumentException("Invalid matched SIM cutoff"); }
			return new MatchedSnapshot(COURSE_FORMAT, new Pins(stock, input, artifact, legacyCutoff, plan, checkpoint),
				Instant.ofEpochMilli(started.toEpochMilli()), committedBlocks, rows.stream().sorted(ORDER).toList());
		}

		private MatchedSnapshot(int version, Pins pins, Instant started, long committedBlocks, List<Matched> rows)
		{
			requirePins(pins.stock(), pins.input(), pins.artifact(), pins.legacyCutoff(), pins.plan(), pins.checkpoint());
			final boolean course = version == COURSE_FORMAT;
			final int rowLimit = course ? COURSE_ROWS : PILOT_ROWS;
			if (committedBlocks < 0 || committedBlocks > Math.min(MAX_PAIRS, rowLimit * 64L) || rows.size() > rowLimit)
			{ throw new IllegalArgumentException("Invalid matched SIM cutoff"); }
			_version = version;
			_pins = pins;
			_started = Objects.requireNonNull(started);
			_committedBlocks = committedBlocks;
			_rows = List.copyOf(rows);
			final var exact = new HashMap<Key, Matched>();
			final var prefilter = new HashSet<Prefilter>();
			long qualifiedBlocks = 0;
			int scenes = 0;
			Matched previous = null;
			for (Matched row : _rows)
			{
				final Scene scene = row.scene();
				if (exact.putIfAbsent(new Key(scene, row.bands()), row) != null)
				{ throw new IllegalArgumentException("Duplicate matched SIM context"); }
				if (course)
				{
					if (previous != null && ORDER.compare(previous, row) >= 0)
					{ throw new IllegalArgumentException("Unordered matched SIM contexts"); }
					if (previous == null || !previous.scene().equals(scene)) { scenes++; }
					else if (!previous.actions().equals(row.actions()))
					{ throw new IllegalArgumentException("Inconsistent matched SIM contender policy"); }
				}
				else if (row.actions().size() > PILOT_ACTIONS) { throw new IllegalArgumentException("Pilot matched SIM contender bound"); }
				prefilter.add(new Prefilter(scene.classId(), scene.level(), scene.gear().itemId(), scene.target().npcId(), row.bands()));
				prefilter.add(new Prefilter(scene.classId(), 0, 0, 0, null));
				prefilter.add(new Prefilter(scene.classId(), scene.level(), 0, 0, null));
				prefilter.add(new Prefilter(scene.classId(), scene.level(), scene.gear().itemId(), 0, null));
				prefilter.add(new Prefilter(scene.classId(), scene.level(), scene.gear().itemId(), scene.target().npcId(), null));
				qualifiedBlocks += row.blocks();
				previous = row;
			}
			if (qualifiedBlocks > committedBlocks || scenes > COURSE_SCENES)
			{ throw new IllegalArgumentException("Invalid matched SIM cutoff"); }
			_exact = Map.copyOf(exact);
			_prefilter = Set.copyOf(prefilter);
			_distance = Map.of();
			_distanceRefused = Set.of();
			_attested = false;
		}

		private MatchedSnapshot(MatchedSnapshot original, Map<Key, Matched> distance, Set<Key> refused)
		{
			_version = original._version;
			_pins = original._pins;
			_started = original._started;
			_committedBlocks = original._committedBlocks;
			_rows = original._rows;
			_exact = original._exact;
			_prefilter = original._prefilter;
			_distance = distance;
			_distanceRefused = refused;
			_attested = true;
		}

		MatchedSnapshot attested(Set<Key> refused)
		{
			final var candidates = distanceCandidates();
			final var byDistance = new HashMap<Key, Matched>(candidates);
			refused.forEach(byDistance::remove);
			return new MatchedSnapshot(this, Map.copyOf(byDistance), refused);
		}

		Map<Key, Matched> distanceCandidates()
		{
			final var candidates = new HashMap<Key, Matched>();
			for (Matched row : _rows)
			{
				final Scene scene = melee(row.scene());
				if (scene != null) { candidates.putIfAbsent(new Key(scene, row.bands()), row); }
			}
			return candidates;
		}

		static Scene melee(Scene scene)
		{
			final Gear gear = scene.gear();
			final Effect effects = scene.effect();
			// 049 stock capture only produces the zero-rank scene with no active effect.
			// Keep the full observed traits and their stat buckets in the normalized key.
			if (scene.profile() != Profile.GRADED_SOLO_PVE || effects.skillId() != 0
				|| !effects.baselineTraits().equals(effects.candidateTraits()) || effects.baselineTraits().control() != 0
				|| gear.family() == WeaponType.BOW || gear.distance() > gear.range()
				|| gear.ammunitionItem() != 0 || gear.ammunition() != 0) { return null; }
			// The scalar damage, time and RNG inputs are in the unchanged facts and ordered policy.
			// Distance is redundant only after the full live projection has admitted this melee position.
			// Preserve the scalar observation's 25-unit situation bucket as well.
			final var normalized = new Gear(gear.itemId(), gear.family(), gear.grade(), gear.slots(), gear.combatStats(),
				gear.distance() - gear.distance() % 25, gear.range(), gear.ammunitionItem(), gear.ammunition());
			return new Scene(scene.profile(), scene.classId(), scene.level(), scene.levelBand(), normalized, scene.target(),
				effects, scene.policyEnvelope());
		}

		public Source source() { return Source.SIMULATED; }
		public int version() { return _version; }
		public String stock() { return _pins.stock(); }
		public String input() { return _pins.input(); }
		public String artifact() { return _pins.artifact(); }
		public String legacyCutoff() { return _pins.legacyCutoff(); }
		public String plan() { return _pins.plan(); }
		public String checkpoint() { return _pins.checkpoint(); }
		public Instant started() { return _started; }
		public long committedBlocks() { return _committedBlocks; }
		public List<Matched> rows() { return _rows; }
		boolean attested() { return _attested; }
		boolean compatibilityRevoked() { return _attested && !PhantomSimCompatibility052.current(); }
		boolean fresh(Instant now)
		{
			return !now.isBefore(_started) && (_attested ? !compatibilityRevoked() : now.isBefore(_started.plus(MAX_AGE)));
		}

		enum Prefix { MATCH, CLASS, LEVEL, GEAR, TARGET, BAND }

		Prefix prefix(int classId, int level, int itemId, int npcId, ResourceBands bands)
		{
			if (_prefilter.contains(new Prefilter(classId, level, itemId, npcId, bands))) { return Prefix.MATCH; }
			if (!_prefilter.contains(new Prefilter(classId, 0, 0, 0, null))) { return Prefix.CLASS; }
			if (!_prefilter.contains(new Prefilter(classId, level, 0, 0, null))) { return Prefix.LEVEL; }
			if (!_prefilter.contains(new Prefilter(classId, level, itemId, 0, null))) { return Prefix.GEAR; }
			if (!_prefilter.contains(new Prefilter(classId, level, itemId, npcId, null))) { return Prefix.TARGET; }
			return Prefix.BAND;
		}

		public boolean mayMatch(int classId, int level, int itemId, int npcId, ResourceBands bands, Instant now)
		{
			return fresh(now) && _prefilter.contains(new Prefilter(classId, level, itemId, npcId, bands));
		}

		public Optional<Skill> prefer(Scene scene, ResourceBands bands, List<Skill> actions, Skill stockChoice, Instant now)
		{
			return Optional.ofNullable(lookup(scene, bands, actions, stockChoice, now).preference());
		}

		enum LookupState { AGE_EXPIRED, CONTEXT_MISMATCH, BAND_MISMATCH, ACTION_POLICY_MISMATCH, STOCK_CHOICE_ABSENT, AMBIGUOUS, SAME_CHOICE, PREFERENCE }
		record Lookup(LookupState state, Skill preference, boolean compatible, int sourceDistance, String sourceProof)
		{
			Lookup(LookupState state, Skill preference) { this(state, preference, false, -1, null); }
		}

		Lookup lookup(Scene scene, ResourceBands bands, List<Skill> actions, Skill stockChoice, Instant now)
		{
			if (!fresh(now)) { return new Lookup(LookupState.AGE_EXPIRED, null); }
			final Matched row = _exact.get(new Key(scene, bands));
			if (row == null)
			{
				for (int hp = 0; hp < 2; hp++)
				{
					for (int mp = 0; mp < 2; mp++)
					{
						if (_exact.containsKey(new Key(scene, new ResourceBands(hp, mp)))) { return new Lookup(LookupState.BAND_MISMATCH, null); }
					}
				}
				final Scene normalized = !_attested ? null : melee(scene);
				if (normalized == null) { return new Lookup(LookupState.CONTEXT_MISMATCH, null); }
				final var key = new Key(normalized, bands);
				if (_distanceRefused.contains(key)) { return new Lookup(LookupState.AMBIGUOUS, null); }
				final var source = _distance.get(key);
				return source == null ? new Lookup(LookupState.CONTEXT_MISMATCH, null) : choice(source, actions, stockChoice, true);
			}
			return choice(row, actions, stockChoice, false);
		}

		private static Lookup choice(Matched row, List<Skill> actions, Skill stockChoice, boolean compatible)
		{
			if (!row.actions().equals(actions)) { return new Lookup(LookupState.ACTION_POLICY_MISMATCH, null); }
			if (!row.actions().contains(stockChoice)) { return new Lookup(LookupState.STOCK_CHOICE_ABSENT, null); }
			final Skill skill = row.actions().get(row.preferred());
			return new Lookup(skill.equals(stockChoice) ? LookupState.SAME_CHOICE : LookupState.PREFERENCE,
				skill.equals(stockChoice) ? null : skill, compatible, row.scene().gear().distance(), row.proof());
		}

		private boolean sameContents(MatchedSnapshot other)
		{
			return _version == other._version && _pins.equals(other._pins) && _started.equals(other._started)
				&& _committedBlocks == other._committedBlocks && _rows.equals(other._rows);
		}

		private static String policy(int version) { return version == COURSE_FORMAT ? "matched/049/2" : "matched/049/1"; }
		private static int bytesLimit(int version) { return version == COURSE_FORMAT ? MAX_BYTES : PILOT_BYTES; }

		private static int readFormat(DataInputStream input) throws IOException
		{
			if (input.readInt() != MAGIC) { throw new IOException("Matched SIM magic mismatch"); }
			final int version = input.readInt();
			if ((version != PILOT_FORMAT && version != COURSE_FORMAT) || input.readUnsignedByte() != SIMULATED)
			{ throw new IOException("Matched SIM source or version mismatch"); }
			return version;
		}

		private byte[] frame() throws IOException
		{
			final var payload = new BoundedPayload();
			try (var output = new DataOutputStream(payload))
			{
				output.writeInt(MAGIC);
				output.writeInt(_version);
				output.writeByte(SIMULATED);
				for (String pin : List.of(stock(), input(), artifact(), legacyCutoff(), plan(), checkpoint())) { writePin(output, pin); }
				output.writeUTF(PhantomCombatScalarTraining.GRADED_MODEL);
				output.writeUTF(policy(_version));
				output.writeLong(_started.toEpochMilli());
				output.writeLong(_committedBlocks);
				if (_version == COURSE_FORMAT) { writeCourse(output); }
				else { writePilot(output); }
			}
			return payload.bytes.toByteArray();
		}

		private void writePilot(DataOutputStream output) throws IOException
		{
			output.writeInt(_rows.size());
			for (Matched row : _rows)
			{
				writeScene(output, row.scene());
				writeBands(output, row.bands());
				writeActions(output, row.actions());
				writeVerdict(output, row);
			}
		}

		private void writeCourse(DataOutputStream output) throws IOException
		{
			final var scenes = new LinkedHashMap<Scene, List<Matched>>();
			for (Matched row : _rows) { scenes.computeIfAbsent(row.scene(), _ -> new ArrayList<>(RESOURCE_BANDS)).add(row); }
			output.writeInt(scenes.size());
			for (var group : scenes.entrySet())
			{
				writeScene(output, group.getKey());
				final var rows = group.getValue();
				writeActions(output, rows.getFirst().actions());
				output.writeByte(rows.size());
				for (Matched row : rows)
				{
					writeBands(output, row.bands());
					writeVerdict(output, row);
				}
			}
		}

		private static void writeActions(DataOutputStream output, List<Skill> actions) throws IOException
		{
			output.writeByte(actions.size());
			for (Skill action : actions) { writeSkill(output, action); }
		}

		private static List<Skill> readActions(DataInputStream input, int limit) throws IOException
		{
			final int size = input.readUnsignedByte();
			if (size < 2 || size > limit) { throw new IOException("Matched SIM contender bound"); }
			final var actions = new ArrayList<Skill>(size);
			for (int action = 0; action < size; action++) { actions.add(readSkill(input)); }
			return List.copyOf(actions);
		}

		private static void writeVerdict(DataOutputStream output, Matched row) throws IOException
		{
			output.writeByte(row.preferred());
			output.writeByte(row.blocks());
			writePin(output, row.proof());
		}

		private static Matched readVerdict(DataInputStream input, Scene scene, ResourceBands bands, List<Skill> actions) throws IOException
		{
			return new Matched(scene, bands, actions, input.readUnsignedByte(), input.readUnsignedByte(), readPin(input));
		}

		private static List<Matched> readPilot(DataInputStream input) throws IOException
		{
			final int count = rowCount(input, PILOT_ROWS);
			final var rows = new ArrayList<Matched>(count);
			for (int i = 0; i < count; i++) { rows.add(readVerdict(input, readScene(input), readBands(input), readActions(input, PILOT_ACTIONS))); }
			return rows;
		}

		private static List<Matched> readCourse(DataInputStream input) throws IOException
		{
			final int count = rowCount(input, COURSE_SCENES);
			final var rows = new ArrayList<Matched>(count);
			Scene previous = null;
			for (int i = 0; i < count; i++)
			{
				final Scene scene = readScene(input);
				if (previous != null && SCENE_ORDER.compare(previous, scene) >= 0)
				{ throw new IOException("Matched SIM course scenes are duplicated or out of order"); }
				previous = scene;
				final var actions = readActions(input, MATCHED_ACTIONS);
				final int bands = input.readUnsignedByte();
				if (bands < 1 || bands > RESOURCE_BANDS) { throw new IOException("Matched SIM resource band bound"); }
				for (int n = 0; n < bands; n++) { rows.add(readVerdict(input, scene, readBands(input), actions)); }
			}
			return rows;
		}

		static MatchedSnapshot open(Path file, String expectedSha, String expectedStock) throws IOException
		{
			try
			{
				requirePins(expectedSha, expectedStock);
				final byte[] bytes;
				final Path actual = clean(file);
				if (!Files.isRegularFile(actual, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Not a matched SIM file"); }
				final int version;
				try (var stream = new BufferedInputStream(Files.newInputStream(actual, LinkOption.NOFOLLOW_LINKS)))
				{
					stream.mark(Integer.BYTES * 2 + 1);
					version = readFormat(new DataInputStream(stream));
					stream.reset();
					bytes = stream.readNBytes(bytesLimit(version) + 1);
				}
				if (bytes.length > bytesLimit(version) || !MessageDigest.isEqual(checksum(bytes, bytes.length), HEX.parseHex(expectedSha)))
				{ throw new IOException("Matched SIM checksum or length mismatch"); }
				try (var input = new DataInputStream(new ByteArrayInputStream(bytes)))
				{
					if (readFormat(input) != version) { throw new IOException("Matched SIM version changed"); }
					final var pins = new Pins(readPin(input), readPin(input), readPin(input), readPin(input), readPin(input), readPin(input));
					if (!pins.stock().equals(expectedStock) || !input.readUTF().equals(PhantomCombatScalarTraining.GRADED_MODEL) || !input.readUTF().equals(policy(version)))
					{ throw new IOException("Matched SIM stock or policy mismatch"); }
					final Instant started = Instant.ofEpochMilli(input.readLong());
					final long blocks = input.readLong();
					final var rows = version == COURSE_FORMAT ? readCourse(input) : readPilot(input);
					if (input.read() != -1) { throw new IOException("Matched SIM trailing bytes"); }
					return new MatchedSnapshot(version, pins, started, blocks, rows);
				}
			}
			catch (IllegalArgumentException bad) { throw new IOException("Invalid matched SIM values", bad); }
		}

		String publish(Path directory, long available) throws IOException
		{
			final byte[] bytes = frame();
			final String pin = HEX.formatHex(checksum(bytes, bytes.length));
			final Path file = clean(directory).resolve(pin + ".matched-sim");
			if (Files.exists(file, LinkOption.NOFOLLOW_LINKS))
			{
				if (!sameContents(open(file, pin, stock()))) { throw new IOException("Matched SIM generation disagrees"); }
				return pin;
			}
			if (bytes.length > Math.min(available, bytesLimit(_version))) { throw new IOException("Matched SIM publication budget"); }
			final Path temporary = Files.createTempFile(file.getParent(), "matched-", ".new");
			try
			{
				try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
				{
					final var payload = java.nio.ByteBuffer.wrap(bytes);
					while (payload.hasRemaining()) { channel.write(payload); }
					channel.force(true);
				}
				if (!sameContents(open(temporary, pin, stock()))) { throw new IOException("Matched SIM cold readback differs"); }
				Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
				return pin;
			}
			finally { Files.deleteIfExists(temporary); }
		}
	}
	@FunctionalInterface
	public interface SnapshotCheck { void validate(PhantomSimTactics snapshot) throws IOException; }
	private record SoloScene(Scene scene, Skill action) { }

	private final Header _header;
	private final Map<SoloKey, Totals> _solo;
	private final Map<LinkedKey, Totals> _linked;
	private final Map<SoloScene, Totals> _whole;

	private PhantomSimTactics(Header header, Map<SoloKey, Totals> solo, Map<LinkedKey, Totals> linked)
	{
		_header = header;
		_solo = Collections.unmodifiableMap(solo);
		_linked = Collections.unmodifiableMap(linked);
		final var whole = new HashMap<SoloScene, Aggregate>();
		solo.forEach((key, totals) -> whole.computeIfAbsent(new SoloScene(key.scene(), key.action()), _ -> new Aggregate(false)).merge(totals));
		final var sceneTotals = new HashMap<SoloScene, Totals>();
		whole.forEach((context, aggregate) -> sceneTotals.put(context, aggregate.freeze()));
		_whole = Map.copyOf(sceneTotals);
	}

	public Header header() { return _header; }
	public Set<SoloKey> soloKeys() { return _solo.keySet(); }
	public int linkedRows() { return _linked.size(); }
	public Optional<Totals> linkedAdvisory(LinkedKey context) { return Optional.ofNullable(_linked.get(context)); }

	public Comparison query(Scene scene, Skill action, ResourceBands bands)
	{
		if (scene.profile() != Profile.GRADED_SOLO_PVE) { return new Comparison(Status.REFUSED, Preference.UNRESOLVED, null, null); }
		final Totals band = _solo.get(new SoloKey(scene, action, bands));
		final Totals whole = _whole.get(new SoloScene(scene, action));
		if (whole == null) { return new Comparison(Status.MISMATCH, Preference.UNRESOLVED, null, null); }
		final Preference preference = band == null ? Preference.UNRESOLVED : preference(band);
		return new Comparison(preference == Preference.UNRESOLVED ? Status.INSUFFICIENT : Status.QUALIFIED, preference, band, whole);
	}

	/** An aggregate over the observed resource distribution, kept separate from any exact-band query. */
	public Comparison queryScene(Scene scene, Skill action)
	{
		if (scene.profile() != Profile.GRADED_SOLO_PVE) { return new Comparison(Status.REFUSED, Preference.UNRESOLVED, null, null); }
		final Totals whole = _whole.get(new SoloScene(scene, action));
		if (whole == null) { return new Comparison(Status.MISMATCH, Preference.UNRESOLVED, null, null); }
		final Preference preference = preference(whole);
		return new Comparison(preference == Preference.UNRESOLVED ? Status.INSUFFICIENT : Status.QUALIFIED, preference, null, whole);
	}

	public Optional<SoloKey> firstQualified()
	{
		return _solo.entrySet().stream().filter(entry -> entry.getKey().action().id() > 0
			&& preference(entry.getValue()) != Preference.UNRESOLVED).map(Map.Entry::getKey).findFirst();
	}

	public long qualifiedRows()
	{
		return _solo.values().stream().filter(totals -> preference(totals) != Preference.UNRESOLVED).count();
	}

	Optional<SoloKey> firstQualifiedScene()
	{
		return _solo.keySet().stream().filter(key -> key.action().id() > 0 &&
			queryScene(key.scene(), key.action()).status() == Status.QUALIFIED).findFirst();
	}

	long qualifiedScenes()
	{
		return _whole.values().stream().filter(totals -> preference(totals) != Preference.UNRESOLVED).count();
	}

	public static String policyEnvelope(List<FollowUp> ordered)
	{
		if (ordered.isEmpty() || ordered.size() > 1024 || ordered.getFirst().skill().id() != 0)
		{ throw new IllegalArgumentException("Unknown modeled strategy"); }
		final var text = new StringBuilder(PhantomCombatScalarTraining.GRADED_MODEL).append("/basic-vs-opener-follow-up\n");
		for (var move : ordered)
		{
			final Skill skill = move.skill();
			text.append(skill.id()).append('/').append(skill.rank()).append('/').append(skill.definition()).append('/')
				.append(move.reuseGroup()).append('/').append(move.kind().name()).append('/')
				.append(values(move.damage(), move.forecast(), move.castMillis(), move.intervalMillis(), move.mp())).append('/')
				.append(move.effects().traits()).append('/').append(move.effects().control()).append('\n');
		}
		return digest(text.toString());
	}

	static Scene capture(Fixture fixture) { return capture(fixture, fixture.move(-1), Profile.LINKED_PVE); }
	static Scene capture(Fixture fixture, Move opener) { return capture(fixture, opener, Profile.GRADED_SOLO_PVE); }

	private static Scene capture(Fixture fixture, Move opener, Profile profile)
	{
		final var actor = fixture.actor();
		final var basic = Objects.requireNonNull(fixture.basic(), "Graded stock fixture required");
		final var ordinary = fixture.move(-1);
		final var attack = new BasicAttack(basic.distance(), basic.range(), basic.ammunitionItem(), basic.ammunition(),
			basic.hitChance(), basic.criticalRate(), basic.damage(), basic.criticalDamage(), basic.mp(),
			ordinary.cycle().castMillis(), ordinary.cycle().intervalMillis());
		final Gear gear = Gear.from(actor.weapon(), basic.family(), basic.grade(), basic.equipment(), fixture.combat(), fixture.hp(), fixture.mp(), attack);
		final var buff = fixture.buff();
		final var effect = new Effect(buff == null ? 0 : buff.skillId(), buff == null ? 0 : buff.skillLevel(), ordinary.effects(), opener.effects());
		final var ordered = new ArrayList<FollowUp>();
		final int moves = fixture.skills().size();
		for (int i = -1; i < moves; i++)
		{
			final Move move = fixture.move(i);
			ordered.add(new FollowUp(move.skill(), move.reuseGroup(), move.kind(), move.cycle().damagePerCast(), move.forecast(),
				move.cycle().castMillis(), move.cycle().intervalMillis(), move.mp(), move.effects()));
		}
		return new Scene(profile, actor.classId(), actor.level(), actor.band(), gear, Target.from(fixture.target()), effect, policyEnvelope(ordered));
	}

	static ResourceBands resources(Fixture fixture, double hp, double mp) { return ResourceBands.of(hp, fixture.hp(), mp, fixture.mp()); }

	private static Preference preference(Totals totals)
	{
		final int pairs = totals.pairs();
		if (pairs < MIN_PAIRED_SAMPLES || totals.executions() * 4 < pairs * 3) { return Preference.UNRESOLVED; }
		final Moments deaths = totals.delta(Metric.DEATHS_AVOIDED);
		final Preference survival = binaryPreference(deaths, pairs);
		if (survival != Preference.UNRESOLVED || deaths.sumSquares() != 0) { return survival; }
		final Moments wins = totals.delta(Metric.WINS_GAINED);
		final Preference success = binaryPreference(wins, pairs);
		if (success != Preference.UNRESOLVED || wins.sumSquares() != 0) { return success; }
		if (totals.candidateOutcomes().get(Outcome.KILL.ordinal()) * 2 < pairs) { return Preference.UNRESOLVED; }
		final Moments efficiency = totals.delta(Metric.EFFICIENCY);
		final double mean = efficiency.mean(pairs);
		// Require an effect above two percentage points plus a conservative sampling margin.
		if (Math.abs(mean) <= 0.02 + 2.4 * efficiency.standardError(pairs)) { return Preference.UNRESOLVED; }
		return mean > 0 ? Preference.CANDIDATE : Preference.BASELINE;
	}

	private static Preference binaryPreference(Moments paired, int samples)
	{
		final double informative = paired.sumSquares();
		// A conservative two-sided sign check, plus material impact across all observed pairs.
		if (informative < 8 || Math.abs(paired.sum()) <= 2.4 * Math.sqrt(informative)
			|| Math.abs(paired.sum()) / samples < 0.10) { return Preference.UNRESOLVED; }
		return paired.sum() > 0 ? Preference.CANDIDATE : Preference.BASELINE;
	}

	private static double improvement(double before, double after)
	{
		return (after - before) / Math.max(1, Math.max(before, after));
	}

	private static final class Aggregate
	{
		private int pairs, executions, noAction, baselineNoAction;
		private final int[] baseline = new int[OUTCOMES], candidate = new int[OUTCOMES], ends;
		private final double[] sums, squares;

		private Aggregate(boolean linked)
		{
			ends = new int[linked ? LINK_ENDS : 0];
			sums = new double[linked ? LINKED_METRICS : SOLO_METRICS];
			squares = new double[sums.length];
		}

		private void outcomes(Outcome first, Outcome second)
		{
			pairs++;
			baseline[first.ordinal()]++;
			candidate[second.ordinal()]++;
			put(Metric.DEATHS_AVOIDED, (first == Outcome.DEATH ? 1 : 0) - (second == Outcome.DEATH ? 1 : 0));
			put(Metric.WINS_GAINED, (second == Outcome.KILL ? 1 : 0) - (first == Outcome.KILL ? 1 : 0));
		}

		private void put(Metric metric, double delta)
		{
			sums[metric.ordinal()] += delta;
			squares[metric.ordinal()] += delta * delta;
		}

		private void solo(Skill opener, Arm first, Arm second)
		{
			outcomes(first.outcome(), second.outcome());
			if (first.firstAction() < 0) { baselineNoAction++; }
			if (second.firstAction() < 0) { noAction++; }
			else if (second.firstAction() == opener.id()) { executions++; }
			put(Metric.TIME_MILLIS, second.millis() - first.millis());
			put(Metric.OWNER_HP, second.hp() - first.hp());
			put(Metric.OWNER_MP, second.mp() - first.mp());
			put(Metric.ENEMY_HP, second.enemyHp() - first.enemyHp());
			put(Metric.ITEM_COST, second.itemCost() - first.itemCost());
			put(Metric.AMMUNITION, second.ammunition() - first.ammunition());
			put(Metric.AMMUNITION_REFUSALS, second.ammunitionRefusals() - first.ammunitionRefusals());
			// Efficiency is considered only after paired survival and success agree.
			put(Metric.EFFICIENCY, 0.40 * improvement(first.hp(), second.hp()) + 0.20 * improvement(second.millis(), first.millis())
				+ 0.15 * improvement(first.mp(), second.mp()) + 0.15 * improvement(second.enemyHp(), first.enemyHp())
				+ 0.10 * improvement(second.itemCost(), first.itemCost()));
		}

		private void linked(LinkedArm first, LinkedArm second)
		{
			outcomes(first.outcome(), second.outcome());
			if (first.ownerActions() == 0) { baselineNoAction++; }
			if (second.linkedActions() == 0) { noAction++; }
			else { executions++; }
			ends[second.end().ordinal()]++;
			put(Metric.TIME_MILLIS, second.millis() - first.millis());
			put(Metric.OWNER_HP, second.ownerHp() - first.ownerHp());
			put(Metric.OWNER_MP, second.ownerMp() - first.ownerMp());
			put(Metric.ENEMY_HP, second.enemyHp() - first.enemyHp());
			put(Metric.ACTIVATION_ITEMS, second.activationItems() - first.activationItems());
			put(Metric.UPKEEP_ITEMS, second.upkeepItems() - first.upkeepItems());
			put(Metric.FOOD, second.food() - first.food());
			put(Metric.REMAINING_FEED, second.remainingFeed() - first.remainingFeed());
			put(Metric.LINKED_HP, second.linkedHp() - first.linkedHp());
			put(Metric.LINKED_MP, second.linkedMp() - first.linkedMp());
			put(Metric.OWNER_ACTIONS, second.ownerActions() - first.ownerActions());
			put(Metric.LINKED_ACTIONS, second.linkedActions() - first.linkedActions());
		}

		private void merge(Totals totals)
		{
			pairs += totals.pairs();
			executions += totals.executions();
			noAction += totals.noAction();
			baselineNoAction += totals.baselineNoAction();
			for (int i = 0; i < OUTCOMES; i++)
			{
				baseline[i] += totals.baselineOutcomes().get(i);
				candidate[i] += totals.candidateOutcomes().get(i);
			}
			for (int i = 0; i < ends.length; i++) { ends[i] += totals.linkedEnds().get(i); }
			for (int i = 0; i < sums.length; i++)
			{
				final Moments metric = totals.deltas().get(i);
				sums[i] += metric.sum();
				squares[i] += metric.sumSquares();
			}
		}

		private Totals freeze()
		{
			final var moments = new ArrayList<Moments>(sums.length);
			for (int i = 0; i < sums.length; i++) { moments.add(new Moments(sums[i], squares[i])); }
			return new Totals(pairs, executions, noAction, baselineNoAction, Arrays.stream(baseline).boxed().toList(),
				Arrays.stream(candidate).boxed().toList(), Arrays.stream(ends).boxed().toList(), moments);
		}
	}

	/** The caller attests and visits each committed pair once while it owns the closed checkpoint. */
	public static final class Builder
	{
		private final Map<SoloKey, Aggregate> _solo = new HashMap<>();
		private final Map<LinkedKey, Aggregate> _linked = new HashMap<>();
		private long _soloPairs, _linkedPairs;

		public void add(Scene scene, Skill candidate, ResourceBands bands, Arm baseline, Arm result)
		{
			if (baseline.firstAction() > 0 || (result.firstAction() >= 0 && result.firstAction() != candidate.id()))
			{ throw new IllegalArgumentException("Pair does not implement the modeled opener policy"); }
			row(_solo, new SoloKey(scene, candidate, bands), false).solo(candidate, baseline, result);
			_soloPairs++;
		}

		public void addLinked(Scene scene, Link link, ResourceBands bands, LinkedArm ownerOnly, LinkedArm coupled)
		{
			if (ownerOnly.linkedActions() != 0 || ownerOnly.end() != End.ABSENT || coupled.end() == End.ABSENT)
			{ throw new IllegalArgumentException("Pair does not implement the linked owner-only policy"); }
			row(_linked, new LinkedKey(scene, link, bands), true).linked(ownerOnly, coupled);
			_linkedPairs++;
		}

		private <K> Aggregate row(Map<K, Aggregate> rows, K key, boolean linked)
		{
			if (_soloPairs + _linkedPairs == MAX_PAIRS) { throw new IllegalArgumentException("SIM export pair bound"); }
			return rows.computeIfAbsent(key, _ ->
			{
				if (_solo.size() + _linked.size() == MAX_ROWS) { throw new IllegalArgumentException("SIM export row bound"); }
				return new Aggregate(linked);
			});
		}

		public Optional<Totals> totals(SoloKey key) { return Optional.ofNullable(_solo.get(key)).map(Aggregate::freeze); }
		public Optional<Totals> totals(LinkedKey key) { return Optional.ofNullable(_linked.get(key)).map(Aggregate::freeze); }

		public Published publish(Path exportDirectory, Header header, long availableBytes) throws IOException
		{
			return publish(exportDirectory, header, availableBytes, _ -> { });
		}

		public Published publish(Path exportDirectory, Header header, long availableBytes, SnapshotCheck check) throws IOException
		{
			if (availableBytes < 0 || _soloPairs != header.graded().pairs() || _linkedPairs != header.linked().pairs())
			{ throw new IOException("SIM export cutoff does not match paired outcomes"); }
			final Path directory = clean(exportDirectory);
			if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Unknown SIM export directory"); }
			final var payload = new BoundedPayload();
			try (var output = new DataOutputStream(payload))
			{
				writeHeader(output, header);
				output.writeInt(_solo.size());
				for (var row : _solo.entrySet().stream().sorted(Map.Entry.comparingByKey(SOLO_ORDER)).toList())
				{
					writeScene(output, row.getKey().scene());
					writeSkill(output, row.getKey().action());
					writeBands(output, row.getKey().bands());
					writeTotals(output, row.getValue().freeze());
				}
				output.writeInt(_linked.size());
				for (var row : _linked.entrySet().stream().sorted(Map.Entry.comparingByKey(LINKED_ORDER)).toList())
				{
					writeScene(output, row.getKey().scene());
					writeLink(output, row.getKey().link());
					writeBands(output, row.getKey().bands());
					writeTotals(output, row.getValue().freeze());
				}
			}
			final var frameBytes = new ByteArrayOutputStream(FRAME_BYTES + payload.bytes.size());
			try (var frame = new DataOutputStream(frameBytes))
			{
				frame.writeInt(MAGIC);
				frame.writeInt(VERSION);
				frame.writeByte(SIMULATED);
				frame.writeInt(payload.bytes.size());
				payload.bytes.writeTo(frame);
			}
			final byte[] framed = frameBytes.toByteArray();
			final byte[] checksum = checksum(framed, framed.length);
			final MessageDigest fileDigest = sha256();
			fileDigest.update(framed);
			final String sha256 = HEX.formatHex(fileDigest.digest(checksum));
			final long bytes = (long) framed.length + SHA_BYTES;
			final Path target = directory.resolve(sha256 + ".sim");
			if (Files.exists(target, LinkOption.NOFOLLOW_LINKS))
			{
				check.validate(open(target, sha256, header.stock()));
				return new Published(target, sha256, bytes, _solo.size(), _linked.size(), true);
			}
			if (bytes > availableBytes) { throw new IOException("SIM_EXPORT_DISK_BUDGET"); }
			final Path temporary = Files.createTempFile(directory, ".sim-", ".pending");
			try
			{
				try (var output = Files.newOutputStream(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS))
				{
					output.write(framed);
					output.write(checksum);
				}
				try (var file = FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) { file.force(true); }
				check.validate(open(temporary, sha256, header.stock()));
				Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
			}
			finally { Files.deleteIfExists(temporary); }
			return new Published(target, sha256, bytes, _solo.size(), _linked.size(), false);
		}
	}

	private static final class BoundedPayload extends OutputStream
	{
		private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		private void reserve(int length) throws IOException
		{
			if ((long) bytes.size() + length > MAX_BYTES - FRAME_BYTES - SHA_BYTES) { throw new IOException("SIM_EXPORT_SIZE_BOUND"); }
		}
		@Override public void write(int value) throws IOException
		{
			reserve(1);
			bytes.write(value);
		}
		@Override public void write(byte[] value, int offset, int length) throws IOException
		{
			reserve(length);
			bytes.write(value, offset, length);
		}
	}

	public static PhantomSimTactics open(Path file, String expectedSha256, String expectedStock) throws IOException
	{
		try
		{
			requirePins(expectedSha256, expectedStock);
			final Path actual = clean(file);
			if (!Files.isRegularFile(actual, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Not a SIM export file"); }
			final byte[] bytes;
			try (var input = Files.newInputStream(actual, LinkOption.NOFOLLOW_LINKS)) { bytes = input.readNBytes(MAX_BYTES + 1); }
			if (bytes.length < FRAME_BYTES + SHA_BYTES || bytes.length > MAX_BYTES) { throw new IOException("Invalid SIM export length"); }
			final int frameLength = bytes.length - SHA_BYTES;
			final byte[] seen = checksum(bytes, frameLength);
			if (!MessageDigest.isEqual(checksum(bytes, bytes.length), HEX.parseHex(expectedSha256))
				|| !MessageDigest.isEqual(seen, Arrays.copyOfRange(bytes, frameLength, bytes.length)))
			{ throw new IOException("SIM export checksum mismatch"); }
			try (var input = new DataInputStream(new ByteArrayInputStream(bytes, 0, frameLength)))
			{
				if (input.readInt() != MAGIC || input.readInt() != VERSION || input.readUnsignedByte() != SIMULATED
					|| input.readInt() != input.available()) { throw new IOException("Invalid SIM export version, source or framing"); }
				final Header header = readHeader(input);
				if (!header.stock().equals(expectedStock)) { throw new IOException("SIM export stock mismatch"); }
				final var solo = new LinkedHashMap<SoloKey, Totals>();
				final int soloCount = rowCount(input, MAX_ROWS);
				SoloKey priorSolo = null;
				for (int i = 0; i < soloCount; i++)
				{
					final var key = new SoloKey(readScene(input), readSkill(input), readBands(input));
					if (priorSolo != null && SOLO_ORDER.compare(priorSolo, key) >= 0) { throw new IOException("SIM solo key is duplicated or out of order"); }
					solo.put(key, readTotals(input, false));
					priorSolo = key;
				}
				final var linked = new LinkedHashMap<LinkedKey, Totals>();
				final int linkedCount = rowCount(input, MAX_ROWS - soloCount);
				LinkedKey priorLinked = null;
				for (int i = 0; i < linkedCount; i++)
				{
					final var key = new LinkedKey(readScene(input), readLink(input), readBands(input));
					if (priorLinked != null && LINKED_ORDER.compare(priorLinked, key) >= 0) { throw new IOException("SIM linked key is duplicated or out of order"); }
					linked.put(key, readTotals(input, true));
					priorLinked = key;
				}
				if (input.read() != -1 || solo.values().stream().mapToLong(Totals::pairs).sum() != header.graded().pairs()
					|| linked.values().stream().mapToLong(Totals::pairs).sum() != header.linked().pairs())
				{ throw new IOException("Export rows do not match the exact paired cutoff"); }
				return new PhantomSimTactics(header, solo, linked);
			}
		}
		catch (IllegalArgumentException e) { throw new IOException("Invalid SIM export values", e); }
	}

	private static int rowCount(DataInputStream input, int maximum) throws IOException
	{
		final int rows = input.readInt();
		if (rows < 0 || rows > maximum || rows * 100L > input.available()) { throw new IOException("SIM export row bound"); }
		return rows;
	}

	private static Path clean(Path path) throws IOException
	{
		final Path absolute = path.toAbsolutePath().normalize();
		if (!absolute.equals(absolute.toRealPath())) { throw new IOException("SIM export path is redirected"); }
		return absolute;
	}

	private static byte[] checksum(byte[] bytes, int length)
	{
		final MessageDigest digest = sha256();
		digest.update(bytes, 0, length);
		return digest.digest();
	}

	private static MessageDigest sha256()
	{
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
	}

	private static void writePin(DataOutputStream output, String pin) throws IOException { output.write(HEX.parseHex(pin)); }
	private static String readPin(DataInputStream input) throws IOException
	{
		final byte[] pin = new byte[SHA_BYTES];
		input.readFully(pin);
		return HEX.formatHex(pin);
	}

	private static void writeUuid(DataOutputStream output, UUID value) throws IOException
	{
		output.writeLong(value.getMostSignificantBits());
		output.writeLong(value.getLeastSignificantBits());
	}

	private static UUID readUuid(DataInputStream input) throws IOException { return new UUID(input.readLong(), input.readLong()); }

	private static void writeHeader(DataOutputStream output, Header header) throws IOException
	{
		output.writeUTF(header.gradedModel());
		output.writeUTF(header.linkedModel());
		writePin(output, header.stock());
		writePin(output, header.originalInputPin());
		writePin(output, header.activeArtifactPin());
		writeCutoff(output, header.graded());
		writeCutoff(output, header.linked());
	}

	private static Header readHeader(DataInputStream input) throws IOException
	{
		if (!input.readUTF().equals(PhantomCombatScalarTraining.GRADED_MODEL) || !input.readUTF().equals("coupled/042/1"))
		{ throw new IOException("SIM export model mismatch"); }
		return new Header(readPin(input), readPin(input), readPin(input), readCutoff(input), readCutoff(input));
	}

	private static void writeCutoff(DataOutputStream output, DomainCutoff cutoff) throws IOException
	{
		output.writeUTF(cutoff.domain());
		writePin(output, cutoff.domainFingerprint());
		writeUuid(output, cutoff.registryId());
		writePin(output, cutoff.storeFingerprint());
		writeUuid(output, cutoff.storeLineage());
		writePin(output, cutoff.proofDigest());
		writePin(output, cutoff.receiptDigest());
		output.writeInt(cutoff.campaigns());
		output.writeLong(cutoff.batches());
		output.writeLong(cutoff.pairs());
		output.writeLong(cutoff.receipts());
	}

	private static DomainCutoff readCutoff(DataInputStream input) throws IOException
	{
		return new DomainCutoff(input.readUTF(), readPin(input), readUuid(input), readPin(input), readUuid(input),
			readPin(input), readPin(input), input.readInt(), input.readLong(), input.readLong(), input.readLong());
	}

	static void writeScene(DataOutputStream output, Scene scene) throws IOException
	{
		output.writeUTF(scene.profile().name());
		output.writeInt(scene.classId());
		output.writeInt(scene.level());
		output.writeInt(scene.levelBand());
		final Gear gear = scene.gear();
		output.writeInt(gear.itemId());
		output.writeUTF(gear.family().name());
		output.writeByte(gear.grade());
		writePin(output, gear.slots());
		writePin(output, gear.combatStats());
		output.writeInt(gear.distance());
		output.writeInt(gear.range());
		output.writeInt(gear.ammunitionItem());
		output.writeLong(gear.ammunition());
		final Target target = scene.target();
		output.writeInt(target.npcId());
		output.writeInt(target.level());
		writePin(output, target.combatStats());
		final Effect effect = scene.effect();
		output.writeInt(effect.skillId());
		output.writeInt(effect.rank());
		writeEffects(output, effect.baselineTraits());
		writeEffects(output, effect.candidateTraits());
		writePin(output, scene.policyEnvelope());
	}

	static Scene readScene(DataInputStream input) throws IOException
	{
		final Profile profile = Profile.valueOf(input.readUTF());
		final int actor = input.readInt();
		final int level = input.readInt();
		final int band = input.readInt();
		final var gear = new Gear(input.readInt(), WeaponType.valueOf(input.readUTF()), input.readUnsignedByte(), readPin(input),
			readPin(input), input.readInt(), input.readInt(), input.readInt(), input.readLong());
		final var target = new Target(input.readInt(), input.readInt(), readPin(input));
		final var effect = new Effect(input.readInt(), input.readInt(), readEffects(input), readEffects(input));
		return new Scene(profile, actor, level, band, gear, target, effect, readPin(input));
	}

	private static void writeEffects(DataOutputStream output, Effects effects) throws IOException
	{
		output.writeLong(effects.traits());
		output.writeLong(effects.control());
	}

	private static Effects readEffects(DataInputStream input) throws IOException { return new Effects(input.readLong(), input.readLong()); }

	static void writeSkill(DataOutputStream output, Skill skill) throws IOException
	{
		output.writeInt(skill.id());
		output.writeInt(skill.rank());
		output.writeLong(skill.definition());
	}

	static Skill readSkill(DataInputStream input) throws IOException { return new Skill(input.readInt(), input.readInt(), input.readLong()); }

	private static void writeLink(DataOutputStream output, Link link) throws IOException
	{
		output.writeUTF(link.role().name());
		output.writeInt(link.actorId());
		output.writeInt(link.level());
		writePin(output, link.activation());
		writePin(output, link.controls());
		writePin(output, link.resources());
	}

	private static Link readLink(DataInputStream input) throws IOException
	{
		return new Link(Subject.valueOf(input.readUTF()), input.readInt(), input.readInt(), readPin(input), readPin(input), readPin(input));
	}

	static void writeBands(DataOutputStream output, ResourceBands bands) throws IOException
	{
		output.writeByte(bands.hp());
		output.writeByte(bands.mp());
	}

	static ResourceBands readBands(DataInputStream input) throws IOException { return new ResourceBands(input.readUnsignedByte(), input.readUnsignedByte()); }

	private static void writeTotals(DataOutputStream output, Totals totals) throws IOException
	{
		output.writeInt(totals.pairs());
		output.writeInt(totals.executions());
		output.writeInt(totals.noAction());
		output.writeInt(totals.baselineNoAction());
		for (int value : totals.baselineOutcomes()) { output.writeInt(value); }
		for (int value : totals.candidateOutcomes()) { output.writeInt(value); }
		for (int value : totals.linkedEnds()) { output.writeInt(value); }
		for (Moments metric : totals.deltas())
		{
			output.writeDouble(metric.sum());
			output.writeDouble(metric.sumSquares());
		}
	}

	private static Totals readTotals(DataInputStream input, boolean linked) throws IOException
	{
		final int pairs = input.readInt();
		final int executed = input.readInt();
		final int noAction = input.readInt();
		final int baselineNoAction = input.readInt();
		final List<Integer> baseline = readCounts(input, OUTCOMES);
		final List<Integer> candidate = readCounts(input, OUTCOMES);
		final List<Integer> ends = readCounts(input, linked ? LINK_ENDS : 0);
		final int width = linked ? LINKED_METRICS : SOLO_METRICS;
		final var moments = new ArrayList<Moments>(width);
		for (int i = 0; i < width; i++) { moments.add(new Moments(input.readDouble(), input.readDouble())); }
		return new Totals(pairs, executed, noAction, baselineNoAction, baseline, candidate, ends, moments);
	}

	private static List<Integer> readCounts(DataInputStream input, int width) throws IOException
	{
		final var counts = new ArrayList<Integer>(width);
		for (int i = 0; i < width; i++) { counts.add(input.readInt()); }
		return counts;
	}

	private static boolean supportedFamily(WeaponType family)
	{
		return switch (family)
		{
			case SWORD, BLUNT, DAGGER, BOW, RAPIER, ANCIENTSWORD -> true;
			default -> false;
		};
	}

	private static boolean counts(List<Integer> counts, int width, int pairs)
	{
		return counts.size() == width && counts.stream().allMatch(count -> count >= 0) && counts.stream().mapToLong(Integer::longValue).sum() == pairs;
	}

	private static boolean binaryDelta(double sum, double squares, int pairs)
	{
		return squares <= pairs && squares >= Math.abs(sum) && (squares - sum) % 2 == 0;
	}

	private static void requirePins(String... pins)
	{
		for (String pin : pins)
		{
			if (pin == null || !pin.matches("[0-9a-f]{64}")) { throw new IllegalArgumentException("Invalid SIM fingerprint"); }
		}
	}

	private static void requireValues(double... facts)
	{
		for (double value : facts)
		{
			if (!Double.isFinite(value) || value < 0 || value > 1_000_000_000_000d) { throw new IllegalArgumentException("Invalid SIM numeric value"); }
		}
	}

	private static String values(double... facts)
	{
		requireValues(facts);
		final var text = new StringBuilder();
		for (double fact : facts) { text.append(Double.toHexString(fact)).append('/'); }
		return text.toString();
	}
}
