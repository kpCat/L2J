package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.TreeMap;

/** Price the extra scenes required by an equipped passive, conditional on a real first stock witness. */
public final class AcademyEquipmentWitnessWork072
{
	private static final String EQUIPPED = "MODEL_ON_EQUIPPED_STOCK_RANK";
	private static final String SCHEMA = "ACADEMY_EQUIPMENT_WITNESS_WORK/1";
	private static final String WORK = "equipped-witness-agenda.tsv";
	private record Member(String fixture, String family, String providers) { }

	public static void main(String[] args) throws IOException
	{
		require(args.length == 6 && args[1].matches("[a-z0-9-]{1,40}"), "<owned run> <output> <queue> <queue SHA> <equipped work> <SHA>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), output = root.resolve(args[1]);
		final Path queue = Path.of(args[2]), proof = Path.of(args[4]);
		final var current = manifest(queue, args[3], "ACADEMY_FACTORIZED_QUEUE/1");
		final var stock = manifest(proof, args[5], "ACADEMY_PASSIVE_FAMILY_WORK/2");
		final String index = field(current, "index");
		require(field(stock, "index").equals(index) && field(stock, "actuallyClosedAtAcceptedBoundary").equals(field(current, "acceptedDriverClosures")),
			"same equipped source baseline");
		final var members = new TreeMap<String, Member>();
		try (var in = reader(table(proof, stock, "work-by-driver.tsv.gz")))
		{
			require(in.readLine().endsWith("\tpassiveValues\tpassiveProviders"), "equipped native-family proof columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 23, "equipped work record");
				if (!f[18].equals(EQUIPPED)) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(f[3].equals("false") && objective.fixturePin().equals(f[1]) && !f[21].equals("-") && !f[22].isEmpty()
					&& java.util.Arrays.stream(f[22].split(";", -1)).allMatch(s -> AcademyStockEquipment072.state(objective, s, 1d))
					&& members.putIfAbsent(f[0], new Member(f[1], f[19], f[22])) == null,
					"exact numerical passive and deterministic equipped provider");
			}
		}
		require(members.size() == Integer.parseInt(field(stock, "modelOpeningObservations")), "complete equipped proof denominator");
		final var fresh = new HashMap<String, Member>();
		int drivers = 0, holdouts = 0;
		try (var in = reader(table(queue, current, "driver-agenda.tsv.gz")))
		{
			require(in.readLine().startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\tacceptedNativeMeasurement\t"),
				"current queue columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", 7);
				require(f.length == 7, "current driver row");
				drivers++;
				if (f[3].equals("true")) { holdouts++; }
				final var member = members.remove(f[0]);
				if (member == null) { continue; }
				require(member.fixture().equals(f[1]) && f[3].equals("false"), "same current non-holdout fixture");
				if (f[4].equals(EQUIPPED) && f[5].equals("false")) { fresh.put(f[0], member); }
			}
		}
		require(drivers == AcademyProgram070.DRIVER_COUNT && holdouts == AcademyProgram070.HOLDOUT_COUNT && members.isEmpty(),
			"same full queue and untouched holdouts");
		final int success = 3 * AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);
		Files.createDirectory(output);
		try (var out = writer(output.resolve(WORK)))
		{
			row(out, "driver", "fixture", "family", "providers", "nativeFirstWitness", "followupsIfAllExact", "followupsOnStockMismatch");
			for (var entry : new TreeMap<>(fresh).entrySet())
			{
				final var member = entry.getValue();
				row(out, entry.getKey(), member.fixture(), member.family(), member.providers(), 1, 0, "ORIGINAL_NATIVE_STAGE_REQUIREMENTS");
			}
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "equipmentRule", AcademyStockEquipment072.SCHEMA);
			row(out, "queue", args[3]);
			row(out, "proof", args[5]);
			row(out, "index", index);
			row(out, "originalDrivers", drivers);
			row(out, "independentBlind", holdouts);
			row(out, "candidateEquippedScenes", fresh.size());
			row(out, "oldScenarioSuccessfulCycleJobs", (long) success * fresh.size());
			row(out, "conditionalFirstWitnessJobs", fresh.size());
			row(out, "conditionalFollowupJobsAvoided", (long) (success - 1) * fresh.size());
			row(out, "assumptions", "ALL_COMPONENTS_ACTUALLY_EXACT_NO_RETRIES_NO_CROSS_SCENE_SHARING");
			row(out, "fallback", "UNCOVERED_COMPONENTS_KEEP_NATIVE_REQUIREMENTS");
			row(out, "appliedToAcceptedCourse", 0);
			row(out, "verifiedRows", 0);
			row(out, "fullCourseEta", "UNAVAILABLE");
			row(out, "fileSha256", WORK, digest(output.resolve(WORK)));
		}
		System.out.printf("ACADEMY_EQUIPMENT_WITNESS_WORK drivers=%d candidateScenes=%d conditionalFollowups=%d%n",
			drivers, fresh.size(), (long) (success - 1) * fresh.size());
	}

	private AcademyEquipmentWitnessWork072() { }
}
