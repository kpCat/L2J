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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Evidence;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.SealedPlan;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;

/** Reserves independent hit observations after a lawful prepared rank, over the existing complete work map. */
public final class AcademyPreparedHitWork072
{
	private static final String WORK = "work-by-driver.tsv.gz";
	private static final String RANKS = "prepared-ranks.tsv.gz";
	private static final String PENDING = "PENDING_INDEPENDENT_PHASES";
	private static final String RETAIN = "KEEP_ORIGINAL";
	private static final String STARTING_STATE = "CONDITIONED_COMBAT_CANDIDATE";
	private record Member(String id, String fixture, String launch, String ranks, int level, int distance) { }
	private record Selection(Member member, int statuses, int rank, String scope) { }

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		if (args.length == 8 && args[0].equals("--plan")) { plan(args); }
		else if (args.length >= 7 && args.length % 2 != 0 && args[0].equals("--resolve")) { resolve(args); }
		else
		{
			throw new IllegalArgumentException("--plan <owned run> <output> <earlier hit plan> <SHA> <enchant work> <SHA> <programme>"
				+ " | --resolve <owned run> <output> <prepared hit plan> <SHA> <enchant work> <SHA> [<contrast> <SHA>]...");
		}
	}

	private static void plan(String[] args) throws Exception
	{
		final long start = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path source = AcademyCampaign.plain(Path.of(args[5]));
		final var old = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[3])), args[4]);
		final var manifest = manifest(source, args[6]);
		final var env = entry(old.fields(), "nativeEnvironment").split("\t", -1);
		require(old.conditionalStatus() && old.index().equals(entry(manifest, "index")) && env.length == 3
			&& env[0].equals(entry(manifest, "engine")) && env[1].equals(entry(manifest, "stock")), "same sealed hit and acquisition laws");
		final var members = new HashMap<String, Member>();
		int drivers = 0, holdouts = 0;
		try (var input = reader(table(source, manifest, WORK)))
		{
			checkHeader(input.readLine());
			for (String line; (line = input.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 15, "unchanged acquisition work schema");
				drivers++;
				if (f[3].equals("true")) { holdouts++; }
				if (!f[6].equals("CONDITIONAL_HIT_THRESHOLD") || !f[10].equals("NATIVE_SETUP_REQUIRED") || !f[14].equals(STARTING_STATE))
				{ continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(f[3].equals("false") && f[1].equals(objective.fixturePin()) && objective.blindFixturePin().isEmpty()
					&& AcademyBasicAttackModel.directDriver(objective), "only original non-holdout attack hit work");
				require(members.putIfAbsent(f[0], new Member(f[0], f[1], f[9], f[12], objective.level(), objective.distance())) == null,
					"unique prepared chance obligation");
			}
		}
		require(drivers == 319108 && holdouts == 26 && !members.isEmpty(), "full source scope and independent holdouts");
		final var groups = new TreeMap<String, List<Selection>>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[7]), objective -> members.containsKey(objective.id()), (objective, recipe) ->
		{
			final var member = members.get(objective.id());
			if (member == null) { return; }
			require(recipe != null && !recipe.holdout() && member.fixture().equals(Job.fixturePin(recipe)) && objective.matchesFixture(recipe),
				"unchanged preparation recipe");
			final String family = scope(member.launch(), recipe);
			require(!family.isEmpty(), "source has an explicit enchanted status");
			final int rank = recipe.setup().statuses().stream().filter(status -> status.acquire() && status.rank() >= 100)
				.mapToInt(AcademyScenarioSpec.Status::rank).max().orElseThrow();
			groups.computeIfAbsent(family, unused -> new ArrayList<>()).add(new Selection(member, recipe.setup().statuses().size(), rank, family));
		});
		require(accepted.index().equals(old.index()) && groups.values().stream().mapToInt(List::size).sum() == members.size(),
			"every proposed rank and fixture accounted for");

		final Path out = named(root, args[2]);
		Files.createDirectory(out);
		final int required = old.attempts() * Stage.values().length;
		int units = 0, scheduled = 0;
		try (var requests = writer(out.resolve(AcademyBasicCalibration072.REQUESTS)); var rankRows = compressed(out.resolve(RANKS));
			var membership = compressed(out.resolve(AcademyBasicCalibration072.MEMBERS)); var families = writer(out.resolve("families.tsv")))
		{
			row(requests, (Object[]) AcademyBasicCalibration072.REQUEST_COLUMNS);
			row(membership, "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations");
			row(rankRows, "driver", "initialRanks");
			row(families, "scope", "drivers", "eligiblePerPhase", "attemptCapPerPhase", "route");
			for (var group : groups.entrySet())
			{
				final var fixtures = new HashSet<String>();
				final var candidates = group.getValue().stream().sorted(Comparator.comparingInt(Selection::statuses)
					.thenComparingInt(Selection::rank).thenComparingInt(s -> s.member().level()).thenComparingInt(s -> s.member().distance())
					.thenComparing(s -> s.member().id())).filter(s -> fixtures.add(s.member().fixture())).toList();
				final boolean ready = candidates.size() >= required;
				if (ready)
				{
					units++;
					scheduled += group.getValue().size();
					for (int i = 0; i < required; i++)
					{
						final int quantile = i * 37 % required;
						final var item = candidates.get((int) ((2L * quantile + 1) * candidates.size() / (2 * required)));
						row(requests, item.scope(), Stage.values()[i % Stage.values().length], 1 + i / Stage.values().length,
							item.member().id(), item.member().fixture());
						row(rankRows, item.member().id(), item.member().ranks());
					}
				}
				row(families, group.getKey(), group.getValue().size(), ready ? old.sample() : 0, ready ? old.attempts() : 0, ready ? PENDING : RETAIN);
				for (var item : group.getValue())
				{ row(membership, item.scope(), item.member().id(), item.member().fixture(), ready ? PENDING : RETAIN, RETAIN); }
			}
		}
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, AcademyBasicCalibration072.PREPARED_SCHEMA);
			row(summary, "earlierCalibrationSha", old.pin());
			row(summary, "curriculumSha", entry(old.fields(), "curriculumSha"));
			row(summary, "enchantWorkSha", args[6]);
			row(summary, "index", old.index());
			row(summary, "nativeEnvironment", entry(old.fields(), "nativeEnvironment"));
			row(summary, "calibrationTrainer", AcademyCampaign.trainerPin());
			row(summary, "originalDrivers", drivers);
			row(summary, "originalIndependentHoldouts", holdouts);
			row(summary, "preparedHitMembers", members.size());
			row(summary, "eligibleNativeJobsPerStage", old.sample());
			row(summary, "reservedNativeJobsPerStage", old.attempts());
			row(summary, "preparedHitMembersScheduled", scheduled);
			row(summary, "preparedHitMembersKeepingOriginal", members.size() - scheduled);
			row(summary, "scheduledFamilies", units);
			row(summary, "nativeJobsIfEveryAttemptEligible", units * old.sample() * Stage.values().length);
			row(summary, "nativeAttemptCap", units * required);
			row(summary, "qualifiedDriverClosures", 0);
			row(summary, "verifiedRows", 0);
			for (String file : List.of(AcademyBasicCalibration072.REQUESTS, AcademyBasicCalibration072.MEMBERS, RANKS, "families.tsv"))
			{ row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_PREPARED_HIT_WORK drivers=%d members=%d scheduled=%d families=%d elapsedNs=%d%n",
			drivers, members.size(), scheduled, units, System.nanoTime() - start);
	}

	static String scope(String launch, Recipe recipe)
	{
		final var setup = recipe.setup();
		if (setup == null || setup.statuses().stream().noneMatch(s -> s.acquire() && s.rank() >= 100)) { return ""; }
		if (!setup.linkedActors().isEmpty()) { return launch + "/PREPARED_LINKED"; }
		if (setup.statuses().size() != 1) { return launch + "/PREPARED_MULTIPLE"; }
		final var status = setup.statuses().getFirst();
		if (status.source() == status.recipient()) { return launch + "/PREPARED_SELF"; }
		final int left = setup.left().size(), players = left + setup.right().size();
		final boolean allies = status.recipient() < players && (status.source() < left) == (status.recipient() < left);
		return launch + (allies ? "/PREPARED_ALLY" : "/PREPARED_OPPONENT");
	}

	static Map<String, String> inputs(SealedPlan plan, Set<String> ids) throws IOException
	{
		final var ranks = new HashMap<String, String>();
		try (var in = reader(table(plan.path(), plan.fields(), RANKS)))
		{
			header(in, "driver", "initialRanks");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2, "sealed prepared ranks");
				if (ids.contains(f[0])) { require(ranks.putIfAbsent(f[0], f[1]) == null, "one initial state per reserved fixture"); }
			}
		}
		require(ranks.keySet().equals(ids), "every reservation has initial ranks");
		return ranks;
	}

	private static void resolve(String[] args) throws Exception
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1])), out = named(root, args[2]);
		final Path source = AcademyCampaign.plain(Path.of(args[5]));
		final var plan = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(Path.of(args[3])), args[4]);
		final var manifest = manifest(source, args[6]);
		require(plan.prepared() && plan.index().equals(entry(manifest, "index")) && args[6].equals(entry(plan.fields(), "enchantWorkSha")),
			"original acquisition frontier");
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && AcademyKnowledge.enginePin().equals(entry(manifest, "engine"))
			&& AcademyKnowledge.stockPin(stock, true).equals(entry(manifest, "stock")), "exact isolated evaluator");
		final var proofs = new HashMap<String, Evidence>();
		for (int i = 7; i < args.length; i += 2)
		{
			final var evidence = AcademyBasicCalibration072.readEvidence(plan, Path.of(args[i]), args[i + 1]);
			require(proofs.putIfAbsent(evidence.unit(), evidence) == null, "one independent result per prepared scope");
		}
		final var memberRows = new HashMap<String, String[]>();
		try (var in = reader(table(plan.path(), plan.fields(), AcademyBasicCalibration072.MEMBERS)))
		{
			header(in, "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 5 && f[4].equals(RETAIN) && memberRows.putIfAbsent(f[1], f) == null, "one candidate, other work preserved");
			}
		}
		final var observed = new HashSet<String>();
		final var counts = new TreeMap<String, Integer>();
		final var remainingUnits = new HashSet<String>();
		Files.createDirectory(out);
		int drivers = 0, holdouts = 0;
		try (var in = reader(table(source, manifest, WORK)); var rows = compressed(out.resolve(WORK)))
		{
			final String fields = in.readLine();
			checkHeader(fields);
			row(rows, fields, "preparedHitScope", "preparedHitWork", "preparedEvidenceSha");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 15, "original work row");
				drivers++;
				if (f[3].equals("true")) { holdouts++; }
				final var prepared = memberRows.remove(f[0]);
				if (prepared == null) { row(rows, line, "-", "-", "-"); continue; }
				require(prepared[2].equals(f[1]) && f[3].equals("false") && f[10].equals("NATIVE_SETUP_REQUIRED") && f[14].equals(STARTING_STATE),
					"no change to earlier positive or negative proof");
				final boolean pending = prepared[3].equals(PENDING);
				final var proof = pending ? proofs.get(prepared[0]) : null;
				if (proof != null) { observed.add(prepared[0]); }
				else if (pending) { remainingUnits.add(prepared[0]); }
				final String route = proof == null ? prepared[3]
					: proof.gate() == Gate.MATCHED_RESERVED_SAMPLE ? "CONDITIONAL_LAUNCH_CALIBRATED" : "ORIGINAL_NATIVE_FALLBACK";
				counts.merge(route, 1, Integer::sum);
				row(rows, line, prepared[0], route, proof == null ? "-" : proof.pin());
			}
		}
		require(memberRows.isEmpty() && observed.equals(proofs.keySet()) && drivers == 319108 && holdouts == 26,
			"whole catalogue, disjoint prepared proof and unchanged original holdouts");
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, "ACADEMY_PREPARED_HIT_FRONTIER/1");
			row(summary, "enchantWorkSha", args[6]);
			row(summary, "preparedHitPlanSha", plan.pin());
			row(summary, "index", plan.index());
			row(summary, "originalDrivers", drivers);
			row(summary, "originalIndependentHoldouts", holdouts);
			for (var total : counts.entrySet()) { row(summary, "preparedHitDrivers", total.getKey(), total.getValue()); }
			row(summary, "nativeAttemptsObserved", proofs.values().stream().mapToInt(Evidence::attempts).sum());
			row(summary, "nativeFamiliesPending", remainingUnits.size());
			row(summary, "eligibleNativeJobsPending", remainingUnits.size() * plan.sample() * Stage.values().length);
			row(summary, "nativeAttemptCapPending", remainingUnits.size() * plan.attempts() * Stage.values().length);
			row(summary, "qualifiedDriverClosures", 0);
			row(summary, "verifiedRows", 0);
			row(summary, "fileSha256", WORK, digest(out.resolve(WORK)));
		}
		System.out.printf("ACADEMY_PREPARED_HIT_FRONTIER drivers=%d observed=%d pending=%d work=%s%n", drivers, observed.size(), remainingUnits.size(), counts);
	}

	private static List<String> manifest(Path path, String pin) throws IOException
	{
		final Path summary = AcademyCampaign.plain(path.resolve("summary.tsv"));
		require(digest(summary).equals(pin), "sealed enchant work");
		final var fields = Files.readAllLines(summary);
		require(!fields.isEmpty() && fields.getFirst().equals("ACADEMY_ENCHANT_WORK/1"), "enchant work format");
		return fields;
	}

	private static void checkHeader(String header) throws IOException
	{
		require(header != null && header.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\t")
			&& header.endsWith("\tacquisitionInputs\tacquisitionWork\tcombatAfterRank"), "enchant work columns");
	}

	private static Path named(Path root, String name) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}"), "owned output name");
		return root.resolve(name);
	}

	private static BufferedWriter compressed(Path file) throws IOException
	{
		return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8));
	}

	private AcademyPreparedHitWork072() { }
}
