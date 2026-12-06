package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Schema of the V2 evidence and queries. The tactical engine owns legality and the stock forecast. */
public final class PhantomCombatKnowledge
{
	private static final int NORMALIZED_SHOT_V1 = 8;

	static int normalizedShotKey(org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot mode)
	{
		return NORMALIZED_SHOT_V1 + switch (mode)
		{
			case NONE -> 0;
			case SS -> 1;
			case SPS -> 2;
			case BSS -> 3;
		};
	}

	static boolean normalizedShotKey(int key) { return key >= NORMALIZED_SHOT_V1 && key < NORMALIZED_SHOT_V1 + 4; }
	public static final int SCHEMA = 2;
	public static final int UNKNOWN = -1;
	public static final int PK_ROUTE = 14;
	public static final int GRADED_TRAINING_ROUTE = 41;
	static final int BASIC_ATTACK_SEQUENCE = Integer.MAX_VALUE;
	public enum Source { NATIVE, LEGACY_V1, SIMULATED }
	public enum Acquisition { UNKNOWN, CLASS_TREE, OTHER_NATIVE }
	public enum ActionKind { SKILL, BASIC_ATTACK }

	/** Dedicated V2 routes give linked participants independent priors without changing older context or receipt widths. */
	public enum Subject
	{
		UNLINKED(0), OWNER(42), SERVITOR(43), PET(44), OWNER_ONLY(45);

		private final int _route;

		Subject(int route) { _route = route; }

		public static Subject of(Context context)
		{
			return switch (context.route())
			{
				case 42 -> OWNER;
				case 43 -> SERVITOR;
				case 44 -> PET;
				case 45 -> OWNER_ONLY;
				default -> UNLINKED;
			};
		}

		public Context in(Context base)
		{
			if (this == UNLINKED || of(base) != UNLINKED) { throw new IllegalArgumentException("Expected an untagged base context and a linked-training subject"); }
			return new Context(_route, base.classId(), base.levelBand(), base.gear(), base.target(), base.targetGear(),
				base.resources(), base.situation(), base.effects(), base.group(), base.previous(), base.observedLevel(),
				base.equipmentTraits(), base.acquisition());
		}
	}

	/** V2 action identity. The reserved 0/0 wire value can only describe an ordinary attack. */
	public record Skill(int id, int rank, long definition)
	{
		public Skill
		{
			if (!(id > 0 && rank > 0) && !(id == 0 && rank == 0 && definition > 0))
			{ throw new IllegalArgumentException("Invalid combat action identity"); }
		}

		public static Skill basicAttack(long definition) { return new Skill(0, 0, definition & Long.MAX_VALUE); }

		public ActionKind kind() { return id == 0 ? ActionKind.BASIC_ATTACK : ActionKind.SKILL; }
	}

	/** Packed functional buckets and, when relevant, one exact control skill/rank. */
	public record Effects(long traits, long control)
	{
		public static final Effects UNKNOWN_EFFECTS = new Effects(0, 0);
		public static final Effects EMPTY = new Effects(1, 0);
		public static final long MULTIPLE_CONTROLS = -1;

		public Effects
		{
			if (traits < 0 || (traits == 0 && control != 0)) { throw new IllegalArgumentException("Invalid effects"); }
		}

		public static Effects observed(int self, int party, int other, int debuffs, long control,
			double physicalAttack, double magicalAttack, double physicalDefense, double magicalDefense,
			double moveSpeed, double attackSpeed, double castSpeed, double mpCost)
		{
			final long counts = count(self) | (count(party) << 3) | (count(other) << 6) | (count(debuffs) << 9);
			final long traits = 1 | (counts << 1) | (bucket(physicalAttack) << 13) | (bucket(magicalAttack) << 19)
				| (bucket(physicalDefense) << 25) | (bucket(magicalDefense) << 31) | (bucket(moveSpeed) << 37)
				| (bucket(attackSpeed) << 43) | (bucket(castSpeed) << 49) | (bucket(mpCost) << 55);
			return new Effects(traits, control);
		}

		private static long count(int value) { return Math.clamp(value, 0, 7); }
		private static long bucket(double stat)
		{
			return Double.isFinite(stat) && stat >= 0 ? Math.min(63, 1 + (int) (4 * Math.log1p(stat) / Math.log(2))) : 0;
		}
	}

