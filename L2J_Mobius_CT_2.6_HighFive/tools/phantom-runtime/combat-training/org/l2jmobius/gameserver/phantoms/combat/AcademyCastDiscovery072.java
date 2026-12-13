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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

/** Join independent, stock-derived cast facts without replacing the original native effect or decision lanes. */
final class AcademyCastDiscovery072
{
	private static final String NATIVE = "NATIVE_DISCOVER_AND_QUALIFY";
	private static final String OPEN = "STOCK_NUMERIC_WITH_NATIVE_RESIDUAL";
	private static final String RAW_CLOCK = "CAST_TO_IMPACT_MS";

	private record Original(String fixture, String requirement) { }
	private record Agenda(String opening, String scope, String residual, String acquisition, boolean blind, boolean measured) { }
	private record Schedule(String fixture, String rank, String parameter, String value) { }

	private final Map<String, Agenda> agenda;
	private final Map<String, Schedule> casts;
	private final Map<String, String> bindings;
	private final String cataloguePin;
	private final AcademyCastWork072.Work law;
	private final Map<String, Integer> routes = new TreeMap<>();
	private int sharedWithDamage;

	/** Partition the whole pinned owner-MP ledger by how the post-dispatch residual can be supplied. */
	public static void main(String[] args) throws IOException
	{
		require(args.length == 7 && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <output> <native frontier> <SHA> <catalogue> <SHA> <programme>");
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path frontier = AcademyCampaign.plain(Path.of(args[2])), catalogue = AcademyCampaign.plain(Path.of(args[4]));
		final Path programme = AcademyCampaign.plain(Path.of(args[6]));
		final var front = manifest(frontier, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final var cat = manifest(catalogue, args[5], "ACADEMY_FACTORIZED_PLAN/25");
		final String index = field(front, "index");
		require(field(front, "stockCataloguePin").equals(args[5])
			&& field(front, "originalDrivers").equals(Integer.toString(AcademyProgram070.DRIVER_COUNT))
			&& field(front, "independentBlind").equals(Integer.toString(AcademyProgram070.HOLDOUT_COUNT))
			&& field(front, "acceptedNativeRowsWritten").equals("0")
			&& field(Files.readAllLines(table(catalogue, cat, "workload.tsv")), "acceptedIndexSha256").equals(index),
			"same whole native frontier and stock catalogue");
		final var observed = AcademyProgram070.observedDriversAt(programme, index);
		final var fresh = new HashSet<String>();
		try (var in = reader(table(frontier, front, "native-work.tsv.gz")))
		{
			header(in, "shard", "objective", "phase", "openingWork");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "native order shape");
				if (f[2].equals("NATIVE") && AcademyProgram070.driver(f[1]).equals(f[1]) && !observed.contains(f[1]))
				{ require(fresh.add(f[1]), "one untouched native order"); }
			}
		}
		final Path out = Files.createDirectory(owner.resolve(args[1]));
		final Path work = out.resolve("owner-mp-residual-work.tsv.gz");
		final var routed = new HashSet<String>();
		final var counts = new TreeMap<String, Integer>();
		try (var in = reader(table(catalogue, cat, "cast-work.tsv.gz"));
			var rows = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(work,
				StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8)))
		{
			header(in, "driver", "primaryFixture", "rank", "rule", "parameter", "value", "nativeWitness", "otherObligations");
			row(rows, "driver", "fixture", "rank", "work", "nativeWitness", "onWitnessRefusal", "driverCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "stock cast work shape");
				if (!f[3].equals("OWNER_CAST_MP")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(objective.fixturePin().equals(f[1]) && f[2].equals(objective.first() + ":" + objective.firstRank())
					&& AcademyOwnerMp072.residualState(objective, AcademyOwnerMp072.context(objective) + "!" + AcademyKnowledge.MP_RESIDUAL, 0)
					&& f[4].equals("STATE_DERIVED_PHASE_COSTS") && f[6].equals("FIRST_ADMITTED_OWNER_IMPACT_AND_MATCHED_MP_WRITES")
					&& f[7].equals(NATIVE) && routed.add(f[0]), "one conditional owner-MP law per fresh or historical fixture");
				final String lane = observed.contains(f[0]) ? "KEEP_NATIVE_HISTORY"
					: fresh.contains(f[0]) ? "DERIVE_FROM_ATTESTED_PHASES" : "KEEP_EXISTING_ROUTE";
				counts.merge(lane, 1, Integer::sum);
				row(rows, f[0], f[1], f[2], lane, f[6], "KEEP_ORIGINAL_NATIVE_PRODUCTS", "NONE");
			}
		}
		require(!routed.isEmpty() && digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index),
			"complete MP work on the same accepted boundary");
		final Path pending = out.resolve("summary.pending.tsv");
		try (var result = writer(pending))
		{
			row(result, "ACADEMY_OWNER_MP_RESIDUAL_PLAN/1");
			row(result, "index", index);
			row(result, "environment", field(front, "environment"));
			row(result, "trainer", AcademyCampaign.trainerPin());
			row(result, "sourceNativeFrontier", args[3]);
			row(result, "sourceCatalogue", args[5]);
			row(result, "law", AcademyOwnerMp072.RESIDUAL_SCHEMA);
			row(result, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(result, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(result, "ownerMpReferences", routed.size());
			for (var entry : counts.entrySet()) { row(result, "route", entry.getKey(), entry.getValue()); }
			row(result, "nativeJobsRemovedBeforeWitness", 0);
			row(result, "verifiedRows", 0);
			row(result, "fileSha256", work.getFileName(), digest(work));
		}
		Files.move(pending, out.resolve("summary.tsv"), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_OWNER_MP_RESIDUAL_PLAN references=%d routes=%s%n", routed.size(), counts);
	}

	private AcademyCastDiscovery072(Map<String, Agenda> agenda, Map<String, Schedule> casts, Map<String, String> bindings,
		String cataloguePin, AcademyCastWork072.Work law)
	{
		this.agenda = agenda;
		this.casts = casts;
		this.bindings = bindings;
		this.cataloguePin = cataloguePin;
		this.law = law;
	}

	static AcademyCastDiscovery072 read(Path model, List<String> source, Path cataloguePath, String cataloguePin,
		Path castProof, String proofPin) throws IOException
	{
		final Path catalogue = AcademyCampaign.plain(cataloguePath);
		final var cat = manifest(catalogue, cataloguePin, "ACADEMY_FACTORIZED_PLAN/25");
		final String index = field(source, "index");
		final String[] environment = field(source, "environment").split("\t", -1);
		final var workload = Files.readAllLines(table(catalogue, cat, "workload.tsv"));
		require(environment.length == 3 && field(workload, "acceptedIndexSha256").equals(index), "same catalogue index and environment");
		final var blind = new HashSet<String>();
		try (var in = reader(table(catalogue, cat, "holdout-references.tsv")))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2 && AcademyObjectivePlan.decode(f[0]).blindFixturePin().equals(f[1])
					&& !f[1].isEmpty() && blind.add(f[0]), "unchanged independent holdout");
			}
		}
		require(blind.size() == AcademyProgram070.HOLDOUT_COUNT, "complete independent holdouts");
		final var law = AcademyCastWork072.read(castProof, proofPin, index, "\t" + environment[1], environment[2], blind);
		final var original = new HashMap<String, Original>();
		try (var in = reader(table(catalogue, cat, "drivers.tsv.gz")))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 14 && original.putIfAbsent(f[0], new Original(f[1], f[11])) == null, "unique original catalogue row");
			}
		}
		final var agenda = new HashMap<String, Agenda>();
		final var schedules = new HashMap<String, Schedule>();
		final var ranks = new HashSet<String>();
		try (var in = reader(table(catalogue, cat, "cast-work.tsv.gz")))
		{
			header(in, "driver", "primaryFixture", "rank", "rule", "parameter", "value", "nativeWitness", "otherObligations");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "versioned cast work row");
				if (!f[3].equals("CAST_SCHEDULE")) { continue; }
				final var base = original.get(f[0]);
				final var objective = AcademyObjectivePlan.decode(f[0]);
				final boolean fixed = f[4].equals("FIXED_REQUESTED_MS");
				require(base != null && base.fixture().equals(f[1]) && base.requirement().equals(NATIVE) && f[7].equals(NATIVE)
					&& !blind.contains(f[0]) && objective.single() && objective.component() && objective.itemId() == 0
					&& objective.linkedSource().isEmpty() && f[2].equals(objective.first() + ":" + objective.firstRank())
					&& (fixed && Integer.parseInt(f[5]) >= 0 || f[4].equals("CASTER_SNAPSHOT") && f[5].equals("-"))
					&& schedules.putIfAbsent(f[0], new Schedule(f[1], f[2], f[4], f[5])) == null, "exact cast route in original discovery");
				ranks.add(f[2]);
			}
		}
		try (var in = reader(table(model, source, "driver-agenda.tsv.gz")))
		{
			final var columns = in.readLine().split("\t", -1);
			require(columns.length == 30 && columns[7].equals("originalNumericScope") && columns[9].equals("originalNativeResidual")
				&& columns[10].equals("rankAcquisitionWork"), "same composed agenda schema");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 30, "composed agenda row");
				final var base = original.remove(f[0]);
				require(base != null && f[1].equals(base.fixture()) && f[2].equals(base.requirement())
					&& f[3].equals(Boolean.toString(blind.contains(f[0]))), "same original catalogue and holdout membership");
				agenda.put(f[0], new Agenda(f[4], f[7], f[9], f[10], blind.contains(f[0]), f[5].equals("true")));
			}
		}
		require(original.isEmpty() && agenda.size() == AcademyProgram070.DRIVER_COUNT, "preserved original denominator");
		final var effects = new HashMap<String, String>();
		try (var in = reader(table(catalogue, cat, "bindings.tsv.gz")))
		{
			header(in, "rank", "ordinal", "scope", "handler", "effectType", "mechanism", "execution", "statDependencies");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "versioned stock binding row");
				if (ranks.contains(f[0])) { effects.merge(f[0], String.join(":", f[1], f[2], f[3], f[5], f[6]), (a, b) -> a + ";" + b); }
			}
		}
		return new AcademyCastDiscovery072(agenda, schedules, effects, cataloguePin, law);
	}

	void writeHeader(BufferedWriter out) throws IOException
	{
		row(out, "driver", "primaryFixture", "rank", "route", "scheduleInput", "fixedRequestedMs", "scheduleProof",
			"otherNumericScope", "rankAcquisition", "nativeAdmissionAndCompletion", "nativeWallClock", "stockBindings",
			"originalNativeResidual");
	}

	void write(String driver, boolean hasTrial, BufferedWriter out) throws IOException
	{
		final var cast = casts.remove(driver);
		if (cast == null) { return; }
		final var current = agenda.get(driver);
		require(!current.blind(), "holdout never belongs to cast work");
		final boolean carriesDamage = current.scope().endsWith(":OFFERED_DAMAGE_DISTRIBUTION_AT_ADMITTED_IMPACT");
		final String route;
		if (current.opening().equals("ACCEPTED_DRIVER_CLOSED")) { route = "ACCEPTED_HISTORY"; }
		else if (hasTrial || current.measured()) { route = "KEEP_PARTIAL_NATIVE_HISTORY"; }
		else if (current.opening().equals(OPEN) && (current.scope().equals(AcademyCastWork072.SCOPE) || carriesDamage))
		{
			route = "STOCK_REQUESTED_DELAY_AT_ADMITTED_CAST";
			if (carriesDamage) { sharedWithDamage++; }
		}
		else { route = "KEEP_EXACT_NATIVE"; }
		routes.merge(route, 1, Integer::sum);
		row(out, driver, cast.fixture(), cast.rank(), route, cast.parameter(), cast.value(),
			route.equals("STOCK_REQUESTED_DELAY_AT_ADMITTED_CAST") ? law.pin() : "-",
			carriesDamage ? current.scope() : "-", current.acquisition(), "NATIVE_ON_ORIGINAL_ROUTE",
			RAW_CLOCK, bindings.getOrDefault(cast.rank(), "NO_DECLARED_BINDING"), current.residual());
	}

	String openingWork(String objective)
	{
		final var current = agenda.get(objective);
		return current == null ? "CONTINUE_NATIVE_COMPONENT" : current.opening();
	}

	Set<String> originalDrivers() { return agenda.keySet(); }

	void verifyConsumed() throws IOException { require(casts.isEmpty(), "every cast work row was joined to an original recipe"); }

	void summarize(BufferedWriter out) throws IOException
	{
		row(out, "stockCataloguePin", cataloguePin);
		row(out, "stockCastApplicabilityPin", law.pin());
		row(out, "independentNativeCastApplicabilityAlreadyExecuted", law.nativeSamples());
		row(out, "castRoutesSharingRequestedDelayAndDamage", sharedWithDamage);
		for (var route : routes.entrySet()) { row(out, "castRoute", route.getKey(), route.getValue()); }
		row(out, "castAdmissionCompletionElapsedAndEffectDecisionJobsRemoved", 0);
	}
}
