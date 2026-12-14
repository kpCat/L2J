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
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Schedules independent native contrasts for reusable obligations of an opening. */
final class AcademyDiscoveryObligations072
{
	static final String SUMMARY = "discovery-obligations.tsv";
	static final String SCHEMA = "ACADEMY_DISCOVERY_OBLIGATIONS/2";
	private static final String PRIOR_SCHEMA = "ACADEMY_DISCOVERY_OBLIGATIONS/1";
	private static final String MEMBERS = "discovery-obligation-members.tsv.gz";
	private static final String FACTORS = "discovery-obligation-factors.tsv";
	private static final String ORDERS = "discovery-obligation-orders.tsv";
	static final String FEEDBACK = "discovery-obligation-feedback.tsv";
	private static final String OBSERVATION = "ACADEMY_DISCOVERY_OBSERVATION/1";
	private static final int OBSERVATION_LIMIT = 256 * 1024;
	private static final String[] COLUMNS = { "stage", "driver", "fixture", "seed", "obligations", "courseCredit" };
	private static final Comparator<Fixture> ORDER = Comparator.comparingInt(Fixture::level).thenComparingInt(Fixture::rank)
		.thenComparingInt(Fixture::distance).thenComparingInt(Fixture::profession).thenComparing(Fixture::id);

	record Fixture(String id, String pin, int level, int profession, int rank, int distance, List<String> obligations) { }
	private record Candidate(String fixture, String family) { }
	private record Order(String driver, String fixture, long seed, Set<String> obligations) { }
	private record NativeObservation(String outcome, String elapsed, String pin, boolean reused) { }
	private enum Milestone
	{
		PREPARATION("STATUS_COMPOSITION/"),
		ADMISSION("OPENING_ADMISSION/");

		final String prefix;
		Milestone(String prefix) { this.prefix = prefix; }
	}
	private record Rejection(String fixture, String outcome, String observation, Milestone milestone) { }
	private record Feedback(String driver, Rejection rejection, String obligation) { }

	private static final class Bounds
	{
		private Fixture low;
		private Fixture high;
		private Fixture alternate;

		void include(Fixture member)
		{
			if (low == null || ORDER.compare(member, low) < 0) { low = member; }
			if (high == null || ORDER.compare(member, high) > 0)
			{
				if (high != null && !high.pin().equals(member.pin())) { alternate = high; }
				high = member;
			}
			else if (!high.pin().equals(member.pin()) && (alternate == null || ORDER.compare(member, alternate) > 0))
			{
				alternate = member;
			}
		}

		List<Fixture> pair()
		{
			if (low == null) { return List.of(); }
			final var edge = high.pin().equals(low.pin()) ? alternate : high;
			return edge == null ? List.of() : List.of(low, edge);
		}
	}

	private static final class Panel
	{
		private final EnumMap<Stage, Bounds> bounds = new EnumMap<>(Stage.class);
		private int members;

		void include(Fixture fixture, boolean protectedFixture)
		{
			members++;
			if (!protectedFixture)
			{
				bounds.computeIfAbsent(stage(fixture.pin()), unused -> new Bounds()).include(fixture);
			}
		}

		boolean ready()
		{
			return bounds.size() == Stage.values().length && bounds.values().stream().allMatch(bound -> bound.pair().size() == 2);
		}
	}

	private AcademyDiscoveryObligations072() { }

