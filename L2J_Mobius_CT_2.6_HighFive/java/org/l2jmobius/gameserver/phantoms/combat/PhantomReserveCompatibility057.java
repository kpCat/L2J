package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.isHash;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.phantoms.combat.PhantomPublishedModelCompatibility.Model;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.Plan;

/** Reviewed change of runtime JAR for the original sealed 056 course. */
final class PhantomReserveCompatibility057
{
	// Bounded stock replay on the sealed 056 runner/core (128 comparisons), including SS/SPS/BSS and precharge.
	static final String PARITY = "7fa4c15e6b21c47ce13650bda035dd952270bf137d6f273f3f586c05bb96ca2d";
	// Six exact cells of the sealed 057 plan: BOW/CROSSBOW stock and last ammo, SPS and BSS.
	static final String DIRECT_PARITY = "c7064304410e49a057f6e9a9fe2146111ec61d5891d8702db4227596a5981665";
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
	private static final List<String> PUBLISHED_UNCHANGED = UNCHANGED.stream()
		.filter(name -> !name.equals(MODEL + "actor.Player") && !name.equals(MODEL + "actor.Creature")
			&& !name.equals(COMBAT + "PhantomCombatStockLoadout")).toList();
	private static final List<String> PUBLISHED_REPLAYED = Stream.concat(REPLAYED.stream(),
		Stream.of(MODEL + "actor.Player", MODEL + "actor.Creature", MODEL + "effects.AbstractEffect", COMBAT + "L2jCombatBackend", COMBAT + "PhantomAreaControl131",
			COMBAT + "PhantomCombatStockLoadout", "org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay",
			"org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager", "org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager")).toList();
	static final Model RESERVE = new Model("056", PhantomReserveShots055.MODEL, PhantomShotSimIndex.RESERVE_POLICY,
		PUBLISHED_UNCHANGED, PUBLISHED_REPLAYED, PARITY);
	static final Model DIRECT = new Model("057", PhantomReserveCourse056.DIRECT_MODEL, PhantomReserveCourse056.DIRECT_POLICY,
		Stream.concat(PUBLISHED_UNCHANGED.stream(), Stream.of(COMBAT + "PhantomDirectCombat057")).toList(), PUBLISHED_REPLAYED, DIRECT_PARITY);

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

	static void check(Path dist, Plan plan, String declaration) throws IOException
	{
		require(plan.live() && !plan.direct() && PhantomSimCompatibility052.current(), "FIXTURE");
		final var historical = historical(dist.resolve("tools/combat-training-056"), plan);
		final Path loaded = PhantomSimCompatibility052.loadedJar(PhantomReserveCompatibility057.class);
		if (historical.sha().equals(fileFingerprint(loaded))) { return; }
		final var review = PhantomSimCompatibility052.reviewForPublishedModels(dist);
		if (review.models().isEmpty())
		{
			verifyBridge(plan, historical, loaded, review.reserve());
			return;
		}
		PhantomPublishedModelCompatibility.verify(RESERVE, historical.core(),
			PhantomReserveCourse056.reviewSource(plan, declaration, historical.sha()), PhantomPublishedModelCompatibility.loadedCore(dist),
			review.models().get(RESERVE.id()));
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
