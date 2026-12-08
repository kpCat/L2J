package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable coordinator check. No fixture can contribute to an operator course repository. */
public final class AcademyRepositoryChecks
{
	public static void main(String[] args) throws Exception
	{
		final Path owner = AcademyCampaign.owned(Path.of(args[0]));
		final Path root = Files.createTempDirectory(owner, "repository-fixture-");
		final String pin = "a".repeat(64);
		final String other = "b".repeat(64);
		checkLiveRelevance(root, pin, other);
		final String row = "HEAL\tPVE/READY/H:1011:3:ONE:BLUNT:NONE:BSS:MAGE:ALLY:T0\t1.0\t24\t24";
		final var fit = new AcademyFitHistory();
		fit.observe(pin, 14, 9);
		fit.observe(pin, 14, 9);
		fit.observe(pin, 22, 7);
		final String history = fit.encode();
		final var first = new AcademyRepository.Contribution("066-first", pin, other, pin, other, Set.of("hypothesis-1"), List.of(row), Map.of("attempted", 2),
			PhantomCombatScenarioGenerator.digest(history));
		try (var repository = AcademyRepository.open(root))
		{
			repository.commit(first, history);
			repository.commit(first, history);
			try (var unexpected = AcademyRepository.open(root)) { throw new AssertionError("Concurrent writer admitted"); }
			catch (IOException expected) { require(expected.getMessage().equals("ACADEMY_REPOSITORY_BUSY")); }
		}
		try (var reopened = AcademyRepository.open(root))
		{
			var view = reopened.snapshot(pin);
			require(view.members().size() == 1 && view.closed().equals(Set.of("hypothesis-1")) && view.coverage().get("attempted") == 2);
			require(view.fit().encode().equals(history) && view.fit().regularize(pin, List.of(1d, 5d, 9d, 10d), 7) > 7);
			final Path generations = Files.createDirectory(root.resolve("generations"));
			final Path previous = fixtureStage(reopened, generations, view, pin, other);
			require(reopened.snapshot(other).members().isEmpty());
			try
			{
				reopened.commit(new AcademyRepository.Contribution("066-first", pin, other, other, other, Set.of(), List.of(), Map.of()));
				throw new AssertionError("Expected collision");
			}
			catch (IOException expected) { require(expected.getMessage().contains("CONFLICT")); }
			reopened.commit(new AcademyRepository.Contribution("066-second", pin, pin, other, pin, Set.of("hypothesis-2"), List.of(), Map.of("attempted", 3),
				PhantomCombatScenarioGenerator.digest(history)), history);
			view = reopened.snapshot(pin);
			require(view.members().size() == 2 && view.closed().size() == 2 && view.coverage().get("attempted") == 5 && view.fit().encode().equals(history));
			final Path next = fixtureStage(reopened, generations, view, pin, other);
			require(AcademyKnowledge.loadPublished(next, other).size() == 1);
			require(!previous.equals(next) && Files.readString(root.resolve("last-good.tsv")).strip().equals(previous.getFileName().toString()));
			final Path consumer = Files.createDirectory(root.resolve("consumer"));
			require(Files.mismatch(next, reopened.freezePrevious(consumer, pin, other)) == -1);
			final Path older = consumer.resolve("accepted").resolve(previous.getFileName());
			require(Files.mismatch(previous, reopened.restorePrevious(consumer, older, pin, other)) == -1);
			final var design = new AcademyCampaignPlan.Limits(12, 1, 8, 120, 64, 512, 1, 1,
				List.of("giran", "coliseum"), List.of("good"), List.of(), true, true);
			final String olderName = older.getFileName().toString(), newerName = next.getFileName().toString();
			final var olderTrial = new AcademyContinuation.State("-", AcademyContinuation.binding(design, olderName), "BLIND_EFFECT\t\t", olderName);
			final var newerTrial = new AcademyContinuation.State("-", AcademyContinuation.binding(design, newerName), "QUALIFICATION\t\t", newerName);
			require(olderName.equals(AcademyContinuation.baseline(Map.of("old", olderTrial, "new", newerTrial), design)));
			require(reopened.freezePrevious(consumer, other, other) == null);
			final Path unbound = AcademyCampaignLearning.publish(generations, AcademyCampaignLearning.render(pin, view.proof(),
				other, List.of(row.replace("1.0", "1.05")), AcademyKnowledge.PRODUCT_SCHEMA), other);
			AcademyCourseStorage.seal(generations.resolve(unbound.getFileName() + ".members"), String.join("\n", view.members()) + "\n", 4096);
			try { AcademyKnowledge.loadPublished(unbound, other); throw new AssertionError("Private file without publication receipt loaded"); }
			catch (java.nio.file.NoSuchFileException expected) { require(expected.getFile().endsWith(".published")); }
			try { reopened.restorePrevious(consumer, consumer.resolve("accepted").resolve(unbound.getFileName()), pin, other); throw new AssertionError("Unbound prediction accepted"); }
			catch (IOException expected) { require(expected.getMessage().equals("ACADEMY_PREVIOUS_ROW_PROOF")); }
		}
		checkIndependentResolution(Files.createDirectory(root.resolve("disputes")), pin);
		checkConflictingCourse(Files.createDirectory(root.resolve("local-dispute")), pin);
		final Path entry = root.resolve("members/066-second.tsv");
		Files.writeString(entry, Files.readString(entry).replace("hypothesis-2", "hypothesis-3"));
		try (var reopened = AcademyRepository.open(root))
		{
			try { reopened.snapshot(pin); throw new AssertionError("Corrupt membership admitted"); }
			catch (IOException expected) { require(expected.getMessage().contains("CHECKSUM")); }
		}
		System.out.println("ACADEMY_REPOSITORY_CHECKED source=FIXTURE_ONLY duplicate collision replay prior-fit stage last-good compatible-next-course contention checksum independent-resolution bound-row-proof");
	}

