package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;

/** Bind offered-damage laws to the curriculum, independently of native admission, settlement and learning. */
public final class AcademyDamageLawWork072
{
	private static final String SCHEMA = "ACADEMY_DAMAGE_LAW_WORK/1";
	private static final String FILE = "ranks.tsv";
	private static final String SCOPE = "OFFERED_DAMAGE_DISTRIBUTION_AT_ADMITTED_IMPACT";
	private record Inventory(String engine, Map<String, String> ranks) { }
	record Work(String pin, Map<String, Model> ranks)
	{
		static final Work NONE = new Work("-", Map.of());
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 13)
		{ throw new IllegalArgumentException("AcademyDamageLawWork072 <owned run> <output> <discovery plan> <plan SHA>"
			+ " <Geo SHA> <physical rank inventory> <physical parity log> <log SHA> <historical magic inventory>"
			+ " <current magic inventory> <inventory SHA> <magic bridge log> <log SHA>"); }
		DatabaseFactory.disableForProcess();
		final Path owned = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		require(args[1].matches("[a-z][a-z0-9-]{0,39}"), "damage law output name");
		final Path output = owned.resolve(args[1]);
		require(!Files.exists(output, LinkOption.NOFOLLOW_LINKS), "new damage law work");
		final var plan = AcademyDiscoveryProbe072.manifest(AcademyCampaign.plain(Path.of(args[2])), args[3]);
		final var laws = field(plan, "laws").split("\t", -1);
		require(laws.length == 3 && args[4].matches("[0-9a-f]{64}"), "expected damage definitions, stock and Geo");
		final var physical = inventory(args[5], laws[0], AcademyPhysicalDamageLaw.SCHEMA, laws[2]);
		final var historicalMagic = inventory(args[8], laws[1], AcademyMagicDamageLaw.SCHEMA, laws[2]);
		final var magic = inventory(args[9], args[10], AcademyMagicDamageLaw.SCHEMA, laws[2]);
		final String engine = AcademyKnowledge.enginePin();
		require(physical.engine().equals(engine) && magic.engine().equals(engine) && !historicalMagic.engine().equals(engine)
			&& magic.ranks().equals(historicalMagic.ranks()), "same current damage engine and unchanged magic rank domain");
		final var physicalWitness = pinned(args[6], args[7]);
		final var magicWitness = pinned(args[11], args[12]);
		require(physicalWitness.stream().filter(l -> l.startsWith("ACADEMY_PHYSICAL_PARITY ")).count() == 10
			&& physicalWitness.stream().anyMatch(l -> l.startsWith("ACADEMY_PHYSICAL_PARITY case=PVE_BOW "))
			&& physicalWitness.stream().anyMatch(l -> l.startsWith("ACADEMY_PHYSICAL_PARITY case=PVP_FLAT_SHIELD_EVASION_ONE_DRAW ")),
			"independent stock PvE and PvP physical law witnesses");
		final String bridge = "ACADEMY_MAGIC_DAMAGE_BRIDGE\t" + engine + "\t" + laws[2] + "\t" + args[4] + "\t";
		require(magicWitness.stream().filter(l -> l.startsWith(bridge) && l.substring(bridge.length()).matches("[0-9a-f]{64}")).count() == 1
			&& magicWitness.stream().filter(l -> l.startsWith("ACADEMY_MAGIC_PARITY case=BRIDGE_PVE ") && l.contains(" calls=192 ")).count() == 1
			&& magicWitness.stream().filter(l -> l.startsWith("ACADEMY_MAGIC_PARITY case=BRIDGE_PVP ") && l.contains(" calls=192 ")).count() == 1,
			"independent current engine magic law bridge");
		final var scopes = new TreeMap<String, Model>();
		physical.ranks().keySet().forEach(rank -> scopes.put(rank, Model.PHYSICAL_DAMAGE_LAW));
		for (String rank : magic.ranks().keySet())
		{ require(scopes.putIfAbsent(rank, Model.MAGICAL_DAMAGE_LAW) == null, "physical and magical ranks have separate guards"); }
		Files.createDirectory(output);
		try (var out = writer(output.resolve(FILE)))
		{
			row(out, "rank", "model");
			for (var entry : scopes.entrySet()) { row(out, entry.getKey(), entry.getValue()); }
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "planSha", args[3]);
			row(out, "index", field(plan, "index"));
			row(out, "engine", engine);
			row(out, "stock", laws[2]);
			row(out, "geo", args[4]);
			row(out, "scope", SCOPE);
			row(out, "admissionGuard", "EXACT_ORDINARY_RANK_AND_STOCK_CASTER_RECIPIENT_STATE_AT_HANDLER");
			row(out, "physical", physical.ranks().size(), laws[0], args[7]);
			row(out, "magic", magic.ranks().size(), laws[1], args[10], args[12]);
			row(out, "verifiedRows", 0);
			row(out, "qualificationAndBlindCredit", 0);
			row(out, "fileSha256", FILE, digest(output.resolve(FILE)));
		}
		System.out.printf("ACADEMY_DAMAGE_LAW_WORK physical=%d magic=%d%n", physical.ranks().size(), magic.ranks().size());
	}

	static Work read(Path root, String pin, String planPin, String index, String laws, String geo) throws IOException
	{
		final var path = AcademyCampaign.plain(root);
		final var rows = pinned(path.resolve("summary.tsv").toString(), pin);
		require(rows.getFirst().equals(SCHEMA) && field(rows, "planSha").equals(planPin) && field(rows, "index").equals(index)
			&& field(rows, "engine").equals(AcademyKnowledge.enginePin()) && laws.endsWith("\t" + field(rows, "stock"))
			&& field(rows, "geo").equals(geo) && field(rows, "scope").equals(SCOPE)
			&& rows.contains("verifiedRows\t0") && rows.contains("qualificationAndBlindCredit\t0"), "same damage applicability plan");
		final var ranks = new TreeMap<String, Model>();
		try (var in = reader(table(path, rows, FILE)))
		{
			header(in, "rank", "model");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2 && f[0].matches("[0-9]+:[0-9]+"), "damage model rank row");
				final var model = Model.valueOf(f[1]);
				require((model == Model.PHYSICAL_DAMAGE_LAW || model == Model.MAGICAL_DAMAGE_LAW)
					&& ranks.putIfAbsent(f[0], model) == null, "unique damage law");
			}
		}
		return new Work(pin, Map.copyOf(ranks));
	}

	static String scope(Model damage) { return damage.name() + ":" + SCOPE; }

	private static Inventory inventory(String file, String pin, String schema, String stock) throws IOException
	{
		final var lines = pinned(file, pin);
		final var provenance = lines.getFirst().split("\t", -1);
		require(provenance.length == 4 && provenance[0].equals(schema) && provenance[3].equals(stock)
			&& lines.get(1).equals("rank\ttarget"), "same stock damage rank definitions");
		final var ranks = new TreeMap<String, String>();
		for (String row : lines.subList(2, lines.size()))
		{
			final var f = row.split("\t", -1);
			require(f.length == 2 && f[0].matches("[0-9]+:[0-9]+") && ranks.putIfAbsent(f[0], f[1]) == null, "one stock target per rank");
		}
		return new Inventory(provenance[2], Map.copyOf(ranks));
	}

	private static List<String> pinned(String file, String pin) throws IOException
	{
		final var path = AcademyCampaign.plain(Path.of(file));
		require(digest(path).equals(pin), "exact damage law evidence pin");
		return Files.readAllLines(path);
	}

	private static String field(List<String> rows, String name) throws IOException { return AcademyDiscoveryProbe072.entry(rows, name); }

	private AcademyDamageLawWork072() { }
}