	/** Zero enemy size is unknown. The two role rosters use sorted four-bit role IDs, zero for unknown. */
	public record Group(int allies, int opponents, int ownRole, int supportRoles, boolean raid,
		long alliedRoles, long opposingRoles)
	{
		public Group
		{
			if (allies < 1 || allies > 9 || opponents < 0 || opponents > 9 || ownRole < 0 || ownRole > 255
				|| supportRoles < 0 || supportRoles > 65535 || (alliedRoles >>> (allies * 4)) != 0
				|| (opposingRoles >>> (opponents * 4)) != 0) { throw new IllegalArgumentException("Invalid group traits"); }
		}

		long packed() { return allies | (opponents << 4) | (ownRole << 8) | ((long) supportRoles << 16) | (raid ? 1L << 32 : 0); }
	}

	/** target and targetGear carry native NPC facts or the existing public-only PvP view. */
	public record Context(int route, int classId, int levelBand, int gear, int target, int targetGear,
		int resources, int situation, Effects effects, Group group, int previous, int observedLevel, int equipmentTraits,
		Acquisition acquisition)
	{
		public Context
		{
			if (route <= 0 || route > 255 || classId < UNKNOWN || classId > 65534 || levelBand < UNKNOWN
				|| levelBand > 65534 || previous < 0 || effects == null || acquisition == null || (classId == UNKNOWN && levelBand != UNKNOWN)
				|| (observedLevel != UNKNOWN && (levelBand <= 0 || observedLevel < levelBand || observedLevel - levelBand >= 5)))
			{ throw new IllegalArgumentException("Invalid combat context"); }
		}

		public Context(int route, int classId, int levelBand, int gear, int target, int targetGear,
			int resources, int situation, Effects effects, Group group, int previous)
		{
			this(route, classId, levelBand, gear, target, targetGear, resources, situation, effects, group, previous,
				UNKNOWN, UNKNOWN, Acquisition.UNKNOWN);
		}

		Context after(int preceding)
		{
			return new Context(route, classId, levelBand, gear, target, targetGear, resources, situation, effects, group, preceding,
				observedLevel, equipmentTraits, acquisition);
		}
	}

	/** Epoch and spawn identity delimit native independent encounters for each exact skill/rank. */
	public record Episode(UUID boot, int actor, long epoch, int target, int instance, long spawn)
	{
		public Episode
		{
			if (boot == null || actor <= 0 || epoch <= 0 || target <= 0 || spawn <= 0)
			{ throw new IllegalArgumentException("Invalid combat episode"); }
		}
	}

	/** Exact native issuance metadata. Episode supplies the actual source, epoch and target spawn. */
	public record NativeLink(UUID serverBoot, long profile, int owner, int linked, long generation, int template,
		int level, int activationId, int activationRank, long event, Subject subject)
	{
		public NativeLink
		{
			if (serverBoot == null || profile <= 0 || owner <= 0 || linked <= 0 || owner == linked || generation <= 0 || template <= 0
				|| level <= 0 || activationId <= 0 || activationRank < 0 || event <= 0
				|| subject != Subject.OWNER && subject != Subject.SERVITOR && subject != Subject.PET)
			{ throw new IllegalArgumentException("Invalid native linked issuance"); }
		}

		Episode episode(int actor, long epoch, int target, int instance, long spawn, Skill skill)
		{
			if ((subject == Subject.OWNER ? owner : linked) != actor) { throw new IllegalArgumentException("Native linked subject differs from source"); }
			final String value = "native-linked/042/1/" + this + "/" + actor + "/" + epoch + "/" + target + "/" + instance + "/" + spawn + "/" + skill;
			final var exact = ByteBuffer.wrap(HexFormat.of().parseHex(PhantomCombatScenarioGenerator.digest(value)));
			return new Episode(new UUID(exact.getLong(), exact.getLong()), actor, epoch, target, instance, spawn);
		}
	}

	static final int ORDINARY_ACTION_ROUTE = 61;
	private static final long BASIC_ACTION_DEFINITION = 0x0610000000000000L;

	static long basicActionDefinition(int weapon, org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot shot)
	{
		return BASIC_ACTION_DEFINITION | ((long) shot.ordinal() << 32) | Integer.toUnsignedLong(weapon);
	}

