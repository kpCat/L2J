package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Immutable successor descriptors for releases which keep the native evidence formats intact. */
final class AcademyReleaseLineage
{
	private static final String SCHEMA = "ACADEMY_RELEASE_LINEAGE/1";
	private static final String SELECTION = "ACADEMY_RELEASE_SELECTION/1";
	private static final String SEGMENT = "ACADEMY_SEGMENT_EXECUTOR/1";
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
	record Approval(String predecessor, String candidate, Set<String> trainerDelta, Set<String> evaluatorDelta)
	{
		Approval
		{
			checkPins(predecessor, candidate);
			trainerDelta = Set.copyOf(trainerDelta);
			evaluatorDelta = Set.copyOf(evaluatorDelta);
			if (trainerDelta.isEmpty()) { throw new IllegalArgumentException("ACADEMY_RELEASE_EMPTY_DELTA"); }
		}

		Approval(String predecessor, String candidate, Set<String> commonDelta)
		{
			this(predecessor, candidate, commonDelta, commonDelta);
		}
	}

	record SegmentBinding(String course, String manifest, String release)
	{
		SegmentBinding
		{
			if (!course.startsWith("070-") || !AcademyProgram070.segmentName(course.substring(4)))
			{ throw new IllegalArgumentException("ACADEMY_RELEASE_SEGMENT_NAME"); }
			checkPins(manifest, release);
		}

		String encode()
		{
			return CombatTrainingCourseLedger.seal(String.join("\t", SEGMENT, course, manifest, release) + "\n");
		}

		static SegmentBinding decode(String raw) throws IOException
		{
			final var fields = CombatTrainingCourseLedger.checked(raw).stripTrailing().split("\t", -1);
			if (fields.length != 4 || !fields[0].equals(SEGMENT)) { throw new IOException("ACADEMY_RELEASE_SEGMENT_SCHEMA"); }
			try
			{
				final var binding = new SegmentBinding(fields[1], fields[2], fields[3]);
				if (!binding.encode().equals(raw)) { throw new IOException("ACADEMY_RELEASE_SEGMENT_NONCANONICAL"); }
				return binding;
			}
			catch (IllegalArgumentException badFields) { throw new IOException("ACADEMY_RELEASE_SEGMENT_FIELDS", badFields); }
		}
	}

	static Path historicalEvaluator(Release release, SegmentBinding binding, String rawManifest, Path versions) throws IOException
	{
		final var manifest = AcademyCampaign.Manifest.parse(rawManifest);
		if (!release.pin().equals(binding.release()) || !digest(rawManifest).equals(binding.manifest())
			|| manifest.course() == null || !binding.course().equals(manifest.course().getFileName().toString())
			|| !manifest.trainer().equals(release.trainer()) || !manifest.engine().equals(release.inputs().engine())
			|| !manifest.stockPin().equals(release.inputs().stock()) || !manifest.prepared().equals(release.preparation()))
		{ throw new IOException("ACADEMY_RELEASE_SEGMENT_PIN"); }
		version(versions, release.trainer());
		return version(versions, release.evaluator());
	}

	record Selection(long revision, String release, String index)
	{
		Selection
		{
			if (revision < 0) { throw new IllegalArgumentException("ACADEMY_RELEASE_REVISION"); }
			checkPins(release, index);
		}

		String encode()
		{
			return CombatTrainingCourseLedger.seal(SELECTION + "\t" + revision + "\t" + release + "\t" + index + "\n");
		}

		static Selection decode(String raw) throws IOException
		{
			final var fields = CombatTrainingCourseLedger.checked(raw).stripTrailing().split("\t", -1);
			if (fields.length != 4 || !fields[0].equals(SELECTION)) { throw new IOException("ACADEMY_RELEASE_SELECTION_SCHEMA"); }
			try
			{
				final var selection = new Selection(Long.parseLong(fields[1]), fields[2], fields[3]);
				if (!selection.encode().equals(raw)) { throw new IOException("ACADEMY_RELEASE_SELECTION_NONCANONICAL"); }
				return selection;
			}
			catch (IllegalArgumentException badFields) { throw new IOException("ACADEMY_RELEASE_SELECTION_FIELDS", badFields); }
		}
	}

	/** A version-specific operator approval must be supplied on reopen as well as when applying. */
	static Release resolve(Path records, Selection selected, String anchor, Map<String, Approval> trusted, Path versions) throws IOException
	{
		final var chain = new ArrayList<Release>();
		final var approvals = new ArrayList<Approval>();
		Release current = readRelease(records, selected.release());
		chain.add(current);
		while (!current.pin().equals(anchor))
		{
			final Approval approval = trusted.get(current.pin());
			if (approval == null || !approval.candidate().equals(current.pin()) || !approval.predecessor().equals(current.predecessor()))
			{ throw new IOException("ACADEMY_RELEASE_UNAPPROVED_HISTORY"); }
			final Release previous = readRelease(records, current.predecessor());
			if (previous.ordinal() >= current.ordinal()) { throw new IOException("ACADEMY_RELEASE_NONMONOTONIC_HISTORY"); }
			chain.add(previous);
			approvals.add(approval);
			current = previous;
		}
		validate(chain.reversed(), anchor, approvals.reversed(), versions);
		return chain.getFirst();
	}

