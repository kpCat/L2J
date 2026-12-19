package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/**
 * Append-only calibration of the failed basic attack panel. Arguments: operation, owned output,
 * program, original curriculum and accepted index SHA. Run calibrate, calibrate-fresh and transfer
 * before calibrate-ordinary to exclude all their reservations. A failed phase stops that cohort.
 * The corresponding verify[-fresh|-transfer|-ordinary] modes never start a native observation.
 * None of these operations changes a historical outcome or issues a course verdict.
 */
public final class AcademySupplement072
{
	static final String PLAN = "b655d5939a9aac2513a37f8a009f2455fd4573a499db50f676ac775fa61b61e1";
	static final String BASIC = "ced2cc4ff2d81872099e714d6900c3186921dec2bf1421c13cb542ac200ef291";
	private static final String PREFIX = "5b40a3168d6afc98c1de68907b8e58491c893bb25a9b36714987f8dc31e01cf1";
	private static final int RESERVES = 16;
	private static final int POWERED = 4 * AcademyNumericImpactGate072.SAMPLE;
	private static final String ORDINARY = "SOLO_PVE_CONTACT_SINGLE_40_PLUS";
	record Option(String fixture, Stage stage, Set<String> features) { }
	record Scene(Option option, Job job) { }

	static String reserve(List<Option> options, Stage stage, Set<String> missing, Set<String> used)
	{
		for (var item : options)
		{
			if (item.stage() == stage && !used.contains(item.fixture()) && item.features().stream().anyMatch(missing::contains))
			{ return item.fixture(); }
		}
		return null;
	}

	private final Path output, program, bank;
	private final String index;
	private final List<String> summary;
	private final Map<Stage, List<Scene>> original = new EnumMap<>(Stage.class);
	private final Map<Stage, Set<String>> required = new EnumMap<>(Stage.class);
	private final Map<String, Scene> alternatives = new TreeMap<>();
	private final Set<String> used = new HashSet<>(), initials = new HashSet<>();
	private final Set<Long> seeds = new HashSet<>();
	private final Map<String, String> history = new HashMap<>();
	private final String historicalScope;

	private AcademySupplement072(String[] args) throws IOException
	{
		output = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		program = AcademyCampaign.plain(Path.of(args[2]));
		bank = AcademyCampaign.plain(Path.of(args[3]));
		index = args[4];
		require(digest(program.resolve("index.tsv")).equals(index), "unchanged accepted course");
		summary = AcademyPassiveFamily072.manifest(bank, PLAN, AcademyInitialCurriculum072.SCHEMA);
		final var prefix = bank.getParent().resolve("family-7899ebd996f844819df828246849245a/INDEPENDENT/page-28/" + BASIC + ".open.tsv");
		require(digest(AcademyCampaign.plain(prefix)).equals(PREFIX), "original failed panel");
		final var lines = Files.readAllLines(prefix);
		historicalScope = lines.get(1).split("\t")[5];
		for (String line : lines.subList(6, lines.size()))
		{
			final String[] f = line.split("\t");
			if (!f[3].equals("-")) { history.put(f[1], f[3]); }
		}
	}

	private static Scene scene(Objective objective, Recipe recipe, Stage stage, long seed, Set<String> features) throws IOException
	{
		require(!recipe.holdout() && objective.blindFixturePin().isEmpty() && objective.matchesFixture(recipe)
			&& objective.fixturePin().equals(Job.fixturePin(recipe)), "exact primary input");
		final var phase = switch (stage) { case FIT -> Phase.FIT; case QUALIFICATION -> Phase.QUALIFICATION; case BLIND -> Phase.BLIND_EFFECT; };
		final var job = new Job(0, 0, 0, false, Job.schedule(recipe, seed, recipe.durationSeconds(), stage != Stage.FIT, false), phase, objective.id());
		return new Scene(new Option(objective.fixturePin(), stage, Set.copyOf(features)), job);
	}

