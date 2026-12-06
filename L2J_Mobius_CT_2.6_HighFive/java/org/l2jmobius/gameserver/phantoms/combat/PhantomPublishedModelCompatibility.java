package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.isHash;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.classFingerprint;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052.fileFingerprint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Per-model proof binding inside the boot-pinned reviewed manifest. */
final class PhantomPublishedModelCompatibility
{
	static final String SCHEMA = "combat-sim-reviewed/058/1";

	record Model(String id, String model, String policy, List<String> unchanged, List<String> replayed, String historicalParity)
	{
		Model
		{
			unchanged = List.copyOf(unchanged);
			replayed = List.copyOf(replayed);
		}

		Model(String id, String model, String policy, List<String> unchanged, List<String> replayed)
		{
			this(id, model, policy, unchanged, replayed, null);
		}
	}

	/** The publication reader supplies the verified stock identity and pins from the original artifact and declaration. */
	record Source(String plan, String source, String artifact, String stock, String launch, String terminal,
		String publication, String index, String core)
	{
		boolean valid()
		{
			return source != null && source.matches("[a-f0-9]{40}")
				&& Stream.of(plan, artifact, stock, launch, terminal, publication, index, core).allMatch(PhantomReserveCourse056::isHash);
		}
	}

	record Entry(String id, String model, String policy, Source source, String unchanged, String oldReplay,
		String newReplay, String parity)
	{
		String row()
		{
			return line("model", id, model, policy, source.plan(), source.source(), source.artifact(), source.stock(), source.launch(),
				source.terminal(), source.publication(), source.index(), source.core(), unchanged, oldReplay, newReplay, parity);
		}
	}

	private PhantomPublishedModelCompatibility() { }

	static Entry parse(String row) throws IOException
	{
		final var fields = row.split("\t", -1);
		require(fields.length == 17 && fields[0].equals("model") && fields[1].matches("[0-9]{3}")
			&& namedVersion(fields[2]) && namedVersion(fields[3]), "MODEL_REVIEW");
		final var source = new Source(fields[4], fields[5], fields[6], fields[7], fields[8], fields[9], fields[10], fields[11], fields[12]);
		require(source.valid() && isHash(fields[13]) && isHash(fields[14]) && isHash(fields[15]) && isHash(fields[16]), "MODEL_REVIEW");
		return new Entry(fields[1], fields[2], fields[3], source, fields[13], fields[14], fields[15], fields[16]);
	}

	private static boolean namedVersion(String text)
	{
		return text.matches("[a-z0-9]+(?:-[a-z0-9]+)*/[0-9]{3}/[1-9][0-9]*");
	}

	/** Candidate generation is offline. The caller supplies the witness from paired, JAR-bound controls. */
	static Entry build(Model model, Path original, Source source, Path candidate, String parity) throws IOException
	{
		requireOriginal(original, source);
		require(isHash(parity) && (model.historicalParity() == null || model.historicalParity().equals(parity)), "MODEL_PARITY");
		final String unchanged = classFingerprint(original, model.unchanged());
		require(unchanged.equals(classFingerprint(candidate, model.unchanged())), "MODEL_CLOSURE");
		return new Entry(model.id(), model.model(), model.policy(), source, unchanged, classFingerprint(original, model.replayed()),
			classFingerprint(candidate, model.replayed()), parity);
	}

	static Path loadedCore(Path dist) throws IOException
	{
		final Path jar = dist.resolve("libs/GameServer.jar");
		require(jar.equals(PhantomSimCompatibility052.strictLoadedJar(PhantomPublishedModelCompatibility.class)),
			"MODEL_LOADED_CORE");
		return jar;
	}

	/** The caller still verifies the original terminal, index and last-good before installing this model. */
	static void check(Path dist, Model model, Path original, Source source) throws IOException
	{
		require(PhantomSimCompatibility052.current(), "MODEL_RELOAD");
		requireOriginal(original, source);
		final Path loaded = loadedCore(dist);
		if (source.core().equals(fileFingerprint(loaded)))
		{
			PhantomSimCompatibility052.verifyStockForPublishedModel(dist);
			verifyLoaded(loaded, model);
			return;
		}
		final var review = PhantomSimCompatibility052.reviewForPublishedModels(dist);
		verify(model, original, source, loaded, review.models().get(model.id()));
	}

	private static void requireOriginal(Path original, Source source) throws IOException
	{
		require(source.valid() && source.core().equals(fileFingerprint(original)), "MODEL_SOURCE");
	}

	static void verify(Model model, Path original, Source source, Path loaded, Entry entry) throws IOException
	{
		require(entry != null && entry.id().equals(model.id()) && entry.model().equals(model.model())
			&& entry.policy().equals(model.policy()) && entry.source().equals(source), "MODEL_REVIEW");
		require(entry.equals(build(model, original, source, loaded, entry.parity())), "MODEL_REVIEW");
		verifyLoaded(loaded, model);
	}

	private static void verifyLoaded(Path loaded, Model model) throws IOException
	{
		PhantomSimCompatibility052.verifyLoadedFamilies(loaded, model.unchanged());
		PhantomSimCompatibility052.verifyLoadedFamilies(loaded, model.replayed());
		require(PhantomSimCompatibility052.current(), "MODEL_RELOAD");
	}
}
