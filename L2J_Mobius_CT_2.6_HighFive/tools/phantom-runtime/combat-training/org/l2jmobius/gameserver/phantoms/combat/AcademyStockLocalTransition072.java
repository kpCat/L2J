package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.Condition;
import org.l2jmobius.gameserver.model.conditions.ConditionLogicAnd;
import org.l2jmobius.gameserver.model.conditions.ConditionLogicOr;
import org.l2jmobius.gameserver.model.conditions.ConditionMinDistance;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** Local stock state writes. The caller supplies the exact state at the native admission boundary. */
final class AcademyStockLocalTransition072
{
	static final String SCHEMA = "ACADEMY_STOCK_LOCAL_TRANSITION/1";
	static final String FLIGHT_DISTANCE = "stockLocalFlightDistance072";
	private static final String ENGINE = "eb096de00967455ee52ee4330ed8b26c00b086358c9503dfc0026659593b51ea";

	/** A necessary lower bound from the loaded cast predicates. Other native conditions remain in force. */
	static int minimumFlightDistance(Skill rank) throws ReflectiveOperationException
	{
		final Field conditions = Skill.class.getDeclaredField("_preCondition");
		final Field distance = ConditionMinDistance.class.getDeclaredField("_distance");
		conditions.setAccessible(true);
		distance.setAccessible(true);
		if (!(conditions.get(rank) instanceof List<?> list)) { return 0; }
		int minimum = 0;
		for (Object entry : list) { minimum = Math.max(minimum, distanceBound((Condition) entry, distance)); }
		return minimum;
	}

	private static int distanceBound(Condition condition, Field distance) throws IllegalAccessException
	{
		if (condition.getClass() == ConditionMinDistance.class) { return distance.getInt(condition); }
		if (condition.getClass() == ConditionLogicAnd.class)
		{
			int minimum = 0;
			for (Condition term : ((ConditionLogicAnd) condition).conditions) { minimum = Math.max(minimum, distanceBound(term, distance)); }
			return minimum;
		}
		if (condition.getClass() == ConditionLogicOr.class)
		{
			int minimum = Integer.MAX_VALUE;
			for (Condition term : ((ConditionLogicOr) condition).conditions) { minimum = Math.min(minimum, distanceBound(term, distance)); }
			return minimum == Integer.MAX_VALUE ? 0 : minimum;
		}
		return 0;
	}

	enum Kind
	{
		FLIGHT("SkillFly", "FLIGHT", "DISTANCE", "AFTER_NATIVE_FLIGHT_TARGET_AND_PATH"),
		CHANNEL_DEBIT("ChannelUpkeep", "DEBIT", "MP_CHANNEL_COST", "AFTER_REGISTERED_PLAYER_CHANNEL_TICK_ADMISSION"),
		PET_FEED("PetFood", "APPLY", "FEED", "AFTER_EXACT_NATIVE_PET_FOOD_DEBIT");

		final String handler;
		final String phase;
		final String operation;
		final String contract;

		Kind(String handler, String phase, String operation, String guard)
		{
			this.handler = handler;
			this.phase = phase;
			this.operation = operation;
			contract = SCHEMA + "/" + name() + "/" + guard;
		}

		boolean matches(String binding) { return binding.startsWith("null/" + handler + "/NONE/"); }
	}

	record Witness(Kind kind, String fixture, String rank, long seed, double before, double predicted, double observed)
	{
		String row()
		{
			return String.join("\t", kind.name(), fixture, rank, Long.toString(seed), Double.toString(before),
				Double.toString(predicted), Double.toString(observed));
		}
	}

	static Kind bind(Objective objective, Recipe recipe, String executor)
	{
		if (recipe == null || recipe.setup() == null || recipe.holdout() || !objective.blindFixturePin().isEmpty()
			|| !AcademyInitialComposition072.ordinarySource(objective)) { return null; }
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (rank == null || !rank.isActive() || rank.isGMSkill()) { return null; }
		if (executor.equals("PET_MEAL"))
		{
			return AcademyPetFood068.foodRank(recipe.setup().petMeal().item()) == rank ? Kind.PET_FEED : null;
		}
		if (!executor.equals("ACTOR")) { return null; }
		if (rank.getFlyType() != null) { return Kind.FLIGHT; }
		return rank.isChanneling() && rank.getMpPerChanneling() > 0 ? Kind.CHANNEL_DEBIT : null;
	}

	/** Creature copies the actual admitted target coordinates at this exact write boundary. */
	static Location flight(Player source, Creature admittedTarget, Skill rank)
	{
		return rank == null || rank.getFlyType() == null || source == admittedTarget || admittedTarget == null
			|| source.getInstanceId() != admittedTarget.getInstanceId() ? null : new Location(admittedTarget);
	}

	record ChannelTick(boolean continues, double mpAfter) { }

	/** The registered tick stops on insufficient MP. Only the admitted debit uses the rank cost. */
	static Optional<ChannelTick> channelTick(Skill rank, double currentMp)
	{
		if (rank == null || !rank.isChanneling() || rank.getMpPerChanneling() <= 0 || !Double.isFinite(currentMp) || currentMp < 0)
		{ return Optional.empty(); }
		final int cost = rank.getMpPerChanneling();
		return Optional.of(currentMp >= cost ? new ChannelTick(true, currentMp - cost) : new ChannelTick(false, currentMp));
	}

	/** The native single-purpose PetFood handler uses this rank and feed rate, then Pet caps the value. */
	static int fedAfter(Skill rank, int before, int maximum)
	{
		return Math.min(maximum, before + rank.getFeed() * RatesConfig.PET_FOOD_RATE);
	}

