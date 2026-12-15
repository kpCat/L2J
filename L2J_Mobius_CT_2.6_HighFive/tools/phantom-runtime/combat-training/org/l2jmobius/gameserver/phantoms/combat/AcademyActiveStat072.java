package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Map;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Exact numerical payload on a native attachment. Status admission and expiry remain separate. */
final class AcademyActiveStat072
{
	static final String VERSION = "ACADEMY_NUMERIC_BUFF_ATTACH/1";
	private static final String PREFIX = "0:GENERAL:Buff:STAT:";
	private static final String DECREASE = "_decrease";
	private static final boolean AVAILABLE = engineSupportsForecast();

	private static boolean engineSupportsForecast()
	{
		try { return !AcademyEffectTrace.buffStatMetric(1, Stat.POWER_ATTACK).isEmpty(); }
		catch (NoSuchMethodError historicalEngine) { return false; }
	}

	static boolean available() { return AVAILABLE; }

	static void recordForecasts(Map<String, Double> metrics, Map<String, Double> forecasts)
	{
		if (metrics.size() + forecasts.size() > 64) { return; }
		forecasts.forEach((key, value) ->
		{
			if (value < 0) { metrics.put(key + DECREASE, -value); }
			else { metrics.put(key, value); }
		});
	}

	static Double forecast(Map<String, Double> metrics, int recipient, Stat stat)
	{
		final String key = AcademyEffectTrace.buffStatMetric(recipient, stat);
		final Double direct = metrics.get(key);
		final Double decrease = metrics.get(key + DECREASE);
		if (decrease == null) { return direct; }
		return direct == null && decrease > 0 ? -decrease : null;
	}

	static boolean ownerCast(Objective objective)
	{
		return objective.component() && objective.single() && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty() && objective.itemId() == 0 && objective.linkedSource().isEmpty()
			&& objective.first() > 0;
	}

	static boolean state(Objective objective, String suffix, double amount)
	{
		return ownerCast(objective) && Double.isFinite(amount) && amount != 0 && stat(suffix) != null;
	}

	private static Stat stat(String suffix)
	{
		if (!suffix.startsWith(PREFIX)) { return null; }
		final int role = suffix.lastIndexOf(':');
		if (role < PREFIX.length() || !switch (suffix.substring(role + 1))
		{
			case "OWNER", "TARGET", "SECONDARY_ALLY" -> true;
			default -> false;
		}) { return null; }
		try { return Stat.valueOf(suffix.substring(PREFIX.length(), role)); }
		catch (IllegalArgumentException unknown) { return null; }
	}

	static String proof(Objective objective, Result result, String component, double amount)
	{
		if (!AVAILABLE || !ownerCast(objective) || !result.outcome().equals("MEASURED") || result.opening() == null
			|| result.opening().skillId() != objective.first() || !AcademyKnowledge.validComponent(component)) { return ""; }
		final int divider = component.indexOf('!');
		final String context = component.substring(0, divider);
		final String suffix = component.substring(divider + 1);
		final Stat stat = stat(suffix);
		if (stat == null || !state(objective, suffix, amount)
			|| !AcademyEffectTrace.numericBuff(AcademyMechanisticModel.rank(objective.first(), objective.firstRank()))) { return ""; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), source = metrics.getOrDefault("primitiveSourceId", -1d);
		final double target = metrics.getOrDefault("primitiveTargetId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || owner != source || target <= 0 || epoch <= 0 || instance < 0) { return ""; }
		final String opening = result.opening().relation();
		final var matched = result.atoms().stream().filter(atom ->
		{
			if (atom.ownerId() != owner || atom.sourceId() != owner || atom.ownerEpoch() != epoch || atom.instanceId() != instance
				|| atom.skillId() != objective.first() || atom.rank() != objective.firstRank() || atom.ordinal() != 0
				|| !atom.handler().equals("Buff") || !atom.scope().equals("GENERAL") || !atom.phase().equals("STAT")
				|| !atom.operation().equals(stat.name())) { return false; }
			if (atom.targetId() == owner) { return context.equals(opening) && suffix.endsWith(":OWNER"); }
			if (atom.targetId() == target) { return context.equals(opening) && suffix.endsWith(":TARGET"); }
			return suffix.endsWith(":SECONDARY_ALLY") && result.recipients().get(atom.targetId()) == AcademyCampaign.Recipient.SECONDARY_ALLY
				&& context.equals(AcademyKnowledge.areaContext(opening, objective.leftSize(), objective.rightSize()));
		}).toList();
		if (matched.isEmpty() || matched.stream().map(AcademyEffectTrace.Atom::targetId).distinct().count() != matched.size()) { return ""; }
		double total = 0;
		final var evidence = new StringBuilder(VERSION).append('\n').append(objective.id()).append('\n').append(component).append('\n');
		for (var atom : matched)
		{
			final double delta = atom.after() - atom.before();
			final Double forecast = forecast(metrics, atom.targetId(), stat);
			if (forecast == null || forecast != delta) { return ""; }
			total += delta;
			evidence.append(atom).append('\t').append(Double.toHexString(forecast)).append('\n');
		}
		// Component aggregation may use a different floating point summation order for a group.
		if (!Double.isFinite(total) || Math.abs(total - amount) > 8 * Math.ulp(Math.max(Math.abs(total), Math.abs(amount)))) { return ""; }
		return PhantomCombatScenarioGenerator.digest(evidence.toString());
	}

	private AcademyActiveStat072() { }
}
