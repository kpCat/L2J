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
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** The checked stock entry points use one native threshold and one uniform integer draw. */
final class AcademyInitialThreshold072
{
	static final String AUTHORITY = "ACADEMY_STOCK_THRESHOLD/1:";
	static final String APPLICATION = "ACADEMY_CONTINUOUS_STOCK_APPLICATION/1";
	private static final String SKILL_CLASS = "org/l2jmobius/gameserver/model/skill/Skill.class";
	private static final String SKILL_PIN = "7fc2954620c9263e2cbc9fddbb11cc46e23e562cc297b991bb21af939291d3ac";
	private static final String OBSERVATION_ENGINE = "eb096de00967455ee52ee4330ed8b26c00b086358c9503dfc0026659593b51ea";
	private static final String OBSERVATION_SKILL = "1d30bef523006bd6cc0ec4d3f2d52d856b66c995f95f84b795796df53fac4c4d";
	private static final int BOUND = 100;
	// Reviewed bytecode of the probability reader, both stock comparisons and the native RNG adapter.
	// A different implementation requires a new proof of the same premises.
	private static final Map<String, String> CLASSES = Map.of(
		"org/l2jmobius/gameserver/model/stats/Formulas.class", "92fc72c1df158a9ad9b54c7a219c078eeeb3129b2f5dc1e68c1ba2d617e0c1ef",
		"org/l2jmobius/gameserver/phantoms/combat/AcademyTactics.class", "bf3d7b7f89e5ef9ba390b42f8f4c174ea4f800ed6bfb4941ffb68fc738d3d451",
		"org/l2jmobius/commons/util/Rnd.class", "74ce84e81d8dfd190f3c4b89d116c1daf63dd840fc3512e7c46f9ca301c6fb7e");
	private static final Map<String, String> OBSERVATION_CLASSES = Map.of(
		"org/l2jmobius/gameserver/model/stats/Formulas.class", "89fd113ee3ddc99ebb3790992f8cafd6af52c5871010200096e5a92b10200892",
		"org/l2jmobius/gameserver/phantoms/combat/AcademyTactics.class", "8c1cdfe292626a2c15af34db64e35d1d359cf4029a2163780f772ceb4f7286a0",
		"org/l2jmobius/commons/util/Rnd.class", CLASSES.get("org/l2jmobius/commons/util/Rnd.class"));

	static boolean continuous(String contract, String domain)
	{
		return (domain.equals("o") || domain.equals("p")) && contract.matches(AcademyInitialRoll072.VERSION + "/" + domain
			+ "/(?:MAGIC|PHYSICAL)/(?:STR|DEX|CON|INT|WIT|MEN)");
	}

	static String applicationProof(Map<String, String> families, String domain, String engine) throws IOException
	{
		require(!families.isEmpty() && families.values().stream().allMatch(contract -> continuous(contract, domain)),
			"the joint application requires hostile continuous stock gates in one domain");
		final String threshold = proof(new TreeMap<>(families).firstEntry().getValue(), engine);
		final String skillPin = engine.equals(OBSERVATION_ENGINE) ? OBSERVATION_SKILL : SKILL_PIN;
		final var file = PhantomSimCompatibility052.strictLoadedJar(Skill.class);
		require(file.equals(PhantomSimCompatibility052.strictLoadedJar(Formulas.class)), "native skill dispatch in the same pinned engine");
		try (var archive = new ZipFile(file.toFile()))
		{
			requireClass(archive, SKILL_CLASS, skillPin);
		}
		// Skill.applyEffects reaches calcEffectSuccess for the hostile, continuous target branch.
		// Magic/physical and BaseStat are inputs to the conditional rate, not alternate application paths.
		return PhantomCombatScenarioGenerator.digest(String.join("\n", APPLICATION, domain, threshold, skillPin,
			new TreeMap<>(families).toString()));
	}

	static String proof(String contract, String engine) throws IOException
	{
		final boolean instant = contract.equals(AcademyInitialRoll072.INSTANT_VERSION + "/o");
		require(instant || continuous(contract, "o") || continuous(contract, "p"),
			"stock threshold proof covers only the declared native comparison");
		require(Runtime.version().feature() == 25 && AcademyKnowledge.enginePin().equals(engine), "exact engine and JDK for the stock threshold proof");
		final var file = PhantomSimCompatibility052.strictLoadedJar(Formulas.class);
		require(file.equals(PhantomSimCompatibility052.strictLoadedJar(AcademyTactics.class))
			&& file.equals(PhantomSimCompatibility052.strictLoadedJar(Rnd.class)), "stock threshold reader and RNG from the pinned engine");
		// The observation engine shares hasFixedContinuousGate and effectRate between the
		// forecast and the native gate. Its attribution callback does not supply the draw.
		final var classes = engine.equals(OBSERVATION_ENGINE) ? OBSERVATION_CLASSES : CLASSES;
		try (var archive = new ZipFile(file.toFile()))
		{
			for (var entry : classes.entrySet())
			{
				requireClass(archive, entry.getKey(), entry.getValue());
			}
		}
		verifyPartitions();
		// Actual rank, charge, caster and target stats are inputs at the chosen native boundary.
		// Selection, application, timing and downstream effects retain their separate phase proofs.
		return PhantomCombatScenarioGenerator.digest(String.join("\n", AUTHORITY, engine,
			instant ? "INTEGER_MAGIC_SUCCESS" : "FINITE_CONTINUOUS_EFFECT_RATE",
			"RND_GET_100:UNIFORM_0_THROUGH_99",
			"SAME_STOCK_RATE:COUNT_INTEGERS_STRICTLY_BELOW_THRESHOLD", new TreeMap<>(classes).toString()));
	}

	static boolean observationEngine(String environment)
	{
		return environment.startsWith(OBSERVATION_ENGINE + "\t");
	}

	private static void requireClass(ZipFile archive, String name, String pin) throws IOException
	{
		final var member = archive.getEntry(name);
		require(member != null && member.getSize() > 0 && member.getSize() <= 512 * 1024, "bounded stock threshold bytecode");
		try (var in = archive.getInputStream(member))
		{
			final String measured = HexFormat.of().formatHex(sha256().digest(in.readNBytes(512 * 1024 + 1)));
			require(measured.equals(pin), "changed stock threshold bytecode: " + name);
		}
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
