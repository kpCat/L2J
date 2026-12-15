package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;

import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Additional PvP decision work derived from immutable programme scenes. It never enrolls a driver or accepts evidence. */
final class AcademyPvpDecisionPlan
{
	static final String SCHEMA = "ACADEMY_PVP_DECISION_PLAN/2";
	static final int SECONDS = 12;
	enum Stage { FIT, QUALIFICATION, BLIND_RESERVED }

	private record Scene(Objective source, Recipe recipe) { }
	private record ActorKey(int clazz, int level, WeaponType weapon) { }
	private record ActorPool(String arena, int level) { }
	private record Pool(String arena, int width, Stage stage) { }
	private record Opponents(Scene source, int level, String composition, String order) { }
	private record Prospect(Scene source, Skill skill, String order) { }
	private record Selection(Prospect prospect, List<Opponents> donors)
	{
		int spread()
		{
			return donors.stream().mapToInt(donor -> Math.abs(donor.level() - prospect.source().recipe().level())).max().orElseThrow();
		}
	}
	record Trial(String layout, Stage stage, String actorSource, String opponentSource, String composition, Objective objective, Recipe fixture)
	{
		long seed(int pair)
		{
			if (pair < 0 || pair >= jobsPerStage(objective.product()) / 2)
			{ throw new IllegalArgumentException("ACADEMY_PVP_PAIR_INDEX"); }
			final String hash = digest("PAIR", layout, stage.name(), objective.id(), Integer.toString(pair));
			return Long.parseUnsignedLong(hash.substring(0, 16), 16);
		}
	}

	record Plan(String index, String engine, String stock, Map<String, List<Trial>> layouts)
	{
		Plan { layouts = java.util.Collections.unmodifiableMap(new TreeMap<>(layouts)); }
		int scheduled() { return (int) layouts.values().stream().filter(trials -> !trials.isEmpty()).count(); }
		int frames() { return layouts.values().stream().mapToInt(List::size).sum(); }
		int jobs() { return layouts.values().stream().flatMap(List::stream).mapToInt(t -> jobsPerStage(t.objective().product())).sum(); }
	}

	static boolean source(Objective objective)
	{
		return objective.domain() == 'p' && objective.component() && objective.ordinal() == -1 && objective.first() == 0
			&& objective.second() == 0 && objective.distance() == 22 && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty() && objective.itemId() == 0 && objective.selector().isEmpty()
			&& objective.linkedSource().isEmpty();
	}

