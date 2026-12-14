package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;

import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** The checked stock entry points use one native threshold and one uniform integer draw. */
final class AcademyInitialThreshold072
{
	static final String AUTHORITY = "ACADEMY_STOCK_THRESHOLD/1:";
	private static final int BOUND = 100;
	// Reviewed bytecode of the probability reader, both stock comparisons and the native RNG adapter.
	// A different implementation requires a new proof of the same premises.
	private static final Map<String, String> CLASSES = Map.of(
		"org/l2jmobius/gameserver/model/stats/Formulas.class", "92fc72c1df158a9ad9b54c7a219c078eeeb3129b2f5dc1e68c1ba2d617e0c1ef",
		"org/l2jmobius/gameserver/phantoms/combat/AcademyTactics.class", "bf3d7b7f89e5ef9ba390b42f8f4c174ea4f800ed6bfb4941ffb68fc738d3d451",
		"org/l2jmobius/commons/util/Rnd.class", "74ce84e81d8dfd190f3c4b89d116c1daf63dd840fc3512e7c46f9ca301c6fb7e");

	static String proof(String contract, String engine) throws IOException
	{
		final boolean instant = contract.equals(AcademyInitialRoll072.INSTANT_VERSION + "/o");
		require(instant || contract.matches(AcademyInitialRoll072.VERSION + "/[op]/(?:MAGIC|PHYSICAL)/(?:STR|DEX|CON|INT|WIT|MEN)"),
			"stock threshold proof covers only the declared native comparison");
		require(Runtime.version().feature() == 25 && AcademyKnowledge.enginePin().equals(engine), "exact engine and JDK for the stock threshold proof");
		final var file = PhantomSimCompatibility052.strictLoadedJar(Formulas.class);
		require(file.equals(PhantomSimCompatibility052.strictLoadedJar(AcademyTactics.class))
			&& file.equals(PhantomSimCompatibility052.strictLoadedJar(Rnd.class)), "stock threshold reader and RNG from the pinned engine");
		try (var archive = new ZipFile(file.toFile()))
		{
			for (var entry : CLASSES.entrySet())
			{
				final var member = archive.getEntry(entry.getKey());
				require(member != null && member.getSize() > 0 && member.getSize() <= 512 * 1024, "bounded stock threshold bytecode");
				try (var in = archive.getInputStream(member))
				{
					final String measured = HexFormat.of().formatHex(sha256().digest(in.readNBytes(512 * 1024 + 1)));
					require(measured.equals(entry.getValue()), "changed stock threshold bytecode: " + entry.getKey());
				}
			}
		}
		verifyPartitions();
		// Actual rank, charge, caster and target stats are inputs at the chosen native boundary.
		// Selection, application, timing and downstream effects retain their separate phase proofs.
		return PhantomCombatScenarioGenerator.digest(String.join("\n", AUTHORITY, engine,
			instant ? "INTEGER_MAGIC_SUCCESS" : "FINITE_CONTINUOUS_EFFECT_RATE",
			"RND_GET_100:UNIFORM_0_THROUGH_99",
			"SAME_STOCK_RATE:COUNT_INTEGERS_STRICTLY_BELOW_THRESHOLD", new TreeMap<>(CLASSES).toString()));
	}

	private static void verifyPartitions() throws IOException
	{
		// The comparison can change only at integer thresholds. Verify both sides and equality
		// at each such boundary, including the two constant tails. Non-finite inputs stay outside.
		for (int boundary = 0; boundary <= BOUND; boundary++)
		{
			verifyPartition(Math.nextDown((double) boundary));
			verifyPartition(boundary);
			verifyPartition(Math.nextUp((double) boundary));
		}
	}

	private static void verifyPartition(double rate) throws IOException
	{
		int passing = 0;
		for (int draw = 0; draw < BOUND; draw++)
		{
			if (draw < rate) { passing++; }
		}
		require(Math.clamp(Math.ceil(rate) / BOUND, 0, 1) == (double) passing / BOUND,
			"stock integer threshold partition or model rounding changed");
	}

	private static MessageDigest sha256()
	{
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
	}

	private AcademyInitialThreshold072() { }
}
