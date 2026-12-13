package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** Prospective cross-layout validation. Its work orders cannot promote any driver or learned row. */
public final class AcademyTacticalCurriculum072
{
	static final String SCHEMA = "ACADEMY_TACTICAL_CURRICULUM/1";
	static final String ORDERS = "unit\tlayout\tdriver\tfixture\tseed";
	private static final List<Phase> PHASES = List.of(Phase.FIT, Phase.QUALIFICATION, Phase.BLIND_CHOICE);
	private static final int ORIGINAL_DRIVERS = 319108;
	private static final int ORIGINAL_COMPARISONS = 8711;
	private static final int ORIGINAL_HOLDOUTS = 26;

	private record Driver(String id, String fixture, String diagnostic, String layout, Product product, boolean holdout) { }
	private record Panel(String name, List<List<Driver>> stages, Set<String> layouts, int minimum) { }

	public static void main(String[] args) throws IOException
	{
		require(args.length == 7, "<owned run> <catalogue> <catalogue SHA> <index SHA> <queue summary> <queue SHA> <output name>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path catalogue = AcademyCampaign.plain(Path.of(args[1]));
		final Path manifest = AcademyCampaign.plain(catalogue.resolve("summary.tsv"));
		require(digest(manifest).equals(args[2]), "tactical catalogue pin");
		final Path queue = AcademyCampaign.plain(Path.of(args[4]));
		require(digest(queue).equals(args[5]) && args[6].matches("[a-z0-9-]{1,64}"), "tactical queue pin and new output");
		final var generated = compile(catalogue, Files.readAllLines(manifest), args[3], args[2], Files.readAllLines(queue),
			args[5], root.resolve(args[6]));
		System.out.printf("ACADEMY_TACTICAL_CURRICULUM comparisons=%d conditionalJobsSaved=%d acceptedNativeCredit=0%n",
			ORIGINAL_COMPARISONS, generated);
	}

	private static long compile(Path catalogue, List<String> manifest, String index, String cataloguePin, List<String> queue,
		String queuePin, Path out) throws IOException
	{
		final var workload = Files.readAllLines(table(catalogue, manifest, "workload.tsv"));
		require(AcademyDiscoveryProbe072.entry(workload, "acceptedIndexSha256").equals(index), "tactical accepted index");
		require(queue.getFirst().equals("ACADEMY_FACTORIZED_QUEUE/1") && AcademyDiscoveryProbe072.entry(queue, "index").equals(index)
			&& AcademyDiscoveryProbe072.entry(queue, "catalogue").equals(cataloguePin), "pinned current work for the same catalogue");
		final var environment = queue.stream().filter(line -> line.matches("environment(\t[0-9a-f]{64}){3}")).findFirst().orElseThrow().split("\t");
		final var comparisons = new TreeMap<String, Driver>();
		final var candidates = new TreeMap<String, TreeMap<String, List<Driver>>>();
		final var protectedFixtures = new HashSet<String>();
		int drivers = 0, holdouts = 0;
		try (var in = reader(table(catalogue, manifest, "drivers.tsv.gz")))
		{
			AcademyDiscoveryPlan072.header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source",
				"firstRank", "secondRank", "definitionObligation", "contextObligation", "candidateRules", "nativeObligation",
				"diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 14, "tactical driver record");
				drivers++;
				final Product product = switch (fields[11])
				{
					case "NATIVE_CHOICE" -> Product.CHOICE;
					case "NATIVE_GROUP" -> Product.GROUP;
					case "NATIVE_EFFECT" -> Product.EFFECT;
					case "NATIVE_DISCOVER_AND_QUALIFY" -> null;
					default -> throw new IOException("Unknown original tactical obligation " + fields[11]);
				};
				if (product == null) { continue; }
				final var objective = AcademyObjectivePlan.decode(fields[0]);
				final String layout = objective.leftSize() + "x" + objective.rightSize();
				final var parts = fields[12].split("/", 3);
				require(parts.length == 3 && parts[0].equals(Character.toString(objective.domain()))
					&& parts[1].equals(layout) && objective.product() == product && objective.fixturePin().equals(fields[1]),
					"tactical objective and fixture identity");
				final var driver = new Driver(fields[0], fields[1], fields[12], layout, product, !objective.blindFixturePin().isEmpty());
				require(comparisons.putIfAbsent(driver.id(), driver) == null, "unique tactical driver");
				if (driver.holdout())
				{
					holdouts++;
					protectedFixtures.add(driver.fixture());
					protectedFixtures.add(objective.blindFixturePin());
				}
				else if (objective.domain() == 'o' && (product == Product.CHOICE || product == Product.GROUP)
					&& (objective.support() && objective.effect().equals("HEAL") || !objective.support() && objective.first() == 0))
				{
					// The binding shape identifies the hypothesis. Layout and actual native state are inputs.
					candidates.computeIfAbsent(parts[2], unused -> new TreeMap<>())
						.computeIfAbsent(layout, unused -> new ArrayList<>()).add(driver);
				}
			}
		}
		require(drivers == ORIGINAL_DRIVERS && comparisons.size() == ORIGINAL_COMPARISONS && holdouts == ORIGINAL_HOLDOUTS,
			"full original scope and holdouts");
		final var panels = new TreeMap<String, Panel>();
		final var membership = new TreeMap<String, String>();
		long replaced = 0, reserved = 0;
		for (var entry : candidates.entrySet())
		{
			entry.getValue().values().removeIf(layout -> layout.stream().anyMatch(driver -> protectedFixtures.contains(driver.fixture())));
			final var panel = reserve(entry.getKey(), entry.getValue(), index);
			if (panel == null) { continue; }
			panels.put(panel.name(), panel);
			replaced += panel.minimum() * 2L * PHASES.size() * panel.layouts().size();
			reserved += panel.stages().stream().mapToLong(stage -> 2L * stage.size()).sum();
			for (String layout : panel.layouts())
			{
				for (var member : entry.getValue().get(layout))
				{ require(membership.putIfAbsent(member.id(), panel.name()) == null, "single prospective panel"); }
			}
		}
		Files.createDirectory(out);
		try (var map = writer(out.resolve("tactical-members.tsv")); var units = writer(out.resolve("tactical-units.tsv")))
		{
			row(map, "driver", "fixture", "originalDiagnostic", "panel", "currentWork");
			for (var driver : comparisons.values())
			{
				final String panel = membership.getOrDefault(driver.id(), "-");
				row(map, driver.id(), driver.fixture(), driver.diagnostic(), panel, driver.holdout() ? "ORIGINAL_INDEPENDENT_BLIND"
					: panel.equals("-") ? "ORIGINAL_NATIVE" : "ORIGINAL_NATIVE_PENDING_PANEL_VALIDATION");
			}
			row(units, "unit", "layouts", "pairsPerPhase", "qualificationPolicy");
			for (var panel : panels.values())
			{
				row(units, panel.name(), String.join(",", panel.layouts().stream().sorted().toList()), panel.stages().getFirst().size(),
					"INDEPENDENT_PHASES_AND_NATIVE_TRAJECTORY_REQUIRED");
			}
		}
		for (int phase = 0; phase < PHASES.size(); phase++)
		{
			final var kind = PHASES.get(phase);
			try (var work = writer(out.resolve(kind.name() + ".tsv")))
			{
				work.write(ORDERS);
				work.newLine();
				for (var panel : panels.values())
				{
					for (var driver : panel.stages().get(phase))
					{
						final long seed = seed(index, panel.name(), kind.name(), driver.fixture());
						row(work, panel.name(), driver.layout(), driver.id(), driver.fixture(), seed);
					}
				}
			}
		}
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, SCHEMA);
			row(summary, "catalogue", cataloguePin);
			row(summary, "index", index);
			row(summary, "priorQueue", queuePin);
			row(summary, "evaluationEngine", environment[1]);
			row(summary, "evaluationStock", environment[2]);
			row(summary, "evaluationGeo", environment[3]);
			row(summary, "comparisons", comparisons.size());
			row(summary, "holdoutsPreserved", holdouts);
			row(summary, "panels", panels.size());
			row(summary, "prospectivePanelMembers", membership.size());
			row(summary, "originalOnlyOrHoldout", comparisons.size() - membership.size());
			row(summary, "layoutRepresentativeScenarioJobsInPanels", replaced);
			row(summary, "panelPairJobsWithoutRefusalsOrRetries", reserved);
			row(summary, "conditionalScenarioJobsSaved", replaced - reserved);
			final String eligible = "disjointScenarioWithoutOtherNativeResidualEligible";
			final String cap = "disjointScenarioWithoutOtherNativeResidualAttemptCap";
			row(summary, "conditionalDisjointJobsEligible", Long.parseLong(AcademyDiscoveryProbe072.entry(queue, eligible)) - replaced + reserved);
			row(summary, "conditionalDisjointJobsWithRollAttemptCap", Long.parseLong(AcademyDiscoveryProbe072.entry(queue, cap)) - replaced + reserved);
			row(summary, "capacity14Days", AcademyDiscoveryProbe072.entry(queue, "capacity14Days"));
			row(summary, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(summary, "qualifiedJobsSaved", 0);
			row(summary, "verifiedRows", 0);
			row(summary, "assumption", "ROSTER_RESPONSE_AND_SCORE_TRANSPORT_UNPROVED");
			for (String file : List.of("tactical-members.tsv", "tactical-units.tsv", "FIT.tsv", "QUALIFICATION.tsv", "BLIND_CHOICE.tsv"))
			{ row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		return replaced - reserved;
	}

	private static Panel reserve(String name, TreeMap<String, List<Driver>> layouts, String index)
	{
		final var pools = new TreeMap<String, List<Driver>>();
		final var all = new HashSet<String>();
		for (var layout : layouts.entrySet())
		{
			final List<Driver> distinct = layout.getValue().stream().sorted(java.util.Comparator.comparing(Driver::id))
				.filter(driver -> all.add(driver.fixture())).toList();
			if (distinct.size() >= PHASES.size())
			{
				final var shuffled = new ArrayList<>(distinct);
				Collections.shuffle(shuffled, new Random(seed(index, name, layout.getKey())));
				pools.put(layout.getKey(), shuffled);
			}
		}
		if (pools.size() < 2) { return null; }
		final int minimum = AcademyAdaptivePlanner.eligibleJobsPerStage(pools.firstEntry().getValue().getFirst().product()) / 2;
		final int pairs = Math.max(minimum, pools.size());
		if (pools.values().stream().mapToInt(List::size).sum() < pairs * PHASES.size()) { return null; }
		final var stages = PHASES.stream().map(unused -> new ArrayList<Driver>()).toList();
		for (var pool : pools.values())
		{
			// Every layout is seen in every phase. Neither a fixture nor its pair is reused across phases.
			for (int i = 0; i < PHASES.size(); i++) { stages.get(i).add(pool.get(i)); }
		}
		int next = 0;
		for (int offset = PHASES.size(); next < (pairs - pools.size()) * PHASES.size(); offset++)
		{
			for (var pool : pools.values())
			{
				if (next == (pairs - pools.size()) * PHASES.size()) { break; }
				if (offset < pool.size()) { stages.get(next++ % PHASES.size()).add(pool.get(offset)); }
			}
		}
		return new Panel(name, stages.stream().map(List::copyOf).toList(), Set.copyOf(pools.keySet()), minimum);
	}

	private static long seed(String... coordinates)
	{
		try
		{
			final var hash = MessageDigest.getInstance("SHA-256").digest(String.join("\t", coordinates).getBytes(StandardCharsets.UTF_8));
			return ByteBuffer.wrap(hash).getLong();
		}
		catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
	}

	private AcademyTacticalCurriculum072() { }
}
