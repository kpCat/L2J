package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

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

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Price the complete opening observation of a passive family, keeping all other products in their original lanes. */
public final class AcademyPassiveFamily072
{
	private static final String WORK = "work-by-driver.tsv.gz";
	private static final String EXACT = "EXACT_NATIVE_DISCOVERY";
	private static final String SCHEMA = "ACADEMY_PASSIVE_FAMILY_WORK/1";
	private static final int DRIVERS = 319108;
	private static final int HOLDOUTS = 26;
	private record Member(Objective objective, Recipe recipe, AcademyPassiveExact072.Projection projection, String family) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			compile(args);
			exit = 0;
		}
		catch (Exception | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void compile(String[] args) throws Exception
	{
		require(args.length == 9 && Boolean.getBoolean("phantom.academy.standalone") && args[1].matches("[a-z][a-z0-9-]{0,39}"),
			"passive family <owned run> <output> <catalogue> <catalogue SHA> <remaining work> <work SHA> <programme> <owned geo> <prepared plan>");
		final long started = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path output = root.resolve(args[1]);
		require(!Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS), "new passive work destination");
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[7]));
		final Path catalogue = AcademyCampaign.plain(Path.of(args[2])), source = AcademyCampaign.plain(Path.of(args[4]));
		final var cat = manifest(catalogue, args[3], "ACADEMY_FACTORIZED_PLAN/25");
		final var work = manifest(source, args[5], "ACADEMY_PREPARED_HIT_FRONTIER/1");
		final var prepared = manifest(Path.of(args[8]), field(work, "preparedHitPlanSha"), "ACADEMY_PREPARED_HIT_CALIBRATION/1");
		final var programme = AcademyCampaign.plain(Path.of(args[6]));
		final String index = field(work, "index");
		final String engine = AcademyKnowledge.enginePin(), data = AcademyKnowledge.stockPin(stock, true);
		final String geometry = field(cat, "ordinaryGeometryGeo");
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo)
			&& field(prepared, "nativeEnvironment").equals(String.join("\t", engine, data, geometry))
			&& field(prepared, "index").equals(index)
			&& AcademyOrdinaryGeometry.fingerprint(geo).equals(geometry)
			&& digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index)
			&& field(Files.readAllLines(table(catalogue, cat, "workload.tsv")), "acceptedIndexSha256").equals(index),
			"same stock, engine, geometry and baseline");

		final var placements = AcademyPassiveWork072.readGeometry(table(catalogue, cat, AcademyOrdinaryGeometry.FILE),
			field(cat, "engine"), field(cat, "stock"), geometry, index);
		final var candidates = candidates(catalogue, cat, placements);
		final Set<String> accepted = AcademyProgram070.observedDriversAt(programme, index);
		final int alreadyObserved = candidates.size();
		candidates.keySet().removeAll(accepted);
		final int preserved = alreadyObserved - candidates.size();
		final var groups = new TreeMap<String, List<Member>>();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var idle = AcademyActors.idleBaseline();
		final long modelStarted = System.nanoTime();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> candidates.containsKey(o.id()), (objective, recipe) ->
		{
			final String fixture = candidates.remove(objective.id());
			if (fixture == null) { return; }
			require(fixture.equals(objective.fixturePin()) && recipe != null, "same passive original fixture");
			if (!objective.selector().isEmpty() || !AcademyFactorizedPlan.passiveFixture(objective, recipe) || recipe.setup().left().getFirst().gear() != null
				|| !recipe.loadout().equals("ordinary")) { return; }
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			final String dependency = AcademyPassiveStats.bookObservation(rank);
			if (dependency.isEmpty()) { return; }
			try
			{
				final var estimate = AcademyPassiveExact072.predict(recipe, objective, rank);
				if (estimate == null || estimate.day() == null || !estimate.day().equals(estimate.night())
					|| !estimate.day().observer().startsWith("CLASS_BOOK/")) { return; }
				final String family = objective.domain() + "/" + dependency;
				groups.computeIfAbsent(family, unused -> new ArrayList<>()).add(new Member(objective, recipe, estimate.day(), family));
			}
			catch (Exception failure) { throw new IOException("Passive family evaluation " + objective.id(), failure); }
		});
		AcademyActors.requireIdle(idle);
		require(candidates.isEmpty() && index.equals(baseline.index()), "all candidate fixtures evaluated against one boundary");
		final long modelNanos = System.nanoTime() - modelStarted;
		Files.createDirectory(output);
		final var selected = new ArrayList<Member>();
		final var edges = new TreeMap<String, List<Member>>();
		final var order = Comparator.comparingInt((Member m) -> m.recipe().level()).thenComparing(m -> m.objective().id());
		for (var entry : groups.entrySet())
		{
			final var changing = entry.getValue().stream().filter(AcademyPassiveFamily072::changes).sorted(order).toList();
			if (changing.isEmpty()) { continue; }
			final var first = changing.getFirst();
			final var last = changing.reversed().stream().filter(m -> m.recipe().leftClasses()[0] != first.recipe().leftClasses()[0]
				&& m.objective().first() != first.objective().first() && m.recipe().level() != first.recipe().level()).findFirst();
			if (last.isEmpty()) { continue; }
			edges.put(entry.getKey(), List.of(first, last.orElseThrow()));
			selected.addAll(edges.get(entry.getKey()));
		}
		final Path reservation = output.resolve("reserved.tsv");
		try (var out = writer(reservation))
		{
			row(out, SCHEMA, index, args[3], args[5], engine, data, geometry, AcademyCampaign.trainerPin());
			row(out, "family", "driver", "fixture", "role");
			for (var entry : edges.entrySet())
			{
				final var first = entry.getValue().getFirst();
				final var last = entry.getValue().getLast();
				row(out, entry.getKey(), first.objective().id(), first.objective().fixturePin(), "REPRESENTATIVE");
				row(out, entry.getKey(), last.objective().id(), last.objective().fixturePin(), "INDEPENDENT_BOUNDARY");
			}
		}
		final var matches = new HashMap<String, Integer>();
		final Path nativeWork = output.resolve("native.tsv");
		try (var out = writer(nativeWork))
		{
			row(out, SCHEMA, digest(reservation));
			row(out, "family", "driver", "fixture", "outcome", "components", "matched", "sceneNanos");
			for (var member : selected)
			{
				final long begin = System.nanoTime();
				final var observed = AcademyScenario066.runBootstrapped(member.recipe(), member.objective(), 0, AcademyKnowledge.empty(),
					() -> false, true);
				final var components = observed.outcome().equals("MEASURED") && observed.opening() != null
					? AcademyAdaptivePlanner.componentValues(member.objective(), observed) : Map.<String, Double>of();
				final var rules = AcademyStockDebit071.Rules.NONE.withPassiveWitnesses();
				final boolean matched = observed.outcome().equals("MEASURED") && !components.isEmpty()
					&& components.entrySet().stream().allMatch(e -> !rules.proof(member.objective(), observed, e.getKey(), e.getValue()).isEmpty());
				if (matched) { matches.merge(member.family(), 1, Integer::sum); }
				row(out, member.family(), member.objective().id(), member.objective().fixturePin(), observed.outcome(), components.size(),
					matched, System.nanoTime() - begin);
				AcademyActors.requireIdle(idle);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		final var proved = new HashMap<String, Member>();
		for (var group : groups.entrySet())
		{
			if (matches.getOrDefault(group.getKey(), 0) != 2) { continue; }
			for (var member : group.getValue())
			{
				if (changes(member)) { proved.put(member.objective().id(), member); }
			}
		}
		writeWork(output, source, work, catalogue, cat, proved, baseline, modelNanos, selected.size(), preserved, started);
	}

	private static boolean changes(Member member)
	{
		final var contrast = member.projection().contrast();
		return !contrast.without().equals(contrast.with());
	}

	private static Map<String, String> candidates(Path catalogue, List<String> manifest, Set<String> placements) throws IOException
	{
		final var result = new HashMap<String, String>();
		try (var in = reader(table(catalogue, manifest, "drivers.tsv.gz")))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("	", -1);
				require(f.length == 14, "passive family driver columns");
				if (f[5].equals("ACTION") && f[6].equals(f[7]) && placements.contains(f[13])
					&& f[11].equals("NATIVE_DISCOVER_AND_QUALIFY") && f[10].contains("PASSIVE_STATS")
					&& (f[12].startsWith("o/1x1/") || f[12].startsWith("p/1x1/")))
				{ require(result.putIfAbsent(f[0], f[1]) == null, "unique passive family candidate"); }
			}
		}
		return result;
	}

	private static void writeWork(Path output, Path source, List<String> work, Path catalogue, List<String> cat, Map<String, Member> proved,
		AcademyProgram070.PlanBaseline baseline, long modelNanos, int nativeChecks, int preserved, long started) throws IOException
	{
		final var holdouts = new HashSet<String>();
		try (var in = reader(table(catalogue, cat, "holdout-references.tsv")))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("	", -1);
				require(f.length == 2 && holdouts.add(f[0]), "original holdout");
			}
		}
		require(holdouts.size() == HOLDOUTS, "original holdout count");
		final var seen = new HashSet<String>();
		final int model = proved.size();
		final int successfulCycleJobs = 3 * AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT);
		int before = 0, removed = 0;
		try (var in = reader(table(source, work, WORK));
			var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(output.resolve(WORK),
				StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			final String columns = in.readLine();
			require(columns != null && columns.startsWith("driver	fixture	originalRequirement	independentBlind	family	nextWork	")
				&& columns.endsWith("	preparedEvidenceSha"), "complete prepared work columns");
			row(out, columns, "passiveOpeningWork", "passiveFamily", "passiveStockInput", "passiveValues");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("	", -1);
				require(f.length == 18 && seen.add(f[0]) && f[3].equals(Boolean.toString(holdouts.remove(f[0]))), "unchanged driver and holdout");
				if (f[5].equals(EXACT)) { before++; }
				final var member = proved.remove(f[0]);
				if (member == null) { row(out, line, "KEEP_ORIGINAL", "-", "-", "-"); continue; }
				require(f[1].equals(member.objective().fixturePin()) && f[2].equals("NATIVE_DISCOVER_AND_QUALIFY") && f[3].equals("false"),
					"passive proofs cannot affect an independent phase or different fixture");
				if (f[5].equals(EXACT)) { removed++; }
				final var projection = member.projection();
				final var values = new AcademyPassiveStats.FixtureResult("MODEL", projection.equipment(), 0, projection.contrast());
				row(out, line, "MODEL_ON_PREPARED_BOOK_AND_PAPERDOLL", member.family(), projection.equipment(), values.values());
			}
		}
		require(seen.size() == DRIVERS && holdouts.isEmpty() && proved.isEmpty(), "complete per-driver work partition");
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "index", baseline.index());
			row(out, "originalDrivers", DRIVERS);
			row(out, "originalIndependentHoldouts", HOLDOUTS);
			row(out, "actuallyClosedAtAcceptedBoundary", baseline.closed());
			row(out, "candidatesWithAcceptedNativeStatePreserved", preserved);
			row(out, "exactNativeDiscoveryBefore", before);
			row(out, "exactNativeDiscoveryAfterConditionalOnPreparedInputs", before - removed);
			row(out, "newExactDiscoveryStartsReplaced", removed);
			row(out, "modelOpeningObservations", model);
			row(out, "nativeFamilyChecksExecuted", nativeChecks);
			row(out, "exactPassiveSuccessfulCycleScenarioNativeJobs", (long) model * successfulCycleJobs);
			row(out, "exactPassiveSuccessfulFollowupScenarioNativeJobs", (long) model * (successfulCycleJobs - 1));
			row(out, "familyOpeningScenarioNativeJobs", nativeChecks);
			row(out, "familyOpeningScenarioModelEvaluations", model);
			row(out, "fullQualifiedCourseWork", "UNKNOWN");
			row(out, "modelPreparationAndEvaluationNanos", modelNanos);
			row(out, "verifiedRows", 0);
			row(out, "qualificationAndBlindCredit", 0);
			row(out, "fullCourseEta", "UNAVAILABLE");
			for (String file : List.of(WORK, "reserved.tsv", "native.tsv"))
			{ row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		System.out.printf("ACADEMY_PASSIVE_FAMILY model=%d native=%d exactBefore=%d exactAfter=%d elapsedNs=%d%n",
			model, nativeChecks, before, before - removed, System.nanoTime() - started);
	}

	private static List<String> manifest(Path root, String pin, String schema) throws IOException
	{
		final var file = AcademyCampaign.plain(root.resolve("summary.tsv"));
		require(digest(file).equals(pin), "exact passive family input summary");
		final var rows = Files.readAllLines(file);
		require(!rows.isEmpty() && rows.getFirst().equals(schema), "passive family source schema");
		return rows;
	}

	private static String field(List<String> rows, String name) throws IOException { return AcademyDiscoveryProbe072.entry(rows, name); }

	private AcademyPassiveFamily072() { }
}
