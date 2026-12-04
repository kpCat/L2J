package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSharedTraining.Phase;

/** Actual stock-backed A/B transfer, using the same captured fixtures as 038. */
public final class PhantomCombatSharedTraining040Checks
{
	private static final long FIRST_TIME = 1_800_000_000_000L;

	public static void run(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures, Path root, Path datapack) throws IOException
	{
		Files.createDirectory(root);
		final var fighter = fixtures.stream().filter(f -> f.actor().classId() == 0 && f.npc() == 20003).findFirst().orElseThrow();
		final var mage = fixtures.stream().filter(f -> f.actor().classId() == 10 && f.npc() == 20003 && f.buff() == null).findFirst().orElseThrow();
		final var shield = fixtures.stream().filter(f -> f.actor().classId() == 10 && f.npc() == 20003 && f.buff() != null).findFirst().orElseThrow();
		final var other = fixtures.stream().filter(f -> f.actor().classId() == 10 && f.npc() == 20004 && f.buff() == null).findFirst().orElseThrow();
		final var a = new PhantomCombatTrainingCampaign(generator, List.of(fighter, mage), 40001, FIRST_TIME);
		final var b = new PhantomCombatTrainingCampaign(generator, List.of(mage, shield, other), 40002, FIRST_TIME + 1000);
		final var unpacked = new PhantomCombatSharedTraining(root.resolve("unpacked-verification"), datapack, generator);
		unpacked.run(a, PhantomCombatTrainingCampaign.BATCH);
		final var early = unpacked.verify();
		check(early.equals(unpacked.verify()), "equal unpacked corpus bytes must verify identically in two cold opens");
		unpacked.visitCommitted(early, (boot, manifest) -> (cursor, proof) ->
			check(cursor == 0 && boot.equals(a.boot()) && PhantomCombatTrainingCampaign.rows(proof.outcomes()).size() == early.pairs(),
				"unpacked committed batch differs from its verified cursor"));
		unpacked.compact();
		final var earlyPacked = unpacked.verify();
		check(earlyPacked.equals(unpacked.verify()) && early.proofDigest().equals(earlyPacked.proofDigest())
			&& early.receiptDigest().equals(earlyPacked.receiptDigest()), "first compaction must retain the exact unpacked proof and receipts");
		final var shared = new PhantomCombatSharedTraining(root.resolve("shared"), datapack, generator);
		final var empty = new PhantomCombatSharedTraining(root.resolve("empty-control"), datapack, generator);
		final var results = shared.run(List.of(new PhantomCombatSharedTraining.Plan(a, 512), new PhantomCombatSharedTraining.Plan(b, 512)));
		final var first = results.getFirst();
		final var second = results.getLast();
		final var independent = empty.run(b, 512);
		check(first.trials() + second.trials() == 1024, "expected 1,024 executed stock-backed pairs");
		check(first.campaignReceipts() > 0 && second.campaignReceipts() > 0, "campaigns did not produce evidence");
		check(second.before().stream().filter(cell -> cell.coverage() > 0).count() == 1, "overlap must be exact to effect and opponent");
		check(second.before().stream().anyMatch(cell -> cell.coverage() > 0 && cell.forecast().confidence() > 0), "B did not see A's forecast");
		check(second.before().get(second.firstPlannedCell()).coverage() == 0, "B selected a covered cell first");
		check(independent.before().stream().allMatch(cell -> cell.coverage() == 0), "independent corpus inherited coverage");
		check(second.before().get(independent.firstPlannedCell()).coverage() > 0, "empty control must start on the overlapping cell");
		check(second.after().stream().allMatch(cell -> cell.coverage() > 0 && cell.forecast().personalEpisodes() == 0), "coverage or personal isolation");
		check(second.visits().get(independent.firstPlannedCell()) < independent.visits().get(independent.firstPlannedCell()), "shared deficit did not transfer budget");
		final var packed = shared.compact();
		check(packed.revision() > 0 && packed.receipts() == first.campaignReceipts() + second.campaignReceipts(), "compaction changed shared membership");
		final var reopened = new PhantomCombatSharedTraining(root.resolve("shared"), datapack, generator).run(b, 512);
		check(reopened.newlyAccepted() == 0 && reopened.campaignReceipts() == second.campaignReceipts(), "cold packed readback changed shared evidence");
		for (int cell = 0; cell < reopened.after().size(); cell++)
		{
			final var readback = reopened.after().get(cell);
			final var expected = second.after().get(cell);
			check(readback.coverage() == expected.coverage() && readback.forecast().episodes() == expected.forecast().episodes()
				&& Math.abs(readback.forecast().predicted() - expected.forecast().predicted()) < 1e-10,
				"cold packed readback changed coverage or forecast");
		}
		System.out.println("TRAINING040_A " + first);
		System.out.println("TRAINING040_B " + second);
		System.out.println("TRAINING040_EMPTY_CONTROL " + independent);
		System.out.printf("TRAINING040_PACKED %s sharedBytes=%d emptyControlBytes=%d%n", packed, bytes(root.resolve("shared")), bytes(root.resolve("empty-control")));
		recovery(generator, root.resolve("shared"), datapack, shared, a, b);
		importReplay(generator, root, datapack, shared, fighter, mage);
		refusals(generator, root, datapack, a, mage);
		final var cold = new PhantomCombatSharedTraining(root.resolve("cold-process"), datapack, generator);
		reject("process handoff", () -> cold.run(coldPlan(generator, fixtures), 32, phase ->
		{
			if (phase == Phase.COMMITTED) { throw new IOException("process handoff"); }
		}));
	}

