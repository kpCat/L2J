package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairRecovery;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipient;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialPrivateDispatch072.Boundary;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialPrivateDispatch072.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Pull;

/** Residual channels which belong to an owned native scene, rather than one XML effect slot. */
enum AcademyInitialSceneOutcome072 implements AcademyInitialEventLaw072.NativeOutcome
{
	MOUNT("PET_CALL/ground-mount", "Mount"),
	SOCIAL_PULL("FIELD_PULL", "SocialPull"),
	RAID_REGROUP("PAIRED_RAID", "RaidRegroup"),
	RAID_RECOVERY("PAIRED_RAID_RECOVERY", "RaidPairRecovery"),
	PET_MEAL("PET_MEAL", "PetFood"),
	PET_MEAL_WITH_STOCK_FEED("PET_MEAL", "PetFood"),
	EQUIPPED_ESCAPE("", "Escape");

	private static final String PREFIX = "ACADEMY_NATIVE_SCENE_OUTCOME/1/";
	private static final String MEAL = "null/PetFood/NONE/PET_FEED/PRIVATE_SCENE_REQUIRED";
	static final String RECOVERY_STATE = "ACADEMY_STOCK_RAID_PAIR_RECOVERY/1/AFTER_NATIVE_ADMISSION";
	private static final Map<String, AcademyInitialSceneOutcome072> CONTRACTS = Arrays.stream(values())
		.collect(Collectors.toUnmodifiableMap(outcome -> outcome.contract, outcome -> outcome));

	private final String executor;
	private final String handler;
	private final String shape;
	final String contract;

	AcademyInitialSceneOutcome072(String executor, String handler)
	{
		this.executor = executor;
		this.handler = handler;
		final String outputs = name().equals("RAID_RECOVERY") || name().equals("EQUIPPED_ESCAPE") ? "\nTERMINAL_V2" : "";
		shape = PhantomCombatScenarioGenerator.digest(String.join("\n", PREFIX, name(), executor, handler) + outputs);
		contract = PREFIX + shape + "/" + name();
	}

	static AcademyInitialSceneOutcome072 fromContract(String contract) { return CONTRACTS.get(contract); }

	/** Meal setup enters with a fresh clanless owner. A direct positive hall predicate is mandatory. */
	static String preparationRefusal(AcademyScenarioSpec setup)
	{
		final var meal = setup.petMeal();
		if (meal == null || setup.petCall() != null) { return ""; }
		final var control = ItemData.getInstance().getTemplate(meal.pet().id());
		return control != null && !control.directClanHallIds().isEmpty() && !control.directClanHallIds().contains(0)
			? "ACADEMY_STOCK_PET_CONTROL/1/REQUIRED_CLAN_HALL_WITH_CLANLESS_OWNER" : "";
	}

	static AcademyInitialSceneOutcome072 opening(AcademyScenarioSpec setup)
	{
		if (setup.groundMount()) { return MOUNT; }
		if (setup.fieldPull() == Pull.DAMAGE) { return SOCIAL_PULL; }
		return setup.pairedRaid() && !setup.pairedRaidRecovery() ? RAID_REGROUP : null;
	}

	static AcademyInitialSceneOutcome072 bind(Objective objective, String operation, Boundary boundary, String executor,
		AcademyInitialSceneOutcome072 opening, boolean stockFeed)
	{
		if (opening != null && opening.executor.equals(executor) && operation.startsWith("BASIC_OR_SCENE/")
			&& AcademyInitialEffectOutcome072.openingAttack(objective) && objective.linkedSource().isEmpty())
		{ return opening; }
		if (executor.equals(PET_MEAL.executor) && operation.equals(MEAL)) { return stockFeed ? PET_MEAL_WITH_STOCK_FEED : PET_MEAL; }
		if (boundary == null) { return null; }
		if (boundary.route() == Route.EQUIPPED_ESCAPE && operation.equals("GENERAL/Escape/TELEPORT/EXTERNAL_WORLD/EXCLUDED"))
		{ return EQUIPPED_ESCAPE; }
		return executor.equals(RAID_RECOVERY.executor) && boundary.route() == Route.STOCK_EVENT
			&& boundary.event().equals("RAID_PAIR_RECOVERY") && operation.equals(AcademyInitialEventLaw072.INTRINSIC_EVENT) ? RAID_RECOVERY : null;
	}