	static Witness measure(Kind kind, Objective objective, long seed, Result result)
	{
		if (!result.outcome().equals("MEASURED") || result.opening() == null || result.opening().compared()
			|| result.opening().skillId() != objective.first() || !AcademyKnowledge.validComponentContext(result.opening().relation()))
		{ return null; }
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (rank == null) { return null; }
		final var data = result.metrics();
		for (var atom : result.atoms())
		{
			if (atom.ordinal() != -1 || !atom.scope().equals("INTRINSIC") || !kind.handler.equals(atom.handler())
				|| !kind.phase.equals(atom.phase()) || !kind.operation.equals(atom.operation()) || atom.skillId() != rank.getId()
				|| atom.rank() != rank.getLevel() || atom.sourceId() != atom.targetId() || atom.instanceId() <= 0 || atom.ownerEpoch() <= 0)
			{ continue; }
			if (kind == Kind.PET_FEED
				? atom.ownerId() == atom.sourceId() || data.getOrDefault("petMealConsumed", -1d) != 1
				: atom.ownerId() != atom.sourceId() || atom.sourceId() != data.getOrDefault("primitiveSourceId", -1d)
					|| atom.ownerEpoch() != data.getOrDefault("primitiveOwnerEpoch", -1d)
					|| atom.instanceId() != data.getOrDefault("primitiveInstanceId", -1d))
			{ return null; }
			final double expected = switch (kind)
			{
				case FLIGHT -> data.getOrDefault(FLIGHT_DISTANCE, Double.NaN);
				case CHANNEL_DEBIT -> channelTick(rank, atom.before()).filter(ChannelTick::continues).map(ChannelTick::mpAfter).orElse(Double.NaN);
				case PET_FEED -> fedAfter(rank, (int) atom.before(), data.getOrDefault("petMealMaxFed", -1d).intValue());
			};
			if (!matches(kind, atom.before(), expected, atom.after()))
			{ throw new IllegalStateException("ACADEMY_LOCAL_TRANSITION_COUNTEREXAMPLE " + kind + " " + expected + " " + atom.after()); }
			return new Witness(kind, objective.fixturePin(), rank.getId() + ":" + rank.getLevel(), seed, atom.before(), expected, atom.after());
		}
		return null;
	}

	static void requireEngine(String environment) throws IOException
	{
		require(environment.startsWith(ENGINE + "\t") && AcademyKnowledge.enginePin().equals(ENGINE),
			"exact stock Creature, SkillChannelizer, CreatureStatus and Pet authority");
	}

	static Set<Kind> readParity(Path file, String pin, String environment) throws Exception
	{
		requireEngine(environment);
		require(Files.size(file) <= 16 * 1024 && digest(file).equals(pin), "bounded sealed local transition parity");
		final var rows = Files.readAllLines(file);
		require(rows.size() >= 4 && rows.getFirst().equals(SCHEMA) && rows.get(1).equals(environment),
			"local transition parity uses the exact native environment");
		final Map<Kind, Set<String>> ranks = new EnumMap<>(Kind.class);
		final var fixtures = new HashSet<String>();
		final var seeds = new HashSet<Long>();
		for (String line : rows.subList(2, rows.size()))
		{
			final var fields = line.split("\t", -1);
			require(fields.length == 8 && fields[1].matches("[a-f0-9]{64}") && fields[2].matches("[1-9][0-9]*:[1-9][0-9]*")
				&& fixtures.add(fields[1]) && seeds.add(Long.parseLong(fields[3])), "independent stock transition witness");
			final var nativeResult = AcademyCampaign.plain(file.getParent().resolve(fields[1] + ".tsv"));
			require(Files.size(nativeResult) <= AcademyCampaign.RESULT_LIMIT && digest(nativeResult).equals(fields[7]),
				"local transition certificate keeps its exact native source observation");
			final var kind = Kind.valueOf(fields[0]);
			final var payload = Files.readString(nativeResult);
			final var head = payload.split("\n", 3);
			require(head.length == 3 && head[0].matches("[a-f0-9]{64}"), "sealed native transition observation");
			final var job = Job.decode(head[1]);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var setup = job.recipe().setup();
			require(job.phase() == Phase.FIT && !job.baseline() && Job.fixturePin(job.recipe()).equals(fields[1])
				&& job.recipe().seed() == Long.parseLong(fields[3]) && objective.fixturePin().equals(fields[1])
				&& objective.matchesFixture(job.recipe()) && setup != null, "source recipe of a native FIT observation");
			final var executor = AcademyInitialCurriculum072.receiptExecutor(setup, AcademyInitialComposition072.ordinaryScene(setup));
			final var witness = measure(kind, objective, job.recipe().seed(), AcademyCampaignWorker.decode(payload, head[0], job));
			require(bind(objective, job.recipe(), executor) == kind && witness != null
				&& line.equals(witness.row() + "\t" + fields[7]), "independent replay of the stock transition prediction");
			ranks.computeIfAbsent(kind, unused -> new HashSet<>()).add(fields[2]);
		}
		require(ranks.values().stream().allMatch(sample -> sample.size() >= 2), "two exact native ranks per local state family");
		return Set.copyOf(ranks.keySet());
	}

	private static boolean matches(Kind kind, double before, double expected, double observed)
	{
		return Double.isFinite(before) && before >= 0 && Double.isFinite(expected) && Double.isFinite(observed)
			&& Math.abs(expected - observed) <= Math.max(1e-9, 8 * Math.ulp(expected))
			&& switch (kind)
			{
				case FLIGHT -> before == 0 && observed > 0;
				case CHANNEL_DEBIT -> observed >= 0 && observed < before;
				case PET_FEED -> observed > before && observed == Math.rint(observed);
			};
	}

	private AcademyStockLocalTransition072() { }
}