	static boolean actionQuery(PhantomCombatKnowledgeStore.Query query)
	{
		final var context = query.context();
		return query.source() == Source.NATIVE && query.profile() == 0 && context.route() == ORDINARY_ACTION_ROUTE
			&& normalizedShotKey(query.decisionShots()) && context.classId() >= 0 && context.observedLevel() > 0
			&& context.gear() > 0 && context.target() > 0 && context.group() == null
			&& context.effects().traits() != 0 && context.effects().control() == 0 && query.skill().definition() > 0;
	}

	public static final class Sample
	{
		final Source source;
		final Episode episode;
		final long profile;
		final Skill skill;
		final Context context;
		final double expected;
		final double observed;
		final long time;
		final NativeLink nativeLink;
		final int decisionShots;
		final double decisionExpected;
		final PhantomCombatKnowledgeStore.Query ordinaryAction;
		final double ordinaryExpected;

		private Sample(Source source, Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time, NativeLink nativeLink)
		{
			this(source, episode, profile, skill, context, expected, observed, time, nativeLink, -1);
		}

		private Sample(Source source, Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time, NativeLink nativeLink, int decisionShots)
		{
			this(source, episode, profile, skill, context, expected, observed, time, nativeLink, decisionShots, expected);
		}

		private Sample(Source source, Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time, NativeLink nativeLink, int decisionShots, double decisionExpected)
		{
			this(source, episode, profile, skill, context, expected, observed, time, nativeLink, decisionShots, decisionExpected, null, 0);
		}

		private Sample(Source source, Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time, NativeLink nativeLink, int decisionShots, double decisionExpected,
			PhantomCombatKnowledgeStore.Query ordinaryAction, double ordinaryExpected)
		{
			final boolean ordinary = source == Source.NATIVE && context != null && context.route() == ORDINARY_ACTION_ROUTE;
			if (profile < 0 || (profile == 0 && source != Source.SIMULATED)
				|| !Double.isFinite(expected) || expected <= 0 || !Double.isFinite(observed)
				|| observed < 0 || (observed == 0 && !ordinary) || observed > Float.MAX_VALUE || time <= 0
				|| (skill != null && skill.kind() == ActionKind.BASIC_ATTACK
					&& (source == Source.LEGACY_V1 || context == null || (!ordinary && context.route() != GRADED_TRAINING_ROUTE && Subject.of(context) == Subject.UNLINKED))))
			{ throw new IllegalArgumentException("Invalid combat observation"); }
			this.source = source;
			this.episode = Objects.requireNonNull(episode);
			this.profile = profile;
			this.skill = Objects.requireNonNull(skill);
			this.context = Objects.requireNonNull(context);
			this.expected = expected;
			this.observed = observed;
			this.time = time;
			this.nativeLink = nativeLink;
			this.decisionShots = decisionShots;
			this.decisionExpected = decisionExpected;
			this.ordinaryAction = ordinaryAction;
			this.ordinaryExpected = ordinaryExpected;
		}

		public static Sample simulated(Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time)
		{
			if (profile <= 0) { throw new IllegalArgumentException("Invalid personal simulation profile"); }
			return new Sample(Source.SIMULATED, episode, profile, skill, context, expected, observed, time, null);
		}

		Sample forSharedSimulation()
		{
			if (source != Source.SIMULATED) { throw new IllegalArgumentException("Shared training requires simulated evidence"); }
			return new Sample(source, episode, 0, skill, context, expected, observed, time, null);
		}

		static Sample nativeDamage(Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time)
		{
			return new Sample(Source.NATIVE, episode, profile, skill, context, expected, observed, time, null);
		}

		static Sample nativeDecisionDamage(Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time, int shots)
		{
			return new Sample(Source.NATIVE, episode, profile, skill, context, expected, observed, time, null, shots);
		}

		static Sample nativeAction(Episode episode, long profile, PhantomCombatKnowledgeStore.Query query,
			double expected, double observed, boolean miss, long time)
		{
			if (!actionQuery(query) || (miss ? observed != 0 : observed <= 0))
			{ throw new IllegalArgumentException("Invalid native action settlement"); }
			return new Sample(Source.NATIVE, episode, profile, query.skill(), query.context(), expected, observed, time,
				null, query.decisionShots());
		}

		Sample withOrdinaryAction(PhantomCombatKnowledgeStore.Query query, double stock)
		{
			if (source != Source.NATIVE || nativeLink != null || !actionQuery(query) || !skill.equals(query.skill())
				|| observed <= 0 || !(stock > 0) || !Double.isFinite(stock))
			{ throw new IllegalArgumentException("Invalid ordinary cast settlement"); }
			return new Sample(source, episode, profile, skill, context, expected, observed, time, null, decisionShots,
				decisionExpected, query, stock);
		}