	public static void processReentry(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures, Path root, Path datapack) throws IOException
	{
		final var cold = new PhantomCombatSharedTraining(root.resolve("cold-process"), datapack, generator);
		final var plan = coldPlan(generator, fixtures);
		final var replay = cold.run(plan, 32);
		check(replay.replayedSamples() == replay.campaignReceipts() && replay.replayedSamples() > 0 && replay.newlyAccepted() == 0,
			"separate JVM did not recognize the already committed package");
		check(cold.run(plan, 64).newlyAccepted() > 0 && cold.compact().revision() > 0, "separate JVM did not continue after recovery");
		System.out.printf("TRAINING040_PROCESS_REENTRY replayed=%d%n", replay.replayedSamples());
	}

	private static PhantomCombatTrainingCampaign coldPlan(PhantomCombatScenarioGenerator generator, List<Fixture> fixtures)
	{
		return new PhantomCombatTrainingCampaign(generator, List.of(fixtures.getFirst()), 40006, FIRST_TIME);
	}

	private static void recovery(PhantomCombatScenarioGenerator generator, Path corpus, Path datapack, PhantomCombatSharedTraining shared,
		PhantomCombatTrainingCampaign a, PhantomCombatTrainingCampaign b) throws IOException
	{
		reject("pin interruption", () -> shared.run(a, 544, phase ->
		{
			if (phase == Phase.PINNED) { throw new IOException("pin interruption"); }
		}));
		final Path aDirectory = corpus.resolve(a.boot().toString());
		final byte[] pinned = Files.readAllBytes(aDirectory.resolve("staged.tsv"));
		check(new PhantomCombatSharedTraining(corpus, datapack, generator).run(b, 544).newlyAccepted() > 0, "B could not append around A's pending plan");
		reject("commit interruption", () -> shared.run(a, 544, phase ->
		{
			if (phase == Phase.COMMITTED) { throw new IOException("commit interruption"); }
		}));
		final Path batch = PhantomCombatTrainingCampaign.batchPath(aDirectory, 512);
		check(java.util.Arrays.equals(pinned, Files.readAllBytes(batch)), "pending replay reprioritized after B");
		shared.compact();
		final var recovered = new PhantomCombatSharedTraining(corpus, datapack, generator).run(a, 544);
		check(recovered.newlyAccepted() == 0 && recovered.replayedSamples() > 0 && recovered.firstPlannedCell() == -1
			&& recovered.queryTime() == FIRST_TIME + 1000, "old A repeated credit or selected at its historic evidence time");
		check(recovered.after().stream().filter(cell -> cell.classId() == 0).allMatch(cell -> cell.forecast().latest() == FIRST_TIME),
			"older evidence time was rewritten");
		check(shared.run(a, 576).newlyAccepted() > 0, "fresh append did not resume after recovery");
		System.out.println("TRAINING040_RECOVERY replayed=" + recovered.replayedSamples() + " query=" + recovered.queryTime());
	}

