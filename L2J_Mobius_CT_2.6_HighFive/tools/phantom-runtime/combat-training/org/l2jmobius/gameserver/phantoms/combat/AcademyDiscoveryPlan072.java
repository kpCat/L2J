package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;

/** First discovery wave grouped by executable stock model and native dispatch dependencies. */
public final class AcademyDiscoveryPlan072
{
	static final String VERSION = "ACADEMY_DISCOVERY_PLAN/3";
	private static final String NATIVE = "NATIVE_DISCOVER_AND_QUALIFY";

	enum Model { BASIC_LAUNCH, PHYSICAL_DAMAGE_LAW, MAGICAL_DAMAGE_LAW, OWNER_CAST_SCHEDULE }
	enum ProbeRole { REPRESENTATIVE, INDEPENDENT_APPLICABILITY }
	record Driver(String id, String fixture, int level, int maximumLevel, int distance, String source, String first,
		String second, String diagnostic, String geometry) { }
	record Candidate(Driver driver, Model model, String key) { }
	record Probe(String family, Model model, ProbeRole role, Driver driver) { }
	record Family(String id, Model model, String key, List<Driver> members, Probe representative, Probe independent) { }
	record BasicRoute(String fixture, String path) { }
	record FamilyKey(Model model, String domain) { }
	private static final Comparator<Driver> ORDER = Comparator.comparingInt(Driver::level).thenComparingInt(Driver::maximumLevel)
		.thenComparingInt(Driver::distance).thenComparing(Driver::first).thenComparing(Driver::id);

