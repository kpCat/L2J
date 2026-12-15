package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Conditional invocation witness for the ordinary primitive executor. */
final class AcademyStockDispatch072
{
	static final String CONTRACT = "ACADEMY_STOCK_DISPATCH/1";
	private static final String METRIC = "stockPrimitiveDispatch072";

	enum Provider
	{
		OWNER("ACTION"), CONSUMABLE("ITEM"), SUMMON("LINKED");

		final String source;

		Provider(String source) { this.source = source; }

		String contract(char domain) { return "dispatch/" + domain + "/" + source + "/executor/ACTOR/" + CONTRACT; }
	}

	static boolean supports(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isPassive() && !skill.isToggle() && !skill.isChanneling()
			&& !skill.isGMSkill() && !skill.isTriggeredSkill() && !skill.isTransformation() && !skill.isSuicideAttack()
			&& !skill.isSimultaneousCast() && skill.getTrapCounter() == null;
	}

	static Provider provider(Objective objective)
	{
		if (!objective.component() || !objective.selector().isEmpty() || objective.first() <= 0 || objective.transfersMp()
			|| !objective.blindFixturePin().isEmpty()) { return null; }
		if (objective.itemId() > 0) { return objective.linkedSource().isEmpty() ? Provider.CONSUMABLE : null; }
		return objective.linkedSource().isEmpty() ? Provider.OWNER : Provider.SUMMON;
	}

	static void observe(Map<String, Double> metrics, AcademyScenarioSpec setup, Skill skill, int itemId,
		boolean consumedItem, boolean summonedActor, boolean pinnedLink)
	{
		if (!supports(skill) || !AcademyInitialComposition072.ordinaryScene(setup)
			|| (itemId > 0) != consumedItem || summonedActor != pinnedLink) { return; }
		final Provider actual = consumedItem ? Provider.CONSUMABLE : summonedActor ? Provider.SUMMON : Provider.OWNER;
		metrics.put(METRIC, (double) (actual.ordinal() + 1));
	}

	static boolean covers(String contract) { return contract.endsWith("/" + CONTRACT); }

	static Set<String> eligibleControl(Path table) throws IOException
	{
		final var ready = new HashMap<String, EnumSet<Stage>>();
		try (var in = reader(table))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "dispatch control unit columns");
				final String contract = fields[2];
				if (!fields[1].equals("APPLICABILITY") || !legacyActor(contract) || !fields[9].equals("0") || !fields[10].equals("0")
					|| Integer.parseInt(fields[7]) < AcademyInitialCurriculum072.PARITY_FIXTURES) { continue; }
				require(ready.computeIfAbsent(contract, unused -> EnumSet.noneOf(Stage.class)).add(Stage.valueOf(fields[6])),
					"one independent control phase per stock dispatch signature");
			}
		}
		final var complete = ready.entrySet().stream().filter(entry -> entry.getValue().size() == Stage.values().length)
			.map(Map.Entry::getKey).toList();
		final var providers = complete.stream().collect(Collectors.groupingBy(AcademyStockDispatch072::providerKey, Collectors.counting()));
		return complete.stream().filter(contract -> providers.get(providerKey(contract)) > 1).collect(Collectors.toUnmodifiableSet());
	}

	private static boolean legacyActor(String contract)
	{
		return contract.matches("dispatch/[^/]+/(ACTION|ITEM|LINKED)/[^/]+/true/(true|false)/(true|false)/executor/ACTOR");
	}

	private static String providerKey(String contract)
	{
		final var parts = contract.split("/", 4);
		return parts[1] + "/" + parts[2];
	}

	static boolean matches(Objective objective, AcademyScenarioSpec setup, String contract, Result result)
	{
		final var provider = provider(objective);
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (provider == null || !contract.equals(provider.contract(objective.domain())) || !supports(rank)
			|| !AcademyInitialComposition072.ordinaryScene(setup)) { return false; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d);
		final double source = metrics.getOrDefault("primitiveSourceId", -1d);
		return owner > 0 && source > 0 && (source != owner) == (provider == Provider.SUMMON)
			&& metrics.getOrDefault("primitiveOwnerEpoch", -1d) > 0 && metrics.getOrDefault("primitiveInstanceId", -1d) > 0
			&& metrics.getOrDefault(METRIC, -1d) == provider.ordinal() + 1;
	}

	private AcademyStockDispatch072() { }
}