	private static void importReplay(PhantomCombatScenarioGenerator generator, Path root, Path datapack, PhantomCombatSharedTraining shared,
		Fixture fighter, Fixture mage) throws IOException
	{
		final var legacy = new PhantomCombatTrainingCampaign(generator, List.of(fighter, mage), 40003, FIRST_TIME + 2000);
		final Path source = root.resolve("isolated038");
		final var original = legacy.run(source, datapack, 96);
		final Path copy = root.resolve("isolated-copy");
		copyDirectory(source, copy);
		final var copyBefore = snapshot(copy);
		// The legacy API supplies the journal and exact samples. Also exercise the 039 packed source reader.
		try (var store = new PhantomCombatKnowledgeStore(source.resolve("simulated-v2"), legacy.knowledgeFingerprint()))
		{
			check(store.compact(), "could not pack the old source");
		}
		final var before = snapshot(source);
		reject("import interruption", () -> shared.importIsolated(legacy, source, phase ->
		{
			if (phase == Phase.COMMITTED) { throw new IOException("import interruption"); }
		}));
		final var imported = shared.importIsolated(legacy, source);
		check(imported.trials() == 96 && imported.replayedSamples() > 0
			&& imported.replayedSamples() + imported.newlyAccepted() == original.newlyAccepted()
			&& imported.campaignReceipts() == original.newlyAccepted(), "import failed to account for exact old receipts");
		final var duplicate = shared.importIsolated(legacy, copy);
		check(duplicate.newlyAccepted() == 0 && duplicate.campaignReceipts() == imported.campaignReceipts()
			&& duplicate.storage().receipts() == imported.storage().receipts(), "copied source duplicated evidence");
		check(snapshot(copy).equals(copyBefore), "read-only import changed the unpacked 038 source");
		reject("different provenance", () -> shared.run(legacy, 96));
		reject("exact inputs differ", () -> shared.importIsolated(new PhantomCombatTrainingCampaign(generator, List.of(fighter, mage),
			40004, FIRST_TIME + 2000), source));
		final Path orphan = copy.resolve("pending.tsv");
		Files.copy(PhantomCombatTrainingCampaign.batchPath(copy, 0), orphan);
		reject("incomplete", () -> shared.importIsolated(legacy, copy));
		Files.delete(orphan);
		Files.writeString(PhantomCombatTrainingCampaign.batchPath(copy, 32), "corrupted outcome");
		reject("Invalid outcome batch", () -> shared.importIsolated(legacy, copy));
		check(snapshot(source).equals(before), "read-only import changed original source files");
		System.out.printf("TRAINING040_IMPORT trials=%d receipts=%d recovered=%d newOnResume=%d duplicateCopy=%d unchangedPacked=%d unchangedUnpacked=%d%n",
			imported.trials(), imported.campaignReceipts(), imported.replayedSamples(), imported.newlyAccepted(), duplicate.newlyAccepted(), before.size(), copyBefore.size());
	}

