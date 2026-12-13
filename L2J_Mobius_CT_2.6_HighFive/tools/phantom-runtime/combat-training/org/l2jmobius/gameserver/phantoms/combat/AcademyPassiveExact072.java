package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyEnchantWork072.PassiveEntry;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveCalculatorWork072.Provider;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.AugmentRoutes;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture.StockBookRead;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** A detached calculator result can explain a complete native passive contrast, without creating a learned product. */
final class AcademyPassiveExact072
{
	private static final String SCHEMA = "ACADEMY_072_NATIVE_PASSIVE_CALCULATOR/1";
	private static final Pattern STAT = Pattern.compile("(?:-1:INTRINSIC:(?:AcquiredPassive|SkillStatFunctions)|[0-9]+:PASSIVE:(?:Buff|AttackTrait|DefenceTrait))"
		+ ":PAIRED:[A-Z][A-Z0-9_]{0,43}:OWNER");
	record Prediction(String fixture, Projection day, Projection night, boolean program) { }
	record Projection(String observer, String equipment, AcademyPassiveStats.Contrast contrast, String dependency, List<Provider> providers,
		double acquisitionChance, boolean inactive) { }

	static Prediction predict(Recipe recipe, Objective objective, Skill rank) throws Exception
	{
		return predict(recipe, objective, rank, null);
	}

	static Prediction predict(Recipe recipe, Objective objective, Skill rank, AugmentRoutes routes) throws Exception
	{
		return predict(recipe, objective, rank, routes, null);
	}

	static Prediction predict(Recipe recipe, Objective objective, Skill rank, AugmentRoutes routes, PassiveEntry entry) throws Exception
	{
		return predict(recipe, objective, rank, routes, entry, false);
	}

	static Prediction predictProgram(Recipe recipe, Objective objective, Skill rank, AugmentRoutes routes) throws Exception
	{
		return predictProgram(recipe, objective, rank, routes, null);
	}

	static Prediction predictProgram(Recipe recipe, Objective objective, Skill rank, AugmentRoutes routes, PassiveEntry entry) throws Exception
	{
		return predict(recipe, objective, rank, routes, entry, true);
	}

	private static Prediction predict(Recipe recipe, Objective objective, Skill rank, AugmentRoutes routes, PassiveEntry entry,
		boolean program) throws Exception
	{
		if (!AcademyFactorizedPlan.passiveFixture(objective, recipe)
			|| !(AcademyPassiveStats.calculatorDefinition(rank) || AcademyPassiveStats.traitDefinition(rank)
				&& entry == null)) { return null; }
		final String dependency = program ? AcademyPassiveStats.program(rank) : "";
		if (program && dependency.isEmpty()) { return null; }
		GameTimeTaskManager.getInstance();
		try
		{
			final var day = project(recipe, objective, rank, false, routes, entry, dependency);
			final var night = project(recipe, objective, rank, true, routes, entry, dependency);
			return day == null && night == null ? null : new Prediction(objective.fixturePin(), day, night, program);
		}
		catch (AcademyActors.Unsupported fallback)
		{
			if (fallback.getSuppressed().length != 0) { throw fallback; }
			return null;
		}
		catch (NoSuchMethodError historicalEngine)
		{
			if (historicalEngine.getSuppressed().length != 0) { throw historicalEngine; }
			return null;
		}
	}

