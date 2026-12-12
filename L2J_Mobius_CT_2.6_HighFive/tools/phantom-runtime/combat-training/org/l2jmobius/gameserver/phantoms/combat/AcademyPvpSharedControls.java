package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPvpDecisionPlan.Stage;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Models a prospective physical control shared by two side-specific contrasts. Never enrolls a native job. */
final class AcademyPvpSharedControls
{
	static final String SCHEMA = "ACADEMY_PVP_SHARED_CONTROLS/1";
	static final String FACTORIZED_SCHEMA = "ACADEMY_FACTORIZED_PLAN/25";
	static final String FILE = "pvp-shared-control-work.tsv";
	private static final int BLOCKS = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.CHOICE) / 2;
	private static final int SHARED_STAGES = 2;

	private record Lead(String arena, int width, int clazz, String preset, WeaponType weapon, int skill, int rank) { }
	private record Team(String source, Recipe recipe, String composition, String order) { }
	private record Candidate(Lead lead, Map<Stage, Team> teams, String order)
	{
		int level(Stage stage) { return teams.get(stage).recipe().setup().left().getFirst().level(); }
	}
	private record Pair(Candidate left, Candidate right)
	{
		int levelSpread()
		{
			return Math.max(Math.abs(left.level(Stage.FIT) - right.level(Stage.FIT)),
				Math.max(Math.abs(left.level(Stage.QUALIFICATION) - right.level(Stage.QUALIFICATION)),
					Math.abs(left.level(Stage.BLIND_RESERVED) - right.level(Stage.BLIND_RESERVED))));
		}
	}
	private record Group(String layout, Pair pair) { }

	record Work(int sharedPairs, int unchangedLayouts, int referenceJobs, int conditionalJobs, int conditionalReduction)
	{
		Map<String, String> fields()
		{
			return Map.of("pvpSharedControlPairs", Integer.toString(sharedPairs),
				"pvpSharedControlUnchangedLayouts", Integer.toString(unchangedLayouts),
				"pvpSharedControlSeparateJobs", Integer.toString(referenceJobs),
				"pvpSharedControlConditionalJobs", Integer.toString(conditionalJobs),
				"pvpSharedControlConditionalReduction", Integer.toString(conditionalReduction),
				"pvpSharedControlAdmittedReduction", "0");
		}
	}

	static Work workload(int pairs, int referenceJobs)
	{
		if (pairs < 0 || pairs > 36 || referenceJobs < 2 * pairs * Stage.values().length * 2 * BLOCKS || referenceJobs > 81 * 3 * 2 * BLOCKS)
		{ throw new IllegalArgumentException("ACADEMY_PVP_SHARED_CONTROL_WORKLOAD"); }
		final int reduction = pairs * SHARED_STAGES * BLOCKS;
		return new Work(pairs, 81 - 2 * pairs, referenceJobs, referenceJobs - reduction, reduction);
	}

	/** The focal class, preset and rank are fixed. Actual levels and companions are in each phase recipe. */
	static final class Builder
	{
		private final Map<Lead, EnumMap<Stage, Team>> leads = new HashMap<>();

		void include(Objective objective, Recipe recipe, Skill alternative)
		{
			final int clazz = recipe.leftClasses()[0];
			final WeaponType weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(clazz));
			if (objective.weaponFamily() != weapon || alternative.hasCastPreconditions()) { return; }
			final var actor = recipe.setup().left().getFirst();
			final String composition = composition(recipe);
			final Stage stage = Stage.values()[Integer.parseInt(composition.substring(0, 6), 16) % Stage.values().length];
			final var key = new Lead(recipe.arena(), recipe.leftClasses().length, clazz, actor.loadout(), weapon,
				alternative.getId(), alternative.getLevel());
			final var team = new Team(objective.id(), recipe, composition, digest("TEAM_ORDER", composition, objective.id()));
			leads.computeIfAbsent(key, unused -> new EnumMap<>(Stage.class))
				.merge(stage, team, (a, b) -> a.order().compareTo(b.order()) <= 0 ? a : b);
		}

		private List<Group> groups(AcademyPvpDecisionPlan.Plan reference)
		{
			final Map<Integer, List<Candidate>> byWidth = new HashMap<>();
			leads.forEach((lead, teams) ->
			{
				if (teams.size() == Stage.values().length)
				{
					final String order = digest("CANDIDATE", teams.get(Stage.FIT).source(), teams.get(Stage.QUALIFICATION).source(),
						teams.get(Stage.BLIND_RESERVED).source(), Integer.toString(lead.skill()), Integer.toString(lead.rank()));
					byWidth.computeIfAbsent(lead.width(), unused -> new ArrayList<>()).add(new Candidate(lead, Map.copyOf(teams), order));
				}
			});
			final var result = new ArrayList<Group>();
			for (int left = 1; left < 9; left++)
			{
				for (int right = left + 1; right <= 9; right++)
				{
					final String direct = left + "x" + right, reverse = right + "x" + left;
					if (reference.layouts().get(direct).size() != Stage.values().length
						|| reference.layouts().get(reverse).size() != Stage.values().length) { continue; }
					final var pair = nearest(byWidth.getOrDefault(left, List.of()), byWidth.getOrDefault(right, List.of()));
					if (pair != null) { result.add(new Group(direct, pair)); }
				}
			}
			return List.copyOf(result);
		}

		Work write(Path output, AcademyPvpDecisionPlan.Plan reference) throws IOException
		{
			final var groups = groups(reference);
			final var work = workload(groups.size(), reference.jobs());
			final var out = new StringBuilder();
			row(out, SCHEMA);
			row(out, "index", reference.index());
			row(out, "engine", reference.engine());
			row(out, "stock", reference.stock());
			row(out, "separatePlan", AcademyPvpDecisionPlan.pin(reference));
			row(out, "scope", "NEW_BILATERAL_FOCAL_OPENING_DESIGN", "REQUIRES_NATIVE_ADMISSION_AND_COMPATIBLE_SIDE_SCORING");
			row(out, "frozenLead", "CLASS_STOCK_PRESET_WEAPON_RANK", "LEVEL_AND_COMPANION_TRANSFER_REQUIRE_INDEPENDENT_QUALIFICATION");
			row(out, "stageIndependence", "TEAM_COMPOSITIONS_DISJOINT_BY_STAGE", "TWO_PHYSICAL_BLIND_CONTROLS");
			row(out, "preserves", "ORIGINAL_26_BLIND_AND_EXISTING_PLAN", "NO_EVIDENCE_CREDIT");
			row(out, "blocksPerContrastPerStage", BLOCKS);
			for (var field : new java.util.TreeMap<>(work.fields()).entrySet()) { row(out, field.getKey(), field.getValue()); }
			row(out, "frameFields", "canonical", "stage", "leftSource", "rightSource", "leftComposition", "rightComposition",
				"leftSkill", "leftRank", "rightSkill", "rightRank", "fixturePin", "recipeJob");
			row(out, "blockFields", "canonical", "stage", "block", "leftSeed", "rightSeed", "leftControl", "rightControl", "leftCandidate", "rightCandidate");
			final var seeds = new HashSet<Long>();
			for (Group group : groups) { writeGroup(out, group, seeds); }
			Files.writeString(output, out.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
			return work;
		}
	}

	private static Pair nearest(List<Candidate> left, List<Candidate> right)
	{
		final var byArena = new HashMap<String, TreeMap<Integer, Candidate>>();
		for (Candidate candidate : right)
		{
			byArena.computeIfAbsent(candidate.lead().arena(), unused -> new TreeMap<>()).merge(candidate.level(Stage.FIT),
				candidate, (a, b) -> a.order().compareTo(b.order()) <= 0 ? a : b);
		}
		final var ordering = Comparator.comparingInt(Pair::levelSpread).thenComparing(p -> p.left().order()).thenComparing(p -> p.right().order());
		Pair closest = null;
		for (Candidate candidate : left)
		{
			final var byLevel = byArena.get(candidate.lead().arena());
			if (byLevel == null) { continue; }
			final int level = candidate.level(Stage.FIT);
			final var below = byLevel.floorEntry(level);
			final var above = byLevel.ceilingEntry(level);
			if (below != null)
			{
				final var pair = new Pair(candidate, below.getValue());
				if (closest == null || ordering.compare(pair, closest) < 0) { closest = pair; }
			}
			if (above != null)
			{
				final var pair = new Pair(candidate, above.getValue());
				if (closest == null || ordering.compare(pair, closest) < 0) { closest = pair; }
			}
		}
		return closest;
	}

	private static String composition(Recipe recipe)
	{
		final var members = new ArrayList<String>();
		final int[] classes = recipe.leftClasses();
		for (int i = 0; i < classes.length; i++) { members.add(classes[i] + ":" + recipe.setup().left().get(i).encode()); }
		members.sort(Comparator.naturalOrder());
		return digest("TEAM_COMPOSITION", String.join("\n", members));
	}

	private static void writeGroup(StringBuilder out, Group group, HashSet<Long> assigned) throws IOException
	{
		final Pair pair = group.pair();
		for (Stage stage : Stage.values())
		{
			final var a = Objects.requireNonNull(pair.left().teams().get(stage));
			final var b = Objects.requireNonNull(pair.right().teams().get(stage));
			final long placement = turn("PLACEMENT", group.layout(), stage.name(), a.source(), b.source());
			final var fixture = new Recipe(a.recipe().arena(), a.recipe().leftClasses(), b.recipe().leftClasses(), pair.left().level(stage),
				0, 0L, a.recipe().loadout(), AcademyPvpDecisionPlan.SECONDS, false, placement,
				new AcademyScenarioSpec(a.recipe().setup().left(), b.recipe().setup().left(), List.of()));
			final String fixturePin = Job.fixturePin(fixture);
			row(out, "frame", group.layout(), stage, a.source(), b.source(), a.composition(), b.composition(), pair.left().lead().skill(),
				pair.left().lead().rank(), pair.right().lead().skill(), pair.right().lead().rank(), fixturePin,
				new Job(0, 0, 0, false, fixture).encode());
			writeBlocks(out, "", group.layout(), stage, fixturePin, assigned);
		}
	}

	static void writeBlocks(StringBuilder out, String namespace, String layout, Stage stage, String fixturePin, HashSet<Long> assigned)
		throws IOException
	{
		for (int block = 0; block < BLOCKS; block++)
		{
			final String key = namespace + layout + "/" + stage + "/" + block;
			final boolean shared = stage != Stage.BLIND_RESERVED;
			final long leftSeed = turn("LEFT", key, fixturePin);
			final long rightSeed = shared ? leftSeed : turn("RIGHT", key, fixturePin);
			if (!assigned.add(leftSeed) || !shared && !assigned.add(rightSeed)) { throw new IOException("ACADEMY_PVP_SHARED_SEED_COLLISION"); }
			row(out, "block", layout, stage, block, leftSeed, rightSeed, key + "/control-left",
				key + (shared ? "/control-left" : "/control-right"), key + "/candidate-left", key + "/candidate-right");
		}
	}

	private static long turn(String domain, String... parts)
	{
		return Long.parseUnsignedLong(digest(domain, parts).substring(0, 16), 16);
	}

	private static String digest(String domain, String... parts)
	{
		return PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + domain + "\n" + String.join("\n", parts));
	}

	private static void row(StringBuilder out, Object... values)
	{
		out.append(String.join("\t", Arrays.stream(values).map(Object::toString).toList())).append('\n');
	}

	private AcademyPvpSharedControls() { }
}
