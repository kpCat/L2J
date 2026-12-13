package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyEnchantWork072.PassiveEntry;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.AugmentRoutes;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Price the complete opening observation of a passive family, keeping all other products in their original lanes. */
public final class AcademyPassiveFamily072
{
	private static final String WORK = "work-by-driver.tsv.gz";
	private static final String EXACT = "EXACT_NATIVE_DISCOVERY";
	private static final String SCHEMA = "ACADEMY_PASSIVE_FAMILY_WORK/1";
	private static final String EQUIPPED_SCHEMA = "ACADEMY_PASSIVE_FAMILY_WORK/2";
	private static final String ENCHANTED_SCHEMA = "ACADEMY_PASSIVE_FAMILY_WORK/3";
	private static final int DRIVERS = 319108;
	private static final int HOLDOUTS = 26;
	private record Member(Objective objective, Recipe recipe, AcademyPassiveExact072.Projection projection, String family, PassiveEntry acquisition) { }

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
		final boolean equipment = args.length == 11;
		final boolean enchanted = args.length == 13;
		final boolean inherited = equipment || enchanted;
		require((args.length == 9 || inherited) && Boolean.getBoolean("phantom.academy.standalone") && args[1].matches("[a-z][a-z0-9-]{0,39}"),
			"passive family <owned run> <output> <catalogue> <catalogue SHA> <remaining work> <work SHA> <programme> <owned geo> <prepared plan>"
				+ " [<confirmed preceding work> <preceding SHA> [<enchant work> <enchant SHA>]]");
		final String schema = enchanted ? ENCHANTED_SCHEMA : equipment ? EQUIPPED_SCHEMA : SCHEMA;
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
		final Path baseWork;
		final List<String> baseManifest;
		final Map<String, String> exact;
		final Map<String, PassiveEntry> laws;
		if (inherited)
		{
			baseWork = AcademyCampaign.plain(Path.of(args[9]));
			final String previousSchema = enchanted ? EQUIPPED_SCHEMA : SCHEMA;
			baseManifest = manifest(baseWork, args[10], previousSchema);
			final var reservation = Files.readAllLines(table(baseWork, baseManifest, "reserved.tsv")).getFirst();
			require(reservation.startsWith(String.join("\t", previousSchema, index, args[3], args[5], engine, data, geometry) + "\t")
				&& field(baseManifest, "index").equals(index) && field(baseManifest, "qualificationAndBlindCredit").equals("0")
				&& field(baseManifest, "verifiedRows").equals("0"), "original passive proof and prepared work");
			if (enchanted)
			{
				final Path enchant = AcademyCampaign.plain(Path.of(args[11]));
				final var enchantRows = manifest(enchant, args[12], AcademyEnchantWork072.SCHEMA);
				require(field(prepared, "enchantWorkSha").equals(args[12]) && field(enchantRows, "index").equals(index)
					&& field(enchantRows, "engine").equals(engine) && field(enchantRows, "stock").equals(data), "same acquisition law for prepared work");
				exact = exactDrivers(table(baseWork, baseManifest, WORK),
					enchantInputs(table(enchant, enchantRows, AcademyEnchantWork072.INPUTS)));
				laws = enchantLaws(table(enchant, enchantRows, AcademyEnchantWork072.LAWS));
			}
			else { exact = exactDrivers(table(source, work, WORK), null); laws = Map.of(); }
		}
		else
		{
			baseWork = source;
			baseManifest = work;
			exact = Map.of();
			laws = Map.of();
		}
		final var candidates = candidates(catalogue, cat, placements, inherited, exact.keySet());
		final Set<String> accepted = AcademyProgram070.observedDriversAt(programme, index);
		final int alreadyObserved = candidates.size();
		candidates.keySet().removeAll(accepted);
		final int preserved = alreadyObserved - candidates.size();
		final var groups = new TreeMap<String, List<Member>>();
		final var routes = equipment ? new AugmentRoutes() : null;
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var idle = AcademyActors.idleBaseline();
		final long modelStarted = System.nanoTime();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> candidates.containsKey(o.id()), (objective, recipe) ->
		{
			final String fixture = candidates.remove(objective.id());
			if (fixture == null) { return; }
			require(fixture.equals(objective.fixturePin()) && recipe != null, "same passive original fixture");
			if (!objective.selector().isEmpty() || !AcademyFactorizedPlan.passiveFixture(objective, recipe)
				|| !recipe.loadout().equals("ordinary")) { return; }
			final var gear = recipe.setup().left().getFirst().gear();
			if (equipment != (gear != null)) { return; }
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			if (!equipment && AcademyPassiveStats.bookObservation(rank).isEmpty()) { return; }
			try
			{
				final PassiveEntry acquisition = enchanted ? laws.get(exact.get(objective.id())) : null;
				require(!enchanted || acquisition != null && acquisition.success() > 0, "reachable acquisition entry");
				final var estimate = AcademyPassiveExact072.predict(recipe, objective, rank, routes, acquisition);
				if (estimate == null || estimate.day() == null || !estimate.day().equals(estimate.night())) { return; }
				final var projection = estimate.day();
				if (projection.dependency().isEmpty() || equipment && projection.providers().isEmpty()) { return; }
				final String providers = projection.providers().stream().map(p -> p.kind() + "-" + p.operation()).sorted()
					.collect(java.util.stream.Collectors.joining("+"));
				final String sourceKind = enchanted ? "PREPARED_ENCHANT/" : equipment ? gear.shot() + "/" + providers + "/" : "";
				final String family = objective.domain() + "/" + sourceKind + projection.dependency();
				groups.computeIfAbsent(family, unused -> new ArrayList<>()).add(new Member(objective, recipe, projection, family, acquisition));
			}
			catch (Exception failure) { throw new IOException("Passive family evaluation " + objective.id(), failure); }
		});
		AcademyActors.requireIdle(idle);
		require(candidates.isEmpty() && index.equals(baseline.index()), "all candidate fixtures evaluated against one boundary");
		final long modelNanos = System.nanoTime() - modelStarted;
		Files.createDirectory(output);
		final var selected = new ArrayList<Member>();
		final var edges = new TreeMap<String, List<Member>>();
		final var order = Comparator.comparingInt((Member m) -> m.recipe().level()).thenComparingDouble(m -> m.projection().acquisitionChance())
			.thenComparing(m -> m.objective().id());
		final var largest = groups.entrySet().stream().sorted(Comparator.<Map.Entry<String, List<Member>>>comparingInt(e -> e.getValue().size())
			.reversed().thenComparing(Map.Entry::getKey)).toList();
		for (var entry : largest)
		{
			// Keep a bounded independent check. Unchecked families retain their original native work.
			if (inherited && edges.size() >= 10) { break; }
			final var changing = entry.getValue().stream().filter(AcademyPassiveFamily072::changes).sorted(order).toList();
			if (changing.isEmpty()) { continue; }
			final var first = changing.getFirst();
			final boolean multipleLevels = changing.getLast().recipe().level() != first.recipe().level();
			final var last = changing.reversed().stream().filter(m -> m.recipe().leftClasses()[0] != first.recipe().leftClasses()[0]
				&& m.objective().first() != first.objective().first() && (inherited && !multipleLevels || m.recipe().level() != first.recipe().level())
				&& (!equipment || !m.projection().equipment().equals(first.projection().equipment()))).findFirst();
			if (last.isEmpty()) { continue; }
			edges.put(entry.getKey(), List.of(first, last.orElseThrow()));
			selected.addAll(edges.get(entry.getKey()));
		}
		final Path reservation = output.resolve("reserved.tsv");
		try (var out = writer(reservation))
		{
			if (enchanted) { row(out, schema, index, args[3], args[5], engine, data, geometry, AcademyCampaign.trainerPin(), args[10], args[12]); }
			else { row(out, schema, index, args[3], args[5], engine, data, geometry, AcademyCampaign.trainerPin(), inherited ? args[10] : "-"); }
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
			row(out, schema, digest(reservation));
			row(out, "family", "driver", "fixture", "outcome", "components", "matched", "sceneNanos");
			for (var member : selected)
			{
				final long begin = System.nanoTime();
				final var observed = enchanted ? AcademyScenario066.observePreparedPassive(member.recipe(), member.objective(), member.acquisition())
					: AcademyScenario066.runBootstrapped(member.recipe(), member.objective(), 0, AcademyKnowledge.empty(), () -> false, true);
				final var components = observed.outcome().equals("MEASURED") && observed.opening() != null
					? AcademyAdaptivePlanner.componentValues(member.objective(), observed) : Map.<String, Double>of();
				final boolean matched = matches(member, observed, components);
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
		groups.clear();
		writeWork(output, baseWork, baseManifest, catalogue, cat, proved, baseline, modelNanos, selected.size(), preserved, started,
			schema, inherited ? args[10] : "-", enchanted ? args[12] : "-");
	}

	private static boolean matches(Member member, Result observed, Map<String, Double> components)
	{
		return matches(member.objective(), member.projection(), observed, components);
	}

	static boolean matches(Objective objective, AcademyPassiveExact072.Projection projection, Result observed, Map<String, Double> components)
	{
		if (!observed.outcome().equals("MEASURED") || components.isEmpty()) { return false; }
		final var providers = new HashSet<String>();
		final String relation = observed.opening().relation();
		projection.providers().forEach(provider -> providers.add(relation + "!" + provider.suffix()));
		final var rules = AcademyStockDebit071.Rules.NONE.withPassiveWitnesses();
		boolean numeric = false;
		for (var entry : components.entrySet())
		{
			if (providers.remove(entry.getKey()))
			{
				if (entry.getValue() != 1d) { return false; }
			}
			else
			{
				if (rules.proof(objective, observed, entry.getKey(), entry.getValue()).isEmpty()) { return false; }
				numeric = true;
			}
		}
		return numeric && providers.isEmpty();
	}

	private static boolean changes(Member member)
	{
		final var contrast = member.projection().contrast();
		return !contrast.without().equals(contrast.with());
	}

	private static Map<String, String> enchantInputs(Path inputs) throws IOException
	{
		final var laws = new HashMap<String, String>();
		try (var in = reader(inputs))
		{
			header(in, "actorSkillRank", "availability", "law");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 3, "acquisition input columns");
				if (f[1].equals("STOCK_CONDITIONAL"))
				{
					require(f[2].matches("[a-f0-9]{64}") && laws.putIfAbsent(f[0], f[2]) == null, "one sealed law per acquisition input");
				}
			}
		}
		return laws;
	}

	private static Map<String, PassiveEntry> enchantLaws(Path source) throws IOException
	{
		final var laws = new HashMap<String, PassiveEntry>();
		try (var in = reader(source))
		{
			header(in, "law", "initialRank", "failureRank", "successPerStart", "chain");
			for (String line; (line = in.readLine()) != null;)
			{
				final var law = AcademyEnchantWork072.passiveEntry(line.split("\t", -1));
				require(laws.putIfAbsent(law.law(), law) == null, "unique stock enchant law");
			}
		}
		return laws;
	}

	private static Map<String, String> exactDrivers(Path work, Map<String, String> laws) throws IOException
	{
		final var exact = new HashMap<String, String>();
		try (var in = reader(work))
		{
			final String columns = in.readLine();
			require(columns != null && columns.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\tfamily\tnextWork\t"),
				"prepared work classification");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (laws == null ? 18 : 23), "prepared work row");
				if (!f[3].equals("false") || !f[5].equals(EXACT)) { continue; }
				if (laws == null) { require(exact.putIfAbsent(f[0], "") == null, "unique exact discovery"); continue; }
				if (!f[18].equals("KEEP_ORIGINAL") || !f[14].equals(AcademyEnchantWork072.CONDITIONED)
					|| !f[13].equals("STOCK_DISTRIBUTION") || !f[12].matches("0:[0-9]+:[0-9]+:[0-9]+:[0-9]+")) { continue; }
				final String law = laws.get(f[12].substring(2));
				require(law != null && exact.putIfAbsent(f[0], law) == null, "unique conditioned exact discovery");
			}
		}
		return exact;
	}

	private static Map<String, String> candidates(Path catalogue, List<String> manifest, Set<String> placements, boolean equipment,
		Set<String> exact) throws IOException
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
					&& f[11].equals("NATIVE_DISCOVER_AND_QUALIFY") && (equipment ? exact.contains(f[0]) : f[10].contains("PASSIVE_STATS"))
					&& (f[12].startsWith("o/1x1/") || f[12].startsWith("p/1x1/")))
				{ require(result.putIfAbsent(f[0], f[1]) == null, "unique passive family candidate"); }
			}
		}
		return result;
	}

	private static void writeWork(Path output, Path source, List<String> work, Path catalogue, List<String> cat, Map<String, Member> proved,
		AcademyProgram070.PlanBaseline baseline, long modelNanos, int nativeChecks, int preserved, long started, String schema, String inherited,
		String acquisitionWork)
		throws IOException, NoSuchAlgorithmException
	{
		final boolean equipment = schema.equals(EQUIPPED_SCHEMA);
		final boolean enchanted = schema.equals(ENCHANTED_SCHEMA);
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
		// A truncated pin can cause a conservative rejection on collision. Duplicates always retain the same pin.
		final long[] drivers = new long[DRIVERS];
		final var identity = MessageDigest.getInstance("SHA-256");
		int count = 0;
		final int model = proved.size();
		final long rareRanks = proved.values().stream()
			.filter(member -> member.projection().acquisitionChance() < 1d / AcademyEnchantWork072.NATIVE_BUDGET_14D).count();
		final int successfulCycleJobs = 3 * AcademyAdaptivePlanner.eligibleJobsPerStage(Product.EFFECT);
		int before = 0, removed = 0;
		try (var in = reader(table(source, work, WORK));
			var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(output.resolve(WORK),
				StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			final String columns = in.readLine();
			final String lastColumn = enchanted ? "	passiveProviders" : equipment ? "	passiveValues" : "	preparedEvidenceSha";
			require(columns != null && columns.startsWith("driver	fixture	originalRequirement	independentBlind	family	nextWork	")
				&& columns.endsWith(lastColumn),
				"complete prepared work columns");
			if (enchanted) { row(out, columns, "passiveAcquisitionLaw", "passiveAcquisitionSuccessPerStart"); }
			else if (equipment) { row(out, columns, "passiveProviders"); }
			else { row(out, columns, "passiveOpeningWork", "passiveFamily", "passiveStockInput", "passiveValues"); }
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("	", -1);
				require(f.length == (enchanted ? 23 : equipment ? 22 : 18) && count < drivers.length
					&& f[3].equals(Boolean.toString(holdouts.remove(f[0]))),
					"unchanged driver and holdout");
				drivers[count++] = ByteBuffer.wrap(identity.digest(f[0].getBytes(StandardCharsets.UTF_8))).getLong();
				if (f[5].equals(EXACT) && (!enchanted || f[18].equals("KEEP_ORIGINAL"))) { before++; }
				final var member = proved.remove(f[0]);
				if (member == null)
				{
					if (enchanted) { row(out, line, "-", "-"); }
					else if (equipment) { row(out, line, "-"); }
					else { row(out, line, "KEEP_ORIGINAL", "-", "-", "-"); }
					continue;
				}
				require(f[1].equals(member.objective().fixturePin()) && f[2].equals("NATIVE_DISCOVER_AND_QUALIFY") && f[3].equals("false"),
					"passive proofs cannot affect an independent phase or different fixture");
				if (f[5].equals(EXACT)) { removed++; }
				final var projection = member.projection();
				final var values = new AcademyPassiveStats.FixtureResult("MODEL", projection.equipment(), 0, projection.contrast());
				if (equipment || enchanted)
				{
					require(f[5].equals(EXACT) && f[18].equals("KEEP_ORIGINAL"), "replace only new exact discovery");
					final String original = String.join("\t", Arrays.copyOf(f, 18));
					final String providers = projection.providers().stream().map(AcademyPassiveCalculatorWork072.Provider::suffix)
						.collect(java.util.stream.Collectors.joining(";"));
					if (enchanted)
					{
						require(providers.isEmpty() && member.acquisition() != null, "prepared book law and unchanged provider");
						row(out, original, "MODEL_ON_PREPARED_ENCHANTED_RANK", member.family(), projection.equipment(), values.values(),
							"-", member.acquisition().law(), projection.acquisitionChance());
					}
					else { row(out, original, "MODEL_ON_EQUIPPED_STOCK_RANK", member.family(), projection.equipment(), values.values(), providers); }
				}
				else { row(out, line, "MODEL_ON_PREPARED_BOOK_AND_PAPERDOLL", member.family(), projection.equipment(), values.values()); }
			}
		}
		require(count == DRIVERS && holdouts.isEmpty() && proved.isEmpty(), "complete per-driver work partition");
		Arrays.sort(drivers);
		for (int i = 1; i < drivers.length; i++)
		{
			require(drivers[i - 1] != drivers[i], "unique driver pins");
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, schema);
			if (equipment) { row(out, "inheritedBookWorkSha", inherited); }
			if (enchanted)
			{
				row(out, "inheritedPassiveWorkSha", inherited);
				row(out, "acquisitionWorkSha", acquisitionWork);
				row(out, "rankWithExpectedStartsAbove14DayBudget", rareRanks);
				row(out, "acquisitionRollsExecuted", 0);
			}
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

	static List<String> manifest(Path root, String pin, String schema) throws IOException
	{
		final var file = AcademyCampaign.plain(root.resolve("summary.tsv"));
		require(digest(file).equals(pin), "exact passive family input summary");
		final var rows = Files.readAllLines(file);
		require(!rows.isEmpty() && rows.getFirst().equals(schema), "passive family source schema");
		return rows;
	}

	static String field(List<String> rows, String name) throws IOException { return AcademyDiscoveryProbe072.entry(rows, name); }

	private AcademyPassiveFamily072() { }
}
