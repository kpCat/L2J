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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Stock-only passive work for admitted ordinary actors, separate from accepted products and native statistics. */
public final class AcademyPassiveWork072
{
	private static final String SCHEMA = "ACADEMY_PASSIVE_WORK/1";
	private static final String READY_FILE = "passive-model-work.tsv.gz";
	private static final String[] COLUMNS = { "driver", "fixture", "rank", "scope", "geometry", "equipment", "nativeObserverFootprint", "stockStatPairs" };
	// This is the observable contract of AcademyScenario066.stats for an ordinary acquired passive.
	private static final Set<String> NATIVE_STATS = Set.of("P_ATK", "M_ATK", "P_DEF", "M_DEF", "MAX_HP", "MAX_MP", "MAX_CP", "P_ATK_SPD", "RUN_SPEED");
	enum Scope { STOCK_PASSIVE_CONTRAST, STOCK_PASSIVE_OBSERVER_EMPTY }
	record Ready(String fixture, Scope scope, String rank, String equipment, String values) { }
	private record Member(String driver, String fixture, String rank, String profession, String geometry, String equipment,
		String weapon, String day, String night, String footprint)
	{
		boolean stable() { return day.equals(night); }
		Scope scope() { return footprint.equals("-") ? Scope.STOCK_PASSIVE_OBSERVER_EMPTY : Scope.STOCK_PASSIVE_CONTRAST; }
	}
	private record Probe(Member member, boolean matched) { }

