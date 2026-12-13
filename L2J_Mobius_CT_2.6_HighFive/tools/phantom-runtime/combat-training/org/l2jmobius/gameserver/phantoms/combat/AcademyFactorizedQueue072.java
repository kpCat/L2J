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
	private record Original(String fixture, String obligation) { }
	private record RollUnit(SealedPlan plan, String scope) { }
	private record PotentialLaws(int replacedUnits, int groups, int originalAttempts, int candidateAttempts) { }
	private record ComparisonBudget(long exact, long representatives, long rate, long utilization, long capacity) { }
	private enum RollRoute { PENDING_JOINT, CALIBRATED_JOINT, JOINT_HIT_ONLY, KEEP_HIT_PROOF, NATIVE_FALLBACK }

	public static void main(String[] args)
	{
		int exit = 1;
		final boolean reservation = args.length == 5 && args[0].equals("--reserve");
		try
		{
			require(Boolean.getBoolean("phantom.academy.standalone"), "standalone queue");
			DatabaseFactory.disableForProcess();
			if (reservation) { reserve(args); }
			else { compile(args); }
			exit = 0;
		}
		catch (Exception | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			if (!reservation) { ThreadPool.shutdown(); }
			System.exit(exit);
		}
	}

	private static void compile(String[] args) throws Exception
	{
		require(args.length >= 16 && args[1].matches("[a-z][a-z0-9-]{0,39}"),
			"<run> <output> <programme> <catalogue> <SHA> <passive work> <SHA> <proc work> <SHA> "
			+ "<comparison work> <SHA> <plain joint plan> <SHA> <prepared joint plan> <SHA> <geo> "
			+ "[<plan SHA> <joint result> <SHA> | --law <law plan> <SHA> <joint law result> <SHA>]...");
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
		final var measured = AcademyProgram070.measuredDriversAt(Path.of(args[2]), index);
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
		for (int i = 16; i < args.length;)
		{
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
			if (!plan.conditions().isEmpty())
			{
				require(result.unit().equals(plan.law()) && result.gate() == Gate.MATCHED_RESERVED_SAMPLE,
					"shared hit law clears every independent phase and condition floor");
			}
			require(evidence.putIfAbsent(new RollUnit(plan, result.unit()), result) == null, "one native result per reserved unit");
			i += 2;
		}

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
		final var members = new HashMap<String, RollUnit>();
		final var sharedHitOnly = new HashMap<String, RollUnit>();
		loadRolls(plain, original, members);
		loadRolls(prepared, original, members);
		for (var law : laws) { applyLaw(law, law.prepared() ? prepared : plain, original, members, sharedHitOnly, evidence); }
		final int sharedHitOnlyMembers = sharedHitOnly.size();
		final var remainingCritical = new HashSet<RollUnit>();
		final var routes = new HashMap<RollUnit, RollRoute>();
		final var memberCounts = new HashMap<RollUnit, Integer>();
		final var phases = new EnumMap<Product, Integer>(Product.class);
		final var keeps = new TreeMap<String, Integer>();
		int exact = 0, continued = 0, total = 0, readHoldouts = 0;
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
				"conditionalProcWork", "sharedHitOnlyPlan", "sharedHitOnlyEvidence", "remainingRollWork");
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
				final RollUnit unit = members.remove(f[0]);
				final var proof = unit == null ? null : evidence.get(unit);
				final RollUnit hitOnly = sharedHitOnly.remove(f[0]);
				RollRoute route = null;
				if (unit != null)
				{
					require(!blind && f[2].equals(DISCOVERY) && f[6].equals(AcademyBasicCalibration072.HIT), "unchanged joint roll member");
					route = route(f, unit, proof);
					if (hitOnly != null)
					{
						require(route == RollRoute.PENDING_JOINT, "separate critical fallback stays in the original queue");
						remainingCritical.add(unit);
					}
					final RollRoute prior = routes.putIfAbsent(unit, route);
					require(prior == null || prior == route, "unambiguous state for a whole family");
					memberCounts.merge(unit, 1, Integer::sum);
				}
				final String procRule = procWork.remove(f[0]);
				final boolean observed = measured.contains(f[0]);
				final String opening;
				if (!f[2].equals(DISCOVERY))
				{
					require(procRule == null && unit == null && f[5].equals("NATIVE_STAGE_CYCLE"), "original independent comparison work");
					phases.merge(Product.valueOf(f[2].substring("NATIVE_".length())), 1, Integer::sum);
					opening = "NATIVE_STAGE_CYCLE";
				}
				else if (procRule != null && procRule.equals("STOCK_EXACT_TYPE_EXCLUDED"))
				{
					require(!blind && !observed && f[5].equals(EXACT) && f[18].equals(KEEP), "only unmeasured exact proc start replaced");
					opening = "STOCK_EXACT_TYPE_EXCLUDED";
				}
				else if (!f[18].equals(KEEP))
				{
					require(!blind && !observed && f[18].startsWith("MODEL_ON_"), "passive model retains original provenance");
					opening = f[18];
				}
				else if (f[5].equals(EXACT))
				{
					if (observed) { continued++; opening = "CONTINUE_ACCEPTED_NATIVE_HISTORY"; }
					else { exact++; opening = EXACT; }
				}
				else { opening = f[5]; }
				keeps.merge(opening, 1, Integer::sum);
				row(out, f[0], f[1], f[2], f[3], opening, observed, f[4], f[6], f[8], f[7], f[13], f[14], f[10], f[16],
					unit == null ? "-" : unit.scope(), unit == null ? "-" : unit.plan().pin(), route == null ? "-" : route,
					proof == null ? "-" : proof.pin(), f[18], f[19], f[20], procRule == null ? "-" : procRule,
					hitOnly == null ? "-" : hitOnly.plan().pin(), hitOnly == null ? "-" : evidence.get(hitOnly).pin(),
					hitOnly == null ? "-" : "KEEP_ORIGINAL_CRITICAL_RESERVATION");
			}
		}
		require(original.isEmpty() && holdouts.isEmpty() && members.isEmpty() && procWork.isEmpty() && sharedHitOnly.isEmpty()
			&& total == AcademyProgram070.DRIVER_COUNT && readHoldouts == AcademyProgram070.HOLDOUT_COUNT
			&& evidence.keySet().stream().allMatch(u -> routes.containsKey(u) || !u.plan().conditions().isEmpty())
			&& field(received, "exactNativeDiscoveryAfterConditionalOnPreparedInputs").equals(Integer.toString(exact + continued)),
			"complete original work, independent holdouts and unresolved first requests");
		final var currentComparisons = comparisonBudget(comparisons, workload, phases);
		final var pending = routes.entrySet().stream().filter(e -> e.getValue() == RollRoute.PENDING_JOINT).map(Map.Entry::getKey)
			.sorted(Comparator.<RollUnit>comparingInt(memberCounts::get).reversed().thenComparing(RollUnit::scope)).toList();
		int reservedJobs = 0, eligibleJobs = 0;
		try (var out = writer(output.resolve(NATIVE)))
		{
			row(out, "plan", "scope", "members", "eligiblePerStage", "attemptsPerStage", "fit", "qual", "blind", "nativeTrainer");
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
			pending.stream().filter(u -> !remainingCritical.contains(u)).toList(), memberCounts);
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
			for (var law : laws)
			{
				final var result = evidence.get(new RollUnit(law, law.law()));
				row(out, "sharedRollLaw", law.pin(), law.law(), law.conditions().size(), field(law.fields(), "lawMembers"),
					result.pin(), result.criticalCalibrated() ? "HIT_AND_CRITICAL_NUMERIC" : "HIT_NUMERIC_KEEP_CRITICAL_RESERVATIONS");
			}
			for (var e : evidence.entrySet().stream().sorted(Comparator.comparing(x -> x.getKey().scope())).toList())
			{
				row(out, "jointEvidence", e.getKey().plan().pin(), e.getKey().scope(), e.getValue().pin(),
					routes.getOrDefault(e.getKey(), RollRoute.JOINT_HIT_ONLY));
			}
			row(out, "drivers", total);
			row(out, "independentBlind", readHoldouts);
			row(out, "acceptedDriverClosures", accepted);
			row(out, "acceptedMeasuredDrivers", measured.size());
			row(out, "exactDiscoveryFirstNativeAttempts", exact);
			row(out, "exactDiscoveryContinuingExistingMeasurement", continued);
			row(out, "pendingJointFamilies", pending.size());
			for (RollRoute route : RollRoute.values())
			{
				final int count = routes.entrySet().stream().filter(e -> e.getValue() == route).mapToInt(e -> memberCounts.get(e.getKey())).sum();
				row(out, "jointRouteMembers", route, count);
			}
			for (var opening : keeps.entrySet()) { row(out, "openingWork", opening.getKey(), opening.getValue()); }
			row(out, "jointEligibleNativeObservations", eligibleJobs);
			row(out, "jointNativeAttemptCap", reservedJobs);
			row(out, "sharedHitOnlyMembersKeepingCritical", sharedHitOnlyMembers);
			row(out, "sharedHitOnlyOriginalCriticalReservations", remainingCritical.size());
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
		final var byBranch = new TreeMap<String, List<RollUnit>>();
		for (var unit : pending)
		{
			if (!AcademyRollLawPlan072.candidate(unit.scope())) { continue; }
			final String branch = unit.scope().split("/", 2)[0];
			byBranch.computeIfAbsent(unit.plan().pin() + "/" + branch, unused -> new ArrayList<>()).add(unit);
		}
		int replaced = 0, proposals = 0, before = 0, after = 0;
		try (var out = writer(file))
		{
			row(out, "sourcePlan", "law", "members", "separateAttemptCap", "jointAttemptCap", "conditions", "state");
			for (var branch : byBranch.values())
			{
				for (int offset = 0; offset + 1 < branch.size();)
				{
					final int remaining = branch.size() - offset;
					final int width = remaining == 5 ? 3 : Math.min(remaining, 4);
					final var slice = branch.subList(offset, offset + width);
					offset += width;
					final var plan = slice.getFirst().plan();
					final var scopes = new java.util.TreeSet<>(slice.stream().map(RollUnit::scope).toList());
					final int cap = plan.attempts() * Stage.values().length;
					row(out, plan.pin(), AcademyRollLawPlan072.law(scopes), slice.stream().mapToInt(members::get).sum(),
						width * cap, cap, String.join(",", scopes), "REQUIRES_INDEPENDENT_PHASES");
					replaced += width;
					proposals++;
					before += width * cap;
					after += cap;
				}
			}
		}
		return new PotentialLaws(replaced, proposals, before, after);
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
		Map<String, RollUnit> hitOnly, Map<RollUnit, Evidence> evidence) throws IOException
	{
		final var group = new HashMap<String, RollUnit>();
		loadRolls(law, original, group);
		final var replacement = new RollUnit(law, law.law());
		final int complete = (int) members.values().stream().filter(u -> u.plan().equals(source) && law.conditions().contains(u.scope())).count();
		require(complete == group.size() && complete == Integer.parseInt(field(law.fields(), "lawMembers")) && complete > 0,
			"whole disjoint source groups");
		final boolean joint = evidence.get(replacement).criticalCalibrated();
		for (var entry : group.entrySet())
		{
			final String driver = entry.getKey();
			final var previous = new RollUnit(source, entry.getValue().scope());
			require(law.conditions().contains(previous.scope()) && !evidence.containsKey(previous) && !hitOnly.containsKey(driver)
				&& previous.equals(members.get(driver)), "only previously unproved intact source membership");
			if (joint) { members.put(driver, replacement); }
			else { hitOnly.put(driver, replacement); }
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
			header(in, "plan", "scope", "members", "eligiblePerStage", "attemptsPerStage", "fit", "qual", "blind", "nativeTrainer");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "sealed queue row");
				if (!f[0].equals(plan.pin())) { continue; }
				final String cap = Integer.toString(plan.attempts());
				require(Integer.parseInt(f[2]) > 0 && f[3].equals(Integer.toString(plan.sample()))
					&& f[4].equals(cap) && f[5].equals(cap) && f[6].equals(cap) && f[7].equals(cap)
					&& f[8].equals(field(plan.fields(), "calibrationTrainer")), "same native quota and versioned trainer");
				AcademyBasicCalibration072.requireReservations(plan, f[1]);
				System.out.println("ACADEMY_FACTORIZED_NATIVE_RESERVATION\t" + field(rows, "index") + "\t" + line);
				return;
			}
		}
		throw new IOException("ACADEMY_FACTORIZED_QUEUE_NO_PENDING_PLAN_UNIT");
	}

	private static BufferedWriter compressed(Path destination) throws IOException
	{
		return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8));
	}

	private AcademyFactorizedQueue072() { }
}
