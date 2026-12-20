package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.PublishPoint;

/** DB-free assertions for the production combat experience lifecycle. */
public final class PhantomCombatRuntime043Checks
{
	private PhantomCombatRuntime043Checks() { }

	public static void checkpoint()
	{
		final var memory = PhantomCombatExperience.active();
		if (memory == null) { throw new AssertionError("Combat experience is not running"); }
		memory.checkpoint();
	}

	public static boolean hasNativeReceipt(PhantomCombatKnowledgeStore store, PhantomCombatKnowledge.Episode episode,
		PhantomCombatKnowledge.Skill skill) throws IOException
	{
		return store.hasReceipt(PhantomCombatKnowledgeStore.Receipt.of(PhantomCombatKnowledge.Source.NATIVE, episode, skill));
	}

	static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 1 && args.length != 3) { throw new IllegalArgumentException("Expected root [copy legacyHash | --catalogue previousFingerprint]"); }
		final var root = Path.of(args[0]).toRealPath();
		ServerConfig.load();
		final var datapack = ServerConfig.DATAPACK_ROOT.toPath().toRealPath();
		check(Files.isRegularFile(root.resolve(".codex-owned.json")) && datapack.startsWith(root), "Use the owned stock fixture only");
		PlayerConfig.load();
		EffectHandler.getInstance().executeScript();
		if (args.length == 3 && !args[1].equals("--catalogue"))
		{
			final Path copy = Path.of(args[1]).toRealPath();
			check(copy.startsWith(root), "Cold audit requires a physically isolated copy");
			coldAudit(datapack, copy, args[2]);
			return;
		}
		ThreadPool.init();
		try
		{
			if (args.length == 3)
			{
				catalogueChange(root, datapack, args[2]);
				return;
			}
			bootstrap(root, datapack);
			refusalsAndFallback(root, datapack);
			drainAndFaults(root);
		}
		finally
		{
			PhantomCombatExperience.stop();
			ThreadPool.shutdown();
		}
	}

	/** Rehearse a cold start with a detached native archive. Never rename or repin a running store. */
	private static void catalogueChange(Path root, Path datapack, String oldPin) throws Exception
	{
		final Path archive = root.resolve("prior-v2");
		final Path fresh = root.resolve("dist/learned/combat-v2");
		check(datapack.equals(root.resolve("dist/game")) && archive.toRealPath().equals(archive)
			&& fresh.getParent().toRealPath().equals(fresh.getParent()) && Files.notExists(fresh, java.nio.file.LinkOption.NOFOLLOW_LINKS),
			"Expected an isolated dist with a separate old store and unused destination");
		final String pin = PhantomCombatContextCatalog.load(datapack).fingerprint();
		check(!pin.equals(oldPin), "No catalogue change");
		final UUID lineage;
		final long receipts;
		try (var prior = PhantomCombatKnowledgeStore.openNative(archive, oldPin))
		{
			lineage = prior.nativeLineage();
			receipts = prior.receiptCount();
			check(lineage != null && prior.fault() == null, "Invalid previous native catalogue");
		}
		final var v1 = PhantomCombatLegacyKnowledge.read(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin"));
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		System.setProperty(PhantomNativeCombatAdvisor.MODE_PROPERTY, "NATIVE");
		configure(fresh);
		PhantomCombatExperience.start(datapack);
		check(PhantomCombatExperience.observesBasicAttacks() && status(fresh, "state", "ACTIVE") && status(fresh, "mode", "NATIVE")
			&& status(fresh, "catalogFingerprint", pin) && status(fresh, "legacySha256", v1.sha256()), "New catalogue not active on V1");
		PhantomCombatExperience.stop();
		try (var cold = PhantomCombatKnowledgeStore.openNative(fresh, pin);
			var prior = PhantomCombatKnowledgeStore.openNative(archive, oldPin))
		{
			check(cold.fault() == null && cold.nativeLineage() != null && !lineage.equals(cold.nativeLineage())
				&& cold.receiptCount() == 0 && v1.equals(cold.legacy()), "New lineage mixed evidence");
			check(prior.fault() == null && lineage.equals(prior.nativeLineage()) && receipts == prior.receiptCount(), "Prior lineage changed");
		}
		System.out.println("COMBAT043_CATALOGUE_PASS previous=" + oldPin + " receipts=" + receipts + " current=" + pin + " v1=" + v1.revision());
	}

	private static void bootstrap(Path root, Path datapack) throws Exception
	{
		final var shadow = root.resolve("runtime043-contract");
		final var v1 = datapack.resolve("data/phantoms/combat/learned/experience-v1.bin");
		final var expected = PhantomCombatLegacyKnowledge.read(v1);
		configure(shadow);
		PhantomCombatExperience.start(datapack);
		PhantomCombatExperience.stop();
		check(!Files.exists(shadow), "Default OFF created shadow files");
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		PhantomCombatExperience.start(datapack);
		final var status = shadow.resolve("runtime-status.json");
		check(Files.isRegularFile(status), "Production start did not publish V2 status");
		check(Files.readString(status).contains("\"state\":\"ACTIVE\""), "Production shadow is not active");
		final var running = PhantomCombatExperience.active();
		PhantomCombatExperience.start(datapack);
		check(running == PhantomCombatExperience.active(), "Double start replaced an active owner");
		PhantomCombatExperience.stop();
		check(Files.readString(status).contains("\"state\":\"CLOSED\""), "Clean stop did not publish CLOSED");
		final byte[] stopped = Files.readAllBytes(status);
		running.checkpoint();
		PhantomCombatExperience.stop();
		check(Arrays.equals(stopped, Files.readAllBytes(status)), "A late checkpoint or repeated stop changed the closed state");
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		try (var cold = new PhantomCombatKnowledgeStore(shadow, catalog.fingerprint()))
		{
			check(expected.equals(cold.legacy()) && cold.receiptCount() == 0, "Cold lineage differs from the selected V1 or synthesized observations");
		}
		check(expected.equals(PhantomCombatLegacyKnowledge.read(v1)), "Opt-in rewrote V1 without native observations");
		System.out.println("COMBAT043_BOOTSTRAP_PASS sha=" + expected.sha256() + " revision=" + expected.revision());
	}

	private static void coldAudit(Path datapack, Path copy, String hash) throws Exception
	{
		final String fingerprint = PhantomCombatContextCatalog.load(datapack).fingerprint();
		final UUID lineage;
		try (var cold = PhantomCombatKnowledgeStore.openNative(copy, fingerprint))
		{
			lineage = cold.nativeLineage();
			check(cold.fault() == null && cold.receiptCount() == 8 && cold.legacy().sha256().equals(hash), "Cold copy lost native receipts or archive");
			check(cold.compact(), "Expected a multi-commit generation to compact");
		}
		try (var cold = PhantomCombatKnowledgeStore.openNative(copy, fingerprint))
		{
			check(cold.fault() == null && lineage.equals(cold.nativeLineage()) && cold.receiptCount() == 8 && cold.legacy().sha256().equals(hash),
				"Compaction changed lineage, receipts or archive");
		}
		System.out.println("COMBAT043_COLD_COPY_PASS lineage=" + lineage + " receipts=8 legacy=" + hash);
	}

	private static void configure(Path path) { System.setProperty("phantom.combat.knowledgeV2.directory", path.toString()); }

	private static boolean status(Path directory, String key, String value) throws IOException
	{
		return Files.readString(directory.resolve("runtime-status.json")).contains("\"" + key + "\":\"" + value + "\"");
	}

	private static void refused(Path datapack, Path path)
	{
		configure(path);
		PhantomCombatExperience.start(datapack);
		try { check(PhantomCombatExperience.active() != null && !PhantomCombatExperience.observesBasicAttacks(), "Refusal disrupted V1 or admitted evidence"); }
		finally { PhantomCombatExperience.stop(); }
	}

	private static void refusalsAndFallback(Path root, Path datapack) throws Exception
	{
		final Path current = datapack.resolve("data/phantoms/combat/learned/experience-v1.bin");
		final Path previous = current.resolveSibling("experience-v1.previous");
		final byte[] exact = Files.readAllBytes(current);
		check(!Files.exists(previous), "Only the Git V1 input is expected in this fixture");
		final String fingerprint = PhantomCombatContextCatalog.load(datapack).fingerprint();
		final Path good = root.resolve("runtime043-contract");
		final Path goodStatus = good.resolve("runtime-status.json");
		final byte[] previousStatus = Files.readAllBytes(goodStatus);
		try (var locked = PhantomCombatKnowledgeStore.openNative(good, fingerprint))
		{
			refused(datapack, good);
			check(locked.fault() == null && Arrays.equals(previousStatus, Files.readAllBytes(goodStatus)), "Locked store changed");
		}
		final Path wrong = datapack.resolve("invalid-v2");
		refused(datapack, wrong);
		check(!Files.exists(wrong), "V2 wrote into the game datapack");
		final Path foreign = Files.createDirectory(root.resolve("runtime043-foreign"));
		Files.writeString(foreign.resolve("foreign.txt"), "foreign directory");
		refused(datapack, foreign);
		check(!Files.exists(foreign.resolve("writer.lock")), "Foreign directory was claimed");
		final Path wrongContent = root.resolve("runtime043-wrong-content");
		try (var store = new PhantomCombatKnowledgeStore(wrongContent, "f".repeat(64))) { check(store.fault() == null, "Wrong-catalog control"); }
		refused(datapack, wrongContent);
		final Path wrongNative = root.resolve("runtime043-wrong-native");
		final String previousCatalog = "f".repeat(64);
		try (var store = PhantomCombatKnowledgeStore.openNative(wrongNative, previousCatalog))
		{
			store.initializeNativeRuntime(exact, false);
			store.append(List.of(sample(10)));
		}
		try (var unexpected = PhantomCombatKnowledgeStore.openNative(wrongNative, fingerprint))
		{
			throw new AssertionError("Admitted an incompatible native catalogue");
		}
		catch (IOException expected)
		{
			check(expected.getMessage().contains("stored=" + previousCatalog) && expected.getMessage().contains("requested=" + fingerprint),
				"Missing stored or requested catalogue identity on refusal");
		}
		refused(datapack, wrongNative);
		try (var original = PhantomCombatKnowledgeStore.openNative(wrongNative, previousCatalog))
		{
			check(original.fault() == null && original.receiptCount() == 1
				&& original.legacy().sha256().equals(PhantomCombatLegacyKnowledge.sha256(exact)), "Refusal changed native evidence or legacy archive");
		}
		final Path simulation = root.resolve("runtime043-sim");
		final var sample = sample(11);
		try (var store = new PhantomCombatKnowledgeStore(simulation, fingerprint))
		{
			store.append(List.of(Sample.simulated(sample.episode, sample.profile, sample.skill, sample.context, 10, 12, 1)));
		}
		refused(datapack, simulation);
		check(!Files.exists(simulation.resolve("native-runtime-v2.lineage")), "SIM acquired a native lineage");
		final Path mutated = Files.createDirectory(root.resolve("runtime043-mutated"));
		try (var paths = Files.newDirectoryStream(good))
		{
			for (Path path : paths) { Files.copy(path, mutated.resolve(path.getFileName())); }
		}
		final Path archive = mutated.resolve("legacy-v1.archive");
		final byte[] damaged = Files.readAllBytes(archive);
		damaged[damaged.length - 1] ^= 1;
		Files.write(archive, damaged);
		refused(datapack, mutated);
		check(Arrays.equals(damaged, Files.readAllBytes(archive)), "Mutated archive was overwritten");

		final Path empty = root.resolve("runtime043-empty");
		try
		{
			Files.delete(current);
			configure(empty);
			PhantomCombatExperience.start(datapack);
			check(status(empty, "bootstrap", "EMPTY_BOOTSTRAP"), "Missing V1 did not produce an empty lineage");
			PhantomCombatExperience.stop();
			Files.write(previous, exact);
			Files.write(current, new byte[] {1});
			final Path fallback = root.resolve("runtime043-fallback");
			configure(fallback);
			PhantomCombatExperience.start(datapack);
			check(status(fallback, "v1Selected", "experience-v1.previous")
				&& status(fallback, "legacySha256", PhantomCombatLegacyKnowledge.sha256(exact)), "Fallback did not pin the selected V1");
			PhantomCombatExperience.stop();
			check(Files.size(current) == 1 && Arrays.equals(exact, Files.readAllBytes(previous)), "Bootstrap changed V1 files");
			Files.write(previous, new byte[] {2});
			final Path invalid = root.resolve("runtime043-invalid");
			refused(datapack, invalid);
			check(!Files.exists(invalid), "Invalid V1 produced an empty bootstrap");
		}
		finally
		{
			PhantomCombatExperience.stop();
			Files.write(current, exact);
			Files.deleteIfExists(previous);
		}
		configure(empty);
		PhantomCombatExperience.start(datapack);
		check(status(empty, "bootstrap", "EMPTY_BOOTSTRAP") && !Files.exists(empty.resolve("legacy-v1.archive")), "Empty lineage imported a later V1");
		PhantomCombatExperience.stop();

		final Path failing = root.resolve("runtime043-close-failed");
		configure(failing);
		PhantomCombatExperience.start(datapack);
		final Path status = failing.resolve("runtime-status.json");
		Files.move(status, root.resolve("runtime043-close-failed-initial.json"));
		Files.createDirectory(status);
		final var failed = new AtomicInteger();
		PhantomCombatExperience.stop(failed::incrementAndGet);
		check(failed.get() == 1, "Close failure missed the finalKnowledgeSaveFailed path");
		Files.delete(status);
		try (var released = PhantomCombatKnowledgeStore.openNative(failing, fingerprint))
		{ check(released.fault() == null, "Failed stop did not release the writer"); }
		System.out.println("COMBAT043_NEGATIVE_PASS lock path foreign content sim archive fallback invalid empty close-save-failure");
	}

	private static Sample sample(long epoch)
	{
		return Sample.nativeDamage(new Episode(new UUID(1, 2), 1, epoch, 2, 0, 1), 3,
			new Skill(1, 1, 1), new Context(1, 10, 10, 1, 1, 0, 6, 3, Effects.EMPTY, null, 0), 10, 12, 1);
	}

	private static void drainAndFaults(Path root) throws Exception
	{
		final String fingerprint = "c".repeat(64);
		final var attempts = new AtomicInteger();
		final var inside = new CountDownLatch(1);
		final var release = new CountDownLatch(1);
		final Path directory = root.resolve("runtime043-close-drain");
		try (var store = new PhantomCombatKnowledgeStore(directory, fingerprint, point ->
		{
			if (point == PublishPoint.BEFORE_MOVE && attempts.getAndIncrement() == 0) { throw new IOException("Before publication"); }
			if (point == PublishPoint.AFTER_MOVE && attempts.get() == 2)
			{
				inside.countDown();
				try { if (!release.await(5, TimeUnit.SECONDS)) { throw new IOException("Checkpoint test latch timed out"); } }
				catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
				throw new IOException("Lost reply after durable commit");
			}
		}); var workers = Executors.newVirtualThreadPerTaskExecutor())
		{
			final var shadow = new PhantomCombatKnowledgeShadow(store, null);
			check(shadow.offer(sample(1)), "Initial admission failed");
			try { shadow.flush(); throw new AssertionError("Expected a pre-commit fault"); }
			catch (IOException expected) { check(store.receiptCount() == 0 && store.fault() == null, "Pre-commit fault changed durable receipts"); }
			for (int i = 0; i < PhantomCombatKnowledgeStore.BATCH_LIMIT; i++) { check(shadow.offer(sample(2)), "Queue lost available capacity"); }
			check(!shadow.offer(sample(3)), "Exceeded independent queue capacity behind pending");
			final var checkpoint = workers.submit(() -> { shadow.flush(); return null; });
			try
			{
				check(inside.await(5, TimeUnit.SECONDS), "Checkpoint did not reach confirmed commit");
				shadow.stopAdmission();
				check(!shadow.offer(sample(4)), "Post-seal admission succeeded during in-flight checkpoint");
				final var closeStarted = new CountDownLatch(1);
				final var close = workers.submit(() -> { closeStarted.countDown(); shadow.close(); return null; });
				check(closeStarted.await(5, TimeUnit.SECONDS) && !close.isDone(), "Close failed to wait for the in-flight checkpoint");
				release.countDown();
				checkpoint.get(5, TimeUnit.SECONDS);
				close.get(5, TimeUnit.SECONDS);
			}
			finally { release.countDown(); }
			shadow.flush();
		}
		try (var store = new PhantomCombatKnowledgeStore(directory, fingerprint))
		{ check(store.fault() == null && store.receiptCount() == 2, "Close dropped the queue or double-counted a replay"); }
		final Path uncertain = root.resolve("runtime043-uncertain");
		try (var store = new PhantomCombatKnowledgeStore(uncertain, fingerprint, point ->
		{
			if (point == PublishPoint.AFTER_RENAME) { throw new IOException("Indeterminate acknowledgement"); }
		}))
		{
			final var shadow = new PhantomCombatKnowledgeShadow(store, null);
			check(shadow.offer(sample(5)), "Uncertain fault fixture admission failed");
			try { shadow.close(); throw new AssertionError("Uncertain close returned a successful receipt"); }
			catch (IOException expected)
			{ check(store.fault() != null && store.receiptCount() == 0 && !shadow.offer(sample(6)), "Unconfirmed entry was claimed or admission remained open"); }
		}
		try (var cold = new PhantomCombatKnowledgeStore(uncertain, fingerprint))
		{ check(cold.fault() == null && cold.receiptCount() == 1, "Cold control did not recover the uncertain publication"); }
		System.out.println("COMBAT043_DRAIN_PASS precommit-retry reconciled queue-capacity=4096 exact-receipts=2 uncertain-close-rejected cold-recovered=1");
	}
}
