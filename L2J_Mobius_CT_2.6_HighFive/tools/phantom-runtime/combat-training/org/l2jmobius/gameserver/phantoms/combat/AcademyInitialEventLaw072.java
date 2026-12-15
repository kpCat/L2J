package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashSet;
import java.util.Map;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipient;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialPrivateDispatch072.Boundary;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialPrivateDispatch072.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** A typed stock scene outcome, observed only after the exact private dispatch was admitted. */
final class AcademyInitialEventLaw072
{
	private static final String PREFIX = "ACADEMY_NATIVE_EVENT_LAW/1/";
	static final String ATTRIBUTE_FACTOR = "ACADEMY_STOCK_PRIVATE_STATE/1/NPC_TEMPLATE_ELEMENT_FACTOR";
	static final String RECOVERY = "ACADEMY_NATIVE_EVENT_PHASE_RECOVERY/1";
	static final String INTRINSIC_EVENT = "null/Intrinsic/NONE/NO_MEASURED_HANDLER/EXCLUDED";

	interface NativeOutcome
	{
		String shape();
		boolean matches(Objective objective, Recipe recipe);
		Map<String, Double> measure(Objective objective, Recipe recipe, Result result);
	}

	enum Event implements NativeOutcome
	{
		RAID_REINFORCEMENT("RaidReinforcement", "OBSERVE", "ADDS"),
		RAID_PERIODIC_WAVE("EpidosRaidWave", "OBSERVE", "ADDS"),
		SUMMON_OWNER_THREAT("SearchingMaster", "OBSERVE", "OWNER_PRESSURE"),
		FIELD_AI_CAST("AttackableAI", "OBSERVE", "NEXT_NATIVE_PHASE_MS"),
		FIELD_LURE("MushroomLure", "OBSERVE", "STUNNED_MOBS"),
		TREASURE_PEER_EVENT("ChamberTreasurePhase", "INSTANT", "CHEST_CLOSED"),
		LOW_HP_SELF_CAST("DevastatedCastlePhase", "OBSERVE", "NEXT_NATIVE_PHASE_MS"),
		POWDER_KEG("PailakaPowderKeg", "INSTANT", "HP"),
		DRAGON_OPENING("PailakaDragonPhase", "INSTANT", "OPENING_WINDOW");

		final String handler;
		final String phase;
		final String operation;
		final String contract;
		final String shape;

		Event(String handler, String phase, String operation)
		{
			this.handler = handler;
			this.phase = phase;
			this.operation = operation;
			shape = PhantomCombatScenarioGenerator.digest(String.join("\n", PREFIX, name(), handler, phase, operation));
			contract = PREFIX + shape + "/" + name();
		}

		boolean matches(Boundary boundary, String encounter)
		{
			return boundary != null && boundary.route() == Route.STOCK_EVENT && boundary.event().equals(name())
				&& (this != DRAGON_OPENING || AcademyPailakaDragon068.OPENING.equals(encounter));
		}

		@Override
		public String shape() { return shape; }

		@Override
		public boolean matches(Objective objective, Recipe recipe)
		{
			final Skill rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			return recipe.setup() != null && matches(AcademyInitialPrivateDispatch072.boundary(objective, recipe, rank), recipe.setup().encounter());
		}

		@Override
		public Map<String, Double> measure(Objective objective, Recipe recipe, Result result)
		{
			final var boundary = AcademyInitialPrivateDispatch072.boundary(objective, recipe,
				AcademyMechanisticModel.rank(objective.first(), objective.firstRank()));
			if (recipe.setup() == null || !matches(boundary, recipe.setup().encounter()) || !AcademyInitialPrivateDispatch072.MATCHED.equals(
				AcademyInitialPrivateDispatch072.assess(objective, recipe, boundary.contract(), result))) { return Map.of(); }
			final var metrics = result.metrics();
			final long owner = coordinate(metrics, "primitiveOwnerId"), epoch = coordinate(metrics, "primitiveOwnerEpoch");
			final long source = coordinate(metrics, "primitiveSourceId"), instance = coordinate(metrics, "primitiveInstanceId");
			if (owner <= 0 || epoch <= 0 || source <= 0 || instance <= 0) { return Map.of(); }
			final var targets = new HashSet<Integer>();
			double measured = 0;
			for (var atom : result.atoms())
			{
				if (atom.ordinal() != -1 || !atom.scope().equals("INTRINSIC") || !handler.equals(atom.handler())
					|| !phase.equals(atom.phase()) || !operation.equals(atom.operation())) { continue; }
				if (atom.ownerId() != owner || atom.ownerEpoch() != epoch || atom.sourceId() != source || atom.instanceId() != instance
					|| atom.skillId() != objective.first() || atom.rank() != objective.firstRank() || !targets.add(atom.targetId()))
				{ return Map.of(); }
				final boolean recipient = switch (this)
				{
					case SUMMON_OWNER_THREAT -> atom.targetId() == owner;
					case POWDER_KEG -> result.recipients().get(atom.targetId()) == Recipient.SECONDARY_ENEMY;
					default -> atom.targetId() == source;
				};
				if (!recipient) { return Map.of(); }
				final double value = atom.after() - atom.before();
				if (!Double.isFinite(value) || (this == POWDER_KEG ? value >= 0 : value < 0)) { return Map.of(); }
				measured += value;
			}
			if (targets.isEmpty() || !Double.isFinite(measured)) { return Map.of(); }
			final String role = switch (this)
			{
				case SUMMON_OWNER_THREAT -> "OWNER";
				case POWDER_KEG -> "SECONDARY_ENEMY";
				default -> "EFFECT_SOURCE";
			};
			return Map.of(shape + ":INTRINSIC:" + handler + ":" + phase + ":" + operation + ":" + role, measured);
		}
	}

	private static final Map<String, Event> BY_CONTRACT = java.util.Arrays.stream(Event.values())
		.collect(java.util.stream.Collectors.toUnmodifiableMap(event -> event.contract, event -> event));

	static Event event(String contract) { return BY_CONTRACT.get(contract); }

	static NativeOutcome nativeOutcome(String contract)
	{
		final var event = event(contract);
		if (event != null) { return event; }
		final var scene = AcademyInitialSceneOutcome072.fromContract(contract);
		return scene == null ? AcademyInitialEffectOutcome072.Residual.fromContract(contract) : scene;
	}

	/** One additional independent seed per admitted fixture, within the existing attempt cap. */
	static int recovery(int nominalAttempts, int fixtures)
	{
		return Math.max(0, Math.min(fixtures, AcademyAdaptivePlanner.discoveryAttemptLimit() - nominalAttempts));
	}

	static Event bind(Boundary boundary, String operation, String encounter)
	{
		if (boundary == null || !operation.equals(INTRINSIC_EVENT)) { return null; }
		for (Event event : Event.values()) { if (event.matches(boundary, encounter)) { return event; } }
		return null;
	}

	static String exactState(Boundary boundary, String operation)
	{
		return boundary != null && boundary.route() == Route.NPC_TEMPLATE_ELEMENT && operation.equals(INTRINSIC_EVENT) ? ATTRIBUTE_FACTOR : "";
	}

	private static long coordinate(Map<String, Double> metrics, String field)
	{
		final double value = metrics.getOrDefault(field, -1d);
		return value > 0 && value < (1L << 53) && value == Math.rint(value) ? (long) value : -1;
	}

	private AcademyInitialEventLaw072() { }
}
