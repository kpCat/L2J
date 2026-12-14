package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Reserve independent applicability challenges before spending native discovery on each individual input. */
final class AcademyDiscoveryCohorts072
{
	static final String SUMMARY = "discovery-cohorts.tsv";
	private static final String SCHEMA = "ACADEMY_DISCOVERY_COHORTS/1";
	static final String MEMBERS = "discovery-members.tsv.gz";
	private static final String ORDERS = "discovery-challenges.tsv", FAMILIES = "discovery-families.tsv.gz";
	private static final String[] ORDER_COLUMNS = { "family", "stage", "driver", "fixture", "seed", "courseCredit" };
	private static final int CHALLENGES_PER_PHASE = 2;

	private enum Route { BASIC_CONTACT, BASIC_WITH_STATUS, OWNER_CAST }
	private enum Lane { ACCEPTED_BOUNDARY, PRESERVE_NATIVE_HISTORY, INDEPENDENT_BLIND, STOCK_COMPLETE,
		SHARED_DISCOVERY, EXACT_NATIVE, COHORT_CANDIDATE }
	private record Family(Route route, String signature) { }
	private record Member(String id, String fixture, Lane lane, Family family, int level, int profession, int rank, int distance) { }
	private record Challenge(String family, Stage stage, String driver, String fixture, long seed) { }
	private record Reservation(String key, Map<Stage, List<Member>> phases) { }

	private final String index;
	private final Path output;
	private final Map<String, Member> scope = new TreeMap<>();
	private final Map<String, List<Member>> candidates = new TreeMap<>();
	private final Set<String> protectedFixtures = new HashSet<>();
	private final Map<Skill, String> programs = new IdentityHashMap<>();
	private final EnumMap<Lane, Integer> lanes = new EnumMap<>(Lane.class);

	AcademyDiscoveryCohorts072(String index, Path output)
	{
		this.index = index;
		this.output = output;
	}

	void collect(AcademyProgram070.Target target, List<String> ready, Set<String> excluded, Map<String, String> shared,
		Set<String> observed) throws IOException
	{
		final Set<String> active = Set.copyOf(ready);
		for (String id : target.drivers())
		{
			final Objective objective = AcademyObjectivePlan.decode(id);
			final String fixture = objective.fixturePin();
			final Lane lane;
			Family family = null;
			if (!objective.blindFixturePin().isEmpty())
			{
				protectedFixtures.add(fixture);
				protectedFixtures.add(objective.blindFixturePin());
				lane = Lane.INDEPENDENT_BLIND;
			}
			else if (observed.contains(id))
			{
				if (!fixture.isEmpty()) { protectedFixtures.add(fixture); }
				lane = Lane.PRESERVE_NATIVE_HISTORY;
			}
			else if (excluded.contains(id)) { lane = Lane.STOCK_COMPLETE; }
			else if (shared.containsKey(id)) { lane = Lane.SHARED_DISCOVERY; }
			else if (active.contains(id))
			{
				final Recipe recipe = target.fixtures().get(fixture);
				family = family(objective, recipe);
				lane = family == null ? Lane.EXACT_NATIVE : Lane.COHORT_CANDIDATE;
			}
			else { lane = Lane.ACCEPTED_BOUNDARY; }
			final var member = new Member(id, fixture, lane, family, objective.level(), objective.professions().getFirst(),
				objective.firstRank(), objective.distance());
			require(scope.putIfAbsent(id, member) == null, "one original driver in discovery curriculum");
			lanes.merge(lane, 1, Integer::sum);
			if (family != null) { candidates.computeIfAbsent(key(family), unused -> new ArrayList<>()).add(member); }
		}
	}

	private Family family(Objective objective, Recipe recipe) throws IOException
	{
		return family(objective, recipe, null);
	}

