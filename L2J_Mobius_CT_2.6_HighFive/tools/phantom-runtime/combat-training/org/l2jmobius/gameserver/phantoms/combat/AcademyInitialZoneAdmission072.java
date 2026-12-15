package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.ZoneType;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;
import org.w3c.dom.Element;

/** Necessary stock cast conditions that the entire ordinary arena cannot satisfy. */
final class AcademyInitialZoneAdmission072
{
	static final String SCHEMA = "ACADEMY_INITIAL_STOCK_ZONE_ADMISSION/1";
	// ZoneManager assigns auto IDs above this base in the first loaded generation.
	private static final int GENERATED_ZONE_BASE = 300000;

	private record Elevation(int low, int high)
	{
		static Elevation from(ZoneType zone)
		{
			return zone == null || zone.getZone() == null || zone.getZone().getLowZ() > zone.getZone().getHighZ()
				? null : new Elevation(zone.getZone().getLowZ(), zone.getZone().getHighZ());
		}

		boolean disjoint(Elevation other) { return high < other.low || other.high < low; }
	}

	private final Map<Integer, List<Set<Integer>>> conditions;
	private final Map<String, Elevation> arenas;
	private final Map<Integer, Elevation> zones;
	private final String authority;

	private AcademyInitialZoneAdmission072(Map<Integer, List<Set<Integer>>> conditions, Map<String, Elevation> arenas,
		Map<Integer, Elevation> zones, String environment)
	{
		this.conditions = Map.copyOf(conditions);
		this.arenas = Map.copyOf(arenas);
		this.zones = Map.copyOf(zones);
		authority = PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, environment, conditions.toString(), arenas.toString(), zones.toString()));
	}

	String authority() { return authority; }

	void verifyParity(Path path, String pin, String environment) throws Exception
	{
		require(Files.size(path) <= 4096 && AcademyDiscoveryPlan072.digest(path).equals(pin), "sealed stock arena admission parity");
		final var rows = Files.readAllLines(path);
		require(rows.size() == 4 && rows.getFirst().equals(SCHEMA) && rows.get(1).equals(environment + "\t" + authority),
			"stock arena admission parity belongs to this exact environment");
		final var first = rows.get(2).split("\t", -1);
		final var second = rows.get(3).split("\t", -1);
		require(matchesParity(first) && matchesParity(second) && !first[1].equals(second[1]) && !first[2].equals(second[2]),
			"independent rank and arena-native owner observations");
	}

	private boolean matchesParity(String[] evidence)
	{
		if (evidence.length != 6 || !evidence[1].matches("[1-9][0-9]{0,17}")
			|| !evidence[2].matches("[1-9][0-9]{0,8}:[1-9][0-9]{0,2}")
			|| !evidence[4].equals("NATIVE_CAST_REFUSED") || !evidence[5].equals("NATIVE_ARENA_ZONE_PRESENT")) { return false; }
		final var rank = evidence[2].split(":");
		final var excluded = exclusion(evidence[0], AcademyMechanisticModel.rank(Integer.parseInt(rank[0]), Integer.parseInt(rank[1])));
		return !excluded.isEmpty() && evidence[3].equals(new TreeSet<>(excluded).toString());
	}

	static AcademyInitialZoneAdmission072 load(Path game, String environment) throws Exception
	{
		final var root = AcademyCampaign.plain(game.resolve("data/stats/skills"));
		final var directories = GeneralConfig.CUSTOM_SKILLS_LOAD ? List.of(root, AcademyCampaign.plain(root.resolve("custom"))) : List.of(root);
		final var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		final var parser = factory.newDocumentBuilder();
		final var known = new TreeMap<Integer, List<Set<Integer>>>();
		final var seen = new HashSet<Integer>();
		for (var directory : directories)
		{
			try (var entries = Files.list(directory))
			{
				for (var path : entries.filter(Files::isRegularFile)
					.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")).sorted().toList())
				{
					for (var definition : elements(parser.parse(AcademyCampaign.plain(path).toFile()).getDocumentElement()))
					{
						if (!definition.getTagName().equalsIgnoreCase("skill")) { continue; }
						final int id = Integer.parseInt(definition.getAttribute("id"));
						// SkillData permits shadowing. Require a unique declaration for this projection.
						if (!seen.add(id)) { known.remove(id); continue; }
						final var necessary = new ArrayList<Set<Integer>>();
						for (var condition : elements(definition))
						{
							if (!condition.getTagName().equalsIgnoreCase("conditions")) { continue; }
							elements(condition).stream().filter(node -> !node.getTagName().equalsIgnoreCase("value"))
								.findFirst().ifPresent(first -> necessary.addAll(necessaryZones(first)));
						}
						if (!necessary.isEmpty()) { known.put(id, List.copyOf(necessary)); }
					}
				}
			}
		}
		final var manager = ZoneManager.getInstance();
		final long generation = manager.loadedGeneration();
		require(generation == 1, "fresh complete stock zone index");
		final var arenas = new TreeMap<String, Elevation>();
		for (String name : AcademyArena.ids())
		{
			final var elevation = Elevation.from(AcademyArena.stockZone(name));
			if (elevation != null) { arenas.put(name, elevation); }
		}
		final var declared = declaredZoneIds(game, parser);
		final long lastPossibleGenerated = (long) GENERATED_ZONE_BASE + declared.getOrDefault(0, 0);
		final var zones = new TreeMap<Integer, Elevation>();
		for (var clauses : known.values())
		{
			for (var clause : clauses)
			{
				for (int id : clause)
				{
					if (zones.containsKey(id) || declared.getOrDefault(id, 0) != 1
						|| id > GENERATED_ZONE_BASE && id <= lastPossibleGenerated) { continue; }
					final var elevation = Elevation.from(manager.getZoneById(id));
					if (elevation != null) { zones.put(id, elevation); }
				}
			}
		}
		require(generation == manager.loadedGeneration(), "one native zone generation");
		return new AcademyInitialZoneAdmission072(known, arenas, zones, environment);
	}

	private static Map<Integer, Integer> declaredZoneIds(Path game, DocumentBuilder parser) throws Exception
	{
		final var occurrences = new TreeMap<Integer, Integer>();
		try (var files = Files.list(AcademyCampaign.plain(game.resolve("data/zones"))))
		{
			for (var path : files.filter(Files::isRegularFile)
				.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")).toList())
			{
				for (var zone : elements(parser.parse(AcademyCampaign.plain(path).toFile()).getDocumentElement()))
				{
					if (!zone.getTagName().equalsIgnoreCase("zone")) { continue; }
					// Count even disabled definitions, so duplicate IDs remain outside the projection.
					final int id = zone.hasAttribute("id") ? Integer.parseInt(zone.getAttribute("id")) : 0;
					occurrences.merge(id, 1, Integer::sum);
				}
			}
		}
		return occurrences;
	}

	private static List<Element> elements(Element parent)
	{
		final var children = new ArrayList<Element>();
		for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling())
		{ if (node instanceof Element element) { children.add(element); } }
		return children;
	}

	private static List<Set<Integer>> necessaryZones(Element expression)
	{
		return switch (expression.getTagName().toLowerCase(Locale.ROOT))
		{
			case "player" -> literalZones(expression);
			case "and" -> elements(expression).stream().flatMap(child -> necessaryZones(child).stream()).toList();
			case "or" -> unionAlternatives(elements(expression));
			default -> List.of();
		};
	}

	private static List<Set<Integer>> unionAlternatives(List<Element> alternatives)
	{
		final var union = new TreeSet<Integer>();
		for (var alternative : alternatives)
		{
			final var clauses = necessaryZones(alternative);
			if (clauses.isEmpty()) { return List.of(); }
			union.addAll(clauses.getFirst());
		}
		return union.isEmpty() ? List.of() : List.of(java.util.Collections.unmodifiableSet(union));
	}

	private static List<Set<Integer>> literalZones(Element player)
	{
		for (int i = 0; i < player.getAttributes().getLength(); i++)
		{
			final var attribute = player.getAttributes().item(i);
			if (!attribute.getNodeName().equalsIgnoreCase("insideZoneId")) { continue; }
			final var ids = new TreeSet<Integer>();
			for (String literal : attribute.getNodeValue().split(",", -1))
			{
				try { ids.add(Integer.decode(literal.strip())); }
				catch (NumberFormatException computedValue) { return List.of(); }
			}
			return ids.isEmpty() ? List.of() : List.of(java.util.Collections.unmodifiableSet(ids));
		}
		return List.of();
	}

	Set<Integer> exclusion(String arena, Skill rank)
	{
		final var from = arenas.get(arena);
		if (from == null || rank == null || rank.getLevel() >= 100 || !rank.isActive() || rank.isGMSkill()
			|| !rank.hasCastPreconditions() || AcademyMechanisticModel.rank(rank.getId(), rank.getLevel()) != rank) { return Set.of(); }
		for (var clause : conditions.getOrDefault(rank.getId(), List.of()))
		{
			if (clause.stream().allMatch(id -> zones.containsKey(id) && from.disjoint(zones.get(id)))) { return clause; }
		}
		return Set.of();
	}
}