	private void plan(boolean fresh, boolean ordinary) throws IOException
	{
		final var fixtures = new HashSet<String>();
		final var features = new HashMap<String, Set<String>>();
		final var book = AcademyInitialCurriculumFit072.readRecipeBook(table(bank, summary, "initial-recipes.tsv.gz"));
		for (String line : Files.readAllLines(table(bank, summary, "initial-strata.tsv")))
		{
			final String[] f = line.split("\t");
			if (!f[0].equals(BASIC)) { continue; }
			required.computeIfAbsent(Stage.valueOf(f[1]), _ -> new TreeSet<>()).add(f[2]);
			for (String frame : f[3].split(",")) { features.computeIfAbsent(frame, _ -> new TreeSet<>()).add(f[2]); }
		}
		for (String line : Files.readAllLines(table(bank, summary, "initial-orders.tsv")))
		{
			final String[] f = line.split("\t");
			fixtures.add(f[3]);
			if (!Arrays.asList(f[8].split(",")).contains(BASIC)) { continue; }
			final var stage = Stage.valueOf(f[0]);
			final var entry = book.get(f[2]);
			require(entry.stage() == stage && f[1].equals("PRIMITIVE") && f[4].equals("0") && seeds.add(Long.valueOf(f[5])), "reserved primary");
			original.computeIfAbsent(stage, _ -> new ArrayList<>()).add(scene(AcademyObjectivePlan.decode(f[2]),
				entry.originalRecipe(), stage, Long.parseLong(f[5]), features.get(f[3])));
		}
		for (Stage stage : Stage.values()) { require(original.get(stage).size() == 48, "complete original panels"); }
		for (String line : Files.readAllLines(table(bank, summary, "issued-fixtures.tsv"))) { fixtures.add(line.split("\t")[0]); }
		if (ordinary)
		{
			// Never use a scene already committed to another diagnostic, regardless of its outcome.
			for (String name : List.of("FIT.plan.tsv", "fresh-FIT.plan.tsv", "transfer.plan.tsv"))
			{
				final var text = CombatTrainingCourseLedger.checked(Files.readString(AcademyCampaign.plain(output.resolve(name))));
				for (String row : text.lines().skip(1).toList())
				{
					final var job = Job.decode(name.startsWith("transfer") ? row.split("\t", 3)[2] : row);
					fixtures.add(AcademyObjectivePlan.decode(job.objectiveId()).fixturePin());
				}
			}
			for (Stage stage : Stage.values()) { required.put(stage, Set.of(ORDINARY)); }
		}
		final Set<String> members = new HashSet<>();
		try (var input = reader(table(bank, summary, "initial-members.tsv.gz")))
		{
			for (String line; (line = input.readLine()) != null;)
			{
				if (line.contains(BASIC)) { members.add(line.substring(0, line.indexOf('\t'))); }
			}
		}
		final var counts = new HashMap<String, Integer>();
		final var baseline = AcademyProgram070.visitDriverRecipes(program, o -> members.contains(o.id()) && !fixtures.contains(o.fixturePin()), (o, recipe) -> {
			if (recipe == null || recipe.setup() == null || !AcademyInitialEffectOutcome072.directObjective(o)) { return; }
			final var stage = AcademyInitialCurriculum072.stage(o.fixturePin());
			if (ordinary && (o.domain() != 'o' || o.leftSize() != 1 || o.rightSize() != 1 || o.level() < 40 || o.distance() > 50
				|| !recipe.setup().encounter().equals("ordinary") || !recipe.setup().statuses().isEmpty()
				|| !AcademyInitialComposition072.ordinaryScene(recipe.setup()))) { return; }
			final var route = AcademyInitialEffectOutcome072.route(o, recipe);
			if (route == AcademyBasicAttackModel.Route.NATIVE_ONLY) { return; }
			if (ordinary && route != AcademyBasicAttackModel.Route.SINGLE) { return; }
			final var facts = new TreeSet<>(AcademyInitialCurriculum072.strata(o));
			facts.addAll(AcademyInitialCurriculum072.recipeInputFacts(recipe));
			if (ordinary) { facts.add(ORDINARY); }
			facts.add("launchRoute=" + route);
			if (recipe.setup().supportGrant() != null) { facts.add("launchPreparation=SUPPORT_GRANT"); }
			facts.retainAll(required.get(stage));
			final int limit = ordinary ? 2 * POWERED : fresh ? RESERVES : 8;
			if (facts.stream().allMatch(f -> counts.getOrDefault(stage + f, 0) >= limit) || alternatives.containsKey(o.fixturePin())) { return; }
			final long seed = AcademyInitialCurriculum072.orderSeed(index, stage, Execution.PRIMITIVE, o.fixturePin(), o.id(), 0);
			require(seeds.add(seed), "unique replacement seed");
			final var timed = Job.schedule(recipe, recipe.seed(), o.domain() == 'p' ? 24 : 12, false, false);
			alternatives.put(o.fixturePin(), scene(o, timed, stage, seed, facts));
			for (String fact : facts) { counts.merge(stage + fact, 1, Integer::sum); }
		});
		require(baseline.index().equals(index), "reserve plan belongs to the current catalogue");
		System.out.printf("ORIGINAL=%d FRESH=%d HISTORICAL=%d%n", fixtures.size(), alternatives.size(), history.size());
	}

