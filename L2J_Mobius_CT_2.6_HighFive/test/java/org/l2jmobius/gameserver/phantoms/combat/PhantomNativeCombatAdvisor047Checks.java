package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;

/** Synthetic native-shaped rows exercise the read-side contract. Native issuance is tested separately. */
public final class PhantomNativeCombatAdvisor047Checks
{
	private static final double STOCK = 100;
	private static final double LEGACY = 0.95;

	public static void main(String[] args) throws Exception
	{
		if (args.length == 6 && args[0].equals("closed-snapshot"))
		{
			try (var store = PhantomCombatKnowledgeStore.openNative(Path.of(args[1]), args[2]))
			{
				check(store.fault() == null && store.receiptCount() == Long.parseLong(args[3])
					&& store.nativeLineage().equals(UUID.fromString(args[4]))
					&& store.legacy() != null && store.legacy().sha256().equals(args[5]), "closed backup lost its lineage, archive or receipts");
				System.out.println("047 closed snapshot receipts=" + store.receiptCount() + " lineage=" + store.nativeLineage());
			}
			return;
		}
		if (args.length == 4 && args[0].equals("older-reader"))
		{
			try (var store = PhantomCombatKnowledgeStore.openNative(Path.of(args[1]), args[2]))
			{
				final int count = Integer.parseInt(args[3]);
				check(store.receiptCount() == count, "older reader lost receipt identity");
				store.compact();
				check(store.receiptCount() == count && store.fault() == null, "older compaction lost receipt identity");
				System.out.println("047 older reader and compaction receipts=" + count);
			}
			return;
		}
		final long now = System.currentTimeMillis();
		final var skill = new Skill(1177, 1, (1L << Integer.SIZE) | 1);
		final var effects = Effects.observed(0, 0, 0, 0, 0, 20, 30, 10, 10, 100, 300, 300, 9);
		final var context = new Context(1, 10, 8, 0, 20481, 0, 15, 0, effects, null, 0, 9, 1, Acquisition.CLASS_TREE);
		final var query = new Query(Source.NATIVE, 0, skill, context, 0);
		final var wrongGear = new Query(Source.NATIVE, 0, skill,
			new Context(1, 10, 8, 2, 20481, 0, 15, 0, effects, null, 0, 9, 2, Acquisition.CLASS_TREE), 0);
		final var wrongPrevious = new Query(Source.NATIVE, 0, skill, context.after(123), 0);
		final var wrongShots = new Query(Source.NATIVE, 0, skill, context, 1);
		final var wrongRank = new Query(Source.NATIVE, 0, new Skill(skill.id(), 2, skill.definition()), context, 0);
		final var sim = new Query(Source.SIMULATED, 0, skill, context, 0);
		final var boot = UUID.randomUUID();
		final var samples = new ArrayList<Sample>();
		for (int i = 1; i <= 12; i++)
		{
			samples.add(Sample.nativeDecisionDamage(new Episode(boot, 1, 1, i, 0, i), 1, skill, context, STOCK, 130, now, 0));
		}
		try (var store = PhantomCombatKnowledgeStore.openNative(Path.of(args[0]), "a".repeat(64)))
		{
			store.initializeNativeRuntime(null, false);
			store.appendNative(java.util.stream.IntStream.rangeClosed(101, 112)
				.mapToObj(i -> Sample.nativeDamage(new Episode(boot, 1, 1, i, 0, i), 1, skill, context, STOCK, 60, now)).toList());
			store.appendNative(java.util.stream.IntStream.rangeClosed(201, 212)
				.mapToObj(i -> Sample.nativeDecisionDamage(new Episode(boot, 1, 1, i, 0, i), 1, skill,
					wrongGear.context(), STOCK, i % 2 == 0 ? 55 : 145, now, 0)).toList());
			store.appendNative(samples.subList(0, 7));
			final var advisor = new PhantomNativeCombatAdvisor(store, "NATIVE");
			final var shadow = new PhantomNativeCombatAdvisor(store, "SHADOW");
			final var off = new PhantomNativeCombatAdvisor(store, "invalid");
			final long tick = System.nanoTime();
			check(off.multiplier(query, STOCK, LEGACY, now, tick) == LEGACY, "unknown mode must fail closed");
			check(advisor.multiplier(query, STOCK, LEGACY, now, tick) == LEGACY, "initial miss");
			advisor.refresh(tick);
			check(advisor.multiplier(query, STOCK, LEGACY, now, tick) == LEGACY, "seven samples cannot influence a forecast");
			store.appendNative(samples.subList(7, 12));
			check(advisor.multiplier(query, STOCK, LEGACY, now, tick) == LEGACY, "append must invalidate the view");
			for (var candidate : new Query[] { wrongGear, wrongPrevious, wrongShots, wrongRank, sim })
			{
				check(advisor.multiplier(candidate, STOCK, LEGACY, now, tick) == LEGACY, "initial incompatible miss");
			}
			advisor.refresh(tick);
			shadow.multiplier(query, STOCK, LEGACY, now, tick);
			shadow.refresh(tick);
			final long pageReads = store.metrics().pageReads();
			check(advisor.multiplier(query, STOCK, LEGACY, now, tick) == 1.10, "qualified NATIVE replaces legacy at the bounded cap");
			check(shadow.multiplier(query, STOCK, LEGACY, now, tick) == LEGACY, "SHADOW changes no action forecast");
			for (var candidate : new Query[] { wrongGear, wrongPrevious, wrongShots, wrongRank, sim })
			{
				check(advisor.multiplier(candidate, STOCK, LEGACY, now, tick) == LEGACY, "incompatible evidence qualified");
			}
			final long[] latency = new long[10001];
			for (int i = 0; i < latency.length; i++)
			{
				final long started = System.nanoTime();
				advisor.multiplier(query, STOCK, LEGACY, now, tick);
				latency[i] = System.nanoTime() - started;
			}
			Arrays.sort(latency);
			check(store.metrics().pageReads() == pageReads, "hot lookup read store pages");
			System.out.printf("047 hot lookup median=%dns p95=%dns pageReadsDelta=0%n", latency[5000], latency[9500]);
			check(advisor.multiplier(query, STOCK, LEGACY, now, tick + 300_000_000_000L) == LEGACY, "expired view");
			final long later = tick + 600_000_000_000L;
			advisor.refresh(later);
			java.util.stream.IntStream.range(1, 257).parallel().forEach(i -> advisor.multiplier(
				new Query(Source.NATIVE, 0, new Skill(skill.id(), i, skill.definition()), context, 0),
				STOCK, LEGACY, now, later));
			advisor.refresh(later);
			final String status = advisor.status(later);
			check(status.matches("(?s).*\"hotEntries\":(12[0-8]|1[0-1][0-9]|[1-9][0-9]?),.*")
				&& status.matches("(?s).*\"dropped\":[1-9][0-9]*.*"), "request cap or contention refusals missing: " + status);
			advisor.refresh(later + 180_000_000_000L);
			check(advisor.status(later + 180_000_000_000L).contains("\"hotEntries\":0"), "expired requests retained");
		}
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	public static void observe(DamageReceipt receipt)
	{
		final var memory = PhantomCombatExperience.active();
		memory.observe(receipt, System.nanoTime(), System.currentTimeMillis());
		memory.checkpoint();
	}

	public static void refresh() { PhantomCombatExperience.active().checkpoint(); }

	public static void controlledRows(PhantomCombatContextCatalog catalog, Path datapack, Path directory,
		Player actor, Monster target, org.l2jmobius.gameserver.model.skill.Skill skill) throws Exception
	{
		final var identity = new Skill(skill.getId(), skill.getLevel(),
			PhantomTacticalDecision.directCastDefinition(skill, PhantomSkillInventory.composition(skill), false));
		final var boot = UUID.randomUUID();
		final long now = System.currentTimeMillis();
		final var v1 = datapack.resolve("data/phantoms/combat/learned/experience-v1.bin");
		final int gear = actor.getActiveWeaponItem().getCrystalType().getLevel();
		final var samples = new ArrayList<Sample>();
		final int resources = (int) (3 * actor.getCurrentHp() / actor.getMaxHp()) * 4
			+ (int) (3 * actor.getCurrentMp() / actor.getMaxMp());
		final var context = catalog.capture(actor, skill,
			new PhantomCombatExperience.Context(1, actor.getActiveClass(), gear, target.getId(), 0, resources, 0));
		check(context != null, "controlled stock capture did not resolve the learned rank");
		for (int episode = 1; episode <= 12; episode++)
		{
			samples.add(Sample.nativeDecisionDamage(new Episode(boot, actor.getObjectId(), 1, episode, 0, episode),
				47, identity, context, STOCK, 55, now, PhantomTacticalDecision.decisionShots(actor)));
		}
		try (var store = PhantomCombatKnowledgeStore.openNative(directory, catalog.fingerprint()))
		{
			store.initializeNativeRuntime(Files.exists(v1) ? Files.readAllBytes(v1) : null, false);
			check(store.appendNative(samples).commit().accepted() == samples.size(), "controlled seed was not isolated");
		}
	}

	public static void verifyNative(PhantomCombatContextCatalog catalog, Path datapack, Path directory,
		List<DamageReceipt> results) throws Exception
	{
		final var legacy = PhantomCombatLegacyKnowledge.read(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin"));
		check(results.size() >= 13 && legacy.samples().size() == results.size()
			&& results.stream().map(DamageReceipt::target).distinct().count() == results.size(), "independent V1 episodes missing");
		final var key = legacy.shared().keySet().stream().filter(value -> value.route() == 1 && value.skill() == 1177)
			.findFirst().orElseThrow();
		check(PhantomTacticalDecision.exactCastDefinition(key.definition()), "an incompatible definition was observed");
		try (var store = PhantomCombatKnowledgeStore.openNative(directory, catalog.fingerprint()))
		{
			check(store.receiptCount() == results.size(), "cold count differs from stock witnessed HP writes");
			for (var witness : results)
			{
				final var sample = legacy.samples().stream().filter(row -> row.target() == witness.target().objectId()
					&& row.spawn() == witness.target().spawnGeneration()).findFirst().orElseThrow();
				final var episode = new Episode(sample.boot(), sample.actor(), sample.epoch(), sample.target(), sample.instance(), sample.spawn());
				check(PhantomCombatRuntime043Checks.hasNativeReceipt(store, episode, new Skill(key.skill(), key.rank(), key.definition())),
					"missing exact cold native receipt");
			}
		}
		final var status = Files.readString(directory.resolve("runtime-status.json"));
		check(status.contains("\"state\":\"CLOSED\"") && status.matches("(?s).*\"submittedWithForecast\":[1-9][0-9]*.*"),
			"advisor submission or clean drain missing");
		System.out.printf("047 cold readback: native=%d V1=%d distinct-spawns=%d%n", results.size(), results.size(), results.size());
	}
}
