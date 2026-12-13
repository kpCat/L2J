package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;

/** A stable, native-equipped source grants an exact rank independently of its outcome in combat. */
final class AcademyStockEquipment072
{
	static final String SCHEMA = "ACADEMY_STOCK_EQUIPMENT_PROVENANCE/2";
	private static final String PREFIX = "stockEquipment_";
	private static final Pattern SUFFIX = Pattern.compile("-1:EQUIPMENT:(?:Option[1-9][0-9]*:PROVENANCE:RANK_EQUIPPED"
		+ "|Item[1-9][0-9]*:PROVENANCE:(?:RANK_EQUIPPED|RANK_ENCHANT_4)"
		+ "|ArmorSet[1-9][0-9]*:PROVENANCE:(?:FULL|SHIELD|ENCHANT_6)):OWNER");

	record Snapshot(int owner, long epoch, int instance, String paperdoll, List<String> providers) { }

	static Snapshot snapshot(Player actor, Recipe recipe, Skill rank)
	{
		if (rank == null || recipe.holdout() || recipe.setup() == null || recipe.setup().left().size() != 1
			|| !DatabaseFactory.isDisabledForProcess() || !AcademyActors.current(actor) || actor.isAlikeDead()
			|| actor.getNativeWorkOwner() == null || !actor.getNativeWorkOwner().isCurrent() || actor.getNativeWorkOwner().sealed()
			|| actor.isTransformed() || actor.isMounted()) { return null; }
		final var gear = recipe.setup().left().getFirst().gear();
		if (gear == null) { return null; }
		final var observed = AcademyPassiveCalculatorWork072.observer(actor, recipe, rank);
		if (observed == null || observed.providers().isEmpty()) { return null; }
		final var option = AcademyEquipment066.optionGrant(gear, rank);
		if (option != null)
		{
			final var item = option.item(actor);
			final var augment = option.piece().augment();
			if (item == null || !Arrays.stream(item.getEnchantOptions()).anyMatch(id -> id == option.optionId())
				&& (augment == null || option.optionId() != augment.first() && option.optionId() != augment.second())) { return null; }
		}
		return new Snapshot(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getInstanceId(), observed.equipment(),
			observed.providers().stream().map(AcademyPassiveCalculatorWork072.Provider::suffix).sorted().toList());
	}

	static String settle(Snapshot before, Player actor, Recipe recipe, Skill rank, List<Atom> atoms)
	{
		if (before == null || !before.equals(snapshot(actor, recipe, rank))) { return ""; }
		final var measured = equipmentAtoms(atoms, before.owner(), before.epoch(), before.instance(), rank.getId(), rank.getLevel());
		return measured.stream().map(AcademyStockEquipment072::suffix).sorted().toList().equals(before.providers())
			? marker(Job.fixturePin(recipe), atoms) : "";
	}

	static boolean state(Objective objective, String component, double amount)
	{
		return amount == 1d && objective.component() && objective.single() && objective.leftSize() == 1 && objective.first() > 0
			&& objective.itemId() == 0 && objective.linkedSource().isEmpty() && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty() && SUFFIX.matcher(component).matches();
	}

	static String proof(Objective objective, Result result, String component, double amount)
	{
		if (result.opening().skillId() != objective.first()) { return ""; }
		final String prefix = result.opening().relation() + "!";
		if (!component.startsWith(prefix)) { return ""; }
		final String suffix = component.substring(prefix.length());
		if (!state(objective, suffix, amount)) { return ""; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d),
			instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || epoch <= 0 || instance < 0 || metrics.getOrDefault("primitiveSourceId", -1d) != owner) { return ""; }
		final var measured = equipmentAtoms(result.atoms(), owner, epoch, instance, objective.first(), objective.firstRank());
		final String marker = marker(objective.fixturePin(), result.atoms());
		if (metrics.getOrDefault(marker, 0d) != 1d || measured.stream().filter(atom -> suffix(atom).equals(suffix)).count() != 1)
		{ return ""; }
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		// Keeping provenance in FIT prevents an unobserved reaction from leaving only terminal stock products.
		if (!AcademyPassiveStats.calculatorDefinition(rank) && !AcademyPassiveStats.traitDefinition(rank)
			&& AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream().noneMatch(AcademyKnowledge::probabilityFeature))
		{ return ""; }
		return digest(SCHEMA + "\n" + marker + "\n" + component);
	}

	private static List<Atom> equipmentAtoms(List<Atom> atoms, double owner, double epoch, double instance, int skill, int rank)
	{
		return atoms.stream().filter(a -> a.ownerId() == owner && a.sourceId() == owner && a.targetId() == owner && a.ownerEpoch() == epoch
			&& a.instanceId() == instance && a.skillId() == skill && a.rank() == rank && a.before() == 0 && a.after() == 1
			&& SUFFIX.matcher(suffix(a)).matches()).toList();
	}

	private static String suffix(Atom atom)
	{
		return atom.ordinal() + ":" + atom.scope() + ":" + atom.handler() + ":" + atom.phase() + ":" + atom.operation() + ":OWNER";
	}

	static String marker(String fixture, List<Atom> atoms)
	{
		return PREFIX + digest(SCHEMA + "\n" + fixture + "\n"
			+ atoms.stream().map(Atom::toString).sorted().collect(java.util.stream.Collectors.joining("\n"))).substring(0, 32);
	}

	private AcademyStockEquipment072() { }
}
