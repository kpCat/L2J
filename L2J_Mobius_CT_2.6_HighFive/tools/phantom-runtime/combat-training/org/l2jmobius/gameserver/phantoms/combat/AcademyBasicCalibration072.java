package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.entry;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.StringReader;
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
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData.Side;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicHitWork072.Branch;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Independent native calibration of the stock launch hit law, conditioned on the actual launch inputs. */
public final class AcademyBasicCalibration072
{
	private static final String PREVIOUS_SCHEMA = "ACADEMY_BASIC_CALIBRATION/2";
	private static final String SCHEMA = "ACADEMY_BASIC_CALIBRATION/3";
	static final String PREPARED_SCHEMA = "ACADEMY_PREPARED_HIT_CALIBRATION/1";
	private static final String PREPARED_NATIVE = "ACADEMY_PREPARED_HIT_CALIBRATION_NATIVE/1";
	private static final String HIT = "CONDITIONAL_HIT_THRESHOLD";
	static final String REQUESTS = "native-requests.tsv";
	private static final String NATIVE = "ACADEMY_BASIC_CALIBRATION_NATIVE/1";
	static final String MEMBERS = "hit-members.tsv.gz";
	static final String[] REQUEST_COLUMNS = { "scope", "phase", "attempt", "driver", "fixture" };
	private static final int MINIMUM_SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);
	private static final double MARGIN = .25, TAIL = .025;
	enum Stage { FIT, QUAL, BLIND }
	private enum Preparation
	{
		BARE, KNOWN_STATUS, ENCHANT_RANK, OTHER_ACQUISITION, ITEM_OR_AGATHION, LINKED_ACTOR, OTHER_STATUS, UNKNOWN
	}
	enum Gate { MATCHED_RESERVED_SAMPLE, INSUFFICIENT_NATIVE_SAMPLE, CALIBRATION_OUTSIDE_MARGIN, MISSING_NATIVE_FRAME, NATIVE_FRAME_DIVERGED }
	record SealedPlan(Path path, String pin, List<String> fields, String index, int sample, int attempts, String seedDomain)
	{
		boolean conditionalStatus() { return fields.getFirst().equals(SCHEMA); }
		boolean prepared() { return fields.getFirst().equals(PREPARED_SCHEMA); }
	}
	record Evidence(String unit, String pin, Gate gate, int attempts, int phasesPassed) { }
	private record Member(String driver, String fixture, int level, int distance) { }
	private record Setup(Preparation preparation, int statuses, int firstId) { }
	private record Request(int attempt, Member member) { }
	private record Frame(String outcome, Map<String, Double> metrics, long elapsedMillis, Double openingHit) { }
	record Hit(int threshold, int roll, int accuracy, int evasion, int height, boolean night, String side, boolean landed)
	{
		double probability() { return (threshold + 1) / 1000d; }
	}
	private record Measurement(int attempted, int size, long landed, double predicted, double lower, double upper, Gate gate)
	{
		String line(Stage phase)
		{
			return String.join("\t", "phase", phase.name(), Integer.toString(attempted), Integer.toString(size), Long.toString(landed),
				Double.toString(predicted), Double.toString(lower), Double.toString(upper), Boolean.toString(gate == Gate.MATCHED_RESERVED_SAMPLE));
		}
	}

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		if ((args.length == 8 || args.length == 9) && args[0].equals("--plan") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			try { plan(args); }
			finally { ThreadPool.shutdown(); }
		}
		else if (args.length == 8 && args[0].equals("--native") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"))
		{
			try { verify(args); }
			finally { ThreadPool.shutdown(); }
		}
		else { throw new IllegalArgumentException(
			"--plan <run> <output> <curriculum work> <work SHA> <discovery plan> <discovery SHA> <programme> [sample per phase] | "
			+ "--native <run> <plan> <plan SHA> <programme> <geo> <scope> <output>"); }
	}

	private static void plan(String[] args) throws Exception
	{
		final long start = System.nanoTime();
		final int sample = sampleSize(args.length == 9 ? args[8] : Integer.toString(MINIMUM_SAMPLE));
		final int attempts = sample + sample / 3;
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path work = AcademyCampaign.plain(Path.of(args[3])), discovery = AcademyCampaign.plain(Path.of(args[5]));
		final var workManifest = manifest(work, args[4], "ACADEMY_CURRICULUM_WORK/1");
		final var discoveryManifest = AcademyDiscoveryProbe072.manifest(discovery, args[6]);
		final String index = entry(workManifest, "index");
		require(entry(workManifest, "planSha").equals(args[6]) && entry(discoveryManifest, "index").equals(index)
			&& entry(workManifest, "originalDrivers").equals("319108") && entry(workManifest, "originalIndependentHoldouts").equals("26"),
			"same accepted plan and full catalogue");
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final String[] environment = entry(workManifest, "sharedStockHitEngineStockGeo").split("\t", -1);
		require(stock.startsWith(root) && !stock.equals(root) && environment.length == 3
			&& environment[0].equals(AcademyKnowledge.enginePin()) && environment[1].equals(AcademyKnowledge.stockPin(stock, true)),
			"same isolated stock for status classification");
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var launch = new HashMap<String, String>();
		try (var in = reader(table(discovery, discoveryManifest, "families.tsv")))
		{
			header(in, "family", "model", "bindingSignature", "memberCount", "representative", "independentApplicability");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 6, "discovery family row");
				if (f[1].equals("BASIC_LAUNCH"))
				{ require(launch.putIfAbsent(f[0], scope(f[2])) == null, "unique launch family"); }
			}
		}
		final var units = new TreeMap<String, List<Member>>();
		final var seen = new HashSet<String>();
		int immutableBlind = 0, hitCandidates = 0;
		try (var in = reader(table(work, workManifest, "work-by-driver.tsv.gz")))
		{
			header(in, "driver", "fixture", "originalRequirement", "independentBlind", "family", "nextWork", "numericScope", "nativeResidual", "evidenceSha");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 9 && seen.add(f[0]), "unique original work row");
				if (f[3].equals("true")) { immutableBlind++; }
				if (!f[6].equals(HIT)) { continue; }
				require(f[3].equals("false") && f[2].equals("NATIVE_DISCOVER_AND_QUALIFY") && launch.containsKey(f[4]),
					"only a launch threshold with its original native residual");
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(f[1].equals(objective.fixturePin()) && objective.blindFixturePin().isEmpty()
					&& AcademyBasicAttackModel.directDriver(objective), "original non-holdout attack");
				units.computeIfAbsent(launch.get(f[4]), unused -> new ArrayList<>()).add(
					new Member(f[0], f[1], objective.level(), objective.distance()));
				hitCandidates++;
			}
		}
		require(seen.size() == 319108 && immutableBlind == 26 && hitCandidates > 0, "all original work and holdouts preserved");
		final var hitIds = new HashSet<String>();
		units.values().forEach(unit -> unit.forEach(member -> hitIds.add(member.driver())));
		final var setups = new HashMap<String, Setup>();
		final var verified = new HashSet<String>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[7]), objective -> hitIds.contains(objective.id()), (objective, recipe) ->
		{
			if (!hitIds.contains(objective.id())) { return; }
			require(recipe != null && !recipe.holdout() && objective.matchesFixture(recipe) && verified.add(objective.id()),
				"pinned primary attack preparation");
			setups.put(objective.id(), setup(recipe));
		});
		require(accepted.index().equals(index) && verified.equals(hitIds), "exact accepted preparation for every hit member");
		final var groups = new TreeMap<String, List<Member>>();
		final var nativeSetup = new TreeMap<String, List<Member>>();
		final var preparations = new EnumMap<Preparation, Integer>(Preparation.class);
		units.forEach((unit, members) -> members.forEach(member ->
		{
			final var preparation = setups.get(member.driver()).preparation();
			preparations.merge(preparation, 1, Integer::sum);
			final var destination = switch (preparation)
			{
				case BARE, KNOWN_STATUS -> groups;
				default -> nativeSetup;
			};
			final String scope = preparation == Preparation.KNOWN_STATUS ? unit + "/" + preparation : unit;
			destination.computeIfAbsent(scope, unused -> new ArrayList<>()).add(member);
		}));
		final Path out = named(root, args[2], "");
		Files.createDirectory(out);
		int reservedUnits = 0, membersWithRequests = 0;
		try (var requests = writer(out.resolve(REQUESTS)); var members = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(out.resolve(MEMBERS), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(requests, (Object[]) REQUEST_COLUMNS);
			row(members, "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations");
			for (var entry : groups.entrySet())
			{
				final String scope = entry.getKey();
				final var unique = new HashSet<String>();
				final var candidates = entry.getValue().stream().sorted(Comparator.comparingInt((Member member) -> setups.get(member.driver()).statuses())
					.thenComparingInt(member -> setups.get(member.driver()).firstId()).thenComparingInt(Member::level)
					.thenComparingInt(Member::distance).thenComparing(Member::driver))
					.filter(member -> unique.add(member.fixture())).toList();
				final int required = Stage.values().length * attempts;
				final boolean scheduled = candidates.size() >= required;
				if (scheduled)
				{
					reservedUnits++;
					membersWithRequests += entry.getValue().size();
					for (int i = 0; i < required; i++)
					{
						// The supported sample sizes have a reservation count coprime to 37.
						// This visits quantiles across the range before the reserve is needed.
						final int quantile = i * 37 % required;
						final var member = candidates.get((int) ((2L * quantile + 1) * candidates.size() / (2 * required)));
						row(requests, scope, Stage.values()[i % Stage.values().length], 1 + i / Stage.values().length,
							member.driver(), member.fixture());
					}
				}
				for (var member : entry.getValue())
				{
					row(members, scope, member.driver(), member.fixture(),
						scheduled ? "PENDING_INDEPENDENT_PHASES" : "KEEP_ORIGINAL", "KEEP_ORIGINAL");
				}
			}
			for (var entry : nativeSetup.entrySet())
			{
				for (var member : entry.getValue())
				{ row(members, entry.getKey(), member.driver(), member.fixture(), "NATIVE_SETUP_REQUIRED", "KEEP_ORIGINAL"); }
			}
		}
		final int blocked = nativeSetup.values().stream().mapToInt(List::size).sum();
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, SCHEMA);
			row(summary, "curriculumSha", args[4]);
			row(summary, "discoverySha", args[6]);
			row(summary, "index", index);
			row(summary, "nativeEnvironment", entry(workManifest, "sharedStockHitEngineStockGeo"));
			row(summary, "calibrationTrainer", AcademyCampaign.trainerPin());
			row(summary, "originalDrivers", seen.size());
			row(summary, "originalIndependentHoldouts", immutableBlind);
			row(summary, "scope", HIT);
			row(summary, "hitMembers", hitCandidates);
			row(summary, "hitMembersWithPendingFamilyCalibration", membersWithRequests);
			row(summary, "hitMembersRequiringIndependentNativeSetup", blocked);
			row(summary, "hitMembersKeepingOriginalCalibration", hitCandidates - blocked - membersWithRequests);
			row(summary, "hitUnits", groups.size());
			for (var entry : preparations.entrySet()) { row(summary, "preparationDrivers", entry.getKey(), entry.getValue()); }
			row(summary, "hitUnitsWithIndependentRequests", reservedUnits);
			row(summary, "eligibleNativeJobsPerStage", sample);
			row(summary, "reservedNativeJobsPerStage", attempts);
			row(summary, "nativeJobsIfEveryAttemptEligible", reservedUnits * sample * Stage.values().length);
			row(summary, "nativeAttemptCapForThisWork", reservedUnits * attempts * Stage.values().length);
			row(summary, "verifiedRows", 0);
			row(summary, "qualifiedDriverClosures", 0);
			row(summary, "netFullCourseSavings", "UNKNOWN");
			for (String file : List.of(REQUESTS, MEMBERS)) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_BASIC_CALIBRATION_PLAN members=%d scheduled=%d units=%d reservations=%d elapsedNs=%d%n",
			hitCandidates, membersWithRequests, reservedUnits, reservedUnits * attempts * Stage.values().length, System.nanoTime() - start);
	}

	private static void verify(String[] args) throws Exception
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path plan = AcademyCampaign.plain(Path.of(args[2])), game = AcademyCampaign.plain(Path.of("."));
		final Path programme = AcademyCampaign.plain(Path.of(args[4])), geo = AcademyCampaign.plain(Path.of(args[5]));
		final Path output = named(root, args[7], ".tsv");
		final var sealed = readPlan(plan, args[3]);
		final var fields = sealed.fields();
		final String unit = args[6];
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& entry(fields, "calibrationTrainer").equals(AcademyCampaign.trainerPin())
			&& entry(fields, "nativeEnvironment").equals(String.join("\t", AcademyKnowledge.enginePin(),
				AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "same isolated engine, stock, and geo");
		final var requests = requests(sealed, unit);
		final var ids = new HashSet<String>();
		requests.values().forEach(list -> list.forEach(request -> ids.add(request.member().driver())));
		final var recipes = new HashMap<String, Recipe>();
		final var rankInputs = sealed.prepared() ? AcademyPreparedHitWork072.inputs(sealed, ids) : Map.<String, String>of();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, objective -> ids.contains(objective.id()), (objective, recipe) ->
		{
			if (!ids.contains(objective.id())) { return; }
			require(recipe != null && !recipe.holdout() && objective.matchesFixture(recipe)
				&& Job.fixturePin(recipe).equals(objective.fixturePin()) && recipes.putIfAbsent(objective.id(), recipe) == null,
				"exact frozen native recipe");
		});
		require(sealed.index().equals(accepted.index()) && recipes.keySet().equals(ids), "same accepted recipes and index");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var world = AcademyActors.idleBaseline();
		for (var entry : recipes.entrySet())
		{
			require(unit.equals(launchScope(AcademyObjectivePlan.decode(entry.getKey()), entry.getValue(), sealed)),
				"pinned recipes in the selected preparation and launch scope");
		}
		final Branch branch = Branch.valueOf(unit.split("/", -1)[0]);
		final var seeds = new HashSet<Long>();
		try (var out = writer(output))
		{
			row(out, sealed.prepared() ? PREPARED_NATIVE : NATIVE, sealed.pin(), sealed.index(), unit, AcademyCampaign.trainerPin());
			Gate state = Gate.MATCHED_RESERVED_SAMPLE;
			for (Stage stage : Stage.values())
			{
				final var hits = new ArrayList<Hit>();
				int attempted = 0;
				for (var request : requests.get(stage))
				{
					final var objective = AcademyObjectivePlan.decode(request.member().driver());
					final var base = recipes.get(objective.id());
					final long seed = seed(sealed, unit, stage, request);
					require(seeds.add(seed), "independent native replicates");
					final var recipe = Job.schedule(base, seed, base.durationSeconds(), !sealed.prepared() && stage != Stage.FIT, false);
					require(unit.equals(launchScope(objective, recipe, sealed)), "actual launch scope");
					final Frame frame;
					try (var audit = AcademyImpact.requestBasicAudit())
					{
						if (sealed.prepared())
						{
							final var initial = AcademyEnchantWork072.initialRanks(objective, recipe, rankInputs.get(objective.id()));
							final var observed = AcademyScenario066.observeWithInitialRanks(recipe, objective, initial);
							if (observed.outcome().equals("MEASURED"))
							{ require(observed.initializedRanks() == initial.size(), "prepared state reached before native launch"); }
							frame = new Frame(observed.outcome(), observed.metrics(), observed.elapsedMillis(), observed.openingHit());
						}
						else
						{
							final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, () -> false);
							frame = new Frame(result.outcome(), result.metrics(), result.elapsedMillis(), openingHit(objective, result));
						}
					}
					AcademyActors.requireIdle(world);
					attempted++;
					if (!frame.outcome().equals("MEASURED") || !frame.metrics().containsKey("basicAuditVersion"))
					{
						final boolean preLaunch = preLaunchRefusal(frame.outcome());
						row(out, "native", stage, attempted, objective.id(), request.member().fixture(), seed, frame.outcome(),
							preLaunch ? "PRE_LAUNCH_REFUSAL" : "NO_APPLICABLE_FRAME");
						if (preLaunch) { continue; }
						state = Gate.MISSING_NATIVE_FRAME;
						break;
					}
					final Hit hit;
					try { hit = hit(branch, frame.metrics(), frame.openingHit()); }
					catch (IOException divergence)
					{
						row(out, "native", stage, attempted, objective.id(), request.member().fixture(), seed, Gate.NATIVE_FRAME_DIVERGED);
						state = Gate.NATIVE_FRAME_DIVERGED;
						break;
					}
					row(out, "native", stage, attempted, objective.id(), request.member().fixture(), seed, hit.threshold(), hit.roll(),
						hit.accuracy(), hit.evasion(), hit.height(), hit.night(), hit.side(), hit.landed(), frame.elapsedMillis());
					hits.add(hit);
					if (hits.size() == sealed.sample()) { break; }
				}
				final var measurement = measure(hits, attempted, sealed.sample(), state);
				out.write(measurement.line(stage));
				out.newLine();
				out.flush();
				state = measurement.gate();
				if (state != Gate.MATCHED_RESERVED_SAMPLE) { break; }
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			row(out, "result", state);
			row(out, "verifiedRows", 0);
			row(out, "qualifiedDriverClosures", 0);
			System.out.printf("ACADEMY_BASIC_CALIBRATION_NATIVE scope=%s state=%s jobs=%d%n", unit, state, seeds.size());
		}
	}

	static SealedPlan readPlan(Path path, String pin) throws IOException
	{
		final var fields = manifest(path, pin, PREVIOUS_SCHEMA, SCHEMA, PREPARED_SCHEMA);
		final String index = entry(fields, "index");
		final int sample = sampleSize(entry(fields, "eligibleNativeJobsPerStage")), attempts = sample + sample / 3;
		require(Integer.toString(attempts).equals(entry(fields, "reservedNativeJobsPerStage")) && index.matches("[a-f0-9]{64}"), "sealed sample and reserve");
		final String source = fields.getFirst().equals(PREPARED_SCHEMA) ? entry(fields, "enchantWorkSha") : entry(fields, "discoverySha");
		final String seedDomain = entry(fields, "curriculumSha") + "\n" + source + "\n" + index + "\n" + sample;
		return new SealedPlan(path, pin, fields, index, sample, attempts, seedDomain);
	}

	private static Map<Stage, List<Request>> requests(SealedPlan plan, String unit) throws IOException
	{
		final var requests = new EnumMap<Stage, List<Request>>(Stage.class);
		final var fixtures = new HashSet<String>();
		final var ids = new HashSet<String>();
		try (var in = reader(table(plan.path(), plan.fields(), REQUESTS)))
		{
			header(in, REQUEST_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == REQUEST_COLUMNS.length, "exact native request");
				if (!f[0].equals(unit)) { continue; }
				final Stage phase = Stage.valueOf(f[1]);
				final var objective = AcademyObjectivePlan.decode(f[3]);
				final var list = requests.computeIfAbsent(phase, unused -> new ArrayList<>());
				require(1 + list.size() == Integer.parseInt(f[2]) && !objective.fixturePin().isEmpty()
					&& objective.fixturePin().equals(f[4]) && objective.blindFixturePin().isEmpty()
					&& ids.add(f[3]) && fixtures.add(f[4]), "disjoint phase requests");
				list.add(new Request(list.size() + 1, new Member(f[3], f[4], objective.level(), objective.distance())));
			}
		}
		require(requests.size() == Stage.values().length && requests.values().stream().allMatch(list -> list.size() == plan.attempts()),
			"complete predeclared phases");
		return requests;
	}

	private static long seed(SealedPlan plan, String unit, Stage stage, Request request)
	{
		final String pin = PhantomCombatScenarioGenerator.digest(plan.fields().getFirst() + "\n" + plan.seedDomain() + "\n" + unit + "\n" + stage
			+ "\n" + request.attempt() + "\n" + request.member().driver());
		return Long.parseUnsignedLong(pin.substring(0, 16), 16);
	}

	static Evidence readEvidence(SealedPlan plan, Path file, String pin) throws IOException
	{
		final String transcript = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(file), 256 * 1024);
		require(PhantomCombatScenarioGenerator.digest(transcript).equals(pin), "pinned native result");
		try (var in = new BufferedReader(new StringReader(transcript)))
		{
			final String[] head = fields(in.readLine());
			require(head.length == 5 && head[0].equals(plan.prepared() ? PREPARED_NATIVE : NATIVE)
				&& head[1].equals(plan.pin()) && head[2].equals(plan.index())
				&& head[4].equals(entry(plan.fields(), "calibrationTrainer")), "exact native result authority");
			final String unit = head[3];
			final var reservations = requests(plan, unit);
			final var seeds = new HashSet<Long>();
			int phasesPassed = 0;
			Gate gate = Gate.MATCHED_RESERVED_SAMPLE;
			for (Stage stage : Stage.values())
			{
				final var hits = new ArrayList<Hit>();
				int attempted = 0;
				String line = in.readLine();
				while (line != null && line.startsWith("native\t"))
				{
					require(attempted < plan.attempts() && hits.size() < plan.sample() && gate == Gate.MATCHED_RESERVED_SAMPLE, "native stage stop");
					final var request = reservations.get(stage).get(attempted++);
					final long seed = seed(plan, unit, stage, request);
					final String[] f = fields(line);
					require(f.length >= 7 && f[1].equals(stage.name()) && f[2].equals(Integer.toString(attempted))
						&& f[3].equals(request.member().driver()) && f[4].equals(request.member().fixture())
						&& f[5].equals(Long.toString(seed)) && seeds.add(seed), "unchanged reserved fixture and seed");
					if (f.length == 15) { hits.add(readHit(f)); }
					else if (f.length == 7 && f[6].equals(Gate.NATIVE_FRAME_DIVERGED.name())) { gate = Gate.NATIVE_FRAME_DIVERGED; }
					else if (f.length == 8 && preLaunchRefusal(f[6]) && f[7].equals("PRE_LAUNCH_REFUSAL")) { /* consumes only an attempt */ }
					else if (f.length == 8 && !preLaunchRefusal(f[6]) && f[7].equals("NO_APPLICABLE_FRAME")) { gate = Gate.MISSING_NATIVE_FRAME; }
					else { throw new IOException("ACADEMY_072_HIT_NATIVE_FRAME"); }
					line = in.readLine();
				}
				require(gate != Gate.MATCHED_RESERVED_SAMPLE || hits.size() == plan.sample() || attempted == plan.attempts(), "complete native phase boundary");
				final var measurement = measure(hits, attempted, plan.sample(), gate);
				require(measurement.line(stage).equals(line), "independently recomputed phase result");
				gate = measurement.gate();
				if (gate != Gate.MATCHED_RESERVED_SAMPLE) { break; }
				phasesPassed++;
			}
			require(("result\t" + gate).equals(in.readLine()) && "verifiedRows\t0".equals(in.readLine())
				&& "qualifiedDriverClosures\t0".equals(in.readLine()) && in.readLine() == null, "result and native-only provenance");
			return new Evidence(unit, pin, gate, seeds.size(), phasesPassed);
		}
	}

	private static Measurement measure(List<Hit> hits, int attempts, int sample, Gate observed)
	{
		final long landed = hits.stream().filter(Hit::landed).count();
		final double predicted = hits.stream().mapToDouble(Hit::probability).average().orElse(0d);
		final double empirical = hits.isEmpty() ? 0d : landed / (double) hits.size();
		final double lower = bound(empirical, hits.size(), 0d), upper = bound(empirical, hits.size(), 1d);
		Gate gate = observed;
		if (gate == Gate.MATCHED_RESERVED_SAMPLE)
		{
			if (hits.size() < sample) { gate = Gate.INSUFFICIENT_NATIVE_SAMPLE; }
			else if (lower < predicted - MARGIN || upper > predicted + MARGIN) { gate = Gate.CALIBRATION_OUTSIDE_MARGIN; }
		}
		return new Measurement(attempts, hits.size(), landed, predicted, lower, upper, gate);
	}

	private static Hit readHit(String[] f) throws IOException
	{
		final int threshold = Integer.parseInt(f[6]), roll = Integer.parseInt(f[7]), accuracy = Integer.parseInt(f[8]), evasion = Integer.parseInt(f[9]);
		final int height = Integer.parseInt(f[10]);
		final Side side = Side.valueOf(f[12]);
		final boolean night = Boolean.parseBoolean(f[11]), landed = Boolean.parseBoolean(f[13]);
		require(f[11].equals(Boolean.toString(night)) && f[13].equals(Boolean.toString(landed)) && Long.parseLong(f[14]) >= 0
			&& roll >= 0 && roll < 1000 && accuracy >= 0 && evasion >= 0 && landed == (roll <= threshold)
			&& threshold == Formulas.physicalHitChance(accuracy - evasion, HitConditionBonusData.getInstance().getConditionBonus(height, night, side)),
			"pinned stock inputs and native outcome");
		return new Hit(threshold, roll, accuracy, evasion, height, night, side.name(), landed);
	}

	private static String[] fields(String line) throws IOException
	{
		require(line != null, "incomplete native result");
		return line.split("\t", -1);
	}

	private static int sampleSize(String value) throws IOException
	{
		final int n = Integer.parseInt(value);
		require(n >= MINIMUM_SAMPLE && n <= 4 * MINIMUM_SAMPLE && n % MINIMUM_SAMPLE == 0, "whole batches of independent observations");
		return n;
	}

	private static boolean preLaunchRefusal(String outcome)
	{
		// applyStatusProgram and target/context admission in AcademyScenario066 precede the observed launch.
		return outcome.startsWith("UNSUPPORTED_EXACT_STATUS_") || outcome.equals("UNSUPPORTED_NATIVE_LOS")
			|| outcome.equals("UNSUPPORTED_PRIMITIVE_CONTEXT_UNAVAILABLE") || outcome.equals("UNSUPPORTED_NATIVE_ATTACK_TARGET");
	}

	private static Setup setup(Recipe recipe)
	{
		final var setup = recipe.setup();
		if (setup == null) { return new Setup(Preparation.UNKNOWN, 0, 0); }
		final var statuses = setup.statuses();
		final Preparation preparation;
		if (statuses.stream().anyMatch(status -> status.acquire() && status.rank() >= 100)) { preparation = Preparation.ENCHANT_RANK; }
		else if (statuses.stream().anyMatch(AcademyScenarioSpec.Status::acquire)) { preparation = Preparation.OTHER_ACQUISITION; }
		else if (!setup.linkedActors().isEmpty()) { preparation = Preparation.LINKED_ACTOR; }
		else if (statuses.isEmpty()) { preparation = Preparation.BARE; }
		else if (statuses.stream().anyMatch(status -> status.itemId() > 0 || status.agathionId() > 0)) { preparation = Preparation.ITEM_OR_AGATHION; }
		else if (statuses.stream().allMatch(status ->
		{
			final var skill = SkillData.getInstance().getExactSkill(status.id(), status.rank());
			return skill != null && !skill.isTransformation() && AcademyScenario066.nativeStatus(skill);
		})) { preparation = Preparation.KNOWN_STATUS; }
		else { preparation = Preparation.OTHER_STATUS; }
		return new Setup(preparation, statuses.size(), statuses.isEmpty() ? 0 : statuses.getFirst().id());
	}

	static Hit hit(Branch branch, Objective objective, AcademyCampaign.Result result) throws IOException
	{
		return hit(branch, result.metrics(), openingHit(objective, result));
	}

	static Double openingHit(Objective objective, AcademyCampaign.Result result)
	{
		if (result.opening() == null || result.opening().skillId() != 0 || !result.outcome().equals("MEASURED")
			|| !result.metrics().containsKey("basicAuditVersion")) { return null; }
		final var values = AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream()
			.filter(entry -> entry.getKey().endsWith("!-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET")).toList();
		return values.size() == 1 ? values.getFirst().getValue() : null;
	}

	private static Hit hit(Branch branch, Map<String, Double> metrics, Double openingHit) throws IOException
	{
		final var trace = AcademyBasicAudit072.read(metrics);
		require(trace.parts().size() == branch.rolls && trace.parts().stream().allMatch(AcademyBasicAudit072::stockConditionMatches),
			"native branch and conditions");
		final var part = trace.parts().getFirst();
		require(openingHit != null && openingHit == (part.hit() ? 1d : 0d), "actual owner hit trial agrees with captured roll");
		return new Hit(part.hitThreshold(), part.hitRoll(), part.accuracy(), part.evasion(), part.height(), part.night(),
			part.side().name(), part.hit());
	}

	static String launchScope(Objective objective, Recipe recipe, boolean conditionalStatus) throws IOException
	{
		final var preparation = setup(recipe).preparation();
		if (preparation != Preparation.BARE && (!conditionalStatus || preparation != Preparation.KNOWN_STATUS)) { return ""; }
		final String unit = launchScope(objective, recipe);
		return !unit.isEmpty() && preparation == Preparation.KNOWN_STATUS ? unit + "/" + preparation : unit;
	}

	static String launchScope(Objective objective, Recipe recipe, SealedPlan plan) throws IOException
	{
		if (!plan.prepared()) { return launchScope(objective, recipe, plan.conditionalStatus()); }
		final String unit = launchScope(objective, recipe);
		return unit.isEmpty() ? "" : AcademyPreparedHitWork072.scope(unit, recipe);
	}

	private static String launchScope(Objective objective, Recipe recipe) throws IOException
	{
		final var route = AcademyBasicAttackModel.plan(objective, recipe);
		return route.scope() == AcademyBasicAttackModel.Scope.LAUNCH_MODEL ? scope(objective.domain() + "/" + objective.leftSize() + "x"
			+ objective.rightSize() + "/" + route.route() + "/" + route.family() + "/" + route.encounter() + "/" + route.equipment()) : "";
	}

	/** Inverts the Chernoff bound for the mean of independent Bernoulli draws with unequal probabilities. */
	private static double bound(double observed, int n, double edge)
	{
		if (n == 0 || observed == edge) { return edge; }
		double rejected = edge, possible = observed;
		for (int i = 0; i < 56; i++)
		{
			final double mid = (rejected + possible) / 2;
			final double divergence = (observed == 0 ? 0 : observed * Math.log(observed / mid))
				+ (observed == 1 ? 0 : (1 - observed) * Math.log((1 - observed) / (1 - mid)));
			if (n * divergence > -Math.log(TAIL)) { rejected = mid; }
			else { possible = mid; }
		}
		return rejected;
	}

	private static String scope(String binding) throws IOException
	{
		final var branch = AcademyBasicHitWork072.branch(binding);
		final String[] f = binding.split("/", -1);
		require(f[0].matches("[optrb]") && f[1].matches("[1-9]x[1-9]") && f[4].matches("[a-z:]+")
			&& f[5].matches("[A-Z_]+"), "native launch conditions");
		return String.join("/", branch.name(), f[0], f[1].equals("1x1") ? "SOLO" : "PARTY", f[4], f[5]);
	}

	private static Path named(Path root, String name, String suffix) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}"), "owned output name");
		return root.resolve(name + suffix);
	}

	private static List<String> manifest(Path root, String pin, String... schemas) throws IOException
	{
		final var path = AcademyCampaign.plain(root.resolve("summary.tsv"));
		require(digest(path).equals(pin), "exact calibration input");
		final var lines = Files.readAllLines(path);
		require(!lines.isEmpty() && List.of(schemas).contains(lines.getFirst()), "calibration schema");
		return lines;
	}

	private AcademyBasicCalibration072() { }
}