	static void plan(String[] args) throws Exception
	{
		require(args.length >= 7 && (args.length - 7) % 6 == 0
			&& Boolean.getBoolean("phantom.academy.standalone") && args[2].matches("[a-z][a-z0-9-]{0,39}"),
			"--obligation-plan <owned run> <output name> <source wave> <wave SHA> <programme> <owned Geo>"
				+ " [--feedback <prior plan> <prior SHA> <FIT result> <FIT SHA> <observation bank>]...");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1])), wave = AcademyCampaign.plain(Path.of(args[3]));
		final Path program = AcademyCampaign.plain(Path.of(args[5])), geo = AcademyCampaign.plain(Path.of(args[6])), game = AcademyCampaign.plain(Path.of("."));
		require(game.startsWith(root) && geo.startsWith(root) && !game.equals(root) && !geo.equals(root), "owned stock and Geo");
		final var front = manifest(wave, args[4], "ACADEMY_NATIVE_WORK_WAVE/1");
		final String index = field(front, "index"), environment = field(front, "environment");
		require(digest(program.resolve("index.tsv")).equals(index) && environment.equals(environment(game, geo)), "exact source wave boundary");
		final var rejections = new HashMap<String, Map<String, Rejection>>();
		final var priorPins = new TreeSet<String>();
		for (int i = 7; i < args.length; i += 6)
		{
			require(args[i].equals("--feedback") && priorPins.add(args[i + 2] + "\t" + args[i + 4]), "unique feedback input");
			for (var finding : readFeedback(args, i, index, environment).entrySet())
			{
				final var rejection = finding.getValue();
				rejections.computeIfAbsent(finding.getKey(), unused -> new TreeMap<>()).putIfAbsent(rejection.observation(), rejection);
			}
		}
		final Path cohortFile = AcademyCampaign.plain(wave.resolve(AcademyDiscoveryCohorts072.SUMMARY));
		require(digest(cohortFile).equals(field(front, "discoveryCohorts")), "pinned source cohort");
		final var cohort = Files.readAllLines(cohortFile);
		require(cohort.getFirst().equals("ACADEMY_DISCOVERY_COHORTS/1") && field(cohort, "index").equals(index)
			&& field(cohort, "originalDrivers").equals(Integer.toString(AcademyProgram070.DRIVER_COUNT))
			&& field(cohort, "independentBlind").equals(Integer.toString(AcademyProgram070.HOLDOUT_COUNT)), "full original source");
		final var selected = new HashMap<String, Candidate>();
		final var ids = new HashSet<String>();
		try (var in = reader(table(wave, cohort, "discovery-members.tsv.gz")))
		{
			header(in, "driver", "fixture", "existingWork", "hypothesis", "family", "route", "nativeOnModelRefusal");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && ids.add(f[0]), "unique original driver");
				if (f[2].equals("COHORT_CANDIDATE"))
				{
					require(f[6].equals("KEEP_ORIGINAL") && f[1].matches("[a-f0-9]{64}") && f[4].matches("[a-f0-9]{64}"),
						"only source candidates with native fallback");
					selected.put(f[0], new Candidate(f[1], f[4]));
				}
			}
		}
		require(ids.size() == AcademyProgram070.DRIVER_COUNT, "complete frozen source map");
		final var classifier = new AcademyDiscoveryCohorts072(index, wave);
		final var protectedFixtures = new HashSet<String>();
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		final var definitions = new HashMap<String, String>();
		final var candidates = new ArrayList<Fixture>(selected.size());
		final var feedback = new ArrayList<Feedback>();
		final int expected = selected.size();
		final int expectedFindings = rejections.values().stream().mapToInt(Map::size).sum();
		AcademyCampaign.loadCatalogueStock(game, true);
		final var boundary = AcademyProgram070.visitDriverRecipes(program, goal -> selected.containsKey(goal.id()), (goal, recipe) ->
		{
			require(ids.remove(goal.id()), "original ID at accepted boundary");
			protect(goal, observed, protectedFixtures);
			final var candidate = selected.remove(goal.id());
			if (candidate == null) { return; }
			require(recipe != null && candidate.fixture().equals(Job.fixturePin(recipe)), "same original candidate fixture");
			final var obligations = classifier.obligations(goal, recipe, candidate.family()).stream()
				.map(value -> definitions.computeIfAbsent(value, text -> text)).toList();
			for (var rejected : rejections.getOrDefault(goal.id(), Map.of()).values())
			{
				require(rejected.fixture().equals(candidate.fixture()), "feedback binds the actual original fixture");
				final var affected = obligations.stream().filter(obligation -> obligation.startsWith(rejected.milestone().prefix)).toList();
				require(affected.size() == 1, "unique relevant obligation at the observed milestone");
				feedback.add(new Feedback(goal.id(), rejected, key(affected.getFirst())));
				protectedFixtures.add(candidate.fixture());
			}
			candidates.add(new Fixture(goal.id(), candidate.fixture(), goal.level(), goal.professions().getFirst(),
				goal.firstRank(), goal.distance(), obligations));
		});
		require(boundary.index().equals(index) && ids.isEmpty() && selected.isEmpty() && candidates.size() == expected, "full candidate round trip");
		require(feedback.size() == expectedFindings, "all addressable counterexamples mapped");
		candidates.sort(Comparator.comparing(Fixture::id));
		compile(index, environment, args[4], Files.createDirectory(root.resolve(args[2])), candidates, protectedFixtures, feedback,
			priorPins);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static String environment(Path game, Path geo) throws Exception
	{
		return String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo));
	}

	private static void protect(AcademyObjectivePlan.Objective goal, Set<String> observed, Set<String> fixtures)
	{
		if (!goal.blindFixturePin().isEmpty())
		{
			fixtures.add(goal.fixturePin());
			fixtures.add(goal.blindFixturePin());
		}
		if (observed.contains(goal.id())) { fixtures.add(goal.fixturePin()); }
	}

	private static Map<String, Rejection> readFeedback(String[] args, int offset, String index, String environment) throws IOException
	{
		final Path previous = AcademyCampaign.plain(Path.of(args[offset + 1])), summary = AcademyCampaign.plain(previous.resolve(SUMMARY));
		final Path report = AcademyCampaign.plain(Path.of(args[offset + 3])), bank = AcademyCampaign.plain(Path.of(args[offset + 5]));
		final String prior = args[offset + 2];
		require(digest(summary).equals(prior) && digest(report).equals(args[offset + 4]), "exact earlier plan and FIT findings");
		final var fields = Files.readAllLines(summary);
		require(Set.of(PRIOR_SCHEMA, SCHEMA).contains(fields.getFirst()) && field(fields, "index").equals(index)
			&& field(fields, "environment").equals(environment) && field(fields, "sourceWave").equals(args[4]),
			"same accepted programme, source wave and stock environment");
		final var orders = new HashMap<String, Order>();
		final var rejections = new TreeMap<String, Rejection>();
		try (var findings = reader(report))
		{
			final var binding = findings.readLine().split("\t", -1);
			require(binding.length == 6 && binding[0].equals(fields.getFirst()) && binding[1].equals(index)
				&& binding[2].equals(field(fields, "evaluator")) && binding[3].equals(prior)
				&& binding[4].equals(Stage.FIT.name()) && binding[5].matches("[a-f0-9]{64}"), "pinned earlier FIT boundary");
			try (var in = reader(table(previous, fields, ORDERS)))
			{
				header(in, COLUMNS);
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", -1);
					require(f.length == COLUMNS.length && f[5].equals("NONE"), "earlier reservation without course credit");
					if (!f[0].equals(Stage.FIT.name())) { continue; }
					final var obligations = Set.of(f[4].split(","));
					if (!obligations.contains(binding[5])) { continue; }
					require(stage(f[2]) == Stage.FIT && orders.putIfAbsent(f[1], new Order(f[1], f[2], Long.parseLong(f[3]), obligations)) == null,
						"unique earlier FIT order");
				}
			}
			require(orders.size() == 2, "earlier FIT pair");
			header(findings, "driver", "fixture", "seed", "outcome", "elapsedNanos", "observation", "execution", "courseCredit");
			final var seen = new HashSet<String>();
			final var fixtures = new HashSet<String>();
			for (String line; (line = findings.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				final var order = orders.get(f[0]);
				require(f.length == 8 && order != null && f[1].equals(order.fixture()) && f[2].equals(Long.toString(order.seed()))
					&& f[5].matches("[a-f0-9]{64}") && (f[6].equals("NATIVE_RUN") || f[6].equals("REUSED")) && f[7].equals("NONE")
					&& seen.add(f[0]) && fixtures.add(f[1]), "earlier observation belongs to one independent control");
				final String identity = identity(prior, Stage.FIT, order);
				final Path record = AcademyCampaign.plain(bank.resolve(PhantomCombatScenarioGenerator.digest(identity) + ".tsv"));
				require(digest(record).equals(f[5]) && Files.size(record) <= OBSERVATION_LIMIT, "exact bound native observation");
				final String body = CombatTrainingCourseLedger.checked(Files.readString(record));
				require(body.startsWith(identity + String.join("\t", f[3], f[4], "NONE") + "\n"), "same measured milestone and cost");
				if (f[3].startsWith("UNSUPPORTED_EXACT_STATUS_"))
				{
					rejections.put(f[0], new Rejection(f[1], f[3], f[5], Milestone.PREPARATION));
				}
				else if (f[3].equals("UNSUPPORTED_PRIMITIVE_CONTEXT_UNAVAILABLE"))
				{
					rejections.put(f[0], new Rejection(f[1], f[3], f[5], Milestone.ADMISSION));
				}
			}
			require(seen.equals(orders.keySet()), "complete earlier FIT pair");
		}
		return rejections;
	}

	private static void compile(String index, String environment, String wavePin, Path output, List<Fixture> candidates,
		Set<String> protectedFixtures, List<Feedback> feedback, Set<String> priorPins) throws IOException
	{
		final var keys = new HashMap<String, String>();
		final var panels = new TreeMap<String, Panel>();
		for (var member : candidates)
		{
			for (String obligation : new HashSet<>(member.obligations()))
			{
				final String key = keys.computeIfAbsent(obligation, AcademyDiscoveryObligations072::key);
				panels.computeIfAbsent(key, unused -> new Panel()).include(member, protectedFixtures.contains(member.pin()));
			}
		}
		final Set<String> contradicted = feedback.stream().map(Feedback::obligation).collect(Collectors.toUnmodifiableSet());
		final Set<String> reserved = panels.entrySet().stream().filter(e -> e.getValue().ready() && !contradicted.contains(e.getKey())).map(Map.Entry::getKey)
			.collect(Collectors.toUnmodifiableSet());
		final var jobs = new TreeMap<Fixture, Set<String>>(ORDER);
		for (String id : reserved)
		{
			for (var bounds : panels.get(id).bounds.values())
			{
				for (var member : bounds.pair()) { jobs.computeIfAbsent(member, unused -> new TreeSet<>()).add(id); }
			}
		}
		try (var out = writer(output.resolve(FACTORS)))
		{
			row(out, "obligation", "stockBoundary", "members", "applicabilityControls", "status");
			for (var entry : new TreeMap<>(keys).entrySet())
			{
				final var panel = panels.get(entry.getValue());
				final boolean reserve = reserved.contains(entry.getValue());
				row(out, entry.getValue(), entry.getKey(), panel.members, reserve ? Stage.values().length * 2 : 0,
					reserve ? "RESERVED" : contradicted.contains(entry.getValue()) ? "CONTRADICTED" : "INSUFFICIENT_INDEPENDENT_FIXTURES");
			}
		}
		int completePanels = 0, contradictedDrivers = 0;
		try (var out = AcademyFactorizedQueue072.compressed(output.resolve(MEMBERS)))
		{
			row(out, "driver", "fixture", "orderedObligations", "controls", "nativeResidual");
			for (var member : candidates)
			{
				final var ids = member.obligations().stream().map(keys::get).toList();
				final boolean complete = reserved.containsAll(ids);
				final boolean rejected = ids.stream().anyMatch(contradicted::contains);
				if (complete) { completePanels++; }
				if (rejected) { contradictedDrivers++; }
				row(out, member.id(), member.pin(), String.join(",", ids), complete ? "RESERVED" : rejected ? "CONTRADICTED" : "INCOMPLETE", "KEEP_ORIGINAL");
			}
		}
		try (var out = writer(output.resolve(FEEDBACK)))
		{
			row(out, "driver", "fixture", "outcome", "observedMilestone", "affectedObligation", "nativeObservation");
			for (var item : feedback)
			{
				row(out, item.driver(), item.rejection().fixture(), item.rejection().outcome(), item.rejection().milestone(),
					item.obligation(), item.rejection().observation());
			}
		}
		try (var out = writer(output.resolve(ORDERS)))
		{
			row(out, (Object[]) COLUMNS);
			for (var entry : jobs.entrySet())
			{
				final var member = entry.getKey();
				final var phase = stage(member.pin());
				row(out, phase, member.id(), member.pin(), seed(index, phase, member.id(), member.pin()), String.join(",", entry.getValue()), "NONE");
			}
		}
		try (var out = writer(output.resolve(SUMMARY)))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "sourceWave", wavePin);
			row(out, "evaluator", AcademyCampaign.trainerPin());
			row(out, "readyCandidates", candidates.size());
			row(out, "distinctObligations", panels.size());
			row(out, "reservedObligations", reserved.size());
			row(out, "contradictedObligations", contradicted.size());
			row(out, "candidatesWithContradictedObligations", contradictedDrivers);
			row(out, "historicalFitObservationsReused", feedback.size());
			for (String input : priorPins) { row(out, "feedbackSource", input); }
			row(out, "candidatesWithAllApplicabilityControlsReserved", completePanels);
			row(out, "candidatesWithUnreservedObligations", candidates.size() - completePanels);
			row(out, "separateApplicabilityControlOrders", reserved.size() * Stage.values().length * 2);
			row(out, "jointNativeApplicabilityControlOrders", jobs.size());
			row(out, "nativeStartsRemoved", 0);
			row(out, "nativeQualification", "ORIGINAL_FIT_QUAL_BLIND_REQUIRED");
			row(out, "verifiedRows", 0);
			for (String file : List.of(MEMBERS, FACTORS, ORDERS, FEEDBACK)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
	}

	private static String key(String obligation)
	{
		return PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + obligation);
	}

	private static Stage stage(String fixture)
	{
		return Stage.values()[Integer.parseInt(fixture.substring(0, 4), 16) % Stage.values().length];
	}

	private static long seed(String index, Stage stage, String driver, String fixture)
	{
		return Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, index, stage.name(), driver, fixture))
			.substring(0, 16), 16);
	}

	static void challenge(String[] args) throws Exception
	{
		require(args.length == 9 && Boolean.getBoolean("phantom.academy.standalone") && args[3].matches("[a-z][a-z0-9-]{0,39}")
			&& args[8].matches("[a-f0-9]{64}"), "--obligation <owned run> <plan> <result name> <plan SHA> <programme> <owned Geo> <phase> <obligation>");
		final var stage = Stage.valueOf(args[7]);
		require(stage == Stage.FIT, "QUAL and BLIND stay sealed pending a validated FIT model");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1])), directory = AcademyCampaign.plain(Path.of(args[2]));
		final Path program = AcademyCampaign.plain(Path.of(args[5])), geo = AcademyCampaign.plain(Path.of(args[6])), game = AcademyCampaign.plain(Path.of("."));
		require(directory.startsWith(root) && game.startsWith(root) && geo.startsWith(root) && !game.equals(root) && !geo.equals(root),
			"native obligation inputs in owned run");
		final Path summary = AcademyCampaign.plain(directory.resolve(SUMMARY));
		require(digest(summary).equals(args[4]), "exact obligation plan");
		final var plan = Files.readAllLines(summary);
		require(plan.getFirst().equals(SCHEMA), "obligation plan schema");
		final String index = field(plan, "index"), evaluator = field(plan, "evaluator");
		require(evaluator.equals(AcademyCampaign.trainerPin()) && digest(program.resolve("index.tsv")).equals(index)
			&& field(plan, "environment").equals(environment(game, geo)), "exact evaluator and current programme environment");
		final var requested = new TreeMap<String, Order>();
		final var fixtures = new HashSet<String>();
		try (var in = reader(table(directory, plan, ORDERS)))
		{
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == COLUMNS.length && f[5].equals("NONE"), "reservation without course credit");
				if (!f[0].equals(stage.name())) { continue; }
				final var obligations = Set.of(f[4].split(","));
				if (!obligations.contains(args[8])) { continue; }
				final var order = new Order(f[1], f[2], Long.parseLong(f[3]), obligations);
				require(stage(f[2]) == stage && order.seed() == seed(index, stage, f[1], f[2])
					&& fixtures.add(f[2]) && requested.putIfAbsent(f[1], order) == null, "distinct sealed obligation controls");
			}
		}
		require(requested.size() == 2, "a reserved pair exists in the requested phase");
		final var classifier = new AcademyDiscoveryCohorts072(index, directory);
		final var protectedFixtures = new HashSet<String>();
		final var observed = AcademyProgram070.observedDriversAt(program, index);
		final var runnable = new TreeMap<String, AcademyCampaign.Recipe>();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var boundary = AcademyProgram070.visitDriverRecipes(program, goal -> requested.containsKey(goal.id()), (goal, recipe) ->
		{
			protect(goal, observed, protectedFixtures);
			final var order = requested.get(goal.id());
			if (order == null) { return; }
			require(recipe != null && goal.blindFixturePin().isEmpty() && Job.fixturePin(recipe).equals(order.fixture())
				&& classifier.obligations(goal, recipe, null).stream().map(AcademyDiscoveryObligations072::key).collect(Collectors.toSet())
					.containsAll(order.obligations()), "current stock capabilities for exact frozen fixture");
			runnable.put(goal.id(), recipe);
		});
		require(boundary.index().equals(index) && runnable.keySet().equals(requested.keySet())
			&& java.util.Collections.disjoint(protectedFixtures, fixtures), "unchanged independent fixtures and accepted history");
		final Path result = root.resolve(args[3]), pending = root.resolve(args[3] + ".pending");
		require(!Files.exists(result) && !Files.exists(pending), "new native obligation result");
		final Path bank = root.resolve("obligation-observations");
		try (var channel = FileChannel.open(root.resolve("obligation-worker.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			if (Files.notExists(bank, LinkOption.NOFOLLOW_LINKS)) { Files.createDirectory(bank); }
			AcademyCampaign.plain(bank);
			final var idle = AcademyActors.idleBaseline();
			try (var out = writer(pending))
			{
				row(out, SCHEMA, index, evaluator, args[4], stage, args[8]);
				row(out, "driver", "fixture", "seed", "outcome", "elapsedNanos", "observation", "execution", "courseCredit");
				for (var entry : runnable.entrySet())
				{
					final var order = requested.get(entry.getKey());
					final var observation = observe(bank, args[4], stage, order, entry.getValue(), idle);
					row(out, order.driver(), order.fixture(), order.seed(), observation.outcome(), observation.elapsed(),
						observation.pin(), observation.reused() ? "REUSED" : "NATIVE_RUN", "NONE");
				}
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			require(Files.notExists(result, LinkOption.NOFOLLOW_LINKS), "native result was not replaced");
			Files.move(pending, result, StandardCopyOption.ATOMIC_MOVE);
		}
	}

	private static NativeObservation observe(Path bank, String plan, Stage stage, Order order, AcademyCampaign.Recipe recipe,
		AcademyActors.WorldBaseline idle) throws Exception
	{
		final String identity = identity(plan, stage, order);
		final Path receipt = bank.resolve(PhantomCombatScenarioGenerator.digest(identity) + ".tsv");
		final boolean reuse = Files.exists(receipt, LinkOption.NOFOLLOW_LINKS);
		if (!reuse)
		{
			final var goal = AcademyObjectivePlan.decode(order.driver());
			final var request = Job.schedule(recipe, order.seed(), recipe.durationSeconds(), false, false);
			final long started = System.nanoTime();
			final var measurement = AcademyScenario066.runBootstrapped(request, goal, 0, AcademyKnowledge.empty(), () -> false);
			final long elapsed = System.nanoTime() - started;
			final var components = measurement.opening() == null ? Map.<String, Double>of()
				: AcademyAdaptivePlanner.componentValues(goal, measurement);
			AcademyActors.requireIdle(idle);
			final var body = new StringBuilder(identity).append(measurement.outcome()).append('\t').append(elapsed).append("\tNONE\n");
			new TreeMap<>(components).forEach((component, value) -> body.append(component).append('\t').append(Double.toHexString(value)).append('\n'));
			AcademyCourseStorage.seal(receipt, CombatTrainingCourseLedger.seal(body.toString()), OBSERVATION_LIMIT);
		}
		final Path observation = AcademyCampaign.plain(receipt);
		require(Files.size(observation) <= OBSERVATION_LIMIT, "bounded applicability observation");
		final String content = CombatTrainingCourseLedger.checked(Files.readString(observation));
		require(content.startsWith(identity), "observation belongs to the same immutable order");
		final var result = content.lines().skip(1).findFirst().orElseThrow().split("\t", -1);
		require(result.length == 3 && result[2].equals("NONE"), "observation is outside course credit");
		return new NativeObservation(result[0], result[1], digest(observation), reuse);
	}

	private static String identity(String plan, Stage stage, Order order)
	{
		return String.join("\t", OBSERVATION, plan, stage.name(), order.driver(), order.fixture(),
			Long.toString(order.seed()), String.join(",", new TreeSet<>(order.obligations()))) + "\n";
	}
}
