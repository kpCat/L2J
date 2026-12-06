package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.isHash;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.Plan;

/** Reviewed change of runtime JAR for the original sealed 056 course. */
final class PhantomReserveCompatibility057
{
	// Bounded stock replay on the sealed 056 runner/core (128 comparisons), including SS/SPS/BSS and precharge.
	static final String PARITY = "7fa4c15e6b21c47ce13650bda035dd952270bf137d6f273f3f586c05bb96ca2d";
	private static final String COMBAT = "org.l2jmobius.gameserver.phantoms.combat.";
	private static final String MODEL = "org.l2jmobius.gameserver.model.";
	private static final List<String> JARS = List.of("HikariCP-7.0.2.jar", "PhantomCombatTrainer.jar", "TrainerCore.jar",
		"slf4j-api-2.0.17.jar", "slf4j-simple-2.0.17.jar");
	private static final List<String> UNCHANGED = List.of(COMBAT + "PhantomCombatScenarioGenerator",
		COMBAT + "PhantomNativeCombatCapability", COMBAT + "PhantomCombatContextCatalog", COMBAT + "PhantomCombatStockLoadout",
		COMBAT + "PhantomCombatPairedEvidence", COMBAT + "PhantomCombatMatchedProjection", COMBAT + "PhantomNativeShotContext",
		COMBAT + "PhantomNativeShotControl", MODEL + "actor.Creature", MODEL + "actor.Player",
		MODEL + "actor.PlayerNativeWork", MODEL + "item.Weapon", MODEL + "item.type.WeaponType", MODEL + "itemcontainer.Inventory",
		MODEL + "skill.Skill");
	// Compare these shared paths through the original stock replay, cold publication and native controls.
	private static final List<String> REPLAYED = List.of(COMBAT + "PhantomCombatScalarTraining", COMBAT + "PhantomPaidCombatProjection",
		COMBAT + "PhantomReserveShots055", COMBAT + "PhantomReserveCourse056", COMBAT + "PhantomShotSimIndex",
		COMBAT + "PhantomPaidSimAdvisor", COMBAT + "PhantomNativeCombatAdvisor", COMBAT + "PhantomTacticalDecision",
		COMBAT + "PhantomCombatExperience", MODEL + "actor.PlayerNativeEvidence", MODEL + "stats.Formulas");

	record Historical(Path core, String sha) { }
	record Review(String plan, String source, String artifact, String core, String unchanged, String parity)
	{
		String row()
		{
			return line("056", plan, source, artifact, PhantomShotSimIndex.STOCK, PhantomReserveShots055.MODEL,
				PhantomShotSimIndex.RESERVE_POLICY, core, unchanged, parity);
		}
	}

	private PhantomReserveCompatibility057() { }

	static void check(Path dist, Plan plan) throws IOException
	{
		require(plan.live(), "FIXTURE");
		final var historical = historical(dist.resolve("tools/combat-training-056"), plan);
		final Path loaded = PhantomSimCompatibility052.loadedJar(PhantomReserveCompatibility057.class);
		if (historical.sha().equals(fileFingerprint(loaded))) { return; }
		verifyBridge(plan, historical, loaded, PhantomSimCompatibility052.reviewForReserve056(dist));
	}

	static Historical historical(Path tool, Plan plan) throws IOException
	{
		final Path manifest = tool.resolve("artifacts.tsv"), runner = tool.resolve("runner");
		final String artifact = PhantomReserveCourse056.read(manifest, 4096);
		require(plan.artifact().equals(PhantomCombatScenarioGenerator.digest(artifact)), "ARTIFACT");
		final var expected = new StringBuilder("combat-training-artifacts/056/1\n");
		String core = null;
		for (String name : JARS)
		{
			final String hash = fileFingerprint(runner.resolve(name));
			expected.append(line(name, hash));
			if (name.equals("TrainerCore.jar")) { core = hash; }
		}
		require(expected.toString().equals(artifact), "ARTIFACT");
		return new Historical(runner.resolve("TrainerCore.jar"), core);
	}

	static Review parseReview(String row) throws IOException
	{
		final String[] fields = row.split("\t", -1);
		require(fields.length == 10 && fields[0].equals("056") && isHash(fields[1]) && fields[2].matches("[a-f0-9]{40}")
			&& isHash(fields[3]) && isHash(fields[7]) && isHash(fields[8]) && PARITY.equals(fields[9]), "REVIEW");
		final var review = new Review(fields[1], fields[2], fields[3], fields[7], fields[8], fields[9]);
		require(review.row().equals(row + '\n'), "REVIEW");
		return review;
	}

	static Review review(Plan plan, Historical historical, Path candidate) throws IOException
	{
		final String unchanged = PhantomSimCompatibility052.classFingerprint(historical.core(), UNCHANGED);
		require(unchanged.equals(PhantomSimCompatibility052.classFingerprint(candidate, UNCHANGED)), "MODEL_CLOSURE");
		return new Review(plan.sha(), plan.source(), plan.artifact(), historical.sha(), unchanged, PARITY);
	}

	static void verifyBridge(Plan plan, Historical historical, Path loaded, Review reviewed) throws IOException
	{
		require(reviewed != null && reviewed.equals(review(plan, historical, loaded)), "REVIEW");
		PhantomSimCompatibility052.verifyLoadedModels(loaded, UNCHANGED);
		PhantomSimCompatibility052.verifyLoadedModels(loaded, REPLAYED);
	}
}