	private String seal(String file, String body) throws IOException
	{
		final var dest = output.resolve(file);
		AcademyCourseStorage.seal(dest, CombatTrainingCourseLedger.seal(body), 1024 * 1024);
		return digest(dest);
	}

	/** Independent FIT regression, deliberately outside all ordinary panels. No old BLIND scene can be selected. */
	private void profiles(boolean replay) throws Exception
	{
		final var excluded = new HashSet<String>();
		for (String name : List.of("initial-orders.tsv", "issued-fixtures.tsv"))
		{
			for (String row : Files.readAllLines(table(bank, summary, name))) { excluded.add(row.split("\t")[name.startsWith("initial") ? 3 : 0]); }
		}
		for (String name : List.of("FIT", "fresh-FIT", ORDINARY + "-FIT"))
		{
			final var text = CombatTrainingCourseLedger.checked(Files.readString(AcademyCampaign.plain(output.resolve(name + ".plan.tsv"))));
			for (String row : text.lines().skip(1).toList())
			{
				if (!row.startsWith("subset\t")) { excluded.add(AcademyObjectivePlan.decode(Job.decode(row).objectiveId()).fixturePin()); }
			}
		}
		final var counts = new HashMap<String, Integer>();
		final var checks = new ArrayList<Job>();
		final var baseline = AcademyProgram070.visitDriverRecipes(program, o -> (o.domain() == 'o' || o.domain() == 'b')
			&& o.leftSize() == 1 && o.rightSize() == 1
			&& o.distance() <= 50 && AcademyInitialEffectOutcome072.directObjective(o) && !excluded.contains(o.fixturePin())
			&& AcademyInitialCurriculum072.stage(o.fixturePin()) == Stage.FIT, (o, recipe) -> {
			if (recipe == null || recipe.holdout() || recipe.setup() == null || !recipe.setup().statuses().isEmpty()
				|| AcademyInitialEffectOutcome072.route(o, recipe) != AcademyBasicAttackModel.Route.SINGLE) { return; }
			final String profile = recipe.setup().encounter();
			if (!Set.of("blue", "ordinary").contains(profile) || counts.getOrDefault(profile, 0) >= 8 || !excluded.add(o.fixturePin())) { return; }
			final long seed = AcademyInitialCurriculum072.orderSeed(index, Stage.FIT, Execution.PRIMITIVE, o.fixturePin(), o.id(), 0);
			final var timed = Job.schedule(recipe, seed, 12, false, false);
			checks.add(scene(o, timed, Stage.FIT, seed, Set.of(profile)).job());
			counts.merge(profile, 1, Integer::sum);
		});
		require(baseline.index().equals(index) && counts.getOrDefault("blue", 0) >= 3 && counts.getOrDefault("ordinary", 0) >= 3,
			"insufficient independent profile scenes " + counts);
		final var plan = new StringBuilder("ACADEMY_POOL_AUDIT/1\t" + index + "\t" + PLAN + "\tNO_COURSE_CREDIT\n");
		for (var job : checks) { plan.append(job.encode()).append('\n'); }
		require(!replay || Files.isRegularFile(output.resolve("profiles.plan.tsv")), "missing profile plan");
		final String scope = seal("profiles.plan.tsv", plan.toString());
		final var evidence = new StringBuilder("ACADEMY_POOL_AUDIT_RESULT/1\t" + scope + "\n");
		final var valid = new HashMap<String, Integer>();
		int conflicts = 0;
		for (var job : checks)
		{
			final var o = AcademyObjectivePlan.decode(job.objectiveId());
			final var profile = job.recipe().setup().encounter();
			final Path receipt = output.resolve(o.fixturePin() + ".tsv");
			final var result = observe(job, scope, o, receipt, replay);
			final var observation = AcademyInitialEffectOutcome072.read(o, result, AcademyBasicAttackModel.Route.SINGLE);
			final double divisor = result.metrics().getOrDefault("stockSwing072_hpDivisor", 1d);
			if (observation.conflict()) { conflicts++; }
			if (observation.comparable() && observation.observed() > 0 && (profile.equals("blue") ? divisor > 1 : divisor == 1))
			{ valid.merge(profile, 1, Integer::sum); }
			evidence.append(profile).append('\t').append(o.fixturePin()).append('\t').append(digest(receipt)).append('\t')
				.append(observation.status()).append('\t').append(divisor).append('\n');
		}
		seal("profiles.result.tsv", evidence.toString());
		System.out.println("NATIVE_POOL_CHECK " + valid + " conflicts=" + conflicts);
		require(valid.size() == 2 && conflicts == 0, "both native pool profiles without contradiction");
	}