	/** Exercise the real pointer and lease protocol only in the approved isolated run. */
	static boolean select(Path owner, Path fixture, Selection expected, String target, String anchor, Map<String, Approval> trusted,
		Boundary accepted, boolean rollback) throws IOException
	{
		final Path root = AcademyFactorizedPlan.ownedRun(owner);
		final Path state = AcademyCampaign.plain(fixture);
		if (!root.equals(state.getParent())) { throw new IOException("ACADEMY_RELEASE_FIXTURE_PATH"); }
		final Path versions = AcademyCampaign.plain(state.resolve("versions"));
		final Path records = AcademyCampaign.plain(state.resolve("records"));
		final Path pointer = state.resolve("executor-selection.tsv");
		try (var commands = lockChannel(state, "commands.lock"); var commandLease = exclusive(commands);
			var supervisor = lockChannel(state, "supervisor.lock"); var supervisorLease = exclusive(supervisor);
			var writer = lockChannel(state, "writer.lock"); var writerLease = exclusive(writer);
			var index = lockChannel(state, "index-write.lock"); var indexLease = exclusive(index))
		{
			if (expected.revision() == Long.MAX_VALUE) { throw new IOException("ACADEMY_RELEASE_REVISION_LIMIT"); }
			final var updated = new Selection(expected.revision() + 1, target, accepted.index());
			final Selection observed = selection(pointer);
			if ((!observed.equals(expected) && !observed.equals(updated))
				|| !PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(state.resolve("index.tsv"))).equals(accepted.index()))
			{ throw new IOException("ACADEMY_RELEASE_STALE_SELECTION"); }
			final Release current = resolve(records, expected, anchor, trusted, versions);
			final Release requested = readRelease(records, target);
			if (rollback)
			{
				if (!current.predecessor().equals(target) || !current.boundary().equals(accepted) || !expected.index().equals(accepted.index()))
				{ throw new IOException("ACADEMY_RELEASE_ROLLBACK_BOUNDARY"); }
			}
			else
			{
				final Approval approval = trusted.get(target);
				if (approval == null) { throw new IOException("ACADEMY_RELEASE_UNAPPROVED_SUCCESSOR"); }
				inspect(current, requested, approval, accepted, versions);
			}
			if (observed.equals(updated)) { return false; }
			AcademyCourseStorage.atomicWrite(pointer, updated.encode(), LIMIT, true);
			return true;
		}
		catch (OverlappingFileLockException busy) { throw new IOException("ACADEMY_RELEASE_LEASE_BUSY", busy); }
	}

	static Selection selection(Path pointer) throws IOException
	{
		return Selection.decode(read(AcademyCampaign.plain(pointer), LIMIT));
	}

	private static FileChannel lockChannel(Path fixture, String name) throws IOException
	{
		return FileChannel.open(AcademyCampaign.plain(fixture.resolve(name)), WRITE, NOFOLLOW_LINKS);
	}

	private static FileLock exclusive(FileChannel channel) throws IOException
	{
		final FileLock lease = channel.tryLock();
		if (lease == null) { throw new IOException("ACADEMY_RELEASE_LEASE_BUSY"); }
		return lease;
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
		final Path oldEvaluator = version(versions, previous.evaluator()), newEvaluator = version(versions, candidate.evaluator());
		AcademyProgram070.compareApprovedEntries(oldTrainer, newTrainer, operator.trainerDelta());
		if (oldEvaluator.equals(newEvaluator))
		{
			if (!operator.evaluatorDelta().isEmpty()) { throw new IOException("ACADEMY_RELEASE_EVALUATOR_DELTA"); }
		}
		else if (!oldEvaluator.equals(oldTrainer) || !newEvaluator.equals(newTrainer) || !operator.evaluatorDelta().equals(operator.trainerDelta()))
		{
			AcademyProgram070.compareApprovedEntries(oldEvaluator, newEvaluator, operator.evaluatorDelta());
		}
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
		return AcademyProgram070.pinnedTrainer(versions, pin);
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 5 || !args[0].equals("audit-boundary") || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyReleaseLineage audit-boundary <worker> <index SHA> <active trainer SHA> <active manifest SHA>"); }
		AcademyProgram070.auditReleaseBoundary(Path.of(args[1]), args[2], args[3], args[4]);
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