	@Override
	public String shape() { return shape; }

	// This fixture has one parent dispatch, delegated to the measured native
	// episode. The contract does not assert a sequence of its internal actions.
	String parentDelegation() { return "ACADEMY_NATIVE_SCENE_DELEGATION/1/" + name() + "/" + shape; }

	@Override
	public boolean matches(Objective objective, Recipe recipe)
	{
		final var setup = recipe.setup();
		if (setup == null || recipe.holdout() || !objective.component() || !objective.matchesFixture(recipe)) { return false; }
		if (!executor.isEmpty() && !executor.equals(AcademyInitialCurriculum072.receiptExecutor(setup,
			AcademyInitialComposition072.ordinaryScene(setup)))) { return false; }
		if (this == MOUNT || this == SOCIAL_PULL || this == RAID_REGROUP)
		{
			return opening(setup) == this && AcademyInitialEffectOutcome072.openingAttack(objective)
				&& objective.linkedSource().isEmpty();
		}
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (rank == null) { return false; }
		if (this == PET_MEAL || this == PET_MEAL_WITH_STOCK_FEED)
		{
			final var meal = setup.petMeal();
			return meal != null && meal.item() > 0 && AcademyPetFood068.foodRank(meal.item()) == rank;
		}
		final var boundary = AcademyInitialPrivateDispatch072.boundary(objective, recipe, rank);
		return boundary != null && (this == EQUIPPED_ESCAPE ? boundary.route() == Route.EQUIPPED_ESCAPE
			: boundary.route() == Route.STOCK_EVENT && boundary.event().equals("RAID_PAIR_RECOVERY"));
	}

	@Override
	public Map<String, Double> measure(Objective objective, Recipe recipe, Result result)
	{
		final var start = result.opening();
		if (!matches(objective, recipe) || start == null || start.initial().isEmpty() || start.compared()
			|| start.skillId() != objective.first()) { return Map.of(); }
		final boolean complete = switch (this)
		{
			case SOCIAL_PULL -> switch (result.outcome()) { case "WIN", "LOSS", "DRAW", "TIMEOUT" -> true; default -> false; };
			case RAID_REGROUP -> result.outcome().equals("TIMEOUT");
			default -> result.outcome().equals("MEASURED");
		};
		if (!complete) { return Map.of(); }
		return switch (this)
		{
			case MOUNT -> project(result, "nativeMountedTravel", "nativeDismountedDamage");
			// These counts are conditional on DAMAGE and the native recruitment admission, not a trial of recruitment.
			case SOCIAL_PULL -> project(result, "nativeSocialPullJoined", "nativeSocialPullFirstDamage");
			case RAID_REGROUP -> project(result, "nativeRaidPairEndDistance", "nativeRaidPairTankMoved", "nativeRaidPairShieldMillis",
				"nativeRaidPairShieldedHeals", "nativeRaidPairFirstStrikeHp", "nativeRaidPairResumedHits");
			case RAID_RECOVERY -> recovery(objective, result);
			case PET_MEAL, PET_MEAL_WITH_STOCK_FEED -> meal(objective, result);
			case EQUIPPED_ESCAPE -> escape(objective, result);
		};
	}

	private Map<String, Double> project(Result result, String... channels)
	{
		final var measured = new TreeMap<String, Double>();
		for (String metric : channels)
		{
			final double value = result.metrics().getOrDefault(metric, Double.NaN);
			if (!Double.isFinite(value) || value < 0) { return Map.of(); }
			measured.put(output("OBSERVE", metric, "SCENE"), value);
		}
		return measured;
	}

	private Map<String, Double> meal(Objective objective, Result result)
	{
		if (result.metrics().getOrDefault("petMealConsumed", Double.NaN) != 1) { return Map.of(); }
		final var changes = new TreeMap<String, Double>();
		for (var atom : result.atoms())
		{
			if (!atom.handler().equals(handler) || !atom.phase().equals("APPLY")) { continue; }
			if (!attributed(objective, result, atom) || atom.ordinal() != -1 || !atom.scope().equals("INTRINSIC")
				|| atom.targetId() != atom.sourceId() || atom.sourceId() == atom.ownerId()
				|| changes.putIfAbsent(atom.operation(), atom.after() - atom.before()) != null) { return Map.of(); }
		}
		if (!changes.keySet().equals(Set.of("FEED", "ATTACK_SPEED", "CAST_SPEED")) || changes.get("FEED") <= 0)
		{ return Map.of(); }
		if (this == PET_MEAL_WITH_STOCK_FEED) { changes.remove("FEED"); }
		final var measured = new TreeMap<String, Double>();
		changes.forEach((channel, value) -> measured.put(output("OBSERVE", channel, "OWNED_PET"), value));
		return measured;
	}