	private AcademyCampaign.Result observe(Job job, String scope, Objective objective, Path path, boolean replay) throws Exception
	{
		if (!Files.exists(path))
		{
			require(!replay, "missing observation");
			Files.createFile(output.resolve(objective.fixturePin() + ".claim"));
			final var observed = AcademyScenario066.observeInitialPrimitive(job.recipe(), objective);
			seal(path.getFileName().toString(), AcademyCampaignWorker.encode(scope, job, observed));
		}
		return AcademyCampaignWorker.decode(CombatTrainingCourseLedger.checked(Files.readString(AcademyCampaign.plain(path))), scope, job);
	}

	private String execute(Stage stage, String prior, boolean replay, boolean fresh, boolean ordinary) throws Exception
	{
		final int size = fresh ? POWERED : AcademyNumericImpactGate072.SAMPLE;
		final String tag = (ordinary ? ORDINARY + "-" : fresh ? "fresh-" : "") + stage;
		final var plan = new StringBuilder("ACADEMY_BASIC_RESERVE/1\t" + index + "\t" + PLAN + "\t" + prior + "\t" + stage + (fresh ? "\t" + size : "") + "\n");
		final var pool = alternatives.values().stream().filter(s -> s.option().stage() == stage).toList();
		if (ordinary) { plan.append("subset\t").append(ORDINARY).append('\n'); }
		for (var scene : pool) { plan.append(scene.job().encode()).append('\n'); }
		require(!replay || Files.isRegularFile(output.resolve(tag + ".plan.tsv")), "missing reserved plan");
		final String scope = seal(tag + ".plan.tsv", plan.toString());
		final var evidence = new StringBuilder("ACADEMY_BASIC_RESULT/1\t" + scope + "\n");
		final var samples = new ArrayList<AcademyNumericImpactGate072.Observation>();
		final var pending = new TreeSet<>(required.get(stage));
		final var queue = fresh ? new ArrayList<Scene>() : new ArrayList<>(original.get(stage));
		final var options = pool.stream().map(Scene::option).toList();
		final int budget = queue.size() + pool.size();
		for (int i = 0; i < budget; i++)
		{
			if (i >= queue.size())
			{
				// No result or score is consulted when choosing a substitute. Never replay a
				// rejected measurement. Once full, the numerical prefix cannot change.
				final String next = reserve(options, stage, pending.isEmpty() && samples.size() < size ? required.get(stage) : pending, used);
				if (next == null) { break; }
				queue.add(alternatives.get(next));
			}
			final var scene = queue.get(i);
			final var job = scene.job();
			final String fixture = scene.option().fixture();
			require(used.add(fixture), "unique phase and fixture");
			final Objective objective = AcademyObjectivePlan.decode(job.objectiveId());
			final Recipe input = Job.schedule(job.recipe(), job.recipe().seed(), job.recipe().durationSeconds(), false, false);
			final AcademyCampaign.Result result;
			final String pin;
			if (history.containsKey(fixture))
			{
				final String key = PhantomCombatScenarioGenerator.digest(historicalScope + "\nPRIMITIVE\n" + job.encode());
				final Path path = AcademyCampaign.plain(bank.getParent().resolve("initial-fit-observations/" + key + ".tsv"));
				pin = digest(path);
				require(stage == Stage.FIT && history.get(fixture).equals(pin), "reuse sealed FIT only");
				final String raw = CombatTrainingCourseLedger.checked(Files.readString(path));
				result = AcademyCampaignWorker.decode(raw.substring(raw.indexOf('\n') + 1), historicalScope, job);
			}
			else
			{
				final Path path = output.resolve(fixture + ".tsv");
				result = observe(job, scope, objective, path, replay);
				pin = digest(AcademyCampaign.plain(path));
			}
			final var sample = AcademyInitialEffectOutcome072.read(objective, result, AcademyInitialEffectOutcome072.route(objective, input));
			if (sample.conflict())
			{
				evidence.append(fixture).append('\t').append(pin).append('\t').append(sample.status()).append("\tfalse\n");
				seal(tag + ".conflict.tsv", evidence.toString());
				throw new IOException("ACADEMY_BASIC_CONFLICT " + stage + " " + sample.status() + " " + fixture);
			}
			final boolean eligible = sample.comparable() && initials.add(result.opening().initial());
			if (eligible)
			{
				pending.removeAll(scene.option().features());
				if (samples.size() < size) { samples.add(sample); }
			}
			evidence.append(fixture).append('\t').append(pin).append('\t').append(sample.status()).append('\t').append(eligible).append('\n');
			System.out.printf("%s %d %s %s n=%d missing=%d%n", stage, i, result.outcome(), sample.status(), samples.size(), pending.size());
			if (samples.size() == size)
			{
				if (!AcademyNumericImpactGate072.calibrated(samples, size))
				{
					seal(tag + ".rejected.tsv", evidence.toString());
					throw new IOException("ACADEMY_BASIC_NUMERIC_REJECTED " + stage);
				}
				if (pending.isEmpty()) { return seal(tag + ".passed.tsv", evidence.toString()); }
			}
		}
		seal(tag + ".insufficient.tsv", evidence.toString());
		throw new IOException("ACADEMY_BASIC_UNRESOLVED " + stage + " sample=" + samples.size() + " missing=" + pending);
	}

