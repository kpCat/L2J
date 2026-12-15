package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Provenance for omitted native starts. The same evidence cannot grant native course credit. */
final class AcademyInitialStockObligations072
{
	static final String FILE = "stock-obligations.tsv";
	private static final String SCHEMA = "ACADEMY_INITIAL_STOCK_OBLIGATIONS/1";
	private static final String[] COLUMNS = { "driver", "fixture", "work", "products", "proof", "evidence", "courseCredit" };
	private static final String SHA = "[a-f0-9]{64}";
	private static final Set<String> OPENING_PRODUCTS = Set.of("HIT", "CRITICAL", "MISS", "CONTACT", "HP_LOSS", "CP_LOSS", "SOULSHOT");

	private enum Work { STOCK_PASSIVE, PASSIVE_AFTER_ACQUISITION, STOCK_PASSIVE_FAMILY, CALIBRATED_OPENING }
	private record Obligation(String fixture, Work work, String products, String proof, String evidence) { }

	private final String index;
	private final String initial;
	private final String wave;
	private final String frontier;
	private final String passives;
	private final Map<String, Obligation> obligations = new TreeMap<>();

	private AcademyInitialStockObligations072(String index, String initial, String wave, String frontier, String passives)
	{
		this.index = index;
		this.initial = initial;
		this.wave = wave;
		this.frontier = frontier;
		this.passives = passives;
	}

	static AcademyInitialStockObligations072 readOrigins(Path root, List<String> initial, String initialPin,
		String[] paths, Map<String, String> expected) throws IOException
	{
		final Path waveRoot = owned(root, paths[0]), frontierRoot = owned(root, paths[1]), passiveRoot = owned(root, paths[2]);
		final String wavePin = field(initial, "sourceWave"), index = field(initial, "index");
		final var wave = manifest(waveRoot, wavePin, "ACADEMY_NATIVE_WORK_WAVE/1");
		final String environment = field(initial, "sourceWaveEnvironment");
		require(field(wave, "index").equals(index) && field(wave, "environment").equals(environment)
			&& field(wave, "nativeReceipts").equals("0"), "exact source wave of omitted native starts");
		final String frontierPin = field(wave, "frontier"), passivePin = field(wave, "completePassiveFamilyWork");
		final var frontier = manifest(frontierRoot, frontierPin, "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		require(field(frontier, "index").equals(index) && field(frontier, "environment").equals(environment)
			&& field(frontier, "acceptedNativeRowsWritten").equals("0"), "same stock frontier and preserved native rows");
		final var passive = manifest(passiveRoot, passivePin, AcademyPassivePaperdoll072.Mode.REMAINING.schema);
		require(field(passive, "inputQueue").equals(frontierPin), "same stock frontier for supplemental passive evidence");
		final var result = new AcademyInitialStockObligations072(index, initialPin, wavePin, frontierPin, passivePin);
		result.readFrontier(table(frontierRoot, frontier, "model-exclusions.tsv.gz"), expected);
		final var models = AcademyPassivePaperdoll072.read(passiveRoot, passivePin, index, field(initial, "catalogue"), environment,
			AcademyPassivePaperdoll072.Mode.REMAINING);
		for (var entry : models.entrySet())
		{
			final var opening = entry.getValue();
			result.add(expected, entry.getKey(), new Obligation(opening.fixture(), Work.STOCK_PASSIVE_FAMILY, "PASSIVE_CALCULATORS",
				passivePin, digestEvidence(opening.family(), opening.paperdoll(), opening.values())));
		}
		require(field(wave, "nativeStartsRemovedByAdditionalPassives").equals(Integer.toString(models.size())),
			"all supplemental passive schedules are accounted for");
		final int beforeOpenings = result.obligations.size();
		result.readOpenings(table(waveRoot, wave, "stock-complete-openings.tsv"), expected);
		require(field(wave, "completeStockOpenings").equals(Integer.toString(result.obligations.size() - beforeOpenings))
			&& field(wave, "modelStartsRemoved").equals(Integer.toString(result.obligations.size()))
			&& result.obligations.keySet().equals(expected.keySet()), "all and only omitted stock starts have exact provenance");
		return result;
	}

	private static Path owned(Path root, String name) throws IOException
	{
		final Path path = AcademyCampaign.plain(Path.of(name));
		require(!path.equals(root) && (path.startsWith(root)
			|| AcademyFactorizedPlan.ownedRun(path.getParent()).getParent().equals(root.getParent())), "owned stock evidence source");
		return path;
	}

