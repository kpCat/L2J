package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Offline donor index built once per frozen previous generation. Never queried by gameplay. */
final class AcademyTransfer066
{
	private static final Set<String> AMOUNTS = Set.of("HP", "MP", "CP", "HATE", "DURATION_SECONDS", "REUSE_MS", "MP_COST", "ITEM_COST");
	private final Map<String, AcademyKnowledge.ComponentEstimate> donors = new HashMap<>();
	private final Set<String> conflicts = new java.util.HashSet<>();
	private final AcademyKnowledge previous;

	AcademyTransfer066(AcademyKnowledge previous)
	{
		this.previous = previous;
		if (previous != null && previous.products()) { previous.forEachComponent(this::index); }
	}

	private void index(AcademyKnowledge.ComponentEstimate entry)
	{
		final String family = family(entry.feature());
		if (family == null || conflicts.contains(family)) { return; }
		final var prior = donors.putIfAbsent(family, entry);
		if (prior == null) { return; }
		if (Double.compare(prior.change(), entry.change()) != 0)
		{
			donors.remove(family);
			conflicts.add(family);
		}
		else if (entry.feature().compareTo(prior.feature()) < 0) { donors.put(family, entry); }
	}

	AcademyKnowledge.ComponentEstimate candidate(String target, List<Double> observations)
	{
		if (donors.isEmpty() || observations.size() != 24) { return null; }
		final String family = family(target);
		final var donor = family == null ? null : donors.get(family);
		if (donor == null || donor.feature().equals(target) || previous.components(target.substring(0, target.indexOf('!'))).stream()
			.anyMatch(exact -> exact.feature().equals(target))) { return null; }
		final var ordered = observations.stream().sorted().toList();
		return donor.change() >= ordered.get(6) && donor.change() <= ordered.get(17) ? donor : null;
	}

	private static String family(String feature)
	{
		if (!AcademyKnowledge.validComponent(feature) || AcademyKnowledge.probabilityFeature(feature) || feature.startsWith("K@0:0@")
			|| feature.endsWith("!" + AcademyKnowledge.MP_RESIDUAL)) { return null; }
		final int end = feature.indexOf('!');
		final String context = feature.substring(0, end);
		// A self/ally context can have been observed during PvP. Only an identified native NPC establishes PvE here.
		if (!(context.contains("@NPC:") || context.contains("@RAID:") || context.contains("@EPIC:")
			|| context.contains("@RED:") || context.contains("@BLUE:"))) { return null; }
		final String[] atom = feature.substring(end + 1).split(":");
		if (!AMOUNTS.contains(atom[4])) { return null; }
		final int actor = context.indexOf('@', 2);
		final int gear = context.indexOf('@', actor + 1);
		return feature.substring(0, actor) + feature.substring(gear);
	}

	static String edge(String source, String target)
	{ return "transfer/" + PhantomCombatScenarioGenerator.digest(source) + "/" + PhantomCombatScenarioGenerator.digest(target); }
}