	public static void main(String[] args) throws Exception
	{
		try
		{
			final var run = new AcademySupplement072(args);
			final var root = AcademyFactorizedPlan.ownedRun(run.bank.getParent());
			final var game = AcademyCampaign.plain(Path.of("."));
			final var geo = AcademyCampaign.plain(Path.of(System.getProperty("phantom.academy.geo")));
			require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
				&& game.startsWith(root) && geo.startsWith(root) && !run.output.startsWith(root)
				&& Boolean.getBoolean("phantom.academy.basicAudit") && Boolean.getBoolean("phantom.academy.componentTrace")
				&& field(run.summary, "environment").equals(String.join("\t", AcademyKnowledge.enginePin(),
					AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "exact isolated family environment");
			AcademyActors.bootstrap(game, geo);
			final boolean replay = args[0].startsWith("verify");
			if (args[0].equals("profiles") || args[0].equals("verify-profiles"))
			{
				run.profiles(replay);
				StockCombatTrainingCapture.requireDatabaseFree();
				return;
			}
			if (args[0].equals("transfer") || args[0].equals("verify-transfer"))
			{
				AcademySupplementTransfer072.run(run.output, run.program, run.bank, run.summary, run.index, replay);
				StockCombatTrainingCapture.requireDatabaseFree();
				return;
			}
			final boolean ordinary = args[0].endsWith("-ordinary");
			final boolean fresh = ordinary || args[0].endsWith("-fresh");
			require(args[0].equals((replay ? "verify" : "calibrate") + (ordinary ? "-ordinary" : fresh ? "-fresh" : "")), "explicit operation");
			run.plan(fresh, ordinary);
			if (ordinary)
			{
				for (Stage stage : Stage.values())
				{
					require(run.alternatives.values().stream().filter(s -> s.option().stage() == stage).count() >= POWERED,
						"insufficient new scenes for " + stage);
				}
			}
			String pin = PREFIX;
			for (Stage stage : Stage.values())
			{
				pin = run.execute(stage, pin, replay, fresh, ordinary);
				System.out.println("PASSED " + stage + " " + pin);
			}
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		finally { ThreadPool.shutdown(); }
	}
}
