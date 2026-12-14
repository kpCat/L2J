package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Stat;

/** Numeric statement about an admitted impact before the stock damage writer executes. */
public final class AcademyImpactNumericForecast072
{
	public static final String SCHEMA = "ACADEMY_IMPACT_NUMERIC_FORECAST/1";
	public static final String METRIC = "stockNumeric072_";
	private static final double[] QUANTILES = { .25, .50, .75 };

	public enum Model { PHYSICAL, MAGICAL }
	public record Cut(int inclusive, double probability) { }

	public record Forecast(Model model, int minimum, int maximum, List<Cut> cuts, Set<Integer> supported)
	{
		public Forecast
		{
			cuts = List.copyOf(cuts);
			supported = Set.copyOf(supported);
		}

		public Map<String, Double> metrics(double submitted)
		{
			final var out = new java.util.TreeMap<String, Double>();
			out.put(METRIC + "model", (double) model.ordinal());
			if (!Double.isFinite(submitted) || submitted < 0 || submitted > Integer.MAX_VALUE || submitted != Math.rint(submitted))
			{ return out; }
			out.put(METRIC + "minimum", (double) minimum);
			out.put(METRIC + "maximum", (double) maximum);
			out.put(METRIC + "submitted", submitted);
			out.put(METRIC + "supported", supported.contains((int) submitted) ? 1d : 0d);
			for (int i = 0; i < cuts.size(); i++)
			{
				out.put(METRIC + "limit" + i, (double) cuts.get(i).inclusive());
				out.put(METRIC + "probability" + i, cuts.get(i).probability());
			}
			return out;
		}
	}

	public static Forecast capture(Creature caster, Creature target, Skill rank, String handler)
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || Boolean.getBoolean("phantom.academy.live")
			|| !DatabaseFactory.isDisabledForProcess() || caster == null || target == null || rank == null
			|| target.isPlayer() && target.asPlayer().isFakeDeath()) { return null; }
		return switch (handler)
		{
			case "PhysicalDamage" -> AcademyPhysicalDamageLaw.admittedImpact(caster, target, rank)
				.map(law -> summarize(Model.PHYSICAL, law.mass())).orElse(null);
			case "MagicalDamage" -> target.getStat().calcStat(Stat.VENGEANCE_SKILL_MAGIC_DAMAGE, 0, target, rank) != 0 ? null
				: AcademyMagicDamageLaw.firstImpact(caster, target, rank).map(law -> summarize(Model.MAGICAL, law.mass())).orElse(null);
			default -> null;
		};
	}

	private static Forecast summarize(Model model, NavigableMap<Integer, Double> distribution)
	{
		final double total = distribution.values().stream().mapToDouble(Double::doubleValue).sum();
		if (!Double.isFinite(total) || Math.abs(total - 1) > 1e-8) { return null; }
		final var cuts = new ArrayList<Cut>(QUANTILES.length);
		double cumulative = 0;
		for (var entry : distribution.entrySet())
		{
			cumulative += entry.getValue() / total;
			while (cuts.size() < QUANTILES.length && cumulative >= QUANTILES[cuts.size()])
			{
				cuts.add(new Cut(entry.getKey(), Math.min(1, cumulative)));
			}
			if (cuts.size() == QUANTILES.length) { break; }
		}
		return cuts.size() == QUANTILES.length
			? new Forecast(model, distribution.firstKey(), distribution.lastKey(), cuts, distribution.navigableKeySet()) : null;
	}

	private AcademyImpactNumericForecast072() { }
}