	private static void checkIndependentResolution(Path root, String scope) throws Exception
	{
		final String key = "COMPONENT\tfixture";
		final String independent = "HEAL\tfixture\t1.0\t24\t24";
		final String a = key + "\t100.0\t24\t24", b = key + "\t160.0\t24\t24", c = key + "\t102.0\t24\t24";
		try (var repository = AcademyRepository.open(root))
		{
			enroll(repository, scope, "a", List.of(witness("a", a, 10, 100), witness("unrelated", independent, 40, 1)));
			enroll(repository, scope, "b", List.of(witness("b", b, 100, 160)));
			final var split = repository.snapshot(scope);
			require(split.conflicts().equals(Set.of(key)) && split.rows().equals(List.of(independent)) && split.closed().equals(Set.of("unrelated")));
			enroll(repository, scope, "repeat", List.of(witness("repeat", a, 10, 100)));
			require(repository.snapshot(scope).conflicts().contains(key));
			enroll(repository, scope, "c", List.of(witness("c", c, 200, 101)));
		}
		try (var repository = AcademyRepository.open(root))
		{
			final var replicated = repository.snapshot(scope);
			require(replicated.conflicts().isEmpty() && replicated.rows().equals(List.of(a, independent)));
			require(replicated.closed().equals(Set.of("a", "repeat", "c", "unrelated")));
		}
	}

	private static AcademyRepository.Witness witness(String objective, String row, long firstSeed, double value)
	{
		final var observations = new java.util.TreeMap<Long, Double>();
		for (int i = 0; i < 24; i++) { observations.put(firstSeed + i, value); }
		return new AcademyRepository.Witness(objective, row, observations);
	}

