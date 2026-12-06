package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Bounded replay of real 049 stock contexts, and negative controls for a new approved binary. */
public final class PhantomSimCompatibility054Checks
{
	public static void main(String[] args) throws Exception
	{
		switch (args[0])
		{
			case "parity" -> parity();
			case "model" ->
			{
				final var candidate = Path.of(args[1]).toRealPath();
				final var historical = Path.of(args[2]).toRealPath();
				System.out.println("jar\t" + PhantomSimCompatibility052.fileFingerprint(candidate));
				System.out.println("code\t" + PhantomSimCompatibility052.gameCodeFingerprint(candidate));
				System.out.println("oldModel\t" + PhantomSimCompatibility052.courseModelFingerprint(historical));
				System.out.println("newModel\t" + PhantomSimCompatibility052.courseModelFingerprint(candidate));
			}
			case "manifest" -> manifest();
			default -> throw new IllegalArgumentException("Unknown 054 compatibility check");
		}
	}

	private static void parity() throws Exception
	{
		final Path stock = Path.of(".").toRealPath();
		try
		{
			StockCombatTrainingCapture.start(stock);
			final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
			final var proof = new StringBuilder();
			int comparisons = 0;
			for (int[] key : List.of(new int[] { 4, 22, 2499, 18320 }, new int[] { 0, 5, 4027, 20120 }, new int[] { 10, 3, 4027, 18003 }))
			{
				final var profession = PlayerClass.getPlayerClass(key[0]);
				final var weapon = (Weapon) ItemData.getInstance().getTemplate(key[2]);
				final var variant = PhantomCombatStockLoadout.describe(weapon, PhantomCombatStockLoadout.expertiseAt(profession, key[1]));
				final var fixture = StockCombatTrainingCapture.capture(generator, null, key[0], key[1], variant, key[3], false, null).solo();
				check(!fixture.skills().isEmpty(), "Replay has no contender for " + profession);
				proof.append(fixture.fingerprint()).append('\n');
				for (int opening = -1; opening < fixture.skills().size(); opening++)
				{
					for (long seed = 52049; seed <= 52056; seed++)
					{
						proof.append(opening).append('\t').append(seed).append('\t')
							.append(PhantomCombatScalarTraining.compare(fixture, opening, seed)).append('\n');
						comparisons++;
					}
				}
			}
			final var codeSource = PhantomCombatScalarTraining.class.getProtectionDomain().getCodeSource().getLocation();
			System.out.println("MODEL_CODE_SOURCE " + codeSource);
			final Path loaded = Path.of(codeSource.toURI()).toRealPath();
			if (Files.isRegularFile(loaded)) { System.out.println("049_MODEL_SHA " + PhantomSimCompatibility052.fileFingerprint(loaded)); }
			final String witness = PhantomCombatScenarioGenerator.digest(proof.toString());
			System.out.println("049_PARITY comparisons=" + comparisons + " sha256=" + witness);
			check(PhantomSimCompatibility052.LEGACY_PARITY.equals(witness), "Candidate no-shot witness diverged from the original 049 model");
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void manifest() throws Exception
	{
		final String jar = "1".repeat(64), code = "2".repeat(64), oldModel = "3".repeat(64), model = "4".repeat(64);
		final String parity = PhantomSimCompatibility052.LEGACY_PARITY, terminal = "6".repeat(64), publication = "7".repeat(64), index = "8".repeat(64);
		final String approved = String.join("\n", "combat-sim-reviewed/054/1", "jar\t" + jar, "code\t" + code,
			"oldModel\t" + oldModel, "newModel\t" + model,
			String.join("\t", "049", PhantomSimCompatibility052.GENERATION, PhantomSimCompatibility052.PLAN,
				PhantomSimCompatibility052.INPUT, PhantomSimCompatibility052.ARTIFACT, PhantomSimCompatibility052.STOCK,
				PhantomSimCompatibility052.CUTOFF, PhantomSimCompatibility052.TERMINAL,
				PhantomSimCompatibility052.START.toString(), parity)) + '\n';
		final var legacyOnly = PhantomSimCompatibility052.parseReview(approved);
		check(legacyOnly.shot() == null && legacyOnly.jar().equals(jar) && legacyOnly.parity().equals(parity), "legacy-only review");
		final var paid = PhantomSimCompatibility052.parseReview(approved + PhantomSimCompatibility052.SHOT_REVIEW_PREFIX
			+ String.join("\t", terminal, publication, index) + '\n');
		check(paid.shot().terminal().equals(terminal) && paid.shot().publication().equals(publication)
			&& paid.shot().index().equals(index), "exact 053 proof pins");
		for (String foreign : List.of(approved.replace(PhantomSimCompatibility052.PLAN, "0".repeat(64)), approved.replace(parity, "0".repeat(64)),
			approved.replace(PhantomSimCompatibility052.START.toString(), "2026-12-13T00:00:00Z"), approved + "\n",
			approved + PhantomSimCompatibility052.SHOT_REVIEW_PREFIX.replace(PhantomSimCompatibility052.SHOT_PLAN, "0".repeat(64))
				+ String.join("\t", terminal, publication, index) + '\n'))
		{
			try { PhantomSimCompatibility052.parseReview(foreign); }
			catch (IOException expected) { continue; }
			throw new AssertionError("Foreign proof admitted");
		}
		System.out.println("054 reviewed compatibility exact pins and foreign-proof rejection: PASS");
	}

	private static void check(boolean admitted, String evidence)
	{
		if (!admitted) { throw new AssertionError(evidence); }
	}
}
