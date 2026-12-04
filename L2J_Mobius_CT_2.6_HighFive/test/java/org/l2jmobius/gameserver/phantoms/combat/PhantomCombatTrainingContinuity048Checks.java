package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.TreeMap;
import java.util.UUID;

import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;

/** Standalone DB-free checks for the 045 on-disk compatibility contract. */
public final class PhantomCombatTrainingContinuity048Checks
{
	private static final String VERSION = "combat-training-registry/040/1";
	private static final String STOCK = "a".repeat(64);
	private static final String DOMAIN = "b".repeat(64);
	private static final UUID REGISTRY = UUID.fromString("04800000-0000-4000-8000-000000000048");

	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]);
		Files.createDirectory(root);
		writeRegistry(root, 129);
		final String before = Files.readString(root.resolve("registry.tsv"));
		final var registry = PhantomCombatTrainingRegistry.open(root, DOMAIN, STOCK);
		check(registry.states().size() == 129, "129 exact registered states");
		check(registry.storeFingerprint().equals(digest(VERSION + "\n" + DOMAIN + "\n" + REGISTRY + "\n")), "old store fingerprint");
		check(before.equals(Files.readString(root.resolve("registry.tsv"))), "read preserves old registry bytes");
		writeRegistry(root, 3559);
		check(PhantomCombatTrainingRegistry.open(root, DOMAIN, STOCK).states().size() == 3559, "full pinned graded curriculum");
		writeRegistry(root, 3560);
		try
		{
			PhantomCombatTrainingRegistry.open(root, DOMAIN, STOCK);
			throw new AssertionError("accepted an over-capacity registry");
		}
		catch (IOException expected)
		{
			check(expected.getMessage().contains("registry") || expected.getMessage().contains("outside bounds"), "rejected the bounded registry");
		}
		check(CombatTrainingMain.planOrdinal("000.plan") == 0 && CombatTrainingMain.planOrdinal("999.done") == 999
			&& CombatTrainingMain.planOrdinal("1000.plan") == 1000 && CombatTrainingMain.planOrdinal("4333.done.new") == 4333,
			"canonical plan names across the old limit");
		for (String invalid : new String[] { "001000.plan", "0999.plan", "4334.plan", "000.plan.bak", "0.plan" })
		{
			try
			{
				CombatTrainingMain.planOrdinal(invalid);
				throw new AssertionError("accepted invalid path " + invalid);
			}
			catch (IOException expected) { /* This path cannot alias a plan. */ }
		}
		final var needsNight = new ConditionGameTime(true);
		try
		{
			ConditionGameTime.withStockCaptureNight(true, () ->
			{
				check(needsNight.testImpl(null, null, null, null), "night condition is present in a night capture");
				throw new IOException("test-capture-interrupted");
			});
			throw new AssertionError("capture exception was swallowed");
		}
		catch (IOException expected) { check(expected.getMessage().equals("test-capture-interrupted"), "exact capture exception"); }
		check(ConditionGameTime.withStockCaptureNight(false, () -> !needsNight.testImpl(null, null, null, null)),
			"same native condition is absent in a day capture after failure");
		System.out.println("048 registry, plan and stock day/night compatibility: PASS");
	}

	private static void writeRegistry(Path root, int campaigns) throws IOException
	{
		final var records = new TreeMap<UUID, String>();
		for (int i = 1; i <= campaigns; ++i)
		{
			final String manifest = "combat-training/038/1\n" + STOCK + "\n" + (Long.MIN_VALUE + i) + "\n" + (Long.MAX_VALUE - i)
				+ "\n" + ("c".repeat(64) + "\n").repeat(64);
			final byte[] encoded = manifest.getBytes(StandardCharsets.UTF_8);
			final UUID boot = UUID.nameUUIDFromBytes(encoded);
			records.put(boot, boot + "\t-\t" + (Long.MAX_VALUE - i) + "\t0\t-\t-\t" + Base64.getEncoder().encodeToString(encoded) + "\n");
		}
		final var body = new StringBuilder(VERSION).append('\t').append(DOMAIN).append('\t').append(REGISTRY).append('\n');
		records.values().forEach(body::append);
		Files.writeString(root.resolve("registry.tsv"), body + "sha256\t" + digest(body.toString()) + "\n");
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
