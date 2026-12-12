package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Immutable successor descriptors for releases which keep the native evidence formats intact. */
final class AcademyReleaseLineage
{
	private static final String SCHEMA = "ACADEMY_RELEASE_LINEAGE/1";
	private static final int LIMIT = 4096;

	record NativeInputs(String engine, String stock, String geo, String dependencies, String source)
	{
		NativeInputs { checkPins(engine, stock, geo, dependencies, source); }
	}

	record Boundary(String index, String manifest, String checkpoint, String acceptance, String cumulative, String continuation)
	{
		Boundary { checkPins(index, manifest, checkpoint, acceptance, cumulative, continuation); }
	}

	record Release(String programme, long ordinal, String predecessor, String trainer, String evaluator, NativeInputs inputs,
		String evidenceSchema, String preparation, String plan, String admission, Boundary boundary)
	{
		Release
		{
			if (!programme.matches("[a-z0-9-]{1,80}") || ordinal < 1 || !evidenceSchema.matches("[A-Z0-9_/.-]{1,80}"))
			{ throw new IllegalArgumentException("ACADEMY_RELEASE_IDENTITY"); }
			checkPins(predecessor, trainer, evaluator, preparation, plan, admission);
			Objects.requireNonNull(inputs);
			Objects.requireNonNull(boundary);
		}

		String encode()
		{
			return String.join("\t", SCHEMA, programme, Long.toString(ordinal), predecessor, trainer, evaluator, inputs.engine(), inputs.stock(),
				inputs.geo(), inputs.dependencies(), inputs.source(), evidenceSchema, preparation, plan, admission, boundary.index(),
				boundary.manifest(), boundary.checkpoint(), boundary.acceptance(), boundary.cumulative(), boundary.continuation()) + "\n";
		}

		String pin() { return digest(encode()); }

		static Release decode(String value) throws IOException
		{
			final var f = value.stripTrailing().split("\t", -1);
			if (f.length != 21 || !f[0].equals(SCHEMA)) { throw new IOException("ACADEMY_RELEASE_SCHEMA"); }
			try
			{
				final var release = new Release(f[1], Long.parseLong(f[2]), f[3], f[4], f[5],
					new NativeInputs(f[6], f[7], f[8], f[9], f[10]), f[11], f[12], f[13], f[14],
					new Boundary(f[15], f[16], f[17], f[18], f[19], f[20]));
				if (!release.encode().equals(value)) { throw new IOException("ACADEMY_RELEASE_NONCANONICAL"); }
				return release;
			}
			catch (IllegalArgumentException badFields) { throw new IOException("ACADEMY_RELEASE_FIELDS", badFields); }
		}
	}

	/** Supplied from the operator's trusted input, never read from a candidate bundle. */
	record Approval(String predecessor, String candidate, Set<String> trainerDelta)
	{
		Approval
		{
			checkPins(predecessor, candidate);
			trainerDelta = Set.copyOf(trainerDelta);
			if (trainerDelta.isEmpty()) { throw new IllegalArgumentException("ACADEMY_RELEASE_EMPTY_DELTA"); }
		}
	}

	static void inspect(Release previous, Release candidate, Approval operator, Boundary accepted, Path versions) throws IOException
	{
		if (!previous.pin().equals(operator.predecessor()) || !candidate.pin().equals(operator.candidate())
			|| !candidate.predecessor().equals(previous.pin()) || previous.ordinal() == Long.MAX_VALUE || candidate.ordinal() != previous.ordinal() + 1
			|| !previous.programme().equals(candidate.programme()) || previous.trainer().equals(candidate.trainer())
			|| !previous.inputs().equals(candidate.inputs()) || !previous.evidenceSchema().equals(candidate.evidenceSchema())
			|| !candidate.boundary().equals(accepted))
		{ throw new IOException("ACADEMY_RELEASE_INCOMPATIBLE"); }
		final Path oldTrainer = version(versions, previous.trainer()), newTrainer = version(versions, candidate.trainer());
		version(versions, previous.evaluator());
		version(versions, candidate.evaluator());
		AcademyProgram070.compareApprovedEntries(oldTrainer, newTrainer, operator.trainerDelta());
	}

	static Release readRelease(Path records, String pin) throws IOException
	{
		checkPins(pin);
		final var release = Release.decode(read(AcademyCampaign.plain(records.resolve(pin + ".tsv")), LIMIT));
		if (!release.pin().equals(pin)) { throw new IOException("ACADEMY_RELEASE_DIGEST"); }
		return release;
	}

	static void retain(Path records, Release release) throws IOException
	{
		AcademyCourseStorage.seal(records.resolve(release.pin() + ".tsv"), release.encode(), LIMIT);
	}

	static void validate(List<Release> chain, String anchor, List<Approval> approvals, Path versions) throws IOException
	{
		if (chain.isEmpty() || !chain.getFirst().pin().equals(anchor) || approvals.size() != chain.size() - 1)
		{ throw new IOException("ACADEMY_RELEASE_ANCHOR"); }
		version(versions, chain.getFirst().trainer());
		version(versions, chain.getFirst().evaluator());
		for (int index = 1; index < chain.size(); index++)
		{
			final var candidate = chain.get(index);
			inspect(chain.get(index - 1), candidate, approvals.get(index - 1), candidate.boundary(), versions);
		}
	}

	private static Path version(Path versions, String pin) throws IOException
	{
		final Path jar = AcademyCampaign.plain(versions.resolve(pin).resolve("PhantomCombatTrainer.jar"));
		if (!PhantomSimCompatibility052.fileFingerprint(jar).equals(pin)) { throw new IOException("ACADEMY_RELEASE_BINARY_PIN"); }
		return jar;
	}

	private static void checkPins(String... pins)
	{
		for (String pin : pins)
		{
			if (pin == null || !pin.matches("[a-f0-9]{64}")) { throw new IllegalArgumentException("ACADEMY_RELEASE_PIN"); }
		}
	}

	private AcademyReleaseLineage() { }
}