	private static boolean ordinary(Recipe recipe)
	{
		if (recipe == null || recipe.holdout() || recipe.rightClasses().length == 0) { return false; }
		final var setup = recipe.setup();
		return setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), List.of()))
			&& java.util.stream.Stream.concat(setup.left().stream(), setup.right().stream())
				.allMatch(actor -> actor.gear() == null && actor.beastShots() == null);
	}

	private static Stage partition(String composition)
	{
		return Stage.values()[Integer.parseInt(composition.substring(0, 6), 16) % Stage.values().length];
	}

	private static String composition(Recipe recipe)
	{
		// Alias scenes that differ only by seed, order, team size on the learning side, or the venue.
		final int[] classes = recipe.rightClasses();
		final var roster = new java.util.ArrayList<String>(classes.length);
		for (int i = 0; i < classes.length; i++)
		{
			roster.add(classes[i] + ":" + recipe.setup().right().get(i).encode());
		}
		roster.sort(Comparator.naturalOrder());
		return digest("OPPONENT_COMPOSITION", String.join(",", roster));
	}

	private static Skill pick(AcademySkillCurriculum curriculum, ActorKey actor)
	{
		return curriculum.candidates(actor.clazz(), actor.level()).stream()
			.filter(c -> c.kind() == AcademySkillCurriculum.Kind.DIRECT)
			.filter(c -> !c.skill().hasCastPreconditions() || c.weaponFamilies().contains(actor.weapon()))
			.map(AcademySkillCurriculum.Candidate::skill)
			.filter(skill -> !PhantomPvpSkillSafety.requiresRear(skill) && PhantomPvpSkillSafety.supports(skill,
				skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL, false))
			.min(Comparator.comparingInt(Skill::getId)).orElse(null);
	}

	static final class Builder
	{
		private final AcademySkillCurriculum curriculum;
		private final AcademyPvpSharedControls.Builder sharedControls;
		private final Map<ActorKey, Optional<Skill>> skills = new HashMap<>();
		private final Map<Pool, NavigableMap<Integer, Opponents>> opponents = new HashMap<>();
		private final Map<String, Map<ActorPool, Prospect>> prospects = new TreeMap<>();

		Builder() throws IOException { this(null); }

		Builder(AcademyPvpSharedControls.Builder sharedControls) throws IOException
		{
			curriculum = AcademySkillCurriculum.load();
			this.sharedControls = sharedControls;
		}

		void include(Objective objective, Recipe recipe)
		{
			if (!source(objective) || !ordinary(recipe) || !objective.matchesFixture(recipe)) { return; }
			final var scene = new Scene(objective, recipe);
			final String composition = composition(recipe);
			final String order = digest("OPPONENT_ORDER", composition, objective.id());
			final var donor = new Opponents(scene, recipe.setup().right().getFirst().level(), composition, order);
			opponents.computeIfAbsent(new Pool(recipe.arena(), objective.rightSize(), partition(composition)), _ -> new TreeMap<>())
				.merge(donor.level(), donor, (a, b) -> a.order().compareTo(b.order()) <= 0 ? a : b);
			final var key = new ActorKey(recipe.leftClasses()[0], recipe.level(), objective.weaponFamily());
			final var alternative = skills.computeIfAbsent(key, k -> Optional.ofNullable(pick(curriculum, k)));
			if (alternative.isPresent())
			{
				if (sharedControls != null) { sharedControls.include(objective, recipe, alternative.get()); }
				final String layout = layout(objective.leftSize(), objective.rightSize());
				final var prospect = new Prospect(scene, alternative.get(), digest("ACTOR_ORDER", layout, objective.id()));
				prospects.computeIfAbsent(layout, _ -> new HashMap<>()).merge(new ActorPool(recipe.arena(), recipe.level()), prospect,
					(a, b) -> a.order().compareTo(b.order()) <= 0 ? a : b);
			}
		}

		Plan build(String index, String engine, String stock) throws IOException
		{
			final var layouts = new TreeMap<String, List<Trial>>();
			final var seeds = new HashSet<Long>();
			for (int left = 1; left <= 9; left++)
			{
				for (int width = 1; width <= 9; width++) { addLayout(layouts, seeds, layout(left, width), width); }
			}
			return new Plan(index, engine, stock, layouts);
		}

		private void addLayout(Map<String, List<Trial>> layouts, HashSet<Long> seeds, String layout, int width) throws IOException
		{
			final var candidate = prospects.getOrDefault(layout, Map.of()).values().stream()
				.map(prospect -> new Selection(prospect, Arrays.stream(Stage.values())
					.map(stage -> nearest(opponents.get(new Pool(prospect.source().recipe().arena(), width, stage)),
						prospect.source().recipe().level())).toList()))
				.filter(s -> s.donors().stream().allMatch(java.util.Objects::nonNull))
				.min(Comparator.comparingInt(Selection::spread).thenComparing(s -> s.prospect().order())).orElse(null);
			if (candidate == null) { layouts.put(layout, List.of()); return; }
			final var stages = Arrays.stream(Stage.values())
				.map(s -> trial(layout, s, candidate.prospect(), candidate.donors().get(s.ordinal()))).toList();
			for (Trial trial : stages)
			{
				for (int pair = 0; pair < jobsPerStage(trial.objective().product()) / 2; pair++)
				{
					if (!seeds.add(trial.seed(pair))) { throw new IOException("ACADEMY_PVP_PAIR_SEED_COLLISION"); }
				}
			}
			layouts.put(layout, stages);
		}
	}

	private static Opponents nearest(NavigableMap<Integer, Opponents> byLevel, int level)
	{
		if (byLevel == null) { return null; }
		final var lower = byLevel.floorEntry(level);
		final var upper = byLevel.ceilingEntry(level);
		if (lower == null) { return upper.getValue(); }
		if (upper == null) { return lower.getValue(); }
		return level - lower.getKey() <= upper.getKey() - level ? lower.getValue() : upper.getValue();
	}

	static Plan compile(Path programme, String engine, String stock) throws IOException
	{
		final var builder = new Builder();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, AcademyPvpDecisionPlan::source, builder::include);
		return builder.build(baseline.index(), engine, stock);
	}

	/** Keep the actor and opening fixed, and replace only a retired FIT opponent roster. */
	static Map<String, Trial> fitReserves(Path programme, String index, List<Trial> retired, Set<String> reservedCompositions,
		BiPredicate<Trial, Trial> admissible) throws IOException
	{
		for (Trial trial : retired)
		{
			if (trial.stage() != Stage.FIT) { throw new IOException("ACADEMY_PVP_RESERVE_OUTSIDE_FIT"); }
		}
		return phaseReserves(programme, index, retired, reservedCompositions, admissible);
	}

	/** Reserve another stock opponent composition from the same independent partition. */
	static Map<String, Trial> phaseReserves(Path programme, String index, List<Trial> originals, Set<String> reservedCompositions,
		BiPredicate<Trial, Trial> admissible) throws IOException
	{
		if (originals.isEmpty()) { return Map.of(); }
		final var used = new HashSet<>(reservedCompositions);
		final var pools = new HashMap<Pool, List<Opponents>>();
		for (Trial trial : originals)
		{
			pools.computeIfAbsent(new Pool(trial.fixture().arena(), trial.objective().rightSize(), trial.stage()), unused -> new ArrayList<>());
		}
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, AcademyPvpDecisionPlan::source, (objective, recipe) ->
		{
			if (!ordinary(recipe) || !objective.matchesFixture(recipe)) { return; }
			final String roster = composition(recipe);
			if (used.contains(roster)) { return; }
			final var pool = pools.get(new Pool(recipe.arena(), objective.rightSize(), partition(roster)));
			if (pool == null) { return; }
			pool.add(new Opponents(new Scene(objective, recipe), recipe.setup().right().getFirst().level(),
				roster, digest("OPPONENT_ORDER", roster, objective.id())));
		});
		if (!baseline.index().equals(index)) { throw new IOException("ACADEMY_PVP_RESERVE_INDEX"); }
		final var replacements = new HashMap<String, Trial>();
		for (Trial original : originals)
		{
			final var pool = pools.get(new Pool(original.fixture().arena(), original.objective().rightSize(), original.stage()));
			pool.sort(Comparator.comparingInt((Opponents donor) -> Math.abs(donor.level() - original.fixture().level()))
				.thenComparing(Opponents::order));
			for (Opponents donor : pool)
			{
				if (used.contains(donor.composition())) { continue; }
				final String opponent = donor.source().source().id();
				final var fixture = fixture(original.fixture(), donor.source().recipe(), original.stage(), original.actorSource(), opponent);
				final var prior = original.objective();
				final var objective = AcademyObjectivePlan.decode(prior.id().substring(0, prior.id().indexOf('^') + 1) + Job.fixturePin(fixture));
				final var candidate = checkedTrial(original.layout(), original.stage(), original.actorSource(), opponent, donor, objective, fixture);
				if (!admissible.test(original, candidate)) { continue; }
				used.add(donor.composition());
				replacements.put(prior.fixturePin(), candidate);
				break;
			}
		}
		return replacements;
	}

	private static Trial trial(String layout, Stage stage, Prospect prospect, Opponents donor)
	{
		final var left = prospect.source().recipe();
		final var right = donor.source().recipe();
		final String actorSource = prospect.source().source().id(), opponentSource = donor.source().source().id();
		final var skill = prospect.skill();
		final var fixture = fixture(left, right, stage, actorSource, opponentSource);
		final var source = prospect.source().source();
		final String type = source.leftSize() == 1 ? "cb" : "gb";
		final var objective = AcademyObjectivePlan.decode(AcademyObjectivePlan.id(type, left.leftClasses()[0], left.level(), left.level(),
			0, 0, skill.getId(), skill.getLevel(), source.distance(), source.weaponFamily())
			+ "@p" + source.leftSize() + source.rightSize() + "^" + Job.fixturePin(fixture));
		return checkedTrial(layout, stage, actorSource, opponentSource, donor, objective, fixture);
	}

	private static Recipe fixture(Recipe left, Recipe right, Stage stage, String actorSource, String opponentSource)
	{
		final long seed = Long.parseUnsignedLong(digest("PLACEMENT", stage.name(), actorSource, opponentSource).substring(0, 16), 16);
		return new Recipe(left.arena(), left.leftClasses(), right.rightClasses(), left.level(), 0, 0L, left.loadout(), SECONDS,
			false, seed, new AcademyScenarioSpec(left.setup().left(), right.setup().right(), List.of()));
	}

	private static Trial checkedTrial(String layout, Stage stage, String actorSource, String opponentSource, Opponents donor,
		Objective objective, Recipe fixture)
	{
		if (!objective.matchesFixture(fixture) || !composition(fixture).equals(donor.composition()) || partition(donor.composition()) != stage)
		{ throw new IllegalStateException("ACADEMY_PVP_DERIVED_FIXTURE"); }
		return new Trial(layout, stage, actorSource, opponentSource, donor.composition(), objective, fixture);
	}

	static String encode(Plan plan)
	{
		final var out = new StringBuilder();
		row(out, SCHEMA);
		row(out, "index", plan.index());
		row(out, "engine", plan.engine());
		row(out, "stock", plan.stock());
		row(out, "scope", "ORDINARY_PVP_BASIC_VS_DIRECT_OPENING", "EXISTING_IDS_AND_ORIGINAL_BLIND_UNCHANGED");
		row(out, "limits", "ONE_ACTOR_ROSTER_PER_LAYOUT", "MATCHED_PRIMARY_LEVEL_DIAGNOSTIC",
			"NO_ROLE_GEAR_OR_LEVEL_EXTREME_GENERALIZATION", "NO_EVIDENCE_CREDIT");
		row(out, "scheduledLayouts", plan.scheduled(), plan.layouts().size());
		row(out, "conditionalModelFrames", plan.frames(), "ONE_PER_FIXTURE_AFTER_NATIVE_ADMISSION_AND_STAGE_GATE");
		row(out, "successfulCycleJobs", plan.jobs(), "BEFORE_RETRIES_AND_INCUMBENT_COMPARISON");
		row(out, "fields", "layout", "stage", "actorSource", "opponentSource", "opponentComposition", "objective",
			"jobs", "firstPairSeed", "fixtureJob");
		for (var entry : plan.layouts().entrySet())
		{
			if (entry.getValue().isEmpty()) { row(out, "missing", entry.getKey(), "NO_ELIGIBLE_ACTOR_OR_DISJOINT_OPPONENT_ROSTER"); }
			for (Trial t : entry.getValue())
			{
				row(out, "trial", t.layout(), t.stage(), t.actorSource(), t.opponentSource(), t.composition(), t.objective().id(),
					jobsPerStage(t.objective().product()), t.seed(0), new Job(0, 0, 0, false, t.fixture()).encode());
			}
		}
		return out.toString();
	}

	static void write(Path output, Plan plan) throws IOException
	{
		Files.writeString(output, encode(plan), StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
	}

	static String pin(Plan plan) { return PhantomCombatScenarioGenerator.digest(encode(plan)); }

	private static int jobsPerStage(Product product) { return AcademyAdaptivePlanner.eligibleJobsPerStage(product); }
	private static String layout(int left, int right) { return left + "x" + right; }
	private static String digest(String domain, String... parts)
	{
		return PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + domain + "\n" + String.join("\n", parts));
	}
	private static void row(StringBuilder out, Object... fields)
	{
		out.append(String.join("\t", Arrays.stream(fields).map(Object::toString).toList())).append('\n');
	}

	private AcademyPvpDecisionPlan() { }
}
