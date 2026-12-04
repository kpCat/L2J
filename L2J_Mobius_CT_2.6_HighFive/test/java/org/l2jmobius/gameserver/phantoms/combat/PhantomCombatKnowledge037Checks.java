package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32C;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.CastIdentity;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.SkillDamage;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;

/** DB-free 037 acceptance lane. All generated samples are fixture evidence. */
public final class PhantomCombatKnowledge037Checks
{
	private static final String TEST_CONTENT = "a".repeat(64);
	private static final Skill SKILL = new Skill(1177, 1, 57);
	private static final Context EMPTY = new Context(1, 10, 20, 1, 203, 0, 6, 3, Effects.EMPTY, null, 0);
	private static final long WHEN = 1_790_000_000_000L;

	public static void main(String[] args) throws Exception
	{
		final Path scratch = Path.of(args[0]);
		final Path v1 = Path.of(args[1]);
		if (args.length == 3 && args[2].equals("--benchmark"))
		{
			benchmark(scratch, v1);
			return;
		}
		if (args.length == 3 && args[2].equals("--catalog"))
		{
			checkCatalog();
			return;
		}
		check(PhantomCombatKnowledgeShadow.open(scratch) == null, "shadow default OFF");
		checkLegacy(scratch.resolve("legacy"), v1);
		checkLegacySequenceFence();
		checkStore(scratch.resolve("store"));
		checkEvidenceTime(scratch.resolve("time"));
		checkFailure(scratch.resolve("fault"));
		checkNativeBoundary(scratch.resolve("shadow"));
		System.out.println("COMBAT_KNOWLEDGE_037_CONTRACT_PASS");
	}

