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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.SealedPlan;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicHitWork072.Branch;

/** Stratifies independent observations for the same conditional native roll law. */
public final class AcademyRollLawPlan072
{
	static final String SCOPES = "launchLawCondition";
	static final String[] REQUEST_COLUMNS = { "scope", "phase", "attempt", "driver", "fixture", "condition" };
	private static final String[] MEMBER_COLUMNS = { "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations" };
	private static final String PENDING = "PENDING_INDEPENDENT_PHASES";
	private static final String PREPARED = "prepared-ranks.tsv.gz";

	public static void main(String[] args) throws IOException
	{
		require(args.length >= 6 && args.length <= 8 && Boolean.getBoolean("phantom.academy.standalone")
			&& args[1].matches("[a-z][a-z0-9-]{0,39}"), "<owned run> <output> <joint plan> <SHA> <condition> <condition>...");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var source = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[2])), args[3]);
		final var conditions = new TreeSet<>(Arrays.asList(args).subList(4, args.length));
		require(source.joint() && source.conditions().isEmpty() && conditions.size() == args.length - 4, "independent source conditions");
		final String law = law(conditions);
		final var schedules = schedules(source, conditions);
		final Path out = root.resolve(args[1]);
		Files.createDirectory(out);
		writeRequests(out, source, schedules, law);
		final int members = writeMembers(out, source, conditions);
		final var files = new ArrayList<>(List.of(AcademyBasicCalibration072.REQUESTS, AcademyBasicCalibration072.MEMBERS));
		if (source.prepared())
		{
			Files.copy(table(source.path(), source.fields(), PREPARED), out.resolve(PREPARED));
			files.add(PREPARED);
		}
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, source.fields().getFirst());
			for (String key : List.of("curriculumSha", source.prepared() ? "enchantWorkSha" : "discoverySha", "index",
				"nativeEnvironment", "scope", "rollCalibration", "eligibleNativeJobsPerStage", "reservedNativeJobsPerStage",
				"criticalEligibleNativeJobsPerStage", "jointAttemptCapPerStage"))
			{ row(summary, key, entry(source.fields(), key)); }
			row(summary, "calibrationTrainer", AcademyCampaign.trainerPin());
			row(summary, "inheritedHitPlanSha", source.pin());
			row(summary, "qualificationUnit", "STOCK_ROLL_LAW_ONLY");
			row(summary, "law", law);
			row(summary, "lawMembers", members);
			row(summary, "minimumObservationsPerConditionPerPhase", floor(source.sample(), conditions.size()));
			row(summary, "independentCourseHoldoutsUnchanged", AcademyProgram070.HOLDOUT_COUNT);
			row(summary, "verifiedRows", 0);
			row(summary, "qualifiedDriverClosures", 0);
			for (String condition : conditions) { row(summary, SCOPES, condition); }
			for (String file : files) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_ROLL_LAW_PLAN law=%s conditions=%d members=%d nativeAttemptCap=%d%n",
			law, conditions.size(), members, source.attempts() * Stage.values().length);
	}

	private static Map<String, Map<Stage, List<String[]>>> schedules(SealedPlan source, Set<String> conditions) throws IOException
	{
		final var schedules = new TreeMap<String, Map<Stage, List<String[]>>>();
		try (var in = reader(table(source.path(), source.fields(), AcademyBasicCalibration072.REQUESTS)))
		{
			header(in, AcademyBasicCalibration072.REQUEST_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5, "source native reservation");
				if (!conditions.contains(f[0])) { continue; }
				final var stage = Stage.valueOf(f[1]);
				schedules.computeIfAbsent(f[0], unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(stage, unused -> new ArrayList<>()).add(f);
			}
		}
		require(schedules.keySet().equals(conditions), "every condition has independent reservations");
		for (var item : schedules.entrySet()) { AcademyBasicCalibration072.requireReservations(source, item.getKey()); }
		return schedules;
	}

	private static void writeRequests(Path out, SealedPlan source, Map<String, Map<Stage, List<String[]>>> schedules, String law) throws IOException
	{
		final var ordered = new ArrayList<>(schedules.values());
		final var fixtures = new HashSet<String>();
		final var drivers = new HashSet<String>();
		try (var rows = writer(out.resolve(AcademyBasicCalibration072.REQUESTS)))
		{
			row(rows, (Object[]) REQUEST_COLUMNS);
			for (Stage stage : Stage.values())
			{
				for (int i = 0; i < source.attempts(); i++)
				{
					final var original = ordered.get((i + stage.ordinal()) % ordered.size()).get(stage).get(i / ordered.size());
					require(fixtures.add(original[4]) && drivers.add(original[3]), "separate recipes for each phase and condition");
					row(rows, law, stage, i + 1, original[3], original[4], original[0]);
				}
			}
		}
	}

	private static int writeMembers(Path out, SealedPlan source, Set<String> conditions) throws IOException
	{
		final var fields = new HashSet<String>();
		int count = 0;
		try (var in = reader(table(source.path(), source.fields(), AcademyBasicCalibration072.MEMBERS));
			var rows = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(out.resolve(
				AcademyBasicCalibration072.MEMBERS), StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8)))
		{
			header(in, MEMBER_COLUMNS);
			row(rows, (Object[]) MEMBER_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5 && f[4].equals("KEEP_ORIGINAL"), "all unmodeled obligations retained");
				if (conditions.contains(f[0]) && f[3].equals(PENDING))
				{
					require(fields.add(f[1]), "disjoint original membership");
					row(rows, line);
					count++;
				}
			}
		}
		require(count > 0, "nonempty model members");
		return count;
	}

	static String law(Set<String> conditions) throws IOException
	{
		require(conditions.size() >= 2 && conditions.size() <= 4, "independent law conditions");
		final var branches = new HashSet<Branch>();
		for (String condition : conditions)
		{
			require(candidate(condition), "ordinary launch owner and first roll");
			branches.add(Branch.valueOf(condition.split("/", 2)[0]));
		}
		require(branches.size() == 1, "same native launch dispatch branch");
		return branches.iterator().next() + "/STOCK_FIRST_OWNER_ROLL";
	}

	static boolean candidate(String condition)
	{
		return condition.matches("(SIMPLE|DUAL|BOW|CROSSBOW)/[op]/(SOLO|PARTY)/ordinary/[A-Z_]+(/[A-Z_]+)?");
	}

	static int floor(int sample, int conditions) { return sample / (2 * conditions); }

	private AcademyRollLawPlan072() { }
}