		static Sample nativeShotDamage(Episode episode, long profile, Skill skill, Context context,
			double expected, double observed, long time, int shots, double decisionExpected)
		{
			if (!normalizedShotKey(shots) || context.route() != 1 || !(decisionExpected > 0) || !Double.isFinite(decisionExpected))
			{ throw new IllegalArgumentException("Invalid normalized native shot observation"); }
			return new Sample(Source.NATIVE, episode, profile, skill, context, expected, observed, time, null, shots, decisionExpected);
		}

		static Sample nativeLinkedDamage(Episode episode, NativeLink link, Skill skill, Context context, double expected, double observed, long time)
		{
			if (link.subject() != Subject.of(context) || !link.episode(episode.actor(), episode.epoch(), episode.target(), episode.instance(), episode.spawn(), skill).equals(episode))
			{ throw new IllegalArgumentException("Native linked receipt does not commit its issuance"); }
			return new Sample(Source.NATIVE, episode, link.profile(), skill, context, expected, observed, time, link);
		}
	}

	public record Forecast(double predicted, long episodes, double variance, double confidence,
		double meanObserved, long latest, long classEpisodes, long effectEpisodes, long sequenceEpisodes,
		long personalEpisodes, long situationEpisodes, long groupEpisodes)
	{
		public long deficit(long desired, long matchingEpisodes) { return Math.max(0, desired - matchingEpisodes); }
	}

	static final int PRIOR = 0, CLASS = 1, EFFECT = 2, SITUATION = 3, SEQUENCE = 4, PERSONAL = 5, GROUP = 6, LAYERS = 7;
	static final int NATIVE_LINK_ROWS = 3;
	static final int MAX_ROWS_PER_RECEIPT = LAYERS + NATIVE_LINK_ROWS;
	private static final long HALF_LIFE = 7L * 24 * 60 * 60 * 1000;

	/** Each layer is a projection. A query uses one root count and shrinks toward compatible projections. */
	static Key[] keys(Source source, long profile, Skill skill, Context context)
	{
		return keys(source, profile, skill, context, false);
	}

	static Key[] keys(Source source, long profile, Skill skill, Context context, boolean sharedSimulation)
	{
		final long scope = ((long) context.acquisition().ordinal() << 24) | ((long) source.ordinal() << 8) | context.route();
		final long action = pair(skill.id(), skill.rank());
		final long level = ((long) (context.classId() + 1) << 16) | (context.levelBand() + 1);
		final long equipmentAndResources = pair(context.gear(), context.resources());
		final long targetAndGear = pair(context.target(), context.targetGear());
		final long definition = skill.definition();
		final var keys = new Key[LAYERS];
		keys[PRIOR] = new Key(scope, action, definition, 0, 0, 0);
		if (context.classId() != UNKNOWN)
		{
			keys[CLASS] = new Key(scope | ((long) CLASS << 16), action, definition, level, 0, 0);
			if (profile > 0) { keys[PERSONAL] = new Key(scope | ((long) PERSONAL << 16), action, definition, level, 0, profile); }
		}
		if (context.effects().traits() != 0)
		{
			keys[EFFECT] = new Key(scope | ((long) EFFECT << 16), action, definition, level, context.effects().traits(), context.effects().control());
		}
		keys[SITUATION] = new Key(scope | ((long) SITUATION << 16), action, definition, equipmentAndResources, targetAndGear,
			pair(context.situation(), context.equipmentTraits()));
		if (sharedSimulation && source == Source.SIMULATED)
		{
			// The versioned scalar projection includes class, loadout, target, effects and starting resources together.
			final var digest = ByteBuffer.wrap(HexFormat.of().parseHex(PhantomCombatScenarioGenerator.digest(context.toString())));
			keys[SITUATION] = new Key(scope | ((long) SITUATION << 16), action, definition, digest.getLong(), digest.getLong(), digest.getLong());
		}
		if (context.previous() > 0)
		{
			keys[SEQUENCE] = new Key(scope | ((long) SEQUENCE << 16), action, definition, level, context.previous(), 0);
		}
		if (context.group() != null)
		{
			keys[GROUP] = new Key(scope | ((long) GROUP << 16), action, definition, context.group().packed(),
				context.group().alliedRoles(), context.group().opposingRoles());
		}
		return keys;
	}