	private static Projection project(Recipe recipe, Objective objective, Skill rank, boolean night, AugmentRoutes routes, PassiveEntry entry,
		String program)
		throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () ->
		{
			final StockBookRead<Projection> read = actor ->
			{
				final var observer = AcademyPassiveCalculatorWork072.observer(actor, recipe, rank);
				if (observer == null) { return null; }
				if (!program.isEmpty())
				{
					return AcademyPassiveStats.calculatorContrast(actor, rank, () -> AcademyPassiveStats.programSnapshot(actor, rank))
						.map(values -> new Projection(observer.route(), observer.equipment(), values, program, observer.providers(),
							entry == null ? 1 : entry.success(), values.with().equals(values.without()) && AcademyPassiveStats.inactiveProgram(actor, rank)))
						.orElse(null);
				}
				final boolean traits = AcademyPassiveStats.traitDefinition(rank);
				final var contrast = traits ? AcademyPassiveStats.traitContrast(actor, rank, observer.snapshot())
					: AcademyPassiveStats.calculatorContrast(actor, rank, observer.snapshot());
				return contrast.map(values -> new Projection(observer.route(), observer.equipment(), values,
					traits ? traitDependency(values) : AcademyPassiveStats.openingObservation(rank, observer.option(), observer.supplied(), observer.playerOpponent()),
					observer.providers(),
					entry == null ? 1 : entry.success(), false)).orElse(null);
			};
			if (entry != null)
			{
				final var initial = AcademyMechanisticModel.rank(rank.getId(), entry.initialRank());
				if (program.isEmpty() ? AcademyPassiveStats.bookObservation(initial).isEmpty() : AcademyPassiveStats.program(initial).isEmpty())
				{ return null; }
				return AcademyActors.readDetachedPreparedPassive(recipe, objective.distance(), objective.weaponFamily(), initial, rank, read);
			}
			return recipe.setup().left().getFirst().gear() == null
				? AcademyActors.readDetachedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(), routes, read)
				: AcademyActors.readDetachedEquippedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(), routes, read);
		});
	}

	private static String traitDependency(AcademyPassiveStats.Contrast values)
	{
		return values.with().entrySet().stream().filter(e -> !e.getValue().equals(values.without().get(e.getKey())))
			.map(e -> e.getKey().startsWith("ATTACK_TRAIT_") ? "ATTACK_TRAIT"
				: e.getKey().startsWith("DEFENCE_TRAIT_") ? "DEFENCE_TRAIT"
				: e.getKey().startsWith("TRAIT_IMMUNITY_") ? "TRAIT_IMMUNITY" : "OTHER")
			.distinct().sorted().collect(Collectors.joining("+"));
	}

	static boolean night() { return GameTimeTaskManager.getInstance().isNight(); }

	static String settle(Prediction prediction, Player actor, Recipe recipe, Skill rank, boolean beforeNight, String beforeEquipment,
		AcademyPassiveStats.Contrast observed, List<Atom> atoms)
	{
		if (prediction == null || beforeNight != night()) { return ""; }
		final var projection = beforeNight ? prediction.night() : prediction.day();
		if (projection == null || !projection.contrast().equals(observed) || !projection.equipment().equals(beforeEquipment)) { return ""; }
		final var observer = AcademyPassiveCalculatorWork072.observer(actor, recipe, rank);
		if (observer == null || !observer.route().equals(projection.observer()) || !observer.equipment().equals(beforeEquipment)
			|| !observer.providers().equals(projection.providers())
			|| !(prediction.program() ? AcademyPassiveStats.programSnapshot(actor, rank) : observer.snapshot().get()).equals(observed.with())) { return ""; }
		if (!atoms.isEmpty()) { return marker(prediction.fixture(), atoms); }
		return projection.inactive() && AcademyPassiveStats.inactiveProgram(actor, rank) ? inactiveMarker(prediction.fixture(), projection) : "";
	}

	static String inactiveMarker(String fixture, Projection projection)
	{
		final String fingerprint = digest("ACADEMY_INACTIVE_PASSIVE/1\n" + fixture + "\n" + projection.equipment() + "\n"
			+ projection.dependency() + "\n" + projection.contrast());
		return "passiveInactive_" + fingerprint.substring(0, 32);
	}

	static boolean state(Objective objective, String suffix, double change)
	{
		return objective.first() > 0 && objective.itemId() == 0 && objective.leftSize() == 1 && objective.single()
			&& (objective.domain() == 'o' || objective.domain() == 'p') && !objective.fixturePin().isEmpty()
			&& STAT.matcher(suffix).matches() && Double.isFinite(change) && change != 0d;
	}

	static String proof(Objective objective, Result result, String component, double change)
	{
		final String relation = result.opening().relation();
		if (result.opening().skillId() != objective.first() || !component.startsWith(relation + "!")) { return ""; }
		final String suffix = component.substring(relation.length() + 1);
		if (!state(objective, suffix, change)) { return ""; }
		final var atoms = result.atoms().stream().filter(atom -> atom.phase().equals("PAIRED")).toList();
		final String marker = marker(objective.fixturePin(), atoms);
		if (result.metrics().getOrDefault(marker, 0d) != 1d) { return ""; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || epoch <= 0 || instance < 0 || metrics.getOrDefault("primitiveSourceId", -1d) != owner) { return ""; }
		final var matched = atoms.stream().filter(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
			&& atom.ownerId() == owner && atom.sourceId() == owner && atom.targetId() == owner && atom.ownerEpoch() == epoch
			&& atom.instanceId() == instance && suffix.equals(atom.ordinal() + ":" + atom.scope() + ":" + atom.handler()
				+ ":PAIRED:" + atom.operation() + ":OWNER") && atom.after() - atom.before() == change).count();
		return matched == 1 ? digest(SCHEMA + "\n" + marker + "\n" + component + "\n" + Double.toHexString(change) + "\n") : "";
	}

	private static String marker(String fixture, List<Atom> atoms)
	{
		final String content = atoms.stream().map(Atom::toString).sorted().collect(Collectors.joining("\n"));
		return "passiveExact_" + digest(SCHEMA + "\n" + fixture + "\n" + content).substring(0, 32);
	}

	private AcademyPassiveExact072() { }
}