	private static void checkConflictingCourse(Path root, String scope) throws Exception
	{
		final String key = "COMPONENT\tfixture";
		final String a = key + "\t100.0\t24\t24", b = key + "\t160.0\t24\t24";
		final String proof = PhantomCombatScenarioGenerator.digest("local-dispute");
		final String deniedKey = "COMPONENT\tdenied", denied = deniedKey + "\t42.0\t24\t24";
		final var negative = new AcademyRepository.Witness("negative", denied, witness("negative", denied, 50, 7).blind(),
			AcademyRepository.Verdict.BLIND_REJECTED);
		final var evidence = List.of(witness("split-a", a, 10, 100), witness("split-b", b, 100, 160), negative);
		try (var repository = AcademyRepository.open(root))
		{
			repository.commit(new AcademyRepository.Contribution("066-split", scope, proof, proof, proof, Set.of(), List.of(), Map.of(),
				PhantomCombatScenarioGenerator.digest(new AcademyFitHistory().encode()), evidence));
			final var disputed = repository.snapshot(scope);
			require(disputed.rows().isEmpty() && disputed.closed().isEmpty() && disputed.conflicts().equals(Set.of(key, deniedKey)));
			enroll(repository, scope, "independent-a", List.of(witness("replicated-once", a, 200, 100), witness("retry-once", denied, 200, 42)));
			require(repository.snapshot(scope).rows().isEmpty());
		}
		try (var repository = AcademyRepository.open(root))
		{
			enroll(repository, scope, "another-a", List.of(witness("replicated-twice", a, 300, 100), witness("retry-twice", denied, 300, 42)));
			final var resolved = repository.snapshot(scope);
			require(resolved.rows().equals(List.of(denied, a)) && resolved.conflicts().isEmpty()
				&& resolved.closed().equals(Set.of("split-a", "replicated-once", "replicated-twice", "retry-once", "retry-twice")));
		}
	}

	private static void enroll(AcademyRepository repository, String scope, String name, List<AcademyRepository.Witness> witnesses) throws IOException
	{
		final String proof = PhantomCombatScenarioGenerator.digest(name);
		repository.commit(new AcademyRepository.Contribution("066-" + name, scope, proof, proof, proof,
			witnesses.stream().map(AcademyRepository.Witness::objective).collect(java.util.stream.Collectors.toSet()),
			witnesses.stream().map(AcademyRepository.Witness::row).toList(), Map.of(), PhantomCombatScenarioGenerator.digest(new AcademyFitHistory().encode()), witnesses));
	}

	private static Path fixtureStage(AcademyRepository repository, Path generations, AcademyRepository.Snapshot view, String scope, String stock) throws IOException
	{
		final Path file = AcademyCampaignLearning.publish(generations, AcademyCampaignLearning.render(scope, view.proof(),
			stock, view.rows(), AcademyKnowledge.PRODUCT_SCHEMA), stock);
		AcademyCourseStorage.seal(generations.resolve(file.getFileName() + ".members"), String.join("\n", view.members()) + "\n", 4096);
		repository.stage(file, view);
		return file;
	}

	private static void require(boolean condition) { if (!condition) { throw new AssertionError(); } }
	private static void checkLiveRelevance(Path root, String engine, String stock) throws IOException
	{
		final Path live = Files.createDirectory(root.resolve("native-live"));
		final long action = PhantomCombatKnowledge.pair(1011, 3);
		final var identity = new PhantomCombatKnowledgeStore.Receipt(11, 22, 33, 44, PhantomCombatKnowledge.pair(55, 1), 66, action);
		final var key = java.nio.ByteBuffer.allocate(PhantomCombatKnowledgeStore.Receipt.BYTES);
		identity.write(key);
		final String observation = java.util.HexFormat.of().formatHex(key.array()) + "\t1011\t3\t123\t1000\t150\t140\tfixture\t-\t0\n";
		final String source = "NATIVE_LIVE/066/1\t" + engine + "\t" + stock + "\t" + "c".repeat(64) + "\t" + java.util.UUID.randomUUID();
		for (int revision = 1; revision <= 2; revision++)
		{
			final String body = source + "\t" + revision + "\n" + observation;
			Files.writeString(live.resolve(PhantomCombatScenarioGenerator.digest(body) + ".tsv"), body);
		}
		final String relevance = AcademyLivePrior.load(root, stock, engine).encode();
		require(relevance.contains("rank\t" + action + "\t1\n") && !AcademyLivePrior.load(root, stock, "d".repeat(64)).encode().contains("rank\t"));
	}

	private AcademyRepositoryChecks() { }
}