	static Forecast forecast(Stats[] totals, double expected, long now)
	{
		final var root = totals[PRIOR];
		final double effective = root.weightAt(now);
		final double confidence = effective < 8 ? 0 : effective / (effective + 12);
		double mean = root.mean();
		double normalizer = 1;
		for (int layer = CLASS; layer < LAYERS; layer++)
		{
			final var local = totals[layer];
			final double weight = local.weightAt(now);
			if (weight >= 8)
			{
				final double strength = weight / (weight + (layer == PERSONAL ? 32 : 12));
				mean += strength * local.mean();
				normalizer += strength;
			}
		}
		// Each projection can shape the mean. The root spends its confidence only once.
		final double estimate = mean / normalizer * confidence;
		return new Forecast(Math.min(Double.MAX_VALUE, expected * (1 + estimate)), root.count(), root.variance(), confidence,
			root.count() == 0 ? 0 : root.observed() / root.count(), root.latest(), totals[CLASS].count(),
			totals[EFFECT].count(), totals[SEQUENCE].count(), totals[PERSONAL].count(), totals[SITUATION].count(), totals[GROUP].count());
	}

	static Key decisionEvidenceKey(Skill skill, Context context, int shots)
	{
		// Supplement the original situation projection without another ledger receipt or root count.
		final long scope = ((normalizedShotKey(shots) ? 2L : 1L) << 32) | ((long) context.acquisition().ordinal() << 24)
			| ((long) SITUATION << 16) | ((long) Source.NATIVE.ordinal() << 8) | context.route();
		final var digest = ByteBuffer.wrap(HexFormat.of().parseHex(PhantomCombatScenarioGenerator.digest(context + "#" + shots)));
		return new Key(scope, pair(skill.id(), skill.rank()), skill.definition(), digest.getLong(), digest.getLong(), digest.getLong());
	}

	static Key actionMissKey(Skill skill, Context context, int shots)
	{
		final Key key = decisionEvidenceKey(skill, context, shots);
		return new Key(key.scope() + (1L << 34), key.action(), key.definition(), key.first(), key.second(), key.third());
	}

	static boolean supportsNativeDecision(Stats stats, long now)
	{
		return stats.latest() <= now && now - stats.latest() <= HALF_LIFE
			&& stats.weightAt(now) >= 8 && stats.variance() <= 0.04;
	}

	static long pair(int high, int low) { return ((long) high << 32) | Integer.toUnsignedLong(low); }

	/** Moments are stored at the last observation time and re-anchored on merge. */
	record Stats(long count, double weight, double sum, double squares, double observed, long latest)
	{
		static final Stats EMPTY = new Stats(0, 0, 0, 0, 0, 0);
		Stats plus(Stats other)
		{
			if (count == 0) { return other; }
			final long time = Math.max(latest, other.latest);
			final double left = decay(time - latest), right = decay(time - other.latest);
			return new Stats(count + other.count, weight * left + other.weight * right, sum * left + other.sum * right,
				squares * left + other.squares * right, observed + other.observed, time);
		}

		private static double decay(long age) { return age <= 0 ? 1 : Math.pow(0.5, age / (double) HALF_LIFE); }
		double weightAt(long now) { return weight * decay(now - latest); }
		double mean() { return count == 0 ? 0 : sum / weight; }
		double variance() { return count == 0 ? 0 : Math.max(0, squares / weight - mean() * mean()); }
	}

	record Key(long scope, long action, long definition, long first, long second, long third) implements Comparable<Key>
	{
		static final int BYTES = 48;
		void write(ByteBuffer buffer)
		{
			buffer.putLong(scope).putLong(action).putLong(definition).putLong(first).putLong(second).putLong(third);
		}

		static Key read(ByteBuffer buffer, int offset)
		{
			return new Key(buffer.getLong(offset), buffer.getLong(offset + 8), buffer.getLong(offset + 16),
				buffer.getLong(offset + 24), buffer.getLong(offset + 32), buffer.getLong(offset + 40));
		}

		@Override
		public int compareTo(Key other)
		{
			int c = Long.compare(scope, other.scope);
			if (c == 0) { c = Long.compare(action, other.action); }
			if (c == 0) { c = Long.compare(definition, other.definition); }
			if (c == 0) { c = Long.compare(first, other.first); }
			if (c == 0) { c = Long.compare(second, other.second); }
			return c != 0 ? c : Long.compare(third, other.third);
		}
	}

	private PhantomCombatKnowledge() { }
}