	private static void checkLegacy(Path directory, Path source) throws IOException
	{
		final byte[] original = Files.readAllBytes(source);
		final var old = PhantomCombatLegacyKnowledge.read(source);
		check(old.bytes() == 274464 && old.crc() == 0xe5c81b99L, "legacy size and CRC");
		check(old.sha256().equals("c556ac9604e7866386d0536822d3fef8890000a5ff0e2daf11ed9b02e973c3f7"),
			"legacy exact Git SHA256");
		check(old.revision() == 2196 && old.experiments() == 0 && old.shared().size() == 298
			&& old.personal().size() == 354 && old.personal().values().stream().mapToInt(java.util.Map::size).sum() == 1542
			&& old.samples().size() == 2196, "legacy population");
		final var keys = new HashSet<>(old.shared().keySet());
		old.personal().values().forEach(values -> keys.addAll(values.keySet()));
		final var classes = keys.stream().map(PhantomCombatLegacyKnowledge.Key::classId).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
		final var routes = keys.stream().map(PhantomCombatLegacyKnowledge.Key::route).distinct().toList();
		final var ranks = keys.stream().map(key -> key.skill() + ":" + key.rank()).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
		check(classes.equals(java.util.Set.of(0, 10, 18, 25, 31, 38, 44)) && routes.equals(List.of(1))
			&& ranks.equals(java.util.Set.of("3:1", "3:2", "3:3", "29:1", "1177:1", "1177:2", "1177:3")), "legacy key dimensions");
		record Encounter(UUID boot, int actor, long epoch, int target, int instance, long spawn) { }
		final long encounters = old.samples().stream().map(s -> new Encounter(s.boot(), s.actor(), s.epoch(), s.target(), s.instance(), s.spawn())).distinct().count();
		System.out.printf("LEGACY bytes=%d crc=%08x shared=%d personal=1542 profiles=%d samples=%d base=%d encounters=%d classes=%s ranks=%s routes=%s revision=%d experiments=%d%n",
			old.bytes(), old.crc(), old.shared().size(), old.personal().size(), old.samples().size(),
			old.samples().stream().filter(sample -> sample.previous() == 0).count(), encounters, classes, ranks, routes, old.revision(), old.experiments());
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.importLegacy(source), "first legacy import");
			check(!store.importLegacy(source), "idempotent legacy import");
			final byte[] changed = original.clone();
			final var bytes = ByteBuffer.wrap(changed);
			bytes.putLong(4, old.revision() + 1);
			final var crc = new CRC32C();
			crc.update(changed, 0, changed.length - Long.BYTES);
			bytes.putLong(changed.length - Long.BYTES, crc.getValue());
			final var newer = directory.resolve("different-snapshot.fixture");
			Files.write(newer, changed);
			ioFails(() -> store.importLegacy(newer), "changed V1 refused");
			changed[200] ^= 1;
			Files.write(newer, changed);
			ioFails(() -> PhantomCombatLegacyKnowledge.read(newer), "V1 CRC rejection");
			Files.write(newer, Arrays.copyOf(changed, 39));
			ioFails(() -> PhantomCombatLegacyKnowledge.read(newer), "truncated V1 rejection");
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(old.equals(store.legacy()), "cold readback of every legacy value and ID");
			check(!store.importLegacy(source), "cold retry after V1 archive commit");
		}
		check(java.util.Arrays.equals(original, Files.readAllBytes(source)), "legacy source is immutable");
		Files.delete(directory.resolve("legacy-v1.archive"));
		ioFails(() ->
		{
			try (var ignored = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT)) { }
		}, "lost V1 archive cannot enable a different lineage");
	}

	private static void checkLegacySequenceFence()
	{
		for (int route : new int[] { 1, 9 })
		{
			final var base = new PhantomCombatLegacyKnowledge.Key(route, 10, 1, 203, 0, 6, 3, 1177, 1, 57, 0);
			final var sequence = new PhantomCombatLegacyKnowledge.Key(route, 10, 1, 203, 0, 6, 3, 1177, 1, 57, 29);
			final var snapshot = new PhantomCombatLegacyKnowledge.Snapshot(0, 0, TEST_CONTENT, 20, 0,
				Map.of(), Map.of(1L, Map.of(sequence, new PhantomCombatLegacyKnowledge.Stats(20, .5, .25, WHEN))), Set.of());
			check(snapshot.exact(1, sequence).mean() == .5
				&& (route == 1 ? snapshot.multiplier(1, base, 29, WHEN) > 1 : snapshot.multiplier(1, base, 29, WHEN) == 1),
				"V1 sequence application is route-specific");
		}
	}

	private static void checkStore(Path directory) throws IOException
	{
		final var sample = sample(1);
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.forecast(Source.NATIVE, 1, SKILL, EMPTY, 100, WHEN).predicted() == 100, "empty stock prior");
			check(store.append(List.of(sample, sample)).accepted() == 1, "batch dedup");
			check(store.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN).episodes() == 1, "one episode across all levels");
			check(store.forecast(Source.NATIVE, 1, SKILL, EMPTY, 100, WHEN).episodes() == 0, "simulation separation");
			final var additional = new ArrayList<Sample>();
			final var buff = Effects.observed(1, 2, 0, 1, 0, 240, 80, 200, 180, 140, 325, 280, 8);
			final var altered = new Context(1, 10, 20, 1, 203, 0, 6, 3, buff, null, 29);
			for (int n = 2; n <= 40; n++)
			{
				additional.add(fixture(n, 1, new Skill(1177 + n, 1, 57), altered));
				additional.add(fixture(n, 1, SKILL, altered));
			}
			check(store.append(additional).accepted() == 78, "other exact episodes committed");
			final var result = store.forecast(Source.SIMULATED, 1, SKILL, altered, 100, WHEN);
			check(result.episodes() == 40 && result.effectEpisodes() == 39 && result.sequenceEpisodes() == 39
				&& result.personalEpisodes() == 40 && Math.abs(result.predicted() - (100 + 30 * 40 / 52.0)) < 1e-9
				&& result.meanObserved() == 130,
				"hierarchy, independent counts, observed native units and prediction");
			check(store.forecast(Source.SIMULATED, 2, SKILL, altered, 100, WHEN).personalEpisodes() == 0,
				"personal generalisation does not copy all shared knowledge");
			final var unknown = new Context(1, 10, 20, 1, 203, 0, 6, 3, Effects.UNKNOWN_EFFECTS, null, 0);
			check(store.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN).effectEpisodes() == 1
				&& store.forecast(Source.SIMULATED, 1, SKILL, unknown, 100, WHEN).effectEpisodes() == 0,
				"buffed, unbuffed and unknown effects are distinct");
			final var acquiredElsewhere = new Context(1, 10, 20, 1, 203, 0, 6, 3, buff, null, 29, 20, 0, Acquisition.OTHER_NATIVE);
			check(store.forecast(Source.SIMULATED, 1, SKILL, acquiredElsewhere, 100, WHEN).episodes() == 0,
				"out-of-tree ranks are partitioned from class training evidence");
			final var otherMode = new Context(PhantomCombatKnowledge.PK_ROUTE, 10, 20, 1, 203, 0, 6, 3, buff, null, 29);
			check(store.forecast(Source.SIMULATED, 1, SKILL, otherMode, 100, WHEN).predicted() == 100
				&& store.forecast(Source.SIMULATED, 1, new Skill(SKILL.id(), 2, 57), altered, 100, WHEN).predicted() == 100
				&& store.forecast(Source.SIMULATED, 1, new Skill(SKILL.id(), 1, 58), altered, 100, WHEN).predicted() == 100,
				"mode, rank and definition isolation");
			check(store.forecast(Source.SIMULATED, 1, SKILL, altered, 100, WHEN + 100L * 86_400_000).predicted() == 100, "stale prior");
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.append(List.of(sample)).accepted() == 0, "cold exact replay");
			check(store.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN).episodes() == 40, "cold read");
			for (int i = 2; i <= 40; i++)
			{
				check(store.forecast(Source.SIMULATED, 1, new Skill(1177 + i, 1, 57), EMPTY, 100, WHEN).personalEpisodes() == 1,
					"all 40 personal contexts survive cold");
			}
		}
		ioFails(() ->
		{
			try (var ignored = new PhantomCombatKnowledgeStore(directory, "b".repeat(64))) { }
		}, "content generation mismatch");
	}

	private static void checkEvidenceTime(Path directory) throws IOException
	{
		final var observations = new ArrayList<Sample>();
		for (int i = 1; i <= 7; i++)
		{
			observations.add(Sample.simulated(new Episode(new UUID(0, 37), 1, 1, i, 0, 1), 1, SKILL, EMPTY,
				100, 150, WHEN - 100L * 86_400_000));
		}
		observations.add(sample(8));
		try (var combined = new PhantomCombatKnowledgeStore(directory.resolve("combined"), TEST_CONTENT);
			var split = new PhantomCombatKnowledgeStore(directory.resolve("split"), TEST_CONTENT))
		{
			combined.append(observations);
			split.append(observations.subList(0, 7));
			split.append(observations.subList(7, 8));
			final var a = combined.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN);
			final var b = split.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN);
			check(a.episodes() == 8 && a.predicted() == 100 && a.equals(b), "evidence time independent of batch boundaries");
		}
	}

	private static void checkFailure(Path directory) throws IOException
	{
		final var failAt = new AtomicReference<>(PhantomCombatKnowledgeStore.PublishPoint.BEFORE_MOVE);
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT, stage ->
		{
			if (failAt.compareAndSet(stage, null)) { throw new IOException("fixture publication interruption"); }
		}))
		{
			ioFails(() -> store.append(List.of(sample(1))), "before publication");
			check(store.size().ledgerBytes() == 0, "failed precommit not visible");
			check(store.append(List.of(sample(1))).accepted() == 1, "precommit can retry");
			failAt.set(PhantomCombatKnowledgeStore.PublishPoint.AFTER_MOVE);
			ioFails(() -> store.append(List.of(sample(2))), "lost committed response");
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.append(List.of(sample(2))).duplicate() == 1, "lost response exact cold replay");
		}
		failAt.set(PhantomCombatKnowledgeStore.PublishPoint.AFTER_RENAME);
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT, stage ->
		{
			if (failAt.compareAndSet(stage, null)) { throw new IOException("fixture interruption before watermark"); }
		}))
		{
			ioFails(() -> store.append(List.of(sample(3))), "atomic rename before watermark");
			check(store.fault() != null, "uncertain writer fenced until reopening");
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.append(List.of(sample(3))).duplicate() == 1, "verified renamed tail adopted exactly once");
		}
		final var committedTail = directory.resolve("000003.segment");
		final byte[] tail = Files.readAllBytes(committedTail);
		Files.delete(committedTail);
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.fault() != null && store.size().segments() == 2, "missing acknowledged tail detected");
			ioFails(() -> store.append(List.of(sample(3))), "missing acknowledged receipt cannot become new credit");
		}
		Files.write(committedTail, tail);
		final var last = directory.resolve("000002.segment");
		final byte[] bytes = Files.readAllBytes(last);
		Files.write(last, Arrays.copyOf(bytes, bytes.length - 13));
		checkDamagedPrefix(directory);
		bytes[bytes.length - 10] ^= 1;
		Files.write(last, bytes);
		checkDamagedPrefix(directory);
	}

	private static void checkDamagedPrefix(Path directory) throws IOException
	{
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			check(store.fault() != null && store.size().segments() == 1, "damaged committed suffix rejected");
			check(store.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN).episodes() == 1, "last good prefix query");
			ioFails(() -> store.append(List.of(sample(2))), "writes fenced after committed corruption");
		}
	}

	private static void checkNativeBoundary(Path directory) throws IOException
	{
		final var stock = new PhantomCombatExperience.Context(1, 10, 1, 203, 0, 6, 3);
		final var target = new Target(100, 0, 1);
		final var cast = new CastIdentity();
		final var matching = new SkillDamage(SKILL.id(), SKILL.rank(), stock.clazz(), 0, 1001, cast);
		final long now = 10_000_000_000L;
		try (var store = new PhantomCombatKnowledgeStore(directory.resolve("v2"), TEST_CONTENT);
			var shadow = new PhantomCombatKnowledgeShadow(store, null))
		{
			final var v1 = new PhantomCombatExperience(directory.resolve("v1"), shadow);
			v1.accept(1, 5, 9, target, stock, SKILL.id(), SKILL.rank(), SKILL.definition(), 0, 1001, 100, 7, now, cast, false, EMPTY);
			v1.observe(new DamageReceipt(5, 8, target, 8, now + 1, 130, matching), now + 1, WHEN);
			v1.observe(new DamageReceipt(5, 9, new Target(100, 0, 2), 8, now + 1, 130, matching), now + 1, WHEN);
			v1.observe(new DamageReceipt(5, 9, target, 7, now + 1, 130, matching), now + 1, WHEN);
			v1.observe(new DamageReceipt(5, 9, target, 8, now - 1, 130, matching), now + 1, WHEN);
			v1.observe(new DamageReceipt(5, 9, target, 8, now + 1, 130, new SkillDamage(SKILL.id(), 2, stock.clazz(), 0, 1001, cast)), now + 1, WHEN);
			v1.observe(new DamageReceipt(5, 9, target, 8, now + 1, 130, new SkillDamage(SKILL.id(), SKILL.rank(), stock.clazz(), 0, 1001, new CastIdentity())), now + 1, WHEN);
			shadow.flush();
			check(store.size().ledgerBytes() == 0, "epoch, spawn, old receipt, rank and cast mismatch rejected");
			final var valid = new DamageReceipt(5, 9, target, 8, now + 1, 130, matching);
			v1.observe(valid, now + 1, WHEN);
			v1.observe(valid, now + 1, WHEN);
			v1.checkpoint();
			check(store.forecast(Source.NATIVE, 1, SKILL, EMPTY, 100, WHEN).episodes() == 1, "exact accepted native-shaped fixture boundary");
			check(store.forecast(Source.SIMULATED, 1, SKILL, EMPTY, 100, WHEN).episodes() == 0, "fixture namespaces separated");
			check(PhantomCombatLegacyKnowledge.read(directory.resolve("v1/experience-v1.bin")).samples().size() == 1,
				"shadow preserves V1 receipt behavior");
		}
	}

	private static void checkCatalog() throws IOException
	{
		ServerConfig.load();
		PlayerConfig.load();
		EffectHandler.getInstance().executeScript();
		final var catalog = PhantomCombatContextCatalog.load(ServerConfig.DATAPACK_ROOT.toPath());
		check(catalog.professions().keySet().equals(new HashSet<>(PhantomSkillInventory.classIds())), "all stock playable classes covered");
		for (var profession : catalog.professions().values())
		{
			int next = profession.intervals().getFirst().first();
			check(catalog.band(profession.id(), next - 1) == PhantomCombatKnowledge.UNKNOWN, "premature profession");
			for (var interval : profession.intervals())
			{
				check(next == interval.first() && interval.last() - interval.first() < 5
					&& catalog.band(profession.id(), interval.last()) == interval.first(), "continuous bounded legal intervals");
				next = interval.last() + 1;
			}
			check(next == ExperienceData.getInstance().getMaxLevel()
				&& catalog.band(profession.id(), next) == PhantomCombatKnowledge.UNKNOWN, "native exclusive level ceiling");
			for (var entry : profession.unlocks().entrySet())
			{
				check(profession.theoreticallyLearnable(entry.getValue(), entry.getKey())
					&& profession.originOfKnownRank(entry.getValue(), entry.getKey()) == Acquisition.CLASS_TREE
					&& profession.originOfKnownRank(entry.getValue() - 1, entry.getKey()) == Acquisition.OTHER_NATIVE, "exact rank unlock");
			}
		}
		check(catalog.resolvedRanks() > 7000 && catalog.fingerprint().length() == 64, "real stock catalogue data");
		final var sleep = SkillData.getInstance().getSkill(1069, 1);
		final var windWalk = SkillData.getInstance().getSkill(1204, 2);
		check(PhantomCombatContextCatalog.controlIdentity(0, sleep, sleep.getEffects(EffectScope.GENERAL))
			== PhantomCombatKnowledge.pair(1069, 1), "exact native Sleep effect identity");
		check(PhantomCombatContextCatalog.controlIdentity(0, windWalk, windWalk.getEffects(EffectScope.GENERAL)) == 0,
			"movement buff is functional context, not hard control");
		final var noBuffs = Effects.observed(0, 0, 0, 0, 0, 180, 78, 166, 100, 120, 300, 300, 11);
		final var partyBuff = Effects.observed(0, 1, 0, 0, 0, 180, 78, 166, 100, 153, 300, 300, 11);
		check(!partyBuff.equals(noBuffs) && !noBuffs.equals(Effects.UNKNOWN_EFFECTS), "effective stat replay observes buff changes");
		System.out.printf("CATALOGUE classes=%d intervals=%d exactRanks=%d missing=%d fingerprint=%s%n", catalog.professions().size(),
			catalog.professions().values().stream().mapToInt(p -> p.intervals().size()).sum(), catalog.resolvedRanks(),
			catalog.missingDefinitions(), catalog.fingerprint());
	}

	private record FullKey(Skill skill, Context context) { }
	private record FullPersonal(long profile, FullKey context) { }

	static List<Sample> benchmarkFixture()
	{
		final int episodes = 100_000, profiles = 5_000;
		final var fixture = new ArrayList<Sample>(episodes);
		final var buffs = new Effects[] { Effects.UNKNOWN_EFFECTS, Effects.EMPTY,
			Effects.observed(1, 0, 0, 0, 0, 160, 60, 140, 125, 128, 330, 300, 9),
			Effects.observed(1, 3, 0, 1, 0, 240, 90, 190, 175, 155, 420, 370, 7) };
		for (int profile = 1; profile <= profiles; profile++)
		{
			for (int i = 0; i < episodes / profiles; i++)
			{
				final int id = fixture.size() + 1;
				final int variant = profile % 24;
				final var context = new Context(1 + variant % 14, 10 + variant, 20 + (variant % 5) * 4, variant % 4,
					i < 12 ? 203 + variant : 1000 + id, 0, variant % 5, i % 3, buffs[variant % 4], null, i % 3 == 0 ? 29 : 0);
				final var skill = new Skill(1177 + variant % 4, 1 + (variant % 3), 57);
				fixture.add(fixture(id, profile, skill, context));
			}
		}
		return fixture;
	}

	private static void benchmark(Path directory, Path legacy) throws IOException
	{
		final int profiles = 5_000, queries = 3_000;
		final var fixture = benchmarkFixture();
		final int episodes = fixture.size();
		final var shared = new HashSet<FullKey>();
		final var personal = new HashSet<FullPersonal>();
		for (Sample sample : fixture)
		{
			final var key = new FullKey(sample.skill, sample.context);
			shared.add(key);
			personal.add(new FullPersonal(sample.profile, key));
		}
		final var packedBaseline = 56L * episodes + 112L * shared.size() + 120L * personal.size();
		check(shared.size() > 16_000, "benchmark context cardinality");
		// Omit generated fixture setup from timings and from the measured retained-cache change.
		final var memory = ManagementFactory.getMemoryMXBean();
		final var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
		System.gc();
		final long heap = memory.getHeapMemoryUsage().getUsed();
		final long cpuStart = os.getProcessCpuTime();
		long wallStart = System.nanoTime();
		PhantomCombatKnowledgeStore.Size bytes;
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			store.importLegacy(legacy);
			wallStart = System.nanoTime();
			for (int i = 0; i < episodes; i += PhantomCombatKnowledgeStore.BATCH_LIMIT)
			{
				final var batch = fixture.subList(i, Math.min(episodes, i + PhantomCombatKnowledgeStore.BATCH_LIMIT));
				check(store.append(batch).accepted() == batch.size(), "benchmark dedup and batch commit");
			}
			bytes = store.size();
			check(bytes.ledgerBytes() == 56L * episodes, "all benchmark receipts durable");
			System.gc();
			System.out.printf("SCALE_HOT_HEAP_DELTA bytes=%d sampledHeap=%d cache=%d%n",
				memory.getHeapMemoryUsage().getUsed() - heap, memory.getHeapMemoryUsage().getUsed(), bytes.cacheBytes());
		}
		final double seconds = (System.nanoTime() - wallStart) / 1e9;
		final double cpu = (os.getProcessCpuTime() - cpuStart) / 1e9;
		final long openStart = System.nanoTime();
		try (var store = new PhantomCombatKnowledgeStore(directory, TEST_CONTENT))
		{
			final double reload = (System.nanoTime() - openStart) / 1e9;
			final var cold = fixture.getFirst();
			final long coldStart = System.nanoTime();
			check(store.forecast(Source.SIMULATED, cold.profile, cold.skill, cold.context, 100, WHEN).episodes() > 0, "cold sample");
			final double coldMillis = (System.nanoTime() - coldStart) / 1e6;
			final long[] elapsed = new long[queries];
			int covered = 0;
			for (int i = 0; i < queries; i++)
			{
				final var sample = fixture.get((i * 71) % episodes);
				final boolean hit = i % 10 != 0;
				final var skill = hit ? sample.skill : new Skill(sample.skill.id(), sample.skill.rank(), 999);
				final long start = System.nanoTime();
				final var forecast = store.forecast(Source.SIMULATED, sample.profile, skill, sample.context, 100, WHEN);
				elapsed[i] = System.nanoTime() - start;
				if (forecast.episodes() > 0) { covered++; }
				check(hit == (forecast.situationEpisodes() > 0 && forecast.personalEpisodes() > 0), "benchmark exact cold key coverage");
			}
			Arrays.sort(elapsed);
			check(store.append(List.of(cold, fixture.getLast())).duplicate() == 2, "cold replay first and last at scale");
			final long total;
			try (var files = Files.list(directory))
			{
				long sum = 0;
				for (Path file : files.toList()) { sum += Files.size(file); }
				total = sum;
			}
			check(total == bytes.ledgerBytes() + bytes.aggregateBytes() + bytes.framingBytes() + bytes.legacyBytes(), "all files accounted");
			System.out.printf(java.util.Locale.ROOT,
				"SCALE receipts=%d profiles=%d fullShared=%d fullPersonal=%d segments=%d seconds=%.3f cpuSeconds=%.3f receiptsPerSecond=%.0f bytes=%d ledger=%d aggregates=%d framing=%d legacy=%d naivePacked=%d reloadSeconds=%.3f coldQueryMs=%.3f medianUs=%.3f p95Us=%.3f covered=%d/%d%n",
				episodes, profiles, shared.size(), personal.size(), bytes.segments(), seconds, cpu, episodes / seconds, total,
				bytes.ledgerBytes(), bytes.aggregateBytes(), bytes.framingBytes(), bytes.legacyBytes(), packedBaseline, reload,
				coldMillis, elapsed[queries / 2] / 1e3, elapsed[(int) (queries * .95) - 1] / 1e3, covered, queries);
		}
	}

	private static Sample sample(int number)
	{
		return fixture(number, 1, SKILL, EMPTY);
	}

	private static Sample fixture(int number, int profile, Skill skill, Context context)
	{
		return Sample.simulated(new Episode(new UUID(0, 37), profile, 1, number, 0, 1), profile, skill, context, 100, 130, WHEN);
	}

	@FunctionalInterface
	private interface IoAction { void run() throws IOException; }

	private static void ioFails(IoAction action, String label) throws IOException
	{
		try { action.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError(label);
	}

	private static void check(boolean passed, String condition)
	{
		if (!passed) { throw new AssertionError(condition); }
	}
}
