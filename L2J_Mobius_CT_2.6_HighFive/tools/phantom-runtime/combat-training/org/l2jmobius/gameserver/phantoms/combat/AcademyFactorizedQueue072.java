package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Evidence;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.SealedPlan;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;

/** Compiles the executable family reservations and exact residual against one immutable course boundary. */
public final class AcademyFactorizedQueue072
{
	private static final String SCHEMA = "ACADEMY_FACTORIZED_QUEUE/1";
	private static final String ORIGINAL = "drivers.tsv.gz";
	private static final String BASE = "work-by-driver.tsv.gz";
	private static final String DRIVERS = "driver-agenda.tsv.gz";
	private static final String NATIVE = "native-family-agenda.tsv";
	private static final String LAW_CANDIDATES = "roll-law-candidates.tsv";
	private static final String EXACT = "EXACT_NATIVE_DISCOVERY";
	private static final String KEEP = "KEEP_ORIGINAL";
	private static final String DISCOVERY = "NATIVE_DISCOVER_AND_QUALIFY";
	private static final String[] NATIVE_COLUMNS = { "plan", "scope", "members", "eligiblePerStage", "attemptsPerStage", "fit", "qual", "blind", "nativeTrainer" };
	private static final String[] LAW_COLUMNS = { "sourcePlan", "law", "members", "separateAttemptCap", "jointAttemptCap", "conditions", "state" };
	private static final String UNTESTED_LAW = "REQUIRES_INDEPENDENT_PHASES";
	private record Original(String fixture, String obligation) { }
	private record RollUnit(SealedPlan plan, String scope) { }
	private record PotentialLaws(int replacedUnits, int groups, int originalAttempts, int candidateAttempts) { }
	private record LawCandidate(SealedPlan source, String law, int members, int separate, int joint, String conditions)
	{
		int savings() { return separate - joint; }
		double savingsPerAttempt() { return savings() / (double) joint; }
		boolean kernel() { return law.equals(AcademyRollLawPlan072.KERNEL_QUALIFICATION); }
	}
	private record LawGroup(List<RollUnit> units, boolean kernel) { }
	private record ComparisonBudget(long exact, long representatives, long rate, long utilization, long capacity) { }
	static final String KERNEL_ROLL_ROUTE = "CALIBRATED_STOCK_KERNEL";
	static final String NATIVE_FRAME_KERNEL_ROUTE = "CALIBRATED_KERNEL_ON_NATIVE_FRAME";
	static final String NATIVE_FRAME_REQUIRED = "KEEP_NATIVE_ADMISSION";
	static final String NATIVE_FRAME_SCOPE = "stockKernelNativeAdmissionScope";
	private enum RollRoute
	{
		PENDING_JOINT, CALIBRATED_JOINT, CALIBRATED_STOCK_KERNEL, CALIBRATED_KERNEL_ON_NATIVE_FRAME,
		JOINT_HIT_ONLY, KEEP_HIT_PROOF, NATIVE_FALLBACK;

		boolean kernel() { return this == CALIBRATED_STOCK_KERNEL || this == CALIBRATED_KERNEL_ON_NATIVE_FRAME; }
	}

	public static void main(String[] args)
	{
		int exit = 1;
		final boolean reservation = args.length == 5 && args[0].equals("--reserve");
		final boolean lawReservation = (args.length == 9 || args.length == 10) && args[0].equals("--reserve-law");
		final boolean panel = args.length == 11 && args[0].equals("--reserve-wide-panel");
		final boolean wide = panel || args.length == 10 && (args[0].equals("--reserve-wide-law") || args[0].equals("--price-wide-laws"));
		final boolean fresh = wide || args.length == 10 && (args[0].equals("--reserve-fresh-law") || args[0].equals("--price-fresh-laws"));
		final boolean lawPricing = args.length == 10 && (args[0].equals("--price-laws") || args[0].equals("--price-fresh-laws")
			|| args[0].equals("--price-wide-laws"));
		final boolean completePassive = args.length > 0 && args[0].equals("--complete-passive");
		try
		{
			require(Boolean.getBoolean("phantom.academy.standalone"), "standalone queue");
			DatabaseFactory.disableForProcess();
			if (reservation) { reserve(args); }
			else if (lawReservation || lawPricing || fresh) { reserveLaw(args, lawPricing, fresh, wide, panel); }
			else if (completePassive) { AcademyPassiveDiscovery072.compile(args); }
			else { compile(args); }
			exit = 0;
		}
		catch (Exception | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			if (!completePassive && !reservation && (!lawReservation || args.length == 10)) { ThreadPool.shutdown(); }
			System.exit(exit);
		}
	}