	public static void main(String[] args) throws Exception
	{
		if (args.length > 0 && args[0].equals("--reserve"))
		{
			DatabaseFactory.disableForProcess();
			AcademyDiscoveryProbe072.reserve(args);
			return;
		}
		if (args.length > 0 && args[0].equals("--resolve"))
		{
			DatabaseFactory.disableForProcess();
			AcademyDiscoveryProbe072.resolve(args);
			return;
		}
		if (args.length != 9)
		{ throw new IllegalArgumentException("AcademyDiscoveryPlan072 <owned run> <output> <catalogue> <catalogue SHA> "
			+ "<physical ranks> <physical SHA> <magic ranks> <magic SHA> <original programme>"); }
		DatabaseFactory.disableForProcess();
		final long started = System.nanoTime();
		final Path owned = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		require(args[1].matches("[a-z][a-z0-9-]{0,39}"), "output name");
		final Path catalogue = AcademyCampaign.plain(Path.of(args[2]));
		final Path programme = AcademyCampaign.plain(Path.of(args[8]));
		final Path summary = AcademyCampaign.plain(catalogue.resolve("summary.tsv"));
		require(digest(summary).equals(args[3]), "catalogue pin");
		final List<String> manifest = Files.readAllLines(summary);
		require(manifest.getFirst().equals("ACADEMY_FACTORIZED_PLAN/25") && manifest.contains("drivers\t319108"), "catalogue scope");
		final var workload = Files.readAllLines(table(catalogue, manifest, "workload.tsv"));
		final var indexRows = workload.stream().filter(line -> line.startsWith("acceptedIndexSha256\t")).toList();
		require(indexRows.size() == 1, "accepted catalogue index");
		final String index = indexRows.getFirst().split("\t", -1)[1];
		require(index.matches("[0-9a-f]{64}") && digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index),
			"original programme boundary");
		final Set<String> blind = new HashSet<>();
		try (var in = reader(table(catalogue, manifest, "holdout-references.tsv")))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2 && f[1].matches("[0-9a-f]{64}") && blind.add(f[0]), "independent holdout reference");
			}
		}
		require(blind.size() == 26, "independent holdouts");
		final Map<String, Model> rankModels = new HashMap<>();
		final String stock = rankTable(Path.of(args[4]), args[5], "ACADEMY_PHYSICAL_DAMAGE_LAW/1", Model.PHYSICAL_DAMAGE_LAW, rankModels);
		require(stock.equals(rankTable(Path.of(args[6]), args[7], "ACADEMY_MAGIC_DAMAGE_LAW/1", Model.MAGICAL_DAMAGE_LAW, rankModels)),
			"same source stock for executable laws");
		final Map<String, String> dispatch = dispatch(catalogue, manifest, rankModels.keySet());
		final Map<String, BasicRoute> basic = basicRoutes(catalogue, manifest);
		final Map<String, String> schedules = castSchedules(catalogue, manifest);
		final var fallback = new ArrayList<Driver>();
		final var fallbackByScope = new TreeMap<String, Integer>();
		final Map<FamilyKey, List<Driver>> groups = new HashMap<>();
		final Set<String> seen = new HashSet<>();
		int discovery = 0;
		try (var in = reader(table(catalogue, manifest, "drivers.tsv.gz")))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 14 && seen.add(f[0]), "unique original driver");
				if (!f[11].equals(NATIVE) || blind.contains(f[0])) { continue; }
				discovery++;
				require(f[0].startsWith("n-1_") && f[1].matches("[0-9a-f]{64}"), "exact discovery fixture");
				final var driver = new Driver(f[0], f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]),
					f[5], f[6], f[7], f[12], f[13]);
				final Candidate candidate = family(driver, basic, rankModels, dispatch, schedules);
				if (candidate == null) { fallback.add(driver); }
				else { groups.computeIfAbsent(new FamilyKey(candidate.model(), candidate.key()), unused -> new ArrayList<>()).add(driver); }
			}
		}
		require(seen.size() == 319108 && seen.containsAll(blind) && discovery == 310397, "discovery denominator");
		final var families = new TreeMap<String, Family>();
		for (var entry : groups.entrySet())
		{
			final var members = entry.getValue().stream().sorted(ORDER).toList();
			final var fit = members.getFirst();
			final var check = members.reversed().stream().filter(d -> !fit.fixture().equals(d.fixture())).findFirst().orElse(null);
			if (check == null || members.size() <= 2)
			{
				fallback.addAll(members);
				continue;
			}
			final var key = entry.getKey();
			final String id = PhantomCombatScenarioGenerator.digest(VERSION + "\n" + index + "\n" + args[3] + "\n" + stock + "\n"
				+ args[5] + "\n" + args[7] + "\n" + key.model() + "\n" + key.domain());
			require(families.putIfAbsent(id, new Family(id, key.model(), key.domain(), members,
				new Probe(id, key.model(), ProbeRole.REPRESENTATIVE, fit), new Probe(id, key.model(), ProbeRole.INDEPENDENT_APPLICABILITY, check))) == null,
				"unique family seal");
		}
		final int deferred = families.values().stream().mapToInt(f -> f.members().size()).sum();
		require(deferred + fallback.size() == discovery && !families.isEmpty(), "preserved discovery membership");
		final Path out = owned.resolve(args[1]);
		Files.createDirectory(out);
		try (var queue = writer(out.resolve("native-probes.tsv"));
			var familyRows = writer(out.resolve("families.tsv"));
			var map = compressed(out.resolve("members.tsv.gz")))
		{
			row(queue, "family", "model", "purpose", "driver", "fixture");
			row(familyRows, "family", "model", "bindingSignature", "memberCount", "representative", "independentApplicability");
			row(map, "driver", "fixture", "family", "model", "initialWork", "nativeResidual");
			for (var family : families.values())
			{
				row(familyRows, family.id(), family.model(), family.key(), family.members().size(),
					family.representative().driver().id(), family.independent().driver().id());
				for (var member : family.members())
				{
					final Object work = member.id().equals(family.representative().driver().id()) ? ProbeRole.REPRESENTATIVE
						: member.id().equals(family.independent().driver().id()) ? ProbeRole.INDEPENDENT_APPLICABILITY : "AWAIT_FAMILY_VALIDATION";
					row(map, member.id(), member.fixture(), family.id(), family.model(), work, residual(family.model()));
				}
				for (var probe : List.of(family.representative(), family.independent()))
				{ row(queue, probe.family(), probe.model(), probe.role(), probe.driver().id(), probe.driver().fixture()); }
			}
			for (var member : fallback.stream().sorted(Comparator.comparing(Driver::id)).toList())
			{
				row(map, member.id(), member.fixture(), "-", "-", "EXACT_NATIVE_FALLBACK", NATIVE);
				final String[] scope = member.diagnostic().split("/", 5);
				require(scope.length == 5, "native fallback scope");
				fallbackByScope.merge(String.join("/", Arrays.copyOf(scope, 4)), 1, Integer::sum);
			}
		}
		try (var result = writer(out.resolve("summary.tsv")))
		{
			row(result, VERSION);
			row(result, "index", index);
			row(result, "catalogue", args[3], 319108, 26);
			row(result, "laws", args[5], args[7], stock);
			row(result, "discoveryDrivers", discovery);
			row(result, "familyMembersPendingApplicability", deferred);
			row(result, "exactNativeFallbackDrivers", fallback.size());
			row(result, "familyWorkUnits", families.size());
			row(result, "conditionalModelEvaluations", deferred);
			row(result, "representativeRequests", families.size());
			row(result, "independentApplicabilityRequests", families.size());
			row(result, "newProposalFirstWaveRequests", fallback.size() + 2 * families.size());
			row(result, "firstWaveDuplicateRequestsDeferred", deferred - 2 * families.size());
			row(result, "firstWaveCompressionFactor", discovery / (fallback.size() + 2d * families.size()));
			row(result, "firstWaveExactFallbackFraction", fallback.size() / (double) discovery);
			row(result, "firstWaveExcludesResidualDiscoveryQualificationAndRetries", true);
			row(result, "observedBaselineJobsPerHour", 206);
			row(result, "capacityAssumedUtilization", 0.8);
			row(result, "capacity7DaysJobs", (int) (7 * 24 * 206 * 0.8));
			row(result, "capacity14DaysJobs", (int) (14 * 24 * 206 * 0.8));
			row(result, "optimisticDiscoveryOnlyHoursAt206PerHour", (fallback.size() + 2 * families.size()) / 206d);
			row(result, "optimisticDiscoveryOnlyHoursAt80PercentLoad", (fallback.size() + 2 * families.size()) / (206d * 0.8));
			row(result, "nativeResidualJobs", "UNKNOWN");
			row(result, "nativeSavingsAdmitted", 0);
			row(result, "remainingFullCourseUpperBound", "UNKNOWN");
			row(result, "fallback", "RESTORE_UNPROVEN_MEMBERS_ON_FAMILY_REFUSAL");
			row(result, "qualificationAndBlindCredit", 0);
			for (Model model : Model.values())
			{
				final var eligible = families.values().stream().filter(f -> f.model() == model).toList();
				row(result, "model", model, eligible.size(), eligible.stream().mapToInt(f -> f.members().size()).sum());
			}
			for (var entry : fallbackByScope.entrySet()) { row(result, "exactNativeFallbackScope", entry.getKey(), entry.getValue()); }
			for (String file : List.of("families.tsv", "members.tsv.gz", "native-probes.tsv"))
			{ row(result, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_DISCOVERY_PLAN drivers=%d families=%d firstWave=%d fallback=%d deferred=%d elapsedNs=%d%n",
			discovery, families.size(), fallback.size() + 2 * families.size(), fallback.size(), deferred - 2 * families.size(), System.nanoTime() - started);
	}

	private static String residual(Model model)
	{
		return switch (model)
		{
			case BASIC_LAUNCH -> "LAUNCH_OR_REFUSAL/IMPACT_REDIRECT/POOL_DRIFT/DUAL_CALLBACK_ORDER/RANDOM_OUTCOME_QUALIFICATION";
			case PHYSICAL_DAMAGE_LAW, MAGICAL_DAMAGE_LAW -> "CAST_AND_HIT_ADMISSION/UNMODELED_BINDINGS/POOL_WRITES/RANDOM_OUTCOME_QUALIFICATION";
			case OWNER_CAST_SCHEDULE -> "ACQUISITION/ADMISSION/COMPLETION/WALL_DELAY/ALL_EFFECT_AND_DECISION_PRODUCTS";
		};
	}

	private static Candidate family(Driver driver, Map<String, BasicRoute> basic, Map<String, Model> ranks, Map<String, String> dispatch,
		Map<String, String> schedules) throws IOException
	{
		final BasicRoute route = basic.get(driver.id());
		if (route != null)
		{
			require(driver.fixture().equals(route.fixture()) && driver.source().equals("BASIC_OR_SCENE"), "matching stock attack fixture");
			return new Candidate(driver, Model.BASIC_LAUNCH, route.path());
		}
		final Model model = ranks.get(driver.first());
		final String binding = dispatch.get(driver.first());
		if (!driver.source().equals("ACTION") || !driver.first().equals(driver.second())) { return null; }
		if (model != null && binding != null && !driver.geometry().equals("-"))
		{ return new Candidate(driver, model, driver.diagnostic() + "/" + binding); }
		final String schedule = schedules.get(driver.id());
		if (schedule == null) { return null; }
		final String[] condition = schedule.split("/", 3);
		require(condition.length == 3 && condition[0].equals(driver.fixture()) && condition[1].equals(driver.first()), "owner cast fixture");
		// Requested delay is evaluated with the live admitted caster. Geometry remains a native admission obligation.
		final String[] context = driver.diagnostic().split("/", 4);
		require(context.length == 4, "exact cast context");
		return new Candidate(driver, Model.OWNER_CAST_SCHEDULE, String.join("/", context[0], context[1], context[2], condition[2],
			driver.geometry().equals("-") ? "UNCONFIRMED_GEOMETRY" : "ORDINARY_GEOMETRY"));
	}

	private static Map<String, BasicRoute> basicRoutes(Path catalogue, List<String> manifest) throws IOException
	{
		final Map<String, BasicRoute> modeled = new HashMap<>();
		try (var in = reader(table(catalogue, manifest, "basic-work.tsv.gz")))
		{
			header(in, "driver", "primaryFixture", "domain", "party", "route", "weaponFamily", "encounter", "gear", "mechanisticObligation",
				"poolTransition", "nativeResidual", "projectileRule", "projectileAdmission", "firstImpactRule", "firstImpactConditions",
				"randomOutcomeQualification", "fixedSwingRule", "fixedSwingConditions");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 18, "basic work record");
				if (f[8].equals("LAUNCH_MODEL") && f[10].equals(NATIVE))
				{
					require(modeled.putIfAbsent(f[0], new BasicRoute(f[1], String.join("/", Arrays.copyOfRange(f, 2, 8)))) == null,
						"one supported launch route per fixture");
				}
			}
		}
		return modeled;
	}

	private static Map<String, String> castSchedules(Path catalogue, List<String> manifest) throws IOException
	{
		final Map<String, String> modeled = new HashMap<>();
		try (var in = reader(table(catalogue, manifest, "cast-work.tsv.gz")))
		{
			header(in, "driver", "primaryFixture", "rank", "rule", "parameter", "value", "nativeWitness", "otherObligations");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "cast record");
				if (f[3].equals("CAST_SCHEDULE") && (f[4].equals("FIXED_REQUESTED_MS") || f[4].equals("CASTER_SNAPSHOT")))
				{
					require(modeled.putIfAbsent(f[0], f[1] + "/" + f[2] + "/" + f[4]) == null, "one stock cast schedule per fixture");
				}
			}
		}
		return modeled;
	}

	private static Map<String, String> dispatch(Path catalogue, List<String> manifest, Set<String> models) throws IOException
	{
		final Map<String, List<String>> bindings = new HashMap<>();
		try (var in = reader(table(catalogue, manifest, "bindings.tsv.gz")))
		{
			header(in, "rank", "ordinal", "scope", "handler", "effectType", "mechanism", "execution", "statDependencies");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "stock binding record");
				if (models.contains(f[0])) { bindings.computeIfAbsent(f[0], unused -> new ArrayList<>()).add(String.join(":", Arrays.copyOfRange(f, 1, 8))); }
			}
		}
		final Map<String, String> result = new HashMap<>();
		try (var in = reader(table(catalogue, manifest, "ranks.tsv.gz")))
		{
			final String header = in.readLine();
			require(header != null && header.startsWith("rank\ttarget\tactive\tcastCondition\titemCondition\tbaseHp\t"), "rank columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 28, "stock rank record");
				if (!bindings.containsKey(f[0]) || !f[2].equals("true") || !f[4].equals("false")) { continue; }
				// Keep applicability flags and activation routes in the key. Numerical rank values remain per input.
				result.put(f[0], String.join("/", f[1], f[3], f[8].equals("0") ? "NO_ITEM" : "ITEM", f[10].equals("0") ? "NO_CHARGE" : "CHARGE",
					f[11].equals("0") ? "NO_SOUL" : "SOUL", f[17], f[21], String.join("+", bindings.get(f[0]))));
			}
		}
		return result;
	}

	private static String rankTable(Path file, String pin, String type, Model model, Map<String, Model> result) throws IOException
	{
		final Path path = AcademyCampaign.plain(file);
		require(digest(path).equals(pin), "model rank pin");
		try (var in = reader(path))
		{
			final var first = in.readLine().split("\t", -1);
			require(first.length == 4 && first[0].equals(type) && first[3].matches("[0-9a-f]{64}"), "model rank schema");
			header(in, "rank", "target");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2 && f[0].matches("[0-9]+:[0-9]+") && result.putIfAbsent(f[0], model) == null, "unambiguous damage model per rank");
			}
			return first[3];
		}
	}

	static Path table(Path catalogue, List<String> manifest, String name) throws IOException
	{
		final Path path = AcademyCampaign.plain(catalogue.resolve(name));
		require(manifest.contains("fileSha256\t" + name + "\t" + digest(path)), "table pin " + name);
		return path;
	}

	static String digest(Path path) throws IOException { return PhantomSimCompatibility052.fileFingerprint(path); }

	static BufferedReader reader(Path path) throws IOException
	{
		if (!path.getFileName().toString().endsWith(".gz")) { return Files.newBufferedReader(path); }
		return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)), StandardCharsets.UTF_8));
	}

	static BufferedWriter writer(Path path) throws IOException
	{ return Files.newBufferedWriter(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE); }

	private static BufferedWriter compressed(Path path) throws IOException
	{
		return new BufferedWriter(new java.io.OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8));
	}

	static void header(BufferedReader input, String... names) throws IOException
	{ require(String.join("\t", names).equals(input.readLine()), "table columns"); }

	static void row(BufferedWriter out, Object... fields) throws IOException
	{
		for (int i = 0; i < fields.length; i++)
		{
			if (i > 0) { out.write('\t'); }
			out.write(fields[i].toString());
		}
		out.write('\n');
	}

	static void require(boolean valid, String detail) throws IOException
	{ if (!valid) { throw new IOException("ACADEMY_DISCOVERY_PLAN " + detail); } }

	private AcademyDiscoveryPlan072() { }
}