	private void readFrontier(Path source, Map<String, String> expected) throws IOException
	{
		try (var in = reader(source))
		{
			header(in, "shard", "driver", "fixture", "proof", "acquisitionLaw", "acquisitionProof");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 6 && f[3].matches(SHA), "verified passive frontier row");
				final boolean conditional = !f[4].equals("-");
				require(conditional ? f[4].matches(SHA) && f[5].matches(SHA) : f[5].equals("-"), "paired stock acquisition law and evidence");
				add(expected, f[1], new Obligation(f[2], conditional ? Work.PASSIVE_AFTER_ACQUISITION : Work.STOCK_PASSIVE,
					"PASSIVE_CALCULATORS", f[3], conditional ? f[4] + ":" + f[5] : "-"));
			}
		}
	}

	private void readOpenings(Path source, Map<String, String> expected) throws IOException
	{
		try (var in = reader(source))
		{
			header(in, "shard", "driver", "fixture", "representative", "openingFamily", "stockForecast", "rollPlan", "rollEvidence",
				"rollInputScope", "knownProducts", "nativeCourseCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 11 && f[4].matches(SHA) && f[5].matches(SHA) && f[6].matches(SHA) && f[7].matches(SHA)
					&& f[10].equals("NONE"), "calibrated opening with an exact forecast and native roll evidence");
				add(expected, f[1], new Obligation(f[2], Work.CALIBRATED_OPENING, f[9], f[7], f[4] + ":" + f[5] + ":" + f[6]));
			}
		}
	}

	private void add(Map<String, String> expected, String id, Obligation obligation) throws IOException
	{
		require(obligation.fixture().equals(expected.get(id)) && valid(obligation)
			&& obligations.putIfAbsent(id, obligation) == null, "exact unique stock obligation for the original fixture");
	}

	private static boolean valid(Obligation obligation)
	{
		if (!obligation.fixture().matches(SHA) || !obligation.proof().matches(SHA)) { return false; }
		if (obligation.work() == Work.CALIBRATED_OPENING)
		{
			final var products = new HashSet<>(List.of(obligation.products().split(",", -1)));
			return products.containsAll(List.of("HIT", "CRITICAL", "MISS")) && OPENING_PRODUCTS.containsAll(products)
				&& obligation.evidence().matches(SHA + ":" + SHA + ":" + SHA);
		}
		return obligation.products().equals("PASSIVE_CALCULATORS") && switch (obligation.work())
		{
			case STOCK_PASSIVE -> obligation.evidence().equals("-");
			case PASSIVE_AFTER_ACQUISITION -> obligation.evidence().matches(SHA + ":" + SHA);
			case STOCK_PASSIVE_FAMILY -> obligation.evidence().matches(SHA);
			default -> false;
		};
	}

	private static String digestEvidence(String family, String paperdoll, String values)
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\t", family, paperdoll, values) + "\n");
	}

	void write(Path file) throws IOException
	{
		try (var out = writer(file))
		{
			row(out, SCHEMA, index, initial, wave, frontier, passives, "NO_COURSE_CREDIT");
			row(out, (Object[]) COLUMNS);
			for (var entry : obligations.entrySet())
			{
				final var fact = entry.getValue();
				row(out, entry.getKey(), fact.fixture(), fact.work(), fact.products(), fact.proof(), fact.evidence(), "NONE");
			}
		}
	}

	static void verify(Path file, String index, String initialPin, String sourceWave, Map<String, String> expected) throws IOException
	{
		final var seen = new HashSet<String>();
		try (var in = reader(file))
		{
			final String banner = in.readLine();
			require(banner != null, "stock provenance header");
			final var id = banner.split("\t", -1);
			require(id.length == 7 && id[0].equals(SCHEMA) && id[1].equals(index) && id[2].equals(initialPin)
				&& id[3].equals(sourceWave) && id[4].matches(SHA) && id[5].matches(SHA) && id[6].equals("NO_COURSE_CREDIT"),
				"same admitted stock lineage");
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && f[1].equals(expected.get(f[0])) && f[6].equals("NONE") && seen.add(f[0]),
					"one non-promoting stock evidence row per fixture");
				final Work work;
				try { work = Work.valueOf(f[2]); }
				catch (IllegalArgumentException failure) { throw new IOException("unknown stock evidence work", failure); }
				require(valid(new Obligation(f[1], work, f[3], f[4], f[5])), "validated stock evidence format");
			}
		}
		require(seen.equals(expected.keySet()), "complete set of admitted stock omissions");
	}
}
