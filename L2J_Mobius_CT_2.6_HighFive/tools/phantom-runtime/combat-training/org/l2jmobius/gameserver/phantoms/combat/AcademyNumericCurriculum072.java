package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Work;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Reserve compact validation panels over the original catalogue, without altering its native agendas. */
public final class AcademyNumericCurriculum072
{
	static final String SCHEMA = "ACADEMY_INITIAL_NUMERIC_CURRICULUM/1";
	static final String CONDITION = "ADMITTED_OWNER_NUMERIC/1/";
	private static final String[] MEMBERS = { "driver", "fixture", "legacyWork", "initialWork", "modelRules", "stockRanks", "proofUnits", "courseCredit" };
	private static final String STRATA = "initial-strata.tsv";
	private static final String UNITS = "initial-units.tsv";
	private static final String ORDERS = "initial-orders.tsv";
	private static final String PVP = "pvp-frames.tsv";
	private static final String BLIND = "original-blind.tsv";
	private static final String INPUTS = "numeric-members.tsv.gz";

	private record Candidate(Objective objective, Recipe recipe, String contract, Set<String> strata, String state,
		boolean castConditions, String source, int hp)
	{
		String fixture() { return objective.fixturePin(); }
	}

	private record Fences(Set<String> original, Set<String> protectedFixtures) { }
	private record Budget(String agenda, long primary, long successful, long reserve, double effectiveRate) { }

	private record Reserved(List<Candidate> orders, Map<String, List<String>> witnesses, int pool)
	{
		long missing() { return witnesses.values().stream().filter(List::isEmpty).count(); }
	}

	static boolean matches(Path plan) throws IOException
	{
		final var summary = AcademyCampaign.plain(plan.resolve("summary.tsv"));
		try (var in = reader(summary)) { return SCHEMA.equals(in.readLine()); }
	}

