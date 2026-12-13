package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.entry;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Evidence;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;

/** Resolves the hit-calibration obligation of the original curriculum against independently replayed native sessions. */
public final class AcademyBasicCalibrationFrontier072
{
	private static final String[] WORK_COLUMNS =
		{ "driver", "fixture", "originalRequirement", "independentBlind", "family", "nextWork", "numericScope", "nativeResidual", "evidenceSha" };
	private static final String HIT = "CONDITIONAL_HIT_THRESHOLD";
	private static final String MAP = "work-by-driver.tsv.gz";
	private enum Route { PENDING_INDEPENDENT_PHASES, KEEP_ORIGINAL, NATIVE_SETUP_REQUIRED, FAMILY_CALIBRATED, FAMILY_NEEDS_NATIVE_FALLBACK }
	private record HitWork(String unit, String fixture, Route route) { }

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		final int priorAt = java.util.Arrays.asList(args).indexOf("--prior");
		final int currentEnd = priorAt < 0 ? args.length : priorAt;
		if (currentEnd < 6 || currentEnd % 2 != 0 || priorAt >= 0 && (args.length < priorAt + 5 || (args.length - priorAt - 3) % 2 != 0))
		{
			throw new IllegalArgumentException("<owned run> <output> <curriculum work> <work SHA> <calibration plan> <plan SHA> "
				+ "[<native result> <result SHA>]... [--prior <bare calibration plan> <plan SHA> <native result> <result SHA> ...]");
		}
		require(args[1].matches("[a-z][a-z0-9-]{0,39}"), "owned output name");
		final long start = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path base = AcademyCampaign.plain(Path.of(args[2])), plan = AcademyCampaign.plain(Path.of(args[4]));
		final var source = AcademyCampaign.plain(base.resolve("summary.tsv"));
		require(digest(source).equals(args[3]), "pinned curriculum frontier");
		final var manifest = Files.readAllLines(source);
		require(!manifest.isEmpty() && manifest.getFirst().equals("ACADEMY_CURRICULUM_WORK/1"), "original curriculum schema");
		final var sealed = AcademyBasicCalibration072.readPlan(plan, args[5]);
		final String environment = entry(sealed.fields(), "nativeEnvironment");
		require(entry(sealed.fields(), "curriculumSha").equals(args[3]) && entry(sealed.fields(), "scope").equals(HIT)
			&& entry(sealed.fields(), "discoverySha").equals(entry(manifest, "planSha")) && sealed.index().equals(entry(manifest, "index"))
			&& environment.equals(entry(manifest, "sharedStockHitEngineStockGeo")), "same sealed evidence scope and original curriculum");
		final var evidence = new TreeMap<String, Evidence>();
		if (args.length > 6)
		{
			final Path stock = AcademyCampaign.plain(Path.of("."));
			final String[] env = environment.split("\t", -1);
			require(stock.startsWith(root) && !stock.equals(root) && env.length == 3 && env[0].equals(AcademyKnowledge.enginePin())
				&& env[1].equals(AcademyKnowledge.stockPin(stock, true)), "pinned isolated stock for numerical replay");
			for (int i = 6; i < currentEnd; i += 2)
			{
				final Evidence result = AcademyBasicCalibration072.readEvidence(sealed, Path.of(args[i]), args[i + 1]);
				require(evidence.putIfAbsent(result.unit(), result) == null, "one independent result per calibration unit");
			}
		}
		final var scheduledUnits = new TreeMap<String, Integer>();
		final var hitWork = members(sealed, scheduledUnits);
		if (priorAt >= 0)
		{
			final var prior = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[priorAt + 1])), args[priorAt + 2]);
			require(sealed.conditionalStatus() && !prior.conditionalStatus() && sealed.index().equals(prior.index())
				&& sealed.sample() == prior.sample() && environment.equals(entry(prior.fields(), "nativeEnvironment"))
				&& args[3].equals(entry(prior.fields(), "curriculumSha"))
				&& entry(sealed.fields(), "discoverySha").equals(entry(prior.fields(), "discoverySha")), "same earlier bare calibration domain");
			final var priorScheduled = new TreeMap<String, Integer>();
			final var before = members(prior, priorScheduled);
			require(before.size() == hitWork.size() && before.entrySet().stream()
				.filter(item -> item.getValue().route() != Route.NATIVE_SETUP_REQUIRED)
				.allMatch(item -> item.getValue().equals(hitWork.get(item.getKey()))), "unchanged earlier bare calibration membership");
			for (int i = priorAt + 3; i < args.length; i += 2)
			{
				final Evidence result = AcademyBasicCalibration072.readEvidence(prior, Path.of(args[i]), args[i + 1]);
				require(priorScheduled.getOrDefault(result.unit(), 0).equals(scheduledUnits.get(result.unit()))
					&& evidence.putIfAbsent(result.unit(), result) == null, "earlier proof for unchanged bare family");
			}
		}
		require(scheduledUnits.keySet().containsAll(evidence.keySet()), "no native result outside scheduled scope");
		final Path out = root.resolve(args[1]);
		Files.createDirectory(out);
		final var counts = new java.util.EnumMap<Route, Integer>(Route.class);
		final var seen = new HashSet<String>();
		int holdouts = 0;
		try (var in = reader(table(base, manifest, MAP));
			var map = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
				Files.newOutputStream(out.resolve(MAP), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			header(in, WORK_COLUMNS);
			map.write(String.join("\t", WORK_COLUMNS) + "\thitCalibrationUnit\thitCalibrationWork\thitCalibrationEvidenceSha\n");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == WORK_COLUMNS.length && seen.add(f[0]), "unique original curriculum row");
				if (f[3].equals("true")) { holdouts++; }
				final HitWork item = hitWork.remove(f[0]);
				require((item != null) == f[6].equals(HIT), "exact hit obligation membership");
				if (item == null)
				{
					map.write(line + "\t-\t-\t-\n");
					continue;
				}
				require(f[3].equals("false") && f[1].equals(item.fixture()), "same original non-holdout fixture");
				final Evidence proof = item.route() == Route.PENDING_INDEPENDENT_PHASES ? evidence.get(item.unit()) : null;
				final Route route = proof == null ? item.route()
					: proof.gate() == Gate.MATCHED_RESERVED_SAMPLE ? Route.FAMILY_CALIBRATED : Route.FAMILY_NEEDS_NATIVE_FALLBACK;
				counts.merge(route, 1, Integer::sum);
				map.write(line + "\t" + item.unit() + "\t" + route + "\t" + (proof == null ? "-" : proof.pin()) + "\n");
			}
		}
		require(hitWork.isEmpty() && seen.size() == 319108 && holdouts == 26, "full original frontier and immutable holdouts");
		writeQueue(out, scheduledUnits, evidence);
		final long pending = scheduledUnits.keySet().stream().filter(unit -> !evidence.containsKey(unit)).count();
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, "ACADEMY_BASIC_CALIBRATION_FRONTIER/1");
			row(summary, "sourceCurriculumSha", args[3]);
			row(summary, "calibrationPlanSha", sealed.pin());
			if (priorAt >= 0) { row(summary, "earlierBareCalibrationPlanSha", args[priorAt + 2]); }
			row(summary, "index", sealed.index());
			row(summary, "originalDrivers", seen.size());
			row(summary, "originalIndependentHoldouts", holdouts);
			row(summary, "actuallyClosedAtAcceptedBoundary", entry(manifest, "actuallyClosedAtAcceptedBoundary"));
			row(summary, "stockNumericDriversWithGuards", entry(manifest, "distinctDriversWithConditionalNumericWork"));
			row(summary, "originalDiscoveryStartsRemaining", entry(manifest, "exactDiscoveryStartsRemaining"));
			for (Route route : Route.values()) { row(summary, "hitCalibrationDrivers", route, counts.getOrDefault(route, 0)); }
			row(summary, "nativeCalibrationAttemptsObserved", evidence.values().stream().mapToInt(Evidence::attempts).sum());
			row(summary, "nativeCalibrationScopesStillScheduled", pending);
			row(summary, "nativeCalibrationJobsIfPendingEligible", 3 * sealed.sample() * pending);
			row(summary, "nativeCalibrationAttemptCapForPendingScopes", 3 * sealed.attempts() * pending);
			row(summary, "nativeCalibrationFallbackJobs", "UNKNOWN");
			row(summary, "qualifiedDriverClosures", 0);
			row(summary, "verifiedRows", 0);
			row(summary, "estimatedFullCourseETA", "UNAVAILABLE");
			row(summary, "fileSha256", MAP, digest(out.resolve(MAP)));
			row(summary, "fileSha256", "hit-calibration-queue.tsv", digest(out.resolve("hit-calibration-queue.tsv")));
		}
		System.out.printf("ACADEMY_BASIC_CALIBRATION_FRONTIER drivers=%d observed=%d queued=%d calibrated=%d fallback=%d elapsedNs=%d%n", seen.size(),
			evidence.size(), pending, counts.getOrDefault(Route.FAMILY_CALIBRATED, 0), counts.getOrDefault(Route.FAMILY_NEEDS_NATIVE_FALLBACK, 0),
			System.nanoTime() - start);
	}

	private static Map<String, HitWork> members(AcademyBasicCalibration072.SealedPlan plan, Map<String, Integer> scheduled) throws IOException
	{
		final var members = new HashMap<String, HitWork>();
		try (var in = reader(table(plan.path(), plan.fields(), AcademyBasicCalibration072.MEMBERS)))
		{
			header(in, "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5 && f[4].equals("KEEP_ORIGINAL") && f[2].matches("[a-f0-9]{64}"), "original hit mapping");
				final Route route = Route.valueOf(f[3]);
				require(route == Route.PENDING_INDEPENDENT_PHASES || route == Route.NATIVE_SETUP_REQUIRED || route == Route.KEEP_ORIGINAL,
					"calibration proposal contains no admitted result");
				require(members.putIfAbsent(f[1], new HitWork(f[0], f[2], route)) == null, "unique hit obligation");
				if (route == Route.PENDING_INDEPENDENT_PHASES) { scheduled.merge(f[0], 1, Integer::sum); }
			}
		}
		require(members.size() == Integer.parseInt(entry(plan.fields(), "hitMembers"))
			&& scheduled.size() == Integer.parseInt(entry(plan.fields(), "hitUnitsWithIndependentRequests"))
			&& scheduled.values().stream().mapToInt(Integer::intValue).sum()
				== Integer.parseInt(entry(plan.fields(), "hitMembersWithPendingFamilyCalibration")), "complete calibration mapping");
		return members;
	}

	private static void writeQueue(Path out, Map<String, Integer> scheduled, Map<String, Evidence> evidence) throws IOException
	{
		try (var queue = writer(out.resolve("hit-calibration-queue.tsv")))
		{
			row(queue, "scope", "driverCount", "status", "nativeAttempts", "phasesPassed", "resultSha");
			for (var unit : scheduled.entrySet())
			{
				final Evidence proof = evidence.get(unit.getKey());
				if (proof == null) { row(queue, unit.getKey(), unit.getValue(), "PENDING", 0, 0, "-"); }
				else { row(queue, unit.getKey(), unit.getValue(), proof.gate(), proof.attempts(), proof.phasesPassed(), proof.pin()); }
			}
		}
	}

	private AcademyBasicCalibrationFrontier072() { }
}