	public static void main(String[] args) throws Exception
	{
		if (args.length > 0 && args[0].equals("--evaluate"))
		{
			DatabaseFactory.disableForProcess();
			try { evaluate(args); }
			finally { ThreadPool.shutdown(); }
			return;
		}
		if (args.length != 8)
		{ throw new IllegalArgumentException("AcademyPassiveWork072 <owned output run> <output name> <catalogue> <catalogue SHA>"
			+ " <accepted programme> <native witness> <witness SHA> <audit trainer SHA>"); }
		DatabaseFactory.disableForProcess();
		final long started = System.nanoTime();
		final var own = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		require(args[1].matches("[a-z][a-z0-9-]{0,39}"), "passive work output name");
		final var catalogue = AcademyCampaign.plain(Path.of(args[2]));
		final var summary = AcademyCampaign.plain(catalogue.resolve("summary.tsv"));
		require(digest(summary).equals(args[3]), "passive catalogue pin");
		final var manifest = Files.readAllLines(summary);
		require(manifest.getFirst().equals("ACADEMY_FACTORIZED_PLAN/25")
			&& field(manifest, "passiveStatModel").equals(AcademyPassiveStats.SCHEMA), "sealed pinned passive stat contract");
		final String index = field(Files.readAllLines(table(catalogue, manifest, "workload.tsv")), "acceptedIndexSha256");
		final Path programme = AcademyCampaign.plain(Path.of(args[4]));
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "passive programme pin");
		final var evidence = AcademyCampaign.plain(Path.of(args[5]));
		require(digest(evidence).equals(args[6]), "passive native observation pin");
		final String geo = field(manifest, "ordinaryGeometryGeo");
		final String engine = field(manifest, "engine");
		final String stock = field(manifest, "stock");
		final var placements = readGeometry(table(catalogue, manifest, AcademyOrdinaryGeometry.FILE), engine, stock, geo, index);
		final var members = readMembers(table(catalogue, manifest, "passive-work.tsv.gz"), placements);
		final var probes = readProbes(evidence, members, args[3], index, stock, engine, field(manifest, "trainer"), args[7], geo);
		final var witnessed = new TreeSet<String>();
		for (var entry : probes.entrySet())
		{
			final var matches = entry.getValue();
			if (matches.size() < 2 || matches.stream().anyMatch(p -> !p.matched())) { continue; }
			final var first = matches.getFirst().member();
			if (matches.stream().skip(1).anyMatch(p -> !first.rank().equals(p.member().rank())
				&& !first.profession().equals(p.member().profession()) && !first.geometry().equals(p.member().geometry())))
			{ witnessed.add(entry.getKey()); }
		}
		final Path output = Files.createDirectory(own.resolve(args[1]));
		int contrast = 0, empty = 0, phase = 0, witnessNeeded = 0;
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(output.resolve(READY_FILE),
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, (Object[]) COLUMNS);
			for (var member : members.values())
			{
				if (!member.stable()) { phase++; continue; }
				if (!witnessed.contains(member.footprint())) { witnessNeeded++; continue; }
				final Scope scope = member.scope();
				if (scope == Scope.STOCK_PASSIVE_CONTRAST) { contrast++; }
				else { empty++; }
				row(out, member.driver(), member.fixture(), member.rank(), scope, member.geometry(), member.equipment(), member.footprint(), member.day());
			}
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "catalogue", args[3]);
			row(out, "index", index);
			row(out, "witness", args[6]);
			row(out, "auditTrainer", args[7]);
			row(out, "engine", engine);
			row(out, "stock", stock);
			row(out, "geo", geo);
			row(out, "preparedMembers", members.size());
			row(out, "independentStateReads", probes.values().stream().mapToInt(List::size).sum());
			row(out, "stockContrast", contrast);
			row(out, "stockObserverEmpty", empty);
			row(out, "lightSensitiveKeptNative", phase);
			row(out, "unstableOrUnwitnessedFootprintKeptNative", witnessNeeded);
			row(out, "remainingNativeGuard", "REQUIRE_EXACT_ACQUIRED_RANK_AND_SAME_ORDINARY_ACTOR_INPUTS_OR_NATIVE_FALLBACK");
			row(out, "verifiedRows", 0);
			row(out, "qualificationAndBlindCredit", 0);
			for (var item : probes.entrySet())
			{ row(out, "footprint", item.getKey(), item.getValue().size(), item.getValue().stream().filter(Probe::matched).count(), witnessed.contains(item.getKey())); }
			row(out, "fileSha256", READY_FILE, digest(output.resolve(READY_FILE)));
		}
		System.out.printf("ACADEMY_PASSIVE_WORK members=%d contrast=%d observerEmpty=%d unknown=%d elapsedNs=%d%n",
			members.size(), contrast, empty, phase + witnessNeeded, System.nanoTime() - started);
	}

	static Map<String, Ready> ready(Path path, String pin, String catalogue, String index) throws IOException
	{
		final Path plan = AcademyCampaign.plain(path);
		final Path file = AcademyCampaign.plain(plan.resolve("summary.tsv"));
		require(digest(file).equals(pin), "passive work pin");
		final var manifest = Files.readAllLines(file);
		require(manifest.getFirst().equals(SCHEMA) && field(manifest, "catalogue").equals(catalogue)
			&& field(manifest, "index").equals(index) && manifest.contains("verifiedRows\t0")
			&& manifest.contains("qualificationAndBlindCredit\t0"), "passive model only in same curriculum");
		final Map<String, Ready> result = new TreeMap<>();
		try (var in = reader(table(plan, manifest, READY_FILE)))
		{
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == COLUMNS.length && f[1].matches("[0-9a-f]{64}") && footprint(f[7]).equals(f[6])
					&& manifest.stream().anyMatch(row -> row.startsWith("footprint\t" + f[6] + "\t") && row.endsWith("\ttrue")),
					"passive numerical row and proof");
				final Scope scope = Scope.valueOf(f[3]);
				require((scope == Scope.STOCK_PASSIVE_OBSERVER_EMPTY) == f[6].equals("-")
					&& f[2].matches("[0-9]+:[0-9]+") && f[5].matches("[0-9a-f]{64}")
					&& result.putIfAbsent(f[0], new Ready(f[1], scope, f[2], f[5], f[7])) == null, "one passive numeric obligation per driver");
			}
		}
		require(result.size() == Integer.parseInt(field(manifest, "stockContrast")) + Integer.parseInt(field(manifest, "stockObserverEmpty")), "passive map coverage");
		return result;
	}

	private static void evaluate(String[] args) throws Exception
	{
		require(args.length >= 6 && Boolean.getBoolean("phantom.academy.standalone"),
			"--evaluate <owned run> <passive work> <work SHA> <programme> <driver ...>");
		final Path owned = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path source = AcademyCampaign.plain(Path.of(args[2]));
		final Path summary = AcademyCampaign.plain(source.resolve("summary.tsv"));
		require(digest(summary).equals(args[3]), "passive evaluation work pin");
		final var manifest = Files.readAllLines(summary);
		final var programme = AcademyCampaign.plain(Path.of(args[4]));
		final var stock = AcademyCampaign.plain(Path.of("."));
		final String index = field(manifest, "index");
		require(stock.startsWith(owned) && !stock.equals(owned) && AcademyKnowledge.enginePin().equals(field(manifest, "engine"))
			&& AcademyKnowledge.stockPin(stock, true).equals(field(manifest, "stock"))
			&& digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "passive evaluation isolated input pins");
		final var ready = ready(source, args[3], field(manifest, "catalogue"), index);
		final var requested = Set.of(java.util.Arrays.copyOfRange(args, 5, args.length));
		final var completed = new TreeSet<String>();
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var boundary = AcademyProgram070.visitDriverRecipes(programme, objective -> requested.contains(objective.id()),
			(objective, recipe) ->
			{
				if (!requested.contains(objective.id())) { return; }
				require(objective.blindFixturePin().isEmpty() && recipe != null && completed.add(objective.id()), "passive evaluation original recipe");
				final var work = ready.get(objective.id());
				final String rankId = objective.first() + ":" + objective.firstRank();
				if (work == null || !work.fixture().equals(objective.fixturePin()) || !work.rank().equals(rankId)
					|| !AcademyFactorizedPlan.passiveFixture(objective, recipe))
				{
					System.out.printf("NATIVE_FALLBACK\t%s\tINPUT_SCOPE%n", objective.id());
					return;
				}
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				final var day = AcademyPassiveStats.onFixture(objective, recipe, rank);
				final var night = AcademyPassiveStats.onFixture(objective, recipe, rank, true);
				if (!day.equals(night) || !day.equipment().equals(work.equipment()) || !day.values().equals(work.values()))
				{
					System.out.printf("NATIVE_FALLBACK\t%s\tSTOCK_INPUTS_DISAGREE%n", objective.id());
					return;
				}
				System.out.printf("%s\t%s\t%s\t%s%n", work.scope(), objective.id(), work.fixture(), day.values());
			});
		require(boundary.index().equals(index) && completed.equals(requested), "same passive evaluation boundary");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static Map<String, Member> readMembers(Path file, Set<String> placements) throws IOException
	{
		final Map<String, Member> members = new TreeMap<>();
		try (var in = reader(file))
		{
			header(in, "driver", "primaryFixture", "rank", "playerClass", "level", "gear", "stockRule", "modelUnits", "modelResult",
				"equipmentFingerprint", "weaponId", "statPairs", "remaining", "geometryWitness", "nightResult", "nightEquipmentFingerprint",
				"nightWeaponId", "nightStatPairs");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 18 && f[1].matches("[0-9a-f]{64}") && f[2].matches("[0-9]+:[0-9]+") && f[7].equals("2"), "passive inputs");
				if (!f[5].equals("STOCK_PRESET") || !f[6].equals("PASSIVE_STATS") || !f[8].equals("COMPUTED_PRE_SPAWN")
					|| !f[14].equals("COMPUTED_PRE_SPAWN") || !f[9].equals(f[15]) || !f[10].equals(f[16]) || !placements.contains(f[13])) { continue; }
				require(f[9].matches("[0-9a-f]{64}") && f[10].matches("[0-9]+"), "prepared passive gear");
				final var member = new Member(f[0], f[1], f[2], f[3], f[13], f[9], f[10], f[11], f[17], footprint(f[11]));
				require(members.putIfAbsent(member.driver(), member) == null, "unique passive input");
			}
		}
		return members;
	}

	private static Map<String, List<Probe>> readProbes(Path evidence, Map<String, Member> members, String catalogue,
		String index, String stock, String engine, String sourceTrainer, String auditTrainer, String geo) throws IOException
	{
		final Map<String, List<Probe>> probes = new TreeMap<>();
		try (var in = reader(evidence))
		{
			final String[] frame = in.readLine().split("\t", -1);
			require(frame.length == 9 && frame[0].equals("ACADEMY_PASSIVE_ARENA_PARITY/1")
				&& List.of(frame).subList(1, 8).equals(List.of(catalogue, index, stock, engine, sourceTrainer, auditTrainer, geo)), "independent passive evidence provenance");
			header(in, "driver", "fixture", "modelStatus", "nativeStatus", "nativeReason", "arena", "modelWeapon", "nativeWeapon",
				"modelGear", "nativeGear", "modelStats", "nativeStats", "nativeWallNanos", "light");
			final var seen = new TreeSet<String>();
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 14 && seen.add(f[0]), "unique independent stock read");
				final var member = members.get(f[0]);
				require(member != null && member.stable() && member.fixture().equals(f[1]) && f[2].equals("COMPUTED_PRE_SPAWN")
					&& member.geometry().startsWith(f[5] + "/") && member.weapon().equals(f[6]) && member.equipment().equals(f[8])
					&& member.day().equals(f[10]) && (f[13].equals("DAY") || f[13].equals("NIGHT")), "same modeled state in passive probe");
				final boolean matched = f[3].equals("EXACT_STAT_PARITY");
				if (matched)
				{ require(f[6].equals(f[7]) && f[8].equals(f[9]) && f[10].equals(f[11]), "native stock match"); }
				probes.computeIfAbsent(member.footprint(), unused -> new ArrayList<>()).add(new Probe(member, matched));
			}
		}
		return probes;
	}

	private static Set<String> readGeometry(Path file, String engine, String stock, String geo, String index) throws IOException
	{
		final var rows = Files.readAllLines(file);
		require(rows.size() >= 2 && rows.getFirst().equals(String.join("\t", AcademyOrdinaryGeometry.SCHEMA, engine, stock, geo, index))
			&& rows.get(1).equals(AcademyOrdinaryGeometry.COLUMNS), "passive stock formation pin");
		final var geometry = new TreeSet<String>();
		for (String line : rows.subList(2, rows.size()))
		{
			final String[] f = line.split("\t", -1);
			require(f.length == 7, "formation record");
			if (f[2].equals(AcademyOrdinaryGeometry.EXACT)) { require(geometry.add(f[0]), "unique ordinary formation"); }
		}
		return geometry;
	}

	private static String footprint(String stats) throws IOException
	{
		final var changed = new TreeSet<String>();
		final var fields = new TreeSet<String>();
		for (String token : stats.split(";", -1))
		{
			final String[] pair = token.split(":", -1);
			require(pair.length == 3 && fields.add(pair[0]), "passive stat pair");
			final double absent = Double.parseDouble(pair[1]), present = Double.parseDouble(pair[2]);
			require(Double.isFinite(absent) && Double.isFinite(present), "finite passive stats");
			if (NATIVE_STATS.contains(pair[0]) && absent != present) { changed.add(pair[0]); }
		}
		require(fields.size() == 18 && fields.containsAll(NATIVE_STATS), "complete passive stock read");
		return changed.isEmpty() ? "-" : String.join(",", changed);
	}

	private static String field(List<String> manifest, String name) throws IOException
	{ return AcademyDiscoveryProbe072.entry(manifest, name); }

	private AcademyPassiveWork072() { }
}