	public static void main(String[] args) throws Exception
	{
		require((args.length == 8 || args.length == 10) && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& args[5].matches("[a-z][a-z0-9-]{0,39}"),
			"<owned run> <base plan> <base SHA> <programme> <geo> <new numeric plan> <engine SHA> <trainer SHA> [<reduced agenda> <agenda SHA>]");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var base = AcademyCampaign.plain(Path.of(args[1]));
		final var program = AcademyCampaign.plain(Path.of(args[3]));
		final var geo = AcademyCampaign.plain(Path.of(args[4]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var output = root.resolve(args[5]);
		require(base.startsWith(root) && !base.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& game.startsWith(root) && !game.equals(root) && Files.notExists(output, NOFOLLOW_LINKS), "owned immutable numeric inputs");
		final var original = manifest(base, args[2], AcademyInitialCurriculum072.SCHEMA);
		final String index = field(original, "index");
		final String[] originalEnvironment = field(original, "environment").split("\t", -1);
		final String stock = AcademyKnowledge.stockPin(game, true);
		final String geometry = AcademyOrdinaryGeometry.fingerprint(geo);
		require(AcademyKnowledge.enginePin().equals(args[6]) && AcademyCampaign.trainerPin().equals(args[7])
			&& originalEnvironment.length == 3 && originalEnvironment[1].equals(stock) && originalEnvironment[2].equals(geometry)
			&& digest(program.resolve("index.tsv")).equals(index), "same stock catalogue and exact prospective executor");
		final Budget budget = args.length == 8 ? null : budget(root, args[8], args[9], args[2], index, original);
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			AcademyCampaign.loadCatalogueStock(game, true);
			final var fences = fences(root, base, original);
			final var phases = phases(table(base, original, "phase-assignments.tsv"));
			final var contracts = new HashMap<String, String>();
			final var pools = new TreeMap<String, Map<Stage, Map<String, Candidate>>>();
			final var inputs = new TreeMap<String, String>();
			final var catalogue = AcademyProgram070.visitDriverRecipes(program, objective ->
				inScope(objective, fences.protectedFixtures()) && !contracts.computeIfAbsent(objective.first() + ":" + objective.firstRank(),
					unused -> contract(objective)).isEmpty(), (objective, recipe) ->
					{
						if (recipe == null || !exactOpening(objective, recipe)) { return; }
						final String contract = contracts.get(objective.first() + ":" + objective.firstRank());
						final Stage stage = phases.getOrDefault(objective.fixturePin(),
							Stage.values()[Integer.parseInt(objective.fixturePin().substring(0, 4), 16) % Stage.values().length]);
						final var candidate = candidate(objective, recipe, contract, "", 0);
						pools.computeIfAbsent(contract, unused -> new EnumMap<>(Stage.class))
							.computeIfAbsent(stage, unused -> new TreeMap<>()).merge(candidate.fixture(), candidate,
								(a, b) -> a.objective().id().compareTo(b.objective().id()) < 0 ? a : b);
						require(inputs.putIfAbsent(objective.id(), unit(contract)) == null, "one applicable law per original opening");
					});
			require(catalogue.index().equals(index) && !pools.isEmpty(), "exact programme and numerical members");
			repairMissingConditions(pools, fences);
			write(output, base, original, args[2], index, String.join("\t", args[6], stock, geometry), args[7], inputs, pools, budget);
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		finally
		{
			ThreadPool.shutdown();
		}
	}

	private static Budget budget(Path root, String source, String sha, String plan, String index, List<String> initial) throws IOException
	{
		final var path = AcademyCampaign.plain(Path.of(source));
		require(path.startsWith(root) && !path.equals(root), "owned reduced native agenda");
		final var previous = manifest(path, sha, AcademyInitialNativeReduction072.SCHEMA);
		final var base = field(previous, "base").split("\t", -1);
		final var jobs = field(previous, "wholeNativeJobsBeforeDisplacedAfter").split("\t", -1);
		final var interval = field(previous, "conditionalRemainingIncludingRetainedHistory").split("\t", -1);
		final var rate = field(previous, "rateAssumption").split("\t", -1);
		require(base.length == 6 && base[0].equals(plan) && base[2].equals(index) && jobs.length == 3
			&& rate.length == 3 && rate[2].equals("HISTORICAL_MIX_ONLY") && interval.length == 2
			&& field(previous, "scope").equals(field(initial, "scope"))
			&& field(previous, "qualifiedFullCourseEta").equals("UNAVAILABLE"), "same priced agenda and its unfinished-work assumptions");
		final long primary = Long.parseLong(jobs[2]), low = Long.parseLong(interval[0]), cap = Long.parseLong(interval[1]);
		require(primary >= 0 && primary <= low && low <= cap && Long.parseLong(jobs[0]) - Long.parseLong(jobs[1]) == primary,
			"nonnegative native base budget");
		try (var in = reader(table(path, previous, ORDERS)))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "priced native arm schema");
			long verified = 0;
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 9 && Integer.parseInt(f[6]) == Execution.valueOf(f[1]).arms(), "priced native arms");
				verified += Integer.parseInt(f[6]);
			}
			require(verified == primary, "priced native arms match the exact surviving queue");
		}
		final int historic = Integer.parseInt(rate[0]), usable = Integer.parseInt(rate[1]);
		require(historic > 0 && usable > 0 && usable <= 100, "valid historical rate assumptions");
		return new Budget(sha, primary, low, cap, historic * (usable / 100d));
	}

	private static void repairMissingConditions(Map<String, Map<Stage, Map<String, Candidate>>> families, Fences fences)
	{
		final var used = new HashSet<>(fences.protectedFixtures());
		for (var phases : families.values())
		{
			final var sources = phases.values().stream().flatMap(rows -> rows.values().stream()).sorted(Comparator.comparing(Candidate::fixture)).toList();
			final var required = new TreeSet<String>();
			sources.forEach(source -> required.addAll(source.strata()));
			for (Stage stage : Stage.values())
			{
				final var pool = phases.computeIfAbsent(stage, unused -> new TreeMap<>());
				final var missing = new TreeSet<>(required);
				pool.values().forEach(candidate -> missing.removeAll(candidate.strata()));
				for (String feature : new ArrayList<>(missing))
				{
					if (!missing.contains(feature)) { continue; }
					final Candidate variant = representative(sources, feature, stage, fences.original(), used);
					if (variant == null) { continue; }
					pool.put(variant.fixture(), variant);
					missing.removeAll(variant.strata());
				}
			}
		}
	}

	private static Candidate representative(List<Candidate> sources, String feature, Stage stage, Set<String> original, Set<String> used)
	{
		for (Candidate candidate : sources)
		{
			if (!candidate.strata().contains(feature) || !AcademyInitialRepresentative072.supports(candidate.objective(), candidate.recipe()))
			{ continue; }
			for (int hp : AcademyInitialRepresentative072.hitPools(stage))
			{
				final var recipe = AcademyInitialRepresentative072.recipe(candidate.objective(), candidate.recipe(), hp);
				if (recipe == null) { continue; }
				final var objective = AcademyObjectivePlan.decode(AcademyInitialRepresentative072.driver(candidate.objective(), recipe));
				if (exactOpening(objective, recipe) && !original.contains(objective.fixturePin()) && used.add(objective.fixturePin()))
				{ return candidate(objective, recipe, candidate.contract(), candidate.objective().id(), hp); }
			}
		}
		return null;
	}

	private static boolean inScope(Objective o, Set<String> blocked)
	{
		return AcademyInitialComposition072.ordinarySource(o) && o.firstRank() > 0 && o.firstRank() <= 100
			&& o.blindFixturePin().isEmpty() && !blocked.contains(o.fixturePin());
	}

	private static String contract(Objective objective)
	{
		final var skill = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (skill == null || !(AcademyPhysicalDamageLaw.supports(skill) || AcademyMagicDamageLaw.supportsFirstImpact(skill))) { return ""; }
		return AcademyMechanics.bindings(skill).stream().filter(binding -> binding.ordinal() == 0)
			.map(AcademyInitialCurriculum072::bindingKey).filter(AcademyNumericImpactGate072::supports)
			.findFirst().map(value -> CONDITION + value).orElse("");
	}

	private static Candidate candidate(Objective objective, Recipe recipe, String contract, String source, int hp)
	{
		final var skill = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		return new Candidate(objective, recipe, contract, strata(objective, recipe), AcademyInitialPolicyFixtures072.statePin(recipe),
			skill.hasCastPreconditions() || skill.hasItemCastPreconditions(), source, hp);
	}

	private static String unit(String contract) { return PhantomCombatScenarioGenerator.digest(Work.MECHANICAL_LAW + "\n" + contract); }

	private static boolean exactOpening(Objective objective, Recipe recipe)
	{
		return !recipe.holdout() && recipe.durationSeconds() <= 15 && objective.matchesFixture(recipe)
			&& objective.fixturePin().equals(Job.fixturePin(recipe))
			&& List.of("ordinary", "raid:stock").contains(recipe.setup().encounter())
			&& recipe.setup().npcCast() == null && recipe.setup().linkedActors().isEmpty();
	}

	private static Set<String> strata(Objective o, Recipe recipe)
	{
		final var values = new TreeSet<String>();
		values.add("environment=" + o.domain());
		values.add("party=" + (o.leftSize() == 1 ? "SOLO" : "PARTY"));
		values.add("opponents=" + (o.rightSize() == 1 ? "SINGLE" : "MULTIPLE"));
		values.add("levelBand=" + o.level() / 20);
		values.add("distanceBand=" + (o.distance() <= 50 ? "CONTACT" : "RANGED"));
		values.add("loadout=" + recipe.loadout());
		values.add("weapon=" + o.weaponFamily());
		if (recipe.setup().encounter().equals("raid:stock")) { values.add("raid=" + (o.rightSize() > 1 ? "GUARDS" : "BOSS")); }
		return Set.copyOf(values);
	}

	private static Reserved reserve(Map<String, Candidate> candidates, Set<String> required, Set<String> used, Set<String> states)
	{
		final var witnesses = new TreeMap<String, List<String>>();
		required.forEach(feature -> witnesses.put(feature, new ArrayList<>()));
		final var remaining = new ArrayList<>(candidates.values().stream()
			.filter(candidate -> !used.contains(candidate.fixture()) && !states.contains(candidate.state())).toList());
		final int available = remaining.size();
		final var selected = new ArrayList<Candidate>();
		while (selected.size() < AcademyAdaptivePlanner.discoveryAttemptLimit() && !remaining.isEmpty())
		{
			// Cover each condition first. Spend the reserve on independent witnesses to the same named inputs.
			final boolean primary = selected.size() < AcademyNumericImpactGate072.SAMPLE;
			final var best = remaining.stream().max(Comparator.comparingLong((Candidate candidate) ->
				candidate.strata().stream().filter(feature -> witnesses.get(feature).size() < (primary ? 1 : 2)).count())
				.thenComparing(candidate -> !candidate.castConditions())
				.thenComparing(Candidate::fixture, Comparator.reverseOrder())).orElseThrow();
			selected.add(best);
			remaining.removeIf(candidate -> candidate.state().equals(best.state()) || candidate.fixture().equals(best.fixture()));
			states.add(best.state());
			used.add(best.fixture());
			best.strata().forEach(feature -> witnesses.get(feature).add(best.fixture()));
		}
		return new Reserved(List.copyOf(selected), witnesses, available);
	}

	private static Fences fences(Path root, Path base, List<String> original) throws IOException
	{
		final var blocked = new HashSet<>(AcademyInitialEvidence072.issued(root).keySet());
		final var fixtures = new HashSet<String>();
		try (var in = reader(table(base, original, BLIND)))
		{
			header(in, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			int count = 0;
			for (String line; (line = in.readLine()) != null; count++)
			{
				final String[] f = line.split("\t", -1);
				blocked.add(f[1]);
				blocked.add(f[2]);
			}
			require(count == AcademyProgram070.HOLDOUT_COUNT, "all original independent holdouts excluded");
		}
		try (var in = reader(table(base, original, "initial-members.tsv.gz")))
		{
			header(in, MEMBERS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				fixtures.add(f[1]);
				if (f[2].equals("PRESERVE_NATIVE_HISTORY") || f[3].equals("ACCEPTED_BOUNDARY")) { blocked.add(f[1]); }
			}
		}
		return new Fences(fixtures, blocked);
	}

	private static Map<String, Stage> phases(Path table) throws IOException
	{
		final var result = new HashMap<String, Stage>();
		try (var in = reader(table))
		{
			header(in, "fixture", "originalStage", "reservedStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(result.putIfAbsent(f[0], Stage.valueOf(f[2])) == null, "one inherited phase per changed fixture");
			}
		}
		return result;
	}

	private static void write(Path output, Path base, List<String> original, String basePin, String index, String environment, String producer,
		Map<String, String> inputs, Map<String, Map<Stage, Map<String, Candidate>>> pools, Budget budget) throws IOException
	{
		Files.createDirectory(output);
		Files.copy(table(base, original, BLIND), output.resolve(BLIND));
		try (var out = writer(output.resolve(PVP))) { row(out, "driver", "fixture", "stage", "actorSource", "opponentSource", "opponentComposition", "fixtureJob"); }
		final var uniqueFixtures = new HashSet<String>();
		final var reservedFixtures = new HashSet<String>();
		final var reservedStates = new HashSet<String>();
		final var summaries = new TreeMap<String, Map<Stage, Reserved>>();
		long total = 0;
		int representatives = 0;
		try (var orders = writer(output.resolve(ORDERS)); var units = writer(output.resolve(UNITS)); var strata = writer(output.resolve(STRATA));
			var variants = writer(output.resolve(AcademyInitialRepresentative072.FILE));
			var recipes = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(
				output.resolve(AcademyInitialCurriculumFit072.RECIPES), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			orders.write(AcademyInitialCurriculum072.ORDERS);
			orders.newLine();
			row(units, (Object[]) AcademyInitialCurriculum072.UNIT_COLUMNS);
			row(strata, "unit", "stage", "stratum", "witness");
			row(recipes, "driver", "stage", "executions", "originalRecipeJob");
			row(variants, (Object[]) AcademyInitialRepresentative072.COLUMNS);
			for (var family : pools.entrySet())
			{
				final var required = new TreeSet<String>();
				family.getValue().values().forEach(pool -> pool.values().forEach(candidate -> required.addAll(candidate.strata())));
				final var reserved = new EnumMap<Stage, Reserved>(Stage.class);
				for (Stage stage : Stage.values())
				{ reserved.put(stage, reserve(family.getValue().getOrDefault(stage, Map.of()), required, reservedFixtures, reservedStates)); }
				summaries.put(family.getKey(), reserved);
			}
			for (Stage stage : Stage.values())
			{
				for (var family : summaries.entrySet())
				{
					final String contract = family.getKey(), unit = unit(contract);
					final Reserved reserved = family.getValue().get(stage);
					final int count = reserved.orders().size();
					total += count;
					row(units, unit, Work.MECHANICAL_LAW, contract, reserved.pool(), AcademyNumericImpactGate072.SAMPLE, 1, stage, count,
						count, Math.max(0, AcademyNumericImpactGate072.SAMPLE - count), reserved.missing(), "UNQUALIFIED", "CONDITIONAL_NATIVE_DISTRIBUTION");
					for (var feature : reserved.witnesses().entrySet())
					{ row(strata, unit, stage, feature.getKey(), feature.getValue().isEmpty() ? "-" : String.join(",", feature.getValue())); }
					for (Candidate candidate : reserved.orders())
					{
						final String driver = candidate.objective().id(), fixture = candidate.fixture();
						require(uniqueFixtures.add(fixture), "a numeric panel uses each original fixture once");
						row(orders, stage, Execution.PRIMITIVE, driver, fixture, 0,
							AcademyInitialCurriculum072.orderSeed(index, stage, Execution.PRIMITIVE, fixture, driver, 0), 1,
							candidate.recipe().durationSeconds(), unit);
						row(recipes, driver, stage, Execution.PRIMITIVE, new Job(0, 0, 0, false, candidate.recipe()).encode());
						if (!candidate.source().isEmpty())
						{
							row(variants, driver, candidate.source(), stage, candidate.hp());
							representatives++;
						}
					}
				}
			}
		}
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(
			output.resolve(INPUTS), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, "driver", "proofUnit", "disposition");
			for (var entry : inputs.entrySet()) { row(out, entry.getKey(), entry.getValue(), "CONDITIONAL_MODEL_INPUT"); }
		}
		final var summary = new StringWriter();
		try (var out = new BufferedWriter(summary))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "source", basePin, field(original, "environment"));
			row(out, "environment", environment);
			row(out, "compiler", producer);
			row(out, "scope", field(original, "scope"));
			row(out, "numericModelInputs", inputs.size());
			row(out, "independentRepresentatives", representatives, AcademyInitialRepresentative072.CONTRACT);
			row(out, "nativeNumericOrders", total, "RESERVE_CAP", "NO_COURSE_CREDIT");
			final int minimum = pools.size() * Stage.values().length * AcademyNumericImpactGate072.SAMPLE;
			row(out, "successfulNumericMinimum", minimum, "ALL_ADMITTED_AND_CALIBRATED");
			if (budget != null)
			{
				row(out, "pricedNativeAgenda", budget.agenda(), budget.primary(), "NO_ORDER_CREDIT_OR_CROSS_ENGINE_REUSE");
				final boolean ready = summaries.values().stream().flatMap(stages -> stages.values().stream())
					.allMatch(panel -> panel.missing() == 0 && panel.orders().size() >= AcademyNumericImpactGate072.SAMPLE);
				if (ready)
				{
					final long low = budget.successful() + minimum, cap = budget.reserve() + total;
					row(out, "conditionalNativeWorkIncludingNumeric", low, cap, "EXCLUDES_UNPRICED_BASE_ROUTES_AND_UNRESOLVED_PANELS");
					row(out, "conditionalDaysAtHistoricalRate", low / (24 * budget.effectiveRate()), cap / (24 * budget.effectiveRate()), budget.effectiveRate());
				}
				else { row(out, "conditionalNativeWorkIncludingNumeric", "INCOMPLETE_NUMERIC_RESERVATIONS"); }
			}
			row(out, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(out, "independentOriginalBlind", AcademyProgram070.HOLDOUT_COUNT, digest(output.resolve(BLIND)));
			for (var family : summaries.entrySet())
			{
				for (var phase : family.getValue().entrySet())
				{
					row(out, "familyPhase", family.getKey(), phase.getKey(), phase.getValue().pool(), phase.getValue().orders().size(), phase.getValue().missing());
				}
			}
			for (String file : List.of(ORDERS, UNITS, STRATA, PVP, BLIND, INPUTS, AcademyInitialRepresentative072.FILE, AcademyInitialCurriculumFit072.RECIPES))
			{ row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 64 * 1024);
	}

	private AcademyNumericCurriculum072() { }
}