	private Map<String, Double> recovery(Objective objective, Result result)
	{
		final var measures = new TreeMap<String, Double>();
		for (var atom : result.atoms())
		{
			if (!atom.handler().equals(handler) || !atom.phase().equals("INSTANT")) { continue; }
			if (!attributed(objective, result, atom) || atom.ordinal() != -1 || !atom.scope().equals("INTRINSIC")
				|| atom.targetId() != atom.sourceId() || measures.putIfAbsent(atom.operation(), atom.after() - atom.before()) != null)
			{ return Map.of(); }
		}
		final double revived = -measures.getOrDefault("DEAD", Double.NaN);
		final String state = output("TRIAL", "REVIVED", "BOSS");
		if (revived == 0 && measures.size() == 1) { return Map.of(state, 0d); }
		final var metrics = result.metrics();
		final double delay = measures.getOrDefault("RECOVERY_DELAY", Double.NaN);
		final double restored = metrics.getOrDefault("nativeRaidPairRestoredHp", Double.NaN);
		return revived == 1 && measures.size() == 3 && delay >= RaidPairRecovery.RECOVERY_MILLIS
			&& delay == metrics.getOrDefault("nativeRaidPairRecoveryMillis", Double.NaN) && restored > 0
			&& restored == metrics.getOrDefault("nativeRaidPairSurvivorHp", Double.NaN)
			&& restored == measures.getOrDefault("HP", Double.NaN) ? Map.of(state, 1d) : Map.of();
	}

	private Map<String, Double> escape(Objective objective, Result result)
	{
		final var arrivals = new HashSet<Integer>();
		boolean casterArrived = false;
		for (var atom : result.atoms())
		{
			if (!atom.handler().equals(handler) || !atom.phase().equals("INSTANT") || !atom.operation().equals("TOWN_ARRIVAL")) { continue; }
			if (!attributed(objective, result, atom) || atom.ordinal() != 0 || !atom.scope().equals("GENERAL")
				|| atom.ownerId() != atom.sourceId() || atom.before() != 0 || atom.after() != 1 || !arrivals.add(atom.targetId()))
			{ return Map.of(); }
			if (atom.targetId() == atom.ownerId()) { casterArrived = true; }
			else if (result.recipients().get(atom.targetId()) != Recipient.SECONDARY_ALLY) { return Map.of(); }
		}
		final String trial = output("TRIAL", "CASTER_ARRIVAL", "OWNER");
		final String count = output("OBSERVE", "ARRIVALS", "APPROVED_ROSTER");
		if (arrivals.isEmpty() && (result.metrics().getOrDefault("nativeEscapeInterrupted", 0d) == 1
			|| result.metrics().getOrDefault("nativeEscapeNotStarted", 0d) == 1)) { return Map.of(trial, 0d, count, 0d); }
		if (!casterArrived || result.metrics().getOrDefault("nativeEscapeArrivals", -1d) != arrivals.size()) { return Map.of(); }
		return Map.of(trial, 1d, count, (double) arrivals.size());
	}

	private static boolean attributed(Objective objective, Result result, Atom atom)
	{
		final var metrics = result.metrics();
		return atom.ownerId() > 0 && atom.ownerEpoch() > 0 && atom.sourceId() > 0 && atom.instanceId() > 0
			&& atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
			&& atom.ownerId() == metrics.getOrDefault("primitiveOwnerId", -1d) && atom.ownerEpoch() == metrics.getOrDefault("primitiveOwnerEpoch", -1d)
			&& atom.sourceId() == metrics.getOrDefault("primitiveSourceId", -1d) && atom.instanceId() == metrics.getOrDefault("primitiveInstanceId", -1d)
			&& Double.isFinite(atom.before()) && Double.isFinite(atom.after()) && Double.isFinite(atom.after() - atom.before());
	}

	private String output(String phase, String channel, String participant)
	{
		return shape + ":INTRINSIC:" + handler + ":" + phase + ":" + channel + ":" + participant;
	}
}