	private static void refusals(PhantomCombatScenarioGenerator generator, Path root, Path datapack,
		PhantomCombatTrainingCampaign a, Fixture mage) throws IOException
	{
		final Path corpus = root.resolve("shared");
		final var shared = new PhantomCombatSharedTraining(corpus, datapack, generator);
		final Path registryFile = corpus.resolve("registry.tsv");
		final byte[] registry = Files.readAllBytes(registryFile);
		Files.writeString(registryFile, Files.readString(registryFile).replace("sha256", "corrupt"));
		reject("registry checksum", () -> shared.run(a, 576));
		Files.write(registryFile, registry);
		reject("Incompatible shared training registry", () -> PhantomCombatTrainingRegistry.open(corpus, "foreign-domain", generator.fingerprint()));
		try (var channel = FileChannel.open(corpus.resolve("corpus.lock"), StandardOpenOption.WRITE); var lock = channel.lock())
		{
			reject("already open", () -> shared.run(a, 576));
		}
		final Path completed = PhantomCombatTrainingCampaign.batchPath(corpus.resolve(a.boot().toString()), 0);
		final byte[] outcome = Files.readAllBytes(completed);
		Files.writeString(completed, Files.readString(completed).replaceFirst("combat-training-proof", "foreign-proof"));
		reject("provenance differs", () -> shared.run(a, 576));
		Files.write(completed, outcome);

		final var single = new PhantomCombatTrainingCampaign(generator, List.of(mage), 40005, FIRST_TIME + 3000);
		final Path mixedRoot = root.resolve("mixed");
		final var mixed = new PhantomCombatSharedTraining(mixedRoot, datapack, generator);
		reject("test pending", () -> mixed.run(single, 32, phase ->
		{
			if (phase == Phase.PINNED) { throw new IOException("test pending"); }
		}));
		final var mixedRegistry = PhantomCombatTrainingRegistry.open(mixedRoot, mixed.domainFingerprint(), generator.fingerprint());
		final var staged = mixedRoot.resolve(single.boot().toString()).resolve("staged.tsv");
		final String proof = Files.readString(staged);
		Files.writeString(staged, proof.replaceFirst("1800000003000", "1800000003001"));
		reject("registry pin", () -> mixed.run(single, 32));
		Files.writeString(staged, proof);
		final var tampered = single.replay(proof.substring(proof.indexOf('\n') + 1), 0).entries().stream()
			.flatMap(entry -> entry.samples().stream()).findFirst().orElseThrow();
		try (var store = PhantomCombatKnowledgeStore.sharedSimulation(mixedRoot.resolve("knowledge"), mixedRegistry.storeFingerprint()))
		{
			final var illicit = Sample.nativeDamage(tampered.episode, 1, tampered.skill, tampered.context, tampered.expected, tampered.observed, tampered.time);
			final String pin = PhantomCombatScenarioGenerator.digest(proof);
			reject("does not belong", () -> store.appendShared(List.of(illicit), pin));
			check(store.forecast(Source.NATIVE, 1, tampered.skill, tampered.context, tampered.expected, tampered.time).episodes() == 0,
				"shared evidence crossed into native");
			store.appendShared(List.of(tampered.forSharedSimulation()), pin);
		}
		reject("Incompatible V2 evidence mode", () ->
		{
			try (var ignored = new PhantomCombatKnowledgeStore(mixedRoot.resolve("knowledge"), mixedRegistry.storeFingerprint()))
			{ throw new AssertionError("ordinary writer admitted shared store"); }
		});
		reject("missing, mixed or unknown", () -> mixed.run(single, 32));

		final Path counterfeitRoot = root.resolve("counterfeit");
		final var counterfeit = new PhantomCombatSharedTraining(counterfeitRoot, datapack, generator);
		reject("test pending", () -> counterfeit.run(single, 32, phase ->
		{
			if (phase == Phase.PINNED) { throw new IOException("test pending"); }
		}));
		final String counterfeitProof = Files.readString(counterfeitRoot.resolve(single.boot().toString()).resolve("staged.tsv"));
		final var counterfeitRegistry = PhantomCombatTrainingRegistry.open(counterfeitRoot, counterfeit.domainFingerprint(), generator.fingerprint());
		final var altered = single.replay(counterfeitProof.substring(counterfeitProof.indexOf('\n') + 1), 0).entries().stream()
			.flatMap(entry -> entry.samples().stream()).map(sample -> Sample.simulated(sample.episode, 1, sample.skill, sample.context,
				sample.expected, sample.observed / 2, sample.time).forSharedSimulation()).toList();
		try (var store = PhantomCombatKnowledgeStore.sharedSimulation(counterfeitRoot.resolve("knowledge"), counterfeitRegistry.storeFingerprint()))
		{
			check(store.appendShared(altered, PhantomCombatScenarioGenerator.digest(counterfeitProof)).accepted() == altered.size(),
				"test did not insert the exact pending identities");
			store.compact();
		}
		reject("commit proof", () -> counterfeit.run(single, 32));

		final var foreign = new PhantomCombatSharedTraining(root.resolve("foreign"), datapack, generator);
		foreign.run(single, 32);
		final Path foreignRoot = root.resolve("foreign");
		final var foreignRegistry = PhantomCombatTrainingRegistry.open(foreignRoot, foreign.domainFingerprint(), generator.fingerprint());
		try (var store = PhantomCombatKnowledgeStore.sharedSimulation(foreignRoot.resolve("knowledge"), foreignRegistry.storeFingerprint()))
		{
			final var identity = new Episode(UUID.randomUUID(), 1, 1, 20003, 0, 1);
			store.appendShared(List.of(Sample.simulated(identity, 1, tampered.skill, tampered.context, tampered.expected, tampered.observed,
				tampered.time).forSharedSimulation()), PhantomCombatScenarioGenerator.digest("unregistered"));
		}
		reject("without campaign provenance", () -> foreign.run(single, 32));
		System.out.println("TRAINING040_REFUSALS registry/domain/lock/journal/pending/mixed/counterfeit/unknown/native/ordinary-writer passed");
	}

	private static void copyDirectory(Path source, Path target) throws IOException
	{
		try (var paths = Files.walk(source))
		{
			for (Path file : paths.sorted().toList()) { Files.copy(file, target.resolve(source.relativize(file))); }
		}
	}

	private static Map<String, String> snapshot(Path root) throws IOException
	{
		final var result = new TreeMap<String, String>();
		try (var paths = Files.walk(root))
		{
			for (Path path : paths.filter(Files::isRegularFile).toList())
			{
				result.put(root.relativize(path).toString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
			}
		}
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
		return result;
	}

	private static long bytes(Path root) throws IOException
	{
		long total = 0;
		try (var paths = Files.walk(root))
		{
			for (Path file : paths.filter(Files::isRegularFile).toList()) { total += Files.size(file); }
		}
		return total;
	}

	@FunctionalInterface
	private interface Attempt { void run() throws IOException; }

	private static void reject(String message, Attempt attempt) throws IOException
	{
		try { attempt.run(); }
		catch (IOException e)
		{
			if (!e.getMessage().contains(message)) { throw e; }
			return;
		}
		throw new AssertionError("Expected rejection: " + message);
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private PhantomCombatSharedTraining040Checks() { }
}