	private Family family(Objective objective, Recipe recipe, List<String> obligations) throws IOException
	{
		if (recipe == null || recipe.setup() == null || recipe.holdout() || !objective.single()
			|| objective.itemId() != 0 || !objective.linkedSource().isEmpty() || objective.distance() < 1)
		{ return null; }
		final var setup = recipe.setup();
		if (!Set.of("ordinary", "raid:stock").contains(setup.encounter())
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses())))
		{ return null; }
		if (!objective.component() || !objective.matchesFixture(recipe)) { return null; }
		final Route route;
		final String action;
		if (AcademyBasicAttackModel.directDriver(objective))
		{
			route = setup.statuses().isEmpty() ? Route.BASIC_CONTACT : Route.BASIC_WITH_STATUS;
			action = AcademyBasicAttackModel.route(objective.weaponFamily()).name();
			if (action.equals("NATIVE_ONLY")) { return null; }
		}
		else if (AcademyActiveStat072.ownerCast(objective))
		{
			final var skill = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			if (!AcademyCastTiming072.stockDefinition(skill)) { return null; }
			route = Route.OWNER_CAST;
			action = program(skill);
		}
		else { return null; }
		final var prep = new ArrayList<String>();
		final String encounter = Character.toString(objective.domain()) + "/" + setup.encounter();
		final String formation = (objective.leftSize() == 1 ? "SOLO" : "PARTY") + "/"
			+ (objective.rightSize() == 1 ? "ONE_TARGET" : "MULTIPLE_TARGETS");
		for (var step : setup.statuses())
		{
			final var rank = SkillData.getInstance().getExactSkill(step.id(), step.rank());
			if (rank == null) { return null; }
			final String provider = step.sourceLink() != null ? "COMPANION" : step.agathionId() != 0 ? "AGATHION"
				: step.itemId() != 0 ? "ITEM" : step.acquire() ? "ACQUISITION" : "NATIVE_BOOK";
			prep.add(String.join(":", provider, role(objective, recipe, step.source()), role(objective, recipe, step.recipient()),
				step.recipientLink() == null ? "DIRECT" : "LINKED", Boolean.toString(step.retain()), program(rank)));
			if (obligations != null) { obligations.add(String.join("/", "STATUS_STEP", encounter, formation, prep.getLast())); }
		}
		final String paperdolls = Stream.concat(setup.left().stream(), setup.right().stream())
			.map(seat -> seat.loadout() + '/' + (seat.gear() == null ? "PRESET" : "EXACT") + '/' + (seat.beastShots() == null ? "NONE" : "BEAST"))
			.collect(Collectors.joining(","));
		// These are challenge boundaries. The exact state remains the input of any proposed law.
		if (obligations != null)
		{
			final String providers = java.util.Arrays.stream(paperdolls.split(",")).distinct().sorted().collect(Collectors.joining(","));
			final String opponents = opponentActivity(recipe);
			String preparation = "INITIAL";
			if (!prep.isEmpty())
			{
				// Individual attachments do not establish retention after the entire ordered preparation.
				final String sources = setup.statuses().stream().map(step -> step.sourceLink() != null || step.recipientLink() != null
					? "LINKED" : step.agathionId() != 0 ? "AGATHION" : step.itemId() != 0 ? "ITEM"
						: step.acquire() ? "ACQUISITION" : "BOOK").distinct().sorted().collect(Collectors.joining(","));
				preparation = sources + "/" + (prep.size() == 1 ? "SINGLE_STEP" : "ORDERED_CHAIN");
				obligations.add(String.join("/", "STATUS_COMPOSITION", encounter, formation, preparation, providers, opponents));
			}
			obligations.add(String.join("/", "OPENING_ADMISSION", encounter, formation, route.name(),
				route == Route.OWNER_CAST ? action : "BASIC", providers, preparation, opponents));
			obligations.add(String.join("/", "OPENING_PRODUCTS", encounter, formation, route.name(), action,
				prep.isEmpty() ? "INITIAL" : "AFTER_STATUS"));
		}
		return new Family(route, String.join("/", Character.toString(objective.domain()), objective.leftSize() + "x" + objective.rightSize(),
			String.valueOf(objective.weaponFamily()), paperdolls, action, String.join(",", prep)));
	}

	private static String opponentActivity(Recipe recipe)
	{
		final var npcs = recipe.setup().npcs();
		if (npcs.isEmpty()) { return "PLAYER_OPPONENT"; }
		final var templates = npcs.stream().map(npc -> NpcData.getInstance().getTemplate(npc.id())).toList();
		if (templates.stream().anyMatch(java.util.Objects::isNull)) { return "UNKNOWN_NPC_ACTIVITY"; }
		return templates.stream().anyMatch(npc -> npc.isAggressive()) ? "AGGRESSIVE_NPC" : "NON_AGGRESSIVE_NPC";
	}

	private static String role(Objective objective, Recipe recipe, int seat)
	{
		if (seat == 0) { return "LEAD"; }
		if (seat < objective.leftSize()) { return "ALLY"; }
		return recipe.npcCount() == 0 ? "ENEMY_PLAYER" : "NPC";
	}

	List<String> obligations(Objective objective, Recipe recipe, String expectedFamily) throws IOException
	{
		final var obligations = new ArrayList<String>();
		final var family = family(objective, recipe, obligations);
		require(family != null && (expectedFamily == null || key(family).equals(expectedFamily)), "same source discovery family");
		return obligations;
	}

	private String program(Skill skill)
	{
		return programs.computeIfAbsent(skill, value -> PhantomCombatScenarioGenerator.digest(String.join("\n", value.getTargetType().name(),
			Boolean.toString(value.hasNegativeEffect()), Boolean.toString(value.isContinuous()), value.getAbnormalType().name(),
			Boolean.toString(value.hasCastPreconditions()), Boolean.toString(value.hasItemCastPreconditions()),
			AcademyMechanics.bindings(value).stream().map(Object::toString).collect(Collectors.joining("\n")))));
	}

	private static String key(Family family)
	{
		return PhantomCombatScenarioGenerator.digest(SCHEMA + '\n' + family.route() + '\n' + family.signature());
	}

	void seal(int originalStarts, int readyStarts) throws IOException
	{
		require(scope.size() == AcademyProgram070.DRIVER_COUNT
			&& lanes.getOrDefault(Lane.INDEPENDENT_BLIND, 0) == AcademyProgram070.HOLDOUT_COUNT,
			"original denominator and unchanged holdouts");
		final var reservations = new TreeMap<String, Reservation>();
		final var usedFixtures = new HashSet<>(protectedFixtures);
		final var sorted = candidates.entrySet().stream().sorted(Comparator.<Map.Entry<String, List<Member>>>comparingInt(entry ->
			entry.getValue().size()).reversed().thenComparing(Map.Entry::getKey)).toList();
		final var byRoute = new EnumMap<Route, Integer>(Route.class);
		int represented = 0, challenges = 0;
		try (var orders = writer(output.resolve(ORDERS)))
		{
			row(orders, (Object[]) ORDER_COLUMNS);
			for (var entry : sorted)
			{
				final var reservation = reserve(entry.getKey(), entry.getValue(), usedFixtures);
				if (reservation == null) { continue; }
				reservations.put(entry.getKey(), reservation);
				represented += entry.getValue().size();
				byRoute.merge(entry.getValue().getFirst().family().route(), entry.getValue().size(), Integer::sum);
				for (var phase : reservation.phases().entrySet())
				{
					for (var member : phase.getValue())
					{
						require(usedFixtures.add(member.fixture()), "challenge fixtures are exclusive");
						row(orders, reservation.key(), phase.getKey(), member.id(), member.fixture(),
							seed(index, reservation.key(), phase.getKey(), member.fixture()), "NONE");
						challenges++;
					}
				}
			}
		}
		try (var rows = AcademyFactorizedQueue072.compressed(output.resolve(MEMBERS)))
		{
			row(rows, "driver", "fixture", "existingWork", "hypothesis", "family", "route", "nativeOnModelRefusal");
			for (var member : scope.values())
			{
				final var family = member.family();
				final String key = family == null ? "-" : key(family);
				row(rows, member.id(), member.fixture().isEmpty() ? "-" : member.fixture(), member.lane(),
					reservations.containsKey(key) ? "CHALLENGE_RESERVED" : "NONE", key,
					family == null ? "-" : family.route(), member.lane() == Lane.COHORT_CANDIDATE ? "KEEP_ORIGINAL" : "AS_BEFORE");
			}
		}
		try (var families = AcademyFactorizedQueue072.compressed(output.resolve(FAMILIES)))
		{
			row(families, "family", "route", "stockBoundary", "members", "independentChallengeJobs", "generalization");
			for (var entry : sorted)
			{
				final var family = entry.getValue().getFirst().family();
				row(families, entry.getKey(), family.route(), family.signature(), entry.getValue().size(),
					reservations.containsKey(entry.getKey()) ? Stage.values().length * CHALLENGES_PER_PHASE : 0, "UNPROVEN");
			}
		}
		try (var log = writer(output.resolve(SUMMARY)))
		{
			row(log, SCHEMA);
			row(log, "index", index);
			row(log, "originalDrivers", scope.size());
			row(log, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(log, "nativeBefore", originalStarts);
			row(log, "qualifiedReadyNativeStarts", readyStarts);
			row(log, "prospectiveChallengeFamilies", reservations.size());
			row(log, "representedNativeStarts", represented);
			row(log, "nativeChallengeOrders", challenges);
			row(log, "qualification", "ORIGINAL_GATES_REQUIRED");
			row(log, "nativeStartsRemovedByCohortReservations", 0);
			row(log, "verifiedRows", 0);
			for (var lane : lanes.entrySet()) { row(log, "driverLane", lane.getKey(), lane.getValue()); }
			for (var route : byRoute.entrySet()) { row(log, "representedByRoute", route.getKey(), route.getValue()); }
			for (String file : List.of(MEMBERS, ORDERS, FAMILIES)) { row(log, "fileSha256", file, digest(output.resolve(file))); }
		}
	}

	private static Reservation reserve(String key, List<Member> members, Set<String> usedFixtures)
	{
		if (members.size() <= Stage.values().length * CHALLENGES_PER_PHASE) { return null; }
		final var phases = new EnumMap<Stage, List<Member>>(Stage.class);
		final var order = Comparator.comparingInt(Member::level).thenComparingInt(Member::rank)
			.thenComparingInt(Member::distance).thenComparing(Member::id);
		final var partition = members.stream().filter(member -> !usedFixtures.contains(member.fixture()))
			.sorted(order).collect(Collectors.groupingBy(member -> phase(member.fixture())));
		for (Stage phase : Stage.values())
		{
			final var cohort = partition.getOrDefault(phase, List.of());
			if (cohort.size() < CHALLENGES_PER_PHASE) { return null; }
			final var low = cohort.getFirst();
			final var high = cohort.reversed().stream()
				.filter(member -> !member.fixture().equals(low.fixture()) && (member.level() != low.level()
					|| member.rank() != low.rank() || member.distance() != low.distance() || member.profession() != low.profession()))
				.findFirst().orElse(null);
			if (high == null) { return null; }
			phases.put(phase, List.of(low, high));
		}
		return new Reservation(key, phases);
	}

	private static Stage phase(String fixture)
	{
		return Stage.values()[Integer.parseInt(fixture.substring(0, 4), 16) % Stage.values().length];
	}

	private static long seed(String index, String family, Stage phase, String fixture)
	{
		return Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, index, family, phase.name(), fixture))
			.substring(0, 16), 16);
	}

	public static void main(String[] args) throws Exception
	{
		try
		{
			if (args.length > 0 && args[0].equals("--obligation-plan")) { AcademyDiscoveryObligations072.plan(args); }
			else if (args.length > 0 && args[0].equals("--obligation")) { AcademyDiscoveryObligations072.challenge(args); }
			else { challenge(args); }
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void challenge(String[] args) throws Exception
	{
		require(args.length == 7 && Boolean.getBoolean("phantom.academy.standalone") && args[2].matches("[a-z][a-z0-9-]{0,39}")
			&& args[6].matches("[a-f0-9]{64}"), "<owned run> <wave> <new result name> <wave SHA> <programme> <owned Geo> <family>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), wave = AcademyCampaign.plain(Path.of(args[1]));
		final Path game = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[5]));
		final Path programme = AcademyCampaign.plain(Path.of(args[4]));
		require(game.startsWith(root) && !root.equals(game) && geo.startsWith(root) && !root.equals(geo), "isolated stock and Geo");
		final var source = manifest(wave, args[3], "ACADEMY_NATIVE_WORK_WAVE/1");
		final String index = field(source, "index");
		require(field(source, "discoveryEvaluator").equals(AcademyCampaign.trainerPin())
			&& field(source, "environment").equals(String.join("\t", AcademyKnowledge.enginePin(),
				AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "exact native challenge evaluator and environment");
		final Path summary = AcademyCampaign.plain(wave.resolve(SUMMARY));
		require(digest(summary).equals(field(source, "discoveryCohorts")), "sealed challenge plan");
		final var plan = Files.readAllLines(summary);
		require(plan.getFirst().equals(SCHEMA) && field(plan, "index").equals(index), "same accepted challenge index");
		final var fit = new TreeMap<String, Challenge>();
		final Set<String> fixtures = new HashSet<>();
		try (var orders = reader(table(wave, plan, ORDERS)))
		{
			header(orders, ORDER_COLUMNS);
			for (String line; (line = orders.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == ORDER_COLUMNS.length && f[5].equals("NONE") && fixtures.add(f[3]), "independent sealed challenge");
				if (!f[0].equals(args[6]) || !f[1].equals(Stage.FIT.name())) { continue; }
				final var probe = new Challenge(f[0], Stage.FIT, f[2], f[3], Long.parseLong(f[4]));
				require(fit.putIfAbsent(f[2], probe) == null && phase(f[3]) == Stage.FIT
					&& probe.seed() == seed(index, f[0], Stage.FIT, f[3]), "exact challenge and reserved FIT seed");
			}
		}
		require(fit.size() == CHALLENGES_PER_PHASE && !Files.exists(root.resolve(args[2])), "one previously unrun FIT challenge pair");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "unchanged programme");
		final var idle = AcademyActors.idleBaseline();
		final Path result = root.resolve(args[2]), pending = root.resolve(args[2] + ".pending");
		try (var log = writer(pending))
		{
			row(log, SCHEMA, index, args[3], AcademyCampaign.trainerPin(), args[6]);
			row(log, "driver", "fixture", "seed", "outcome", "observedComponents", "elapsedNanos", "courseCredit");
			final var seen = new HashSet<String>();
			final var classifier = new AcademyDiscoveryCohorts072(index, wave);
			final var accepted = AcademyProgram070.visitDriverRecipes(programme, objective -> fit.containsKey(objective.id()), (objective, recipe) ->
			{
				final var probe = fit.get(objective.id());
				if (probe == null) { return; }
				final var family = classifier.family(objective, recipe);
				require(family != null && key(family).equals(probe.family()) && objective.blindFixturePin().isEmpty()
					&& Job.fixturePin(recipe).equals(probe.fixture()) && seen.add(objective.id()), "same original recipe and hypothesis");
				final var request = Job.schedule(recipe, probe.seed(), recipe.durationSeconds(), false, false);
				final long start = System.nanoTime();
				try
				{
					final var observed = AcademyScenario066.runBootstrapped(request, objective, 0, AcademyKnowledge.empty(), () -> false);
					final String atoms = observed.opening() == null ? "-" : AcademyAdaptivePlanner.componentValues(objective, observed).keySet()
						.stream().sorted().collect(Collectors.joining(","));
					row(log, objective.id(), probe.fixture(), probe.seed(), observed.outcome(), atoms, System.nanoTime() - start, "NONE");
				}
				catch (Exception failure) { throw new IOException("Native challenge failed for " + objective.id(), failure); }
				AcademyActors.requireIdle(idle);
			});
			require(seen.equals(fit.keySet()) && accepted.index().equals(index), "all frozen challenges observed");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		Files.move(pending, result, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
	}
}
