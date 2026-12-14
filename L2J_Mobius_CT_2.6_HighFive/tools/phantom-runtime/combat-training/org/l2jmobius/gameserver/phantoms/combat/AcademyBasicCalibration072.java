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
import java.nio.file.LinkOption;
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
import java.util.function.BooleanSupplier;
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
	private static final String JOINT = "HIT_AND_CRITICAL_GIVEN_HIT/1";
	private static final String JOINT_NATIVE = "ACADEMY_JOINT_BASIC_ROLL_NATIVE/1";
	private static final String CONTINUED_NATIVE = "ACADEMY_JOINT_BASIC_ROLL_CONTINUATION/1";
	private static final String STRATIFIED_NATIVE = "ACADEMY_STRATIFIED_BASIC_ROLL_NATIVE/1";
	private static final String KERNEL_NATIVE = "ACADEMY_FIRST_OWNER_ROLL_KERNEL_NATIVE/1";
	static final String HIT = "CONDITIONAL_HIT_THRESHOLD";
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
	enum Gate { MATCHED_RESERVED_SAMPLE, INSUFFICIENT_NATIVE_SAMPLE, CALIBRATION_OUTSIDE_MARGIN, MISSING_NATIVE_FRAME, NATIVE_FRAME_DIVERGED,
		INSUFFICIENT_CONDITION_COVERAGE }
	private record PrefixPins(String plan, String receipt) { }
	record SealedPlan(Path path, String pin, List<String> fields, String index, int sample, int attempts, String seedDomain,
		Set<String> conditions, String law, PrefixPins extension)
	{
		boolean conditionalStatus() { return fields.getFirst().equals(SCHEMA); }
		boolean prepared() { return fields.getFirst().equals(PREPARED_SCHEMA); }
		boolean joint() { return fields.contains("rollCalibration\t" + JOINT); }
		boolean stratified() { return fields.contains(AcademyRollLawPlan072.STRATIFIED_POLICY); }
		boolean stopImpossible() { return fields.contains(AcademyRollLawPlan072.STOP_POLICY); }
		String unit(String condition) { return conditions.contains(condition) ? law : condition; }
	}
	record Evidence(String unit, String pin, Gate gate, int attempts, int phasesPassed, int criticalPhasesPassed,
		Set<String> attemptedFixtures, Set<Long> seeds, boolean numericConflict)
	{
		boolean criticalCalibrated() { return gate == Gate.MATCHED_RESERVED_SAMPLE && criticalPhasesPassed == Stage.values().length; }
		boolean admitsKernelOnNativeFrame() { return !numericConflict && admissionFailure(gate); }
	}

	static boolean admissionFailure(Gate gate)
	{
		return gate == Gate.INSUFFICIENT_CONDITION_COVERAGE || gate == Gate.MISSING_NATIVE_FRAME;
	}
	private record Member(String driver, String fixture, int level, int distance) { }
	private record Setup(Preparation preparation, int statuses, int firstId) { }
	private record Request(int attempt, Member member, String condition) { }
	record Prefix(SealedPlan plan, Map<Stage, List<String[]>> rows)
	{
		int attempts() { return rows.values().stream().mapToInt(List::size).sum(); }
	}
	private record Frame(String outcome, Map<String, Double> metrics, long elapsedMillis, Double openingHit, Double openingCritical) { }
	interface Roll
	{
		double probability();
		boolean succeeded();
	}
	record Hit(int threshold, int roll, int accuracy, int evasion, int height, boolean night, String side, boolean landed) implements Roll
	{
		@Override public double probability() { return (threshold + 1) / 1000d; }
		@Override public boolean succeeded() { return landed; }
	}
	record Critical(int threshold, int roll) implements Roll
	{
		@Override public double probability() { return threshold / 1000d; }
		@Override public boolean succeeded() { return roll < threshold; }
	}
	private record Observation(Hit hit, Critical critical) { }
	private static final class Lane<T extends Roll>
	{
		private final List<T> rolls = new ArrayList<>();
		private final Map<String, Integer> conditions = new HashMap<>();
		private final int size;
		private final int reserved;
		private int open;

		Lane(int size, int strata, boolean stratified)
		{
			this.size = size;
			reserved = stratified ? AcademyRollLawPlan072.floor(size, strata) : 0;
			open = size - reserved * strata;
		}

		boolean accepts(String condition)
		{
			return open > 0 || conditions.getOrDefault(condition, 0) < reserved;
		}

		void add(T roll, String condition)
		{
			if (roll == null || !accepts(condition)) { return; }
			if (conditions.merge(condition, 1, Integer::sum) > reserved) { open--; }
			rolls.add(roll);
		}

		boolean complete() { return rolls.size() == size; }
	}

	private static final class Sample
	{
		private final Lane<Hit> hit;
		private final Lane<Critical> critical;

		Sample(SealedPlan plan)
		{
			this(plan.sample(), plan.conditions().size(), plan.stratified());
		}

		private Sample(int size, int strata, boolean stratified)
		{
			hit = new Lane<>(size, strata, stratified);
			critical = new Lane<>(size, strata, stratified);
		}

		void add(Observation observed, String condition)
		{
			hit.add(observed.hit(), condition);
			critical.add(observed.critical(), condition);
		}

		boolean complete(boolean wantsCritical)
		{
			return hit.complete() && (!wantsCritical || critical.complete());
		}

		boolean impossible(int remaining, boolean wantsCritical)
		{
			if (!hit.complete()) { return hit.size - hit.rolls.size() > remaining; }
			return wantsCritical && critical.size - critical.rolls.size() > remaining;
		}

		Request next(List<Request> available, boolean stratified)
		{
			// HIT selection never reads any roll outcome. Only after HIT fills do we use
			// the conditional lane, whose admission depends on contact, never on critical success.
			final var lane = hit.complete() ? critical : hit;
			for (int i = 0; i < available.size(); i++)
			{
				if (!stratified || lane.accepts(available.get(i).condition())) { return available.remove(i); }
			}
			return null;
		}

		Measurement measure(SealedPlan plan, int attempts, Gate gate, boolean isCritical)
		{
			final var lane = isCritical ? critical : hit;
			final int floor = AcademyRollLawPlan072.floor(plan.sample(), Math.max(1, plan.conditions().size()));
			if (gate == Gate.MATCHED_RESERVED_SAMPLE && lane.complete()
				&& plan.conditions().stream().anyMatch(condition -> lane.conditions.getOrDefault(condition, 0) < floor))
			{ gate = Gate.INSUFFICIENT_CONDITION_COVERAGE; }
			return AcademyBasicCalibration072.measure(lane.rolls, attempts, plan.sample(), gate);
		}

		boolean numericConflict(int attempted)
		{
			return outsideMargin(hit, attempted) || outsideMargin(critical, attempted);
		}

		private static boolean outsideMargin(Lane<?> lane, int attempted)
		{
			return lane.complete() && AcademyBasicCalibration072.measure(lane.rolls, attempted, lane.size,
				Gate.MATCHED_RESERVED_SAMPLE).gate() == Gate.CALIBRATION_OUTSIDE_MARGIN;
		}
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
		if (args.length == 1 && args[0].equals("--check-stratification"))
		{
			checkStratification();
			return;
		}
		if (args.length == 3 && args[0].equals("--inspect-reservation"))
		{
			final var plan = readPlan(AcademyCampaign.plain(Path.of(args[1])), args[2]);
			final var requests = requests(plan, plan.law());
			System.out.printf("ACADEMY_072_ROLL_RESERVATION conditions=%d stages=%d candidates=%d capPerPhase=%d floor=%d%n",
				plan.conditions().size(), requests.size(), requests.values().stream().mapToInt(List::size).sum(), plan.attempts(),
				AcademyRollLawPlan072.floor(plan.sample(), Math.max(1, plan.conditions().size())));
			return;
		}
		if ((args.length == 8 || args.length == 9) && args[0].equals("--plan") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			try { plan(args); }
			finally { ThreadPool.shutdown(); }
		}
		else if (args.length == 5 && args[0].equals("--joint-plan") && Boolean.getBoolean("phantom.academy.standalone"))
		{
			jointPlan(args);
		}
		else if (args.length == 8 && args[0].equals("--native") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"))
		{
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path output = named(root, args[7], ".tsv");
			final Path stop = output.resolveSibling(output.getFileName() + ".stop");
			final BooleanSupplier cancelled = () -> !Files.notExists(stop, LinkOption.NOFOLLOW_LINKS);
			checkCancelled(cancelled);
			try { verify(args, root, output, cancelled); }
			finally { ThreadPool.shutdown(); }
		}
		else { throw new IllegalArgumentException(
			"--plan <run> <output> <curriculum work> <work SHA> <discovery plan> <discovery SHA> <programme> [sample per phase] | "
			+ "--joint-plan <run> <output> <sealed hit plan> <plan SHA> | "
			+ "--native <run> <plan> <plan SHA> <programme> <geo> <scope> <output>"); }
	}

	private static void checkStratification() throws IOException
	{
		final var conditions = List.of("ordinary", "prepared", "scarce");
		for (int refused : List.of(14, 64))
		{
			for (boolean stratified : List.of(false, true))
			{
				final var sample = new Sample(48, conditions.size(), stratified);
				final var available = new ArrayList<Request>();
				final int slots = stratified ? 64 * conditions.size() : 64;
				for (int i = 0; i < slots; i++)
				{
					available.add(new Request(i + 1, null, conditions.get(i % conditions.size())));
				}
				int attempts = 0;
				int scarce = 0;
				while (attempts < 64 && !sample.complete(true) && (!stratified || !sample.impossible(64 - attempts, true)))
				{
					final var request = sample.next(available, stratified);
					require(request != null, "sealed admission fixture");
					attempts++;
					if (request.condition().equals("scarce") && ++scarce <= refused) { continue; }
					sample.add(new Observation(new Hit(980, 0, 0, 0, 0, false, "BACK", true), new Critical(250, 0)),
						request.condition());
				}
				final boolean covered = sample.hit.conditions.getOrDefault("scarce", 0) >= 8
					&& sample.critical.conditions.getOrDefault("scarce", 0) >= 8;
				require((sample.complete(true) && covered) == (stratified && refused == 14),
					"fixed total and reserved minimum cannot be exhausted by an easier condition");
				require(refused != 64 || !stratified || attempts < 64 && sample.impossible(64 - attempts, true),
					"stop once the fixed sample is mathematically unreachable");
				System.out.printf("sampling=%s refusals=%d attempts=%d hit=%d critical=%d scarce=%d covered=%b%n",
					stratified, refused, attempts, sample.hit.rolls.size(), sample.critical.rolls.size(),
					sample.hit.conditions.getOrDefault("scarce", 0), covered);
			}
		}
		final int width = AcademyRollLawPlan072.WIDE_WIDTH;
		final var wide = new Sample(48, width, true);
		final var hit = new Observation(new Hit(980, 0, 0, 0, 0, false, "BACK", true), new Critical(250, 0));
		for (int group = 0; group < width; group++)
		{
			for (int i = 0; i < (group == width - 1 ? 5 : 7); i++) { wide.add(hit, "condition" + group); }
		}
		require(!wide.complete(true) && wide.hit.rolls.size() == 47 && wide.critical.rolls.size() == 47,
			"surplus observations cannot replace the sixth slot in a wide condition");
		wide.add(hit, "condition" + (width - 1));
		require(wide.complete(true) && AcademyRollLawPlan072.admissibleWidth(48, width, true)
			&& !AcademyRollLawPlan072.admissibleWidth(48, width, false)
			&& !AcademyRollLawPlan072.admissibleWidth(24, width, true), "wide quota and intact old-size sampling");
		System.out.printf("sampling=wide conditions=%d hit=%d critical=%d minPerCondition=%d%n",
			width, wide.hit.rolls.size(), wide.critical.rolls.size(), AcademyRollLawPlan072.floor(48, width));
	}

	private static void jointPlan(String[] args) throws IOException
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path output = named(root, args[2], "");
		final var base = readPlan(AcademyCampaign.plain(Path.of(args[3])), args[4]);
		require(!base.joint(), "original sealed hit plan");
		final Map<String, Path> files = new TreeMap<>();
		for (String line : base.fields())
		{
			if (!line.startsWith("fileSha256\t")) { continue; }
			final var f = fields(line);
			require(f.length == 3 && f[1].matches("[a-z][a-z0-9-]*\\.tsv(?:\\.gz)?")
				&& !f[1].equals("summary.tsv") && !files.containsKey(f[1]), "sealed joint-plan input table");
			files.put(f[1], table(base.path(), base.fields(), f[1]));
		}
		require(files.containsKey(REQUESTS) && files.containsKey(MEMBERS), "existing membership and independent reservations");
		Files.createDirectory(output);
		for (var file : files.entrySet()) { Files.copy(file.getValue(), output.resolve(file.getKey())); }
		try (var out = writer(output.resolve("summary.tsv")))
		{
			for (String line : base.fields())
			{
				if (!line.startsWith("calibrationTrainer\t")) { out.write(line); out.newLine(); }
			}
			row(out, "calibrationTrainer", AcademyCampaign.trainerPin());
			row(out, "rollCalibration", JOINT);
			row(out, "inheritedHitPlanSha", base.pin());
			row(out, "criticalEligibleNativeJobsPerStage", base.sample());
			row(out, "jointAttemptCapPerStage", base.attempts());
			row(out, "qualificationUnit", "SAME_SCENE_ONE_HIT_AND_AT_MOST_ONE_CRITICAL_GIVEN_HIT");
		}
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

	private static void verify(String[] args, Path root, Path output, BooleanSupplier cancelled) throws Exception
	{
		final Path plan = AcademyCampaign.plain(Path.of(args[2])), game = AcademyCampaign.plain(Path.of("."));
		final Path programme = AcademyCampaign.plain(Path.of(args[4])), geo = AcademyCampaign.plain(Path.of(args[5]));
		final var sealed = readPlan(plan, args[3]);
		final var fields = sealed.fields();
		final String unit = args[6];
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& entry(fields, "calibrationTrainer").equals(AcademyCampaign.trainerPin())
			&& entry(fields, "nativeEnvironment").equals(String.join("\t", AcademyKnowledge.enginePin(),
				AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo))), "same isolated engine, stock, and geo");
		final var requests = requests(sealed, unit);
		final var previous = prefix(sealed, unit, requests);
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
		for (var list : requests.values())
		{
			for (var request : list)
			{
				final String driver = request.member().driver();
				require(request.condition().equals(launchScope(AcademyObjectivePlan.decode(driver), recipes.get(driver), sealed)),
					"pinned recipes in the selected preparation and launch condition");
			}
		}
		final var seeds = new HashSet<Long>();
		int inherited = 0;
		try (var out = writer(output))
		{
			row(out, nativeSchema(sealed), sealed.pin(), sealed.index(), unit, AcademyCampaign.trainerPin());
			out.flush();
			Gate state = Gate.MATCHED_RESERVED_SAMPLE;
			int criticalPhasesPassed = 0;
			for (Stage stage : Stage.values())
			{
				final boolean wantsCritical = sealed.joint() && criticalPhasesPassed == stage.ordinal();
				final var sample = new Sample(sealed);
				final var phaseRequests = requests.get(stage);
				int attempted = continuePhase(previous, stage, phaseRequests, sample, seeds);
				inherited += attempted;
				final var available = new ArrayList<>(phaseRequests.subList(attempted, phaseRequests.size()));
				while (attempted < sealed.attempts() && !sample.complete(wantsCritical)
					&& (!sealed.stopImpossible() || !sample.impossible(sealed.attempts() - attempted, wantsCritical)))
				{
					checkCancelled(cancelled);
					final var request = sample.next(available, sealed.stratified());
					if (request == null) { break; }
					final var objective = AcademyObjectivePlan.decode(request.member().driver());
					final var base = recipes.get(objective.id());
					final long seed = seed(sealed, unit, stage, request);
					require(seeds.add(seed), "independent native replicates");
					final var recipe = Job.schedule(base, seed, base.durationSeconds(), !sealed.prepared() && stage != Stage.FIT, false);
					require(request.condition().equals(launchScope(objective, recipe, sealed)), "actual launch condition");
					final Frame frame;
					try (var audit = AcademyImpact.requestBasicAudit())
					{
						if (sealed.prepared())
						{
							final var initial = AcademyEnchantWork072.initialRanks(objective, recipe, rankInputs.get(objective.id()));
							final var observed = AcademyScenario066.observeWithInitialRanks(recipe, objective, initial);
							if (observed.outcome().equals("MEASURED"))
							{ require(observed.initializedRanks() == initial.size(), "prepared state reached before native launch"); }
							frame = new Frame(observed.outcome(), observed.metrics(), observed.elapsedMillis(), observed.openingHit(), observed.openingCritical());
						}
						else
						{
							final var result = AcademyScenario066.runBootstrapped(recipe, objective, 0, null, cancelled);
							frame = new Frame(result.outcome(), result.metrics(), result.elapsedMillis(), openingHit(objective, result),
								sealed.joint() ? openingCritical(objective, result) : null);
						}
					}
					AcademyActors.requireIdle(world);
					attempted++;
					if (!frame.outcome().equals("MEASURED") || !frame.metrics().containsKey("basicAuditVersion"))
					{
						final boolean preLaunch = preLaunchRefusal(sealed, frame.outcome());
						row(out, "native", stage, attempted, objective.id(), request.member().fixture(), seed, frame.outcome(),
							preLaunch ? "PRE_LAUNCH_REFUSAL" : "NO_APPLICABLE_FRAME");
						out.flush();
						if (preLaunch) { continue; }
						state = Gate.MISSING_NATIVE_FRAME;
						break;
					}
					final Observation observed;
					final Branch branch = Branch.valueOf(request.condition().split("/", 2)[0]);
					try { observed = observe(branch, frame.metrics(), frame.openingHit(), frame.openingCritical(), sealed.joint()); }
					catch (IOException divergence)
					{
						row(out, "native", stage, attempted, objective.id(), request.member().fixture(), seed, Gate.NATIVE_FRAME_DIVERGED);
						state = Gate.NATIVE_FRAME_DIVERGED;
						break;
					}
					final var hit = observed.hit();
					final var critical = observed.critical();
					final String stem = String.join("\t", "native", stage.name(), Integer.toString(attempted), objective.id(),
						request.member().fixture(), Long.toString(seed), Integer.toString(hit.threshold()), Integer.toString(hit.roll()),
						Integer.toString(hit.accuracy()), Integer.toString(hit.evasion()), Integer.toString(hit.height()),
						Boolean.toString(hit.night()), hit.side(), Boolean.toString(hit.landed()), Long.toString(frame.elapsedMillis()));
					if (sealed.joint())
					{
						row(out, stem, critical == null ? "-" : critical.threshold(), critical == null ? "-" : critical.roll(),
							critical == null ? "-" : critical.succeeded());
					}
					else { row(out, stem); }
					out.flush();
					sample.add(observed, request.condition());
				}
				final var measurement = sample.measure(sealed, attempted, state, false);
				row(out, measurement.line(stage));
				if (sealed.joint())
				{
					final var critical = sample.measure(sealed, attempted, state, true);
					row(out, "critical_" + critical.line(stage));
					if (wantsCritical && critical.gate() == Gate.MATCHED_RESERVED_SAMPLE) { criticalPhasesPassed++; }
				}
				out.flush();
				state = measurement.gate();
				if (state != Gate.MATCHED_RESERVED_SAMPLE) { break; }
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			row(out, "result", state);
			if (sealed.joint()) { row(out, "criticalPhasesPassed", criticalPhasesPassed); }
			row(out, "verifiedRows", 0);
			row(out, "qualifiedDriverClosures", 0);
			System.out.printf("ACADEMY_BASIC_CALIBRATION_NATIVE scope=%s state=%s jobs=%d criticalPhases=%d inherited=%d new=%d%n",
				unit, state, seeds.size(), criticalPhasesPassed, inherited, seeds.size() - inherited);
		}
	}

	private static void checkCancelled(BooleanSupplier cancelled) throws InterruptedException
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("ACADEMY_ROLL_CALIBRATION_STOP_REQUESTED"); }
	}

	static SealedPlan readPlan(Path path, String pin) throws IOException
	{
		final var fields = manifest(path, pin, PREVIOUS_SCHEMA, SCHEMA, PREPARED_SCHEMA);
		final String index = entry(fields, "index");
		final var pinnedPrefix = fields.stream().filter(line -> line.startsWith("lawPrefix\t")).toList();
		require(pinnedPrefix.size() <= 1, "one immutable native prefix");
		final PrefixPins extension;
		if (pinnedPrefix.isEmpty()) { extension = null; }
		else
		{
			final String[] prior = fields(pinnedPrefix.getFirst());
			require(prior.length == 3 && prior[1].matches("[a-f0-9]{64}") && prior[2].matches("[a-f0-9]{64}"), "sealed prefix plan and receipt");
			extension = new PrefixPins(prior[1], prior[2]);
		}
		final int sample = sampleSize(entry(fields, "eligibleNativeJobsPerStage"));
		final int attempts = sample + (extension == null ? 1 : 2) * (sample / 3);
		require(Integer.toString(attempts).equals(entry(fields, "reservedNativeJobsPerStage")) && index.matches("[a-f0-9]{64}"), "sealed sample and reserve");
		final String source = fields.getFirst().equals(PREPARED_SCHEMA) ? entry(fields, "enchantWorkSha") : entry(fields, "discoverySha");
		final boolean joint = fields.contains("rollCalibration\t" + JOINT);
		if (joint)
		{
			require(entry(fields, "inheritedHitPlanSha").matches("[a-f0-9]{64}")
				&& entry(fields, "criticalEligibleNativeJobsPerStage").equals(Integer.toString(sample))
				&& entry(fields, "jointAttemptCapPerStage").equals(Integer.toString(attempts)), "same fixed independent sample and attempt cap");
		}
		final String seedDomain = entry(fields, "curriculumSha") + "\n" + source + "\n" + index + "\n" + sample
			+ (joint ? "\n" + JOINT + "\n" + pin : "");
		final String prefix = AcademyRollLawPlan072.SCOPES + "\t";
		final var declared = fields.stream().filter(line -> line.startsWith(prefix)).map(line -> line.substring(prefix.length())).toList();
		final Set<String> conditions = Set.copyOf(declared);
		final String law;
		if (declared.isEmpty()) { law = ""; }
		else
		{
			law = AcademyRollLawPlan072.law(conditions, entry(fields, "qualificationUnit"));
			require(joint && declared.size() == conditions.size() && entry(fields, "law").equals(law)
				&& entry(fields, "minimumObservationsPerConditionPerPhase").equals(Integer.toString(AcademyRollLawPlan072.floor(sample, conditions.size())))
				&& entry(fields, "independentCourseHoldoutsUnchanged").equals(Integer.toString(AcademyProgram070.HOLDOUT_COUNT)),
				"same threshold law, explicit conditions, and independent phase bounds");
		}
		require(extension == null || !conditions.isEmpty() && joint, "continuation of a stratified joint law");
		final var samplingPolicies = fields.stream().filter(line -> line.startsWith("samplingPolicy\t")).toList();
		require(samplingPolicies.isEmpty() || samplingPolicies.equals(List.of(AcademyRollLawPlan072.STRATIFIED_POLICY))
			&& !conditions.isEmpty() && joint && extension == null, "one versioned independent sampling policy");
		require(AcademyRollLawPlan072.admissibleWidth(sample, conditions.size(), !samplingPolicies.isEmpty()),
			"wide reservations keep every condition on all independent phases");
		if (!samplingPolicies.isEmpty())
		{
			require(entry(fields, "sealedCandidatePoolPerStage").equals(Integer.toString(attempts * conditions.size())),
				"physical attempt cap separate from candidate pool");
		}
		require(!law.equals(AcademyRollLawPlan072.KERNEL_QUALIFICATION) || !samplingPolicies.isEmpty() && extension == null,
			"stock kernel witnesses each branch in each independent stage");
		final var stopPolicies = fields.stream().filter(line -> line.startsWith("physicalStopPolicy\t")).toList();
		require(stopPolicies.isEmpty() || stopPolicies.equals(List.of(AcademyRollLawPlan072.STOP_POLICY))
			&& !samplingPolicies.isEmpty(), "early stop must be sealed with the sample policy");
		return new SealedPlan(path, pin, fields, index, sample, attempts, seedDomain, conditions, law, extension);
	}

	private static String nativeSchema(SealedPlan plan)
	{
		if (plan.extension() != null) { return CONTINUED_NATIVE; }
		if (plan.law().equals(AcademyRollLawPlan072.KERNEL_QUALIFICATION)) { return KERNEL_NATIVE; }
		if (plan.stratified()) { return STRATIFIED_NATIVE; }
		return plan.joint() ? JOINT_NATIVE : plan.prepared() ? PREPARED_NATIVE : NATIVE;
	}

	private static Map<Stage, List<Request>> requests(SealedPlan plan, String unit) throws IOException
	{
		final var requests = new EnumMap<Stage, List<Request>>(Stage.class);
		final var fixtures = new HashSet<String>();
		final var ids = new HashSet<String>();
		final boolean grouped = !plan.conditions().isEmpty();
		require(!grouped || unit.equals(plan.law()), "pinned law work unit");
		try (var in = reader(table(plan.path(), plan.fields(), REQUESTS)))
		{
			final String[] columns = grouped ? AcademyRollLawPlan072.REQUEST_COLUMNS : REQUEST_COLUMNS;
			header(in, columns);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == columns.length, "exact native request");
				if (!f[0].equals(unit)) { continue; }
				final Stage phase = Stage.valueOf(f[1]);
				final var objective = AcademyObjectivePlan.decode(f[3]);
				final var list = requests.computeIfAbsent(phase, unused -> new ArrayList<>());
				require(1 + list.size() == Integer.parseInt(f[2]) && !objective.fixturePin().isEmpty()
					&& objective.fixturePin().equals(f[4]) && objective.blindFixturePin().isEmpty()
					&& ids.add(f[3]) && fixtures.add(f[4]), "disjoint phase requests");
				final String condition = grouped ? f[5] : unit;
				require(!grouped || plan.conditions().contains(condition), "predeclared stratum");
				list.add(new Request(list.size() + 1, new Member(f[3], f[4], objective.level(), objective.distance()), condition));
			}
		}
		final int reservedPerCondition = plan.stratified() ? plan.attempts() : plan.attempts() / Math.max(1, plan.conditions().size());
		final int poolSize = plan.stratified() ? plan.attempts() * plan.conditions().size() : plan.attempts();
		require(requests.size() == Stage.values().length && requests.values().stream().allMatch(list -> list.size() == poolSize),
			"complete predeclared phases");
		for (var list : requests.values())
		{
			for (String condition : plan.conditions())
			{
				require(list.stream().filter(request -> request.condition().equals(condition)).count() >= reservedPerCondition,
					"balanced independent condition reservations");
			}
		}
		return requests;
	}

	static void requireReservations(SealedPlan plan, String unit) throws IOException
	{
		prefix(plan, unit, requests(plan, unit));
	}

	/** A continuation may fill missing observations. A complete negative test cannot be retried this way. */
	static Prefix shortPrefix(SealedPlan plan, Path path, String pin) throws IOException
	{
		require(plan.extension() == null && !plan.conditions().isEmpty(), "no repeated continuation");
		final var prior = readEvidence(plan, path, pin);
		final boolean hitShortage = prior.gate() == Gate.INSUFFICIENT_NATIVE_SAMPLE;
		final boolean criticalShortage = prior.gate() == Gate.MATCHED_RESERVED_SAMPLE && prior.phasesPassed() == Stage.values().length
			&& prior.criticalPhasesPassed() < Stage.values().length;
		require(hitShortage || criticalShortage, "a fixed sample is still missing native observations");
		final String raw = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(path), 256 * 1024);
		require(PhantomCombatScenarioGenerator.digest(raw).equals(pin), "same certified native receipt");
		final var stageRows = new EnumMap<Stage, List<String[]>>(Stage.class);
		for (String line : raw.lines().toList())
		{
			if (line.startsWith("native\t"))
			{
				final String[] row = fields(line);
				stageRows.computeIfAbsent(Stage.valueOf(row[1]), unused -> new ArrayList<>()).add(row);
			}
			else if (line.startsWith("critical_phase\t"))
			{
				final String[] row = fields(line);
				require(row[8].equals("true") || Integer.parseInt(row[3]) < plan.sample(),
					"only missing observations can extend a phase");
			}
		}
		return new Prefix(plan, stageRows);
	}

	private static Prefix prefix(SealedPlan plan, String unit, Map<Stage, List<Request>> requested) throws IOException
	{
		if (plan.extension() == null) { return null; }
		final Path path = AcademyCampaign.plain(plan.path().resolve(AcademyRollLawPlan072.PREFIX));
		final var prior = readPlan(path, plan.extension().plan());
		require(prior.law().equals(unit) && prior.conditions().equals(plan.conditions()) && prior.sample() == plan.sample()
			&& prior.index().equals(plan.index()) && prior.prepared() == plan.prepared()
			&& entry(prior.fields(), "inheritedHitPlanSha").equals(entry(plan.fields(), "inheritedHitPlanSha"))
			&& entry(prior.fields(), "nativeEnvironment").equals(entry(plan.fields(), "nativeEnvironment"))
			&& digest(table(prior.path(), prior.fields(), MEMBERS)).equals(digest(table(plan.path(), plan.fields(), MEMBERS))),
			"same members, probability law and native environment");
		if (plan.prepared())
		{
			final String ranks = AcademyRollLawPlan072.PREPARED;
			require(digest(table(prior.path(), prior.fields(), ranks)).equals(digest(table(plan.path(), plan.fields(), ranks))),
				"same prepared rank states");
		}
		final var original = requests(prior, unit);
		for (Stage stage : Stage.values())
		{
			require(requested.get(stage).subList(0, prior.attempts()).equals(original.get(stage)), "unchanged original phase reservations");
		}
		final var inherited = shortPrefix(prior, path.resolve(AcademyRollLawPlan072.PREFIX_RESULT), plan.extension().receipt());
		final var budget = plan.fields().stream().filter(line -> line.startsWith("nativeContinuationWork\t")).toList();
		require(budget.isEmpty() || budget.equals(List.of(String.join("\t", "nativeContinuationWork", Integer.toString(inherited.attempts()),
			Integer.toString(plan.attempts() * Stage.values().length - inherited.attempts())))), "true remaining continuation work");
		return inherited;
	}

	private static int continuePhase(Prefix prefix, Stage stage, List<Request> requests, Sample sample, Set<Long> seeds) throws IOException
	{
		if (prefix == null) { return 0; }
		int index = 0;
		for (String[] row : prefix.rows().getOrDefault(stage, List.of()))
		{
			require(seeds.add(Long.parseLong(row[5])), "unique inherited seeds");
			final var request = requests.get(index++);
			if (row.length == 18)
			{
				final var hit = readHit(row);
				sample.add(new Observation(hit, readCritical(row, hit.landed())), request.condition());
			}
		}
		return index;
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
			require(head.length == 5 && head[0].equals(nativeSchema(plan))
				&& head[1].equals(plan.pin()) && head[2].equals(plan.index())
				&& head[4].equals(entry(plan.fields(), "calibrationTrainer")), "exact native result authority");
			final String unit = head[3];
			final var reservations = requests(plan, unit);
			final var previous = prefix(plan, unit, reservations);
			final var seeds = new HashSet<Long>();
			final var attemptedFixtures = new HashSet<String>();
			int phasesPassed = 0, criticalPhasesPassed = 0;
			boolean numericConflict = false;
			Gate gate = Gate.MATCHED_RESERVED_SAMPLE;
			for (Stage stage : Stage.values())
			{
				final var sample = new Sample(plan);
				final boolean wantsCritical = plan.joint() && criticalPhasesPassed == stage.ordinal();
				final var phaseRequests = reservations.get(stage);
				int attempted = continuePhase(previous, stage, phaseRequests, sample, seeds);
				for (int i = 0; i < attempted; i++)
				{ require(attemptedFixtures.add(phaseRequests.get(i).member().fixture()), "independent inherited fixture"); }
				final var available = new ArrayList<>(phaseRequests.subList(attempted, phaseRequests.size()));
				String line = in.readLine();
				while (line != null && line.startsWith("native\t"))
				{
					require(attempted < plan.attempts() && !sample.complete(wantsCritical)
						&& (!plan.stopImpossible() || !sample.impossible(plan.attempts() - attempted, wantsCritical))
						&& gate == Gate.MATCHED_RESERVED_SAMPLE, "native stage stop");
					final var request = sample.next(available, plan.stratified());
					require(request != null, "next eligible sealed request");
					attempted++;
					final long seed = seed(plan, unit, stage, request);
					final String[] f = fields(line);
					require(f.length >= 7 && f[1].equals(stage.name()) && f[2].equals(Integer.toString(attempted))
						&& f[3].equals(request.member().driver()) && f[4].equals(request.member().fixture())
						&& f[5].equals(Long.toString(seed)) && seeds.add(seed) && attemptedFixtures.add(f[4]), "unchanged reserved fixture and seed");
					if (plan.joint() && f.length == 18 || !plan.joint() && f.length == 15)
					{
						final var hit = readHit(f);
						sample.add(new Observation(hit, plan.joint() ? readCritical(f, hit.landed()) : null), request.condition());
					}
					else if (f.length == 7 && f[6].equals(Gate.NATIVE_FRAME_DIVERGED.name())) { gate = Gate.NATIVE_FRAME_DIVERGED; }
					else if (f.length == 8 && preLaunchRefusal(plan, f[6]) && f[7].equals("PRE_LAUNCH_REFUSAL")) { /* consumes only an attempt */ }
					else if (f.length == 8 && !preLaunchRefusal(plan, f[6]) && f[7].equals("NO_APPLICABLE_FRAME")) { gate = Gate.MISSING_NATIVE_FRAME; }
					else { throw new IOException("ACADEMY_072_HIT_NATIVE_FRAME"); }
					line = in.readLine();
				}
				require(gate != Gate.MATCHED_RESERVED_SAMPLE || sample.complete(wantsCritical)
					|| attempted == plan.attempts() || plan.stopImpossible() && sample.impossible(plan.attempts() - attempted, wantsCritical)
					|| sample.next(available, plan.stratified()) == null, "complete native phase boundary");
				final var measurement = sample.measure(plan, attempted, gate, false);
				numericConflict |= sample.numericConflict(attempted);
				require(measurement.line(stage).equals(line), "independently recomputed phase result");
				if (plan.joint())
				{
					final var critical = sample.measure(plan, attempted, gate, true);
					require(("critical_" + critical.line(stage)).equals(in.readLine()), "independently recomputed conditional critical phase");
					if (wantsCritical && critical.gate() == Gate.MATCHED_RESERVED_SAMPLE) { criticalPhasesPassed++; }
				}
				gate = measurement.gate();
				if (gate != Gate.MATCHED_RESERVED_SAMPLE) { break; }
				phasesPassed++;
			}
			require(("result\t" + gate).equals(in.readLine())
				&& (!plan.joint() || ("criticalPhasesPassed\t" + criticalPhasesPassed).equals(in.readLine()))
				&& "verifiedRows\t0".equals(in.readLine())
				&& "qualifiedDriverClosures\t0".equals(in.readLine()) && in.readLine() == null, "result and native-only provenance");
			return new Evidence(unit, pin, gate, seeds.size(), phasesPassed, criticalPhasesPassed, Set.copyOf(attemptedFixtures),
				Set.copyOf(seeds), numericConflict);
		}
	}

	private static Measurement measure(List<? extends Roll> rolls, int attempts, int sample, Gate observed)
	{
		final long landed = rolls.stream().filter(Roll::succeeded).count();
		final double predicted = rolls.stream().mapToDouble(Roll::probability).average().orElse(0d);
		final double empirical = rolls.isEmpty() ? 0d : landed / (double) rolls.size();
		final double lower = bound(empirical, rolls.size(), 0d), upper = bound(empirical, rolls.size(), 1d);
		Gate gate = observed;
		if (gate == Gate.MATCHED_RESERVED_SAMPLE)
		{
			if (rolls.size() < sample) { gate = Gate.INSUFFICIENT_NATIVE_SAMPLE; }
			else if (lower < predicted - MARGIN || upper > predicted + MARGIN) { gate = Gate.CALIBRATION_OUTSIDE_MARGIN; }
		}
		return new Measurement(attempts, rolls.size(), landed, predicted, lower, upper, gate);
	}

	static Gate independentRollGate(List<? extends Roll> rolls)
	{
		return measure(rolls, rolls.size(), MINIMUM_SAMPLE, Gate.MATCHED_RESERVED_SAMPLE).gate();
	}

	/** Smallest whole panel with attainable bounds and the requested power at a balanced stock roll. */
	static int poweredRollPanel(double power)
	{
		for (int n = MINIMUM_SAMPLE; n <= 4 * MINIMUM_SAMPLE; n += MINIMUM_SAMPLE)
		{
			double covered = 0;
			for (int successes = 0; successes <= n; successes++)
			{
				final double observed = successes / (double) n;
				final double first = bound(observed, n, 1d) - MARGIN;
				final double last = bound(observed, n, 0d) + MARGIN;
				if (first <= covered && first <= last) { covered = Math.max(covered, last); }
			}
			if (covered >= 1d && balancedRollPower(n) >= power) { return n; }
		}
		throw new IllegalStateException("ACADEMY_STOCK_ROLL_NO_ATTAINABLE_PANEL");
	}

	static double balancedRollPower(int n)
	{
		double probability = Math.scalb(1d, -n), accepted = 0;
		for (int successes = 0; successes <= n; successes++)
		{
			final double observed = successes / (double) n;
			if (bound(observed, n, 0d) >= .5 - MARGIN && bound(observed, n, 1d) <= .5 + MARGIN)
			{
				accepted += probability;
			}
			probability *= (n - successes) / (successes + 1d);
		}
		return accepted;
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

	private static boolean preLaunchRefusal(SealedPlan plan, String outcome)
	{
		// applyStatusProgram and target/context admission in AcademyScenario066 precede the observed launch.
		return outcome.startsWith("UNSUPPORTED_EXACT_STATUS_") || outcome.equals("UNSUPPORTED_NATIVE_LOS")
			|| outcome.equals("UNSUPPORTED_PRIMITIVE_CONTEXT_UNAVAILABLE") || outcome.equals("UNSUPPORTED_NATIVE_ATTACK_TARGET")
			// The stock item condition is checked while preparing the owner, before dispatch exists.
			|| plan.joint() && outcome.equals("UNSUPPORTED_EXACT_STOCK_GEAR_CONDITION");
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
		return observe(branch, result.metrics(), openingHit(objective, result), null, false).hit();
	}

	static Double openingHit(Objective objective, AcademyCampaign.Result result)
	{
		return openingTrial(objective, result, AcademyHitFamilyFit072.COMPONENT);
	}

	static Double openingCritical(Objective objective, AcademyCampaign.Result result)
	{
		return openingTrial(objective, result, AcademyHitFamilyFit072.CRITICAL);
	}

	static Critical critical(Branch branch, Objective objective, AcademyCampaign.Result result) throws IOException
	{
		return observe(branch, result.metrics(), openingHit(objective, result), openingCritical(objective, result), true).critical();
	}

	private static Double openingTrial(Objective objective, AcademyCampaign.Result result, String component)
	{
		if (result.opening() == null || result.opening().skillId() != 0 || !result.outcome().equals("MEASURED")
			|| !result.metrics().containsKey("basicAuditVersion")) { return null; }
		final var values = AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream()
			.filter(entry -> entry.getKey().endsWith("!" + component)).toList();
		return values.size() == 1 ? values.getFirst().getValue() : null;
	}

	private static Observation observe(Branch branch, Map<String, Double> metrics, Double openingHit, Double openingCritical, boolean joint) throws IOException
	{
		final var trace = AcademyBasicAudit072.read(metrics);
		require(trace.parts().size() == branch.rolls && trace.parts().stream().allMatch(AcademyBasicAudit072::stockConditionMatches),
			"native branch and conditions");
		final var part = trace.parts().getFirst();
		require(openingHit != null && openingHit == (part.hit() ? 1d : 0d), "actual owner hit trial agrees with captured roll");
		final var hit = new Hit(part.hitThreshold(), part.hitRoll(), part.accuracy(), part.evasion(), part.height(), part.night(),
			part.side().name(), part.hit());
		if (!joint) { return new Observation(hit, null); }
		require(part.order() == 1, "first launch part supplied the native component");
		if (!part.hit())
		{
			require(openingCritical == null, "no critical observation on a miss");
			return new Observation(hit, null);
		}
		final var critical = new Critical(part.criticalSuccesses(), part.criticalRoll());
		require(openingCritical != null && openingCritical == (critical.succeeded() ? 1d : 0d),
			"actual owner critical trial agrees with conditional stock roll");
		return new Observation(hit, critical);
	}

	private static Critical readCritical(String[] nativeRow, boolean hit) throws IOException
	{
		if (!hit)
		{
			require(nativeRow[15].equals("-") && nativeRow[16].equals("-") && nativeRow[17].equals("-"), "miss carries no critical trial");
			return null;
		}
		final var critical = new Critical(Integer.parseInt(nativeRow[15]), Integer.parseInt(nativeRow[16]));
		require(critical.threshold() >= 0 && critical.threshold() <= 1000 && critical.roll() >= 0 && critical.roll() < 1000
			&& Boolean.toString(critical.succeeded()).equals(nativeRow[17]), "conditional native critical roll");
		return critical;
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
