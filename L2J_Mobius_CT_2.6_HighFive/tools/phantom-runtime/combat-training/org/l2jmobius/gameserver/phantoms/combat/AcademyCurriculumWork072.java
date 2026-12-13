package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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
import org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.Specification;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFactorizedPlan.NativeWork;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;

/** Rebuild the executable discovery frontier from sealed native applicability, and price all other stage obligations. */
public final class AcademyCurriculumWork072
{
	private static final String SCHEMA = "ACADEMY_CURRICULUM_WORK/1";
	private static final String NATIVE = "NATIVE_";
	private static final String MODEL_MATCH = "NUMERIC_APPLICABILITY_CONFIRMED";
	private static final String DAMAGE_BY_DRIVER = "damage-by-driver.tsv";
	private static final String[] FAMILY_COLUMNS = { "family", "model", "bindingSignature", "memberCount", "representative", "independentApplicability" };
	private static final String[] MEMBER_COLUMNS = { "driver", "fixture", "family", "model", "initialWork", "nativeResidual" };
	private enum Work
	{
		STOCK_NUMERIC_WITH_NATIVE_RESIDUAL, STOCK_PASSIVE_WITH_ADMISSION_GUARD, EXACT_NATIVE_DISCOVERY,
		PASSIVE_CALCULATOR_WITH_NATIVE_RESIDUAL, APPLICABILITY_PAIR, NATIVE_CHECK_ROUTE_REQUIRED, NATIVE_STAGE_CYCLE
	}
	private record Family(String id, Model model, String binding, int size) { }
	private record DamagePrerequisite(String rank, Model rule) { }
	private record Evidence(Family target, String sourcePlan, String sourceFamily, String result, String reservation,
		String scope, String state, Set<String> members, Set<String> withoutObservation)
	{
		boolean confirmed() { return state.equals(MODEL_MATCH); }
		boolean allowsSharedCast(String driver)
		{
			// A physical counterexample still keeps the whole narrower family open. An unobserved cast stays exact at its own fixture.
			return state.equals("KEEP_NATIVE_OPEN") && !withoutObservation.contains(driver);
		}
	}

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		if (args.length == 6 && args[0].equals("--next"))
		{
			next(args);
			return;
		}
		final boolean damage = args.length >= 11 && args[args.length - 3].equals("--damage-law");
		final int damageStart = args.length - (damage ? 3 : 0);
		final boolean calculator = damageStart >= 11 && args[damageStart - 3].equals("--passive-calculator");
		final int calculatorStart = damageStart - (calculator ? 3 : 0);
		final boolean sharedCast = calculatorStart >= 11 && args[calculatorStart - 3].equals("--cast-law");
		final int castStart = calculatorStart - (sharedCast ? 3 : 0);
		final boolean sharedHit = castStart >= 11 && args[castStart - 3].equals("--hit-law");
		final int hitStart = castStart - (sharedHit ? 3 : 0);
		final boolean passive = hitStart >= 11 && args[hitStart - 3].equals("--passive");
		final int evidenceEnd = hitStart - (passive ? 3 : 0);
		if (evidenceEnd < 8 || (evidenceEnd - 8) % 8 != 0)
		{ throw new IllegalArgumentException("AcademyCurriculumWork072 <owned run> <output> <catalogue> <catalogue SHA> <plan name> <plan SHA>"
			+ " <programme> <owned plan run> [<source plan> <plan SHA> <family> <reservation> <reservation SHA> <result> <result SHA> <owned native run>]..."
			+ " [--passive <stock passive work> <work SHA>] [--hit-law <shared stock hit work> <work SHA>]"
			+ " [--cast-law <shared stock cast work> <work SHA>]"
			+ " [--passive-calculator <acquired passive calculator work> <work SHA>]"
			+ " [--damage-law <offered damage work> <work SHA>]"
			+ " | --next <owned run> <work name> <work SHA> <programme> <owned evidence run>"); }
		final long started = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path out = named(root, args[1], "");
		final Path catalogue = AcademyCampaign.plain(Path.of(args[2]));
		final Path manifest = AcademyCampaign.plain(catalogue.resolve("summary.tsv"));
		require(digest(manifest).equals(args[3]), "source catalogue pin");
		final var catalogueRows = Files.readAllLines(manifest);
		final Path evidenceRoot = AcademyFactorizedPlan.ownedRun(Path.of(args[7]));
		final Path plan = named(evidenceRoot, args[4], "");
		final var planRows = AcademyDiscoveryProbe072.manifest(plan, args[5]);
		require(AcademyDiscoveryProbe072.entry(planRows, "catalogue").equals(args[3] + "\t319108\t26"), "same original catalogue");
		final String index = AcademyDiscoveryProbe072.entry(planRows, "index");
		final Path programme = AcademyCampaign.plain(Path.of(args[6]));
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "same accepted programme boundary");
		final var families = readFamilies(plan, planRows);
		final var byBinding = new HashMap<String, Family>();
		for (var family : families.values())
		{ require(byBinding.putIfAbsent(key(family.model(), family.binding()), family) == null, "unique model and guard"); }
		final var evidence = new TreeMap<String, Evidence>();
		for (int i = 8; i < evidenceEnd; i += 8)
		{
			final var attestation = readEvidence(evidenceRoot, planRows, index, args, i, byBinding);
			require(evidence.putIfAbsent(attestation.target().id(), attestation) == null, "one accepted conclusion for family");
		}
		final String passivePin = passive ? args[evidenceEnd + 2] : "-";
		final var passives = new HashMap<>(passive
			? AcademyPassiveWork072.ready(Path.of(args[evidenceEnd + 1]), passivePin, args[3], index)
			: Map.<String, AcademyPassiveWork072.Ready>of());
		final int passiveUnits = passives.size();
		final String hitPin = sharedHit ? args[hitStart + 2] : "-";
		final var hitLaw = sharedHit ? AcademyBasicHitWork072.read(Path.of(args[hitStart + 1]), hitPin, args[5], index,
			AcademyDiscoveryProbe072.entry(planRows, "laws")) : AcademyBasicHitWork072.Work.NONE;
		final var distinctResults = new HashSet<>(hitLaw.results());
		evidence.values().forEach(item -> distinctResults.add(item.result()));
		final Path drivers = table(catalogue, catalogueRows, "drivers.tsv.gz");
		final Set<String> holdouts = holdouts(table(catalogue, catalogueRows, "holdout-references.tsv"));
		final var castLaw = sharedCast ? AcademyCastWork072.read(Path.of(args[castStart + 1]), args[castStart + 2], index,
			AcademyDiscoveryProbe072.entry(planRows, "laws"), AcademyDiscoveryProbe072.entry(catalogueRows, "ordinaryGeometryGeo"), holdouts)
			: AcademyCastWork072.Work.NONE;
		final String calculatorPin = calculator ? args[calculatorStart + 2] : "-";
		final var calculated = new HashMap<>(calculator
			? AcademyPassiveCalculatorWork072.ready(Path.of(args[calculatorStart + 1]), calculatorPin, args[3], index,
				AcademyDiscoveryProbe072.entry(planRows, "laws"))
			: Map.<String, AcademyPassiveCalculatorWork072.Ready>of());
		final var passiveFollowupCandidates = new TreeMap<String, Integer>();
		final var damageLaw = damage ? AcademyDamageLawWork072.read(Path.of(args[damageStart + 1]), args[damageStart + 2], args[5], index,
			AcademyDiscoveryProbe072.entry(planRows, "laws"), AcademyDiscoveryProbe072.entry(catalogueRows, "ordinaryGeometryGeo"))
			: AcademyDamageLawWork072.Work.NONE;
		final var damageByDriver = new HashMap<String, DamagePrerequisite>();
		final var original = new HashMap<String, String[]>(368640);
		final var comparisons = new EnumMap<NativeWork, Integer>(NativeWork.class);
		final var comparisonFamilies = new EnumMap<NativeWork, Set<String>>(NativeWork.class);
		final var reservedHoldouts = new EnumMap<NativeWork, Integer>(NativeWork.class);
		try (var in = reader(drivers))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 14 && original.putIfAbsent(f[0], new String[] { f[1], f[11] }) == null
					&& f[11].startsWith(NATIVE), "pinned driver work");
				final var work = NativeWork.valueOf(f[11].substring(NATIVE.length()));
				if (work == NativeWork.DISCOVER_AND_QUALIFY)
				{
					if (f[5].equals("ACTION") && f[6].equals(f[7]) && !holdouts.contains(f[0]))
					{
						final var law = damageLaw.ranks().get(f[6]);
						if (law != null) { damageByDriver.put(f[0], new DamagePrerequisite(f[6], law)); }
					}
					continue;
				}
				comparisons.merge(work, 1, Integer::sum);
				if (holdouts.contains(f[0])) { reservedHoldouts.merge(work, 1, Integer::sum); }
				else { comparisonFamilies.computeIfAbsent(work, unused -> new HashSet<>()).add(f[12]); }
			}
		}
		require(original.size() == 319108 && original.keySet().containsAll(holdouts), "original scope");
		final var disposition = new TreeMap<String, Work>();
		final var simpleCounts = new EnumMap<Work, Integer>(Work.class);
		final var memberCounts = new HashMap<String, Integer>();
		final var sharedHitFamilies = new HashSet<String>();
		final var sharedCastFamilies = new HashSet<String>();
		int sharedHitMembers = 0;
		int sharedCastMembers = 0;
		int primaryDamageCount = 0;
		int extraDamageCount = 0;
		int reopened = 0;
		Files.createDirectory(out);
		try (var in = reader(table(plan, planRows, "members.tsv.gz"));
			var map = new java.io.BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(out.resolve("work-by-driver.tsv.gz"),
				StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8));
			var damageRows = damage ? writer(out.resolve(DAMAGE_BY_DRIVER)) : null)
		{
			header(in, MEMBER_COLUMNS);
			row(map, "driver", "fixture", "originalRequirement", "independentBlind", "family", "nextWork", "numericScope", "nativeResidual", "evidenceSha");
			if (damageRows != null) { row(damageRows, "driver", "fixture", "rank", "scope", "routing", "evidenceSha"); }
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 6 && !holdouts.contains(f[0]), "discovery work without original holdout");
				final var before = original.remove(f[0]);
				require(before != null && before[0].equals(f[1]) && before[1].equals(NATIVE + NativeWork.DISCOVER_AND_QUALIFY), "exact original discovery work");
				final var family = families.get(f[2]);
				final var attestation = evidence.get(f[2]);
				final var preparedPassive = passives.remove(f[0]);
				final var calculatedPassive = calculated.remove(f[0]);
				final var damageWork = damageByDriver.remove(f[0]);
				final var damageKind = damageWork == null ? null : damageWork.rule();
				final boolean primaryDamage = damageKind != null && attestation == null && preparedPassive == null && calculatedPassive == null
					&& (family == null || family.model() == damageKind);
				final String sharedThreshold = family != null && family.model() == Model.BASIC_LAUNCH && attestation == null
					&& !hitLaw.confirmed().isEmpty() ? hitLaw.confirmed().get(AcademyBasicHitWork072.branch(family.binding())) : null;
				final boolean sharedSchedule = sharedCast && family != null && family.model() == Model.OWNER_CAST_SCHEDULE
					&& (attestation == null || attestation.allowsSharedCast(f[0]));
				final Work work;
				if (calculatedPassive != null)
				{
					require(preparedPassive == null && family == null && f[4].equals("EXACT_NATIVE_FALLBACK")
						&& calculatedPassive.fixture().equals(f[1]), "calculator changes only the exact numerical observation in the same fixture");
					if (calculatedPassive.changed()) { passiveFollowupCandidates.merge(calculatedPassive.observer(), 1, Integer::sum); }
					work = Work.PASSIVE_CALCULATOR_WITH_NATIVE_RESIDUAL;
				}
				else if (preparedPassive != null)
				{
					require(family == null && f[4].equals("EXACT_NATIVE_FALLBACK") && preparedPassive.fixture().equals(f[1]),
						"passive model replaces the exact numeric discovery of the same fixture");
					work = Work.STOCK_PASSIVE_WITH_ADMISSION_GUARD;
				}
				else if (family == null)
				{
					require(f[2].equals("-") && f[4].equals("EXACT_NATIVE_FALLBACK"), "native fallback source");
					work = primaryDamage ? Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL : Work.EXACT_NATIVE_DISCOVERY;
				}
				else
				{
					require(f[3].equals(family.model().name()), "model scope preserved");
					memberCounts.merge(family.id(), 1, Integer::sum);
					if (attestation != null)
					{
						require(attestation.members().contains(f[0] + "\t" + f[1]), "same exact members under earlier evidence");
					}
					if (sharedSchedule)
					{
						work = Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL;
						sharedCastMembers++;
						sharedCastFamilies.add(f[2]);
					}
					else if (attestation != null)
					{
						work = attestation.confirmed() ? Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL : Work.EXACT_NATIVE_DISCOVERY;
						if (work == Work.EXACT_NATIVE_DISCOVERY) { reopened++; }
					}
					else if (sharedThreshold != null)
					{
						work = Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL;
						sharedHitMembers++;
						sharedHitFamilies.add(f[2]);
					}
					else if (primaryDamage) { work = Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL; }
					else
					{
						work = family.model() == Model.BASIC_LAUNCH || family.model() == Model.OWNER_CAST_SCHEDULE
							? Work.APPLICABILITY_PAIR : Work.NATIVE_CHECK_ROUTE_REQUIRED;
					}
					disposition.put(f[2], work);
				}
				simpleCounts.merge(work, 1, Integer::sum);
				final String scope = preparedPassive != null ? preparedPassive.scope().name()
					: calculatedPassive != null ? AcademyPassiveCalculatorWork072.SCOPE
					: primaryDamage ? AcademyDamageLawWork072.scope(damageKind)
					: attestation != null && attestation.confirmed() ? attestation.scope()
						: sharedSchedule ? AcademyCastWork072.SCOPE
						: sharedThreshold != null ? AcademyBasicHitWork072.SCOPE : "-";
				final String residual = primaryDamage && family == null ? "CAST_AND_HIT_ADMISSION/REDIRECTION_AND_POOL_WRITES/RANDOM_OUTCOME_QUALIFICATION/" + f[5]
					: calculatedPassive != null ? "RANK_ACQUISITION/PAPERDOLL_AND_PROVIDER_PROVENANCE/ADMITTED_SCENE_PARITY/" + f[5]
					: preparedPassive == null ? f[5] : "ACTUAL_ACQUIRED_RANK_AND_ORDINARY_ACTOR_INPUT_GUARD_OR_ORIGINAL_NATIVE";
				final String proof = primaryDamage ? damageLaw.pin()
					: calculatedPassive != null ? calculatorPin : preparedPassive != null ? passivePin : sharedSchedule ? castLaw.pin()
					: attestation != null ? attestation.result()
					: sharedThreshold != null ? sharedThreshold : "-";
				row(map, f[0], f[1], before[1], false, f[2], work, scope, residual, proof);
				if (damageWork != null)
				{
					row(damageRows, f[0], f[1], damageWork.rank(), AcademyDamageLawWork072.scope(damageKind),
						primaryDamage ? "MAIN" : "ADDITIONAL", damageLaw.pin());
					if (primaryDamage) { primaryDamageCount++; }
					else { extraDamageCount++; }
				}
			}
			require(damageByDriver.isEmpty() && calculated.isEmpty() && passives.isEmpty() && original.size() == 8711,
				"complete numerical integration and full decision and effect residual");
			for (var item : new TreeMap<>(original).entrySet())
			{
				require(!item.getValue()[1].equals(NATIVE + NativeWork.DISCOVER_AND_QUALIFY), "every discovery driver mapped");
				row(map, item.getKey(), item.getValue()[0], item.getValue()[1], holdouts.contains(item.getKey()), "-",
					Work.NATIVE_STAGE_CYCLE, "-", item.getValue()[1], "-");
			}
		}
		for (var family : families.values())
		{ require(family.size() == memberCounts.getOrDefault(family.id(), 0), "family membership denominator"); }
		final var candidatePairs = families.values().stream().filter(f -> disposition.get(f.id()) == Work.APPLICABILITY_PAIR)
			.sorted(Comparator.comparingInt(Family::size).reversed().thenComparing(Family::id)).toList();
		try (var queue = writer(out.resolve("ready-native-pairs.tsv")); var results = writer(out.resolve("evidence.tsv")))
		{
			row(queue, "family", "model", "affectedDrivers");
			for (var item : candidatePairs) { row(queue, item.id(), item.model(), item.size()); }
			row(results, "family", "sourcePlanSha", "sourceFamily", "resultSha", "reservationSha", "confirmedScope", "members");
			for (var item : evidence.values())
			{ row(results, item.target().id(), item.sourcePlan(), item.sourceFamily(), item.result(), item.reservation(), item.confirmed() ? item.scope() : "-", item.members().size()); }
		}
		final var workload = Files.readAllLines(table(catalogue, catalogueRows, "workload.tsv"));
		final int pvpExtra = Integer.parseInt(AcademyDiscoveryProbe072.entry(workload, "pvpSeparateLayoutScenarioJobs"));
		require(pvpExtra % 3 == 0, "independent additional stages");
		final int exactRemaining = simpleCounts.getOrDefault(Work.EXACT_NATIVE_DISCOVERY, 0);
		final int modelDrivers = simpleCounts.getOrDefault(Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL, 0)
			+ simpleCounts.getOrDefault(Work.STOCK_PASSIVE_WITH_ADMISSION_GUARD, 0)
			+ simpleCounts.getOrDefault(Work.PASSIVE_CALCULATOR_WITH_NATIVE_RESIDUAL, 0);
		final long blocked = disposition.values().stream().filter(s -> s == Work.NATIVE_CHECK_ROUTE_REQUIRED).count();
		final long firstWave = exactRemaining + 2L * (candidatePairs.size() + blocked);
		final int throughput = Integer.parseInt(AcademyDiscoveryProbe072.entry(planRows, "observedBaselineJobsPerHour"));
		final double utilization = Double.parseDouble(AcademyDiscoveryProbe072.entry(planRows, "capacityAssumedUtilization"));
		try (var report = writer(out.resolve("summary.tsv")))
		{
			row(report, SCHEMA);
			row(report, "catalogue", args[3]);
			row(report, "plan", args[4]);
			row(report, "planSha", args[5]);
			row(report, "index", index);
			row(report, "originalDrivers", 319108);
			row(report, "originalIndependentHoldouts", holdouts.size());
			row(report, "actuallyClosedAtAcceptedBoundary", AcademyDiscoveryProbe072.entry(workload, "acceptedDriverClosures"));
			row(report, "discoveryNativeProbeRequestsAlreadyExecuted", distinctResults.size() * 2);
			row(report, "modelWorkConditionalOnLiveGuard", simpleCounts.getOrDefault(Work.STOCK_NUMERIC_WITH_NATIVE_RESIDUAL, 0));
			row(report, "sharedStockHitWorkSha", hitPin);
			row(report, "sharedStockHitEngineStockGeo", hitLaw.engine(), hitLaw.stock(), hitLaw.geo());
			row(report, "sharedStockHitBranches", hitLaw.confirmed().size());
			row(report, "sharedStockHitFamiliesReusingThreshold", sharedHitFamilies.size());
			row(report, "sharedStockHitMembersReusingThreshold", sharedHitMembers);
			row(report, "sharedStockCastWorkSha", castLaw.pin());
			row(report, "sharedStockCastNativeSamplesExecuted", castLaw.nativeSamples());
			row(report, "sharedStockCastFamiliesReusingSchedule", sharedCastFamilies.size());
			row(report, "sharedStockCastMembersReusingSchedule", sharedCastMembers);
			row(report, "stockPassiveModelWorkConditionalOnAdmissionGuard", passiveUnits);
			row(report, "passiveEvidenceSha", passivePin);
			row(report, "stockPassiveCalculatorWorkConditionalOnAdmissionGuard", simpleCounts.getOrDefault(Work.PASSIVE_CALCULATOR_WITH_NATIVE_RESIDUAL, 0));
			row(report, "passiveCalculatorEvidenceSha", calculatorPin);
			for (var route : passiveFollowupCandidates.entrySet())
			{ row(report, "passiveNonzeroDayFollowupCandidates", route.getKey(), route.getValue()); }
			final long passiveBookCandidates = passiveFollowupCandidates.entrySet().stream().filter(e -> e.getKey().startsWith("CLASS_BOOK/"))
				.mapToLong(Map.Entry::getValue).sum();
			row(report, "passiveBookFollowupSuccessfulCycleScenarioJobs", passiveBookCandidates
				* (3 * AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT) - 1));
			row(report, "stockDamageLawEvidenceSha", damageLaw.pin());
			row(report, "stockDamagePrimaryWorkConditionalOnAdmittedImpact", primaryDamageCount);
			row(report, "stockDamageAdditionalWorkConditionalOnAdmittedImpact", extraDamageCount);
			row(report, "distinctDriversWithConditionalNumericWork", modelDrivers);
			row(report, "conditionalNumericObligationsIncludingAdditionalDamage", modelDrivers + extraDamageCount);
			row(report, "exactDiscoveryStartsRemaining", exactRemaining);
			row(report, "exactStartsReopenedByEvidence", reopened);
			row(report, "executableApplicabilityProbeRequestsRemaining", candidatePairs.size() * 2);
			row(report, "applicabilityRequestsWithoutExecutor", blocked * 2);
			row(report, "discoveryStartsAndProbesRemaining", firstWave);
			row(report, "discoveryResidualFollowingFirstWave", "UNKNOWN");
			row(report, "qualifiedFullCourseUpperBound", "UNKNOWN");
			row(report, "estimatedFullCourseETA", "UNAVAILABLE");
			row(report, "stageBudgetColumns", "product", "originalDrivers", "assumedRepresentatives", "unchangedHoldouts", "jobsPerUnitPerStage",
				"exactFit", "exactQual", "exactBlind", "representativeFit", "representativeQual", "representativeBlind");
			long exactPerStage = 0, representativePerStage = 0;
			for (var item : comparisons.entrySet())
			{
				final var product = item.getKey();
				final int stageJobs = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.valueOf(product.name()));
				final int originalRequests = item.getValue() * stageJobs;
				final int preserved = reservedHoldouts.getOrDefault(product, 0);
				final int assumedReps = comparisonFamilies.getOrDefault(product, Set.of()).size();
				final int representative = (assumedReps + preserved) * stageJobs;
				exactPerStage += originalRequests;
				representativePerStage += representative;
				row(report, "stageBudget", product, item.getValue(), assumedReps, preserved, stageJobs,
					originalRequests, originalRequests, originalRequests, representative, representative, representative);
			}
			final long comparisonScenario = representativePerStage * 3 + pvpExtra;
			final long grossScenario = firstWave + comparisonScenario;
			row(report, "fullExactComparisonCycleScenarioJobs", exactPerStage * 3);
			row(report, "unprovedRepresentativeComparisonJobsPerStage", representativePerStage);
			row(report, "unprovedAddedPvpComparisonJobsPerStage", pvpExtra / 3);
			row(report, "scenarioCombinedJobsIgnoringCrossCreditRetriesAndDiscoveryResidual", grossScenario);
			row(report, "scenarioCombinedDaysAtObservedCapacity", grossScenario / (24 * throughput * utilization));
			row(report, "capacity14Days", (long) (14 * 24 * throughput * utilization));
			for (String file : List.of("work-by-driver.tsv.gz", "ready-native-pairs.tsv", "evidence.tsv"))
			{ row(report, "fileSha256", file, digest(out.resolve(file))); }
			if (damage) { row(report, "fileSha256", DAMAGE_BY_DRIVER, digest(out.resolve(DAMAGE_BY_DRIVER))); }
		}
		System.out.printf("ACADEMY_CURRICULUM_WORK drivers=319108 nativeStartsAndProbes=%d observedPairs=%d exactStageJobsPriced=true elapsedNs=%d%n",
			firstWave, distinctResults.size(), System.nanoTime() - started);
	}

	private static Evidence readEvidence(Path root, List<String> current, String index, String[] args, int i,
		Map<String, Family> byBinding) throws IOException
	{
		final var source = named(root, args[i], "");
		final var sourceRows = AcademyDiscoveryProbe072.manifest(source, args[i + 1], true);
		for (String pin : List.of("index", "catalogue", "laws"))
		{ require(AcademyDiscoveryProbe072.entry(sourceRows, pin).equals(AcademyDiscoveryProbe072.entry(current, pin)), "same evidence " + pin); }
		final Specification spec = AcademyDiscoveryProbe072.specification(source, sourceRows, args[i + 2]);
		final var target = byBinding.get(key(spec.model(), spec.path()));
		require(target != null && target.size() == spec.members(), "same evidence branch and size");
		final Path nativeRoot = AcademyFactorizedPlan.ownedRun(Path.of(args[i + 7]));
		final Path reservation = AcademyCampaign.plain(named(nativeRoot, args[i + 3], ".tsv"));
		final Path result = AcademyCampaign.plain(named(nativeRoot, args[i + 5], ".tsv"));
		AcademyDiscoveryProbe072.verifyReservation(reservation, args[i + 4], args[i + 1], index, spec);
		final var assessment = AcademyDiscoveryProbe072.assessment(result, args[i + 6], args[i + 1], args[i + 4], spec);
		require(AcademyDiscoveryProbe072.entry(current, "laws").endsWith("\t" + assessment.stock()), "native evidence stock pin");
		final var members = new HashSet<String>();
		try (var in = reader(table(source, sourceRows, "members.tsv.gz")))
		{
			header(in, MEMBER_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == MEMBER_COLUMNS.length, "source membership");
				if (f[2].equals(spec.family())) { require(members.add(f[0] + "\t" + f[1]), "unique source membership"); }
			}
		}
		require(members.size() == target.size(), "source evidence membership");
		return new Evidence(target, args[i + 1], spec.family(), args[i + 6], args[i + 4], assessment.scope(),
			assessment.state(), Set.copyOf(members), assessment.withoutObservation());
	}

	private static Map<String, Family> readFamilies(Path plan, List<String> manifest) throws IOException
	{
		final var families = new HashMap<String, Family>();
		try (var in = reader(table(plan, manifest, "families.tsv")))
		{
			header(in, FAMILY_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == FAMILY_COLUMNS.length && f[0].matches("[0-9a-f]{64}"), "family input");
				final var item = new Family(f[0], Model.valueOf(f[1]), f[2], Integer.parseInt(f[3]));
				require(item.size() > 2 && families.putIfAbsent(item.id(), item) == null, "unique family input");
			}
		}
		return families;
	}

	private static Set<String> holdouts(Path path) throws IOException
	{
		final var ids = new HashSet<String>();
		try (var in = reader(path))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 2 && f[1].matches("[0-9a-f]{64}") && ids.add(f[0]), "original holdout reference");
			}
		}
		require(ids.size() == 26, "original holdout denominator");
		return ids;
	}

	private static void next(String[] args) throws Exception
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path work = named(root, args[2], "");
		final Path summary = AcademyCampaign.plain(work.resolve("summary.tsv"));
		require(digest(summary).equals(args[3]), "sealed curriculum work pin");
		final var manifest = Files.readAllLines(summary);
		require(!manifest.isEmpty() && manifest.getFirst().equals(SCHEMA), "curriculum work schema");
		final String plan = AcademyDiscoveryProbe072.entry(manifest, "plan");
		final String planPin = AcademyDiscoveryProbe072.entry(manifest, "planSha");
		final Path evidenceRoot = AcademyFactorizedPlan.ownedRun(Path.of(args[5]));
		final Path programme = AcademyCampaign.plain(Path.of(args[4]));
		try (var in = reader(table(work, manifest, "ready-native-pairs.tsv")))
		{
			header(in, "family", "model", "affectedDrivers");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 3 && f[0].matches("[0-9a-f]{64}"), "curriculum queue member");
				final String output = "family-" + f[0].substring(0, 32);
				if (Files.exists(named(root, output, ".tsv"), LinkOption.NOFOLLOW_LINKS)) { continue; }
				AcademyDiscoveryProbe072.reserve(named(evidenceRoot, plan, ""), planPin, programme, f[0], named(root, output, ".tsv"));
				System.out.println("ACADEMY_CURRICULUM_NEXT " + output + " " + f[0] + " " + f[1]);
				return;
			}
		}
		System.out.println("ACADEMY_CURRICULUM_NEXT NO_READY_UNRESERVED_APPLICABILITY_PAIR");
	}

	private static String key(Model model, String binding) { return model.name() + "\t" + binding; }

	private static Path named(Path root, String name, String suffix) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}"), "owned output name");
		return root.resolve(name + suffix);
	}

	private AcademyCurriculumWork072() { }
}