	private static void compile(String[] args) throws Exception
	{
		require(args.length >= 16 && args[1].matches("[a-z][a-z0-9-]{0,39}"),
			"<run> <output> <programme> <catalogue> <SHA> <passive work> <SHA> <proc work> <SHA> "
			+ "<comparison work> <SHA> <plain joint plan> <SHA> <prepared joint plan> <SHA> <geo> "
			+ "[<plan SHA> <joint result> <SHA> | --law <law plan> <SHA> <joint law result> <SHA> "
			+ "| --first-roll-kernel <controls> <SHA> <proof> <SHA> <launch> <SHA> "
			+ "| --kernel-after-native-admission "
			+ "| --passive-paperdoll <work> <SHA> | --passive-program <work> <SHA> | --passive-prepared-program <work> <SHA>"
			+ " | --primary-frame <work> <SHA>]...");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), output = root.resolve(args[1]);
		final Path game = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[15]));
		require(game.startsWith(root) && !root.equals(game) && geo.startsWith(root) && !root.equals(geo), "owned game and geodata");
		final String engine = AcademyKnowledge.enginePin(), stock = AcademyKnowledge.stockPin(game, true);
		final String environment = String.join("\t", engine, stock, AcademyOrdinaryGeometry.fingerprint(geo));
		final Path catalogue = Path.of(args[3]), base = Path.of(args[5]), proc = Path.of(args[7]), budget = Path.of(args[9]);
		final var cat = manifest(catalogue, args[4], "ACADEMY_FACTORIZED_PLAN/25");
		final var inherited = manifest(base, args[6], "ACADEMY_PASSIVE_FAMILY_WORK/3");
		final var received = manifest(proc, args[8], "ACADEMY_RECEIVED_PROC_WORK/1");
		final var comparisons = manifest(budget, args[10], "ACADEMY_CURRICULUM_WORK/1");
		final var workload = Files.readAllLines(table(catalogue, cat, "workload.tsv"));
		final var baseTable = table(base, inherited, BASE);
		final String index = field(inherited, "index"), accepted = field(inherited, "actuallyClosedAtAcceptedBoundary");
		final var reserved = Files.readAllLines(table(proc, received, "reserved.tsv")).getFirst();
		require(received.contains("inheritedCompleteMap\t" + args[6] + "\t" + digest(baseTable))
			&& reserved.startsWith(String.join("\t", received.getFirst(), index, args[4], args[6], environment) + "\t")
			&& field(received, "verifiedRows").equals("0") && field(received, "qualificationAndBlindCredit").equals("0")
			&& field(comparisons, "index").equals(index) && field(comparisons, "catalogue").equals(args[4])
			&& field(comparisons, "actuallyClosedAtAcceptedBoundary").equals(accepted)
			&& field(comparisons, "sharedStockHitEngineStockGeo").equals(environment)
			&& field(workload, "acceptedIndexSha256").equals(index),
			"one stock, catalogue and index through all sources");
		final var acceptedDrivers = AcademyProgram070.acceptedDriversAt(Path.of(args[2]), index);
		final var measured = acceptedDrivers.measured();
		final var closed = new HashSet<>(acceptedDrivers.closed());
		require(closed.size() == Integer.parseInt(accepted), "same accepted closure count");
		final var plain = AcademyBasicCalibration072.readPlan(Path.of(args[11]), args[12]);
		final var prepared = AcademyBasicCalibration072.readPlan(Path.of(args[13]), args[14]);
		require(plain.joint() && prepared.joint() && !plain.prepared() && prepared.prepared(), "joint family sources");
		for (var plan : List.of(plain, prepared))
		{
			require(plan.index().equals(index) && field(plan.fields(), "nativeEnvironment").equals(environment), "same roll-law environment");
		}
		AcademyCampaign.loadCatalogueStock(game, true);
		final var plans = Map.of(plain.pin(), plain, prepared.pin(), prepared);
		final var evidence = new HashMap<RollUnit, Evidence>();
		final var laws = new ArrayList<SealedPlan>();
		final Map<String, AcademyPassivePaperdoll072.Opening> passiveOpenings = new HashMap<>();
		final var passivePins = new EnumMap<AcademyPassivePaperdoll072.Mode, String>(AcademyPassivePaperdoll072.Mode.class);
		final Map<String, String> primaryOpenings = new HashMap<>();
		String primaryPin = "-";
		AcademyFirstRollKernel072.Qualified kernel = null;
		boolean kernelAfterAdmission = false;
		for (int i = 16; i < args.length;)
		{
			if (args[i].equals("--kernel-after-native-admission"))
			{
				require(!kernelAfterAdmission, "one native admission policy");
				kernelAfterAdmission = true;
				i++;
				continue;
			}
			if (args[i].equals("--first-roll-kernel"))
			{
				require(i + 6 < args.length && kernel == null, "one pinned first-roll kernel");
				kernel = AcademyFirstRollKernel072.read(Path.of(args[i + 1]), args[i + 2], Path.of(args[i + 3]), args[i + 4],
					Path.of(args[i + 5]), args[i + 6], index, environment);
				i += 7;
				continue;
			}
			if (args[i].equals("--primary-frame"))
			{
				require(i + 2 < args.length && primaryPin.equals("-"), "one complete primary frame attachment");
				primaryPin = args[i + 2];
				primaryOpenings.putAll(AcademyPrimaryAttackWork072.read(Path.of(args[i + 1]), primaryPin, index, args[4], environment));
				i += 3;
				continue;
			}
			final var passiveMode = switch (args[i])
			{
				case "--passive-paperdoll" -> AcademyPassivePaperdoll072.Mode.EQUIPMENT;
				case "--passive-program" -> AcademyPassivePaperdoll072.Mode.PROGRAM;
				case "--passive-prepared-program" -> AcademyPassivePaperdoll072.Mode.PREPARED;
				default -> null;
			};
			if (passiveMode != null)
			{
				require(i + 2 < args.length, "complete passive attachment");
				final String pin = args[i + 2];
				require(passivePins.putIfAbsent(passiveMode, pin) == null, "one attachment for each passive scope");
				final var openings = AcademyPassivePaperdoll072.read(Path.of(args[i + 1]), pin, index, args[4], environment, passiveMode);
				for (var entry : openings.entrySet())
				{ require(passiveOpenings.putIfAbsent(entry.getKey(), entry.getValue()) == null, "disjoint passive proofs"); }
				i += 3;
				continue;
			}
			final SealedPlan plan;
			if (args[i].equals("--law"))
			{
				require(i + 4 < args.length, "complete joint law proof");
				plan = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[i + 1])), args[i + 2]);
				require(!plan.conditions().isEmpty() && plan.index().equals(index)
					&& field(plan.fields(), "nativeEnvironment").equals(environment)
					&& field(plan.fields(), "inheritedHitPlanSha").equals((plan.prepared() ? prepared : plain).pin()),
					"law applies to listed source conditions at the same boundary");
				laws.add(plan);
				i += 3;
			}
			else
			{
				require(i + 2 < args.length, "complete joint proof");
				plan = plans.get(args[i++]);
				require(plan != null, "known proof source plan");
			}
			final var result = AcademyBasicCalibration072.readEvidence(plan, Path.of(args[i]), args[i + 1]);
			require(plan.conditions().isEmpty() || result.unit().equals(plan.law()), "exact shared law proof scope");
			require(evidence.putIfAbsent(new RollUnit(plan, result.unit()), result) == null, "one native result per reserved unit");
			i += 2;
		}
		require(!kernelAfterAdmission || kernel != null, "native admission policy requires an independently qualified kernel");

		final var original = originals(table(catalogue, cat, ORIGINAL));
		final var holdouts = new HashSet<String>();
		try (var in = reader(table(catalogue, cat, "holdout-references.tsv")))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2 && original.containsKey(f[0]) && holdouts.add(f[0])
					&& AcademySemantic071.obligation(f[0]).holdout().equals(f[1]), "unchanged independent fixture");
			}
		}
		require(holdouts.size() == AcademyProgram070.HOLDOUT_COUNT && original.keySet().containsAll(measured), "complete accepted course scope");
		final var procWork = procWork(table(proc, received, "received-proc-by-driver.tsv"), original);
		final var previouslyObserved = passiveOpenings.isEmpty() && primaryOpenings.isEmpty()
			? Set.<String>of() : AcademyProgram070.observedDriversAt(Path.of(args[2]), index);
		final int primaryCount = primaryOpenings.size(), attachedOpenings = passiveOpenings.size() + primaryCount;
		final var openingsByWork = passiveOpenings.values().stream().collect(java.util.stream.Collectors.groupingBy(
			AcademyPassivePaperdoll072.Opening::work, java.util.stream.Collectors.counting()));
		final var members = new HashMap<String, RollUnit>();
		final var retainedLaws = new HashMap<RollUnit, RollUnit>();
		final var supersededFailures = new HashMap<String, RollUnit>();
		loadRolls(plain, original, members);
		loadRolls(prepared, original, members);
		laws.sort(Comparator.comparing(law -> law.law().equals(AcademyRollLawPlan072.KERNEL_QUALIFICATION)));
		for (var law : laws)
		{ applyLaw(law, law.prepared() ? prepared : plain, original, members, retainedLaws, supersededFailures, evidence); }
		final int supersededFailedMembers = supersededFailures.size();
		final var remainingCritical = new HashSet<RollUnit>();
		final var rejectedLawUnits = new HashSet<RollUnit>();
		final var nativeAdmissionUnits = new HashSet<RollUnit>();
		final var openRollUnits = new HashSet<RollUnit>();
		final var routes = new HashMap<RollUnit, RollRoute>();
		final var memberCounts = new HashMap<RollUnit, Integer>();
		final var phases = new EnumMap<Product, Integer>(Product.class);
		final var keeps = new TreeMap<String, Integer>();
		final var unresolved = new TreeMap<String, Map<String, Integer>>();
		int exact = 0, continued = 0, exactAlreadyClosed = 0, total = 0, readHoldouts = 0, sharedHitOnlyMembers = 0, rejectedLawMembers = 0;
		Files.createDirectory(output);
		try (var in = reader(baseTable); var out = compressed(output.resolve(DRIVERS)))
		{
			final String columns = in.readLine();
			require(columns != null && columns.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\tfamily\tnextWork\t")
				&& columns.endsWith("\tpassiveAcquisitionSuccessPerStart"), "pinned primary work columns");
			row(out, "driver", "fixture", "originalRequirement", "independentBlind", "openingWork", "acceptedNativeMeasurement",
				"originalModelFamily", "originalNumericScope", "originalNumericEvidence", "originalNativeResidual",
				"rankAcquisitionWork", "combatAfterRank", "previousHitWork", "previousPreparedWork",
				"jointUnit", "jointPlan", "jointRoute", "jointEvidence", "stockPassiveWork", "passiveFamily", "passiveStockInput",
				"conditionalProcWork", "sharedHitOnlyPlan", "sharedHitOnlyEvidence", "remainingRollWork",
				"rejectedRollLawPlan", "rejectedRollLawEvidence", "rejectedRollLawGate");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				final Original expected = original.remove(f[0]);
				require(f.length == 25 && expected != null && expected.fixture().equals(f[1]) && expected.obligation().equals(f[2]),
					"same original driver, fixture and native obligation");
				total++;
				final boolean blind = holdouts.remove(f[0]);
				require(f[3].equals(Boolean.toString(blind)), "same independent BLIND");
				if (blind) { readHoldouts++; }
				final boolean alreadyClosed = closed.remove(f[0]);
				final RollUnit unit = members.remove(f[0]);
				final var proof = unit == null ? null : evidence.get(unit);
				final RollUnit retained = retainedLaws.get(unit);
				final var retainedProof = evidence.get(retained);
				final boolean hitOnly = retainedProof != null && retainedProof.gate() == Gate.MATCHED_RESERVED_SAMPLE;
				final boolean rejectedLaw = retainedProof != null && !hitOnly;
				final RollUnit displaced = supersededFailures.remove(f[0]);
				final RollUnit historical = rejectedLaw ? retained : displaced;
				final var historicalProof = evidence.get(historical);
				RollRoute route = null;
				if (unit != null)
				{
					require(!blind && f[2].equals(DISCOVERY) && f[6].equals(AcademyBasicCalibration072.HIT), "unchanged joint roll member");
					if (!alreadyClosed) { openRollUnits.add(unit); }
					route = route(f, unit, proof);
					if (route == RollRoute.PENDING_JOINT && kernel != null && kernel.supports(unit.scope()))
					{
						if (retained == null) { route = RollRoute.CALIBRATED_STOCK_KERNEL; }
						else if (kernelAfterAdmission && retainedProof.admitsKernelOnNativeFrame())
						{
							route = RollRoute.CALIBRATED_KERNEL_ON_NATIVE_FRAME;
							nativeAdmissionUnits.add(unit);
						}
					}
					if (retained != null)
					{
						require(route == RollRoute.PENDING_JOINT || route == RollRoute.CALIBRATED_KERNEL_ON_NATIVE_FRAME,
							"unproved roll work stays in the original queue or depends on a newly audited native frame");
						if (route == RollRoute.PENDING_JOINT)
						{
							if (hitOnly) { remainingCritical.add(unit); sharedHitOnlyMembers++; }
							else { rejectedLawUnits.add(unit); rejectedLawMembers++; }
						}
					}
					final RollRoute prior = routes.putIfAbsent(unit, route);
					require(prior == null || prior == route, "unambiguous state for a whole family");
					memberCounts.merge(unit, 1, Integer::sum);
				}
				final String procRule = procWork.remove(f[0]);
				final var passiveOpening = passiveOpenings.remove(f[0]);
				final String primary = primaryOpenings.remove(f[0]);
				final boolean observed = measured.contains(f[0]);
				final String planned;
				if (!f[2].equals(DISCOVERY))
				{
					require(procRule == null && unit == null && primary == null && f[5].equals("NATIVE_STAGE_CYCLE"), "original independent comparison work");
					phases.merge(Product.valueOf(f[2].substring("NATIVE_".length())), 1, Integer::sum);
					planned = "NATIVE_STAGE_CYCLE";
				}
				else if (primary != null)
				{
					require(!alreadyClosed && !blind && !observed && !previouslyObserved.contains(f[0]) && procRule == null && unit == null
						&& passiveOpening == null && f[5].equals(EXACT) && f[18].equals(KEEP)
						&& f[1].equals(primary) && f[13].equals("-") && f[14].equals(KEEP), "replace only an untouched stock primary opening");
					planned = AcademyPrimaryAttackWork072.WORK;
				}
				else if (procRule != null && procRule.equals("STOCK_EXACT_TYPE_EXCLUDED"))
				{
					require(!blind && !observed && f[5].equals(EXACT) && f[18].equals(KEEP), "only unmeasured exact proc start replaced");
					planned = "STOCK_EXACT_TYPE_EXCLUDED";
				}
				else if (passiveOpening != null)
				{
					require(!alreadyClosed && !blind && !observed && !previouslyObserved.contains(f[0])
						&& procRule == null && unit == null && f[5].equals(EXACT) && f[18].equals(KEEP)
						&& f[1].equals(passiveOpening.fixture()), "replace only an untouched exact passive opening");
					if (passiveOpening.work().equals(AcademyPassivePaperdoll072.PREPARED_PROGRAM_WORK))
					{
						require(f[13].equals("STOCK_DISTRIBUTION") && f[14].equals(AcademyEnchantWork072.CONDITIONED),
							"preserve acquisition and conditioned combat as different obligations");
					}
					planned = passiveOpening.work();
				}
				else if (!f[18].equals(KEEP))
				{
					require(!blind && !observed && f[18].startsWith("MODEL_ON_"), "passive model retains original provenance");
					planned = f[18];
				}
				else if (f[5].equals(EXACT))
				{
					if (alreadyClosed) { exactAlreadyClosed++; planned = EXACT; }
					else if (observed) { continued++; planned = "CONTINUE_ACCEPTED_NATIVE_HISTORY"; }
					else { exact++; planned = EXACT; }
				}
				else { planned = f[5]; }
				final String opening = alreadyClosed ? "ACCEPTED_DRIVER_CLOSED" : planned;
				if (!alreadyClosed && f[2].equals(DISCOVERY))
				{ unresolved.computeIfAbsent(opening, unused -> new TreeMap<>()).merge(f[7], 1, Integer::sum); }
				keeps.merge(opening, 1, Integer::sum);
				row(out, f[0], f[1], f[2], f[3], opening, observed, f[4], f[6], f[8], f[7], f[13], f[14], f[10], f[16],
					unit == null ? "-" : unit.scope(), unit == null ? "-" : unit.plan().pin(), route == null ? "-" : route,
					route != null && route.kernel() ? kernel.result() : proof == null ? "-" : proof.pin(),
					passiveOpening == null ? f[18] : passiveOpening.work(),
					passiveOpening == null ? f[19] : passiveOpening.family(), passiveOpening == null ? f[20] : passiveOpening.paperdoll(), procRule == null ? "-" : procRule,
					hitOnly ? retained.plan().pin() : "-", hitOnly ? retainedProof.pin() : "-",
					route == RollRoute.CALIBRATED_KERNEL_ON_NATIVE_FRAME ? NATIVE_FRAME_REQUIRED
						: hitOnly ? "KEEP_ORIGINAL_CRITICAL_RESERVATION" : rejectedLaw ? "KEEP_ORIGINAL_JOINT_RESERVATION" : "-",
					historical == null ? "-" : historical.plan().pin(), historicalProof == null ? "-" : historicalProof.pin(),
					historicalProof == null ? "-" : historicalProof.gate());
			}
		}
		require(original.isEmpty() && holdouts.isEmpty() && members.isEmpty() && procWork.isEmpty() && closed.isEmpty() && passiveOpenings.isEmpty()
			&& primaryOpenings.isEmpty() && supersededFailures.isEmpty()
			&& total == AcademyProgram070.DRIVER_COUNT && readHoldouts == AcademyProgram070.HOLDOUT_COUNT
			&& routes.keySet().containsAll(retainedLaws.keySet())
			&& evidence.keySet().stream().allMatch(u -> routes.containsKey(u) || !u.plan().conditions().isEmpty())
			&& field(received, "exactNativeDiscoveryAfterConditionalOnPreparedInputs")
				.equals(Integer.toString(exact + continued + exactAlreadyClosed + attachedOpenings)),
			"complete original work, independent holdouts and unresolved first requests");
		final var currentComparisons = comparisonBudget(comparisons, workload, phases);
		final var pending = openRollUnits.stream().filter(unit -> routes.get(unit) == RollRoute.PENDING_JOINT)
			.sorted(Comparator.<RollUnit>comparingInt(memberCounts::get).reversed().thenComparing(RollUnit::scope)).toList();
		int reservedJobs = 0, eligibleJobs = 0;
		try (var out = writer(output.resolve(NATIVE)))
		{
			row(out, (Object[]) NATIVE_COLUMNS);
			for (var unit : pending)
			{
				final var plan = unit.plan();
				AcademyBasicCalibration072.requireReservations(plan, unit.scope());
				reservedJobs += plan.attempts() * Stage.values().length;
				eligibleJobs += plan.sample() * Stage.values().length;
				row(out, plan.pin(), unit.scope(), memberCounts.get(unit), plan.sample(), plan.attempts(),
					plan.attempts(), plan.attempts(), plan.attempts(), field(plan.fields(), "calibrationTrainer"));
			}
		}
		final var potential = writeLawCandidates(output.resolve(LAW_CANDIDATES),
			pending.stream().filter(u -> !retainedLaws.containsKey(u)).toList(), memberCounts);
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "catalogue", args[4]);
			row(out, "primaryWork", args[6]);
			row(out, "procWork", args[8]);
			row(out, "comparisonWork", args[10]);
			row(out, "plainRollPlan", plain.pin());
			row(out, "preparedRollPlan", prepared.pin());
			if (kernel != null)
			{
				row(out, "stockFirstRollKernel", kernel.plan(), kernel.result(), kernel.launch());
				final var replaced = openRollUnits.stream().filter(u -> routes.get(u) == RollRoute.CALIBRATED_STOCK_KERNEL).toList();
				row(out, "stockKernelSeparateNativeUnitsReplaced", replaced.size());
				row(out, "stockKernelSeparateEligibleObservationsReplaced", replaced.stream().mapToInt(u -> u.plan().sample()).sum() * Stage.values().length);
				row(out, "stockKernelSeparateNativeAttemptCapReplaced", replaced.stream().mapToInt(u -> u.plan().attempts()).sum() * Stage.values().length);
			}
			if (kernelAfterAdmission)
			{
				final var replaced = nativeAdmissionUnits.stream().filter(openRollUnits::contains).toList();
				row(out, "stockKernelAfterNativeAdmission", "REQUIRE_AUDITED_FRAME");
				row(out, "stockKernelAfterNativeAdmissionEligibleObservationsReplaced",
					replaced.stream().mapToInt(u -> u.plan().sample()).sum() * Stage.values().length);
				row(out, "stockKernelAfterNativeAdmissionAttemptCapReplaced",
					replaced.stream().mapToInt(u -> u.plan().attempts()).sum() * Stage.values().length);
				for (var unit : nativeAdmissionUnits.stream().sorted(Comparator.comparing(RollUnit::scope)).toList())
				{
					final var history = retainedLaws.get(unit);
					final var result = evidence.get(history);
					row(out, NATIVE_FRAME_SCOPE, unit.plan().pin(), unit.scope(), history.plan().pin(), result.pin(), result.gate());
				}
			}
			for (var law : laws)
			{
				final var result = evidence.get(new RollUnit(law, law.law()));
				row(out, "sharedRollLaw", law.pin(), law.law(), law.conditions().size(), field(law.fields(), "lawMembers"),
					result.pin(), result.criticalCalibrated() ? "HIT_AND_CRITICAL_NUMERIC"
						: result.gate() == Gate.MATCHED_RESERVED_SAMPLE ? "HIT_NUMERIC_KEEP_CRITICAL_RESERVATIONS" : result.gate());
			}
			for (var e : evidence.entrySet().stream().sorted(Comparator.comparing(x -> x.getKey().scope())).toList())
			{
				row(out, "jointEvidence", e.getKey().plan().pin(), e.getKey().scope(), e.getValue().pin(),
					routes.getOrDefault(e.getKey(), e.getValue().gate() == Gate.MATCHED_RESERVED_SAMPLE
						? RollRoute.JOINT_HIT_ONLY : RollRoute.NATIVE_FALLBACK));
			}
			row(out, "drivers", total);
			row(out, "independentBlind", readHoldouts);
			row(out, "acceptedDriverClosures", accepted);
			row(out, "unresolvedOriginalDrivers", total - acceptedDrivers.closed().size());
			row(out, "acceptedMeasuredDrivers", measured.size());
			row(out, "exactDiscoveryFirstNativeAttempts", exact);
			row(out, "exactDiscoveryContinuingExistingMeasurement", continued);
			row(out, "acceptedClosuresInInheritedExactDiscoveryBudget", exactAlreadyClosed);
			for (var attachment : passivePins.entrySet())
			{
				final String key = switch (attachment.getKey())
				{
					case EQUIPMENT -> "exactPassivePaperdollWork";
					case PROGRAM -> "stockPassiveCalculatorWork";
					case PREPARED -> "preparedPassiveCalculatorWork";
					case BOOK, INACTIVE, REMAINING -> throw new IOException("ACADEMY_FACTORIZED_QUEUE_UNSUPPORTED_PASSIVE_ATTACHMENT");
				};
				row(out, key, attachment.getValue(), openingsByWork.getOrDefault(attachment.getKey().work, 0L));
			}
			if (!primaryPin.equals("-")) { row(out, "primaryAttackFrameWork", primaryPin, primaryCount); }
			row(out, "modelOpeningsOnProvenInputs", keeps.entrySet().stream().filter(e -> e.getKey().startsWith("MODEL_ON_"))
				.mapToInt(Map.Entry::getValue).sum());
			row(out, "pendingJointFamilies", pending.size());
			for (RollRoute route : RollRoute.values())
			{
				if (route == RollRoute.CALIBRATED_STOCK_KERNEL && kernel == null) { continue; }
				if (route == RollRoute.CALIBRATED_KERNEL_ON_NATIVE_FRAME && !kernelAfterAdmission) { continue; }
				final int count = routes.entrySet().stream().filter(e -> e.getValue() == route).mapToInt(e -> memberCounts.get(e.getKey())).sum();
				row(out, "jointRouteMembers", route, count);
			}
			for (var opening : keeps.entrySet()) { row(out, "openingWork", opening.getKey(), opening.getValue()); }
			for (var opening : unresolved.entrySet())
			{
				for (var residual : opening.getValue().entrySet())
				{ row(out, "unresolvedDiscoveryByOriginalObligation", opening.getKey(), residual.getKey(), residual.getValue()); }
			}
			row(out, "jointEligibleNativeObservations", eligibleJobs);
			row(out, "jointNativeAttemptCap", reservedJobs);
			row(out, "sharedHitOnlyMembersKeepingCritical", sharedHitOnlyMembers);
			row(out, "sharedHitOnlyOriginalCriticalReservations", remainingCritical.size());
			row(out, "rejectedSharedRollLawMembersKeepingOriginal", rejectedLawMembers);
			row(out, "rejectedSharedRollLawOriginalReservations", rejectedLawUnits.size());
			if (supersededFailedMembers > 0) { row(out, "independentKernelMembersRetainingPriorFailureHistory", supersededFailedMembers); }
			row(out, "unprovedSharedRollLawReplacementUnits", potential.replacedUnits(), potential.groups());
			row(out, "unprovedSharedRollLawAttemptCaps", potential.originalAttempts(), potential.candidateAttempts(),
				reservedJobs - potential.originalAttempts() + potential.candidateAttempts());
			row(out, "fullExactComparisonScenarioJobs", currentComparisons.exact());
			row(out, "unprovedRepresentativeComparisonScenarioJobs", currentComparisons.representatives());
			row(out, "disjointScenarioWithoutOtherNativeResidualEligible", exact + eligibleJobs + currentComparisons.representatives());
			row(out, "disjointScenarioWithoutOtherNativeResidualAttemptCap", exact + reservedJobs + currentComparisons.representatives());
			row(out, "observedJobsPerHour", currentComparisons.rate());
			row(out, "assumedUtilizationPercent", currentComparisons.utilization());
			row(out, "capacity14Days", currentComparisons.capacity());
			row(out, "qualifiedFullCourseWork", "UNKNOWN");
			row(out, "qualifiedFullCourseEta", "UNAVAILABLE");
			for (String file : List.of(DRIVERS, NATIVE, LAW_CANDIDATES)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
	}

	private static PotentialLaws writeLawCandidates(Path file, List<RollUnit> pending, Map<RollUnit, Integer> members) throws IOException
	{
		final var candidates = lawCandidates(pending, members);
		int replaced = 0, before = 0, after = 0;
		try (var out = writer(file))
		{
			row(out, (Object[]) LAW_COLUMNS);
			for (var candidate : candidates)
			{
				row(out, candidate.source().pin(), candidate.law(), candidate.members(), candidate.separate(), candidate.joint(),
					candidate.conditions(), UNTESTED_LAW);
				replaced += candidate.separate() / candidate.joint();
				before += candidate.separate();
				after += candidate.joint();
			}
		}
		return new PotentialLaws(replaced, candidates.size(), before, after);
	}

	private static List<LawCandidate> lawCandidates(List<RollUnit> pending, Map<RollUnit, Integer> members) throws IOException
	{
		final var ordinary = pending.stream().filter(unit -> AcademyRollLawPlan072.candidate(unit.scope())).toList();
		final var byBranch = groupLaws(ordinary, false);
		final var byKernel = groupLaws(ordinary, true);
		final var groups = savedAttempts(byKernel) >= savedAttempts(byBranch) ? byKernel : byBranch;
		final var result = new ArrayList<LawCandidate>(groups.size());
		for (var group : groups)
		{
			final var units = group.units();
			final var plan = units.getFirst().plan();
			final var scopes = new java.util.TreeSet<>(units.stream().map(RollUnit::scope).toList());
			final String law = group.kernel() ? AcademyRollLawPlan072.law(scopes, AcademyRollLawPlan072.KERNEL_QUALIFICATION)
				: AcademyRollLawPlan072.law(scopes);
			final int cap = plan.attempts() * Stage.values().length;
			result.add(new LawCandidate(plan, law, units.stream().mapToInt(members::get).sum(), units.size() * cap, cap, String.join(",", scopes)));
		}
		return List.copyOf(result);
	}

	private static int savedAttempts(List<LawGroup> groups)
	{
		return groups.stream().mapToInt(group -> (group.units().size() - 1) * group.units().getFirst().plan().attempts() * Stage.values().length).sum();
	}

	private static List<LawGroup> groupLaws(List<RollUnit> pending, boolean kernelsFirst)
	{
		final var grouped = new ArrayList<LawGroup>();
		final var used = new HashSet<RollUnit>();
		if (kernelsFirst)
		{
			final var bySetup = new TreeMap<String, List<RollUnit>>();
			for (var unit : pending)
			{
				final String setup = unit.scope().split("/", 2)[1];
				bySetup.computeIfAbsent(unit.plan().pin() + "/" + setup, unused -> new ArrayList<>()).add(unit);
			}
			for (var setup : bySetup.values())
			{
				if (setup.size() < 2) { continue; }
				grouped.add(new LawGroup(List.copyOf(setup), true));
				used.addAll(setup);
			}
		}
		final var byBranch = new TreeMap<String, List<RollUnit>>();
		for (var unit : pending)
		{
			if (used.contains(unit)) { continue; }
			final String branch = unit.scope().split("/", 2)[0];
			byBranch.computeIfAbsent(unit.plan().pin() + "/" + branch, unused -> new ArrayList<>()).add(unit);
		}
		for (var branch : byBranch.values())
		{
			final int capacity = AcademyRollLawPlan072.maximumWidth(branch.getFirst().plan().sample());
			for (int offset = 0; offset + 1 < branch.size();)
			{
				final int remaining = branch.size() - offset;
				final int width = remaining == capacity + 1 ? capacity - 1 : Math.min(remaining, capacity);
				grouped.add(new LawGroup(List.copyOf(branch.subList(offset, offset + width)), false));
				offset += width;
			}
		}
		return grouped;
	}

	private static Map<String, Original> originals(Path table) throws IOException
	{
		final var result = new HashMap<String, Original>();
		try (var in = reader(table))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 14 && result.putIfAbsent(f[0], new Original(f[1], f[11])) == null, "unique original driver");
			}
		}
		return result;
	}

	private static Map<String, String> procWork(Path source, Map<String, Original> originals) throws IOException
	{
		final var result = new HashMap<String, String>();
		try (var in = reader(source))
		{
			header(in, "driver", "fixture", "openingWork", "attacker", "attackerLevel", "requiredType", "firstLevel", "lastLevel",
				"chanceGivenAllNativeGuards", "target", "child", "childRank", "paperdoll", "nativeResidual");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 14 && originals.containsKey(f[0]) && originals.get(f[0]).fixture().equals(f[1])
					&& (f[2].equals(KEEP) && f[13].equals("EVENT_ADMISSION_REALIZED_ROLL_AND_CHILD_OUTCOME")
						|| f[2].equals("STOCK_EXACT_TYPE_EXCLUDED") && f[3].equals("Monster") && f[5].equals("Playable")
						&& f[13].equals("NONE_FOR_FIXED_OPPONENT_TRIGGER")) && result.putIfAbsent(f[0], f[2]) == null,
					"unchanged conditional proc route");
			}
		}
		return result;
	}

	private static void loadRolls(SealedPlan plan, Map<String, Original> original, Map<String, RollUnit> members) throws IOException
	{
		final var units = new HashMap<String, RollUnit>();
		try (var in = reader(table(plan.path(), plan.fields(), AcademyBasicCalibration072.MEMBERS)))
		{
			header(in, "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 5 && f[4].equals(KEEP), "preserve other native work in original membership");
				if (!f[3].equals("PENDING_INDEPENDENT_PHASES")) { continue; }
				require(original.containsKey(f[1]) && original.get(f[1]).fixture().equals(f[2])
					&& members.putIfAbsent(f[1], units.computeIfAbsent(f[0], scope -> new RollUnit(plan, scope))) == null,
					"disjoint proof-family membership");
			}
		}
	}

	private static RollRoute route(String[] f, RollUnit unit, Evidence proof) throws IOException
	{
		final String incumbent = unit.plan().prepared() ? f[16] : f[10];
		if (proof != null)
		{
			require(incumbent.equals("PENDING_INDEPENDENT_PHASES"), "joint evidence cannot replace an accepted historic result");
			if (proof.criticalCalibrated()) { return RollRoute.CALIBRATED_JOINT; }
			return proof.gate() == AcademyBasicCalibration072.Gate.MATCHED_RESERVED_SAMPLE ? RollRoute.JOINT_HIT_ONLY : RollRoute.NATIVE_FALLBACK;
		}
		return switch (incumbent)
		{
			case "PENDING_INDEPENDENT_PHASES" -> RollRoute.PENDING_JOINT;
			case "FAMILY_CALIBRATED", "CONDITIONAL_LAUNCH_CALIBRATED" -> RollRoute.KEEP_HIT_PROOF;
			case "FAMILY_NEEDS_NATIVE_FALLBACK" -> RollRoute.NATIVE_FALLBACK;
			default -> throw new IOException("ACADEMY_FACTORIZED_QUEUE_ROLL_ROUTE " + incumbent);
		};
	}

	private static void applyLaw(SealedPlan law, SealedPlan source, Map<String, Original> original, Map<String, RollUnit> members,
		Map<RollUnit, RollUnit> retained, Map<String, RollUnit> supersededFailures, Map<RollUnit, Evidence> evidence) throws IOException
	{
		final var group = new HashMap<String, RollUnit>();
		loadRolls(law, original, group);
		final var replacement = new RollUnit(law, law.law());
		final int complete = (int) members.values().stream().filter(u -> u.plan().equals(source) && law.conditions().contains(u.scope())).count();
		require(complete == group.size() && complete == Integer.parseInt(field(law.fields(), "lawMembers")) && complete > 0,
			"whole disjoint source groups");
		final var proof = evidence.get(replacement);
		final boolean joint = proof.criticalCalibrated();
		final var displaced = new HashMap<RollUnit, RollUnit>();
		for (String scope : law.conditions())
		{
			final var previous = new RollUnit(source, scope);
			final var failed = retained.get(previous);
			if (failed == null) { continue; }
			final var rejected = evidence.get(failed);
			require(joint && law.law().equals(AcademyRollLawPlan072.KERNEL_QUALIFICATION)
				&& rejected.gate() == Gate.INSUFFICIENT_CONDITION_COVERAGE
				&& !law.conditions().containsAll(failed.plan().conditions())
				&& java.util.Collections.disjoint(proof.attemptedFixtures(), rejected.attemptedFixtures())
				&& java.util.Collections.disjoint(proof.seeds(), rejected.seeds()),
				"only a fully qualified independent kernel can resolve a narrower scope after admission shortage");
			displaced.put(previous, failed);
		}
		for (var entry : group.entrySet())
		{
			final String driver = entry.getKey();
			final var previous = new RollUnit(source, entry.getValue().scope());
			require(law.conditions().contains(previous.scope()) && !evidence.containsKey(previous)
				&& previous.equals(members.get(driver)), "only previously unproved intact source membership");
			final var failed = displaced.get(previous);
			if (failed != null)
			{ require(supersededFailures.putIfAbsent(driver, failed) == null, "one prior rejected proof on the replaced route"); }
			if (joint) { members.put(driver, replacement); }
		}
		displaced.keySet().forEach(retained::remove);
		if (!joint)
		{
			for (String scope : law.conditions()) { retained.put(new RollUnit(source, scope), replacement); }
		}
	}

	private static ComparisonBudget comparisonBudget(List<String> rows, List<String> workload, Map<Product, Integer> counts) throws IOException
	{
		final var checked = new HashSet<Product>();
		long exact = 0, representatives = 0;
		for (String line : rows)
		{
			if (!line.startsWith("stageBudget\t")) { continue; }
			final var f = line.split("\t", -1);
			final var product = Product.valueOf(f[1]);
			final int perStage = AcademyAdaptivePlanner.eligibleJobsPerStage(product);
			require(f.length == 12 && checked.add(product) && counts.getOrDefault(product, 0) == Integer.parseInt(f[2])
				&& perStage == Integer.parseInt(f[5]), "preserved independent comparison quotas");
			final long original = (long) counts.get(product) * perStage;
			final long assumed = ((long) Integer.parseInt(f[3]) + Integer.parseInt(f[4])) * perStage;
			for (int i = 6; i < 9; i++)
			{
				require(original == Long.parseLong(f[i]) && assumed == Long.parseLong(f[i + 3]), "consistent stage price");
			}
			exact += original * 3;
			representatives += assumed * 3;
		}
		require(checked.equals(counts.keySet()) && exact == Long.parseLong(field(rows, "fullExactComparisonCycleScenarioJobs")),
			"complete comparison denominator and original phases");
		representatives += Long.parseLong(field(rows, "unprovedAddedPvpComparisonJobsPerStage")) * 3;
		final long rate = Integer.parseInt(field(workload, "baselineJobsPerHour"));
		final long utilization = Integer.parseInt(field(workload, "illustrativeUtilizationPercent"));
		final long capacity = rate * utilization * (14 * 24) / 100;
		require(rate > 0 && utilization > 0 && utilization <= 100 && Long.parseLong(field(rows, "capacity14Days")) == capacity
			&& Long.parseLong(field(workload, "capacity14Days")) == capacity, "same baseline capacity assumptions");
		return new ComparisonBudget(exact, representatives, rate, utilization, capacity);
	}

	private static void reserve(String[] args) throws IOException
	{
		final Path agenda = AcademyCampaign.plain(Path.of(args[1]));
		final var rows = manifest(agenda, args[2], SCHEMA);
		final var plan = AcademyBasicCalibration072.readPlan(Path.of(args[3]), args[4]);
		require(plan.index().equals(field(rows, "index")) && field(rows, "environment").equals(field(plan.fields(), "nativeEnvironment")),
			"same sealed queue and native family plan");
		try (var in = reader(table(agenda, rows, NATIVE)))
		{
			header(in, NATIVE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "sealed queue row");
				if (!f[0].equals(plan.pin())) { continue; }
				reservationMembers(plan, f);
				AcademyBasicCalibration072.requireReservations(plan, f[1]);
				System.out.println("ACADEMY_FACTORIZED_NATIVE_RESERVATION\t" + field(rows, "index") + "\t" + line);
				return;
			}
		}
		throw new IOException("ACADEMY_FACTORIZED_QUEUE_NO_PENDING_PLAN_UNIT");
	}

	private static int reservationMembers(SealedPlan source, String[] fields) throws IOException
	{
		final String cap = Integer.toString(source.attempts());
		final int members = Integer.parseInt(fields[2]);
		require(members > 0 && fields[3].equals(Integer.toString(source.sample()))
			&& fields[4].equals(cap) && fields[5].equals(cap) && fields[6].equals(cap) && fields[7].equals(cap)
			&& fields[8].equals(field(source.fields(), "calibrationTrainer")), "same native quota and versioned trainer");
		return members;
	}

	/** Select one promising untested law from the same queue that prices the original reservations. */
	private static void reserveLaw(String[] args, boolean priceOnly, boolean fresh, boolean wide, boolean panel) throws Exception
	{
		final Path agenda = AcademyCampaign.plain(Path.of(args[3]));
		final var rows = manifest(agenda, args[4], SCHEMA);
		final var plain = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[5])), args[6]);
		final var prepared = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[7])), args[8]);
		require(plain.pin().equals(field(rows, "plainRollPlan")) && prepared.pin().equals(field(rows, "preparedRollPlan"))
			&& !plain.prepared() && prepared.prepared(), "exact queue source roles");
		for (var plan : List.of(plain, prepared))
		{
			require(plan.conditions().isEmpty() && plan.joint() && plan.index().equals(field(rows, "index"))
				&& field(plan.fields(), "nativeEnvironment").equals(field(rows, "environment")), "same original joint boundary");
		}
		final var plans = Map.of(plain.pin(), plain, prepared.pin(), prepared);
		final var inherited = new ArrayList<LawCandidate>();
		final var assigned = new HashSet<RollUnit>();
		final var pending = new HashMap<RollUnit, Integer>();
		final var pendingOrder = new ArrayList<RollUnit>();
		try (var in = reader(table(agenda, rows, NATIVE)))
		{
			header(in, NATIVE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == NATIVE_COLUMNS.length && plans.containsKey(f[0]), "original pending reservation");
				final var source = plans.get(f[0]);
				final var unit = new RollUnit(source, f[1]);
				require(pending.putIfAbsent(unit, reservationMembers(source, f)) == null,
					"unique original pending work");
				pendingOrder.add(unit);
			}
		}
		try (var in = reader(table(agenda, rows, LAW_CANDIDATES)))
		{
			header(in, LAW_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == LAW_COLUMNS.length && f[6].equals(UNTESTED_LAW) && plans.containsKey(f[0]), "untested law from the queue");
				final var source = plans.get(f[0]);
				final Set<String> conditions = Set.of(f[5].split(",", -1));
				final String law = f[1].equals(AcademyRollLawPlan072.KERNEL_QUALIFICATION)
					? AcademyRollLawPlan072.law(conditions, f[1]) : AcademyRollLawPlan072.law(conditions);
				require(law.equals(f[1]), "queue admits only the declared stock roll family");
				int count = 0;
				for (String condition : conditions)
				{
					final var unit = new RollUnit(source, condition);
					require(pending.containsKey(unit) && assigned.add(unit), "each proposal uses disjoint pending work");
					count += pending.get(unit);
				}
				final int cap = source.attempts() * Stage.values().length;
				require(count == Integer.parseInt(f[2]) && cap * conditions.size() == Integer.parseInt(f[3]) && cap == Integer.parseInt(f[4]),
					"candidate retains the actual membership and budget");
				inherited.add(new LawCandidate(source, f[1], count, cap * conditions.size(), cap, f[5]));
			}
		}
		final var candidates = wide ? lawCandidates(pendingOrder, pending) : inherited;
		final int budget = panel ? Integer.parseInt(args[10]) : 0;
		if (panel)
		{ require(candidates.stream().anyMatch(item -> item.savings() > 0 && item.joint() <= budget), "pending family fits budget"); }
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path programme = args.length >= 10 ? AcademyCampaign.plain(Path.of(args[9])) : null;
		if (programme != null)
		{
			final Path stock = AcademyCampaign.plain(Path.of("."));
			require(stock.startsWith(root) && !stock.equals(root)
				&& field(rows, "environment").startsWith(AcademyKnowledge.enginePin() + "\t" + AcademyKnowledge.stockPin(stock, true) + "\t"),
				"owned exact stock for preparing representative conditions");
			AcademyCampaign.loadCatalogueStock(stock, true);
		}
		if (panel)
		{
			reservePanel(root, args[2], args[4], rows, candidates, programme, budget);
			return;
		}
		if (priceOnly)
		{
			require(args[2].matches("[a-z][a-z0-9-]{0,39}\\.tsv"), "owned budget file name");
			writeLawBudget(root.resolve(args[2]), args[4], field(rows, "index"), candidates, programme, fresh,
				wide ? inherited.stream().mapToInt(LawCandidate::joint).sum() : -1);
			return;
		}
		final var candidate = candidates.stream().min(Comparator.<LawCandidate>comparingDouble(item -> (double) item.members() / item.joint()).reversed()
			.thenComparing(Comparator.comparingInt(LawCandidate::savings).reversed()).thenComparing(LawCandidate::conditions))
			.orElseThrow(() -> new IOException("ACADEMY_FACTORIZED_QUEUE_NO_UNTESTED_LAW"));
		AcademyRollLawPlan072.reserve(root, args[2], candidate.source(), Set.of(candidate.conditions().split(",", -1)), programme, fresh, candidate.kernel());
		System.out.printf("ACADEMY_FACTORIZED_LAW_RESERVATION index=%s source=%s law=%s members=%d separateCap=%d sharedCap=%d conditions=%s%n",
			field(rows, "index"), candidate.source().pin(), candidate.law(), candidate.members(), candidate.separate(), candidate.joint(), candidate.conditions());
	}

	private static void reservePanel(Path root, String name, String queue, List<String> fields, List<LawCandidate> candidates,
		Path programme, int budget) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}") && budget > 0,
			"--reserve-wide-panel <run> <output> <queue> <SHA> <plain plan> <SHA> <prepared plan> <SHA> <programme> <native attempt cap>");
		final var ordered = candidates.stream().sorted(Comparator.comparingDouble(LawCandidate::savingsPerAttempt).reversed()
			.thenComparing(Comparator.comparingInt(LawCandidate::members).reversed()).thenComparing(LawCandidate::conditions)).toList();
		final var selected = new ArrayList<LawCandidate>();
		final var units = new HashSet<RollUnit>();
		int remaining = budget;
		for (var item : ordered)
		{
			if (item.savings() <= 0 || item.joint() > remaining) { continue; }
			for (String condition : item.conditions().split(",", -1))
			{ require(units.add(new RollUnit(item.source(), condition)), "disjoint family reservations in one work panel"); }
			selected.add(item);
			remaining -= item.joint();
		}
		require(!selected.isEmpty(), "pending family fits budget");
		final var output = Files.createDirectory(root.resolve(name));
		final var pending = output.resolve("summary.pending.tsv");
		final var fixtures = new HashSet<String>();
		try (var out = writer(pending))
		{
			row(out, "ACADEMY_WIDE_ROLL_PANEL/1");
			row(out, "sourceQueue", queue);
			row(out, "index", field(fields, "index"));
			row(out, "environment", field(fields, "environment"));
			row(out, "selection", "DISJOINT_FAMILIES_BY_CONDITIONAL_NATIVE_ATTEMPT_SAVINGS_PER_RESERVED_ATTEMPT");
			row(out, "nativeAttemptBudget", budget);
			row(out, "nativeAttemptCapSelected", budget - remaining);
			row(out, "originalAttemptCapOfSelected", selected.stream().mapToInt(LawCandidate::separate).sum());
			row(out, "potentialSavingsIfAllGatesPass", selected.stream().mapToInt(LawCandidate::savings).sum());
			row(out, "qualifiedSavingsAtReservation", 0);
			row(out, "verifiedRows", 0);
			row(out, "independentCourseHoldouts", AcademyProgram070.HOLDOUT_COUNT);
			row(out, "reservation", "manifestSha256", "law", "members", "conditionCount", "originalAttemptCap", "sharedAttemptCap");
			for (int i = 0; i < selected.size(); i++)
			{
				final var item = selected.get(i);
				final String child = "study-" + (i + 1);
				final Set<String> conditions = Set.of(item.conditions().split(",", -1));
				AcademyRollLawPlan072.reserve(output, child, item.source(), conditions, programme, true, item.kernel());
				final Path study = output.resolve(child);
				try (var in = reader(study.resolve(AcademyBasicCalibration072.REQUESTS)))
				{
					header(in, AcademyRollLawPlan072.REQUEST_COLUMNS);
					for (String line; (line = in.readLine()) != null;)
					{
						final var request = line.split("\t", -1);
						require(request.length == AcademyRollLawPlan072.REQUEST_COLUMNS.length
							&& fixtures.add(request[4]), "distinct native fixtures across the entire panel");
					}
				}
				row(out, child, digest(study.resolve("summary.tsv")), item.law(), item.members(),
					conditions.size(), item.separate(), item.joint());
			}
		}
		Files.move(pending, output.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_WIDE_ROLL_PANEL studies=%d conditions=%d nativeAttemptCap=%d%n",
			selected.size(), units.size(), budget - remaining);
	}

	private static void writeLawBudget(Path report, String queue, String index, List<LawCandidate> candidates, Path programme, boolean fresh,
		int previousGroupedCap) throws IOException
	{
		final var requests = candidates.stream().map(c -> new AcademyRollLawPlan072.LawRequest(c.source(),
			Set.of(c.conditions().split(",", -1)), c.kernel())).toList();
		final var costs = AcademyRollLawPlan072.price(requests, index, programme, fresh);
		try (var out = writer(report))
		{
			row(out, "ACADEMY_ROLL_PREPARATION_BUDGET/1", queue, index);
			row(out, "scope", "PREDECLARED_STATUS_STEPS_ONLY", "NOT_WALL_TIME_OR_ADMITTED_NATIVE_SAVINGS");
			if (fresh) { row(out, "candidatePool", "FULL_ELIGIBLE_MEMBERS_IF_SUFFICIENT", "EXCLUDES_ALL_SOURCE_RESERVATIONS"); }
			if (previousGroupedCap >= 0)
			{
				row(out, "previousGroupedAttemptCap", previousGroupedCap);
				row(out, "wideMinimumObservationsPerConditionPerPhase", AcademyRollLawPlan072.floor(48, AcademyRollLawPlan072.WIDE_WIDTH));
			}
			row(out, "totals", candidates.size(), candidates.stream().mapToInt(LawCandidate::members).sum(),
				candidates.stream().mapToInt(LawCandidate::separate).sum(), candidates.stream().mapToInt(LawCandidate::joint).sum(),
				costs.stream().mapToLong(AcademyRollLawPlan072.PreparationWork::separate).sum(),
				costs.stream().mapToLong(AcademyRollLawPlan072.PreparationWork::original).sum(),
				costs.stream().mapToLong(AcademyRollLawPlan072.PreparationWork::selected).sum());
			row(out, "sourcePlan", "law", "members", "separateAttemptCap", "jointAttemptCap", "separateStatusSteps",
				"interleavedStatusSteps", "selectedStatusSteps", "conditions", "samplePool");
			for (int i = 0; i < candidates.size(); i++)
			{
				final var c = candidates.get(i);
				final var work = costs.get(i);
				row(out, c.source().pin(), c.law(), c.members(), c.separate(), c.joint(), work.separate(), work.original(), work.selected(), c.conditions(),
					work.fresh() ? "DISJOINT_FRESH_MEMBERS" : fresh && c.source().prepared() ? "PINNED_PREPARED_RANKS" : "SOURCE_RESERVATIONS");
			}
		}
	}

	static BufferedWriter compressed(Path destination) throws IOException
	{
		return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8));
	}

	private AcademyFactorizedQueue072() { }
}
